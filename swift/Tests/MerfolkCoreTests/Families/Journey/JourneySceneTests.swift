import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../families/journey/JourneySceneTest.kt.
// The user journey scene, where a fixture alone would not say what is wrong.
struct JourneySceneTests {
    private struct Failure: Error, CustomStringConvertible {
        let description: String
    }

    private func scene(_ source: String) throws -> (JourneyModel, Scene) {
        guard case .journey(let model) = Merfolk().parse(source).model else { throw Failure(description: "no journey model") }
        guard let scene = Merfolk().scene(.journey(model), TestTextMeasurer()).scene else { throw Failure(description: "no scene") }
        return (model, scene)
    }

    /// The fill of every circle 7 across in `id`'s group: the legend's dot, or a task's people.
    private func dots(_ s: Scene, _ id: String) -> [Rgba?] {
        for op in s.ops {
            guard case .group(let g) = op, g.elementId == id else { continue }
            var out: [Rgba?] = []
            for child in g.ops {
                guard case .ellipse(let e) = child, e.radiusX == 7.0 else { continue }
                if case .literal(let c) = e.fill { out.append(c) } else { out.append(nil) }
            }
            return out
        }
        return []
    }

    @Test func anActorNamedProtoHasNoLegendRowButKeepsItsColour() throws {
        // Mermaid's `actors["__proto__"] = {…}` sets the object's prototype, so Object.keys and its legend
        // leave the name out; its dots keep the first colour, its place among the sorted names.
        let (model, s) = try scene("journey\n  section Shop\n    Browse: 5: __proto__, bob\n    Pay: 3: alice, __proto__\n")
        #expect(model.actors == ["__proto__", "alice", "bob"])
        #expect(s.elements.map { $0.id }.filter { $0.hasPrefix("actor:") } == ["actor:alice", "actor:bob"])
        #expect(JourneyFamily.elementIds(model) == s.elements.map { $0.id })
        let green = Rgba(0x8f, 0xbc, 0x8f, 0xff)
        let lawn = Rgba(0x7c, 0xfc, 0x00, 0xff)
        let cyan = Rgba(0x00, 0xff, 0xff, 0xff)
        #expect(dots(s, "actor:alice") == [lawn])
        #expect(dots(s, "actor:bob") == [cyan])
        #expect(dots(s, "task:0") == [green, cyan])
        #expect(dots(s, "task:1") == [lawn, green])
    }

    @Test func aFontSizeIsACssSizeInMerfolksUnits() {
        // px or no unit as written, em 14 and ex 7 (so Mermaid's default title, 4ex, is 28); anything
        // else is not a size.
        func size(_ s: String) -> Double? { JourneyConfigSection.cssSize(Array(s.utf16)) }
        #expect(size("4ex") == 28.0)
        #expect(size("2em") == 28.0)
        #expect(size(" 30PX ") == 30.0)
        #expect(size("12.5") == 12.5)
        #expect(size("1e1px") == nil)
        #expect(size("1.2.3") == nil)
        #expect(size("px") == nil)
        #expect(size("large") == nil)
    }

    @Test func textPlacementOtherThanFoOrOldIsTspan() throws {
        // svgDraw's `textPlacement === 'fo' ? byFo : textPlacement === 'old' ? byText : byTspan`.
        func placement(_ value: String) throws -> String {
            let source = "%%{init: {\"journey\": {\"textPlacement\": " + value + "}}}%%\njourney\n  T: 5: Me\n"
            guard case .journey(let model) = Merfolk().parse(source).model else { throw Failure(description: "no journey model") }
            return model.settings.textPlacement
        }
        #expect(try placement("\"fo\"") == "fo")
        #expect(try placement("\"old\"") == "old")
        #expect(try placement("\"tspan\"") == "tspan")
        #expect(try placement("\"FO\"") == "tspan")
        #expect(try placement("3") == "tspan")
        #expect(try placement("true") == "tspan")
    }

    @Test func tspanLinesAreTaskFontSizeApartAboutTheMiddle() throws {
        let (_, s) = try scene("---\nconfig:\n  journey:\n    textPlacement: tspan\n    taskFontSize: 20\n---\njourney\n  A<br>B<br/>C: 5: Me\n")
        var rect: DrawOp.Rect?
        var texts: [DrawOp.Text] = []
        for op in s.ops {
            guard case .group(let g) = op, g.elementId == "task:0" else { continue }
            for child in g.ops {
                if case .rect(let r) = child { rect = r }
                if case .text(let t) = child { texts.append(t) }
            }
        }
        guard let rect else { throw Failure(description: "no task box") }
        #expect(texts.map { $0.text } == ["A", "B", "C"])
        let middle = rect.y + rect.height / 2.0
        let expected = [middle - 20.0, middle, middle + 20.0]
        for k in texts.indices where k < expected.count { #expect(abs(texts[k].box.y + texts[k].box.height / 2.0 - expected[k]) < 1e-9) }
        for t in texts { #expect(t.size == 20.0) }
    }
}
