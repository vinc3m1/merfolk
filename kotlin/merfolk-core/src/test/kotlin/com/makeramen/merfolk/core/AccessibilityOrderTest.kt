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
}
