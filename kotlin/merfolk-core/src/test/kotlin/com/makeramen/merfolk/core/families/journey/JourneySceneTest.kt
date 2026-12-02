package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

// The user journey scene, where a fixture alone would not say what is wrong. Same cases, in the same
// order, as swift/Tests/MerfolkCoreTests/Families/Journey/JourneySceneTests.swift.
class JourneySceneTest {
    private fun scene(source: String): Pair<JourneyModel, Scene> {
        val model = assertNotNull(Merfolk().parse(source).model) as JourneyModel
        return model to assertNotNull(Merfolk().scene(model, TestTextMeasurer()).scene)
    }

    /** The fill of every circle 7 across in [id]'s group: the legend's dot, or a task's people. */
    private fun dots(s: Scene, id: String): List<Rgba?> {
        val group = s.ops.first { it is DrawOp.Group && it.elementId == id } as DrawOp.Group
        return group.ops.filter { it is DrawOp.Ellipse && it.radiusX == 7.0 }.map { ((it as DrawOp.Ellipse).fill as? ColorRef.Literal)?.color }
    }

    @Test
    fun anActorNamedProtoHasNoLegendRowButKeepsItsColour() {
        // Mermaid's `actors["__proto__"] = {…}` sets the object's prototype, so Object.keys and its legend
        // leave the name out; its dots keep the first colour, its place among the sorted names.
        val (model, s) = scene("journey\n  section Shop\n    Browse: 5: __proto__, bob\n    Pay: 3: alice, __proto__\n")
        assertEquals(listOf("__proto__", "alice", "bob"), model.actors)
        assertEquals(listOf("actor:alice", "actor:bob"), s.elements.map { it.id }.filter { it.startsWith("actor:") })
        assertEquals(JourneyFamily.elementIds(model), s.elements.map { it.id })
        val green = Rgba(0x8f, 0xbc, 0x8f, 0xff)
        val lawn = Rgba(0x7c, 0xfc, 0x00, 0xff)
        val cyan = Rgba(0x00, 0xff, 0xff, 0xff)
        assertEquals(listOf(lawn), dots(s, "actor:alice"))
        assertEquals(listOf(cyan), dots(s, "actor:bob"))
        assertEquals(listOf(green, cyan), dots(s, "task:0"))
        assertEquals(listOf(lawn, green), dots(s, "task:1"))
    }
}
