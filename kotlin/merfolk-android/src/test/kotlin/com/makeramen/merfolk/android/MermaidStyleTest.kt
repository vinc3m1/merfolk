package com.makeramen.merfolk.android

import com.makeramen.merfolk.core.Theme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Test

// Host colours (precedence level 2), resolved per scheme on the JVM.
class MermaidStyleTest {
    private fun hex(style: MermaidStyle, dark: Boolean, token: String): String? = style.palette(dark).color(token)?.hex()

    @Test
    fun noColoursDrawWithNeoLite() {
        val style = MermaidStyle()
        assertSame(Theme.NEO_LITE.light, style.palette(false))
        assertSame(Theme.NEO_LITE.dark, style.palette(true))
    }

    @Test
    fun aHostColourSetsItsTokenPerScheme() {
        val style = MermaidStyle(colors = mapOf(MermaidToken.MAIN_BKG to MermaidColor(0xffff0000.toInt(), 0x800000ff.toInt())))
        assertEquals("#ff0000ff", hex(style, false, "mainBkg"))
        assertEquals("#0000ff80", hex(style, true, "mainBkg"))
        // The rest is neo-lite's.
        assertEquals("#28253dff", hex(style, false, "nodeBorder"))
        assertEquals("#ffffffff", hex(style, true, "nodeBorder"))
        // Resolved once per style.
        assertSame(style.palette(false), style.palette(false))
    }

    @Test
    fun aHostSeedChangesDerivedTokens() {
        // lineColor is invert(background) in Mermaid's derivation.
        val style = MermaidStyle(colors = mapOf(MermaidToken.BACKGROUND to MermaidColor(0xff000000.toInt())))
        assertEquals("#000000ff", hex(style, false, "background"))
        assertEquals("#ffffffff", hex(style, false, "lineColor"))
    }

    @Test
    fun theShadowCanBeTurnedOff() {
        val style = MermaidStyle(colors = mapOf(MermaidToken.SHADOW_COLOR to MermaidColor(0)))
        assertEquals("#00000000", hex(style, false, "shadowColor"))
        assertEquals("#00000000", hex(style, true, "shadowColor"))
    }

    @Test
    fun stylesAndZoomsAreValuesChangedByWithers() {
        val style = MermaidStyle().withFontSize(16.0).withColorScheme(MermaidColorScheme.DARK)
        assertEquals(MermaidStyle(colorScheme = MermaidColorScheme.DARK, fontSize = 16.0), style)
        assertEquals(MermaidStyle(colorScheme = MermaidColorScheme.DARK, fontSize = 16.0).hashCode(), style.hashCode())
        assertNotEquals(MermaidStyle(), style)
        assertEquals(MermaidSourceTheme.IGNORE, style.withSourceTheme(MermaidSourceTheme.IGNORE).sourceTheme)
        assertEquals(16.0, style.withDrawBackground(false).fontSize, 0.0)
        assertEquals(MermaidColor(1, 1), MermaidColor(1))
        val zoom = MermaidZoom.FIXED.withEnabled(true).withMaxScale(2.0)
        assertEquals(MermaidZoom(fit = MermaidFit.WIDTH, maxScale = 2.0), zoom)
        assertEquals(MermaidFit.READABLE, zoom.withFit(MermaidFit.READABLE).fit)
        assertEquals(14.0, zoom.withMinTextSize(14.0).minTextSize, 0.0)
    }

    @Test
    fun paletteSlotsAreIndexedTokens() {
        assertEquals("borderColorArray[3]", MermaidToken.borderColor(3).name)
    }
}
