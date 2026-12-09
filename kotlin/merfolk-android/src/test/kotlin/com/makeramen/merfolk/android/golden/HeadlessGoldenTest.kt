package com.makeramen.merfolk.android.golden

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import com.makeramen.merfolk.android.bitmap
import com.makeramen.merfolk.android.bitmapBlocking
import com.makeramen.merfolk.android.draw
import com.makeramen.merfolk.android.render
import com.makeramen.merfolk.android.renderBlocking
import com.makeramen.merfolk.core.DiagnosticCode
import com.makeramen.merfolk.core.DiagramType
import com.makeramen.merfolk.core.MermaidColorScheme
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidRenderException
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.scenejson.ViewCases
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * The one-call render with no view (`MermaidDiagram.render`, then `bitmap` and `draw`), source to
 * pixels: the first case in conformance/render/views/ at its width and 2x, light, compared with its
 * golden in goldens/headless/. Same case as swift/Tests/MerfolkGoldenTests/HeadlessGoldenTests.swift.
 * The bitmap is drawn off the main thread with paths and text layouts of its own, `draw()` on the main
 * thread with the diagram's; the blocking spellings, on a thread of the test's, give the same pixels.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class HeadlessGoldenTest {
    private fun activity(width: Double): Activity {
        RuntimeEnvironment.setQualifiers("w${width.roundToInt()}dp-h800dp-notnight-xhdpi")
        return Robolectric.buildActivity(Activity::class.java).setup().get()
    }

    @Test
    fun aRenderedBitmapMatchesItsGolden() {
        val case = ViewCases.load(Goldens.renderDir).first()
        val context = activity(case.width)
        val style = MermaidStyle(colorScheme = MermaidColorScheme.LIGHT)
        val diagram = runBlocking { MermaidDiagram.render(context, case.source, case.width, style) }
        val bitmap = runBlocking { diagram.bitmap(context, style, scale = 2f) }
        assertEquals(ceil(diagram.width * 2).toInt(), bitmap.width)
        assertEquals(ceil(diagram.height * 2).toInt(), bitmap.height)
        Goldens.check(bitmap, "headless/${case.name}_light.png")
        // draw() into a host canvas on the main thread draws the same pixels.
        val host = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(host)
        canvas.scale(2f, 2f)
        diagram.draw(canvas, context, style, dark = false)
        assertTrue("draw() and bitmap() differ", host.sameAs(bitmap))
        // So do the blocking spellings.
        var blocking: Bitmap? = null
        val worker = Thread {
            val again = MermaidDiagram.renderBlocking(context, case.source, case.width, style)
            blocking = again.bitmapBlocking(context, style, scale = 2f)
        }
        worker.start()
        worker.join()
        assertTrue("renderBlocking() and bitmapBlocking() differ", blocking!!.sameAs(bitmap))
    }

    @Test
    fun aSourceThatCannotBeDrawnThrowsItsFailure() {
        val context = activity(360.0)
        try {
            runBlocking { MermaidDiagram.render(context, "venn-beta\n  set A") }
            fail("expected a failure")
        } catch (e: MermaidRenderException) {
            assertEquals(DiagnosticCode.UNKNOWN_DIAGRAM_TYPE, e.failure.diagnostics.first().code)
            assertTrue(e.message!!.startsWith("MF1001"))
        }
        assertEquals(DiagramType.PIE, runBlocking { MermaidDiagram.render(context, "pie\n  \"a\" : 1\n") }.type)
    }
}
