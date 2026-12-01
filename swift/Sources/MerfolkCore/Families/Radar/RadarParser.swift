// The radar chart lexer and parser: internal. Port changes line by line to RadarParser.kt.
//
// Mermaid 12.2.0 parses radar charts with a Langium grammar (packages/parser/src/language/radar/
// radar.langium and common/common.langium) and fills its database from the tree (diagrams/radar/
// parser.ts and db.ts), MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md.
// Mermaid rejects the source on any lexer or parser error and on what its database throws, so strict
// mode stops at the first problem.
//
// The lexer is Chevrotain's as Langium builds it, in the token order Mermaid's generated lexer has: at
// each position the first token type that matches wins. The keywords first, longest first
// (`radar-beta:`, `radar-beta` followed by white space, `%%` or the end, `showLegend`, `graticule`,
// `curve`, `ticks`, `axis`, `max`, `min`, then `:`, `,`, `[`, `]`, `{`, `}`), each word giving way to a
// longer ID (`maxi` is a name); then GRATICULE (`circle`, `polygon`) and BOOLEAN (`true`, `false`),
// which do not give way (`circles` is `circle` and `s`); ACC_DESCR, ACC_TITLE and TITLE, each with the
// spaces and tabs before it (`axis title` is `axis` and a title); NUMBER
// (`[0-9]+\.[0-9]+(?!\.)|0|[1-9][0-9]*(?!\.)`, with a regular expression's backtracking: `01` is `0`
// and `1`); STRING; ID (`[\w]([-\w]*\w)?`); the line break; and the hidden white space, YAML,
// directive and comment rules. Where none matches, characters are skipped until one does: a lexer error.
// After obsidianmd/pele@3a2f075's radar parser (src/diagrams/radar/parser.ts, MIT, Copyright (c) 2026
// kepano), which merfolk's differs from where Mermaid 12.2.0's generated lexer does (GRATICULE and
// BOOLEAN never give way to a name).
//
// The grammar: line breaks, the header (`radar-beta`, `radar-beta:` or `radar-beta :`), then any number
// of line breaks, `title`, `accTitle` and `accDescr` statements (each followed by line breaks or the
// end), `axis a["A"], b`, `curve c["C"]{1, 2}` or `curve c{a: 1, b 2}` (one kind of entry in a curve;
// line breaks after `{`, after each `,` and before `}`), and options (`showLegend true, ticks 5,
// max 10, min 0, graticule polygon`), none needing a separator from the next. The database then reads
// every axis, then every curve (one written with axis names takes, for each axis in order, the first
// entry naming it: `Missing entry for axis X` when there is none, `Axes must be populated before curves
// for reference entries` when there are no axes), then the options, the last of each kind winning
// (`ticks` at most 32).

final class RadarParser {
    private let ctx: ParseContext
    // Mermaid's cleanupText (attribute quotes) keeps every offset; encodeEntities' placeholders are mapped back.
    private let enc: ClassEntityText
    private let text: [UInt16]
    private let n: Int

    // The common terminals, reading the encoded text: the virtual line break as an index of it.
    private let t: LangiumTerminals

    // The current token.
    private var kind = RadarParser.eof
    private var tokStart = 0
    private var tokEnd = 0
    private var pos = 0
    private var prevEnd = 0
    private var errorWhy = LangiumTerminals.plain

    /// Where the last line break of the source itself (not the virtual one) is, or -1.
    private let lastSourceNewline: Int

    // The tree, as Langium builds it.
    private var title: String?
    private var accTitle: String?
    private var accDescr: String?
    private var axisNames: [String] = []
    private var axisLabels: [String?] = []
    private var axisRanges: [SourceRange] = []
    private var curveNames: [String] = []
    private var curveLabels: [String?] = []
    private var curveEntries: [[Double]] = []
    private var curveAxes: [[String]?] = []
    private var curveRanges: [SourceRange] = []
    private var curveStarts: [Int] = []
    private var curveEnds: [Int] = []

