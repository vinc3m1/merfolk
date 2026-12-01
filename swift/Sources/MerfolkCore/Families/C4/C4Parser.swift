// The C4 diagram parser: internal. Port changes line by line to C4Parser.kt.
//
// After Mermaid 12.2.0's c4Diagram.jison grammar (diagrams/c4/parser/, MIT, Copyright (c) 2022
// mzhx.meng@gmail.com and Copyright (c) 2014 - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md),
// walked by hand: no recursion, a frame per open boundary. merfolk's changes: merfolk's diagnostics,
// statement spans, limits and lenient mode, and each statement applied to the database once it has
// parsed (C4Db.swift).
//
// The grammar's statements, as its rules accept them:
// - The header (`C4Context`, …) and a line break, then at least one statement, then the end.
// - A statement is an element, relationship, update or boundary (a diagram statement), or a title,
//   `accDescription`, `accTitle:` or `accDescr` (another statement). Two statements need a line break
//   between them, except that a diagram statement may follow another statement directly
//   (`accDescr {…}Person(…)`); line breaks are one token, so a blank line is one break.
// - A boundary is its keyword and arguments, then `{` and a line break, or a line break and `{` (and
//   perhaps a line break); then at least one diagram statement first, any statements after; then `}`.
// - Every keyword takes at least one argument in `( … )`.
// Quirks kept, because Mermaid has them: `title` and `accDescription` take the rest of the line up to
// `#` or `;` without trimming it; `accTitle` sets the title, not an accessibility title; any direction
// token is rejected (the database has no setDirection); `System_Boundary(b)` with one argument puts
// its `SYSTEM` where the label belongs (JavaScript's splice past the end).

final class C4Parser {
    private let ctx: ParseContext
    private let enc: ClassEntityText
    private let t: [UInt16]
    private var tokens = C4Tokens(types: [], starts: [], ends: [], aux: [])
    private var db = C4Db(nil)
    private var serial = 0
    private var c4Type = ""

    /// One frame per open boundary, the top level first; the database's boundary stack moves with it (`closeBoundary`).
    private var frames = [Frame(opener: 0, place: .startTop)]

    /// Where the innermost block is.
    private var place: Place {
        get { frames[frames.count - 1].place }
        set { frames[frames.count - 1].place = newValue }
    }

    private var elementIds: [String] = []
    private var boundaryIds: [String] = []
    private var usedIds = Set<[UInt16]>() // lookup only, never iterated
    private let heldFrom: Int

    init(_ ctx: ParseContext) {
        self.ctx = ctx
        enc = ClassEntityText(ctx.text)
        t = enc.text
        heldFrom = ctx.holdFrom(C4Parser.heldStart(ctx.text, ctx.virtualNewline))
    }

