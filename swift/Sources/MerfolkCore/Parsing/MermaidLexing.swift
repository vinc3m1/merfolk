// Lexer rules and text clean-ups that Mermaid 12.2.0's grammars share (flow.jison,
// sequenceDiagram.jison, stateDiagram.jison, classDiagram.jison, erDiagram.jison) and its common
// database (diagrams/common/commonDb.ts): internal. For the family lexers; the flowchart lexer
// predates them and has its own copies. Port changes line by line to MermaidLexing.kt.
//
// Every function works on UTF-16 units of the cleaned text (`MermaidSource.text`) and returns an
// index (-1 for no match), so a lexer stays a plain loop over positions. Indices are checked: one out
// of range reads as the end of the text.

enum MermaidLexing {
    private static func at(_ text: [UInt16], _ i: Int) -> UInt16 { i >= 0 && i < text.count ? text[i] : 0 }

    /// The first index at or after `p` that is not JavaScript white space (`\s`, newlines included).
    static func skipSpaces(_ text: [UInt16], _ p: Int) -> Int {
        var i = max(p, 0)
        while i < text.count && CharClasses.isJsSpace(text[i]) { i += 1 }
        return i
    }

    /// The first index at or after `p` that is not white space on the same line (`((?!\n)\s)+`).
    static func skipLineSpaces(_ text: [UInt16], _ p: Int) -> Int {
        var i = max(p, 0)
        while i < text.count && text[i] != ch("\n") && CharClasses.isJsSpace(text[i]) { i += 1 }
        return i
    }

    /// The index of the next `\n` at or after `p`, or the text's length: the end of `[^\n]*`.
    static func lineEnd(_ text: [UInt16], _ p: Int) -> Int {
        var i = max(p, 0)
        while i < text.count && text[i] != ch("\n") { i += 1 }
        return i
    }

    /// The end of a run of word characters (`\w*`) from `p`.
    static func wordEnd(_ text: [UInt16], _ p: Int) -> Int {
        var i = max(p, 0)
        while i < text.count && CharClasses.isWord(text[i]) { i += 1 }
        return i
    }

    /// `word` at `p`.
    static func startsWith(_ text: [UInt16], _ word: String, _ p: Int) -> Bool { MermaidSource.startsWith(text, word, p) }

    /// `word` at `p`, not followed by a word character (the keyword then `\b`).
    static func keyword(_ text: [UInt16], _ word: String, _ p: Int) -> Bool {
        if !startsWith(text, word, p) { return false }
        let e = p + word.utf16.count
        return e >= text.count || !CharClasses.isWord(at(text, e))
    }

    /// `accTitle\s*":"\s*` at `p`: the index after it (where the value starts), or -1. The value is
    /// `(?!\n|;|#)*[^\n]*`, which is `lineEnd` (the empty look-ahead group matches nothing); the
    /// grammar trims it and commonDb's setAccTitle removes leading white space (`accTitle`).
    static func accTitleStart(_ text: [UInt16], _ p: Int) -> Int { afterKeywordAnd(text, "accTitle", ch(":"), p) }

    /// `accDescr\s*":"\s*` at `p`: the index after it, or -1. The value runs to `lineEnd` as for `accTitleStart`.
    static func accDescrStart(_ text: [UInt16], _ p: Int) -> Int { afterKeywordAnd(text, "accDescr", ch(":"), p) }

    /// `accDescr\s*"{"\s*` at `p`: the index after it, or -1. The value is `[^\}]*` (`blockValueEnd`)
    /// and the block ends at the `}`; a block the input ends inside sets nothing in Mermaid.
    static func accDescrBlockStart(_ text: [UInt16], _ p: Int) -> Int { afterKeywordAnd(text, "accDescr", ch("{"), p) }

    /// The end of `[^\}]*` from `p`: the next `}`, or the text's length when there is none.
    static func blockValueEnd(_ text: [UInt16], _ p: Int) -> Int {
        var i = max(p, 0)
        while i < text.count && text[i] != ch("}") { i += 1 }
        return i
    }

    private static func afterKeywordAnd(_ text: [UInt16], _ word: String, _ punct: UInt16, _ p: Int) -> Int {
        if !startsWith(text, word, p) { return -1 }
        let q = skipSpaces(text, p + word.utf16.count)
        if q >= text.count || at(text, q) != punct { return -1 }
        return skipSpaces(text, q + 1)
    }

