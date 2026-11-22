package com.makeramen.merfolk.core

/** Token types, named after the tokens in Mermaid's flow.jison where there is one. */
internal enum class Tok {
    EOF, ERROR,
    NEWLINE, SPACE, SEMI,

    // Header.
    GRAPH, DIR, NODIR, DIR_ERROR,

    // Tokens that make up a node id (Mermaid's idStringToken).
    NODE_STRING, NUM, MINUS, DOWN, DEFAULT, COMMA, COLON, AMP, BRKT, MULT, UNICODE_TEXT,

    // Links.
    LINK, START_LINK, EDGE_TEXT, LINK_ID,

    // Shapes and labels.
    SQS, SQE, PS, PE, STADIUMSTART, STADIUMEND, DIAMOND_START, DIAMOND_STOP, PIPE, TEXT, STR,
    MD_START, MD_STR,
    DOUBLECIRCLESTART, DOUBLECIRCLEEND, ELLIPSE_START, ELLIPSE_END, SUBROUTINESTART, SUBROUTINEEND,
    CYLINDERSTART, CYLINDEREND, TRAPSTART, INVTRAPSTART, TRAPEND, INVTRAPEND, VERTEX_WITH_PROPS_START,
    TAGSTART, TAGEND, UP, SEP, STYLE_SEPARATOR, SHAPE_DATA, SHAPE_DATA_TEXT, SHAPE_DATA_END,

    // Statement keywords and their values.
    STYLE, LINKSTYLE, INTERPOLATE, CLASSDEF, CLASS, HREF, CLICK, CALLBACK, CALLBACKNAME, CALLBACKARGS,
    SUBGRAPH, END, LINK_TARGET,
    ACC_TITLE, ACC_TITLE_VALUE, ACC_DESCR, ACC_DESCR_VALUE, ACC_DESCR_MULTILINE, ACC_DESCR_MULTILINE_VALUE,
    DIRECTION,
}

/** A token: its type and its `[start, end)` in the cleaned text. */
internal class Token(val type: Tok, val start: Int, val end: Int) {
    override fun toString(): String = "$type[$start,$end)"
}

/** Lexer states, as the `%x` start conditions in flow.jison. */
internal enum class LexState {
    INITIAL, DIR, TEXT, STRING, MD_STRING, EDGE_TEXT, THICK_EDGE_TEXT, DOTTED_EDGE_TEXT, ELLIPSE_TEXT,
    TRAP_TEXT, ACC_TITLE, ACC_DESCR, ACC_DESCR_MULTILINE, CLICK, CALLBACK_NAME, CALLBACK_ARGS,
    SHAPE_DATA, SHAPE_DATA_STR,
}

/**
 * A hand-written port of the lexer in Mermaid 12.2.0's flow.jison. Like jison, it tries the rules of
 * the current state in file order and takes the first that matches (not the longest), and keeps a
 * stack of states. Rule numbers in comments are the indices in jison's compiled rule list.
 *
 * Differences, all for syntax merfolk does not support yet: a few rules that return no token in jison
 * return one here so the parser can name the statement (`accDescr {`, `click`, `call`, `` "` ``);
 * the header's direction state reports anything it does not recognise as [Tok.DIR_ERROR]; and
 * `#name;` entity codes outside labels are an error, where Mermaid's entity encoding makes them one.
 *
 * Every call to [next] consumes at least one unit, changes state, or returns [Tok.EOF].
 *
 * [strict] is strict mode: edge label text follows Mermaid's rules exactly (see [edgeTextChar]).
 *
 * Port changes line by line to `FlowLexer.swift`.
 */
internal class FlowLexer(private val text: String, private val strict: Boolean = false) {
    private val n = text.length
    private var pos = 0
    private val stack = ArrayList<LexState>()
    private var graphSeen = false

    /** wsEnd[i]: the first index at or after i that is not JavaScript white space. */
    private val wsEnd = IntArray(n + 1)

    // Cache for the LINK_ID rule: the non-space run [linkIdRunStart, linkIdRunEnd) and its last usable '@'.
    private var linkIdRunStart = -1
    private var linkIdRunEnd = -1
    private var linkIdLastAt = -1

    // Cache for the direction rules: the line segment [dirSegStart, dirSegEnd) and, per rule, the
    // start of the last match in it and the token end (-1 if none).
    private val hasDirectionWord = MermaidSource.indexOf(text, "direction", 0) >= 0
    private var dirSegStart = -1
    private var dirSegEnd = -1
    private val dirLastStart = IntArray(5)
    private val dirTokenEnd = IntArray(5)

    /**
     * Which of rules 56–60 made the last [Tok.DIRECTION] token: an index into [DIRECTION_VALUES]. Read it
     * right after that token is lexed; the next one may change it.
     */
    var directionRule: Int = -1
        private set

    // Per state, the earliest position from which a text run is known to reach the end of the input.
    // A run from any later position in the same state reaches it too, so lenient recovery, which
    // re-lexes line after line, does not rescan the same long run each time.
    private val runToEndFrom = IntArray(LexState.values().size) { Int.MAX_VALUE }

