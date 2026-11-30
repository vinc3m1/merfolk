package com.makeramen.merfolk.core

import kotlin.math.PI
import kotlin.math.floor

// Mermaid's colour maths: a port of the parts of khroma 2.1.0 that Mermaid 12.2.0's redux-color and
// redux-dark-color themes use (khroma: MIT License, Copyright (c) 2019-present Fabio Spampinato,
// Andrew Maney; the full notice is in THIRD_PARTY_NOTICES.md).
// Internal. Port changes line by line to ThemeColor.swift.
//
// Each khroma method returns a string, which the next one parses again. ThemeColor holds the parse
// of that string instead, which is the same value: hex, rgb() and keywords give RGB channels, hsl()
// gives HSL channels, and khroma's own rounding (10 decimals, rounded as JavaScript rounds) is applied
// where it prints. Only + - * /, %, floor and comparisons are used, so Kotlin and Swift agree to the bit.
// conformance/README.md ("Theme colours") lists where merfolk differs from khroma.
//
// Mermaid derives colours with khroma, but hands every value string to the browser's CSS in the end.
// So the derivation reads colours as khroma does, and [ThemeColor.toRgba] reads them as CSS does.

/**
 * A colour as khroma holds it after parsing: red, green, blue (0–255) when [isHsl] is false, else
 * hue (degrees, as written, possibly negative), saturation and lightness (0–100); and alpha (0–1).
 *
 * [css] is how CSS reads the text this colour was parsed from, where that can differ from khroma's
 * reading; null for colours khroma printed. [kind] is [KHROMA], or [CSS_ONLY] for a CSS colour khroma
 * cannot read (Mermaid throws when it derives from one), or [EMPTY] for an empty value (falsy in
 * JavaScript, and khroma cannot read it either), or [FAILED] for what a khroma method gave for a
 * [CSS_ONLY] or [EMPTY] colour. [origin] is the override a [CSS_ONLY], [EMPTY] or [FAILED] colour came
 * from.
 */
