// A small JSON reader and the canonical writer from conformance/README.md ("Serialisation").
// Numbers keep the token as written, so integers (exact) and decimals (toleranced) stay apart.
// Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/Json.kt.

indirect enum JsonValue: Equatable {
    case object([String: JsonValue])
    case array([JsonValue])
    case string(String)
    /// A number exactly as written: `12`, `-3.250`.
    case number(String)
    case bool(Bool)
    case null
}

struct JsonError: Error, CustomStringConvertible {
    let description: String
    init(_ description: String) { self.description = description }
}

enum Json {
    /// A decimal, rounded to three decimals: `r = sign(x) * floor(abs(x) * 1000 + 0.5)`.
    static func decimal(_ x: Double) throws -> JsonValue { .number(try formatDecimal(x)) }

    /// An integer, written without a decimal point.
    static func integer(_ n: Int) -> JsonValue { .number(String(n)) }

    static func formatDecimal(_ x: Double) throws -> String {
        if !x.isFinite { throw JsonError("cannot write a non-finite number: \(x)") }
        if abs(x) >= 1e15 { throw JsonError("number too large to write: \(x)") }
        let sign = x < 0.0 ? -1.0 : 1.0
        let r = Int64(sign * (abs(x) * 1000.0 + 0.5).rounded(.down))
        if r == 0 { return "0.000" }
        let magnitude = r.magnitude
        var fraction = String(magnitude % 1000)
        while fraction.count < 3 { fraction = "0" + fraction }
        return (r < 0 ? "-" : "") + String(magnitude / 1000) + "." + fraction
    }

    /// Writes `value` canonically: keys sorted by UTF-16 code units, two-space indent, final newline.
    static func write(_ value: JsonValue) -> String {
        var out = ""
        write(value, indent: 0, into: &out)
        out += "\n"
        return out
    }

    static func sortedKeys(_ members: [String: JsonValue]) -> [String] {
        members.keys.sorted { $0.utf16.lexicographicallyPrecedes($1.utf16) }
    }

    private static func write(_ value: JsonValue, indent: Int, into out: inout String) {
        switch value {
        case .object(let members):
            if members.isEmpty {
                out += "{}"
                return
            }
            out += "{\n"
            let keys = sortedKeys(members)
            for (i, key) in keys.enumerated() {
                out += String(repeating: " ", count: indent + 2)
                writeString(key, into: &out)
                out += ": "
                if let member = members[key] { write(member, indent: indent + 2, into: &out) }
                if i < keys.count - 1 { out += "," }
                out += "\n"
            }
            out += String(repeating: " ", count: indent) + "}"
        case .array(let items):
            if items.isEmpty {
                out += "[]"
                return
            }
            out += "[\n"
            for (i, item) in items.enumerated() {
                out += String(repeating: " ", count: indent + 2)
                write(item, indent: indent + 2, into: &out)
                if i < items.count - 1 { out += "," }
                out += "\n"
            }
            out += String(repeating: " ", count: indent) + "]"
        case .string(let s): writeString(s, into: &out)
        case .number(let token): out += token
        case .bool(let b): out += b ? "true" : "false"
        case .null: out += "null"
        }
    }

    private static func writeString(_ s: String, into out: inout String) {
        out += "\""
        for scalar in s.unicodeScalars {
            switch scalar {
            case "\"": out += "\\\""
            case "\\": out += "\\\\"
            case "\n": out += "\\n"
            case "\r": out += "\\r"
            case "\t": out += "\\t"
            case "\u{08}": out += "\\b"
            case "\u{0C}": out += "\\f"
            default:
                if scalar.value < 0x20 {
                    var hex = String(scalar.value, radix: 16)
                    while hex.count < 4 { hex = "0" + hex }
                    out += "\\u" + hex
                } else {
                    out.unicodeScalars.append(scalar)
                }
            }
        }
        out += "\""
    }

    static func parse(_ text: String) throws -> JsonValue {
        var parser = Parser(Array(text.utf8))
        let value = try parser.value()
        parser.skipWhitespace()
        if !parser.atEnd { throw parser.error("trailing characters") }
        return value
    }

    private struct Parser {
        private let bytes: [UInt8]
        private var i = 0

        init(_ bytes: [UInt8]) { self.bytes = bytes }

        var atEnd: Bool { i >= bytes.count }

        func error(_ message: String) -> JsonError { JsonError("\(message) at offset \(i)") }

        private func peek(_ c: UInt8) -> Bool { i < bytes.count && bytes[i] == c }

        mutating func skipWhitespace() {
            while i < bytes.count && (bytes[i] == 0x20 || bytes[i] == 0x0A || bytes[i] == 0x0D || bytes[i] == 0x09) { i += 1 }
        }

        mutating func value() throws -> JsonValue {
            skipWhitespace()
            if atEnd { throw error("unexpected end") }
            switch bytes[i] {
            case UInt8(ascii: "{"): return try object()
            case UInt8(ascii: "["): return try array()
            case UInt8(ascii: "\""): return .string(try string())
            case UInt8(ascii: "t"): return try literal("true", .bool(true))
            case UInt8(ascii: "f"): return try literal("false", .bool(false))
            case UInt8(ascii: "n"): return try literal("null", .null)
            case UInt8(ascii: "-"), UInt8(ascii: "0")...UInt8(ascii: "9"): return try number()
            default: throw error("unexpected '\(Character(Unicode.Scalar(bytes[i])))'")
            }
        }

