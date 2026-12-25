// The mindmap parser: internal. Port changes line by line to MindmapParser.kt. Its tokens are
// OutlineLexer's (OutlineLexer.swift).
//
// After Mermaid 12.2.0's mindmap.jison (diagrams/mindmap/parser/) and MindmapDB (mindmapDb.ts), and
// obsidianmd/pele@3a2f075 (1.13.0), src/diagrams/common/outline.ts, which reproduces that grammar's
// lexer and parser by hand. Mermaid: MIT License, Copyright (c) 2014 - 2022 Knut Sveidqvist; Pele:
// MIT License, Copyright (c) 2026 kepano; the full notices are in THIRD_PARTY_NOTICES.md. merfolk's
// changes: merfolk's diagnostics, statement spans, limits and lenient mode.

/// Parses a mindmap as Mermaid's grammar does and applies each statement as MindmapDB's addNode and
/// decorateNode do: a node's parent is the last node before it with a smaller level (the root has
/// level 0, the others their indentation less the root's); a node with none is a second root, which
/// Mermaid rejects; a decoration before any node is a TypeError in Mermaid.
final class MindmapParser {
    private let ctx: ParseContext
    private let text: [UInt16]
    private var tokens = OutlineTokens(types: [], starts: [], ends: [], endState: 0)

    // The database, as MindmapDB keeps it.
    private var nodes: [MindmapNode] = []
    private var baseLevel = 0

    // The chain of nodes that can still take children: strictly increasing levels (the "previous
    // smaller" stack, which finds the same parent as Mermaid's backward search).
    private var open: [Int] = []
    private var idCount: [[UInt16]: Int] = [:] // lookup only, never iterated
    private var elementIds = Set<[UInt16]>() // lookup only, never iterated (UTF-16 keys: Swift's String equality is canonical, Kotlin's is not)

    init(_ ctx: ParseContext) {
        self.ctx = ctx
        text = ctx.text
    }

    func parse() -> ParseResult {
        let section = MindmapConfigSection()
        let reader = ctx.readConfig(section)
        if ctx.stopped { return ctx.result(nil) }
        var lexer = OutlineLexer(text)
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
        return ctx.result(.mindmap(model(reader, section)))
    }

    // MARK: Tokens

    private func type(_ i: Int) -> Int { i >= 0 && i < tokens.size ? tokens.types[i] : OutlineTok.end }

    private func start(_ i: Int) -> Int { i >= 0 && i < tokens.size ? tokens.starts[i] : text.count }

    private func end(_ i: Int) -> Int { i >= 0 && i < tokens.size ? tokens.ends[i] : text.count }

    private func units(_ s: Int, _ e: Int) -> [UInt16] { text.checkedSlice(s, e, fault: &ctx.fault) }

    private func tokenUnits(_ i: Int) -> [UInt16] { units(start(i), end(i)) }

    private func tokenText(_ i: Int) -> String { utf16String(tokenUnits(i)) }

    private func isStop(_ t: Int) -> Bool { t == OutlineTok.spaceline || t == OutlineTok.nl || t == OutlineTok.eof }

    /// The first index of `needle` in `[from, to)`, or -1.
    /// Where `needle` first starts from `from` until `to`, or -1: a scan that stops at `to` (one to the
    /// end of the text, for every blank line, was quadratic in its length).
    private func find(_ needle: String, _ from: Int, _ to: Int) -> Int {
        var k = from
        while k < to {
            if MermaidSource.startsWith(text, needle, k) { return k }
            k += 1
        }
        return -1
    }

    private func hasComment(_ i: Int) -> Bool { find("%%", start(i), end(i)) >= 0 }

    private func hasNewline(_ i: Int) -> Bool { find("\n", start(i), end(i)) >= 0 }

