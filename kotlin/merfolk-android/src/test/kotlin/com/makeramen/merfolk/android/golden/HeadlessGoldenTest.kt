package com.makeramen.merfolk.android.golden

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import com.makeramen.merfolk.android.MermaidColorScheme
import com.makeramen.merfolk.android.MermaidDiagram
import com.makeramen.merfolk.android.MermaidRenderException
import com.makeramen.merfolk.android.MermaidStyle
import com.makeramen.merfolk.core.DiagnosticCode
import com.makeramen.merfolk.core.DiagramType
import com.makeramen.merfolk.core.scenejson.ViewCases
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
 * The one-call render with no view (`MermaidDiagram.render`, then `toBitmap` and `draw`), source to
 * pixels: the first case in conformance/render/views/ at its width and 2x, light, compared with its
 * golden in goldens/headless/. Same case as swift/Tests/MerfolkGoldenTests/HeadlessGoldenTests.swift.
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
        val diagram = MermaidDiagram.render(context, case.source, case.width, style)
        val bitmap = diagram.toBitmap(context, style, scale = 2f)
        assertEquals(ceil(diagram.width * 2).toInt(), bitmap.width)
        assertEquals(ceil(diagram.height * 2).toInt(), bitmap.height)
        Goldens.check(bitmap, "headless/${case.name}_light.png")
        // draw() into a host canvas draws the same pixels.
        val host = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(host)
        canvas.scale(2f, 2f)
        diagram.draw(canvas, context, style, dark = false)
        assertTrue("draw() and toBitmap() differ", host.sameAs(bitmap))
    }

    @Test
    fun aSourceThatCannotBeDrawnThrowsItsFailure() {
        val context = activity(360.0)
        try {
            MermaidDiagram.render(context, "info\n  showInfo")
            fail("expected a failure")
        } catch (e: MermaidRenderException) {
            assertEquals(DiagnosticCode.UNKNOWN_DIAGRAM_TYPE, e.failure.diagnostics.first().code)
            assertTrue(e.message!!.startsWith("MF1001"))
        }
        assertEquals(DiagramType.PIE, MermaidDiagram.render(context, "pie\n  \"a\" : 1\n").type)
    }
}
