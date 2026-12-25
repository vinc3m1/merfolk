// The state diagram parser: internal. The grammar of Mermaid 12.2.0's stateDiagram.jison and what its
// StateDB does with the statements (stateDb.ts: docTranslator, extract; dataFetcher.ts: the nodes and
// edges getData() hands the renderer), ported from packages/mermaid/src/diagrams/state/ (MIT, Copyright
// (c) 2014-2022 Knut Sveidqvist). Recursion on the input's nesting is replaced by explicit stacks.
// Port changes line by line to StateParser.kt.
//
// Mermaid's quirks are kept, since its renderer draws them: classes, styles and `classDef`s count only at
// the top level (`extract` reads the root document only), `A:::c` alone gives no class (only in a
// transition), a state a note names first has no shape, `classDef default` does not parse, a `--` that
// ends a composite's last region makes no regions, and so on (conformance/README.md, state parser choices).
//
// Ids are compared and keyed by their UTF-16 units, never by Swift's `String ==`, which treats
// canonically equivalent ids as equal where Kotlin and Mermaid do not.

/// A parsed statement, as the grammar's actions build it (the objects StateDB walks).
class StateStmt {}

/// `{stmt: 'state'}`: `description` is nil where Mermaid's is falsy, a one-item list for a string, and
/// the list itself for `state "a" as b:c`'s array (`descriptionArray`).
final class SState: StateStmt {
    var id: String
    var type: String?
    var description: [String]?
    var descriptionArray: Bool
    var doc: [StateStmt]?
    var note: SNote?
    let classes: [String]?
    let start: Int
    let end: Int
    /// docTranslator's `start`: true for `[*]` on the left, false on the right, nil otherwise.
    var startFlag: Bool?

    init(
        _ id: String, _ type: String?, _ description: [String]?, _ descriptionArray: Bool, _ doc: [StateStmt]?, _ note: SNote?,
        _ classes: [String]?, _ start: Int, _ end: Int
    ) {
        self.id = id
        self.type = type
        self.description = description
        self.descriptionArray = descriptionArray
        self.doc = doc
        self.note = note
        self.classes = classes
        self.start = start
        self.end = end
    }
}

struct SNote {
    let position: String
    let text: String
}

final class SRelation: StateStmt {
    let state1: SState
    let state2: SState
    let description: String?
    let start: Int
    let end: Int

    init(_ state1: SState, _ state2: SState, _ description: String?, _ start: Int, _ end: Int) {
        self.state1 = state1
        self.state2 = state2
        self.description = description
        self.start = start
        self.end = end
    }
}

final class SClassDef: StateStmt {
    let id: String
    let classes: String

    init(_ id: String, _ classes: String) {
        self.id = id
        self.classes = classes
    }
}

final class SStyle: StateStmt {
    let id: String
    let styleClass: String

    init(_ id: String, _ styleClass: String) {
        self.id = id
        self.styleClass = styleClass
    }
}

final class SApplyClass: StateStmt {
    let id: String
    let styleClass: String

    init(_ id: String, _ styleClass: String) {
        self.id = id
        self.styleClass = styleClass
    }
}

final class SDirection: StateStmt {
    let value: String

    init(_ value: String) { self.value = value }
}

final class SClick: StateStmt {
    let state: SState
    let url: String
    let tooltip: String

    init(_ state: SState, _ url: String, _ tooltip: String) {
        self.state = state
        self.url = url
        self.tooltip = tooltip
    }
}

/// A statement the grammar keeps as text and StateDB ignores.
final class SOther: StateStmt {}

/// UTF-16 string helpers, as Kotlin's String functions work on UTF-16 units.
enum StateStrings {
    static func units(_ s: String) -> [UInt16] { Array(s.utf16) }

    static func same(_ a: String, _ b: String) -> Bool { a.utf16.elementsEqual(b.utf16) }

    /// Kotlin's `split(sep)`: every part, empty ones included. An ASCII separator (every one the parser
    /// splits at) splits the UTF-8 storage, where it cannot fall inside a character: no copy of the text
    /// to UTF-16 units and back (a state's joined classes run to millions of units).
    static func split(_ s: String, _ sep: UInt16) -> [String] {
        if sep < 0x80 {
            let byte = UInt8(sep)
            // parity: an ASCII byte never falls inside a UTF-8 sequence, so the parts are the UTF-16 split's.
            let split: [String]? = s.utf8.withContiguousStorageIfAvailable { bytes in
                var parts: [String] = []
                var start = 0
                for i in 0..<bytes.count where bytes[i] == byte {
                    parts.append(String(decoding: UnsafeBufferPointer(rebasing: bytes[start..<i]), as: UTF8.self))
                    start = i + 1
                }
                parts.append(String(decoding: UnsafeBufferPointer(rebasing: bytes[start..<bytes.count]), as: UTF8.self))
                return parts
            }
            if let split { return split }
        }
        let u = units(s)
        var parts: [String] = []
        var start = 0
        for i in 0..<u.count where u[i] == sep {
            parts.append(utf16String(u[start..<i]))
            start = i + 1
        }
        parts.append(utf16String(u[start..<u.count]))
        return parts
    }

    static func indexOf(_ s: [UInt16], _ needle: [UInt16], _ from: Int = 0) -> Int {
        if needle.isEmpty { return from }
        var i = max(from, 0)
        while i + needle.count <= s.count {
            var k = 0
            while k < needle.count && s[i + k] == needle[k] { k += 1 }
            if k == needle.count { return i }
            i += 1
        }
        return -1
    }

    static func contains(_ s: String, _ needle: String) -> Bool { indexOf(units(s), units(needle)) >= 0 }

    /// Whether `s` starts with `prefix`: only the prefix's length of `s` is read (a class name can run to
    /// thousands of units).
    static func startsWith(_ s: String, _ prefix: String) -> Bool {
        var rest = s.utf16.makeIterator()
        for u in prefix.utf16 {
            guard let v = rest.next(), v == u else { return false }
        }
        return true
    }
}

final class StateParser {
    private let ctx: ParseContext
    private let text: [UInt16]
    private let n: Int
    private let lexer: StateLexer
    private var ahead: StateToken?

    // A line that the next text may still turn into one token (MermaidLexing.heldWordEnd: Mermaid's
    // `.*direction\s+(TB|BT|RL|LR)`, `accTitle\s*":"` and `accDescr\s*[:{]` match across line breaks, so
    // `direction L` is two states until an `R` makes it a direction). The statements ending on it, from
    // `heldStart` to `heldEnd`, stay incomplete; `heldEnd` is -1 for none.
    private let heldStart: Int
    private let heldEnd: Int

    // The open composite states, innermost last.
    private var blocks: [Block] = []
    private var rootDoc: [StateStmt] = []
    private var dividerCount = 0
    private var accTitle: String?
    private var accDescr: String?

