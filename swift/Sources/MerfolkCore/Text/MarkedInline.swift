// marked 16's inline lexer (GitHub-flavoured, no `breaks`), as Mermaid 12.2.0 draws its tokens: the
// text of a paragraph in a Markdown label, with `strong` and `em` as bold and italic, an `escape` as its
// character, and every other token (code span, link, strikethrough, autolink, HTML, line break) as its
// source text. Ported from marked's Lexer.inlineTokens and Tokenizer (marked: MIT License, Copyright
// (c) 2018+ MarkedJS, (c) 2011-2018 Christopher Jeffrey; the full notice is in THIRD_PARTY_NOTICES.md).
// marked's rules are regular expressions; each is a hand-written scanner here, so both languages match
// to the unit, and Unicode's P, S, L and N classes come from MermaidTables. marked lexes the text of an
// emphasis again for what is inside it: here an explicit stack of frames, never recursion. Text is
// UTF-16 code units.
//
// Bounded work. marked's rules scan ahead, and on text that never closes (`**a ` thousands of times,
// `<!--` or `[a](` repeated) they scan the rest of the text again from every start: quadratic in the
// label, seconds for a long one. The same answers come from indexes built once per text or per frame:
// where each closer next occurs, each forward walk's answer remembered for every position it passed,
// and for emphasis the right-delimiter regex's matches with, per left delimiter, the least running
// total a closing match reaches, so one that never closes is known at once. Two bounds change what is
// drawn, only for text no one writes: emphasis nested more than maxDepth deep is lexed as text,
// and a URL's trailing punctuation is dropped in at most maxBackpedal passes. Each lex charges its
// text's length to the render's Control.
//
// Port changes line by line to MarkedInline.kt.

package enum MarkedInline {
    /// Bold, as a style bit for `lex`.
    static let bold = 1

    /// Italic, as a style bit for `lex`.
    static let italic = 2

    fileprivate static let none = -1

    /// Most emphasis frames open at once, the paragraph's own included: deeper emphasis is lexed as text.
    static let maxDepth = 32

    /// Most passes of a URL's `_backpedal`; marked repeats it until nothing changes, one character a pass.
    static let maxBackpedal = 64

    /// A memo entry not yet known.
    fileprivate static let unknown = -2

    /// Appends paragraph `text` as Mermaid draws it to `out`, and each appended unit's style bits
    /// (`bold`, `italic`) to `styles`. Charges `control` one unit per unit of `text`; when it says stop,
    /// appends the text as it is.
    static func lex(_ text: [UInt16], _ out: inout [UInt16], _ styles: inout [Int], _ control: Control? = nil) {
        if let control, !control.charge(text.count) {
            out.append(contentsOf: text)
            styles.append(contentsOf: [Int](repeating: 0, count: text.count))
            return
        }
        let lexer = MarkedLexer(text)
        lexer.run()
        out.append(contentsOf: lexer.out)
        styles.append(contentsOf: lexer.styles)
    }

    /// `lex` alone on `text`, charging `control`, as the performance gate's coverage entries run it
    /// (swift/Bench/Coverage.swift; Coverage.kt calls `lex` itself): the UTF-16 units it wrote.
    package static func lexAlone(_ text: String, _ control: Control) -> Int {
        var out: [UInt16] = []
        var styles: [Int] = []
        lex(Array(text.utf16), &out, &styles, control)
        return out.count
    }
}

/// Index arrays from the end of a text of `n` units: `next[i]` is the first position at or after `i`
/// where `at` holds, or `n`.
private func nextWhere(_ n: Int, _ at: (Int) -> Bool) -> [Int] {
    var next = [Int](repeating: n, count: n + 1)
    var i = n - 1
    while i >= 0 {
        next[i] = at(i) ? i : next[i + 1]
        i -= 1
    }
    return next
}

// MARK: Characters

/// The code point at `i` of `t` (a pair read whole only when both halves are before `end`).
private func cp(_ t: [UInt16], _ i: Int, _ end: Int) -> Int {
    let c = i >= 0 && i < t.count ? t[i] : 0
    if c >= 0xD800 && c <= 0xDBFF && i + 1 < end && i + 1 < t.count {
        let d = t[i + 1]
        // parity: c and d are UTF-16 units.
        if d >= 0xDC00 && d <= 0xDFFF { return 0x10000 + ((Int(c) - 0xD800) << 10) + (Int(d) - 0xDC00) }
    }
    return Int(c)
}

private func cpLen(_ t: [UInt16], _ i: Int, _ end: Int) -> Int { cp(t, i, end) >= 0x10000 ? 2 : 1 }

private func isSpace(_ code: Int) -> Bool { code >= 0 && code < 0x10000 && CharClasses.isJsSpace(UInt16(code)) }

private func isPunct(_ code: Int) -> Bool { MermaidTables.isPunctuationOrSymbol(code) }

private func notPunctSpace(_ code: Int, _ ast: Bool) -> Bool { (!isSpace(code) && !isPunct(code)) || (ast && code == Int(ch("~"))) }

private func punctSpace(_ code: Int, _ ast: Bool) -> Bool { (isSpace(code) || isPunct(code)) && !(ast && code == Int(ch("~"))) }

private func punctOnly(_ code: Int, _ ast: Bool) -> Bool { isPunct(code) && !(ast && code == Int(ch("~"))) }

/// emStrongRDelimAst (`ast`) or emStrongRDelimUnd over a frame's masked text `m`, indexed: the match the
/// global regex finds at each position (all but the alternative anchored at the start, which
/// `MarkedLexer.emStrong` checks itself), the first match at or after each position, and for each class
/// of left delimiter (its length mod 3) the least running total that any closing match brings it to,
/// from each match on. A left delimiter that never closes, which marked finds by scanning the rest of
/// the text, is then known in constant time; one that closes walks the matches up to its closer, text
/// the frame then steps over.
private final class MarkedDelims {
    static let inf = Int.max / 4

    let len: Int

    /// The match at each position: its end (`none` for none), capture group (0 to 6) and group length.
    var matchEnd: [Int]
    var group: [Int]
    var rLen: [Int]

    /// The first match at or after each position, stepping by code points as the regex does; `none` for none.
    var next: [Int]

    /// Per class (left length mod 3), per match: the least running total over the closing matches from it (`inf` for none).
    var least: [[Int]]