    // Per state, the last run scanned, [lastRunStart, lastRunEnd). Every run stops at a character
    // that does not depend on where the run began, so a run from any position inside it ends at the
    // same place. Without this, a run that stops far ahead but short of the end (an unclosed edge
    // label before a quote) is rescanned from every line by lenient recovery: quadratic time.
    private val lastRunStart = IntArray(LexState.values().size) { -1 }
    private val lastRunEnd = IntArray(LexState.values().size) { -1 }

    init {
        wsEnd[n] = n
        var i = n - 1
        while (i >= 0) {
            wsEnd[i] = if (CharClasses.isJsSpace(text[i])) wsEnd[i + 1] else i
            i--
        }
    }

    val position: Int get() = pos

    fun state(): LexState = if (stack.isEmpty()) LexState.INITIAL else stack[stack.size - 1]

    /** Moves to [p] in the INITIAL state, for error recovery. */
    fun reset(p: Int) {
        pos = p
        stack.clear()
    }

    /** Number of states pushed above INITIAL. */
    val depth: Int get() = stack.size

    /**
     * The position and state stack, for [restore]. The rest of the lexer's state is caches, and
     * `graphSeen`, which turns on at the header and stays on.
     */
    fun snapshot(): IntArray {
        val s = IntArray(stack.size + 1)
        s[0] = pos
        for (i in stack.indices) s[i + 1] = stack[i].ordinal
        return s
    }

    fun restore(s: IntArray) {
        pos = s[0]
        stack.clear()
        val states = LexState.values()
        for (i in 1 until s.size) stack.add(states[s[i]])
    }

    private fun push(s: LexState) {
        stack.add(s)
    }

    /** jison's popState: popping INITIAL is a no-op. */
    private fun pop() {
        if (stack.isNotEmpty()) stack.removeAt(stack.size - 1)
    }

    fun next(): Token {
        var guard = 0
        while (true) {
            if (pos >= n) return Token(Tok.EOF, n, n)
            val before = pos
            val depth = stack.size
            val token = when (state()) {
                LexState.INITIAL -> lexInitial()
                LexState.DIR -> lexDir()
                LexState.TEXT -> lexText()
                LexState.STRING -> lexString()
                LexState.MD_STRING -> lexMdString()
                LexState.EDGE_TEXT -> lexEdgeText(LexState.EDGE_TEXT)
                LexState.THICK_EDGE_TEXT -> lexEdgeText(LexState.THICK_EDGE_TEXT)
                LexState.DOTTED_EDGE_TEXT -> lexEdgeText(LexState.DOTTED_EDGE_TEXT)
                LexState.ELLIPSE_TEXT -> lexEllipseText()
                LexState.TRAP_TEXT -> lexTrapText()
                LexState.ACC_TITLE -> lexLineValue(Tok.ACC_TITLE_VALUE)
                LexState.ACC_DESCR -> lexLineValue(Tok.ACC_DESCR_VALUE)
                LexState.ACC_DESCR_MULTILINE -> lexAccDescrMultiline()
                LexState.CLICK -> lexClick()
                LexState.CALLBACK_NAME -> lexCallbackName()
                LexState.CALLBACK_ARGS -> lexCallbackArgs()
                LexState.SHAPE_DATA -> lexShapeData()
                LexState.SHAPE_DATA_STR -> lexShapeDataStr()
            }
            if (token != null) {
                pos = token.end
                return token
            }
            // A rule that returns no token must have consumed text or changed state.
            if (pos == before && stack.size == depth) {
                guard++
                if (guard > 2) return error(before)
            }
        }
    }

    // ---- Helpers ----

    private fun at(i: Int): Char = if (i < n) text[i] else '\u0000'

    private fun starts(s: String, i: Int): Boolean = MermaidSource.startsWith(text, s, i)

    /** JavaScript `\b` after a word that ends at [i] with a word character. */
    private fun boundary(i: Int): Boolean = i >= n || !CharClasses.isWord(text[i])

    /** The end of a run in [state] from [p] if it is already known, else -1. */
    private fun knownRunEnd(state: LexState, p: Int): Int {
        val i = state.ordinal
        if (p >= runToEndFrom[i]) return n
        if (p >= lastRunStart[i] && p < lastRunEnd[i]) return lastRunEnd[i]
        return -1
    }

    private fun noteRun(state: LexState, p: Int, end: Int) {
        val i = state.ordinal
        if (end >= n && p < runToEndFrom[i]) runToEndFrom[i] = p
        if (end > p) {
            lastRunStart[i] = p
            lastRunEnd[i] = end
        }
    }

    private fun keyword(word: String, p: Int): Boolean = starts(word, p) && boundary(p + word.length)

    private fun tok(type: Tok, start: Int, end: Int): Token = Token(type, start, end)

    /** One code point that no rule matches. */
    private fun error(p: Int): Token {
        var end = p + 1
        if (Character.isHighSurrogate(text[p]) && end < n && Character.isLowSurrogate(text[end])) end++
        return Token(Tok.ERROR, p, end)
    }

    /** `#name;` at [p], which Mermaid's entity encoding turns into text no id rule accepts. Returns its end or -1. */
    private fun entityEnd(p: Int): Int {
        if (at(p) != '#') return -1
        var j = p + 1
        while (j < n && CharClasses.isWord(text[j])) j++
        if (j > p + 1 && j < n && text[j] == ';') return j + 1
        return -1
    }

