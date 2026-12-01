// The architecture diagram lexer and parser: internal. Port changes line by line to
// ArchitectureParser.kt.
//
// Mermaid 12.2.0 parses architecture diagrams with a Langium grammar (packages/parser/src/language/
// architecture/architecture.langium, arch.langium and common/common.langium, with the value
// converter's ARCH_ICON and ARCH_TITLE rules) and fills ArchitectureDB from the tree
// (diagrams/architecture/architectureParser.ts and architectureDb.ts, MIT, Copyright (c) 2014 - 2022
// Knut Sveidqvist; see THIRD_PARTY_NOTICES.md). Mermaid rejects the source on any lexer or parser
// error, and the database then throws on an id used twice, a parent that is not a group defined
// before, an edge to an id it does not have or to a group, a `{group}` that crosses no group's border,
// and an `align` hint with a member that is not a service or junction or that is named twice; so strict
// mode stops at the first problem.
//
// The lexer is Chevrotain's as Langium builds it, its token types in the order of Mermaid's generated
// lexer (as Pele's obsidianmd/pele@3a2f075 src/diagrams/architecture/parser.ts lists them, MIT): white
// space, the keywords `architecture-beta`, `junction`, `service`, `column`, `group`, `align`, `row`,
// `in` (each unless an ID that starts there is longer), `--` and `-` (unless a hidden YAML block
// starts there), `:`, ARROW_DIRECTION (`L`, `R`, `T` or `B`, with no longer alternative: an id that
// starts with one of those letters reads as a side and the rest), ARROW_GROUP (`{group}`), ARROW_INTO
// (`<`, `>`), ACC_DESCR, ACC_TITLE, TITLE (before ID, so `titles` reads `title` and `s`), STRING, ID,
// NEWLINE, the hidden YAML, DIRECTIVE and comment rules, ARCH_ICON (`(name)`) and ARCH_TITLE
// (`[text]`). Where none matches, characters are skipped until one does, and that run is a lexer error.
//
// The grammar: line breaks, `architecture-beta`, then any number of line breaks, `title`, `accTitle`
// and `accDescr` statements, and statements (`group`, `service`, `junction`, edges `a:R -- L:b`,
// `align`), each followed by a line break or the end.

final class ArchitectureParser {
    private let ctx: ParseContext
    private let text: [UInt16]
    private let n: Int
    private let t: LangiumTerminals

    private var kind = ArchitectureParser.eof
    private var tokStart = 0
    private var tokEnd = 0
    private var pos = 0
    private var prevEnd = 0
    private var errorWhy = LangiumTerminals.plain

    // The tree, as Langium builds it: each kind of statement in order, with its range.
    private struct GroupAst {
        let id: String
        let icon: String?
        let title: String?
        let parent: String?
        let s: Int
        let e: Int
    }

    private struct NodeAst {
        let id: String
        let icon: String?
        let iconText: String?
        let title: String?
        let parent: String?
        let s: Int
        let e: Int
    }

    private struct EdgeAst {
        let lhsId: String
        let lhsGroup: Bool
        let lhsSide: ArchitectureSide
        let lhsInto: Bool
        let title: String?
        let rhsInto: Bool
        let rhsSide: ArchitectureSide
        let rhsId: String
        let rhsGroup: Bool
        let s: Int
        let e: Int
    }

    private struct AlignAst {
        let row: Bool
        let members: [String]
        let s: Int
        let e: Int
    }

    private var groupAsts: [GroupAst] = []
    private var serviceAsts: [NodeAst] = []
    private var junctionAsts: [NodeAst] = []
    private var edgeAsts: [EdgeAst] = []
    private var alignAsts: [AlignAst] = []
    private var title: String?
    private var accTitle: String?
    private var accDescr: String?

    init(_ ctx: ParseContext) {
        self.ctx = ctx
        text = MermaidLexing.attributeQuotes(ctx.text)
        n = text.count
        t = LangiumTerminals(text, ctx.virtualNewline)
    }

    private var faulted: Bool { ctx.faulted || t.fault }

    private func at(_ i: Int) -> UInt16 { text.checked(i, or: 0, fault: &ctx.fault) }

    private func slice(_ s: Int, _ e: Int) -> String { utf16String(text.checkedSlice(s, e, fault: &ctx.fault)) }

