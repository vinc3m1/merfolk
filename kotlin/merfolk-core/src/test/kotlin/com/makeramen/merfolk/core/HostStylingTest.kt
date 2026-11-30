package com.makeramen.merfolk.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.fail

// The host styling pieces of the core (docs/design/2026-11-30-host-styling.md): the source filter, the
// contrast floor, the token list and the style's high-contrast palettes. The scenes under each policy
// are in the conformance corpus (fixtures/host-style). Port changes line by line to
// swift/Tests/MerfolkCoreTests/HostStylingTests.swift.
class HostStylingTest {
    private val white = Rgba(255, 255, 255, 255)
    private val black = Rgba(0, 0, 0, 255)

    @Test
    fun contrastRatiosAreWcags() {
        assertEquals(21.0, ContrastFloor.ratio(white, black), 1e-9)
        assertEquals(1.0, ContrastFloor.ratio(white, white), 1e-9)
        // #767676 is the lightest grey that reaches 4.5:1 on white; #777777 falls just short.
        assertTrue(ContrastFloor.ratio(Rgba(0x76, 0x76, 0x76, 255), white) >= 4.5)
        assertTrue(ContrastFloor.ratio(Rgba(0x77, 0x77, 0x77, 255), white) < 4.5)
        assertEquals(ContrastFloor.ratio(white, Rgba(0x33, 0x33, 0x33, 255)), ContrastFloor.ratio(Rgba(0x33, 0x33, 0x33, 255), white))
    }

    @Test
    fun theFloorMovesAColourTowardBlackOrWhiteUntilItPasses() {
        // White on white: toward black, in 5% steps, to the first that reaches 4.5:1.
        val lifted = ContrastFloor.raise(white, white, ContrastFloor.TEXT_RATIO)
        assertEquals(Rgba(0x73, 0x73, 0x73, 255), lifted)
        assertTrue(ContrastFloor.ratio(lifted, white) >= 4.5)
        // A colour that passes is kept as it is.
        assertSame(black, ContrastFloor.raise(black, white, ContrastFloor.TEXT_RATIO))
        // Dark text on a dark fill goes toward white.
        val navy = Rgba(0x08, 0x42, 0x7b, 255)
        val up = ContrastFloor.raise(navy, navy, ContrastFloor.TEXT_RATIO)
        assertTrue(ContrastFloor.luminance(up) > ContrastFloor.luminance(navy))
        assertTrue(ContrastFloor.ratio(up, navy) >= 4.5)
        // Transparent text becomes opaque enough to read.
        val clear = ContrastFloor.raise(Rgba(0, 0, 0, 0), white, ContrastFloor.TEXT_RATIO)
        assertTrue(clear.alpha > 0)
        assertTrue(ContrastFloor.ratio(ContrastFloor.over(clear, white), white) >= 4.5)
        // On mid grey black falls short of 4.5:1 from the dark side, so it turns to white.
        val grey = Rgba(0x70, 0x70, 0x70, 255)
        val g = ContrastFloor.raise(Rgba(0x60, 0x60, 0x60, 255), grey, ContrastFloor.TEXT_RATIO)
        assertTrue(ContrastFloor.ratio(g, grey) >= 4.5)
    }

