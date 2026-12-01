package com.makeramen.merfolk.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Subgraphs in the parser: Mermaid 12.2.0's FlowDB.addSubGraph rules. The conformance fixtures in
// flowchart-subgraph/ pin the same rules against Mermaid's own database; these cover the corners.
// Same cases, in the same order, as swift/Tests/MerfolkCoreTests/Families/Flowchart/SubgraphParserTests.swift.
class SubgraphParserTest {
    private fun lenient(source: String, limits: Limits = Limits()) = Merfolk(limits).parse(source, ParseMode.LENIENT)

    private fun strict(source: String, limits: Limits = Limits()) = Merfolk(limits).parse(source, ParseMode.STRICT)

    private fun model(result: ParseResult): FlowchartModel {
        val m = result.model
        assertTrue(m is FlowchartModel, "expected a flowchart model, got $m (${result.diagnostics})")
        return m
    }

    private fun codes(result: ParseResult): List<String> = result.diagnostics.map { it.code.code }

    private fun cluster(m: FlowchartModel, id: String): FlowCluster =
        m.clusters.firstOrNull { it.id == id } ?: throw AssertionError("no cluster $id in ${m.clusters}")

    private fun parentOf(m: FlowchartModel, nodeId: String): String? = m.nodes.first { it.id == nodeId }.parent

    @Test
    fun idsAndTitles() {
        val m = model(strict("graph TD\nsubgraph A\nend\nsubgraph B [Title b]\nend\nsubgraph C[\"Quoted\"]\nend\nsubgraph two words\nend\nsubgraph \"q\"\nend\nsubgraph D \nend"))
        assertEquals(listOf("A", "B", "C", "subGraph3", "q", "subGraph5"), m.clusters.map { it.id })
        assertEquals(listOf("A", "Title b", "Quoted", "two words", "q", "D"), m.clusters.map { it.title })
        assertEquals(listOf("cluster:A", "cluster:B"), m.clusters.take(2).map { it.elementId })
        // The id before brackets keeps its inner white space.
        assertEquals("A B", model(strict("graph TD\nsubgraph A B[T]\nend")).clusters[0].id)
        // <br> in a title is a line break.
        assertEquals("a\nb", model(strict("graph TD\nsubgraph A[a<br/>b]\nend")).clusters[0].title)
        // Made-up ids count closed blocks, inner first.
        val nested = model(strict("graph TD\nsubgraph \"o o\"\nsubgraph \"i i\"\nend\nend"))
        assertEquals(listOf("subGraph0", "subGraph1"), nested.clusters.map { it.id })
        assertEquals("subGraph1", nested.clusters[0].parent)
    }

    @Test
    fun theInnermostSubgraphThatListsANodeOwnsIt() {
        val m = model(strict("graph TD\na\nsubgraph P\na\nb\nsubgraph C\nb\nend\nend\nsubgraph Q\na\nq\nend"))
        assertEquals("P", parentOf(m, "a"))
        assertEquals("C", parentOf(m, "b"))
        assertEquals("Q", parentOf(m, "q"))
        assertEquals(listOf("node:a", "cluster:C"), cluster(m, "P").children)
        assertEquals(listOf("node:q"), cluster(m, "Q").children)
        assertEquals(listOf("C", "P", "Q"), m.clusters.map { it.id })
    }

    @Test
    fun childrenAreInOrderOfFirstMention() {
        val m = model(strict("graph TD\nsubgraph S\na --> b\nb --> c\nsubgraph T\nt\nend\nd --> a\nend"))
        assertEquals(listOf("node:a", "node:b", "node:c", "cluster:T", "node:d"), cluster(m, "S").children)
    }

    @Test
    fun aNodeWithASubgraphsIdIsTheCluster() {
        val m = model(strict("graph TD\nS[Hello] --> x\nsubgraph S\na\nend\ny --> S"))
        assertEquals(listOf("x", "a", "y"), m.nodes.map { it.id })
        assertEquals(listOf("S" to "x", "y" to "S"), m.edges.map { it.from to it.to })
        assertEquals("S", cluster(m, "S").title)
        // A subgraph that lists its own id lists nothing.
        assertEquals(emptyList(), model(strict("graph TD\nsubgraph S\nS\nend")).clusters[0].children)
    }

