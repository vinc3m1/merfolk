@file:OptIn(MerfolkInternal::class)

package com.makeramen.merfolk.demo

import android.os.SystemClock
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onChild
import androidx.compose.ui.test.onNodeWithTag
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.makeramen.merfolk.android.MermaidDebug
import com.makeramen.merfolk.android.MermaidView
import com.makeramen.merfolk.core.MerfolkInternal
import com.makeramen.merfolk.core.MermaidAdaptation
import com.makeramen.merfolk.core.MermaidGestures
import com.makeramen.merfolk.core.MermaidState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// Thirty diagrams in a RecyclerView and in a LazyColumn, driven by real touch input: vertical drags
// scroll the list, horizontal drags and pinches stay in the diagram, and a zoomed diagram pans
// vertically until its edge, then hands the drag to the list. The compose rule reads the rows'
// semantics; it drives the frame clock too, so nothing here waits for the main looper to idle.
@RunWith(AndroidJUnit4::class)
class ListScrollTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val touch = Touch(instrumentation)
    private var scenario: ActivityScenario<ListActivity>? = null

    @After
    fun tearDown() {
        scenario?.close()
    }

    private fun launch(
        kind: ListActivity.Kind,
        gestures: MermaidGestures = MermaidGestures.PAN_AND_ZOOM,
        presses: ListActivity.Presses = ListActivity.Presses.NONE,
    ): ActivityScenario<ListActivity> =
        ActivityScenario.launch<ListActivity>(
            // As authored, so that the wide rows pan sideways.
            ListActivity.intent(ApplicationProvider.getApplicationContext(), kind, MermaidAdaptation.AS_AUTHORED, gestures, presses),
        ).also { scenario = it }

    private fun <T> onMain(block: () -> T): T {
        var result: T? = null
        instrumentation.runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    private fun waitFor(what: String, timeoutMs: Long = 15_000, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < end) {
            if (onMain(condition)) return
            Thread.sleep(20)
        }
        fail("timed out waiting for $what")
    }

    /** Waits until no render has run for a while, so the counters only move because of the test. */
    private fun waitStable() {
        var last = MermaidDebug.sceneBuilds
        var still = 0
        while (still < 10) {
            Thread.sleep(60)
            val now = MermaidDebug.sceneBuilds
            if (now == last) still++ else still = 0
            last = now
        }
    }

    // RecyclerView of MermaidViews.

    private fun recyclerAndRow(s: ActivityScenario<ListActivity>, id: String): Pair<RecyclerView, MermaidView> {
        var list: RecyclerView? = null
        s.onActivity { list = it.recycler }
        val rv = list!!
        var row: MermaidView? = null
        waitFor("row $id") {
            row = rv.findViewWithTag(ListActivity.rowTag(id))
            row != null && row!!.state is MermaidState.Ready && row!!.isLaidOut
        }
        waitStable()
        return rv to row!!
    }

    private fun centreOnScreen(v: android.view.View): FloatArray = onMain {
        val p = IntArray(2).also { v.getLocationOnScreen(it) }
        floatArrayOf(p[0] + v.width / 2f, p[1] + v.height / 2f)
    }

    @Test
    fun recyclerViewVerticalDragOnADiagramScrollsTheList() {
        val (list, row) = recyclerAndRow(launch(ListActivity.Kind.RecyclerView), "row2")
        val offset = onMain { list.computeVerticalScrollOffset() }
        val pan = onMain { row.diagramFit()!!.let { it.offsetX to it.offsetY } }
        val c = centreOnScreen(row)
        touch.swipe(c[0], c[1], c[0] + 10f, c[1] - 600f, hold = true)
        Thread.sleep(300)
        val moved = onMain { list.computeVerticalScrollOffset() } - offset
        assertTrue("list scrolled by $moved", moved > 400)
        assertEquals(pan, onMain { row.diagramFit()!!.let { it.offsetX to it.offsetY } })
    }

    @Test
    fun recyclerViewHorizontalDragAndPinchStayInTheDiagram() {
        val (list, row) = recyclerAndRow(launch(ListActivity.Kind.RecyclerView), "row2")
        val offset = onMain { list.computeVerticalScrollOffset() }
        val builds = MermaidDebug.sceneBuilds
        val height = onMain { row.height }
        val c = centreOnScreen(row)
        // A slightly diagonal sideways drag pans the diagram; the list does not move.
        touch.swipe(c[0] + 300f, c[1], c[0] - 300f, c[1] + 40f, hold = true)
        Thread.sleep(300)
        assertTrue(onMain { row.diagramFit()!!.offsetX } < -200f)
        assertEquals(offset, onMain { list.computeVerticalScrollOffset() })
        // A pinch zooms the diagram, not the list.
        val zoom = onMain { row.scale }
        touch.pinch(c[0], c[1], 480f, 940f)
        Thread.sleep(300)
        assertTrue(onMain { row.scale } > zoom * 1.5)
        assertEquals(offset, onMain { list.computeVerticalScrollOffset() })
        assertEquals("scene builds", builds, MermaidDebug.sceneBuilds)
        assertEquals(height, onMain { row.height })
        // Zoomed in, a drag up pans the diagram to its bottom edge, then the list takes over.
        assertTrue(onMain { row.canScrollVertically(1) })
        val c2 = centreOnScreen(row)
        touch.swipe(c2[0], c2[1] + 200f, c2[0], c2[1] - 1200f, durationMs = 1200, steps = 60, hold = true)
        Thread.sleep(300)
        assertFalse(onMain { row.canScrollVertically(1) })
        // (The list scrolling brings new rows in, and those render: no scene-build check past here.)
        assertTrue("the list took the rest", onMain { list.computeVerticalScrollOffset() } > offset + 100)
    }

    @Test
    fun recyclerViewVerticalPinchFromCloseFingersZoomsTheDiagram() {
        val (list, row) = recyclerAndRow(launch(ListActivity.Kind.RecyclerView), "row2")
        val offset = onMain { list.computeVerticalScrollOffset() }
        val builds = MermaidDebug.sceneBuilds
        val zoom = onMain { row.scale }
        val c = centreOnScreen(row)
        // Fingers 120 px apart (well under the platform scale detector's ~27 mm), spread up and down.
        touch.pinch(c[0], c[1], 120f, 900f, vertical = true)
        Thread.sleep(300)
        assertEquals("the list stays put", offset, onMain { list.computeVerticalScrollOffset() })
        assertTrue("zoom $zoom -> ${onMain { row.scale }}", onMain { row.scale } > zoom * 2.0)
        assertEquals("scene builds", builds, MermaidDebug.sceneBuilds)
    }

    // The gestures (view API design, section 2.5). A drag mostly sideways but also up: with pan, the
    // diagram's from the start, so the list stays still; with none, the list scrolls with its upward
    // part, as for any row with nothing to drag.

    private fun panDrag(c: FloatArray) = touch.swipe(c[0] + 300f, c[1], c[0] - 300f, c[1] - 150f, hold = true)

    @Test
    fun recyclerViewWithPanOnlyASidewaysDragPansAWideDiagramAndTheListStaysStill() {
        // The regression test for the unreachable diagram: with zoom off, a wide diagram did not pan,
        // so its right part could not be seen at all.
        val (list, row) = recyclerAndRow(launch(ListActivity.Kind.RecyclerView, MermaidGestures.PAN), "row2")
        val offset = onMain { list.computeVerticalScrollOffset() }
        val builds = MermaidDebug.sceneBuilds
        val rest = onMain { row.scale }
        assertTrue("wider than the row", onMain { row.canScrollHorizontally(1) })
        val c = centreOnScreen(row)
        panDrag(c)
        Thread.sleep(300)
        assertTrue("panned: ${onMain { row.diagramFit()!!.offsetX }}", onMain { row.diagramFit()!!.offsetX } < -200f)
        assertEquals("the list stays still", offset, onMain { list.computeVerticalScrollOffset() })
        // A pinch zooms nothing, and the list still stays put.
        touch.pinch(c[0], c[1], 480f, 940f)
        Thread.sleep(300)
        assertEquals(rest, onMain { row.scale }, 0.0)
        assertEquals(offset, onMain { list.computeVerticalScrollOffset() })
        assertEquals("scene builds", builds, MermaidDebug.sceneBuilds)
        // A vertical drag scrolls the list, as with every gesture on.
        touch.swipe(c[0], c[1], c[0] + 10f, c[1] - 600f, hold = true)
        Thread.sleep(300)
        assertTrue(onMain { list.computeVerticalScrollOffset() } - offset > 400)
    }

    @Test
    fun recyclerViewWithNoGesturesTheDragScrollsTheList() {
        val (list, row) = recyclerAndRow(launch(ListActivity.Kind.RecyclerView, MermaidGestures.NONE), "row2")
        val offset = onMain { list.computeVerticalScrollOffset() }
        val pan = onMain { row.diagramFit()!!.let { it.offsetX to it.offsetY } }
        val c = centreOnScreen(row)
        panDrag(c)
        Thread.sleep(300)
        assertEquals("the diagram stays", pan, onMain { row.diagramFit()!!.let { it.offsetX to it.offsetY } })
        val moved = onMain { list.computeVerticalScrollOffset() } - offset
        assertTrue("the list scrolled by $moved", moved > 50)
        val c2 = centreOnScreen(row)
        touch.swipe(c2[0], c2[1], c2[0] + 10f, c2[1] - 600f, hold = true)
        Thread.sleep(300)
        assertTrue(onMain { list.computeVerticalScrollOffset() } - offset > moved + 400)
        assertEquals(pan, onMain { row.diagramFit()!!.let { it.offsetX to it.offsetY } })
    }

    @Test
    fun lazyColumnWithPanOnlyASidewaysDragPansAWideDiagramAndTheListStaysStill() {
        val s = launchLazy(MermaidGestures.PAN)
        val before = lazyPosition(s)
        val builds = MermaidDebug.sceneBuilds
        val b = lazyRowBounds("row2")
        val range = lazyScroll("row2", horizontal = true).second
        assertTrue(range > 0f)
        panDrag(floatArrayOf(b.centerX(), b.centerY()))
        compose.waitForIdle()
        assertTrue("panned: ${lazyScroll("row2", horizontal = true)}", lazyScroll("row2", horizontal = true).first > 200f)
        assertEquals("the list stays still", before, lazyPosition(s))
        touch.pinch(b.centerX(), b.centerY(), 480f, 940f)
        compose.waitForIdle()
        assertEquals("no zoom", range, lazyScroll("row2", horizontal = true).second, 0.5f)
        assertEquals(before, lazyPosition(s))
        assertEquals("scene builds", builds, MermaidDebug.sceneBuilds)
    }

    @Test
    fun lazyColumnWithNoGesturesTheDragScrollsTheList() {
        val s = launchLazy(MermaidGestures.NONE)
        val before = lazyPosition(s)
        val b = lazyRowBounds("row2")
        panDrag(floatArrayOf(b.centerX(), b.centerY()))
        compose.waitForIdle()
        assertTrue("list moved: $before -> ${lazyPosition(s)}", lazyPosition(s) != before)
        assertEquals("the diagram stays", 0f, lazyScroll("row2", horizontal = true).first)
    }

    // LazyColumn of Mermaid().

    private fun lazyRowBounds(id: String): android.graphics.RectF {
        val b = compose.onNodeWithTag(ListActivity.rowTag(id)).fetchSemanticsNode().boundsInWindow
        return android.graphics.RectF(b.left, b.top, b.right, b.bottom)
    }

    private fun lazyScroll(id: String, horizontal: Boolean): Pair<Float, Float> {
        // The row's tag is on the box that reads its width; the diagram's semantics are on its child.
        val config = compose.onNodeWithTag(ListActivity.rowTag(id)).onChild().fetchSemanticsNode().config
        val range = config[if (horizontal) SemanticsProperties.HorizontalScrollAxisRange else SemanticsProperties.VerticalScrollAxisRange]
        return range.value() to range.maxValue()
    }

    private fun lazyPosition(s: ActivityScenario<ListActivity>): Pair<Int, Int> {
        var result = 0 to 0
        s.onActivity { val st = it.lazyState!!; result = st.firstVisibleItemIndex to st.firstVisibleItemScrollOffset }
        return result
    }

    private fun launchLazy(
        gestures: MermaidGestures = MermaidGestures.PAN_AND_ZOOM,
        presses: ListActivity.Presses = ListActivity.Presses.NONE,
    ): ActivityScenario<ListActivity> {
        val s = launch(ListActivity.Kind.LazyColumn, gestures, presses)
        compose.waitUntil(15_000) {
            runCatching { lazyScroll("row2", horizontal = true).second > 0f }.getOrDefault(false)
        }
        waitStable()
        compose.waitForIdle()
        return s
    }

    @Test
    fun lazyColumnVerticalDragOnADiagramScrollsTheList() {
        val s = launchLazy()
        val before = lazyPosition(s)
        val pan = lazyScroll("row2", horizontal = true).first
        val b = lazyRowBounds("row2")
        touch.swipe(b.centerX(), b.centerY(), b.centerX() + 10f, b.centerY() - 600f, hold = true)
        compose.waitForIdle()
        val after = lazyPosition(s)
        assertTrue("list moved: $before -> $after", after != before)
        assertEquals(pan, lazyScroll("row2", horizontal = true).first)
    }

    @Test
    fun lazyColumnHorizontalDragAndPinchStayInTheDiagram() {
        val s = launchLazy()
        val before = lazyPosition(s)
        val builds = MermaidDebug.sceneBuilds
        val b = lazyRowBounds("row2")
        touch.swipe(b.centerX() + 300f, b.centerY(), b.centerX() - 300f, b.centerY() + 40f, hold = true)
        compose.waitForIdle()
        assertTrue(lazyScroll("row2", horizontal = true).first > 200f)
        assertEquals(before, lazyPosition(s))
        val range = lazyScroll("row2", horizontal = true).second
        touch.pinch(b.centerX(), b.centerY(), 480f, 940f)
        compose.waitForIdle()
        assertTrue(lazyScroll("row2", horizontal = true).second > range * 1.5f)
        assertEquals(before, lazyPosition(s))
        assertEquals("scene builds", builds, MermaidDebug.sceneBuilds)
        assertEquals(b.height(), lazyRowBounds("row2").height(), 0.5f)
        // Zoomed in, a drag up pans the diagram to its bottom edge, and nested scrolling hands the rest to the list.
        val vertical = lazyScroll("row2", horizontal = false)
        assertTrue(vertical.second > 0f && vertical.first < vertical.second)
        touch.swipe(b.centerX(), b.centerY() + 200f, b.centerX(), b.centerY() - 1200f, durationMs = 1200, steps = 60, hold = true)
        compose.waitForIdle()
        val v2 = lazyScroll("row2", horizontal = false)
        assertEquals(v2.second, v2.first, 1f)
        // (The list scrolling brings new rows in, and those render: no scene-build check past here.)
        assertTrue("the list took the rest", lazyPosition(s) != before)
    }

    @Test
    fun lazyColumnVerticalPinchFromCloseFingersZoomsTheDiagram() {
        val s = launchLazy()
        val before = lazyPosition(s)
        val builds = MermaidDebug.sceneBuilds
        val range = lazyScroll("row2", horizontal = true).second
        val b = lazyRowBounds("row2")
        touch.pinch(b.centerX(), b.centerY(), 120f, 900f, vertical = true)
        compose.waitForIdle()
        assertEquals("the list stays put", before, lazyPosition(s))
        assertTrue(lazyScroll("row2", horizontal = true).second > range * 2f)
        assertEquals("scene builds", builds, MermaidDebug.sceneBuilds)
    }

    // Long presses (view API design, section 3.1): once one has fired, the rest of the touch neither
    // pans the diagram nor scrolls the list, and a context menu registered on the list opens.

    /** Past the long-press timeout, with room for a busy emulator. */
    private val longPressMs = android.view.ViewConfiguration.getLongPressTimeout() + 400L

    private fun <T> read(s: ActivityScenario<ListActivity>, what: (ListActivity) -> T): T {
        var result: T? = null
        s.onActivity { result = what(it) }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    @Test
    fun recyclerViewALongPressThenADragNeitherPansNorScrollsTheList() {
        val s = launch(ListActivity.Kind.RecyclerView, presses = ListActivity.Presses.HANDLERS)
        val (list, row) = recyclerAndRow(s, "row2")
        val offset = onMain { list.computeVerticalScrollOffset() }
        val pan = onMain { row.diagramFit()!!.let { it.offsetX to it.offsetY } }
        assertTrue("wider than the row", onMain { row.canScrollHorizontally(1) })
        val c = centreOnScreen(row)
        // Held, then dragged sideways, and held, then dragged up: without the hold (below) the first
        // pans the diagram and the second scrolls the list.
        for ((dx, dy) in listOf(-300f to 0f, 0f to -600f)) {
            s.onActivity { it.lastLongPress = null }
            touch.holdThenDrag(c[0], c[1], dx = dx, dy = dy) { SystemClock.sleep(longPressMs) }
            Thread.sleep(300)
            assertTrue("long-pressed: ${read(s) { it.lastLongPress }}", read(s) { it.lastLongPress }?.startsWith("row2: ") == true)
            assertEquals("the list stays still after ($dx, $dy)", offset, onMain { list.computeVerticalScrollOffset() })
            assertEquals("the diagram stays after ($dx, $dy)", pan, onMain { row.diagramFit()!!.let { it.offsetX to it.offsetY } })
        }
        assertEquals("no tap", null, read(s) { it.lastTap ?: it.lastBackgroundTap })
        // The same drags with no hold: sideways pans the diagram, up scrolls the list.
        touch.swipe(c[0], c[1], c[0] - 300f, c[1], hold = true)
        Thread.sleep(300)
        assertTrue("panned", onMain { row.diagramFit()!!.offsetX } < pan.first - 100f)
        touch.swipe(c[0], c[1], c[0], c[1] - 600f, hold = true)
        Thread.sleep(300)
        assertTrue("the list scrolled", onMain { list.computeVerticalScrollOffset() } - offset > 300)
    }

    @Test
    fun recyclerViewAContextMenuRegisteredOnTheListOpensOnALongPress() {
        val s = launch(ListActivity.Kind.RecyclerView, presses = ListActivity.Presses.MENU)
        val (list, row) = recyclerAndRow(s, "row2")
        val offset = onMain { list.computeVerticalScrollOffset() }
        assertEquals(0, read(s) { it.contextMenus })
        val c = centreOnScreen(row)
        touch.holdThenDrag(c[0], c[1]) { SystemClock.sleep(longPressMs) }
        waitFor("the list's context menu") { read(s) { it.contextMenus } == 1 }
        // On screen, with the focus: the activity's window lost it.
        waitFor("the menu has the focus") { read(s) { !it.hasWindowFocus() } }
        instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        waitFor("the menu closed") { read(s) { it.hasWindowFocus() } }
        assertEquals(offset, onMain { list.computeVerticalScrollOffset() })
        assertEquals("no tap", null, read(s) { it.lastTap })
        // A quick tap is still a tap, and opens nothing.
        val element = onMain { row.diagram!!.elements.first() }
        val fit = onMain { row.diagramFit()!! }
        val p = IntArray(2).also { a -> onMain { row.getLocationOnScreen(a) } }
        val ex = p[0] + row.paddingLeft + fit.toViewX(element.bounds.left + element.bounds.width / 2)
        val ey = p[1] + row.paddingTop + fit.toViewY(element.bounds.top + element.bounds.height / 2)
        touch.tap(ex, ey)
        waitFor("the tap") { read(s) { it.lastTap } == "row2: ${element.id}" }
        assertEquals(1, read(s) { it.contextMenus })
    }

    @Test
    fun lazyColumnALongPressThenADragNeitherPansNorScrollsTheList() {
        val s = launchLazy(presses = ListActivity.Presses.HANDLERS)
        val before = lazyPosition(s)
        val pan = lazyScroll("row2", horizontal = true).first
        assertTrue("wider than the row", lazyScroll("row2", horizontal = true).second > 0f)
        val b = lazyRowBounds("row2")
        // Held, then dragged sideways, and held, then dragged up: without the hold (below) the first
        // pans the diagram and the second scrolls the list.
        for ((dx, dy) in listOf(-300f to 0f, 0f to -600f)) {
            s.onActivity { it.lastLongPress = null }
            touch.holdThenDrag(b.centerX(), b.centerY(), dx = dx, dy = dy) {
                compose.mainClock.advanceTimeBy(longPressMs)
                SystemClock.sleep(100)
            }
            compose.waitForIdle()
            assertTrue("long-pressed: ${read(s) { it.lastLongPress }}", read(s) { it.lastLongPress }?.startsWith("row2: ") == true)
            assertEquals("the list stays still after ($dx, $dy)", before, lazyPosition(s))
            assertEquals("the diagram stays after ($dx, $dy)", pan, lazyScroll("row2", horizontal = true).first)
        }
        assertEquals("no tap", null, read(s) { it.lastTap ?: it.lastBackgroundTap })
        // The same drags with no hold: sideways pans the diagram, up scrolls the list.
        touch.swipe(b.centerX(), b.centerY(), b.centerX() - 300f, b.centerY(), hold = true)
        compose.waitForIdle()
        assertTrue("panned", lazyScroll("row2", horizontal = true).first > pan + 100f)
        touch.swipe(b.centerX(), b.centerY(), b.centerX(), b.centerY() - 600f, hold = true)
        compose.waitForIdle()
        assertTrue("the list scrolled: $before -> ${lazyPosition(s)}", lazyPosition(s) != before)
    }
}
