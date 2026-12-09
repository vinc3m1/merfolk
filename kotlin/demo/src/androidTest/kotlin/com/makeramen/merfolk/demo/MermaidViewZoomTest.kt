@file:OptIn(MerfolkInternal::class)

package com.makeramen.merfolk.demo

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.makeramen.merfolk.android.MermaidDebug
import com.makeramen.merfolk.android.MermaidView
import com.makeramen.merfolk.core.MerfolkInternal
import com.makeramen.merfolk.core.MermaidAdaptation
import com.makeramen.merfolk.core.MermaidElementKind
import com.makeramen.merfolk.core.MermaidOptions
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidTapEvent
import com.makeramen.merfolk.core.MermaidViewport
import com.makeramen.merfolk.core.MermaidZoom
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

// Pan and zoom on MermaidView with real touch input: the readable fit, pan, pinch, double tap, taps
// and accessibility under a transform, and zero re-layouts throughout.
@RunWith(AndroidJUnit4::class)
class MermaidViewZoomTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val touch = Touch(instrumentation)
    private var scenario: ActivityScenario<MainActivity>? = null

    @After
    fun tearDown() {
        scenario?.close()
    }

    private fun <T> onMain(block: () -> T): T {
        var result: T? = null
        instrumentation.runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    private fun waitFor(what: String, timeoutMs: Long = 10_000, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < end) {
            if (onMain(condition)) return
            Thread.sleep(20)
        }
        fail("timed out waiting for $what")
    }

    /** The demo with only the wide left-to-right sample, as a MermaidView. */
    private fun launchDemo(): ActivityScenario<MainActivity> {
        val intent = Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_VARIANT, Variant.View.name)
            .putExtra(MainActivity.EXTRA_DARK, false)
            .putExtra(MainActivity.EXTRA_ONLY, "lr")
            // As authored, so that it is wider than a phone and pans.
            .putExtra(MainActivity.EXTRA_ADAPTATION, MermaidAdaptation.AS_AUTHORED.id)
        return ActivityScenario.launch<MainActivity>(intent).also { scenario = it }
    }

    /** The demo with only the wide left-to-right sample, as a MermaidView, ready. */
    private fun launchWide(): MermaidView {
        val s = launchDemo()
        var view: MermaidView? = null
        waitFor("lr view") {
            s.onActivity { view = it.window.decorView.findViewWithTag(MainActivity.viewTag("lr")) }
            view != null
        }
        val v = view!!
        waitFor("lr ready") { v.state is MermaidState.Ready && v.width > 0 && v.isLaidOut }
        instrumentation.waitForIdleSync()
        return v
    }

    private fun screenOf(v: View): IntArray = onMain { IntArray(2).also { v.getLocationOnScreen(it) } }

    /** Counters that move only on a re-layout or a new render. */
    private fun counters(v: MermaidView): List<Int> = onMain { listOf(MermaidDebug.sceneBuilds, v.renderCount, v.height) }

    @Test
    fun theWideChartOpensReadableAndPansSideways() {
        val v = launchWide()
        val zoom = onMain { v.scale }
        // Body text 14 sp at 11/14: 11 sp on screen, not the ~6 sp of fitting the width.
        assertEquals(11.0 / 14.0, zoom, 1e-9)
        assertTrue(onMain { v.canScrollHorizontally(1) })
        assertFalse(onMain { v.canScrollHorizontally(-1) })
        assertFalse(onMain { v.canScrollVertically(1) })
        val before = counters(v)
        val origin = screenOf(v)
        val y = origin[1] + onMain { v.height } / 2f
        touch.swipe(origin[0] + onMain { v.width } * 0.8f, y, origin[0] + onMain { v.width } * 0.2f, y, hold = true)
        instrumentation.waitForIdleSync()
        val panned = onMain { v.diagramFit()!!.offsetX }
        assertTrue("panned left: $panned", panned < -100f)
        assertTrue(onMain { v.canScrollHorizontally(-1) })
        // The screen around it did not move, and nothing was laid out again.
        assertEquals(origin.toList(), screenOf(v).toList())
        assertEquals("scene builds, renders, height", before, counters(v))
        // A fling carries on after the finger lifts, and stops at the right edge.
        touch.swipe(origin[0] + onMain { v.width } * 0.9f, y, origin[0] + onMain { v.width } * 0.5f, y, durationMs = 60, steps = 4)
        waitFor("fling to the right edge") { !v.canScrollHorizontally(1) }
        assertEquals("scene builds, renders, height", before, counters(v))
    }

    @Test
    fun pinchZoomsAboutTheFingersAndTapsStillHit() {
        val v = launchWide()
        val before = counters(v)
        val zoom = onMain { v.scale }
        val origin = screenOf(v)
        val cx = origin[0] + onMain { v.width } / 2f
        val cy = origin[1] + onMain { v.height } / 2f
        // The zoom follows the span from the first move: twice as far apart, twice the zoom. Within 5 %:
        // a busy emulator's input resampling still lands the last move a few pixels past where the
        // fingers stopped (seen at +1.0 % on CI), and a zoom that ignored the fingers would be far off.
        touch.pinch(cx, cy, 500f, 1000f)
        instrumentation.waitForIdleSync()
        val zoomed = onMain { v.scale }
        assertEquals("zoomed in: $zoom -> $zoomed", zoom * 2.0, zoomed, zoom * 0.1)
        assertTrue(onMain { v.canScrollVertically(1) || v.canScrollVertically(-1) })
        assertEquals("scene builds, renders, height", before, counters(v))
        // A tap on a node now on screen still finds it.
        var tapped: MermaidTapEvent? = null
        onMain { v.onTap = { tapped = it } }
        val target = onMain {
            val fit = v.diagramFit()!!
            v.diagram!!.elements.filter { it.kind == MermaidElementKind.NODE }.map { e ->
                Triple(e, fit.toViewX(e.bounds.left + e.bounds.width / 2), fit.toViewY(e.bounds.top + e.bounds.height / 2))
            }.first { (_, x, y) -> x > 20 && x < v.width - 20 && y > 20 && y < v.height - 20 }
        }
        touch.tap(origin[0] + target.second, origin[1] + target.third)
        waitFor("tap under zoom") { tapped != null }
        assertEquals(target.first.id, tapped?.id)
        // Pinching in past the fit stops at the whole diagram.
        val zooms = ArrayList<Double>()
        repeat(4) {
            touch.pinch(cx, cy, 900f, 460f) // both fingers start on the view
            instrumentation.waitForIdleSync()
            Thread.sleep(400)
            zooms.add(onMain { v.scale })
        }
        assertFalse("zooms $zooms", onMain { v.canScrollHorizontally(1) || v.canScrollHorizontally(-1) })
        assertEquals("scene builds, renders, height", before, counters(v))
    }

    @Test
    fun doubleTapStepsThroughReadableZoomedAndFit() {
        val v = launchWide()
        val before = counters(v)
        var tapped: MermaidTapEvent? = null
        onMain { v.onTap = { tapped = it } }
        val readable = onMain { v.scale }
        val origin = screenOf(v)
        val x = origin[0] + onMain { v.width } / 2f
        val y = origin[1] + onMain { v.height } / 2f
        touch.doubleTap(x, y)
        waitFor("zoomed") { kotlin.math.abs(v.scale - readable * 2) < 1e-6 }
        Thread.sleep(400)
        touch.doubleTap(x, y)
        waitFor("whole diagram") { !v.canScrollHorizontally(1) && !v.canScrollHorizontally(-1) && v.scale < readable }
        Thread.sleep(400)
        touch.doubleTap(x, y)
        waitFor("readable again") { kotlin.math.abs(v.scale - readable) < 1e-6 }
        Thread.sleep(400)
        // A double tap is not a tap, and moved nothing but the transform.
        assertNull(onMain { tapped })
        assertEquals("scene builds, renders, height", before, counters(v))
    }

    @Test
    fun accessibilityBoundsFollowTheTransformAndZoomActionsWork() {
        val v = launchWide()
        val before = counters(v)
        fun bounds(id: Int): Rect = onMain {
            val node = v.accessibilityNodeProvider.createAccessibilityNodeInfo(id)!!
            Rect().also { @Suppress("DEPRECATION") node.getBoundsInParent(it) }
        }
        val first = bounds(0)
        val host = onMain { v.accessibilityNodeProvider.createAccessibilityNodeInfo(View.NO_ID)!! }
        assertTrue(host.isScrollable)
        val labels = host.actionList.mapNotNull { it.label?.toString() }
        assertTrue(labels.toString(), labels.containsAll(listOf("Zoom in", "Zoom out")))
        val zoomIn = host.actionList.first { it.label?.toString() == "Zoom in" }
        val zoom = onMain { v.scale }
        assertTrue(onMain { v.accessibilityNodeProvider.performAction(View.NO_ID, zoomIn.id, null) })
        waitFor("zoomed by the action") { kotlin.math.abs(v.scale - zoom * 1.5) < 1e-6 }
        val zoomedBounds = bounds(0)
        // Zoomed about the centre, the first node grows by 1.5 and its left part may leave the view:
        // the node's bounds are the part on screen.
        val raw = onMain { v.diagramFit()!!.viewBounds(v.diagram!!.elements[0], 12f) }
        assertEquals(first.width() * 1.5, (raw[2] - raw[0]).toDouble(), 3.0)
        val pad = onMain { v.paddingLeft }
        assertEquals(pad + raw[0].coerceAtLeast(0f).toInt(), zoomedBounds.left)
        assertEquals(pad + raw[2].toInt(), zoomedBounds.right)
        // Scrolling forward pans the diagram by most of a page; the first node's bounds move with it
        // until it leaves the view, where it keeps a sliver at the left edge so swiping still reaches it.
        val beforeScroll = onMain { v.diagramFit()!!.offsetX }
        assertTrue(onMain { v.accessibilityNodeProvider.performAction(View.NO_ID, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null) })
        val afterScroll = onMain { v.diagramFit()!!.offsetX }
        assertTrue("$beforeScroll -> $afterScroll", afterScroll < beforeScroll - onMain { v.width } / 2)
        val sliver = bounds(0)
        assertEquals(0, sliver.left)
        assertTrue(sliver.toString(), sliver.width() <= 1)
        assertTrue(onMain { v.accessibilityNodeProvider.performAction(View.NO_ID, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, null) })
        assertEquals(zoomedBounds, bounds(0))
        assertEquals("scene builds, renders, height", before, counters(v))
    }

    @Test
    fun withGesturesOffTheFitIsFixedAndATapFiresAtOnce() {
        val v = launchWide()
        onMain { v.zoom = MermaidZoom.FIXED }
        waitFor("fit width") { !v.canScrollHorizontally(1) && v.scale < 0.6 }
        var tapped: MermaidTapEvent? = null
        val p = onMain {
            v.onTap = { tapped = it }
            val a = v.diagram!!.elements.first { it.id == "node:A" }
            val fit = v.diagramFit()!!
            floatArrayOf(fit.toViewX(a.bounds.left + a.bounds.width / 2), fit.toViewY(a.bounds.top + a.bounds.height / 2))
        }
        onMain {
            val t = SystemClock.uptimeMillis()
            v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, p[0], p[1], 0))
            v.dispatchTouchEvent(MotionEvent.obtain(t, t + 40, MotionEvent.ACTION_UP, p[0], p[1], 0))
        }
        assertEquals("node:A", onMain { tapped?.id })
        val host = onMain { v.accessibilityNodeProvider.createAccessibilityNodeInfo(View.NO_ID)!! }
        assertFalse(host.actionList.any { it.label?.toString() == "Zoom in" })
    }

    @Test
    fun aNewSourceResetsTheZoomButStreamingKeepsIt() {
        val v = launchWide()
        val readable = onMain { v.scale }
        val origin = screenOf(v)
        touch.pinch(origin[0] + onMain { v.width } / 2f, origin[1] + onMain { v.height } / 2f, 500f, 900f)
        instrumentation.waitForIdleSync()
        val zoomed = onMain { v.scale }
        assertTrue(zoomed > readable)
        // More text after the same text (streaming) keeps the zoom.
        val grown = Samples.all[1].source + "\n  E --> F[More]"
        onMain { v.setSource(grown) }
        waitFor("grown diagram") { v.diagram?.elements?.any { it.id == "node:F" } == true }
        assertEquals(zoomed, onMain { v.scale }, 1e-9)
        // A different chart (a recycled list row) starts from its own fit.
        onMain { v.setSource(Samples.all[0].source) }
        waitFor("new diagram") { v.diagram?.elements?.any { it.label == "Rectangle" } == true }
        assertNotNull(onMain { v.diagramFit() })
        assertFalse(onMain { v.canScrollVertically(1) || v.canScrollVertically(-1) })
    }
    @Test
    fun zoomFromCodeReportsTheViewportAndResets() {
        val v = launchWide()
        val reported = ArrayList<MermaidViewport>()
        onMain { v.onViewportChange = { reported.add(it) } }
        val rest = onMain { v.scale }
        assertFalse(onMain { v.isTransformed })
        val before = counters(v)
        onMain { v.zoomTo(rest * 2) }
        assertEquals(rest * 2, onMain { v.scale }, 1e-9)
        assertTrue(onMain { v.isTransformed })
        waitFor("a settle") { reported.isNotEmpty() }
        val last = onMain { reported.last() }
        assertEquals(rest * 2, last.scale, 1e-9)
        assertTrue(last.isTransformed)
        assertFalse(last.isAtRest)
        assertTrue(last.visibleBounds.width > 0.0 && last.visibleBounds.width < v.diagram!!.width)
        // Clamped to the pinch range; NaN does nothing.
        onMain { v.zoomTo(1_000.0) }
        assertEquals(onMain { v.viewport!!.maxScale }, onMain { v.scale }, 1e-9)
        onMain { v.zoomTo(Double.NaN) }
        onMain { v.resetZoom(animated = true) }
        waitFor("back at rest") { !v.isTransformed && kotlin.math.abs(v.scale - rest) < 1e-9 }
        waitFor("the reset reported") { reported.last().isAtRest }
        // A view transform only.
        assertEquals(before, counters(v))
    }

    /**
     * A zoom asked while the view is still being sized ends where the same zoom asked at the final
     * size ends, about the centre of the view: asked before a rendered diagram (which comes at the
     * placeholder's height), right after setDiagram on a view sized for another diagram, and on
     * screen before the view grows to show the whole diagram at rest; a restore and then a zoom
     * before the diagram ends at the restored centre. Until the first gesture: after a drag a new size
     * keeps the reader's zoom and pan. The view used to keep the zoom and pan of the size it was asked
     * at: right after setDiagram the zoom ended centred on y 51.7 of the demo's diagram, against 131.5
     * asked at the final size. (Here a zoom asked before the diagram happens to be applied after the
     * layout pass for its height; Robolectric's ViewportSnapshotTest has it applied before.)
     */
    @Test
    fun aZoomAskedBeforeTheFinalSizeEndsWhereItWouldThere() {
        launchWide()
        var content: FrameLayout? = null
        scenario!!.onActivity { content = it.findViewById(android.R.id.content) }
        val lr = Samples.all.first { it.id == "lr" }.source
        // Not in the caches, so it renders.
        fun unique() = lr + "\n%% " + java.util.UUID.randomUUID()
        val wrap = FrameLayout.LayoutParams.WRAP_CONTENT

        /** A view of its own over the demo, [width] px wide (as wide as the window by default), as tall as its diagram. */
        fun add(width: Int = FrameLayout.LayoutParams.MATCH_PARENT, before: (MermaidView) -> Unit = {}): MermaidView = onMain {
            val v = MermaidView(content!!.context)
            v.options = MermaidOptions(MermaidAdaptation.AS_AUTHORED)
            v.setBackgroundColor(android.graphics.Color.WHITE)
            before(v)
            content!!.addView(v, FrameLayout.LayoutParams(width, wrap))
            v
        }

        fun settled(v: MermaidView) {
            waitFor("ready and laid out") { v.state is MermaidState.Ready && v.isLaidOut && !v.isLayoutRequested && v.diagramFit() != null }
            instrumentation.waitForIdleSync()
        }

        fun resize(v: MermaidView, width: Int) {
            onMain { v.layoutParams = v.layoutParams.also { it.width = width } }
            waitFor("resized") { v.width == width && !v.isLayoutRequested }
            instrumentation.waitForIdleSync()
        }

        /** The diagram point at the centre of the view, and the scale. */
        fun centre(v: MermaidView): DoubleArray = onMain {
            val fit = v.diagramFit()!!
            val w = v.width - v.paddingLeft - v.paddingRight
            val h = v.height - v.paddingTop - v.paddingBottom
            doubleArrayOf(fit.toDiagramX(w / 2f), fit.toDiagramY(h / 2f), v.scale)
        }

        fun remove(v: MermaidView) = onMain { content!!.removeView(v) }

        /** The same calls at the final size. */
        fun reference(width: Int, calls: (MermaidView) -> Unit): DoubleArray {
            val v = add(width) { it.setSource(unique()) }
            settled(v)
            onMain { calls(v) }
            instrumentation.waitForIdleSync()
            return centre(v).also { remove(v) }
        }

        fun check(what: String, expected: DoubleArray, v: MermaidView) {
            val got = centre(v)
            assertEquals("$what: scale", expected[2], got[2], 1e-9)
            assertEquals("$what: centre x", expected[0], got[0], 0.5)
            assertEquals("$what: centre y", expected[1], got[1], 0.5)
            remove(v)
        }

        val zoom: (MermaidView) -> Unit = { it.zoomTo(2.0) }
        val atRest = reference(FrameLayout.LayoutParams.MATCH_PARENT, zoom)

        // Before a rendered diagram, on a view in the window: the diagram comes at the placeholder's
        // height, then the view takes its own.
        val early = add()
        waitFor("laid out") { early.isLaidOut && !early.isLayoutRequested }
        onMain {
            early.zoomTo(2.0)
            early.setSource(unique())
        }
        settled(early)
        check("before the diagram", atRest, early)

        // Right after setDiagram, on a view sized for another diagram.
        val other = add { it.setSource(Samples.all.first { s -> s.id == "shapes" }.source + "\n%% " + java.util.UUID.randomUUID()) }
        settled(other)
        val source = add { it.setSource(unique()) }
        settled(source)
        val d = onMain { source.diagram!! }
        remove(source)
        onMain {
            other.setDiagram(d)
            other.zoomTo(2.0)
        }
        settled(other)
        check("right after setDiagram", atRest, other)

        // A restore and then a zoom, before the diagram: the restored centre at the new zoom.
        val snapshot = com.makeramen.merfolk.core.MermaidViewportSnapshot(1.5, d.width / 2.0, d.height / 2.0)
        val restoreThenZoom: (MermaidView) -> Unit = {
            it.restoreViewport(snapshot)
            it.zoomTo(2.0)
        }
        val restored = reference(FrameLayout.LayoutParams.MATCH_PARENT, restoreThenZoom)
        val early2 = add { restoreThenZoom(it); it.setSource(unique()) }
        settled(early2)
        check("a restore then a zoom before the diagram", restored, early2)

        // On screen, before the view grows wide enough to show the whole diagram at rest.
        val wide = kotlin.math.ceil((d.width + 40) * onMain { content!!.resources.displayMetrics.density }).toInt()
        val grown = reference(wide, zoom)
        val late = add { it.setSource(unique()) }
        settled(late)
        onMain { late.zoomTo(2.0) }
        resize(late, wide)
        check("before the view grows", grown, late)

        // A drag ends it: a new size keeps where the drag left the diagram.
        val dragged = add { it.setSource(unique()) }
        settled(dragged)
        onMain { dragged.zoomTo(2.0) }
        val origin = screenOf(dragged)
        val w = onMain { dragged.width }
        val y = origin[1] + onMain { dragged.height } / 2f
        touch.swipe(origin[0] + w * 0.7f, y, origin[0] + w * 0.4f, y, hold = true)
        instrumentation.waitForIdleSync()
        val pan = onMain { dragged.diagramFit()!!.offsetX }
        resize(dragged, w - 200)
        assertEquals(2.0, onMain { dragged.scale }, 1e-9)
        assertEquals("kept, not applied again", pan, onMain { dragged.diagramFit()!!.offsetX }, 0.5f)
        remove(dragged)
    }

    @Test
    fun theDefaultErrorMessageCanBeTurnedOff() {
        // A view of its own, with no earlier diagram to keep, in the demo's window so that it renders
        // the source itself: its parse is in the caches only after another test drew the demo's
        // broken sample, and a view out of a window does not render.
        val s = launchDemo()
        var view: MermaidView? = null
        s.onActivity {
            val v = MermaidView(it)
            v.options = MermaidOptions(MermaidAdaptation.AS_AUTHORED)
            v.setSource("venn-beta\n  set A")
            it.findViewById<FrameLayout>(android.R.id.content).addView(v, FrameLayout.LayoutParams(600, 200))
            view = v
        }
        val v = view!!
        waitFor("the failure") { v.state is MermaidState.Failed && v.isLaidOut }
        val (drawn, blank) = onMain {
            assertEquals(600 to 200, v.width to v.height)
            val withMessage = snapshot(v)
            v.showsErrorMessage = false
            withMessage to snapshot(v)
        }
        assertFalse("the message should be drawn, then not", drawn.sameAs(blank))
    }

    private fun snapshot(v: View): android.graphics.Bitmap {
        val b = android.graphics.Bitmap.createBitmap(v.width, v.height.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
        v.draw(android.graphics.Canvas(b))
        return b
    }
}
