// The state diagram lexer: internal. A port of the lexer in Mermaid 12.2.0's stateDiagram.jison
// (packages/mermaid/src/diagrams/state/parser/stateDiagram.jison, MIT, Copyright (c) 2014-2022 Knut
// Sveidqvist), rule by rule and start condition by start condition, as jison compiles it: every rule
// is case-insensitive, the rules of the current condition are tried in order and the first that
// matches wins (not the longest), and a rule whose action returns nothing skips its text. The rule
// numbers in the comments are the compiled lexer's. Port changes line by line to StateLexer.kt.
//
// The text is Mermaid's after preprocessing (`MermaidSource.text`). One step of that preprocessing is
// not done to the text but here: Mermaid's encodeEntities turns `#name;` and `#123;` into placeholders
// before lexing, so the `#` and `;` of an entity code are neither a comment's `#` nor a `;` that ends
// a description; `entity` marks them. A token's text is the source's, which is what the oracle's
// projection gives back for the placeholders. Every index is checked: one out of range reads as the
// end of the text.

enum StateTok: Hashable {
    case sd, nl, eof, click, href, string, defaultWord
    case directionTB, directionBT, directionRL, directionLR
    case scale, width, accTitle, accTitleValue, accDescr, accDescrValue, accDescrMultilineValue
    case classDef, defaultClassDefId, classDefId, classDefStyleOpts, classWord, classEntityIds, styleClass
    case style, styleIds, styleDefStyleOpts, fork, join, choice, asWord, id, stateDescr, compositState
    case structStart, structStop, note, leftOf, rightOf, noteText, hideEmpty, edgeState, descr, arrow
    case concurrent, styleSeparator, invalid
    /// No rule matched (jison's "Lexical error ... Unrecognized text").
    case unrecognized
    /// Rule 52's action throws: `state a b {`, a composite state's name with a space in it.
    case notOneWord
}

/// One token: `start` to `end` in the text, and its value (jison's `yytext` after the rule's action).
/// `closed` is false for a multi-line `accDescr { … }` value the input ended in.
struct StateToken {
    let type: StateTok
    let start: Int
    let end: Int
    let value: String
    let closed: Bool

    init(_ type: StateTok, _ start: Int, _ end: Int, _ value: String, _ closed: Bool = true) {
        self.type = type
        self.start = start
        self.end = end
        self.value = value
        self.closed = closed
    }
}

final class StateLexer {
    private let text: [UInt16]
    private let n: Int
    private var pos = 0
    private var done = false
    // Every push takes at least one character, so the stack never holds more than the text's length plus one.
    private var stack: [Int]
    private var depth = 1

    /// Where the last `state` keyword (rule 36) and `accDescr {` (rule 20) started: the statements they begin.
    private(set) var stateKeywordAt = -1
    private(set) var accDescrBlockAt = -1

    /// `#` and `;` that belong to an entity code (`#\w+;`), which Mermaid has encoded away before lexing.
    private var entity: [Bool]

    // The direction rules' cache: the line segment last scanned and, per value, the last `direction`
    // in it that is followed by white space and the value, and where that token would end.
    private var segStart = -1
    private var segEnd = -1
    private var lastStart = [Int](repeating: -1, count: 4)
    private var tokenEnd = [Int](repeating: -1, count: 4)
    private var hasDirection = false

    // The caches of the rules that scan ahead on a line without taking what they scan, so a line of
    // many `state` keywords is not scanned again from each (the lexer only moves forward). For each of
    // rules 37 to 42: the position it last scanned from, its line segment's end, and the start of the
    // segment's last match, or -1.
    private var pseudoFrom = [Int](repeating: -1, count: 6)
    private var pseudoEnd = [Int](repeating: 0, count: 6)
    private var pseudoLast = [Int](repeating: 0, count: 6)

    // Rule 52's: the first `{` at or after `braceFrom` on its line (`braceAt`), or none before `braceEnd`.
    private var braceFrom = -1
    private var braceAt = -1
    private var braceEnd = -1

    // Rule 2's: the first `"` at or after `quoteFrom` (`quoteAt`), or -1 for none to the end.
    private var quoteFrom = -1
    private var quoteAt = -1