    func parse() -> ParseResult {
        let section = ArchitectureConfigSection()
        let reader = ctx.readConfig(section)
        if ctx.stopped { return ctx.result(nil) }
        advance()
        while kind == ArchitectureParser.newline { advance() }
        header()
        while !ctx.stopped && !faulted {
            if !ctx.step(tokStart) { break }
            switch kind {
            case ArchitectureParser.newline: advance()
            case ArchitectureParser.eof: return finish(reader, section)
            case ArchitectureParser.titleKind, ArchitectureParser.accTitleKind, ArchitectureParser.accDescrKind: textStatement()
            case ArchitectureParser.group: group()
            case ArchitectureParser.service: service()
            case ArchitectureParser.junction: junction()
            case ArchitectureParser.id: edge()
            case ArchitectureParser.align: align()
            default:
                let s = tokStart
                problem(statementMessage())
                skip(s)
            }
        }
        return finish(reader, section)
    }

    private func finish(_ reader: ConfigReader?, _ section: ArchitectureConfigSection) -> ParseResult {
        if t.fault { ctx.fault = true }
        ctx.holdFrom(t.heldFrom)
        if ctx.rejected || ctx.faulted { return ctx.result(nil) }
        guard let model = populate(reader, section) else { return ctx.result(nil) }
        return ctx.result(.architecture(model))
    }

    // ---- Statements ----

    private func header() {
        let s = tokStart
        if kind != ArchitectureParser.headerKind {
            problem("Expected 'architecture-beta', found \(describe())")
            if ctx.stopped { return }
            skip(s)
            return
        }
        advance()
        if kind == ArchitectureParser.newline {
            let real = tokStart < ctx.virtualNewline
            let e = tokEnd
            advance()
            addStatement(s, e, .header, real)
        } else {
            // A statement on the header's line, or the end.
            addStatement(s, prevEnd, .header, kind != ArchitectureParser.eof)
        }
    }

    /// `title`, `accTitle` or `accDescr`, then a line break or the end.
    private func textStatement() {
        let s = tokStart
        let k = kind
        let value: String
        switch k {
        case ArchitectureParser.titleKind: value = t.titleValue(tokStart, tokEnd)
        case ArchitectureParser.accTitleKind: value = t.accTitleValue(tokStart, tokEnd)
        default: value = t.accDescrValue(tokStart, tokEnd)
        }
        advance()
        let what: String
        switch k {
        case ArchitectureParser.titleKind: what = "the title"
        case ArchitectureParser.accTitleKind: what = "the accessibility title"
        default: what = "the accessibility description"
        }
        if !lineEnd(s, k == ArchitectureParser.titleKind ? .title : .accessibility, what) { return }
        // Langium keeps the last value; populateCommonDb sets only a non-empty one.
        let v: String? = value.isEmpty ? nil : value
        switch k {
        case ArchitectureParser.titleKind: title = v
        case ArchitectureParser.accTitleKind: accTitle = v
        default: accDescr = v
        }
    }

    /// `group id(icon)[title] in parent`.
    private func group() {
        let s = tokStart
        advance()
        guard let id = expectId("after 'group'", s) else { return }
        var icon: String?
        if kind == ArchitectureParser.icon {
            icon = iconValue()
            advance()
        }
        var title: String?
        if kind == ArchitectureParser.label {
            title = labelValue()
            advance()
        }
        guard let parent = parentOf(s) else { return }
        let e = prevEnd
        if !lineEnd(s, .declaration, "the group") { return }
        groupAsts.append(GroupAst(id: id, icon: icon, title: title, parent: parent.value, s: s, e: e))
    }

    /// `service id(icon)[title] in parent` or `service id "text"[title] in parent`.
    private func service() {
        let s = tokStart
        advance()
        guard let id = expectId("after 'service'", s) else { return }
        var icon: String?
        var iconText: String?
        if kind == ArchitectureParser.string {
            iconText = t.stringValue(tokStart, tokEnd)
            advance()
        } else if kind == ArchitectureParser.icon {
            icon = iconValue()
            advance()
        }
        var title: String?
        if kind == ArchitectureParser.label {
            title = labelValue()
            advance()
        }
        guard let parent = parentOf(s) else { return }
        let e = prevEnd
        if !lineEnd(s, .declaration, "the service") { return }
        serviceAsts.append(NodeAst(id: id, icon: icon, iconText: iconText, title: title, parent: parent.value, s: s, e: e))
    }

    /// `junction id in parent`.
    private func junction() {
        let s = tokStart
        advance()
        guard let id = expectId("after 'junction'", s) else { return }
        guard let parent = parentOf(s) else { return }
        let e = prevEnd
        if !lineEnd(s, .declaration, "the junction") { return }
        junctionAsts.append(NodeAst(id: id, icon: nil, iconText: nil, title: nil, parent: parent.value, s: s, e: e))
    }

    private struct Holder {
        let value: String?
    }

    /// An optional `in parent`: its id (a nil value for none), or nil when the statement failed.
    private func parentOf(_ s: Int) -> Holder? {
        if kind != ArchitectureParser.inKind { return Holder(value: nil) }
        advance()
        guard let id = expectId("after 'in'", s) else { return nil }
        return Holder(value: id)
    }

