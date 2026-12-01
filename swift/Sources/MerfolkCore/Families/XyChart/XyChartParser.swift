// The XY chart parser: internal. Port changes line by line to XyChartParser.kt.
//
// After Mermaid 12.2.0's xychart.jison grammar and xychartDb.ts (MIT, Copyright (c) 2014 - 2022 Knut
// Sveidqvist), walked by hand as obsidianmd/pele@3a2f075's parser does (src/diagrams/xychart/parser.ts
// and db.ts, MIT, Copyright (c) 2026 kepano). See THIRD_PARTY_NOTICES.md. merfolk's changes: merfolk's
// diagnostics, statement spans, limits and lenient mode, and each statement applied to the database
// only once it has parsed.
//
// Grammar quirks kept, because Mermaid has them:
// - Statements need no separator (`xychart-beta title "T" x-axis [a, b]` is three); line breaks and
//   `;` may follow any statement and come before the first. Any number of `xychart-beta` or `xychart`
//   headers may open the chart, each with `vertical` or `horizontal` straight after it; none after the
//   first statement.
// - A text is a quoted string or a run of word tokens joined without the white space between them
//   (`title Sales Revenue` is `SalesRevenue`); `title`, `bar`, `line`, `x-axis`, `y-axis`,
//   `vertical` and `horizontal` inside one are keywords.
// - A text written `""` is no token, so `bar "" [1]` is a bar without a title and `title ""` fails.
// - An `accDescr {` that is never closed takes the rest of the input, and Jison's last try gives an
//   empty description after it: the chart is accepted with no description.
//
// The database (xychartDb.ts): the first series sets a linear x-axis from 1 to its length when no
// x-axis did; a series longer than a band axis's categories is cut to them; the y-axis's range grows
// to hold each series until a y-axis range is written; each series' values become `[x, value]`
// pairs, a band axis's categories or the linear axis's evenly spaced numbers written as JavaScript
// writes them.

final class XyChartParser {
    private let ctx: ParseContext
    private let enc: ClassEntityText
    private let t: [UInt16]
    private var tokens = XyChartTokens(types: [], starts: [], ends: [], endState: XyChartLexer.initial)

    /// The index of the last line break or `;` token in the source itself (not the virtual line break), or -1.
    private var lastSourceEol = -1

    // The database, as xychartDb.ts keeps it.
    private var title: String?
    private var accTitle: String?
    private var accDescr: String?
    private var orientation: XyChartOrientation?
    private var xTitle = ""
    private var xData = XAxisData.unset
    private var yTitle = ""
    private var yRange = YRange.unset
    private var plots: [XyChartPlot] = []
    private var dataPoints = 0

    init(_ ctx: ParseContext) {
        self.ctx = ctx
        enc = ClassEntityText(MermaidLexing.attributeQuotes(ctx.text))
        t = enc.text
    }

    func parse() -> ParseResult {
        let section = XyChartConfigSection()
        let reader = ctx.readConfig(section)
        if ctx.stopped { return ctx.result(nil) }
        tokens = XyChartLexer(t).tokenize()
        for k in 0..<tokens.size {
            let ty = tokens.types[k]
            if (ty == XyChartTok.newline || ty == XyChartTok.semi) && start(k) < ctx.virtualNewline { lastSourceEol = k }
        }
        var i = header()
        while !ctx.stopped {
            if !ctx.step(start(i)) { break }
            let ty = type(i)
            if ty == XyChartTok.end { break }
            if XyChartTok.isEol(ty) {
                i += 1
                continue
            }
            let after = statementAt(i)
            if after < 0 {
                if ctx.stopped { break }
                i = skip(i, -after - 1)
                continue
            }
            i = after
        }
        if ctx.rejected { return ctx.result(nil) }
        let xAxis: XyChartAxis
        switch xData {
        case .unset: xAxis = XyChartAxis(.band, xTitle, [], 0.0, 0.0)
        case .band(let categories): xAxis = XyChartAxis(.band, xTitle, categories, 0.0, 0.0)
        case .linear(let min, let max): xAxis = XyChartAxis(.linear, xTitle, [], min, max)
        }
        let yAxis: XyChartAxis
        switch yRange {
        case .unset: yAxis = XyChartAxis(.linear, yTitle, [], Double.infinity, -Double.infinity)
        case .grown(let min, let max): yAxis = XyChartAxis(.linear, yTitle, [], min, max)
        case .pinned(let min, let max): yAxis = XyChartAxis(.linear, yTitle, [], min, max)
        }
        let fmTitle = reader?.title
        return ctx.result(
            .xyChart(
                XyChartModel(
                    title, orientation, xAxis, yAxis, plots, accTitle: accTitle, accDescr: accDescr,
                    frontmatterTitle: (fmTitle ?? "").isEmpty ? nil : fmTitle, settings: section.settings(),
                    themeVariables: reader?.themeVariables() ?? []
                )
            )
        )
    }