    init(_ text: [UInt16]) {
        self.text = text
        n = text.count
        stack = [Int](repeating: 0, count: n + 2)
        entity = [Bool](repeating: false, count: n)
        stack[0] = StateLexer.initial
        var i = 0
        while i < n {
            if text[i] == ch("#") {
                var j = i + 1
                while j < n && CharClasses.isWord(text[j]) { j += 1 }
                if j > i + 1 && j < n && text[j] == ch(";") {
                    entity[i] = true
                    entity[j] = true
                    i = j + 1
                    continue
                }
            }
            i += 1
        }
        hasDirection = indexOfIgnoreCase("direction", 0) >= 0
    }

    private func at(_ i: Int) -> UInt16 { i >= 0 && i < n ? text[i] : 0 }

    private func isEntity(_ i: Int) -> Bool { i >= 0 && i < n && entity[i] }

    /// The current start condition.
    var condition: Int { stack[depth - 1] }

    /// The position the next token starts at (after skipped text).
    var position: Int { pos }

    /// The next token. After `.unrecognized`, `.notOneWord` or `.eof`, call `recover` or stop.
    func next() -> StateToken {
        while true {
            if done { return StateToken(.eof, pos, pos, "") }
            if pos >= n { done = true }
            let rules = StateLexer.rules[condition]
            var matched = false
            for rule in rules {
                let end = match(rule, pos)
                if end < 0 { continue }
                matched = true
                if let token = act(rule, pos, end) { return token }
                break
            }
            if !matched {
                if pos >= n { return StateToken(.eof, pos, pos, "") }
                // A whole code point, so a message never holds half a surrogate pair.
                let end = UTF16.isLeadSurrogate(at(pos)) && UTF16.isTrailSurrogate(at(pos + 1)) ? pos + 2 : pos + 1
                return StateToken(.unrecognized, pos, end, slice(pos, end))
            }
        }
    }

    /// Lenient recovery after a bad token: the rest of the line is skipped (to `lineEnd`), every
    /// condition above the innermost `struct` (or INITIAL) is left, and so is every `struct` past the
    /// parser's `structs` open composite states, so the next statement lexes as one.
    func recover(_ lineEnd: Int, _ structs: Int) {
        pos = lineEnd > pos ? lineEnd : pos
        if pos > n { pos = n }
        while depth > 1 && stack[depth - 1] != StateLexer.structCondition { depth -= 1 }
        // A `{` the parser turned away pushed a `struct` of its own: leave it too.
        while depth - 1 > structs { depth -= 1 }
        done = false
    }

    /// The end of the line `p` is on: the next `\n`, or the end of the text.
    func lineEndFrom(_ p: Int) -> Int { MermaidLexing.lineEnd(text, p < n ? p : n) }

    // MARK: Start conditions

    private func push(_ c: Int) {
        if depth < stack.count {
            stack[depth] = c
            depth += 1
        }
    }

    private func pop() {
        if depth > 1 { depth -= 1 }
    }

    // MARK: Rules

