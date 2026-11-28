package com.makeramen.merfolk.core

// The mindmap lexer and parser: internal. Port changes line by line to MindmapParser.swift.
//
// After Mermaid 12.2.0's mindmap.jison (diagrams/mindmap/parser/) and MindmapDB (mindmapDb.ts), and
// obsidianmd/pele@3a2f075 (1.13.0), src/diagrams/common/outline.ts, which reproduces that grammar's
// lexer and parser by hand. Mermaid: MIT License, Copyright (c) 2014 - 2022 Knut Sveidqvist; Pele:
// MIT License, Copyright (c) 2026 kepano; the full notices are in THIRD_PARTY_NOTICES.md. merfolk's
// changes: merfolk's diagnostics, statement spans, limits and lenient mode.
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
// KanbanParser.kt parses its tokens.

/** The mindmap's tokens, as Mermaid's lexer names them. */
internal object MindmapTok {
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
 * the end of the input: [MindmapLexer.INITIAL] unless the input ended inside brackets, a string or an icon.
 */
internal class MindmapTokens(val types: IntArray, val starts: IntArray, val ends: IntArray, val size: Int, val endState: Int)

internal class MindmapLexer(private val text: String, private val kanban: Boolean = false) {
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
     * A character no rule matches at [p], where Mermaid's lexer throws: an [MindmapTok.ERROR] token,
     * then lexing goes on at the next line break in the INITIAL state (for lenient mode; strict mode
     * stops at the first problem). Returns where to go on.
     */
    private fun error(p: Int): Int {
        put(MindmapTok.ERROR, p, p + 1)
        val nl = text.indexOf('\n', p + 1)
        return if (nl < 0) n else nl
    }

    fun tokenize(): MindmapTokens {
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
                        put(MindmapTok.SHAPE_DATA_START, p, p + 2)
                        p += 2
                        state = SHAPE_DATA
                    } else if (at(w) == '%'.code && at(w + 1) == '%'.code) {
                        // `\s*%%.*`
                        var e = w
                        while (e < n && !CharClasses.isDotLineEnd(text[e])) e++
                        put(MindmapTok.SPACELINE, p, e)
                        p = e
                    } else if (letters(p, keyword) && (p + keyword.length >= n || !CharClasses.isWord(text[p + keyword.length]))) {
                        put(MindmapTok.MINDMAP, p, p + keyword.length)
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
                            put(MindmapTok.SPACELINE, p, last + 1)
                            p = last + 1
                        } else if (c == '\n') {
                            put(MindmapTok.NL, p, p + 1)
                            p++
                        } else {
                            put(MindmapTok.SPACELIST, p, w)
                            p = w
                        }
                    } else if ((c == '-' && d == ')'.code) || (c == '(' && (d == '-'.code || d == '('.code)) ||
                        ((c == ')' || c == '{') && d == c.code)
                    ) {
                        put(MindmapTok.NODE_DSTART, p, p + 2)
                        p += 2
                        state = NODE
                    } else if (c == ')' || c == '(' || c == '[') {
                        put(MindmapTok.NODE_DSTART, p, p + 1)
                        p++
                        state = NODE
                    } else if (c != '{' && c != '}' && !(kanban && c == '@')) {
                        // `[^\(\[\n\)\{\}]+` (kanban: `[^\(\[\n\)\{\}@]+`)
                        var e = p
                        while (e < n && !isIdStop(text[e]) && !(kanban && text[e] == '@')) e++
                        put(MindmapTok.NODE_ID, p, e)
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
                        put(MindmapTok.NODE_DEND, p, e)
                        p = e
                        state = INITIAL
                    } else if (c == ']') {
                        put(MindmapTok.NODE_DEND, p, p + 1)
                        p++
                        state = INITIAL
                    } else if ((c == '}' && d == '}'.code) || (c == '-' && d == ')'.code)) {
                        put(MindmapTok.NODE_DEND, p, p + 2)
                        p += 2
                        state = INITIAL
                    } else if (c == '}') {
                        // `.+(?!\(\()`: a lone `}` takes the rest of its line.
                        val e = dotLine(p)
                        if (e < 0) {
                            p = error(p)
                            state = INITIAL
                        } else {
                            put(MindmapTok.NODE_DESCR, p, e)
                            p = e
                        }
                    } else {
                        // `[^\)\]\(\}]+`, line breaks included.
                        var e = p
                        while (e < n && text[e] != ')' && text[e] != ']' && text[e] != '(' && text[e] != '}') e++
                        put(MindmapTok.NODE_DESCR, p, e)
                        p = e
                    }
                }
                NSTR -> {
                    if (c == '"') {
                        p++
                        state = NODE
                    } else {
                        val e = upTo('"', p)
                        put(MindmapTok.NODE_DESCR, p, e)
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
                        put(MindmapTok.NODE_DESCR, p, e)
                        p = e
                    } else {
                        p = error(p)
                        state = INITIAL
                    }
                }
                CLASS -> {
                    val e = dotLine(p)
                    if (e >= 0) {
                        put(MindmapTok.CLASS, p, e)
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
                        put(MindmapTok.SHAPE_DATA, p, p + 1)
                        p++
                        state = SHAPE_DATA_STR
                    } else if (c == '}') {
                        put(MindmapTok.SHAPE_DATA_END, p, p + 1)
                        p++
                        state = INITIAL
                    } else if (c != '^') {
                        // `[^}^"]+`
                        var e = p
                        while (e < n && text[e] != '}' && text[e] != '^' && text[e] != '"') e++
                        put(MindmapTok.SHAPE_DATA, p, e)
                        p = e
                    } else {
                        p = error(p)
                        state = INITIAL
                    }
                }
                SHAPE_DATA_STR -> {
                    if (c == '"') {
                        put(MindmapTok.SHAPE_DATA, p, p + 1)
                        p++
                        state = SHAPE_DATA
                    } else {
                        val e = upTo('"', p)
                        put(MindmapTok.SHAPE_DATA_STR, p, e)
                        p = e
                    }
                }
                else -> { // ICON
                    if (c == ')') {
                        p++
                        state = INITIAL
                    } else {
                        val e = upTo(')', p)
                        put(MindmapTok.ICON, p, e)
                        p = e
                    }
                }
            }
        }
        // Jison's `<<EOF>>` rule is the INITIAL state's only: in another state the input just ends.
        if (state == INITIAL) put(MindmapTok.EOF, n, n)
        put(MindmapTok.END, n, n)
        return MindmapTokens(types, starts, ends, size, state)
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

