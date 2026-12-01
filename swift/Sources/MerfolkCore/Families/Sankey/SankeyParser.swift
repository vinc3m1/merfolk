// The Sankey diagram parser: internal. Port changes line by line to SankeyParser.kt.
//
// After Mermaid 12.2.0's sankey.jison grammar, sankeyUtils.ts (prepareTextForParsing) and sankeyDB.ts,
// MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist (see THIRD_PARTY_NOTICES.md). Mermaid's text goes
// through its preprocessing (`MermaidSource`), its entity encoding (`ClassEntityText`) and then
// prepareTextForParsing, whose patterns are written without the `m` flag: `^[^\S\n\r]+|[^\S\n\r]+$`
// trims only the whole text's two ends (not each row, as its comment says), runs of line breaks become
// one `\n` (inside quoted fields too), and the text is trimmed. The lexer is Jison's, first rule wins:
//
// - `sankey-beta`, then `sankey`, ASCII case-insensitive, only at the start (the detector has already
//   asked for a lower-case `sankey`);
// - then, outside quotes: the end, `\n` (NEWLINE), `,`, `"` (opens a quoted field), and TEXTDATA*:
//   printable ASCII but `"` and `,` (`[ -!#-+--~]`), which matches the
//   empty string too, so at any other character (a tab, `é`, an entity Mermaid encoded) Jison hands the
//   parser the same empty token again and the parse fails;
// - inside quotes: `"` not followed by `"` closes, before anything else (so `""` right after the opening
//   quote is an empty field, which the grammar rejects), then TEXTDATA, `,`, line breaks and `""` pairs.
//
// The grammar is `SANKEY NEWLINE record (NEWLINE record)* EOF?`, a record three fields with two commas
// between them, so a sankey needs at least one record, a row of spaces between records fails, and
// white space around a field is part of it (`A , B` names `A ` and ` B`, which the database trims). A
// name is the field trimmed with each `""` read as `"`; the value is `parseFloat` of the field trimmed
// (`12abc` is 12, `abc` NaN). Nodes are made in the order records name them, source before target.
//
// merfolk's changes: merfolk's diagnostics, statement spans, limits and lenient mode (a bad record is
// skipped through its line break). Mermaid's sanitizeText (DOMPurify) on names is not ported.

final class SankeyParser {
    private let ctx: ParseContext
    private let enc: ClassEntityText

    /// prepareTextForParsing of the encoded text.
    private let p: [UInt16]

    /// For each index of `p` (and one past its end), the index of the encoded text it comes from.
    private let pmap: [Int]

    private var nodeIds: [String] = []
    private var nodeRanges: [SourceRange] = []
    private var nodeIndex: [[UInt16]: Int] = [:] // lookup only, never iterated; UTF-16 keys, as Kotlin compares
    private var links: [SankeyLink] = []

    init(_ ctx: ParseContext) {
        self.ctx = ctx
        enc = ClassEntityText(ctx.text)
        let t = enc.text
        var out: [UInt16] = []
        out.reserveCapacity(t.count)
        var map = [Int](repeating: 0, count: t.count + 1)
        var i = 0
        // Runs of line breaks become one `\n`.
        while i < t.count {
            let c = t[i]
            if c == ch("\n") || c == ch("\r") {
                map[out.count] = i
                out.append(ch("\n"))
                while i < t.count && (t[i] == ch("\n") || t[i] == ch("\r")) { i += 1 }
                continue
            }
            map[out.count] = i
            out.append(c)
            i += 1
        }
        // Then JavaScript's trim.
        var a = 0
        var b = out.count
        while a < b && CharClasses.isJsSpace(out[a]) { a += 1 }
        while b > a && CharClasses.isJsSpace(out[b - 1]) { b -= 1 }
        p = Array(out[a..<b])
        var pm = [Int](repeating: 0, count: p.count + 1)
        for k in 0..<p.count { pm[k] = map[a + k] }
        pm[p.count] = p.isEmpty ? 0 : map[a + p.count - 1] + 1
        pmap = pm
    }

