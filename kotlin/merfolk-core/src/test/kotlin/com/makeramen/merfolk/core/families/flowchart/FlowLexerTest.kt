package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals

// Same cases, in the same order, as swift/Tests/MerfolkCoreTests/Families/Flowchart/FlowLexerTests.swift.
class FlowLexerTest {
    /** Token types and texts for [text], which must end with "\n" as cleaned text does. */
    private fun lex(text: String): List<String> {
        val lexer = FlowLexer(text)
        val out = ArrayList<String>()
        var count = 0
        while (true) {
            val t = lexer.next()
            if (t.type == Tok.EOF) break
            out.add(t.type.name + ":" + text.substring(t.start, t.end))
            count++
            if (count > 10_000) error("too many tokens")
        }
        return out
    }

    @Test
    fun headerAndSimpleEdge() {
        assertEquals(
            listOf("GRAPH:graph", "DIR: TD", "NEWLINE:\n", "NODE_STRING:A", "LINK:-->", "NODE_STRING:B", "NEWLINE:\n"),
            lex("graph TD\nA-->B\n"),
        )
    }

    @Test
    fun headerWithoutDirection() {
        assertEquals(listOf("GRAPH:flowchart", "NODIR:  \n\n", "NODE_STRING:A", "NEWLINE:\n"), lex("flowchart  \n\nA\n"))
    }

    @Test
    fun onlyTheFirstGraphKeywordStartsTheDirectionState() {
        assertEquals(listOf("GRAPH:graph", "NODIR:\n", "GRAPH:graph", "NEWLINE:\n"), lex("graph\ngraph\n"))
    }

    @Test
    fun linksTakeSurroundingWhiteSpaceAndNewlines() {
        assertEquals(listOf("NODE_STRING:A", "LINK:\n--> ", "NODE_STRING:B", "NEWLINE:\n"), lex("A\n--> B\n"))
        assertEquals(listOf("NODE_STRING:A", "LINK: -->\n  ", "NODE_STRING:B", "NEWLINE:\n"), lex("A -->\n  B\n"))
    }

    @Test
    fun linkKinds() {
        assertEquals(
            listOf("NODE_STRING:A", "LINK: --- ", "NODE_STRING:B", "LINK: -.-> ", "NODE_STRING:C", "LINK: ==> ", "NODE_STRING:D", "LINK: ---> ", "NODE_STRING:E", "NEWLINE:\n"),
            lex("A --- B -.-> C ==> D ---> E\n"),
        )
    }

    @Test
    fun anXOrOBeforeTwoDashesIsALinkMarker() {
        // Mermaid rejects `x-->y` for this reason: the link rule comes before the id rule.
        assertEquals(listOf("LINK:x-->", "NODE_STRING:y", "NEWLINE:\n"), lex("x-->y\n"))
        assertEquals(listOf("NODE_STRING:A", "LINK:--x", "NODE_STRING:yz", "NEWLINE:\n"), lex("A--xyz\n"))
    }

    @Test
    fun dashesAndEqualsInIds() {
        assertEquals(listOf("NODE_STRING:a-b", "NEWLINE:\n"), lex("a-b\n"))
        assertEquals(listOf("NODE_STRING:a=b", "NEWLINE:\n"), lex("a=b\n"))
        assertEquals(listOf("NODE_STRING:A-", "NEWLINE:\n"), lex("A-\n"))
        assertEquals(listOf("NODE_STRING:A", "MINUS:-", "TAGEND:>", "TEXT:B\n"), lex("A->B\n"))
    }

    @Test
    fun edgeLabelText() {
        assertEquals(
            listOf("NODE_STRING:A", "START_LINK: -- ", "EDGE_TEXT:go", "LINK: --> ", "NODE_STRING:B", "NEWLINE:\n"),
            lex("A -- go --> B\n"),
        )
        assertEquals(
            listOf("NODE_STRING:A", "START_LINK: -. ", "EDGE_TEXT:a.b", "LINK: .-> ", "NODE_STRING:B", "NEWLINE:\n"),
            lex("A -. a.b .-> B\n"),
        )
        assertEquals(
            listOf("NODE_STRING:A", "START_LINK: -- ", "STR:q", "LINK: --> ", "NODE_STRING:B", "NEWLINE:\n"),
            lex("A -- \"q\" --> B\n"),
        )
    }

    @Test
    fun edgeLabelTextRunsAcrossLinesUntilItsOwnLink() {
        // A thick link does not end a solid edge label.
        assertEquals(
            listOf("NODE_STRING:A", "START_LINK: -- ", "EDGE_TEXT:t ==> B\nC", "LINK: --> ", "NODE_STRING:D", "NEWLINE:\n"),
            lex("A -- t ==> B\nC --> D\n"),
        )
    }

