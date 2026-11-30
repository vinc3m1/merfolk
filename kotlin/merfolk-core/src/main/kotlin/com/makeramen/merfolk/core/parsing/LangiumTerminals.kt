package com.makeramen.merfolk.core

// The terminals of Mermaid 12.2.0's common Langium grammar (packages/parser/src/language/common/
// common.langium, MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md), as
// Chevrotain matches them, for the pie, radar, packet and architecture lexers, and the common value
// converter's clean-ups of `title`, `accTitle` and `accDescr` values ([single] and [block]), which
// every Langium family uses: internal. Port changes line by line to LangiumTerminals.swift.
//
// Each matcher answers where its terminal ends at a position, or -1. The three that can fail for a
// reason more text may mend (STRING's closing quote, an ACC_DESCR block's `}`, the `{` after a bare
// `accDescr`) answer a [TerminalMatch] instead: the end, or the reason. A lexer that finds no rule
// matching at a position reports the reason of the last such matcher it tried there ([PLAIN] when none
// gave one). Each lexer picks its rules by the position's first character, and no character leads to
// two of these matchers, so at most one gives a reason at a position and the order never shows.
// (Architecture's ARCH_TITLE reads a quoted text inside `[…]` with [quotedEnd] and drops the reason:
// it is the STRING rule's at the quote, not ARCH_TITLE's at the `[`.) The lexers try their token types
// in the order Langium's token builder gives them (checked against Mermaid's generated lexer: the
// grammar's keywords, then its terminals, then the common ones: ACC_DESCR, ACC_TITLE, TITLE, STRING,
// ID, NEWLINE, WHITESPACE and the hidden YAML, DIRECTIVE and SINGLE_LINE_COMMENT). The common
// terminals that start with `[\t ]*` are tried after white space here, which gives the same tokens
// (white space is hidden) with ranges that start at the word.
//
// Every matcher runs in linear time over a text: the patterns that look ahead (a string's closing
// quote, an accessibility block's `}`, a YAML block's closing `---`, a directive's `}%%`) remember
// where a search failed, so a later attempt in the same stretch fails at once.

