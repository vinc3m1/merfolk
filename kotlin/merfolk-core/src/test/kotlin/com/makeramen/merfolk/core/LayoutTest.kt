package com.makeramen.merfolk.core

import com.makeramen.merfolk.core.conformance.Json
import com.makeramen.merfolk.core.conformance.SceneJson
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

// Layout invariants for flowcharts laid out with the Pele port (LayoutFlowchart). Not checked any
// more: that an edge passes no other node. Pele routes between ranks as if they were as wide as
// their widest node needs, so a long edge leaving a narrow node can cut the corner of a wide
// neighbour in its rank; Pele itself does the same (checked on a case from these sources). The Swift twin,
// swift/Tests/MerfolkCoreTests/LayoutTests.swift, will have the same cases in the same order.
class LayoutTest {
    private val theme = Theme.NEO_LITE

    private fun model(source: String): FlowchartModel {
        val result = Merfolk().parse(source, ParseMode.LENIENT)
        val m = result.model
        assertTrue(m is FlowchartModel, "no model for $source: ${result.diagnostics}")
        return m
    }

    private fun plan(source: String, measurer: TextMeasurer = TestTextMeasurer()): PlannedLayout {
        val outcome = Planner(theme).run(model(source), measurer)
        return outcome.planned ?: fail("layout failed: ${outcome.error}")
    }

    private val samples: List<String> = buildList {
        for (dir in listOf("TB", "BT", "LR", "RL")) {
            add("flowchart $dir\n  A[Start] --> B(Round) --> C([Stadium])\n  C --> D{Diamond?} -->|yes| E((Circle))\n  D -- no --> A")
        }
        add("flowchart TD\n  A --> B & C")
        add("flowchart TD\n  A --> B\n  A --> C\n  A --> D\n  A --> E\n  A --> F\n  A --> G")
        add("flowchart LR\n  A --> B --> C --> D --> E\n  A ---> E\n  A ----> C")
        add("flowchart TD\n  A --> B --> C --> A\n  C --> D")
        add("flowchart TD\n  A --> A\n  A -->|again| A\n  A --> B")
        add("flowchart LR\n  A -- a long label that wraps over several lines --> B\n  B -.-> C\n  C ==> D\n  D --- A")
        add("flowchart TD\n  A\n  B\n  C[Lonely node with a long label]")
        add("flowchart TD\n  A --> B\n  A --> B\n  B --> A")
        add("flowchart RL\n  X((x)) --> Y{y} --> Z([z])\n  X --> Z")
        // Subgraphs: nested, with their own directions, edges into and out of them and to them.
        add("flowchart TD\n  subgraph one [First group]\n    a1 --> a2\n  end\n  subgraph two\n    b1 --> b2\n  end\n  a2 --> b1\n  c --> one\n  two --> d")
        add("flowchart LR\n  subgraph outer\n    direction TB\n    subgraph inner\n      x --> y\n    end\n    z\n  end\n  start --> x\n  y --> z --> stop")
        add("flowchart TD\n  subgraph s\n    direction LR\n    p --> q --> r\n  end\n  subgraph t\n    u\n  end\n  s --> t\n  q --> q")
        add("flowchart BT\n  subgraph a\n    subgraph b\n      subgraph c\n        n1\n      end\n    end\n  end\n  n1 --> n2\n  n2 --> a")
        add("flowchart TD\n  subgraph empty\n  end\n  subgraph x [Self loop inside]\n    m --> m\n  end\n  m --> empty")
    }

    private fun randomSource(random: Random): String {
        val shapes = listOf("[r]", "(o)", "([s])", "{d}", "((c))")
        val dirs = listOf("TB", "BT", "LR", "RL")
        val n = 1 + random.nextInt(12)
        val sb = StringBuilder("flowchart ").append(dirs[random.nextInt(4)]).append('\n')
        for (i in 0 until n) sb.append("  n").append(i).append(shapes[random.nextInt(shapes.size)]).append('\n')
        val edges = random.nextInt(2 * n + 1)
        for (k in 0 until edges) {
            val a = random.nextInt(n)
            val b = random.nextInt(n)
            val link = listOf("-->", "--->", "-.->", "==>", "---")[random.nextInt(5)]
            sb.append("  n").append(a).append(' ').append(link)
            if (random.nextInt(3) == 0) sb.append("|label ").append(k).append('|')
            sb.append(" n").append(b).append('\n')
        }
        return sb.toString()
    }

