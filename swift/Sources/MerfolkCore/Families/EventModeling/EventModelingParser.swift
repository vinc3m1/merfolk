// The event modeling diagram lexer and parser: internal. Port changes line by line to
// EventModelingParser.kt.
//
// Mermaid 12.2.0 parses event modeling diagrams with a Langium grammar (packages/parser/src/language/
// eventmodeling/event-modeling.langium, its token builder and the common value converter) and keeps the
// tree in its database (diagrams/eventmodeling/db.ts, whose setAst throws on a frame name given twice;
// MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md). Mermaid rejects the
// source on any lexer or parser error and on a repeated frame name, so strict mode stops at the first.
//
// The lexer is Chevrotain's as Langium 4.4 builds it: at each position the token types are tried in
// order and the first match wins. The keywords first, longest first, each of letters giving way to an
// identifier that is longer (`events`, `tf01`), and `eventmodeling` only before white space, `%%` or
// the end; then EM_ID (`[_a-zA-Z][\w_]*`), EM_FID (`\d{1,3}`), the inline value
// (`\{(.*)\}|"(.*)"|'(.*)'`, greedy on its line), the block
// (`\{[\t ]*\r?\n(?:[\S\s]*?\r?\n)?\}(?:\r?\n|(?!\S))`); the grammar's `accDescr`, `accTitle` and
// `title` terminals, which start with `[\t ]*`, so they match after spaces or tabs on a line (at a
// letter EM_ID matches first); white space (`\s+`, line breaks included: the grammar has no line break
// token); then the hidden YAML, DIRECTIVE, `%%` comment, `/* */` and `//` rules. Where none matches,
// characters are skipped until one does, and that run is a lexer error.
//
// The grammar: `eventmodeling`, then any number of frames (`tf`/`timeframe`/`rf`/`resetframe`), data
// blocks, notes, entities and given-when-then specifications, in any order, on any lines.

final class EventModelingParser {
    private let ctx: ParseContext
    private let text: [UInt16]
    private let n: Int
    private let t: LangiumTerminals

    /// The source's last line break: a token that ends after it may still change as text is appended.
    private let lastNewline: Int

    init(_ ctx: ParseContext) {
        self.ctx = ctx
        text = MermaidLexing.attributeQuotes(ctx.text)
        n = text.count
        t = LangiumTerminals(text, ctx.virtualNewline)
        var i = ctx.virtualNewline - 1
        while i >= 0 && ctx.char(i) != ch("\n") { i -= 1 }
        lastNewline = i
    }

    private var kind = EventModelingParser.eof
    private var tokStart = 0
    private var tokEnd = 0
    private var pos = 0
    private var prevEnd = 0
    private var errorWhy = LangiumTerminals.plain
    private var tokens = 0

    /// Where a construct starts that more text could change (a block's `{` with no closing `}` line yet,
    /// an empty block a later `}` line would extend, an unclosed block comment), or -1: no statement after it is
    /// complete. `LangiumTerminals.heldFrom` keeps the YAML and directive ones.
    private var ownHeldFrom = -1

    // Searches that found nothing, kept so a later one in the same stretch fails at once.
    private var blockNoCloseFrom = -1
    private var commentNoCloseFrom = -1

    // The inline value's closing characters on the line of `lineFrom`: their last places, or -1.
    private var lineFrom = -1
    private var lineTo = -1
    private var lastBrace = -1
    private var lastDouble = -1
    private var lastSingle = -1

    // The tree.
    private var frames: [EventModelingFrame] = []
    private var data: [EventModelingData] = []
    private var notes: [EventModelingNote] = []
    private var entities: [EventModelingEntity] = []
    private var gwts: [EventModelingGwt] = []
    private var frameNames = Set<[UInt16]>() // lookup only, never iterated
    private var statementCount = 0
    private var sourceCount = 0
    private var title: String?
    private var accTitle: String?
    private var accDescr: String?

    private var faulted: Bool { ctx.faulted || t.fault }