    /// An edge: `lhs{group}:R <-[title]-> L:rhs{group}`.
    private func edge() {
        let s = tokStart
        let lhsId = slice(tokStart, tokEnd)
        advance()
        var lhsGroup = false
        if kind == ArchitectureParser.arrowGroup {
            lhsGroup = true
            advance()
        }
        if !expect(ArchitectureParser.colon, "':' and a side after '\(lhsId)'", s) { return }
        guard let lhsSide = side() else { return fail("a side (L, R, T or B) after ':'", s) }
        advance()
        var lhsInto = false
        if kind == ArchitectureParser.arrowInto {
            lhsInto = true
            advance()
        }
        var title: String?
        if kind == ArchitectureParser.dashes {
            advance()
        } else if kind == ArchitectureParser.dash {
            advance()
            if kind != ArchitectureParser.label { return fail("a label in brackets after '-'", s) }
            title = labelValue()
            advance()
            if !expect(ArchitectureParser.dash, "'-' after the edge's label", s) { return }
        } else {
            return fail("'--' or '-[label]-'", s)
        }
        var rhsInto = false
        if kind == ArchitectureParser.arrowInto {
            rhsInto = true
            advance()
        }
        guard let rhsSide = side() else { return fail("a side (L, R, T or B)", s) }
        advance()
        if !expect(ArchitectureParser.colon, "':' after the side", s) { return }
        guard let rhsId = expectId("after ':'", s) else { return }
        var rhsGroup = false
        if kind == ArchitectureParser.arrowGroup {
            rhsGroup = true
            advance()
        }
        let e = prevEnd
        if !lineEnd(s, .graph, "the edge") { return }
        edgeAsts.append(
            EdgeAst(
                lhsId: lhsId, lhsGroup: lhsGroup, lhsSide: lhsSide, lhsInto: lhsInto, title: title, rhsInto: rhsInto, rhsSide: rhsSide,
                rhsId: rhsId, rhsGroup: rhsGroup, s: s, e: e
            )
        )
    }

    /// `align row a b c` or `align column a b`.
    private func align() {
        let s = tokStart
        advance()
        let row: Bool
        switch kind {
        case ArchitectureParser.rowKind: row = true
        case ArchitectureParser.column: row = false
        default: return fail("'row' or 'column' after 'align'", s)
        }
        advance()
        var members: [String] = []
        while kind == ArchitectureParser.id && !faulted {
            members.append(slice(tokStart, tokEnd))
            advance()
        }
        if members.count < 2 { return fail("an id", s) }
        let e = prevEnd
        if !lineEnd(s, .setting, "the alignment") { return }
        alignAsts.append(AlignAst(row: row, members: members, s: s, e: e))
    }

    private func side() -> ArchitectureSide? {
        if kind != ArchitectureParser.direction { return nil }
        switch at(tokStart) {
        case ch("L"): return .left
        case ch("R"): return .right
        case ch("T"): return .top
        default: return .bottom
        }
    }

    private func expectId(_ what: String, _ s: Int) -> String? {
        if kind != ArchitectureParser.id {
            fail("an id \(what)", s)
            return nil
        }
        let id = slice(tokStart, tokEnd)
        advance()
        return id
    }

    private func expect(_ k: Int, _ what: String, _ s: Int) -> Bool {
        if kind != k {
            fail(what, s)
            return false
        }
        advance()
        return true
    }

    private func fail(_ what: String, _ s: Int) {
        problem("Expected \(what), found \(describe())")
        skip(s)
    }

    /// ARCH_ICON's value: the parentheses off, trimmed.
    private func iconValue() -> String { MermaidLexing.jsTrim(slice(tokStart + 1, tokEnd - 1)) }

    /// ARCH_TITLE's value: the brackets off, trimmed; a text in matching quotes loses them and its `\"` and `\'` escapes.
    private func labelValue() -> String {
        var r = Array(MermaidLexing.jsTrim(slice(tokStart + 1, tokEnd - 1)).utf16)
        if let first = r.first, let last = r.last, first == ch("\"") || first == ch("'"), last == first {
            r = r.count > 1 ? Array(r[1..<(r.count - 1)]) : []
            r = ArchitectureParser.unescape(r, ch("\""))
            r = ArchitectureParser.unescape(r, ch("'"))
        }
        return MermaidLexing.jsTrim(utf16String(r))
    }

