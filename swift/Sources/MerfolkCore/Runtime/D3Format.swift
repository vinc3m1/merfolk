// d3-format's `format(specifier)` in its default locale (en-US: `.` decimal, `,` thousands in groups
// of three, `$` currency, `−` minus), and the JavaScript number-to-string conversions it calls
// (toFixed, toExponential, toPrecision, toString with a radix, toLocaleString for an integer of 10^21
// or more), worked out from the exact value of the double so both cores write the same digits.
// Internal. Port changes line by line to D3Format.kt. Arithmetic only (tools/check-float-ops.sh).
//
// Ported from d3/d3-format@3.1.3 (src/formatSpecifier.js, formatDecimal.js, formatGroup.js,
// formatPrefixAuto.js, formatRounded.js, formatTrim.js, formatTypes.js, locale.js; ISC License,
// Copyright 2010-2026 Mike Bostock); see THIRD_PARTY_NOTICES.md. The treemap's value labels use it
// (Mermaid's `treemap.valueFormat`).
//
// Swift notes: texts are UTF-16 unit arrays inside, as Kotlin's Strings index them.

/// One parsed d3-format specifier, `[[fill]align][sign][symbol][0][width][,][.precision][~][type]`,
/// ready to format numbers as d3's `format(specifier)` does. `parse` gives nil where d3 throws
/// `invalid format`.
final class D3Format {
    private let fill: [UInt16]
    private let align: UInt16
    private let sign: UInt16
    private let comma: Bool
    private let zero: Bool
    private let width: Int
    private let precision: Int
    private let trim: Bool
    private let type: UInt16
    private let prefix: [UInt16]
    private let suffix: [UInt16]

    private init(
        _ fill: [UInt16], _ align: UInt16, _ sign: UInt16, _ comma: Bool, _ zero: Bool, _ width: Int, _ precision: Int, _ trim: Bool,
        _ type: UInt16, _ prefix: [UInt16], _ suffix: [UInt16]
    ) {
        self.fill = fill
        self.align = align
        self.sign = sign
        self.comma = comma
        self.zero = zero
        self.width = width
        self.precision = precision
        self.trim = trim
        self.type = type
        self.prefix = prefix
        self.suffix = suffix
    }

    /// `format(value)`: `value` as the specifier writes it.
    func format(_ value: Double) -> String {
        var valuePrefix = prefix
        var valueSuffix = suffix
        var body: [UInt16]
        if type == ch("c") {
            valueSuffix = Array(JsNumber.string(value).utf16) + valueSuffix
            body = []
        } else {
            // -0 is not less than 0, but 1 / -0 is.
            var negative = value < 0.0 || 1.0 / value < 0.0
            body = value.isNaN ? Array("NaN".utf16) : formatType(value.magnitude)
            if trim { body = D3Format.trimZeros(body) }
            // A negative value that rounds to zero hides its sign, unless an explicit `+` asks for one.
            if negative && JsNumber.parse(utf16String(body)) == 0.0 && sign != ch("+") { negative = false }
            let signText: [UInt16] = negative ? (sign == ch("(") ? [ch("(")] : D3Format.minus) : (sign == ch("-") || sign == ch("(") ? [] : [sign])
            valuePrefix = signText + valuePrefix
            let si: [UInt16] = type == ch("s") && !JsNumber.parse(utf16String(body)).isNaN && prefixExponent != D3Format.noPrefix
                ? Array(D3Format.prefixes[8 + prefixExponent / 3].utf16) : []
            valueSuffix = si + valueSuffix + (negative && sign == ch("(") ? [ch(")")] : [])
            // The integer part, which may be grouped, and the fraction or exponent after it.
            if D3Format.maybeSuffix.contains(type) {
                for i in body.indices {
                    let c = body[i]
                    if c < ch("0") || c > ch("9") {
                        valueSuffix = (c == ch(".") ? [ch(".")] + Array(body[(i + 1)...]) : Array(body[i...])) + valueSuffix
                        body = Array(body[0..<i])
                        break
                    }
                }
            }
        }
        if comma && !zero { body = D3Format.group(body, Int.max) }
        let length = valuePrefix.count + body.count + valueSuffix.count
        var padding = width != D3Format.noWidth && length < width ? D3Format.repeated(fill, width - length) : []
        if comma && zero {
            body = D3Format.group(padding + body, !padding.isEmpty ? width - valueSuffix.count : Int.max)
            padding = []
        }
        switch align {
        case ch("<"): return utf16String(valuePrefix + body + valueSuffix + padding)
        case ch("="): return utf16String(valuePrefix + padding + body + valueSuffix)
        case ch("^"):
            let half = padding.count >> 1
            return utf16String(Array(padding[0..<half]) + valuePrefix + body + valueSuffix + Array(padding[half...]))
        default: return utf16String(padding + valuePrefix + body + valueSuffix)
        }
    }

