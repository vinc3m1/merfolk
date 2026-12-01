package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Port changes line by line to swift/Tests/MerfolkCoreTests/ThemeResolverTests.swift.
class ThemeResolverTest {
    private fun hexes(p: Palette): List<String> = p.entries.map { it.name + "=" + it.color.hex() }

    @Test
    fun overridesColourTheClusterSlotsTheSceneDraws() {
        val slot2 = Tokens.clusterBorder(2)
        val fill2 = Tokens.clusterFill(2)
        val light = ThemeResolver.resolve(
            false,
            listOf(ThemeOverride(slot2, "#102030"), ThemeOverride(fill2, "#405060"), ThemeOverride("titleColor", "#708090")),
        ).palette(Theme.NEO_LITE.light)
        assertEquals("#102030ff", light.color(slot2)?.hex())
        assertEquals("#405060ff", light.color(fill2)?.hex())
        assertEquals("#708090ff", light.color(Tokens.TITLE_COLOR)?.hex())
        // The other slots keep their palette colours.
        assertEquals(Theme.NEO_LITE.light.color(Tokens.clusterBorder(3))?.hex(), light.color(Tokens.clusterBorder(3))?.hex())
        // Dark clusters are filled with clusterBkg: an override reaches every fill slot.
        val dark = ThemeResolver.resolve(true, listOf(ThemeOverride("clusterBkg", "#223344"))).palette(Theme.NEO_LITE.dark)
        for (k in 0 until 12) assertEquals("#223344ff", dark.color(Tokens.clusterFill(k))?.hex(), "slot $k")
        // In light the palette slots outrank clusterBkg, as Mermaid's data-color-id rule does.
        val lightBkg = ThemeResolver.resolve(false, listOf(ThemeOverride("clusterBkg", "#223344"))).palette(Theme.NEO_LITE.light)
        assertEquals(Theme.NEO_LITE.light.color(fill2)?.hex(), lightBkg.color(fill2)?.hex())
    }

    @Test
    fun noOverridesGiveTheNeoLitePalettes() {
        val light = ThemeResolver.resolve(false, emptyList())
        val dark = ThemeResolver.resolve(true, emptyList())
        assertEquals(hexes(Theme.NEO_LITE.light), hexes(light.palette(Theme.NEO_LITE.light)))
        assertEquals(hexes(Theme.NEO_LITE.dark), hexes(dark.palette(Theme.NEO_LITE.dark)))
        // Every flowchart token comes from the derivation, not from the base palette; in dark the
        // cluster fill slots are clusterBkg, since redux-dark-color has no bkgColorArray.
        for (entry in Theme.NEO_LITE.light.entries) assertNotNull(light.color(entry.name), entry.name)
        for (entry in Theme.NEO_LITE.dark.entries) {
            if (entry.name.startsWith("bkgColorArray[")) {
                assertNull(dark.color(entry.name), entry.name)
                assertEquals(dark.color("clusterBkg")?.hex(), entry.color.hex(), entry.name)
            } else {
                assertNotNull(dark.color(entry.name), entry.name)
            }
        }
        assertTrue(light.diagnostics.isEmpty())
        assertEquals(277 + 1, light.entries.size) // Mermaid's 277 colour variables and shadowColor
        assertEquals(268 + 1, dark.entries.size)
    }

    @Test
    fun hostOverridesSeedTheDerivation() {
        val r = ThemeResolver.resolve(false, listOf(ThemeOverride("background", "#000000")))
        assertEquals("#ffffffff", r.color("lineColor")?.hex()) // invert(background)
        assertEquals("#0a0a0aff", r.color("rectBkgColor")?.hex()) // isDark → lighten 4
    }

    @Test
    fun sourceBeatsHost() {
        val r = ThemeResolver.resolve(
            false,
            listOf(ThemeOverride("mainBkg", "#111111"), ThemeOverride("nodeBorder", "#222222")),
            listOf(ThemeOverride("mainBkg", "#333333")),
        )
        assertEquals("#333333ff", r.color("mainBkg")?.hex())
        assertEquals("#222222ff", r.color("nodeBorder")?.hex())
        assertEquals("#333333ff", r.color("actorBkg")?.hex()) // derived from mainBkg
    }

