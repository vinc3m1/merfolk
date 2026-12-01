package com.makeramen.merfolk.core

// The state diagram lexer: internal. A port of the lexer in Mermaid 12.2.0's stateDiagram.jison
// (packages/mermaid/src/diagrams/state/parser/stateDiagram.jison, MIT, Copyright (c) 2014-2022 Knut
// Sveidqvist), rule by rule and start condition by start condition, as jison compiles it: every rule
// is case-insensitive, the rules of the current condition are tried in order and the first that
// matches wins (not the longest), and a rule whose action returns nothing skips its text. The rule
// numbers in the comments are the compiled lexer's. Port changes line by line to StateLexer.swift.
//
// The text is Mermaid's after preprocessing ([MermaidSource.text]). One step of that preprocessing is
// not done to the text but here: Mermaid's encodeEntities turns `#name;` and `#123;` into placeholders
// before lexing, so the `#` and `;` of an entity code are neither a comment's `#` nor a `;` that ends
// a description; [entity] marks them. A token's text is the source's, which is what the oracle's
// projection gives back for the placeholders.

internal enum class StateTok {
    SD, NL, EOF, CLICK, HREF, STRING, DEFAULT,
    DIRECTION_TB, DIRECTION_BT, DIRECTION_RL, DIRECTION_LR,
    SCALE, WIDTH, ACC_TITLE, ACC_TITLE_VALUE, ACC_DESCR, ACC_DESCR_VALUE, ACC_DESCR_MULTILINE_VALUE,
    CLASSDEF, DEFAULT_CLASSDEF_ID, CLASSDEF_ID, CLASSDEF_STYLEOPTS, CLASS, CLASSENTITY_IDS, STYLECLASS,
    STYLE, STYLE_IDS, STYLEDEF_STYLEOPTS, FORK, JOIN, CHOICE, AS, ID, STATE_DESCR, COMPOSIT_STATE,
    STRUCT_START, STRUCT_STOP, NOTE, LEFT_OF, RIGHT_OF, NOTE_TEXT, HIDE_EMPTY, EDGE_STATE, DESCR, ARROW,
    CONCURRENT, STYLE_SEPARATOR, INVALID,

    /** No rule matched (jison's "Lexical error ... Unrecognized text"). */
    UNRECOGNIZED,

    /** Rule 52's action throws: `state a b {`, a composite state's name with a space in it. */
    NOT_ONE_WORD,
}

/**
 * One token: [start] to [end] in the text, and its value (jison's `yytext` after the rule's action).
 * [closed] is false for a multi-line `accDescr { … }` value the input ended in.
 */
internal class StateToken(val type: StateTok, val start: Int, val end: Int, val value: String, val closed: Boolean = true)

internal class StateLexer(private val text: String) {
    private val n = text.length
    private var pos = 0
    private var done = false
    // Every push takes at least one character, so the stack never holds more than the text's length plus one.
    private val stack = IntArray(n + 2)
    private var depth = 1

    /** Where the last `state` keyword (rule 36) and `accDescr {` (rule 20) started: the statements they begin. */
    var stateKeywordAt: Int = -1
        private set
    var accDescrBlockAt: Int = -1
        private set

    /** `#` and `;` that belong to an entity code (`#\w+;`), which Mermaid has encoded away before lexing. */
    private val entity = BooleanArray(n)

    // The direction rules' cache: the line segment last scanned and, per value, the last `direction`
    // in it that is followed by white space and the value, and where that token would end.
    private var segStart = -1
    private var segEnd = -1
    private val lastStart = IntArray(4)
    private val tokenEnd = IntArray(4)
    private val hasDirection: Boolean

    // The caches of the rules that scan ahead on a line without taking what they scan, so a line of
    // many `state` keywords is not scanned again from each (the lexer only moves forward). For each of
    // rules 37 to 42: the position it last scanned from, its line segment's end, and the start of the
    // segment's last match, or -1.
    private val pseudoFrom = IntArray(6) { -1 }
    private val pseudoEnd = IntArray(6)
    private val pseudoLast = IntArray(6)

    // Rule 52's: the first `{` at or after [braceFrom] on its line ([braceAt]), or none before [braceEnd].
    private var braceFrom = -1
    private var braceAt = -1
    private var braceEnd = -1

    // Rule 2's: the first `"` at or after [quoteFrom] ([quoteAt]), or -1 for none to the end.
    private var quoteFrom = -1
    private var quoteAt = -1

