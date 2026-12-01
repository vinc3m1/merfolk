package com.makeramen.merfolk.core.bench

import com.makeramen.merfolk.core.Control
import com.makeramen.merfolk.core.LayoutPolicy
import com.makeramen.merfolk.core.MarkedInline
import com.makeramen.merfolk.core.Merfolk
import com.makeramen.merfolk.core.MermaidMarkdown
import com.makeramen.merfolk.core.TestTextMeasurer
import com.makeramen.merfolk.core.Viewport
import com.makeramen.merfolk.core.WidthClass
import java.io.File
import java.lang.management.ManagementFactory
import java.util.Locale

// The performance gate's budget coverage check (docs/testing.md, "Performance gate";
// docs/design/2026-12-01-render-limits.md, test plan item 1): the Kotlin twin of
// swift/Bench/Coverage.swift. Port changes line by line.
//
// Work units are a bound on time only if every loop charges in proportion to its time and checks
// often. For every input of the gate (the conformance corpus, the hostile set, the render-limits
// audit's inputs, the scale and regression inputs, and the coverage entries of work that is not a
// render), stage by stage (the lenient parse, the as-authored scene, the adaptive scene at 390 points,
// each with its own Control at the views' budget), it measures the thread's CPU time and the longest
// stretch of CPU time between two of the Control's checks (or between a stage's start or end and its
// nearest check). Then:
//
//  - time per unit: a stage of at least [MIN_STAGE_MS] must spend at most [K] times the corpus's
//    median time per unit (the median over the stages of the conformance corpus, less its fuzz
//    regressions, of at least [MEDIAN_STAGE_MS]: long enough that a stage's fixed cost is not its time,
//    short enough that there are hundreds of them);
//  - stretch: no render stage may go longer than [G_MS] without a check.
//
// Times are thread CPU time (load moves it little; a busy runner's wall time is several times it),
// and the absolute ones ([MIN_STAGE_MS], [G_MS]) are on the reference machine: divided by the
// calibration workload's CPU time here and multiplied by its time there ([CALIBRATION_REF_NS]), so a
// machine's speed cancels out. The per-unit check is a ratio of two times made here, so it needs no
// calibration. An input whose work is known not to be charged or checked yet (tools/perf/
// coverage-exceptions.tsv, with its numbers and why) is reported, not failed.
//
// K and G come from the data (docs/testing.md, "Performance gate"): over every input, the stages that
// charge their work spend at most 27 times the corpus's median per unit (15 to 27, both languages,
// every run), and those that do not at least 60 (a kanban ticket's parse, near 1 ms) and mostly
// hundreds to thousands; K = 50 sits in that gap, about twice the highest charged stage. Stretches without a check run on from 2 ms to 20 ms in Swift at the limits
// with no gap between them, so G = 10 ms (about 0.25 s on an A53-class phone, 40 ms on an iPhone 8),
// and every input over two thirds of K or G here is listed, so noise alone does not fail the gate.

internal object Coverage {
    /** A stage may spend at most this many times the corpus's median time per unit. */
    const val K = 50.0

    /** The longest stretch without a check, in milliseconds of CPU time on the reference machine. */
    const val G_MS = 10.0

    /** Only stages at least this long (reference milliseconds) are held to [K]: below it a stage's fixed cost is its time. */
    const val MIN_STAGE_MS = 1.0

    /** The corpus's median time per unit is over its stages at least this long (reference milliseconds). */
    const val MEDIAN_STAGE_MS = 0.1

    /**
     * The calibration workload's ([Gate.calibrationWork]) CPU time on the reference machine, an M5 Pro
     * (HotSpot 25), in nanoseconds: the gate's own measure there on 2026-12-01, at a load average of 40.
     */
    const val CALIBRATION_REF_NS = 1_460_000.0

    /** An input whose stages took longer than this (CPU nanoseconds here) in its first run is timed once more, not three times. */
    private const val HEAVY_NS = 100_000_000L

    private val merfolk = Merfolk()
    private val phone = Viewport(WidthClass.of(390.0))
    private val bean = ManagementFactory.getThreadMXBean()

