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
}