    private fun isMarker(c: Char): Boolean = c == 'x' || c == 'o' || c == '<'

    /** Rule 70 `\s*[xo<]?--+[-xo>]\s*` at [p]: the end, or -1. */
    private fun solidLinkEnd(p: Int): Int {
        val a = wsEnd[p]
        if (isMarker(at(a))) {
            val e = solidLinkBody(a + 1)
            if (e >= 0) return wsEnd[e]
        }
        val e = solidLinkBody(a)
        return if (e >= 0) wsEnd[e] else -1
    }

    private fun solidLinkBody(q: Int): Int {
        var k = 0
        while (at(q + k) == '-') k++
        if (k >= 2) {
            val c = at(q + k)
            if (c == 'x' || c == 'o' || c == '>') return q + k + 1
        }
        if (k >= 3) return q + k
        return -1
    }

    /** Rule 73 `\s*[xo<]?==+[=xo>]\s*`. */
    private fun thickLinkEnd(p: Int): Int {
        val a = wsEnd[p]
        if (isMarker(at(a))) {
            val e = thickLinkBody(a + 1)
            if (e >= 0) return wsEnd[e]
        }
        val e = thickLinkBody(a)
        return if (e >= 0) wsEnd[e] else -1
    }

    private fun thickLinkBody(q: Int): Int {
        var k = 0
        while (at(q + k) == '=') k++
        if (k >= 2) {
            val c = at(q + k)
            if (c == 'x' || c == 'o' || c == '>') return q + k + 1
        }
        if (k >= 3) return q + k
        return -1
    }

    /** Rule 76 `\s*[xo<]?-?\.+-[xo>]?\s*`. */
    private fun dottedLinkEnd(p: Int): Int {
        val a = wsEnd[p]
        if (isMarker(at(a))) {
            val e = dottedLinkBody(a + 1)
            if (e >= 0) return wsEnd[e]
        }
        val e = dottedLinkBody(a)
        return if (e >= 0) wsEnd[e] else -1
    }

    private fun dottedLinkBody(q: Int): Int {
        var i = q
        if (at(i) == '-') i++
        if (at(i) != '.') return -1
        while (at(i) == '.') i++
        if (at(i) != '-') return -1
        i++
        val c = at(i)
        if (c == 'x' || c == 'o' || c == '>') i++
        return i
    }

    /** Rules 71, 74, 77: `\s*[xo<]?--\s*`, `\s*[xo<]?==\s*`, `\s*[xo<]?-\.\s*`. */
    private fun startLinkEnd(p: Int, body: String): Int {
        val a = wsEnd[p]
        if (isMarker(at(a)) && starts(body, a + 1)) return wsEnd[a + 1 + body.length]
        if (starts(body, a)) return wsEnd[a + body.length]
        return -1
    }

    /** Rule 79 `\s*~~~+\s*`. */
    private fun invisibleLinkEnd(p: Int): Int {
        val a = wsEnd[p]
        var k = 0
        while (at(a + k) == '~') k++
        return if (k >= 3) wsEnd[a + k] else -1
    }

    /** Rule 61 `[^\s"]+@(?=[^{"])`: the end of a LINK_ID at [p], or -1. */
    private fun linkIdEnd(p: Int): Int {
        if (!(p >= linkIdRunStart && p < linkIdRunEnd)) {
            var e = p
            var lastAt = -1
            while (e < n && !CharClasses.isJsSpace(text[e]) && text[e] != '"') {
                if (text[e] == '@' && e + 1 < n && text[e + 1] != '{' && text[e + 1] != '"') lastAt = e
                e++
            }
            linkIdRunStart = p
            linkIdRunEnd = e
            linkIdLastAt = lastAt
        }
        return if (linkIdLastAt > p) linkIdLastAt + 1 else -1
    }

    /** Rules 56–60 `.*direction\s+(TB|BT|RL|LR|TD)[^\n]*`: the end of a DIRECTION token at [p], or -1. */
    private fun directionEnd(p: Int): Int {
        if (!hasDirectionWord) return -1
        if (!(p >= dirSegStart && p < dirSegEnd)) {
            // The segment `.` can cover: up to the next line terminator.
            var e = p
            while (e < n && !CharClasses.isDotLineEnd(text[e])) e++
            dirSegStart = p
            dirSegEnd = e
            for (r in 0 until 5) {
                dirLastStart[r] = -1
                dirTokenEnd[r] = -1
            }
            var d = p
            while (d < e) {
                if (starts("direction", d)) {
                    val w = d + 9
                    val v = wsEnd[w]
                    if (v > w) {
                        for (r in 0 until 5) {
                            if (starts(DIRECTION_VALUES[r], v)) {
                                var end = v + 2
                                while (end < n && text[end] != '\n') end++
                                dirLastStart[r] = d
                                dirTokenEnd[r] = end
                            }
                        }
                    }
                }
                d++
            }
        }
        for (r in 0 until 5) {
            if (dirLastStart[r] >= p) {
                directionRule = r
                return dirTokenEnd[r]
            }
        }
        return -1
    }

    // ---- States ----

