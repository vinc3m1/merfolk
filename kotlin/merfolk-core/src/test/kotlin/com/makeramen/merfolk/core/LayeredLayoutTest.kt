package com.makeramen.merfolk.core

import com.makeramen.merfolk.core.conformance.Json
import com.makeramen.merfolk.core.conformance.SceneJson
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

// Layout invariants. Same cases, in the same order, as swift/Tests/MerfolkCoreTests/LayeredLayoutTests.swift.
class LayeredLayoutTest {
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

    private fun allSources(): List<String> {
        val random = Random(20261116)
        val list = ArrayList(samples)
        for (i in 0 until 200) list.add(randomSource(random))
        return list
    }

    @Test
    fun randomSourcesArePinned() {
        // Pins the generator: LayeredLayoutTests.swift checks the same total.
        var total = 0
        for (source in allSources().drop(samples.size)) total += source.length
        assertEquals(RANDOM_SOURCES_TOTAL_LENGTH, total)
    }

    @Test
    fun coordinatesAreFiniteAndInsideTheDiagram() {
        for (source in allSources()) {
            val layout = plan(source).layout
            assertTrue(layout.width.isFinite() && layout.height.isFinite() && layout.width > 0.0 && layout.height > 0.0, source)
            fun inside(x: Double, y: Double) {
                assertTrue(x.isFinite() && y.isFinite(), "non-finite point in $source")
                assertTrue(x >= -1e-9 && y >= -1e-9 && x <= layout.width + 1e-9 && y <= layout.height + 1e-9, "($x, $y) outside in $source")
            }
            for (node in layout.nodes) {
                inside(node.centerX - node.width / 2.0, node.centerY - node.height / 2.0)
                inside(node.centerX + node.width / 2.0, node.centerY + node.height / 2.0)
            }
            for (edge in layout.edges) {
                assertTrue(edge.points.size >= 2, source)
                for (p in edge.points) inside(p.x, p.y)
                val label = edge.label
                if (label != null) {
                    inside(label.x, label.y)
                    inside(label.x + label.width, label.y + label.height)
                }
            }
        }
    }

    @Test
    fun nodesDoNotOverlap() {
        for (source in allSources()) {
            val layout = plan(source).layout
            val boxes = layout.nodes.map { Box(it.centerX - it.width / 2.0, it.centerY - it.height / 2.0, it.width, it.height) }
            for (i in boxes.indices) {
                for (j in i + 1 until boxes.size) assertFalse(overlap(boxes[i], boxes[j]), "nodes $i and $j overlap in $source")
            }
        }
    }

    @Test
    fun edgeLabelsDoNotOverlapNodes() {
        for (source in allSources()) {
            val layout = plan(source).layout
            for (edge in layout.edges) {
                val label = edge.label ?: continue
                for (node in layout.nodes) {
                    val box = Box(node.centerX - node.width / 2.0, node.centerY - node.height / 2.0, node.width, node.height)
                    assertFalse(overlap(label, box), "a label overlaps a node in $source")
                }
            }
        }
    }

    @Test
    fun edgeEndsAreOnTheirNodesOutlines() {
        for (source in allSources()) {
            val planned = plan(source)
            val index = HashMap<String, Int>()
            for (i in planned.model.nodes.indices) index[planned.model.nodes[i].id] = i
            for (e in planned.model.edges.indices) {
                val edge = planned.model.edges[e]
                val points = planned.layout.edges[e].points
                val from = index.getValue(edge.from)
                val to = index.getValue(edge.to)
                assertOnOutline(planned, from, points[0], source)
                assertOnOutline(planned, to, points[points.size - 1], source)
            }
        }
    }

