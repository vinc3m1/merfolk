package com.makeramen.merfolk.core

// Markdown string labels (`"`**bold** _italic_`"`): the text merfolk draws and its styled spans.
// Port changes line by line to MarkdownLabel.swift.
//
// Mermaid 12.2.0 draws a Markdown label with `markdownToHTML` (marked): paragraphs, `**strong**` and
// `*em*` (`__` and `_` too), backslash escapes, and line breaks where the source breaks the line. It
// shows any other block (a heading, a list, a quote, a rule) as its source text. This is the same subset,
// with CommonMark's rules for which `*` and `_` open and close emphasis.

/** A Markdown label as drawn: [text] with bold and italic [spans] (weight 700 for strong, italic for emphasis). */
internal class MarkdownText(val text: String, val spans: List<TextSpan>)

internal object MarkdownLabel {
    /** Strong text's weight. */
    const val STRONG_WEIGHT: Int = 700

    /**
     * [markdown] (trimmed, `<br>` already turned into `\n`) as drawn: blocks one per line, a paragraph's
     * line breaks kept and its emphasis turned into spans, other blocks as written.
     */
    fun parse(markdown: String): MarkdownText {
        val lines = ArrayList<String>()
        var start = 0
        while (true) {
            val nl = markdown.indexOf('\n', start)
            if (nl < 0) {
                lines.add(markdown.substring(start))
                break
            }
            lines.add(markdown.substring(start, nl))
            start = nl + 1
        }
        val out = StringBuilder()
        val spans = ArrayList<TextSpan>()
        // A paragraph's lines, collected until a blank line or a block that interrupts it.
        val paragraph = ArrayList<String>()
        var raw = false
        var first = true
        fun flush() {
            if (paragraph.isEmpty()) return
            if (!first) out.append('\n')
            first = false
            if (raw) {
                for (k in paragraph.indices) {
                    if (k > 0) out.append('\n')
                    out.append(paragraph[k])
                }
            } else {
                val sb = StringBuilder()
                for (k in paragraph.indices) {
                    if (k > 0) sb.append('\n')
                    sb.append(paragraph[k])
                }
                inline(sb.toString(), out, spans)
            }
            paragraph.clear()
            raw = false
        }
        for (line in lines) {
            val text = trimEnd(trimStart(line))
            if (text.isEmpty()) {
                flush()
                continue
            }
            val kind = blockKind(line)
            if (kind == SINGLE) {
                flush()
                raw = true
                paragraph.add(text)
                flush()
                continue
            }
            if (kind == CONTAINER) {
                if (paragraph.isNotEmpty() && !raw) flush()
                raw = true
                paragraph.add(text)
                continue
            }
            if (kind == UNDERLINE && paragraph.isNotEmpty() && !raw) {
                // A setext heading: the paragraph and its underline, as written.
                raw = true
                paragraph.add(text)
                flush()
                continue
            }
            paragraph.add(text)
        }
        flush()
        return MarkdownText(out.toString(), spans)
    }

    private const val PARAGRAPH = 0
    private const val SINGLE = 1 // a heading, a rule or a fence line: a block of its own
    private const val CONTAINER = 2 // a list item or a quote: later lines continue it
    private const val UNDERLINE = 3 // `===` or `---` under a paragraph

    /** What block [line] starts, by CommonMark's rules (up to three spaces of indent). */
    private fun blockKind(line: String): Int {
        var i = 0
        while (i < line.length && i < 3 && line[i] == ' ') i++
        if (i >= line.length) return PARAGRAPH
        val c = line[i]
        val n = line.length
        fun spaceOrEnd(k: Int): Boolean = k >= n || line[k] == ' ' || line[k] == '\t'
        if (c == '#') {
            var k = i
            while (k < n && line[k] == '#') k++
            if (k - i <= 6 && spaceOrEnd(k)) return SINGLE
        }
        if (c == '>') return CONTAINER
        if ((c == '`' || c == '~') && i + 2 < n && line[i + 1] == c && line[i + 2] == c) return SINGLE
        if (c == '*' || c == '-' || c == '_') {
            var count = 0
            var k = i
            var only = true
            while (k < n) {
                if (line[k] == c) {
                    count++
                } else if (line[k] != ' ' && line[k] != '\t') {
                    only = false
                }
                k++
            }
            if (only && count >= 3) return SINGLE
        }
        if (c == '=' || c == '-') {
            var k = i
            while (k < n && line[k] == c) k++
            while (k < n && (line[k] == ' ' || line[k] == '\t')) k++
            if (k >= n) return UNDERLINE
        }
        if ((c == '-' || c == '*' || c == '+') && spaceOrEnd(i + 1)) return CONTAINER
        if (CharClasses.isDigit(c)) {
            var k = i
            while (k < n && k - i < 9 && CharClasses.isDigit(line[k])) k++
            if (k < n && (line[k] == '.' || line[k] == ')') && spaceOrEnd(k + 1)) return CONTAINER
        }
        return PARAGRAPH
    }

