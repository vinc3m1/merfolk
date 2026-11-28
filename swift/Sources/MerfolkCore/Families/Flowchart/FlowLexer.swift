/// Token types, named after the tokens in Mermaid's flow.jison where there is one. The names are
/// kept as jison and Kotlin write them, so token dumps match across the two languages.
enum Tok: CaseIterable {
    case EOF, ERROR
    case NEWLINE, SPACE, SEMI

    // Header.
    case GRAPH, DIR, NODIR, DIR_ERROR

    // Tokens that make up a node id (Mermaid's idStringToken).
    case NODE_STRING, NUM, MINUS, DOWN, DEFAULT, COMMA, COLON, AMP, BRKT, MULT, UNICODE_TEXT

    // Links.
    case LINK, START_LINK, EDGE_TEXT, LINK_ID

    // Shapes and labels.
    case SQS, SQE, PS, PE, STADIUMSTART, STADIUMEND, DIAMOND_START, DIAMOND_STOP, PIPE, TEXT, STR
    case MD_START, MD_STR
    case DOUBLECIRCLESTART, DOUBLECIRCLEEND, ELLIPSE_START, ELLIPSE_END, SUBROUTINESTART, SUBROUTINEEND
    case CYLINDERSTART, CYLINDEREND, TRAPSTART, INVTRAPSTART, TRAPEND, INVTRAPEND, VERTEX_WITH_PROPS_START
    case TAGSTART, TAGEND, UP, SEP, STYLE_SEPARATOR, SHAPE_DATA, SHAPE_DATA_TEXT, SHAPE_DATA_END

    // Statement keywords and their values.
    case STYLE, LINKSTYLE, INTERPOLATE, CLASSDEF, CLASS, HREF, CLICK, CALLBACK, CALLBACKNAME, CALLBACKARGS
    case SUBGRAPH, END, LINK_TARGET
    case ACC_TITLE, ACC_TITLE_VALUE, ACC_DESCR, ACC_DESCR_VALUE, ACC_DESCR_MULTILINE, ACC_DESCR_MULTILINE_VALUE
    case DIRECTION
}

/// A token: its type and its `[start, end)` in the cleaned text.
struct Token: CustomStringConvertible {
    let type: Tok
    let start: Int
    let end: Int

    init(_ type: Tok, _ start: Int, _ end: Int) {
        self.type = type
        self.start = start
        self.end = end
    }

    var description: String { "\(type)[\(start),\(end))" }
}

/// Lexer states, as the `%x` start conditions in flow.jison.
enum LexState: Int, CaseIterable {
    case INITIAL, DIR, TEXT, STRING, MD_STRING, EDGE_TEXT, THICK_EDGE_TEXT, DOTTED_EDGE_TEXT, ELLIPSE_TEXT
    case TRAP_TEXT, ACC_TITLE, ACC_DESCR, ACC_DESCR_MULTILINE, CLICK, CALLBACK_NAME, CALLBACK_ARGS
    case SHAPE_DATA, SHAPE_DATA_STR
}

/// A hand-written port of the lexer in Mermaid 12.2.0's flow.jison. Like jison, it tries the rules of
/// the current state in file order and takes the first that matches (not the longest), and keeps a
/// stack of states. Rule numbers in comments are the indices in jison's compiled rule list.
///
/// Differences, all for syntax merfolk does not support yet: a few rules that return no token in jison
/// return one here so the parser can name the statement (`accDescr {`, `click`, `call`, `` "` ``);
/// the header's direction state reports anything it does not recognise as `DIR_ERROR`; and
/// `#name;` entity codes outside labels are an error, where Mermaid's entity encoding makes them one.
///
/// Every call to `next()` consumes at least one unit, changes state, or returns `EOF`.
///
/// `strict` is strict mode: edge label text follows Mermaid's rules exactly (see `edgeTextChar`).
///
/// Port changes line by line to `FlowLexer.kt`.
final class FlowLexer {
    private let text: [UInt16]
    private let strict: Bool
    private let n: Int
    private var pos = 0
    private var stack: [LexState] = []
    private var graphSeen = false

    /// wsEnd[i]: the first index at or after i that is not JavaScript white space.
    private var wsEnd: [Int]

    // Cache for the LINK_ID rule: the non-space run [linkIdRunStart, linkIdRunEnd) and its last usable '@'.
    private var linkIdRunStart = -1
    private var linkIdRunEnd = -1
    private var linkIdLastAt = -1

    // Cache for the direction rules: the line segment [dirSegStart, dirSegEnd) and, per rule, the
    // start of the last match in it and the token end (-1 if none).
    private let hasDirectionWord: Bool
    private var dirSegStart = -1
    private var dirSegEnd = -1
    private var dirLastStart = [Int](repeating: 0, count: 5)
    private var dirTokenEnd = [Int](repeating: 0, count: 5)

    /// Which of rules 56–60 made the last `.DIRECTION` token: an index into `directionValues`. Read it
    /// right after that token is lexed; the next one may change it.
    private(set) var directionRule = -1

    // Per state, the earliest position from which a text run is known to reach the end of the input.
    // A run from any later position in the same state reaches it too, so lenient recovery, which
    // re-lexes line after line, does not rescan the same long run each time.
    private var runToEndFrom = [Int](repeating: Int.max, count: LexState.allCases.count)

