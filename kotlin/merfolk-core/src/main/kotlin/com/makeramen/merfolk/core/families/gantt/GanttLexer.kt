package com.makeramen.merfolk.core

// The Gantt chart lexer: Mermaid 12.2.0's gantt.jison lexer, rule for rule, as jison compiles it
// (case-insensitive, `\b` after a rule that ends in a word character, the first rule that matches
// wins, start conditions as a stack, one more try of the rules once the input is used up).
// Internal. Port changes line by line to GanttLexer.swift.
//
// Mermaid's grammar is (c) 2015 Knut Sveidqvist, MIT licence. After obsidianmd/pele@3a2f075,
// src/diagrams/gantt/lexer.ts (Copyright (c) 2026 kepano, MIT); see THIRD_PARTY_NOTICES.md.
// merfolk's changes: every rule in Mermaid's order, so `x%` and white space before a `%` start a
// comment and a `%` comment takes the line breaks after it, as Mermaid's lexer does.
//
// Mermaid lexes the text after encodeEntities, which turns each `#name;` into a placeholder with no
// `#` or `;`: the lexer reads [MermaidLexing.encodedView] of the text, so `#35;` in a task's data does
// not end it; token text is taken from the text itself.

internal object GanttTok {
    const val END = 0 // jison's $end
    const val EOF = 1 // the grammar's EOF, from <<EOF>>
    const val NL = 2
    const val GANTT = 3
    const val DATE_FORMAT = 4
    const val INCLUSIVE_END_DATES = 5
    const val TOP_AXIS = 6
    const val AXIS_FORMAT = 7
    const val TICK_INTERVAL = 8
    const val INCLUDES = 9
    const val EXCLUDES = 10
    const val TODAY_MARKER = 11
    const val WEEKDAY = 12 // value: 0 monday … 6 sunday
    const val WEEKEND = 13 // value: 0 friday, 1 saturday
    const val DATE = 14
    const val TITLE = 15
    const val ACC_DESCRIPTION = 16
    const val SECTION = 17
    const val TASK_TXT = 18
    const val TASK_DATA = 19
    const val COLON = 20
    const val ACC_TITLE = 21
    const val ACC_TITLE_VALUE = 22
    const val ACC_DESCR = 23
    const val ACC_DESCR_VALUE = 24
    const val ACC_DESCR_MULTILINE_VALUE = 25
    const val CLICK = 26
    const val HREF = 27
    const val CALLBACK_NAME = 28
    const val CALLBACK_ARGS = 29
    const val OPEN_DIRECTIVE = 30 // `%%{`: the grammar enters a lexer state it never defines, and fails
    const val INVALID = 31

    val WEEKDAYS = arrayOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")
}

/**
 * The tokens of one source: parallel arrays of type, start, end and value (a weekday's or weekend's
 * index; for a `click` id and a multi-line description, where its `click` or `accDescr` starts).
 * [endState] is the lexer's state when the input was used up: [GanttLexer.INITIAL] unless the input
 * ended inside a link, a callback, a click or a description (the last token is then the one jison
 * gave there, and no EOF follows), or [GanttLexer.OPEN_DIRECTIVE] when the lexer stopped at `%%{`.
 */
internal class GanttTokens(val types: IntArray, val starts: IntArray, val ends: IntArray, val values: IntArray, val size: Int, val endState: Int)

internal class GanttLexer(private val text: String) {
    private val view = MermaidLexing.encodedView(text)
    private val n = text.length

    // Start conditions (jison's stack; INITIAL is never popped).
    private val stack = ArrayList<Int>()

    // Where the last `accDescr {` or `click` started: the value of the tokens its state gives.
    private var opener = 0

    // The state when the input was used up (or OPEN_DIRECTIVE).
    private var endState = INITIAL

    private var types = IntArray(64)
    private var starts = IntArray(64)
    private var ends = IntArray(64)
    private var values = IntArray(64)
    private var size = 0

    private fun state(): Int = if (stack.isEmpty()) INITIAL else stack[stack.size - 1]

    private fun begin(s: Int) {
        stack.add(s)
    }

    private fun pop() {
        if (stack.isNotEmpty()) stack.removeAt(stack.size - 1)
    }

