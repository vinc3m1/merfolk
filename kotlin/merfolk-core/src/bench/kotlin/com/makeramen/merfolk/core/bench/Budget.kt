package com.makeramen.merfolk.core.bench

import com.makeramen.merfolk.core.Control
import com.makeramen.merfolk.core.LayoutPolicy
import com.makeramen.merfolk.core.Merfolk
import com.makeramen.merfolk.core.TestTextMeasurer
import com.makeramen.merfolk.core.TextMeasurement
import com.makeramen.merfolk.core.TextMeasurer
import com.makeramen.merfolk.core.TextRequest
import com.makeramen.merfolk.core.Viewport
import com.makeramen.merfolk.core.WidthClass
import java.io.File

// The render-limits probe (docs/design/2026-12-01-render-limits.md): the Kotlin twin of
// swift/Bench/Budget.swift. Port changes line by line.
//
// For every input of a bundle (tools/perf/budget/inputs.py) plus the Scale inputs, it records what the
// work budget sees and what the clock sees, stage by stage (the lenient parse, the as-authored scene,
// the adaptive scene at 390 points, each with its own Control, as the perf gate does):
//
//  - units charged, and the number of checks (calls to the Control's cancellation check, which is
//    where a view's deadline is read);
//  - the text measured: requests and UTF-16 units (the test measurer stands in for the platform's);
//  - wall time and thread CPU time, the fastest of [rounds] timed runs after one untimed run, with a
//    plain Control (the views' budget, no clock), so the timing is not the instrumentation's;
//  - from one instrumented run: the longest time between two checks (or between a stage's start or
//    end and its nearest check), with the units charged at the checks on either side of it. A long
//    gap with few units is work the budget does not see, and a long tail after the last check is work
//    nothing can stop.
//
//   ./gradlew :merfolk-core:bench -Pbench.args="budget <bundle.tsv> <out.tsv> [rounds]"
//   ./gradlew :merfolk-core:bench -Pbench.args="clocks"
//
// It runs on Android too (tools/perf/budget/android.sh dexes the bench classes and runs them with
// app_process), so it uses no JVM-only API without a fallback: thread CPU time is ThreadMXBean on a
// JVM and android.os.Debug.threadCpuTimeNanos on Android, found by reflection.

internal object Budget {
    /** The views' default work budget, and validate's. */
    const val VIEW_BUDGET = Control.DEFAULT_WORK_BUDGET

    private val merfolk = Merfolk()
    private val phone = Viewport(WidthClass.of(390.0))

    class Input(val group: String, val name: String, val source: String)

    /** A measurer that counts what it is asked to measure, and measures as the test measurer does. */
    class Counting(private val inner: TextMeasurer = TestTextMeasurer()) : TextMeasurer {
        var requests = 0L
        var units = 0L
        override val fingerprint: String get() = inner.fingerprint
        override fun measure(batch: List<TextRequest>): List<TextMeasurement> {
            requests += batch.size
            for (r in batch) units += r.text.length
            return inner.measure(batch)
        }
    }

    /** One stage's numbers. */
    class Stage {
        var units = 0L
        var checks = 0L
        var requests = 0L
        var measured = 0L
        var stopped = ""
        var wall = Long.MAX_VALUE
        var cpu = Long.MAX_VALUE
        var gapNs = 0L
        var gapUnits = 0L
        var tailNs = 0L
        var tailUnits = 0L
    }

    /** Records each check's time and the units charged by then, for one instrumented stage. */
    class Recorder {
        var times = LongArray(1024)
        var used = LongArray(1024)
        var n = 0
        lateinit var control: Control

        fun record() {
            if (n == times.size) {
                times = times.copyOf(n * 2)
                used = used.copyOf(n * 2)
            }
            times[n] = System.nanoTime()
            used[n] = control.workUsed
            n++
        }

