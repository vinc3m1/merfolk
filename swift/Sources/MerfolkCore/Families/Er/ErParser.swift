// The entity relationship diagram parser: internal. Port changes line by line to ErParser.kt.
//
// After obsidianmd/pele@3a2f075 (1.13.0), src/diagrams/er/parser.ts and db.ts, which reproduce
// Mermaid 12.2.0's erDiagram.jison grammar and ErDB (diagrams/er/erDb.ts) as a hand-written parser
// with an explicit stack of subgraphs. Copyright (c) 2026 kepano. MIT License; the full notice is in
// THIRD_PARTY_NOTICES.md. merfolk's changes: merfolk's diagnostics, statement spans, limits and
// lenient mode, and each statement applied to the database only once it has parsed.
//
// Grammar quirks kept, because Mermaid's database has them:
// - Statements need no separator: `A B` is two entities, and `title Some text` (the grammar's `title`
//   rule has no lexer rule) is the entities `title`, `Some` and `text`.
// - Inside a subgraph, the members are what each statement hands up: entity names, a nested
//   subgraph's id, but also the accessibility text and the keywords `classDef`, `class` and `style`
//   as written.
// - A relationship adds both its entities, even one whose name is a subgraph's id (the relationship
//   then links the subgraph).

final class ErParser {
    private let ctx: ParseContext
    private let text: [UInt16]
    private var tokens = ErTokens(types: [], starts: [], ends: [], size: 0)

    // The database, as ErDB keeps it.
    private var entityNames: [String] = []
    private var entityAlias: [String?] = []
    private var entityAttributes: [[ErAttribute]] = []
    private var entityClasses: [[String]] = []
    private var entityStyles: [[String]] = []
    private var entityRanges: [SourceRange] = []
    private var entityIndex: [[UInt16]: Int] = [:] // lookup only, never iterated (UTF-16 keys: Swift's String equality is canonical, Kotlin's is not)
    private var relationships: [ErRelationship] = []
    private var pairCount: [[UInt16]: Int] = [:] // lookup only, never iterated
    private var relationshipIds: Set<[UInt16]> = [] // lookup only, never iterated (UTF-16, as entityIndex)
    private var classDefIds: [String] = []
    private var classDefStyles: [[String]] = []
    private var classDefTextStyles: [[String]] = []
    private var classDefIndex: [[UInt16]: Int] = [:] // lookup only, never iterated
    private var subgraphs: [SubgraphBuilder] = []
    private var subgraphLookup: [[UInt16]: Int] = [:] // lookup only, never iterated
    // The nesting subgraphs make by listing each other: each name a subgraph took and the subgraph
    // that took it (its parent: ErDB's getData puts a member in the first subgraph that lists it), and
    // each subgraph's height, the most subgraphs on a chain down from it (1 for one with none inside).
    private var claimer: [[UInt16]: [UInt16]] = [:] // lookup only, never iterated
    private var height: [[UInt16]: Int] = [:] // lookup only, never iterated
    private var attributeCount = 0
    private var direction = FlowDirection.tb
    private var accTitle: String?
    private var accDescr: String?

    /// What a statement hands up to its subgraph: a name or text, or a `direction`.
    private enum Item {
        case text(String)
        case dir(FlowDirection)
    }

    /// An open subgraph: what Mermaid's grammar hands to addSubGraph when its `end` comes.
    private final class Frame {
        let id: String
        let title: String
        let start: Int
        let headerEnd: Int
        /// Each statement's value.
        var list: [Item] = []

        init(_ id: String, _ title: String, _ start: Int, _ headerEnd: Int) {
            self.id = id
            self.title = title
            self.start = start
            self.headerEnd = headerEnd
        }
    }

    private final class SubgraphBuilder {
        let id: String
        let title: String
        let members: [String]
        let direction: FlowDirection?
        let range: SourceRange
        var classes: [String] = []
        var styles: [String] = []

        init(_ id: String, _ title: String, _ members: [String], _ direction: FlowDirection?, _ range: SourceRange) {
            self.id = id
            self.title = title
            self.members = members
            self.direction = direction
            self.range = range
        }
    }

    private var frames: [Frame] = []

    // The last `\n` of the source (not the appended one): a statement is complete when one comes after it.
    private let lastNewline: Int

    // A line that the next text may still turn into one token: Mermaid's `.*direction\s+(TB|BT|RL|LR)`,
    // `accTitle\s*:` and `accDescr\s*[:{]` match across line breaks (`\s` takes `\n`). The statements
    // ending on it, from `heldStart` to `heldEnd`, stay incomplete; `heldEnd` is -1 for none.
    private let heldStart: Int
    private let heldEnd: Int

    // Whether the token being parsed is inside an attribute block, for lenient mode's skip.
    private var inBlock = false

    // A problem already said that the input ended inside something (a block, a description).
    private var endReported = false

    init(_ ctx: ParseContext) {
        self.ctx = ctx
        text = ctx.text
        var k = ctx.virtualNewline - 1
        while k >= 0 && ctx.char(k) != ch("\n") { k -= 1 }
        lastNewline = k
        let held = ctx.heldWordEnd()
        heldEnd = held
        var h = held - 1
        while h >= 0 && ctx.char(h) != ch("\n") { h -= 1 }
        heldStart = h + 1
    }

