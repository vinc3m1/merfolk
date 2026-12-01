// The quadrant chart parser: internal. Port changes line by line to QuadrantParser.kt.
//
// After Mermaid 12.2.0's quadrant.jison grammar and quadrantDb.ts (with utils.ts's style checks),
// MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist, ported from obsidianmd/pele@3a2f075's hand-written
// parser (src/diagrams/quadrant/parser.ts and db.ts, MIT, Copyright (c) 2026 kepano). See
// THIRD_PARTY_NOTICES.md. merfolk's changes: merfolk's diagnostics, statement spans, limits and
// lenient mode, and each statement applied to the database only once it has parsed.
//
// Grammar quirks kept, because Mermaid has them:
// - Every statement ends with a line break, `;` or the end; the header line may hold one too
//   (`quadrantChart title T`).
// - `classDef` takes exactly one white space character on each side of its name, and a name of
//   letters, digits, `-`, `,`, `:`, `&`, `#` and `*` (no `_`, which is another token).
// - A text is the tokens a label may hold, joined: `x-axis`, `-->`, `quadrant-1`, `title` or
//   `classDef` inside one is a keyword, so the statement fails.
// - `x-axis Low -->` with nothing after the arrow gives the left label ` ⟶ ` at its end (trimmed away
//   to ` ⟶`).
// - A coordinate is `1`, `0`, or `0`, any character and digits, read with `Number()`: `0.5`, but
//   `0x5` is 5 and `0,5` NaN.

final class QuadrantParser {
    private let ctx: ParseContext
    private let enc: ClassEntityText
    private let t: [UInt16]
    private var tokens = QuadrantTokens(types: [], starts: [], ends: [], endState: QuadrantLexer.initial)

    private var title: String?
    private var accTitle: String?
    private var accDescr: String?
    private var quadrants = ["", "", "", ""]
    private var xAxisLeft = ""
    private var xAxisRight = ""
    private var yAxisBottom = ""
    private var yAxisTop = ""
    private var points: [QuadrantPoint] = []
    private var classNames: [String] = []
    private var classStyles: [QuadrantStyle] = []
    private var classIndex: [[UInt16]: Int] = [:] // lookup only, never iterated

    private let lastNewline: Int
    private let heldFrom: Int

    init(_ ctx: ParseContext) {
        self.ctx = ctx
        enc = ClassEntityText(ctx.text)
        t = enc.text
        var k = ctx.virtualNewline - 1
        while k >= 0 && ctx.char(k) != ch("\n") { k -= 1 }
        lastNewline = k
        heldFrom = ctx.holdFrom(QuadrantParser.heldStart(ctx.text, ctx.virtualNewline))
    }

    func parse() -> ParseResult {
        let reader = ctx.readConfig(QuadrantFamily.configSection())
        if ctx.stopped { return ctx.result(nil) }
        tokens = QuadrantLexer(t).tokenize()
        var i = 0
        // `start: eol start | SPACE start | QUADRANT document`
        while QuadrantTok.isEol(type(i)) || type(i) == QuadrantTok.space {
            if type(i) == QuadrantTok.eof { break }
            i += 1
        }
        if type(i) == QuadrantTok.quadrant {
            ctx.addStatement(start(i), end(i), .header, end(i) <= lastNewline && !(heldFrom >= 0 && end(i) > heldFrom))
            i += 1
        } else {
            problem(i, "Expected 'quadrantChart', found \(describe(i))")
            if ctx.stopped { return ctx.result(nil) }
            i = skip(i, i)
        }
        while !ctx.stopped {
            if !ctx.step(start(i)) { break }
            if type(i) == QuadrantTok.end { break }
            var first = i
            while type(first) == QuadrantTok.space { first += 1 }
            if QuadrantTok.isEol(type(first)) {
                // An empty statement: only the line break, `;` or the end.
                if type(first) == QuadrantTok.eof {
                    if type(first + 1) != QuadrantTok.end {
                        problem(first + 1, "Expected the end of the input, found \(describe(first + 1))")
                        break
                    }
                    break
                }
                i = first + 1
                continue
            }
            let after = statementAt(first)
            if after < 0 {
                if ctx.stopped { break }
                i = skip(first, -after - 1)
                continue
            }
            if !QuadrantTok.isEol(type(after)) {
                problem(after, "Expected a line break or ';' after the statement, found \(describe(after))")
                if ctx.stopped { break }
                i = skip(first, after)
                continue
            }
            i = type(after) == QuadrantTok.eof ? after : after + 1
        }
        if ctx.stopped && ctx.rejected { return ctx.result(nil) }
        var defs: [QuadrantClassDef] = []
        for k in classNames.indices { defs.append(QuadrantClassDef(classNames[k], classStyles[k])) }
        return ctx.result(
            .quadrant(
                QuadrantModel(
                    title, quadrants, xAxisLeft, xAxisRight, yAxisBottom, yAxisTop, points, defs, accTitle: accTitle, accDescr: accDescr,
                    frontmatterTitle: reader?.title, themeVariables: reader?.themeVariables() ?? []
                )
            )
        )
    }