    // Limits: an upper bound on the nodes the statements make, the transitions and note lines, composite
    // states and regions, and their nesting.
    private var namedStates = Set<[UInt16]>() // lookup only, never iterated
    private var otherNodes = 0
    private var edgeCount = 0
    private var groupCount = 0

    private final class Block {
        let state: SState
        var doc: [StateStmt] = []
        let start: Int
        let depth: Int
        var regioned = false

        /// The deepest level of this composite or of the composites and regions closed inside it.
        var deepest: Int

        init(_ state: SState, _ start: Int, _ depth: Int) {
            self.state = state
            self.start = start
            self.depth = depth
            self.deepest = depth
        }
    }

    init(_ ctx: ParseContext) {
        self.ctx = ctx
        text = ctx.text
        n = ctx.text.count
        lexer = StateLexer(ctx.text)
        // A statement is complete once the next token on its line is in the source (`A --> B` then
        // ` C`, `[*]` then ` -`), so any later character may complete one: every parse is held.
        ctx.held = true
        let held = ctx.heldWordEnd()
        heldEnd = held
        var h = held - 1
        while h >= 0 && ctx.char(h) != ch("\n") { h -= 1 }
        heldStart = h + 1
    }

    /// Whether a statement whose content ends at `contentEnd` ends on the held line.
    private func held(_ contentEnd: Int) -> Bool { heldEnd >= 0 && contentEnd > heldStart && contentEnd <= heldEnd }

    func parse() -> ParseResult {
        let reader = ctx.readConfig(StateFamily.configSection())
        if ctx.isStopped { return ctx.result(nil) }
        if !header() { return ctx.result(nil) }
        statements()
        if ctx.rejected { return ctx.result(nil) }
        // A limit stopped lenient mode: the model holds the statements before, open composite states closed.
        while let inner = blocks.popLast() {
            inner.state.doc = inner.doc
            add(inner.state)
        }
        guard let model = StateDb(ctx, rootDoc, accTitle, accDescr, reader).build() else { return ctx.result(nil) }
        return ctx.result(.state(model))
    }

    // MARK: Tokens

    private func peek() -> StateToken {
        if let a = ahead { return a }
        let t = lexer.next()
        lexed += 1
        ahead = t
        return t
    }

    // Tokens lexed, and how many of them the work budget has been charged for.
    private var lexed = 0
    private var charged = 0

    private func take() -> StateToken {
        let t = peek()
        ahead = nil
        return t
    }

    // MARK: Header

    /// `start: NL* SD document`. False when parsing cannot go on.
    private func header() -> Bool {
        while peek().type == .nl { _ = take() }
        let t = peek()
        if t.type == .sd {
            _ = take()
            let nl = indexOfNewline(t.start, t.end)
            let end = nl >= 0 ? nl + 1 : t.end
            ctx.addStatement(t.start, end, .header, t.end <= ctx.virtualNewline)
            return true
        }
        let lineEnd = MermaidLexing.lineEnd(text, t.start)
        let word = text.checkedSlice(t.start, lineEnd < ctx.virtualNewline ? lineEnd : ctx.virtualNewline, fault: &ctx.fault)
        ctx.problem(
            .unexpectedToken,
            "Expected a 'stateDiagram' or 'stateDiagram-v2' header; found '\(ctx.quote(word))'",
            t.start, lineEnd > t.start ? lineEnd : t.end
        )
        if ctx.isStopped { return false }
        skipBad(t)
        return true
    }

    // MARK: Statements

    private func statements() {
        while !ctx.isStopped {
            // One unit per token lexed since the last step, plus one for the step, and the text read.
            if !ctx.step(lexer.position, lexed - charged + 1) { return }
            charged = lexed
            let t = peek()
            switch t.type {
            case .eof:
                closeUnclosed()
                return
            case .nl: _ = take()
            case .structStop: closeBlock(take())
            default: statement(t)
            }
        }
    }

    private func add(_ s: StateStmt) {
        if blocks.isEmpty {
            rootDoc.append(s)
        } else {
            blocks[blocks.count - 1].doc.append(s)
        }
    }

