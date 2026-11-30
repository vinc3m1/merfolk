// The terminals of Mermaid 12.2.0's common Langium grammar (packages/parser/src/language/common/
// common.langium, MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md), as
// Chevrotain matches them, for the pie, radar, packet and architecture lexers, and the common value
// converter's clean-ups of `title`, `accTitle` and `accDescr` values (`single` and `block`), which
// every Langium family uses: internal. Port changes line by line to LangiumTerminals.kt.
//
// Each matcher answers where its terminal ends at a position, or -1. The three that can fail for a
// reason more text may mend (STRING's closing quote, an ACC_DESCR block's `}`, the `{` after a bare
// `accDescr`) answer a `TerminalMatch` instead: the end, or the reason. A lexer that finds no rule
// matching at a position reports the reason of the last such matcher it tried there (`plain` when none
// gave one). Each lexer picks its rules by the position's first character, and no character leads to
// two of these matchers, so at most one gives a reason at a position and the order never shows.
// (Architecture's ARCH_TITLE reads a quoted text inside `[…]` with `quotedEnd` and drops the reason:
// it is the STRING rule's at the quote, not ARCH_TITLE's at the `[`.) The lexers try their token types
// in the order Langium's token builder gives them (checked against Mermaid's generated lexer: the
// grammar's keywords, then its terminals, then the common ones: ACC_DESCR, ACC_TITLE, TITLE, STRING,
// ID, NEWLINE, WHITESPACE and the hidden YAML, DIRECTIVE and SINGLE_LINE_COMMENT). The common
// terminals that start with `[\t ]*` are tried after white space here, which gives the same tokens
// (white space is hidden) with ranges that start at the word.
//
// Every matcher runs in linear time over a text: the patterns that look ahead (a string's closing
// quote, an accessibility block's `}`, a YAML block's closing `---`, a directive's `}%%`) remember
// where a search failed, so a later attempt in the same stretch fails at once.

final class LangiumTerminals {
    private let text: [UInt16]
    private let n: Int
    private let virtualNewline: Int

    /// Where a `%%{` that is not (yet) a directive, an opening `---` line with no closing one, or an
    /// `accDescr {` with no `}` after it, starts, or -1: Mermaid's hidden DIRECTIVE and YAML rules and
    /// its ACC_DESCR block would take everything up to a `}%%`, `---` or `}` written later, so no
    /// statement after it is complete. The first one the matchers meet before `virtualNewline` (an index
    /// of `text`) is kept: it says what the lexer has read so far, not how one match went. With
    /// `holdAtOpenDescription` false an open `accDescr {` does not count, as the pie and radar lexers
    /// have always read it.
    private(set) var heldFrom = -1
    private let holdAtOpenDescription: Bool

    private var quoteFrom = [-1, -1]
    private var quoteTo = [-1, -1]
    private var quoteResult = [-1, -1]
    private let lastBrace: Int
    private var yamlNoCloseFrom = -1
    private var directiveNoCloseFrom = -1

    /// Set when an index fell outside the text (Kotlin would throw): the parser reports MF9001.
    var fault = false

    init(_ text: [UInt16], _ virtualNewline: Int, holdAtOpenDescription: Bool = true) {
        self.text = text
        n = text.count
        self.virtualNewline = virtualNewline
        self.holdAtOpenDescription = holdAtOpenDescription
        var last = -1
        var i = text.count - 1
        while i >= 0 {
            if text[i] == ch("}") {
                last = i
                break
            }
            i -= 1
        }
        lastBrace = last
    }

    private func at(_ i: Int) -> UInt16 { text.checked(i, or: 0, fault: &fault) }

    /// `[\t ]+`.
    func whitespaceEnd(_ p: Int) -> Int {
        var e = p
        while e < n && (text[e] == ch(" ") || text[e] == ch("\t")) { e += 1 }
        return e > p ? e : -1
    }

    /// NEWLINE, `\r?\n`.
    func newlineEnd(_ p: Int) -> Int {
        if at(p) == ch("\n") { return p + 1 }
        if at(p) == ch("\r") && p + 1 < n && text[p + 1] == ch("\n") { return p + 2 }
        return -1
    }

