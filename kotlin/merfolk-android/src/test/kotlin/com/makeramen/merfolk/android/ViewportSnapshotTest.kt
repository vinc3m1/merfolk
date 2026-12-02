package com.makeramen.merfolk.android

import android.app.Activity
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import com.makeramen.merfolk.core.MermaidAdaptation
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidOptions
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidViewportSnapshot
import com.makeramen.merfolk.core.MermaidZoom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.util.UUID
import kotlin.math.ceil

/**
 * MermaidView's viewport snapshot on Robolectric: one taken from a view and put back on another (as a
 * row hands its zoom to a viewer) gives the same scale and centre, through a Bundle too; a restore
 * waits for a diagram, is clamped, survives a new size until the next move, and is dropped when it is
 * invalid, with gestures off, or by new content. The same rules run on the iOS Simulator in
 * swift/Tests/MerfolkUIKitTests/ViewportStateTests.swift.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class ViewportSnapshotTest {
    private lateinit var activity: Activity
    private val looper get() = shadowOf(Looper.getMainLooper())

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    }

    /** A view in the activity, [width] px wide (as wide as it by default) and as tall as its diagram, laid out as authored. */
    private fun view(width: Int = ViewGroup.LayoutParams.MATCH_PARENT): MermaidView {
        val view = MermaidView(activity)
        view.options = MermaidOptions(MermaidAdaptation.AS_AUTHORED)
        activity.setContentView(view, ViewGroup.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT))
        looper.idle()
        return view
    }

    /** [view] made [width] px wide (still as tall as its diagram), and laid out again. */
    private fun resize(view: MermaidView, width: Int) {
        view.layoutParams = view.layoutParams.also { it.width = width }
        looper.idle()
    }

    private var downTime = 0L

    private fun send(view: MermaidView, action: Int, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) downTime = now
        val e = MotionEvent.obtain(downTime, now, action, x, y, 0)
        e.source = InputDevice.SOURCE_TOUCHSCREEN
        view.dispatchTouchEvent(e)
        e.recycle()
        looper.idleFor(Duration.ofMillis(16))
    }

    /** One finger dragged [dx] px sideways across the middle of [view], past the touch slop. */
    private fun drag(view: MermaidView, dx: Float) {
        val x = view.width / 2f
        val y = view.height / 2f
        send(view, MotionEvent.ACTION_DOWN, x, y)
        for (i in 1..4) send(view, MotionEvent.ACTION_MOVE, x + dx * i / 4, y)
        // Held still before lifting, so that no fling carries the diagram on; and any that does ends.
        repeat(8) { send(view, MotionEvent.ACTION_MOVE, x + dx, y) }
        send(view, MotionEvent.ACTION_UP, x + dx, y)
        looper.idleFor(Duration.ofSeconds(2))
    }

    private fun idleUntil(what: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + 20_000_000_000L
        while (!condition() && System.nanoTime() < deadline) {
            looper.idleFor(Duration.ofMillis(5))
            Thread.sleep(5)
        }
        looper.idle()
        assertTrue("timed out waiting for $what", condition())
    }

    private fun ready(view: MermaidView): MermaidDiagram {
        idleUntil("ready: ${view.state}") { view.state is MermaidState.Ready && view.height > 0 && view.diagramFit() != null }
        return view.diagram!!
    }

    /** The diagram point at the centre of the view now. */
    private fun centre(view: MermaidView): DoubleArray {
        val fit = view.diagramFit()!!
        val w = view.width - view.paddingLeft - view.paddingRight
        val h = view.height - view.paddingTop - view.paddingBottom
        return doubleArrayOf(fit.toDiagramX(w / 2f), fit.toDiagramY(h / 2f))
    }

    private fun unique(source: String): String = source + "\n%% ${UUID.randomUUID()}\n"

    /** Wider than the view as authored, so it opens at its readable fit, zooms and pans. */
    private val wide = "flowchart LR\n  A[One] --> B[Two] --> C[Three] --> D[Four] --> E[Five] --> F[Six] --> G[Seven]"

    private val small = "flowchart TD\n  A[Alpha] --> B[Beta]"

    /** The first view's zoom, zoomed in and panned along: its diagram, snapshot and centre. */
    private fun zoomedRow(): Triple<MermaidDiagram, MermaidViewportSnapshot, DoubleArray> {
        val row = view()
        row.setSource(unique(wide))
        val d = ready(row)
        assertNull("nothing to keep at the initial fit", row.viewportSnapshot)
        val renders = row.renderCount
        row.zoomTo(2.5)
        assertTrue(row.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
        looper.idle()
        val snapshot = row.viewportSnapshot!!
        assertEquals(2.5, snapshot.scale, 1e-9)
        val centre = centre(row)
        assertEquals(centre[0], snapshot.centerX, 0.5)
        assertEquals(centre[1], snapshot.centerY, 0.5)
        assertTrue("panned along", snapshot.centerX > d.width / 4)
        assertEquals("no re-layout", renders, row.renderCount)
        return Triple(d, snapshot, centre)
    }

    @Test
    fun aSnapshotFromOneViewGivesAnotherTheSameScaleAndCentre() {
        val (d, snapshot, centre) = zoomedRow()
        // Through a Bundle, as saved state keeps it.
        val kept = MermaidViewportSnapshot.fromBundle(snapshot.toBundle())
        assertEquals(snapshot, kept)
        // A viewer: a fresh view, the snapshot before the diagram (it waits), then the row's diagram.
        val viewer = view()
        viewer.restoreViewport(kept!!)
        assertEquals("waiting for a diagram", kept, viewer.viewportSnapshot)
        viewer.setDiagram(d)
        ready(viewer)
        assertEquals(2.5, viewer.scale, 1e-9)
        assertTrue(viewer.isTransformed)
        val back = centre(viewer)
        assertEquals(centre[0], back[0], 0.5)
        assertEquals(centre[1], back[1], 0.5)
        assertEquals(0, viewer.renderCount)
        // The same diagram again changes nothing.
        viewer.setDiagram(d)
        assertEquals(2.5, viewer.scale, 1e-9)
        // A view rendering the same source, the snapshot after its diagram: put back at once.
        val again = view()
        again.setSource(unique(wide))
        ready(again)
        again.restoreViewport(snapshot)
        assertEquals(2.5, again.scale, 1e-9)
        val third = centre(again)
        assertEquals(centre[0], third[0], 0.5)
        assertEquals(centre[1], third[1], 0.5)
    }

    @Test
    fun aRestoreRightAfterTheDiagramIsPutBackAgainAtTheViewsNewSize() {
        val (d, snapshot, centre) = zoomedRow()
        // A view laid out for another, smaller diagram: the snapshot lands at its old size, before the
        // new diagram's layout pass, and is put back again at the new size (no gesture came between).
        val viewer = view()
        viewer.setSource(unique(small))
        ready(viewer)
        val before = viewer.height
        viewer.setDiagram(d)
        viewer.restoreViewport(snapshot)
        looper.idle()
        assertTrue("a new size: $before to ${viewer.height}", viewer.height != before)
        assertEquals(2.5, viewer.scale, 1e-9)
        val back = centre(viewer)
        assertEquals(centre[0], back[0], 0.5)
        assertEquals(centre[1], back[1], 0.5)
        // After a move, a new size keeps the user's zoom and pan (clamped), not the snapshot's centre.
        assertTrue(viewer.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, null))
        assertTrue("moved", centre(viewer)[0] < centre[0] - 1)
        val pan = viewer.diagramFit()!!.offsetX
        viewer.setPadding(40, 0, 0, 0)
        looper.idle()
        assertEquals(2.5, viewer.scale, 1e-9)
        assertEquals(pan, viewer.diagramFit()!!.offsetX, 0.5f)
    }

    @Test
    fun restoringIsClampedAndResetClearsIt() {
        val view = view()
        view.setSource(unique(wide))
        ready(view)
        val base = view.scale
        val renders = view.renderCount
        view.restoreViewport(MermaidViewportSnapshot(40.0, -1000.0, -1000.0))
        assertEquals("clamped to the largest zoom", 4.0, view.scale, 1e-9)
        assertEquals("and to the edges", 0.0, view.viewport!!.visibleBounds.left, 1e-6)
        assertEquals(0.0, view.viewport!!.visibleBounds.top, 1e-6)
        assertTrue(view.isTransformed)
        view.resetZoom()
        assertEquals(base, view.scale, 1e-9)
        assertFalse(view.isTransformed)
        assertNull(view.viewportSnapshot)
        // An infinite scale is a valid ask: it clamps to the largest zoom.
        view.restoreViewport(MermaidViewportSnapshot(Double.POSITIVE_INFINITY, 10.0, 10.0))
        assertEquals(4.0, view.scale, 1e-9)
        view.resetZoom()
        // Gestures off: a snapshot does nothing.
        view.zoom = MermaidZoom.FIXED
        looper.idle()
        val fixed = view.scale
        view.restoreViewport(MermaidViewportSnapshot(2.0, 0.0, 0.0))
        looper.idle()
        assertEquals(fixed, view.scale, 1e-9)
        assertFalse(view.isTransformed)
        assertNull(view.viewportSnapshot)
        assertEquals("no re-layout", renders, view.renderCount)
    }

    @Test
    fun anInvalidSnapshotIsDropped() {
        val bad = listOf(
            MermaidViewportSnapshot(Double.NaN, 10.0, 10.0),
            MermaidViewportSnapshot(2.0, Double.NaN, 0.0),
            MermaidViewportSnapshot(2.0, 0.0, Double.POSITIVE_INFINITY),
            MermaidViewportSnapshot(0.0, 0.0, 0.0),
            MermaidViewportSnapshot(-1.0, 0.0, 0.0),
        )
        val view = view()
        view.setSource(unique(wide))
        ready(view)
        val base = view.scale
        val fit = view.diagramFit()!!
        for (snapshot in bad) {
            view.restoreViewport(snapshot)
            looper.idle()
            assertEquals("$snapshot", base, view.scale, 1e-9)
            assertEquals(fit.offsetX, view.diagramFit()!!.offsetX)
            assertFalse(view.isTransformed)
        }
        // Before a diagram: nothing waits, and an invalid one does not replace one that does.
        val early = view()
        early.restoreViewport(bad[0])
        assertNull(early.viewportSnapshot)
        val good = MermaidViewportSnapshot(2.0, 50.0, 20.0)
        early.restoreViewport(good)
        early.restoreViewport(bad[1])
        assertEquals(good, early.viewportSnapshot)
        early.setSource(unique(wide))
        ready(early)
        assertEquals(2.0, early.scale, 1e-9)
    }

    @Test
    fun aRestoreWaitsForADiagramAndNewContentDropsIt() {
        // A fresh view keeps a waiting restore through its first content, a source or a given diagram.
        val (d, snapshot, _) = zoomedRow()
        val first = view()
        first.restoreViewport(snapshot)
        first.setSource(unique(wide))
        ready(first)
        assertEquals(2.5, first.scale, 1e-9)
        // New content drops one that waits: a source that does not continue the last...
        val second = view()
        second.setSource(unique(small))
        second.restoreViewport(snapshot)
        assertNotNull("waiting", second.viewportSnapshot)
        second.setSource(unique(wide))
        ready(second)
        assertFalse(second.isTransformed)
        assertNull(second.viewportSnapshot)
        // ...and a given diagram after a source.
        val third = view()
        third.setSource(unique(small))
        third.restoreViewport(snapshot)
        third.setDiagram(d)
        ready(third)
        assertFalse(third.isTransformed)
        // A zoom waiting for a diagram gives way to a later restore, as on iOS.
        val fourth = view()
        fourth.zoomTo(3.0)
        fourth.restoreViewport(snapshot)
        fourth.setDiagram(d)
        ready(fourth)
        assertEquals(2.5, fourth.scale, 1e-9)
    }

    @Test
    fun theSavedStateKeepsAGivenDiagramsZoom() {
        val (d, snapshot, centre) = zoomedRow()
        val viewer = view()
        viewer.id = 4244
        viewer.setDiagram(d, "message-1")
        ready(viewer)
        viewer.restoreViewport(snapshot)
        val saved = android.util.SparseArray<android.os.Parcelable>()
        viewer.saveHierarchyState(saved)
        // Recreated: the host sets the same diagram and id again, then the state comes back.
        val again = view()
        again.id = 4244
        again.setDiagram(d, "message-1")
        again.restoreHierarchyState(saved)
        ready(again)
        looper.idle()
        assertEquals(2.5, again.scale, 1e-9)
        val back = centre(again)
        assertEquals(centre[0], back[0], 0.5)
        // Another message's id does not take it.
        val other = view()
        other.id = 4244
        other.setDiagram(d, "message-2")
        other.restoreHierarchyState(saved)
        ready(other)
        looper.idle()
        assertFalse(other.isTransformed)
    }

    /**
     * What waits for a diagram follows the views' one rule: a restore and then a zoom are applied in
     * that order, as on screen, and the snapshot says so (it gave the restore's own scale); a restore
     * replaces a zoom. The same test runs on iOS (ViewportStateTests) and for Compose (MermaidContentTest).
     */
    @Test
    fun aZoomAfterARestoreBeforeTheDiagramKeepsTheRestoredCentre() {
        val source = unique(wide)
        val snapshot = MermaidViewportSnapshot(1.5, 200.0, 20.0)
        val onScreen = view()
        onScreen.setSource(source)
        ready(onScreen)
        onScreen.restoreViewport(snapshot)
        onScreen.zoomTo(2.0)
        val expected = centre(onScreen)
        assertEquals(2.0, onScreen.scale, 1e-9)

        val early = view()
        early.restoreViewport(snapshot)
        early.zoomTo(2.0)
        assertEquals("the restore, at the zoom asked after it", MermaidViewportSnapshot(2.0, 200.0, 20.0), early.viewportSnapshot)
        early.setSource(source)
        ready(early)
        assertEquals(2.0, early.scale, 1e-9)
        val got = centre(early)
        assertEquals(expected[0], got[0], 0.5)
        assertEquals(expected[1], got[1], 0.5)
        // A restore after a zoom replaces it.
        val later = view()
        later.zoomTo(3.0)
        later.restoreViewport(snapshot)
        assertEquals(snapshot, later.viewportSnapshot)
    }

    /**
     * A reset before the diagram is laid out drops whatever waits, the restore as well as a zoom, as
     * iOS and Compose do: a viewer handed a row's zoom and reset before its first layout opens at the
     * initial fit.
     */
    @Test
    fun aResetBeforeTheDiagramDropsAWaitingRestore() {
        val (d, snapshot, _) = zoomedRow()
        val viewer = view()
        viewer.restoreViewport(snapshot)
        viewer.zoomTo(3.0)
        viewer.resetZoom()
        assertNull("nothing waits", viewer.viewportSnapshot)
        viewer.setDiagram(d)
        ready(viewer)
        looper.idle()
        assertFalse(viewer.isTransformed)
        // A restore asked after the reset still waits, and is put back.
        val again = view()
        again.resetZoom()
        again.restoreViewport(snapshot)
        assertEquals(snapshot, again.viewportSnapshot)
        again.setDiagram(d)
        ready(again)
        assertEquals(2.5, again.scale, 1e-9)
    }

    /**
     * A zoom or a restore asked while the view is still being sized ends where the same calls asked at
     * the final size end: until the first gesture each new size applies it again, a restore at its
     * centre and a zoom alone from the initial fit there, about the centre of the view. Asked before
     * the diagram (which then comes at the placeholder's height), right after [MermaidView.setDiagram]
     * on a view sized for another diagram, and on screen before the view grows to show the whole
     * diagram at rest. The view used to keep the zoom and pan of the size it was asked at, clamped: a
     * zoom to 2 asked before the diagram ended centred on y 23.5 of it, one right after setDiagram on
     * 11.25, against 28.5 asked at the final size. The same test runs on iOS (ViewportStateTests), and
     * on a device in the demo's MermaidViewZoomTest.
     */
    @Test
    fun aZoomOrRestoreAskedBeforeTheFinalSizeIsAppliedAtIt() {
        val source = unique(wide)
        val probe = view()
        probe.setSource(source)
        val d = ready(probe)
        // The diagram's centre, which no edge clamps at either scale at the final sizes.
        val snapshot = MermaidViewportSnapshot(1.5, d.width / 2.0, d.height / 2.0)
        val cases = listOf<Pair<String, (MermaidView) -> Unit>>(
            "a zoom" to { it.zoomTo(2.0) },
            "a restore" to { it.restoreViewport(snapshot) },
            "a restore, then a zoom" to {
                it.restoreViewport(snapshot)
                it.zoomTo(2.0)
            },
            // The corner, which the edges clamp at the restore's scale: the zoom goes about the
            // clamped centre, as on screen, not about the corner clamped at the zoom's scale.
            "a restore at a corner, then a zoom" to {
                it.restoreViewport(MermaidViewportSnapshot(1.5, 0.0, 0.0))
                it.zoomTo(3.0)
            },
        )
        val density = activity.resources.displayMetrics.density
        // As wide as the activity, where the readable fit shows the diagram's left part; and wide
        // enough to show the whole diagram at rest.
        val widths = listOf(ViewGroup.LayoutParams.MATCH_PARENT, ceil((d.width + 40) * density).toInt())
        for (width in widths) {
            for ((name, calls) in cases) {
                // The same calls at the final size.
                val reference = view(width)
                reference.setSource(source)
                ready(reference)
                calls(reference)
                looper.idle()
                val expected = centre(reference)
                val scale = reference.scale

                fun check(what: String, view: MermaidView) {
                    val got = centre(view)
                    val label = "$name $what, ${if (width < 0) "as wide as the screen" else "$width px wide"}"
                    assertEquals("$label: scale", scale, view.scale, 1e-9)
                    assertEquals("$label: centre x", expected[0], got[0], 0.5)
                    assertEquals("$label: centre y", expected[1], got[1], 0.5)
                    assertTrue(label, view.isTransformed)
                }

                // Before the diagram: it comes at the placeholder's height, then the view takes its own.
                // (The same diagram, not in the caches: rendered.)
                val early = view()
                calls(early)
                early.setSource(unique(wide))
                ready(early)
                resize(early, width)
                check("before the diagram", early)

                // Right after setDiagram, on a view still sized for another diagram.
                val given = view()
                given.setSource(unique(small))
                ready(given)
                given.setDiagram(d)
                calls(given)
                looper.idle()
                resize(given, width)
                check("right after setDiagram", given)

                // On screen, before the view grows.
                if (width > 0) {
                    val late = view()
                    late.setSource(source)
                    ready(late)
                    calls(late)
                    resize(late, width)
                    check("before the view grows", late)
                }
            }
        }
    }

    /**
     * The first gesture ends it: after a zoom from code, a drag or an accessibility zoom (a gesture,
     * as VoiceOver's is on iOS) leaves a zoom and pan that a new size keeps, clamped, and so does a zoom
     * from code asked after the drag. A reset from code goes back to the initial fit, which each new
     * size places again.
     */
    @Test
    fun aGestureEndsTheReapplying() {
        val source = unique(wide)
        val view = view()
        view.setSource(source)
        val d = ready(view)
        val narrower = view.width - 200

        // A zoom from code, then a drag: the new size keeps where the drag left it.
        view.zoomTo(2.0)
        drag(view, -200f)
        val dragged = view.diagramFit()!!.offsetX
        resize(view, narrower)
        assertEquals(2.0, view.scale, 1e-9)
        assertEquals("kept, not applied again", dragged, view.diagramFit()!!.offsetX, 0.5f)
        // A zoom from code after the drag is the reader's too.
        view.zoomTo(3.0)
        val zoomed = view.diagramFit()!!.offsetX
        resize(view, narrower - 100)
        assertEquals(3.0, view.scale, 1e-9)
        assertEquals("kept, not applied again", zoomed, view.diagramFit()!!.offsetX, 0.5f)

        // A reset from code: the initial fit at each new size, as a fresh view places it there.
        val wider = ceil((d.width + 40) * activity.resources.displayMetrics.density).toInt()
        view.resetZoom()
        resize(view, wider)
        assertFalse(view.isTransformed)
        val reset = view.diagramFit()!!
        val fresh = view(wider)
        fresh.setSource(source)
        ready(fresh)
        assertEquals(fresh.diagramFit()!!.zoom, reset.zoom, 1e-6f)
        assertEquals(fresh.diagramFit()!!.offsetX, reset.offsetX, 0.5f)
        assertEquals(fresh.diagramFit()!!.offsetY, reset.offsetY, 0.5f)

        // A zoom from code, then an accessibility zoom: a new size keeps the latter.
        val a11y = view()
        a11y.setSource(source)
        ready(a11y)
        a11y.zoomTo(2.0)
        val zoomIn = a11y.createAccessibilityNodeInfo().actionList.first { it.label == "Zoom in" }
        assertTrue(a11y.performAccessibilityAction(zoomIn.id, null))
        idleUntil("zoomed by the action") { kotlin.math.abs(a11y.scale - 3.0) < 1e-6 }
        val stepped = a11y.diagramFit()!!.offsetX
        resize(a11y, a11y.width - 200)
        assertEquals(3.0, a11y.scale, 1e-9)
        assertEquals("kept, not applied again", stepped, a11y.diagramFit()!!.offsetX, 0.5f)
    }

    /** A reused row whose new content rests where the last one did still reports where it rests. */
    @Test
    fun newContentReportsItsViewportEvenWhereTheLastRested() {
        val row = view()
        val reported = ArrayList<com.makeramen.merfolk.core.MermaidViewport>()
        row.onViewportChange = { reported.add(it) }
        val source = unique(wide)
        row.setSource(source, contentId = "m1")
        ready(row)
        idleUntil("the first report") { reported.size == 1 }
        // Another message with the same text: the same diagram, at the same place.
        row.setSource(source, contentId = "m2")
        ready(row)
        idleUntil("a report for the new content") { reported.size == 2 }
        assertEquals(reported[0], reported[1])
    }
}
