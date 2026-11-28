package com.makeramen.merfolk.core

// The lexer of the mindmap and kanban grammars: internal. Port changes line by line to
// OutlineLexer.swift. Named after Pele's outline.ts, which reproduces both by hand.
//
// After Mermaid 12.2.0's mindmap.jison and kanban.jison (diagrams/mindmap/parser/ and
// diagrams/kanban/parser/), and obsidianmd/pele@3a2f075 (1.13.0), src/diagrams/common/outline.ts,
// which reproduces the mindmap grammar's lexer and parser by hand. Mermaid: MIT License, Copyright (c)
// 2014 - 2022 Knut Sveidqvist; Pele: MIT License, Copyright (c) 2026 kepano; the full notices are in
// THIRD_PARTY_NOTICES.md. merfolk's changes: the token for shape data's closing `}`, for statement
// spans.
//
// The lexer tries Mermaid's rules in their order at each position (Jison takes the first rule that
// matches, not the longest), in the states Mermaid has: INITIAL, NODE (inside brackets), NSTR and
// NSTR2 (a `"…"` or `"`…`"` label), CLASS (after `:::`) and ICON (after `::icon(`). Quirks kept,
// because Mermaid accepts and rejects by them:
// - White space that ends in a line break is a SPACELINE (`[\s]+[\n]`, so `\n\n` is one too), a single
//   line break an NL, other white space a SPACELIST (the indentation). A SPACELINE can end a statement
//   or be one, and a statement needs a stop after it: a blank line right after `mindmap` is a syntax
//   error.
// - A node id runs to the next `(`, `[`, `)`, `{`, `}` or line break: trailing white space and a `%%`
//   later on the line are part of it.
// - `mindmap` is a keyword anywhere a token starts, ASCII letters in any case, then `\b`.
// - Each statement needs a line break (or the end) after it, and a decoration (`::icon(…)`,
//   `:::class`) changes the node added last, wherever it is in the tree.
//
// Mermaid's kanban.jison is this grammar with `kanban` for `mindmap` and shape data: `@{` where a
// token starts (its first rule) opens the shapeData state (`[^}^"]+` runs, `"` opening shapeDataStr,
// `}` closing it without a token), and a node id also stops at `@`. The lexer takes [kanban] for it;
// MindmapParser.kt and KanbanParser.kt parse its tokens.

/** The mindmap and kanban tokens, as Mermaid's lexers name them. */
internal object OutlineTok {
    const val SPACELINE = 0
    const val NL = 1
    const val EOF = 2
    const val MINDMAP = 3
    const val SPACELIST = 4
    const val ICON = 5
    const val CLASS = 6
    const val NODE_DSTART = 7
    const val NODE_ID = 8
    const val NODE_DESCR = 9
    const val NODE_DEND = 10

    /** A character no rule matches (Mermaid's lexical error). */
    const val ERROR = 11

    /** Past the last token: Jison's end of input after the `EOF` token. */
    const val END = 12

    /** Kanban only: `@{`, the shape data's first SHAPE_DATA token (Jison's text for it is empty). */
    const val SHAPE_DATA_START = 13

    /** Kanban only: a SHAPE_DATA token of the block, a run outside quotes or a `"`, as written. */
    const val SHAPE_DATA = 14

    /** Kanban only: a SHAPE_DATA token inside quotes, which Mermaid joins with each line break and the white space after it as `<br/>`. */
    const val SHAPE_DATA_STR = 15

    /** Kanban only: the `}` that closes the block. Jison gives it no token; merfolk keeps it for spans. */
    const val SHAPE_DATA_END = 16
}

/**
 * The tokens of one text: [types], [starts] and [ends] in parallel. [endState] is the lexer's state at
 * the end of the input: [OutlineLexer.INITIAL] unless the input ended inside brackets, a string or an icon.
 */
internal class OutlineTokens(val types: IntArray, val starts: IntArray, val ends: IntArray, val size: Int, val endState: Int)

internal class OutlineLexer(private val text: String, private val kanban: Boolean = false) {
    private val n = text.length
    private val keyword = if (kanban) "kanban" else "mindmap"
    private var types = IntArray(64)
    private var starts = IntArray(64)
    private var ends = IntArray(64)
    private var size = 0

