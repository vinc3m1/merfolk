package com.makeramen.merfolk.core

// The XY chart's scales: d3's tick, linear and band arithmetic. Internal. Port changes line by line to
// XyChartScale.swift. Arithmetic, floor and the correctly rounded decimal parse only
// (tools/check-float-ops.sh).
//
// Mermaid 12.2.0's axes (diagrams/xychart/chartBuilder/components/axis/) use d3's scaleLinear and
// scaleBand; these are their sums as d3-scale 4.0.3 and d3-array 3.2.5 compute them (ISC, Copyright
// 2010-2023 Mike Bostock; see THIRD_PARTY_NOTICES.md): `ticks(start, stop, 10)` (tickSpec), the
// linear scale's `bimap` (`r0 * (1 - t) + r1 * t`, with the ends swapped for a descending domain) and
// the band scale's `rescale` with `paddingInner(1)`, `paddingOuter(0)` and `align(0.5)`.
//
// d3's tickSpec takes the floor of the step's base-10 logarithm, which no IEEE operation gives exactly. merfolk
// takes the largest power of ten, as JavaScript parses `1e<k>`, that is not above the step: the same
// power but for a step within a few units in the last place below a power of ten, where V8's
// logarithm rounds up. There d3's power is one more and its `error` (`step / 10^power`) just under 1
// instead of just under 10, so the factor is 1 instead of 10 and the increment `10^power * factor`
// the same number: below 10^22 both products are exact, so the ticks are the same. V8's power of ten
// is the correctly rounded 10^k for every k, as the parse is.

internal object XyChartScale {
    private val E10 = sqrt(50.0)
    private val E5 = sqrt(10.0)
    private val E2 = sqrt(2.0)

    /** 10^k for k from -324 to 309, as JavaScript parses `1e<k>`: 0 at the bottom, Infinity at the top. */
    private val POWERS = DoubleArray(634) { ("1e" + (it - 324)).toDouble() }

    /** JavaScript's 10 to the power [k]: the correctly rounded 10^k (0 below the smallest subnormal, Infinity above the largest double). */
    fun powerOfTen(k: Int): Double = if (k < -324) 0.0 else if (k > 309) Double.POSITIVE_INFINITY else POWERS[k + 324]

    /** The floor of [x]'s base-10 logarithm as V8 computes it, for a finite [x] above 0, as described above. */
    fun decade(x: Double): Int {
        var lo = -324
        var hi = 309
        // The largest k with 10^k <= x: 10^-324 is 0 and 10^309 is Infinity, so the answer is inside.
        while (hi - lo > 1) {
            val mid = (lo + hi) / 2
            if (powerOfTen(mid) <= x) lo = mid else hi = mid
        }
        return lo
    }

    /** JavaScript's rounding to a whole number: the nearest integer, a half rounded up. */
    fun jsRound(x: Double): Double {
        val r = floor(x)
        return if (x - r >= 0.5) r + 1.0 else r
    }

    /** d3's `ticks(start, stop, count)`: the tick values, in the domain's order. Empty for a domain that is not finite. */
    fun ticks(start: Double, stop: Double, count: Double): List<Double> {
        if (!(count > 0.0)) return emptyList()
        if (start == stop) return listOf(start)
        if (start.isNaN() || stop.isNaN() || start.isInfinite() || stop.isInfinite()) return emptyList()
        val reverse = stop < start
        val spec = (if (reverse) tickSpec(stop, start, count) else tickSpec(start, stop, count)) ?: return emptyList()
        val i1 = spec[0]
        val i2 = spec[1]
        val inc = spec[2]
        if (!(i2 >= i1)) return emptyList()
        val span = i2 - i1 + 1.0
        if (!(span <= MAX_TICKS.toDouble())) return emptyList()
        val n = span.toInt()
        val out = ArrayList<Double>(n)
        for (i in 0 until n) {
            val k = i.toDouble()
            out.add(
                if (reverse) {
                    if (inc < 0.0) (i2 - k) / -inc else (i2 - k) * inc
                } else {
                    if (inc < 0.0) (i1 + k) / -inc else (i1 + k) * inc
                },
            )
        }
        return out
    }

    /** d3's tickSpec: i1, i2 and the increment (negative: its inverse). Null where it is not finite. */
    private fun tickSpec(start: Double, stop: Double, count: Double): DoubleArray? {
        var c = count
        while (true) {
            val step = (stop - start) / (if (c > 0.0) c else 0.0)
            if (!(step > 0.0) || step.isInfinite()) return null
            val power = decade(step)
            val error = step / powerOfTen(power)
            val factor = if (error >= E10) 10.0 else if (error >= E5) 5.0 else if (error >= E2) 2.0 else 1.0
            var i1: Double
            var i2: Double
            var inc: Double
            if (power < 0) {
                inc = powerOfTen(-power) / factor
                i1 = jsRound(start * inc)
                i2 = jsRound(stop * inc)
                if (i1 / inc < start) ++i1
                if (i2 / inc > stop) --i2
                inc = -inc
            } else {
                inc = powerOfTen(power) * factor
                i1 = jsRound(start / inc)
                i2 = jsRound(stop / inc)
                if (i1 * inc < start) ++i1
                if (i2 * inc > stop) --i2
            }
            if (i2 < i1 && 0.5 <= c && c < 2.0) {
                c *= 2.0
                continue
            }
            return doubleArrayOf(i1, i2, inc)
        }
    }

    /**
     * d3's scaleLinear with domain [[d0], [d1]] and range [[r0], [r1]] at [x] (bimap with
     * interpolateNumber): null for a NaN [x], as d3 gives `unknown`.
     */
    fun linear(d0: Double, d1: Double, r0: Double, r1: Double, x: Double): Double? {
        if (x.isNaN()) return null
        val a: Double
        val b: Double
        val ra: Double
        val rb: Double
        if (d1 < d0) {
            a = d1
            b = d0
            ra = r1
            rb = r0
        } else {
            a = d0
            b = d1
            ra = r0
            rb = r1
        }
        val span = b - a
        val t = if (span.isNaN()) Double.NaN else if (span != 0.0) (x - a) / span else 0.5
        return ra * (1.0 - t) + rb * t
    }

    /**
     * d3's scaleBand over [domain] (each value once, in first-seen order) and range [[r0], [r1]] with
     * paddingInner 1, paddingOuter 0 and align 0.5: each value's position, by value.
     */
    fun band(domain: List<String>, r0: Double, r1: Double): HashMap<String, Double> {
        val index = LinkedHashMap<String, Int>()
        for (v in domain) if (!index.containsKey(v)) index[v] = index.size
        val n = index.size.toDouble()
        val reverse = r1 < r0
        var start = if (reverse) r1 else r0
        val stop = if (reverse) r0 else r1
        val step = (stop - start) / (if (n - 1.0 > 1.0) n - 1.0 else 1.0)
        start += (stop - start - step * (n - 1.0)) * 0.5
        val out = HashMap<String, Double>()
        val count = index.size
        for ((value, i) in index) {
            val k = if (reverse) count - 1 - i else i
            out[value] = start + step * k.toDouble()
        }
        return out
    }

    /** More ticks than d3 ever makes for a count of 10; a domain that would give more has none. */
    private const val MAX_TICKS = 1000

    private fun sqrt(x: Double): Double = kotlin.math.sqrt(x)

    private fun floor(x: Double): Double = kotlin.math.floor(x)
}
