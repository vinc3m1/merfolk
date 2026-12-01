package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

// The ER scene, where a fixture alone would not say what is wrong. Same cases, in the same order, as
// swift/Tests/MerfolkCoreTests/Families/Er/ErSceneTests.swift.
class ErSceneTest {
    private fun scene(source: String): Scene {
        val model = assertNotNull(Merfolk().parse(source).model)
        return assertNotNull(Merfolk().scene(model, TestTextMeasurer(), viewport = Viewport.UNBOUNDED, policy = LayoutPolicy.ADAPTIVE).scene)
    }

    @Test
    fun aDirectionTheLayoutDropsMovesNoSelfRelationship() {
        // A relationship crosses subgraph S's border, so the layout drops S's `direction LR` (Mermaid's
        // rule): NODE is sized for its self-relationships and they are drawn as if S had no direction,
        // out of NODE's side, one band each along its height.
        val body = "NODE ||--o{ NODE : \"a\"\nNODE ||--o{ NODE : \"b\"\nNODE ||--o{ NODE : \"c\"\nend\nNODE ||--|| OTHER : uses\n"
        val crossed = scene("erDiagram\nsubgraph S\ndirection LR\n$body")
        val plain = scene("erDiagram\nsubgraph S\n$body")
        assertEquals(plain.elements.map { it.id to it.bounds }, crossed.elements.map { it.id to it.bounds })
        assertEquals(plain.elements.map { it.id to it.labelBounds }, crossed.elements.map { it.id to it.labelBounds })
        val node = crossed.elements.first { it.id == "node:NODE" }.bounds
        val labels = crossed.elements.filter { it.id.startsWith("edge:NODE--NODE") }.map { assertNotNull(it.labelBounds) }
        assertEquals(3, labels.size)
        for (k in labels.indices) {
            val l = labels[k]
            assertTrue(l.x > node.x + node.width, "loop $k's label $l is not beside $node")
            assertTrue(l.y >= node.y && l.y + l.height <= node.y + node.height, "loop $k's label $l is not along $node")
            if (k > 0) assertTrue(labels[k - 1].y + labels[k - 1].height <= l.y, "loop $k's label $l overlaps ${labels[k - 1]}")
        }
    }
}
