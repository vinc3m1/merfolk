package com.makeramen.merfolk.core

// JavaScript's String() of a number (ECMAScript's Number::toString with radix 10): the shortest
// decimal that reads back as the same double, the closest of those if there are several, written
// plainly when its exponent is from -7 to 20 and as `d.ddde+N` otherwise. Kotlin's and Swift's own
// conversions write other strings (`1.23456785E7`, `1e+20`), and the JVM's is not always shortest,
// so both cores work the digits out here: Burger and Dybvig's free-format algorithm ("Printing
// Floating-Point Numbers Quickly and Accurately", 1996) on small big integers, integers only.
// Internal. Port changes line by line to JsNumber.swift.

internal object JsNumber {
    /** `String(d)` in JavaScript. */
    fun string(d: Double): String {
        if (d.isNaN()) return "NaN"
        if (d == 0.0) return "0"
        if (d.isInfinite()) return if (d > 0.0) "Infinity" else "-Infinity"
        val negative = d < 0.0
        val a = if (negative) -d else d
        // An integer below 2^53 is its own shortest decimal, and below 10^21 JavaScript writes it plainly.
        if (a < 9007199254740992.0 && a == kotlin.math.floor(a)) return (if (negative) "-" else "") + a.toLong().toString()
        val out = StringBuilder()
        val n = shortest(a, out)
        return format(negative, out.toString(), n)
    }

    /**
     * JavaScript's `Number(s)` of a string (ECMAScript's StringToNumber): white space around it is
     * dropped, empty is 0, `Infinity` with an optional sign, a decimal with an optional sign, point and
     * exponent (`5`, `-2.5`, `.5`, `5.`, `1e3`), or `0x`, `0o`, `0b` digits without a sign; anything
     * else is NaN. A decimal is handed to the platform's correctly rounded reader in one fixed form
     * (`digits.digitsEexponent`), so both cores read the same double.
     */
    fun parse(s: String): Double {
        var a = 0
        var b = s.length
        while (a < b && CharClasses.isJsSpace(s[a])) a++
        while (b > a && CharClasses.isJsSpace(s[b - 1])) b--
        if (a == b) return 0.0
        if (b - a > 2 && s[a] == '0') {
            val radix = when (s[a + 1]) {
                'x', 'X' -> 16
                'o', 'O' -> 8
                'b', 'B' -> 2
                else -> 0
            }
            if (radix != 0) return radixInteger(s, a + 2, b, radix)
        }
        var i = a
        var negative = false
        if (s[i] == '+' || s[i] == '-') {
            negative = s[i] == '-'
            i++
        }
        if (b - i == 8 && s.regionMatches(i, "Infinity", 0, 8)) return if (negative) Double.NEGATIVE_INFINITY else Double.POSITIVE_INFINITY
        val intStart = i
        while (i < b && CharClasses.isDigit(s[i])) i++
        val intEnd = i
        var fracStart = i
        var fracEnd = i
        if (i < b && s[i] == '.') {
            i++
            fracStart = i
            while (i < b && CharClasses.isDigit(s[i])) i++
            fracEnd = i
        }
        if (intEnd == intStart && fracEnd == fracStart) return Double.NaN
        var exponent = 0
        if (i < b && (s[i] == 'e' || s[i] == 'E')) {
            i++
            var expNegative = false
            if (i < b && (s[i] == '+' || s[i] == '-')) {
                expNegative = s[i] == '-'
                i++
            }
            val d = i
            while (i < b && CharClasses.isDigit(s[i])) {
                // Past 99,999 the value is 0 or infinite whatever the digits; stop counting there.
                if (exponent < 99999) exponent = exponent * 10 + (s[i] - '0')
                if (exponent > 99999) exponent = 99999
                i++
            }
            if (i == d) return Double.NaN
            if (expNegative) exponent = -exponent
        }
        if (i != b) return Double.NaN
        val fixed = StringBuilder(b - a + 12)
        if (intEnd > intStart) fixed.append(s, intStart, intEnd) else fixed.append('0')
        fixed.append('.')
        if (fracEnd > fracStart) fixed.append(s, fracStart, fracEnd) else fixed.append('0')
        fixed.append('e').append(exponent)
        val v = fixed.toString().toDouble()
        return if (negative) -v else v
    }

