// The block diagram parser: internal. Port changes line by line to BlockParser.kt.
//
// After Mermaid 12.2.0's block.jison grammar and blockDB.ts (MIT, Copyright (c) 2014 - 2022 Knut
// Sveidqvist), with obsidianmd/pele@3a2f075's parser and database (src/diagrams/block/parser.ts and
// db.ts, MIT, Copyright (c) 2026 kepano) as a guide. See THIRD_PARTY_NOTICES.md. The grammar is read
// with a loop and a stack of open blocks (no recursion on the input's nesting); each statement makes
// the values Mermaid's grammar actions make, and at the end they go through populateBlockDatabase as
// Mermaid's setHierarchy runs it, with a stack in place of its recursion. merfolk's changes: merfolk's
// diagnostics, statement spans, limits and lenient mode. A statement that ends in a block is complete
// (for streaming) once the next token shows nothing extends it; any other once a real line break or
// the next token after white space follows.
//
// Quirks kept, because Mermaid's database has them:
// - Statements need no separator; a line break is white space.
// - In a chain `a --> b --> c` the grammar builds the second link on the first link's list, so only
//   `c`, a block with no id, and the link from no id to `c` are kept; `a:2 --> b` loses `a`'s width.
// - `block:a --> b` makes a composite with no id (Mermaid spreads a list into it).
// - A block declared again keeps its place: a later type other than `na` and a label replace the
//   first, anything else is dropped (a composite declared again keeps the first one's children).
// - `class a, b c` looks up ` b` (untrimmed), misses, and puts a new block `b` in the database in the
//   old one's place, which the hierarchy still holds; a block named by `class` before it is declared
//   is never drawn.
// - `style x …` for a block the database does not hold yet is Mermaid's TypeError: the source is
//   rejected (`MF1701`).
// - `space:n` puts the space block and n copies `<id>-0` … in the database; the copies are its cells.
//
// Ids and texts are kept as UTF-16 units, so they compare as Kotlin's strings do.

final class BlockParser {
    private let ctx: ParseContext
    private let enc: ClassEntityText
    private let t: [UInt16]
    private let lexer: BlockLexer
    private var tok = BlockToken(type: BlockTok.endInput, start: 0, end: 0, value: [])

    /// The end, in `t`, of the last token taken (before the white space its rule took after it).
    private var lastEnd = 0

    /// Index in `t` of the appended line break, which completes no statement.
    private let virtualNewline: Int

    /// One value of the grammar's statements, as Mermaid's actions make them (a block, an edge, a setting).
    private final class Item {
        let kind: Int
        var id: [UInt16]?
        var type: BlockType?
        var label: [UInt16]?
        var widthInColumns: Double?
        var columns: Double?
        var spaceCount: Double?
        var directions: [[UInt16]]?
        var classes: ClassList?
        var styles: [[UInt16]]?
        var colorIndex: Int?
        var generated = false
        var range = BlockParser.noRange

        /// A composite's statements, as the grammar's `document` gives them, before populate.
        var items: [Item]?

        /// What populate puts under this block.
        var children: [Item] = []

        // An edge's fields.
        var start: [UInt16]?
        var end: [UInt16]?
        var arrowStart = BlockArrow.open
        var arrowEnd = BlockArrow.none
        var thick = false
        var dotted = false

        /// A classDef's styles, an apply statement's class or styles.
        var text: [UInt16] = []

        init(_ kind: Int) { self.kind = kind }

        /// es-toolkit's shallow `clone`, for a space block's copies.
        func copyBlock() -> Item {
            let c = Item(kind)
            c.id = id
            c.type = type
            c.label = label
            c.widthInColumns = widthInColumns
            c.columns = columns
            c.spaceCount = spaceCount
            c.directions = directions
            c.classes = classes
            c.styles = styles
            c.colorIndex = colorIndex
            c.generated = generated
            c.range = range
            c.children = children
            return c
        }
    }

    /// A block's classes, shared by a space block's copies as JavaScript's shallow clone shares the array.
    private final class ClassList {
        var names: [[UInt16]] = []
    }

    /// An open `block` … `end` (its `opener`, `anonymous` for `block` alone), or the diagram itself.
    private final class Frame {
        let opener: Item?
        let anonymous: Bool
        var items: [Item] = []
        var count = 0

        init(_ opener: Item?, _ anonymous: Bool) {
            self.opener = opener
            self.anonymous = anonymous
        }
    }

    private var generatedCount = 0
    private var edgeCount = 0
    private var composites = 0
    private var seenIds = Set<[UInt16]?>() // lookup only, never iterated
    private var blockCount = 0

