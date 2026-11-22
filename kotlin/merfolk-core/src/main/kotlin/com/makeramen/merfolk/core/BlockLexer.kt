package com.makeramen.merfolk.core

// The block diagram lexer: internal. Port changes line by line to BlockLexer.swift.
//
// After Mermaid 12.2.0's block.jison (diagrams/block/parser/block.jison, MIT, Copyright (c) 2014 -
// 2022 Knut Sveidqvist) as its compiled lexer has the rules: in each state the rules are tried in
// their order and the first that matches wins; a string rule that ends in a word character has `\b`
// after it (`block\b`, `space\b`, `default\b`), as Jison's lexer generator adds; the INITIAL rules
// are tried in every exclusive state's place only in INITIAL. Checked against obsidianmd/pele@3a2f075's
// hand-written lexer (src/diagrams/block/lexer.ts, MIT, Copyright (c) 2026 kepano). See
// THIRD_PARTY_NOTICES.md.
//
// Quirks kept, because Mermaid's lexer has them:
// - White space, line breaks included, is skipped before every INITIAL token, so a line break never
//   ends a statement, and a node id stops at `(`, `[`, `-`, `)`, `{`, `}`, `<`, `>`, `:`, `=` and
//   white space only: `a;`, `~~~`, `x` and `.` are ids, and `x--x` is the id `x` and a link.
// - A label must be a quoted string right after its opening bracket, and the closing bracket right
//   after the closing quote; a Markdown string (`"` then a backtick) is `MD_STR`, which no rule of the
//   grammar takes; an empty string gives no `STR` token at all.
// - `accTitle:` and `accDescr:` are tokens the grammar has no place for; `accDescr {` … `}` gives none.
// - A block arrow's directions keep the white space after them (`right ` is not `right`).
//
// It reads the entity-encoded text (Mermaid's encodeEntities: `#amp;` is `ﬂ°amp¶ß`).

internal object BlockTok {
    const val END_INPUT = 0 // Jison's $end
    const val ERROR = 1 // no rule matches: Mermaid's lexical error
    const val KEY = 2 // BLOCK_DIAGRAM_KEY: `block-beta` or `block`
    const val ID_BLOCK = 3 // `block:`
    const val COLUMNS = 4
    const val MD_STR = 5
    const val STR = 6
    const val SPACE_BLOCK = 7
    const val DEFAULT = 8
    const val LINKSTYLE = 9
    const val INTERPOLATE = 10
    const val CLASSDEF = 11
    const val DEFAULT_CLASSDEF_ID = 12
    const val CLASSDEF_ID = 13
    const val CLASSDEF_STYLEOPTS = 14
    const val CLASS = 15
    const val CLASSENTITY_IDS = 16
    const val STYLECLASS = 17
    const val STYLE = 18
    const val STYLE_ENTITY_IDS = 19
    const val STYLE_DEFINITION_DATA = 20
    const val ACC_TITLE = 21
    const val ACC_TITLE_VALUE = 22
    const val ACC_DESCR = 23
    const val ACC_DESCR_VALUE = 24
    const val ACC_DESCR_MULTILINE_VALUE = 25
    const val END = 26 // `end`
    const val NODE_DSTART = 27
    const val NODE_DEND = 28
    const val BLOCK_ARROW_START = 29
    const val BLOCK_ARROW_END = 30
    const val DIR = 31
    const val NODE_ID = 32
    const val LINK = 33
    const val START_LINK = 34
    const val LINK_LABEL = 35
    const val SIZE = 36
    const val EOF = 37 // the grammar's EOF: the `<<EOF>>` rule