    @Test
    fun aSubgraphListedByIdMovesInside() {
        val later = model(strict("graph TD\nsubgraph P\nS\nend\nsubgraph S\nx\nend"))
        assertEquals("P", cluster(later, "S").parent)
        assertEquals(listOf("cluster:S"), cluster(later, "P").children)
        val earlier = model(strict("graph TD\nsubgraph A\nx\nend\nsubgraph B\nA\nend"))
        assertEquals("B", cluster(earlier, "A").parent)
        // Listed in a second block of an existing cluster: the same.
        val merged = model(strict("graph TD\nsubgraph A\nx\nend\nsubgraph P\nsubgraph A\ny\nend\nend"))
        assertEquals("P", cluster(merged, "A").parent)
        assertEquals(listOf("node:x", "node:y"), cluster(merged, "A").children)
    }

    @Test
    fun aSecondBlockWithTheSameIdAddsToTheFirst() {
        val m = model(strict("graph TD\nsubgraph A [First]\ndirection LR\na\nend\nsubgraph A [Second]\ndirection BT\nb\nend"))
        assertEquals(1, m.clusters.size)
        assertEquals("First", m.clusters[0].title)
        assertEquals(FlowDirection.LR, m.clusters[0].direction)
        assertEquals(listOf("node:a", "node:b"), m.clusters[0].children)
    }

    @Test
    fun directionStatements() {
        val m = model(strict("graph TD\ndirection LR\nsubgraph A\ndirection RL\na\ndirection BT\nend\nsubgraph B\ndirection TD\nend\nsubgraph C\nend"))
        assertEquals(FlowDirection.TB, m.direction)
        assertEquals(listOf(FlowDirection.BT, FlowDirection.TB, null), m.clusters.map { it.direction })
        // Mermaid's lexer reads a line with `direction XX` anywhere in it as a direction statement.
        val swallowed = model(strict("graph TD\nsubgraph A\na --> b direction LR\nend"))
        assertEquals(emptyList(), swallowed.nodes)
        assertEquals(FlowDirection.LR, swallowed.clusters[0].direction)
    }

    @Test
    fun subgraphsThatListEachOtherWarnAndKeepTheFirstLink() {
        for (mode in listOf(ParseMode.STRICT, ParseMode.LENIENT)) {
            val r = Merfolk().parse("graph TD\nsubgraph A\nB\nend\nsubgraph B\nA\nend", mode)
            assertEquals(listOf("MF2006"), codes(r))
            assertEquals(Severity.WARNING, r.diagnostics[0].severity)
            val m = model(r)
            assertEquals("B", cluster(m, "A").parent)
            assertNull(cluster(m, "B").parent)
            assertEquals(emptyList(), cluster(m, "A").children)
            assertEquals(listOf("cluster:A"), cluster(m, "B").children)
        }
        val self = model(lenient("graph TD\nsubgraph P\nsubgraph C\nP\nend\nend"))
        assertEquals("P", cluster(self, "C").parent)
        assertNull(cluster(self, "P").parent)
    }

    @Test
    fun anUnclosedSubgraphIsRejectedAndDrawsNoCluster() {
        val source = "graph TD\nsubgraph A\na --> b\nsubgraph B\nc\n"
        val s = strict(source)
        assertEquals(listOf("MF1005"), codes(s))
        assertNull(s.model)
        val l = lenient(source)
        assertEquals(listOf("MF1005", "MF1005"), codes(l))
        assertEquals("Subgraph 'A' is not closed with 'end' before the end of the input", l.diagnostics[0].message)
        val m = model(l)
        assertEquals(listOf("a", "b", "c"), m.nodes.map { it.id })
        assertEquals(emptyList(), m.clusters)
        assertTrue(m.nodes.all { it.parent == null })
        // An unclosed string in the title is an unclosed string.
        assertEquals(listOf("MF1005"), codes(strict("graph TD\nsubgraph \"abc")))
    }

    @Test
    fun aStrayEndIsSkipped() {
        val r = lenient("graph TD\na\nend\nb")
        assertEquals(listOf("MF1003"), codes(r))
        assertEquals("'end' has no subgraph to close", r.diagnostics[0].message)
        assertEquals(listOf("a", "b"), model(r).nodes.map { it.id })
        assertEquals(StatementKind.SKIPPED, r.statements[2].kind)
        assertTrue(r.statements[2].complete)
        assertEquals(listOf("MF1003"), codes(strict("graph TD\na\nend\nb")))
    }

