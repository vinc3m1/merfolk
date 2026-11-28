package com.makeramen.merfolk.core

// Lexer rules and text clean-ups that Mermaid 12.2.0's grammars share (flow.jison,
// sequenceDiagram.jison, stateDiagram.jison, classDiagram.jison, erDiagram.jison) and its common
// database (diagrams/common/commonDb.ts): internal. For the family lexers; the flowchart lexer
// predates them and has its own copies. Port changes line by line to MermaidLexing.swift.
//
// Every function works on UTF-16 units of the cleaned text ([MermaidSource.text]) and returns an
// index (-1 for no match), so a lexer stays a plain loop over positions.

internal object MermaidLexing {
    /** The first index at or after [p] that is not JavaScript white space (`\s`, newlines included). */
    fun skipSpaces(text: CharSequence, p: Int): Int {
        var i = p
        while (i < text.length && CharClasses.isJsSpace(text[i])) i++
        return i
    }

    /** The first index at or after [p] that is not white space on the same line (`((?!\n)\s)+`). */
    fun skipLineSpaces(text: CharSequence, p: Int): Int {
        var i = p
        while (i < text.length && text[i] != '\n' && CharClasses.isJsSpace(text[i])) i++
        return i
    }

    /** The index of the next `\n` at or after [p], or the text's length: the end of `[^\n]*`. */
    fun lineEnd(text: CharSequence, p: Int): Int {
        var i = p
        while (i < text.length && text[i] != '\n') i++
        return i
    }

    /** The end of a run of word characters (`\w*`) from [p]. */
    fun wordEnd(text: CharSequence, p: Int): Int {
        var i = p
        while (i < text.length && CharClasses.isWord(text[i])) i++
        return i
    }

    /** [word] at [p]. */
    fun startsWith(text: CharSequence, word: String, p: Int): Boolean = MermaidSource.startsWith(text, word, p)

    /** [word] at [p], not followed by a word character (the keyword then `\b`). */
    fun keyword(text: CharSequence, word: String, p: Int): Boolean {
        if (!startsWith(text, word, p)) return false
        val e = p + word.length
        return e >= text.length || !CharClasses.isWord(text[e])
    }

    /**
     * `accTitle\s*":"\s*` at [p]: the index after it (where the value starts), or -1. The value is
     * `(?!\n|;|#)*[^\n]*`, which is [lineEnd] (the empty look-ahead group matches nothing); the
     * grammar trims it and commonDb's setAccTitle removes leading white space ([accTitle]).
     */
    fun accTitleStart(text: CharSequence, p: Int): Int = afterKeywordAnd(text, "accTitle", ':', p)

    /** `accDescr\s*":"\s*` at [p]: the index after it, or -1. The value runs to [lineEnd] as for [accTitleStart]. */
    fun accDescrStart(text: CharSequence, p: Int): Int = afterKeywordAnd(text, "accDescr", ':', p)

    /**
     * `accDescr\s*"{"\s*` at [p]: the index after it, or -1. The value is `[^\}]*` ([blockValueEnd])
     * and the block ends at the `}`; a block the input ends inside sets nothing in Mermaid.
     */
    fun accDescrBlockStart(text: CharSequence, p: Int): Int = afterKeywordAnd(text, "accDescr", '{', p)

    /** The end of `[^\}]*` from [p]: the next `}`, or the text's length when there is none. */
    fun blockValueEnd(text: CharSequence, p: Int): Int {
        var i = p
        while (i < text.length && text[i] != '}') i++
        return i
    }

    private fun afterKeywordAnd(text: CharSequence, word: String, punct: Char, p: Int): Int {
        if (!startsWith(text, word, p)) return -1
        val q = skipSpaces(text, p + word.length)
        if (q >= text.length || text[q] != punct) return -1
        return skipSpaces(text, q + 1)
    }

    /**
     * The `%%` comment rule most grammars have, `\%\%(?!\{)[^\n]*` (sequence and state; flow.jison's
     * is the same): at [p], the end of the comment (the next `\n`, not taken), or -1. Comment lines
     * are mostly gone before lexing ([MermaidSource]); this is for a `%%` after other text on a line.
     */
    fun commentEnd(text: CharSequence, p: Int): Int {
        if (!startsWith(text, "%%", p)) return -1
        if (p + 2 < text.length && text[p + 2] == '{') return -1
        return lineEnd(text, p + 2)
    }

    /** JavaScript's `String.prototype.trim`. */
    fun jsTrim(s: String): String {
        var start = 0
        var end = s.length
        while (start < end && CharClasses.isJsSpace(s[start])) start++
        while (end > start && CharClasses.isJsSpace(s[end - 1])) end--
        return s.substring(start, end)
    }

    /** commonDb's setAccTitle, after the grammar's trim: leading white space removed (DOMPurify is not ported). */
    fun accTitle(value: String): String {
        var i = 0
        while (i < value.length && CharClasses.isJsSpace(value[i])) i++
        return value.substring(i)
    }