        /**
         * The longest gap, and the units charged at the checks on either side of it: Kotlin's check runs
         * after the units are added, so check k's charge is `used[k] - used[k - 1]`.
         */
        fun gaps(start: Long, end: Long, stage: Stage) {
            fun charged(k: Int): Long = if (k < 0 || k >= n) 0L else used[k] - (if (k == 0) 0L else used[k - 1])
            var best = -1L
            var bestUnits = 0L
            var prev = start
            for (k in 0..n) {
                val t = if (k < n) times[k] else end
                val gap = t - prev
                if (gap > best) {
                    best = gap
                    bestUnits = charged(k - 1) + charged(k)
                }
                prev = t
            }
            stage.gapNs = best
            stage.gapUnits = bestUnits
            stage.tailNs = end - (if (n > 0) times[n - 1] else start)
            stage.tailUnits = charged(n - 1)
        }
    }

    fun inputs(bundle: File): List<Input> {
        val result = ArrayList<Input>()
        bundle.forEachLine(Charsets.UTF_8) { line ->
            if (line.isEmpty()) return@forEachLine
            val cols = line.split('\t')
            result.add(Input(cols[0], unescape(cols[1]), unescape(cols[2])))
        }
        for ((name, source) in Scale.cases()) result.add(Input("scale", name, source))
        return result
    }

