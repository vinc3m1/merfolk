package com.makeramen.merfolk.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

// The Ishikawa diagram scene, where a fixture alone would not say what is wrong. Same cases, in the same
// order, as swift/Tests/MerfolkCoreTests/Families/Ishikawa/IshikawaSceneTests.swift.
class IshikawaSceneTest {
    private fun scene(source: String, width: Double? = null, policy: LayoutPolicy = LayoutPolicy.ADAPTIVE): Scene {
        val model = assertNotNull(Merfolk().parse(source).model)
        val viewport = if (width == null) Viewport.UNBOUNDED else Viewport(WidthClass.of(width))
        return assertNotNull(Merfolk().scene(model, TestTextMeasurer(), viewport = viewport, policy = policy).scene)
    }

    private fun group(s: Scene, id: String): DrawOp.Group = s.ops.first { it is DrawOp.Group && it.elementId == id } as DrawOp.Group

    /** The first path of [id]'s group that is a line: its two ends. */
    private fun bone(s: Scene, id: String): DoubleArray {
        val p = group(s, id).ops.first { it is DrawOp.Path && it.commands.size == 2 } as DrawOp.Path
        val a = p.commands[0] as PathCommand.MoveTo
        val b = p.commands[1] as PathCommand.LineTo
        return doubleArrayOf(a.x, a.y, b.x, b.y)
    }

    private fun text(s: Scene, id: String): DrawOp.Text = group(s, id).ops.first { it is DrawOp.Text } as DrawOp.Text

    private fun near(a: Double, b: Double): Boolean = abs(a - b) < 1e-9

    private val photo = "ishikawa\n  Blurry Photo\n  Process\n    Out of focus\n    Shutter speed too slow\n  User\n    Shaky hands\n" +
        "  Equipment\n    Lens\n      Dirty lens\n      Damaged lens\n  Environment\n    Too dark\n"

    @Test
    fun causesAlternateAboveAndBelowAt82Degrees() {
        val s = scene(photo)
        val spineY = bone(s, "cause:1")[1]
        for ((id, above) in listOf("cause:1" to true, "cause:4" to false, "cause:6" to true, "cause:10" to false)) {
            val b = bone(s, id)
            assertTrue(near(b[1], spineY), "$id starts on the spine")
            assertEquals(above, b[3] < spineY, "$id's side")
            // Left and away from the spine: dx / dy is cos 82° / sin 82°.
            assertTrue(abs((b[0] - b[2]) / abs(b[3] - b[1]) - 0.1391731009600657 / 0.9902680687415703) < 1e-9, "$id's angle")
        }
        // The second pair starts where the first pair's leftmost text starts.
        val left = minOf(text(s, "cause:1").box.x, text(s, "cause:2").box.x, text(s, "cause:3").box.x, text(s, "cause:4").box.x, text(s, "cause:5").box.x)
        assertTrue(near(bone(s, "cause:6")[0], left))
    }

    @Test
    fun subCausesAlternateBetweenLevelAndSlanted() {
        val s = scene(photo)
        // Depth 2: level bones, the text ending where the bone ends.
        val lens = bone(s, "cause:7")
        assertTrue(near(lens[1], lens[3]))
        val t = text(s, "cause:7")
        assertTrue(near(t.box.x + t.box.width, lens[2]))
        // Lens has two children: 60 + 2 × 5 long; a leaf 30.
        assertTrue(near(lens[0] - lens[2], 70.0))
        val focus = bone(s, "cause:2")
        assertTrue(near(focus[0] - focus[2], 30.0))
        // Depth 3: slanted from the parent's level bone, above the spine the text sits on the bone's end.
        val dirty = bone(s, "cause:8")
        assertTrue(near(dirty[1], lens[1]))
        val dt = text(s, "cause:8")
        val line = dt.lines[0]
        assertTrue(near(line.baseline, dirty[3]))
    }

    @Test
    fun theHeadWrapsAtElevenCharacters() {
        val s = scene(photo)
        val head = text(s, "effect")
        assertEquals(listOf("Blurry", "Photo"), head.lines.map { head.text.substring(it.start, it.end).trim() })
        assertEquals(600, head.weight)
        assertEquals(400, text(s, "cause:1").weight)
    }

    @Test
    fun anEffectAloneIsTheHead() {
        val s = scene("ishikawa\n  Problem\n")
        assertEquals(1, s.elements.size)
        assertEquals("Effect: Problem, 0 causes", s.elements[0].accessibilityLabel)
        // No spine: the head's path and its text.
        assertEquals(2, group(s, "effect").ops.size)
    }

    @Test
    fun aPhoneGetsTheOutline() {
        val wide = scene(photo, 360.0, LayoutPolicy.AS_AUTHORED)
        val s = scene(photo, 360.0)
        assertEquals(listOf(Adaptations.FLIP_DIRECTION), s.report.adaptations)
        assertTrue(s.width < wide.width)
        assertTrue(s.width <= 360.0, "the outline fits a phone: ${s.width}")
        // Causes run down in source order, each below the one before it.
        var y = -1.0
        for (id in listOf("cause:1", "cause:4", "cause:6", "cause:10")) {
            val b = s.elements.first { it.id == id }.bounds
            assertTrue(b.y > y, "$id is below the cause before it")
            y = b.y
        }
        assertEquals("Cause of Lens: Dirty lens", s.elements.first { it.id == "cause:8" }.accessibilityLabel)
    }

    @Test
    fun theEstimateFollowsTheTurn() {
        val wide = Merfolk().estimatedSize(photo, Double.POSITIVE_INFINITY)
        val phone = Merfolk().estimatedSize(photo, 320.0)
        assertTrue(phone.width < wide.width, "${phone.width} < ${wide.width}")
    }
}