    private fun lexInitial(): Token? {
        val p = pos
        val c = text[p]
        val c1 = at(p + 1)

        // 0, 2, 4: accTitle: / accDescr: / accDescr {
        if (starts("accTitle", p)) {
            val q = wsEnd[p + 8]
            if (at(q) == ':') {
                push(LexState.ACC_TITLE)
                return tok(Tok.ACC_TITLE, p, wsEnd[q + 1])
            }
        }
        if (starts("accDescr", p)) {
            val q = wsEnd[p + 8]
            if (at(q) == ':') {
                push(LexState.ACC_DESCR)
                return tok(Tok.ACC_DESCR, p, wsEnd[q + 1])
            }
            if (at(q) == '{') {
                push(LexState.ACC_DESCR_MULTILINE)
                return tok(Tok.ACC_DESCR_MULTILINE, p, wsEnd[q + 1])
            }
        }
        // 7: @{
        if (c == '@' && c1 == '{') {
            push(LexState.SHAPE_DATA)
            return tok(Tok.SHAPE_DATA, p, p + 2)
        }
        // 13: call\s+
        if (starts("call", p) && p + 4 < n && CharClasses.isJsSpace(text[p + 4])) {
            push(LexState.CALLBACK_NAME)
            return tok(Tok.CALLBACK, p, wsEnd[p + 4])
        }
        // 21, 24: "` and "
        if (c == '"' && c1 == '`') {
            push(LexState.MD_STRING)
            return tok(Tok.MD_START, p, p + 2)
        }
        if (c == '"') {
            push(LexState.STRING)
            pos = p + 1
            return null
        }
        // 25–32: keywords.
        if (keyword("style", p)) return tok(Tok.STYLE, p, p + 5)
        if (keyword("default", p)) return tok(Tok.DEFAULT, p, p + 7)
        if (keyword("linkStyle", p)) return tok(Tok.LINKSTYLE, p, p + 9)
        if (keyword("interpolate", p)) return tok(Tok.INTERPOLATE, p, p + 11)
        if (keyword("classDef", p)) return tok(Tok.CLASSDEF, p, p + 8)
        if (keyword("class", p)) return tok(Tok.CLASS, p, p + 5)
        if (starts("href", p) && p + 4 < n && CharClasses.isJsSpace(text[p + 4])) return tok(Tok.HREF, p, p + 5)
        if (starts("click", p) && p + 5 < n && CharClasses.isJsSpace(text[p + 5])) {
            push(LexState.CLICK)
            return tok(Tok.CLICK, p, wsEnd[p + 5])
        }
        // 35–38: graph keywords. Only the first one starts the direction state.
        val graphLength = if (keyword("flowchart-elk", p) || keyword("swimlane-beta", p)) {
            13
        } else if (keyword("graph", p)) {
            5
        } else if (keyword("flowchart", p)) {
            9
        } else {
            0
        }
        if (graphLength > 0) {
            if (!graphSeen) {
                graphSeen = true
                push(LexState.DIR)
            }
            return tok(Tok.GRAPH, p, p + graphLength)
        }
        // 39–44
        if (keyword("subgraph", p)) return tok(Tok.SUBGRAPH, p, p + 8)
        if (keyword("end", p)) return tok(Tok.END, p, wsEnd[p + 3])
        if (keyword("_self", p)) return tok(Tok.LINK_TARGET, p, p + 5)
        if (keyword("_blank", p)) return tok(Tok.LINK_TARGET, p, p + 6)
        if (keyword("_parent", p)) return tok(Tok.LINK_TARGET, p, p + 7)
        if (keyword("_top", p)) return tok(Tok.LINK_TARGET, p, p + 4)
        // 56–60
        val dirEnd = directionEnd(p)
        if (dirEnd >= 0) return tok(Tok.DIRECTION, p, dirEnd)
        // 61
        val linkId = linkIdEnd(p)
        if (linkId >= 0) return tok(Tok.LINK_ID, p, linkId)
        // 62
        if (CharClasses.isDigit(c)) {
            var e = p + 1
            while (e < n && CharClasses.isDigit(text[e])) e++
            return tok(Tok.NUM, p, e)
        }
        // 63 (after Mermaid's entity encoding, `#name;` is no longer lexable here)
        if (c == '#') {
            val entity = entityEnd(p)
            if (entity >= 0) return tok(Tok.ERROR, p, entity)
            return tok(Tok.BRKT, p, p + 1)
        }
        // 64–69
        if (c == ':' && c1 == ':' && at(p + 2) == ':') return tok(Tok.STYLE_SEPARATOR, p, p + 3)
        if (c == ':') return tok(Tok.COLON, p, p + 1)
        if (c == '&') return tok(Tok.AMP, p, p + 1)
        if (c == ';') return tok(Tok.SEMI, p, p + 1)
        if (c == ',') return tok(Tok.COMMA, p, p + 1)
        if (c == '*') return tok(Tok.MULT, p, p + 1)
        // 70, 71: solid link and the start of a solid edge label.
        var e = solidLinkEnd(p)
        if (e >= 0) return tok(Tok.LINK, p, e)
        e = startLinkEnd(p, "--")
        if (e >= 0) {
            push(LexState.EDGE_TEXT)
            return tok(Tok.START_LINK, p, e)
        }
        // 73, 74: thick.
        e = thickLinkEnd(p)
        if (e >= 0) return tok(Tok.LINK, p, e)
        e = startLinkEnd(p, "==")
        if (e >= 0) {
            push(LexState.THICK_EDGE_TEXT)
            return tok(Tok.START_LINK, p, e)
        }
        // 76, 77: dotted.
        e = dottedLinkEnd(p)
        if (e >= 0) return tok(Tok.LINK, p, e)
        e = startLinkEnd(p, "-.")
        if (e >= 0) {
            push(LexState.DOTTED_EDGE_TEXT)
            return tok(Tok.START_LINK, p, e)
        }
        // 79: invisible link.
        e = invisibleLinkEnd(p)
        if (e >= 0) return tok(Tok.LINK, p, e)
        // 82–97: shape openers.
        val opener = opener(p, true)
        if (opener != null) return opener
        // 98–102
        if (c == '<') return tok(Tok.TAGSTART, p, p + 1)
        if (c == '^') return tok(Tok.UP, p, p + 1)
        if (c == '\\' && c1 == '|') return tok(Tok.SEP, p, p + 2)
        if (c == 'v' && boundary(p + 1)) return tok(Tok.DOWN, p, p + 1)
        // 106: NODE_STRING `([A-Za-z0-9!"#$%&'*+.`?\\_/]|-(?=[^>\-.])|=(?!=))+`
        var s = p
        while (s < n) {
            val ch = text[s]
            if (ch == '#' && entityEnd(s) >= 0) break
            if (CharClasses.isNodeStringChar(ch)) {
                s++
            } else if (ch == '-' && s + 1 < n && text[s + 1] != '>' && text[s + 1] != '-' && text[s + 1] != '.') {
                s++
            } else if (ch == '=' && at(s + 1) != '=') {
                s++
            } else {
                break
            }
        }
        if (s > p) return tok(Tok.NODE_STRING, p, s)
        // 107, 108
        if (c == '-') return tok(Tok.MINUS, p, p + 1)
        if (CharClasses.isUnicodeText(c)) return tok(Tok.UNICODE_TEXT, p, p + 1)
        // 110–116
        if (c == '|') {
            push(LexState.TEXT)
            return tok(Tok.PIPE, p, p + 1)
        }
        if (c == '(') {
            push(LexState.TEXT)
            return tok(Tok.PS, p, p + 1)
        }
        if (c == '[') {
            push(LexState.TEXT)
            return tok(Tok.SQS, p, p + 1)
        }
        if (c == '{') {
            push(LexState.TEXT)
            return tok(Tok.DIAMOND_START, p, p + 1)
        }
        // 119, 120
        if (c == '\n') {
            var q = p + 1
            while (q < n && text[q] == '\n') q++
            return tok(Tok.NEWLINE, p, q)
        }
        if (CharClasses.isJsSpace(c)) {
            var q = p + 1
            while (q < n && text[q] != '\n' && CharClasses.isJsSpace(text[q])) q++
            return tok(Tok.SPACE, p, q)
        }
        return error(p)
    }

