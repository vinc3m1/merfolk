package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

// The sequence diagram scene, where a fixture alone would not say what is wrong. Same cases, in the
// same order, as swift/Tests/MerfolkCoreTests/SequenceSceneTests.swift.
class SequenceSceneTest {
    private fun scene(source: String, policy: LayoutPolicy = LayoutPolicy.AS_AUTHORED): Scene {
        val model = assertNotNull(Merfolk().parse(source).model)
        val viewport = if (policy == LayoutPolicy.AS_AUTHORED) Viewport.UNBOUNDED else Viewport(WidthClass.of(360.0))
        return assertNotNull(Merfolk().scene(model, TestTextMeasurer(), viewport = viewport, policy = policy).scene)
    }

    @Test
    fun aMessageLabelSitsJustAboveItsLine() {
        // Mermaid's drawMessage: drawText at starty + 10, centred with a margin of 10, then dy 1em.
        val s = scene("sequenceDiagram\n  Alice->>Bob: Hello Bob, how are you?\n  Bob-->>Alice: Fine\n  Alice->>Alice: Self\n")
        for (e in s.elements) {
            if (!e.id.startsWith("message:")) continue
            val label = assertNotNull(e.labelBounds)
            val line = (e.hitShape as HitShape.Polyline).points[0].y
            val gap = line - (label.y + label.height)
            assertTrue(gap > 0.0 && gap <= 10.0, "${e.id}: label bottom ${label.y + label.height}, line $line")
        }
    }
}
