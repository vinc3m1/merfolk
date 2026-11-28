// The block diagram lexer: internal. Port changes line by line to BlockLexer.kt.
//
// After Mermaid 12.2.0's block.jison (diagrams/block/parser/block.jison, MIT, Copyright (c) 2014 -
// 2022 Knut Sveidqvist) as its compiled lexer has the rules: in each state the rules are tried in
// their order and the first that matches wins; a string rule that ends in a word character has `\b`
// after it (`block\b`, `space\b`, `default\b`), as Jison's lexer generator adds; the INITIAL rules
// are tried in every exclusive state's place only in INITIAL. Checked against obsidianmd/pele@3a2f075's
// hand-written lexer (src/diagrams/block/lexer.ts, MIT, Copyright (c) 2026 kepano). See
// THIRD_PARTY_NOTICES.md.
//
// Quirks kept, because Mermaid's lexer has them:
// - White space, line breaks included, is skipped before every INITIAL token, so a line break never
//   ends a statement, and a node id stops at `(`, `[`, `-`, `)`, `{`, `}`, `<`, `>`, `:`, `=` and
//   white space only: `a;`, `~~~`, `x` and `.` are ids, and `x--x` is the id `x` and a link.
// - A label must be a quoted string right after its opening bracket, and the closing bracket right
//   after the closing quote; a Markdown string (`"` then a backtick) is `MD_STR`, which no rule of the
//   grammar takes; an empty string gives no `STR` token at all.
// - `accTitle:` and `accDescr:` are tokens the grammar has no place for; `accDescr {` … `}` gives none.
// - A block arrow's directions keep the white space after them (`right ` is not `right`).
//
// It reads the entity-encoded text (Mermaid's encodeEntities: `#amp;` is `ﬂ°amp¶ß`).

enum BlockTok {
    static let endInput = 0 // Jison's $end
    static let error = 1 // no rule matches: Mermaid's lexical error
    static let key = 2 // BLOCK_DIAGRAM_KEY: `block-beta` or `block`
    static let idBlock = 3 // `block:`
    static let columns = 4
    static let mdStr = 5
    static let str = 6
    static let spaceBlock = 7
    static let `default` = 8
    static let linkStyle = 9
    static let interpolate = 10
    static let classDef = 11
    static let defaultClassDefId = 12
    static let classDefId = 13
    static let classDefStyleOpts = 14
    static let `class` = 15
    static let classEntityIds = 16
    static let styleClass = 17
    static let style = 18
    static let styleEntityIds = 19
    static let styleDefinitionData = 20
    static let accTitle = 21
    static let accTitleValue = 22
    static let accDescr = 23
    static let accDescrValue = 24
    static let accDescrMultilineValue = 25
    static let end = 26 // `end`
    static let nodeDStart = 27
    static let nodeDEnd = 28
    static let blockArrowStart = 29
    static let blockArrowEnd = 30
    static let dir = 31
    static let nodeId = 32
    static let link = 33
    static let startLink = 34
    static let linkLabel = 35
    static let size = 36
    static let eof = 37 // the grammar's EOF: the `<<EOF>>` rule
}

/// One token: its `type`, where it is in the encoded text, and its `value` (Mermaid's `yytext` after the rule's action).
struct BlockToken {
    let type: Int
    let start: Int
    let end: Int
    let value: [UInt16]
}

/// Mermaid's block lexer over `t`, pulled one token at a time (`next`), as Jison's parser pulls them.
/// `restart` starts again in the INITIAL state at a position, for lenient mode's recovery.
final class BlockLexer {
    private let t: [UInt16]
    private let n: Int
    private var p = 0
    private var done = false

    // The condition stack: INITIAL at the bottom, as Jison's.
    private var stack: [Int] = [BlockLexer.initialState]

    private var state: Int { stack.last ?? BlockLexer.initialState }

    init(_ t: [UInt16]) {
        self.t = t
        n = t.count
    }

    private func push(_ s: Int) { stack.append(s) }

    // Jison's popState never pops the last state.
    private func pop() {
        if stack.count > 1 { stack.removeLast() }
    }

    /// Starts again at `at` in the INITIAL state.
    func restart(_ at: Int) {
        p = at > n ? n : at
        stack = [BlockLexer.initialState]
        done = false
    }

