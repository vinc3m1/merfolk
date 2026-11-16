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
