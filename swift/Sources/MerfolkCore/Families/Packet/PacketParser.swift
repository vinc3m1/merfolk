// The packet diagram lexer and parser: internal. Port changes line by line to PacketParser.kt.
//
// Mermaid 12.2.0 parses packet diagrams with a Langium grammar (packages/parser/src/language/packet/
// packet.langium and common/common.langium) and fills PacketDB from the tree (diagrams/packet/
// parser.ts, MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md). Mermaid
// rejects the source on any lexer or parser error, and populate then throws on a field that is not
// contiguous, ends before it starts or has no bits, so strict mode stops at the first problem.
//
// The lexer is Chevrotain's as Langium builds it (the token table checked against Mermaid's
// generated lexer, as Pele's obsidianmd/pele@3a2f075 src/diagrams/packet/parser.ts lists it, MIT):
// white space, then `packet-beta` (no word boundary), `packet` (followed by white space, `%%` or the
// end), `-` (unless a hidden YAML block starts there), `+`, `:`, ACC_DESCR, ACC_TITLE, TITLE, INT
// (`0|[1-9][0-9]*(?!\.)`), STRING, NEWLINE, and the hidden YAML, DIRECTIVE and comment rules. Where
// none matches, characters are skipped until one does, and that run is a lexer error.
//
// The grammar: line breaks, the header, then any number of line breaks, `title`, `accTitle` and
// `accDescr` statements and fields (`start-end: "label"`, `start: "label"`, `+bits: "label"`), each
// followed by a line break or the end. A statement may follow the header on its line.

final class PacketParser {
    private let ctx: ParseContext
    private let text: [UInt16]
    private let n: Int
    private let t: LangiumTerminals

    private var kind = PacketParser.eof
    private var tokStart = 0
    private var tokEnd = 0
    private var pos = 0
    private var prevEnd = 0
    private var errorWhy = LangiumTerminals.plain

    // The tree, as Langium builds it: the fields in order, with their statements' ranges.
    private var starts: [Double?] = []
    private var ends: [Double?] = []
    private var bitCounts: [Double?] = []
    private var labels: [String] = []
    private var fieldStarts: [Int] = []
    private var fieldEnds: [Int] = []
    private var title: String?
    private var accTitle: String?
    private var accDescr: String?

    init(_ ctx: ParseContext) {
        self.ctx = ctx
        text = MermaidLexing.attributeQuotes(ctx.text)
        n = text.count
        t = LangiumTerminals(text, ctx.virtualNewline)
    }

    private var faulted: Bool { ctx.faulted || t.fault }

    private func at(_ i: Int) -> UInt16 { text.checked(i, or: 0, fault: &ctx.fault) }

    func parse() -> ParseResult {
        let section = PacketConfigSection()
        let reader = ctx.readConfig(section)
        if ctx.stopped { return ctx.result(nil) }
        advance()
        while kind == PacketParser.newline { advance() }
        header()
        while !ctx.stopped && !faulted {
            if !ctx.step(tokStart) { break }
            switch kind {
            case PacketParser.newline: advance()
            case PacketParser.eof: return finish(reader, section)
            case PacketParser.titleKind, PacketParser.accTitleKind, PacketParser.accDescrKind: textStatement()
            case PacketParser.int, PacketParser.plus: field()
            default:
                let s = tokStart
                problem(statementMessage())
                skip(s)
            }
        }
        return finish(reader, section)
    }

    private func finish(_ reader: ConfigReader?, _ section: PacketConfigSection) -> ParseResult {
        if t.fault { ctx.fault = true }
        ctx.holdFrom(t.heldFrom)
        if ctx.rejected || ctx.faulted { return ctx.result(nil) }
        guard let model = populate(reader, section) else { return ctx.result(nil) }
        return ctx.result(.packet(model))
    }

    // ---- Statements ----

    private func header() {
        let s = tokStart
        if kind != PacketParser.packet && kind != PacketParser.packetBeta {
            problem("Expected 'packet' or 'packet-beta', found \(describe())")
            if ctx.stopped { return }
            skip(s)
            return
        }
        advance()
        if kind == PacketParser.newline {
            let real = tokStart < ctx.virtualNewline
            let e = tokEnd
            advance()
            addStatement(s, e, .header, real)
        } else {
            // A statement on the header's line (`packet 0-7: "a"`), or the end.
            addStatement(s, prevEnd, .header, kind != PacketParser.eof)
        }
    }