    /** A random flowchart with subgraphs: nodes in nested blocks, some with a direction, edges anywhere. */
    private fun randomSubgraphSource(random: Random): String {
        val dirs = listOf("TB", "BT", "LR", "RL")
        val n = 2 + random.nextInt(10)
        val sb = StringBuilder("flowchart ").append(dirs[random.nextInt(4)]).append('\n')
        var open = 0
        var groups = 0
        for (i in 0 until n) {
            if (random.nextInt(3) == 0 && open < 3) {
                sb.append("subgraph g").append(groups++).append('\n')
                if (random.nextInt(3) == 0) sb.append("direction ").append(dirs[random.nextInt(4)]).append('\n')
                open++
            }
            sb.append("n").append(i).append('\n')
            if (open > 0 && random.nextInt(3) == 0) {
                sb.append("end\n")
                open--
            }
        }
        while (open > 0) {
            sb.append("end\n")
            open--
        }
        val edges = random.nextInt(2 * n + 1)
        for (k in 0 until edges) {
            fun end(): String = if (groups > 0 && random.nextInt(5) == 0) "g" + random.nextInt(groups) else "n" + random.nextInt(n)
            sb.append(end()).append(" --> ")
            if (random.nextInt(4) == 0) sb.append("|l").append(k).append("| ")
            sb.append(end()).append('\n')
        }
        return sb.toString()
    }

    private fun allSources(): List<String> {
        val random = Random(20261116)
        val list = ArrayList(samples)
        for (i in 0 until 200) list.add(randomSource(random))
        val sub = Random(20261121)
        for (i in 0 until 200) list.add(randomSubgraphSource(sub))
        return list
    }

    @Test
    fun randomSourcesArePinned() {
        // Pins the generators: the Swift twin checks the same totals.
        val random = Random(20261116)
        var total = 0
        for (i in 0 until 200) total += randomSource(random).length
        assertEquals(RANDOM_SOURCES_TOTAL_LENGTH, total)
        val sub = Random(20261121)
        var subTotal = 0
        for (i in 0 until 200) subTotal += randomSubgraphSource(sub).length
        assertEquals(RANDOM_SUBGRAPH_SOURCES_TOTAL_LENGTH, subTotal)
    }

    private fun nodeBox(n: PositionedNode): Box = Box(n.centerX - n.width / 2.0, n.centerY - n.height / 2.0, n.width, n.height)

    @Test
    fun coordinatesAreFiniteAndInsideTheDiagram() {
        for (source in allSources()) {
            val layout = plan(source).layout
            assertTrue(layout.width.isFinite() && layout.height.isFinite() && layout.width > 0.0 && layout.height > 0.0, source)
            fun inside(x: Double, y: Double) {
                assertTrue(x.isFinite() && y.isFinite(), "non-finite point in $source")
                assertTrue(x >= -1e-9 && y >= -1e-9 && x <= layout.width + 1e-9 && y <= layout.height + 1e-9, "($x, $y) outside in $source")
            }
            fun inside(b: Box) {
                inside(b.x, b.y)
                inside(b.x + b.width, b.y + b.height)
            }
            for (node in layout.nodes) inside(nodeBox(node))
            for (cluster in layout.clusters) {
                inside(cluster.box)
                inside(cluster.titleX, cluster.titleY)
            }
            for (edge in layout.edges) {
                assertTrue(edge.points.size >= 2, source)
                for (p in edge.points) inside(p.x, p.y)
                edge.label?.let { inside(it) }
            }
        }
    }

    @Test
    fun nodesDoNotOverlap() {
        for (source in allSources()) {
            val layout = plan(source).layout
            val boxes = layout.nodes.map { nodeBox(it) }
            for (i in boxes.indices) {
                for (j in i + 1 until boxes.size) assertFalse(overlap(boxes[i], boxes[j]), "nodes $i and $j overlap in $source")
            }
        }
    }