    func parse() -> ParseResult {
        let section = SankeyConfigSection()
        let reader = ctx.readConfig(section)
        if ctx.stopped { return ctx.result(nil) }
        var i = header()
        while i >= 0 && i < p.count && !ctx.stopped {
            if !ctx.step(pm(i)) { break }
            i = record(i)
        }
        if ctx.rejected { return ctx.result(nil) }
        var nodes: [SankeyNode] = []
        for k in nodeIds.indices { nodes.append(SankeyNode(nodeIds[k], "node:" + nodeIds[k], nodeRanges[k])) }
        return ctx.result(
            .sankey(SankeyModel(nodes, links, settings: section.settings(), frontmatterTitle: reader?.title, themeVariables: reader?.themeVariables() ?? []))
        )
    }

    // MARK: Positions

    /// `p`'s unit at `k`, 0 past its end.
    private func at(_ k: Int) -> UInt16 { k >= 0 && k < p.count ? p[k] : 0 }

    /// `p` from `s` to `e`, clamped.
    private func slice(_ s: Int, _ e: Int) -> [UInt16] {
        let a = max(0, min(s, p.count))
        let b = max(a, min(e, p.count))
        return Array(p[a..<b])
    }

    private func pm(_ k: Int) -> Int { k >= 0 && k < pmap.count ? pmap[k] : 0 }

    /// The cleaned text's index of `p` index `k`.
    private func pos(_ k: Int) -> Int { k >= p.count ? enc.start(pm(p.count)) : enc.start(pm(k)) }

    /// The cleaned text's end of the `p` range `[s, e)`.
    private func endAt(_ s: Int, _ e: Int) -> Int { e <= s ? pos(s) : enc.end(pm(s), pm(e - 1) + 1) }

    /// Whether the source holds a line break after `p` index `k`, which is the end of `p` or a `\n` there.
    private func lineBreakAfter(_ k: Int) -> Bool {
        if k < p.count { return at(k) == ch("\n") }
        var q = endAt(0, p.count)
        while q < ctx.virtualNewline {
            if ctx.char(q) == ch("\n") { return true }
            q += 1
        }
        return false
    }

    // MARK: The header

    /// `sankey-beta` or `sankey` and its line break: the index of the first record, or -1.
    private func header() -> Int {
        let len = asciiAt(0, "sankey-beta") ? 11 : asciiAt(0, "sankey") ? 6 : 0
        if len == 0 {
            // The detector asks for `sankey`, so this does not happen; kept for safety.
            problem(0, min(1, p.count), "Expected 'sankey' or 'sankey-beta', found \(describe(0))")
            return -1
        }
        let word = utf16String(slice(0, len))
        if len < p.count && at(len) == ch("\n") {
            ctx.addStatement(pos(0), endAt(0, len + 1), .header, true)
            return len + 1
        }
        if len >= p.count {
            problem(len, len, "Expected a line break and a link such as 'A,B,10' after '\(word)', found the end of the input")
            ctx.addStatement(pos(0), spanEnd(0, len), .header, lineBreakAfter(len))
            return -1
        }
        if !SankeyParser.textData(at(len)) && at(len) != ch(",") && at(len) != ch("\"") {
            unrecognized(len)
        } else {
            problem(len, tokenEnd(len), "Expected a line break after '\(word)', found \(describe(len))")
        }
        if ctx.stopped { return -1 }
        // Lenient: skip the rest of the line.
        let e = lineEnd(len)
        ctx.addStatement(pos(0), endAt(0, e < p.count ? e + 1 : e), .header, lineBreakAfter(e))
        return e < p.count ? e + 1 : -1
    }

    // MARK: Records

