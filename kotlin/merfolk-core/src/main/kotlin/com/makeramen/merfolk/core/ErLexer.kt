package com.makeramen.merfolk.core

// The entity relationship diagram lexer: internal. Port changes line by line to ErLexer.swift.
//
// Ported from obsidianmd/pele@3a2f075 (1.13.0), src/diagrams/er/lexer.ts and tokens.ts, which
// reproduce Mermaid 12.2.0's erDiagram.jison lexer (its rules in order, first match wins, the whole
// grammar case-insensitive, Jison's `\b` after keyword literals) in linear time. Copyright (c) 2026
// kepano. MIT License; the full notice is in THIRD_PARTY_NOTICES.md. merfolk's changes: the lexer
// reads Mermaid's entity-encoded text (below), keeps going after a character the `style` state has no
// rule for (so lenient mode can skip the statement), and gives every token its offsets in the cleaned
// text as well as its text.
//
// Mermaid's encodeEntities turns `#name;` into `ﬂ°name¶ß` (`ﬂ°°` for a number) before lexing, so an
// entity code is name text (non-ASCII), not a `#` and a `;`. The lexer runs on that encoded text and
// maps every token back to the cleaned text, whose `#name;` the token's text then holds (as the
// oracle's database does after it turns the placeholders back).

/** Token types: erDiagram.jison's token names. */
internal object ErTok {
    const val END = 0 // after the last token ($end)
    const val ERROR = 1 // a character the style state has no rule for: Jison's lexical error
    const val ER_DIAGRAM = 2
    const val EOF = 3 // the INITIAL state's `<<EOF>>` token
    const val NEWLINE = 4
    const val COLON = 5
    const val STYLE_SEPARATOR = 6
    const val BLOCK_START = 7
    const val BLOCK_STOP = 8
    const val SQS = 9
    const val SQE = 10
    const val ACC_TITLE = 11
    const val ACC_TITLE_VALUE = 12
    const val ACC_DESCR = 13
    const val ACC_DESCR_VALUE = 14
    const val ACC_DESCR_MULTILINE_VALUE = 15
    const val END_KW = 16
    const val SUBGRAPH = 17
    const val DIRECTION_TB = 18
    const val DIRECTION_BT = 19
    const val DIRECTION_RL = 20
    const val DIRECTION_LR = 21
    const val CLASSDEF = 22
    const val UNICODE_TEXT = 23
    const val STYLE_TEXT = 24
    const val COMMA = 25
    const val CLASS = 26
    const val STYLE = 27
    const val SEMI = 28
    const val NUM = 29
    const val BRKT = 30
    const val ENTITY_NAME = 31
    const val DECIMAL_NUM = 32
    const val ENTITY_ONE = 33
    const val ATTRIBUTE_WORD = 34
    const val ATTRIBUTE_KEY = 35
    const val COMMENT = 36
    const val ZERO_OR_ONE = 37
    const val ZERO_OR_MORE = 38
    const val ONE_OR_MORE = 39
    const val ONLY_ONE = 40
    const val MD_PARENT = 41
    const val NON_IDENTIFYING = 42
    const val IDENTIFYING = 43
    const val WORD = 44

    /** A character no rule names: the grammar reads it only as `?` and `,` inside a block. */
    const val CHAR = 45

    /** An entity name token: ENTITY_NAME, UNICODE_TEXT, NUM, DECIMAL_NUM, ENTITY_ONE. */
    fun isName(t: Int): Boolean = t == UNICODE_TEXT || t == ENTITY_NAME || t == NUM || t == DECIMAL_NUM || t == ENTITY_ONE

    /** A cardinality token. */
    fun isCardinality(t: Int): Boolean = t == ZERO_OR_ONE || t == ZERO_OR_MORE || t == ONE_OR_MORE || t == ONLY_ONE || t == MD_PARENT
}