    /**
     * The shape-opening rules that come before NODE_STRING in jison's order (82–97), shared by
     * several states. [initial] adds the INITIAL-only rules 87 `[|` and 88 `>`.
     */
    private fun opener(p: Int, initial: Boolean): Token? {
        val c = text[p]
        val c1 = at(p + 1)
        if (c == '(' && c1 == '-') {
            push(LexState.ELLIPSE_TEXT)
            return tok(Tok.ELLIPSE_START, p, p + 2)
        }
        if (c == '(' && c1 == '[') {
            push(LexState.TEXT)
            return tok(Tok.STADIUMSTART, p, p + 2)
        }
        if (c == '[' && c1 == '[') {
            push(LexState.TEXT)
            return tok(Tok.SUBROUTINESTART, p, p + 2)
        }
        if (initial && c == '[' && c1 == '|') return tok(Tok.VERTEX_WITH_PROPS_START, p, p + 2)
        if (initial && c == '>') {
            push(LexState.TEXT)
            return tok(Tok.TAGEND, p, p + 1)
        }
        if (c == '[' && c1 == '(') {
            push(LexState.TEXT)
            return tok(Tok.CYLINDERSTART, p, p + 2)
        }
        if (c == '(' && c1 == '(' && at(p + 2) == '(') {
            push(LexState.TEXT)
            return tok(Tok.DOUBLECIRCLESTART, p, p + 3)
        }
        if (c == '[' && c1 == '/') {
            push(LexState.TRAP_TEXT)
            return tok(Tok.TRAPSTART, p, p + 2)
        }
        if (c == '[' && c1 == '\\') {
            push(LexState.TRAP_TEXT)
            return tok(Tok.INVTRAPSTART, p, p + 2)
        }
        return null
    }

    /** Rules 110–116 in states other than INITIAL and TEXT: `|`, `(`, `[` and `{` each start a TEXT state. */
    private fun bracketOpener(p: Int): Token? {
        val c = text[p]
        val type = when (c) {
            '|' -> Tok.PIPE
            '(' -> Tok.PS
            '[' -> Tok.SQS
            '{' -> Tok.DIAMOND_START
            else -> return null
        }
        push(LexState.TEXT)
        return tok(type, p, p + 1)
    }

