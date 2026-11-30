import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../families/timeline/TimelineParserTest.kt.
// Accessibility descriptions where the timeline lexer's end state decides the verdict.
struct TimelineParserTests {
    private struct Failure: Error, CustomStringConvertible {
        let description: String
    }

    private func strict(_ source: String) -> ParseResult { Merfolk().parse(source, mode: .strict) }

    private func model(_ source: String) throws -> TimelineModel {
        let r = strict(source)
        #expect(r.diagnostics.map(\.message) == [])
        guard let parsed = r.model, let model = TimelineFamily.model(parsed) else { throw Failure(description: "no model") }
        return model
    }

    /// The strict parse's diagnostics as `code message`.
    private func problems(_ source: String) -> [String] {
        let r = strict(source)
        #expect(r.model == nil)
        return r.diagnostics.map { "\($0.code.code) \($0.message)" }
    }

    @Test func descriptionAfterAClosedOneOnTheSameLineIsItsOwnStatement() throws {
        // Mermaid 12.2.0 takes both, the last one winning, at the end of the input or before more.
        #expect(try model("timeline\naccDescr{a} accDescr{b}").accDescr == "b")
        #expect(try model("timeline\naccDescr{a}accDescr{b}").accDescr == "b")
        let m = try model("timeline\naccDescr{a} accDescr{b}\n2020 : x\n")
        #expect(m.accDescr == "b")
        #expect(m.periods.count == 1)
    }

    @Test func otherAccessibilityAfterAClosedDescription() throws {
        let m = try model("timeline\naccDescr{a} accTitle: t")
        #expect(m.accDescr == "a")
        #expect(m.accTitle == "t")
        #expect(try model("timeline\naccDescr{a} accDescr: d").accDescr == "d")
    }

    @Test func unclosedDescriptionAfterAClosedOneIsNotClosed() {
        #expect(problems("timeline\naccDescr{a} accDescr{b") == ["MF1005 An accessibility description is not closed with '}'"])
        #expect(problems("timeline\naccDescr{a} accTitle:") == ["MF1005 The accessibility text is missing at the end of the input"])
    }
}