    /// One record starting at `s` and its line break: the index after it, or -1 to stop.
    private func record(_ s: Int) -> Int {
        var fields = [Int](repeating: 0, count: 6)
        var k = s
        for f in 0..<3 {
            let e = field(k, f)
            if e < 0 { return skip(s, -e - 1) }
            fields[f * 2] = k
            fields[f * 2 + 1] = e
            k = e
            if f < 2 {
                if k < p.count && at(k) == ch(",") {
                    k += 1
                    continue
                }
                let what = f == 0 ? "',' and the target after the source" : "',' and the value after the target"
                return fail(s, k, what)
            }
        }
        if k < p.count && at(k) != ch("\n") { return fail(s, k, "a line break after the value") }
        // The record parsed: Mermaid's action makes the source, then the target, then the link.
        guard let source = node(fields[0], fields[1], s, k) else { return -1 }
        guard let target = node(fields[2], fields[3], s, k) else { return -1 }
        if ctx.overLimit(links.count, ctx.limits.maxEdges, .tooManyEdges, "links", pos(s), endAt(s, k)) { return -1 }
        let value = JsNumber.parseFloat(utf16String(MermaidLexing.jsTrim(fieldText(fields[4], fields[5]))))
        links.append(SankeyLink("link:" + String(links.count), source, target, value, ctx.range(pos(s), endAt(s, k))))
        let complete = lineBreakAfter(k)
        ctx.addStatement(pos(s), k < p.count ? endAt(s, k + 1) : spanEnd(s, k), .graph, complete)
        return k < p.count ? k + 1 : -1
    }

    /// The end of a statement that runs to the end of `p`: through the source's line break after it, if any.
    private func spanEnd(_ s: Int, _ k: Int) -> Int {
        let e = endAt(s, k)
        var q = e
        while q < ctx.virtualNewline {
            if ctx.char(q) == ch("\n") { return q + 1 }
            q += 1
        }
        return e
    }

    /// The node a field names, made when it is new: its index, or nil at a limit.
    private func node(_ fs: Int, _ fe: Int, _ s: Int, _ k: Int) -> Int? {
        let units = SankeyParser.undoubled(MermaidLexing.jsTrim(fieldText(fs, fe)))
        if let known = nodeIndex[units] { return known }
        if ctx.overLimit(nodeIds.count, ctx.limits.maxNodes, .tooManyNodes, "nodes", pos(s), endAt(s, k)) { return nil }
        nodeIndex[units] = nodeIds.count
        nodeIds.append(utf16String(units))
        nodeRanges.append(ctx.range(pos(fs), endAt(fs, fe)))
        return nodeIds.count - 1
    }

    /// `replaceAll('""', '"')`.
    private static func undoubled(_ u: [UInt16]) -> [UInt16] {
        var out: [UInt16] = []
        out.reserveCapacity(u.count)
        var i = 0
        while i < u.count {
            if u[i] == ch("\"") && i + 1 < u.count && u[i + 1] == ch("\"") {
                out.append(ch("\""))
                i += 2
                continue
            }
            out.append(u[i])
            i += 1
        }
        return out
    }

    /// A field's text: a quoted field without its quotes (`""` still doubled), else as written.
    private func fieldText(_ fs: Int, _ fe: Int) -> [UInt16] {
        fe > fs && at(fs) == ch("\"") ? slice(fs + 1, fe - 1) : slice(fs, fe)
    }

    /// The field at `k` (number `f`: source, target, value): its end, or `-(at + 1)` after reporting the
    /// problem at `at`.
    private func field(_ k: Int, _ f: Int) -> Int {
        let name = f == 0 ? "a source node" : f == 1 ? "a target node" : "a value"
        if k >= p.count || at(k) == ch("\n") || at(k) == ch(",") {
            problem(k, tokenEnd(k), "Expected \(name), found \(describe(k))")
            return -(k + 1)
        }
        if at(k) == ch("\"") { return quoted(k) }
        var e = k
        while e < p.count && SankeyParser.textData(at(e)) { e += 1 }
        if e == k {
            unrecognized(k)
            return -(k + 1)
        }
        return e
    }

