package com.makeramen.merfolk.android

import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidElementKind
import com.makeramen.merfolk.core.MermaidFit
import com.makeramen.merfolk.core.MermaidGestures
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.MermaidZoom
import com.makeramen.merfolk.core.TestTextMeasurer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Pan and zoom maths, and hit testing and accessibility bounds under a transform, on the JVM.
class DiagramViewportTest {
    private val readable = MermaidZoom()
    private val width = MermaidZoom(fit = MermaidFit.WIDTH)

    /** A 1000 x 200 dp diagram at density 2 in a 400 x [h] px box, anchored at its left middle. */
    private fun wide(options: MermaidZoom = readable, h: Int = 400): DiagramViewport = DiagramViewport().apply {
        update(1000.0, 200.0, 2f, 400, h, 14.0, options, 20.0, 100.0)
    }

    @Test
    fun readableNeverShrinksBodyTextBelowTheMinimum() {
        val v = wide()
        assertEquals(0.2, v.fitZoom, 1e-12)
        assertEquals(11.0 / 14.0, v.readableZoom, 1e-12)
        assertEquals(v.readableZoom, v.baseZoom, 0.0)
        assertEquals(v.baseZoom, v.zoom, 0.0)
        assertEquals(14.0 * v.zoom, 11.0, 1e-9) // effective body text, sp
        assertTrue(v.overflowsHorizontally)
        // Anchored on the left: the diagram's left edge is at the box's left edge.
        assertEquals(0.0, v.panX, 0.0)
        assertTrue(v.canPanHorizontally(1))
        assertFalse(v.canPanHorizontally(-1))
        assertEquals(1000.0 * 2.0 * v.zoom - 400.0, v.maxScrollX, 1e-9)
    }

    @Test
    fun fitWidthShowsTheWholeDiagram() {
        val v = wide(width)
        assertEquals(0.2, v.zoom, 1e-12)
        assertFalse(v.overflowsHorizontally)
        assertFalse(v.canPanHorizontally(1))
        assertEquals(0.0, v.panX, 1e-9)
        // Centred vertically in the taller box.
        assertEquals((400.0 - 200.0 * 2.0 * 0.2) / 2.0, v.panY, 1e-9)
    }

    @Test
    fun aDiagramThatFitsIsCentredAtNaturalSizeAndDoesNotPan() {
        val v = DiagramViewport()
        v.update(100.0, 50.0, 2f, 400, 100, 14.0, readable, 50.0, 25.0)
        assertEquals(1.0, v.zoom, 0.0)
        assertEquals(100.0, v.panX, 0.0)
        assertFalse(v.overflowsHorizontally)
        assertFalse(v.overflowsVertically)
        assertArrayEquals(doubleArrayOf(0.0, 0.0), v.panBy(-50.0, 10.0), 0.0)
    }

    @Test
    fun theInitialPanCentresOnTheAnchorWithinTheEdges() {
        val v = DiagramViewport()
        // A right-to-left chart starts on the right: anchor at x = 980.
        v.update(1000.0, 200.0, 2f, 400, 400, 14.0, readable, 980.0, 100.0)
        assertEquals(400.0 - 1000.0 * 2.0 * v.zoom, v.panX, 1e-9)
        assertFalse(v.canPanHorizontally(1))
        assertTrue(v.canPanHorizontally(-1))
        // A top-down chart whose first node is in the middle opens on the middle.
        v.update(1000.0, 200.0, 2f, 400, 400, 14.0, readable, 500.0, 10.0)
        assertEquals(200.0 - 500.0 * v.scale, v.panX, 1e-9)
    }

    @Test
    fun theHeightFollowsTheReadableZoomSoAListRowGrowsInstead() {
        val floor = readable.initialFloor(14.0)
        val size = DiagramFit.desiredSize(1000.0, 200.0, 2f, 400, floor)
        assertEquals(400, size[0])
        assertEquals(kotlin.math.ceil(200.0 * 2.0 * floor).toInt(), size[1])
        // Fit width keeps today's height; a diagram that fits is unchanged.
        assertArrayEquals(intArrayOf(400, 80), DiagramFit.desiredSize(1000.0, 200.0, 2f, 400, width.initialFloor(14.0)))
        assertArrayEquals(intArrayOf(200, 100), DiagramFit.desiredSize(100.0, 50.0, 2f, 400, floor))
        // In that box the viewport's base zoom is the readable one and nothing overflows vertically.
        val v = DiagramViewport()
        v.update(1000.0, 200.0, 2f, size[0], size[1], 14.0, readable, 0.0, 0.0)
        assertEquals(floor, v.zoom, 1e-12)
        assertFalse(v.overflowsVertically)
    }

