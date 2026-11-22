/// The flowchart parser: Mermaid 12.2.0's flow.jison grammar for the milestone 1 subset, written as
/// plain loops over `FlowLexer`'s tokens. No recursion; each statement is parsed into a pending list
/// and applied only when the whole statement is good, so lenient mode can skip it cleanly.
///
/// Supported: the `flowchart` / `graph` header with a direction; node ids; rectangle `[ ]`, round
/// `( )`, stadium `([ ])`, diamond `{ }` and circle `(( ))` nodes with plain or quoted labels; solid,
/// dotted and thick links with or without an arrow head, any length, with `|label|` or `-- label -->`
/// labels; chains; `;` and newlines; `%%` comments; `subgraph` … `end` blocks, nested, and `direction`
/// statements; Markdown string labels; `classDef`, `class`, `:::`, `style`, `linkStyle`, `click`,
/// `accTitle` and `accDescr` statements; frontmatter and `%%{init}%%` directives (`ConfigReader`).
/// Anything else is reported with an `MF2xxx` code.
///
/// Subgraphs follow Mermaid's FlowDB.addSubGraph. The `subgraph` line, each statement inside and the
/// `end` are statements of their own here (Mermaid's grammar makes the whole block one statement), so
/// lenient mode skips a bad line inside a block alone. A block collects the ids its own statements
/// mention, and a nested block's id; at its `end` it claims those not claimed by a cluster before
/// (so an inner block, which closes first, wins, and a node listed in two separate blocks stays in the
/// first) and becomes a cluster, or adds to the cluster with the same id. An id that a cluster claims
/// and that is (or later becomes) a cluster puts that cluster inside it.
///
/// Node and cluster ids are compared by UTF-16 code units (`[UInt16]` keys), as Kotlin and JavaScript compare
/// strings, never by Swift's `String ==`, which treats canonically equivalent ids as equal.
///
/// Port changes line by line to `FlowParser.kt`.
final class FlowParser {
    /// A node as one statement mentions it. Offsets are in the cleaned text. `markdown` is a Markdown
    /// label's source (then `label` is the text as drawn, styled by `spans`); `styleClass` is a `:::` class.
    private struct VertexRef {
        let id: String
        /// `id` as UTF-16 code units, the key for node and edge lookups.
        let key: [UInt16]
        let label: String?
        let shape: NodeShape?
        let start: Int
        let end: Int
        var markdown: String?
        var spans: [TextSpan] = []
        var styleClass: [UInt16]?
    }

    /// A link. An inline label (`-- text -->`) is kept as its range, `labelStart` to `labelEnd`, and cleaned
    /// only when the statement is applied: it can run over many lines to a link far ahead, and lenient
    /// recovery meets it again on every one of them. `label` is the pipe label; `labelStart` is -1 without
    /// an inline label. `labelQuoted` is true for an inline label in quotes; `markdown` for a Markdown
    /// label (pipe or inline), whose source `label` or the range holds.
    private struct LinkInfo {
        let stroke: EdgeStroke
        let head: EdgeHead
        let length: Int
        let label: String?
        let labelStart: Int
        let labelEnd: Int
        let labelQuoted: Bool
        var markdown = false
    }

    private struct EdgeRef {
        let from: VertexRef
        let to: VertexRef
        let link: LinkInfo
    }

    private struct NodeEntry {
        let id: String
        /// `id` as UTF-16 code units.
        let key: [UInt16]
        var label: String
        var shape: NodeShape
        var start: Int
        var end: Int
        var markdown: String?
        var spans: [TextSpan] = []
        var classes: [String] = []
        var styles: [String] = []
        var link: String?
        var linkTarget: String?
        var callback: String?
        var callbackArgs: [String] = []
        var clicked = false
    }

    /// Mermaid's destructured link: type such as `arrow_point`, stroke such as `normal`.
    private struct MermaidLink {
        var type: String
        var stroke: String
        var length: Int
    }

    private struct Failure {
        let code: DiagnosticCode
        let message: String
        let start: Int
        let end: Int
    }

    /// Where a failed statement stood when it failed: its failure, the lexer and the peeked token.
    private final class FailedStatement {
        let failure: Failure
        let lexer: [Int]
        let peeked: Token?

        init(_ failure: Failure, _ lexer: [Int], _ peeked: Token?) {
            self.failure = failure
            self.lexer = lexer
            self.peeked = peeked
        }
    }

    /// A node of a failed statement: its id token, lexed with an empty lexer stack.
    private struct FailedNode {
        let statement: FailedStatement
        let type: Tok
        let end: Int
    }

    /// An open `subgraph` block. `explicitId` is nil when Mermaid makes the id up (`subGraph` + n, known
    /// only at `end`). `name` is the id or title, for messages. A `skipped` block (its `subgraph` line
    /// was bad, lenient mode) makes no cluster: at its `end` its ids go to the enclosing block.
    private final class Block {
        let explicitId: [UInt16]?
        let title: String
        let name: [UInt16]
        let start: Int
        let headerEnd: Int
        let skipped: Bool
        let markdown: String?
        let spans: [TextSpan]
        /// The ids its statements mention and its nested blocks' ids, in order, each once.
        private(set) var members: [[UInt16]] = []
        private var memberSet = Set<[UInt16]>() // lookup only, never iterated
        var direction: FlowDirection?

        init(
            _ explicitId: [UInt16]?, _ title: String, _ name: [UInt16], _ start: Int, _ headerEnd: Int, _ skipped: Bool,
            _ markdown: String? = nil, _ spans: [TextSpan] = []
        ) {
            self.explicitId = explicitId
            self.title = title
            self.name = name
            self.start = start
            self.headerEnd = headerEnd
            self.skipped = skipped
            self.markdown = markdown
            self.spans = spans
        }

        func add(_ id: [UInt16]) {
            if memberSet.insert(id).inserted { members.append(id) }
        }
    }

    /// A cluster: `members` are the ids it claimed, in order. `parent` is an index into `clusters` or -1;
    /// `height` is how many levels its subtree has (1 with no child clusters). `start` to `end` is its
    /// first block, `subgraph` to the end of `end`.
    private final class ClusterEntry {
        let id: [UInt16]
        let title: String
        let direction: FlowDirection?
        let start: Int
        let end: Int
        var members: [[UInt16]] = []
        var parent = -1
        var height = 1
        var markdown: String?
        var spans: [TextSpan] = []

        /// The classes given to the subgraph itself (Mermaid's `subGraph.classes`).
        var classes: [String] = []

        init(_ id: [UInt16], _ title: String, _ direction: FlowDirection?, _ start: Int, _ end: Int) {
            self.id = id
            self.title = title
            self.direction = direction
            self.start = start
            self.end = end
        }
    }

    private let source: [UInt16]
    private let mode: ParseMode
    private let limits: Limits
    private let control: Control

    private var diagnostics: [Diagnostic] = []
    private var statements: [StatementSpan] = []
    private var src: FlowSource?
    private var text: [UInt16] = []
    private var lexer = FlowLexer(Array("\n".utf16))
    private var virtualNewline = 0
    private var peeked: Token?

    /// Tokens lexed so far, and how many of them `control` has been charged for.
    private var lexed = 0
    private var charged = 0

    private var direction = FlowDirection.tb
    private var nodes: [NodeEntry] = []
    private var nodeIndex: [[UInt16]: Int] = [:]
    private var edges: [FlowEdge] = []
    private var edgeCounts: [[UInt16]: Int] = [:]

    // Styles, classes and clicks (Mermaid's FlowDB): per edge, its Mermaid id (`L_A_B_0`, for `class`),
    // classes, `linkStyle` declarations and curve; the class definitions in order; `linkStyle default`;
    // tooltips by id; accessibility; and what the frontmatter and directives say.
    private var edgeDbIds: [[UInt16]] = []
    private var edgeDbIndex: [[UInt16]: Int] = [:] // lookup only, never iterated
    private var edgeClasses: [[String]] = []
    private var edgeStyles: [[String]] = []
    private var edgeInterpolate: [String?] = []
    private var classDefIds: [[UInt16]] = []
    private var classDefStyles: [[String]] = []
    private var classDefTextStyles: [[String]] = []
    private var classDefIndex: [[UInt16]: Int] = [:] // lookup only, never iterated
    private var defaultEdgeStyles: [String] = []
    private var defaultInterpolate: String?
    private var tooltips: [[UInt16]: String] = [:] // lookup only, never iterated
    private var accTitle: String?
    private var accDescr: String?
    private var title: String?
    private var config = FlowConfig.default

    // Subgraphs: the open blocks (innermost last), how many of them are not skipped, the clusters in
    // the order they closed, and which cluster claimed each id. subCount is Mermaid's: every closed
    // block counts, so `subGraph` + subCount is the next made-up id.
    private var blocks: [Block] = []
    private var openDepth = 0
    private var clusters: [ClusterEntry] = []
    private var clusterIndex: [[UInt16]: Int] = [:] // lookup only, never iterated
    private var owner: [[UInt16]: Int] = [:] // lookup only, never iterated
    private var subCount = 0

    /// Parsing has ended: a strict-mode error, a limit, or a fatal error.
    private var stopped = false

    /// The model is nil: a strict-mode error or a fatal error.
    private var rejected = false

    // The statement being parsed.
    private var statementStart = 0
    private var refs: [VertexRef] = []
    private var pendingEdges: [EdgeRef] = []
    private var failure: Failure?
    private var pendingKind = StatementKind.graph

    // A `subgraph` line being parsed: its id (nil for a made-up one), title (the Markdown source for a
    // Markdown title), and where its header ends.
    private var pendingId: [UInt16]?
    private var pendingTitle = ""
    private var pendingTitleMarkdown: String?
    private var pendingHeaderEnd = 0

    // A `direction` statement being parsed.
    private var pendingDirection = FlowDirection.tb

    // A `style`, `classDef`, `class`, `linkStyle`, `click` or accessibility statement being parsed.
    private var pendingStyle: StyleStatement?

    // The Markdown source of the label parseLabel last read, or nil for plain text.
    private var labelMarkdown: String?

    // Lenient recovery cuts a failed statement at its first line end and parses the next line. A
    // statement can run on over many lines (a link takes the line break after it), so a long chain
    // that fails at its end would be parsed again from every one of its lines: quadratic time. But a
    // statement that reaches a node where a failed statement had a node, with an empty lexer stack,
    // reads the same tokens from there on and fails the same way. So the parser remembers the nodes of
    // failed statements and, when it reaches one again, goes straight to that failure.
    private var nodeStarts: [Token] = []
    private var failedNodes: [Int: FailedNode] = [:] // lookup only, never iterated