internal class ThemeColor private constructor(
    val isHsl: Boolean,
    private val c1: Double,
    private val c2: Double,
    private val c3: Double,
    val a: Double,
    private val css: Rgba?,
    val kind: Int,
    val origin: Int,
) {
    val r: Double get() = if (isHsl) hsl2rgb(0) else c1
    val g: Double get() = if (isHsl) hsl2rgb(1) else c2
    val b: Double get() = if (isHsl) hsl2rgb(2) else c3
    val h: Double get() = if (isHsl) c1 else rgb2hsl(0)
    val s: Double get() = if (isHsl) c2 else rgb2hsl(1)
    val l: Double get() = if (isHsl) c3 else rgb2hsl(2)

    /**
     * The colour as a browser paints its text (CSS Color 4): a hue taken into 0–360 before HSL is
     * converted, channels rounded as JavaScript rounds and clamped to 0–255 (see the README).
     */
    fun toRgba(): Rgba {
        if (css != null) return css
        if (isHsl) return cssHsl(c1, c2, c3, a)
        return Rgba(channel8(c1), channel8(c2), channel8(c3), alpha8(a))
    }

    /** A copy of a [CSS_ONLY] or [EMPTY] colour that came from override [index]; any other colour as it is. */
    fun withOrigin(index: Int): ThemeColor =
        if (kind == CSS_ONLY || kind == EMPTY) ThemeColor(isHsl, c1, c2, c3, a, css, kind, index) else this

    /** What a khroma method gives for this colour when khroma cannot read it (Mermaid throws). */
    private fun failedResult(): ThemeColor = ThemeColor(isHsl, c1, c2, c3, a, css, FAILED, origin)

    override fun equals(other: Any?): Boolean =
        other is ThemeColor && isHsl == other.isHsl && c1 == other.c1 && c2 == other.c2 && c3 == other.c3 &&
            a == other.a && css == other.css && kind == other.kind && origin == other.origin

    override fun hashCode(): Int {
        var result = isHsl.hashCode()
        result = 31 * result + c1.hashCode()
        result = 31 * result + c2.hashCode()
        result = 31 * result + c3.hashCode()
        result = 31 * result + a.hashCode()
        result = 31 * result + (css?.hashCode() ?: 0)
        result = 31 * result + kind
        result = 31 * result + origin
        return result
    }

    override fun toString(): String =
        if (isHsl) "hsl($c1, $c2%, $c3%, $a)" else "rgb($c1, $c2, $c3, $a)"

    /** khroma's `Channel.rgb2hsl` (SOURCE in khroma: gist.github.com/mjackson/5311256). */
    private fun rgb2hsl(channel: Int): Double {
        val r = c1 / 255.0
        val g = c2 / 255.0
        val b = c3 / 255.0
        var max = r
        if (g > max) max = g
        if (b > max) max = b
        var min = r
        if (g < min) min = g
        if (b < min) min = b
        val l = (max + min) / 2.0
        if (channel == 2) return l * 100.0
        if (max == min) return 0.0 // achromatic
        val d = max - min
        val s = if (l > 0.5) d / (2.0 - max - min) else d / (max + min)
        if (channel == 1) return s * 100.0
        return when (max) {
            r -> ((g - b) / d + (if (g < b) 6.0 else 0.0)) * 60.0
            g -> ((b - r) / d + 2.0) * 60.0
            else -> ((r - g) / d + 4.0) * 60.0
        }
    }

    /** khroma's `Channel.hsl2rgb`. */
    private fun hsl2rgb(channel: Int): Double {
        if (c2 == 0.0) return c3 * 2.55 // achromatic
        val h = c1 / 360.0
        val s = c2 / 100.0
        val l = c3 / 100.0
        val q = if (l < 0.5) l * (1.0 + s) else (l + s) - (l * s)
        val p = 2.0 * l - q
        return when (channel) {
            0 -> hue2rgb(p, q, h + ONE_THIRD) * 255.0
            1 -> hue2rgb(p, q, h) * 255.0
            else -> hue2rgb(p, q, h - ONE_THIRD) * 255.0
        }
    }

    internal companion object {
        /** A colour khroma can read. */
        const val KHROMA = 0

        /** A CSS colour khroma cannot read. */
        const val CSS_ONLY = 1

        /** A khroma method's result for a [CSS_ONLY] or [EMPTY] colour: where Mermaid throws. */
        const val FAILED = 2

        /** An empty value, as Mermaid's sanitizeDirective leaves one: JavaScript reads it as false. */
        const val EMPTY = 3

        private const val ONE_THIRD = 1.0 / 3.0
        private const val ONE_SIXTH = 1.0 / 6.0
        private const val TWO_THIRDS = 2.0 / 3.0

        /** The colour as khroma parses it, or null where khroma throws. */
        fun parse(text: String): ThemeColor? = ThemeColorParser.parse(text)

        /**
         * An override's colour: as khroma parses it, or a [CSS_ONLY] colour for a CSS colour name
         * khroma lacks; null if neither.
         */
        fun parseOverride(text: String): ThemeColor? = ThemeColorParser.parseOverride(text)

        /** A colour from RGB channels, as khroma parses them (no clamping or rounding here). */
        fun rgbChannels(r: Double, g: Double, b: Double, a: Double): ThemeColor =
            ThemeColor(false, r + 0.0, g + 0.0, b + 0.0, a + 0.0, null, KHROMA, -1)

        /** A colour from HSL channels, as khroma parses them (no clamping or rounding here). */
        fun hslChannels(h: Double, s: Double, l: Double, a: Double): ThemeColor =
            ThemeColor(true, h + 0.0, s + 0.0, l + 0.0, a + 0.0, null, KHROMA, -1)

        /** A colour khroma parsed from text that CSS reads as [css]. */
        fun withCss(color: ThemeColor, css: Rgba): ThemeColor =
            ThemeColor(color.isHsl, color.c1, color.c2, color.c3, color.a, css, color.kind, color.origin)

        /** The empty value. Nothing draws it: [ThemeResolver] leaves its token at merfolk's default. */
        fun empty(): ThemeColor = ThemeColor(false, 0.0, 0.0, 0.0, 0.0, null, EMPTY, -1)

        /** A CSS colour khroma cannot read, from whole RGB channels. */
        fun cssOnlyColor(r: Int, g: Int, b: Int): ThemeColor =
            ThemeColor(false, r.toDouble(), g.toDouble(), b.toDouble(), 1.0, null, CSS_ONLY, -1)

        // khroma's `_.channel.clamp`.
        fun clampRgb(v: Double): Double = if (v >= 255.0) 255.0 else if (v < 0.0) 0.0 else v

        fun clampHue(v: Double): Double = v % 360.0

        fun clampPercent(v: Double): Double = if (v >= 100.0) 100.0 else if (v < 0.0) 0.0 else v

        fun clampAlpha(v: Double): Double = if (v >= 1.0) 1.0 else if (v < 0.0) 0.0 else v

        /** JavaScript's rounding (Math round): halves toward +∞; -0 comes back as 0, as it prints. */
        fun jsRound(x: Double): Double {
            val f = floor(x)
            return (if (x - f >= 0.5) f + 1.0 else f) + 0.0
        }

        /** khroma's `_.lang.round`: 10 decimals, as it prints channels. */
        fun round10(x: Double): Double = jsRound(x * 10000000000.0) / 10000000000.0

        fun isInteger(x: Double): Boolean = x == floor(x)

        private fun channel8(v: Double): Int {
            val n = jsRound(v)
            return if (n >= 255.0) 255 else if (n <= 0.0) 0 else n.toInt()
        }

        /** An alpha of 0–1 as 0–255. */
        fun alpha8(a: Double): Int = if (a < 1.0) channel8(a * 255.0) else 255

        // JavaScript's min and max, on these values (never NaN).
        private fun jsMin(x: Double, y: Double): Double = if (y < x) y else x

        private fun jsMax(x: Double, y: Double): Double = if (y > x) y else x

        /**
         * `hsl()` as CSS reads it: CSS Color 4's sample `hslToRgb`, which takes the hue into 0–360
         * first (khroma's `hsl2rgb` does not, and goes wrong below −240°), then [channel8] of 255 ×
         * each channel. [h] in degrees, [s] and [l] 0–100, as parsed (already clamped).
         */
        fun cssHsl(h: Double, s: Double, l: Double, a: Double): Rgba {
            var hue = h % 360.0
            if (hue < 0.0) hue += 360.0
            val sat = s / 100.0
            val light = l / 100.0
            val chroma = sat * jsMin(light, 1.0 - light)
            return Rgba(
                channel8(cssHslChannel(0.0, hue, light, chroma) * 255.0),
                channel8(cssHslChannel(8.0, hue, light, chroma) * 255.0),
                channel8(cssHslChannel(4.0, hue, light, chroma) * 255.0),
                alpha8(a),
            )
        }

        /** The sample code's `f(n)`; [chroma] is its `a`. */
        private fun cssHslChannel(n: Double, hue: Double, light: Double, chroma: Double): Double {
            val k = (n + hue / 30.0) % 12.0
            return light - chroma * jsMax(-1.0, jsMin(jsMin(k - 3.0, 9.0 - k), 1.0))
        }

        /** `rgb()` channels as CSS reads them: a percentage of 255 (khroma multiplies by 2.55). */
        fun cssRgb(r: Double, g: Double, b: Double, a: Double): Rgba =
            Rgba(channel8(r), channel8(g), channel8(b), alpha8(a))

        private fun hue2rgb(p: Double, q: Double, t0: Double): Double {
            var t = t0
            if (t < 0.0) t += 1.0
            if (t > 1.0) t -= 1.0
            if (t < ONE_SIXTH) return p + (q - p) * 6.0 * t
            if (t < 0.5) return q
            if (t < TWO_THIRDS) return p + (q - p) * (TWO_THIRDS - t) * 6.0
            return p
        }

        /**
         * What khroma prints for HSL channels (`HSL.stringify`), parsed again: hue, saturation and
         * lightness rounded to 10 decimals; alpha printed as is.
         */
        fun printedHsl(h: Double, s: Double, l: Double, a: Double): ThemeColor =
            hslChannels(clampHue(round10(h)), clampPercent(round10(s)), clampPercent(round10(l)), if (a < 1.0) clampAlpha(a) else 1.0)

        /**
         * What khroma prints for RGB channels (`RGB.stringify`, or `Hex.stringify` for whole
         * channels with no alpha, which parses back the same), parsed again.
         */
        fun printedRgb(r: Double, g: Double, b: Double, a: Double): ThemeColor =
            rgbChannels(clampRgb(round10(r)), clampRgb(round10(g)), clampRgb(round10(b)), if (a < 1.0) clampAlpha(round10(a)) else 1.0)

        /** x^2.4 for x in about 0.05 to 1: x² times the fifth root of x², by Newton's method from 1. */
        private fun pow24(x: Double): Double {
            val a = x * x
            var y = 1.0
            for (i in 0 until 48) {
                val y2 = y * y
                val y4 = y2 * y2
                y = (4.0 * y + a / y4) / 5.0
            }
            return a * y
        }

        /** khroma's `Channel.toLinear`, with [pow24] for the power 2.4 (JavaScript: Math pow). */
        private fun toLinear(c: Double): Double {
            val n = c / 255.0
            return if (c > 0.03928) pow24((n + 0.055) / 1.055) else n / 12.92
        }

        /** khroma's `Channel.toLinear` of an 8-bit [channel] (0 to 255): the contrast floor's table ([ContrastFloor]). */
        fun linear(channel: Int): Double = toLinear(channel.toDouble())

        /** khroma's `luminance` of [c]'s channels (its alpha left out). */
        fun luminance(c: Rgba): Double =
            0.2126 * toLinear(c.red.toDouble()) + 0.7152 * toLinear(c.green.toDouble()) + 0.0722 * toLinear(c.blue.toDouble())

        // khroma's methods. Each takes and returns the parse of khroma's string.

        /** `isDark(color)`: luminance, rounded to 10 decimals, below 0.5. */
        fun isDark(color: ThemeColor): Boolean {
            // A colour khroma cannot read: the caller's next khroma call on it reports the failure.
            if (color.kind != KHROMA) return false
            val luminance = 0.2126 * toLinear(color.r) + 0.7152 * toLinear(color.g) + 0.0722 * toLinear(color.b)
            return !(round10(luminance) >= 0.5)
        }

        /**
         * `adjust(color, {h, s, l})`: each non-zero amount is added to that channel (khroma skips
         * zero), the result clamped; an HSL colour. With no amount the colour is unchanged.
         */
        fun adjustHsl(color: ThemeColor, dh: Double, ds: Double, dl: Double): ThemeColor {
            if (color.kind != KHROMA) return color.failedResult()
            if (dh == 0.0 && ds == 0.0 && dl == 0.0) return color
            val h = if (dh != 0.0) clampHue(color.h + dh) else color.h
            val s = if (ds != 0.0) clampPercent(color.s + ds) else color.s
            val l = if (dl != 0.0) clampPercent(color.l + dl) else color.l
            return printedHsl(h, s, l, color.a)
        }

        /** `adjust(color, {r, g, b})`: as [adjustHsl], on the RGB channels; an RGB colour. */
        fun adjustRgb(color: ThemeColor, dr: Double, dg: Double, db: Double): ThemeColor {
            if (color.kind != KHROMA) return color.failedResult()
            if (dr == 0.0 && dg == 0.0 && db == 0.0) return color
            val r = if (dr != 0.0) clampRgb(color.r + dr) else color.r
            val g = if (dg != 0.0) clampRgb(color.g + dg) else color.g
            val b = if (db != 0.0) clampRgb(color.b + db) else color.b
            return printedRgb(r, g, b, color.a)
        }

        /** `lighten(color, amount)`: lightness plus [amount], clamped; unchanged if that changes nothing. */
        fun lighten(color: ThemeColor, amount: Double): ThemeColor {
            if (color.kind != KHROMA) return color.failedResult()
            val current = color.l
            val next = clampPercent(current + amount)
            if (current == next) return color
            return printedHsl(color.h, color.s, next, color.a)
        }

        /** `darken(color, amount)`. */
        fun darken(color: ThemeColor, amount: Double): ThemeColor = lighten(color, -amount)

        /** `transparentize(color, amount)`: alpha minus [amount], clamped. */
        fun transparentize(color: ThemeColor, amount: Double): ThemeColor =
            if (color.kind != KHROMA) color.failedResult() else withAlpha(color, clampAlpha(color.a - amount), false)

        /** `rgba(color, alpha)`: khroma's `change(color, {a})`. */
        fun withAlpha(color: ThemeColor, alpha: Double): ThemeColor = withAlpha(color, clampAlpha(alpha), true)

        private fun withAlpha(color: ThemeColor, alpha: Double, always: Boolean): ThemeColor {
            if (color.kind != KHROMA) return color.failedResult()
            if (!always && alpha == color.a) return color
            // Setting alpha keeps khroma's channel type: an HSL colour prints as hsla(), others as rgba() or hex.
            return if (color.isHsl) printedHsl(color.h, color.s, color.l, alpha) else printedRgb(color.r, color.g, color.b, alpha)
        }

        /** `rgba(r, g, b, a)` from numbers: each channel clamped. */
        fun rgba(r: Double, g: Double, b: Double, a: Double): ThemeColor =
            printedRgb(clampRgb(r), clampRgb(g), clampRgb(b), clampAlpha(a))

        /** `mix(color1, color2, weight)` (khroma's port of Sass's `mix`), [weight] in percent. */
        fun mix(r1: Double, g1: Double, b1: Double, a1: Double, color2: ThemeColor, weight: Double): ThemeColor {
            if (color2.kind != KHROMA) return color2.failedResult()
            val r2 = color2.r
            val g2 = color2.g
            val b2 = color2.b
            val a2 = color2.a
            val weightScale = weight / 100.0
            val weightNormalized = (weightScale * 2.0) - 1.0
            val alphaDelta = a1 - a2
            val weight1combined = if ((weightNormalized * alphaDelta) == -1.0) {
                weightNormalized
            } else {
                (weightNormalized + alphaDelta) / (1.0 + weightNormalized * alphaDelta)
            }
            val weight1 = (weight1combined + 1.0) / 2.0
            val weight2 = 1.0 - weight1
            val r = (r1 * weight1) + (r2 * weight2)
            val g = (g1 * weight1) + (g2 * weight2)
            val b = (b1 * weight1) + (b2 * weight2)
            val a = (a1 * weightScale) + (a2 * (1.0 - weightScale))
            return rgba(r, g, b, a)
        }

        /** `invert(color)`: 255 minus each RGB channel, mixed 100% with the colour. */
        fun invert(color: ThemeColor): ThemeColor =
            if (color.kind != KHROMA) color.failedResult() else mix(255.0 - color.r, 255.0 - color.g, 255.0 - color.b, color.a, color, 100.0)

        /** Mermaid's `mkBorder` (theme-helpers.js), for a light theme (the redux themes never set `darkMode`). */
        fun mkBorder(color: ThemeColor, darkMode: Boolean): ThemeColor =
            if (darkMode) adjustHsl(color, 0.0, -40.0, 10.0) else adjustHsl(color, 0.0, -40.0, -10.0)

        /** `rad` hue units: degrees = radians × 180 / π, in khroma's order. */
        fun radiansToDegrees(x: Double): Double = x * 180.0 / PI
    }
}