    /// `word` at `p`, then a `%%` or no non-space character: a keyword Mermaid's token builder restricts (`word(?:(?=%%)|(?!\S))`).
    func keywordAt(_ word: String, _ p: Int) -> Bool {
        if !MermaidSource.startsWith(text, word, p) { return false }
        let e = p + word.utf16.count
        if e >= n { return true }
        if MermaidSource.startsWith(text, "%%", e) { return true }
        return CharClasses.isJsSpace(text[e])
    }

    /// ID, `[\w]([-\w]*\w)?`: word characters and hyphens, not ending with a hyphen.
    func idEnd(_ p: Int) -> Int {
        if !LangiumTerminals.isWord(at(p)) { return -1 }
        var e = p + 1
        var last = p + 1
        while e < n && (LangiumTerminals.isWord(text[e]) || text[e] == ch("-")) {
            e += 1
            if LangiumTerminals.isWord(text[e - 1]) { last = e }
        }
        return last
    }

    /// TITLE, `title(?:[\t ][^\n\r]*?(?=%%)|[\t ][^\n\r]*|)`: always matches after the word, or -1 without it.
    func titleEnd(_ p: Int) -> Int {
        if !MermaidSource.startsWith(text, LangiumTerminals.titleWord, p) { return -1 }
        let q = p + LangiumTerminals.titleWord.utf16.count
        if q < n && (text[q] == ch(" ") || text[q] == ch("\t")) { return valueEnd(q + 1) }
        return q
    }

    /// ACC_TITLE, `accTitle[\t ]*:` and the line to a `%%` or its end.
    func accTitleEnd(_ p: Int) -> Int {
        if !MermaidSource.startsWith(text, LangiumTerminals.accTitleWord, p) { return -1 }
        var i = p + LangiumTerminals.accTitleWord.utf16.count
        while i < n && (text[i] == ch(" ") || text[i] == ch("\t")) { i += 1 }
        if i >= n || text[i] != ch(":") { return -1 }
        return valueEnd(i + 1)
    }

    /// ACC_DESCR: `accDescr[\t ]*:` and the line to a `%%` or its end, or `accDescr\s*{[^}]*}`. It fails
    /// as `unclosedDescription` at a `{` with no `}` after it, and at an `accDescr` with nothing but
    /// white space after it to the end of the source (a `{` may still come). A `{` with no `}` after it
    /// yet sets `heldFrom`: a `}` written later would make a block of every line up to it.
    func accDescrEnd(_ p: Int) -> TerminalMatch {
        if !MermaidSource.startsWith(text, LangiumTerminals.accDescrWord, p) { return TerminalMatch.noMatch }
        var i = p + LangiumTerminals.accDescrWord.utf16.count
        while i < n && (text[i] == ch(" ") || text[i] == ch("\t")) { i += 1 }
        if i < n && text[i] == ch(":") { return TerminalMatch(valueEnd(i + 1)) }
        i = MermaidLexing.skipSpaces(text, p + LangiumTerminals.accDescrWord.utf16.count)
        if i >= n || text[i] != ch("{") {
            return i >= virtualNewline ? TerminalMatch.failed(LangiumTerminals.unclosedDescription) : TerminalMatch.noMatch
        }
        if lastBrace <= i {
            if holdAtOpenDescription && heldFrom < 0 && p < virtualNewline { heldFrom = p }
            return TerminalMatch.failed(LangiumTerminals.unclosedDescription)
        }
        var j = i + 1
        while j < n && text[j] != ch("}") { j += 1 }
        return TerminalMatch(j + 1)
    }

    /// STRING, `"([^"\\]|\\.)*"|'([^'\\]|\\.)*'`: a quote, then other characters or escapes up to the same quote.
    func stringEnd(_ p: Int) -> TerminalMatch {
        let q = at(p)
        if q != ch("\"") && q != ch("'") { return TerminalMatch.noMatch }
        return quotedEnd(p)
    }

