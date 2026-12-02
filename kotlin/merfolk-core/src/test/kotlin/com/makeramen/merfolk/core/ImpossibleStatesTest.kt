package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

// States the core never makes today, which Kotlin once threw on where Swift fell back (the implicit
// state machines review, docs/research/2026-12-01-implicit-state-machines-second-pass.md, section 3):
// both languages now take the same fallback, so an edit that makes one reachable cannot make the two
// disagree. Same cases, in the same order, as swift/Tests/MerfolkCoreTests/ImpossibleStatesTests.swift.
class ImpossibleStatesTest {
    private fun ops(list: List<DrawOp>, out: MutableList<DrawOp> = ArrayList()): List<DrawOp> {
        for (op in list) {
            out.add(op)
            if (op is DrawOp.Group) ops(op.ops, out)
        }
        return out
    }

    private fun group(scene: Scene, id: String): DrawOp.Group =
        ops(scene.ops).filterIsInstance<DrawOp.Group>().firstOrNull { it.elementId == id } ?: fail("no $id")

    @Test
    fun aRouteWhoseAxesDoNotMatchItsPointsDrawsNoLine() {
        val model = Merfolk().parse("flowchart TD\n  A --> B").model as? FlowchartModel ?: fail("no model")
        val planned = assertNotNull(Planner(Theme.NEO_LITE).run(model, TestTextMeasurer()).planned)
        val l = planned.layout
        val route = l.edges[0] as PositionedEdge.Route
        assertTrue(ops(group(SceneBuilder.build(planned, Theme.NEO_LITE), "edge:A->B#0").ops).any { it is DrawOp.Path })
        val short = PositionedEdge.Route(route.points, route.axes.dropLast(1), route.label, route.startSide, route.endSide)
        val broken = PlannedLayout(
            planned.model, planned.nodeLabels, planned.edgeLabels, planned.clusterTitles, planned.shapes,
            PositionedLayout(l.width, l.height, l.nodes, l.clusters, listOf(short)), planned.report, planned.labels,
            planned.direction, planned.nodeStyles, planned.edgeStyles, planned.clusterStyles,
        )
        val scene = SceneBuilder.build(broken, Theme.NEO_LITE)
        assertEquals(emptyList(), ops(group(scene, "edge:A->B#0").ops).filter { it is DrawOp.Path })
        assertTrue(scene.elements.any { it.id == "edge:A->B#0" })
    }

    @Test
    fun aMindmapNodeWhoseParentIsOutOfRangeHangsFromTheRoot() {
        val m = Merfolk().parse("mindmap\n  root\n    a\n    b\n").model as? MindmapModel ?: fail("no model")
        for (parent in listOf(99, 2, -5)) {
            val nodes = m.nodes.map {
                if (it.index != 2) it else MindmapNode(it.index, it.id, it.elementId, it.label, it.text, it.spans, it.shape, it.level, parent, it.section, it.icon, it.cssClass, it.range)
            }
            val broken = MindmapModel(nodes, m.title, m.themeVariables, m.maxNodeWidth, m.colorByDepth)
            val r = Merfolk().scene(broken, TestTextMeasurer())
            val scene = assertNotNull(r.scene, "$parent: ${r.diagnostics}")
            assertEquals(5, scene.elements.size, "$parent")
        }
    }
}