    /// Set by `label` when it reported a problem.
    private var labelFailed = false
    private var showLegend: Bool?
    private var ticks: Double?
    private var maxOption: Double?
    private var minOption: Double?
    private var graticule: RadarGraticule?
    private var hasOptions = false

    init(_ ctx: ParseContext) {
        self.ctx = ctx
        enc = ClassEntityText(MermaidLexing.attributeQuotes(ctx.text))
        text = enc.text
        n = text.count
        t = LangiumTerminals(text, enc.firstFrom(ctx.virtualNewline))
        var k = ctx.virtualNewline - 1
        while k >= 0 && ctx.char(k) != ch("\n") { k -= 1 }
        lastSourceNewline = k
    }

    private var faulted: Bool { ctx.faulted || t.fault }

    /// The unit at `i`, checked: out of range is a fault (MF9001), as Kotlin's index would throw.
    private func at(_ i: Int) -> UInt16 { text.checked(i, or: 0, fault: &ctx.fault) }

    func parse() -> ParseResult {
        let section = RadarConfigSection()
        let reader = ctx.readConfig(section)
        if ctx.stopped { return ctx.result(nil) }
        advance()
        while kind == RadarParser.newline { advance() }
        header()
        while !ctx.stopped {
            if !ctx.step(enc.start(tokStart)) { break }
            if kind == RadarParser.eof { break }
            switch kind {
            case RadarParser.newline: advance()
            case RadarParser.title, RadarParser.accTitle, RadarParser.accDescr: textStatement()
            case RadarParser.axis: axisStatement()
            case RadarParser.curve: curveStatement()
            case RadarParser.showLegend, RadarParser.ticks, RadarParser.maxKey, RadarParser.minKey, RadarParser.graticuleKey: optionStatement()
            default:
                let s = tokStart
                problem(statementMessage())
                skip(s)
            }
        }
        if t.fault { ctx.fault = true }
        ctx.holdFrom(t.heldFrom)
        if ctx.rejected { return ctx.result(nil) }
        guard let curves = curves() else { return ctx.result(nil) }
        if ctx.rejected { return ctx.result(nil) }
        var axes: [RadarAxis] = []
        for k in axisNames.indices { axes.append(RadarAxis("axis:" + String(k), axisNames[k], axisLabels[k] ?? axisNames[k], axisRanges[k])) }
        let fmTitle = reader?.title
        var t = ticks ?? 5.0
        if t > RadarParser.maxTicks { t = RadarParser.maxTicks }
        return ctx.result(
            .radar(
                RadarModel(
                    title, axes, curves, showLegend: showLegend ?? true, ticks: t, max: maxOption, min: minOption ?? 0.0, graticule: graticule ?? .circle,
                    accTitle: accTitle, accDescr: accDescr, frontmatterTitle: (fmTitle ?? "").isEmpty ? nil : fmTitle, settings: section.settings(),
                    themeVariables: reader?.themeVariables() ?? [], hasOptions: hasOptions
                )
            )
        )
    }

    /// The database's setCurves: each curve's entries, in the axes' order for entries written with axis
    /// names. Nil, after the problem, where Mermaid throws (strict mode); lenient mode leaves such a
    /// curve out.
    private func curves() -> [RadarCurve]? {
        var out: [RadarCurve] = []
        for k in curveNames.indices {
            let values = curveEntries[k]
            var entries = values
            if let named = curveAxes[k] {
                let s = curveStarts[k]
                let e = curveEnds[k]
                if axisNames.isEmpty {
                    ctx.problem(RadarParser.noAxes, "Axes must be populated before curves for reference entries", s, e)
                    if ctx.stopped { return nil }
                    continue
                }
                // Each name's first entry, found once (a search of the entries for every axis was the
                // product of their numbers), and charged as one unit an entry and an axis.
                if !ctx.charge(named.count + axisNames.count) { return nil }
                var first: [[UInt16]: Int] = [:] // lookup only, never iterated
                first.reserveCapacity(named.count * 2)
                for i in named.indices {
                    let u = Array(named[i].utf16)
                    if first[u] == nil { first[u] = i }
                }
                var ordered: [Double] = []
                var missing: String?
                for a in axisNames.indices {
                    guard let at = first[Array(axisNames[a].utf16)], at < values.count else {
                        missing = axisLabels[a] ?? axisNames[a]
                        break
                    }
                    ordered.append(values[at])
                }
                if let missing {
                    ctx.problem(RadarParser.missingEntry, "Missing entry for axis " + missing, s, e)
                    if ctx.stopped { return nil }
                    continue
                }
                entries = ordered
            }
            out.append(RadarCurve("curve:" + String(k), curveNames[k], curveLabels[k] ?? curveNames[k], entries, curveRanges[k]))
        }
        return out
    }

