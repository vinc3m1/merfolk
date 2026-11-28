// The pie chart lexer and parser: internal. Port changes line by line to PieParser.kt.
//
// Mermaid 12.2.0 parses pie charts with a Langium grammar (packages/parser/src/language/pie/
// pie.langium and common/common.langium) and fills PieDB from the tree (diagrams/pie/pieParser.ts,
// pieDb.ts). Mermaid rejects the source on any lexer or parser error, so strict mode stops at the
// first problem. The lexer is Chevrotain's as Langium builds it: at each position the token types are
// tried in order and the first that matches wins (white space and line breaks first, then the
// keywords `showData`, `pie` and `:`, then NUMBER_PIE, ACC_DESCR, ACC_TITLE, TITLE, STRING, and the
// hidden YAML, DIRECTIVE and comment rules); where none matches, characters are skipped one at a time
// until one does, and that run is a lexer error. The token table follows Pele's (obsidianmd/pele@
// 3a2f075, src/diagrams/pie/parser.ts and common/tokens.ts, MIT; see THIRD_PARTY_NOTICES.md), which
// checks it against Mermaid's generated lexer.
//
// The grammar: `pie` and an optional `showData` on the first line, then any number of line breaks,
// `title`, `accTitle` and `accDescr` statements and sections (`"label" : value`), each statement
// followed by a line break. A statement may follow `pie` on its line (`pie title Pets`).
//
// Every rule runs in linear time: the patterns that look ahead (a string's closing quote, an
// accessibility block's `}`, a YAML block's closing `---`, a directive's `}%%`) remember where a search
// failed, so a later attempt in the same stretch fails at once.

final class PieParser {
    private let ctx: ParseContext
    // Mermaid's cleanupText rewrites `="…"` inside HTML tags as `='…'` before anything else; the
    // rewrite keeps every offset, so the lexer reads this copy and ranges stay the text's.
    private let text: [UInt16]
    private let n: Int

    // The current token.
    private var kind = PieParser.eof
    private var tokStart = 0
    private var tokEnd = 0

    /// Where the lexer reads the next token.
    private var pos = 0

    /// End of the token before the current one.
    private var prevEnd = 0

    /// Why the current error token failed: `plain`, or an unterminated construct.
    private var errorWhy = PieParser.plain

    // Failed look-ahead searches: from these positions on, the search cannot succeed.
    private var stringFailFrom = [-1, -1]
    private var stringFailAt = [-1, -1]
    private let lastBrace: Int
    private var yamlNoCloseFrom = -1
    private var directiveNoCloseFrom = -1

    /// Where a `%%{` that is not (yet) a directive, or an opening `---` line with no closing one,
    /// starts, or -1: Mermaid's hidden DIRECTIVE and YAML rules would take everything up to a `}%%`
    /// or `---` written later, so no statement after it is complete.
    private var heldFrom = -1

    // The database, as PieDB keeps it.
    private var labels: [String] = []
    private var values: [Double] = []
    private var ranges: [SourceRange] = []
    private var seen = Set<[UInt16]>() // lookup only, never iterated (UTF-16 keys: Swift's String equality is canonical, Kotlin's is not)
    private var showData = false
    private var title: String?
    private var accTitle: String?
    private var accDescr: String?

    init(_ ctx: ParseContext) {
        self.ctx = ctx
        text = PieParser.attributeQuotes(ctx.text)
        n = text.count
        var last = -1
        var i = text.count - 1
        while i >= 0 {
            if text[i] == ch("}") {
                last = i
                break
            }
            i -= 1
        }
        lastBrace = last
    }

    /// The unit at `i`, checked: out of range is a fault (MF9001), as Kotlin's index would throw.
    private func at(_ i: Int) -> UInt16 { text.checked(i, or: 0, fault: &ctx.fault) }

    func parse() -> ParseResult {
        let section = PieConfigSection()
        let reader = ctx.readConfig(section)
        if ctx.stopped { return ctx.result(nil) }
        advance()
        while kind == PieParser.newline { advance() }
        header()
        while !ctx.stopped && !ctx.faulted {
            if !ctx.charge(1) { break }
            switch kind {
            case PieParser.newline: advance()
            case PieParser.eof: return finish(reader, section)
            case PieParser.titleKind, PieParser.accTitleKind, PieParser.accDescrKind: textStatement()
            case PieParser.string: sectionStatement()
            default:
                let s = tokStart
                problem(statementMessage())
                skip(s)
            }
        }
        return finish(reader, section)
    }

