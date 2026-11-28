// Shape data (`A@{ shape: cyl, label: "…" }`): the YAML subset merfolk reads, and what Mermaid 12.2.0's
// FlowDB.addVertex does with it. Internal. Port changes line by line to ShapeData.kt.
//
// Mermaid joins the block's text (flow.jison: a `"…"` string has each line break and the white space
// after it turned into `<br/>`) and loads it with js-yaml's JSON schema: `{` + newline + text +
// newline + `}` when the text has no line break, a block mapping (the text and a newline) when it has.
// merfolk reads the part of YAML that shape data uses: a flow mapping or a block mapping of plain,
// single-quoted and double-quoted scalars, and literal and folded block scalars. Anything else, and
// anything this reader cannot be sure js-yaml reads the same way, is `Outcome.unsupported` (`MF2004`);
// what js-yaml surely rejects (a key given twice, a bad escape, a non-printable character) is
// `Outcome.invalid` (`MF1007`). No recursion: nested collections are not supported. Text is UTF-16
// code units throughout, as in Kotlin and JavaScript.

/// A scalar value as js-yaml's JSON schema reads it.
enum YamlScalar {
    case text([UInt16])
    /// A decimal number, and the plain scalar it was written as (`-?(0|[1-9][0-9]*)(\.[0-9]+)?`).
    case number(Double, [UInt16])
    case bool(Bool)
    case null
    /// A plain scalar js-yaml reads as a number in a form merfolk does not convert (hex, `.inf`, `1_000`).
    case otherNumber

    /// JavaScript truthiness.
    func truthy() -> Bool {
        switch self {
        case .text(let v): return !v.isEmpty
        case .number(let v, _): return v != 0.0 && !v.isNaN
        case .bool(let v): return v
        case .null: return false
        case .otherNumber: return true
        }
    }

    var isNull: Bool {
        if case .null = self { return true }
        return false
    }

    var textValue: [UInt16]? {
        if case .text(let v) = self { return v }
        return nil
    }
}

/// A mapping in key order; keys are compared by UTF-16 units.
struct YamlMapping {
    private(set) var keys: [[UInt16]] = []
    private var values: [[UInt16]: YamlScalar] = [:] // lookup only, never iterated

    func contains(_ key: [UInt16]) -> Bool { values[key] != nil }

    subscript(_ key: String) -> YamlScalar? { values[Array(key.utf16)] }

    mutating func set(_ key: [UInt16], _ value: YamlScalar) {
        if values[key] == nil { keys.append(key) }
        values[key] = value
    }
}

enum ShapeDataYaml {
    /// The mapping, keys in order, or why there is none.
    struct Outcome {
        let values: YamlMapping?
        let unsupported: String?
        let invalid: String?
    }

    private static func ok(_ values: YamlMapping) -> Outcome { Outcome(values: values, unsupported: nil, invalid: nil) }

    private static func unsupported(_ why: String) -> Outcome { Outcome(values: nil, unsupported: why, invalid: nil) }

    private static func invalid(_ why: String) -> Outcome { Outcome(values: nil, unsupported: nil, invalid: why) }

    /// Loads Mermaid's joined shape data text as `FlowDB.addVertex` does.
    static func load(_ metadata: [UInt16]) -> Outcome {
        for i in 0..<metadata.count {
            let u = metadata[i]
            if u == 0x0D { return unsupported("a carriage return") }
            if nonPrintable(metadata, i) { return invalid("it holds a character YAML does not allow") }
        }
        return metadata.contains(ch("\n")) ? block(metadata) : flow(metadata)
    }

    // js-yaml's PATTERN_NON_PRINTABLE.
    private static func nonPrintable(_ s: [UInt16], _ i: Int) -> Bool {
        let u = at(s, i)
        if u <= 0x08 || u == 0x0B || u == 0x0C || (u >= 0x0E && u <= 0x1F) || (u >= 0x7F && u <= 0x84) || (u >= 0x86 && u <= 0x9F) {
            return true
        }
        if u == 0xFFFE || u == 0xFFFF { return true }
        if u >= 0xD800 && u <= 0xDBFF { return !(i + 1 < s.count && at(s, i + 1) >= 0xDC00 && at(s, i + 1) <= 0xDFFF) }
        if u >= 0xDC00 && u <= 0xDFFF { return !(i > 0 && at(s, i - 1) >= 0xD800 && at(s, i - 1) <= 0xDBFF) }
        return false
    }

    /// `s[i]`, or 0 out of range.
    private static func at(_ s: [UInt16], _ i: Int) -> UInt16 { i >= 0 && i < s.count ? s[i] : 0 }

