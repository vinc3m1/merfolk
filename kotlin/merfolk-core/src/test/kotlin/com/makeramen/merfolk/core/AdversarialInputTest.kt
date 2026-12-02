package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

// Inputs under the source length limit that once took seconds (the 2026-11-27 design review and the
// render-limits audit): each is parsed in both modes and drawn as authored and fitted to a phone, and
// charges exactly the work units it did, the same in Kotlin and Swift. A case's time is the performance
// gate's to check: each is an input of its coverage check (tools/perf/budget/inputs.py's hostile set,
// the same strings), which fails a stage whose time per unit is far over the corpus's, on any machine,
// so work that grows too fast either charges more units (here) or takes more time per unit (there).
// docs/design/2026-12-01-render-limits.md, test plan. Same cases, in the same order, as
// swift/Tests/MerfolkCoreTests/AdversarialInputTests.swift.
class AdversarialInputTest {
    private fun md(body: String): String = "graph TD\nA[\"`$body`\"]"

    private fun classDefs(header: String, node: (Int) -> String, nodes: Int, declaration: String = "stroke-width:1px"): String =
        header + "\nclassDef c " + (0 until 1_400).joinToString(",") { declaration } + "\n" + (0 until nodes).joinToString("") { node(it) }

    /** [n] copies of [item] joined with commas. */
    private fun list(item: String, n: Int): String = (0 until n).joinToString(",") { item }

    /** [edges] edges `aN-->bN`, then one `linkStyle` naming them all with [count] × [declaration]. */
    private fun linkStyles(edges: Int, declaration: String, count: Int, default: Boolean = false): String =
        "graph TD\n" + (0 until edges).joinToString("") { "a$it-->b$it\n" } +
            (if (default) "linkStyle default " + (0 until count).joinToString(",") { declaration } + "\n" else "") +
            "linkStyle " + (0 until edges).joinToString(",") + " " + (0 until count).joinToString(",") { declaration }

    /** Each case and its source; [UNITS] has the units each charges. */
    private class Case(val name: String, val source: String)

    /** One packet field of [bits] bits labelled [label], in rows of 4,096 bits 1,000 points apart: no row fits a phone. */
    private fun packet(bits: Int, label: String): String =
        "---\nconfig:\n  packet:\n    bitsPerRow: 4096\n    bitWidth: 1000\n---\npacket\n0-${bits - 1}: \"$label\"\n"

