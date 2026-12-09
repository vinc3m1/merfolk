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

    @Test
    fun aFontSizeIsACssSizeInMerfolksUnits() {
        // px or no unit as written, em 14 and ex 7 (so Mermaid's default title, 4ex, is 28); anything
        // else is not a size.
        assertEquals(28.0, JourneyConfigSection.cssSize("4ex"))
        assertEquals(28.0, JourneyConfigSection.cssSize("2em"))
        assertEquals(30.0, JourneyConfigSection.cssSize(" 30PX "))
        assertEquals(12.5, JourneyConfigSection.cssSize("12.5"))
        assertEquals(null, JourneyConfigSection.cssSize("1e1px"))
        assertEquals(null, JourneyConfigSection.cssSize("1.2.3"))
        assertEquals(null, JourneyConfigSection.cssSize("px"))
        assertEquals(null, JourneyConfigSection.cssSize("large"))
    }

    @Test
    fun textPlacementOtherThanFoOrOldIsTspan() {
        // svgDraw's `textPlacement === 'fo' ? byFo : textPlacement === 'old' ? byText : byTspan`.
        fun placement(value: String): String {
            val model = assertNotNull(Merfolk().parse("%%{init: {\"journey\": {\"textPlacement\": $value}}}%%\njourney\n  T: 5: Me\n").model) as JourneyModel
            return model.settings.textPlacement
        }
        assertEquals("fo", placement("\"fo\""))
        assertEquals("old", placement("\"old\""))
        assertEquals("tspan", placement("\"tspan\""))
        assertEquals("tspan", placement("\"FO\""))
        assertEquals("tspan", placement("3"))
        assertEquals("tspan", placement("true"))
    }

    @Test
    fun tspanLinesAreTaskFontSizeApartAboutTheMiddle() {
        val (_, s) = scene("---\nconfig:\n  journey:\n    textPlacement: tspan\n    taskFontSize: 20\n---\njourney\n  A<br>B<br/>C: 5: Me\n")
        val group = s.ops.first { it is DrawOp.Group && it.elementId == "task:0" } as DrawOp.Group
        val rect = group.ops.first { it is DrawOp.Rect } as DrawOp.Rect
        val texts = group.ops.filterIsInstance<DrawOp.Text>()
        assertEquals(listOf("A", "B", "C"), texts.map { it.text })
        val middle = rect.y + rect.height / 2.0
        val expected = listOf(middle - 20.0, middle, middle + 20.0)
        for (k in texts.indices) assertEquals(expected[k], texts[k].box.y + texts[k].box.height / 2.0, 1e-9)
        for (t in texts) assertEquals(20.0, t.size)
    }
}