    init {
        stack[0] = INITIAL
        var i = 0
        while (i < n) {
            if (text[i] == '#') {
                var j = i + 1
                while (j < n && CharClasses.isWord(text[j])) j++
                if (j > i + 1 && j < n && text[j] == ';') {
                    entity[i] = true
                    entity[j] = true
                    i = j + 1
                    continue
                }
            }
            i++
        }
        hasDirection = indexOfIgnoreCase("direction", 0) >= 0
    }

    /** The current start condition. */
    val condition: Int
        get() = stack[depth - 1]

    /** How many conditions are on the stack (INITIAL is the bottom one). */
    val stackDepth: Int
        get() = depth

    /** The position the next token starts at (after skipped text). */
    val position: Int
        get() = pos

    /** The next token. After [StateTok.UNRECOGNIZED], [StateTok.NOT_ONE_WORD] or [StateTok.EOF], call [recover] or stop. */
    fun next(): StateToken {
        while (true) {
            if (done) return StateToken(StateTok.EOF, pos, pos, "")
            if (pos >= n) done = true
            val cond = condition
            val rules = RULES[cond]
            var matched = false
            for (rule in rules) {
                val end = match(rule, pos)
                if (end < 0) continue
                matched = true
                val token = act(rule, pos, end)
                if (token != null) return token
                break
            }
            if (!matched) {
                if (pos >= n) return StateToken(StateTok.EOF, pos, pos, "")
                // A whole code point, so a message never holds half a surrogate pair.
                val end = if (Character.isHighSurrogate(text[pos]) && pos + 1 < n && Character.isLowSurrogate(text[pos + 1])) pos + 2 else pos + 1
                return StateToken(StateTok.UNRECOGNIZED, pos, end, text.substring(pos, end))
            }
        }
    }

    /**
     * Lenient recovery after a bad token: the rest of the line is skipped (to [lineEnd]), every
     * condition above the innermost `struct` (or INITIAL) is left, and so is every `struct` past the
     * parser's [structs] open composite states, so the next statement lexes as one.
     */
    fun recover(lineEnd: Int, structs: Int) {
        pos = if (lineEnd > pos) lineEnd else pos
        if (pos > n) pos = n
        while (depth > 1 && stack[depth - 1] != STRUCT) depth--
        // A `{` the parser turned away pushed a `struct` of its own: leave it too.
        while (depth - 1 > structs) depth--
        done = false
    }

    /** The end of the line [p] is on: the next `\n`, or the end of the text. */
    fun lineEndFrom(p: Int): Int = MermaidLexing.lineEnd(text, if (p < n) p else n)

    // ---- Start conditions ----

    private fun push(c: Int) {
        if (depth < stack.size) {
            stack[depth] = c
            depth++
        }
    }

    private fun pop() {
        if (depth > 1) depth--
    }

    // ---- Rules ----