    @Test
    fun zoomKeepsThePointUnderTheFingersStill() {
        val v = wide()
        val focusX = 300.0
        val focusY = 150.0
        val pointX = (focusX - v.panX) / v.scale
        val pointY = (focusY - v.panY) / v.scale
        assertTrue(v.zoomBy(1.5, focusX, focusY))
        assertTrue(v.isUserTransformed)
        assertEquals(focusX, v.panX + pointX * v.scale, 1e-9)
        assertEquals(focusY, v.panY + pointY * v.scale, 1e-9)
        assertTrue(v.overflowsVertically)
    }

    @Test
    fun zoomIsClampedBetweenTheFitAndTheMaximum() {
        val v = wide()
        v.zoomTo(100.0, 0.0, 0.0)
        assertEquals(4.0, v.zoom, 0.0)
        v.zoomTo(0.001, 0.0, 0.0)
        assertEquals(v.fitZoom, v.zoom, 0.0)
        // Zoomed all the way out, the whole diagram shows: centred, no pan.
        assertFalse(v.overflowsHorizontally)
        assertEquals(0.0, v.panX, 1e-9)
    }

    @Test
    fun panStopsAtTheEdgesAndReportsWhatItUsed() {
        val v = wide()
        val used = v.panBy(-100.0, 30.0)
        assertArrayEquals(doubleArrayOf(-100.0, 0.0), used, 1e-9)
        assertEquals(100.0, v.scrollX, 1e-9)
        val back = v.panBy(250.0, 0.0)
        assertEquals(100.0, back[0], 1e-9) // only 100 px back to the left edge
        assertEquals(0.0, v.panX, 0.0)
        v.panBy(-1e6, 0.0)
        assertEquals(v.maxScrollX, v.scrollX, 1e-9)
        assertFalse(v.canPanHorizontally(1))
    }

    @Test
    fun doubleTapCyclesFitReadableAndZoomed() {
        val v = wide()
        val levels = v.doubleTapLevels()
        assertArrayEquals(doubleArrayOf(0.2, 11.0 / 14.0, 22.0 / 14.0), levels, 1e-12)
        assertEquals(22.0 / 14.0, v.doubleTapZoom(), 1e-12) // readable -> zoomed
        v.zoomTo(v.doubleTapZoom(), 0.0, 0.0)
        assertEquals(0.2, v.doubleTapZoom(), 1e-12) // zoomed -> fit
        v.zoomTo(v.doubleTapZoom(), 0.0, 0.0)
        assertEquals(11.0 / 14.0, v.doubleTapZoom(), 1e-12) // fit -> readable
        // Pinched to just under the zoomed level: a double tap goes back to the whole diagram.
        v.zoomTo(1.5, 0.0, 0.0)
        assertEquals(0.2, v.doubleTapZoom(), 1e-12)
        // A level within 20 % above is skipped.
        v.zoomTo(0.7, 0.0, 0.0)
        assertEquals(22.0 / 14.0, v.doubleTapZoom(), 1e-12)
        // A small diagram has two levels: natural size and twice that.
        val small = DiagramViewport()
        small.update(100.0, 50.0, 2f, 400, 100, 14.0, readable, 0.0, 0.0)
        assertArrayEquals(doubleArrayOf(1.0, 2.0), small.doubleTapLevels(), 0.0)
    }

    /** A 100 x 50 dp diagram at density 2 (200 x 100 px) in a [w] x [h] px box. */
    private fun small(options: MermaidZoom = MermaidZoom.VIEWER, w: Int = 400, h: Int = 800): DiagramViewport = DiagramViewport().apply {
        update(100.0, 50.0, 2f, w, h, 14.0, options, 50.0, 25.0)
    }