    @Test
    fun childrenAreInsideTheirClustersAndNothingElseIs() {
        for (source in allSources()) {
            val planned = plan(source)
            val model = planned.model
            val layout = planned.layout
            val index = HashMap<String, Int>()
            for (j in model.clusters.indices) index[model.clusters[j].id] = j
            // Every ancestor of a node or cluster holds it; no other cluster overlaps it.
            fun ancestors(parent: String?): Set<Int> {
                val set = HashSet<Int>()
                var p = parent
                while (p != null) {
                    val j = index.getValue(p)
                    set.add(j)
                    p = model.clusters[j].parent
                }
                return set
            }
            fun check(box: Box, parent: String?, self: Int, what: String) {
                val holders = ancestors(parent)
                for (j in model.clusters.indices) {
                    if (j == self) continue
                    val c = layout.clusters[j].box
                    if (j in holders) {
                        assertTrue(contains(c, box), "$what is outside its cluster ${model.clusters[j].id} in $source")
                    } else if (self < 0 || j !in descendants(model, self, index)) {
                        assertFalse(overlap(c, box), "$what overlaps cluster ${model.clusters[j].id} in $source")
                    }
                }
            }
            for (i in model.nodes.indices) check(nodeBox(layout.nodes[i]), model.nodes[i].parent, -1, model.nodes[i].elementId)
            for (j in model.clusters.indices) check(layout.clusters[j].box, model.clusters[j].parent, j, model.clusters[j].elementId)
        }
    }

    private fun descendants(model: FlowchartModel, j: Int, index: Map<String, Int>): Set<Int> {
        val set = HashSet<Int>()
        for (k in model.clusters.indices) {
            var p = model.clusters[k].parent
            while (p != null) {
                val q = index.getValue(p)
                if (q == j) {
                    set.add(k)
                    break
                }
                p = model.clusters[q].parent
            }
        }
        return set
    }

    @Test
    fun clusterTitlesSitInTheRoomAboveTheContents() {
        for (source in allSources()) {
            val planned = plan(source)
            for (j in planned.model.clusters.indices) {
                val title = planned.clusterTitles[j] ?: continue
                val c = planned.layout.clusters[j]
                val top = c.titleY - title.height / 2.0
                val left = c.titleX - title.width / 2.0
                assertTrue(abs(top - (c.box.y + 8.0)) < 1e-9, "title of ${planned.model.clusters[j].id} not 8 below the top in $source")
                assertTrue(left >= c.box.x - 1e-9 && left + title.width <= c.box.x + c.box.width + 1e-9, "title outside its cluster in $source")
            }
        }
    }

    @Test
    fun edgeLabelsDoNotOverlapNodes() {
        // Edges to a cluster are left out: Pele draws an edge between a cluster and its own member
        // centre to centre (the bake-off's known quality item), so its label can land on a node.
        for (source in allSources()) {
            val planned = plan(source)
            val clusters = planned.model.clusters.map { it.id }.toSet()
            for (e in planned.model.edges.indices) {
                val edge = planned.model.edges[e]
                if (edge.from in clusters || edge.to in clusters) continue
                val label = planned.layout.edges[e].label ?: continue
                for (node in planned.layout.nodes) assertFalse(overlap(label, nodeBox(node)), "a label overlaps a node in $source")
            }
        }
    }

    @Test
    fun edgeEndsAreOnTheirOutlines() {
        for (source in allSources()) {
            val planned = plan(source)
            val model = planned.model
            val nodes = HashMap<String, Int>()
            for (i in model.nodes.indices) nodes[model.nodes[i].id] = i
            val clusters = HashMap<String, Int>()
            for (j in model.clusters.indices) clusters[model.clusters[j].id] = j
            for (e in model.edges.indices) {
                val edge = model.edges[e]
                val routed = planned.layout.edges[e]
                if (edge.from == edge.to) {
                    assertTrue(routed is PositionedEdge.Loop, source)
                    continue
                }
                val points = routed.points
                for ((id, p) in listOf(edge.from to points[0], edge.to to points[points.size - 1])) {
                    val i = nodes[id]
                    if (i != null) {
                        assertOnOutline(planned, i, p, source)
                    } else {
                        val box = planned.layout.clusters[clusters.getValue(id)].box
                        val d = HitTest.distance(HitShape.RoundedRect(box, 0.0), p.x, p.y)
                        assertTrue(abs(d) < 0.5, "end $p of ${edge.elementId} is $d off cluster $id's box in $source")
                    }
                }
            }
        }
    }

