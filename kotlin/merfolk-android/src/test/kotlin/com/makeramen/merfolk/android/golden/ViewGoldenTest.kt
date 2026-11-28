package com.makeramen.merfolk.android.golden

import android.app.Activity
import android.os.Looper
import android.view.ViewGroup
import com.makeramen.merfolk.android.MermaidState
import com.makeramen.merfolk.android.MermaidView
import com.makeramen.merfolk.core.scenejson.ViewCase
import com.makeramen.merfolk.core.scenejson.ViewCases
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import kotlin.math.roundToInt

/**
 * End to end, source to pixels through the real view (docs/testing.md, "Golden images"): each case in
 * conformance/render/views/ is set on a [MermaidView] that many dp wide, in an activity at 2x density
 * (night mode for the dark scheme), and what the view draws once its render is ready is compared with
 * its golden. This crosses every stage (parser, StaticLayout measurer, planner, scene, renderer, view
 * fit), so a core change can move these too; the renderer goldens ([RendererGoldenTest]) are the
 * renderer alone. Same cases as swift/Tests/MerfolkGoldenTests/ViewGoldenTests.swift.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class ViewGoldenTest(private val case: ViewCase, private val scheme: String) {
    @Test
    fun matchesGolden() {
        RuntimeEnvironment.setQualifiers("w${case.width.roundToInt()}dp-h800dp-" + (if (scheme == "dark") "night" else "notnight") + "-xhdpi")
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val view = MermaidView(activity)
        activity.setContentView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        view.setSource(case.source)
        awaitReady(view)
        Goldens.check(view, "views/${case.name}_$scheme.png")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0} {1}")
        fun cases(): List<Array<Any>> =
            ViewCases.load(Goldens.renderDir).flatMap { c -> c.schemes.map { arrayOf<Any>(c, it) } }

        /** Runs the main looper until the view's render (on a background dispatcher) is ready and laid out. */
        fun awaitReady(view: MermaidView) {
            val looper = shadowOf(Looper.getMainLooper())
            val deadline = System.nanoTime() + 20_000_000_000L
            while (view.state !is MermaidState.Ready && System.nanoTime() < deadline) {
                looper.idleFor(Duration.ofMillis(5))
                Thread.sleep(5)
            }
            looper.idle()
            assertTrue("the view did not get ready: ${view.state}", view.state is MermaidState.Ready)
            assertTrue("the view was not laid out", view.width > 0 && view.height > 0)
        }
    }
}
