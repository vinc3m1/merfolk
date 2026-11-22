package com.makeramen.merfolk.android

import com.makeramen.merfolk.core.TestTextMeasurer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Views' width classes, the adaptation and the prior decision in the render step, on the JVM.
// The Swift twin is swift/Tests/MerfolkUIKitTests/LayoutTargetTests.swift.
class LayoutTargetTest {
    private val measurer = TestTextMeasurer()
    private val style = MermaidStyle()
    private val wide = "flowchart LR\n  A[Write the code] --> B[Open a pull request] --> C{Review passes?}\n" +
        "  C -->|yes| D[Merge to main] --> E([Build the release]) --> F[Ship to the store]\n" +
        "  C -->|no| G(Fix the comments) --> B\n  F --> H((Done))\n"
    private val phone = MermaidLayoutTarget.of(358.0, MermaidAdaptation.Adaptive)

    private fun ready(result: RenderResult): MermaidDiagram = (result as RenderResult.Ready).diagram

    private fun need(request: MermaidRequest?): MermaidRequest = request ?: throw AssertionError("no request")

    @Test
    fun targetsAreEqualWithinAWidthClass() {
        assertEquals(MermaidLayoutTarget.of(358.0, MermaidAdaptation.Adaptive), MermaidLayoutTarget.of(340.0, MermaidAdaptation.Adaptive))
        assertNotEquals(MermaidLayoutTarget.of(358.0, MermaidAdaptation.Adaptive), MermaidLayoutTarget.of(360.0, MermaidAdaptation.Adaptive))
        assertEquals("w320", phone.widthClassName)
        // Nothing to adapt is as authored, whatever the width.
        assertEquals(MermaidLayoutTarget.AsAuthored, MermaidLayoutTarget.of(358.0, MermaidAdaptation.AsAuthored))
        assertEquals(MermaidLayoutTarget.AsAuthored, MermaidLayoutTarget.of(Double.POSITIVE_INFINITY, MermaidAdaptation.Adaptive))
        assertEquals(MermaidLayoutTarget.AsAuthored, MermaidLayoutTarget.of(358.0, MermaidAdaptation.Adaptive, minTextSize = 0.0))
        assertNotEquals(phone, MermaidLayoutTarget.of(358.0, MermaidAdaptation.Adaptive, minTextSize = 13.0))
    }

    @Test
    fun anUnboundedWidthRendersAsAuthoredAndNoWidthWaits() {
        // MeasureSpec.UNSPECIFIED (a horizontal scroll view, wrap_content in a row): as authored.
        val unbounded = availableWidth(true, 0, 2.625)
        assertEquals(Double.POSITIVE_INFINITY, unbounded!!, 0.0)
        val target = MermaidLayoutTarget.of(unbounded, MermaidAdaptation.Adaptive)
        assertEquals(MermaidLayoutTarget.AsAuthored, target)
        val d = ready(RenderPipeline.renderComplete(wide, measurer, style, target = target))
        assertTrue(d.adaptations.isEmpty())
        // A 0dp pass is no width at all, not the narrowest class.
        assertNull(availableWidth(false, 0, 2.625))
        assertNull(availableWidth(false, -8, 2.625))
        assertEquals(358.0, availableWidth(false, 1074, 3.0)!!, 1e-9)
    }

    @Test
    fun theWideSampleRunsDownOnAPhoneAndIsReadable() {
        val adapted = ready(RenderPipeline.renderComplete(wide, measurer, style, target = phone))
        val authored = ready(RenderPipeline.renderComplete(wide, measurer, style))
        assertEquals(listOf(MermaidAdaptationKind.CompactSpacing, MermaidAdaptationKind.FlipDirection), adapted.adaptations)
        assertEquals(emptyList<MermaidAdaptationKind>(), authored.adaptations)
        // Readable at 358 dp without panning: the readable fit's zoom is at least 11 / 14.
        assertTrue(adapted.width <= 358.0 * 14.0 / 11.0)
        assertTrue(authored.width > 358.0 * 14.0 / 11.0)
        assertEquals(authored.elements.map { it.id }.sorted(), adapted.elements.map { it.id }.sorted())
    }

