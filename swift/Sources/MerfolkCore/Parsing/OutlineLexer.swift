// The lexer of the mindmap and kanban grammars: internal. Port changes line by line to
// OutlineLexer.kt. Named after Pele's outline.ts, which reproduces both by hand.
//
// After Mermaid 12.2.0's mindmap.jison and kanban.jison (diagrams/mindmap/parser/ and
// diagrams/kanban/parser/), and obsidianmd/pele@3a2f075 (1.13.0), src/diagrams/common/outline.ts,
// which reproduces the mindmap grammar's lexer and parser by hand. Mermaid: MIT License, Copyright (c)
// 2014 - 2022 Knut Sveidqvist; Pele: MIT License, Copyright (c) 2026 kepano; the full notices are in
// THIRD_PARTY_NOTICES.md. merfolk's changes: the token for shape data's closing `}`, for statement
// spans.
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
// MindmapParser.swift and KanbanParser.swift parse its tokens.

/// The mindmap and kanban tokens, as Mermaid's lexers name them.
enum OutlineTok {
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
/// the end of the input: `OutlineLexer.initial` unless the input ended inside brackets, a string or an icon.
struct OutlineTokens {
    let types: [Int]
    let starts: [Int]
    let ends: [Int]
    let endState: Int

    var size: Int { types.count }
}

struct OutlineLexer {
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
        put(OutlineTok.error, p, p + 1)
        var nl = p + 1
        while nl < n && text[nl] != ch("\n") { nl += 1 }
        return nl
    }

    private static func isIdStop(_ c: UInt16) -> Bool {
        c == ch("(") || c == ch("[") || c == ch("\n") || c == ch(")") || c == ch("{") || c == ch("}")
    }