    private func finish(_ reader: ConfigReader?, _ section: PieConfigSection) -> ParseResult {
        if ctx.rejected { return ctx.result(nil) }
        return ctx.result(.pie(model(reader, section)))
    }

    // ---- Statements ----

    private func header() {
        let s = tokStart
        if kind != PieParser.pie {
            problem("Expected 'pie', found \(describe())")
            if ctx.stopped { return }
            skip(s)
            return
        }
        advance()
        if kind == PieParser.showDataKind {
            showData = true
            advance()
        }
        if kind == PieParser.newline {
            let real = tokStart < ctx.virtualNewline
            let e = tokEnd
            advance()
            addStatement(s, e, .header, real)
        } else {
            // A statement on the header's line (`pie title Pets`), or the end.
            addStatement(s, prevEnd, .header, kind != PieParser.eof)
        }
    }

    /// `title`, `accTitle` or `accDescr`, then a line break.
    private func textStatement() {
        let s = tokStart
        let k = kind
        let value: String
        switch k {
        case PieParser.titleKind: value = titleValue(tokStart, tokEnd)
        case PieParser.accTitleKind: value = MermaidLexing.accTitle(accTitleValue(tokStart, tokEnd))
        default: value = MermaidLexing.accDescription(accDescrValue(tokStart, tokEnd))
        }
        advance()
        let what: String
        switch k {
        case PieParser.titleKind: what = "the title"
        case PieParser.accTitleKind: what = "the accessibility title"
        default: what = "the accessibility description"
        }
        if !lineEnd(s, k == PieParser.titleKind ? .title : .accessibility, what) { return }
        // Langium keeps the last value; populateCommonDb sets only a non-empty one.
        let v: String? = value.isEmpty ? nil : value
        switch k {
        case PieParser.titleKind: title = v
        case PieParser.accTitleKind: accTitle = v
        default: accDescr = v
        }
    }

    /// `"label" : value`, then a line break.
    private func sectionStatement() {
        let s = tokStart
        let label = stringValue(tokStart, tokEnd)
        advance()
        if kind != PieParser.colon {
            problem("Expected ':' after the label, found \(describe())")
            skip(s)
            return
        }
        advance()
        if kind != PieParser.number {
            problem("Expected a number after ':', found \(describe())")
            skip(s)
            return
        }
        let numberStart = tokStart
        let numberEnd = tokEnd
        let value = Double(utf16String(text.checkedSlice(tokStart, tokEnd, fault: &ctx.fault))) ?? 0.0
        advance()
        let separator = kind
        let newlineStart = tokStart
        let newlineEnd = tokEnd
        if separator != PieParser.newline && separator != PieParser.eof {
            problem("Expected a line break after the section, found \(describe())")
            skip(s)
            return
        }
        // PieDB's addSection: a negative value throws, a label it has keeps its first value.
        if value < 0.0 {
            ctx.problem(
                PieParser.negativeValue,
                "\"\(label)\" has invalid value: \(JsNumber.string(value)). Negative values are not allowed in pie charts. "
                    + "All slice values must be >= 0.",
                numberStart, numberEnd
            )
            if ctx.stopped { return }
            skip(s)
            return
        }
        let key = Array(label.utf16)
        if !seen.contains(key) {
            if ctx.overLimit(labels.count, ctx.limits.maxNodes, .tooManyNodes, "slices", s, numberEnd) { return }
            seen.insert(key)
            labels.append(label)
            values.append(value)
            ranges.append(ctx.range(s, numberEnd))
        }
        if separator == PieParser.newline {
            advance()
            addStatement(s, newlineEnd, .declaration, newlineStart < ctx.virtualNewline)
        } else {
            addStatement(s, prevEnd, .declaration, false)
        }
    }

