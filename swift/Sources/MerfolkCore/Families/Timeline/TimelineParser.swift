// The timeline lexer and parser: internal. Port changes line by line to TimelineParser.kt.
//
// After Mermaid 12.2.0's timeline.jison (diagrams/timeline/parser/) and timelineDb.js, and
// obsidianmd/pele@3a2f075 (1.13.0), src/diagrams/timeline/lexer.ts and parser.ts. Mermaid: MIT
// License, Copyright (c) 2014 - 2022 Knut Sveidqvist; Pele: MIT License, Copyright (c) 2026 kepano;
// the full notices are in THIRD_PARTY_NOTICES.md. merfolk's changes: merfolk's diagnostics, statement
// spans, limits and lenient mode, and Mermaid's own reading where Pele's differs (a bare `title`).
//
// The lexer tries Mermaid's rules in their order at each position (Jison takes the first that
// matches), case-insensitive, on the text as Mermaid's encodeEntities leaves it (`#amp;` is then
// `ﬂ°amp¶ß`, so it is text and not a `#` comment). Quirks kept, because Mermaid's database has them:
// - Statements need no separator, and white space (line breaks too) between them is skipped: a
//   `title`, `section` or event may take the next line when its own line ends after the keyword or
//   `:` (their rules start with `\s`).
// - A `%` not followed by `{` starts a comment to the end of the line wherever a token starts (the
//   grammar's `\%%` compiles to a single `%`), and so do `#` and a character then `%%`.
// - A time period runs to the next `:`, `#` or line break and keeps its white space before a `:`;
//   an event (`: text`) runs to the line break or to a `:` followed by white space.
// - An event before any time period is a TypeError in Mermaid's database.

/// The timeline's tokens, as Mermaid's lexer names them.
enum TimelineTok {
    static let newline = 0
    static let timeline = 1
    static let timelineLR = 2
    static let timelineTD = 3
    static let title = 4
    static let accTitle = 5
    static let accTitleValue = 6
    static let accDescr = 7
    static let accDescrValue = 8
    static let accDescrMultilineValue = 9
    static let section = 10
    static let event = 11
    static let period = 12
    static let eof = 13
    static let invalid = 14
    /// Past the last token: Jison's end of input (after `EOF`, or right after an empty value at the end).
    static let end = 15
}

/// The tokens of one source, ending with `TimelineTok.end`. `endState` is the lexer's state when the
/// input ran out: `TimelineLexer.initial` (EOF comes before the END) unless it ran out in an
/// accessibility value or description, whose value at the end is then the last token before the END.
struct TimelineTokens {
    let types: [Int]
    let starts: [Int]
    let ends: [Int]
    let endState: Int

    var size: Int { types.count }
}

/// Lexes `text`, the encoded text (`ClassEntityText.text`). Offsets are into `text`.
struct TimelineLexer {
    private let text: [UInt16]
    private let n: Int
    private var types: [Int] = []
    private var starts: [Int] = []
    private var ends: [Int] = []

    // Jison's state when the input ran out: the accessibility states are the only ones it can end in.
    private var endState = TimelineLexer.initial

    init(_ text: [UInt16]) {
        self.text = text
        n = text.count
    }

    private mutating func put(_ type: Int, _ start: Int, _ end: Int) {
        types.append(type)
        starts.append(start)
        ends.append(end)
    }

    private func at(_ i: Int) -> UInt16 { i >= 0 && i < n ? text[i] : 0 }

    private func space(_ i: Int) -> Bool { i >= 0 && i < n && CharClasses.isJsSpace(text[i]) }

    /// `word` (lower case) at `p` in ASCII letters of any case.
    private func letters(_ p: Int, _ word: String) -> Bool {
        let w = Array(word.utf16)
        if p < 0 || p + w.count > n { return false }
        for k in 0..<w.count {
            var c = text[p + k]
            if c >= 128 { return false }
            if c >= ch("A") && c <= ch("Z") { c += 32 }
            if c != w[k] { return false }
        }
        return true
    }

    private func wordEndAt(_ i: Int) -> Bool { i >= n || !CharClasses.isWord(text[i]) }

    private func lineEnd(_ p: Int) -> Int { MermaidLexing.lineEnd(text, p) }