    /// An index was out of range here, in the lexer or in the source: a bug. Kotlin throws there and its
    /// entry point reports MF9001; ``Merfolk/parse(_:mode:)`` does the same when this is set.
    private var fault = false

    var faulted: Bool { fault || lexer.faulted || (src?.faulted ?? false) }

    init(_ source: String, _ mode: ParseMode, _ limits: Limits, _ control: Control = Control()) {
        self.source = Array(source.utf16)
        self.mode = mode
        self.limits = limits
        self.control = control
    }

    func parse() -> ParseResult {
        if source.count > limits.maxSourceLength {
            let message = "The source is \(source.count) characters long; the limit is \(limits.maxSourceLength)"
            let range = FlowParser.plainRange(source, limits.maxSourceLength, source.count)
            diagnostics.append(Diagnostic(code: .sourceTooLong, severity: .error, message: message, range: range))
            return ParseResult(model: nil, diagnostics: diagnostics, statements: statements)
        }
        let s = FlowSource(source)
        src = s
        text = s.text
        virtualNewline = s.virtualNewline
        lexer = FlowLexer(text, strict: mode == .strict)

        readConfig(s)
        if !stopped { parseHeader() }
        while !stopped && !faulted {
            // One check per statement loop step: the tokens lexed since the last check, plus one.
            if !control.charge(lexed - charged + 1) {
                stopForControl()
                break
            }
            charged = lexed
            let t = peek()
            if t.type == .EOF { break }
            if t.type == .NEWLINE || t.type == .SEMI || t.type == .SPACE {
                consume()
                continue
            }
            parseStatement()
        }
        if !stopped { reportUnclosedBlocks() }

        var model: DiagramModel?
        if !rejected { model = .flowchart(buildModel()) }
        return ParseResult(model: model, diagnostics: diagnostics, statements: statements)
    }

    /// The model. A node whose id is a cluster's is left out: Mermaid draws the cluster in its place, and
    /// edges to that id go to the cluster. A cluster's children are the ids it claimed that are nodes, or
    /// clusters whose parent it is (a link left out by `subgraphCycle` is not).
    private func buildModel() -> FlowchartModel {
        var list: [FlowNode] = []
        list.reserveCapacity(nodes.count)
        for e in nodes {
            if clusterIndex[e.key] != nil { continue }
            let parent = owner[e.key].map { utf16String(cluster($0).id) }
            let click: FlowClick? = e.clicked && (e.link != nil || e.callback != nil)
                ? FlowClick(link: e.link, target: e.linkTarget, callback: e.callback, callbackArgs: e.callbackArgs) : nil
            list.append(FlowNode(
                id: e.id, elementId: "node:" + e.id, label: e.label, shape: e.shape, range: range(e.start, e.end), parent: parent,
                classes: e.classes, styles: e.styles, labelMarkdown: e.markdown, labelSpans: e.spans, click: click, tooltip: tooltips[e.key]
            ))
        }
        var edgeList: [FlowEdge] = []
        edgeList.reserveCapacity(edges.count)
        for i in 0..<edges.count {
            let e = edges[i]
            let classes = edgeClasses.checked(i, or: [], fault: &fault)
            let styles = edgeStyles.checked(i, or: [], fault: &fault)
            let interpolate = edgeInterpolate.checked(i, or: nil, fault: &fault)
            if classes.isEmpty && styles.isEmpty && interpolate == nil {
                edgeList.append(e)
            } else {
                edgeList.append(FlowEdge(
                    elementId: e.elementId, from: e.from, to: e.to, stroke: e.stroke, head: e.head, length: e.length, label: e.label,
                    range: e.range, classes: classes, styles: styles, interpolate: interpolate, labelMarkdown: e.labelMarkdown,
                    labelSpans: e.labelSpans
                ))
            }
        }
        var clusterList: [FlowCluster] = []
        clusterList.reserveCapacity(clusters.count)
        for i in clusters.indices {
            let c = cluster(i)
            var children: [String] = []
            children.reserveCapacity(c.members.count)
            for m in c.members {
                if let mi = clusterIndex[m] {
                    if cluster(mi).parent == i { children.append("cluster:" + utf16String(m)) }
                } else {
                    children.append("node:" + utf16String(m))
                }
            }
            let parent: String? = c.parent < 0 ? nil : utf16String(cluster(c.parent).id)
            let id = utf16String(c.id)
            // Mermaid draws a subgraph with the classes and styles of the node with its id, if there is one.
            var classes = c.classes
            var styles: [String] = []
            if let ni = nodeIndex[c.id] {
                let node = nodes.checked(ni, or: NodeEntry(id: "", key: [], label: "", shape: .rectangle, start: 0, end: 0), fault: &fault)
                classes = node.classes
                styles = node.styles
            }
            clusterList.append(FlowCluster(
                id: id, elementId: "cluster:" + id, title: c.title, parent: parent, direction: c.direction, children: children,
                range: range(c.start, c.end), classes: classes, styles: styles, titleMarkdown: c.markdown, titleSpans: c.spans
            ))
        }
        var defs: [FlowClassDef] = []
        for i in 0..<classDefIds.count {
            defs.append(FlowClassDef(
                id: utf16String(classDefIds[i]), styles: classDefStyles.checked(i, or: [], fault: &fault),
                textStyles: classDefTextStyles.checked(i, or: [], fault: &fault)
            ))
        }
        return FlowchartModel(
            direction: direction, nodes: list, edges: edgeList, clusters: clusterList, classDefs: defs,
            defaultEdgeStyles: defaultEdgeStyles, defaultInterpolate: defaultInterpolate, accTitle: accTitle, accDescr: accDescr,
            title: title, config: config
        )
    }

    /// The input ended inside blocks: one problem for each (outermost first) whose `subgraph` line was good.
    private func reportUnclosedBlocks() {
        for b in blocks {
            if b.skipped { continue }
            problem(.unterminated, "Subgraph '\(quote(b.name))' is not closed with 'end' before the end of the input", b.start, text.count)
            if stopped { return }
        }
    }

    /// `clusters[i]`, checked: out of range, a detached entry (no parent, so walks up end) with `fault` set.
    private func cluster(_ i: Int) -> ClusterEntry {
        if i >= 0 && i < clusters.count { return clusters[i] }
        fault = true
        return ClusterEntry([], "", nil, 0, 0)
    }

    /// One end of a (start, end) pair from `FlowSource`.
    private func pair(_ p: [Int], _ i: Int) -> Int { p.checked(i, or: 0, fault: &fault) }

    // ---- Tokens ----

    private func peek() -> Token {
        if let t = peeked { return t }
        let next = lexer.next()
        lexed += 1
        peeked = next
        return next
    }

    @discardableResult
    private func consume() -> Token {
        let t = peek()
        peeked = nil
        return t
    }

    private func range(_ start: Int, _ end: Int) -> SourceRange {
        guard let s = src else { return SourceRange(start: 0, end: 0, startLine: 1, startColumn: 1, endLine: 1, endColumn: 1) }
        return s.range(start, end)
    }

    private func units(_ start: Int, _ end: Int) -> [UInt16] { text.checkedSlice(start, end, fault: &fault) }

    private func slice(_ start: Int, _ end: Int) -> String { utf16String(units(start, end)) }

    /// `text[i]`, checked.
    private func char(_ i: Int) -> UInt16 { text.checked(i, or: 0, fault: &fault) }

    /// `end`, moved back by one if it would cut a surrogate pair in `text` in half.
    private func codePointEnd(_ start: Int, _ end: Int) -> Int {
        if end > start && end < text.count && UTF16.isLeadSurrogate(char(end - 1)) && UTF16.isTrailSurrogate(char(end)) {
            return end - 1
        }
        return end
    }

    // ---- Diagnostics ----

    /// A problem whose severity depends on the mode: an error that stops strict mode, or a lenient warning.
    private func problemAt(_ code: DiagnosticCode, _ message: String, _ at: SourceRange) {
        if mode == .strict {
            diagnostics.append(Diagnostic(code: code, severity: .error, message: message, range: at))
            stopped = true
            rejected = true
        } else {
            diagnostics.append(Diagnostic(code: code, severity: .warning, message: message, range: at))
        }
    }

    private func problem(_ code: DiagnosticCode, _ message: String, _ start: Int, _ end: Int) {
        problemAt(code, message, range(start, end))
    }

    /// An error in either mode that ends parsing. `reject` also drops the model.
    private func fatal(_ code: DiagnosticCode, _ message: String, _ start: Int, _ end: Int, _ reject: Bool) {
        diagnostics.append(Diagnostic(code: code, severity: .error, message: message, range: range(start, end)))
        stopped = true
        if reject { rejected = true }
    }

    /// `control` said stop: an error in either mode, and no model (a cut-short model is never shown).
    private func stopForControl() {
        diagnostics.append(Merfolk.stopDiagnostic(control))
        stopped = true
        rejected = true
    }

    @discardableResult
    private func fail(_ code: DiagnosticCode, _ message: String, _ start: Int, _ end: Int) -> Bool {
        if failure == nil { failure = Failure(code: code, message: message, start: start, end: end) }
        return false
    }

    @discardableResult
    private func failToken(_ code: DiagnosticCode, _ message: String, _ t: Token) -> Bool {
        let r = trimmed(t)
        return fail(code, message, r.start, r.end)
    }

    /// `t`'s range without surrounding white space (link tokens carry it), but never empty.
    private func trimmed(_ t: Token) -> (start: Int, end: Int) {
        var s = t.start
        var e = t.end
        while s < e && CharClasses.isJsSpace(char(s)) { s += 1 }
        while e > s && CharClasses.isJsSpace(char(e - 1)) { e -= 1 }
        if s == e {
            s = t.start
            e = t.end > t.start ? t.start + 1 : t.end
        }
        return (s, e)
    }

    /// `s` cut at 24 UTF-16 units (not inside a surrogate pair), with `…` when cut, for messages.
    private func quote(_ s: [UInt16]) -> String {
        if s.count <= 24 { return utf16String(s) }
        var end = 24
        if UTF16.isLeadSurrogate(s.checked(end - 1, or: 0, fault: &fault)) && UTF16.isTrailSurrogate(s.checked(end, or: 0, fault: &fault)) {
            end -= 1
        }
        return utf16String(s.checkedSlice(0, end, fault: &fault)) + "…"
    }

    private func describe(_ t: Token) -> String {
        switch t.type {
        case .EOF: return "the end of the input"
        case .NEWLINE: return "a line break"
        case .SPACE: return "a space"
        case .TEXT, .EDGE_TEXT: return "text"
        case .STR: return "a string"
        default:
            let r = trimmed(t)
            let end = codePointEnd(r.start, min(r.end, r.start + 24))
            return "'" + slice(r.start, end) + (end < r.end ? "…" : "") + "'"
        }
    }