    /** The token's name as Mermaid's parse errors print it. */
    fun name(t: Int): String = when (t) {
        END_INPUT -> "\$end"
        ERROR -> "INVALID"
        KEY -> "BLOCK_DIAGRAM_KEY"
        ID_BLOCK -> "id-block"
        COLUMNS -> "COLUMNS"
        MD_STR -> "MD_STR"
        STR -> "STR"
        SPACE_BLOCK -> "SPACE_BLOCK"
        DEFAULT -> "DEFAULT"
        LINKSTYLE -> "LINKSTYLE"
        INTERPOLATE -> "INTERPOLATE"
        CLASSDEF -> "classDef"
        DEFAULT_CLASSDEF_ID -> "DEFAULT_CLASSDEF_ID"
        CLASSDEF_ID -> "CLASSDEF_ID"
        CLASSDEF_STYLEOPTS -> "CLASSDEF_STYLEOPTS"
        CLASS -> "class"
        CLASSENTITY_IDS -> "CLASSENTITY_IDS"
        STYLECLASS -> "STYLECLASS"
        STYLE -> "style"
        STYLE_ENTITY_IDS -> "STYLE_ENTITY_IDS"
        STYLE_DEFINITION_DATA -> "STYLE_DEFINITION_DATA"
        ACC_TITLE -> "acc_title"
        ACC_TITLE_VALUE -> "acc_title_value"
        ACC_DESCR -> "acc_descr"
        ACC_DESCR_VALUE -> "acc_descr_value"
        ACC_DESCR_MULTILINE_VALUE -> "acc_descr_multiline_value"
        END -> "end"
        NODE_DSTART -> "NODE_DSTART"
        NODE_DEND -> "NODE_DEND"
        BLOCK_ARROW_START -> "BLOCK_ARROW_START"
        BLOCK_ARROW_END -> "BLOCK_ARROW_END"
        DIR -> "DIR"
        NODE_ID -> "NODE_ID"
        LINK -> "LINK"
        START_LINK -> "START_LINK"
        LINK_LABEL -> "LINK_LABEL"
        SIZE -> "SIZE"
        else -> "EOF"
    }
}

/** One token: its [type], where it is in the encoded text, and its [value] (Mermaid's `yytext` after the rule's action). */
internal class BlockToken(val type: Int, val start: Int, val end: Int, val value: String)

/**
 * Mermaid's block lexer over [t], pulled one token at a time ([next]), as Jison's parser pulls them.
 * [restart] starts again in the INITIAL state at a position, for lenient mode's recovery.
 */
internal class BlockLexer(private val t: String) {
    private val n = t.length
    private var p = 0
    private var done = false

    // The condition stack: INITIAL at the bottom, as Jison's.
    private var stack = IntArray(16)
    private var depth = 1

    private val state: Int
        get() = stack[depth - 1]

    private fun push(s: Int) {
        if (depth == stack.size) stack = stack.copyOf(stack.size * 2)
        stack[depth] = s
        depth++
    }

    // Jison's popState never pops the last state.
    private fun pop() {
        if (depth > 1) depth--
    }

    /** Starts again at [at] in the INITIAL state. */
    fun restart(at: Int) {
        p = if (at > n) n else at
        depth = 1
        stack[0] = INITIAL
        done = false
    }

    /** The next token; after [BlockTok.END_INPUT] or [BlockTok.ERROR], the same again. */
    fun next(): BlockToken {
        while (true) {
            if (done) return BlockToken(BlockTok.END_INPUT, n, n, "")
            if (p >= n) done = true
            val tok = when (state) {
                INITIAL -> initial()
                STRING -> string()
                MD_STRING -> mdString()
                NODE -> node()
                BLOCK_ARROW -> blockArrow()
                ARROW_DIR -> arrowDir()
                LLABEL -> linkLabel()
                CLASSDEF -> classDef()
                CLASSDEF_ID -> restOfLine(BlockTok.CLASSDEF_STYLEOPTS)
                CLASS -> idList(BlockTok.CLASSENTITY_IDS, CLASS_STYLE)
                CLASS_STYLE -> restOfLine(BlockTok.STYLECLASS)
                STYLE_STMNT -> idList(BlockTok.STYLE_ENTITY_IDS, STYLE_DEFINITION)
                STYLE_DEFINITION -> restOfLine(BlockTok.STYLE_DEFINITION_DATA)
                ACC_TITLE -> restOfLine(BlockTok.ACC_TITLE_VALUE)
                ACC_DESCR -> restOfLine(BlockTok.ACC_DESCR_VALUE)
                else -> accDescrBlock()
            }
            if (tok === SKIP) continue
            if (tok != null) return tok
            // No rule matched: the end of the input, or Mermaid's lexical error.
            if (p >= n) {
                done = true
                return BlockToken(BlockTok.END_INPUT, n, n, "")
            }
            done = true
            return BlockToken(BlockTok.ERROR, p, p, "")
        }
    }

    private fun emit(type: Int, end: Int, value: String = t.substring(p, end)): BlockToken {
        val tok = BlockToken(type, p, end, value)
        p = end
        return tok
    }

    private fun at(i: Int): Char = if (i < n) t[i] else '\u0000'

    private fun isSpace(i: Int): Boolean = i < n && CharClasses.isJsSpace(t[i])

    private fun isWord(i: Int): Boolean = i < n && CharClasses.isWord(t[i])

    private fun isDigit(i: Int): Boolean = i < n && CharClasses.isDigit(t[i])

    private fun spaces(from: Int): Int {
        var i = from
        while (isSpace(i)) i++
        return i
    }

