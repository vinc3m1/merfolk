// Validation's JSON and plain-text forms (docs/design/2026-11-29-validation.md, "The JSON form" and "The
// plain-text form"): internal. Both are byte-identical in Kotlin and Swift, which the corpus checks
// (conformance/fixtures/validate/). No JSON library: the core depends on the standard library only.
// Port changes line by line to ValidationForms.kt.
//
// Both forms are built as UTF-16 code units, as Kotlin's StringBuilder holds them.

enum ValidationForms {
    /// Where each code's row is: conformance/diagnostics.md on GitHub, with an anchor per code (`#mf1003`).
    static let codeDocs = "https://github.com/vinc3m1/merfolk/blob/main/conformance/diagnostics.md#"

    /// The longest source line the text form shows whole, in UTF-16 units; a longer one is a window this long.
    static let window = 120

    /// How much of a long line the window shows before the range's start.
    static let windowBefore = 40

    /// ``Validation/toJson()``: one line, no white space, keys in a fixed order. Each diagnostic is a
    /// Language Server Protocol `Diagnostic`, with merfolk's own positions, the phase and the hint in `data`.
    static func json(_ v: Validation) -> String {
        var out: [UInt16] = []
        put("{\"verdict\":", &out)
        quote(verdictName(v.verdict), &out)
        put(",\"mermaidAccepts\":", &out)
        put(v.mermaidAccepts ? "true" : "false", &out)
        put(",\"diagramType\":", &out)
        if let type = v.mermaidDiagramType { quote(type, &out) } else { put("null", &out) }
        put(",\"mermaidVersion\":", &out)
        quote(Merfolk.mermaidVersion, &out)
        put(",\"workUsed\":", &out)
        put(String(v.workUsed), &out)
        put(",\"diagnostics\":[", &out)
        var first = true
        for d in v.diagnostics {
            if !first { put(",", &out) }
            first = false
            let r = d.range
            put("{\"range\":{\"start\":{\"line\":\(r.startLine - 1),\"character\":\(r.startColumn - 1)", &out)
            put("},\"end\":{\"line\":\(r.endLine - 1),\"character\":\(r.endColumn - 1)}}", &out)
            put(",\"severity\":\(severityNumber(d.severity))", &out)
            put(",\"code\":", &out)
            quote(d.code.code, &out)
            put(",\"codeDescription\":{\"href\":", &out)
            quote(codeDocs + anchor(d.code.code), &out)
            put("},\"source\":\"merfolk\",\"message\":", &out)
            quote(d.message, &out)
            put(",\"data\":{\"phase\":", &out)
            quote(phaseName(d.phase), &out)
            put(",\"hint\":", &out)
            if let hint = d.hint { quote(hint, &out) } else { put("null", &out) }
            put(",\"line\":\(r.startLine),\"column\":\(r.startColumn)", &out)
            put(",\"endLine\":\(r.endLine),\"endColumn\":\(r.endColumn)", &out)
            put(",\"offset\":\(r.start),\"endOffset\":\(r.end)}}", &out)
        }
        put("]}", &out)
        return utf16String(out)
    }

    /// ``Validation/toPromptText()``: the verdict, then for each diagnostic its severity, code, phase,
    /// place and message, the source line with a caret under the range, and the hint. Ends with a line
    /// break.
    static func promptText(_ v: Validation) -> String {
        var out: [UInt16] = []
        put(verdictLine(v), &out)
        put("\n", &out)
        let source = Array(v.source.utf16)
        for d in v.diagnostics {
            put("\n", &out)
            put("\(severityName(d.severity)) \(d.code.code) (\(phaseName(d.phase))", &out)
            put(") at line \(d.range.startLine), column \(d.range.startColumn): ", &out)
            put(d.message, &out)
            put("\n", &out)
            excerpt(source, d.range, &out)
            if let hint = d.hint {
                put("  hint: ", &out)
                put(hint, &out)
                put("\n", &out)
            }
        }
        return utf16String(out)
    }