    private fun trimStart(s: String): String {
        var i = 0
        while (i < s.length && (s[i] == ' ' || s[i] == '\t')) i++
        return s.substring(i)
    }

    private fun trimEnd(s: String): String {
        var e = s.length
        while (e > 0 && (s[e - 1] == ' ' || s[e - 1] == '\t')) e--
        return s.substring(0, e)
    }

    /** A run of `*` or `_`: its character, how many are left as text, and whether it can open or close emphasis. */
    private class Delimiter(val char: Char, var count: Int, val original: Int, val canOpen: Boolean, val canClose: Boolean) {
        /** Where its text starts in the output, once known. */
        var outStart = 0
    }

    /**
     * One paragraph's inline text into [out], with its emphasis as spans in [spans] (offsets into [out]).
     * CommonMark's delimiter-run algorithm ("process emphasis"), without links, code spans or HTML,
     * which Mermaid shows as written.
     */
    private fun inline(text: String, out: StringBuilder, spans: MutableList<TextSpan>) {
        // Pieces: text (an index into texts) or a delimiter (an index into delimiters), in order.
        val texts = ArrayList<String>()
        val delimiters = ArrayList<Delimiter>()
        val pieceIsDelimiter = ArrayList<Boolean>()
        val pieceIndex = ArrayList<Int>()
        val buffer = StringBuilder()
        var i = 0
        val n = text.length
        fun flushText() {
            if (buffer.isEmpty()) return
            pieceIsDelimiter.add(false)
            pieceIndex.add(texts.size)
            texts.add(buffer.toString())
            buffer.setLength(0)
        }
        while (i < n) {
            val c = text[i]
            if (c == '\\' && i + 1 < n && isAsciiPunctuation(text[i + 1])) {
                buffer.append(text[i + 1])
                i += 2
                continue
            }
            if (c == '*' || c == '_') {
                var k = i
                while (k < n && text[k] == c) k++
                val before = if (i == 0) ' ' else text[i - 1]
                val after = if (k >= n) ' ' else text[k]
                val leftFlanking = !isWhite(after) && (!isPunctuation(after) || isWhite(before) || isPunctuation(before))
                val rightFlanking = !isWhite(before) && (!isPunctuation(before) || isWhite(after) || isPunctuation(after))
                val canOpen: Boolean
                val canClose: Boolean
                if (c == '*') {
                    canOpen = leftFlanking
                    canClose = rightFlanking
                } else {
                    canOpen = leftFlanking && (!rightFlanking || isPunctuation(before))
                    canClose = rightFlanking && (!leftFlanking || isPunctuation(after))
                }
                flushText()
                pieceIsDelimiter.add(true)
                pieceIndex.add(delimiters.size)
                delimiters.add(Delimiter(c, k - i, k - i, canOpen, canClose))
                i = k
                continue
            }
            buffer.append(c)
            i++
        }
        flushText()

        // Process emphasis, as CommonMark does: each closer, first to last, with the nearest opener before
        // it that matches. The delimiters still in play are a linked list, and the search for an opener
        // stops where an earlier search for the same kind of closer failed, so this is linear.
        val count = delimiters.size
        val prev = IntArray(count) { it - 1 }
        val next = IntArray(count) { if (it + 1 < count) it + 1 else -1 }
        fun remove(k: Int) {
            val p = prev[k]
            val q = next[k]
            if (p >= 0) next[p] = q
            if (q >= 0) prev[q] = p
        }
        // By character, by whether the closer can open, and by its length mod 3.
        val bottom = IntArray(12) { -1 }
        val matchOpener = ArrayList<Int>()
        val matchCloser = ArrayList<Int>()
        val matchStrong = ArrayList<Boolean>()
        var current = if (count > 0) 0 else -1
        while (current >= 0) {
            val d = delimiters[current]
            if (!d.canClose) {
                current = next[current]
                continue
            }
            val key = (if (d.char == '*') 0 else 6) + (if (d.canOpen) 3 else 0) + d.original % 3
            var opener = prev[current]
            var found = -1
            while (opener >= 0 && opener > bottom[key]) {
                val o = delimiters[opener]
                if (o.char == d.char && o.canOpen) {
                    // The rule of 3.
                    val both = o.canClose || d.canOpen
                    if (!both || (o.original + d.original) % 3 != 0 || (o.original % 3 == 0 && d.original % 3 == 0)) {
                        found = opener
                        break
                    }
                }
                opener = prev[opener]
            }
            if (found < 0) {
                bottom[key] = prev[current]
                val after = next[current]
                if (!d.canOpen) remove(current)
                current = after
                continue
            }
            val o = delimiters[found]
            val strong = o.count >= 2 && d.count >= 2
            val use = if (strong) 2 else 1
            o.count -= use
            d.count -= use
            matchOpener.add(found)
            matchCloser.add(current)
            matchStrong.add(strong)
            // The delimiters between them are out of play.
            next[found] = current
            prev[current] = found
            if (o.count == 0) remove(found)
            if (d.count == 0) {
                val after = next[current]
                remove(current)
                current = after
            }
        }

        // The output, and where each delimiter's leftover text starts.
        val base = out.length
        for (p in pieceIsDelimiter.indices) {
            if (pieceIsDelimiter[p]) {
                val d = delimiters[pieceIndex[p]]
                d.outStart = out.length
                for (k in 0 until d.count) out.append(d.char)
            } else {
                out.append(texts[pieceIndex[p]])
            }
        }
        if (matchOpener.isEmpty()) return
        // Bold and italic depth per unit, then runs.
        val length = out.length - base
        val bold = IntArray(length + 1)
        val italic = IntArray(length + 1)
        for (m in matchOpener.indices) {
            val o = delimiters[matchOpener[m]]
            val c = delimiters[matchCloser[m]]
            val s = o.outStart + o.count - base
            val e = c.outStart - base
            if (e <= s) continue
            val depth = if (matchStrong[m]) bold else italic
            depth[s]++
            depth[e]--
        }
        var b = 0
        var it = 0
        var runStart = -1
        var runBold = false
        var runItalic = false
        for (k in 0..length) {
            if (k < length) {
                b += bold[k]
                it += italic[k]
            }
            val nb = k < length && b > 0
            val ni = k < length && it > 0
            if (runStart >= 0 && (nb != runBold || ni != runItalic)) {
                spans.add(TextSpan(base + runStart, base + k, TextStyle(if (runBold) STRONG_WEIGHT else 400, runItalic)))
                runStart = -1
            }
            if (runStart < 0 && (nb || ni)) {
                runStart = k
                runBold = nb
                runItalic = ni
            }
        }
    }

    private fun isWhite(c: Char): Boolean = c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\u000c' || c == '\u00a0' ||
        (c >= '\u2000' && c <= '\u200a') || c == '\u3000' || c == '\u202f' || c == '\u205f' || c == '\u1680'

    private fun isAsciiPunctuation(c: Char): Boolean =
        (c in '!'..'/') || (c in ':'..'@') || (c in '['..'`') || (c in '{'..'~')

    /** ASCII punctuation, and the general punctuation and symbol blocks (an approximation of Unicode's P and S classes). */
    private fun isPunctuation(c: Char): Boolean =
        isAsciiPunctuation(c) || (c in '\u00a1'..'\u00bf') || c == '\u00d7' || c == '\u00f7' || (c in '\u2010'..'\u2027') ||
            (c in '\u2030'..'\u205e') || (c in '\u3001'..'\u3003') || (c in '\u3008'..'\u3011')
}