/**
 * khroma's parser (`Color.parse`: hex, then rgb(), then hsl(), then keywords), written out by hand so
 * it matches JavaScript's regular expressions exactly (`$` is the end of the text, `\s` is
 * JavaScript's white space). merfolk trims white space first, as browsers do; khroma would throw.
 */
internal object ThemeColorParser {
    fun parse(text: String): ThemeColor? {
        val s = trimmed(text) ?: return null
        return hex(s) ?: rgb(s) ?: hsl(s) ?: keyword(s)
    }

    /** [parse], or one of [CSS_ONLY_KEYWORDS] as a [ThemeColor.CSS_ONLY] colour. */
    fun parseOverride(text: String): ThemeColor? {
        val s = trimmed(text) ?: return null
        return hex(s) ?: rgb(s) ?: hsl(s) ?: keyword(s) ?: cssOnlyKeyword(s)
    }

    private fun trimmed(text: String): String? {
        var start = 0
        var end = text.length
        while (start < end && isJsSpace(text[start])) start++
        while (end > start && isJsSpace(text[end - 1])) end--
        if (start == end) return null
        return text.substring(start, end)
    }

    /** `\s` in a JavaScript regular expression (and `String.prototype.trim`). */
    fun isJsSpace(c: Char): Boolean {
        val u = c.code
        return u == 0x20 || (u in 0x09..0x0d) || u == 0xa0 || u == 0x1680 || (u in 0x2000..0x200a) ||
            u == 0x2028 || u == 0x2029 || u == 0x202f || u == 0x205f || u == 0x3000 || u == 0xfeff
    }