    fun cpuNow(): Long = bean.currentThreadCpuTime

    /** What a gate input is: a render (three stages), or work that is not a render (one stage). */
    enum class Kind(val stages: List<String>) {
        RENDER(listOf("parse", "scene", "adaptive")),
        LEXER(listOf("lex")),
        VALIDATE(listOf("validate")),
        MARKDOWN(listOf("split")),
    }

    /** One stage's numbers: work units, checks, measure requests and measured UTF-16 units, CPU time, and the longest stretch without a check. */
    class Stage {
        var units = 0L
        var checks = 0L
        var requests = 0L
        var measured = 0L
        var stopped = false
        var cpu = Long.MAX_VALUE
        var gap = Long.MAX_VALUE
        var ran = false
    }

    /** Records the CPU time at each check of one stage, keeping only the longest stretch. */
    private class Stretch {
        var checks = 0L
        var last = 0L
        var longest = 0L

        fun start() {
            checks = 0
            last = cpuNow()
            longest = 0
        }

        fun check() {
            val t = cpuNow()
            if (t - last > longest) longest = t - last
            last = t
            checks++
        }

        fun end() {
            val t = cpuNow()
            if (t - last > longest) longest = t - last
        }
    }

    /**
     * One run of [c]'s stages. [instrumented]: each stage's Control records its checks and the measurer
     * counts its text, into [out]; otherwise a plain Control and the test measurer, and only CPU time.
     */
    fun run(c: Gate.Case, out: Array<Stage>, instrumented: Boolean) {
        when (c.kind) {
            Kind.RENDER -> render(c, out, instrumented)
            Kind.LEXER -> single(out[0], instrumented) {
                val control = Control()
                MarkedInline.lex(c.source, StringBuilder(), ArrayList(), control)
                control.workUsed
            }
            Kind.VALIDATE -> single(out[0], instrumented) {
                val v = merfolk.validate(c.source)
                sink += v.toPromptText().length + v.toJson().length
                c.source.length.toLong()
            }
            Kind.MARKDOWN -> single(out[0], instrumented) {
                sink += MermaidMarkdown.split(c.source, false).size
                c.source.length.toLong()
            }
        }
    }

    @Volatile
    private var sink = 0L

    private inline fun single(stage: Stage, instrumented: Boolean, body: () -> Long) {
        val c0 = cpuNow()
        val units = body()
        val c1 = cpuNow()
        stage.ran = true
        if (c1 - c0 < stage.cpu) stage.cpu = c1 - c0
        if (instrumented) {
            stage.units = units
            stage.checks = 1
            stage.gap = 0
        }
    }

    private fun render(c: Gate.Case, out: Array<Stage>, instrumented: Boolean) {
        val stretch = Stretch()
        val counting = Budget.Counting()
        val plain = TestTextMeasurer()

        fun control(): Control = if (instrumented) Control(Budget.VIEW_BUDGET) { stretch.check(); false } else Control(Budget.VIEW_BUDGET)

        fun around(stage: Stage, control: Control, body: () -> Unit) {
            counting.requests = 0
            counting.units = 0
            if (instrumented) stretch.start()
            val c0 = cpuNow()
            body()
            val c1 = cpuNow()
            stage.ran = true
            // The instrumented runs' time counts too (reading the clock at each check costs a little),
            // so one slow run, a compilation or a collection, is not taken for uncharged work.
            if (c1 - c0 < stage.cpu) stage.cpu = c1 - c0
            if (instrumented) {
                stretch.end()
                stage.units = control.workUsed
                stage.checks = stretch.checks
                stage.requests = counting.requests
                stage.measured = counting.units
                stage.stopped = control.stopReason != null
                if (stretch.longest < stage.gap) stage.gap = stretch.longest
            }
        }
        val measurer = if (instrumented) counting else plain
        val parseControl = control()
        var model: com.makeramen.merfolk.core.DiagramModel? = null
        around(out[0], parseControl) { model = merfolk.parse(c.source, control = parseControl).model }
        val m = model ?: return
        val sceneControl = control()
        around(out[1], sceneControl) { sink += merfolk.scene(m, measurer, control = sceneControl).scene?.ops?.size ?: 0 }
        val adaptiveControl = control()
        around(out[2], adaptiveControl) {
            sink += merfolk.scene(m, measurer, control = adaptiveControl, viewport = phone, policy = LayoutPolicy.ADAPTIVE).scene?.ops?.size ?: 0
        }
    }

