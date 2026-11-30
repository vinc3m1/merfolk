package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

// The requirement scene's turn across renders (FlipPolicy.kt). Same cases, in the same order, as
// swift/Tests/MerfolkCoreTests/Families/Requirement/RequirementSceneTests.swift.
class RequirementSceneTest {
    private val across = "requirementDiagram\ndirection LR\nrequirement upload {\nid: \"REQ-1\"\n" +
        "text: \"A signed-in user can upload a photo of up to twenty megabytes from the camera roll\"\n}\n" +
        "functionalRequirement resize {\nid: \"REQ-2\"\ntext: \"Uploaded photos are resized to three widths before they are stored\"\n}\n" +
        "element uploader {\ntype: \"iOS and Android module\"\n}\nelement pipeline {\ntype: service\n}\n" +
        "uploader - satisfies -> upload\npipeline - satisfies -> resize\nupload - derives -> resize\n"

    private fun flipped(width: Double, prior: AdaptationDecision? = null, streaming: Boolean = false): Boolean {
        val merfolk = Merfolk()
        val model = assertNotNull(merfolk.parse(across).model)
        val viewport = Viewport(WidthClass.of(width), streaming = streaming)
        return assertNotNull(merfolk.scene(model, TestTextMeasurer(), viewport = viewport, policy = LayoutPolicy.ADAPTIVE, prior = prior).scene).report.decision.flipped
    }

    @Test
    fun aDiagramTurnedOnAPhoneTurnsBackWhenWidened() {
        assertTrue(flipped(360.0))
        assertFalse(flipped(2048.0))
        // It was laid out turned whatever the width once it had turned.
        assertFalse(flipped(2048.0, AdaptationDecision.FLIPPED))
        assertTrue(flipped(360.0, AdaptationDecision.NONE))
        // While streaming the turn holds.
        assertTrue(flipped(2048.0, AdaptationDecision.FLIPPED, streaming = true))
    }
}
