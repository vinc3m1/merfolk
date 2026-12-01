// Kotlin's behaviour where Swift's traps or differs, for the whole core. The Kotlin code needs no
// counterpart.
//
// Checked array access for the parser. Swift traps on an out-of-range index and a trap cannot be
// caught, so every index that came from the input goes through these. Where Kotlin's `a[i]` would throw
// (and the entry point would report MF9001), these return a fallback and set `fault`; the entry point
// then reports the same MF9001.

extension Array {
    /// `self[i]`, or `fallback` with `fault` set when `i` is out of range.
    @inline(__always)
    func checked(_ i: Int, or fallback: Element, fault: inout Bool) -> Element {
        if i >= 0 && i < count { return self[i] }
        fault = true
        return fallback
    }

    /// `self[i] = value`, or sets `fault` when `i` is out of range.
    @inline(__always)
    mutating func checkedSet(_ i: Int, _ value: Element, fault: inout Bool) {
        if i >= 0 && i < count {
            self[i] = value
        } else {
            fault = true
        }
    }

    /// `self[start..<end]` as an array, or an empty array with `fault` set when the range is out of bounds.
    func checkedSlice(_ start: Int, _ end: Int, fault: inout Bool) -> [Element] {
        if start >= 0 && start <= end && end <= count { return Array(self[start..<end]) }
        fault = true
        return []
    }
}

/// A string from UTF-16 code units. Lone surrogates become U+FFFD; the parser never makes one from a
/// Swift source, because it only cuts text at ASCII characters and whole code points.
func utf16String<C: Collection>(_ units: C) -> String where C.Element == UInt16 {
    String(decoding: units, as: UTF16.self)
}

// Kotlin's String operations, by UTF-16 units. Swift's `hasPrefix`, `hasSuffix`, `dropFirst` and
// `dropLast` work on Characters (grapheme clusters, compared by canonical equivalence), so a mark that
// combines with the last unit of a prefix changes the answer: `"participant:\u{301}"` does not have the
// prefix `"participant:"`, since `:` and U+0301 are one Character. tools/check-parity.py flags the
// Character versions in the core.
extension String {
    /// Kotlin's `startsWith`.
    func utf16HasPrefix(_ prefix: String) -> Bool { utf16.starts(with: prefix.utf16) }

    /// Kotlin's `==`: the same UTF-16 units. At once for two copies of one string (they share its
    /// storage), as Kotlin's is for one object, so comparing a text with a copy of itself on every
    /// element does not read it each time.
    func utf16Equal(_ other: String) -> Bool {
        let shared = utf8.withContiguousStorageIfAvailable { a in
            other.utf8.withContiguousStorageIfAvailable { b in a.baseAddress == b.baseAddress && a.count == b.count } ?? false
        } ?? false
        return shared || utf16.elementsEqual(other.utf16)
    }

    /// Kotlin's `endsWith`.
    func utf16HasSuffix(_ suffix: String) -> Bool {
        let u = utf16
        let s = suffix.utf16
        return u.count >= s.count && u.reversed().starts(with: s.reversed())
    }

    /// Kotlin's `drop(n)`: without the first `n` UTF-16 units (not splitting a surrogate pair is the caller's job).
    // parity: drops UTF-16 units: the helper the rule asks for.
    func utf16DropFirst(_ n: Int) -> String { utf16String(utf16.dropFirst(n)) }

    /// Kotlin's `dropLast(n)`.
    // parity: drops UTF-16 units: the helper the rule asks for.
    func utf16DropLast(_ n: Int) -> String { utf16String(utf16.dropLast(n)) }

    /// Every `target` replaced with `with`, by UTF-16 units (Kotlin's `replace`).
    func replacingAll(_ target: String, _ with: String) -> String {
        let s = Array(self.utf16)
        let t = Array(target.utf16)
        if t.isEmpty { return self }
        var out: [UInt16] = []
        out.reserveCapacity(s.count)
        var i = 0
        while i < s.count {
            if i + t.count <= s.count && Array(s[i..<(i + t.count)]) == t {
                out.append(contentsOf: with.utf16)
                i += t.count
            } else {
                out.append(s[i])
                i += 1
            }
        }
        return utf16String(out)
    }

    /// Kotlin's `split(c)` for an ASCII `separator`: the parts between each one, empty parts kept.
    func utf16Split(_ separator: UInt16) -> [String] {
        var parts: [String] = []
        var part: [UInt16] = []
        for u in utf16 {
            if u == separator {
                parts.append(utf16String(part))
                part = []
            } else {
                part.append(u)
            }
        }
        parts.append(utf16String(part))
        return parts
    }
}

/// A string as a dictionary key compared by its code units, as Kotlin's `String.equals` compares
/// (Swift's `==` takes canonically equivalent strings for equal). Hashed by `String`'s own hash, which
/// equal code units give equally, so a key copies nothing: a class name or a category may be tens of
/// thousands of units, where a key of its units (`[UInt16]`) copied them all for every lookup.
struct CodeUnitKey: Hashable {
    let string: String

    init(_ string: String) { self.string = string }

    func hash(into hasher: inout Hasher) { hasher.combine(string) }

    static func == (a: CodeUnitKey, b: CodeUnitKey) -> Bool { sameCodeUnits(a.string, b.string) }
}

/// Whether `a` and `b` have the same code units: the same UTF-8 bytes, compared in place, and at once
/// when the two share storage.
func sameCodeUnits(_ a: String, _ b: String) -> Bool {
    let n = a.utf8.count
    if b.utf8.count != n { return false }
    let fast = a.utf8.withContiguousStorageIfAvailable { x in
        b.utf8.withContiguousStorageIfAvailable { y in
            if x.baseAddress == y.baseAddress { return true }
            var i = 0
            while i < n {
                if x[i] != y[i] { return false }
                i += 1
            }
            return true
        }
    }
    if let fast, let answer = fast { return answer }
    return a.utf8.elementsEqual(b.utf8)
}

// Kotlin's Double-to-integer conversions. Swift's `Int(x)` and `Int64(x)` trap on NaN and out of range,
// where Kotlin's `toInt()` and `toLong()` give 0 or saturate; tools/check-parity.py flags the Swift
// conversions in the core.

/// Kotlin's `Double.toInt()`: NaN is 0, and values past `Int32`'s range saturate.
func kotlinInt(_ x: Double) -> Int {
    if x.isNaN { return 0 }
    if x >= 2147483647.0 { return 2147483647 }
    if x <= -2147483648.0 { return -2147483648 }
    // parity: the saturating helper itself, after the NaN and range checks.
    return Int(x)
}

/// Kotlin's `Double.toLong()`: NaN is 0, and values past `Int64`'s range saturate.
func kotlinLong(_ x: Double) -> Int64 {
    if x.isNaN { return 0 }
    if x >= 9223372036854775807.0 { return Int64.max }
    if x <= -9223372036854775808.0 { return Int64.min }
    // parity: the saturating helper itself, after the NaN and range checks.
    return Int64(x)
}
