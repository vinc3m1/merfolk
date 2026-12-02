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

    private func texts(_ parts: [MarkdownPart]) -> [MarkdownPart.Text] {
        parts.compactMap { part in
            if case .text(let t) = part { return t }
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

    @Test func aParagraphOfOnlyLinkReferenceDefinitionsTakesNoUnderline() {
        // CommonMark takes the definitions off before an underline; with nothing left, `===` is the paragraph's
        // text, so `2. x` and the fence indented 4 are more of it (commonmark.js 0.31 agrees).
        let extra = MermaidMarkdown.split("[a]: /u\n===\n2. x\n    ```mermaid\n    A\n    ```\n")
        #expect(diagrams(extra).map(\.source) == [])
        // The paragraph in the item stays open, so `more` is a lazy line of it and the fence is in the item.
        let lost = MermaidMarkdown.split("1.  [a]: /u\n    ===\nmore\n    ```mermaid\n    A\n    ```\n")
        #expect(diagrams(lost).map(\.source) == ["A\n"])
        // A definition across lines, with its title on lines of its own, and a lone `-` or `--`.
        for underline in ["-", "--", "  ==="] {
            let message = "[b]:\n  <v w>\n\"a\ntitle\"\n\(underline)\n10. ```mermaid\n    B\n    ```\n"
            #expect(diagrams(MermaidMarkdown.split(message)).count == 0, "\(message)")
        }
        // Text left once the definitions are off makes a heading: a line that is not one, a title with more after
        // it, a label of only spaces, an unescaped bracket in the label, an unclosed angle destination.
        for paragraph in ["[a]: /u\nb", "[a]: /u \"t\" x", "[ ]: /u", "[a[b]]: /u", "[a]: <u", "[a]:"] {
            let message = "\(paragraph)\n===\n2. ```mermaid\n   C\n   ```\n"
            #expect(diagrams(MermaidMarkdown.split(message)).count == 1, "\(message)")
        }
        // Tabs count as spaces around a definition's parts, as the spec and cmark 0.31.1, its reference implementation,
        // have it (commonmark.js 0.31 takes spaces only).
        #expect(diagrams(MermaidMarkdown.split("[a]:\t/u\t'x'\t\n==\n2. ```mermaid\n   C\n   ```\n")).count == 0)
    }

    @Test func theNextItemAfterADiagramStartsItsOwnText() {
        // A host reads each text part on its own: in one part, `2. Second step` would be more of the paragraph
        // `This shows X.` (an item numbered 2 cannot interrupt a paragraph). On its own it is a list from 2.
        let message = "1. First step:\n   ```mermaid\n   graph TD\n   A-->B\n   ```\n   This shows X.\n2. Second step\n3. Third\n"
        let parts = MermaidMarkdown.split(message)
        let found = texts(parts)
        #expect(found.map(\.markdown) == ["1. First step:\n", "This shows X.\n", "2. Second step\n3. Third\n"])
        #expect(found.count == 3)
        if found.count == 3 {
            #expect(found[1].range == SourceRange(start: 57, end: 74, startLine: 6, startColumn: 1, endLine: 7, endColumn: 1))
            #expect(found[2].range == SourceRange(start: 74, end: 98, startLine: 7, startColumn: 1, endLine: 9, endColumn: 1))
        }
        #expect(parts.count == 4)
        // Each item that held the diagram cuts the text where a line leaves it: `Back in a.` (which loses the outer
        // item's indentation), then `2. c`, which would otherwise be more of that paragraph.
        let nested = MermaidMarkdown.split("1. a\n   - ```mermaid\n     A\n     ```\n     More.\n\n   Back in a.\n2. c\n")
        #expect(texts(nested).map(\.markdown) == ["1. a\n", "More.\n\n", "Back in a.\n", "2. c\n"])
    }

    @Test func theTextAfterADiagramInAListReadsAsInTheMessage() {
        // A lazy `===` is the paragraph's text in the message. Without the item's indentation it would be the
        // paragraph's underline, so it is written 4 columns in, which a paragraph's line ignores.
        let lazy = MermaidMarkdown.split("+ ```mermaid\n  A\n  ```\n  This shows X.\n  + \n===\n")
        #expect(texts(lazy).map(\.markdown) == ["This shows X.\n+ \n    ===\n"])
        // The same under a block quote's `>`, whose item is missing; a lazy `--` under an item opened after the
        // diagram stays lazy in the text, so it is written as it is.
        let quoted = MermaidMarkdown.split("> - ```mermaid\n>   A\n>   ```\n>   Quoted\n> ===\n")
        #expect(texts(quoted).map(\.markdown) == ["> Quoted\n>     ===\n"])
        // After a `>` with no space, one column more: the marker takes the first as its own.
        let unspaced = MermaidMarkdown.split("> - ```mermaid\n>   A\n>   ```\n>   Quoted\n>===\n")
        #expect(texts(unspaced).map(\.markdown) == ["> Quoted\n>     ===\n"])
        let nested = MermaidMarkdown.split("- ```mermaid\n  A\n  ```\n  1. Step\n--\n")
        #expect(texts(nested).map(\.markdown) == ["1. Step\n--\n"])
        // Indented 4, a lazy line starts no block in the message; past that item's 3 columns it would open a fence.
        let fenced = MermaidMarkdown.split("10.  ```mermaid\n     A\n     ```\n     -  Nested\n    ```js\n")
        #expect(texts(fenced).map(\.markdown) == ["-  Nested\n        ```js\n"])
        // A lazy line indented enough for some of those items but not all continues those in the text, and with 2
        // columns left would open a fence: it is written 4 columns further in, and 3 more for the item it falls short of.
        let partly = MermaidMarkdown.split("1.   ```mermaid\n     A\n     ```\n     * x\n        - y\n    ``` z\n")
        #expect(texts(partly).map(\.markdown) == ["* x\n   - y\n           ``` z\n"])
        // A tab after the item's indentation spans other columns once that is gone: it is written as the spaces it
        // spans in the message, after a nested marker (the tab after `-` at column 2 is one column) and before a
        // code block's text (all of the tab that runs past its 4 columns, as CommonMark makes the rest spaces).
        let marker = MermaidMarkdown.split("- ```mermaid\n  A\n  ```\n  -\tNested\n")
        #expect(texts(marker).map(\.markdown) == ["- Nested\n"])
        let code = MermaidMarkdown.split("1. ```mermaid\n   A\n   ```\n\n   \t\tcode\n")
        #expect(texts(code).map(\.markdown) == ["\n     code\n"])
        // In a fence, the rest of a tab the item takes in part is spaces too.
        let fence = MermaidMarkdown.split("- ```mermaid\n  A\n  ```\n  ~~~\n\tx\n  ~~~\n")
        #expect(texts(fence).map(\.markdown) == ["~~~\n  x\n~~~\n"])
        // A tab inside a block's text is kept, except in the indentation of a line whose width decides what it is.
        // Here the tab after `> ` spans 4 columns, so the line is code, not the closing fence; with the item's 2
        // columns gone it would span 2 and close it. It is written as the 4 spaces it spans in the message.
        let closing = MermaidMarkdown.split("- ```mermaid\n  A\n  ```\n  > ~~~\n  > x\n  > \t~~~\n  > y\n  > ~~~\n")
        #expect(texts(closing).map(\.markdown) == ["> ~~~\n> x\n>     ~~~\n> y\n> ~~~\n"])
        // A code line indented 6 columns, short of the 7 of the item `10.` opened after the diagram, which it leaves;
        // its tab would span 4 columns, not 2, without the outer item's 2 and reach that item.
        let leaving = MermaidMarkdown.split("- ```mermaid\n  A\n  ```\n  10.    item\n\n      \tcode\n")
        #expect(texts(leaving).map(\.markdown) == ["10.    item\n\n      code\n"])
        // Where the line's indentation decides nothing, a tab past the block's start is kept, so code shows as
        // written: a fence's line, one that would close the fence but is indented 4 or more either way, and a code
        // line in the item (each tab spans 2 columns in the message, 4 or 1 in the text).
        let keptInFence = MermaidMarkdown.split("- ```mermaid\n  A\n  ```\n  ~~~\n  \tx\n  \t\t~~~\n  ~~~\n")
        #expect(texts(keptInFence).map(\.markdown) == ["~~~\n\tx\n\t\t~~~\n~~~\n"])
        let keptInCode = MermaidMarkdown.split("1. ```mermaid\n   A\n   ```\n\n       \tcode\n")
        #expect(texts(keptInCode).map(\.markdown) == ["\n    \tcode\n"])
    }

    @Test func aLoneCarriageReturnBeforeAnEmptyLineKeepsBothLines() throws {
        // `A\r`, then ` \n`, empty once the fence's indentation is off: `A\r\n` would be one line break. The empty
        // line's `\n` is written `\r`, so the source has the message's three lines, and each maps onto its own.
        let found = diagrams(MermaidMarkdown.split("   ```mermaid\nA\r \njs"))
        #expect(found.count == 1)
        let diagram = try #require(found.first)
        #expect(diagram.source == "A\r\rjs")
        let r = diagram.messageRange(SourceRange(start: 2, end: 3, startLine: 2, startColumn: 1, endLine: 3, endColumn: 1))
        #expect(r == SourceRange(start: 17, end: 18, startLine: 3, startColumn: 2, endLine: 4, endColumn: 1))
        // The text after a diagram in a list item, which loses the item's indentation, keeps its blank line too.
        let text = texts(MermaidMarkdown.split("- ```mermaid\n  A\n  ```\n  x\r  \n  y\n"))
        #expect(text.map(\.markdown) == ["x\r\ry\n"])
    }

    @Test func aLastLineEmptyOnceItsIndentationIsOffStaysALine() throws {
        // The message's last line, with no line break, is a line of the fence in CommonMark, empty once the item's
        // indentation, the quote's marker or the fence's indentation is off; written as nothing it would be lost,
        // so it is a line break (commonmark.js 0.31 reads each body as `A\n\n`).
        for message in ["1. ```mermaid\n   A\n   ", "> ```mermaid\n> A\n>", " ```mermaid\nA\n "] {
            let found = diagrams(MermaidMarkdown.split(message))
            #expect(found.count == 1)
            let diagram = try #require(found.first)
            #expect(diagram.source == "A\n\n", "\(message)")
            // The empty line and the end of the source map to the end of the message.
            #expect(diagram.messageOffset(2) == message.utf16.count, "\(message)")
            #expect(diagram.messageOffset(3) == message.utf16.count, "\(message)")
        }
        // After a lone `\r` it is `\r`, so the two lines are not read as one `\r\n`.
        #expect(diagrams(MermaidMarkdown.split(" ```mermaid\nA\r ")).map(\.source) == ["A\r\r"])
        // While the message streams the line is held back, as a line that may still close the fence.
        #expect(diagrams(MermaidMarkdown.split("1. ```mermaid\n   A\n   ", isComplete: false)).map(\.source) == ["A\n"])
        // The text after a diagram in a list item, which loses the item's indentation, keeps it the same way.
        let text = texts(MermaidMarkdown.split("- ```mermaid\n  A\n  ```\n  ~~~\n  x\n  "))
        #expect(text.map(\.markdown) == ["~~~\nx\n\n"])
    }

    @Test func aHostileMessageIsOneText() {
        // 25,000 list items nested on one line, then 25,000 blank lines, each of which continues every open
        // item; then 25,000 nested quotes. At most 64 containers are open, so each line costs a constant:
        // the splitter's time per UTF-16 unit of this message is the performance gate's coverage check's
        // (its `markdown` entry, tools/perf/budget/inputs.py), so a quadratic splitter fails there.
        let message = String(repeating: "- ", count: 25_000) + "x\n" + String(repeating: "\n", count: 25_000)
            + String(repeating: "> ", count: 25_000) + "```mermaid\n"
        let parts = MermaidMarkdown.split(message, isComplete: false)
        #expect(parts.count == 1)
        if case .text = parts.first {} else { Issue.record("expected one text part") }
    }
}
