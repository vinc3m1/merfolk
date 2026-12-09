package com.makeramen.merfolk.core

// d3-format's `format(specifier)` in its default locale (en-US: `.` decimal, `,` thousands in groups
// of three, `$` currency, `−` minus), and the JavaScript number-to-string conversions it calls
// (toFixed, toExponential, toPrecision, toString with a radix, toLocaleString for an integer of 10^21
// or more), worked out from the exact value of the double so both cores write the same digits.
// Internal. Port changes line by line to D3Format.swift. Arithmetic only (tools/check-float-ops.sh).
//
// Ported from d3/d3-format@3.1.3 (src/formatSpecifier.js, formatDecimal.js, formatGroup.js,
// formatPrefixAuto.js, formatRounded.js, formatTrim.js, formatTypes.js, locale.js; ISC License,
// Copyright 2010-2026 Mike Bostock); see THIRD_PARTY_NOTICES.md. The treemap's value labels use it
// (Mermaid's `treemap.valueFormat`).

/**
 * One parsed d3-format specifier, `[[fill]align][sign][symbol][0][width][,][.precision][~][type]`,
 * ready to format numbers as d3's `format(specifier)` does. [parse] gives null where d3 throws
 * `invalid format`.
 */
internal class D3Format private constructor(
    private val fill: String,
    private val align: Char,
    private val sign: Char,
    private val comma: Boolean,
    private val zero: Boolean,
    private val width: Int,
    private val precision: Int,
    private val trim: Boolean,
    private val type: Char,
    private val prefix: String,
    private val suffix: String,
) {
    /** `format(value)`: [value] as the specifier writes it. */
    fun format(value: Double): String {
        var valuePrefix = prefix
        var valueSuffix = suffix
        var body: String
        if (type == 'c') {
            valueSuffix = JsNumber.string(value) + valueSuffix
            body = ""
        } else {
            // -0 is not less than 0, but 1 / -0 is.
            var negative = value < 0.0 || 1.0 / value < 0.0
            body = if (value.isNaN()) "NaN" else formatType(kotlin.math.abs(value))
            if (trim) body = trimZeros(body)
            // A negative value that rounds to zero hides its sign, unless an explicit `+` asks for one.
            if (negative && JsNumber.parse(body) == 0.0 && sign != '+') negative = false
            valuePrefix = (if (negative) (if (sign == '(') "(" else MINUS) else if (sign == '-' || sign == '(') "" else sign.toString()) + valuePrefix
            val si = if (type == 's' && !JsNumber.parse(body).isNaN() && prefixExponent != NO_PREFIX) PREFIXES[8 + prefixExponent / 3] else ""
            valueSuffix = si + valueSuffix + if (negative && sign == '(') ")" else ""
            // The integer part, which may be grouped, and the fraction or exponent after it.
            if (MAYBE_SUFFIX.indexOf(type) >= 0) {
                for (i in body.indices) {
                    val c = body[i]
                    if (c < '0' || c > '9') {
                        valueSuffix = (if (c == '.') "." + body.substring(i + 1) else body.substring(i)) + valueSuffix
                        body = body.substring(0, i)
                        break
                    }
                }
            }
        }
        if (comma && !zero) body = group(body, Int.MAX_VALUE)
        val length = valuePrefix.length + body.length + valueSuffix.length
        var padding = if (width != NO_WIDTH && length < width) repeat(fill, width - length) else ""
        if (comma && zero) {
            body = group(padding + body, if (padding.isNotEmpty()) width - valueSuffix.length else Int.MAX_VALUE)
            padding = ""
        }
        return when (align) {
            '<' -> valuePrefix + body + valueSuffix + padding
            '=' -> valuePrefix + padding + body + valueSuffix
            '^' -> {
                val half = padding.length shr 1
                padding.substring(0, half) + valuePrefix + body + valueSuffix + padding.substring(half)
            }
            else -> padding + valuePrefix + body + valueSuffix
        }
    }

    /** d3's `formatPrefixAuto` sets this for the `s` suffix: the SI exponent, or [NO_PREFIX]. */
    private var prefixExponent = NO_PREFIX

    /** formatTypes[type](x, precision) for the non-negative [x]. */
    private fun formatType(x: Double): String = when (type) {
        '%' -> toFixed(x * 100.0, precision)
        'b' -> toRadix(Js.round(x), 2)
        'd' -> formatDecimal(x)
        'e' -> toExponential(x, precision)
        'f' -> toFixed(x, precision)
        'g' -> toPrecision(x, precision)
        'o' -> toRadix(Js.round(x), 8)
        'p' -> formatRounded(x * 100.0, precision)
        'r' -> formatRounded(x, precision)
        's' -> formatPrefixAuto(x, precision)
        'X' -> toRadix(Js.round(x), 16).uppercase()
        'x' -> toRadix(Js.round(x), 16)
        else -> toPrecision(x, precision)
    }

    /** d3's formatPrefixAuto: [x] with [p] significant digits scaled to an SI prefix (`1.23` and `k`). */
    private fun formatPrefixAuto(x: Double, p: Int): String {
        val d = decimalParts(x, p)
        if (d == null) {
            prefixExponent = NO_PREFIX
            return toPrecision(x, p)
        }
        val coefficient = d.digits
        val exponent = d.exponent
        var e = floorDiv3(exponent)
        if (e < -8) e = -8
        if (e > 8) e = 8
        prefixExponent = e * 3
        val i = exponent - prefixExponent + 1
        val n = coefficient.length
        return when {
            i == n -> coefficient
            i > n -> coefficient + repeat("0", i - n)
            i > 0 -> coefficient.substring(0, i) + "." + coefficient.substring(i)
            else -> "0." + repeat("0", -i) + (decimalParts(x, if (p + i - 1 > 0) p + i - 1 else 0)?.digits ?: "")
        }
    }

    /** d3's formatRounded: [x] rounded to [p] significant digits, written without an exponent. */
    private fun formatRounded(x: Double, p: Int): String {
        val d = decimalParts(x, p) ?: return JsNumber.string(x)
        val coefficient = d.digits
        val exponent = d.exponent
        return when {
            exponent < 0 -> "0." + repeat("0", -exponent - 1) + coefficient
            coefficient.length > exponent + 1 -> coefficient.substring(0, exponent + 1) + "." + coefficient.substring(exponent + 1)
            else -> coefficient + repeat("0", exponent - coefficient.length + 1)
        }
    }

    internal companion object {
        private const val NO_WIDTH = -1
        private const val NO_PREFIX = Int.MIN_VALUE

        /** The longest width merfolk pads to: d3 would build a string of any width. */
        const val MAX_WIDTH = 1000

        /** d3's default locale's minus sign, U+2212. */
        private const val MINUS = "−"

        private const val TYPES = "%bcdefgoprsXx"
        private const val MAYBE_SUFFIX = "defgprs%"
        private val PREFIXES = arrayOf("y", "z", "a", "f", "p", "n", "µ", "m", "", "k", "M", "G", "T", "P", "E", "Z", "Y")

        /**
         * d3's `format(specifier)` in its default locale, or null where d3 throws (`invalid format`:
         * the specifier does not match d3's pattern) and where merfolk declines a width over
         * [MAX_WIDTH].
         */
        fun parse(specifier: String): D3Format? {
            val m = Specifier.match(specifier) ?: return null
            var comma = m.comma
            var type = m.type
            var precision = m.precision
            var trim = m.trim
            var fill = m.fill
            var align = m.align
            var zero = m.zero
            if (m.width != NO_WIDTH && m.width > MAX_WIDTH) return null
            // `n` is `,g`; an empty or unknown type is `.12~g`.
            if (type == 'n') {
                comma = true
                type = 'g'
            } else if (type == ' ' || TYPES.indexOf(type) < 0) {
                if (precision < 0) precision = 12
                trim = true
                type = 'g'
            }
            if (zero || (fill == "0" && align == '=')) {
                zero = true
                fill = "0"
                align = '='
            }
            val prefix = if (m.symbol == '$') "$" else if (m.symbol == '#' && "boxX".indexOf(type) >= 0) "0" + type.lowercaseChar() else ""
            val suffix = if (m.symbol == '$') "" else if (type == '%' || type == 'p') "%" else ""
            precision = if (precision < 0) {
                6
            } else if ("gprs".indexOf(type) >= 0) {
                if (precision < 1) 1 else if (precision > 21) 21 else precision
            } else {
                if (precision > 20) 20 else precision
            }
            return D3Format(fill, align, m.sign, comma, zero, m.width, precision, trim, type, prefix, suffix)
        }

        /** [n] copies of [s]. */
        private fun repeat(s: String, n: Int): String {
            val out = StringBuilder(s.length * (if (n > 0) n else 0))
            for (k in 0 until n) out.append(s)
            return out.toString()
        }

        /** The floor of e / 3, for an integer e. */
        private fun floorDiv3(e: Int): Int = if (e >= 0) e / 3 else -((-e + 2) / 3)

        /** d3's formatGroup for groups of three and `,`, with its [width] (Int.MAX_VALUE for Infinity). */
        fun group(value: String, width: Int): String {
            var i = value.length
            val parts = ArrayList<String>()
            var g = 3
            var length = 0
            while (i > 0 && g > 0) {
                if (width != Int.MAX_VALUE && length + g + 1 > width) g = if (width - length > 1) width - length else 1
                i -= g
                parts.add(value.substring(if (i > 0) i else 0, i + g))
                length += g + 1
                if (width != Int.MAX_VALUE && length > width) break
                g = 3
            }
            val out = StringBuilder()
            for (k in parts.indices.reversed()) {
                if (k != parts.size - 1) out.append(',')
                out.append(parts[k])
            }
            return out.toString()
        }

        /** d3's formatTrim: insignificant zeros after the point removed (`1.2000k` is `1.2k`). */
        fun trimZeros(s: String): String {
            val n = s.length
            var i0 = -1
            var i1 = -1
            var i = 1
            while (i < n) {
                val c = s[i]
                if (c == '.') {
                    i0 = i
                    i1 = i
                } else if (c == '0') {
                    if (i0 == 0) i0 = i
                    i1 = i
                } else {
                    // `+s[i]` is 0 or NaN for anything but 1 to 9.
                    if (c < '1' || c > '9') break
                    if (i0 > 0) i0 = 0
                }
                i++
            }
            return if (i0 > 0) s.substring(0, i0) + s.substring(i1 + 1) else s
        }

        // ---- JavaScript's number conversions, for a non-negative x ----

        /** `x.toFixed(f)`: [f] digits after the point, a half rounded up, as written plainly below 10^21. */
        fun toFixed(x: Double, f: Int): String {
            if (x.isNaN()) return "NaN"
            if (x.isInfinite() || x >= 1e21) return JsNumber.string(x)
            val e = ExactDecimal.of(x)
            // The integer n nearest x × 10^f, a half up, as digits.
            val n = e.roundedAt(e.point + f)
            val digits = if (n.isEmpty()) "0" else n
            if (f == 0) return digits
            val padded = if (digits.length <= f) repeat("0", f + 1 - digits.length) + digits else digits
            return padded.substring(0, padded.length - f) + "." + padded.substring(padded.length - f)
        }

        /** `x.toExponential(f)`: one digit, [f] after the point, then `e+N` or `e-N`; [f] below 0 is `toExponential()`. */
        fun toExponential(x: Double, f: Int): String {
            if (x.isNaN()) return "NaN"
            if (x.isInfinite()) return "Infinity"
            val parts = exponentialParts(x, f) ?: return if (f <= 0) "0e+0" else "0." + repeat("0", f) + "e+0"
            val d = parts.digits
            val out = StringBuilder()
            out.append(d[0])
            if (d.length > 1) out.append('.').append(d, 1, d.length)
            out.append('e').append(if (parts.exponent >= 0) '+' else '-').append(if (parts.exponent >= 0) parts.exponent else -parts.exponent)
            return out.toString()
        }

        /** `x.toPrecision(p)`: [p] significant digits, with an exponent below 10^-6 and from 10^p on. */
        fun toPrecision(x: Double, p: Int): String {
            if (x.isNaN()) return "NaN"
            if (x.isInfinite()) return "Infinity"
            if (x == 0.0) return if (p == 1) "0" else "0." + repeat("0", p - 1)
            val parts = exponentialParts(x, p - 1) ?: return "0"
            val d = parts.digits
            val e = parts.exponent
            if (e < -6 || e >= p) {
                val out = StringBuilder()
                out.append(d[0])
                if (p > 1) out.append('.').append(d, 1, d.length)
                out.append('e').append(if (e >= 0) '+' else '-').append(if (e >= 0) e else -e)
                return out.toString()
            }
            if (e == p - 1) return d
            if (e >= 0) return d.substring(0, e + 1) + "." + d.substring(e + 1)
            return "0." + repeat("0", -(e + 1)) + d
        }

        /**
         * The digits and exponent `x.toExponential(f)` writes for a positive finite [x]: [f] + 1
         * significant digits, a half rounded up, or with [f] below 0 the shortest that read back as [x];
         * null for 0.
         */
        private fun exponentialParts(x: Double, f: Int): Parts? {
            if (x == 0.0) return null
            if (f < 0) {
                val out = StringBuilder()
                val n = JsNumber.shortest(x, out)
                return Parts(out.toString(), n - 1)
            }
            val e = ExactDecimal.of(x)
            val n = e.roundedAt(f + 1)
            // A carry (9.99 to 10.0) makes one digit more and moves the exponent up.
            return if (n.length > f + 1) Parts(n.substring(0, f + 1), e.point) else Parts(n, e.point - 1)
        }

        /** d3's formatDecimalParts: the coefficient's digits and the exponent of `x.toExponential(p - 1)`; null for 0 and not finite. */
        private fun decimalParts(x: Double, p: Int): Parts? {
            if (!x.isFinite() || x == 0.0) return null
            val parts = exponentialParts(x, if (p > 0) p - 1 else -1) ?: return null
            return parts
        }

        /** d3's formatDecimal: JavaScript's rounding of x as `toString(10)` writes it, or toLocaleString's digits from 10^21. */
        private fun formatDecimal(x: Double): String {
            val r = Js.round(x)
            val a = if (r < 0.0) -r else r
            // toLocaleString writes an infinity as `∞`.
            if (a.isInfinite()) return if (r < 0.0) "-\u221e" else "\u221e"
            if (!(a >= 1e21)) return JsNumber.string(r)
            // ICU writes the shortest digits, then zeros: no grouping once the commas are removed.
            val out = StringBuilder()
            val n = JsNumber.shortest(a, out)
            val s = out.toString() + repeat("0", n - out.length)
            return if (r < 0.0) "-$s" else s
        }

        /** `x.toString(radix)` for an integer [x] and a radix of 2, 8 or 16: exact, as V8 writes it. */
        fun toRadix(x: Double, radix: Int): String {
            if (x.isNaN()) return "NaN"
            if (x.isInfinite()) return if (x > 0.0) "Infinity" else "-Infinity"
            if (x == 0.0) return "0"
            val negative = x < 0.0
            val a = if (negative) -x else x
            val bits = a.toRawBits()
            val biased = ((bits ushr 52) and 0x7ff).toInt()
            val fraction = bits and 0xfffffffffffffL
            val m = if (biased == 0) fraction else fraction or (1L shl 52)
            val e = if (biased == 0) -1074 else biased - 1075
            // The integer's bits, least significant first: m shifted by e (a whole number has e ≥ -52
            // and no bits below the point).
            val binary = ArrayList<Int>()
            if (e < 0) {
                var v = m ushr -e
                while (v != 0L) {
                    binary.add((v and 1L).toInt())
                    v = v ushr 1
                }
            } else {
                for (k in 0 until e) binary.add(0)
                var v = m
                while (v != 0L) {
                    binary.add((v and 1L).toInt())
                    v = v ushr 1
                }
            }
            val step = if (radix == 2) 1 else if (radix == 8) 3 else 4
            val out = StringBuilder()
            var k = 0
            while (k < binary.size) {
                var digit = 0
                for (b in 0 until step) if (k + b < binary.size && binary[k + b] == 1) digit = digit or (1 shl b)
                out.append(DIGITS[digit])
                k += step
            }
            if (negative) out.append('-')
            return out.reverse().toString()
        }

        private const val DIGITS = "0123456789abcdef"
    }

    /** Significant digits and the power of ten of the first: `d.ddd × 10^exponent`. */
    private class Parts(val digits: String, val exponent: Int)

    /**
     * d3's specifier pattern, `^(?:(.)?([<>=^]))?([+\-( ])?([$#])?(0)?(\d+)?(,)?(\.\d+)?(~)?([a-z%])?$`
     * with the `i` flag, matched as a regular expression backtracks: a fill and an align, else an
     * align, else neither, each tried with the rest.
     */
    private class Specifier(
        val fill: String,
        val align: Char,
        val sign: Char,
        val symbol: Char,
        val zero: Boolean,
        val width: Int,
        val comma: Boolean,
        val precision: Int,
        val trim: Boolean,
        val type: Char,
    ) {
        companion object {
            private const val ALIGNS = "<>=^"

            fun match(s: String): Specifier? {
                if (s.length >= 2 && isAny(s[0]) && ALIGNS.indexOf(s[1]) >= 0) {
                    rest(s, 2, s.substring(0, 1), s[1])?.let { return it }
                }
                if (s.isNotEmpty() && ALIGNS.indexOf(s[0]) >= 0) {
                    rest(s, 1, " ", s[0])?.let { return it }
                }
                return rest(s, 0, " ", '>')
            }

            /** `.` without the `s` flag: anything but a line terminator. */
            private fun isAny(c: Char): Boolean = c != '\n' && c != '\r' && c != ' ' && c != ' '

            /** The pattern after the fill and align, from [from], to the end of [s]. */
            private fun rest(s: String, from: Int, fill: String, align: Char): Specifier? {
                var i = from
                val n = s.length
                var sign = '-'
                if (i < n && (s[i] == '+' || s[i] == '-' || s[i] == '(' || s[i] == ' ')) sign = s[i++]
                var symbol = ' '
                if (i < n && (s[i] == '$' || s[i] == '#')) symbol = s[i++]
                var zero = false
                if (i < n && s[i] == '0') {
                    zero = true
                    i++
                }
                var width = NO_WIDTH
                if (i < n && s[i] in '0'..'9') {
                    val start = i
                    while (i < n && s[i] in '0'..'9') i++
                    width = digitsValue(s, start, i)
                }
                var comma = false
                if (i < n && s[i] == ',') {
                    comma = true
                    i++
                }
                var precision = -1
                if (i + 1 < n && s[i] == '.' && s[i + 1] in '0'..'9') {
                    val start = i + 1
                    i++
                    while (i < n && s[i] in '0'..'9') i++
                    precision = digitsValue(s, start, i)
                }
                var trim = false
                if (i < n && s[i] == '~') {
                    trim = true
                    i++
                }
                var type = ' '
                if (i < n && ((s[i] in 'a'..'z') || (s[i] in 'A'..'Z') || s[i] == '%')) type = s[i++]
                if (i != n) return null
                return Specifier(fill, align, sign, symbol, zero, width, comma, precision, trim, type)
            }

            /** `+digits`, held at Int.MAX_VALUE past it (d3 clamps a precision, and merfolk declines such a width). */
            private fun digitsValue(s: String, start: Int, end: Int): Int {
                var v = 0L
                for (k in start until end) {
                    v = v * 10L + (s[k] - '0').toLong()
                    if (v > Int.MAX_VALUE.toLong()) return Int.MAX_VALUE
                }
                return v.toInt()
            }
        }
    }
}

