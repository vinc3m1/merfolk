package com.makeramen.merfolk.android

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Typeface
import androidx.test.core.app.ApplicationProvider
import com.makeramen.merfolk.core.ColorRef
import com.makeramen.merfolk.core.DrawOp
import com.makeramen.merfolk.core.MermaidColor
import com.makeramen.merfolk.core.MermaidContrast
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidFont
import com.makeramen.merfolk.core.MermaidSourceStyles
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.MermaidToken
import com.makeramen.merfolk.core.Scene
import com.makeramen.merfolk.core.TextRequest
import com.makeramen.merfolk.core.Tokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/**
 * Host styling in the Android views (docs/design/2026-11-30-host-styling.md): the source policy is a
 * render input, the contrast floor a repaint, Bold Text a measurer input, and the font helper registers
 * its typeface. The floor's colours are pinned by the conformance corpus and its drawing by the
 * `host-style` renderer goldens.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class HostStylingTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val measurer = StaticLayoutTextMeasurer.create(context)
    private val whiteOnWhite = "flowchart TD\n  A[Hidden] --> B[Plain]\n  style A fill:#fff,color:#fff\n"

    private fun literals(scene: Scene): Int {
        var n = 0
        val stack = ArrayList<DrawOp>(scene.ops)
        while (stack.isNotEmpty()) {
            when (val op = stack.removeAt(stack.size - 1)) {
                is DrawOp.Group -> stack.addAll(op.ops)
                is DrawOp.Rect -> if (op.fill is ColorRef.Literal) n++
                is DrawOp.Path -> if (op.fill is ColorRef.Literal) n++
                is DrawOp.Ellipse -> if (op.fill is ColorRef.Literal) n++
                is DrawOp.Text -> if (op.color is ColorRef.Literal) n++
            }
        }
        return n
    }

    private fun diagram(style: MermaidStyle): MermaidDiagram =
        (RenderPipeline.renderComplete(whiteOnWhite, measurer, style) as RenderResult.Ready).diagram

    @Test
    fun theSourcePolicyIsARenderInputWithItsOwnCacheKey() {
        val all = diagram(MermaidStyle())
        val host = diagram(MermaidStyle(sourceStyles = MermaidSourceStyles.COLORS_FROM_HOST))
        assertNotSame(all.scene, host.scene)
        assertEquals(2, literals(all.scene)) // the fill and the text colour
        assertEquals(0, literals(host.scene))
        // The default is the same scene as before: the same cache entry.
        assertTrue(diagram(MermaidStyle()).scene === all.scene)
        assertTrue(MermaidStyle(sourceStyles = MermaidSourceStyles.NONE).changesLayout(MermaidStyle()))
        assertFalse(MermaidStyle(contrast = MermaidContrast.HIGH).changesLayout(MermaidStyle()))
    }

    @Test
    fun highContrastIsARepaintThatChangesThePixels() {
        val d = diagram(MermaidStyle())
        fun draw(high: Boolean): Bitmap {
            val bitmap = Bitmap.createBitmap(d.width.toInt() + 1, d.height.toInt() + 1, Bitmap.Config.ARGB_8888)
            val renderer = SceneRenderer(measurer)
            val canvas = Canvas(bitmap)
            renderer.drawBackground(canvas, MermaidStyle(), d, false, bitmap.width.toFloat(), bitmap.height.toFloat(), high)
            renderer.draw(canvas, d, MermaidStyle(), false, high)
            return bitmap
        }
        val standard = draw(false)
        val high = draw(true)
        assertFalse(standard.sameAs(high))
        // Drawing with high contrast twice gives the same pixels (the floor is computed once and kept).
        assertTrue(high.sameAs(draw(true)))
        // With no system setting, AUTOMATIC is standard; HIGH is always high.
        assertFalse(MermaidStyle().isHighContrast(context))
        assertTrue(MermaidStyle(contrast = MermaidContrast.HIGH).isHighContrast(context))
        assertFalse(MermaidStyle(contrast = MermaidContrast.STANDARD).isHighContrast(context))
    }

    @Test
    fun drawsOnManyThreadsWithTwoStylesEachGetTheirStylesPalette() {
        // `draw` is for any thread, and every draw reads the diagram's cache of the last style's
        // palettes: two threads drawing with different host colours must never get each other's.
        // A race, so not certain to show in one run: four threads, two styles, each read checked, for
        // up to a second (before the cache was one reference it failed in most runs).
        val d = diagram(MermaidStyle())
        val styles = listOf(0xff111111.toInt(), 0xff222222.toInt()).map { MermaidStyle(colors = mapOf(MermaidToken.NODE_BORDER to MermaidColor(it))) }
        val expected = styles.map { it.palette(false).color(Tokens.NODE_BORDER) }
        assertNotEquals(expected[0], expected[1])
        val wrong = AtomicReference<String?>(null)
        val start = CountDownLatch(1)
        val until = System.nanoTime() + 1_000_000_000L
        val threads = (0 until 4).map { t ->
            thread {
                val style = styles[t % 2]
                start.await()
                var i = 0
                while (wrong.get() == null && System.nanoTime() < until) {
                    val got = style.palette(i % 2 == 1, d).color(Tokens.NODE_BORDER)
                    if (got != expected[t % 2]) wrong.compareAndSet(null, "thread $t, read $i: $got, not ${expected[t % 2]}")
                    i++
                }
            }
        }
        start.countDown()
        threads.forEach { it.join() }
        assertEquals(null, wrong.get())
    }

    @Test
    fun boldTextIsAMeasurerInput() {
        val plain = Configuration(context.resources.configuration)
        assertEquals(0, StaticLayoutTextMeasurer.weightAdjustment(plain))
        val bold = Configuration(plain).apply { fontWeightAdjustment = 300 }
        assertEquals(300, StaticLayoutTextMeasurer.weightAdjustment(bold))
        val density = measurer.density
        val normal = StaticLayoutTextMeasurer(Typeface.DEFAULT, "system", density, 1f, Locale.US) { it * density }
        val heavy = StaticLayoutTextMeasurer(Typeface.DEFAULT, "system", density, 1f, Locale.US, 300) { it * density }
        assertNotEquals(normal.fingerprint, heavy.fingerprint)
        assertTrue(heavy.fingerprint.endsWith(";weight+=300"))
        // The fingerprint of a measurer without Bold Text is what it was before Bold Text existed.
        assertFalse(normal.fingerprint.contains("weight+="))
        assertEquals(700, heavy.typeface(com.makeramen.merfolk.core.TextStyle(400)).weight)
        assertEquals(1000, heavy.typeface(com.makeramen.merfolk.core.TextStyle(900)).weight)
        val request = listOf(TextRequest("Wide label text", 14.0, Double.POSITIVE_INFINITY))
        assertTrue(heavy.measure(request)[0].width > normal.measure(request)[0].width)
    }

    @Test
    fun aTypefaceBecomesANamedFontThroughTheRegistry() {
        val font = MermaidFont.of("HostStylingTestSerif", Typeface.SERIF)
        assertEquals(MermaidFont.Named("HostStylingTestSerif"), font)
        assertEquals(Typeface.SERIF, FontRegistry.typeface(font))
    }
}