    /**
     * JavaScript's `parseFloat(s)`: white space at the start is skipped, then the longest prefix that
     * is `Infinity` or a decimal (an optional sign, digits with an optional point, `.` and digits, an
     * optional exponent) is read as [parse] reads it, and the rest ignored: `12abc` is 12, `1e` is 1,
     * `1.5.5` is 1.5, `0x10` is 0. NaN when no prefix is a number (`abc`, `.`, `-`, empty).
     */
    fun parseFloat(s: String): Double {
        val n = s.length
        var i = 0
        while (i < n && CharClasses.isJsSpace(s[i])) i++
        var negative = false
        if (i < n && (s[i] == '+' || s[i] == '-')) {
            negative = s[i] == '-'
            i++
        }
        if (s.regionMatches(i, "Infinity", 0, 8)) return if (negative) Double.NEGATIVE_INFINITY else Double.POSITIVE_INFINITY
        val intStart = i
        while (i < n && CharClasses.isDigit(s[i])) i++
        val intEnd = i
        var fracStart = i
        var fracEnd = i
        if (i < n && s[i] == '.') {
            var j = i + 1
            while (j < n && CharClasses.isDigit(s[j])) j++
            // `1.` is a decimal; `.` alone is not.
            if (j > i + 1 || intEnd > intStart) {
                fracStart = i + 1
                fracEnd = j
                i = j
            }
        }
        if (intEnd == intStart && fracEnd == fracStart) return Double.NaN
        var exponent = 0
        if (i < n && (s[i] == 'e' || s[i] == 'E')) {
            var j = i + 1
            var expNegative = false
            if (j < n && (s[j] == '+' || s[j] == '-')) {
                expNegative = s[j] == '-'
                j++
            }
            val d = j
            var e = 0
            while (j < n && CharClasses.isDigit(s[j])) {
                if (e < 99999) e = e * 10 + (s[j] - '0')
                if (e > 99999) e = 99999
                j++
            }
            // An exponent with no digits is not part of the number.
            if (j > d) exponent = if (expNegative) -e else e
        }
        val fixed = StringBuilder(n + 12)
        if (intEnd > intStart) fixed.append(s, intStart, intEnd) else fixed.append('0')
        fixed.append('.')
        if (fracEnd > fracStart) fixed.append(s, fracStart, fracEnd) else fixed.append('0')
        fixed.append('e').append(exponent)
        val v = fixed.toString().toDouble()
        return if (negative) -v else v
    }

    /**
     * JavaScript's `parseInt(s)` with no radix (ECMAScript's parseInt): white space before it is
     * dropped, then an optional sign, then `0x` or `0X` for hexadecimal, then the longest run of digits
     * (anything after is ignored); NaN when there is none. `-0` is negative zero.
     */
    fun parseInt(s: String): Double {
        var i = 0
        val n = s.length
        while (i < n && CharClasses.isJsSpace(s[i])) i++
        var negative = false
        if (i < n && (s[i] == '+' || s[i] == '-')) {
            negative = s[i] == '-'
            i++
        }
        var radix = 10
        if (i + 1 < n && s[i] == '0' && (s[i + 1] == 'x' || s[i + 1] == 'X')) {
            radix = 16
            i += 2
        }
        val start = i
        while (i < n) {
            val c = s[i]
            val ok = if (radix == 10) CharClasses.isDigit(c) else CharClasses.isDigit(c) || c in 'a'..'f' || c in 'A'..'F'
            if (!ok) break
            i++
        }
        if (i == start) return Double.NaN
        val v = if (radix == 10) parse(s.substring(start, i)) else radixInteger(s, start, i, 16)
        return if (negative) -v else v
    }