    /// Whether a statement whose content ends at `contentEnd` ends on the held line.
    private func held(_ contentEnd: Int) -> Bool { heldEnd >= 0 && contentEnd > heldStart && contentEnd <= heldEnd }

    func parse() -> ParseResult {
        let section = ErConfigSection()
        let reader = ctx.readConfig(section)
        if ctx.stopped { return ctx.result(nil) }
        let lexer = ErLexer(text)
        tokens = lexer.tokenize()
        if lexer.fault { ctx.fault = true }
        var i = 0
        if type(0) == ErTok.erDiagram {
            statement(0, 1, .header)
            i = 1
        } else {
            // Mermaid's detector takes `erDiagramX`; its lexer does not.
            problem(0, ErTok.erDiagram, "Expected 'erDiagram', found \(describe(0))")
            if ctx.stopped { return ctx.result(nil) }
            i = skip(0, 0)
        }
        // Tokens the work budget has been charged for: one unit per token passed, plus one per loop step.
        var charged = 0
        while !ctx.stopped {
            if !ctx.step(start(i), max(0, i - charged) + 1) { break }
            charged = max(charged, i)
            let t = type(i)
            if t == ErTok.newline {
                i += 1
                continue
            }
            if t == ErTok.eof || t == ErTok.end {
                if t == ErTok.end {
                    // The input ended in the style state (white space took the last line break): no EOF token.
                    if !endReported { problem(i, -1, "Expected a line break, found the end of the input") }
                }
                closeAll()
                break
            }
            inBlock = false
            let next = statementAt(i)
            if next < 0 {
                if ctx.stopped { break }
                i = skip(i, -next - 1)
            } else {
                i = next
            }
            if ctx.faulted { break }
        }
        if ctx.stopped && ctx.rejected { return ctx.result(nil) }
        return ctx.result(.er(model(reader, section)))
    }

    // MARK: - Tokens

    private func type(_ i: Int) -> Int { i >= 0 && i < tokens.size ? tokens.types.checked(i, or: ErTok.end, fault: &ctx.fault) : ErTok.end }

    private func start(_ i: Int) -> Int { i >= 0 && i < tokens.size ? tokens.starts.checked(i, or: 0, fault: &ctx.fault) : text.count }

    private func end(_ i: Int) -> Int { i >= 0 && i < tokens.size ? tokens.ends.checked(i, or: 0, fault: &ctx.fault) : text.count }

    private func units(_ s: Int, _ e: Int) -> [UInt16] { text.checkedSlice(s, e, fault: &ctx.fault) }

    private func tokenText(_ i: Int) -> String { utf16String(units(start(i), end(i))) }

    /// A quoted token's text without its quotes (Mermaid's `replace(/"/g, '')`: only the two are quotes).
    private func unquoted(_ i: Int) -> String {
        let s = start(i)
        let e = end(i)
        return e - s >= 2 ? utf16String(units(s + 1, e - 1)) : ""
    }

    private func isChar(_ i: Int, _ c: UInt16) -> Bool { type(i) == ErTok.char && end(i) == start(i) + 1 && ctx.char(start(i)) == c }

    /// What a token is called in a message.
    private func describe(_ i: Int) -> String {
        switch type(i) {
        case ErTok.newline: return "a line break"
        case ErTok.eof, ErTok.end: return "the end of the input"
        case ErTok.endKw: return "'" + utf16String(units(start(i), min(end(i), start(i) + 3))) + "'"
        default: return "'" + ctx.quote(units(start(i), end(i))) + "'"
        }
    }

    // MARK: - Problems

    /// Reports what is wrong at token `i`, where `expected` (a token type, or -1) was wanted: an
    /// unclosed quote, a character no rule reads, a keyword where a name goes, or `message`.
    private func problem(_ i: Int, _ expected: Int, _ message: String) {
        let t = type(i)
        if isChar(i, ch("\"")) {
            ctx.problem(.unterminated, "A quoted text is not closed with '\"'", start(i), end(i))
        } else if t == ErTok.error || (t == ErTok.char && !(inBlock && (isChar(i, ch("?")) || isChar(i, ch(","))))) {
            ctx.problem(.unrecognizedText, "Unrecognized text \(describe(i))", start(i), end(i))
        } else if expected == ErParser.name && isKeyword(t) {
            ctx.problem(.unexpectedToken, "\(describe(i)) is a keyword and cannot be an entity name", start(i), keywordEnd(i))
        } else {
            ctx.problem(.unexpectedToken, message, start(i), keywordEnd(i))
        }
    }

    /// The end of token `i` for a range: `end` without the white space its rule takes.
    private func keywordEnd(_ i: Int) -> Int { type(i) == ErTok.endKw ? min(end(i), start(i) + 3) : end(i) }

    private func isKeyword(_ t: Int) -> Bool {
        ErTok.isCardinality(t) || t == ErTok.identifying || t == ErTok.nonIdentifying || t == ErTok.endKw
            || t == ErTok.subgraph || t == ErTok.classDef || t == ErTok.classKw || t == ErTok.style || t == ErTok.erDiagram
    }

