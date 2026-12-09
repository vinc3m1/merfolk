// The user journey parser: internal. Port changes line by line to JourneyParser.kt.
//
// After Mermaid 12.2.0's journey.jison (diagrams/user-journey/parser/, MIT, Copyright (c) 2014 - 2022
// Knut Sveidqvist) as its compiled lexer has the rules (first match wins, case-insensitive), and its
// journeyDb.js, with obsidianmd/pele@3a2f075's hand-written journey lexer as the model for doing
// that by hand (src/diagrams/journey/lexer.ts and parser.ts, MIT, Copyright (c) 2026 kepano). See
// THIRD_PARTY_NOTICES.md. merfolk's changes: merfolk's diagnostics, statement spans, limits and lenient
// mode; bare `title` and `section` read as Mermaid reads them (the next line becomes the text).
//
// Rules kept because Mermaid has them:
// - Jison compiles the comment rule `\%%(?!\{)[^\n]*` to `%(?!\{)[^\n]*`: one `%` where a token starts
//   begins a comment. `[^\}]%%[^\n]*` also skips any character but `}` followed by `%%`, and `#` starts
//   a comment too, except in an entity (`#amp;`, which Mermaid's encodeEntities hides first).
// - Statements need no separator; `;` is a lexer error.
// - `journey` (a word) where a statement could start is the header's token again, which the grammar
//   rejects. `title` and `section` need white space after them, which may be a line break: then the
//   next line is the text.
// - `accTitle\s*:\s*` and `accDescr\s*:\s*` take every line break after the colon; one at the end of
//   the source takes the last line break, and the grammar then never sees EOF, so Mermaid rejects it.

/// Token types of `JourneyLexer`.
enum JourneyTok {
    static let end = 0 // Jison's $end, after EOF (or alone, when a rule ran on the empty rest)
    static let eof = 1
    static let newline = 2
    static let journey = 3
    static let title = 4
    static let accTitle = 5
    static let accTitleValue = 6
    static let accDescr = 7
    static let accDescrValue = 8
    static let accDescrMultilineValue = 9
    static let section = 10
    static let taskName = 11
    static let taskData = 12
    static let colon = 13
    static let invalid = 14
}

/// The tokens of one source, offsets into the encoded text. `endState` is the lexer's state when the
/// input ran out: `JourneyLexer.initial` (the last token is EOF) unless it ran out in an accessibility
/// value or description, whose empty value is then the last token.
struct JourneyTokens {
    let types: [Int]
    let starts: [Int]
    let ends: [Int]
    let endState: Int
    var size: Int { types.count }
}

/// journey.jison's lexer on `t`, the entity-encoded text (see the file comment).
final class JourneyLexer {
    private let t: [UInt16]
    private let n: Int
    private var types: [Int] = []
    private var starts: [Int] = []
    private var ends: [Int] = []

    // Jison's state when the input ran out: the accessibility states are the only ones it can end in.
    private var endState = JourneyLexer.initial

    init(_ t: [UInt16]) {
        self.t = t
        self.n = t.count
    }

    private func at(_ i: Int) -> UInt16 { i >= 0 && i < n ? t[i] : 0 }

    private func emit(_ type: Int, _ s: Int, _ e: Int) {
        types.append(type)
        starts.append(s)
        ends.append(e)
    }

    private func lineEnd(_ p: Int) -> Int {
        var e = p
        while e < n && t[e] != ch("\n") { e += 1 }
        return e
    }

    private func spaces(_ p: Int) -> Int {
        var e = p
        while e < n && CharClasses.isJsSpace(t[e]) { e += 1 }
        return e
    }

    /// `word` (lower-case ASCII) at `p`, any case.
    private func word(_ p: Int, _ word: String) -> Bool {
        let w = Array(word.utf16)
        if p < 0 || p + w.count > n { return false }
        for k in 0..<w.count {
            let c = t[p + k]
            if c != w[k] && !(c >= ch("A") && c <= ch("Z") && c + 32 == w[k]) { return false }
        }
        return true
    }

    /// The end of `[^#\n;]+` (or with `:` too, when `colon`) from `p`: `p` when it matches nothing.
    private func textEnd(_ p: Int, _ colon: Bool) -> Int {
        var e = p
        while e < n {
            let c = t[e]
            if c == ch("#") || c == ch("\n") || c == ch(";") || (colon && c == ch(":")) { break }
            e += 1
        }
        return e
    }

