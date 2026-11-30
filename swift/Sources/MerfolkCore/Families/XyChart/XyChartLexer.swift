// The XY chart lexer: internal. Port changes line by line to XyChartLexer.kt.
//
// Mermaid 12.2.0's xychart.jison lexer (diagrams/xychart/parser/, MIT, Copyright (c) 2014 - 2022 Knut
// Sveidqvist; see THIRD_PARTY_NOTICES.md) as Jison compiles it: 47 rules, each anchored at the
// current position, tried in order with the first match winning, the ones its start conditions allow
// (`%x` states only their own rules, `%s` states their own and the unconditioned ones), all
// case-insensitive (ASCII only, as a JavaScript `i` pattern without `u` matches), and a literal that
// ends in a word character followed by `\b`. The rule numbers below are the compiled table's. After
// obsidianmd/pele@3a2f075's hand-written lexer (src/diagrams/xychart/lexer.ts, MIT, Copyright (c) 2026
// kepano); merfolk's changes: every rule of the compiled table in its order (Pele leaves out
// `[^\}]%%[^\n]*`, which also takes the character before a `%%`), token ends for ranges.
//
// Quirks kept, because Mermaid has them:
// - A line break straight after an axis or a series (`x-axis …`, `bar …`) ends its state; one after
//   white space is skipped with it, and the state goes on to the next line, where digits are numbers.
// - `vertical` and `horizontal` are keywords anywhere, even inside a word (`verticals`).
// - Mermaid's grammar means `"` and a backtick to open a Markdown string, but its quoting turns that
//   rule into one that matches a 144-character text and pops the state: Markdown strings are never read.
// - At the end of the input Jison tries the current state's rules once more against the empty rest:
//   an open string gives one more empty STR, an `accTitle:` an empty value.
//
// It reads the entity-encoded text (Mermaid's encodeEntities): `ﬂ°amp¶ß` is no token's, so an entity
// outside a quoted string is a lexical error, as in Mermaid.

enum XyChartTok {
    static let end = 0 // Jison's $end
    static let error = 1 // no rule matches: Mermaid's lexical error
    static let newline = 2
    static let title = 3
    static let accTitle = 4
    static let accTitleValue = 5
    static let accDescr = 6
    static let accDescrValue = 7
    static let accDescrMultilineValue = 8
    static let xychart = 9
    static let chartOrientation = 10
    static let xAxis = 11
    static let yAxis = 12
    static let arrowDelimiter = 13
    static let line = 14
    static let bar = 15
    static let number = 16
    static let squareBracesStart = 17
    static let squareBracesEnd = 18
    static let str = 19
    static let alpha = 20
    static let colon = 21
    static let plus = 22
    static let comma = 23
    static let equals = 24
    static let mult = 25
    static let brkt = 26
    static let underscore = 27
    static let dot = 28
    static let amp = 29
    static let minus = 30
    static let num = 31
    static let semi = 32
    static let eof = 33

    /// xychart.jison's `alphaNumToken`: what a text is made of.
    static func isWord(_ t: Int) -> Bool {
        t == amp || t == num || t == alpha || t == plus || t == equals || t == mult || t == dot || t == brkt || t == minus || t == underscore
    }

    /// `text`'s first token.
    static func isText(_ t: Int) -> Bool { t == str || isWord(t) }

    /// `eol`.
    static func isEol(_ t: Int) -> Bool { t == newline || t == semi || t == eof }
}

/// The tokens of one source. `endState` is the lexer's state when the input ran out, before its rules'
/// last try (`XyChartLexer.string` when it ended inside a string), or the state it stopped in at a
/// lexical error.
struct XyChartTokens {
    let types: [Int]
    let starts: [Int]
    let ends: [Int]
    let endState: Int
    var size: Int { types.count }
}

final class XyChartLexer {
    private let t: [UInt16]
    private let n: Int
    private var types: [Int] = []
    private var starts: [Int] = []
    private var ends: [Int] = []
    private var stack: [Int] = []
    private var state = XyChartLexer.initial
    private var p = 0

    // The state when the input ran out.
    private var endState = XyChartLexer.initial

    init(_ t: [UInt16]) {
        self.t = t
        self.n = t.count
    }

    private func emit(_ type: Int, _ s: Int, _ e: Int) {
        types.append(type)
        starts.append(s)
        ends.append(e)
    }

