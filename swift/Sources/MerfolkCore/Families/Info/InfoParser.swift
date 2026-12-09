// The info diagram lexer and parser: internal. Port changes line by line to InfoParser.kt.
//
// Mermaid 12.2.0 parses info diagrams with a Langium grammar (packages/parser/src/language/info/
// info.langium, tokenBuilder.ts and common/common.langium, MIT, Copyright (c) 2014 - 2022 Knut
// Sveidqvist; see THIRD_PARTY_NOTICES.md); its parser (diagrams/info/infoParser.ts) only checks the
// source, and its database (infoDb.ts) holds nothing but the version. Mermaid rejects the source on any
// lexer or parser error, so strict mode stops at the first problem. The lexer is Chevrotain's as
// Langium builds it, as for pie charts: at each position the token types are tried in order and the
// first that matches wins (white space and line breaks first, then the keywords `showInfo` and
// `info`, each followed by white space, `%%` or the end, then ACC_DESCR, ACC_TITLE, TITLE, and the
// hidden YAML, DIRECTIVE and comment rules); where none matches, characters are skipped one at a time
// until one does, and that run is a lexer error. The grammar uses no STRING, number or ID terminal,
// so its lexer has none: `info unsupported` is a lexer error.
//
// The grammar: line breaks, `info`, line breaks, an optional `showInfo` and line breaks, then any
// number of `title`, `accTitle` and `accDescr` statements, each followed by line breaks or the end.
// So `showInfo` may share the header's line or have its own, a statement may follow `info` or
// `showInfo` on its line, and nothing but those statements comes after the first of them.
//
// The common terminals are LangiumTerminals'.

final class InfoParser {
    private let ctx: ParseContext
    // The text after Mermaid's cleanupText (MermaidSource rewrites attribute quotes in tags).
    private let text: [UInt16]
    private let n: Int
    private let t: LangiumTerminals

    // The current token.
    private var kind = InfoParser.eof
    private var tokStart = 0
    private var tokEnd = 0

    /// Where the lexer reads the next token.
    private var pos = 0

    /// End of the token before the current one.
    private var prevEnd = 0

    /// Why the current error token failed: `LangiumTerminals.plain`, or an unterminated construct.
    private var errorWhy = LangiumTerminals.plain

    // What the grammar read, as Langium's tree keeps it.
    private var headerStart = 0
    private var headerEnd = 0
    private var showInfo = false

    /// Whether a title or accessibility statement was read: `showInfo` no longer belongs.
    private var pastShowInfo = false
    private var title: String?
    private var accTitle: String?
    private var accDescr: String?

    init(_ ctx: ParseContext) {
        self.ctx = ctx
        text = ctx.text
        n = text.count
        t = LangiumTerminals(text, ctx.virtualNewline)
    }

    private var faulted: Bool { ctx.faulted || t.fault }

    /// The unit at `i`, checked: out of range is a fault (MF9001), as Kotlin's index would throw.
    private func at(_ i: Int) -> UInt16 { text.checked(i, or: 0, fault: &ctx.fault) }

    func parse() -> ParseResult {
        let reader = ctx.readConfig(InfoFamily.configSection())
        if ctx.stopped { return ctx.result(nil) }
        advance()
        while kind == InfoParser.newline { advance() }
        header()
        while !ctx.stopped && !faulted {
            if !ctx.step(tokStart) { break }
            switch kind {
            case InfoParser.newline: advance()
            case InfoParser.eof: return finish(reader)
            case InfoParser.showInfoKind: if showInfo || pastShowInfo { wrong() } else { showInfoStatement() }
            case InfoParser.titleKind, InfoParser.accTitleKind, InfoParser.accDescrKind: textStatement()
            default: wrong()
            }
        }
        return finish(reader)
    }

    private func finish(_ reader: ConfigReader?) -> ParseResult {
        if t.fault { ctx.fault = true }
        ctx.holdFrom(t.heldFrom)
        if ctx.rejected { return ctx.result(nil) }
        return ctx.result(.info(model(reader)))
    }

    // ---- Statements ----

    private func header() {
        let s = tokStart
        headerStart = s
        headerEnd = s
        if kind != InfoParser.info {
            problem("Expected 'info', found \(describe())")
            if ctx.stopped { return }
            skip(s)
            return
        }
        headerEnd = tokEnd
        advance()
        if kind == InfoParser.showInfoKind {
            showInfo = true
            advance()
        }
        if kind == InfoParser.newline {
            let real = tokStart < ctx.virtualNewline
            let e = tokEnd
            advance()
            addStatement(s, e, .header, real)
        } else {
            // A statement on the header's line (`info title Versions`), or the end.
            addStatement(s, prevEnd, .header, kind != InfoParser.eof)
        }
    }

