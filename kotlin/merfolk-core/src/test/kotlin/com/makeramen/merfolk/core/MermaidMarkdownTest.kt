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
    fun aHostileMessageStaysLinear() {
        // 25,000 list items nested on one line, then 25,000 blank lines, each of which continues every open
        // item; then 25,000 nested quotes. At most 64 containers are open, so each line costs a constant.
        val message = "- ".repeat(25_000) + "x\n" + "\n".repeat(25_000) + "> ".repeat(25_000) + "```mermaid\n"
        val parts = MermaidMarkdown.split(message, false)
        assertEquals(1, parts.size)
        assertTrue(parts[0] is MarkdownPart.Text)
        val bound = cpuBound(1_000)
        val ms = cpuMillis(bound) { MermaidMarkdown.split(message, false) }
        println("adversarial input: $ms ms for deeply nested Markdown containers")
        assertTrue(ms < bound, "took $ms ms, bound $bound")
    }
}
