package com.makeramen.merfolk.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

// The adaptive planner's tier 1 (PlannerAdapt.kt) and its inputs (PlannerViewport.kt).
// Port changes line by line to swift/Tests/MerfolkCoreTests/PlannerAdaptTests.swift.
class PlannerAdaptTest {
    private val wide = "flowchart LR\n  A[Write the code] --> B[Open a pull request] --> C{Review passes?}\n" +
        "  C -->|yes| D[Merge to main] --> E([Build the release]) --> F[Ship to the store]\n" +
        "  C -->|no| G(Fix the comments) --> B\n  F --> H((Done))\n"
    private val fanOut = "flowchart TD\n  A[Collect the requirements] --> B[Design the database schema]\n" +
        "  A --> C[Sketch the user interface]\n  A --> D[Plan the deployment pipeline]\n"
    private val phone = Viewport(WidthClass.of(358.0))

    private fun model(source: String): FlowchartModel = Merfolk().parse(source).model as FlowchartModel

    private fun plan(source: String, measurer: TextMeasurer = TestTextMeasurer(), viewport: Viewport = phone, prior: AdaptationDecision? = null, control: Control = Control()): PlanOutcome =
        Planner(Theme.NEO_LITE).run(model(source), measurer, control, viewport = viewport, policy = LayoutPolicy.ADAPTIVE, prior = prior)

    /** Counts calls and requests, and can fail the [failOn]th call. */
    private class CountingMeasurer(private val failOn: Int = 0) : TextMeasurer {
        var calls = 0
        val sizes = ArrayList<Int>()
        override val fingerprint: String get() = "counting"

        override fun measure(batch: List<TextRequest>): List<TextMeasurement> {
            calls++
            sizes.add(batch.size)
            if (calls == failOn) throw IllegalStateException("measurer failed")
            return TestTextMeasurer().measure(batch)
        }
    }

    @Test
    fun widthClassesAreBandsNamedByTheirFloor() {
        assertEquals("w320", WidthClass.of(358.0).name)
        assertEquals(320.0, WidthClass.of(358.0).floor)
        assertEquals("w360", WidthClass.of(360.0).name)
        assertEquals("w160", WidthClass.of(10.0).name)
        assertEquals("w160", WidthClass.of(-5.0).name)
        assertEquals("w2048", WidthClass.of(5000.0).name)
        assertEquals(WidthClass.UNBOUNDED, WidthClass.of(Double.POSITIVE_INFINITY))
        assertEquals(WidthClass.UNBOUNDED, WidthClass.of(Double.NaN))
        assertEquals("unbounded", WidthClass.UNBOUNDED.name)
        // A small resize stays in its class: the same cache key.
        assertEquals(WidthClass.of(390.0), WidthClass.of(399.5))
        val all = WidthClass.all()
        for (i in 1 until all.size) assertTrue(all[i].floor > all[i - 1].floor)
        for (c in all) assertEquals(c, WidthClass.of(c.floor))
    }

    @Test
    fun theBudgetIsTheFloorOverTheReadableZoom() {
        assertEquals(320.0 * 14.0 / 11.0, phone.budget(14.0), 1e-9)
        assertEquals(320.0, Viewport(WidthClass.of(358.0), 20.0).budget(14.0))
        assertEquals(Double.POSITIVE_INFINITY, Viewport(WidthClass.of(358.0), 0.0).budget(14.0))
        assertEquals(Double.POSITIVE_INFINITY, Viewport.UNBOUNDED.budget(14.0))
    }

    @Test
    fun lineArithmeticMatchesTheTestMeasurer() {
        val texts = listOf(
            "A node label that is long enough to wrap onto more lines",
            "Short",
            "one-two-three four  five",
            "First line\nsecond line that is longer\n\nfourth",
            "日本語のラベルを折り返す",
            "Supercalifragilistic expialidocious words",
        )
        val measurer = TestTextMeasurer()
        for (text in texts) {
            val natural = measurer.measure(TextRequest(text, 14.0, 120.0, reportBreaks = true))
            val breaks = assertNotNull(natural.breaks)
            var width = 30.0
            while (width <= 400.0) {
                val real = measurer.measure(TextRequest(text, 14.0, width))
                val lines = LabelWrap.lines(breaks, width)
                assertEquals(real.lines.size, lines.count, "$text at $width")
                assertEquals(real.width, lines.width, 1e-9, "$text at $width")
                assertEquals(real.overflowed, lines.overflowed, "$text at $width")
                width += 7.5
            }
        }
    }

