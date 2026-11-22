package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Label spans carried by the model (Markdown labels, or set by a host) through the planner, the
// measurer and the scene, and element styles' font settings. Same cases, in the same order, as
// swift/Tests/MerfolkCoreTests/StyledLabelsTests.swift.
class StyledLabelsTest {
    private val bold = TextStyle(700)
    private val italic = TextStyle(400, true)
    private val code = TextStyle(400, false, FontRole.MONOSPACE)

    private fun model(source: String): FlowchartModel = Merfolk().parse(source).model as FlowchartModel

    private fun texts(ops: List<DrawOp>, out: MutableList<DrawOp.Text> = ArrayList()): List<DrawOp.Text> {
        for (op in ops) {
            when (op) {
                is DrawOp.Group -> texts(op.ops, out)
                is DrawOp.Text -> out.add(op)
                else -> {}
            }
        }
        return out
    }

    private class Recording : TextMeasurer {
        var seen: List<TextRequest> = emptyList()
        override val fingerprint = "recording"

        override fun measure(batch: List<TextRequest>): List<TextMeasurement> {
            seen = batch
            return TestTextMeasurer().measure(batch)
        }
    }

    @Test
    fun markdownSpansReachTheMeasurerAndTheScene() {
        val recording = Recording()
        val m = model("flowchart TD\n  A[\"`**Bold** and *code*`\"] -->|\"`_via_`\"| B[plain]")
        assertEquals("Bold and code", m.nodes[0].label)
        assertEquals("**Bold** and *code*", m.nodes[0].labelMarkdown)
        val planned = Planner(Theme.NEO_LITE).run(m, recording).planned!!
        val seen = recording.seen
        assertEquals(listOf(TextSpan(0, 4, bold), TextSpan(9, 13, italic)), seen[0].spans)
        assertEquals(emptyList(), seen[1].spans)
        assertEquals(listOf(TextSpan(0, 3, italic)), seen[2].spans)

        val scene = SceneBuilder.build(planned, Theme.NEO_LITE)
        val byText = texts(scene.ops).associateBy { it.text }
        assertEquals(seen[0].spans, byText.getValue("Bold and code").spans)
        assertEquals(emptyList(), byText.getValue("plain").spans)
        assertEquals(seen[2].spans, byText.getValue("via").spans)
        // Bold "Bold" (4 x 660): 0.24 em wider than plain.
        val plain = TestTextMeasurer().measure(TextRequest("Bold and code", 14.0, 120.0)).width
        assertEquals(plain + 4.0 * 60.0 * 14.0 / 1000.0, byText.getValue("Bold and code").box.width, 1e-9)
    }

    @Test
    fun hostSpansInTheModelReachTheMeasurer() {
        val recording = Recording()
        val m = model("flowchart TD\n  A[Bold and code] --> B[plain]")
        val n = m.nodes[0]
        val spans = listOf(TextSpan(0, 4, bold), TextSpan(9, 13, code))
        val styled = FlowchartModel(
            m.direction,
            listOf(FlowNode(n.id, n.elementId, n.label, n.shape, n.range, n.parent, labelSpans = spans), m.nodes[1]),
            m.edges,
        )
        Planner(Theme.NEO_LITE).run(styled, recording)
        assertEquals(spans, recording.seen[0].spans)
    }

    @Test
    fun labelsDifferingOnlyInSpansAreMeasuredApart() {
        val m = model("flowchart TD\n  A[\"`Same`\"] --> B[\"`**Same**`\"]")
        val batch = Planner.labelBatch(m, Theme.NEO_LITE.metrics)
        assertEquals(2, batch.requests.size)
        assertEquals(listOf(0, 1), batch.nodeRequest)
        assertEquals(1, Planner.labelBatch(model("flowchart TD\n  A[Same] --> B[Same]"), Theme.NEO_LITE.metrics).requests.size)
    }

    @Test
    fun elementStylesSetTheLabelFont() {
        val recording = Recording()
        val m = model(
            "flowchart TD\n  A[\"`a *b*`\"] --> B[plain]\n  classDef big font-size:20px,font-weight:bold\n" +
                "  class A big\n  style B font-style:italic",
        )
        Planner(Theme.NEO_LITE).run(m, recording)
        val a = recording.seen[0]
        assertEquals(20.0, a.size)
        assertEquals(700, a.weight)
        // The emphasis keeps the element's weight.
        assertEquals(listOf(TextSpan(2, 3, TextStyle(700, true))), a.spans)
        val b = recording.seen[1]
        assertEquals(14.0, b.size)
        assertEquals(listOf(TextSpan(0, 5, italic)), b.spans)
    }

    @Test
    fun markdownLabelsWrapUnlessTheConfigSaysNot() {
        val wraps = Planner.labelBatch(model("flowchart TD\n  A[\"`a b`\"]"), Theme.NEO_LITE.metrics)
        assertEquals(Theme.NEO_LITE.metrics.nodeLabelMaxWidth, wraps.requests[0].maxWidth)
        val config = "%%{init: {\"markdownAutoWrap\": false}}%%\n"
        val keeps = Planner.labelBatch(model(config + "flowchart TD\n  A[\"`a b`\"] --> B[c d]"), Theme.NEO_LITE.metrics)
        assertEquals(Double.POSITIVE_INFINITY, keeps.requests[0].maxWidth)
        // Plain labels still wrap.
        assertEquals(Theme.NEO_LITE.metrics.nodeLabelMaxWidth, keeps.requests[1].maxWidth)
    }

    @Test
    fun rightToLeftLinesReachTheScene() {
        val planned = Planner(Theme.NEO_LITE).run(model("flowchart TD\n  A[שלום עולם] --> B[abc]"), TestTextMeasurer()).planned!!
        val byText = texts(SceneBuilder.build(planned, Theme.NEO_LITE).ops).associateBy { it.text }
        val hebrew = byText.getValue("שלום עולם")
        assertTrue(hebrew.lines.all { it.rtl })
        assertEquals(TextDirection.AUTO, hebrew.direction)
        // The box is the same either way: lines are still centred from their left edge.
        assertEquals(hebrew.box.x, hebrew.lines[0].x, 1e-9)
        assertTrue(byText.getValue("abc").lines.none { it.rtl })
    }
}