    private fun hexDigit(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }

    /** `Hex.parse`: `#rgb`, `#rgba`, `#rrggbb` or `#rrggbbaa`. */
    private fun hex(s: String): ThemeColor? {
        if (s[0] != '#') return null
        val length = s.length - 1
        if (length != 3 && length != 4 && length != 6 && length != 8) return null
        var dec = 0L
        for (i in 1 until s.length) {
            val d = hexDigit(s[i])
            if (d < 0) return null
            dec = dec * 16L + d.toLong()
        }
        val hasAlpha = length % 4 == 0
        val isFullLength = length > 4
        val multiplier = if (isFullLength) 1L else 17L
        val bits = if (isFullLength) 8 else 4
        val bitsOffset = if (hasAlpha) 0 else -1
        val mask = if (isFullLength) 255L else 15L
        val r = ((dec shr (bits * (bitsOffset + 3))) and mask) * multiplier
        val g = ((dec shr (bits * (bitsOffset + 2))) and mask) * multiplier
        val b = ((dec shr (bits * (bitsOffset + 1))) and mask) * multiplier
        val a = if (hasAlpha) ((dec and mask) * multiplier).toDouble() / 255.0 else 1.0
        return ThemeColor.rgbChannels(r.toDouble(), g.toDouble(), b.toDouble(), a)
    }

