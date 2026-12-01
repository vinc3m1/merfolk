package com.makeramen.merfolk.core.bench

import com.makeramen.merfolk.core.Control
import com.makeramen.merfolk.core.LayoutPolicy
import com.makeramen.merfolk.core.Merfolk
import com.makeramen.merfolk.core.TestTextMeasurer
import com.makeramen.merfolk.core.Viewport
import com.makeramen.merfolk.core.WidthClass
import java.io.File
import java.util.Locale

// The performance gate (docs/testing.md, "Performance, size, coverage and mutation gates"): the Kotlin
// twin of swift/Bench/Gate.swift. Port changes line by line.
//
// Two checks against baselines committed in tools/perf/:
//
//  - work units (work-units.tsv, shared with Swift): the units a Control is charged for parse, the
//    as-authored scene and the adaptive scene at 390 points, per input. Deterministic and the same in
//    both languages, so the check is exact and noise-free: any difference fails (like the API dumps),
//    and growth past WORK_FAMILY_MARGIN for a family or WORK_CASE_MARGIN for one input is called out
//    as a regression.
//  - wall time (time-kotlin.tsv): the fastest of a few rounds per input, summed per family, divided by
//    a fixed calibration workload timed in the same process so a faster or slower machine moves both.
//    CI machines are noisy, so it only fails on a large regression (TIME_FAMILY_MARGIN).
//
// The inputs are every source.mmd of the Mermaid oracle corpora (conformance/fixtures/mermaid-*) plus
// generated scale inputs (Scale below), so a change that is fine on small diagrams but grows faster
// than linearly shows too, and the regressions of work the budget once did not see (Regressions).
//
//   ./gradlew :merfolk-core:perfGate                   check
//   ./gradlew :merfolk-core:perfGate -Pperf.update     rewrite work-units.tsv and time-kotlin.tsv

internal object Gate {
    /** A family's units may grow by this fraction before the gate fails. */
    const val WORK_FAMILY_MARGIN = 0.10

    /** One input's units may grow by this fraction (and [WORK_CASE_FLOOR] units) before the gate fails. */
    const val WORK_CASE_MARGIN = 0.50
    const val WORK_CASE_FLOOR = 1000L

    /** A family's calibrated time may grow by this factor (and [TIME_FLOOR_US]) before the gate fails. */
    const val TIME_FAMILY_MARGIN = 3.0

    /** All inputs' calibrated time may grow by this factor before the gate fails. */
    const val TIME_TOTAL_MARGIN = 2.0
    const val TIME_FLOOR_US = 2000.0

    private val merfolk = Merfolk()
    private val measurer = TestTextMeasurer()
    private val phone = Viewport(WidthClass.of(390.0))

    class Case(val family: String, val name: String, val source: String) {
        val key get() = "$family/$name"
    }

    @Volatile
    private var sink = 0L

    fun run(fixturesDir: File, baselineDir: File, update: Boolean, rounds: Int, warmups: Int): Int {
        val cases = cases(fixturesDir)
        val units = cases.map(::units)
        val (times, calibration) = time(cases, rounds, warmups)
        val workFile = baselineDir.resolve("work-units.tsv")
        val timeFile = baselineDir.resolve("time-${LANGUAGE}.tsv")
        val timeNow = familyTimes(cases, times)
        if (update) {
            baselineDir.mkdirs()
            workFile.writeText(workText(cases, units), Charsets.UTF_8)
            timeFile.writeText(timeText(timeNow, calibration), Charsets.UTF_8)
            println("perf gate ($LANGUAGE): wrote ${workFile.path} (${cases.size} inputs) and ${timeFile.path}")
            return 0
        }
        // MERFOLK_PERF_OUT=<dir>: also write what this run measured there (CI uploads it), so a
        // baseline can be taken from a CI machine.
        System.getenv("MERFOLK_PERF_OUT")?.let { out ->
            File(out).mkdirs()
            File(out, "work-units.tsv").writeText(workText(cases, units), Charsets.UTF_8)
            File(out, "time-$LANGUAGE.tsv").writeText(timeText(timeNow, calibration), Charsets.UTF_8)
        }
        val failures = ArrayList<String>()
        val notes = ArrayList<String>()
        checkWork(cases, units, readWork(workFile), failures, notes)
        checkTime(timeNow, calibration, readTime(timeFile), failures, notes)
        notes.forEach { println(it) }
        if (failures.isEmpty()) {
            println("perf gate ($LANGUAGE): passed (${cases.size} inputs; calibration ${"%.0f".format(calibration)} us)")
            return 0
        }
        System.err.println("perf gate ($LANGUAGE): ${failures.size} failure(s):")
        failures.forEach { System.err.println("  $it") }
        System.err.println("If the change is intended, run ./gradlew :merfolk-core:perfGate -Pperf.update and commit tools/perf/ (docs/testing.md).")
        return 1
    }

