package com.makeramen.merfolk.core

// The quadrant chart lexer: internal. Port changes line by line to QuadrantLexer.swift.
//
// After Mermaid 12.2.0's quadrant.jison (diagrams/quadrant-chart/parser/, MIT, Copyright (c) 2014 -
// 2022 Knut Sveidqvist) as its compiled lexer has the rules (first match wins, case-insensitive, with
// its states for titles, accessibility values, strings, classes and points), ported from
// obsidianmd/pele@3a2f075's hand-written lexer (src/diagrams/quadrant/lexer.ts, MIT, Copyright (c)
// 2026 kepano). See THIRD_PARTY_NOTICES.md. merfolk's changes: the `[^\}]%%[^\n]*` comment rule, which
// Pele leaves out, and token ends for ranges.
//
// It reads the entity-encoded text (Mermaid's encodeEntities: `#amp;` is `ﬂ°amp¶ß`, so it is text,
// not `#`, a word and `;`).

internal object QuadrantTok {
    const val END = 0 // Jison's $end
    const val ERROR = 1 // no rule matches: Mermaid's lexical error
    const val NEWLINE = 2
    const val TITLE = 3
    const val TITLE_VALUE = 4
    const val ACC_TITLE = 5
    const val ACC_TITLE_VALUE = 6
    const val ACC_DESCR = 7
    const val ACC_DESCR_VALUE = 8
    const val ACC_DESCR_MULTILINE_VALUE = 9
    const val X_AXIS = 10
    const val Y_AXIS = 11
    const val DELIMITER = 12
    const val QUADRANT_1 = 13
    const val QUADRANT_2 = 14
    const val QUADRANT_3 = 15
    const val QUADRANT_4 = 16
    const val CLASSDEF = 17
    const val MD_STR = 18
    const val STR = 19
    const val CLASS_NAME = 20
    const val POINT_START = 21
    const val POINT_X = 22
    const val POINT_Y = 23
    const val QUADRANT = 24
    const val ALPHA = 25
    const val UNICODE_TEXT = 26
    const val COLON = 27
    const val PLUS = 28
    const val COMMA = 29
    const val EQUALS = 30
    const val MULT = 31
    const val BRKT = 32
    const val UNDERSCORE = 33
    const val DOT = 34
    const val AMP = 35
    const val MINUS = 36
    const val NUM = 37
    const val SPACE = 38
    const val SEMI = 39
    const val PUNCTUATION = 40
    const val EOF = 41

    /** quadrant.jison's `alphaNumToken`: what may start a text. */
    fun isWord(t: Int): Boolean =
        t == PUNCTUATION || t == AMP || t == NUM || t == ALPHA || t == COMMA || t == PLUS || t == EQUALS || t == MULT ||
            t == DOT || t == BRKT || t == UNDERSCORE || t == UNICODE_TEXT

    /** `idStringToken`, what a class name is made of. */
    fun isId(t: Int): Boolean =
        t == ALPHA || t == NUM || t == MINUS || t == COMMA || t == COLON || t == AMP || t == BRKT || t == MULT || t == UNICODE_TEXT

    /** `styleComponent`. */
    fun isStyle(t: Int): Boolean = t == ALPHA || t == NUM || t == COLON || t == SPACE || t == BRKT || t == MINUS

    /** `eol`. */
    fun isEol(t: Int): Boolean = t == NEWLINE || t == SEMI || t == EOF
}

/**
 * The tokens of one source. [endState] is the lexer's state when it stopped: at the end of the input
 * ([QuadrantLexer.INITIAL] unless the input ended inside a string, a Markdown string, a description or
 * the like, whose last value then runs to the end), or at a lexical error.
 */
internal class QuadrantTokens(val types: IntArray, val starts: IntArray, val ends: IntArray, val size: Int, val endState: Int)

