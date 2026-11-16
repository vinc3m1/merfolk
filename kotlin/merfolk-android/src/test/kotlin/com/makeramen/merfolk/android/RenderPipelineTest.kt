package com.makeramen.merfolk.android

import com.makeramen.merfolk.core.DiagnosticCode
import com.makeramen.merfolk.core.TestTextMeasurer
import com.makeramen.merfolk.core.Theme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

// The render step and the state rule, on the JVM with the core's deterministic measurer.
class RenderPipelineTest {
    private val measurer = TestTextMeasurer()
    private val style = MermaidStyle()

    private fun render(source: String): RenderResult =
        RenderPipeline.render(MermaidRendering.key(source, measurer, style), measurer, Theme.NEO_LITE) {}

    @Test
    fun aFlowchartIsReadyWithItsElementsInReadingOrder() {
        val result = render("flowchart LR\n  A[One] -->|go| B(Two)\n")
        result as RenderResult.Ready
        val d = result.diagram
        assertTrue(d.width > 0.0 && d.height > 0.0)
        assertEquals(listOf("node:A", "node:B", "edge:A->B#0"), d.elements.map { it.id })
        assertEquals(listOf(0, 1, 2), d.elements.map { it.order })
        assertEquals(MermaidElementKind.Edge, d.elements[2].kind)
        assertEquals("Flowchart, 2 nodes, 1 connection", d.summary)
        // The edge's label box is inside its bounds; nodes have none.
        val edge = d.elements[2]
        val label = edge.labelBounds
        assertNotNull(label)
        label!!
        assertTrue(label.left >= edge.left && label.left + label.width <= edge.left + edge.width + 1e-9)
        assertTrue(label.width > 0.0 && label.height > 0.0)
        assertNull(d.elements[0].labelBounds)
        val tap = MermaidTapEvent.of(edge)
        assertEquals(label, tap.labelBounds)
        assertEquals(MermaidBounds(edge.left, edge.top, edge.width, edge.height), tap.bounds)
    }

    @Test
    fun hitTestingFindsTheNodeAtItsCentre() {
        val d = (render("flowchart TD\n  A --> B\n") as RenderResult.Ready).diagram
        val a = d.elements.first { it.id == "node:A" }
        assertEquals("node:A", d.hitTest(a.left + a.width / 2, a.top + a.height / 2, 0.0)?.id)
        assertNull(d.hitTest(-100.0, -100.0, 1.0))
    }

    @Test
    fun aSecondRenderOfTheSameInputsIsACacheHitWithNoLayout() {
        val source = "flowchart TD\n  cacheA --> cacheB\n"
        val first = render(source) as RenderResult.Ready
        val builds = MermaidDebug.sceneBuilds
        val second = render(source) as RenderResult.Ready
        assertSame(first.diagram, second.diagram)
        assertEquals(builds, MermaidDebug.sceneBuilds)
        assertNotNull(RenderPipeline.peek(MermaidRendering.key(source, measurer, style)))
    }

    @Test
    fun blankAndHeaderOnlySourcesAreEmpty() {
        assertSame(RenderResult.Empty, render(""))
        assertSame(RenderResult.Empty, render("   \n"))
        assertSame(RenderResult.Empty, render("flowchart TD\n"))
    }

    @Test
    fun everyStatementSkippedFailsWithTheWarnings() {
        val result = render("flowchart TD\n  A[open label\n")
        result as RenderResult.Failed
        assertEquals(DiagnosticCode.UNTERMINATED, result.diagnostics.first().code)
    }

    @Test
    fun anErrorFails() {
        val result = render("pie title Pets\n")
        result as RenderResult.Failed
        assertEquals(DiagnosticCode.NOT_A_FLOWCHART, result.diagnostics.first().code)
    }

    @Test
    fun aFailureKeepsTheLastGoodDiagram() {
        val good = (render("flowchart TD\n  A --> B\n") as RenderResult.Ready).diagram
        val ready = MermaidRendering.next(RenderResult.Ready(good), true, MermaidState.Placeholder(0.0))
        val failed = MermaidRendering.next(render("pie\n"), true, ready)
        failed as MermaidState.Failed
        assertSame(good, failed.lastGood)
        assertTrue(failed.message.startsWith("MF1001"))
        // Failing again keeps the same last good diagram.
        val again = MermaidRendering.next(render("pie\n"), true, failed) as MermaidState.Failed
        assertSame(good, again.lastGood)
    }

    @Test
    fun errorsAreHeldBackWhileStreaming() {
        val good = (render("flowchart TD\n  A --> B\n") as RenderResult.Ready).diagram
        val ready = MermaidState.Ready(good)
        assertSame(ready, MermaidRendering.next(render("pie\n"), false, ready))
    }

    @Test
    fun theEstimateGrowsWithStatementsAndIsCapped() {
        assertEquals(0.0, RenderPipeline.estimatedHeight(""), 0.0)
        assertEquals(0.0, RenderPipeline.estimatedHeight("flowchart TD\n"), 0.0)
        val one = RenderPipeline.estimatedHeight("flowchart TD\n  A --> B\n")
        val three = RenderPipeline.estimatedHeight("flowchart TD\n  A --> B\n  B --> C\n  %% note\n  C --> D\n")
        assertTrue(three > one && one > 0.0)
        assertEquals(480.0, RenderPipeline.estimatedHeight("flowchart TD\n" + "  A --> B\n".repeat(40)), 0.0)
    }

    @Test
    fun aDifferentFontSizeIsADifferentKey() {
        val a = MermaidRendering.key("x", measurer, MermaidStyle())
        val b = MermaidRendering.key("x", measurer, MermaidStyle(fontSize = 18.0))
        val c = MermaidRendering.key("x", measurer, MermaidStyle(colorScheme = MermaidColorScheme.Dark, drawBackground = false))
        assertTrue(a != b)
        assertEquals(a, c)
    }

    @Test
    fun coloursPackAsArgb() {
        assertEquals(0x0f000000, SceneRenderer.argb(com.makeramen.merfolk.core.Rgba(0, 0, 0, 0x0f)))
        assertEquals(0xff28253d.toInt(), SceneRenderer.argb(com.makeramen.merfolk.core.Rgba(0x28, 0x25, 0x3d, 0xff)))
        assertEquals(0x0f, SceneRenderer.alpha(0x0f000000))
    }
}
