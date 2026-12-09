package com.makeramen.merfolk.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Same cases, in the same order, as swift/Tests/MerfolkCoreTests/Families/Flowchart/FlowParserTests.swift.
class FlowParserTest {
    private fun lenient(source: String, limits: Limits = Limits()) = Merfolk(limits).parse(source, ParseMode.LENIENT)

    private fun strict(source: String, limits: Limits = Limits()) = Merfolk(limits).parse(source, ParseMode.STRICT)

    private fun model(result: ParseResult): FlowchartModel {
        val m = result.model
        assertTrue(m is FlowchartModel, "expected a flowchart model, got $m (${result.diagnostics})")
        return m
    }

    private fun codes(result: ParseResult): List<String> = result.diagnostics.map { it.code.code }

    @Test
    fun directions() {
        assertEquals(FlowDirection.TB, model(strict("flowchart\nA")).direction)
        assertEquals(FlowDirection.TB, model(strict("graph TD\nA")).direction)
        assertEquals(FlowDirection.TB, model(strict("graph TB\nA")).direction)
        assertEquals(FlowDirection.BT, model(strict("graph BT\nA")).direction)
        assertEquals(FlowDirection.LR, model(strict("graph LR\nA")).direction)
        assertEquals(FlowDirection.RL, model(strict("graph RL\nA")).direction)
        assertEquals(FlowDirection.LR, model(strict("graph >\nA")).direction)
        assertEquals(FlowDirection.RL, model(strict("graph <\nA")).direction)
        assertEquals(FlowDirection.BT, model(strict("graph ^\nA")).direction)
        assertEquals(FlowDirection.TB, model(strict("graph v\nA")).direction)
        assertEquals(FlowDirection.LR, model(strict("graph LR")).direction)
    }

    @Test
    fun headerErrors() {
        assertEquals(listOf("MF1001"), codes(strict("")))
        assertEquals(listOf("MF1001"), codes(lenient("   \n")))
        assertNull(lenient("venn-beta").model)
        assertEquals(listOf("MF1001"), codes(strict("graphs TD")))
        assertEquals(listOf("MF1002"), codes(strict("graph td\nA")))
        assertEquals(listOf("MF1003"), codes(strict("graph TD A-->B")))
        assertEquals(listOf("MF1003"), codes(strict("graph TD ;")))
        // Lenient keeps going after a bad header.
        val r = lenient("graph TD A-->B")
        assertEquals(2, model(r).nodes.size)
    }

    @Test
    fun laterLabelAndShapeWin() {
        val m = model(strict("graph TD\nA[one] --> B\nA\nA(two)\nB{b}"))
        assertEquals(listOf("A", "B"), m.nodes.map { it.id })
        assertEquals("two", m.nodes[0].label)
        assertEquals(NodeShape.ROUND, m.nodes[0].shape)
        assertEquals(NodeShape.DIAMOND, m.nodes[1].shape)
        assertEquals("node:A", m.nodes[0].elementId)
        // A bare mention keeps the label and the range of the last definition.
        assertEquals(24, m.nodes[0].range.start)
        assertEquals(30, m.nodes[0].range.end)
    }

    @Test
    fun edgeIdsCountEarlierEdgesBetweenTheSameEnds() {
        val m = model(strict("graph TD\nA-->B\nA-->B\nB-->A\nA---B"))
        assertEquals(listOf("edge:A->B#0", "edge:A->B#1", "edge:B->A#0", "edge:A->B#2"), m.edges.map { it.elementId })
    }

    @Test
    fun edgeKindsAndLabels() {
        val m = model(strict("graph LR\nA -->|yes| B\nA -- no --- C\nB -. maybe .-> D\nC == sure ==> D\nD --->|\" \"| E"))
        val e = m.edges
        assertEquals(listOf("yes", "no", "maybe", "sure", null), e.map { it.label })
        assertEquals(listOf(EdgeStroke.SOLID, EdgeStroke.SOLID, EdgeStroke.DOTTED, EdgeStroke.THICK, EdgeStroke.SOLID), e.map { it.stroke })
        assertEquals(listOf(EdgeHead.ARROW, EdgeHead.NONE, EdgeHead.ARROW, EdgeHead.ARROW, EdgeHead.ARROW), e.map { it.head })
        assertEquals(listOf(1, 1, 1, 1, 2), e.map { it.length })
    }

