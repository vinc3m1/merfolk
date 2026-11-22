// The sequence diagram lexer: Mermaid 12.2.0's sequenceDiagram.jison lexer, rule for rule, as jison
// compiles it (case-insensitive, `\b` after a keyword that ends in a word character, the first rule
// that matches wins, start conditions as a stack). Internal. Port changes line by line to
// SequenceLexer.kt.
//
// Mermaid's grammar is (c) 2014-2015 Knut Sveidqvist, MIT licence, based on js-sequence-diagrams'
// grammar (c) 2012-2013 Andrew Brampton, Simplified BSD licence; see THIRD_PARTY_NOTICES.md.
//
// Mermaid lexes the text after encodeEntities, which turns each `#name;` into a placeholder with no
// `#` or `;` in it. The lexer works on `view`, the text with each such `#` and `;` replaced by a
// letter-free placeholder character, so it has the same length and offsets; token text is taken from
// the text itself, which is the source form Mermaid's database gives back.

enum SeqTok: Equatable {
    case newline, num, configStart, configContent, configEnd, actor, invalid
    case box, participant, participantActor, create, destroy, `as`
    case loop, rect, opt, alt, `else`, par, parOver, and, critical, option, `break`, restOfLine, end
    case leftOf, rightOf, links, link, properties, details, over, note, activate, deactivate
    case title, legacyTitle, accTitle, accTitleValue, accDescr, accDescrValue, accDescrMultilineValue
    case sd, autonumber, off, comma, arrow, txt, plus, minus, central, eof
    /// No rule matches (jison's lexical error).
    case lexError
}

/// One token: `start` to `end` in the text; `arrow` for an `.arrow`.
struct SeqToken {
    let kind: SeqTok
    let start: Int
    let end: Int
    var arrow: SequenceEventKind? = nil
}

struct SequenceLexer {
    private let n: Int
    /// The text as Mermaid's lexer sees it after encodeEntities (same length; see the file comment).
    private let view: [UInt16]
    private var stack: [Int] = [SequenceLexer.initialState]

    /// Where the next token starts.
    private(set) var pos = 0
    private var done = false

    init(_ text: [UInt16]) {
        n = text.count
        view = SequenceLexer.encodedView(text)
    }

    /// Restarts at `at` in the initial state (lenient mode's recovery after a bad statement).
    mutating func resetAt(_ at: Int) {
        pos = min(at, n)
        stack = [SequenceLexer.initialState]
        done = false
    }

    private var top: Int { stack.last ?? SequenceLexer.initialState }

    private mutating func begin(_ state: Int) { stack.append(state) }

    // jison's popState: the initial state is never popped.
    private mutating func pop() {
        if stack.count > 1 { stack.removeLast() }
    }

    private func at(_ i: Int) -> UInt16 { i >= 0 && i < n ? view[i] : 0 }

    /// The next token. Skipped text (white space, comments) is consumed on the way.
    mutating func next() -> SeqToken {
        while true {
            if done { return SeqToken(kind: .eof, start: n, end: n) }
            if pos >= n { done = true }
            let t: SeqToken?
            switch top {
            case SequenceLexer.initialState: t = initial()
            case SequenceLexer.idState: t = id()
            case SequenceLexer.aliasState: t = alias()
            case SequenceLexer.lineState: t = line()
            case SequenceLexer.configState: t = config()
            case SequenceLexer.accTitleState: t = restOfLineValue(.accTitleValue)
            case SequenceLexer.accDescrState: t = restOfLineValue(.accDescrValue)
            default: t = descrBlock()
            }
            if let t { return t }
        }
    }

    private mutating func tok(_ kind: SeqTok, _ start: Int, _ end: Int, _ arrow: SequenceEventKind? = nil) -> SeqToken {
        pos = end
        return SeqToken(kind: kind, start: start, end: end, arrow: arrow)
    }

    private func noMatch() -> SeqToken? {
        if pos >= n { return SeqToken(kind: .eof, start: n, end: n) }
        return SeqToken(kind: .lexError, start: pos, end: pos + 1)
    }

    // MARK: INITIAL