    /// d3's `formatPrefixAuto` sets this for the `s` suffix: the SI exponent, or `noPrefix`.
    private var prefixExponent = D3Format.noPrefix

    /// formatTypes[type](x, precision) for the non-negative `x`.
    private func formatType(_ x: Double) -> [UInt16] {
        switch type {
        case ch("%"): return D3Format.toFixed(x * 100.0, precision)
        case ch("b"): return D3Format.toRadix(Js.round(x), 2)
        case ch("d"): return D3Format.formatDecimal(x)
        case ch("e"): return D3Format.toExponential(x, precision)
        case ch("f"): return D3Format.toFixed(x, precision)
        case ch("g"): return D3Format.toPrecision(x, precision)
        case ch("o"): return D3Format.toRadix(Js.round(x), 8)
        case ch("p"): return formatRounded(x * 100.0, precision)
        case ch("r"): return formatRounded(x, precision)
        case ch("s"): return formatPrefixAuto(x, precision)
        // toUpperCase of digits, a to f, Infinity and NaN: ASCII letters only.
        case ch("X"): return D3Format.toRadix(Js.round(x), 16).map { $0 >= ch("a") && $0 <= ch("z") ? $0 - 32 : $0 }
        case ch("x"): return D3Format.toRadix(Js.round(x), 16)
        default: return D3Format.toPrecision(x, precision)
        }
    }

    /// d3's formatPrefixAuto: `x` with `p` significant digits scaled to an SI prefix (`1.23` and `k`).
    private func formatPrefixAuto(_ x: Double, _ p: Int) -> [UInt16] {
        guard let d = D3Format.decimalParts(x, p) else {
            prefixExponent = D3Format.noPrefix
            return D3Format.toPrecision(x, p)
        }
        let coefficient = d.digits
        let exponent = d.exponent
        var e = D3Format.floorDiv3(exponent)
        if e < -8 { e = -8 }
        if e > 8 { e = 8 }
        prefixExponent = e * 3
        let i = exponent - prefixExponent + 1
        let n = coefficient.count
        if i == n { return coefficient }
        if i > n { return coefficient + D3Format.repeated([ch("0")], i - n) }
        if i > 0 { return Array(coefficient[0..<i]) + [ch(".")] + Array(coefficient[i...]) }
        return Array("0.".utf16) + D3Format.repeated([ch("0")], -i) + (D3Format.decimalParts(x, p + i - 1 > 0 ? p + i - 1 : 0)?.digits ?? [])
    }

    /// d3's formatRounded: `x` rounded to `p` significant digits, written without an exponent.
    private func formatRounded(_ x: Double, _ p: Int) -> [UInt16] {
        guard let d = D3Format.decimalParts(x, p) else { return Array(JsNumber.string(x).utf16) }
        let coefficient = d.digits
        let exponent = d.exponent
        if exponent < 0 { return Array("0.".utf16) + D3Format.repeated([ch("0")], -exponent - 1) + coefficient }
        if coefficient.count > exponent + 1 {
            return Array(coefficient[0..<(exponent + 1)]) + [ch(".")] + Array(coefficient[(exponent + 1)...])
        }
        return coefficient + D3Format.repeated([ch("0")], exponent - coefficient.count + 1)
    }

    private static let noWidth = -1
    private static let noPrefix = Int.min

    /// The longest width merfolk pads to: d3 would build a string of any width.
    static let maxWidth = 1000

    /// d3's default locale's minus sign, U+2212.
    private static let minus: [UInt16] = [0x2212]

    private static let types = Array("%bcdefgoprsXx".utf16)
    private static let maybeSuffix = Array("defgprs%".utf16)
    private static let prefixes = ["y", "z", "a", "f", "p", "n", "\u{00b5}", "m", "", "k", "M", "G", "T", "P", "E", "Z", "Y"]

