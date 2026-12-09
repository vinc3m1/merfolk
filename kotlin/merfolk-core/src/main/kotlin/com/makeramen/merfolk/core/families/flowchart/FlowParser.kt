package com.makeramen.merfolk.core

/**
 * The flowchart parser: Mermaid 12.2.0's flow.jison grammar for the milestone 1 subset, written as
 * plain loops over [FlowLexer]'s tokens. No recursion; each statement is parsed into a pending list
 * and applied only when the whole statement is good, so lenient mode can skip it cleanly.
 *
 * Supported: the `flowchart` / `graph` header with a direction; node ids; rectangle `[ ]`, round
 * `( )`, stadium `([ ])`, diamond `{ }` and circle `(( ))` nodes with plain or quoted labels; solid,
 * dotted, thick and invisible links with no mark, an arrow, a cross or a circle at the end or the same
 * mark at both ends, any length, with `|label|` or `-- label -->` labels and edge ids (`e1@-->`);
 * edge data (`e1@{ animate: true }`); node lists (`A & B --> C & D`); chains; `;` and newlines; `%%`
 * comments; `subgraph` … `end` blocks, nested, and `direction` statements; Markdown string labels;
 * `classDef`, `class`, `:::`, `style`, `linkStyle`, `click`, `accTitle` and `accDescr` statements;
 * frontmatter and `%%{init}%%` directives ([ConfigReader]). Anything else is reported with an `MF2xxx` code.
 *
 * Subgraphs follow Mermaid's FlowDB.addSubGraph. The `subgraph` line, each statement inside and the
 * `end` are statements of their own here (Mermaid's grammar makes the whole block one statement), so
 * lenient mode skips a bad line inside a block alone. A block collects the ids its own statements
 * mention, and a nested block's id; at its `end` it claims those not claimed by a cluster before
 * (so an inner block, which closes first, wins, and a node listed in two separate blocks stays in the
 * first) and becomes a cluster, or adds to the cluster with the same id. An id that a cluster claims
 * and that is (or later becomes) a cluster puts that cluster inside it.
 *
 * Port changes line by line to `FlowParser.swift`.
 */