    /// The line break (or the end) after a statement that began at `s`: its span, as `statementKind`.
    /// False, with the problem reported and the statement skipped, when something else follows.
    private func lineEnd(_ s: Int, _ statementKind: StatementKind, _ what: String) -> Bool {
        if kind == PieParser.newline {
            let real = tokStart < ctx.virtualNewline
            let e = tokEnd
            advance()
            addStatement(s, e, statementKind, real)
            return true
        }
        if kind == PieParser.eof {
            addStatement(s, prevEnd, statementKind, false)
            return true
        }
        problem("Expected a line break after \(what), found \(describe())")
        skip(s)
        return false
    }

    private func statementMessage() -> String {
        switch kind {
        case PieParser.showDataKind: return "'showData' only belongs right after 'pie'"
        case PieParser.pie: return "'pie' only belongs at the start"
        default: return "Expected a section such as \"label\" : 1, a title or an accessibility statement, found \(describe())"
        }
    }

    /// A statement span, held incomplete after a `%%{` that is not a directive yet.
    private func addStatement(_ s: Int, _ e: Int, _ statementKind: StatementKind, _ complete: Bool) {
        ctx.addStatement(s, e, statementKind, complete && (heldFrom < 0 || e <= heldFrom))
    }

    // ---- Problems ----

    /// The problem at the current token: a lexer error as such, otherwise `message`.
    private func problem(_ message: String) {
        if kind == PieParser.error {
            switch errorWhy {
            case PieParser.unclosedDouble:
                ctx.problem(.unterminated, "A quoted text is not closed with '\"'", tokStart, tokStart + 1)
            case PieParser.unclosedSingle:
                ctx.problem(.unterminated, "A quoted text is not closed with \"'\"", tokStart, tokStart + 1)
            case PieParser.unclosedDescription:
                ctx.problem(.unterminated, "An accessibility description is not closed with '}'", tokStart, tokEnd)
            default:
                ctx.problem(.unrecognizedText, "Unrecognized text \(describe())", tokStart, tokEnd)
            }
            return
        }
        ctx.problem(.unexpectedToken, message, tokStart, tokEnd)
    }

    /// Lenient mode's skip over a statement that began at `s` and failed at the current token: through
    /// the next line break, recorded as skipped. It is incomplete when the input ended first or an
    /// unterminated quote, block or `accDescr` with nothing after it made it fail: more text may mend it.
    private func skip(_ s: Int) {
        if ctx.stopped { return }
        var cutShort = false
        while kind != PieParser.newline && kind != PieParser.eof && !ctx.faulted {
            if kind == PieParser.error && errorWhy != PieParser.plain { cutShort = true }
            advance()
        }
        if kind == PieParser.newline {
            let e = tokEnd
            let real = tokStart < ctx.virtualNewline
            advance()
            addStatement(s, e, .skipped, real && !cutShort)
        } else {
            addStatement(s, prevEnd, .skipped, false)
        }
    }

    private func describe() -> String {
        switch kind {
        case PieParser.newline: return "a line break"
        case PieParser.eof: return "the end of the input"
        default: return "'" + ctx.quote(text.checkedSlice(tokStart, tokEnd, fault: &ctx.fault)) + "'"
        }
    }

    // ---- Values ----

    /// Langium's STRING conversion: the quotes off, `\b`, `\f`, `\n`, `\r`, `\t`, `\v`, `\0` decoded, any other `\c` as `c`.
    private func stringValue(_ s: Int, _ e: Int) -> String {
        var out: [UInt16] = []
        out.reserveCapacity(max(0, e - s))
        var i = s + 1
        while i < e - 1 {
            let c = at(i)
            if c == ch("\\") && i + 1 < e - 1 {
                i += 1
                let d = at(i)
                switch d {
                case ch("b"): out.append(0x08)
                case ch("f"): out.append(0x0C)
                case ch("n"): out.append(0x0A)
                case ch("r"): out.append(0x0D)
                case ch("t"): out.append(0x09)
                case ch("v"): out.append(0x0B)
                case ch("0"): out.append(0x00)
                default: out.append(d)
                }
            } else {
                out.append(c)
            }
            i += 1
        }
        return utf16String(out)
    }

    /// TITLE's value (`title([\t ][^\n\r]*|)`): trimmed, runs of two or more tabs and spaces as one space.
    private func titleValue(_ s: Int, _ e: Int) -> String {
        PieParser.single(text.checkedSlice(s + PieParser.titleWord.count, e, fault: &ctx.fault))
    }