/**
 * The tokens of one source: [types], and for each its [starts] and [ends] in the cleaned text
 * (`ParseContext.text`), whose `[start, end)` is the token's text. The last token is [ErTok.END].
 */
internal class ErTokens(val types: IntArray, val starts: IntArray, val ends: IntArray, val size: Int)

internal class ErLexer(private val text: String) {
    // The encoded text, the same in ASCII lower case (for the keywords, which ignore case), and for
    // each of its units the cleaned text's index of the unit it came from.
    private val enc: String
    private val low: String
    private val origin: IntArray

    private var types = IntArray(64)
    private var starts = IntArray(64)
    private var ends = IntArray(64)
    private var count = 0

    private var state = INITIAL
    private var p = 0

    // Caches that keep the generic type rule linear (Pele's).
    private var tildeNext = -2
    private var tildeLine = -1
    private var tildeLast = -1
    private var wsNext = -1

    init {
        val b = StringBuilder(text.length + 16)
        val o = IntArray(text.length * 2 + 2)
        var i = 0
        while (i < text.length) {
            val e = entityEnd(i)
            if (e > 0) {
                // `#\w+;` becomes `ﬂ°` (or `ﬂ°°` for digits only), the name, and `¶ß`.
                var digits = true
                for (k in i + 1 until e - 1) {
                    if (!CharClasses.isDigit(text[k])) digits = false
                }
                val head = if (digits) "ﬂ°°" else "ﬂ°"
                for (h in head) {
                    o[b.length] = i
                    b.append(h)
                }
                for (k in i + 1 until e - 1) {
                    o[b.length] = k
                    b.append(text[k])
                }
                o[b.length] = e - 1
                b.append('¶')
                o[b.length] = e - 1
                b.append('ß')
                i = e
                continue
            }
            o[b.length] = i
            b.append(text[i])
            i++
        }
        enc = b.toString()
        origin = o
        val l = StringBuilder(enc.length)
        for (c in enc) l.append(asciiLower(c))
        low = l.toString()
    }

    private val directions = DirectionRules(low, LOWER_DIRECTIONS)

    /** `#\w+;` at [i] in the cleaned text: its end, or -1. */
    private fun entityEnd(i: Int): Int {
        if (text[i] != '#') return -1
        var k = i + 1
        while (k < text.length && CharClasses.isWord(text[k])) k++
        if (k == i + 1 || k >= text.length || text[k] != ';') return -1
        return k + 1
    }

    /** The tokens. */
    fun tokenize(): ErTokens {
        val n = enc.length
        while (p < n) {
            val c = enc[p]
            when (state) {
                INITIAL -> initial(c)
                BLOCK -> block(c)
                BLOCK_BQ -> {
                    if (c == '`') {
                        state = BLOCK
                        p++
                    } else {
                        var e = p
                        while (e < n && enc[e] != '`') e++
                        emit(ErTok.ATTRIBUTE_WORD, p, e)
                    }
                }
                ACC_TITLE, ACC_DESCR -> {
                    var e = p
                    while (e < n && enc[e] != '\n') e++
                    emit(if (state == ACC_TITLE) ErTok.ACC_TITLE_VALUE else ErTok.ACC_DESCR_VALUE, p, e)
                    state = INITIAL
                }
                ACC_DESCR_MULTILINE -> {
                    if (c == '}') {
                        state = INITIAL
                        p++
                    } else {
                        var e = p
                        while (e < n && enc[e] != '}') e++
                        emit(ErTok.ACC_DESCR_MULTILINE_VALUE, p, e)
                    }
                }
                else -> style(c)
            }
        }
        // At the end of the input Jison's INITIAL state yields EOF, the title and description states
        // an empty value, and the block and style states nothing.
        val last = when (state) {
            INITIAL -> ErTok.EOF
            ACC_TITLE -> ErTok.ACC_TITLE_VALUE
            ACC_DESCR -> ErTok.ACC_DESCR_VALUE
            ACC_DESCR_MULTILINE -> ErTok.ACC_DESCR_MULTILINE_VALUE
            else -> -1
        }
        if (last >= 0) emit(last, n, n)
        emit(ErTok.END, n, n)
        return ErTokens(types, starts, ends, count)
    }