    /// Fails on an unexpected token, choosing the most helpful code. `expected` completes "Expected …".
    @discardableResult
    private func failUnexpected(_ t: Token, _ expected: String) -> Bool {
        switch t.type {
        case .ERROR: return failUnrecognized(t)
        case .EOF: if lexer.state() != .INITIAL { return failUnterminated(statementStart) }
        default: break
        }
        return failToken(.unexpectedToken, "Expected \(expected), found \(describe(t))", t)
    }

    private func failUnrecognized(_ t: Token) -> Bool {
        let snippetUnits = units(t.start, t.end)
        let snippet = utf16String(snippetUnits)
        if snippetUnits.first == ch("#") && snippetUnits.last == ch(";") && snippetUnits.count > 2 {
            return failToken(.unrecognizedText, "Entity codes such as '\(snippet)' are only allowed in labels", t)
        }
        return failToken(.unrecognizedText, "Unrecognized text '\(snippet)'", t)
    }

    /// The input ended inside something that was opened at `openStart`.
    @discardableResult
    private func failUnterminated(_ openStart: Int) -> Bool {
        let what: String
        switch lexer.state() {
        case .STRING: what = "A string (\") is not closed"
        case .EDGE_TEXT, .THICK_EDGE_TEXT, .DOTTED_EDGE_TEXT: what = "An edge label is not closed with a link such as '-->'"
        case .MD_STRING: what = "A markdown string is not closed"
        case .CALLBACK_NAME, .CALLBACK_ARGS: what = "A click callback is not closed with ')'"
        case .ACC_DESCR_MULTILINE: what = "An accessibility description is not closed with '}'"
        default: what = "A label is not closed"
        }
        return fail(.unterminated, "\(what) before the end of the input", openStart, text.count)
    }

    // ---- Header ----

    private func parseHeader() {
        let graph = peek()
        if !(FlowSource.startsWith(text, "graph", 0) || FlowSource.startsWith(text, "flowchart", 0)) || graph.type != .GRAPH {
            var end = 0
            while end < text.count - 1 && char(end) != ch("\n") { end += 1 }
            let first = end > 0 ? "found '" + slice(0, codePointEnd(0, min(end, 24))) + "'" : "the source is empty"
            fatal(.notAFlowchart, "Expected a 'flowchart' or 'graph' header; \(first)", 0, end, true)
            return
        }
        consume()
        let headerStart = graph.start
        if slice(graph.start, graph.end) != "graph" && slice(graph.start, graph.end) != "flowchart" {
            problem(.unsupportedSyntax, "'\(slice(graph.start, graph.end))' is not supported yet; it is read as 'flowchart'", graph.start, graph.end)
            if stopped { return }
        }
        let d = consume()
        if d.type == .NODIR {
            direction = .tb
            let newline = FlowSource.indexOf(text, ch("\n"), d.start)
            addStatement(headerStart, newline + 1, .header, newline < virtualNewline)
            return
        }
        if d.type != .DIR {
            problem(.invalidDirection, "Unknown direction \(describe(d)); use TB, TD, BT, LR or RL", d.start, d.end)
            if stopped { return }
            // Lenient: top to bottom, and skip the rest of the header line.
            direction = .tb
            let newline = FlowSource.indexOf(text, ch("\n"), d.start)
            lexer.reset(newline + 1)
            peeked = nil
            addStatement(headerStart, newline + 1, .header, newline < virtualNewline)
            return
        }
        let value = FlowParser.jsTrim(units(d.start, d.end))
        if value == Array("BR".utf16) {
            problem(.unsupportedSyntax, "Direction BR is not supported yet; using TB", d.end - 2, d.end)
            if stopped { return }
            direction = .tb
        } else {
            direction = headerDirection(value)
        }
        // FirstStmtSeparator: ';', a newline, or spaces then a newline.
        var sep = consume()
        var ok = sep.type == .SEMI || sep.type == .NEWLINE
        if sep.type == .SPACE {
            sep = consume()
            ok = sep.type == .NEWLINE
        }
        if ok {
            addStatement(headerStart, sep.start + 1, .header, sep.start < virtualNewline)
            return
        }
        // Lenient: the header ends at the direction and the offending token starts the next statement.
        failure = nil
        failUnexpected(sep, "a line break or ';' after the header")
        let f = failure
        failure = nil
        if let f { problem(f.code, f.message, f.start, f.end) }
        if stopped { return }
        peeked = sep
        addStatement(headerStart, d.end, .header, true)
    }

    /// Mermaid's setDirection.
    private func headerDirection(_ value: [UInt16]) -> FlowDirection {
        if value.contains(ch("<")) { return .rl }
        if value.contains(ch("^")) { return .bt }
        if value.contains(ch(">")) { return .lr }
        if value == Array("v".utf16) { return .tb }
        if value == Array("LR".utf16) { return .lr }
        if value == Array("RL".utf16) { return .rl }
        if value == Array("BT".utf16) { return .bt }
        return .tb
    }

    // ---- Statements ----

    private func addStatement(_ start: Int, _ end: Int, _ kind: StatementKind, _ complete: Bool) {
        statements.append(StatementSpan(range: range(start, end), kind: kind, complete: complete))
    }

    private func parseStatement() {
        statementStart = trimmed(peek()).start
        failure = nil
        refs.removeAll()
        pendingEdges.removeAll()
        nodeStarts.removeAll()
        guard let sep = parseStatementBody() else {
            if pendingKind == .end {
                // A stray `end`: its token took the white space after it, newlines too, so the usual
                // recovery would think it runs past its line. Skip just the `end`.
                guard let f = failure else { return }
                failure = nil
                problem(f.code, f.message, f.start, f.end)
                if !stopped { addStatement(statementStart, endSpanEnd(statementStart), .skipped, statementStart + 3 < virtualNewline) }
                return
            }
            if let f = failure {
                let failed = FailedStatement(f, lexer.snapshot(), peeked)
                for t in nodeStarts { failedNodes[t.start] = FailedNode(statement: failed, type: t.type, end: t.end) }
            }
            recover()
            // A bad `subgraph` line still opens a block, so its `end` closes it and not an outer one.
            if pendingKind == .subgraph && !stopped {
                blocks.append(Block(nil, "", [], statementStart, statementStart + 8, true))
            }
            return
        }
        switch pendingKind {
        case .subgraph: commitSubgraph(sep)
        case .end: commitEnd(sep)
        case .direction: commitDirection(sep)
        case .style, .click, .accessibility: commitStyleStatement(sep)
        default: commit(sep)
        }
    }

    /// Parses one statement and sets `pendingKind`. Returns its separator (for `end` and `direction`,
    /// which need none, the statement's token), or nil with `failure` set.
    private func parseStatementBody() -> Token? {
        let t = peek()
        switch t.type {
        case .SUBGRAPH:
            pendingKind = .subgraph
            return parseSubgraphHeader()
        case .END:
            pendingKind = .end
            consume()
            if blocks.isEmpty {
                failToken(.unexpectedToken, "'end' has no subgraph to close", t)
                return nil
            }
            return t
        case .DIRECTION:
            pendingKind = .direction
            // Rules 56–60 are TB, BT, RL, LR, TD; TD is stored as TB.
            switch lexer.directionRule {
            case 1: pendingDirection = .bt
            case 2: pendingDirection = .rl
            case 3: pendingDirection = .lr
            default: pendingDirection = .tb
            }
            return consume()
        case .STYLE, .CLASSDEF, .CLASS, .LINKSTYLE:
            pendingKind = .style
            return parseStyleStatement()
        case .CLICK:
            pendingKind = .click
            return parseClickStatement()
        case .ACC_TITLE, .ACC_DESCR, .ACC_DESCR_MULTILINE:
            pendingKind = .accessibility
            return parseAccessibilityStatement()
        default:
            pendingKind = .graph
        }
        if !parseVertexStatement() { return nil }
        return consume()
    }

    /// Mermaid's textNoTagsToken: what a subgraph id or title without brackets is made of.
    private func isTextNoTagsToken(_ type: Tok) -> Bool {
        switch type {
        case .NUM, .NODE_STRING, .SPACE, .MINUS, .AMP, .UNICODE_TEXT, .COLON, .MULT, .BRKT,
             .STYLE, .LINKSTYLE, .CLASSDEF, .CLASS, .CLICK, .GRAPH, .DIR, .SUBGRAPH, .END,
             .DOWN, .UP, .START_LINK:
            return true
        default:
            return false
        }
    }

    /// `subgraph SPACE textNoTags separator` or `subgraph SPACE textNoTags SQS text SQE separator`. Sets
    /// `pendingId`, `pendingTitle` and `pendingHeaderEnd`; returns the separator (consumed).
    ///
    /// As in FlowDB.addSubGraph: with brackets, the id is the text before them, trimmed, and the title the
    /// text inside. Without, the text is the title, and the id too unless it holds white space (a
    /// trailing space counts), when Mermaid makes one up. `textNoTags` is one or more of its tokens, or
    /// a string followed by any of them.
    private func parseSubgraphHeader() -> Token? {
        let keyword = consume()
        let space = peek()
        if space.type != .SPACE {
            if isSeparator(space.type) {
                failToken(.unexpectedToken, "Expected a subgraph id or title after 'subgraph', found \(describe(space))", space)
            } else {
                failUnexpected(space, "a space and a subgraph id or title after 'subgraph'")
            }
            return nil
        }
        consume()
        let first = peek()
        var raw: [UInt16] = []
        var headerEnd = keyword.end
        var markdown = false
        pendingTitleMarkdown = nil
        if first.type == .STR {
            consume()
            raw.append(contentsOf: units(first.start, first.end))
            headerEnd = min(first.end + 1, text.count)
        } else if first.type == .MD_START {
            consume()
            let md = peek()
            if md.type != .MD_STR {
                failUnexpected(md, "Markdown text")
                return nil
            }
            consume()
            raw.append(contentsOf: units(md.start, md.end))
            headerEnd = min(md.end + 2, text.count)
            markdown = true
        } else if isTextNoTagsToken(first.type) {
            // The loop below takes it.
        } else {
            if isSeparator(first.type) && first.type != .EOF {
                failToken(.unexpectedToken, "Expected a subgraph id or title after 'subgraph', found \(describe(first))", first)
            } else {
                failUnexpected(first, "a subgraph id or title")
            }
            return nil
        }
        while isTextNoTagsToken(peek().type) {
            let t = consume()
            raw.append(contentsOf: units(t.start, t.end))
            if t.type != .SPACE { headerEnd = t.end }
        }
        let next = peek()
        if next.type == .SQS {
            consume()
            guard let title = parseLabel() else { return nil }
            pendingTitle = title
            if let titleMarkdown = labelMarkdown {
                pendingTitleMarkdown = titleMarkdown
                pendingTitle = titleMarkdown
            }
            guard let e = expect(.SQE, next, "']'") else { return nil }
            headerEnd = e
            pendingId = FlowParser.jsTrim(raw)
            let sep = peek()
            if !isSeparator(sep.type) {
                failUnexpected(sep, "a line break or ';' after the subgraph title")
                return nil
            }
        } else if isSeparator(next.type) {
            if next.type == .EOF && lexer.state() != .INITIAL {
                failUnterminated(statementStart)
                return nil
            }
            var hasSpace = false
            for c in raw where CharClasses.isJsSpace(c) {
                hasSpace = true
            }
            pendingId = hasSpace ? nil : raw
            pendingTitle = FlowParser.cleanLabel(raw)
            if markdown { pendingTitleMarkdown = utf16String(FlowParser.jsTrim(raw)) }
        } else {
            failUnexpected(next, "a line break, ';' or '[' after the subgraph id")
            return nil
        }
        pendingHeaderEnd = headerEnd
        return consume()
    }