    /// `title`, `accTitle` or `accDescr`, then a line break or the end.
    private func textStatement() {
        let s = tokStart
        let k = kind
        let value: String
        switch k {
        case PacketParser.titleKind: value = t.titleValue(tokStart, tokEnd)
        case PacketParser.accTitleKind: value = t.accTitleValue(tokStart, tokEnd)
        default: value = t.accDescrValue(tokStart, tokEnd)
        }
        advance()
        let what: String
        switch k {
        case PacketParser.titleKind: what = "the title"
        case PacketParser.accTitleKind: what = "the accessibility title"
        default: what = "the accessibility description"
        }
        if !lineEnd(s, k == PacketParser.titleKind ? .title : .accessibility, what) { return }
        // Langium keeps the last value; populateCommonDb sets only a non-empty one.
        let v: String? = value.isEmpty ? nil : value
        switch k {
        case PacketParser.titleKind: title = v
        case PacketParser.accTitleKind: accTitle = v
        default: accDescr = v
        }
    }

    /// `start-end: "label"`, `start: "label"` or `+bits: "label"`, then a line break or the end.
    private func field() {
        let s = tokStart
        var start: Double?
        var end: Double?
        var bits: Double?
        if kind == PacketParser.plus {
            advance()
            if kind != PacketParser.int {
                problem("Expected a number of bits after '+', found \(describe())")
                skip(s)
                return
            }
            bits = number()
            advance()
        } else {
            start = number()
            advance()
            if kind == PacketParser.dash {
                advance()
                if kind != PacketParser.int {
                    problem("Expected the last bit after '-', found \(describe())")
                    skip(s)
                    return
                }
                end = number()
                advance()
            }
        }
        if kind != PacketParser.colon {
            problem("Expected ':' after the bits, found \(describe())")
            skip(s)
            return
        }
        advance()
        if kind != PacketParser.string {
            problem("Expected a quoted label after ':', found \(describe())")
            skip(s)
            return
        }
        let label = t.stringValue(tokStart, tokEnd)
        let labelEnd = tokEnd
        advance()
        if !lineEnd(s, .declaration, "the field") { return }
        starts.append(start)
        ends.append(end)
        bitCounts.append(bits)
        labels.append(label)
        fieldStarts.append(s)
        fieldEnds.append(labelEnd)
    }

    /// INT's value: JavaScript's Number() of the digits, as Langium converts it.
    private func number() -> Double { Double(utf16String(text.checkedSlice(tokStart, tokEnd, fault: &ctx.fault))) ?? 0.0 }

    /// The line break (or the end) after a statement that began at `s`: its span, as `statementKind`.
    /// False, with the problem reported and the statement skipped, when something else follows.
    private func lineEnd(_ s: Int, _ statementKind: StatementKind, _ what: String) -> Bool {
        if kind == PacketParser.newline {
            let real = tokStart < ctx.virtualNewline
            let e = tokEnd
            advance()
            addStatement(s, e, statementKind, real)
            return true
        }
        if kind == PacketParser.eof {
            addStatement(s, prevEnd, statementKind, false)
            return true
        }
        problem("Expected a line break after \(what), found \(describe())")
        skip(s)
        return false
    }

    private func statementMessage() -> String {
        switch kind {
        case PacketParser.packet, PacketParser.packetBeta:
            return "'\(utf16String(text.checkedSlice(tokStart, tokEnd, fault: &ctx.fault)))' only belongs at the start"
        default: return "Expected a field such as 0-15: \"label\", a title or an accessibility statement, found \(describe())"
        }
    }

    /// A statement span, held incomplete after a `%%{` or `---` that may still hide what follows.
    private func addStatement(_ s: Int, _ e: Int, _ statementKind: StatementKind, _ complete: Bool) {
        ctx.addStatement(s, e, statementKind, complete && (t.heldFrom < 0 || e <= t.heldFrom))
    }

