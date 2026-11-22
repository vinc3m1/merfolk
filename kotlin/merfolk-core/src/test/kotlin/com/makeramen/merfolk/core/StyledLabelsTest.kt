package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Label spans from LabelStyles through the planner, the measurer and the scene. Same cases, in the
// same order, as swift/Tests/MerfolkCoreTests/StyledLabelsTests.swift.
class StyledLabelsTest {
    private val bold = TextStyle(700)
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

    @Test
    fun spansReachTheMeasurerAndTheScene() {
        var seen: List<TextRequest> = emptyList()
        val recording = object : TextMeasurer {
            override val fingerprint = "recording"

            override fun measure(batch: List<TextRequest>): List<TextMeasurement> {
                seen = batch
                return TestTextMeasurer().measure(batch)
            }
        }
        val m = model("flowchart TD\n  A[Bold and code] -->|via| B[plain]")
        val styles = LabelStyles(
            nodeSpans = listOf(listOf(TextSpan(0, 4, bold), TextSpan(9, 13, code))),
            edgeSpans = listOf(listOf(TextSpan(0, 3, TextStyle(400, true)))),
        )
        val planned = Planner(Theme.NEO_LITE).run(m, recording, styles = styles).planned!!
        assertEquals(listOf(TextSpan(0, 4, bold), TextSpan(9, 13, code)), seen[0].spans)
        assertEquals(emptyList(), seen[1].spans)
        assertEquals(listOf(TextSpan(0, 3, TextStyle(400, true))), seen[2].spans)

        val scene = SceneBuilder.build(planned, Theme.NEO_LITE)
        val byText = texts(scene.ops).associateBy { it.text }
        assertEquals(seen[0].spans, byText.getValue("Bold and code").spans)
        assertEquals(emptyList(), byText.getValue("plain").spans)
        assertEquals(seen[2].spans, byText.getValue("via").spans)
        // Bold "Bold" (4 x 660) and monospace "code" (4 x 600): 1.1 em wider than plain.
        val plain = TestTextMeasurer().measure(TextRequest("Bold and code", 14.0, 120.0)).width
        assertEquals(plain + 4.0 * 60.0 * 14.0 / 1000.0, byText.getValue("Bold and code").box.width, 1e-9)
    }

    @Test
    fun labelsDifferingOnlyInSpansAreMeasuredApart() {
        val m = model("flowchart TD\n  A[Same] --> B[Same]")
        val styles = LabelStyles(nodeSpans = listOf(emptyList(), listOf(TextSpan(0, 4, bold))))
        val batch = Planner.labelBatch(m, Theme.NEO_LITE.metrics, styles)
        assertEquals(2, batch.requests.size)
        assertEquals(listOf(0, 1), batch.nodeRequest)
        assertEquals(1, Planner.labelBatch(m, Theme.NEO_LITE.metrics).requests.size)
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
