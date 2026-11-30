// The quadrant chart lexer: internal. Port changes line by line to QuadrantLexer.kt.
//
// After Mermaid 12.2.0's quadrant.jison (diagrams/quadrant-chart/parser/, MIT, Copyright (c) 2014 -
// 2022 Knut Sveidqvist) as its compiled lexer has the rules (first match wins, case-insensitive, with
// its states for titles, accessibility values, strings, classes and points), ported from
// obsidianmd/pele@3a2f075's hand-written lexer (src/diagrams/quadrant/lexer.ts, MIT, Copyright (c)
// 2026 kepano). See THIRD_PARTY_NOTICES.md. merfolk's changes: the `[^\}]%%[^\n]*` comment rule, which
// Pele leaves out, and token ends for ranges.
//
// It reads the entity-encoded text (Mermaid's encodeEntities: `#amp;` is `ﬂ°amp¶ß`, so it is text,
// not `#`, a word and `;`).

enum QuadrantTok {
    static let end = 0 // Jison's $end
    static let error = 1 // no rule matches: Mermaid's lexical error
    static let newline = 2
    static let title = 3
    static let titleValue = 4
    static let accTitle = 5
    static let accTitleValue = 6
    static let accDescr = 7
    static let accDescrValue = 8
    static let accDescrMultilineValue = 9
    static let xAxis = 10
    static let yAxis = 11
    static let delimiter = 12
    static let quadrant1 = 13
    static let quadrant2 = 14
    static let quadrant3 = 15
    static let quadrant4 = 16
    static let classDef = 17
    static let mdStr = 18
    static let str = 19
    static let className = 20
    static let pointStart = 21
    static let pointX = 22
    static let pointY = 23
    static let quadrant = 24
    static let alpha = 25
    static let unicodeText = 26
    static let colon = 27
    static let plus = 28
    static let comma = 29
    static let equals = 30
    static let mult = 31
    static let brkt = 32
    static let underscore = 33
    static let dot = 34
    static let amp = 35
    static let minus = 36
    static let num = 37
    static let space = 38
    static let semi = 39
    static let punctuation = 40
    static let eof = 41

    /// quadrant.jison's `alphaNumToken`: what may start a text.
    static func isWord(_ t: Int) -> Bool {
        t == punctuation || t == amp || t == num || t == alpha || t == comma || t == plus || t == equals || t == mult || t == dot
            || t == brkt || t == underscore || t == unicodeText
    }

    /// `idStringToken`, what a class name is made of.
    static func isId(_ t: Int) -> Bool {
        t == alpha || t == num || t == minus || t == comma || t == colon || t == amp || t == brkt || t == mult || t == unicodeText
    }

    /// `styleComponent`.
    static func isStyle(_ t: Int) -> Bool { t == alpha || t == num || t == colon || t == space || t == brkt || t == minus }

    /// `eol`.
    static func isEol(_ t: Int) -> Bool { t == newline || t == semi || t == eof }
}

/// The tokens of one source. `endState` is the lexer's state when it stopped: at the end of the input
/// (`QuadrantLexer.initial` unless the input ended inside a string, a Markdown string, a description or
/// the like, whose last value then runs to the end), or at a lexical error.
struct QuadrantTokens {
    let types: [Int]
    let starts: [Int]
    let ends: [Int]
    let endState: Int
    var size: Int { types.count }
}

final class QuadrantLexer {
    private let t: [UInt16]
    private let n: Int
    private var types: [Int] = []
    private var starts: [Int] = []
    private var ends: [Int] = []
    private var stack: [Int] = []
    private var state = QuadrantLexer.initial
    private var p = 0

    // The last run scanned of each kind, so that a long run is not scanned again from each of its characters.
    private var spaceFrom = 0
    private var spaceTo = 0
    private var dashFrom = 0
    private var dashTo = 0
    private var wsFrom = 0
    private var wsTo = 0
    private var gapFrom = 0
    private var gapTo = 0

    init(_ t: [UInt16]) {
        self.t = t
        self.n = t.count
    }

    private func emit(_ type: Int, _ s: Int, _ e: Int) {
        types.append(type)
        starts.append(s)
        ends.append(e)
        p = e
    }

    private func push(_ s: Int) {
        stack.append(state)
        state = s
    }

    private func pop() {
        if let s = stack.popLast() { state = s }
    }

    private func at(_ q: Int) -> UInt16 { q >= 0 && q < n ? t[q] : 0 }

    private func lineEnd(_ q: Int) -> Int {
        var e = q
        while e < n && t[e] != ch("\n") { e += 1 }
        return e
    }

    private func spaces(_ q: Int) -> Int {
        var e = q
        while e < n && t[e] == ch(" ") { e += 1 }
        return e
    }

    private func run(_ q: Int) -> Int {
        var e = q
        while e < n && CharClasses.isJsSpace(t[e]) { e += 1 }
        return e
    }