    @Test
    fun keywordsNeedAWordBoundary() {
        assertEquals(listOf("NODE_STRING:styles", "NEWLINE:\n"), lex("styles\n"))
        assertEquals(listOf("STYLE:style", "SPACE: ", "NODE_STRING:A", "NEWLINE:\n"), lex("style A\n"))
        assertEquals(listOf("NODE_STRING:end2", "NEWLINE:\n"), lex("end2\n"))
        assertEquals(listOf("NUM:1", "END:end\n"), lex("1end\n"))
        assertEquals(listOf("DEFAULT:default", "NEWLINE:\n"), lex("default\n"))
        assertEquals(listOf("DOWN:v", "NEWLINE:\n"), lex("v\n"))
        assertEquals(listOf("NODE_STRING:vx", "NEWLINE:\n"), lex("vx\n"))
    }

    @Test
    fun labelStates() {
        // First match, not longest: `)]` is a cylinder end even inside a rectangle.
        assertEquals(listOf("NODE_STRING:A", "SQS:[", "TEXT:foo", "PS:(", "TEXT:bar", "CYLINDEREND:)]", "TEXT:\n"), lex("A[foo(bar)]\n"))
        assertEquals(listOf("NODE_STRING:A", "SQS:[", "TEXT:foo", "PS:(", "TEXT:bar", "PE:)", "TEXT: ", "SQE:]", "NEWLINE:\n"), lex("A[foo(bar) ]\n"))
        assertEquals(listOf("NODE_STRING:A", "SQS:[", "STR:x", "SQE:]", "NEWLINE:\n"), lex("A[\"x\"]\n"))
        assertEquals(listOf("NODE_STRING:A", "SQS:[", "SQE:]", "NEWLINE:\n"), lex("A[\"\"]\n"))
        assertEquals(listOf("NODE_STRING:A", "PS:(", "PS:(", "TEXT:c", "PE:)", "PE:)", "NEWLINE:\n"), lex("A((c))\n"))
        assertEquals(listOf("NODE_STRING:A", "STADIUMSTART:([", "TEXT:s", "STADIUMEND:])", "NEWLINE:\n"), lex("A([s])\n"))
        assertEquals(listOf("NODE_STRING:A", "SQS:[", "TEXT:a;b\nc", "SQE:]", "NEWLINE:\n"), lex("A[a;b\nc]\n"))
    }

    @Test
    fun linkIdTakesTheRunUpToTheLastAt() {
        assertEquals("LINK_ID:A[x@", lex("A[x@y] --> B\n")[0])
        assertEquals(listOf("NODE_STRING:A", "SPACE: ", "LINK_ID:e1@", "LINK:--> ", "NODE_STRING:B", "NEWLINE:\n"), lex("A e1@--> B\n"))
        assertEquals(listOf("NODE_STRING:A", "SHAPE_DATA:@{", "SHAPE_DATA_TEXT: shape: rect "), lex("A@{ shape: rect }\n").subList(0, 3))
    }

    @Test
    fun aLineWithDirectionIsADirectionStatement() {
        assertEquals(listOf("DIRECTION:A --> B direction LR", "NEWLINE:\n"), lex("A --> B direction LR\n"))
    }

    @Test
    fun entityCodesAreErrorsOutsideLabels() {
        assertEquals(listOf("NODE_STRING:A", "ERROR:#quot;", "NEWLINE:\n"), lex("A#quot;\n"))
        assertEquals(listOf("NODE_STRING:A#1", "NEWLINE:\n"), lex("A#1\n"))
        assertEquals(listOf("NODE_STRING:A", "SQS:[", "TEXT:#quot;", "SQE:]", "NEWLINE:\n"), lex("A[#quot;]\n"))
    }

    @Test
    fun unicode() {
        assertEquals(listOf("UNICODE_TEXT:中", "UNICODE_TEXT:文", "NODE_STRING:A", "NEWLINE:\n"), lex("中文A\n"))
        assertEquals(listOf("ERROR:👋", "NEWLINE:\n"), lex("👋\n"))
        assertEquals(listOf("SPACE: ", "NODE_STRING:A", "NEWLINE:\n"), lex(" A\n"))
    }

    @Test
    fun deepNestingNeedsNoRecursion() {
        val text = "A" + "[".repeat(50_000) + "\n"
        val lexer = FlowLexer(text)
        var count = 0
        while (lexer.next().type != Tok.EOF) count++
        assertEquals(25_002, count) // the id, 25,000 `[[` openers, the final TEXT
    }
}