/**
 * The exact decimal value of a positive finite double: every digit of `m × 2^e`, which a double always
 * has finitely many of. [digits] has no leading or trailing zero; the value is `0.digits × 10^point`.
 */
internal class ExactDecimal private constructor(val digits: String, val point: Int) {
    /**
     * The integer nearest the value × 10^(k − [point]) (its first [k] significant digits, the rest
     * rounded, a half up, as toFixed, toExponential and toPrecision round), as digits without leading
     * zeros; empty for 0. [k] may be 0 or less (the value is then below a half, or at it).
     */
    fun roundedAt(k: Int): String {
        if (k < 0) return ""
        val kept = StringBuilder()
        for (i in 0 until k) kept.append(if (i < digits.length) digits[i] else '0')
        val up = k < digits.length && digits[k] >= '5'
        if (!up) return trimLeading(kept)
        // Add one to the kept digits.
        var i = kept.length - 1
        while (i >= 0 && kept[i] == '9') {
            kept.setCharAt(i, '0')
            i--
        }
        if (i < 0) kept.insert(0, '1') else kept.setCharAt(i, kept[i] + 1)
        return trimLeading(kept)
    }

    private fun trimLeading(s: StringBuilder): String {
        var i = 0
        while (i < s.length && s[i] == '0') i++
        return s.substring(i)
    }

