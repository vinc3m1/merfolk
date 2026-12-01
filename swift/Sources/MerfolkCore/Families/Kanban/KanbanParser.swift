// The kanban board parser: internal. Port changes line by line to KanbanParser.kt.
//
// After Mermaid 12.2.0's kanban.jison and its kanban database (diagrams/kanban/, MIT License,
// Copyright (c) 2014 - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md), whose grammar is the
// mindmap's with `kanban` for `mindmap` and shape data after a node: the tokens are OutlineLexer's in
// its kanban mode, and the statements are MindmapParser's. What the database does with them:
//
// - The first node's indentation is the column level: a node as indented is a column, any other node
//   a card of the last column (however deep it is indented). A node indented less than the first one
//   is still a card, but Mermaid's database then throws on every node after it ("Items without section
//   detected"): strict mode rejects there; lenient mode warns and goes on.
// - Shape data (`@{ ticket: MC-1, assigned: knsv, priority: 'High' }`) is joined and loaded as YAML
//   with the flowchart's reader (ShapeData.swift): `label` replaces the text; `ticket`, `assigned` and
//   `icon` are JavaScript's `String()` of the value, `priority` the value itself; a `shape` must be
//   all lower case without `_` (anything else throws, `kanbanItem` included), and is not drawn.
//   Block shape data with nothing in it loads as null, which Mermaid's database then reads a field of
//   and throws.
// - `::icon(…)` and `:::class` change the node added last; before any node they are a TypeError.

final class KanbanParser {
    private let ctx: ParseContext
    private let text: [UInt16]
    private var tokens = OutlineTokens(types: [], starts: [], ends: [], endState: 0)

    // The database, as Mermaid's kanban database keeps it: the columns, each with its cards.
    private var columns: [KanbanItem] = []
    private var cards: [[KanbanItem]] = []
    private var columnLevel = 0
    private var count = 0

    // A card less indented than the columns (Mermaid's database throws on any node after it), and its label.
    private var misplaced: String?
    private var endReported = false
    private var idCount: [[UInt16]: Int] = [:] // lookup only, never iterated (UTF-16 keys: Swift's String equality is canonical, Kotlin's is not)
    private var elementIds = Set<[UInt16]>() // lookup only, never iterated (UTF-16 keys: Swift's String equality is canonical, Kotlin's is not)

    init(_ ctx: ParseContext) {
        self.ctx = ctx
        text = ctx.text
    }

    func parse() -> ParseResult {
        let section = KanbanConfigSection()
        let reader = ctx.readConfig(section)
        if ctx.stopped { return ctx.result(nil) }
        var lexer = OutlineLexer(text, kanban: true)
        tokens = lexer.tokenize()
        var i = header()
        while !ctx.stopped {
            if !ctx.step(start(i)) { break }
            let t = type(i)
            if t == OutlineTok.end {
                if tokens.endState != OutlineLexer.initial { problem(i, "") }
                break
            }
            i = statement(i)
        }
        if ctx.stopped && ctx.rejected { return ctx.result(nil) }
        return ctx.result(.kanban(model(reader, section)))
    }

    // MARK: Tokens

    private func type(_ i: Int) -> Int { i >= 0 && i < tokens.size ? tokens.types[i] : OutlineTok.end }

    private func start(_ i: Int) -> Int { i >= 0 && i < tokens.size ? tokens.starts[i] : text.count }

    private func end(_ i: Int) -> Int { i >= 0 && i < tokens.size ? tokens.ends[i] : text.count }

    private func units(_ s: Int, _ e: Int) -> [UInt16] { text.checkedSlice(s, e, fault: &ctx.fault) }

    private func tokenUnits(_ i: Int) -> [UInt16] { units(start(i), end(i)) }

    private func tokenText(_ i: Int) -> String { utf16String(tokenUnits(i)) }

    private func isStop(_ t: Int) -> Bool { t == OutlineTok.spaceline || t == OutlineTok.nl || t == OutlineTok.eof }

    private func isShapeData(_ t: Int) -> Bool {
        t == OutlineTok.shapeDataStart || t == OutlineTok.shapeData || t == OutlineTok.shapeDataStr || t == OutlineTok.shapeDataEnd
    }

    /// The first index of `needle` in `[from, to)`, or -1.
    private func find(_ needle: String, _ from: Int, _ to: Int) -> Int {
        let k = MermaidSource.indexOf(text, needle, from)
        return k >= from && k < to ? k : -1
    }

