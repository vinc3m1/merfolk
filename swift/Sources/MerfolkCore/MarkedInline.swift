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
// Port changes line by line to MarkedInline.kt.

enum MarkedInline {
    /// Bold, as a style bit for `lex`.
    static let bold = 1

    /// Italic, as a style bit for `lex`.
    static let italic = 2

    fileprivate static let none = -1

    /// Appends paragraph `text` as Mermaid draws it to `out`, and each appended unit's style bits
    /// (`bold`, `italic`) to `styles`.
    static func lex(_ text: [UInt16], _ out: inout [UInt16], _ styles: inout [Int]) {
        let lexer = MarkedLexer(text)
        lexer.run()
        out.append(contentsOf: lexer.out)
        styles.append(contentsOf: lexer.styles)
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

    init(_ s: [UInt16]) { self.s = s }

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
        if let em = emStrong(f, i) {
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

    /// The code point at `i` of `t` (a pair read whole only when both halves are before `end`).
    func cp(_ t: [UInt16], _ i: Int, _ end: Int) -> Int {
        let c = i >= 0 && i < t.count ? t[i] : 0
        if c >= 0xD800 && c <= 0xDBFF && i + 1 < end && i + 1 < t.count {
            let d = t[i + 1]
            // parity: c and d are UTF-16 units.
            if d >= 0xDC00 && d <= 0xDFFF { return 0x10000 + ((Int(c) - 0xD800) << 10) + (Int(d) - 0xDC00) }
        }
        return Int(c)
    }

    func cpLen(_ t: [UInt16], _ i: Int, _ end: Int) -> Int { cp(t, i, end) >= 0x10000 ? 2 : 1 }

    func isSpace(_ cp: Int) -> Bool { cp >= 0 && cp < 0x10000 && CharClasses.isJsSpace(UInt16(cp)) }

    func isPunct(_ cp: Int) -> Bool { MermaidTables.isPunctuationOrSymbol(cp) }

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
        var n: [UInt16] = start < end ? Array(s[max(0, start)..<min(end, s.count)]) : []
        // anyPunctuation, with the regex's lastIndex kept from the text before each replacement.
        var last = 0
        while true {
            var p = last
            var found = -1
            while p < n.count {
                if n[p] == ch("\\") && p + 1 < n.count && isPunct(cp(n, p + 1, n.count)) {
                    found = p
                    break
                }
                p += cpLen(n, p, n.count)
            }
            if found < 0 { break }
            let matchLength = 1 + cpLen(n, found + 1, n.count)
            n.replaceSubrange(found..<min(n.count, found + matchLength), with: [ch("+"), ch("+")])
            last = found + matchLength
        }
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
        let ms: [UInt16] = from < m.count ? Array(m[from...]) : []
        var delimTotal = lLength
        var midDelimTotal = 0
        var last = 0
        let ast = c == ch("*")
        while true {
            guard let r = rDelim(ms, last, ast) else { return nil }
            last = r[1]
            let group = r[2]
            if group == 0 { continue }
            var rLength = r[4] - r[3]
            if group == 3 || group == 4 {
                delimTotal += rLength
                continue
            } else if group == 5 || group == 6 {
                if lLength % 3 != 0 && (lLength + rLength) % 3 == 0 {
                    midDelimTotal += rLength
                    continue
                }
            }
            delimTotal -= rLength
            if delimTotal > 0 { continue }
            rLength = min(rLength, rLength + delimTotal + midDelimTotal)
            let lastCharLength = cpLen(ms, r[0], ms.count)
            let rawLength = min(srcLength, lLength + r[0] + lastCharLength + rLength)
            return [rawLength, min(lLength, rLength) % 2 == 1 ? 1 : 0]
        }
    }

    /// marked's `punctuation` rule on the character before a delimiter: white space, punctuation or a symbol, not `*` or `_`.
    private func isPrevPunctuation(_ unit: Int) -> Bool {
        if unit == Int(ch("*")) || unit == Int(ch("_")) { return false }
        if unit >= 0xD800 && unit <= 0xDFFF { return false }
        return isSpace(unit) || isPunct(unit)
    }

    /// The next match of emStrongRDelimAst (`ast`) or emStrongRDelimUnd in `m` at or after `from`, as a
    /// global regex finds it: start, end, the capture group that matched (0 for none, 1 to 6), and the
    /// group's start and end; nil when there is none.
    private func rDelim(_ m: [UInt16], _ from: Int, _ ast: Bool) -> [Int]? {
        let d = ast ? ch("*") : ch("_")
        let len = m.count
        var p = from
        while p < len {
            if let r = rDelimAt(m, p, ast, d) { return r }
            p += cpLen(m, p, len)
        }
        return nil
    }

    private func notPunctSpace(_ cp: Int, _ ast: Bool) -> Bool { (!isSpace(cp) && !isPunct(cp)) || (ast && cp == Int(ch("~"))) }

    private func punctSpace(_ cp: Int, _ ast: Bool) -> Bool { (isSpace(cp) || isPunct(cp)) && !(ast && cp == Int(ch("~"))) }

    private func punctOnly(_ cp: Int, _ ast: Bool) -> Bool { isPunct(cp) && !(ast && cp == Int(ch("~"))) }

    private func rDelimAt(_ m: [UInt16], _ p: Int, _ ast: Bool, _ d: UInt16) -> [Int]? {
        let len = m.count
        let other = ast ? ch("_") : ch("*")
        if p == 0 {
            // ^[^_*]*?__[^_*]*?\*[^_*]*?(?=__) (for `_`: the same with ** and _).
            var q = 0
            while q < len && m[q] != ch("_") && m[q] != ch("*") { q += 1 }
            if q + 1 < len && m[q] == other && m[q + 1] == other {
                q += 2
                while q < len && m[q] != ch("_") && m[q] != ch("*") { q += 1 }
                if q < len && m[q] == d {
                    q += 1
                    while q < len && m[q] != ch("_") && m[q] != ch("*") { q += 1 }
                    if q + 1 < len && m[q] == other && m[q + 1] == other { return [0, q, 0, 0, 0] }
                }
            }
        }
        let c0 = cp(m, p, len)
        // [^d]+(?=[^d]): a run of other characters, all but its last.
        // parity: d is a UTF-16 unit.
        if c0 != Int(d) {
            var q = p
            var count = 0
            var lastStart = p
            while q < len && m[q] != d {
                lastStart = q
                q += cpLen(m, q, len)
                count += 1
            }
            if count >= 2 { return [p, lastStart, 0, 0, 0] }
        }
        let l0 = cpLen(m, p, len)
        let runStart = p + l0
        var runEnd = runStart
        while runEnd < len && m[runEnd] == d { runEnd += 1 }
        // parity: d is a UTF-16 unit.
        if runEnd == runStart || c0 == Int(d) { return nil }
        let after = runEnd < len ? cp(m, runEnd, len) : MarkedInline.none
        // (?!d)punct(d+)(?=\s|$)
        if punctOnly(c0, ast) && (after == MarkedInline.none || isSpace(after)) { return [p, runEnd, 1, runStart, runEnd] }
        // notPunctSpace(d+)(?!d)(?=punctSpace|$)
        if notPunctSpace(c0, ast) && (after == MarkedInline.none || punctSpace(after, ast)) { return [p, runEnd, 2, runStart, runEnd] }
        // (?!d)punctSpace(d+)(?=notPunctSpace)
        if punctSpace(c0, ast) && after != MarkedInline.none && notPunctSpace(after, ast) { return [p, runEnd, 3, runStart, runEnd] }
        // \s(d+)(?!d)(?=punct)
        if isSpace(c0) && after != MarkedInline.none && punctOnly(after, ast) { return [p, runEnd, 4, runStart, runEnd] }
        // (?!d)punct(d+)(?!d)(?=punct)
        if punctOnly(c0, ast) && after != MarkedInline.none && punctOnly(after, ast) { return [p, runEnd, 5, runStart, runEnd] }
        // notPunctSpace(\*+)(?=notPunctSpace), for `*` only
        if ast && notPunctSpace(c0, true) && after != MarkedInline.none && notPunctSpace(after, true) { return [p, runEnd, 6, runStart, runEnd] }
        return nil
    }

    // MARK: The other tokenizers, each anchored at `i` and ending by `end`; a length, or 0

    /// marked's `tag`: an HTML comment, closing tag, opening tag, processing instruction, declaration or CDATA.
    func tag(_ i: Int, _ end: Int) -> Int {
        if at(i) != ch("<") || i + 1 >= end { return 0 }
        if startsWith(i, end, "<!--") {
            var q = i + 4
            if q < end && at(q) == ch(">") { return q + 1 - i }
            if q + 1 < end && at(q) == ch("-") && at(q + 1) == ch(">") { return q + 2 - i }
            while q + 2 < end {
                if at(q) == ch("-") && at(q + 1) == ch("-") && at(q + 2) == ch(">") { return q + 3 - i }
                q += 1
            }
            return 0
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
            var q = i + 2
            while q + 1 < end {
                if at(q) == ch("?") && at(q + 1) == ch(">") { return q + 2 - i }
                q += 1
            }
            return 0
        }
        if at(i + 1) == ch("!") {
            if startsWith(i, end, "<![CDATA[") {
                var q = i + 9
                while q + 2 < end {
                    if at(q) == ch("]") && at(q + 1) == ch("]") && at(q + 2) == ch(">") { return q + 3 - i }
                    q += 1
                }
                return 0
            }
            var q = i + 2
            if q >= end || !isAsciiAlpha(at(q)) { return 0 }
            while q < end && isAsciiAlpha(at(q)) { q += 1 }
            if q >= end || !CharClasses.isJsSpace(at(q)) { return 0 }
            q += 1
            while q < end {
                if at(q) == ch(">") { return q + 1 - i }
                q += 1
            }
        }
        return 0
    }

    /// A link label (marked's `_label`) from `q0`, up to its `]`: nested `[…]`, escapes, code spans and
    /// other characters, lazily. The index of the `]`, or -1.
    private func labelEnd(_ q0: Int, _ end: Int) -> Int {
        var q = q0
        while q < end {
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
        var longest = h
        while longest < end && at(longest) != ch(" ") && at(longest) != ch("\t") && at(longest) != ch("\n") && at(longest) > 0x1F { longest += 1 }
        var e = longest
        while e >= h {
            let after = linkTail(e, end)
            if after > 0 { return linkChecked(i, labelStart, close, hrefStart, e, after) }
            e -= 1
        }
        return 0
    }

    /// After a link destination at `q`: an optional title, then `\s*\)`. The end, or 0.
    private func linkTail(_ q: Int, _ end: Int) -> Int {
        // (?:[ \t]*(?:\n[ \t]*)?)(title) first.
        var t = q
        while t < end && (at(t) == ch(" ") || at(t) == ch("\t")) { t += 1 }
        if t < end && at(t) == ch("\n") {
            t += 1
            while t < end && (at(t) == ch(" ") || at(t) == ch("\t")) { t += 1 }
        }
        if t < end && (at(t) == ch("\"") || at(t) == ch("'") || at(t) == ch("(")) {
            let closer = at(t) == ch("(") ? ch(")") : at(t)
            // Closers that the content can reach, furthest first.
            var candidates: [Int] = []
            var r = t + 1
            while r < end {
                if at(r) == closer {
                    candidates.append(r)
                    if r == t + 1 || at(r - 1) != ch("\\") { break }
                }
                r += 1
            }
            for candidate in candidates.reversed() {
                var e = candidate + 1
                while e < end && CharClasses.isJsSpace(at(e)) { e += 1 }
                if e < end && at(e) == ch(")") { return e + 1 }
            }
        }
        var e = q
        while e < end && CharClasses.isJsSpace(at(e)) { e += 1 }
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
        // space, ~ or \, then the same tildes and no tilde after them.
        var e = q
        while e < end {
            let step = at(e) == ch("\\") && e + 1 < end ? 2 : 1
            let lastOk = step == 2 || (!CharClasses.isJsSpace(at(e)) && at(e) != ch("~") && at(e) != ch("\\"))
            let next = e + step
            if lastOk && next + count <= end {
                var tildes = true
                for k in 0..<count where at(next + k) != ch("~") { tildes = false }
                if tildes && (next + count >= end || at(next + count) != ch("~")) { return next + count - i }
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
        var close = q + 1
        while close < end && at(close) != ch(">") { close += 1 }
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
            // _backpedal until it stops changing.
            var text = Array(s[i..<e])
            while true {
                let back = backpedal(text)
                if back == text.count { break }
                text = Array(text[0..<back])
            }
            return text.count
        }
        // ^[A-Za-z0-9._+-]+(@)[a-zA-Z0-9-_]+(?:\.[a-zA-Z0-9-_]*[a-zA-Z0-9])+(?![-_])
        var p = i
        while p < end && (isAsciiAlnum(at(p)) || at(p) == ch(".") || at(p) == ch("_") || at(p) == ch("+") || at(p) == ch("-")) { p += 1 }
        if p == i || p >= end || at(p) != ch("@") { return 0 }
        var e = p + 1
        while e < end && (isAsciiAlnum(at(e)) || at(e) == ch("-") || at(e) == ch("_") || at(e) == ch(".")) { e += 1 }
        // The longest end that the domain pattern takes whole, with no - or _ after it.
        var cand = e
        while cand > p + 1 {
            if emailDomain(p + 1, cand) && (cand >= end || (at(cand) != ch("-") && at(cand) != ch("_"))) { return cand - i }
            cand -= 1
        }
        return 0
    }

    private func emailDomain(_ a: Int, _ b: Int) -> Bool {
        var e = a
        while e < b && at(e) != ch(".") { e += 1 }
        if e == a || e >= b { return false }
        var k = a
        while k < e {
            if !(isAsciiAlnum(at(k)) || at(k) == ch("-") || at(k) == ch("_")) { return false }
            k += 1
        }
        var p = e
        while p < b {
            // \.[a-zA-Z0-9-_]*[a-zA-Z0-9]
            var r = p + 1
            while r < b && at(r) != ch(".") { r += 1 }
            if r == p + 1 || !isAsciiAlnum(at(r - 1)) { return false }
            var j = p + 1
            while j < r {
                if !(isAsciiAlnum(at(j)) || at(j) == ch("-") || at(j) == ch("_")) { return false }
                j += 1
            }
            p = r
        }
        return true
    }

    /// One pass of marked's `_backpedal` over `t`:
    /// `(?:[^?!.,:;*_'"~()&]+|\([^)]*\)|&(?![a-zA-Z0-9]+;$)|[?!.,:;*_'"~)]+(?!$))+`, from the start; the
    /// length of the match (0 when none).
    private func backpedal(_ t: [UInt16]) -> Int {
        let n = t.count
        let stops = Array("?!.,:;*_'\"~()&".utf16)
        let trailing = Array("?!.,:;*_'\"~)".utf16)
        var p = 0
        while p < n {
            let c = t[p]
            if !stops.contains(c) {
                while p < n && !stops.contains(t[p]) { p += 1 }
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
            while r < n && trailing.contains(t[r]) { r += 1 }
            if r >= n { r = n - 1 }
            if r <= p { break }
            p = r
        }
        return p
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

    private func spacesThenBreak(_ q: Int, _ end: Int) -> Bool {
        var r = q
        while r < end && at(r) == ch(" ") { r += 1 }
        return r - q >= 2 && r < end && at(r) == ch("\n")
    }

    private func emailAhead(_ q: Int, _ end: Int) -> Bool {
        var r = q
        while r < end && isEmailLocal(at(r)) { r += 1 }
        return r > q && r < end && at(r) == ch("@")
    }
}