    private const val LANGUAGE = "kotlin"

    fun cases(fixturesDir: File): List<Case> {
        val result = ArrayList<Case>()
        val families = fixturesDir.listFiles { f -> f.isDirectory && f.name.startsWith("mermaid-") }.orEmpty().sortedBy { it.name }
        for (family in families) {
            for (fixture in family.listFiles { f -> f.isDirectory }.orEmpty().sortedBy { it.name }) {
                val source = fixture.resolve("source.mmd")
                if (source.isFile) result.add(Case(family.name.removePrefix("mermaid-"), fixture.name, source.readText(Charsets.UTF_8)))
            }
        }
        for ((name, source) in Scale.cases()) result.add(Case("scale", name, source))
        for ((name, source) in Regressions.cases()) result.add(Case("regression", name, source))
        return result
    }

    /** Units charged for parse, the as-authored scene and the adaptive scene, each with its own Control. */
    fun units(c: Case): LongArray {
        val parseControl = Control()
        val model = merfolk.parse(c.source, control = parseControl).model ?: return longArrayOf(parseControl.workUsed, 0, 0)
        val sceneControl = Control()
        merfolk.scene(model, measurer, control = sceneControl)
        val adaptiveControl = Control()
        merfolk.scene(model, measurer, control = adaptiveControl, viewport = phone, policy = LayoutPolicy.ADAPTIVE)
        return longArrayOf(parseControl.workUsed, sceneControl.workUsed, adaptiveControl.workUsed)
    }

    /**
     * The fastest round per input, in microseconds (parse + scene + adaptive scene), and the fastest
     * calibration run: three runs before each round, so a machine that slows down part way through
     * slows both.
     */
    private fun time(cases: List<Case>, rounds: Int, warmups: Int): Pair<DoubleArray, Double> {
        val best = LongArray(cases.size) { Long.MAX_VALUE }
        var bestCalibration = Long.MAX_VALUE
        for (round in -warmups until rounds) {
            repeat(3) {
                val t0 = System.nanoTime()
                sink += calibrationWork()
                val t = System.nanoTime() - t0
                if (round >= 0 && t < bestCalibration) bestCalibration = t
            }
            for ((i, c) in cases.withIndex()) {
                val t0 = System.nanoTime()
                val model = merfolk.parse(c.source).model
                if (model != null) {
                    sink += merfolk.scene(model, measurer).scene?.ops?.size ?: 0
                    sink += merfolk.scene(model, measurer, viewport = phone, policy = LayoutPolicy.ADAPTIVE).scene?.ops?.size ?: 0
                }
                val t = System.nanoTime() - t0
                if (round >= 0 && t < best[i]) best[i] = t
            }
        }
        return DoubleArray(cases.size) { best[it] / 1000.0 } to bestCalibration / 1000.0
    }

    private fun familyTimes(cases: List<Case>, times: DoubleArray): Map<String, Double> {
        val result = sortedMapOf<String, Double>()
        for ((i, c) in cases.withIndex()) result[c.family] = (result[c.family] ?: 0.0) + times[i]
        return result
    }

    /** A fixed workload like the core's: string building, hashing, sorting and double maths. */
    fun calibrationWork(): Long {
        val map = HashMap<String, Int>()
        val values = DoubleArray(20_000)
        var x = 12345L
        for (i in 0 until 20_000) {
            x = (x * 1103515245L + 12345L) and 0x7fffffffL
            val key = StringBuilder().append("node").append(x % 4096).append('-').append(i % 7).toString()
            map[key] = (map[key] ?: 0) + 1
            values[i] = kotlin.math.sqrt((x % 100_000).toDouble()) * 1.5 + i
        }
        values.sort()
        var sum = 0.0
        for (v in values) sum += v / (1.0 + v)
        return map.size.toLong() + sum.toLong()
    }

    // --- work units -----------------------------------------------------------------------------

    private const val WORK_HEADER = "input\tparse\tscene\tadaptive"