internal class QuadrantLexer(private val t: String) {
    private val n = t.length
    private var types = IntArray(64)
    private var starts = IntArray(64)
    private var ends = IntArray(64)
    private var size = 0
    private var stack = IntArray(8)
    private var depth = 0
    private var state = INITIAL
    private var p = 0

    // The last run scanned of each kind, so that a long run is not scanned again from each of its characters.
    private var spaceFrom = 0
    private var spaceTo = 0
    private var dashFrom = 0
    private var dashTo = 0
    private var wsFrom = 0
    private var wsTo = 0
    private var gapFrom = 0
    private var gapTo = 0

    private fun emit(type: Int, s: Int, e: Int) {
        if (size == types.size) {
            types = types.copyOf(size * 2)
            starts = starts.copyOf(size * 2)
            ends = ends.copyOf(size * 2)
        }
        types[size] = type
        starts[size] = s
        ends[size] = e
        size++
        p = e
    }

    private fun push(s: Int) {
        if (depth == stack.size) stack = stack.copyOf(depth * 2)
        stack[depth++] = state
        state = s
    }

    private fun pop() {
        if (depth > 0) state = stack[--depth]
    }

    private fun at(q: Int): Char = if (q < n) t[q] else '\u0000'

    private fun lineEnd(q: Int): Int {
        var e = q
        while (e < n && t[e] != '\n') e++
        return e
    }

    private fun spaces(q: Int): Int {
        var e = q
        while (e < n && t[e] == ' ') e++
        return e
    }

    private fun run(q: Int): Int {
        var e = q
        while (e < n && CharClasses.isJsSpace(t[e])) e++
        return e
    }

    /** [word] (lower-case ASCII) at [q], any case. */
    private fun word(q: Int, word: String): Boolean {
        if (q + word.length > n) return false
        for (k in word.indices) {
            val c = t[q + k]
            if (c != word[k] && !(c in 'A'..'Z' && c + 32 == word[k])) return false
        }
        return true
    }

    private fun isLetter(c: Char): Boolean = (c in 'a'..'z') || (c in 'A'..'Z')

    /** Mermaid's `(1)|(0(.\d+)?)`, where the dot is any character within a line: the end, or -1. */
    private fun coordinate(q: Int): Int {
        if (q >= n) return -1
        val c = t[q]
        if (c == '1') return q + 1
        if (c != '0') return -1
        var e = q + 1
        if (e + 1 < n && !CharClasses.isDotLineEnd(t[e]) && CharClasses.isDigit(t[e + 1])) {
            e += 2
            while (e < n && CharClasses.isDigit(t[e])) e++
        }
        return e
    }

