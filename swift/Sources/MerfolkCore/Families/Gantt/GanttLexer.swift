// The Gantt chart lexer: Mermaid 12.2.0's gantt.jison lexer, rule for rule, as jison compiles it
// (case-insensitive, `\b` after a rule that ends in a word character, the first rule that matches
// wins, start conditions as a stack, one more try of the rules once the input is used up).
// Internal. Port changes line by line to GanttLexer.kt.
//
// Mermaid's grammar is (c) 2015 Knut Sveidqvist, MIT licence. After obsidianmd/pele@3a2f075,
// src/diagrams/gantt/lexer.ts (Copyright (c) 2026 kepano, MIT); see THIRD_PARTY_NOTICES.md.
// merfolk's changes: every rule in Mermaid's order, so `x%` and white space before a `%` start a
// comment and a `%` comment takes the line breaks after it, as Mermaid's lexer does.
//
// Mermaid lexes the text after encodeEntities, which turns each `#name;` into a placeholder with no
// `#` or `;`: the lexer reads `MermaidLexing.encodedView` of the text, so `#35;` in a task's data does
// not end it; token text is taken from the text itself.

enum GanttTok {
    static let end = 0 // jison's $end
    static let eof = 1 // the grammar's EOF, from <<EOF>>
    static let nl = 2
    static let gantt = 3
    static let dateFormat = 4
    static let inclusiveEndDates = 5
    static let topAxis = 6
    static let axisFormat = 7
    static let tickInterval = 8
    static let includes = 9
    static let excludes = 10
    static let todayMarker = 11
    static let weekday = 12 // value: 0 monday … 6 sunday
    static let weekend = 13 // value: 0 friday, 1 saturday
    static let date = 14
    static let title = 15
    static let accDescription = 16
    static let section = 17
    static let taskTxt = 18
    static let taskData = 19
    static let colon = 20
    static let accTitle = 21
    static let accTitleValue = 22
    static let accDescr = 23
    static let accDescrValue = 24
    static let accDescrMultilineValue = 25
    static let click = 26
    static let href = 27
    static let callbackName = 28
    static let callbackArgs = 29
    static let openDirective = 30 // `%%{`: the grammar enters a lexer state it never defines, and fails
    static let invalid = 31

    static let weekdays = ["monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"]
}

/// The tokens of one source: parallel arrays of type, start, end and value (a weekday's or weekend's
/// index; for a `click` id and a multi-line description, where its `click` or `accDescr` starts).
/// `endState` is the lexer's state when the input was used up: `GanttLexer.initial` unless the input
/// ended inside a link, a callback, a click or a description (the last token is then the one jison
/// gave there, and no EOF follows), or `GanttLexer.openDirective` when the lexer stopped at `%%{`.
struct GanttTokens {
    var types: [Int] = []
    var starts: [Int] = []
    var ends: [Int] = []
    var values: [Int] = []
    var endState = GanttLexer.initial

    var count: Int { types.count }
}

struct GanttLexer {
    private let view: [UInt16]
    private let n: Int

    // Start conditions (jison's stack; INITIAL is never popped).
    private var stack: [Int] = []

    // Where the last `accDescr {` or `click` started: the value of the tokens its state gives.
    private var opener = 0

    private var tokens = GanttTokens()

    init(_ text: [UInt16]) {
        view = MermaidLexing.encodedView(text)
        n = text.count
    }

    static let initial = 0
    private static let accTitleState = 1
    private static let accDescrState = 2
    private static let accDescrMultiline = 3
    private static let hrefState = 4
    private static let callbackNameState = 5
    private static let callbackArgsState = 6
    private static let clickState = 7

    /// jison's `open_directive`, which `%%{` begins and the grammar never defines: the lexer stops there.
    static let openDirective = 8

    private var state: Int { stack.last ?? GanttLexer.initial }

    private mutating func begin(_ s: Int) { stack.append(s) }

    private mutating func pop() {
        if !stack.isEmpty { stack.removeLast() }
    }