    @Test
    fun aBadSubgraphLineStillPairsWithItsEnd() {
        val r = lenient("graph TD\nsubgraph outer\nsubgraph\na\nend\nsubgraph x[]\nb\nend\nc\nend")
        assertEquals(listOf("MF1003", "MF1003"), codes(r))
        val m = model(r)
        assertEquals(listOf("outer"), m.clusters.map { it.id })
        assertEquals(listOf("node:a", "node:b", "node:c"), m.clusters[0].children)
        // Mermaid's addSubGraph throws on a bare `subgraph`, so strict mode rejects it.
        assertNull(strict("graph TD\nsubgraph\na\nend").model)
        // Forms Mermaid's grammar rejects.
        for (bad in listOf("subgraph a,b", "subgraph default", "subgraph A-->B", "subgraph A [T] x", "subgraph A[]", "subgraph \"\"", "subgraph[x]", "subgraph x|y")) {
            assertTrue(strict("graph TD\n$bad\nend").hasErrors, bad)
        }
        // A Markdown title: its text is the id too, as in Mermaid.
        val md = model(strict("graph TD\nsubgraph \"`**md**`\"\nend"))
        assertEquals("**md**", md.clusters[0].id)
        assertEquals("md", md.clusters[0].title)
        assertEquals("**md**", md.clusters[0].titleMarkdown)
    }

    @Test
    fun endNeedsNoSeparator() {
        val m = model(strict("graph TD\nsubgraph A;x;end;subgraph B;y;end\nsubgraph C\nendpoint\nend A --> B"))
        assertEquals(listOf("A", "B", "C"), m.clusters.map { it.id })
        assertEquals(listOf("A" to "B"), m.edges.map { it.from to it.to })
        assertEquals("C", parentOf(m, "endpoint"))
    }

    @Test
    fun statementSpans() {
        val r = lenient("graph TD\nsubgraph A\n  direction LR\n  a\nend\nb")
        assertEquals(
            listOf(StatementKind.HEADER, StatementKind.SUBGRAPH, StatementKind.DIRECTION, StatementKind.GRAPH, StatementKind.END, StatementKind.GRAPH),
            r.statements.map { it.kind },
        )
        assertEquals(listOf(true, true, true, true, true, false), r.statements.map { it.complete })
        // `subgraph A\n` is 9..20; `direction LR\n` starts after its indentation.
        assertEquals(listOf(9, 20), listOf(r.statements[1].range.start, r.statements[1].range.end))
        assertEquals(listOf(22, 35), listOf(r.statements[2].range.start, r.statements[2].range.end))
        assertEquals(listOf(39, 43), listOf(r.statements[4].range.start, r.statements[4].range.end))
        // `end` is complete once anything follows it: it could still become a node id such as `endx`.
        assertFalse(lenient("graph TD\nsubgraph A\nend").statements.last().complete)
        assertTrue(lenient("graph TD\nsubgraph A\nend ").statements.last().complete)
        assertFalse(lenient("graph TD\nsubgraph A\ndirection LR").statements.last().complete)
        assertFalse(lenient("graph TD\nsubgraph A").statements.last().complete)
        // The cluster's range runs from `subgraph` to the end of `end`.
        val c = model(lenient("graph TD\n  subgraph A\n  a\n  end\n")).clusters[0]
        assertEquals(listOf(11, 31), listOf(c.range.start, c.range.end))
    }