    // ---- PacketDB ----

    /// Mermaid's populate: each field checked (an end before its start, a start that does not follow
    /// the last bit, no bits), then cut into pieces at each row's end and packed into rows of
    /// `bitsPerRow` bits, at most 10,000 rows. Nil when strict mode rejects a field.
    private func populate(_ reader: ConfigReader?, _ section: PacketConfigSection) -> PacketModel? {
        let bitsPerRow = Double(section.bitsPerRow ?? PacketModel.defaultBitsPerRow)
        var fields: [PacketField] = []
        var rows: [[PacketBlock]] = []
        var word: [PacketBlock] = []
        var lastBit = -1.0
        var row = 1.0
        var pieces = 0
        for k in labels.indices {
            if !ctx.charge(1) { return nil }
            let s = fieldStarts.checked(k, or: 0, fault: &ctx.fault)
            let e = fieldEnds.checked(k, or: 0, fault: &ctx.fault)
            var start = starts.checked(k, or: nil, fault: &ctx.fault)
            var end = ends.checked(k, or: nil, fault: &ctx.fault)
            var bits = bitCounts.checked(k, or: nil, fault: &ctx.fault)
            let label = labels[k]
            if let st = start, let en = end, en < st {
                ctx.problem(
                    PacketParser.invalidField,
                    "Packet block \(JsNumber.string(st)) - \(JsNumber.string(en)) is invalid. End must be greater than start.", s, e
                )
                if ctx.stopped { return nil }
                continue
            }
            let first = start ?? lastBit + 1.0
            start = first
            if first != lastBit + 1.0 {
                ctx.problem(
                    PacketParser.invalidField,
                    "Packet block \(JsNumber.string(first)) - \(JsNumber.string(end ?? first)) is not contiguous. "
                        + "It should start from \(JsNumber.string(lastBit + 1.0)).",
                    s, e
                )
                if ctx.stopped { return nil }
                continue
            }
            if bits == 0.0 {
                ctx.problem(PacketParser.invalidField, "Packet block \(JsNumber.string(first)) is invalid. Cannot have a zero bit field.", s, e)
                if ctx.stopped { return nil }
                continue
            }
            let last = end ?? first + (bits ?? 1.0) - 1.0
            end = last
            if bits == nil { bits = last - first + 1.0 }
            lastBit = last
            let index = fields.count
            fields.append(PacketField(first, last, label, "field:" + String(index), ctx.range(s, e)))
            // getNextFittingBlock, piece by piece.
            var pStart = first
            var pEnd = last
            var pBits = bits ?? 0.0
            while Double(word.count) <= bitsPerRow + 1.0 && rows.count < PacketParser.maxRows {
                if ctx.overLimit(pieces, ctx.limits.maxNodes, .tooManyNodes, "packet fields and pieces", s, e) { return nil }
                if !ctx.charge(1) { return nil }
                pieces += 1
                if pEnd + 1.0 <= row * bitsPerRow {
                    word.append(PacketBlock(pStart, pEnd, pBits, label, index))
                    if pEnd + 1.0 == row * bitsPerRow {
                        rows.append(word)
                        word = []
                        row += 1.0
                    }
                    break
                }
                let rowEnd = row * bitsPerRow - 1.0
                let rowStart = row * bitsPerRow
                word.append(PacketBlock(pStart, rowEnd, rowEnd - pStart, label, index))
                if rowEnd + 1.0 == row * bitsPerRow {
                    rows.append(word)
                    word = []
                    row += 1.0
                }
                let nextEnd = pEnd
                pStart = rowStart
                pEnd = nextEnd
                pBits = nextEnd - rowStart
            }
        }
        if !word.isEmpty { rows.append(word) }
        let fmTitle = reader?.title
        return PacketModel(
            fields, rows, title: title, accTitle: accTitle, accDescr: accDescr, frontmatterTitle: (fmTitle?.isEmpty ?? true) ? nil : fmTitle,
            bitsPerRow: section.bitsPerRow ?? PacketModel.defaultBitsPerRow, bitWidth: section.bitWidth ?? PacketModel.defaultBitWidth,
            rowHeight: section.rowHeight ?? PacketModel.defaultRowHeight, paddingX: section.paddingX ?? PacketModel.defaultPadding,
            paddingY: section.paddingY ?? PacketModel.defaultPadding, showBits: section.showBits ?? true, descending: section.descending ?? false,
            themeVariables: reader?.themeVariables() ?? []
        )
    }