    @Test
    fun layoutIsDeterministic() {
        for (source in allSources()) {
            val first = plan(source)
            val second = plan(source)
            assertEquals(Json.write(SceneJson.layout(first)), Json.write(SceneJson.layout(second)), source)
            assertEquals(Json.write(SceneJson.scene(SceneBuilder.build(first, theme))), Json.write(SceneJson.scene(SceneBuilder.build(second, theme))), source)
        }
    }

    @Test
    fun aBackEdgeStillRunsFromItsSource() {
        val planned = plan("flowchart TD\n  A --> B --> C --> A")
        val ys = planned.layout.nodes.map { it.centerY }
        assertTrue(ys[0] < ys[1] && ys[1] < ys[2], "ranks follow the edges: $ys")
        // The edge that closes the cycle runs from C, at the bottom, up to A.
        val back = planned.layout.edges[2].points
        assertTrue(back[0].y > back[back.size - 1].y)
    }

    @Test
    fun linkLengthStretchesRanks() {
        val nodes = plan("flowchart TD\n  A ---> B\n  A --> C").layout.nodes
        assertTrue(nodes[1].centerY > nodes[2].centerY && nodes[2].centerY > nodes[0].centerY, "B two ranks down, C one")
    }

    @Test
    fun directionsMapRanksToAxes() {
        fun centers(dir: String): List<Point> = plan("flowchart $dir\n  A --> B").layout.nodes.map { Point(it.centerX, it.centerY) }
        val tb = centers("TB")
        assertTrue(tb[1].y > tb[0].y && tb[1].x == tb[0].x)
        val bt = centers("BT")
        assertTrue(bt[1].y < bt[0].y)
        val lr = centers("LR")
        assertTrue(lr[1].x > lr[0].x && lr[1].y == lr[0].y)
        val rl = centers("RL")
        assertTrue(rl[1].x < rl[0].x)
    }

    @Test
    fun aSubgraphFlowsInItsOwnDirectionUnlessAnEdgeCrossesIt() {
        val own = plan("flowchart TD\n  subgraph s\n    direction LR\n    a --> b\n  end")
        assertEquals(FlowDirection.LR, own.layout.clusters[0].direction)
        assertTrue(own.layout.nodes[1].centerX > own.layout.nodes[0].centerX)
        assertEquals(own.layout.nodes[0].centerY, own.layout.nodes[1].centerY)
        // An edge from outside into the subgraph: it takes its parent's direction (Mermaid's rule).
        val crossed = plan("flowchart TD\n  subgraph s\n    direction LR\n    a --> b\n  end\n  c --> a")
        assertEquals(FlowDirection.TB, crossed.layout.clusters[0].direction)
        assertTrue(crossed.layout.nodes[1].centerY > crossed.layout.nodes[0].centerY)
    }

    @Test
    fun fanOutSpreadsInDeclarationOrder() {
        val layout = plan("flowchart TD\n  A --> B\n  A --> C\n  A --> D").layout
        val xs = layout.nodes.drop(1).map { it.centerX }
        assertTrue(xs[0] < xs[1] && xs[1] < xs[2], "B, C, D left to right: $xs")
        assertTrue(abs(layout.nodes[0].centerX - layout.nodes[2].centerX) < 1e-9, "A above C")
    }