    /// One statement starting at `t` (not yet taken).
    private func statement(_ t: StateToken) {
        let start = statementStart(t)
        switch t.type {
        case .classDef:
            _ = take()
            guard let id = expect(.classDefId, "a class name") else { return fail(start) }
            guard let opts = expect(.classDefStyleOpts, "styles") else { return fail(start) }
            checkStyles(opts.value, opts.start, StateStyles.removeFirstSemicolon)
            add(SClassDef(MermaidLexing.jsTrim(id.value), MermaidLexing.jsTrim(opts.value)))
            finish(start, opts.end, .style)
        case .style:
            _ = take()
            guard let ids = expect(.styleIds, "state ids") else { return fail(start) }
            guard let opts = expect(.styleDefStyleOpts, "styles") else { return fail(start) }
            checkStyles(opts.value, opts.start, StateStyles.removeSemicolons)
            add(SStyle(MermaidLexing.jsTrim(ids.value), MermaidLexing.jsTrim(opts.value)))
            finish(start, opts.end, .style)
        case .classWord:
            _ = take()
            guard let ids = expect(.classEntityIds, "state ids") else { return fail(start) }
            guard let cls = expect(.styleClass, "a class name") else { return fail(start) }
            add(SApplyClass(MermaidLexing.jsTrim(ids.value), MermaidLexing.jsTrim(cls.value)))
            finish(start, cls.end, .style)
        case .id, .edgeState: idStatementLine(start)
        case .hideEmpty:
            _ = take()
            add(SOther())
            finish(start, t.end, .setting)
        case .scale:
            _ = take()
            guard let w = expect(.width, "a width") else { return fail(start) }
            add(SOther())
            finish(start, w.end, .setting)
        case .compositState:
            _ = take()
            if peek().type == .structStart {
                let open = take()
                openBlock(SState(t.value, "default", nil, false, nil, nil, nil, start, open.end), start, open.end)
            } else {
                add(SOther())
                finish(start, t.end, .declaration)
            }
        case .stateDescr:
            _ = take()
            guard expect(.asWord, "'as'") != nil else { return fail(start) }
            guard let id = expect(.id, "a state id") else { return fail(start) }
            if peek().type == .structStart {
                let open = take()
                // `{ stmt: 'state', id: $3, type: 'default', description: $1, doc: $5 }`: untrimmed.
                let d: [String]? = t.value.isEmpty ? nil : [t.value]
                openBlock(SState(id.value, "default", d, false, nil, nil, nil, start, open.end), start, open.end)
                return
            }
            let description = MermaidLexing.jsTrim(t.value)
            let colon = StateStrings.indexOf(StateStrings.units(id.value), [ch(":")])
            let s: SState
            if colon >= 0 {
                // `id.split(':')`: the id is the first part, the description the description and the second part.
                let parts = StateStrings.split(id.value, ch(":"))
                s = SState(parts[0], "default", [description, parts.count > 1 ? parts[1] : ""], true, nil, nil, nil, start, id.end)
            } else {
                s = SState(id.value, "default", description.isEmpty ? nil : [description], false, nil, nil, nil, start, id.end)
            }
            if !countState(s.id, start, id.end) { return }
            add(s)
            finish(start, id.end, .declaration)
        case .fork, .join, .choice:
            _ = take()
            let type = t.type == .fork ? "fork" : t.type == .join ? "join" : "choice"
            if !countState(t.value, start, t.end) { return }
            add(SState(t.value, type, nil, false, nil, nil, nil, start, t.end))
            finish(start, t.end, .declaration)
        case .concurrent:
            _ = take()
            if !countOther(2, start, t.end) { return }
            if let b = blocks.last, !b.regioned {
                // The regions are groups inside the composite: one level more for it and for every
                // composite already closed inside it, which a region will hold, and up to two groups.
                if b.deepest + 1 > ctx.limits.maxSubgraphDepth {
                    ctx.fatal(
                        .subgraphsTooDeep,
                        "Composite state '\(ctx.quote(StateStrings.units(b.state.id)))' would be nested more than \(ctx.limits.maxSubgraphDepth) deep",
                        b.start, b.start, ctx.mode == .strict
                    )
                    return
                }
                b.regioned = true
                b.deepest += 1
            }
            if !countGroups(1, start, t.end) { return }
            dividerCount += 1
            add(SState("divider-id-\(dividerCount)", "divider", nil, false, nil, nil, nil, start, t.end))
            finish(start, t.end, .divider)
        case .note: note(start)
        case .directionTB, .directionBT, .directionRL, .directionLR:
            _ = take()
            let value: String
            switch t.type {
            case .directionTB: value = "TB"
            case .directionBT: value = "BT"
            case .directionRL: value = "RL"
            default: value = "LR"
            }
            add(SDirection(value))
            finish(start, t.end, .direction)
        case .accTitle:
            _ = take()
            guard let v = expect(.accTitleValue, "a title") else { return fail(start) }
            accTitle = MermaidLexing.accTitle(MermaidLexing.jsTrim(v.value))
            add(SOther())
            finish(start, v.end, .accessibility)
        case .accDescr:
            _ = take()
            guard let v = expect(.accDescrValue, "a description") else { return fail(start) }
            accDescr = MermaidLexing.accDescription(MermaidLexing.jsTrim(v.value))
            add(SOther())
            finish(start, v.end, .accessibility)
        case .accDescrMultilineValue:
            _ = take()
            accDescr = MermaidLexing.accDescription(MermaidLexing.jsTrim(t.value))
            add(SOther())
            if t.closed {
                finish(start, t.end + 1, .accessibility)
            } else {
                ctx.addStatement(start, t.end, .accessibility, false)
            }
        case .click: click(start)
        default:
            _ = take()
            unexpected(t, "a statement")
            if !ctx.isStopped { skipBad(t) }
        }
    }

    /// Where the statement that `t` begins starts: before the `state` or `accDescr {` its lexer rule skipped.
    private func statementStart(_ t: StateToken) -> Int {
        switch t.type {
        case .compositState, .stateDescr, .fork, .join, .choice, .notOneWord:
            return lexer.stateKeywordAt >= 0 && lexer.stateKeywordAt <= t.start ? lexer.stateKeywordAt : t.start
        case .accDescrMultilineValue:
            return lexer.accDescrBlockAt >= 0 && lexer.accDescrBlockAt <= t.start ? lexer.accDescrBlockAt : t.start
        default:
            return t.start
        }
    }

    /// `idStatement`, `idStatement DESCR`, `idStatement '-->' idStatement` and `idStatement '-->' idStatement DESCR`.
    private func idStatementLine(_ start: Int) {
        guard let first = idStatement() else { return fail(start) }
        let next = peek()
        if next.type == .descr {
            _ = take()
            first.description = nonEmpty(trimColon(next.value))
            if !countState(first.id, first.start, first.end) { return }
            add(first)
            finish(start, next.end, .declaration)
            return
        }
        if next.type != .arrow {
            if !countState(first.id, first.start, first.end) { return }
            add(first)
            finish(start, first.end, .declaration)
            return
        }
        _ = take()
        guard let second = idStatement() else { return fail(start) }
        var end = second.end
        var description: String?
        if peek().type == .descr {
            let d = take()
            description = trimColon(d.value)
            end = d.end
        }
        if !countState(first.id, first.start, first.end) || !countState(second.id, second.start, second.end) { return }
        if ctx.overLimit(edgeCount, ctx.limits.maxEdges, .tooManyEdges, "transitions", start, end) { return }
        edgeCount += 1
        add(SRelation(first, second, description, start, end))
        finish(start, end, .graph)
    }

    /// `ID`, `EDGE_STATE`, `ID ::: ID`, `EDGE_STATE ::: ID`; nil (reported) when it is none of these.
    private func idStatement() -> SState? {
        let t = peek()
        if t.type != .id && t.type != .edgeState {
            _ = take()
            unexpected(t, "a state id")
            return nil
        }
        _ = take()
        let id = MermaidLexing.jsTrim(t.value)
        if peek().type != .styleSeparator { return SState(id, "default", nil, false, nil, nil, nil, t.start, t.end) }
        _ = take()
        let cls = peek()
        if cls.type != .id {
            _ = take()
            unexpected(cls, "a class name after ':::'")
            return nil
        }
        _ = take()
        return SState(id, "default", nil, false, nil, nil, [MermaidLexing.jsTrim(cls.value)], t.start, cls.end)
    }

    /// `note notePosition ID NOTE_TEXT` and the floating `note NOTE_TEXT AS ID`, which Mermaid keeps as text.
    private func note(_ start: Int) {
        _ = take()
        let t = peek()
        if t.type == .noteText {
            _ = take()
            guard expect(.asWord, "'as'") != nil else { return fail(start) }
            guard let id = expect(.id, "a note id") else { return fail(start) }
            add(SOther())
            finish(start, id.end, .note)
            return
        }
        if t.type != .leftOf && t.type != .rightOf {
            _ = take()
            unexpected(t, "'left of', 'right of' or a quoted note")
            return fail(start)
        }
        _ = take()
        guard let id = expect(.id, "a state id") else { return fail(start) }
        let body = peek()
        if body.type != .noteText {
            _ = take()
            if body.type == .unrecognized && lexer.condition == StateLexer.noteTextCondition {
                // Neither `: text` nor lines ending at `end note`: the note runs to the end of the input.
                ctx.problem(.unterminated, "A note is not closed with 'end note' before the end of the input", start, ctx.virtualNewline)
                if ctx.isStopped { return }
                ctx.addStatement(start, ctx.virtualNewline, .skipped, false)
                lexer.recover(n, blocks.count)
                ahead = nil
                return
            }
            unexpected(body, "the note's text")
            return fail(start)
        }
        _ = take()
        let stateId = MermaidLexing.jsTrim(id.value)
        if !countState(stateId, id.start, id.end) || !countOther(2, start, body.end) { return }
        if ctx.overLimit(edgeCount, ctx.limits.maxEdges, .tooManyEdges, "transitions", start, body.end) { return }
        edgeCount += 1
        let note = SNote(position: MermaidLexing.jsTrim(t.value), text: MermaidLexing.jsTrim(body.value))
        add(SState(stateId, nil, nil, false, nil, note, nil, start, body.end))
        finish(start, body.end, .note)
    }