    /** Where rule [rule] matches at [p] ends, or -1. */
    private fun match(rule: Int, p: Int): Int = when (rule) {
        0 -> keywordEnd("click", p)
        1 -> keywordEnd("href", p)
        2 -> if (p < n && text[p] == '"') {
            val q = nextQuote(p + 1)
            if (q >= 0) q + 1 else -1
        } else {
            -1
        }
        3 -> keywordEnd("default", p)
        4, 43 -> directionEnd(0, p)
        5, 44 -> directionEnd(1, p)
        6, 45 -> directionEnd(2, p)
        7, 46 -> directionEnd(3, p)
        8 -> run(p) { it == '\n' }
        9 -> run(p) { CharClasses.isJsSpace(it) }
        10 -> run(p) { it != '\n' && CharClasses.isJsSpace(it) }
        11 -> if (p < n && text[p] == '#' && !entity[p]) MermaidLexing.lineEnd(text, p) else -1
        12 -> MermaidLexing.commentEnd(text, p)
        13, 33 -> wordThenSpaces("scale", p)
        14, 34 -> run(p) { CharClasses.isDigit(it) }
        15, 35 -> {
            val q = run(p) { CharClasses.isJsSpace(it) }
            if (q >= 0) keywordEnd("width", q) else -1
        }
        16 -> afterKeywordAnd("acctitle", ':', p)
        18 -> afterKeywordAnd("accdescr", ':', p)
        20 -> afterKeywordAnd("accdescr", '{', p)
        17, 19, 26, 29, 32, 65 -> MermaidLexing.lineEnd(text, p)
        21 -> if (p < n && text[p] == '}') p + 1 else -1
        22 -> MermaidLexing.blockValueEnd(text, p)
        23 -> wordThenSpaces("classdef", p)
        24 -> wordThenSpaces("default", p)
        25 -> {
            val q = run(p) { CharClasses.isWord(it) }
            if (q >= 0) run(q) { CharClasses.isJsSpace(it) } else -1
        }
        27 -> wordThenSpaces("class", p)
        28 -> classIdsEnd(p)
        30 -> wordThenSpaces("style", p)
        31 -> {
            val q = run(p) { CharClasses.isWord(it) || it == ',' }
            if (q >= 0) run(q) { CharClasses.isJsSpace(it) } else -1
        }
        36 -> wordThenSpaces("state", p)
        37 -> lastOnLine(0, "<<fork>>", p)
        38 -> lastOnLine(1, "<<join>>", p)
        39 -> lastOnLine(2, "<<choice>>", p)
        40 -> lastOnLine(3, "[[fork]]", p)
        41 -> lastOnLine(4, "[[join]]", p)
        42 -> lastOnLine(5, "[[choice]]", p)
        47, 50, 61, 63 -> if (p < n && text[p] == '"') p + 1 else -1
        48 -> {
            val q = MermaidLexing.skipSpaces(text, p)
            if (startsWithIgnoreCase("as", q)) run(q + 2) { CharClasses.isJsSpace(it) } else -1
        }
        49 -> {
            var q = p
            while (q < n && text[q] != '\n' && text[q] != '{') q++
            q
        }
        51, 64 -> {
            var q = p
            while (q < n && text[q] != '"') q++
            q
        }
        52 -> notOneWordEnd(p)
        53 -> run(p) { it != '\n' && it != '{' && !CharClasses.isJsSpace(it) }
        54, 57 -> if (p < n && text[p] == '\n') p + 1 else -1
        55 -> if (p < n && text[p] == '{') p + 1 else -1
        56 -> if (p < n && text[p] == '}') p + 1 else -1
        58 -> wordThenSpaces("note", p)
        59 -> keywordEnd("left of", p)
        60 -> keywordEnd("right of", p)
        62 -> {
            val q = MermaidLexing.skipSpaces(text, p)
            if (startsWithIgnoreCase("as", q)) MermaidLexing.skipSpaces(text, q + 2) else -1
        }
        66 -> {
            val q = MermaidLexing.skipSpaces(text, p)
            run(q) { it != ':' && it != '\n' && it != '-' && !CharClasses.isJsSpace(it) }
        }
        67 -> {
            val q = MermaidLexing.skipSpaces(text, p)
            if (q < n && text[q] == ':') semicolonAware(q + 1) else -1
        }
        68 -> endNoteEnd(p)
        69 -> wordThenSpaces("statediagram", p)
        70 -> wordThenSpaces("statediagram-v2", p)
        71 -> keywordEnd("hide empty description", p)
        72 -> if (MermaidSource.startsWith(text, "[*]", p)) p + 3 else -1
        73 -> run(p) { it != ':' && it != '\n' && it != '-' && it != '{' && !CharClasses.isJsSpace(it) }
        74 -> descrEnd(p)
        75 -> if (MermaidSource.startsWith(text, "-->", p)) p + 3 else -1
        76 -> if (MermaidSource.startsWith(text, "--", p)) p + 2 else -1
        77 -> if (MermaidSource.startsWith(text, ":::", p)) p + 3 else -1
        78 -> if (p >= n) p else -1
        79 -> if (p < n && !CharClasses.isDotLineEnd(text[p])) p + 1 else -1
        else -> -1
    }