    @Test
    fun nodeSizesFollowTheNeoPaddingTables() {
        // Test measurer, 14 pt: "Start" is 5 × 600 / 1000 × 14 = 42 wide, 17.5 tall; below the 120 minimum.
        val planned = plan("flowchart TD\n  a[Start]\n  b(Start)\n  c{Start}\n  d((Start))")
        val layout = planned.layout
        assertEquals(152.0, layout.nodes[0].width)
        assertEquals(41.5, layout.nodes[0].height)
        assertEquals(150.0, layout.nodes[1].width)
        assertEquals(47.5, layout.nodes[1].height)
        assertEquals(167.5, layout.nodes[2].width)
        assertEquals(167.5, layout.nodes[2].height)
        val r = sqrt(42.0 * 42.0 + 17.5 * 17.5) / 2.0 + 16.0
        assertEquals(r * 2.0, layout.nodes[3].width)
        for (i in 0 until 4) assertEquals(planned.shapes[i].width, layout.nodes[i].width)
    }

    @Test
    fun outlineInsetsFollowTheShapes() {
        // A rounded box 100 × 40 with radius 12: flat for 38 either side of the middle, then the corner.
        assertEquals(0.0, Outline.inset(Boundary.BOX, 12.0, 50.0, 20.0, 0, 0.0))
        assertEquals(0.0, Outline.inset(Boundary.BOX, 12.0, 50.0, 20.0, 2, -38.0))
        assertEquals(12.0 - sqrt(144.0 - 36.0), Outline.inset(Boundary.BOX, 12.0, 50.0, 20.0, 0, 44.0))
        assertEquals(12.0, Outline.inset(Boundary.BOX, 12.0, 50.0, 20.0, 0, 50.0))
        // On the right side the side is the box's height: a stadium's end is a half circle.
        assertEquals(20.0 - sqrt(400.0 - 144.0), Outline.inset(Boundary.BOX, 20.0, 50.0, 20.0, 1, 12.0))
        assertEquals(10.0, Outline.inset(Boundary.DIAMOND, 0.0, 50.0, 20.0, 0, 25.0))
        assertEquals(25.0, Outline.inset(Boundary.DIAMOND, 0.0, 50.0, 20.0, 3, -10.0))
        assertEquals(0.0, Outline.inset(Boundary.ELLIPSE, 0.0, 50.0, 20.0, 0, 0.0))
        assertEquals(20.0, Outline.inset(Boundary.ELLIPSE, 0.0, 50.0, 20.0, 2, 80.0))
    }

    @Test
    fun selfLoopsSitBesideTheirNodeAcrossTheFlow() {
        val down = plan("flowchart TD\n  A --> A\n  A -->|again| A\n  A --> B")
        val a = down.layout.nodes[0]
        val first = assertIs<PositionedEdge.Loop>(down.layout.edges[0])
        val second = assertIs<PositionedEdge.Loop>(down.layout.edges[1])
        assertEquals(listOf(0, 1), listOf(first.index, second.index))
        assertFalse(first.sideways)
        // The loop leaves and comes back on A's right side, and reaches out to its right.
        assertEquals(a.centerX + a.width / 2.0, first.points[0].x)
        assertEquals(a.centerX + a.width / 2.0, first.points[3].x)
        assertTrue(first.points[1].x > a.centerX + a.width / 2.0)
        assertTrue(second.points[1].x > first.points[1].x, "a second loop reaches further")
        val label = second.label ?: fail("no label")
        assertTrue(label.x > second.points[1].x, "the label is beyond the loop")
        // The node's box grew for the loops, so B is not under A's right side only.
        assertIs<PositionedEdge.Route>(down.layout.edges[2])
        val across = plan("flowchart LR\n  A --> A").layout
        assertTrue(assertIs<PositionedEdge.Loop>(across.edges[0]).sideways)
        assertEquals(across.nodes[0].centerY + across.nodes[0].height / 2.0, across.edges[0].points[0].y)
    }