    init(_ m: [UInt16], _ ast: Bool) {
        let len = m.count
        self.len = len
        let none = MarkedInline.none
        let d = ast ? ch("*") : ch("_")
        matchEnd = [Int](repeating: none, count: len)
        group = [Int](repeating: 0, count: len)
        rLen = [Int](repeating: 0, count: len)
        next = [Int](repeating: none, count: len + 1)
        least = [[Int]](repeating: [Int](repeating: MarkedDelims.inf, count: len), count: 3)
        let nextD = nextWhere(len) { m[$0] == d }
        let runEnd = nextWhere(len) { m[$0] != d }
        for q in 0..<len {
            let c0 = cp(m, q, len)
            // parity: d is a UTF-16 unit.
            if c0 != Int(d) {
                // [^d]+(?=[^d]): the run of other characters to the next d (or the end), all but its last.
                let nd = nextD[q]
                let pair = nd - 2 >= q && UTF16.isLeadSurrogate(m[nd - 2]) && UTF16.isTrailSurrogate(m[nd - 1])
                let lastStart = pair ? nd - 2 : nd - 1
                if lastStart > q {
                    matchEnd[q] = lastStart
                    group[q] = 0
                    continue
                }
            }
            let runStart = q + cpLen(m, q, len)
            let rEnd = runStart < len ? runEnd[runStart] : runStart
            // parity: d is a UTF-16 unit.
            if rEnd == runStart || c0 == Int(d) { continue }
            let after = rEnd < len ? cp(m, rEnd, len) : none
            var g = -1
            if punctOnly(c0, ast) && (after == none || isSpace(after)) {
                g = 1
            } else if notPunctSpace(c0, ast) && (after == none || punctSpace(after, ast)) {
                g = 2
            } else if punctSpace(c0, ast) && after != none && notPunctSpace(after, ast) {
                g = 3
            } else if isSpace(c0) && after != none && punctOnly(after, ast) {
                g = 4
            } else if punctOnly(c0, ast) && after != none && punctOnly(after, ast) {
                g = 5
            } else if ast && notPunctSpace(c0, true) && after != none && notPunctSpace(after, true) {
                g = 6
            }
            if g < 0 { continue }
            matchEnd[q] = rEnd
            group[q] = g
            rLen[q] = rEnd - runStart
        }
        var q = len - 1
        while q >= 0 {
            if matchEnd[q] != none {
                next[q] = q
            } else {
                let s = q + cpLen(m, q, len)
                next[q] = s >= len ? none : next[s]
            }
            q -= 1
        }
        q = len - 1
        while q >= 0 {
            defer { q -= 1 }
            if matchEnd[q] == none { continue }
            let nx = next[matchEnd[q]]
            for c in 0..<3 {
                let g = group[q]
                let r = rLen[q]
                var delta = 0
                var closing = false
                if g == 3 || g == 4 {
                    delta = r
                } else if g == 1 || g == 2 || ((g == 5 || g == 6) && !(c != 0 && (c + r) % 3 == 0)) {
                    delta = -r
                    closing = true
                }
                let rest = nx == none ? MarkedDelims.inf : least[c][nx]
                var best = closing ? delta : MarkedDelims.inf
                if rest != MarkedDelims.inf && delta + rest < best { best = delta + rest }
                least[c][q] = best
            }
        }
    }
}

/// One inlineTokens call: the text `[start, end)` of the source, its masked copy, and where it has got to.
private final class MarkedFrame {
    let start: Int
    let end: Int
    let masked: [UInt16]
    let style: Int
    var pos: Int
    var prevChar = MarkedInline.none
    var keepPrev = false

    /// The right delimiters of `*` and of `_` in `masked`, indexed at the first emphasis tried here.
    var ast: MarkedDelims?
    var und: MarkedDelims?

    /// Per position up to `end`: where a link label from there ends, and a strikethrough of one and of two tildes.
    var labelEnds: [Int]?
    var dels1: [Int]?
    var dels2: [Int]?

    /// Per position from `start` to `end`: the last link destination end at or before it that a title and `)` can follow.
    var tails: [Int]?

    init(_ start: Int, _ end: Int, _ masked: [UInt16], _ style: Int) {
        self.start = start
        self.end = end
        self.masked = masked
        self.style = style
        pos = start
    }
}

private final class MarkedLexer {
    let s: [UInt16]
    var out: [UInt16] = []
    var styles: [Int] = []
    /// marked's `state.inLink`: inside `<a …>`, where bare URLs are not links.
    var inLink = false
    var stack: [MarkedFrame] = []

    /// The frame being lexed: the one whose end the tokenizers are given.
    var frame: MarkedFrame?

    let n: Int

    // Where each closer next occurs in `s` (each built at its first use): `-->`, `?>`, `]]>`, `>`; a
    // space, tab, line feed or control character; anything but a space or tab; anything but
    // JavaScript white space.
    private var commentEnds: [Int]?
    private var piEnds: [Int]?
    private var cdataEnds: [Int]?
    private var gts: [Int]?
    private var hrefStops: [Int]?
    private var nonBlanks: [Int]?
    private var nonSpaces: [Int]?

    // For link titles, per closer (`"`, `'`, `)`): the next one not after a backslash, and the last one
    // at or before each position that JavaScript white space and `)` follow.
    private var unescaped: [[Int]]?
    private var closing: [[Int]]?

    init(_ s: [UInt16]) {
        self.s = s
        n = s.count
    }

    private func index(_ a: [Int], _ q: Int) -> Int { a[max(0, min(q, n))] }

    private func commentEnd(_ q: Int) -> Int {
        if commentEnds == nil {
            commentEnds = nextWhere(n) { i in i + 2 < self.n && self.s[i] == ch("-") && self.s[i + 1] == ch("-") && self.s[i + 2] == ch(">") }
        }
        return index(commentEnds ?? [], q)
    }

    private func piEnd(_ q: Int) -> Int {
        if piEnds == nil { piEnds = nextWhere(n) { i in i + 1 < self.n && self.s[i] == ch("?") && self.s[i + 1] == ch(">") } }
        return index(piEnds ?? [], q)
    }

    private func cdataEnd(_ q: Int) -> Int {
        if cdataEnds == nil {
            cdataEnds = nextWhere(n) { i in i + 2 < self.n && self.s[i] == ch("]") && self.s[i + 1] == ch("]") && self.s[i + 2] == ch(">") }
        }
        return index(cdataEnds ?? [], q)
    }

    private func gt(_ q: Int) -> Int {
        if gts == nil { gts = nextWhere(n) { i in self.s[i] == ch(">") } }
        return index(gts ?? [], q)
    }

    private func hrefStop(_ q: Int) -> Int {
        if hrefStops == nil {
            hrefStops = nextWhere(n) { i in self.s[i] == ch(" ") || self.s[i] == ch("\t") || self.s[i] == ch("\n") || self.s[i] <= 0x1F }
        }
        return index(hrefStops ?? [], q)
    }

    private func nonBlank(_ q: Int) -> Int {
        if nonBlanks == nil { nonBlanks = nextWhere(n) { i in self.s[i] != ch(" ") && self.s[i] != ch("\t") } }
        return index(nonBlanks ?? [], q)
    }

