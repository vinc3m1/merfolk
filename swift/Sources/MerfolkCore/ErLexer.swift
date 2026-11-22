// The entity relationship diagram lexer: internal. Port changes line by line to ErLexer.kt.
//
// Ported from obsidianmd/pele@3a2f075 (1.13.0), src/diagrams/er/lexer.ts and tokens.ts, which
// reproduce Mermaid 12.2.0's erDiagram.jison lexer (its rules in order, first match wins, the whole
// grammar case-insensitive, Jison's `\b` after keyword literals) in linear time. Copyright (c) 2026
// kepano. MIT License; the full notice is in THIRD_PARTY_NOTICES.md. merfolk's changes: the lexer
// reads Mermaid's entity-encoded text (below), keeps going after a character the `style` state has no
// rule for (so lenient mode can skip the statement), and gives every token its offsets in the cleaned
// text as well as its text.
//
// Mermaid's encodeEntities turns `#name;` into `ﬂ°name¶ß` (`ﬂ°°` for a number) before lexing, so an
// entity code is name text (non-ASCII), not a `#` and a `;`. The lexer runs on that encoded text and
// maps every token back to the cleaned text, whose `#name;` the token's text then holds (as the
// oracle's database does after it turns the placeholders back).

/// Token types: erDiagram.jison's token names.
enum ErTok {
    static let end = 0 // after the last token ($end)
    static let error = 1 // a character the style state has no rule for: Jison's lexical error
    static let erDiagram = 2
    static let eof = 3 // the INITIAL state's `<<EOF>>` token
    static let newline = 4
    static let colon = 5
    static let styleSeparator = 6
    static let blockStart = 7
    static let blockStop = 8
    static let sqs = 9
    static let sqe = 10
    static let accTitle = 11
    static let accTitleValue = 12
    static let accDescr = 13
    static let accDescrValue = 14
    static let accDescrMultilineValue = 15
    static let endKw = 16
    static let subgraph = 17
    static let directionTb = 18
    static let directionBt = 19
    static let directionRl = 20
    static let directionLr = 21
    static let classDef = 22
    static let unicodeText = 23
    static let styleText = 24
    static let comma = 25
    static let classKw = 26
    static let style = 27
    static let semi = 28
    static let num = 29
    static let brkt = 30
    static let entityName = 31
    static let decimalNum = 32
    static let entityOne = 33
    static let attributeWord = 34
    static let attributeKey = 35
    static let comment = 36
    static let zeroOrOne = 37
    static let zeroOrMore = 38
    static let oneOrMore = 39
    static let onlyOne = 40
    static let mdParent = 41
    static let nonIdentifying = 42
    static let identifying = 43
    static let word = 44

    /// A character no rule names: the grammar reads it only as `?` and `,` inside a block.
    static let char = 45

    /// An entity name token: ENTITY_NAME, UNICODE_TEXT, NUM, DECIMAL_NUM, ENTITY_ONE.
    static func isName(_ t: Int) -> Bool { t == unicodeText || t == entityName || t == num || t == decimalNum || t == entityOne }

    /// A cardinality token.
    static func isCardinality(_ t: Int) -> Bool { t == zeroOrOne || t == zeroOrMore || t == oneOrMore || t == onlyOne || t == mdParent }
}

/// The tokens of one source: `types`, and for each its `starts` and `ends` in the cleaned text
/// (`ParseContext.text`), whose `[start, end)` is the token's text. The last token is `ErTok.end`.
struct ErTokens {
    let types: [Int]
    let starts: [Int]
    let ends: [Int]
    let size: Int
}

final class ErLexer {
    private let text: [UInt16]
    // The encoded text, the same in ASCII lower case (for the keywords, which ignore case), and for
    // each of its units the cleaned text's index of the unit it came from.
    private let enc: [UInt16]
    private let low: [UInt16]
    private let origin: [Int]
    private let directions: DirectionRules