    @Test
    fun aBrokenMeasurerFallsBackToTheTestMeasurer() {
        val throwing = object : TextMeasurer {
            override val fingerprint = "broken"

            override fun measure(batch: List<TextRequest>): List<TextMeasurement> = throw IllegalStateException("no fonts")
        }
        val short = object : TextMeasurer {
            override val fingerprint = "short"

            override fun measure(batch: List<TextRequest>): List<TextMeasurement> = emptyList()
        }
        val nan = object : TextMeasurer {
            override val fingerprint = "nan"

            override fun measure(batch: List<TextRequest>): List<TextMeasurement> =
                batch.map { TextMeasurement(Double.NaN, 1.0, emptyList(), false) }
        }
        val reference = Json.write(SceneJson.layout(plan("flowchart TD\n  A --> B")))
        for (measurer in listOf(throwing, short, nan)) {
            val planned = plan("flowchart TD\n  A --> B", measurer)
            assertTrue(planned.report.measurerFallback, measurer.fingerprint)
            assertEquals(reference, Json.write(SceneJson.layout(planned)))
        }
        assertFalse(plan("flowchart TD\n  A --> B").report.measurerFallback)
    }

    @Test
    fun theMeasurerIsCalledOnceWithDeduplicatedLabelsAndTitles() {
        var calls = 0
        var seen: List<TextRequest> = emptyList()
        val counting = object : TextMeasurer {
            override val fingerprint = "counting"

            override fun measure(batch: List<TextRequest>): List<TextMeasurement> {
                calls++
                seen = batch
                return TestTextMeasurer().measure(batch)
            }
        }
        plan("flowchart TD\n  subgraph s [Same]\n    A[Same] --> B[Same]\n  end\n  A -->|Same| B\n  B -->|Same| A", counting)
        assertEquals(1, calls)
        assertEquals(
            listOf(TextRequest("Same", 14.0, 120.0), TextRequest("Same", 14.0, 200.0), TextRequest("Same", 14.0, Double.POSITIVE_INFINITY)),
            seen,
        )
    }

    @Test
    fun theSceneEntryPointNeverThrows() {
        val result = Merfolk().scene(model("flowchart TD\n  A --> B"), TestTextMeasurer())
        assertNotNull(result.scene)
        assertTrue(result.diagnostics.isEmpty())
    }

    @Test
    fun aDiagramWithSubgraphsHasAScene() {
        val result = Merfolk().scene(model("flowchart LR\nsubgraph A\na1\nend\nsubgraph B\nb1\nend\nstart --> A\nA --> B\na1 --> b1"), TestTextMeasurer())
        val scene = assertNotNull(result.scene)
        assertTrue(result.diagnostics.isEmpty())
        assertEquals(
            listOf("node:a1", "node:b1", "node:start", "edge:start->A#0", "edge:A->B#0", "edge:a1->b1#0", "cluster:A", "cluster:B"),
            scene.elements.map { it.id },
        )
        assertEquals(listOf("cluster:A", "cluster:B", null), scene.elements.take(3).map { it.parent })
    }

    @Test
    fun longLinksToOneNodeAreLaidOut() {
        // 49 links of length 10, then every node linked five times to the last: 50 nodes, 294 edges.
        // The milestone 1 layout refused this (123,236 nodes and bend points); Pele draws the longest
        // edges straight once a layer graph would have more than 20,000 bend points.
        val text = StringBuilder("flowchart TD\n")
        for (i in 0 until 49) text.append("  n$i -----------> n${i + 1}\n")
        for (i in 0 until 49) for (k in 0 until 5) text.append("  n$i --> n49\n")
        val result = Merfolk().scene(model(text.toString()), TestTextMeasurer())
        assertNotNull(result.scene)
        assertTrue(result.diagnostics.isEmpty())
    }

    @Test
    fun aDiagramTooLargeToLayOutIsAnErrorBeforeMeasuring() {
        // 100,001 nodes: only raised limits let the parser build this, so the model is made directly.
        val range = SourceRange(0, 1, 1, 1, 1, 2)
        val nodes = ArrayList<FlowNode>()
        for (i in 0..100_000) nodes.add(FlowNode("n$i", "node:n$i", "n$i", NodeShape.RECTANGLE, SourceRange(i, i + 1, 1, i + 1, 1, i + 2)))
        val big = FlowchartModel(FlowDirection.TB, nodes, emptyList())
        var calls = 0
        val counting = object : TextMeasurer {
            override val fingerprint = "counting"

            override fun measure(batch: List<TextRequest>): List<TextMeasurement> {
                calls++
                return TestTextMeasurer().measure(batch)
            }
        }
        val control = Control()
        val result = Merfolk().scene(big, counting, control = control)
        assertNull(result.scene)
        val d = result.diagnostics.single()
        assertEquals(DiagnosticCode.TOO_LARGE_TO_LAY_OUT, d.code)
        assertEquals(Severity.ERROR, d.severity)
        assertEquals("The diagram has 100001 nodes, subgraphs and edges to lay out; the limit is 100000", d.message)
        assertEquals(SourceRange(0, 100_001, 1, 1, 1, 100_002), d.range)
        assertEquals(0, calls)
        assertEquals(0L, control.workUsed)
        assertEquals(range.start, 0)
    }

