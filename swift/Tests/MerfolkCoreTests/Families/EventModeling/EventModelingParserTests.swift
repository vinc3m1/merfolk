import Testing
@_spi(Preview) @testable import MerfolkCore

// Event modeling parser edge cases, each as Mermaid 12.2.0's Langium lexer and database decide it.
// Same cases, in the same order, as
// kotlin/merfolk-core/src/test/.../families/eventmodeling/EventModelingParserTest.kt.
struct EventModelingParserTests {
    private struct Failure: Error, CustomStringConvertible {
        let description: String
    }

    private func parse(_ source: String, _ mode: ParseMode = .strict) -> ParseResult { Merfolk().parse(source, mode: mode) }

    private func model(_ source: String) throws -> EventModelingModel {
        let r = parse(source)
        #expect(r.diagnostics.map(\.message) == [])
        guard let parsed = r.model, let model = EventModelingFamily.model(parsed) else { throw Failure(description: "no model") }
        return model
    }

    /// The strict parse's diagnostic codes.
    private func codes(_ source: String) -> [String] {
        let r = parse(source)
        #expect(r.model == nil)
        return r.diagnostics.map { $0.code.code }
    }

    @Test func qualifiedNamesDropTheWhiteSpaceAndCommentsBetweenTheirParts() throws {
        #expect(try model("eventmodeling\ntf 01 ui a . B").frames[0].identifier == "a.B")
        #expect(try model("eventmodeling\ntf 01 ui a /* x */ .\n B.c").frames[0].identifier == "a.B.c")
    }

    @Test func aKeywordGivesWayToALongerName() throws {
        let m = try model("eventmodeling\ntf 01 evt events\ntf 02 cmd tf01")
        #expect(m.frames.map(\.identifier) == ["events", "tf01"])
        #expect(m.frames.map(\.entityType) == ["evt", "cmd"])
    }

    @Test func aFrameNameHasAtMostThreeDigits() throws {
        #expect(try model("eventmodeling\ntf 123 ui A").frames[0].name == "123")
        #expect(codes("eventmodeling\ntf 1234 ui A") == ["MF1003"])
    }

    @Test func anInlineValueRunsToTheLastClosingCharacterOnItsLine() throws {
        let f = try model("eventmodeling\ntf 01 ui A `json` {a} {b}\ntf 02 ui B 'x' y'").frames
        #expect(f[0].dataInline == "{a} {b}")
        #expect(f[0].dataType == "json")
        #expect(f[1].dataInline == "'x' y'")
    }

    @Test func anEmptyBlockRunsOnToTheNextClosingLine() throws {
        let m = try model("eventmodeling\ndata D {\n}\ntf 01 ui A\n}\ntf 02 ui B [[D]]")
        #expect(m.data.count == 1)
        #expect(m.frames.map(\.name) == ["02"])
        // With no later closing line, the empty block is the two lines and the frame follows it.
        #expect(try model("eventmodeling\ndata D {\n}\ntf 01 ui A").frames.map(\.name) == ["01"])
    }

    @Test func aCommentLineInADataBlockIsPartOfIt() throws {
        let m = try model("eventmodeling\ndata D {\n  a\n%% kept\n}\ntf 01 ui A [[D]]")
        #expect(m.data[0].block.contains("%% kept"))
    }

    @Test func aFrameNameGivenTwiceIsRejectedAndLeftOutWhenLenient() throws {
        let source = "eventmodeling\ntf 01 ui A\nrf 01 cmd B\ntf 02 evt C"
        #expect(codes(source) == ["MF1881"])
        let r = parse(source, .lenient)
        let m = try #require(r.model.flatMap { EventModelingFamily.model($0) })
        #expect(m.frames.map(\.identifier) == ["A", "C"])
        #expect(r.diagnostics.map { $0.code.code } == ["MF1881"])
    }

    @Test func titleAndAccessibilityAreReadOnlyAfterASpaceOrTab() throws {
        let m = try model("eventmodeling title Cart\n  tf 01 ui A accTitle: Shop\n tf 02 ui B")
        #expect(m.title == " title Cart")
        #expect(m.accTitle == "accTitle: Shop")
        #expect(m.frames.count == 2)
        #expect(codes("eventmodeling\ntitle Cart") == ["MF1003"])
        #expect(codes("eventmodeling\n  accDescr: x") == ["MF1003"])
    }

    @Test func referencesAreNeverResolved() throws {
        let m = try model("eventmodeling\ntf 01 cmd A ->> 09 [[Missing]]\nnote 07 {\n}")
        #expect(m.frames[0].sources == ["09"])
        #expect(m.frames[0].dataReference == "Missing")
        #expect(m.notes[0].frame == "07")
    }

    @Test func theHeaderMayBeFollowedByAComment() throws {
        #expect(try model("eventmodeling%% c\ntf 01 ui A").frames.count == 1)
    }
}