    /// `start: eol start | XYCHART chartConfig start | XYCHART start | document`: the token after the headers.
    private func header() -> Int {
        var i = 0
        var seen = false
        while true {
            let ty = type(i)
            if XyChartTok.isEol(ty) {
                i += 1
                continue
            }
            if ty != XyChartTok.xychart { break }
            let first = i
            seen = true
            i += 1
            if type(i) == XyChartTok.chartOrientation {
                // parity: only compared with ASCII words, which no case mapping difference reaches.
                orientation = utf16String(raw(i)).lowercased() == "horizontal" ? .horizontal : .vertical
                i += 1
            }
            span(first, i, .header)
        }
        if !seen {
            problem(i, "Expected 'xychart-beta' or 'xychart', found \(describe(i))")
            if ctx.stopped { return i }
            return skip(i, i)
        }
        return i
    }

    // MARK: Tokens

    private func type(_ i: Int) -> Int { i >= 0 && i < tokens.size ? tokens.types[i] : XyChartTok.end }

    private func start(_ i: Int) -> Int { i >= 0 && i < tokens.size ? enc.start(tokens.starts[i]) : ctx.text.count }

    private func end(_ i: Int) -> Int { i >= 0 && i < tokens.size ? enc.end(tokens.starts[i], tokens.ends[i]) : ctx.text.count }

    /// Token `i`'s text as Mermaid's database sees it (placeholders and all).
    private func raw(_ i: Int) -> [UInt16] {
        if i < 0 || i >= tokens.size { return [] }
        let s = tokens.starts[i]
        let e = tokens.ends[i]
        return s <= e && e <= t.count ? Array(t[s..<e]) : []
    }

    private func describe(_ i: Int) -> String {
        switch type(i) {
        case XyChartTok.newline: return "a line break"
        case XyChartTok.eof, XyChartTok.end: return "the end of the input"
        case XyChartTok.error: return "'" + unrecognized(i) + "'"
        case XyChartTok.str: return "'\"" + ctx.quote(ClassEntityText.decode(raw(i))) + "\"'"
        default: return "'" + ctx.quote(ClassEntityText.decode(raw(i))) + "'"
        }
    }

    /// The character no rule reads at error token `i` (a surrogate pair whole).
    private func unrecognizedUnits(_ i: Int) -> [UInt16] {
        let s = start(i)
        let text = ctx.text
        if s < 0 || s >= text.count { return [] }
        let e = UTF16.isLeadSurrogate(text[s]) && s + 1 < text.count && UTF16.isTrailSurrogate(text[s + 1]) ? s + 2 : s + 1
        return Array(text[s..<e])
    }

    private func unrecognized(_ i: Int) -> String { utf16String(unrecognizedUnits(i)) }

    // MARK: Problems

    /// Reports what is wrong at token `i`: a lexical error, an unclosed quote at the end, or `message`.
    private func problem(_ i: Int, _ message: String) {
        let ty = type(i)
        if ty == XyChartTok.error {
            let s = start(i)
            ctx.problem(.unrecognizedText, "Unrecognized text '\(unrecognized(i))'", s, s + unrecognizedUnits(i).count)
            return
        }
        // A string the input ended in (`XyChartTokens.endState`): the lexer ran it to the end, and Jison gave
        // one more empty STR there, the last token before the END.
        if tokens.endState == XyChartLexer.string && i == tokens.size - 2 && type(i - 1) == XyChartTok.str {
            ctx.problem(.unterminated, "A quoted text is not closed with '\"'", openQuote(start(i - 1)), ctx.virtualNewline)
            return
        }
        if ty == XyChartTok.end {
            ctx.problem(.unexpectedToken, message, ctx.virtualNewline, ctx.virtualNewline)
            return
        }
        ctx.problem(.unexpectedToken, message, start(i), max(start(i), min(end(i), ctx.virtualNewline)))
    }

