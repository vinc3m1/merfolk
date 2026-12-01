// JavaScript's String() of a number (ECMAScript's Number::toString with radix 10): the shortest
// decimal that reads back as the same double, the closest of those if there are several, written
// plainly when its exponent is from -7 to 20 and as `d.ddde+N` otherwise. Kotlin's and Swift's own
// conversions write other strings (`1.23456785E7`, `1e+20`), and the JVM's is not always shortest,
// so both cores work the digits out here: Burger and Dybvig's free-format algorithm ("Printing
// Floating-Point Numbers Quickly and Accurately", 1996) on small big integers, integers only.
// Internal. Port changes line by line to JsNumber.kt.

enum JsNumber {
    /// `String(d)` in JavaScript.
    static func string(_ d: Double) -> String {
        if d.isNaN { return "NaN" }
        if d == 0.0 { return "0" }
        if d.isInfinite { return d > 0.0 ? "Infinity" : "-Infinity" }
        let negative = d < 0.0
        let a = negative ? -d : d
        // An integer below 2^53 is its own shortest decimal, and below 10^21 JavaScript writes it plainly.
        // parity: a is whole and below 2^53.
        if a < 9007199254740992.0 && a == a.rounded(.down) { return (negative ? "-" : "") + String(Int64(a)) }
        var out: [UInt16] = []
        let n = shortest(a, &out)
        return format(negative, out, n)
    }

    /// JavaScript's `Number(s)` of a string (ECMAScript's StringToNumber): white space around it is
    /// dropped, empty is 0, `Infinity` with an optional sign, a decimal with an optional sign, point and
    /// exponent (`5`, `-2.5`, `.5`, `5.`, `1e3`), or `0x`, `0o`, `0b` digits without a sign; anything
    /// else is NaN. A decimal is handed to the platform's correctly rounded reader in one fixed form
    /// (`digits.digitsEexponent`), so both cores read the same double.
    static func parse(_ string: String) -> Double { parse(Array(string.utf16)) }

    /// `parse` of UTF-16 units already in hand, with no String made and read back.
    static func parse(_ s: [UInt16]) -> Double {
        var a = 0
        var b = s.count
        while a < b && CharClasses.isJsSpace(s[a]) { a += 1 }
        while b > a && CharClasses.isJsSpace(s[b - 1]) { b -= 1 }
        if a == b { return 0.0 }
        if b - a > 2 && s[a] == ch("0") {
            var radix = 0
            switch s[a + 1] {
            case ch("x"), ch("X"): radix = 16
            case ch("o"), ch("O"): radix = 8
            case ch("b"), ch("B"): radix = 2
            default: radix = 0
            }
            if radix != 0 { return radixInteger(s, a + 2, b, radix) }
        }
        var i = a
        var negative = false
        if s[i] == ch("+") || s[i] == ch("-") {
            negative = s[i] == ch("-")
            i += 1
        }
        if b - i == 8 && Array(s[i..<b]) == Array("Infinity".utf16) { return negative ? -Double.infinity : Double.infinity }
        let intStart = i
        while i < b && CharClasses.isDigit(s[i]) { i += 1 }
        let intEnd = i
        var fracStart = i
        var fracEnd = i
        if i < b && s[i] == ch(".") {
            i += 1
            fracStart = i
            while i < b && CharClasses.isDigit(s[i]) { i += 1 }
            fracEnd = i
        }
        if intEnd == intStart && fracEnd == fracStart { return Double.nan }
        var exponent = 0
        if i < b && (s[i] == ch("e") || s[i] == ch("E")) {
            i += 1
            var expNegative = false
            if i < b && (s[i] == ch("+") || s[i] == ch("-")) {
                expNegative = s[i] == ch("-")
                i += 1
            }
            let d = i
            while i < b && CharClasses.isDigit(s[i]) {
                // Past 99,999 the value is 0 or infinite whatever the digits; stop counting there.
                if exponent < 99999 { exponent = exponent * 10 + Int(s[i] - ch("0")) }
                if exponent > 99999 { exponent = 99999 }
                i += 1
            }
            if i == d { return Double.nan }
            if expNegative { exponent = -exponent }
        }
        if i != b { return Double.nan }
        var fixed: [UInt16] = []
        fixed.reserveCapacity(b - a + 12)
        if intEnd > intStart { fixed.append(contentsOf: s[intStart..<intEnd]) } else { fixed.append(ch("0")) }
        fixed.append(ch("."))
        if fracEnd > fracStart { fixed.append(contentsOf: s[fracStart..<fracEnd]) } else { fixed.append(ch("0")) }
        fixed.append(ch("e"))
        fixed.append(contentsOf: String(exponent).utf16)
        let v = Double(utf16String(fixed)) ?? Double.nan
        return negative ? -v : v
    }