    // Per state, the last run scanned, [lastRunStart, lastRunEnd). Every run stops at a character
    // that does not depend on where the run began, so a run from any position inside it ends at the
    // same place. Without this, a run that stops far ahead but short of the end (an unclosed edge
    // label before a quote) is rescanned from every line by lenient recovery: quadratic time.
    private var lastRunStart = [Int](repeating: -1, count: LexState.allCases.count)
    private var lastRunEnd = [Int](repeating: -1, count: LexState.allCases.count)

    /// An index was out of range: a bug, reported as MF9001 by the entry point.
    private(set) var faulted = false

    init(_ text: [UInt16], strict: Bool = false) {
        self.text = text
        self.strict = strict
        n = text.count
        hasDirectionWord = MermaidSource.indexOf(text, "direction", 0) >= 0
        wsEnd = [Int](repeating: 0, count: n + 1)
        var fault = false
        wsEnd.checkedSet(n, n, fault: &fault)
        var i = n - 1
        while i >= 0 {
            wsEnd.checkedSet(i, CharClasses.isJsSpace(text.checked(i, or: 0, fault: &fault)) ? wsEnd.checked(i + 1, or: n, fault: &fault) : i, fault: &fault)
            i -= 1
        }
        faulted = fault
    }

    var position: Int { pos }

    func state() -> LexState { stack.last ?? .INITIAL }

    /// Moves to `p` in the INITIAL state, for error recovery.
    func reset(_ p: Int) {
        pos = p
        stack.removeAll()
    }

    /// Number of states pushed above INITIAL.
    var depth: Int { stack.count }

    /// The position and state stack, for `restore`. The rest of the lexer's state is caches, and
    /// `graphSeen`, which turns on at the header and stays on.
    func snapshot() -> [Int] {
        var s = [pos]
        for state in stack { s.append(state.rawValue) }
        return s
    }

    func restore(_ s: [Int]) {
        pos = s.first ?? pos
        stack.removeAll()
        for raw in s.dropFirst() {
            if let state = LexState(rawValue: raw) { stack.append(state) }
        }
    }

    private func push(_ s: LexState) {
        stack.append(s)
    }

    /// jison's popState: popping INITIAL is a no-op.
    private func pop() {
        if !stack.isEmpty { stack.removeLast() }
    }

    func next() -> Token {
        var guardCount = 0
        while true {
            if pos >= n { return Token(.EOF, n, n) }
            let before = pos
            let depth = stack.count
            let token: Token?
            switch state() {
            case .INITIAL: token = lexInitial()
            case .DIR: token = lexDir()
            case .TEXT: token = lexText()
            case .STRING: token = lexString()
            case .MD_STRING: token = lexMdString()
            case .EDGE_TEXT: token = lexEdgeText(.EDGE_TEXT)
            case .THICK_EDGE_TEXT: token = lexEdgeText(.THICK_EDGE_TEXT)
            case .DOTTED_EDGE_TEXT: token = lexEdgeText(.DOTTED_EDGE_TEXT)
            case .ELLIPSE_TEXT: token = lexEllipseText()
            case .TRAP_TEXT: token = lexTrapText()
            case .ACC_TITLE: token = lexLineValue(.ACC_TITLE_VALUE)
            case .ACC_DESCR: token = lexLineValue(.ACC_DESCR_VALUE)
            case .ACC_DESCR_MULTILINE: token = lexAccDescrMultiline()
            case .CLICK: token = lexClick()
            case .CALLBACK_NAME: token = lexCallbackName()
            case .CALLBACK_ARGS: token = lexCallbackArgs()
            case .SHAPE_DATA: token = lexShapeData()
            case .SHAPE_DATA_STR: token = lexShapeDataStr()
            }
            if let token {
                pos = token.end
                return token
            }
            // A rule that returns no token must have consumed text or changed state.
            if pos == before && stack.count == depth {
                guardCount += 1
                if guardCount > 2 { return error(before) }
            }
        }
    }

    // ---- Helpers ----

    /// `text[i]`, checked (Kotlin's `text[i]`, which throws when out of range).
    private func char(_ i: Int) -> UInt16 { text.checked(i, or: 0, fault: &faulted) }

    /// `wsEnd[i]`, checked.
    private func ws(_ i: Int) -> Int { wsEnd.checked(i, or: n, fault: &faulted) }

    private func at(_ i: Int) -> UInt16 { i < n ? char(i) : 0 }

    private func starts(_ s: String, _ i: Int) -> Bool { MermaidSource.startsWith(text, s, i) }

    /// JavaScript `\b` after a word that ends at `i` with a word character.
    private func boundary(_ i: Int) -> Bool { i >= n || !CharClasses.isWord(char(i)) }

    /// The end of a run in `state` from `p` if it is already known, else -1.
    private func knownRunEnd(_ state: LexState, _ p: Int) -> Int {
        let i = state.rawValue
        if p >= runToEndFrom.checked(i, or: Int.max, fault: &faulted) { return n }
        let runEnd = lastRunEnd.checked(i, or: -1, fault: &faulted)
        if p >= lastRunStart.checked(i, or: -1, fault: &faulted) && p < runEnd { return runEnd }
        return -1
    }

    private func noteRun(_ state: LexState, _ p: Int, _ end: Int) {
        let i = state.rawValue
        if end >= n && p < runToEndFrom.checked(i, or: Int.max, fault: &faulted) {
            runToEndFrom.checkedSet(i, p, fault: &faulted)
        }
        if end > p {
            lastRunStart.checkedSet(i, p, fault: &faulted)
            lastRunEnd.checkedSet(i, end, fault: &faulted)
        }
    }