    /**
     * Rule [rule]'s action for the match `[p, end)`: the token, or null when the action returns
     * nothing (the text is skipped). Moves [pos] past what the token took.
     */
    private fun act(rule: Int, p: Int, end: Int): StateToken? {
        pos = end
        return when (rule) {
            0 -> tok(StateTok.CLICK, p, end)
            1 -> tok(StateTok.HREF, p, end)
            2 -> tok(StateTok.STRING, p, end)
            3 -> tok(StateTok.DEFAULT, p, end)
            4, 43 -> tok(StateTok.DIRECTION_TB, p, end)
            5, 44 -> tok(StateTok.DIRECTION_BT, p, end)
            6, 45 -> tok(StateTok.DIRECTION_RL, p, end)
            7, 46 -> tok(StateTok.DIRECTION_LR, p, end)
            8 -> tok(StateTok.NL, p, end)
            9, 10, 11, 12, 57 -> null
            13, 33 -> {
                push(SCALE)
                tok(StateTok.SCALE, p, end)
            }
            14, 34 -> tok(StateTok.WIDTH, p, end)
            15, 35 -> {
                pop()
                null
            }
            16 -> {
                push(ACC_TITLE)
                tok(StateTok.ACC_TITLE, p, end)
            }
            17 -> {
                pop()
                tok(StateTok.ACC_TITLE_VALUE, p, end)
            }
            18 -> {
                push(ACC_DESCR)
                tok(StateTok.ACC_DESCR, p, end)
            }
            19 -> {
                pop()
                tok(StateTok.ACC_DESCR_VALUE, p, end)
            }
            20 -> {
                accDescrBlockAt = p
                push(ACC_DESCR_MULTILINE)
                null
            }
            21 -> {
                pop()
                null
            }
            22 -> StateToken(StateTok.ACC_DESCR_MULTILINE_VALUE, p, end, text.substring(p, end), end < n && text[end] == '}')
            23 -> {
                push(CLASSDEF)
                tok(StateTok.CLASSDEF, p, end)
            }
            24 -> {
                pop()
                push(CLASSDEFID)
                tok(StateTok.DEFAULT_CLASSDEF_ID, p, end)
            }
            25 -> {
                pop()
                push(CLASSDEFID)
                tok(StateTok.CLASSDEF_ID, p, end)
            }
            26 -> {
                pop()
                tok(StateTok.CLASSDEF_STYLEOPTS, p, end)
            }
            27 -> {
                push(CLASS)
                tok(StateTok.CLASS, p, end)
            }
            28 -> {
                pop()
                push(CLASS_STYLE)
                tok(StateTok.CLASSENTITY_IDS, p, end)
            }
            29 -> {
                pop()
                tok(StateTok.STYLECLASS, p, end)
            }
            30 -> {
                push(STYLE)
                tok(StateTok.STYLE, p, end)
            }
            31 -> {
                pop()
                push(STYLEDEF_STYLES)
                tok(StateTok.STYLE_IDS, p, end)
            }
            32 -> {
                pop()
                tok(StateTok.STYLEDEF_STYLEOPTS, p, end)
            }
            36 -> {
                stateKeywordAt = p
                push(STATE)
                null
            }
            37, 38, 40, 41 -> {
                pop()
                val type = if (rule == 37 || rule == 40) StateTok.FORK else StateTok.JOIN
                StateToken(type, p, end, MermaidLexing.jsTrim(text.substring(p, end - 8)))
            }
            39, 42 -> {
                pop()
                StateToken(StateTok.CHOICE, p, end, MermaidLexing.jsTrim(text.substring(p, end - 10)))
            }
            47 -> {
                push(STATE_STRING)
                null
            }
            48 -> {
                push(STATE_ID)
                tok(StateTok.AS, p, end)
            }
            49 -> {
                val cut = processId(p, end)
                if (cut < 0) {
                    null
                } else {
                    pos = cut
                    pop()
                    tok(StateTok.ID, p, cut)
                }
            }
            50 -> {
                pop()
                null
            }
            51 -> tok(StateTok.STATE_DESCR, p, end)
            52 -> StateToken(StateTok.NOT_ONE_WORD, p, end, MermaidLexing.jsTrim(text.substring(p, end)))
            53 -> tok(StateTok.COMPOSIT_STATE, p, end)
            54 -> {
                pop()
                null
            }
            55 -> {
                pop()
                push(STRUCT)
                tok(StateTok.STRUCT_START, p, end)
            }
            56 -> {
                pop()
                tok(StateTok.STRUCT_STOP, p, end)
            }
            58 -> {
                push(NOTE)
                tok(StateTok.NOTE, p, end)
            }
            59 -> {
                pop()
                push(NOTE_ID)
                tok(StateTok.LEFT_OF, p, end)
            }
            60 -> {
                pop()
                push(NOTE_ID)
                tok(StateTok.RIGHT_OF, p, end)
            }
            61 -> {
                pop()
                push(FLOATING_NOTE)
                null
            }
            62 -> {
                pop()
                push(FLOATING_NOTE_ID)
                tok(StateTok.AS, p, end)
            }
            63 -> null
            64 -> tok(StateTok.NOTE_TEXT, p, end)
            65 -> {
                val cut = processId(p, end)
                if (cut < 0) {
                    null
                } else {
                    pos = cut
                    pop()
                    tok(StateTok.ID, p, cut)
                }
            }
            66 -> {
                val cut = processId(p, end)
                if (cut < 0) {
                    null
                } else {
                    pos = cut
                    pop()
                    push(NOTE_TEXT)
                    tok(StateTok.ID, p, cut)
                }
            }
            67 -> {
                pop()
                // yytext.substr(2).trim(): the first two characters go, whatever they are. Mermaid cuts its
                // encoded text, so when the second is an entity code's `#` the cut leaves the rest of the
                // placeholder (`°name¶ß`, `°°123¶ß`), which its projection no longer turns back.
                val from = if (p + 2 < end) p + 2 else end
                if (p + 1 < end && text[p + 1] == '#' && entity[p + 1]) {
                    var j = p + 2
                    while (j < end && text[j] != ';') j++
                    val inner = text.substring(p + 2, j)
                    var digits = inner.isNotEmpty()
                    for (c in inner) if (!CharClasses.isDigit(c)) digits = false
                    val rest = if (j + 1 <= end) text.substring(j + 1, end) else ""
                    StateToken(StateTok.NOTE_TEXT, p, end, MermaidLexing.jsTrim((if (digits) "°°" else "°") + inner + "¶ß" + rest))
                } else {
                    StateToken(StateTok.NOTE_TEXT, p, end, MermaidLexing.jsTrim(text.substring(from, end)))
                }
            }
            68 -> {
                pop()
                StateToken(StateTok.NOTE_TEXT, p, end, MermaidLexing.jsTrim(text.substring(p, end - 8)))
            }
            69, 70 -> tok(StateTok.SD, p, end)
            71 -> tok(StateTok.HIDE_EMPTY, p, end)
            72 -> tok(StateTok.EDGE_STATE, p, end)
            73 -> {
                val cut = processId(p, end)
                if (cut < 0) {
                    null
                } else {
                    pos = cut
                    tok(StateTok.ID, p, cut)
                }
            }
            74 -> StateToken(StateTok.DESCR, p, end, MermaidLexing.jsTrim(text.substring(p, end)))
            75 -> tok(StateTok.ARROW, p, end)
            76 -> tok(StateTok.CONCURRENT, p, end)
            77 -> tok(StateTok.STYLE_SEPARATOR, p, end)
            78 -> tok(StateTok.NL, p, end)
            79 -> tok(StateTok.INVALID, p, end)
            else -> null
        }
    }