    /// `showInfo` on a line of its own (or before a statement on its line), before any title.
    private func showInfoStatement() {
        let s = tokStart
        showInfo = true
        advance()
        if kind == InfoParser.newline {
            let real = tokStart < ctx.virtualNewline
            let e = tokEnd
            // At the input's end, the next token on its line completes it (`showInfo` then `t`), so the
            // streaming session parses again however the text grows.
            if !real { ctx.holdIfLast(prevEnd) }
            advance()
            addStatement(s, e, .setting, real)
        } else {
            addStatement(s, prevEnd, .setting, kind != InfoParser.eof)
        }
    }

    /// `title`, `accTitle` or `accDescr`, then a line break or the end.
    private func textStatement() {
        let s = tokStart
        let k = kind
        let value: String
        switch k {
        case InfoParser.titleKind: value = t.titleValue(tokStart, tokEnd)
        case InfoParser.accTitleKind: value = t.accTitleValue(tokStart, tokEnd)
        default: value = t.accDescrValue(tokStart, tokEnd)
        }
        advance()
        let what: String
        switch k {
        case InfoParser.titleKind: what = "the title"
        case InfoParser.accTitleKind: what = "the accessibility title"
        default: what = "the accessibility description"
        }
        if !lineEnd(s, k == InfoParser.titleKind ? .title : .accessibility, what) { return }
        pastShowInfo = true
        // Langium keeps the last value; an empty one leaves none.
        let v: String? = value.isEmpty ? nil : value
        switch k {
        case InfoParser.titleKind: title = v
        case InfoParser.accTitleKind: accTitle = v
        default: accDescr = v
        }
    }

    /// The line break (or the end) after a statement that began at `s`: its span, as `statementKind`.
    /// False, with the problem reported and the statement skipped, when something else follows.
    private func lineEnd(_ s: Int, _ statementKind: StatementKind, _ what: String) -> Bool {
        if kind == InfoParser.newline {
            let real = tokStart < ctx.virtualNewline
            let e = tokEnd
            advance()
            addStatement(s, e, statementKind, real)
            return true
        }
        if kind == InfoParser.eof {
            addStatement(s, prevEnd, statementKind, false)
            return true
        }
        problem("Expected a line break after \(what), found \(describe())")
        skip(s)
        return false
    }

    /// A token that does not belong where it is: the problem, then the rest of its line skipped.
    private func wrong() {
        let s = tokStart
        problem(statementMessage())
        skip(s)
    }

    private func statementMessage() -> String {
        switch kind {
        case InfoParser.showInfoKind: return "'showInfo' only belongs once, right after 'info' and before any title or accessibility statement"
        case InfoParser.info: return "'info' only belongs at the start"
        default: return "Expected a title or an accessibility statement, found \(describe())"
        }
    }

    /// A statement span, held incomplete after a `%%{`, `---` or `accDescr {` that later text may close.
    private func addStatement(_ s: Int, _ e: Int, _ statementKind: StatementKind, _ complete: Bool) {
        ctx.addStatement(s, e, statementKind, complete && (t.heldFrom < 0 || e <= t.heldFrom))
    }

    // ---- Problems ----

    /// The problem at the current token: a lexer error as such, otherwise `message`.
    private func problem(_ message: String) {
        if kind == InfoParser.error {
            if errorWhy == LangiumTerminals.unclosedDescription {
                ctx.problem(.unterminated, "An accessibility description is not closed with '}'", tokStart, tokEnd)
            } else {
                ctx.problem(.unrecognizedText, "Unrecognized text \(describe())", tokStart, tokEnd)
            }
            return
        }
        ctx.problem(.unexpectedToken, message, tokStart, tokEnd)
    }

    /// Lenient mode's skip over a statement that began at `s` and failed at the current token: through
    /// the next line break, recorded as skipped. It is incomplete when the input ended first or an
    /// unterminated block or `accDescr` with nothing after it made it fail: more text may mend it.
    private func skip(_ s: Int) {
        if ctx.stopped { return }
        var cutShort = false
        while kind != InfoParser.newline && kind != InfoParser.eof && !faulted {
            if kind == InfoParser.error && errorWhy != LangiumTerminals.plain { cutShort = true }
            advance()
        }
        // At the input's end, more text on its line may still mend it (`showInf` then `o`), so the
        // streaming session parses again however the text grows.
        if kind == InfoParser.newline {
            let e = tokEnd
            let real = tokStart < ctx.virtualNewline
            if !real { ctx.holdIfLast(prevEnd) }
            advance()
            addStatement(s, e, .skipped, real && !cutShort)
        } else {
            ctx.holdIfLast(prevEnd)
            addStatement(s, prevEnd, .skipped, false)
        }
    }

