import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../families/journey/JourneyParserTest.kt.
// Where an unclosed multi-line accessibility description is reported.
struct JourneyParserTests {
    /// The strict parse's diagnostics as `code start`.
    private func problems(_ source: String) -> [String] {
        let r = Merfolk().parse(source, mode: .strict)
        #expect(r.model == nil)
        return r.diagnostics.map { "\($0.code.code) \($0.range.start)" }
    }

    @Test func anUnclosedDescriptionIsReportedFromItsKeyword() {
        #expect(problems("journey\naccDescr{") == ["MF1005 8"])
        #expect(problems("journey\naccDescr{ a b") == ["MF1005 8"])
    }

    @Test func aBraceInsideAnUnclosedDescriptionIsNotItsStart() {
        // The scan back from the empty value at the end used to stop at the inner `{` (offset 11).
        #expect(problems("journey\naccDescr{ a { b") == ["MF1005 8"])
        #expect(problems("journey\naccDescr { a {\n b {\n") == ["MF1005 8"])
        // After a closed description on the same line: the second block's keyword.
        #expect(problems("journey\naccDescr{a} accDescr{ b { c") == ["MF1005 20"])
    }
}