    /// ACC_TITLE's value (`accTitle[\t ]*:([^\n\r]*)`), as `titleValue`.
    private func accTitleValue(_ s: Int, _ e: Int) -> String {
        var i = s + PieParser.accTitleWord.count
        while i < e && at(i) != ch(":") { i += 1 }
        return PieParser.single(text.checkedSlice(i + 1, e, fault: &ctx.fault))
    }

    /// ACC_DESCR's value: a line as `titleValue`; a block with Mermaid's line clean-ups.
    private func accDescrValue(_ s: Int, _ e: Int) -> String {
        var i = s + PieParser.accDescrWord.count
        while i < e && (at(i) == ch(" ") || at(i) == ch("\t")) { i += 1 }
        if at(i) == ch(":") { return PieParser.single(text.checkedSlice(i + 1, e, fault: &ctx.fault)) }
        while i < e && at(i) != ch("{") { i += 1 }
        return PieParser.block(text.checkedSlice(i + 1, e - 1, fault: &ctx.fault))
    }

    private func model(_ reader: ConfigReader?, _ section: PieConfigSection) -> PieModel {
        var sections: [PieSection] = []
        sections.reserveCapacity(labels.count)
        for k in labels.indices where k < values.count && k < ranges.count {
            sections.append(PieSection(labels[k], values[k], "node:" + labels[k], ranges[k]))
        }
        let fmTitle = reader?.title
        return PieModel(
            sections, showData: showData, title: title, accTitle: accTitle, accDescr: accDescr,
            frontmatterTitle: (fmTitle?.isEmpty ?? true) ? nil : fmTitle,
            textPosition: section.textPosition ?? PieModel.defaultTextPosition, donutHole: section.donutHole ?? 0.0,
            legendPosition: section.legendPosition ?? .right, highlightSlice: section.highlightSlice ?? "",
            themeVariables: reader?.themeVariables() ?? []
        )
    }

    // ---- Lexer ----

    /// Reads the next visible token into `kind`, `tokStart` and `tokEnd`, skipping hidden ones.
    private func advance() {
        prevEnd = tokEnd
        while true {
            if pos >= n || ctx.faulted {
                kind = PieParser.eof
                tokStart = n
                tokEnd = n
                return
            }
            let e = match(pos)
            if e >= 0 {
                if matched == PieParser.hidden {
                    pos = e
                    continue
                }
                kind = matched
                tokStart = pos
                tokEnd = e
                pos = e
                return
            }
            // A lexer error: skip characters until some rule matches again.
            let s = pos
            errorWhy = failure
            var p = pos + 1
            while p < n && match(p) < 0 { p += 1 }
            kind = PieParser.error
            tokStart = s
            tokEnd = p
            pos = p
            return
        }
    }

    /// What `match` matched: a token kind or `hidden`.
    private var matched = PieParser.eof

    /// Why `match` failed at its position: `plain`, or the construct that is not closed.
    private var failure = PieParser.plain