    private mutating func emit(_ type: Int, _ s: Int, _ e: Int, _ value: Int = 0) {
        tokens.types.append(type)
        tokens.starts.append(s)
        tokens.ends.append(e)
        tokens.values.append(value)
    }

    private func c(_ i: Int) -> UInt16 { i >= 0 && i < n ? view[i] : 0 }

    private func isSpace(_ i: Int) -> Bool { i < n && CharClasses.isJsSpace(c(i)) }

    private func isWord(_ i: Int) -> Bool { i < n && CharClasses.isWord(c(i)) }

    /// `word` at `p`, ASCII letters in either case.
    private func word(_ p: Int, _ word: String) -> Bool {
        let w = Array(word.utf16)
        if p + w.count > n { return false }
        for k in 0..<w.count {
            let a = c(p + k)
            let b = w[k]
            if a == b { continue }
            if a >= 128 || lower(a) != lower(b) { return false }
        }
        return true
    }

    private func lower(_ u: UInt16) -> UInt16 { u >= ch("A") && u <= ch("Z") ? u + 32 : u }

    /// `word\b`: the end, or -1.
    private func keyword(_ p: Int, _ w: String) -> Int { word(p, w) && !isWord(p + w.utf16.count) ? p + w.utf16.count : -1 }

    /// `word\s[^…]+`, the rest of the line up to a stop character: the end, or -1.
    private func keywordLine(_ p: Int, _ w: String, _ stopHashAndSemicolon: Bool, _ stopSemicolon: Bool) -> Int {
        if !word(p, w) { return -1 }
        let q = p + w.utf16.count
        if !isSpace(q) { return -1 }
        var e = q + 1
        while e < n {
            let u = c(e)
            if u == ch("\n") { break }
            if stopHashAndSemicolon && (u == ch("#") || u == ch(";")) { break }
            if stopSemicolon && u == ch(";") { break }
            e += 1
        }
        return e > q + 1 ? e : -1
    }

    /// `word\s*X\s*`: the end, or -1.
    private func keywordPunct(_ p: Int, _ w: String, _ punct: UInt16) -> Int {
        if !word(p, w) { return -1 }
        var q = p + w.utf16.count
        while isSpace(q) { q += 1 }
        if q >= n || c(q) != punct { return -1 }
        q += 1
        while isSpace(q) { q += 1 }
        return q
    }

    /// `word[\s]+` (then, with `quote`, a `"`): the end, or -1.
    private func keywordSpaces(_ p: Int, _ w: String, _ quote: Bool) -> Int {
        if !word(p, w) { return -1 }
        var q = p + w.utf16.count
        if !isSpace(q) { return -1 }
        while isSpace(q) { q += 1 }
        if quote {
            if q >= n || c(q) != ch("\"") { return -1 }
            q += 1
        }
        return q
    }

    private func lineEnd(_ p: Int) -> Int {
        var e = p
        while e < n && c(e) != ch("\n") { e += 1 }
        return e
    }

    private func until(_ u: UInt16, _ p: Int) -> Int {
        var e = p
        while e < n && c(e) != u { e += 1 }
        return e
    }

