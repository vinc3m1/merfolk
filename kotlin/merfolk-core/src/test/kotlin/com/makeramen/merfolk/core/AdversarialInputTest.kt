package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

// Inputs under the source length limit that once took seconds (the 2026-11-27 design review): each
// is parsed in both modes and drawn as authored and fitted to a phone, in bounded time. Same cases,
// in the same order, as swift/Tests/MerfolkCoreTests/AdversarialInputTests.swift.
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

    /**
     * Each case, its source, and the most CPU time it may take in this test JVM, once its code is
     * compiled (both parses and both scenes): about four times what it takes on an M5 Pro (3 to 57 ms,
     * alone or in the whole suite), at least 100 ms, so a change that makes one several times slower
     * fails; on a slower machine, as much more as [cpuBound] says. The 4,900-message sequence diagram costs its size, not its activations.
     * [maxUnits], where set, bounds the work units the lenient parse and both scenes charge.
     */
    private class Case(val name: String, val source: String, val boundMs: Long = 100, val maxUnits: Long = Long.MAX_VALUE)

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
        Case("flowchart classDef", classDefs("graph TD", { "n$it:::c\n" }, 1_900), 200),
        // The class parser reads only colours in a classDef (no `stroke-width`).
        Case("class diagram classDef", classDefs("classDiagram", { "class n$it:::c\n" }, 1_500, "fill:#fff"), 150),
        Case("state classDef", classDefs("stateDiagram-v2", { "n$it\nclass n$it c\n" }, 1_200), 150),
        Case("ER classDef", classDefs("erDiagram", { "n$it:::c\n" }, 1_900), 150),
        Case("block classDef", classDefs("block-beta", { "n$it\nclass n$it c\n" }, 1_000), 150),
        Case("requirement classDef", classDefs("requirementDiagram", { "element n$it {\n}\nclass n$it c\n" }, 700)),
        // One linkStyle of thousands of declarations on hundreds of edges.
        Case("linkStyle on many edges", linkStyles(490, "stroke:#000", 1_500), 150),
        Case("linkStyle of widths on many edges", linkStyles(490, "stroke-width:1px", 1_000, default = true), 150),
        // Journeys with thousands of actors.
        Case("a task with thousands of actors", "journey\nsection S\nTask: 5: " + (0 until 7_000).joinToString(",") { "a$it" }, 150),
        Case("many tasks with many actors", "journey\nsection S\n" + (0 until 300).joinToString("") { "T$it: 5: " + (0 until 20).joinToString(",") { a -> "a$a$it" } + "\n" }),
        // Sequence diagrams with thousands of nested activations.
        Case("nested activations", "sequenceDiagram\n" + "A->>+B: x\n".repeat(4_900), 200),
        Case("activations between messages", "sequenceDiagram\n" + "activate B\nA->>B: x\n".repeat(2_400)),
        Case("activations ended in the middle", "sequenceDiagram\nA->>B: x\n" + "activate A\nactivate B\n".repeat(1_100) + "A->>B: y\n" + "deactivate A\n".repeat(1_100), 150),
        Case("activations and deactivations", "sequenceDiagram\n" + "A->>+B: x\nB-->>-A: y\n".repeat(2_300), 150),
        // Work the work budget did not see (the render-limits audit, tools/perf/budget/uncharged/, and the
        // perf gate's Regressions): each must draw within its units as well as its time.
        // A packet's rows split again for a phone: each piece measured the field's whole label (821
        // million units of text for 1 unit each, 17 s), and 8 million one-bit pieces ran out of memory.
        Case("packet pieces split again for a phone", packet(4_096 * 100, "x".repeat(2_000)), 150, 200_000),
        Case("packet pieces of a label of many lines", packet(4_096 * 6, "x\n".repeat(1_000)), 150, 200_000),
        Case("a packet of 2,000 rows split again for a phone", packet(4_096 * 2_000, "x"), 150, 200_000),
        // A journey actor's name cut a character at a time, each prefix measured: quadratic in zero-width marks.
        Case("a journey legend cut a character at a time", legendHead + "a".repeat(50) + "\u0301".repeat(50_000 - legendHead.length - 60) + "\n", 150, 50_000),
        // A message names its participants: a scan of all of them for each.
        Case("participants named by thousands of messages", participantLookups(), 150, 200_000),
        // Each item of a themeVariables list is its own variable: a whole theme derivation for each.
        Case("thousands of theme variables in one list", "%%{init: {\"themeVariables\": {\"pie1\": [" + (0 until 12_000).joinToString(",") { "\"!\"" } + "]}}}%%\npie\n\"a\" : 1\n", 200, 50_000),
        // Statements whose items expand: an id list that is one token naming an id thousands of times,
        // or ids × items stored. Smaller than the audit's where Mermaid's model is ids × items itself.
        // A click's link sanitised (up to 33 decoding rounds) once per id.
        Case("a click naming one node thousands of times with a long link", "flowchart TD\nA\nclick " + list("A", 12_000) + " href \"https://a.example/" + "%2541".repeat(5_000) + "\"\n", 100, 20_000),
        // `classDef a,a,…` stores ids × declarations, as Mermaid does: charged per declaration stored and resolved.
        Case("a classDef naming one class many times", "flowchart TD\nclassDef " + list("a", 300) + " " + list("x:1", 300) + "\nA:::a\n", 100, 400_000),
        // A class's cssClasses copied at each id it was appended to.
        Case("a cssClass naming one class many times", "classDiagram\nclass a\ncssClass \"" + list("a", 1_000) + "\" " + "x".repeat(1_000) + "\n", 100, 1_500_000),
        // Every class's cssClasses searched for an id once per repetition of the id.
        Case(
            "a classDef against long class lists",
            "classDiagram\n" + (0 until 300).joinToString("") { "class c$it\n" } + "cssClass \"" + (0 until 300).joinToString(",") { "c$it" } + "\" " +
                "x".repeat(4_000) + "\nclassDef " + list("y", 2_000) + " fill:#f00\n",
            100, 2_000_000,
        ),
        // A fresh list of every style for each id.
        Case("a state style of many ids and styles", "stateDiagram-v2\nstyle a" + ",".repeat(24_900) + " x" + ",".repeat(24_900) + "x\n", 100, 75_000),
        // The lexer's look-ahead rules scanned the line from every `state` keyword on it.
        Case("many state keywords on one line", "stateDiagram-v2\n" + "state a ".repeat(6_200) + "\n", 100, 40_000),
        // A state's classes joined at every visit.
        Case("a state with thousands of classes visited thousands of times", "stateDiagram-v2\nclass " + list("a", 3_000) + " " + "c".repeat(500) + "\n" + "a\n".repeat(3_000), 100, 2_000_000),
        // A state's descriptions copied at every visit.
        Case("a state described thousands of times", "stateDiagram-v2\n" + "a:x\n".repeat(6_000), 100, 60_000),
        // ER `class` stores ids × names, as Mermaid does: charged per name stored and merged.
        Case("an ER class naming one entity many times", "erDiagram\na\nclass " + list("a", 300) + " " + list("x", 300) + "\n", 100, 400_000),
        // `classes.includes(id)` a scan of ids × names for each classDef id.
        Case(
            "a requirement classDef against long class lists",
            "requirementDiagram\nelement a {\n}\nclass " + list("a", 400) + " " + list("x", 400) + "\nclassDef " + list("y", 200) + " fill:#f00\n",
            100, 250_000,
        ),
        // Each classDef looked its name up among those before it.
        Case("thousands of quadrant classDefs", "quadrantChart\n" + (0 until 2_000).joinToString("") { "classDef c$it radius:1\n" }, 100, 5_000),
        // Gantt charts (the audit's, and the probe's charts at the limits): the schedule, its excluded-day
        // walks, the axis and the measuring charged as they go, dates read once and in linear time. The
        // axis cases are smaller than the audit's (ganttAxisWorkStopsAtTheBudget has those).
        // A date format of unclosed brackets: a scan to `]` from every `[`, at every date read.
        Case("a Gantt date format of unclosed brackets", "gantt\ndateFormat " + "[".repeat(48_000) + "\nsection s\na :2020-01-01, 1d\n", 100, 9_000),
        // A 45,000-digit date read for a word token, in each of the tolerant schedule's eleven passes.
        Case("a Gantt date of 45,000 digits", "gantt\ndateFormat MMMM\nsection s\na :" + "1".repeat(45_000) + ", 1d\n", 100, 400_000),
        // Each day walked formatted with a long format: excluded days, then the drawn ranges of included ones.
        Case(
            "Gantt days excluded with a long format",
            "gantt\ndateFormat " + "[".repeat(2_000) + "\nexcludes weekends\nsection s\na :2020-01-01, 1200d\n", 100, 11_000,
        ),
        Case(
            "Gantt days included with a long format",
            "gantt\ndateFormat " + "[".repeat(3_000) + "\nincludes 2099-01-01\nsection s\na :2020-01-01, 1800d\n", 100, 7_000,
        ),
        // Week ticks 99,999 weeks apart over JavaScript's whole date range.
        Case("Gantt week ticks far apart", "gantt\ndateFormat x\ntickInterval 99999week\nsection s\na :0, 8640000000000000\n", 100, 3_500),
        // A click naming one task 12,000 times with long callback arguments, split for each id.
        Case(
            "a Gantt click naming one task thousands of times",
            "gantt\ndateFormat YYYY-MM-DD\nsection s\na :a, 2020-01-01, 1d\nclick " + list("a", 12_000) + " call f(" + "x".repeat(25_000) + ")\n", 100, 18_000,
        ),
        // Axis labels of 91 `%c`, and of 2,000 `%c` (each label written only to its cut).
        Case(
            "Gantt axis labels of 2,000 units",
            "gantt\ndateFormat YYYY-MM-DD\naxisFormat " + "%c".repeat(91) + "\ntickInterval 1000day\nsection s\na :0500-01-01, 0516-09-01\n", 150, 800_000,
        ),
        Case(
            "Gantt axis labels written from 2,000 directives",
            "gantt\ndateFormat YYYY-MM-DD\naxisFormat " + "%c".repeat(2_000) + "\ntickInterval 1day\nsection s\na :2000-01-01, 199d\n", 150, 800_000,
        ),
        // The probe's: 2,000 chained tasks (cut to the source limit, so the last is not a date and the
        // tolerant schedule takes eleven passes), and 150 four-year tasks without weekends, about 307,000
        // days walked in each scene.
        Case(
            "2,000 chained Gantt tasks",
            ("gantt\ndateFormat YYYY-MM-DD\nsection A\n" + (0 until 2_000).joinToString("") { if (it == 0) "t0 :t0, 2020-01-01, 1d\n" else "t$it :t$it, after t${it - 1}, 1d\n" }).take(50_000),
            150, 300_000,
        ),
        Case(
            "150 four-year Gantt tasks without weekends",
            "gantt\ndateFormat YYYY-MM-DD\nexcludes weekends\nsection A\n" + (0 until 150).joinToString("") { "t$it :t$it, 2000-01-03, 1460d\n" }, 150, 900_000,
        ),
    )

    /**
     * Both parses and both scenes of [source], and the units the lenient parse and the scenes charge.
     * Each parse must report no error, so a case that stops parsing (and so stops reaching the code it
     * is for) fails instead of passing quickly.
     */
    private fun run(source: String): Long {
        val merfolk = Merfolk()
        var lenient: ParseResult? = null
        var units = 0L
        for (mode in listOf(ParseMode.STRICT, ParseMode.LENIENT)) {
            val control = Control()
            val parsed = merfolk.parse(source, mode, control)
            assertTrue(parsed.diagnostics.none { it.severity == Severity.ERROR }, parsed.diagnostics.toString())
            lenient = parsed
            units = control.workUsed
        }
        val model = assertNotNull(lenient?.model)
        for (width in listOf(Double.POSITIVE_INFINITY, 358.0)) {
            val control = Control()
            val result = merfolk.scene(model, TestTextMeasurer(), control = control, viewport = Viewport(WidthClass.of(width)), policy = LayoutPolicy.ADAPTIVE)
            assertNotNull(result.scene, result.diagnostics.toString())
            units += control.workUsed
        }
        return units
    }

    @Test
    fun adversarialInputsStayFast() {
        for (case in cases) {
            assertTrue(case.source.length <= 50_000, "${case.name}: ${case.source.length} units")
            // A first run outside the timing, so a case is not charged for loading and compiling code.
            val units = run(case.source)
            val bound = cpuBound(case.boundMs)
            val ms = cpuMillis(bound) { run(case.source) }
            println("adversarial input: $ms ms, $units units for ${case.name}")
            assertTrue(ms < bound, "took $ms ms on ${case.name}, bound $bound")
            assertTrue(units <= case.maxUnits, "${case.name} used $units units, bound ${case.maxUnits}")
        }
    }

    /**
     * The audit's two Gantt axis inputs at their full size (the cases above are smaller): 20,000 ticks of
     * 2,000-unit labels, and 10,000 written from 2,000 `%c` each. Seconds of CPU time for 32 units before
     * their ticks, labels and measuring were charged; under a budget of [AXIS_BUDGET] a stage, each scene
     * now stops at it with `MF3004`, at the first check past it, in bounded CPU time.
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
        for ((name, source) in axisCases) {
            assertTrue(source.length <= 50_000, "$name: ${source.length} units")
            val units = runToTheBudget(name, source)
            // 15 to 50 ms each here; they took 3.5 and 15.7 seconds.
            val bound = cpuBound(100)
            val ms = cpuMillis(bound) { runToTheBudget(name, source) }
            println("adversarial input: $ms ms, $units units for $name")
            assertTrue(ms < bound, "took $ms ms on $name, bound $bound")
        }
    }

    /**
     * Markdown texts past the label length limit, which the parsers cut before lexing: the lexer itself
     * on all of each, so a lexer that went back to scanning ahead from every delimiter fails here.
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
            MarkedInline.lex(text, out, ArrayList())
            out.setLength(0)
            // 1 to 20 ms each here; quadratic scanning takes seconds.
            val bound = cpuBound(100)
            val ms = cpuMillis(bound) { MarkedInline.lex(text, out, ArrayList()) }
            println("adversarial lexer input: $ms ms for $name")
            assertTrue(ms < bound, "took $ms ms on $name, bound $bound")
            assertTrue(out.isNotEmpty(), name)
        }
    }

    /**
     * Sources with thousands of diagnostics, each of which validate gives a hint and a source line: on
     * many lines, on one long line (each hint and excerpt reads only near its diagnostic), and code
     * fences, which the lint matches against the parse's diagnostics and nodes.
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

    @Test
    fun validateStaysFastOnThousandsOfDiagnostics() {
        for ((name, source) in validateCases) {
            assertTrue(source.length <= 50_000, "$name: ${source.length} units")
            val v = Merfolk().validate(source)
            assertTrue(v.diagnostics.size >= 2_000, "$name: ${v.diagnostics.size} diagnostics")
            v.toPromptText()
            v.toJson()
            // 25 to 75 ms each on an M5 Pro; reading the whole line or every diagnostic for each was quadratic.
            val bound = cpuBound(300)
            val ms = cpuMillis(bound) {
                val again = Merfolk().validate(source)
                again.toPromptText()
                again.toJson()
            }
            println("adversarial validate input: $ms ms for $name")
            assertTrue(ms < bound, "took $ms ms on $name, bound $bound")
        }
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
     * the [transcript]), the same in Kotlin and Swift. [boundMs] as for [cases].
     */
    private class Charged(val name: String, val source: String, val units: List<Long>, val boundMs: Long = 100, val transcript: Boolean = false)

    private val charged: List<Charged> by lazy {
        listOf(
            // Mermaid's encodeEntities, before every family: from every `:` a scan to the line's last `;`.
            Charged("a pie title of colons", "pie title style classDef" + ":".repeat(49_900) + ";\n\"a\" : 1\n", listOf(4L, 255L, 255L)),
            Charged("a style line of colons", "flowchart TD\nA\nstyle A classDef" + ":".repeat(49_900) + ";\n", listOf(16_650L, 4L, 4L)),
            // A ticket of `$`` patterns, each the base URL's 24,000-unit prefix again: cut at 50,000 units,
            // made and sanitised once for the cards that share it.
            Charged(
                "kanban ticket patterns",
                "---\nconfig:\n  kanban:\n    ticketBaseUrl: 'https://e.x/" + "a".repeat(24_000) + "#TICKET#'\n---\nkanban\n  todo[Todo]\n" +
                    (0 until 38).joinToString("") { "    c$it[C]@{ ticket: \"" + "\$`".repeat(300) + "\" }\n" },
                listOf(82L, 52_891L, 52_891L),
            ),
            // A long base URL of nested entities (33 rounds of decoding) on 1,980 cards with one ticket.
            Charged(
                "kanban cards sharing a long link",
                "---\nconfig:\n  kanban:\n    ticketBaseUrl: 'https://e.x/&" + "#38;".repeat(40) + "a".repeat(20_000) + "'\n---\nkanban\ntodo\n" +
                    " a@{ticket: x}\n".repeat(1_980),
                listOf(3966L, 22_156L, 22_156L),
            ),
            // Sankey's prefix and suffix on every node's label and every node's and link's spoken text;
            // 100 links, not the audit's 500, so the test measurer's 2,000-unit labels do not dominate.
            Charged(
                "sankey prefix and suffix",
                "---\nconfig:\n  sankey:\n    prefix: '" + "p".repeat(23_800) + "'\n    suffix: '" + "s".repeat(23_800) + "'\n---\nsankey-beta\n" +
                    (0 until 100).joinToString("") { "a$it,b$it,1\n" },
                listOf(100L, 55_420L, 109_632L), 200,
            ),
            // Groups wider than 64 cells sliding along a row of 1,150 services.
            Charged("architecture groups sliding along a row", architectureGroupSlide(), listOf(6237L, 64_629L, 126_999L)),
            // A git graph string scan from every `"` of `"\"\…` to the end.
            Charged("git graph quotes never closed", "gitGraph\n" + "\"\\".repeat((50_000 - 20 - 9) / 2), listOf(4L, 2L, 2L)),
            // js-yaml's duplicated-key check on a flow map of 4,500 keys (the audit's are theme variables,
            // each also checked by deriving the whole theme; these are a key merfolk ignores).
            Charged(
                "a YAML flow map of many keys",
                "---\nconfig:\n  extra: {" + (0 until 4_500).joinToString(", ") { "v$it: 1" } + "}\n---\npie\n\"a\" : 1\n",
                listOf(3L, 5L, 5L),
            ),
            // One curve's 11,500 entries searched for each of 2,000 axes, all named `a`.
            Charged(
                "radar entries by name",
                ("radar-beta\nticks 0\naxis " + (0 until 2_000).joinToString(",") { "a" } + "\ncurve c{").let { head ->
                    head + "z 1,".repeat((50_000 - 10 - head.length - 5) / 4) + "a 1}\n"
                },
                listOf(13_498L, 6016L, 6016L),
            ),
            // A 38,000-unit axis label in every one of 1,999 curves' spoken text.
            Charged(
                "radar axis label in every curve",
                ("curve " + (0 until 1_999).joinToString(",") { "c$it{1}" } + "\n").let { curves ->
                    "radar-beta\naxis a[\"" + "x".repeat(50_000 - 10 - 11 - curves.length - 20) + "\"]\n" + curves
                },
                listOf(7L, 2272L, 2272L),
            ),
            // A mindmap blank line before a token: a search for `%%` to the end of the text, each time.
            Charged("mindmap blank lines", "mindmap\nroot\n" + ":::%\n:::\n \n".repeat((50_000 - 13) / 11), listOf(9094L, 2L, 2L)),
            // A 33,500-unit category in every one of 1,990 bars' spoken text.
            Charged("xy chart category in every bar", "xychart-beta\nx-axis [" + "a".repeat(33_500) + "]\n" + "bar [1]\n".repeat(1_990), listOf(3985L, 2257L, 2257L)),
            // The transcript's block end: a search of every element for its own.
            Charged(
                "sequence transcript of many blocks",
                "sequenceDiagram\nA->B:x\nalt\n" + "else\n".repeat((50_000 - 27 - 4 - 9 * 999) / 5) + "end\n" + "loop\nend\n".repeat(999),
                listOf(10_198L, 10_201L, 10_199L), transcript = true,
            ),
            // An early activation ended after 1,135 later ones, 520 times: each later one moves, and each move
            // is charged (the audit's input is twice the size each way, 2,365,154 units for its scene).
            Charged(
                "sequence activations ended out of order",
                "sequenceDiagram\nparticipant a\nparticipant b\n" + "activate a\n".repeat(520) + "activate b\n".repeat(1_135) + "deactivate a\n".repeat(520),
                listOf(2179L, 592_379L, 1_772_779L),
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
    fun workTheBudgetDidNotSeeIsChargedAndStaysFast() {
        for (c in charged) {
            assertTrue(c.source.length <= 50_000, "${c.name}: ${c.source.length} units")
            val units = chargedRun(c)
            val bound = cpuBound(c.boundMs)
            val ms = cpuMillis(bound) { chargedRun(c) }
            println("adversarial charged input: $ms ms, units $units for ${c.name}")
            assertEquals(c.units, units, c.name)
            assertTrue(ms < bound, "took $ms ms on ${c.name}, bound $bound")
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