    @Test
    fun containRestsASmallDiagramAtTwiceItsSizeCappedByTheMaximum() {
        val v = small()
        assertEquals(1.0, v.fitZoom, 0.0)
        assertEquals(2.0, v.containZoom, 0.0) // 400 / 200 = 2, 800 / 100 = 8: the 2x cap
        assertEquals(2.0, v.baseZoom, 0.0)
        assertEquals(2.0, v.zoom, 0.0)
        assertFalse(v.overflowsHorizontally) // exactly the width
        assertFalse(v.overflowsVertically)
        assertEquals(0.0, v.panX, 1e-9)
        assertEquals((800.0 - 200.0) / 2.0, v.panY, 1e-9) // centred vertically
        // The pinch range holds the whole diagram and the default maximum.
        assertEquals(1.0, v.minZoom, 0.0)
        assertEquals(4.0, v.maxZoom, 0.0)
        // The width limits it below the cap.
        assertEquals(1.5, small(w = 300).baseZoom, 1e-12)
        // So does a smaller maxScale, which is then also the most a pinch reaches.
        val capped = small(MermaidZoom.VIEWER.withMaxScale(1.5))
        assertEquals(1.5, capped.baseZoom, 0.0)
        assertEquals(1.5, capped.maxZoom, 0.0)
        // Never below the fit: a maxScale under 1 leaves a small diagram at its natural size.
        assertEquals(1.0, small(MermaidZoom.VIEWER.withMaxScale(0.5)).baseZoom, 0.0)
        // The other fits leave it at its natural size.
        assertEquals(1.0, small(readable).baseZoom, 0.0)
        assertEquals(1.0, small(width).baseZoom, 0.0)
    }

    @Test
    fun containRestsALargeDiagramAtTheFit() {
        val v = wide(MermaidZoom.VIEWER)
        assertEquals(0.2, v.fitZoom, 1e-12)
        assertEquals(0.2, v.containZoom, 1e-12)
        assertEquals(0.2, v.baseZoom, 1e-12) // the whole diagram, not the readable 11/14
        assertFalse(v.overflowsHorizontally)
        // Too tall for the box: the height limits it.
        val tall = DiagramViewport()
        tall.update(100.0, 1000.0, 2f, 400, 800, 14.0, MermaidZoom.VIEWER, 50.0, 0.0)
        assertEquals(0.4, tall.baseZoom, 1e-12)
        assertFalse(tall.overflowsVertically)
    }

    @Test
    fun containIsNotLimitedByAnUnboundedAxis() {
        // A side with no bound does not limit it; with neither bounded, 1.
        assertEquals(2.0, DiagramFit.containZoom(200.0, 100.0, 400.0, Double.POSITIVE_INFINITY, 4.0), 0.0)
        assertEquals(1.5, DiagramFit.containZoom(200.0, 100.0, Double.POSITIVE_INFINITY, 150.0, 4.0), 0.0)
        assertEquals(0.2, DiagramFit.containZoom(2000.0, 400.0, 400.0, Double.POSITIVE_INFINITY, 4.0), 1e-12)
        assertEquals(1.0, DiagramFit.containZoom(200.0, 100.0, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, 4.0), 0.0)
        // A diagram with no size limits nothing either.
        assertEquals(1.0, DiagramFit.containZoom(0.0, 0.0, 400.0, 400.0, 4.0), 0.0)
        // With wrap_content in a scrolling parent (no height bound), the view takes the width and the
        // height of the contained diagram, so it rests at the width's scale with nothing to pan.
        val size = DiagramFit.desiredSize(100.0, 50.0, 2f, 400, null, MermaidZoom.VIEWER, 14.0)
        assertArrayEquals(intArrayOf(400, 200), size)
        val v = small(w = size[0], h = size[1])
        assertEquals(2.0, v.baseZoom, 0.0)
        assertFalse(v.overflowsVertically)
        assertEquals(0.0, v.panY, 1e-9)
    }

