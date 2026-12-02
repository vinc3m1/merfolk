package com.makeramen.merfolk.core.bench

import com.makeramen.merfolk.core.Control
import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.LayoutPolicy
import com.makeramen.merfolk.core.MarkedInline
import com.makeramen.merfolk.core.Merfolk
import com.makeramen.merfolk.core.MermaidMarkdown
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
//    regressions, that charge at least [MEDIAN_UNITS]: enough that a stage's fixed cost is not its time,
//    few enough that there are hundreds of them; chosen by their units, so they are the same stages in
//    every run and both languages, not by their time, which noise moves across the line);
//  - stretch: no render stage may go longer than [G_MS] without a check.
//
// How it measures, so that noise does not fail it (CPU time can only be made longer by noise: another
// process, a cold cache, a compilation, a collection; so the least of several runs is the honest
// estimate, and work the budget does not see stays long in every run):
//
//  - a warm-up pass first, one untimed run of every input (the audit's too), so every code path is
//    compiled and its data in the caches before it is timed; instrumented and plain runs alternate, so
//    the JIT has seen both before it compiles (a kind of run it has not seen would throw away compiled
//    code, and the run after it would go on interpreted for a while: a long stretch that is not the
//    core's);
//  - then [PAIRS] pairs of runs of each input (one for a heavy one), each an instrumented run (a clock
//    read at every check, for the stretches) and a plain run (the same Control and measurer, no clock
//    read): a stage's CPU time is the least of all its runs;
//  - a stage's longest stretch is the least, over its instrumented runs, of each run's longest;
//  - an input with a stage over [CONFIRM_SHARE] of K or G is measured again, up to [CONFIRM_PAIRS] more
//    pairs ([CONFIRM_PAIRS_HEAVY] for a heavy one), until none is, with the calibration workload run
//    beside each pair: it is judged by that calibration (at most [LOCAL_CAP] times the gate's least), so
//    a runner or a JIT that is slower for a while, which slows both, is not taken for uncharged work;
//  - what a stage returns (the model, the scene) is freed after its time is taken: keeping or freeing
//    it is the host's work (a view keeps the scene it draws; on the JVM a collector frees it on its own
//    threads), not the render's;
//  - times are thread CPU time (load moves it little; a busy runner's wall time is several times it),
//    and the absolute ones ([MIN_STAGE_MS], [G_MS]) are on the reference machine: divided by the
//    calibration workload's least CPU time here (over runs before, between and after the inputs, and
//    the wall-time check's) and multiplied by its least there ([CALIBRATION_REF_NS]), so a machine's
//    speed cancels out. The per-unit check is a ratio of two times made here, so it needs no
//    calibration.
//
// An input whose work is known not to be charged or checked yet (tools/perf/coverage-exceptions.tsv,
// with its numbers and why) is reported, not failed; one listed whose stages are all under two thirds
// of K and G is named, so the list can shrink.
//
// K and G come from the data (docs/testing.md, "Performance gate"): over every input, the stages that
// charge their work spend at most 15 to 27 times the corpus's median per unit, and those that do not
// at least 60 (a kanban ticket's parse, near 1 ms) and mostly hundreds to thousands; K = 50 sits in
// that gap, about twice the highest charged stage. G = 10 ms is about 0.25 s on an A53-class phone and
// 40 ms on an iPhone 8; the longest stretch of an input not listed is at most half of it in every run.

internal object Coverage {
    /** A stage may spend at most this many times the corpus's median time per unit. */
    const val K = 50.0

    /** The longest stretch without a check, in milliseconds of CPU time on the reference machine. */
    const val G_MS = 10.0

    /** Only stages at least this long (reference milliseconds) are held to [K]: below it a stage's fixed cost is its time. */
    const val MIN_STAGE_MS = 1.0

    /** The corpus's median time per unit is over its stages that charge at least this many units (721 of them on 2026-12-01). */
    const val MEDIAN_UNITS = 256L

    /**
     * The calibration workload's ([Gate.calibrationWork]) least CPU time on the reference machine, an M5
     * Pro (HotSpot 25), in nanoseconds: the median of the gate's own measure there in five runs on
     * 2026-12-01, at a load average of 4 to 10 (1,107 to 1,314 us).
     */
    const val CALIBRATION_REF_NS = 1_215_000.0

    /** Pairs of runs (one instrumented, one plain) of each input after the warm-up; a heavy input gets one. */
    private const val PAIRS = 2

    /** An input whose first measured run took longer than this (CPU nanoseconds here) is heavy. */
    private const val HEAVY_NS = 100_000_000L

    /** A stage over this share of K or G after its runs is measured again. */
    private const val CONFIRM_SHARE = 0.5