    /// Lenient mode's skip over a statement that failed at token `at` and started at `first`: to the
    /// end of the attribute block it failed in, else through the next line break (blocks skipped
    /// whole), stopping before an `end` or the end of the input. Records the statement as skipped.
    private func skip(_ first: Int, _ at: Int) -> Int {
        var k = at
        // A statement the end of the input cut short is not over: more text may mend it.
        var cutShort = type(at) == ErTok.end || type(at) == ErTok.eof
        if inBlock {
            while type(k) != ErTok.blockStop && type(k) != ErTok.end { k += 1 }
            if type(k) == ErTok.blockStop { k += 1 } else { cutShort = true }
        } else if k == first && type(k) == ErTok.endKw {
            // A stray `end` took the line break with it.
            k += 1
        } else {
            var depth = 0
            while true {
                let t = type(k)
                if t == ErTok.end || t == ErTok.eof {
                    // The lexer ended inside something (no EOF token): the statement runs to the end.
                    if t == ErTok.end { cutShort = true }
                    break
                }
                if depth == 0 && t == ErTok.endKw && k > first { break }
                if depth == 0 && t == ErTok.newline { break }
                if isChar(k, ch("\"")) { cutShort = true }
                if t == ErTok.blockStart { depth += 1 }
                if t == ErTok.blockStop && depth > 0 { depth -= 1 }
                k += 1
            }
        }
        inBlock = false
        let last = k > first ? k : first + 1
        statement(first, last, .skipped, !cutShort)
        return last
    }

    /// Records the statement of tokens `first` until `last` (exclusive): through the line break after
    /// it when that is next, and complete when the source has a line break after it (statements need
    /// no separator, so the last one on a line is not known to be over until the line ends). `complete`
    /// false keeps it incomplete regardless.
    private func statement(_ first: Int, _ last: Int, _ kind: StatementKind, _ complete: Bool = true) {
        let s = start(first)
        let contentEnd = keywordEnd(last - 1)
        var e = contentEnd
        if type(last) == ErTok.newline && start(last) < ctx.virtualNewline { e = start(last) + 1 }
        ctx.addStatement(s, max(s, e), kind, complete && contentEnd <= lastNewline && !held(contentEnd))
    }

    // MARK: - Statements

    /// Parses the statement at token `i`. Returns the token after it; or, when it fails, `-(k + 1)`
    /// for the token `k` it failed at, after reporting the problem.
    private func statementAt(_ i: Int) -> Int {
        let t = type(i)
        switch t {
        case ErTok.endKw:
            return closeSubgraph(i)
        case ErTok.subgraph:
            return openSubgraph(i)
        case ErTok.accTitle:
            if type(i + 1) != ErTok.accTitleValue { return fail(i + 1, -1, "Expected an accessibility title, found \(describe(i + 1))") }
            let value = MermaidLexing.accTitle(MermaidLexing.jsTrim(tokenText(i + 1)))
            accTitle = value
            hand(.text(value))
            statement(i, i + 2, .accessibility)
            return i + 2
        case ErTok.accDescr:
            if type(i + 1) != ErTok.accDescrValue { return fail(i + 1, -1, "Expected an accessibility description, found \(describe(i + 1))") }
            let value = MermaidLexing.jsTrim(tokenText(i + 1))
            accDescr = MermaidLexing.accDescription(value)
            hand(.text(value))
            statement(i, i + 2, .accessibility)
            return i + 2
        case ErTok.accDescrMultilineValue:
            let keyword = accDescrStart(start(i))
            if end(i) >= text.count {
                // `accDescr {` with no `}`: Mermaid's lexer runs to the end and the grammar never sees EOF.
                ctx.problem(.unterminated, "An accessibility description is not closed with '}'", keyword, keyword + 8)
                endReported = true
                return -(i + 1)
            }
            let value = MermaidLexing.jsTrim(tokenText(i))
            accDescr = MermaidLexing.accDescription(value)
            hand(.text(value))
            // The span starts at `accDescr`, before the token (the rule that opens the block makes none).
            var close = end(i)
            if close < text.count && ctx.char(close) == ch("}") { close += 1 }
            let e = type(i + 1) == ErTok.newline && start(i + 1) < ctx.virtualNewline ? start(i + 1) + 1 : close
            ctx.addStatement(keyword, e, .accessibility, close <= lastNewline && !held(close))
            return i + 1
        case ErTok.directionTb, ErTok.directionBt, ErTok.directionRl, ErTok.directionLr:
            let d = ErParser.directions.checked(t - ErTok.directionTb, or: .tb, fault: &ctx.fault)
            if let frame = frames.last { frame.list.append(.dir(d)) } else { direction = d }
            statement(i, i + 1, .direction)
            return i + 1
        case ErTok.classDef, ErTok.style:
            return styleStatement(i)
        case ErTok.classKw:
            return classStatement(i)
        default:
            if !ErTok.isName(t) {
                let inside = frames.isEmpty ? "" : ", 'end'"
                return fail(i, ErParser.name, "Expected an entity, a relationship or a statement\(inside), found \(describe(i))")
            }
            return entityStatement(i)
        }
    }

