package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

// The quadrant chart scene, where a fixture alone would not say what is wrong. Same cases, in the
// same order, as swift/Tests/MerfolkCoreTests/Families/Quadrant/QuadrantSceneTests.swift.
class QuadrantSceneTest {
    private fun scene(source: String, width: Double): Scene {
        val model = assertNotNull(Merfolk().parse(source).model)
        return assertNotNull(Merfolk().scene(model, TestTextMeasurer(), viewport = Viewport(WidthClass.of(width)), policy = LayoutPolicy.ADAPTIVE).scene)
    }

    /** Every text op's box as drawn (a turned op's box turned), with its text. */
    private fun texts(ops: List<DrawOp>, out: MutableList<Pair<String, Box>>) {
        for (op in ops) {
            when (op) {
                is DrawOp.Group -> texts(op.ops, out)
                is DrawOp.Text -> {
                    val b = op.box
                    if (op.rotation == null) {
                        out.add(op.text to b)
                    } else {
                        val cx = b.x + b.width / 2.0
                        val cy = b.y + b.height / 2.0
                        out.add(op.text to Box(cx - b.height / 2.0, cy - b.width / 2.0, b.height, b.width))
                    }
                }
                else -> {}
            }
        }
    }

    @Test
    fun fittedLabelsStayApartAndOnTheCanvas() {
        // The y-axis labels wrap and widen their band, so the plot narrows: the other labels wrap
        // again at the narrower plot's room, and the plot grows down to hold the y-axis and quadrant labels.
        val source = "quadrantChart\n  title Reach and engagement of the spring campaign\n" +
            "  x-axis Very low reach of the ads --> Very high reach of the ads\n" +
            "  y-axis Low --> High interest over a long label\n" +
            "  quadrant-1 We should expand right now please\n  quadrant-2 Promote it a bit more\n" +
            "  quadrant-3 Look at it again\n  quadrant-4 May be made better\n"
        for (width in listOf(240.0, 280.0, 320.0)) {
            val s = scene(source, width)
            assertEquals(listOf(Adaptations.FIT_CHART), s.report.adaptations, "$width")
            val boxes = ArrayList<Pair<String, Box>>()
            texts(s.ops, boxes)
            val e = 1e-9
            for ((text, b) in boxes) {
                assertTrue(b.x >= -e && b.y >= -e && b.x + b.width <= s.width + e && b.y + b.height <= s.height + e, "$width: '$text' $b off the ${s.width} × ${s.height} canvas")
            }
            for (i in boxes.indices) {
                for (j in i + 1 until boxes.size) {
                    val (ta, a) = boxes[i]
                    val (tb, b) = boxes[j]
                    val apart = a.x + a.width <= b.x + e || b.x + b.width <= a.x + e || a.y + a.height <= b.y + e || b.y + b.height <= a.y + e
                    assertTrue(apart, "$width: '$ta' $a crosses '$tb' $b")
                }
            }
            // Each quadrant label stays in its quadrant.
            for (k in 1..4) {
                val group = s.ops.filterIsInstance<DrawOp.Group>().first { it.elementId == "quadrant:$k" }
                val rect = group.ops.filterIsInstance<DrawOp.Rect>().first()
                val label = group.ops.filterIsInstance<DrawOp.Text>().first().box
                assertTrue(label.x >= rect.x - e && label.x + label.width <= rect.x + rect.width + e, "$width: quadrant $k label $label outside ${rect.x} to ${rect.x + rect.width}")
            }
        }
    }

    @Test
    fun aPlotTooSmallOrAWordTooWideStaysAsAuthored() {
        // At 160 the wrapped y-axis labels would leave a plot under 120 a side; at 240 `Extremely` is
        // wider than its half of the plot. Both keep Mermaid's 500, and the view pans; at 320 it fits.
        val source = "quadrantChart\n  x-axis Very low reach --> Extremely high reach\n  y-axis Low engagement of all --> High engagement over a long label\n  quadrant-1 Expand\n"
        // Measured once fitted, (at 240) again at the narrower plot, and once more as authored.
        for ((width, rounds) in listOf(160.0 to 2, 240.0 to 3)) {
            val s = scene(source, width)
            assertEquals(emptyList(), s.report.adaptations, "$width")
            assertEquals(500.0, s.width, "$width")
            assertEquals(500.0, s.height, "$width")
            assertTrue(!s.report.fits, "$width")
            assertEquals(rounds, s.report.measureRounds, "$width")
        }
        assertEquals(listOf(Adaptations.FIT_CHART), scene(source, 320.0).report.adaptations)
    }
}