    /// `CLICK idStatement STRING STRING NL` and `CLICK idStatement HREF STRING NL`.
    private func click(_ start: Int) {
        _ = take()
        guard let state = idStatement() else { return fail(start) }
        let a = peek()
        let url: String
        let tooltip: String
        let end: Int
        if a.type == .string {
            _ = take()
            guard let b = expect(.string, "a tooltip string") else { return fail(start) }
            url = a.value
            tooltip = b.value
            end = b.end
        } else if a.type == .href {
            _ = take()
            guard let b = expect(.string, "a URL string") else { return fail(start) }
            url = b.value
            tooltip = ""
            end = b.end
        } else {
            _ = take()
            unexpected(a, "a URL string or 'href'")
            return fail(start)
        }
        let nl = peek()
        if nl.type != .nl {
            _ = take()
            unexpected(nl, "the end of the line")
            return fail(start)
        }
        add(SClick(state, url, tooltip))
        finish(start, end, .click)
    }

    // MARK: Composite states

    private func openBlock(_ state: SState, _ start: Int, _ end: Int) {
        // A composite inside one with regions is inside a region too: one level more.
        let parent = blocks.last
        let depth = parent.map { $0.depth + ($0.regioned ? 2 : 1) } ?? 1
        if depth > ctx.limits.maxSubgraphDepth {
            ctx.fatal(
                .subgraphsTooDeep,
                "Composite state '\(ctx.quote(StateStrings.units(MermaidLexing.jsTrim(state.id))))' would be nested more than \(ctx.limits.maxSubgraphDepth) deep",
                start, end, ctx.mode == .strict
            )
            return
        }
        if !countState(MermaidLexing.jsTrim(state.id), start, end) { return }
        if !countGroups(1, start, end) { return }
        blocks.append(Block(state, start, depth))
        finish(start, end, .subgraph)
    }

    private func closeBlock(_ t: StateToken) {
        guard let b = blocks.popLast() else {
            // The lexer only gives `}` inside a composite state; at the top level it is an id.
            unexpected(t, "a statement")
            if !ctx.isStopped { skipBad(t) }
            return
        }
        if let parent = blocks.last { parent.deepest = max(parent.deepest, b.deepest) }
        b.state.doc = b.doc
        add(b.state)
        finish(t.start, t.end, .end)
    }

    /// At the end of the input: each open composite state is an error (Mermaid rejects); lenient mode closes them.
    private func closeUnclosed() {
        guard let b = blocks.first else { return }
        ctx.problem(
            .unterminated,
            "Composite state '\(ctx.quote(StateStrings.units(MermaidLexing.jsTrim(b.state.id))))' is not closed with '}' before the end of the input",
            b.start, ctx.virtualNewline
        )
        if ctx.isStopped { return }
        while let inner = blocks.popLast() {
            inner.state.doc = inner.doc
            add(inner.state)
        }
    }

    // MARK: Limits

    /// Counts a named state (or one more `[*]`); false (reported) past `Limits.maxNodes`.
    private func countState(_ id: String, _ start: Int, _ end: Int) -> Bool {
        let key = StateStrings.units(MermaidLexing.jsTrim(id))
        let edge = key == Array("[*]".utf16)
        if !edge && namedStates.contains(key) { return true }
        if ctx.overLimit(namedStates.count + otherNodes, ctx.limits.maxNodes, .tooManyNodes, "states", start, end) { return false }
        if edge { otherNodes += 1 } else { namedStates.insert(key) }
        return true
    }

    /// Counts `k` nodes that are not named states (a note and its group, a region); false (reported) past the limit.
    private func countOther(_ k: Int, _ start: Int, _ end: Int) -> Bool {
        if ctx.overLimit(namedStates.count + otherNodes + k - 1, ctx.limits.maxNodes, .tooManyNodes, "states", start, end) { return false }
        otherNodes += k
        return true
    }

    /// Counts `k` composite states or regions; false (reported) past `Limits.maxSubgraphs`.
    private func countGroups(_ k: Int, _ start: Int, _ end: Int) -> Bool {
        if groupCount + k > ctx.limits.maxSubgraphs {
            ctx.fatal(.tooManySubgraphs, "More than \(ctx.limits.maxSubgraphs) composite states and regions", start, end, ctx.mode == .strict)
            return false
        }
        groupCount += k
        return true
    }

    // MARK: Helpers

    /// grammar's trimColon.
    private func trimColon(_ s: String) -> String {
        if StateStrings.startsWith(s, ":") { return MermaidLexing.jsTrim(utf16String(StateStrings.units(s).dropFirst())) }
        return MermaidLexing.jsTrim(s)
    }

    private func nonEmpty(_ s: String) -> [String]? { s.isEmpty ? nil : [s] }

    /// The next token, taken, if it is `type`; else nil, reported.
    private func expect(_ type: StateTok, _ what: String) -> StateToken? {
        let t = peek()
        if t.type == type { return take() }
        _ = take()
        unexpected(t, what)
        return nil
    }

    private func unexpected(_ t: StateToken, _ what: String) {
        switch t.type {
        case .unrecognized: ctx.problem(.unrecognizedText, "Unrecognized text '\(ctx.quote(StateStrings.units(t.value)))'", t.start, t.end)
        case .notOneWord:
            ctx.problem(StateFamily.stateNameNotOneWord, "State name must be a single word. Found: '\(ctx.quote(StateStrings.units(t.value)))'", t.start, t.end)
        case .eof: ctx.problem(.unexpectedToken, "Unexpected end of input; expected \(what)", t.start, t.start)
        case .nl: ctx.problem(.unexpectedToken, "Unexpected end of line; expected \(what)", t.start, t.start)
        default: ctx.problem(.unexpectedToken, "Unexpected '\(ctx.quote(StateStrings.units(t.value)))'; expected \(what)", t.start, t.end)
        }
    }

    /// After a reported problem in a statement from `start`: in lenient mode, skip the rest of its line.
    private func fail(_ start: Int) {
        if ctx.isStopped { return }
        skipFrom(start, lexer.position)
    }

    /// Lenient mode: skips the line `t` is on, as one skipped statement.
    private func skipBad(_ t: StateToken) {
        skipFrom(t.start, t.end)
    }