    private func nonSpace(_ q: Int) -> Int {
        if nonSpaces == nil { nonSpaces = nextWhere(n) { i in !CharClasses.isJsSpace(self.s[i]) } }
        return index(nonSpaces ?? [], q)
    }

    private func closerIndex(_ c: UInt16) -> Int { c == ch("\"") ? 0 : c == ch("'") ? 1 : 2 }

    private func titleIndexes() {
        if unescaped != nil { return }
        let closers = [ch("\""), ch("'"), ch(")")]
        var u: [[Int]] = []
        var c: [[Int]] = []
        for k in 0..<3 {
            let closer = closers[k]
            u.append(nextWhere(n) { i in self.s[i] == closer && i > 0 && self.s[i - 1] != ch("\\") })
            var last = [Int](repeating: MarkedInline.none, count: n + 1)
            var found = MarkedInline.none
            for i in 0...n {
                if i < n && s[i] == closer {
                    let e = nonSpace(i + 1)
                    if e < n && s[e] == ch(")") { found = i }
                }
                last[i] = found
            }
            c.append(last)
        }
        unescaped = u
        closing = c
    }

    /// The unit at `i`, or 0 out of range.
    func at(_ i: Int) -> UInt16 { i >= 0 && i < s.count ? s[i] : 0 }

    func run() {
        stack.append(MarkedFrame(0, s.count, mask(0, s.count), 0))
        while let f = stack.last {
            if f.pos >= f.end {
                stack.removeLast()
                continue
            }
            step(f)
        }
    }

    private func emit(_ from: Int, _ to: Int, _ style: Int) {
        var k = from
        while k < to {
            out.append(at(k))
            styles.append(style)
            k += 1
        }
    }

    /// One token of frame `f`, as inlineTokens' loop takes it.
    private func step(_ f: MarkedFrame) {
        frame = f
        if !f.keepPrev { f.prevChar = MarkedInline.none }
        f.keepPrev = false
        let i = f.pos
        let end = f.end
        // escape
        if at(i) == ch("\\") && i + 1 < end && isAsciiPunctuation(at(i + 1)) {
            emit(i + 1, i + 2, f.style)
            f.pos = i + 2
            return
        }
        // tag
        var n = tag(i, end)
        if n > 0 {
            if !inLink && startsWithIgnoreCase(i, i + n, "<a ") {
                inLink = true
            } else if inLink && startsWithIgnoreCase(i, i + n, "</a>") {
                inLink = false
            }
            emitRaw(f, n)
            return
        }
        n = link(i, end)
        if n > 0 {
            emitRaw(f, n)
            return
        }
        if reflink(i, end) {
            // No link definitions: marked gives the first character as text.
            emitRaw(f, 1)
            return
        }
        if stack.count < MarkedInline.maxDepth, let em = emStrong(f, i) {
            let rawLength = em[0]
            let strong = em[1] == 0
            let d = strong ? 2 : 1
            f.pos = i + rawLength
            let innerStart = i + d
            let innerEnd = max(innerStart, i + rawLength - d)
            stack.append(MarkedFrame(innerStart, innerEnd, mask(innerStart, innerEnd), f.style | (strong ? MarkedInline.bold : MarkedInline.italic)))
            return
        }
        n = codespan(i, end)
        if n <= 0 { n = br(i, end) }
        if n <= 0 { n = del(i, end) }
        if n <= 0 { n = autolink(i, end) }
        if n <= 0 && !inLink { n = url(i, end) }
        if n > 0 {
            emitRaw(f, n)
            return
        }
        n = inlineText(i, end)
        emit(i, i + n, f.style)
        f.pos = i + n
        if at(i + n - 1) != ch("_") { f.prevChar = Int(at(i + n - 1)) }
        f.keepPrev = true
    }

    private func emitRaw(_ f: MarkedFrame, _ n: Int) {
        emit(f.pos, f.pos + n, f.style)
        f.pos += n
    }

    // MARK: Characters

    func isAsciiPunctuation(_ c: UInt16) -> Bool {
        (c >= ch("!") && c <= ch("/")) || (c >= ch(":") && c <= ch("@")) || (c >= ch("[") && c <= ch("`")) || (c >= ch("{") && c <= ch("~"))
    }

    func isAsciiWord(_ c: UInt16) -> Bool { CharClasses.isWord(c) }

    func isAsciiAlpha(_ c: UInt16) -> Bool { (c >= ch("a") && c <= ch("z")) || (c >= ch("A") && c <= ch("Z")) }

    func isAsciiAlnum(_ c: UInt16) -> Bool { isAsciiAlpha(c) || (c >= ch("0") && c <= ch("9")) }

    func lower(_ c: UInt16) -> UInt16 { c >= ch("A") && c <= ch("Z") ? c + 32 : c }

    /// Whether `[at, end)` starts with `prefix`, ignoring ASCII case.
    func startsWithIgnoreCase(_ at: Int, _ end: Int, _ prefix: String) -> Bool {
        var k = at
        for u in prefix.utf16 {
            if k >= end || lower(self.at(k)) != u { return false }
            k += 1
        }
        return true
    }

    func startsWith(_ at: Int, _ end: Int, _ prefix: String) -> Bool {
        var k = at
        for u in prefix.utf16 {
            if k >= end || self.at(k) != u { return false }
            k += 1
        }
        return true
    }

    // MARK: The masked source (inlineTokens' first pass)

    /// The frame text `[start, end)` as inlineTokens masks it for emphasis: each `\` before a
    /// punctuation or symbol character becomes `++` (anyPunctuation), then each link `[…](…)`, code
    /// span and HTML tag becomes `[aaa]` of its length (blockSkip). An escaped astral character makes
    /// the copy shorter, as in marked.
    func mask(_ start: Int, _ end: Int) -> [UInt16] {
        var n: [UInt16] = []
        let lo = max(0, start)
        let hi = min(end, s.count)
        n.reserveCapacity(max(0, hi - lo))
        // anyPunctuation, with the regex's lastIndex kept from the text before each replacement: in one
        // pass over the text, so the search goes on that many units past the `++` (one more after an
        // astral character, whose match is a unit longer than its replacement).
        var copied = lo
        var q = lo
        while q < hi {
            if s[q] == ch("\\") && q + 1 < hi && isPunct(cp(s, q + 1, hi)) {
                let matchLength = 1 + cpLen(s, q + 1, hi)
                if copied < q { n.append(contentsOf: s[copied..<q]) }
                n.append(ch("+"))
                n.append(ch("+"))
                copied = min(q + matchLength, hi)
                q = copied + (matchLength - 2)
                continue
            }
            q += cpLen(s, q, hi)
        }
        if copied < hi { n.append(contentsOf: s[copied..<hi]) }
        // blockSkip.
        var p = 0
        while p < n.count {
            let m = blockSkipAt(n, p)
            if m > 0 {
                n[p] = ch("[")
                var k = p + 1
                while k < p + m - 1 {
                    n[k] = ch("a")
                    k += 1
                }
                n[p + m - 1] = ch("]")
                p += m
            } else {
                p += 1
            }
        }
        return n
    }