    @Test
    fun balancedLinesKeepTheCountAndNarrowTheWidest() {
        val text = "A node label that is long enough to wrap onto more lines"
        val m = TestTextMeasurer().measure(TextRequest(text, 14.0, 120.0, reportBreaks = true))
        val breaks = assertNotNull(m.breaks)
        val greedy = LabelWrap.lines(breaks, 100.0)
        val at = LabelWrap.balanced(breaks, 100.0)
        val balanced = LabelWrap.lines(breaks, at)
        assertTrue(at <= 100.0)
        assertEquals(greedy.count, balanced.count)
        assertTrue(balanced.width <= greedy.width)
    }

    @Test
    fun aDiagramThatFitsIsLeftAsAuthored() {
        val measurer = CountingMeasurer()
        val planned = assertNotNull(plan("flowchart LR\n  A --> B\n", measurer).planned)
        assertEquals(emptyList(), planned.report.adaptations)
        assertEquals(1, measurer.calls)
        assertEquals(1, planned.report.layouts)
        assertTrue(planned.report.fits)
        assertEquals(LayoutPolicy.ADAPTIVE, planned.report.policy)
    }

    @Test
    fun flippingNeedsNoSecondMeasureRound() {
        val measurer = CountingMeasurer()
        val planned = assertNotNull(plan(wide, measurer).planned)
        assertEquals(listOf(Adaptations.COMPACT_SPACING, Adaptations.FLIP_DIRECTION), planned.report.adaptations)
        assertEquals(FlowDirection.TB, planned.direction)
        assertEquals(FlowDirection.LR, planned.model.direction) // the model is never changed
        assertEquals(1, measurer.calls)
        assertTrue(planned.report.decision.flipped)
        assertTrue(planned.layout.width <= phone.budget(14.0))
    }

    @Test
    fun wrappedLabelsAreMeasuredOnceMoreOnlyThemselves() {
        val measurer = CountingMeasurer()
        val planned = assertNotNull(plan(fanOut, measurer).planned)
        assertTrue(Adaptations.WRAP_LABELS in planned.report.adaptations)
        assertEquals(2, measurer.calls)
        assertEquals(planned.report.wrappedLabels, measurer.sizes[1])
        assertEquals(2, planned.report.measureRounds)
        // The drawn labels are the measurer's, at the new wrap widths.
        for (i in planned.model.nodes.indices) {
            val request = planned.labels.requests[planned.labels.nodeRequest[i]]
            assertEquals(TestTextMeasurer().measure(request).width, planned.nodeLabels[i].width)
        }
        assertTrue(planned.layout.width <= phone.budget(14.0))
    }

    /** The test measurer, with [extra] points added to every width from the second call on. */
    private class SecondRoundWider(private val extra: Double) : TextMeasurer {
        var calls = 0
        var firstBatch = 0
        override val fingerprint: String get() = "second-round-wider"

        override fun measure(batch: List<TextRequest>): List<TextMeasurement> {
            calls++
            val measured = TestTextMeasurer().measure(batch)
            if (calls == 1) {
                firstBatch = batch.size
                return measured
            }
            return measured.map { TextMeasurement(it.width + extra, it.height, it.lines, it.overflowed, it.breaks) }
        }
    }

    @Test
    fun aSecondRoundThatDisagreesWithTheArithmeticLaysOutOnceMore() {
        // Labels whose re-wrapped widths the arithmetic gets exactly (on the test measurer, a line
        // that does not start the label can differ in the last bit, which also lays out again).
        val source = "flowchart TD\n  A[Requirements gathered first] --> B[Databases designed second]\n" +
            "  A --> C[Interfaces sketched third]\n  A --> D[Pipelines planned fourth]\n"
        val exact = assertNotNull(plan(source, SecondRoundWider(0.0)).planned)
        val measurer = SecondRoundWider(3.0)
        val planned = assertNotNull(plan(source, measurer).planned)
        assertTrue(Adaptations.WRAP_LABELS in planned.report.adaptations)
        assertEquals(2, planned.report.measureRounds)
        assertEquals(exact.report.layouts + 1, planned.report.layouts)
        assertEquals(exact.report.wrapWidth, planned.report.wrapWidth)
        // The labels kept are the measurer's: the re-wrapped ones 3 wider than the arithmetic said.
        for (i in planned.model.nodes.indices) {
            val r = planned.labels.nodeRequest[i]
            val test = TestTextMeasurer().measure(planned.labels.requests[r]).width
            assertEquals(if (r >= measurer.firstBatch) test + 3.0 else test, planned.nodeLabels[i].width)
            // The shapes are sized from them (all boxes here), at least the wrap width wide.
            val box = maxOf(planned.nodeLabels[i].width, assertNotNull(planned.report.wrapWidth))
            assertEquals(box + 2 * Theme.NEO_LITE.metrics.rectPaddingX, planned.shapes[i].width, 1e-9)
        }
        assertEquals(planned.layout.width <= phone.budget(14.0), planned.report.fits)
        for (i in planned.model.nodes.indices) assertEquals(planned.shapes[i].width, planned.layout.nodes[i].width)
        assertTrue(planned.layout.width > exact.layout.width)
    }