    /// The unit at `i`, checked: out of range is a fault (MF9001), as Kotlin's index would throw.
    private func at(_ i: Int) -> UInt16 { text.checked(i, or: 0, fault: &ctx.fault) }

    func parse() -> ParseResult {
        let section = EventModelingConfigSection()
        let reader = ctx.readConfig(section)
        if ctx.stopped { return ctx.result(nil) }
        advance()
        header()
        statements: while !ctx.stopped {
            if !ctx.step(tokStart, tokens) { break }
            tokens = 0
            switch kind {
            case EventModelingParser.eof: break statements
            case EventModelingParser.tf, EventModelingParser.timeframe, EventModelingParser.rf, EventModelingParser.resetframe: frame()
            case EventModelingParser.dataKey: dataStatement()
            case EventModelingParser.note: note()
            case EventModelingParser.entity: entity()
            case EventModelingParser.gwt: gwt()
            case EventModelingParser.title, EventModelingParser.accTitle, EventModelingParser.accDescr: textStatement()
            default:
                let s = tokStart
                problem(statementMessage())
                skip(s)
            }
        }
        if t.fault { ctx.fault = true }
        ctx.holdFrom(heldFrom())
        if ctx.rejected { return ctx.result(nil) }
        let fmTitle = reader?.title
        let model = EventModelingModel(
            frames, data: data, notes: notes, entities: entities, gwts: gwts, title: title, accTitle: accTitle, accDescr: accDescr,
            padding: section.padding ?? EventModelingModel.defaultPadding, frontmatterTitle: (fmTitle ?? "").isEmpty ? nil : fmTitle,
            themeVariables: reader?.themeVariables() ?? []
        )
        return ctx.result(.eventModeling(model))
    }

    // MARK: Statements

    private func header() {
        let s = tokStart
        if kind != EventModelingParser.header {
            problem("Expected 'eventmodeling', found \(describe())")
            skip(s)
            return
        }
        let e = tokEnd
        advance()
        // The keyword is followed by white space, `%%` or the end: once anything follows, it is final.
        ctx.addStatement(s, e, .header, e < ctx.virtualNewline && (heldFrom() < 0 || e <= heldFrom()))
    }

    /// EM_TITLE, EM_ACC_TITLE or EM_ACC_DESCR (after spaces or tabs on a line): the last of each is kept,
    /// the whole token as Langium keeps it (no clean-up: the value converter cleans only the common
    /// grammar's rules), through commonDb's setter (`accTitle` without its leading white space,
    /// `accDescr` without the white space after each line break).
    private func textStatement() {
        let s = tokStart
        let k = kind
        let value = word()
        advance()
        switch k {
        case EventModelingParser.title: title = value
        case EventModelingParser.accTitle: accTitle = MermaidLexing.accTitle(value)
        default: accDescr = MermaidLexing.accDescription(value)
        }
        // The token starts with the white space before the word: the statement starts at the word.
        var w = s
        while w < prevEnd && (at(w) == ch(" ") || at(w) == ch("\t")) { w += 1 }
        addStatement(w, prevEnd, k == EventModelingParser.title ? .title : .accessibility)
    }