    // MARK: Tokens

    private func type(_ i: Int) -> Int { i >= 0 && i < tokens.size ? tokens.types[i] : QuadrantTok.end }

    private func start(_ i: Int) -> Int { i >= 0 && i < tokens.size ? enc.start(tokens.starts[i]) : ctx.text.count }

    private func end(_ i: Int) -> Int { i >= 0 && i < tokens.size ? enc.end(tokens.starts[i], tokens.ends[i]) : ctx.text.count }

    /// Token `i`'s text as Mermaid's database sees it (placeholders and all).
    private func raw(_ i: Int) -> [UInt16] {
        if i < 0 || i >= tokens.size { return [] }
        let s = tokens.starts[i]
        let e = tokens.ends[i]
        return s <= e && e <= t.count ? Array(t[s..<e]) : []
    }

    private func decodedString(_ u: [UInt16]) -> String { utf16String(ClassEntityText.decode(u)) }

    private func describe(_ i: Int) -> String {
        switch type(i) {
        case QuadrantTok.newline: return "a line break"
        case QuadrantTok.eof, QuadrantTok.end: return "the end of the input"
        case QuadrantTok.error: return "'" + unrecognized(i) + "'"
        case QuadrantTok.str: return "'\"" + ctx.quote(ClassEntityText.decode(raw(i))) + "\"'"
        default:
            let r = spaced(type(i)) ? Array(MermaidLexing.jsTrim(utf16String(raw(i))).utf16) : raw(i)
            return "'" + ctx.quote(ClassEntityText.decode(r)) + "'"
        }
    }

    /// The keyword tokens whose rule takes the spaces around the word.
    private func spaced(_ ty: Int) -> Bool {
        ty == QuadrantTok.xAxis || ty == QuadrantTok.yAxis || ty == QuadrantTok.delimiter || ty == QuadrantTok.quadrant
            || (ty >= QuadrantTok.quadrant1 && ty <= QuadrantTok.quadrant4)
    }

    /// Token `i`'s range without the spaces a keyword token takes around its word (`x-axis`, `-->`).
    private func trimmedStart(_ i: Int) -> Int {
        var s = start(i)
        if !spaced(type(i)) { return s }
        let e = end(i)
        while s < e && ctx.char(s) == ch(" ") { s += 1 }
        return s
    }