    /// Where the `accDescr` keyword of the block whose value starts at `valueStart` starts.
    private func accDescrStart(_ valueStart: Int) -> Int {
        var s = valueStart - 1
        while s > 0 && ctx.char(s) != ch("{") { s -= 1 }
        s -= 1
        while s > 0 && CharClasses.isJsSpace(ctx.char(s)) { s -= 1 }
        return max(0, s - 7)
    }

    /// Reports the problem at token `k` and returns the failure value for `statementAt`.
    private func fail(_ k: Int, _ expected: Int, _ message: String) -> Int {
        problem(k, expected, message)
        return -(k + 1)
    }

    /// Hands `value` up to the open subgraph, as the grammar's `document` collects statement values.
    private func hand(_ value: Item) {
        frames.last?.list.append(value)
    }

    /// An entity name at `i` (quotes removed from a quoted one), or nil.
    private func nameAt(_ i: Int) -> String? {
        let t = type(i)
        if !ErTok.isName(t) { return nil }
        return t == ErTok.entityName ? unquoted(i) : tokenText(i)
    }

    /// `idList`: names separated by commas, from `i`. Returns the token after it; `out` gets the names.
    private func idList(_ i: Int, _ out: inout [String], _ what: String) -> Int {
        var k = i
        while true {
            let t = type(k)
            if t != ErTok.unicodeText && t != ErTok.styleText { return fail(k, -1, "Expected \(what), found \(describe(k))") }
            out.append(tokenText(k))
            k += 1
            if type(k) != ErTok.comma { return k }
            k += 1
        }
    }

    private func isStyleComponent(_ t: Int) -> Bool { t == ErTok.styleText || t == ErTok.num || t == ErTok.colon || t == ErTok.brkt }

    /// `classDef ids styles` and `style ids styles`, then `;` or a line break.
    private func styleStatement(_ i: Int) -> Int {
        let isClassDef = type(i) == ErTok.classDef
        var ids: [String] = []
        var k = idList(i + 1, &ids, isClassDef ? "a class name" : "an entity name")
        if k < 0 { return k }
        var styles: [String] = []
        var styleStarts: [Int] = []
        var styleEnds: [Int] = []
        while true {
            if !isStyleComponent(type(k)) { return styleFail(i, k) }
            let s = start(k)
            var b = ""
            while isStyleComponent(type(k)) {
                b += tokenText(k)
                k += 1
            }
            styles.append(b)
            styleStarts.append(s)
            styleEnds.append(end(k - 1))
            if type(k) != ErTok.comma { break }
            k += 1
        }
        let sep = type(k)
        if sep != ErTok.semi && sep != ErTok.newline && sep != ErTok.eof {
            return styleFail(i, k)
        }
        for n in styles.indices {
            guard let why = ElementStyles.problem(styles[n]) else { continue }
            ctx.warning(.invalidStyleValue, why, styleStarts.checked(n, or: 0, fault: &ctx.fault), styleEnds.checked(n, or: 0, fault: &ctx.fault))
        }
        if isClassDef { addClass(ids, styles) } else { addCssStyles(ids, styles) }
        hand(.text(tokenText(i)))
        return separated(i, k, .style)
    }

    /// Records the statement from token `i` whose separator (`;`, a line break or EOF) is token `k`,
    /// and returns the token after it. It is complete when the source holds the separator; EOF is left
    /// for the loop.
    private func separated(_ i: Int, _ k: Int, _ kind: StatementKind) -> Int {
        let s = start(i)
        switch type(k) {
        case ErTok.semi:
            ctx.addStatement(s, end(k), kind, !held(end(k)))
            return k + 1
        case ErTok.newline:
            let real = start(k) < ctx.virtualNewline
            ctx.addStatement(s, real ? start(k) + 1 : end(k - 1), kind, real && !held(end(k - 1)))
            return k + 1
        default:
            statement(i, k, kind)
            return k
        }
    }

    /// The first line break inside the style statement at token `i`, before token `k`: white space
    /// before a line break takes the break with it in Mermaid's style lexer, so the statement goes on
    /// into the next line. -1 when there is none.
    private func joinedBreak(_ i: Int, _ k: Int) -> Int {
        let to = min(start(k), text.count)
        var q = start(i)
        while q < to {
            if ctx.char(q) == ch("\n") { return q }
            q += 1
        }
        return -1
    }

    /// The problem of the style statement at `i` at token `k`: why the styles stop there.
    private func styleFail(_ i: Int, _ k: Int) -> Int {
        let br = joinedBreak(i, k)
        if br < 0 {
            let t = type(k)
            if t == ErTok.semi || t == ErTok.newline || t == ErTok.eof || t == ErTok.comma || t == ErTok.end {
                return fail(k, -1, "Expected a style such as 'fill:#f9f', found \(describe(k))")
            }
            return fail(k, -1, "Expected a line break or ';' after the styles, found \(describe(k))")
        }
        var ws = br
        while ws > 0 && ctx.char(ws - 1) != ch("\n") && CharClasses.isJsSpace(ctx.char(ws - 1)) { ws -= 1 }
        let code: DiagnosticCode = type(k) == ErTok.error ? .unrecognizedText : .unexpectedToken
        let message = "White space at the end of a '\(tokenText(i))' line joins the next line to it, which Mermaid then rejects; remove it"
        ctx.problem(code, message, ws, br)
        return -(k + 1)
    }