    /// A quoted field opening at `k`: its end after the closing quote, or `-(at + 1)` after the problem.
    private func quoted(_ k: Int) -> Int {
        let j = k + 1
        // `"` not followed by `"` closes before anything else is read: an empty field.
        if j < p.count && at(j) == ch("\"") && !(j + 1 < p.count && at(j + 1) == ch("\"")) {
            problem(k, j + 1, "A quoted field needs text between its quotes")
            return -(k + 1)
        }
        var e = j
        while e < p.count {
            let c = at(e)
            if SankeyParser.textData(c) || c == ch(",") || c == ch("\n") || c == ch("\r") {
                e += 1
            } else if c == ch("\"") && e + 1 < p.count && at(e + 1) == ch("\"") {
                e += 2
            } else {
                break
            }
        }
        if e < p.count && at(e) == ch("\"") && e > j { return e + 1 }
        if e >= p.count {
            ctx.problem(.unterminated, "A quoted field is not closed with '\"'", pos(k), endAt(k, p.count))
            return -(p.count + 1)
        }
        unrecognized(e)
        return -(e + 1)
    }

    /// A problem at `k` where the parser wanted `what`, after the record that started at `s`: skips it.
    private func fail(_ s: Int, _ k: Int, _ what: String) -> Int {
        let c = at(k)
        if k < p.count && !SankeyParser.textData(c) && c != ch(",") && c != ch("\"") && c != ch("\n") {
            unrecognized(k)
        } else {
            problem(k, tokenEnd(k), "Expected \(what), found \(describe(k))")
        }
        return skip(s, k)
    }

    /// Lenient mode's skip over a record that started at `s` and failed at `k`: through the next line
    /// break (to the end after an unclosed quote). Records the statement as skipped. -1 to stop.
    private func skip(_ s: Int, _ k: Int) -> Int {
        if ctx.stopped { return -1 }
        let e = k >= p.count ? p.count : lineEnd(k)
        ctx.addStatement(pos(s), e < p.count ? endAt(s, e + 1) : spanEnd(s, e), .skipped, e < p.count)
        return e < p.count ? e + 1 : -1
    }

    /// The next `\n` of `p` at or after `k`, or its end.
    private func lineEnd(_ k: Int) -> Int {
        var e = k
        while e < p.count && at(e) != ch("\n") { e += 1 }
        return e
    }

    // MARK: Problems

    private func problem(_ s: Int, _ e: Int, _ message: String) {
        if s >= p.count {
            let v = ctx.virtualNewline
            ctx.problem(.unexpectedToken, message, v, v)
            return
        }
        ctx.problem(.unexpectedToken, message, pos(s), endAt(s, e))
    }

    /// `MF1004` for the character at `k`, which no rule of Mermaid's sankey lexer reads: Jison's empty
    /// text token, given again, fails the parse there. An entity code Mermaid encoded is named as written.
    private func unrecognized(_ k: Int) {
        let ts = pm(k)
        let s = enc.start(ts)
        let encoded = ts >= 0 && ts < enc.text.count ? enc.text[ts] : 0
        if encoded == 0xFB02 && s < ctx.text.count && ctx.char(s) == ch("#") {
            // The placeholder of `#name;`: back to the source's entity code.
            var e = s
            while e < ctx.text.count && ctx.char(e) != ch(";") { e += 1 }
            let stop = min(e + 1, ctx.text.count)
            let code = ctx.text.checkedSlice(s, stop, fault: &ctx.fault)
            ctx.problem(
                .unrecognizedText,
                "Unrecognized text '\(ctx.quote(code))': Mermaid encodes an entity code as characters a Sankey field cannot hold",
                s, stop
            )
            return
        }
        let c = at(k)
        let e = c >= 0xD800 && c <= 0xDBFF && k + 1 < p.count && at(k + 1) >= 0xDC00 && at(k + 1) <= 0xDFFF ? k + 2 : k + 1
        let shown: String
        if c == ch("\t") {
            shown = "a tab"
        } else if c < 0x20 || c == 0x7F {
            shown = "U+" + SankeyParser.hex4(Int(c))
        } else {
            shown = "'" + utf16String(slice(k, e)) + "'"
        }
        ctx.problem(.unrecognizedText, "Unrecognized text \(shown): a Sankey field holds printable ASCII only", s, endAt(k, e))
    }

    private static func hex4(_ v: Int) -> String {
        let digits = Array("0123456789ABCDEF")
        var out = ""
        for shift in [12, 8, 4, 0] { out.append(digits[(v >> shift) & 15]) }
        return out
    }