    /// The end of the first rule that matches at `p` (its kind in `matched`), or -1.
    private func match(_ p: Int) -> Int {
        failure = PieParser.plain
        let c = at(p)
        if c == ch(" ") || c == ch("\t") {
            var e = p + 1
            while e < n && (text[e] == ch(" ") || text[e] == ch("\t")) { e += 1 }
            matched = PieParser.hidden
            return e
        }
        if c == ch("\n") {
            matched = PieParser.newline
            return p + 1
        }
        if c == ch("s") && keywordAt(PieParser.showDataWord, p) {
            matched = PieParser.showDataKind
            return p + PieParser.showDataWord.count
        }
        if c == ch("p") && keywordAt(PieParser.pieWord, p) {
            matched = PieParser.pie
            return p + PieParser.pieWord.count
        }
        if c == ch(":") {
            matched = PieParser.colon
            return p + 1
        }
        if c == ch("-") || CharClasses.isDigit(c) {
            let e = numberEnd(p)
            if e >= 0 {
                matched = PieParser.number
                return e
            }
        }
        if c == ch("a") {
            var e = accDescrEnd(p)
            if e >= 0 {
                matched = PieParser.accDescrKind
                return e
            }
            e = accTitleEnd(p)
            if e >= 0 {
                matched = PieParser.accTitleKind
                return e
            }
        }
        if c == ch("t") && MermaidSource.startsWith(text, PieParser.titleWord, p) {
            matched = PieParser.titleKind
            return titleEnd(p + PieParser.titleWord.count)
        }
        if c == ch("\"") || c == ch("'") {
            let e = stringEnd(p)
            if e >= 0 {
                matched = PieParser.string
                return e
            }
        }
        if c == ch("-") {
            let e = yamlEnd(p)
            if e >= 0 {
                matched = PieParser.hidden
                return e
            }
            // An opening `---` line with no closing one yet: a `---` written later would hide what
            // comes after it, as a `}%%` would after a `%%{`.
            if heldFrom < 0 && p < ctx.virtualNewline && yamlOpenEnd(p) >= 0 { heldFrom = p }
        }
        if c == ch("%") && MermaidSource.startsWith(text, "%%", p) {
            if p + 2 < n && text[p + 2] == ch("{") {
                let e = directiveEnd(p)
                if e >= 0 {
                    matched = PieParser.hidden
                    return e
                }
                if heldFrom < 0 && p < ctx.virtualNewline { heldFrom = p }
            }
            matched = PieParser.hidden
            return lineEndFrom(p + 2)
        }
        if failure == PieParser.plain && c == ch("a") && MermaidSource.startsWith(text, PieParser.accDescrWord, p) {
            // `accDescr` with nothing but white space after it: a `{` may still come.
            if MermaidLexing.skipSpaces(text, p + PieParser.accDescrWord.count) >= ctx.virtualNewline { failure = PieParser.unclosedDescription }
        }
        return -1
    }

    /// `word` at `p`, then a `%%` or no non-space character (`word(?:(?=%%)|(?!\S))`).
    private func keywordAt(_ word: String, _ p: Int) -> Bool {
        if !MermaidSource.startsWith(text, word, p) { return false }
        let e = p + word.utf16.count
        if e >= n { return true }
        if MermaidSource.startsWith(text, "%%", e) { return true }
        return CharClasses.isJsSpace(text[e])
    }

    /// NUMBER_PIE, `-?[0-9]+\.[0-9]+(?!\.)|-?(0|[1-9][0-9]*)(?!\.)`, with the backtracking a regular
    /// expression does: a fraction followed by `.` gives up its last digit, so `1.25.` reads `1.2`.
    private func numberEnd(_ p: Int) -> Int {
        let a = at(p) == ch("-") ? p + 1 : p
        let intEnd = digitsEnd(a)
        if intEnd == a { return -1 }
        if intEnd < n && text[intEnd] == ch(".") {
            let stop = digitsEnd(intEnd + 1)
            let length = stop - intEnd - 1
            if length > 0 && !(stop < n && text[stop] == ch(".")) { return stop }
            if length > 1 { return stop - 1 }
        }
        if at(a) == ch("0") { return a + 1 < n && text[a + 1] == ch(".") ? -1 : a + 1 }
        if !(intEnd < n && text[intEnd] == ch(".")) { return intEnd }
        return intEnd - 1 > a ? intEnd - 1 : -1
    }

    private func digitsEnd(_ from: Int) -> Int {
        var i = from
        while i < n && CharClasses.isDigit(text[i]) { i += 1 }
        return i
    }

    private func lineEndFrom(_ p: Int) -> Int {
        var i = p
        while i < n && text[i] != ch("\n") && text[i] != ch("\r") { i += 1 }
        return i
    }

    /// The first `%%` from `p` on its line, or the line's end: where `[^\n\r]*?(?=%%)|[^\n\r]*` stops.
    private func valueEnd(_ p: Int) -> Int {
        var i = p
        while i < n && text[i] != ch("\n") && text[i] != ch("\r") {
            if text[i] == ch("%") && i + 1 < n && text[i + 1] == ch("%") { return i }
            i += 1
        }
        return i
    }

    /// TITLE after its word at `p`: `[\t ]` and the line to a `%%` or its end, or nothing.
    private func titleEnd(_ p: Int) -> Int {
        if p < n && (text[p] == ch(" ") || text[p] == ch("\t")) { return valueEnd(p + 1) }
        return p
    }

