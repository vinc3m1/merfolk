package com.makeramen.merfolk.core

import kotlin.random.Random

// Seeded random Markdown messages for MarkdownSplitPropertyTest.kt, each with what CommonMark reads in it: the
// body of every mermaid fence, in order, and where a line leaves a list item that held one. Port changes line by
// line to swift/Tests/MerfolkCoreTests/MarkdownMessages.swift: the Swift twin draws from KotlinRandom (Kotlin's
// Random), so both languages split the same messages, and MarkdownSplitPropertyTest pins them. Only nextInt(n) is
// drawn.
//
// The messages keep to Markdown whose reading is plain, so the generator knows it: a blank line after every
// paragraph, block quote and list (so no line is a lazy continuation, and no list item interrupts a paragraph),
// and none of the next top-level lines indented after a list. Within that: paragraphs, setext and ATX headings
// and thematic breaks, with the next block straight after them (a list numbered 10 or an empty item under a
// setext heading); mermaid fences of backticks or tildes, three to five long, indented 0 to 3, `mermaid` in any
// case and with more words; other fences and indented code holding mermaid fences, which stay text; lists
// (bullets, ordered from 1, 2 or 10 with `.` or `)`, empty items, a tab after the marker, nested lists) holding
// fences, text after them and block quotes; block quotes holding paragraphs and fences; fences left open at the
// end of the message, of a list item or of a quote; and every line ended by LF, CRLF or a lone CR, the last
// one sometimes not at all.

/** A message, the bodies of its mermaid fences (lines without line breaks), and where a part must start. */
internal class MarkdownMessage(val text: String, val diagrams: List<List<String>>, val cuts: List<Int>)

/** The messages of one seed, in order: [next] writes the next. */
internal class MarkdownMessages(seed: Int) {
    private val random = Random(seed)
    private val sb = StringBuilder()
    private val diagrams = ArrayList<List<String>>()
    private val cuts = ArrayList<Int>()

    /** The prefix of the next line when it is a list item's first (its marker), else null. */
    private var first: String? = null

    /** The last line ended with a lone `\r`: an empty line after it must not end with `\n`, or the two make one break. */
    private var lastCr = false

    /** A list item that held a diagram has ended: the next line that is not blank leaves it, and a part starts there. */
    private var pendingCut = false

    /** A quote or a list has ended: what comes next in its container needs a blank line first. */
    private var needBlank = false

    /** The block quotes being written (diagrams in them do not count for a list item's cut). */
    private var quoteDepth = 0

    /** Diagrams written outside block quotes so far. */
    private var direct = 0

    /** A fence was left open at the end of the message: nothing more is written. */
    private var ended = false

    /** Where the last line starts, and where its line break does. */
    private var lastLineStart = 0
    private var lastBreakStart = 0

    private fun int(n: Int): Int = random.nextInt(n)

    private fun chance(n: Int): Boolean = random.nextInt(n) == 0

    private fun <T> pick(list: List<T>): T = list[random.nextInt(list.size)]

    fun next(): MarkdownMessage {
        sb.setLength(0)
        diagrams.clear()
        cuts.clear()
        first = null
        lastCr = false
        pendingCut = false
        needBlank = false
        quoteDepth = 0
        direct = 0
        ended = false
        val n = 1 + int(5)
        // The last block ended itself (a heading, a break, a fence): the next may follow with no blank line.
        var closedLeaf = false
        var afterList = false
        for (i in 0 until n) {
            if (ended) break
            if (i > 0 && !(closedLeaf && chance(2))) blank("")
            needBlank = false
            val last = i == n - 1
            val k = int(11)
            closedLeaf = k in 2..6
            when (k) {
                0, 1 -> paragraph("")
                2 -> setext()
                3 -> line("", pick(HEADINGS))
                4, 5 -> fence("", if (afterList) 0 else int(4), last)
                6 -> if (!afterList && chance(2)) indentedCode() else otherFence("")
                7, 8 -> list("", 0, last)
                else -> quote("", last)
            }
            afterList = k == 7 || k == 8
        }
        // One time in three the last line has no line break (unless it is empty).
        if (sb.length > lastLineStart && lastBreakStart > lastLineStart && chance(3)) sb.setLength(lastBreakStart)
        return MarkdownMessage(sb.toString(), ArrayList(diagrams), ArrayList(cuts))
    }

