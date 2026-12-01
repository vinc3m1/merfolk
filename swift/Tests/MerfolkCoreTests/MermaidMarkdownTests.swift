import Testing
@testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../MermaidMarkdownTest.kt.
// MermaidMarkdown.split beyond what the corpus pins (conformance/fixtures/markdown/): a diagnostic mapped back
// into the message, and a hostile message's cost (docs/design/2026-11-30-markdown-fences.md).
struct MermaidMarkdownTests {
    private func diagrams(_ parts: [MarkdownPart]) -> [MarkdownPart.Diagram] {
        parts.compactMap { part in
            if case .diagram(let d) = part { return d }
            return nil
        }
    }

    @Test func aDiagnosticMapsBackIntoTheMessage() throws {
        let message = "Steps:\n\n1. Draw it:\n   > ```mermaid\n   > flowchart TD\n   >   A[foo (bar)] --> B\n   > ```\n"
        let found = diagrams(MermaidMarkdown.split(message))
        #expect(found.count == 1)
        let diagram = try #require(found.first)
        #expect(diagram.source == "flowchart TD\n  A[foo (bar)] --> B\n")
        let d = try #require(Merfolk().validate(diagram.source).diagnostics.first)
        #expect(d.code.code == "MF1003")
        #expect(d.range == SourceRange(start: 21, end: 22, startLine: 2, startColumn: 9, endLine: 2, endColumn: 10))
        // In the message, the line has lost the item's indentation and the quote's marker, five columns.
        let r = diagram.messageRange(d.range)
        #expect(r == SourceRange(start: 67, end: 68, startLine: 6, startColumn: 14, endLine: 6, endColumn: 15))
        let units = Array(message.utf16)
        #expect(String(decoding: units[r.start..<r.end], as: UTF16.self) == "(")
        #expect(diagram.messageOffset(21) == 67)
        // Clamped to the source: before it is its start, after it its end (the closing fence's line).
        let length = diagram.source.utf16.count
        #expect(diagram.messageOffset(-5) == diagram.messageOffset(0))
        #expect(diagram.messageOffset(1_000) == diagram.messageOffset(length))
        #expect(diagram.messageOffset(length) == units.count - "   > ```\n".utf16.count)
    }

    @Test func aSetextHeadingEndsItsParagraph() {
        // The underline makes the paragraph a heading, so an item numbered 10, or an empty one, opens below it
        // and the fence indented 4 is in the item, not a paragraph's text (commonmark.js 0.31 agrees).
        let numbered = MermaidMarkdown.split("Title\n===\n10. Step:\n    ```mermaid\n    graph TD\n    ```\n")
        #expect(diagrams(numbered).map(\.source) == ["graph TD\n"])
        let empty = MermaidMarkdown.split("Title\n===\n-\n    ```mermaid\n    A\n    ```\n")
        #expect(diagrams(empty).map(\.source) == ["A\n"])
        // A lone - under a paragraph is an underline too, not an empty item.
        let dash = MermaidMarkdown.split("Title\n-\n2. ```mermaid\n   B\n   ```\n")
        #expect(diagrams(dash).map(\.source) == ["B\n"])
    }

    @Test func aHostileMessageStaysLinear() {
        // 25,000 list items nested on one line, then 25,000 blank lines, each of which continues every open
        // item; then 25,000 nested quotes. At most 64 containers are open, so each line costs a constant.
        let message = String(repeating: "- ", count: 25_000) + "x\n" + String(repeating: "\n", count: 25_000)
            + String(repeating: "> ", count: 25_000) + "```mermaid\n"
        let parts = MermaidMarkdown.split(message, isComplete: false)
        #expect(parts.count == 1)
        if case .text = parts.first {} else { Issue.record("expected one text part") }
        let (ms, bound) = cpuTime(bound: 1_000) { _ = MermaidMarkdown.split(message, isComplete: false) }
        print("adversarial input: \(ms) ms for deeply nested Markdown containers")
        #expect(ms < bound, "took \(ms) ms, bound \(bound)")
    }
}