    init(_ ctx: ParseContext) {
        // Blocks on one line are separated by spaces (`a b`), so any later character may complete
        // one: every parse is held.
        ctx.held = true
        self.ctx = ctx
        enc = ClassEntityText(ctx.text)
        t = enc.text
        lexer = BlockLexer(t)
        var k = t.count - 1
        while k >= 0 && t[k] != ch("\n") { k -= 1 }
        virtualNewline = k >= 0 ? k : t.count
    }

    func parse() -> ParseResult {
        let section = BlockConfigSection()
        let reader = ctx.readConfig(section)
        if ctx.stopped { return ctx.result(nil) }
        advance()
        var frames: [Frame] = [Frame(nil, false)]
        if tok.type == BlockTok.key {
            let s = start(tok)
            let e = end(tok)
            let te = trimmedEnd(tok)
            advance()
            ctx.addStatement(s, e, .header, completeAt(te))
        } else {
            problemAt(tok, "Expected 'block-beta' or 'block', found \(describe(tok))")
            if ctx.stopped { return ctx.result(nil) }
            recover(tok.start, tok.start)
        }
        while !ctx.stopped {
            if !ctx.step(start(tok)) { break }
            guard let frame = frames.last else { break }
            let type = tok.type
            if type == BlockTok.eof || type == BlockTok.endInput {
                if type == BlockTok.endInput {
                    ctx.problem(.unterminated, "The input ends inside a statement", start(tok), start(tok))
                    if ctx.stopped { break }
                }
                while frames.count > 1 {
                    guard let open = frames.last?.opener else { break }
                    ctx.problemAt(.unterminated, "'block' is not closed with 'end' before the end of the input", open.range)
                    if ctx.stopped { break }
                    close(&frames)
                }
                if ctx.stopped { break }
                if (frames.first?.count ?? 0) == 0 { problemAt(tok, "Expected a block, found the end of the input") }
                break
            }
            if type == BlockTok.end {
                if frames.count == 1 {
                    problemAt(tok, "'end' does not close a block")
                    if ctx.stopped { break }
                    recover(tok.start, tok.start)
                    continue
                }
                if frame.count == 0 {
                    problemAt(tok, "Expected a block before 'end'")
                    if ctx.stopped { break }
                }
                let s = start(tok)
                let e = end(tok)
                let te = trimmedEnd(tok)
                advance()
                ctx.addStatement(s, e, .end, completeAt(te))
                close(&frames)
                continue
            }
            if type == BlockTok.idBlock || type == BlockTok.key {
                guard let opened = open(frames.count) else { break }
                frames.append(opened)
                frame.count += 1
                continue
            }
            let stmtStart = tok.start
            let items = statement(stmtStart)
            if ctx.stopped { break }
            guard let items else {
                recover(stmtStart, tok.start)
                continue
            }
            frame.items.append(contentsOf: items)
            frame.count += 1
        }
        if ctx.rejected { return ctx.result(nil) }
        let root = Item(BlockParser.block)
        root.id = Array("root".utf16)
        root.type = .composite
        root.columns = -1.0
        root.items = frames.first?.items ?? []
        guard let model = populate(root, reader, section) else { return ctx.result(nil) }
        return ctx.result(.block(model))
    }

    /// `block:id …` or `block` alone: the frame for its statements, or nil when parsing stops (a limit,
    /// or a strict-mode problem in the header). In lenient mode a header that does not parse is
    /// skipped, and the frame opens anyway, so its `end` still closes something.
    private func open(_ depth: Int) -> Frame? {
        let openStart = tok.start
        if depth > ctx.limits.maxSubgraphDepth {
            _ = ctx.overLimit(
                ctx.limits.maxSubgraphDepth, ctx.limits.maxSubgraphDepth, .subgraphsTooDeep, "nested blocks", start(tok), end(tok)
            )
            return nil
        }
        if ctx.overLimit(composites, ctx.limits.maxSubgraphs, .tooManySubgraphs, "composite blocks", start(tok), end(tok)) { return nil }
        composites += 1
        let opener: Item
        let anonymous = tok.type == BlockTok.key
        if anonymous {
            advance()
            if !countBlock(nil, true, openStart) { return nil }
            opener = Item(BlockParser.block)
        } else {
            advance()
            let header: [Item]?
            if tok.type == BlockTok.nodeId {
                header = nodeStatement(openStart)
            } else {
                problemAt(tok, "Expected the composite block's id after 'block:', found \(describe(tok))")
                header = nil
            }
            if ctx.stopped { return nil }
            if let header {
                // `{ ...$2, type: 'composite', children: $3 }`: a link list has no id or label to spread.
                opener = header.count == 1 ? (header.first ?? Item(BlockParser.block)) : Item(BlockParser.block)
            } else {
                recover(openStart, tok.start)
                opener = Item(BlockParser.block)
            }
        }
        opener.type = .composite
        opener.range = ctx.range(enc.start(openStart), enc.end(openStart, lastEnd))
        // `block:id` ends in a block, which a link on a later line may still take; `block` alone does not.
        let complete = anonymous ? completeAt(lastEnd) : settles(tok)
        ctx.addStatement(enc.start(openStart), enc.end(openStart, lastEnd), .subgraph, complete)
        return Frame(opener, anonymous)
    }