    private func skipFrom(_ start: Int, _ reached: Int) {
        let from = reached > start ? reached - 1 : start
        let lineEnd = lexer.lineEndFrom(from > start ? from : start)
        let complete = lineEnd < ctx.virtualNewline && !held(min(lineEnd, heldEnd))
        let end = lineEnd < n ? lineEnd + 1 : lineEnd
        ctx.addStatement(start, end, .skipped, complete)
        lexer.recover(lineEnd, blocks.count)
        ahead = nil
    }

    /// The statement from `start` whose last token ends at `lastEnd`: its span runs through its separator,
    /// the newline after it, and it is complete when the source holds that newline (or, with no newline
    /// before the next token, when that token is in the source), unless it ends on the held line.
    private func finish(_ start: Int, _ lastEnd: Int, _ kind: StatementKind) {
        let la = peek()
        let free = !held(lastEnd)
        if la.type == .nl && la.start >= lastEnd {
            ctx.addStatement(start, la.start + 1, kind, la.start < ctx.virtualNewline && free)
            return
        }
        let nl = indexOfNewline(lastEnd, la.start > lastEnd ? la.start : lastEnd)
        if nl >= 0 {
            ctx.addStatement(start, nl + 1, kind, nl < ctx.virtualNewline && free)
            return
        }
        ctx.addStatement(start, lastEnd, kind, la.type != .eof && la.start < ctx.virtualNewline && free)
    }

    private func indexOfNewline(_ from: Int, _ to: Int) -> Int {
        var i = max(from, 0)
        while i < to && i < n {
            if text[i] == ch("\n") { return i }
            i += 1
        }
        return -1
    }

    /// `MF4002` for each `style` or `classDef` declaration merfolk cannot draw, as the flowchart parser
    /// warns. Each is checked as StateDB stores it: `stored` drops its `;`, as it does there.
    private func checkStyles(_ opts: String, _ at: Int, _ stored: (String) -> String) {
        let u = StateStrings.units(opts)
        var start = 0
        while start <= u.count {
            var comma = StateStrings.indexOf(u, [ch(",")], start)
            if comma < 0 { comma = u.count }
            let declaration = utf16String(u[start..<comma])
            if let problem = ElementStyles.problem(stored(declaration)) { ctx.warning(.invalidStyleValue, problem, at + start, at + comma) }
            start = comma + 1
        }
    }
}

/// Mermaid's StateDB after the parse: docTranslator (start and end states named after their scope, `--`
/// regions made groups), `extract` (the top level's states, classes, styles, `classDef`s and links) and
/// `dataFetcher` (the nodes and edges), into the model.
final class StateDb {
    private let ctx: ParseContext
    private let rootDoc: [StateStmt]
    private let accTitle: String?
    private let accDescr: String?
    private let reader: ConfigReader?
    private let root: SState

    // A stream never changes these names: see `StateNode.elementId`. A start or end state is named
    // after its scope's `scopeNames` entry: a composite state's first region names its start and end
    // states as the composite does, so they keep their names when a `--` makes the regions.
    private var stableNames: [[UInt16]: String] = [:] // lookup only, never iterated
    private var scopeNames: [[UInt16]: String] = [:] // lookup only, never iterated
    private var generated = 0

    private final class DbState {
        var classes: [String] = []
        var styles: [String] = []

        /// `classes` joined with spaces, made once (every visit of the state reads it), and whether it is more than white space.
        var joined: String?
        var styled = false
    }

    private var states: [[UInt16]: DbState] = [:] // lookup only, never iterated
    private var classDefNames: [String] = []
    private var classDefs: [[UInt16]: ([String], [String])] = [:] // lookup only, never iterated
    private var links: [StateLink] = []

    /// dataFetcher's nodeDb entry.
    private final class Draft {
        let id: String
        var shape: StateShape?
        var description: [String]
        var isArray: Bool
        var cssClasses: String
        let cssStyles: [String]
        var group = false
        var dir: String?
        var colorIndex: Int?

        init(_ id: String, _ shape: StateShape?, _ description: [String], _ isArray: Bool, _ cssClasses: String, _ cssStyles: [String]) {
            self.id = id
            self.shape = shape
            self.description = description
            self.isArray = isArray
            self.cssClasses = cssClasses
            self.cssStyles = cssStyles
        }
    }

    /// A node of getData(), as insertOrUpdateNode merges them.
    private final class Out {
        let id: String
        var shape: StateShape?
        var label: [String] = []

        // Or the label is the first `labelSize` descriptions of the draft `labelSource`: dataFetcher
        // copies the descriptions at every visit, and keeping how many there were instead makes a state
        // described thousands of times linear. Each visit of a state changes only its own draft, before
        // its node is updated, so the draft holds them still when `labels` makes them `label`.
        var labelSource: Draft?
        var labelSize = 0
        var labelArray = false
        var cssClasses = ""
        var cssStyles: [String] = []
        var dir: String?
        var type: String?
        var isGroup = false
        var colorIndex: Int?
        var parentId: String?
        var position: String?
        var noteFor: String?
        var start = 0
        var end = 0

        init(_ id: String) { self.id = id }
    }

    private struct EdgeOut {
        let id: String
        let from: String
        let to: String
        let label: String?
        let isNote: Bool
        let start: Int
        let end: Int
    }

    private var drafts: [[UInt16]: Draft] = [:] // lookup only, never iterated
    private var outs: [Out] = []
    private var outIndex: [[UInt16]: Int] = [:] // lookup only, never iterated
    private var edges: [EdgeOut] = []
    private var graphItemCount = 0
    private var nextColorIndex = 0
    private var containerColor: [[UInt16]: Int?] = [:] // lookup only, never iterated

    init(_ ctx: ParseContext, _ rootDoc: [StateStmt], _ accTitle: String?, _ accDescr: String?, _ reader: ConfigReader?) {
        self.ctx = ctx
        self.rootDoc = rootDoc
        self.accTitle = accTitle
        self.accDescr = accDescr
        self.reader = reader
        root = SState("root", "default", nil, false, rootDoc, nil, nil, 0, 0)
    }

    private static func key(_ s: String) -> [UInt16] { Array(s.utf16) }

    func build() -> StateModel? {
        translate()
        extract()
        // The work budget stopped extract (a limit may have stopped the statements already, which leaves a model).
        if ctx.rejected { return nil }
        fetch()
        if !ctx.charge(outs.count + edges.count) { return nil }
        return model()
    }

    // MARK: docTranslator

    private struct Visit {
        let parent: SState
        let node: StateStmt
        let first: Bool
    }