    /// The end of a quoted text whose opening quote is at `p` (`"([^"\\]|\\.)*"` or the same with `'`),
    /// past its closing quote, or `unclosedDouble` or `unclosedSingle` when the text has none. Each
    /// search is kept: a quote of the same kind inside its stretch was escaped content there, so a
    /// search from it reads the same characters and ends the same way.
    func quotedEnd(_ p: Int) -> TerminalMatch {
        let q = at(p)
        let slot = q == ch("\"") ? 0 : 1
        let unclosed = slot == 0 ? LangiumTerminals.unclosedDouble : LangiumTerminals.unclosedSingle
        if p > quoteFrom[slot] && p < quoteTo[slot] {
            return quoteResult[slot] < 0 ? TerminalMatch.failed(unclosed) : TerminalMatch(quoteResult[slot])
        }
        var i = p + 1
        var result = -1
        while i < n {
            let c = text[i]
            if c == q {
                result = i + 1
                break
            }
            if c == ch("\\") {
                if i + 1 >= n || CharClasses.isDotLineEnd(text[i + 1]) { break }
                i += 2
                continue
            }
            i += 1
        }
        quoteFrom[slot] = p
        quoteTo[slot] = i
        quoteResult[slot] = result
        return result < 0 ? TerminalMatch.failed(unclosed) : TerminalMatch(result)
    }

    /// The hidden YAML rule, `---[\t ]*\r?\n(?:[\S\s]*?\r?\n)?---(?:\r?\n|(?!\S))`. An opening line with
    /// no closing one yet sets `heldFrom`: a `---` written later would hide what comes after it.
    func yamlEnd(_ p: Int) -> Int {
        let open = yamlOpenEnd(p)
        if open < 0 { return -1 }
        // The optional group first: the shortest stretch that ends with a line break before `---`.
        if yamlNoCloseFrom < 0 || open < yamlNoCloseFrom {
            var c = open
            while c < n {
                if text[c] == ch("\n") && MermaidSource.startsWith(text, "---", c + 1) {
                    let e = fenceEnd(c + 4)
                    if e >= 0 { return e }
                }
                c += 1
            }
            yamlNoCloseFrom = open
        }
        if MermaidSource.startsWith(text, "---", open) {
            let e = fenceEnd(open + 3)
            if e >= 0 { return e }
        }
        if heldFrom < 0 && p < virtualNewline { heldFrom = p }
        return -1
    }

    /// The YAML rule's opening line, `---[\t ]*\r?\n`, at `p`: where the line after it starts, or -1.
    private func yamlOpenEnd(_ p: Int) -> Int {
        if !MermaidSource.startsWith(text, "---", p) { return -1 }
        var i = p + 3
        while i < n && (text[i] == ch(" ") || text[i] == ch("\t")) { i += 1 }
        if i < n && text[i] == ch("\r") { i += 1 }
        if i >= n || text[i] != ch("\n") { return -1 }
        return i + 1
    }

    /// `(?:\r?\n|(?!\S))` at `p`: past a line break, or `p` before white space or the end; -1 otherwise.
    private func fenceEnd(_ p: Int) -> Int {
        if p >= n { return p }
        if text[p] == ch("\n") { return p + 1 }
        if text[p] == ch("\r") && p + 1 < n && text[p + 1] == ch("\n") { return p + 2 }
        return CharClasses.isJsSpace(text[p]) ? p : -1
    }

    /// The hidden DIRECTIVE rule at a `%%{` (`%%{[\S\s]*?}%%(?:\r?\n|(?!\S))`), else SINGLE_LINE_COMMENT
    /// (`%%[^\n\r]*`); -1 when `p` has no `%%`. A `%%{` with no `}%%` yet sets `heldFrom`.
    func commentEnd(_ p: Int) -> Int {
        if !MermaidSource.startsWith(text, "%%", p) { return -1 }
        if p + 2 < n && text[p + 2] == ch("{") {
            let from = p + 3
            if directiveNoCloseFrom < 0 || from < directiveNoCloseFrom {
                var r = from
                while r + 3 <= n {
                    if MermaidSource.startsWith(text, "}%%", r) {
                        let e = fenceEnd(r + 3)
                        if e >= 0 { return e }
                    }
                    r += 1
                }
                directiveNoCloseFrom = from
            }
            if heldFrom < 0 && p < virtualNewline { heldFrom = p }
        }
        return lineEnd(p + 2)
    }

