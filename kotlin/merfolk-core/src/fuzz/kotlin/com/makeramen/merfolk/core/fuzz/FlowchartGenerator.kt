package com.makeramen.merfolk.core.fuzz

// Structure-aware input: builds a flowchart source from tokens, steered by the fuzzer's bytes, so
// most inputs get past the header and into the statement, layout and scene code. Port changes line
// by line to swift/Fuzz/MerfolkFuzz/FlowchartGenerator.swift (which has no lone surrogates: a Swift
// string cannot hold one).

/** Where the generator's choices come from. Returns 0 once the bytes run out, so generation ends. */
internal interface Choices {
    /** A number in 0 until [n]; [n] is at least 1. */
    fun int(n: Int): Int

    fun bool(): Boolean = int(2) == 1

    fun <T> pick(list: List<T>): T = list[int(list.size)]
}

internal object FlowchartGenerator {
    private val preludes = listOf("", "", "", "%% a comment\n", "---\ntitle: T\n---\n", "%%{init: {\"theme\": \"dark\"}}%%\n", "\n  \n", "﻿", "   ")
    private val headers = listOf("flowchart", "graph", "flowchart", "graph", "flowchart", "Flowchart", "GRAPH", "flowchart-elk", "sequenceDiagram", "")
    private val directions = listOf("TD", "TB", "BT", "LR", "RL", "TD", "LR", "", "XY", "td", "\tLR", " TB", "TD;")
    private val separators = listOf("\n", "\n", "\n", ";", ";\n", "\r\n", "\r", "  \n", "\n\n", " ;  ", "", " ")
    private val ids = listOf(
        "A", "B", "C", "D", "A", "B", "n1", "n2", "x", "o", "v", "end", "graph", "subgraph", "a-b", "a_b", "A1", "1", "-1", "中",
        "Ä", "é", "😀", "x.y", "A&B", "id with space", "א", "A‍", "١", "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
    )
    private val shapes = listOf(
        "[" to "]", "(" to ")", "([" to "])", "{" to "}", "((" to "))", "[" to "]", "(" to ")",
        "[[" to "]]", "[(" to ")]", "{{" to "}}", "[/" to "/]", "[\\" to "\\]", ">" to "]", "(((" to ")))", "[/" to "\\]",
        "[" to "", "(" to "]", "{" to ")", "((" to ")",
    )
    private val links = listOf(
        "-->", "-->", "---", "-.->", "-.-", "==>", "===", "--->", "---->", "-..->", "====>", "--------------->", "~~~",
        "--x", "--o", "<-->", "x--x", "o--o", "<-.->", "<==>", "->", "-", "--", "==", "-.", ".-", "-->>", "--&gt;",
    )
    private val inlineLinks = listOf("--" to "-->", "-." to ".->", "==" to "==>", "--" to "---", "-." to ".-", "==" to "===", "--" to "--x")
    private val spaces = listOf(" ", "", " ", "  ", "\t")
    private val textParts = listOf(
        "Start", "a b c", "long label that wraps over several lines in a node", "", " ", "x", "end", "-->", "|", "[", "]", "(", ")", "{",
        "}", ";", "\"", "`", "#", "%%", "&", "<br>", "<br/>", "<BR >", "<b>bold</b>", "&amp;", "#quot;", "#35;", "\\n",
        "😀", "👩‍👩‍👧", "🇫🇷", "️", "é", "́", "́̂̃", "שלום", "مرحبا", "‏", "‮",
        "​", "中文字符", "한국어", " ", "\t", "\u0000", " ", "�", "\uD83D", "\uDE00", "😀\uD83D",
        "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
    )
    private val otherStatements = listOf(
        "subgraph X", "subgraph X [Title]", "end", "style A fill:#f00", "classDef c fill:#fff", "class A c", "click A call cb()",
        "click A \"https://example.com\"", "linkStyle 0 stroke:#f00", "direction LR", "accTitle: t", "accDescr: d", "accDescr { x }",
        "A:::cls", "A@{ shape: rect }", "A e1@--> B", "A --> B & C & D", "A & B --> C", "%%", "%% comment", "%%{init: {}}%%",
        "flowchart TD", "graph LR",
    )
    private val garbage = listOf(
        "graph", "flowchart", " TD", "\n", "\r\n", ";", " ", "A", "B1", "-", "--", "-->", "---", "-.", ".->", "==>", "~~~", "|", "[", "]",
        "(", ")", "{", "}", "((", "))", "\"", "`", "@", "@{", "&", ":::", "#", "%%", "end", "<br>", "中", "👋", "\uD83D", "<", ">", "\\",
    )

