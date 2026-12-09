/// The flowchart parser: Mermaid 12.2.0's flow.jison grammar for the milestone 1 subset, written as
/// plain loops over `FlowLexer`'s tokens. No recursion; each statement is parsed into a pending list
/// and applied only when the whole statement is good, so lenient mode can skip it cleanly.
///
/// Supported: the `flowchart` / `graph` header with a direction; node ids; rectangle `[ ]`, round
/// `( )`, stadium `([ ])`, diamond `{ }` and circle `(( ))` nodes with plain or quoted labels; solid,
/// dotted, thick and invisible links with no mark, an arrow, a cross or a circle at the end or the same
/// mark at both ends, any length, with `|label|` or `-- label -->` labels and edge ids (`e1@-->`);
/// edge data (`e1@{ animate: true }`); node lists (`A & B --> C & D`); chains; `;` and newlines; `%%`
/// comments; `subgraph` … `end` blocks, nested, and `direction` statements; Markdown string labels;
/// `classDef`, `class`, `:::`, `style`, `linkStyle`, `click`, `accTitle` and `accDescr` statements;
/// frontmatter and `%%{init}%%` directives (`ConfigReader`). Anything else is reported with an `MF2xxx` code.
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
final class FlowParser: ProblemSink {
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
        /// What shape data after the node sets (`A@{ … }`), or nil without any.
        var data: ShapeFields? = nil
        var markdown: String?
        var spans: [TextSpan] = []
        var styleClass: [UInt16]?
        /// Edge data, when the id is an edge's (`e1@{ … }`): Mermaid makes no node for it.
        var edgeData: PendingEdgeData? = nil
    }

    /// A link. An inline label (`-- text -->`) is kept as its range, `labelStart` to `labelEnd`, and cleaned
    /// only when the statement is applied: it can run over many lines to a link far ahead, and lenient
    /// recovery meets it again on every one of them. `label` is the pipe label; `labelStart` is -1 without
    /// an inline label. `labelQuoted` is true for an inline label in quotes; `markdown` for a Markdown
    /// label (pipe or inline), whose source `label` or the range holds. `userId` is the id written
    /// before the link (`e1@-->` gives `e1`), or nil.
    private final class LinkInfo {
        let stroke: EdgeStroke
        let head: EdgeHead
        let startHead: EdgeHead
        let length: Int
        let label: String?
        let labelStart: Int
        let labelEnd: Int
        let labelQuoted: Bool
        let userId: [UInt16]?
        let markdown: Bool

        init(
            _ stroke: EdgeStroke, _ head: EdgeHead, _ startHead: EdgeHead, _ length: Int, _ label: String?, _ labelStart: Int,
            _ labelEnd: Int, _ labelQuoted: Bool, _ userId: [UInt16]?, _ markdown: Bool
        ) {
            self.stroke = stroke
            self.head = head
            self.startHead = startHead
            self.length = length
            self.label = label
            self.labelStart = labelStart
            self.labelEnd = labelEnd
            self.labelQuoted = labelQuoted
            self.userId = userId
            self.markdown = markdown
        }
    }

    /// An edge a statement makes, worked out before anything is applied. `from` and `to` index `refs`;
    /// `count` is how many edges from the same node to the same node came before it; `mermaidId` is
    /// Mermaid's id for it (`userId`, or `L_` + from + `_` + to + `_` + Mermaid's counter).
    private struct PlannedEdge {
        let from: Int
        let to: Int
        let link: LinkInfo
        let count: Int
        let mermaidId: [UInt16]
        let userId: [UInt16]?
    }

    /// Edge data (`e1@{ … }`) for edge `edge`, to apply when its statement is.
    private struct PendingEdgeData {
        let edge: Int
        let data: EdgeData.Parsed
    }

    private struct NodeEntry {
        let id: String
        /// `id` as UTF-16 code units.
        let key: [UInt16]
        var label: String
        var shape: NodeShape
        var start: Int
        var end: Int
        // A Markdown label's source (shape data's labels are Markdown unless labelType says not) and its runs.
        var markdown: String?
        var spans: [TextSpan] = []
        var classes: [String] = []
        var styles: [String] = []
        var link: String?
        var linkTarget: String?
        var callback: String?
        var callbackArgs: [String] = []
        var clicked = false

        // Set by shape data (FlowDB.addVertex keeps each until a later block replaces it).
        var icon: String?
        var image: String?
        var form: String?
        var pos: String?
        var constraint: String?
        var assetWidth: Double?
        var assetHeight: Double?

        func asset() -> NodeAsset? {
            if icon == nil && image == nil && form == nil && pos == nil && constraint == nil && assetWidth == nil && assetHeight == nil {
                return nil
            }
            return NodeAsset(icon: icon, image: image, form: form, pos: pos, constraint: constraint, width: assetWidth, height: assetHeight)
        }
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
    private var src: MermaidSource?
    private var text: [UInt16] = []
    private var lexer = FlowLexer(Array("\n".utf16))
    private var virtualNewline = 0
    private var textCharge = TextCharge([])
    private var peeked: Token?

    /// Tokens lexed so far, and how many of them `control` has been charged for.
    private var lexed = 0
    private var charged = 0

    private var direction = FlowDirection.tb
    private var nodes: [NodeEntry] = []
    private var nodeIndex: [[UInt16]: Int] = [:]
    private var edges: [FlowEdge] = []
    private var edgeCounts: [[UInt16]: Int] = [:]

    // Mermaid's id of each edge (`e1`, or `L_A_B_0`) to the first edge that has it: edge data
    // (`e1@{ … }`) and `class` go to that edge, and Mermaid makes no node for an id an edge has.
    private var edgeIds: [[UInt16]: Int] = [:] // lookup only, never iterated

    // Styles, classes and clicks (Mermaid's FlowDB): per edge, its classes, `linkStyle` declarations and
    // curve (`interpolate`, which edge data's `curve` sets too); the class definitions in order;
    // `linkStyle default`; tooltips by id; accessibility; and what the frontmatter and directives say.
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

    // A vertex statement: its vertices in order, split into Mermaid's `node` groups (`A & B` is one
    // group of two) by groupStarts, and the link between each group and the next.
    private var refs: [VertexRef] = []
    private var groupStarts: [Int] = []
    private var pendingLinks: [LinkInfo] = []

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

    /// The source already preprocessed by `Families.parse`, or nil to preprocess it here.
    private let prepared: MermaidSource?

    /// False when no Mermaid detector matched the source (`Families.parse` sends it here anyway): a
    /// missing header is then an unknown diagram type, not a malformed flowchart header.
    private let detected: Bool

    init(_ source: String, _ mode: ParseMode, _ limits: Limits, _ control: Control = Control(), prepared: MermaidSource? = nil, detected: Bool = true) {
        self.source = Array(source.utf16)
        self.mode = mode
        self.limits = limits
        self.control = control
        self.prepared = prepared
        self.detected = detected
    }

    /// The same parser over UTF-16 units `Families.parse` already has.
    init(units source: [UInt16], _ mode: ParseMode, _ limits: Limits, _ control: Control, prepared: MermaidSource, detected: Bool = true) {
        self.source = source
        self.mode = mode
        self.limits = limits
        self.control = control
        self.prepared = prepared
        self.detected = detected
    }

    func parse() -> ParseResult {
        if source.count > limits.maxSourceLength {
            diagnostics.append(ParseContext.sourceTooLongDiagnostic(source, limits.maxSourceLength))
            return ParseResult(model: nil, diagnostics: diagnostics, statements: statements)
        }
        let s = prepared ?? MermaidSource(source)
        src = s
        text = s.text
        virtualNewline = s.virtualNewline
        lexer = FlowLexer(text, strict: mode == .strict)
        textCharge = TextCharge(text)

        readConfig(s)
        if !stopped { parseHeader() }
        while !stopped && !faulted {
            // One check per statement loop step: the tokens lexed since the last check, plus one, and
            // the text read (ParseContext.step).
            if !control.charge(lexed - charged + 1 + textCharge.through(lexer.position)) {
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
        // The text no step reached first (ParseContext.result).
        if !stopped && !control.charge(textCharge.through(text.count)) { stopForControl() }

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
                classes: e.classes, styles: e.styles, labelMarkdown: e.markdown, labelSpans: e.spans, click: click, tooltip: tooltips[e.key],
                asset: e.asset()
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
                    range: e.range, mermaidId: e.mermaidId, startHead: e.startHead, userId: e.userId, animate: e.animate,
                    animation: e.animation, classes: classes, styles: styles, interpolate: interpolate, labelMarkdown: e.labelMarkdown,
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

    /// One end of a (start, end) pair from `MermaidSource`.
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

    var isStopped: Bool { stopped }

    func report(_ diagnostic: Diagnostic) {
        diagnostics.append(diagnostic)
    }

    /// A problem whose severity depends on the mode: an error that stops strict mode, or a lenient warning.
    func problemAt(_ code: DiagnosticCode, _ message: String, _ at: SourceRange) {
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

    /// Charges `units` to `control` (the configuration's reading, `SourceConfig`); false, the parse stopped, when it says stop.
    func charge(_ units: Int) -> Bool {
        if control.charge(units) { return true }
        stopForControl()
        return false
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
        case .SHAPE_DATA: what = "Shape data is not closed with '}'"
        case .SHAPE_DATA_STR: what = "A string (\") in shape data is not closed"
        case .CALLBACK_NAME, .CALLBACK_ARGS: what = "A click callback is not closed with ')'"
        case .ACC_DESCR_MULTILINE: what = "An accessibility description is not closed with '}'"
        default: what = "A label is not closed"
        }
        return fail(.unterminated, "\(what) before the end of the input", openStart, text.count)
    }

    // ---- Header ----

    /// `MF1001`'s message for a source without a flowchart header, `found` being its first line (cut at
    /// 24 UTF-16 units) or nil when it is empty. With no Mermaid detector matched it is an unknown
    /// diagram type; a source Mermaid reads as a flowchart (`graphs TD`) has a malformed header.
    private func headerMessage(_ found: String?) -> String {
        switch (detected, found) {
        case (true, let found?): "Expected a 'flowchart' or 'graph' header; found '\(found)'"
        case (true, nil): "Expected a 'flowchart' or 'graph' header; the source is empty"
        case (false, let found?): "Unknown diagram type; a diagram starts with its type, such as 'flowchart' or 'sequenceDiagram'; found '\(found)'"
        case (false, nil): "The source is empty; a diagram starts with its type, such as 'flowchart' or 'sequenceDiagram'"
        }
    }

    private func parseHeader() {
        let graph = peek()
        if !(MermaidSource.startsWith(text, "graph", 0) || MermaidSource.startsWith(text, "flowchart", 0)) || graph.type != .GRAPH {
            var end = 0
            while end < text.count - 1 && char(end) != ch("\n") { end += 1 }
            let found: String? = end > 0 ? slice(0, codePointEnd(0, min(end, 24))) : nil
            fatal(.unknownDiagramType, headerMessage(found), 0, end, true)
            return
        }
        consume()
        let headerStart = graph.start
        if slice(graph.start, graph.end) == "flowchart-elk" {
            // Mermaid's `layout: elk`, asked for by the header: read as `flowchart`, laid out as every
            // flowchart is, with the note the `layout` key gets (ELK's licence keeps it out of merfolk).
            report(
                Diagnostic(
                    code: .ignoredConfig, severity: .info,
                    message: "The 'flowchart-elk' header is read as 'flowchart': merfolk lays out every flowchart itself",
                    range: range(graph.start, graph.end)
                )
            )
        } else if slice(graph.start, graph.end) != "graph" && slice(graph.start, graph.end) != "flowchart" {
            problem(.unsupportedSyntax, "'\(slice(graph.start, graph.end))' is not supported yet; it is read as 'flowchart'", graph.start, graph.end)
            if stopped { return }
        }
        let d = consume()
        if d.type == .NODIR {
            direction = .tb
            let newline = MermaidSource.indexOf(text, ch("\n"), d.start)
            addStatement(headerStart, newline + 1, .header, newline < virtualNewline)
            return
        }
        if d.type != .DIR {
            problem(.invalidDirection, "Unknown direction \(describe(d)); use TB, TD, BT, LR or RL", d.start, d.end)
            if stopped { return }
            // Lenient: top to bottom, and skip the rest of the header line.
            direction = .tb
            let newline = MermaidSource.indexOf(text, ch("\n"), d.start)
            lexer.reset(newline + 1)
            peeked = nil
            addStatement(headerStart, newline + 1, .header, newline < virtualNewline)
            return
        }
        let value = MermaidLexing.jsTrim(units(d.start, d.end))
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
        groupStarts.removeAll()
        pendingLinks.removeAll()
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
            pendingId = MermaidLexing.jsTrim(raw)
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
            if markdown { pendingTitleMarkdown = utf16String(MermaidLexing.jsTrim(raw)) }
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

    /// `node (link node)*`, then optional spaces, where a `node` is a node list (Mermaid's `vertexStatement`).
    /// Any vertex may carry edge data, `e1@{ … }`. Leaves the separator unconsumed.
    ///
    /// A chain can run over thousands of lines (a link takes the line break after it), so each link is a
    /// check, charged the tokens lexed since the last: the statement loop's units, charged sooner.
    private func parseVertexStatement() -> Bool {
        if !parseNodeGroup(true) { return false }
        while true {
            let t = peek()
            if isSeparator(t.type) { return true }
            if t.type == .LINK || t.type == .START_LINK || t.type == .LINK_ID {
                if !control.charge(lexed - charged) {
                    stopForControl()
                    return false
                }
                charged = lexed
                guard let link = parseLink() else { return false }
                pendingLinks.append(link)
                if !parseNodeGroup(false) { return false }
                continue
            }
            return failAfterVertex(t)
        }
    }

    // ---- Node lists ----

    /// Mermaid's `node`: `vertex (spaces '&' spaces vertex)*`, added to `refs` as one group, each vertex
    /// with the shape data after it, if any. Spaces after the last vertex are taken too.
    /// `first` is true for the statement's first group.
    private func parseNodeGroup(_ first: Bool) -> Bool {
        groupStarts.append(refs.count)
        guard let v = parseNode(first) else { return false }
        refs.append(v)
        while peek().type == .SPACE {
            consume()
            if peek().type != .AMP { return true }
            consume()
            let space = peek()
            if space.type != .SPACE { return failUnexpected(space, "a space after '&' in a node list") }
            consume()
            guard let next = parseNode(false) else { return false }
            refs.append(next)
            if !checkLong() { return false }
        }
        return true
    }

    /// A check inside a node list (thousands of nodes joined by `&` are one statement, with no link to
    /// check at) once `checkTokens` tokens have been lexed since the last charge: charges them, as the
    /// next statement step would. False, with the parse stopped, when `control` says stop.
    private func checkLong() -> Bool {
        if lexed - charged < Self.checkTokens { return true }
        if !control.charge(lexed - charged) {
            stopForControl()
            return false
        }
        charged = lexed
        return true
    }

    /// A node and the shape data after it, if any (flow.jison's `node shapeData`). `first` is true for the
    /// statement's first vertex.
    private func parseNode(_ first: Bool) -> VertexRef? {
        guard let ref = parseVertex(first) else { return nil }
        if peek().type != .SHAPE_DATA { return ref }
        return parseShapeData(ref)
    }

    private func failAfterVertex(_ t: Token) -> Bool {
        switch t.type {
        case .AMP: return failToken(.unexpectedToken, "Expected a space before '&' in a node list", t)
        case .SHAPE_DATA: return failToken(.unexpectedToken, "Shape data '@{ }' must follow a node directly", t)
        default: return failUnexpected(t, "a link, ';' or a line break")
        }
    }

    // ---- Edge data ----

    /// Shape data on an edge's id (Mermaid's `L_A_B_0`, or one the source gave), `v`'s: Mermaid's addVertex
    /// loads the YAML, then makes no node and gives the edge the data's `animate`, `animation` and `curve`
    /// (see `EdgeData`), wherever the vertex is in its statement (a node list, a chain). The statement
    /// goes on: an edge it makes to or from the id is `MF2003` when it is applied (`danglingEnd`).
    /// `metadata` is the joined text; `start` to `end` is `@{` to the last `}`. Returns `v` with the data,
    /// or nil on failure.
    private func parseEdgeData(_ v: VertexRef, _ edge: Int, _ metadata: [UInt16], _ start: Int, _ end: Int) -> VertexRef? {
        let outcome = EdgeData.read(metadata)
        guard let data = outcome.parsed else {
            _ = fail(outcome.code ?? .unsupportedSyntax, outcome.message ?? "", start, end)
            return nil
        }
        var with = v
        with.edgeData = PendingEdgeData(edge: edge, data: data)
        return with
    }

    private func danglingMessage(_ id: [UInt16]) -> String {
        "'\(quote(id))' is an edge's id, so Mermaid makes no node for it; edges to it are not supported"
    }

    private func isIdToken(_ type: Tok) -> Bool {
        switch type {
        case .NUM, .NODE_STRING, .DOWN, .MINUS, .DEFAULT, .COMMA, .COLON, .AMP, .BRKT, .MULT, .UNICODE_TEXT: return true
        default: return false
        }
    }

    /// `idString` and an optional shape with its label. `first` is true for the statement's first
    /// vertex, which is not looked up in `failedNodes`: a failed statement that started at it is always
    /// the one before.
    private func parseVertex(_ first: Bool) -> VertexRef? {
        let t = peek()
        // Id tokens never change the lexer stack, so it was empty before this one too.
        if isIdToken(t.type) && lexer.depth == 0 {
            if !first, let known = failedNodes[t.start], known.type == t.type, known.end == t.end {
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
                // `{{text}}`: a hexagon.
                consume()
                guard let l = parseLabel() else { return nil }
                label = l
                guard expect(.DIAMOND_STOP, open, "'}'") != nil else { return nil }
                guard let e = expect(.DIAMOND_STOP, open, "'}'") else { return nil }
                end = e
                shape = .hexagon
            } else {
                guard let l = parseLabel() else { return nil }
                label = l
                guard let e = expect(.DIAMOND_STOP, open, "'}'") else { return nil }
                end = e
                shape = .diamond
            }
        case .SUBROUTINESTART, .CYLINDERSTART, .DOUBLECIRCLESTART, .ELLIPSE_START, .TAGEND, .TRAPSTART, .INVTRAPSTART,
            .VERTEX_WITH_PROPS_START:
            guard let bracket = parseBracketShape(id, key, start, open), let l = bracket.label, let s = bracket.shape else { return nil }
            label = l
            shape = s
            end = bracket.end
        default:
            let styleClass = parseStyleClass()
            if failure != nil { return nil }
            return VertexRef(id: id, key: key, label: nil, shape: nil, start: start, end: end, styleClass: styleClass)
        }
        let markdown = labelMarkdown
        let styleClass = parseStyleClass()
        if failure != nil { return nil }
        if let markdown {
            let drawn = MarkdownLabel.parse(FlowParser.cleanLabel(Array(markdown.utf16)), control)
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

    /// The bracket shapes after the first five (flow.jison's `vertex` rules): `[[ ]]`, `[( )]`,
    /// `((( )))`, `(- -)`, `> ]`, the four of `[/`, `[\` with `/]`, `\]`, and `[|field:value|text]`.
    /// The current token is the opening one.
    private func parseBracketShape(_ id: String, _ key: [UInt16], _ start: Int, _ open: Token) -> VertexRef? {
        consume()
        let shape: NodeShape
        let label: String
        let end: Int
        switch open.type {
        case .SUBROUTINESTART:
            guard let l = parseLabel() else { return nil }
            label = l
            guard let e = expect(.SUBROUTINEEND, open, "']]'") else { return nil }
            end = e
            shape = .subroutine
        case .CYLINDERSTART:
            guard let l = parseLabel() else { return nil }
            label = l
            guard let e = expect(.CYLINDEREND, open, "')]'") else { return nil }
            end = e
            shape = .cylinder
        case .DOUBLECIRCLESTART:
            guard let l = parseLabel() else { return nil }
            label = l
            guard let e = expect(.DOUBLECIRCLEEND, open, "')))'") else { return nil }
            end = e
            shape = .doubleCircle
        case .ELLIPSE_START:
            guard let l = parseLabel() else { return nil }
            label = l
            guard let e = expect(.ELLIPSE_END, open, "'-)'") else { return nil }
            end = e
            shape = .ellipse
        case .TAGEND:
            guard let l = parseLabel() else { return nil }
            label = l
            guard let e = expect(.SQE, open, "']'") else { return nil }
            end = e
            shape = .odd
        case .TRAPSTART, .INVTRAPSTART:
            guard let l = parseLabel() else { return nil }
            label = l
            let close = peek()
            if close.type != .TRAPEND && close.type != .INVTRAPEND {
                if close.type == .EOF { failUnterminated(open.start) } else { failUnexpected(close, "'/]' or '\\]'") }
                return nil
            }
            end = consume().end
            // `[/ /]` leans right, `[\ \]` left; `[/ \]` is wider at the bottom, `[\ /]` at the top.
            if open.type == .TRAPSTART {
                shape = close.type == .INVTRAPEND ? .leanRight : .trapezoid
            } else {
                shape = close.type == .TRAPEND ? .leanLeft : .invTrapezoid
            }
        default:
            // `[|field:value|text]`: Mermaid keeps the field as a property (`borders`), which merfolk
            // does not draw; the node is a rectangle.
            guard expect(.NODE_STRING, open, "a property name") != nil else { return nil }
            guard expect(.COLON, open, "':'") != nil else { return nil }
            guard expect(.NODE_STRING, open, "a property value") != nil else { return nil }
            guard expect(.PIPE, open, "'|'") != nil else { return nil }
            guard let l = parseLabel() else { return nil }
            label = l
            guard let e = expect(.SQE, open, "']'") else { return nil }
            end = e
            shape = .rectangle
        }
        return VertexRef(id: id, key: key, label: label, shape: shape, start: start, end: end)
    }

    /// Shape data after a node, `@{ … }`: one block, or several back to back, which Mermaid joins (its
    /// `shapeData` rule). Read at once, so an error in it is reported before anything after it, as
    /// Mermaid's `addVertex` throws as soon as the rule is reduced. Returns `ref` with the data, or nil
    /// on failure. The current token is SHAPE_DATA.
    private func parseShapeData(_ ref: VertexRef) -> VertexRef? {
        let open = peek()
        var metadata: [UInt16] = []
        var end = open.end
        var inString = false
        while peek().type == .SHAPE_DATA {
            // `@{` itself adds nothing (jison's yytext is "").
            consume()
            while true {
                let t = peek()
                if t.type == .SHAPE_DATA_TEXT {
                    consume()
                    if t.end == t.start + 1 && char(t.start) == ch("\"") {
                        metadata.append(ch("\""))
                        inString = !inString
                    } else if inString {
                        appendStringContent(&metadata, t.start, t.end)
                    } else {
                        metadata.append(contentsOf: units(t.start, t.end))
                    }
                    continue
                }
                if t.type == .SHAPE_DATA_END {
                    end = consume().end
                    break
                }
                if t.type == .EOF {
                    failUnterminated(open.start)
                } else {
                    failUnexpected(t, "'}'")
                }
                return nil
            }
        }
        let forCluster = clusterIndex[ref.key] != nil
        if !forCluster, let edge = edgeIds[ref.key] {
            return parseEdgeData(ref, edge, metadata, open.start, end)
        }
        let outcome = ShapeData.read(metadata, forCluster)
        if let code = outcome.code {
            fail(code, outcome.message ?? "", open.start, end)
            return nil
        }
        var updated = VertexRef(
            id: ref.id, key: ref.key, label: ref.label, shape: ref.shape, start: ref.start, end: end, markdown: ref.markdown,
            spans: ref.spans, styleClass: ref.styleClass
        )
        updated.data = outcome.fields
        return updated
    }

    /// A `"…"` string's text inside shape data: each line break and the white space after it become `<br/>` (flow.jison).
    private func appendStringContent(_ out: inout [UInt16], _ start: Int, _ end: Int) {
        var i = start
        while i < end {
            let c = char(i)
            if c == ch("\n") {
                i += 1
                while i < end && CharClasses.isJsSpace(char(i)) { i += 1 }
                out.append(contentsOf: Array("<br/>".utf16))
                continue
            }
            out.append(c)
            i += 1
        }
    }

    /// Label text: TEXT tokens (the trapezoid and ellipse states give several), one STR token, or a Markdown
    /// string (one MD_STR). For Markdown, `labelMarkdown` is set to its source, trimmed, and that is what is
    /// returned; otherwise it is nil.
    private func parseLabel() -> String? {
        labelMarkdown = nil
        let t = peek()
        if t.type == .STR {
            consume()
            return FlowParser.cleanLabel(units(t.start, t.end))
        }
        if t.type == .TEXT {
            var end = consume().end
            while peek().type == .TEXT { end = consume().end }
            return FlowParser.cleanLabel(units(t.start, end))
        }
        if t.type == .MD_START {
            consume()
            let md = peek()
            if md.type != .MD_STR {
                failUnexpected(md, "Markdown text")
                return nil
            }
            consume()
            let source = utf16String(MermaidLexing.jsTrim(units(md.start, md.end)))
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

    /// A link with its optional label and edge id. The current token is LINK, START_LINK or LINK_ID
    /// (`e1@`, which must be followed by one of the others).
    private func parseLink() -> LinkInfo? {
        let linkStart = peek().start
        var userId: [UInt16]?
        if peek().type == .LINK_ID {
            let idToken = consume()
            userId = edgeId(units(idToken.start, idToken.end))
            let next = peek()
            if next.type != .LINK && next.type != .START_LINK {
                failUnexpected(next, "a link such as '-->' after the edge id \(describe(idToken))")
                return nil
            }
        }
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
        if info.type == "INVALID" {
            let r = trimmed(Token(.LINK, linkStart, linkEnd))
            fail(.unsupportedEdge, "Edges whose two ends do not match are not supported yet", r.start, r.end)
            return nil
        }
        let stroke: EdgeStroke
        switch info.stroke {
        case "thick": stroke = .thick
        case "dotted": stroke = .dotted
        case "invisible": stroke = .invisible
        default: stroke = .solid
        }
        // Mermaid's flowDb.destructEdgeType, and getData: an invisible link has no marks.
        var head = EdgeHead.none
        var startHead = EdgeHead.none
        if stroke != .invisible {
            let double = info.type.utf16HasPrefix("double_")
            switch double ? info.type.utf16DropFirst(7) : info.type {
            case "arrow_point": head = .arrow
            case "arrow_cross": head = .cross
            case "arrow_circle": head = .circle
            default: head = .none
            }
            if double { startHead = head }
        }
        let length = info.length > 10 ? 10 : info.length
        let cleaned = label
        return LinkInfo(
            stroke, head, startHead, length, cleaned == nil || cleaned?.isEmpty == true ? nil : cleaned,
            labelStart, labelEnd, labelQuoted, userId, markdown
        )
    }

    /// The id an edge id token gives (`e1@` gives `e1`): Mermaid's `id.replace('@', '')`, which removes the first `@`.
    private func edgeId(_ written: [UInt16]) -> [UInt16] {
        var out = written
        if let at = written.firstIndex(of: ch("@")) { out.remove(at: at) }
        return out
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

    // ---- Mermaid's FlowDB.destructLink, ported as written (on UTF-16 code units) ----

    private func destructStartLink(_ raw: [UInt16]) -> MermaidLink {
        var str = MermaidLexing.jsTrim(raw)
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
        let str = MermaidLexing.jsTrim(raw)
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
        // Limits first, so a statement is applied whole or not at all. (A vertex Mermaid makes no node
        // for, because an edge has its id, still counts towards the node limit here, unless it has edge
        // data: then it is known to be an edge's.)
        var seen = Set<[UInt16]>()
        var count = nodes.count
        for r in refs {
            if r.edgeData == nil && nodeIndex[r.key] == nil && seen.insert(r.key).inserted {
                count += 1
                if count > limits.maxNodes {
                    fatal(.tooManyNodes, "More than \(limits.maxNodes) nodes", r.start, r.end, mode == .strict)
                    return
                }
            }
        }
        if !withinEdgeLimit() { return }
        var swallowed = [Bool](repeating: false, count: refs.count)
        let planned = planEdges(&swallowed)
        let dangling = danglingEnd(planned, swallowed)
        if dangling >= 0 {
            let r = ref(dangling)
            problem(.unsupportedEdge, danglingMessage(r.key), r.start, r.end)
            if !stopped { addStatement(statementStart, statementEnd(sep), .skipped, statementComplete(sep)) }
            return
        }
        for i in refs.indices {
            let r = refs[i]
            if swallowed[i] {
                // Mermaid makes no node: edge data goes to the edge, and so does `:::` (setClass).
                if let edgeData = r.edgeData { applyEdgeData(edgeData) }
                if let styleClass = r.styleClass { setClass(splitIds(r.key), utf16String(styleClass), false) }
                continue
            }
            let label = r.label
            let shape = r.shape
            let index: Int
            if let known = nodeIndex[r.key] {
                index = known
                guard index >= 0 && index < nodes.count else {
                    fault = true
                    return
                }
                if let label, let shape {
                    nodes[index].label = label
                    nodes[index].shape = shape
                    nodes[index].start = r.start
                    nodes[index].end = r.end
                }
            } else {
                index = nodes.count
                nodeIndex[r.key] = index
                nodes.append(NodeEntry(id: r.id, key: r.key, label: label ?? r.id, shape: shape ?? .rectangle, start: r.start, end: r.end))
            }
            // A bracket label is text, a string or a Markdown string (FlowDB.addVertex's labelType).
            if label != nil && shape != nil {
                nodes[index].markdown = r.markdown
                nodes[index].spans = r.spans
            }
            if let data = r.data {
                applyShapeData(&nodes[index], data)
                nodes[index].start = r.start
                nodes[index].end = r.end
            }
            // `A:::name`, right after the node is added, as Mermaid's styledVertex does.
            if let styleClass = r.styleClass { setClass(splitIds(r.key), utf16String(styleClass), false) }
        }
        var lastLink: LinkInfo?
        var label: String?
        var markdown: String?
        var spans: [TextSpan] = []
        for p in planned {
            let from = ref(p.from)
            let to = ref(p.to)
            let link = p.link
            if link !== lastLink {
                // One link can make many edges (a node list): warn and clean its label once.
                lastLink = link
                if link.labelStart >= 0 && !link.labelQuoted && !link.markdown { warnIfMermaidRejects(link) }
                var raw = link.label
                if link.labelStart >= 0 {
                    let cleaned = FlowParser.cleanLabel(units(link.labelStart, link.labelEnd))
                    raw = cleaned.isEmpty ? nil : cleaned
                }
                label = raw
                markdown = nil
                spans = []
                if link.markdown, let raw {
                    let source = link.labelStart < 0 ? raw : utf16String(MermaidLexing.jsTrim(units(link.labelStart, link.labelEnd)))
                    let drawn = MarkdownLabel.parse(FlowParser.cleanLabel(Array(source.utf16)), control)
                    markdown = source
                    label = drawn.text.isEmpty ? nil : drawn.text
                    spans = drawn.spans
                }
            }
            edgeCounts[from.key + [0] + to.key] = p.count + 1
            let id = "edge:" + from.id + "->" + to.id + "#" + String(p.count)
            edges.append(FlowEdge(
                elementId: id, from: from.id, to: to.id, stroke: link.stroke, head: link.head,
                length: link.length, label: label, range: range(from.start, to.end),
                mermaidId: utf16String(p.mermaidId), startHead: link.startHead, userId: p.userId.map { utf16String($0) },
                labelMarkdown: markdown, labelSpans: spans
            ))
            if edgeIds[p.mermaidId] == nil { edgeIds[p.mermaidId] = edges.count - 1 }
            edgeClasses.append([])
            edgeStyles.append([])
            edgeInterpolate.append(defaultInterpolate)
        }
        // Mermaid's vertex statement value: every node it mentions, for the enclosing subgraph.
        if let block = blocks.last {
            for i in refs.indices where !swallowed[i] { block.add(refs[i].key) }
        }
        addStatement(statementStart, statementEnd(sep), .graph, statementComplete(sep))
    }

    private func statementEnd(_ sep: Token) -> Int { sep.type == .EOF ? sep.start : sep.start + 1 }

    private func statementComplete(_ sep: Token) -> Bool { sep.type != .EOF && sep.start < virtualNewline }

    /// `refs[i]`, checked.
    private func ref(_ i: Int) -> VertexRef {
        if i >= 0 && i < refs.count { return refs[i] }
        fault = true
        return VertexRef(id: "", key: [], label: nil, shape: nil, start: 0, end: 0)
    }

    /// `groupStarts[k]`, checked.
    private func groupStart(_ k: Int) -> Int { groupStarts.checked(k, or: 0, fault: &fault) }

    /// Group `k` of the statement: `refs` from groupStarts[k] to `groupEnd`.
    private func groupEnd(_ k: Int) -> Int { k + 1 < groupStarts.count ? groupStart(k + 1) : refs.count }

    /// Whether the edges the statement makes fit in `Limits.maxEdges`; if not, the limit error at the
    /// first edge past it. The edges of a node list are counted, not made, since `A & … --> B & …` can
    /// stand for very many.
    private func withinEdgeLimit() -> Bool {
        var total = 0
        for k in stride(from: 1, to: groupStarts.count, by: 1) {
            total = total &+ (groupEnd(k - 1) - groupStart(k - 1)) &* (groupEnd(k) - groupStart(k))
        }
        if edges.count &+ total <= limits.maxEdges { return true }
        // Wrapping subtraction: Limits rejects negative values, but an overflow here must never trap.
        var left = limits.maxEdges &- edges.count
        for k in stride(from: 1, to: groupStarts.count, by: 1) {
            let targets = groupEnd(k) - groupStart(k)
            let size = (groupEnd(k - 1) - groupStart(k - 1)) &* targets
            if left < size {
                guard targets > 0 else {
                    fault = true
                    return false
                }
                let from = ref(groupStart(k - 1) + left / targets)
                let to = ref(groupStart(k) + left % targets)
                fatal(.tooManyEdges, "More than \(limits.maxEdges) edges", from.start, to.end, mode == .strict)
                return false
            }
            left = left &- size
        }
        return true
    }

    /// The statement's edges, in Mermaid's order, and which vertices Mermaid makes no node for
    /// (`swallowed`). Mermaid's grammar adds a group's vertices before the edges into it, and its addLink
    /// links every node of one group to every node of the next (sources outer, targets inner); only the
    /// edge from the last source to the first target (compared by id) takes the link's id, and only if
    /// no edge has it yet. Its addVertex makes no node for an id that an edge already has.
    private func planEdges(_ swallowed: inout [Bool]) -> [PlannedEdge] {
        var planned: [PlannedEdge] = []
        var newIds = Set<[UInt16]>() // lookup only, never iterated
        var newCounts: [[UInt16]: Int] = [:] // lookup only, never iterated
        for k in groupStarts.indices {
            let start = groupStart(k)
            let end = groupEnd(k)
            for i in stride(from: start, to: end, by: 1) {
                let key = ref(i).key
                if i >= 0 && i < swallowed.count { swallowed[i] = edgeIds[key] != nil || newIds.contains(key) }
            }
            if k == 0 { continue }
            guard k - 1 < pendingLinks.count else {
                fault = true
                continue
            }
            let link = pendingLinks[k - 1]
            let sources = groupStart(k - 1)
            let lastSource = ref(start - 1).key
            let firstTarget = ref(start).key
            for i in stride(from: sources, to: start, by: 1) {
                for j in stride(from: start, to: end, by: 1) {
                    let from = ref(i).key
                    let to = ref(j).key
                    let key = from + [0] + to
                    let added = newCounts[key] ?? 0
                    let count = (edgeCounts[key] ?? 0) + added
                    newCounts[key] = added + 1
                    let wanted = from == lastSource && to == firstTarget ? link.userId : nil
                    var userId: [UInt16]?
                    if let wanted, edgeIds[wanted] == nil, !newIds.contains(wanted) { userId = wanted }
                    // Mermaid's counter: 0 for the first edge from `from` to `to`, then 2, 3, …
                    let mermaidId = userId ?? (Array("L_".utf16) + from + [ch("_")] + to + [ch("_")] + Array(String(count == 0 ? 0 : count + 1).utf16))
                    newIds.insert(mermaidId)
                    planned.append(PlannedEdge(from: i, to: j, link: link, count: count, mermaidId: mermaidId, userId: userId))
                }
            }
        }
        return planned
    }

    /// The first vertex Mermaid makes no node for (its id is an edge's) that an edge starts or ends at,
    /// and that is not a node or a cluster anyway; or -1. Mermaid keeps such an edge with no node at its
    /// end, which merfolk does not support.
    private func danglingEnd(_ planned: [PlannedEdge], _ swallowed: [Bool]) -> Int {
        var any = false
        for s in swallowed { any = any || s }
        if !any { return -1 }
        var made = Set<[UInt16]>() // lookup only, never iterated
        for i in refs.indices where !swallowed[i] { made.insert(refs[i].key) }
        for p in planned {
            for i in [p.from, p.to] {
                let key = ref(i).key
                let isSwallowed = i >= 0 && i < swallowed.count && swallowed[i]
                if isSwallowed && nodeIndex[key] == nil && clusterIndex[key] == nil && !made.contains(key) { return i }
            }
        }
        return -1
    }

    /// Edge data: the edge takes `animate`, `animation` and `curve`, as Mermaid's addVertex gives them.
    private func applyEdgeData(_ pending: PendingEdgeData) {
        guard pending.edge >= 0 && pending.edge < edges.count && pending.edge < edgeInterpolate.count else {
            fault = true
            return
        }
        // The curve is Mermaid's `interpolate`, which `linkStyle … interpolate` also sets: the later one wins.
        let e = edges[pending.edge]
        var animate = e.animate
        var animation = e.animation
        let data = pending.data
        for k in data.keys.indices {
            let v = data.values[k]
            switch data.keys[k] {
            case "animate": animate = v.truthy
            case "animation": animation = v.truthy ? v.text : nil
            case "curve": edgeInterpolate[pending.edge] = v.truthy ? v.text : nil
            default: break
            }
        }
        edges[pending.edge] = FlowEdge(
            elementId: e.elementId, from: e.from, to: e.to, stroke: e.stroke, head: e.head, length: e.length, label: e.label,
            range: e.range, mermaidId: e.mermaidId, startHead: e.startHead, userId: e.userId, animate: animate, animation: animation,
            classes: e.classes, styles: e.styles, interpolate: e.interpolate, labelMarkdown: e.labelMarkdown, labelSpans: e.labelSpans
        )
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
            st.callback = utf16String(MermaidLexing.jsTrim(units(name.start, name.end)))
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
        st.value = unclosed ? nil : MermaidLexing.jsTrim(units(v.start, v.end))
        return v
    }

    /// Applies the pending style, click or accessibility statement ended by `sep`.
    private func commitStyleStatement(_ sep: Token) {
        guard let st = pendingStyle else { return }
        switch st.keyword {
        case .STYLE:
            if edgeIds[st.target] != nil {
                // Mermaid's addVertex returns for an id an edge has: no node, and nothing is styled.
                checkStyles(st)
                break
            }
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
            if !addClassDef(st) { return }
        case .CLASS:
            if !setClass(splitIds(st.target), st.className, true) { return }
        case .LINKSTYLE:
            if !commitLinkStyle(st) { return }
        case .CLICK:
            if !commitClick(st) { return }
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
    ///
    /// The ids are one token and may repeat, and each takes every declaration again (`classDef a,a,… d1,…`
    /// stores ids × declarations, as Mermaid does): one unit per id and per declaration it stores, charged
    /// before they are stored, and a check every `checkStored` stored (and every `checkTokens` declarations
    /// read, twice). A class's lists are made the size the statement leaves them before the first is added
    /// (memory the system maps as it is filled; FlowParser.kt's `ChunkedList` grows a chunk at a time,
    /// since the JVM zeroes a new array in one step), so a class named thousands of times does not grow in
    /// copies of millions between two checks. False once the work budget stops the parse.
    private func addClassDef(_ st: StyleStatement) -> Bool {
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
                // A check every checkTokens declarations read, as a node list's tokens: a line of thousands.
                if declarations.count % Self.checkTokens == 0 && !control.charge(0) {
                    stopForControl()
                    return false
                }
            } else {
                current.append(c)
            }
            i += 1
        }
        declarations.append(current)
        checkStyle(utf16String(current), declarationStart, to)
        // The text styles, made once for all the ids.
        var styles: [String] = []
        var textStyles: [String] = []
        for (k, d) in declarations.enumerated() {
            if k % Self.checkTokens == Self.checkTokens - 1 && !control.charge(0) {
                stopForControl()
                return false
            }
            if MermaidSource.indexOf(d, "color", 0) >= 0 { textStyles.append(utf16String(replaceFirst(d, "fill", "bgFill"))) }
            styles.append(utf16String(d))
        }
        let ids = splitIds(st.target)
        if !control.charge(ids.count * (1 + styles.count + textStyles.count)) {
            stopForControl()
            return false
        }
        var named: [[UInt16]: Int] = [:] // lookup only, never iterated
        for id in ids { named[id, default: 0] += 1 }
        var stored = 0
        for id in ids {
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
                return true
            }
            if let times = named.removeValue(forKey: id) {
                classDefStyles[k].reserveCapacity(classDefStyles[k].count + times * styles.count)
                classDefTextStyles[k].reserveCapacity(classDefTextStyles[k].count + times * textStyles.count)
            }
            classDefStyles[k].append(contentsOf: styles)
            classDefTextStyles[k].append(contentsOf: textStyles)
            stored += styles.count + textStyles.count
            if stored >= Self.checkStored {
                stored = 0
                if !control.charge(0) {
                    stopForControl()
                    return false
                }
            }
        }
        return true
    }

    /// `s` with the first `old` replaced by `new`, as JavaScript's `String.replace` with a string.
    private func replaceFirst(_ s: [UInt16], _ old: String, _ new: String) -> [UInt16] {
        let i = MermaidSource.indexOf(s, old, 0)
        if i < 0 { return s }
        return Array(s[0..<i]) + Array(new.utf16) + Array(s[(i + old.utf16.count)...])
    }

    /// JavaScript's `ids.split(',')`.
    private func splitIds(_ ids: [UInt16]) -> [[UInt16]] {
        var out: [[UInt16]] = []
        var start = 0
        while true {
            let comma = MermaidSource.indexOf(ids, ch(","), start)
            if comma < 0 {
                out.append(Array(ids[min(start, ids.count)...]))
                return out
            }
            out.append(Array(ids[start..<comma]))
            start = comma + 1
        }
    }

    /// Mermaid's setClass: for each id (split at `,`), the class goes to the node with that id, the edge with
    /// that Mermaid id, and the subgraph with that id once its `end` has been read. A `class` statement's
    /// ids are one token however many there are, so `charge` charges one unit per id first. False once the
    /// work budget stops the parse.
    @discardableResult
    private func setClass(_ ids: [[UInt16]], _ className: String, _ charge: Bool) -> Bool {
        if charge && !control.charge(ids.count) {
            stopForControl()
            return false
        }
        for id in ids {
            if let n = nodeIndex[id] {
                if n >= 0 && n < nodes.count { nodes[n].classes.append(className) } else { fault = true }
            }
            if let e = edgeIds[id] {
                if e >= 0 && e < edgeClasses.count { edgeClasses[e].append(className) } else { fault = true }
            }
            if let c = clusterIndex[id] { cluster(c).classes.append(className) }
        }
        return true
    }

    /// Mermaid's updateLinkInterpolate, then updateLink, for each index in order. An index past the last
    /// edge so far (or written with a leading zero, which JavaScript does not read as one) is an error
    /// there: strict mode stops; lenient mode applies the indices before it and skips the rest.
    private func commitLinkStyle(_ st: StyleStatement) -> Bool {
        let interpolate = st.interpolate
        // The declarations every named edge takes, made once: one list shared by the statement's edges,
        // so a statement of thousands of declarations on thousands of edges costs its declarations once
        // here and in the scene (StyleListCache).
        var edgeList: [String]?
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
                    let styles: [String]
                    if let made = edgeList {
                        styles = made
                    } else {
                        var list = st.styles
                        var fill = false
                        for d in list where d.utf16.starts(with: "fill".utf16) {
                            fill = true
                        }
                        if !fill { list.append("fill:none") }
                        edgeList = list
                        styles = list
                    }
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

    /// Mermaid's setLink or setClickEvent, then setTooltip, for each id (split at `,`). The ids are one
    /// token and may repeat: one unit per id, charged first. The link is the same for every id, so it is
    /// sanitised once (up to 33 decoding rounds), and so are the arguments, which name the id only when
    /// there are none. False once the work budget stops the parse.
    private func commitClick(_ st: StyleStatement) -> Bool {
        let ids = splitIds(st.target)
        if !control.charge(ids.count) {
            stopForControl()
            return false
        }
        var link: String?
        var linkMade = false
        let shared: [String]? = st.isCallback && st.callbackArgs != nil ? CallbackArgs.split(st.callbackArgs, "") : nil
        for id in ids {
            guard let n = nodeIndex[id] else { continue }
            guard n >= 0 && n < nodes.count else {
                fault = true
                continue
            }
            nodes[n].clicked = true
            if st.isCallback {
                nodes[n].callback = st.callback
                nodes[n].callbackArgs = shared ?? CallbackArgs.split(nil, utf16String(id))
            } else {
                if !linkMade {
                    link = LinkUrl.format(st.link ?? [])
                    linkMade = true
                }
                nodes[n].link = link
                nodes[n].linkTarget = st.linkTarget
            }
        }
        setClass(ids, "clickable", false)
        if let tooltip = st.tooltip {
            for id in ids { tooltips[id] = tooltip }
        }
        return true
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

    /// The frontmatter and directives: their problems first (in strict mode an `MF1008` or `MF2004` stops
    /// the parse), then the source theme colours checked as the views will resolve them (`MF4001`).
    private func readConfig(_ s: MermaidSource) {
        let section = FlowchartConfigSection()
        guard let reader = SourceConfig.read(source, s, section, self) else { return }
        if stopped { return }
        config = section.config(reader)
        title = reader.title
    }

    // ---- Subgraphs ----

    /// Shape data on a node, in FlowDB.addVertex's order: shape, label, icon, form, pos, image, constraint, size.
    private func applyShapeData(_ entry: inout NodeEntry, _ data: ShapeFields) {
        if let shape = data.shape { entry.shape = shape }
        if let label = data.label {
            if data.markdown {
                // Kept as written, as Mermaid holds it; drawn as its Markdown says.
                let drawn = MarkdownLabel.parse(FlowParser.cleanLabel(label), control)
                entry.label = drawn.text
                entry.markdown = utf16String(label)
                entry.spans = drawn.spans
            } else {
                entry.label = MermaidLexing.breakLines(label)
                entry.markdown = nil
                entry.spans = []
            }
        }
        if let icon = data.icon {
            entry.icon = icon
            if data.labelBlank && Array((entry.markdown ?? entry.label).utf16) == entry.key { clearLabel(&entry) }
        }
        if let form = data.form { entry.form = form }
        if let pos = data.pos { entry.pos = pos }
        if let image = data.image {
            entry.image = image
            if data.labelBlank && Array((entry.markdown ?? entry.label).utf16) == entry.key { clearLabel(&entry) }
        }
        if let constraint = data.constraint { entry.constraint = constraint }
        if let width = data.width { entry.assetWidth = width }
        if let height = data.height { entry.assetHeight = height }
    }

    /// Mermaid's `vertex.text = ''`: the label is empty, and a Markdown one stays Markdown.
    private func clearLabel(_ entry: inout NodeEntry) {
        entry.label = ""
        if entry.markdown != nil { entry.markdown = "" }
        entry.spans = []
    }

    /// A `subgraph` line: opens a block, unless that would nest one deeper than the limit.
    private func commitSubgraph(_ sep: Token) {
        let name = pendingId ?? Array(pendingTitle.utf16)
        if openDepth + 1 > limits.maxSubgraphDepth {
            let message = "Subgraph '\(quote(name))' would be nested more than \(limits.maxSubgraphDepth) deep"
            fatal(.subgraphsTooDeep, message, statementStart, pendingHeaderEnd, mode == .strict)
            return
        }
        if let markdown = pendingTitleMarkdown {
            let drawn = MarkdownLabel.parse(FlowParser.cleanLabel(Array(markdown.utf16)), control)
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
        case .solid, .invisible: return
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
        let newline = MermaidSource.indexOf(text, ch("\n"), statementStart)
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

    /// Trims as Mermaid does, then turns `<br>`, `<br/>` and `<br />` (any case) into `\n`.
    /// Tokens lexed inside one node list between two checks (`checkLong`).
    static let checkTokens = 64

    /// Declarations a `classDef` stores between two checks.
    static let checkStored = 4096

    static func cleanLabel(_ raw: [UInt16]) -> String { MermaidLexing.breakLines(MermaidLexing.jsTrim(raw)) }
}