    @Test
    fun invalidColoursWarnAndAreIgnored() {
        val range = SourceRange(4, 9, 2, 1, 2, 6)
        val r = ThemeResolver.resolve(
            true,
            listOf(ThemeOverride("mainBkg", "nope")),
            listOf(ThemeOverride("nodeBorder", "#12345", range), ThemeOverride("fontSize", "16px")),
        )
        assertEquals(2, r.diagnostics.size)
        assertEquals(DiagnosticCode.INVALID_THEME_COLOR, r.diagnostics[0].code)
        assertEquals(Severity.WARNING, r.diagnostics[0].severity)
        assertEquals("The value of theme colour mainBkg is not a colour; it is ignored", r.diagnostics[0].message)
        assertEquals(range, r.diagnostics[1].range)
        assertEquals(hexes(Theme.NEO_LITE.dark), hexes(r.palette(Theme.NEO_LITE.dark)))
        assertNull(r.color("fontSize"))
    }

    @Test
    fun cssNamesKhromaLacksApplyWhereOnlyCssReadsThem() {
        val r = ThemeResolver.resolve(true, listOf(ThemeOverride("nodeBorder", "Tomato"), ThemeOverride("clusterBkg", "steelblue")))
        assertTrue(r.diagnostics.isEmpty())
        assertEquals("#ff6347ff", r.color("nodeBorder")?.hex())
        assertEquals("#ff6347ff", r.color("compositeBorder")?.hex()) // copied, as Mermaid copies the string
        assertEquals("#4682b4ff", r.color("clusterBkg")?.hex())
    }

    @Test
    fun cssNamesKhromaLacksAreIgnoredWhereMermaidComputesWithThem() {
        val range = SourceRange(4, 9, 2, 1, 2, 6)
        val r = ThemeResolver.resolve(
            false,
            listOf(ThemeOverride("edgeLabelBackground", "cyan"), ThemeOverride("nodeBorder", "cyan")),
            listOf(ThemeOverride("primaryColor", "tomato", range)),
        )
        // The derivation reads primaryColor first; the flowchart's styles fade edgeLabelBackground.
        assertEquals(2, r.diagnostics.size)
        assertEquals(DiagnosticCode.INVALID_THEME_COLOR, r.diagnostics[0].code)
        assertEquals(
            "Mermaid computes with theme colour primaryColor, and its colour library cannot read the value; it is ignored",
            r.diagnostics[0].message,
        )
        assertEquals(range, r.diagnostics[0].range)
        assertEquals(
            "Mermaid computes with theme colour edgeLabelBackground, and its colour library cannot read the value; it is ignored",
            r.diagnostics[1].message,
        )
        assertEquals("#ccccccff", r.color("primaryColor")?.hex())
        assertEquals("#ccccccff", r.color("edgeLabelBackground")?.hex())
        assertEquals("#00ffffff", r.color("nodeBorder")?.hex())
    }

    @Test
    fun tokensAreDrawnAsCssReadsThem() {
        // khroma's hsl2rgb leaves 0–255 below −240°; CSS takes the hue into 0–360 first.
        assertEquals("#55bf40ff", ThemeColor.parse("hsl(-250, 50%, 50%)")?.toRgba()?.hex())
        assertEquals("#55bf40ff", ThemeColor.parse("hsl(110, 50%, 50%)")?.toRgba()?.hex())
        // CSS reads hue units in any case, and 50% of 255 as 127.5.
        assertEquals(ThemeColor.parse("hsl(90, 50%, 50%)")?.toRgba(), ThemeColor.parse("hsl(100GRAD, 50%, 50%)")?.toRgba())
        assertEquals("#80ff00ff", ThemeColor.parse("rgb(50%, 100%, 0%)")?.toRgba()?.hex())
        // khroma's own value for the same text, which the derivation uses.
        assertEquals(100.0, ThemeColor.parse("hsl(100GRAD, 50%, 50%)")?.h)
        val r = ThemeResolver.resolve(false, listOf(ThemeOverride("mainBkg", "hsl(-250, 50%, 50%)")))
        assertEquals("#55bf40ff", r.color("mainBkg")?.hex())
    }