    /// Closes the innermost open block: the grammar's `blockStatement`, the composite with its statements.
    private func close(_ frames: inout [Frame]) {
        guard let inner = frames.popLast() else { return }
        guard let opener = inner.opener else { return }
        // Both forms call generateId (`id-block`'s result is unused); an anonymous block takes its id.
        generatedCount += 1
        if inner.anonymous {
            opener.id = Array("id-\(generatedCount)".utf16)
            opener.generated = true
            opener.label = []
        }
        opener.items = inner.items
        frames.last?.items.append(opener)
    }

    // MARK: Tokens

    private func advance() {
        lastEnd = trimmedEnd(tok)
        tok = lexer.next()
    }

    private func start(_ k: BlockToken) -> Int { enc.start(k.start) }

    private func end(_ k: BlockToken) -> Int { enc.end(k.start, trimmedEnd(k)) }

    /// A token's end without the white space its rule took after it (`end `, a link's spaces, `classDef `).
    private func trimmedEnd(_ k: BlockToken) -> Int {
        var e = k.end
        while e > k.start && e - 1 < t.count && CharClasses.isJsSpace(t[e - 1]) { e -= 1 }
        return e
    }

    /// Whether a real line break follows `e` (in `t`) before the next token: the statement ending there is complete.
    private func completeAfter(_ e: Int) -> Bool {
        var i = e
        while i >= 0 && i < t.count && CharClasses.isJsSpace(t[i]) {
            if t[i] == ch("\n") && i < virtualNewline { return true }
            i += 1
        }
        return false
    }

    /// Whether the statement whose last token ends at `e` (in `t`) is complete, `tok` being the token
    /// after it, for a statement that does not end in a block: a real line break follows, or the next
    /// token, past white space, is in the text (no token after white space extends such a statement).
    private func completeAt(_ e: Int) -> Bool {
        completeAfter(e) || (tok.start > e && tok.type != BlockTok.error && tok.type != BlockTok.eof && tok.type != BlockTok.endInput)
    }

    /// Whether `k`, the token after a statement that ends in a block, shows the statement is complete:
    /// any token but one that would extend the block (a link, a width, a shape or a block arrow) or one
    /// that more text may still turn into such a token (a character no rule reads yet, or the end of the
    /// text). Line breaks are white space, so a line break alone does not end such a statement (a link
    /// may follow on the next line), but the next block on the same line does.
    private func settles(_ k: BlockToken) -> Bool {
        switch k.type {
        case BlockTok.link, BlockTok.startLink, BlockTok.size, BlockTok.nodeDStart, BlockTok.blockArrowStart,
             BlockTok.error, BlockTok.eof, BlockTok.endInput:
            return false
        default:
            return true
        }
    }

    private func slice(_ s: Int, _ e: Int) -> [UInt16] { s >= 0 && s <= e && e <= t.count ? Array(t[s..<e]) : [] }

    private func describe(_ k: BlockToken) -> String {
        switch k.type {
        case BlockTok.eof, BlockTok.endInput: return "the end of the input"
        case BlockTok.error: return "'" + utf16String(ClassEntityText.decode(slice(k.start, min(k.start + 1, t.count)))) + "'"
        case BlockTok.str: return "the text \"" + ctx.quote(ClassEntityText.decode(k.value)) + "\""
        case BlockTok.mdStr: return "a Markdown text, which block diagrams do not take"
        case BlockTok.accTitle: return "'accTitle', which block diagrams do not take"
        case BlockTok.accDescr: return "'accDescr', which block diagrams do not take"
        case BlockTok.accDescrMultilineValue: return "an accessibility description, which block diagrams do not take"
        default:
            let text = MermaidLexing.jsTrim(slice(k.start, k.end))
            return text.isEmpty ? "a line break" : "'" + ctx.quote(ClassEntityText.decode(text)) + "'"
        }
    }