    @Test
    fun doubleTapStepsThroughTheContainLevel() {
        // A small diagram zooms in from where it rests: natural size, contain (2x), then twice that.
        val v = small()
        assertArrayEquals(doubleArrayOf(1.0, 2.0, 4.0), v.doubleTapLevels(), 0.0)
        assertEquals(4.0, v.doubleTapZoom(), 0.0) // rest -> zoomed
        v.zoomTo(v.doubleTapZoom(), 0.0, 0.0)
        assertEquals(1.0, v.doubleTapZoom(), 0.0) // zoomed -> the smallest
        v.zoomTo(v.doubleTapZoom(), 0.0, 0.0)
        assertEquals(2.0, v.doubleTapZoom(), 0.0) // natural -> contain
        // The zoomed level is at most maxScale.
        assertArrayEquals(doubleArrayOf(1.0, 2.0, 3.0), small(MermaidZoom.VIEWER.withMaxScale(3.0)).doubleTapLevels(), 0.0)
        // A large diagram: the contain level is the fit, so the levels are the readable fit's.
        assertArrayEquals(doubleArrayOf(0.2, 11.0 / 14.0, 22.0 / 14.0), wide(MermaidZoom.VIEWER).doubleTapLevels(), 1e-12)
        // In between, readable above contain: twice the larger of the two.
        val mid = DiagramViewport()
        mid.update(1000.0, 200.0, 2f, 1000, 400, 14.0, MermaidZoom.VIEWER, 20.0, 100.0)
        assertEquals(0.5, mid.baseZoom, 1e-12)
        assertArrayEquals(doubleArrayOf(0.5, 11.0 / 14.0, 22.0 / 14.0), mid.doubleTapLevels(), 1e-12)
    }

    @Test
    fun aNewFitToContainReturnsToItsRest() {
        val v = small(readable)
        v.zoomTo(3.0, 0.0, 0.0)
        assertTrue(v.isUserTransformed)
        v.update(100.0, 50.0, 2f, 400, 800, 14.0, MermaidZoom.VIEWER, 50.0, 25.0)
        assertFalse(v.isUserTransformed)
        assertEquals(2.0, v.zoom, 0.0)
    }

    @Test
    fun thePresets() {
        assertEquals(MermaidZoom(), MermaidZoom.INLINE)
        assertEquals(MermaidFit.CONTAIN, MermaidZoom.VIEWER.fit)
        assertEquals(MermaidZoom().withFit(MermaidFit.CONTAIN), MermaidZoom.VIEWER)
        assertEquals(MermaidGestures.PAN_AND_ZOOM, MermaidZoom.VIEWER.gestures)
        assertTrue(MermaidZoom.VIEWER.doubleTap)
        assertEquals(MermaidZoom(fit = MermaidFit.WIDTH, gestures = MermaidGestures.NONE, doubleTap = false), MermaidZoom.FIXED)
        assertEquals(2.0, MermaidZoom.CONTAIN_MAX_SCALE, 0.0)
        assertEquals("contain", MermaidFit.CONTAIN.id)
    }

    @Test
    fun withGesturesOffTheFitIsFixed() {
        val v = wide(MermaidZoom.FIXED)
        assertEquals(v.fitZoom, v.minZoom, 0.0)
        assertEquals(v.fitZoom, v.maxZoom, 0.0)
        v.zoomBy(2.0, 0.0, 0.0)
        assertEquals(v.fitZoom, v.zoom, 0.0)
    }

    @Test
    fun aNaNZoomOrPanDoesNothing() {
        val v = wide()
        val zoom = v.zoom
        val panX = v.panX
        assertFalse(v.zoomTo(Double.NaN, 0.0, 0.0))
        assertFalse(v.zoomTo(2.0, Double.NaN, 0.0))
        assertFalse(v.panTo(Double.NaN, 0.0))
        assertEquals(zoom, v.zoom, 0.0)
        assertEquals(panX, v.panX, 0.0)
        assertFalse(v.isUserTransformed)
        // An infinite zoom clamps to the largest.
        assertTrue(v.zoomTo(Double.POSITIVE_INFINITY, 0.0, 0.0))
        assertEquals(4.0, v.zoom, 0.0)
    }