    private fun digits(from: Int): Int {
        var i = from
        while (isDigit(i)) i++
        return i
    }

    private fun starts(word: String, i: Int = p): Boolean = MermaidSource.startsWith(t, word, i)

    /** [word] at [p], then `\b`: the word ends in a word character, so the next must not be one. */
    private fun keyword(word: String): Boolean = starts(word) && !isWord(p + word.length)

    // ---- INITIAL ----

    private fun initial(): BlockToken? {
        if (keyword("block-beta")) return emit(BlockTok.KEY, p + 10)
        if (starts("block:")) return emit(BlockTok.ID_BLOCK, p + 6)
        if (keyword("block")) return emit(BlockTok.KEY, p + 5)
        if (isSpace(p)) {
            p = spaces(p)
            return SKIP
        }
        if (starts("columns")) {
            val s = spaces(p + 7)
            if (s > p + 7) {
                if (starts("auto", s) && !isWord(s + 4)) return emit(BlockTok.COLUMNS, s + 4, "-1")
                val d = digits(s)
                if (d > s) return emit(BlockTok.COLUMNS, d, t.substring(s, d))
            }
        }
        if (at(p) == '"') {
            if (at(p + 1) == '`') {
                push(MD_STRING)
                p += 2
            } else {
                push(STRING)
                p += 1
            }
            return SKIP
        }
        if (starts("space")) {
            if (at(p + 5) == ':') {
                val d = digits(p + 6)
                if (d > p + 6) return emit(BlockTok.SPACE_BLOCK, d, t.substring(p + 6, d))
            }
            if (!isWord(p + 5)) return emit(BlockTok.SPACE_BLOCK, p + 5, "1")
        }
        if (keyword("default")) return emit(BlockTok.DEFAULT, p + 7)
        if (keyword("linkStyle")) return emit(BlockTok.LINKSTYLE, p + 9)
        if (keyword("interpolate")) return emit(BlockTok.INTERPOLATE, p + 11)
        if (starts("classDef")) {
            val s = spaces(p + 8)
            if (s > p + 8) {
                push(CLASSDEF)
                return emit(BlockTok.CLASSDEF, s)
            }
        }
        if (starts("class")) {
            val s = spaces(p + 5)
            if (s > p + 5) {
                push(CLASS)
                return emit(BlockTok.CLASS, s)
            }
        }
        if (starts("style")) {
            val s = spaces(p + 5)
            if (s > p + 5) {
                push(STYLE_STMNT)
                return emit(BlockTok.STYLE, s)
            }
        }
        if (starts("accTitle")) {
            val s = spaces(p + 8)
            if (at(s) == ':' && s < n) {
                push(ACC_TITLE)
                return emit(BlockTok.ACC_TITLE, spaces(s + 1))
            }
        }
        if (starts("accDescr")) {
            val s = spaces(p + 8)
            if (at(s) == ':' && s < n) {
                push(ACC_DESCR)
                return emit(BlockTok.ACC_DESCR, spaces(s + 1))
            }
            if (at(s) == '{' && s < n) {
                push(ACC_DESCR_MULTILINE)
                p = spaces(s + 1)
                return SKIP
            }
        }
        if (keyword("end")) return emit(BlockTok.END, spaces(p + 3))
        val open = nodeStart()
        if (open > 0) {
            push(NODE)
            return emit(BlockTok.NODE_DSTART, p + open)
        }
        if (starts("<[")) {
            push(BLOCK_ARROW)
            return emit(BlockTok.BLOCK_ARROW_START, p + 2)
        }
        var e = p
        while (e < n && !stopsId(t[e])) e++
        if (e > p) return emit(BlockTok.NODE_ID, e)
        if (p >= n) return emit(BlockTok.EOF, n, "")
        val link = linkEnd(p)
        if (link >= 0) return emit(BlockTok.LINK, link)
        val tilde = tildeLinkEnd(p)
        if (tilde >= 0) return emit(BlockTok.LINK, tilde)
        val startLink = startLinkEnd(p)
        if (startLink >= 0) {
            push(LLABEL)
            return emit(BlockTok.START_LINK, startLink)
        }
        if (at(p) == ':' && isDigit(p + 1)) return emit(BlockTok.SIZE, digits(p + 1), t.substring(p + 1, digits(p + 1)))
        return null
    }