    /// The `"` before a string's text starting at `s`.
    private func openQuote(_ s: Int) -> Int {
        var k = s - 1
        while k > 0 && ctx.char(k) != ch("\"") { k -= 1 }
        return max(0, k)
    }

    private func fail(_ at: Int, _ message: String) -> Int {
        problem(at, message)
        return -(at + 1)
    }

    /// Lenient mode's skip over a statement that failed at token `at` and started at token `first`:
    /// through the next line break or `;` (or to the end). Records the statement as skipped.
    private func skip(_ first: Int, _ at: Int) -> Int {
        var k = max(at, first)
        while !XyChartTok.isEol(type(k)) && type(k) != XyChartTok.end && type(k) != XyChartTok.error { k += 1 }
        if type(k) == XyChartTok.error {
            // The lexer stopped: nothing after it can be read.
            ctx.addStatement(start(first), max(start(first), ctx.virtualNewline), .skipped, false)
            return tokens.size
        }
        span(first, k, .skipped)
        return type(k) == XyChartTok.end ? k : k + 1
    }

    /// A statement span from token `first` to token `after`, the one after it: through `after` when it is
    /// a line break or `;`. It is complete once a line break or `;` of the source comes at or after
    /// `after`: the text up to there can no longer change.
    private func span(_ first: Int, _ after: Int, _ kind: StatementKind) {
        let s = start(first)
        let sep = type(after) == XyChartTok.newline || type(after) == XyChartTok.semi
        let e = sep && start(after) < ctx.virtualNewline ? start(after) + 1 : after > first ? end(after - 1) : s
        ctx.addStatement(s, max(s, min(e, ctx.virtualNewline)), kind, after <= lastSourceEol)
    }

    // MARK: Statements

    /// The statement at token `i`: the token after it, or `-(k + 1)` for the token `k` it failed at.
    private func statementAt(_ i: Int) -> Int {
        switch type(i) {
        case XyChartTok.title:
            var label: [UInt16] = []
            let k = text(i + 1, &label)
            if k >= 0 {
                title = clean(label)
                span(i, k, .title)
            }
            return k
        case XyChartTok.xAxis, XyChartTok.yAxis: return axis(i)
        case XyChartTok.line, XyChartTok.bar: return plot(i)
        case XyChartTok.accTitle, XyChartTok.accDescr:
            // The lexer always follows the keyword with its value.
            let value = clean(raw(i + 1))
            if type(i) == XyChartTok.accTitle { accTitle = MermaidLexing.accTitle(value) } else { accDescr = MermaidLexing.accDescription(value) }
            span(i, i + 2, .accessibility)
            return i + 2
        case XyChartTok.accDescrMultilineValue:
            accDescr = MermaidLexing.accDescription(clean(raw(i)))
            span(i, i + 1, .accessibility)
            return i + 1
        case XyChartTok.xychart: return fail(i, "'\(utf16String(ClassEntityText.decode(raw(i))))' may only start the chart")
        case XyChartTok.chartOrientation:
            return fail(i, "'\(utf16String(ClassEntityText.decode(raw(i))))' may only follow the 'xychart-beta' header")
        default: return fail(i, "Expected a title, an axis, a bar or line series or an accessibility statement, found \(describe(i))")
        }
    }