    /// `replace(/\\q/g, q)` for the quote `q`: each backslash before it goes.
    private static func unescape(_ s: [UInt16], _ q: UInt16) -> [UInt16] {
        var out: [UInt16] = []
        out.reserveCapacity(s.count)
        var i = 0
        while i < s.count {
            if s[i] == ch("\\") && i + 1 < s.count && s[i + 1] == q {
                out.append(q)
                i += 2
                continue
            }
            out.append(s[i])
            i += 1
        }
        return out
    }

    /// The line break (or the end) after a statement that began at `s`: its span, as `statementKind`.
    /// False, with the problem reported and the statement skipped, when something else follows.
    private func lineEnd(_ s: Int, _ statementKind: StatementKind, _ what: String) -> Bool {
        if kind == ArchitectureParser.newline {
            let real = tokStart < ctx.virtualNewline
            let e = tokEnd
            advance()
            addStatement(s, e, statementKind, real)
            return true
        }
        if kind == ArchitectureParser.eof {
            addStatement(s, prevEnd, statementKind, false)
            return true
        }
        problem("Expected a line break after \(what), found \(describe())")
        skip(s)
        return false
    }

    private func statementMessage() -> String {
        switch kind {
        case ArchitectureParser.headerKind: return "'architecture-beta' only belongs at the start"
        case ArchitectureParser.direction:
            return "Expected a statement, found \(describe()) (an id may not start with L, R, T or B, which Mermaid reads as a side)"
        default: return "Expected a group, service, junction, edge, alignment, title or accessibility statement, found \(describe())"
        }
    }

    /// A statement span, held incomplete after a `%%{` or `---` that may still hide what follows.
    private func addStatement(_ s: Int, _ e: Int, _ statementKind: StatementKind, _ complete: Bool) {
        ctx.addStatement(s, e, statementKind, complete && (t.heldFrom < 0 || e <= t.heldFrom))
    }

    // ---- ArchitectureDB ----

    /// Mermaid's populateDb: every group, then every service, every junction, every edge and every
    /// `align` hint, each checked as ArchitectureDB checks it. Nil when strict mode rejects one.
    private func populate(_ reader: ConfigReader?, _ section: ArchitectureConfigSection) -> ArchitectureModel? {
        // What each id is: true for a group, false for a node (Mermaid's registeredIds); lookup only, never iterated.
        // parity: ids the ID terminal reads, ASCII word characters and hyphens, which have no canonical twins.
        var registered: [String: Bool] = [:]
        var groups: [ArchitectureGroup] = []
        var nodes: [ArchitectureNode] = []
        // parity: ids the ID terminal reads, ASCII word characters and hyphens, which have no canonical twins.
        var nodeIndex: [String: Int] = [:] // lookup only, never iterated
        // parity: ids the ID terminal reads, ASCII word characters and hyphens, which have no canonical twins.
        var groupIds = Set<String>() // lookup only, never iterated
        // parity: ids the ID terminal reads, ASCII word characters and hyphens, which have no canonical twins.
        var depth: [String: Int] = [:] // lookup only, never iterated
        for g in groupAsts {
            if !ctx.charge(1) { return nil }
            if ctx.overLimit(groups.count, ctx.limits.maxSubgraphs, .tooManySubgraphs, "groups", g.s, g.e) { return nil }
            guard let parent = checkParent("group", g.id, g.parent, registered, g.s, g.e) else { return nil }
            if parent.value == ArchitectureParser.duplicate { continue }
            // Nested groups no deeper than maxSubgraphDepth (Mermaid has no limit).
            let d = (parent.value.flatMap { depth[$0] } ?? 0) + 1
            if d > ctx.limits.maxSubgraphDepth {
                ctx.fatal(.subgraphsTooDeep, "Groups nested more than \(ctx.limits.maxSubgraphDepth) deep", g.s, g.e, ctx.mode == .strict)
                return nil
            }
            depth[g.id] = d
            registered[g.id] = true
            groupIds.insert(g.id)
            groups.append(ArchitectureGroup(g.id, g.icon, g.title, parent.value, "cluster:" + g.id, ctx.range(g.s, g.e)))
        }
        for k in 0..<2 {
            let asts = k == 0 ? serviceAsts : junctionAsts
            let what = k == 0 ? "service" : "junction"
            for a in asts {
                if !ctx.charge(1) { return nil }
                if ctx.overLimit(nodes.count, ctx.limits.maxNodes, .tooManyNodes, "services and junctions", a.s, a.e) { return nil }
                guard let parent = checkParent(what, a.id, a.parent, registered, a.s, a.e) else { return nil }
                if parent.value == ArchitectureParser.duplicate { continue }
                registered[a.id] = false
                nodeIndex[a.id] = nodes.count
                let nodeKind: ArchitectureNodeKind = k == 0 ? .service : .junction
                nodes.append(ArchitectureNode(a.id, nodeKind, a.icon, a.iconText, a.title, parent.value, "node:" + a.id, ctx.range(a.s, a.e)))
            }
        }
        var edges: [ArchitectureEdge] = []
        // parity: ids the ID terminal reads, ASCII word characters and hyphens, which have no canonical twins.
        var edgeIdCounts: [String: Int] = [:] // lookup only, never iterated
        for a in edgeAsts {
            if !ctx.charge(1) { return nil }
            if ctx.overLimit(edges.count, ctx.limits.maxEdges, .tooManyEdges, "edges", a.s, a.e) { return nil }
            if !edgeOk(a, nodeIndex, groupIds, nodes) {
                if ctx.stopped { return nil }
                continue
            }
            let base = "edge:" + a.lhsId + "-" + a.rhsId
            let count = edgeIdCounts[base] ?? 0
            edgeIdCounts[base] = count + 1
            let id = count == 0 ? base : base + "#" + String(count)
            edges.append(
                ArchitectureEdge(
                    a.lhsId, a.lhsSide, a.lhsInto, a.lhsGroup, a.rhsId, a.rhsSide, a.rhsInto, a.rhsGroup, a.title, id, ctx.range(a.s, a.e)
                )
            )
        }
        var alignments: [ArchitectureAlignment] = []
        for a in alignAsts {
            if !ctx.charge(a.members.count) { return nil }
            let word = a.row ? "row" : "column"
            // parity: ids the ID terminal reads, ASCII word characters and hyphens, which have no canonical twins.
            var seen = Set<String>() // lookup only, never iterated
            var ok = true
            for m in a.members {
                if registered[m] != false {
                    ctx.problem(ArchitectureParser.invalidAlignment, "align \(word) references [\(m)], which is not a service or junction", a.s, a.e)
                    ok = false
                    break
                }
                if !seen.insert(m).inserted {
                    ctx.problem(ArchitectureParser.invalidAlignment, "align \(word) lists [\(m)] more than once", a.s, a.e)
                    ok = false
                    break
                }
            }
            if !ok {
                if ctx.stopped { return nil }
                continue
            }
            alignments.append(ArchitectureAlignment(a.row, a.members, ctx.range(a.s, a.e)))
        }
        let fmTitle = reader?.title
        return ArchitectureModel(
            groups, nodes, edges, alignments: alignments, title: title, accTitle: accTitle, accDescr: accDescr,
            frontmatterTitle: (fmTitle?.isEmpty ?? true) ? nil : fmTitle, iconSize: section.iconSize ?? ArchitectureModel.defaultIconSize,
            padding: section.padding ?? ArchitectureModel.defaultPadding, fontSize: section.fontSize ?? ArchitectureModel.defaultFontSize,
            themeVariables: reader?.themeVariables() ?? []
        )
    }