    /** At most this many more pairs of runs to confirm a stage over [CONFIRM_SHARE] of K or G; of a heavy input, [CONFIRM_PAIRS_HEAVY]. */
    private const val CONFIRM_PAIRS = 4
    private const val CONFIRM_PAIRS_HEAVY = 2

    /**
     * An input measured again is judged with the calibration workload's least run beside its runs, at most
     * this many times the gate's least: a machine or a JIT that is slower for a while slows both.
     */
    private const val LOCAL_CAP = 2.0

    /** A calibration run between every this many inputs. */
    private const val CALIBRATE_EVERY = 250

    /** A listed input whose stages are all under this share of K and G is named as one to take off the list. */
    private const val LISTED_SHARE = 2.0 / 3.0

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

    /** Records the CPU time at each check of one stage, keeping only the longest stretch; [recording] false for a plain run. */
    private class Stretch(private val recording: Boolean) {
        var checks = 0L
        var last = 0L
        var longest = 0L

        fun start() {
            if (!recording) return
            checks = 0
            last = cpuNow()
            longest = 0
        }

        fun check() {
            if (!recording) return
            val t = cpuNow()
            if (t - last > longest) longest = t - last
            last = t
            checks++
        }

        fun end() {
            if (!recording) return
            val t = cpuNow()
            if (t - last > longest) longest = t - last
        }
    }

    /**
     * One run of [c]'s stages. [instrumented]: each stage's Control records its checks and the measurer
     * counts its text, into [out]; otherwise only CPU time. Both kinds of run use the same Control (with
     * a check) and the same measurer, so they run the same code; a plain run reads no clock at a check.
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
        val stretch = Stretch(instrumented)
        val counting = Budget.Counting()

        fun control(): Control = Control(Budget.VIEW_BUDGET) {
            stretch.check()
            false
        }

        // Returns what [body] returns, so the caller frees it after the stage's time is taken.
        fun <T> around(stage: Stage, control: Control, body: () -> T): T {
            counting.requests = 0
            counting.units = 0
            stretch.start()
            val c0 = cpuNow()
            val result = body()
            val c1 = cpuNow()
            stretch.end()
            stage.ran = true
            // Both kinds of run count (reading the clock at each check costs a little), so one slow
            // run, a compilation or a collection, is not taken for uncharged work.
            if (c1 - c0 < stage.cpu) stage.cpu = c1 - c0
            if (instrumented) {
                stage.units = control.workUsed
                stage.checks = stretch.checks
                stage.requests = counting.requests
                stage.measured = counting.units
                stage.stopped = control.stopReason != null
                if (stretch.longest < stage.gap) stage.gap = stretch.longest
            }
            return result
        }
        val parseControl = control()
        val parsed = around(out[0], parseControl) { merfolk.parse(c.source, control = parseControl) }
        val m: DiagramModel = parsed.model ?: return
        val sceneControl = control()
        val scene = around(out[1], sceneControl) { merfolk.scene(m, counting, control = sceneControl) }
        sink += scene.scene?.ops?.size ?: 0
        val adaptiveControl = control()
        val adaptive = around(out[2], adaptiveControl) {
            merfolk.scene(m, counting, control = adaptiveControl, viewport = phone, policy = LayoutPolicy.ADAPTIVE)
        }
        sink += adaptive.scene?.ops?.size ?: 0
    }

    /** What the last [measure] did, for the report: how long each part took and how many inputs it measured again. */
    private var phases = ""

    /** Each input's calibration beside the runs that measured it again (its least CPU time), or [Long.MAX_VALUE]. */
    private var local = LongArray(0)

    /**
     * Each input's stages: units and checks (one instrumented run), and, with [timed], CPU time and
     * stretches (the warm-up, the pairs of runs and the confirmations above). [calibrations] gets the
     * calibration workload's CPU time of each of its runs.
     */
    fun measure(cases: List<Gate.Case>, timed: Boolean, calibrations: MutableList<Long>): List<Array<Stage>> {
        val result = ArrayList<Array<Stage>>(cases.size)
        val heavy = BooleanArray(cases.size)
        local = LongArray(cases.size) { Long.MAX_VALUE }
        val t0 = System.nanoTime()
        if (timed) {
            for ((i, c) in cases.withIndex()) run(c, Array(3) { Stage() }, i % 2 == 0)
        }
        val t1 = System.nanoTime()
        for ((i, c) in cases.withIndex()) {
            if (timed && i % CALIBRATE_EVERY == 0) calibrate(calibrations)
            val stages = Array(3) { Stage() }
            val c0 = cpuNow()
            run(c, stages, true)
            heavy[i] = cpuNow() - c0 > HEAVY_NS
            if (timed) {
                run(c, stages, false)
                if (!heavy[i]) {
                    repeat(PAIRS - 1) {
                        run(c, stages, true)
                        run(c, stages, false)
                    }
                }
            }
            result.add(stages)
            if (timed && i % 1000 == 0) System.err.println("perf gate ($LANGUAGE): coverage ${i + 1} / ${cases.size}")
        }
        if (!timed) return result
        calibrate(calibrations)
        val t2 = System.nanoTime()
        val confirmed = confirm(cases, result, heavy, calibrations)
        calibrate(calibrations)
        val t3 = System.nanoTime()
        phases = "warm-up ${fmt("%.1f", (t1 - t0) / 1e9)} s, ${PAIRS} pairs of runs ${fmt("%.1f", (t2 - t1) / 1e9)} s (${heavy.count { it }} heavy inputs: one), " +
            "$confirmed inputs measured again ${fmt("%.1f", (t3 - t2) / 1e9)} s" + beside(calibrations)
        return result
    }