    private fun lexDir(): Token {
        val p = pos
        // 45: NODIR `(\r?\n)*\s*\n`: white space up to its last newline.
        val e = wsEnd[p]
        var lastNewline = -1
        var i = p
        while (i < e) {
            if (text[i] == '\n') lastNewline = i
            i++
        }
        if (lastNewline >= 0) {
            pop()
            return tok(Tok.NODIR, p, lastNewline + 1)
        }
        // 46–55: `\s*` then a direction.
        for (d in HEADER_DIRECTIONS) {
            if (starts(d, e) && boundary(e + 2)) {
                pop()
                return tok(Tok.DIR, p, e + 2)
            }
        }
        val c = at(e)
        if (c == '<' || c == '>' || c == '^' || (c == 'v' && boundary(e + 1))) {
            pop()
            return tok(Tok.DIR, p, e + 1)
        }
        // Anything else: report the word after the white space.
        pop()
        if (e >= n) return Token(Tok.DIR_ERROR, p, n)
        var end = e
        while (end < n && !CharClasses.isJsSpace(text[end])) end++
        return Token(Tok.DIR_ERROR, e, if (end > e) end else error(e).end)
    }

    private fun lexText(): Token? {
        val p = pos
        val c = text[p]
        val c1 = at(p + 1)
        if (c == '"' && c1 == '`') {
            push(LexState.MD_STRING)
            return tok(Tok.MD_START, p, p + 2)
        }
        if (c == '"') {
            push(LexState.STRING)
            pos = p + 1
            return null
        }
        val e = invisibleLinkEnd(p)
        if (e >= 0) return tok(Tok.LINK, p, e)
        if (c == '(' && c1 == '-') {
            push(LexState.ELLIPSE_TEXT)
            return tok(Tok.ELLIPSE_START, p, p + 2)
        }
        if (c == ']' && c1 == ')') {
            pop()
            return tok(Tok.STADIUMEND, p, p + 2)
        }
        if (c == '(' && c1 == '[') {
            push(LexState.TEXT)
            return tok(Tok.STADIUMSTART, p, p + 2)
        }
        if (c == ']' && c1 == ']') {
            pop()
            return tok(Tok.SUBROUTINEEND, p, p + 2)
        }
        if (c == '[' && c1 == '[') {
            push(LexState.TEXT)
            return tok(Tok.SUBROUTINESTART, p, p + 2)
        }
        if (c == ')' && c1 == ']') {
            pop()
            return tok(Tok.CYLINDEREND, p, p + 2)
        }
        if (c == '[' && c1 == '(') {
            push(LexState.TEXT)
            return tok(Tok.CYLINDERSTART, p, p + 2)
        }
        if (c == ')' && c1 == ')' && at(p + 2) == ')') {
            pop()
            return tok(Tok.DOUBLECIRCLEEND, p, p + 3)
        }
        if (c == '(' && c1 == '(' && at(p + 2) == '(') {
            push(LexState.TEXT)
            return tok(Tok.DOUBLECIRCLESTART, p, p + 3)
        }
        if (c == '[' && c1 == '/') {
            push(LexState.TRAP_TEXT)
            return tok(Tok.TRAPSTART, p, p + 2)
        }
        if (c == '[' && c1 == '\\') {
            push(LexState.TRAP_TEXT)
            return tok(Tok.INVTRAPSTART, p, p + 2)
        }
        when (c) {
            '|' -> {
                pop()
                return tok(Tok.PIPE, p, p + 1)
            }
            ')' -> {
                pop()
                return tok(Tok.PE, p, p + 1)
            }
            '(' -> {
                push(LexState.TEXT)
                return tok(Tok.PS, p, p + 1)
            }
            ']' -> {
                pop()
                return tok(Tok.SQE, p, p + 1)
            }
            '[' -> {
                push(LexState.TEXT)
                return tok(Tok.SQS, p, p + 1)
            }
            '}' -> {
                pop()
                return tok(Tok.DIAMOND_STOP, p, p + 1)
            }
            '{' -> {
                push(LexState.TEXT)
                return tok(Tok.DIAMOND_START, p, p + 1)
            }
        }
        // 117: TEXT `[^\[\]\(\)\{\}\|\"]+`
        var s = knownRunEnd(LexState.TEXT, p)
        if (s < 0) {
            s = p
            while (s < n && !isTextStop(text[s])) s++
            noteRun(LexState.TEXT, p, s)
        }
        return tok(Tok.TEXT, p, s)
    }

    private fun isTextStop(c: Char): Boolean =
        c == '[' || c == ']' || c == '(' || c == ')' || c == '{' || c == '}' || c == '|' || c == '"'

    private fun lexString(): Token? {
        val p = pos
        if (text[p] == '"') {
            if (at(p + 1) == '`') {
                push(LexState.MD_STRING)
                return tok(Tok.MD_START, p, p + 2)
            }
            pop()
            pos = p + 1
            return null
        }
        var s = knownRunEnd(LexState.STRING, p)
        if (s < 0) {
            s = p
            while (s < n && text[s] != '"') s++
            noteRun(LexState.STRING, p, s)
        }
        return tok(Tok.STR, p, s)
    }