    /// Where rule `rule` matches at `p` ends, or -1.
    private func match(_ rule: Int, _ p: Int) -> Int {
        switch rule {
        case 0: return keywordEnd("click", p)
        case 1: return keywordEnd("href", p)
        case 2:
            if p < n && text[p] == ch("\"") {
                let q = nextQuote(p + 1)
                return q >= 0 ? q + 1 : -1
            }
            return -1
        case 3: return keywordEnd("default", p)
        case 4, 43: return directionEnd(0, p)
        case 5, 44: return directionEnd(1, p)
        case 6, 45: return directionEnd(2, p)
        case 7, 46: return directionEnd(3, p)
        case 8: return run(p) { $0 == ch("\n") }
        case 9: return run(p) { CharClasses.isJsSpace($0) }
        case 10: return run(p) { $0 != ch("\n") && CharClasses.isJsSpace($0) }
        case 11: return p < n && text[p] == ch("#") && !isEntity(p) ? MermaidLexing.lineEnd(text, p) : -1
        case 12: return MermaidLexing.commentEnd(text, p)
        case 13, 33: return wordThenSpaces("scale", p)
        case 14, 34: return run(p) { CharClasses.isDigit($0) }
        case 15, 35:
            let q = run(p) { CharClasses.isJsSpace($0) }
            return q >= 0 ? keywordEnd("width", q) : -1
        case 16: return afterKeywordAnd("acctitle", ch(":"), p)
        case 18: return afterKeywordAnd("accdescr", ch(":"), p)
        case 20: return afterKeywordAnd("accdescr", ch("{"), p)
        case 17, 19, 26, 29, 32, 65: return MermaidLexing.lineEnd(text, p)
        case 21: return p < n && text[p] == ch("}") ? p + 1 : -1
        case 22: return MermaidLexing.blockValueEnd(text, p)
        case 23: return wordThenSpaces("classdef", p)
        case 24: return wordThenSpaces("default", p)
        case 25:
            let q = run(p) { CharClasses.isWord($0) }
            return q >= 0 ? run(q) { CharClasses.isJsSpace($0) } : -1
        case 27: return wordThenSpaces("class", p)
        case 28: return classIdsEnd(p)
        case 30: return wordThenSpaces("style", p)
        case 31:
            let q = run(p) { CharClasses.isWord($0) || $0 == ch(",") }
            return q >= 0 ? run(q) { CharClasses.isJsSpace($0) } : -1
        case 36: return wordThenSpaces("state", p)
        case 37: return lastOnLine(0, "<<fork>>", p)
        case 38: return lastOnLine(1, "<<join>>", p)
        case 39: return lastOnLine(2, "<<choice>>", p)
        case 40: return lastOnLine(3, "[[fork]]", p)
        case 41: return lastOnLine(4, "[[join]]", p)
        case 42: return lastOnLine(5, "[[choice]]", p)
        case 47, 50, 61, 63: return p < n && text[p] == ch("\"") ? p + 1 : -1
        case 48:
            let q = MermaidLexing.skipSpaces(text, p)
            return startsWithIgnoreCase("as", q) ? run(q + 2) { CharClasses.isJsSpace($0) } : -1
        case 49:
            var q = p
            while q < n && text[q] != ch("\n") && text[q] != ch("{") { q += 1 }
            return q
        case 51, 64:
            var q = p
            while q < n && text[q] != ch("\"") { q += 1 }
            return q
        case 52: return notOneWordEnd(p)
        case 53: return run(p) { $0 != ch("\n") && $0 != ch("{") && !CharClasses.isJsSpace($0) }
        case 54, 57: return p < n && text[p] == ch("\n") ? p + 1 : -1
        case 55: return p < n && text[p] == ch("{") ? p + 1 : -1
        case 56: return p < n && text[p] == ch("}") ? p + 1 : -1
        case 58: return wordThenSpaces("note", p)
        case 59: return keywordEnd("left of", p)
        case 60: return keywordEnd("right of", p)
        case 62:
            let q = MermaidLexing.skipSpaces(text, p)
            return startsWithIgnoreCase("as", q) ? MermaidLexing.skipSpaces(text, q + 2) : -1
        case 66:
            let q = MermaidLexing.skipSpaces(text, p)
            return run(q) { $0 != ch(":") && $0 != ch("\n") && $0 != ch("-") && !CharClasses.isJsSpace($0) }
        case 67:
            let q = MermaidLexing.skipSpaces(text, p)
            return q < n && text[q] == ch(":") ? semicolonAware(q + 1) : -1
        case 68: return endNoteEnd(p)
        case 69: return wordThenSpaces("statediagram", p)
        case 70: return wordThenSpaces("statediagram-v2", p)
        case 71: return keywordEnd("hide empty description", p)
        case 72: return MermaidSource.startsWith(text, "[*]", p) ? p + 3 : -1
        case 73: return run(p) { $0 != ch(":") && $0 != ch("\n") && $0 != ch("-") && $0 != ch("{") && !CharClasses.isJsSpace($0) }
        case 74: return descrEnd(p)
        case 75: return MermaidSource.startsWith(text, "-->", p) ? p + 3 : -1
        case 76: return MermaidSource.startsWith(text, "--", p) ? p + 2 : -1
        case 77: return MermaidSource.startsWith(text, ":::", p) ? p + 3 : -1
        case 78: return p >= n ? p : -1
        case 79: return p < n && !CharClasses.isDotLineEnd(text[p]) ? p + 1 : -1
        default: return -1
        }
    }