    private fun emit(type: Int, s: Int, e: Int, value: Int = 0) {
        if (size == types.size) {
            types = types.copyOf(size * 2)
            starts = starts.copyOf(size * 2)
            ends = ends.copyOf(size * 2)
            values = values.copyOf(size * 2)
        }
        types[size] = type
        starts[size] = s
        ends[size] = e
        values[size] = value
        size++
    }

    private fun c(i: Int): Char = view[i]

    private fun isSpace(i: Int): Boolean = i < n && CharClasses.isJsSpace(view[i])

    private fun isWord(i: Int): Boolean = i < n && CharClasses.isWord(view[i])

    /** [word] at [p], ASCII letters in either case. */
    private fun word(p: Int, word: String): Boolean {
        if (p + word.length > n) return false
        for (k in word.indices) {
            val a = view[p + k]
            val b = word[k]
            if (a == b) continue
            if (a.code >= 128 || a.lowercaseChar() != b.lowercaseChar()) return false
        }
        return true
    }

    /** `word\b`: the end, or -1. */
    private fun keyword(p: Int, w: String): Int = if (word(p, w) && !isWord(p + w.length)) p + w.length else -1

    /** `word\s[^…]+`, the rest of the line up to a stop character: the end, or -1. */
    private fun keywordLine(p: Int, w: String, stopHashAndSemicolon: Boolean, stopSemicolon: Boolean): Int {
        if (!word(p, w)) return -1
        val q = p + w.length
        if (!isSpace(q)) return -1
        var e = q + 1
        while (e < n) {
            val ch = view[e]
            if (ch == '\n') break
            if (stopHashAndSemicolon && (ch == '#' || ch == ';')) break
            if (stopSemicolon && ch == ';') break
            e++
        }
        return if (e > q + 1) e else -1
    }

    /** `word\s*X\s*`: the end, or -1. */
    private fun keywordPunct(p: Int, w: String, punct: Char): Int {
        if (!word(p, w)) return -1
        var q = p + w.length
        while (isSpace(q)) q++
        if (q >= n || view[q] != punct) return -1
        q++
        while (isSpace(q)) q++
        return q
    }

    /** `word[\s]+` (then, with [quote], a `"`): the end, or -1. */
    private fun keywordSpaces(p: Int, w: String, quote: Boolean): Int {
        if (!word(p, w)) return -1
        var q = p + w.length
        if (!isSpace(q)) return -1
        while (isSpace(q)) q++
        if (quote) {
            if (q >= n || view[q] != '"') return -1
            q++
        }
        return q
    }

    private fun lineEnd(p: Int): Int {
        var e = p
        while (e < n && view[e] != '\n') e++
        return e
    }

    private fun until(ch: Char, p: Int): Int {
        var e = p
        while (e < n && view[e] != ch) e++
        return e
    }

