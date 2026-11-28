// The JavaScript array behaviour that the Pele port relies on, so that it computes what Pele computes
// in V8, to the bit. Internal tier. Port changes line by line to PeleJs.kt. JavaScript's numbers
// (round, hypot, sign, min, max, `||`) and its stable sort are Js and StableSort, shared with the
// families (Js.swift).
//
// Not a port of a Pele file: these are the parts of JavaScript that Pele's TypeScript leans on.
//
// Swift notes: `a..<b` traps when a > b, where JavaScript's `for (i = a; i < b; i++)` runs no times;
// the port uses `while` loops or guards.

extension StableSort {
    /// `StableSort.sort` of the whole of `list`.
    package static func sort(_ list: inout [Int], _ cmp: (Int, Int) -> Int) {
        sort(&list, 0, list.count, cmp)
    }
}

extension Array {
    /// `count` copies of `value`: `Array(repeating:count:)`, which Kotlin's `IntArray(n)` and its kin
    /// are. Swift: that initialiser allocates through a generic stdlib entry that looks up the buffer's
    /// type at run time; reserving and appending allocates through code specialised here, about a third
    /// cheaper for the small arrays a layout makes hundreds of (performance note,
    /// docs/research/2026-11-22-performance.md). Traps on a negative count, as the initialiser does.
    @inline(__always)
    static func filled(_ value: Element, _ count: Int) -> [Element] {
        var out: [Element] = []
        out.reserveCapacity(count)
        out.append(contentsOf: repeatElement(value, count: count))
        return out
    }
}