    /// Rule `rule`'s action for the match `[p, end)`: the token, or nil when the action returns
    /// nothing (the text is skipped). Moves `pos` past what the token took.
    private func act(_ rule: Int, _ p: Int, _ end: Int) -> StateToken? {
        pos = end
        switch rule {
        case 0: return tok(.click, p, end)
        case 1: return tok(.href, p, end)
        case 2: return tok(.string, p, end)
        case 3: return tok(.defaultWord, p, end)
        case 4, 43: return tok(.directionTB, p, end)
        case 5, 44: return tok(.directionBT, p, end)
        case 6, 45: return tok(.directionRL, p, end)
        case 7, 46: return tok(.directionLR, p, end)
        case 8: return tok(.nl, p, end)
        case 9, 10, 11, 12, 57: return nil
        case 13, 33:
            push(StateLexer.scaleCondition)
            return tok(.scale, p, end)
        case 14, 34: return tok(.width, p, end)
        case 15, 35:
            pop()
            return nil
        case 16:
            push(StateLexer.accTitleCondition)
            return tok(.accTitle, p, end)
        case 17:
            pop()
            return tok(.accTitleValue, p, end)
        case 18:
            push(StateLexer.accDescrCondition)
            return tok(.accDescr, p, end)
        case 19:
            pop()
            return tok(.accDescrValue, p, end)
        case 20:
            accDescrBlockAt = p
            push(StateLexer.accDescrMultilineCondition)
            return nil
        case 21:
            pop()
            return nil
        case 22: return StateToken(.accDescrMultilineValue, p, end, slice(p, end), end < n && text[end] == ch("}"))
        case 23:
            push(StateLexer.classDefCondition)
            return tok(.classDef, p, end)
        case 24:
            pop()
            push(StateLexer.classDefIdCondition)
            return tok(.defaultClassDefId, p, end)
        case 25:
            pop()
            push(StateLexer.classDefIdCondition)
            return tok(.classDefId, p, end)
        case 26:
            pop()
            return tok(.classDefStyleOpts, p, end)
        case 27:
            push(StateLexer.classCondition)
            return tok(.classWord, p, end)
        case 28:
            pop()
            push(StateLexer.classStyleCondition)
            return tok(.classEntityIds, p, end)
        case 29:
            pop()
            return tok(.styleClass, p, end)
        case 30:
            push(StateLexer.styleCondition)
            return tok(.style, p, end)
        case 31:
            pop()
            push(StateLexer.styleDefStylesCondition)
            return tok(.styleIds, p, end)
        case 32:
            pop()
            return tok(.styleDefStyleOpts, p, end)
        case 36:
            stateKeywordAt = p
            push(StateLexer.stateCondition)
            return nil
        case 37, 38, 40, 41:
            pop()
            let type: StateTok = rule == 37 || rule == 40 ? .fork : .join
            return StateToken(type, p, end, MermaidLexing.jsTrim(slice(p, end - 8)))
        case 39, 42:
            pop()
            return StateToken(.choice, p, end, MermaidLexing.jsTrim(slice(p, end - 10)))
        case 47:
            push(StateLexer.stateStringCondition)
            return nil
        case 48:
            push(StateLexer.stateIdCondition)
            return tok(.asWord, p, end)
        case 49:
            let cut = processId(p, end)
            if cut < 0 { return nil }
            pos = cut
            pop()
            return tok(.id, p, cut)
        case 50:
            pop()
            return nil
        case 51: return tok(.stateDescr, p, end)
        case 52: return StateToken(.notOneWord, p, end, MermaidLexing.jsTrim(slice(p, end)))
        case 53: return tok(.compositState, p, end)
        case 54:
            pop()
            return nil
        case 55:
            pop()
            push(StateLexer.structCondition)
            return tok(.structStart, p, end)
        case 56:
            pop()
            return tok(.structStop, p, end)
        case 58:
            push(StateLexer.noteCondition)
            return tok(.note, p, end)
        case 59:
            pop()
            push(StateLexer.noteIdCondition)
            return tok(.leftOf, p, end)
        case 60:
            pop()
            push(StateLexer.noteIdCondition)
            return tok(.rightOf, p, end)
        case 61:
            pop()
            push(StateLexer.floatingNoteCondition)
            return nil
        case 62:
            pop()
            push(StateLexer.floatingNoteIdCondition)
            return tok(.asWord, p, end)
        case 63: return nil
        case 64: return tok(.noteText, p, end)
        case 65:
            let cut = processId(p, end)
            if cut < 0 { return nil }
            pos = cut
            pop()
            return tok(.id, p, cut)
        case 66:
            let cut = processId(p, end)
            if cut < 0 { return nil }
            pos = cut
            pop()
            push(StateLexer.noteTextCondition)
            return tok(.id, p, cut)
        case 67:
            pop()
            // yytext.substr(2).trim(): the first two characters go, whatever they are. Mermaid cuts its
            // encoded text, so when the second is an entity code's `#` the cut leaves the rest of the
            // placeholder (`°name¶ß`, `°°123¶ß`), which its projection no longer turns back.
            let from = p + 2 < end ? p + 2 : end
            if p + 1 < end && at(p + 1) == ch("#") && isEntity(p + 1) {
                var j = p + 2
                while j < end && at(j) != ch(";") { j += 1 }
                let inner = slice(p + 2, j)
                var digits = !inner.isEmpty
                for c in inner.utf16 where !CharClasses.isDigit(c) { digits = false }
                let rest = j + 1 <= end ? slice(j + 1, end) : ""
                return StateToken(.noteText, p, end, MermaidLexing.jsTrim((digits ? "°°" : "°") + inner + "¶ß" + rest))
            }
            return StateToken(.noteText, p, end, MermaidLexing.jsTrim(slice(from, end)))
        case 68:
            pop()
            return StateToken(.noteText, p, end, MermaidLexing.jsTrim(slice(p, end - 8)))
        case 69, 70: return tok(.sd, p, end)
        case 71: return tok(.hideEmpty, p, end)
        case 72: return tok(.edgeState, p, end)
        case 73:
            let cut = processId(p, end)
            if cut < 0 { return nil }
            pos = cut
            return tok(.id, p, cut)
        case 74: return StateToken(.descr, p, end, MermaidLexing.jsTrim(slice(p, end)))
        case 75: return tok(.arrow, p, end)
        case 76: return tok(.concurrent, p, end)
        case 77: return tok(.styleSeparator, p, end)
        case 78: return tok(.nl, p, end)
        case 79: return tok(.invalid, p, end)
        default: return nil
        }
    }