    @Test
    fun aDotInADottedLabelOrAnEqualsSignInAThickLabelIsWhatMermaidRejects() {
        // Mermaid 12.2.0 rejects the first three sources and accepts the rest (checked with mermaid.parse).
        for (source in listOf("graph LR\nA -. v1.2 .-> B", "graph LR\nA == x = y ==> B", "graph LR\nA -. a.b.c .- B")) {
            assertEquals(listOf("MF1004"), codes(strict(source)), source)
            val r = lenient(source)
            assertEquals(listOf("MF2005"), codes(r), source)
            assertEquals(Severity.WARNING, r.diagnostics[0].severity)
            assertEquals(1, model(r).edges.size)
        }
        assertEquals(listOf("a.b.c"), model(lenient("graph LR\nA -. a.b.c .- B")).edges.map { it.label })
        // One warning per label, at its first '.'.
        assertEquals(15, lenient("graph LR\nA -. a.b.c .- B").diagnostics.single().range.start)
        // Quoted labels, other strokes, pipe labels and the closing link itself are fine in both modes.
        for (source in listOf(
            "graph LR\nA -. \"v1.2\" .-> B", "graph LR\nA == \"x = y\" ==> B", "graph LR\nA -- v1.2 = x --> B",
            "graph LR\nA -.->|v1.2| B", "graph LR\nA ==>|x = y| B", "graph LR\nA -. a ..-> B", "graph LR\nA == a ===> B",
        )) {
            assertEquals(emptyList(), codes(strict(source)), source)
            assertEquals(emptyList(), codes(lenient(source)), source)
        }
    }

    @Test
    fun linkLengthIsCappedAtTen() {
        assertEquals(10, model(strict("graph LR\nA ---------------> B")).edges[0].length)
    }

    @Test
    fun labelsAreTrimmedAndBreaksBecomeNewlines() {
        val m = model(strict("graph TD\nA[  a<br>b<BR/>c<br />d  ] --> B[\" quoted \"]"))
        assertEquals("a\nb\nc\nd", m.nodes[0].label)
        assertEquals("quoted", m.nodes[1].label)
    }

    @Test
    fun rangesAreUtf16AndCountCrLfAsOneLineBreak() {
        val r = strict("graph TD\r\nA --> B\r\n")
        val b = model(r).nodes[1]
        assertEquals(16, b.range.start)
        assertEquals(17, b.range.end)
        assertEquals(2, b.range.startLine)
        assertEquals(7, b.range.startColumn)
        val header = r.statements[0]
        assertEquals(0, header.range.start)
        assertEquals(10, header.range.end) // through the "\r\n"
        assertEquals(2, header.range.endLine)
        assertEquals(1, header.range.endColumn)
        // A surrogate pair counts as two units.
        val e = strict("graph TD\nA[👋] --> B")
        assertEquals(19, model(e).nodes[1].range.start)
    }

    @Test
    fun commentsAreRemovedBeforeLexing() {
        val m = model(strict("%% before\ngraph TD\n  %% inside\nA -->\n%% between\nB"))
        assertEquals(1, m.edges.size)
        // A comment must start its line.
        assertEquals(listOf("MF1003"), codes(strict("graph TD\nA --> B %% note")))
        // `%%` alone is not a comment, and Mermaid reads it as a node id.
        assertEquals("%%", model(strict("graph TD\n%%\nA")).nodes[0].id)
    }