    private static func isBlank(_ c: UInt16) -> Bool { c == ch(" ") || c == ch("\t") }

    private static func isFlowIndicator(_ c: UInt16) -> Bool {
        c == ch(",") || c == ch("[") || c == ch("]") || c == ch("{") || c == ch("}")
    }

    // A plain key merfolk reads: a letter or `_`, then letters, digits, `_` and `-`. Other keys could
    // resolve to numbers or booleans, which js-yaml compares after resolving.
    private static func isKeyStart(_ c: UInt16) -> Bool {
        (c >= ch("a") && c <= ch("z")) || (c >= ch("A") && c <= ch("Z")) || c == ch("_")
    }

    private static func isKeyChar(_ c: UInt16) -> Bool { isKeyStart(c) || (c >= ch("0") && c <= ch("9")) || c == ch("-") }

    private static func isDigit(_ c: UInt16) -> Bool { c >= ch("0") && c <= ch("9") }

    // ---- The flow form: `{` newline text newline `}` ----

    private final class Cursor {
        let s: [UInt16]
        var i = 0

        init(_ s: [UInt16]) {
            self.s = s
        }

        var cur: UInt16 { at(s, i) }
    }

    /// Skips spaces, tabs, line breaks and comments (`#` at a line start or after white space).
    private static func skipFlowSpace(_ c: Cursor) {
        while c.i < c.s.count {
            let ch0 = c.cur
            if isBlank(ch0) || ch0 == ch("\n") {
                c.i += 1
                continue
            }
            if ch0 == ch("#") && (c.i == 0 || isBlank(at(c.s, c.i - 1)) || at(c.s, c.i - 1) == ch("\n")) {
                while c.i < c.s.count && c.cur != ch("\n") { c.i += 1 }
                continue
            }
            break
        }
    }

    private static func flow(_ metadata: [UInt16]) -> Outcome {
        let c = Cursor(Array("{\n".utf16) + metadata + Array("\n}".utf16))
        c.i = 1
        var values = YamlMapping()
        while true {
            skipFlowSpace(c)
            if c.i >= c.s.count { return unsupported("an unclosed mapping") }
            if c.cur == ch("}") {
                c.i += 1
                break
            }
            // The key.
            let key: [UInt16]
            let first = c.cur
            if first == ch("\"") || first == ch("'") {
                let q = quoted(c, false)
                if q.unsupported != nil || q.invalid != nil { return Outcome(values: nil, unsupported: q.unsupported, invalid: q.invalid) }
                guard let text = q.text else { return unsupported("a key") }
                key = text
            } else {
                if !isKeyStart(first) { return unsupported("a key that is not a name") }
                let start = c.i
                while c.i < c.s.count && isKeyChar(c.cur) { c.i += 1 }
                key = Array(c.s[start..<c.i])
            }
            while c.i < c.s.count && isBlank(c.cur) { c.i += 1 }
            if c.i >= c.s.count || c.cur != ch(":") { return unsupported("a key without a value") }
            c.i += 1
            // A plain key needs white space or a flow indicator after its `:`; a quoted one may not.
            if first != ch("\"") && first != ch("'") && c.i < c.s.count && !isBlank(c.cur) && c.cur != ch("\n")
                && !isFlowIndicator(c.cur)
            {
                return unsupported("a key without a value")
            }
            skipFlowSpace(c)
            if c.i >= c.s.count { return unsupported("an unclosed mapping") }
            let value: YamlScalar
            let v = c.cur
            if v == ch(",") || v == ch("}") {
                value = .null
            } else if v == ch("\"") || v == ch("'") {
                let q = quoted(c, false)
                if q.unsupported != nil || q.invalid != nil { return Outcome(values: nil, unsupported: q.unsupported, invalid: q.invalid) }
                guard let text = q.text else { return unsupported("a value") }
                value = .text(text)
            } else {
                guard let plain = flowPlain(c) else { return unsupported("a value that is not plain text or a string") }
                value = resolve(plain)
            }
            if values.contains(key) { return invalid("the key '\(utf16String(key))' is given twice") }
            values.set(key, value)
            skipFlowSpace(c)
            if c.i >= c.s.count { return unsupported("an unclosed mapping") }
            if c.cur == ch(",") {
                c.i += 1
                continue
            }
            if c.cur == ch("}") {
                c.i += 1
                break
            }
            return unsupported("text after a value")
        }
        skipFlowSpace(c)
        if c.i < c.s.count { return unsupported("text after the mapping") }
        return ok(values)
    }

