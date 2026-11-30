package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

// The state scene's turn across renders (FlipPolicy.kt). Same cases, in the same order, as
// swift/Tests/MerfolkCoreTests/Families/State/StateSceneTests.swift.
class StateSceneTest {
    private val chain = "stateDiagram-v2\n  direction LR\n  [*] --> Draft\n  Draft --> Review\n  Review --> Approved\n" +
        "  Approved --> Published\n  Published --> Archived\n  Archived --> [*]\n"

    private fun flipped(width: Double, prior: AdaptationDecision? = null, streaming: Boolean = false): Boolean {
        val merfolk = Merfolk()
        val model = assertNotNull(merfolk.parse(chain).model)
        val viewport = Viewport(WidthClass.of(width), streaming = streaming)
        return assertNotNull(merfolk.scene(model, TestTextMeasurer(), viewport = viewport, policy = LayoutPolicy.ADAPTIVE, prior = prior).scene).report.decision.flipped
    }

    @Test
    fun aChainTurnedOnAPhoneTurnsBackWhenWidened() {
        assertTrue(flipped(320.0))
        assertFalse(flipped(800.0))
        // It stayed turned at 800, where it fits across, when the narrower of the two was kept.
        assertFalse(flipped(800.0, AdaptationDecision.FLIPPED))
        assertTrue(flipped(320.0, AdaptationDecision.NONE))
        // While streaming the turn holds.
        assertTrue(flipped(800.0, AdaptationDecision.FLIPPED, streaming = true))
    }
}