    private func push(_ s: Int) {
        stack.append(state)
        state = s
    }

    /// Jison's popState: at the bottom of the stack it stays in INITIAL.
    private func pop() {
        if let s = stack.popLast() { state = s }
    }

    private func at(_ q: Int) -> UInt16 { q >= 0 && q < n ? t[q] : 0 }

    /// `word` (lower-case ASCII) at `q`, any case.
    private func word(_ q: Int, _ word: [UInt16]) -> Bool {
        if q < 0 || q + word.count > n { return false }
        for k in 0..<word.count {
            let c = t[q + k]
            let w = word[k]
            if c != w && !(c >= ch("A") && c <= ch("Z") && c + 32 == w) { return false }
        }
        return true
    }

    /// `word` at `q` and `\b` after it (the word ends in a word character).
    private func keyword(_ q: Int, _ w: [UInt16]) -> Bool { word(q, w) && !CharClasses.isWord(at(q + w.count)) }

    private func spaces(_ q: Int) -> Int {
        var e = q
        while e < n && CharClasses.isJsSpace(t[e]) { e += 1 }
        return e
    }

    private func lineEnd(_ q: Int) -> Int {
        var e = q
        while e < n && t[e] != ch("\n") { e += 1 }
        return e
    }

    private func digits(_ q: Int) -> Int {
        var e = q
        while e < n && CharClasses.isDigit(t[e]) { e += 1 }
        return e
    }

    /// Rule 24, `[+-]?(?:\d+(?:\.\d+)?|\.\d+)`: its end, or -1.
    private func number(_ q: Int) -> Int {
        let a = at(q) == ch("+") || at(q) == ch("-") ? q + 1 : q
        if CharClasses.isDigit(at(a)) && a < n {
            let e = digits(a + 1)
            return at(e) == ch(".") && e < n && CharClasses.isDigit(at(e + 1)) && e + 1 < n ? digits(e + 2) : e
        }
        if at(a) == ch(".") && a < n && CharClasses.isDigit(at(a + 1)) && a + 1 < n { return digits(a + 2) }
        return -1
    }

    /// `\s*` then `punct` then `\s*` after `word` at `q` (rules 7, 9 and 11): the end, or -1.
    private func keywordAnd(_ q: Int, _ w: [UInt16], _ punct: UInt16) -> Int {
        if !word(q, w) { return -1 }
        let k = spaces(q + w.count)
        if k >= n || t[k] != punct { return -1 }
        return spaces(k + 1)
    }

    private static let titleWord = Array("title".utf16)
    private static let accTitleWord = Array("acctitle".utf16)
    private static let accDescrWord = Array("accdescr".utf16)
    private static let xychartBetaWord = Array("xychart-beta".utf16)
    private static let xychartWord = Array("xychart".utf16)
    private static let verticalWord = Array("vertical".utf16)
    private static let horizontalWord = Array("horizontal".utf16)
    private static let xAxisWord = Array("x-axis".utf16)
    private static let yAxisWord = Array("y-axis".utf16)
    private static let lineWord = Array("line".utf16)
    private static let barWord = Array("bar".utf16)