    /** Writes a line: the pending list marker or [rest], then [content], then a line break. */
    private fun line(rest: String, content: String) {
        val text = (first ?: rest) + content
        first = null
        if (pendingCut && text.isNotBlank()) {
            cuts.add(sb.length)
            pendingCut = false
        }
        lastLineStart = sb.length
        sb.append(text)
        lastBreakStart = sb.length
        val k = int(8)
        var end = if (k == 0) "\r" else if (k == 1) "\r\n" else "\n"
        if (lastCr && text.isEmpty() && end == "\n") end = "\r"
        sb.append(end)
        lastCr = end == "\r"
    }

    /** A blank line in a container whose lines start with [rest]: its `>`s, and its indentation or none. */
    private fun blank(rest: String) {
        val q = rest.lastIndexOf('>')
        line(rest.substring(0, q + 1) + (if (chance(2)) rest.substring(q + 1) else ""), "")
        needBlank = false
    }

    private fun words(): String {
        val sb = StringBuilder(pick(FIRST_WORDS))
        for (i in 0 until int(5)) sb.append(' ').append(pick(WORDS))
        return sb.toString()
    }

    private fun paragraph(rest: String) {
        for (i in 0 until 1 + int(2)) line(rest, words())
    }

    private fun setext() {
        paragraph("")
        line("", pick(UNDERLINES))
    }

    /**
     * A mermaid fence at [rest], indented [indent]; left open (no closing fence: the end of the message or of its
     * container closes it) one time in six when [mayStayOpen]. Returns whether it was left open.
     */
    private fun fence(rest: String, indent: Int, mayStayOpen: Boolean): Boolean {
        val mark = (if (chance(3)) "~" else "`").repeat(3 + int(3))
        val pad = " ".repeat(indent)
        line(rest, pad + mark + pick(INFOS))
        val body = ArrayList<String>()
        for (k in 0 until 1 + int(4)) {
            if (k > 0 && chance(5)) {
                // A blank line in the body, with some of the fence's indentation or none.
                val q = rest.lastIndexOf('>')
                line(rest.substring(0, q + 1) + (if (chance(2)) rest.substring(q + 1) + " ".repeat(int(indent + 1)) else ""), "")
                body.add("")
            }
            val c = pick(BODY)
            line(rest, pad + c)
            body.add(c)
        }
        val open = mayStayOpen && chance(6)
        if (!open) line(rest, " ".repeat(int(4)) + mark + (if (chance(3)) mark.substring(0, int(3)) else "") + (if (chance(4)) "  " else ""))
        diagrams.add(body)
        if (quoteDepth == 0) direct++
        return open
    }

    /** A fence that is not mermaid's, or a longer one around a mermaid fence: text. */
    private fun otherFence(rest: String) {
        val outer = pick(OUTER_FENCES)
        line(rest, outer + pick(OUTER_INFOS))
        val inner = if (outer == "```") "~~~" else "```"
        line(rest, inner + "mermaid")
        line(rest, pick(BODY))
        line(rest, inner)
        line(rest, outer)
    }

    /** Indented code holding a mermaid fence: text. Four spaces or a tab. */
    private fun indentedCode() {
        val pad = if (chance(2)) "\t" else "    "
        line("", "$pad```mermaid")
        line("", pad + pick(BODY))
        line("", "$pad```")
    }