    /// What the lexer would read at `k`, for messages.
    private func describe(_ k: Int) -> String {
        if k >= p.count { return "the end of the input" }
        switch at(k) {
        case ch("\n"): return "a line break"
        case ch(","): return "','"
        case ch("\""): return "'\"'"
        default: return "'" + ctx.quote(slice(k, tokenEnd(k))) + "'"
        }
    }

    /// The end of the token at `k`: one character for a separator or quote, else the run of TEXTDATA.
    private func tokenEnd(_ k: Int) -> Int {
        if k >= p.count { return k }
        let c = at(k)
        if c == ch("\n") || c == ch(",") || c == ch("\"") || !SankeyParser.textData(c) { return k + 1 }
        var e = k
        while e < p.count && SankeyParser.textData(at(e)) { e += 1 }
        return e
    }

    /// `word` at `k` of `p`, ASCII letters in either case (Jison's `case-insensitive`).
    private func asciiAt(_ k: Int, _ word: String) -> Bool {
        let w = Array(word.utf16)
        if k + w.count > p.count { return false }
        for i in 0..<w.count {
            var c = at(k + i)
            if c >= ch("A") && c <= ch("Z") { c += 32 }
            if c != w[i] { return false }
        }
        return true
    }

    /// RFC 4180's TEXTDATA as the grammar writes it: printable ASCII but `"` and `,`.
    static func textData(_ c: UInt16) -> Bool { c >= 0x20 && c <= 0x7E && c != ch("\"") && c != ch(",") }
}

/// The `sankey:` settings (`SankeySettings`), as the frontmatter's `config:` and directives give them,
/// a later one over an earlier one (`nodeColors` merged key by key, as Mermaid's deep merge does). A value
/// of the wrong kind, or one merfolk cannot draw with, is `MF2008` and keeps the default.
final class SankeyConfigSection: ConfigSection {
    override var key: String { "sankey" }
    override var directiveConfigKey: String { "sankey" }

    private var width = 600.0
    private var height = 400.0
    private var nodeWidth = 10.0
    private var nodePadding = 12.0
    private var alignment = SankeyAlignment.justify
    private var showValues = true
    private var prefix = ""
    private var suffix = ""
    private var labelStyle = SankeyLabelStyle.legacy
    private var linkColor = "gradient"
    private var colorIds: [String] = []
    private var colorValues: [String] = []

    private static let maxExtent = 10000.0
    private static let maxGap = 1000.0