    private fun emit(type: Int, s: Int, e: Int) {
        if (count == types.size) {
            types = types.copyOf(count * 2)
            starts = starts.copyOf(count * 2)
            ends = ends.copyOf(count * 2)
        }
        types[count] = type
        // Back to the cleaned text: a unit's own index at the start, one past the last unit's at the end.
        starts[count] = if (s >= enc.length) text.length else origin[s]
        ends[count] = if (e <= s) starts[count] else origin[e - 1] + 1
        count++
        p = e
    }

    private fun at(q: Int): Char = if (q >= 0 && q < enc.length) enc[q] else '\u0000'

    private fun isSpaceAt(q: Int): Boolean = q < enc.length && CharClasses.isJsSpace(enc[q])

    private fun isWordAt(q: Int): Boolean = q < enc.length && CharClasses.isWord(enc[q])

    /** A lower-case keyword at [p], ignoring case. */
    private fun kw(word: String): Boolean = low.startsWith(word, p)

    /** [kw], then `\b`. */
    private fun kwb(word: String): Boolean = kw(word) && !isWordAt(p + word.length)

    /** `<word>\s*<punct>\s*` at [p] (the accessibility rules): the index after it, or -1. */
    private fun keywordAnd(word: String, punct: Char): Int {
        if (!kw(word)) return -1
        var q = p + word.length
        while (isSpaceAt(q)) q++
        if (at(q) != punct) return -1
        q++
        while (isSpaceAt(q)) q++
        return q
    }

    private fun initial(c: Char) {
        if (c == 'a' || c == 'A') {
            var e = keywordAnd("acctitle", ':')
            if (e >= 0) {
                emit(ErTok.ACC_TITLE, p, e)
                state = ACC_TITLE
                return
            }
            e = keywordAnd("accdescr", ':')
            if (e >= 0) {
                emit(ErTok.ACC_DESCR, p, e)
                state = ACC_DESCR
                return
            }
            e = keywordAnd("accdescr", '{')
            if (e >= 0) {
                state = ACC_DESCR_MULTILINE
                p = e
                return
            }
        }
        // `.*direction\s+(TB|BT|RL|LR)[^\n]*`, tried before everything else in this state.
        val d = directions.match(p)
        if (d >= 0) {
            emit(ErTok.DIRECTION_TB + directions.rule, p, d)
            return
        }
        when (c) {
            ' ', '\t', '\r' -> {
                var e = p + 1
                while (e < enc.length && (enc[e] == ' ' || enc[e] == '\t' || enc[e] == '\r')) e++
                p = e
                return
            }
            '\n' -> {
                var e = p + 1
                while (e < enc.length && enc[e] == '\n') e++
                emit(ErTok.NEWLINE, p, e)
                return
            }
            '"' -> {
                quoted()
                return
            }
            '{' -> {
                state = BLOCK
                emit(ErTok.BLOCK_START, p, p + 1)
                return
            }
            '#' -> {
                emit(ErTok.BRKT, p, p + 1)
                return
            }
            ',' -> {
                emit(ErTok.COMMA, p, p + 1)
                return
            }
            ':' -> {
                if (at(p + 1) == ':' && at(p + 2) == ':') emit(ErTok.STYLE_SEPARATOR, p, p + 3) else emit(ErTok.COLON, p, p + 1)
                return
            }
            '[' -> {
                emit(ErTok.SQS, p, p + 1)
                return
            }
            ']' -> {
                emit(ErTok.SQE, p, p + 1)
                return
            }
        }
        if (CharClasses.isDigit(c)) {
            number(c)
            return
        }
        if (keyword(asciiLower(c))) return
        if (isText(c)) {
            var e = p + 1
            while (e < enc.length && isText(enc[e])) e++
            emit(ErTok.UNICODE_TEXT, p, e)
            return
        }
        emit(ErTok.CHAR, p, p + 1)
    }

