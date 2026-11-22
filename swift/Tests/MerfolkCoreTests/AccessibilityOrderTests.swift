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

    @Test func aClusterIsReadBeforeWhatItHolds() throws {
        // x is declared first but sits below the cluster; the cluster reads as one item in its row.
        let s = try scene("flowchart TD\n  x\n  top --> s1\n  subgraph g [Group]\n    s2\n    s1 --> s2\n  end\n  s2 --> x\n")
        #expect(
            s.accessibilityOrder().map(\.id)
                == ["node:top", "cluster:g", "node:s1", "node:s2", "node:x", "edge:top->s1#0", "edge:s1->s2#0", "edge:s2->x#0"]
        )
        let g = try #require(s.elements.first { $0.id == "cluster:g" })
        #expect(g.accessibilityLabel == "Group")
        #expect(g.kind == .cluster)
        #expect(s.elements.first { $0.id == "node:s1" }?.parent == "cluster:g")
    }
}
