// JavaScript's String() of a number (ECMAScript's Number::toString with radix 10): the shortest
// decimal that reads back as the same double, the closest of those if there are several, written
// plainly when its exponent is from -7 to 20 and as `d.ddde+N` otherwise. Kotlin's and Swift's own
// conversions write other strings (`1.23456785E7`, `1e+20`), and the JVM's is not always shortest,
// so both cores work the digits out here: Burger and Dybvig's free-format algorithm ("Printing
// Floating-Point Numbers Quickly and Accurately", 1996) on small big integers, integers only.
// Internal. Port changes line by line to JsNumber.kt.

enum JsNumber {
    /// `Number(text)` in JavaScript (ECMAScript's StringToNumber), or nil where that is NaN: white
    /// space trimmed as JavaScript trims it, empty is 0, `Infinity` with an optional sign, a decimal
    /// literal correctly rounded, and `0x`, `0o` and `0b` integers, except that one past 2^53 is nil
    /// (merfolk does not round those). `text` is UTF-16 code units.
    static func parse(_ text: [UInt16]) -> Double? {
        var s = 0
        var e = text.count
        while s < e && isSpace(text[s]) { s += 1 }
        while e > s && isSpace(text[e - 1]) { e -= 1 }
        if s == e { return 0.0 }
        if e - s > 2 && text[s] == 0x30 {
            let base: Int
            switch text[s + 1] {
            case 0x78, 0x58: base = 16
            case 0x6F, 0x4F: base = 8
            case 0x62, 0x42: base = 2
            default: base = 0
            }
            if base != 0 {
                var v: Int64 = 0
                for i in (s + 2)..<e {
                    let d = digit(text[i])
                    if d < 0 || d >= base { return nil }
                    v = v * Int64(base) + Int64(d)
                    if v > 9007199254740992 { return nil }
                }
                return Double(v)
            }
        }
        var i = s
        if text[i] == 0x2B || text[i] == 0x2D { i += 1 }
        if e - i == 8 && Array(text[i..<e]) == Array("Infinity".utf16) {
            return text[s] == 0x2D ? -Double.infinity : Double.infinity
        }
        var digits = 0
        while i < e && isDigit(text[i]) {
            i += 1
            digits += 1
        }
        if i < e && text[i] == 0x2E {
            i += 1
            while i < e && isDigit(text[i]) {
                i += 1
                digits += 1
            }
        }
        if digits == 0 { return nil }
        if i < e && (text[i] == 0x65 || text[i] == 0x45) {
            i += 1
            if i < e && (text[i] == 0x2B || text[i] == 0x2D) { i += 1 }
            let x = i
            while i < e && isDigit(text[i]) { i += 1 }
            if i == x { return nil }
        }
        if i != e { return nil }
        return Double(String(decoding: text[s..<e], as: UTF16.self))
    }

    /// JavaScript's StrWhiteSpaceChar: its white space and line terminators.
    private static func isSpace(_ c: UInt16) -> Bool {
        (0x09...0x0D).contains(c) || c == 0x20 || c == 0xA0 || c == 0x1680 || (0x2000...0x200A).contains(c) || c == 0x2028
            || c == 0x2029 || c == 0x202F || c == 0x205F || c == 0x3000 || c == 0xFEFF
    }

    private static func isDigit(_ c: UInt16) -> Bool { c >= 0x30 && c <= 0x39 }

    private static func digit(_ c: UInt16) -> Int {
        switch c {
        case 0x30...0x39: return Int(c) - 0x30
        case 0x41...0x46: return Int(c) - 0x41 + 10
        case 0x61...0x66: return Int(c) - 0x61 + 10
        default: return -1
        }
    }

    /// `String(d)` in JavaScript.
    static func string(_ d: Double) -> String {
        if d.isNaN { return "NaN" }
        if d == 0.0 { return "0" }
        if d.isInfinite { return d > 0.0 ? "Infinity" : "-Infinity" }
        let negative = d < 0.0
        let a = negative ? -d : d
        // An integer below 2^53 is its own shortest decimal, and below 10^21 JavaScript writes it plainly.
        if a < 9007199254740992.0 && a == a.rounded(.down) { return (negative ? "-" : "") + String(Int64(a)) }
        var out: [UInt16] = []
        let n = shortest(a, &out)
        return format(negative, out, n)
    }

