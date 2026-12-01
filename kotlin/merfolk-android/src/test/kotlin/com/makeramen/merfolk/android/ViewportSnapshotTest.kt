package com.makeramen.merfolk.android

import android.app.Activity
import android.os.Looper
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

    /** A view in the activity, as wide as it and as tall as its diagram, laid out as authored. */
    private fun view(): MermaidView {
        val view = MermaidView(activity)
        view.options = MermaidOptions(MermaidAdaptation.AS_AUTHORED)
        activity.setContentView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        looper.idle()
        return view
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