    @Test
    fun theFloorLiftsTextOnItsBackdropAndStrokesOnTheBackground() {
        val ops = listOf(
            DrawOp.Group(
                "node:A",
                listOf(
                    DrawOp.Rect(0.0, 0.0, 100.0, 40.0, 0.0, ColorRef.Literal(white), Stroke(ColorRef.Literal(white), 2.0, emptyList())),
                    DrawOp.Text("A", 14.0, 400, ColorRef.Literal(white), Box(40.0, 10.0, 20.0, 20.0), emptyList()),
                ),
            ),
            // Outside any fill: measured against the background.
            DrawOp.Text("B", 14.0, 400, ColorRef.Token(Tokens.NODE_TEXT_COLOR), Box(200.0, 10.0, 20.0, 20.0), emptyList()),
            // Not floored: no paint, no width.
            DrawOp.Path(listOf(PathCommand.MoveTo(0.0, 50.0), PathCommand.LineTo(9.0, 50.0)), null, Stroke(ColorRef.Literal(Rgba(255, 255, 255, 0)), 2.0, emptyList())),
            DrawOp.Path(listOf(PathCommand.MoveTo(0.0, 60.0), PathCommand.LineTo(9.0, 60.0)), null, Stroke(ColorRef.Literal(white), 0.0, emptyList())),
        )
        val painted = ContrastFloor.paint(ops, Theme.NEO_LITE.light, false)
        assertEquals(10, painted.size)
        assertEquals(null, painted[0]) // a fill is never changed
        assertEquals(Rgba(0x8d, 0x8d, 0x8d, 255), painted[1]) // the white outline, to 3:1 on white
        assertEquals(Rgba(0x73, 0x73, 0x73, 255), painted[2]) // white text on its white node
        assertEquals(null, painted[4]) // nodeTextColor on the background passes
        assertEquals(null, painted[7])
        assertEquals(null, painted[9])
        // In dark, the white outline passes on #333; the text still sits on its white fill.
        val dark = ContrastFloor.paint(ops, Theme.NEO_LITE.dark, true)
        assertEquals(null, dark[1])
        assertEquals(Rgba(0x73, 0x73, 0x73, 255), dark[2])
    }

    @Test
    fun theFilterKeepsWhatEachPolicyAllows() {
        val range = SourceRange(0, 0, 1, 1, 1, 1)
        val vars = listOf(ThemeVariable("primaryColor", "#ff0000", range), ThemeVariable("pieSectionTextSize", "1px", range), ThemeVariable("pieOpacity", "0", range))
        assertSame(vars, SourceFilter.ALL.variables(vars))
        assertSame(SourceFilter.ALL, SourceFilter.of(MermaidSourceStyles.ALL, 0.0))
        assertEquals(listOf("pieSectionTextSize"), SourceFilter.of(MermaidSourceStyles.THEME_FROM_HOST, 0.0).variables(vars).map { it.name })
        assertEquals(listOf("pieSectionTextSize"), SourceFilter.of(MermaidSourceStyles.COLORS_FROM_HOST, 0.0).variables(vars).map { it.name })
        assertEquals(emptyList(), SourceFilter.of(MermaidSourceStyles.NONE, 0.0).variables(vars))
        val floored = SourceFilter.of(MermaidSourceStyles.ALL, 11.0).variables(vars)
        assertEquals(listOf("#ff0000", "11px", "0"), floored.map { it.value })
        assertEquals("12.5px", SourceFilter.of(MermaidSourceStyles.ALL, 12.5).variables(vars)[1].value)

        val style = ResolvedStyle(fill = white, stroke = black, strokeWidth = 4.0, color = white, fontWeight = 700, fontSize = 1.0)
        assertSame(style, SourceFilter.ALL.style(style))
        assertSame(style, SourceFilter.of(MermaidSourceStyles.THEME_FROM_HOST, 0.0).style(style))
        val noColors = SourceFilter.of(MermaidSourceStyles.COLORS_FROM_HOST, 11.0).style(style)
        assertEquals(null, noColors.fill)
        assertEquals(null, noColors.stroke)
        assertEquals(null, noColors.color)
        assertEquals(4.0, noColors.strokeWidth)
        assertEquals(700, noColors.fontWeight)
        assertEquals(11.0, noColors.fontSize)
        assertSame(ResolvedStyle.NONE, SourceFilter.of(MermaidSourceStyles.NONE, 0.0).style(style))
        assertEquals(white, SourceFilter.of(MermaidSourceStyles.THEME_FROM_HOST, 0.0).color(white))
        assertEquals(null, SourceFilter.of(MermaidSourceStyles.COLORS_FROM_HOST, 0.0).color(white))
    }

