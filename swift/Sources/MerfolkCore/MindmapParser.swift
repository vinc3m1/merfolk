// The mindmap lexer and parser: internal. Port changes line by line to MindmapParser.kt.
//
// After Mermaid 12.2.0's mindmap.jison (diagrams/mindmap/parser/) and MindmapDB (mindmapDb.ts), and
// obsidianmd/pele@3a2f075 (1.13.0), src/diagrams/common/outline.ts, which reproduces that grammar's
// lexer and parser by hand. Mermaid: MIT License, Copyright (c) 2014 - 2022 Knut Sveidqvist; Pele:
// MIT License, Copyright (c) 2026 kepano; the full notices are in THIRD_PARTY_NOTICES.md. merfolk's
// changes: merfolk's diagnostics, statement spans, limits and lenient mode.
//
// The lexer tries Mermaid's rules in their order at each position (Jison takes the first rule that
// matches, not the longest), in the states Mermaid has: INITIAL, NODE (inside brackets), NSTR and
// NSTR2 (a `"…"` or `"`…`"` label), CLASS (after `:::`) and ICON (after `::icon(`). Quirks kept,
// because Mermaid accepts and rejects by them:
// - White space that ends in a line break is a SPACELINE (`[\s]+[\n]`, so `\n\n` is one too), a single
//   line break an NL, other white space a SPACELIST (the indentation). A SPACELINE can end a statement
//   or be one, and a statement needs a stop after it: a blank line right after `mindmap` is a syntax
//   error.
// - A node id runs to the next `(`, `[`, `)`, `{`, `}` or line break: trailing white space and a `%%`
//   later on the line are part of it.
// - `mindmap` is a keyword anywhere a token starts, ASCII letters in any case, then `\b`.
// - Each statement needs a line break (or the end) after it, and a decoration (`::icon(…)`,
//   `:::class`) changes the node added last, wherever it is in the tree.
//
// Mermaid's kanban.jison is this grammar with `kanban` for `mindmap` and shape data: `@{` where a
// token starts (its first rule) opens the shapeData state (`[^}^"]+` runs, `"` opening shapeDataStr,
// `}` closing it without a token), and a node id also stops at `@`. The lexer takes `kanban` for it;
// KanbanParser.swift parses its tokens.

/// The mindmap's tokens, as Mermaid's lexer names them.
enum MindmapTok {
    static let spaceline = 0
    static let nl = 1
    static let eof = 2
    static let mindmap = 3
    static let spacelist = 4
    static let icon = 5
    static let cssClass = 6
    static let nodeDstart = 7
    static let nodeId = 8
    static let nodeDescr = 9
    static let nodeDend = 10
    /// A character no rule matches (Mermaid's lexical error).
    static let error = 11
    /// Past the last token: Jison's end of input after the `EOF` token.
    static let end = 12
    /// Kanban only: `@{`, the shape data's first SHAPE_DATA token (Jison's text for it is empty).
    static let shapeDataStart = 13
    /// Kanban only: a SHAPE_DATA token of the block, a run outside quotes or a `"`, as written.
    static let shapeData = 14
    /// Kanban only: a SHAPE_DATA token inside quotes, which Mermaid joins with each line break and the white space after it as `<br/>`.
    static let shapeDataStr = 15
    /// Kanban only: the `}` that closes the block. Jison gives it no token; merfolk keeps it for spans.
    static let shapeDataEnd = 16
}

/// The tokens of one text: `types`, `starts` and `ends` in parallel. `endState` is the lexer's state at
/// the end of the input: `MindmapLexer.initial` unless the input ended inside brackets, a string or an icon.
struct MindmapTokens {
    let types: [Int]
    let starts: [Int]
    let ends: [Int]
    let endState: Int

    var size: Int { types.count }
}

struct MindmapLexer {
    static let initial = 0
    static let node = 1
    static let nstr = 2
    static let nstr2 = 3
    static let cssClass = 4
    static let icon = 5
    static let shapeData = 6
    static let shapeDataStr = 7

    private let text: [UInt16]
    private let n: Int
    private let kanban: Bool
    private let keyword: String
    private var types: [Int] = []
    private var starts: [Int] = []
    private var ends: [Int] = []