    private func trimmedEnd(_ i: Int) -> Int {
        if !spaced(type(i)) { return end(i) }
        let s = trimmedStart(i)
        var e = end(i)
        while e > s && ctx.char(e - 1) == ch(" ") { e -= 1 }
        return e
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
        if ty == QuadrantTok.error {
            let s = start(i)
            ctx.problem(.unrecognizedText, "Unrecognized text '\(unrecognized(i))'", s, s + unrecognizedUnits(i).count)
            return
        }
        // A string, a Markdown string or a multi-line accessibility description the input ended in: the
        // lexer ran it to the end (and Jison gave one more empty value there).
        let k = ty == QuadrantTok.end && i > 0 ? i - 1 : i
        let tk = type(k)
        if tk == unclosed() && k < tokens.size && tokens.ends[k] >= t.count {
            var f = k
            while f > 0 && type(f - 1) == tk { f -= 1 }
            switch tk {
            case QuadrantTok.str: ctx.problem(.unterminated, "A quoted text is not closed with '\"'", openQuote(start(f)), ctx.virtualNewline)
            case QuadrantTok.mdStr: ctx.problem(.unterminated, "A Markdown text is not closed with '`\"'", openQuote(start(f)), ctx.virtualNewline)
            default: ctx.problem(.unterminated, "An accessibility description is not closed with '}'", accDescrKeyword(start(f)), ctx.virtualNewline)
            }
            return
        }
        if ty == QuadrantTok.end {
            ctx.problem(.unexpectedToken, message, ctx.virtualNewline, ctx.virtualNewline)
            return
        }
        ctx.problem(.unexpectedToken, message, trimmedStart(i), trimmedEnd(i))
    }

    /// The token of the string, Markdown string or multi-line description the input ended in
    /// (`QuadrantTokens.endState`), or -1: its value runs to the end of the input.
    private func unclosed() -> Int {
        switch tokens.endState {
        case QuadrantLexer.string: return QuadrantTok.str
        case QuadrantLexer.mdString: return QuadrantTok.mdStr
        case QuadrantLexer.accDescrMultiline: return QuadrantTok.accDescrMultilineValue
        default: return -1
        }
    }

    /// Where the `accDescr` keyword before a multi-line value at `valueStart` starts.
    private func accDescrKeyword(_ valueStart: Int) -> Int {
        var k = valueStart - 1
        while k >= 0 && ctx.char(k) != ch("{") { k -= 1 }
        k -= 1
        while k >= 0 && CharClasses.isJsSpace(ctx.char(k)) { k -= 1 }
        return max(0, k - 7)
    }