    func parse() -> ParseResult {
        let section = C4ConfigSection()
        let reader = ctx.readConfig(section)
        if ctx.stopped { return ctx.result(nil) }
        db = C4Db(section.wrapValue())
        boundaryIds.append("boundary:global")
        usedIds.insert(Array("boundary:global".utf16))
        tokens = C4Lexer(t).tokenize()
        var i = 0
        // `graphConfig: C4_* NEWLINE statements EOF`.
        if type(i) == C4Tok.header {
            c4Type = C4Tok.headers[tokens.aux[i]]
            let nl = i + 1
            if type(nl) == C4Tok.newline {
                ctx.addStatement(start(i), breakEnd(nl), .header, complete(nl))
                i = nl + 1
            } else {
                ctx.addStatement(start(i), end(i), .header, false)
                problem(nl, "Expected a line break after '\(c4Type)', found \(describe(nl))")
                if ctx.stopped { return ctx.result(nil) }
                i = nl
            }
        } else {
            if type(i) == C4Tok.direction {
                directionProblem(i)
            } else {
                problem(i, "Expected 'C4Context', 'C4Container', 'C4Component', 'C4Dynamic' or 'C4Deployment', found \(describe(i))")
            }
            if ctx.stopped { return ctx.result(nil) }
            i = skip(i, i)
        }
        while !ctx.stopped {
            if !ctx.step(start(i)) { break }
            let ty = type(i)
            if ty == C4Tok.end {
                if ctx.mode == .strict { problem(i, "Expected the end of the input") }
                break
            }
            if ty == C4Tok.eof {
                if frames.count > 1 {
                    problem(i, "Expected '}' to close '\(keywordAt(frames[frames.count - 1].opener))', found the end of the input")
                    if ctx.stopped { break }
                    while frames.count > 1 { closeBoundary() }
                }
                if place == .startTop {
                    problem(i, "Expected a C4 statement, found the end of the input")
                    if ctx.stopped { break }
                }
                if type(i + 1) != C4Tok.end { problem(i + 1, "Expected the end of the input, found \(describe(i + 1))") }
                break
            }
            if ty == C4Tok.newline {
                if place == .afterOther || place == .afterDiagram {
                    place = place == .afterOther ? .afterOtherBreak : .afterDiagramBreak
                    i += 1
                    continue
                }
                problem(i, "Expected a C4 statement, found a line break")
                if ctx.stopped { break }
                i += 1
                continue
            }
            if ty == C4Tok.rbrace {
                if frames.count == 1 {
                    problem(i, "Unexpected '}': no boundary is open")
                    if ctx.stopped { break }
                    i = skip(i, i)
                    continue
                }
                if place == .startBody {
                    problem(i, "A boundary needs an element, a relationship or another boundary first, found '}'")
                    if ctx.stopped { break }
                }
                closeBoundary()
                place = .afterDiagram
                let after = i + 1
                span(i, after, .end)
                i = after
                continue
            }
            let isOther = isOtherToken(ty)
            if !isOther && ty != C4Tok.keyword {
                switch ty {
                case C4Tok.direction: directionProblem(i)
                case C4Tok.header: problem(i, "'\(C4Tok.headers[tokens.aux[i]])' may only start the diagram")
                default: problem(i, "Expected a C4 statement, found \(describe(i))")
                }
                if ctx.stopped { break }
                i = skip(i, i)
                continue
            }
            // Where the statement may stand.
            if place == .startBody && isOther {
                problem(i, "A boundary needs an element, a relationship or another boundary first, found \(describe(i))")
                if ctx.stopped { break }
            } else if place == .afterDiagram || (place == .afterOther && isOther) {
                problem(i, "Expected a line break before \(describe(i))")
                if ctx.stopped { break }
            }
            let after = isOther ? otherStatement(i) : diagramStatement(i)
            if after < 0 {
                if ctx.stopped { break }
                i = skip(i, -after - 1)
                continue
            }
            i = after
        }
        if ctx.stopped && ctx.rejected { return ctx.result(nil) }
        return ctx.result(.c4(model(section, reader)))
    }

    private func model(_ section: C4ConfigSection, _ reader: ConfigReader?) -> C4Model {
        var elements: [C4Element] = []
        for k in db.shapes.indices where k < elementIds.count { elements.append(C4Element(elementIds[k], db.shapes[k].fields(), db.shapes[k].range)) }
        var boundaries: [C4Boundary] = []
        for k in db.boundaries.indices where k < boundaryIds.count {
            boundaries.append(C4Boundary(boundaryIds[k], db.boundaries[k].fields(), db.boundaries[k].range))
        }
        var rels: [C4Rel] = []
        for k in db.rels.indices { rels.append(C4Rel("rel:" + String(k), db.rels[k].fields(), db.rels[k].range)) }
        return C4Model(
            c4Type, elements, boundaries, rels, title: db.title, accDescr: db.accDescr, shapeInRow: db.shapeInRow,
            boundaryInRow: db.boundaryInRow, settings: section.settings(), frontmatterTitle: reader?.title,
            themeVariables: reader?.themeVariables() ?? []
        )
    }

    // MARK: Tokens

    private func type(_ i: Int) -> Int { i >= 0 && i < tokens.size ? tokens.types[i] : C4Tok.end }

    private func aux(_ i: Int) -> Int { i >= 0 && i < tokens.size ? tokens.aux[i] : 0 }

    private func start(_ i: Int) -> Int { i >= 0 && i < tokens.size ? enc.start(tokens.starts[i]) : ctx.text.count }

    private func end(_ i: Int) -> Int { i >= 0 && i < tokens.size ? enc.end(tokens.starts[i], tokens.ends[i]) : ctx.text.count }

    /// Token `i`'s text as Mermaid's database sees it (placeholders and all).
    private func raw(_ i: Int) -> [UInt16] {
        if i < 0 || i >= tokens.size { return [] }
        let s = tokens.starts[i]
        let e = tokens.ends[i]
        return s <= e && e <= t.count ? Array(t[s..<e]) : []
    }