    internal companion object {
        /** 10^9: each limb holds nine decimal digits. */
        private const val BASE = 1_000_000_000L

        fun of(x: Double): ExactDecimal {
            val bits = x.toRawBits()
            val biased = ((bits ushr 52) and 0x7ff).toInt()
            val fraction = bits and 0xfffffffffffffL
            val m = if (biased == 0) fraction else fraction or (1L shl 52)
            val e = if (biased == 0) -1074 else biased - 1075
            // Limbs, least significant first.
            val limbs = ArrayList<Long>()
            var v = m
            while (v != 0L) {
                limbs.add(v % BASE)
                v /= BASE
            }
            var shift: Int
            if (e >= 0) {
                // m × 2^e, doubled 30 times at most per pass.
                shift = e
                while (shift > 0) {
                    val k = if (shift > 30) 30 else shift
                    multiply(limbs, 1L shl k)
                    shift -= k
                }
            } else {
                // m × 5^-e, then the point -e places from the right.
                shift = -e
                while (shift > 0) {
                    val k = if (shift > 13) 13 else shift
                    var p = 1L
                    for (j in 0 until k) p *= 5L
                    multiply(limbs, p)
                    shift -= k
                }
            }
            val all = StringBuilder()
            for (i in limbs.indices.reversed()) {
                val s = limbs[i].toString()
                if (i != limbs.size - 1) for (z in s.length until 9) all.append('0')
                all.append(s)
            }
            val integerDigits = if (e >= 0) all.length else all.length + e
            var end = all.length
            while (end > 0 && all[end - 1] == '0') end--
            return ExactDecimal(all.substring(0, end), integerDigits)
        }

        /** limbs × [factor] (at most 5^13, so each product fits a Long). */
        private fun multiply(limbs: ArrayList<Long>, factor: Long) {
            var carry = 0L
            for (i in limbs.indices) {
                val p = limbs[i] * factor + carry
                limbs[i] = p % BASE
                carry = p / BASE
            }
            while (carry != 0L) {
                limbs.add(carry % BASE)
                carry /= BASE
            }
        }
    }
}
