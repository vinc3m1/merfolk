package com.makeramen.merfolk.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.makeramen.merfolk.core.Theme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

// Draws a real scene into a bitmap and reads pixels back: fills, outline, shadow and palettes.
@RunWith(AndroidJUnit4::class)
class SceneRendererTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val measurer = StaticLayoutTextMeasurer.create(context)
    private val style = MermaidStyle()

    private fun diagram(source: String): MermaidDiagram {
        val result = RenderPipeline.render(MermaidRendering.key(source, measurer, style), measurer, Theme.NEO_LITE) {}
        return (result as RenderResult.Ready).diagram
    }

    /** Draws at 1 px per point so pixel coordinates are diagram points. */
    private fun draw(d: MermaidDiagram, dark: Boolean, renderer: SceneRenderer = SceneRenderer(measurer)): Bitmap {
        val bitmap = Bitmap.createBitmap(d.width.toInt() + 1, d.height.toInt() + 1, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        renderer.drawBackground(canvas, d, dark, bitmap.width.toFloat(), bitmap.height.toFloat())
        renderer.draw(canvas, d, dark)
        return bitmap
    }

    private fun near(expected: Int, actual: Int, tolerance: Int = 6) {
        val ok = Math.abs(Color.red(expected) - Color.red(actual)) <= tolerance &&
            Math.abs(Color.green(expected) - Color.green(actual)) <= tolerance &&
            Math.abs(Color.blue(expected) - Color.blue(actual)) <= tolerance
        assertTrue("expected #%06x, got #%06x".format(expected and 0xffffff, actual and 0xffffff), ok)
    }

    @Test
    fun nodeFillOutlineAndShadowUseThePalette() {
        // A wide label keeps the label text away from the sampled pixels.
        val d = diagram("flowchart TD\n  A[x]\n")
        val a = d.elements.single()
        for (dark in listOf(false, true)) {
            val bitmap = draw(d, dark)
            val palette = if (dark) Theme.NEO_LITE.dark else Theme.NEO_LITE.light
            fun token(name: String) = SceneRenderer.argb(palette.color(name)!!)
            val left = a.left.toInt()
            val top = a.top.toInt()
            val right = (a.left + a.width).toInt()
            val bottom = (a.top + a.height).toInt()
            // Inside, away from the label: the node fill.
            near(token("mainBkg"), bitmap.getPixel(left + 6, top + 6))
            // On the outline (2 pt wide, centred on the edge).
            near(token("nodeBorder"), bitmap.getPixel(left + 10, top))
            // Below the bottom edge, inside the 4,4 shadow: shadow over the background.
            val shadow = palette.color("shadowColor")!!
            val bg = palette.color("background")!!
            val alpha = shadow.alpha / 255.0
            val blended = Color.rgb(
                (shadow.red * alpha + bg.red * (1 - alpha)).toInt(),
                (shadow.green * alpha + bg.green * (1 - alpha)).toInt(),
                (shadow.blue * alpha + bg.blue * (1 - alpha)).toInt(),
            )
            near(blended, bitmap.getPixel(left + 20, bottom + 3), 3)
            // Past the shadow: the background.
            near(token("background"), bitmap.getPixel(right + 6, bottom + 6), 1)
        }
    }

    @Test
    fun aSchemeSwitchReusesThePreparedPaths() {
        val d = diagram("flowchart LR\n  A --> B\n  B -.-> C\n")
        val renderer = SceneRenderer(measurer)
        draw(d, false, renderer)
        draw(d, true, renderer)
        draw(d, false, renderer)
        assertEquals(1, renderer.prepareCount)
        assertEquals(3, renderer.drawCount)
    }

    @Test
    fun labelTextIsDrawnInsideTheNode() {
        val d = diagram("flowchart TD\n  A[WWWWWWWW]\n")
        val a = d.elements.single()
        val bitmap = draw(d, false)
        val text = SceneRenderer.argb(Theme.NEO_LITE.light.color("nodeTextColor")!!)
        var dark = 0
        val cy = (a.top + a.height / 2).toInt()
        for (x in (a.left + 20).toInt() until (a.left + a.width - 20).toInt()) {
            for (y in cy - 6..cy + 6) {
                val p = bitmap.getPixel(x, y)
                if (Color.red(p) < 128 && Color.alpha(p) > 0) dark++
            }
        }
        assertTrue("text pixels near the centre: $dark", dark > 50)
        near(text, text)
    }
}
