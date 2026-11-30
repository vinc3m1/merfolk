@file:OptIn(MerfolkInternal::class)

package com.makeramen.merfolk.demo

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onChild
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.makeramen.merfolk.android.MermaidDebug
import com.makeramen.merfolk.compose.Mermaid
import com.makeramen.merfolk.core.MerfolkInternal
import com.makeramen.merfolk.core.MermaidAdaptation
import com.makeramen.merfolk.core.MermaidColorScheme
import com.makeramen.merfolk.core.MermaidGestures
import com.makeramen.merfolk.core.MermaidOptions
import com.makeramen.merfolk.core.MermaidPan
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.MermaidTapEvent
import com.makeramen.merfolk.core.MermaidZoom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// Pan and zoom on the Mermaid() composable: the readable fit, pan, pinch, double tap, taps and
// semantics under a transform, and zero re-layouts throughout.
@RunWith(AndroidJUnit4::class)
class MermaidComposeZoomTest {
    @get:Rule
    val rule = createComposeRule()

    private var state: MermaidState? = null
    private var tapped: MermaidTapEvent? = null
    private var zoom by mutableStateOf(MermaidZoom())
    private var source by mutableStateOf(Samples.all[1].source) // the wide left-to-right sample

    // The tag is on the box that reads the width; the diagram's semantics are on its child.
    private val diagramNode: SemanticsNodeInteraction get() = rule.onNodeWithTag("diagram").onChild()

    private fun setUp() {
        rule.setContent {
            Column(Modifier.padding(16.dp)) {
                Mermaid(
                    source = source,
                    style = MermaidStyle(colorScheme = MermaidColorScheme.LIGHT),
                    zoom = zoom,
                    // As authored, so that it is wider than a phone and pans.
                    options = MermaidOptions(MermaidAdaptation.AS_AUTHORED),
                    onTap = { tapped = it },
                    onStateChange = { state = it },
                    modifier = Modifier.fillMaxWidth().testTag("diagram"),
                )
            }
        }
        rule.waitUntil(30_000) { state is MermaidState.Ready }
        rule.waitForIdle()
    }