    /// Token `i`'s text from UTF-16 unit `from`, entity placeholders turned back.
    private func decoded(_ i: Int, from: Int = 0) -> String {
        let r = raw(i)
        return utf16String(ClassEntityText.decode(from <= r.count ? Array(r[from...]) : []))
    }

    /// Token `i`'s text trimmed, entity placeholders turned back.
    private func trimmed(_ i: Int) -> String { utf16String(ClassEntityText.decode(Array(MermaidLexing.jsTrim(utf16String(raw(i))).utf16))) }

    private func isOtherToken(_ ty: Int) -> Bool {
        ty == C4Tok.title || ty == C4Tok.accDescription || ty == C4Tok.accTitle || ty == C4Tok.accDescr || ty == C4Tok.accDescrMultilineValue
    }

    private func keywordAt(_ i: Int) -> String { type(i) == C4Tok.keyword ? C4Tok.keywords[aux(i)].word : "?" }

    private func describe(_ i: Int) -> String {
        switch type(i) {
        case C4Tok.newline: return "a line break"
        case C4Tok.eof, C4Tok.end: return "the end of the input"
        case C4Tok.eofInStruct: return "the end of the input"
        case C4Tok.error: return "'" + unrecognized(i) + "'"
        case C4Tok.lbrace: return "'{'"
        case C4Tok.rbrace: return "'}'"
        case C4Tok.keyword: return "'" + C4Tok.keywords[aux(i)].word + "'"
        case C4Tok.header: return "'" + C4Tok.headers[aux(i)] + "'"
        case C4Tok.title: return "'title'"
        case C4Tok.accDescription: return "'accDescription'"
        case C4Tok.accTitle: return "'accTitle'"
        case C4Tok.accDescr, C4Tok.accDescrMultilineValue: return "'accDescr'"
        case C4Tok.direction: return "a direction"
        default: return "'" + ctx.quote(ClassEntityText.decode(Array(MermaidLexing.jsTrim(utf16String(raw(i))).utf16))) + "'"
        }
    }

    /// The character no rule reads at error token `i` (a surrogate pair whole).
    private func unrecognizedUnits(_ i: Int) -> [UInt16] {
        let s = start(i)
        let text = ctx.text
        if s < 0 || s >= text.count { return [] }
        let e = UTF16.isLeadSurrogate(text[s]) && s + 1 < text.count && UTF16.isTrailSurrogate(text[s + 1]) ? s + 2 : s + 1
        return Array(text[s..<e])
    }

    private func unrecognized(_ i: Int) -> String { utf16String(unrecognizedUnits(i)) }

    /// Whether the line break of NEWLINE token `i` is in the source, and nothing after it could still join the statement.
    private func complete(_ i: Int) -> Bool {
        // A `}` after a statement on its line ends it too.
        if type(i) == C4Tok.rbrace { return !(heldFrom >= 0 && start(i) >= heldFrom) }
        if type(i) != C4Tok.newline { return false }
        let b = firstBreak(i)
        return b < ctx.virtualNewline && !(heldFrom >= 0 && b >= heldFrom)
    }

    /// The first line break in NEWLINE token `i`, in `ctx`'s text.
    private func firstBreak(_ i: Int) -> Int {
        var k = start(i)
        let e = end(i)
        while k < e && ctx.char(k) != ch("\n") { k += 1 }
        return k
    }

    /// Where a statement ending at separator token `i` ends: after its line break, else where the token starts.
    private func breakEnd(_ i: Int) -> Int {
        if type(i) != C4Tok.newline { return min(start(i), ctx.virtualNewline) }
        let b = firstBreak(i)
        return b < ctx.virtualNewline ? b + 1 : min(start(i), ctx.virtualNewline)
    }

    /// A statement span from token `first` to its separator, token `after` (a line break makes it complete).
    private func span(_ first: Int, _ after: Int, _ kind: StatementKind) {
        let s = start(first)
        let e = max(s, breakEnd(after))
        ctx.addStatement(s, e, kind, complete(after))
    }

    // MARK: Problems