    @Test
    fun edgesDoNotCrossOtherNodes() {
        for (source in allSources()) {
            val planned = plan(source)
            val index = HashMap<String, Int>()
            for (i in planned.model.nodes.indices) index[planned.model.nodes[i].id] = i
            for (e in planned.model.edges.indices) {
                val edge = planned.model.edges[e]
                val points = planned.layout.edges[e].points
                for (i in planned.layout.nodes.indices) {
                    if (i == index.getValue(edge.from) || i == index.getValue(edge.to)) continue
                    val node = planned.layout.nodes[i]
                    val box = Box(node.centerX - node.width / 2.0, node.centerY - node.height / 2.0, node.width, node.height)
                    for (k in 1 until points.size) {
                        assertFalse(segmentEntersBox(points[k - 1], points[k], box), "${edge.elementId} crosses ${planned.model.nodes[i].elementId} in $source")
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
    fun ranksFollowEdgesAndBackEdgesAreReversed() {
        val planned = plan("flowchart TD\n  A --> B --> C --> A")
        val ranks = planned.layout.nodes.map { it.rank }
        assertEquals(listOf(0, 1, 2), ranks)
        assertEquals(listOf(false, false, true), planned.layout.edges.map { it.reversed })
        // The reversed edge still runs from C to A.
        val back = planned.layout.edges[2].points
        assertTrue(back[0].y > back[back.size - 1].y)
    }

    @Test
    fun linkLengthStretchesRanks() {
        val planned = plan("flowchart TD\n  A ---> B\n  A --> C")
        assertEquals(listOf(0, 2, 1), planned.layout.nodes.map { it.rank })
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
    fun fanOutIsCentredUnderItsSource() {
        val layout = plan("flowchart TD\n  A --> B\n  A --> C\n  A --> D").layout
        val a = layout.nodes[0]
        val c = layout.nodes[2]
        assertTrue(abs(a.centerX - c.centerX) < 1e-9, "A at ${a.centerX}, C at ${c.centerX}")
        assertEquals(listOf(0, 1, 2), layout.nodes.drop(1).map { it.order })
    }

    @Test
    fun nodeSizesFollowTheNeoPaddingTables() {
        // Test measurer, 14 pt: "Start" is 5 × 600 / 1000 × 14 = 42 wide, 17.5 tall; below the 120 minimum.
        val layout = plan("flowchart TD\n  a[Start]\n  b(Start)\n  c{Start}\n  d((Start))").layout
        assertEquals(152.0, layout.nodes[0].width)
        assertEquals(41.5, layout.nodes[0].height)
        assertEquals(150.0, layout.nodes[1].width)
        assertEquals(47.5, layout.nodes[1].height)
        assertEquals(167.5, layout.nodes[2].width)
        assertEquals(167.5, layout.nodes[2].height)
        val r = sqrt(42.0 * 42.0 + 17.5 * 17.5) / 2.0 + 16.0
        assertEquals(r * 2.0, layout.nodes[3].width)
    }

    @Test
    fun validationRejectsBadInput() {
        val options = Planner.layoutOptions(theme.metrics)
        val ok = LayoutNodeInput(10.0, 10.0, Boundary.BOX, 0.0)
        fun graph(nodes: List<LayoutNodeInput>, edges: List<LayoutEdgeInput> = emptyList()) = LayoutGraph(FlowDirection.TB, nodes, edges)
        assertNull(LayoutValidation.validate(graph(listOf(ok)), options))
        assertNotNull(LayoutValidation.validate(graph(listOf(LayoutNodeInput(Double.NaN, 10.0, Boundary.BOX, 0.0))), options))
        assertNotNull(LayoutValidation.validate(graph(listOf(LayoutNodeInput(10.0, Double.POSITIVE_INFINITY, Boundary.BOX, 0.0))), options))
        assertNotNull(LayoutValidation.validate(graph(listOf(LayoutNodeInput(-1.0, 10.0, Boundary.BOX, 0.0))), options))
        assertNotNull(LayoutValidation.validate(graph(listOf(LayoutNodeInput(2e6, 10.0, Boundary.BOX, 0.0))), options))
        assertNotNull(LayoutValidation.validate(graph(listOf(ok), listOf(LayoutEdgeInput(0, 1, 1, false, 0.0, 0.0))), options))
        assertNotNull(LayoutValidation.validate(graph(listOf(ok), listOf(LayoutEdgeInput(-1, 0, 1, false, 0.0, 0.0))), options))
        assertNotNull(LayoutValidation.validate(graph(listOf(ok), listOf(LayoutEdgeInput(0, 0, 0, false, 0.0, 0.0))), options))
        assertNotNull(LayoutValidation.validate(graph(listOf(ok), listOf(LayoutEdgeInput(0, 0, 1, true, Double.NaN, 0.0))), options))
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
    fun theMeasurerIsCalledOnceWithDeduplicatedLabels() {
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
        plan("flowchart TD\n  A[Same] --> B[Same]\n  A -->|Same| B\n  B -->|Same| A", counting)
        assertEquals(1, calls)
        assertEquals(listOf(TextRequest("Same", 14.0, 120.0), TextRequest("Same", 14.0, 200.0)), seen)
    }

    @Test
    fun theSceneEntryPointNeverThrows() {
        val result = Merfolk().scene(model("flowchart TD\n  A --> B"), TestTextMeasurer())
        assertNotNull(result.scene)
        assertTrue(result.diagnostics.isEmpty())
    }

    @Test
    fun aDiagramTooLargeToLayOutIsAnErrorBeforeMeasuring() {
        // 49 links of length 10, then every node linked five times to the last: 50 nodes, 294 edges.
        val text = StringBuilder("flowchart TD\n")
        for (i in 0 until 49) text.append("  n$i -----------> n${i + 1}\n")
        for (i in 0 until 49) for (k in 0 until 5) text.append("  n$i --> n49\n")
        val source = text.toString()
        var calls = 0
        val counting = object : TextMeasurer {
            override val fingerprint = "counting"

            override fun measure(batch: List<TextRequest>): List<TextMeasurement> {
                calls++
                return TestTextMeasurer().measure(batch)
            }
        }
        val control = Control()
        val result = Merfolk().scene(model(source), counting, control = control)
        assertNull(result.scene)
        val d = result.diagnostics.single()
        assertEquals(DiagnosticCode.TOO_LARGE_TO_LAY_OUT, d.code)
        assertEquals(Severity.ERROR, d.severity)
        assertEquals("The diagram needs 123236 nodes and bend points to lay out; the limit is 100000", d.message)
        assertEquals(SourceRange(15, source.length - 1, 2, 3, 295, 14), d.range)
        assertEquals(0, calls)
        assertEquals(0L, control.workUsed)

        // The layout checks its cap too, before it builds the layer graph.
        val graph = plan("flowchart TD\n  A --> B --> C").graph
        val options = Planner.layoutOptions(theme.metrics)
        val tight = LayoutOptions(options.nodeSpacing, options.rankSpacing, options.edgeSpacing, options.padding, options.selfLoopSize, maxLayerNodes = 4)
        val outcome = LayeredLayout.layout(graph, tight, Control())
        assertNull(outcome.layout)
        assertEquals(5L, outcome.tooLarge?.layerNodes)
        assertEquals(4, outcome.tooLarge?.limit)
        assertEquals(5L, LayeredLayout.layerNodeCount(graph.nodes.size, graph.edges))
        assertNotNull(LayeredLayout.layout(graph, options, Control()).layout)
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

    private fun assertOnOutline(planned: PlannedLayout, node: Int, p: Point, source: String) {
        val placed = planned.layout.nodes[node]
        val input = planned.graph.nodes[node]
        val hw = placed.width / 2.0
        val hh = placed.height / 2.0
        val dx = abs(p.x - placed.centerX)
        val dy = abs(p.y - placed.centerY)
        val residual = when (input.boundary) {
            Boundary.ELLIPSE -> sqrt((dx / hw) * (dx / hw) + (dy / hh) * (dy / hh)) - 1.0
            Boundary.DIAMOND -> dx / hw + dy / hh - 1.0
            Boundary.BOX -> {
                val r = Outline.clampRadius(input.cornerRadius, hw, hh)
                val qx = dx - (hw - r)
                val qy = dy - (hh - r)
                val outside = sqrt((if (qx > 0.0) qx * qx else 0.0) + (if (qy > 0.0) qy * qy else 0.0))
                val inside = minOf(maxOf(qx, qy), 0.0)
                outside + inside - r
            }
        }
        assertTrue(abs(residual) < 1e-6, "point $p is ${residual} off node $node's outline in $source")
    }

    private companion object {
        /** The total UTF-16 length of the 200 random flowcharts, the same in LayeredLayoutTests.swift. */
        const val RANDOM_SOURCES_TOTAL_LENGTH = 35_280
    }
}