    private fun lexMdString(): Token? {
        val p = pos
        val c = text[p]
        if (c == '`' && at(p + 1) == '"') {
            pop()
            pos = p + 2
            return null
        }
        if (c == '"' && at(p + 1) == '`') {
            push(LexState.MD_STRING)
            return tok(Tok.MD_START, p, p + 2)
        }
        if (c == '"') {
            push(LexState.STRING)
            pos = p + 1
            return null
        }
        if (c == '`') return error(p)
        var s = knownRunEnd(LexState.MD_STRING, p)
        if (s < 0) {
            s = p
            while (s < n && text[s] != '`' && text[s] != '"') s++
            noteRun(LexState.MD_STRING, p, s)
        }
        return tok(Tok.MD_STR, p, s)
    }

    /** Edge label text between `--` and `-->` (or the thick and dotted forms). Rules 21, 24, then the link, then one character at a time. */
    private fun lexEdgeText(state: LexState): Token? {
        val p = pos
        val c = text[p]
        if (c == '"' && at(p + 1) == '`') {
            push(LexState.MD_STRING)
            return tok(Tok.MD_START, p, p + 2)
        }
        if (c == '"') {
            push(LexState.STRING)
            pos = p + 1
            return null
        }
        val link = edgeTextLinkEnd(state, p)
        if (link >= 0) {
            pop()
            return tok(Tok.LINK, p, link)
        }
        // EDGE_TEXT is one character per token in jison; consecutive ones are merged here, stopping
        // wherever one of the earlier rules would match.
        var s = knownRunEnd(state, p)
        if (s < 0) {
            s = p
            while (s < n) {
                val ch = text[s]
                if (s > p && (ch == '"' || edgeTextLinkEnd(state, s) >= 0)) break
                if (!edgeTextChar(state, s)) break
                s++
            }
            noteRun(state, p, s)
        }
        if (s == p) return error(p)
        return tok(Tok.EDGE_TEXT, p, s)
    }

    private fun edgeTextLinkEnd(state: LexState, p: Int): Int = when (state) {
        LexState.THICK_EDGE_TEXT -> thickLinkEnd(p)
        LexState.DOTTED_EDGE_TEXT -> dottedLinkEnd(p)
        else -> solidLinkEnd(p)
    }

    /**
     * Rules 72, 75, 78. flow.jison writes them `[^-]|-(?!-)`, `[^=]|=(?!=)` and `[^\.]|\.(?!-)`, but
     * Mermaid 12.2.0's compiled lexer has `[^=]|=(?!)` and `[^\.]|\.(?!)`: an empty lookahead that
     * never matches, so no `=` is thick label text and no `.` is dotted label text (`A -. v1.2 .-> B`
     * is a lexical error). Strict mode keeps that. Lenient mode takes the rules as written, so an `=`
     * or `.` that does not start the closing link is text, and the parser warns (`MF2005`).
     */
    private fun edgeTextChar(state: LexState, s: Int): Boolean {
        val ch = text[s]
        return when (state) {
            LexState.THICK_EDGE_TEXT -> ch != '=' || (!strict && at(s + 1) != '=')
            LexState.DOTTED_EDGE_TEXT -> ch != '.' || (!strict && at(s + 1) != '-')
            else -> ch != '-' || at(s + 1) != '-'
        }
    }

    private fun lexEllipseText(): Token? {
        val p = pos
        val c = text[p]
        val c1 = at(p + 1)
        if (c == '"' && c1 == '`') {
            push(LexState.MD_STRING)
            return tok(Tok.MD_START, p, p + 2)
        }
        if (c == '"') {
            push(LexState.STRING)
            pos = p + 1
            return null
        }
        val e = invisibleLinkEnd(p)
        if (e >= 0) return tok(Tok.LINK, p, e)
        // 80: `[-/)][)]`
        if ((c == '-' || c == '/' || c == ')') && c1 == ')') {
            pop()
            return tok(Tok.ELLIPSE_END, p, p + 2)
        }
        // 81: one character other than brackets.
        if (c != '(' && c != ')' && c != '[' && c != ']' && c != '{' && c != '}') return tok(Tok.TEXT, p, p + 1)
        val opener = opener(p, false)
        if (opener != null) return opener
        return bracketOpener(p) ?: error(p)
    }

    private fun lexTrapText(): Token? {
        val p = pos
        val c = text[p]
        val c1 = at(p + 1)
        if (c == '"' && c1 == '`') {
            push(LexState.MD_STRING)
            return tok(Tok.MD_START, p, p + 2)
        }
        if (c == '"') {
            push(LexState.STRING)
            pos = p + 1
            return null
        }
        val e = invisibleLinkEnd(p)
        if (e >= 0) return tok(Tok.LINK, p, e)
        // 82–92 come before the trapezoid ends.
        if (c == '(' && (c1 == '-' || c1 == '[' || (c1 == '(' && at(p + 2) == '('))) return opener(p, false)
        if (c == '[' && (c1 == '[' || c1 == '(')) return opener(p, false)
        // 93: `[\\(?=\]][\]]`, 94: `/]`
        if ((c == '\\' || c == '(' || c == '?' || c == '=' || c == ']') && c1 == ']') {
            pop()
            return tok(Tok.TRAPEND, p, p + 2)
        }
        if (c == '/' && c1 == ']') {
            pop()
            return tok(Tok.INVTRAPEND, p, p + 2)
        }
        // 95: `/(?!])`, `\\(?!])` or a run of anything but `\[](){}/`.
        if (c == '/' || c == '\\') return tok(Tok.TEXT, p, p + 1)
        var s = knownRunEnd(LexState.TRAP_TEXT, p)
        if (s < 0) {
            s = p
            while (s < n && !isTrapStop(text[s])) s++
            noteRun(LexState.TRAP_TEXT, p, s)
        }
        if (s > p) return tok(Tok.TEXT, p, s)
        val opener = opener(p, false)
        if (opener != null) return opener
        return bracketOpener(p) ?: error(p)
    }