    /// blockSkip at `p`: a link `[…](…)`, a code span not after a backtick, or `<…>`; its length or 0.
    private func blockSkipAt(_ n: [UInt16], _ p: Int) -> Int {
        let len = n.count
        let c = n[p]
        if c == ch("[") {
            var q = p + 1
            while q < len {
                let d = n[q]
                if d == ch("]") {
                    if q + 1 < len && n[q + 1] == ch("(") {
                        let close = maskedParens(n, q + 2)
                        if close > 0 { return close - p }
                    }
                    return 0
                }
                if d == ch("[") { return 0 }
                if d == ch("`") {
                    let e = backtickSpan(n, q, len)
                    if e < 0 { return 0 }
                    q = e
                    continue
                }
                q += 1
            }
            return 0
        }
        if c == ch("`") {
            if p > 0 && n[p - 1] == ch("`") { return 0 }
            let e = backtickSpan(n, p, len)
            return e > 0 ? e - p : 0
        }
        if c == ch("<") {
            if p + 1 < len && n[p + 1] == ch(" ") { return 0 }
            var q = p + 1
            while q < len {
                if n[q] == ch("<") { return 0 }
                if n[q] == ch(">") { return q + 1 - p }
                q += 1
            }
        }
        return 0
    }

    /// `` (`+)[^`]+\1(?!`) `` at `p`: the end of the span, or -1.
    private func backtickSpan(_ n: [UInt16], _ p: Int, _ len: Int) -> Int {
        var q = p
        while q < len && n[q] == ch("`") { q += 1 }
        let count = q - p
        if q >= len || n[q] == ch("`") { return -1 }
        while q < len && n[q] != ch("`") { q += 1 }
        if q >= len { return -1 }
        var r = q
        while r < len && n[r] == ch("`") { r += 1 }
        return r - q == count ? r : -1
    }

    /// blockSkip's `\((?:\\[\s\S]|[^\\\(\)]|\((?:\\[\s\S]|[^\\\(\)])*\))*\)` content from `q0`: the end after `)`, or -1.
    private func maskedParens(_ n: [UInt16], _ q0: Int) -> Int {
        let len = n.count
        var q = q0
        while q < len {
            let d = n[q]
            if d == ch("\\") {
                if q + 1 >= len { return -1 }
                q += 2
                continue
            }
            if d == ch(")") { return q + 1 }
            if d == ch("(") {
                var r = q + 1
                while r < len {
                    let e = n[r]
                    if e == ch("\\") {
                        if r + 1 >= len { return -1 }
                        r += 2
                        continue
                    }
                    if e == ch("(") { return -1 }
                    if e == ch(")") { break }
                    r += 1
                }
                if r >= len { return -1 }
                q = r + 1
                continue
            }
            q += 1
        }
        return -1
    }

    // MARK: emStrong

    /// marked's emStrong at `i` in `f`: the raw length and 0 for `strong` or 1 for `em`, or nil. The
    /// left delimiter is emStrongLDelim; the right one is found by running emStrongRDelimAst (for `*`)
    /// or emStrongRDelimUnd (for `_`) over the masked text after it, counting delimiters as marked does.
    private func emStrong(_ f: MarkedFrame, _ i: Int) -> [Int]? {
        let end = f.end
        let c = at(i)
        if c != ch("*") && c != ch("_") { return nil }
        var k = i
        while k < end && at(k) == c { k += 1 }
        if k >= end { return nil }
        let next = cp(s, k, end)
        if isSpace(next) { return nil }
        var punctAfter = false
        var wordAfter = false
        if c == ch("*") {
            punctAfter = isPunct(next) && next != Int(ch("~"))
        } else {
            if next != Int(ch("~")) && isPunct(next) { punctAfter = true } else { wordAfter = true }
        }
        let lLength = k - i
        // `_` cannot open between letters or digits.
        if wordAfter && f.prevChar != MarkedInline.none && MermaidTables.isLetterOrNumber(f.prevChar) { return nil }
        if punctAfter && f.prevChar != MarkedInline.none && !isPrevPunctuation(f.prevChar) { return nil }
        let m = f.masked
        let srcLength = end - i
        let from = max(0, m.count - srcLength + lLength)
        let ast = c == ch("*")
        let delims: MarkedDelims
        if let known = ast ? f.ast : f.und {
            delims = known
        } else {
            delims = MarkedDelims(m, ast)
            if ast { f.ast = delims } else { f.und = delims }
        }
        // The regex runs over the masked text from `from` (as marked's over its tail): first the
        // alternative anchored there, then the matches from where each ends.
        let none = MarkedInline.none
        let anchored = anchoredEnd(m, from, ast)
        var node = anchored >= 0 ? delims.next[anchored] : delims.next[min(from, m.count)]
        if node == none || lLength + delims.least[lLength % 3][node] > 0 { return nil }
        var delimTotal = lLength
        var midDelimTotal = 0
        while node != none {
            let group = delims.group[node]
            let following = delims.next[delims.matchEnd[node]]
            if group == 0 {
                node = following
                continue
            }
            var rLength = delims.rLen[node]
            if group == 3 || group == 4 {
                delimTotal += rLength
                node = following
                continue
            } else if group == 5 || group == 6 {
                if lLength % 3 != 0 && (lLength + rLength) % 3 == 0 {
                    midDelimTotal += rLength
                    node = following
                    continue
                }
            }
            delimTotal -= rLength
            if delimTotal > 0 {
                node = following
                continue
            }
            rLength = min(rLength, rLength + delimTotal + midDelimTotal)
            let lastCharLength = cpLen(m, node, m.count)
            let rawLength = min(srcLength, lLength + (node - from) + lastCharLength + rLength)
            return [rawLength, min(lLength, rLength) % 2 == 1 ? 1 : 0]
        }
        return nil
    }

    /// marked's `punctuation` rule on the character before a delimiter: white space, punctuation or a symbol, not `*` or `_`.
    private func isPrevPunctuation(_ unit: Int) -> Bool {
        if unit == Int(ch("*")) || unit == Int(ch("_")) { return false }
        if unit >= 0xD800 && unit <= 0xDFFF { return false }
        return isSpace(unit) || isPunct(unit)
    }