    @Test
    fun shadowColorIsMerfolksAndOverridable() {
        assertEquals("#0000000f", ThemeResolver.resolve(false, emptyList()).color(Tokens.SHADOW_COLOR)?.hex())
        assertEquals("#0000003d", ThemeResolver.resolve(true, emptyList()).color(Tokens.SHADOW_COLOR)?.hex())
        val r = ThemeResolver.resolve(true, listOf(ThemeOverride(Tokens.SHADOW_COLOR, "transparent")))
        assertEquals("#00000000", r.color(Tokens.SHADOW_COLOR)?.hex())
    }

    @Test
    fun hostOverridesReachThePacketTokens() {
        // Mermaid's sanitize drops startByteColor, endByteColor, blockFillColor and blockStrokeColor
        // from a source (packet-scene/theme), so a host's colours are the only way to set them.
        val keys = listOf("blockFillColor", "blockStrokeColor", "labelColor", "startByteColor", "endByteColor", "titleColor")
        val tokens = listOf(
            PacketScene.BLOCK_FILL, PacketScene.BLOCK_STROKE, PacketScene.LABEL,
            PacketScene.START_BYTE, PacketScene.END_BYTE, PacketScene.TITLE,
        )
        val host = keys.mapIndexed { i, key -> ThemeOverride("packet.$key", "#10203" + i) }
        for (dark in listOf(false, true)) {
            val base = PacketScene.palette(Theme.NEO_LITE, dark, emptyList(), Control())
            val fill = if (dark) ThemeResolver.resolve(true, emptyList()).color("background")?.hex() else "#efefefff"
            assertEquals(fill, base.color(PacketScene.BLOCK_FILL)?.hex(), "$dark")
            val r = ThemeResolver.resolve(dark, host)
            assertTrue(r.diagnostics.isEmpty(), "$dark")
            val p = r.scenePalette(base, dark)
            for (i in tokens.indices) assertEquals("#10203${i}ff", p.color(tokens[i])?.hex(), "$dark ${tokens[i]}")
        }
    }

    @Test
    fun jsRoundMatchesJavaScript() {
        // Math.round: halves toward +∞, and the largest double below 0.5 rounds to 0.
        assertEquals(3.0, ThemeColor.jsRound(2.5))
        assertEquals(-2.0, ThemeColor.jsRound(-2.5))
        assertEquals(0.0, ThemeColor.jsRound(0.49999999999999994))
        assertEquals(0.0, ThemeColor.jsRound(-0.5))
        assertEquals((0.0).toBits(), ThemeColor.jsRound(-0.2).toBits())
        assertEquals(4503599627370497.0, ThemeColor.jsRound(4503599627370497.0))
        assertEquals(1.5873015873, ThemeColor.round10(1.5873015873015872))
    }