    @Test
    fun aLabelTooWideToLayOutIsTooLarge() {
        // A label 999,999 wide is a valid measurement, but the node around it is wider than the layout
        // takes (1e6): the diagram is too large to lay out (MF3006), not a bug.
        val huge = object : TextMeasurer {
            override val fingerprint = "huge"

            override fun measure(batch: List<TextRequest>): List<TextMeasurement> =
                batch.map { TextMeasurement(999_999.0, 10.0, listOf(Line(0, it.text.length, 999_999.0, 8.0, 2.0, 8.0)), false) }
        }
        val result = Merfolk().scene(model("flowchart TD\n  A --> B"), huge)
        assertNull(result.scene)
        val d = result.diagnostics.single()
        assertEquals(DiagnosticCode.TOO_LARGE_TO_LAY_OUT, d.code)
        assertEquals("The diagram is too large to lay out: a label or a size in it is more than 1,000,000 points", d.message)
        assertEquals(SourceRange(15, 22, 2, 3, 2, 10), d.range)
    }

    @Test
    fun aClassDiagramTooLargeToLayOutIsOverTheDiagram() {
        // As a flowchart's: from the earliest class, relation or note to the latest.
        val huge = object : TextMeasurer {
            override val fingerprint = "huge"

            override fun measure(batch: List<TextRequest>): List<TextMeasurement> =
                batch.map { TextMeasurement(999_999.0, 10.0, listOf(Line(0, it.text.length, 999_999.0, 8.0, 2.0, 8.0)), false) }
        }
        val parsed = Merfolk().parse("classDiagram\n  class A\n  A <|-- B\n  note for B \"n\"\n")
        val result = Merfolk().scene(assertNotNull(parsed.model), huge)
        assertNull(result.scene)
        val d = result.diagnostics.single()
        assertEquals(DiagnosticCode.TOO_LARGE_TO_LAY_OUT, d.code)
        assertEquals(SourceRange(21, 49, 2, 9, 4, 16), d.range)
    }

    @Test
    fun groupsNestedDeeperThanTheLayoutTakesAreTooLarge() {
        // The layout takes groups 64 deep. Only a maxSubgraphDepth above that lets a flowchart, an ER
        // or a class diagram nest deeper: too large to lay out (MF3006), as one too wide is, not a bug.
        // At 64 each draws.
        val merfolk = Merfolk(Limits(maxSubgraphDepth = 100))
        for (n in listOf(64, 65, 70)) {
            val subgraphs = StringBuilder()
            for (k in 1..n) subgraphs.append("subgraph s$k\n")
            subgraphs.append("x\n")
            for (k in 1..n) subgraphs.append("end\n")
            val namespace = (1..n).joinToString(".") { "n$it" }
            for (source in listOf("flowchart TD\n$subgraphs", "erDiagram\n$subgraphs", "classDiagram\nnamespace $namespace {\nclass X\n}\n")) {
                val parsed = merfolk.parse(source)
                assertEquals(emptyList(), parsed.diagnostics.map { it.message }, source)
                val result = merfolk.scene(assertNotNull(parsed.model), TestTextMeasurer())
                if (n <= 64) {
                    assertNotNull(result.scene, "$source: ${result.diagnostics.map { it.message }}")
                    continue
                }
                assertNull(result.scene, source)
                val d = result.diagnostics.single()
                assertEquals(DiagnosticCode.TOO_LARGE_TO_LAY_OUT, d.code, source)
                assertEquals("The diagram is too large to lay out: its groups are nested more than 64 deep", d.message, source)
            }
        }
    }