    /// `fails: the phone draws nothing; Mermaid 12.2.0 rejects it (flowchart-v2)`. A drawing with
    /// warnings names what the list holds: the warnings, the errors, or the errors and warnings below.
    /// Mermaid's verdict only where merfolk knows it: for a type merfolk does not read, syntax it does
    /// not support, a limit or an internal error the line says it cannot tell.
    private static func verdictLine(_ v: Validation) -> String {
        let phone: String
        switch v.verdict {
        case .draws: phone = "draws: the phone draws it"
        case .drawsWithWarnings: phone = "draws with warnings: the phone draws it, with the " + listed(v) + " below"
        case .fails: phone = "fails: the phone draws nothing"
        }
        let version = "Mermaid " + Merfolk.mermaidVersion
        let mermaid: String
        switch v.mermaidCheck {
        case .accepts: mermaid = "\(version) accepts it"
        case .rejects: mermaid = "\(version) rejects it"
        case .typeNotRead: mermaid = "merfolk does not read this type, which \(version) draws, so it cannot say whether Mermaid accepts it"
        case .partNotRead: mermaid = "merfolk does not read part of it yet, so it cannot say whether \(version) accepts it"
        case .pastLimits: mermaid = "it is past merfolk's limits, so merfolk cannot say whether \(version) accepts it"
        case .internalError: mermaid = "merfolk failed with an internal error, so it cannot say whether \(version) accepts it"
        }
        let known = v.mermaidCheck == .accepts || v.mermaidCheck == .rejects
        let type = v.mermaidDiagramType ?? (known ? "no diagram type detected" : "diagram type not read")
        return "\(phone); \(mermaid) (\(type))"
    }

    /// `errors and warnings`, `errors` or `warnings`: what `v`'s diagnostics are, information aside.
    private static func listed(_ v: Validation) -> String {
        var errors = false
        var warnings = false
        for d in v.diagnostics {
            if d.severity == .error { errors = true }
            if d.severity == .warning { warnings = true }
        }
        return errors && warnings ? "errors and warnings" : errors ? "errors" : "warnings"
    }

    /// The source line `range` starts on, numbered, and a caret line under the range: one `^` per UTF-16
    /// unit to the range's end or its line's, at least one, with the line's tabs copied so it lines up. A
    /// line longer than `window` is shown as a window around the range's start, `…` where it is cut. None
    /// for a range over `0..0`.
    private static func excerpt(_ source: [UInt16], _ range: SourceRange, _ out: inout [UInt16]) {
        if range.start == 0 && range.end == 0 { return }
        let column = range.startColumn - 1
        var lineStart = range.start - column
        if lineStart < 0 { lineStart = 0 }
        if lineStart > source.count { lineStart = source.count }
        // From the range's start (the line has no break before it) and no further than the window can
        // reach: a longer line shows the same window and `…`.
        var lineEnd = lineStart + column < source.count ? lineStart + column : source.count
        let cap = column + window + 1 < source.count - lineStart ? lineStart + column + window + 1 : source.count
        while lineEnd < cap && source[lineEnd] != 0x0A && source[lineEnd] != 0x0D { lineEnd += 1 }
        let length = lineEnd - lineStart
        let caretStart = column < length ? column : length
        let carets = range.endLine == range.startLine ? range.endColumn - range.startColumn : length - caretStart
        var caretEnd = caretStart + (carets > 1 ? carets : 1)
        var from = 0
        var to = length
        if length > window {
            from = caretStart - windowBefore
            if from < 0 { from = 0 }
            to = from + window
            if to > length {
                to = length
                from = to - window
            }
            // Never half of a surrogate pair at either cut.
            if from > 0 && isLow(source, lineStart + from) && isHigh(source, lineStart + from - 1) { from += 1 }
            if to < length && isLow(source, lineStart + to) && isHigh(source, lineStart + to - 1) { to -= 1 }
        }
        if caretEnd > to && to > caretStart { caretEnd = to }
        let number = String(range.startLine)
        put("  \(number) | ", &out)
        if from > 0 { put("…", &out) }
        out.append(contentsOf: source[(lineStart + from)..<(lineStart + to)])
        if to < length { put("…", &out) }
        put("\n", &out)
        put("  ", &out)
        for _ in 0..<number.utf16.count { put(" ", &out) }
        put(" | ", &out)
        if from > 0 { put(" ", &out) }
        var i = from
        while i < caretStart {
            out.append(source[lineStart + i] == 0x09 ? 0x09 : 0x20)
            i += 1
        }
        i = caretStart
        while i < caretEnd {
            out.append(0x5E)
            i += 1
        }
        put("\n", &out)
    }