    mutating func tokenize() -> GanttTokens {
        var p = 0
        var done = false
        while true {
            if p >= n {
                // jison: the input is used up; the rules are tried once more on it, then $end.
                if done { break }
                done = true
                tokens.endState = state
                switch state {
                case GanttLexer.initial: emit(GanttTok.eof, n, n)
                case GanttLexer.accTitleState:
                    pop()
                    emit(GanttTok.accTitleValue, n, n)
                case GanttLexer.accDescrState:
                    pop()
                    emit(GanttTok.accDescrValue, n, n)
                case GanttLexer.accDescrMultiline: emit(GanttTok.accDescrMultilineValue, n, n, opener)
                case GanttLexer.hrefState: emit(GanttTok.href, n, n)
                case GanttLexer.callbackNameState: emit(GanttTok.callbackName, n, n)
                case GanttLexer.callbackArgsState: emit(GanttTok.callbackArgs, n, n)
                case GanttLexer.clickState: emit(GanttTok.click, n, n, opener)
                default: break
                }
                continue
            }
            switch state {
            case GanttLexer.initial:
                let e = initial(p)
                if e < 0 { return finish(true) }
                p = e
            case GanttLexer.accTitleState, GanttLexer.accDescrState:
                let type = state == GanttLexer.accTitleState ? GanttTok.accTitleValue : GanttTok.accDescrValue
                pop()
                let e = lineEnd(p)
                emit(type, p, e)
                p = e
            case GanttLexer.accDescrMultiline:
                if c(p) == ch("}") {
                    pop()
                    p += 1
                } else {
                    let e = until(ch("}"), p)
                    emit(GanttTok.accDescrMultilineValue, p, e, opener)
                    p = e
                }
            case GanttLexer.hrefState:
                if c(p) == ch("\"") {
                    pop()
                    p += 1
                } else {
                    let e = until(ch("\""), p)
                    emit(GanttTok.href, p, e)
                    p = e
                }
            case GanttLexer.callbackNameState:
                if c(p) == ch("(") {
                    var q = p + 1
                    while isSpace(q) { q += 1 }
                    if q < n && c(q) == ch(")") {
                        pop()
                        p = q + 1
                    } else {
                        pop()
                        begin(GanttLexer.callbackArgsState)
                        p += 1
                    }
                } else {
                    let e = until(ch("("), p)
                    emit(GanttTok.callbackName, p, e)
                    p = e
                }
            case GanttLexer.callbackArgsState:
                if c(p) == ch(")") {
                    pop()
                    p += 1
                } else {
                    let e = until(ch(")"), p)
                    emit(GanttTok.callbackArgs, p, e)
                    p = e
                }
            default:
                if isSpace(p) {
                    pop()
                    p += 1
                } else {
                    var e = p
                    while e < n && !CharClasses.isJsSpace(c(e)) { e += 1 }
                    emit(GanttTok.click, p, e, opener)
                    p = e
                }
            }
        }
        return finish(false)
    }

    private mutating func finish(_ failed: Bool) -> GanttTokens {
        if failed {
            emit(GanttTok.invalid, n, n)
            tokens.endState = GanttLexer.openDirective
        }
        return tokens
    }