    @Test
    fun keywordsCannotBeNodeIds() {
        assertEquals(listOf("MF1003"), codes(strict("graph TD\nA --> end")))
        assertEquals(listOf("MF1003"), codes(strict("graph TD\nA --> style")))
        assertEquals(listOf("MF1003"), codes(strict("graph TD\nx-->y")))
        assertEquals("default", model(strict("graph TD\nA --> default")).nodes[1].id)
    }

    @Test
    fun unsupportedSyntaxIsAnErrorInStrictAndAWarningInLenient() {
        val source = "graph TD\nA --> B\nC@{a: [1]}\nD x-- t --> E"
        val s = strict(source)
        assertEquals(listOf("MF2004"), codes(s))
        assertNull(s.model)
        val l = lenient(source)
        assertEquals(listOf("MF2004", "MF2003"), codes(l))
        assertTrue(l.diagnostics.all { it.severity == Severity.WARNING })
        assertEquals(listOf("A", "B"), model(l).nodes.map { it.id })
    }

    @Test
    fun frontmatterAndDirectives() {
        // `theme` is ignored with an info diagnostic: merfolk draws one look.
        val source = "---\ntitle: x\n---\n%%{init: {\"theme\": \"dark\"}}%%\ngraph TD\nA"
        assertEquals(listOf("MF2008"), codes(lenient(source)))
        assertEquals(listOf(Severity.INFO), lenient(source).diagnostics.map { it.severity })
        assertEquals(1, model(lenient(source)).nodes.size)
        assertEquals("x", model(strict(source)).title)
        assertEquals(listOf("MF2008"), codes(strict(source)))
        // YAML that js-yaml rejects, Mermaid rejects.
        assertEquals(listOf("MF1008"), codes(strict("---\ntitle: x: y\n---\ngraph TD\nA")))
        assertNull(strict("---\ntitle: x: y\n---\ngraph TD\nA").model)
    }

    @Test
    fun statementSpans() {
        val r = lenient("graph TD\nA --> B;C\nD[]\nE")
        val spans = r.statements
        assertEquals(listOf(StatementKind.HEADER, StatementKind.GRAPH, StatementKind.GRAPH, StatementKind.SKIPPED, StatementKind.GRAPH), spans.map { it.kind })
        assertEquals(listOf(true, true, true, true, false), spans.map { it.complete })
        assertEquals(listOf(9, 17), listOf(spans[1].range.start, spans[1].range.end))
        assertEquals(listOf(17, 19), listOf(spans[2].range.start, spans[2].range.end))
        // The header alone, without a newline yet, is not complete.
        assertFalse(lenient("graph TD").statements[0].complete)
    }

    @Test
    fun anUnclosedLabelIsCutAtItsLineEndInLenientMode() {
        val r = lenient("graph TD\nA[foo\nB --> C\n")
        assertEquals(listOf("MF1005"), codes(r))
        assertEquals(listOf("B", "C"), model(r).nodes.map { it.id })
        assertEquals(StatementKind.SKIPPED, r.statements[1].kind)
        assertFalse(r.statements[1].complete)
        // Strict mode reports the same thing and rejects.
        assertEquals(listOf("MF1005"), codes(strict("graph TD\nA[foo\nB --> C\n")))
    }

    @Test
    fun aMultiLineLabelIsOneStatement() {
        val r = strict("graph TD\nA[one\ntwo] --> B")
        assertEquals("one\ntwo", model(r).nodes[0].label)
        assertEquals(2, r.statements.size)
    }

    @Test
    fun limits() {
        val nodes = lenient("graph TD\nA --> B\nC --> D", Limits(maxNodes = 3))
        assertEquals(listOf("MF3002"), codes(nodes))
        assertEquals(Severity.ERROR, nodes.diagnostics[0].severity)
        assertEquals(listOf("A", "B"), model(nodes).nodes.map { it.id }) // the whole statement is dropped
        assertNull(strict("graph TD\nA --> B\nC --> D", Limits(maxNodes = 3)).model)

        val edges = lenient("graph TD\nA --> B --> C --> D", Limits(maxEdges = 2))
        assertEquals(listOf("MF3003"), codes(edges))
        assertEquals(0, model(edges).edges.size)
        assertEquals(21, edges.diagnostics[0].range.start) // the third edge, C --> D

        val long = strict("graph TD\nA --> B", Limits(maxSourceLength = 10))
        assertEquals(listOf("MF3001"), codes(long))
        assertEquals(10, long.diagnostics[0].range.start)
        assertEquals(2, long.diagnostics[0].range.startLine)
    }