    /// ArchitectureDB's checks of an id and its parent, for `what` (`group`, `service`, `junction`): the
    /// parent to keep (lenient mode drops a bad one), `duplicate` for an id already used (lenient mode
    /// leaves the statement out), or nil when strict mode rejects.
    // parity: ids the ID terminal reads, ASCII word characters and hyphens, which have no canonical twins.
    private func checkParent(_ what: String, _ id: String, _ parent: String?, _ registered: [String: Bool], _ s: Int, _ e: Int) -> Holder? {
        if let used = registered[id] {
            ctx.problem(ArchitectureParser.invalidId, "The \(what) id [\(id)] is already in use by another " + (used ? "group" : "node"), s, e)
            return ctx.stopped ? nil : Holder(value: ArchitectureParser.duplicate)
        }
        guard let parent else { return Holder(value: nil) }
        let message: String
        if id == parent {
            message = "The \(what) [\(id)] cannot be placed within itself"
        } else if registered[parent] == nil {
            message = "The \(what) [\(id)]'s parent does not exist. Please make sure the parent is created before this \(what)"
        } else if registered[parent] == false {
            message = "The \(what) [\(id)]'s parent is not a group"
        } else {
            return Holder(value: parent)
        }
        ctx.problem(ArchitectureParser.invalidId, message, s, e)
        return ctx.stopped ? nil : Holder(value: nil)
    }

