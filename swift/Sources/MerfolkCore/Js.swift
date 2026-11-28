// The JavaScript number and sort behaviour that Mermaid's and Pele's code relies on, so that both
// cores compute what V8 computes, to the bit: shared by the families and the Pele layout. Internal
// tier. Port changes line by line to Js.kt. JavaScript's number-to-string and string-to-number
// conversions are JsNumber's; its string trim is MermaidLexing.jsTrim.
//
// Arithmetic and squareRoot only (tools/check-float-ops.sh). Swift.min and Swift.max differ from
// JavaScript's on NaN and on signed zeros, so the families and the Pele port call `Js.min` and `Js.max`
// everywhere JavaScript has a two-argument min or max (kotlin.math's already match JavaScript; the
// Kotlin twin's are kotlin.math's, named so that a family reads the same in both languages).
//
// Swift notes: Swift's sort is not documented as stable, so every sort goes through StableSort, the
// same hand-written merge sort as the Kotlin twin.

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

/// Stable sorts of int arrays (indices) by a comparator, which returns a negative, zero or positive
/// Int, like a JavaScript comparator (pass doubles through `Js.order`). JavaScript's sort is stable,
/// so for a comparator that is a consistent order both give the order V8 gives; written out by hand,
/// the same code as Js.kt.
///
/// The two differ only for a comparator that is not a consistent order (one that calls an unset value
/// equal to everything, say), and each caller keeps the one its scenes were recorded with: `sort` for
/// the Pele layout and the families that sort with it, `mergeSort` for Gantt's task order (and, in
/// Swift, the git graph's branch order, which Kotlin sorts with sortedWith).
package enum StableSort {
    /// Sorts `list[from..<to]`: insertion sort on runs of 8, then bottom-up merges through a buffer.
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

    /// Sorts all of `order`: bottom-up merges from single items, taking from the right only when strictly before.
    package static func mergeSort(_ order: inout [Int], _ compare: (Int, Int) -> Int) {
        let n = order.count
        if n < 2 { return }
        var tmp = [Int](repeating: 0, count: n)
        var width = 1
        while width < n {
            var lo = 0
            while lo < n {
                let mid = min(lo + width, n)
                let hi = min(lo + 2 * width, n)
                var i = lo
                var j = mid
                var k = lo
                while i < mid && j < hi {
                    if compare(order[j], order[i]) < 0 {
                        tmp[k] = order[j]
                        j += 1
                    } else {
                        tmp[k] = order[i]
                        i += 1
                    }
                    k += 1
                }
                while i < mid {
                    tmp[k] = order[i]
                    i += 1
                    k += 1
                }
                while j < hi {
                    tmp[k] = order[j]
                    j += 1
                    k += 1
                }
                lo += 2 * width
            }
            for x in 0..<n { order[x] = tmp[x] }
            width *= 2
        }
    }
}
