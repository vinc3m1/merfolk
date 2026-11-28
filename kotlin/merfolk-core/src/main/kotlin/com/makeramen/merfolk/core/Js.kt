package com.makeramen.merfolk.core

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sqrt

// The JavaScript number and sort behaviour that Mermaid's and Pele's code relies on, so that both
// cores compute what V8 computes, to the bit: shared by the families and the Pele layout. Internal.
// Port changes line by line to Js.swift. JavaScript's number-to-string and string-to-number
// conversions are JsNumber's; its string trim is MermaidLexing.jsTrim.
//
// Arithmetic and sqrt only (tools/check-float-ops.sh). kotlin.math min, max, abs and floor already
// behave as JavaScript's do on NaN and on signed zeros; Js.min and Js.max are kotlin.math's, named
// here so that a family reads the same in both languages (the Swift twin needs its own, since
// Swift.min and Swift.max do not). The Pele port calls kotlin.math's directly.

/** JavaScript's rounding, two-argument hypot, sign, min, max and `||` on numbers, as V8 computes them. */
internal object Js {
    /**
     * JavaScript's round: the nearest integer, with halves going up (towards +∞), and -0 for
     * -0.5 ≤ x ≤ -0. `x - floor(x)` is exact for every finite double, so the test is exact too.
     */
    fun round(x: Double): Double {
        if (!x.isFinite()) return x
        val f = floor(x)
        val r = if (x - f >= 0.5) f + 1.0 else f
        if (r == 0.0 && x < 0.0) return -0.0
        return r
    }

    /**
     * JavaScript's hypot of two numbers as V8 computes it: both scaled by the larger magnitude, then
     * summed in order (V8's Kahan compensation is 0 for the first term, so it never changes a sum of
     * two). Checked against V8 on five million random pairs. The JVM's and Apple's hypot can differ
     * from it in the last bit.
     */
    fun hypotOf(a: Double, b: Double): Double {
        if (a.isInfinite() || b.isInfinite()) return Double.POSITIVE_INFINITY
        if (a.isNaN() || b.isNaN()) return Double.NaN
        val x = abs(a)
        val y = abs(b)
        val max = if (x > y) x else y
        if (max == 0.0) return 0.0
        val nx = x / max
        val ny = y / max
        val sum = nx * nx + ny * ny
        return sqrt(sum) * max
    }

    /** JavaScript's sign: -1, 1, or the argument itself for ±0 and NaN. */
    fun sign(x: Double): Double = if (x > 0.0) 1.0 else if (x < 0.0) -1.0 else x

    /** `a || b` for a number: [b] when [a] is 0, -0 or NaN, else [a]. */
    fun or(a: Double, b: Double): Double = if (a == 0.0 || a.isNaN()) b else a

    /** A comparator's number as a sort sees it: NaN counts as 0. */
    fun order(d: Double): Int = if (d < 0.0) -1 else if (d > 0.0) 1 else 0

    /** `Object.is` for numbers: NaN is itself, and 0 is not -0. */
    fun same(a: Double, b: Double): Boolean = if (a.isNaN()) b.isNaN() else a == b && (a != 0.0 || (1.0 / a == 1.0 / b))

    /** JavaScript's two-argument min: NaN if either is NaN, and -0 over +0 (kotlin.math's is the same). */
    fun min(a: Double, b: Double): Double = kotlin.math.min(a, b)

    /** JavaScript's two-argument max: NaN if either is NaN, and +0 over -0 (kotlin.math's is the same). */
    fun max(a: Double, b: Double): Double = kotlin.math.max(a, b)
}

/** Compares two ints (node or edge indices): negative, zero or positive, like a JavaScript comparator. */
internal fun interface IntCompare {
    fun compare(a: Int, b: Int): Int
}

/**
 * Stable sorts of int arrays (indices) by a comparator. JavaScript's sort is stable, so for a
 * comparator that is a consistent order both give the order V8 gives; written out by hand, so the
 * Swift twin (whose own sort is not documented as stable) can be the same code.
 *
 * The two differ only for a comparator that is not a consistent order (one that calls an unset value
 * equal to everything, say), and each caller keeps the one its scenes were recorded with: [sort] for
 * the Pele layout and the families that sort with it, [mergeSort] for Gantt's task order (and, in
 * Swift, the git graph's branch order, which Kotlin sorts with sortedWith).
 */
internal object StableSort {
    /** Sorts `list[from until to]`: insertion sort on runs of 8, then bottom-up merges through a buffer. */
    fun sort(list: IntArray, from: Int, to: Int, cmp: IntCompare) {
        val count = to - from
        if (count < 2) return
        // Insertion sort on short runs, then bottom-up merges through a buffer.
        val run = 8
        var s = from
        while (s < to) {
            val end = if (s + run < to) s + run else to
            var i = s + 1
            while (i < end) {
                val item = list[i]
                var j = i - 1
                while (j >= s && cmp.compare(item, list[j]) < 0) {
                    list[j + 1] = list[j]
                    j--
                }
                list[j + 1] = item
                i++
            }
            s = end
        }
        if (count <= run) return
        var src = list.copyOfRange(from, to)
        var dst = IntArray(count)
        var width = run
        while (width < count) {
            var lo = 0
            while (lo < count) {
                val mid = if (lo + width < count) lo + width else count
                val end = if (lo + 2 * width < count) lo + 2 * width else count
                var i = lo
                var j = mid
                var k = lo
                while (i < mid && j < end) {
                    // Take from the right only when strictly before: ties keep their order.
                    if (cmp.compare(src[j], src[i]) < 0) {
                        dst[k] = src[j]
                        j++
                    } else {
                        dst[k] = src[i]
                        i++
                    }
                    k++
                }
                while (i < mid) {
                    dst[k] = src[i]
                    i++
                    k++
                }
                while (j < end) {
                    dst[k] = src[j]
                    j++
                    k++
                }
                lo = end
            }
            val t = src
            src = dst
            dst = t
            width *= 2
        }
        for (i in 0 until count) list[from + i] = src[i]
    }

    /** Sorts all of [order]: bottom-up merges from single items, taking from the right only when strictly before. */
    fun mergeSort(order: IntArray, compare: IntCompare) {
        val n = order.size
        if (n < 2) return
        val tmp = IntArray(n)
        var width = 1
        while (width < n) {
            var lo = 0
            while (lo < n) {
                val mid = minOf(lo + width, n)
                val hi = minOf(lo + 2 * width, n)
                var i = lo
                var j = mid
                var k = lo
                while (i < mid && j < hi) {
                    if (compare.compare(order[j], order[i]) < 0) tmp[k++] = order[j++] else tmp[k++] = order[i++]
                }
                while (i < mid) tmp[k++] = order[i++]
                while (j < hi) tmp[k++] = order[j++]
                lo += 2 * width
            }
            for (x in 0 until n) order[x] = tmp[x]
            width *= 2
        }
    }
}
