// Checked array access for the parser. Swift traps on an out-of-range index and a trap cannot be
// caught, so every index that came from the input goes through these. Where Kotlin's `a[i]` would throw
// (and the entry point would report MF9001), these return a fallback and set `fault`; the entry point
// then reports the same MF9001. The Kotlin code needs no counterpart.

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