    private func hasComment(_ i: Int) -> Bool { find("%%", start(i), end(i)) >= 0 }

    private func hasNewline(_ i: Int) -> Bool { find("\n", start(i), end(i)) >= 0 }

    private func describe(_ i: Int) -> String {
        switch type(i) {
        case OutlineTok.nl: return "a line break"
        case OutlineTok.spaceline: return hasComment(i) ? "a comment" : "a blank line"
        case OutlineTok.eof, OutlineTok.end: return "the end of the input"
        case OutlineTok.spacelist: return "white space"
        case OutlineTok.shapeDataStart: return "shape data"
        default: return "'" + ctx.quote(tokenUnits(i)) + "'"
        }
    }

    /// The stop (or the end) of the line token `i` is on: where lenient mode goes on after a problem.
    private func lineEndToken(_ i: Int) -> Int {
        var k = i
        while true {
            let t = type(k)
            if t == OutlineTok.end || t == OutlineTok.eof || t == OutlineTok.nl { return k }
            // A SPACELINE with a line break in it; a comment alone runs to the line break that follows.
            if t == OutlineTok.spaceline && hasNewline(k) { return k }
            k += 1
        }
    }

    /// Reports what is wrong at token `i` (`message` for a token the grammar does not allow), as a
    /// strict-mode error or a lenient warning.
    private func problem(_ i: Int, _ message: String) {
        let t = type(i)
        if t == OutlineTok.error {
            let s = start(i)
            ctx.problem(.unrecognizedText, "Unrecognized text '" + utf16String(units(s, s + 1)) + "'", s, s + 1)
        } else if t == OutlineTok.end && tokens.endState != OutlineLexer.initial {
            // The input ended in a state with no `<<EOF>>` rule: inside brackets, a string, an icon or
            // shape data. Reported once, by the statement it cuts short or else at the end.
            if endReported { return }
            endReported = true
            let what: String
            switch tokens.endState {
            case OutlineLexer.nstr: what = "A quoted text is not closed with '\"'"
            case OutlineLexer.nstr2: what = "A Markdown text is not closed with '`\"'"
            case OutlineLexer.icon: what = "An icon is not closed with ')'"
            case OutlineLexer.shapeData: what = "Shape data is not closed with '}'"
            case OutlineLexer.shapeDataStr: what = "A quoted text in shape data is not closed with '\"'"
            default: what = "A node's text is not closed with a bracket"
            }
            var s = i - 1
            while s > 0 && type(s) != OutlineTok.nodeDstart && type(s) != OutlineTok.shapeDataStart && type(s) != OutlineTok.nl
                && type(s) != OutlineTok.spaceline
            {
                s -= 1
            }
            let opened = s >= 0 && (type(s) == OutlineTok.nodeDstart || type(s) == OutlineTok.shapeDataStart)
            let from = opened ? start(s) : s >= 0 ? end(s) : 0
            ctx.problem(.unterminated, what, from, max(from, ctx.virtualNewline))
        } else {
            ctx.problem(.unexpectedToken, message, start(i), max(end(i), start(i)))
        }
    }

    /// After a problem at token `at` in the statement that starts at token `first`: in strict mode
    /// parsing has stopped; in lenient mode the rest of the line is skipped and recorded as a skipped
    /// statement. Returns the token to go on from.
    private func skip(_ first: Int, _ at: Int) -> Int {
        if ctx.stopped { return tokens.size }
        // Shape data runs over lines in SHAPE_DATA tokens, never NL ones: it goes with the statement.
        let e = lineEndToken(at)
        let t = type(e)
        if t == OutlineTok.end {
            ctx.addStatement(start(first), max(start(first), ctx.virtualNewline), .skipped, false)
            return e
        }
        ctx.addStatement(start(first), separatorEnd(e, end(e)), .skipped, complete(e))
        return after(e)
    }

    /// Where a statement whose stop is token `i` ends: after the first line break of the stop.
    private func separatorEnd(_ i: Int, _ fallback: Int) -> Int {
        let nl = find("\n", start(i), end(i))
        return nl >= 0 ? nl + 1 : fallback
    }

    /// Whether the source holds the line break of the stop at token `i` (not the appended one).
    private func complete(_ i: Int) -> Bool {
        let t = type(i)
        if t == OutlineTok.end || t == OutlineTok.eof { return false }
        let nl = find("\n", start(i), end(i))
        return nl >= 0 && nl < ctx.virtualNewline
    }

