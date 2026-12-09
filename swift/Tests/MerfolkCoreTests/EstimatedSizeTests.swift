import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../EstimatedSizeTest.kt.
// The placeholder size guess.
struct EstimatedSizeTests {
    private let merfolk = Merfolk()

    @Test func nothingToDrawIsZero() {
        #expect(merfolk.estimatedSize("") == .zero)
        #expect(merfolk.estimatedSize("flowchart TD\n") == .zero)
        #expect(merfolk.estimatedSize("venn-beta\n") == .zero)
        #expect(merfolk.estimatedSize("pie\n") == .zero)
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
        #expect(natural.fitted(-1.0) == .zero)
        #expect(natural.fitted(.nan) == .zero)
        #expect(natural.fitted(0.0).height == 0.0)
        // A diagram that fits the width class as authored is only fitted: 168 wide fits w160's 203.6.
        let column = merfolk.estimatedSize("flowchart TD\n  A --> B --> C\n")
        #expect(column.fitted(100.0) == merfolk.estimatedSize("flowchart TD\n  A --> B --> C\n", width: 100.0))
    }

    @Test func aBoundedWidthFollowsThePlannersRungs() {
        let chain = "flowchart LR\n  A --> B --> C\n"
        // As authored 568 wide. At 440 (w440, budget 440 × 14 / 11 = 560) tight spacing fits: ranks
        // 36 apart, so 8 + 3 × 152 + 2 × 36 + 8 = 544, then fitted to 440.
        #expect(EstimatedSize(width: 544.0, height: 57.5).fitted(440.0) == merfolk.estimatedSize(chain, width: 440.0))
        // At 320 (w320, budget 407.3) nodes narrower than the minimum fit: labels 3.76 points over the
        // 70-point floor make it 2 points under the budget.
        let model = merfolk.parse(chain).model
        let narrow = EstimatedSize.of(model, viewport: Viewport(WidthClass.of(320.0)), policy: .adaptive)
        #expect(abs((320.0 * 14.0 / 11.0 - 2.0) - narrow.width) < 1e-9)
        #expect(narrow.height == 57.5)
        // At 284 (w280, budget 356.4) even the floor (8 + 3 × 102 + 2 × 36 + 8 = 394) is too wide, so
        // only running down fits: TB with tight spacing.
        #expect(EstimatedSize(width: 168.0, height: 8.0 + 3 * 41.5 + 2 * 36.0 + 8.0) == merfolk.estimatedSize(chain, width: 284.0))
        // RL runs bottom to top, the same size.
        #expect(merfolk.estimatedSize(chain, width: 284.0) == merfolk.estimatedSize("flowchart RL\n  A --> B --> C\n", width: 284.0))
        // Unbounded, or as authored: the natural guess.
        #expect(EstimatedSize(width: 568.0, height: 57.5) == EstimatedSize.of(model, viewport: .unbounded, policy: .adaptive))
        #expect(EstimatedSize(width: 568.0, height: 57.5) == EstimatedSize.of(model, viewport: Viewport(WidthClass.of(284.0)), policy: .asAuthored))
        // A smaller readable size leaves more room: at 284 with 6-point text (budget 653.3) it fits as authored.
        #expect(EstimatedSize(width: 568.0, height: 57.5) == EstimatedSize.of(model, viewport: Viewport(WidthClass.of(284.0), minTextSize: 6.0), policy: .adaptive))
    }

    @Test func aDiagramThePlannerWouldNotTurnKeepsItsDirection() {
        // A TB diagram never turns: 13 nodes three across, 536 wide as authored, 512 tight, 362 with
        // nodes at the floor, still too wide at 284, so that narrowest guess is kept.
        var text = "flowchart TD\n"
        for i in 0..<13 { text += "  n\(i)\n" }
        #expect(EstimatedSize(width: 8.0 + 3 * 102.0 + 2 * 20.0 + 8.0, height: 8.0 + 5 * 41.5 + 4 * 36.0 + 8.0).fitted(284.0) == merfolk.estimatedSize(text, width: 284.0))
        // An edge into a subgraph with its own direction: the subgraph is drawn as the top level, so
        // the planner never turns the diagram; the guess stays across, as narrow as it gets.
        let crossed = "flowchart LR\n  subgraph S\n    direction TB\n    a --> b\n  end\n  x --> a\n"
        #expect(EstimatedSize(width: 8.0 + 3 * 102.0 + 2 * 36.0 + 8.0, height: 57.5).fitted(284.0) == merfolk.estimatedSize(crossed, width: 284.0))
    }

    // The guess from the text alone (list defaults design, section 1). The same values in
    // EstimatedSizeTest.kt: the two cores agree to the bit.

    @Test func aTextWithNoStatementGuessesNothing() {
        #expect(EstimatedSize.ofText("") == .zero)
        #expect(EstimatedSize.ofText("flowchart TD\n") == .zero)
        #expect(EstimatedSize.ofText("\n  \n%% a comment\nsequenceDiagram\n  %% only a comment\n") == .zero)
        #expect(EstimatedSize.ofText("graph TD;") == .zero)
    }