    /// `accTitle\s*:\s*`, `accDescr\s*:\s*` or `accDescr\s*\{\s*` at `p`: the end, or -1; `punct` is ':' or '{'.
    private func accStart(_ p: Int, _ keyword: String, _ punct: UInt16) -> Int {
        if !word(p, keyword) { return -1 }
        let q = spaces(p + keyword.utf16.count)
        if q >= n || t[q] != punct { return -1 }
        return spaces(q + 1)
    }

    func tokenize() -> JourneyTokens {
        var p = 0
        while true {
            if p >= n {
                // The rest is empty: Jison marks the lexer done and tries its rules once more; `$` gives EOF.
                emit(JourneyTok.eof, n, n)
                break
            }
            let c = t[p]
            // `%(?!\{)[^\n]*`
            if c == ch("%") && (p + 1 >= n || t[p + 1] != ch("{")) {
                p = lineEnd(p)
                continue
            }
            // `[^\}]%%[^\n]*`
            if c != ch("}") && p + 2 < n && t[p + 1] == ch("%") && t[p + 2] == ch("%") {
                p = lineEnd(p + 3)
                continue
            }
            if c == ch("\n") {
                var e = p + 1
                while e < n && t[e] == ch("\n") { e += 1 }
                emit(JourneyTok.newline, p, e)
                p = e
                continue
            }
            if CharClasses.isJsSpace(c) {
                p = spaces(p)
                continue
            }
            if c == ch("#") {
                p = lineEnd(p)
                continue
            }
            if word(p, "journey") && (p + 7 >= n || !CharClasses.isWord(t[p + 7])) {
                emit(JourneyTok.journey, p, p + 7)
                p += 7
                continue
            }
            if word(p, "title") && p + 5 < n && CharClasses.isJsSpace(t[p + 5]) {
                let e = textEnd(p + 6, false)
                if e > p + 6 {
                    emit(JourneyTok.title, p, e)
                    p = e
                    continue
                }
            }
            var a = accStart(p, "acctitle", ch(":"))
            if a >= 0 {
                emit(JourneyTok.accTitle, p, a)
                p = value(a, JourneyTok.accTitleValue)
                if p < 0 { return result() }
                continue
            }
            a = accStart(p, "accdescr", ch(":"))
            if a >= 0 {
                emit(JourneyTok.accDescr, p, a)
                p = value(a, JourneyTok.accDescrValue)
                if p < 0 { return result() }
                continue
            }
            a = accStart(p, "accdescr", ch("{"))
            if a >= 0 {
                p = a
                // `[\}]` pops the state; `[^\}]*` is the value (empty too, at the end of the input).
                while true {
                    if p < n && t[p] == ch("}") {
                        p += 1
                        break
                    }
                    var e = p
                    while e < n && t[e] != ch("}") { e += 1 }
                    emit(JourneyTok.accDescrMultilineValue, p, e)
                    if p >= n {
                        endState = JourneyLexer.accDescrMultiline
                        return result()
                    }
                    p = e
                }
                continue
            }
            if word(p, "section") && p + 7 < n && CharClasses.isJsSpace(t[p + 7]) {
                let e = textEnd(p + 8, true)
                if e > p + 8 {
                    emit(JourneyTok.section, p, e)
                    p = e
                    continue
                }
            }
            if c != ch("#") && c != ch(":") && c != ch("\n") && c != ch(";") {
                let e = textEnd(p + 1, true)
                emit(JourneyTok.taskName, p, e)
                p = e
                continue
            }
            if c == ch(":") {
                let e = textEnd(p + 1, false)
                if e > p + 1 {
                    emit(JourneyTok.taskData, p, e)
                } else {
                    emit(JourneyTok.colon, p, p + 1)
                }
                p = max(e, p + 1)
                continue
            }
            emit(JourneyTok.invalid, p, p + 1)
            p += 1
        }
        return result()
    }

    /// An accessibility value `[^\n]*` at `p`. At the end of the input it is empty and the lexer is
    /// done: no EOF follows, so -1 (the caller stops). Otherwise the index after it.
    private func value(_ p: Int, _ type: Int) -> Int {
        let e = lineEnd(p)
        emit(type, p, e)
        if p < n { return e }
        endState = type == JourneyTok.accTitleValue ? JourneyLexer.accTitle : JourneyLexer.accDescr
        return -1
    }

    private func result() -> JourneyTokens { JourneyTokens(types: types, starts: starts, ends: ends, endState: endState) }

    static let initial = 0
    static let accTitle = 1
    static let accDescr = 2
    static let accDescrMultiline = 3
}