    /// The end of rule `r` matched at `q`, or -1.
    private func rule(_ r: Int, _ q: Int) -> Int {
        let c = at(q)
        let inside = q < n
        switch r {
        case 0: return q + 1 < n && c == ch("%") && t[q + 1] == ch("%") && !(q + 2 < n && t[q + 2] == ch("{")) ? lineEnd(q + 2) : -1
        case 1: return q + 2 < n && c != ch("}") && t[q + 1] == ch("%") && t[q + 2] == ch("%") ? lineEnd(q + 3) : -1
        case 2, 3:
            if inside && c == ch("\n") { return q + 1 }
            return q + 1 < n && c == ch("\r") && t[q + 1] == ch("\n") ? q + 2 : -1
        case 4:
            var e = q
            while e < n && (t[e] == ch("\n") || t[e] == ch("\r")) { e += 1 }
            return e > q ? e : -1
        case 5: return q + 1 < n && c == ch("%") && t[q + 1] == ch("%") ? lineEnd(q + 2) : -1
        case 6: return keyword(q, Self.titleWord) ? q + 5 : -1
        case 7: return keywordAnd(q, Self.accTitleWord, ch(":"))
        case 8, 10: return lineEnd(q)
        case 9: return keywordAnd(q, Self.accDescrWord, ch(":"))
        case 11: return keywordAnd(q, Self.accDescrWord, ch("{"))
        case 12: return inside && c == ch("}") ? q + 1 : -1
        case 13:
            var e = q
            while e < n && t[e] != ch("}") { e += 1 }
            return e
        case 14: return keyword(q, Self.xychartBetaWord) ? q + 12 : -1
        case 15: return keyword(q, Self.xychartWord) ? q + 7 : -1
        case 16: return word(q, Self.verticalWord) ? q + 8 : word(q, Self.horizontalWord) ? q + 10 : -1
        case 17: return keyword(q, Self.xAxisWord) ? q + 6 : -1
        case 18: return keyword(q, Self.yAxisWord) ? q + 6 : -1
        case 19, 23, 30: return inside && c == ch("[") ? q + 1 : -1
        case 20: return q + 2 < n && c == ch("-") && t[q + 1] == ch("-") && t[q + 2] == ch(">") ? q + 3 : -1
        case 21: return keyword(q, Self.lineWord) ? q + 4 : -1
        case 22: return keyword(q, Self.barWord) ? q + 3 : -1
        case 24: return number(q)
        case 25, 31: return inside && c == ch("]") ? q + 1 : -1
        case 26: return inside && c == ch("`") && word(q, Self.brokenRule) ? q + Self.brokenRule.count : -1
        case 27, 28: return inside && c == ch("\"") ? q + 1 : -1
        case 29:
            var e = q
            while e < n && t[e] != ch("\"") { e += 1 }
            return e
        case 32:
            var e = q
            while e < n && ((t[e] >= ch("a") && t[e] <= ch("z")) || (t[e] >= ch("A") && t[e] <= ch("Z"))) { e += 1 }
            return e > q ? e : -1
        case 33: return inside && c == ch(":") ? q + 1 : -1
        case 34: return inside && c == ch("+") ? q + 1 : -1
        case 35: return inside && c == ch(",") ? q + 1 : -1
        case 36: return inside && c == ch("=") ? q + 1 : -1
        case 37: return inside && c == ch("*") ? q + 1 : -1
        case 38: return inside && c == ch("#") ? q + 1 : -1
        case 39: return inside && c == ch("_") ? q + 1 : -1
        case 40: return inside && c == ch(".") ? q + 1 : -1
        case 41: return inside && c == ch("&") ? q + 1 : -1
        case 42: return inside && c == ch("-") ? q + 1 : -1
        case 43:
            let e = digits(q)
            return e > q ? e : -1
        case 44:
            let e = spaces(q)
            return e > q ? e : -1
        case 45: return inside && c == ch(";") ? q + 1 : -1
        default: return q >= n ? q : -1 // 46, `$`
        }
    }