    /** The length of the INITIAL rules' node start at [p] (`-)`, `(-`, `))`, `)`, `(((`, … `[`), or 0. */
    private fun nodeStart(): Int {
        val c = at(p)
        val d = at(p + 1)
        if (p >= n) return 0
        return when (c) {
            '-' -> if (d == ')') 2 else 0
            '(' -> when {
                d == '-' -> 2
                d == '(' && at(p + 2) == '(' -> 3
                d == '(' -> 2
                d == '[' -> 2
                else -> 1
            }
            ')' -> if (d == ')') 2 else 1
            '{' -> if (d == '{') 2 else 1
            '>' -> 1
            '[' -> when (d) {
                '[', '|', '(', '\\', '/' -> 2
                else -> 1
            }
            else -> 0
        }
    }

    /** NODE_ID's `[^\(\[\n\-\)\{\}\s\<\>:=]`: whether [c] ends an id. */
    private fun stopsId(c: Char): Boolean =
        c == '(' || c == '[' || c == '\n' || c == '-' || c == ')' || c == '{' || c == '}' || c == '<' || c == '>' ||
            c == ':' || c == '=' || CharClasses.isJsSpace(c)

    /**
     * The end of a whole link at [from] (with the white space around it), or -1: `\s*[xo<]?--+[-xo>]\s*`,
     * then `\s*[xo<]?==+[=xo>]\s*`, then `\s*[xo<]?-?\.+-[xo>]?\s*`.
     */
    private fun linkEnd(from: Int): Int {
        val s = spaces(from)
        val q = if (at(s) == 'x' || at(s) == 'o' || at(s) == '<') s + 1 else s
        if (s < n) {
            for (line in charArrayOf('-', '=')) {
                var k = q
                while (at(k) == line && k < n) k++
                val run = k - q
                if (run >= 2) {
                    val c = at(k)
                    if (k < n && (c == 'x' || c == 'o' || c == '>' || (line == '=' && c == '='))) return spaces(k + 1)
                    if (run >= 3) return spaces(k)
                }
            }
            var k = q
            if (at(k) == '-' && k < n) k++
            if (at(k) == '.' && k < n) {
                while (at(k) == '.' && k < n) k++
                if (at(k) == '-' && k < n) {
                    k++
                    val c = at(k)
                    if (k < n && (c == 'x' || c == 'o' || c == '>')) k++
                    return spaces(k)
                }
            }
        }
        return -1
    }

    /** `\s*~~[\~]+\s*` at [from], or -1. */
    private fun tildeLinkEnd(from: Int): Int {
        val s = spaces(from)
        var k = s
        while (at(k) == '~' && k < n) k++
        return if (k - s >= 3) spaces(k) else -1
    }

    /** A link before its label at [from]: `\s*[xo<]?--\s*`, `\s*[xo<]?==\s*`, `\s*[xo<]?-\.\s*`; or -1. */
    private fun startLinkEnd(from: Int): Int {
        val s = spaces(from)
        if (s >= n) return -1
        val q = if (at(s) == 'x' || at(s) == 'o' || at(s) == '<') s + 1 else s
        if (q + 1 < n || q + 1 == n) {
            val a = at(q)
            val b = at(q + 1)
            if (q + 1 < n && ((a == '-' && b == '-') || (a == '=' && b == '=') || (a == '-' && b == '.'))) return spaces(q + 2)
        }
        return -1
    }

    // ---- Strings ----

    private fun string(): BlockToken {
        if (at(p) == '"' && p < n) {
            pop()
            p++
            return SKIP
        }
        var e = p
        while (e < n && t[e] != '"') e++
        return emit(BlockTok.STR, e)
    }

    private fun mdString(): BlockToken? {
        if (at(p) != '`' && at(p) != '"' && p < n) {
            var e = p
            while (e < n && t[e] != '`' && t[e] != '"') e++
            return emit(BlockTok.MD_STR, e)
        }
        if (at(p) == '`' && at(p + 1) == '"' && p + 1 < n) {
            pop()
            p += 2
            return SKIP
        }
        return null
    }

    // ---- Shapes ----

    private fun node(): BlockToken? {
        if (p >= n) return null
        val c = at(p)
        val d = at(p + 1)
        val two = p + 1 < n
        val len = when (c) {
            '(' -> if (two && d == '(' && at(p + 2) == '(' && p + 2 < n) 3 else if (two && (d == '-' || d == '(')) 2 else 1
            ')' -> if (two && d == ')' && at(p + 2) == ')' && p + 2 < n) 3 else if (two && (d == ')' || d == ']')) 2 else 1
            '}' -> if (two && d == '}') 2 else 1
            '-' -> if (two && d == ')') 2 else 0
            ']' -> if (two && (d == ']' || d == ')' || d == '>')) 2 else 1
            '\\', '/' -> if (two && d == ']') 2 else 0
            '"' -> -1
            else -> 0
        }
        if (len == -1) {
            if (two && d == '`') {
                push(MD_STRING)
                p += 2
            } else {
                push(STRING)
                p += 1
            }
            return SKIP
        }
        if (len == 0) return null
        pop()
        return emit(BlockTok.NODE_DEND, p + len)
    }