    /// `tf`, `timeframe`, `rf` or `resetframe`, its name, type, qualified name, sources, data reference and inline value.
    private func frame() {
        let s = tokStart
        let reset = kind == EventModelingParser.rf || kind == EventModelingParser.resetframe
        let keyword = word()
        advance()
        if kind != EventModelingParser.fid { return fail(s, "Expected the frame's name (one to three digits) after '\(keyword)', found \(describe())") }
        let name = word()
        advance()
        if kind != EventModelingParser.type {
            return fail(s, "Expected a model entity type (ui, pcr, rmo, cmd, evt or their long names) after frame \(name), found \(describe())")
        }
        let entityType = word()
        advance()
        guard let identifier = qualifiedName(s, "frame \(name)") else { return }
        var sources: [String] = []
        while kind == EventModelingParser.arrow {
            advance()
            if kind != EventModelingParser.fid { return fail(s, "Expected a frame name after '->>', found \(describe())") }
            if ctx.overLimit(sourceCount, ctx.limits.maxEdges, .tooManyEdges, "frame sources", tokStart, tokEnd) { return }
            sourceCount += 1
            sources.append(word())
            advance()
        }
        var dataReference: String?
        if kind == EventModelingParser.openRef {
            advance()
            if kind != EventModelingParser.id { return fail(s, "Expected a data block's name after '[[', found \(describe())") }
            dataReference = word()
            advance()
            if kind != EventModelingParser.closeRef { return fail(s, "Expected ']]' after the data block's name, found \(describe())") }
            advance()
        }
        var dataType: String?
        var dataInline: String?
        if kind == EventModelingParser.backtick {
            guard let d = self.dataType(s) else { return }
            dataType = d
            if kind != EventModelingParser.inline {
                return fail(s, "Expected an inline value ({…}, \"…\" or '…') after the data type, found \(describe())")
            }
        }
        if kind == EventModelingParser.inline {
            dataInline = word()
            advance()
        }
        let e = prevEnd
        if !counted(s, e) { return }
        if !frameNames.insert(Array(name.utf16)).inserted {
            ctx.problem(EventModelingParser.duplicateFrame, "Duplicate event modeling frame ID \"\(name)\"", s, e)
            if ctx.stopped { return }
            addStatement(s, e, .skipped)
            return
        }
        frames.append(EventModelingFrame(name, reset, entityType, identifier, sources, dataReference, dataType, dataInline, "frame:" + name, ctx.range(s, e)))
        addStatement(s, e, .declaration)
    }

    /// `data <name>`, an optional data type and a block.
    private func dataStatement() {
        let s = tokStart
        advance()
        if kind != EventModelingParser.id { return fail(s, "Expected the data block's name after 'data', found \(describe())") }
        let name = word()
        advance()
        var dataType: String?
        if kind == EventModelingParser.backtick {
            guard let d = self.dataType(s) else { return }
            dataType = d
        }
        if kind != EventModelingParser.block { return fail(s, blockMessage("data " + name)) }
        let block = word()
        advance()
        let e = prevEnd
        if !counted(s, e) { return }
        data.append(EventModelingData(name, dataType, block, ctx.range(s, e)))
        addStatement(s, e, .declaration)
    }

    /// `note <frame>`, an optional data type and a block.
    private func note() {
        let s = tokStart
        advance()
        if kind != EventModelingParser.fid { return fail(s, "Expected a frame name after 'note', found \(describe())") }
        let frame = word()
        advance()
        var dataType: String?
        if kind == EventModelingParser.backtick {
            guard let d = self.dataType(s) else { return }
            dataType = d
        }
        if kind != EventModelingParser.block { return fail(s, blockMessage("the note")) }
        let block = word()
        advance()
        let e = prevEnd
        if !counted(s, e) { return }
        notes.append(EventModelingNote(frame, dataType, block, ctx.range(s, e)))
        addStatement(s, e, .note)
    }

    /// `entity <qualified name>`.
    private func entity() {
        let s = tokStart
        advance()
        guard let name = qualifiedName(s, "'entity'") else { return }
        let e = prevEnd
        if !counted(s, e) { return }
        entities.append(EventModelingEntity(name, ctx.range(s, e)))
        addStatement(s, e, .declaration)
    }

    /// `gwt <frame> given <entries> [when <entries>] then <entries>`.
    private func gwt() {
        let s = tokStart
        advance()
        if kind != EventModelingParser.fid { return fail(s, "Expected a frame name after 'gwt', found \(describe())") }
        let frame = word()
        advance()
        if kind != EventModelingParser.given { return fail(s, "Expected 'given' after the frame name, found \(describe())") }
        advance()
        guard let given = entries(s, "given") else { return }
        var whens: [EventModelingGwtEntry] = []
        if kind == EventModelingParser.when {
            advance()
            guard let w = entries(s, "when") else { return }
            whens = w
        }
        if kind != EventModelingParser.then { return fail(s, "Expected 'when' or 'then' after the 'given' entries, found \(describe())") }
        advance()
        guard let thens = entries(s, "then") else { return }
        let e = prevEnd
        if !counted(s, e) { return }
        gwts.append(EventModelingGwt(frame, given, whens, thens, ctx.range(s, e)))
        addStatement(s, e, .declaration)
    }

