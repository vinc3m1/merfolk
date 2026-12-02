package com.makeramen.merfolk.android

import com.makeramen.merfolk.core.Control
import com.makeramen.merfolk.core.DiagnosticCode
import com.makeramen.merfolk.core.DiagramSummary
import com.makeramen.merfolk.core.Limits
import com.makeramen.merfolk.core.MermaidElement
import com.makeramen.merfolk.core.MermaidFailure
import com.makeramen.merfolk.core.MermaidStrings
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.TestTextMeasurer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// MermaidConfiguration: the one place hosts set limits, the cache, the work budget and the words.
// MerfolkUIKit's ConfigurationTests checks the same on iOS.
class MermaidConfigurationTest {
    private val measurer = TestTextMeasurer()
    private val style = MermaidStyle()

    @After
    fun restore() {
        MermaidConfiguration.limits = Limits()
        MermaidConfiguration.cacheSize = 64
        MermaidConfiguration.workBudget = Control.DEFAULT_WORK_BUDGET
        MermaidConfiguration.strings = MermaidStrings()
    }

    private fun request(source: String) = MermaidStream().update(source, true)!!.core

    @Test
    fun limitsApplyToTheStreamsThatStartAfterThem() {
        MermaidConfiguration.limits = Limits(maxSourceLength = 10)
        assertEquals(10, MermaidConfiguration.limits.maxSourceLength)
        val result = RenderPipeline.quick(request("flowchart TD\n  A --> B\n"), RenderKey("x", null, "f", 14.0))
        result as RenderResult.Failed
        assertEquals(DiagnosticCode.SOURCE_TOO_LONG, result.diagnostics.first().code)
    }

    @Test
    fun aSmallerCacheEvictsAndClearCacheEmptiesIt() {
        val source = "flowchart TD\n  cfgA --> cfgB\n"
        val r = request(source)
        val key = MermaidRendering.key(r, measurer, style)
        assertTrue(RenderPipeline.renderComplete(source, measurer, style) is RenderResult.Ready)
        assertNotNull(RenderPipeline.quick(r, key))
        assertTrue(RenderPipeline.hasParse(source))
        MermaidConfiguration.clearCache()
        assertNull(RenderPipeline.quick(r, key))
        assertFalse(RenderPipeline.hasParse(source))
        MermaidConfiguration.cacheSize = 0
        assertTrue(RenderPipeline.renderComplete(source, measurer, style) is RenderResult.Ready)
        assertNull(RenderPipeline.quick(r, key))
        assertEquals(0, MermaidConfiguration.cacheSize)
    }

    @Test
    fun theDefaultWorkBudgetIsTheViewsRenderBudget() {
        assertEquals(50_000_000L, MermaidConfiguration.workBudget)
        assertEquals(50_000_000L, RenderLimits.DEFAULT.workBudget)
        assertEquals(Control.DEFAULT_WORK_BUDGET, MermaidConfiguration.workBudget)
        MermaidConfiguration.workBudget = null
        assertEquals(Control.UNLIMITED, RenderLimits.DEFAULT.workBudget)
        MermaidConfiguration.workBudget = 7L
        assertEquals(7L, RenderLimits.DEFAULT.workBudget)
    }

    @Test
    fun aRenderOverTheWorkBudgetFailsWithMF3004() {
        MermaidConfiguration.workBudget = 1L
        val r = request("flowchart TD\n  budgetA --> budgetB\n")
        val result = runBlocking { MermaidRendering.renderResult(r, measurer, style) }
        result as RenderResult.Failed
        assertEquals(DiagnosticCode.WORK_BUDGET_EXCEEDED, result.diagnostics.last().code)
    }

    @Test
    fun theWordsCanBeReplaced() {
        val diagram = (RenderPipeline.renderComplete("pie\n  \"a\" : 1\n  \"b\" : 2\n", measurer, style) as RenderResult.Ready).diagram
        assertEquals("Pie chart, 2 slices", diagram.accessibilityLabel)
        MermaidConfiguration.strings = object : MermaidStrings() {
            override fun summary(summary: DiagramSummary): String = "Kuchendiagramm, ${summary.counts.first().count} Stücke"

            override fun roleDescription(element: MermaidElement): String = "Stück"

            override val zoomIn: String get() = "Vergrößern"
        }
        assertEquals("Kuchendiagramm, 2 Stücke", diagram.accessibilityLabel)
        assertEquals("Kuchendiagramm, 2 Stücke", diagram.contentDescription)
        assertEquals("Stück", MermaidConfiguration.strings.roleDescription(diagram.elements[0]))
        assertEquals("Vergrößern", MermaidConfiguration.strings.zoomIn)
        assertEquals("Zoom out", MermaidConfiguration.strings.zoomOut)
        val failure = MermaidFailure(emptyList())
        assertEquals("Diagram error. Could not draw the diagram", MermaidConfiguration.strings.failure(failure))
        assertEquals("Drawing…", MermaidConfiguration.strings.drawing)
    }
}