    private fun blockArrow(): BlockToken? {
        if (p >= n) return null
        if (at(p) == '"') {
            if (at(p + 1) == '`' && p + 1 < n) {
                push(MD_STRING)
                p += 2
            } else {
                push(STRING)
                p += 1
            }
            return SKIP
        }
        if (at(p) == ']' && at(p + 1) == '>' && p + 1 < n) {
            val s = spaces(p + 2)
            if (at(s) == '(' && s < n) {
                push(ARROW_DIR)
                p = s + 1
                return SKIP
            }
        }
        return null
    }

    private fun arrowDir(): BlockToken? {
        if (p >= n) return null
        val q = if (at(p) == ',') p + 1 else p
        val s = spaces(q)
        for (dir in DIRECTIONS) {
            if (!starts(dir, s)) continue
            val e = spaces(s + dir.length)
            // yytext.replace(/^,\s*/, ''): a leading comma goes with the white space after it.
            val value = if (q > p) t.substring(s, e) else t.substring(p, e)
            return emit(BlockTok.DIR, e, value)
        }
        if (at(p) == ')') {
            pop()
            pop()
            return emit(BlockTok.BLOCK_ARROW_END, spaces(p + 1), "]>")
        }
        return null
    }

    private fun linkLabel(): BlockToken? {
        if (at(p) == '"' && p < n) {
            if (at(p + 1) == '`' && p + 1 < n) {
                push(MD_STRING)
                p += 2
                return SKIP
            }
            val tok = emit(BlockTok.LINK_LABEL, p + 1)
            push(STRING)
            return tok
        }
        val e = linkEnd(p)
        if (e >= 0) {
            pop()
            return emit(BlockTok.LINK, e)
        }
        return null
    }

    // ---- Statements that read to the end of the line ----

    private fun classDef(): BlockToken? {
        if (starts("DEFAULT")) {
            val s = spaces(p + 7)
            if (s > p + 7) {
                pop()
                push(CLASSDEF_ID)
                return emit(BlockTok.DEFAULT_CLASSDEF_ID, s)
            }
        }
        var w = p
        while (isWord(w)) w++
        if (w == p) return null
        val s = spaces(w)
        if (s == w) return null
        pop()
        push(CLASSDEF_ID)
        return emit(BlockTok.CLASSDEF_ID, s)
    }

    /** `(\w+)+((,\s*\w+)*)`, then the state [next]. */
    private fun idList(type: Int, next: Int): BlockToken? {
        var w = p
        while (isWord(w)) w++
        if (w == p) return null
        var e = w
        while (at(e) == ',' && e < n) {
            val s = spaces(e + 1)
            var k = s
            while (isWord(k)) k++
            if (k == s) break
            e = k
        }
        pop()
        push(next)
        return emit(type, e)
    }

    /** `[^\n]*`, which may be empty, then back to the state before. */
    private fun restOfLine(type: Int): BlockToken {
        val e = MermaidLexing.lineEnd(t, p)
        pop()
        return emit(type, e)
    }

    private fun accDescrBlock(): BlockToken {
        if (at(p) == '}' && p < n) {
            pop()
            p++
            return SKIP
        }
        return emit(BlockTok.ACC_DESCR_MULTILINE_VALUE, MermaidLexing.blockValueEnd(t, p))
    }

    companion object {
        private const val INITIAL = 0
        private const val STRING = 1
        private const val MD_STRING = 2
        private const val NODE = 3
        private const val BLOCK_ARROW = 4
        private const val ARROW_DIR = 5
        private const val LLABEL = 6
        private const val CLASSDEF = 7
        private const val CLASSDEF_ID = 8
        private const val CLASS = 9
        private const val CLASS_STYLE = 10
        private const val STYLE_STMNT = 11
        private const val STYLE_DEFINITION = 12
        private const val ACC_TITLE = 13
        private const val ACC_DESCR = 14
        private const val ACC_DESCR_MULTILINE = 15

        /** The block arrow's direction rules, in their order. */
        private val DIRECTIONS = arrayOf("right", "left", "x", "y", "up", "down")

        /** A rule matched and gave no token (white space, a state push). */
        private val SKIP = BlockToken(-1, 0, 0, "")
    }
}