    @Test
    fun limits() {
        val deep = "graph TD\nsubgraph a\nsubgraph b\nsubgraph c\nx\nend\nend\nend"
        assertEquals(listOf("MF3007"), codes(strict(deep, Limits(maxSubgraphDepth = 2))))
        assertNull(strict(deep, Limits(maxSubgraphDepth = 2)).model)
        val l = lenient(deep, Limits(maxSubgraphDepth = 2))
        assertEquals(listOf("MF3007"), codes(l))
        assertEquals(Severity.ERROR, l.diagnostics[0].severity)
        assertEquals("Subgraph 'c' would be nested more than 2 deep", l.diagnostics[0].message)
        assertEquals(emptyList(), model(l).clusters)
        assertFalse(strict(deep, Limits(maxSubgraphDepth = 3)).hasErrors)
        // Nesting by id counts too.
        val byId = "graph TD\nsubgraph a\nx\nend\nsubgraph b\na\nend\nsubgraph c\nb\nend"
        assertEquals(listOf("MF3007"), codes(lenient(byId, Limits(maxSubgraphDepth = 2))))
        assertEquals(listOf("a", "b"), model(lenient(byId, Limits(maxSubgraphDepth = 2))).clusters.map { it.id })
        assertFalse(strict(byId, Limits(maxSubgraphDepth = 3)).hasErrors)
        // A link that would put a deep subtree under a cluster.
        val subtree = "graph TD\nsubgraph p\nq\nend\nsubgraph a\nsubgraph b\nx\nend\nend\nsubgraph q\na\nend"
        assertEquals(listOf("MF3007"), codes(lenient(subtree, Limits(maxSubgraphDepth = 3))))
        assertFalse(strict(subtree, Limits(maxSubgraphDepth = 4)).hasErrors)
        // The count: a block with an existing id adds to it.
        val many = "graph TD\nsubgraph a\nend\nsubgraph a\nend\nsubgraph b\nend\nsubgraph c\nend"
        assertEquals(listOf("MF3008"), codes(strict(many, Limits(maxSubgraphs = 2))))
        assertEquals(listOf("a", "b"), model(lenient(many, Limits(maxSubgraphs = 2))).clusters.map { it.id })
        assertFalse(strict(many, Limits(maxSubgraphs = 3)).hasErrors)
        // Zero: nothing fits; a diagram without subgraphs is fine.
        assertEquals(listOf("MF3007"), codes(strict("graph TD\nsubgraph a\nend", Limits(maxSubgraphDepth = 0))))
        assertEquals(listOf("MF3008"), codes(strict("graph TD\nsubgraph a\nend", Limits(maxSubgraphs = 0))))
        assertFalse(strict("graph TD\na --> b", Limits(maxSubgraphDepth = 0, maxSubgraphs = 0)).hasErrors)
    }

    /**
     * Deep and wide nesting that once took seconds to parse, each with the units its lenient and its
     * strict parse charge, the same in Kotlin and Swift: work that grows too fast either charges more
     * units (here) or takes more time per unit, which the performance gate's coverage check fails (these
     * are its hostile inputs `subgraph nesting 0` to `8`, tools/perf/budget/inputs.py).
     */
    @Test
    fun deepNestingIsBoundedAndChargesItsUnits() {
        val inputs = listOf(
            "graph TD\n" + "subgraph a\n".repeat(4_500),
            "graph TD\n" + "subgraph a\n".repeat(60) + "x\n" + "end\n".repeat(60),
            "graph TD\n" + "subgraph\n".repeat(3_000) + "x\n" + "end\n".repeat(3_000),
            "graph TD\n" + "subgraph a\nend\n".repeat(3_000),
            "graph TD\n" + "subgraph \"a b\"\nend\n".repeat(2_400),
            "graph TD\n" + "end\n".repeat(12_000),
            "graph TD\n" + (0 until 1_800).joinToString("") { "subgraph s$it\ns${it + 1}\nend\n" },
            "graph TD\n" + (0 until 1_500).joinToString("") { "subgraph s$it\n" } + (0 until 1_500).joinToString("") { "s$it\n" } + "end\n".repeat(1_500),
            "graph TD\nsubgraph p\n" + (0 until 900).joinToString("") { "subgraph c$it\nend\n" } + "end\n" +
                (0 until 900).joinToString("") { "subgraph q$it\nc$it\nend\n" },
        )
        val units = ArrayList<List<Long>>()
        for (input in inputs) {
            assertTrue(input.length <= Limits().maxSourceLength, "input starting ${input.take(30)} is too long")
            val lenientControl = Control()
            val r = Merfolk().parse(input, ParseMode.LENIENT, lenientControl)
            val strictControl = Control()
            Merfolk().parse(input, ParseMode.STRICT, strictControl)
            units.add(listOf(lenientControl.workUsed, strictControl.workUsed))
            assertFalse(r.diagnostics.any { it.code == DiagnosticCode.INTERNAL_ERROR }, r.diagnostics.toString())
            val m = r.model as? FlowchartModel
            assertNotNull(m)
            checkClusters(m, Limits(), input)
        }
        assertEquals(NESTING_UNITS, units, "lenient and strict parse units: " + units.joinToString { "listOf(${it[0]}L, ${it[1]}L)" })
    }