    /// ACC_TITLE, `accTitle[\t ]*:` and the line to a `%%` or its end.
    private func accTitleEnd(_ p: Int) -> Int {
        if !MermaidSource.startsWith(text, PieParser.accTitleWord, p) { return -1 }
        var i = p + PieParser.accTitleWord.count
        while i < n && (text[i] == ch(" ") || text[i] == ch("\t")) { i += 1 }
        if i >= n || text[i] != ch(":") { return -1 }
        return valueEnd(i + 1)
    }

    /// ACC_DESCR: `accDescr[\t ]*:` and the line to a `%%` or its end, or `accDescr\s*{[^}]*}`.
    private func accDescrEnd(_ p: Int) -> Int {
        if !MermaidSource.startsWith(text, PieParser.accDescrWord, p) { return -1 }
        var i = p + PieParser.accDescrWord.count
        while i < n && (text[i] == ch(" ") || text[i] == ch("\t")) { i += 1 }
        if i < n && text[i] == ch(":") { return valueEnd(i + 1) }
        i = MermaidLexing.skipSpaces(text, p + PieParser.accDescrWord.count)
        if i >= n || text[i] != ch("{") { return -1 }
        if lastBrace <= i {
            failure = PieParser.unclosedDescription
            return -1
        }
        var k = i + 1
        while k < n && text[k] != ch("}") { k += 1 }
        return k + 1
    }

    /// STRING, `"([^"\\]|\\.)*"|'([^'\\]|\\.)*'`: a quote, then other characters or escapes up to the same quote.
    private func stringEnd(_ p: Int) -> Int {
        let q = at(p)
        let slot = q == ch("\"") ? 0 : 1
        if p > stringFailFrom[slot] && p < stringFailAt[slot] {
            failure = slot == 0 ? PieParser.unclosedDouble : PieParser.unclosedSingle
            return -1
        }
        var i = p + 1
        while i < n {
            let c = text[i]
            if c == q { return i + 1 }
            if c == ch("\\") {
                if i + 1 >= n || CharClasses.isDotLineEnd(text[i + 1]) { break }
                i += 2
                continue
            }
            i += 1
        }
        // A later quote inside this stretch was escaped content here, so its search ends the same way.
        stringFailFrom[slot] = p
        stringFailAt[slot] = i
        failure = slot == 0 ? PieParser.unclosedDouble : PieParser.unclosedSingle
        return -1
    }

    /// The hidden YAML rule, `---[\t ]*\r?\n(?:[\S\s]*?\r?\n)?---(?:\r?\n|(?!\S))`.
    private func yamlEnd(_ p: Int) -> Int {
        let open = yamlOpenEnd(p)
        if open < 0 { return -1 }
        // The optional group first: the shortest stretch that ends with a line break before `---`.
        if yamlNoCloseFrom < 0 || open < yamlNoCloseFrom {
            var c = open
            while c < n {
                if text[c] == ch("\n") {
                    let lf = c > open && text[c - 1] == ch("\r") ? c - 1 : c
                    if lf >= open && MermaidSource.startsWith(text, "---", c + 1) {
                        let e = fenceEnd(c + 4)
                        if e >= 0 { return e }
                    }
                }
                c += 1
            }
            yamlNoCloseFrom = open
        }
        if MermaidSource.startsWith(text, "---", open) { return fenceEnd(open + 3) }
        return -1
    }

    /// The YAML rule's opening line, `---[\t ]*\r?\n`, at `p`: where the line after it starts, or -1.
    private func yamlOpenEnd(_ p: Int) -> Int {
        if !MermaidSource.startsWith(text, "---", p) { return -1 }
        var i = p + 3
        while i < n && (text[i] == ch(" ") || text[i] == ch("\t")) { i += 1 }
        if i < n && text[i] == ch("\r") { i += 1 }
        if i >= n || text[i] != ch("\n") { return -1 }
        return i + 1
    }

    /// `(?:\r?\n|(?!\S))` at `p`: past a line break, or `p` before white space or the end; -1 otherwise.
    private func fenceEnd(_ p: Int) -> Int {
        if p >= n { return p }
        if text[p] == ch("\n") { return p + 1 }
        if text[p] == ch("\r") && p + 1 < n && text[p + 1] == ch("\n") { return p + 2 }
        return CharClasses.isJsSpace(text[p]) ? p : -1
    }