    /// `X_AXIS parseXAxis` or `Y_AXIS parseYAxis` at token `i`.
    private func axis(_ i: Int) -> Int {
        let x = type(i) == XyChartTok.xAxis
        var k = i + 1
        var axisTitle: String?
        if XyChartTok.isText(type(k)) {
            var label: [UInt16] = []
            k = text(k, &label)
            if k < 0 { return k }
            axisTitle = clean(label)
        }
        var categories: [String]?
        var lo = 0.0
        var hi = 0.0
        var range = false
        if x && type(k) == XyChartTok.squareBracesStart {
            var list: [String] = []
            k += 1
            while true {
                var label: [UInt16] = []
                k = text(k, &label)
                if k < 0 { return k }
                list.append(clean(label))
                if type(k) != XyChartTok.comma { break }
                k += 1
            }
            if type(k) != XyChartTok.squareBracesEnd { return fail(k, "Expected ',' or ']' after a category, found \(describe(k))") }
            k += 1
            if ctx.overLimit(list.count - 1, ctx.limits.maxNodes, .tooManyNodes, "categories", start(i), end(k - 1)) { return -k }
            categories = list
        } else if type(k) == XyChartTok.number || axisTitle == nil {
            if type(k) != XyChartTok.number {
                let what = x ? "a title, categories such as [a, b] or a range such as 0 --> 10" : "a title or a range such as 0 --> 10"
                return fail(k, "Expected \(what), found \(describe(k))")
            }
            lo = JsNumber.parse(utf16String(raw(k)))
            k += 1
            if type(k) != XyChartTok.arrowDelimiter { return fail(k, "Expected '-->' after the range's first number, found \(describe(k))") }
            k += 1
            if type(k) != XyChartTok.number { return fail(k, "Expected a number after '-->', found \(describe(k))") }
            hi = JsNumber.parse(utf16String(raw(k)))
            k += 1
            range = true
        }
        // The axis data's action runs first, then the title's (an x-axis without one gets "").
        if x {
            if let categories {
                xData = .band(categories)
            } else if range {
                xData = .linear(lo, hi)
            }
            if axisTitle != nil || categories != nil || range { xTitle = axisTitle ?? "" }
        } else {
            if range { yRange = .pinned(lo, hi) }
            yTitle = axisTitle ?? ""
        }
        span(i, k, .setting)
        return k
    }

    /// `LINE text? plotData` or `BAR text? plotData` at token `i`.
    private func plot(_ i: Int) -> Int {
        let line = type(i) == XyChartTok.line
        var k = i + 1
        var plotTitle = ""
        if XyChartTok.isText(type(k)) {
            var label: [UInt16] = []
            k = text(k, &label)
            if k < 0 { return k }
            plotTitle = clean(label)
        }
        if type(k) != XyChartTok.squareBracesStart { return fail(k, "Expected '[' and the values, found \(describe(k))") }
        k += 1
        var values: [Double] = []
        var labels: [String] = []
        while true {
            if type(k) != XyChartTok.number { return fail(k, "Expected a number, found \(describe(k))") }
            values.append(JsNumber.parse(utf16String(raw(k))))
            k += 1
            if type(k) == XyChartTok.str {
                labels.append(clean(raw(k)))
                k += 1
            } else {
                labels.append("")
            }
            if type(k) != XyChartTok.comma { break }
            k += 1
        }
        if type(k) != XyChartTok.squareBracesEnd { return fail(k, "Expected ',' or ']' after a value, found \(describe(k))") }
        k += 1
        if ctx.overLimit(dataPoints + values.count - 1, ctx.limits.maxNodes, .tooManyNodes, "data points", start(i), end(k - 1)) { return -k }
        dataPoints += values.count
        let data = transform(values)
        var hasLabel = false
        for l in labels where !l.isEmpty { hasLabel = true }
        let s = start(i)
        plots.append(
            XyChartPlot(
                "plot:" + String(plots.count), line ? .line : .bar, plotTitle, data, line && hasLabel ? labels : nil,
                ctx.range(s, Swift.max(s, Swift.min(end(k - 1), ctx.virtualNewline)))
            )
        )
        span(i, k, .declaration)
        return k
    }

    /// `text` at token `i` into `out` (a string, or Mermaid's joined word tokens): the token after it, or a failure.
    private func text(_ i: Int, _ out: inout [UInt16]) -> Int {
        if !XyChartTok.isText(type(i)) { return fail(i, "Expected a text, found \(describe(i))") }
        if type(i) == XyChartTok.str {
            out += raw(i)
            return i + 1
        }
        var k = i
        while XyChartTok.isWord(type(k)) {
            out += raw(k)
            k += 1
        }
        return k
    }

    /// A text as the database keeps it: trimmed, with the entity placeholders turned back.
    private func clean(_ s: [UInt16]) -> String { ClassEntityText.decode(MermaidLexing.jsTrim(utf16String(s))) }

    // MARK: The database

    /// `xyChartData.xAxis` with `hasSetXAxis`: Mermaid's default until an x-axis statement or the first
    /// series sets it, then a band axis's categories or a linear axis's range.
    private enum XAxisData {
        /// Nothing has set it: Mermaid's default, a band axis with no categories.
        case unset
        case band([String])
        case linear(Double, Double)
    }