    private func slice(_ start: Int, _ end: Int) -> String {
        let s = max(0, min(start, n))
        let e = max(s, min(end, n))
        return utf16String(text[s..<e])
    }

    private func tok(_ type: StateTok, _ start: Int, _ end: Int) -> StateToken { StateToken(type, start, end, slice(start, end)) }

    /// The grammar's processId for an id rule's match `[p, end)`: where the id ends, cut before a `%%`
    /// (the rest is lexed again); -1 when the match starts with `%%`, which skips it whole.
    private func processId(_ p: Int, _ end: Int) -> Int {
        var i = p
        while i + 1 < end {
            if at(i) == ch("%") && at(i + 1) == ch("%") { return i == p ? -1 : i }
            i += 1
        }
        return end
    }

    // MARK: Matchers

    /// The end of a run of at least one character that `ok` accepts, from `p`; -1 for none.
    private func run(_ p: Int, _ ok: (UInt16) -> Bool) -> Int {
        var q = max(p, 0)
        while q < n && ok(text[q]) { q += 1 }
        return q > p ? q : -1
    }

    /// ASCII case-insensitive `lower` at `p` (JavaScript's `/i` without `u` folds only ASCII here).
    private func startsWithIgnoreCase(_ lower: String, _ p: Int) -> Bool {
        // Every `lower` is an ASCII literal: compared from its UTF-8 storage, with no copy (a copy of
        // its UTF-16 units at every call made a line's rescans Swift's slowest loop).
        let ascii: Bool? = lower.utf8.withContiguousStorageIfAvailable { bytes -> Bool? in
            if p < 0 { return false }
            for k in 0..<bytes.count {
                if bytes[k] >= 0x80 { return nil }
                if p + k >= n || asciiLower(text[p + k]) != UInt16(bytes[k]) { return false }
            }
            return true
        } ?? nil
        if let ascii { return ascii }
        let units = Array(lower.utf16)
        if p < 0 || p + units.count > n { return false }
        for k in 0..<units.count where asciiLower(text[p + k]) != units[k] {
            return false
        }
        return true
    }

    private func indexOfIgnoreCase(_ lower: String, _ from: Int) -> Int {
        let len = lower.utf16.count
        var i = from
        while i + len <= n {
            if startsWithIgnoreCase(lower, i) { return i }
            i += 1
        }
        return -1
    }

