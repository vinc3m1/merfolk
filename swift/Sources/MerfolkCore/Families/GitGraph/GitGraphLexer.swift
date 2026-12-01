// The git graph lexer: internal. Port changes line by line to GitGraphLexer.kt.
//
// Mermaid 12.2.0 parses git graphs with Langium (@mermaid-js/parser 2.0.1, gitGraph.langium,
// reference.langium and common.langium; MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist), whose lexer is
// Chevrotain's: the token types are tried in a fixed order at each position and the first that
// matches wins, except that a keyword gives way to a longer REFERENCE (Chevrotain's LONGER_ALT). The
// order, as Langium builds it: the keywords, longest first (`gitGraph` only before white space, `%%`
// or the end, as Mermaid's token builder adds), then the terminals in grammar order: ACC_DESCR,
// ACC_TITLE, TITLE, INT, STRING, NEWLINE, WHITESPACE, YAML, DIRECTIVE, SINGLE_LINE_COMMENT and
// REFERENCE. White space, YAML blocks, directives and comments are dropped. Where nothing matches,
// Chevrotain skips characters until something does; each such run is one ERROR token here.
//
// Every pattern is matched by hand in linear time. The three that can reach far ahead (a block
// `accDescr { … }`, a YAML block and a directive) find their closers through tables built once.

enum GitTok {
    static let cherryPick = 0
    static let gitGraphColon = 1
    static let highlight = 2
    static let gitGraph = 3
    static let checkout = 4
    static let reverse = 5
    static let parent = 6
    static let commit = 7
    static let normal = 8
    static let branch = 9
    static let order = 10
    static let switchKw = 11
    static let type = 12
    static let merge = 13
    static let msg = 14
    static let tag = 15
    static let id = 16
    static let lr = 17
    static let tb = 18
    static let bt = 19
    static let colon = 20
    static let accDescr = 21
    static let accTitle = 22
    static let title = 23
    static let int = 24
    static let string = 25
    static let newline = 26
    static let reference = 27

    /// Characters no token matches (Chevrotain's lexer error).
    static let error = 28

    /// A quote that starts no string: its string is not closed (also a lexer error to Mermaid).
    static let unclosedString = 29
    static let eof = 30

    /// The keywords in Langium's order (longest first).
    static let keywords: [String] = [
        "cherry-pick", "gitGraph:", "HIGHLIGHT", "gitGraph", "checkout", "REVERSE", "parent:", "commit", "NORMAL",
        "branch", "order:", "switch", "type:", "merge", "msg:", "tag:", "id:", "LR", "TB", "BT", ":",
    ]

    /// The keywords as UTF-16 units.
    static let keywordUnits: [[UInt16]] = keywords.map { Array($0.utf16) }

    /// A keyword's own text for messages, or a terminal's name.
    static func describe(_ kind: Int) -> String {
        if kind >= 0 && kind <= colon { return "'" + keywords[kind] + "'" }
        switch kind {
        case accDescr: return "an accessibility description"
        case accTitle: return "an accessibility title"
        case title: return "a title"
        case int: return "a number"
        case string: return "a string"
        case newline: return "a line break"
        case reference: return "a name"
        case eof: return "the end of the input"
        default: return "text"
        }
    }
}

/// The tokens of one text: kinds, and start and end offsets, ending with `GitTok.eof`. `unstableFrom`
/// is where the first opener without a closer starts (a quote, `accDescr {`, a YAML block's `---`, a
/// directive's `%%{`; the text's length when there is none): text added at the end could close it and
/// turn everything after it into one token, so no statement from there on is complete while streaming.
struct GitTokens {
    let kinds: [Int]
    let starts: [Int]
    let ends: [Int]
    let count: Int
    let unstableFrom: Int
}

final class GitGraphLexer {
    private let text: [UInt16]
    private let n: Int

    // Closers found ahead, built on first use: the next `}` at or after an index, the YAML closers
    // (`---` at a line start, then white space or the end) and the directive closers (`}%%`, then
    // white space or the end), each in increasing order.
    private var braceFrom = -1
    private var braceAt = -1
    private var yamlClosers: [Int]?
    private var directiveClosers: [Int]?
    private var unstableFrom: Int