    private fun workText(cases: List<Case>, units: List<LongArray>): String {
        val sb = StringBuilder()
        sb.append("# Work units per input (tools/perf, docs/testing.md). Shared by Kotlin and Swift; rewritten by the perf gate's update.\n")
        sb.append(WORK_HEADER).append('\n')
        for ((i, c) in cases.withIndex()) {
            sb.append(c.key).append('\t').append(units[i][0]).append('\t').append(units[i][1]).append('\t').append(units[i][2]).append('\n')
        }
        return sb.toString()
    }

    private fun readWork(file: File): Map<String, LongArray> {
        if (!file.isFile) return emptyMap()
        val result = LinkedHashMap<String, LongArray>()
        for (line in file.readLines(Charsets.UTF_8)) {
            if (line.isEmpty() || line.startsWith("#") || line == WORK_HEADER) continue
            val cols = line.split('\t')
            result[cols[0]] = longArrayOf(cols[1].toLong(), cols[2].toLong(), cols[3].toLong())
        }
        return result
    }

    /**
     * Units are exact, so any difference fails, like the API dumps: a change that is meant is committed
     * with the rewritten baseline, and the diff shows which inputs moved. Kotlin and Swift share the file,
     * so a change in one language only fails the other's gate. Growth past the margins is called out as
     * a regression.
     */
    private fun checkWork(cases: List<Case>, units: List<LongArray>, baseline: Map<String, LongArray>, failures: MutableList<String>, notes: MutableList<String>) {
        if (baseline.isEmpty()) {
            failures.add("work-units.tsv is missing or empty")
            return
        }
        val familyNow = sortedMapOf<String, Long>()
        val familyBase = sortedMapOf<String, Long>()
        val changes = ArrayList<String>()
        val seen = HashSet<String>()
        for ((i, c) in cases.withIndex()) {
            val u = units[i]
            seen.add(c.key)
            familyNow[c.family] = (familyNow[c.family] ?: 0L) + u.sum()
            val b = baseline[c.key]
            if (b == null) {
                changes.add("new input ${c.key} (${u.joinToString("/")})")
                continue
            }
            familyBase[c.family] = (familyBase[c.family] ?: 0L) + b.sum()
            if (!u.contentEquals(b)) {
                changes.add("${c.key} ${b.joinToString("/")} -> ${u.joinToString("/")} (parse/scene/adaptive)")
                val grew = u.sum() - b.sum()
                if (grew > WORK_CASE_FLOOR && u.sum() > b.sum() * (1 + WORK_CASE_MARGIN)) {
                    failures.add("work: regression: ${c.key} grew from ${b.sum()} to ${u.sum()} units (more than ${pct(WORK_CASE_MARGIN)})")
                }
            }
        }
        for (key in baseline.keys) if (key !in seen) changes.add("input $key is gone")
        for ((family, n) in familyNow) {
            val b = familyBase[family] ?: continue
            if (b > 0 && n > b * (1 + WORK_FAMILY_MARGIN)) {
                failures.add("work: regression: family $family grew from $b to $n units (more than ${pct(WORK_FAMILY_MARGIN)})")
            }
        }
        changes.take(20).forEach { notes.add("work: $it") }
        if (changes.size > 20) notes.add("work: ... and ${changes.size - 20} more")
        if (changes.isNotEmpty()) failures.add("work: ${changes.size} input(s) differ from work-units.tsv (listed above)")
        println("perf gate ($LANGUAGE): work units ${familyNow.values.sum()} (baseline ${familyBase.values.sum()}), ${changes.size} difference(s)")
    }

    // --- wall time ------------------------------------------------------------------------------

    private fun timeText(families: Map<String, Double>, calibration: Double): String {
        val sb = StringBuilder()
        sb.append("# Wall time per family (tools/perf, docs/testing.md): the fastest round per input, summed, in microseconds,\n")
        sb.append("# and the calibration workload's time on the same machine. Recorded by the perf gate's update.\n")
        sb.append("calibration\t").append("%.1f".format(Locale.ROOT, calibration)).append('\n')
        for ((family, us) in families) sb.append(family).append('\t').append("%.1f".format(Locale.ROOT, us)).append('\n')
        return sb.toString()
    }

