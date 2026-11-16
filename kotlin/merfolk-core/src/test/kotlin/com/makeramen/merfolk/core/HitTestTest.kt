package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

// Same cases, in the same order, as swift/Tests/MerfolkCoreTests/HitTestTests.swift (once ported).
class HitTestTest {
    private fun scene(source: String): Scene {
        val model = Merfolk().parse(source, ParseMode.LENIENT).model ?: fail("no model")
        return Merfolk().scene(model, TestTextMeasurer()).scene ?: fail("no scene")
    }

    private fun element(scene: Scene, id: String): SceneElement = scene.elements.first { it.id == id }

    @Test
    fun nodesEdgeLabelsAndEdges() {
        val s = scene("flowchart TD\n  A -->|label| B")
        val a = element(s, "node:A").bounds
        assertEquals("node:A", s.hitTest(a.x + a.width / 2.0, a.y + a.height / 2.0, 0.0))
        val edge = element(s, "edge:A->B#0")
        val label = edge.labelBounds ?: fail("no label")
        assertEquals("edge:A->B#0", s.hitTest(label.x + 1.0, label.y + 1.0, 0.0))
        val line = (edge.hitShape as HitShape.Polyline).points
        val start = line[0]
        // The edge starts on A's outline: the node wins.
        assertEquals("node:A", s.hitTest(start.x, start.y, 4.0))
        // Just below A, on the line, outside A's tolerance band.
        assertEquals("edge:A->B#0", s.hitTest(start.x + 0.5, start.y + 8.0, 4.0))
        assertNull(s.hitTest(-100.0, -100.0, 10.0))
        assertNull(s.hitTest(s.width - 1.0, 1.0, 0.0))
    }

    @Test
    fun toleranceWidensTheTarget() {
        val s = scene("flowchart TD\n  A")
        val a = element(s, "node:A").bounds
        val x = a.x + a.width + 3.0
        val y = a.y + a.height / 2.0
        assertNull(s.hitTest(x, y, 2.0))
        assertEquals("node:A", s.hitTest(x, y, 3.5))
        assertNull(s.hitTest(x, y, -5.0))
    }

    @Test
    fun shapesHitTheirOutlineNotTheirBox() {
        val s = scene("flowchart LR\n  r(Round) --- d{Diamond} --- c((Circle))")
        val r = element(s, "node:r").bounds
        // The very corner of a rounded box is outside its outline.
        assertNull(s.hitTest(r.x + 1.0, r.y + 1.0, 0.0))
        assertEquals("node:r", s.hitTest(r.x + 12.0, r.y + 1.0, 0.0))
        val d = element(s, "node:d").bounds
        assertNull(s.hitTest(d.x + 2.0, d.y + 2.0, 0.0))
        assertEquals("node:d", s.hitTest(d.x + d.width / 2.0, d.y + 2.0, 0.0))
        val c = element(s, "node:c").bounds
        assertNull(s.hitTest(c.x + 2.0, c.y + 2.0, 0.0))
        assertEquals("node:c", s.hitTest(c.x + c.width / 2.0, c.y + 1.0, 0.0))
    }

    @Test
    fun theNearestEdgeWins() {
        val s = scene("flowchart TD\n  A --> B\n  A --> C")
        val first = (element(s, "edge:A->B#0").hitShape as HitShape.Polyline).points
        val second = (element(s, "edge:A->C#0").hitShape as HitShape.Polyline).points
        val p = first[first.size - 2]
        val q = second[second.size - 2]
        assertEquals("edge:A->B#0", s.hitTest(p.x, p.y, 1.0))
        assertEquals("edge:A->C#0", s.hitTest(q.x, q.y, 1.0))
    }

    @Test
    fun distancesAreSigned() {
        val box = HitShape.RoundedRect(Box(0.0, 0.0, 10.0, 10.0), 0.0)
        assertEquals(-5.0, HitTest.distance(box, 5.0, 5.0))
        assertEquals(2.0, HitTest.distance(box, 12.0, 5.0))
        val circle = HitShape.Ellipse(0.0, 0.0, 5.0, 5.0)
        assertEquals(0.0, HitTest.distance(circle, 3.0, 4.0))
        val diamond = HitShape.Polygon(listOf(Point(0.0, -5.0), Point(5.0, 0.0), Point(0.0, 5.0), Point(-5.0, 0.0)))
        assertTrue(HitTest.distance(diamond, 0.0, 0.0) < 0.0)
        assertTrue(HitTest.distance(diamond, 4.0, 4.0) > 0.0)
        val line = HitShape.Polyline(listOf(Point(0.0, 0.0), Point(10.0, 0.0)), 1.0)
        assertEquals(2.0, HitTest.distance(line, 5.0, 3.0))
        assertEquals(4.0, HitTest.distance(line, 15.0, 0.0))
    }
}