    // Where a string that reaches each index ends (its end, or -1), by quote, built on first use: a
    // scan that reaches an index another scan with the same quote reached ends as that one did, so
    // no index is scanned twice (a scan from every quote of `"\"\"\…` to the end was quadratic).
    private var doubleEnds: [Int]?
    private var singleEnds: [Int]?

    init(_ text: [UInt16]) {
        self.text = text
        n = text.count
        unstableFrom = text.count
    }

    private func unclosed(_ p: Int) {
        if p < unstableFrom { unstableFrom = p }
    }

    func tokenize() -> GitTokens {
        var kinds: [Int] = []
        var starts: [Int] = []
        var ends: [Int] = []
        func add(_ kind: Int, _ start: Int, _ end: Int) {
            kinds.append(kind)
            starts.append(start)
            ends.append(end)
        }
        var p = 0
        var errorStart = -1
        while p < n {
            guard let m = match(p) else {
                if errorStart < 0 { errorStart = p }
                // A quote that starts no string yet: one added later could close it.
                if text[p] == ch("\"") || text[p] == ch("'") { unclosed(p) }
                p += 1
                continue
            }
            if errorStart >= 0 {
                addError(errorStart, p, add)
                errorStart = -1
            }
            if m.kind >= 0 { add(m.kind, p, m.end) }
            p = m.end
        }
        if errorStart >= 0 { addError(errorStart, n, add) }
        add(GitTok.eof, n, n)
        return GitTokens(kinds: kinds, starts: starts, ends: ends, count: kinds.count, unstableFrom: unstableFrom)
    }

    /// A run of unmatched characters; one that starts with a quote is an unclosed string.
    private func addError(_ start: Int, _ end: Int, _ add: (Int, Int, Int) -> Void) {
        let c = text[start]
        add(c == ch("\"") || c == ch("'") ? GitTok.unclosedString : GitTok.error, start, end)
    }

    /// The token at `p`: its kind (-1 for a dropped one) and end, or nil when none matches.
    private func match(_ p: Int) -> (kind: Int, end: Int)? {
        let c = text[p]
        // Keywords, longest first; REFERENCE takes over a keyword it matches more of.
        for k in 0..<GitTok.keywordUnits.count {
            let word = GitTok.keywordUnits[k]
            if c != word[0] || !MermaidSource.startsWith(text, word, p) { continue }
            let end = p + word.count
            if k == GitTok.gitGraph && !(end >= n || CharClasses.isJsSpace(text[end]) || MermaidSource.startsWith(text, "%%", end)) { continue }
            if word[word.count - 1] != ch(":") {
                let ref = reference(p)
                if ref > end { return (GitTok.reference, ref) }
            }
            return (k, end)
        }
        let descr = accDescr(p)
        if descr >= 0 { return (GitTok.accDescr, descr) }
        let accTitleEnd = accTitle(p)
        if accTitleEnd >= 0 { return (GitTok.accTitle, accTitleEnd) }
        let titleEnd = title(p)
        if titleEnd >= 0 { return (GitTok.title, titleEnd) }
        let intEnd = int(p)
        if intEnd >= 0 { return (GitTok.int, intEnd) }
        let stringEnd = string(p)
        if stringEnd >= 0 { return (GitTok.string, stringEnd) }
        if c == ch("\n") { return (GitTok.newline, p + 1) }
        if c == ch("\r") && p + 1 < n && text[p + 1] == ch("\n") { return (GitTok.newline, p + 2) }
        if c == ch(" ") || c == ch("\t") {
            var e = p
            while e < n && (text[e] == ch(" ") || text[e] == ch("\t")) { e += 1 }
            return (-1, e)
        }
        let yamlEnd = yaml(p)
        if yamlEnd >= 0 { return (-1, yamlEnd) }
        let directiveEnd = directive(p)
        if directiveEnd >= 0 { return (-1, directiveEnd) }
        let commentEnd = comment(p)
        if commentEnd >= 0 { return (-1, commentEnd) }
        let ref = reference(p)
        if ref >= 0 { return (GitTok.reference, ref) }
        return nil
    }

    private func isLineBreak(_ c: UInt16) -> Bool { c == ch("\n") || c == ch("\r") }

