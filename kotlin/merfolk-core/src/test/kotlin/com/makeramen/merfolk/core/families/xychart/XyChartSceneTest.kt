package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

// The XY chart scene, where a fixture alone would not say what is wrong (or, for a chart too large for
// scene.json, cannot be written). Same cases, in the same order, as
// swift/Tests/MerfolkCoreTests/Families/XyChart/XyChartSceneTests.swift.
class XyChartSceneTest {
    private fun scene(source: String, width: Double): Scene {
        val model = assertNotNull(Merfolk().parse(source).model)
        return assertNotNull(Merfolk().scene(model, TestTextMeasurer(), viewport = Viewport(WidthClass.of(width)), policy = LayoutPolicy.ADAPTIVE).scene)
    }

    /** Every text op's box with its text. */
    private fun texts(ops: List<DrawOp>, out: MutableList<Pair<String, Box>>) {
        for (op in ops) {
            when (op) {
                is DrawOp.Group -> texts(op.ops, out)
                is DrawOp.Text -> out.add(op.text to op.box)
                else -> {}
            }
        }
    }

    /** How many bar values (text in the data label colour) [ops] draw. */
    private fun barValues(ops: List<DrawOp>): Int {
        var n = 0
        for (op in ops) {
            when (op) {
                is DrawOp.Group -> n += barValues(op.ops)
                is DrawOp.Text -> if (op.color == ColorRef.Token(XyChartScene.DATA_LABEL)) n++
                else -> {}
            }
        }
        return n
    }

    @Test
    fun barValuesOnAVastChartAreDrawnAtTheLargestSize() {
        // The value's size search would start past 9e15, where Mermaid's step-by-one loop never ends (the
        // scene leaves such values out); the config's width and height are taken up to 10,000.
        for ((key, horizontal) in listOf("width" to "", "height" to " horizontal")) {
            for ((size, values) in listOf("100000000000000000000" to 1, "1e300" to 1, "700" to 1)) {
                val source = "---\nconfig:\n  xyChart:\n    $key: $size\n    showDataLabel: true\n---\nxychart-beta$horizontal\n  x-axis [a]\n  bar [5]\n"
                assertEquals(values, barValues(scene(source, Double.POSITIVE_INFINITY).ops), "$key $size")
            }
        }
    }

    @Test
    fun fittedHorizontalValuesStayApart() {
        // At 320 and 360 the values 0 to 100 along the top would run into each other; the chart is laid
        // out wider, for the view to scale down.
        val source = "xychart-beta horizontal\n  title \"Downloads by platform\"\n  x-axis [Android, iOS, Web, Desktop]\n" +
            "  y-axis \"Thousands\" 0 --> 100\n  bar \"2025\" [82, 64, 40, 18]\n  line \"2024\" [70 \"70k\", 55 \"55k\", 46 \"46k\", 20 \"20k\"]\n"
        for (width in listOf(320.0, 360.0)) {
            val s = scene(source, width)
            assertEquals(listOf(Adaptations.FIT_CHART), s.report.adaptations, "$width")
            assertTrue(s.width > width && s.width < 700.0, "$width: laid out at ${s.width}")
            val boxes = ArrayList<Pair<String, Box>>()
            texts(s.ops, boxes)
            val values = boxes.filter { (t, _) -> t.isNotEmpty() && t.length <= 3 && t.all { it in '0'..'9' } }.sortedBy { it.second.x }
            assertEquals(11, values.size, "$width: $values")
            for (k in 1 until values.size) {
                val a = values[k - 1].second
                val b = values[k].second
                assertTrue(a.x + a.width + 4.0 <= b.x + 1e-9, "$width: '${values[k - 1].first}' $a and '${values[k].first}' $b")
            }
        }
    }
}