    private fun readTime(file: File): Map<String, Double> {
        if (!file.isFile) return emptyMap()
        val result = LinkedHashMap<String, Double>()
        for (line in file.readLines(Charsets.UTF_8)) {
            if (line.isEmpty() || line.startsWith("#")) continue
            val cols = line.split('\t')
            result[cols[0]] = cols[1].toDouble()
        }
        return result
    }

    private fun checkTime(families: Map<String, Double>, calibration: Double, baseline: Map<String, Double>, failures: MutableList<String>, notes: MutableList<String>) {
        val baseCalibration = baseline["calibration"]
        if (baseCalibration == null) {
            failures.add("time-$LANGUAGE.tsv is missing or has no calibration line")
            return
        }
        // Baseline times scaled to this machine's speed.
        val scale = calibration / baseCalibration
        println("perf gate ($LANGUAGE): family    time us   expected us   ratio")
        var total = 0.0
        var totalExpected = 0.0
        for ((family, us) in families) {
            val b = baseline[family] ?: continue
            val expected = b * scale
            total += us
            totalExpected += expected
            val ratio = us / expected
            println("perf gate ($LANGUAGE): %-12s %10.0f %12.0f %7.2f".format(family, us, expected, ratio))
            if (ratio > TIME_FAMILY_MARGIN && us - expected > TIME_FLOOR_US) {
                failures.add("time: family $family took %.0f us, %.1fx the baseline's %.0f us on this machine (limit %.1fx)".format(us, ratio, expected, TIME_FAMILY_MARGIN))
            } else if (ratio > 1.5 && us - expected > TIME_FLOOR_US) {
                notes.add("time: family $family is %.1fx the baseline (fails above %.1fx)".format(ratio, TIME_FAMILY_MARGIN))
            }
        }
        val ratio = total / totalExpected
        println("perf gate ($LANGUAGE): %-12s %10.0f %12.0f %7.2f".format("ALL", total, totalExpected, ratio))
        if (ratio > TIME_TOTAL_MARGIN) {
            failures.add("time: all inputs took %.0f us, %.1fx the baseline's %.0f us on this machine (limit %.1fx)".format(total, ratio, totalExpected, TIME_TOTAL_MARGIN))
        }
    }

    private fun pct(f: Double) = "${(f * 100).toInt()}%"
}

/**
 * Generated inputs a few times larger than the corpus's, so growth that is fine on small diagrams but
 * faster than linear shows in the work units. The same strings as Scale in swift/Bench/Gate.swift.
 */
internal object Scale {
    fun cases(): List<Pair<String, String>> {
        val result = ArrayList<Pair<String, String>>()
        for (n in intArrayOf(40, 160)) {
            result.add("flowchart-$n" to flowchart(n))
            result.add("sequence-$n" to sequence(n))
            result.add("class-$n" to classDiagram(n))
            result.add("state-$n" to state(n))
            result.add("er-$n" to er(n))
            result.add("gantt-$n" to gantt(n))
            result.add("mindmap-$n" to mindmap(n))
        }
        return result
    }

    fun flowchart(n: Int): String {
        val sb = StringBuilder("flowchart TD\n")
        for (i in 0 until n) {
            sb.append("  n").append(i).append("[Node ").append(i).append("] --> n").append((i + 1) % n).append('\n')
            if (i % 3 == 0) sb.append("  n").append(i).append(" --> n").append((i * 7 + 3) % n).append('\n')
        }
        return sb.toString()
    }

    fun sequence(n: Int): String {
        val sb = StringBuilder("sequenceDiagram\n")
        for (i in 0 until n) {
            sb.append("  p").append(i % 8).append("->>p").append((i * 3 + 1) % 8).append(": message ").append(i).append('\n')
        }
        return sb.toString()
    }

    fun classDiagram(n: Int): String {
        val sb = StringBuilder("classDiagram\n")
        for (i in 0 until n) {
            sb.append("  class C").append(i).append(" {\n    +int field").append(i).append("\n    +method").append(i).append("()\n  }\n")
            sb.append("  C").append(i).append(" --> C").append((i * 5 + 1) % n).append('\n')
        }
        return sb.toString()
    }

    fun state(n: Int): String {
        val sb = StringBuilder("stateDiagram-v2\n")
        for (i in 0 until n) {
            sb.append("  s").append(i).append(" --> s").append((i * 3 + 1) % n).append(": e").append(i).append('\n')
        }
        return sb.toString()
    }