    private fun tok(type: StateTok, start: Int, end: Int): StateToken = StateToken(type, start, end, text.substring(start, end))

    /**
     * The grammar's processId for an id rule's match `[p, end)`: where the id ends, cut before a `%%`
     * (the rest is lexed again); -1 when the match starts with `%%`, which skips it whole.
     */
    private fun processId(p: Int, end: Int): Int {
        var i = p
        while (i + 1 < end) {
            if (text[i] == '%' && text[i + 1] == '%') return if (i == p) -1 else i
            i++
        }
        return end
    }

    // ---- Matchers ----

    /** The end of a run of at least one character that [ok] accepts, from [p]; -1 for none. */
    private inline fun run(p: Int, ok: (Char) -> Boolean): Int {
        var q = p
        while (q < n && ok(text[q])) q++
        return if (q > p) q else -1
    }

    /** ASCII case-insensitive [lower] at [p] (JavaScript's `/i` without `u` folds only ASCII here). */
    private fun startsWithIgnoreCase(lower: String, p: Int): Boolean {
        if (p < 0 || p + lower.length > n) return false
        for (k in lower.indices) {
            if (asciiLower(text[p + k]) != lower[k]) return false
        }
        return true
    }

    private fun indexOfIgnoreCase(lower: String, from: Int): Int {
        var i = from
        while (i + lower.length <= n) {
            if (startsWithIgnoreCase(lower, i)) return i
            i++
        }
        return -1
    }

    /** [lower] at [p] followed by a word boundary (`word\b`): its end, or -1. */
    private fun keywordEnd(lower: String, p: Int): Int {
        if (!startsWithIgnoreCase(lower, p)) return -1
        val e = p + lower.length
        return if (e >= n || !CharClasses.isWord(text[e])) e else -1
    }