    // MARK: Grammar

    /// `spaceLines? KANBAN NL?`: the index of the first statement token.
    private func header() -> Int {
        var i = 0
        if type(0) == OutlineTok.spaceline {
            i += 1
            while type(i) == OutlineTok.spaceline || type(i) == OutlineTok.nl { i += 1 }
        }
        if type(i) != OutlineTok.mindmap {
            // Mermaid's detector takes `kanbanX`; its lexer does not.
            problem(i, "Expected 'kanban', found \(describe(i))")
            return skip(i, i)
        }
        let keyword = i
        i += 1
        if type(i) == OutlineTok.nl {
            ctx.addStatement(start(keyword), end(i), .header, start(i) < ctx.virtualNewline)
            return i + 1
        }
        ctx.addStatement(start(keyword), end(keyword), .header, false)
        return i
    }

    /// One `statement stop`, then the stop's extra `NL` and `EOF` tokens: the index after them. The
    /// statement is applied to the database once its stop has been read.
    private func statement(_ first: Int) -> Int {
        var i = first
        var level = 0
        let indented = type(i) == OutlineTok.spacelist
        if indented {
            level = end(i) - start(i)
            i += 1
        }
        let t = type(i)
        if t == OutlineTok.nodeId || t == OutlineTok.nodeDstart {
            let nodeStart = start(i)
            var id: [UInt16]?
            if t == OutlineTok.nodeId {
                id = tokenUnits(i)
                i += 1
            }
            let descr: [UInt16]
            if type(i) == OutlineTok.nodeDstart {
                let opener = tokenText(i)
                i += 1
                if type(i) != OutlineTok.nodeDescr {
                    problem(i, "Expected the node's text after '\(opener)', found \(describe(i))")
                    return skip(first, i)
                }
                descr = tokenUnits(i)
                i += 1
                if type(i) != OutlineTok.nodeDend {
                    problem(i, "Expected a closing bracket after the node's text, found \(describe(i))")
                    return skip(first, i)
                }
                i += 1
            } else {
                descr = id ?? []
            }
            let nodeEnd = end(i - 1)
            // `shapeData`: SHAPE_DATA tokens, joined. Jison drops the `}`, so blocks one after another join.
            var metadata: [UInt16]?
            if type(i) == OutlineTok.shapeDataStart {
                var b: [UInt16] = []
                while isShapeData(type(i)) {
                    let k = type(i)
                    if k == OutlineTok.shapeData { b.append(contentsOf: tokenUnits(i)) }
                    if k == OutlineTok.shapeDataStr { b.append(contentsOf: KanbanParser.lineBreaksAsBr(tokenUnits(i))) }
                    i += 1
                }
                metadata = b
            }
            if !isStop(type(i)) {
                let what = metadata != nil ? "the shape data" : "the node"
                problem(i, "Expected a line break after \(what), found \(describe(i))")
                return skip(first, i)
            }
            if !addNode(level, id ?? descr, descr, metadata, nodeStart, nodeEnd, end(i - 1)) { return skipStatement(first, i) }
            return finish(first, i, .declaration)
        }
        if t == OutlineTok.icon || t == OutlineTok.cssClass {
            let value = tokenText(i)
            i += 1
            if !isStop(type(i)) {
                problem(i, "Expected a line break after the decoration, found \(describe(i))")
                return skip(first, i)
            }
            if count == 0 {
                let what = t == OutlineTok.icon ? "An icon" : "A class"
                ctx.problem(KanbanFamily.decorationWithoutNode, "\(what) needs a node before it", start(first), end(i - 1))
                return skipStatement(first, i)
            }
            decorateLast(t == OutlineTok.icon ? value : nil, t == OutlineTok.cssClass ? value : nil)
            return finish(first, i, .style)
        }
        if indented {
            // White space alone on a line (or before a comment).
            if !isStop(t) {
                problem(i, "Expected a node, found \(describe(i))")
                return skip(first, i)
            }
            return after(i)
        }
        if t == OutlineTok.spaceline {
            // A blank line (or a comment) as a statement needs a stop after it: so Mermaid rejects a
            // blank line right after `kanban`. Lenient mode goes on with the next statement.
            if !isStop(type(i + 1)) {
                let afterHeader = i > 0 && (type(i - 1) == OutlineTok.mindmap || type(i - 1) == OutlineTok.nl)
                let what = hasComment(i) ? "a comment" : "a blank line"
                let place = afterHeader ? "right after 'kanban'" : "before \(describe(i + 1))"
                ctx.problem(.unexpectedToken, "Mermaid does not allow \(what) \(place)", start(i), end(i))
                return ctx.stopped ? tokens.size : i + 1
            }
            return after(i + 1)
        }
        problem(i, "Expected a node, found \(describe(i))")
        return skip(first, i)
    }