    fun unescape(s: String): String {
        if (s.indexOf('\\') < 0) return s
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    else -> sb.append(s[i + 1])
                }
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }

    // --- thread CPU time, on a JVM or on Android ---------------------------------------------------

    private val cpuClock: () -> Long = run {
        try {
            val bean = Class.forName("java.lang.management.ManagementFactory").getMethod("getThreadMXBean").invoke(null)
            val m = Class.forName("java.lang.management.ThreadMXBean").getMethod("getCurrentThreadCpuTime")
            m.invoke(bean)
            ({ m.invoke(bean) as Long })
        } catch (e: Throwable) {
            try {
                val m = Class.forName("android.os.Debug").getMethod("threadCpuTimeNanos")
                m.invoke(null)
                ({ m.invoke(null) as Long })
            } catch (e2: Throwable) {
                ({ -1L })
            }
        }
    }

    fun cpuNow(): Long = cpuClock()

    // --- the probe ----------------------------------------------------------------------------------

    @Volatile
    private var sink = 0L

    /** Runs [input]'s three stages once; [control] makes each stage's Control, [measurer] each stage's measurer. */
    private fun stages(
        input: Input,
        control: (Int) -> Control,
        measurer: (Int) -> TextMeasurer,
        around: (Int, () -> Unit) -> Unit,
    ) {
        var model: com.makeramen.merfolk.core.DiagramModel? = null
        around(0) { model = merfolk.parse(input.source, control = control(0)).model }
        val m = model ?: return
        around(1) { sink += merfolk.scene(m, measurer(1), control = control(1)).scene?.ops?.size ?: 0 }
        around(2) {
            sink += merfolk.scene(m, measurer(2), control = control(2), viewport = phone, policy = LayoutPolicy.ADAPTIVE).scene?.ops?.size ?: 0
        }
    }

    /** One instrumented run of [input]: units, checks, the text measured, the gaps between checks. */
    private fun instrumented(input: Input): Array<Stage> {
        val out = Array(3) { Stage() }
        val recorders = Array(3) { Recorder() }
        val controls = Array(3) { s ->
            val r = recorders[s]
            Control(VIEW_BUDGET) {
                r.record()
                false
            }.also { r.control = it }
        }
        val measurers = Array(3) { Counting() }
        stages(input, { controls[it] }, { measurers[it] }) { s, body ->
            val t0 = System.nanoTime()
            body()
            val t1 = System.nanoTime()
            recorders[s].gaps(t0, t1, out[s])
        }
        for (s in 0 until 3) {
            out[s].units = controls[s].workUsed
            out[s].checks = recorders[s].n.toLong()
            out[s].requests = measurers[s].requests
            out[s].measured = measurers[s].units
            out[s].stopped = controls[s].stopReason?.name ?: ""
        }
        return out
    }

    fun probe(input: Input, rounds: Int, quick: Boolean = false): Array<Stage> {
        // Two instrumented runs; each stage keeps the one with the shorter longest gap, so a garbage
        // collection or a compilation in one run is not taken for work the budget does not see.
        val out = instrumented(input)
        val again = if (quick) out else instrumented(input)
        for (s in 0 until 3) {
            if (again[s].gapNs < out[s].gapNs) {
                out[s].gapNs = again[s].gapNs
                out[s].gapUnits = again[s].gapUnits
            }
            if (again[s].tailNs < out[s].tailNs) {
                out[s].tailNs = again[s].tailNs
                out[s].tailUnits = again[s].tailUnits
            }
        }
        // Timed runs, with the views' budget and no clock in the check.
        val plain = TestTextMeasurer()
        repeat(rounds) {
            stages(input, { Control(VIEW_BUDGET) }, { plain }) { s, body ->
                val c0 = cpuNow()
                val t0 = System.nanoTime()
                body()
                val t1 = System.nanoTime()
                val c1 = cpuNow()
                if (t1 - t0 < out[s].wall) out[s].wall = t1 - t0
                if (c1 - c0 < out[s].cpu) out[s].cpu = c1 - c0
            }
        }
        return out
    }

    private const val HEADER = "group\tname\tlength\tstage\tunits\tchecks\trequests\tmeasured\tstopped\twall_ns\tcpu_ns\tgap_ns\tgap_units\ttail_ns\ttail_units"

    fun run(bundle: File, out: File?, rounds: Int, platform: String) {
        val inputs = inputs(bundle)
        val started = System.nanoTime()
        // MERFOLK_BUDGET_QUICK=1: no warm-up pass and one instrumented run, for inputs that take
        // seconds each (where compiling and noise do not matter, and every run costs).
        val quick = System.getenv("MERFOLK_BUDGET_QUICK") == "1" || System.getProperty("merfolk.budget.quick") == "1"
        // One untimed pass over everything first, so the timed runs see compiled code.
        if (!quick) for (input in inputs) stages(input, { Control(VIEW_BUDGET) }, { TestTextMeasurer() }) { _, body -> body() }
        val warm = System.nanoTime()
        val sb = StringBuilder()
        sb.append("# render-limits probe, kotlin, ").append(platform).append(", rounds ").append(rounds)
            .append(", warm-up pass ").append((warm - started) / 1_000_000).append(" ms\n")
        sb.append(HEADER).append('\n')
        val names = arrayOf("parse", "scene", "adaptive")
        for ((i, input) in inputs.withIndex()) {
            val stages = probe(input, rounds, quick)
            for (s in 0 until 3) {
                val st = stages[s]
                if (s > 0 && st.wall == Long.MAX_VALUE) continue
                sb.append(input.group).append('\t').append(input.name.replace('\t', ' ').replace('\n', ' ')).append('\t').append(input.source.length)
                    .append('\t').append(names[s]).append('\t').append(st.units).append('\t').append(st.checks)
                    .append('\t').append(st.requests).append('\t').append(st.measured).append('\t').append(st.stopped)
                    .append('\t').append(st.wall).append('\t').append(st.cpu)
                    .append('\t').append(st.gapNs).append('\t').append(st.gapUnits)
                    .append('\t').append(st.tailNs).append('\t').append(st.tailUnits).append('\n')
            }
            if (i % 500 == 0) System.err.println("budget probe: ${i + 1} / ${inputs.size}")
        }
        if (out == null) print(sb) else {
            out.parentFile?.mkdirs()
            out.writeText(sb.toString(), Charsets.UTF_8)
            println("budget probe: wrote ${out.path} (${inputs.size} inputs, ${(System.nanoTime() - started) / 1_000_000} ms)")
        }
        if (sink == -1L) println(sink)
    }

    /** What reading each clock costs here, in nanoseconds per read: the views read one at every check. */
    fun clocks() {
        val n = 2_000_000
        repeat(2) { pass ->
            var acc = 0L
            val t0 = System.nanoTime()
            for (i in 0 until n) acc += System.nanoTime()
            val t1 = System.nanoTime()
            for (i in 0 until n) acc += cpuNow()
            val t2 = System.nanoTime()
            val c = Control(VIEW_BUDGET)
            for (i in 0 until n) c.charge(1)
            val t3 = System.nanoTime()
            if (pass == 1) {
                println("clock\tns_per_read")
                println("wall (System.nanoTime)\t${"%.1f".format((t1 - t0).toDouble() / n)}")
                println("thread cpu\t${"%.1f".format((t2 - t1).toDouble() / n)}")
                println("Control.charge, no check\t${"%.1f".format((t3 - t2).toDouble() / n)}")
            }
            sink += acc
        }
    }
}
