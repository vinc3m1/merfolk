package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

// The style values in the core: host colours (precedence level 2) resolved per scheme, the presets,
// tokens and the open values, with no platform. MermaidStyleTests.swift (MerfolkCoreTests) checks
// the same in Swift.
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
        assertEquals(MermaidSourceStyles.NONE, style.withSourceStyles(MermaidSourceStyles.NONE).sourceStyles)
        assertEquals(MermaidContrast.HIGH, style.withContrast(MermaidContrast.HIGH).contrast)
        assertEquals(11.0, style.withMinFontSize(11.0).minFontSize)
        assertNotEquals(style, style.withContrast(MermaidContrast.HIGH))
        assertNotEquals(style, style.withMinFontSize(11.0))
        assertEquals(16.0, style.withDrawBackground(false).fontSize)
        assertEquals(MermaidColor(1, 1), MermaidColor(1))
        val zoom = MermaidZoom.FIXED.withGestures(MermaidGestures.PAN_AND_ZOOM).withDoubleTap(true).withMaxScale(2.0)
        assertEquals(MermaidZoom(fit = MermaidFit.WIDTH, maxScale = 2.0), zoom)
        assertEquals(MermaidFit.READABLE, zoom.withFit(MermaidFit.READABLE).fit)
        assertEquals(14.0, zoom.withMinTextSize(14.0).minTextSize)
        assertNotEquals(zoom, zoom.withGestures(MermaidGestures.PAN))
        assertNotEquals(zoom, zoom.withDoubleTap(false))
        val two = zoom.withPan(MermaidPan.TWO_FINGERS)
        assertNotEquals(zoom, two)
        assertNotEquals(zoom.hashCode(), two.hashCode())
        assertEquals(MermaidPan.TWO_FINGERS, two.withGestures(MermaidGestures.PAN).withDoubleTap(false).pan)
        assertEquals(zoom, two.withPan(MermaidPan.ONE_FINGER))
        assertTrue(two.toString().contains("pan=twoFingers"))
    }

    @Test
    fun theAccessibilityModes() {
        assertEquals(listOf("elements", "summary"), listOf(MermaidAccessibility.ELEMENTS, MermaidAccessibility.SUMMARY).map { it.id })
        assertEquals("summary", MermaidAccessibility.SUMMARY.toString())
        assertNotEquals(MermaidAccessibility.ELEMENTS, MermaidAccessibility.SUMMARY)
        assertEquals(MermaidAccessibility.SUMMARY.hashCode(), "summary".hashCode())
    }

    @Test
    fun theZoomPresetsAndTheGestures() {
        assertEquals(MermaidZoom(), MermaidZoom.INLINE)
        assertEquals(MermaidZoom(MermaidFit.READABLE, 11.0, MermaidGestures.PAN_AND_ZOOM, MermaidPan.ONE_FINGER, true, 4.0), MermaidZoom.INLINE)
        assertEquals(MermaidZoom(fit = MermaidFit.WIDTH, gestures = MermaidGestures.NONE, doubleTap = false), MermaidZoom.FIXED)
        assertEquals(MermaidZoom(fit = MermaidFit.CONTAIN), MermaidZoom.VIEWER)
        assertEquals(listOf("none", "pan", "panAndZoom"), listOf(MermaidGestures.NONE, MermaidGestures.PAN, MermaidGestures.PAN_AND_ZOOM).map { it.id })
        assertEquals("pan", MermaidGestures.PAN.toString())
        // Narrower gestures or a new fit return to the initial fit; wider ones and other fields do not.
        val inline = MermaidZoom.INLINE
        assertTrue(inline.withGestures(MermaidGestures.PAN).returnsToFitFrom(inline))
        assertTrue(inline.withGestures(MermaidGestures.NONE).returnsToFitFrom(inline.withGestures(MermaidGestures.PAN)))
        assertFalse(inline.returnsToFitFrom(inline.withGestures(MermaidGestures.NONE)))
        assertFalse(inline.withGestures(MermaidGestures.PAN).returnsToFitFrom(inline.withGestures(MermaidGestures.NONE)))
        assertTrue(inline.withFit(MermaidFit.WIDTH).returnsToFitFrom(inline))
        assertFalse(inline.withDoubleTap(false).withMaxScale(2.0).returnsToFitFrom(inline))
        // What each choice lets the views do.
        assertTrue(inline.pans && inline.zooms && inline.doubleTapZooms)
        assertFalse(inline.withDoubleTap(false).doubleTapZooms)
        val pan = inline.withGestures(MermaidGestures.PAN)
        assertTrue(pan.pans && !pan.zooms && !pan.doubleTapZooms)
        assertFalse(MermaidZoom.FIXED.pans || MermaidZoom.FIXED.zooms || MermaidZoom.FIXED.doubleTapZooms)
        // Every preset pans with one finger; two fingers only where something pans, and a new pan is
        // no narrowing.
        for (preset in listOf(MermaidZoom.INLINE, MermaidZoom.FIXED, MermaidZoom.VIEWER)) assertEquals(MermaidPan.ONE_FINGER, preset.pan)
        assertEquals(listOf("oneFinger", "twoFingers"), listOf(MermaidPan.ONE_FINGER, MermaidPan.TWO_FINGERS).map { it.id })
        assertEquals("twoFingers", MermaidPan.TWO_FINGERS.toString())
        val two = inline.withPan(MermaidPan.TWO_FINGERS)
        assertTrue(two.twoFingerPan && two.zooms && two.doubleTapZooms)
        assertTrue(two.withGestures(MermaidGestures.PAN).twoFingerPan)
        assertFalse(two.withGestures(MermaidGestures.NONE).twoFingerPan)
        assertFalse(inline.twoFingerPan)
        assertFalse(two.returnsToFitFrom(inline) || inline.returnsToFitFrom(two))
    }

    @Test
    fun paletteSlotsAreIndexedTokens() {
        assertEquals("borderColorArray[3]", MermaidToken.borderColor(3).name)
        assertEquals("bkgColorArray[11]", MermaidToken.clusterFill(11).name)
    }

    @Test
    fun theStylePresetsAreTheThreeSchemes() {
        assertEquals(MermaidStyle(), MermaidStyle.AUTOMATIC)
        assertEquals(MermaidStyle(colorScheme = MermaidColorScheme.LIGHT), MermaidStyle.LIGHT)
        assertEquals(MermaidStyle(colorScheme = MermaidColorScheme.DARK), MermaidStyle.DARK)
        // Everything else is the default's.
        assertEquals(MermaidStyle.AUTOMATIC, MermaidStyle.DARK.withColorScheme(MermaidColorScheme.AUTOMATIC))
    }

    @Test
    fun aTokenIsItsName() {
        assertEquals(MermaidToken("primaryColor"), MermaidToken.PRIMARY_COLOR)
        assertEquals(MermaidToken("primaryColor").hashCode(), MermaidToken.PRIMARY_COLOR.hashCode())
        assertNotEquals(MermaidToken.PRIMARY_COLOR, MermaidToken.PRIMARY_TEXT_COLOR)
        assertEquals("pie1", MermaidToken("pie1").toString())
        // A token made from its name keys the same colour as the constant.
        val style = MermaidStyle(colors = mapOf(MermaidToken("mainBkg") to MermaidColor(0xffff0000.toInt())))
        assertEquals("#ff0000ff", hex(style, false, "mainBkg"))
    }

    @Test
    fun aNamedFontIsItsNameAndItsKeyCarriesTheLength() {
        assertEquals(MermaidFont.Named("Inter"), MermaidFont.Named("Inter"))
        assertEquals(MermaidFont.Named("Inter").hashCode(), MermaidFont.Named("Inter").hashCode())
        assertNotEquals<MermaidFont>(MermaidFont.Named("Inter"), MermaidFont.System)
        assertEquals("system", MermaidFont.System.key)
        assertEquals("named:5:Inter", MermaidFont.Named("Inter").key)
        // A name that, spliced in as it was, would read as more of the fingerprint.
        assertEquals("named:19:Inter;fontScale=2.0", MermaidFont.Named("Inter;fontScale=2.0").key)
    }

    @Test
    fun fitsAndAdaptationsAreOpenValues() {
        assertEquals("width", MermaidFit.WIDTH.id)
        assertEquals("readable", MermaidFit.READABLE.toString())
        assertNotEquals(MermaidFit.WIDTH, MermaidFit.READABLE)
        assertEquals(
            listOf("adaptive", "asAuthored", "transcript"),
            listOf(MermaidAdaptation.ADAPTIVE, MermaidAdaptation.AS_AUTHORED, MermaidAdaptation.TRANSCRIPT).map { it.id },
        )
        assertEquals("asAuthored", MermaidAdaptation.AS_AUTHORED.toString())
        // A `when` over one keeps an else branch, so a later constant breaks no host.
        val label = when (MermaidAdaptation.TRANSCRIPT) {
            MermaidAdaptation.ADAPTIVE -> "adapt"
            MermaidAdaptation.AS_AUTHORED -> "as authored"
            else -> "other"
        }
        assertEquals("other", label)
    }

    @Test
    fun optionsHoldTheClockAsPlainValues() {
        val options = MermaidOptions(now = 1715862896789L, timeZoneId = "Europe/Berlin")
        assertEquals(MermaidOptions(MermaidAdaptation.ADAPTIVE, 1715862896789L, "Europe/Berlin"), options)
        assertEquals(MermaidOptions(now = 1715862896789L, timeZoneId = "Europe/Berlin").hashCode(), options.hashCode())
        // The zone is part of the value; null (the default) is the device's zone when the view renders.
        assertNotEquals(MermaidOptions(now = 1715862896789L), options)
        assertEquals(null, MermaidOptions().timeZoneId)
        // withNow keeps the zone unless given one.
        assertEquals("Europe/Berlin", options.withNow(0L).timeZoneId)
        assertEquals(MermaidOptions(now = 0L, timeZoneId = "UTC"), options.withNow(0L, "UTC"))
        assertEquals(MermaidOptions(MermaidAdaptation.TRANSCRIPT, null, "Europe/Berlin"), options.withAdaptation(MermaidAdaptation.TRANSCRIPT).withNow(null))
        assertEquals("MermaidOptions(adaptation=adaptive, now=1715862896789, timeZoneId=Europe/Berlin)", options.toString())
        assertEquals("MermaidOptions(adaptation=asAuthored)", MermaidOptions(MermaidAdaptation.AS_AUTHORED).toString())
    }
}
