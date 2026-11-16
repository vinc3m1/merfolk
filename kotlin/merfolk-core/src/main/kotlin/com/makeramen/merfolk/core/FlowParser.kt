package com.makeramen.merfolk.core

/**
 * The flowchart parser: Mermaid 12.2.0's flow.jison grammar for the milestone 1 subset, written as
 * plain loops over [FlowLexer]'s tokens. No recursion; each statement is parsed into a pending list
 * and applied only when the whole statement is good, so lenient mode can skip it cleanly.
 *
 * Supported: the `flowchart` / `graph` header with a direction; node ids; rectangle `[ ]`, round
 * `( )`, stadium `([ ])`, diamond `{ }` and circle `(( ))` nodes with plain or quoted labels; solid,
 * dotted and thick links with or without an arrow head, any length, with `|label|` or `-- label -->`
 * labels; chains; `;` and newlines; `%%` comments. Anything else is reported with an `MF2xxx` code.
 *
 * Port changes line by line to `FlowParser.swift`.
 */
internal class FlowParser(
    private val source: String,
    private val mode: ParseMode,
    private val limits: Limits,
    private val control: Control = Control(),
) {
    /** A node as one statement mentions it. Offsets are in the cleaned text. */
    private class VertexRef(val id: String, val label: String?, val shape: NodeShape?, val start: Int, val end: Int)

    /**
     * A link. An inline label (`-- text -->`) is kept as its range, [labelStart] to [labelEnd], and cleaned
     * only when the statement is applied: it can run over many lines to a link far ahead, and lenient
     * recovery meets it again on every one of them. [label] is the pipe label; [labelStart] is -1 without
     * an inline label. [labelQuoted] is true for an inline label in quotes.
     */
    private class LinkInfo(
        val stroke: EdgeStroke,
        val head: EdgeHead,
        val length: Int,
        val label: String?,
        val labelStart: Int,
        val labelEnd: Int,
        val labelQuoted: Boolean,
    )

    private class EdgeRef(val from: VertexRef, val to: VertexRef, val link: LinkInfo)

    private class NodeEntry(val id: String, var label: String, var shape: NodeShape, var start: Int, var end: Int)

    /** Mermaid's destructured link: type such as `arrow_point`, stroke such as `normal`. */
    private class MermaidLink(var type: String, var stroke: String, var length: Int)

    private class Failure(val code: DiagnosticCode, val message: String, val start: Int, val end: Int)

    /** Where a failed statement stood when it failed: its failure, the lexer and the peeked token. */
    private class FailedStatement(val failure: Failure, val lexer: IntArray, val peeked: Token?)

    /** A node of a failed statement: its id token, lexed with an empty lexer stack. */
    private class FailedNode(val statement: FailedStatement, val type: Tok, val end: Int)

    private val diagnostics = ArrayList<Diagnostic>()
    private val statements = ArrayList<StatementSpan>()
    private var src: FlowSource? = null
    private var text = ""
    private var lexer = FlowLexer("\n")
    private var virtualNewline = 0
    private var peeked: Token? = null

    /** Tokens lexed so far, and how many of them [control] has been charged for. */
    private var lexed = 0L
    private var charged = 0L

    private var direction = FlowDirection.TB
    private val nodes = ArrayList<NodeEntry>()
    private val nodeIndex = HashMap<String, Int>()
    private val edges = ArrayList<FlowEdge>()
    private val edgeCounts = HashMap<String, Int>()

    /** Parsing has ended: a strict-mode error, a limit, or a fatal error. */
    private var stopped = false

    /** The model is null: a strict-mode error or a fatal error. */
    private var rejected = false

    // The statement being parsed.
    private var statementStart = 0
    private val refs = ArrayList<VertexRef>()
    private val pendingEdges = ArrayList<EdgeRef>()
    private var failure: Failure? = null

    // Lenient recovery cuts a failed statement at its first line end and parses the next line. A
    // statement can run on over many lines (a link takes the line break after it), so a long chain
    // that fails at its end would be parsed again from every one of its lines: quadratic time. But a
    // statement that reaches a node where a failed statement had a node, with an empty lexer stack,
    // reads the same tokens from there on and fails the same way. So the parser remembers the nodes of
    // failed statements and, when it reaches one again, goes straight to that failure.
    private val nodeStarts = ArrayList<Token>()
    private val failedNodes = HashMap<Int, FailedNode>() // lookup only, never iterated

    fun parse(): ParseResult {
        if (source.length > limits.maxSourceLength) {
            val message = "The source is ${source.length} characters long; the limit is ${limits.maxSourceLength}"
            val range = plainRange(source, limits.maxSourceLength, source.length)
            diagnostics.add(Diagnostic(DiagnosticCode.SOURCE_TOO_LONG, Severity.ERROR, message, range))
            return ParseResult(null, diagnostics, statements)
        }
        val s = FlowSource(source)
        src = s
        text = s.text
        virtualNewline = s.virtualNewline
        lexer = FlowLexer(text, mode == ParseMode.STRICT)

        val fm = s.frontmatter
        if (fm != null) {
            problemAt(DiagnosticCode.UNSUPPORTED_SYNTAX, "Frontmatter is not supported yet", s.originalRange(fm[0], fm[1]))
        }
        for (d in s.directives) {
            if (stopped) break
            problemAt(DiagnosticCode.UNSUPPORTED_SYNTAX, "Directives (%%{ }%%) are not supported yet", s.originalRange(d[0], d[1]))
        }
        if (!stopped) parseHeader()
        while (!stopped) {
            // One check per statement loop step: the tokens lexed since the last check, plus one.
            if (!control.charge(lexed - charged + 1)) {
                stopForControl()
                break
            }
            charged = lexed
            val t = peek()
            if (t.type == Tok.EOF) break
            if (t.type == Tok.NEWLINE || t.type == Tok.SEMI || t.type == Tok.SPACE) {
                consume()
                continue
            }
            parseStatement()
        }

        var model: DiagramModel? = null
        if (!rejected) {
            val list = ArrayList<FlowNode>(nodes.size)
            for (e in nodes) list.add(FlowNode(e.id, "node:" + e.id, e.label, e.shape, range(e.start, e.end)))
            model = FlowchartModel(direction, list, ArrayList(edges))
        }
        return ParseResult(model, diagnostics, statements)
    }

    // ---- Tokens ----

    private fun peek(): Token {
        val t = peeked
        if (t != null) return t
        val next = lexer.next()
        lexed++
        peeked = next
        return next
    }

    private fun consume(): Token {
        val t = peek()
        peeked = null
        return t
    }

    private fun range(start: Int, end: Int): SourceRange {
        val s = src ?: return SourceRange(0, 0, 1, 1, 1, 1)
        return s.range(start, end)
    }

    private fun slice(start: Int, end: Int): String = text.substring(start, end)

    /** [end], moved back by one if it would cut a surrogate pair in [text] in half. */
    private fun codePointEnd(start: Int, end: Int): Int {
        if (end > start && end < text.length && Character.isHighSurrogate(text[end - 1]) && Character.isLowSurrogate(text[end])) {
            return end - 1
        }
        return end
    }

    // ---- Diagnostics ----

    /** A problem whose severity depends on the mode: an error that stops strict mode, or a lenient warning. */
    private fun problemAt(code: DiagnosticCode, message: String, at: SourceRange) {
        if (mode == ParseMode.STRICT) {
            diagnostics.add(Diagnostic(code, Severity.ERROR, message, at))
            stopped = true
            rejected = true
        } else {
            diagnostics.add(Diagnostic(code, Severity.WARNING, message, at))
        }
    }

    private fun problem(code: DiagnosticCode, message: String, start: Int, end: Int) {
        problemAt(code, message, range(start, end))
    }

    /** An error in either mode that ends parsing. [reject] also drops the model. */
    private fun fatal(code: DiagnosticCode, message: String, start: Int, end: Int, reject: Boolean) {
        diagnostics.add(Diagnostic(code, Severity.ERROR, message, range(start, end)))
        stopped = true
        if (reject) rejected = true
    }

    /** [control] said stop: an error in either mode, and no model (a cut-short model is never shown). */
    private fun stopForControl() {
        diagnostics.add(Merfolk.stopDiagnostic(control))
        stopped = true
        rejected = true
    }

    private fun fail(code: DiagnosticCode, message: String, start: Int, end: Int): Boolean {
        if (failure == null) failure = Failure(code, message, start, end)
        return false
    }

    private fun failToken(code: DiagnosticCode, message: String, t: Token): Boolean {
        val r = trimmed(t)
        return fail(code, message, r[0], r[1])
    }

    /** [t]'s range without surrounding white space (link tokens carry it), but never empty. */
    private fun trimmed(t: Token): IntArray {
        var s = t.start
        var e = t.end
        while (s < e && CharClasses.isJsSpace(text[s])) s++
        while (e > s && CharClasses.isJsSpace(text[e - 1])) e--
        if (s == e) {
            s = t.start
            e = if (t.end > t.start) t.start + 1 else t.end
        }
        return intArrayOf(s, e)
    }

    private fun describe(t: Token): String = when (t.type) {
        Tok.EOF -> "the end of the input"
        Tok.NEWLINE -> "a line break"
        Tok.SPACE -> "a space"
        Tok.TEXT, Tok.EDGE_TEXT -> "text"
        Tok.STR -> "a string"
        else -> {
            val r = trimmed(t)
            val end = codePointEnd(r[0], minOf(r[1], r[0] + 24))
            "'" + slice(r[0], end) + (if (end < r[1]) "…" else "") + "'"
        }
    }

    /** Fails on an unexpected token, choosing the most helpful code. [expected] completes "Expected …". */
    private fun failUnexpected(t: Token, expected: String): Boolean {
        when (t.type) {
            Tok.ERROR -> return failUnrecognized(t)
            Tok.MD_START -> return failToken(DiagnosticCode.UNSUPPORTED_SYNTAX, "Markdown strings are not supported yet", t)
            Tok.EOF -> if (lexer.state() != LexState.INITIAL) return failUnterminated(statementStart)
            else -> {}
        }
        return failToken(DiagnosticCode.UNEXPECTED_TOKEN, "Expected $expected, found ${describe(t)}", t)
    }

    private fun failUnrecognized(t: Token): Boolean {
        val snippet = slice(t.start, t.end)
        if (snippet.startsWith("#") && snippet.endsWith(";") && snippet.length > 2) {
            return failToken(DiagnosticCode.UNRECOGNIZED_TEXT, "Entity codes such as '$snippet' are only allowed in labels", t)
        }
        return failToken(DiagnosticCode.UNRECOGNIZED_TEXT, "Unrecognized text '$snippet'", t)
    }

    /** The input ended inside something that was opened at [openStart]. */
    private fun failUnterminated(openStart: Int): Boolean {
        val what = when (lexer.state()) {
            LexState.STRING -> "A string (\") is not closed"
            LexState.EDGE_TEXT, LexState.THICK_EDGE_TEXT, LexState.DOTTED_EDGE_TEXT -> "An edge label is not closed with a link such as '-->'"
            LexState.MD_STRING -> "A markdown string is not closed"
            else -> "A label is not closed"
        }
        return fail(DiagnosticCode.UNTERMINATED, "$what before the end of the input", openStart, text.length)
    }

    // ---- Header ----

    private fun parseHeader() {
        val graph = peek()
        if (!(FlowSource.startsWith(text, "graph", 0) || FlowSource.startsWith(text, "flowchart", 0)) || graph.type != Tok.GRAPH) {
            var end = 0
            while (end < text.length - 1 && text[end] != '\n') end++
            val first = if (end > 0) "found '" + slice(0, codePointEnd(0, minOf(end, 24))) + "'" else "the source is empty"
            fatal(DiagnosticCode.NOT_A_FLOWCHART, "Expected a 'flowchart' or 'graph' header; $first", 0, end, true)
            return
        }
        consume()
        val headerStart = graph.start
        if (slice(graph.start, graph.end) != "graph" && slice(graph.start, graph.end) != "flowchart") {
            problem(DiagnosticCode.UNSUPPORTED_SYNTAX, "'${slice(graph.start, graph.end)}' is not supported yet; it is read as 'flowchart'", graph.start, graph.end)
            if (stopped) return
        }
        val d = consume()
        if (d.type == Tok.NODIR) {
            direction = FlowDirection.TB
            val newline = text.indexOf('\n', d.start)
            addStatement(headerStart, newline + 1, StatementKind.HEADER, newline < virtualNewline)
            return
        }
        if (d.type != Tok.DIR) {
            problem(DiagnosticCode.INVALID_DIRECTION, "Unknown direction ${describe(d)}; use TB, TD, BT, LR or RL", d.start, d.end)
            if (stopped) return
            // Lenient: top to bottom, and skip the rest of the header line.
            direction = FlowDirection.TB
            val newline = text.indexOf('\n', d.start)
            lexer.reset(newline + 1)
            peeked = null
            addStatement(headerStart, newline + 1, StatementKind.HEADER, newline < virtualNewline)
            return
        }
        val value = jsTrim(slice(d.start, d.end))
        if (value == "BR") {
            problem(DiagnosticCode.UNSUPPORTED_SYNTAX, "Direction BR is not supported yet; using TB", d.end - 2, d.end)
            if (stopped) return
            direction = FlowDirection.TB
        } else {
            direction = headerDirection(value)
        }
        // FirstStmtSeparator: ';', a newline, or spaces then a newline.
        var sep = consume()
        var ok = sep.type == Tok.SEMI || sep.type == Tok.NEWLINE
        if (sep.type == Tok.SPACE) {
            sep = consume()
            ok = sep.type == Tok.NEWLINE
        }
        if (ok) {
            addStatement(headerStart, sep.start + 1, StatementKind.HEADER, sep.start < virtualNewline)
            return
        }
        // Lenient: the header ends at the direction and the offending token starts the next statement.
        failure = null
        failUnexpected(sep, "a line break or ';' after the header")
        val f = failure
        failure = null
        if (f != null) problem(f.code, f.message, f.start, f.end)
        if (stopped) return
        peeked = sep
        addStatement(headerStart, d.end, StatementKind.HEADER, true)
    }

    /** Mermaid's setDirection. */
    private fun headerDirection(value: String): FlowDirection = when {
        value.contains('<') -> FlowDirection.RL
        value.contains('^') -> FlowDirection.BT
        value.contains('>') -> FlowDirection.LR
        value == "v" -> FlowDirection.TB
        value == "LR" -> FlowDirection.LR
        value == "RL" -> FlowDirection.RL
        value == "BT" -> FlowDirection.BT
        else -> FlowDirection.TB
    }

    // ---- Statements ----

    private fun addStatement(start: Int, end: Int, kind: StatementKind, complete: Boolean) {
        statements.add(StatementSpan(range(start, end), kind, complete))
    }

    private fun parseStatement() {
        statementStart = trimmed(peek())[0]
        failure = null
        refs.clear()
        pendingEdges.clear()
        nodeStarts.clear()
        val sep = parseStatementBody()
        if (sep == null) {
            val f = failure
            if (f != null) {
                val failed = FailedStatement(f, lexer.snapshot(), peeked)
                for (t in nodeStarts) failedNodes[t.start] = FailedNode(failed, t.type, t.end)
            }
            recover()
            return
        }
        commit(sep)
    }

    /** Parses one statement and returns its separator, or null with [failure] set. */
    private fun parseStatementBody(): Token? {
        val t = peek()
        val unsupported = unsupportedStatement(t.type)
        if (unsupported != null) {
            failToken(DiagnosticCode.UNSUPPORTED_STATEMENT, "$unsupported not supported yet", t)
            return null
        }
        if (!parseVertexStatement()) return null
        return consume()
    }

    private fun unsupportedStatement(type: Tok): String? = when (type) {
        Tok.SUBGRAPH, Tok.END -> "Subgraphs are"
        Tok.STYLE -> "'style' statements are"
        Tok.LINKSTYLE -> "'linkStyle' statements are"
        Tok.CLASSDEF -> "'classDef' statements are"
        Tok.CLASS -> "'class' statements are"
        Tok.CLICK, Tok.CALLBACK -> "'click' statements are"
        Tok.ACC_TITLE, Tok.ACC_DESCR, Tok.ACC_DESCR_MULTILINE -> "Accessibility titles and descriptions are"
        Tok.DIRECTION -> "'direction' statements are"
        else -> null
    }

    private fun isSeparator(type: Tok): Boolean = type == Tok.NEWLINE || type == Tok.SEMI || type == Tok.EOF

    /** `vertex (link vertex)*`, then optional spaces; leaves the separator unconsumed. */
    private fun parseVertexStatement(): Boolean {
        var prev = parseVertex() ?: return false
        refs.add(prev)
        while (true) {
            val t = peek()
            if (isSeparator(t.type)) return true
            if (t.type == Tok.SPACE) {
                consume()
                val u = peek()
                if (isSeparator(u.type)) return true
                return failAfterVertex(u)
            }
            if (t.type == Tok.LINK || t.type == Tok.START_LINK) {
                val link = parseLink() ?: return false
                val next = parseVertex() ?: return false
                refs.add(next)
                pendingEdges.add(EdgeRef(prev, next, link))
                prev = next
                continue
            }
            return failAfterVertex(t)
        }
    }

    private fun failAfterVertex(t: Token): Boolean = when (t.type) {
        Tok.AMP -> failToken(DiagnosticCode.UNSUPPORTED_SYNTAX, "Node lists with '&' are not supported yet", t)
        Tok.STYLE_SEPARATOR -> failToken(DiagnosticCode.UNSUPPORTED_SYNTAX, "Classes with ':::' are not supported yet", t)
        Tok.SHAPE_DATA -> failToken(DiagnosticCode.UNSUPPORTED_SYNTAX, "Shape data '@{ }' is not supported yet", t)
        Tok.LINK_ID -> failToken(DiagnosticCode.UNSUPPORTED_EDGE, "Edge ids such as 'e1@' are not supported yet", t)
        else -> failUnexpected(t, "a link, ';' or a line break")
    }

    private fun isIdToken(type: Tok): Boolean = when (type) {
        Tok.NUM, Tok.NODE_STRING, Tok.DOWN, Tok.MINUS, Tok.DEFAULT, Tok.COMMA, Tok.COLON, Tok.AMP,
        Tok.BRKT, Tok.MULT, Tok.UNICODE_TEXT -> true
        else -> false
    }

    /** `idString` and an optional shape with its label. */
    private fun parseVertex(): VertexRef? {
        val t = peek()
        // Id tokens never change the lexer stack, so it was empty before this one too.
        if (isIdToken(t.type) && lexer.depth == 0) {
            val known = failedNodes[t.start]
            if (known != null && known.type == t.type && known.end == t.end) {
                failure = known.statement.failure
                lexer.restore(known.statement.lexer)
                peeked = known.statement.peeked
                return null
            }
            nodeStarts.add(t)
        }
        if (!isIdToken(t.type)) {
            if (t.type == Tok.LINK_ID) {
                // Mermaid lexes any run of text up to an '@' as an edge id, which cannot start a node.
                failToken(DiagnosticCode.UNEXPECTED_TOKEN, "Expected a node id, found ${describe(t)}; '@' outside quotes marks an edge id", t)
            } else if (unsupportedStatement(t.type) != null || t.type == Tok.GRAPH || t.type == Tok.LINK_TARGET ||
                t.type == Tok.HREF || t.type == Tok.INTERPOLATE
            ) {
                failToken(DiagnosticCode.UNEXPECTED_TOKEN, "${describe(t)} is a keyword and cannot be a node id", t)
            } else {
                failUnexpected(t, "a node id")
            }
            return null
        }
        val start = t.start
        var end = t.end
        consume()
        while (isIdToken(peek().type)) end = consume().end
        val id = slice(start, end)

        val open = peek()
        var shape: NodeShape
        var label: String
        when (open.type) {
            Tok.SQS -> {
                consume()
                label = parseLabel() ?: return null
                end = expect(Tok.SQE, open, "']'") ?: return null
                shape = NodeShape.RECTANGLE
            }
            Tok.PS -> {
                consume()
                if (peek().type == Tok.PS) {
                    consume()
                    label = parseLabel() ?: return null
                    expect(Tok.PE, open, "')'") ?: return null
                    end = expect(Tok.PE, open, "')'") ?: return null
                    shape = NodeShape.CIRCLE
                } else {
                    label = parseLabel() ?: return null
                    end = expect(Tok.PE, open, "')'") ?: return null
                    shape = NodeShape.ROUND
                }
            }
            Tok.STADIUMSTART -> {
                consume()
                label = parseLabel() ?: return null
                end = expect(Tok.STADIUMEND, open, "'])'") ?: return null
                shape = NodeShape.STADIUM
            }
            Tok.DIAMOND_START -> {
                consume()
                if (peek().type == Tok.DIAMOND_START) {
                    fail(DiagnosticCode.UNSUPPORTED_SHAPE, "Hexagon nodes {{ }} are not supported yet", open.start, peek().end)
                    return null
                }
                label = parseLabel() ?: return null
                end = expect(Tok.DIAMOND_STOP, open, "'}'") ?: return null
                shape = NodeShape.DIAMOND
            }
            else -> {
                val unsupported = unsupportedShape(open.type)
                if (unsupported != null) {
                    failToken(DiagnosticCode.UNSUPPORTED_SHAPE, "$unsupported not supported yet", open)
                    return null
                }
                return VertexRef(id, null, null, start, end)
            }
        }
        return VertexRef(id, label, shape, start, end)
    }

    private fun unsupportedShape(type: Tok): String? = when (type) {
        Tok.DOUBLECIRCLESTART -> "Double circle nodes ((( ))) are"
        Tok.ELLIPSE_START -> "Ellipse nodes (- -) are"
        Tok.SUBROUTINESTART -> "Subroutine nodes [[ ]] are"
        Tok.VERTEX_WITH_PROPS_START -> "Nodes with properties [| ] are"
        Tok.CYLINDERSTART -> "Cylinder nodes [( )] are"
        Tok.TAGEND -> "Asymmetric nodes > ] are"
        Tok.TRAPSTART, Tok.INVTRAPSTART -> "Trapezoid and parallelogram nodes are"
        else -> null
    }

    /** Label text: one TEXT or one STR token. */
    private fun parseLabel(): String? {
        val t = peek()
        if (t.type == Tok.TEXT || t.type == Tok.STR) {
            consume()
            return cleanLabel(slice(t.start, t.end))
        }
        failUnexpected(t, "label text")
        return null
    }

    /** Consumes a token of [type] and returns its end, or fails. */
    private fun expect(type: Tok, open: Token, what: String): Int? {
        val t = peek()
        if (t.type == type) {
            consume()
            return t.end
        }
        if (t.type == Tok.EOF) {
            failUnterminated(open.start)
            return null
        }
        failUnexpected(t, what)
        return null
    }

    /** A link with its optional label. The current token is LINK or START_LINK. */
    private fun parseLink(): LinkInfo? {
        val t = consume()
        var label: String? = null
        var labelStart = -1
        var labelEnd = -1
        var labelQuoted = false
        val info: MermaidLink
        val linkEnd: Int
        if (t.type == Tok.LINK) {
            linkEnd = t.end
            if (peek().type == Tok.PIPE) {
                val open = consume()
                label = parseLabel() ?: return null
                expect(Tok.PIPE, open, "'|'") ?: return null
                if (peek().type == Tok.SPACE) consume()
            }
            info = destructLink(slice(t.start, t.end), null)
        } else {
            labelQuoted = peek().type == Tok.STR
            val labelRange = parseEdgeLabel() ?: return null
            val close = peek()
            if (close.type != Tok.LINK) {
                if (close.type == Tok.EOF) {
                    failUnterminated(t.start)
                } else {
                    failUnexpected(close, "a link such as '-->' to end the edge label")
                }
                return null
            }
            consume()
            linkEnd = close.end
            labelStart = labelRange[0]
            labelEnd = labelRange[1]
            info = destructLink(slice(close.start, close.end), slice(t.start, t.end))
        }
        val unsupported = unsupportedLink(info)
        if (unsupported != null) {
            val r = trimmed(Token(Tok.LINK, t.start, linkEnd))
            fail(DiagnosticCode.UNSUPPORTED_EDGE, unsupported, r[0], r[1])
            return null
        }
        val stroke = if (info.stroke == "thick") EdgeStroke.THICK else if (info.stroke == "dotted") EdgeStroke.DOTTED else EdgeStroke.SOLID
        val head = if (info.type == "arrow_point") EdgeHead.ARROW else EdgeHead.NONE
        val length = if (info.length > 10) 10 else info.length
        val cleaned = label
        return LinkInfo(stroke, head, length, if (cleaned == null || cleaned.isEmpty()) null else cleaned, labelStart, labelEnd, labelQuoted)
    }

    /**
     * The text between `--` and `-->`: EDGE_TEXT tokens or one STR. Returns its `[start, end)`; it is
     * cleaned only when the statement is applied, because an edge label can run over many lines (to the
     * end of the input, or to a link far ahead), and lenient recovery meets it again on every one of them.
     */
    private fun parseEdgeLabel(): IntArray? {
        val t = peek()
        if (t.type == Tok.STR) {
            consume()
            return intArrayOf(t.start, t.end)
        }
        if (t.type == Tok.EDGE_TEXT) {
            val start = t.start
            var end = consume().end
            while (peek().type == Tok.EDGE_TEXT) end = consume().end
            return intArrayOf(start, end)
        }
        if (t.type == Tok.EOF) {
            failUnterminated(t.start)
            return null
        }
        failUnexpected(t, "edge label text")
        return null
    }

    private fun unsupportedLink(info: MermaidLink): String? {
        if (info.type == "INVALID") return "Edges whose two ends do not match are not supported yet"
        if (info.stroke == "invisible") return "Invisible links (~~~) are not supported yet"
        if (info.type == "arrow_cross" || info.type == "double_arrow_cross") return "Cross arrow heads (--x) are not supported yet"
        if (info.type == "arrow_circle" || info.type == "double_arrow_circle") return "Circle arrow heads (--o) are not supported yet"
        if (info.type == "double_arrow_point") return "Arrows at both ends (<-->) are not supported yet"
        return null
    }

    // ---- Mermaid's FlowDB.destructLink, ported as written ----

    private fun destructStartLink(raw: String): MermaidLink {
        var str = jsTrim(raw)
        var type = "arrow_open"
        if (str.isNotEmpty()) {
            when (str[0]) {
                '<' -> {
                    type = "arrow_point"
                    str = str.substring(1)
                }
                'x' -> {
                    type = "arrow_cross"
                    str = str.substring(1)
                }
                'o' -> {
                    type = "arrow_circle"
                    str = str.substring(1)
                }
            }
        }
        var stroke = "normal"
        if (str.contains('=')) stroke = "thick"
        if (str.contains('.')) stroke = "dotted"
        return MermaidLink(type, stroke, 0)
    }

    private fun destructEndLink(raw: String): MermaidLink {
        val str = jsTrim(raw)
        var line = if (str.isEmpty()) "" else str.substring(0, str.length - 1)
        var type = "arrow_open"
        val last = if (str.isEmpty()) ' ' else str[str.length - 1]
        when (last) {
            'x' -> {
                type = "arrow_cross"
                if (str.startsWith("x")) {
                    type = "double_$type"
                    line = line.substring(1)
                }
            }
            '>' -> {
                type = "arrow_point"
                if (str.startsWith("<")) {
                    type = "double_$type"
                    line = line.substring(1)
                }
            }
            'o' -> {
                type = "arrow_circle"
                if (str.startsWith("o")) {
                    type = "double_$type"
                    line = line.substring(1)
                }
            }
        }
        var stroke = "normal"
        var length = line.length - 1
        if (line.startsWith("=")) stroke = "thick"
        if (line.startsWith("~")) stroke = "invisible"
        var dots = 0
        for (c in line) {
            if (c == '.') dots++
        }
        if (dots > 0) {
            stroke = "dotted"
            length = dots
        }
        return MermaidLink(type, stroke, length)
    }

    private fun destructLink(end: String, start: String?): MermaidLink {
        val info = destructEndLink(end)
        if (start == null) return info
        val startInfo = destructStartLink(start)
        if (startInfo.stroke != info.stroke) return MermaidLink("INVALID", "INVALID", info.length)
        if (startInfo.type == "arrow_open") {
            startInfo.type = info.type
        } else {
            if (startInfo.type != info.type) return MermaidLink("INVALID", "INVALID", info.length)
            startInfo.type = "double_" + startInfo.type
        }
        if (startInfo.type == "double_arrow") startInfo.type = "double_arrow_point"
        startInfo.length = info.length
        return startInfo
    }

    // ---- Applying a statement ----

    private fun commit(sep: Token) {
        // Limits first, so a statement is applied whole or not at all.
        val seen = HashSet<String>()
        var count = nodes.size
        for (r in refs) {
            if (!nodeIndex.containsKey(r.id) && seen.add(r.id)) {
                count++
                if (count > limits.maxNodes) {
                    fatal(DiagnosticCode.TOO_MANY_NODES, "More than ${limits.maxNodes} nodes", r.start, r.end, mode == ParseMode.STRICT)
                    return
                }
            }
        }
        if (edges.size + pendingEdges.size > limits.maxEdges) {
            val e = pendingEdges[limits.maxEdges - edges.size]
            fatal(DiagnosticCode.TOO_MANY_EDGES, "More than ${limits.maxEdges} edges", e.from.start, e.to.end, mode == ParseMode.STRICT)
            return
        }
        for (r in refs) {
            val index = nodeIndex[r.id]
            val label = r.label
            val shape = r.shape
            if (index == null) {
                nodeIndex[r.id] = nodes.size
                nodes.add(NodeEntry(r.id, label ?: r.id, shape ?: NodeShape.RECTANGLE, r.start, r.end))
            } else if (label != null && shape != null) {
                val entry = nodes[index]
                entry.label = label
                entry.shape = shape
                entry.start = r.start
                entry.end = r.end
            }
        }
        for (e in pendingEdges) {
            val key = e.from.id + "\u0000" + e.to.id
            val n = edgeCounts[key] ?: 0
            edgeCounts[key] = n + 1
            val id = "edge:" + e.from.id + "->" + e.to.id + "#" + n
            if (e.link.labelStart >= 0 && !e.link.labelQuoted) warnIfMermaidRejects(e.link)
            val label = if (e.link.labelStart < 0) e.link.label else cleanLabel(slice(e.link.labelStart, e.link.labelEnd)).ifEmpty { null }
            edges.add(FlowEdge(id, e.from.id, e.to.id, e.link.stroke, e.link.head, e.link.length, label, range(e.from.start, e.to.end)))
        }
        val end = if (sep.type == Tok.EOF) sep.start else sep.start + 1
        val complete = sep.type != Tok.EOF && sep.start < virtualNewline
        addStatement(statementStart, end, StatementKind.GRAPH, complete)
    }

    /**
     * Lenient mode keeps a `.` in an unquoted dotted edge label and an `=` in a thick one, which
     * Mermaid 12.2.0 rejects (strict mode's lexer rejects them too), and warns at the first one.
     */
    private fun warnIfMermaidRejects(link: LinkInfo) {
        val c = when (link.stroke) {
            EdgeStroke.DOTTED -> '.'
            EdgeStroke.THICK -> '='
            EdgeStroke.SOLID -> return
        }
        for (i in link.labelStart until link.labelEnd) {
            if (text[i] != c) continue
            val kind = if (c == '.') "dotted" else "thick"
            val message = "Mermaid rejects '$c' in an unquoted $kind edge label; put the label in quotes"
            diagnostics.add(Diagnostic(DiagnosticCode.REJECTED_BY_MERMAID, Severity.WARNING, message, range(i, i + 1)))
            return
        }
    }

    // ---- Lenient recovery ----

    /**
     * Reports [failure]. Strict mode stops. Lenient mode skips to the next `;` or newline that the
     * lexer sees at the top level, except that a broken statement never runs past its first line
     * end: if one comes earlier (inside a label, string or edge label), the statement is cut there
     * and parsing resumes on the next line.
     */
    private fun recover() {
        val f = failure ?: return
        failure = null
        problem(f.code, f.message, f.start, f.end)
        if (stopped) return
        val newline = text.indexOf('\n', statementStart)
        while (true) {
            val t = consume()
            if (t.type == Tok.NEWLINE || t.type == Tok.SEMI) {
                addStatement(statementStart, t.start + 1, StatementKind.SKIPPED, t.start < virtualNewline)
                return
            }
            if (t.type == Tok.EOF || t.end > newline) {
                // The statement runs past its first line end: cut it there.
                lexer.reset(newline + 1)
                peeked = null
                addStatement(statementStart, newline + 1, StatementKind.SKIPPED, false)
                return
            }
        }
    }

    companion object {
        /** JavaScript's String.prototype.trim. */
        fun jsTrim(s: String): String {
            var start = 0
            var end = s.length
            while (start < end && CharClasses.isJsSpace(s[start])) start++
            while (end > start && CharClasses.isJsSpace(s[end - 1])) end--
            return s.substring(start, end)
        }

        /** Trims as Mermaid does, then turns `<br>`, `<br/>` and `<br />` (any case) into `\n`. */
        fun cleanLabel(raw: String): String {
            val s = jsTrim(raw)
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

        /** A range of original offsets without building a [FlowSource], for sources over the length limit. */
        fun plainRange(source: String, start: Int, end: Int): SourceRange {
            var line = 1
            var lineStart = 0
            var startLine = 1
            var startColumn = 1
            var i = 0
            while (true) {
                if (i == start) {
                    startLine = line
                    startColumn = i - lineStart + 1
                }
                if (i == end || i >= source.length) break
                val c = source[i]
                if (c == '\n' || (c == '\r' && !(i + 1 < source.length && source[i + 1] == '\n'))) {
                    line++
                    lineStart = i + 1
                }
                i++
            }
            return SourceRange(start, end, startLine, startColumn, line, end - lineStart + 1)
        }
    }
}