    /// JavaScript's `parseFloat(s)`: white space at the start is skipped, then the longest prefix that
    /// is `Infinity` or a decimal (an optional sign, digits with an optional point, `.` and digits, an
    /// optional exponent) is read as `parse` reads it, and the rest ignored: `12abc` is 12, `1e` is 1,
    /// `1.5.5` is 1.5, `0x10` is 0. NaN when no prefix is a number (`abc`, `.`, `-`, empty).
    static func parseFloat(_ string: String) -> Double {
        let s = Array(string.utf16)
        let n = s.count
        var i = 0
        while i < n && CharClasses.isJsSpace(s[i]) { i += 1 }
        var negative = false
        if i < n && (s[i] == ch("+") || s[i] == ch("-")) {
            negative = s[i] == ch("-")
            i += 1
        }
        let infinity = Array("Infinity".utf16)
        if i + 8 <= n && Array(s[i..<(i + 8)]) == infinity { return negative ? -Double.infinity : Double.infinity }
        let intStart = i
        while i < n && CharClasses.isDigit(s[i]) { i += 1 }
        let intEnd = i
        var fracStart = i
        var fracEnd = i
        if i < n && s[i] == ch(".") {
            var j = i + 1
            while j < n && CharClasses.isDigit(s[j]) { j += 1 }
            // `1.` is a decimal; `.` alone is not.
            if j > i + 1 || intEnd > intStart {
                fracStart = i + 1
                fracEnd = j
                i = j
            }
        }
        if intEnd == intStart && fracEnd == fracStart { return Double.nan }
        var exponent = 0
        if i < n && (s[i] == ch("e") || s[i] == ch("E")) {
            var j = i + 1
            var expNegative = false
            if j < n && (s[j] == ch("+") || s[j] == ch("-")) {
                expNegative = s[j] == ch("-")
                j += 1
            }
            let d = j
            var e = 0
            while j < n && CharClasses.isDigit(s[j]) {
                if e < 99999 { e = e * 10 + Int(s[j] - ch("0")) }
                if e > 99999 { e = 99999 }
                j += 1
            }
            // An exponent with no digits is not part of the number.
            if j > d { exponent = expNegative ? -e : e }
        }
        var fixed: [UInt16] = []
        fixed.reserveCapacity(n + 12)
        if intEnd > intStart { fixed.append(contentsOf: s[intStart..<intEnd]) } else { fixed.append(ch("0")) }
        fixed.append(ch("."))
        if fracEnd > fracStart { fixed.append(contentsOf: s[fracStart..<fracEnd]) } else { fixed.append(ch("0")) }
        fixed.append(ch("e"))
        fixed.append(contentsOf: String(exponent).utf16)
        let v = Double(utf16String(fixed)) ?? Double.nan
        return negative ? -v : v
    }

    /// JavaScript's `parseInt(s)` with no radix (ECMAScript's parseInt): white space before it is
    /// dropped, then an optional sign, then `0x` or `0X` for hexadecimal, then the longest run of digits
    /// (anything after is ignored); NaN when there is none. `-0` is negative zero.
    static func parseInt(_ string: String) -> Double {
        let s = Array(string.utf16)
        var i = 0
        let n = s.count
        while i < n && CharClasses.isJsSpace(s[i]) { i += 1 }
        var negative = false
        if i < n && (s[i] == ch("+") || s[i] == ch("-")) {
            negative = s[i] == ch("-")
            i += 1
        }
        var radix = 10
        if i + 1 < n && s[i] == ch("0") && (s[i + 1] == ch("x") || s[i + 1] == ch("X")) {
            radix = 16
            i += 2
        }
        let start = i
        while i < n {
            let c = s[i]
            let ok = radix == 10
                ? CharClasses.isDigit(c)
                : CharClasses.isDigit(c) || (c >= ch("a") && c <= ch("f")) || (c >= ch("A") && c <= ch("F"))
            if !ok { break }
            i += 1
        }
        if i == start { return Double.nan }
        let v = radix == 10 ? parse(utf16String(s[start..<i])) : radixInteger(s, start, i, 16)
        return negative ? -v : v
    }

    /// The digits of `s` from `start` to `end` in `radix` (2, 8 or 16) as a double, rounded once to
    /// the nearest (ties to even), as JavaScript reads `0x…`; NaN when one is not a digit.
    private static func radixInteger(_ s: [UInt16], _ start: Int, _ end: Int, _ radix: Int) -> Double {
        let bitsPerDigit = radix == 16 ? 4 : radix == 8 ? 3 : 1
        // The significant bits, most significant first: the first 54 kept, then whether any later one is set.
        var top: Int64 = 0
        var bits = 0
        var sticky = false
        for k in start..<end {
            let c = s[k]
            var d = 99
            if c >= ch("0") && c <= ch("9") {
                d = Int(c - ch("0"))
            } else if c >= ch("a") && c <= ch("f") {
                d = Int(c - ch("a")) + 10
            } else if c >= ch("A") && c <= ch("F") {
                d = Int(c - ch("A")) + 10
            }
            if d >= radix { return Double.nan }
            var bit = bitsPerDigit - 1
            while bit >= 0 {
                let one = (d >> bit) & 1
                bit -= 1
                if bits == 0 && one == 0 { continue }
                if bits < 54 {
                    top = top * 2 + Int64(one)
                } else if one == 1 {
                    sticky = true
                }
                bits += 1
            }
        }
        if bits <= 53 { return Double(top) }
        // 54 bits kept: the last is the rounding bit.
        var mantissa = top >> 1
        let round = (top & 1) == 1
        if round && (sticky || (mantissa & 1) == 1) { mantissa += 1 }
        var v = Double(mantissa)
        var shift = bits - 53
        while shift > 0 && v != Double.infinity {
            v *= 2.0
            shift -= 1
        }
        return v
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
