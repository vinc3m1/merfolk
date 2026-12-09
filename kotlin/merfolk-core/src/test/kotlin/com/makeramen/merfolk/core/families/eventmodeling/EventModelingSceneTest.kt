package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

// Event modeling layout and scenes under the test measurer. Same cases, in the same order, as
// swift/Tests/MerfolkCoreTests/Families/EventModeling/EventModelingSceneTests.swift.
class EventModelingSceneTest {
    private fun model(source: String): EventModelingModel = assertIs<EventModelingModel>(assertNotNull(Merfolk().parse(source).model))

    @Test
    fun lanesFollowTheTypeAndANamespaceOpensALane() {
        val s = EventModelingLayout.structure(model("eventmodeling\ntf 01 ui A\ntf 02 cmd Cart.Add\ntf 03 evt Cart.Added\ntf 04 evt Other.Added\ntf 05 rmo R"))
        // No frame is a plain event, so there is no lane 200; lane 201 is the first past it.
        assertEquals(listOf(0, 100, 101, 201, 202), s.laneIndex.toList())
        assertEquals(listOf("UI/Automation", "Command/Read Model", "C/RM: Cart", "Stream: Cart", "Stream: Other"), s.laneLabel)
        assertEquals(listOf(0, 2, 3, 4, 1), s.laneOf.toList())
    }

    @Test
    fun relationsComeFromSourcesElseTheLastBoxInAnotherLane() {
        val s = EventModelingLayout.structure(model("eventmodeling\ntf 01 ui A\ntf 02 cmd B\ntf 03 evt C ->> 01 ->> 09\nrf 04 ui D\ntf 05 ui E"))
        // 02 from 01 (another lane); 03 from its source 01 only (09 has no box); 04 is a reset frame;
        // 05 is in the lane of 04, so from 03, the last box in another lane.
        assertEquals(listOf(0, 0, 2), s.source.toList())
        assertEquals(listOf(1, 2, 4), s.target.toList())
    }

    @Test
    fun aBoxNeverStartsOverAnEarlierBoxOfItsOwnLane() {
        // Mermaid places the third box 70 left of the event's right edge: 490, inside the first box
        // (250 to 550). Merfolk starts it 10 past that box.
        val s = EventModelingLayout.structure(model("eventmodeling\ntf 01 cmd A\ntf 02 evt B\ntf 03 cmd C"))
        val p = EventModelingLayout.authored(s, doubleArrayOf(300.0, 80.0, 80.0), doubleArrayOf(100.0, 100.0, 100.0))
        assertEquals(listOf(250.0, 480.0, 560.0), p.x.toList())
        assertEquals(560.0 + 80.0 + 10.0 + 15.0, p.laneWidth[0])
    }

    @Test
    fun theSceneHasALaneABoxAndARelationPerElement() {
        val merfolk = Merfolk()
        val m = model("eventmodeling\ntf 01 ui A\ntf 02 cmd B `json` {\"a\": 1}\ntf 03 evt C")
        val scene = assertNotNull(merfolk.scene(m, TestTextMeasurer()).scene)
        val ids = scene.elements.map { it.id }
        for (id in listOf("swimlane:0", "swimlane:100", "swimlane:200", "frame:01", "frame:02", "frame:03", "relation:0", "relation:1")) {
            assertTrue(id in ids, "$id in $ids")
        }
    }
}