    /// The statement from `first` ends with the stop `stop`: its span, and the index after its stop.
    private func finish(_ first: Int, _ stop: Int, _ kind: StatementKind) -> Int {
        ctx.addStatement(start(first), separatorEnd(stop, end(stop - 1)), kind, complete(stop))
        return after(stop)
    }

    /// A statement lenient mode leaves out after a database problem: skipped, and the index after its stop.
    private func skipStatement(_ first: Int, _ stop: Int) -> Int {
        if ctx.stopped { return tokens.size }
        ctx.addStatement(start(first), separatorEnd(stop, end(stop - 1)), .skipped, complete(stop))
        return after(stop)
    }

    /// After the stop `stop`: the `stop NL` and `stop EOF` tokens that extend it, then the next statement.
    private func after(_ stop: Int) -> Int {
        var i = stop + 1
        while type(i) == OutlineTok.nl || type(i) == OutlineTok.eof { i += 1 }
        return i
    }

    /// flow.jison's shape data string rule: each line break and the white space after it becomes `<br/>`.
    private static func lineBreaksAsBr(_ s: [UInt16]) -> [UInt16] {
        if !s.contains(ch("\n")) { return s }
        var b: [UInt16] = []
        b.reserveCapacity(s.count)
        var k = 0
        while k < s.count {
            if s[k] == ch("\n") {
                b.append(contentsOf: Array("<br/>".utf16))
                k += 1
                while k < s.count && CharClasses.isJsSpace(s[k]) { k += 1 }
            } else {
                b.append(s[k])
                k += 1
            }
        }
        return b
    }

    /// The node's fields its shape data sets, or why Mermaid throws (or merfolk cannot tell).
    private struct Fields {
        let label: String?
        let ticket: String?
        let priority: String?
        let assigned: String?
        let icon: String?
        let code: DiagnosticCode?
        let message: String?
    }

    private static func failed(_ code: DiagnosticCode, _ message: String) -> Fields {
        Fields(label: nil, ticket: nil, priority: nil, assigned: nil, icon: nil, code: code, message: message)
    }

    /// Mermaid's kanban `addNode` reading `metadata` with js-yaml's JSON schema.
    private static func fields(_ metadata: [UInt16]) -> Fields {
        let loaded = ShapeDataYaml.load(metadata)
        if let invalid = loaded.invalid { return failed(.invalidShapeData, "Mermaid cannot read this shape data: \(invalid)") }
        guard let values = loaded.values else {
            // A block holding one scalar, not a mapping: Mermaid reads `shape`, `label` and the rest of a
            // string, a number or a boolean, all undefined, so the node keeps its text; null throws.
            guard let scalar = ShapeDataYaml.scalarDocument(metadata) else {
                return failed(.unsupportedSyntax, "Shape data with \(loaded.unsupported ?? "") is not supported yet")
            }
            if case .null = scalar { return failed(.invalidShapeData, "Mermaid cannot read shape data that is null") }
            return Fields(label: nil, ticket: nil, priority: nil, assigned: nil, icon: nil, code: nil, message: nil)
        }
        // A block with nothing in it is YAML's null, whose `shape` Mermaid's database reads.
        if metadata.contains(ch("\n")) && values.keys.isEmpty {
            return failed(.invalidShapeData, "Mermaid cannot read shape data with nothing in it")
        }
        if let shape = values["shape"], shape.truthy() {
            guard let name = shape.textValue else { return failed(.invalidShapeData, "Mermaid cannot read a shape that is not text") }
            for c in name where (c >= ch("A") && c <= ch("Z")) || c == ch("_") {
                return failed(.unknownShape, "No such shape: \(utf16String(name)). Shape names should be lowercase.")
            }
        }
        var texts = [String?](repeating: nil, count: 5)
        let keys = ["label", "ticket", "priority", "assigned", "icon"]
        for k in 0..<keys.count {
            guard let v = values[keys[k]], v.truthy() else { continue }
            switch v {
            case .text(let t): texts[k] = utf16String(t)
            case .number(let d, _): texts[k] = JsNumber.string(d)
            case .bool: texts[k] = "true"
            default: return failed(.unsupportedSyntax, "Shape data with a '\(keys[k])' that merfolk cannot read is not supported yet")
            }
        }
        return Fields(label: texts[0], ticket: texts[1], priority: texts[2], assigned: texts[3], icon: texts[4], code: nil, message: nil)
    }