    /**
     * Measures again, a pair of runs at a time, each input with a stage over [CONFIRM_SHARE] of K or G,
     * until none is or [CONFIRM_PAIRS] more pairs ran, with three calibration runs before each pair (the
     * input's [local] calibration). Returns how many inputs it measured again.
     */
    private fun confirm(cases: List<Gate.Case>, stages: List<Array<Stage>>, heavy: BooleanArray, calibrations: List<Long>): Int {
        val b = basis(cases, stages, calibrations)
        var count = 0
        for ((i, c) in cases.withIndex()) {
            if (!over(b, c, stages[i], CONFIRM_SHARE, b.toRef)) continue
            count++
            var pairs = if (heavy[i]) CONFIRM_PAIRS_HEAVY else CONFIRM_PAIRS
            while (pairs > 0 && over(b, c, stages[i], CONFIRM_SHARE, toRef(b, i))) {
                repeat(3) {
                    val c0 = cpuNow()
                    sink += Gate.calibrationWork()
                    local[i] = minOf(local[i], cpuNow() - c0)
                }
                run(c, stages[i], true)
                run(c, stages[i], false)
                pairs--
            }
        }
        return count
    }

    /** How much slower than the gate's least the calibration beside the inputs measured again ran, at most, for the report. */
    private fun beside(calibrations: List<Long>): String {
        var most = 0L
        for (l in local) if (l != Long.MAX_VALUE && l > most) most = l
        if (most == 0L) return ""
        return " (the calibration beside them at most ${fmt("%.2f", most.toDouble() / calibrations.min())} times the least)"
    }

    /** Three runs of the calibration workload, each one's CPU time into [calibrations]. */
    private fun calibrate(calibrations: MutableList<Long>) {
        repeat(3) {
            val c0 = cpuNow()
            sink += Gate.calibrationWork()
            calibrations.add(cpuNow() - c0)
        }
    }

    /** What the check compares with: the calibration (its least run), the factor to the reference machine, and the corpus's median time per unit. */
    private class Basis(val calibration: Double, val toRef: Double, val minStage: Double, val median: Double, val medianStages: Int)

    private fun basis(cases: List<Gate.Case>, stages: List<Array<Stage>>, calibrations: List<Long>): Basis {
        val calibration = calibrations.min().toDouble()
        val toRef = CALIBRATION_REF_NS / calibration
        val perUnit = ArrayList<Double>()
        for ((i, c) in cases.withIndex()) {
            if (!legitimate(c)) continue
            for (s in stages[i]) if (s.ran && s.units >= MEDIAN_UNITS) perUnit.add(s.cpu.toDouble() / s.units)
        }
        perUnit.sort()
        val median = if (perUnit.isEmpty()) 1.0 else perUnit[perUnit.size / 2]
        return Basis(calibration, toRef, MIN_STAGE_MS * 1e6 / toRef, median, perUnit.size)
    }

    /**
     * The factor from CPU time here to the reference machine's for input [i]: by its [local] calibration
     * when it was measured again (never less than the gate's least, nor more than [LOCAL_CAP] times it),
     * else by the gate's.
     */
    private fun toRef(b: Basis, i: Int): Double {
        val l = local[i]
        if (l == Long.MAX_VALUE) return b.toRef
        return CALIBRATION_REF_NS / minOf(maxOf(l.toDouble(), b.calibration), LOCAL_CAP * b.calibration)
    }

    /** [s]'s time per unit as a multiple of the corpus's median ([Double.POSITIVE_INFINITY] for a stage that charged nothing). */
    private fun ratio(b: Basis, s: Stage): Double = if (s.units > 0) s.cpu.toDouble() / s.units / b.median else Double.POSITIVE_INFINITY

