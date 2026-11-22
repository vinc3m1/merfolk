package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

// The family scene helpers: markers placed as Mermaid places them, lines shortened for them, text
// placement. Same cases, in the same order, as swift/Tests/MerfolkCoreTests/SceneMarkersTests.swift.
class SceneMarkersTest {
    private val line = ColorRef.Token(Tokens.LINE_COLOR)
    private val bg = ColorRef.Token(Tokens.BACKGROUND)

    private fun moveTo(op: DrawOp, i: Int): Point {
        val c = (op as DrawOp.Path).commands[i]
        return when (c) {
            is PathCommand.MoveTo -> Point(c.x, c.y)
            is PathCommand.LineTo -> Point(c.x, c.y)
            is PathCommand.CubicTo -> Point(c.x, c.y)
            PathCommand.Close -> Point(Double.NaN, Double.NaN)
        }
    }

    private fun near(expected: Double, actual: Double) = assertTrue(kotlin.math.abs(expected - actual) < 1e-9, "expected $expected, got $actual")

    @Test
    fun extensionTouchesTheTargetAndTheLineStopsAtItsBase() {
        // Going right into (100, 50): Mermaid shortens the line 17.25, and the open triangle's tip
        // lands 0.25 short of the end.
        val m = SceneMarkers.place(MarkerKind.EXTENSION, 100.0, 50.0, 1.0, 0.0, line, bg)
        near(82.75, m.lineEnd.x)
        near(50.0, m.lineEnd.y)
        val p = m.ops.single() as DrawOp.Path
        assertEquals(bg, p.fill)
        assertEquals(line, p.stroke?.color)
        near(82.75, moveTo(p, 0).x)
        near(44.0, moveTo(p, 0).y)
        near(99.75, moveTo(p, 2).x)
        near(50.0, moveTo(p, 2).y)
    }

    @Test
    fun pointIsScaledByItsViewBoxAndRotatedWithTheLine() {
        // Going down into (10, 20): offset 4, scale 0.8; the tip is on the end point.
        val m = SceneMarkers.place(MarkerKind.POINT, 10.0, 20.0, 0.0, 1.0, line, bg)
        near(10.0, m.lineEnd.x)
        near(16.0, m.lineEnd.y)
        val p = m.ops.single() as DrawOp.Path
        near(14.0, moveTo(p, 0).x)
        near(12.0, moveTo(p, 0).y)
        near(10.0, moveTo(p, 1).x)
        near(20.0, moveTo(p, 1).y)
        assertEquals(line, p.fill)
    }

    @Test
    fun crowsFeetAreCubicsAndCirclesAreOpen() {
        val m = SceneMarkers.place(MarkerKind.ER_ZERO_OR_MORE, 0.0, 0.0, 1.0, 0.0, line, bg)
        assertEquals(2, m.ops.size)
        val circle = m.ops[0] as DrawOp.Ellipse
        // circle (9, 18) r 6 with ref (39, 18): its centre 30 back from the end.
        near(-30.0, circle.centerX)
        near(0.0, circle.centerY)
        near(6.0, circle.radiusX)
        assertEquals(bg, circle.fill)
        val foot = m.ops[1] as DrawOp.Path
        assertTrue(foot.commands[1] is PathCommand.CubicTo)
        assertNull(foot.fill)
        // The foot's toes meet at (57, 18) − (39, 18): 18 past the end, where the lines spread.
        near(18.0, moveTo(foot, 1).x)
    }

    @Test
    fun strokeWidthMarkersScaleWithTheLine() {
        val thin = SceneMarkers.place(MarkerKind.SEQUENCE_ASYNC, 0.0, 0.0, 1.0, 0.0, line, bg, lineWidth = 1.0)
        val thick = SceneMarkers.place(MarkerKind.SEQUENCE_ASYNC, 0.0, 0.0, 1.0, 0.0, line, bg, lineWidth = 2.0)
        near(2.0 * moveTo(thin.ops[0], 1).y, moveTo(thick.ops[0], 1).y)
        // A marker in user units does not.
        val a = SceneMarkers.place(MarkerKind.SEQUENCE_ARROW, 0.0, 0.0, 1.0, 0.0, line, bg, lineWidth = 2.0)
        val b = SceneMarkers.place(MarkerKind.SEQUENCE_ARROW, 0.0, 0.0, 1.0, 0.0, line, bg, lineWidth = 1.0)
        near(moveTo(b.ops[0], 1).y, moveTo(a.ops[0], 1).y)
    }

    @Test
    fun everyKindDrawsSomething() {
        for (kind in MarkerKind.values()) {
            val m = SceneMarkers.place(kind, 50.0, 50.0, 0.0, -1.0, line, bg)
            assertTrue(m.ops.isNotEmpty(), "$kind")
            assertTrue(m.points.isNotEmpty(), "$kind")
            for (pt in m.points) assertTrue(pt.x.isFinite() && pt.y.isFinite(), "$kind")
        }
    }

    @Test
    fun linesAreShortenedForTheirMarkersAndKeepTheirDash() {
        val bounds = ArrayList<Point>()
        val dashed = Stroke(line, 1.0, listOf(3.0, 3.0))
        val ops = SceneMarkers.line(listOf(Point(0.0, 0.0), Point(100.0, 0.0)), dashed, MarkerKind.COMPOSITION, MarkerKind.EXTENSION, bg, bounds)
        assertEquals(3, ops.size)
        val path = ops[0] as DrawOp.Path
        assertEquals(listOf(3.0, 3.0), path.stroke?.dash)
        near(17.25, moveTo(path, 0).x)
        near(82.75, moveTo(path, 1).x)
        // The markers are solid.
        assertEquals(emptyList(), (ops[1] as DrawOp.Path).stroke?.dash)
        assertEquals(emptyList(), (ops[2] as DrawOp.Path).stroke?.dash)
        // The start diamond touches (0, 0): its far point is at 0.25.
        near(0.25, moveTo(ops[1], 0).x)
        assertTrue(bounds.size > 4)
    }

    @Test
    fun stateStartAndEnd() {
        val start = SceneMarkers.stateStart(10.0, 10.0, line) as DrawOp.Ellipse
        near(7.0, start.radiusX)
        val end = SceneMarkers.stateEnd(10.0, 10.0, line, line, bg)
        near(7.0, (end[0] as DrawOp.Ellipse).radiusX)
        near(2.5, (end[1] as DrawOp.Ellipse).radiusX)
    }

    @Test
    fun textIsPlacedByAlignmentAndSitsOnItsPatch() {
        val request = TextRequest("ab\nabcd", 14.0)
        val measured = TestTextMeasurer().measure(listOf(request))[0]
        val left = SceneText.placed(request, measured, 10.0, 20.0, 100.0, TextAlign.LEFT, line)
        near(10.0, left.lines[0].x)
        near(10.0, left.lines[1].x)
        near(100.0, left.box.width)
        val right = SceneText.placed(request, measured, 10.0, 20.0, 100.0, TextAlign.RIGHT, line)
        near(110.0 - measured.lines[0].width, right.lines[0].x)
        val centered = SceneText.centered(request, measured, 50.0, 50.0, line)
        near(50.0 - measured.width / 2.0, centered.box.x)
        val patched = SceneText.withBackground(centered, bg, 4.0, 2.0)
        val rect = patched[0] as DrawOp.Rect
        near(centered.box.x - 4.0, rect.x)
        near(centered.box.height + 4.0, rect.height)
        assertEquals(1, SceneText.withBackground(centered, null, 4.0, 2.0).size)
    }
}