    private static func isHigh(_ s: [UInt16], _ i: Int) -> Bool { i >= 0 && i < s.count && UTF16.isLeadSurrogate(s[i]) }

    private static func isLow(_ s: [UInt16], _ i: Int) -> Bool { i >= 0 && i < s.count && UTF16.isTrailSurrogate(s[i]) }

    private static func verdictName(_ v: Verdict) -> String {
        switch v {
        case .draws: "draws"
        case .drawsWithWarnings: "drawsWithWarnings"
        case .fails: "fails"
        }
    }

    private static func phaseName(_ p: DiagnosticPhase) -> String {
        switch p {
        case .parse: "parse"
        case .layout: "layout"
        case .limit: "limit"
        }
    }

    private static func severityName(_ s: Severity) -> String {
        switch s {
        case .error: "error"
        case .warning: "warning"
        case .info: "info"
        }
    }

    /// The protocol's `DiagnosticSeverity`: 1 error, 2 warning, 3 information (4, a hint, is not used).
    private static func severityNumber(_ s: Severity) -> Int {
        switch s {
        case .error: 1
        case .warning: 2
        case .info: 3
        }
    }

    /// `MF1003` as its anchor in conformance/diagnostics.md, `mf1003`.
    private static func anchor(_ code: String) -> String {
        var out: [UInt16] = []
        for c in code.utf16 { out.append(c >= 0x41 && c <= 0x5A ? c + 32 : c) }
        return utf16String(out)
    }

    private static let hex = Array("0123456789abcdef".utf16)

    private static func put(_ s: String, _ out: inout [UInt16]) { out.append(contentsOf: s.utf16) }

    /// `s` as a JSON string, appended to `out`: `"` and `\` escaped, `\b \f \n \r \t`, any other unit
    /// below U+0020 and U+2028, U+2029 as `\u` and four lower-case hex digits, everything else as it is;
    /// a lone surrogate (which a Swift string cannot hold; Kotlin's can) as U+FFFD.
    static func quote(_ s: String, _ out: inout [UInt16]) {
        out.append(0x22)
        let u = Array(s.utf16)
        var i = 0
        while i < u.count {
            let c = u[i]
            switch c {
            case 0x22: put("\\\"", &out)
            case 0x5C: put("\\\\", &out)
            case 0x08: put("\\b", &out)
            case 0x0C: put("\\f", &out)
            case 0x0A: put("\\n", &out)
            case 0x0D: put("\\r", &out)
            case 0x09: put("\\t", &out)
            default:
                if c < 0x20 || c == 0x2028 || c == 0x2029 {
                    put("\\u", &out)
                    let n = Int(c)
                    out.append(hex[(n >> 12) & 15])
                    out.append(hex[(n >> 8) & 15])
                    out.append(hex[(n >> 4) & 15])
                    out.append(hex[n & 15])
                } else if UTF16.isLeadSurrogate(c) && i + 1 < u.count && UTF16.isTrailSurrogate(u[i + 1]) {
                    out.append(c)
                    out.append(u[i + 1])
                    i += 1
                } else if UTF16.isLeadSurrogate(c) || UTF16.isTrailSurrogate(c) {
                    out.append(0xFFFD)
                } else {
                    out.append(c)
                }
            }
            i += 1
        }
        out.append(0x22)
    }
}