    /// Rule `r`'s action on the text from `s` to `e`: a token, a state change, or nothing (skipped).
    private func act(_ r: Int, _ s: Int, _ e: Int) {
        switch r {
        case 0, 1, 5, 44: break
        case 2, 3:
            pop()
            emit(XyChartTok.newline, s, e)
        case 4: emit(XyChartTok.newline, s, e)
        case 6: emit(XyChartTok.title, s, e)
        case 7:
            push(XyChartLexer.accTitle)
            emit(XyChartTok.accTitle, s, e)
        case 8:
            pop()
            emit(XyChartTok.accTitleValue, s, e)
        case 9:
            push(XyChartLexer.accDescr)
            emit(XyChartTok.accDescr, s, e)
        case 10:
            pop()
            emit(XyChartTok.accDescrValue, s, e)
        case 11: push(XyChartLexer.accDescrMultiline)
        case 12, 26, 28: pop()
        case 13: emit(XyChartTok.accDescrMultilineValue, s, e)
        case 14, 15: emit(XyChartTok.xychart, s, e)
        case 16: emit(XyChartTok.chartOrientation, s, e)
        case 17:
            push(XyChartLexer.axisData)
            emit(XyChartTok.xAxis, s, e)
        case 18:
            push(XyChartLexer.axisData)
            emit(XyChartTok.yAxis, s, e)
        case 19:
            push(XyChartLexer.axisBandData)
            emit(XyChartTok.squareBracesStart, s, e)
        case 20: emit(XyChartTok.arrowDelimiter, s, e)
        case 21:
            push(XyChartLexer.data)
            emit(XyChartTok.line, s, e)
        case 22:
            push(XyChartLexer.data)
            emit(XyChartTok.bar, s, e)
        case 23:
            push(XyChartLexer.dataInner)
            emit(XyChartTok.squareBracesStart, s, e)
        case 24: emit(XyChartTok.number, s, e)
        case 25:
            pop()
            emit(XyChartTok.squareBracesEnd, s, e)
        case 27: push(XyChartLexer.string)
        case 29: emit(XyChartTok.str, s, e)
        case 30: emit(XyChartTok.squareBracesStart, s, e)
        case 31: emit(XyChartTok.squareBracesEnd, s, e)
        case 32: emit(XyChartTok.alpha, s, e)
        case 33: emit(XyChartTok.colon, s, e)
        case 34: emit(XyChartTok.plus, s, e)
        case 35: emit(XyChartTok.comma, s, e)
        case 36: emit(XyChartTok.equals, s, e)
        case 37: emit(XyChartTok.mult, s, e)
        case 38: emit(XyChartTok.brkt, s, e)
        case 39: emit(XyChartTok.underscore, s, e)
        case 40: emit(XyChartTok.dot, s, e)
        case 41: emit(XyChartTok.amp, s, e)
        case 42: emit(XyChartTok.minus, s, e)
        case 43: emit(XyChartTok.num, s, e)
        case 45: emit(XyChartTok.semi, s, e)
        default: emit(XyChartTok.eof, s, e)
        }
    }

    func tokenize() -> XyChartTokens {
        var done = false
        while !done {
            // Jison's next(): once the input is empty, the rules are tried one last time.
            if p >= n {
                done = true
                endState = state
            }
            let rules = state >= 0 && state < XyChartLexer.rules.count ? XyChartLexer.rules[state] : []
            var matched = -1
            var end = -1
            for r in rules {
                let e = rule(r, p)
                if e >= 0 {
                    matched = r
                    end = e
                    break
                }
            }
            if matched < 0 {
                if p < n {
                    emit(XyChartTok.error, p, p)
                    return XyChartTokens(types: types, starts: starts, ends: ends, endState: state)
                }
                break
            }
            act(matched, p, end)
            p = end
        }
        emit(XyChartTok.end, n, n)
        return XyChartTokens(types: types, starts: starts, ends: ends, endState: endState)
    }

    static let initial = 0
    private static let axisData = 1
    private static let axisBandData = 2
    private static let data = 3
    private static let dataInner = 4
    static let string = 5
    private static let accTitle = 6
    private static let accDescr = 7
    private static let accDescrMultiline = 8

    /// The text rule 26 matches, lower-case (the rule is case-insensitive).
    private static let brokenRule: [UInt16] = Array(
        ("`)" + String(repeating: " ", count: 36) + "{ this.pushstate(md_string); }\n<md_string>(?:(?!`\").)+" + String(repeating: " ", count: 18)
            + "{ return md_str; }\n<md_string>(?:`").utf16
    )

    private static let shared = [26, 27, 30, 31, 32, 33, 34, 35, 36, 37, 38, 39, 40, 41, 42, 43, 44, 45, 46]

    /// Each state's rules, in the compiled table's order (its `conditions`).
    private static let rules: [[Int]] = [
        [0, 1, 4, 5, 6, 7, 9, 11, 14, 15, 16, 17, 18, 21, 22] + shared,
        [0, 1, 2, 4, 5, 6, 7, 9, 11, 14, 15, 16, 17, 18, 19, 20, 21, 22, 24] + shared,
        [0, 1, 4, 5, 6, 7, 9, 11, 14, 15, 16, 17, 18, 21, 22, 25] + shared,
        [0, 1, 3, 4, 5, 6, 7, 9, 11, 14, 15, 16, 17, 18, 21, 22, 23] + shared,
        [0, 1, 4, 5, 6, 7, 9, 11, 14, 15, 16, 17, 18, 21, 22, 24, 25] + shared,
        [28, 29],
        [8],
        [10],
        [12, 13],
    ]
}