    /// The INITIAL rules at `p`, in Mermaid's order: the position after the match, or -1 for `%%{` (no lexer state for it).
    private mutating func initial(_ p: Int) -> Int {
        let u = c(p)
        // \%\%\{
        if u == ch("%") && p + 2 < n && c(p + 1) == ch("%") && c(p + 2) == ch("{") {
            emit(GanttTok.openDirective, p, p + 3)
            return -1
        }
        var e = keywordPunct(p, "accTitle", ch(":"))
        if e >= 0 {
            emit(GanttTok.accTitle, p, e)
            begin(GanttLexer.accTitleState)
            return e
        }
        e = keywordPunct(p, "accDescr", ch(":"))
        if e >= 0 {
            emit(GanttTok.accDescr, p, e)
            begin(GanttLexer.accDescrState)
            return e
        }
        e = keywordPunct(p, "accDescr", ch("{"))
        if e >= 0 {
            opener = p
            begin(GanttLexer.accDescrMultiline)
            return e
        }
        // \%\%(?!\{)*[^\n]*: a comment.
        if u == ch("%") && p + 1 < n && c(p + 1) == ch("%") { return lineEnd(p) }
        // [^\}]\%\%*[^\n]*: any character but `}` (a line break too) before a `%` starts a comment.
        if u != ch("}") && p + 1 < n && c(p + 1) == ch("%") { return lineEnd(p + 1) }
        // \%\%*[^\n]*[\n]*: a lone `%` comment takes the line breaks after it.
        if u == ch("%") {
            var q = lineEnd(p)
            while q < n && c(q) == ch("\n") { q += 1 }
            return q
        }
        if u == ch("\n") {
            var q = p + 1
            while q < n && c(q) == ch("\n") { q += 1 }
            emit(GanttTok.nl, p, q)
            return q
        }
        if CharClasses.isJsSpace(u) {
            var q = p + 1
            while isSpace(q) { q += 1 }
            return q
        }
        e = keywordSpaces(p, "href", true)
        if e >= 0 {
            begin(GanttLexer.hrefState)
            return e
        }
        e = keywordSpaces(p, "call", false)
        if e >= 0 {
            begin(GanttLexer.callbackNameState)
            return e
        }
        e = keywordSpaces(p, "click", false)
        if e >= 0 {
            opener = p
            begin(GanttLexer.clickState)
            return e
        }
        e = keyword(p, "gantt")
        if e >= 0 { return token(GanttTok.gantt, p, e) }
        e = keywordLine(p, "dateFormat", true, false)
        if e >= 0 { return token(GanttTok.dateFormat, p, e) }
        e = keyword(p, "inclusiveEndDates")
        if e >= 0 { return token(GanttTok.inclusiveEndDates, p, e) }
        e = keyword(p, "topAxis")
        if e >= 0 { return token(GanttTok.topAxis, p, e) }
        e = keywordLine(p, "axisFormat", true, false)
        if e >= 0 { return token(GanttTok.axisFormat, p, e) }
        e = keywordLine(p, "tickInterval", true, false)
        if e >= 0 { return token(GanttTok.tickInterval, p, e) }
        e = keywordLine(p, "includes", true, false)
        if e >= 0 { return token(GanttTok.includes, p, e) }
        e = keywordLine(p, "excludes", true, false)
        if e >= 0 { return token(GanttTok.excludes, p, e) }
        e = keywordLine(p, "todayMarker", false, true)
        if e >= 0 { return token(GanttTok.todayMarker, p, e) }
        if word(p, "weekday") && isSpace(p + 7) {
            var q = p + 7
            while isSpace(q) { q += 1 }
            for k in 0..<GanttTok.weekdays.count {
                let day = GanttTok.weekdays[k]
                let len = day.utf16.count
                if word(q, day) && !isWord(q + len) {
                    emit(GanttTok.weekday, p, q + len, k)
                    return q + len
                }
            }
        }
        if word(p, "weekend") && isSpace(p + 7) {
            var q = p + 7
            while isSpace(q) { q += 1 }
            if word(q, "friday") && !isWord(q + 6) {
                emit(GanttTok.weekend, p, q + 6, 0)
                return q + 6
            }
            if word(q, "saturday") && !isWord(q + 8) {
                emit(GanttTok.weekend, p, q + 8, 1)
                return q + 8
            }
        }
        // \d\d\d\d-\d\d-\d\d\b
        if isDigits(p, 4) && p + 4 < n && c(p + 4) == ch("-") && isDigits(p + 5, 2) && p + 7 < n && c(p + 7) == ch("-") &&
            isDigits(p + 8, 2) && !isWord(p + 10)
        {
            return token(GanttTok.date, p, p + 10)
        }
        e = keywordLine(p, "title", false, false)
        if e >= 0 { return token(GanttTok.title, p, e) }
        e = keywordLine(p, "accDescription", true, false)
        if e >= 0 { return token(GanttTok.accDescription, p, e) }
        e = keywordLine(p, "section", false, false)
        if e >= 0 { return token(GanttTok.section, p, e) }
        if u != ch(":") {
            // [^:\n]+
            var q = p + 1
            while q < n && c(q) != ch(":") && c(q) != ch("\n") { q += 1 }
            return token(GanttTok.taskTxt, p, q)
        }
        // ":"[^#\n;]+, else ":"
        var q = p + 1
        while q < n && c(q) != ch("#") && c(q) != ch("\n") && c(q) != ch(";") { q += 1 }
        return token(q > p + 1 ? GanttTok.taskData : GanttTok.colon, p, q)
    }

    private func isDigits(_ p: Int, _ count: Int) -> Bool {
        if p + count > n { return false }
        for k in 0..<count where !(c(p + k) >= ch("0") && c(p + k) <= ch("9")) { return false }
        return true
    }

    private mutating func token(_ type: Int, _ s: Int, _ e: Int) -> Int {
        emit(type, s, e)
        return e
    }
}