    // ---- Problems ----

    /// The problem at the current token: a lexer error as such, otherwise `message`.
    private func problem(_ message: String) {
        if kind == PacketParser.error {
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
    /// unterminated quote or block made it fail: more text may mend it.
    private func skip(_ s: Int) {
        if ctx.stopped { return }
        var cutShort = false
        while kind != PacketParser.newline && kind != PacketParser.eof && !faulted {
            if kind == PacketParser.error && errorWhy != LangiumTerminals.plain { cutShort = true }
            advance()
        }
        if kind == PacketParser.newline {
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
        case PacketParser.newline: return "a line break"
        case PacketParser.eof: return "the end of the input"
        default: return "'" + ctx.quote(text.checkedSlice(tokStart, tokEnd, fault: &ctx.fault)) + "'"
        }
    }

    // ---- Lexer ----

    /// Reads the next visible token into `kind`, `tokStart` and `tokEnd`, skipping hidden ones.
    private func advance() {
        prevEnd = tokEnd
        while true {
            if pos >= n || faulted {
                kind = PacketParser.eof
                tokStart = n
                tokEnd = n
                return
            }
            let m = match(pos)
            if m.matched {
                if matched == PacketParser.hidden {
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
            kind = PacketParser.error
            tokStart = s
            tokEnd = p
            pos = p
            return
        }
    }

    /// What `match` matched: a token kind or `hidden`.
    private var matched = PacketParser.eof

    /// The end of the first rule that matches at `p` (its kind in `matched`), or why none does: the
    /// reason of the last matcher tried that gave one (LangiumTerminals' rule).
    private func match(_ p: Int) -> TerminalMatch {
        var failed = TerminalMatch.noMatch
        let c = at(p)
        if c == ch(" ") || c == ch("\t") {
            matched = PacketParser.hidden
            return TerminalMatch(t.whitespaceEnd(p))
        }
        if c == ch("\n") || c == ch("\r") {
            let e = t.newlineEnd(p)
            if e >= 0 {
                matched = PacketParser.newline
                return TerminalMatch(e)
            }
        }
        if c == ch("p") {
            if MermaidSource.startsWith(text, PacketParser.packetBetaWord, p) {
                matched = PacketParser.packetBeta
                return TerminalMatch(p + PacketParser.packetBetaWord.utf16.count)
            }
            if t.keywordAt(PacketParser.packetWord, p) {
                matched = PacketParser.packet
                return TerminalMatch(p + PacketParser.packetWord.utf16.count)
            }
        }
        if c == ch("-") {
            // `-`, unless the hidden YAML rule (its longer alternative) matches more.
            let y = t.yamlEnd(p)
            matched = y > p + 1 ? PacketParser.hidden : PacketParser.dash
            return TerminalMatch(y > p + 1 ? y : p + 1)
        }
        if c == ch("+") {
            matched = PacketParser.plus
            return TerminalMatch(p + 1)
        }
        if c == ch(":") {
            matched = PacketParser.colon
            return TerminalMatch(p + 1)
        }
        if c == ch("a") {
            let d = t.accDescrEnd(p)
            if d.matched {
                matched = PacketParser.accDescrKind
                return d
            }
            failed = d
            let e = t.accTitleEnd(p)
            if e >= 0 {
                matched = PacketParser.accTitleKind
                return TerminalMatch(e)
            }
        }
        if c == ch("t") {
            let e = t.titleEnd(p)
            if e >= 0 {
                matched = PacketParser.titleKind
                return TerminalMatch(e)
            }
        }
        if c >= ch("0") && c <= ch("9") {
            let e = intEnd(p)
            if e >= 0 {
                matched = PacketParser.int
                return TerminalMatch(e)
            }
        }
        if c == ch("\"") || c == ch("'") {
            let e = t.stringEnd(p)
            if e.matched {
                matched = PacketParser.string
                return e
            }
            failed = e
        }
        if c == ch("%") {
            let e = t.commentEnd(p)
            if e >= 0 {
                matched = PacketParser.hidden
                return TerminalMatch(e)
            }
        }
        return failed
    }

    /// INT, `0|[1-9][0-9]*(?!\.)`, with a regular expression's backtracking: `12.` reads `1`.
    private func intEnd(_ p: Int) -> Int {
        if at(p) == ch("0") { return p + 1 }
        var e = p
        while e < n && text[e] >= ch("0") && text[e] <= ch("9") { e += 1 }
        if e < n && text[e] == ch(".") { return e - p >= 2 ? e - 1 : -1 }
        return e
    }

    /// A field Mermaid's populate throws on: its end before its start, its start not right after the
    /// last bit, or no bits (`+0`).
    static var invalidField: DiagnosticCode { DiagnosticCode.family("MF1741") }

    /// Mermaid's maxPacketSize: populate packs at most this many rows.
    private static let maxRows = 10_000

    private static let eof = 0
    private static let newline = 1
    private static let packetBeta = 2
    private static let packet = 3
    private static let dash = 4
    private static let plus = 5
    private static let colon = 6
    private static let accDescrKind = 7
    private static let accTitleKind = 8
    private static let titleKind = 9
    private static let int = 10
    private static let string = 11
    private static let error = 12
    private static let hidden = 13

    private static let packetWord = "packet"
    private static let packetBetaWord = "packet-beta"
}

/// The `packet:` settings Mermaid's renderer reads (`config.schema.yaml`, PacketDiagramConfig):
/// `bitsPerRow` (a whole number from 1 to 4096 here), `bitWidth` and `rowHeight` (from 1 to 1,000),
/// `paddingX` and `paddingY` (from 0 to 1,000), `showBits` (a boolean) and `bitOrder` (`ascending` or
/// `descending`). Any other key (`useMaxWidth`: the views fit anyway), and a value of the wrong kind
/// or out of range, is an `MF2008` information.
final class PacketConfigSection: ConfigSection {
    override var key: String { "packet" }
    override var directiveConfigKey: String { "packet" }

    var bitsPerRow: Int?
    var bitWidth: Double?
    var rowHeight: Double?
    var paddingX: Double?
    var paddingY: Double?
    var showBits: Bool?
    var descending: Bool?

    override func clear() {
        bitsPerRow = nil
        bitWidth = nil
        rowHeight = nil
        paddingX = nil
        paddingY = nil
        showBits = nil
        descending = nil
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
                case "bitsPerRow": bitsPerRow = nil
                case "bitWidth": bitWidth = nil
                case "rowHeight": rowHeight = nil
                case "paddingX": paddingX = nil
                case "paddingY": paddingY = nil
                case "showBits": showBits = nil
                case "bitOrder": descending = nil
                default: break
                }
                continue
            }
            let d = v.kind == ConfigValue.number ? Double(utf16String(v.text)) : nil
            let ok: Bool
            switch key {
            case "bitsPerRow":
                if let d, d >= 1.0, d <= 4096.0, d == d.rounded(.down) {
                    // parity: d is whole and from 1 to 4096, checked above.
                    bitsPerRow = Int(d)
                    ok = true
                } else {
                    ok = false
                }
            case "bitWidth", "rowHeight":
                if let d, d >= 1.0, d <= 1000.0 {
                    if key == "bitWidth" { bitWidth = d } else { rowHeight = d }
                    ok = true
                } else {
                    ok = false
                }
            case "paddingX", "paddingY":
                if let d, d >= 0.0, d <= 1000.0 {
                    if key == "paddingX" { paddingX = d } else { paddingY = d }
                    ok = true
                } else {
                    ok = false
                }
            case "showBits":
                ok = v.kind == ConfigValue.bool
                if ok { showBits = utf16String(v.text) == "true" }
            case "bitOrder":
                let s = utf16String(v.text)
                ok = v.kind == ConfigValue.string && (s == "ascending" || s == "descending")
                if ok { descending = s == "descending" }
            default:
                ok = false
            }
            if !ok { reader.ignored("packet.\(key)", ks, ke) }
        }
    }
}