    @Test
    fun theRangeFollowsTheGestures() {
        // Pan and zoom: from the whole diagram to the largest zoom.
        val zooms = wide()
        assertEquals(zooms.fitZoom, zooms.minZoom, 0.0)
        assertEquals(4.0, zooms.maxZoom, 0.0)
        // Pan only, or nothing: just the initial fit, so nothing zooms, but a wide diagram still pans.
        for (gestures in listOf(MermaidGestures.PAN, MermaidGestures.NONE)) {
            val v = wide(readable.withGestures(gestures))
            assertEquals("$gestures", v.baseZoom, v.minZoom, 0.0)
            assertEquals("$gestures", v.baseZoom, v.maxZoom, 0.0)
            assertFalse(v.zoomBy(2.0, 0.0, 0.0))
            assertFalse(v.zoomTo(0.1, 0.0, 0.0))
            assertEquals(v.baseZoom, v.zoom, 0.0)
            assertEquals(listOf(v.baseZoom), v.doubleTapLevels().toList())
            assertTrue(v.overflowsHorizontally)
            v.panBy(-100.0, 0.0)
            assertEquals(-100.0, v.panX, 1e-9)
        }
        // Double tap off narrows nothing: the range is the zoom's.
        val noDoubleTap = wide(readable.withDoubleTap(false))
        assertEquals(noDoubleTap.fitZoom, noDoubleTap.minZoom, 0.0)
        assertEquals(4.0, noDoubleTap.maxZoom, 0.0)
    }

    @Test
    fun narrowingTheGesturesReturnsToTheFitAndWideningThemKeepsTheTransform() {
        val v = wide()
        v.zoomTo(2.0, 200.0, 200.0)
        // Pan and zoom to pan: back at the initial fit.
        v.update(1000.0, 200.0, 2f, 400, 400, 14.0, readable.withGestures(MermaidGestures.PAN), 20.0, 100.0)
        assertFalse(v.isUserTransformed)
        assertEquals(v.baseZoom, v.zoom, 0.0)
        assertEquals(0.0, v.panX, 0.0)
        // A pan under pan only is kept when the gestures widen again.
        v.panBy(-120.0, 0.0)
        assertTrue(v.isUserTransformed)
        v.update(1000.0, 200.0, 2f, 400, 400, 14.0, readable, 20.0, 100.0)
        assertTrue(v.isUserTransformed)
        assertEquals(-120.0, v.panX, 1e-9)
        // Pan to nothing narrows too.
        v.update(1000.0, 200.0, 2f, 400, 400, 14.0, readable.withGestures(MermaidGestures.PAN), 20.0, 100.0)
        assertEquals(0.0, v.panX, 0.0)
        v.panBy(-120.0, 0.0)
        v.update(1000.0, 200.0, 2f, 400, 400, 14.0, readable.withGestures(MermaidGestures.NONE), 20.0, 100.0)
        assertFalse(v.isUserTransformed)
        assertEquals(0.0, v.panX, 0.0)
        // Double tap off is no narrowing: the zoom stays.
        v.update(1000.0, 200.0, 2f, 400, 400, 14.0, readable, 20.0, 100.0)
        v.zoomTo(2.0, 200.0, 200.0)
        v.update(1000.0, 200.0, 2f, 400, 400, 14.0, readable.withDoubleTap(false), 20.0, 100.0)
        assertTrue(v.isUserTransformed)
        assertEquals(2.0, v.zoom, 0.0)
    }

    @Test
    fun turningGesturesOffOrANewFitReturnsToTheInitialFit() {
        val v = wide()
        v.zoomTo(2.0, 200.0, 200.0)
        assertTrue(v.isUserTransformed)
        v.update(1000.0, 200.0, 2f, 400, 400, 14.0, readable.withGestures(MermaidGestures.NONE), 20.0, 100.0)
        assertFalse(v.isUserTransformed)
        assertEquals(v.baseZoom, v.zoom, 0.0)
        // Gestures back on: still at the initial fit.
        v.update(1000.0, 200.0, 2f, 400, 400, 14.0, readable, 20.0, 100.0)
        assertFalse(v.isUserTransformed)
        // A new fit, as on iOS.
        v.zoomTo(2.0, 200.0, 200.0)
        v.update(1000.0, 200.0, 2f, 400, 400, 14.0, width, 20.0, 100.0)
        assertFalse(v.isUserTransformed)
        assertEquals(0.2, v.zoom, 0.0)
        // Another option (the largest zoom) keeps the transform, clamped.
        v.zoomTo(3.0, 200.0, 200.0)
        v.update(1000.0, 200.0, 2f, 400, 400, 14.0, width.withMaxScale(2.0), 20.0, 100.0)
        assertTrue(v.isUserTransformed)
        assertEquals(2.0, v.zoom, 0.0)
    }