    /// A problem at token `k`: a character no rule reads is `MF1004`, a quoted text the input ends inside `MF1005`, anything else `MF1003`.
    private func problemAt(_ k: BlockToken, _ message: String) {
        let s = enc.start(k.start)
        if k.type == BlockTok.error {
            let stop = k.start < t.count ? k.start + 1 : k.start
            ctx.problem(.unrecognizedText, "Unrecognized text \(describe(k))", s, enc.end(k.start, stop))
        } else if k.type == BlockTok.str && k.end >= t.count {
            ctx.problem(.unterminated, "A quoted text is not closed with '\"'", s, enc.end(k.start, trimmedEnd(k)))
        } else {
            ctx.problem(.unexpectedToken, message, s, enc.end(k.start, trimmedEnd(k)))
        }
    }

    /// Lenient mode's recovery after a problem in the statement from `from` (in `t`) at `at`: the rest
    /// of the line of `at` is skipped (a SKIPPED span from `from`) and lexing starts again on the next
    /// line, in Mermaid's INITIAL state.
    private func recover(_ from: Int, _ at: Int) {
        var e = at < t.count ? MermaidLexing.lineEnd(t, at) : t.count
        if e < from { e = from }
        ctx.addStatement(enc.start(from), enc.end(from, e), .skipped, false)
        lexer.restart(e < t.count ? e + 1 : e)
        tok = lexer.next()
        lastEnd = e
    }

    // MARK: Statements

    private func statement(_ stmtStart: Int) -> [Item]? {
        switch tok.type {
        case BlockTok.nodeId:
            guard let items = nodeStatement(stmtStart) else { return nil }
            ctx.addStatement(enc.start(stmtStart), enc.end(stmtStart, lastEnd), .graph, settles(tok))
            return items
        case BlockTok.columns:
            let item = Item(BlockParser.columnsKind)
            let columns = parseInt(tok.value)
            item.columns = columns
            if columns == 0.0 {
                // calculateBlockPosition throws `Columns must be an integer !== 0.` when Mermaid draws it.
                ctx.warning(
                    BlockFamily.notDrawnByMermaid, "Mermaid cannot draw 'columns 0'; merfolk lays the blocks out as with 'columns auto'",
                    start(tok), end(tok)
                )
            }
            advance()
            span(stmtStart, .setting)
            return [item]
        case BlockTok.spaceBlock:
            let item = Item(BlockParser.block)
            generatedCount += 1
            item.id = Array("id-\(generatedCount)".utf16)
            item.generated = true
            item.type = .space
            item.label = []
            let count = parseInt(tok.value)
            item.spaceCount = count
            item.range = ctx.range(start(tok), end(tok))
            if Double(blockCount) + 1.0 + count > Double(ctx.limits.maxNodes) {
                ctx.fatal(.tooManyNodes, "More than \(ctx.limits.maxNodes) blocks", start(tok), end(tok), ctx.mode == .strict)
                return nil
            }
            // parity: count is digits the lexer read (or -1), checked against maxNodes above.
            blockCount += 1 + Int(count)
            advance()
            span(stmtStart, .declaration)
            return [item]
        case BlockTok.classDef:
            advance()
            if tok.type != BlockTok.classDefId {
                problemAt(tok, "Expected a class name and white space after 'classDef', found \(describe(tok))")
                return nil
            }
            let item = Item(BlockParser.classDefKind)
            item.id = MermaidLexing.jsTrim(tok.value)
            advance()
            if tok.type != BlockTok.classDefStyleOpts {
                problemAt(tok, "Expected styles after the class name, found \(describe(tok))")
                return nil
            }
            item.text = MermaidLexing.jsTrim(tok.value)
            advance()
            item.range = ctx.range(enc.start(stmtStart), enc.end(stmtStart, lastEnd))
            span(stmtStart, .style)
            return [item]
        case BlockTok.class, BlockTok.style:
            let isClass = tok.type == BlockTok.class
            let word = isClass ? "class" : "style"
            advance()
            if tok.type != (isClass ? BlockTok.classEntityIds : BlockTok.styleEntityIds) {
                problemAt(tok, "Expected block ids after '\(word)', found \(describe(tok))")
                return nil
            }
            let item = Item(isClass ? BlockParser.applyClass : BlockParser.applyStyles)
            item.id = MermaidLexing.jsTrim(tok.value)
            advance()
            if tok.type != (isClass ? BlockTok.styleClass : BlockTok.styleDefinitionData) {
                problemAt(tok, "Expected \(isClass ? "a class name" : "styles") after the ids, found \(describe(tok))")
                return nil
            }
            item.text = MermaidLexing.jsTrim(tok.value)
            advance()
            item.range = ctx.range(enc.start(stmtStart), enc.end(stmtStart, lastEnd))
            span(stmtStart, .style)
            return [item]
        default:
            problemAt(tok, "Expected a block, found \(describe(tok))")
            return nil
        }
    }

    private func span(_ stmtStart: Int, _ kind: StatementKind) {
        ctx.addStatement(enc.start(stmtStart), enc.end(stmtStart, lastEnd), kind, completeAt(lastEnd))
    }