    /// A token that starts a statement other than a vertex statement, so it cannot be a node id.
    private func isStatementKeyword(_ type: Tok) -> Bool {
        switch type {
        case .STYLE, .LINKSTYLE, .CLASSDEF, .CLASS, .CLICK, .CALLBACK, .ACC_TITLE, .ACC_DESCR, .ACC_DESCR_MULTILINE: return true
        default: return false
        }
    }

    private func isSeparator(_ type: Tok) -> Bool { type == .NEWLINE || type == .SEMI || type == .EOF }

    /// `vertex (link vertex)*`, then optional spaces; leaves the separator unconsumed.
    private func parseVertexStatement() -> Bool {
        guard var prev = parseVertex() else { return false }
        refs.append(prev)
        while true {
            let t = peek()
            if isSeparator(t.type) { return true }
            if t.type == .SPACE {
                consume()
                let u = peek()
                if isSeparator(u.type) { return true }
                return failAfterVertex(u)
            }
            if t.type == .LINK || t.type == .START_LINK {
                guard let link = parseLink() else { return false }
                guard let next = parseVertex() else { return false }
                refs.append(next)
                pendingEdges.append(EdgeRef(from: prev, to: next, link: link))
                prev = next
                continue
            }
            return failAfterVertex(t)
        }
    }

    private func failAfterVertex(_ t: Token) -> Bool {
        switch t.type {
        case .AMP: return failToken(.unsupportedSyntax, "Node lists with '&' are not supported yet", t)
        case .SHAPE_DATA: return failToken(.unsupportedSyntax, "Shape data '@{ }' is not supported yet", t)
        case .LINK_ID: return failToken(.unsupportedEdge, "Edge ids such as 'e1@' are not supported yet", t)
        default: return failUnexpected(t, "a link, ';' or a line break")
        }
    }

    private func isIdToken(_ type: Tok) -> Bool {
        switch type {
        case .NUM, .NODE_STRING, .DOWN, .MINUS, .DEFAULT, .COMMA, .COLON, .AMP, .BRKT, .MULT, .UNICODE_TEXT: return true
        default: return false
        }
    }

    /// `idString` and an optional shape with its label.
    private func parseVertex() -> VertexRef? {
        let t = peek()
        // Id tokens never change the lexer stack, so it was empty before this one too.
        if isIdToken(t.type) && lexer.depth == 0 {
            if let known = failedNodes[t.start], known.type == t.type, known.end == t.end {
                failure = known.statement.failure
                lexer.restore(known.statement.lexer)
                peeked = known.statement.peeked
                return nil
            }
            nodeStarts.append(t)
        }
        if !isIdToken(t.type) {
            if t.type == .LINK_ID {
                // Mermaid lexes any run of text up to an '@' as an edge id, which cannot start a node.
                failToken(.unexpectedToken, "Expected a node id, found \(describe(t)); '@' outside quotes marks an edge id", t)
            } else if isStatementKeyword(t.type) || t.type == .GRAPH || t.type == .LINK_TARGET ||
                t.type == .HREF || t.type == .INTERPOLATE || t.type == .SUBGRAPH || t.type == .END ||
                t.type == .DIRECTION {
                failToken(.unexpectedToken, "\(describe(t)) is a keyword and cannot be a node id", t)
            } else {
                failUnexpected(t, "a node id")
            }
            return nil
        }
        let start = t.start
        var end = t.end
        consume()
        while isIdToken(peek().type) { end = consume().end }
        let key = units(start, end)
        let id = utf16String(key)

        let open = peek()
        let shape: NodeShape
        let label: String
        labelMarkdown = nil
        switch open.type {
        case .SQS:
            consume()
            guard let l = parseLabel() else { return nil }
            label = l
            guard let e = expect(.SQE, open, "']'") else { return nil }
            end = e
            shape = .rectangle
        case .PS:
            consume()
            if peek().type == .PS {
                consume()
                guard let l = parseLabel() else { return nil }
                label = l
                guard expect(.PE, open, "')'") != nil else { return nil }
                guard let e = expect(.PE, open, "')'") else { return nil }
                end = e
                shape = .circle
            } else {
                guard let l = parseLabel() else { return nil }
                label = l
                guard let e = expect(.PE, open, "')'") else { return nil }
                end = e
                shape = .round
            }
        case .STADIUMSTART:
            consume()
            guard let l = parseLabel() else { return nil }
            label = l
            guard let e = expect(.STADIUMEND, open, "'])'") else { return nil }
            end = e
            shape = .stadium
        case .DIAMOND_START:
            consume()
            if peek().type == .DIAMOND_START {
                fail(.unsupportedShape, "Hexagon nodes {{ }} are not supported yet", open.start, peek().end)
                return nil
            }
            guard let l = parseLabel() else { return nil }
            label = l
            guard let e = expect(.DIAMOND_STOP, open, "'}'") else { return nil }
            end = e
            shape = .diamond
        default:
            if let unsupported = unsupportedShape(open.type) {
                failToken(.unsupportedShape, "\(unsupported) not supported yet", open)
                return nil
            }
            let styleClass = parseStyleClass()
            if failure != nil { return nil }
            return VertexRef(id: id, key: key, label: nil, shape: nil, start: start, end: end, styleClass: styleClass)
        }
        let markdown = labelMarkdown
        let styleClass = parseStyleClass()
        if failure != nil { return nil }
        if let markdown {
            let drawn = MarkdownLabel.parse(FlowParser.cleanLabel(Array(markdown.utf16)))
            return VertexRef(
                id: id, key: key, label: drawn.text, shape: shape, start: start, end: end, markdown: markdown, spans: drawn.spans,
                styleClass: styleClass
            )
        }
        return VertexRef(id: id, key: key, label: label, shape: shape, start: start, end: end, styleClass: styleClass)
    }

    /// `vertex STYLE_SEPARATOR idString`: the class after `:::`, or nil when there is none (or with `failure` set).
    private func parseStyleClass() -> [UInt16]? {
        if peek().type != .STYLE_SEPARATOR { return nil }
        consume()
        let t = peek()
        if !isIdToken(t.type) {
            failUnexpected(t, "a class name after ':::'")
            return nil
        }
        let start = t.start
        var end = consume().end
        while isIdToken(peek().type) { end = consume().end }
        return units(start, end)
    }

    private func unsupportedShape(_ type: Tok) -> String? {
        switch type {
        case .DOUBLECIRCLESTART: return "Double circle nodes ((( ))) are"
        case .ELLIPSE_START: return "Ellipse nodes (- -) are"
        case .SUBROUTINESTART: return "Subroutine nodes [[ ]] are"
        case .VERTEX_WITH_PROPS_START: return "Nodes with properties [| ] are"
        case .CYLINDERSTART: return "Cylinder nodes [( )] are"
        case .TAGEND: return "Asymmetric nodes > ] are"
        case .TRAPSTART, .INVTRAPSTART: return "Trapezoid and parallelogram nodes are"
        default: return nil
        }
    }

    /// Label text: one TEXT or one STR token, or a Markdown string (one MD_STR). For Markdown, `labelMarkdown`
    /// is set to its source, trimmed, and that is what is returned; otherwise it is nil.
    private func parseLabel() -> String? {
        labelMarkdown = nil
        let t = peek()
        if t.type == .TEXT || t.type == .STR {
            consume()
            return FlowParser.cleanLabel(units(t.start, t.end))
        }
        if t.type == .MD_START {
            consume()
            let md = peek()
            if md.type != .MD_STR {
                failUnexpected(md, "Markdown text")
                return nil
            }
            consume()
            let source = utf16String(FlowParser.jsTrim(units(md.start, md.end)))
            labelMarkdown = source
            return source
        }
        failUnexpected(t, "label text")
        return nil
    }

    /// Consumes a token of `type` and returns its end, or fails.
    private func expect(_ type: Tok, _ open: Token, _ what: String) -> Int? {
        let t = peek()
        if t.type == type {
            consume()
            return t.end
        }
        if t.type == .EOF {
            failUnterminated(open.start)
            return nil
        }
        failUnexpected(t, what)
        return nil
    }

    /// A link with its optional label. The current token is LINK or START_LINK.
    private func parseLink() -> LinkInfo? {
        let t = consume()
        var label: String?
        var labelStart = -1
        var labelEnd = -1
        var labelQuoted = false
        let info: MermaidLink
        let linkEnd: Int
        var markdown = false
        if t.type == .LINK {
            linkEnd = t.end
            if peek().type == .PIPE {
                let open = consume()
                guard let l = parseLabel() else { return nil }
                label = l
                markdown = labelMarkdown != nil
                guard expect(.PIPE, open, "'|'") != nil else { return nil }
                if peek().type == .SPACE { consume() }
            }
            info = destructLink(units(t.start, t.end), nil)
        } else {
            labelQuoted = peek().type == .STR
            markdown = peek().type == .MD_START
            guard let labelRange = parseEdgeLabel() else { return nil }
            let close = peek()
            if close.type != .LINK {
                if close.type == .EOF {
                    failUnterminated(t.start)
                } else {
                    failUnexpected(close, "a link such as '-->' to end the edge label")
                }
                return nil
            }
            consume()
            linkEnd = close.end
            labelStart = labelRange.start
            labelEnd = labelRange.end
            info = destructLink(units(close.start, close.end), units(t.start, t.end))
        }
        if let unsupported = unsupportedLink(info) {
            let r = trimmed(Token(.LINK, t.start, linkEnd))
            fail(.unsupportedEdge, unsupported, r.start, r.end)
            return nil
        }
        let stroke: EdgeStroke = info.stroke == "thick" ? .thick : info.stroke == "dotted" ? .dotted : .solid
        let head: EdgeHead = info.type == "arrow_point" ? .arrow : .none
        let length = info.length > 10 ? 10 : info.length
        let cleaned = label
        return LinkInfo(
            stroke: stroke, head: head, length: length, label: cleaned == nil || cleaned?.isEmpty == true ? nil : cleaned,
            labelStart: labelStart, labelEnd: labelEnd, labelQuoted: labelQuoted, markdown: markdown
        )
    }