    /// `word\s*X\s*` at `p` (X is `:` or `{`): the end, or -1.
    private func keywordThen(_ p: Int, _ word: String, _ punct: UInt16) -> Int {
        if !letters(p, word) { return -1 }
        var q = p + word.utf16.count
        while space(q) { q += 1 }
        if at(q) != punct || q >= n { return -1 }
        q += 1
        while space(q) { q += 1 }
        return q
    }

    /// `\s[^X\n]+` at `p` (after a keyword): the end, or -1. `stopAtColon` adds `:` to the class.
    private func spaceThenText(_ p: Int, _ stopAtColon: Bool) -> Int {
        if !space(p) { return -1 }
        var e = p + 1
        while e < n && text[e] != ch("\n") && !(stopAtColon && text[e] == ch(":")) { e += 1 }
        return e > p + 1 ? e : -1
    }

    mutating func tokenize() -> TimelineTokens {
        var p = 0
        while true {
            if p >= n {
                put(TimelineTok.eof, n, n)
                break
            }
            let c = text[p]
            // `%(?!\{)[^\n]*` and `[^\}]%%[^\n]*`: comments.
            if c == ch("%") && at(p + 1) != ch("{") {
                p = lineEnd(p)
                continue
            }
            if c != ch("}") && at(p + 1) == ch("%") && at(p + 2) == ch("%") && p + 2 < n {
                p = lineEnd(p + 3)
                continue
            }
            if c == ch("\n") {
                var e = p
                while e < n && text[e] == ch("\n") { e += 1 }
                put(TimelineTok.newline, p, e)
                p = e
                continue
            }
            if CharClasses.isJsSpace(c) {
                while space(p) { p += 1 }
                continue
            }
            if c == ch("#") {
                p = lineEnd(p)
                continue
            }
            if letters(p, "timeline") {
                var q = p + 8
                while q < n && (text[q] == ch(" ") || text[q] == ch("\t")) { q += 1 }
                if q > p + 8 && (letters(q, "lr") || letters(q, "td")) && wordEndAt(q + 2) {
                    put(letters(q, "lr") ? TimelineTok.timelineLR : TimelineTok.timelineTD, p, q + 2)
                    p = q + 2
                    continue
                }
                if wordEndAt(p + 8) {
                    put(TimelineTok.timeline, p, p + 8)
                    p += 8
                    continue
                }
            }
            if letters(p, "title") {
                let e = spaceThenText(p + 5, false)
                if e >= 0 {
                    put(TimelineTok.title, p, e)
                    p = e
                    continue
                }
            }
            var e = keywordThen(p, "acctitle", ch(":"))
            if e >= 0 {
                put(TimelineTok.accTitle, p, e)
                let v = lineEnd(e)
                put(TimelineTok.accTitleValue, e, v)
                if v >= n {
                    // The value took nothing at the very end: no EOF token.
                    endState = TimelineLexer.accTitle
                    break
                }
                p = v
                continue
            }
            e = keywordThen(p, "accdescr", ch(":"))
            if e >= 0 {
                put(TimelineTok.accDescr, p, e)
                let v = lineEnd(e)
                put(TimelineTok.accDescrValue, e, v)
                if v >= n {
                    endState = TimelineLexer.accDescr
                    break
                }
                p = v
                continue
            }
            e = keywordThen(p, "accdescr", ch("{"))
            if e >= 0 {
                var close = e
                while close < n && text[close] != ch("}") { close += 1 }
                if close >= n {
                    // `[^\}]*` to the end, then once more empty: no EOF token.
                    put(TimelineTok.accDescrMultilineValue, e, n)
                    put(TimelineTok.accDescrMultilineValue, n, n)
                    endState = TimelineLexer.accDescrMultiline
                    break
                }
                if close > e { put(TimelineTok.accDescrMultilineValue, e, close) }
                p = close + 1
                continue
            }
            if letters(p, "section") {
                e = spaceThenText(p + 7, true)
                if e >= 0 {
                    put(TimelineTok.section, p, e)
                    p = e
                    continue
                }
            }
            if c == ch(":") && space(p + 1) {
                // `:\s(?:[^:\n]|:(?!\s))+`
                e = p + 2
                while e < n && text[e] != ch("\n") && !(text[e] == ch(":") && space(e + 1)) { e += 1 }
                if e > p + 2 {
                    put(TimelineTok.event, p, e)
                    p = e
                    continue
                }
            }
            if c != ch("#") && c != ch(":") && c != ch("\n") {
                e = p
                while e < n && text[e] != ch("#") && text[e] != ch(":") && text[e] != ch("\n") { e += 1 }
                put(TimelineTok.period, p, e)
                p = e
                continue
            }
            put(TimelineTok.invalid, p, p + 1)
            p += 1
        }
        put(TimelineTok.end, n, n)
        return TimelineTokens(types: types, starts: starts, ends: ends, endState: endState)
    }

