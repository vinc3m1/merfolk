import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../AccessibilityOrderTest.kt.
// Scene.accessibilityOrder: the element table in reading order.
struct AccessibilityOrderTests {
    private struct Failure: Error, CustomStringConvertible {
        let description: String
    }

    private func scene(_ source: String) throws -> Scene {
        guard let model = Merfolk().parse(source, mode: .lenient).model else { throw Failure(description: "no model") }
        guard let scene = Merfolk().scene(model, TestTextMeasurer()).scene else { throw Failure(description: "no scene") }
        return scene
    }

    @Test func nodesByRankAndPositionThenEdgesInModelOrder() throws {
        // C is declared before B but sits in a later rank; D shares B's rank to its right.
        let s = try scene("flowchart TD\n  C\n  A --> B\n  B --> C\n  A --> D\n")
        #expect(
            s.accessibilityOrder().map(\.id)
                == ["node:A", "node:B", "node:D", "node:C", "edge:A->B#0", "edge:B->C#0", "edge:A->D#0"]
        )
        #expect(s.accessibilityOrder().map(\.accessibilityOrder) == Array(s.elements.indices))
    }

    @Test func theTableItselfStaysInModelOrder() throws {
        // Reading follows the flow (rank 0 first), not declaration order.
        let s = try scene("flowchart BT\n  B\n  A --> B\n")
        #expect(s.elements.map(\.id) == ["node:B", "node:A", "edge:A->B#0"])
        #expect(s.accessibilityOrder().map(\.id) == ["node:A", "node:B", "edge:A->B#0"])
    }
}