    /** A list in a container whose lines start with [rest], [depth] lists deep; the message's last block when [last]. */
    private fun list(rest: String, depth: Int, last: Boolean) {
        val ordered = chance(2)
        val delimiter = if (chance(3)) ")" else "."
        var number = pick(STARTS)
        val bullet = pick(BULLETS)
        val items = 1 + int(3)
        for (k in 0 until items) {
            if (ended) return
            val marker = if (ordered) "$number$delimiter" else bullet
            number++
            val lastItem = k == items - 1
            val open = item(rest, marker, depth, last && lastItem, !lastItem)
            // A fence left open is closed by the next item's marker, with no blank line between.
            if (!lastItem && !open && (needBlank || chance(3))) blank(rest)
        }
        needBlank = true
    }

    /**
     * One list item: its marker line, then fences, text, block quotes and a nested list. Returns whether it ends in
     * a fence left open, which the next item's marker closes ([mayLeaveOpen]) or the end of the message ([last]).
     */
    private fun item(rest: String, marker: String, depth: Int, last: Boolean, mayLeaveOpen: Boolean): Boolean {
        val tab = rest.isEmpty() && chance(4)
        val empty = !tab && chance(6)
        val inner: String
        if (tab) {
            // A tab after the marker reaches column 4: the item's content starts there, and its lines are indented
            // by a tab or four spaces.
            first = marker + "\t"
            inner = if (chance(2)) "\t" else "    "
        } else {
            val spaces = if (empty) 1 else 1 + int(2)
            first = rest + marker + (if (empty) "" else " ".repeat(spaces))
            inner = rest + " ".repeat(marker.length + spaces)
        }
        val before = direct
        line(inner, if (empty) "" else words())
        var open = false
        val blocks = (if (empty) 1 else 0) + int(3)
        for (b in 0 until blocks) {
            if (ended) return false
            open = false
            val lastBlock = b == blocks - 1
            val k = int(6)
            // An empty item's content starts on the next line; a nested list starts after a blank line.
            if (needBlank || (!(empty && b == 0) && (k >= 4 || chance(2)))) blank(inner)
            when (k) {
                0, 1 -> {
                    open = fence(inner, int(4), lastBlock && (mayLeaveOpen || last))
                    if (open && last) ended = true
                }
                2 -> paragraph(inner)
                3 -> quote(inner, last && lastBlock)
                else -> if (depth == 0 && !(empty && b == 0)) list(inner, depth + 1, last && lastBlock) else paragraph(inner)
            }
        }
        if (direct > before && !ended) pendingCut = true
        return open
    }

    /** A block quote in a container whose lines start with [rest]: paragraphs and fences, the last one maybe open. */
    private fun quote(rest: String, last: Boolean) {
        quoteDepth++
        val q = "$rest> "
        val blocks = 1 + int(2)
        for (b in 0 until blocks) {
            if (b > 0) blank(q)
            if (chance(2)) {
                paragraph(q)
            } else if (fence(q, int(4), b == blocks - 1) && last) {
                ended = true
            }
        }
        quoteDepth--
        needBlank = true
    }

    private companion object {
        val HEADINGS = listOf("# Title", "## Steps:", "***", "___", "### Notes ###")
        val UNDERLINES = listOf("===", "=", "-", "--", "---")
        val INFOS = listOf("mermaid", "Mermaid", "mermaid title here", " mermaid", "MERMAID")
        val OUTER_FENCES = listOf("````", "~~~", "```")
        val OUTER_INFOS = listOf("markdown", "js", "")
        val BODY = listOf("graph TD", "  A --> B", "A-->B;", "%% a note", "sequenceDiagram", "    A->>B: hi", "x\ty", "  C[\"a b\"]")
        val FIRST_WORDS = listOf("Step:", "This", "Here", "alpha", "x\ty", "Note", "mermaid")
        val WORDS = listOf("beta", "`code`", "*em*", "x\ty", "```mermaid", "1.", "-", "> q", "[link](u)", "~~~", "shows X.")
        val STARTS = listOf(1, 1, 2, 10)
        val BULLETS = listOf("-", "*", "+")
    }
}
