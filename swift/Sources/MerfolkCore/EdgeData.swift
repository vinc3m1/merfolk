/// Edge data: the text of `e1@{ … }` when `e1` is an edge's id, read as Mermaid 12.2.0's
/// `FlowDB.addVertex` reads it. Mermaid joins the `@{ }` text into one string and loads it with
/// js-yaml (`JSON_SCHEMA`), as it loads shape data, so this reads it with the shape data reader
/// (`ShapeDataYaml`): what that reader does not read is `MF2004`, what js-yaml surely rejects `MF1007`.
/// Only `animate`, `animation` and `curve` matter for an edge, and merfolk keeps them as Mermaid's
/// renderer reads them: `animate`'s JavaScript truthiness, and the others' `String()` when truthy.
/// A number's `String()` is worked out from its digits (`jsNumber`); a number in a form the reader
/// does not convert (hex, `.inf`, `1_000`) is `MF2004` for these keys, as its value is not known.
///
/// The text is UTF-16 code units, as Kotlin's `String` indexes it. Port changes line by line to
/// `EdgeData.kt`.
enum EdgeData {
    /// A value: its text as JavaScript's `String()` would give it, and whether JavaScript counts it as true.
    struct Value {
        let text: String
        let truthy: Bool
    }

    /// The entries for `animate`, `animation` and `curve`, in order.
    struct Parsed {
        let keys: [String]
        let values: [Value]
    }

    /// `parsed`, or the diagnostic code and message for why there is none.
    struct Outcome {
        let parsed: Parsed?
        let code: DiagnosticCode?
        let message: String?
    }

    /// The most significant digits a number's `String()` is worked out for: two decimals of at most
    /// 15 significant digits are never the same double, so JavaScript writes such a number back with
    /// exactly its own digits.
    static let maxDigits = 15

    static func read(_ metadata: [UInt16]) -> Outcome {
        let loaded = ShapeDataYaml.load(metadata)
        if let invalid = loaded.invalid {
            return Outcome(parsed: nil, code: .invalidShapeData, message: "Mermaid cannot read this edge data: \(invalid)")
        }
        guard let values = loaded.values else {
            return Outcome(parsed: nil, code: .unsupportedSyntax, message: "Edge data with \(loaded.unsupported ?? "") is not supported yet")
        }
        var keys: [String] = []
        var read: [Value] = []
        for keyUnits in values.keys {
            let key = utf16String(keyUnits)
            guard key == "animate" || key == "animation" || key == "curve", let v = values[key] else { continue }
            guard let value = value(v, key == "animate") else {
                return Outcome(
                    parsed: nil, code: .unsupportedSyntax, message: "Edge data with a value for '\(key)' that merfolk cannot read is not supported yet"
                )
            }
            keys.append(key)
            read.append(value)
        }
        return Outcome(parsed: Parsed(keys: keys, values: read), code: nil, message: nil)
    }

    /// `v` as merfolk keeps it; `truthOnly` when only its truthiness is used. Nil when it is not known.
    private static func value(_ v: YamlScalar, _ truthOnly: Bool) -> Value? {
        switch v {
        case .text(let t): return Value(text: utf16String(t), truthy: !t.isEmpty)
        case .bool(let b): return Value(text: b ? "true" : "false", truthy: b)
        case .null: return Value(text: "null", truthy: false)
        case .number(_, let text):
            if !v.truthy() { return Value(text: "0", truthy: false) }
            if truthOnly { return Value(text: "", truthy: true) }
            return jsNumber(text).map { Value(text: $0, truthy: true) }
        case .otherNumber: return nil
        }
    }

    /// JavaScript's `String()` of the decimal written as `text` (`-?(0|[1-9][0-9]*)(\.[0-9]+)?`), by
    /// ECMAScript's Number::toString rules; nil with more than `maxDigits` significant digits, or
    /// far enough from 1 to come near a double's range.
    static func jsNumber(_ text: [UInt16]) -> String? {
        var i = 0
        let negative = !text.isEmpty && text[0] == ch("-")
        if negative { i = 1 }
        var all: [UInt16] = []
        var point = -1
        while i < text.count {
            let c = text[i]
            if c == ch(".") { point = all.count } else { all.append(c) }
            i += 1
        }
        // The value is 0.d₁d₂…dₖ × 10ⁿ.
        var n = point < 0 ? all.count : point
        var a = 0
        while a < all.count && all[a] == ch("0") {
            a += 1
            n -= 1
        }
        var b = all.count
        while b > a && all[b - 1] == ch("0") { b -= 1 }
        if a == b { return "0" }
        let d = Array(all[a..<b])
        let k = d.count
        if k > maxDigits || n > 300 || n < -300 { return nil }
        var out: [UInt16] = []
        if negative { out.append(ch("-")) }
        if n >= k && n <= 21 {
            out.append(contentsOf: d)
            for _ in stride(from: 0, to: n - k, by: 1) { out.append(ch("0")) }
        } else if n >= 1 && n <= 21 {
            out.append(contentsOf: d[0..<n])
            out.append(ch("."))
            out.append(contentsOf: d[n..<k])
        } else if n >= -5 && n <= 0 {
            out.append(contentsOf: Array("0.".utf16))
            for _ in stride(from: 0, to: -n, by: 1) { out.append(ch("0")) }
            out.append(contentsOf: d)
        } else {
            let e = n - 1
            out.append(d[0])
            if k > 1 {
                out.append(ch("."))
                out.append(contentsOf: d[1..<k])
            }
            out.append(ch("e"))
            out.append(e >= 0 ? ch("+") : ch("-"))
            out.append(contentsOf: Array(String(e >= 0 ? e : -e).utf16))
        }
        return utf16String(out)
    }
}
