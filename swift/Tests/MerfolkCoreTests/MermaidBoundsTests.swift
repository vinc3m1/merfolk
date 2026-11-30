// The geometry values a view gives back, from the core alone (so on Linux too): bounds, an element's
// box, a tap event, the state's diagram and the viewport values, and the snapshot's Codable form.
// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../MermaidBoundsTest.kt (less the role
// description, which iOS has not), then the Codable round trip, which Kotlin has as merfolk-android's
// Bundle round trip (MermaidValuesTest).
import Foundation
import Testing
@_spi(Preview) @testable import MerfolkCore

struct MermaidBoundsTests {
    private struct Failure: Error, CustomStringConvertible {
        let description: String
    }

    private func diagram(_ source: String) throws -> MermaidDiagram {
        guard let model = Merfolk().parse(source, mode: .lenient).model else { throw Failure(description: "no model") }
        guard let scene = Merfolk().scene(model, TestTextMeasurer()).scene else { throw Failure(description: "no scene") }
        return MermaidDiagram(scene, [], type: model.diagramType)
    }

    @Test func boundsHaveARightAndABottomAndCompareByValue() {
        let b = MermaidBounds(left: 10, top: 20, width: 30, height: 40)
        #expect(b.right == 40)
        #expect(b.bottom == 60)
        #expect(MermaidBounds(left: 10, top: 20, width: 30, height: 40) == b)
        #expect(MermaidBounds(left: 10, top: 20, width: 30, height: 40).hashValue == b.hashValue)
        #expect(MermaidBounds(left: 10, top: 20, width: 30, height: 41) != b)
        #expect(b.description == "MermaidBounds(10.0, 20.0, 30.0 x 40.0)")
        let empty = MermaidBounds(left: 5, top: 5, width: 0, height: 0)
        #expect(empty.right == 5)
        #expect(empty.bottom == 5)
    }

    @Test func anElementsBoundsAreItsSceneBox() throws {
        let d = try diagram("flowchart TD\n  A -->|label| B")
        let scene = d.scene.accessibilityOrder()
        #expect(d.elements.map(\.id) == scene.map(\.id))
        for (element, e) in zip(d.elements, scene) {
            #expect(element.bounds == MermaidBounds(left: e.bounds.x, top: e.bounds.y, width: e.bounds.width, height: e.bounds.height))
            if let label = e.labelBounds {
                #expect(element.labelBounds == MermaidBounds(left: label.x, top: label.y, width: label.width, height: label.height))
            } else {
                #expect(element.labelBounds == nil)
            }
        }
        let a = try #require(d.elements.first { $0.id == "node:A" })
        #expect(a.kind == .node)
        #expect(d.hitTest(x: a.bounds.left + a.bounds.width / 2.0, y: a.bounds.top + a.bounds.height / 2.0, tolerance: 0.0) == a)
        let edge = try #require(d.elements.first { $0.kind == .edge })
        let label = try #require(edge.labelBounds)
        #expect(label.left >= edge.bounds.left && label.right <= edge.bounds.right + 1e-9)
        #expect(a.labelBounds == nil)
    }

    @Test func aTapEventCarriesTheElementsBoxesAndWhereItWas() throws {
        let d = try diagram("flowchart TD\n  A -->|label| B")
        let edge = try #require(d.elements.first { $0.kind == .edge })
        let onScreen = MermaidBounds(left: 10, top: 20, width: 20, height: 40)
        let tap = MermaidTapEvent(edge, x: 15, y: 25, viewBounds: onScreen)
        #expect(tap.element == edge)
        #expect(tap.x == 15)
        #expect(tap.y == 25)
        #expect(tap.viewBounds == onScreen)
        #expect(tap.bounds == edge.bounds)
        #expect(tap.labelBounds == edge.labelBounds)
        #expect(tap.id == edge.id)
        // A VoiceOver activation is at the centre of the box on screen.
        let click = MermaidTapEvent.centred(edge, viewBounds: onScreen)
        #expect(click.x == 20)
        #expect(click.y == 40)
        #expect(click.viewBounds == onScreen)
    }