    /** A cursor over one candidate string. */
    private class Scanner(val s: String) {
        var i = 0

        fun atEnd(): Boolean = i >= s.length

        fun peek(): Char = if (i < s.length) s[i] else '\u0000'

        fun skipSpaces(): Int {
            val from = i
            while (i < s.length && isJsSpace(s[i])) i++
            return i - from
        }

        fun take(c: Char): Boolean {
            if (i < s.length && s[i] == c) {
                i++
                return true
            }
            return false
        }

        /** Case-insensitive ASCII [word]. */
        fun takeWord(word: String): Boolean {
            if (i + word.length > s.length) return false
            for (k in word.indices) {
                val c = s[i + k]
                val lower = if (c in 'A'..'Z') c + 32 else c
                if (lower != word[k]) return false
            }
            i += word.length
            return true
        }

        private fun digits(): Int {
            val from = i
            while (i < s.length && s[i] in '0'..'9') i++
            return i - from
        }

        /**
         * `-?(?:\d+(?:\.\d+)?|(?:\.\d+))` then `(?:e\d+)?` (or `(?:e-?\d+)?` when [signedExponent]):
         * the number's text, or null.
         */
        fun number(signedExponent: Boolean): String? {
            val from = i
            take('-')
            if (digits() > 0) {
                if (peek() == '.' && i + 1 < s.length && s[i + 1] in '0'..'9') {
                    i++
                    digits()
                }
            } else {
                if (!take('.') || digits() == 0) {
                    i = from
                    return null
                }
            }
            val beforeExponent = i
            if (peek() == 'e' || peek() == 'E') {
                i++
                if (signedExponent) take('-')
                if (digits() == 0) i = beforeExponent
            }
            return s.substring(from, i)
        }