final class JourneyParser {
    private let ctx: ParseContext
    private let enc: ClassEntityText
    private let t: [UInt16]
    private var tokens = JourneyTokens(types: [], starts: [], ends: [], endState: JourneyLexer.initial)

    private var title: String?
    private var accTitle: String?
    private var accDescr: String?
    private var currentSection = ""
    private var sections: [String] = []
    private var tasks: [JourneyTask] = []

    // A problem already said that the input ended inside a statement.
    private var endReported = false

    // The last `\n` of the source (not the appended one): a statement is complete when one comes after it.
    private let lastNewline: Int

    // Where the source ends with a keyword that later text may still join to a later line (`title`,
    // `section`, `accTitle`, `accDescr` and white space): statements ending after it are incomplete.
    private let heldFrom: Int

    init(_ ctx: ParseContext) {
        self.ctx = ctx
        enc = ClassEntityText(ctx.text)
        t = enc.text
        var k = ctx.virtualNewline - 1
        while k >= 0 && ctx.char(k) != ch("\n") { k -= 1 }
        lastNewline = k
        heldFrom = ctx.holdFrom(JourneyParser.heldStart(ctx.text, ctx.virtualNewline))
    }

    func parse() -> ParseResult {
        let section = JourneyConfigSection()
        let reader = ctx.readConfig(section)
        if ctx.stopped { return ctx.result(nil) }
        tokens = JourneyLexer(t).tokenize()
        var i = 0
        if type(0) == JourneyTok.journey {
            statement(0, 1, .header)
            i = 1
        } else {
            // Mermaid's detector takes `journeyX`; its lexer does not.
            ctx.problem(.unexpectedToken, "Expected 'journey', found \(describe(0))", start(0), end(0))
            if ctx.stopped { return ctx.result(nil) }
            i = skip(0, 0)
        }
        while !ctx.stopped {
            if !ctx.step(start(i)) { break }
            let ty = type(i)
            if ty == JourneyTok.newline {
                i += 1
                continue
            }
            if ty == JourneyTok.eof { break }
            if ty == JourneyTok.end {
                // Past the last token with no EOF: the lexer ended in an accessibility state
                // (`JourneyTokens.endState`), so the grammar never got its EOF.
                if !endReported { endWithoutEof(i) }
                break
            }
            let next = statementAt(i)
            if next < 0 {
                if ctx.stopped { break }
                i = skip(i, -next - 1)
            } else {
                i = next
            }
        }
        if ctx.stopped && ctx.rejected { return ctx.result(nil) }
        return ctx.result(
            .journey(
                JourneyModel(
                    title, sections, tasks, accTitle: accTitle, accDescr: accDescr, frontmatterTitle: reader?.title,
                    themeVariables: reader?.themeVariables() ?? [], settings: section.settings()
                )
            )
        )
    }

    // MARK: Tokens

    private func type(_ i: Int) -> Int { i >= 0 && i < tokens.size ? tokens.types[i] : JourneyTok.end }

    /// Token `i`'s start in `ctx`'s text.
    private func start(_ i: Int) -> Int { i >= 0 && i < tokens.size ? enc.start(tokens.starts[i]) : ctx.text.count }

    private func end(_ i: Int) -> Int { i >= 0 && i < tokens.size ? enc.end(tokens.starts[i], tokens.ends[i]) : ctx.text.count }

    /// Encoded text from `s` to `e`, with the placeholders turned back.
    private func decoded(_ s: Int, _ e: Int) -> String {
        if s < 0 || s > e || e > t.count { return "" }
        return utf16String(ClassEntityText.decode(Array(t[s..<e])))
    }

    private func tokenText(_ i: Int) -> String {
        if i < 0 || i >= tokens.size { return "" }
        return decoded(tokens.starts[i], tokens.ends[i])
    }

    private func describe(_ i: Int) -> String {
        switch type(i) {
        case JourneyTok.newline: return "a line break"
        case JourneyTok.eof, JourneyTok.end: return "the end of the input"
        default: return "'" + ctx.quote(Array(tokenText(i).utf16)) + "'"
        }
    }

    // MARK: Statements

    private func statement(_ first: Int, _ last: Int, _ kind: StatementKind) {
        let s = start(first)
        let contentEnd = end(last - 1)
        var e = contentEnd
        if type(last) == JourneyTok.newline && start(last) < ctx.virtualNewline { e = start(last) + 1 }
        let complete = contentEnd <= lastNewline && !(heldFrom >= 0 && contentEnd > heldFrom)
        ctx.addStatement(s, max(s, e), kind, complete)
    }

