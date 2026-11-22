package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

// Scene.accessibilityOrder: the element table in reading order.
class AccessibilityOrderTest {
    private fun scene(source: String): Scene {
        val model = Merfolk().parse(source, ParseMode.LENIENT).model ?: fail("no model")
        return Merfolk().scene(model, TestTextMeasurer()).scene ?: fail("no scene")
    }

    @Test
    fun nodesByRankAndPositionThenEdgesInModelOrder() {
        // C is declared before B but sits in a later rank; D shares B's rank to its right.
        val s = scene("flowchart TD\n  C\n  A --> B\n  B --> C\n  A --> D\n")
        assertEquals(
            listOf("node:A", "node:B", "node:D", "node:C", "edge:A->B#0", "edge:B->C#0", "edge:A->D#0"),
            s.accessibilityOrder().map { it.id },
        )
        assertEquals(s.elements.indices.toList(), s.accessibilityOrder().map { it.accessibilityOrder })
    }

    @Test
    fun theTableItselfStaysInModelOrder() {
        // Reading follows the flow (rank 0 first), not declaration order.
        val s = scene("flowchart BT\n  B\n  A --> B\n")
        assertEquals(listOf("node:B", "node:A", "edge:A->B#0"), s.elements.map { it.id })
        assertEquals(listOf("node:A", "node:B", "edge:A->B#0"), s.accessibilityOrder().map { it.id })
    }

    @Test
    fun aClusterIsReadBeforeWhatItHolds() {
        // x is declared first but sits below the cluster; the cluster reads as one item in its row.
        val s = scene("flowchart TD\n  x\n  top --> s1\n  subgraph g [Group]\n    s2\n    s1 --> s2\n  end\n  s2 --> x\n")
        assertEquals(
            listOf("node:top", "cluster:g", "node:s1", "node:s2", "node:x", "edge:top->s1#0", "edge:s1->s2#0", "edge:s2->x#0"),
            s.accessibilityOrder().map { it.id },
        )
        val g = s.elements.first { it.id == "cluster:g" }
        assertEquals("Group", g.accessibilityLabel)
        assertEquals(ElementKind.CLUSTER, g.kind)
        assertEquals("cluster:g", s.elements.first { it.id == "node:s1" }.parent)
    }
}
