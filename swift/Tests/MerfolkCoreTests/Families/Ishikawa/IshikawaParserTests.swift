import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../families/ishikawa/IshikawaParserTest.kt.
// The Ishikawa parser's edge cases, where a fixture alone would not say what is wrong.
struct IshikawaParserTests {
    private func model(_ source: String) -> IshikawaModel? {
        let r = Merfolk().parse(source, mode: .strict)
        #expect(r.diagnostics.map(\.code.code) == [])
        guard case .ishikawa(let m) = r.model else { return nil }
        return m
    }

    /// Each node as `label<parent` (`-` for the effect), in source order.
    private func tree(_ source: String) -> [String] {
        (model(source)?.nodes ?? []).map { "\($0.label)<\($0.parent.map { String($0) } ?? "-")" }
    }

    /// The strict parse's diagnostics as `code start`.
    private func problems(_ source: String) -> [String] {
        let r = Merfolk().parse(source, mode: .strict)
        #expect(r.model == nil)
        return r.diagnostics.map { "\($0.code.code) \($0.range.start)" }
    }

    @Test func theFirstCauseSetsTheBaseIndentation() {
        // The effect indented more than the causes, as Mermaid's spec has it.
        #expect(tree("ishikawa-beta\n    Problem\nCause A\n  Subcause A1\nCause B\n") == ["Problem<-", "Cause A<0", "Subcause A1<1", "Cause B<0"])
        // A cause less indented than the first is level 1 all the same, under the effect.
        #expect((model("ishikawa\n  P\n    A\n      A1\n  B\n    C\n")?.nodes ?? []).dropFirst().map(\.level) == [1, 3, 1, 1])
    }

    @Test func aDeepJumpIsOneChildAndGoingBackPopsToASmallerLevel() {
        #expect(tree("ishikawa\n  P\n  A\n          A1\n    B\n") == ["P<-", "A<0", "A1<1", "B<1"])
    }

    @Test func theKeywordIsAWordWhereverATokenStarts() {
        // `ishikawa` then a letter, a digit or `_` is no keyword; after other text it is text.
        #expect(tree("ishikawa\nP\nishikawas\nishikawa_x\na ishikawa\n") == ["P<-", "ishikawas<0", "ishikawa_x<0", "a ishikawa<0"])
        // Then anything else ends the word: `-`, `'`, a space.
        #expect(problems("ishikawa\nP\nIshikawa's\n") == ["MF1861 11"])
        #expect(problems("ishikawa\nP\n  ISHIKAWA-BETA\n") == ["MF1861 13"])
    }

    @Test func aCommentRunsAcrossTheBlankLinesBeforeIt() {
        // `\s*%%.*` from the line break after P: the blank lines and the comment are one stop.
        #expect(tree("ishikawa\n  P\n\n\n  %% note\n  C\n") == ["P<-", "C<0"])
        // A `%%` after a line's text is part of the text.
        #expect(tree("ishikawa\n  P %% not a comment\n") == ["P %% not a comment<-"])
    }

    @Test func theHeaderNeedsAStatementAfterIt() {
        #expect(problems("ishikawa") == ["MF1003 8"])
        #expect(model("ishikawa\n")?.nodes == [])
        #expect(problems("ishikawa   \n  P\n") == ["MF1003 8"])
    }

    @Test func wrapTextKeepsWordsWhole() {
        #expect(IshikawaScene.wrapText("Out of focus", 15) == "Out of focus")
        #expect(IshikawaScene.wrapText("Shutter speed too slow", 15) == "Shutter speed\ntoo slow")
        #expect(IshikawaScene.wrapText("Supercalifragilistic word", 15) == "Supercalifragilistic\nword")
        // White space runs between words become one space; text at most the count is left as it is.
        #expect(IshikawaScene.wrapText("a  b", 15) == "a  b")
        #expect(IshikawaScene.wrapText("aaaa \t bbbb cccc", 9) == "aaaa bbbb\ncccc")
    }

    @Test func displayLinesBreaksAtBrAndCollapsesWhiteSpace() {
        #expect(IshikawaScene.displayLines("a<br>b<br/>c<br  />d") == "a\nb\nc\nd")
        // Only lower-case `br`, as Mermaid's splitLines.
        #expect(IshikawaScene.displayLines("a<BR>b") == "a<BR>b")
        #expect(IshikawaScene.displayLines("  x   y \nz") == "x y\nz")
        #expect(IshikawaScene.displayLines("<br>") == "\n")
    }
}