    /// A plain scalar in flow context, on one line: up to `: `, a flow indicator, a comment or the line
    /// end, trailing white space trimmed. Nil when it starts with an indicator merfolk does not read.
    private static func flowPlain(_ c: Cursor) -> [UInt16]? {
        let s = c.s
        let first = c.cur
        if !plainStart(s, c.i, true) { return nil }
        let start = c.i
        var end = c.i
        if first == ch("-") || first == ch("?") || first == ch(":") { c.i += 1 }
        while c.i < s.count {
            let ch0 = c.cur
            if ch0 == ch("\n") || isFlowIndicator(ch0) { break }
            if ch0 == ch(":")
                && (c.i + 1 >= s.count || isBlank(at(s, c.i + 1)) || at(s, c.i + 1) == ch("\n") || isFlowIndicator(at(s, c.i + 1)))
            {
                break
            }
            if ch0 == ch("#") && c.i > start && isBlank(at(s, c.i - 1)) { break }
            c.i += 1
            if !isBlank(ch0) { end = c.i }
        }
        // A plain scalar may not go on to the next line here (merfolk does not fold them).
        if c.i < s.count && c.cur == ch("\n") {
            var j = c.i
            while j < s.count && (isBlank(at(s, j)) || at(s, j) == ch("\n")) { j += 1 }
            if j < s.count && at(s, j) != ch("}") && at(s, j) != ch(",") && at(s, j) != ch("#") { return nil }
        }
        if c.i < s.count && c.cur == ch(":") { return nil }
        return Array(s[start..<end])
    }

    /// Whether a plain scalar can start at `i`: not an indicator, or `-`, `?`, `:` before a safe character.
    private static func plainStart(_ s: [UInt16], _ i: Int, _ flow: Bool) -> Bool {
        let c0 = at(s, i)
        if c0 == ch("-") || c0 == ch("?") || c0 == ch(":") {
            if i + 1 >= s.count { return false }
            let next = at(s, i + 1)
            return !(isBlank(next) || next == ch("\n") || (flow && isFlowIndicator(next)))
        }
        for indicator in Array(",[]{}#&*!|>'\"%@`".utf16) where c0 == indicator { return false }
        return !(isBlank(c0) || c0 == ch("\n"))
    }

    private struct Quoted {
        let text: [UInt16]?
        let unsupported: String?
        let invalid: String?
    }

    /// A single- or double-quoted scalar starting at the cursor, which must close on the same line
    /// (`block` form) or before the end (`block` false, where there is only one line anyway).
    private static func quoted(_ c: Cursor, _ block: Bool) -> Quoted {
        let s = c.s
        let q = c.cur
        c.i += 1
        var out: [UInt16] = []
        while true {
            if c.i >= s.count || c.cur == ch("\n") {
                return Quoted(text: nil, unsupported: block ? "a string over more than one line" : "an unclosed string", invalid: nil)
            }
            let ch0 = c.cur
            if q == ch("'") {
                if ch0 == ch("'") {
                    if c.i + 1 < s.count && at(s, c.i + 1) == ch("'") {
                        out.append(ch("'"))
                        c.i += 2
                        continue
                    }
                    c.i += 1
                    return Quoted(text: withoutLoneSurrogates(out), unsupported: nil, invalid: nil)
                }
                out.append(ch0)
                c.i += 1
                continue
            }
            if ch0 == ch("\"") {
                c.i += 1
                return Quoted(text: withoutLoneSurrogates(out), unsupported: nil, invalid: nil)
            }
            if ch0 != ch("\\") {
                out.append(ch0)
                c.i += 1
                continue
            }
            // An escape (YAML 1.2, as js-yaml reads them).
            if c.i + 1 >= s.count || at(s, c.i + 1) == ch("\n") {
                return Quoted(text: nil, unsupported: "a line break escaped in a string", invalid: nil)
            }
            let e = at(s, c.i + 1)
            c.i += 2
            if let simple = simpleEscape(e) {
                out.append(simple)
                continue
            }
            let digits: Int
            if e == ch("x") {
                digits = 2
            } else if e == ch("u") {
                digits = 4
            } else if e == ch("U") {
                digits = 8
            } else {
                return Quoted(text: nil, unsupported: nil, invalid: "it has an unknown escape '\\\(utf16String([e]))' in a string")
            }
            var code: Int64 = 0
            for _ in 0..<digits {
                if c.i >= s.count { return Quoted(text: nil, unsupported: nil, invalid: "it has a bad escape in a string") }
                guard let h = hexValue(c.cur) else { return Quoted(text: nil, unsupported: nil, invalid: "it has a bad escape in a string") }
                // parity: h is a hex digit's value.
                code = code * 16 + Int64(h)
                c.i += 1
            }
            if code > 0x10FFFF { return Quoted(text: nil, unsupported: nil, invalid: "it has a bad escape in a string") }
            if code >= 0x10000 {
                let v = code - 0x10000
                out.append(UInt16(truncatingIfNeeded: 0xD800 + (v >> 10)))
                out.append(UInt16(truncatingIfNeeded: 0xDC00 + (v & 0x3FF)))
            } else {
                out.append(UInt16(truncatingIfNeeded: code))
            }
        }
    }

