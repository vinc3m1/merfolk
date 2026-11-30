package com.makeramen.merfolk.core

// The XY chart lexer: internal. Port changes line by line to XyChartLexer.swift.
//
// Mermaid 12.2.0's xychart.jison lexer (diagrams/xychart/parser/, MIT, Copyright (c) 2014 - 2022 Knut
// Sveidqvist; see THIRD_PARTY_NOTICES.md) as Jison compiles it: 47 rules, each anchored at the
// current position, tried in order with the first match winning, the ones its start conditions allow
// (`%x` states only their own rules, `%s` states their own and the unconditioned ones), all
// case-insensitive (ASCII only, as a JavaScript `i` pattern without `u` matches), and a literal that
// ends in a word character followed by `\b`. The rule numbers below are the compiled table's. After
// obsidianmd/pele@3a2f075's hand-written lexer (src/diagrams/xychart/lexer.ts, MIT, Copyright (c) 2026
// kepano); merfolk's changes: every rule of the compiled table in its order (Pele leaves out
// `[^\}]%%[^\n]*`, which also takes the character before a `%%`), token ends for ranges.
//
// Quirks kept, because Mermaid has them:
// - A line break straight after an axis or a series (`x-axis …`, `bar …`) ends its state; one after
//   white space is skipped with it, and the state goes on to the next line, where digits are numbers.
// - `vertical` and `horizontal` are keywords anywhere, even inside a word (`verticals`).
// - Mermaid's grammar means `"` and a backtick to open a Markdown string, but its quoting turns that
//   rule into one that matches a 144-character text and pops the state: Markdown strings are never read.
// - At the end of the input Jison tries the current state's rules once more against the empty rest:
//   an open string gives one more empty STR, an `accTitle:` an empty value.
//
// It reads the entity-encoded text (Mermaid's encodeEntities): `ﬂ°amp¶ß` is no token's, so an entity
// outside a quoted string is a lexical error, as in Mermaid.

internal object XyChartTok {
    const val END = 0 // Jison's $end
    const val ERROR = 1 // no rule matches: Mermaid's lexical error
    const val NEWLINE = 2
    const val TITLE = 3
    const val ACC_TITLE = 4
    const val ACC_TITLE_VALUE = 5
    const val ACC_DESCR = 6
    const val ACC_DESCR_VALUE = 7
    const val ACC_DESCR_MULTILINE_VALUE = 8
    const val XYCHART = 9
    const val CHART_ORIENTATION = 10
    const val X_AXIS = 11
    const val Y_AXIS = 12
    const val ARROW_DELIMITER = 13
    const val LINE = 14
    const val BAR = 15
    const val NUMBER = 16
    const val SQUARE_BRACES_START = 17
    const val SQUARE_BRACES_END = 18
    const val STR = 19
    const val ALPHA = 20
    const val COLON = 21
    const val PLUS = 22
    const val COMMA = 23
    const val EQUALS = 24
    const val MULT = 25
    const val BRKT = 26
    const val UNDERSCORE = 27
    const val DOT = 28
    const val AMP = 29
    const val MINUS = 30
    const val NUM = 31
    const val SEMI = 32
    const val EOF = 33

    /** xychart.jison's `alphaNumToken`: what a text is made of. */
    fun isWord(t: Int): Boolean =
        t == AMP || t == NUM || t == ALPHA || t == PLUS || t == EQUALS || t == MULT || t == DOT || t == BRKT || t == MINUS ||
            t == UNDERSCORE

    /** `text`'s first token. */
    fun isText(t: Int): Boolean = t == STR || isWord(t)

    /** `eol`. */
    fun isEol(t: Int): Boolean = t == NEWLINE || t == SEMI || t == EOF
}

/**
 * The tokens of one source. [endState] is the lexer's state when the input ran out, before its rules'
 * last try ([XyChartLexer.STRING] when it ended inside a string), or the state it stopped in at a
 * lexical error.
 */
internal class XyChartTokens(val types: IntArray, val starts: IntArray, val ends: IntArray, val size: Int, val endState: Int)