    private func describe(_ i: Int) -> String {
        switch type(i) {
        case OutlineTok.nl: return "a line break"
        case OutlineTok.spaceline: return hasComment(i) ? "a comment" : "a blank line"
        case OutlineTok.eof, OutlineTok.end: return "the end of the input"
        case OutlineTok.spacelist: return "white space"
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
            // The input ended in a state with no `<<EOF>>` rule: inside brackets, a string or an icon.
            let what: String
            switch tokens.endState {
            case OutlineLexer.nstr: what = "A quoted text is not closed with '\"'"
            case OutlineLexer.nstr2: what = "A Markdown text is not closed with '`\"'"
            case OutlineLexer.icon: what = "An icon is not closed with ')'"
            default: what = "A node's text is not closed with a bracket"
            }
            var s = i - 1
            while s > 0 && type(s) != OutlineTok.nodeDstart && type(s) != OutlineTok.nl && type(s) != OutlineTok.spaceline { s -= 1 }
            let from = s >= 0 && type(s) == OutlineTok.nodeDstart ? start(s) : s >= 0 ? end(s) : 0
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

    /// `spaceLines? MINDMAP NL?`: the index of the first statement token.
    private func header() -> Int {
        var i = 0
        if type(0) == OutlineTok.spaceline {
            i += 1
            while type(i) == OutlineTok.spaceline || type(i) == OutlineTok.nl { i += 1 }
        }
        if type(i) != OutlineTok.mindmap {
            // Mermaid's detector takes `mindmapX`; its lexer does not.
            problem(i, "Expected 'mindmap', found \(describe(i))")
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
            var shape = MindmapShape.defaultShape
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
                shape = shapeOf(opener, tokenText(i))
                i += 1
                if !isStop(type(i)) {
                    problem(i, "Expected a line break after the node, found \(describe(i))")
                    return skip(first, i)
                }
            } else {
                if !isStop(type(i)) {
                    problem(i, "Expected a line break or a bracket after the node, found \(describe(i))")
                    return skip(first, i)
                }
                descr = id ?? []
            }
            let nodeEnd = end(i - 1)
            if !addNode(level, id ?? descr, descr, shape, nodeStart, nodeEnd) { return skipStatement(first, i) }
            return finish(first, i, .declaration)
        }
        if t == OutlineTok.icon || t == OutlineTok.cssClass {
            let value = tokenText(i)
            i += 1
            if !isStop(type(i)) {
                problem(i, "Expected a line break after the decoration, found \(describe(i))")
                return skip(first, i)
            }
            if nodes.isEmpty {
                let what = t == OutlineTok.icon ? "An icon" : "A class"
                ctx.problem(MindmapFamily.decorationWithoutNode, "\(what) needs a node before it", start(first), end(i - 1))
                return skipStatement(first, i)
            }
            let last = nodes.count - 1
            let node = nodes[last]
            nodes[last] = t == OutlineTok.icon ? node.decorated(value, node.cssClass) : node.decorated(node.icon, value)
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
            // blank line right after `mindmap`. Lenient mode goes on with the next statement.
            if !isStop(type(i + 1)) {
                let afterHeader = i > 0 && (type(i - 1) == OutlineTok.mindmap || type(i - 1) == OutlineTok.nl)
                let what = hasComment(i) ? "a comment" : "a blank line"
                let place = afterHeader ? "right after 'mindmap'" : "before \(describe(i + 1))"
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

    /// MindmapDB.getType: the shape of a node opened with `opener` and closed with `closer`.
    private func shapeOf(_ opener: String, _ closer: String) -> MindmapShape {
        switch opener {
        case "[": return .rect
        case "(": return closer == ")" ? .roundedRect : .cloud
        case "((": return .circle
        case ")": return .cloud
        case "))": return .bang
        case "{{": return .hexagon
        default: return .defaultShape
        }
    }

    /// MindmapDB.addNode: false (and a problem) when the node has no parent (a second root), or a limit
    /// stops the parse.
    private func addNode(_ rawLevel: Int, _ id: [UInt16], _ descr: [UInt16], _ shape: MindmapShape, _ nodeStart: Int, _ nodeEnd: Int) -> Bool {
        let isRoot = nodes.isEmpty
        let level = isRoot ? 0 : rawLevel - baseLevel
        var depth = open.count
        while depth > 0 && nodes.checked(open[depth - 1], or: nodes[0], fault: &ctx.fault).level >= level { depth -= 1 }
        let parent = depth > 0 ? open[depth - 1] : -1
        if !isRoot && parent < 0 {
            ctx.problem(
                MindmapFamily.secondRoot,
                "A mindmap has one root: '\(ctx.quote(LabelText.oneLine(descr)))' is not indented more than the root",
                nodeStart, nodeEnd
            )
            return false
        }
        if ctx.overLimit(nodes.count, ctx.limits.maxNodes, .tooManyNodes, "nodes", nodeStart, nodeEnd) { return false }
        if !isRoot && ctx.overLimit(nodes.count - 1, ctx.limits.maxEdges, .tooManyEdges, "edges", nodeStart, nodeEnd) { return false }
        if isRoot { baseLevel = rawLevel }
        // `node:<id>`, then `#2`, `#3`, … for a repeat; an id may itself end in `#<n>` (`a#2`), so the
        // counter is raised past element ids earlier nodes have, and each id is unique.
        let idString = utf16String(id)
        var seen = (idCount[id] ?? 0) + 1
        var elementId = seen == 1 ? "node:\(idString)" : "node:\(idString)#\(seen)"
        while !elementIds.insert(Array(elementId.utf16)).inserted {
            seen += 1
            elementId = "node:\(idString)#\(seen)"
        }
        idCount[id] = seen
        let label = utf16String(descr)
        let drawn = MarkdownLabel.parse(MermaidLexing.breakLines(MermaidLexing.jsTrim(label)), ctx.control)
        let index = nodes.count
        nodes.append(
            MindmapNode(
                index, idString, elementId, label, drawn.text, drawn.spans, shape, level, parent < 0 ? nil : parent, nil, nil, nil,
                ctx.range(nodeStart, nodeEnd)
            )
        )
        open.removeSubrange(depth..<open.count)
        open.append(index)
        return true
    }

    private func model(_ reader: ConfigReader?, _ section: MindmapConfigSection) -> MindmapModel {
        // MindmapDB.assignSections: the root's children by index mod 11 and their subtrees with them,
        // or each node's depth less one, mod 11.
        let byDepth = section.colorByDepth
        var depth = [Int](repeating: 0, count: nodes.count)
        var childCount = [Int](repeating: 0, count: nodes.count)
        var sections = [Int](repeating: 0, count: nodes.count)
        for k in 0..<nodes.count {
            guard let p = nodes[k].parent, p >= 0, p < nodes.count else { continue }
            depth[k] = depth[p] + 1
            if byDepth {
                sections[k] = (depth[k] - 1) % 11
            } else if p == 0 {
                sections[k] = childCount[0] % 11
            } else {
                sections[k] = sections[p]
            }
            childCount[p] += 1
        }
        var out: [MindmapNode] = []
        for k in 0..<nodes.count { out.append(nodes[k].withSection(k == 0 ? nil : sections[k])) }
        return MindmapModel(
            out, title: reader?.title, themeVariables: reader?.themeVariables() ?? [],
            maxNodeWidth: section.maxNodeWidth ?? MindmapModel.defaultMaxNodeWidth, colorByDepth: byDepth,
            markdownAutoWrap: reader?.markdownAutoWrap ?? true
        )
    }
}