    fun er(n: Int): String {
        val sb = StringBuilder("erDiagram\n")
        for (i in 0 until n) {
            sb.append("  E").append(i).append(" ||--o{ E").append((i * 7 + 1) % n).append(" : rel").append(i).append('\n')
        }
        return sb.toString()
    }

    fun gantt(n: Int): String {
        val sb = StringBuilder("gantt\n  dateFormat YYYY-MM-DD\n  section Work\n")
        for (i in 0 until n) {
            if (i == 0) {
                sb.append("  Task 0 :t0, 2026-01-05, 3d\n")
            } else {
                sb.append("  Task ").append(i).append(" :t").append(i).append(", after t").append(i - 1).append(", ").append(1 + i % 4).append("d\n")
            }
        }
        return sb.toString()
    }

    fun mindmap(n: Int): String {
        val sb = StringBuilder("mindmap\n  root((Root))\n")
        for (i in 0 until n) {
            sb.append("    Topic ").append(i).append('\n')
            sb.append("      Detail ").append(i).append('\n')
        }
        return sb.toString()
    }
}

/**
 * Inputs within the limits that did far more work than they charged (the render-limits audit,
 * tools/perf/budget/uncharged/, under the same names), so their units stay the same in both languages.
 * The same strings as Regressions in swift/Bench/Gate.swift; most are cases in AdversarialInputTest too (some smaller there).
 */