    /// d3's `format(specifier)` in its default locale, or nil where d3 throws (`invalid format`: the
    /// specifier does not match d3's pattern) and where merfolk declines a width over `maxWidth`.
    static func parse(_ specifier: String) -> D3Format? {
        guard let m = Specifier.match(Array(specifier.utf16)) else { return nil }
        var comma = m.comma
        var type = m.type
        var precision = m.precision
        var trim = m.trim
        var fill = m.fill
        var align = m.align
        var zero = m.zero
        if m.width != noWidth && m.width > maxWidth { return nil }
        // `n` is `,g`; an empty or unknown type is `.12~g`.
        if type == ch("n") {
            comma = true
            type = ch("g")
        } else if type == ch(" ") || !types.contains(type) {
            if precision < 0 { precision = 12 }
            trim = true
            type = ch("g")
        }
        if zero || (fill == [ch("0")] && align == ch("=")) {
            zero = true
            fill = [ch("0")]
            align = ch("=")
        }
        let boxX = Array("boxX".utf16)
        let prefix: [UInt16] = m.symbol == ch("$") ? [ch("$")] : m.symbol == ch("#") && boxX.contains(type)
            ? [ch("0"), type == ch("X") ? ch("x") : type] : []
        let suffix: [UInt16] = m.symbol == ch("$") ? [] : type == ch("%") || type == ch("p") ? [ch("%")] : []
        if precision < 0 {
            precision = 6
        } else if Array("gprs".utf16).contains(type) {
            precision = precision < 1 ? 1 : precision > 21 ? 21 : precision
        } else {
            precision = precision > 20 ? 20 : precision
        }
        return D3Format(fill, align, m.sign, comma, zero, m.width, precision, trim, type, prefix, suffix)
    }

    /// `n` copies of `s`.
    private static func repeated(_ s: [UInt16], _ n: Int) -> [UInt16] {
        var out: [UInt16] = []
        if n > 0 { for _ in 0..<n { out.append(contentsOf: s) } }
        return out
    }

    /// The floor of e / 3, for an integer e.
    private static func floorDiv3(_ e: Int) -> Int { e >= 0 ? e / 3 : -((-e + 2) / 3) }

    /// d3's formatGroup for groups of three and `,`, with its `width` (Int.max for Infinity).
    static func group(_ value: [UInt16], _ width: Int) -> [UInt16] {
        var i = value.count
        var parts: [[UInt16]] = []
        var g = 3
        var length = 0
        while i > 0 && g > 0 {
            if width != Int.max && length + g + 1 > width { g = width - length > 1 ? width - length : 1 }
            i -= g
            parts.append(Array(value[(i > 0 ? i : 0)..<(i + g)]))
            length += g + 1
            if width != Int.max && length > width { break }
            g = 3
        }
        var out: [UInt16] = []
        for k in parts.indices.reversed() {
            if k != parts.count - 1 { out.append(ch(",")) }
            out.append(contentsOf: parts[k])
        }
        return out
    }

    /// d3's formatTrim: insignificant zeros after the point removed (`1.2000k` is `1.2k`).
    static func trimZeros(_ s: [UInt16]) -> [UInt16] {
        let n = s.count
        var i0 = -1
        var i1 = -1
        var i = 1
        while i < n {
            let c = s[i]
            if c == ch(".") {
                i0 = i
                i1 = i
            } else if c == ch("0") {
                if i0 == 0 { i0 = i }
                i1 = i
            } else {
                // `+s[i]` is 0 or NaN for anything but 1 to 9.
                if c < ch("1") || c > ch("9") { break }
                if i0 > 0 { i0 = 0 }
            }
            i += 1
        }
        return i0 > 0 ? Array(s[0..<i0]) + Array(s[(i1 + 1)...]) : s
    }

    // ---- JavaScript's number conversions, for a non-negative x ----

    /// `x.toFixed(f)`: `f` digits after the point, a half rounded up, as written plainly below 10^21.
    static func toFixed(_ x: Double, _ f: Int) -> [UInt16] {
        if x.isNaN { return Array("NaN".utf16) }
        if x.isInfinite || x >= 1e21 { return Array(JsNumber.string(x).utf16) }
        let e = ExactDecimal.of(x)
        // The integer n nearest x × 10^f, a half up, as digits.
        let n = e.roundedAt(e.point + f)
        let digits = n.isEmpty ? [ch("0")] : n
        if f == 0 { return digits }
        let padded = digits.count <= f ? repeated([ch("0")], f + 1 - digits.count) + digits : digits
        return Array(padded[0..<(padded.count - f)]) + [ch(".")] + Array(padded[(padded.count - f)...])
    }