    static let initial = 0
    static let accTitle = 1
    static let accDescr = 2
    static let accDescrMultiline = 3
}

/// Parses a timeline as Mermaid's grammar does (a header, then statements in any order, no separators)
/// and applies each as the timeline DB does.
final class TimelineParser {
    private let ctx: ParseContext
    private let enc: ClassEntityText
    private let text: [UInt16]
    private var tokens = TimelineTokens(types: [], starts: [], ends: [], endState: TimelineLexer.initial)

    private var direction = FlowDirection.lr
    private var title: String?
    private var accTitle: String?
    private var accDescr: String?
    private var sections: [TimelineSection] = []
    private var periods: [TimelinePeriod] = []
    private var currentSection = -1
    private var nodeCount = 0
    private var endReported = false

    init(_ ctx: ParseContext) {
        self.ctx = ctx
        enc = ClassEntityText(ctx.text)
        text = enc.text
    }

    func parse() -> ParseResult {
        // A period or event is complete once anything follows it on its line (`2020` then ` :`), so
        // any later character may complete one: every parse is held.
        ctx.held = true
        let section = TimelineConfigSection()
        let reader = ctx.readConfig(section)
        if ctx.stopped { return ctx.result(nil) }
        var lexer = TimelineLexer(text)
        tokens = lexer.tokenize()
        var i = header()
        while !ctx.stopped {
            if !ctx.charge(1) { break }
            let t = type(i)
            if t == TimelineTok.end {
                if !endReported { problem(i, "Expected more text after \(describeBefore(i))") }
                break
            }
            if t == TimelineTok.eof {
                i += 1
                if type(i) != TimelineTok.end { problem(i, "Expected the end of the input, found \(describe(i))") }
                break
            }
            i = statement(i)
        }
        if ctx.stopped && ctx.rejected { return ctx.result(nil) }
        return ctx.result(
            .timeline(
                TimelineModel(
                    direction, sections, periods, title: title, accTitle: accTitle, accDescr: accDescr, frontmatterTitle: reader?.title,
                    themeVariables: reader?.themeVariables() ?? [], disableMulticolor: section.disableMulticolor
                )
            )
        )
    }

    // MARK: Tokens

    private func type(_ i: Int) -> Int { i >= 0 && i < tokens.size ? tokens.types[i] : TimelineTok.end }

    private func start(_ i: Int) -> Int { i >= 0 && i < tokens.size ? tokens.starts[i] : text.count }

    private func end(_ i: Int) -> Int { i >= 0 && i < tokens.size ? tokens.ends[i] : text.count }

    /// Token `i`'s text, with Mermaid's entity placeholders turned back into `#name;`.
    private func tokenUnits(_ i: Int) -> [UInt16] { ClassEntityText.decode(text.checkedSlice(start(i), end(i), fault: &ctx.fault)) }

    private func tokenText(_ i: Int) -> String { utf16String(tokenUnits(i)) }

    /// `ctx.text` offsets of the encoded range `[s, e)`.
    private func sourceStart(_ s: Int) -> Int { enc.start(s) }

    private func sourceEnd(_ s: Int, _ e: Int) -> Int { enc.end(s, e) }

    private func describe(_ i: Int) -> String {
        switch type(i) {
        case TimelineTok.newline: return "a line break"
        case TimelineTok.eof, TimelineTok.end: return "the end of the input"
        default: return "'" + ctx.quote(tokenUnits(i)) + "'"
        }
    }