    @Test func theTextGuessIsTheTypesBasePlusSoMuchPerStatement() {
        // flowchart: 128 + 20 a statement; sequence: 112 + 34; pie: 352 + 11; any other word: 84 + 24.
        #expect(EstimatedSize.ofText("flowchart TD\n  A --> B\n  B --> C\n") == EstimatedSize(width: 320.0, height: 168.0))
        #expect(EstimatedSize.ofText("sequenceDiagram\n  A->>B: hi\n") == EstimatedSize(width: 320.0, height: 146.0))
        #expect(EstimatedSize.ofText("pie\r\n  \"a\" : 1\r\n") == EstimatedSize(width: 320.0, height: 363.0))
        #expect(EstimatedSize.ofText("zenuml\n  a\n") == EstimatedSize(width: 320.0, height: 108.0))
        // The header's word without regard to ASCII case, up to the first character that is not a letter, digit or '-'.
        #expect(EstimatedSize.ofText("SEQUENCEDIAGRAM\n  A->>B: hi\n") == EstimatedSize(width: 320.0, height: 146.0))
        #expect(EstimatedSize.ofText("stateDiagram-v2\n  [*] --> A\n  A --> [*]\n") == EstimatedSize(width: 320.0, height: 116.0))
        #expect(EstimatedSize.ofText("stateDiagram-v3\n  [*] --> A\n") == EstimatedSize(width: 320.0, height: 108.0))
    }

    @Test func theTextGuessSkipsFrontmatterDirectivesCommentsAndBlankLines() {
        let source = "\n---\ntitle: Hello\nconfig:\n  theme: dark\n---\n%%{init: {\"theme\": \"dark\"}}%%\n%% a comment\n"
            + "sequenceDiagram\n\n  A->>B: hi\n  %% a note to self\n\t B->>A: ok \n"
        #expect(EstimatedSize.ofText(source) == EstimatedSize(width: 320.0, height: 180.0))
        // A `---` that is not first is a statement, not frontmatter.
        #expect(EstimatedSize.ofText("flowchart TD\n---\n  A --> B\n") == EstimatedSize(width: 320.0, height: 168.0))
    }

    @Test func eachPartAfterASemicolonIsAStatement() {
        #expect(EstimatedSize.ofText("graph TD; A-->B; B-->C;") == EstimatedSize(width: 320.0, height: 168.0))
        #expect(EstimatedSize.ofText("flowchart TD\n  A-->B; B-->C ;  \n") == EstimatedSize(width: 320.0, height: 168.0))
        #expect(EstimatedSize.ofText("flowchart TD\n  A-->B;; B-->C; C-->D\n") == EstimatedSize(width: 320.0, height: 188.0))
    }

    /// What the guess costs a row's first frame on the main thread, counted rather than timed
    /// (docs/testing.md, "Worst-case inputs"): the UTF-8 bytes it reads, each two or three times (where the
    /// scan ends, when the source is longer, then the line and its parts), of at most the scan's 8,192
    /// UTF-16 units, so the core's longest source costs what one at the scan's limit does. The sources of
    /// `RowHeightTests` and Android's `TextEstimateDeviceTest` (Kotlin counts the UTF-16 units it reads).
    @Test func theGuessReadsAtMostTheScanWhateverTheSource() {
        func lines(_ header: String, _ line: String, _ units: Int) -> String {
            var s = header
            var i = 0
            while s.utf16.count < units {
                s += line.split(separator: "#", omittingEmptySubsequences: false).joined(separator: "\(i)")
                i += 1
            }
            return s
        }
        let sources = [
            lines("flowchart TD\n", "  n#[Step #] --> n#b[Next #]\n", 360),
            lines("sequenceDiagram\n", "  Alice->>Bob: message number #\n", 8_192),
            lines("sequenceDiagram\n", "  Alice->>Bob: message number #\n", 50_000),
            lines("sequenceDiagram\n", "  Алиса->>Боб: сообщение номер #\n", 50_000),
        ]
        #expect(sources.map { EstimatedSize.textReads($0) } == [774, 25_083, 25_083, 40_699])
    }

    @Test func aLongTextIsReadOnlyInPartAndItsStatementsScaled() {
        // 16 units of header, then lines of 11: the scan of 8,192 units ends inside line 744.
        var text = "sequenceDiagram\n"
        for _ in 0..<2000 { text += "  A->>B: m\n" }
        let length = text.utf16.count
        #expect(length == 22016)
        #expect(EstimatedSize.ofText(text) == EstimatedSize(width: 320.0, height: 112.0 + 34.0 * Double(744 * length / 8192)))
        // Past 100,000 units the length counts as 100,000: the core rejects the source anyway.
        for _ in 0..<10000 { text += "  A->>B: m\n" }
        #expect(EstimatedSize.ofText(text) == EstimatedSize(width: 320.0, height: 112.0 + 34.0 * Double(744 * 100_000 / 8192)))
        // Not ASCII, in UTF-16 units: 22 of header and comment, then lines of 12 (one Cyrillic letter each
        // side, an emoji of 2 units). The scan's last unit is the emoji's first, in line 681.
        var wide = "sequenceDiagram\n%% ab\n"
        for _ in 0..<2000 { wide += "  А->>Б: \u{1F600}\n" }
        #expect(wide.utf16.count == 24022)
        #expect(EstimatedSize.ofText(wide) == EstimatedSize(width: 320.0, height: 112.0 + 34.0 * Double(681 * 24022 / 8192)))
    }
}