    /// The end of `p`'s line: the next `\n` or `\r`, or the end.
    private func lineEnd(_ p: Int) -> Int {
        var i = p
        while i < n && text[i] != ch("\n") && text[i] != ch("\r") { i += 1 }
        return i
    }

    /// The first `%%` from `p` on its line, or the line's end: where `[^\n\r]*?(?=%%)|[^\n\r]*` stops.
    private func valueEnd(_ p: Int) -> Int {
        var i = p
        while i < n && text[i] != ch("\n") && text[i] != ch("\r") {
            if text[i] == ch("%") && i + 1 < n && text[i + 1] == ch("%") { return i }
            i += 1
        }
        return i
    }

    // ---- Values ----

    /// Langium's STRING conversion: the quotes off, `\b`, `\f`, `\n`, `\r`, `\t`, `\v`, `\0` decoded, any other `\c` as `c`.
    func stringValue(_ s: Int, _ e: Int) -> String {
        var out: [UInt16] = []
        out.reserveCapacity(max(0, e - s))
        var i = s + 1
        while i < e - 1 {
            let c = at(i)
            if c == ch("\\") && i + 1 < e - 1 {
                i += 1
                let d = at(i)
                switch d {
                case ch("b"): out.append(0x08)
                case ch("f"): out.append(0x0C)
                case ch("n"): out.append(0x0A)
                case ch("r"): out.append(0x0D)
                case ch("t"): out.append(0x09)
                case ch("v"): out.append(0x0B)
                case ch("0"): out.append(0x00)
                default: out.append(d)
                }
            } else {
                out.append(c)
            }
            i += 1
        }
        return utf16String(out)
    }

    /// TITLE's value (`title([\t ][^\n\r]*|)`): trimmed, runs of two or more tabs and spaces as one space.
    func titleValue(_ s: Int, _ e: Int) -> String {
        LangiumTerminals.single(text.checkedSlice(s + LangiumTerminals.titleWord.utf16.count, e, fault: &fault))
    }

    /// ACC_TITLE's value (`accTitle[\t ]*:([^\n\r]*)`), as `titleValue`, then commonDb's clean-up.
    func accTitleValue(_ s: Int, _ e: Int) -> String {
        var i = s + LangiumTerminals.accTitleWord.utf16.count
        while i < e && at(i) != ch(":") { i += 1 }
        return MermaidLexing.accTitle(LangiumTerminals.single(text.checkedSlice(i + 1, e, fault: &fault)))
    }

    /// ACC_DESCR's value: a line as `titleValue`; a block with Langium's line clean-ups; then commonDb's.
    func accDescrValue(_ s: Int, _ e: Int) -> String {
        var i = s + LangiumTerminals.accDescrWord.utf16.count
        while i < e && (at(i) == ch(" ") || at(i) == ch("\t")) { i += 1 }
        if at(i) == ch(":") { return MermaidLexing.accDescription(LangiumTerminals.single(text.checkedSlice(i + 1, e, fault: &fault))) }
        while i < e && at(i) != ch("{") { i += 1 }
        return MermaidLexing.accDescription(LangiumTerminals.block(text.checkedSlice(i + 1, e - 1, fault: &fault)))
    }

    // Why a matcher failed (TerminalMatch.failure).
    static let plain = 0
    static let unclosedDouble = 1
    static let unclosedSingle = 2
    static let unclosedDescription = 3

    static let titleWord = "title"
    static let accTitleWord = "accTitle"
    static let accDescrWord = "accDescr"

    /// JavaScript's `\w`: ASCII letters, digits and `_`.
    static func isWord(_ c: UInt16) -> Bool {
        (c >= ch("a") && c <= ch("z")) || (c >= ch("A") && c <= ch("Z")) || (c >= ch("0") && c <= ch("9")) || c == ch("_")
    }