    /// What a rule gave: a token, nothing (white space, a state push), or no match.
    private enum Step {
        case token(BlockToken)
        case skip
        case none
    }

    /// The next token; after `BlockTok.endInput` or `BlockTok.error`, the same again.
    func next() -> BlockToken {
        while true {
            if done { return BlockToken(type: BlockTok.endInput, start: n, end: n, value: []) }
            if p >= n { done = true }
            let step: Step
            switch state {
            case BlockLexer.initialState: step = initial()
            case BlockLexer.stringState: step = string()
            case BlockLexer.mdStringState: step = mdString()
            case BlockLexer.nodeState: step = node()
            case BlockLexer.blockArrowState: step = blockArrow()
            case BlockLexer.arrowDirState: step = arrowDir()
            case BlockLexer.linkLabelState: step = linkLabel()
            case BlockLexer.classDefState: step = classDef()
            case BlockLexer.classDefIdState: step = restOfLine(BlockTok.classDefStyleOpts)
            case BlockLexer.classState: step = idList(BlockTok.classEntityIds, BlockLexer.classStyleState)
            case BlockLexer.classStyleState: step = restOfLine(BlockTok.styleClass)
            case BlockLexer.styleStmntState: step = idList(BlockTok.styleEntityIds, BlockLexer.styleDefinitionState)
            case BlockLexer.styleDefinitionState: step = restOfLine(BlockTok.styleDefinitionData)
            case BlockLexer.accTitleState: step = restOfLine(BlockTok.accTitleValue)
            case BlockLexer.accDescrState: step = restOfLine(BlockTok.accDescrValue)
            default: step = accDescrBlock()
            }
            switch step {
            case .skip: continue
            case .token(let tok): return tok
            case .none:
                // No rule matched: the end of the input, or Mermaid's lexical error.
                done = true
                if p >= n { return BlockToken(type: BlockTok.endInput, start: n, end: n, value: []) }
                return BlockToken(type: BlockTok.error, start: p, end: p, value: [])
            }
        }
    }

    private func slice(_ s: Int, _ e: Int) -> [UInt16] { s <= e && e <= n ? Array(t[s..<e]) : [] }

    private func emit(_ type: Int, _ end: Int) -> Step { emit(type, end, slice(p, end)) }

    private func emit(_ type: Int, _ end: Int, _ value: [UInt16]) -> Step {
        let tok = BlockToken(type: type, start: p, end: end, value: value)
        p = end
        return .token(tok)
    }

    private func at(_ i: Int) -> UInt16 { i >= 0 && i < n ? t[i] : 0 }

    private func isSpace(_ i: Int) -> Bool { i >= 0 && i < n && CharClasses.isJsSpace(t[i]) }

    private func isWord(_ i: Int) -> Bool { i >= 0 && i < n && CharClasses.isWord(t[i]) }

    private func isDigit(_ i: Int) -> Bool { i >= 0 && i < n && CharClasses.isDigit(t[i]) }

    private func spaces(_ from: Int) -> Int {
        var i = from
        while isSpace(i) { i += 1 }
        return i
    }

    private func digits(_ from: Int) -> Int {
        var i = from
        while isDigit(i) { i += 1 }
        return i
    }

    private func starts(_ word: String, _ i: Int) -> Bool { MermaidSource.startsWith(t, word, i) }

    private func starts(_ word: String) -> Bool { starts(word, p) }

    /// `word` at `p`, then `\b`: the word ends in a word character, so the next must not be one.
    private func keyword(_ word: String) -> Bool { starts(word) && !isWord(p + word.utf16.count) }

    // MARK: INITIAL