    private func keyword(_ word: String, _ p: Int) -> Bool { starts(word, p) && boundary(p + word.utf16.count) }

    private func tok(_ type: Tok, _ start: Int, _ end: Int) -> Token { Token(type, start, end) }

    /// One code point that no rule matches.
    private func error(_ p: Int) -> Token {
        var end = p + 1
        if UTF16.isLeadSurrogate(char(p)) && end < n && UTF16.isTrailSurrogate(char(end)) { end += 1 }
        return Token(.ERROR, p, end)
    }

    /// `#name;` at `p`, which Mermaid's entity encoding turns into text no id rule accepts. Returns its end or -1.
    private func entityEnd(_ p: Int) -> Int {
        if at(p) != ch("#") { return -1 }
        var j = p + 1
        while j < n && CharClasses.isWord(char(j)) { j += 1 }
        if j > p + 1 && j < n && char(j) == ch(";") { return j + 1 }
        return -1
    }

    private func isMarker(_ c: UInt16) -> Bool { c == ch("x") || c == ch("o") || c == ch("<") }

    /// Rule 70 `\s*[xo<]?--+[-xo>]\s*` at `p`: the end, or -1.
    private func solidLinkEnd(_ p: Int) -> Int {
        let a = ws(p)
        if isMarker(at(a)) {
            let e = solidLinkBody(a + 1)
            if e >= 0 { return ws(e) }
        }
        let e = solidLinkBody(a)
        return e >= 0 ? ws(e) : -1
    }

    private func solidLinkBody(_ q: Int) -> Int {
        var k = 0
        while at(q + k) == ch("-") { k += 1 }
        if k >= 2 {
            let c = at(q + k)
            if c == ch("x") || c == ch("o") || c == ch(">") { return q + k + 1 }
        }
        if k >= 3 { return q + k }
        return -1
    }

    /// Rule 73 `\s*[xo<]?==+[=xo>]\s*`.
    private func thickLinkEnd(_ p: Int) -> Int {
        let a = ws(p)
        if isMarker(at(a)) {
            let e = thickLinkBody(a + 1)
            if e >= 0 { return ws(e) }
        }
        let e = thickLinkBody(a)
        return e >= 0 ? ws(e) : -1
    }

    private func thickLinkBody(_ q: Int) -> Int {
        var k = 0
        while at(q + k) == ch("=") { k += 1 }
        if k >= 2 {
            let c = at(q + k)
            if c == ch("x") || c == ch("o") || c == ch(">") { return q + k + 1 }
        }
        if k >= 3 { return q + k }
        return -1
    }

    /// Rule 76 `\s*[xo<]?-?\.+-[xo>]?\s*`.
    private func dottedLinkEnd(_ p: Int) -> Int {
        let a = ws(p)
        if isMarker(at(a)) {
            let e = dottedLinkBody(a + 1)
            if e >= 0 { return ws(e) }
        }
        let e = dottedLinkBody(a)
        return e >= 0 ? ws(e) : -1
    }

    private func dottedLinkBody(_ q: Int) -> Int {
        var i = q
        if at(i) == ch("-") { i += 1 }
        if at(i) != ch(".") { return -1 }
        while at(i) == ch(".") { i += 1 }
        if at(i) != ch("-") { return -1 }
        i += 1
        let c = at(i)
        if c == ch("x") || c == ch("o") || c == ch(">") { i += 1 }
        return i
    }

    /// Rules 71, 74, 77: `\s*[xo<]?--\s*`, `\s*[xo<]?==\s*`, `\s*[xo<]?-\.\s*`.
    private func startLinkEnd(_ p: Int, _ body: String) -> Int {
        let a = ws(p)
        let length = body.utf16.count
        if isMarker(at(a)) && starts(body, a + 1) { return ws(a + 1 + length) }
        if starts(body, a) { return ws(a + length) }
        return -1
    }

    /// Rule 79 `\s*~~~+\s*`.
    private func invisibleLinkEnd(_ p: Int) -> Int {
        let a = ws(p)
        var k = 0
        while at(a + k) == ch("~") { k += 1 }
        return k >= 3 ? ws(a + k) : -1
    }

    /// Rule 61 `[^\s"]+@(?=[^{"])`: the end of a LINK_ID at `p`, or -1.
    private func linkIdEnd(_ p: Int) -> Int {
        if !(p >= linkIdRunStart && p < linkIdRunEnd) {
            var e = p
            var lastAt = -1
            while e < n && !CharClasses.isJsSpace(char(e)) && char(e) != ch("\"") {
                if char(e) == ch("@") && e + 1 < n && char(e + 1) != ch("{") && char(e + 1) != ch("\"") { lastAt = e }
                e += 1
            }
            linkIdRunStart = p
            linkIdRunEnd = e
            linkIdLastAt = lastAt
        }
        return linkIdLastAt > p ? linkIdLastAt + 1 : -1
    }

