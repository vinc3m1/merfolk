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
// The common terminals (white space, the line break, ACC_DESCR, ACC_TITLE, TITLE, STRING and the
// hidden rules) are LangiumTerminals'; only NUMBER_PIE is the pie grammar's own. An `accDescr {` with
// no `}` yet does not hold back what follows it here, as it does in packet and architecture.

final class PieParser {
    private let ctx: ParseContext
    // Mermaid's cleanupText rewrites `="…"` inside HTML tags as `='…'` before anything else; the
    // rewrite keeps every offset, so the lexer reads this copy and ranges stay the text's.
    private let text: [UInt16]
    private let n: Int
    private let t: LangiumTerminals

    // The current token.
    private var kind = PieParser.eof
    private var tokStart = 0
    private var tokEnd = 0

    /// Where the lexer reads the next token.
    private var pos = 0

    /// End of the token before the current one.
    private var prevEnd = 0

    /// Why the current error token failed: `LangiumTerminals.plain`, or an unterminated construct.
    private var errorWhy = LangiumTerminals.plain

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
        text = MermaidLexing.attributeQuotes(ctx.text)
        n = text.count
        t = LangiumTerminals(text, ctx.virtualNewline, holdAtOpenDescription: false)
    }

    private var faulted: Bool { ctx.faulted || t.fault }

    /// The unit at `i`, checked: out of range is a fault (MF9001), as Kotlin's index would throw.
    private func at(_ i: Int) -> UInt16 { text.checked(i, or: 0, fault: &ctx.fault) }

    func parse() -> ParseResult {
        let section = PieConfigSection()
        let reader = ctx.readConfig(section)
        if ctx.stopped { return ctx.result(nil) }
        advance()
        while kind == PieParser.newline { advance() }
        header()
        while !ctx.stopped && !faulted {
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
        if t.fault { ctx.fault = true }
        ctx.holdFrom(t.heldFrom)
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
        case PieParser.titleKind: value = t.titleValue(tokStart, tokEnd)
        case PieParser.accTitleKind: value = t.accTitleValue(tokStart, tokEnd)
        default: value = t.accDescrValue(tokStart, tokEnd)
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
        let label = t.stringValue(tokStart, tokEnd)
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
        ctx.addStatement(s, e, statementKind, complete && (t.heldFrom < 0 || e <= t.heldFrom))
    }

    // ---- Problems ----

    /// The problem at the current token: a lexer error as such, otherwise `message`.
    private func problem(_ message: String) {
        if kind == PieParser.error {
            switch errorWhy {
            case LangiumTerminals.unclosedDouble:
                ctx.problem(.unterminated, "A quoted text is not closed with '\"'", tokStart, tokStart + 1)
            case LangiumTerminals.unclosedSingle:
                ctx.problem(.unterminated, "A quoted text is not closed with \"'\"", tokStart, tokStart + 1)
            case LangiumTerminals.unclosedDescription:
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
        while kind != PieParser.newline && kind != PieParser.eof && !faulted {
            if kind == PieParser.error && errorWhy != LangiumTerminals.plain { cutShort = true }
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
            if pos >= n || faulted {
                kind = PieParser.eof
                tokStart = n
                tokEnd = n
                return
            }
            let m = match(pos)
            if m.matched {
                if matched == PieParser.hidden {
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
            kind = PieParser.error
            tokStart = s
            tokEnd = p
            pos = p
            return
        }
    }

    /// What `match` matched: a token kind or `hidden`.
    private var matched = PieParser.eof

    /// The end of the first rule that matches at `p` (its kind in `matched`), or why none does: the
    /// reason of the last matcher tried that gave one (LangiumTerminals' rule).
    private func match(_ p: Int) -> TerminalMatch {
        var failed = TerminalMatch.noMatch
        let c = at(p)
        if c == ch(" ") || c == ch("\t") {
            matched = PieParser.hidden
            return TerminalMatch(t.whitespaceEnd(p))
        }
        if c == ch("\n") {
            matched = PieParser.newline
            return TerminalMatch(t.newlineEnd(p))
        }
        if c == ch("s") && t.keywordAt(PieParser.showDataWord, p) {
            matched = PieParser.showDataKind
            return TerminalMatch(p + PieParser.showDataWord.utf16.count)
        }
        if c == ch("p") && t.keywordAt(PieParser.pieWord, p) {
            matched = PieParser.pie
            return TerminalMatch(p + PieParser.pieWord.utf16.count)
        }
        if c == ch(":") {
            matched = PieParser.colon
            return TerminalMatch(p + 1)
        }
        if c == ch("-") || CharClasses.isDigit(c) {
            let e = numberEnd(p)
            if e >= 0 {
                matched = PieParser.number
                return TerminalMatch(e)
            }
        }
        if c == ch("a") {
            let d = t.accDescrEnd(p)
            if d.matched {
                matched = PieParser.accDescrKind
                return d
            }
            failed = d
            let e = t.accTitleEnd(p)
            if e >= 0 {
                matched = PieParser.accTitleKind
                return TerminalMatch(e)
            }
        }
        if c == ch("t") {
            let e = t.titleEnd(p)
            if e >= 0 {
                matched = PieParser.titleKind
                return TerminalMatch(e)
            }
        }
        if c == ch("\"") || c == ch("'") {
            let e = t.stringEnd(p)
            if e.matched {
                matched = PieParser.string
                return e
            }
            failed = e
        }
        if c == ch("-") {
            let e = t.yamlEnd(p)
            if e >= 0 {
                matched = PieParser.hidden
                return TerminalMatch(e)
            }
        }
        if c == ch("%") {
            let e = t.commentEnd(p)
            if e >= 0 {
                matched = PieParser.hidden
                return TerminalMatch(e)
            }
        }
        return failed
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

    private static let pieWord = "pie"
    private static let showDataWord = "showData"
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