    @Test
    fun defaultEdgeLimitMatchesMermaid() {
        val ok = StringBuilder("graph TD\n")
        for (i in 0 until 500) ok.append("A").append(i).append("-->A").append(i + 1).append('\n')
        assertFalse(strict(ok.toString()).hasErrors)
        ok.append("X-->Y\n")
        assertEquals(listOf("MF3003"), codes(strict(ok.toString())))
    }

    @Test
    fun extremeLimitsGiveErrorsNotCrashes() {
        // Zero limits come back as the limit's own error diagnostic; the largest Int changes nothing.
        val source = "graph TD\nA --> B"
        assertEquals(listOf("MF3001"), codes(strict(source, Limits(maxSourceLength = 0))))
        assertEquals(listOf("MF3002"), codes(strict(source, Limits(maxNodes = 0))))
        assertEquals(listOf("MF3003"), codes(strict(source, Limits(maxEdges = 0))))
        for (limits in listOf(Limits(maxSourceLength = 0), Limits(maxNodes = 0), Limits(maxEdges = 0))) {
            assertTrue(lenient(source, limits).hasErrors, "$limits")
        }
        assertFalse(strict(source, Limits(Int.MAX_VALUE, Int.MAX_VALUE, Int.MAX_VALUE)).hasErrors)
    }

    @Test
    fun negativeLimitsAreRejected() {
        // Construction validates: a negative limit never reaches the parser (it gave MF9001 before).
        for (limit in listOf(Int.MIN_VALUE, -1)) {
            val sourceLength = assertFailsWith<IllegalArgumentException> { Limits(maxSourceLength = limit) }
            assertEquals("maxSourceLength must not be negative, was $limit", sourceLength.message)
            val nodes = assertFailsWith<IllegalArgumentException> { Limits(maxNodes = limit) }
            assertEquals("maxNodes must not be negative, was $limit", nodes.message)
            val edges = assertFailsWith<IllegalArgumentException> { Limits(maxEdges = limit) }
            assertEquals("maxEdges must not be negative, was $limit", edges.message)
            val depth = assertFailsWith<IllegalArgumentException> { Limits(maxSubgraphDepth = limit) }
            assertEquals("maxSubgraphDepth must not be negative, was $limit", depth.message)
            val subgraphs = assertFailsWith<IllegalArgumentException> { Limits(maxSubgraphs = limit) }
            assertEquals("maxSubgraphs must not be negative, was $limit", subgraphs.message)
            val messages = assertFailsWith<IllegalArgumentException> { Limits(maxMessages = limit) }
            assertEquals("maxMessages must not be negative, was $limit", messages.message)
            val members = assertFailsWith<IllegalArgumentException> { Limits(maxMembers = limit) }
            assertEquals("maxMembers must not be negative, was $limit", members.message)
        }
        val zero = Limits(maxSourceLength = 0, maxNodes = 0, maxEdges = 0, maxSubgraphDepth = 0, maxSubgraphs = 0, maxMessages = 0, maxMembers = 0)
        assertEquals(
            "Limits(maxSourceLength=0, maxNodes=0, maxEdges=0, maxSubgraphDepth=0, maxSubgraphs=0, maxMessages=0, maxMembers=0)",
            zero.toString(),
        )
    }

    @Test
    fun strictModelEqualsLenientModelWhenThereAreNoErrors() {
        val source = "graph LR\nA[a] -->|x| B((b)) -.- C([c])\nC ==> D{d}"
        assertEquals(strict(source).model, lenient(source).model)
    }