    private mutating func initial() -> SeqToken? {
        let p = pos
        let c = at(p)
        // 0: [\n]+
        if p < n && c == ch("\n") {
            var e = p
            while e < n && view[e] == ch("\n") { e += 1 }
            return tok(.newline, p, e)
        }
        // 1: \s+
        if p < n && CharClasses.isJsSpace(c) {
            pos = skipSpacesFrom(p)
            return nil
        }
        // 3: #[^\n]*
        if p < n && c == ch("#") {
            pos = lineEndFrom(p)
            return nil
        }
        // 4: %(?!\{)[^\n]*
        if p < n && c == ch("%") && at(p + 1) != ch("{") {
            pos = lineEndFrom(p)
            return nil
        }
        // 5: [^\}]%%[^\n]*
        if p < n && c != ch("}") && p + 2 < n && view[p + 1] == ch("%") && view[p + 2] == ch("%") {
            pos = lineEndFrom(p + 1)
            return nil
        }
        // 6: NUM
        let num = numEnd(p)
        if num >= 0 { return tok(.num, p, num) }
        // 16-20
        if keyword("box", p) { return beginTok(.box, p, 3, SequenceLexer.lineState) }
        if keyword("participant", p) { return beginTok(.participant, p, 11, SequenceLexer.idState) }
        if keyword("actor", p) { return beginTok(.participantActor, p, 5, SequenceLexer.idState) }
        if keyword("create", p) { return tok(.create, p, p + 6) }
        if keyword("destroy", p) { return beginTok(.destroy, p, 7, SequenceLexer.idState) }
        // 23-33
        if keyword("loop", p) { return beginTok(.loop, p, 4, SequenceLexer.lineState) }
        if keyword("rect", p) { return beginTok(.rect, p, 4, SequenceLexer.lineState) }
        if keyword("opt", p) { return beginTok(.opt, p, 3, SequenceLexer.lineState) }
        if keyword("alt", p) { return beginTok(.alt, p, 3, SequenceLexer.lineState) }
        if keyword("else", p) { return beginTok(.else, p, 4, SequenceLexer.lineState) }
        if keyword("par", p) { return beginTok(.par, p, 3, SequenceLexer.lineState) }
        if keyword("par_over", p) { return beginTok(.parOver, p, 8, SequenceLexer.lineState) }
        if keyword("and", p) { return beginTok(.and, p, 3, SequenceLexer.lineState) }
        if keyword("critical", p) { return beginTok(.critical, p, 8, SequenceLexer.lineState) }
        if keyword("option", p) { return beginTok(.option, p, 6, SequenceLexer.lineState) }
        if keyword("break", p) { return beginTok(.break, p, 5, SequenceLexer.lineState) }
        // 35-37
        if keyword("end", p) { return tok(.end, p, p + 3) }
        if keyword("left of", p) { return tok(.leftOf, p, p + 7) }
        if keyword("right of", p) { return tok(.rightOf, p, p + 8) }
        // 38-41: the word, then [ \t]+ and a character an actor can start with.
        if menuKeyword("links", p) { return tok(.links, p, p + 5) }
        if menuKeyword("link", p) { return tok(.link, p, p + 4) }
        if menuKeyword("properties", p) { return tok(.properties, p, p + 10) }
        if menuKeyword("details", p) { return tok(.details, p, p + 7) }
        // 42-45
        if keyword("over", p) { return tok(.over, p, p + 4) }
        if keyword("note", p) { return tok(.note, p, p + 4) }
        if keyword("activate", p) { return beginTok(.activate, p, 8, SequenceLexer.idState) }
        if keyword("deactivate", p) { return beginTok(.deactivate, p, 10, SequenceLexer.idState) }
        // 46: title\s[^#\n;]+   47: title:\s[^#\n;]+
        let title = titleEnd(p, false)
        if title >= 0 { return tok(.title, p, title) }
        let legacy = titleEnd(p, true)
        if legacy >= 0 { return tok(.legacyTitle, p, legacy) }
        // 48: accTitle\s*:\s*
        let accTitle = accStart("accTitle", ch(":"), p)
        if accTitle >= 0 {
            begin(SequenceLexer.accTitleState)
            return tok(.accTitle, p, accTitle)
        }
        // 50: accDescr\s*:\s*
        let accDescr = accStart("accDescr", ch(":"), p)
        if accDescr >= 0 {
            begin(SequenceLexer.accDescrState)
            return tok(.accDescr, p, accDescr)
        }
        // 52: accDescr\s*\{\s* (no token)
        let block = accStart("accDescr", ch("{"), p)
        if block >= 0 {
            begin(SequenceLexer.accDescrBlock)
            pos = block
            return nil
        }
        // 55-59
        if keyword("sequenceDiagram", p) { return tok(.sd, p, p + 15) }
        if keyword("autonumber", p) { return tok(.autonumber, p, p + 10) }
        if keyword("off", p) { return tok(.off, p, p + 3) }
        if p < n && c == ch(",") { return tok(.comma, p, p + 1) }
        if p < n && c == ch(";") { return tok(.newline, p, p + 1) }
        // 60: ACTOR
        let actor = actorEnd(p)
        if actor >= 0 { return tok(.actor, p, actor) }
        // 61-86: the arrows, in the grammar's order.
        for i in 0..<SequenceLexer.arrows.count where literal(SequenceLexer.arrows[i], p) {
            return tok(.arrow, p, p + SequenceLexer.arrows[i].count, SequenceLexer.arrowKinds[i])
        }
        // 87: ":"(?:(?:no)?wrap:)?[^#\n;]*, which compiles to ':' and then [^#\n;]*
        if p < n && c == ch(":") {
            var e = p + 1
            while e < n && view[e] != ch("#") && view[e] != ch("\n") && view[e] != ch(";") { e += 1 }
            return tok(.txt, p, e)
        }
        // 89-91
        if p < n && c == ch("+") { return tok(.plus, p, p + 1) }
        if p < n && c == ch("-") { return tok(.minus, p, p + 1) }
        if p < n && c == ch("(") && at(p + 1) == ch(")") { return tok(.central, p, p + 2) }
        // 92: <<EOF>>
        if p >= n { return tok(.newline, p, p) }
        // 93: . (a line terminator is white space, taken by rule 1)
        return tok(.invalid, p, p + 1)
    }