    private var types: [Int] = []
    private var starts: [Int] = []
    private var ends: [Int] = []
    private var count = 0

    private var state = ErLexer.initialState
    private var p = 0

    // Caches that keep the generic type rule linear (Pele's).
    private var tildeNext = -2
    private var tildeLine = -1
    private var tildeLast = -1
    private var wsNext = -1

    /// An index was out of range: a bug, reported as MF9001.
    private(set) var fault = false

    init(_ text: [UInt16]) {
        self.text = text
        var b: [UInt16] = []
        b.reserveCapacity(text.count + 16)
        var o: [Int] = []
        o.reserveCapacity(text.count + 16)
        var i = 0
        while i < text.count {
            let e = ErLexer.entityEnd(text, i)
            if e > 0 {
                // `#\w+;` becomes `ﬂ°` (or `ﬂ°°` for digits only), the name, and `¶ß`.
                var digits = true
                var k = i + 1
                while k < e - 1 {
                    if !CharClasses.isDigit(text[k]) { digits = false }
                    k += 1
                }
                let head: [UInt16] = digits ? [0xFB02, 0x00B0, 0x00B0] : [0xFB02, 0x00B0]
                for h in head {
                    o.append(i)
                    b.append(h)
                }
                k = i + 1
                while k < e - 1 {
                    o.append(k)
                    b.append(text[k])
                    k += 1
                }
                o.append(e - 1)
                b.append(0x00B6)
                o.append(e - 1)
                b.append(0x00DF)
                i = e
                continue
            }
            o.append(i)
            b.append(text[i])
            i += 1
        }
        enc = b
        origin = o
        var l: [UInt16] = []
        l.reserveCapacity(b.count)
        for c in b { l.append(ErLexer.asciiLower(c)) }
        low = l
        directions = DirectionRules(l, ErLexer.lowerDirections)
    }

    /// `#\w+;` at `i` in the cleaned text: its end, or -1.
    private static func entityEnd(_ text: [UInt16], _ i: Int) -> Int {
        if text[i] != ch("#") { return -1 }
        var k = i + 1
        while k < text.count && CharClasses.isWord(text[k]) { k += 1 }
        if k == i + 1 || k >= text.count || text[k] != ch(";") { return -1 }
        return k + 1
    }

    /// The tokens.
    func tokenize() -> ErTokens {
        let n = enc.count
        while p < n {
            let c = enc[p]
            switch state {
            case ErLexer.initialState:
                initial(c)
            case ErLexer.blockState:
                block(c)
            case ErLexer.blockBqState:
                if c == ch("`") {
                    state = ErLexer.blockState
                    p += 1
                } else {
                    var e = p
                    while e < n && enc[e] != ch("`") { e += 1 }
                    emit(ErTok.attributeWord, p, e)
                }
            case ErLexer.accTitleState, ErLexer.accDescrState:
                var e = p
                while e < n && enc[e] != ch("\n") { e += 1 }
                emit(state == ErLexer.accTitleState ? ErTok.accTitleValue : ErTok.accDescrValue, p, e)
                state = ErLexer.initialState
            case ErLexer.accDescrMultilineState:
                if c == ch("}") {
                    state = ErLexer.initialState
                    p += 1
                } else {
                    var e = p
                    while e < n && enc[e] != ch("}") { e += 1 }
                    emit(ErTok.accDescrMultilineValue, p, e)
                }
            default:
                style(c)
            }
        }
        // At the end of the input Jison's INITIAL state yields EOF, the title and description states
        // an empty value, and the block and style states nothing.
        let last: Int
        switch state {
        case ErLexer.initialState: last = ErTok.eof
        case ErLexer.accTitleState: last = ErTok.accTitleValue
        case ErLexer.accDescrState: last = ErTok.accDescrValue
        case ErLexer.accDescrMultilineState: last = ErTok.accDescrMultilineValue
        default: last = -1
        }
        if last >= 0 { emit(last, n, n) }
        emit(ErTok.end, n, n)
        return ErTokens(types: types, starts: starts, ends: ends, size: count)
    }

