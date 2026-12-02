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
}