    private static func simpleEscape(_ e: UInt16) -> UInt16? {
        switch e {
        case ch("0"): return 0x00
        case ch("a"): return 0x07
        case ch("b"): return 0x08
        case ch("t"), ch("\t"): return 0x09
        case ch("n"): return 0x0A
        case ch("v"): return 0x0B
        case ch("f"): return 0x0C
        case ch("r"): return 0x0D
        case ch("e"): return 0x1B
        case ch(" "): return ch(" ")
        case ch("\""): return ch("\"")
        case ch("/"): return ch("/")
        case ch("\\"): return ch("\\")
        case ch("N"): return 0x85
        case ch("_"): return 0xA0
        case ch("L"): return 0x2028
        case ch("P"): return 0x2029
        default: return nil
        }
    }

    /// The decoded string with each surrogate that is not half of a pair replaced by U+FFFD. js-yaml
    /// keeps a lone surrogate that `\uD800` (or `\U0000DC00`) writes, but a Swift string cannot hold
    /// one, so both languages replace it as Swift's UTF-16 decoding does: one U+FFFD per lone unit.
    private static func withoutLoneSurrogates(_ units: [UInt16]) -> [UInt16] {
        var b = units
        var i = 0
        while i < b.count {
            let u = b[i]
            if u >= 0xD800 && u <= 0xDBFF && i + 1 < b.count && b[i + 1] >= 0xDC00 && b[i + 1] <= 0xDFFF {
                i += 2
                continue
            }
            if u >= 0xD800 && u <= 0xDFFF { b[i] = 0xFFFD }
            i += 1
        }
        return b
    }

    private static func hexValue(_ c: UInt16) -> Int? {
        if c >= ch("0") && c <= ch("9") { return Int(c - ch("0")) }
        if c >= ch("a") && c <= ch("f") { return Int(c - ch("a")) + 10 }
        if c >= ch("A") && c <= ch("F") { return Int(c - ch("A")) + 10 }
        return nil
    }

    /// A plain scalar as js-yaml's JSON schema resolves it: null, a boolean, a number, or text. Only
    /// the plain decimal number forms are converted; other forms js-yaml reads as numbers are
    /// `YamlScalar.otherNumber`.
    static func resolve(_ s: [UInt16]) -> YamlScalar {
        let str = utf16String(s)
        let ascii = s.allSatisfy { $0 < 0x80 }
        if ascii {
            switch str {
            case "", "~", "null", "Null", "NULL": return .null
            case "true", "True", "TRUE": return .bool(true)
            case "false", "False", "FALSE": return .bool(false)
            default: break
            }
        }
        if s.isEmpty { return .null }
        let c0 = at(s, 0)
        let numeric = c0 == ch("-") || c0 == ch("+") || c0 == ch(".") || isDigit(c0)
        if !numeric { return .text(s) }
        // `-?(0|[1-9][0-9]*)(\.[0-9]+)?`: converted.
        var i = 0
        if at(s, i) == ch("-") { i += 1 }
        let intStart = i
        while i < s.count && isDigit(at(s, i)) { i += 1 }
        let intDigits = i - intStart
        var simple = intDigits > 0 && !(intDigits > 1 && at(s, intStart) == ch("0"))
        if simple && i < s.count && at(s, i) == ch(".") {
            i += 1
            let fracStart = i
            while i < s.count && isDigit(at(s, i)) { i += 1 }
            if i == fracStart { simple = false }
        }
        if simple && i == s.count, let value = Double(str) { return .number(value, s) }
        // Anything else that js-yaml might read as a number is not converted; the rest is text.
        if mightBeNumber(s) { return .otherNumber }
        return .text(s)
    }