    /**
     * The digits of [s] from [start] to [end] in [radix] (2, 8 or 16) as a double, rounded once to
     * the nearest (ties to even), as JavaScript reads `0x…`; NaN when one is not a digit.
     */
    private fun radixInteger(s: String, start: Int, end: Int, radix: Int): Double {
        val bitsPerDigit = when (radix) {
            16 -> 4
            8 -> 3
            else -> 1
        }
        // The significant bits, most significant first: the first 54 kept, then whether any later one is set.
        var top = 0L
        var bits = 0
        var sticky = false
        for (k in start until end) {
            val c = s[k]
            val d = when (c) {
                in '0'..'9' -> c - '0'
                in 'a'..'f' -> c - 'a' + 10
                in 'A'..'F' -> c - 'A' + 10
                else -> 99
            }
            if (d >= radix) return Double.NaN
            for (bit in bitsPerDigit - 1 downTo 0) {
                val one = (d shr bit) and 1
                if (bits == 0 && one == 0) continue
                if (bits < 54) top = top * 2 + one else if (one == 1) sticky = true
                bits++
            }
        }
        if (bits <= 53) return top.toDouble()
        // 54 bits kept: the last is the rounding bit.
        var mantissa = top shr 1
        val round = (top and 1L) == 1L
        if (round && (sticky || (mantissa and 1L) == 1L)) mantissa++
        var v = mantissa.toDouble()
        var shift = bits - 53
        while (shift > 0 && v != Double.POSITIVE_INFINITY) {
            v *= 2.0
            shift--
        }
        return v
    }

    /**
     * JavaScript's writing of the positive number 0.[digits] × 10^[n] ([digits] with no leading or
     * trailing zero), negated when [negative].
     */
    fun format(negative: Boolean, digits: String, n: Int): String {
        val d = digits
        val k = d.length
        val out = StringBuilder()
        if (negative) out.append('-')
        if (n in k..21) {
            out.append(d)
            for (z in 0 until n - k) out.append('0')
        } else if (n in 1..21) {
            out.append(d, 0, n).append('.').append(d, n, k)
        } else if (n in -5..0) {
            out.append("0.")
            for (z in 0 until -n) out.append('0')
            out.append(d)
        } else {
            val e = n - 1
            out.append(d[0])
            if (k > 1) out.append('.').append(d, 1, k)
            out.append('e').append(if (e >= 0) '+' else '-').append(if (e >= 0) e else -e)
        }
        return out.toString()
    }

    /** The shortest digits of the positive finite [v], closest on a tie, into [out]; returns n for 0.digits × 10^n. */
    private fun shortest(v: Double, out: StringBuilder): Int {
        val bits = v.toRawBits()
        val biased = ((bits ushr 52) and 0x7ff).toInt()
        val fraction = bits and 0xfffffffffffffL
        val f = if (biased == 0) fraction else fraction or (1L shl 52)
        val e = if (biased == 0) -1074 else biased - 1075
        // The neighbours are half an ulp away, a quarter below a power of two (but the smallest normal).
        val lowerCloser = fraction == 0L && biased > 1
        // Round half to even reads a decimal halfway to a neighbour as v when v's significand is even.
        val even = (f and 1L) == 0L
        // v = r / s; the decimals in (v - mMinus / s, v + mPlus / s) read back as v.
        val r: Big
        val s: Big
        val mPlus: Big
        val mMinus: Big
        if (e >= 0) {
            if (!lowerCloser) {
                r = Big.of(f).shl(e + 1)
                s = Big.of(2)
                mPlus = Big.of(1).shl(e)
                mMinus = Big.of(1).shl(e)
            } else {
                r = Big.of(f).shl(e + 2)
                s = Big.of(4)
                mPlus = Big.of(1).shl(e + 1)
                mMinus = Big.of(1).shl(e)
            }
        } else {
            if (!lowerCloser) {
                r = Big.of(f).shl(1)
                s = Big.of(1).shl(1 - e)
                mPlus = Big.of(1)
                mMinus = Big.of(1)
            } else {
                r = Big.of(f).shl(2)
                s = Big.of(1).shl(2 - e)
                mPlus = Big.of(2)
                mMinus = Big.of(1)
            }
        }
        // The smallest n with v + mPlus / s below 10^n (or at it, when that end does not read back as v).
        var n = 0
        while (true) {
            val c = Big.compare(Big.add(r, mPlus), s)
            if (if (even) c >= 0 else c > 0) {
                s.mulSmall(10)
                n++
            } else {
                break
            }
        }
        while (true) {
            val high = Big.add(r, mPlus)
            high.mulSmall(10)
            val c = Big.compare(high, s)
            if (if (even) c < 0 else c <= 0) {
                r.mulSmall(10)
                mPlus.mulSmall(10)
                mMinus.mulSmall(10)
                n--
            } else {
                break
            }
        }
        // One digit at a time, until the digits so far, or with the last one rounded up, read back as v.
        while (true) {
            r.mulSmall(10)
            mPlus.mulSmall(10)
            mMinus.mulSmall(10)
            var digit = 0
            while (Big.compare(r, s) >= 0) {
                r.sub(s)
                digit++
            }
            val cl = Big.compare(r, mMinus)
            val low = if (even) cl <= 0 else cl < 0
            val ch = Big.compare(Big.add(r, mPlus), s)
            val high = if (even) ch >= 0 else ch > 0
            if (!low && !high) {
                out.append('0' + digit)
                continue
            }
            if (low && !high) {
                out.append('0' + digit)
            } else if (!low) {
                out.append('0' + digit + 1)
            } else {
                // Both read back as v: the closer, or the even one when v is halfway.
                val twice = Big.add(r, r)
                val c = Big.compare(twice, s)
                val up = c > 0 || (c == 0 && digit % 2 == 1)
                out.append('0' + if (up) digit + 1 else digit)
            }
            break
        }
        return n
    }

