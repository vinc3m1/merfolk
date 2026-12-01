package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

// The sequence diagram scene, where a fixture alone would not say what is wrong. Same cases, in the
// same order, as swift/Tests/MerfolkCoreTests/Families/Sequence/SequenceSceneTests.swift.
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

    @Test
    fun aScreenReaderHearsEveryBranchsCondition() {
        val source = "sequenceDiagram\n  alt ok\n    A->>B: x\n  else bad\n    A->>B: y\n  end\n" +
            "  par first\n    A->>B: p\n  and second\n    B->>A: q\n  end\n  critical c\n    A->>B: r\n  option o\n    B->>A: s\n  end\n"
        val want = listOf(
            "A", "B", "alt: ok", "A to B: x", "else: bad", "A to B: y", "par: first", "A to B: p", "and: second", "B to A: q",
            "critical: c", "A to B: r", "option: o", "B to A: s",
        )
        for (policy in listOf(LayoutPolicy.AS_AUTHORED, LayoutPolicy.TRANSCRIPT)) {
            val s = scene(source, policy)
            assertEquals(want, s.accessibilityOrder().map { it.accessibilityLabel }, policy.name)
            assertTrue(s.elements.any { it.id == "block:2" && it.kind == ElementKind.CLUSTER }, policy.name)
        }
    }

    @Test
    fun anEmptyLastBranchHasNoNegativeSize() {
        // Mermaid ends the frame above an `else` with nothing after it; the fuzzer found the section's size.
        val s = scene("sequenceDiagram\n  alt ok\n    A->>B: x\n  else no\n  end\n")
        val e = assertNotNull(s.elements.firstOrNull { it.id == "block:2" })
        assertEquals("else: no", e.accessibilityLabel)
        assertTrue(e.bounds.height >= 0.0)
    }

    @Test
    fun aNoteOverParticipantsNamedRightToLeftWrapsOnAPhone() {
        // Mermaid 12.2.0 makes no room for a note over two participants named right to left: the note is as wide as
        // their span, and its line of text runs out of it. The diagram fits 360 points as authored, but the phone fit
        // wraps the note, as it does the same note named left to right (fixture
        // sequence-phone-fit/note-over-participants-named-right-to-left).
        val source = "sequenceDiagram\n  participant P0\n  actor P1\n  P1-)P0: x Order Payment\n" +
            "  Note over P1,P0: Report Customer Cache beta gamma Queue Order epsilon zeta\n"
        fun group(ops: List<DrawOp>): DrawOp.Group? {
            for (op in ops) {
                if (op !is DrawOp.Group) continue
                if (op.elementId == "note:1") return op
                group(op.ops)?.let { return it }
            }
            return null
        }
        fun noteText(s: Scene): Pair<Box, DrawOp.Text> {
            val note = assertNotNull(s.elements.firstOrNull { it.id == "note:1" })
            val ops = assertNotNull(group(s.ops)).ops
            return note.bounds to assertNotNull(ops.firstNotNullOfOrNull { it as? DrawOp.Text })
        }
        val (authoredNote, authoredText) = noteText(scene(source))
        assertEquals(1, authoredText.lines.size)
        assertTrue(authoredText.lines[0].width > authoredNote.width, "as authored, as Mermaid draws it")
        val fitted = scene(source, LayoutPolicy.ADAPTIVE)
        assertTrue(fitted.report.fits)
        assertTrue(Adaptations.WRAP_LABELS in fitted.report.adaptations)
        val (note, text) = noteText(fitted)
        assertTrue(text.lines.size > 1)
        for (line in text.lines) assertTrue(line.x >= note.x && line.x + line.width <= note.x + note.width, "$line in $note")
    }
}
