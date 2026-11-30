package com.makeramen.merfolk.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.makeramen.merfolk.core.AdaptationReport
import com.makeramen.merfolk.core.ColorRef
import com.makeramen.merfolk.core.DrawOp
import com.makeramen.merfolk.core.MarkerKind
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.Point
import com.makeramen.merfolk.core.Rgba
import com.makeramen.merfolk.core.Scene
import com.makeramen.merfolk.core.SceneMarkers
import com.makeramen.merfolk.core.SceneText
import com.makeramen.merfolk.core.Stroke
import com.makeramen.merfolk.core.TextRequest
import com.makeramen.merfolk.core.Theme
import com.makeramen.merfolk.core.Tokens
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

// The scene ops the diagram families draw with (SceneMarkers, SceneText) on a Canvas: filled and
// open markers over their lines, a dashed line, state start and end circles, text on a patch.
// Drawn at 4 px per point and sampled at diagram points, the same cases and points as
// swift/Tests/MerfolkUIKitTests/SceneMarkersRenderTests.swift.
@RunWith(AndroidJUnit4::class)
class SceneMarkersRenderTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val measurer = StaticLayoutTextMeasurer.create(context)

    private val ink = Rgba(0x20, 0x20, 0x20, 0xff)
    private val red = Rgba(0xff, 0x00, 0x00, 0xff)
    private val line = ColorRef.Literal(ink)
    private val bg = ColorRef.Token(Tokens.BACKGROUND)

    private fun scene(): Scene {
        val ops = ArrayList<DrawOp>()
        val bounds = ArrayList<Point>()
        val thin = Stroke(line, 1.0, emptyList())
        // A filled diamond, an open diamond and an open triangle, each at the end of a line going right.
        ops.addAll(SceneMarkers.line(listOf(Point(10.0, 20.0), Point(110.0, 20.0)), thin, null, MarkerKind.COMPOSITION, bg, bounds))
        ops.addAll(SceneMarkers.line(listOf(Point(10.0, 50.0), Point(110.0, 50.0)), thin, null, MarkerKind.AGGREGATION, bg, bounds))
        ops.addAll(SceneMarkers.line(listOf(Point(10.0, 80.0), Point(110.0, 80.0)), thin, null, MarkerKind.EXTENSION, bg, bounds))
        // A dashed line, 6 on and 6 off from its start.
        ops.addAll(SceneMarkers.line(listOf(Point(10.0, 110.0), Point(110.0, 110.0)), Stroke(line, 2.0, listOf(6.0, 6.0)), null, null, bg, bounds))
        // A crow's foot with an open circle: the line runs under the circle, which hides it.
        ops.addAll(SceneMarkers.line(listOf(Point(10.0, 150.0), Point(110.0, 150.0)), thin, null, MarkerKind.ER_ZERO_OR_MORE, bg, bounds))
        ops.add(SceneMarkers.stateStart(20.0, 190.0, line))
        ops.addAll(SceneMarkers.stateEnd(60.0, 190.0, line, line, bg))
        val request = TextRequest("Hi", 14.0)
        val measured = measurer.measure(listOf(request))[0]
        val text = SceneText.placed(request, measured, 20.0, 220.0, measured.width, com.makeramen.merfolk.core.TextAlign.CENTER, line)
        ops.addAll(SceneText.withBackground(text, ColorRef.Literal(red), 6.0, 6.0))
        return Scene(
            130.0, 260.0, Theme.NEO_LITE.light, Theme.NEO_LITE.dark, listOf(DrawOp.Group("edge:markers", ops)), emptyList(),
            AdaptationReport(emptyList(), false),
        )
    }

    private fun draw(scene: Scene): Bitmap {
        val d = MermaidDiagram(scene, emptyList())
        val bitmap = Bitmap.createBitmap((scene.width * 4).toInt(), (scene.height * 4).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(4f, 4f)
        val renderer = SceneRenderer(measurer)
        renderer.drawBackground(canvas, d, false, scene.width.toFloat(), scene.height.toFloat())
        renderer.draw(canvas, d, false)
        return bitmap
    }

    private fun at(bitmap: Bitmap, x: Double, y: Double): Int = bitmap.getPixel((x * 4).toInt(), (y * 4).toInt())

    private fun near(expected: Rgba, actual: Int, tolerance: Int, what: String) {
        val ok = Math.abs(expected.red - Color.red(actual)) <= tolerance &&
            Math.abs(expected.green - Color.green(actual)) <= tolerance &&
            Math.abs(expected.blue - Color.blue(actual)) <= tolerance
        assertTrue("$what: expected ${expected.hex()}, got #%06x".format(actual and 0xffffff), ok)
    }

    @Test
    fun markersLinesAndPatchesDrawAsTheirOpsSay() {
        val bitmap = draw(scene())
        val background = Theme.NEO_LITE.light.color(Tokens.BACKGROUND)!!
        // The filled diamond (92.75 to 109.75 across, ±6 high): its middle is the line colour.
        near(ink, at(bitmap, 101.25, 20.0), 40, "filled diamond")
        // The open diamond: the background inside, the line colour on its outline, the line up to it.
        near(background, at(bitmap, 101.25, 50.0), 12, "open diamond inside")
        near(ink, at(bitmap, 96.9, 46.95), 90, "open diamond outline")
        near(ink, at(bitmap, 80.0, 50.0), 60, "line before the open diamond")
        // The open triangle: the background inside, where the line would be if it ran on.
        near(background, at(bitmap, 97.0, 80.0), 12, "open triangle inside")
        near(ink, at(bitmap, 80.0, 80.0), 60, "line before the triangle")
        // The dashed line: on at 13, off at 19.
        near(ink, at(bitmap, 13.0, 110.0), 40, "dash")
        near(background, at(bitmap, 19.0, 110.0), 12, "gap")
        // The crow's foot's open circle (centre 80, radius 6) hides the line through it.
        near(background, at(bitmap, 80.0, 150.0), 12, "open circle inside")
        near(ink, at(bitmap, 80.0, 144.0), 90, "open circle outline")
        near(ink, at(bitmap, 60.0, 150.0), 60, "line before the circle")
        // The start state is a filled circle; the end state a dot in a ring with the background between.
        near(ink, at(bitmap, 20.0, 190.0), 40, "start state")
        near(ink, at(bitmap, 60.0, 190.0), 40, "end state dot")
        near(background, at(bitmap, 65.0, 190.0), 20, "end state between dot and ring")
        near(ink, at(bitmap, 67.0, 190.0), 90, "end state ring")
        // The text's patch, 6 points round its box, away from the glyphs.
        near(red, at(bitmap, 16.0, 216.0), 12, "text patch")
    }
}