    /// `[\t ]*`: the index after the tabs and spaces at `p`.
    private func blanks(_ p: Int) -> Int {
        var e = p
        while e < n && (text[e] == ch(" ") || text[e] == ch("\t")) { e += 1 }
        return e
    }

    /// `[^\n\r]*?(?=%%)|[^\n\r]*` from `p`: the first `%%` on the line, else the line's end.
    private func restOfLine(_ p: Int) -> Int {
        var e = p
        while e < n && !isLineBreak(text[e]) {
            if text[e] == ch("%") && e + 1 < n && text[e + 1] == ch("%") { return e }
            e += 1
        }
        return e
    }

    /// `\w([-./\w]*[-\w])?`: a REFERENCE, or -1.
    func reference(_ p: Int) -> Int {
        if p >= n || !CharClasses.isWord(text[p]) { return -1 }
        var end = p + 1
        var e = p + 1
        while e < n {
            let c = text[e]
            if CharClasses.isWord(c) || c == ch("-") {
                e += 1
                end = e
            } else if c == ch(".") || c == ch("/") {
                e += 1
            } else {
                break
            }
        }
        return end
    }

    /// `[\t ]*accDescr(?:[\t ]*:([^\n\r]*?(?=%%)|[^\n\r]*)|\s*{([^}]*)})`, or -1.
    private func accDescr(_ p: Int) -> Int {
        let q = blanks(p)
        if !MermaidSource.startsWith(text, "accDescr", q) { return -1 }
        let after = q + 8
        let colon = blanks(after)
        if colon < n && text[colon] == ch(":") { return restOfLine(colon + 1) }
        var b = after
        while b < n && CharClasses.isJsSpace(text[b]) { b += 1 }
        if b >= n || text[b] != ch("{") { return -1 }
        let close = nextBrace(b + 1)
        if close < 0 { unclosed(p) }
        return close < 0 ? -1 : close + 1
    }

    /// The first `}` at or after `from`, or -1; the queries only move forward, so this is linear.
    private func nextBrace(_ from: Int) -> Int {
        if braceFrom >= 0 && from >= braceFrom && (braceAt < 0 || from <= braceAt) { return braceAt }
        braceFrom = from
        braceAt = MermaidSource.indexOf(text, ch("}"), from)
        return braceAt
    }

    /// `[\t ]*accTitle[\t ]*:(?:[^\n\r]*?(?=%%)|[^\n\r]*)`, or -1.
    private func accTitle(_ p: Int) -> Int {
        let q = blanks(p)
        if !MermaidSource.startsWith(text, "accTitle", q) { return -1 }
        let colon = blanks(q + 8)
        if colon >= n || text[colon] != ch(":") { return -1 }
        return restOfLine(colon + 1)
    }

    /// `[\t ]*title(?:[\t ][^\n\r]*?(?=%%)|[\t ][^\n\r]*|)`, or -1.
    private func title(_ p: Int) -> Int {
        let q = blanks(p)
        if !MermaidSource.startsWith(text, "title", q) { return -1 }
        let after = q + 5
        if after < n && (text[after] == ch(" ") || text[after] == ch("\t")) { return restOfLine(after + 1) }
        return after
    }

    /// `0|[1-9][0-9]*(?!\.)`, with the backtracking that gives `12.5` the INT `1`; or -1.
    private func int(_ p: Int) -> Int {
        let c = text[p]
        if c == ch("0") { return p + 1 }
        if c < ch("1") || c > ch("9") { return -1 }
        var e = p + 1
        while e < n && CharClasses.isDigit(text[e]) { e += 1 }
        if e < n && text[e] == ch(".") {
            // The last digit gives way, so the lookahead sees a digit; a single digit cannot.
            return e - p >= 2 ? e - 1 : -1
        }
        return e
    }

