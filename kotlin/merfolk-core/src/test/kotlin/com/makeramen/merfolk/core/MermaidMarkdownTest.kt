package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// MermaidMarkdown.split beyond what the corpus pins (conformance/fixtures/markdown/): a diagnostic mapped back
// into the message, and a hostile message's cost (docs/design/2026-11-30-markdown-fences.md). Port changes line
// by line to MermaidMarkdownTests.swift.
class MermaidMarkdownTest {
    @Test
    fun aDiagnosticMapsBackIntoTheMessage() {
        val message = "Steps:\n\n1. Draw it:\n   > ```mermaid\n   > flowchart TD\n   >   A[foo (bar)] --> B\n   > ```\n"
        val diagram = MermaidMarkdown.split(message).filterIsInstance<MarkdownPart.Diagram>().single()
        assertEquals("flowchart TD\n  A[foo (bar)] --> B\n", diagram.source)
        val d = Merfolk().validate(diagram.source).diagnostics.first()
        assertEquals("MF1003", d.code.code)
        assertEquals(SourceRange(21, 22, 2, 9, 2, 10), d.range)
        // In the message, the line has lost the item's indentation and the quote's marker, five columns.
        val r = diagram.messageRange(d.range)
        assertEquals(SourceRange(67, 68, 6, 14, 6, 15), r)
        assertEquals("(", message.substring(r.start, r.end))
        assertEquals(67, diagram.messageOffset(21))
        // Clamped to the source: before it is its start, after it its end (the closing fence's line).
        assertEquals(diagram.messageOffset(0), diagram.messageOffset(-5))
        assertEquals(diagram.messageOffset(diagram.source.length), diagram.messageOffset(1_000))
        assertEquals(message.length - "   > ```\n".length, diagram.messageOffset(diagram.source.length))
    }

    @Test
    fun aSetextHeadingEndsItsParagraph() {
        // The underline makes the paragraph a heading, so an item numbered 10, or an empty one, opens below it
        // and the fence indented 4 is in the item, not a paragraph's text (commonmark.js 0.31 agrees).
        val numbered = MermaidMarkdown.split("Title\n===\n10. Step:\n    ```mermaid\n    graph TD\n    ```\n")
        assertEquals(listOf("graph TD\n"), numbered.filterIsInstance<MarkdownPart.Diagram>().map { it.source })
        val empty = MermaidMarkdown.split("Title\n===\n-\n    ```mermaid\n    A\n    ```\n")
        assertEquals(listOf("A\n"), empty.filterIsInstance<MarkdownPart.Diagram>().map { it.source })
        // A lone - under a paragraph is an underline too, not an empty item.
        val dash = MermaidMarkdown.split("Title\n-\n2. ```mermaid\n   B\n   ```\n")
        assertEquals(listOf("B\n"), dash.filterIsInstance<MarkdownPart.Diagram>().map { it.source })
    }