    fun tokenize(): QuadrantTokens {
        lexing@ while (p < n) {
            val c = t[p]
            val next = at(p + 1)
            when (state) {
                TITLE, ACC_TITLE, ACC_DESCR -> {
                    emit(AT_END[state], p, lineEnd(p))
                    pop()
                    continue@lexing
                }
                ACC_DESCR_MULTILINE -> {
                    if (c == '}') {
                        p++
                        pop()
                    } else {
                        var e = p
                        while (e < n && t[e] != '}') e++
                        emit(QuadrantTok.ACC_DESCR_MULTILINE_VALUE, p, e)
                    }
                    continue@lexing
                }
                STRING -> {
                    if (c == '"') {
                        p++
                        pop()
                    } else {
                        var e = p
                        while (e < n && t[e] != '"') e++
                        emit(QuadrantTok.STR, p, e)
                    }
                    continue@lexing
                }
                MD_STRING -> {
                    if (c == '`' && next == '"') {
                        p += 2
                        pop()
                        continue@lexing
                    }
                    if (c != '`' && c != '"') {
                        var e = p + 1
                        while (e < n && t[e] != '`' && t[e] != '"') e++
                        emit(QuadrantTok.MD_STR, p, e)
                        continue@lexing
                    }
                    break@lexing
                }
                CLASS_NAME -> {
                    if (CharClasses.isWord(c)) {
                        var e = p + 1
                        while (e < n && CharClasses.isWord(t[e])) e++
                        emit(QuadrantTok.CLASS_NAME, p, e)
                        pop()
                        continue@lexing
                    }
                    break@lexing
                }
                POINT_START -> {
                    val e = coordinate(p)
                    if (e != -1) {
                        emit(QuadrantTok.POINT_X, p, e)
                        push(POINT_X)
                        continue@lexing
                    }
                    val k = run(p)
                    if (at(k) == ']') {
                        p = spaces(k + 1)
                        pop()
                        continue@lexing
                    }
                    break@lexing
                }
                POINT_X -> {
                    val k = run(p)
                    if (at(k) == ',') {
                        p = run(k + 1)
                        state = POINT_Y
                        continue@lexing
                    }
                    break@lexing
                }
                POINT_Y -> {
                    val e = coordinate(p)
                    if (e != -1) {
                        emit(QuadrantTok.POINT_Y, p, e)
                        pop()
                        continue@lexing
                    }
                    break@lexing
                }
            }

            // INITIAL. `%%(?!\{)[^\n]*` and `%%[^\n]*`, then `[^\}]%%[^\n]*`.
            if (c == '%' && next == '%') {
                p = lineEnd(p + 2)
                continue
            }
            if (c != '}' && next == '%' && at(p + 2) == '%') {
                p = lineEnd(p + 3)
                continue
            }
            if (c == '\n' || c == '\r') {
                var e = p + 1
                while (e < n && (t[e] == '\n' || t[e] == '\r')) e++
                emit(QuadrantTok.NEWLINE, p, e)
                continue
            }
            if (word(p, "title") && !CharClasses.isWord(at(p + 5))) {
                emit(QuadrantTok.TITLE, p, p + 5)
                push(TITLE)
                continue
            }
            if (word(p, "acc")) {
                val descr = word(p + 3, "descr")
                if (descr || word(p + 3, "title")) {
                    val k = run(p + 8)
                    val d = at(k)
                    if (d == ':') {
                        emit(if (descr) QuadrantTok.ACC_DESCR else QuadrantTok.ACC_TITLE, p, run(k + 1))
                        push(if (descr) ACC_DESCR else ACC_TITLE)
                        continue
                    }
                    if (d == '{' && descr) {
                        p = run(k + 1)
                        push(ACC_DESCR_MULTILINE)
                        continue
                    }
                }
            }

            // Axis, quadrant and chart keywords and the axis arrow take the spaces around them.
            var j = p
            if (c == ' ') {
                if (p < spaceFrom || p >= spaceTo) {
                    spaceFrom = p
                    spaceTo = spaces(p)
                }
                j = spaceTo
            }
            val d = at(j)
            var type = 0
            var end = 0
            if (word(j, "x-axis")) {
                type = QuadrantTok.X_AXIS
                end = j + 6
            } else if (word(j, "y-axis")) {
                type = QuadrantTok.Y_AXIS
                end = j + 6
            } else if (d == '-') {
                if (j < dashFrom || j >= dashTo) {
                    dashFrom = j
                    dashTo = j
                    while (dashTo < n && t[dashTo] == '-') dashTo++
                }
                if (dashTo - j >= 2 && at(dashTo) == '>') {
                    type = QuadrantTok.DELIMITER
                    end = dashTo + 1
                }
            } else if (word(j, "quadrant")) {
                val q = at(j + 9)
                if (at(j + 8) == '-' && q >= '1' && q <= '4') {
                    type = QuadrantTok.QUADRANT_1 + (q - '1')
                    end = j + 10
                } else if (word(j + 8, "chart")) {
                    type = QuadrantTok.QUADRANT
                    end = j + 13
                }
            }
            if (type != 0) {
                emit(type, p, spaces(end))
                continue
            }

            if (word(p, "classdef") && !CharClasses.isWord(at(p + 8))) {
                emit(QuadrantTok.CLASSDEF, p, p + 8)
                continue
            }
            if (c == '"') {
                if (next == '`') {
                    p += 2
                    push(MD_STRING)
                } else {
                    p++
                    push(STRING)
                }
                continue
            }
            if (c == ':' && next == ':' && at(p + 2) == ':') {
                p += 3
                push(CLASS_NAME)
                continue
            }
            // A point's `: [`, with any white space before, between and after, line breaks included.
            if (c == ':' || CharClasses.isJsSpace(c)) {
                var k = p
                if (c != ':') {
                    if (p < wsFrom || p >= wsTo) {
                        wsFrom = p
                        wsTo = run(p)
                    }
                    k = wsTo
                }
                if (at(k) == ':') {
                    if (k + 1 < gapFrom || k + 1 >= gapTo) {
                        gapFrom = k + 1
                        gapTo = run(k + 1)
                    }
                    if (at(gapTo) == '[') {
                        emit(QuadrantTok.POINT_START, p, run(gapTo + 1))
                        push(POINT_START)
                        continue
                    }
                }
            }

            if (isLetter(c)) {
                var e = p + 1
                while (e < n && isLetter(t[e])) e++
                emit(QuadrantTok.ALPHA, p, e)
                continue
            }
            if (c.code >= 128) {
                var e = p + 1
                while (e < n && t[e].code >= 128) e++
                emit(QuadrantTok.UNICODE_TEXT, p, e)
                continue
            }
            if (CharClasses.isDigit(c)) {
                var e = p + 1
                while (e < n && CharClasses.isDigit(t[e])) e++
                emit(QuadrantTok.NUM, p, e)
                continue
            }
            val single = single(c)
            if (single != 0) {
                emit(single, p, p + 1)
                continue
            }
            break
        }

        if (p < n) {
            emit(QuadrantTok.ERROR, p, p)
            return QuadrantTokens(types, starts, ends, size, state)
        }
        // Jison tries the rules of the current state once more against the empty rest of the input.
        if (state < AT_END.size) {
            emit(AT_END[state], n, n)
        }
        emit(QuadrantTok.END, n, n)
        return QuadrantTokens(types, starts, ends, size, state)
    }