    init(_ text: [UInt16], kanban: Bool = false) {
        self.text = text
        n = text.count
        self.kanban = kanban
        keyword = kanban ? "kanban" : "mindmap"
    }

    private mutating func put(_ type: Int, _ start: Int, _ end: Int) {
        types.append(type)
        starts.append(start)
        ends.append(end)
    }

    private func at(_ i: Int) -> Int { i >= 0 && i < n ? Int(text[i]) : -1 }

    /// `word` (lower case) at `p` in ASCII letters of any case (Jison's case-insensitive rules).
    private func letters(_ p: Int, _ word: String) -> Bool {
        let w = Array(word.utf16)
        if p < 0 || p + w.count > n { return false }
        for k in 0..<w.count {
            var c = text[p + k]
            if c >= 128 { return false }
            if c >= ch("A") && c <= ch("Z") { c += 32 }
            if c != w[k] { return false }
        }
        return true
    }

    /// The end of `.+` from `p` (to the next line terminator JavaScript's `.` stops at), or -1 for none.
    private func dotLine(_ p: Int) -> Int {
        var e = p
        while e < n && !CharClasses.isDotLineEnd(text[e]) { e += 1 }
        return e > p ? e : -1
    }

    private func upTo(_ c: UInt16, _ p: Int) -> Int {
        var e = p
        while e < n && text[e] != c { e += 1 }
        return e
    }

    /// A character no rule matches at `p`, where Mermaid's lexer throws: an `error` token, then lexing
    /// goes on at the next line break in the INITIAL state (for lenient mode; strict mode stops at the
    /// first problem). Returns where to go on.
    private mutating func error(_ p: Int) -> Int {
        put(MindmapTok.error, p, p + 1)
        var nl = p + 1
        while nl < n && text[nl] != ch("\n") { nl += 1 }
        return nl
    }

    private static func isIdStop(_ c: UInt16) -> Bool {
        c == ch("(") || c == ch("[") || c == ch("\n") || c == ch(")") || c == ch("{") || c == ch("}")
    }