    /** `\"[^"%\r\n\v\b\\]+\"` is an entity name; else `\"[^"]*\"` a word; else the quote alone. */
    private fun quoted() {
        var e = p + 1
        while (e < enc.length && enc[e] != '"') e++
        if (e >= enc.length) {
            emit(ErTok.CHAR, p, p + 1)
            return
        }
        var name = e > p + 1
        var q = p + 1
        while (name && q < e) {
            val c = enc[q]
            if (c == '%' || c == '\\' || c == '\r' || c == '\n' || c == '\u000b' || c == '\u0008') name = false
            q++
        }
        emit(if (name) ErTok.ENTITY_NAME else ErTok.WORD, p, e + 1)
    }

    private fun digitsEnd(from: Int): Int {
        var q = from
        while (q < enc.length && CharClasses.isDigit(enc[q])) q++
        return q
    }

    private fun number(c: Char) {
        val d = at(p + 1)
        if (d == '+' && (c == '1' || c == '0')) {
            emit(if (c == '1') ErTok.ONE_OR_MORE else ErTok.ZERO_OR_MORE, p, p + 2)
            return
        }
        val q = digitsEnd(p + 1)
        if (at(q) == '.' && CharClasses.isDigit(at(q + 1))) {
            emit(ErTok.DECIMAL_NUM, p, digitsEnd(q + 2))
            return
        }
        if (c == '1') {
            if (isSpaceAt(p + 1)) {
                var r = p + 2
                while (isSpaceAt(r)) r++
                val f = at(r)
                if (isWordAt(r) || f == '"' || f == '\'') {
                    emit(ErTok.ONLY_ONE, p, p + 1)
                    return
                }
            } else if (d == '-' || d == '.') {
                val f = at(p + 2)
                if (f == '-' || f == '.') {
                    emit(ErTok.ONLY_ONE, p, p + 1)
                    return
                }
            }
            if (!isWordAt(p + 1)) {
                emit(ErTok.ENTITY_ONE, p, p + 1)
                return
            }
        }
        emit(ErTok.NUM, p, q)
    }