    /// The statement at token `i`: the token after it, or `-(k + 1)` for the token `k` it failed at.
    private func statementAt(_ i: Int) -> Int {
        switch type(i) {
        case JourneyTok.title:
            // `$1.substr(6)`: after `title` and the one white space character.
            title = decoded(tokens.starts[i] + 6, tokens.ends[i])
            statement(i, i + 1, .title)
            return i + 1
        case JourneyTok.accTitle:
            if type(i + 1) != JourneyTok.accTitleValue { return fail(i + 1, "Expected an accessibility title, found \(describe(i + 1))") }
            if endedInState(i + 1) { return accAtEnd(i) }
            accTitle = MermaidLexing.accTitle(MermaidLexing.jsTrim(tokenText(i + 1)))
            statement(i, i + 2, .accessibility)
            return i + 2
        case JourneyTok.accDescr:
            if type(i + 1) != JourneyTok.accDescrValue { return fail(i + 1, "Expected an accessibility description, found \(describe(i + 1))") }
            if endedInState(i + 1) { return accAtEnd(i) }
            accDescr = MermaidLexing.accDescription(MermaidLexing.jsTrim(tokenText(i + 1)))
            statement(i, i + 2, .accessibility)
            return i + 2
        case JourneyTok.accDescrMultilineValue:
            if endedInState(i) {
                // `accDescr {` with no `}`: the lexer runs to the end and the grammar never sees EOF.
                // The keyword is before the first value of the block, not the empty one at the end
                // (from there the scan back could stop at a `{` inside the description).
                var f = i
                while f > 0 && type(f - 1) == JourneyTok.accDescrMultilineValue && tokens.ends[f - 1] == tokens.starts[f] { f -= 1 }
                let keyword = accDescrKeyword(start(f))
                endReported = true
                ctx.problem(.unterminated, "An accessibility description is not closed with '}'", keyword, ctx.virtualNewline)
                return -(i + 2)
            }
            accDescr = MermaidLexing.accDescription(MermaidLexing.jsTrim(tokenText(i)))
            var e = end(i)
            // The closing `}`, which the lexer drops.
            if e < ctx.text.count && ctx.char(e) == ch("}") { e += 1 }
            let s = accDescrKeyword(start(i))
            var stop = e
            if type(i + 1) == JourneyTok.newline && start(i + 1) == e && e < ctx.virtualNewline { stop = e + 1 }
            ctx.addStatement(s, stop, .accessibility, e <= lastNewline && !(heldFrom >= 0 && e > heldFrom))
            return i + 1
        case JourneyTok.section:
            let name = decoded(tokens.starts[i] + 8, tokens.ends[i])
            currentSection = name
            sections.append(name)
            statement(i, i + 1, .divider)
            return i + 1
        case JourneyTok.taskName:
            if type(i + 1) != JourneyTok.taskData {
                let task = ctx.quote(Array(MermaidLexing.jsTrim(tokenText(i)).utf16))
                if type(i + 1) == JourneyTok.colon {
                    return fail(i + 1, "Expected a score after '\(task):', found \(describe(i + 2))")
                }
                return fail(i + 1, "Expected ':' and a score after the task '\(task)', found \(describe(i + 1))")
            }
            if ctx.overLimit(tasks.count, ctx.limits.maxNodes, .tooManyNodes, "tasks", start(i), end(i + 1)) {
                return -(i + 1)
            }
            addTask(i)
            statement(i, i + 2, .declaration)
            return i + 2
        case JourneyTok.journey:
            return fail(i, "'journey' may only start the diagram")
        case JourneyTok.invalid:
            ctx.problem(.unrecognizedText, "Unrecognized text \(describe(i))", start(i), end(i))
            return -(i + 1)
        default:
            return fail(i, "Expected a task, a section, a title or an accessibility statement, found \(describe(i))")
        }
    }

    /// journeyDb's addTask: `data` is `:score` or `:score:people`; more colons are ignored.
    private func addTask(_ i: Int) {
        let name = tokenText(i)
        let ds = tokens.starts[i + 1] + 1
        let de = tokens.ends[i + 1]
        let data = ds <= de && de <= t.count ? Array(t[ds..<de]) : []
        let colon = data.firstIndex(of: ch(":")) ?? -1
        let scoreText = colon < 0 ? data : Array(data[0..<colon])
        var people: [String] = []
        if colon >= 0 {
            var next = -1
            var k = colon + 1
            while k < data.count {
                if data[k] == ch(":") {
                    next = k
                    break
                }
                k += 1
            }
            let list = next < 0 ? Array(data[(colon + 1)...]) : Array(data[(colon + 1)..<next])
            var from = 0
            while true {
                var comma = -1
                var c = from
                while c < list.count {
                    if list[c] == ch(",") {
                        comma = c
                        break
                    }
                    c += 1
                }
                let piece = comma < 0 ? Array(list[from...]) : Array(list[from..<comma])
                people.append(ClassEntityText.decode(MermaidLexing.jsTrim(utf16String(piece))))
                if comma < 0 { break }
                from = comma + 1
            }
        }
        let score = JsNumber.parse(utf16String(ClassEntityText.decode(scoreText)))
        tasks.append(JourneyTask("task:" + String(tasks.count), name, currentSection, score, people, ctx.range(start(i), end(i + 1))))
    }