    private mutating func beginTok(_ kind: SeqTok, _ p: Int, _ len: Int, _ state: Int) -> SeqToken {
        begin(state)
        return tok(kind, p, p + len)
    }

    private func skipSpacesFrom(_ p: Int) -> Int {
        var i = p
        while i < n && CharClasses.isJsSpace(view[i]) { i += 1 }
        return i
    }

    private func skipLineSpacesFrom(_ p: Int) -> Int {
        var i = p
        while i < n && view[i] != ch("\n") && CharClasses.isJsSpace(view[i]) { i += 1 }
        return i
    }

    private func lineEndFrom(_ p: Int) -> Int {
        var i = p
        while i < n && view[i] != ch("\n") { i += 1 }
        return i
    }

    /// `word` at `p`, ASCII letters in any case (JavaScript's `/i` without `u`).
    private func literal(_ word: [UInt16], _ p: Int) -> Bool {
        if p < 0 || p + word.count > n { return false }
        for i in 0..<word.count where SequenceLexer.lower(view[p + i]) != SequenceLexer.lower(word[i]) { return false }
        return true
    }

    private func literal(_ word: String, _ p: Int) -> Bool { literal(Array(word.utf16), p) }

    private static func lower(_ c: UInt16) -> UInt16 { c >= ch("A") && c <= ch("Z") ? c + 32 : c }

    /// `word` at `p` (any case) and then `\b`.
    private func keyword(_ word: String, _ p: Int) -> Bool {
        let w = Array(word.utf16)
        if !literal(w, p) { return false }
        let e = p + w.count
        return e >= n || !CharClasses.isWord(view[e])
    }

    // `links`, `link`, `properties`, `details`: (?=[ \t]+[^\/\\\+\(\)<>:\n,;\s\-])
    private func menuKeyword(_ word: String, _ p: Int) -> Bool {
        let w = Array(word.utf16)
        if !literal(w, p) { return false }
        var e = p + w.count
        let blanks = e
        while e < n && (view[e] == ch(" ") || view[e] == ch("\t")) { e += 1 }
        if e == blanks || e >= n { return false }
        let c = view[e]
        if CharClasses.isJsSpace(c) { return false }
        switch c {
        case ch("/"), ch("\\"), ch("+"), ch("("), ch(")"), ch("<"), ch(">"), ch(":"), ch("\n"), ch(","), ch(";"), ch("-"): return false
        default: return true
        }
    }