    private fun isTrapStop(c: Char): Boolean =
        c == '\\' || c == '[' || c == ']' || c == '(' || c == ')' || c == '{' || c == '}' || c == '/'

    /** Rules 1 and 3: the rest of the line, possibly empty. */
    private fun lexLineValue(type: Tok): Token {
        val p = pos
        var s = p
        while (s < n && text[s] != '\n') s++
        pop()
        return tok(type, p, s)
    }

    private fun lexAccDescrMultiline(): Token? {
        val p = pos
        if (text[p] == '}') {
            pop()
            pos = p + 1
            return null
        }
        var s = knownRunEnd(LexState.ACC_DESCR_MULTILINE, p)
        if (s < 0) {
            s = p
            while (s < n && text[s] != '}') s++
            noteRun(LexState.ACC_DESCR_MULTILINE, p, s)
        }
        return tok(Tok.ACC_DESCR_MULTILINE_VALUE, p, s)
    }

    private fun lexClick(): Token? {
        val p = pos
        val c = text[p]
        if (c == '"' && at(p + 1) == '`') {
            push(LexState.MD_STRING)
            return tok(Tok.MD_START, p, p + 2)
        }
        if (c == '"') {
            push(LexState.STRING)
            pos = p + 1
            return null
        }
        if (CharClasses.isJsSpace(c)) {
            pop()
            pos = p + 1
            return null
        }
        var s = p
        while (s < n && !CharClasses.isJsSpace(text[s])) s++
        return tok(Tok.CLICK, p, s)
    }

    private fun lexCallbackName(): Token? {
        val p = pos
        if (text[p] == '(') {
            val q = wsEnd[p + 1]
            if (at(q) == ')') {
                pop()
                pos = q + 1
                return null
            }
            pop()
            push(LexState.CALLBACK_ARGS)
            pos = p + 1
            return null
        }
        var s = knownRunEnd(LexState.CALLBACK_NAME, p)
        if (s < 0) {
            s = p
            while (s < n && text[s] != '(') s++
            noteRun(LexState.CALLBACK_NAME, p, s)
        }
        return tok(Tok.CALLBACKNAME, p, s)
    }

    private fun lexCallbackArgs(): Token? {
        val p = pos
        if (text[p] == ')') {
            pop()
            pos = p + 1
            return null
        }
        var s = knownRunEnd(LexState.CALLBACK_ARGS, p)
        if (s < 0) {
            s = p
            while (s < n && text[s] != ')') s++
            noteRun(LexState.CALLBACK_ARGS, p, s)
        }
        return tok(Tok.CALLBACKARGS, p, s)
    }

    // Shape data. `@{` is SHAPE_DATA; inside, jison's SHAPE_DATA tokens (a run of text, a `"`, string
    // content, a `"`) are SHAPE_DATA_TEXT here, and the `}` jison drops is SHAPE_DATA_END, so the
    // parser sees where the block ends.
    private fun lexShapeData(): Token? {
        val p = pos
        val c = text[p]
        if (c == '"') {
            push(LexState.SHAPE_DATA_STR)
            return tok(Tok.SHAPE_DATA_TEXT, p, p + 1)
        }
        if (c == '}') {
            pop()
            return tok(Tok.SHAPE_DATA_END, p, p + 1)
        }
        var s = knownRunEnd(LexState.SHAPE_DATA, p)
        if (s < 0) {
            s = p
            while (s < n && text[s] != '}' && text[s] != '^' && text[s] != '"') s++
            noteRun(LexState.SHAPE_DATA, p, s)
        }
        if (s > p) return tok(Tok.SHAPE_DATA_TEXT, p, s)
        return error(p)
    }

    private fun lexShapeDataStr(): Token {
        val p = pos
        if (text[p] == '"') {
            pop()
            return tok(Tok.SHAPE_DATA_TEXT, p, p + 1)
        }
        var s = knownRunEnd(LexState.SHAPE_DATA_STR, p)
        if (s < 0) {
            s = p
            while (s < n && text[s] != '"') s++
            noteRun(LexState.SHAPE_DATA_STR, p, s)
        }
        return tok(Tok.SHAPE_DATA_TEXT, p, s)
    }

    companion object {
        /** Rules 56–60 in order. */
        val DIRECTION_VALUES = arrayOf("TB", "BT", "RL", "LR", "TD")

        /** Rules 46–51 in order. */
        val HEADER_DIRECTIONS = arrayOf("LR", "RL", "TB", "BT", "TD", "BR")
    }
}