    /// The right-delimiter regex's alternative anchored at the start of the text after a left delimiter,
    /// at `from` in `m`: `^[^_*]*?__[^_*]*?\*[^_*]*?(?=__)` (for `_`: the same with `**` and `_`). Where its
    /// match ends, or `none`. The other alternatives are `MarkedDelims`': (?!d)punct(d+)(?=\s|$) is group
    /// 1, notPunctSpace(d+)(?!d)(?=punctSpace|$) 2, (?!d)punctSpace(d+)(?=notPunctSpace) 3,
    /// \s(d+)(?!d)(?=punct) 4, (?!d)punct(d+)(?!d)(?=punct) 5, notPunctSpace(\*+)(?=notPunctSpace) 6 (for
    /// `*` only), and [^d]+(?=[^d]) none.
    private func anchoredEnd(_ m: [UInt16], _ from: Int, _ ast: Bool) -> Int {
        let len = m.count
        let d = ast ? ch("*") : ch("_")
        let other = ast ? ch("_") : ch("*")
        var q = from
        while q < len && m[q] != ch("_") && m[q] != ch("*") { q += 1 }
        if q + 1 < len && m[q] == other && m[q + 1] == other {
            q += 2
            while q < len && m[q] != ch("_") && m[q] != ch("*") { q += 1 }
            if q < len && m[q] == d {
                q += 1
                while q < len && m[q] != ch("_") && m[q] != ch("*") { q += 1 }
                if q + 1 < len && m[q] == other && m[q + 1] == other { return q }
            }
        }
        return MarkedInline.none
    }

    // MARK: The other tokenizers, each anchored at `i` and ending by `end`; a length, or 0

    /// marked's `tag`: an HTML comment, closing tag, opening tag, processing instruction, declaration or CDATA.
    func tag(_ i: Int, _ end: Int) -> Int {
        if at(i) != ch("<") || i + 1 >= end { return 0 }
        if startsWith(i, end, "<!--") {
            let q = i + 4
            if q < end && at(q) == ch(">") { return q + 1 - i }
            if q + 1 < end && at(q) == ch("-") && at(q + 1) == ch(">") { return q + 2 - i }
            let e = commentEnd(q)
            return e + 2 < end ? e + 3 - i : 0
        }
        if at(i + 1) == ch("/") {
            var q = i + 2
            if q >= end || !isAsciiAlpha(at(q)) { return 0 }
            q += 1
            while q < end && (isAsciiWord(at(q)) || at(q) == ch(":") || at(q) == ch("-")) { q += 1 }
            while q < end && CharClasses.isJsSpace(at(q)) { q += 1 }
            return q < end && at(q) == ch(">") ? q + 1 - i : 0
        }
        if isAsciiAlpha(at(i + 1)) {
            var q = i + 2
            while q < end && (isAsciiWord(at(q)) || at(q) == ch("-")) { q += 1 }
            while true {
                // \s*\/?> ends the tag (the attributes are lazy).
                var e = q
                while e < end && CharClasses.isJsSpace(at(e)) { e += 1 }
                if e < end && at(e) == ch("/") { e += 1 }
                if e < end && at(e) == ch(">") { return e + 1 - i }
                // \s+[a-zA-Z:_][\w.:-]*(?:\s*=\s*value)?
                var a = q
                while a < end && CharClasses.isJsSpace(at(a)) { a += 1 }
                if a == q || a >= end || !(isAsciiAlpha(at(a)) || at(a) == ch(":") || at(a) == ch("_")) { return 0 }
                a += 1
                while a < end && (isAsciiWord(at(a)) || at(a) == ch(".") || at(a) == ch(":") || at(a) == ch("-")) { a += 1 }
                var v = a
                while v < end && CharClasses.isJsSpace(at(v)) { v += 1 }
                if v < end && at(v) == ch("=") {
                    v += 1
                    while v < end && CharClasses.isJsSpace(at(v)) { v += 1 }
                    if v < end && (at(v) == ch("\"") || at(v) == ch("'")) {
                        let quote = at(v)
                        var w = v + 1
                        while w < end && at(w) != quote { w += 1 }
                        if w >= end { return 0 }
                        a = w + 1
                    } else {
                        var w = v
                        while w < end && !CharClasses.isJsSpace(at(w)) && at(w) != ch("\"") && at(w) != ch("'") && at(w) != ch("=") &&
                            at(w) != ch("<") && at(w) != ch(">") && at(w) != ch("`") {
                            w += 1
                        }
                        if w == v { return 0 }
                        a = w
                    }
                }
                q = a
            }
        }
        if at(i + 1) == ch("?") {
            let e = piEnd(i + 2)
            return e + 1 < end ? e + 2 - i : 0
        }
        if at(i + 1) == ch("!") {
            if startsWith(i, end, "<![CDATA[") {
                let e = cdataEnd(i + 9)
                return e + 2 < end ? e + 3 - i : 0
            }
            var q = i + 2
            if q >= end || !isAsciiAlpha(at(q)) { return 0 }
            while q < end && isAsciiAlpha(at(q)) { q += 1 }
            if q >= end || !CharClasses.isJsSpace(at(q)) { return 0 }
            let e = gt(q + 1)
            if e < end { return e + 1 - i }
        }
        return 0
    }

    /// A link label (marked's `_label`) from `q0`, up to its `]`: nested `[…]`, escapes, code spans and
    /// other characters, lazily. The index of the `]`, or -1. The walk depends only on where it is and on
    /// `end` (the frame's), so its answer is kept for every position it passed: each link and reference
    /// link tried in the frame walks only text no earlier one did.
    private func labelEnd(_ q0: Int, _ end: Int) -> Int {
        guard let f = frame, f.end == end else {
            var none: [Int] = []
            return labelSteps(q0, end, &none, false)
        }
        var memo = f.labelEnds ?? [Int](repeating: MarkedInline.unknown, count: end + 1)
        f.labelEnds = nil
        let answer = labelSteps(q0, end, &memo, true)
        f.labelEnds = memo
        return answer
    }

    private func labelSteps(_ q0: Int, _ end: Int, _ memo: inout [Int], _ remember: Bool) -> Int {
        var passed: [Int] = []
        let answer = labelWalk(q0, end, memo, remember, &passed)
        if remember {
            for q in passed where q >= 0 && q < memo.count { memo[q] = answer }
        }
        return answer
    }

    private func labelWalk(_ q0: Int, _ end: Int, _ memo: [Int], _ remember: Bool, _ passed: inout [Int]) -> Int {
        var q = q0
        while q < end {
            if remember && q >= 0 && q < memo.count {
                if memo[q] != MarkedInline.unknown { return memo[q] }
                passed.append(q)
            }
            let c = at(q)
            if c == ch("]") { return q }
            if c == ch("[") {
                var r = q + 1
                while r < end && at(r) != ch("]") {
                    if at(r) == ch("[") { return -1 }
                    r += at(r) == ch("\\") && r + 1 < end ? 2 : 1
                }
                if r >= end { return -1 }
                q = r + 1
                continue
            }
            if c == ch("\\") {
                if q + 1 >= end { return -1 }
                q += 2
                continue
            }
            if c == ch("`") {
                var r = q
                while r < end && at(r) == ch("`") { r += 1 }
                let count = r - q
                var t = r
                while t < end && at(t) != ch("`") { t += 1 }
                if t < end {
                    while t < end && at(t) == ch("`") { t += 1 }
                    q = t
                    continue
                }
                // No later backtick: a run of two or more closes itself.
                if count >= 2 {
                    q = r
                    continue
                }
                return -1
            }
            q += 1
        }
        return -1
    }

