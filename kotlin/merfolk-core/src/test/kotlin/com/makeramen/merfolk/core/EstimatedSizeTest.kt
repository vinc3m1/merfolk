package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

// The placeholder size guess.
class EstimatedSizeTest {
    private val merfolk = Merfolk()

    @Test
    fun nothingToDrawIsZero() {
        assertEquals(EstimatedSize.ZERO, merfolk.estimatedSize(""))
        assertEquals(EstimatedSize.ZERO, merfolk.estimatedSize("flowchart TD\n"))
        assertEquals(EstimatedSize.ZERO, merfolk.estimatedSize("pie title Pets\n"))
    }

    @Test
    fun aChainIsOneColumnOfRanks() {
        // Three nodes, one column: 8 + 152 + 8 wide; 8 + 3 × 41.5 + 2 × 48 + 8 tall.
        assertEquals(EstimatedSize(168.0, 236.5), merfolk.estimatedSize("flowchart TD\n  A --> B --> C\n"))
        // LR swaps the axes.
        assertEquals(EstimatedSize(568.0, 57.5), merfolk.estimatedSize("flowchart LR\n  A --> B --> C\n"))
    }

    @Test
    fun labelledEdgesAddRoomBetweenRanks() {
        val plain = merfolk.estimatedSize("flowchart TD\n  A --> B\n")
        val labelled = merfolk.estimatedSize("flowchart TD\n  A -->|yes| B\n")
        assertEquals(17.5, labelled.height - plain.height)
        assertEquals(plain.width, labelled.width)
    }

    @Test
    fun manyNodesSpreadIntoColumns() {
        val text = StringBuilder("flowchart TD\n")
        for (i in 0 until 13) text.append("  n$i\n")
        // Thirteen nodes: three side by side, five ranks.
        val size = merfolk.estimatedSize(text.toString())
        assertEquals(8.0 + 3 * 152.0 + 2 * 40.0 + 8.0, size.width)
        assertEquals(8.0 + 5 * 41.5 + 4 * 48.0 + 8.0, size.height)
    }

    @Test
    fun fittingScalesDownNeverUp() {
        val natural = merfolk.estimatedSize("flowchart LR\n  A --> B --> C\n")
        assertSame(natural, natural.fitted(1000.0))
        assertSame(natural, natural.fitted(Double.POSITIVE_INFINITY))
        val half = natural.fitted(284.0)
        assertEquals(284.0, half.width)
        assertEquals(28.75, half.height)
        assertEquals(half, merfolk.estimatedSize("flowchart LR\n  A --> B --> C\n", 284.0))
        assertEquals(EstimatedSize.ZERO, natural.fitted(-1.0))
        assertEquals(EstimatedSize.ZERO, natural.fitted(Double.NaN))
        assertTrue(natural.fitted(0.0).height == 0.0)
    }
}
