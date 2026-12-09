import Testing
@_spi(Preview) @testable import MerfolkCore

// The treemap's layout and scene, where a fixture alone would not say what is wrong. Same cases, in
// the same order, as kotlin/merfolk-core/src/test/.../families/treemap/TreemapSceneTest.kt.
struct TreemapSceneTests {
    private struct Failure: Error, CustomStringConvertible {
        let description: String
    }

    private func model(_ source: String) throws -> TreemapModel {
        guard let parsed = Merfolk().parse(source).model, let m = TreemapFamily.model(parsed) else { throw Failure(description: "no model") }
        return m
    }

    private func scene(_ source: String, _ width: Double = Double.infinity, _ policy: LayoutPolicy = .adaptive) throws -> Scene {
        let m = try model(source)
        guard let s = Merfolk().scene(.treemap(m), TestTextMeasurer(), viewport: Viewport(WidthClass.of(width)), policy: policy).scene else {
            throw Failure(description: "no scene")
        }
        return s
    }

    private func rect(_ scene: Scene, _ id: String) -> DrawOp.Rect? {
        for op in scene.ops {
            guard case .group(let g) = op, g.elementId == id else { continue }
            for inner in g.ops { if case .rect(let r) = inner { return r } }
            return nil
        }
        return nil
    }

    @Test func d3sSquarifiedTiles() throws {
        // Mermaid's documentation example, as Mermaid 12.2.0 lays it out (the mermaid-treemap corpus
        // holds the same numbers): sections sorted by value, largest first.
        let m = try model("treemap\n\"Section 1\"\n    \"Leaf 1.1\": 12\n    \"Section 1.2\"\n      \"Leaf 1.2.1\": 12\n\"Section 2\"\n    \"Leaf 2.1\": 20\n    \"Leaf 2.2\": 25\n")
        let l = TreemapLayout(m, 1000.0, 400.0, 10.0)
        // Section 2 (index 5 + 1) first, at the left.
        #expect(l.children[0] == [5, 1])
        #expect([l.x0[5], l.y0[5], l.x1[5], l.y1[5]] == [10.0, 35.0, 646.0, 390.0])
        #expect([l.x0[1], l.y0[1], l.x1[1], l.y1[1]] == [656.0, 35.0, 990.0, 390.0])
        #expect(l.value[0] == 69.0)
    }

    @Test func colourSlotsAreMermaidsOrdinalScales() throws {
        // The root's empty name takes the first slot (transparent), so the sections take cScale0 on;
        // the fourteenth name is transparent again; a leaf takes its section's slot.
        var source = "treemap\n"
        for k in 0..<14 { source += "\"S\(k)\"\n  \"l\(k)\": \(100 - k)\n" }
        let s = try scene(source, Double.infinity, .asAuthored)
        #expect(rect(s, "section:0")?.fill == .token("treemapSectionFill0"))
        #expect(rect(s, "section:22")?.fill == .token("treemapSectionFill11"))
        #expect(rect(s, "section:24")?.fill == nil)
        #expect(rect(s, "leaf:1")?.fill == .token("treemapLeafFill0"))
        #expect(rect(s, "leaf:25")?.fill == nil)
        // A leaf at the top is in the root: transparent.
        #expect(rect(try scene("treemap\n\"a\": 1\n\"b\": 2\n"), "leaf:0")?.fill == nil)
    }

    @Test func valueTexts() throws {
        // Sums in the headers, values under the names, and no text for 0.
        let s = try scene("treemap\n\"S\"\n  \"big\": 1234.5\n  \"zero\": 0\n", Double.infinity, .asAuthored)
        var texts: [String] = []
        for op in s.ops {
            guard case .group(let g) = op else { continue }
            for inner in g.ops { if case .text(let t) = inner { texts.append(t.text) } }
        }
        #expect(texts.contains("1,234.5"), "\(texts)")
        #expect(s.elements.map(\.accessibilityLabel) == ["S, 1,234.5", "big, 1,234.5", "zero"])
        // A value past the largest double is Infinity, as d3-format writes it.
        let inf = try scene("treemap\n\"x\": " + String(repeating: "9", count: 400) + "\n", Double.infinity, .asAuthored)
        #expect(inf.elements[0].accessibilityLabel == "x, Infinity")
    }

    @Test func phoneFitKeepsTheArea() throws {
        let source = "treemap\n\"A\"\n  \"a1\": 40\n  \"a2\": 30\n\"B\"\n  \"b1\": 20\n  \"b2\": 10\n"
        let authored = try scene(source, 358.0, .asAuthored)
        let fitted = try scene(source, 358.0)
        #expect(authored.report.adaptations == [])
        #expect(fitted.report.adaptations == [Adaptations.fitChart])
        #expect(fitted.report.fits)
        #expect(fitted.width <= Viewport(WidthClass.of(358.0)).budget(12.0), "\(fitted.width)")
        #expect(fitted.height > authored.height)
        // The estimate is the scene's size (no title: the tiles alone).
        for (w, p) in [(358.0, LayoutPolicy.adaptive), (358.0, LayoutPolicy.asAuthored), (Double.infinity, LayoutPolicy.adaptive)] {
            let s = try scene(source, w, p)
            let e = EstimatedSize.of(.treemap(try model(source)), viewport: Viewport(WidthClass.of(w)), policy: p)
            #expect(s.width == e.width, "\(w) \(p)")
            #expect(s.height == e.height, "\(w) \(p)")
        }
        // Small enough as authored: kept.
        let small = try scene("---\nconfig:\n  treemap:\n    nodeWidth: 30\n---\ntreemap\n\"a\": 1\n\"b\": 2\n", 358.0)
        #expect(small.report.adaptations == [])
    }

    @Test func tilesOfNoAreaStayInsideTheirSections() throws {
        // d3 puts the children of a section of no area where its paddings leave them, past it; their
        // elements are kept inside it.
        let s = try scene("treemap\n\"Big\": 100\n\"Z\"\n  \"Y\"\n    \"x\": 0\n", Double.infinity, .asAuthored)
        var byId: [String: SceneElement] = [:]
        for e in s.elements { byId[e.id] = e }
        let outer = try #require(byId["section:1"]).bounds
        for id in ["section:2", "leaf:3"] {
            let b = try #require(byId[id]).bounds
            #expect(b.x >= outer.x && b.y >= outer.y && b.x + b.width <= outer.x + outer.width && b.y + b.height <= outer.y + outer.height, "\(id) \(b) in \(outer)")
        }
        // Nothing of them is drawn.
        #expect(rect(s, "leaf:3") == nil)
        // Element kinds follow the model, so a section stays one while its items stream in.
        #expect(try scene("treemap\n\"Empty\"\n").elements[0].kind == .cluster)
    }
}