internal class FlowParser(
    private val source: String,
    private val mode: ParseMode,
    private val limits: Limits,
    private val control: Control = Control(),
    /** The source already preprocessed by [Families.parse], or null to preprocess it here. */
    private val prepared: MermaidSource? = null,
    /**
     * False when no Mermaid detector matched the source ([Families.parse] sends it here anyway): a
     * missing header is then an unknown diagram type, not a malformed flowchart header.
     */
    private val detected: Boolean = true,
) : ProblemSink {
    /**
     * A node as one statement mentions it. Offsets are in the cleaned text. [markdown] is a Markdown
     * label's source (then [label] is the text as drawn, styled by [spans]); [styleClass] is a `:::` class.
     */
    private class VertexRef(
        val id: String,
        val label: String?,
        val shape: NodeShape?,
        val start: Int,
        val end: Int,
        /** What shape data after the node sets (`A@{ … }`), or null without any. */
        val data: ShapeFields? = null,
        val markdown: String? = null,
        val spans: List<TextSpan> = emptyList(),
        val styleClass: String? = null,
        /** Edge data, when the id is an edge's (`e1@{ … }`): Mermaid makes no node for it. */
        val edgeData: PendingEdgeData? = null,
    )

    /**
     * A link. An inline label (`-- text -->`) is kept as its range, [labelStart] to [labelEnd], and cleaned
     * only when the statement is applied: it can run over many lines to a link far ahead, and lenient
     * recovery meets it again on every one of them. [label] is the pipe label; [labelStart] is -1 without
     * an inline label. [labelQuoted] is true for an inline label in quotes; [markdown] for a Markdown
     * label (pipe or inline), whose source [label] or the range holds. [userId] is the id written
     * before the link (`e1@-->` gives `e1`), or null.
     */
    private class LinkInfo(
        val stroke: EdgeStroke,
        val head: EdgeHead,
        val startHead: EdgeHead,
        val length: Int,
        val label: String?,
        val labelStart: Int,
        val labelEnd: Int,
        val labelQuoted: Boolean,
        val userId: String?,
        val markdown: Boolean = false,
    )

    /**
     * An edge a statement makes, worked out before anything is applied. [from] and [to] index `refs`;
     * [count] is how many edges from the same node to the same node came before it; [mermaidId] is
     * Mermaid's id for it ([userId], or `L_` + from + `_` + to + `_` + Mermaid's counter).
     */
    private class PlannedEdge(val from: Int, val to: Int, val link: LinkInfo, val count: Int, val mermaidId: String, val userId: String?)

    /** Edge data (`e1@{ … }`) for edge [edge], to apply when its statement is. */
    private class PendingEdgeData(val edge: Int, val data: EdgeData.Parsed)

    private class NodeEntry(val id: String, var label: String, var shape: NodeShape, var start: Int, var end: Int) {
        // A Markdown label's source (shape data's labels are Markdown unless labelType says not) and its runs.
        var markdown: String? = null
        var spans: List<TextSpan> = emptyList()
        val classes = ArrayList<String>()
        val styles = ArrayList<String>()
        var link: String? = null
        var linkTarget: String? = null
        var callback: String? = null
        var callbackArgs: List<String> = emptyList()
        var clicked = false

        // Set by shape data (FlowDB.addVertex keeps each until a later block replaces it).
        var icon: String? = null
        var image: String? = null
        var form: String? = null
        var pos: String? = null
        var constraint: String? = null
        var assetWidth: Double? = null
        var assetHeight: Double? = null

        fun asset(): NodeAsset? {
            if (icon == null && image == null && form == null && pos == null && constraint == null && assetWidth == null && assetHeight == null) {
                return null
            }
            return NodeAsset(icon, image, form, pos, constraint, assetWidth, assetHeight)
        }
    }

    /** Mermaid's destructured link: type such as `arrow_point`, stroke such as `normal`. */
    private class MermaidLink(var type: String, var stroke: String, var length: Int)

    private class Failure(val code: DiagnosticCode, val message: String, val start: Int, val end: Int)

    /** Where a failed statement stood when it failed: its failure, the lexer and the peeked token. */
    private class FailedStatement(val failure: Failure, val lexer: IntArray, val peeked: Token?)

    /** A node of a failed statement: its id token, lexed with an empty lexer stack. */
    private class FailedNode(val statement: FailedStatement, val type: Tok, val end: Int)

    /**
     * An open `subgraph` block. [explicitId] is null when Mermaid makes the id up (`subGraph` + n, known
     * only at `end`). [name] is the id or title, for messages. A [skipped] block (its `subgraph` line
     * was bad, lenient mode) makes no cluster: at its `end` its ids go to the enclosing block.
     */
    private class Block(
        val explicitId: String?,
        val title: String,
        val name: String,
        val start: Int,
        val headerEnd: Int,
        val skipped: Boolean,
        val markdown: String? = null,
        val spans: List<TextSpan> = emptyList(),
    ) {
        /** The ids its statements mention and its nested blocks' ids, in order, each once. */
        val members = ArrayList<String>()
        private val memberSet = HashSet<String>() // lookup only, never iterated
        var direction: FlowDirection? = null

        fun add(id: String) {
            if (memberSet.add(id)) members.add(id)
        }
    }

    /**
     * A cluster: [members] are the ids it claimed, in order. [parent] is an index into `clusters` or -1;
     * [height] is how many levels its subtree has (1 with no child clusters). [start] to [end] is its
     * first block, `subgraph` to the end of `end`.
     */
    private class ClusterEntry(val id: String, val title: String, val direction: FlowDirection?, val start: Int, val end: Int) {
        val members = ArrayList<String>()
        var parent = -1
        var height = 1
        var markdown: String? = null
        var spans: List<TextSpan> = emptyList()

        /** The classes given to the subgraph itself (Mermaid's `subGraph.classes`). */
        val classes = ArrayList<String>()
    }

    private val diagnostics = ArrayList<Diagnostic>()
    private val statements = ArrayList<StatementSpan>()
    private var src: MermaidSource? = null
    private var text = ""
    private var lexer = FlowLexer("\n")
    private var virtualNewline = 0
    private var textCharge = TextCharge("")
    private var peeked: Token? = null

    /** Tokens lexed so far, and how many of them [control] has been charged for. */
    private var lexed = 0L
    private var charged = 0L

    private var direction = FlowDirection.TB
    private val nodes = ArrayList<NodeEntry>()
    private val nodeIndex = HashMap<String, Int>()
    private val edges = ArrayList<FlowEdge>()
    private val edgeCounts = HashMap<String, Int>()

    // Mermaid's id of each edge (`e1`, or `L_A_B_0`) to the first edge that has it: edge data
    // (`e1@{ … }`) and `class` go to that edge, and Mermaid makes no node for an id an edge has.
    private val edgeIds = HashMap<String, Int>() // lookup only, never iterated

    // Styles, classes and clicks (Mermaid's FlowDB): per edge, its classes, `linkStyle` declarations and
    // curve (`interpolate`, which edge data's `curve` sets too); the class definitions in order;
    // `linkStyle default`; tooltips by id; accessibility; and what the frontmatter and directives say.
    private val edgeClasses = ArrayList<ArrayList<String>>()
    private val edgeStyles = ArrayList<List<String>>()
    private val edgeInterpolate = ArrayList<String?>()
    private val classDefIds = ArrayList<String>()
    private val classDefStyles = ArrayList<ChunkedList>()
    private val classDefTextStyles = ArrayList<ChunkedList>()
    private val classDefIndex = HashMap<String, Int>() // lookup only, never iterated
    private var defaultEdgeStyles: List<String> = emptyList()
    private var defaultInterpolate: String? = null
    private val tooltips = HashMap<String, String>() // lookup only, never iterated
    private var accTitle: String? = null
    private var accDescr: String? = null
    private var title: String? = null
    private var config = FlowConfig.DEFAULT

    // Subgraphs: the open blocks (innermost last), how many of them are not skipped, the clusters in
    // the order they closed, and which cluster claimed each id. subCount is Mermaid's: every closed
    // block counts, so `subGraph` + subCount is the next made-up id.
    private val blocks = ArrayList<Block>()
    private var openDepth = 0
    private val clusters = ArrayList<ClusterEntry>()
    private val clusterIndex = HashMap<String, Int>() // lookup only, never iterated
    private val owner = HashMap<String, Int>() // lookup only, never iterated
    private var subCount = 0

    /** Parsing has ended: a strict-mode error, a limit, or a fatal error. */
    private var stopped = false

    /** The model is null: a strict-mode error or a fatal error. */
    private var rejected = false

    // The statement being parsed.
    private var statementStart = 0

    // A vertex statement: its vertices in order, split into Mermaid's `node` groups (`A & B` is one
    // group of two) by groupStarts, and the link between each group and the next.
    private val refs = ArrayList<VertexRef>()
    private val groupStarts = ArrayList<Int>()
    private val pendingLinks = ArrayList<LinkInfo>()

    private var failure: Failure? = null
    private var pendingKind = StatementKind.GRAPH

    // A `subgraph` line being parsed: its id (null for a made-up one), title (the Markdown source for a
    // Markdown title), and where its header ends.
    private var pendingId: String? = null
    private var pendingTitle = ""
    private var pendingTitleMarkdown: String? = null
    private var pendingHeaderEnd = 0

    // A `direction` statement being parsed.
    private var pendingDirection = FlowDirection.TB

    // A `style`, `classDef`, `class`, `linkStyle`, `click` or accessibility statement being parsed.
    private var pendingStyle: StyleStatement? = null

    // The Markdown source of the label parseLabel last read, or null for plain text.
    private var labelMarkdown: String? = null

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
            diagnostics.add(ParseContext.sourceTooLongDiagnostic(source, limits.maxSourceLength))
            return ParseResult(null, diagnostics, statements)
        }
        val s = prepared ?: MermaidSource(source)
        src = s
        text = s.text
        virtualNewline = s.virtualNewline
        lexer = FlowLexer(text, mode == ParseMode.STRICT)
        textCharge = TextCharge(text)

        readConfig(s)
        if (!stopped) parseHeader()
        while (!stopped) {
            // One check per statement loop step: the tokens lexed since the last check, plus one, and
            // the text read (ParseContext.step).
            if (!control.charge(lexed - charged + 1 + textCharge.through(lexer.position))) {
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
        if (!stopped) reportUnclosedBlocks()
        // The text no step reached first (ParseContext.result).
        if (!stopped && !control.charge(textCharge.through(text.length))) stopForControl()

        var model: DiagramModel? = null
        if (!rejected) model = buildModel()
        return ParseResult(model, diagnostics, statements)
    }

    /**
     * The model. A node whose id is a cluster's is left out: Mermaid draws the cluster in its place, and
     * edges to that id go to the cluster. A cluster's children are the ids it claimed that are nodes, or
     * clusters whose parent it is (a link left out by [SUBGRAPH_CYCLE][DiagnosticCode.SUBGRAPH_CYCLE] is not).
     */
    private fun buildModel(): FlowchartModel {
        val list = ArrayList<FlowNode>(nodes.size)
        for (e in nodes) {
            if (clusterIndex.containsKey(e.id)) continue
            val o = owner[e.id]
            val click = if (e.clicked && (e.link != null || e.callback != null)) FlowClick(e.link, e.linkTarget, e.callback, e.callbackArgs) else null
            list.add(
                FlowNode(
                    e.id, "node:" + e.id, e.label, e.shape, range(e.start, e.end), if (o == null) null else clusters[o].id,
                    ArrayList(e.classes), ArrayList(e.styles), e.markdown, e.spans, click, tooltips[e.id], e.asset(),
                ),
            )
        }
        val edgeList = ArrayList<FlowEdge>(edges.size)
        for (i in edges.indices) {
            val e = edges[i]
            if (edgeClasses[i].isEmpty() && edgeStyles[i].isEmpty() && edgeInterpolate[i] == null) {
                edgeList.add(e)
            } else {
                edgeList.add(
                    FlowEdge(
                        e.elementId, e.from, e.to, e.stroke, e.head, e.length, e.label, e.range,
                        e.mermaidId, e.startHead, e.userId, e.animate, e.animation,
                        ArrayList(edgeClasses[i]), edgeStyles[i], edgeInterpolate[i], e.labelMarkdown, e.labelSpans,
                    ),
                )
            }
        }
        val clusterList = ArrayList<FlowCluster>(clusters.size)
        for (i in clusters.indices) {
            val c = clusters[i]
            val children = ArrayList<String>(c.members.size)
            for (m in c.members) {
                val mi = clusterIndex[m]
                if (mi == null) {
                    children.add("node:$m")
                } else if (clusters[mi].parent == i) {
                    children.add("cluster:$m")
                }
            }
            val parent = if (c.parent < 0) null else clusters[c.parent].id
            // Mermaid draws a subgraph with the classes and styles of the node with its id, if there is one.
            val ni = nodeIndex[c.id]
            val classes = if (ni == null) ArrayList(c.classes) else ArrayList(nodes[ni].classes)
            val styles = if (ni == null) emptyList() else ArrayList(nodes[ni].styles)
            clusterList.add(
                FlowCluster(
                    c.id, "cluster:" + c.id, c.title, parent, c.direction, children, range(c.start, c.end),
                    classes, styles, c.markdown, c.spans,
                ),
            )
        }
        val defs = ArrayList<FlowClassDef>(classDefIds.size)
        // The lists themselves, not copies: a class named thousands of times holds millions of declarations.
        for (i in classDefIds.indices) defs.add(FlowClassDef(classDefIds[i], classDefStyles[i], classDefTextStyles[i]))
        return FlowchartModel(
            direction, list, edgeList, clusterList, defs, defaultEdgeStyles, defaultInterpolate, accTitle, accDescr, title, config,
        )
    }

    /** The input ended inside blocks: one problem for each (outermost first) whose `subgraph` line was good. */
    private fun reportUnclosedBlocks() {
        for (b in blocks) {
            if (b.skipped) continue
            problem(DiagnosticCode.UNTERMINATED, "Subgraph '${quote(b.name)}' is not closed with 'end' before the end of the input", b.start, text.length)
            if (stopped) return
        }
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

    override val isStopped: Boolean
        get() = stopped

    override fun report(diagnostic: Diagnostic) {
        diagnostics.add(diagnostic)
    }

    /** A problem whose severity depends on the mode: an error that stops strict mode, or a lenient warning. */
    override fun problemAt(code: DiagnosticCode, message: String, at: SourceRange) {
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

    /** Charges [units] to [control] (the configuration's reading, [SourceConfig]); false, the parse stopped, when it says stop. */
    override fun charge(units: Long): Boolean {
        if (control.charge(units)) return true
        stopForControl()
        return false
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

    /** [s] cut at 24 UTF-16 units (not inside a surrogate pair), with `…` when cut, for messages. */
    private fun quote(s: String): String {
        if (s.length <= 24) return s
        var end = 24
        if (Character.isHighSurrogate(s[end - 1]) && Character.isLowSurrogate(s[end])) end--
        return s.substring(0, end) + "…"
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
            LexState.SHAPE_DATA -> "Shape data is not closed with '}'"
            LexState.SHAPE_DATA_STR -> "A string (\") in shape data is not closed"
            LexState.CALLBACK_NAME, LexState.CALLBACK_ARGS -> "A click callback is not closed with ')'"
            LexState.ACC_DESCR_MULTILINE -> "An accessibility description is not closed with '}'"
            else -> "A label is not closed"
        }
        return fail(DiagnosticCode.UNTERMINATED, "$what before the end of the input", openStart, text.length)
    }

    // ---- Header ----

    /**
     * `MF1001`'s message for a source without a flowchart header, [found] being its first line (cut at
     * 24 UTF-16 units) or null when it is empty. With no Mermaid detector matched it is an unknown
     * diagram type; a source Mermaid reads as a flowchart (`graphs TD`) has a malformed header.
     */
    private fun headerMessage(found: String?): String = when {
        detected && found != null -> "Expected a 'flowchart' or 'graph' header; found '$found'"
        detected -> "Expected a 'flowchart' or 'graph' header; the source is empty"
        found != null -> "Unknown diagram type; a diagram starts with its type, such as 'flowchart' or 'sequenceDiagram'; found '$found'"
        else -> "The source is empty; a diagram starts with its type, such as 'flowchart' or 'sequenceDiagram'"
    }

    private fun parseHeader() {
        val graph = peek()
        if (!(MermaidSource.startsWith(text, "graph", 0) || MermaidSource.startsWith(text, "flowchart", 0)) || graph.type != Tok.GRAPH) {
            var end = 0
            while (end < text.length - 1 && text[end] != '\n') end++
            val found = if (end > 0) slice(0, codePointEnd(0, minOf(end, 24))) else null
            fatal(DiagnosticCode.UNKNOWN_DIAGRAM_TYPE, headerMessage(found), 0, end, true)
            return
        }
        consume()
        val headerStart = graph.start
        if (slice(graph.start, graph.end) == "flowchart-elk") {
            // Mermaid's `layout: elk`, asked for by the header: read as `flowchart`, laid out as every
            // flowchart is, with the note the `layout` key gets (ELK's licence keeps it out of merfolk).
            report(
                Diagnostic(
                    DiagnosticCode.IGNORED_CONFIG, Severity.INFO,
                    "The 'flowchart-elk' header is read as 'flowchart': merfolk lays out every flowchart itself",
                    range(graph.start, graph.end),
                ),
            )
        } else if (slice(graph.start, graph.end) != "graph" && slice(graph.start, graph.end) != "flowchart") {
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
        val value = MermaidLexing.jsTrim(slice(d.start, d.end))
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
        groupStarts.clear()
        pendingLinks.clear()
        nodeStarts.clear()
        val sep = parseStatementBody()
        if (sep == null && pendingKind == StatementKind.END) {
            // A stray `end`: its token took the white space after it, newlines too, so the usual
            // recovery would think it runs past its line. Skip just the `end`.
            val f = failure ?: return
            failure = null
            problem(f.code, f.message, f.start, f.end)
            if (!stopped) addStatement(statementStart, endSpanEnd(statementStart), StatementKind.SKIPPED, statementStart + 3 < virtualNewline)
            return
        }
        if (sep == null) {
            val f = failure
            if (f != null) {
                val failed = FailedStatement(f, lexer.snapshot(), peeked)
                for (t in nodeStarts) failedNodes[t.start] = FailedNode(failed, t.type, t.end)
            }
            recover()
            // A bad `subgraph` line still opens a block, so its `end` closes it and not an outer one.
            if (pendingKind == StatementKind.SUBGRAPH && !stopped) {
                blocks.add(Block(null, "", "", statementStart, statementStart + 8, true))
            }
            return
        }
        when (pendingKind) {
            StatementKind.SUBGRAPH -> commitSubgraph(sep)
            StatementKind.END -> commitEnd(sep)
            StatementKind.DIRECTION -> commitDirection(sep)
            StatementKind.STYLE, StatementKind.CLICK, StatementKind.ACCESSIBILITY -> commitStyleStatement(sep)
            else -> commit(sep)
        }
    }

    /**
     * Parses one statement and sets [pendingKind]. Returns its separator (for `end` and `direction`,
     * which need none, the statement's token), or null with [failure] set.
     */
    private fun parseStatementBody(): Token? {
        val t = peek()
        when (t.type) {
            Tok.SUBGRAPH -> {
                pendingKind = StatementKind.SUBGRAPH
                return parseSubgraphHeader()
            }
            Tok.END -> {
                pendingKind = StatementKind.END
                consume()
                if (blocks.isEmpty()) {
                    failToken(DiagnosticCode.UNEXPECTED_TOKEN, "'end' has no subgraph to close", t)
                    return null
                }
                return t
            }
            Tok.DIRECTION -> {
                pendingKind = StatementKind.DIRECTION
                // Rules 56–60 are TB, BT, RL, LR, TD; TD is stored as TB.
                pendingDirection = when (lexer.directionRule) {
                    1 -> FlowDirection.BT
                    2 -> FlowDirection.RL
                    3 -> FlowDirection.LR
                    else -> FlowDirection.TB
                }
                return consume()
            }
            Tok.STYLE, Tok.CLASSDEF, Tok.CLASS, Tok.LINKSTYLE -> {
                pendingKind = StatementKind.STYLE
                return parseStyleStatement()
            }
            Tok.CLICK -> {
                pendingKind = StatementKind.CLICK
                return parseClickStatement()
            }
            Tok.ACC_TITLE, Tok.ACC_DESCR, Tok.ACC_DESCR_MULTILINE -> {
                pendingKind = StatementKind.ACCESSIBILITY
                return parseAccessibilityStatement()
            }
            else -> pendingKind = StatementKind.GRAPH
        }
        if (!parseVertexStatement()) return null
        return consume()
    }

    /** Mermaid's textNoTagsToken: what a subgraph id or title without brackets is made of. */
    private fun isTextNoTagsToken(type: Tok): Boolean = when (type) {
        Tok.NUM, Tok.NODE_STRING, Tok.SPACE, Tok.MINUS, Tok.AMP, Tok.UNICODE_TEXT, Tok.COLON, Tok.MULT, Tok.BRKT,
        Tok.STYLE, Tok.LINKSTYLE, Tok.CLASSDEF, Tok.CLASS, Tok.CLICK, Tok.GRAPH, Tok.DIR, Tok.SUBGRAPH, Tok.END,
        Tok.DOWN, Tok.UP, Tok.START_LINK -> true
        else -> false
    }

    /**
     * `subgraph SPACE textNoTags separator` or `subgraph SPACE textNoTags SQS text SQE separator`. Sets
     * [pendingId], [pendingTitle] and [pendingHeaderEnd]; returns the separator (consumed).
     *
     * As in FlowDB.addSubGraph: with brackets, the id is the text before them, trimmed, and the title the
     * text inside. Without, the text is the title, and the id too unless it holds white space (a
     * trailing space counts), when Mermaid makes one up. `textNoTags` is one or more of its tokens, or
     * a string followed by any of them.
     */
    private fun parseSubgraphHeader(): Token? {
        val keyword = consume()
        val space = peek()
        if (space.type != Tok.SPACE) {
            if (isSeparator(space.type)) {
                failToken(DiagnosticCode.UNEXPECTED_TOKEN, "Expected a subgraph id or title after 'subgraph', found ${describe(space)}", space)
            } else {
                failUnexpected(space, "a space and a subgraph id or title after 'subgraph'")
            }
            return null
        }
        consume()
        val first = peek()
        val raw = StringBuilder()
        var headerEnd = keyword.end
        var markdown = false
        pendingTitleMarkdown = null
        if (first.type == Tok.STR) {
            consume()
            raw.append(text, first.start, first.end)
            headerEnd = minOf(first.end + 1, text.length)
        } else if (first.type == Tok.MD_START) {
            consume()
            val md = peek()
            if (md.type != Tok.MD_STR) {
                failUnexpected(md, "Markdown text")
                return null
            }
            consume()
            raw.append(text, md.start, md.end)
            headerEnd = minOf(md.end + 2, text.length)
            markdown = true
        } else if (isTextNoTagsToken(first.type)) {
            // The loop below takes it.
        } else {
            if (isSeparator(first.type) && first.type != Tok.EOF) {
                failToken(DiagnosticCode.UNEXPECTED_TOKEN, "Expected a subgraph id or title after 'subgraph', found ${describe(first)}", first)
            } else {
                failUnexpected(first, "a subgraph id or title")
            }
            return null
        }
        while (isTextNoTagsToken(peek().type)) {
            val t = consume()
            raw.append(text, t.start, t.end)
            if (t.type != Tok.SPACE) headerEnd = t.end
        }
        val written = raw.toString()
        val next = peek()
        if (next.type == Tok.SQS) {
            consume()
            pendingTitle = parseLabel() ?: return null
            val titleMarkdown = labelMarkdown
            if (titleMarkdown != null) {
                pendingTitleMarkdown = titleMarkdown
                pendingTitle = titleMarkdown
            }
            headerEnd = expect(Tok.SQE, next, "']'") ?: return null
            pendingId = MermaidLexing.jsTrim(written)
            val sep = peek()
            if (!isSeparator(sep.type)) {
                failUnexpected(sep, "a line break or ';' after the subgraph title")
                return null
            }
        } else if (isSeparator(next.type)) {
            if (next.type == Tok.EOF && lexer.state() != LexState.INITIAL) {
                failUnterminated(statementStart)
                return null
            }
            var hasSpace = false
            for (c in written) {
                if (CharClasses.isJsSpace(c)) hasSpace = true
            }
            pendingId = if (hasSpace) null else written
            pendingTitle = cleanLabel(written)
            if (markdown) pendingTitleMarkdown = MermaidLexing.jsTrim(written)
        } else {
            failUnexpected(next, "a line break, ';' or '[' after the subgraph id")
            return null
        }
        pendingHeaderEnd = headerEnd
        return consume()
    }

    /** A token that starts a statement other than a vertex statement, so it cannot be a node id. */
    private fun isStatementKeyword(type: Tok): Boolean = when (type) {
        Tok.STYLE, Tok.LINKSTYLE, Tok.CLASSDEF, Tok.CLASS, Tok.CLICK, Tok.CALLBACK,
        Tok.ACC_TITLE, Tok.ACC_DESCR, Tok.ACC_DESCR_MULTILINE -> true
        else -> false
    }

    private fun isSeparator(type: Tok): Boolean = type == Tok.NEWLINE || type == Tok.SEMI || type == Tok.EOF

    /**
     * `node (link node)*`, then optional spaces, where a `node` is a node list (Mermaid's `vertexStatement`).
     * Any vertex may carry edge data, `e1@{ … }`. Leaves the separator unconsumed.
     *
     * A chain can run over thousands of lines (a link takes the line break after it), so each link is a
     * check, charged the tokens lexed since the last: the statement loop's units, charged sooner.
     */
    private fun parseVertexStatement(): Boolean {
        if (!parseNodeGroup(true)) return false
        while (true) {
            val t = peek()
            if (isSeparator(t.type)) return true
            if (t.type == Tok.LINK || t.type == Tok.START_LINK || t.type == Tok.LINK_ID) {
                if (!control.charge(lexed - charged)) {
                    stopForControl()
                    return false
                }
                charged = lexed
                val link = parseLink() ?: return false
                pendingLinks.add(link)
                if (!parseNodeGroup(false)) return false
                continue
            }
            return failAfterVertex(t)
        }
    }

    // ---- Node lists ----

    /**
     * Mermaid's `node`: `vertex (spaces '&' spaces vertex)*`, added to [refs] as one group, each vertex
     * with the shape data after it, if any. Spaces after the last vertex are taken too.
     * [first] is true for the statement's first group.
     */
    private fun parseNodeGroup(first: Boolean): Boolean {
        groupStarts.add(refs.size)
        refs.add(parseNode(first) ?: return false)
        while (peek().type == Tok.SPACE) {
            consume()
            if (peek().type != Tok.AMP) return true
            consume()
            val space = peek()
            if (space.type != Tok.SPACE) return failUnexpected(space, "a space after '&' in a node list")
            consume()
            refs.add(parseNode(false) ?: return false)
            if (!checkLong()) return false
        }
        return true
    }

    /**
     * A check inside a node list (thousands of nodes joined by `&` are one statement, with no link to
     * check at) once [CHECK_TOKENS] tokens have been lexed since the last charge: charges them, as the
     * next statement step would. False, with the parse stopped, when [control] says stop.
     */
    private fun checkLong(): Boolean {
        if (lexed - charged < CHECK_TOKENS) return true
        if (!control.charge(lexed - charged)) {
            stopForControl()
            return false
        }
        charged = lexed
        return true
    }

    /**
     * A node and the shape data after it, if any (flow.jison's `node shapeData`). [first] is true for the
     * statement's first vertex.
     */
    private fun parseNode(first: Boolean): VertexRef? {
        val ref = parseVertex(first) ?: return null
        if (peek().type != Tok.SHAPE_DATA) return ref
        return parseShapeData(ref)
    }

    private fun failAfterVertex(t: Token): Boolean = when (t.type) {
        Tok.AMP -> failToken(DiagnosticCode.UNEXPECTED_TOKEN, "Expected a space before '&' in a node list", t)
        Tok.SHAPE_DATA -> failToken(DiagnosticCode.UNEXPECTED_TOKEN, "Shape data '@{ }' must follow a node directly", t)
        else -> failUnexpected(t, "a link, ';' or a line break")
    }

    // ---- Edge data ----

    /**
     * Shape data on an edge's id (Mermaid's `L_A_B_0`, or one the source gave), [v]'s: Mermaid's addVertex
     * loads the YAML, then makes no node and gives the edge the data's `animate`, `animation` and `curve`
     * (see [EdgeData]), wherever the vertex is in its statement (a node list, a chain). The statement
     * goes on: an edge it makes to or from the id is `MF2003` when it is applied ([danglingEnd]).
     * [metadata] is the joined text; [start] to [end] is `@{` to the last `}`. Returns [v] with the data,
     * or null on failure.
     */
    private fun parseEdgeData(v: VertexRef, edge: Int, metadata: String, start: Int, end: Int): VertexRef? {
        val outcome = EdgeData.read(metadata)
        val data = outcome.parsed
        if (data == null) {
            fail(outcome.code ?: DiagnosticCode.UNSUPPORTED_SYNTAX, outcome.message ?: "", start, end)
            return null
        }
        return VertexRef(v.id, v.label, v.shape, v.start, v.end, v.data, v.markdown, v.spans, v.styleClass, PendingEdgeData(edge, data))
    }

    private fun danglingMessage(id: String): String =
        "'${quote(id)}' is an edge's id, so Mermaid makes no node for it; edges to it are not supported"

    private fun isIdToken(type: Tok): Boolean = when (type) {
        Tok.NUM, Tok.NODE_STRING, Tok.DOWN, Tok.MINUS, Tok.DEFAULT, Tok.COMMA, Tok.COLON, Tok.AMP,
        Tok.BRKT, Tok.MULT, Tok.UNICODE_TEXT -> true
        else -> false
    }

    /**
     * `idString` and an optional shape with its label. [first] is true for the statement's first
     * vertex, which is not looked up in [failedNodes]: a failed statement that started at it is always
     * the one before.
     */
    private fun parseVertex(first: Boolean): VertexRef? {
        val t = peek()
        // Id tokens never change the lexer stack, so it was empty before this one too.
        if (isIdToken(t.type) && lexer.depth == 0) {
            val known = if (first) null else failedNodes[t.start]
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
            } else if (isStatementKeyword(t.type) || t.type == Tok.GRAPH || t.type == Tok.LINK_TARGET ||
                t.type == Tok.HREF || t.type == Tok.INTERPOLATE || t.type == Tok.SUBGRAPH || t.type == Tok.END ||
                t.type == Tok.DIRECTION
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
        labelMarkdown = null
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
                    // `{{text}}`: a hexagon.
                    consume()
                    label = parseLabel() ?: return null
                    expect(Tok.DIAMOND_STOP, open, "'}'") ?: return null
                    end = expect(Tok.DIAMOND_STOP, open, "'}'") ?: return null
                    shape = NodeShape.HEXAGON
                } else {
                    label = parseLabel() ?: return null
                    end = expect(Tok.DIAMOND_STOP, open, "'}'") ?: return null
                    shape = NodeShape.DIAMOND
                }
            }
            Tok.SUBROUTINESTART, Tok.CYLINDERSTART, Tok.DOUBLECIRCLESTART, Tok.ELLIPSE_START, Tok.TAGEND,
            Tok.TRAPSTART, Tok.INVTRAPSTART, Tok.VERTEX_WITH_PROPS_START,
            -> {
                val bracket = parseBracketShape(id, start, open) ?: return null
                label = bracket.label ?: return null
                shape = bracket.shape ?: return null
                end = bracket.end
            }
            else -> {
                val styleClass = parseStyleClass()
                if (failure != null) return null
                return VertexRef(id, null, null, start, end, null, null, emptyList(), styleClass)
            }
        }
        val markdown = labelMarkdown
        val styleClass = parseStyleClass()
        if (failure != null) return null
        if (markdown != null) {
            val drawn = MarkdownLabel.parse(cleanLabel(markdown), control)
            return VertexRef(id, drawn.text, shape, start, end, null, markdown, drawn.spans, styleClass)
        }
        return VertexRef(id, label, shape, start, end, null, null, emptyList(), styleClass)
    }

    /**
     * The bracket shapes after the first five (flow.jison's `vertex` rules): `[[ ]]`, `[( )]`,
     * `((( )))`, `(- -)`, `> ]`, the four of `[/`, `[\` with `/]`, `\]`, and `[|field:value|text]`.
     * The current token is the opening one. [labelMarkdown] is left as the label's.
     */
    private fun parseBracketShape(id: String, start: Int, open: Token): VertexRef? {
        consume()
        val shape: NodeShape
        val label: String
        val end: Int
        when (open.type) {
            Tok.SUBROUTINESTART -> {
                label = parseLabel() ?: return null
                end = expect(Tok.SUBROUTINEEND, open, "']]'") ?: return null
                shape = NodeShape.SUBROUTINE
            }
            Tok.CYLINDERSTART -> {
                label = parseLabel() ?: return null
                end = expect(Tok.CYLINDEREND, open, "')]'") ?: return null
                shape = NodeShape.CYLINDER
            }
            Tok.DOUBLECIRCLESTART -> {
                label = parseLabel() ?: return null
                end = expect(Tok.DOUBLECIRCLEEND, open, "')))'") ?: return null
                shape = NodeShape.DOUBLE_CIRCLE
            }
            Tok.ELLIPSE_START -> {
                label = parseLabel() ?: return null
                end = expect(Tok.ELLIPSE_END, open, "'-)'") ?: return null
                shape = NodeShape.ELLIPSE
            }
            Tok.TAGEND -> {
                label = parseLabel() ?: return null
                end = expect(Tok.SQE, open, "']'") ?: return null
                shape = NodeShape.ODD
            }
            Tok.TRAPSTART, Tok.INVTRAPSTART -> {
                label = parseLabel() ?: return null
                val close = peek()
                if (close.type != Tok.TRAPEND && close.type != Tok.INVTRAPEND) {
                    if (close.type == Tok.EOF) failUnterminated(open.start) else failUnexpected(close, "'/]' or '\\]'")
                    return null
                }
                end = consume().end
                // `[/ /]` leans right, `[\ \]` left; `[/ \]` is wider at the bottom, `[\ /]` at the top.
                shape = if (open.type == Tok.TRAPSTART) {
                    if (close.type == Tok.INVTRAPEND) NodeShape.LEAN_RIGHT else NodeShape.TRAPEZOID
                } else {
                    if (close.type == Tok.TRAPEND) NodeShape.LEAN_LEFT else NodeShape.INV_TRAPEZOID
                }
            }
            else -> {
                // `[|field:value|text]`: Mermaid keeps the field as a property (`borders`), which
                // merfolk does not draw; the node is a rectangle.
                expect(Tok.NODE_STRING, open, "a property name") ?: return null
                expect(Tok.COLON, open, "':'") ?: return null
                expect(Tok.NODE_STRING, open, "a property value") ?: return null
                expect(Tok.PIPE, open, "'|'") ?: return null
                label = parseLabel() ?: return null
                end = expect(Tok.SQE, open, "']'") ?: return null
                shape = NodeShape.RECTANGLE
            }
        }
        return VertexRef(id, label, shape, start, end)
    }

    /** `vertex STYLE_SEPARATOR idString`: the class after `:::`, or null when there is none (or with [failure] set). */
    private fun parseStyleClass(): String? {
        if (peek().type != Tok.STYLE_SEPARATOR) return null
        consume()
        val t = peek()
        if (!isIdToken(t.type)) {
            failUnexpected(t, "a class name after ':::'")
            return null
        }
        val start = t.start
        var end = consume().end
        while (isIdToken(peek().type)) end = consume().end
        return slice(start, end)
    }

    /**
     * Shape data after a node, `@{ … }`: one block, or several back to back, which Mermaid joins
     * (its `shapeData` rule). Read at once, so an error in it is reported before anything after it,
     * as Mermaid's `addVertex` throws as soon as the rule is reduced. Returns [ref] with the data, or
     * null on failure. The current token is SHAPE_DATA.
     * Data on a subgraph's id goes to the subgraph, and on an edge's id to the edge ([parseEdgeData]),
     * in FlowDB.addVertex's order.
     */
    private fun parseShapeData(ref: VertexRef): VertexRef? {
        val open = peek()
        val metadata = StringBuilder()
        var end = open.end
        var inString = false
        while (peek().type == Tok.SHAPE_DATA) {
            // `@{` itself adds nothing (jison's yytext is "").
            consume()
            while (true) {
                val t = peek()
                if (t.type == Tok.SHAPE_DATA_TEXT) {
                    consume()
                    if (t.end == t.start + 1 && text[t.start] == '"') {
                        metadata.append('"')
                        inString = !inString
                    } else if (inString) {
                        appendStringContent(metadata, t.start, t.end)
                    } else {
                        metadata.append(text, t.start, t.end)
                    }
                    continue
                }
                if (t.type == Tok.SHAPE_DATA_END) {
                    end = consume().end
                    break
                }
                if (t.type == Tok.EOF) {
                    failUnterminated(open.start)
                } else {
                    failUnexpected(t, "'}'")
                }
                return null
            }
        }
        val forCluster = clusterIndex.containsKey(ref.id)
        val edge = if (forCluster) null else edgeIds[ref.id]
        if (edge != null) return parseEdgeData(ref, edge, metadata.toString(), open.start, end)
        val outcome = ShapeData.read(metadata.toString(), forCluster)
        val code = outcome.code
        if (code != null) {
            fail(code, outcome.message ?: "", open.start, end)
            return null
        }
        return VertexRef(ref.id, ref.label, ref.shape, ref.start, end, outcome.fields, ref.markdown, ref.spans, ref.styleClass)
    }

    /** A `"…"` string's text inside shape data: each line break and the white space after it become `<br/>` (flow.jison). */
    private fun appendStringContent(out: StringBuilder, start: Int, end: Int) {
        var i = start
        while (i < end) {
            val c = text[i]
            if (c == '\n') {
                i++
                while (i < end && CharClasses.isJsSpace(text[i])) i++
                out.append("<br/>")
                continue
            }
            out.append(c)
            i++
        }
    }

    /**
     * Label text: TEXT tokens (the trapezoid and ellipse states give several), one STR token, or a Markdown
     * string (one MD_STR). For Markdown, [labelMarkdown] is set to its source, trimmed, and that is what is
     * returned; otherwise it is null.
     */
    private fun parseLabel(): String? {
        labelMarkdown = null
        val t = peek()
        if (t.type == Tok.STR) {
            consume()
            return cleanLabel(slice(t.start, t.end))
        }
        if (t.type == Tok.TEXT) {
            var end = consume().end
            while (peek().type == Tok.TEXT) end = consume().end
            return cleanLabel(slice(t.start, end))
        }
        if (t.type == Tok.MD_START) {
            consume()
            val md = peek()
            if (md.type != Tok.MD_STR) {
                failUnexpected(md, "Markdown text")
                return null
            }
            consume()
            val source = MermaidLexing.jsTrim(slice(md.start, md.end))
            labelMarkdown = source
            return source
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

    /**
     * A link with its optional label and edge id. The current token is LINK, START_LINK or LINK_ID
     * (`e1@`, which must be followed by one of the others).
     */
    private fun parseLink(): LinkInfo? {
        val linkStart = peek().start
        var userId: String? = null
        if (peek().type == Tok.LINK_ID) {
            val idToken = consume()
            userId = edgeId(slice(idToken.start, idToken.end))
            val next = peek()
            if (next.type != Tok.LINK && next.type != Tok.START_LINK) {
                failUnexpected(next, "a link such as '-->' after the edge id ${describe(idToken)}")
                return null
            }
        }
        val t = consume()
        var label: String? = null
        var labelStart = -1
        var labelEnd = -1
        var labelQuoted = false
        val info: MermaidLink
        val linkEnd: Int
        var markdown = false
        if (t.type == Tok.LINK) {
            linkEnd = t.end
            if (peek().type == Tok.PIPE) {
                val open = consume()
                label = parseLabel() ?: return null
                markdown = labelMarkdown != null
                expect(Tok.PIPE, open, "'|'") ?: return null
                if (peek().type == Tok.SPACE) consume()
            }
            info = destructLink(slice(t.start, t.end), null)
        } else {
            labelQuoted = peek().type == Tok.STR
            markdown = peek().type == Tok.MD_START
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
        if (info.type == "INVALID") {
            val r = trimmed(Token(Tok.LINK, linkStart, linkEnd))
            fail(DiagnosticCode.UNSUPPORTED_EDGE, "Edges whose two ends do not match are not supported yet", r[0], r[1])
            return null
        }
        val stroke = when (info.stroke) {
            "thick" -> EdgeStroke.THICK
            "dotted" -> EdgeStroke.DOTTED
            "invisible" -> EdgeStroke.INVISIBLE
            else -> EdgeStroke.SOLID
        }
        // Mermaid's flowDb.destructEdgeType, and getData: an invisible link has no marks.
        var head = EdgeHead.NONE
        var startHead = EdgeHead.NONE
        if (stroke != EdgeStroke.INVISIBLE) {
            val double = info.type.startsWith("double_")
            head = when (if (double) info.type.substring(7) else info.type) {
                "arrow_point" -> EdgeHead.ARROW
                "arrow_cross" -> EdgeHead.CROSS
                "arrow_circle" -> EdgeHead.CIRCLE
                else -> EdgeHead.NONE
            }
            if (double) startHead = head
        }
        val length = if (info.length > 10) 10 else info.length
        val cleaned = label
        return LinkInfo(
            stroke, head, startHead, length, if (cleaned == null || cleaned.isEmpty()) null else cleaned,
            labelStart, labelEnd, labelQuoted, userId, markdown,
        )
    }

    /** The id an edge id token gives (`e1@` gives `e1`): Mermaid's `id.replace('@', '')`, which removes the first `@`. */
    private fun edgeId(written: String): String {
        val at = written.indexOf('@')
        return written.substring(0, at) + written.substring(at + 1)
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
        if (t.type == Tok.MD_START) {
            consume()
            val md = peek()
            if (md.type != Tok.MD_STR) {
                failUnexpected(md, "Markdown text")
                return null
            }
            consume()
            return intArrayOf(md.start, md.end)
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

    // ---- Mermaid's FlowDB.destructLink, ported as written ----

    private fun destructStartLink(raw: String): MermaidLink {
        var str = MermaidLexing.jsTrim(raw)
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
        val str = MermaidLexing.jsTrim(raw)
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

    /** Shape data on a node, in FlowDB.addVertex's order: shape, label, icon, form, pos, image, constraint, size. */
    private fun applyShapeData(entry: NodeEntry, data: ShapeFields) {
        val shape = data.shape
        if (shape != null) entry.shape = shape
        val label = data.label
        if (label != null) {
            if (data.markdown) {
                // Kept as written, as Mermaid holds it; drawn as its Markdown says.
                val drawn = MarkdownLabel.parse(cleanLabel(label), control)
                entry.label = drawn.text
                entry.markdown = label
                entry.spans = drawn.spans
            } else {
                entry.label = MermaidLexing.breakLines(label)
                entry.markdown = null
                entry.spans = emptyList()
            }
        }
        val icon = data.icon
        if (icon != null) {
            entry.icon = icon
            if (data.labelBlank && (entry.markdown ?: entry.label) == entry.id) clearLabel(entry)
        }
        if (data.form != null) entry.form = data.form
        if (data.pos != null) entry.pos = data.pos
        val image = data.image
        if (image != null) {
            entry.image = image
            if (data.labelBlank && (entry.markdown ?: entry.label) == entry.id) clearLabel(entry)
        }
        if (data.constraint != null) entry.constraint = data.constraint
        if (data.width != null) entry.assetWidth = data.width
        if (data.height != null) entry.assetHeight = data.height
    }

    /** Mermaid's `vertex.text = ''`: the label is empty, and a Markdown one stays Markdown. */
    private fun clearLabel(entry: NodeEntry) {
        entry.label = ""
        if (entry.markdown != null) entry.markdown = ""
        entry.spans = emptyList()
    }

    private fun commit(sep: Token) {
        // Limits first, so a statement is applied whole or not at all. (A vertex Mermaid makes no node
        // for, because an edge has its id, still counts towards the node limit here, unless it has edge
        // data: then it is known to be an edge's.)
        val seen = HashSet<String>()
        var count = nodes.size
        for (r in refs) {
            if (r.edgeData == null && !nodeIndex.containsKey(r.id) && seen.add(r.id)) {
                count++
                if (count > limits.maxNodes) {
                    fatal(DiagnosticCode.TOO_MANY_NODES, "More than ${limits.maxNodes} nodes", r.start, r.end, mode == ParseMode.STRICT)
                    return
                }
            }
        }
        if (!withinEdgeLimit()) return
        val swallowed = BooleanArray(refs.size)
        val planned = planEdges(swallowed)
        val dangling = danglingEnd(planned, swallowed)
        if (dangling >= 0) {
            val r = refs[dangling]
            problem(DiagnosticCode.UNSUPPORTED_EDGE, danglingMessage(r.id), r.start, r.end)
            if (!stopped) addStatement(statementStart, statementEnd(sep), StatementKind.SKIPPED, statementComplete(sep))
            return
        }
        for (i in refs.indices) {
            val r = refs[i]
            if (swallowed[i]) {
                // Mermaid makes no node: edge data goes to the edge, and so does `:::` (setClass).
                val edgeData = r.edgeData
                if (edgeData != null) applyEdgeData(edgeData)
                val styleClass = r.styleClass
                if (styleClass != null) setClass(splitIds(r.id), styleClass, false)
                continue
            }
            val index = nodeIndex[r.id]
            val label = r.label
            val shape = r.shape
            val entry: NodeEntry
            if (index == null) {
                nodeIndex[r.id] = nodes.size
                entry = NodeEntry(r.id, label ?: r.id, shape ?: NodeShape.RECTANGLE, r.start, r.end)
                nodes.add(entry)
            } else {
                entry = nodes[index]
                if (label != null && shape != null) {
                    entry.label = label
                    entry.shape = shape
                    entry.start = r.start
                    entry.end = r.end
                }
            }
            // A bracket label is text, a string or a Markdown string (FlowDB.addVertex's labelType).
            if (label != null && shape != null) {
                entry.markdown = r.markdown
                entry.spans = r.spans
            }
            val data = r.data
            if (data != null) {
                applyShapeData(entry, data)
                entry.start = r.start
                entry.end = r.end
            }
            // `A:::name`, right after the node is added, as Mermaid's styledVertex does.
            val styleClass = r.styleClass
            if (styleClass != null) setClass(splitIds(r.id), styleClass, false)
        }
        var lastLink: LinkInfo? = null
        var label: String? = null
        var markdown: String? = null
        var spans: List<TextSpan> = emptyList()
        for (p in planned) {
            val from = refs[p.from]
            val to = refs[p.to]
            val link = p.link
            if (link !== lastLink) {
                // One link can make many edges (a node list): warn and clean its label once.
                lastLink = link
                if (link.labelStart >= 0 && !link.labelQuoted && !link.markdown) warnIfMermaidRejects(link)
                val raw = if (link.labelStart < 0) link.label else cleanLabel(slice(link.labelStart, link.labelEnd)).ifEmpty { null }
                label = raw
                markdown = null
                spans = emptyList()
                if (link.markdown && raw != null) {
                    val source = if (link.labelStart < 0) raw else MermaidLexing.jsTrim(slice(link.labelStart, link.labelEnd))
                    val drawn = MarkdownLabel.parse(cleanLabel(source), control)
                    markdown = source
                    label = drawn.text.ifEmpty { null }
                    spans = drawn.spans
                }
            }
            edgeCounts[from.id + "\u0000" + to.id] = p.count + 1
            val id = "edge:" + from.id + "->" + to.id + "#" + p.count
            edges.add(
                FlowEdge(
                    id, from.id, to.id, link.stroke, link.head, link.length, label, range(from.start, to.end),
                    p.mermaidId, link.startHead, p.userId, false, null, emptyList(), emptyList(), null, markdown, spans,
                ),
            )
            if (!edgeIds.containsKey(p.mermaidId)) edgeIds[p.mermaidId] = edges.size - 1
            edgeClasses.add(ArrayList())
            edgeStyles.add(emptyList())
            edgeInterpolate.add(defaultInterpolate)
        }
        // Mermaid's vertex statement value: every node it mentions, for the enclosing subgraph.
        val block = if (blocks.isEmpty()) null else blocks[blocks.size - 1]
        if (block != null) {
            for (i in refs.indices) {
                if (!swallowed[i]) block.add(refs[i].id)
            }
        }
        addStatement(statementStart, statementEnd(sep), StatementKind.GRAPH, statementComplete(sep))
    }

    private fun statementEnd(sep: Token): Int = if (sep.type == Tok.EOF) sep.start else sep.start + 1

    private fun statementComplete(sep: Token): Boolean = sep.type != Tok.EOF && sep.start < virtualNewline

    /** Group [k] of the statement: `refs` from groupStarts[k] to [groupEnd]. */
    private fun groupEnd(k: Int): Int = if (k + 1 < groupStarts.size) groupStarts[k + 1] else refs.size

    /**
     * Whether the edges the statement makes fit in `Limits.maxEdges`; if not, the limit error at the
     * first edge past it. The edges of a node list are counted, not made, since `A & … --> B & …` can
     * stand for very many.
     */
    private fun withinEdgeLimit(): Boolean {
        var total = 0L
        for (k in 1 until groupStarts.size) {
            total += (groupEnd(k - 1) - groupStarts[k - 1]).toLong() * (groupEnd(k) - groupStarts[k]).toLong()
        }
        if (edges.size + total <= limits.maxEdges) return true
        var left = (limits.maxEdges - edges.size).toLong()
        for (k in 1 until groupStarts.size) {
            val targets = (groupEnd(k) - groupStarts[k]).toLong()
            val size = (groupEnd(k - 1) - groupStarts[k - 1]).toLong() * targets
            if (left < size) {
                val from = refs[groupStarts[k - 1] + (left / targets).toInt()]
                val to = refs[groupStarts[k] + (left % targets).toInt()]
                fatal(DiagnosticCode.TOO_MANY_EDGES, "More than ${limits.maxEdges} edges", from.start, to.end, mode == ParseMode.STRICT)
                return false
            }
            left -= size
        }
        return true
    }

    /**
     * The statement's edges, in Mermaid's order, and which vertices Mermaid makes no node for
     * ([swallowed]). Mermaid's grammar adds a group's vertices before the edges into it, and its addLink
     * links every node of one group to every node of the next (sources outer, targets inner); only the
     * edge from the last source to the first target (compared by id) takes the link's id, and only if
     * no edge has it yet. Its addVertex makes no node for an id that an edge already has.
     */
    private fun planEdges(swallowed: BooleanArray): ArrayList<PlannedEdge> {
        val planned = ArrayList<PlannedEdge>()
        val newIds = HashSet<String>() // lookup only, never iterated
        val newCounts = HashMap<String, Int>() // lookup only, never iterated
        for (k in groupStarts.indices) {
            val start = groupStarts[k]
            val end = groupEnd(k)
            for (i in start until end) swallowed[i] = edgeIds.containsKey(refs[i].id) || newIds.contains(refs[i].id)
            if (k == 0) continue
            val link = pendingLinks[k - 1]
            val sources = groupStarts[k - 1]
            val lastSource = refs[start - 1].id
            val firstTarget = refs[start].id
            for (i in sources until start) {
                for (j in start until end) {
                    val from = refs[i].id
                    val to = refs[j].id
                    val key = from + "\u0000" + to
                    val added = newCounts[key] ?: 0
                    val count = (edgeCounts[key] ?: 0) + added
                    newCounts[key] = added + 1
                    val wanted = if (from == lastSource && to == firstTarget) link.userId else null
                    val userId = if (wanted != null && !edgeIds.containsKey(wanted) && !newIds.contains(wanted)) wanted else null
                    // Mermaid's counter: 0 for the first edge from `from` to `to`, then 2, 3, …
                    val mermaidId = userId ?: ("L_" + from + "_" + to + "_" + (if (count == 0) 0 else count + 1))
                    newIds.add(mermaidId)
                    planned.add(PlannedEdge(i, j, link, count, mermaidId, userId))
                }
            }
        }
        return planned
    }

    /**
     * The first vertex Mermaid makes no node for (its id is an edge's) that an edge starts or ends at,
     * and that is not a node or a cluster anyway; or -1. Mermaid keeps such an edge with no node at its
     * end, which merfolk does not support.
     */
    private fun danglingEnd(planned: List<PlannedEdge>, swallowed: BooleanArray): Int {
        var any = false
        for (s in swallowed) any = any || s
        if (!any) return -1
        val made = HashSet<String>() // lookup only, never iterated
        for (i in refs.indices) {
            if (!swallowed[i]) made.add(refs[i].id)
        }
        for (p in planned) {
            for (i in intArrayOf(p.from, p.to)) {
                val id = refs[i].id
                if (swallowed[i] && !nodeIndex.containsKey(id) && !clusterIndex.containsKey(id) && !made.contains(id)) return i
            }
        }
        return -1
    }

    /** Edge data: the edge takes `animate`, `animation` and `curve`, as Mermaid's addVertex gives them. */
    private fun applyEdgeData(pending: PendingEdgeData) {
        // The curve is Mermaid's `interpolate`, which `linkStyle … interpolate` also sets: the later one wins.
        val e = edges[pending.edge]
        var animate = e.animate
        var animation = e.animation
        val data = pending.data
        for (k in data.keys.indices) {
            val v = data.values[k]
            when (data.keys[k]) {
                "animate" -> animate = v.truthy
                "animation" -> animation = if (v.truthy) v.text else null
                "curve" -> edgeInterpolate[pending.edge] = if (v.truthy) v.text else null
            }
        }
        edges[pending.edge] = FlowEdge(
            e.elementId, e.from, e.to, e.stroke, e.head, e.length, e.label, e.range, e.mermaidId, e.startHead, e.userId,
            animate, animation, e.classes, e.styles, e.interpolate, e.labelMarkdown, e.labelSpans,
        )
    }

    /**
     * Lenient mode keeps a `.` in an unquoted dotted edge label and an `=` in a thick one, which
     * Mermaid 12.2.0 rejects (strict mode's lexer rejects them too), and warns at the first one.
     */
    private fun warnIfMermaidRejects(link: LinkInfo) {
        val c = when (link.stroke) {
            EdgeStroke.DOTTED -> '.'
            EdgeStroke.THICK -> '='
            EdgeStroke.SOLID, EdgeStroke.INVISIBLE -> return
        }
        for (i in link.labelStart until link.labelEnd) {
            if (text[i] != c) continue
            val kind = if (c == '.') "dotted" else "thick"
            val message = "Mermaid rejects '$c' in an unquoted $kind edge label; put the label in quotes"
            diagnostics.add(Diagnostic(DiagnosticCode.REJECTED_BY_MERMAID, Severity.WARNING, message, range(i, i + 1)))
            return
        }
    }

    // ---- Styles, classes, clicks and accessibility ----

    /**
     * A `style`, `classDef`, `class`, `linkStyle`, `click`, `accTitle` or `accDescr` statement, parsed and
     * waiting to be applied. Offsets are in the cleaned text.
     */
    private class StyleStatement(val keyword: Tok) {
        /** The id (`style`), the ids (`classDef`, `class`, `click`: comma-separated), and where they are. */
        var target = ""
        var targetStart = 0
        var targetEnd = 0

        /** The declarations (`style`, `classDef`, `linkStyle`) as written, and where each is. */
        val styles = ArrayList<String>()
        val styleStarts = ArrayList<Int>()
        val styleEnds = ArrayList<Int>()

        /** `class`: the class name. */
        var className = ""

        /** `linkStyle`: the edge indices as written (or `default`), where each is, and the curve. */
        val indices = ArrayList<String>()
        val indexStarts = ArrayList<Int>()
        val indexEnds = ArrayList<Int>()
        var interpolate: String? = null

        /** `click`: a link, its target, a callback, its arguments, a tooltip. */
        var link: String? = null
        var linkTarget: String? = null
        var callback: String? = null
        var callbackArgs: String? = null
        var tooltip: String? = null
        var isCallback = false

        /** `accTitle` and `accDescr`: the value, trimmed, and whether the input ended inside `accDescr {`. */
        var value: String? = null
    }

    /**
     * `STYLE SPACE idString SPACE stylesOpt`, `CLASSDEF SPACE idString SPACE stylesOpt`,
     * `CLASS SPACE idString SPACE idString`, or `LINKSTYLE SPACE (DEFAULT | numList) SPACE
     * [INTERPOLATE SPACE alphaNum [SPACE stylesOpt] | stylesOpt]`. Returns the separator (consumed).
     */
    private fun parseStyleStatement(): Token? {
        val keyword = consume()
        val st = StyleStatement(keyword.type)
        pendingStyle = st
        val name = slice(keyword.start, keyword.end)
        if (!expectSpace("a space after '$name'")) return null
        if (keyword.type == Tok.LINKSTYLE) {
            val first = peek()
            if (first.type == Tok.DEFAULT) {
                consume()
                st.indices.add("default")
                st.indexStarts.add(first.start)
                st.indexEnds.add(first.end)
            } else {
                // numList: NUM (COMMA NUM)*.
                while (true) {
                    val n = peek()
                    if (n.type != Tok.NUM) {
                        failUnexpected(n, "an edge number or 'default' after 'linkStyle'")
                        return null
                    }
                    consume()
                    st.indices.add(slice(n.start, n.end))
                    st.indexStarts.add(n.start)
                    st.indexEnds.add(n.end)
                    if (peek().type != Tok.COMMA) break
                    consume()
                }
            }
            if (!expectSpace("a space and styles after the edge numbers")) return null
            if (peek().type == Tok.INTERPOLATE) {
                consume()
                if (!expectSpace("a space and a curve name after 'interpolate'")) return null
                val a = peek()
                if (!isAlphaNumToken(a.type)) {
                    failUnexpected(a, "a curve name after 'interpolate'")
                    return null
                }
                val start = a.start
                var end = consume().end
                while (isAlphaNumToken(peek().type)) end = consume().end
                st.interpolate = slice(start, end)
                if (peek().type == Tok.SPACE) {
                    consume()
                    if (!parseStyles(st)) return null
                }
            } else if (!parseStyles(st)) {
                return null
            }
            return separator("a line break or ';' after the styles")
        }
        val target = peek()
        if (!isIdToken(target.type)) {
            failUnexpected(target, if (keyword.type == Tok.CLASSDEF) "a class name after 'classDef'" else "a node id after '$name'")
            return null
        }
        st.targetStart = target.start
        st.targetEnd = parseIdString()
        st.target = slice(st.targetStart, st.targetEnd)
        if (keyword.type == Tok.CLASS) {
            if (!expectSpace("a space and a class name after the node ids")) return null
            val c = peek()
            if (!isIdToken(c.type)) {
                failUnexpected(c, "a class name")
                return null
            }
            val cs = c.start
            st.className = slice(cs, parseIdString())
            return separator("a line break or ';' after the class name")
        }
        if (!expectSpace("a space and styles after the id")) return null
        if (!parseStyles(st)) return null
        return separator("a line break or ';' after the styles")
    }

    /** One or more id tokens; returns the end of the last. */
    private fun parseIdString(): Int {
        var end = consume().end
        while (isIdToken(peek().type)) end = consume().end
        return end
    }

    /** Mermaid's alphaNumToken: what a callback name or a curve name is made of. */
    private fun isAlphaNumToken(type: Tok): Boolean = when (type) {
        Tok.NUM, Tok.UNICODE_TEXT, Tok.NODE_STRING, Tok.DIR, Tok.DOWN, Tok.MINUS, Tok.COMMA, Tok.COLON, Tok.AMP,
        Tok.BRKT, Tok.MULT -> true
        else -> false
    }

    /** Mermaid's styleComponent (its UNIT and PCT tokens are never lexed). */
    private fun isStyleComponent(type: Tok): Boolean = when (type) {
        Tok.NUM, Tok.NODE_STRING, Tok.COLON, Tok.SPACE, Tok.BRKT, Tok.STYLE -> true
        else -> false
    }

    /** `stylesOpt`: declarations separated by commas, each one or more style components, as written. */
    private fun parseStyles(st: StyleStatement): Boolean {
        while (true) {
            val first = peek()
            if (!isStyleComponent(first.type)) {
                failUnexpected(first, "a style such as 'fill:#f9f'")
                return false
            }
            var end = consume().end
            while (isStyleComponent(peek().type)) end = consume().end
            st.styles.add(slice(first.start, end))
            st.styleStarts.add(first.start)
            st.styleEnds.add(end)
            if (peek().type != Tok.COMMA) return true
            consume()
        }
    }

    private fun expectSpace(what: String): Boolean {
        val t = peek()
        if (t.type == Tok.SPACE) {
            consume()
            return true
        }
        failUnexpected(t, what)
        return false
    }

    /** A separator, consumed and returned; or a failure. */
    private fun separator(what: String): Token? {
        val t = peek()
        if (isSeparator(t.type)) {
            if (t.type == Tok.EOF && lexer.state() != LexState.INITIAL) {
                failUnterminated(statementStart)
                return null
            }
            return consume()
        }
        failUnexpected(t, what)
        return null
    }

    /**
     * `click id` and one of: `call name(args)` or `name`, each with an optional tooltip; `href "url"` or
     * `"url"`, with an optional tooltip and target. Mermaid's lexer takes the id up to the first white
     * space, and that one white space with it, so `click A  "u"` (two spaces) is an error, as there.
     */
    private fun parseClickStatement(): Token? {
        consume()
        val st = StyleStatement(Tok.CLICK)
        pendingStyle = st
        val id = peek()
        if (id.type != Tok.CLICK) {
            failUnexpected(id, "a node id after 'click'")
            return null
        }
        consume()
        st.target = slice(id.start, id.end)
        st.targetStart = id.start
        st.targetEnd = id.end
        val t = peek()
        when {
            t.type == Tok.CALLBACK -> {
                consume()
                val name = peek()
                if (name.type != Tok.CALLBACKNAME) {
                    failUnexpected(name, "a callback name after 'call'")
                    return null
                }
                consume()
                st.isCallback = true
                st.callback = MermaidLexing.jsTrim(slice(name.start, name.end))
                if (peek().type == Tok.CALLBACKARGS) {
                    val args = consume()
                    st.callbackArgs = slice(args.start, args.end)
                }
                if (peek().type == Tok.EOF && lexer.state() != LexState.INITIAL) {
                    failUnterminated(statementStart)
                    return null
                }
                if (!optionalTooltip(st)) return null
            }
            t.type == Tok.HREF || t.type == Tok.STR -> {
                if (t.type == Tok.HREF) consume()
                val url = peek()
                if (url.type != Tok.STR) {
                    failUnexpected(url, "a link in quotes")
                    return null
                }
                consume()
                st.link = slice(url.start, url.end)
                if (peek().type == Tok.SPACE) {
                    consume()
                    val u = peek()
                    if (u.type == Tok.STR) {
                        consume()
                        st.tooltip = slice(u.start, u.end)
                        if (peek().type == Tok.SPACE) {
                            consume()
                            if (!linkTarget(st)) return null
                        }
                    } else if (!linkTarget(st)) {
                        return null
                    }
                }
            }
            isAlphaNumToken(t.type) -> {
                val start = t.start
                var end = consume().end
                while (isAlphaNumToken(peek().type)) end = consume().end
                st.isCallback = true
                st.callback = slice(start, end)
                if (!optionalTooltip(st)) return null
            }
            else -> {
                failUnexpected(t, "'call', 'href', a link in quotes or a callback name")
                return null
            }
        }
        return separator("a line break or ';' after the click statement")
    }

    /** `SPACE STR` after a callback: the tooltip. */
    private fun optionalTooltip(st: StyleStatement): Boolean {
        if (peek().type != Tok.SPACE) return true
        consume()
        val t = peek()
        if (t.type != Tok.STR) {
            failUnexpected(t, "a tooltip in quotes")
            return false
        }
        consume()
        st.tooltip = slice(t.start, t.end)
        return true
    }

    private fun linkTarget(st: StyleStatement): Boolean {
        val t = peek()
        if (t.type != Tok.LINK_TARGET) {
            failUnexpected(t, "a tooltip in quotes or a link target such as '_blank'")
            return false
        }
        consume()
        st.linkTarget = slice(t.start, t.end)
        return true
    }

    /**
     * `accTitle: value`, `accDescr: value` (each to the line end) or `accDescr { value }`. They need no
     * separator after them. Returns the token that ends the statement: the value, or for `accDescr {`
     * the keyword when there is no value. An `accDescr {` with no `}` takes the rest of the input and,
     * as in Mermaid, sets nothing; the statement is then not complete.
     */
    private fun parseAccessibilityStatement(): Token? {
        val keyword = consume()
        val st = StyleStatement(keyword.type)
        pendingStyle = st
        val valueType = when (keyword.type) {
            Tok.ACC_TITLE -> Tok.ACC_TITLE_VALUE
            Tok.ACC_DESCR -> Tok.ACC_DESCR_VALUE
            else -> Tok.ACC_DESCR_MULTILINE_VALUE
        }
        val v = peek()
        if (v.type != valueType) {
            // `accDescr {}` (or `accDescr {` at the end): no value, and Mermaid sets none.
            if (keyword.type == Tok.ACC_DESCR_MULTILINE) return keyword
            if (v.type == Tok.EOF) {
                st.value = ""
                return Token(valueType, v.start, v.start)
            }
            failUnexpected(v, "a value")
            return null
        }
        consume()
        // Mermaid sets no description from a block the input ends inside.
        val unclosed = keyword.type == Tok.ACC_DESCR_MULTILINE && peek().type == Tok.EOF && lexer.state() == LexState.ACC_DESCR_MULTILINE
        st.value = if (unclosed) null else MermaidLexing.jsTrim(slice(v.start, v.end))
        return v
    }

    /** Applies the pending style, click or accessibility statement ended by [sep]. */
    private fun commitStyleStatement(sep: Token) {
        val st = pendingStyle ?: return
        when (st.keyword) {
            Tok.STYLE -> if (edgeIds.containsKey(st.target)) {
                // Mermaid's addVertex returns for an id an edge has: no node, and nothing is styled.
                checkStyles(st)
            } else {
                // Mermaid's addVertex: a `style` on an id nothing has named yet makes the node.
                if (!nodeIndex.containsKey(st.target)) {
                    if (nodes.size + 1 > limits.maxNodes) {
                        fatal(DiagnosticCode.TOO_MANY_NODES, "More than ${limits.maxNodes} nodes", st.targetStart, st.targetEnd, mode == ParseMode.STRICT)
                        return
                    }
                    nodeIndex[st.target] = nodes.size
                    nodes.add(NodeEntry(st.target, st.target, NodeShape.RECTANGLE, st.targetStart, st.targetEnd))
                }
                val entry = nodes[nodeIndex[st.target] ?: return]
                checkStyles(st)
                entry.styles.addAll(st.styles)
            }
            Tok.CLASSDEF -> if (!addClassDef(st)) return
            Tok.CLASS -> if (!setClass(splitIds(st.target), st.className, true)) return
            Tok.LINKSTYLE -> if (!commitLinkStyle(st)) return
            Tok.CLICK -> if (!commitClick(st)) return
            Tok.ACC_TITLE -> accTitle = leadingTrimmed(st.value ?: "")
            Tok.ACC_DESCR, Tok.ACC_DESCR_MULTILINE -> {
                val v = st.value
                if (v != null) accDescr = descriptionLines(v)
            }
            else -> {}
        }
        when (pendingKind) {
            StatementKind.ACCESSIBILITY -> {
                // The value runs to the line end (or the `}`); the span takes the separator after it.
                var end = minOf(sep.end, virtualNewline)
                val complete: Boolean
                if (st.keyword == Tok.ACC_DESCR_MULTILINE) {
                    complete = end < virtualNewline && text[end] == '}'
                    if (complete) end++
                } else {
                    complete = end < virtualNewline
                }
                if (end < virtualNewline && (text[end] == '\n' || text[end] == ';')) end++
                addStatement(statementStart, end, StatementKind.ACCESSIBILITY, complete)
            }
            else -> {
                val end = if (sep.type == Tok.EOF) sep.start else sep.start + 1
                addStatement(statementStart, end, pendingKind, sep.type != Tok.EOF && sep.start < virtualNewline)
            }
        }
    }

    /** `MF4002` for each declaration merfolk reads but cannot draw. A warning in both modes. */
    private fun checkStyles(st: StyleStatement) {
        for (i in st.styles.indices) checkStyle(st.styles[i], st.styleStarts[i], st.styleEnds[i])
    }

    private fun checkStyle(declaration: String, start: Int, end: Int) {
        val problem = ElementStyles.problem(declaration) ?: return
        val r = trimmed(Token(Tok.TEXT, start, end))
        diagnostics.add(Diagnostic(DiagnosticCode.INVALID_STYLE_VALUE, Severity.WARNING, problem, range(r[0], r[1])))
    }

    /**
     * Mermaid's addClass: the declarations joined with `,`, `\,` kept as a comma, split at the rest; for
     * each id (split at `,`), a new class or more declarations for an old one. A declaration that
     * mentions `color` is also a text style, with `fill` turned into `bgFill`. The declarations are the
     * text from the first style to the last, which only commas separate.
     *
     * The ids are one token and may repeat, and each takes every declaration again (`classDef a,a,… d1,…`
     * stores ids × declarations, as Mermaid does): one unit per id and per declaration it stores, charged
     * before they are stored, and a check every [CHECK_STORED] stored (and every [CHECK_TOKENS] declarations
     * read, twice). A class's lists grow a chunk at a time ([ChunkedList]; Swift's are made the size the
     * statement leaves them), so a class named thousands of times does not grow in copies of millions
     * between two checks. False once the work budget stops the parse.
     */
    private fun addClassDef(st: StyleStatement): Boolean {
        val declarations = ArrayList<String>()
        val current = StringBuilder()
        val from = st.styleStarts[0]
        val to = st.styleEnds[st.styleEnds.size - 1]
        var declarationStart = from
        var i = from
        while (i < to) {
            val c = text[i]
            if (c == '\\' && i + 1 < to && text[i + 1] == ',') {
                current.append(',')
                i += 2
                continue
            }
            if (c == ',') {
                declarations.add(current.toString())
                checkStyle(current.toString(), declarationStart, i)
                current.setLength(0)
                declarationStart = i + 1
                // A check every CHECK_TOKENS declarations read, as a node list's tokens: a line of thousands.
                if (declarations.size % CHECK_TOKENS == 0L && !control.charge(0)) {
                    stopForControl()
                    return false
                }
            } else {
                current.append(c)
            }
            i++
        }
        declarations.add(current.toString())
        checkStyle(current.toString(), declarationStart, to)
        // The text styles, made once for all the ids.
        val textStyles = ArrayList<String>()
        for ((k, d) in declarations.withIndex()) {
            if (k % CHECK_TOKENS == CHECK_TOKENS - 1 && !control.charge(0)) {
                stopForControl()
                return false
            }
            if (d.contains("color")) textStyles.add(d.replaceFirst("fill", "bgFill"))
        }
        val ids = splitIds(st.target)
        if (!control.charge(ids.size.toLong() * (1L + declarations.size + textStyles.size))) {
            stopForControl()
            return false
        }
        // Swift makes each class's lists the size the statement leaves them before the first is added;
        // here a ChunkedList grows a chunk at a time instead, so neither makes millions of entries at once.
        var stored = 0L
        for (id in ids) {
            var k = classDefIndex[id]
            if (k == null) {
                k = classDefIds.size
                classDefIndex[id] = k
                classDefIds.add(id)
                classDefStyles.add(ChunkedList())
                classDefTextStyles.add(ChunkedList())
            }
            classDefStyles[k].addAll(declarations)
            classDefTextStyles[k].addAll(textStyles)
            stored += declarations.size + textStyles.size
            if (stored >= CHECK_STORED) {
                stored = 0
                if (!control.charge(0)) {
                    stopForControl()
                    return false
                }
            }
        }
        return true
    }

    /** JavaScript's `ids.split(',')`. */
    private fun splitIds(ids: String): List<String> {
        val out = ArrayList<String>()
        var start = 0
        while (true) {
            val comma = ids.indexOf(',', start)
            if (comma < 0) {
                out.add(ids.substring(start))
                return out
            }
            out.add(ids.substring(start, comma))
            start = comma + 1
        }
    }

    /**
     * Mermaid's setClass: for each id (split at `,`), the class goes to the node with that id, the edge with
     * that Mermaid id, and the subgraph with that id once its `end` has been read. A `class` statement's
     * ids are one token however many there are, so [charge] charges one unit per id first. False once the
     * work budget stops the parse.
     */
    private fun setClass(ids: List<String>, className: String, charge: Boolean): Boolean {
        if (charge && !control.charge(ids.size.toLong())) {
            stopForControl()
            return false
        }
        for (id in ids) {
            val n = nodeIndex[id]
            if (n != null) nodes[n].classes.add(className)
            val e = edgeIds[id]
            if (e != null) edgeClasses[e].add(className)
            val c = clusterIndex[id]
            if (c != null) clusters[c].classes.add(className)
        }
        return true
    }

    /**
     * Mermaid's updateLinkInterpolate, then updateLink, for each index in order. An index past the last
     * edge so far (or written with a leading zero, which JavaScript does not read as one) is an error
     * there: strict mode stops; lenient mode applies the indices before it and skips the rest.
     */
    private fun commitLinkStyle(st: StyleStatement): Boolean {
        val interpolate = st.interpolate
        // The declarations every named edge takes, made once: one list shared by the statement's edges,
        // so a statement of thousands of declarations on thousands of edges costs its declarations once
        // here and in the scene (StyleListCache).
        var edgeList: List<String>? = null
        for (pass in 0..1) {
            if (pass == 0 && interpolate == null) continue
            if (pass == 1 && st.styles.isEmpty()) continue
            for (k in st.indices.indices) {
                val word = st.indices[k]
                if (word == "default") {
                    if (pass == 0) defaultInterpolate = interpolate else defaultEdgeStyles = ArrayList(st.styles)
                    continue
                }
                val index = edgeIndex(word)
                if (index < 0 || index >= edges.size) {
                    val message = "linkStyle names edge $word, but the diagram has ${edges.size} " +
                        (if (edges.size == 1) "edge" else "edges") + " before it (numbered from 0)"
                    problem(DiagnosticCode.LINK_STYLE_OUT_OF_RANGE, message, st.indexStarts[k], st.indexEnds[k])
                    if (stopped) return false
                    // Lenient: the statement is kept as far as it got.
                    if (pass == 1) checkStyles(st)
                    return true
                }
                if (pass == 0) {
                    edgeInterpolate[index] = interpolate
                } else {
                    val styles = edgeList ?: run {
                        val list = ArrayList(st.styles)
                        var fill = false
                        for (d in list) {
                            if (d.startsWith("fill")) fill = true
                        }
                        if (!fill) list.add("fill:none")
                        edgeList = list
                        list
                    }
                    edgeStyles[index] = styles
                }
            }
        }
        checkStyles(st)
        return true
    }

    /** A `linkStyle` index as JavaScript reads `edges["n"]`: digits with no leading zero, or -1. */
    private fun edgeIndex(word: String): Int {
        if (word.isEmpty() || (word.length > 1 && word[0] == '0') || word.length > 9) return -1
        var v = 0
        for (c in word) {
            if (!CharClasses.isDigit(c)) return -1
            v = v * 10 + (c - '0')
        }
        return v
    }

    /**
     * Mermaid's setLink or setClickEvent, then setTooltip, for each id (split at `,`). The ids are one
     * token and may repeat: one unit per id, charged first. The link is the same for every id, so it is
     * sanitised once (up to 33 decoding rounds), and so are the arguments, which name the id only when
     * there are none. False once the work budget stops the parse.
     */
    private fun commitClick(st: StyleStatement): Boolean {
        val ids = splitIds(st.target)
        if (!control.charge(ids.size.toLong())) {
            stopForControl()
            return false
        }
        var link: String? = null
        var linkMade = false
        val args = st.callbackArgs
        val shared = if (st.isCallback && args != null) CallbackArgs.split(args, "") else null
        for (id in ids) {
            val n = nodeIndex[id] ?: continue
            val entry = nodes[n]
            entry.clicked = true
            if (st.isCallback) {
                entry.callback = st.callback
                entry.callbackArgs = shared ?: CallbackArgs.split(null, id)
            } else {
                if (!linkMade) {
                    link = LinkUrl.format(st.link ?: "")
                    linkMade = true
                }
                entry.link = link
                entry.linkTarget = st.linkTarget
            }
        }
        setClass(ids, "clickable", false)
        val tooltip = st.tooltip
        if (tooltip != null) {
            for (id in ids) tooltips[id] = tooltip
        }
        return true
    }

    /** commonDb's setAccTitle: leading white space removed. */
    private fun leadingTrimmed(s: String): String {
        var i = 0
        while (i < s.length && CharClasses.isJsSpace(s[i])) i++
        return s.substring(i)
    }

    /** commonDb's setAccDescription: white space after each line break removed. */
    private fun descriptionLines(s: String): String {
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            out.append(c)
            i++
            if (c == '\n') {
                while (i < s.length && CharClasses.isJsSpace(s[i])) i++
            }
        }
        return out.toString()
    }

    // ---- Configuration ----

    /**
     * The frontmatter and directives: their problems first (in strict mode an `MF1008` or `MF2004` stops
     * the parse), then the source theme colours checked as the views will resolve them (`MF4001`).
     */
    private fun readConfig(s: MermaidSource) {
        val section = FlowchartConfigSection()
        val reader = SourceConfig.read(source, s, section, this) ?: return
        if (stopped) return
        config = section.config(reader)
        title = reader.title
    }

    // ---- Subgraphs ----

    /** A `subgraph` line: opens a block, unless that would nest one deeper than the limit. */
    private fun commitSubgraph(sep: Token) {
        val name = pendingId ?: pendingTitle
        if (openDepth + 1 > limits.maxSubgraphDepth) {
            val message = "Subgraph '${quote(name)}' would be nested more than ${limits.maxSubgraphDepth} deep"
            fatal(DiagnosticCode.SUBGRAPHS_TOO_DEEP, message, statementStart, pendingHeaderEnd, mode == ParseMode.STRICT)
            return
        }
        val markdown = pendingTitleMarkdown
        if (markdown == null) {
            blocks.add(Block(pendingId, pendingTitle, name, statementStart, pendingHeaderEnd, false))
        } else {
            val drawn = MarkdownLabel.parse(cleanLabel(markdown), control)
            blocks.add(Block(pendingId, drawn.text, name, statementStart, pendingHeaderEnd, false, markdown, drawn.spans))
        }
        openDepth++
        val end = if (sep.type == Tok.EOF) sep.start else sep.start + 1
        addStatement(statementStart, end, StatementKind.SUBGRAPH, sep.type != Tok.EOF && sep.start < virtualNewline)
    }

    /**
     * `end` ([t]): closes the innermost block. Mermaid's addSubGraph: the id is the block's or
     * `subGraph` + subCount; the block claims each id it lists that no cluster claimed before (but not
     * its own id), and becomes a new cluster or adds them to the cluster with that id (whose title and
     * direction stay). Then the parent links: each claimed id that is a cluster goes inside this one,
     * in order; then a new cluster goes inside the cluster that claimed its id before, if any. A link
     * that would close a loop is left out with a warning. Limits first: the `end` is applied whole or not
     * at all.
     */
    private fun commitEnd(t: Token) {
        val after = t.start + 3
        val complete = after < virtualNewline
        val spanEnd = endSpanEnd(t.start)
        val b = blocks[blocks.size - 1]
        if (b.skipped) {
            blocks.removeAt(blocks.size - 1)
            val enclosing = if (blocks.isEmpty()) null else blocks[blocks.size - 1]
            if (enclosing != null) {
                for (m in b.members) enclosing.add(m)
            }
            addStatement(t.start, spanEnd, StatementKind.END, complete)
            return
        }
        val strict = mode == ParseMode.STRICT
        val id = b.explicitId ?: ("subGraph$subCount")
        val existing = clusterIndex[id]
        if (existing == null && clusters.size >= limits.maxSubgraphs) {
            fatal(DiagnosticCode.TOO_MANY_SUBGRAPHS, "More than ${limits.maxSubgraphs} subgraphs", b.start, b.headerEnd, strict)
            return
        }
        val index = existing ?: clusters.size
        val claimed = ArrayList<String>()
        for (m in b.members) {
            if (m != id && !owner.containsKey(m)) claimed.add(m)
        }
        // Child links. A new cluster has no ancestors yet; for an existing one, a claimed cluster that
        // is one of its ancestors would close a loop.
        val kept = ArrayList<Int>()
        val dropped = ArrayList<Int>()
        var height = if (existing == null) 1 else clusters[existing].height
        for (m in claimed) {
            val mi = clusterIndex[m] ?: continue
            if (existing != null && isAncestorOrSelf(mi, existing)) {
                dropped.add(mi)
            } else {
                kept.add(mi)
                if (clusters[mi].height + 1 > height) height = clusters[mi].height + 1
            }
        }
        // The new cluster's own link, unless the cluster that claimed its id is now inside it.
        var parent = if (existing == null) -1 else clusters[existing].parent
        var ownDropped = -1
        if (existing == null) {
            val o = owner[id]
            if (o != null) {
                var p: Int = o
                var inside = false
                while (p >= 0 && !inside) {
                    for (k in kept) {
                        if (k == p) inside = true
                    }
                    p = clusters[p].parent
                }
                if (inside) ownDropped = o else parent = o
            }
        }
        val depth = if (parent >= 0) depthOf(parent) + 1 else if (existing != null) depthOf(existing) else 1
        if (depth + height - 1 > limits.maxSubgraphDepth) {
            val message = "Subgraph '${quote(id)}' would be nested more than ${limits.maxSubgraphDepth} deep"
            fatal(DiagnosticCode.SUBGRAPHS_TOO_DEEP, message, b.start, b.headerEnd, strict)
            return
        }

        blocks.removeAt(blocks.size - 1)
        openDepth--
        subCount++
        val entry = if (existing == null) {
            // `flowchart.inheritDir`: a subgraph without a `direction` takes the diagram's.
            val dir = b.direction ?: (if (config.inheritDir) direction else null)
            val created = ClusterEntry(id, b.title, dir, b.start, after)
            created.markdown = b.markdown
            created.spans = b.spans
            clusters.add(created)
            clusterIndex[id] = index
            created
        } else {
            clusters[existing]
        }
        for (m in claimed) {
            entry.members.add(m)
            owner[m] = index
        }
        for (k in kept) clusters[k].parent = index
        entry.parent = parent
        entry.height = height
        var child = index
        var p = entry.parent
        while (p >= 0 && clusters[p].height < clusters[child].height + 1) {
            clusters[p].height = clusters[child].height + 1
            child = p
            p = clusters[p].parent
        }
        for (d in dropped) cycleWarning(id, clusters[d].id, b)
        if (ownDropped >= 0) cycleWarning(clusters[ownDropped].id, id, b)
        // Mermaid's subgraph statement value: its id, for the enclosing subgraph.
        val enclosing = if (blocks.isEmpty()) null else blocks[blocks.size - 1]
        enclosing?.add(id)
        addStatement(t.start, spanEnd, StatementKind.END, complete)
    }

    /**
     * Where the span of an `end` at [start] ends: after one separator character (white space or `;`), as
     * other statements' spans do, or right after `end` when something else follows. `end` needs no
     * separator: it is complete once any character after it is in the source.
     */
    private fun endSpanEnd(start: Int): Int {
        val after = start + 3
        if (after < virtualNewline && (text[after] == ';' || CharClasses.isJsSpace(text[after]))) return after + 1
        return after
    }

    private fun cycleWarning(parent: String, child: String, b: Block) {
        val message = "Subgraph '${quote(parent)}' lists '${quote(child)}', which contains it; '${quote(child)}' is not put inside '${quote(parent)}'"
        diagnostics.add(Diagnostic(DiagnosticCode.SUBGRAPH_CYCLE, Severity.WARNING, message, range(b.start, b.headerEnd)))
    }

    /** True if cluster [a] is [x] or one of its ancestors. At most the depth limit steps. */
    private fun isAncestorOrSelf(a: Int, x: Int): Boolean {
        var p = x
        while (p >= 0) {
            if (p == a) return true
            p = clusters[p].parent
        }
        return false
    }

    /** Cluster [x]'s depth: 1 at the top level. At most the depth limit steps. */
    private fun depthOf(x: Int): Int {
        var d = 0
        var p = x
        while (p >= 0) {
            d++
            p = clusters[p].parent
        }
        return d
    }

    /** `direction`: sets the innermost block's direction (the last one wins); outside a block it does nothing, as in Mermaid. */
    private fun commitDirection(t: Token) {
        val block = if (blocks.isEmpty()) null else blocks[blocks.size - 1]
        if (block != null) block.direction = pendingDirection
        // The token runs to the line end; the span takes the newline.
        addStatement(statementStart, t.end + 1, StatementKind.DIRECTION, t.end < virtualNewline)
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

    /**
     * A class's declarations, appended in chunks of [CHUNK] rather than one array: a class named thousands
     * of times holds millions of them, and the JVM zeroes a new array in one step as it makes it (36
     * million references, 144 MB, took 13 ms of CPU time on CI's runners without a check), where a chunk
     * is made between two of the checks adding them makes. Swift's array is mapped as it is filled, so
     * FlowParser.swift keeps one, made its final size first.
     */
    private class ChunkedList : AbstractList<String>(), RandomAccess {
        private val chunks = ArrayList<ArrayList<String>>()
        private var count = 0

        override val size: Int get() = count

        override fun get(index: Int): String {
            if (index < 0 || index >= count) throw IndexOutOfBoundsException("Index $index, size $count")
            return chunks[index ushr SHIFT][index and (CHUNK - 1)]
        }

        fun addAll(items: List<String>) {
            var from = 0
            while (from < items.size) {
                if (count and (CHUNK - 1) == 0) chunks.add(if (count == 0) ArrayList() else ArrayList(CHUNK))
                val n = minOf(items.size - from, CHUNK - (count and (CHUNK - 1)))
                chunks[chunks.size - 1].addAll(items.subList(from, from + n))
                count += n
                from += n
            }
        }

        private companion object {
            const val SHIFT = 16
            const val CHUNK = 1 shl SHIFT
        }
    }

    companion object {
        /** Tokens lexed inside one node list between two checks ([checkLong]). */
        const val CHECK_TOKENS = 64L

        /** Declarations a `classDef` stores between two checks. */
        const val CHECK_STORED = 4096L

        /** Trims as Mermaid does, then turns `<br>`, `<br/>` and `<br />` (any case) into `\n`. */
        fun cleanLabel(raw: String): String = MermaidLexing.breakLines(MermaidLexing.jsTrim(raw))
    }
}