    /// Rules 56–60 `.*direction\s+(TB|BT|RL|LR|TD)[^\n]*`: the end of a DIRECTION token at `p`, or -1.
    private func directionEnd(_ p: Int) -> Int {
        if !hasDirectionWord { return -1 }
        if !(p >= dirSegStart && p < dirSegEnd) {
            // The segment `.` can cover: up to the next line terminator.
            var e = p
            while e < n && !CharClasses.isDotLineEnd(char(e)) { e += 1 }
            dirSegStart = p
            dirSegEnd = e
            for r in 0..<5 {
                dirLastStart.checkedSet(r, -1, fault: &faulted)
                dirTokenEnd.checkedSet(r, -1, fault: &faulted)
            }
            var d = p
            while d < e {
                if starts("direction", d) {
                    let w = d + 9
                    let v = ws(w)
                    if v > w {
                        for r in 0..<5 {
                            if starts(FlowLexer.directionValues[r], v) {
                                var end = v + 2
                                while end < n && char(end) != ch("\n") { end += 1 }
                                dirLastStart.checkedSet(r, d, fault: &faulted)
                                dirTokenEnd.checkedSet(r, end, fault: &faulted)
                            }
                        }
                    }
                }
                d += 1
            }
        }
        for r in 0..<5 {
            if dirLastStart.checked(r, or: -1, fault: &faulted) >= p {
                directionRule = r
                return dirTokenEnd.checked(r, or: -1, fault: &faulted)
            }
        }
        return -1
    }

    // ---- States ----

    private func lexInitial() -> Token? {
        let p = pos
        let c = char(p)
        let c1 = at(p + 1)

        // 0, 2, 4: accTitle: / accDescr: / accDescr {
        if starts("accTitle", p) {
            let q = ws(p + 8)
            if at(q) == ch(":") {
                push(.ACC_TITLE)
                return tok(.ACC_TITLE, p, ws(q + 1))
            }
        }
        if starts("accDescr", p) {
            let q = ws(p + 8)
            if at(q) == ch(":") {
                push(.ACC_DESCR)
                return tok(.ACC_DESCR, p, ws(q + 1))
            }
            if at(q) == ch("{") {
                push(.ACC_DESCR_MULTILINE)
                return tok(.ACC_DESCR_MULTILINE, p, ws(q + 1))
            }
        }
        // 7: @{
        if c == ch("@") && c1 == ch("{") {
            push(.SHAPE_DATA)
            return tok(.SHAPE_DATA, p, p + 2)
        }
        // 13: call\s+
        if starts("call", p) && p + 4 < n && CharClasses.isJsSpace(char(p + 4)) {
            push(.CALLBACK_NAME)
            return tok(.CALLBACK, p, ws(p + 4))
        }
        // 21, 24: "` and "
        if c == ch("\"") && c1 == ch("`") {
            push(.MD_STRING)
            return tok(.MD_START, p, p + 2)
        }
        if c == ch("\"") {
            push(.STRING)
            pos = p + 1
            return nil
        }
        // 25–32: keywords.
        if keyword("style", p) { return tok(.STYLE, p, p + 5) }
        if keyword("default", p) { return tok(.DEFAULT, p, p + 7) }
        if keyword("linkStyle", p) { return tok(.LINKSTYLE, p, p + 9) }
        if keyword("interpolate", p) { return tok(.INTERPOLATE, p, p + 11) }
        if keyword("classDef", p) { return tok(.CLASSDEF, p, p + 8) }
        if keyword("class", p) { return tok(.CLASS, p, p + 5) }
        if starts("href", p) && p + 4 < n && CharClasses.isJsSpace(char(p + 4)) { return tok(.HREF, p, p + 5) }
        if starts("click", p) && p + 5 < n && CharClasses.isJsSpace(char(p + 5)) {
            push(.CLICK)
            return tok(.CLICK, p, ws(p + 5))
        }
        // 35–38: graph keywords. Only the first one starts the direction state.
        let graphLength: Int
        if keyword("flowchart-elk", p) || keyword("swimlane-beta", p) {
            graphLength = 13
        } else if keyword("graph", p) {
            graphLength = 5
        } else if keyword("flowchart", p) {
            graphLength = 9
        } else {
            graphLength = 0
        }
        if graphLength > 0 {
            if !graphSeen {
                graphSeen = true
                push(.DIR)
            }
            return tok(.GRAPH, p, p + graphLength)
        }
        // 39–44
        if keyword("subgraph", p) { return tok(.SUBGRAPH, p, p + 8) }
        if keyword("end", p) { return tok(.END, p, ws(p + 3)) }
        if keyword("_self", p) { return tok(.LINK_TARGET, p, p + 5) }
        if keyword("_blank", p) { return tok(.LINK_TARGET, p, p + 6) }
        if keyword("_parent", p) { return tok(.LINK_TARGET, p, p + 7) }
        if keyword("_top", p) { return tok(.LINK_TARGET, p, p + 4) }
        // 56–60
        let dirEnd = directionEnd(p)
        if dirEnd >= 0 { return tok(.DIRECTION, p, dirEnd) }
        // 61
        let linkId = linkIdEnd(p)
        if linkId >= 0 { return tok(.LINK_ID, p, linkId) }
        // 62
        if CharClasses.isDigit(c) {
            var e = p + 1
            while e < n && CharClasses.isDigit(char(e)) { e += 1 }
            return tok(.NUM, p, e)
        }
        // 63 (after Mermaid's entity encoding, `#name;` is no longer lexable here)
        if c == ch("#") {
            let entity = entityEnd(p)
            if entity >= 0 { return tok(.ERROR, p, entity) }
            return tok(.BRKT, p, p + 1)
        }
        // 64–69
        if c == ch(":") && c1 == ch(":") && at(p + 2) == ch(":") { return tok(.STYLE_SEPARATOR, p, p + 3) }
        if c == ch(":") { return tok(.COLON, p, p + 1) }
        if c == ch("&") { return tok(.AMP, p, p + 1) }
        if c == ch(";") { return tok(.SEMI, p, p + 1) }
        if c == ch(",") { return tok(.COMMA, p, p + 1) }
        if c == ch("*") { return tok(.MULT, p, p + 1) }
        // 70, 71: solid link and the start of a solid edge label.
        var e = solidLinkEnd(p)
        if e >= 0 { return tok(.LINK, p, e) }
        e = startLinkEnd(p, "--")
        if e >= 0 {
            push(.EDGE_TEXT)
            return tok(.START_LINK, p, e)
        }
        // 73, 74: thick.
        e = thickLinkEnd(p)
        if e >= 0 { return tok(.LINK, p, e) }
        e = startLinkEnd(p, "==")
        if e >= 0 {
            push(.THICK_EDGE_TEXT)
            return tok(.START_LINK, p, e)
        }
        // 76, 77: dotted.
        e = dottedLinkEnd(p)
        if e >= 0 { return tok(.LINK, p, e) }
        e = startLinkEnd(p, "-.")
        if e >= 0 {
            push(.DOTTED_EDGE_TEXT)
            return tok(.START_LINK, p, e)
        }
        // 79: invisible link.
        e = invisibleLinkEnd(p)
        if e >= 0 { return tok(.LINK, p, e) }
        // 82–97: shape openers.
        if let opener = opener(p, true) { return opener }
        // 98–102
        if c == ch("<") { return tok(.TAGSTART, p, p + 1) }
        if c == ch("^") { return tok(.UP, p, p + 1) }
        if c == ch("\\") && c1 == ch("|") { return tok(.SEP, p, p + 2) }
        if c == ch("v") && boundary(p + 1) { return tok(.DOWN, p, p + 1) }
        // 106: NODE_STRING `([A-Za-z0-9!"#$%&'*+.`?\\_/]|-(?=[^>\-.])|=(?!=))+`
        var s = p
        while s < n {
            let chr = char(s)
            if chr == ch("#") && entityEnd(s) >= 0 { break }
            if CharClasses.isNodeStringChar(chr) {
                s += 1
            } else if chr == ch("-") && s + 1 < n && char(s + 1) != ch(">") && char(s + 1) != ch("-") && char(s + 1) != ch(".") {
                s += 1
            } else if chr == ch("=") && at(s + 1) != ch("=") {
                s += 1
            } else {
                break
            }
        }
        if s > p { return tok(.NODE_STRING, p, s) }
        // 107, 108
        if c == ch("-") { return tok(.MINUS, p, p + 1) }
        if CharClasses.isUnicodeText(c) { return tok(.UNICODE_TEXT, p, p + 1) }
        // 110–116
        if c == ch("|") {
            push(.TEXT)
            return tok(.PIPE, p, p + 1)
        }
        if c == ch("(") {
            push(.TEXT)
            return tok(.PS, p, p + 1)
        }
        if c == ch("[") {
            push(.TEXT)
            return tok(.SQS, p, p + 1)
        }
        if c == ch("{") {
            push(.TEXT)
            return tok(.DIAMOND_START, p, p + 1)
        }
        // 119, 120
        if c == ch("\n") {
            var q = p + 1
            while q < n && char(q) == ch("\n") { q += 1 }
            return tok(.NEWLINE, p, q)
        }
        if CharClasses.isJsSpace(c) {
            var q = p + 1
            while q < n && char(q) != ch("\n") && CharClasses.isJsSpace(char(q)) { q += 1 }
            return tok(.SPACE, p, q)
        }
        return error(p)
    }