    // MARK: Statements

    private func header() {
        let s = tokStart
        if kind == RadarParser.radarColon {
            advance()
        } else if kind == RadarParser.radar {
            advance()
            if kind == RadarParser.colon { advance() }
        } else {
            problem("Expected 'radar-beta', found \(describe())")
            if ctx.stopped { return }
            skip(s)
            return
        }
        addStatement(s, prevEnd, .header)
    }

    /// `title`, `accTitle` or `accDescr`, then line breaks or the end.
    private func textStatement() {
        let s = tokStart
        let k = kind
        let value: String
        switch k {
        case RadarParser.title: value = titleValue(tokStart, tokEnd)
        case RadarParser.accTitle: value = MermaidLexing.accTitle(accTitleValue(tokStart, tokEnd))
        default: value = MermaidLexing.accDescription(accDescrValue(tokStart, tokEnd))
        }
        advance()
        if kind != RadarParser.newline && kind != RadarParser.eof {
            let what = k == RadarParser.title ? "the title" : k == RadarParser.accTitle ? "the accessibility title" : "the accessibility description"
            problem("Expected a line break after \(what), found \(describe())")
            skip(s)
            return
        }
        addStatement(s, prevEnd, k == RadarParser.title ? .title : .accessibility)
        // Langium keeps the last value; populateCommonDb sets only a non-empty one.
        let v: String? = value.isEmpty ? nil : value
        switch k {
        case RadarParser.title: title = v
        case RadarParser.accTitle: accTitle = v
        default: accDescr = v
        }
    }

    /// `axis` Axis (`,` Axis)*: Axis is `name ["label"]?`.
    private func axisStatement() {
        let s = tokStart
        advance()
        var names: [String] = []
        var labels: [String?] = []
        var starts: [Int] = []
        var ends: [Int] = []
        while true {
            if kind != RadarParser.id {
                problem("Expected an axis name, found \(describe())")
                skip(s)
                return
            }
            starts.append(tokStart)
            names.append(decoded(tokStart, tokEnd))
            advance()
            let label = self.label()
            if labelFailed {
                skip(s)
                return
            }
            labels.append(label)
            ends.append(prevEnd)
            if kind != RadarParser.comma { break }
            advance()
        }
        if ctx.overLimit(axisNames.count + names.count - 1, ctx.limits.maxNodes, .tooManyNodes, "axes", s, prevEnd) { return }
        for k in names.indices {
            axisNames.append(names[k])
            axisLabels.append(labels[k])
            axisRanges.append(ctx.range(enc.start(starts[k]), enc.end(starts[k], ends[k])))
        }
        addStatement(s, prevEnd, .declaration)
    }