    // A superset of js-yaml's int and float forms: only sign, digits, `_`, `.`, `e`, `x`, `o`, `b`,
    // hex digits, and `.inf` / `.nan` spellings.
    private static func mightBeNumber(_ s: [UInt16]) -> Bool {
        var lower = s
        for k in 0..<lower.count where lower[k] >= ch("A") && lower[k] <= ch("Z") { lower[k] += 32 }
        let l = utf16String(lower)
        if l == ".inf" || l == "-.inf" || l == "+.inf" || l == ".nan" { return true }
        var digit = false
        for c0 in s {
            if isDigit(c0) {
                digit = true
                continue
            }
            let ok = c0 == ch("-") || c0 == ch("+") || c0 == ch("_") || c0 == ch(".") || c0 == ch("x") || c0 == ch("X")
                || c0 == ch("o") || c0 == ch("O") || (c0 >= ch("a") && c0 <= ch("f")) || (c0 >= ch("A") && c0 <= ch("F"))
            if !ok { return false }
        }
        return digit
    }

    // ---- The block form: the text and a newline ----

    private static func indentOf(_ line: [UInt16]) -> Int {
        var k = 0
        while k < line.count && line[k] == ch(" ") { k += 1 }
        return k
    }

    /// Spaces and tabs only, or a comment after them.
    private static func isEmptyLine(_ line: [UInt16]) -> Bool {
        var k = 0
        while k < line.count && isBlank(line[k]) { k += 1 }
        return k == line.count || line[k] == ch("#")
    }

    private static func lines(_ text: [UInt16]) -> [[UInt16]] {
        var out: [[UInt16]] = []
        var start = 0
        for k in 0..<text.count where text[k] == ch("\n") {
            out.append(Array(text[start..<k]))
            start = k + 1
        }
        out.append(Array(text[start..<text.count]))
        return out
    }

    /// The scalar a block (text with a line break) loads as when it holds no mapping but one scalar on
    /// one line: a plain scalar (resolved as js-yaml's JSON schema does) or a quoted string, with at most
    /// a comment after it; nil when it holds anything else (a mapping, more lines, what merfolk cannot
    /// read). js-yaml then returns that scalar as the document, not a mapping.
    static func scalarDocument(_ metadata: [UInt16]) -> YamlScalar? {
        if !metadata.contains(ch("\n")) { return nil }
        for i in 0..<metadata.count where metadata[i] == 0x0D || nonPrintable(metadata, i) { return nil }
        var only: [UInt16]?
        for line in lines(metadata) {
            if isEmptyLine(line) { continue }
            if only != nil { return nil }
            only = line
        }
        guard let line = only else { return nil }
        var start = 0
        while start < line.count && line[start] == ch(" ") { start += 1 }
        if start >= line.count || line[start] == ch("\t") { return nil }
        // `---` and `...` at the line start are document markers.
        if start == 0 && (MermaidSource.startsWith(line, "---", 0) || MermaidSource.startsWith(line, "...", 0)) { return nil }
        let c = Cursor(line)
        c.i = start
        if line[start] == ch("\"") || line[start] == ch("'") {
            let q = quoted(c, true)
            guard let text = q.text else { return nil }
            let after = c.i
            while c.i < line.count && isBlank(c.cur) { c.i += 1 }
            if c.i < line.count && (c.cur != ch("#") || c.i == after) { return nil }
            return .text(text)
        }
        if !plainStart(line, start, false) { return nil }
        var end = start
        while c.i < line.count {
            let ch0 = c.cur
            // `: ` (or a `:` ending the line) would make it a mapping.
            if ch0 == ch(":") && (c.i + 1 >= line.count || isBlank(at(line, c.i + 1))) { return nil }
            if ch0 == ch("#") && c.i > start && isBlank(at(line, c.i - 1)) { break }
            c.i += 1
            if !isBlank(ch0) { end = c.i }
        }
        return resolve(Array(line[start..<end]))
    }

