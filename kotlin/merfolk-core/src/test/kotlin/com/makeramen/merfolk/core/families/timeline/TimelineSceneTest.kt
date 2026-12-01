package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

// Timeline scenes under the test measurer. Same cases, in the same order, as
// swift/Tests/MerfolkCoreTests/Families/Timeline/TimelineSceneTests.swift.
class TimelineSceneTest {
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
    fun aLabelBreaksAsTheColumnItWidenedToAfterMeasuring() {
        // The word widens the column past 216 after the labels were measured at 216; the second
        // label (277 wide on one line) is measured again at the final width, so it keeps to one line.
        val merfolk = Merfolk()
        val model = assertNotNull(merfolk.parse("timeline\nPneumonoultramicroscopicsilicovolcanoconiosis\none two three four five six seven").model)
        val scene = assertNotNull(merfolk.scene(model, TestTextMeasurer()).scene)
        val byText = texts(scene.ops).associateBy { it.text }
        val word = byText.getValue("Pneumonoultramicroscopicsilicovolcanoconiosis")
        val label = byText.getValue("one two three four five six seven")
        assertEquals(1, label.lines.size)
        assertEquals(277.2, label.lines[0].width, 1e-9)
        assertEquals(word.box.height, label.box.height)
    }
}