    /// `xyChartData.yAxis`'s range with `hasSetYAxis` (the y-axis is always linear).
    private enum YRange {
        /// No series and no range yet: Mermaid's default, from +Infinity to -Infinity.
        case unset
        /// Grown to hold each series so far: the next one grows it further.
        case grown(Double, Double)
        /// Written by a y-axis statement: series no longer change it.
        case pinned(Double, Double)
    }

    /// transformDataWithoutCategory: the series' `[x, value]` pairs, setting the axes as Mermaid does.
    private func transform(_ input: [Double]) -> [XyChartDatum] {
        var data = input
        // The default band axis has no range, so Mermaid's min(Infinity, 1) and max(-Infinity, length)
        // make the first series' linear axis run from 1 to its length.
        if case .unset = xData { xData = .linear(1.0, Double(data.count)) }
        let x = xData
        if case .band(let categories) = x, data.count > categories.count { data = Array(data[0..<categories.count]) }
        let y = yRange
        if case .pinned = y {} else {
            var lo = Double.infinity
            var hi = -Double.infinity
            for v in data {
                lo = Js.min(lo, v)
                hi = Js.max(hi, v)
            }
            if case .grown(let min, let max) = y { yRange = .grown(Js.min(min, lo), Js.max(max, hi)) } else { yRange = .grown(lo, hi) }
        }
        var out: [XyChartDatum] = []
        switch x {
        case .band(let categories):
            for c in categories.indices { out.append(XyChartDatum(categories[c], c < data.count ? data[c] : nil)) }
        case .linear(let min, let max):
            if data.count == 1 {
                out.append(XyChartDatum(JsNumber.string(min), data[0]))
            } else {
                let step = (max - min) / Double(data.count - 1)
                for index in data.indices { out.append(XyChartDatum(JsNumber.string(min + Double(index) * step), data[index])) }
            }
        case .unset: break
        }
        return out
    }
}

/// The `xyChart:` settings Mermaid's renderer reads (`config.schema.yaml`, XYChartConfig and
/// XYChartAxisConfig): numbers, booleans, `chartOrientation` (`vertical` or `horizontal`) and the two
/// axis objects. A value of the wrong kind and any other key (`useMaxWidth` among them: the views fit
/// anyway) is an `MF2008` information. A directive's top-level `config` goes to `xychart`, which is not
/// a config key, so Mermaid drops it.
final class XyChartConfigSection: ConfigSection {
    override var key: String { "xyChart" }
    override var directiveConfigKey: String { "xychart" }

    // parity: fixed ASCII names without K, ; or a backquote, which have no canonical twins.
    private var numbers: [String: Double] = [:] // lookup only, never iterated
    // parity: fixed ASCII names without K, ; or a backquote, which have no canonical twins.
    private var flags: [String: Bool] = [:] // lookup only, never iterated
    private var orientation: XyChartOrientation?

    override func clear() {
        numbers = [:]
        flags = [:]
        orientation = nil
    }

    override func read(_ map: ConfigValue, _ clearOnNull: Bool, _ reader: ConfigReader) {
        readObject(map, clearOnNull, reader, "")
    }

    private func readObject(_ map: ConfigValue, _ clearOnNull: Bool, _ reader: ConfigReader, _ prefix: String) {
        for i in 0..<map.keys.count where i < map.values.count {
            let key = utf16String(map.keys[i])
            let v = map.values[i]
            let ks = map.keyStarts.checkedValue(i)
            let ke = map.keyEnds.checkedValue(i)
            let name = prefix + key
            if v.kind == ConfigValue.null {
                if !clearOnNull { continue }
                numbers[name] = nil
                flags[name] = nil
                if name == "chartOrientation" { orientation = nil }
                continue
            }
            if prefix.isEmpty && (key == "xAxis" || key == "yAxis") {
                if v.kind == ConfigValue.map { readObject(v, clearOnNull, reader, key + ".") } else { reader.ignored("xyChart." + key, ks, ke) }
                continue
            }
            let numberKeys = prefix.isEmpty ? XyChartConfigSection.numberKeys : XyChartConfigSection.axisNumberKeys
            let flagKeys = prefix.isEmpty ? XyChartConfigSection.flagKeys : XyChartConfigSection.axisFlagKeys
            if numberKeys.contains(key) {
                let d: Double?
                if let range = XyChartConfigSection.ranges[key] {
                    d = reader.clamped("xyChart." + name, v, range.0, range.1)
                } else {
                    // labelRotation: an angle; the scene keeps only -90 to 90.
                    let n = v.kind == ConfigValue.number ? Double(utf16String(v.text)) : nil
                    d = n.flatMap { $0.isNaN || $0.isInfinite ? nil : $0 }
                }
                if let d { numbers[name] = d } else { reader.ignored("xyChart." + name, ks, ke) }
            } else if flagKeys.contains(key) {
                if v.kind == ConfigValue.bool { flags[name] = v.text == Array("true".utf16) } else { reader.ignored("xyChart." + name, ks, ke) }
            } else if prefix.isEmpty && key == "chartOrientation" {
                let s = v.kind == ConfigValue.string ? utf16String(v.text) : ""
                if s == "vertical" {
                    orientation = .vertical
                } else if s == "horizontal" {
                    orientation = .horizontal
                } else {
                    reader.ignored("xyChart." + name, ks, ke)
                }
            } else {
                reader.ignored("xyChart." + name, ks, ke)
            }
        }
    }