    /// The hidden DIRECTIVE rule at a `%%{`: `%%{[\S\s]*?}%%(?:\r?\n|(?!\S))`.
    private func directiveEnd(_ p: Int) -> Int {
        let from = p + 3
        if directiveNoCloseFrom >= 0 && from >= directiveNoCloseFrom { return -1 }
        var r = from
        while r + 3 <= n {
            if MermaidSource.startsWith(text, "}%%", r) {
                let e = fenceEnd(r + 3)
                if e >= 0 { return e }
            }
            r += 1
        }
        directiveNoCloseFrom = from
        return -1
    }

    /// `"label" has invalid value: -1. …`: PieDB's addSection throws on a negative value.
    static let negativeValue = DiagnosticCode.family("MF1501")

    private static let eof = 0
    private static let newline = 1
    private static let pie = 2
    private static let showDataKind = 3
    private static let colon = 4
    private static let number = 5
    private static let accDescrKind = 6
    private static let accTitleKind = 7
    private static let titleKind = 8
    private static let string = 9
    private static let error = 10
    private static let hidden = 11

    private static let plain = 0
    private static let unclosedDouble = 1
    private static let unclosedSingle = 2
    private static let unclosedDescription = 3

    private static let pieWord = "pie"
    private static let showDataWord = "showData"
    private static let titleWord = "title"
    private static let accTitleWord = "accTitle"
    private static let accDescrWord = "accDescr"

    /// Langium's single-line clean-up: JavaScript's trim, then `[\t ]{2,}` as one space.
    static func single(_ s: [UInt16]) -> String { utf16String(collapse(MermaidLexing.jsTrim(s))) }

    /// `replace(/[\t ]{2,}/gm, ' ')`.
    private static func collapse(_ s: [UInt16]) -> [UInt16] {
        var out: [UInt16] = []
        out.reserveCapacity(s.count)
        var i = 0
        while i < s.count {
            let c = s[i]
            if (c == ch(" ") || c == ch("\t")) && i + 1 < s.count && (s[i + 1] == ch(" ") || s[i + 1] == ch("\t")) {
                while i < s.count && (s[i] == ch(" ") || s[i] == ch("\t")) { i += 1 }
                out.append(ch(" "))
                continue
            }
            out.append(c)
            i += 1
        }
        return out
    }

    /// Langium's block clean-up for `accDescr { … }`, four global multi-line replacements as JavaScript
    /// runs them: `^\s*` and `\s+$` removed, `[\t ]{2,}` as one space, `[\n\r]{2,}` as one line break.
    static func block(_ s: [UInt16]) -> String {
        // ^\s* at every line start: white space runs that start a line go (blank lines with them).
        var a: [UInt16] = []
        a.reserveCapacity(s.count)
        var i = 0
        while i < s.count {
            if i == 0 || CharClasses.isDotLineEnd(s[i - 1]) {
                var j = i
                while j < s.count && CharClasses.isJsSpace(s[j]) { j += 1 }
                if j > i {
                    i = j
                    continue
                }
            }
            a.append(s[i])
            i += 1
        }
        // \s+$: from each white space character, the longest run that ends at a line terminator
        // (not taken) or at the end goes.
        var b: [UInt16] = []
        b.reserveCapacity(a.count)
        i = 0
        while i < a.count {
            if !CharClasses.isJsSpace(a[i]) {
                b.append(a[i])
                i += 1
                continue
            }
            var e = i
            while e < a.count && CharClasses.isJsSpace(a[e]) { e += 1 }
            var q = -1
            if e == a.count {
                q = e
            } else {
                var k = e - 1
                while k > i {
                    if CharClasses.isDotLineEnd(a[k]) {
                        q = k
                        break
                    }
                    k -= 1
                }
            }
            if q < 0 {
                b.append(a[i])
                i += 1
            } else {
                i = q
            }
        }
        let c = collapse(b)
        var d: [UInt16] = []
        d.reserveCapacity(c.count)
        i = 0
        while i < c.count {
            let u = c[i]
            if (u == ch("\n") || u == ch("\r")) && i + 1 < c.count && (c[i + 1] == ch("\n") || c[i + 1] == ch("\r")) {
                while i < c.count && (c[i] == ch("\n") || c[i] == ch("\r")) { i += 1 }
                d.append(ch("\n"))
                continue
            }
            d.append(u)
            i += 1
        }
        return utf16String(d)
    }