    /// `curve` Curve (`,` Curve)*: Curve is `name ["label"]? { entries }`.
    private func curveStatement() {
        let s = tokStart
        advance()
        var names: [String] = []
        var labels: [String?] = []
        var entryLists: [[Double]] = []
        var axisLists: [[String]?] = []
        var starts: [Int] = []
        var ends: [Int] = []
        while true {
            if kind != RadarParser.id {
                problem("Expected a curve name, found \(describe())")
                skip(s)
                return
            }
            starts.append(tokStart)
            names.append(decoded(tokStart, tokEnd))
            advance()
            let label = self.label()
            if labelFailed {
                skip(s)
                return
            }
            labels.append(label)
            if kind != RadarParser.lbrace {
                problem("Expected '{' and the curve's values, found \(describe())")
                skip(s)
                return
            }
            advance()
            while kind == RadarParser.newline { advance() }
            var values: [Double] = []
            var axes: [String]?
            if kind == RadarParser.id { axes = [] }
            while true {
                if axes != nil {
                    if kind != RadarParser.id {
                        problem("Expected an axis name, found \(describe())")
                        skip(s)
                        return
                    }
                    axes?.append(decoded(tokStart, tokEnd))
                    advance()
                    if kind == RadarParser.colon { advance() }
                }
                if kind != RadarParser.number {
                    problem(axes == nil && values.isEmpty ? "Expected a number or an axis name, found \(describe())" : "Expected a number, found \(describe())")
                    skip(s)
                    return
                }
                values.append(JsNumber.parse(slice(tokStart, tokEnd)))
                // A curve of thousands of entries is one statement: a unit and a check every `checkEntries`.
                if values.count % RadarParser.checkEntries == 0 && !ctx.charge(1) { return }
                advance()
                if kind != RadarParser.comma { break }
                advance()
                while kind == RadarParser.newline { advance() }
            }
            while kind == RadarParser.newline { advance() }
            if kind != RadarParser.rbrace {
                problem("Expected ',' or '}' after a value, found \(describe())")
                skip(s)
                return
            }
            advance()
            entryLists.append(values)
            axisLists.append(axes)
            ends.append(prevEnd)
            if kind != RadarParser.comma { break }
            advance()
        }
        if ctx.overLimit(curveNames.count + names.count - 1, ctx.limits.maxNodes, .tooManyNodes, "curves", s, prevEnd) { return }
        for k in names.indices {
            curveNames.append(names[k])
            curveLabels.append(labels[k])
            curveEntries.append(entryLists[k])
            curveAxes.append(axisLists[k])
            curveStarts.append(enc.start(starts[k]))
            curveEnds.append(enc.end(starts[k], ends[k]))
            curveRanges.append(ctx.range(enc.start(starts[k]), enc.end(starts[k], ends[k])))
        }
        addStatement(s, prevEnd, .declaration)
    }

    /// Option (`,` Option)*.
    private func optionStatement() {
        let s = tokStart
        var legend: Bool?
        var tickCount: Double?
        var maxValue: Double?
        var minValue: Double?
        var rings: RadarGraticule?
        while true {
            let k = kind
            if k != RadarParser.showLegend && k != RadarParser.ticks && k != RadarParser.maxKey && k != RadarParser.minKey && k != RadarParser.graticuleKey {
                problem("Expected an option (showLegend, ticks, max, min or graticule), found \(describe())")
                skip(s)
                return
            }
            advance()
            switch k {
            case RadarParser.showLegend:
                if kind != RadarParser.boolean {
                    problem("Expected true or false after 'showLegend', found \(describe())")
                    skip(s)
                    return
                }
                legend = slice(tokStart, tokEnd) == Array("true".utf16)
            case RadarParser.graticuleKey:
                if kind != RadarParser.graticule {
                    problem("Expected circle or polygon after 'graticule', found \(describe())")
                    skip(s)
                    return
                }
                rings = slice(tokStart, tokEnd) == Array("polygon".utf16) ? .polygon : .circle
            default:
                if kind != RadarParser.number {
                    let word = k == RadarParser.ticks ? "ticks" : k == RadarParser.maxKey ? "max" : "min"
                    problem("Expected a number after '\(word)', found \(describe())")
                    skip(s)
                    return
                }
                let v = JsNumber.parse(utf16String(slice(tokStart, tokEnd)))
                switch k {
                case RadarParser.ticks: tickCount = v
                case RadarParser.maxKey: maxValue = v
                default: minValue = v
                }
            }
            advance()
            if kind != RadarParser.comma { break }
            advance()
        }
        if let legend { showLegend = legend }
        if let tickCount { ticks = tickCount }
        if let maxValue { maxOption = maxValue }
        if let minValue { minOption = minValue }
        if let rings { graticule = rings }
        hasOptions = true
        addStatement(s, prevEnd, .setting)
    }