    @Test
    fun aParagraphOfOnlyLinkReferenceDefinitionsTakesNoUnderline() {
        // CommonMark takes the definitions off before an underline; with nothing left, `===` is the paragraph's
        // text, so `2. x` and the fence indented 4 are more of it (commonmark.js 0.31 agrees).
        val extra = MermaidMarkdown.split("[a]: /u\n===\n2. x\n    ```mermaid\n    A\n    ```\n")
        assertEquals(emptyList(), extra.filterIsInstance<MarkdownPart.Diagram>().map { it.source })
        // The paragraph in the item stays open, so `more` is a lazy line of it and the fence is in the item.
        val lost = MermaidMarkdown.split("1.  [a]: /u\n    ===\nmore\n    ```mermaid\n    A\n    ```\n")
        assertEquals(listOf("A\n"), lost.filterIsInstance<MarkdownPart.Diagram>().map { it.source })
        // A definition across lines, with its title on lines of its own, and a lone `-` or `--`.
        for (underline in listOf("-", "--", "  ===")) {
            val message = "[b]:\n  <v w>\n\"a\ntitle\"\n$underline\n10. ```mermaid\n    B\n    ```\n"
            assertEquals(0, MermaidMarkdown.split(message).count { it is MarkdownPart.Diagram }, message)
        }
        // Text left once the definitions are off makes a heading: a line that is not one, a title with more after
        // it, a label of only spaces, an unescaped bracket in the label, an unclosed angle destination.
        for (paragraph in listOf("[a]: /u\nb", "[a]: /u \"t\" x", "[ ]: /u", "[a[b]]: /u", "[a]: <u", "[a]:")) {
            val message = "$paragraph\n===\n2. ```mermaid\n   C\n   ```\n"
            assertEquals(1, MermaidMarkdown.split(message).count { it is MarkdownPart.Diagram }, message)
        }
        // Tabs count as spaces around a definition's parts, as the spec and cmark 0.31.1, its reference implementation,
        // have it (commonmark.js 0.31 takes spaces only).
        assertEquals(0, MermaidMarkdown.split("[a]:\t/u\t'x'\t\n==\n2. ```mermaid\n   C\n   ```\n").count { it is MarkdownPart.Diagram })
    }

    @Test
    fun theNextItemAfterADiagramStartsItsOwnText() {
        // A host reads each text part on its own: in one part, `2. Second step` would be more of the paragraph
        // `This shows X.` (an item numbered 2 cannot interrupt a paragraph). On its own it is a list from 2.
        val message = "1. First step:\n   ```mermaid\n   graph TD\n   A-->B\n   ```\n   This shows X.\n2. Second step\n3. Third\n"
        val parts = MermaidMarkdown.split(message)
        val texts = parts.filterIsInstance<MarkdownPart.Text>()
        assertEquals(listOf("1. First step:\n", "This shows X.\n", "2. Second step\n3. Third\n"), texts.map { it.markdown })
        assertEquals(SourceRange(57, 74, 6, 1, 7, 1), texts[1].range)
        assertEquals(SourceRange(74, 98, 7, 1, 9, 1), texts[2].range)
        assertEquals(4, parts.size)
        // Each item that held the diagram cuts the text where a line leaves it: `Back in a.` (which loses the outer
        // item's indentation), then `2. c`, which would otherwise be more of that paragraph.
        val nested = MermaidMarkdown.split("1. a\n   - ```mermaid\n     A\n     ```\n     More.\n\n   Back in a.\n2. c\n")
        assertEquals(
            listOf("1. a\n", "More.\n\n", "Back in a.\n", "2. c\n"),
            nested.filterIsInstance<MarkdownPart.Text>().map { it.markdown },
        )
    }