    /** Liang–Barsky: does the segment pass through the box's interior (shrunk by 1e-6)? */
    private fun segmentEntersBox(a: Point, b: Point, box: Box): Boolean {
        val eps = 1e-6
        var t0 = 0.0
        var t1 = 1.0
        val dx = b.x - a.x
        val dy = b.y - a.y
        val p = doubleArrayOf(-dx, dx, -dy, dy)
        val q = doubleArrayOf(a.x - (box.x + eps), (box.x + box.width - eps) - a.x, a.y - (box.y + eps), (box.y + box.height - eps) - a.y)
        for (i in 0 until 4) {
            if (p[i] == 0.0) {
                if (q[i] < 0.0) return false
            } else {
                val t = q[i] / p[i]
                if (p[i] < 0.0) {
                    if (t > t1) return false
                    if (t > t0) t0 = t
                } else {
                    if (t < t0) return false
                    if (t < t1) t1 = t
                }
            }
        }
        return t0 < t1
    }

    private fun overlap(a: Box, b: Box): Boolean {
        val eps = 1e-9
        return a.x + a.width > b.x + eps && b.x + b.width > a.x + eps && a.y + a.height > b.y + eps && b.y + b.height > a.y + eps
    }

    private fun contains(outer: Box, inner: Box): Boolean {
        val eps = 1e-9
        return inner.x >= outer.x - eps && inner.y >= outer.y - eps &&
            inner.x + inner.width <= outer.x + outer.width + eps && inner.y + inner.height <= outer.y + outer.height + eps
    }

    private fun assertOnOutline(planned: PlannedLayout, node: Int, p: Point, source: String) {
        val placed = planned.layout.nodes[node]
        val input = planned.shapes[node]
        val hw = placed.width / 2.0
        val hh = placed.height / 2.0
        val dx = abs(p.x - placed.centerX)
        val dy = abs(p.y - placed.centerY)
        val residual = when (input.boundary) {
            Boundary.ELLIPSE -> (sqrt((dx / hw) * (dx / hw) + (dy / hh) * (dy / hh)) - 1.0) * minOf(hw, hh)
            Boundary.DIAMOND -> (dx / hw + dy / hh - 1.0) * minOf(hw, hh)
            Boundary.BOX -> {
                val r = Outline.clampRadius(input.cornerRadius, hw, hh)
                val qx = dx - (hw - r)
                val qy = dy - (hh - r)
                val outside = sqrt((if (qx > 0.0) qx * qx else 0.0) + (if (qy > 0.0) qy * qy else 0.0))
                val inside = minOf(maxOf(qx, qy), 0.0)
                outside + inside - r
            }
            Boundary.POLYGON -> {
                // The distance to the nearest edge of the outline.
                val outline = input.geometry?.outline ?: emptyList()
                var best = Double.POSITIVE_INFINITY
                for (k in outline.indices) {
                    val a = outline[k]
                    val b = outline[(k + 1) % outline.size]
                    val ex = b.x - a.x
                    val ey = b.y - a.y
                    val px = p.x - placed.centerX - a.x
                    val py = p.y - placed.centerY - a.y
                    val len = ex * ex + ey * ey
                    var t = if (len > 0.0) (px * ex + py * ey) / len else 0.0
                    if (t < 0.0) t = 0.0
                    if (t > 1.0) t = 1.0
                    val qx = px - t * ex
                    val qy = py - t * ey
                    val d = sqrt(qx * qx + qy * qy)
                    if (d < best) best = d
                }
                best
            }
        }
        assertTrue(abs(residual) < 1e-6, "point $p is $residual off node $node's outline in $source")
    }

    private companion object {
        /** The total UTF-16 length of the 200 random flowcharts, the same in the Swift twin. */
        const val RANDOM_SOURCES_TOTAL_LENGTH = 35_280

        /** The total UTF-16 length of the 200 random flowcharts with subgraphs. */
        const val RANDOM_SUBGRAPH_SOURCES_TOTAL_LENGTH = 27_426
    }
}