    fun tokenize(): GanttTokens {
        var p = 0
        var done = false
        while (true) {
            if (p >= n) {
                // jison: the input is used up; the rules are tried once more on it, then $end.
                if (done) break
                done = true
                endState = state()
                when (state()) {
                    INITIAL -> emit(GanttTok.EOF, n, n)
                    ACC_TITLE -> { pop(); emit(GanttTok.ACC_TITLE_VALUE, n, n) }
                    ACC_DESCR -> { pop(); emit(GanttTok.ACC_DESCR_VALUE, n, n) }
                    ACC_DESCR_MULTILINE -> emit(GanttTok.ACC_DESCR_MULTILINE_VALUE, n, n, opener)
                    HREF -> emit(GanttTok.HREF, n, n)
                    CALLBACK_NAME -> emit(GanttTok.CALLBACK_NAME, n, n)
                    CALLBACK_ARGS -> emit(GanttTok.CALLBACK_ARGS, n, n)
                    CLICK -> emit(GanttTok.CLICK, n, n, opener)
                }
                continue
            }
            when (state()) {
                INITIAL -> {
                    val e = initial(p)
                    if (e < 0) return finish(true)
                    p = e
                }
                ACC_TITLE, ACC_DESCR -> {
                    val type = if (state() == ACC_TITLE) GanttTok.ACC_TITLE_VALUE else GanttTok.ACC_DESCR_VALUE
                    pop()
                    val e = lineEnd(p)
                    emit(type, p, e)
                    p = e
                }
                ACC_DESCR_MULTILINE -> {
                    if (view[p] == '}') {
                        pop()
                        p++
                    } else {
                        val e = until('}', p)
                        emit(GanttTok.ACC_DESCR_MULTILINE_VALUE, p, e, opener)
                        p = e
                    }
                }
                HREF -> {
                    if (view[p] == '"') {
                        pop()
                        p++
                    } else {
                        val e = until('"', p)
                        emit(GanttTok.HREF, p, e)
                        p = e
                    }
                }
                CALLBACK_NAME -> {
                    if (view[p] == '(') {
                        var q = p + 1
                        while (isSpace(q)) q++
                        if (q < n && view[q] == ')') {
                            pop()
                            p = q + 1
                        } else {
                            pop()
                            begin(CALLBACK_ARGS)
                            p++
                        }
                    } else {
                        val e = until('(', p)
                        emit(GanttTok.CALLBACK_NAME, p, e)
                        p = e
                    }
                }
                CALLBACK_ARGS -> {
                    if (view[p] == ')') {
                        pop()
                        p++
                    } else {
                        val e = until(')', p)
                        emit(GanttTok.CALLBACK_ARGS, p, e)
                        p = e
                    }
                }
                CLICK -> {
                    if (isSpace(p)) {
                        pop()
                        p++
                    } else {
                        var e = p
                        while (e < n && !CharClasses.isJsSpace(view[e])) e++
                        emit(GanttTok.CLICK, p, e, opener)
                        p = e
                    }
                }
            }
        }
        return finish(false)
    }

    private fun finish(failed: Boolean): GanttTokens {
        if (failed) {
            emit(GanttTok.INVALID, n, n)
            endState = OPEN_DIRECTIVE
        }
        return GanttTokens(types, starts, ends, values, size, endState)
    }