    /// `x.toExponential(f)`: one digit, `f` after the point, then `e+N` or `e-N`; `f` below 0 is `toExponential()`.
    static func toExponential(_ x: Double, _ f: Int) -> [UInt16] {
        if x.isNaN { return Array("NaN".utf16) }
        if x.isInfinite { return Array("Infinity".utf16) }
        guard let parts = exponentialParts(x, f) else {
            return f <= 0 ? Array("0e+0".utf16) : Array("0.".utf16) + repeated([ch("0")], f) + Array("e+0".utf16)
        }
        let d = parts.digits
        var out: [UInt16] = [d[0]]
        if d.count > 1 {
            out.append(ch("."))
            out.append(contentsOf: d[1...])
        }
        out.append(ch("e"))
        out.append(parts.exponent >= 0 ? ch("+") : ch("-"))
        out.append(contentsOf: Array(String(parts.exponent >= 0 ? parts.exponent : -parts.exponent).utf16))
        return out
    }

    /// `x.toPrecision(p)`: `p` significant digits, with an exponent below 10^-6 and from 10^p on.
    static func toPrecision(_ x: Double, _ p: Int) -> [UInt16] {
        if x.isNaN { return Array("NaN".utf16) }
        if x.isInfinite { return Array("Infinity".utf16) }
        if x == 0.0 { return p == 1 ? [ch("0")] : Array("0.".utf16) + repeated([ch("0")], p - 1) }
        guard let parts = exponentialParts(x, p - 1) else { return [ch("0")] }
        let d = parts.digits
        let e = parts.exponent
        if e < -6 || e >= p {
            var out: [UInt16] = [d[0]]
            if p > 1 {
                out.append(ch("."))
                out.append(contentsOf: d[1...])
            }
            out.append(ch("e"))
            out.append(e >= 0 ? ch("+") : ch("-"))
            out.append(contentsOf: Array(String(e >= 0 ? e : -e).utf16))
            return out
        }
        if e == p - 1 { return d }
        if e >= 0 { return Array(d[0..<(e + 1)]) + [ch(".")] + Array(d[(e + 1)...]) }
        return Array("0.".utf16) + repeated([ch("0")], -(e + 1)) + d
    }

    /// The digits and exponent `x.toExponential(f)` writes for a positive finite `x`: `f` + 1
    /// significant digits, a half rounded up, or with `f` below 0 the shortest that read back as `x`;
    /// nil for 0.
    private static func exponentialParts(_ x: Double, _ f: Int) -> Parts? {
        if x == 0.0 { return nil }
        if f < 0 {
            var out: [UInt16] = []
            let n = JsNumber.shortest(x, &out)
            return Parts(out, n - 1)
        }
        let e = ExactDecimal.of(x)
        let n = e.roundedAt(f + 1)
        // A carry (9.99 to 10.0) makes one digit more and moves the exponent up.
        return n.count > f + 1 ? Parts(Array(n[0..<(f + 1)]), e.point) : Parts(n, e.point - 1)
    }

    /// d3's formatDecimalParts: the coefficient's digits and the exponent of `x.toExponential(p - 1)`; nil for 0 and not finite.
    private static func decimalParts(_ x: Double, _ p: Int) -> Parts? {
        if !x.isFinite || x == 0.0 { return nil }
        return exponentialParts(x, p > 0 ? p - 1 : -1)
    }

    /// d3's formatDecimal: JavaScript's rounding of x as `toString(10)` writes it, or toLocaleString's digits from 10^21.
    private static func formatDecimal(_ x: Double) -> [UInt16] {
        let r = Js.round(x)
        let a = r < 0.0 ? -r : r
        // toLocaleString writes an infinity as `∞`.
        if a.isInfinite { return r < 0.0 ? [ch("-"), 0x221e] : [0x221e] }
        if !(a >= 1e21) { return Array(JsNumber.string(r).utf16) }
        // ICU writes the shortest digits, then zeros: no grouping once the commas are removed.
        var out: [UInt16] = []
        let n = JsNumber.shortest(a, &out)
        let s = out + repeated([ch("0")], n - out.count)
        return r < 0.0 ? [ch("-")] + s : s
    }