    mutating func tokenize() -> MindmapTokens {
        var state = MindmapLexer.initial
        var p = 0
        let colon = Int(ch(":"))
        while p < n {
            let c = text[p]
            let d = at(p + 1)
            switch state {
            case MindmapLexer.initial:
                var w = p
                while w < n && CharClasses.isJsSpace(text[w]) { w += 1 }
                let kw = keyword.utf16.count
                if kanban && c == ch("@") && d == Int(ch("{")) {
                    // `\@\{`, kanban.jison's first rule.
                    put(MindmapTok.shapeDataStart, p, p + 2)
                    p += 2
                    state = MindmapLexer.shapeData
                } else if at(w) == Int(ch("%")) && at(w + 1) == Int(ch("%")) {
                    // `\s*%%.*`
                    var e = w
                    while e < n && !CharClasses.isDotLineEnd(text[e]) { e += 1 }
                    put(MindmapTok.spaceline, p, e)
                    p = e
                } else if letters(p, keyword) && (p + kw >= n || !CharClasses.isWord(text[p + kw])) {
                    put(MindmapTok.mindmap, p, p + kw)
                    p += kw
                } else if c == ch(":") && d == colon && at(p + 2) == colon {
                    p += 3
                    state = MindmapLexer.cssClass
                } else if c == ch(":") && d == colon && letters(p + 2, "icon") && at(p + 6) == Int(ch("(")) {
                    p += 7
                    state = MindmapLexer.icon
                } else if w > p {
                    // `[\s]+[\n]` (to the last line break of the run, at least two characters), else
                    // `[\n]+` (one: a second would have made the first rule match), else `[\s]+`.
                    var last = -1
                    var k = w - 1
                    while k > p {
                        if text[k] == ch("\n") {
                            last = k
                            break
                        }
                        k -= 1
                    }
                    if last > p {
                        put(MindmapTok.spaceline, p, last + 1)
                        p = last + 1
                    } else if c == ch("\n") {
                        put(MindmapTok.nl, p, p + 1)
                        p += 1
                    } else {
                        put(MindmapTok.spacelist, p, w)
                        p = w
                    }
                } else if (c == ch("-") && d == Int(ch(")"))) || (c == ch("(") && (d == Int(ch("-")) || d == Int(ch("("))))
                    || ((c == ch(")") || c == ch("{")) && d == Int(c))
                {
                    put(MindmapTok.nodeDstart, p, p + 2)
                    p += 2
                    state = MindmapLexer.node
                } else if c == ch(")") || c == ch("(") || c == ch("[") {
                    put(MindmapTok.nodeDstart, p, p + 1)
                    p += 1
                    state = MindmapLexer.node
                } else if c != ch("{") && c != ch("}") && !(kanban && c == ch("@")) {
                    // `[^\(\[\n\)\{\}]+` (kanban: `[^\(\[\n\)\{\}@]+`)
                    var e = p
                    while e < n && !MindmapLexer.isIdStop(text[e]) && !(kanban && text[e] == ch("@")) { e += 1 }
                    put(MindmapTok.nodeId, p, e)
                    p = e
                } else {
                    p = error(p)
                }
            case MindmapLexer.node:
                if c == ch("\"") {
                    if d == Int(ch("`")) {
                        p += 2
                        state = MindmapLexer.nstr2
                    } else {
                        p += 1
                        state = MindmapLexer.nstr
                    }
                } else if c == ch(")") || c == ch("(") {
                    let e = (d == Int(c) || (c == ch("(") && d == Int(ch("-")))) ? p + 2 : p + 1
                    put(MindmapTok.nodeDend, p, e)
                    p = e
                    state = MindmapLexer.initial
                } else if c == ch("]") {
                    put(MindmapTok.nodeDend, p, p + 1)
                    p += 1
                    state = MindmapLexer.initial
                } else if (c == ch("}") && d == Int(ch("}"))) || (c == ch("-") && d == Int(ch(")"))) {
                    put(MindmapTok.nodeDend, p, p + 2)
                    p += 2
                    state = MindmapLexer.initial
                } else if c == ch("}") {
                    // `.+(?!\(\()`: a lone `}` takes the rest of its line.
                    let e = dotLine(p)
                    if e < 0 {
                        p = error(p)
                        state = MindmapLexer.initial
                    } else {
                        put(MindmapTok.nodeDescr, p, e)
                        p = e
                    }
                } else {
                    // `[^\)\]\(\}]+`, line breaks included.
                    var e = p
                    while e < n && text[e] != ch(")") && text[e] != ch("]") && text[e] != ch("(") && text[e] != ch("}") { e += 1 }
                    put(MindmapTok.nodeDescr, p, e)
                    p = e
                }
            case MindmapLexer.nstr:
                if c == ch("\"") {
                    p += 1
                    state = MindmapLexer.node
                } else {
                    let e = upTo(ch("\""), p)
                    put(MindmapTok.nodeDescr, p, e)
                    p = e
                }
            case MindmapLexer.nstr2:
                if c == ch("`") && d == Int(ch("\"")) {
                    p += 2
                    state = MindmapLexer.node
                } else if c != ch("`") && c != ch("\"") {
                    var e = p
                    while e < n && text[e] != ch("`") && text[e] != ch("\"") { e += 1 }
                    put(MindmapTok.nodeDescr, p, e)
                    p = e
                } else {
                    p = error(p)
                    state = MindmapLexer.initial
                }
            case MindmapLexer.cssClass:
                let e = dotLine(p)
                if e >= 0 {
                    put(MindmapTok.cssClass, p, e)
                    p = e
                    state = MindmapLexer.initial
                } else if c == ch("\n") {
                    p += 1
                    state = MindmapLexer.initial
                } else {
                    p = error(p)
                    state = MindmapLexer.initial
                }
            case MindmapLexer.shapeData:
                if c == ch("\"") {
                    put(MindmapTok.shapeData, p, p + 1)
                    p += 1
                    state = MindmapLexer.shapeDataStr
                } else if c == ch("}") {
                    put(MindmapTok.shapeDataEnd, p, p + 1)
                    p += 1
                    state = MindmapLexer.initial
                } else if c != ch("^") {
                    // `[^}^"]+`
                    var e = p
                    while e < n && text[e] != ch("}") && text[e] != ch("^") && text[e] != ch("\"") { e += 1 }
                    put(MindmapTok.shapeData, p, e)
                    p = e
                } else {
                    p = error(p)
                    state = MindmapLexer.initial
                }
            case MindmapLexer.shapeDataStr:
                if c == ch("\"") {
                    put(MindmapTok.shapeData, p, p + 1)
                    p += 1
                    state = MindmapLexer.shapeData
                } else {
                    let e = upTo(ch("\""), p)
                    put(MindmapTok.shapeDataStr, p, e)
                    p = e
                }
            default: // ICON
                if c == ch(")") {
                    p += 1
                    state = MindmapLexer.initial
                } else {
                    let e = upTo(ch(")"), p)
                    put(MindmapTok.icon, p, e)
                    p = e
                }
            }
        }
        // Jison's `<<EOF>>` rule is the INITIAL state's only: in another state the input just ends.
        if state == MindmapLexer.initial { put(MindmapTok.eof, n, n) }
        put(MindmapTok.end, n, n)
        return MindmapTokens(types: types, starts: starts, ends: ends, endState: state)
    }
}