    /// ArchitectureDB's addEdge checks: both ends exist and are not groups, and `{group}` crosses a group's border.
    // parity: ids the ID terminal reads, ASCII word characters and hyphens, which have no canonical twins.
    private func edgeOk(_ a: EdgeAst, _ nodeIndex: [String: Int], _ groupIds: Set<String>, _ nodes: [ArchitectureNode]) -> Bool {
        for k in 0..<2 {
            let id = k == 0 ? a.lhsId : a.rhsId
            if nodeIndex[id] == nil && !groupIds.contains(id) {
                let hand = k == 0 ? "left" : "right"
                ctx.problem(
                    ArchitectureParser.invalidEdge,
                    "The \(hand)-hand id [\(id)] does not yet exist. Please create the service/group before declaring an edge to it.", a.s, a.e
                )
                return false
            }
        }
        for k in 0..<2 {
            let id = k == 0 ? a.lhsId : a.rhsId
            if nodeIndex[id] == nil {
                // Mermaid reads the end's `in` from its node map, where a group is not: a TypeError.
                ctx.problem(
                    ArchitectureParser.invalidEdge,
                    "The \(k == 0 ? "left" : "right")-hand id [\(id)] is a group; Mermaid's database fails reading its parent "
                        + "(Cannot read properties of undefined (reading 'in'))",
                    a.s, a.e
                )
                return false
            }
        }
        guard let li = nodeIndex[a.lhsId], let ri = nodeIndex[a.rhsId], li < nodes.count, ri < nodes.count else { return false }
        let lhsParent = nodes[li].parent
        let rhsParent = nodes[ri].parent
        let same = lhsParent != nil && rhsParent != nil && lhsParent == rhsParent
        if same && (a.lhsGroup || a.rhsGroup) {
            let hand = a.lhsGroup ? "left" : "right"
            let id = a.lhsGroup ? a.lhsId : a.rhsId
            ctx.problem(
                ArchitectureParser.invalidEdge,
                "The \(hand)-hand id [\(id)] is modified to traverse the group boundary, but the edge does not pass through two groups.", a.s, a.e
            )
            return false
        }
        return true
    }

    // ---- Problems ----

    /// The problem at the current token: a lexer error as such, otherwise `message`.
    private func problem(_ message: String) {
        if kind == ArchitectureParser.error {
            switch errorWhy {
            case LangiumTerminals.unclosedDouble:
                ctx.problem(.unterminated, "A quoted text is not closed with '\"'", tokStart, tokStart + 1)
            case LangiumTerminals.unclosedSingle:
                ctx.problem(.unterminated, "A quoted text is not closed with \"'\"", tokStart, tokStart + 1)
            case LangiumTerminals.unclosedDescription:
                ctx.problem(.unterminated, "An accessibility description is not closed with '}'", tokStart, tokEnd)
            default:
                ctx.problem(.unrecognizedText, "Unrecognized text \(describe())", tokStart, tokEnd)
            }
            return
        }
        ctx.problem(.unexpectedToken, message, tokStart, tokEnd)
    }

    /// Lenient mode's skip over a statement that began at `s` and failed at the current token: through
    /// the next line break, recorded as skipped. It is incomplete when the input ended first, an
    /// unterminated quote or block made it fail, or it is an `accDescr` with only white space after it
    /// (which a `{` written later turns into a block): more text may mend it.
    private func skip(_ s: Int) {
        if ctx.stopped { return }
        var cutShort = false
        if MermaidSource.startsWith(text, LangiumTerminals.accDescrWord, s)
            && MermaidLexing.skipSpaces(text, s + LangiumTerminals.accDescrWord.utf16.count) >= ctx.virtualNewline
        {
            cutShort = true
        }
        while kind != ArchitectureParser.newline && kind != ArchitectureParser.eof && !faulted {
            if kind == ArchitectureParser.error && errorWhy != LangiumTerminals.plain { cutShort = true }
            advance()
        }
        if kind == ArchitectureParser.newline {
            let e = tokEnd
            let real = tokStart < ctx.virtualNewline
            advance()
            addStatement(s, e, .skipped, real && !cutShort)
        } else {
            addStatement(s, prevEnd, .skipped, false)
        }
    }

    private func describe() -> String {
        switch kind {
        case ArchitectureParser.newline: return "a line break"
        case ArchitectureParser.eof: return "the end of the input"
        default: return "'" + ctx.quote(text.checkedSlice(tokStart, tokEnd, fault: &ctx.fault)) + "'"
        }
    }

    // ---- Lexer ----

    /// Reads the next visible token into `kind`, `tokStart` and `tokEnd`, skipping hidden ones.
    private func advance() {
        prevEnd = tokEnd
        while true {
            if pos >= n || faulted {
                kind = ArchitectureParser.eof
                tokStart = n
                tokEnd = n
                return
            }
            let m = match(pos)
            if m.matched {
                if matched == ArchitectureParser.hidden {
                    pos = m.end
                    continue
                }
                kind = matched
                tokStart = pos
                tokEnd = m.end
                pos = m.end
                return
            }
            // A lexer error: skip characters until some rule matches again.
            let s = pos
            errorWhy = m.failure
            var p = pos + 1
            while p < n && !match(p).matched { p += 1 }
            kind = ArchitectureParser.error
            tokStart = s
            tokEnd = p
            pos = p
            return
        }
    }

