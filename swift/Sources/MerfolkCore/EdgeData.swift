/// Edge data: the text of `e1@{ … }` when `e1` is an edge's id, read as Mermaid 12.2.0's
/// `FlowDB.addVertex` reads it. Mermaid joins the `@{ }` text into one string and loads it with
/// js-yaml (`JSON_SCHEMA`): as `{\n` + text + `\n}` (a flow mapping) when the text has no line break,
/// else as text + `\n` (a block mapping). Only `animate`, `animation` and `curve` matter for an edge.
///
/// This reads a small part of YAML, enough for edge data as Mermaid's docs and tests write it:
/// `key: value` entries, separated by commas on one line, or one per line with the same indentation;
/// keys like `animate`; values that are plain words (`true`, `fast`, `stepAfter`, `two words`), a
/// whole number of at most `maxDigits` digits, or a string in double quotes (no `\`) or single quotes (no `'`). Anything else is
/// `Parsed.unsupported`, which strict mode rejects as not supported yet, so it never accepts text
/// Mermaid rejects. A key given twice is `Parsed.duplicate`: js-yaml rejects that.
///
/// The text is UTF-16 code units, as Kotlin's `String` indexes it. Port changes line by line to
/// `EdgeData.kt`.
enum EdgeData {
    /// A value: its text as JavaScript's `String()` would give it, and whether JavaScript counts it as true.
    struct Value {
        let text: String
        let truthy: Bool
    }

    /// The entries in order; or `unsupported`; or the first key given twice.
    struct Parsed {
        let keys: [String]
        let values: [Value]
        let unsupported: Bool
        let duplicate: String?
    }

    private static let unsupportedResult = Parsed(keys: [], values: [], unsupported: true, duplicate: nil)

    private static let newline = UInt16(UInt8(ascii: "\n"))
    private static let space = UInt16(UInt8(ascii: " "))
    private static let tab = UInt16(UInt8(ascii: "\t"))
    private static let comma = UInt16(UInt8(ascii: ","))
    private static let colon = UInt16(UInt8(ascii: ":"))
    private static let doubleQuote = UInt16(UInt8(ascii: "\""))
    private static let singleQuote = UInt16(UInt8(ascii: "'"))
    private static let backslash = UInt16(UInt8(ascii: "\\"))
    private static let dot = UInt16(UInt8(ascii: "."))
    private static let zero = UInt16(UInt8(ascii: "0"))

    /// The most digits a whole number may have: every 15-digit number is a double, and JavaScript writes it back the same.
    static let maxDigits = 15

    static func parse(_ raw: [UInt16]) -> Parsed {
        var keys: [String] = []
        var values: [Value] = []
        var keyUnits: [[UInt16]] = []
        if !raw.contains(newline) {
            // A flow mapping: entries split at commas outside quotes.
            if isBlank(raw, 0, raw.count) { return Parsed(keys: keys, values: values, unsupported: false, duplicate: nil) }
            var start = 0
            var quote: UInt16 = 0
            var i = 0
            while i <= raw.count {
                let c = i < raw.count ? raw[i] : comma
                if quote != 0 {
                    if c == quote { quote = 0 }
                } else if c == doubleQuote || c == singleQuote {
                    quote = c
                } else if c == comma {
                    if !entry(raw, start, i, &keys, &values, &keyUnits) { return unsupportedResult }
                    start = i + 1
                }
                i += 1
            }
            if quote != 0 { return unsupportedResult }
        } else {
            // A block mapping: one entry per line, every line indented the same.
            var indent = -1
            var start = 0
            while start <= raw.count {
                var end = start
                while end < raw.count && raw[end] != newline { end += 1 }
                if !isBlank(raw, start, end) {
                    var k = start
                    while k < end && raw[k] == space { k += 1 }
                    if k < end && raw[k] == tab { return unsupportedResult }
                    if indent < 0 { indent = k - start }
                    if k - start != indent { return unsupportedResult }
                    if !entry(raw, k, end, &keys, &values, &keyUnits) { return unsupportedResult }
                }
                start = end + 1
            }
        }
        for a in stride(from: 0, to: keyUnits.count, by: 1) {
            for b in stride(from: 0, to: a, by: 1) where keyUnits[a] == keyUnits[b] {
                return Parsed(keys: keys, values: values, unsupported: false, duplicate: keys[a])
            }
        }
        return Parsed(keys: keys, values: values, unsupported: false, duplicate: nil)
    }