    private func describe() -> String {
        switch kind {
        case InfoParser.newline: return "a line break"
        case InfoParser.eof: return "the end of the input"
        default: return "'" + ctx.quote(text.checkedSlice(tokStart, tokEnd, fault: &ctx.fault)) + "'"
        }
    }

    private func model(_ reader: ConfigReader?) -> InfoModel {
        let fmTitle = reader?.title
        return InfoModel(
            Merfolk.mermaidVersion, ctx.range(headerStart, headerEnd), showInfo: showInfo, title: title, accTitle: accTitle,
            accDescr: accDescr, frontmatterTitle: (fmTitle?.isEmpty ?? true) ? nil : fmTitle,
            themeVariables: reader?.themeVariables() ?? []
        )
    }

    // ---- Lexer ----

    /// Reads the next visible token into `kind`, `tokStart` and `tokEnd`, skipping hidden ones.
    private func advance() {
        prevEnd = tokEnd
        while true {
            if pos >= n || faulted {
                kind = InfoParser.eof
                tokStart = n
                tokEnd = n
                return
            }
            let m = match(pos)
            if m.matched {
                if matched == InfoParser.hidden {
                    pos = m.end
                    continue
                }
                kind = matched
                tokStart = pos
                tokEnd = m.end
                pos = m.end
                return
            }
            // A lexer error: skip characters until some rule matches again.
            let s = pos
            errorWhy = m.failure
            var p = pos + 1
            while p < n && !match(p).matched { p += 1 }
            kind = InfoParser.error
            tokStart = s
            tokEnd = p
            pos = p
            return
        }
    }

    /// What `match` matched: a token kind or `hidden`.
    private var matched = InfoParser.eof

    /// The end of the first rule that matches at `p` (its kind in `matched`), or why none does: the
    /// reason of the last matcher tried that gave one (LangiumTerminals' rule).
    private func match(_ p: Int) -> TerminalMatch {
        var failed = TerminalMatch.noMatch
        let c = at(p)
        if c == ch(" ") || c == ch("\t") {
            matched = InfoParser.hidden
            return TerminalMatch(t.whitespaceEnd(p))
        }
        if c == ch("\n") {
            matched = InfoParser.newline
            return TerminalMatch(t.newlineEnd(p))
        }
        if c == ch("s") && t.keywordAt(InfoParser.showInfoWord, p) {
            matched = InfoParser.showInfoKind
            return TerminalMatch(p + InfoParser.showInfoWord.utf16.count)
        }
        if c == ch("i") && t.keywordAt(InfoParser.infoWord, p) {
            matched = InfoParser.info
            return TerminalMatch(p + InfoParser.infoWord.utf16.count)
        }
        if c == ch("a") {
            let d = t.accDescrEnd(p)
            if d.matched {
                matched = InfoParser.accDescrKind
                return d
            }
            failed = d
            let e = t.accTitleEnd(p)
            if e >= 0 {
                matched = InfoParser.accTitleKind
                return TerminalMatch(e)
            }
        }
        if c == ch("t") {
            let e = t.titleEnd(p)
            if e >= 0 {
                matched = InfoParser.titleKind
                return TerminalMatch(e)
            }
        }
        if c == ch("-") {
            let e = t.yamlEnd(p)
            if e >= 0 {
                // A block closed on the input's last line (its closing `---` may take the added line
                // break): a `showInfo` later on that line is completed by the next token there, so the
                // streaming session parses again however the text grows.
                ctx.holdIfLast(e)
                matched = InfoParser.hidden
                return TerminalMatch(e)
            }
        }
        if c == ch("%") {
            let e = t.commentEnd(p)
            if e >= 0 {
                matched = InfoParser.hidden
                return TerminalMatch(e)
            }
        }
        return failed
    }

    private static let eof = 0
    private static let newline = 1
    private static let info = 2
    private static let showInfoKind = 3
    private static let accDescrKind = 4
    private static let accTitleKind = 5
    private static let titleKind = 6
    private static let error = 7
    private static let hidden = 8

    private static let infoWord = "info"
    private static let showInfoWord = "showInfo"
}