    /// `[ "label" ]` if there: its text, nil when there is none or after a problem (`labelFailed`).
    private func label() -> String? {
        labelFailed = false
        if kind != RadarParser.lbracket { return nil }
        advance()
        if kind != RadarParser.string {
            problem("Expected a quoted label after '[', found \(describe())")
            labelFailed = true
            return nil
        }
        let value = utf16String(ClassEntityText.decode(stringValue(tokStart, tokEnd)))
        advance()
        if kind != RadarParser.rbracket {
            problem("Expected ']' after the label, found \(describe())")
            labelFailed = true
            return nil
        }
        advance()
        return value
    }

    private func slice(_ s: Int, _ e: Int) -> [UInt16] { s >= 0 && s <= e && e <= n ? Array(text[s..<e]) : [] }

    private func decoded(_ s: Int, _ e: Int) -> String { utf16String(ClassEntityText.decode(slice(s, e))) }

    private func statementMessage() -> String {
        if kind == RadarParser.radar || kind == RadarParser.radarColon { return "'radar-beta' only belongs at the start" }
        return "Expected an axis, a curve, an option, a title or an accessibility statement, found \(describe())"
    }

    /// A statement span from `s` to `e` in the encoded text, through the line break after it when one
    /// follows. It is complete once a line break of the source comes after it (the text before can no
    /// longer change), and not after a `%%{`, `---` or `accDescr {` that later text may close.
    private func addStatement(_ s: Int, _ e: Int, _ statementKind: StatementKind, _ cutShort: Bool = false) {
        let os = enc.start(s)
        var oe = e > s ? enc.end(s, e) : os
        if kind == RadarParser.newline { oe = enc.end(tokStart, tokEnd) }
        oe = min(max(os, oe), ctx.virtualNewline)
        let complete = !cutShort && oe <= lastSourceNewline + 1 && lastSourceNewline >= os && (t.heldFrom < 0 || oe <= enc.start(t.heldFrom))
        ctx.addStatement(os, max(os, oe), statementKind, complete)
    }

    // MARK: Problems

    private func problem(_ message: String) {
        let s = enc.start(tokStart)
        let e = max(s, min(enc.end(tokStart, tokEnd), ctx.virtualNewline))
        if kind == RadarParser.error {
            switch errorWhy {
            case LangiumTerminals.unclosedDouble: ctx.problem(.unterminated, "A quoted text is not closed with '\"'", s, s + 1)
            case LangiumTerminals.unclosedSingle: ctx.problem(.unterminated, "A quoted text is not closed with \"'\"", s, s + 1)
            case LangiumTerminals.unclosedDescription: ctx.problem(.unterminated, "An accessibility description is not closed with '}'", s, e)
            default: ctx.problem(.unrecognizedText, "Unrecognized text \(describe())", s, e)
            }
            return
        }
        if kind == RadarParser.eof {
            ctx.problem(.unexpectedToken, message, ctx.virtualNewline, ctx.virtualNewline)
            return
        }
        ctx.problem(.unexpectedToken, message, s, e)
    }

    /// Lenient mode's skip over a statement that began at `s` and failed at the current token: through the next line break.
    private func skip(_ s: Int) {
        if ctx.stopped { return }
        // A statement the end of the input cut short (an open brace, a comma at the end) may still be mended.
        let cutShort = kind == RadarParser.eof || (kind == RadarParser.error && errorWhy != LangiumTerminals.plain)
        while kind != RadarParser.newline && kind != RadarParser.eof { advance() }
        addStatement(s, prevEnd, .skipped, cutShort)
        if kind == RadarParser.newline { advance() }
    }

    private func describe() -> String {
        switch kind {
        case RadarParser.newline: return "a line break"
        case RadarParser.eof: return "the end of the input"
        default:
            var u = ClassEntityText.decode(slice(tokStart, tokEnd))
            var a = 0
            while a < u.count && (u[a] == ch(" ") || u[a] == ch("\t")) { a += 1 }
            u = Array(u[a...])
            return "'" + ctx.quote(u) + "'"
        }
    }