/**
 * Parses a mindmap as Mermaid's grammar does and applies each statement as MindmapDB's addNode and
 * decorateNode do: a node's parent is the last node before it with a smaller level (the root has
 * level 0, the others their indentation less the root's); a node with none is a second root, which
 * Mermaid rejects; a decoration before any node is a TypeError in Mermaid.
 */
internal class MindmapParser(private val ctx: ParseContext) {
    private val text = ctx.text
    private lateinit var tokens: MindmapTokens

    // The database, as MindmapDB keeps it.
    private val nodes = ArrayList<MindmapNode>()
    private var baseLevel = 0

    // The chain of nodes that can still take children: strictly increasing levels (the "previous
    // smaller" stack, which finds the same parent as Mermaid's backward search).
    private val open = ArrayList<Int>()
    private val idCount = HashMap<String, Int>() // lookup only, never iterated
    private val elementIds = HashSet<String>() // lookup only, never iterated

    fun parse(): ParseResult {
        val section = MindmapConfigSection()
        val reader = ctx.readConfig(section)
        if (ctx.stopped) return ctx.result(null)
        tokens = MindmapLexer(text).tokenize()
        var i = header()
        while (!ctx.stopped) {
            if (!ctx.charge(1)) break
            val t = type(i)
            if (t == MindmapTok.END) {
                if (tokens.endState != MindmapLexer.INITIAL) problem(i, "")
                break
            }
            i = statement(i)
        }
        if (ctx.stopped && ctx.rejected) return ctx.result(null)
        return ctx.result(model(reader, section))
    }

    // ---- Tokens ----

    private fun type(i: Int): Int = if (i < tokens.size) tokens.types[i] else MindmapTok.END

    private fun start(i: Int): Int = if (i < tokens.size) tokens.starts[i] else text.length

    private fun end(i: Int): Int = if (i < tokens.size) tokens.ends[i] else text.length

    private fun tokenText(i: Int): String = text.substring(start(i), end(i))

    private fun isStop(t: Int): Boolean = t == MindmapTok.SPACELINE || t == MindmapTok.NL || t == MindmapTok.EOF

    private fun hasComment(i: Int): Boolean = text.indexOf("%%", start(i)) in start(i) until end(i)