    /// Mermaid's cleanupText: in each `<tag …>` (`<(\w+)([^>]*)>`), `="…"` becomes `='…'`. The
    /// length stays the same.
    static func attributeQuotes(_ s: [UInt16]) -> [UInt16] {
        if !s.contains(ch("<")) || MermaidSource.indexOf(s, "=\"", 0) < 0 { return s }
        var chars = s
        var i = 0
        while i + 1 < chars.count {
            if chars[i] != ch("<") || !CharClasses.isWord(chars[i + 1]) {
                i += 1
                continue
            }
            // The tag runs to the next `>` (a word character is never one); with none, no tag
            // starts here or later.
            var gt = i + 2
            while gt < s.count && s[gt] != ch(">") { gt += 1 }
            if gt >= s.count { break }
            var k = i + 2
            while k < gt {
                if chars[k] == ch("=") && chars[k + 1] == ch("\"") {
                    // `="([^"]*)"`: with no closing quote before the `>`, no later `="` has one.
                    var close = k + 2
                    while close < s.count && s[close] != ch("\"") { close += 1 }
                    if close >= s.count || close >= gt { break }
                    chars[k + 1] = ch("'")
                    chars[close] = ch("'")
                    k = close + 1
                    continue
                }
                k += 1
            }
            i = gt + 1
        }
        return chars
    }
}

/// The `pie:` settings Mermaid's renderer reads (`config.schema.yaml`, PieDiagramConfig):
/// `textPosition` and `donutHole` (numbers, kept as written), `legendPosition` (`top`, `bottom`,
/// `left`, `right`, `center`) and `highlightSlice` (a label). Any other key, and a value of the wrong
/// kind, is an `MF2008` information.
final class PieConfigSection: ConfigSection {
    override var key: String { "pie" }
    override var directiveConfigKey: String { "pie" }

    var textPosition: Double?
    var donutHole: Double?
    var legendPosition: PieLegendPosition?
    var highlightSlice: String?

    override func clear() {
        textPosition = nil
        donutHole = nil
        legendPosition = nil
        highlightSlice = nil
    }

    override func read(_ map: ConfigValue, _ clearOnNull: Bool, _ reader: ConfigReader) {
        for i in 0..<map.keys.count where i < map.values.count {
            let key = utf16String(map.keys[i])
            let v = map.values[i]
            let ks = map.keyStarts.checkedValue(i)
            let ke = map.keyEnds.checkedValue(i)
            if v.kind == ConfigValue.null {
                if !clearOnNull { continue }
                switch key {
                case "textPosition": textPosition = nil
                case "donutHole": donutHole = nil
                case "legendPosition": legendPosition = nil
                case "highlightSlice": highlightSlice = nil
                default: break
                }
                continue
            }
            switch key {
            case "textPosition", "donutHole":
                // The labels' radius is 185 × textPosition; the scene draws a hole only from 0 to 0.9.
                let d: Double?
                if key == "textPosition" {
                    d = reader.clamped("pie.\(key)", v, 0.0, 10.0)
                } else {
                    let n = v.kind == ConfigValue.number ? Double(utf16String(v.text)) : nil
                    d = n.flatMap { $0.isNaN || $0.isInfinite ? nil : $0 }
                }
                if let d {
                    if key == "textPosition" { textPosition = d } else { donutHole = d }
                } else {
                    reader.ignored("pie.\(key)", ks, ke)
                }
            case "legendPosition":
                let p = v.kind == ConfigValue.string ? PieLegendPosition(rawValue: utf16String(v.text)) : nil
                if let p { legendPosition = p } else { reader.ignored("pie.\(key)", ks, ke) }
            case "highlightSlice":
                if v.kind == ConfigValue.string { highlightSlice = utf16String(v.text) } else { reader.ignored("pie.\(key)", ks, ke) }
            default:
                reader.ignored("pie.\(key)", ks, ke)
            }
        }
    }
}