internal class XyChartLexer(private val t: String) {
    private val n = t.length
    private var types = IntArray(64)
    private var starts = IntArray(64)
    private var ends = IntArray(64)
    private var size = 0
    private var stack = IntArray(8)
    private var depth = 0
    private var state = INITIAL
    private var p = 0

    // The state when the input ran out.
    private var endState = INITIAL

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
    }

    private fun push(s: Int) {
        if (depth == stack.size) stack = stack.copyOf(depth * 2)
        stack[depth++] = state
        state = s
    }

    /** Jison's popState: at the bottom of the stack it stays in INITIAL. */
    private fun pop() {
        if (depth > 0) state = stack[--depth]
    }

    private fun at(q: Int): Char = if (q < n) t[q] else '\u0000'

    /** [word] (lower-case ASCII) at [q], any case. */
    private fun word(q: Int, word: String): Boolean {
        if (q + word.length > n) return false
        for (k in word.indices) {
            val c = t[q + k]
            val w = word[k]
            if (c != w && !(c in 'A'..'Z' && c + 32 == w)) return false
        }
        return true
    }

    /** [word] at [q] and `\b` after it (the word ends in a word character). */
    private fun keyword(q: Int, word: String): Boolean = word(q, word) && !CharClasses.isWord(at(q + word.length))

    private fun spaces(q: Int): Int {
        var e = q
        while (e < n && CharClasses.isJsSpace(t[e])) e++
        return e
    }

    private fun lineEnd(q: Int): Int {
        var e = q
        while (e < n && t[e] != '\n') e++
        return e
    }

    private fun digits(q: Int): Int {
        var e = q
        while (e < n && CharClasses.isDigit(t[e])) e++
        return e
    }

    /** Rule 24, `[+-]?(?:\d+(?:\.\d+)?|\.\d+)`: its end, or -1. */
    private fun number(q: Int): Int {
        val a = if (at(q) == '+' || at(q) == '-') q + 1 else q
        if (CharClasses.isDigit(at(a))) {
            val e = digits(a + 1)
            return if (at(e) == '.' && CharClasses.isDigit(at(e + 1))) digits(e + 2) else e
        }
        if (at(a) == '.' && CharClasses.isDigit(at(a + 1))) return digits(a + 2)
        return -1
    }

    /** `\s*` then [punct] then `\s*` after [word] at [q] (rules 7, 9 and 11): the end, or -1. */
    private fun keywordAnd(q: Int, word: String, punct: Char): Int {
        if (!word(q, word)) return -1
        val k = spaces(q + word.length)
        if (at(k) != punct) return -1
        return spaces(k + 1)
    }

    /** The end of rule [r] matched at [q], or -1. */
    private fun rule(r: Int, q: Int): Int {
        val c = at(q)
        return when (r) {
            0 -> if (q + 1 < n && c == '%' && t[q + 1] == '%' && !(q + 2 < n && t[q + 2] == '{')) lineEnd(q + 2) else -1
            1 -> if (q + 2 < n && c != '}' && t[q + 1] == '%' && t[q + 2] == '%') lineEnd(q + 3) else -1
            2, 3 -> if (q < n && c == '\n') q + 1 else if (q + 1 < n && c == '\r' && t[q + 1] == '\n') q + 2 else -1
            4 -> {
                var e = q
                while (e < n && (t[e] == '\n' || t[e] == '\r')) e++
                if (e > q) e else -1
            }
            5 -> if (q + 1 < n && c == '%' && t[q + 1] == '%') lineEnd(q + 2) else -1
            6 -> if (keyword(q, "title")) q + 5 else -1
            7 -> keywordAnd(q, "acctitle", ':')
            8, 10 -> lineEnd(q)
            9 -> keywordAnd(q, "accdescr", ':')
            11 -> keywordAnd(q, "accdescr", '{')
            12 -> if (c == '}') q + 1 else -1
            13 -> {
                var e = q
                while (e < n && t[e] != '}') e++
                e
            }
            14 -> if (keyword(q, "xychart-beta")) q + 12 else -1
            15 -> if (keyword(q, "xychart")) q + 7 else -1
            16 -> if (word(q, "vertical")) q + 8 else if (word(q, "horizontal")) q + 10 else -1
            17 -> if (keyword(q, "x-axis")) q + 6 else -1
            18 -> if (keyword(q, "y-axis")) q + 6 else -1
            19, 23, 30 -> if (c == '[') q + 1 else -1
            20 -> if (c == '-' && at(q + 1) == '-' && at(q + 2) == '>') q + 3 else -1
            21 -> if (keyword(q, "line")) q + 4 else -1
            22 -> if (keyword(q, "bar")) q + 3 else -1
            24 -> number(q)
            25, 31 -> if (c == ']') q + 1 else -1
            26 -> if (c == '`' && word(q, BROKEN_RULE)) q + BROKEN_RULE.length else -1
            27, 28 -> if (c == '"') q + 1 else -1
            29 -> {
                var e = q
                while (e < n && t[e] != '"') e++
                e
            }
            32 -> {
                var e = q
                while (e < n && (t[e] in 'a'..'z' || t[e] in 'A'..'Z')) e++
                if (e > q) e else -1
            }
            33 -> if (c == ':') q + 1 else -1
            34 -> if (c == '+') q + 1 else -1
            35 -> if (c == ',') q + 1 else -1
            36 -> if (c == '=') q + 1 else -1
            37 -> if (c == '*') q + 1 else -1
            38 -> if (c == '#') q + 1 else -1
            39 -> if (c == '_') q + 1 else -1
            40 -> if (c == '.') q + 1 else -1
            41 -> if (c == '&') q + 1 else -1
            42 -> if (c == '-') q + 1 else -1
            43 -> {
                val e = digits(q)
                if (e > q) e else -1
            }
            44 -> {
                val e = spaces(q)
                if (e > q) e else -1
            }
            45 -> if (c == ';') q + 1 else -1
            else -> if (q >= n) q else -1 // 46, `$`
        }
    }

    /** Rule [r]'s action on the text from [s] to [e]: a token, a state change, or nothing (skipped). */
    private fun act(r: Int, s: Int, e: Int) {
        when (r) {
            0, 1, 5, 44 -> {}
            2, 3 -> {
                pop()
                emit(XyChartTok.NEWLINE, s, e)
            }
            4 -> emit(XyChartTok.NEWLINE, s, e)
            6 -> emit(XyChartTok.TITLE, s, e)
            7 -> {
                push(ACC_TITLE)
                emit(XyChartTok.ACC_TITLE, s, e)
            }
            8 -> {
                pop()
                emit(XyChartTok.ACC_TITLE_VALUE, s, e)
            }
            9 -> {
                push(ACC_DESCR)
                emit(XyChartTok.ACC_DESCR, s, e)
            }
            10 -> {
                pop()
                emit(XyChartTok.ACC_DESCR_VALUE, s, e)
            }
            11 -> push(ACC_DESCR_MULTILINE)
            12, 26, 28 -> pop()
            13 -> emit(XyChartTok.ACC_DESCR_MULTILINE_VALUE, s, e)
            14, 15 -> emit(XyChartTok.XYCHART, s, e)
            16 -> emit(XyChartTok.CHART_ORIENTATION, s, e)
            17 -> {
                push(AXIS_DATA)
                emit(XyChartTok.X_AXIS, s, e)
            }
            18 -> {
                push(AXIS_DATA)
                emit(XyChartTok.Y_AXIS, s, e)
            }
            19 -> {
                push(AXIS_BAND_DATA)
                emit(XyChartTok.SQUARE_BRACES_START, s, e)
            }
            20 -> emit(XyChartTok.ARROW_DELIMITER, s, e)
            21 -> {
                push(DATA)
                emit(XyChartTok.LINE, s, e)
            }
            22 -> {
                push(DATA)
                emit(XyChartTok.BAR, s, e)
            }
            23 -> {
                push(DATA_INNER)
                emit(XyChartTok.SQUARE_BRACES_START, s, e)
            }
            24 -> emit(XyChartTok.NUMBER, s, e)
            25 -> {
                pop()
                emit(XyChartTok.SQUARE_BRACES_END, s, e)
            }
            27 -> push(STRING)
            29 -> emit(XyChartTok.STR, s, e)
            30 -> emit(XyChartTok.SQUARE_BRACES_START, s, e)
            31 -> emit(XyChartTok.SQUARE_BRACES_END, s, e)
            32 -> emit(XyChartTok.ALPHA, s, e)
            33 -> emit(XyChartTok.COLON, s, e)
            34 -> emit(XyChartTok.PLUS, s, e)
            35 -> emit(XyChartTok.COMMA, s, e)
            36 -> emit(XyChartTok.EQUALS, s, e)
            37 -> emit(XyChartTok.MULT, s, e)
            38 -> emit(XyChartTok.BRKT, s, e)
            39 -> emit(XyChartTok.UNDERSCORE, s, e)
            40 -> emit(XyChartTok.DOT, s, e)
            41 -> emit(XyChartTok.AMP, s, e)
            42 -> emit(XyChartTok.MINUS, s, e)
            43 -> emit(XyChartTok.NUM, s, e)
            45 -> emit(XyChartTok.SEMI, s, e)
            else -> emit(XyChartTok.EOF, s, e)
        }
    }

    fun tokenize(): XyChartTokens {
        var done = false
        while (!done) {
            // Jison's next(): once the input is empty, the rules are tried one last time.
            if (p >= n) {
                done = true
                endState = state
            }
            val rules = RULES[state]
            var matched = -1
            var end = -1
            for (r in rules) {
                val e = rule(r, p)
                if (e >= 0) {
                    matched = r
                    end = e
                    break
                }
            }
            if (matched < 0) {
                if (p < n) {
                    emit(XyChartTok.ERROR, p, p)
                    return XyChartTokens(types, starts, ends, size, state)
                }
                break
            }
            act(matched, p, end)
            p = end
        }
        emit(XyChartTok.END, n, n)
        return XyChartTokens(types, starts, ends, size, endState)
    }

    companion object {
        const val INITIAL = 0
        const val AXIS_DATA = 1
        const val AXIS_BAND_DATA = 2
        const val DATA = 3
        const val DATA_INNER = 4
        const val STRING = 5
        const val ACC_TITLE = 6
        const val ACC_DESCR = 7
        const val ACC_DESCR_MULTILINE = 8

        /** The text rule 26 matches, lower-case (the rule is case-insensitive). */
        private val BROKEN_RULE: String = "`)" + " ".repeat(36) + "{ this.pushstate(md_string); }\n<md_string>(?:(?!`\").)+" +
            " ".repeat(18) + "{ return md_str; }\n<md_string>(?:`"

        private val SHARED = intArrayOf(26, 27, 30, 31, 32, 33, 34, 35, 36, 37, 38, 39, 40, 41, 42, 43, 44, 45, 46)

        private fun rules(vararg head: Int): IntArray = head + SHARED

        /** Each state's rules, in the compiled table's order (its `conditions`). */
        private val RULES: Array<IntArray> = arrayOf(
            rules(0, 1, 4, 5, 6, 7, 9, 11, 14, 15, 16, 17, 18, 21, 22),
            rules(0, 1, 2, 4, 5, 6, 7, 9, 11, 14, 15, 16, 17, 18, 19, 20, 21, 22, 24),
            rules(0, 1, 4, 5, 6, 7, 9, 11, 14, 15, 16, 17, 18, 21, 22, 25),
            rules(0, 1, 3, 4, 5, 6, 7, 9, 11, 14, 15, 16, 17, 18, 21, 22, 23),
            rules(0, 1, 4, 5, 6, 7, 9, 11, 14, 15, 16, 17, 18, 21, 22, 24, 25),
            intArrayOf(28, 29),
            intArrayOf(8),
            intArrayOf(10),
            intArrayOf(12, 13),
        )
    }
}