    /// `class ids classes`.
    private func classStatement(_ i: Int) -> Int {
        var ids: [String] = []
        var k = idList(i + 1, &ids, "an entity name")
        if k < 0 { return k }
        var names: [String] = []
        k = idList(k, &names, "a class name")
        if k < 0 { return k }
        setClass(ids, names)
        hand(.text(tokenText(i)))
        statement(i, k, .style)
        return k
    }

    /// The parts of an attribute block, from its `{` at `i`; the token after its `}`, or a failure.
    private func attributeBlock(_ i: Int, _ out: inout [ErAttribute]) -> Int {
        inBlock = true
        var k = i + 1
        if type(k) == ErTok.blockStop {
            inBlock = false
            return k + 1
        }
        while true {
            if type(k) == ErTok.end {
                ctx.problem(.unterminated, "An attribute block is not closed with '}'", start(i), end(i))
                endReported = true
                return -(k + 1)
            }
            if type(k) != ErTok.attributeWord { return fail(k, -1, "Expected an attribute type, found \(describe(k))") }
            var attrType = tokenText(k)
            k += 1
            if isChar(k, ch("?")) {
                attrType += "?"
                k += 1
            }
            if type(k) == ErTok.end {
                ctx.problem(.unterminated, "An attribute block is not closed with '}'", start(i), end(i))
                endReported = true
                return -(k + 1)
            }
            if type(k) != ErTok.attributeWord { return fail(k, -1, "Expected an attribute name after the type, found \(describe(k))") }
            let name = tokenText(k)
            k += 1
            var keys: [String] = []
            if type(k) == ErTok.attributeKey {
                keys.append(tokenText(k))
                k += 1
                while isChar(k, ch(",")) {
                    k += 1
                    if type(k) != ErTok.attributeKey { return fail(k, -1, "Expected a key (PK, FK or UK) after ',', found \(describe(k))") }
                    keys.append(tokenText(k))
                    k += 1
                }
            }
            var comment = ""
            if type(k) == ErTok.comment {
                comment = unquoted(k)
                k += 1
            }
            out.append(ErAttribute(attrType, name, keys, comment))
            if type(k) == ErTok.blockStop {
                inBlock = false
                return k + 1
            }
            if ctx.faulted { return -(k + 1) }
        }
    }

    /// An entity, its alias, classes and attributes, or a relationship.
    private func entityStatement(_ i: Int) -> Int {
        guard let a = nameAt(i) else { return fail(i, ErParser.name, "Expected an entity name, found \(describe(i))") }
        var k = i + 1
        if type(k) == ErTok.sqs {
            guard let alias = nameAt(k + 1) else { return fail(k + 1, ErParser.name, "Expected an alias after '[', found \(describe(k + 1))") }
            k += 2
            if type(k) != ErTok.sqe { return fail(k, -1, "Expected ']' after the alias, found \(describe(k))") }
            k += 1
            var classes: [String] = []
            if type(k) == ErTok.styleSeparator {
                k = idList(k + 1, &classes, "a class name after ':::'")
                if k < 0 { return k }
            }
            var attributes: [ErAttribute]?
            if type(k) == ErTok.blockStart {
                var list: [ErAttribute] = []
                k = attributeBlock(k, &list)
                if k < 0 { return k }
                attributes = list
            }
            if !fits(a, nil, attributes?.count ?? 0, false, i, k) { return -(k + 1) }
            addEntity(a, alias, i)
            if let attributes { addAttributes(a, attributes) }
            if !classes.isEmpty { setClass([a], classes) }
            hand(.text(a))
            statement(i, k, .declaration)
            return k
        }
        var classes: [String] = []
        if type(k) == ErTok.styleSeparator {
            k = idList(k + 1, &classes, "a class name after ':::'")
            if k < 0 { return k }
        }
        if ErTok.isCardinality(type(k)) {
            let cardB = cardinality(type(k))
            k += 1
            let rel = type(k)
            if rel != ErTok.identifying && rel != ErTok.nonIdentifying {
                return fail(k, -1, "Expected '--' or '..' after the cardinality, found \(describe(k))")
            }
            k += 1
            if !ErTok.isCardinality(type(k)) { return fail(k, -1, "Expected a cardinality such as '|{' or 'o{', found \(describe(k))") }
            let cardA = cardinality(type(k))
            k += 1
            let bAt = k
            guard let b = nameAt(k) else { return fail(k, ErParser.name, "Expected an entity name after the relationship, found \(describe(k))") }
            k += 1
            var classesB: [String] = []
            if type(k) == ErTok.styleSeparator {
                k = idList(k + 1, &classesB, "a class name after ':::'")
                if k < 0 { return k }
            }
            if type(k) != ErTok.colon { return fail(k, -1, "Expected ':' and a label after the relationship, found \(describe(k))") }
            k += 1
            let rt = type(k)
            if rt != ErTok.word && rt != ErTok.entityName && rt != ErTok.unicodeText {
                return fail(k, -1, "Expected a relationship label after ':', found \(describe(k))")
            }
            let role = rt == ErTok.unicodeText ? tokenText(k) : unquoted(k)
            k += 1
            if !fits(a, b, 0, true, i, k) { return -(k + 1) }
            addEntity(a, nil, i)
            addEntity(b, nil, bAt)
            addRelationship(a, role, b, cardA, cardB, rel == ErTok.identifying, i, k)
            if !classes.isEmpty { setClass([a], classes) }
            if !classesB.isEmpty { setClass([b], classesB) }
            hand(.text(a))
            hand(.text(b))
            statement(i, k, .graph)
            return k
        }
        var attributes: [ErAttribute]?
        if type(k) == ErTok.blockStart {
            var list: [ErAttribute] = []
            k = attributeBlock(k, &list)
            if k < 0 { return k }
            attributes = list
        }
        if !fits(a, nil, attributes?.count ?? 0, false, i, k) { return -(k + 1) }
        addEntity(a, nil, i)
        if let attributes { addAttributes(a, attributes) }
        if !classes.isEmpty { setClass([a], classes) }
        hand(.text(a))
        statement(i, k, .declaration)
        return k
    }