    /// What `match` matched: a token kind or `hidden`.
    private var matched = ArchitectureParser.eof

    /// A keyword at `p` unless an ID that starts there is longer (Chevrotain's LONGER_ALT): its end, or -1.
    private func keyword(_ word: String, _ k: Int, _ p: Int) -> Int {
        if !MermaidSource.startsWith(text, word, p) { return -1 }
        let e = p + word.utf16.count
        let id = t.idEnd(p)
        if id > e {
            matched = ArchitectureParser.id
            return id
        }
        matched = k
        return e
    }

    /// The end of the first rule that matches at `p` (its kind in `matched`), or why none does: the
    /// reason of the last matcher tried that gave one (LangiumTerminals' rule).
    private func match(_ p: Int) -> TerminalMatch {
        var failed = TerminalMatch.noMatch
        let c = at(p)
        if c == ch(" ") || c == ch("\t") {
            matched = ArchitectureParser.hidden
            return TerminalMatch(t.whitespaceEnd(p))
        }
        if c == ch("\n") || c == ch("\r") {
            let e = t.newlineEnd(p)
            if e >= 0 {
                matched = ArchitectureParser.newline
                return TerminalMatch(e)
            }
        }
        let kw: Int
        switch c {
        case ch("a"):
            let e = keyword(ArchitectureParser.headerWord, ArchitectureParser.headerKind, p)
            kw = e >= 0 ? e : keyword("align", ArchitectureParser.align, p)
        case ch("j"): kw = keyword("junction", ArchitectureParser.junction, p)
        case ch("s"): kw = keyword("service", ArchitectureParser.service, p)
        case ch("c"): kw = keyword("column", ArchitectureParser.column, p)
        case ch("g"): kw = keyword("group", ArchitectureParser.group, p)
        case ch("r"): kw = keyword("row", ArchitectureParser.rowKind, p)
        case ch("i"): kw = keyword("in", ArchitectureParser.inKind, p)
        default: kw = -1
        }
        if kw >= 0 { return TerminalMatch(kw) }
        if c == ch("-") {
            // `--` or `-`, unless the hidden YAML rule (their longer alternative) matches more.
            let y = t.yamlEnd(p)
            let e = p + 1 < n && text[p + 1] == ch("-") ? p + 2 : p + 1
            if y > e {
                matched = ArchitectureParser.hidden
                return TerminalMatch(y)
            }
            matched = e == p + 2 ? ArchitectureParser.dashes : ArchitectureParser.dash
            return TerminalMatch(e)
        }
        switch c {
        case ch(":"):
            matched = ArchitectureParser.colon
            return TerminalMatch(p + 1)
        case ch("L"), ch("R"), ch("T"), ch("B"):
            matched = ArchitectureParser.direction
            return TerminalMatch(p + 1)
        case ch("{"):
            if MermaidSource.startsWith(text, "{group}", p) {
                matched = ArchitectureParser.arrowGroup
                return TerminalMatch(p + 7)
            }
        case ch("<"), ch(">"):
            matched = ArchitectureParser.arrowInto
            return TerminalMatch(p + 1)
        default: break
        }
        if c == ch("a") {
            let d = t.accDescrEnd(p)
            if d.matched {
                matched = ArchitectureParser.accDescrKind
                return d
            }
            failed = d
            let e = t.accTitleEnd(p)
            if e >= 0 {
                matched = ArchitectureParser.accTitleKind
                return TerminalMatch(e)
            }
        }
        if c == ch("t") {
            let e = t.titleEnd(p)
            if e >= 0 {
                matched = ArchitectureParser.titleKind
                return TerminalMatch(e)
            }
        }
        if c == ch("\"") || c == ch("'") {
            let e = t.stringEnd(p)
            if e.matched {
                matched = ArchitectureParser.string
                return e
            }
            failed = e
        }
        if LangiumTerminals.isWord(c) {
            matched = ArchitectureParser.id
            return TerminalMatch(t.idEnd(p))
        }
        if c == ch("%") {
            let e = t.commentEnd(p)
            if e >= 0 {
                matched = ArchitectureParser.hidden
                return TerminalMatch(e)
            }
        }
        if c == ch("(") {
            let e = iconEnd(p)
            if e >= 0 {
                matched = ArchitectureParser.icon
                return TerminalMatch(e)
            }
        }
        if c == ch("[") {
            let e = labelEnd(p)
            if e >= 0 {
                matched = ArchitectureParser.label
                return TerminalMatch(e)
            }
        }
        return failed
    }

