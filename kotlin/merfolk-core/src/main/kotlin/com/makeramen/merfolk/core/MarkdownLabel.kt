package com.makeramen.merfolk.core

// Markdown string labels (`"`**bold** _italic_`"`): the text merfolk draws and its styled spans.
// Port changes line by line to MarkdownLabel.swift.
//
// Mermaid 12.2.0 draws a Markdown label with `markdownToHTML` (marked): paragraphs, `**strong**` and
// `*em*` (`__` and `_` too), backslash escapes, and line breaks where the source breaks the line. It
// shows any other block (a heading, a list, a quote, a rule) as its source text. This is the same subset;
// a paragraph's inline text is lexed as marked lexes it ([MarkedInline]), not by CommonMark's rules.

/** A Markdown label as drawn: [text] with bold and italic [spans] (weight 700 for strong, italic for emphasis). */
internal class MarkdownText(val text: String, val spans: List<TextSpan>)

internal object MarkdownLabel {
    /** Strong text's weight. */
    const val STRONG_WEIGHT: Int = 700

    /**
     * [markdown] (trimmed, `<br>` already turned into `\n`) as drawn: blocks one per line, a paragraph's
     * line breaks kept and its emphasis turned into spans, other blocks as written. Past the label
     * length limit only its head is read, and the text drawn ends in `…` ([LabelLength]). Each
     * paragraph's inline lexing is charged to [control], when there is one (where a parser reads
     * the label), a unit per UTF-16 unit.
     */
    fun parse(markdown: String, control: Control? = null): MarkdownText {
        val cut = markdown.length > LabelLength.MAX_LENGTH
        val drawn = parseWhole(if (cut) LabelLength.head(markdown) else markdown, control)
        if (!cut) return drawn
        return MarkdownText(drawn.text + LabelLength.MARKER, drawn.spans)
    }

    private fun parseWhole(markdown: String, control: Control?): MarkdownText {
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
                inline(sb.toString(), out, spans, control)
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

    /**
     * One paragraph's inline text into [out], with its emphasis as spans in [spans] (offsets into [out]):
     * marked's inline lexer as Mermaid draws its tokens ([MarkedInline]).
     */
    private fun inline(text: String, out: StringBuilder, spans: MutableList<TextSpan>, control: Control?) {
        val base = out.length
        val styles = ArrayList<Int>()
        MarkedInline.lex(text, out, styles, control)
        val length = out.length - base
        var runStart = -1
        var runStyle = 0
        for (k in 0..length) {
            val style = if (k < length) styles[k] else 0
            if (runStart >= 0 && style != runStyle) {
                val bold = runStyle and MarkedInline.BOLD != 0
                val italic = runStyle and MarkedInline.ITALIC != 0
                spans.add(TextSpan(base + runStart, base + k, TextStyle(if (bold) STRONG_WEIGHT else 400, italic)))
                runStart = -1
            }
            if (runStart < 0 && style != 0) {
                runStart = k
                runStyle = style
            }
        }
    }
}