    private fun put(type: Int, start: Int, end: Int) {
        if (size == types.size) {
            types = types.copyOf(size * 2)
            starts = starts.copyOf(size * 2)
            ends = ends.copyOf(size * 2)
        }
        types[size] = type
        starts[size] = start
        ends[size] = end
        size++
    }

    private fun at(i: Int): Int = if (i < n) text[i].code else -1

    /** [word] (lower case) at [p] in ASCII letters of any case (Jison's case-insensitive rules). */
    private fun letters(p: Int, word: String): Boolean {
        if (p + word.length > n) return false
        for (k in word.indices) {
            val c = text[p + k]
            if (c.code >= 128 || c.lowercaseChar() != word[k]) return false
        }
        return true
    }

    /** The end of `.+` from [p] (to the next line terminator JavaScript's `.` stops at), or -1 for none. */
    private fun dotLine(p: Int): Int {
        var e = p
        while (e < n && !CharClasses.isDotLineEnd(text[e])) e++
        return if (e > p) e else -1
    }

    private fun upTo(c: Char, p: Int): Int {
        val e = text.indexOf(c, p)
        return if (e < 0) n else e
    }

    /**
     * A character no rule matches at [p], where Mermaid's lexer throws: an [OutlineTok.ERROR] token,
     * then lexing goes on at the next line break in the INITIAL state (for lenient mode; strict mode
     * stops at the first problem). Returns where to go on.
     */
    private fun error(p: Int): Int {
        put(OutlineTok.ERROR, p, p + 1)
        val nl = text.indexOf('\n', p + 1)
        return if (nl < 0) n else nl
    }

