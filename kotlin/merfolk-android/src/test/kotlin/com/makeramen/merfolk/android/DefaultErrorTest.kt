package com.makeramen.merfolk.android

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.ViewGroup
import android.widget.FrameLayout
import com.makeramen.merfolk.core.MermaidAdaptation
import com.makeramen.merfolk.core.MermaidColorScheme
import com.makeramen.merfolk.core.MermaidOptions
import com.makeramen.merfolk.core.MermaidState
import java.time.Duration
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * MermaidView's default error message follows what it is drawn with while the failure stays: a new
 * colour scheme, night mode, a new width or new padding redraws it in the new colour and wraps it at
 * the new width, without a new render. (It was laid out once per failure and kept: toggling the
 * demo's Dark switch left broken samples' errors in the old scheme's red.)
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-notnight-xhdpi")
class DefaultErrorTest {
    private lateinit var activity: Activity
    private val looper get() = shadowOf(Looper.getMainLooper())

    private val lightRed = Color.rgb(0xb3, 0x26, 0x1e)
    private val darkRed = Color.rgb(0xff, 0xb4, 0xab)

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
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

    /** A view in a frame, as wide as the activity, showing a failure with nothing to keep. */
    private fun failedView(configure: (MermaidView) -> Unit = {}): MermaidView {
        val frame = FrameLayout(activity)
        val view = MermaidView(activity)
        configure(view)
        frame.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        activity.setContentView(frame)
        view.setSource("flowchart TD\n  A[\"never closed\n%% ${UUID.randomUUID()}\n")
        idleUntil("failed") { view.state is MermaidState.Failed && view.height > 0 }
        return view
    }

    private fun draw(view: MermaidView) {
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
    }

    @Test
    fun aNewColourSchemeRedrawsTheErrorInItsColour() {
        val view = failedView()
        val failed = view.state
        draw(view)
        assertEquals(lightRed, view.errorColor)
        view.style = view.style.withColorScheme(MermaidColorScheme.DARK)
        draw(view)
        assertTrue("no new render for a colour change", view.state === failed)
        assertEquals(darkRed, view.errorColor)
        view.style = view.style.withColorScheme(MermaidColorScheme.LIGHT)
        draw(view)
        assertEquals(lightRed, view.errorColor)
    }

    @Test
    fun nightModeRedrawsTheErrorInTheDarkColour() {
        val view = failedView()
        val failed = view.state
        draw(view)
        assertEquals(lightRed, view.errorColor)
        val night = Configuration(activity.resources.configuration)
        night.uiMode = (night.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
        @Suppress("DEPRECATION")
        activity.resources.updateConfiguration(night, activity.resources.displayMetrics)
        view.dispatchConfigurationChanged(night)
        looper.idle()
        draw(view)
        assertTrue("no new render for night mode", view.state === failed)
        assertEquals(darkRed, view.errorColor)
    }

    @Test
    fun aNewWidthOrPaddingWrapsTheErrorAtTheNewWidth() {
        // Laid out as authored, so a new width is not a new layout target (no new render).
        val view = failedView { it.options = MermaidOptions(MermaidAdaptation.AS_AUTHORED) }
        val failed = view.state
        draw(view)
        assertEquals(view.width, view.errorWrapWidth)
        view.layoutParams = FrameLayout.LayoutParams(view.width / 2, ViewGroup.LayoutParams.WRAP_CONTENT)
        val half = view.width / 2
        idleUntil("narrower") { view.width == half }
        draw(view)
        assertTrue("no new render for a new width", view.state === failed)
        assertEquals(half, view.errorWrapWidth)
        view.setPadding(20, 0, 30, 0)
        looper.idle()
        draw(view)
        assertTrue("no new render for new padding", view.state === failed)
        assertEquals(half - 50, view.errorWrapWidth)
    }
}
