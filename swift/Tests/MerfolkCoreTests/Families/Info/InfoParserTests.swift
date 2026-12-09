import Testing
@_spi(Preview) @testable import MerfolkCore

// The info parser's edge cases, beside the info-parse fixtures (whose verdicts were checked with
// tools/oracle). Same cases, in the same order, as
// kotlin/merfolk-core/src/test/.../families/info/InfoParserTest.kt.
struct InfoParserTests {
    private struct NoModel: Error, CustomStringConvertible {
        let description: String
    }

    private func strict(_ source: String) -> ParseResult { Merfolk().parse(source, mode: .strict) }

    private func lenient(_ source: String) -> ParseResult { Merfolk().parse(source, mode: .lenient) }

    private func model(_ source: String) throws -> InfoModel {
        let r = strict(source)
        if case .info(let m) = r.model { return m }
        throw NoModel(description: "expected an info model, got \(String(describing: r.model)) (\(r.diagnostics))")
    }

    private func codes(_ result: ParseResult) -> [String] { result.diagnostics.map(\.code.code) }

    @Test func theVersionIsTheOneMerfolkFollows() throws {
        let m = try model("info\n")
        #expect(m.version == Merfolk.mermaidVersion)
        #expect(m.elementId == "node:version")
        #expect(m.range.start == 0)
        #expect(m.range.end == 4)
        #expect(DiagramModel.info(m).diagramType == DiagramType.info)
        #expect(m.direction == nil)
        #expect(!m.isEmpty)
    }

    @Test func showInfoOnTheHeaderLineOrItsOwn() throws {
        #expect(try model("info showInfo").showInfo)
        #expect(try model("info\n\n  showInfo\n").showInfo)
        #expect(try !model("info\n").showInfo)
        // `showInfo` then a statement on its line.
        #expect(try model("info\nshowInfo title t\n").title == "t")
    }

    @Test func keywordsNeedSpaceACommentOrTheEndAfterThem() throws {
        #expect(codes(strict("info;")) == ["MF1004"])
        #expect(codes(strict("infox")) == ["MF1004"])
        #expect(codes(strict("info%%c\n")) == [])
        #expect(try model("info showInfo%%c\n").showInfo)
        #expect(codes(strict("info showInfos")) == ["MF1004"])
    }

    @Test func onlyTitlesAndAccessibilityFollow() {
        #expect(codes(strict("info\n  title a\n  showInfo\n")) == ["MF1003"])
        #expect(codes(strict("info showInfo showInfo")) == ["MF1003"])
        #expect(codes(strict("info info")) == ["MF1003"])
        // No string, number or name rule: each is unrecognized text.
        #expect(codes(strict("info\n  \"a\"\n")) == ["MF1004"])
        #expect(codes(strict("info\n  42\n")) == ["MF1004"])
        #expect(codes(strict("info unsupported")) == ["MF1004"])
        #expect(strict("info unsupported").diagnostics.first?.message == "Unrecognized text 'unsupported'")
    }

    @Test func lastValuesWinAndAnEmptyOneLeavesNone() throws {
        let m = try model("info\n  title a\n  accTitle: x\n  title b\n  accDescr: d\n  accTitle:\n")
        #expect(m.title == "b")
        #expect(m.accTitle == nil)
        #expect(m.accDescr == "d")
        #expect(try model("info\n  accTitle: The view\n").accessibilityTitle == "The view")
        #expect(try model("info\n  title Title\n").accessibilityTitle == "Title")
        #expect(try model("---\ntitle: Front\n---\ninfo\n").accessibilityTitle == "Front")
        #expect(try model("info\n").accessibilityTitle == nil)
    }

    @Test func aDescriptionBlockMustEndItsLine() throws {
        #expect(codes(strict("info\n  accDescr {x} title y\n")) == ["MF1003"])
        #expect(try model("info\n  accDescr {x}%%c\n").accDescr == "x")
        #expect(codes(strict("info\n  accDescr {\n  open\n")) == ["MF1005"])
    }

    @Test func lenientModeSkipsBadLinesAndAlwaysDraws() throws {
        let r = lenient("info\n  showInfo\n  nonsense here\n  title Kept\n  showInfo\n  info\n")
        guard case .info(let m) = r.model else { throw NoModel(description: "no model") }
        #expect(m.title == "Kept")
        #expect(m.showInfo)
        #expect(codes(r) == ["MF1004", "MF1003", "MF1003"])
        #expect(r.diagnostics.allSatisfy { $0.severity == .warning })
        #expect(r.statements[2].kind == .skipped)
        // A header the lexer cannot read still draws the version in lenient mode.
        #expect(lenient("infox\n").model != nil)
        #expect(strict("infox\n").model == nil)
    }

    @Test func statementsAreCompleteOnceTheirLineEnds() {
        let r = lenient("info\n  showInfo\n  title t")
        #expect(r.statements.map(\.kind) == [.header, .setting, .title])
        #expect(r.statements.map(\.complete) == [true, true, false])
        // An open `accDescr {` holds back every statement after it.
        let held = lenient("info\n  accDescr {\n  title later\n")
        #expect(!held.statements.contains { $0.complete && $0.range.start > 5 })
    }

    @Test func infoSettingsAreIgnored() {
        let r = strict("---\nconfig:\n  info:\n    showVersion: true\n---\ninfo\n")
        #expect(codes(r) == ["MF2008"])
        #expect(r.diagnostics.first?.severity == .info)
        #expect(r.model != nil)
    }
}