/// Parses a mindmap as Mermaid's grammar does and applies each statement as MindmapDB's addNode and
/// decorateNode do: a node's parent is the last node before it with a smaller level (the root has
/// level 0, the others their indentation less the root's); a node with none is a second root, which
/// Mermaid rejects; a decoration before any node is a TypeError in Mermaid.
final class MindmapParser {
    private let ctx: ParseContext
    private let text: [UInt16]
    private var tokens = MindmapTokens(types: [], starts: [], ends: [], endState: 0)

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
        var lexer = MindmapLexer(text)
        tokens = lexer.tokenize()
        var i = header()
        while !ctx.stopped {
            if !ctx.charge(1) { break }
            let t = type(i)
            if t == MindmapTok.end {
                if tokens.endState != MindmapLexer.initial { problem(i, "") }
                break
            }
            i = statement(i)
        }
        if ctx.stopped && ctx.rejected { return ctx.result(nil) }
        return ctx.result(.mindmap(model(reader, section)))
    }

    // MARK: Tokens

    private func type(_ i: Int) -> Int { i >= 0 && i < tokens.size ? tokens.types[i] : MindmapTok.end }

    private func start(_ i: Int) -> Int { i >= 0 && i < tokens.size ? tokens.starts[i] : text.count }

    private func end(_ i: Int) -> Int { i >= 0 && i < tokens.size ? tokens.ends[i] : text.count }

    private func units(_ s: Int, _ e: Int) -> [UInt16] { text.checkedSlice(s, e, fault: &ctx.fault) }

    private func tokenUnits(_ i: Int) -> [UInt16] { units(start(i), end(i)) }

    private func tokenText(_ i: Int) -> String { utf16String(tokenUnits(i)) }

    private func isStop(_ t: Int) -> Bool { t == MindmapTok.spaceline || t == MindmapTok.nl || t == MindmapTok.eof }

    /// The first index of `needle` in `[from, to)`, or -1.
    private func find(_ needle: String, _ from: Int, _ to: Int) -> Int {
        let k = MermaidSource.indexOf(text, needle, from)
        return k >= from && k < to ? k : -1
    }

    private func hasComment(_ i: Int) -> Bool { find("%%", start(i), end(i)) >= 0 }

    private func hasNewline(_ i: Int) -> Bool { find("\n", start(i), end(i)) >= 0 }

    private func describe(_ i: Int) -> String {
        switch type(i) {
        case MindmapTok.nl: return "a line break"
        case MindmapTok.spaceline: return hasComment(i) ? "a comment" : "a blank line"
        case MindmapTok.eof, MindmapTok.end: return "the end of the input"
        case MindmapTok.spacelist: return "white space"
        default: return "'" + ctx.quote(tokenUnits(i)) + "'"
        }
    }

    /// The stop (or the end) of the line token `i` is on: where lenient mode goes on after a problem.
    private func lineEndToken(_ i: Int) -> Int {
        var k = i
        while true {
            let t = type(k)
            if t == MindmapTok.end || t == MindmapTok.eof || t == MindmapTok.nl { return k }
            // A SPACELINE with a line break in it; a comment alone runs to the line break that follows.
            if t == MindmapTok.spaceline && hasNewline(k) { return k }
            k += 1
        }
    }

    /// Reports what is wrong at token `i` (`message` for a token the grammar does not allow), as a
    /// strict-mode error or a lenient warning.
    private func problem(_ i: Int, _ message: String) {
        let t = type(i)
        if t == MindmapTok.error {
            let s = start(i)
            ctx.problem(.unrecognizedText, "Unrecognized text '" + utf16String(units(s, s + 1)) + "'", s, s + 1)
        } else if t == MindmapTok.end && tokens.endState != MindmapLexer.initial {
            // The input ended in a state with no `<<EOF>>` rule: inside brackets, a string or an icon.
            let what: String
            switch tokens.endState {
            case MindmapLexer.nstr: what = "A quoted text is not closed with '\"'"
            case MindmapLexer.nstr2: what = "A Markdown text is not closed with '`\"'"
            case MindmapLexer.icon: what = "An icon is not closed with ')'"
            default: what = "A node's text is not closed with a bracket"
            }
            var s = i - 1
            while s > 0 && type(s) != MindmapTok.nodeDstart && type(s) != MindmapTok.nl && type(s) != MindmapTok.spaceline { s -= 1 }
            let from = s >= 0 && type(s) == MindmapTok.nodeDstart ? start(s) : s >= 0 ? end(s) : 0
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
        if t == MindmapTok.end {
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
        if t == MindmapTok.end || t == MindmapTok.eof { return false }
        let nl = find("\n", start(i), end(i))
        return nl >= 0 && nl < ctx.virtualNewline
    }

    // MARK: Grammar

    /// `spaceLines? MINDMAP NL?`: the index of the first statement token.
    private func header() -> Int {
        var i = 0
        if type(0) == MindmapTok.spaceline {
            i += 1
            while type(i) == MindmapTok.spaceline || type(i) == MindmapTok.nl { i += 1 }
        }
        if type(i) != MindmapTok.mindmap {
            // Mermaid's detector takes `mindmapX`; its lexer does not.
            problem(i, "Expected 'mindmap', found \(describe(i))")
            return skip(i, i)
        }
        let keyword = i
        i += 1
        if type(i) == MindmapTok.nl {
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
        let indented = type(i) == MindmapTok.spacelist
        if indented {
            level = end(i) - start(i)
            i += 1
        }
        let t = type(i)
        if t == MindmapTok.nodeId || t == MindmapTok.nodeDstart {
            let nodeStart = start(i)
            var id: [UInt16]?
            if t == MindmapTok.nodeId {
                id = tokenUnits(i)
                i += 1
            }
            let descr: [UInt16]
            var shape = MindmapShape.defaultShape
            if type(i) == MindmapTok.nodeDstart {
                let opener = tokenText(i)
                i += 1
                if type(i) != MindmapTok.nodeDescr {
                    problem(i, "Expected the node's text after '\(opener)', found \(describe(i))")
                    return skip(first, i)
                }
                descr = tokenUnits(i)
                i += 1
                if type(i) != MindmapTok.nodeDend {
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
        if t == MindmapTok.icon || t == MindmapTok.cssClass {
            let value = tokenText(i)
            i += 1
            if !isStop(type(i)) {
                problem(i, "Expected a line break after the decoration, found \(describe(i))")
                return skip(first, i)
            }
            if nodes.isEmpty {
                let what = t == MindmapTok.icon ? "An icon" : "A class"
                ctx.problem(MindmapFamily.decorationWithoutNode, "\(what) needs a node before it", start(first), end(i - 1))
                return skipStatement(first, i)
            }
            let last = nodes.count - 1
            let node = nodes[last]
            nodes[last] = t == MindmapTok.icon ? node.decorated(value, node.cssClass) : node.decorated(node.icon, value)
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
        if t == MindmapTok.spaceline {
            // A blank line (or a comment) as a statement needs a stop after it: so Mermaid rejects a
            // blank line right after `mindmap`. Lenient mode goes on with the next statement.
            if !isStop(type(i + 1)) {
                let afterHeader = i > 0 && (type(i - 1) == MindmapTok.mindmap || type(i - 1) == MindmapTok.nl)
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
        while type(i) == MindmapTok.nl || type(i) == MindmapTok.eof { i += 1 }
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
                "A mindmap has one root: '\(ctx.quote(MindmapFamily.oneLine(descr)))' is not indented more than the root",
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
            maxNodeWidth: section.maxNodeWidth ?? MindmapModel.defaultMaxNodeWidth, colorByDepth: byDepth
        )
    }
}