    private func emit(_ type: Int, _ s: Int, _ e: Int) {
        types.append(type)
        // Back to the cleaned text: a unit's own index at the start, one past the last unit's at the end.
        let start = s >= enc.count ? text.count : origin.checked(s, or: 0, fault: &fault)
        starts.append(start)
        ends.append(e <= s ? start : origin.checked(e - 1, or: 0, fault: &fault) + 1)
        count += 1
        p = e
    }

    private func at(_ q: Int) -> UInt16 { q >= 0 && q < enc.count ? enc[q] : 0 }

    private func isSpaceAt(_ q: Int) -> Bool { q >= 0 && q < enc.count && CharClasses.isJsSpace(enc[q]) }

    private func isWordAt(_ q: Int) -> Bool { q >= 0 && q < enc.count && CharClasses.isWord(enc[q]) }

    /// A lower-case keyword at `p`, ignoring case.
    private func kw(_ word: String) -> Bool { MermaidSource.startsWith(low, word, p) }

    /// `kw`, then `\b`.
    private func kwb(_ word: String) -> Bool { kw(word) && !isWordAt(p + word.utf16.count) }

    /// `<word>\s*<punct>\s*` at `p` (the accessibility rules): the index after it, or -1.
    private func keywordAnd(_ word: String, _ punct: UInt16) -> Int {
        if !kw(word) { return -1 }
        var q = p + word.utf16.count
        while isSpaceAt(q) { q += 1 }
        if at(q) != punct { return -1 }
        q += 1
        while isSpaceAt(q) { q += 1 }
        return q
    }

    private func initial(_ c: UInt16) {
        if c == ch("a") || c == ch("A") {
            var e = keywordAnd("acctitle", ch(":"))
            if e >= 0 {
                emit(ErTok.accTitle, p, e)
                state = ErLexer.accTitleState
                return
            }
            e = keywordAnd("accdescr", ch(":"))
            if e >= 0 {
                emit(ErTok.accDescr, p, e)
                state = ErLexer.accDescrState
                return
            }
            e = keywordAnd("accdescr", ch("{"))
            if e >= 0 {
                state = ErLexer.accDescrMultilineState
                p = e
                return
            }
        }
        // `.*direction\s+(TB|BT|RL|LR)[^\n]*`, tried before everything else in this state.
        let d = directions.match(p)
        if d >= 0 {
            emit(ErTok.directionTb + directions.rule, p, d)
            return
        }
        switch c {
        case ch(" "), ch("\t"), ch("\r"):
            var e = p + 1
            while e < enc.count && (enc[e] == ch(" ") || enc[e] == ch("\t") || enc[e] == ch("\r")) { e += 1 }
            p = e
            return
        case ch("\n"):
            var e = p + 1
            while e < enc.count && enc[e] == ch("\n") { e += 1 }
            emit(ErTok.newline, p, e)
            return
        case ch("\""):
            quoted()
            return
        case ch("{"):
            state = ErLexer.blockState
            emit(ErTok.blockStart, p, p + 1)
            return
        case ch("#"):
            emit(ErTok.brkt, p, p + 1)
            return
        case ch(","):
            emit(ErTok.comma, p, p + 1)
            return
        case ch(":"):
            if at(p + 1) == ch(":") && at(p + 2) == ch(":") { emit(ErTok.styleSeparator, p, p + 3) } else { emit(ErTok.colon, p, p + 1) }
            return
        case ch("["):
            emit(ErTok.sqs, p, p + 1)
            return
        case ch("]"):
            emit(ErTok.sqe, p, p + 1)
            return
        default:
            break
        }
        if CharClasses.isDigit(c) {
            number(c)
            return
        }
        if keyword(ErLexer.asciiLower(c)) { return }
        if ErLexer.isText(c) {
            var e = p + 1
            while e < enc.count && ErLexer.isText(enc[e]) { e += 1 }
            emit(ErTok.unicodeText, p, e)
            return
        }
        emit(ErTok.char, p, p + 1)
    }

