import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../families/sequence/SequenceSceneTest.kt.
// The sequence diagram scene, where a fixture alone would not say what is wrong.
struct SequenceSceneTests {
    private struct Failure: Error, CustomStringConvertible {
        let description: String
    }

    private func scene(_ source: String, _ policy: LayoutPolicy = .asAuthored) throws -> Scene {
        guard let model = Merfolk().parse(source, mode: .lenient).model else { throw Failure(description: "no model") }
        let viewport = policy == .asAuthored ? Viewport.unbounded : Viewport(WidthClass.of(360.0))
        guard let scene = Merfolk().scene(model, TestTextMeasurer(), viewport: viewport, policy: policy).scene else {
            throw Failure(description: "no scene")
        }
        return scene
    }

    @Test func aMessageLabelSitsJustAboveItsLine() throws {
        // Mermaid's drawMessage: drawText at starty + 10, centred with a margin of 10, then dy 1em.
        let s = try scene("sequenceDiagram\n  Alice->>Bob: Hello Bob, how are you?\n  Bob-->>Alice: Fine\n  Alice->>Alice: Self\n")
        for e in s.elements where e.id.hasPrefix("message:") {
            guard let label = e.labelBounds, case .polyline(let line) = e.hitShape, let first = line.points.first else {
                throw Failure(description: "\(e.id): no label or line")
            }
            let gap = first.y - (label.y + label.height)
            #expect(gap > 0.0 && gap <= 10.0, "\(e.id): label bottom \(label.y + label.height), line \(first.y)")
        }
    }

    @Test func aScreenReaderHearsEveryBranchsCondition() throws {
        let source = "sequenceDiagram\n  alt ok\n    A->>B: x\n  else bad\n    A->>B: y\n  end\n"
            + "  par first\n    A->>B: p\n  and second\n    B->>A: q\n  end\n  critical c\n    A->>B: r\n  option o\n    B->>A: s\n  end\n"
        let want = [
            "A", "B", "alt: ok", "A to B: x", "else: bad", "A to B: y", "par: first", "A to B: p", "and: second", "B to A: q",
            "critical: c", "A to B: r", "option: o", "B to A: s",
        ]
        for policy in [LayoutPolicy.asAuthored, .transcript] {
            let s = try scene(source, policy)
            #expect(s.accessibilityOrder().map(\.accessibilityLabel) == want, "\(policy)")
            #expect(s.elements.contains { $0.id == "block:2" && $0.kind == .cluster }, "\(policy)")
        }
    }

    @Test func anEmptyLastBranchHasNoNegativeSize() throws {
        // Mermaid ends the frame above an `else` with nothing after it; the fuzzer found the section's size.
        let s = try scene("sequenceDiagram\n  alt ok\n    A->>B: x\n  else no\n  end\n")
        let e = try #require(s.elements.first { $0.id == "block:2" })
        #expect(e.accessibilityLabel == "else: no")
        #expect(e.bounds.height >= 0.0)
    }

    @Test func aNoteOverParticipantsNamedRightToLeftWrapsOnAPhone() throws {
        // Mermaid 12.2.0 makes no room for a note over two participants named right to left: the note is as wide as
        // their span, and its line of text runs out of it. The diagram fits 360 points as authored, but the phone fit
        // wraps the note, as it does the same note named left to right (fixture
        // sequence-phone-fit/note-over-participants-named-right-to-left).
        let source = "sequenceDiagram\n  participant P0\n  actor P1\n  P1-)P0: x Order Payment\n"
            + "  Note over P1,P0: Report Customer Cache beta gamma Queue Order epsilon zeta\n"
        func group(_ ops: [DrawOp]) -> [DrawOp]? {
            for op in ops {
                guard case .group(let g) = op else { continue }
                if g.elementId == "note:1" { return g.ops }
                if let found = group(g.ops) { return found }
            }
            return nil
        }
        func noteText(_ s: Scene) throws -> (Box, DrawOp.Text) {
            let note = try #require(s.elements.first { $0.id == "note:1" })
            let ops = try #require(group(s.ops))
            for op in ops { if case .text(let t) = op { return (note.bounds, t) } }
            throw Failure(description: "no note text")
        }
        let (authoredNote, authoredText) = try noteText(try scene(source))
        #expect(authoredText.lines.count == 1)
        #expect((authoredText.lines.first?.width ?? 0) > authoredNote.width, "as authored, as Mermaid draws it")
        let fitted = try scene(source, .adaptive)
        #expect(fitted.report.fits)
        #expect(fitted.report.adaptations.contains(Adaptations.wrapLabels))
        let (note, text) = try noteText(fitted)
        #expect(text.lines.count > 1)
        for line in text.lines { #expect(line.x >= note.x && line.x + line.width <= note.x + note.width, "\(line) in \(note)") }
    }
}