    private func describeBefore(_ i: Int) -> String { i > 0 ? describe(i - 1) : "the start" }

    private func problem(_ i: Int, _ message: String) {
        let s = sourceStart(start(i))
        let e = sourceEnd(start(i), end(i))
        let t = type(i)
        if t == TimelineTok.invalid {
            ctx.problem(.unrecognizedText, "Unrecognized text \(describe(i))" + invalidHint(i), s, e)
        } else if t == TimelineTok.end && i > 0 && tokens.endState == TimelineLexer.accDescrMultiline {
            let from = sourceStart(start(i - 1))
            ctx.problem(.unterminated, "An accessibility description is not closed with '}'", from, max(from, ctx.virtualNewline))
        } else if t == TimelineTok.end {
            ctx.problem(.unterminated, "The accessibility text is missing at the end of the input", sourceStart(start(max(0, i - 2))), ctx.virtualNewline)
        } else {
            ctx.problem(.unexpectedToken, message, s, max(s, e))
        }
    }

    private func invalidHint(_ i: Int) -> String {
        text.checked(start(i), or: 0, fault: &ctx.fault) == ch(":") ? ": an event needs white space after ':'" : ""
    }

    /// Whether a statement ending at encoded offset `e` is complete: text after it in the source, or a
    /// line break after it that no later text can join it across. Mermaid's `title`, `section`, event
    /// and accessibility rules start with `\s` (or `\s*`), which takes line breaks: a line that ends
    /// with one of those words, or with a `:`, waits for the next line.
    private func complete(_ i: Int, _ e: Int) -> Bool {
        let src = ctx.text
        var k = sourceEnd(start(i), e)
        var newline = false
        let limit = min(ctx.virtualNewline, src.count)
        while k < limit && CharClasses.isJsSpace(src[k]) {
            if src[k] == ch("\n") { newline = true }
            k += 1
        }
        if k < limit { return true }
        if !newline { return false }
        let t = type(i)
        if t == TimelineTok.invalid || t == TimelineTok.accTitleValue || t == TimelineTok.accDescrValue { return false }
        if t == TimelineTok.period {
            // parity: only compared with ASCII words, which no case mapping difference reaches.
            let w = utf16String(MermaidLexing.jsTrim(text.checkedSlice(start(i), end(i), fault: &ctx.fault))).lowercased()
            if w == "title" || w == "section" || w == "acctitle" || w == "accdescr" { return false }
        }
        return true
    }

    /// Records a statement over tokens `first` to `last`, through the line break after it when there is one.
    private func span(_ first: Int, _ last: Int, _ kind: StatementKind) {
        let s = sourceStart(start(first))
        var e = sourceEnd(start(last), end(last))
        let src = ctx.text
        let limit = min(ctx.virtualNewline, src.count)
        var k = e
        while k < limit && src[k] != ch("\n") && CharClasses.isJsSpace(src[k]) { k += 1 }
        if k < limit && src[k] == ch("\n") { e = k + 1 }
        ctx.addStatement(s, max(s, e), kind, complete(last, end(last)))
    }

    // MARK: Grammar

    private func header() -> Int {
        let t = type(0)
        if t != TimelineTok.timeline && t != TimelineTok.timelineLR && t != TimelineTok.timelineTD {
            // Mermaid's detector takes `timelineX`; its lexer does not.
            problem(0, "Expected 'timeline', 'timeline LR' or 'timeline TD', found \(describe(0))")
            if ctx.stopped { return tokens.size }
            ctx.addStatement(sourceStart(start(0)), sourceEnd(start(0), end(0)), .skipped, complete(0, end(0)))
            return 1
        }
        if t == TimelineTok.timelineTD { direction = .tb }
        span(0, 0, .header)
        return 1
    }

    private func overNodes(_ i: Int) -> Bool {
        ctx.overLimit(nodeCount, ctx.limits.maxNodes, .tooManyNodes, "time periods and events", sourceStart(start(i)), sourceEnd(start(i), end(i)))
    }