        /** `\s*?(?:,|\s)\s*?`: a comma, or at least one white space character. */
        fun separator(): Boolean {
            val spaces = skipSpaces()
            if (take(',')) {
                skipSpaces()
                return true
            }
            return spaces > 0
        }

        /** `\s*?(?:,|\/)\s*?`. */
        fun alphaSeparator(): Boolean {
            skipSpaces()
            if (take(',') || take('/')) {
                skipSpaces()
                return true
            }
            return false
        }

        /** `\s*?\)$`. */
        fun close(): Boolean {
            skipSpaces()
            return take(')') && atEnd()
        }
    }

    private fun float(text: String): Double = text.toDouble()

    /** `RGB.parse`: `rgb(r, g, b)` or `rgba(r, g, b, a)`, channels as numbers or percentages. */
    private fun rgb(s: String): ThemeColor? {
        if (s[0] != 'r' && s[0] != 'R') return null
        val sc = Scanner(s)
        if (!sc.takeWord("rgb")) return null
        if (sc.peek() == 'a' || sc.peek() == 'A') sc.i++
        if (!sc.take('(')) return null
        sc.skipSpaces()
        val values = DoubleArray(3)
        val cssValues = DoubleArray(3)
        for (k in 0 until 3) {
            if (k > 0 && !sc.separator()) return null
            val n = sc.number(false) ?: return null
            val percent = sc.take('%')
            values[k] = ThemeColor.clampRgb(if (percent) float(n) * 2.55 else float(n))
            cssValues[k] = ThemeColor.clampRgb(if (percent) float(n) * 255.0 / 100.0 else float(n))
        }
        val mark = sc.i
        var a = 1.0
        if (sc.alphaSeparator()) {
            sc.take('+')
            val n = sc.number(false) ?: return null
            val percent = sc.take('%')
            a = ThemeColor.clampAlpha(if (percent) float(n) / 100.0 else float(n))
        } else {
            sc.i = mark
        }
        if (!sc.close()) return null
        val css = ThemeColor.cssRgb(cssValues[0], cssValues[1], cssValues[2], a)
        return ThemeColor.withCss(ThemeColor.rgbChannels(values[0], values[1], values[2], a), css)
    }