    /// The `"` (or `"` and a backtick) before a string's text starting at `s`.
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
        while !QuadrantTok.isEol(type(k)) && type(k) != QuadrantTok.end && type(k) != QuadrantTok.error { k += 1 }
        if type(k) == QuadrantTok.error {
            // The lexer stopped: nothing after it can be read.
            ctx.addStatement(start(first), ctx.virtualNewline, .skipped, false)
            return tokens.size
        }
        span(first, k, .skipped)
        return type(k) == QuadrantTok.newline || type(k) == QuadrantTok.semi ? k + 1 : k
    }

    /// A statement span from token `first` through its separator, token `eol`.
    private func span(_ first: Int, _ eol: Int, _ kind: StatementKind) {
        let s = start(first)
        let sep = start(eol)
        let inSource = (type(eol) == QuadrantTok.newline || type(eol) == QuadrantTok.semi) && sep < ctx.virtualNewline
        let e = inSource ? sep + 1 : max(s, min(sep, ctx.virtualNewline))
        let complete = inSource && !(heldFrom >= 0 && sep >= heldFrom)
        ctx.addStatement(s, max(s, e), kind, complete)
    }

    // MARK: Statements

    /// The statement at token `i`: the eol token after it, or `-(k + 1)` for the token `k` it failed at.
    private func statementAt(_ i: Int) -> Int {
        let ty = type(i)
        if ty == QuadrantTok.classDef {
            var k = i + 1
            if type(k) != QuadrantTok.space { return fail(k, "Expected one space after 'classDef', found \(describe(k))") }
            k += 1
            if !QuadrantTok.isId(type(k)) { return fail(k, "Expected a class name, found \(describe(k))") }
            var id: [UInt16] = []
            while QuadrantTok.isId(type(k)) {
                id += raw(k)
                k += 1
            }
            if type(k) != QuadrantTok.space { return fail(k, "Expected one space after the class name, found \(describe(k))") }
            k += 1
            var styles: [[UInt16]] = []
            k = self.styles(k, &styles)
            if k < 0 { return k }
            if !QuadrantTok.isEol(type(k)) { return k }
            guard let style = parseStyles(styles, i, k) else { return -(k + 1) }
            let name = decodedString(id)
            let u = Array(name.utf16)
            if let at = classIndex[u], at < classStyles.count {
                classStyles[at] = style
            } else {
                classIndex[u] = classNames.count
                classNames.append(name)
                classStyles.append(style)
            }
            span(i, k, .style)
            return k
        }
        if ty == QuadrantTok.xAxis || ty == QuadrantTok.yAxis {
            var from: [UInt16] = []
            var k = text(i + 1, &from)
            if k < 0 { return k }
            var to: [UInt16]?
            if type(k) == QuadrantTok.delimiter {
                k += 1
                if isText(type(k)) {
                    var label: [UInt16] = []
                    k = text(k, &label)
                    if k < 0 { return k }
                    to = label
                } else {
                    from += Array(" ⟶ ".utf16)
                }
            }
            if !QuadrantTok.isEol(type(k)) { return k }
            if ty == QuadrantTok.xAxis {
                xAxisLeft = clean(from)
                if let to { xAxisRight = clean(to) }
            } else {
                yAxisBottom = clean(from)
                if let to { yAxisTop = clean(to) }
            }
            span(i, k, .setting)
            return k
        }
        if ty >= QuadrantTok.quadrant1 && ty <= QuadrantTok.quadrant4 {
            var label: [UInt16] = []
            let k = text(i + 1, &label)
            if k < 0 { return k }
            if !QuadrantTok.isEol(type(k)) { return k }
            quadrants[ty - QuadrantTok.quadrant1] = clean(label)
            span(i, k, .setting)
            return k
        }
        if ty == QuadrantTok.title {
            // The lexer always follows `title` with its value.
            let k = i + 2
            if !QuadrantTok.isEol(type(k)) { return k }
            title = clean(raw(i + 1))
            span(i, k, .title)
            return k
        }
        if ty == QuadrantTok.accTitle || ty == QuadrantTok.accDescr {
            let k = i + 2
            if !QuadrantTok.isEol(type(k)) { return k }
            let value = clean(raw(i + 1))
            if ty == QuadrantTok.accTitle { accTitle = MermaidLexing.accTitle(value) } else { accDescr = MermaidLexing.accDescription(value) }
            span(i, k, .accessibility)
            return k
        }
        if ty == QuadrantTok.accDescrMultilineValue {
            if unclosed() == ty && i < tokens.size && tokens.ends[i] >= t.count { return fail(i, "An accessibility description is not closed with '}'") }
            let k = i + 1
            if !QuadrantTok.isEol(type(k)) { return k }
            accDescr = MermaidLexing.accDescription(clean(raw(i)))
            span(i, k, .accessibility)
            return k
        }
        if isText(ty) { return point(i) }
        if ty == QuadrantTok.quadrant { return fail(i, "'quadrantChart' may only start the diagram") }
        return fail(i, "Expected a point, an axis, a quadrant label, a title, 'classDef' or an accessibility statement, found \(describe(i))")
    }

    /// `text class_name? point_start point_x point_y stylesOpt?` at token `i`.
    private func point(_ i: Int) -> Int {
        var label: [UInt16] = []
        var k = text(i, &label)
        if k < 0 { return k }
        var className: [UInt16] = []
        if type(k) == QuadrantTok.className {
            className = raw(k)
            k += 1
        }
        if type(k) != QuadrantTok.pointStart {
            let what = className.isEmpty ? "':' and '[' after the point's label" : "':' and '[' after the class"
            return fail(k, "Expected \(what), found \(describe(k))")
        }
        k += 1
        if type(k) != QuadrantTok.pointX { return fail(k, "Expected an x coordinate (0 to 1), found \(describe(k))") }
        let x = JsNumber.parse(utf16String(raw(k)))
        k += 1
        if type(k) != QuadrantTok.pointY { return fail(k, "Expected ',' and a y coordinate (0 to 1), found \(describe(k))") }
        let y = JsNumber.parse(utf16String(raw(k)))
        k += 1
        var styles: [[UInt16]] = []
        if QuadrantTok.isStyle(type(k)) {
            k = self.styles(k, &styles)
            if k < 0 { return k }
        }
        if !QuadrantTok.isEol(type(k)) { return k }
        guard let style = parseStyles(styles, i, k) else { return -(k + 1) }
        if ctx.overLimit(points.count, ctx.limits.maxNodes, .tooManyNodes, "points", start(i), start(k)) { return -(k + 1) }
        let s = start(i)
        points.append(
            QuadrantPoint(
                "point:" + String(points.count), clean(label), decodedString(className), x, y, style,
                ctx.range(s, max(s, min(start(k), ctx.virtualNewline)))
            )
        )
        span(i, k, .declaration)
        return k
    }

    private func isText(_ ty: Int) -> Bool { ty == QuadrantTok.str || ty == QuadrantTok.mdStr || QuadrantTok.isWord(ty) }

    /// `text` at token `i` into `out` (Mermaid's joined token texts): the token after it, or a failure.
    private func text(_ i: Int, _ out: inout [UInt16]) -> Int {
        if !isText(type(i)) { return fail(i, "Expected a text, found \(describe(i))") }
        out += raw(i)
        var k = i + 1
        while QuadrantTok.isWord(type(k)) || type(k) == QuadrantTok.space || type(k) == QuadrantTok.minus {
            out += raw(k)
            k += 1
        }
        return k
    }

    /// `stylesOpt` at token `i` into `out`, each style trimmed: the token after it, or a failure.
    private func styles(_ i: Int, _ out: inout [[UInt16]]) -> Int {
        var k = i
        while true {
            if !QuadrantTok.isStyle(type(k)) { return fail(k, "Expected a style such as 'radius: 10', found \(describe(k))") }
            var s: [UInt16] = []
            while QuadrantTok.isStyle(type(k)) {
                s += raw(k)
                k += 1
            }
            out.append(Array(MermaidLexing.jsTrim(utf16String(s)).utf16))
            if type(k) != QuadrantTok.comma { return k }
            k += 1
        }
    }

    /// A text as the database keeps it: trimmed, with the entity placeholders turned back.
    private func clean(_ s: [UInt16]) -> String { ClassEntityText.decode(MermaidLexing.jsTrim(utf16String(s))) }

    /// Mermaid's parseStyles: each style `key: value`, with `radius` digits, `color` and
    /// `stroke-color` hex colours (`#` optional), `stroke-width` digits and `px`. Nil, after the
    /// problem, for a value it rejects or another key (Mermaid throws, so the parse fails).
    private func parseStyles(_ styles: [[UInt16]], _ first: Int, _ eol: Int) -> QuadrantStyle? {
        var radius: Double?
        var color: String?
        var strokeColor: String?
        var strokeWidth: String?
        for style in styles {
            let s = Array(MermaidLexing.jsTrim(utf16String(style)).utf16)
            let colon = s.firstIndex(of: ch(":")) ?? -1
            let key: [UInt16]
            let value: [UInt16]
            if colon < 0 {
                key = s
                value = Array("undefined".utf16)
            } else {
                key = trimEnd(Array(s[0..<colon]))
                let rest = trimStart(Array(s[(colon + 1)...]))
                let next = rest.firstIndex(of: ch(":")) ?? -1
                value = next < 0 ? rest : trimEnd(Array(rest[0..<next]))
            }
            let k = utf16String(key)
            var problem: String?
            switch key {
            case Array("radius".utf16): problem = digits(value, false) ? nil : invalid(k, value, "number")
            case Array("color".utf16), Array("stroke-color".utf16): problem = hexColor(value) ? nil : invalid(k, value, "hex code")
            case Array("stroke-width".utf16): problem = digits(value, true) ? nil : invalid(k, value, "number of pixels (eg. 10px)")
            default: problem = "style named \(decodedString(key)) is not supported."
            }
            if let problem {
                ctx.problem(QuadrantFamily.invalidPointStyle, problem, start(first), max(start(first), min(start(eol), ctx.virtualNewline)))
                return nil
            }
            switch key {
            case Array("radius".utf16): radius = JsNumber.parse(utf16String(value))
            case Array("color".utf16): color = utf16String(value)
            case Array("stroke-color".utf16): strokeColor = utf16String(value)
            default: strokeWidth = utf16String(value)
            }
        }
        return QuadrantStyle(radius, color, strokeColor, strokeWidth)
    }

    private func invalid(_ key: String, _ value: [UInt16], _ kind: String) -> String {
        "value for \(key) \(decodedString(value)) is invalid, please use a valid \(kind)"
    }

    private func trimEnd(_ s: [UInt16]) -> [UInt16] {
        var e = s.count
        while e > 0 && CharClasses.isJsSpace(s[e - 1]) { e -= 1 }
        return Array(s[0..<e])
    }

    private func trimStart(_ s: [UInt16]) -> [UInt16] {
        var a = 0
        while a < s.count && CharClasses.isJsSpace(s[a]) { a += 1 }
        return Array(s[a...])
    }

    /// `^\d+$`, or `^\d+px$` with `px`.
    private func digits(_ s: [UInt16], _ px: Bool) -> Bool {
        let end = px ? s.count - 2 : s.count
        if px && !(s.count >= 2 && s[s.count - 2] == ch("p") && s[s.count - 1] == ch("x")) { return false }
        if end <= 0 { return false }
        for k in 0..<end where !CharClasses.isDigit(s[k]) { return false }
        return true
    }

    /// `^#?([\dA-Fa-f]{6}|[\dA-Fa-f]{3})$`.
    private func hexColor(_ s: [UInt16]) -> Bool {
        let a = s.first == ch("#") ? 1 : 0
        let n = s.count - a
        if n != 6 && n != 3 { return false }
        for k in a..<s.count {
            let c = s[k]
            if !(CharClasses.isDigit(c) || (c >= ch("a") && c <= ch("f")) || (c >= ch("A") && c <= ch("F"))) { return false }
        }
        return true
    }

    private static let heldWords = ["acctitle", "accdescr"]

    /// Where `text` before `end` ends with something later text may still join across a line
    /// break: `accTitle` or `accDescr` and white space (perhaps with their `:` or `{`), a point's
    /// label and white space before the line break (`\s*:\s*\[` takes line breaks), or a `:`.
    /// -1 when not.
    static func heldStart(_ text: [UInt16], _ end: Int) -> Int {
        let limit = min(end, text.count)
        var q = limit - 1
        while q >= 0 && CharClasses.isJsSpace(text[q]) { q -= 1 }
        if q < 0 { return -1 }
        var r = q
        let punct = text[r] == ch(":") || text[r] == ch("{")
        if punct {
            r -= 1
            while r >= 0 && CharClasses.isJsSpace(text[r]) { r -= 1 }
        }
        if r >= 0 {
            for w in heldWords {
                let wu = Array(w.utf16)
                let s = r - wu.count + 1
                if s < 0 { continue }
                var ok = true
                for k in 0..<wu.count {
                    let c = text[s + k]
                    if c != wu[k] && !(c >= ch("A") && c <= ch("Z") && c + 32 == wu[k]) { ok = false }
                }
                if ok { return s }
            }
        }
        let trailing = q + 1 < limit && text[q + 1] != ch("\n") && CharClasses.isJsSpace(text[q + 1])
        if text[q] == ch(":") || trailing {
            var s = q
            while s > 0 && text[s - 1] != ch("\n") { s -= 1 }
            return s
        }
        return -1
    }
}