    private func cardinality(_ t: Int) -> ErCardinality {
        switch t {
        case ErTok.zeroOrOne: return .zeroOrOne
        case ErTok.zeroOrMore: return .zeroOrMore
        case ErTok.oneOrMore: return .oneOrMore
        case ErTok.onlyOne: return .onlyOne
        default: return .mdParent
        }
    }

    /// Whether a statement adding the entities `a` and `b` (nil for none), `attributes` attributes and
    /// (with `relationship`) a relationship fits the limits; if not, the limit error over tokens
    /// `first` until `last`.
    private func fits(_ a: String, _ b: String?, _ attributes: Int, _ relationship: Bool, _ first: Int, _ last: Int) -> Bool {
        let s = start(first)
        let e = end(last - 1)
        var added = 0
        if entityIndex[Array(a.utf16)] == nil { added += 1 }
        if let b, Array(b.utf16) != Array(a.utf16), entityIndex[Array(b.utf16)] == nil { added += 1 }
        if added > 0 && ctx.overLimit(entityNames.count + added - 1, ctx.limits.maxNodes, .tooManyNodes, "entities", s, e) { return false }
        if relationship && ctx.overLimit(relationships.count, ctx.limits.maxEdges, .tooManyEdges, "relationships", s, e) { return false }
        if attributes > 0 && ctx.overLimit(attributeCount + attributes - 1, ctx.limits.maxMembers, .tooManyMembers, "attributes", s, e) { return false }
        return true
    }

    // MARK: - Subgraphs

    private func openSubgraph(_ i: Int) -> Int {
        guard let id = nameAt(i + 1) else { return fail(i + 1, ErParser.name, "Expected a subgraph id after 'subgraph', found \(describe(i + 1))") }
        var k = i + 2
        var title = id
        if type(k) == ErTok.sqs {
            k += 1
            guard let first = nameAt(k) else { return fail(k, ErParser.name, "Expected a subgraph title after '[', found \(describe(k))") }
            var b = first
            k += 1
            while let more = nameAt(k) {
                b += " " + more
                k += 1
            }
            if type(k) != ErTok.sqe { return fail(k, -1, "Expected ']' after the subgraph title, found \(describe(k))") }
            k += 1
            title = b
        }
        let sep = type(k)
        if sep != ErTok.newline && sep != ErTok.eof {
            return fail(k, -1, "Expected a line break after the subgraph header, found \(describe(k))")
        }
        if frames.count + 1 > ctx.limits.maxSubgraphDepth {
            let message = "Subgraph '\(ctx.quote(Array(MermaidLexing.jsTrim(id).utf16)))' would be nested more than \(ctx.limits.maxSubgraphDepth) deep"
            ctx.fatal(.subgraphsTooDeep, message, start(i), end(k - 1), ctx.mode == .strict)
            return -(k + 1)
        }
        frames.append(Frame(id, title, start(i), end(k - 1)))
        return separated(i, k, .subgraph)
    }

    private func closeSubgraph(_ i: Int) -> Int {
        guard let frame = frames.last else { return fail(i, -1, "'end' closes no subgraph") }
        if ctx.overLimit(subgraphs.count, ctx.limits.maxSubgraphs, .tooManySubgraphs, "subgraphs", frame.start, frame.headerEnd) {
            return -(i + 1)
        }
        let id = MermaidLexing.jsTrim(frame.id)
        let members = membersOf(frame)
        if nestingWith(id, members) > ctx.limits.maxSubgraphDepth {
            let message = "Subgraph '\(ctx.quote(Array(id.utf16)))' would be nested more than \(ctx.limits.maxSubgraphDepth) deep"
            ctx.fatal(.subgraphsTooDeep, message, frame.start, frame.headerEnd, ctx.mode == .strict)
            return -(i + 1)
        }
        frames.removeLast()
        addSubGraph(frame, id, members, ctx.range(frame.start, keywordEnd(i)))
        hand(.text(id))
        statement(i, i + 1, .end)
        return i + 1
    }