internal object Regressions {
    fun cases(): List<Pair<String, String>> = listOf(
        "architecture-group-slide" to architectureGroupSlide(),
        "config-theme-variable-probes" to themeList(),
        "config-yaml-flow-map-keys" to "---\nconfig:\n  themeVariables:\n    nodeColors: {" + (0 until 3_700).joinToString(", ") { "v$it: '!'" } + "}\n---\npie\n\"a\" : 1\n",
        "gitgraph-lexer-unclosed-string" to "gitGraph\n" + "\"\\".repeat((50_000 - 20 - 9) / 2),
        "journey-legend-charbreak" to journeyLegend(),
        "kanban-ticket-dollar-expand" to kanbanTicketPatterns(),
        "kanban-ticket-sanitize-per-card" to
            "---\nconfig:\n  kanban:\n    ticketBaseUrl: 'https://e.x/&" + "#38;".repeat(40) + "a".repeat(20_000) + "'\n---\nkanban\ntodo\n" + " a@{ticket: x}\n".repeat(1_980),
        "mindmap-spaceline-hascomment" to "mindmap\nroot\n" + ":::%\n:::\n \n".repeat((50_000 - 13) / 11),
        "packet-resplit-full-oom" to packet(4_096 * 2_000, "x"),
        "packet-resplit-long-label" to packet(4_096 * 100, "x".repeat(2_000)),
        "packet-resplit-newline-label-oom" to packet(4_096 * 6, "x\n".repeat(1_000)),
        "radar-named-entry-indexof" to radarNamedEntries(),
        "radar-spoken-axis-label" to radarLongAxisLabel(),
        "sankey-prefix-suffix-per-node" to sankeyPrefixSuffix(),
        "sequence-activation-settle" to
            "sequenceDiagram\nparticipant a\nparticipant b\n" + "activate a\n".repeat(1_040) + "activate b\n".repeat(2_270) + "deactivate a\n".repeat(1_040),
        "sequence-participant-lookup" to sequenceLookup(),
        "sequence-transcript-block-scan" to "sequenceDiagram\nA->B:x\nalt\n" + "else\n".repeat((50_000 - 27 - 4 - 9 * 999) / 5) + "end\n" + "loop\nend\n".repeat(999),
        "source-style-colons-no-hash" to "flowchart TD\nA\nstyle A classDef" + ":".repeat(49_900) + ";\n",
        "source-style-colons-pie-title" to "pie title style classDef" + ":".repeat(49_900) + ";\n\"a\" : 1\n",
        "xychart-spoken-category" to "xychart-beta\nx-axis [" + "a".repeat(33_500) + "]\n" + "bar [1]\n".repeat(1_990),
        // The parsers' statements whose items expand (AdversarialInputTest has the same strings): the
        // audit's where they are the same, else smaller, named with their size, where Mermaid's model is
        // ids × items itself.
        "class-classdef-scan-300" to "classDiagram\n" + (0 until 300).joinToString("") { "class c$it\n" } + "cssClass \"" +
            (0 until 300).joinToString(",") { "c$it" } + "\" " + "x".repeat(4_000) + "\nclassDef " + list("y", 2_000) + " fill:#f00\n",
        "class-cssclass-concat-1000" to "classDiagram\nclass a\ncssClass \"" + list("a", 1_000) + "\" " + "x".repeat(1_000) + "\n",
        "er-class-ids-x-names-300" to "erDiagram\na\nclass " + list("a", 300) + " " + list("x", 300) + "\n",
        "flowchart-classdef-repeated-ids-300" to "flowchart TD\nclassDef " + list("a", 300) + " " + list("x:1", 300) + "\nA:::a\n",
        "flowchart-click-repeated-ids-long-link" to "flowchart TD\nA\nclick " + list("A", 12_000) + " href \"https://a.example/" + "%2541".repeat(5_000) + "\"\n",
        "quadrant-classdef-indexof-2000" to "quadrantChart\n" + (0 until 2_000).joinToString("") { "classDef c$it radius:1\n" },
        "requirement-class-scan-400" to "requirementDiagram\nelement a {\n}\nclass " + list("a", 400) + " " + list("x", 400) + "\nclassDef " + list("y", 200) + " fill:#f00\n",
        "state-class-join-3000" to "stateDiagram-v2\nclass " + list("a", 3_000) + " " + "c".repeat(500) + "\n" + "a\n".repeat(3_000),
        "state-descriptions-copy-6000" to "stateDiagram-v2\n" + "a:x\n".repeat(6_000),
        "state-lexer-state-rescan" to "stateDiagram-v2\n" + "state a ".repeat(6_200) + "\n",
        "state-style-ids-x-styles" to "stateDiagram-v2\nstyle a" + ",".repeat(24_900) + " x" + ",".repeat(24_900) + "x\n",
        // Gantt charts (AdversarialInputTest has the same strings): the audit's, its two axis inputs
        // smaller (200 ticks, named with their size), and the probe's charts at the limits.
        "gantt-150-four-year-tasks" to "gantt\ndateFormat YYYY-MM-DD\nexcludes weekends\nsection A\n" + (0 until 150).joinToString("") { "t$it :t$it, 2000-01-03, 1460d\n" },
        "gantt-2000-chained-tasks" to ("gantt\ndateFormat YYYY-MM-DD\nsection A\n" +
            (0 until 2_000).joinToString("") { if (it == 0) "t0 :t0, 2020-01-01, 1d\n" else "t$it :t$it, after t${it - 1}, 1d\n" }).take(50_000),
        "gantt-axis-format-expansion-200" to "gantt\ndateFormat YYYY-MM-DD\naxisFormat " + "%c".repeat(2_000) + "\ntickInterval 1day\nsection s\na :2000-01-01, 199d\n",
        "gantt-axis-long-ticks-200" to "gantt\ndateFormat YYYY-MM-DD\naxisFormat " + "%c".repeat(91) + "\ntickInterval 1000day\nsection s\na :0500-01-01, 0516-09-01\n",
        "gantt-click-callback-repeated-ids" to "gantt\ndateFormat YYYY-MM-DD\nsection s\na :a, 2020-01-01, 1d\nclick " + list("a", 12_000) + " call f(" + "x".repeat(25_000) + ")\n",
        "gantt-dateformat-unclosed-brackets" to "gantt\ndateFormat " + "[".repeat(48_000) + "\nsection s\na :2020-01-01, 1d\n",
        "gantt-excludes-walk-bracket-format" to "gantt\ndateFormat " + "[".repeat(2_000) + "\nexcludes weekends\nsection s\na :2020-01-01, 1200d\n",
        "gantt-includes-walk-bracket-format" to "gantt\ndateFormat " + "[".repeat(3_000) + "\nincludes 2099-01-01\nsection s\na :2020-01-01, 1800d\n",
        "gantt-week-tick-interval-walk" to "gantt\ndateFormat x\ntickInterval 99999week\nsection s\na :0, 8640000000000000\n",
        "gantt-word-token-long-digits" to "gantt\ndateFormat MMMM\nsection s\na :" + "1".repeat(45_000) + ", 1d\n",
    )

    /** [n] copies of [item] joined with commas. */
    private fun list(item: String, n: Int): String = (0 until n).joinToString(",") { item }