    @Test
    fun aNewBoxReplacesTheInitialFitUntilTheUserMovesIt() {
        val v = wide()
        v.update(1000.0, 200.0, 2f, 4000, 400, 14.0, readable, 20.0, 100.0)
        assertEquals(1.0, v.zoom, 0.0)
        v.update(1000.0, 200.0, 2f, 400, 400, 14.0, readable, 20.0, 100.0)
        v.zoomTo(2.0, 200.0, 200.0)
        val panned = v.panX
        // A streamed diagram that grows keeps the user's zoom and pan.
        v.update(1100.0, 200.0, 2f, 400, 400, 14.0, readable, 20.0, 100.0)
        assertEquals(2.0, v.zoom, 0.0)
        assertEquals(panned, v.panX, 0.0)
        v.reset()
        assertFalse(v.isUserTransformed)
        assertEquals(v.baseZoom, v.zoom, 0.0)
    }

    @Test
    fun dragsPickAnOwnerOnceTheyPassTheSlop() {
        val v = wide()
        assertEquals(DiagramViewport.Drag.UNDECIDED, v.dragOwner(5.0, 5.0, 8.0))
        assertEquals(DiagramViewport.Drag.HORIZONTAL, v.dragOwner(-20.0, 5.0, 8.0))
        // At the readable fit nothing overflows vertically: the list scrolls.
        assertEquals(DiagramViewport.Drag.PARENT, v.dragOwner(2.0, -20.0, 8.0))
        // Zoomed in, the view pans vertically until the edge in that direction.
        v.zoomTo(2.0, 0.0, 0.0)
        assertEquals(DiagramViewport.Drag.VERTICAL, v.dragOwner(2.0, -20.0, 8.0))
        assertEquals(DiagramViewport.Drag.PARENT, v.dragOwner(2.0, 20.0, 8.0)) // already at the top
        // Fit width: nothing overflows, every drag goes to the parent.
        val f = wide(width)
        assertEquals(DiagramViewport.Drag.PARENT, f.dragOwner(-20.0, 5.0, 8.0))
    }

    @Test
    fun revealPansTheLeastDistance() {
        val v = wide()
        assertFalse(v.reveal(10.0, 10.0, 20.0, 20.0))
        // A box off the right edge comes in against the right edge.
        assertTrue(v.reveal(800.0, 10.0, 40.0, 20.0))
        assertEquals(400.0, v.panX + 840.0 * v.scale, 1e-9)
    }

    private fun diagram(source: String): MermaidDiagram =
        (RenderPipeline.renderComplete(source, TestTextMeasurer(), MermaidStyle()) as RenderResult.Ready).diagram

    @Test
    fun aChartOpensWhereItStartsEvenInsideASubgraph() {
        val chain = "A[Start] --> B[Second step] --> C[Third step] --> D[Fourth step] --> E[Last step]"
        for (wrapped in listOf(false, true)) {
            fun open(direction: String): DiagramViewport {
                val body = if (wrapped) "  subgraph S[Everything]\n    $chain\n  end\n" else "  $chain\n"
                val d = diagram("flowchart $direction\n$body")
                if (wrapped) assertEquals(MermaidElementKind.CLUSTER, d.elements.first().kind)
                return DiagramViewport().apply { update(d, 2f, 400, 2000, 14.0, readable) }
            }
            val lr = open("LR")
            assertTrue(lr.overflowsHorizontally)
            assertEquals("LR, wrapped=$wrapped: opens at the left edge", 0.0, lr.panX, 0.0)
            val rl = open("RL")
            assertTrue(rl.overflowsHorizontally)
            assertEquals("RL, wrapped=$wrapped: opens at the right edge", 400.0 - rl.scaledWidth, rl.panX, 1e-9)
        }
    }