    /// ARCH_ICON, `\([\w-:]+\)`.
    private func iconEnd(_ p: Int) -> Int {
        var i = p + 1
        while i < n && (LangiumTerminals.isWord(text[i]) || text[i] == ch("-") || text[i] == ch(":")) { i += 1 }
        return i > p + 1 && i < n && text[i] == ch(")") ? i + 1 : -1
    }

    /// ARCH_TITLE, `\[(?:"([^"\\]|\\.)*"|'([^'\\]|\\.)*'|[^\[\]\r\n]+)\]`, its alternatives in order. An
    /// unclosed quote only makes the first fail: its reason is not ARCH_TITLE's.
    private func labelEnd(_ p: Int) -> Int {
        if p + 1 < n && (text[p + 1] == ch("\"") || text[p + 1] == ch("'")) {
            let q = t.quotedEnd(p + 1)
            if q.matched && q.end < n && text[q.end] == ch("]") { return q.end + 1 }
        }
        var i = p + 1
        while i < n && text[i] != ch("[") && text[i] != ch("]") && text[i] != ch("\r") && text[i] != ch("\n") { i += 1 }
        return i > p + 1 && i < n && text[i] == ch("]") ? i + 1 : -1
    }

    /// An id used twice, or a parent that is not a group defined before (ArchitectureDB's addGroup, addService, addJunction).
    static var invalidId: DiagnosticCode { DiagnosticCode.family("MF1721") }

    /// An edge ArchitectureDB's addEdge throws on: an end it does not have or that is a group, or a `{group}` that crosses no border.
    static var invalidEdge: DiagnosticCode { DiagnosticCode.family("MF1722") }

    /// An `align` hint ArchitectureDB's addLayoutHint throws on: a member that is not a service or junction, or one named twice.
    static var invalidAlignment: DiagnosticCode { DiagnosticCode.family("MF1723") }

    private static let duplicate = "\u{0}duplicate"

    private static let eof = 0
    private static let newline = 1
    private static let headerKind = 2
    private static let junction = 3
    private static let service = 4
    private static let column = 5
    private static let group = 6
    private static let align = 7
    private static let rowKind = 8
    private static let dashes = 9
    private static let inKind = 10
    private static let colon = 11
    private static let dash = 12
    private static let direction = 13
    private static let arrowGroup = 14
    private static let arrowInto = 15
    private static let accDescrKind = 16
    private static let accTitleKind = 17
    private static let titleKind = 18
    private static let string = 19
    private static let id = 20
    private static let icon = 21
    private static let label = 22
    private static let error = 23
    private static let hidden = 24

    private static let headerWord = "architecture-beta"
}

/// The `architecture:` settings Mermaid's renderer reads (`config.schema.yaml`,
/// ArchitectureDiagramConfig): `iconSize` (from 16 to 400 here), `padding` (from 0 to 400) and
/// `fontSize` (from 4 to 100). The layout's own settings (`randomize`, `nodeSeparation`,
/// `idealEdgeLengthMultiplier`, `edgeElasticity`, `numIter`, `seed`) tune Mermaid's force-directed
/// layout, which merfolk does not run; they, `useMaxWidth`, other keys and a value of the wrong kind or
/// out of range are each an `MF2008` information.
final class ArchitectureConfigSection: ConfigSection {
    override var key: String { "architecture" }
    override var directiveConfigKey: String { "architecture" }

    var iconSize: Double?
    var padding: Double?
    var fontSize: Double?

    override func clear() {
        iconSize = nil
        padding = nil
        fontSize = nil
    }

    override func read(_ map: ConfigValue, _ clearOnNull: Bool, _ reader: ConfigReader) {
        for i in 0..<map.keys.count where i < map.values.count {
            let key = utf16String(map.keys[i])
            let v = map.values[i]
            let ks = map.keyStarts.checkedValue(i)
            let ke = map.keyEnds.checkedValue(i)
            if v.kind == ConfigValue.null {
                if !clearOnNull { continue }
                switch key {
                case "iconSize": iconSize = nil
                case "padding": padding = nil
                case "fontSize": fontSize = nil
                default: break
                }
                continue
            }
            let d = v.kind == ConfigValue.number ? Double(utf16String(v.text)) : nil
            let ok: Bool
            switch key {
            case "iconSize":
                ok = d.map { $0 >= 16.0 && $0 <= 400.0 } ?? false
                if ok { iconSize = d }
            case "padding":
                ok = d.map { $0 >= 0.0 && $0 <= 400.0 } ?? false
                if ok { padding = d }
            case "fontSize":
                ok = d.map { $0 >= 4.0 && $0 <= 100.0 } ?? false
                if ok { fontSize = d }
            default:
                ok = false
            }
            if !ok { reader.ignored("architecture.\(key)", ks, ke) }
        }
    }
}