    private fun describe(i: Int): String = when (type(i)) {
        MindmapTok.NL -> "a line break"
        MindmapTok.SPACELINE -> if (hasComment(i)) "a comment" else "a blank line"
        MindmapTok.EOF, MindmapTok.END -> "the end of the input"
        MindmapTok.SPACELIST -> "white space"
        else -> "'" + ctx.quote(tokenText(i)) + "'"
    }

    /** The stop (or the end) of the line token [i] is on: where lenient mode goes on after a problem. */
    private fun lineEndToken(i: Int): Int {
        var k = i
        while (true) {
            val t = type(k)
            if (t == MindmapTok.END || t == MindmapTok.EOF || t == MindmapTok.NL) return k
            // A SPACELINE with a line break in it; a comment alone runs to the line break that follows.
            if (t == MindmapTok.SPACELINE && text.indexOf('\n', start(k)) in start(k) until end(k)) return k
            k++
        }
    }

    /**
     * Reports what is wrong at token [i] ([message] for a token the grammar does not allow), as a
     * strict-mode error or a lenient warning.
     */
    private fun problem(i: Int, message: String) {
        val t = type(i)
        when {
            t == MindmapTok.ERROR -> {
                val s = start(i)
                ctx.problem(DiagnosticCode.UNRECOGNIZED_TEXT, "Unrecognized text '" + text.substring(s, s + 1) + "'", s, s + 1)
            }
            t == MindmapTok.END && tokens.endState != MindmapLexer.INITIAL -> {
                // The input ended in a state with no `<<EOF>>` rule: inside brackets, a string or an icon.
                val what = when (tokens.endState) {
                    MindmapLexer.NSTR -> "A quoted text is not closed with '\"'"
                    MindmapLexer.NSTR2 -> "A Markdown text is not closed with '`\"'"
                    MindmapLexer.ICON -> "An icon is not closed with ')'"
                    else -> "A node's text is not closed with a bracket"
                }
                var s = i - 1
                while (s > 0 && type(s) != MindmapTok.NODE_DSTART && type(s) != MindmapTok.NL && type(s) != MindmapTok.SPACELINE) s--
                val from = if (s >= 0 && type(s) == MindmapTok.NODE_DSTART) start(s) else if (s >= 0) end(s) else 0
                ctx.problem(DiagnosticCode.UNTERMINATED, what, from, maxOf(from, ctx.virtualNewline))
            }
            else -> ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, message, start(i), maxOf(end(i), start(i)))
        }
    }

    /**
     * After a problem at token [at] in the statement that starts at token [first]: in strict mode
     * parsing has stopped; in lenient mode the rest of the line is skipped and recorded as a skipped
     * statement. Returns the token to go on from.
     */
    private fun skip(first: Int, at: Int): Int {
        if (ctx.stopped) return tokens.size
        val e = lineEndToken(at)
        val t = type(e)
        if (t == MindmapTok.END) {
            ctx.addStatement(start(first), maxOf(start(first), ctx.virtualNewline), StatementKind.SKIPPED, false)
            return e
        }
        ctx.addStatement(start(first), separatorEnd(e, end(e)), StatementKind.SKIPPED, complete(e))
        return after(e)
    }

    /** Where a statement whose stop is token [i] ends: after the first line break of the stop. */
    private fun separatorEnd(i: Int, fallback: Int): Int {
        val s = start(i)
        val e = end(i)
        val nl = text.indexOf('\n', s)
        return if (nl in s until e) nl + 1 else fallback
    }

    /** Whether the source holds the line break of the stop at token [i] (not the appended one). */
    private fun complete(i: Int): Boolean {
        val t = type(i)
        if (t == MindmapTok.END || t == MindmapTok.EOF) return false
        val nl = text.indexOf('\n', start(i))
        return nl in start(i) until end(i) && nl < ctx.virtualNewline
    }

    // ---- Grammar ----

    /** `spaceLines? MINDMAP NL?`: the index of the first statement token. */
    private fun header(): Int {
        var i = 0
        if (type(0) == MindmapTok.SPACELINE) {
            i++
            while (type(i) == MindmapTok.SPACELINE || type(i) == MindmapTok.NL) i++
        }
        if (type(i) != MindmapTok.MINDMAP) {
            // Mermaid's detector takes `mindmapX`; its lexer does not.
            problem(i, "Expected 'mindmap', found ${describe(i)}")
            return skip(i, i)
        }
        val keyword = i
        i++
        if (type(i) == MindmapTok.NL) {
            ctx.addStatement(start(keyword), end(i), StatementKind.HEADER, start(i) < ctx.virtualNewline)
            return i + 1
        }
        ctx.addStatement(start(keyword), end(keyword), StatementKind.HEADER, false)
        return i
    }

    /**
     * One `statement stop`, then the stop's extra `NL` and `EOF` tokens: the index after them. The
     * statement is applied to the database once its stop has been read.
     */
    private fun statement(first: Int): Int {
        var i = first
        var level = 0
        val indented = type(i) == MindmapTok.SPACELIST
        if (indented) {
            level = end(i) - start(i)
            i++
        }
        val t = type(i)
        if (t == MindmapTok.NODE_ID || t == MindmapTok.NODE_DSTART) {
            val nodeStart = start(i)
            var id: String? = null
            if (t == MindmapTok.NODE_ID) {
                id = tokenText(i)
                i++
            }
            val descr: String
            var shape = MindmapShape.DEFAULT
            if (type(i) == MindmapTok.NODE_DSTART) {
                val opener = tokenText(i)
                i++
                if (type(i) != MindmapTok.NODE_DESCR) {
                    problem(i, "Expected the node's text after '$opener', found ${describe(i)}")
                    return skip(first, i)
                }
                descr = tokenText(i)
                i++
                if (type(i) != MindmapTok.NODE_DEND) {
                    problem(i, "Expected a closing bracket after the node's text, found ${describe(i)}")
                    return skip(first, i)
                }
                shape = shapeOf(opener, tokenText(i))
                i++
                if (!isStop(type(i))) {
                    problem(i, "Expected a line break after the node, found ${describe(i)}")
                    return skip(first, i)
                }
            } else {
                if (!isStop(type(i))) {
                    problem(i, "Expected a line break or a bracket after the node, found ${describe(i)}")
                    return skip(first, i)
                }
                descr = id ?: ""
            }
            val nodeEnd = end(i - 1)
            if (!addNode(level, id ?: descr, descr, shape, nodeStart, nodeEnd)) return skipStatement(first, i)
            return finish(first, i, StatementKind.DECLARATION)
        }
        if (t == MindmapTok.ICON || t == MindmapTok.CLASS) {
            val value = tokenText(i)
            i++
            if (!isStop(type(i))) {
                problem(i, "Expected a line break after the decoration, found ${describe(i)}")
                return skip(first, i)
            }
            if (nodes.isEmpty()) {
                val what = if (t == MindmapTok.ICON) "An icon" else "A class"
                ctx.problem(MindmapFamily.DECORATION_WITHOUT_NODE, "$what needs a node before it", start(first), end(i - 1))
                return skipStatement(first, i)
            }
            val last = nodes.size - 1
            val node = nodes[last]
            nodes[last] = if (t == MindmapTok.ICON) node.decorated(value, node.cssClass) else node.decorated(node.icon, value)
            return finish(first, i, StatementKind.STYLE)
        }
        if (indented) {
            // White space alone on a line (or before a comment).
            if (!isStop(t)) {
                problem(i, "Expected a node, found ${describe(i)}")
                return skip(first, i)
            }
            return after(i)
        }
        if (t == MindmapTok.SPACELINE) {
            // A blank line (or a comment) as a statement needs a stop after it: so Mermaid rejects a
            // blank line right after `mindmap`. Lenient mode goes on with the next statement.
            if (!isStop(type(i + 1))) {
                val afterHeader = i > 0 && (type(i - 1) == MindmapTok.MINDMAP || type(i - 1) == MindmapTok.NL)
                val what = if (hasComment(i)) "a comment" else "a blank line"
                val where = if (afterHeader) "right after 'mindmap'" else "before ${describe(i + 1)}"
                ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, "Mermaid does not allow $what $where", start(i), end(i))
                return if (ctx.stopped) tokens.size else i + 1
            }
            return after(i + 1)
        }
        problem(i, "Expected a node, found ${describe(i)}")
        return skip(first, i)
    }

    /** The statement from [first] ends with the stop [stop]: its span, and the index after its stop. */
    private fun finish(first: Int, stop: Int, kind: StatementKind): Int {
        ctx.addStatement(start(first), separatorEnd(stop, end(stop - 1)), kind, complete(stop))
        return after(stop)
    }

    /** A statement lenient mode leaves out after a database problem: skipped, and the index after its stop. */
    private fun skipStatement(first: Int, stop: Int): Int {
        if (ctx.stopped) return tokens.size
        ctx.addStatement(start(first), separatorEnd(stop, end(stop - 1)), StatementKind.SKIPPED, complete(stop))
        return after(stop)
    }

    /** After the stop [stop]: the `stop NL` and `stop EOF` tokens that extend it, then the next statement. */
    private fun after(stop: Int): Int {
        var i = stop + 1
        while (type(i) == MindmapTok.NL || type(i) == MindmapTok.EOF) i++
        return i
    }

    /** MindmapDB.getType: the shape of a node opened with [opener] and closed with [closer]. */
    private fun shapeOf(opener: String, closer: String): MindmapShape = when (opener) {
        "[" -> MindmapShape.RECT
        "(" -> if (closer == ")") MindmapShape.ROUNDED_RECT else MindmapShape.CLOUD
        "((" -> MindmapShape.CIRCLE
        ")" -> MindmapShape.CLOUD
        "))" -> MindmapShape.BANG
        "{{" -> MindmapShape.HEXAGON
        else -> MindmapShape.DEFAULT
    }

    /**
     * MindmapDB.addNode: false (and a problem) when the node has no parent (a second root), or a limit
     * stops the parse.
     */
    private fun addNode(rawLevel: Int, id: String, descr: String, shape: MindmapShape, nodeStart: Int, nodeEnd: Int): Boolean {
        val isRoot = nodes.isEmpty()
        val level = if (isRoot) 0 else rawLevel - baseLevel
        var depth = open.size
        while (depth > 0 && nodes[open[depth - 1]].level >= level) depth--
        val parent = if (depth > 0) open[depth - 1] else -1
        if (!isRoot && parent < 0) {
            ctx.problem(
                MindmapFamily.SECOND_ROOT,
                "A mindmap has one root: '${ctx.quote(MindmapFamily.oneLine(descr))}' is not indented more than the root",
                nodeStart, nodeEnd,
            )
            return false
        }
        if (ctx.overLimit(nodes.size, ctx.limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "nodes", nodeStart, nodeEnd)) return false
        if (!isRoot && ctx.overLimit(nodes.size - 1, ctx.limits.maxEdges, DiagnosticCode.TOO_MANY_EDGES, "edges", nodeStart, nodeEnd)) return false
        if (isRoot) baseLevel = rawLevel
        // `node:<id>`, then `#2`, `#3`, … for a repeat; an id may itself end in `#<n>` (`a#2`), so the
        // counter is raised past element ids earlier nodes have, and each id is unique.
        var seen = (idCount[id] ?: 0) + 1
        var elementId = if (seen == 1) "node:$id" else "node:$id#$seen"
        while (!elementIds.add(elementId)) {
            seen++
            elementId = "node:$id#$seen"
        }
        idCount[id] = seen
        val drawn = MarkdownLabel.parse(MermaidLexing.breakLines(MermaidLexing.jsTrim(descr)), ctx.control)
        val index = nodes.size
        nodes.add(
            MindmapNode(
                index, id, elementId, descr, drawn.text, drawn.spans, shape, level, if (parent < 0) null else parent, null,
                null, null, ctx.range(nodeStart, nodeEnd),
            ),
        )
        while (open.size > depth) open.removeAt(open.size - 1)
        open.add(index)
        return true
    }

    private fun model(reader: ConfigReader?, section: MindmapConfigSection): MindmapModel {
        // MindmapDB.assignSections: the root's children by index mod 11 and their subtrees with them,
        // or each node's depth less one, mod 11.
        val byDepth = section.colorByDepth
        val depth = IntArray(nodes.size)
        val childCount = IntArray(nodes.size)
        val sections = IntArray(nodes.size)
        for (k in nodes.indices) {
            val p = nodes[k].parent ?: continue
            depth[k] = depth[p] + 1
            sections[k] = when {
                byDepth -> (depth[k] - 1) % 11
                p == 0 -> childCount[0] % 11
                else -> sections[p]
            }
            childCount[p]++
        }
        val out = ArrayList<MindmapNode>(nodes.size)
        for (k in nodes.indices) out.add(nodes[k].withSection(if (k == 0) null else sections[k]))
        return MindmapModel(
            out, reader?.title, reader?.themeVariables() ?: emptyList(), section.maxNodeWidth ?: MindmapModel.DEFAULT_MAX_NODE_WIDTH,
            byDepth,
        )
    }
}
