import Testing
@_spi(Preview) @testable import MerfolkCore

// The treemap parser's edge cases, where a fixture alone would not say what is wrong. Same cases, in
// the same order, as kotlin/merfolk-core/src/test/.../families/treemap/TreemapParserTest.kt.
struct TreemapParserTests {
    private func model(_ source: String, _ mode: ParseMode = .strict) -> TreemapModel? {
        Merfolk().parse(source, mode: mode).model.flatMap { TreemapFamily.model($0) }
    }

    private func names(_ m: TreemapModel?) -> [String] { m?.nodes.map(\.name) ?? [] }

    @Test func theLexerTakesTheGrammarsOrder() throws {
        // A title with spaces before it is one token, not an indentation and a title.
        let a = try #require(model("treemap\n\"A\"\n   title  Indented   title\n  \"b\": 1\n"))
        #expect(a.title == "Indented title")
        #expect(a.nodes.map(\.parent) == [-1, 0])
        // `title` takes the start of a longer word; then a word no rule takes.
        #expect(model("treemap\ntitles\n") == nil)
        // The header is `treemap` with no word boundary, and again later a token no row takes.
        #expect(model("treemapX\n\"A\": 1\n") == nil)
        #expect(model("treemap\n\"A\": 1\ntreemap\n") == nil)
        #expect(model("treemap\"A\": 1\n") != nil)
        // A class name is two word characters or more: `classDef a` is no classDef.
        #expect(model("treemap\nclassDef a fill:red\n") == nil)
        #expect(try #require(model("treemap\nclassDef ab fill:red\n")).classDefs.map(\.id) == ["ab"])
        // `:::` before `:`, and a `:` then `::` is a separator and a class separator with nothing after.
        #expect(try #require(model("treemap\n\"A\":::c\n")).nodes[0].classSelector == "c")
        #expect(model("treemap\n\"A\"::::c\n") == nil)
    }

    @Test func valuesAsLangiumConvertsThem() throws {
        let m = try #require(model("treemap\n\"a\": 1,000.5\n\"b\": 1_000\n\"c\": .\n\"d\": 12.5.3\n\"e\": " + String(repeating: "9", count: 400) + "\n"))
        let values = m.nodes.map { $0.value ?? -1.0 }
        #expect(values[0] == 1000.5)
        #expect(values[1] == 1.0)
        #expect(values[2].isNaN)
        #expect(values[3] == 12.5)
        #expect(values[4] == Double.infinity)
    }

    @Test func indentationPlacesItems() throws {
        // An item goes under the last section indented less; a leaf holds nothing; going back up.
        let m = try #require(model("treemap\n  \"A\"\n      \"b\": 1\n    \"C\"\n      \"d\": 2\n  \"e\": 3\n\"F\"\n"))
        #expect(m.nodes.map(\.parent) == [-1, 0, 0, 2, -1, -1])
        #expect(m.nodes.map(\.depth) == [0, 1, 1, 2, 0, 0])
        #expect(m.roots == [0, 4, 5])
        // White space at a line's end indents the next row.
        let t = try #require(model("treemap\n\"A\"  \n\"b\": 1\n"))
        #expect(t.nodes.map(\.parent) == [-1, 0])
        // Items on one line: the space between is an indentation of 1.
        let s = try #require(model("treemap\n\"A\" \"b\": 1\n"))
        #expect(s.nodes.map(\.indent) == [0, 1])
    }

    @Test func trailingWhiteSpace() throws {
        for source in ["treemap\n\"A\": 1  ", "treemap\n\"A\": 1\n  \n", "treemap\n\"A\"  \n  \"b\": 1\n", "treemap\n\"A\": 1 \ntitle T\n"] {
            let strict = Merfolk().parse(source, mode: .strict)
            #expect(strict.model == nil, "\(source)")
            #expect(strict.diagnostics.map(\.code.code) == ["MF1841"], "\(source)")
            let lenient = Merfolk().parse(source, mode: .lenient)
            #expect(lenient.model != nil, "\(source)")
        }
        // Lenient: the row's own line's indentation.
        let m = try #require(model("treemap\n\"A\"  \n  \"b\": 1\n", .lenient))
        #expect(m.nodes.map(\.indent) == [0, 2])
    }