    /// One `node`: NODE_ID and an optional shape with its label.
    private struct Node {
        let id: [UInt16]
        let label: [UInt16]?
        let typeStr: String
        let directions: [[UInt16]]?
        let start: Int
        let end: Int
    }

    /// `node` at a NODE_ID token; nil after a problem in its shape.
    private func node() -> Node? {
        let id = ClassEntityText.decode(tok.value)
        let s = tok.start
        advance()
        if tok.type == BlockTok.nodeDStart {
            let open = tok.value
            advance()
            if tok.type != BlockTok.str {
                problemAt(tok, "Expected a quoted label after '\(utf16String(open))', found \(describe(tok))")
                return nil
            }
            let label = ClassEntityText.decode(tok.value)
            advance()
            if tok.type != BlockTok.nodeDEnd {
                problemAt(tok, "Expected a closing bracket right after the label, found \(describe(tok))")
                return nil
            }
            let typeStr = utf16String(open + tok.value)
            advance()
            return Node(id: id, label: label, typeStr: typeStr, directions: nil, start: s, end: lastEnd)
        }
        if tok.type == BlockTok.blockArrowStart {
            advance()
            if tok.type != BlockTok.str {
                problemAt(tok, "Expected a quoted label after '<[', found \(describe(tok))")
                return nil
            }
            let label = ClassEntityText.decode(tok.value)
            advance()
            if tok.type != BlockTok.dir {
                problemAt(tok, "Expected ']>(' and a direction (right, left, up, down, x or y), found \(describe(tok))")
                return nil
            }
            var dirs: [[UInt16]] = []
            while tok.type == BlockTok.dir {
                dirs.append(tok.value)
                advance()
            }
            if tok.type != BlockTok.blockArrowEnd {
                problemAt(tok, "Expected ')' after the directions, found \(describe(tok))")
                return nil
            }
            advance()
            return Node(id: id, label: label, typeStr: "<[]>", directions: dirs, start: s, end: lastEnd)
        }
        return Node(id: id, label: nil, typeStr: "", directions: nil, start: s, end: lastEnd)
    }

    /// `nodeStatement` at a NODE_ID: a node with an optional `:n` width, then links and nodes. The
    /// value Mermaid's grammar makes: one block, or a list of block, edge, block. Nil after a problem.
    private func nodeStatement(_ stmtStart: Int) -> [Item]? {
        guard let first = node() else { return nil }
        if !countBlock(first.id, false, first.start) { return nil }
        var single: Item? = blockOf(first)
        var triple: [Item]?
        if tok.type == BlockTok.size {
            single?.widthInColumns = parseInt(tok.value)
            advance()
        } else {
            single?.widthInColumns = 1.0
        }
        while tok.type == BlockTok.link || tok.type == BlockTok.startLink {
            let linkStart = tok.start
            let edgeType: [UInt16]
            var label: [UInt16] = []
            if tok.type == BlockTok.link {
                edgeType = tok.value
                advance()
            } else {
                advance()
                if tok.type != BlockTok.linkLabel {
                    problemAt(tok, "Expected a quoted label after the link, found \(describe(tok))")
                    return nil
                }
                advance()
                if tok.type != BlockTok.str {
                    problemAt(tok, "Expected the link's label, found \(describe(tok))")
                    return nil
                }
                label = ClassEntityText.decode(tok.value)
                advance()
                if tok.type != BlockTok.link {
                    problemAt(tok, "Expected the rest of the link after its label, found \(describe(tok))")
                    return nil
                }
                edgeType = tok.value
                advance()
            }
            if tok.type != BlockTok.nodeId {
                problemAt(tok, "Expected a block after the link, found \(describe(tok))")
                return nil
            }
            guard let to = node() else { return nil }
            if !countBlock(to.id, false, to.start) { return nil }
            if ctx.overLimit(edgeCount, ctx.limits.maxEdges, .tooManyEdges, "edges", enc.start(linkStart), enc.end(linkStart, lastEnd)) {
                return nil
            }
            edgeCount += 1
            // `{id: $1.id, label: $1.label, type: $1.type, directions: $1.directions}`: a list has none of them.
            let left = Item(BlockParser.block)
            if let prev = single {
                left.id = prev.id
                left.label = prev.label
                left.type = prev.type
                left.directions = prev.directions
                left.range = prev.range
            } else {
                left.range = ctx.range(enc.start(stmtStart), enc.end(stmtStart, linkStart))
            }
            let right = blockOf(to)
            let edge = Item(BlockParser.edgeKind)
            edge.id = idText(left.id) + Array("-".utf16) + idText(right.id)
            edge.start = left.id
            edge.end = right.id
            edge.label = label
            edge.directions = to.directions
            edge.arrowEnd = arrowEnd(edgeType)
            edge.arrowStart = arrowStart(edgeType)
            edge.thick = BlockParser.contains(edgeType, "==")
            edge.dotted = BlockParser.contains(edgeType, ".-")
            edge.range = ctx.range(enc.start(stmtStart), enc.end(stmtStart, lastEnd))
            triple = [left, edge, right]
            single = nil
        }
        return triple ?? [single ?? Item(BlockParser.block)]
    }