internal class LangiumTerminals(
    private val text: String,
    private val virtualNewline: Int,
    private val holdAtOpenDescription: Boolean = true,
) {
    private val n = text.length

    /**
     * Where a `%%{` that is not (yet) a directive, an opening `---` line with no closing one, or an
     * `accDescr {` with no `}` after it, starts, or -1: Mermaid's hidden DIRECTIVE and YAML rules and
     * its ACC_DESCR block would take everything up to a `}%%`, `---` or `}` written later, so no
     * statement after it is complete. The first one the matchers meet before [virtualNewline] (an index
     * of [text]) is kept: it says what the lexer has read so far, not how one match went. With
     * [holdAtOpenDescription] false an open `accDescr {` does not count, as the pie and radar lexers
     * have always read it.
     */
    var heldFrom = -1
        private set

    private val quoteFrom = intArrayOf(-1, -1)
    private val quoteTo = intArrayOf(-1, -1)
    private val quoteResult = intArrayOf(-1, -1)
    private val lastBrace: Int = text.lastIndexOf('}')
    private var yamlNoCloseFrom = -1
    private var directiveNoCloseFrom = -1

    /** `[\t ]+`. */
    fun whitespaceEnd(p: Int): Int {
        var e = p
        while (e < n && (text[e] == ' ' || text[e] == '\t')) e++
        return if (e > p) e else -1
    }

    /** NEWLINE, `\r?\n`. */
    fun newlineEnd(p: Int): Int {
        if (text[p] == '\n') return p + 1
        if (text[p] == '\r' && p + 1 < n && text[p + 1] == '\n') return p + 2
        return -1
    }

    /** [word] at [p], then a `%%` or no non-space character: a keyword Mermaid's token builder restricts (`word(?:(?=%%)|(?!\S))`). */
    fun keywordAt(word: String, p: Int): Boolean {
        if (!MermaidSource.startsWith(text, word, p)) return false
        val e = p + word.length
        if (e >= n) return true
        if (MermaidSource.startsWith(text, "%%", e)) return true
        return CharClasses.isJsSpace(text[e])
    }

    /** ID, `[\w]([-\w]*\w)?`: word characters and hyphens, not ending with a hyphen. */
    fun idEnd(p: Int): Int {
        if (!isWord(text[p])) return -1
        var e = p + 1
        var last = p + 1
        while (e < n && (isWord(text[e]) || text[e] == '-')) {
            e++
            if (isWord(text[e - 1])) last = e
        }
        return last
    }

    /** TITLE, `title(?:[\t ][^\n\r]*?(?=%%)|[\t ][^\n\r]*|)`: always matches after the word, or -1 without it. */
    fun titleEnd(p: Int): Int {
        if (!MermaidSource.startsWith(text, TITLE_WORD, p)) return -1
        val q = p + TITLE_WORD.length
        if (q < n && (text[q] == ' ' || text[q] == '\t')) return valueEnd(q + 1)
        return q
    }

    /** ACC_TITLE, `accTitle[\t ]*:` and the line to a `%%` or its end. */
    fun accTitleEnd(p: Int): Int {
        if (!MermaidSource.startsWith(text, ACC_TITLE_WORD, p)) return -1
        var i = p + ACC_TITLE_WORD.length
        while (i < n && (text[i] == ' ' || text[i] == '\t')) i++
        if (i >= n || text[i] != ':') return -1
        return valueEnd(i + 1)
    }

    /**
     * ACC_DESCR: `accDescr[\t ]*:` and the line to a `%%` or its end, or `accDescr\s*{[^}]*}`. It fails
     * as [UNCLOSED_DESCRIPTION] at a `{` with no `}` after it, and at an `accDescr` with nothing but
     * white space after it to the end of the source (a `{` may still come). A `{` with no `}` after it
     * yet sets [heldFrom]: a `}` written later would make a block of every line up to it.
     */
    fun accDescrEnd(p: Int): TerminalMatch {
        if (!MermaidSource.startsWith(text, ACC_DESCR_WORD, p)) return TerminalMatch.NO_MATCH
        var i = p + ACC_DESCR_WORD.length
        while (i < n && (text[i] == ' ' || text[i] == '\t')) i++
        if (i < n && text[i] == ':') return TerminalMatch(valueEnd(i + 1))
        i = MermaidLexing.skipSpaces(text, p + ACC_DESCR_WORD.length)
        if (i >= n || text[i] != '{') return if (i >= virtualNewline) TerminalMatch.failed(UNCLOSED_DESCRIPTION) else TerminalMatch.NO_MATCH
        if (lastBrace <= i) {
            if (holdAtOpenDescription && heldFrom < 0 && p < virtualNewline) heldFrom = p
            return TerminalMatch.failed(UNCLOSED_DESCRIPTION)
        }
        return TerminalMatch(text.indexOf('}', i + 1) + 1)
    }

    /** STRING, `"([^"\\]|\\.)*"|'([^'\\]|\\.)*'`: a quote, then other characters or escapes up to the same quote. */
    fun stringEnd(p: Int): TerminalMatch {
        val q = text[p]
        if (q != '"' && q != '\'') return TerminalMatch.NO_MATCH
        return quotedEnd(p)
    }

    /**
     * The end of a quoted text whose opening quote is at [p] (`"([^"\\]|\\.)*"` or the same with `'`),
     * past its closing quote, or [UNCLOSED_DOUBLE] or [UNCLOSED_SINGLE] when the text has none. Each
     * search is kept: a quote of the same kind inside its stretch was escaped content there, so a
     * search from it reads the same characters and ends the same way.
     */
    fun quotedEnd(p: Int): TerminalMatch {
        val q = text[p]
        val slot = if (q == '"') 0 else 1
        val unclosed = if (slot == 0) UNCLOSED_DOUBLE else UNCLOSED_SINGLE
        if (p > quoteFrom[slot] && p < quoteTo[slot]) {
            return if (quoteResult[slot] < 0) TerminalMatch.failed(unclosed) else TerminalMatch(quoteResult[slot])
        }
        var i = p + 1
        var result = -1
        while (i < n) {
            val c = text[i]
            if (c == q) {
                result = i + 1
                break
            }
            if (c == '\\') {
                if (i + 1 >= n || CharClasses.isDotLineEnd(text[i + 1])) break
                i += 2
                continue
            }
            i++
        }
        quoteFrom[slot] = p
        quoteTo[slot] = i
        quoteResult[slot] = result
        return if (result < 0) TerminalMatch.failed(unclosed) else TerminalMatch(result)
    }

    /**
     * The hidden YAML rule, `---[\t ]*\r?\n(?:[\S\s]*?\r?\n)?---(?:\r?\n|(?!\S))`. An opening line with
     * no closing one yet sets [heldFrom]: a `---` written later would hide what comes after it.
     */
    fun yamlEnd(p: Int): Int {
        val open = yamlOpenEnd(p)
        if (open < 0) return -1
        // The optional group first: the shortest stretch that ends with a line break before `---`.
        if (yamlNoCloseFrom < 0 || open < yamlNoCloseFrom) {
            var c = open
            while (true) {
                c = text.indexOf('\n', c)
                if (c < 0) break
                if (MermaidSource.startsWith(text, "---", c + 1)) {
                    val e = fenceEnd(c + 4)
                    if (e >= 0) return e
                }
                c++
            }
            yamlNoCloseFrom = open
        }
        if (MermaidSource.startsWith(text, "---", open)) {
            val e = fenceEnd(open + 3)
            if (e >= 0) return e
        }
        if (heldFrom < 0 && p < virtualNewline) heldFrom = p
        return -1
    }

    /** The YAML rule's opening line, `---[\t ]*\r?\n`, at [p]: where the line after it starts, or -1. */
    private fun yamlOpenEnd(p: Int): Int {
        if (!MermaidSource.startsWith(text, "---", p)) return -1
        var i = p + 3
        while (i < n && (text[i] == ' ' || text[i] == '\t')) i++
        if (i < n && text[i] == '\r') i++
        if (i >= n || text[i] != '\n') return -1
        return i + 1
    }

    /** `(?:\r?\n|(?!\S))` at [p]: past a line break, or [p] before white space or the end; -1 otherwise. */
    private fun fenceEnd(p: Int): Int {
        if (p >= n) return p
        if (text[p] == '\n') return p + 1
        if (text[p] == '\r' && p + 1 < n && text[p + 1] == '\n') return p + 2
        return if (CharClasses.isJsSpace(text[p])) p else -1
    }

    /**
     * The hidden DIRECTIVE rule at a `%%{` (`%%{[\S\s]*?}%%(?:\r?\n|(?!\S))`), else SINGLE_LINE_COMMENT
     * (`%%[^\n\r]*`); -1 when [p] has no `%%`. A `%%{` with no `}%%` yet sets [heldFrom].
     */
    fun commentEnd(p: Int): Int {
        if (!MermaidSource.startsWith(text, "%%", p)) return -1
        if (p + 2 < n && text[p + 2] == '{') {
            val from = p + 3
            if (directiveNoCloseFrom < 0 || from < directiveNoCloseFrom) {
                var r = from
                while (true) {
                    r = text.indexOf("}%%", r)
                    if (r < 0) break
                    val e = fenceEnd(r + 3)
                    if (e >= 0) return e
                    r++
                }
                directiveNoCloseFrom = from
            }
            if (heldFrom < 0 && p < virtualNewline) heldFrom = p
        }
        return lineEnd(p + 2)
    }

    /** The end of [p]'s line: the next `\n` or `\r`, or the end. */
    private fun lineEnd(p: Int): Int {
        var i = p
        while (i < n && text[i] != '\n' && text[i] != '\r') i++
        return i
    }

    /** The first `%%` from [p] on its line, or the line's end: where `[^\n\r]*?(?=%%)|[^\n\r]*` stops. */
    private fun valueEnd(p: Int): Int {
        var i = p
        while (i < n && text[i] != '\n' && text[i] != '\r') {
            if (text[i] == '%' && i + 1 < n && text[i + 1] == '%') return i
            i++
        }
        return i
    }

    // ---- Values ----

    /** Langium's STRING conversion: the quotes off, `\b`, `\f`, `\n`, `\r`, `\t`, `\v`, `\0` decoded, any other `\c` as `c`. */
    fun stringValue(s: Int, e: Int): String {
        val out = StringBuilder(e - s)
        var i = s + 1
        while (i < e - 1) {
            val c = text[i]
            if (c == '\\' && i + 1 < e - 1) {
                i++
                out.append(
                    when (val d = text[i]) {
                        'b' -> '\b'
                        'f' -> '\u000C'
                        'n' -> '\n'
                        'r' -> '\r'
                        't' -> '\t'
                        'v' -> '\u000B'
                        '0' -> '\u0000'
                        else -> d
                    },
                )
            } else {
                out.append(c)
            }
            i++
        }
        return out.toString()
    }

    /** TITLE's value (`title([\t ][^\n\r]*|)`): trimmed, runs of two or more tabs and spaces as one space. */
    fun titleValue(s: Int, e: Int): String = single(text.substring(s + TITLE_WORD.length, e))

    /** ACC_TITLE's value (`accTitle[\t ]*:([^\n\r]*)`), as [titleValue], then commonDb's clean-up. */
    fun accTitleValue(s: Int, e: Int): String {
        var i = s + ACC_TITLE_WORD.length
        while (text[i] != ':') i++
        return MermaidLexing.accTitle(single(text.substring(i + 1, e)))
    }

    /** ACC_DESCR's value: a line as [titleValue]; a block with Langium's line clean-ups; then commonDb's. */
    fun accDescrValue(s: Int, e: Int): String {
        var i = s + ACC_DESCR_WORD.length
        while (text[i] == ' ' || text[i] == '\t') i++
        if (text[i] == ':') return MermaidLexing.accDescription(single(text.substring(i + 1, e)))
        while (text[i] != '{') i++
        return MermaidLexing.accDescription(block(text.substring(i + 1, e - 1)))
    }

    internal companion object {
        // Why a matcher failed (TerminalMatch.failure).
        const val PLAIN = 0
        const val UNCLOSED_DOUBLE = 1
        const val UNCLOSED_SINGLE = 2
        const val UNCLOSED_DESCRIPTION = 3

        const val TITLE_WORD = "title"
        const val ACC_TITLE_WORD = "accTitle"
        const val ACC_DESCR_WORD = "accDescr"

        /** JavaScript's `\w`: ASCII letters, digits and `_`. */
        fun isWord(c: Char): Boolean = (c in 'a'..'z') || (c in 'A'..'Z') || (c in '0'..'9') || c == '_'

        /** Langium's single-line clean-up: JavaScript's trim, then `[\t ]{2,}` as one space. */
        fun single(s: String): String = collapse(MermaidLexing.jsTrim(s))

        /** `replace(/[\t ]{2,}/gm, ' ')`. */
        private fun collapse(s: String): String {
            val out = StringBuilder(s.length)
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if ((c == ' ' || c == '\t') && i + 1 < s.length && (s[i + 1] == ' ' || s[i + 1] == '\t')) {
                    while (i < s.length && (s[i] == ' ' || s[i] == '\t')) i++
                    out.append(' ')
                    continue
                }
                out.append(c)
                i++
            }
            return out.toString()
        }

        /**
         * Langium's block clean-up for `accDescr { … }`, four global multi-line replacements as JavaScript
         * runs them: `^\s*` and `\s+$` removed, `[\t ]{2,}` as one space, `[\n\r]{2,}` as one line break.
         */
        fun block(s: String): String {
            // ^\s* at every line start: white space runs that start a line go (blank lines with them).
            val a = StringBuilder(s.length)
            var i = 0
            while (i < s.length) {
                if (i == 0 || CharClasses.isDotLineEnd(s[i - 1])) {
                    var j = i
                    while (j < s.length && CharClasses.isJsSpace(s[j])) j++
                    if (j > i) {
                        i = j
                        continue
                    }
                }
                a.append(s[i])
                i++
            }
            // \s+$: from each white space character, the longest run that ends at a line terminator
            // (not taken) or at the end goes.
            val t = a.toString()
            val b = StringBuilder(t.length)
            i = 0
            while (i < t.length) {
                if (!CharClasses.isJsSpace(t[i])) {
                    b.append(t[i])
                    i++
                    continue
                }
                var e = i
                while (e < t.length && CharClasses.isJsSpace(t[e])) e++
                var q = -1
                if (e == t.length) {
                    q = e
                } else {
                    var k = e - 1
                    while (k > i) {
                        if (CharClasses.isDotLineEnd(t[k])) {
                            q = k
                            break
                        }
                        k--
                    }
                }
                if (q < 0) {
                    b.append(t[i])
                    i++
                } else {
                    i = q
                }
            }
            val c = collapse(b.toString())
            val d = StringBuilder(c.length)
            i = 0
            while (i < c.length) {
                val ch = c[i]
                if ((ch == '\n' || ch == '\r') && i + 1 < c.length && (c[i + 1] == '\n' || c[i + 1] == '\r')) {
                    while (i < c.length && (c[i] == '\n' || c[i] == '\r')) i++
                    d.append('\n')
                    continue
                }
                d.append(ch)
                i++
            }
            return d.toString()
        }
    }
}

/**
 * A matcher's answer at a position: where its terminal ends, or that it does not match there and why
 * ([LangiumTerminals.PLAIN], or a construct the end of the text leaves open: UNCLOSED_DOUBLE,
 * UNCLOSED_SINGLE or UNCLOSED_DESCRIPTION). One Int, an end or -1 minus the reason, so it costs no
 * allocation; `TerminalMatch(end)` with an end of -1 reads as a plain failure, the way the other
 * matchers answer.
 */
@JvmInline
internal value class TerminalMatch(private val raw: Int) {
    /** Whether the terminal matched. */
    val matched: Boolean get() = raw >= 0

    /** Where the terminal ends, when it [matched]. */
    val end: Int get() = raw

    /** Why it did not match: [LangiumTerminals.PLAIN] when it matched, or failed for no reason. */
    val failure: Int get() = if (raw >= 0) LangiumTerminals.PLAIN else -1 - raw

    companion object {
        /** No match, for no reason. */
        val NO_MATCH: TerminalMatch = TerminalMatch(-1)

        /** No match, because of [why]. */
        fun failed(why: Int): TerminalMatch = TerminalMatch(-1 - why)
    }
}