    /** The INITIAL rules at [p], in Mermaid's order: the position after the match, or -1 for `%%{` (no lexer state for it). */
    private fun initial(p: Int): Int {
        val ch = c(p)
        // \%\%\{
        if (ch == '%' && p + 2 < n && c(p + 1) == '%' && c(p + 2) == '{') {
            emit(GanttTok.OPEN_DIRECTIVE, p, p + 3)
            return -1
        }
        var e = keywordPunct(p, "accTitle", ':')
        if (e >= 0) {
            emit(GanttTok.ACC_TITLE, p, e)
            begin(ACC_TITLE)
            return e
        }
        e = keywordPunct(p, "accDescr", ':')
        if (e >= 0) {
            emit(GanttTok.ACC_DESCR, p, e)
            begin(ACC_DESCR)
            return e
        }
        e = keywordPunct(p, "accDescr", '{')
        if (e >= 0) {
            opener = p
            begin(ACC_DESCR_MULTILINE)
            return e
        }
        // \%\%(?!\{)*[^\n]*: a comment.
        if (ch == '%' && p + 1 < n && c(p + 1) == '%') return lineEnd(p)
        // [^\}]\%\%*[^\n]*: any character but `}` (a line break too) before a `%` starts a comment.
        if (ch != '}' && p + 1 < n && c(p + 1) == '%') return lineEnd(p + 1)
        // \%\%*[^\n]*[\n]*: a lone `%` comment takes the line breaks after it.
        if (ch == '%') {
            var q = lineEnd(p)
            while (q < n && c(q) == '\n') q++
            return q
        }
        if (ch == '\n') {
            var q = p + 1
            while (q < n && c(q) == '\n') q++
            emit(GanttTok.NL, p, q)
            return q
        }
        if (CharClasses.isJsSpace(ch)) {
            var q = p + 1
            while (isSpace(q)) q++
            return q
        }
        e = keywordSpaces(p, "href", true)
        if (e >= 0) {
            begin(HREF)
            return e
        }
        e = keywordSpaces(p, "call", false)
        if (e >= 0) {
            begin(CALLBACK_NAME)
            return e
        }
        e = keywordSpaces(p, "click", false)
        if (e >= 0) {
            opener = p
            begin(CLICK)
            return e
        }
        e = keyword(p, "gantt")
        if (e >= 0) return token(GanttTok.GANTT, p, e)
        e = keywordLine(p, "dateFormat", true, false)
        if (e >= 0) return token(GanttTok.DATE_FORMAT, p, e)
        e = keyword(p, "inclusiveEndDates")
        if (e >= 0) return token(GanttTok.INCLUSIVE_END_DATES, p, e)
        e = keyword(p, "topAxis")
        if (e >= 0) return token(GanttTok.TOP_AXIS, p, e)
        e = keywordLine(p, "axisFormat", true, false)
        if (e >= 0) return token(GanttTok.AXIS_FORMAT, p, e)
        e = keywordLine(p, "tickInterval", true, false)
        if (e >= 0) return token(GanttTok.TICK_INTERVAL, p, e)
        e = keywordLine(p, "includes", true, false)
        if (e >= 0) return token(GanttTok.INCLUDES, p, e)
        e = keywordLine(p, "excludes", true, false)
        if (e >= 0) return token(GanttTok.EXCLUDES, p, e)
        e = keywordLine(p, "todayMarker", false, true)
        if (e >= 0) return token(GanttTok.TODAY_MARKER, p, e)
        if (word(p, "weekday") && isSpace(p + 7)) {
            var q = p + 7
            while (isSpace(q)) q++
            for (k in GanttTok.WEEKDAYS.indices) {
                val day = GanttTok.WEEKDAYS[k]
                if (word(q, day) && !isWord(q + day.length)) {
                    emit(GanttTok.WEEKDAY, p, q + day.length, k)
                    return q + day.length
                }
            }
        }
        if (word(p, "weekend") && isSpace(p + 7)) {
            var q = p + 7
            while (isSpace(q)) q++
            if (word(q, "friday") && !isWord(q + 6)) {
                emit(GanttTok.WEEKEND, p, q + 6, 0)
                return q + 6
            }
            if (word(q, "saturday") && !isWord(q + 8)) {
                emit(GanttTok.WEEKEND, p, q + 8, 1)
                return q + 8
            }
        }
        // \d\d\d\d-\d\d-\d\d\b
        if (isDigits(p, 4) && p + 4 < n && c(p + 4) == '-' && isDigits(p + 5, 2) && p + 7 < n && c(p + 7) == '-' &&
            isDigits(p + 8, 2) && !isWord(p + 10)
        ) {
            return token(GanttTok.DATE, p, p + 10)
        }
        e = keywordLine(p, "title", false, false)
        if (e >= 0) return token(GanttTok.TITLE, p, e)
        e = keywordLine(p, "accDescription", true, false)
        if (e >= 0) return token(GanttTok.ACC_DESCRIPTION, p, e)
        e = keywordLine(p, "section", false, false)
        if (e >= 0) return token(GanttTok.SECTION, p, e)
        if (ch != ':') {
            // [^:\n]+
            var q = p + 1
            while (q < n && c(q) != ':' && c(q) != '\n') q++
            return token(GanttTok.TASK_TXT, p, q)
        }
        // ":"[^#\n;]+, else ":"
        var q = p + 1
        while (q < n && c(q) != '#' && c(q) != '\n' && c(q) != ';') q++
        return token(if (q > p + 1) GanttTok.TASK_DATA else GanttTok.COLON, p, q)
    }

    private fun isDigits(p: Int, count: Int): Boolean {
        if (p + count > n) return false
        for (k in 0 until count) if (c(p + k) !in '0'..'9') return false
        return true
    }

    private fun token(type: Int, s: Int, e: Int): Int {
        emit(type, s, e)
        return e
    }

    companion object {
        const val INITIAL = 0
        const val ACC_TITLE = 1
        const val ACC_DESCR = 2
        const val ACC_DESCR_MULTILINE = 3
        const val HREF = 4
        const val CALLBACK_NAME = 5
        const val CALLBACK_ARGS = 6
        const val CLICK = 7

        /** jison's `open_directive`, which `%%{` begins and the grammar never defines: the lexer stops there. */
        const val OPEN_DIRECTIVE = 8
    }
}