    fun tokenize(): OutlineTokens {
        var state = INITIAL
        var p = 0
        while (p < n) {
            val c = text[p]
            val d = at(p + 1)
            when (state) {
                INITIAL -> {
                    var w = p
                    while (w < n && CharClasses.isJsSpace(text[w])) w++
                    if (kanban && c == '@' && d == '{'.code) {
                        // `\@\{`, kanban.jison's first rule.
                        put(OutlineTok.SHAPE_DATA_START, p, p + 2)
                        p += 2
                        state = SHAPE_DATA
                    } else if (at(w) == '%'.code && at(w + 1) == '%'.code) {
                        // `\s*%%.*`
                        var e = w
                        while (e < n && !CharClasses.isDotLineEnd(text[e])) e++
                        put(OutlineTok.SPACELINE, p, e)
                        p = e
                    } else if (letters(p, keyword) && (p + keyword.length >= n || !CharClasses.isWord(text[p + keyword.length]))) {
                        put(OutlineTok.MINDMAP, p, p + keyword.length)
                        p += keyword.length
                    } else if (c == ':' && d == ':'.code && at(p + 2) == ':'.code) {
                        p += 3
                        state = CLASS
                    } else if (c == ':' && d == ':'.code && letters(p + 2, "icon") && at(p + 6) == '('.code) {
                        p += 7
                        state = ICON
                    } else if (w > p) {
                        // `[\s]+[\n]` (to the last line break of the run, at least two characters), else
                        // `[\n]+` (one: a second would have made the first rule match), else `[\s]+`.
                        var last = -1
                        var k = w - 1
                        while (k > p) {
                            if (text[k] == '\n') {
                                last = k
                                break
                            }
                            k--
                        }
                        if (last > p) {
                            put(OutlineTok.SPACELINE, p, last + 1)
                            p = last + 1
                        } else if (c == '\n') {
                            put(OutlineTok.NL, p, p + 1)
                            p++
                        } else {
                            put(OutlineTok.SPACELIST, p, w)
                            p = w
                        }
                    } else if ((c == '-' && d == ')'.code) || (c == '(' && (d == '-'.code || d == '('.code)) ||
                        ((c == ')' || c == '{') && d == c.code)
                    ) {
                        put(OutlineTok.NODE_DSTART, p, p + 2)
                        p += 2
                        state = NODE
                    } else if (c == ')' || c == '(' || c == '[') {
                        put(OutlineTok.NODE_DSTART, p, p + 1)
                        p++
                        state = NODE
                    } else if (c != '{' && c != '}' && !(kanban && c == '@')) {
                        // `[^\(\[\n\)\{\}]+` (kanban: `[^\(\[\n\)\{\}@]+`)
                        var e = p
                        while (e < n && !isIdStop(text[e]) && !(kanban && text[e] == '@')) e++
                        put(OutlineTok.NODE_ID, p, e)
                        p = e
                    } else {
                        p = error(p)
                    }
                }
                NODE -> {
                    if (c == '"') {
                        if (d == '`'.code) {
                            p += 2
                            state = NSTR2
                        } else {
                            p++
                            state = NSTR
                        }
                    } else if (c == ')' || c == '(') {
                        val e = if (d == c.code || (c == '(' && d == '-'.code)) p + 2 else p + 1
                        put(OutlineTok.NODE_DEND, p, e)
                        p = e
                        state = INITIAL
                    } else if (c == ']') {
                        put(OutlineTok.NODE_DEND, p, p + 1)
                        p++
                        state = INITIAL
                    } else if ((c == '}' && d == '}'.code) || (c == '-' && d == ')'.code)) {
                        put(OutlineTok.NODE_DEND, p, p + 2)
                        p += 2
                        state = INITIAL
                    } else if (c == '}') {
                        // `.+(?!\(\()`: a lone `}` takes the rest of its line.
                        val e = dotLine(p)
                        if (e < 0) {
                            p = error(p)
                            state = INITIAL
                        } else {
                            put(OutlineTok.NODE_DESCR, p, e)
                            p = e
                        }
                    } else {
                        // `[^\)\]\(\}]+`, line breaks included.
                        var e = p
                        while (e < n && text[e] != ')' && text[e] != ']' && text[e] != '(' && text[e] != '}') e++
                        put(OutlineTok.NODE_DESCR, p, e)
                        p = e
                    }
                }
                NSTR -> {
                    if (c == '"') {
                        p++
                        state = NODE
                    } else {
                        val e = upTo('"', p)
                        put(OutlineTok.NODE_DESCR, p, e)
                        p = e
                    }
                }
                NSTR2 -> {
                    if (c == '`' && d == '"'.code) {
                        p += 2
                        state = NODE
                    } else if (c != '`' && c != '"') {
                        var e = p
                        while (e < n && text[e] != '`' && text[e] != '"') e++
                        put(OutlineTok.NODE_DESCR, p, e)
                        p = e
                    } else {
                        p = error(p)
                        state = INITIAL
                    }
                }
                CLASS -> {
                    val e = dotLine(p)
                    if (e >= 0) {
                        put(OutlineTok.CLASS, p, e)
                        p = e
                        state = INITIAL
                    } else if (c == '\n') {
                        p++
                        state = INITIAL
                    } else {
                        p = error(p)
                        state = INITIAL
                    }
                }
                SHAPE_DATA -> {
                    if (c == '"') {
                        put(OutlineTok.SHAPE_DATA, p, p + 1)
                        p++
                        state = SHAPE_DATA_STR
                    } else if (c == '}') {
                        put(OutlineTok.SHAPE_DATA_END, p, p + 1)
                        p++
                        state = INITIAL
                    } else if (c != '^') {
                        // `[^}^"]+`
                        var e = p
                        while (e < n && text[e] != '}' && text[e] != '^' && text[e] != '"') e++
                        put(OutlineTok.SHAPE_DATA, p, e)
                        p = e
                    } else {
                        p = error(p)
                        state = INITIAL
                    }
                }
                SHAPE_DATA_STR -> {
                    if (c == '"') {
                        put(OutlineTok.SHAPE_DATA, p, p + 1)
                        p++
                        state = SHAPE_DATA
                    } else {
                        val e = upTo('"', p)
                        put(OutlineTok.SHAPE_DATA_STR, p, e)
                        p = e
                    }
                }
                else -> { // ICON
                    if (c == ')') {
                        p++
                        state = INITIAL
                    } else {
                        val e = upTo(')', p)
                        put(OutlineTok.ICON, p, e)
                        p = e
                    }
                }
            }
        }
        // Jison's `<<EOF>>` rule is the INITIAL state's only: in another state the input just ends.
        if (state == INITIAL) put(OutlineTok.EOF, n, n)
        put(OutlineTok.END, n, n)
        return OutlineTokens(types, starts, ends, size, state)
    }

    companion object {
        const val INITIAL = 0
        const val NODE = 1
        const val NSTR = 2
        const val NSTR2 = 3
        const val CLASS = 4
        const val ICON = 5
        const val SHAPE_DATA = 6
        const val SHAPE_DATA_STR = 7

        private fun isIdStop(c: Char): Boolean = c == '(' || c == '[' || c == '\n' || c == ')' || c == '{' || c == '}'
    }
}