    @Test
    fun theTextAfterADiagramInAListReadsAsInTheMessage() {
        // A lazy `===` is the paragraph's text in the message. Without the item's indentation it would be the
        // paragraph's underline, so it is written 4 columns in, which a paragraph's line ignores.
        val lazy = MermaidMarkdown.split("+ ```mermaid\n  A\n  ```\n  This shows X.\n  + \n===\n")
        assertEquals(listOf("This shows X.\n+ \n    ===\n"), lazy.filterIsInstance<MarkdownPart.Text>().map { it.markdown })
        // The same under a block quote's `>`, whose item is missing; a lazy `--` under an item opened after the
        // diagram stays lazy in the text, so it is written as it is.
        val quoted = MermaidMarkdown.split("> - ```mermaid\n>   A\n>   ```\n>   Quoted\n> ===\n")
        assertEquals(listOf("> Quoted\n>     ===\n"), quoted.filterIsInstance<MarkdownPart.Text>().map { it.markdown })
        // After a `>` with no space, one column more: the marker takes the first as its own.
        val unspaced = MermaidMarkdown.split("> - ```mermaid\n>   A\n>   ```\n>   Quoted\n>===\n")
        assertEquals(listOf("> Quoted\n>     ===\n"), unspaced.filterIsInstance<MarkdownPart.Text>().map { it.markdown })
        val nested = MermaidMarkdown.split("- ```mermaid\n  A\n  ```\n  1. Step\n--\n")
        assertEquals(listOf("1. Step\n--\n"), nested.filterIsInstance<MarkdownPart.Text>().map { it.markdown })
        // Indented 4, a lazy line starts no block in the message; past that item's 3 columns it would open a fence.
        val fenced = MermaidMarkdown.split("10.  ```mermaid\n     A\n     ```\n     -  Nested\n    ```js\n")
        assertEquals(listOf("-  Nested\n        ```js\n"), fenced.filterIsInstance<MarkdownPart.Text>().map { it.markdown })
        // A lazy line indented enough for some of those items but not all continues those in the text, and with 2
        // columns left would open a fence: it is written 4 columns further in, and 3 more for the item it falls short of.
        val partly = MermaidMarkdown.split("1.   ```mermaid\n     A\n     ```\n     * x\n        - y\n    ``` z\n")
        assertEquals(listOf("* x\n   - y\n           ``` z\n"), partly.filterIsInstance<MarkdownPart.Text>().map { it.markdown })
        // A tab after the item's indentation spans other columns once that is gone: it is written as the spaces it
        // spans in the message, after a nested marker (the tab after `-` at column 2 is one column) and before a
        // code block's text (all of the tab that runs past its 4 columns, as CommonMark makes the rest spaces).
        val marker = MermaidMarkdown.split("- ```mermaid\n  A\n  ```\n  -\tNested\n")
        assertEquals(listOf("- Nested\n"), marker.filterIsInstance<MarkdownPart.Text>().map { it.markdown })
        val code = MermaidMarkdown.split("1. ```mermaid\n   A\n   ```\n\n   \t\tcode\n")
        assertEquals(listOf("\n     code\n"), code.filterIsInstance<MarkdownPart.Text>().map { it.markdown })
        // In a fence, the rest of a tab the item takes in part is spaces too.
        val fence = MermaidMarkdown.split("- ```mermaid\n  A\n  ```\n  ~~~\n\tx\n  ~~~\n")
        assertEquals(listOf("~~~\n  x\n~~~\n"), fence.filterIsInstance<MarkdownPart.Text>().map { it.markdown })
        // A tab inside a block's text is kept, except in the indentation of a line whose width decides what it is.
        // Here the tab after `> ` spans 4 columns, so the line is code, not the closing fence; with the item's 2
        // columns gone it would span 2 and close it. It is written as the 4 spaces it spans in the message.
        val closing = MermaidMarkdown.split("- ```mermaid\n  A\n  ```\n  > ~~~\n  > x\n  > \t~~~\n  > y\n  > ~~~\n")
        assertEquals(listOf("> ~~~\n> x\n>     ~~~\n> y\n> ~~~\n"), closing.filterIsInstance<MarkdownPart.Text>().map { it.markdown })
        // A code line indented 6 columns, short of the 7 of the item `10.` opened after the diagram, which it leaves;
        // its tab would span 4 columns, not 2, without the outer item's 2 and reach that item.
        val leaving = MermaidMarkdown.split("- ```mermaid\n  A\n  ```\n  10.    item\n\n      \tcode\n")
        assertEquals(listOf("10.    item\n\n      code\n"), leaving.filterIsInstance<MarkdownPart.Text>().map { it.markdown })
        // Where the line's indentation decides nothing, a tab past the block's start is kept, so code shows as
        // written: a fence's line, one that would close the fence but is indented 4 or more either way, and a code
        // line in the item (each tab spans 2 columns in the message, 4 or 1 in the text).
        val keptInFence = MermaidMarkdown.split("- ```mermaid\n  A\n  ```\n  ~~~\n  \tx\n  \t\t~~~\n  ~~~\n")
        assertEquals(listOf("~~~\n\tx\n\t\t~~~\n~~~\n"), keptInFence.filterIsInstance<MarkdownPart.Text>().map { it.markdown })
        val keptInCode = MermaidMarkdown.split("1. ```mermaid\n   A\n   ```\n\n       \tcode\n")
        assertEquals(listOf("\n    \tcode\n"), keptInCode.filterIsInstance<MarkdownPart.Text>().map { it.markdown })
    }