    /// `x.toString(radix)` for an integer `x` and a radix of 2, 8 or 16: exact, as V8 writes it.
    static func toRadix(_ x: Double, _ radix: Int) -> [UInt16] {
        if x.isNaN { return Array("NaN".utf16) }
        if x.isInfinite { return Array((x > 0.0 ? "Infinity" : "-Infinity").utf16) }
        if x == 0.0 { return [ch("0")] }
        let negative = x < 0.0
        let a = negative ? -x : x
        let bits = a.bitPattern
        let biased = Int((bits >> 52) & 0x7ff)
        let fraction = bits & 0xfffffffffffff
        let m = biased == 0 ? fraction : fraction | (UInt64(1) << 52)
        let e = biased == 0 ? -1074 : biased - 1075
        // The integer's bits, least significant first: m shifted by e (a whole number has e ≥ -52
        // and no bits below the point).
        var binary: [Int] = []
        if e < 0 {
            var v = m >> UInt64(-e)
            while v != 0 {
                // parity: a UInt64 bit, not a double.
                binary.append(Int(v & 1))
                v >>= 1
            }
        } else {
            for _ in 0..<e { binary.append(0) }
            var v = m
            while v != 0 {
                // parity: a UInt64 bit, not a double.
                binary.append(Int(v & 1))
                v >>= 1
            }
        }
        let step = radix == 2 ? 1 : radix == 8 ? 3 : 4
        var out: [UInt16] = []
        var k = 0
        while k < binary.count {
            var digit = 0
            for b in 0..<step where k + b < binary.count && binary[k + b] == 1 { digit |= 1 << b }
            out.append(digits[digit])
            k += step
        }
        if negative { out.append(ch("-")) }
        return out.reversed()
    }

    private static let digits = Array("0123456789abcdef".utf16)

    /// Significant digits and the power of ten of the first: `d.ddd × 10^exponent`.
    private struct Parts {
        let digits: [UInt16]
        let exponent: Int

        init(_ digits: [UInt16], _ exponent: Int) {
            self.digits = digits
            self.exponent = exponent
        }
    }

    /// d3's specifier pattern, `^(?:(.)?([<>=^]))?([+\-( ])?([$#])?(0)?(\d+)?(,)?(\.\d+)?(~)?([a-z%])?$`
    /// with the `i` flag, matched as a regular expression backtracks: a fill and an align, else an
    /// align, else neither, each tried with the rest.
    private struct Specifier {
        let fill: [UInt16]
        let align: UInt16
        let sign: UInt16
        let symbol: UInt16
        let zero: Bool
        let width: Int
        let comma: Bool
        let precision: Int
        let trim: Bool
        let type: UInt16

        private static let aligns = Array("<>=^".utf16)

        static func match(_ s: [UInt16]) -> Specifier? {
            if s.count >= 2 && isAny(s[0]) && aligns.contains(s[1]) {
                if let r = rest(s, 2, [s[0]], s[1]) { return r }
            }
            if !s.isEmpty && aligns.contains(s[0]) {
                if let r = rest(s, 1, [ch(" ")], s[0]) { return r }
            }
            return rest(s, 0, [ch(" ")], ch(">"))
        }

        /// `.` without the `s` flag: anything but a line terminator.
        private static func isAny(_ c: UInt16) -> Bool { c != ch("\n") && c != ch("\r") && c != 0x2028 && c != 0x2029 }

        private static func isDigit(_ c: UInt16) -> Bool { c >= ch("0") && c <= ch("9") }

        /// The pattern after the fill and align, from `from`, to the end of `s`.
        private static func rest(_ s: [UInt16], _ from: Int, _ fill: [UInt16], _ align: UInt16) -> Specifier? {
            var i = from
            let n = s.count
            var sign = ch("-")
            if i < n && (s[i] == ch("+") || s[i] == ch("-") || s[i] == ch("(") || s[i] == ch(" ")) {
                sign = s[i]
                i += 1
            }
            var symbol = ch(" ")
            if i < n && (s[i] == ch("$") || s[i] == ch("#")) {
                symbol = s[i]
                i += 1
            }
            var zero = false
            if i < n && s[i] == ch("0") {
                zero = true
                i += 1
            }
            var width = D3Format.noWidth
            if i < n && isDigit(s[i]) {
                let start = i
                while i < n && isDigit(s[i]) { i += 1 }
                width = digitsValue(s, start, i)
            }
            var comma = false
            if i < n && s[i] == ch(",") {
                comma = true
                i += 1
            }
            var precision = -1
            if i + 1 < n && s[i] == ch(".") && isDigit(s[i + 1]) {
                let start = i + 1
                i += 1
                while i < n && isDigit(s[i]) { i += 1 }
                precision = digitsValue(s, start, i)
            }
            var trim = false
            if i < n && s[i] == ch("~") {
                trim = true
                i += 1
            }
            var type = ch(" ")
            if i < n && ((s[i] >= ch("a") && s[i] <= ch("z")) || (s[i] >= ch("A") && s[i] <= ch("Z")) || s[i] == ch("%")) {
                type = s[i]
                i += 1
            }
            if i != n { return nil }
            return Specifier(
                fill: fill, align: align, sign: sign, symbol: symbol, zero: zero, width: width, comma: comma, precision: precision, trim: trim,
                type: type
            )
        }

