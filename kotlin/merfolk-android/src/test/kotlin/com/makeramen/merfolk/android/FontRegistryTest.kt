package com.makeramen.merfolk.android

import android.app.Activity
import android.graphics.Typeface
import android.text.TextPaint
import com.makeramen.merfolk.core.MermaidFont
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.TestTextMeasurer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * `MermaidConfiguration.registerFont`: a [MermaidFont.Named] font draws with the typeface registered
 * for its name, a new typeface for a name empties the scene cache, and a name never registered is the
 * system family of that name, never a failure. On Robolectric's real fonts.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class FontRegistryTest {
    private lateinit var activity: Activity

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    }

    @After
    fun forget() {
        FontRegistry.clear()
        MermaidConfiguration.clearCache()
    }

    /** How wide [text] is at 14 sp in [measurer]'s body font: what the measurer lays labels out with. */
    private fun width(measurer: StaticLayoutTextMeasurer, text: String): Float = measurer.textPaint(14.0, 400).measureText(text)

    /** How wide [text] is at 14 sp in [typeface], drawn with no merfolk code at all. */
    private fun width(typeface: Typeface, measurer: StaticLayoutTextMeasurer, text: String): Float {
        val paint = TextPaint(measurer.textPaint(14.0, 400))
        paint.typeface = typeface
        return paint.measureText(text)
    }

    @Test
    fun aRegisteredTypefaceIsMeasured() {
        MermaidConfiguration.registerFont("Merfolk Test Mono", Typeface.MONOSPACE)
        val font = MermaidFont.Named("Merfolk Test Mono")
        assertSame(Typeface.MONOSPACE, font.typeface)
        val mono = StaticLayoutTextMeasurer.create(activity, font)
        val system = StaticLayoutTextMeasurer.create(activity)
        // A monospaced font gives narrow and wide letters one width; the system font does not.
        assertEquals(width(mono, "iiiiiiii"), width(mono, "WWWWWWWW"), 0.01f)
        assertNotEquals(width(system, "iiiiiiii"), width(system, "WWWWWWWW"), 0.01f)
        assertEquals(width(Typeface.MONOSPACE, mono, "Write the code"), width(mono, "Write the code"), 0.01f)
        // The name, not the typeface, is in the fingerprint and so in the cache key.
        assertTrue(mono.fingerprint.contains("font=named:17:Merfolk Test Mono;"))
    }

    @Test
    fun aNewTypefaceForANameEmptiesTheSceneCache() {
        val measurer = TestTextMeasurer()
        val style = MermaidStyle(font = MermaidFont.Named("Merfolk Test Font"))
        val source = "flowchart TD\n  fontA --> fontB\n"
        MermaidConfiguration.registerFont("Merfolk Test Font", Typeface.SERIF)
        val request = MermaidStream().update(source, true)!!.core
        val key = MermaidRendering.key(request, measurer, style)
        assertTrue(RenderPipeline.renderComplete(source, measurer, style) is RenderResult.Ready)
        assertNotNull(RenderPipeline.quick(request, key))
        // The same typeface again changes nothing, so it keeps the cache.
        MermaidConfiguration.registerFont("Merfolk Test Font", Typeface.SERIF)
        assertNotNull(RenderPipeline.quick(request, key))
        assertTrue(RenderPipeline.hasParse(source))
        // Another typeface for the name: what was measured with the old one is gone.
        MermaidConfiguration.registerFont("Merfolk Test Font", Typeface.MONOSPACE)
        assertNull(RenderPipeline.quick(request, key))
        assertFalse(RenderPipeline.hasParse(source))
        assertSame(Typeface.MONOSPACE, MermaidFont.Named("Merfolk Test Font").typeface)
    }

    @Test
    fun aNameNeverRegisteredIsTheSystemFamilyOfThatName() {
        assertSame(Typeface.DEFAULT, MermaidFont.System.typeface)
        // A system family by name, as Typeface.create gives it.
        assertEquals(Typeface.create("serif", Typeface.NORMAL), MermaidFont.Named("serif").typeface)
        // A name nothing knows is the default typeface: it never fails.
        val unknown = StaticLayoutTextMeasurer.create(activity, MermaidFont.Named("No Such Font Anywhere"))
        val system = StaticLayoutTextMeasurer.create(activity)
        assertEquals(width(system, "Write the code"), width(unknown, "Write the code"), 0.01f)
        // Registering one name leaves the others as they were.
        MermaidConfiguration.registerFont("Merfolk Test Mono", Typeface.MONOSPACE)
        assertEquals(width(system, "Write the code"), width(StaticLayoutTextMeasurer.create(activity, MermaidFont.Named("No Such Font Anywhere")), "Write the code"), 0.01f)
    }
}
