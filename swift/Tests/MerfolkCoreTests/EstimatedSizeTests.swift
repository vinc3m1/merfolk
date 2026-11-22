import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../EstimatedSizeTest.kt.
// The placeholder size guess.
struct EstimatedSizeTests {
    private let merfolk = Merfolk()

    @Test func nothingToDrawIsZero() {
        #expect(merfolk.estimatedSize("") == .zero)
        #expect(merfolk.estimatedSize("flowchart TD\n") == .zero)
        #expect(merfolk.estimatedSize("pie title Pets\n") == .zero)
    }

    @Test func aChainIsOneColumnOfRanks() {
        // Three nodes, one column: 8 + 152 + 8 wide; 8 + 3 × 41.5 + 2 × 48 + 8 tall.
        #expect(merfolk.estimatedSize("flowchart TD\n  A --> B --> C\n") == EstimatedSize(width: 168.0, height: 236.5))
        // LR swaps the axes.
        #expect(merfolk.estimatedSize("flowchart LR\n  A --> B --> C\n") == EstimatedSize(width: 568.0, height: 57.5))
    }

    @Test func labelledEdgesAddRoomBetweenRanks() {
        let plain = merfolk.estimatedSize("flowchart TD\n  A --> B\n")
        let labelled = merfolk.estimatedSize("flowchart TD\n  A -->|yes| B\n")
        #expect(labelled.height - plain.height == 17.5)
        #expect(labelled.width == plain.width)
    }

    @Test func manyNodesSpreadIntoColumns() {
        var text = "flowchart TD\n"
        for i in 0..<13 { text += "  n\(i)\n" }
        // Thirteen nodes: three side by side, five ranks.
        let size = merfolk.estimatedSize(text)
        #expect(size.width == 8.0 + 3 * 152.0 + 2 * 40.0 + 8.0)
        #expect(size.height == 8.0 + 5 * 41.5 + 4 * 48.0 + 8.0)
    }

    @Test func fittingScalesDownNeverUp() {
        let natural = merfolk.estimatedSize("flowchart LR\n  A --> B --> C\n")
        // Kotlin checks the same instance comes back; a value type can only be equal.
        #expect(natural.fitted(1000.0) == natural)
        #expect(natural.fitted(.infinity) == natural)
        let half = natural.fitted(284.0)
        #expect(half.width == 284.0)
        #expect(half.height == 28.75)
        #expect(merfolk.estimatedSize("flowchart LR\n  A --> B --> C\n", width: 284.0) == half)
        #expect(natural.fitted(-1.0) == .zero)
        #expect(natural.fitted(.nan) == .zero)
        #expect(natural.fitted(0.0).height == 0.0)
    }
}