    /** [lower] at [p] followed by at least one white space (`word\s+`): the end of the spaces, or -1. */
    private fun wordThenSpaces(lower: String, p: Int): Int {
        if (!startsWithIgnoreCase(lower, p)) return -1
        return run(p + lower.length) { CharClasses.isJsSpace(it) }
    }

    /** `word\s*X\s*` at [p] (`accTitle\s*":"\s*`): the end, or -1. */
    private fun afterKeywordAnd(lower: String, punct: Char, p: Int): Int {
        if (!startsWithIgnoreCase(lower, p)) return -1
        val q = MermaidLexing.skipSpaces(text, p + lower.length)
        if (q >= n || text[q] != punct) return -1
        return MermaidLexing.skipSpaces(text, q + 1)
    }

    /**
     * `.*X` at [p]: the end of the last [lower] on the line segment from [p], or -1. Cached per rule
     * ([k]): a later [p] on the same segment has the same last match, if it starts at [p] or after.
     */
    private fun lastOnLine(k: Int, lower: String, p: Int): Int {
        if (!(pseudoFrom[k] in 0..p && p < pseudoEnd[k])) {
            var e = p
            while (e < n && !CharClasses.isDotLineEnd(text[e])) e++
            var i = e - lower.length
            while (i >= p && !startsWithIgnoreCase(lower, i)) i--
            pseudoFrom[k] = p
            pseudoEnd[k] = e
            pseudoLast[k] = if (i >= p) i else -1
        }
        val i = pseudoLast[k]
        return if (i >= p) i + lower.length else -1
    }

    /**
     * The first `{` at or after [q] before the end of its line, or -1. Cached: a later [q] up to the `{`
     * found has the same answer, and so has one before the line end when there was none.
     */
    private fun braceOnLine(q: Int): Int {
        val cached = braceFrom in 0..q && (if (braceAt >= 0) q <= braceAt else q < braceEnd)
        if (!cached) {
            var r = q
            while (r < n && !CharClasses.isDotLineEnd(text[r]) && text[r] != '{') r++
            braceFrom = q
            braceAt = if (r < n && text[r] == '{') r else -1
            braceEnd = r
        }
        return braceAt
    }

    /** The first `"` at or after [q], or -1. Cached: a later [q] up to the one found (or any, when there is none) has the same answer. */
    private fun nextQuote(q: Int): Int {
        val cached = quoteFrom in 0..q && (quoteAt < 0 || q <= quoteAt)
        if (!cached) {
            quoteFrom = q
            quoteAt = text.indexOf('"', q)
        }
        return quoteAt
    }

    /**
     * `.*direction\s+(TB|BT|RL|LR)[^\n]*`, value [r] (in that order), case-insensitively: a match when
     * the line segment from [p] (up to the next line terminator `.` stops at) holds `direction`, then
     * white space (newlines too), then the value; it runs from the last such `direction` to the end of
     * the line the value is on. In linear time, as [DirectionRules] does.
     */
    private fun directionEnd(r: Int, p: Int): Int {
        if (!hasDirection) return -1
        if (!(p >= segStart && p < segEnd)) {
            var e = p
            while (e < n && !CharClasses.isDotLineEnd(text[e])) e++
            segStart = p
            segEnd = e
            for (k in 0 until 4) {
                lastStart[k] = -1
                tokenEnd[k] = -1
            }
            var d = p
            while (d < e) {
                if (startsWithIgnoreCase("direction", d)) {
                    val w = d + 9
                    val v = MermaidLexing.skipSpaces(text, w)
                    if (v > w) {
                        for (k in 0 until 4) {
                            if (startsWithIgnoreCase(DIRECTION_VALUES[k], v)) {
                                lastStart[k] = d
                                tokenEnd[k] = MermaidLexing.lineEnd(text, v + 2)
                            }
                        }
                    }
                }
                d++
            }
        }
        return if (lastStart[r] >= p) tokenEnd[r] else -1
    }

    /** `(\w+)+((","\s*\w+)*)` at [p] (rule 28): its end, or -1. */
    private fun classIdsEnd(p: Int): Int {
        var q = run(p) { CharClasses.isWord(it) }
        if (q < 0) return -1
        while (q < n && text[q] == ',') {
            val s = MermaidLexing.skipSpaces(text, q + 1)
            val w = run(s) { CharClasses.isWord(it) }
            if (w < 0) break
            q = w
        }
        return q
    }