    /// The shape-opening rules that come before NODE_STRING in jison's order (82–97), shared by
    /// several states. `initial` adds the INITIAL-only rules 87 `[|` and 88 `>`.
    private func opener(_ p: Int, _ initial: Bool) -> Token? {
        let c = char(p)
        let c1 = at(p + 1)
        if c == ch("(") && c1 == ch("-") {
            push(.ELLIPSE_TEXT)
            return tok(.ELLIPSE_START, p, p + 2)
        }
        if c == ch("(") && c1 == ch("[") {
            push(.TEXT)
            return tok(.STADIUMSTART, p, p + 2)
        }
        if c == ch("[") && c1 == ch("[") {
            push(.TEXT)
            return tok(.SUBROUTINESTART, p, p + 2)
        }
        if initial && c == ch("[") && c1 == ch("|") { return tok(.VERTEX_WITH_PROPS_START, p, p + 2) }
        if initial && c == ch(">") {
            push(.TEXT)
            return tok(.TAGEND, p, p + 1)
        }
        if c == ch("[") && c1 == ch("(") {
            push(.TEXT)
            return tok(.CYLINDERSTART, p, p + 2)
        }
        if c == ch("(") && c1 == ch("(") && at(p + 2) == ch("(") {
            push(.TEXT)
            return tok(.DOUBLECIRCLESTART, p, p + 3)
        }
        if c == ch("[") && c1 == ch("/") {
            push(.TRAP_TEXT)
            return tok(.TRAPSTART, p, p + 2)
        }
        if c == ch("[") && c1 == ch("\\") {
            push(.TRAP_TEXT)
            return tok(.INVTRAPSTART, p, p + 2)
        }
        return nil
    }