    /// `lower` at `p` followed by a word boundary (`word\b`): its end, or -1.
    private func keywordEnd(_ lower: String, _ p: Int) -> Int {
        if !startsWithIgnoreCase(lower, p) { return -1 }
        let e = p + lower.utf16.count
        return e >= n || !CharClasses.isWord(text[e]) ? e : -1
    }

    /// `lower` at `p` followed by at least one white space (`word\s+`): the end of the spaces, or -1.
    private func wordThenSpaces(_ lower: String, _ p: Int) -> Int {
        if !startsWithIgnoreCase(lower, p) { return -1 }
        return run(p + lower.utf16.count) { CharClasses.isJsSpace($0) }
    }

    /// `word\s*X\s*` at `p` (`accTitle\s*":"\s*`): the end, or -1.
    private func afterKeywordAnd(_ lower: String, _ punct: UInt16, _ p: Int) -> Int {
        if !startsWithIgnoreCase(lower, p) { return -1 }
        let q = MermaidLexing.skipSpaces(text, p + lower.utf16.count)
        if q >= n || text[q] != punct { return -1 }
        return MermaidLexing.skipSpaces(text, q + 1)
    }

    /// `.*X` at `p`: the end of the last `lower` on the line segment from `p`, or -1. Cached per rule
    /// (`k`): a later `p` on the same segment has the same last match, if it starts at `p` or after.
    private func lastOnLine(_ k: Int, _ lower: String, _ p: Int) -> Int {
        let len = lower.utf16.count
        if !(pseudoFrom[k] >= 0 && pseudoFrom[k] <= p && p < pseudoEnd[k]) {
            var e = max(p, 0)
            while e < n && !CharClasses.isDotLineEnd(text[e]) { e += 1 }
            var i = e - len
            while i >= p && !startsWithIgnoreCase(lower, i) { i -= 1 }
            pseudoFrom[k] = p
            pseudoEnd[k] = e
            pseudoLast[k] = i >= p ? i : -1
        }
        let i = pseudoLast[k]
        return i >= p ? i + len : -1
    }

    /// The first `{` at or after `q` before the end of its line, or -1. Cached: a later `q` up to the `{`
    /// found has the same answer, and so has one before the line end when there was none.
    private func braceOnLine(_ q: Int) -> Int {
        let cached = braceFrom >= 0 && braceFrom <= q && (braceAt >= 0 ? q <= braceAt : q < braceEnd)
        if !cached {
            var r = q
            while r < n && !CharClasses.isDotLineEnd(text[r]) && text[r] != ch("{") { r += 1 }
            braceFrom = q
            braceAt = r < n && text[r] == ch("{") ? r : -1
            braceEnd = r
        }
        return braceAt
    }

    /// The first `"` at or after `q`, or -1. Cached: a later `q` up to the one found (or any, when there is none) has the same answer.
    private func nextQuote(_ q: Int) -> Int {
        let cached = quoteFrom >= 0 && quoteFrom <= q && (quoteAt < 0 || q <= quoteAt)
        if !cached {
            quoteFrom = q
            var r = q
            while r < n && text[r] != ch("\"") { r += 1 }
            quoteAt = r < n ? r : -1
        }
        return quoteAt
    }

    /// `.*direction\s+(TB|BT|RL|LR)[^\n]*`, value `r` (in that order), case-insensitively: see the Kotlin twin.
    private func directionEnd(_ r: Int, _ p: Int) -> Int {
        if !hasDirection { return -1 }
        if !(p >= segStart && p < segEnd) {
            var e = max(p, 0)
            while e < n && !CharClasses.isDotLineEnd(text[e]) { e += 1 }
            segStart = p
            segEnd = e
            for k in 0..<4 {
                lastStart[k] = -1
                tokenEnd[k] = -1
            }
            var d = p
            while d < e {
                if startsWithIgnoreCase("direction", d) {
                    let w = d + 9
                    let v = MermaidLexing.skipSpaces(text, w)
                    if v > w {
                        for k in 0..<4 where startsWithIgnoreCase(StateLexer.directionValues[k], v) {
                            lastStart[k] = d
                            tokenEnd[k] = MermaidLexing.lineEnd(text, v + 2)
                        }
                    }
                }
                d += 1
            }
        }
        return lastStart[r] >= p ? tokenEnd[r] : -1
    }