    /**
     * 2,000 participants named by 1,000 messages, then messages from the last to itself up to the source
     * limit (the audit's ids with a `p` before them, so none is a keyword such as `alt` that strict mode rejects).
     */
    private fun participantLookups(): String {
        val ids = ArrayList<String>(2_000)
        for (a in 'a'..'z') for (b in 'a'..'z') for (c in 'a'..'z') if (ids.size < 2_000) ids.add("p$a$b$c")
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

    private val legendHead = "journey\n  title T\n  section S\n    Task: 5: "

    private val cases: List<Case> = listOf(
        // Markdown labels: marked's rules scan ahead from every start on text that never closes. Cut to
        // the label length limit before they are lexed; the lexer alone on the whole text is
        // theLexerStaysNearLinearOnTextPastTheLimit.
        Case("emphasis that never closes", md("**a ".repeat(12_000))),
        Case("single emphasis", md("*a ".repeat(16_000))),
        Case("underscores", md("_a ".repeat(16_000))),
        Case("nested emphasis", md("*".repeat(20_000) + "a" + "*".repeat(20_000))),
        Case("HTML comments never closed", md("<!--".repeat(12_000))),
        Case("processing instructions", md("<?".repeat(20_000))),
        Case("strikethrough never closed", md("~~a~ ".repeat(9_000))),
        Case("links never closed", md("[a](".repeat(12_000))),
        // A `"` or a backtick ends a flowchart Markdown string: these two are state descriptions.
        Case("a link title of escaped quotes", "stateDiagram-v2\ns1: [a](x \"" + "\\\"".repeat(20_000)),
        Case("code spans in link labels", "stateDiagram-v2\ns1: " + "[`a".repeat(15_000)),
        Case("escapes", md("\\!".repeat(20_000))),
        Case("URL trailing punctuation", md("www.a" + ")".repeat(40_000))),
        Case("an address domain", md("a@" + "a.-".repeat(15_000))),
        Case("autolink addresses", md("<a@".repeat(15_000))),
        Case("address characters", md("~".repeat(45_000) + "a")),
        Case("many long Markdown labels", "graph TD\n" + (0 until 20).joinToString("") { "n$it[\"`" + "**a ".repeat(600) + "`\"]\n" }),
        Case("a state label read as Markdown", "stateDiagram-v2\ns1: " + "**a ".repeat(12_000)),
        Case("a requirement text read as Markdown", "requirementDiagram\nrequirement r {\n  text: \"" + "**a ".repeat(12_000) + "\"\n}"),
        // A label past the length limit is drawn cut.
        Case("a long plain label", "graph TD\nA[\"" + "x ".repeat(24_000) + "\"]"),
        // classDef with thousands of declarations on thousands of elements.
        Case("flowchart classDef", classDefs("graph TD", { "n$it:::c\n" }, 1_900)),
        // The class parser reads only colours in a classDef (no `stroke-width`).
        Case("class diagram classDef", classDefs("classDiagram", { "class n$it:::c\n" }, 1_500, "fill:#fff")),
        Case("state classDef", classDefs("stateDiagram-v2", { "n$it\nclass n$it c\n" }, 1_200)),
        Case("ER classDef", classDefs("erDiagram", { "n$it:::c\n" }, 1_900)),
        Case("block classDef", classDefs("block-beta", { "n$it\nclass n$it c\n" }, 1_000)),
        Case("requirement classDef", classDefs("requirementDiagram", { "element n$it {\n}\nclass n$it c\n" }, 700)),
        // One linkStyle of thousands of declarations on hundreds of edges.
        Case("linkStyle on many edges", linkStyles(490, "stroke:#000", 1_500)),
        Case("linkStyle of widths on many edges", linkStyles(490, "stroke-width:1px", 1_000, default = true)),
        // Journeys with thousands of actors.
        Case("a task with thousands of actors", "journey\nsection S\nTask: 5: " + (0 until 7_000).joinToString(",") { "a$it" }),
        Case("many tasks with many actors", "journey\nsection S\n" + (0 until 300).joinToString("") { "T$it: 5: " + (0 until 20).joinToString(",") { a -> "a$a$it" } + "\n" }),
        // Sequence diagrams with thousands of nested activations.
        Case("nested activations", "sequenceDiagram\n" + "A->>+B: x\n".repeat(4_900)),
        Case("activations between messages", "sequenceDiagram\n" + "activate B\nA->>B: x\n".repeat(2_400)),
        Case("activations ended in the middle", "sequenceDiagram\nA->>B: x\n" + "activate A\nactivate B\n".repeat(1_100) + "A->>B: y\n" + "deactivate A\n".repeat(1_100)),
        Case("activations and deactivations", "sequenceDiagram\n" + "A->>+B: x\nB-->>-A: y\n".repeat(2_300)),
        // Work the work budget did not see (the render-limits audit, tools/perf/budget/uncharged/, and the
        // perf gate's Regressions): each must draw within its units as well as its time.
        // A packet's rows split again for a phone: each piece measured the field's whole label (821
        // million units of text for 1 unit each, 17 s), and 8 million one-bit pieces ran out of memory.
        Case("packet pieces split again for a phone", packet(4_096 * 100, "x".repeat(2_000))),
        Case("packet pieces of a label of many lines", packet(4_096 * 6, "x\n".repeat(1_000))),
        Case("a packet of 2,000 rows split again for a phone", packet(4_096 * 2_000, "x")),
        // A journey actor's name cut a character at a time, each prefix measured: quadratic in zero-width marks.
        Case("a journey legend cut a character at a time", legendHead + "a".repeat(50) + "\u0301".repeat(50_000 - legendHead.length - 60) + "\n"),
        // A message names its participants: a scan of all of them for each.
        Case("participants named by thousands of messages", participantLookups()),
        // Each item of a themeVariables list is its own variable: a whole theme derivation for each.
        Case("thousands of theme variables in one list", "%%{init: {\"themeVariables\": {\"pie1\": [" + (0 until 12_000).joinToString(",") { "\"!\"" } + "]}}}%%\npie\n\"a\" : 1\n"),
        // Statements whose items expand: an id list that is one token naming an id thousands of times,
        // or ids × items stored. Smaller than the audit's where Mermaid's model is ids × items itself.
        // A click's link sanitised (up to 33 decoding rounds) once per id.
        Case("a click naming one node thousands of times with a long link", "flowchart TD\nA\nclick " + list("A", 12_000) + " href \"https://a.example/" + "%2541".repeat(5_000) + "\"\n"),
        // `classDef a,a,…` stores ids × declarations, as Mermaid does: charged per declaration stored and resolved.
        Case("a classDef naming one class many times", "flowchart TD\nclassDef " + list("a", 300) + " " + list("x:1", 300) + "\nA:::a\n"),
        // A class's cssClasses copied at each id it was appended to.
        Case("a cssClass naming one class many times", "classDiagram\nclass a\ncssClass \"" + list("a", 1_000) + "\" " + "x".repeat(1_000) + "\n"),
        // Every class's cssClasses searched for an id once per repetition of the id.
        Case(
            "a classDef against long class lists",
            "classDiagram\n" + (0 until 300).joinToString("") { "class c$it\n" } + "cssClass \"" + (0 until 300).joinToString(",") { "c$it" } + "\" " +
                "x".repeat(4_000) + "\nclassDef " + list("y", 2_000) + " fill:#f00\n",
        ),
        // A fresh list of every style for each id.
        Case("a state style of many ids and styles", "stateDiagram-v2\nstyle a" + ",".repeat(24_900) + " x" + ",".repeat(24_900) + "x\n"),
        // The lexer's look-ahead rules scanned the line from every `state` keyword on it.
        Case("many state keywords on one line", "stateDiagram-v2\n" + "state a ".repeat(6_200) + "\n"),
        // A state's classes joined at every visit.
        Case("a state with thousands of classes visited thousands of times", "stateDiagram-v2\nclass " + list("a", 3_000) + " " + "c".repeat(500) + "\n" + "a\n".repeat(3_000)),
        // A state's descriptions copied at every visit.
        Case("a state described thousands of times", "stateDiagram-v2\n" + "a:x\n".repeat(6_000)),
        // ER `class` stores ids × names, as Mermaid does: charged per name stored and merged.
        Case("an ER class naming one entity many times", "erDiagram\na\nclass " + list("a", 300) + " " + list("x", 300) + "\n"),
        // `classes.includes(id)` a scan of ids × names for each classDef id.
        Case(
            "a requirement classDef against long class lists",
            "requirementDiagram\nelement a {\n}\nclass " + list("a", 400) + " " + list("x", 400) + "\nclassDef " + list("y", 200) + " fill:#f00\n",
        ),
        // Each classDef looked its name up among those before it.
        Case("thousands of quadrant classDefs", "quadrantChart\n" + (0 until 2_000).joinToString("") { "classDef c$it radius:1\n" }),
        // Gantt charts (the audit's, and the probe's charts at the limits): the schedule, its excluded-day
        // walks, the axis and the measuring charged as they go, dates read once and in linear time. The
        // axis cases are smaller than the audit's (ganttAxisWorkStopsAtTheBudget has those).
        // A date format of unclosed brackets: a scan to `]` from every `[`, at every date read.
        Case("a Gantt date format of unclosed brackets", "gantt\ndateFormat " + "[".repeat(48_000) + "\nsection s\na :2020-01-01, 1d\n"),
        // A 45,000-digit date read for a word token, in each of the tolerant schedule's eleven passes.
        Case("a Gantt date of 45,000 digits", "gantt\ndateFormat MMMM\nsection s\na :" + "1".repeat(45_000) + ", 1d\n"),
        // Each day walked formatted with a long format: excluded days, then the drawn ranges of included ones.
        Case(
            "Gantt days excluded with a long format",
            "gantt\ndateFormat " + "[".repeat(2_000) + "\nexcludes weekends\nsection s\na :2020-01-01, 1200d\n",
        ),
        Case(
            "Gantt days included with a long format",
            "gantt\ndateFormat " + "[".repeat(3_000) + "\nincludes 2099-01-01\nsection s\na :2020-01-01, 1800d\n",
        ),
        // Week ticks 99,999 weeks apart over JavaScript's whole date range.
        Case("Gantt week ticks far apart", "gantt\ndateFormat x\ntickInterval 99999week\nsection s\na :0, 8640000000000000\n"),
        // A click naming one task 12,000 times with long callback arguments, split for each id.
        Case(
            "a Gantt click naming one task thousands of times",
            "gantt\ndateFormat YYYY-MM-DD\nsection s\na :a, 2020-01-01, 1d\nclick " + list("a", 12_000) + " call f(" + "x".repeat(25_000) + ")\n",
        ),
        // Axis labels of 91 `%c`, and of 2,000 `%c` (each label written only to its cut).
        Case(
            "Gantt axis labels of 2,000 units",
            "gantt\ndateFormat YYYY-MM-DD\naxisFormat " + "%c".repeat(91) + "\ntickInterval 1000day\nsection s\na :0500-01-01, 0516-09-01\n",
        ),
        Case(
            "Gantt axis labels written from 2,000 directives",
            "gantt\ndateFormat YYYY-MM-DD\naxisFormat " + "%c".repeat(2_000) + "\ntickInterval 1day\nsection s\na :2000-01-01, 199d\n",
        ),
        // The probe's: 2,000 chained tasks (cut to the source limit, so the last is not a date and the
        // tolerant schedule takes eleven passes), and 150 four-year tasks without weekends, about 307,000
        // days walked in each scene.
        Case(
            "2,000 chained Gantt tasks",
            ("gantt\ndateFormat YYYY-MM-DD\nsection A\n" + (0 until 2_000).joinToString("") { if (it == 0) "t0 :t0, 2020-01-01, 1d\n" else "t$it :t$it, after t${it - 1}, 1d\n" }).take(50_000),
        ),
        Case(
            "150 four-year Gantt tasks without weekends",
            "gantt\ndateFormat YYYY-MM-DD\nexcludes weekends\nsection A\n" + (0 until 150).joinToString("") { "t$it :t$it, 2000-01-03, 1460d\n" },
        ),
    )

    /**
     * [source] parsed in strict mode, then its three stages as the performance gate runs them (the
     * lenient parse, the scene as authored, the adaptive scene at 390 points): the units each charged.
     * Each parse must report no error, so a case that stops parsing (and so stops reaching the code it
     * is for) fails instead of passing quickly.
     */
    private fun run(source: String): List<Long> {
        val merfolk = Merfolk()
        val strict = merfolk.parse(source, ParseMode.STRICT)
        assertTrue(strict.diagnostics.none { it.severity == Severity.ERROR }, strict.diagnostics.toString())
        val parse = Control()
        val lenient = merfolk.parse(source, ParseMode.LENIENT, parse)
        assertTrue(lenient.diagnostics.none { it.severity == Severity.ERROR }, lenient.diagnostics.toString())
        val model = assertNotNull(lenient.model)
        val scene = Control()
        val asAuthored = merfolk.scene(model, TestTextMeasurer(), control = scene)
        assertNotNull(asAuthored.scene, asAuthored.diagnostics.toString())
        val adaptive = Control()
        val fitted = merfolk.scene(model, TestTextMeasurer(), control = adaptive, viewport = Viewport(WidthClass.of(390.0)), policy = LayoutPolicy.ADAPTIVE)
        assertNotNull(fitted.scene, fitted.diagnostics.toString())
        return listOf(parse.workUsed, scene.workUsed, adaptive.workUsed)
    }

    /**
     * The units each case's stages charge: the parse, the scene and the adaptive scene, as `hostile/<name>` in
     * tools/perf/work-units.tsv (the last two cases as `gantt 2000 chained tasks` and `gantt 150 four-year
     * tasks without weekends`).
     */
    private val UNITS: Map<String, List<Long>> = mapOf(
        "emphasis that never closes" to listOf(8012L, 254L, 254L),
        "single emphasis" to listOf(8012L, 254L, 254L),
        "underscores" to listOf(8012L, 254L, 254L),
        "nested emphasis" to listOf(5013L, 254L, 256L),
        "HTML comments never closed" to listOf(8012L, 254L, 254L),
        "processing instructions" to listOf(7012L, 254L, 256L),
        "strikethrough never closed" to listOf(7637L, 254L, 254L),
        "links never closed" to listOf(8012L, 254L, 256L),
        "a link title of escaped quotes" to listOf(5013L, 131L, 131L),
        "code spans in link labels" to listOf(5637L, 256L, 256L),
        "escapes" to listOf(7012L, 129L, 131L),
        "URL trailing punctuation" to listOf(7012L, 254L, 256L),
        "an address domain" to listOf(7637L, 254L, 254L),
        "autolink addresses" to listOf(7637L, 254L, 256L),
        "address characters" to listOf(5638L, 254L, 256L),
        "many long Markdown labels" to listOf(46149L, 377L, 842L),
        "a state label read as Markdown" to listOf(6012L, 256L, 256L),
        "a requirement text read as Markdown" to listOf(6021L, 257L, 513L),
        "a long plain label" to listOf(6011L, 254L, 254L),
        "flowchart classDef" to listOf(23123L, 15323L, 39369L),
        "class diagram classDef" to listOf(19525L, 12411L, 12411L),
        "state classDef" to listOf(21311L, 13793L, 13793L),
        "ER classDef" to listOf(27422L, 17223L, 17223L),
        "block classDef" to listOf(7202L, 5003L, 35013L),
        "requirement classDef" to listOf(270184L, 37155L, 42984L),
        "linkStyle on many edges" to listOf(14128L, 10697L, 29151L),
        "linkStyle of widths on many edges" to listOf(18635L, 10697L, 29151L),
        "a task with thousands of actors" to listOf(5120L, 21003L, 21003L),
        "many tasks with many actors" to listOf(5530L, 17791L, 24692L),
        "nested activations" to listOf(11029L, 14704L, 14704L),
        "activations between messages" to listOf(10804L, 7204L, 7204L),
        "activations ended in the middle" to listOf(8120L, 42228L, 120068L),
        "activations and deactivations" to listOf(10641L, 13804L, 13804L),
        "packet pieces split again for a phone" to listOf(363L, 556L, 51456L),
        "packet pieces of a label of many lines" to listOf(269L, 6274L, 12304L),
        "a packet of 2,000 rows split again for a phone" to listOf(2013L, 6006L, 64006L),
        "a journey legend cut a character at a time" to listOf(6257L, 2840L, 3096L),
        "participants named by thousands of messages" to listOf(10414L, 12328L, 12328L),
        "thousands of theme variables in one list" to listOf(89943L, 24005L, 24005L),
        "a click naming one node thousands of times with a long link" to listOf(18144L, 4L, 4L),
        "a classDef naming one class many times" to listOf(92340L, 90004L, 90004L),
        "a cssClass naming one class many times" to listOf(252393L, 62567L, 62567L),
        "a classDef against long class lists" to listOf(386992L, 79482L, 79482L),
        "a state style of many ids and styles" to listOf(56040L, 0L, 0L),
        "many state keywords on one line" to listOf(31006L, 0L, 0L),
        "a state with thousands of classes visited thousands of times" to listOf(392326L, 3006L, 3006L),
        "a state described thousands of times" to listOf(33007L, 6005L, 6005L),
        "an ER class naming one entity many times" to listOf(91662L, 90004L, 90004L),
        "a requirement classDef against long class lists" to listOf(163076L, 6L, 6L),
        "thousands of quadrant classDefs" to listOf(7865L, 8L, 8L),
        "a Gantt date format of unclosed brackets" to listOf(6023L, 3114L, 3092L),
        "a Gantt date of 45,000 digits" to listOf(5648L, 135045L, 135045L),
        "Gantt days excluded with a long format" to listOf(280L, 3707L, 3927L),
        "Gantt days included with a long format" to listOf(405L, 2220L, 2220L),
        "Gantt week ticks far apart" to listOf(31L, 1100L, 1100L),
        "a Gantt click naming one task thousands of times" to listOf(18158L, 116L, 94L),
        "Gantt axis labels of 2,000 units" to listOf(61L, 262407L, 262407L),
        "Gantt axis labels written from 2,000 directives" to listOf(537L, 260846L, 260846L),
        "2,000 chained Gantt tasks" to listOf(15148L, 99399L, 99399L),
        "150 four-year Gantt tasks without weekends" to listOf(1309L, 310655L, 310854L),
    )

    @Test
    fun adversarialInputsChargeTheirUnits() {
        val wrong = ArrayList<String>()
        for (case in cases) {
            assertTrue(case.source.length <= 50_000, "${case.name}: ${case.source.length} units")
            val units = run(case.source)
            if (units != UNITS[case.name]) wrong.add("\"${case.name}\" to listOf(${units.joinToString { "${it}L" }}),")
        }
        assertTrue(wrong.isEmpty(), "work units differ from UNITS:\n" + wrong.joinToString("\n"))
    }

    /**
     * The audit's two Gantt axis inputs at their full size (the cases above are smaller): 20,000 ticks of
     * 2,000-unit labels, and 10,000 written from 2,000 `%c` each. Seconds of CPU time for 32 units before
     * their ticks, labels and measuring were charged; under a budget of [AXIS_BUDGET] a stage, each scene
     * now stops at it with `MF3004`, at the first check past it, having charged [AXIS_UNITS] in all. The
     * views' budget stops them too; they are the performance gate's `audit` inputs, whose time per unit
     * its coverage check bounds.
     */
    private val axisCases: List<Pair<String, String>> = listOf(
        "gantt-axis-20000-long-ticks" to "gantt\ndateFormat YYYY-MM-DD\naxisFormat " + "%c".repeat(91) + "\ntickInterval 1000day\nsection s\na :0500-01-01, 2500-01-01\n",
        "gantt-axis-format-expansion" to "gantt\ndateFormat YYYY-MM-DD\naxisFormat " + "%c".repeat(2_000) + "\ntickInterval 1day\nsection s\na :2000-01-01, 9999d\n",
    )

    /** The lenient parse and both scenes of [source], each with a Control of [AXIS_BUDGET]: the units they use in all. */
    private fun runToTheBudget(name: String, source: String): Long {
        val merfolk = Merfolk()
        val parseControl = Control(AXIS_BUDGET)
        val model = assertNotNull(merfolk.parse(source, control = parseControl).model, name)
        var units = parseControl.workUsed
        for (width in listOf(Double.POSITIVE_INFINITY, 358.0)) {
            val control = Control(AXIS_BUDGET)
            val result = merfolk.scene(model, TestTextMeasurer(), control = control, viewport = Viewport(WidthClass.of(width)), policy = LayoutPolicy.ADAPTIVE)
            assertEquals(listOf(DiagnosticCode.WORK_BUDGET_EXCEEDED), result.diagnostics.map { it.code }, "$name: ${result.diagnostics}")
            // Stopped at the first check past the budget: no charge between two checks is this large.
            assertTrue(control.workUsed <= AXIS_BUDGET + 10_000, "$name: ${control.workUsed} units")
            units += control.workUsed
        }
        return units
    }

    @Test
    fun ganttAxisWorkStopsAtTheBudget() {
        val units = axisCases.associate { (name, source) ->
            assertTrue(source.length <= 50_000, "$name: ${source.length} units")
            name to runToTheBudget(name, source)
        }
        assertEquals(AXIS_UNITS, units)
    }

    /** The units [runToTheBudget] charges for each of [axisCases]. */
    private val AXIS_UNITS: Map<String, Long> = mapOf(
        "gantt-axis-20000-long-ticks" to 400_483L,
        "gantt-axis-format-expansion" to 400_601L,
    )

    /**
     * Markdown texts past the label length limit, which the parsers cut before lexing: the lexer itself
     * on all of each. The lexer charges a unit per UTF-16 unit of its text before it lexes; these texts
     * are the performance gate's `lexer` coverage entries, whose time per unit its coverage check
     * bounds, so a lexer that went back to scanning ahead from every delimiter fails there.
     */
    private val lexerCases: List<Pair<String, String>> = listOf(
        "emphasis that never closes" to "**a ".repeat(12_000),
        "single emphasis" to "*a ".repeat(16_000),
        "underscores" to "_a ".repeat(16_000),
        "nested emphasis" to "*".repeat(20_000) + "a" + "*".repeat(20_000),
        "HTML comments never closed" to "<!--".repeat(12_000),
        "processing instructions" to "<?".repeat(20_000),
        "strikethrough never closed" to "~~a~ ".repeat(9_000),
        "links never closed" to "[a](".repeat(12_000),
        "images never closed" to "![a](".repeat(9_600),
        "a link title of escaped quotes" to "[a](x \"" + "\\\"".repeat(20_000),
        "code spans in link labels" to "[`a".repeat(15_000),
        "escapes" to "\\!".repeat(20_000),
        "URL trailing punctuation" to "www.a" + ")".repeat(40_000),
        "an address domain" to "a@" + "a.-".repeat(15_000),
        "autolink addresses" to "<a@".repeat(15_000),
        "address characters" to "~".repeat(45_000) + "a",
    )

    @Test
    fun theLexerStaysNearLinearOnTextPastTheLimit() {
        for ((name, text) in lexerCases) {
            assertTrue(text.length in 40_000..50_000, "$name: ${text.length} units")
            val out = StringBuilder()
            val control = Control()
            MarkedInline.lex(text, out, ArrayList(), control)
            assertEquals(text.length.toLong(), control.workUsed, name)
            assertTrue(out.isNotEmpty(), name)
        }
    }

    /**
     * Sources with thousands of diagnostics, each of which validate gives a hint and a source line: on
     * many lines, on one long line (each hint and excerpt reads only near its diagnostic), and code
     * fences, which the lint matches against the parse's diagnostics and nodes. Each finds the same
     * diagnostics and writes the same texts in both languages ([VALIDATE_SIZES]); validate and its two
     * texts on each are the performance gate's `validate` coverage entries, charged the source's length,
     * so reading the whole line or every diagnostic for each, which was quadratic, fails there.
     */
    private val validateCases: List<Pair<String, String>> = listOf(
        "many unquoted labels" to "flowchart TD\n" + "A[foo (bar)] --> B\n".repeat(2_600),
        "one long line of icons" to "flowchart TD\n" + (0 until 2_000).joinToString("") { "n$it@{ icon: 'x' };" },
        "many smart quotes" to "flowchart TD\n" + "A[\u201Cx (y)\u201D] --> B\n".repeat(2_700),
        "many sequence messages with pipe labels" to "sequenceDiagram\n" + "A->>|x| B\n".repeat(4_900),
        "many sequence messages cut by a semicolon" to "sequenceDiagram\n" + "A->>B: x; y\n".repeat(4_000),
        "many code fences drawn as a node" to "flowchart TD\n" + "```\n".repeat(12_000),
        "many code fences the parse rejects" to "sequenceDiagram\n" + "```\n".repeat(12_000),
    )

    /** Each of [validateCases]: its diagnostics, and the UTF-16 units of its prompt text and of its JSON. */
    private val VALIDATE_SIZES: Map<String, List<Int>> = mapOf(
        "many unquoted labels" to listOf(2_600, 438_761, 1_143_742),
        "one long line of icons" to listOf(2_000, 772_441, 1_010_576),
        "many smart quotes" to listOf(2_700, 609_661, 1_352_506),
        "many sequence messages with pipe labels" to listOf(4_900, 1_143_357, 2_492_502),
        "many sequence messages cut by a semicolon" to listOf(4_000, 1_124_789, 2_213_883),
        "many code fences drawn as a node" to listOf(12_000, 2_534_804, 5_974_199),
        "many code fences the parse rejects" to listOf(12_000, 1_586_763, 5_170_195),
    )

    @Test
    fun validateFindsThousandsOfDiagnosticsAndWritesThem() {
        val sizes = LinkedHashMap<String, List<Int>>()
        for ((name, source) in validateCases) {
            assertTrue(source.length <= 50_000, "$name: ${source.length} units")
            val v = Merfolk().validate(source)
            assertTrue(v.diagnostics.size >= 2_000, "$name: ${v.diagnostics.size} diagnostics")
            sizes[name] = listOf(v.diagnostics.size, v.toPromptText().length, v.toJson().length)
        }
        assertEquals(VALIDATE_SIZES, sizes)
    }

    private fun b36(n: Int): String = n.toString(36)

    /** The render-limits audit's architecture input: groups attached by like sides to a long aligned row. */
    private fun architectureGroupSlide(line: Int = 1_150, groups: Int = 48, arm: Int = 9): String {
        val lines = ArrayList<String>()
        lines.add("architecture-beta")
        for (i in 0 until line) lines.add("service l" + b36(i))
        for (g in 0 until groups) lines.add("group g" + b36(g))
        for (g in 0 until groups) for (j in 0 until 2 * arm - 1) lines.add("service m${b36(g)}_${b36(j)} in g${b36(g)}")
        lines.add("align row " + (0 until line).joinToString(" ") { "l" + b36(it) })
        for (g in 0 until groups) {
            lines.add("align row " + (0 until arm).joinToString(" ") { "m${b36(g)}_${b36(it)}" })
            lines.add("align column " + (arm - 1 until 2 * arm - 1).joinToString(" ") { "m${b36(g)}_${b36(it)}" })
        }
        for (g in 0 until groups) lines.add("l${b36(g)}:T -- T:m${b36(g)}_0")
        return lines.joinToString("\n") + "\n"
    }

    /**
     * Inputs of the render-limits audit (docs/design/2026-12-01-render-limits.md, "Work the budget does
     * not see"; tools/perf/budget/uncharged/, the same sources but where named): loops that took up to
     * seconds while charging a few units. Each is now near-linear and charges its work: [units] are
     * the parse's, the scene's as authored and the third stage's (the adaptive scene at 390 points, or
     * the [transcript]), the same in Kotlin and Swift. Their time per unit is the performance gate's
     * coverage check's (its `hostile` inputs, under these names).
     */
    private class Charged(val name: String, val source: String, val units: List<Long>, val transcript: Boolean = false)

    private val charged: List<Charged> by lazy {
        listOf(
            // Mermaid's encodeEntities, before every family: from every `:` a scan to the line's last `;`.
            Charged("a pie title of colons", "pie title style classDef" + ":".repeat(49_900) + ";\n\"a\" : 1\n", listOf(6245L, 255L, 255L)),
            Charged("a style line of colons", "flowchart TD\nA\nstyle A classDef" + ":".repeat(49_900) + ";\n", listOf(22_891L, 4L, 4L)),
            // A ticket of `$`` patterns, each the base URL's 24,000-unit prefix again: cut at 50,000 units,
            // made and sanitised once for the cards that share it.
            Charged(
                "kanban ticket patterns",
                "---\nconfig:\n  kanban:\n    ticketBaseUrl: 'https://e.x/" + "a".repeat(24_000) + "#TICKET#'\n---\nkanban\n  todo[Todo]\n" +
                    (0 until 38).joinToString("") { "    c$it[C]@{ ticket: \"" + "\$`".repeat(300) + "\" }\n" },
                listOf(6063L, 52_891L, 52_891L),
            ),
            // A long base URL of nested entities (33 rounds of decoding) on 1,980 cards with one ticket.
            Charged(
                "kanban cards sharing a long link",
                "---\nconfig:\n  kanban:\n    ticketBaseUrl: 'https://e.x/&" + "#38;".repeat(40) + "a".repeat(20_000) + "'\n---\nkanban\ntodo\n" +
                    " a@{ticket: x}\n".repeat(1_980),
                listOf(10_206L, 22_156L, 22_156L),
            ),
            // Sankey's prefix and suffix on every node's label and every node's and link's spoken text;
            // 100 links, not the audit's 500, so the test measurer's 2,000-unit labels do not dominate.
            Charged(
                "sankey prefix and suffix",
                "---\nconfig:\n  sankey:\n    prefix: '" + "p".repeat(23_800) + "'\n    suffix: '" + "s".repeat(23_800) + "'\n---\nsankey-beta\n" +
                    (0 until 100).joinToString("") { "a$it,b$it,1\n" },
                listOf(6179L, 92_920L, 147_132L),
            ),
            // Groups wider than 64 cells sliding along a row of 1,150 services.
            Charged("architecture groups sliding along a row", architectureGroupSlide(), listOf(11_374L, 64_629L, 126_999L)),
            // A git graph string scan from every `"` of `"\"\…` to the end.
            Charged("git graph quotes never closed", "gitGraph\n" + "\"\\".repeat((50_000 - 20 - 9) / 2), listOf(6251L, 2L, 2L)),
            // js-yaml's duplicated-key check on a flow map of 4,500 keys (the audit's are theme variables,
            // each also checked by deriving the whole theme; these are a key merfolk ignores).
            Charged(
                "a YAML flow map of many keys",
                "---\nconfig:\n  extra: {" + (0 until 4_500).joinToString(", ") { "v$it: 1" } + "}\n---\npie\n\"a\" : 1\n",
                listOf(9972L, 5L, 5L),
            ),
            // One curve's 11,500 entries searched for each of 2,000 axes, all named `a`.
            Charged(
                "radar entries by name",
                ("radar-beta\nticks 0\naxis " + (0 until 2_000).joinToString(",") { "a" } + "\ncurve c{").let { head ->
                    head + "z 1,".repeat((50_000 - 10 - head.length - 5) / 4) + "a 1}\n"
                },
                listOf(19_925L, 6141L, 6141L),
            ),
            // A 38,000-unit axis label in every one of 1,999 curves' spoken text.
            Charged(
                "radar axis label in every curve",
                ("curve " + (0 until 1_999).joinToString(",") { "c$it{1}" } + "\n").let { curves ->
                    "radar-beta\naxis a[\"" + "x".repeat(50_000 - 10 - 11 - curves.length - 20) + "\"]\n" + curves
                },
                listOf(6254L, 252_147L, 252_147L),
            ),
            // A mindmap blank line before a token: a search for `%%` to the end of the text, each time.
            Charged("mindmap blank lines", "mindmap\nroot\n" + ":::%\n:::\n \n".repeat((50_000 - 13) / 11), listOf(15_343L, 2L, 2L)),
            // A 33,500-unit category in every one of 1,990 bars' spoken text.
            Charged("xy chart category in every bar", "xychart-beta\nx-axis [" + "a".repeat(33_500) + "]\n" + "bar [1]\n".repeat(1_990), listOf(10_165L, 251_007L, 251_007L)),
            // The transcript's block end: a search of every element for its own.
            Charged(
                "sequence transcript of many blocks",
                "sequenceDiagram\nA->B:x\nalt\n" + "else\n".repeat((50_000 - 27 - 4 - 9 * 999) / 5) + "end\n" + "loop\nend\n".repeat(999),
                listOf(16_447L, 10_201L, 10_199L), transcript = true,
            ),
            // An early activation ended after 1,135 later ones, 520 times: each later one moves, and the moves
            // are charged, a unit per 32 (the audit's input is twice the size each way, 152,034 units for
            // its scene).
            Charged(
                "sequence activations ended out of order",
                "sequenceDiagram\nparticipant a\nparticipant b\n" + "activate a\n".repeat(520) + "activate b\n".repeat(1_135) + "deactivate a\n".repeat(520),
                listOf(5305L, 39_619L, 114_499L),
            ),
        )
    }

    /** [c]'s three stages, as the performance gate runs them; the units each charged. */
    private fun chargedRun(c: Charged): List<Long> {
        val merfolk = Merfolk()
        val parse = Control()
        val model = assertNotNull(merfolk.parse(c.source, control = parse).model, c.name)
        val scene = Control()
        assertNotNull(merfolk.scene(model, TestTextMeasurer(), control = scene).scene, c.name)
        val third = Control()
        val policy = if (c.transcript) LayoutPolicy.TRANSCRIPT else LayoutPolicy.ADAPTIVE
        assertNotNull(merfolk.scene(model, TestTextMeasurer(), control = third, viewport = Viewport(WidthClass.of(390.0)), policy = policy).scene, c.name)
        return listOf(parse.workUsed, scene.workUsed, third.workUsed)
    }

    @Test
    fun workTheBudgetDidNotSeeIsCharged() {
        for (c in charged) {
            assertTrue(c.source.length <= 50_000, "${c.name}: ${c.source.length} units")
            assertEquals(c.units, chargedRun(c), c.name)
        }
    }

    @Test
    fun aLabelPastTheLimitIsDrawnCutWithAWarning() {
        val source = "graph TD\nA[\"" + "x".repeat(2_500) + "\"]\nB[\"" + "y".repeat(2_000) + "\"]"
        for (mode in listOf(ParseMode.STRICT, ParseMode.LENIENT)) {
            val parsed = Merfolk().parse(source, mode)
            val warnings = parsed.diagnostics.filter { it.code == DiagnosticCode.LABEL_TOO_LONG }
            assertEquals(1, warnings.size, parsed.diagnostics.toString())
            assertEquals(Severity.WARNING, warnings[0].severity)
            assertEquals("A label is longer than the limit of 2000 characters; it is drawn cut, ending in …", warnings[0].message)
            assertEquals(9, warnings[0].range.start)
        }
        val model = assertNotNull(Merfolk().parse(source).model) as FlowchartModel
        // The model keeps the whole text.
        assertEquals(2_500, model.nodes[0].label.length)
        val scene = assertNotNull(Merfolk().scene(model, TestTextMeasurer()).scene)
        val texts = ArrayList<String>()
        fun collect(ops: List<DrawOp>) {
            for (op in ops) {
                if (op is DrawOp.Text) texts.add(op.text)
                if (op is DrawOp.Group) collect(op.ops)
            }
        }
        collect(scene.ops)
        assertEquals("x".repeat(1_999) + "…", texts.first { it.startsWith("x") })
        assertEquals("y".repeat(2_000), texts.first { it.startsWith("y") })
        // A surrogate pair at the cut is kept whole or left out, never split.
        assertEquals("a".repeat(1_998) + "…", TextRequest("a".repeat(1_998) + "😀".repeat(10), 16.0).text)
        assertEquals("a".repeat(1_997) + "😀…", TextRequest("a".repeat(1_997) + "😀".repeat(10), 16.0).text)
    }

    @Test
    fun aMarkdownLabelIsLexedOnlyToTheLimit() {
        val parsed = Merfolk().parse(md("**bold** " + "x".repeat(3_000)))
        assertTrue(parsed.diagnostics.any { it.code == DiagnosticCode.LABEL_TOO_LONG })
        val node = (assertNotNull(parsed.model) as FlowchartModel).nodes[0]
        assertEquals(2_000 - "**".length * 2, node.label.length)
        assertTrue(node.label.endsWith("x…"))
        assertEquals(listOf(TextSpan(0, 4, TextStyle(700, false))), node.labelSpans)
    }

    @Test
    fun theLexerChargesTheWorkBudget() {
        // One unit per unit of a Markdown label's text, where the parser reads it: a budget that the
        // statements alone fit stops on the label.
        val source = md("**a ".repeat(500))
        val used = Control()
        Merfolk().parse(source, control = used)
        val withoutLabel = Control()
        Merfolk().parse("graph TD\nA[\"`a`\"]", control = withoutLabel)
        assertTrue(used.workUsed >= withoutLabel.workUsed + 1_900, "${used.workUsed} and ${withoutLabel.workUsed}")
        val tight = Control(workBudget = withoutLabel.workUsed + 100)
        val stopped = Merfolk().parse(source, control = tight)
        assertEquals(listOf(DiagnosticCode.WORK_BUDGET_EXCEEDED), stopped.diagnostics.map { it.code })
    }

    private companion object {
        /** The work budget of each stage of the full-size Gantt axis cases. */
        const val AXIS_BUDGET = 200_000L
    }

    @Test
    fun anOversizedSourceIsRejectedReadingOnlyTheLimit() {
        // A smoke timing, the one CPU-time bound left in this file: no work is charged before the
        // length check, so units cannot tell reading 50,000 units from reading 20 million. The bound is
        // generous (0 to 2 ms here): a scan of the whole text is over it.
        val huge = "graph TD\n" + "x".repeat(20_000_000)
        val bound = cpuBound(100)
        val ms = cpuMillis(bound) {
            val r = Merfolk().parse(huge)
            assertEquals(listOf(DiagnosticCode.SOURCE_TOO_LONG), r.diagnostics.map { it.code })
            assertEquals("The source is longer than the limit of 50000 characters", r.diagnostics[0].message)
            assertEquals(SourceRange(50_000, 50_001, 2, 49_992, 2, 49_993), r.diagnostics[0].range)
        }
        assertTrue(ms < bound, "took $ms ms, bound $bound")
        // A surrogate pair at the limit is the character past it, whole.
        val pair = "x".repeat(10) + "😀"
        assertEquals(SourceRange(10, 12, 1, 11, 1, 13), Merfolk(Limits(maxSourceLength = 10)).parse(pair).diagnostics[0].range)
    }
}