    @Test
    fun messagesNeverCutASurrogatePair() {
        // Quoted text in a message is cut at 24 UTF-16 units; a pair across the cut is left out whole.
        val a23 = "a".repeat(23)
        assertEquals("Unknown direction '$a23…'; use TB, TD, BT, LR or RL", strict("graph $a23👋").diagnostics[0].message)
        // No detector matches, so it is an unknown diagram type.
        assertEquals(
            "Unknown diagram type; a diagram starts with its type, such as 'flowchart' or 'sequenceDiagram'; found '$a23'",
            strict("$a23👋").diagnostics[0].message,
        )
    }

    @Test
    fun idsAreComparedByCodeUnits() {
        // Canonically equivalent but different ids are different nodes, as in Mermaid. Swift's String ==
        // would merge them, so the Swift parser keys nodes by UTF-16 code units.
        val m = model(strict("graph TD\n\uF900 --> \u8C48\n\uAC00 --> \u1100\u1161"))
        assertEquals(listOf("\uF900", "\u8C48", "\uAC00", "\u1100\u1161"), m.nodes.map { it.id })
        assertEquals(listOf("edge:\uF900->\u8C48#0", "edge:\uAC00->\u1100\u1161#0"), m.edges.map { it.elementId })
    }

    @Test
    fun nodeListsMakeEveryEdgeInMermaidsOrder() {
        val m = model(strict("graph TD\nA & B --> C & D --> E"))
        assertEquals(listOf("A->C", "A->D", "B->C", "B->D", "C->E", "D->E"), m.edges.map { it.from + "->" + it.to })
        assertEquals(listOf("edge:A->C#0", "edge:A->D#0", "edge:B->C#0", "edge:B->D#0", "edge:C->E#0", "edge:D->E#0"), m.edges.map { it.elementId })
        assertEquals(listOf("MF1003"), codes(strict("graph TD\nA &B")))
        assertEquals(listOf("MF1003"), codes(strict("graph TD\nA[a]& B")))
        assertEquals(listOf("A&B"), model(strict("graph TD\nA&B")).nodes.map { it.id })
    }

    @Test
    fun edgeIdsGoToOneEdge() {
        val m = model(strict("graph TD\nA & B e1@--> C & D\nA e1@--> C\nX e2@-- t --> Y\nY e3@ ==>|p| Z"))
        assertEquals(listOf(null, null, "e1", null, null, "e2", "e3"), m.edges.map { it.userId })
        assertEquals(listOf("L_A_C_0", "L_A_D_0", "e1", "L_B_D_0", "L_A_C_2", "e2", "e3"), m.edges.map { it.mermaidId })
        assertEquals(listOf("MF1003"), codes(strict("graph TD\nA e1@ B")))
    }

    @Test
    fun marksAtBothEnds() {
        val m = model(strict("graph LR\nA <--> B\nA x-.-x C\nA o==o D\nA --x E\nA ~~~ F\nA o-- t --o G"))
        assertEquals(
            listOf(EdgeHead.ARROW, EdgeHead.CROSS, EdgeHead.CIRCLE, EdgeHead.NONE, EdgeHead.NONE, EdgeHead.CIRCLE),
            m.edges.map { it.startHead },
        )
        assertEquals(
            listOf(EdgeHead.ARROW, EdgeHead.CROSS, EdgeHead.CIRCLE, EdgeHead.CROSS, EdgeHead.NONE, EdgeHead.CIRCLE),
            m.edges.map { it.head },
        )
        assertEquals(EdgeStroke.INVISIBLE, m.edges[4].stroke)
        assertEquals(listOf("MF2003"), codes(strict("graph LR\nA x-- t --> B")))
    }

