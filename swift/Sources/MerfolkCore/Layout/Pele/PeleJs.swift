// The JavaScript number and array behaviour that the Pele port relies on, so that it computes what
// Pele computes in V8, to the bit. Internal tier. Port changes line by line to PeleJs.kt.
//
// Not a port of a Pele file: these are the parts of JavaScript that Pele's TypeScript leans on.
//
// Arithmetic and squareRoot only (tools/check-float-ops.sh). Swift.min and Swift.max differ from
// JavaScript's on NaN and on signed zeros, so the port calls `Js.min` and `Js.max` everywhere Pele
// has a two-argument min or max (kotlin.math's already match JavaScript, so the Kotlin twin has none).
//
// Swift notes: Swift's sort is not documented as stable, so every sort in the port goes through
// StableSort, the same hand-written merge sort as the Kotlin twin. `a..<b` traps when a > b, where
// JavaScript's `for (i = a; i < b; i++)` runs no times; the port uses `while` loops or guards.

/// JavaScript's rounding, two-argument hypot, sign, min, max and `||` on numbers, as V8 computes them.
package enum Js {
    /// JavaScript's round: the nearest integer, with halves going up (towards +∞), and -0 for
    /// -0.5 ≤ x ≤ -0. `x - floor(x)` is exact for every finite double, so the test is exact too.
    /// Swift's `rounded()` sends halves away from zero instead.
    @inline(__always)
    package static func round(_ x: Double) -> Double {
        if !x.isFinite { return x }
        let f = x.rounded(.down)
        let r = x - f >= 0.5 ? f + 1.0 : f
        if r == 0.0 && x < 0.0 { return -0.0 }
        return r
    }

    /// JavaScript's hypot of two numbers as V8 computes it: both scaled by the larger magnitude, then
    /// summed in order (V8's Kahan compensation is 0 for the first term, so it never changes a sum of
    /// two). Checked against V8 on five million random pairs by the Kotlin twin. Apple's hypot can
    /// differ from it in the last bit.
    @inline(__always)
    package static func hypotOf(_ a: Double, _ b: Double) -> Double {
        if a.isInfinite || b.isInfinite { return Double.infinity }
        if a.isNaN || b.isNaN { return Double.nan }
        let x = a.magnitude
        let y = b.magnitude
        let max = x > y ? x : y
        if max == 0.0 { return 0.0 }
        let nx = x / max
        let ny = y / max
        let sum = nx * nx + ny * ny
        return sum.squareRoot() * max
    }

    /// JavaScript's sign: -1, 1, or the argument itself for ±0 and NaN.
    @inline(__always)
    package static func sign(_ x: Double) -> Double { x > 0.0 ? 1.0 : x < 0.0 ? -1.0 : x }

    /// `a || b` for a number: `b` when `a` is 0, -0 or NaN, else `a`.
    @inline(__always)
    package static func or(_ a: Double, _ b: Double) -> Double { a == 0.0 || a.isNaN ? b : a }

    /// A comparator's number as a sort sees it: NaN counts as 0.
    @inline(__always)
    package static func order(_ d: Double) -> Int { d < 0.0 ? -1 : d > 0.0 ? 1 : 0 }

    /// `Object.is` for numbers: NaN is itself, and 0 is not -0.
    @inline(__always)
    package static func same(_ a: Double, _ b: Double) -> Bool {
        if a.isNaN { return b.isNaN }
        return a == b && (a != 0.0 || a.sign == b.sign)
    }

    /// JavaScript's two-argument min: NaN if either is NaN, and -0 over +0.
    @inline(__always)
    package static func min(_ a: Double, _ b: Double) -> Double {
        if a.isNaN || b.isNaN { return Double.nan }
        if a < b { return a }
        if b < a { return b }
        return a.sign == .minus ? a : b
    }

    /// JavaScript's two-argument max: NaN if either is NaN, and +0 over -0.
    @inline(__always)
    package static func max(_ a: Double, _ b: Double) -> Double {
        if a.isNaN || b.isNaN { return Double.nan }
        if a > b { return a }
        if b > a { return b }
        return a.sign == .plus ? a : b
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

/// A stable sort of `list[from..<to]`. JavaScript's sort is stable and every comparator the port
/// passes is a consistent order, so this gives the order V8 gives. `cmp` returns a negative, zero or
/// positive Int, like a JavaScript comparator (pass doubles through `Js.order`). A merge sort written
/// out by hand, the same code as PeleJs.kt: insertion sort on runs of 8, then bottom-up merges
/// through a buffer that take from the right only when strictly before.
package enum StableSort {
    package static func sort(_ list: inout [Int], _ from: Int, _ to: Int, _ cmp: (Int, Int) -> Int) {
        let count = to - from
        if count < 2 { return }
        let run = 8
        var s = from
        while s < to {
            let end = s + run < to ? s + run : to
            var i = s + 1
            while i < end {
                let item = list[i]
                var j = i - 1
                while j >= s && cmp(item, list[j]) < 0 {
                    list[j + 1] = list[j]
                    j -= 1
                }
                list[j + 1] = item
                i += 1
            }
            s = end
        }
        if count <= run { return }
        var src = Array(list[from..<to])
        var dst = [Int].filled(0, count)
        var width = run
        while width < count {
            var lo = 0
            while lo < count {
                let mid = lo + width < count ? lo + width : count
                let end = lo + 2 * width < count ? lo + 2 * width : count
                var i = lo
                var j = mid
                var k = lo
                while i < mid && j < end {
                    // Take from the right only when strictly before: ties keep their order.
                    if cmp(src[j], src[i]) < 0 {
                        dst[k] = src[j]
                        j += 1
                    } else {
                        dst[k] = src[i]
                        i += 1
                    }
                    k += 1
                }
                while i < mid {
                    dst[k] = src[i]
                    i += 1
                    k += 1
                }
                while j < end {
                    dst[k] = src[j]
                    j += 1
                    k += 1
                }
                lo = end
            }
            swap(&src, &dst)
            width *= 2
        }
        for i in 0..<count { list[from + i] = src[i] }
    }

    /// Sorts the whole of `list`.
    package static func sort(_ list: inout [Int], _ cmp: (Int, Int) -> Int) {
        sort(&list, 0, list.count, cmp)
    }
}