    /// JavaScript's `String(id)` for an id that may be undefined.
    private func idText(_ id: [UInt16]?) -> [UInt16] { id ?? Array("undefined".utf16) }

    private func blockOf(_ n: Node) -> Item {
        let item = Item(BlockParser.block)
        item.id = n.id
        item.label = n.label
        item.type = BlockType.ofBrackets(n.typeStr)
        item.directions = n.directions
        item.range = ctx.range(enc.start(n.start), enc.end(n.start, n.end))
        return item
    }

    /// Counts a block for `maxNodes` (each id once; `always` counts it anyway); false after the limit's error.
    private func countBlock(_ id: [UInt16]?, _ always: Bool, _ at: Int) -> Bool {
        if !always && seenIds.contains(id) { return true }
        if ctx.overLimit(blockCount, ctx.limits.maxNodes, .tooManyNodes, "blocks", enc.start(at), enc.end(at, at + 1)) { return false }
        if !always { seenIds.insert(id) }
        blockCount += 1
        return true
    }

    /// blockDB's edgeStrToEdgeData: the trimmed link's last character.
    private func arrowEnd(_ s: [UInt16]) -> BlockArrow {
        guard let last = MermaidLexing.jsTrim(s).last else { return .none }
        switch last {
        case ch("x"): return .cross
        case ch("o"): return .circle
        case ch(">"): return .point
        default: return .none
        }
    }

    /// blockDB's edgeStrToEdgeStartData: the trimmed link's first character.
    private func arrowStart(_ s: [UInt16]) -> BlockArrow {
        guard let first = MermaidLexing.jsTrim(s).first else { return .open }
        switch first {
        case ch("x"): return .cross
        case ch("o"): return .circle
        case ch("<"): return .point
        default: return .open
        }
    }

    /// JavaScript's `parseInt` of digits (or `-1`, `columns auto`'s), as a number.
    private func parseInt(_ digits: [UInt16]) -> Double {
        let s = utf16String(digits)
        if s == "-1" { return -1.0 }
        return Double(s) ?? 0.0
    }

    // MARK: The database

    /// One call of populateBlockDatabase on the stack: its list, where it is, its parent and the children so far.
    private final class Populating {
        let items: [Item]
        let parent: Item
        var index = 0
        var children: [Item] = []

        init(_ items: [Item], _ parent: Item) {
            self.items = items
            self.parent = parent
        }
    }

    /// Mermaid's map: insertion order, a key set again keeping its place.
    private struct OrderedMap {
        var keys: [[UInt16]?] = []
        var values: [[UInt16]?: Item] = [:] // lookup only, never iterated

        subscript(key: [UInt16]?) -> Item? { values[key] }

        mutating func set(_ key: [UInt16]?, _ item: Item) {
            if values[key] == nil { keys.append(key) }
            values[key] = item
        }
    }

