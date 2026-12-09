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

    private func bounds(_ s: Scene, _ id: String) throws -> Box {
        guard let b = s.elements.first(where: { $0.id == id })?.bounds else { throw Failure(description: "no \(id)") }
        return b
    }

    @Test func theErSettingsSizeTheBoxesAsErBoxDoes() throws {
        // `er.diagramPadding` pads a box without attributes on each side and 1.5 times that above and
        // below; `er.minEntityWidth` is its least width; `er.entityPadding`, times 1.25 for an entity with
        // attributes, is added to each row.
        let body = "erDiagram\n  A ||--o{ B : has\n  A {\n    string name\n  }\n"
        let plain = try scene(body)
        let padded = try scene("---\nconfig:\n  er:\n    diagramPadding: 30\n    entityPadding: 25\n    minEntityWidth: 0\n---\n" + body)
        let b = try bounds(plain, "node:B")
        let pb = try bounds(padded, "node:B")
        // B is "B" alone: at least 100 wide by default; 0 lets it be its name plus twice 30.
        #expect(b.width == 100.0)
        #expect(pb.width < b.width, "\(pb.width) is not narrower than \(b.width)")
        #expect(pb.height == b.height + 2.0 * 1.5 * 10.0)
        let a = try bounds(plain, "node:A")
        let pa = try bounds(padded, "node:A")
        // A's header and its one row each 1.25 times 10 taller.
        #expect(pa.height == a.height + 25.0)
    }

    @Test func theErSpacingIsMerfolksWhenZero() throws {
        // Mermaid's `er.nodeSpacing || 140` and `er.rankSpacing || 80`: 0 is unset, so merfolk's own.
        let body = "erDiagram\n  A ||--o{ B : has\n  A ||--o{ C : has\n"
        let plain = try scene(body)
        let zero = try scene("%%{init: {\"er\": {\"nodeSpacing\": 0, \"rankSpacing\": 0}}}%%\n" + body)
        #expect(plain.elements.map { $0.bounds } == zero.elements.map { $0.bounds })
        let wide = try scene("%%{init: {\"er\": {\"nodeSpacing\": 300, \"rankSpacing\": 200}}}%%\n" + body)
        func gap(_ s: Scene) throws -> Double {
            let b = try bounds(s, "node:B")
            let c = try bounds(s, "node:C")
            return b.x < c.x ? c.x - (b.x + b.width) : b.x - (c.x + c.width)
        }
        let g = try gap(wide)
        #expect(g >= 300.0, "B and C are \(g) apart")
        let a = try bounds(wide, "node:A")
        let b = try bounds(wide, "node:B")
        #expect(b.y - (a.y + a.height) >= 200.0, "the ranks are \(b.y - (a.y + a.height)) apart")
    }
}