    /**
     * Rule 52, `\w+\s+\w+.*?\{`: a word, white space (newlines too), a word character, and a `{`
     * later on that line. Its end (after the first such `{`), or -1.
     */
    private fun notOneWordEnd(p: Int): Int {
        val w = run(p) { CharClasses.isWord(it) }
        if (w < 0) return -1
        val s = run(w) { CharClasses.isJsSpace(it) }
        if (s < 0 || s >= n || !CharClasses.isWord(text[s])) return -1
        val b = braceOnLine(s + 1)
        return if (b >= 0) b + 1 else -1
    }

    /** `[^:\n;]+` from [from], where an entity code's `;` does not stop it: the end, or -1 for none. */
    private fun semicolonAware(from: Int): Int {
        var q = from
        while (q < n && text[q] != ':' && text[q] != '\n' && !(text[q] == ';' && !entity[q])) q++
        return if (q > from) q else -1
    }

    /** Rule 74, `\s*":"(?:[^:\n;]|":"[^:\n;])+`: its end, or -1. */
    private fun descrEnd(p: Int): Int {
        val q = MermaidLexing.skipSpaces(text, p)
        if (q >= n || text[q] != ':') return -1
        var r = q + 1
        while (r < n) {
            if (plain(r)) {
                r++
            } else if (text[r] == ':' && r + 1 < n && plain(r + 1)) {
                r += 2
            } else {
                break
            }
        }
        return if (r > q + 1) r else -1
    }

    /** `[^:\n;]` at [i], an entity code's `;` included. */
    private fun plain(i: Int): Boolean {
        val c = text[i]
        return c != ':' && c != '\n' && !(c == ';' && !entity[i])
    }

    /**
     * Rule 68, `[\s\S]*?\n\s*"end note"`: the end of the first `end note` (followed by a word boundary)
     * that starts a line after white space, or -1. Each run of white space after a newline is looked at once.
     */
    private fun endNoteEnd(p: Int): Int {
        var k = p
        while (k < n) {
            if (text[k] == '\n') {
                val j = MermaidLexing.skipSpaces(text, k + 1)
                if (keywordEnd("end note", j) >= 0) return j + 8
                // Every newline before j leads to the same j.
                k = if (j > k + 1) j else k + 1
                continue
            }
            k++
        }
        return -1
    }

    companion object {
        const val INITIAL = 0
        const val STRUCT = 1
        const val STATE = 2
        const val SCALE = 3
        const val ACC_TITLE = 4
        const val ACC_DESCR = 5
        const val ACC_DESCR_MULTILINE = 6
        const val CLASSDEF = 7
        const val CLASSDEFID = 8
        const val CLASS = 9
        const val CLASS_STYLE = 10
        const val STYLE = 11
        const val STYLEDEF_STYLES = 12
        const val STATE_ID = 13
        const val STATE_STRING = 14
        const val NOTE = 15
        const val NOTE_ID = 16
        const val NOTE_TEXT = 17
        const val FLOATING_NOTE = 18
        const val FLOATING_NOTE_ID = 19

        private val DIRECTION_VALUES = arrayOf("tb", "bt", "rl", "lr")

        /** Each condition's rules, in the compiled lexer's order (its `conditions` table). */
        private val RULES: Array<IntArray> = arrayOf(
            intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 11, 12, 13, 16, 18, 20, 23, 27, 30, 33, 36, 55, 58, 69, 70, 71, 72, 73, 74, 75, 77, 78, 79),
            intArrayOf(10, 11, 12, 23, 27, 30, 36, 43, 44, 45, 46, 56, 57, 58, 72, 73, 74, 75, 76, 77),
            intArrayOf(10, 11, 12, 37, 38, 39, 40, 41, 42, 47, 48, 52, 53, 54, 55),
            intArrayOf(14, 15, 34, 35),
            intArrayOf(17),
            intArrayOf(19),
            intArrayOf(21, 22),
            intArrayOf(24, 25),
            intArrayOf(26),
            intArrayOf(28),
            intArrayOf(29),
            intArrayOf(31),
            intArrayOf(32),
            intArrayOf(49),
            intArrayOf(50, 51),
            intArrayOf(59, 60, 61),
            intArrayOf(66),
            intArrayOf(67, 68),
            intArrayOf(62, 63, 64),
            intArrayOf(65),
        )
    }
}