    /// Whether token `k` is the last, the value the lexer gave as the input ran out in an accessibility
    /// state (`JourneyTokens.endState`): no EOF follows it.
    private func endedInState(_ k: Int) -> Bool { k == tokens.size - 1 && tokens.endState != JourneyLexer.initial }

    /// Where the `accDescr` keyword before a multi-line value at `valueStart` starts.
    private func accDescrKeyword(_ valueStart: Int) -> Int {
        var k = valueStart - 1
        while k >= 0 && ctx.char(k) != ch("{") { k -= 1 }
        k -= 1
        while k >= 0 && CharClasses.isJsSpace(ctx.char(k)) { k -= 1 }
        return max(0, k - 7)
    }

    /// `accTitle:` or `accDescr:` with only white space after it: its value took the last line break.
    private func accAtEnd(_ i: Int) -> Int {
        let what = type(i) == JourneyTok.accTitle ? "accTitle" : "accDescr"
        endReported = true
        ctx.problem(.unexpectedToken, "Expected text after '\(what):', found the end of the input", start(i), end(i))
        return -(i + 3)
    }

    /// A rule ran on the empty rest of the input before an accessibility value or description ended.
    private func endWithoutEof(_ i: Int) {
        ctx.problem(.unexpectedToken, "Expected the end of the input, found \(describe(i))", ctx.virtualNewline, ctx.virtualNewline)
    }

    private func fail(_ at: Int, _ message: String) -> Int {
        ctx.problem(.unexpectedToken, message, start(at), end(at))
        return -(at + 1)
    }

    /// Lenient mode's skip over a statement that failed at token `at` and started at `first`: through
    /// the next line break (or to the end). Records the statement as skipped.
    private func skip(_ first: Int, _ at: Int) -> Int {
        var k = max(at, first + 1)
        while type(k) != JourneyTok.newline && type(k) != JourneyTok.eof && type(k) != JourneyTok.end { k += 1 }
        let s = start(first)
        var e = k > first ? end(k - 1) : start(first)
        let cutShort = type(k) != JourneyTok.newline || start(k) >= ctx.virtualNewline
        if type(k) == JourneyTok.newline && start(k) < ctx.virtualNewline { e = start(k) + 1 }
        let complete = !cutShort && !(heldFrom >= 0 && e > heldFrom)
        ctx.addStatement(s, max(s, e), .skipped, complete)
        return type(k) == JourneyTok.newline ? k + 1 : k
    }

    private static let heldWords = ["title", "section", "acctitle", "accdescr"]

    /// Where `text` before `end` ends with a word that may yet take a later line: `title` or
    /// `section` and white space with a line break, or `accTitle` or `accDescr`, white space and
    /// perhaps their `:` or `{` and more white space. -1 when not.
    static func heldStart(_ text: [UInt16], _ end: Int) -> Int {
        var q = min(end, text.count) - 1
        while q >= 0 && CharClasses.isJsSpace(text[q]) { q -= 1 }
        if q < 0 { return -1 }
        var acc = false
        if text[q] == ch(":") || text[q] == ch("{") {
            acc = true
            q -= 1
            while q >= 0 && CharClasses.isJsSpace(text[q]) { q -= 1 }
            if q < 0 { return -1 }
        }
        for w in heldWords {
            if acc && !w.utf16HasPrefix("acc") { continue }
            let wu = Array(w.utf16)
            let s = q - wu.count + 1
            if s < 0 { continue }
            var ok = true
            for k in 0..<wu.count {
                let c = text[s + k]
                if c != wu[k] && !(c >= ch("A") && c <= ch("Z") && c + 32 == wu[k]) { ok = false }
            }
            if !ok { continue }
            if s > 0 && !CharClasses.isJsSpace(text[s - 1]) { continue }
            return s
        }
        return -1
    }
}