    /// Reports what is wrong at token `i`: a lexical error, the end of the input, or `message`.
    private func problem(_ i: Int, _ message: String) {
        let ty = type(i)
        if ty == C4Tok.error {
            let s = start(i)
            ctx.problem(.unrecognizedText, "Unrecognized text '\(unrecognized(i))'", s, s + unrecognizedUnits(i).count)
            return
        }
        if ty == C4Tok.end || i >= tokens.size {
            ctx.problem(.unexpectedToken, message, ctx.virtualNewline, ctx.virtualNewline)
            return
        }
        ctx.problem(.unexpectedToken, message, start(i), max(start(i), min(end(i), ctx.virtualNewline)))
    }

    private func directionProblem(_ i: Int) {
        ctx.problem(
            C4Family.directionStatement,
            "A C4 diagram has no direction: Mermaid's C4 grammar reads 'direction' here and then fails",
            start(i), max(start(i), min(end(i), ctx.virtualNewline))
        )
    }

    private func fail(_ at: Int, _ message: String) -> Int {
        problem(at, message)
        return -(at + 1)
    }

    /// Lenient mode's skip over a statement that failed at token `at` and started at token `first`:
    /// through the next line break (or to the end). Records the statement as skipped; what follows
    /// stands as it would after the line break.
    private func skip(_ first: Int, _ at: Int) -> Int {
        var k = max(at, first)
        while type(k) != C4Tok.newline && type(k) != C4Tok.eof && type(k) != C4Tok.end { k += 1 }
        let s = start(first)
        ctx.addStatement(s, max(s, breakEnd(k)), .skipped, complete(k))
        if place != .startTop && place != .startBody { place = .afterDiagramBreak }
        return type(k) == C4Tok.newline ? k + 1 : k
    }

    // MARK: Statements

    /// A title or accessibility statement at token `i`: the token after it, or `-(k + 1)` for the token `k` it failed at.
    private func otherStatement(_ i: Int) -> Int {
        let ty = type(i)
        var k = i + 1
        switch ty {
        case C4Tok.title: db.title = decoded(i, from: 6)
        case C4Tok.accDescription: db.accDescr = MermaidLexing.accDescription(decoded(i, from: 15))
        case C4Tok.accTitle, C4Tok.accDescr:
            // The lexer always follows them with their value; at the end of the input it is empty and Jison's end follows.
            let value = trimmed(k)
            if type(k + 1) == C4Tok.end {
                return fail(k + 1, "Expected a value after '\(ty == C4Tok.accTitle ? "accTitle" : "accDescr"):' on the same line, found the end of the input")
            }
            if ty == C4Tok.accTitle { db.title = value } else { db.accDescr = MermaidLexing.accDescription(value) }
            k += 1
        default:
            if i < tokens.size && tokens.ends[i] >= t.count {
                ctx.problem(.unterminated, "An accessibility description is not closed with '}'", accDescrKeyword(start(i)), ctx.virtualNewline)
                return -(i + 2)
            }
            db.accDescr = MermaidLexing.accDescription(trimmed(i))
        }
        let kind: StatementKind = ty == C4Tok.title ? .title : .accessibility
        span(i, k, kind)
        place = .afterOther
        return k
    }

    /// Where the `accDescr` keyword before a multi-line value at `valueStart` starts.
    private func accDescrKeyword(_ valueStart: Int) -> Int {
        var k = valueStart - 1
        while k >= 0 && ctx.char(k) != ch("{") { k -= 1 }
        k -= 1
        while k >= 0 && CharClasses.isJsSpace(ctx.char(k)) { k -= 1 }
        return max(0, k - 7)
    }