    /// The text between `--` and `-->`: EDGE_TEXT tokens or one STR. Returns its `[start, end)`; it is
    /// cleaned only when the statement is applied, because an edge label can run over many lines (to the
    /// end of the input, or to a link far ahead), and lenient recovery meets it again on every one of them.
    private func parseEdgeLabel() -> (start: Int, end: Int)? {
        let t = peek()
        if t.type == .STR {
            consume()
            return (t.start, t.end)
        }
        if t.type == .MD_START {
            consume()
            let md = peek()
            if md.type != .MD_STR {
                failUnexpected(md, "Markdown text")
                return nil
            }
            consume()
            return (md.start, md.end)
        }
        if t.type == .EDGE_TEXT {
            let start = t.start
            var end = consume().end
            while peek().type == .EDGE_TEXT { end = consume().end }
            return (start, end)
        }
        if t.type == .EOF {
            failUnterminated(t.start)
            return nil
        }
        failUnexpected(t, "edge label text")
        return nil
    }

    private func unsupportedLink(_ info: MermaidLink) -> String? {
        if info.type == "INVALID" { return "Edges whose two ends do not match are not supported yet" }
        if info.stroke == "invisible" { return "Invisible links (~~~) are not supported yet" }
        if info.type == "arrow_cross" || info.type == "double_arrow_cross" { return "Cross arrow heads (--x) are not supported yet" }
        if info.type == "arrow_circle" || info.type == "double_arrow_circle" { return "Circle arrow heads (--o) are not supported yet" }
        if info.type == "double_arrow_point" { return "Arrows at both ends (<-->) are not supported yet" }
        return nil
    }

    // ---- Mermaid's FlowDB.destructLink, ported as written (on UTF-16 code units) ----

    private func destructStartLink(_ raw: [UInt16]) -> MermaidLink {
        var str = FlowParser.jsTrim(raw)
        var type = "arrow_open"
        if let first = str.first {
            switch first {
            case ch("<"):
                type = "arrow_point"
                str = Array(str.dropFirst())
            case ch("x"):
                type = "arrow_cross"
                str = Array(str.dropFirst())
            case ch("o"):
                type = "arrow_circle"
                str = Array(str.dropFirst())
            default:
                break
            }
        }
        var stroke = "normal"
        if str.contains(ch("=")) { stroke = "thick" }
        if str.contains(ch(".")) { stroke = "dotted" }
        return MermaidLink(type: type, stroke: stroke, length: 0)
    }

    private func destructEndLink(_ raw: [UInt16]) -> MermaidLink {
        let str = FlowParser.jsTrim(raw)
        var line = str.isEmpty ? [] : Array(str.dropLast())
        var type = "arrow_open"
        let last = str.last ?? ch(" ")
        switch last {
        case ch("x"):
            type = "arrow_cross"
            if str.first == ch("x") {
                type = "double_\(type)"
                line = Array(line.dropFirst())
            }
        case ch(">"):
            type = "arrow_point"
            if str.first == ch("<") {
                type = "double_\(type)"
                line = Array(line.dropFirst())
            }
        case ch("o"):
            type = "arrow_circle"
            if str.first == ch("o") {
                type = "double_\(type)"
                line = Array(line.dropFirst())
            }
        default:
            break
        }
        var stroke = "normal"
        var length = line.count - 1
        if line.first == ch("=") { stroke = "thick" }
        if line.first == ch("~") { stroke = "invisible" }
        var dots = 0
        for c in line where c == ch(".") {
            dots += 1
        }
        if dots > 0 {
            stroke = "dotted"
            length = dots
        }
        return MermaidLink(type: type, stroke: stroke, length: length)
    }

    private func destructLink(_ end: [UInt16], _ start: [UInt16]?) -> MermaidLink {
        let info = destructEndLink(end)
        guard let start else { return info }
        var startInfo = destructStartLink(start)
        if startInfo.stroke != info.stroke { return MermaidLink(type: "INVALID", stroke: "INVALID", length: info.length) }
        if startInfo.type == "arrow_open" {
            startInfo.type = info.type
        } else {
            if startInfo.type != info.type { return MermaidLink(type: "INVALID", stroke: "INVALID", length: info.length) }
            startInfo.type = "double_" + startInfo.type
        }
        if startInfo.type == "double_arrow" { startInfo.type = "double_arrow_point" }
        startInfo.length = info.length
        return startInfo
    }

    // ---- Applying a statement ----

    private func commit(_ sep: Token) {
        // Limits first, so a statement is applied whole or not at all.
        var seen = Set<[UInt16]>()
        var count = nodes.count
        for r in refs {
            if nodeIndex[r.key] == nil && seen.insert(r.key).inserted {
                count += 1
                if count > limits.maxNodes {
                    fatal(.tooManyNodes, "More than \(limits.maxNodes) nodes", r.start, r.end, mode == .strict)
                    return
                }
            }
        }
        if edges.count + pendingEdges.count > limits.maxEdges {
            // Wrapping subtraction: Limits rejects negative values, but an overflow here must never trap.
            let i = limits.maxEdges &- edges.count
            guard i >= 0 && i < pendingEdges.count else {
                fault = true
                return
            }
            let e = pendingEdges[i]
            fatal(.tooManyEdges, "More than \(limits.maxEdges) edges", e.from.start, e.to.end, mode == .strict)
            return
        }
        for r in refs {
            let index = nodeIndex[r.key]
            let label = r.label
            let shape = r.shape
            if let index {
                if let label, let shape {
                    guard index >= 0 && index < nodes.count else {
                        fault = true
                        return
                    }
                    nodes[index].label = label
                    nodes[index].shape = shape
                    nodes[index].start = r.start
                    nodes[index].end = r.end
                    nodes[index].markdown = r.markdown
                    nodes[index].spans = r.spans
                }
            } else {
                nodeIndex[r.key] = nodes.count
                var entry = NodeEntry(id: r.id, key: r.key, label: label ?? r.id, shape: shape ?? .rectangle, start: r.start, end: r.end)
                entry.markdown = r.markdown
                entry.spans = r.spans
                nodes.append(entry)
            }
            // `A:::name`, right after the node is added, as Mermaid's styledVertex does.
            if let styleClass = r.styleClass { setClass(r.key, utf16String(styleClass)) }
        }
        for e in pendingEdges {
            let key = e.from.key + [0] + e.to.key
            let n = edgeCounts[key] ?? 0
            edgeCounts[key] = n + 1
            let id = "edge:" + e.from.id + "->" + e.to.id + "#" + String(n)
            if e.link.labelStart >= 0 && !e.link.labelQuoted && !e.link.markdown { warnIfMermaidRejects(e.link) }
            var raw = e.link.label
            if e.link.labelStart >= 0 {
                let cleaned = FlowParser.cleanLabel(units(e.link.labelStart, e.link.labelEnd))
                raw = cleaned.isEmpty ? nil : cleaned
            }
            var label = raw
            var markdown: String?
            var spans: [TextSpan] = []
            if e.link.markdown, let raw {
                let source = e.link.labelStart < 0 ? raw : utf16String(FlowParser.jsTrim(units(e.link.labelStart, e.link.labelEnd)))
                markdown = source
                let drawn = MarkdownLabel.parse(FlowParser.cleanLabel(Array(source.utf16)))
                label = drawn.text.isEmpty ? nil : drawn.text
                spans = drawn.spans
            }
            edges.append(FlowEdge(
                elementId: id, from: e.from.id, to: e.to.id, stroke: e.link.stroke, head: e.link.head,
                length: e.link.length, label: label, range: range(e.from.start, e.to.end), labelMarkdown: markdown, labelSpans: spans
            ))
            // Mermaid's own edge id (`class` names edges by it): `L_A_B_0`, then `L_A_B_2`, `L_A_B_3`, … for
            // more edges from A to B (addSingleLink counts the earlier ones and adds one).
            let dbId = Array("L_".utf16) + e.from.key + [ch("_")] + e.to.key + Array(("_" + String(n == 0 ? 0 : n + 1)).utf16)
            if edgeDbIndex[dbId] == nil { edgeDbIndex[dbId] = edgeDbIds.count }
            edgeDbIds.append(dbId)
            edgeClasses.append([])
            edgeStyles.append([])
            edgeInterpolate.append(defaultInterpolate)
        }
        // Mermaid's vertex statement value: every node it mentions, for the enclosing subgraph.
        if let block = blocks.last {
            for r in refs { block.add(r.key) }
        }
        let end = sep.type == .EOF ? sep.start : sep.start + 1
        let complete = sep.type != .EOF && sep.start < virtualNewline
        addStatement(statementStart, end, .graph, complete)
    }

    // ---- Styles, classes, clicks and accessibility ----

    /// A `style`, `classDef`, `class`, `linkStyle`, `click`, `accTitle` or `accDescr` statement, parsed and
    /// waiting to be applied. Offsets are in the cleaned text.
    private final class StyleStatement {
        let keyword: Tok
        /// The id (`style`), the ids (`classDef`, `class`, `click`: comma-separated), and where they are.
        var target: [UInt16] = []
        var targetStart = 0
        var targetEnd = 0

        /// The declarations (`style`, `classDef`, `linkStyle`) as written, and where each is.
        var styles: [String] = []
        var styleStarts: [Int] = []
        var styleEnds: [Int] = []

        /// `class`: the class name.
        var className = ""

        /// `linkStyle`: the edge indices as written (or `default`), where each is, and the curve.
        var indices: [[UInt16]] = []
        var indexStarts: [Int] = []
        var indexEnds: [Int] = []
        var interpolate: String?

        /// `click`: a link, its target, a callback, its arguments, a tooltip.
        var link: [UInt16]?
        var linkTarget: String?
        var callback: String?
        var callbackArgs: [UInt16]?
        var tooltip: String?
        var isCallback = false

        /// `accTitle` and `accDescr`: the value, trimmed.
        var value: [UInt16]?

        init(_ keyword: Tok) {
            self.keyword = keyword
        }
    }

