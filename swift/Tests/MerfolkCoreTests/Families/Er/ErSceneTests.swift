import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../families/er/ErSceneTest.kt.
// The ER scene, where a fixture alone would not say what is wrong.
struct ErSceneTests {
    private struct Failure: Error, CustomStringConvertible {
        let description: String
    }

    private func scene(_ source: String) throws -> Scene {
        guard let model = Merfolk().parse(source).model else { throw Failure(description: "no model") }
        guard let scene = Merfolk().scene(model, TestTextMeasurer(), viewport: Viewport.unbounded, policy: .adaptive).scene else {
            throw Failure(description: "no scene")
        }
        return scene
    }

    @Test func aDirectionTheLayoutDropsMovesNoSelfRelationship() throws {
        // A relationship crosses subgraph S's border, so the layout drops S's `direction LR` (Mermaid's
        // rule): NODE is sized for its self-relationships and they are drawn as if S had no direction,
        // out of NODE's side, one band each along its height.
        let body = "NODE ||--o{ NODE : \"a\"\nNODE ||--o{ NODE : \"b\"\nNODE ||--o{ NODE : \"c\"\nend\nNODE ||--|| OTHER : uses\n"
        let crossed = try scene("erDiagram\nsubgraph S\ndirection LR\n" + body)
        let plain = try scene("erDiagram\nsubgraph S\n" + body)
        #expect(plain.elements.map { $0.id } == crossed.elements.map { $0.id })
        #expect(plain.elements.map { $0.bounds } == crossed.elements.map { $0.bounds })
        #expect(plain.elements.map { $0.labelBounds } == crossed.elements.map { $0.labelBounds })
        guard let node = crossed.elements.first(where: { $0.id == "node:NODE" })?.bounds else { throw Failure(description: "no node:NODE") }
        let labels = crossed.elements.filter { $0.id.hasPrefix("edge:NODE--NODE") }.compactMap { $0.labelBounds }
        #expect(labels.count == 3)
        for k in labels.indices {
            let l = labels[k]
            #expect(l.x > node.x + node.width, "loop \(k)'s label \(l) is not beside \(node)")
            #expect(l.y >= node.y && l.y + l.height <= node.y + node.height, "loop \(k)'s label \(l) is not along \(node)")
            if k > 0 { #expect(labels[k - 1].y + labels[k - 1].height <= l.y, "loop \(k)'s label \(l) overlaps \(labels[k - 1])") }
        }
    }
}