    private func initial() -> Step {
        if keyword("block-beta") { return emit(BlockTok.key, p + 10) }
        if starts("block:") { return emit(BlockTok.idBlock, p + 6) }
        if keyword("block") { return emit(BlockTok.key, p + 5) }
        if isSpace(p) {
            p = spaces(p)
            return .skip
        }
        if starts("columns") {
            let s = spaces(p + 7)
            if s > p + 7 {
                if starts("auto", s) && !isWord(s + 4) { return emit(BlockTok.columns, s + 4, Array("-1".utf16)) }
                let d = digits(s)
                if d > s { return emit(BlockTok.columns, d, slice(s, d)) }
            }
        }
        if at(p) == ch("\"") && p < n {
            if at(p + 1) == ch("`") {
                push(BlockLexer.mdStringState)
                p += 2
            } else {
                push(BlockLexer.stringState)
                p += 1
            }
            return .skip
        }
        if starts("space") {
            if at(p + 5) == ch(":") {
                let d = digits(p + 6)
                if d > p + 6 { return emit(BlockTok.spaceBlock, d, slice(p + 6, d)) }
            }
            if !isWord(p + 5) { return emit(BlockTok.spaceBlock, p + 5, Array("1".utf16)) }
        }
        if keyword("default") { return emit(BlockTok.default, p + 7) }
        if keyword("linkStyle") { return emit(BlockTok.linkStyle, p + 9) }
        if keyword("interpolate") { return emit(BlockTok.interpolate, p + 11) }
        if starts("classDef") {
            let s = spaces(p + 8)
            if s > p + 8 {
                push(BlockLexer.classDefState)
                return emit(BlockTok.classDef, s)
            }
        }
        if starts("class") {
            let s = spaces(p + 5)
            if s > p + 5 {
                push(BlockLexer.classState)
                return emit(BlockTok.class, s)
            }
        }
        if starts("style") {
            let s = spaces(p + 5)
            if s > p + 5 {
                push(BlockLexer.styleStmntState)
                return emit(BlockTok.style, s)
            }
        }
        if starts("accTitle") {
            let s = spaces(p + 8)
            if at(s) == ch(":") && s < n {
                push(BlockLexer.accTitleState)
                return emit(BlockTok.accTitle, spaces(s + 1))
            }
        }
        if starts("accDescr") {
            let s = spaces(p + 8)
            if at(s) == ch(":") && s < n {
                push(BlockLexer.accDescrState)
                return emit(BlockTok.accDescr, spaces(s + 1))
            }
            if at(s) == ch("{") && s < n {
                push(BlockLexer.accDescrMultilineState)
                p = spaces(s + 1)
                return .skip
            }
        }
        if keyword("end") { return emit(BlockTok.end, spaces(p + 3)) }
        let open = nodeStart()
        if open > 0 {
            push(BlockLexer.nodeState)
            return emit(BlockTok.nodeDStart, p + open)
        }
        if starts("<[") {
            push(BlockLexer.blockArrowState)
            return emit(BlockTok.blockArrowStart, p + 2)
        }
        var e = p
        while e < n && !stopsId(t[e]) { e += 1 }
        if e > p { return emit(BlockTok.nodeId, e) }
        if p >= n { return emit(BlockTok.eof, n, []) }
        let link = linkEnd(p)
        if link >= 0 { return emit(BlockTok.link, link) }
        let tilde = tildeLinkEnd(p)
        if tilde >= 0 { return emit(BlockTok.link, tilde) }
        let startLink = startLinkEnd(p)
        if startLink >= 0 {
            push(BlockLexer.linkLabelState)
            return emit(BlockTok.startLink, startLink)
        }
        if at(p) == ch(":") && isDigit(p + 1) { return emit(BlockTok.size, digits(p + 1), slice(p + 1, digits(p + 1))) }
        return .none
    }

    /// The length of the INITIAL rules' node start at `p` (`-)`, `(-`, `))`, `)`, `(((`, … `[`), or 0.
    private func nodeStart() -> Int {
        let c = at(p)
        let d = at(p + 1)
        if p >= n { return 0 }
        switch c {
        case ch("-"): return d == ch(")") ? 2 : 0
        case ch("("):
            if d == ch("-") { return 2 }
            if d == ch("(") && at(p + 2) == ch("(") { return 3 }
            if d == ch("(") { return 2 }
            if d == ch("[") { return 2 }
            return 1
        case ch(")"): return d == ch(")") ? 2 : 1
        case ch("{"): return d == ch("{") ? 2 : 1
        case ch(">"): return 1
        case ch("["):
            if d == ch("[") || d == ch("|") || d == ch("(") || d == ch("\\") || d == ch("/") { return 2 }
            return 1
        default: return 0
        }
    }