    @Test
    fun narrowerNodesAloneAreNotWrappedLabels() {
        val planned = assertNotNull(plan("graph LR\n  A[Request] --> B[Review] --> C[Approve]\n").planned)
        assertEquals(listOf(Adaptations.COMPACT_SPACING, Adaptations.NARROW_NODES), planned.report.adaptations)
        assertEquals(0, planned.report.wrappedLabels)
        val wrapWidth = assertNotNull(planned.report.wrapWidth)
        assertTrue(wrapWidth < Theme.NEO_LITE.metrics.nodeLabelMinWidth)
        assertEquals(1, planned.report.measureRounds)
    }

    @Test
    fun aSubgraphsOwnDirectionThatAnEdgeCrossesKeepsTheTopLevel() {
        // An edge into the subgraph drops its `direction LR` (Mermaid's rule): it is drawn as the top
        // level, so turning the top level would turn it too.
        val source = "flowchart LR\n  start[Write the code] --> a\n  subgraph S [Own direction]\n    direction LR\n" +
            "    a[Open a pull request] --> b[Review the change]\n  end\n  b --> c[Merge to main] --> d[Build the release] --> e[Ship to the store]\n"
        val planned = assertNotNull(plan(source).planned)
        assertFalse(Adaptations.FLIP_DIRECTION in planned.report.adaptations)
        assertEquals(FlowDirection.LR, planned.direction)
        assertEquals(FlowDirection.LR, planned.layout.clusters[0].direction)
        // Not crossed, it keeps its own direction and the top level may turn.
        val uncrossed = "flowchart LR\n  start[Write the code] --> S\n  subgraph S [Own direction]\n    direction LR\n" +
            "    a[Open a pull request] --> b[Review the change]\n  end\n  S --> c[Merge to main] --> d[Build the release] --> e[Ship to the store]\n"
        val turned = assertNotNull(plan(uncrossed).planned)
        assertTrue(Adaptations.FLIP_DIRECTION in turned.report.adaptations)
        assertEquals(FlowDirection.LR, turned.layout.clusters[0].direction)
    }

    @Test
    fun linksFromASubgraphStayOnItsOutlineBesideLinksThroughIt() {
        // n8's links leave g0 at n8's place on its right side, near its top once the nodes are narrowed; the six
        // links of g0 itself that leave that side before them in order did not fit above them, and Pele centred
        // them on the room there was, 10.4 points of it above the subgraph (conformance fixture
        // flowchart-phone-fit/subgraph-links-beside-links-through-it). They are squeezed into that room instead.
        val source = "flowchart LR\n  subgraph g0 [Payment kappa Cache]\n  n8\n  end\n  n8 --> n6\n  n8 --> n0\n  g0 --> m1\n  g0 --> m3\n" +
            "  g0 --> n6\n  g0 --> n3\n  n6 --> g0\n  n5 --> g0\n"
        for (width in listOf(240.0, 358.0, Double.POSITIVE_INFINITY)) {
            val planned = assertNotNull(plan(source, viewport = Viewport(WidthClass.of(width))).planned)
            if (width == 358.0) assertTrue(Adaptations.NARROW_NODES in planned.report.adaptations)
            val box = planned.layout.clusters[0].box
            for ((e, edge) in planned.model.edges.withIndex()) {
                val points = planned.layout.edges[e].points
                for ((end, p) in listOf(edge.from to points.first(), edge.to to points.last())) {
                    if (end != "g0") continue
                    val across = abs(p.x - box.x) < 1e-6 || abs(p.x - box.x - box.width) < 1e-6
                    val along = abs(p.y - box.y) < 1e-6 || abs(p.y - box.y - box.height) < 1e-6
                    val onSide = (across && p.y >= box.y - 1e-6 && p.y <= box.y + box.height + 1e-6) ||
                        (along && p.x >= box.x - 1e-6 && p.x <= box.x + box.width + 1e-6)
                    assertTrue(onSide, "at $width: edge $e's end $p is off g0's outline $box")
                }
            }
        }
    }

    @Test
    fun aFailedSecondRoundMeasuresEverythingWithTheTestMeasurer() {
        val planned = assertNotNull(plan(fanOut, CountingMeasurer(failOn = 2)).planned)
        assertTrue(planned.report.measurerFallback)
        assertTrue(Adaptations.WRAP_LABELS in planned.report.adaptations)
    }