    @Test
    fun edgeDataGoesToTheEdge() {
        val m = model(strict("graph LR\nA e1@--> B\nB --> C\ne1@{ animate: true, animation: slow }\nL_B_C_0@{ curve: linear }"))
        assertEquals(listOf("A", "B", "C"), m.nodes.map { it.id })
        assertTrue(m.edges[0].animate)
        assertEquals("slow", m.edges[0].animation)
        assertEquals("linear", m.edges[1].interpolate)
        // Not an edge's id: a node's shape data.
        assertEquals(NodeShape.CIRCLE, model(strict("graph LR\nA --> B\nB@{ shape: circle }")).nodes[1].shape)
        // The YAML is read as shape data's: a key given twice is rejected as there.
        assertEquals(listOf("MF1007"), codes(strict("graph LR\nA e1@--> B\ne1@{ a: 1, a: 2 }")))
        // Edge data on a vertex that is not the statement's first: the edge's id makes no node.
        assertEquals(listOf("MF2003"), codes(strict("graph LR\nA e1@--> B\nC --> e1@{ animate: true }")))
        assertEquals(listOf("MF1005"), codes(strict("graph LR\nA e1@--> B\ne1@{ a: 1")))
        // Mermaid makes no node for an id an edge has, so an edge to it is not supported.
        assertEquals(listOf("A", "B"), model(strict("graph LR\nA --> B\nL_A_B_0")).nodes.map { it.id })
        assertEquals(listOf("MF2003"), codes(strict("graph LR\nA --> B\nL_A_B_0 --> C")))
    }

    @Test
    fun deepNestingAndLongLinesDoNotOverflowTheStack() {
        val deep = "graph TD\nA" + "[".repeat(40_000)
        assertNotNull(lenient(deep).model)
        val chain = StringBuilder("graph TD\nN0")
        for (i in 1 until 450) chain.append("-->N").append(i)
        assertEquals(449, model(strict(chain.toString())).edges.size)
    }

    /**
     * Sources that once took seconds to parse, each with the units its lenient and its strict parse
     * charge, the same in Kotlin and Swift: work that grows too fast either charges more units (here) or
     * takes more time per unit, which the performance gate's coverage check fails (these are its hostile
     * inputs `flowchart parse 0` to `19`, tools/perf/budget/inputs.py).
     */
    @Test
    fun worstCaseInputsChargeTheirUnits() {
        val inputs = listOf(
            "graph TD\n" + "\n ".repeat(24_000),
            "graph TD\n" + "a@".repeat(24_000),
            "graph TD\n" + "direction ".repeat(4_900),
            "graph TD\nA -- " + "x".repeat(49_000),
            "graph TD\n" + "-".repeat(49_000),
            "graph TD\n" + "A-".repeat(24_000),
            "graph TD\n" + "#a".repeat(24_000),
            // Lenient recovery must not re-lex a long label or edge label once per line.
            "graph TD\n" + "A -- x\n".repeat(7_000),
            "graph TD\n" + "A[x\n".repeat(12_000),
            "graph TD\n" + "A[\"x\n".repeat(9_000),
            "graph TD\n" + "A -. x\n".repeat(7_000),
            "graph TD\nA[" + "x\n".repeat(24_000),
            // ... nor an unclosed edge label that stops at a quote far ahead (found by fuzzing).
            "graph TD\n" + "A-.\n".repeat(12_000) + "\"",
            // ... nor clean an edge label that runs over many lines to a link far ahead, once per line.
            "graph TD\n" + "A-.x\n".repeat(9_900) + ".->",
            // ... nor parse a chain over many lines that fails at its end again from every line.
            "graph TD\n" + "G -->\n".repeat(8_300),
            "graph TD\n" + "G --\nG -->\n".repeat(4_100),
            // Node lists: a long one, a cross product far past the edge limit (counted, not made),
            // and lists over many lines that fail at their end.
            "graph TD\n" + "A & ".repeat(12_000) + "B",
            "graph TD\n" + "A & ".repeat(6_000) + "X --> " + "B & ".repeat(6_000) + "C",
            "graph TD\n" + "A & B -->\n".repeat(4_900),
            "graph TD\nA e1@--> B\n" + "e1@{ animate: true }\n".repeat(2_000),
        )
        val units = inputs.map { input ->
            listOf(ParseMode.LENIENT, ParseMode.STRICT).map { mode -> Control().also { Merfolk().parse(input, mode, it) }.workUsed }
        }
        assertEquals(WORST_CASE_UNITS, units, "lenient and strict parse units: " + units.joinToString { "listOf(${it[0]}L, ${it[1]}L)" })
    }