    /// At the end of the input: each subgraph still open is not closed (an error in strict mode).
    private func closeAll() {
        while let frame = frames.last, !ctx.stopped {
            frames.removeLast()
            ctx.problem(.unterminated, "A subgraph is not closed with 'end'", frame.start, frame.headerEnd)
        }
    }

    // MARK: - The database (ErDB)

    private func addEntity(_ name: String, _ alias: String?, _ at: Int) {
        let key = Array(name.utf16)
        if let k = entityIndex[key] {
            if entityAlias.checked(k, or: nil, fault: &ctx.fault) == nil, let alias {
                entityAlias.checkedSet(k, alias, fault: &ctx.fault)
            }
            return
        }
        entityIndex[key] = entityNames.count
        entityNames.append(name)
        entityAlias.append(alias)
        entityAttributes.append([])
        entityClasses.append([])
        entityStyles.append([])
        entityRanges.append(ctx.range(start(at), end(at)))
    }

    private func addAttributes(_ name: String, _ attributes: [ErAttribute]) {
        guard let k = entityIndex[Array(name.utf16)], k >= 0, k < entityAttributes.count else { return }
        entityAttributes[k].append(contentsOf: attributes)
        attributeCount += attributes.count
    }

    private func addRelationship(
        _ a: String, _ role: String, _ b: String, _ cardA: ErCardinality, _ cardB: ErCardinality, _ identifying: Bool, _ first: Int, _ last: Int
    ) {
        let pair = Array(a.utf16) + [0] + Array(b.utf16)
        // Names may begin or end with '-', so two pairs can join to the same text ("A-" and "B", "A"
        // and "-B"): raise n past the ids earlier relationships have, so each id is unique.
        var n = pairCount[pair] ?? 0
        var id = "edge:" + a + "--" + b + "#" + String(n)
        while relationshipIds.contains(Array(id.utf16)) {
            n += 1
            id = "edge:" + a + "--" + b + "#" + String(n)
        }
        pairCount[pair] = n + 1
        relationshipIds.insert(Array(id.utf16))
        relationships.append(ErRelationship(id, a, b, role, cardA, cardB, identifying, ctx.range(start(first), end(last - 1))))
    }

    /// One unit per item `ids` store: `count` each for the entity and the subgraph an id names. Ids may
    /// repeat, and each stores every item again (ids × items, as Mermaid does), so the statement's items
    /// are charged before any is stored: one past the budget stops before it builds anything. Then each
    /// id is a unit and a check as it stores its items (`chargeId`). False once the work budget stops the
    /// parse.
    private func chargeItems(_ ids: [String], _ count: Int) -> Bool {
        var items = 0
        for id in ids {
            let key = Array(id.utf16)
            if entityIndex[key] != nil { items += count }
            if subgraphLookup[key] != nil { items += count }
        }
        return !ctx.rejected && ctx.charge(items)
    }

    /// One unit for an id about to store its items, a check; false once the work budget stops the parse.
    private func chargeId() -> Bool { !ctx.rejected && ctx.charge(1) }

    private func addCssStyles(_ ids: [String], _ styles: [String]) {
        if !chargeItems(ids, styles.count) { return }
        for id in ids {
            let key = Array(id.utf16)
            if !chargeId() { return }
            if let k = entityIndex[key], k >= 0, k < entityStyles.count { entityStyles[k].append(contentsOf: styles) }
            if let s = subgraphLookup[key], s >= 0, s < subgraphs.count { subgraphs[s].styles.append(contentsOf: styles) }
        }
    }

    /// addClass: the text styles made once for all the ids; one unit per declaration stored, charged before
    /// any is (ids × declarations), and one per id, a check as it stores them.
    private func addClass(_ ids: [String], _ styles: [String]) {
        var textStyles: [String] = []
        for s in styles {
            let u = Array(s.utf16)
            if MermaidSource.indexOf(u, "color", 0) >= 0 {
                let at = MermaidSource.indexOf(u, "fill", 0)
                textStyles.append(at < 0 ? s : utf16String(u.checkedSlice(0, at, fault: &ctx.fault)) + "bgFill" + utf16String(u.checkedSlice(at + 4, u.count, fault: &ctx.fault)))
            }
        }
        if ctx.rejected || !ctx.charge(ids.count * (styles.count + textStyles.count)) { return }
        for id in ids {
            if !chargeId() { return }
            let key = Array(id.utf16)
            var k = classDefIndex[key] ?? -1
            if k < 0 {
                k = classDefIds.count
                classDefIndex[key] = k
                classDefIds.append(id)
                classDefStyles.append([])
                classDefTextStyles.append([])
            }
            guard k < classDefStyles.count && k < classDefTextStyles.count else {
                ctx.fault = true
                return
            }
            classDefTextStyles[k].append(contentsOf: textStyles)
            classDefStyles[k].append(contentsOf: styles)
        }
    }

    private func setClass(_ ids: [String], _ classNames: [String]) {
        if !chargeItems(ids, classNames.count) { return }
        for id in ids {
            let key = Array(id.utf16)
            if !chargeId() { return }
            if let k = entityIndex[key], k >= 0, k < entityClasses.count { entityClasses[k].append(contentsOf: classNames) }
            if let s = subgraphLookup[key], s >= 0, s < subgraphs.count { subgraphs[s].classes.append(contentsOf: classNames) }
        }
    }