    @Test
    fun theTargetIsPartOfTheCacheKey() {
        val request = need(MermaidStream().update(wide, true)).core
        val authored = MermaidRendering.key(request, measurer, style)
        assertEquals(authored, MermaidRendering.key(request, measurer, style, MermaidLayoutTarget.AsAuthored))
        assertNotEquals(authored, MermaidRendering.key(request, measurer, style, phone))
        assertEquals(MermaidRendering.key(request, measurer, style, phone), MermaidRendering.key(request, measurer, style, MermaidLayoutTarget.of(330.0, MermaidAdaptation.Adaptive)))
    }

    @Test
    fun thePriorComesOnlyFromTheSameStream() {
        val stream = MermaidStream()
        val first = need(stream.update(wide, true))
        val shown = MermaidState.Ready(ready(RenderPipeline.render(first.core, MermaidRendering.key(first.core, measurer, style, phone), measurer, style.theme(), com.makeramen.merfolk.core.Control(), first.stream)))
        assertTrue(shown.diagram.decision.flipped)
        // A resize re-renders the same request: the decision is its prior.
        assertEquals(shown.diagram.decision, MermaidRendering.prior(first, shown))
        // A new source in the same view is a new stream: no prior.
        val next = need(stream.update(wide + "  H --> I\n", true))
        assertNotEquals(first.stream, next.stream)
        assertNull(MermaidRendering.prior(next, shown))
        // Nor does another view's stream inherit it, even for the same text.
        val other = need(MermaidStream().update(wide, true))
        assertNull(MermaidRendering.prior(other, shown))
    }

    @Test
    fun aStreamKeepsItsNumberUntilItIsComplete() {
        val stream = MermaidStream()
        val a = need(stream.update("flowchart LR\n  A --> B\n", false))
        val b = need(stream.update("flowchart LR\n  A --> B\n  B --> C\n", false))
        val c = need(stream.update("flowchart LR\n  A --> B\n  B --> C\n", true))
        assertEquals(a.stream, b.stream)
        assertEquals(a.stream, c.stream)
        val d = need(stream.update("flowchart LR\n  X --> Y\n", true))
        assertNotEquals(c.stream, d.stream)
    }

    @Test
    fun aFlipHoldsWhileStreamingWithThePrior() {
        val stream = MermaidStream()
        val source = wide
        val partial = need(stream.update(source, false))
        // The cut text (complete statements) renders flipped on a phone.
        val key = MermaidRendering.key(partial.core, measurer, style, phone)
        val shown = MermaidState.Ready(ready(RenderPipeline.render(partial.core, key, measurer, style.theme(), com.makeramen.merfolk.core.Control(), partial.stream)))
        assertTrue(shown.diagram.decision.flipped)
        // At a width where it would fit as authored, the stream keeps the flip until it is complete.
        val roomy = MermaidLayoutTarget.of(2048.0, MermaidAdaptation.Adaptive)
        val held = MermaidRendering.key(partial.core, measurer, style, roomy, MermaidRendering.prior(partial, shown))
        assertTrue(held.priorFlipped && held.hold)
        assertTrue(ready(RenderPipeline.render(partial.core, held, measurer, style.theme(), com.makeramen.merfolk.core.Control(), partial.stream)).decision.flipped)
        val complete = need(stream.update(source, true))
        val settled = MermaidRendering.key(complete.core, measurer, style, roomy, MermaidRendering.prior(complete, shown))
        assertTrue(settled.priorFlipped)
        assertFalse(settled.hold)
        assertFalse(ready(RenderPipeline.render(complete.core, settled, measurer, style.theme(), com.makeramen.merfolk.core.Control(), complete.stream)).decision.flipped)
    }
}