    @Test
    fun hitTestingFollowsZoomAndPan() {
        val d = diagram("flowchart LR\n  A[Start] --> B[Middle] --> C[End] --> D[Far away]\n")
        val v = DiagramViewport()
        v.update(d.width, d.height, 3f, 300, 600, 14.0, readable, 0.0, 0.0)
        v.zoomTo(2.5, 150.0, 100.0)
        v.panBy(-200.0, -40.0)
        val fit = v.fit()
        for (e in d.elements.filter { it.kind == MermaidElementKind.NODE }) {
            val x = fit.toViewX(e.bounds.left + e.bounds.width / 2)
            val y = fit.toViewY(e.bounds.top + e.bounds.height / 2)
            assertEquals(e.id, fit.hitTest(d, x, y, 0f)?.id)
        }
        // Tolerance is in screen dp: 12 dp outside node A's right... at 2.5x is 4.8 points.
        val a = d.elements.first { it.id == "node:A" }
        val justOutside = fit.toViewY(a.bounds.top) - 3f * 10f // 10 dp above A on screen (3 px per dp)
        val cx = fit.toViewX(a.bounds.left + a.bounds.width / 2)
        assertEquals("node:A", fit.hitTest(d, cx, justOutside, 12f)?.id)
        assertNull(fit.hitTest(d, cx, justOutside, 8f))
    }

    @Test
    fun accessibilityBoundsFollowTheTransform() {
        val d = diagram("flowchart LR\n  A[Start] --> B[Middle]\n")
        val v = DiagramViewport()
        v.update(d.width, d.height, 2f, 1000, 1000, 14.0, readable, 0.0, 0.0)
        val a = d.elements.first { it.id == "node:A" }
        val before = v.fit().viewBounds(a, 12f)
        v.zoomTo(2.0, 0.0, 0.0)
        v.panBy(-30.0, -10.0)
        val after = v.fit().viewBounds(a, 12f)
        assertEquals((before[2] - before[0]) * 2f, after[2] - after[0], 1e-3f)
        assertEquals(v.panX.toFloat() + (a.bounds.left * v.scale).toFloat(), after[0], 1e-3f)
        // A straight edge still gets 12 dp on screen across it, at any zoom.
        val edge = d.elements.first { it.kind == MermaidElementKind.EDGE }
        val b = v.fit().viewBounds(edge, 12f)
        assertTrue(b[3] - b[1] >= 12f * 2f - 1e-3f)
    }

    @Test
    fun accessibilityBoxesStayInsideTheViewAtAnyZoom() {
        // A long chain and a long diagonal edge back to its top: at 4x the edge is far bigger than the view.
        val chain = (0 until 40).joinToString("\n") { "  K$it --> K${it + 1}" }
        val d = diagram("flowchart TD\n  R --> C0\n  R --> C1\n  C0 --> K0\n$chain\n  C1 --> K40\n")
        val w = 1080
        val h = 1800
        val v = DiagramViewport()
        v.update(d.width, d.height, 2.625f, w, h, 14.0, readable, 0.0, 0.0)
        v.zoomTo(v.maxZoom, w / 2.0, h / 2.0)
        val fit = v.fit()
        val edge = d.elements.first { it.id.contains("C1") && it.id.contains("K40") }
        val raw = fit.viewBounds(edge, 12f)
        assertTrue("the raw box is taller than the view", raw[3] - raw[1] > 4f * h)
        for (e in d.elements) {
            val b = fit.accessibilityBox(e, 12f, w, h)
            assertTrue("$e: $b", b[0] in 0 until w && b[1] in 0 until h)
            assertTrue("$e", b[2] in b[0] + 1..w && b[3] in b[1] + 1..h)
        }
        // A visible element keeps its on-screen part; one panned out keeps a 1 px sliver at the nearest edge.
        assertArrayEquals(intArrayOf(raw[0].coerceAtLeast(0f).toInt(), 0, raw[2].coerceAtMost(w.toFloat()).toInt(), h), fit.accessibilityBox(edge, 12f, w, h))
        val top = d.elements.first { it.id == "node:R" }
        val rb = fit.viewBounds(top, 12f)
        assertTrue("R is above the view", rb[3] < 0f)
        val sliver = fit.accessibilityBox(top, 12f, w, h)
        assertEquals(0, sliver[1])
        assertEquals(1, sliver[3])
        assertArrayEquals(intArrayOf(0, 0, 1, 1), fit.accessibilityBox(top, 12f, 0, 0))
    }
}