    /// Langium's single-line clean-up: JavaScript's trim, then `[\t ]{2,}` as one space.
    static func single(_ s: [UInt16]) -> String { utf16String(collapse(MermaidLexing.jsTrim(s))) }

    /// `replace(/[\t ]{2,}/gm, ' ')`.
    private static func collapse(_ s: [UInt16]) -> [UInt16] {
        var out: [UInt16] = []
        out.reserveCapacity(s.count)
        var i = 0
        while i < s.count {
            let c = s[i]
            if (c == ch(" ") || c == ch("\t")) && i + 1 < s.count && (s[i + 1] == ch(" ") || s[i + 1] == ch("\t")) {
                while i < s.count && (s[i] == ch(" ") || s[i] == ch("\t")) { i += 1 }
                out.append(ch(" "))
                continue
            }
            out.append(c)
            i += 1
        }
        return out
    }

    /// Langium's block clean-up for `accDescr { … }`, four global multi-line replacements as JavaScript
    /// runs them: `^\s*` and `\s+$` removed, `[\t ]{2,}` as one space, `[\n\r]{2,}` as one line break.
    static func block(_ s: [UInt16]) -> String {
        // ^\s* at every line start: white space runs that start a line go (blank lines with them).
        var a: [UInt16] = []
        a.reserveCapacity(s.count)
        var i = 0
        while i < s.count {
            if i == 0 || CharClasses.isDotLineEnd(s[i - 1]) {
                var j = i
                while j < s.count && CharClasses.isJsSpace(s[j]) { j += 1 }
                if j > i {
                    i = j
                    continue
                }
            }
            a.append(s[i])
            i += 1
        }
        // \s+$: from each white space character, the longest run that ends at a line terminator
        // (not taken) or at the end goes.
        var b: [UInt16] = []
        b.reserveCapacity(a.count)
        i = 0
        while i < a.count {
            if !CharClasses.isJsSpace(a[i]) {
                b.append(a[i])
                i += 1
                continue
            }
            var e = i
            while e < a.count && CharClasses.isJsSpace(a[e]) { e += 1 }
            var q = -1
            if e == a.count {
                q = e
            } else {
                var k = e - 1
                while k > i {
                    if CharClasses.isDotLineEnd(a[k]) {
                        q = k
                        break
                    }
                    k -= 1
                }
            }
            if q < 0 {
                b.append(a[i])
                i += 1
            } else {
                i = q
            }
        }
        let c = collapse(b)
        var d: [UInt16] = []
        d.reserveCapacity(c.count)
        i = 0
        while i < c.count {
            let u = c[i]
            if (u == ch("\n") || u == ch("\r")) && i + 1 < c.count && (c[i + 1] == ch("\n") || c[i + 1] == ch("\r")) {
                while i < c.count && (c[i] == ch("\n") || c[i] == ch("\r")) { i += 1 }
                d.append(ch("\n"))
                continue
            }
            d.append(u)
            i += 1
        }
        return utf16String(d)
    }
}

/// A matcher's answer at a position: where its terminal ends, or that it does not match there and why
/// (`LangiumTerminals.plain`, or a construct the end of the text leaves open: `unclosedDouble`,
/// `unclosedSingle` or `unclosedDescription`). One Int, an end or -1 minus the reason, as in Kotlin's
/// value class; `TerminalMatch(end)` with an end of -1 reads as a plain failure, the way the other
/// matchers answer.
struct TerminalMatch {
    private let raw: Int

    init(_ raw: Int) { self.raw = raw }

    /// Whether the terminal matched.
    var matched: Bool { raw >= 0 }

    /// Where the terminal ends, when it `matched`.
    var end: Int { raw }

    /// Why it did not match: `LangiumTerminals.plain` when it matched, or failed for no reason.
    var failure: Int { raw >= 0 ? LangiumTerminals.plain : -1 - raw }

    /// No match, for no reason.
    static let noMatch = TerminalMatch(-1)

    /// No match, because of `why`.
    static func failed(_ why: Int) -> TerminalMatch { TerminalMatch(-1 - why) }
}
