package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

// The packet scene, where a fixture alone would not say what is wrong (or would be too large to
// keep). Same cases, in the same order, as swift/Tests/MerfolkCoreTests/Families/Packet/PacketSceneTests.swift.
class PacketSceneTest {
    private fun scene(source: String, width: Double, policy: LayoutPolicy, merfolk: Merfolk = Merfolk()): Scene {
        val model = assertNotNull(merfolk.parse(source).model)
        return assertNotNull(merfolk.scene(model, TestTextMeasurer(), viewport = Viewport(WidthClass.of(width)), policy = policy).scene)
    }

    @Test
    fun narrowerRowsPastMermaidsRowCapKeepEveryField() {
        // 61,440 bits: 1,920 rows of 32 as authored, more than 10,000 rows of 4 on a narrow view.
        val source = buildString {
            append("packet\n")
            for (i in 0 until 60) append("+1024: \"f$i\"\n")
        }
        for ((width, policy) in listOf(200.0 to LayoutPolicy.ADAPTIVE, 200.0 to LayoutPolicy.AS_AUTHORED, 358.0 to LayoutPolicy.ADAPTIVE)) {
            val s = scene(source, width, policy)
            assertEquals((0 until 60).map { "field:$it" }, s.elements.map { it.id }, "$width $policy")
        }
        val adapted = scene(source, 200.0, LayoutPolicy.ADAPTIVE)
        assertEquals(listOf(Adaptations.SPLIT_ROWS), adapted.report.adaptations)
        val estimated = EstimatedSize.of(Merfolk().parse(source).model, Viewport(WidthClass.of(200.0)), LayoutPolicy.ADAPTIVE)
        assertEquals(adapted.width, estimated.width)
        assertEquals(adapted.height, estimated.height)
    }

    @Test
    fun narrowerRowsStopWhereMermaidsRowsStop() {
        // A field far past Mermaid's 10,000 rows (with room for that many pieces): Mermaid packs only
        // the 80,000 bits its rows of 8 reach, and the rows of 4 drawn on a narrow view reach the same
        // bits, 20,000 of them, not the field's end.
        val merfolk = Merfolk(Limits(maxNodes = 20_000))
        val source = "---\nconfig:\n  packet:\n    bitsPerRow: 8\n---\npacket\n0-4294967295: \"huge\"\n"
        val model = assertNotNull(merfolk.parse(source).model) as PacketModel
        assertEquals(10_000, model.rows.size)
        val authored = scene(source, 200.0, LayoutPolicy.AS_AUTHORED, merfolk)
        val adapted = scene(source, 200.0, LayoutPolicy.ADAPTIVE, merfolk)
        assertEquals(listOf("field:0"), authored.elements.map { it.id })
        assertEquals(listOf("field:0"), adapted.elements.map { it.id })
        assertEquals(listOf(Adaptations.SPLIT_ROWS), adapted.report.adaptations)
        val total = model.rowHeight + model.paddingY + 10.0
        assertEquals(total * 20_001.0 - model.rowHeight, adapted.height)
        val estimated = EstimatedSize.of(model, Viewport(WidthClass.of(200.0)), LayoutPolicy.ADAPTIVE)
        assertEquals(adapted.height, estimated.height)
    }
}