    /// `"([^"\\]|\\.)*"|'([^'\\]|\\.)*'` (strings may span lines; an escape may not end one), or -1.
    private func string(_ p: Int) -> Int {
        let quote = text[p]
        if quote != ch("\"") && quote != ch("'") { return -1 }
        let double = quote == ch("\"")
        // Taken out of the lexer while it is written to, so it is not copied.
        var ends = (double ? doubleEnds : singleEnds) ?? [Int](repeating: GitGraphLexer.unscanned, count: n)
        if double { doubleEnds = nil } else { singleEnds = nil }
        var e = p + 1
        var result = -1
        while e < n {
            let known = ends[e]
            if known != GitGraphLexer.unscanned {
                result = known
                break
            }
            let c = text[e]
            if c == quote {
                result = e + 1
                break
            }
            if c == ch("\\") {
                if e + 1 >= n || CharClasses.isDotLineEnd(text[e + 1]) { break }
                e += 2
            } else {
                e += 1
            }
        }
        // Every index this scan reached ends as it did.
        var f = p + 1
        while f < e {
            ends[f] = result
            f += text[f] == ch("\\") ? 2 : 1
        }
        if double { doubleEnds = ends } else { singleEnds = ends }
        return result
    }

    /// `---[\t ]*\r?\n(?:[\S\s]*?\r?\n)?---(?:\r?\n|(?!\S))`, or -1.
    private func yaml(_ p: Int) -> Int {
        if !MermaidSource.startsWith(text, "---", p) { return -1 }
        var e = blanks(p + 3)
        if e < n && text[e] == ch("\r") { e += 1 }
        if e >= n || text[e] != ch("\n") { return -1 }
        let open = e + 1
        let closers = yamlClosers ?? buildYamlClosers()
        yamlClosers = closers
        let at = firstAtOrAfter(closers, open)
        if at < 0 {
            unclosed(p)
            return -1
        }
        var end = at + 3
        if end < n && text[end] == ch("\r") && end + 1 < n && text[end + 1] == ch("\n") {
            end += 2
        } else if end < n && text[end] == ch("\n") {
            end += 1
        }
        return end
    }

    /// Where `---` starts a line and is followed by white space or the end.
    private func buildYamlClosers() -> [Int] {
        var out: [Int] = []
        var i = MermaidSource.indexOf(text, "---", 1)
        while i >= 0 {
            if text[i - 1] == ch("\n") && (i + 3 >= n || CharClasses.isJsSpace(text[i + 3])) { out.append(i) }
            i = MermaidSource.indexOf(text, "---", i + 1)
        }
        return out
    }

    /// `[\t ]*%%{[\S\s]*?}%%(?:\r?\n|(?!\S))`, or -1.
    private func directive(_ p: Int) -> Int {
        let q = blanks(p)
        if !MermaidSource.startsWith(text, "%%{", q) { return -1 }
        let closers = directiveClosers ?? buildDirectiveClosers()
        directiveClosers = closers
        let at = firstAtOrAfter(closers, q + 3)
        if at < 0 {
            unclosed(p)
            return -1
        }
        var end = at + 3
        if end < n && text[end] == ch("\r") && end + 1 < n && text[end + 1] == ch("\n") {
            end += 2
        } else if end < n && text[end] == ch("\n") {
            end += 1
        }
        return end
    }

    /// Where `}%%` is followed by white space or the end.
    private func buildDirectiveClosers() -> [Int] {
        var out: [Int] = []
        var i = MermaidSource.indexOf(text, "}%%", 0)
        while i >= 0 {
            if i + 3 >= n || CharClasses.isJsSpace(text[i + 3]) { out.append(i) }
            i = MermaidSource.indexOf(text, "}%%", i + 1)
        }
        return out
    }

    /// `[\t ]*%%[^\n\r]*`, or -1.
    private func comment(_ p: Int) -> Int {
        let q = blanks(p)
        if !MermaidSource.startsWith(text, "%%", q) { return -1 }
        var e = q + 2
        while e < n && !isLineBreak(text[e]) { e += 1 }
        return e
    }

    private func firstAtOrAfter(_ sorted: [Int], _ from: Int) -> Int {
        var lo = 0
        var hi = sorted.count
        while lo < hi {
            let mid = (lo + hi) >> 1
            if sorted[mid] < from { lo = mid + 1 } else { hi = mid }
        }
        return lo < sorted.count ? sorted[lo] : -1
    }

    /// No string scan has reached the index yet.
    private static let unscanned = Int.min
}