    /** Each input's stages: units and checks (one instrumented run), and, with [timed], CPU time and stretches. */
    fun measure(cases: List<Gate.Case>, timed: Boolean, calibrations: MutableList<Long>): List<Array<Stage>> {
        val result = ArrayList<Array<Stage>>(cases.size)
        if (timed) {
            // One untimed pass first, so the timed runs see compiled code; the audit's inputs, which
            // take up to seconds, warm themselves.
            for (c in cases) if (c.family != "audit") run(c, Array(3) { Stage() }, false)
        }
        for ((i, c) in cases.withIndex()) {
            if (timed && i % 250 == 0) calibrations.add(calibration())
            val stages = Array(3) { Stage() }
            val c0 = cpuNow()
            run(c, stages, true)
            val first = cpuNow() - c0
            if (timed) {
                // A second instrumented run, warm (the first may be the input's first), for the stretches.
                run(c, stages, true)
                repeat(if (first > HEAVY_NS) 1 else 3) { run(c, stages, false) }
            }
            result.add(stages)
            if (timed && i % 1000 == 0) System.err.println("perf gate (kotlin): coverage ${i + 1} / ${cases.size}")
        }
        if (timed) calibrations.add(calibration())
        return result
    }

    /** The calibration workload's best CPU time of three runs, in nanoseconds. */
    fun calibration(): Long {
        var best = Long.MAX_VALUE
        repeat(3) {
            val c0 = cpuNow()
            sink += Gate.calibrationWork()
            val t = cpuNow() - c0
            if (t < best) best = t
        }
        return best
    }