    /// One or more `<type> <name>` entries after `after`; nil, with the problem reported, when there is none or one is cut short.
    private func entries(_ s: Int, _ after: String) -> [EventModelingGwtEntry]? {
        var out: [EventModelingGwtEntry] = []
        if kind != EventModelingParser.type {
            fail(s, "Expected a model entity type and a name after '\(after)', found \(describe())")
            return nil
        }
        while kind == EventModelingParser.type {
            let type = word()
            advance()
            if kind != EventModelingParser.id {
                fail(s, "Expected an entity's name after '\(type)', found \(describe())")
                return nil
            }
            out.append(EventModelingGwtEntry(type, word()))
            advance()
        }
        return out
    }

    /// EM_ID (`.` EM_ID)*, the parts joined with `.`; nil, with the problem reported and the statement
    /// from `s` skipped, when it is cut short.
    private func qualifiedName(_ s: Int, _ after: String) -> String? {
        if kind != EventModelingParser.id {
            fail(s, "Expected a name after \(after), found \(nameDescription())")
            return nil
        }
        var b = word()
        advance()
        while kind == EventModelingParser.dot {
            advance()
            if kind != EventModelingParser.id {
                fail(s, "Expected a name after '.', found \(nameDescription())")
                return nil
            }
            b += "." + word()
            advance()
        }
        return b
    }

    /// `` `type` ``: the data type; nil, with the problem reported and the statement from `s` skipped, when it is not one.
    private func dataType(_ s: Int) -> String? {
        advance()
        if kind != EventModelingParser.datatype {
            fail(s, "Expected a data type (json, jsobj, figma, salt, uri, md, html or text) after '`', found \(describe())")
            return nil
        }
        let type = word()
        advance()
        if kind != EventModelingParser.backtick {
            fail(s, "Expected '`' after the data type, found \(describe())")
            return nil
        }
        advance()
        return type
    }

    private func blockMessage(_ what: String) -> String {
        "Expected a block after \(what): '{' at the end of its line, then lines, then '}' at the start of a line; found \(describe())"
    }

    /// One more statement against the node limit; false, with the limit's error, when it would go over.
    private func counted(_ s: Int, _ e: Int) -> Bool {
        if ctx.overLimit(statementCount, ctx.limits.maxNodes, .tooManyNodes, "event modeling frames and other statements", s, e) { return false }
        statementCount += 1
        return true
    }

    /// A statement span from `s` to `e`, complete once the token after it can no longer change.
    private func addStatement(_ s: Int, _ e: Int, _ statementKind: StatementKind) {
        ctx.addStatement(s, e, statementKind, nextStable())
    }

    /// Whether the current token (the one after a statement) is final: it ends before the source's
    /// last line break, and no construct that more text could change starts before it. Only then can
    /// appended text not continue the statement before it.
    private func nextStable() -> Bool {
        if kind == EventModelingParser.eof || tokEnd > lastNewline { return false }
        let h = heldFrom()
        return h < 0 || tokStart < h
    }

    private func heldFrom() -> Int {
        let a = ownHeldFrom
        let b = t.heldFrom
        if a < 0 { return b }
        if b < 0 { return a }
        return a < b ? a : b
    }