    // NUM: ([0-9]+(\.[0-9]{1,2})?|\.[0-9]{1,2})(?=[ \n]+)
    private func numEnd(_ p: Int) -> Int {
        if p >= n { return -1 }
        if isDigit(at(p)) {
            var q = p
            while q < n && isDigit(view[q]) { q += 1 }
            if at(q) == ch(".") && isDigit(at(q + 1)) {
                if isDigit(at(q + 2)) && spaceOrNewline(q + 3) { return q + 3 }
                if spaceOrNewline(q + 2) { return q + 2 }
            }
            return spaceOrNewline(q) ? q : -1
        }
        if at(p) == ch(".") && isDigit(at(p + 1)) {
            if isDigit(at(p + 2)) && spaceOrNewline(p + 3) { return p + 3 }
            if spaceOrNewline(p + 2) { return p + 2 }
        }
        return -1
    }

    private func isDigit(_ c: UInt16) -> Bool { c >= ch("0") && c <= ch("9") }

    private func spaceOrNewline(_ i: Int) -> Bool { i < n && (view[i] == ch(" ") || view[i] == ch("\n")) }

    // title\s[^#\n;]+ (legacy: title:\s[^#\n;]+)
    private func titleEnd(_ p: Int, _ legacy: Bool) -> Int {
        let word = Array((legacy ? "title:" : "title").utf16)
        if !literal(word, p) { return -1 }
        let s = p + word.count
        if s >= n || !CharClasses.isJsSpace(view[s]) { return -1 }
        var e = s + 1
        while e < n && view[e] != ch("#") && view[e] != ch("\n") && view[e] != ch(";") { e += 1 }
        return e > s + 1 ? e : -1
    }

    // word\s*<punct>\s*
    private func accStart(_ word: String, _ punct: UInt16, _ p: Int) -> Int {
        let w = Array(word.utf16)
        if !literal(w, p) { return -1 }
        let q = skipSpacesFrom(p + w.count)
        if q >= n || view[q] != punct { return -1 }
        return skipSpacesFrom(q + 1)
    }

    // MARK: ACTOR (rule 60)
    //
    // Nothing follows the repetition, so the first match JavaScript finds takes every quantifier as
    // far as it goes: the first run, then each round while the look-ahead allows it and a character
    // other than the second class follows the dashes (see SequenceLexer.kt for the pattern).
    private func actorEnd(_ p: Int) -> Int {
        var i = p
        while i < n && !SequenceLexer.firstExcluded(view[i]) { i += 1 }
        if i == p { return -1 }
        while true {
            if arrowAhead(i) { break }
            var j = i
            while j < n && view[j] == ch("-") { j += 1 }
            if j >= n || SequenceLexer.restExcluded(view[j]) { break }
            var k = j
            while k < n && !SequenceLexer.restExcluded(view[k]) { k += 1 }
            i = k
        }
        return i
    }

    private static func firstExcluded(_ c: UInt16) -> Bool {
        switch c {
        case ch("/"), ch("\\"), ch("+"), ch("("), ch(")"), ch("<"), ch("-"), ch(">"), ch(":"), ch("\n"), ch(","), ch(";"): return true
        default: return false
        }
    }

    private static func restExcluded(_ c: UInt16) -> Bool {
        switch c {
        case ch("+"), ch("<"), ch("-"), ch(">"), ch(":"), ch("\n"), ch(","), ch(";"): return true
        default: return false
        }
    }

    // The look-ahead's alternatives, any case: -x, --x, -), --), -|\, -\, -/, -//, -|/, /|-, \|-, //-, \\-, --|\, --, ().
    private func arrowAhead(_ i: Int) -> Bool {
        let c = at(i)
        let d = at(i + 1)
        let e = at(i + 2)
        if c == ch("-") {
            if d == ch("x") || d == ch("X") || d == ch(")") || d == ch("\\") || d == ch("/") || d == ch("-") { return true }
            if d == ch("|") && (e == ch("\\") || e == ch("/")) { return true }
            return false
        }
        if c == ch("/") && d == ch("|") && e == ch("-") { return true }
        if c == ch("\\") && d == ch("|") && e == ch("-") { return true }
        if c == ch("/") && d == ch("/") && e == ch("-") { return true }
        if c == ch("\\") && d == ch("\\") && e == ch("-") { return true }
        if c == ch("(") && d == ch(")") { return true }
        return false
    }