    @Test func classDefsAsAddClassSplitsThem() throws {
        let m = try #require(model("treemap\n\"a\": 1:::kk\nclassDef kk fill:#f00,stroke:#000\nclassDef kk color:#fff;\nclassDef ee a\\,b,c\nclassDef zz\n"))
        #expect(m.nodes[0].styles == ["fill:#f00", "stroke:#000", "color:#fff"])
        #expect(m.classDefs[1].styles == ["a,b", "c"])
        // No styles: one empty declaration, as Mermaid's split gives.
        #expect(m.classDefs[2].styles == [""])
        // A classDef with nothing after its name takes the next line.
        let r = Merfolk().parse("treemap\nclassDef foo\n\"Lost\": 1\n\"Kept\": 2\n", mode: .strict)
        let spans = try #require(r.model.flatMap { TreemapFamily.model($0) })
        #expect(names(spans) == ["Kept"])
        #expect(spans.classDefs[0].styles == ["\"Lost\": 1"])
        #expect(r.diagnostics.map(\.code.code) == ["MF2841"])
    }

    @Test func statementsCompleteOnceTheNextTokenComes() {
        func complete(_ source: String) -> [Bool] { Merfolk().parse(source, mode: .lenient).statements.map(\.complete) }
        // The header may still become `treemap-beta`.
        #expect(complete("treemap") == [false])
        // A section may still become a leaf; a number may grow.
        #expect(complete("treemap\n\"A\"") == [true, false])
        #expect(complete("treemap\n\"A\"\n") == [true, false])
        #expect(complete("treemap\n\"A\": 1") == [true, false])
        // White space at the end is a statement of its own (MF1841), cut short.
        #expect(complete("treemap\n\"A\" ") == [true, false, false])
        #expect(complete("treemap\n\"A\" \"B\"") == [true, true, false])
        // A title runs to its line's end; a classDef too, or to its `;`.
        #expect(complete("treemap\ntitle T") == [true, false])
        #expect(complete("treemap\ntitle T\n") == [true, true])
        #expect(complete("treemap\nclassDef kk fill:red;") == [true, true])
        #expect(complete("treemap\nclassDef kk fill:red") == [true, false])
        // A row the end of the input leaves undecided holds the parse: the next token on its line may
        // still complete it.
        #expect(Merfolk().parse("treemap\n\"A\" ", mode: .lenient).held)
        #expect(Merfolk().parse("treemap\n\"A\" \"B\" ", mode: .lenient).statements[1].complete)
    }

    @Test func lenientRecoveryGoesOnFromTheNextLine() {
        // A row that ran onto the next line before failing: that line is read again.
        let m = model("treemap\n\"A\":\n  \"B\": 2\n\"C\": 3\n", .lenient)
        #expect(names(m) == ["B", "C"])
        // A bad first token of a line is reported once, and its line skipped.
        let r = Merfolk().parse("treemap\n\"a\": 1:::\n- \"b\": 2\n\"c\": 3\n", mode: .lenient)
        #expect(r.diagnostics.map(\.code.code) == ["MF1004"])
        #expect(names(r.model.flatMap { TreemapFamily.model($0) }) == ["c"])
    }

    @Test func limits() throws {
        let many = Merfolk(limits: try Limits(maxNodes: 2)).parse("treemap\n\"a\": 1\n\"b\": 2\n\"c\": 3\n", mode: .lenient)
        #expect(many.diagnostics.map(\.code.code) == ["MF3002"])
        let deep = Merfolk(limits: try Limits(maxSubgraphDepth: 2)).parse("treemap\n\"A\"\n \"B\"\n  \"C\"\n   \"d\": 1\n", mode: .lenient)
        #expect(deep.diagnostics.map(\.code.code) == ["MF3007"])
        #expect(deep.model == nil)
    }
}