    @Test
    fun aTopDownDiagramIsNeverFlipped() {
        val planned = assertNotNull(plan(fanOut, viewport = Viewport(WidthClass.of(160.0))).planned)
        assertFalse(Adaptations.FLIP_DIRECTION in planned.report.adaptations)
        assertFalse(planned.report.fits)
        assertEquals(FlowDirection.TB, planned.direction)
    }

    @Test
    fun theFlipHoldsWithThePriorAndWhileStreaming() {
        val roomy = Viewport(WidthClass.of(1000.0))
        assertFalse(assertNotNull(plan(wide, viewport = roomy).planned).report.decision.flipped)
        assertTrue(assertNotNull(plan(wide, viewport = roomy, prior = AdaptationDecision.FLIPPED).planned).report.decision.flipped)
        val huge = Viewport(WidthClass.of(4000.0), streaming = true)
        val held = assertNotNull(plan(wide, viewport = huge, prior = AdaptationDecision.FLIPPED).planned)
        assertTrue(held.report.decision.flipped)
        assertEquals(1, held.report.layouts)
        // Complete: it settles once, back as authored.
        val settled = assertNotNull(plan(wide, viewport = Viewport(WidthClass.of(4000.0)), prior = AdaptationDecision.FLIPPED).planned)
        assertEquals(emptyList(), settled.report.adaptations)
    }

    @Test
    fun theReadingOrderFollowsTheDrawnFlow() {
        val source = "flowchart LR\n  A[Write the code] --> B[Open a pull request] --> C[Merge to main] --> D[Build the release] --> E[Ship it]\n"
        val scene = assertNotNull(Merfolk().scene(model(source), TestTextMeasurer(), viewport = phone, policy = LayoutPolicy.ADAPTIVE).scene)
        assertTrue(scene.report.decision.flipped)
        assertEquals(listOf("node:A", "node:B", "node:C", "node:D", "node:E"), scene.accessibilityOrder().take(5).map { it.id })
    }

    @Test
    fun cancellingStopsTheAdaptivePlan() {
        var checks = 0
        val outcome = plan(wide, control = Control(isCancelled = { ++checks > 3 }))
        assertNull(outcome.planned)
        assertEquals("stopped", outcome.error)
    }

    @Test
    fun asAuthoredIgnoresTheViewport() {
        val m = model(wide)
        val authored = assertNotNull(Planner(Theme.NEO_LITE).run(m, TestTextMeasurer(), viewport = phone).planned)
        val unbounded = assertNotNull(Planner(Theme.NEO_LITE).run(m, TestTextMeasurer()).planned)
        assertEquals(emptyList(), authored.report.adaptations)
        assertEquals(unbounded.layout.width, authored.layout.width)
        assertFalse(authored.report.fits)
        assertTrue(unbounded.report.fits)
        // No break widths are asked for when nothing can adapt.
        assertTrue(authored.labels.requests.none { it.reportBreaks })
    }

    @Test
    fun familiesWithoutATranscriptDrawItAdaptive() {
        val sources = listOf(
            wide,
            "stateDiagram-v2\n  direction LR\n  [*] --> Writing --> Reviewing --> Merging --> Releasing --> Shipping --> [*]\n",
            "classDiagram\n  direction LR\n  Customer --> Order : places\n  Order *-- LineItem\n  LineItem --> Product\n  Product --> Supplier\n  Supplier --> Warehouse\n",
            "erDiagram\n  direction LR\n  CUSTOMER ||--o{ ORDER : places\n  ORDER ||--|{ LINE-ITEM : contains\n  LINE-ITEM }o--|| PRODUCT : \"refers to\"\n  PRODUCT }o--|| SUPPLIER : from\n",
        )
        for (source in sources) {
            val model = assertNotNull(Merfolk().parse(source).model)
            val adaptive = assertNotNull(Merfolk().scene(model, TestTextMeasurer(), viewport = phone, policy = LayoutPolicy.ADAPTIVE).scene)
            val transcript = assertNotNull(Merfolk().scene(model, TestTextMeasurer(), viewport = phone, policy = LayoutPolicy.TRANSCRIPT).scene)
            assertEquals(LayoutPolicy.ADAPTIVE, transcript.report.policy, source)
            assertEquals(adaptive.report.adaptations, transcript.report.adaptations, source)
            assertEquals(adaptive.width, transcript.width, source)
            assertEquals(EstimatedSize.of(model, phone, LayoutPolicy.ADAPTIVE).width, EstimatedSize.of(model, phone, LayoutPolicy.TRANSCRIPT).width, source)
        }
    }
}