    /// An element, relationship, update or boundary at keyword token `i`: the token after it, or a failure.
    private func diagramStatement(_ i: Int) -> Int {
        let kw = C4Tok.keywords[aux(i)]
        var args: [C4Value] = []
        var k = i + 1
        while C4Tok.isAttribute(type(k)) {
            switch type(k) {
            case C4Tok.str: args.append(C4Value.str(trimmed(k)))
            case C4Tok.attributeEmpty: args.append(C4Value.str(""))
            default:
                if type(k + 1) != C4Tok.strValue {
                    return fail(k + 1, "Expected a value in quotes after '$" + ctx.quote(Array(trimmed(k).utf16)) + "=', found \(valueFound(k + 1))")
                }
                serial += 1
                args.append(C4Value(.object, trimmed(k + 1), trimmed(k), 0.0, serial))
                k += 1
            }
            k += 1
        }
        if args.isEmpty {
            if type(k) == C4Tok.eofInStruct || type(k) == C4Tok.end { return fail(k, "Expected '(' and the arguments of '\(kw.word)', found the end of the input") }
            return fail(k, "Expected the arguments of '\(kw.word)' in '( … )', found \(describe(k))")
        }
        if type(k) == C4Tok.end {
            ctx.problem(.unterminated, "The arguments of '\(kw.word)' are not closed with ')'", start(i), ctx.virtualNewline)
            return -(k + 1)
        }
        let range = ctx.range(start(i), max(start(i), min(start(k), ctx.virtualNewline)))
        if C4Tok.opensBoundary(aux(i)) { return boundaryStart(i, k, kw, args, range) }
        // The separator after it: a line break, `}`, the end; nothing else.
        let ty = type(k)
        if ty != C4Tok.newline && ty != C4Tok.rbrace && ty != C4Tok.eof {
            return fail(k, "Expected a line break after '\(kw.word)( … )', found \(describe(k))")
        }
        if !apply(kw, args, range, i, k) { return -(k + 1) }
        span(i, k, statementKind(kw.action))
        place = .afterDiagram
        return k
    }

    private func valueFound(_ k: Int) -> String {
        switch type(k) {
        case C4Tok.end: return "the end of the input"
        case C4Tok.error: return "'" + unrecognized(k) + "'"
        default: return describe(k)
        }
    }

    private func statementKind(_ action: Int) -> StatementKind {
        switch action {
        case C4Tok.rel, C4Tok.relIndex: return .graph
        case C4Tok.updateElementStyle, C4Tok.updateRelStyle: return .style
        case C4Tok.updateLayoutConfig: return .setting
        default: return .declaration
        }
    }

    /// `boundaryStartStatement`: after the arguments at token `k0`, `{` and a line break, or a line break,
    /// `{` and perhaps another. The boundary opens; the token after it starts the body.
    private func boundaryStart(_ i: Int, _ k0: Int, _ kw: C4Tok.Keyword, _ args: [C4Value], _ range: SourceRange) -> Int {
        let last: Int // the separator token the statement's span ends at
        if type(k0) == C4Tok.lbrace {
            if type(k0 + 1) != C4Tok.newline { return fail(k0 + 1, "Expected a line break after '{', found \(describe(k0 + 1))") }
            last = k0 + 1
        } else if type(k0) == C4Tok.newline {
            if type(k0 + 1) != C4Tok.lbrace { return fail(k0 + 1, "Expected '{' after '\(kw.word)( … )', found \(describe(k0 + 1))") }
            last = type(k0 + 2) == C4Tok.newline ? k0 + 2 : k0 + 1
        } else {
            return fail(k0, "Expected '{' after '\(kw.word)( … )', found \(describe(k0))")
        }
        if ctx.overLimit(frames.count - 1, ctx.limits.maxSubgraphDepth, .subgraphsTooDeep, "nested boundaries", start(i), start(last)) { return -(last + 1) }
        if !apply(kw, args, range, i, k0) { return -(last + 1) }
        if type(last) == C4Tok.lbrace {
            // `{` with the body on its line: the statement is the keyword through the `{`.
            ctx.addStatement(start(i), max(start(i), end(last)), .subgraph, !(heldFrom >= 0 && end(last) > heldFrom))
        } else {
            span(i, last, .subgraph)
        }
        // The database opened the boundary in `apply`; its frame opens here.
        place = .afterDiagram
        frames.append(Frame(opener: i, place: .startBody))
        return last + 1
    }

    /// The innermost boundary closes: its frame, and the database's boundary with it.
    private func closeBoundary() {
        db.close()
        frames.removeLast()
    }