    /// NODE_ID's `[^\(\[\n\-\)\{\}\s\<\>:=]`: whether `c` ends an id.
    private func stopsId(_ c: UInt16) -> Bool {
        c == ch("(") || c == ch("[") || c == ch("\n") || c == ch("-") || c == ch(")") || c == ch("{") || c == ch("}") || c == ch("<")
            || c == ch(">") || c == ch(":") || c == ch("=") || CharClasses.isJsSpace(c)
    }

    /// The end of a whole link at `from` (with the white space around it), or -1: `\s*[xo<]?--+[-xo>]\s*`,
    /// then `\s*[xo<]?==+[=xo>]\s*`, then `\s*[xo<]?-?\.+-[xo>]?\s*`.
    private func linkEnd(_ from: Int) -> Int {
        let s = spaces(from)
        let q = at(s) == ch("x") || at(s) == ch("o") || at(s) == ch("<") ? s + 1 : s
        if s < n {
            for line in [ch("-"), ch("=")] {
                var k = q
                while at(k) == line && k < n { k += 1 }
                let run = k - q
                if run >= 2 {
                    let c = at(k)
                    if k < n && (c == ch("x") || c == ch("o") || c == ch(">") || (line == ch("=") && c == ch("="))) { return spaces(k + 1) }
                    if run >= 3 { return spaces(k) }
                }
            }
            var k = q
            if at(k) == ch("-") && k < n { k += 1 }
            if at(k) == ch(".") && k < n {
                while at(k) == ch(".") && k < n { k += 1 }
                if at(k) == ch("-") && k < n {
                    k += 1
                    let c = at(k)
                    if k < n && (c == ch("x") || c == ch("o") || c == ch(">")) { k += 1 }
                    return spaces(k)
                }
            }
        }
        return -1
    }

    /// `\s*~~[\~]+\s*` at `from`, or -1.
    private func tildeLinkEnd(_ from: Int) -> Int {
        let s = spaces(from)
        var k = s
        while at(k) == ch("~") && k < n { k += 1 }
        return k - s >= 3 ? spaces(k) : -1
    }

    /// A link before its label at `from`: `\s*[xo<]?--\s*`, `\s*[xo<]?==\s*`, `\s*[xo<]?-\.\s*`; or -1.
    private func startLinkEnd(_ from: Int) -> Int {
        let s = spaces(from)
        if s >= n { return -1 }
        let q = at(s) == ch("x") || at(s) == ch("o") || at(s) == ch("<") ? s + 1 : s
        let a = at(q)
        let b = at(q + 1)
        if q + 1 < n && ((a == ch("-") && b == ch("-")) || (a == ch("=") && b == ch("=")) || (a == ch("-") && b == ch("."))) {
            return spaces(q + 2)
        }
        return -1
    }

    // MARK: Strings

    private func string() -> Step {
        if at(p) == ch("\"") && p < n {
            pop()
            p += 1
            return .skip
        }
        var e = p
        while e < n && t[e] != ch("\"") { e += 1 }
        return emit(BlockTok.str, e)
    }

    private func mdString() -> Step {
        if at(p) != ch("`") && at(p) != ch("\"") && p < n {
            var e = p
            while e < n && t[e] != ch("`") && t[e] != ch("\"") { e += 1 }
            return emit(BlockTok.mdStr, e)
        }
        if at(p) == ch("`") && at(p + 1) == ch("\"") && p + 1 < n {
            pop()
            p += 2
            return .skip
        }
        return .none
    }

    // MARK: Shapes

    private func node() -> Step {
        if p >= n { return .none }
        let c = at(p)
        let d = at(p + 1)
        let two = p + 1 < n
        var len = 0
        switch c {
        case ch("("):
            len = two && d == ch("(") && at(p + 2) == ch("(") && p + 2 < n ? 3 : two && (d == ch("-") || d == ch("(")) ? 2 : 1
        case ch(")"):
            len = two && d == ch(")") && at(p + 2) == ch(")") && p + 2 < n ? 3 : two && (d == ch(")") || d == ch("]")) ? 2 : 1
        case ch("}"): len = two && d == ch("}") ? 2 : 1
        case ch("-"): len = two && d == ch(")") ? 2 : 0
        case ch("]"): len = two && (d == ch("]") || d == ch(")") || d == ch(">")) ? 2 : 1
        case ch("\\"), ch("/"): len = two && d == ch("]") ? 2 : 0
        case ch("\""): len = -1
        default: len = 0
        }
        if len == -1 {
            if two && d == ch("`") {
                push(BlockLexer.mdStringState)
                p += 2
            } else {
                push(BlockLexer.stringState)
                p += 1
            }
            return .skip
        }
        if len == 0 { return .none }
        pop()
        return emit(BlockTok.nodeDEnd, p + len)
    }