    /** `HSL.parse`: `hsl(h, s%, l%)` or `hsla(h, s%, l%, a)`, the hue in deg, grad, rad or turn. */
    private fun hsl(s: String): ThemeColor? {
        if (s[0] != 'h' && s[0] != 'H') return null
        val sc = Scanner(s)
        if (!sc.takeWord("hsl")) return null
        if (sc.peek() == 'a' || sc.peek() == 'A') sc.i++
        if (!sc.take('(')) return null
        sc.skipSpaces()
        val hueText = sc.number(true) ?: return null
        // khroma's unit switch is case-sensitive: other spellings (DEG, Rad) count as degrees.
        val unitStart = sc.i
        val unit = when {
            sc.takeWord("deg") -> "deg"
            sc.takeWord("grad") -> "grad"
            sc.takeWord("rad") -> "rad"
            sc.takeWord("turn") -> "turn"
            else -> ""
        }
        val written = s.substring(unitStart, sc.i)
        val hue = when {
            unit == "grad" && written == "grad" -> ThemeColor.clampHue(float(hueText) * 0.9)
            unit == "rad" && written == "rad" -> ThemeColor.clampHue(ThemeColor.radiansToDegrees(float(hueText)))
            unit == "turn" && written == "turn" -> ThemeColor.clampHue(float(hueText) * 360.0)
            else -> ThemeColor.clampHue(float(hueText))
        }
        // CSS reads the unit in any case.
        val cssHue = when (unit) {
            "grad" -> float(hueText) * 0.9
            "rad" -> ThemeColor.radiansToDegrees(float(hueText))
            "turn" -> float(hueText) * 360.0
            else -> float(hueText)
        }
        val percents = DoubleArray(2)
        for (k in 0 until 2) {
            if (!sc.separator()) return null
            val n = sc.number(true) ?: return null
            if (!sc.take('%')) return null
            percents[k] = ThemeColor.clampPercent(float(n))
        }
        val mark = sc.i
        var a = 1.0
        if (sc.alphaSeparator()) {
            sc.take('+')
            val n = sc.number(true) ?: return null
            val percent = sc.take('%')
            a = ThemeColor.clampAlpha(if (percent) float(n) / 100.0 else float(n))
        } else {
            sc.i = mark
        }
        if (!sc.close()) return null
        // A hue khroma turns into NaN (such as 1e400) is not a colour.
        if (hue != hue) return null
        val css = ThemeColor.cssHsl(cssHue, percents[0], percents[1], a)
        return ThemeColor.withCss(ThemeColor.hslChannels(hue, percents[0], percents[1], a), css)
    }

    /** `Keyword.parse`: a CSS colour name as khroma lists them, lowercased as JavaScript does. */
    private fun keyword(s: String): ThemeColor? {
        val name = lowercase(s)
        var i = 0
        while (i < KEYWORDS.size) {
            if (KEYWORDS[i] == name) return hex("#" + KEYWORDS[i + 1])
            i += 2
        }
        return null
    }

    /** One of [CSS_ONLY_KEYWORDS], in any case. */
    private fun cssOnlyKeyword(s: String): ThemeColor? {
        val name = lowercase(s)
        var i = 0
        while (i < CSS_ONLY_KEYWORDS.size) {
            if (CSS_ONLY_KEYWORDS[i] == name) {
                val rgb = CSS_ONLY_KEYWORDS[i + 1].toInt(16)
                return ThemeColor.cssOnlyColor((rgb shr 16) and 255, (rgb shr 8) and 255, rgb and 255)
            }
            i += 2
        }
        return null
    }

    /** JavaScript's `toLowerCase` on a colour name: ASCII, and the Kelvin sign as `k`. */
    private fun lowercase(s: String): String {
        val lower = StringBuilder(s.length)
        for (c in s) {
            lower.append(
                when {
                    c in 'A'..'Z' -> c + 32
                    c == 'K' -> 'k' // KELVIN SIGN: JavaScript's toLowerCase gives ASCII 'k'
                    else -> c
                },
            )
        }
        return lower.toString()
    }

    /**
     * The CSS colour names khroma 2.1.0 lacks (CSS's 148 against khroma's table), name then hex.
     * A browser paints them; khroma throws on them.
     */
    private val CSS_ONLY_KEYWORDS: Array<String> = arrayOf("cyan", "00ffff", "steelblue", "4682b4", "tomato", "ff6347")