    @Test
    fun parserFollowsKhroma() {
        val accepted = listOf(
            "#abc", "#ABCD", "#a1b2c3", "#a1b2c3d4", "rgb(1, 2, 3)", "RGBA(1 2 3 / 50%)", "rgb(1e2, .5, -3)",
            "rgb(50%, 25%, 100%)", "hsl(120, 50%, 50%)", "hsla(-.5turn 10% 20% / .3)", "hsl(1e1grad, 1e-1%, 5%)",
            "hsl(3rad, 5%, 5%)", "hsl(90DEG, 5%, 5%)", "red", "RebeccaPurple", "cyanaqua", "transparent",
            "  #fff\n", "Khaki", "rgba(1, 2, 3, +0.5)",
        )
        for (s in accepted) assertNotNull(ThemeColor.parse(s), s)
        val rejected = listOf(
            "", " ", "#ab", "#abcde", "#abcdefg", "rgb(1, 2)", "rgb(1,,2,3)", "rgb(1e-3, 0, 0)", "rgb(+1, 2, 3)",
            "rgb(1. , 2, 3)", "rgb(1, 2, 3, )", "hsl(1, 2, 3)", "hsl(1, 2%, 3%", "hsl(1e400, 5%, 5%)", "cyan",
            "constructor", "__proto__", "rgb(1, 2, 3)x", "#fff\u0000",
        )
        for (s in rejected) assertNull(ThemeColor.parse(s), s)
        // An override may also be a CSS name khroma lacks, which khroma cannot read.
        for (s in listOf("cyan", "SteelBlue", " TOMATO ")) assertEquals(ThemeColor.CSS_ONLY, ThemeColor.parseOverride(s)?.kind, s)
        assertEquals(ThemeColor.KHROMA, ThemeColor.parseOverride("aqua")?.kind)
        assertNull(ThemeColor.parseOverride("hwb(200 10% 10%)"))
    }

    @Test
    fun hueUnitsAreCaseSensitiveAsInKhroma() {
        // khroma's switch knows only lowercase units; GRAD reads as degrees.
        val upper = ThemeColor.parse("hsl(100GRAD, 50%, 50%)")
        val lower = ThemeColor.parse("hsl(100grad, 50%, 50%)")
        assertEquals(100.0, upper?.h)
        assertEquals(90.0, lower?.h)
    }

    @Test
    fun mermaidsThemeFormatsRoundTrip() {
        // What khroma prints for these, as recorded from Mermaid 12.2.0.
        val primaryBorder = ThemeColor.mkBorder(ThemeColor.parse("#28253D")!!, false)
        assertEquals(ThemeColor.hslChannels(247.5, 0.0, 9.2156862745, 1.0), primaryBorder)
        val inverted = ThemeColor.invert(ThemeColor.parse("hsl(240, 90%, 71.0784313725%)")!!)
        assertEquals("#8c8c07ff", inverted.toRgba().hex())
    }

    @Test
    fun derivationBitsMatchSwift() {
        // FNV-1a over the raw bits of every channel of every derived variable. ThemeResolverTests.swift
        // checks the same number, so the two derivations agree to the bit, not only after rounding.
        var hash = 0xcbf29ce484222325uL
        fun mix(x: Double) {
            var bits = x.toRawBits().toULong()
            for (k in 0 until 8) {
                hash = (hash xor (bits and 0xffuL)) * 0x100000001b3uL
                bits = bits shr 8
            }
        }
        for (dark in listOf(false, true)) {
            for (case in BIT_CASES) {
                val overrides = case.map { Pair(it.first, ThemeColor.parse(it.second)!!) }
                val v = ThemeDerivation.calculate(dark, overrides)
                for (name in v.names()) {
                    val c = v[name]!!
                    for (x in listOf(c.r, c.g, c.b, c.h, c.s, c.l, c.a)) mix(x)
                }
            }
        }
        assertEquals(BIT_HASH, hash.toString(16))
    }

    private companion object {
        val BIT_CASES: List<List<Pair<String, String>>> = listOf(
            emptyList(),
            listOf("primaryColor" to "#4f46e5", "background" to "#0b1020", "mainBkg" to "hsl(250, 30%, 15%)"),
            listOf("primaryColor" to "hsl(-300, 80%, 50%)", "secondaryColor" to "rgba(12.5, 200, 3, 0.37)", "tertiaryColor" to "hsl(0.3turn, 45.5%, 61.25%)"),
            listOf("primaryTextColor" to "rgb(33.3%, 66.7%, 99.9%)", "noteBkgColor" to "#abcd", "cScale4" to "hsla(359.99999999999, 100%, 50%, 0.5)"),
        )
        const val BIT_HASH = "c29634c489db5a07"
    }
}