    /** Whether a stage of [c] is over [share] of K (a stage held to it) or of G (a render's stretch, at [toRef]). */
    private fun over(b: Basis, c: Gate.Case, stages: Array<Stage>, share: Double, toRef: Double): Boolean {
        for (s in stages) {
            if (!s.ran) continue
            if (s.cpu >= b.minStage && ratio(b, s) > share * K) return true
            if (c.kind == Kind.RENDER && s.gap * toRef / 1e6 > share * G_MS) return true
        }
        return false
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
        val b = basis(cases, stages, calibrations)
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
                val ms = s.cpu * toRef(b, i) / 1e6
                val ratio = ratio(b, s)
                val gapMs = s.gap * toRef(b, i) / 1e6
                rows.append(c.key).append('\t').append(name).append('\t').append(s.units).append('\t').append(s.checks)
                    .append('\t').append(s.cpu).append('\t').append(if (c.kind == Kind.RENDER) s.gap else 0).append('\t')
                    .append(fmt("%.3f", ms)).append('\t').append(fmt("%.2f", if (s.cpu >= b.minStage) ratio else 0.0)).append('\t')
                    .append(fmt("%.3f", if (c.kind == Kind.RENDER) gapMs else 0.0)).append('\n')
                if (s.cpu >= b.minStage) {
                    held++
                    if (c.key !in exceptions) ratios.add(Triple(ratio, c.key, name))
                    if (ratio > K) {
                        val message = "${c.key} $name: ${fmt("%.1f", ms)} ms for ${s.units} units, ${fmt("%.0f", s.cpu.toDouble() / maxOf(1L, s.units))} ns a unit here, " +
                            "${fmt("%.0f", ratio)}x the corpus median of ${fmt("%.0f", b.median)} ns (limit ${fmt("%.0f", K)}x)"
                        report(c.key, "per-unit", message)
                    }
                }
                if (c.kind == Kind.RENDER) {
                    if (c.key !in exceptions) gaps.add(Triple(gapMs, c.key, name))
                    if (gapMs > G_MS) {
                        val message = "${c.key} $name: ${fmt("%.1f", gapMs)} ms without a check (limit ${fmt("%.0f", G_MS)} ms), " +
                            "${s.checks} checks in ${fmt("%.1f", ms)} ms for ${s.units} units"
                        report(c.key, "stretch", message)
                    }
                }
            }
        }
        val keys = HashMap<String, Int>()
        for ((i, c) in cases.withIndex()) keys[c.key] = i
        for (e in exceptions) {
            val i = keys[e]
            if (i == null) {
                failures.add("coverage: coverage-exceptions.tsv lists $e, which is not an input of the gate")
            } else if (!over(b, cases[i], stages[i], LISTED_SHARE, toRef(b, i))) {
                notes.add("coverage: listed, but every stage is under two thirds of K and G here: $e (take it off coverage-exceptions.tsv once both languages agree)")
            }
        }
        ratios.sortByDescending { it.first }
        gaps.sortByDescending { it.first }
        val spread = calibrations.sorted()
        println("perf gate ($LANGUAGE): coverage: calibration ${fmt("%.0f", b.calibration / 1000)} us CPU, the least of ${spread.size} runs (median ${fmt("%.0f", spread[spread.size / 2] / 1000.0)}; " +
            "reference ${fmt("%.0f", CALIBRATION_REF_NS / 1000)} us); corpus median ${fmt("%.0f", b.median)} ns a unit over its ${b.medianStages} stages of $MEDIAN_UNITS units or more; " +
            "$held stages of ${fmt("%.0f", MIN_STAGE_MS)} ms or more held to ${fmt("%.0f", K)}x; $known stage checks over K or G on the ${exceptions.size} inputs coverage-exceptions.tsv lists")
        if (phases.isNotEmpty()) println("perf gate ($LANGUAGE): coverage: $phases")
        println("perf gate ($LANGUAGE): coverage: highest time per unit, inputs not listed: " + ratios.take(8).joinToString("; ") { "${it.second} ${it.third} ${fmt("%.1f", it.first)}x" })
        println("perf gate ($LANGUAGE): coverage: longest stretches without a check, inputs not listed (reference ms): " + gaps.take(8).joinToString("; ") { "${it.second} ${it.third} ${fmt("%.2f", it.first)}" })
        if (out != null) {
            out.mkdirs()
            File(out, "coverage-$LANGUAGE.tsv").writeText(
                "# budget coverage, $LANGUAGE: calibration ${fmt("%.0f", b.calibration)} ns (reference ${fmt("%.0f", CALIBRATION_REF_NS)}), corpus median ${fmt("%.1f", b.median)} ns a unit\n" +
                    "input\tstage\tunits\tchecks\tcpu_ns\tgap_ns\tref_ms\tratio\tgap_ref_ms\n" + rows,
                Charsets.UTF_8,
            )
        }
    }

    private const val LANGUAGE = "kotlin"

    private fun fmt(format: String, value: Double): String = format.format(Locale.ROOT, value)
}