    /** [worstCaseInputsChargeTheirUnits]'s units: each input's lenient parse's and strict parse's. */
    private val WORST_CASE_UNITS: List<List<Long>> = listOf(
        listOf(102_005L, 102_005L),
        listOf(6008L, 6005L),
        listOf(15_932L, 6130L),
        listOf(6135L, 6132L),
        listOf(6131L, 0L),
        listOf(6008L, 6008L),
        listOf(6009L, 6009L),
        listOf(41_132L, 8L),
        listOf(66_007L, 5L),
        listOf(50_632L, 5L),
        listOf(41_132L, 8L),
        listOf(78_007L, 5L),
        listOf(66_007L, 7L),
        listOf(65_595L, 7L),
        listOf(56_030L, 16_605L),
        listOf(63_040L, 16_403L),
        listOf(54_008L, 54_008L),
        listOf(54_010L, 54_010L),
        listOf(64_928L, 29_406L),
        listOf(17_263L, 17_263L),
    )

    @Test
    fun randomInputNeverThrowsOrHangs() {
        val pieces = listOf(
            "graph", "flowchart", " TD", " LR", "\n", "\r\n", "\r", ";", " ", "\t", "A", "B1", "x", "o", "v", "-", "--", "-->", "---",
            "-.", ".->", "==", "==>", "~~~", "|", "[", "]", "(", ")", "{", "}", "((", "))", "([", "])", "\"", "`", "@", "@{", "&",
            ":::", "#", "#a;", "%%", "%%{", "}%%", "---", "end", "subgraph", "style", "click", "call ", "accTitle: ", "accDescr {",
            "direction TB", "<br>", "中", "👋", "\uD83D", " ", "<", ">", "^", "\\", "/", "=",
        )
        val random = Random(1234)
        val merfolk = Merfolk()
        var totalLength = 0L
        for (i in 0 until 20_000) {
            val sb = StringBuilder()
            if (random.nextInt(4) != 0) sb.append("graph TD\n")
            val count = random.nextInt(1, 30)
            for (k in 0 until count) sb.append(pieces[random.nextInt(pieces.size)])
            val source = sb.toString()
            totalLength += source.length
            for (mode in listOf(ParseMode.STRICT, ParseMode.LENIENT)) {
                val r = merfolk.parse(source, mode)
                assertFalse(r.diagnostics.any { it.code == DiagnosticCode.INTERNAL_ERROR }, "internal error on ${source.replace("\n", "\\n")}: ${r.diagnostics}")
                for (d in r.diagnostics) {
                    assertTrue(d.range.start in 0..source.length && d.range.end in d.range.start..source.length, "bad range ${d.range} on $source")
                }
                for (s in r.statements) {
                    assertTrue(s.range.start in 0..source.length && s.range.end in s.range.start..source.length, "bad span ${s.range} on $source")
                }
                if (mode == ParseMode.STRICT) assertEquals(r.hasErrors, r.model == null, "strict model and errors disagree on $source")
            }
        }
        // Pins the generator: FlowParserTests.swift checks the same total.
        assertEquals(RANDOM_INPUT_TOTAL_LENGTH, totalLength)
    }

    private companion object {
        /** The total UTF-16 length of the 20,000 random inputs, the same in FlowParserTests.swift. */
        const val RANDOM_INPUT_TOTAL_LENGTH = 895_148L
    }
}