        /// `+digits`, held at Int32.max past it (d3 clamps a precision, and merfolk declines such a width).
        private static func digitsValue(_ s: [UInt16], _ start: Int, _ end: Int) -> Int {
            var v = 0
            for k in start..<end {
                v = v * 10 + Int(s[k] - ch("0"))
                if v > Int(Int32.max) { return Int(Int32.max) }
            }
            return v
        }
    }
}

/// The exact decimal value of a positive finite double: every digit of `m × 2^e`, which a double always
/// has finitely many of. `digits` has no leading or trailing zero; the value is `0.digits × 10^point`.
struct ExactDecimal {
    let digits: [UInt16]
    let point: Int

    /// The integer nearest the value × 10^(k − `point`) (its first `k` significant digits, the rest
    /// rounded, a half up, as toFixed, toExponential and toPrecision round), as digits without leading
    /// zeros; empty for 0. `k` may be 0 or less (the value is then below a half, or at it).
    func roundedAt(_ k: Int) -> [UInt16] {
        if k < 0 { return [] }
        var kept: [UInt16] = []
        for i in 0..<k { kept.append(i < digits.count ? digits[i] : ch("0")) }
        let up = k < digits.count && digits[k] >= ch("5")
        if !up { return ExactDecimal.trimLeading(kept) }
        // Add one to the kept digits.
        var i = kept.count - 1
        while i >= 0 && kept[i] == ch("9") {
            kept[i] = ch("0")
            i -= 1
        }
        if i < 0 { kept.insert(ch("1"), at: 0) } else { kept[i] += 1 }
        return ExactDecimal.trimLeading(kept)
    }

    private static func trimLeading(_ s: [UInt16]) -> [UInt16] {
        var i = 0
        while i < s.count && s[i] == ch("0") { i += 1 }
        return Array(s[i...])
    }

    /// 10^9: each limb holds nine decimal digits.
    private static let base: Int64 = 1_000_000_000

    static func of(_ x: Double) -> ExactDecimal {
        let bits = x.bitPattern
        let biased = Int((bits >> 52) & 0x7ff)
        let fraction = bits & 0xfffffffffffff
        let m = biased == 0 ? fraction : fraction | (UInt64(1) << 52)
        let e = biased == 0 ? -1074 : biased - 1075
        // Limbs, least significant first.
        var limbs: [Int64] = []
        var v = Int64(bitPattern: m)
        while v != 0 {
            limbs.append(v % base)
            v /= base
        }
        var shift: Int
        if e >= 0 {
            // m × 2^e, doubled 30 times at most per pass.
            shift = e
            while shift > 0 {
                let k = shift > 30 ? 30 : shift
                // parity: an Int, not a double.
                multiply(&limbs, Int64(1) << Int64(k))
                shift -= k
            }
        } else {
            // m × 5^-e, then the point -e places from the right.
            shift = -e
            while shift > 0 {
                let k = shift > 13 ? 13 : shift
                var p: Int64 = 1
                for _ in 0..<k { p *= 5 }
                multiply(&limbs, p)
                shift -= k
            }
        }
        var all: [UInt16] = []
        for i in limbs.indices.reversed() {
            let s = Array(String(limbs[i]).utf16)
            if i != limbs.count - 1 { for _ in s.count..<9 { all.append(ch("0")) } }
            all.append(contentsOf: s)
        }
        let integerDigits = e >= 0 ? all.count : all.count + e
        var end = all.count
        while end > 0 && all[end - 1] == ch("0") { end -= 1 }
        return ExactDecimal(digits: Array(all[0..<end]), point: integerDigits)
    }

    /// limbs × `factor` (at most 5^13, so each product fits an Int64).
    private static func multiply(_ limbs: inout [Int64], _ factor: Int64) {
        var carry: Int64 = 0
        for i in limbs.indices {
            let p = limbs[i] * factor + carry
            limbs[i] = p % base
            carry = p / base
        }
        while carry != 0 {
            limbs.append(carry % base)
            carry /= base
        }
    }
}