    private static func block(_ metadata: [UInt16]) -> Outcome {
        let lines = lines(metadata + [ch("\n")])
        var values = YamlMapping()
        var indent = -1
        var i = 0
        while i < lines.count {
            let line = lines[i]
            if isEmptyLine(line) {
                i += 1
                continue
            }
            let ind = indentOf(line)
            if ind < line.count && line[ind] == ch("\t") { return unsupported("a tab in the indentation") }
            if indent < 0 { indent = ind }
            if ind != indent { return unsupported("an entry indented differently") }
            let c = Cursor(line)
            c.i = ind
            // The key.
            let key: [UInt16]
            let first = c.cur
            if first == ch("\"") || first == ch("'") {
                let q = quoted(c, true)
                if q.unsupported != nil || q.invalid != nil { return Outcome(values: nil, unsupported: q.unsupported, invalid: q.invalid) }
                guard let text = q.text else { return unsupported("a key") }
                key = text
            } else {
                if !isKeyStart(first) { return unsupported("a key that is not a name") }
                let start = c.i
                while c.i < line.count && isKeyChar(c.cur) { c.i += 1 }
                key = Array(line[start..<c.i])
            }
            while c.i < line.count && isBlank(c.cur) { c.i += 1 }
            if c.i >= line.count || c.cur != ch(":") { return unsupported("a key without a value") }
            c.i += 1
            if c.i < line.count && !isBlank(c.cur) { return unsupported("a key without a value") }
            while c.i < line.count && isBlank(c.cur) { c.i += 1 }
            var value: YamlScalar
            var next = i + 1
            if c.i >= line.count || c.cur == ch("#") {
                // No value on the line: null, unless more indented lines follow (a nested collection).
                var j = i + 1
                while j < lines.count && isEmptyLine(lines[j]) { j += 1 }
                if j < lines.count && indentOf(lines[j]) > indent { return unsupported("a nested collection") }
                value = .null
            } else {
                let v = c.cur
                if v == ch("|") || v == ch(">") {
                    let scalar = blockScalar(lines, i, c, indent)
                    if scalar.unsupported != nil || scalar.invalid != nil {
                        return Outcome(values: nil, unsupported: scalar.unsupported, invalid: scalar.invalid)
                    }
                    guard let text = scalar.text else { return unsupported("a block scalar") }
                    value = .text(text)
                    next = scalar.next
                } else if v == ch("\"") || v == ch("'") {
                    let q = quoted(c, true)
                    if q.unsupported != nil || q.invalid != nil { return Outcome(values: nil, unsupported: q.unsupported, invalid: q.invalid) }
                    guard let text = q.text else { return unsupported("a value") }
                    value = .text(text)
                    while c.i < line.count && isBlank(c.cur) { c.i += 1 }
                    if c.i < line.count && c.cur != ch("#") { return unsupported("text after a string") }
                } else {
                    if !plainStart(line, c.i, false) { return unsupported("a value that is not plain text or a string") }
                    let start = c.i
                    var end = c.i
                    while c.i < line.count {
                        let ch0 = c.cur
                        if ch0 == ch(":") && (c.i + 1 >= line.count || isBlank(at(line, c.i + 1))) { return unsupported("a nested mapping") }
                        if ch0 == ch("#") && c.i > start && isBlank(at(line, c.i - 1)) { break }
                        c.i += 1
                        if !isBlank(ch0) { end = c.i }
                    }
                    value = resolve(Array(line[start..<end]))
                }
                if next == i + 1 {
                    // A value may not go on to more indented lines (merfolk does not fold plain scalars).
                    var j = i + 1
                    while j < lines.count && isEmptyLine(lines[j]) { j += 1 }
                    if j < lines.count && indentOf(lines[j]) > indent { return unsupported("a value over more than one line") }
                }
            }
            if values.contains(key) { return invalid("the key '\(utf16String(key))' is given twice") }
            values.set(key, value)
            i = next
        }
        return ok(values)
    }

    private struct BlockScalar {
        let text: [UInt16]?
        let next: Int
        let unsupported: String?
        let invalid: String?
    }