    /** [deepNestingIsBoundedAndChargesItsUnits]'s units: each input's lenient parse's and strict parse's. */
    private val NESTING_UNITS: List<List<Long>> = listOf(
        listOf(324L, 324L),
        listOf(427L, 427L),
        listOf(15_007L, 4L),
        listOf(21_004L, 21_004L),
        listOf(7_009L, 7_009L),
        listOf(24_004L, 4L),
        listOf(652L, 652L),
        listOf(324L, 324L),
        listOf(7_309L, 7_309L),
    )

    @Test
    fun strictModelEqualsLenientModelWhenThereAreNoErrors() {
        val source = "graph LR\nx --> A\nsubgraph A [Alpha]\ndirection TB\na1 --> a2\nsubgraph B\nb\nend\nend\nA --> B"
        val s = strict(source)
        assertFalse(s.hasErrors)
        assertEquals(lenient(source).model, s.model)
    }

    @Test
    fun randomSubgraphSourcesKeepTheModelConsistent() {
        val pieces = listOf(
            "subgraph A", "subgraph B", "subgraph C [T]", "subgraph \"t t\"", "subgraph", "subgraph A[x]", "end", "end", "end",
            "direction LR", "A", "B", "C", "a", "b", "a --> b", "A --> b", "b --> C", "x[X]", "\n", "\n", ";", " ", "-->", "[", "\"",
        )
        val random = Random(20261121)
        val tight = Limits(maxSubgraphDepth = 2, maxSubgraphs = 3)
        for (i in 0 until 5_000) {
            val sb = StringBuilder("graph TD\n")
            for (k in 0 until random.nextInt(1, 30)) {
                sb.append(pieces[random.nextInt(pieces.size)])
                if (random.nextInt(3) != 0) sb.append('\n')
            }
            val source = sb.toString()
            for (limits in listOf(Limits(), tight)) {
                for (mode in listOf(ParseMode.STRICT, ParseMode.LENIENT)) {
                    val r = Merfolk(limits).parse(source, mode)
                    assertFalse(r.diagnostics.any { it.code == DiagnosticCode.INTERNAL_ERROR }, "internal error on $source: ${r.diagnostics}")
                    if (mode == ParseMode.STRICT) assertEquals(r.hasErrors, r.model == null, source)
                    val m = r.model as? FlowchartModel ?: continue
                    checkClusters(m, limits, source)
                }
            }
        }
    }

    /** The invariants the layout relies on. */
    private fun checkClusters(m: FlowchartModel, limits: Limits, source: String) {
        val clusters = HashMap<String, FlowCluster>()
        for (c in m.clusters) assertNull(clusters.put(c.id, c), "duplicate cluster ${c.id} in $source")
        assertTrue(m.clusters.size <= limits.maxSubgraphs, source)
        val nodeIds = HashSet<String>()
        for (n in m.nodes) {
            assertTrue(nodeIds.add(n.id), source)
            assertFalse(clusters.containsKey(n.id), "node and cluster ${n.id} in $source")
            val p = n.parent
            if (p != null) assertTrue("node:${n.id}" in clusters.getValue(p).children, source)
        }
        for (e in m.edges) {
            assertTrue(e.from in nodeIds || clusters.containsKey(e.from), source)
            assertTrue(e.to in nodeIds || clusters.containsKey(e.to), source)
        }
        for (c in m.clusters) {
            var depth = 1
            var p = c.parent
            while (p != null) {
                depth++
                assertTrue(depth <= limits.maxSubgraphDepth, "cluster ${c.id} deeper than the limit in $source")
                p = clusters.getValue(p).parent
            }
            val p0 = c.parent
            if (p0 != null) assertTrue(c.elementId in clusters.getValue(p0).children, source)
            for (child in c.children) {
                if (child.startsWith("node:")) {
                    assertEquals(c.id, m.nodes.first { it.elementId == child }.parent, source)
                } else {
                    assertEquals(c.id, clusters.getValue(child.removePrefix("cluster:")).parent, source)
                }
            }
        }
    }
}