    /// `word` (lower-case ASCII) at `q`, any case.
    private func word(_ q: Int, _ word: String) -> Bool {
        let w = Array(word.utf16)
        if q < 0 || q + w.count > n { return false }
        for k in 0..<w.count {
            let c = t[q + k]
            if c != w[k] && !(c >= ch("A") && c <= ch("Z") && c + 32 == w[k]) { return false }
        }
        return true
    }

    private func isLetter(_ c: UInt16) -> Bool { (c >= ch("a") && c <= ch("z")) || (c >= ch("A") && c <= ch("Z")) }

    /// Mermaid's `(1)|(0(.\d+)?)`, where the dot is any character within a line: the end, or -1.
    private func coordinate(_ q: Int) -> Int {
        if q >= n { return -1 }
        let c = t[q]
        if c == ch("1") { return q + 1 }
        if c != ch("0") { return -1 }
        var e = q + 1
        if e + 1 < n && !CharClasses.isDotLineEnd(t[e]) && CharClasses.isDigit(t[e + 1]) {
            e += 2
            while e < n && CharClasses.isDigit(t[e]) { e += 1 }
        }
        return e
    }

    func tokenize() -> QuadrantTokens {
        lexing: while p < n {
            let c = t[p]
            let next = at(p + 1)
            switch state {
            case QuadrantLexer.titleState, QuadrantLexer.accTitleState, QuadrantLexer.accDescrState:
                emit(QuadrantLexer.atEnd[state], p, lineEnd(p))
                pop()
                continue lexing
            case QuadrantLexer.accDescrMultiline:
                if c == ch("}") {
                    p += 1
                    pop()
                } else {
                    var e = p
                    while e < n && t[e] != ch("}") { e += 1 }
                    emit(QuadrantTok.accDescrMultilineValue, p, e)
                }
                continue lexing
            case QuadrantLexer.string:
                if c == ch("\"") {
                    p += 1
                    pop()
                } else {
                    var e = p
                    while e < n && t[e] != ch("\"") { e += 1 }
                    emit(QuadrantTok.str, p, e)
                }
                continue lexing
            case QuadrantLexer.mdString:
                if c == ch("`") && next == ch("\"") {
                    p += 2
                    pop()
                    continue lexing
                }
                if c != ch("`") && c != ch("\"") {
                    var e = p + 1
                    while e < n && t[e] != ch("`") && t[e] != ch("\"") { e += 1 }
                    emit(QuadrantTok.mdStr, p, e)
                    continue lexing
                }
                break lexing
            case QuadrantLexer.classNameState:
                if CharClasses.isWord(c) {
                    var e = p + 1
                    while e < n && CharClasses.isWord(t[e]) { e += 1 }
                    emit(QuadrantTok.className, p, e)
                    pop()
                    continue lexing
                }
                break lexing
            case QuadrantLexer.pointStartState:
                let e = coordinate(p)
                if e != -1 {
                    emit(QuadrantTok.pointX, p, e)
                    push(QuadrantLexer.pointXState)
                    continue lexing
                }
                let k = run(p)
                if at(k) == ch("]") {
                    p = spaces(k + 1)
                    pop()
                    continue lexing
                }
                break lexing
            case QuadrantLexer.pointXState:
                let k = run(p)
                if at(k) == ch(",") {
                    p = run(k + 1)
                    state = QuadrantLexer.pointYState
                    continue lexing
                }
                break lexing
            case QuadrantLexer.pointYState:
                let e = coordinate(p)
                if e != -1 {
                    emit(QuadrantTok.pointY, p, e)
                    pop()
                    continue lexing
                }
                break lexing
            default:
                break
            }

            // INITIAL. `%%(?!\{)[^\n]*` and `%%[^\n]*`, then `[^\}]%%[^\n]*`.
            if c == ch("%") && next == ch("%") {
                p = lineEnd(p + 2)
                continue
            }
            if c != ch("}") && next == ch("%") && at(p + 2) == ch("%") {
                p = lineEnd(p + 3)
                continue
            }
            if c == ch("\n") || c == ch("\r") {
                var e = p + 1
                while e < n && (t[e] == ch("\n") || t[e] == ch("\r")) { e += 1 }
                emit(QuadrantTok.newline, p, e)
                continue
            }
            if word(p, "title") && !CharClasses.isWord(at(p + 5)) {
                emit(QuadrantTok.title, p, p + 5)
                push(QuadrantLexer.titleState)
                continue
            }
            if word(p, "acc") {
                let descr = word(p + 3, "descr")
                if descr || word(p + 3, "title") {
                    let k = run(p + 8)
                    let d = at(k)
                    if d == ch(":") {
                        emit(descr ? QuadrantTok.accDescr : QuadrantTok.accTitle, p, run(k + 1))
                        push(descr ? QuadrantLexer.accDescrState : QuadrantLexer.accTitleState)
                        continue
                    }
                    if d == ch("{") && descr {
                        p = run(k + 1)
                        push(QuadrantLexer.accDescrMultiline)
                        continue
                    }
                }
            }

            // Axis, quadrant and chart keywords and the axis arrow take the spaces around them.
            var j = p
            if c == ch(" ") {
                if p < spaceFrom || p >= spaceTo {
                    spaceFrom = p
                    spaceTo = spaces(p)
                }
                j = spaceTo
            }
            let d = at(j)
            var type = 0
            var end = 0
            if word(j, "x-axis") {
                type = QuadrantTok.xAxis
                end = j + 6
            } else if word(j, "y-axis") {
                type = QuadrantTok.yAxis
                end = j + 6
            } else if d == ch("-") {
                if j < dashFrom || j >= dashTo {
                    dashFrom = j
                    dashTo = j
                    while dashTo < n && t[dashTo] == ch("-") { dashTo += 1 }
                }
                if dashTo - j >= 2 && at(dashTo) == ch(">") {
                    type = QuadrantTok.delimiter
                    end = dashTo + 1
                }
            } else if word(j, "quadrant") {
                let q = at(j + 9)
                if at(j + 8) == ch("-") && q >= ch("1") && q <= ch("4") {
                    type = QuadrantTok.quadrant1 + Int(q - ch("1"))
                    end = j + 10
                } else if word(j + 8, "chart") {
                    type = QuadrantTok.quadrant
                    end = j + 13
                }
            }
            if type != 0 {
                emit(type, p, spaces(end))
                continue
            }

            if word(p, "classdef") && !CharClasses.isWord(at(p + 8)) {
                emit(QuadrantTok.classDef, p, p + 8)
                continue
            }
            if c == ch("\"") {
                if next == ch("`") {
                    p += 2
                    push(QuadrantLexer.mdString)
                } else {
                    p += 1
                    push(QuadrantLexer.string)
                }
                continue
            }
            if c == ch(":") && next == ch(":") && at(p + 2) == ch(":") {
                p += 3
                push(QuadrantLexer.classNameState)
                continue
            }
            // A point's `: [`, with any white space before, between and after, line breaks included.
            if c == ch(":") || CharClasses.isJsSpace(c) {
                var k = p
                if c != ch(":") {
                    if p < wsFrom || p >= wsTo {
                        wsFrom = p
                        wsTo = run(p)
                    }
                    k = wsTo
                }
                if at(k) == ch(":") {
                    if k + 1 < gapFrom || k + 1 >= gapTo {
                        gapFrom = k + 1
                        gapTo = run(k + 1)
                    }
                    if at(gapTo) == ch("[") {
                        emit(QuadrantTok.pointStart, p, run(gapTo + 1))
                        push(QuadrantLexer.pointStartState)
                        continue
                    }
                }
            }

            if isLetter(c) {
                var e = p + 1
                while e < n && isLetter(t[e]) { e += 1 }
                emit(QuadrantTok.alpha, p, e)
                continue
            }
            if c >= 128 {
                var e = p + 1
                while e < n && t[e] >= 128 { e += 1 }
                emit(QuadrantTok.unicodeText, p, e)
                continue
            }
            if CharClasses.isDigit(c) {
                var e = p + 1
                while e < n && CharClasses.isDigit(t[e]) { e += 1 }
                emit(QuadrantTok.num, p, e)
                continue
            }
            let one = single(c)
            if one != 0 {
                emit(one, p, p + 1)
                continue
            }
            break
        }

        if p < n {
            emit(QuadrantTok.error, p, p)
            return QuadrantTokens(types: types, starts: starts, ends: ends, endState: state)
        }
        // Jison tries the rules of the current state once more against the empty rest of the input.
        if state < QuadrantLexer.atEnd.count {
            emit(QuadrantLexer.atEnd[state], n, n)
        }
        emit(QuadrantTok.end, n, n)
        return QuadrantTokens(types: types, starts: starts, ends: ends, endState: state)
    }