    /// A literal (`|`) or folded (`>`) block scalar whose header is at the cursor on line `at`: its
    /// text after chomping, and the index of the first line after it.
    private static func blockScalar(_ lines: [[UInt16]], _ atLine: Int, _ c: Cursor, _ parent: Int) -> BlockScalar {
        let line = lines[atLine]
        let folded = c.cur == ch(">")
        c.i += 1
        var chomp = 0 // -1 strip, 0 clip, 1 keep
        var explicit = 0
        var k = 0
        while k < 2 && c.i < line.count {
            let ch0 = c.cur
            if (ch0 == ch("-") || ch0 == ch("+")) && chomp == 0 {
                chomp = ch0 == ch("-") ? -1 : 1
                c.i += 1
            } else if ch0 >= ch("1") && ch0 <= ch("9") && explicit == 0 {
                explicit = Int(ch0 - ch("0"))
                c.i += 1
            } else {
                break
            }
            k += 1
        }
        let header = c.i
        while c.i < line.count && isBlank(c.cur) { c.i += 1 }
        if c.i < line.count && (c.cur != ch("#") || c.i == header) {
            return BlockScalar(text: nil, next: atLine + 1, unsupported: "text after a block scalar indicator", invalid: nil)
        }
        // Its lines: up to the first line with content at or left of the parent's indent.
        var end = atLine + 1
        while end < lines.count {
            let l = lines[end]
            if !l.isEmpty && !isAllSpaces(l) && indentOf(l) <= parent { break }
            end += 1
        }
        var blockIndent = explicit > 0 ? parent + explicit : -1
        var content: [[UInt16]] = []
        var j = atLine + 1
        while j < end {
            let l = lines[j]
            j += 1
            if isAllSpaces(l) {
                if blockIndent >= 0 && l.count > blockIndent {
                    return BlockScalar(text: nil, next: end, unsupported: "white space at the end of a block scalar line", invalid: nil)
                }
                content.append([])
                continue
            }
            let ind = indentOf(l)
            if ind < l.count && l[ind] == ch("\t") && (blockIndent < 0 || ind < blockIndent) {
                return BlockScalar(text: nil, next: end, unsupported: "a tab in the indentation", invalid: nil)
            }
            if blockIndent < 0 {
                blockIndent = ind
                // Leading empty lines may not be longer than the first line's indent.
                for e in 0..<content.count where lines[atLine + 1 + e].count > blockIndent {
                    return BlockScalar(text: nil, next: end, unsupported: "white space at the end of a block scalar line", invalid: nil)
                }
            }
            if ind < blockIndent {
                return BlockScalar(text: nil, next: end, unsupported: "a block scalar line indented less than the first", invalid: nil)
            }
            let text = Array(l[blockIndent..<l.count])
            if folded && !text.isEmpty && isBlank(text[0]) {
                return BlockScalar(text: nil, next: end, unsupported: "a more indented line in a folded block scalar", invalid: nil)
            }
            content.append(text)
        }
        // Trailing empty lines.
        var last = content.count - 1
        while last >= 0 && content[last].isEmpty { last -= 1 }
        let trailing = content.count - 1 - last
        var sb: [UInt16] = []
        if folded {
            var pendingBreaks = 0
            var any = false
            var m = 0
            while m <= last {
                let t = content[m]
                if t.isEmpty {
                    pendingBreaks += 1
                } else {
                    if any && pendingBreaks == 0 {
                        sb.append(ch(" "))
                    } else {
                        for _ in 0..<pendingBreaks { sb.append(ch("\n")) }
                    }
                    sb.append(contentsOf: t)
                    any = true
                    pendingBreaks = 0
                }
                m += 1
            }
        } else {
            var m = 0
            while m <= last {
                if m > 0 { sb.append(ch("\n")) }
                sb.append(contentsOf: content[m])
                m += 1
            }
        }
        if last >= 0 {
            if chomp >= 0 { sb.append(ch("\n")) }
            if chomp > 0 { for _ in 0..<trailing { sb.append(ch("\n")) } }
        } else if chomp > 0 {
            for _ in 0..<trailing { sb.append(ch("\n")) }
        }
        return BlockScalar(text: sb, next: end, unsupported: nil, invalid: nil)
    }

    private static func isAllSpaces(_ l: [UInt16]) -> Bool {
        for c0 in l where c0 != ch(" ") { return false }
        return true
    }
}

/// What one shape data block sets on its node, after Mermaid's checks: each field nil when the block
/// does not set it (a missing or falsy value). `label` is kept as written; `markdown` is whether
/// Mermaid reads it as Markdown. `labelBlank` is true when the given label is missing or only white
/// space (Mermaid's `!doc.label?.trim()`), so an icon or image clears a label that is still the id.
struct ShapeFields {
    let shape: NodeShape?
    let label: [UInt16]?
    let markdown: Bool
    let labelBlank: Bool
    let icon: String?
    let image: String?
    let form: String?
    let pos: String?
    let constraint: String?
    let width: Double?
    let height: Double?
}

/// `ShapeData.read`'s answer: the fields, or a diagnostic code and message.
struct ShapeDataOutcome {
    let fields: ShapeFields?
    let code: DiagnosticCode?
    let message: String?
}