    // MARK: Values

    /// Langium's STRING conversion: the quotes off, `\b`, `\f`, `\n`, `\r`, `\t`, `\v`, `\0` decoded, any other `\c` as `c`.
    private func stringValue(_ s: Int, _ e: Int) -> [UInt16] {
        var out: [UInt16] = []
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
        return out
    }

    /// The token's text after its leading spaces and tabs and `word`.
    private func after(_ s: Int, _ word: String) -> Int {
        var i = s
        while i < n && (text[i] == ch(" ") || text[i] == ch("\t")) { i += 1 }
        return i + word.utf16.count
    }

    /// TITLE's value (`title([\t ][^\n\r]*|)`): trimmed, runs of two or more tabs and spaces as one space.
    private func titleValue(_ s: Int, _ e: Int) -> String { ClassEntityText.decode(LangiumTerminals.single(slice(after(s, LangiumTerminals.titleWord), e))) }

    /// ACC_TITLE's value (`accTitle[\t ]*:([^\n\r]*)`), as `titleValue`.
    private func accTitleValue(_ s: Int, _ e: Int) -> String {
        var i = after(s, LangiumTerminals.accTitleWord)
        while i < e && at(i) != ch(":") { i += 1 }
        return ClassEntityText.decode(LangiumTerminals.single(slice(i + 1, e)))
    }

    /// ACC_DESCR's value: a line as `titleValue`; a block with Langium's line clean-ups.
    private func accDescrValue(_ s: Int, _ e: Int) -> String {
        var i = after(s, LangiumTerminals.accDescrWord)
        while i < e && (at(i) == ch(" ") || at(i) == ch("\t")) { i += 1 }
        if at(i) == ch(":") { return ClassEntityText.decode(LangiumTerminals.single(slice(i + 1, e))) }
        while i < e && at(i) != ch("{") { i += 1 }
        return ClassEntityText.decode(LangiumTerminals.block(slice(i + 1, e - 1)))
    }

    // MARK: Lexer