    /** The keyword and symbol rules that start with [lc] (lower case); false when none matches. */
    private fun keyword(lc: Char): Boolean {
        val d = at(p + 1)
        when (lc) {
            'e' -> {
                if (kwb("erdiagram")) {
                    emit(ErTok.ER_DIAGRAM, p, p + 9)
                } else if (kwb("end")) {
                    var e = p + 3
                    while (isSpaceAt(e)) e++
                    emit(ErTok.END_KW, p, e)
                } else {
                    return false
                }
                return true
            }
            's' -> {
                if (kwb("style")) {
                    emit(ErTok.STYLE, p, p + 5)
                    state = STYLE
                } else if (kwb("subgraph")) {
                    emit(ErTok.SUBGRAPH, p, p + 8)
                } else {
                    return false
                }
                return true
            }
            'c' -> {
                if (kwb("classdef")) {
                    emit(ErTok.CLASSDEF, p, p + 8)
                    state = STYLE
                } else if (kwb("class")) {
                    emit(ErTok.CLASS, p, p + 5)
                } else {
                    return false
                }
                return true
            }
            'o' -> {
                if (kwb("one or zero")) {
                    emit(ErTok.ZERO_OR_ONE, p, p + 11)
                } else if (kwb("one or more") || kwb("one or many")) {
                    emit(ErTok.ONE_OR_MORE, p, p + 11)
                } else if (kwb("one")) {
                    emit(ErTok.ONLY_ONE, p, p + 3)
                } else if (kwb("only one")) {
                    emit(ErTok.ONLY_ONE, p, p + 8)
                } else if (d == '|') {
                    emit(ErTok.ZERO_OR_ONE, p, p + 2)
                } else if (d == '{') {
                    emit(ErTok.ZERO_OR_MORE, p, p + 2)
                } else if (kwb("optionally to")) {
                    emit(ErTok.NON_IDENTIFYING, p, p + 13)
                } else {
                    return false
                }
                return true
            }
            'z' -> {
                if (kwb("zero or one")) {
                    emit(ErTok.ZERO_OR_ONE, p, p + 11)
                } else if (kwb("zero or more") || kwb("zero or many")) {
                    emit(ErTok.ZERO_OR_MORE, p, p + 12)
                } else {
                    return false
                }
                return true
            }
            'm' -> {
                if (kw("many(0)")) {
                    emit(ErTok.ZERO_OR_MORE, p, p + 7)
                } else if (kw("many(1)")) {
                    emit(ErTok.ONE_OR_MORE, p, p + 7)
                } else if (kwb("many")) {
                    emit(ErTok.ZERO_OR_MORE, p, p + 4)
                } else {
                    return false
                }
                return true
            }
            't' -> {
                if (!kwb("to")) return false
                emit(ErTok.IDENTIFYING, p, p + 2)
                return true
            }
            'u' -> {
                if (d != '.' && d != '-' && d != '|') return false
                emit(ErTok.MD_PARENT, p, p + 1)
                return true
            }
            '|' -> {
                if (asciiLower(d) == 'o' && !isWordAt(p + 2)) {
                    emit(ErTok.ZERO_OR_ONE, p, p + 2)
                } else if (d == '|') {
                    emit(ErTok.ONLY_ONE, p, p + 2)
                } else if (d == '{') {
                    emit(ErTok.ONE_OR_MORE, p, p + 2)
                } else {
                    return false
                }
                return true
            }
            '}' -> {
                if (asciiLower(d) == 'o' && !isWordAt(p + 2)) {
                    emit(ErTok.ZERO_OR_MORE, p, p + 2)
                } else if (d == '|') {
                    emit(ErTok.ONE_OR_MORE, p, p + 2)
                } else {
                    return false
                }
                return true
            }
            '.' -> {
                if (d != '.' && d != '-') return false
                emit(ErTok.NON_IDENTIFYING, p, p + 2)
                return true
            }
            '-' -> {
                if (d == '-') {
                    emit(ErTok.IDENTIFYING, p, p + 2)
                } else if (d == '.') {
                    emit(ErTok.NON_IDENTIFYING, p, p + 2)
                } else {
                    return false
                }
                return true
            }
        }
        return false
    }

    private fun block(c: Char) {
        if (CharClasses.isJsSpace(c)) {
            p++
            while (isSpaceAt(p)) p++
            return
        }
        val lc = asciiLower(c)
        if ((lc == 'p' || lc == 'f' || lc == 'u') && asciiLower(at(p + 1)) == 'k' && !isWordAt(p + 2)) {
            emit(ErTok.ATTRIBUTE_KEY, p, p + 2)
            return
        }
        if (generic()) return
        if (isAttribute(c, true)) {
            var e = p + 1
            while (e < enc.length && isAttribute(enc[e], false)) e++
            emit(ErTok.ATTRIBUTE_WORD, p, e)
            return
        }
        if (c == '`') {
            state = BLOCK_BQ
            p++
            return
        }
        if (c == '"') {
            var e = p + 1
            while (e < enc.length && enc[e] != '"') e++
            if (e < enc.length) {
                emit(ErTok.COMMENT, p, e + 1)
                return
            }
        } else if (c == '}') {
            state = INITIAL
            emit(ErTok.BLOCK_STOP, p, p + 1)
            return
        }
        emit(ErTok.CHAR, p, p + 1)
    }