    /// Rules 110–116 in states other than INITIAL and TEXT: `|`, `(`, `[` and `{` each start a TEXT state.
    private func bracketOpener(_ p: Int) -> Token? {
        let c = char(p)
        let type: Tok
        switch c {
        case ch("|"): type = .PIPE
        case ch("("): type = .PS
        case ch("["): type = .SQS
        case ch("{"): type = .DIAMOND_START
        default: return nil
        }
        push(.TEXT)
        return tok(type, p, p + 1)
    }

    private func lexDir() -> Token {
        let p = pos
        // 45: NODIR `(\r?\n)*\s*\n`: white space up to its last newline.
        let e = ws(p)
        var lastNewline = -1
        var i = p
        while i < e {
            if char(i) == ch("\n") { lastNewline = i }
            i += 1
        }
        if lastNewline >= 0 {
            pop()
            return tok(.NODIR, p, lastNewline + 1)
        }
        // 46–55: `\s*` then a direction.
        for d in FlowLexer.headerDirections {
            if starts(d, e) && boundary(e + 2) {
                pop()
                return tok(.DIR, p, e + 2)
            }
        }
        let c = at(e)
        if c == ch("<") || c == ch(">") || c == ch("^") || (c == ch("v") && boundary(e + 1)) {
            pop()
            return tok(.DIR, p, e + 1)
        }
        // Anything else: report the word after the white space.
        pop()
        if e >= n { return Token(.DIR_ERROR, p, n) }
        var end = e
        while end < n && !CharClasses.isJsSpace(char(end)) { end += 1 }
        return Token(.DIR_ERROR, e, end > e ? end : error(e).end)
    }

    private func lexText() -> Token? {
        let p = pos
        let c = char(p)
        let c1 = at(p + 1)
        if c == ch("\"") && c1 == ch("`") {
            push(.MD_STRING)
            return tok(.MD_START, p, p + 2)
        }
        if c == ch("\"") {
            push(.STRING)
            pos = p + 1
            return nil
        }
        let e = invisibleLinkEnd(p)
        if e >= 0 { return tok(.LINK, p, e) }
        if c == ch("(") && c1 == ch("-") {
            push(.ELLIPSE_TEXT)
            return tok(.ELLIPSE_START, p, p + 2)
        }
        if c == ch("]") && c1 == ch(")") {
            pop()
            return tok(.STADIUMEND, p, p + 2)
        }
        if c == ch("(") && c1 == ch("[") {
            push(.TEXT)
            return tok(.STADIUMSTART, p, p + 2)
        }
        if c == ch("]") && c1 == ch("]") {
            pop()
            return tok(.SUBROUTINEEND, p, p + 2)
        }
        if c == ch("[") && c1 == ch("[") {
            push(.TEXT)
            return tok(.SUBROUTINESTART, p, p + 2)
        }
        if c == ch(")") && c1 == ch("]") {
            pop()
            return tok(.CYLINDEREND, p, p + 2)
        }
        if c == ch("[") && c1 == ch("(") {
            push(.TEXT)
            return tok(.CYLINDERSTART, p, p + 2)
        }
        if c == ch(")") && c1 == ch(")") && at(p + 2) == ch(")") {
            pop()
            return tok(.DOUBLECIRCLEEND, p, p + 3)
        }
        if c == ch("(") && c1 == ch("(") && at(p + 2) == ch("(") {
            push(.TEXT)
            return tok(.DOUBLECIRCLESTART, p, p + 3)
        }
        if c == ch("[") && c1 == ch("/") {
            push(.TRAP_TEXT)
            return tok(.TRAPSTART, p, p + 2)
        }
        if c == ch("[") && c1 == ch("\\") {
            push(.TRAP_TEXT)
            return tok(.INVTRAPSTART, p, p + 2)
        }
        switch c {
        case ch("|"):
            pop()
            return tok(.PIPE, p, p + 1)
        case ch(")"):
            pop()
            return tok(.PE, p, p + 1)
        case ch("("):
            push(.TEXT)
            return tok(.PS, p, p + 1)
        case ch("]"):
            pop()
            return tok(.SQE, p, p + 1)
        case ch("["):
            push(.TEXT)
            return tok(.SQS, p, p + 1)
        case ch("}"):
            pop()
            return tok(.DIAMOND_STOP, p, p + 1)
        case ch("{"):
            push(.TEXT)
            return tok(.DIAMOND_START, p, p + 1)
        default:
            break
        }
        // 117: TEXT `[^\[\]\(\)\{\}\|\"]+`
        var s = knownRunEnd(.TEXT, p)
        if s < 0 {
            s = p
            while s < n && !isTextStop(char(s)) { s += 1 }
            noteRun(.TEXT, p, s)
        }
        return tok(.TEXT, p, s)
    }

    private func isTextStop(_ c: UInt16) -> Bool {
        c == ch("[") || c == ch("]") || c == ch("(") || c == ch(")") || c == ch("{") || c == ch("}") || c == ch("|") || c == ch("\"")
    }

    private func lexString() -> Token? {
        let p = pos
        if char(p) == ch("\"") {
            if at(p + 1) == ch("`") {
                push(.MD_STRING)
                return tok(.MD_START, p, p + 2)
            }
            pop()
            pos = p + 1
            return nil
        }
        var s = knownRunEnd(.STRING, p)
        if s < 0 {
            s = p
            while s < n && char(s) != ch("\"") { s += 1 }
            noteRun(.STRING, p, s)
        }
        return tok(.STR, p, s)
    }