    private func statementMessage() -> String {
        if kind == EventModelingParser.header { return "'eventmodeling' only belongs at the start" }
        if kind == EventModelingParser.id {
            let w = word()
            let u = Array(w.utf16)
            if u == Array(LangiumTerminals.titleWord.utf16) || u == Array(LangiumTerminals.accTitleWord.utf16)
                || u == Array(LangiumTerminals.accDescrWord.utf16)
            {
                return "Mermaid's lexer reads '\(w)' here as a name: it reads a '\(w)' statement only after a space or tab on a line, as in 'eventmodeling \(w) …'"
            }
        }
        return "Expected a frame (tf, rf), data, note, entity or gwt, found \(describe())"
    }

    // MARK: Problems

    /// `problem` at the current token, then the statement from `s` skipped.
    private func fail(_ s: Int, _ message: String) {
        problem(message)
        skip(s)
    }

    /// The problem at the current token: a lexer error as such, otherwise `message`.
    private func problem(_ message: String) {
        if kind == EventModelingParser.error {
            switch errorWhy {
            case LangiumTerminals.unclosedDouble:
                ctx.problem(.unterminated, "A quoted value is not closed with '\"' on its line", tokStart, tokStart + 1)
            case LangiumTerminals.unclosedSingle:
                ctx.problem(.unterminated, "A quoted value is not closed with \"'\" on its line", tokStart, tokStart + 1)
            case EventModelingParser.unclosedInline:
                ctx.problem(.unterminated, "An inline value is not closed with '}' on its line", tokStart, tokStart + 1)
            case EventModelingParser.unclosedBlock:
                ctx.problem(.unterminated, "A block is not closed with '}' at the start of a line", tokStart, tokStart + 1)
            case EventModelingParser.unclosedComment:
                ctx.problem(.unterminated, "A comment is not closed with '*/'", tokStart, tokStart + 2)
            default: ctx.problem(.unrecognizedText, "Unrecognized text \(describe())", tokStart, tokEnd)
            }
            return
        }
        ctx.problem(.unexpectedToken, message, tokStart, tokEnd)
    }

    /// Lenient mode's skip over a statement that began at `s` and failed at the current token: up to the
    /// next statement keyword (`tf`, `timeframe`, `rf`, `resetframe`, `data`, `note`, `entity`, `gwt`,
    /// which no statement takes elsewhere) or the end, recorded as skipped.
    private func skip(_ s: Int) {
        if ctx.stopped { return }
        while kind != EventModelingParser.eof && !isStatementStart(kind) { advance() }
        ctx.addStatement(s, prevEnd > s ? prevEnd : tokStart, .skipped, nextStable())
    }

    private func isStatementStart(_ k: Int) -> Bool {
        k == EventModelingParser.tf || k == EventModelingParser.timeframe || k == EventModelingParser.rf || k == EventModelingParser.resetframe
            || k == EventModelingParser.dataKey || k == EventModelingParser.note || k == EventModelingParser.entity || k == EventModelingParser.gwt
    }

    private func word() -> String { utf16String(text.checkedSlice(tokStart, tokEnd, fault: &ctx.fault)) }

    private func describe() -> String {
        switch kind {
        case EventModelingParser.eof: return "the end of the input"
        default: return "'" + ctx.quote(text.checkedSlice(tokStart, tokEnd, fault: &ctx.fault)) + "'"
        }
    }

    /// `describe`, saying when a keyword stands where a name goes (`tf 01 ui data`).
    private func nameDescription() -> String {
        if kind != EventModelingParser.eof && kind != EventModelingParser.error && kind != EventModelingParser.id && kind != EventModelingParser.fid
            && CharClasses.isWord(at(tokStart)) && !CharClasses.isDigit(at(tokStart))
        {
            return describe() + ", a keyword, which cannot be a name"
        }
        return describe()
    }

    // MARK: Lexer