    /// `\"[^"%\r\n\v\b\\]+\"` is an entity name; else `\"[^"]*\"` a word; else the quote alone.
    private func quoted() {
        var e = p + 1
        while e < enc.count && enc[e] != ch("\"") { e += 1 }
        if e >= enc.count {
            emit(ErTok.char, p, p + 1)
            return
        }
        var name = e > p + 1
        var q = p + 1
        while name && q < e {
            let c = enc[q]
            if c == ch("%") || c == ch("\\") || c == ch("\r") || c == ch("\n") || c == 0x0B || c == 0x08 { name = false }
            q += 1
        }
        emit(name ? ErTok.entityName : ErTok.word, p, e + 1)
    }

    private func digitsEnd(_ from: Int) -> Int {
        var q = from
        while q < enc.count && CharClasses.isDigit(enc[q]) { q += 1 }
        return q
    }

    private func number(_ c: UInt16) {
        let d = at(p + 1)
        if d == ch("+") && (c == ch("1") || c == ch("0")) {
            emit(c == ch("1") ? ErTok.oneOrMore : ErTok.zeroOrMore, p, p + 2)
            return
        }
        let q = digitsEnd(p + 1)
        if at(q) == ch(".") && CharClasses.isDigit(at(q + 1)) {
            emit(ErTok.decimalNum, p, digitsEnd(q + 2))
            return
        }
        if c == ch("1") {
            if isSpaceAt(p + 1) {
                var r = p + 2
                while isSpaceAt(r) { r += 1 }
                let f = at(r)
                if isWordAt(r) || f == ch("\"") || f == ch("'") {
                    emit(ErTok.onlyOne, p, p + 1)
                    return
                }
            } else if d == ch("-") || d == ch(".") {
                let f = at(p + 2)
                if f == ch("-") || f == ch(".") {
                    emit(ErTok.onlyOne, p, p + 1)
                    return
                }
            }
            if !isWordAt(p + 1) {
                emit(ErTok.entityOne, p, p + 1)
                return
            }
        }
        emit(ErTok.num, p, q)
    }