    private func lexMdString() -> Token? {
        let p = pos
        let c = char(p)
        if c == ch("`") && at(p + 1) == ch("\"") {
            pop()
            pos = p + 2
            return nil
        }
        if c == ch("\"") && at(p + 1) == ch("`") {
            push(.MD_STRING)
            return tok(.MD_START, p, p + 2)
        }
        if c == ch("\"") {
            push(.STRING)
            pos = p + 1
            return nil
        }
        if c == ch("`") { return error(p) }
        var s = knownRunEnd(.MD_STRING, p)
        if s < 0 {
            s = p
            while s < n && char(s) != ch("`") && char(s) != ch("\"") { s += 1 }
            noteRun(.MD_STRING, p, s)
        }
        return tok(.MD_STR, p, s)
    }

    /// Edge label text between `--` and `-->` (or the thick and dotted forms). Rules 21, 24, then the link, then one character at a time.
    private func lexEdgeText(_ state: LexState) -> Token? {
        let p = pos
        let c = char(p)
        if c == ch("\"") && at(p + 1) == ch("`") {
            push(.MD_STRING)
            return tok(.MD_START, p, p + 2)
        }
        if c == ch("\"") {
            push(.STRING)
            pos = p + 1
            return nil
        }
        let link = edgeTextLinkEnd(state, p)
        if link >= 0 {
            pop()
            return tok(.LINK, p, link)
        }
        // EDGE_TEXT is one character per token in jison; consecutive ones are merged here, stopping
        // wherever one of the earlier rules would match.
        var s = knownRunEnd(state, p)
        if s < 0 {
            s = p
            while s < n {
                let chr = char(s)
                if s > p && (chr == ch("\"") || edgeTextLinkEnd(state, s) >= 0) { break }
                if !edgeTextChar(state, s) { break }
                s += 1
            }
            noteRun(state, p, s)
        }
        if s == p { return error(p) }
        return tok(.EDGE_TEXT, p, s)
    }

    private func edgeTextLinkEnd(_ state: LexState, _ p: Int) -> Int {
        switch state {
        case .THICK_EDGE_TEXT: return thickLinkEnd(p)
        case .DOTTED_EDGE_TEXT: return dottedLinkEnd(p)
        default: return solidLinkEnd(p)
        }
    }

    /// Rules 72, 75, 78. flow.jison writes them `[^-]|-(?!-)`, `[^=]|=(?!=)` and `[^\.]|\.(?!-)`, but
    /// Mermaid 12.2.0's compiled lexer has `[^=]|=(?!)` and `[^\.]|\.(?!)`: an empty lookahead that
    /// never matches, so no `=` is thick label text and no `.` is dotted label text (`A -. v1.2 .-> B`
    /// is a lexical error). Strict mode keeps that. Lenient mode takes the rules as written, so an `=`
    /// or `.` that does not start the closing link is text, and the parser warns (`MF2005`).
    private func edgeTextChar(_ state: LexState, _ s: Int) -> Bool {
        let chr = char(s)
        switch state {
        case .THICK_EDGE_TEXT: return chr != ch("=") || (!strict && at(s + 1) != ch("="))
        case .DOTTED_EDGE_TEXT: return chr != ch(".") || (!strict && at(s + 1) != ch("-"))
        default: return chr != ch("-") || at(s + 1) != ch("-")
        }
    }

    private func lexEllipseText() -> Token? {
        let p = pos
        let c = char(p)
        let c1 = at(p + 1)
        if c == ch("\"") && c1 == ch("`") {
            push(.MD_STRING)
            return tok(.MD_START, p, p + 2)
        }
        if c == ch("\"") {
            push(.STRING)
            pos = p + 1
            return nil
        }
        let e = invisibleLinkEnd(p)
        if e >= 0 { return tok(.LINK, p, e) }
        // 80: `[-/)][)]`
        if (c == ch("-") || c == ch("/") || c == ch(")")) && c1 == ch(")") {
            pop()
            return tok(.ELLIPSE_END, p, p + 2)
        }
        // 81: one character other than brackets.
        if c != ch("(") && c != ch(")") && c != ch("[") && c != ch("]") && c != ch("{") && c != ch("}") { return tok(.TEXT, p, p + 1) }
        if let opener = opener(p, false) { return opener }
        return bracketOpener(p) ?? error(p)
    }