    /// One statement at token `i`: the index after it.
    private func statement(_ i: Int) -> Int {
        let t = type(i)
        switch t {
        case TimelineTok.newline:
            return i + 1
        case TimelineTok.title:
            title = utf16String(Array(tokenUnits(i).dropFirst(6)))
            span(i, i, .title)
            return i + 1
        case TimelineTok.accTitle, TimelineTok.accDescr:
            if endedInState(i + 1) {
                // The value took nothing at the very end: Jison then has no EOF token.
                return unterminated(i, i + 2)
            }
            let value = MermaidLexing.jsTrim(tokenText(i + 1))
            if t == TimelineTok.accTitle { accTitle = MermaidLexing.accTitle(value) } else { accDescr = MermaidLexing.accDescription(value) }
            span(i, i + 1, .accessibility)
            return i + 2
        case TimelineTok.accDescrMultilineValue:
            // The input ended inside it (`TimelineTokens.endState`): its text runs to the end and the
            // lexer gave one more empty value there. A description straight after a closed one
            // (`accDescr {a} accDescr {b}`) is read as unclosed too, though Mermaid takes both.
            if endedInState(i + 1) || endedInState(i) || type(i + 1) == TimelineTok.accDescrMultilineValue {
                return unterminated(i, tokens.size - 1)
            }
            accDescr = MermaidLexing.accDescription(MermaidLexing.jsTrim(tokenText(i)))
            span(i, i, .accessibility)
            return i + 1
        case TimelineTok.section:
            if ctx.overLimit(sections.count, ctx.limits.maxSubgraphs, .tooManySubgraphs, "sections", sourceStart(start(i)), sourceEnd(start(i), end(i))) {
                return tokens.size
            }
            let name = utf16String(Array(tokenUnits(i).dropFirst(8)))
            currentSection = sections.count
            sections.append(TimelineSection(name, "section:\(sections.count)", ctx.range(sourceStart(start(i)), sourceEnd(start(i), end(i)))))
            span(i, i, .subgraph)
            return i + 1
        case TimelineTok.period:
            if overNodes(i) { return tokens.size }
            nodeCount += 1
            let k = periods.count
            let name = currentSection >= 0 ? sections[currentSection].name : ""
            periods.append(
                TimelinePeriod(
                    tokenText(i), "period:\(k)", currentSection >= 0 ? currentSection : nil, name, [],
                    ctx.range(sourceStart(start(i)), sourceEnd(start(i), end(i)))
                )
            )
            span(i, i, .declaration)
            return i + 1
        case TimelineTok.event:
            if periods.isEmpty {
                ctx.problem(TimelineFamily.eventWithoutPeriod, "An event needs a time period before it", sourceStart(start(i)), sourceEnd(start(i), end(i)))
                return skip(i, i)
            }
            if overNodes(i) { return tokens.size }
            nodeCount += 1
            let k = periods.count - 1
            let period = periods[k]
            let event = TimelineEvent(
                utf16String(Array(tokenUnits(i).dropFirst(2))), "event:\(k).\(period.events.count)",
                ctx.range(sourceStart(start(i)), sourceEnd(start(i), end(i)))
            )
            periods[k] = period.withEvent(event)
            span(i, i, .declaration)
            return i + 1
        case TimelineTok.timeline, TimelineTok.timelineLR, TimelineTok.timelineTD:
            problem(i, "'timeline' only belongs on the first line")
            return skip(i, i)
        default: // INVALID
            problem(i, "")
            return skip(i, i)
        }
    }

    /// Whether token `k` is the last before the END, a value the lexer gave as the input ran out in an
    /// accessibility state (`TimelineTokens.endState`): no EOF follows it.
    private func endedInState(_ k: Int) -> Bool { k == tokens.size - 2 && tokens.endState != TimelineLexer.initial }

    /// The input ended inside the statement at token `first` (an accessibility value or description),
    /// where Jison gives no EOF token: the problem at `endToken` (the END), and the END to stop at.
    private func unterminated(_ first: Int, _ endToken: Int) -> Int {
        problem(endToken, "")
        endReported = true
        if ctx.stopped { return tokens.size }
        span(first, endToken - 1, .skipped)
        return endToken
    }

    /// After a problem at token `i` (the statement from `first`): in lenient mode, a skipped statement.
    private func skip(_ first: Int, _ i: Int) -> Int {
        if ctx.stopped { return tokens.size }
        span(first, i, .skipped)
        return i + 1
    }
}