    private func translate() {
        var stack: [Visit] = [Visit(parent: root, node: root, first: true)]
        while let v = stack.popLast() {
            if let rel = v.node as? SRelation {
                stack.append(Visit(parent: v.parent, node: rel.state2, first: false))
                stack.append(Visit(parent: v.parent, node: rel.state1, first: true))
                continue
            }
            guard let node = v.node as? SState else { continue }
            if node !== root {
                if node.id == "[*]" {
                    startOrEnd(v, node)
                } else {
                    node.id = MermaidLexing.jsTrim(node.id)
                }
            }
            guard let doc = node.doc else { continue }
            // Concurrency: the statements between `--` lines become regions, each a divider state.
            var regions: [SState] = []
            var current: [StateStmt] = []
            var chunks: [[StateStmt]] = []
            for stmt in doc {
                if let s = stmt as? SState, s.type == "divider" {
                    regions.append(s)
                    chunks.append(current)
                    current = []
                } else {
                    current.append(stmt)
                }
            }
            if !regions.isEmpty && !current.isEmpty {
                var replaced: [StateStmt] = []
                for k in 0..<regions.count {
                    regions[k].doc = chunks[k]
                    replaced.append(regions[k])
                }
                generated += 1
                let last = SState("id-region-\(generated)", "divider", nil, false, current, nil, nil, node.start, node.end)
                replaced.append(last)
                node.doc = replaced
                for k in 0..<replaced.count {
                    guard let r = replaced[k] as? SState else { continue }
                    stableNames[StateDb.key(r.id)] = stable(node.id) + "/region-" + String(k + 1)
                    scopeNames[StateDb.key(r.id)] = k == 0 ? stable(node.id) : stable(node.id) + "/region-" + String(k + 1)
                }
            }
            guard let children = node.doc else { continue }
            for k in stride(from: children.count - 1, through: 0, by: -1) {
                stack.append(Visit(parent: node, node: children[k], first: true))
            }
        }
        // Mermaid translates the root document again (getRootDocV2, from extract and getData): an id that
        // is `[*]` only once the first pass trimmed it (`state "w" as [*] {`, or with white space after
        // it) becomes its scope's start or end state then. The regions are split already, and a second
        // split leaves them as they are; other ids are trimmed already.
        stack.append(Visit(parent: root, node: root, first: true))
        while let v = stack.popLast() {
            if let rel = v.node as? SRelation {
                stack.append(Visit(parent: v.parent, node: rel.state2, first: false))
                stack.append(Visit(parent: v.parent, node: rel.state1, first: true))
                continue
            }
            guard let node = v.node as? SState else { continue }
            if node !== root && node.id == "[*]" { startOrEnd(v, node) }
            guard let children = node.doc else { continue }
            for k in stride(from: children.count - 1, through: 0, by: -1) {
                stack.append(Visit(parent: node, node: children[k], first: true))
            }
        }
    }

    /// docTranslator's `[*]`: named after its scope, a start state where it comes first, else an end state.
    private func startOrEnd(_ v: Visit, _ node: SState) {
        node.id = v.parent.id + (v.first ? "_start" : "_end")
        node.startFlag = v.first
        if stableNames[StateDb.key(node.id)] == nil {
            stableNames[StateDb.key(node.id)] = scope(v.parent.id) + (v.first ? "_start" : "_end")
        }
    }

    private func stable(_ id: String) -> String { stableNames[StateDb.key(id)] ?? id }

    private func scope(_ id: String) -> String { scopeNames[StateDb.key(id)] ?? stable(id) }

    // MARK: extract

    private func extract() {
        for item in rootDoc {
            if ctx.rejected { return }
            if let s = item as? SState {
                _ = addState(MermaidLexing.jsTrim(s.id))
            } else if let r = item as? SRelation {
                addRelationEnd(r.state1)
                addRelationEnd(r.state2)
            } else if let d = item as? SClassDef {
                addStyleClass(MermaidLexing.jsTrim(d.id), d.classes)
            } else if let st = item as? SStyle {
                handleStyleDef(st)
            } else if let a = item as? SApplyClass {
                setCssClass(MermaidLexing.jsTrim(a.id), a.styleClass)
            } else if let c = item as? SClick {
                links.append(StateLink(id: c.state.id, url: c.url, tooltip: c.tooltip))
            }
        }
    }

    private func addState(_ id: String) -> DbState {
        if let existing = states[StateDb.key(id)] { return existing }
        let s = DbState()
        states[StateDb.key(id)] = s
        return s
    }

    private func addRelationEnd(_ s: SState) {
        let id = MermaidLexing.jsTrim(s.id)
        _ = addState(id)
        guard let classes = s.classes else { return }
        for c in classes { setCssClass(id, MermaidLexing.jsTrim(c)) }
    }

    /// setCssClass: each of the comma-separated ids gets the class, made a state if it is not one. The ids
    /// may repeat, and a state's classes are joined into its class text when it is drawn: the UTF-16
    /// units each id adds to that text (the name and a space) charged as a store (`StoreCharge`) before
    /// any is added, and one unit per id, a check as it is.
    private func setCssClass(_ itemIds: String, _ cssClassName: String) {
        let ids = StateStrings.split(itemIds, ch(","))
        if ctx.rejected || !ctx.charge(StoreCharge.units(ids.count * (1 + cssClassName.utf16.count))) { return }
        for id in ids {
            if !ctx.charge(1) { return }
            let found = states[StateDb.key(id)] ?? addState(MermaidLexing.jsTrim(id))
            found.classes.append(cssClassName)
            found.joined = nil
        }
    }

    /// handleStyleDef: each id gets the styles, cleaned. Each gets a list of its own in Mermaid, all the
    /// same: here they share one, which nothing changes after (ids × styles of copying otherwise). One
    /// unit per style, before, and one per id, a check as it gets them.
    private func handleStyleDef(_ item: SStyle) {
        let ids = StateStrings.split(MermaidLexing.jsTrim(item.id), ch(","))
        let styles = StateStrings.split(item.styleClass, ch(","))
        if !ctx.charge(styles.count) { return }
        var list: [String] = []
        for s in styles { list.append(MermaidLexing.jsTrim(StateStyles.removeSemicolons(s))) }
        for id in ids {
            if !ctx.charge(1) { return }
            let state = states[StateDb.key(id)] ?? addState(MermaidLexing.jsTrim(id))
            state.styles = list
        }
    }

    private func addStyleClass(_ id: String, _ attributes: String) {
        if classDefs[StateDb.key(id)] == nil {
            classDefs[StateDb.key(id)] = ([], [])
            classDefNames.append(id)
        }
        if attributes.isEmpty { return }
        guard var def = classDefs[StateDb.key(id)] else { return }
        for attrib in StateStrings.split(attributes, ch(",")) {
            let fixed = MermaidLexing.jsTrim(StateStyles.removeFirstSemicolon(attrib))
            if StateStrings.contains(attrib, "color") {
                def.1.append(StateStyles.replaceFirst(StateStyles.replaceFirst(fixed, "fill", "bgFill"), "color", "fill"))
            }
            def.0.append(fixed)
        }
        classDefs[StateDb.key(id)] = def
    }

    // MARK: dataFetcher

    private struct Frame {
        let parent: SState
        let doc: [StateStmt]
        let alt: Bool
        var at = 0
    }