    /// The keyword and symbol rules that start with `lc` (lower case); false when none matches.
    private func keyword(_ lc: UInt16) -> Bool {
        let d = at(p + 1)
        switch lc {
        case ch("e"):
            if kwb("erdiagram") {
                emit(ErTok.erDiagram, p, p + 9)
            } else if kwb("end") {
                var e = p + 3
                while isSpaceAt(e) { e += 1 }
                emit(ErTok.endKw, p, e)
            } else {
                return false
            }
            return true
        case ch("s"):
            if kwb("style") {
                emit(ErTok.style, p, p + 5)
                state = ErLexer.styleState
            } else if kwb("subgraph") {
                emit(ErTok.subgraph, p, p + 8)
            } else {
                return false
            }
            return true
        case ch("c"):
            if kwb("classdef") {
                emit(ErTok.classDef, p, p + 8)
                state = ErLexer.styleState
            } else if kwb("class") {
                emit(ErTok.classKw, p, p + 5)
            } else {
                return false
            }
            return true
        case ch("o"):
            if kwb("one or zero") {
                emit(ErTok.zeroOrOne, p, p + 11)
            } else if kwb("one or more") || kwb("one or many") {
                emit(ErTok.oneOrMore, p, p + 11)
            } else if kwb("one") {
                emit(ErTok.onlyOne, p, p + 3)
            } else if kwb("only one") {
                emit(ErTok.onlyOne, p, p + 8)
            } else if d == ch("|") {
                emit(ErTok.zeroOrOne, p, p + 2)
            } else if d == ch("{") {
                emit(ErTok.zeroOrMore, p, p + 2)
            } else if kwb("optionally to") {
                emit(ErTok.nonIdentifying, p, p + 13)
            } else {
                return false
            }
            return true
        case ch("z"):
            if kwb("zero or one") {
                emit(ErTok.zeroOrOne, p, p + 11)
            } else if kwb("zero or more") || kwb("zero or many") {
                emit(ErTok.zeroOrMore, p, p + 12)
            } else {
                return false
            }
            return true
        case ch("m"):
            if kw("many(0)") {
                emit(ErTok.zeroOrMore, p, p + 7)
            } else if kw("many(1)") {
                emit(ErTok.oneOrMore, p, p + 7)
            } else if kwb("many") {
                emit(ErTok.zeroOrMore, p, p + 4)
            } else {
                return false
            }
            return true
        case ch("t"):
            if !kwb("to") { return false }
            emit(ErTok.identifying, p, p + 2)
            return true
        case ch("u"):
            if d != ch(".") && d != ch("-") && d != ch("|") { return false }
            emit(ErTok.mdParent, p, p + 1)
            return true
        case ch("|"):
            if ErLexer.asciiLower(d) == ch("o") && !isWordAt(p + 2) {
                emit(ErTok.zeroOrOne, p, p + 2)
            } else if d == ch("|") {
                emit(ErTok.onlyOne, p, p + 2)
            } else if d == ch("{") {
                emit(ErTok.oneOrMore, p, p + 2)
            } else {
                return false
            }
            return true
        case ch("}"):
            if ErLexer.asciiLower(d) == ch("o") && !isWordAt(p + 2) {
                emit(ErTok.zeroOrMore, p, p + 2)
            } else if d == ch("|") {
                emit(ErTok.oneOrMore, p, p + 2)
            } else {
                return false
            }
            return true
        case ch("."):
            if d != ch(".") && d != ch("-") { return false }
            emit(ErTok.nonIdentifying, p, p + 2)
            return true
        case ch("-"):
            if d == ch("-") {
                emit(ErTok.identifying, p, p + 2)
            } else if d == ch(".") {
                emit(ErTok.nonIdentifying, p, p + 2)
            } else {
                return false
            }
            return true
        default:
            return false
        }
    }

    private func block(_ c: UInt16) {
        if CharClasses.isJsSpace(c) {
            p += 1
            while isSpaceAt(p) { p += 1 }
            return
        }
        let lc = ErLexer.asciiLower(c)
        if (lc == ch("p") || lc == ch("f") || lc == ch("u")) && ErLexer.asciiLower(at(p + 1)) == ch("k") && !isWordAt(p + 2) {
            emit(ErTok.attributeKey, p, p + 2)
            return
        }
        if generic() { return }
        if ErLexer.isAttribute(c, true) {
            var e = p + 1
            while e < enc.count && ErLexer.isAttribute(enc[e], false) { e += 1 }
            emit(ErTok.attributeWord, p, e)
            return
        }
        if c == ch("`") {
            state = ErLexer.blockBqState
            p += 1
            return
        }
        if c == ch("\"") {
            var e = p + 1
            while e < enc.count && enc[e] != ch("\"") { e += 1 }
            if e < enc.count {
                emit(ErTok.comment, p, e + 1)
                return
            }
        } else if c == ch("}") {
            state = ErLexer.initialState
            emit(ErTok.blockStop, p, p + 1)
            return
        }
        emit(ErTok.char, p, p + 1)
    }