        private mutating func literal(_ word: String, _ value: JsonValue) throws -> JsonValue {
            let w = Array(word.utf8)
            if i + w.count > bytes.count || Array(bytes[i..<(i + w.count)]) != w { throw error("expected \(word)") }
            i += w.count
            return value
        }

        private mutating func object() throws -> JsonValue {
            i += 1 // {
            var members: [String: JsonValue] = [:]
            skipWhitespace()
            if peek(UInt8(ascii: "}")) {
                i += 1
                return .object(members)
            }
            while true {
                skipWhitespace()
                if !peek(UInt8(ascii: "\"")) { throw error("expected a key") }
                let key = try string()
                if members[key] != nil { throw error("duplicate key \"\(key)\"") }
                skipWhitespace()
                if !peek(UInt8(ascii: ":")) { throw error("expected ':'") }
                i += 1
                members[key] = try value()
                skipWhitespace()
                if atEnd { throw error("unexpected end") }
                switch bytes[i] {
                case UInt8(ascii: ","): i += 1
                case UInt8(ascii: "}"):
                    i += 1
                    return .object(members)
                default: throw error("expected ',' or '}'")
                }
            }
        }

        private mutating func array() throws -> JsonValue {
            i += 1 // [
            var items: [JsonValue] = []
            skipWhitespace()
            if peek(UInt8(ascii: "]")) {
                i += 1
                return .array(items)
            }
            while true {
                items.append(try value())
                skipWhitespace()
                if atEnd { throw error("unexpected end") }
                switch bytes[i] {
                case UInt8(ascii: ","): i += 1
                case UInt8(ascii: "]"):
                    i += 1
                    return .array(items)
                default: throw error("expected ',' or ']'")
                }
            }
        }

        private mutating func string() throws -> String {
            i += 1 // "
            var out: [UInt8] = []
            while true {
                if atEnd { throw error("unterminated string") }
                let c = bytes[i]
                i += 1
                if c == UInt8(ascii: "\"") { return String(decoding: out, as: UTF8.self) }
                if c == UInt8(ascii: "\\") {
                    if atEnd { throw error("unterminated escape") }
                    let e = bytes[i]
                    i += 1
                    switch e {
                    case UInt8(ascii: "\""): out.append(UInt8(ascii: "\""))
                    case UInt8(ascii: "\\"): out.append(UInt8(ascii: "\\"))
                    case UInt8(ascii: "/"): out.append(UInt8(ascii: "/"))
                    case UInt8(ascii: "b"): out.append(0x08)
                    case UInt8(ascii: "f"): out.append(0x0C)
                    case UInt8(ascii: "n"): out.append(0x0A)
                    case UInt8(ascii: "r"): out.append(0x0D)
                    case UInt8(ascii: "t"): out.append(0x09)
                    case UInt8(ascii: "u"):
                        var code = try hex4()
                        // Swift strings cannot hold a lone surrogate, so a high one must pair with a low one.
                        if (0xD800...0xDBFF).contains(code) {
                            guard i + 1 < bytes.count, bytes[i] == UInt8(ascii: "\\"), bytes[i + 1] == UInt8(ascii: "u") else {
                                throw error("lone surrogate in \\u escape")
                            }
                            i += 2
                            let low = try hex4()
                            guard (0xDC00...0xDFFF).contains(low) else { throw error("lone surrogate in \\u escape") }
                            code = 0x10000 + ((code - 0xD800) << 10) + (low - 0xDC00)
                        }
                        guard let scalar = Unicode.Scalar(code) else { throw error("lone surrogate in \\u escape") }
                        UTF8.encode(scalar) { out.append($0) }
                    default: throw error("bad escape '\\\(Character(Unicode.Scalar(e)))'")
                    }
                } else if c < 0x20 {
                    throw error("control character in string")
                } else {
                    out.append(c)
                }
            }
        }

        private mutating func hex4() throws -> UInt32 {
            if i + 4 > bytes.count { throw error("short \\u escape") }
            guard let code = UInt32(String(decoding: bytes[i..<(i + 4)], as: UTF8.self), radix: 16) else {
                throw error("bad \\u escape")
            }
            i += 4
            return code
        }

        private mutating func number() throws -> JsonValue {
            let start = i
            if peek(UInt8(ascii: "-")) { i += 1 }
            try digits()
            if peek(UInt8(ascii: ".")) {
                i += 1
                try digits()
            }
            if peek(UInt8(ascii: "e")) || peek(UInt8(ascii: "E")) {
                i += 1
                if peek(UInt8(ascii: "+")) || peek(UInt8(ascii: "-")) { i += 1 }
                try digits()
            }
            return .number(String(decoding: bytes[start..<i], as: UTF8.self))
        }

        private mutating func digits() throws {
            let start = i
            while i < bytes.count && bytes[i] >= UInt8(ascii: "0") && bytes[i] <= UInt8(ascii: "9") { i += 1 }
            if i == start { throw error("expected a digit") }
        }
    }
}
