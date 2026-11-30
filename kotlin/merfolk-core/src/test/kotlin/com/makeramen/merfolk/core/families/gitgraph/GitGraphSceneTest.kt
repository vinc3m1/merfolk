package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

// The git graph scene's turn across renders (FlipPolicy.kt). Same cases, in the same order, as
// swift/Tests/MerfolkCoreTests/Families/GitGraph/GitGraphSceneTests.swift.
class GitGraphSceneTest {
    private val graph = "gitGraph\n  commit id: \"init\"\n  commit id: \"setup\" tag: \"v0.1\"\n  branch develop\n  checkout develop\n" +
        "  commit id: \"feat-a\"\n  commit id: \"feat-b\"\n  checkout main\n  merge develop tag: \"v1.0\"\n  branch hotfix\n" +
        "  commit id: \"fix\"\n  checkout main\n  merge hotfix id: \"release\" tag: \"v1.0.1\"\n  checkout develop\n  commit id: \"feat-c\"\n"

    private fun flipped(width: Double, prior: AdaptationDecision? = null, streaming: Boolean = false): Boolean {
        val merfolk = Merfolk()
        val model = assertNotNull(merfolk.parse(graph).model)
        val viewport = Viewport(WidthClass.of(width), streaming = streaming)
        return assertNotNull(merfolk.scene(model, TestTextMeasurer(), viewport = viewport, policy = LayoutPolicy.ADAPTIVE, prior = prior).scene).report.decision.flipped
    }

    @Test
    fun aGraphTurnedOnAPhoneTurnsBackWhenWidened() {
        assertTrue(flipped(320.0))
        assertFalse(flipped(800.0))
        // It stayed turned when widened, when the narrower of the two was kept.
        assertFalse(flipped(800.0, AdaptationDecision.FLIPPED))
        assertTrue(flipped(320.0, AdaptationDecision.NONE))
        // While streaming the turn holds.
        assertTrue(flipped(800.0, AdaptationDecision.FLIPPED, streaming = true))
    }
}