    /// The `%%` comment rule most grammars have, `\%\%(?!\{)[^\n]*` (sequence and state; flow.jison's
    /// is the same): at `p`, the end of the comment (the next `\n`, not taken), or -1. Comment lines
    /// are mostly gone before lexing (`MermaidSource`); this is for a `%%` after other text on a line.
    static func commentEnd(_ text: [UInt16], _ p: Int) -> Int {
        if !startsWith(text, "%%", p) { return -1 }
        if p + 2 < text.count && at(text, p + 2) == ch("{") { return -1 }
        return lineEnd(text, p + 2)
    }

    /// JavaScript's `String.prototype.trim`, on UTF-16 code units.
    static func jsTrim(_ s: [UInt16]) -> [UInt16] {
        var start = 0
        var end = s.count
        while start < end && CharClasses.isJsSpace(s[start]) { start += 1 }
        while end > start && CharClasses.isJsSpace(s[end - 1]) { end -= 1 }
        return Array(s[start..<end])
    }

    /// JavaScript's `String.prototype.trim`. A string with nothing to trim is returned as it is, without
    /// copying its units (as Kotlin's `substring` of the whole string is): a long one is often trimmed again.
    static func jsTrim(_ s: String) -> String {
        // ASCII at both ends (a byte each in UTF-8, a unit each in UTF-16) and neither a space: nothing
        // to trim, found without decoding (a declaration list may hold millions to trim).
        if let b0 = s.utf8.first, let b1 = s.utf8.last, b0 < 0x80, b1 < 0x80,
            !CharClasses.isJsSpace(UInt16(b0)), !CharClasses.isJsSpace(UInt16(b1))
        {
            return s
        }
        let units = s.utf16
        guard let first = units.first, let last = units.last else { return s }
        if !CharClasses.isJsSpace(first) && !CharClasses.isJsSpace(last) { return s }
        return utf16String(jsTrim(Array(units)))
    }

    /// commonDb's setAccTitle, after the grammar's trim: leading white space removed (DOMPurify is not ported).
    static func accTitle(_ value: String) -> String {
        let units = Array(value.utf16)
        var i = 0
        while i < units.count && CharClasses.isJsSpace(units[i]) { i += 1 }
        return utf16String(units[i...])
    }

    /// commonDb's setAccDescription, after the grammar's trim: the white space after each line break removed.
    static func accDescription(_ value: String) -> String {
        let units = Array(value.utf16)
        var out: [UInt16] = []
        out.reserveCapacity(units.count)
        var i = 0
        while i < units.count {
            let c = units[i]
            out.append(c)
            i += 1
            if c == ch("\n") {
                while i < units.count && CharClasses.isJsSpace(units[i]) { i += 1 }
            }
        }
        return utf16String(out)
    }

    /// Mermaid's cleanupText: in each `<tag …>` (`<(\w+)([^>]*)>`), `="…"` becomes `='…'`. The
    /// length stays the same.
    static func attributeQuotes(_ s: [UInt16]) -> [UInt16] {
        if !s.contains(ch("<")) || MermaidSource.indexOf(s, "=\"", 0) < 0 { return s }
        var chars = s
        var i = 0
        while i + 1 < chars.count {
            if chars[i] != ch("<") || !CharClasses.isWord(chars[i + 1]) {
                i += 1
                continue
            }
            // The tag runs to the next `>` (a word character is never one); with none, no tag
            // starts here or later.
            var gt = i + 2
            while gt < s.count && s[gt] != ch(">") { gt += 1 }
            if gt >= s.count { break }
            var k = i + 2
            while k < gt {
                if chars[k] == ch("=") && chars[k + 1] == ch("\"") {
                    // `="([^"]*)"`: with no closing quote before the `>`, no later `="` has one.
                    var close = k + 2
                    while close < s.count && s[close] != ch("\"") { close += 1 }
                    if close >= s.count || close >= gt { break }
                    chars[k + 1] = ch("'")
                    chars[close] = ch("'")
                    k = close + 1
                    continue
                }
                k += 1
            }
            i = gt + 1
        }
        return chars
    }

    /// Turns `<br>`, `<br/>` and `<br />` (any case) into `\n`, as the drawn labels of every family do.
    static func breakLines(_ s: [UInt16]) -> String {
        if !s.contains(ch("<")) { return utf16String(s) }
        var out: [UInt16] = []
        out.reserveCapacity(s.count)
        var i = 0
        while i < s.count {
            let c = s[i]
            if c == ch("<") && i + 2 < s.count && (s[i + 1] == ch("b") || s[i + 1] == ch("B")) && (s[i + 2] == ch("r") || s[i + 2] == ch("R")) {
                var j = i + 3
                while j < s.count && CharClasses.isJsSpace(s[j]) { j += 1 }
                if j < s.count && s[j] == ch("/") { j += 1 }
                if j < s.count && s[j] == ch(">") {
                    out.append(ch("\n"))
                    i = j + 1
                    continue
                }
            }
            out.append(c)
            i += 1
        }
        return utf16String(out)
    }

