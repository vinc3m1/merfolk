package com.makeramen.merfolk.android.golden

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Typeface
import com.makeramen.merfolk.android.DiagramFit
import com.makeramen.merfolk.android.SceneRenderer
import com.makeramen.merfolk.android.StaticLayoutTextMeasurer
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.scenejson.RenderCase
import com.makeramen.merfolk.core.scenejson.RenderCases
import com.makeramen.merfolk.core.scenejson.SceneJsonReader
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale
import kotlin.math.ceil

/**
 * The renderer as a stage of its own (docs/testing.md, "Golden images"): each case in
 * conformance/render/ is a committed scene.json, read back into a Scene and drawn by [SceneRenderer]
 * on Robolectric's native canvas (the real Skia), then compared with its golden image. The parser and
 * layout never run, so a core change shows up only in the corpus's scene.json files and a renderer
 * change only here. `./gradlew :merfolk-android:rendererGoldens` runs just these.
 *
 * Text is drawn with Robolectric's bundled Roboto at the scale's pixel size, at the positions the
 * scene's test measurer gave; the glyphs need not fill those widths exactly, and that is part of
 * what the goldens pin. Same cases as swift/Tests/MerfolkRendererGoldenTests.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class RendererGoldenTest(private val case: RenderCase, private val scheme: String) {
    @Test
    fun matchesGolden() {
        val scene = SceneJsonReader.read(case.scene.readText())
        val diagram = MermaidDiagram(scene, emptyList())
        val dark = scheme == "dark"
        val scale = case.scale.toFloat()
        val measurer = StaticLayoutTextMeasurer(Typeface.DEFAULT, "robolectric", scale, 1f, Locale.US) { it * scale }
        val renderer = SceneRenderer(measurer)
        // The whole scene, or what a view shows of it scrolled by (scrollX, scrollY) points.
        val width = ceil((scene.width - case.scrollX) * scale).toInt().coerceAtLeast(1)
        val height = ceil((scene.height - case.scrollY) * scale).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        renderer.drawBackground(canvas, diagram, dark, width.toFloat(), height.toFloat())
        val fit = DiagramFit(scale, 1f, (-case.scrollX * scale).toFloat(), (-case.scrollY * scale).toFloat())
        canvas.save()
        canvas.translate(fit.offsetX, fit.offsetY)
        canvas.scale(scale, scale)
        // With high contrast, the style's (no host colours: the scene's own palettes) with the floor.
        val style = MermaidStyle()
        if (case.high) renderer.draw(canvas, diagram, style, dark, true) else renderer.draw(canvas, diagram, dark)
        canvas.restore()
        if (case.scrollX > 0.0 || case.scrollY > 0.0) {
            renderer.drawStickyHeader(canvas, diagram, style, dark, fit, 0f, width.toFloat(), case.high)
            renderer.drawStickyColumn(canvas, diagram, style, dark, fit, 0f, 0f, height.toFloat(), case.high)
        }
        Goldens.check(bitmap, "renderer/${fileName(case, scheme)}")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0} {1}")
        fun cases(): List<Array<Any>> =
            RenderCases.load(Goldens.renderDir).flatMap { c -> c.schemes.map { arrayOf<Any>(c, it) } }

        /** `flowchart/edge-labels` in dark: `flowchart_edge-labels_dark.png`, one flat folder. */
        fun fileName(case: RenderCase, scheme: String): String = case.name.replace('/', '_') + "_" + scheme + ".png"
    }
}