enum ShapeData {
    /// Reads a shape data block's joined text, for a node (`forCluster` false) or for a subgraph that is
    /// already closed (Mermaid keeps the data on the subgraph and checks nothing but the YAML).
    static func read(_ metadata: [UInt16], _ forCluster: Bool) -> ShapeDataOutcome {
        let loaded = ShapeDataYaml.load(metadata)
        if let invalid = loaded.invalid {
            return ShapeDataOutcome(fields: nil, code: .invalidShapeData, message: "Mermaid cannot read this shape data: \(invalid)")
        }
        guard let values = loaded.values else {
            return ShapeDataOutcome(
                fields: nil, code: .unsupportedSyntax, message: "Shape data with \(loaded.unsupported ?? "") is not supported yet")
        }
        if forCluster { return ShapeDataOutcome(fields: nil, code: nil, message: nil) }
        var shape: NodeShape?
        if let s = values["shape"], s.truthy() {
            guard let name = s.textValue else {
                return ShapeDataOutcome(fields: nil, code: .unknownShape, message: "No such shape: a shape name must be text")
            }
            var upper = false
            for c0 in name where (c0 >= ch("A") && c0 <= ch("Z")) || c0 == ch("_") { upper = true }
            if upper {
                return ShapeDataOutcome(
                    fields: nil, code: .unknownShape, message: "No such shape: \(utf16String(name)). Shape names should be lowercase.")
            }
            guard let found = NodeShape.forName(name) else {
                return ShapeDataOutcome(fields: nil, code: .unknownShape, message: "No such shape: \(utf16String(name)).")
            }
            shape = found
        }
        let label = text(values, "label")
        if label.unsupported { return unsupportedValue("label") }
        var markdown = false
        if label.value != nil {
            let t = values["labelType"]?.textValue.map { utf16String($0) } ?? ""
            markdown = !(t == "text" || t == "string")
        }
        let raw = values["label"]
        var labelBlank = raw == nil || raw?.isNull == true
        if let rawText = raw?.textValue, MermaidLexing.jsTrim(rawText).isEmpty { labelBlank = true }
        let icon = text(values, "icon")
        if icon.unsupported { return unsupportedValue("icon") }
        let form = text(values, "form")
        if form.unsupported { return unsupportedValue("form") }
        let pos = text(values, "pos")
        if pos.unsupported { return unsupportedValue("pos") }
        let image = text(values, "img")
        if image.unsupported { return unsupportedValue("img") }
        // With an icon or image Mermaid calls `doc.label?.trim()`, which throws for `false` or `0`.
        if icon.value != nil || image.value != nil, let r = raw, !r.isNull, r.textValue == nil {
            return unsupportedValue("label")
        }
        let constraint = text(values, "constraint")
        if constraint.unsupported { return unsupportedValue("constraint") }
        let width = number(values, "w")
        if width.unsupported { return unsupportedValue("w") }
        let height = number(values, "h")
        if height.unsupported { return unsupportedValue("h") }
        return ShapeDataOutcome(
            fields: ShapeFields(
                shape: shape, label: label.value, markdown: markdown, labelBlank: labelBlank,
                icon: icon.value.map { utf16String($0) }, image: image.value.map { utf16String($0) },
                form: form.value.map { utf16String($0) }, pos: pos.value.map { utf16String($0) },
                constraint: constraint.value.map { utf16String($0) }, width: width.value, height: height.value),
            code: nil, message: nil)
    }

    private static func unsupportedValue(_ key: String) -> ShapeDataOutcome {
        ShapeDataOutcome(fields: nil, code: .unsupportedSyntax, message: "Shape data with a '\(key)' that merfolk cannot read is not supported yet")
    }

    private struct TextField {
        let value: [UInt16]?
        let unsupported: Bool
    }

    private struct NumberField {
        let value: Double?
        let unsupported: Bool
    }

    // A field Mermaid uses when truthy: text here (a number or `true` would reach Mermaid's code as one).
    private static func text(_ values: YamlMapping, _ key: String) -> TextField {
        guard let v = values[key] else { return TextField(value: nil, unsupported: false) }
        if !v.truthy() { return TextField(value: nil, unsupported: false) }
        if let t = v.textValue { return TextField(value: t, unsupported: false) }
        return TextField(value: nil, unsupported: true)
    }

    // `w` and `h`: Mermaid's `Number(doc.w)` when truthy. A plain number, or text that is one. A
    // number too large for a double (Infinity to Mermaid, `null` in its recorded database) is left
    // unset, so the model only holds finite sizes.
    private static func number(_ values: YamlMapping, _ key: String) -> NumberField {
        guard let v = values[key] else { return NumberField(value: nil, unsupported: false) }
        if !v.truthy() { return NumberField(value: nil, unsupported: false) }
        if case .number(let n, _) = v { return NumberField(value: n.isFinite ? n : nil, unsupported: false) }
        if let t = v.textValue, case .number(let n, _) = ShapeDataYaml.resolve(t), n != 0.0 {
            return NumberField(value: n.isFinite ? n : nil, unsupported: false)
        }
        return NumberField(value: nil, unsupported: true)
    }
}
