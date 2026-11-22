package com.makeramen.merfolk.core.layout.pele

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sqrt

// The JavaScript number and array behaviour that the Pele port relies on, so that it computes what
// Pele computes in V8, to the bit. Internal. Port changes line by line to the Swift twin (next step).
//
// Arithmetic and sqrt only (tools/check-float-ops.sh). kotlin.math min, max, abs and floor already
// behave as JavaScript's do on NaN and on signed zeros; the Swift twin needs its own min and max,
// since Swift.min and Swift.max do not.

/** JavaScript's rounding and two-argument hypot, as V8 computes them. */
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
}

/** Compares two ints (node or edge indices): negative, zero or positive, like a JavaScript comparator. */
internal fun interface IntCompare {
    fun compare(a: Int, b: Int): Int
}

/**
 * A stable sort of `list[from until to]`. JavaScript's sort is stable and every comparator the port
 * passes is a consistent order, so this gives the order V8 gives. A merge sort written out by hand,
 * so the Swift twin (whose own sort is not documented as stable) can be the same code.
 */
internal object StableSort {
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

    fun sort(list: IntList, cmp: IntCompare) {
        sort(list.items, 0, list.size, cmp)
    }
}

/** A growable list of ints: JavaScript's `number[]` where it holds indices. */
internal class IntList(capacity: Int = 8) {
    var items: IntArray = IntArray(if (capacity < 1) 1 else capacity)
        private set
    var size: Int = 0
        private set

    operator fun get(i: Int): Int {
        if (i >= size) throw IndexOutOfBoundsException("index $i, size $size")
        return items[i]
    }

    operator fun set(i: Int, v: Int) {
        if (i >= size) throw IndexOutOfBoundsException("index $i, size $size")
        items[i] = v
    }

    fun add(v: Int) {
        if (size == items.size) items = items.copyOf(items.size * 2)
        items[size] = v
        size++
    }

    fun removeLast(): Int {
        size--
        return items[size]
    }

    fun last(): Int = get(size - 1)

    fun clear() {
        size = 0
    }

    fun isEmpty(): Boolean = size == 0

    fun toArray(): IntArray = items.copyOf(size)
}

/** A growable list of doubles: JavaScript's `number[]` where it holds coordinates. */
internal class DoubleList(capacity: Int = 8) {
    var items: DoubleArray = DoubleArray(if (capacity < 1) 1 else capacity)
        private set
    var size: Int = 0
        private set

    operator fun get(i: Int): Double {
        if (i >= size) throw IndexOutOfBoundsException("index $i, size $size")
        return items[i]
    }

    operator fun set(i: Int, v: Double) {
        if (i >= size) throw IndexOutOfBoundsException("index $i, size $size")
        items[i] = v
    }

    fun add(v: Double) {
        if (size == items.size) items = items.copyOf(items.size * 2)
        items[size] = v
        size++
    }

    /** `list[i] = v` in JavaScript, where i may be the length: then the list grows by one. */
    fun put(i: Int, v: Double) {
        if (i == size) add(v) else set(i, v)
    }

    fun removeLast(): Double {
        size--
        return items[size]
    }

    fun clear() {
        size = 0
    }

    fun toArray(): DoubleArray = items.copyOf(size)
}