    /// Mermaid's generic type rule, `([^\s]*)[~].*[~]([^\s]*)`: a run of non-space characters holding a
    /// `~`, through the last `~` on the line and the non-space characters after it.
    private func generic() -> Bool {
        let n = enc.count
        if tildeNext == -1 { return false }
        if tildeNext < p {
            var q = p
            while q < n && enc[q] != ch("~") { q += 1 }
            tildeNext = q < n ? q : -1
            if tildeNext == -1 { return false }
        }
        if wsNext < p {
            var q = p
            while q < n && !CharClasses.isJsSpace(enc[q]) { q += 1 }
            wsNext = q
        }
        if tildeNext >= wsNext { return false }
        if tildeLine < p {
            var q = p
            while q < n && !CharClasses.isDotLineEnd(enc[q]) { q += 1 }
            tildeLine = q
            // The first `~` is on this line (it is in the run of non-space characters at p).
            var last = -1
            var k = tildeLine - 1
            while k > tildeNext {
                if enc.checked(k, or: 0, fault: &fault) == ch("~") {
                    last = k
                    break
                }
                k -= 1
            }
            tildeLast = last
        }
        if tildeLast <= tildeNext { return false }
        var e = tildeLast + 1
        while e < n && !CharClasses.isJsSpace(enc[e]) { e += 1 }
        emit(ErTok.attributeWord, p, e)
        return true
    }

    private func style(_ c: UInt16) {
        if c == ch("\n") {
            var e = p + 1
            while e < enc.count && enc[e] == ch("\n") { e += 1 }
            state = ErLexer.initialState
            emit(ErTok.newline, p, e)
        } else if CharClasses.isJsSpace(c) {
            // `\s+` comes after `[\n]+`: white space before a line break takes the break with it.
            p += 1
            while isSpaceAt(p) { p += 1 }
        } else if c == ch(":") {
            emit(ErTok.colon, p, p + 1)
        } else if c == ch(",") {
            emit(ErTok.comma, p, p + 1)
        } else if c == ch("#") {
            emit(ErTok.brkt, p, p + 1)
        } else if c == ch(";") {
            emit(ErTok.semi, p, p + 1)
        } else if ErLexer.isStyleText(c) {
            var e = p + 1
            while e < enc.count && ErLexer.isStyleText(enc[e]) { e += 1 }
            emit(ErTok.styleText, p, e)
        } else {
            // No rule matches: Jison throws. merfolk goes on, for lenient mode.
            emit(ErTok.error, p, p + 1)
        }
    }

    private static let initialState = 0
    private static let blockState = 1
    private static let blockBqState = 2
    private static let accTitleState = 3
    private static let accDescrState = 4
    private static let accDescrMultilineState = 5
    private static let styleState = 6

    private static let lowerDirections = ["tb", "bt", "rl", "lr"]

    static func asciiLower(_ c: UInt16) -> UInt16 { c >= ch("A") && c <= ch("Z") ? c + 32 : c }

    /// `([^\x00-\x7F]|\w|\-|\*|\.)`: UNICODE_TEXT.
    static func isText(_ c: UInt16) -> Bool { c >= 128 || CharClasses.isWord(c) || c == ch("-") || c == ch("*") || c == ch(".") }

    /// `([^\x00-\x7F]|\w|\-|\*)`: STYLE_TEXT.
    static func isStyleText(_ c: UInt16) -> Bool { c >= 128 || CharClasses.isWord(c) || c == ch("-") || c == ch("*") }

    /// The attribute word rule: `[\*A-Za-z_À-￿]` to start, `[A-Za-z0-9\-\_\[\]\(\)\.,À-￿\*]`
    /// after. The rule ignores case, which lets the micro sign (U+00B5, upper case U+039C) in.
    static func isAttribute(_ c: UInt16, _ first: Bool) -> Bool {
        if c >= 0xC0 || c == 0xB5 { return true }
        if c >= 128 { return false }
        if (c >= ch("a") && c <= ch("z")) || (c >= ch("A") && c <= ch("Z")) || c == ch("_") || c == ch("*") { return true }
        if first { return false }
        return (c >= ch("0") && c <= ch("9")) || c == ch("-") || c == ch("[") || c == ch("]") || c == ch("(") || c == ch(")")
            || c == ch(".") || c == ch(",")
    }
}