    /** 48 groups of 17 services, each attached by like sides to a row of 1,150 aligned services. */
    fun architectureGroupSlide(): String {
        fun b36(n: Int): String = n.toString(36)
        val lines = ArrayList<String>()
        lines.add("architecture-beta")
        for (i in 0 until 1_150) lines.add("service l" + b36(i))
        for (g in 0 until 48) lines.add("group g" + b36(g))
        for (g in 0 until 48) for (j in 0 until 17) lines.add("service m${b36(g)}_${b36(j)} in g${b36(g)}")
        lines.add("align row " + (0 until 1_150).joinToString(" ") { "l" + b36(it) })
        for (g in 0 until 48) {
            lines.add("align row " + (0 until 9).joinToString(" ") { "m${b36(g)}_${b36(it)}" })
            lines.add("align column " + (8 until 17).joinToString(" ") { "m${b36(g)}_${b36(it)}" })
        }
        for (g in 0 until 48) lines.add("l${b36(g)}:T -- T:m${b36(g)}_0")
        return lines.joinToString("\n") + "\n"
    }

    /** 38 cards whose ticket is 300 `$`` patterns, each the 24,000-unit base URL's prefix again. */
    fun kanbanTicketPatterns(): String =
        "---\nconfig:\n  kanban:\n    ticketBaseUrl: 'https://e.x/" + "a".repeat(24_000) + "#TICKET#'\n---\nkanban\n  todo[Todo]\n" +
            (0 until 38).joinToString("") { "    c$it[C]@{ ticket: \"" + "\$`".repeat(300) + "\" }\n" }

    /** 2,000 axes all named `a`, and one curve with about 11,500 entries before its `a`. */
    fun radarNamedEntries(): String {
        val head = "radar-beta\nticks 0\naxis " + (0 until 2_000).joinToString(",") { "a" } + "\ncurve c{"
        return head + "z 1,".repeat((50_000 - 10 - head.length - 5) / 4) + "a 1}\n"
    }

    /** One axis label of about 38,000 units, named in each of 1,999 curves' spoken text. */
    fun radarLongAxisLabel(): String {
        val curves = "curve " + (0 until 1_999).joinToString(",") { "c$it{1}" } + "\n"
        return "radar-beta\naxis a[\"" + "x".repeat(50_000 - 10 - 11 - curves.length - 20) + "\"]\n" + curves
    }

    /** 500 links, with a prefix and a suffix of about 22,000 units each on every node's value. */
    fun sankeyPrefixSuffix(): String {
        val body = (0 until 500).joinToString("") { "a$it,b$it,1\n" }
        val half = (50_000 - 10 - body.length - 120) / 2
        return "---\nconfig:\n  sankey:\n    prefix: '" + "p".repeat(half) + "'\n    suffix: '" + "s".repeat(half) + "'\n---\nsankey-beta\n" + body
    }

    /** 12,000 items of one `themeVariables` list, each its own variable (`pie1[0]`, `pie1[1]`, ...). */
    fun themeList(): String = "%%{init: {\"themeVariables\": {\"pie1\": [" + (0 until 12_000).joinToString(",") { "\"!\"" } + "]}}}%%\npie\n\"a\" : 1\n"

    /** One field of [bits] bits labelled [label], in rows of 4,096 bits 1,000 points apart: no row fits a phone. */
    fun packet(bits: Int, label: String): String =
        "---\nconfig:\n  packet:\n    bitsPerRow: 4096\n    bitWidth: 1000\n---\npacket\n0-${bits - 1}: \"$label\"\n"

    /** One actor named 50 letters, wider than the legend, then combining marks, which have no width. */
    fun journeyLegend(): String {
        val head = "journey\n  title T\n  section S\n    Task: 5: "
        return head + "a".repeat(50) + "́".repeat(50_000 - head.length - 60) + "\n"
    }

    /** 2,000 participants named by 1,000 messages, then messages from the last to itself up to the source limit. */
    fun sequenceLookup(): String {
        val ids = ArrayList<String>(2_000)
        for (a in 'a'..'z') for (b in 'a'..'z') for (c in 'a'..'z') if (ids.size < 2_000) ids.add("$a$b$c")
        val sb = StringBuilder("sequenceDiagram\n")
        for (k in 0 until 2_000 step 2) sb.append(ids[k]).append("->").append(ids[k + 1]).append(":\n")
        val line = ids[1_999] + "->" + ids[1_999] + ":\n"
        var lines = 1_001
        while (sb.length + line.length <= 50_000 - 10 && lines < 4_991) {
            sb.append(line)
            lines++
        }
        return sb.toString()
    }
}