    /// `STYLE SPACE idString SPACE stylesOpt`, `CLASSDEF SPACE idString SPACE stylesOpt`,
    /// `CLASS SPACE idString SPACE idString`, or `LINKSTYLE SPACE (DEFAULT | numList) SPACE
    /// [INTERPOLATE SPACE alphaNum [SPACE stylesOpt] | stylesOpt]`. Returns the separator (consumed).
    private func parseStyleStatement() -> Token? {
        let keyword = consume()
        let st = StyleStatement(keyword.type)
        pendingStyle = st
        let name = slice(keyword.start, keyword.end)
        if !expectSpace("a space after '\(name)'") { return nil }
        if keyword.type == .LINKSTYLE {
            let first = peek()
            if first.type == .DEFAULT {
                consume()
                st.indices.append(Array("default".utf16))
                st.indexStarts.append(first.start)
                st.indexEnds.append(first.end)
            } else {
                // numList: NUM (COMMA NUM)*.
                while true {
                    let n = peek()
                    if n.type != .NUM {
                        failUnexpected(n, "an edge number or 'default' after 'linkStyle'")
                        return nil
                    }
                    consume()
                    st.indices.append(units(n.start, n.end))
                    st.indexStarts.append(n.start)
                    st.indexEnds.append(n.end)
                    if peek().type != .COMMA { break }
                    consume()
                }
            }
            if !expectSpace("a space and styles after the edge numbers") { return nil }
            if peek().type == .INTERPOLATE {
                consume()
                if !expectSpace("a space and a curve name after 'interpolate'") { return nil }
                let a = peek()
                if !isAlphaNumToken(a.type) {
                    failUnexpected(a, "a curve name after 'interpolate'")
                    return nil
                }
                let start = a.start
                var end = consume().end
                while isAlphaNumToken(peek().type) { end = consume().end }
                st.interpolate = slice(start, end)
                if peek().type == .SPACE {
                    consume()
                    if !parseStyles(st) { return nil }
                }
            } else if !parseStyles(st) {
                return nil
            }
            return separator("a line break or ';' after the styles")
        }
        let target = peek()
        if !isIdToken(target.type) {
            failUnexpected(target, keyword.type == .CLASSDEF ? "a class name after 'classDef'" : "a node id after '\(name)'")
            return nil
        }
        st.targetStart = target.start
        st.targetEnd = parseIdString()
        st.target = units(st.targetStart, st.targetEnd)
        if keyword.type == .CLASS {
            if !expectSpace("a space and a class name after the node ids") { return nil }
            let c = peek()
            if !isIdToken(c.type) {
                failUnexpected(c, "a class name")
                return nil
            }
            let cs = c.start
            st.className = slice(cs, parseIdString())
            return separator("a line break or ';' after the class name")
        }
        if !expectSpace("a space and styles after the id") { return nil }
        if !parseStyles(st) { return nil }
        return separator("a line break or ';' after the styles")
    }

    /// One or more id tokens; returns the end of the last.
    private func parseIdString() -> Int {
        var end = consume().end
        while isIdToken(peek().type) { end = consume().end }
        return end
    }

    /// Mermaid's alphaNumToken: what a callback name or a curve name is made of.
    private func isAlphaNumToken(_ type: Tok) -> Bool {
        switch type {
        case .NUM, .UNICODE_TEXT, .NODE_STRING, .DIR, .DOWN, .MINUS, .COMMA, .COLON, .AMP, .BRKT, .MULT: return true
        default: return false
        }
    }

    /// Mermaid's styleComponent (its UNIT and PCT tokens are never lexed).
    private func isStyleComponent(_ type: Tok) -> Bool {
        switch type {
        case .NUM, .NODE_STRING, .COLON, .SPACE, .BRKT, .STYLE: return true
        default: return false
        }
    }

    /// `stylesOpt`: declarations separated by commas, each one or more style components, as written.
    private func parseStyles(_ st: StyleStatement) -> Bool {
        while true {
            let first = peek()
            if !isStyleComponent(first.type) {
                failUnexpected(first, "a style such as 'fill:#f9f'")
                return false
            }
            var end = consume().end
            while isStyleComponent(peek().type) { end = consume().end }
            st.styles.append(slice(first.start, end))
            st.styleStarts.append(first.start)
            st.styleEnds.append(end)
            if peek().type != .COMMA { return true }
            consume()
        }
    }

    private func expectSpace(_ what: String) -> Bool {
        let t = peek()
        if t.type == .SPACE {
            consume()
            return true
        }
        failUnexpected(t, what)
        return false
    }

    /// A separator, consumed and returned; or a failure.
    private func separator(_ what: String) -> Token? {
        let t = peek()
        if isSeparator(t.type) {
            if t.type == .EOF && lexer.state() != .INITIAL {
                failUnterminated(statementStart)
                return nil
            }
            return consume()
        }
        failUnexpected(t, what)
        return nil
    }

    /// `click id` and one of: `call name(args)` or `name`, each with an optional tooltip; `href "url"` or
    /// `"url"`, with an optional tooltip and target. Mermaid's lexer takes the id up to the first white
    /// space, and that one white space with it, so `click A  "u"` (two spaces) is an error, as there.
    private func parseClickStatement() -> Token? {
        consume()
        let st = StyleStatement(.CLICK)
        pendingStyle = st
        let id = peek()
        if id.type != .CLICK {
            failUnexpected(id, "a node id after 'click'")
            return nil
        }
        consume()
        st.target = units(id.start, id.end)
        st.targetStart = id.start
        st.targetEnd = id.end
        let t = peek()
        if t.type == .CALLBACK {
            consume()
            let name = peek()
            if name.type != .CALLBACKNAME {
                failUnexpected(name, "a callback name after 'call'")
                return nil
            }
            consume()
            st.isCallback = true
            st.callback = utf16String(FlowParser.jsTrim(units(name.start, name.end)))
            if peek().type == .CALLBACKARGS {
                let args = consume()
                st.callbackArgs = units(args.start, args.end)
            }
            if peek().type == .EOF && lexer.state() != .INITIAL {
                failUnterminated(statementStart)
                return nil
            }
            if !optionalTooltip(st) { return nil }
        } else if t.type == .HREF || t.type == .STR {
            if t.type == .HREF { consume() }
            let url = peek()
            if url.type != .STR {
                failUnexpected(url, "a link in quotes")
                return nil
            }
            consume()
            st.link = units(url.start, url.end)
            if peek().type == .SPACE {
                consume()
                let u = peek()
                if u.type == .STR {
                    consume()
                    st.tooltip = slice(u.start, u.end)
                    if peek().type == .SPACE {
                        consume()
                        if !linkTarget(st) { return nil }
                    }
                } else if !linkTarget(st) {
                    return nil
                }
            }
        } else if isAlphaNumToken(t.type) {
            let start = t.start
            var end = consume().end
            while isAlphaNumToken(peek().type) { end = consume().end }
            st.isCallback = true
            st.callback = slice(start, end)
            if !optionalTooltip(st) { return nil }
        } else {
            failUnexpected(t, "'call', 'href', a link in quotes or a callback name")
            return nil
        }
        return separator("a line break or ';' after the click statement")
    }

    /// `SPACE STR` after a callback: the tooltip.
    private func optionalTooltip(_ st: StyleStatement) -> Bool {
        if peek().type != .SPACE { return true }
        consume()
        let t = peek()
        if t.type != .STR {
            failUnexpected(t, "a tooltip in quotes")
            return false
        }
        consume()
        st.tooltip = slice(t.start, t.end)
        return true
    }

    private func linkTarget(_ st: StyleStatement) -> Bool {
        let t = peek()
        if t.type != .LINK_TARGET {
            failUnexpected(t, "a tooltip in quotes or a link target such as '_blank'")
            return false
        }
        consume()
        st.linkTarget = slice(t.start, t.end)
        return true
    }

    /// `accTitle: value`, `accDescr: value` (each to the line end) or `accDescr { value }`. They need no
    /// separator after them. Returns the token that ends the statement: the value, or for `accDescr {`
    /// the keyword when there is no value. An `accDescr {` with no `}` takes the rest of the input and,
    /// as in Mermaid, sets nothing; the statement is then not complete.
    private func parseAccessibilityStatement() -> Token? {
        let keyword = consume()
        let st = StyleStatement(keyword.type)
        pendingStyle = st
        let valueType: Tok
        switch keyword.type {
        case .ACC_TITLE: valueType = .ACC_TITLE_VALUE
        case .ACC_DESCR: valueType = .ACC_DESCR_VALUE
        default: valueType = .ACC_DESCR_MULTILINE_VALUE
        }
        let v = peek()
        if v.type != valueType {
            // `accDescr {}` (or `accDescr {` at the end): no value, and Mermaid sets none.
            if keyword.type == .ACC_DESCR_MULTILINE { return keyword }
            if v.type == .EOF {
                st.value = []
                return Token(valueType, v.start, v.start)
            }
            failUnexpected(v, "a value")
            return nil
        }
        consume()
        // Mermaid sets no description from a block the input ends inside.
        let unclosed = keyword.type == .ACC_DESCR_MULTILINE && peek().type == .EOF && lexer.state() == .ACC_DESCR_MULTILINE
        st.value = unclosed ? nil : FlowParser.jsTrim(units(v.start, v.end))
        return v
    }

    /// Applies the pending style, click or accessibility statement ended by `sep`.
    private func commitStyleStatement(_ sep: Token) {
        guard let st = pendingStyle else { return }
        switch st.keyword {
        case .STYLE:
            // Mermaid's addVertex: a `style` on an id nothing has named yet makes the node.
            if nodeIndex[st.target] == nil {
                if nodes.count + 1 > limits.maxNodes {
                    fatal(.tooManyNodes, "More than \(limits.maxNodes) nodes", st.targetStart, st.targetEnd, mode == .strict)
                    return
                }
                nodeIndex[st.target] = nodes.count
                let id = utf16String(st.target)
                nodes.append(NodeEntry(id: id, key: st.target, label: id, shape: .rectangle, start: st.targetStart, end: st.targetEnd))
            }
            guard let n = nodeIndex[st.target], n >= 0 && n < nodes.count else {
                fault = true
                return
            }
            checkStyles(st)
            nodes[n].styles.append(contentsOf: st.styles)
        case .CLASSDEF:
            addClassDef(st)
        case .CLASS:
            setClass(st.target, st.className)
        case .LINKSTYLE:
            if !commitLinkStyle(st) { return }
        case .CLICK:
            commitClick(st)
        case .ACC_TITLE:
            accTitle = utf16String(leadingTrimmed(st.value ?? []))
        case .ACC_DESCR, .ACC_DESCR_MULTILINE:
            if let v = st.value { accDescr = utf16String(descriptionLines(v)) }
        default:
            break
        }
        switch pendingKind {
        case .accessibility:
            // The value runs to the line end (or the `}`); the span takes the separator after it.
            var end = min(sep.end, virtualNewline)
            let complete: Bool
            if st.keyword == .ACC_DESCR_MULTILINE {
                complete = end < virtualNewline && char(end) == ch("}")
                if complete { end += 1 }
            } else {
                complete = end < virtualNewline
            }
            if end < virtualNewline && (char(end) == ch("\n") || char(end) == ch(";")) { end += 1 }
            addStatement(statementStart, end, .accessibility, complete)
        default:
            let end = sep.type == .EOF ? sep.start : sep.start + 1
            addStatement(statementStart, end, pendingKind, sep.type != .EOF && sep.start < virtualNewline)
        }
    }