    @Test
    fun aLoneCarriageReturnBeforeAnEmptyLineKeepsBothLines() {
        // `A\r`, then ` \n`, empty once the fence's indentation is off: `A\r\n` would be one line break. The empty
        // line's `\n` is written `\r`, so the source has the message's three lines, and each maps onto its own.
        val diagram = MermaidMarkdown.split("   ```mermaid\nA\r \njs").filterIsInstance<MarkdownPart.Diagram>().single()
        assertEquals("A\r\rjs", diagram.source)
        assertEquals(SourceRange(17, 18, 3, 2, 4, 1), diagram.messageRange(SourceRange(2, 3, 2, 1, 3, 1)))
        // The text after a diagram in a list item, which loses the item's indentation, keeps its blank line too.
        val text = MermaidMarkdown.split("- ```mermaid\n  A\n  ```\n  x\r  \n  y\n").filterIsInstance<MarkdownPart.Text>()
        assertEquals(listOf("x\r\ry\n"), text.map { it.markdown })
    }

    @Test
    fun aLastLineEmptyOnceItsIndentationIsOffStaysALine() {
        // The message's last line, with no line break, is a line of the fence in CommonMark, empty once the item's
        // indentation, the quote's marker or the fence's indentation is off; written as nothing it would be lost,
        // so it is a line break (commonmark.js 0.31 reads each body as `A\n\n`).
        for (message in listOf("1. ```mermaid\n   A\n   ", "> ```mermaid\n> A\n>", " ```mermaid\nA\n ")) {
            val diagram = MermaidMarkdown.split(message).filterIsInstance<MarkdownPart.Diagram>().single()
            assertEquals("A\n\n", diagram.source, message)
            // The empty line and the end of the source map to the end of the message.
            assertEquals(message.length, diagram.messageOffset(2), message)
            assertEquals(message.length, diagram.messageOffset(3), message)
        }
        // After a lone `\r` it is `\r`, so the two lines are not read as one `\r\n`.
        assertEquals("A\r\r", MermaidMarkdown.split(" ```mermaid\nA\r ").filterIsInstance<MarkdownPart.Diagram>().single().source)
        // While the message streams the line is held back, as a line that may still close the fence.
        assertEquals("A\n", MermaidMarkdown.split("1. ```mermaid\n   A\n   ", false).filterIsInstance<MarkdownPart.Diagram>().single().source)
        // The text after a diagram in a list item, which loses the item's indentation, keeps it the same way.
        val text = MermaidMarkdown.split("- ```mermaid\n  A\n  ```\n  ~~~\n  x\n  ").filterIsInstance<MarkdownPart.Text>()
        assertEquals(listOf("~~~\nx\n\n"), text.map { it.markdown })
    }

    @Test
    fun aHostileMessageIsOneText() {
        // 25,000 list items nested on one line, then 25,000 blank lines, each of which continues every open
        // item; then 25,000 nested quotes. At most 64 containers are open, so each line costs a constant:
        // the splitter's time per UTF-16 unit of this message is the performance gate's coverage check's
        // (its `markdown` entry, tools/perf/budget/inputs.py), so a quadratic splitter fails there.
        val message = "- ".repeat(25_000) + "x\n" + "\n".repeat(25_000) + "> ".repeat(25_000) + "```mermaid\n"
        val parts = MermaidMarkdown.split(message, false)
        assertEquals(1, parts.size)
        assertTrue(parts[0] is MarkdownPart.Text)
    }
}