    /// marked's `link`, with its checks of the destination: the raw length, or 0.
    func link(_ i: Int, _ end: Int) -> Int {
        var q = i
        if at(q) == ch("!") { q += 1 }
        if q >= end || at(q) != ch("[") { return 0 }
        let labelStart = q + 1
        let close = labelEnd(labelStart, end)
        if close < 0 || close + 1 >= end || at(close + 1) != ch("(") { return 0 }
        var h = close + 2
        while h < end && CharClasses.isJsSpace(at(h)) { h += 1 }
        let hrefStart = h
        // The destination: <…>, else the longest run that lets a title and `)` follow.
        if h < end && at(h) == ch("<") {
            var e = h + 1
            var ok = false
            while e < end {
                let c = at(e)
                if c == ch("\\") && e + 1 < end && !CharClasses.isDotLineEnd(at(e + 1)) {
                    e += 2
                    continue
                }
                if c == ch(">") {
                    ok = e > h + 1
                    break
                }
                if c == ch("\n") || c == ch("<") || c == ch("\\") { break }
                e += 1
            }
            if ok {
                let after = linkTail(e + 1, end)
                if after > 0 { return linkChecked(i, labelStart, close, hrefStart, e + 1, after) }
            }
        }
        // The longest run that lets a title and `)` follow: the last end at or before the run's end.
        let longest = min(hrefStop(h), end)
        let e = lastTail(longest, end)
        if e >= h { return linkChecked(i, labelStart, close, hrefStart, e, linkTail(e, end)) }
        return 0
    }

    /// The last position at or before `x` where `linkTail` matches, or `none`: from the frame's index of
    /// them (built at its first link), so a destination costs its run's length once, not at every link
    /// tried in it.
    private func lastTail(_ x: Int, _ end: Int) -> Int {
        guard let f = frame, f.end == end, x >= f.start else {
            var e = x
            while e >= 0 && linkTail(e, end) <= 0 { e -= 1 }
            return e >= 0 ? e : MarkedInline.none
        }
        if f.tails == nil {
            var a = [Int](repeating: MarkedInline.none, count: max(0, end - f.start + 1))
            var last = MarkedInline.none
            var q = f.start
            while q <= end {
                if linkTail(q, end) > 0 { last = q }
                a[q - f.start] = last
                q += 1
            }
            f.tails = a
        }
        guard let tails = f.tails, x - f.start < tails.count else { return MarkedInline.none }
        return tails[x - f.start]
    }

    /// After a link destination at `q`: an optional title, then `\s*\)`. The end, or 0. The title's
    /// closers that the content can reach are those up to the first not after a backslash (or right
    /// after the opener), and the furthest of them that white space and `)` follow wins: both come from
    /// indexes of `s`, so this takes constant time.
    private func linkTail(_ q: Int, _ end: Int) -> Int {
        // (?:[ \t]*(?:\n[ \t]*)?)(title) first.
        var t = min(nonBlank(q), end)
        if t < end && at(t) == ch("\n") { t = min(nonBlank(t + 1), end) }
        if t < end && (at(t) == ch("\"") || at(t) == ch("'") || at(t) == ch("(")) {
            let closer = at(t) == ch("(") ? ch(")") : at(t)
            titleIndexes()
            let k = closerIndex(closer)
            if let unescaped, let closing, k < unescaped.count, k < closing.count {
                let first = t + 1 < end && at(t + 1) == closer ? t + 1 : (t + 2 <= n ? unescaped[k][t + 2] : n)
                let upper = first < end ? first : end - 1
                if upper > t && upper <= n {
                    var r = closing[k][upper]
                    while r > t && nonSpace(r + 1) >= end { r = r > 0 ? closing[k][r - 1] : MarkedInline.none }
                    if r > t { return nonSpace(r + 1) + 1 }
                }
            }
        }
        let e = nonSpace(q)
        return e < end && at(e) == ch(")") ? e + 1 : 0
    }

    /// marked's checks on a matched link (`[label](href…)` from `i` to `matchEnd`); the raw length or 0.
    private func linkChecked(_ i: Int, _ labelStart: Int, _ labelEnd: Int, _ hrefStart: Int, _ hrefEnd: Int, _ matchEnd: Int) -> Int {
        var ts = hrefStart
        var te = hrefEnd
        while ts < te && CharClasses.isJsSpace(at(ts)) { ts += 1 }
        while te > ts && CharClasses.isJsSpace(at(te - 1)) { te -= 1 }
        if ts < te && at(ts) == ch("<") {
            if at(te - 1) != ch(">") { return 0 }
            var b = te - 1
            while b > ts && at(b - 1) == ch("\\") { b -= 1 }
            if (te - b) % 2 == 0 { return 0 }
            return matchEnd - i
        }
        // findClosingBracket(href, "()"): an unbalanced `)` cuts the link there.
        var depth = 0
        var k = hrefStart
        var cut = -1
        var hasClose = false
        var x = hrefStart
        while x < hrefEnd {
            if at(x) == ch(")") { hasClose = true }
            x += 1
        }
        if hasClose {
            while k < hrefEnd {
                let c = at(k)
                if c == ch("\\") {
                    k += 2
                    continue
                }
                if c == ch("(") {
                    depth += 1
                } else if c == ch(")") {
                    depth -= 1
                    if depth < 0 {
                        cut = k - hrefStart
                        break
                    }
                }
                k += 1
            }
            if cut < 0 && depth > 0 { return 0 }
        }
        if cut < 0 { return matchEnd - i }
        let o = (at(i) == ch("!") ? 5 : 4) + (labelEnd - labelStart) + cut
        var rawEnd = min(i + o, matchEnd)
        var rawStart = i
        while rawEnd > rawStart && CharClasses.isJsSpace(at(rawEnd - 1)) { rawEnd -= 1 }
        while rawStart < rawEnd && CharClasses.isJsSpace(at(rawStart)) { rawStart += 1 }
        return rawEnd - i
    }

    /// marked's `reflink` or `nolink`: whether one matches at `i` (with no definitions, a text token of one character).
    func reflink(_ i: Int, _ end: Int) -> Bool {
        var q = i
        if at(q) == ch("!") { q += 1 }
        if q >= end || at(q) != ch("[") { return false }
        // nolink: \[(?!\s*\])(?:\\[\s\S]|[^\[\]\\])+\](?:\[\])?
        if refEnd(q + 1, end) >= 0 { return true }
        // reflink: \[label\]\[ref\]
        let close = labelEnd(q + 1, end)
        if close < 0 || close + 1 >= end || at(close + 1) != ch("[") { return false }
        return refEnd(close + 2, end) >= 0
    }