    private func fetch() {
        var stack: [Frame] = [Frame(parent: root, doc: rootDoc, alt: false)]
        while !stack.isEmpty {
            let top = stack.count - 1
            if stack[top].at >= stack[top].doc.count {
                stack.removeLast()
                continue
            }
            let item = stack[top].doc[stack[top].at]
            stack[top].at += 1
            let frameParent = stack[top].parent
            let frameAlt = stack[top].alt
            if let s = item as? SState {
                visit(frameParent, s, frameAlt)
                if let doc = s.doc { stack.append(Frame(parent: s, doc: doc, alt: !frameAlt)) }
            } else if let r = item as? SRelation {
                visit(frameParent, r.state1, frameAlt)
                visit(frameParent, r.state2, frameAlt)
                edges.append(EdgeOut(id: "edge\(graphItemCount)", from: r.state1.id, to: r.state2.id, label: r.description ?? "", isNote: false, start: r.start, end: r.end))
                graphItemCount += 1
            }
        }
        labels()
        // extract's label pass: an array label is the first description and the rest.
        for o in outs where o.labelArray && o.isGroup && o.label.count > 1 {
            ctx.problem(
                StateFamily.groupDescription,
                "Group nodes can only have label. Remove the additional description for node [\(ctx.quote(StateStrings.units(o.id)))]",
                o.start, o.end
            )
            if ctx.isStopped { return }
            o.label = [o.label[0]]
        }
    }

    /// Each node's label from where its last visit left its draft's descriptions (`Out.labelSource`).
    private func labels() {
        for o in outs {
            guard let source = o.labelSource else { continue }
            o.label = Array(source.description[0..<min(o.labelSize, source.description.count)])
            o.labelSource = nil
        }
    }

    private func shapeOf(_ type: String?) -> StateShape? {
        switch type {
        case "fork": return .fork
        case "join": return .join
        case "choice": return .choice
        case "divider": return .divider
        default: return nil
        }
    }

    private func visit(_ parent: SState, _ item: SState, _ alt: Bool) {
        let itemId = item.id
        // dataFetcher makes no node for the id `root` (its root document's), but walks its document.
        if StateStrings.same(itemId, "root") { return }
        let dbState = states[StateDb.key(itemId)]
        var classStr = ""
        if let dbState {
            if let joined = dbState.joined {
                classStr = joined
            } else {
                classStr = dbState.classes.joined(separator: " ")
                dbState.joined = classStr
                dbState.styled = !MermaidLexing.jsTrim(classStr).isEmpty
            }
        }
        let style = dbState?.styles ?? []
        let userStyled = (dbState?.styled ?? false) || !style.isEmpty

        let newNode: Draft
        if let existing = drafts[StateDb.key(itemId)] {
            newNode = existing
        } else {
            var shape: StateShape? = .rect
            if item.startFlag == true { shape = .start } else if item.startFlag == false { shape = .end }
            if item.type != "default" { shape = shapeOf(item.type) }
            newNode = Draft(itemId, shape, [itemId], false, classStr + " statediagram-state", style)
            drafts[StateDb.key(itemId)] = newNode
        }

        if let described = item.description {
            if newNode.isArray {
                newNode.shape = .rectWithTitle
                newNode.description.append(contentsOf: described)
            } else {
                let cur = newNode.description[0]
                if !cur.isEmpty {
                    newNode.shape = .rectWithTitle
                    var next: [String] = []
                    if !StateStrings.same(cur, itemId) { next.append(cur) }
                    next.append(contentsOf: described)
                    newNode.description = next
                    newNode.isArray = true
                } else {
                    newNode.shape = .rect
                    newNode.description = described
                    newNode.isArray = item.descriptionArray
                }
            }
        }
        // `description?.length === 1`: a string's length, or an array's.
        let length = newNode.isArray ? newNode.description.count : newNode.description[0].utf16.count
        if length == 1 && newNode.shape == .rectWithTitle {
            newNode.shape = newNode.group ? .composite : .rect
        }

        if !newNode.group, let itemDoc = item.doc {
            newNode.group = true
            newNode.dir = dirOf(itemDoc)
            newNode.shape = item.type == "divider" ? .divider : .composite
            newNode.colorIndex = colorSlot(newNode.shape, itemId, parent, userStyled)
            newNode.cssClasses = newNode.cssClasses + " statediagram-cluster " + (alt ? "statediagram-cluster-alt" : "")
        }

        // The label: the descriptions as they are now (see Out.labelSource), or none for a divider.
        let label: [String]?
        let labelArray: Bool
        if newNode.shape == .divider {
            label = [""]
            labelArray = false
        } else {
            label = nil
            labelArray = newNode.isArray
        }
        let parentId: String? = parent !== root && !StateStrings.same(parent.id, "root") ? parent.id : nil

        guard let note = item.note else {
            insertState(newNode, label, labelArray, parentId, item)
            return
        }
        let noteId = itemId + "----note-" + String(graphItemCount)
        let groupId = itemId + "----parent"
        if stableNames[StateDb.key(noteId)] == nil { stableNames[StateDb.key(noteId)] = stable(itemId) + "----note-" + String(graphItemCount) }
        if stableNames[StateDb.key(groupId)] == nil { stableNames[StateDb.key(groupId)] = stable(itemId) + "----parent" }
        graphItemCount += 1
        if insertable(groupId) {
            let g = out(groupId, item)
            g.shape = .noteGroup
            g.label = [note.text]
            g.labelSource = nil
            g.labelArray = false
            g.cssClasses = newNode.cssClasses
            g.cssStyles = []
            g.type = "group"
            g.isGroup = true
            g.position = note.position
        }
        if insertable(noteId) {
            let nd = out(noteId, item)
            nd.shape = .note
            nd.label = [note.text]
            nd.labelSource = nil
            nd.labelArray = false
            nd.cssClasses = "statediagram-note"
            nd.cssStyles = []
            nd.type = "node"
            nd.isGroup = false
            nd.position = note.position
            nd.parentId = groupId
            nd.noteFor = itemId
        }
        insertState(newNode, label, labelArray, parentId, item)
        let left = StateStrings.same(note.position, "left of")
        let from = left ? noteId : itemId
        let to = left ? itemId : noteId
        edges.append(EdgeOut(id: from + "-" + to, from: from, to: to, label: nil, isNote: true, start: item.start, end: item.end))
    }

    /// `label` nil: the draft's descriptions as they are now.
    private func insertState(_ newNode: Draft, _ label: [String]?, _ labelArray: Bool, _ parentId: String?, _ item: SState) {
        if !insertable(newNode.id) { return }
        let o = out(newNode.id, item)
        o.shape = newNode.shape
        if let label {
            o.label = label
            o.labelSource = nil
        } else {
            o.labelSource = newNode
            o.labelSize = newNode.description.count
        }
        o.labelArray = labelArray
        o.cssClasses = newNode.cssClasses
        o.cssStyles = newNode.cssStyles
        o.dir = newNode.dir
        o.type = newNode.group ? "group" : nil
        o.isGroup = newNode.group
        o.colorIndex = newNode.colorIndex
        if let parentId { o.parentId = parentId }
    }