    private func single(_ c: UInt16) -> Int {
        switch c {
        case ch(":"): return QuadrantTok.colon
        case ch("+"): return QuadrantTok.plus
        case ch(","): return QuadrantTok.comma
        case ch("="): return QuadrantTok.equals
        case ch("*"): return QuadrantTok.mult
        case ch("#"): return QuadrantTok.brkt
        case ch("_"): return QuadrantTok.underscore
        case ch("."): return QuadrantTok.dot
        case ch("&"): return QuadrantTok.amp
        case ch("-"): return QuadrantTok.minus
        case ch(" "), ch("\t"), 0x0B, 0x0C: return QuadrantTok.space
        case ch(";"): return QuadrantTok.semi
        case ch("!"), ch("$"), ch("%"), ch("'"), ch("`"), ch("?"), ch("\\"), ch("/"): return QuadrantTok.punctuation
        default: return 0
        }
    }

    static let initial = 0
    private static let titleState = 1
    private static let accTitleState = 2
    private static let accDescrState = 3
    static let accDescrMultiline = 4
    static let string = 5
    static let mdString = 6
    private static let classNameState = 7
    private static let pointStartState = 8
    private static let pointXState = 9
    private static let pointYState = 10

    /// The token each state gives for the empty rest of the input, where it gives one.
    private static let atEnd = [
        QuadrantTok.eof, QuadrantTok.titleValue, QuadrantTok.accTitleValue, QuadrantTok.accDescrValue, QuadrantTok.accDescrMultilineValue,
        QuadrantTok.str,
    ]
}