    /** commonDb's setAccDescription, after the grammar's trim: the white space after each line break removed. */
    fun accDescription(value: String): String {
        val out = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            out.append(c)
            i++
            if (c == '\n') {
                while (i < value.length && CharClasses.isJsSpace(value[i])) i++
            }
        }
        return out.toString()
    }

    /**
     * Mermaid's cleanupText: in each `<tag …>` (`<(\w+)([^>]*)>`), `="…"` becomes `='…'`. The
     * length stays the same.
     */
    fun attributeQuotes(s: String): String {
        if (s.indexOf('<') < 0 || s.indexOf("=\"") < 0) return s
        val chars = s.toCharArray()
        var i = 0
        while (i + 1 < chars.size) {
            if (chars[i] != '<' || !CharClasses.isWord(chars[i + 1])) {
                i++
                continue
            }
            // The tag runs to the next `>` (a word character is never one); with none, no tag
            // starts here or later.
            val gt = s.indexOf('>', i + 2)
            if (gt < 0) break
            var k = i + 2
            while (k < gt) {
                if (chars[k] == '=' && chars[k + 1] == '"') {
                    // `="([^"]*)"`: with no closing quote before the `>`, no later `="` has one.
                    val close = s.indexOf('"', k + 2)
                    if (close < 0 || close >= gt) break
                    chars[k + 1] = '\''
                    chars[close] = '\''
                    k = close + 1
                    continue
                }
                k++
            }
            i = gt + 1
        }
        return String(chars)
    }

    /** Turns `<br>`, `<br/>` and `<br />` (any case) into `\n`, as the drawn labels of every family do. */
    fun breakLines(s: String): String {
        if (s.indexOf('<') < 0) return s
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '<' && i + 2 < s.length && (s[i + 1] == 'b' || s[i + 1] == 'B') && (s[i + 2] == 'r' || s[i + 2] == 'R')) {
                var j = i + 3
                while (j < s.length && CharClasses.isJsSpace(s[j])) j++
                if (j < s.length && s[j] == '/') j++
                if (j < s.length && s[j] == '>') {
                    out.append('\n')
                    i = j + 1
                    continue
                }
            }
            out.append(c)
            i++
        }
        return out.toString()
    }
}

/**
 * The `.*direction\s+(TB|BT|RL|LR)[^\n]*` rules of the state, class and ER grammars (flow.jison adds
 * `TD`), in linear time: one per value, tried in [values]' order, as the grammars list them. The
 * greedy `.*` means a rule matches at a position when the rest of its line segment (up to the next
 * line terminator JavaScript's `.` stops at) holds `direction`, white space (newlines too) and the
 * value anywhere; the token then runs from the last such `direction` to the end of the line the value
 * is on. The flowchart lexer's `directionEnd` is the same rule.
 */
internal class DirectionRules(private val text: CharSequence, private val values: Array<String> = STATE_VALUES) {
    private val hasWord = MermaidSource.indexOf(text, "direction", 0) >= 0
    private var segStart = -1
    private var segEnd = -1
    private val lastStart = IntArray(values.size)
    private val tokenEnd = IntArray(values.size)

    /** Which rule matched last: an index into the values. Read it right after [match]. */
    var rule: Int = -1
        private set

    /** The end of a direction token at [p], or -1 when no rule matches there. */
    fun match(p: Int): Int {
        if (!hasWord) return -1
        val n = text.length
        if (!(p >= segStart && p < segEnd)) {
            var e = p
            while (e < n && !CharClasses.isDotLineEnd(text[e])) e++
            segStart = p
            segEnd = e
            for (r in values.indices) {
                lastStart[r] = -1
                tokenEnd[r] = -1
            }
            var d = p
            while (d < e) {
                if (MermaidSource.startsWith(text, "direction", d)) {
                    val w = d + 9
                    val v = MermaidLexing.skipSpaces(text, w)
                    if (v > w) {
                        for (r in values.indices) {
                            if (MermaidSource.startsWith(text, values[r], v)) {
                                lastStart[r] = d
                                tokenEnd[r] = MermaidLexing.lineEnd(text, v + values[r].length)
                            }
                        }
                    }
                }
                d++
            }
        }
        for (r in values.indices) {
            if (lastStart[r] >= p) {
                rule = r
                return tokenEnd[r]
            }
        }
        return -1
    }

    companion object {
        /** The state, class and ER grammars' values, in their rule order. */
        val STATE_VALUES: Array<String> = arrayOf("TB", "BT", "RL", "LR")

        /** The direction a value means. */
        fun direction(value: String): FlowDirection = when (value) {
            "BT" -> FlowDirection.BT
            "RL" -> FlowDirection.RL
            "LR" -> FlowDirection.LR
            else -> FlowDirection.TB
        }
    }
}