    /// `(\w+)+((","\s*\w+)*)` at `p` (rule 28): its end, or -1.
    private func classIdsEnd(_ p: Int) -> Int {
        var q = run(p) { CharClasses.isWord($0) }
        if q < 0 { return -1 }
        while q < n && text[q] == ch(",") {
            let s = MermaidLexing.skipSpaces(text, q + 1)
            let w = run(s) { CharClasses.isWord($0) }
            if w < 0 { break }
            q = w
        }
        return q
    }

    /// Rule 52, `\w+\s+\w+.*?\{`: a word, white space (newlines too), a word character, and a `{`
    /// later on that line. Its end (after the first such `{`), or -1.
    private func notOneWordEnd(_ p: Int) -> Int {
        let w = run(p) { CharClasses.isWord($0) }
        if w < 0 { return -1 }
        let s = run(w) { CharClasses.isJsSpace($0) }
        if s < 0 || s >= n || !CharClasses.isWord(text[s]) { return -1 }
        let b = braceOnLine(s + 1)
        return b >= 0 ? b + 1 : -1
    }

    /// `[^:\n;]+` from `from`, where an entity code's `;` does not stop it: the end, or -1 for none.
    private func semicolonAware(_ from: Int) -> Int {
        var q = max(from, 0)
        while q < n && text[q] != ch(":") && text[q] != ch("\n") && !(text[q] == ch(";") && !entity[q]) { q += 1 }
        return q > from ? q : -1
    }

    /// Rule 74, `\s*":"(?:[^:\n;]|":"[^:\n;])+`: its end, or -1.
    private func descrEnd(_ p: Int) -> Int {
        let q = MermaidLexing.skipSpaces(text, p)
        if q >= n || text[q] != ch(":") { return -1 }
        var r = q + 1
        while r < n {
            if plain(r) {
                r += 1
            } else if text[r] == ch(":") && r + 1 < n && plain(r + 1) {
                r += 2
            } else {
                break
            }
        }
        return r > q + 1 ? r : -1
    }

    /// `[^:\n;]` at `i`, an entity code's `;` included.
    private func plain(_ i: Int) -> Bool {
        let c = at(i)
        return c != ch(":") && c != ch("\n") && !(c == ch(";") && !isEntity(i))
    }

    /// Rule 68, `[\s\S]*?\n\s*"end note"`: the end of the first `end note` (followed by a word boundary)
    /// that starts a line after white space, or -1. Each run of white space after a newline is looked at once.
    private func endNoteEnd(_ p: Int) -> Int {
        var k = max(p, 0)
        while k < n {
            if text[k] == ch("\n") {
                let j = MermaidLexing.skipSpaces(text, k + 1)
                if keywordEnd("end note", j) >= 0 { return j + 8 }
                // Every newline before j leads to the same j.
                k = j > k + 1 ? j : k + 1
                continue
            }
            k += 1
        }
        return -1
    }

    static let initial = 0
    static let structCondition = 1
    static let stateCondition = 2
    static let scaleCondition = 3
    static let accTitleCondition = 4
    static let accDescrCondition = 5
    static let accDescrMultilineCondition = 6
    static let classDefCondition = 7
    static let classDefIdCondition = 8
    static let classCondition = 9
    static let classStyleCondition = 10
    static let styleCondition = 11
    static let styleDefStylesCondition = 12
    static let stateIdCondition = 13
    static let stateStringCondition = 14
    static let noteCondition = 15
    static let noteIdCondition = 16
    static let noteTextCondition = 17
    static let floatingNoteCondition = 18
    static let floatingNoteIdCondition = 19

    private static let directionValues = ["tb", "bt", "rl", "lr"]

    /// Each condition's rules, in the compiled lexer's order (its `conditions` table).
    private static let rules: [[Int]] = [
        [0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 11, 12, 13, 16, 18, 20, 23, 27, 30, 33, 36, 55, 58, 69, 70, 71, 72, 73, 74, 75, 77, 78, 79],
        [10, 11, 12, 23, 27, 30, 36, 43, 44, 45, 46, 56, 57, 58, 72, 73, 74, 75, 76, 77],
        [10, 11, 12, 37, 38, 39, 40, 41, 42, 47, 48, 52, 53, 54, 55],
        [14, 15, 34, 35],
        [17],
        [19],
        [21, 22],
        [24, 25],
        [26],
        [28],
        [29],
        [31],
        [32],
        [49],
        [50, 51],
        [59, 60, 61],
        [66],
        [67, 68],
        [62, 63, 64],
        [65],
    ]
}