    private static func isSpace(_ c: UInt16) -> Bool { c == space || c == tab }

    private static func isBlank(_ s: [UInt16], _ start: Int, _ end: Int) -> Bool {
        for i in stride(from: start, to: end, by: 1) where !isSpace(s[i]) { return false }
        return true
    }

    private static func isWordStart(_ c: UInt16) -> Bool {
        (c >= 0x41 && c <= 0x5A) || (c >= 0x61 && c <= 0x7A) || c == 0x5F
    }

    private static func isWordPart(_ c: UInt16) -> Bool {
        isWordStart(c) || (c >= 0x30 && c <= 0x39) || c == 0x2D || c == dot
    }

    private static func isDigit(_ c: UInt16) -> Bool { c >= 0x30 && c <= 0x39 }

    private static func string(_ s: [UInt16], _ start: Int, _ end: Int) -> String {
        String(decoding: s[start..<end], as: UTF16.self)
    }

    /// `key: value` in `s` from `start` to `end`, white space around it allowed.
    private static func entry(
        _ s: [UInt16], _ start: Int, _ end: Int, _ keys: inout [String], _ values: inout [Value], _ keyUnits: inout [[UInt16]]
    ) -> Bool {
        var a = start
        var b = end
        while a < b && isSpace(s[a]) { a += 1 }
        while b > a && isSpace(s[b - 1]) { b -= 1 }
        if a == b || !isWordStart(s[a]) { return false }
        var k = a + 1
        while k < b && isWordPart(s[k]) && s[k] != dot { k += 1 }
        if k >= b || s[k] != colon { return false }
        let key = Array(s[a..<k])
        if k + 1 < b && !isSpace(s[k + 1]) { return false }
        var v = k + 1
        while v < b && isSpace(s[v]) { v += 1 }
        guard let value = value(s, v, b) else { return false }
        keys.append(String(decoding: key, as: UTF16.self))
        keyUnits.append(key)
        values.append(value)
        return true
    }

    /// The value in `s` from `start` to `end`, trimmed; nil when it is outside the part of YAML read here.
    private static func value(_ s: [UInt16], _ start: Int, _ end: Int) -> Value? {
        if start == end { return Value(text: "null", truthy: false) }
        let first = s[start]
        if first == doubleQuote || first == singleQuote {
            if end - start < 2 || s[end - 1] != first { return nil }
            for i in stride(from: start + 1, to: end - 1, by: 1) where s[i] == first || (first == doubleQuote && s[i] == backslash) {
                return nil
            }
            return Value(text: string(s, start + 1, end - 1), truthy: end - start > 2)
        }
        if isDigit(first) {
            for i in stride(from: start, to: end, by: 1) where !isDigit(s[i]) { return nil }
            if first == zero && end - start > 1 { return nil }
            // JavaScript's String() writes a number of more digits than a double holds exactly in
            // other digits (99999999999999999999 is 100000000000000000000): not read here.
            if end - start > maxDigits { return nil }
            return Value(text: string(s, start, end), truthy: first != zero)
        }
        // Plain words, one space or tab apart.
        var i = start
        var words = 0
        while i < end {
            if !isWordStart(s[i]) { return nil }
            while i < end && isWordPart(s[i]) { i += 1 }
            words += 1
            if i < end {
                if !isSpace(s[i]) { return nil }
                while i < end && isSpace(s[i]) { i += 1 }
            }
        }
        let text = string(s, start, end)
        if words == 1 {
            switch text {
            case "null", "Null", "NULL": return Value(text: "null", truthy: false)
            case "true", "True", "TRUE": return Value(text: "true", truthy: true)
            case "false", "False", "FALSE": return Value(text: "false", truthy: false)
            default: break
            }
        }
        return Value(text: text, truthy: true)
    }
}