    /// The kanban database's addNode: false (and a problem) when the shape data does not load, a node
    /// comes after a misplaced card, or a limit stops the parse.
    private func addNode(
        _ level: Int, _ idUnits: [UInt16], _ descr: [UInt16], _ metadata: [UInt16]?, _ nodeStart: Int, _ nodeEnd: Int, _ statementEnd: Int
    ) -> Bool {
        var f: Fields?
        if let metadata {
            let read = KanbanParser.fields(metadata)
            if let code = read.code {
                ctx.problem(code, read.message ?? "", nodeEnd, max(nodeEnd, statementEnd))
                return false
            }
            f = read
        }
        if let wrong = misplaced {
            ctx.problem(
                KanbanFamily.cardWithoutColumn,
                "'\(ctx.quote(Array(LabelText.oneLine(wrong).utf16)))' is indented less than the first column, so Mermaid rejects the nodes after it",
                nodeStart, nodeEnd
            )
            if ctx.stopped { return false }
            // Lenient: warned once; the board goes on.
            misplaced = nil
        }
        if ctx.overLimit(count, ctx.limits.maxNodes, .tooManyNodes, "nodes", nodeStart, nodeEnd) { return false }
        let isColumn = columns.isEmpty || level == columnLevel
        if columns.isEmpty { columnLevel = level }
        let prefix = isColumn ? "column:" : "card:"
        let id = utf16String(idUnits)
        // `column:<id>` or `card:<id>`, then `#2`, `#3`, … for a repeat; an id may itself end in `#<n>`,
        // so the counter is raised past element ids earlier nodes have, and each id is unique.
        let key = prefix + id
        let keyUnits = Array(key.utf16)
        var seen = (idCount[keyUnits] ?? 0) + 1
        var elementId = seen == 1 ? key : "\(key)#\(seen)"
        while !elementIds.insert(Array(elementId.utf16)).inserted {
            seen += 1
            elementId = "\(key)#\(seen)"
        }
        idCount[keyUnits] = seen
        let label = f?.label ?? utf16String(descr)
        let drawn = MarkdownLabel.parse(MermaidLexing.breakLines(MermaidLexing.jsTrim(label)), ctx.control)
        let item = KanbanItem(
            id, elementId, label, drawn.text, drawn.spans, level, f?.ticket, f?.priority, f?.assigned, f?.icon, nil,
            ctx.range(nodeStart, nodeEnd)
        )
        count += 1
        if isColumn {
            columns.append(item)
            cards.append([])
        } else if !cards.isEmpty {
            cards[cards.count - 1].append(item)
            if level < columnLevel { misplaced = label }
        }
        return true
    }

    /// The kanban database's decorateNode: the node added last gets the icon or the class.
    private func decorateLast(_ icon: String?, _ cssClass: String?) {
        guard !cards.isEmpty, !columns.isEmpty else { return }
        let last = cards.count - 1
        if let n = cards[last].last {
            cards[last][cards[last].count - 1] = n.decorated(icon ?? n.icon, cssClass ?? n.cssClass)
        } else {
            let n = columns[columns.count - 1]
            columns[columns.count - 1] = n.decorated(icon ?? n.icon, cssClass ?? n.cssClass)
        }
    }

    private func model(_ reader: ConfigReader?, _ section: KanbanConfigSection) -> KanbanModel {
        var out: [KanbanColumn] = []
        for k in 0..<min(columns.count, cards.count) { out.append(KanbanColumn(columns[k], cards[k])) }
        return KanbanModel(
            out, title: reader?.title, themeVariables: reader?.themeVariables() ?? [],
            sectionWidth: section.sectionWidth ?? KanbanModel.defaultSectionWidth, ticketBaseUrl: section.ticketBaseUrl ?? ""
        )
    }
}