    /** A non-negative big integer: 32-bit limbs, least significant first, no high zero limbs. */
    private class Big(var limbs: IntArray, var size: Int) {
        /** This × 2^[bits]. */
        fun shl(bits: Int): Big {
            val words = bits / 32
            val rest = bits % 32
            val out = IntArray(size + words + 1)
            for (i in 0 until size) {
                val v = (limbs[i].toLong() and MASK) shl rest
                out[i + words] = out[i + words] or (v and MASK).toInt()
                out[i + words + 1] = (v ushr 32).toInt()
            }
            return Big(out, trimmed(out, out.size))
        }

        /** This × [m], in place. */
        fun mulSmall(m: Int) {
            var carry = 0L
            for (i in 0 until size) {
                val v = (limbs[i].toLong() and MASK) * m + carry
                limbs[i] = (v and MASK).toInt()
                carry = v ushr 32
            }
            if (carry != 0L) {
                if (size == limbs.size) limbs = limbs.copyOf(size * 2 + 1)
                limbs[size] = carry.toInt()
                size++
            }
        }

        /** This − [b], in place; [b] is at most this. */
        fun sub(b: Big) {
            var borrow = 0L
            for (i in 0 until size) {
                val bv = if (i < b.size) b.limbs[i].toLong() and MASK else 0L
                var v = (limbs[i].toLong() and MASK) - bv - borrow
                if (v < 0L) {
                    v += 1L shl 32
                    borrow = 1L
                } else {
                    borrow = 0L
                }
                limbs[i] = v.toInt()
            }
            size = trimmed(limbs, size)
        }

        companion object {
            const val MASK = 0xffffffffL

            fun of(v: Long): Big {
                val out = intArrayOf((v and MASK).toInt(), (v ushr 32).toInt())
                return Big(out, trimmed(out, 2))
            }

            fun trimmed(limbs: IntArray, size: Int): Int {
                var n = size
                while (n > 0 && limbs[n - 1] == 0) n--
                return n
            }

            fun add(a: Big, b: Big): Big {
                val n = if (a.size > b.size) a.size else b.size
                val out = IntArray(n + 1)
                var carry = 0L
                for (i in 0 until n) {
                    val av = if (i < a.size) a.limbs[i].toLong() and MASK else 0L
                    val bv = if (i < b.size) b.limbs[i].toLong() and MASK else 0L
                    val v = av + bv + carry
                    out[i] = (v and MASK).toInt()
                    carry = v ushr 32
                }
                out[n] = carry.toInt()
                return Big(out, trimmed(out, n + 1))
            }

            fun compare(a: Big, b: Big): Int {
                if (a.size != b.size) return if (a.size < b.size) -1 else 1
                for (i in a.size - 1 downTo 0) {
                    val av = a.limbs[i].toLong() and MASK
                    val bv = b.limbs[i].toLong() and MASK
                    if (av != bv) return if (av < bv) -1 else 1
                }
                return 0
            }
        }
    }
}