    /// populateBlockDatabase over the whole document, with a stack in place of Mermaid's recursion, then
    /// the model. Nil when Mermaid's database throws (a `style` for a block it does not hold), which
    /// rejects the source in strict mode; in lenient mode that statement is skipped with a warning.
    private func populate(_ root: Item, _ reader: ConfigReader?, _ section: BlockConfigSection) -> BlockModel? {
        var map = OrderedMap()
        map.set(Array("root".utf16), root)
        var classNames: [[UInt16]] = []
        var classStyles: [[UInt16]: [[UInt16]]] = [:] // lookup only, never iterated
        var classText: [[UInt16]: [[UInt16]]] = [:] // lookup only, never iterated
        var edges: [Item] = []
        var edgeCounts: [[UInt16]: Int] = [:] // lookup only, never iterated
        var nextColor = 0
        var stack: [Populating] = [Populating(root.items ?? [], root)]
        while let f = stack.last {
            if f.index == f.items.count {
                f.parent.children = f.children
                stack.removeLast()
                continue
            }
            let block = f.items[f.index]
            f.index += 1
            switch block.kind {
            case BlockParser.classDefKind:
                let id = block.id ?? []
                if classStyles[id] == nil {
                    classNames.append(id)
                    classStyles[id] = []
                    classText[id] = []
                }
                var styles = classStyles[id] ?? []
                var text = classText[id] ?? []
                for attrib in BlockParser.split(block.text) {
                    let fixed = MermaidLexing.jsTrim(BlockParser.removeFirstSemicolon(attrib))
                    if BlockParser.contains(attrib, "color") {
                        let s1 = BlockParser.replaceFirst(fixed, "fill", "bgFill")
                        text.append(ClassEntityText.decode(BlockParser.replaceFirst(s1, "color", "fill")))
                    }
                    styles.append(ClassEntityText.decode(fixed))
                }
                classStyles[id] = styles
                classText[id] = text
                continue
            case BlockParser.applyClass:
                // setCssClass looks each id up as split, and adds a block under the trimmed id when that misses.
                for id in BlockParser.split(block.id ?? []) {
                    var found = map[id]
                    if found == nil {
                        let trimmed = MermaidLexing.jsTrim(id)
                        let made = Item(BlockParser.block)
                        made.id = trimmed
                        made.type = .na
                        made.range = block.range
                        map.set(trimmed, made)
                        found = made
                    }
                    guard let target = found else { continue }
                    let list = target.classes ?? ClassList()
                    target.classes = list
                    list.names.append(ClassEntityText.decode(block.text))
                }
                continue
            case BlockParser.applyStyles:
                if block.text.isEmpty { continue }
                guard let found = map[block.id] else {
                    // addStyle2Node: `foundBlock.styles = …` on undefined is a TypeError.
                    ctx.problemAt(BlockFamily.styleUnknownBlock, "There is no block '\(ctx.quote(block.id ?? []))' to style yet", block.range)
                    if ctx.rejected { return nil }
                    continue
                }
                found.styles = BlockParser.split(block.text).map { ClassEntityText.decode($0) }
                continue
            case BlockParser.columnsKind:
                f.parent.columns = block.columns ?? -1.0
                continue
            case BlockParser.edgeKind:
                let key = block.id ?? []
                let count = (edgeCounts[key] ?? 0) + 1
                edgeCounts[key] = count
                block.id = Array("\(count)-".utf16) + key
                edges.append(block)
                continue
            default:
                break
            }
            if block.label?.isEmpty ?? true { block.label = block.type == .composite ? [] : block.id }
            let existing = map[block.id]
            if let existing {
                if block.type != .na { existing.type = block.type }
                if block.label != block.id { existing.label = block.label }
            } else {
                if block.type == .composite {
                    block.colorIndex = nextColor
                    nextColor += 1
                }
                map.set(block.id, block)
            }
            if block.type == .space {
                let w = block.spaceCount ?? 1.0
                var j = 0
                while Double(j) < w {
                    let copy = block.copyBlock()
                    copy.id = (block.id ?? Array("undefined".utf16)) + Array("-\(j)".utf16)
                    map.set(copy.id, copy)
                    f.children.append(copy)
                    j += 1
                }
            } else if existing == nil {
                f.children.append(block)
            }
            if let inner = block.items { stack.append(Populating(inner, block)) }
        }
        var classes: [BlockClassDef] = []
        for name in classNames {
            classes.append(
                BlockClassDef(
                    utf16String(name), (classStyles[name] ?? []).map { utf16String($0) }, (classText[name] ?? []).map { utf16String($0) }
                )
            )
        }
        return model(map, edges, classes, reader, section)
    }

    /// `attrib.replace(/([^;]*);/, '$1')`: the first `;` goes.
    private static func removeFirstSemicolon(_ s: [UInt16]) -> [UInt16] {
        guard let k = s.firstIndex(of: ch(";")) else { return s }
        var out = s
        out.remove(at: k)
        return out
    }

    /// `s.split(',')`, as JavaScript splits: every piece, empty ones too.
    private static func split(_ s: [UInt16]) -> [[UInt16]] {
        var out: [[UInt16]] = []
        var piece: [UInt16] = []
        for c in s {
            if c == ch(",") {
                out.append(piece)
                piece = []
            } else {
                piece.append(c)
            }
        }
        out.append(piece)
        return out
    }

    /// The index of `word` in `s`, or -1.
    private static func indexOf(_ s: [UInt16], _ word: String) -> Int {
        let w = Array(word.utf16)
        if w.isEmpty { return 0 }
        if s.count < w.count { return -1 }
        for i in 0...(s.count - w.count) where Array(s[i..<(i + w.count)]) == w { return i }
        return -1
    }

    private static func contains(_ s: [UInt16], _ word: String) -> Bool { indexOf(s, word) >= 0 }