    /**
     * Mermaid's generic type rule, `([^\s]*)[~].*[~]([^\s]*)`: a run of non-space characters holding a
     * `~`, through the last `~` on the line and the non-space characters after it.
     */
    private fun generic(): Boolean {
        val n = enc.length
        if (tildeNext == -1) return false
        if (tildeNext < p) {
            tildeNext = enc.indexOf('~', p)
            if (tildeNext == -1) return false
        }
        if (wsNext < p) {
            var q = p
            while (q < n && !CharClasses.isJsSpace(enc[q])) q++
            wsNext = q
        }
        if (tildeNext >= wsNext) return false
        if (tildeLine < p) {
            var q = p
            while (q < n && !CharClasses.isDotLineEnd(enc[q])) q++
            tildeLine = q
            // The first `~` is on this line (it is in the run of non-space characters at p).
            var last = -1
            var k = tildeLine - 1
            while (k > tildeNext) {
                if (enc[k] == '~') {
                    last = k
                    break
                }
                k--
            }
            tildeLast = last
        }
        if (tildeLast <= tildeNext) return false
        var e = tildeLast + 1
        while (e < n && !CharClasses.isJsSpace(enc[e])) e++
        emit(ErTok.ATTRIBUTE_WORD, p, e)
        return true
    }

    private fun style(c: Char) {
        when {
            c == '\n' -> {
                var e = p + 1
                while (e < enc.length && enc[e] == '\n') e++
                state = INITIAL
                emit(ErTok.NEWLINE, p, e)
            }
            // `\s+` comes after `[\n]+`: white space before a line break takes the break with it.
            CharClasses.isJsSpace(c) -> {
                p++
                while (isSpaceAt(p)) p++
            }
            c == ':' -> emit(ErTok.COLON, p, p + 1)
            c == ',' -> emit(ErTok.COMMA, p, p + 1)
            c == '#' -> emit(ErTok.BRKT, p, p + 1)
            c == ';' -> emit(ErTok.SEMI, p, p + 1)
            isStyleText(c) -> {
                var e = p + 1
                while (e < enc.length && isStyleText(enc[e])) e++
                emit(ErTok.STYLE_TEXT, p, e)
            }
            // No rule matches: Jison throws. merfolk goes on, for lenient mode.
            else -> emit(ErTok.ERROR, p, p + 1)
        }
    }

    internal companion object {
        private const val INITIAL = 0
        private const val BLOCK = 1
        private const val BLOCK_BQ = 2
        private const val ACC_TITLE = 3
        private const val ACC_DESCR = 4
        private const val ACC_DESCR_MULTILINE = 5
        private const val STYLE = 6

        private val LOWER_DIRECTIONS = arrayOf("tb", "bt", "rl", "lr")

        /** `([^\x00-\x7F]|\w|\-|\*|\.)`: UNICODE_TEXT. */
        fun isText(c: Char): Boolean = c.code >= 128 || CharClasses.isWord(c) || c == '-' || c == '*' || c == '.'

        /** `([^\x00-\x7F]|\w|\-|\*)`: STYLE_TEXT. */
        fun isStyleText(c: Char): Boolean = c.code >= 128 || CharClasses.isWord(c) || c == '-' || c == '*'

        /**
         * The attribute word rule: `[\*A-Za-z_À-￿]` to start, `[A-Za-z0-9\-\_\[\]\(\)\.,À-￿\*]`
         * after. The rule ignores case, which lets the micro sign (U+00B5, upper case U+039C) in.
         */
        fun isAttribute(c: Char, first: Boolean): Boolean {
            val v = c.code
            if (v >= 0xC0 || v == 0xB5) return true
            if (v >= 128) return false
            if ((c in 'a'..'z') || (c in 'A'..'Z') || c == '_' || c == '*') return true
            if (first) return false
            return (c in '0'..'9') || c == '-' || c == '[' || c == ']' || c == '(' || c == ')' || c == '.' || c == ','
        }
    }
}