    /// `MF4002` for each declaration merfolk reads but cannot draw. A warning in both modes.
    private func checkStyles(_ st: StyleStatement) {
        for i in 0..<st.styles.count {
            checkStyle(st.styles[i], st.styleStarts.checked(i, or: 0, fault: &fault), st.styleEnds.checked(i, or: 0, fault: &fault))
        }
    }

    private func checkStyle(_ declaration: String, _ start: Int, _ end: Int) {
        guard let problem = ElementStyles.problem(declaration) else { return }
        let r = trimmed(Token(.TEXT, start, end))
        diagnostics.append(Diagnostic(code: .invalidStyleValue, severity: .warning, message: problem, range: range(r.start, r.end)))
    }

    /// Mermaid's addClass: the declarations joined with `,`, `\,` kept as a comma, split at the rest; for
    /// each id (split at `,`), a new class or more declarations for an old one. A declaration that
    /// mentions `color` is also a text style, with `fill` turned into `bgFill`. The declarations are the
    /// text from the first style to the last, which only commas separate.
    private func addClassDef(_ st: StyleStatement) {
        var declarations: [[UInt16]] = []
        var current: [UInt16] = []
        let from = st.styleStarts.first ?? 0
        let to = st.styleEnds.last ?? 0
        var declarationStart = from
        var i = from
        while i < to {
            let c = char(i)
            if c == ch("\\") && i + 1 < to && char(i + 1) == ch(",") {
                current.append(ch(","))
                i += 2
                continue
            }
            if c == ch(",") {
                declarations.append(current)
                checkStyle(utf16String(current), declarationStart, i)
                current.removeAll()
                declarationStart = i + 1
            } else {
                current.append(c)
            }
            i += 1
        }
        declarations.append(current)
        checkStyle(utf16String(current), declarationStart, to)
        for id in splitIds(st.target) {
            let k: Int
            if let existing = classDefIndex[id] {
                k = existing
            } else {
                k = classDefIds.count
                classDefIndex[id] = k
                classDefIds.append(id)
                classDefStyles.append([])
                classDefTextStyles.append([])
            }
            guard k >= 0 && k < classDefStyles.count && k < classDefTextStyles.count else {
                fault = true
                return
            }
            for d in declarations {
                if FlowSource.indexOf(d, "color", 0) >= 0 { classDefTextStyles[k].append(utf16String(replaceFirst(d, "fill", "bgFill"))) }
                classDefStyles[k].append(utf16String(d))
            }
        }
    }

    /// `s` with the first `old` replaced by `new`, as JavaScript's `String.replace` with a string.
    private func replaceFirst(_ s: [UInt16], _ old: String, _ new: String) -> [UInt16] {
        let i = FlowSource.indexOf(s, old, 0)
        if i < 0 { return s }
        return Array(s[0..<i]) + Array(new.utf16) + Array(s[(i + old.utf16.count)...])
    }

    /// JavaScript's `ids.split(',')`.
    private func splitIds(_ ids: [UInt16]) -> [[UInt16]] {
        var out: [[UInt16]] = []
        var start = 0
        while true {
            let comma = FlowSource.indexOf(ids, ch(","), start)
            if comma < 0 {
                out.append(Array(ids[min(start, ids.count)...]))
                return out
            }
            out.append(Array(ids[start..<comma]))
            start = comma + 1
        }
    }

    /// Mermaid's setClass: for each id (split at `,`), the class goes to the node with that id, the edge with
    /// that Mermaid id, and the subgraph with that id once its `end` has been read.
    private func setClass(_ ids: [UInt16], _ className: String) {
        for id in splitIds(ids) {
            if let n = nodeIndex[id] {
                if n >= 0 && n < nodes.count { nodes[n].classes.append(className) } else { fault = true }
            }
            if let e = edgeDbIndex[id] {
                if e >= 0 && e < edgeClasses.count { edgeClasses[e].append(className) } else { fault = true }
            }
            if let c = clusterIndex[id] { cluster(c).classes.append(className) }
        }
    }

    /// Mermaid's updateLinkInterpolate, then updateLink, for each index in order. An index past the last
    /// edge so far (or written with a leading zero, which JavaScript does not read as one) is an error
    /// there: strict mode stops; lenient mode applies the indices before it and skips the rest.
    private func commitLinkStyle(_ st: StyleStatement) -> Bool {
        let interpolate = st.interpolate
        for pass in 0...1 {
            if pass == 0 && interpolate == nil { continue }
            if pass == 1 && st.styles.isEmpty { continue }
            for k in 0..<st.indices.count {
                let word = st.indices[k]
                if word == Array("default".utf16) {
                    if pass == 0 { defaultInterpolate = interpolate } else { defaultEdgeStyles = st.styles }
                    continue
                }
                let index = edgeIndex(word)
                if index < 0 || index >= edges.count {
                    let message = "linkStyle names edge \(utf16String(word)), but the diagram has \(edges.count) "
                        + (edges.count == 1 ? "edge" : "edges") + " before it (numbered from 0)"
                    problem(.linkStyleOutOfRange, message, st.indexStarts.checked(k, or: 0, fault: &fault), st.indexEnds.checked(k, or: 0, fault: &fault))
                    if stopped { return false }
                    // Lenient: the statement is kept as far as it got.
                    if pass == 1 { checkStyles(st) }
                    return true
                }
                if pass == 0 {
                    edgeInterpolate.checkedSet(index, interpolate, fault: &fault)
                } else {
                    var styles = st.styles
                    var fill = false
                    for d in styles where d.utf16.starts(with: "fill".utf16) {
                        fill = true
                    }
                    if !fill { styles.append("fill:none") }
                    edgeStyles.checkedSet(index, styles, fault: &fault)
                }
            }
        }
        checkStyles(st)
        return true
    }

    /// A `linkStyle` index as JavaScript reads `edges["n"]`: digits with no leading zero, or -1.
    private func edgeIndex(_ word: [UInt16]) -> Int {
        if word.isEmpty || (word.count > 1 && word[0] == ch("0")) || word.count > 9 { return -1 }
        var v = 0
        for c in word {
            if !CharClasses.isDigit(c) { return -1 }
            v = v * 10 + Int(c - ch("0"))
        }
        return v
    }

    /// Mermaid's setLink or setClickEvent, then setTooltip, for each id (split at `,`).
    private func commitClick(_ st: StyleStatement) {
        for id in splitIds(st.target) {
            guard let n = nodeIndex[id] else { continue }
            guard n >= 0 && n < nodes.count else {
                fault = true
                continue
            }
            nodes[n].clicked = true
            if st.isCallback {
                nodes[n].callback = st.callback
                nodes[n].callbackArgs = CallbackArgs.split(st.callbackArgs, utf16String(id))
            } else {
                nodes[n].link = LinkUrl.format(st.link ?? [])
                nodes[n].linkTarget = st.linkTarget
            }
        }
        setClass(st.target, "clickable")
        if let tooltip = st.tooltip {
            for id in splitIds(st.target) { tooltips[id] = tooltip }
        }
    }

    /// commonDb's setAccTitle: leading white space removed.
    private func leadingTrimmed(_ s: [UInt16]) -> [UInt16] {
        var i = 0
        while i < s.count && CharClasses.isJsSpace(s[i]) { i += 1 }
        return Array(s[i...])
    }

    /// commonDb's setAccDescription: white space after each line break removed.
    private func descriptionLines(_ s: [UInt16]) -> [UInt16] {
        var out: [UInt16] = []
        out.reserveCapacity(s.count)
        var i = 0
        while i < s.count {
            let c = s[i]
            out.append(c)
            i += 1
            if c == ch("\n") {
                while i < s.count && CharClasses.isJsSpace(s[i]) { i += 1 }
            }
        }
        return out
    }

    // ---- Configuration ----

    /// The frontmatter and directives: their problems first (in strict mode an `MF1006` or `MF2004` stops
    /// the parse), then the source theme colours checked as the views will resolve them (`MF4001`).
    private func readConfig(_ s: FlowSource) {
        if s.frontmatter == nil && s.directives.isEmpty { return }
        let reader = ConfigReader(source, s)
        reader.read()
        for p in reader.problems {
            let r = s.originalRange(min(p.start, source.count), min(max(p.start, p.end), source.count))
            if p.severity == .error {
                problemAt(p.code, p.message, r)
                if stopped { return }
            } else {
                diagnostics.append(Diagnostic(code: p.code, severity: p.severity, message: p.message, range: r))
            }
        }
        config = reader.config()
        title = reader.title
        let variables = config.themeVariables
        if variables.isEmpty { return }
        var overrides: [ThemeOverride] = []
        for v in variables { overrides.append(ThemeOverride(v.name, v.value, range: v.range)) }
        // Where Mermaid's parse throws on a value, strict mode rejects the source; otherwise a warning.
        var rejected = Set<SourceRange>() // lookup only, never iterated
        for i in ThemeResolver.rejectedByMermaid(overrides) where i < overrides.count { rejected.insert(overrides[i].range) }
        var seen = Set<Diagnostic>() // lookup only, never iterated
        for dark in [false, true] {
            for d in ThemeResolver.resolve(dark, [], overrides).diagnostics {
                if !seen.insert(d).inserted { continue }
                if rejected.contains(d.range) {
                    problemAt(d.code, d.message, d.range)
                    if stopped { return }
                } else {
                    diagnostics.append(d)
                }
            }
        }
    }

    // ---- Subgraphs ----