    private fun scrollX(): Float = diagramNode.fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange].value()

    private fun maxScrollX(): Float = diagramNode.fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange].maxValue()

    private fun widthOf(label: String): Float = rule.onNodeWithContentDescription(node(label)).fetchSemanticsNode().boundsInRoot.width

    /** True when the diagram on screen has the node [label]. */
    private fun shows(label: String): Boolean = runCatching { rule.onNodeWithContentDescription(node(label)).fetchSemanticsNode() }.isSuccess

    /** A node's semantics description: its label, then its role (Compose has no role description). */
    private fun node(label: String): String = "$label, node"

    /** The centre of an element's semantics box, in the diagram's own coordinates. */
    private fun centreOf(label: String): Offset {
        val box = rule.onNodeWithContentDescription(node(label)).fetchSemanticsNode().boundsInRoot
        val root = diagramNode.fetchSemanticsNode().boundsInRoot
        return Offset(box.center.x - root.left, box.center.y - root.top)
    }

    private fun pinchAbout(c: Offset) {
        diagramNode.performTouchInput {
            pinch(c - Offset(100f, 0f), c - Offset(250f, 0f), c + Offset(100f, 0f), c + Offset(250f, 0f))
        }
        rule.waitForIdle()
    }

    private fun counters(): List<Int> = listOf(MermaidDebug.sceneBuilds, diagramNode.fetchSemanticsNode().size.height)

    @Test
    fun theWideChartOpensReadableAndPansSideways() {
        setUp()
        val diagram = (state as MermaidState.Ready).diagram
        val node = diagramNode.fetchSemanticsNode()
        // Taller than fitting the width: the height follows the readable zoom, 11/14.
        val density = rule.density.density
        assertEquals(diagram.height * density * 11.0 / 14.0, node.size.height.toDouble(), 1.5)
        assertEquals(0f, scrollX())
        assertTrue(maxScrollX() > 0f)
        val before = counters()
        diagramNode.performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertTrue("panned: ${scrollX()}", scrollX() > 0f)
        assertEquals("scene builds, height", before, counters())
    }

    @Test
    fun pinchDoubleTapAndTapsUnderZoom() {
        setUp()
        val before = counters()
        // Pinch about Validate: it stays under the fingers and grows (semantics bounds follow).
        val validate = widthOf("Validate")
        val c = centreOf("Validate")
        pinchAbout(c)
        val zoomed = widthOf("Validate")
        assertTrue("$validate -> $zoomed", zoomed > validate * 2f)
        assertEquals(c.x, centreOf("Validate").x, 4f)
        assertEquals("scene builds, height", before, counters())
        // A double tap (back to the whole diagram from here) is not a tap.
        diagramNode.performTouchInput { doubleClick(c) }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        assertNull("a double tap is not a tap", tapped)
        assertEquals(0f, maxScrollX())
        // A tap where Validate is now hits it.
        val point = centreOf("Validate")
        diagramNode.performTouchInput { click(point) }
        rule.mainClock.advanceTimeBy(500)
        rule.waitUntil(5_000) { tapped != null }
        assertEquals("node:B", tapped?.id)
        assertEquals("scene builds, height", before, counters())
    }

    @Test
    fun zoomActionsAndScrollSemantics() {
        setUp()
        val before = counters()
        val actions = diagramNode.fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(listOf("Zoom in", "Zoom out"), actions.map { it.label })
        val validate = widthOf("Validate")
        rule.runOnIdle { actions.first { it.label == "Zoom in" }.action() }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        assertEquals(validate * 1.5f, widthOf("Validate"), 3f)
        // Scrolling forward pans to the right.
        val scroll = diagramNode.fetchSemanticsNode().config[SemanticsActions.ScrollBy]
        rule.runOnIdle { scroll.action!!.invoke(200f, 0f) }
        rule.waitForIdle()
        assertTrue(scrollX() > 0f)
        assertEquals("scene builds, height", before, counters())
    }

    @Test
    fun withGesturesOffTheWholeDiagramShowsAndATapIsImmediate() {
        setUp()
        rule.runOnIdle { zoom = MermaidZoom.FIXED }
        rule.waitForIdle()
        // No pan (the whole diagram shows: nothing to scroll), no zoom actions.
        val config = diagramNode.fetchSemanticsNode().config
        assertEquals(0f, config[SemanticsProperties.HorizontalScrollAxisRange].maxValue())
        assertNull(config.getOrNull(SemanticsActions.CustomActions))
        val box = rule.onNodeWithContentDescription(node("Request")).fetchSemanticsNode().boundsInRoot
        val root = diagramNode.fetchSemanticsNode().boundsInRoot
        diagramNode.performTouchInput { click(Offset(box.center.x - root.left, box.center.y - root.top)) }
        rule.runOnIdle { assertEquals("node:A", tapped?.id) }
    }

    @Test
    fun withPanOnlyASwipePansAndNothingZooms() {
        zoom = MermaidZoom.INLINE.withGestures(MermaidGestures.PAN)
        setUp()
        val before = counters()
        val range = maxScrollX()
        diagramNode.performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertTrue("panned: ${scrollX()}", scrollX() > 0f)
        // A pinch, a double tap and the zoom actions do nothing: the diagram keeps its size, so its
        // scroll range stays.
        val middle = Offset(diagramNode.fetchSemanticsNode().size.width / 2f, diagramNode.fetchSemanticsNode().size.height / 2f)
        pinchAbout(middle)
        assertEquals(range, maxScrollX(), 0.5f)
        diagramNode.performTouchInput { doubleClick(middle) }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        assertEquals(range, maxScrollX(), 0.5f)
        assertNull(diagramNode.fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions))
        assertEquals("scene builds, height", before, counters())
    }

    private fun scrollY(): Float = diagramNode.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()

    /**
     * Two fingers 200 px apart side by side, the first at [start] (in the diagram's own coordinates),
     * the second landing [lagMs] after it, while the first holds still or, when [firstMoves], is
     * already moving at the drag's speed; then both dragged by [by] over 400 ms and lifted.
     */
    private fun twoFingerDrag(start: Offset, by: Offset, lagMs: Long, firstMoves: Boolean = false) {
        diagramNode.performTouchInput {
            val perMs = by / 400f
            down(0, start)
            var first = start
            var t = 0L
            while (t < lagMs) {
                val step = minOf(10L, lagMs - t)
                t += step
                if (firstMoves) first = start + perMs * t.toFloat()
                moveTo(0, first, delayMillis = step)
            }
            val gap = Offset(200f, 0f)
            down(1, first + gap)
            for (i in 1..20) {
                updatePointerTo(0, first + by * (i / 20f))
                updatePointerTo(1, first + gap + by * (i / 20f))
                move(delayMillis = 20)
            }
            up(1)
            up(0)
        }
        rule.waitForIdle()
    }

    @Test
    fun withTheTwoFingerPanOneFingerNeverPansAndTwoFingersPanAndPinch() {
        zoom = MermaidZoom.INLINE.withPan(MermaidPan.TWO_FINGERS)
        setUp()
        val before = counters()
        val size = diagramNode.fetchSemanticsNode().size
        val middle = Offset(size.width / 2f, size.height / 2f)
        // A pinch zooms, so the wide diagram overflows both ways.
        val range = maxScrollX()
        pinchAbout(middle)
        assertTrue("pinched: $range -> ${maxScrollX()}", maxScrollX() > range * 1.5f)
        // One finger, every way: the diagram stays.
        val scroll = scrollX() to scrollY()
        diagramNode.performTouchInput { swipeLeft() }
        diagramNode.performTouchInput { swipeRight() }
        diagramNode.performTouchInput { swipeUp() }
        diagramNode.performTouchInput { swipeDown() }
        rule.waitForIdle()
        assertEquals("one finger never pans", scroll, scrollX() to scrollY())
        // Two fingers pan, the second landing with the first or 50 or 100 ms after it, the first still or moving.
        for (firstMoves in listOf(false, true)) {
            for (lag in listOf(0L, 50L, 100L)) {
                for (by in listOf(Offset(-150f, -40f), Offset(150f, 40f))) {
                    val x = scrollX()
                    val y = scrollY()
                    twoFingerDrag(middle - Offset(100f, 0f), by, lag, firstMoves)
                    // Fingers moving left show more to the right: the scroll position grows.
                    val where = "by $by, second finger $lag ms later, first ${if (firstMoves) "moving" else "still"}"
                    assertEquals(where, x - by.x, scrollX(), 3f)
                    assertEquals(where, y - by.y, scrollY(), 3f)
                }
            }
        }
        assertEquals("scene builds, height", before, counters())
        // The screen reader still scrolls, and the zoom actions are still there.
        val x = scrollX()
        val scrollBy = diagramNode.fetchSemanticsNode().config[SemanticsActions.ScrollBy]
        rule.runOnIdle { scrollBy.action!!.invoke(100f, 0f) }
        rule.waitForIdle()
        assertEquals(x + 100f, scrollX(), 1f)
        assertEquals(listOf("Zoom in", "Zoom out"), diagramNode.fetchSemanticsNode().config[SemanticsActions.CustomActions].map { it.label })
        // With pan only, two fingers still pan, and a pinch zooms nothing.
        rule.runOnIdle { zoom = zoom.withGestures(MermaidGestures.PAN) }
        rule.waitForIdle()
        val rest = maxScrollX()
        val x0 = scrollX()
        twoFingerDrag(middle - Offset(100f, 0f), Offset(-150f, 0f), 0L)
        assertEquals(x0 + 150f, scrollX(), 3f)
        pinchAbout(middle)
        assertEquals("no zoom", rest, maxScrollX(), 0.5f)
    }

    @Test
    fun withNoGesturesASwipeDoesNotPanButTheScreenReaderDoes() {
        zoom = MermaidZoom.INLINE.withGestures(MermaidGestures.NONE)
        setUp()
        assertTrue(maxScrollX() > 0f)
        diagramNode.performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertEquals(0f, scrollX())
        val scroll = diagramNode.fetchSemanticsNode().config[SemanticsActions.ScrollBy]
        rule.runOnIdle { scroll.action!!.invoke(200f, 0f) }
        rule.waitForIdle()
        assertTrue("the screen reader pans: ${scrollX()}", scrollX() > 0f)
        assertNull(diagramNode.fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions))
    }

    @Test
    fun aNewSourceResetsTheZoomAndPinchStillWorks() {
        source = Samples.all[1].source + "\n  A --> Z[Zed]"
        setUp()
        val validate = widthOf("Validate")
        pinchAbout(centreOf("Validate"))
        assertTrue(widthOf("Validate") > validate * 2f)
        // A different chart (not a continuation) starts again from its own fit, once it is drawn (from
        // the caches only after another test drew it)...
        rule.runOnIdle { source = Samples.all[1].source }
        rule.waitUntil(10_000) { !shows("Zed") && shows("Validate") }
        rule.waitForIdle()
        assertEquals(validate, widthOf("Validate"), 1f)
        // ...and the gestures drive the new transform, not the one before the reset.
        val before = counters()
        pinchAbout(centreOf("Validate"))
        assertTrue("pinch after a reset: $validate -> ${widthOf("Validate")}", widthOf("Validate") > validate * 2f)
        assertEquals("scene builds, height", before, counters())
        diagramNode.performTouchInput { doubleClick(centreOf("Validate")) }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        assertEquals(0f, maxScrollX())
    }

    @Test
    fun zoomingALargeChartToTheMaximumKeepsEverySemanticsBoxInsideTheView() {
        // A fan of 60 nodes, a 55-node chain and an edge from the far end of the fan to the chain's
        // end: at 4x that edge is tens of thousands of pixels each way.
        val fan = (0 until 60).joinToString("\n") { "  R --> C$it" }
        val chain = (0 until 54).joinToString("\n") { "  K$it --> K${it + 1}" }
        source = "flowchart TD\n$fan\n  C0 --> K0\n$chain\n  C59 --> K54\n"
        setUp()
        val actions = diagramNode.fetchSemanticsNode().config[SemanticsActions.CustomActions]
        val zoomIn = actions.first { it.label == "Zoom in" }
        assertEquals(4.0, MermaidZoom().maxScale, 0.0)
        repeat(6) {
            rule.runOnIdle { zoomIn.action() }
            rule.mainClock.advanceTimeBy(1_000)
            rule.waitForIdle()
        }
        val root = diagramNode.fetchSemanticsNode().boundsInRoot
        for (child in diagramNode.fetchSemanticsNode().children) {
            val b = child.boundsInRoot
            assertTrue("$b inside $root", b.left >= root.left - 0.5f && b.right <= root.right + 0.5f)
            assertTrue("$b inside $root", b.top >= root.top - 0.5f && b.bottom <= root.bottom + 0.5f)
        }
        // Before the boxes were clipped, measuring this one threw (Constraints cannot hold its size).
        val edge = (state as MermaidState.Ready).diagram.elements.first { it.id.startsWith("edge:C59->K54") }
        assertTrue(rule.onNodeWithContentDescription("${edge.label}, connection").fetchSemanticsNode().boundsInRoot.width > 0f)
    }
}
