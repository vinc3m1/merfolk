@file:OptIn(MerfolkInternal::class)

package com.makeramen.merfolk.demo

import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onChild
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.makeramen.merfolk.android.MermaidView
import com.makeramen.merfolk.core.MerfolkInternal
import com.makeramen.merfolk.core.MermaidState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.max
import kotlin.math.min

// The demo's list screens open a diagram full screen when its empty space is tapped (view API
// design, section 3.5), as a host writes it, driven by real touches: a tap on a row's empty space
// opens the viewer, a pinch there zooms it, its close button closes it, and the row then has the
// viewer's zoom. The RecyclerView's MermaidViews open MermaidViewerDialog; the LazyColumn's
// Mermaid() rows open MermaidViewer in a Compose Dialog.
@RunWith(AndroidJUnit4::class)
class ViewerTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val touch = Touch(instrumentation)
    private var scenario: ActivityScenario<ListActivity>? = null
    private val density = instrumentation.targetContext.resources.displayMetrics.density

    @After
    fun tearDown() {
        scenario?.close()
    }

    private fun launch(kind: ListActivity.Kind): ActivityScenario<ListActivity> =
        ActivityScenario.launch<ListActivity>(ListActivity.intent(ApplicationProvider.getApplicationContext(), kind)).also { scenario = it }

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

    /**
     * A point in [area] (screen pixels) at least 24 dp from every box in [boxes]: empty space, past the
     * 12 dp tap tolerance with room to spare.
     */
    private fun emptySpace(area: RectF, boxes: List<RectF>): FloatArray {
        val clearance = 24 * density
        val step = 8 * density
        var best: FloatArray? = null
        var bestDistance = 0f
        var y = area.top + step
        while (y < area.bottom - step) {
            var x = area.left + step
            while (x < area.right - step) {
                var nearest = Float.MAX_VALUE
                for (b in boxes) {
                    val dx = max(0f, max(b.left - x, x - b.right))
                    val dy = max(0f, max(b.top - y, y - b.bottom))
                    nearest = min(nearest, kotlin.math.sqrt(dx * dx + dy * dy))
                }
                if (nearest > bestDistance) {
                    bestDistance = nearest
                    best = floatArrayOf(x, y)
                }
                x += step
            }
            y += step
        }
        assertTrue("empty space $bestDistance px from the nearest element, in $area", best != null && bestDistance >= clearance)
        return best!!
    }

    private fun screenRect(v: View): RectF = onMain {
        val p = IntArray(2).also { v.getLocationOnScreen(it) }
        RectF(p[0].toFloat(), p[1].toFloat(), (p[0] + v.width).toFloat(), (p[1] + v.height).toFloat())
    }

    @Test
    fun recyclerViewATapOnEmptySpaceOpensTheViewerAndClosingHandsItsZoomToTheRow() {
        val s = launch(ListActivity.Kind.RecyclerView)
        lateinit var activity: ListActivity
        s.onActivity { activity = it }
        var row: MermaidView? = null
        waitFor("row1") {
            row = activity.recycler!!.findViewWithTag(ListActivity.rowTag("row1"))
            row != null && row!!.state is MermaidState.Ready && row!!.isLaidOut && row!!.diagramFit() != null
        }
        val view = row!!
        assertTrue("the row starts at its fit", !onMain { view.isTransformed })
        // The elements' boxes on screen.
        val area = screenRect(view)
        val boxes = onMain {
            val fit = view.diagramFit()!!
            view.diagram!!.elements.map { e ->
                RectF(
                    area.left + view.paddingLeft + fit.toViewX(e.bounds.left), area.top + view.paddingTop + fit.toViewY(e.bounds.top),
                    area.left + view.paddingLeft + fit.toViewX(e.bounds.right), area.top + view.paddingTop + fit.toViewY(e.bounds.bottom),
                )
            }
        }
        val p = emptySpace(area, boxes)
        touch.tap(p[0], p[1])
        var dialog: com.makeramen.merfolk.android.MermaidViewerDialog? = null
        waitFor("the viewer") {
            dialog = activity.viewerDialog
            dialog?.isShowing == true
        }
        val viewer = dialog!!.viewer.mermaidView
        waitFor("the viewer laid out") { viewer.diagramFit() != null && viewer.isLaidOut && viewer.height > 0 }
        Thread.sleep(300)
        assertEquals("no render", 0, onMain { viewer.renderCount })
        val before = onMain { viewer.scale }
        val c = screenRect(viewer)
        touch.pinch(c.centerX(), c.centerY(), 200f, 500f)
        waitFor("the pinch zoomed the viewer") { viewer.scale > before * 1.5 }
        Thread.sleep(300)
        val zoomed = onMain { viewer.scale }
        // Its close button, by a real tap.
        val found = ArrayList<View>()
        onMain { dialog!!.viewer.findViewsWithText(found, "Close", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION) }
        val close = screenRect(found.single())
        touch.tap(close.centerX(), close.centerY())
        waitFor("the viewer closed") { dialog?.isShowing == false }
        waitFor("the row has the viewer's zoom: ${view.scale} for $zoomed") { kotlin.math.abs(view.scale - zoomed) < 1e-6 }
        assertTrue(onMain { view.isTransformed })
    }

    @Test
    fun lazyColumnATapOnEmptySpaceOpensTheViewerAndClosingHandsItsZoomToTheRow() {
        val s = launch(ListActivity.Kind.LazyColumn)
        lateinit var activity: ListActivity
        s.onActivity { activity = it }
        compose.waitUntil(15_000) {
            runCatching { compose.onNodeWithTag(ListActivity.rowTag("row1")).onChild().fetchSemanticsNode().children.isNotEmpty() }.getOrDefault(false)
        }
        compose.waitForIdle()
        val row = onMain { activity.lazyViewports.getValue("row1") }
        assertTrue("the row starts at its fit", !row.isTransformed)
        val node = compose.onNodeWithTag(ListActivity.rowTag("row1")).onChild().fetchSemanticsNode()
        val b = node.boundsInWindow
        val area = RectF(b.left, b.top, b.right, b.bottom)
        val boxes = node.children.map { RectF(it.boundsInWindow.left, it.boundsInWindow.top, it.boundsInWindow.right, it.boundsInWindow.bottom) }
        val p = emptySpace(area, boxes)
        touch.tap(p[0], p[1])
        compose.waitUntil(15_000) { activity.opened != null }
        val viewer = activity.opened!!.viewer
        compose.waitUntil(15_000) { runCatching { compose.onNodeWithTag(ListActivity.VIEWER_TAG).fetchSemanticsNode(); true }.getOrDefault(false) }
        compose.waitForIdle()
        val before = viewer.scale
        val v = compose.onNodeWithTag(ListActivity.VIEWER_TAG).fetchSemanticsNode().boundsInWindow
        touch.pinch(v.center.x, v.center.y, 200f, 500f)
        compose.waitForIdle()
        compose.waitUntil(5_000) { viewer.scale > before * 1.5 }
        val zoomed = viewer.scale
        val snapshot = viewer.snapshot
        assertNotNull(snapshot)
        compose.onNodeWithContentDescription("Close").performClick()
        compose.waitForIdle()
        compose.waitUntil(5_000) { activity.opened == null }
        compose.waitForIdle()
        assertEquals("the row has the viewer's zoom", zoomed, row.scale, 1e-6)
        assertTrue(row.isTransformed)
    }
}