    /// `breakLines` of a string.
    static func breakLines(_ s: String) -> String { breakLines(Array(s.utf16)) }

    /// Where a word ends that more text may yet join to a later line, in the context's text before
    /// `end`: it ends with `direction` and white space, then at most one letter a direction can start
    /// with (`t`, `b`, `r`, `l`, any case); or with `accTitle` or `accDescr` and white space. -1 when not.
    static func heldWordEnd(_ ctx: ParseContext, _ end: Int) -> Int {
        var q = end - 1
        while q >= 0 && CharClasses.isJsSpace(ctx.char(q)) { q -= 1 }
        if q < 0 { return -1 }
        if q >= 1 && isDirectionStart(ctx.char(q)) && CharClasses.isJsSpace(ctx.char(q - 1)) {
            var k = q - 1
            while k >= 0 && CharClasses.isJsSpace(ctx.char(k)) { k -= 1 }
            if endsWithWord(ctx, k + 1, "direction") { return k + 1 }
        }
        if endsWithWord(ctx, q + 1, "direction") || endsWithWord(ctx, q + 1, "acctitle") || endsWithWord(ctx, q + 1, "accdescr") {
            return q + 1
        }
        return -1
    }

    private static func isDirectionStart(_ c: UInt16) -> Bool {
        let l = asciiLower(c)
        return l == ch("t") || l == ch("b") || l == ch("r") || l == ch("l")
    }

    /// Whether the context's text before `end` ends with the lower-case `word`, ignoring ASCII case.
    private static func endsWithWord(_ ctx: ParseContext, _ end: Int, _ word: String) -> Bool {
        let w = Array(word.utf16)
        if end < w.count { return false }
        let from = end - w.count
        for k in 0..<w.count where asciiLower(ctx.char(from + k)) != w[k] { return false }
        return true
    }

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

/// The `.*direction\s+(TB|BT|RL|LR)[^\n]*` rules of the state, class and ER grammars (flow.jison adds
/// `TD`), in linear time: one per value, tried in `values`' order, as the grammars list them. The
/// greedy `.*` means a rule matches at a position when the rest of its line segment (up to the next
/// line terminator JavaScript's `.` stops at) holds `direction`, white space (newlines too) and the
/// value anywhere; the token then runs from the last such `direction` to the end of the line the value
/// is on. The flowchart lexer's `directionEnd` is the same rule.
final class DirectionRules {
    /// The state, class and ER grammars' values, in their rule order.
    static let stateValues = ["TB", "BT", "RL", "LR"]

    private let text: [UInt16]
    private let values: [String]
    private let hasWord: Bool
    private var segStart = -1
    private var segEnd = -1
    private var lastStart: [Int]
    private var tokenEnd: [Int]

    /// Which rule matched last: an index into the values. Read it right after `match`.
    private(set) var rule = -1

    init(_ text: [UInt16], _ values: [String] = DirectionRules.stateValues) {
        self.text = text
        self.values = values
        hasWord = MermaidSource.indexOf(text, "direction", 0) >= 0
        lastStart = Array(repeating: -1, count: values.count)
        tokenEnd = Array(repeating: -1, count: values.count)
    }

    /// The end of a direction token at `p`, or -1 when no rule matches there.
    func match(_ p: Int) -> Int {
        if !hasWord { return -1 }
        let n = text.count
        if !(p >= segStart && p < segEnd) {
            var e = max(p, 0)
            while e < n && !CharClasses.isDotLineEnd(text[e]) { e += 1 }
            segStart = p
            segEnd = e
            for r in 0..<values.count {
                lastStart[r] = -1
                tokenEnd[r] = -1
            }
            var d = max(p, 0)
            while d < e {
                if MermaidSource.startsWith(text, "direction", d) {
                    let w = d + 9
                    let v = MermaidLexing.skipSpaces(text, w)
                    if v > w {
                        for r in 0..<values.count where MermaidSource.startsWith(text, values[r], v) {
                            lastStart[r] = d
                            tokenEnd[r] = MermaidLexing.lineEnd(text, v + values[r].utf16.count)
                        }
                    }
                }
                d += 1
            }
        }
        for r in 0..<values.count where lastStart[r] >= p {
            rule = r
            return tokenEnd[r]
        }
        return -1
    }

    /// The direction a value means.
    static func direction(_ value: String) -> FlowDirection {
        switch value {
        case "BT": .bt
        case "RL": .rl
        case "LR": .lr
        default: .tb
        }
    }
}
