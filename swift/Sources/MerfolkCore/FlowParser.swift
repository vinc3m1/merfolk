/// The flowchart parser: Mermaid 12.2.0's flow.jison grammar for the milestone 1 subset, written as
/// plain loops over `FlowLexer`'s tokens. No recursion; each statement is parsed into a pending list
/// and applied only when the whole statement is good, so lenient mode can skip it cleanly.
///
/// Supported: the `flowchart` / `graph` header with a direction; node ids; rectangle `[ ]`, round
/// `( )`, stadium `([ ])`, diamond `{ }` and circle `(( ))` nodes with plain or quoted labels; solid,
/// dotted and thick links with or without an arrow head, any length, with `|label|` or `-- label -->`
/// labels; chains; `;` and newlines; `%%` comments. Anything else is reported with an `MF2xxx` code.
///
/// Node ids are compared by UTF-16 code units (`[UInt16]` keys), as Kotlin and JavaScript compare
/// strings, never by Swift's `String ==`, which treats canonically equivalent ids as equal.
///
/// Port changes line by line to `FlowParser.kt`.
final class FlowParser {
    /// A node as one statement mentions it. Offsets are in the cleaned text.
    private struct VertexRef {
        let id: String
        /// `id` as UTF-16 code units, the key for node and edge lookups.
        let key: [UInt16]
        let label: String?
        let shape: NodeShape?
        let start: Int
        let end: Int
    }

    /// A link. An inline label (`-- text -->`) is kept as its range, `labelStart` to `labelEnd`, and cleaned
    /// only when the statement is applied: it can run over many lines to a link far ahead, and lenient
    /// recovery meets it again on every one of them. `label` is the pipe label; `labelStart` is -1 without
    /// an inline label. `labelQuoted` is true for an inline label in quotes.
    private struct LinkInfo {
        let stroke: EdgeStroke
        let head: EdgeHead
        let length: Int
        let label: String?
        let labelStart: Int
        let labelEnd: Int
        let labelQuoted: Bool
    }

    private struct EdgeRef {
        let from: VertexRef
        let to: VertexRef
        let link: LinkInfo
    }

    private struct NodeEntry {
        let id: String
        var label: String
        var shape: NodeShape
        var start: Int
        var end: Int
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

    /// Parsing has ended: a strict-mode error, a limit, or a fatal error.
    private var stopped = false

    /// The model is nil: a strict-mode error or a fatal error.
    private var rejected = false

    // The statement being parsed.
    private var statementStart = 0
    private var refs: [VertexRef] = []
    private var pendingEdges: [EdgeRef] = []
    private var failure: Failure?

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

        if let fm = s.frontmatter {
            problemAt(.unsupportedSyntax, "Frontmatter is not supported yet", s.originalRange(pair(fm, 0), pair(fm, 1)))
        }
        for d in s.directives {
            if stopped { break }
            problemAt(.unsupportedSyntax, "Directives (%%{ }%%) are not supported yet", s.originalRange(pair(d, 0), pair(d, 1)))
        }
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

        var model: DiagramModel?
        if !rejected {
            var list: [FlowNode] = []
            list.reserveCapacity(nodes.count)
            for e in nodes {
                list.append(FlowNode(id: e.id, elementId: "node:" + e.id, label: e.label, shape: e.shape, range: range(e.start, e.end)))
            }
            model = .flowchart(FlowchartModel(direction: direction, nodes: list, edges: edges))
        }
        return ParseResult(model: model, diagnostics: diagnostics, statements: statements)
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
        case .MD_START: return failToken(.unsupportedSyntax, "Markdown strings are not supported yet", t)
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
            if let f = failure {
                let failed = FailedStatement(f, lexer.snapshot(), peeked)
                for t in nodeStarts { failedNodes[t.start] = FailedNode(statement: failed, type: t.type, end: t.end) }
            }
            recover()
            return
        }
        commit(sep)
    }

    /// Parses one statement and returns its separator, or nil with `failure` set.
    private func parseStatementBody() -> Token? {
        let t = peek()
        if let unsupported = unsupportedStatement(t.type) {
            failToken(.unsupportedStatement, "\(unsupported) not supported yet", t)
            return nil
        }
        if !parseVertexStatement() { return nil }
        return consume()
    }

    private func unsupportedStatement(_ type: Tok) -> String? {
        switch type {
        case .SUBGRAPH, .END: return "Subgraphs are"
        case .STYLE: return "'style' statements are"
        case .LINKSTYLE: return "'linkStyle' statements are"
        case .CLASSDEF: return "'classDef' statements are"
        case .CLASS: return "'class' statements are"
        case .CLICK, .CALLBACK: return "'click' statements are"
        case .ACC_TITLE, .ACC_DESCR, .ACC_DESCR_MULTILINE: return "Accessibility titles and descriptions are"
        case .DIRECTION: return "'direction' statements are"
        default: return nil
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
        case .STYLE_SEPARATOR: return failToken(.unsupportedSyntax, "Classes with ':::' are not supported yet", t)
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
            } else if unsupportedStatement(t.type) != nil || t.type == .GRAPH || t.type == .LINK_TARGET ||
                t.type == .HREF || t.type == .INTERPOLATE {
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
            return VertexRef(id: id, key: key, label: nil, shape: nil, start: start, end: end)
        }
        return VertexRef(id: id, key: key, label: label, shape: shape, start: start, end: end)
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

    /// Label text: one TEXT or one STR token.
    private func parseLabel() -> String? {
        let t = peek()
        if t.type == .TEXT || t.type == .STR {
            consume()
            return FlowParser.cleanLabel(units(t.start, t.end))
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
        if t.type == .LINK {
            linkEnd = t.end
            if peek().type == .PIPE {
                let open = consume()
                guard let l = parseLabel() else { return nil }
                label = l
                guard expect(.PIPE, open, "'|'") != nil else { return nil }
                if peek().type == .SPACE { consume() }
            }
            info = destructLink(units(t.start, t.end), nil)
        } else {
            labelQuoted = peek().type == .STR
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
            labelStart: labelStart, labelEnd: labelEnd, labelQuoted: labelQuoted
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
                }
            } else {
                nodeIndex[r.key] = nodes.count
                nodes.append(NodeEntry(id: r.id, label: label ?? r.id, shape: shape ?? .rectangle, start: r.start, end: r.end))
            }
        }
        for e in pendingEdges {
            let key = e.from.key + [0] + e.to.key
            let n = edgeCounts[key] ?? 0
            edgeCounts[key] = n + 1
            let id = "edge:" + e.from.id + "->" + e.to.id + "#" + String(n)
            if e.link.labelStart >= 0 && !e.link.labelQuoted { warnIfMermaidRejects(e.link) }
            var label = e.link.label
            if e.link.labelStart >= 0 {
                let cleaned = FlowParser.cleanLabel(units(e.link.labelStart, e.link.labelEnd))
                label = cleaned.isEmpty ? nil : cleaned
            }
            edges.append(FlowEdge(
                elementId: id, from: e.from.id, to: e.to.id, stroke: e.link.stroke, head: e.link.head,
                length: e.link.length, label: label, range: range(e.from.start, e.to.end)
            ))
        }
        let end = sep.type == .EOF ? sep.start : sep.start + 1
        let complete = sep.type != .EOF && sep.start < virtualNewline
        addStatement(statementStart, end, .graph, complete)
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