    func settings() -> XyChartSettings {
        XyChartSettings(
            width: numbers["width"], height: numbers["height"], titleFontSize: numbers["titleFontSize"], titlePadding: numbers["titlePadding"],
            showTitle: flags["showTitle"], showLegend: flags["showLegend"], legendFontSize: numbers["legendFontSize"],
            legendPadding: numbers["legendPadding"], showDataLabel: flags["showDataLabel"], showDataLabelOutsideBar: flags["showDataLabelOutsideBar"],
            chartOrientation: orientation, plotReservedSpacePercent: numbers["plotReservedSpacePercent"], xAxis: axis("xAxis."), yAxis: axis("yAxis.")
        )
    }

    private func axis(_ p: String) -> XyChartAxisSettings {
        XyChartAxisSettings(
            showLabel: flags[p + "showLabel"], labelFontSize: numbers[p + "labelFontSize"], labelPadding: numbers[p + "labelPadding"],
            showTitle: flags[p + "showTitle"], titleFontSize: numbers[p + "titleFontSize"], titlePadding: numbers[p + "titlePadding"],
            showTick: flags[p + "showTick"], tickLength: numbers[p + "tickLength"], tickWidth: numbers[p + "tickWidth"],
            showAxisLine: flags[p + "showAxisLine"], axisLineWidth: numbers[p + "axisLineWidth"], labelRotation: numbers[p + "labelRotation"]
        )
    }

    // parity: fixed ASCII names without K, ; or a backquote, which have no canonical twins.
    private static let numberKeys: Set<String> = [
        "width", "height", "titleFontSize", "titlePadding", "legendFontSize", "legendPadding", "plotReservedSpacePercent",
    ]
    // parity: fixed ASCII names without K, ; or a backquote, which have no canonical twins.
    private static let flagKeys: Set<String> = ["showTitle", "showLegend", "showDataLabel", "showDataLabelOutsideBar"]
    // parity: fixed ASCII names without K, ; or a backquote, which have no canonical twins.
    private static let axisNumberKeys: Set<String> = [
        "labelFontSize", "labelPadding", "titleFontSize", "titlePadding", "tickLength", "tickWidth", "axisLineWidth", "labelRotation",
    ]
    // parity: fixed ASCII names without K, ; or a backquote, which have no canonical twins.
    private static let axisFlagKeys: Set<String> = ["showLabel", "showTitle", "showTick", "showAxisLine"]

    /// The range each number is taken in (the axes' and the chart's keys share names).
    // parity: fixed ASCII names without K, ; or a backquote, which have no canonical twins.
    private static let ranges: [String: (Double, Double)] = [
        "width": (1.0, ConfigLimits.maxExtent),
        "height": (1.0, ConfigLimits.maxExtent),
        "titleFontSize": (ConfigLimits.minFont, ConfigLimits.maxFont),
        "legendFontSize": (ConfigLimits.minFont, ConfigLimits.maxFont),
        "labelFontSize": (ConfigLimits.minFont, ConfigLimits.maxFont),
        "titlePadding": (0.0, ConfigLimits.maxGap),
        "legendPadding": (0.0, ConfigLimits.maxGap),
        "labelPadding": (0.0, ConfigLimits.maxGap),
        "tickLength": (0.0, ConfigLimits.maxGap),
        "tickWidth": (0.0, ConfigLimits.maxStroke),
        "axisLineWidth": (0.0, ConfigLimits.maxStroke),
        "plotReservedSpacePercent": (0.0, 100.0),
    ]
}