    @Test
    fun theStylesThemeCarriesTheFilter() {
        assertSame(Theme.NEO_LITE, MermaidStyle().theme())
        val theme = MermaidStyle(sourceStyles = MermaidSourceStyles.NONE, minFontSize = 11.0).theme()
        assertEquals(SourceFilter.of(MermaidSourceStyles.NONE, 11.0), theme.sources)
        assertEquals(14.0, theme.metrics.fontSize)
        assertTrue(MermaidStyle().withSourceStyles(MermaidSourceStyles.NONE).changesLayout(MermaidStyle()))
        assertTrue(MermaidStyle().withMinFontSize(11.0).changesLayout(MermaidStyle()))
        assertFalse(MermaidStyle().withContrast(MermaidContrast.HIGH).changesLayout(MermaidStyle()))
        assertTrue(MermaidStyle().isHighContrast(true))
        assertFalse(MermaidStyle().isHighContrast(false))
        assertTrue(MermaidStyle(contrast = MermaidContrast.HIGH).isHighContrast(false))
        assertFalse(MermaidStyle(contrast = MermaidContrast.STANDARD).isHighContrast(true))
    }

    @Test
    fun highContrastColoursPickTheirOwnPalettes() {
        val style = MermaidStyle(colors = mapOf(MermaidToken.NODE_BORDER to MermaidColor(0xff111111.toInt(), 0xff222222.toInt(), 0xff000000.toInt(), 0xffffffff.toInt())))
        assertEquals("#111111ff", style.palette(false).color(Tokens.NODE_BORDER)?.hex())
        assertEquals("#222222ff", style.palette(true).color(Tokens.NODE_BORDER)?.hex())
        assertEquals("#000000ff", style.palette(false, true).color(Tokens.NODE_BORDER)?.hex())
        assertEquals("#ffffffff", style.palette(true, true).color(Tokens.NODE_BORDER)?.hex())
        // Without variants the high-contrast palettes are the plain ones.
        val plain = MermaidStyle(colors = mapOf(MermaidToken.NODE_BORDER to MermaidColor(0xff111111.toInt())))
        assertSame(plain.palette(false), plain.palette(false, true))
        assertEquals(MermaidColor(1, 2), MermaidColor(1, 2, 1, 2))
        assertNotEquals(MermaidColor(1, 2), MermaidColor(1, 2, 3, 2))
    }

    @Test
    fun tokensNoFamilyReadsAreFound() {
        assertTrue(ThemeTokens.isRead("mainBkg"))
        assertTrue(ThemeTokens.isRead("primaryColor")) // pie slices and more derive from it
        assertTrue(ThemeTokens.isRead("actorBkg")) // a dark participant's fill
        assertFalse(ThemeTokens.isRead("git0")) // the redux theme colours branches from borderColorArray
        assertFalse(ThemeTokens.isRead("nodeBorderColor"))
        assertFalse(ThemeTokens.isRead("pieStrokeWidth")) // a size, not a colour
        val style = MermaidStyle(
            colors = mapOf(MermaidToken("git0") to MermaidColor(0), MermaidToken.MAIN_BKG to MermaidColor(0), MermaidToken("nodeBkg") to MermaidColor(0)),
        )
        assertEquals(listOf(MermaidToken("git0"), MermaidToken("nodeBkg")), style.unreadTokens())
        for (t in listOf(MermaidToken.ACTOR_BORDER, MermaidToken.NOTE_BKG_COLOR, MermaidToken.TASK_BKG_COLOR, MermaidToken.pie(1), MermaidToken.gitBranch(0))) {
            assertTrue(ThemeTokens.isRead(t.name), t.name)
        }
    }

    @Test
    fun everyTokenTheCorpusDrawsWithIsListed() {
        val dir = File(System.getProperty("merfolk.conformanceDir") ?: fail("merfolk.conformanceDir is not set; run the tests through Gradle"))
        val drawn = ThemeTokens.DRAWN.toHashSet()
        val missing = sortedSetOf<String>()
        val pattern = Regex("\"palettes\":\\{\"dark\":\\{([^}]*)\\},\"light\":\\{([^}]*)\\}")
        val name = Regex("\"([^\"]+)\":\"#")
        File(dir, "fixtures").walkTopDown().filter { it.isFile && (it.name == "scene.json" || it.name == "adapt.json" || it.name == "styled.json") }.forEach { f ->
            val text = f.readText().replace(Regex("\\s"), "")
            for (m in pattern.findAll(text)) {
                for (group in listOf(m.groupValues[1], m.groupValues[2])) {
                    for (n in name.findAll(group)) if (n.groupValues[1] !in drawn) missing.add(n.groupValues[1])
                }
            }
        }
        assertEquals(emptySet(), missing)
    }
}
