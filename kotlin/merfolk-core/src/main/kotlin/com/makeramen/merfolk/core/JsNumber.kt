package com.makeramen.merfolk.core

// JavaScript's String() of a number (ECMAScript's Number::toString with radix 10): the shortest
// decimal that reads back as the same double, the closest of those if there are several, written
// plainly when its exponent is from -7 to 20 and as `d.ddde+N` otherwise. Kotlin's and Swift's own
// conversions write other strings (`1.23456785E7`, `1e+20`), and the JVM's is not always shortest,
// so both cores work the digits out here: Burger and Dybvig's free-format algorithm ("Printing
// Floating-Point Numbers Quickly and Accurately", 1996) on small big integers, integers only.
// Internal. Port changes line by line to JsNumber.swift.

internal object JsNumber {
    /**
     * `Number(text)` in JavaScript (ECMAScript's StringToNumber), or null where that is NaN: white
     * space trimmed as JavaScript trims it, empty is 0, `Infinity` with an optional sign, a decimal
     * literal correctly rounded, and `0x`, `0o` and `0b` integers, except that one past 2^53 is null
     * (merfolk does not round those).
     */
    fun parse(text: String): Double? {
        var s = 0
        var e = text.length
        while (s < e && isSpace(text[s].code)) s++
        while (e > s && isSpace(text[e - 1].code)) e--
        if (s == e) return 0.0
        if (e - s > 2 && text[s] == '0') {
            val base = when (text[s + 1]) {
                'x', 'X' -> 16
                'o', 'O' -> 8
                'b', 'B' -> 2
                else -> 0
            }
            if (base != 0) {
                var v = 0L
                for (i in s + 2 until e) {
                    val d = digit(text[i].code)
                    if (d < 0 || d >= base) return null
                    v = v * base + d
                    if (v > 9007199254740992L) return null
                }
                return v.toDouble()
            }
        }
        var i = s
        if (text[i] == '+' || text[i] == '-') i++
        if (e - i == 8 && text.regionMatches(i, "Infinity", 0, 8)) {
            return if (text[s] == '-') Double.NEGATIVE_INFINITY else Double.POSITIVE_INFINITY
        }
        var digits = 0
        while (i < e && text[i] in '0'..'9') {
            i++
            digits++
        }
        if (i < e && text[i] == '.') {
            i++
            while (i < e && text[i] in '0'..'9') {
                i++
                digits++
            }
        }
        if (digits == 0) return null
        if (i < e && (text[i] == 'e' || text[i] == 'E')) {
            i++
            if (i < e && (text[i] == '+' || text[i] == '-')) i++
            val x = i
            while (i < e && text[i] in '0'..'9') i++
            if (i == x) return null
        }
        if (i != e) return null
        return text.substring(s, e).toDouble()
    }

    /** JavaScript's StrWhiteSpaceChar: its white space and line terminators. */
    private fun isSpace(c: Int): Boolean =
        c in 0x09..0x0D || c == 0x20 || c == 0xA0 || c == 0x1680 || c in 0x2000..0x200A || c == 0x2028 ||
            c == 0x2029 || c == 0x202F || c == 0x205F || c == 0x3000 || c == 0xFEFF

    private fun digit(c: Int): Int = when (c) {
        in 0x30..0x39 -> c - 0x30
        in 0x41..0x46 -> c - 0x41 + 10
        in 0x61..0x66 -> c - 0x61 + 10
        else -> -1
    }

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
