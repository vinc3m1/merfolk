import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../SequenceSceneTest.kt.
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
}