    /** The inputs tools/perf/coverage-exceptions.tsv lists (its first column). */
    fun readExceptions(file: File): Set<String> {
        if (!file.isFile) return emptySet()
        val result = LinkedHashSet<String>()
        for (line in file.readLines(Charsets.UTF_8)) {
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("input\t")) continue
            result.add(line.substringBefore('\t'))
        }
        return result
    }

    private fun legitimate(c: Gate.Case): Boolean = c.corpus && c.family != "fuzz-regressions" && c.kind == Kind.RENDER

    /** The coverage check: fails [failures] for each stage over [K] or [G_MS] of an input tools/perf/coverage-exceptions.tsv does not list. */
    fun check(
        cases: List<Gate.Case>,
        stages: List<Array<Stage>>,
        calibrations: List<Long>,
        exceptions: Set<String>,
        failures: MutableList<String>,
        notes: MutableList<String>,
        out: File?,
    ) {
        val calibration = calibrations.sorted()[calibrations.size / 2].toDouble()
        val toRef = CALIBRATION_REF_NS / calibration
        val minStage = MIN_STAGE_MS * 1e6 / toRef
        val medianStage = MEDIAN_STAGE_MS * 1e6 / toRef
        val perUnit = ArrayList<Double>()
        for ((i, c) in cases.withIndex()) {
            if (!legitimate(c)) continue
            for (s in stages[i]) if (s.ran && s.units > 0 && s.cpu >= medianStage) perUnit.add(s.cpu.toDouble() / s.units)
        }
        perUnit.sort()
        val median = if (perUnit.isEmpty()) 1.0 else perUnit[perUnit.size / 2]
        var known = 0

        fun report(key: String, check: String, message: String) {
            if (key in exceptions) {
                known++
                notes.add("coverage: known ($check): $message")
            } else {
                failures.add("coverage ($check): $message")
            }
        }
        val ratios = ArrayList<Triple<Double, String, String>>()
        val gaps = ArrayList<Triple<Double, String, String>>()
        val rows = StringBuilder()
        var held = 0
        for ((i, c) in cases.withIndex()) {
            for ((k, name) in c.kind.stages.withIndex()) {
                val s = stages[i][k]
                if (!s.ran) continue
                val ms = s.cpu * toRef / 1e6
                val ratio = if (s.units > 0) s.cpu.toDouble() / s.units / median else Double.POSITIVE_INFINITY
                val gapMs = s.gap * toRef / 1e6
                rows.append(c.key).append('\t').append(name).append('\t').append(s.units).append('\t').append(s.checks)
                    .append('\t').append(s.cpu).append('\t').append(if (c.kind == Kind.RENDER) s.gap else 0).append('\t')
                    .append(fmt("%.3f", ms)).append('\t').append(fmt("%.2f", if (s.cpu >= minStage) ratio else 0.0)).append('\t')
                    .append(fmt("%.3f", if (c.kind == Kind.RENDER) gapMs else 0.0)).append('\n')
                if (s.cpu >= minStage) {
                    held++
                    ratios.add(Triple(ratio, c.key, name))
                    if (ratio > K) {
                        val message = "${c.key} $name: ${fmt("%.1f", ms)} ms for ${s.units} units, ${fmt("%.0f", s.cpu.toDouble() / maxOf(1L, s.units))} ns a unit here, " +
                            "${fmt("%.0f", ratio)}x the corpus median of ${fmt("%.0f", median)} ns (limit ${fmt("%.0f", K)}x)"
                        report(c.key, "per-unit", message)
                    }
                }
                if (c.kind == Kind.RENDER) {
                    gaps.add(Triple(gapMs, c.key, name))
                    if (gapMs > G_MS) {
                        val message = "${c.key} $name: ${fmt("%.1f", gapMs)} ms without a check (limit ${fmt("%.0f", G_MS)} ms), " +
                            "${s.checks} checks in ${fmt("%.1f", ms)} ms for ${s.units} units"
                        report(c.key, "stretch", message)
                    }
                }
            }
        }
        val keys = cases.mapTo(HashSet()) { it.key }
        for (e in exceptions) if (e !in keys) failures.add("coverage: coverage-exceptions.tsv lists $e, which is not an input of the gate")
        ratios.sortByDescending { it.first }
        gaps.sortByDescending { it.first }
        println("perf gate ($LANGUAGE): coverage: calibration ${fmt("%.0f", calibration / 1000)} us CPU (reference ${fmt("%.0f", CALIBRATION_REF_NS / 1000)} us); " +
            "corpus median ${fmt("%.0f", median)} ns a unit over ${perUnit.size} stages of ${fmt("%.1f", MEDIAN_STAGE_MS)} ms or more; $held stages of ${fmt("%.0f", MIN_STAGE_MS)} ms or more held to ${fmt("%.0f", K)}x; " +
            "$known stage checks over K or G on the ${exceptions.size} inputs coverage-exceptions.tsv lists")
        println("perf gate ($LANGUAGE): coverage: highest time per unit: " + ratios.take(8).joinToString("; ") { "${it.second} ${it.third} ${fmt("%.1f", it.first)}x" })
        println("perf gate ($LANGUAGE): coverage: longest stretches without a check (reference ms): " + gaps.take(8).joinToString("; ") { "${it.second} ${it.third} ${fmt("%.2f", it.first)}" })
        if (out != null) {
            out.mkdirs()
            File(out, "coverage-$LANGUAGE.tsv").writeText(
                "# budget coverage, $LANGUAGE: calibration ${fmt("%.0f", calibration)} ns (reference ${fmt("%.0f", CALIBRATION_REF_NS)}), corpus median ${fmt("%.1f", median)} ns a unit\n" +
                    "input\tstage\tunits\tchecks\tcpu_ns\tgap_ns\tref_ms\tratio\tgap_ref_ms\n" + rows,
                Charsets.UTF_8,
            )
        }
    }

    private const val LANGUAGE = "kotlin"

    private fun fmt(format: String, value: Double): String = format.format(Locale.ROOT, value)
}