    // MARK: ID: participant, actor, destroy, activate, deactivate

    private mutating func id() -> SeqToken? {
        let p = pos
        let c = at(p)
        // 2: ((?!\n)\s)+
        if p < n && c != ch("\n") && CharClasses.isJsSpace(c) {
            pos = skipLineSpacesFrom(p)
            return nil
        }
        // 3: #[^\n]*
        if p < n && c == ch("#") {
            pos = lineEndFrom(p)
            return nil
        }
        // 7: \@\{
        if p < n && c == ch("@") && at(p + 1) == ch("{") {
            begin(SequenceLexer.configState)
            return tok(.configStart, p, p + 2)
        }
        // 11: [^<>:\n,;@\s]+(?=\s*\@\{)   12: [^<>:\n,;@\s]+(?=\s+as\s)
        var r = p
        while r < n && !SequenceLexer.idExcluded(view[r]) && !CharClasses.isJsSpace(view[r]) { r += 1 }
        if r > p {
            let s = skipSpacesFrom(r)
            if at(s) == ch("@") && at(s + 1) == ch("{") { return tok(.actor, p, r) }
            if s > r && literal("as", s) && s + 2 < n && CharClasses.isJsSpace(view[s + 2]) {
                begin(SequenceLexer.aliasState)
                return tok(.actor, p, r)
            }
        }
        // 13: [^<>:\n,;@]+(?=\s*[\n;#]|$): the longest run that the look-ahead allows.
        var e = p
        while e < n && !SequenceLexer.idExcluded(view[e]) { e += 1 }
        if e > p {
            // Walk back from the end; `next` is the first non-space at or after q, `newline` whether a
            // line feed lies between.
            var q = e
            var next = skipSpacesFrom(e)
            var newline = hasNewline(e, next)
            while q > p {
                let ok = q >= n || newline || (next < n && (view[next] == ch(";") || view[next] == ch("#")))
                if ok {
                    pop()
                    return tok(.actor, p, q)
                }
                q -= 1
                if CharClasses.isJsSpace(view[q]) {
                    if view[q] == ch("\n") { newline = true }
                } else {
                    next = q
                    newline = false
                }
            }
        }
        // 14: [^<>:\n,;@]*\<[^\n]*
        if at(e) == ch("<") {
            pop()
            return tok(.invalid, p, lineEndFrom(e))
        }
        // 15: [^\n]+
        if p < n && c != ch("\n") {
            pop()
            return tok(.invalid, p, lineEndFrom(p))
        }
        return noMatch()
    }

    private func hasNewline(_ from: Int, _ to: Int) -> Bool {
        var i = from
        while i < to {
            if view[i] == ch("\n") { return true }
            i += 1
        }
        return false
    }

    private static func idExcluded(_ c: UInt16) -> Bool {
        switch c {
        case ch("<"), ch(">"), ch(":"), ch("\n"), ch(","), ch(";"), ch("@"): return true
        default: return false
        }
    }

    // MARK: ALIAS: after an id followed by ` as `

    private mutating func alias() -> SeqToken? {
        let p = pos
        let c = at(p)
        if p < n && c != ch("\n") && CharClasses.isJsSpace(c) {
            pos = skipLineSpacesFrom(p)
            return nil
        }
        if p < n && c == ch("#") {
            pos = lineEndFrom(p)
            return nil
        }
        // 21: as\b
        if keyword("as", p) {
            pop()
            pop()
            begin(SequenceLexer.lineState)
            return tok(.as, p, p + 2)
        }
        // 22: (?:) — an empty NEWLINE
        pop()
        pop()
        return tok(.newline, p, p)
    }

    // MARK: LINE: the rest of a line after `as`, a block keyword or `box`

