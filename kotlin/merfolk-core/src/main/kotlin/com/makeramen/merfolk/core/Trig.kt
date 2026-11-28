package com.makeramen.merfolk.core

import kotlin.math.floor

// Sine, cosine and tangent of a fraction of a turn without transcendental maths, for the families
// that draw angles: the pie chart's slices, the radar chart's axes and the xy chart's turned labels.
// Internal. Port changes line by line to Trig.swift. Arithmetic and floor only
// (tools/check-float-ops.sh).
//
// Mermaid draws with JavaScript's sine and cosine, which differ between platforms in the last
// bit; merfolk's two cores must agree to the bit. So angles are kept in turns, and the sine and cosine
// of a turn are computed with + - * / only: the turn is reduced to an eighth of a circle exactly (a
// power-of-two multiply and a floor), and two Taylor polynomials with fixed coefficients (1/3!, 1/5!,
// … 1/17! and 1/2!, … 1/16!, each the quotient of two exact integers) are evaluated in Horner form,
// the same operations in the same order in both languages. On an eighth of a circle the first term
// left out is below 2^-60, so the results are the correctly rounded ones to within an ulp or two.

/** Sine, cosine and tangent of a fraction of a turn, in arithmetic only (see the file comment). */
internal object Trig {
    private const val HALF_PI = 1.5707963267948966

    private val S1 = -1.0 / 6.0
    private val S2 = 1.0 / 120.0
    private val S3 = -1.0 / 5040.0
    private val S4 = 1.0 / 362880.0
    private val S5 = -1.0 / 39916800.0
    private val S6 = 1.0 / 6227020800.0
    private val S7 = -1.0 / 1307674368000.0
    private val S8 = 1.0 / 355687428096000.0

    private val C1 = -1.0 / 2.0
    private val C2 = 1.0 / 24.0
    private val C3 = -1.0 / 720.0
    private val C4 = 1.0 / 40320.0
    private val C5 = -1.0 / 3628800.0
    private val C6 = 1.0 / 479001600.0
    private val C7 = -1.0 / 87178291200.0
    private val C8 = 1.0 / 20922789888000.0

    /** sin x for |x| ≤ π/4. */
    private fun kernelSin(x: Double): Double {
        val x2 = x * x
        return x + x * x2 * (S1 + x2 * (S2 + x2 * (S3 + x2 * (S4 + x2 * (S5 + x2 * (S6 + x2 * (S7 + x2 * S8)))))))
    }

    /** cos x for |x| ≤ π/4. */
    private fun kernelCos(x: Double): Double {
        val x2 = x * x
        return 1.0 + x2 * (C1 + x2 * (C2 + x2 * (C3 + x2 * (C4 + x2 * (C5 + x2 * (C6 + x2 * (C7 + x2 * C8)))))))
    }

    /** The sine of [t] turns (2π [t] radians), for a finite [t]. */
    fun sinTurn(t: Double): Double = sincos(t, true)

    /** The cosine of [t] turns, for a finite [t]. */
    fun cosTurn(t: Double): Double = sincos(t, false)

    /**
     * The sine (index 0) and cosine (index 1) of [num]/[den] turns, for [num] at least 0 and [den] above
     * 0, as a radar chart's axes need them: the quarter turn counted exactly in whole numbers
     * (`4 num / den`), how far into it as one correctly rounded division (`(4 num mod den) / den`), so a
     * multiple of a quarter turn is exactly 0 or ±1 and equal fractions give equal results.
     */
    fun sinCosFraction(num: Int, den: Int): DoubleArray {
        if (den <= 0 || num < 0) return doubleArrayOf(0.0, 1.0)
        val q4 = 4L * num.toLong()
        val quadrant = ((q4 / den.toLong()) % 4L).toInt()
        val f = (q4 % den.toLong()).toDouble() / den.toDouble()
        return doubleArrayOf(fromQuarter(quadrant, f, true), fromQuarter(quadrant, f, false))
    }

    private fun sincos(t: Double, sine: Boolean): Double {
        // The quarter turn t falls in, and how far into it (both exact: 4t is a power-of-two multiply).
        val u = t * 4.0
        val q = floor(u)
        val f = u - q
        var quadrant = (q - floor(q / 4.0) * 4.0).toInt()
        if (quadrant < 0) quadrant += 4
        return fromQuarter(quadrant, f, sine)
    }

    /** The sine or cosine of [quadrant] quarter turns and [f] of the next. */
    private fun fromQuarter(quadrant: Int, f: Double, sine: Boolean): Double {
        val s: Double
        val c: Double
        if (f <= 0.5) {
            val x = f * HALF_PI
            s = kernelSin(x)
            c = kernelCos(x)
        } else {
            // The sine of a quarter turn less x is the cosine of x: the rest of the quarter is under an eighth.
            val x = (1.0 - f) * HALF_PI
            s = kernelCos(x)
            c = kernelSin(x)
        }
        return when (quadrant) {
            0 -> if (sine) s else c
            1 -> if (sine) c else -s
            2 -> if (sine) -s else -c
            else -> if (sine) -c else s
        }
    }

    /** The tangent of [t] turns, for |[t]| ≤ 1/32 (a quarter of a piece of arc). */
    fun tanTurn(t: Double): Double = sinTurn(t) / cosTurn(t)
}