    private func blockArrow() -> Step {
        if p >= n { return .none }
        if at(p) == ch("\"") {
            if at(p + 1) == ch("`") && p + 1 < n {
                push(BlockLexer.mdStringState)
                p += 2
            } else {
                push(BlockLexer.stringState)
                p += 1
            }
            return .skip
        }
        if at(p) == ch("]") && at(p + 1) == ch(">") && p + 1 < n {
            let s = spaces(p + 2)
            if at(s) == ch("(") && s < n {
                push(BlockLexer.arrowDirState)
                p = s + 1
                return .skip
            }
        }
        return .none
    }

    private func arrowDir() -> Step {
        if p >= n { return .none }
        let q = at(p) == ch(",") ? p + 1 : p
        let s = spaces(q)
        for dir in BlockLexer.directions where starts(dir, s) {
            let e = spaces(s + dir.utf16.count)
            // yytext.replace(/^,\s*/, ''): a leading comma goes with the white space after it.
            let value = q > p ? slice(s, e) : slice(p, e)
            return emit(BlockTok.dir, e, value)
        }
        if at(p) == ch(")") {
            pop()
            pop()
            return emit(BlockTok.blockArrowEnd, spaces(p + 1), Array("]>".utf16))
        }
        return .none
    }

    private func linkLabel() -> Step {
        if at(p) == ch("\"") && p < n {
            if at(p + 1) == ch("`") && p + 1 < n {
                push(BlockLexer.mdStringState)
                p += 2
                return .skip
            }
            let tok = emit(BlockTok.linkLabel, p + 1)
            push(BlockLexer.stringState)
            return tok
        }
        let e = linkEnd(p)
        if e >= 0 {
            pop()
            return emit(BlockTok.link, e)
        }
        return .none
    }

    // MARK: Statements that read to the end of the line

    private func classDef() -> Step {
        if starts("DEFAULT") {
            let s = spaces(p + 7)
            if s > p + 7 {
                pop()
                push(BlockLexer.classDefIdState)
                return emit(BlockTok.defaultClassDefId, s)
            }
        }
        var w = p
        while isWord(w) { w += 1 }
        if w == p { return .none }
        let s = spaces(w)
        if s == w { return .none }
        pop()
        push(BlockLexer.classDefIdState)
        return emit(BlockTok.classDefId, s)
    }

    /// `(\w+)+((,\s*\w+)*)`, then the state `next`.
    private func idList(_ type: Int, _ next: Int) -> Step {
        var w = p
        while isWord(w) { w += 1 }
        if w == p { return .none }
        var e = w
        while at(e) == ch(",") && e < n {
            let s = spaces(e + 1)
            var k = s
            while isWord(k) { k += 1 }
            if k == s { break }
            e = k
        }
        pop()
        push(next)
        return emit(type, e)
    }

    /// `[^\n]*`, which may be empty, then back to the state before.
    private func restOfLine(_ type: Int) -> Step {
        let e = MermaidLexing.lineEnd(t, p)
        pop()
        return emit(type, e)
    }

    private func accDescrBlock() -> Step {
        if at(p) == ch("}") && p < n {
            pop()
            p += 1
            return .skip
        }
        return emit(BlockTok.accDescrMultilineValue, MermaidLexing.blockValueEnd(t, p))
    }

    private static let initialState = 0
    private static let stringState = 1
    private static let mdStringState = 2
    private static let nodeState = 3
    private static let blockArrowState = 4
    private static let arrowDirState = 5
    private static let linkLabelState = 6
    private static let classDefState = 7
    private static let classDefIdState = 8
    private static let classState = 9
    private static let classStyleState = 10
    private static let styleStmntState = 11
    private static let styleDefinitionState = 12
    private static let accTitleState = 13
    private static let accDescrState = 14
    private static let accDescrMultilineState = 15

    /// The block arrow's direction rules, in their order.
    private static let directions = ["right", "left", "x", "y", "up", "down"]
}