    /// JavaScript's `replace` with a string pattern: the first `old` becomes `new`.
    private static func replaceFirst(_ s: [UInt16], _ old: String, _ new: String) -> [UInt16] {
        let k = indexOf(s, old)
        if k < 0 { return s }
        return Array(s[0..<k]) + Array(new.utf16) + Array(s[(k + old.utf16.count)...])
    }

    private func model(
        _ map: OrderedMap, _ edgeItems: [Item], _ classes: [BlockClassDef], _ reader: ConfigReader?, _ section: BlockConfigSection
    ) -> BlockModel {
        // Every object: the database's in its order (the root first), then those only the hierarchy holds.
        var order: [Item] = []
        var index: [ObjectIdentifier: Int] = [:] // lookup only, never iterated
        for key in map.keys {
            guard let item = map[key] else { continue }
            if index[ObjectIdentifier(item)] != nil { continue }
            index[ObjectIdentifier(item)] = order.count
            order.append(item)
        }
        let database = Array(0..<order.count)
        var k = 0
        while k < order.count {
            for c in order[k].children where index[ObjectIdentifier(c)] == nil {
                index[ObjectIdentifier(c)] = order.count
                order.append(c)
            }
            k += 1
        }
        var nodes: [BlockNode] = []
        nodes.reserveCapacity(order.count)
        for item in order {
            let children = item.children.map { index[ObjectIdentifier($0)] ?? 0 }
            let id = item.id.map { utf16String($0) }
            nodes.append(
                BlockNode(
                    id, item.type, item.label.map { utf16String($0) }, item.widthInColumns, item.columns, item.spaceCount,
                    item.directions?.map { utf16String($0) }, item.classes?.names.map { utf16String($0) },
                    item.styles?.map { utf16String($0) }, item.colorIndex, children, item.generated, "block:" + (id ?? ""), item.range
                )
            )
        }
        var edges: [BlockEdge] = []
        for e in edgeItems {
            let id = utf16String(e.id ?? [])
            edges.append(
                BlockEdge(
                    id, e.start.map { utf16String($0) }, e.end.map { utf16String($0) }, utf16String(e.label ?? []), e.arrowStart, e.arrowEnd,
                    e.thick, e.dotted, e.directions?.map { utf16String($0) }, "edge:" + id, e.range
                )
            )
            // A diamond's intersect calls `this.calcIntersect` on graphlib's node, which has none: Mermaid's render throws.
            if map[e.start]?.type == .diamond || map[e.end]?.type == .diamond {
                ctx.report(
                    Diagnostic(
                        code: BlockFamily.notDrawnByMermaid, severity: .warning,
                        message: "Mermaid cannot draw a link to or from a diamond block; merfolk draws it to the diamond's outline", range: e.range
                    )
                )
            }
        }
        return BlockModel(
            nodes, database, edges, classes, padding: section.padding, frontmatterTitle: reader?.title,
            themeVariables: reader?.themeVariables() ?? []
        )
    }

    private static let block = 0
    private static let edgeKind = 1
    private static let columnsKind = 2
    private static let classDefKind = 3
    private static let applyClass = 4
    private static let applyStyles = 5

    /// The range of a block no statement made (the root).
    private static let noRange = SourceRange(start: 0, end: 0, startLine: 1, startColumn: 1, endLine: 1, endColumn: 1)
}

/// The `block:` settings Mermaid's renderer reads (`config.schema.yaml`, BlockDiagramConfig): `padding`,
/// a number of 0 or more (the gap between blocks and around a composite's grid; Mermaid's default 8).
/// Any other key (`useMaxWidth`: the views fit anyway), and a value of the wrong kind, is an `MF2008`
/// information.
final class BlockConfigSection: ConfigSection {
    override var key: String { "block" }
    override var directiveConfigKey: String { "block" }

    var padding: Double?

    override func clear() {
        padding = nil
    }

    override func read(_ map: ConfigValue, _ clearOnNull: Bool, _ reader: ConfigReader) {
        for i in 0..<map.keys.count where i < map.values.count {
            let key = utf16String(map.keys[i])
            let v = map.values[i]
            let ks = map.keyStarts.checkedValue(i)
            let ke = map.keyEnds.checkedValue(i)
            if v.kind == ConfigValue.null {
                if clearOnNull && key == "padding" { padding = nil }
                continue
            }
            if key == "padding" {
                let d = v.kind == ConfigValue.number ? Double(utf16String(v.text)) : nil
                if let d, !d.isNaN, !d.isInfinite, d >= 0.0, d <= BlockConfigSection.maxPadding {
                    padding = d
                } else {
                    reader.ignored("block.\(key)", ks, ke)
                }
            } else {
                reader.ignored("block.\(key)", ks, ke)
            }
        }
    }

    /// merfolk draws a padding up to this; a larger one is ignored.
    private static let maxPadding = 1000.0
}
