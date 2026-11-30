package com.makeramen.merfolk.android

import com.makeramen.merfolk.core.MermaidAdaptation
import com.makeramen.merfolk.core.MermaidAdaptationKind
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidOptions
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidStyle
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
    private val phone = MermaidLayoutTarget.of(358.0, MermaidAdaptation.ADAPTIVE)

    private fun ready(result: RenderResult): MermaidDiagram = (result as RenderResult.Ready).diagram

    private fun need(request: MermaidRequest?): MermaidRequest = request ?: throw AssertionError("no request")

    @Test
    fun targetsAreEqualWithinAWidthClass() {
        assertEquals(MermaidLayoutTarget.of(358.0, MermaidAdaptation.ADAPTIVE), MermaidLayoutTarget.of(340.0, MermaidAdaptation.ADAPTIVE))
        assertNotEquals(MermaidLayoutTarget.of(358.0, MermaidAdaptation.ADAPTIVE), MermaidLayoutTarget.of(360.0, MermaidAdaptation.ADAPTIVE))
        assertEquals("w320", phone.widthClassName)
        // Nothing to adapt is as authored, whatever the width.
        assertEquals(MermaidLayoutTarget.AS_AUTHORED, MermaidLayoutTarget.of(358.0, MermaidAdaptation.AS_AUTHORED))
        assertEquals(MermaidLayoutTarget.AS_AUTHORED, MermaidLayoutTarget.of(Double.POSITIVE_INFINITY, MermaidAdaptation.ADAPTIVE))
        assertEquals(MermaidLayoutTarget.AS_AUTHORED, MermaidLayoutTarget.of(358.0, MermaidAdaptation.ADAPTIVE, minTextSize = 0.0))
        assertNotEquals(phone, MermaidLayoutTarget.of(358.0, MermaidAdaptation.ADAPTIVE, minTextSize = 13.0))
    }

    @Test
    fun anUnboundedWidthRendersAsAuthoredAndNoWidthWaits() {
        // MeasureSpec.UNSPECIFIED (a horizontal scroll view, wrap_content in a row): as authored.
        val unbounded = availableWidth(true, 0, 2.625)
        assertEquals(Double.POSITIVE_INFINITY, unbounded!!, 0.0)
        val target = MermaidLayoutTarget.of(unbounded, MermaidAdaptation.ADAPTIVE)
        assertEquals(MermaidLayoutTarget.AS_AUTHORED, target)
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
        assertEquals(listOf(MermaidAdaptationKind.COMPACT_SPACING, MermaidAdaptationKind.FLIP_DIRECTION), adapted.adaptations)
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
        assertEquals(authored, MermaidRendering.key(request, measurer, style, MermaidLayoutTarget.AS_AUTHORED))
        assertNotEquals(authored, MermaidRendering.key(request, measurer, style, phone))
        assertEquals(MermaidRendering.key(request, measurer, style, phone), MermaidRendering.key(request, measurer, style, MermaidLayoutTarget.of(330.0, MermaidAdaptation.ADAPTIVE)))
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

    private val gantt = "gantt\n  dateFormat YYYY-MM-DD\n  todayMarker on\n  section Build\n  Parser :a1, 2024-05-01, 10d\n" +
        "  Renderer :after a1, 20d\n  section Ship\n  Release :milestone, 2024-06-10, 0d\n"

    @Test
    fun aGanttChartOnAPhoneKeepsItsTaskNamesInAPinnedColumn() {
        val d = ready(RenderPipeline.renderComplete(gantt, measurer, style, target = phone))
        assertEquals(listOf(MermaidAdaptationKind.PINNED_COLUMN), d.adaptations)
        assertTrue(d.hasStickyColumn)
        assertTrue(d.hasStickyHeader)
        val authored = ready(RenderPipeline.renderComplete(gantt, measurer, style))
        assertTrue(authored.adaptations.isEmpty())
        assertFalse(authored.hasStickyColumn)
    }

    @Test
    fun optionsCarryTheAdaptationAndTheClock() {
        val utc = java.util.TimeZone.getTimeZone("UTC")
        val options = MermaidOptions(now = 1715862896789L, timeZoneId = "UTC")
        assertEquals(MermaidLayoutTarget.of(358.0, MermaidAdaptation.ADAPTIVE, 11.0).withClock(1715862896789L, utc), options.target(358.0, 11.0))
        assertEquals(MermaidLayoutTarget.AS_AUTHORED, MermaidOptions(MermaidAdaptation.AS_AUTHORED).target(358.0, 11.0))
        assertEquals(MermaidOptions(MermaidAdaptation.TRANSCRIPT, null, "UTC"), options.withAdaptation(MermaidAdaptation.TRANSCRIPT).withNow(null))
        assertEquals(options.hashCode(), MermaidOptions(now = 1715862896789L, timeZoneId = "UTC").hashCode())
    }

    @Test
    fun theClockIsPartOfTheKeyForAGanttChartOnly() {
        val utc = java.util.TimeZone.getTimeZone("UTC")
        val now = 1715862896789L
        val clocked = phone.withClock(now, utc)
        assertNotEquals(phone, clocked)
        assertEquals(clocked, phone.withClock(now, utc))
        assertEquals(phone, phone.withClock(null))
        // Read in the zone: UTC+2 is two hours later on the wall clock.
        assertEquals(now + 7_200_000L, phone.withClock(now, java.util.TimeZone.getTimeZone("GMT+02:00")).now!!.toLong())
        val chart = need(MermaidStream().update(gantt, true)).core
        assertNotEquals(MermaidRendering.key(chart, measurer, style, phone), MermaidRendering.key(chart, measurer, style, clocked))
        val flowchart = need(MermaidStream().update(wide, true)).core
        assertEquals(MermaidRendering.key(flowchart, measurer, style, phone), MermaidRendering.key(flowchart, measurer, style, clocked))
        // The today line is drawn only with a clock.
        val withLine = ready(RenderPipeline.renderComplete(gantt, measurer, style, target = clocked))
        val without = ready(RenderPipeline.renderComplete(gantt, measurer, style, target = phone))
        assertTrue(withLine.scene.ops.size > without.scene.ops.size)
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
        val roomy = MermaidLayoutTarget.of(2048.0, MermaidAdaptation.ADAPTIVE)
        val held = MermaidRendering.key(partial.core, measurer, style, roomy, MermaidRendering.prior(partial, shown))
        assertTrue(held.priorFlipped && held.hold)
        assertTrue(ready(RenderPipeline.render(partial.core, held, measurer, style.theme(), com.makeramen.merfolk.core.Control(), partial.stream)).decision.flipped)
        val complete = need(stream.update(source, true))
        val settled = MermaidRendering.key(complete.core, measurer, style, roomy, MermaidRendering.prior(complete, shown))
        assertTrue(settled.priorFlipped)
        assertFalse(settled.hold)
        assertFalse(ready(RenderPipeline.render(complete.core, settled, measurer, style.theme(), com.makeramen.merfolk.core.Control(), complete.stream)).decision.flipped)
    }

    @Test
    fun anArchitectureDiagramGetsItsPriorAndHoldsItsTurnWhileStreaming() {
        // No direction of its own: the core, not the direction, says that it may turn.
        val source = "architecture-beta\n  service web(internet)[Web]\n  service gateway(cloud)[Gateway]\n" +
            "  service api(server)[API]\n  service queue(disk)[Queue]\n  service worker(server)[Worker]\n" +
            "  service store(database)[Store]\n  web:R --> L:gateway\n  gateway:R --> L:api\n  api:R --> L:queue\n" +
            "  queue:R --> L:worker\n  worker:R --> L:store\n"
        val stream = MermaidStream()
        val partial = need(stream.update(source, false))
        val key = MermaidRendering.key(partial.core, measurer, style, phone)
        val shown = MermaidState.Ready(ready(RenderPipeline.render(partial.core, key, measurer, style.theme(), com.makeramen.merfolk.core.Control(), partial.stream)))
        assertTrue(shown.diagram.decision.flipped)
        assertEquals(listOf(MermaidAdaptationKind.COMPACT_SPACING, MermaidAdaptationKind.TURN_GRID), shown.diagram.adaptations)
        // Wide enough for it as authored, the stream keeps the turn until it is complete.
        val roomy = MermaidLayoutTarget.of(2048.0, MermaidAdaptation.ADAPTIVE)
        val held = MermaidRendering.key(partial.core, measurer, style, roomy, MermaidRendering.prior(partial, shown))
        assertTrue(held.priorFlipped && held.hold)
        assertTrue(ready(RenderPipeline.render(partial.core, held, measurer, style.theme(), com.makeramen.merfolk.core.Control(), partial.stream)).decision.flipped)
        // Complete, it turns back.
        val complete = need(stream.update(source, true))
        val settled = MermaidRendering.key(complete.core, measurer, style, roomy, MermaidRendering.prior(complete, shown))
        assertTrue(settled.priorFlipped)
        assertFalse(settled.hold)
        assertFalse(ready(RenderPipeline.render(complete.core, settled, measurer, style.theme(), com.makeramen.merfolk.core.Control(), complete.stream)).decision.flipped)
    }
}