    private func lexTrapText() -> Token? {
        let p = pos
        let c = char(p)
        let c1 = at(p + 1)
        if c == ch("\"") && c1 == ch("`") {
            push(.MD_STRING)
            return tok(.MD_START, p, p + 2)
        }
        if c == ch("\"") {
            push(.STRING)
            pos = p + 1
            return nil
        }
        let e = invisibleLinkEnd(p)
        if e >= 0 { return tok(.LINK, p, e) }
        // 82–92 come before the trapezoid ends.
        if c == ch("(") && (c1 == ch("-") || c1 == ch("[") || (c1 == ch("(") && at(p + 2) == ch("("))) { return opener(p, false) }
        if c == ch("[") && (c1 == ch("[") || c1 == ch("(")) { return opener(p, false) }
        // 93: `[\\(?=\]][\]]`, 94: `/]`
        if (c == ch("\\") || c == ch("(") || c == ch("?") || c == ch("=") || c == ch("]")) && c1 == ch("]") {
            pop()
            return tok(.TRAPEND, p, p + 2)
        }
        if c == ch("/") && c1 == ch("]") {
            pop()
            return tok(.INVTRAPEND, p, p + 2)
        }
        // 95: `/(?!])`, `\\(?!])` or a run of anything but `\[](){}/`.
        if c == ch("/") || c == ch("\\") { return tok(.TEXT, p, p + 1) }
        var s = knownRunEnd(.TRAP_TEXT, p)
        if s < 0 {
            s = p
            while s < n && !isTrapStop(char(s)) { s += 1 }
            noteRun(.TRAP_TEXT, p, s)
        }
        if s > p { return tok(.TEXT, p, s) }
        if let opener = opener(p, false) { return opener }
        return bracketOpener(p) ?? error(p)
    }

    private func isTrapStop(_ c: UInt16) -> Bool {
        c == ch("\\") || c == ch("[") || c == ch("]") || c == ch("(") || c == ch(")") || c == ch("{") || c == ch("}") || c == ch("/")
    }

    /// Rules 1 and 3: the rest of the line, possibly empty.
    private func lexLineValue(_ type: Tok) -> Token {
        let p = pos
        var s = p
        while s < n && char(s) != ch("\n") { s += 1 }
        pop()
        return tok(type, p, s)
    }

    private func lexAccDescrMultiline() -> Token? {
        let p = pos
        if char(p) == ch("}") {
            pop()
            pos = p + 1
            return nil
        }
        var s = knownRunEnd(.ACC_DESCR_MULTILINE, p)
        if s < 0 {
            s = p
            while s < n && char(s) != ch("}") { s += 1 }
            noteRun(.ACC_DESCR_MULTILINE, p, s)
        }
        return tok(.ACC_DESCR_MULTILINE_VALUE, p, s)
    }

    private func lexClick() -> Token? {
        let p = pos
        let c = char(p)
        if c == ch("\"") && at(p + 1) == ch("`") {
            push(.MD_STRING)
            return tok(.MD_START, p, p + 2)
        }
        if c == ch("\"") {
            push(.STRING)
            pos = p + 1
            return nil
        }
        if CharClasses.isJsSpace(c) {
            pop()
            pos = p + 1
            return nil
        }
        var s = p
        while s < n && !CharClasses.isJsSpace(char(s)) { s += 1 }
        return tok(.CLICK, p, s)
    }

    private func lexCallbackName() -> Token? {
        let p = pos
        if char(p) == ch("(") {
            let q = ws(p + 1)
            if at(q) == ch(")") {
                pop()
                pos = q + 1
                return nil
            }
            pop()
            push(.CALLBACK_ARGS)
            pos = p + 1
            return nil
        }
        var s = knownRunEnd(.CALLBACK_NAME, p)
        if s < 0 {
            s = p
            while s < n && char(s) != ch("(") { s += 1 }
            noteRun(.CALLBACK_NAME, p, s)
        }
        return tok(.CALLBACKNAME, p, s)
    }

    private func lexCallbackArgs() -> Token? {
        let p = pos
        if char(p) == ch(")") {
            pop()
            pos = p + 1
            return nil
        }
        var s = knownRunEnd(.CALLBACK_ARGS, p)
        if s < 0 {
            s = p
            while s < n && char(s) != ch(")") { s += 1 }
            noteRun(.CALLBACK_ARGS, p, s)
        }
        return tok(.CALLBACKARGS, p, s)
    }

    // Shape data. `@{` is SHAPE_DATA; inside, jison's SHAPE_DATA tokens (a run of text, a `"`, string
    // content, a `"`) are SHAPE_DATA_TEXT here, and the `}` jison drops is SHAPE_DATA_END, so the
    // parser sees where the block ends.
    private func lexShapeData() -> Token? {
        let p = pos
        let c = char(p)
        if c == ch("\"") {
            push(.SHAPE_DATA_STR)
            return tok(.SHAPE_DATA_TEXT, p, p + 1)
        }
        if c == ch("}") {
            pop()
            return tok(.SHAPE_DATA_END, p, p + 1)
        }
        var s = knownRunEnd(.SHAPE_DATA, p)
        if s < 0 {
            s = p
            while s < n && char(s) != ch("}") && char(s) != ch("^") && char(s) != ch("\"") { s += 1 }
            noteRun(.SHAPE_DATA, p, s)
        }
        if s > p { return tok(.SHAPE_DATA_TEXT, p, s) }
        return error(p)
    }

    private func lexShapeDataStr() -> Token {
        let p = pos
        if char(p) == ch("\"") {
            pop()
            return tok(.SHAPE_DATA_TEXT, p, p + 1)
        }
        var s = knownRunEnd(.SHAPE_DATA_STR, p)
        if s < 0 {
            s = p
            while s < n && char(s) != ch("\"") { s += 1 }
            noteRun(.SHAPE_DATA_STR, p, s)
        }
        return tok(.SHAPE_DATA_TEXT, p, s)
    }

    /// Rules 56–60 in order.
    static let directionValues = ["TB", "BT", "RL", "LR", "TD"]

    /// Rules 46–51 in order.
    static let headerDirections = ["LR", "RL", "TB", "BT", "TD", "BR"]
}