    /** khroma 2.1.0's keyword table, name then hex, in its order (it has `cyanaqua`, not `cyan`). */
    private val KEYWORDS: Array<String> = arrayOf(
        "aliceblue", "f0f8ff", "antiquewhite", "faebd7", "aqua", "00ffff", "aquamarine", "7fffd4",
        "azure", "f0ffff", "beige", "f5f5dc", "bisque", "ffe4c4", "black", "000000",
        "blanchedalmond", "ffebcd", "blue", "0000ff", "blueviolet", "8a2be2", "brown", "a52a2a",
        "burlywood", "deb887", "cadetblue", "5f9ea0", "chartreuse", "7fff00", "chocolate", "d2691e",
        "coral", "ff7f50", "cornflowerblue", "6495ed", "cornsilk", "fff8dc", "crimson", "dc143c",
        "cyanaqua", "00ffff", "darkblue", "00008b", "darkcyan", "008b8b", "darkgoldenrod", "b8860b",
        "darkgray", "a9a9a9", "darkgreen", "006400", "darkgrey", "a9a9a9", "darkkhaki", "bdb76b",
        "darkmagenta", "8b008b", "darkolivegreen", "556b2f", "darkorange", "ff8c00", "darkorchid", "9932cc",
        "darkred", "8b0000", "darksalmon", "e9967a", "darkseagreen", "8fbc8f", "darkslateblue", "483d8b",
        "darkslategray", "2f4f4f", "darkslategrey", "2f4f4f", "darkturquoise", "00ced1", "darkviolet", "9400d3",
        "deeppink", "ff1493", "deepskyblue", "00bfff", "dimgray", "696969", "dimgrey", "696969",
        "dodgerblue", "1e90ff", "firebrick", "b22222", "floralwhite", "fffaf0", "forestgreen", "228b22",
        "fuchsia", "ff00ff", "gainsboro", "dcdcdc", "ghostwhite", "f8f8ff", "gold", "ffd700",
        "goldenrod", "daa520", "gray", "808080", "green", "008000", "greenyellow", "adff2f",
        "grey", "808080", "honeydew", "f0fff0", "hotpink", "ff69b4", "indianred", "cd5c5c",
        "indigo", "4b0082", "ivory", "fffff0", "khaki", "f0e68c", "lavender", "e6e6fa",
        "lavenderblush", "fff0f5", "lawngreen", "7cfc00", "lemonchiffon", "fffacd", "lightblue", "add8e6",
        "lightcoral", "f08080", "lightcyan", "e0ffff", "lightgoldenrodyellow", "fafad2", "lightgray", "d3d3d3",
        "lightgreen", "90ee90", "lightgrey", "d3d3d3", "lightpink", "ffb6c1", "lightsalmon", "ffa07a",
        "lightseagreen", "20b2aa", "lightskyblue", "87cefa", "lightslategray", "778899", "lightslategrey", "778899",
        "lightsteelblue", "b0c4de", "lightyellow", "ffffe0", "lime", "00ff00", "limegreen", "32cd32",
        "linen", "faf0e6", "magenta", "ff00ff", "maroon", "800000", "mediumaquamarine", "66cdaa",
        "mediumblue", "0000cd", "mediumorchid", "ba55d3", "mediumpurple", "9370db", "mediumseagreen", "3cb371",
        "mediumslateblue", "7b68ee", "mediumspringgreen", "00fa9a", "mediumturquoise", "48d1cc", "mediumvioletred", "c71585",
        "midnightblue", "191970", "mintcream", "f5fffa", "mistyrose", "ffe4e1", "moccasin", "ffe4b5",
        "navajowhite", "ffdead", "navy", "000080", "oldlace", "fdf5e6", "olive", "808000",
        "olivedrab", "6b8e23", "orange", "ffa500", "orangered", "ff4500", "orchid", "da70d6",
        "palegoldenrod", "eee8aa", "palegreen", "98fb98", "paleturquoise", "afeeee", "palevioletred", "db7093",
        "papayawhip", "ffefd5", "peachpuff", "ffdab9", "peru", "cd853f", "pink", "ffc0cb",
        "plum", "dda0dd", "powderblue", "b0e0e6", "purple", "800080", "rebeccapurple", "663399",
        "red", "ff0000", "rosybrown", "bc8f8f", "royalblue", "4169e1", "saddlebrown", "8b4513",
        "salmon", "fa8072", "sandybrown", "f4a460", "seagreen", "2e8b57", "seashell", "fff5ee",
        "sienna", "a0522d", "silver", "c0c0c0", "skyblue", "87ceeb", "slateblue", "6a5acd",
        "slategray", "708090", "slategrey", "708090", "snow", "fffafa", "springgreen", "00ff7f",
        "tan", "d2b48c", "teal", "008080", "thistle", "d8bfd8", "transparent", "00000000",
        "turquoise", "40e0d0", "violet", "ee82ee", "wheat", "f5deb3", "white", "ffffff",
        "whitesmoke", "f5f5f5", "yellow", "ffff00", "yellowgreen", "9acd32",
    )
}