    @Test func theStatesDiagramIsTheOneOnScreen() throws {
        let d = try diagram("pie\n  \"a\" : 1\n  \"b\" : 2\n")
        #expect(MermaidState.placeholder(estimate: .zero).diagram == nil)
        #expect(MermaidState.ready(d).diagram === d)
        #expect(MermaidState.failed(diagnostics: [], lastGood: d).diagram === d)
        #expect(MermaidState.failed(diagnostics: [], lastGood: nil).diagram == nil)
    }

    @Test func theAccessibilityLabelIsTheTitleElseTheSummaryInTheGivenWords() throws {
        var german = MermaidStrings()
        german.summary = { "Kuchendiagramm, \($0.counts.count) Zahl" }
        let plain = try diagram("pie\n  \"a\" : 1\n  \"b\" : 2\n")
        #expect(plain.accessibilityLabel(strings: MermaidStrings()) == plain.summary.text)
        #expect(plain.accessibilityLabel(strings: german) == "Kuchendiagramm, \(plain.summary.counts.count) Zahl")
        let titled = try diagram("pie\n  accTitle: Pets\n  \"a\" : 1\n")
        #expect(titled.accessibilityLabel(strings: german) == "Pets")
    }

    @Test func viewportValuesCompareByValueAndASnapshotKnowsWhenItIsValid() {
        let bounds = MermaidBounds(left: 0, top: 0, width: 100, height: 50)
        func viewport(_ transformed: Bool) -> MermaidViewport {
            MermaidViewport(scale: 2, visibleBounds: bounds, minScale: 0.5, maxScale: 4, restScale: 1, isTransformed: transformed)
        }
        #expect(viewport(true) == viewport(true))
        #expect(viewport(true) != viewport(false))
        #expect(!viewport(true).isAtRest)
        #expect(MermaidViewport(scale: 1.005, visibleBounds: bounds, minScale: 0.5, maxScale: 4, restScale: 1, isTransformed: true).isAtRest)
        let snapshot = MermaidViewportSnapshot(scale: 2, centerX: 30, centerY: 40)
        #expect(MermaidViewportSnapshot(scale: 2, centerX: 30, centerY: 40) == snapshot)
        #expect(MermaidViewportSnapshot(scale: 2, centerX: 30, centerY: 40).hashValue == snapshot.hashValue)
        #expect(snapshot.isValid)
        #expect(!MermaidViewportSnapshot(scale: 0, centerX: 30, centerY: 40).isValid)
        #expect(!MermaidViewportSnapshot(scale: -1, centerX: 30, centerY: 40).isValid)
        #expect(!MermaidViewportSnapshot(scale: .nan, centerX: 30, centerY: 40).isValid)
        #expect(!MermaidViewportSnapshot(scale: 2, centerX: .infinity, centerY: 40).isValid)
        #expect(!MermaidViewportSnapshot(scale: 2, centerX: 30, centerY: .nan).isValid)
    }

    @Test func aSnapshotRoundTripsThroughCodableWithItsKeys() throws {
        let snapshot = MermaidViewportSnapshot(scale: 2.5, centerX: 120.25, centerY: -3)
        let data = try JSONEncoder().encode(snapshot)
        let keys = try JSONDecoder().decode([String: Double].self, from: data)
        #expect(keys == ["scale": 2.5, "centerX": 120.25, "centerY": -3])
        #expect(try JSONDecoder().decode(MermaidViewportSnapshot.self, from: data) == snapshot)
        // A snapshot a development build saved (a `center` point) no longer decodes: `try?` gives nil.
        let old = Data(#"{"scale":2,"center":[10,20]}"#.utf8)
        #expect((try? JSONDecoder().decode(MermaidViewportSnapshot.self, from: old)) == nil)
        // Bounds are Codable with their four fields.
        let bounds = MermaidBounds(left: 1, top: 2, width: 3, height: 4)
        #expect(try JSONDecoder().decode(MermaidBounds.self, from: JSONEncoder().encode(bounds)) == bounds)
    }
}