    /// A `subgraph` line: opens a block, unless that would nest one deeper than the limit.
    private func commitSubgraph(_ sep: Token) {
        let name = pendingId ?? Array(pendingTitle.utf16)
        if openDepth + 1 > limits.maxSubgraphDepth {
            let message = "Subgraph '\(quote(name))' would be nested more than \(limits.maxSubgraphDepth) deep"
            fatal(.subgraphsTooDeep, message, statementStart, pendingHeaderEnd, mode == .strict)
            return
        }
        if let markdown = pendingTitleMarkdown {
            let drawn = MarkdownLabel.parse(FlowParser.cleanLabel(Array(markdown.utf16)))
            blocks.append(Block(pendingId, drawn.text, name, statementStart, pendingHeaderEnd, false, markdown, drawn.spans))
        } else {
            blocks.append(Block(pendingId, pendingTitle, name, statementStart, pendingHeaderEnd, false))
        }
        openDepth += 1
        let end = sep.type == .EOF ? sep.start : sep.start + 1
        addStatement(statementStart, end, .subgraph, sep.type != .EOF && sep.start < virtualNewline)
    }

    /// `end` (`t`): closes the innermost block. Mermaid's addSubGraph: the id is the block's or
    /// `subGraph` + subCount; the block claims each id it lists that no cluster claimed before (but not
    /// its own id), and becomes a new cluster or adds them to the cluster with that id (whose title and
    /// direction stay). Then the parent links: each claimed id that is a cluster goes inside this one,
    /// in order; then a new cluster goes inside the cluster that claimed its id before, if any. A link
    /// that would close a loop is left out with a warning. Limits first: the `end` is applied whole or not
    /// at all.
    private func commitEnd(_ t: Token) {
        let after = t.start + 3
        let complete = after < virtualNewline
        let spanEnd = endSpanEnd(t.start)
        guard let b = blocks.last else {
            fault = true
            return
        }
        if b.skipped {
            blocks.removeLast()
            if let enclosing = blocks.last {
                for m in b.members { enclosing.add(m) }
            }
            addStatement(t.start, spanEnd, .end, complete)
            return
        }
        let strict = mode == .strict
        let id = b.explicitId ?? Array(("subGraph" + String(subCount)).utf16)
        let existing = clusterIndex[id]
        if existing == nil && clusters.count >= limits.maxSubgraphs {
            fatal(.tooManySubgraphs, "More than \(limits.maxSubgraphs) subgraphs", b.start, b.headerEnd, strict)
            return
        }
        let index = existing ?? clusters.count
        var claimed: [[UInt16]] = []
        for m in b.members where m != id && owner[m] == nil {
            claimed.append(m)
        }
        // Child links. A new cluster has no ancestors yet; for an existing one, a claimed cluster that
        // is one of its ancestors would close a loop.
        var kept: [Int] = []
        var dropped: [Int] = []
        var height = existing.map { cluster($0).height } ?? 1
        for m in claimed {
            guard let mi = clusterIndex[m] else { continue }
            if let existing, isAncestorOrSelf(mi, existing) {
                dropped.append(mi)
            } else {
                kept.append(mi)
                if cluster(mi).height + 1 > height { height = cluster(mi).height + 1 }
            }
        }
        // The new cluster's own link, unless the cluster that claimed its id is now inside it.
        var parent = existing.map { cluster($0).parent } ?? -1
        var ownDropped = -1
        if existing == nil, let o = owner[id] {
            var p = o
            var inside = false
            while p >= 0 && !inside {
                for k in kept where k == p {
                    inside = true
                }
                p = cluster(p).parent
            }
            if inside { ownDropped = o } else { parent = o }
        }
        let depth = parent >= 0 ? depthOf(parent) + 1 : (existing.map { depthOf($0) } ?? 1)
        if depth + height - 1 > limits.maxSubgraphDepth {
            let message = "Subgraph '\(quote(id))' would be nested more than \(limits.maxSubgraphDepth) deep"
            fatal(.subgraphsTooDeep, message, b.start, b.headerEnd, strict)
            return
        }

        blocks.removeLast()
        openDepth -= 1
        subCount += 1
        let entry: ClusterEntry
        if let existing {
            entry = cluster(existing)
        } else {
            // `flowchart.inheritDir`: a subgraph without a `direction` takes the diagram's.
            let dir = b.direction ?? (config.inheritDir ? direction : nil)
            entry = ClusterEntry(id, b.title, dir, b.start, after)
            entry.markdown = b.markdown
            entry.spans = b.spans
            clusters.append(entry)
            clusterIndex[id] = index
        }
        for m in claimed {
            entry.members.append(m)
            owner[m] = index
        }
        for k in kept { cluster(k).parent = index }
        entry.parent = parent
        entry.height = height
        var child = index
        var p = entry.parent
        while p >= 0 && cluster(p).height < cluster(child).height + 1 {
            cluster(p).height = cluster(child).height + 1
            child = p
            p = cluster(p).parent
        }
        for d in dropped { cycleWarning(id, cluster(d).id, b) }
        if ownDropped >= 0 { cycleWarning(cluster(ownDropped).id, id, b) }
        // Mermaid's subgraph statement value: its id, for the enclosing subgraph.
        if let enclosing = blocks.last { enclosing.add(id) }
        addStatement(t.start, spanEnd, .end, complete)
    }

    /// Where the span of an `end` at `start` ends: after one separator character (white space or `;`), as
    /// other statements' spans do, or right after `end` when something else follows. `end` needs no
    /// separator: it is complete once any character after it is in the source.
    private func endSpanEnd(_ start: Int) -> Int {
        let after = start + 3
        if after < virtualNewline && (char(after) == ch(";") || CharClasses.isJsSpace(char(after))) { return after + 1 }
        return after
    }

    private func cycleWarning(_ parent: [UInt16], _ child: [UInt16], _ b: Block) {
        let message = "Subgraph '\(quote(parent))' lists '\(quote(child))', which contains it; '\(quote(child))' is not put inside '\(quote(parent))'"
        diagnostics.append(Diagnostic(code: .subgraphCycle, severity: .warning, message: message, range: range(b.start, b.headerEnd)))
    }

    /// True if cluster `a` is `x` or one of its ancestors. At most the depth limit steps.
    private func isAncestorOrSelf(_ a: Int, _ x: Int) -> Bool {
        var p = x
        while p >= 0 {
            if p == a { return true }
            p = cluster(p).parent
        }
        return false
    }

    /// Cluster `x`'s depth: 1 at the top level. At most the depth limit steps.
    private func depthOf(_ x: Int) -> Int {
        var d = 0
        var p = x
        while p >= 0 {
            d += 1
            p = cluster(p).parent
        }
        return d
    }

    /// `direction`: sets the innermost block's direction (the last one wins); outside a block it does nothing, as in Mermaid.
    private func commitDirection(_ t: Token) {
        if let block = blocks.last { block.direction = pendingDirection }
        // The token runs to the line end; the span takes the newline.
        addStatement(statementStart, t.end + 1, .direction, t.end < virtualNewline)
    }

    /// Lenient mode keeps a `.` in an unquoted dotted edge label and an `=` in a thick one, which
    /// Mermaid 12.2.0 rejects (strict mode's lexer rejects them too), and warns at the first one.
    private func warnIfMermaidRejects(_ link: LinkInfo) {
        let c: UInt16
        switch link.stroke {
        case .dotted: c = ch(".")
        case .thick: c = ch("=")
        case .solid: return
        }
        for i in stride(from: link.labelStart, to: link.labelEnd, by: 1) where char(i) == c {
            let shown = c == ch(".") ? "." : "="
            let kind = c == ch(".") ? "dotted" : "thick"
            let message = "Mermaid rejects '\(shown)' in an unquoted \(kind) edge label; put the label in quotes"
            diagnostics.append(Diagnostic(code: .rejectedByMermaid, severity: .warning, message: message, range: range(i, i + 1)))
            return
        }
    }

    // ---- Lenient recovery ----

    /// Reports `failure`. Strict mode stops. Lenient mode skips to the next `;` or newline that the
    /// lexer sees at the top level, except that a broken statement never runs past its first line
    /// end: if one comes earlier (inside a label, string or edge label), the statement is cut there
    /// and parsing resumes on the next line.
    private func recover() {
        guard let f = failure else { return }
        failure = nil
        problem(f.code, f.message, f.start, f.end)
        if stopped { return }
        let newline = FlowSource.indexOf(text, ch("\n"), statementStart)
        while true {
            let t = consume()
            if t.type == .NEWLINE || t.type == .SEMI {
                addStatement(statementStart, t.start + 1, .skipped, t.start < virtualNewline)
                return
            }
            if t.type == .EOF || t.end > newline {
                // The statement runs past its first line end: cut it there.
                lexer.reset(newline + 1)
                peeked = nil
                addStatement(statementStart, newline + 1, .skipped, false)
                return
            }
        }
    }

    /// JavaScript's String.prototype.trim, on UTF-16 code units.
    static func jsTrim(_ s: [UInt16]) -> [UInt16] {
        var start = 0
        var end = s.count
        while start < end && CharClasses.isJsSpace(s[start]) { start += 1 }
        while end > start && CharClasses.isJsSpace(s[end - 1]) { end -= 1 }
        return Array(s[start..<end])
    }

    /// Trims as Mermaid does, then turns `<br>`, `<br/>` and `<br />` (any case) into `\n`.
    static func cleanLabel(_ raw: [UInt16]) -> String {
        let s = jsTrim(raw)
        if !s.contains(ch("<")) { return utf16String(s) }
        var out: [UInt16] = []
        out.reserveCapacity(s.count)
        var i = 0
        while i < s.count {
            let c = s[i]
            if c == ch("<") && i + 2 < s.count && (s[i + 1] == ch("b") || s[i + 1] == ch("B")) && (s[i + 2] == ch("r") || s[i + 2] == ch("R")) {
                var j = i + 3
                while j < s.count && CharClasses.isJsSpace(s[j]) { j += 1 }
                if j < s.count && s[j] == ch("/") { j += 1 }
                if j < s.count && s[j] == ch(">") {
                    out.append(ch("\n"))
                    i = j + 1
                    continue
                }
            }
            out.append(c)
            i += 1
        }
        return utf16String(out)
    }

    /// A range of original offsets without building a `FlowSource`, for sources over the length limit.
    static func plainRange(_ source: [UInt16], _ start: Int, _ end: Int) -> SourceRange {
        var line = 1
        var lineStart = 0
        var startLine = 1
        var startColumn = 1
        var i = 0
        while true {
            if i == start {
                startLine = line
                startColumn = i - lineStart + 1
            }
            if i == end || i >= source.count { break }
            let c = source[i]
            if c == ch("\n") || (c == ch("\r") && !(i + 1 < source.count && source[i + 1] == ch("\n"))) {
                line += 1
                lineStart = i + 1
            }
            i += 1
        }
        return SourceRange(start: start, end: end, startLine: startLine, startColumn: startColumn, endLine: line, endColumn: end - lineStart + 1)
    }
}