    /// Reads the next visible token into `kind`, `tokStart` and `tokEnd`, skipping hidden ones.
    private func advance() {
        prevEnd = tokEnd
        while true {
            if pos >= n || faulted {
                kind = RadarParser.eof
                tokStart = n
                tokEnd = n
                return
            }
            let m = match(pos)
            if m.matched {
                if matched == RadarParser.hidden {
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
            kind = RadarParser.error
            tokStart = s
            tokEnd = p
            pos = p
            return
        }
    }

    /// What `match` matched: a token kind or `hidden`.
    private var matched = RadarParser.eof

    /// The end of the first token type that matches at `p` (its kind in `matched`), or why none does:
    /// the reason of the last matcher tried that gave one (LangiumTerminals' rule).
    private func match(_ p: Int) -> TerminalMatch {
        var failed = TerminalMatch.noMatch
        let c = at(p)
        if c == ch("r") && MermaidSource.startsWith(text, "radar-beta:", p) {
            matched = RadarParser.radarColon
            return TerminalMatch(p + 11)
        }
        if c == ch("r") && MermaidSource.startsWith(text, "radar-beta", p) {
            let e = p + 10
            if e >= n || MermaidSource.startsWith(text, "%%", e) || CharClasses.isJsSpace(text[e]) {
                if t.idEnd(p) <= e {
                    matched = RadarParser.radar
                    return TerminalMatch(e)
                }
            }
        }
        for k in RadarParser.keywords.indices {
            let w = RadarParser.keywords[k]
            if c == w[0] && MermaidSource.startsWith(text, w, p) {
                let e = p + w.count
                let alt = t.idEnd(p)
                if alt > e {
                    matched = RadarParser.id
                    return TerminalMatch(alt)
                }
                matched = RadarParser.keywordKinds[k]
                return TerminalMatch(e)
            }
        }
        switch c {
        case ch(":"): return single(RadarParser.colon, p)
        case ch(","): return single(RadarParser.comma, p)
        case ch("["): return single(RadarParser.lbracket, p)
        case ch("]"): return single(RadarParser.rbracket, p)
        case ch("{"): return single(RadarParser.lbrace, p)
        case ch("}"): return single(RadarParser.rbrace, p)
        default: break
        }
        if MermaidSource.startsWith(text, "circle", p) {
            matched = RadarParser.graticule
            return TerminalMatch(p + 6)
        }
        if MermaidSource.startsWith(text, "polygon", p) {
            matched = RadarParser.graticule
            return TerminalMatch(p + 7)
        }
        if MermaidSource.startsWith(text, "true", p) {
            matched = RadarParser.boolean
            return TerminalMatch(p + 4)
        }
        if MermaidSource.startsWith(text, "false", p) {
            matched = RadarParser.boolean
            return TerminalMatch(p + 5)
        }
        if c == ch("a") || c == ch("t") || c == ch(" ") || c == ch("\t") {
            var w = p
            while w < n && (text[w] == ch(" ") || text[w] == ch("\t")) { w += 1 }
            let d = t.accDescrEnd(w)
            if d.matched {
                matched = RadarParser.accDescr
                return d
            }
            failed = d
            var e = t.accTitleEnd(w)
            if e >= 0 {
                matched = RadarParser.accTitle
                return TerminalMatch(e)
            }
            e = t.titleEnd(w)
            if e >= 0 {
                matched = RadarParser.title
                return TerminalMatch(e)
            }
        }
        if CharClasses.isDigit(c) {
            let e = numberEnd(p)
            if e >= 0 {
                matched = RadarParser.number
                return TerminalMatch(e)
            }
        }
        if c == ch("\"") || c == ch("'") {
            let e = t.stringEnd(p)
            if e.matched {
                matched = RadarParser.string
                return e
            }
            failed = e
        }
        if CharClasses.isWord(c) {
            matched = RadarParser.id
            return TerminalMatch(t.idEnd(p))
        }
        if c == ch("\n") || c == ch("\r") {
            let e = t.newlineEnd(p)
            if e >= 0 {
                matched = RadarParser.newline
                return TerminalMatch(e)
            }
        }
        if c == ch(" ") || c == ch("\t") {
            matched = RadarParser.hidden
            return TerminalMatch(t.whitespaceEnd(p))
        }
        if c == ch("-") {
            let e = t.yamlEnd(p)
            if e >= 0 {
                matched = RadarParser.hidden
                return TerminalMatch(e)
            }
        }
        if c == ch("%") {
            let e = t.commentEnd(p)
            if e >= 0 {
                matched = RadarParser.hidden
                return TerminalMatch(e)
            }
        }
        return failed
    }

    private func single(_ k: Int, _ p: Int) -> TerminalMatch {
        matched = k
        return TerminalMatch(p + 1)
    }

    /// NUMBER, `[0-9]+\.[0-9]+(?!\.)|0|[1-9][0-9]*(?!\.)`, with a regular expression's backtracking: a
    /// fraction followed by `.` gives up its last digit, `0` never looks past itself, and `12.` is `1`.
    private func numberEnd(_ p: Int) -> Int {
        let intEnd = digitsEnd(p)
        if intEnd == p { return -1 }
        if intEnd < n && text[intEnd] == ch(".") {
            let stop = digitsEnd(intEnd + 1)
            let length = stop - intEnd - 1
            if length > 0 && !(stop < n && text[stop] == ch(".")) { return stop }
            if length > 1 { return stop - 1 }
        }
        if at(p) == ch("0") { return p + 1 }
        if !(intEnd < n && text[intEnd] == ch(".")) { return intEnd }
        return intEnd - 1 > p ? intEnd - 1 : -1
    }

    private func digitsEnd(_ from: Int) -> Int {
        var i = from
        while i < n && text[i] >= ch("0") && text[i] <= ch("9") { i += 1 }
        return i
    }

    /// `Missing entry for axis X`: a curve written with axis names lacks one.
    static let missingEntry = DiagnosticCode.family("MF1661")

    /// `Axes must be populated before curves for reference entries`: a curve names axes and there are none.
    static let noAxes = DiagnosticCode.family("MF1662")

    private static let maxTicks = 32.0

    /// A curve's entries read between two checks.
    private static let checkEntries = 64

    private static let eof = 0
    private static let newline = 1
    private static let radarColon = 2
    private static let radar = 3
    private static let showLegend = 4
    private static let graticuleKey = 5
    private static let curve = 6
    private static let ticks = 7
    private static let axis = 8
    private static let maxKey = 9
    private static let minKey = 10
    private static let colon = 11
    private static let comma = 12
    private static let lbracket = 13
    private static let rbracket = 14
    private static let lbrace = 15
    private static let rbrace = 16
    private static let graticule = 17
    private static let boolean = 18
    private static let accDescr = 19
    private static let accTitle = 20
    private static let title = 21
    private static let number = 22
    private static let string = 23
    private static let id = 24
    private static let error = 25
    private static let hidden = 26

    private static let keywords: [[UInt16]] = ["showLegend", "graticule", "curve", "ticks", "axis", "max", "min"].map { Array($0.utf16) }
    private static let keywordKinds = [showLegend, graticuleKey, curve, ticks, axis, maxKey, minKey]
}

/// The `radar:` settings Mermaid's renderer reads (`config.schema.yaml`, RadarDiagramConfig): numbers.
/// A value of the wrong kind and any other key (`useMaxWidth` among them: the views fit anyway) is an
/// `MF2008` information.
final class RadarConfigSection: ConfigSection {
    override var key: String { "radar" }
    override var directiveConfigKey: String { "radar" }

    // parity: fixed ASCII names without K, ; or a backquote, which have no canonical twins.
    private var numbers: [String: Double] = [:] // lookup only, never iterated

    override func clear() {
        numbers = [:]
    }

    override func read(_ map: ConfigValue, _ clearOnNull: Bool, _ reader: ConfigReader) {
        for i in 0..<map.keys.count where i < map.values.count {
            let key = utf16String(map.keys[i])
            let v = map.values[i]
            let ks = map.keyStarts.checkedValue(i)
            let ke = map.keyEnds.checkedValue(i)
            if v.kind == ConfigValue.null {
                if clearOnNull { numbers[key] = nil }
                continue
            }
            if !RadarConfigSection.keys.contains(key) {
                reader.ignored("radar." + key, ks, ke)
                continue
            }
            let range = RadarConfigSection.ranges[key] ?? (0.0, 0.0)
            if let d = reader.clamped("radar." + key, v, range.0, range.1) { numbers[key] = d } else { reader.ignored("radar." + key, ks, ke) }
        }
    }

    func settings() -> RadarSettings {
        RadarSettings(
            width: numbers["width"], height: numbers["height"], marginTop: numbers["marginTop"], marginRight: numbers["marginRight"],
            marginBottom: numbers["marginBottom"], marginLeft: numbers["marginLeft"], axisScaleFactor: numbers["axisScaleFactor"],
            axisLabelFactor: numbers["axisLabelFactor"], curveTension: numbers["curveTension"]
        )
    }

    // parity: fixed ASCII names without K, ; or a backquote, which have no canonical twins.
    private static let keys: Set<String> = [
        "width", "height", "marginTop", "marginRight", "marginBottom", "marginLeft", "axisScaleFactor", "axisLabelFactor", "curveTension",
    ]

    /// The range each number is taken in: the factors scale the radius, the tension bends the curves.
    // parity: fixed ASCII names without K, ; or a backquote, which have no canonical twins.
    private static let ranges: [String: (Double, Double)] = [
        "width": (1.0, ConfigLimits.maxExtent),
        "height": (1.0, ConfigLimits.maxExtent),
        "marginTop": (0.0, ConfigLimits.maxGap),
        "marginRight": (0.0, ConfigLimits.maxGap),
        "marginBottom": (0.0, ConfigLimits.maxGap),
        "marginLeft": (0.0, ConfigLimits.maxGap),
        "axisScaleFactor": (0.0, 10.0),
        "axisLabelFactor": (0.0, 10.0),
        "curveTension": (0.0, 1.0),
    ]
}