    private val smallRepeatCounts = listOf(2, 3, 5, 10, 30, 100)
    private val bigRepeatCounts = listOf(499, 500, 501, 700, 1_999, 2_000, 2_001, 3_000)

    fun generate(c: Choices): String {
        val sb = StringBuilder()
        sb.append(c.pick(preludes))
        sb.append(c.pick(headers))
        val direction = c.pick(directions)
        if (direction.isNotEmpty()) sb.append(' ').append(direction)
        sb.append(c.pick(separators))
        val count = c.int(40)
        for (i in 0 until count) {
            statement(c, sb)
            sb.append(c.pick(separators))
        }
        // A cut, as when text is still streaming in (may split a surrogate pair).
        if (c.int(5) == 0) sb.setLength(c.int(sb.length + 1))
        return sb.toString()
    }

    private fun statement(c: Choices, sb: StringBuilder) {
        when (c.int(12)) {
            0, 1, 2, 3 -> chain(c, sb)
            4 -> node(c, sb)
            5 -> sb.append("%%").append(text(c))
            6 -> sb.append(c.pick(otherStatements))
            7 -> for (k in 0 until 1 + c.int(8)) sb.append(c.pick(garbage))
            8 -> repeated(c, sb)
            9 -> {
                // One long label: a long word, or many short ones.
                val word = c.pick(textParts)
                sb.append(c.pick(ids)).append('[')
                val n = if (c.int(8) == 0) c.int(3_000) else c.int(60)
                for (k in 0 until n) sb.append(word).append(if (c.int(4) == 0) " " else "")
                sb.append(']')
            }
            else -> {
                node(c, sb)
                sb.append(c.pick(spaces)).append('&').append(c.pick(spaces))
                node(c, sb)
                link(c, sb)
                node(c, sb)
            }
        }
    }

    private fun chain(c: Choices, sb: StringBuilder) {
        node(c, sb)
        for (k in 0 until 1 + c.int(4)) {
            link(c, sb)
            node(c, sb)
        }
    }

    /** Many numbered nodes or edges, to reach the node, edge and source-length limits. */
    private fun repeated(c: Choices, sb: StringBuilder) {
        // Mostly small; one in eight reaches a limit, since those inputs are slow.
        val n = if (c.int(8) == 0) c.pick(bigRepeatCounts) else c.pick(smallRepeatCounts)
        val edges = c.bool()
        val separator = c.pick(listOf("\n", ";", " "))
        val link = c.pick(links)
        val step = 1 + c.int(3)
        for (i in 0 until n) {
            sb.append('n').append(i)
            if (edges) sb.append(link).append('n').append((i + step) % n)
            sb.append(separator)
        }
    }

    private fun node(c: Choices, sb: StringBuilder) {
        sb.append(c.pick(ids))
        if (c.bool()) {
            val shape = c.pick(shapes)
            sb.append(shape.first).append(label(c)).append(shape.second)
        }
    }

    private fun link(c: Choices, sb: StringBuilder) {
        sb.append(c.pick(spaces))
        when (c.int(5)) {
            0 -> sb.append(c.pick(links)).append('|').append(text(c)).append('|')
            1 -> {
                val inline = c.pick(inlineLinks)
                sb.append(inline.first).append(' ').append(text(c)).append(' ').append(inline.second)
            }
            else -> sb.append(c.pick(links))
        }
        sb.append(c.pick(spaces))
    }

    private fun label(c: Choices): String = when (c.int(5)) {
        0 -> "\"" + text(c) + "\""
        1 -> "\"`" + text(c) + "`\""
        else -> text(c)
    }

    private fun text(c: Choices): String {
        val sb = StringBuilder()
        for (k in 0 until c.int(6)) sb.append(c.pick(textParts))
        return sb.toString()
    }
}
