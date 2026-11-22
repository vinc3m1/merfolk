package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

// The XY chart scene, where a fixture alone would not say what is wrong (or, for a chart too large for
// scene.json, cannot be written). Same cases, in the same order, as
// swift/Tests/MerfolkCoreTests/XyChartSceneTests.swift.
class XyChartSceneTest {
    private fun scene(source: String, width: Double): Scene {
        val model = assertNotNull(Merfolk().parse(source).model)
        return assertNotNull(Merfolk().scene(model, TestTextMeasurer(), viewport = Viewport(WidthClass.of(width)), policy = LayoutPolicy.ADAPTIVE).scene)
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
    fun barValuesOnAVastChartAreLeftOut() {
        // The value's size search would start past 9e15, where Mermaid's step-by-one loop never ends.
        for ((key, horizontal) in listOf("width" to "", "height" to " horizontal")) {
            for ((size, values) in listOf("100000000000000000000" to 0, "1e300" to 0, "700" to 1)) {
                val source = "---\nconfig:\n  xyChart:\n    $key: $size\n    showDataLabel: true\n---\nxychart-beta$horizontal\n  x-axis [a]\n  bar [5]\n"
                assertEquals(values, barValues(scene(source, Double.POSITIVE_INFINITY).ops), "$key $size")
            }
        }
    }
}