    /// ErDB's addSubGraph's members: without duplicates, directions or names an earlier subgraph has.
    private func membersOf(_ frame: Frame) -> [String] {
        var seen = Set<[UInt16]>() // lookup only, never iterated
        var members: [String] = []
        for item in frame.list {
            guard case .text(let s) = item else { continue }
            let trimmed = MermaidLexing.jsTrim(s)
            if trimmed.isEmpty || !seen.insert(Array(trimmed.utf16)).inserted { continue }
            if claimer[Array(s.utf16)] == nil { members.append(s) }
        }
        return members
    }

    /// How deep subgraph `id` would nest subgraphs once it takes `members`: `id`'s own chain of
    /// subgraphs up, each counted once, or a member's height added to the chain above it. That bounds
    /// the scene's nesting, which only leaves links out (`SceneEr` breaks a ring of subgraphs that take
    /// each other wherever it comes to it). Where `id` takes the top of its own chain, closing a ring,
    /// the count may take some of the ring's subgraphs twice, which only makes the limit stricter for
    /// rings, which Mermaid does not lay out either. Earlier `end`s kept every chain within the depth
    /// limit, so this takes at most that many steps.
    private func nestingWith(_ id: String, _ members: [String]) -> Int {
        let key = Array(id.utf16)
        var taken = Set<[UInt16]>() // lookup only, never iterated
        for m in members { taken.insert(Array(m.utf16)) }
        // `id`'s chain up as it will be: a member on it leads back to `id`, closing a ring.
        var position: [[UInt16]: Int] = [:] // lookup only, never iterated
        var up = 0
        var at: [UInt16]? = key
        while let a = at, position[a] == nil {
            up += 1
            position[a] = up
            if up > ctx.limits.maxSubgraphDepth { return up }
            at = taken.contains(a) ? key : claimer[a]
        }
        var deepest = up
        for m in members {
            let mk = Array(m.utf16)
            guard let below = height[mk] else { continue }
            // A member on the chain: from below it the chain comes round to the subgraphs before it.
            let p = position[mk]
            let depth = below + (p.map { $0 - 1 } ?? up)
            if depth > deepest { deepest = depth }
        }
        return deepest
    }

    /// ErDB's addSubGraph, with `members` from `membersOf`; also the heights of `id` and the subgraphs above it.
    private func addSubGraph(_ frame: Frame, _ id: String, _ members: [String], _ range: SourceRange) {
        let key = Array(id.utf16)
        var dir: FlowDirection?
        for item in frame.list {
            if case .dir(let d) = item { dir = d }
        }
        var h = height[key] ?? 1
        for m in members {
            let mk = Array(m.utf16)
            claimer[mk] = key
            if mk != key, let below = height[mk], below + 1 > h { h = below + 1 }
        }
        height[key] = h
        // Up the chain while a height grows, once round a ring at most.
        var seen = Set<[UInt16]>() // lookup only, never iterated
        seen.insert(key)
        var child = key
        var p = claimer[key]
        while let q = p, seen.insert(q).inserted {
            let grown = (height[child] ?? 1) + 1
            if (height[q] ?? 1) >= grown { break }
            height[q] = grown
            child = q
            p = claimer[q]
        }
        subgraphLookup[key] = subgraphs.count
        subgraphs.append(SubgraphBuilder(id, MermaidLexing.jsTrim(frame.title), members, dir, range))
    }

    private func model(_ reader: ConfigReader?, _ section: ErConfigSection) -> ErModel {
        var entities: [ErEntity] = []
        entities.reserveCapacity(entityNames.count)
        for k in entityNames.indices {
            let name = entityNames[k]
            entities.append(
                ErEntity(
                    name, "node:" + name, entityAlias.checked(k, or: nil, fault: &ctx.fault), entityAttributes.checked(k, or: [], fault: &ctx.fault),
                    entityClasses.checked(k, or: [], fault: &ctx.fault), entityStyles.checked(k, or: [], fault: &ctx.fault),
                    entityRanges.checked(k, or: SourceRange(start: 0, end: 0, startLine: 1, startColumn: 1, endLine: 1, endColumn: 1), fault: &ctx.fault)
                )
            )
        }
        var subs: [ErSubgraph] = []
        for s in subgraphs { subs.append(ErSubgraph(s.id, "cluster:" + s.id, s.title, s.members, s.direction, s.classes, s.styles, s.range)) }
        var defs: [FlowClassDef] = []
        for k in classDefIds.indices {
            defs.append(
                FlowClassDef(
                    id: classDefIds[k], styles: classDefStyles.checked(k, or: [], fault: &ctx.fault),
                    textStyles: classDefTextStyles.checked(k, or: [], fault: &ctx.fault)
                )
            )
        }
        return ErModel(
            direction, entities, relationships, subgraphs: subs, classDefs: defs, accTitle: accTitle, accDescr: accDescr,
            title: reader?.title, themeVariables: reader?.themeVariables() ?? [], settings: section.settings()
        )
    }

    /// `expected` for a place an entity name goes.
    private static let name = -2

    private static let directions: [FlowDirection] = [.tb, .bt, .rl, .lr]
}