    /// JavaScript's writing of the positive number 0.`digits` × 10^`n` (`digits` with no leading or
    /// trailing zero), negated when `negative`.
    static func format(_ negative: Bool, _ digits: [UInt16], _ n: Int) -> String {
        let d = digits
        let k = d.count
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

    /// The shortest digits of the positive finite `v`, closest on a tie, into `out`; returns n for 0.digits × 10^n.
    private static func shortest(_ v: Double, _ out: inout [UInt16]) -> Int {
        let bits = v.bitPattern
        let biased = Int((bits >> 52) & 0x7ff)
        let fraction = bits & 0xfffffffffffff
        let f = biased == 0 ? fraction : fraction | (UInt64(1) << 52)
        let e = biased == 0 ? -1074 : biased - 1075
        // The neighbours are half an ulp away, a quarter below a power of two (but the smallest normal).
        let lowerCloser = fraction == 0 && biased > 1
        // Round half to even reads a decimal halfway to a neighbour as v when v's significand is even.
        let even = (f & 1) == 0
        // v = r / s; the decimals in (v - mMinus / s, v + mPlus / s) read back as v.
        var r: Big
        var s: Big
        var mPlus: Big
        var mMinus: Big
        if e >= 0 {
            if !lowerCloser {
                r = Big.of(f).shl(e + 1)
                s = Big.of(2)
                mPlus = Big.of(1).shl(e)
                mMinus = Big.of(1).shl(e)
            } else {
                r = Big.of(f).shl(e + 2)
                s = Big.of(4)
                mPlus = Big.of(1).shl(e + 1)
                mMinus = Big.of(1).shl(e)
            }
        } else {
            if !lowerCloser {
                r = Big.of(f).shl(1)
                s = Big.of(1).shl(1 - e)
                mPlus = Big.of(1)
                mMinus = Big.of(1)
            } else {
                r = Big.of(f).shl(2)
                s = Big.of(1).shl(2 - e)
                mPlus = Big.of(2)
                mMinus = Big.of(1)
            }
        }
        // The smallest n with v + mPlus / s below 10^n (or at it, when that end does not read back as v).
        var n = 0
        while true {
            let c = Big.compare(Big.add(r, mPlus), s)
            if even ? c >= 0 : c > 0 {
                s.mulSmall(10)
                n += 1
            } else {
                break
            }
        }
        while true {
            var high = Big.add(r, mPlus)
            high.mulSmall(10)
            let c = Big.compare(high, s)
            if even ? c < 0 : c <= 0 {
                r.mulSmall(10)
                mPlus.mulSmall(10)
                mMinus.mulSmall(10)
                n -= 1
            } else {
                break
            }
        }
        // One digit at a time, until the digits so far, or with the last one rounded up, read back as v.
        while true {
            r.mulSmall(10)
            mPlus.mulSmall(10)
            mMinus.mulSmall(10)
            var digit = 0
            while Big.compare(r, s) >= 0 {
                r.sub(s)
                digit += 1
            }
            let cl = Big.compare(r, mMinus)
            let low = even ? cl <= 0 : cl < 0
            let chigh = Big.compare(Big.add(r, mPlus), s)
            let high = even ? chigh >= 0 : chigh > 0
            if !low && !high {
                out.append(ch("0") + UInt16(digit))
                continue
            }
            if low && !high {
                out.append(ch("0") + UInt16(digit))
            } else if !low {
                out.append(ch("0") + UInt16(digit + 1))
            } else {
                // Both read back as v: the closer, or the even one when v is halfway.
                let twice = Big.add(r, r)
                let c = Big.compare(twice, s)
                let up = c > 0 || (c == 0 && digit % 2 == 1)
                out.append(ch("0") + UInt16(up ? digit + 1 : digit))
            }
            break
        }
        return n
    }

    /// A non-negative big integer: 32-bit limbs, least significant first, no high zero limbs.
    private struct Big {
        var limbs: [UInt32]
        var size: Int

        /// This × 2^`bits`.
        func shl(_ bits: Int) -> Big {
            let words = bits / 32
            let rest = bits % 32
            var out = [UInt32](repeating: 0, count: size + words + 1)
            for i in 0..<size {
                let v = UInt64(limbs[i]) << UInt64(rest)
                out[i + words] = out[i + words] | UInt32(v & Big.mask)
                out[i + words + 1] = UInt32(v >> 32)
            }
            return Big(limbs: out, size: Big.trimmed(out, out.count))
        }

        /// This × `m`, in place.
        mutating func mulSmall(_ m: UInt64) {
            var carry: UInt64 = 0
            for i in 0..<size {
                let v = UInt64(limbs[i]) * m + carry
                limbs[i] = UInt32(v & Big.mask)
                carry = v >> 32
            }
            if carry != 0 {
                if size == limbs.count { limbs.append(contentsOf: [UInt32](repeating: 0, count: size + 1)) }
                limbs[size] = UInt32(carry)
                size += 1
            }
        }

        /// This − `b`, in place; `b` is at most this.
        mutating func sub(_ b: Big) {
            var borrow: UInt64 = 0
            for i in 0..<size {
                let bv = i < b.size ? UInt64(b.limbs[i]) : 0
                let av = UInt64(limbs[i])
                if av >= bv + borrow {
                    limbs[i] = UInt32(av - bv - borrow)
                    borrow = 0
                } else {
                    limbs[i] = UInt32(av + (UInt64(1) << 32) - bv - borrow)
                    borrow = 1
                }
            }
            size = Big.trimmed(limbs, size)
        }

        static let mask: UInt64 = 0xffffffff

        static func of(_ v: UInt64) -> Big {
            let out = [UInt32(v & mask), UInt32(v >> 32)]
            return Big(limbs: out, size: trimmed(out, 2))
        }

        static func trimmed(_ limbs: [UInt32], _ size: Int) -> Int {
            var n = size
            while n > 0 && limbs[n - 1] == 0 { n -= 1 }
            return n
        }

        static func add(_ a: Big, _ b: Big) -> Big {
            let n = a.size > b.size ? a.size : b.size
            var out = [UInt32](repeating: 0, count: n + 1)
            var carry: UInt64 = 0
            for i in 0..<n {
                let av = i < a.size ? UInt64(a.limbs[i]) : 0
                let bv = i < b.size ? UInt64(b.limbs[i]) : 0
                let v = av + bv + carry
                out[i] = UInt32(v & mask)
                carry = v >> 32
            }
            out[n] = UInt32(carry)
            return Big(limbs: out, size: trimmed(out, n + 1))
        }

        static func compare(_ a: Big, _ b: Big) -> Int {
            if a.size != b.size { return a.size < b.size ? -1 : 1 }
            var i = a.size - 1
            while i >= 0 {
                let av = a.limbs[i]
                let bv = b.limbs[i]
                if av != bv { return av < bv ? -1 : 1 }
                i -= 1
            }
            return 0
        }
    }
}
