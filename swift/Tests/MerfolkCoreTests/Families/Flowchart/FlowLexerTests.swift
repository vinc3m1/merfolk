import Testing
@testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../families/flowchart/FlowLexerTest.kt.
struct FlowLexerTests {
    /// Token types and texts for `text`, which must end with "\n" as cleaned text does.
    private func lex(_ text: String) -> [String] {
        let units = Array(text.utf16)
        let lexer = FlowLexer(units)
        var out: [String] = []
        var count = 0
        while true {
            let t = lexer.next()
            if t.type == .EOF { break }
            out.append("\(t.type):" + utf16String(units[t.start..<t.end]))
            count += 1
            if count > 10_000 {
                Issue.record("too many tokens")
                break
            }
        }
        #expect(!lexer.faulted)
        return out
    }

    @Test func headerAndSimpleEdge() {
        #expect(
            lex("graph TD\nA-->B\n") ==
                ["GRAPH:graph", "DIR: TD", "NEWLINE:\n", "NODE_STRING:A", "LINK:-->", "NODE_STRING:B", "NEWLINE:\n"]
        )
    }

    @Test func headerWithoutDirection() {
        #expect(lex("flowchart  \n\nA\n") == ["GRAPH:flowchart", "NODIR:  \n\n", "NODE_STRING:A", "NEWLINE:\n"])
    }

    @Test func onlyTheFirstGraphKeywordStartsTheDirectionState() {
        #expect(lex("graph\ngraph\n") == ["GRAPH:graph", "NODIR:\n", "GRAPH:graph", "NEWLINE:\n"])
    }

    @Test func linksTakeSurroundingWhiteSpaceAndNewlines() {
        #expect(lex("A\n--> B\n") == ["NODE_STRING:A", "LINK:\n--> ", "NODE_STRING:B", "NEWLINE:\n"])
        #expect(lex("A -->\n  B\n") == ["NODE_STRING:A", "LINK: -->\n  ", "NODE_STRING:B", "NEWLINE:\n"])
    }

    @Test func linkKinds() {
        #expect(
            lex("A --- B -.-> C ==> D ---> E\n") ==
                ["NODE_STRING:A", "LINK: --- ", "NODE_STRING:B", "LINK: -.-> ", "NODE_STRING:C", "LINK: ==> ", "NODE_STRING:D", "LINK: ---> ", "NODE_STRING:E", "NEWLINE:\n"]
        )
    }

    @Test func anXOrOBeforeTwoDashesIsALinkMarker() {
        // Mermaid rejects `x-->y` for this reason: the link rule comes before the id rule.
        #expect(lex("x-->y\n") == ["LINK:x-->", "NODE_STRING:y", "NEWLINE:\n"])
        #expect(lex("A--xyz\n") == ["NODE_STRING:A", "LINK:--x", "NODE_STRING:yz", "NEWLINE:\n"])
    }

    @Test func dashesAndEqualsInIds() {
        #expect(lex("a-b\n") == ["NODE_STRING:a-b", "NEWLINE:\n"])
        #expect(lex("a=b\n") == ["NODE_STRING:a=b", "NEWLINE:\n"])
        #expect(lex("A-\n") == ["NODE_STRING:A-", "NEWLINE:\n"])
        #expect(lex("A->B\n") == ["NODE_STRING:A", "MINUS:-", "TAGEND:>", "TEXT:B\n"])
    }

    @Test func edgeLabelText() {
        #expect(
            lex("A -- go --> B\n") ==
                ["NODE_STRING:A", "START_LINK: -- ", "EDGE_TEXT:go", "LINK: --> ", "NODE_STRING:B", "NEWLINE:\n"]
        )
        #expect(
            lex("A -. a.b .-> B\n") ==
                ["NODE_STRING:A", "START_LINK: -. ", "EDGE_TEXT:a.b", "LINK: .-> ", "NODE_STRING:B", "NEWLINE:\n"]
        )
        #expect(
            lex("A -- \"q\" --> B\n") ==
                ["NODE_STRING:A", "START_LINK: -- ", "STR:q", "LINK: --> ", "NODE_STRING:B", "NEWLINE:\n"]
        )
    }

    @Test func edgeLabelTextRunsAcrossLinesUntilItsOwnLink() {
        // A thick link does not end a solid edge label.
        #expect(
            lex("A -- t ==> B\nC --> D\n") ==
                ["NODE_STRING:A", "START_LINK: -- ", "EDGE_TEXT:t ==> B\nC", "LINK: --> ", "NODE_STRING:D", "NEWLINE:\n"]
        )
    }

    @Test func keywordsNeedAWordBoundary() {
        #expect(lex("styles\n") == ["NODE_STRING:styles", "NEWLINE:\n"])
        #expect(lex("style A\n") == ["STYLE:style", "SPACE: ", "NODE_STRING:A", "NEWLINE:\n"])
        #expect(lex("end2\n") == ["NODE_STRING:end2", "NEWLINE:\n"])
        #expect(lex("1end\n") == ["NUM:1", "END:end\n"])
        #expect(lex("default\n") == ["DEFAULT:default", "NEWLINE:\n"])
        #expect(lex("v\n") == ["DOWN:v", "NEWLINE:\n"])
        #expect(lex("vx\n") == ["NODE_STRING:vx", "NEWLINE:\n"])
    }

    @Test func labelStates() {
        // First match, not longest: `)]` is a cylinder end even inside a rectangle.
        #expect(lex("A[foo(bar)]\n") == ["NODE_STRING:A", "SQS:[", "TEXT:foo", "PS:(", "TEXT:bar", "CYLINDEREND:)]", "TEXT:\n"])
        #expect(lex("A[foo(bar) ]\n") == ["NODE_STRING:A", "SQS:[", "TEXT:foo", "PS:(", "TEXT:bar", "PE:)", "TEXT: ", "SQE:]", "NEWLINE:\n"])
        #expect(lex("A[\"x\"]\n") == ["NODE_STRING:A", "SQS:[", "STR:x", "SQE:]", "NEWLINE:\n"])
        #expect(lex("A[\"\"]\n") == ["NODE_STRING:A", "SQS:[", "SQE:]", "NEWLINE:\n"])
        #expect(lex("A((c))\n") == ["NODE_STRING:A", "PS:(", "PS:(", "TEXT:c", "PE:)", "PE:)", "NEWLINE:\n"])
        #expect(lex("A([s])\n") == ["NODE_STRING:A", "STADIUMSTART:([", "TEXT:s", "STADIUMEND:])", "NEWLINE:\n"])
        #expect(lex("A[a;b\nc]\n") == ["NODE_STRING:A", "SQS:[", "TEXT:a;b\nc", "SQE:]", "NEWLINE:\n"])
    }

    @Test func linkIdTakesTheRunUpToTheLastAt() {
        #expect(lex("A[x@y] --> B\n").first == "LINK_ID:A[x@")
        #expect(lex("A e1@--> B\n") == ["NODE_STRING:A", "SPACE: ", "LINK_ID:e1@", "LINK:--> ", "NODE_STRING:B", "NEWLINE:\n"])
        #expect(Array(lex("A@{ shape: rect }\n").prefix(3)) == ["NODE_STRING:A", "SHAPE_DATA:@{", "SHAPE_DATA_TEXT: shape: rect "])
    }

    @Test func aLineWithDirectionIsADirectionStatement() {
        #expect(lex("A --> B direction LR\n") == ["DIRECTION:A --> B direction LR", "NEWLINE:\n"])
    }

    @Test func entityCodesAreErrorsOutsideLabels() {
        #expect(lex("A#quot;\n") == ["NODE_STRING:A", "ERROR:#quot;", "NEWLINE:\n"])
        #expect(lex("A#1\n") == ["NODE_STRING:A#1", "NEWLINE:\n"])
        #expect(lex("A[#quot;]\n") == ["NODE_STRING:A", "SQS:[", "TEXT:#quot;", "SQE:]", "NEWLINE:\n"])
    }

    @Test func unicode() {
        #expect(lex("中文A\n") == ["UNICODE_TEXT:中", "UNICODE_TEXT:文", "NODE_STRING:A", "NEWLINE:\n"])
        #expect(lex("👋\n") == ["ERROR:👋", "NEWLINE:\n"])
        #expect(lex(" A\n") == ["SPACE: ", "NODE_STRING:A", "NEWLINE:\n"])
    }

    @Test func deepNestingNeedsNoRecursion() {
        let text = "A" + String(repeating: "[", count: 50_000) + "\n"
        let lexer = FlowLexer(Array(text.utf16))
        var count = 0
        while lexer.next().type != .EOF { count += 1 }
        #expect(count == 25_002) // the id, 25,000 `[[` openers, the final TEXT
        #expect(!lexer.faulted)
    }
}
