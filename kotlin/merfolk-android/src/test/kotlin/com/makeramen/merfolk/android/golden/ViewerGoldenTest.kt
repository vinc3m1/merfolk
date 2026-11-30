package com.makeramen.merfolk.android.golden

import android.app.Activity
import android.view.ViewGroup
import com.makeramen.merfolk.android.MermaidView
import com.makeramen.merfolk.android.MermaidViewerView
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidZoom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A small diagram under [MermaidZoom.VIEWER] in a phone-sized [MermaidView] (390 x 844 dp at 2x, light),
 * compared with its golden in goldens/views/ once its render is ready: the contain fit draws it at
 * twice its natural size, centred in the screen. End to end like [ViewGoldenTest]. The same source and
 * size as swift/Tests/MerfolkGoldenTests/ViewGoldenTests.swift's viewer test; each platform has its
 * own golden. Then the full-screen viewer ([MermaidViewerView]) around the same diagram, light and dark,
 * with its bar's three buttons (Robolectric has no system bars, so the bar is at the top).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w390dp-h844dp-notnight-xhdpi")
class ViewerGoldenTest {
    @Test
    fun aSmallDiagramFillsAPhoneScreenAtTwiceItsSize() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val view = MermaidView(activity)
        view.zoom = MermaidZoom.VIEWER
        // Exactly the phone's size, whatever the activity's decor leaves for its content.
        activity.setContentView(view, ViewGroup.LayoutParams(780, 1688))
        view.setSource(SOURCE)
        ViewGoldenTest.awaitReady(view)
        assertEquals(780, view.width)
        assertEquals(1688, view.height)
        val d = (view.state as MermaidState.Ready).diagram
        assertTrue("a small diagram: ${d.width} x ${d.height}", d.width * 2 < 390 && d.height * 2 < 844)
        assertEquals(2.0, view.scale, 0.0)
        Goldens.check(view, "views/viewer-small_light.png")
    }

    // A screen taller than the viewer, so the whole 390 x 844 viewer is inside the window below the
    // status bar; and a theme with no title bar or its shadow, as MermaidViewerDialog's.

    @Test
    @Config(qualifiers = "w390dp-h1000dp-notnight-xhdpi")
    fun theViewerLight() = viewer("light", android.R.style.Theme_DeviceDefault_Light_NoActionBar)

    @Test
    @Config(qualifiers = "w390dp-h1000dp-night-xhdpi")
    fun theViewerDark() = viewer("dark", android.R.style.Theme_DeviceDefault_NoActionBar)

    private fun viewer(scheme: String, theme: Int) {
        val controller = Robolectric.buildActivity(Activity::class.java)
        controller.get().setTheme(theme)
        val activity = controller.setup().get()
        // The row's diagram, as a list row renders it.
        val row = MermaidView(activity)
        activity.setContentView(row, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        row.setSource(SOURCE)
        ViewGoldenTest.awaitReady(row)
        val viewer = MermaidViewerView(activity)
        viewer.setDiagram(row.diagram!!, SOURCE)
        viewer.onShare = {}
        activity.setContentView(viewer, ViewGroup.LayoutParams(780, 1688))
        ViewGoldenTest.awaitReady(viewer.mermaidView)
        assertEquals(0, viewer.mermaidView.renderCount)
        assertEquals(1688, viewer.height)
        Goldens.check(viewer, "views/viewer-bar_$scheme.png")
    }

    companion object {
        /** A two-step flowchart, far smaller than a phone even at twice its size. */
        const val SOURCE: String = "flowchart TD\n  A[Start] -->|then| B[Ship it]\n"
    }
}