    /// The grammar's action for keyword `kw` with `args`; false after a limit stopped the parse.
    private func apply(_ kw: C4Tok.Keyword, _ args: [C4Value], _ range: SourceRange, _ i: Int, _ k: Int) -> Bool {
        switch kw.action {
        case C4Tok.personOrSystem, C4Tok.container, C4Tok.component:
            let alias = args[0]
            let isNew = !db.hasShape(alias)
            if isNew && ctx.overLimit(db.shapes.count + db.boundaries.count - 1, ctx.limits.maxNodes, .tooManyNodes, "elements", start(i), start(k)) {
                return false
            }
            if kw.action == C4Tok.personOrSystem { db.addPersonOrSystem(kw.kind, args, range) } else { db.addContainer(kw.kind, args, range) }
            if isNew { elementIds.append(newId("element:", alias, db.shapes.count - 1)) }
        case C4Tok.boundary, C4Tok.containerBoundary, C4Tok.node:
            let alias = args[0]
            let isNew = !db.hasBoundary(alias)
            if isNew && ctx.overLimit(db.boundaries.count - 1, ctx.limits.maxSubgraphs, .tooManySubgraphs, "boundaries", start(i), start(k)) {
                return false
            }
            if isNew && ctx.overLimit(db.shapes.count + db.boundaries.count - 1, ctx.limits.maxNodes, .tooManyNodes, "elements", start(i), start(k)) {
                return false
            }
            if kw.action == C4Tok.node {
                db.addDeploymentNode(kw.kind, args, range)
            } else {
                // `$2.splice(2, 0, kind)`: past the end of a shorter list it goes last.
                var spliced = args
                if !kw.kind.isEmpty { spliced.insert(C4Value.str(kw.kind), at: min(2, spliced.count)) }
                db.addBoundary(kw.action == C4Tok.containerBoundary ? "container" : "system", spliced, range)
            }
            if isNew { boundaryIds.append(newId("boundary:", alias, db.boundaries.count - 1)) }
        case C4Tok.rel, C4Tok.relIndex:
            let list = kw.action == C4Tok.relIndex ? Array(args[min(1, args.count)...]) : args
            let adds = list.count >= 3 && !db.hasRel(list[0], list[1])
            if adds && ctx.overLimit(db.rels.count, ctx.limits.maxEdges, .tooManyEdges, "relationships", start(i), start(k)) { return false }
            db.addRel(kw.kind, list, range)
        case C4Tok.updateElementStyle: db.updateElementStyle(args)
        case C4Tok.updateRelStyle: db.updateRelStyle(args)
        default: db.updateLayoutConfig(args)
        }
        return true
    }

    /// `prefix` and `alias` when it is a string no other element has taken, else `prefix`, `#` and `index`.
    private func newId(_ prefix: String, _ alias: C4Value, _ index: Int) -> String {
        let named = prefix + alias.text
        let id = alias.form == .string && !usedIds.contains(Array(named.utf16)) ? named : prefix + "#" + String(index)
        usedIds.insert(Array(id.utf16))
        return id
    }

    /// What came last in a block, and whether a line break followed it: a diagram statement may
    /// follow another statement directly, any other statement needs the break.
    private enum Place {
        /// Nothing yet at the top level.
        case startTop

        /// A boundary's body has just opened: a diagram statement must come first.
        case startBody

        /// A title or accessibility statement.
        case afterOther

        /// A title or accessibility statement and a line break.
        case afterOtherBreak

        /// A diagram statement (an element, relationship, update or boundary).
        case afterDiagram

        /// A diagram statement and a line break, or a skipped statement and its line.
        case afterDiagramBreak
    }

    /// A block being read: the top level, or the boundary keyword token `opener` opened.
    private struct Frame {
        let opener: Int
        var place: Place
    }

    private static let heldWords = ["acctitle", "accdescr", "title", "accdescription"]

    /// Where `text` before `end` ends with something later text may still join across a line break:
    /// `accTitle` or `accDescr` and white space (perhaps with their `:` or `{`), or a bare `title` or
    /// `accDescription` (their `\s` may be the line break, and the value the next line). -1 when not.
    static func heldStart(_ text: [UInt16], _ end: Int) -> Int {
        let limit = min(end, text.count)
        var q = limit - 1
        while q >= 0 && CharClasses.isJsSpace(text[q]) { q -= 1 }
        if q < 0 { return -1 }
        var r = q
        let punct = text[r] == ch(":") || text[r] == ch("{")
        if punct {
            r -= 1
            while r >= 0 && CharClasses.isJsSpace(text[r]) { r -= 1 }
        }
        if r < 0 { return -1 }
        for w in heldWords {
            if punct && (w == "title" || w == "accdescription") { continue }
            let wu = Array(w.utf16)
            let s = r - wu.count + 1
            if s < 0 { continue }
            var ok = true
            for k in 0..<wu.count {
                let c = text[s + k]
                if c != wu[k] && !(c >= ch("A") && c <= ch("Z") && c + 32 == wu[k]) { ok = false }
            }
            if ok && (s == 0 || !CharClasses.isWord(text[s - 1])) { return s }
        }
        return -1
    }
}