    /// `(?!\s*\])(?:\\[\s\S]|[^\[\]\\])+\]` from `q0`: the index of the `]`, or -1.
    private func refEnd(_ q0: Int, _ end: Int) -> Int {
        var w = q0
        while w < end && CharClasses.isJsSpace(at(w)) { w += 1 }
        if w < end && at(w) == ch("]") { return -1 }
        var q = q0
        while q < end {
            let c = at(q)
            if c == ch("]") { return q > q0 ? q : -1 }
            if c == ch("[") { return -1 }
            if c == ch("\\") {
                if q + 1 >= end { return -1 }
                q += 2
                continue
            }
            q += 1
        }
        return -1
    }

    /// marked's `codespan`: `` ^(`+)([^`]|[^`][\s\S]*?[^`])\1(?!`) ``.
    func codespan(_ i: Int, _ end: Int) -> Int {
        if at(i) != ch("`") { return 0 }
        var q = i
        while q < end && at(q) == ch("`") { q += 1 }
        let count = q - i
        if q >= end { return 0 }
        var e = q + 1
        while e < end {
            if at(e) == ch("`") && at(e - 1) != ch("`") {
                var r = e
                while r < end && at(r) == ch("`") { r += 1 }
                if r - e == count { return r - i }
                e = r
                continue
            }
            e += 1
        }
        return 0
    }

    /// marked's `br`: two spaces or a backslash, a line break, and more than white space after it.
    func br(_ i: Int, _ end: Int) -> Int {
        var q = i
        if at(q) == ch("\\") {
            q += 1
        } else {
            while q < end && at(q) == ch(" ") { q += 1 }
            if q - i < 2 { return 0 }
        }
        if q >= end || at(q) != ch("\n") { return 0 }
        var r = q + 1
        while r < end && CharClasses.isJsSpace(at(r)) { r += 1 }
        return r < end ? q + 1 - i : 0
    }

    /// marked's GFM `del`: `~text~` or `~~text~~`.
    func del(_ i: Int, _ end: Int) -> Int {
        if at(i) != ch("~") { return 0 }
        var q = i
        while q < end && at(q) == ch("~") { q += 1 }
        let count = q - i
        if count > 2 || q >= end || CharClasses.isJsSpace(at(q)) { return 0 }
        // Lazily: content elements (an escape pair or one other character), the last not white
        // space, ~ or \, then the same tildes and no tilde after them. The walk depends only on where
        // it is, the tildes and `end` (the frame's), so its answer is kept for every position it passed.
        guard let f = frame, f.end == end else {
            var none: [Int] = []
            let stop = delSteps(q, end, count, &none, false)
            return stop > 0 ? stop - i : 0
        }
        var memo = (count == 1 ? f.dels1 : f.dels2) ?? [Int](repeating: MarkedInline.unknown, count: end + 1)
        if count == 1 { f.dels1 = nil } else { f.dels2 = nil }
        let stop = delSteps(q, end, count, &memo, true)
        if count == 1 { f.dels1 = memo } else { f.dels2 = memo }
        return stop > 0 ? stop - i : 0
    }

    /// `del`'s walk from `q`: where the strikethrough ends, or 0 for none.
    private func delSteps(_ q: Int, _ end: Int, _ count: Int, _ memo: inout [Int], _ remember: Bool) -> Int {
        var passed: [Int] = []
        let stop = delWalk(q, end, count, memo, remember, &passed)
        if remember {
            for e in passed where e >= 0 && e < memo.count { memo[e] = stop }
        }
        return stop
    }

    private func delWalk(_ q: Int, _ end: Int, _ count: Int, _ memo: [Int], _ remember: Bool, _ passed: inout [Int]) -> Int {
        var e = q
        while e < end {
            if remember && e >= 0 && e < memo.count {
                if memo[e] != MarkedInline.unknown { return memo[e] }
                passed.append(e)
            }
            let step = at(e) == ch("\\") && e + 1 < end ? 2 : 1
            let lastOk = step == 2 || (!CharClasses.isJsSpace(at(e)) && at(e) != ch("~") && at(e) != ch("\\"))
            let next = e + step
            if lastOk && next + count <= end {
                var tildes = true
                for k in 0..<count where at(next + k) != ch("~") { tildes = false }
                if tildes && (next + count >= end || at(next + count) != ch("~")) { return next + count }
            }
            if at(e) == ch("\\") && e + 1 >= end { return 0 }
            e = next
        }
        return 0
    }

    private func isEmailLocal(_ c: UInt16) -> Bool {
        isAsciiAlnum(c) || ".!#$%&'*+/=?_`{|}~-".utf16.contains(c)
    }

    /// marked's `autolink`: `<scheme:…>` or `<address@example.org>`.
    func autolink(_ i: Int, _ end: Int) -> Int {
        if at(i) != ch("<") { return 0 }
        var q = i + 1
        if q < end && isAsciiAlpha(at(q)) {
            var r = q + 1
            while r < end && r - q <= 32 && (isAsciiAlnum(at(r)) || at(r) == ch("+") || at(r) == ch(".") || at(r) == ch("-")) { r += 1 }
            if r < end && at(r) == ch(":") && r - q >= 2 && r - q <= 32 {
                var e = r + 1
                while e < end && !CharClasses.isJsSpace(at(e)) && at(e) > 0x1F && at(e) != ch("<") && at(e) != ch(">") { e += 1 }
                if e < end && at(e) == ch(">") { return e + 1 - i }
            }
        }
        // An address: local@label(.label)+ with labels of letters, digits and inner hyphens.
        while q < end && isEmailLocal(at(q)) { q += 1 }
        if q == i + 1 || q >= end || at(q) != ch("@") { return 0 }
        let close = gt(q + 1)
        if close >= end { return 0 }
        if !domainLabels(q + 1, close) { return 0 }
        return close + 1 - i
    }

    /// `[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?(?:\.same)+` over exactly `[a, b)`.
    private func domainLabels(_ a: Int, _ b: Int) -> Bool {
        var labels = 0
        var p = a
        while true {
            var e = p
            while e < b && at(e) != ch(".") { e += 1 }
            let n = e - p
            if n < 1 || n > 63 || !isAsciiAlnum(at(p)) || !isAsciiAlnum(at(e - 1)) { return false }
            var k = p
            while k < e {
                if !isAsciiAlnum(at(k)) && at(k) != ch("-") { return false }
                k += 1
            }
            labels += 1
            if e >= b { break }
            p = e + 1
        }
        return labels >= 2
    }