    override func clear() {
        width = 600.0
        height = 400.0
        nodeWidth = 10.0
        nodePadding = 12.0
        alignment = .justify
        showValues = true
        prefix = ""
        suffix = ""
        labelStyle = .legacy
        linkColor = "gradient"
        colorIds.removeAll()
        colorValues.removeAll()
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
                case "width": width = 600.0
                case "height": height = 400.0
                case "nodeWidth": nodeWidth = 10.0
                case "nodePadding": nodePadding = 12.0
                case "nodeAlignment": alignment = .justify
                case "showValues": showValues = true
                case "prefix": prefix = ""
                case "suffix": suffix = ""
                case "labelStyle": labelStyle = .legacy
                case "linkColor": linkColor = "gradient"
                case "nodeColors":
                    colorIds.removeAll()
                    colorValues.removeAll()
                default: break
                }
                continue
            }
            let text = utf16String(v.text)
            switch key {
            case "width", "height":
                if let d = number(v), d >= 1.0 && d <= SankeyConfigSection.maxExtent {
                    if key == "width" { width = d } else { height = d }
                } else {
                    reader.ignoredValue("sankey.\(key)", "merfolk draws a chart from 1 to 10,000 points", ks, ke)
                }
            case "nodeWidth", "nodePadding":
                if let d = number(v), d >= 0.0 && d <= SankeyConfigSection.maxGap {
                    if key == "nodeWidth" { nodeWidth = d } else { nodePadding = d }
                } else {
                    reader.ignoredValue("sankey.\(key)", "merfolk takes a number from 0 to 1,000", ks, ke)
                }
            case "nodeAlignment":
                if v.kind == ConfigValue.string, let a = SankeyAlignment(rawValue: text) {
                    alignment = a
                } else {
                    reader.ignoredValue("sankey.\(key)", "it is not justify, left, right or center", ks, ke)
                }
            case "labelStyle":
                if v.kind == ConfigValue.string, let s = SankeyLabelStyle(rawValue: text) {
                    labelStyle = s
                } else {
                    reader.ignoredValue("sankey.\(key)", "it is not legacy or outlined", ks, ke)
                }
            case "showValues":
                if v.kind == ConfigValue.bool { showValues = text == "true" } else { reader.ignoredValue("sankey.\(key)", "it is not true or false", ks, ke) }
            case "prefix", "suffix":
                if v.kind != ConfigValue.string {
                    reader.ignoredValue("sankey.\(key)", "it is not text", ks, ke)
                } else if key == "prefix" {
                    prefix = text
                } else {
                    suffix = text
                }
            case "linkColor":
                // Mermaid hands any other text to SVG as the links' stroke: one SVG cannot paint
                // leaves them unstroked, and merfolk keeps it to draw them so.
                if v.kind != ConfigValue.string {
                    reader.ignoredValue("sankey.\(key)", "it is not gradient, source, target or a colour", ks, ke)
                } else {
                    if text != "gradient" && text != "source" && text != "target" && ThemeColor.parseOverride(text) == nil {
                        reader.ignoredValue("sankey.\(key)", "it is not gradient, source, target or a colour, so the links have no stroke, as in Mermaid", ks, ke)
                    }
                    linkColor = text
                }
            case "nodeColors":
                if v.kind != ConfigValue.map {
                    reader.ignoredValue("sankey.\(key)", "it is not a map of node names to colours", ks, ke)
                } else {
                    for j in 0..<v.keys.count where j < v.values.count {
                        let c = v.values[j]
                        if c.kind == ConfigValue.null { continue }
                        let id = utf16String(v.keys[j])
                        let colour = utf16String(c.text)
                        if c.kind != ConfigValue.string {
                            reader.ignoredValue("sankey.nodeColors." + id, "it is not a colour", v.keyStarts.checkedValue(j), v.keyEnds.checkedValue(j))
                            continue
                        }
                        // Text SVG cannot paint is kept, as Mermaid keeps it: the node takes no
                        // palette slot and is drawn in the colour SVG falls back to.
                        if ThemeColor.parseOverride(colour) == nil {
                            reader.ignoredValue(
                                "sankey.nodeColors." + id, "it is not a colour, so the node is drawn in the text colour, as in Mermaid",
                                v.keyStarts.checkedValue(j), v.keyEnds.checkedValue(j)
                            )
                        }
                        let units = Array(id.utf16)
                        if let at = colorIds.firstIndex(where: { Array($0.utf16) == units }) {
                            colorValues[at] = colour
                        } else {
                            colorIds.append(id)
                            colorValues.append(colour)
                        }
                    }
                }
            case "useMaxWidth":
                reader.ignoredValue("sankey.\(key)", "the views fit the diagram to their width", ks, ke)
            default:
                reader.ignored("sankey.\(key)", ks, ke)
            }
        }
    }

    /// A YAML or JSON number as JavaScript holds it, or nil for another kind or one that is not finite.
    private func number(_ v: ConfigValue) -> Double? {
        if v.kind != ConfigValue.number { return nil }
        guard let d = Double(utf16String(v.text)) else { return nil }
        return d.isNaN || d.isInfinite ? nil : d
    }

    func settings() -> SankeySettings {
        var colors: [SankeyNodeColor] = []
        for k in colorIds.indices where k < colorValues.count { colors.append(SankeyNodeColor(colorIds[k], colorValues[k])) }
        let s = SankeySettings(
            width: width, height: height, nodeWidth: nodeWidth, nodePadding: nodePadding, alignment: alignment, showValues: showValues,
            prefix: prefix, suffix: suffix, labelStyle: labelStyle, linkColor: linkColor, nodeColors: colors
        )
        return s == SankeySettings.standard ? SankeySettings.standard : s
    }
}