    /// Reads the next visible token into `kind`, `tokStart` and `tokEnd`, skipping hidden ones.
    private func advance() {
        prevEnd = tokEnd
        tokens += 1
        while true {
            if pos >= n || faulted {
                kind = EventModelingParser.eof
                tokStart = n
                tokEnd = n
                return
            }
            let m = match(pos)
            if m.matched {
                if matched == EventModelingParser.hidden {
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
            kind = EventModelingParser.error
            tokStart = s
            tokEnd = p
            pos = p
            return
        }
    }

    /// What `match` matched: a token kind or `hidden`.
    private var matched = EventModelingParser.eof

    /// The end of the first rule that matches at `p` (its kind in `matched`), or why none does.
    private func match(_ p: Int) -> TerminalMatch {
        let c = at(p)
        if c == ch(" ") || c == ch("\t") {
            // EM_ACC_DESCR, EM_ACC_TITLE and EM_TITLE start with `[\t ]*` and come before white space:
            // after spaces or tabs on a line they win (at a letter, EM_ID does).
            var q = p + 1
            while q < n && (text[q] == ch(" ") || text[q] == ch("\t")) { q += 1 }
            if q < n && text[q] == ch("a") {
                let d = t.accDescrEnd(q)
                if d.matched {
                    matched = EventModelingParser.accDescr
                    return d
                }
                let e = t.accTitleEnd(q)
                if e >= 0 {
                    matched = EventModelingParser.accTitle
                    return TerminalMatch(e)
                }
            }
            if q < n && text[q] == ch("t") {
                let e = t.titleEnd(q)
                if e >= 0 {
                    matched = EventModelingParser.title
                    return TerminalMatch(e)
                }
            }
        }
        if CharClasses.isJsSpace(c) {
            var e = p + 1
            while e < n && CharClasses.isJsSpace(text[e]) { e += 1 }
            matched = EventModelingParser.hidden
            return TerminalMatch(e)
        }
        if (c >= ch("a") && c <= ch("z")) || (c >= ch("A") && c <= ch("Z")) || c == ch("_") {
            var e = p + 1
            while e < n && CharClasses.isWord(text[e]) { e += 1 }
            matched = keyword(p, e)
            return TerminalMatch(e)
        }
        if c >= ch("0") && c <= ch("9") {
            var e = p + 1
            while e < n && e < p + 3 && text[e] >= ch("0") && text[e] <= ch("9") { e += 1 }
            matched = EventModelingParser.fid
            return TerminalMatch(e)
        }
        switch c {
        case ch("-"):
            if MermaidSource.startsWith(text, "->>", p) {
                matched = EventModelingParser.arrow
                return TerminalMatch(p + 3)
            }
            let y = t.yamlEnd(p)
            if y >= 0 {
                matched = EventModelingParser.hidden
                return TerminalMatch(y)
            }
        case ch("["):
            if p + 1 < n && text[p + 1] == ch("[") {
                matched = EventModelingParser.openRef
                return TerminalMatch(p + 2)
            }
        case ch("]"):
            if p + 1 < n && text[p + 1] == ch("]") {
                matched = EventModelingParser.closeRef
                return TerminalMatch(p + 2)
            }
        case ch("`"):
            matched = EventModelingParser.backtick
            return TerminalMatch(p + 1)
        case ch("."):
            matched = EventModelingParser.dot
            return TerminalMatch(p + 1)
        case ch("{"):
            let e = inlineEnd(p)
            if e >= 0 {
                matched = EventModelingParser.inline
                return TerminalMatch(e)
            }
            let b = blockEnd(p)
            if b >= 0 {
                matched = EventModelingParser.block
                return TerminalMatch(b)
            }
            return TerminalMatch.failed(blockOpener(p) >= 0 ? EventModelingParser.unclosedBlock : EventModelingParser.unclosedInline)
        case ch("\""), ch("'"):
            let e = inlineEnd(p)
            if e >= 0 {
                matched = EventModelingParser.inline
                return TerminalMatch(e)
            }
            return TerminalMatch.failed(c == ch("\"") ? LangiumTerminals.unclosedDouble : LangiumTerminals.unclosedSingle)
        case ch("%"):
            let e = t.commentEnd(p)
            if e >= 0 {
                matched = EventModelingParser.hidden
                return TerminalMatch(e)
            }
        case ch("/"):
            if p + 1 < n && text[p + 1] == ch("*") {
                let e = commentClose(p)
                if e >= 0 {
                    matched = EventModelingParser.hidden
                    return TerminalMatch(e)
                }
                return TerminalMatch.failed(EventModelingParser.unclosedComment)
            }
            if p + 1 < n && text[p + 1] == ch("/") {
                var e = p + 2
                while e < n && text[e] != ch("\n") && text[e] != ch("\r") { e += 1 }
                matched = EventModelingParser.hidden
                return TerminalMatch(e)
            }
        default: break
        }
        return TerminalMatch.noMatch
    }

    /// The token of the word `[p, e)`: a keyword when it is one (`eventmodeling` only before white space,
    /// `%%` or the end; otherwise the keyword `event` gives way to the longer identifier), else EM_ID.
    private func keyword(_ p: Int, _ e: Int) -> Int {
        let len = e - p
        for k in EventModelingParser.keywords.indices {
            let w = EventModelingParser.keywords[k]
            if w.count != len || !MermaidSource.startsWith(text, w, p) { continue }
            if EventModelingParser.keywordKinds[k] == EventModelingParser.header
                && !(e >= n || CharClasses.isJsSpace(text[e]) || MermaidSource.startsWith(text, "%%", e))
            {
                return EventModelingParser.id
            }
            return EventModelingParser.keywordKinds[k]
        }
        return EventModelingParser.id
    }

    /// EM_DATA_INLINE at `p` (`{`, `"` or `'`): through the last closing character (`}`, or the same quote)
    /// after `p` on its line (`.` stops at `\n`, `\r`, U+2028 and U+2029), or -1 when there is none.
    private func inlineEnd(_ p: Int) -> Int {
        if p < lineFrom || p >= lineTo {
            lineFrom = p
            var e = p
            lastBrace = -1
            lastDouble = -1
            lastSingle = -1
            while e < n && !CharClasses.isDotLineEnd(text[e]) {
                switch text[e] {
                case ch("}"): lastBrace = e
                case ch("\""): lastDouble = e
                case ch("'"): lastSingle = e
                default: break
                }
                e += 1
            }
            lineTo = e
        }
        let last: Int
        switch at(p) {
        case ch("{"): last = lastBrace
        case ch("\""): last = lastDouble
        default: last = lastSingle
        }
        return last > p ? last + 1 : -1
    }

    /// Where a block opener at `p` (`{`, spaces and tabs, a line break) ends, or -1 when `p` has none.
    private func blockOpener(_ p: Int) -> Int {
        var i = p + 1
        while i < n && (text[i] == ch(" ") || text[i] == ch("\t")) { i += 1 }
        if i < n && text[i] == ch("\r") { i += 1 }
        if i >= n || text[i] != ch("\n") { return -1 }
        return i + 1
    }

    /// EM_DATA_BLOCK at `p`: the opener, then the optional group first (the shortest stretch that ends
    /// with a line break before a `}` and its fence), else a `}` right after the opener. An opener with
    /// neither, or one that closes only with the group skipped (a later `}` line would extend it), holds
    /// back what follows.
    private func blockEnd(_ p: Int) -> Int {
        let open = blockOpener(p)
        if open < 0 { return -1 }
        if blockNoCloseFrom < 0 || open < blockNoCloseFrom {
            var c = open
            while c < n {
                if text[c] != ch("\n") {
                    c += 1
                    continue
                }
                if c + 1 < n && text[c + 1] == ch("}") {
                    let e = fenceEnd(c + 2)
                    if e >= 0 { return e }
                }
                c += 1
            }
            blockNoCloseFrom = open
        }
        if p < ctx.virtualNewline && (ownHeldFrom < 0 || p < ownHeldFrom) { ownHeldFrom = p }
        if open < n && text[open] == ch("}") { return fenceEnd(open + 1) }
        return -1
    }

    /// The end of a block comment (slash and star to star and slash) at `p`, or -1 (holding back what follows) when it is not closed.
    private func commentClose(_ p: Int) -> Int {
        if commentNoCloseFrom < 0 || p + 2 < commentNoCloseFrom {
            let e = MermaidSource.indexOf(text, "*/", p + 2)
            if e >= 0 { return e + 2 }
            commentNoCloseFrom = p + 2
        }
        if p < ctx.virtualNewline && (ownHeldFrom < 0 || p < ownHeldFrom) { ownHeldFrom = p }
        return -1
    }

    /// `(?:\r?\n|(?!\S))` at `p`: past a line break, or `p` before white space or the end; -1 otherwise.
    private func fenceEnd(_ p: Int) -> Int {
        if p >= n { return p }
        if text[p] == ch("\n") { return p + 1 }
        if text[p] == ch("\r") && p + 1 < n && text[p + 1] == ch("\n") { return p + 2 }
        return CharClasses.isJsSpace(text[p]) ? p : -1
    }

    /// A frame name given twice: Mermaid's database throws (`Duplicate event modeling frame ID "01" on line 4`).
    static let duplicateFrame = DiagnosticCode.family("MF1881")

    private static let eof = 0
    private static let header = 1
    private static let tf = 2
    private static let timeframe = 3
    private static let rf = 4
    private static let resetframe = 5
    private static let dataKey = 6
    private static let note = 7
    private static let entity = 8
    private static let gwt = 9
    private static let given = 10
    private static let when = 11
    private static let then = 12
    private static let type = 13
    private static let datatype = 14
    private static let arrow = 15
    private static let openRef = 16
    private static let closeRef = 17
    private static let backtick = 18
    private static let dot = 19
    private static let id = 20
    private static let fid = 21
    private static let inline = 22
    private static let block = 23
    private static let error = 24
    private static let hidden = 25
    private static let title = 26
    private static let accTitle = 27
    private static let accDescr = 28

    // Why a match failed, beyond LangiumTerminals' reasons.
    private static let unclosedInline = 10
    private static let unclosedBlock = 11
    private static let unclosedComment = 12

    /// The grammar's keywords made of letters, and their token kinds.
    private static let keywords: [[UInt16]] = [
        "eventmodeling", "tf", "timeframe", "rf", "resetframe", "data", "note", "entity", "gwt", "given", "when", "then",
        "rmo", "readmodel", "ui", "cmd", "command", "evt", "event", "pcr", "processor",
        "json", "jsobj", "figma", "salt", "uri", "md", "html", "text",
    ].map { Array($0.utf16) }
    private static let keywordKinds = [
        header, tf, timeframe, rf, resetframe, dataKey, note, entity, gwt, given, when, then,
        type, type, type, type, type, type, type, type, type,
        datatype, datatype, datatype, datatype, datatype, datatype, datatype, datatype,
    ]
}

/// The `eventmodeling:` settings: `padding`, the space around the drawing (0 to 1,000). `useMaxWidth`
/// (the views fit anyway) and `rowHeight` (which Mermaid's renderer never reads) are `MF2008`
/// information, as is a padding that is not a number.
final class EventModelingConfigSection: ConfigSection {
    override var key: String { "eventmodeling" }
    override var directiveConfigKey: String { "eventmodeling" }

    var padding: Double?

    override func clear() {
        padding = nil
    }

    override func read(_ map: ConfigValue, _ clearOnNull: Bool, _ reader: ConfigReader) {
        for i in 0..<map.keys.count where i < map.values.count {
            let key = utf16String(map.keys[i])
            let v = map.values[i]
            if v.kind == ConfigValue.null {
                if clearOnNull && key == "padding" { padding = nil }
                continue
            }
            if key == "padding" {
                if let d = reader.clamped("eventmodeling.padding", v, 0.0, ConfigLimits.maxGap) {
                    padding = d
                } else {
                    reader.ignoredValue("eventmodeling.padding", "it is not a number", v.start, v.end)
                }
                continue
            }
            reader.ignored("eventmodeling." + key, map.keyStarts.checkedValue(i), map.keyEnds.checkedValue(i))
        }
    }
}