    /// marked's GFM `url`: `http://…`, `https://…`, `ftp://…` or `www.…` (trailing punctuation dropped), or an address.
    func url(_ i: Int, _ end: Int) -> Int {
        var q = -1
        if startsWithIgnoreCase(i, end, "https://") {
            q = i + 8
        } else if startsWithIgnoreCase(i, end, "http://") {
            q = i + 7
        } else if startsWithIgnoreCase(i, end, "ftp://") {
            q = i + 6
        } else if startsWith(i, end, "www.") {
            q = i + 4
        }
        if q >= 0 {
            if q >= end || !(isAsciiAlnum(at(q)) || at(q) == ch("-")) { return 0 }
            var e = q
            while e < end && !CharClasses.isJsSpace(at(e)) && at(e) != ch("<") { e += 1 }
            // _backpedal until it stops changing, at most maxBackpedal times.
            // Each pass over the text's first `length` units, the part kept so far.
            let text = i < e ? Array(s[i..<e]) : []
            var length = text.count
            for _ in 0..<MarkedInline.maxBackpedal {
                let back = backpedal(text, length)
                if back == length { break }
                length = back
            }
            return length
        }
        // ^[A-Za-z0-9._+-]+(@)[a-zA-Z0-9-_]+(?:\.[a-zA-Z0-9-_]*[a-zA-Z0-9])+(?![-_])
        var p = i
        while p < end && (isAsciiAlnum(at(p)) || at(p) == ch(".") || at(p) == ch("_") || at(p) == ch("+") || at(p) == ch("-")) { p += 1 }
        if p == i || p >= end || at(p) != ch("@") { return 0 }
        var e = p + 1
        while e < end && (isAsciiAlnum(at(e)) || at(e) == ch("-") || at(e) == ch("_") || at(e) == ch(".")) { e += 1 }
        // The longest end that the domain pattern takes whole, with no - or _ after it. Every unit from
        // p + 1 to e is a letter, digit, -, _ or dot, so an end b takes the pattern whole when a dot
        // after the first unit comes before b - 1, the unit before b is a letter or digit, and so is the
        // one before every dot after the first (no label after the first ends otherwise): so b is at
        // most the first such dot that is not, and the ends are tried down from there.
        var firstDot = p + 1
        while firstDot < e && at(firstDot) != ch(".") { firstDot += 1 }
        if firstDot == p + 1 || firstDot >= e { return 0 }
        var top = e
        var k = firstDot + 1
        while k < e {
            if at(k) == ch(".") && !isAsciiAlnum(at(k - 1)) {
                top = k
                break
            }
            k += 1
        }
        var cand = top
        while cand > firstDot + 1 {
            if isAsciiAlnum(at(cand - 1)) && (cand >= end || (at(cand) != ch("-") && at(cand) != ch("_"))) { return cand - i }
            cand -= 1
        }
        return 0
    }

    /// One pass of marked's `_backpedal` over the first `n` units of `t`:
    /// `(?:[^?!.,:;*_'"~()&]+|\([^)]*\)|&(?![a-zA-Z0-9]+;$)|[?!.,:;*_'"~)]+(?!$))+`, from the start; the
    /// length of the match (0 when none).
    private func backpedal(_ t: [UInt16], _ n: Int) -> Int {
        var p = 0
        while p < n {
            let c = t[p]
            if !Self.isBackpedalStop(c) {
                while p < n && !Self.isBackpedalStop(t[p]) { p += 1 }
                continue
            }
            if c == ch("(") {
                var r = p + 1
                while r < n && t[r] != ch(")") { r += 1 }
                if r >= n { break }
                p = r + 1
                continue
            }
            if c == ch("&") {
                var r = p + 1
                while r < n && isAsciiAlnum(t[r]) { r += 1 }
                if r > p + 1 && r == n - 1 && t[r] == ch(";") { break }
                p += 1
                continue
            }
            var r = p
            while r < n && Self.isBackpedalTrailing(t[r]) { r += 1 }
            if r >= n { r = n - 1 }
            if r <= p { break }
            p = r
        }
        return p
    }

    /// `?!.,:;*_'"~()&`, which `_backpedal`'s plain run stops at.
    private static func isBackpedalStop(_ c: UInt16) -> Bool { c == ch("(") || c == ch("&") || isBackpedalTrailing(c) }

    /// `?!.,:;*_'"~)`, the punctuation `_backpedal` drops at the end.
    private static func isBackpedalTrailing(_ c: UInt16) -> Bool {
        switch c {
        case ch("?"), ch("!"), ch("."), ch(","), ch(":"), ch(";"), ch("*"), ch("_"), ch("'"), ch("\""), ch("~"), ch(")"): return true
        default: return false
        }
    }

    /// marked's GFM `text`: text up to the next character that may start another token.
    func inlineText(_ i: Int, _ end: Int) -> Int {
        var q = i
        if at(q) == ch("`") || at(q) == ch("~") {
            while q < end && (at(q) == ch("`") || at(q) == ch("~")) { q += 1 }
        } else {
            q += 1
        }
        // (?= {2,}\n) or (?=email@) right after the first part.
        if spacesThenBreak(q, end) || emailAhead(q, end) { return q - i }
        var p = q
        while true {
            if p >= end { return p - i }
            let c = at(p)
            if c == ch("\\") || c == ch("<") || c == ch("!") || c == ch("[") || c == ch("`") || c == ch("*") || c == ch("~") || c == ch("_") {
                // The `_` case of \b_ is covered here too.
                return p - i
            }
            if startsWithIgnoreCase(p, end, "http") || startsWithIgnoreCase(p, end, "ftp://") || startsWith(p, end, "www.") {
                return p - i
            }
            // [^ ](?= {2,}\n): one more character, then stop.
            if c != ch(" ") && spacesThenBreak(p + 1, end) { return p + 1 - i }
            // [^emailchars](?=emailchars+@): one more character, then stop.
            if !isEmailLocal(c) && emailAhead(p + 1, end) { return p + 1 - i }
            p += 1
        }
    }

    // The ends of runs of spaces and of an address's local characters, which inlineText looks past at
    // every character it takes: indexed, or a long run costs its length at each.
    private var spaceRuns: [Int]?
    private var localRuns: [Int]?

    private func spacesThenBreak(_ q: Int, _ end: Int) -> Bool {
        if spaceRuns == nil { spaceRuns = nextWhere(n) { i in self.s[i] != ch(" ") } }
        let r = min(index(spaceRuns ?? [], q), end)
        return r - q >= 2 && r < end && at(r) == ch("\n")
    }

    private func emailAhead(_ q: Int, _ end: Int) -> Bool {
        if localRuns == nil { localRuns = nextWhere(n) { i in !self.isEmailLocal(self.s[i]) } }
        let r = min(index(localRuns ?? [], q), end)
        return r > q && r < end && at(r) == ch("@")
    }
}