    private mutating func line() -> SeqToken? {
        let p = pos
        let c = at(p)
        if p < n && c != ch("\n") && CharClasses.isJsSpace(c) {
            pos = skipLineSpacesFrom(p)
            return nil
        }
        if p < n && c == ch("#") {
            pos = lineEndFrom(p)
            return nil
        }
        // 34: (?:[:]?(?:no)?wrap:)?[^#\n;]*, which compiles to [^#\n;]* in effect
        var e = p
        while e < n && view[e] != ch("#") && view[e] != ch("\n") && view[e] != ch(";") { e += 1 }
        pop()
        return tok(.restOfLine, p, e)
    }

    // MARK: CONFIG: participant metadata `@{ … }`

    private mutating func config() -> SeqToken? {
        let p = pos
        if p >= n { return noMatch() }
        if view[p] != ch("}") {
            var e = p
            while e < n && view[e] != ch("}") { e += 1 }
            return tok(.configContent, p, e)
        }
        // 9: \}(?=\s+as\s)
        let s = skipSpacesFrom(p + 1)
        if s > p + 1 && literal("as", s) && s + 2 < n && CharClasses.isJsSpace(view[s + 2]) {
            pop()
            begin(SequenceLexer.aliasState)
            return tok(.configEnd, p, p + 1)
        }
        // 10
        pop()
        pop()
        return tok(.configEnd, p, p + 1)
    }

    // MARK: acc_title, acc_descr: (?!\n||)*[^\n]*, which is [^\n]*

    private mutating func restOfLineValue(_ kind: SeqTok) -> SeqToken {
        let p = pos
        pop()
        return tok(kind, p, lineEndFrom(p))
    }

    // MARK: acc_descr_multiline

    private mutating func descrBlock() -> SeqToken? {
        let p = pos
        // 53: [\}] (no token)
        if p < n && view[p] == ch("}") {
            pop()
            pos = p + 1
            return nil
        }
        // 54: [^\}]* (it matches empty at the end of the input, as in Mermaid)
        var e = p
        while e < n && view[e] != ch("}") { e += 1 }
        return tok(.accDescrMultilineValue, p, e)
    }

    static let initialState = 0
    static let idState = 1
    static let aliasState = 2
    static let lineState = 3
    static let configState = 4
    static let accTitleState = 5
    static let accDescrState = 6
    static let accDescrBlock = 7

    private static let arrows: [[UInt16]] = [
        "->>", "<<->>", "-->>", "<<-->>", "->", "-->", "-x", "--x", "-)", "--)",
        "--|\\", "--|/", "--\\\\", "--//", "/|--", "\\|--", "//--", "\\\\--",
        "-|\\", "-|/", "-\\\\", "-//", "/|-", "\\|-", "//-", "\\\\-",
    ].map { Array($0.utf16) }

    private static let arrowKinds: [SequenceEventKind] = [
        .solid, .bidirectionalSolid, .dotted, .bidirectionalDotted, .solidOpen, .dottedOpen, .solidCross, .dottedCross, .solidPoint,
        .dottedPoint,
        .solidTopDotted, .solidBottomDotted, .stickTopDotted, .stickBottomDotted,
        .solidArrowTopReverseDotted, .solidArrowBottomReverseDotted, .stickArrowTopReverseDotted, .stickArrowBottomReverseDotted,
        .solidTop, .solidBottom, .stickTop, .stickBottom,
        .solidArrowTopReverse, .solidArrowBottomReverse, .stickArrowTopReverse, .stickArrowBottomReverse,
    ]

    /// Placeholders for an entity's `#` and `;`: neither white space, nor a word character, nor in any rule's class.
    private static let entityStart: UInt16 = 0xFB02
    private static let entityEnd: UInt16 = 0x00DF

    /// `text` with each `#\w+;` (Mermaid's encodeEntities pattern, found left to right without overlap)
    /// having its `#` and `;` replaced by placeholders.
    static func encodedView(_ text: [UInt16]) -> [UInt16] {
        var v = text
        var i = 0
        while i < v.count {
            if v[i] == ch("#") {
                var j = i + 1
                while j < v.count && CharClasses.isWord(v[j]) { j += 1 }
                if j > i + 1 && j < v.count && v[j] == ch(";") {
                    v[i] = entityStart
                    v[j] = entityEnd
                    i = j + 1
                    continue
                }
            }
            i += 1
        }
        return v
    }
}
