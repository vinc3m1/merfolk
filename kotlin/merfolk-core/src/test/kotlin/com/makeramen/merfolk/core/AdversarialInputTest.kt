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

    private fun classDefs(header: String, node: (Int) -> String, nodes: Int): String =
        header + "\nclassDef c " + (0 until 1_400).joinToString(",") { "stroke-width:1px" } + "\n" + (0 until nodes).joinToString("") { node(it) }

    private val cases: List<Pair<String, String>> = listOf(
        // Markdown labels: marked's rules scan ahead from every start on text that never closes.
        "emphasis that never closes" to md("**a ".repeat(12_000)),
        "single emphasis" to md("*a ".repeat(16_000)),
        "underscores" to md("_a ".repeat(16_000)),
        "nested emphasis" to md("*".repeat(20_000) + "a" + "*".repeat(20_000)),
        "HTML comments never closed" to md("<!--".repeat(12_000)),
        "processing instructions" to md("<?".repeat(20_000)),
        "strikethrough never closed" to md("~~a~ ".repeat(9_000)),
        "links never closed" to md("[a](".repeat(12_000)),
        "a link title of escaped quotes" to md("[a](x \"" + "\\\"".repeat(20_000)),
        "code spans in link labels" to md("[`a".repeat(15_000)),
        "escapes" to md("\\!".repeat(20_000)),
        "URL trailing punctuation" to md("www.a" + ")".repeat(40_000)),
        "an address domain" to md("a@" + "a.-".repeat(15_000)),
        "autolink addresses" to md("<a@".repeat(15_000)),
        "address characters" to md("~".repeat(45_000) + "a"),
        "many long Markdown labels" to "graph TD\n" + (0 until 20).joinToString("") { "n$it[\"`" + "**a ".repeat(600) + "`\"]\n" },
        "a state label read as Markdown" to "stateDiagram-v2\ns1: " + "**a ".repeat(12_000),
        "a requirement text read as Markdown" to "requirementDiagram\nrequirement r {\n  text: \"" + "**a ".repeat(12_000) + "\"\n}",
        // A label past the length limit is drawn cut.
        "a long plain label" to "graph TD\nA[\"" + "x ".repeat(24_000) + "\"]",
        // classDef with thousands of declarations on thousands of elements.
        "flowchart classDef" to classDefs("graph TD", { "n$it:::c\n" }, 1_900),
        "class diagram classDef" to classDefs("classDiagram", { "class n$it:::c\n" }, 1_500),
        "state classDef" to classDefs("stateDiagram-v2", { "n$it:::c\n" }, 1_900),
        "ER classDef" to classDefs("erDiagram", { "n$it:::c\n" }, 1_900),
        "block classDef" to classDefs("block-beta", { "n$it\nclass n$it c\n" }, 1_000),
        "requirement classDef" to classDefs("requirementDiagram", { "element n$it {\n}\nclass n$it c\n" }, 700),
        // Journeys with thousands of actors.
        "a task with thousands of actors" to "journey\nsection S\nTask: 5: " + (0 until 7_000).joinToString(",") { "a$it" },
        "many tasks with many actors" to "journey\nsection S\n" + (0 until 300).joinToString("") { "T$it: 5: " + (0 until 20).joinToString(",") { a -> "a$a$it" } + "\n" },
        // Sequence diagrams with thousands of nested activations.
        "nested activations" to "sequenceDiagram\n" + "A->>+B: x\n".repeat(4_900),
        "activations between messages" to "sequenceDiagram\n" + "activate B\nA->>B: x\n".repeat(2_400),
        "activations ended in the middle" to "sequenceDiagram\nA->>B: x\n" + "activate A\nactivate B\n".repeat(1_100) + "A->>B: y\n" + "deactivate A\n".repeat(1_100),
        "activations and deactivations" to "sequenceDiagram\n" + "A->>+B: x\nB-->>-A: y\n".repeat(2_300),
    )

    private fun run(source: String) {
        val merfolk = Merfolk()
        var lenient: ParseResult? = null
        for (mode in listOf(ParseMode.STRICT, ParseMode.LENIENT)) {
            val parsed = merfolk.parse(source, mode)
            assertTrue(parsed.diagnostics.none { it.code == DiagnosticCode.INTERNAL_ERROR }, parsed.diagnostics.toString())
            lenient = parsed
        }
        val model = assertNotNull(lenient?.model)
        for (width in listOf(Double.POSITIVE_INFINITY, 358.0)) {
            val result = merfolk.scene(model, TestTextMeasurer(), viewport = Viewport(WidthClass.of(width)), policy = LayoutPolicy.ADAPTIVE)
            assertNotNull(result.scene, result.diagnostics.toString())
        }
    }

    @Test
    fun adversarialInputsStayFast() {
        // Both parses and both scenes: each case takes 5 to 160 ms here in a fresh test JVM, the most for
        // the 4,900-message sequence diagrams (their size, not their activations); the bound leaves room
        // for a slower machine.
        for ((name, source) in cases) {
            assertTrue(source.length <= 50_000, "$name: ${source.length} units")
            val ms = cpuMillis(1_000) { run(source) }
            println("adversarial input: $ms ms for $name")
            assertTrue(ms < 1_000, "took $ms ms on $name")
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

    @Test
    fun anOversizedSourceIsRejectedReadingOnlyTheLimit() {
        val huge = "graph TD\n" + "x".repeat(20_000_000)
        val ms = cpuMillis(100) {
            val r = Merfolk().parse(huge)
            assertEquals(listOf(DiagnosticCode.SOURCE_TOO_LONG), r.diagnostics.map { it.code })
            assertEquals("The source is longer than the limit of 50000 characters", r.diagnostics[0].message)
            assertEquals(SourceRange(50_000, 50_001, 2, 49_992, 2, 49_993), r.diagnostics[0].range)
        }
        assertTrue(ms < 100, "took $ms ms")
        // A surrogate pair at the limit is the character past it, whole.
        val pair = "x".repeat(10) + "😀"
        assertEquals(SourceRange(10, 12, 1, 11, 1, 13), Merfolk(Limits(maxSourceLength = 10)).parse(pair).diagnostics[0].range)
    }
}