    mutating func tokenize() -> OutlineTokens {
        var state = OutlineLexer.initial
        var p = 0
        let colon = Int(ch(":"))
        while p < n {
            let c = text[p]
            let d = at(p + 1)
            switch state {
            case OutlineLexer.initial:
                var w = p
                while w < n && CharClasses.isJsSpace(text[w]) { w += 1 }
                let kw = keyword.utf16.count
                if kanban && c == ch("@") && d == Int(ch("{")) {
                    // `\@\{`, kanban.jison's first rule.
                    put(OutlineTok.shapeDataStart, p, p + 2)
                    p += 2
                    state = OutlineLexer.shapeData
                } else if at(w) == Int(ch("%")) && at(w + 1) == Int(ch("%")) {
                    // `\s*%%.*`
                    var e = w
                    while e < n && !CharClasses.isDotLineEnd(text[e]) { e += 1 }
                    put(OutlineTok.spaceline, p, e)
                    p = e
                } else if letters(p, keyword) && (p + kw >= n || !CharClasses.isWord(text[p + kw])) {
                    put(OutlineTok.mindmap, p, p + kw)
                    p += kw
                } else if c == ch(":") && d == colon && at(p + 2) == colon {
                    p += 3
                    state = OutlineLexer.cssClass
                } else if c == ch(":") && d == colon && letters(p + 2, "icon") && at(p + 6) == Int(ch("(")) {
                    p += 7
                    state = OutlineLexer.icon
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
                        put(OutlineTok.spaceline, p, last + 1)
                        p = last + 1
                    } else if c == ch("\n") {
                        put(OutlineTok.nl, p, p + 1)
                        p += 1
                    } else {
                        put(OutlineTok.spacelist, p, w)
                        p = w
                    }
                } else if (c == ch("-") && d == Int(ch(")"))) || (c == ch("(") && (d == Int(ch("-")) || d == Int(ch("("))))
                    || ((c == ch(")") || c == ch("{")) && d == Int(c))
                {
                    put(OutlineTok.nodeDstart, p, p + 2)
                    p += 2
                    state = OutlineLexer.node
                } else if c == ch(")") || c == ch("(") || c == ch("[") {
                    put(OutlineTok.nodeDstart, p, p + 1)
                    p += 1
                    state = OutlineLexer.node
                } else if c != ch("{") && c != ch("}") && !(kanban && c == ch("@")) {
                    // `[^\(\[\n\)\{\}]+` (kanban: `[^\(\[\n\)\{\}@]+`)
                    var e = p
                    while e < n && !OutlineLexer.isIdStop(text[e]) && !(kanban && text[e] == ch("@")) { e += 1 }
                    put(OutlineTok.nodeId, p, e)
                    p = e
                } else {
                    p = error(p)
                }
            case OutlineLexer.node:
                if c == ch("\"") {
                    if d == Int(ch("`")) {
                        p += 2
                        state = OutlineLexer.nstr2
                    } else {
                        p += 1
                        state = OutlineLexer.nstr
                    }
                } else if c == ch(")") || c == ch("(") {
                    let e = (d == Int(c) || (c == ch("(") && d == Int(ch("-")))) ? p + 2 : p + 1
                    put(OutlineTok.nodeDend, p, e)
                    p = e
                    state = OutlineLexer.initial
                } else if c == ch("]") {
                    put(OutlineTok.nodeDend, p, p + 1)
                    p += 1
                    state = OutlineLexer.initial
                } else if (c == ch("}") && d == Int(ch("}"))) || (c == ch("-") && d == Int(ch(")"))) {
                    put(OutlineTok.nodeDend, p, p + 2)
                    p += 2
                    state = OutlineLexer.initial
                } else if c == ch("}") {
                    // `.+(?!\(\()`: a lone `}` takes the rest of its line.
                    let e = dotLine(p)
                    if e < 0 {
                        p = error(p)
                        state = OutlineLexer.initial
                    } else {
                        put(OutlineTok.nodeDescr, p, e)
                        p = e
                    }
                } else {
                    // `[^\)\]\(\}]+`, line breaks included.
                    var e = p
                    while e < n && text[e] != ch(")") && text[e] != ch("]") && text[e] != ch("(") && text[e] != ch("}") { e += 1 }
                    put(OutlineTok.nodeDescr, p, e)
                    p = e
                }
            case OutlineLexer.nstr:
                if c == ch("\"") {
                    p += 1
                    state = OutlineLexer.node
                } else {
                    let e = upTo(ch("\""), p)
                    put(OutlineTok.nodeDescr, p, e)
                    p = e
                }
            case OutlineLexer.nstr2:
                if c == ch("`") && d == Int(ch("\"")) {
                    p += 2
                    state = OutlineLexer.node
                } else if c != ch("`") && c != ch("\"") {
                    var e = p
                    while e < n && text[e] != ch("`") && text[e] != ch("\"") { e += 1 }
                    put(OutlineTok.nodeDescr, p, e)
                    p = e
                } else {
                    p = error(p)
                    state = OutlineLexer.initial
                }
            case OutlineLexer.cssClass:
                let e = dotLine(p)
                if e >= 0 {
                    put(OutlineTok.cssClass, p, e)
                    p = e
                    state = OutlineLexer.initial
                } else if c == ch("\n") {
                    p += 1
                    state = OutlineLexer.initial
                } else {
                    p = error(p)
                    state = OutlineLexer.initial
                }
            case OutlineLexer.shapeData:
                if c == ch("\"") {
                    put(OutlineTok.shapeData, p, p + 1)
                    p += 1
                    state = OutlineLexer.shapeDataStr
                } else if c == ch("}") {
                    put(OutlineTok.shapeDataEnd, p, p + 1)
                    p += 1
                    state = OutlineLexer.initial
                } else if c != ch("^") {
                    // `[^}^"]+`
                    var e = p
                    while e < n && text[e] != ch("}") && text[e] != ch("^") && text[e] != ch("\"") { e += 1 }
                    put(OutlineTok.shapeData, p, e)
                    p = e
                } else {
                    p = error(p)
                    state = OutlineLexer.initial
                }
            case OutlineLexer.shapeDataStr:
                if c == ch("\"") {
                    put(OutlineTok.shapeData, p, p + 1)
                    p += 1
                    state = OutlineLexer.shapeData
                } else {
                    let e = upTo(ch("\""), p)
                    put(OutlineTok.shapeDataStr, p, e)
                    p = e
                }
            default: // ICON
                if c == ch(")") {
                    p += 1
                    state = OutlineLexer.initial
                } else {
                    let e = upTo(ch(")"), p)
                    put(OutlineTok.icon, p, e)
                    p = e
                }
            }
        }
        // Jison's `<<EOF>>` rule is the INITIAL state's only: in another state the input just ends.
        if state == OutlineLexer.initial { put(OutlineTok.eof, n, n) }
        put(OutlineTok.end, n, n)
        return OutlineTokens(types: types, starts: starts, ends: ends, endState: state)
    }
}
