package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

// The flip rule every family shares (FlipPolicy.kt). Port changes line by line to
// swift/Tests/MerfolkCoreTests/Layout/FlipPolicyTests.swift.
class FlipPolicyTest {
    private val budget = 500.0
    private val flipped = AdaptationDecision.FLIPPED

    @Test
    fun withNoPriorALayoutThatFitsIsKeptAndOneThatDoesNotTriesTheTurn() {
        for (prior in listOf(null, AdaptationDecision.NONE)) {
            val p = FlipPolicy.of(true, budget, false, prior)
            assertFalse(p.priorFlipped)
            assertFalse(p.holds)
            assertTrue(p.keeps(500.0))
            assertFalse(p.tries(500.0))
            assertFalse(p.keeps(501.0))
            assertTrue(p.tries(501.0))
            // The family's test: fits the budget, or narrower than the layout not turned.
            assertTrue(p.fits(500.0))
            assertFalse(p.fits(501.0))
            assertTrue(p.narrower(599.0, 600.0))
            assertFalse(p.narrower(600.0, 600.0))
            assertFalse(p.turnsBack(400.0))
        }
    }

    @Test
    fun aTurnedDiagramStaysTurnedWhileItFitsWithTheHysteresis() {
        val p = FlipPolicy.of(true, budget, false, flipped)
        assertTrue(p.priorFlipped)
        assertFalse(p.holds)
        assertEquals(budget * 1.15, p.turnBar)
        // A turned layout up to 15% over the budget stays.
        assertTrue(p.fits(budget * 1.15))
        assertFalse(p.fits(budget * 1.15 + 1.0))
        // Narrower: a turned layout up to 15% wider than the one not turned stays.
        assertTrue(p.narrower(600.0 * 1.15 - 1.0, 600.0))
        assertFalse(p.narrower(600.0 * 1.15, 600.0))
    }

    @Test
    fun theHysteresisBandKeepsTheTurnUntilTheLayoutNotTurnedFitsWithRoomToSpare() {
        val p = FlipPolicy.of(true, budget, false, flipped)
        val stay = budget / 1.15
        assertEquals(stay, p.stayBar)
        // Fits the budget, but not 15% under it: the turn is tried again.
        assertFalse(p.keeps(stay + 1.0))
        assertTrue(p.tries(stay + 1.0))
        assertFalse(p.keeps(budget))
        // With room to spare: turned back.
        assertTrue(p.keeps(stay))
        assertFalse(p.tries(stay))
    }

    @Test
    fun aTurnThatCannotStayTurnsBackWhenTheLayoutNotTurnedFitsAtAll() {
        val p = FlipPolicy.of(true, budget, false, flipped)
        assertTrue(p.turnsBack(budget))
        assertFalse(p.turnsBack(budget + 1.0))
    }

    @Test
    fun aTurnHoldsWhileStreamingWhateverTheWidths() {
        val p = FlipPolicy.of(true, budget, true, flipped)
        assertTrue(p.holds)
        assertFalse(p.keeps(1.0))
        assertTrue(p.tries(1.0))
        assertTrue(p.narrower(10_000.0, 1.0))
        // Streaming with no earlier turn holds nothing.
        val fresh = FlipPolicy.of(true, budget, true, null)
        assertFalse(fresh.holds)
        assertTrue(fresh.keeps(budget))
    }

    @Test
    fun aDiagramThatCannotTurnOrAnUnboundedWidthIgnoresThePrior() {
        for (p in listOf(FlipPolicy.of(false, budget, true, flipped), FlipPolicy.of(true, Double.POSITIVE_INFINITY, true, flipped))) {
            assertFalse(p.canFlip)
            assertFalse(p.priorFlipped)
            assertFalse(p.holds)
            assertFalse(p.tries(1e9))
            assertFalse(p.turnsBack(1.0))
        }
        assertEquals(budget, FlipPolicy.of(false, budget, false, flipped).stayBar)
    }
}
