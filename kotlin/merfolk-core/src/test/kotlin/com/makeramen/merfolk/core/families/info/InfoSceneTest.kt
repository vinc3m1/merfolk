package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

// The info scene: Mermaid's numbers, the adaptive half canvas and the size guess. Same cases, in the
// same order, as swift/Tests/MerfolkCoreTests/Families/Info/InfoSceneTests.swift.
class InfoSceneTest {
    private fun scene(source: String, viewport: Viewport, policy: LayoutPolicy): Scene {
        val merfolk = Merfolk()
        val model = assertNotNull(merfolk.parse(source).model)
        return assertNotNull(merfolk.scene(model, TestTextMeasurer(), viewport = viewport, policy = policy).scene)
    }

    @Test
    fun mermaidsPictureAsAuthored() {
        val s = scene("info\n", Viewport.UNBOUNDED, LayoutPolicy.AS_AUTHORED)
        assertEquals(400.0, s.width)
        assertEquals(100.0, s.height)
        val group = s.ops.single() as DrawOp.Group
        val text = group.ops.single() as DrawOp.Text
        assertEquals("v" + Merfolk.MERMAID_VERSION, text.text)
        assertEquals(32.0, text.size)
        assertEquals(ColorRef.Token("textColor"), text.color)
        // Centred on x 100, the baseline at 40.
        val line = text.lines.single()
        assertEquals(100.0, line.x + line.width / 2.0)
        assertEquals(40.0, line.baseline)
        assertEquals(listOf("node:version"), s.elements.map { it.id })
        assertEquals("Version " + Merfolk.MERMAID_VERSION, s.elements[0].accessibilityLabel)
    }

    @Test
    fun aPhoneShowsTheWholePictureUnlessTheTextWouldBeTooSmall() {
        // 32-point text on 400 points fitted to 160 is 12.8 points: readable, nothing changes.
        val phone = scene("info\n", Viewport(WidthClass.of(160.0)), LayoutPolicy.ADAPTIVE)
        assertEquals(400.0, phone.width)
        assertEquals(emptyList(), phone.report.adaptations)
        // At a minimum text size of 16 it would not be: the left half, which holds the text.
        val large = Viewport(WidthClass.of(160.0), minTextSize = 16.0)
        val fitted = scene("info\n", large, LayoutPolicy.ADAPTIVE)
        assertEquals(200.0, fitted.width)
        assertEquals(listOf(Adaptations.FIT_CHART), fitted.report.adaptations)
        val text = (fitted.ops.single() as DrawOp.Group).ops.single() as DrawOp.Text
        assertEquals(100.0, text.lines[0].x + text.lines[0].width / 2.0)
        assertEquals(400.0, scene("info\n", large, LayoutPolicy.AS_AUTHORED).width)
        // The size guess is the canvas the scene draws.
        val model = assertNotNull(Merfolk().parse("info\n").model)
        assertEquals(EstimatedSize(200.0, 100.0), EstimatedSize.of(model, large, LayoutPolicy.ADAPTIVE))
        assertEquals(EstimatedSize(400.0, 100.0), EstimatedSize.of(model, Viewport.UNBOUNDED, LayoutPolicy.ADAPTIVE))
    }

    @Test
    fun accessibilityTextsAreTheScenes() {
        val s = scene("info\n  title Versions\n  accDescr: Which one\n", Viewport.UNBOUNDED, LayoutPolicy.ADAPTIVE)
        assertEquals("Versions", s.accessibilityTitle)
        assertEquals("Which one", s.accessibilityDescription)
        // The title is not drawn: the version is the only text.
        assertEquals(1, (s.ops.single() as DrawOp.Group).ops.size)
    }

    @Test
    fun aMeasurerThatFailsFallsBackToTheTestMeasurer() {
        val failing = object : TextMeasurer {
            override val fingerprint: String get() = "failing"

            override fun measure(batch: List<TextRequest>): List<TextMeasurement> = throw IllegalStateException("no fonts")
        }
        val model = assertNotNull(Merfolk().parse("info\n").model)
        val s = assertNotNull(Merfolk().scene(model, failing, viewport = Viewport.UNBOUNDED, policy = LayoutPolicy.ADAPTIVE).scene)
        assertEquals(true, s.report.measurerFallback)
        assertEquals(400.0, s.width)
    }
}