    private fun single(c: Char): Int = when (c) {
        ':' -> QuadrantTok.COLON
        '+' -> QuadrantTok.PLUS
        ',' -> QuadrantTok.COMMA
        '=' -> QuadrantTok.EQUALS
        '*' -> QuadrantTok.MULT
        '#' -> QuadrantTok.BRKT
        '_' -> QuadrantTok.UNDERSCORE
        '.' -> QuadrantTok.DOT
        '&' -> QuadrantTok.AMP
        '-' -> QuadrantTok.MINUS
        ' ', '\t', '\u000B', '\u000C' -> QuadrantTok.SPACE
        ';' -> QuadrantTok.SEMI
        '!', '$', '%', '\'', '`', '?', '\\', '/' -> QuadrantTok.PUNCTUATION
        else -> 0
    }

    companion object {
        const val INITIAL = 0
        const val TITLE = 1
        const val ACC_TITLE = 2
        const val ACC_DESCR = 3
        const val ACC_DESCR_MULTILINE = 4
        const val STRING = 5
        const val MD_STRING = 6
        const val CLASS_NAME = 7
        const val POINT_START = 8
        const val POINT_X = 9
        const val POINT_Y = 10

        /** The token each state gives for the empty rest of the input, where it gives one. */
        private val AT_END = intArrayOf(
            QuadrantTok.EOF, QuadrantTok.TITLE_VALUE, QuadrantTok.ACC_TITLE_VALUE, QuadrantTok.ACC_DESCR_VALUE,
            QuadrantTok.ACC_DESCR_MULTILINE_VALUE, QuadrantTok.STR,
        )
    }
}
