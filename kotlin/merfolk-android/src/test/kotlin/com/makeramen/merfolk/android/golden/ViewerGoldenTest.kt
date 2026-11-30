package com.makeramen.merfolk.android.golden

import android.app.Activity
import android.view.ViewGroup
import com.makeramen.merfolk.android.MermaidView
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
 * own golden.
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

    companion object {
        /** A two-step flowchart, far smaller than a phone even at twice its size. */
        const val SOURCE: String = "flowchart TD\n  A[Start] -->|then| B[Ship it]\n"
    }
}