    /// insertOrUpdateNode's check: Mermaid skips an empty id and two that DOMPurify leaves of `<<fork>>` and `<<choice>>`.
    private func insertable(_ id: String) -> Bool {
        !id.isEmpty && !StateStrings.same(id, "</join></fork>") && !StateStrings.same(id, "</choice>")
    }

    /// The node `id`, added in first-insertion order if it is new.
    private func out(_ id: String, _ item: SState) -> Out {
        if let at = outIndex[StateDb.key(id)] { return outs[at] }
        let o = Out(id)
        o.start = item.start
        o.end = item.end
        outIndex[StateDb.key(id)] = outs.count
        outs.append(o)
        return o
    }

    /// getDir: the doc's last `direction`, else TB.
    private func dirOf(_ doc: [StateStmt]) -> String {
        var dir = "TB"
        for s in doc {
            if let d = s as? SDirection { dir = d.value }
        }
        return dir
    }

    /// colorSlotFor: the next palette slot, none for a styled container, and a region shares its composite's.
    private func colorSlot(_ shape: StateShape?, _ itemId: String, _ parent: SState, _ userStyled: Bool) -> Int? {
        if shape == .divider, let inherited = containerColor[StateDb.key(parent.id)] {
            containerColor[StateDb.key(itemId)] = .some(inherited)
            return inherited
        }
        let slot = nextColorIndex
        nextColorIndex += 1
        let effective: Int? = userStyled ? nil : slot
        containerColor[StateDb.key(itemId)] = .some(effective)
        return effective
    }

    // MARK: The model

    private func direction(_ value: String) -> FlowDirection { DirectionRules.direction(value) }

    private func model() -> StateModel {
        var first: String?
        var last: String?
        for s in rootDoc {
            if let d = s as? SDirection {
                if first == nil { first = d.value }
                last = d.value
            }
        }
        var elementIds = Set<[UInt16]>() // lookup only, never iterated
        func unique(_ base: String) -> String {
            var id = base
            var k = 2
            while !elementIds.insert(StateDb.key(id)).inserted {
                id = base + "~" + String(k)
                k += 1
            }
            return id
        }
        var nodes: [StateNode] = []
        nodes.reserveCapacity(outs.count)
        for o in outs {
            let name = stable(o.id)
            let prefix = o.isGroup && o.shape == .composite ? "cluster:" : "node:"
            // Labels as drawn: `<br>` is a line break (Markdown is read when the scene is drawn).
            let label = o.label.isEmpty ? "" : MermaidLexing.breakLines(o.label[0])
            var descriptions: [String] = []
            if o.labelArray && o.label.count > 1 {
                for k in 1..<o.label.count { descriptions.append(MermaidLexing.breakLines(o.label[k])) }
            }
            var mermaidClasses: [String] = []
            for c in StateStrings.split(o.cssClasses, ch(" ")) where !c.isEmpty { mermaidClasses.append(c) }
            var classes: [String] = []
            for c in mermaidClasses where !StateStrings.startsWith(c, "statediagram-") { classes.append(c) }
            nodes.append(
                StateNode(
                    id: o.id, elementId: unique(prefix + name), shape: o.shape, label: label, descriptions: descriptions, parent: o.parentId,
                    isGroup: o.isGroup, direction: o.dir.map { direction($0) }, notePosition: o.position, noteFor: o.noteFor, classes: classes,
                    styles: o.cssStyles, colorIndex: o.colorIndex, range: ctx.range(o.start, o.end), mermaidClasses: mermaidClasses
                )
            )
        }
        var pairCounts: [[UInt16]: Int] = [:] // lookup only, never iterated
        var modelEdges: [StateEdge] = []
        modelEdges.reserveCapacity(edges.count)
        for e in edges {
            let pair = stable(e.from) + "->" + stable(e.to)
            let k = pairCounts[StateDb.key(pair)] ?? 0
            pairCounts[StateDb.key(pair)] = k + 1
            let label = e.label.map { MermaidLexing.breakLines($0) }
            modelEdges.append(
                StateEdge(elementId: unique("edge:" + pair + "#" + String(k)), id: e.id, from: e.from, to: e.to, label: label, isNote: e.isNote, range: ctx.range(e.start, e.end))
            )
        }
        var defs: [StateClassDef] = []
        for name in classDefNames {
            guard let d = classDefs[StateDb.key(name)] else { continue }
            defs.append(StateClassDef(id: name, styles: d.0, textStyles: d.1))
        }
        return StateModel(
            direction: direction(last ?? "TB"), nodes: nodes, edges: modelEdges, classDefs: defs, links: links, accTitle: accTitle,
            accDescr: accDescr, title: reader?.title, themeVariables: reader?.themeVariables() ?? [], markdownAutoWrap: reader?.markdownAutoWrap ?? true,
            declaredDirection: direction(first ?? "TB")
        )
    }
}

/// Mermaid's style text clean-ups, aware of entity codes (whose `;` Mermaid has encoded away).
enum StateStyles {
    /// Whether the `;` at `i` of `s` ends an entity code `#\w+;`.
    private static func entitySemicolon(_ s: [UInt16], _ i: Int) -> Bool {
        var j = i - 1
        while j >= 0 && CharClasses.isWord(s[j]) { j -= 1 }
        return j >= 0 && j < i - 1 && s[j] == ch("#")
    }

    /// `s.replace(/;/g, '')`.
    static func removeSemicolons(_ s: String) -> String {
        let u = StateStrings.units(s)
        if !u.contains(ch(";")) { return s }
        var out: [UInt16] = []
        out.reserveCapacity(u.count)
        for i in 0..<u.count {
            if u[i] == ch(";") && !entitySemicolon(u, i) { continue }
            out.append(u[i])
        }
        return utf16String(out)
    }

    /// `attrib.replace(/([^;]*);/, '$1')`: the first `;` removed.
    static func removeFirstSemicolon(_ s: String) -> String {
        let u = StateStrings.units(s)
        for i in 0..<u.count where u[i] == ch(";") && !entitySemicolon(u, i) {
            return utf16String(u[0..<i]) + utf16String(u[(i + 1)..<u.count])
        }
        return s
    }

    /// JavaScript's `String.replace` with a string pattern: the first occurrence only.
    static func replaceFirst(_ s: String, _ find: String, _ with: String) -> String {
        let u = StateStrings.units(s)
        let f = StateStrings.units(find)
        let i = StateStrings.indexOf(u, f)
        if i < 0 { return s }
        return utf16String(u[0..<i]) + with + utf16String(u[(i + f.count)..<u.count])
    }
}
