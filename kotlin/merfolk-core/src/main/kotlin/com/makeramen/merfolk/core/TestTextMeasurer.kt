package com.makeramen.merfolk.core

/**
 * The deterministic test measurer from section 4.1 of the native architecture doc, with the
 * clarifications in `conformance/README.md`. It gives bit-identical numbers in Kotlin and Swift:
 * advances are integers in 1/1000 em, and each width is one multiply and one divide at the end.
 *
 * Port changes line by line to `TestTextMeasurer.swift`.
 */
@MerfolkPreview
public class TestTextMeasurer : TextMeasurer {
    override val fingerprint: String get() = "merfolk-test-1"

    override fun measure(batch: List<TextRequest>): List<TextMeasurement> = batch.map { measure(it) }

    /** Measures one request. */
    public fun measure(request: TextRequest): TextMeasurement {
        val runs = request.styleRuns()
        val rtl = paragraphDirections(request.text, request.direction)
        var wrapWidth = request.maxWidth
        if (!request.breakWords && wrapWidth != Double.POSITIVE_INFINITY) {
            // No word is split: the text wraps at its widest word when that is wider.
            val widest = breakText(request, runs, rtl, Double.POSITIVE_INFINITY).widestWord()
            if (widest > wrapWidth) wrapWidth = widest
        }
        val breaker = breakText(request, runs, rtl, wrapWidth)

        val lines = breaker.lines
        var width = 0.0
        var overflowed = false
        for (line in lines) {
            if (line.width > width) width = line.width
            if (line.width > request.maxWidth) overflowed = true
        }
        val height = lines.size.toDouble() * 1.25 * request.size
        return TextMeasurement(width, height, lines, overflowed, breaker.breaks())
    }

    /** [request]'s text broken into lines at [wrapWidth]. */
    private fun breakText(request: TextRequest, runs: List<TextSpan>, rtl: List<Boolean>, wrapWidth: Double): LineBreaker {
        val text = request.text
        val hyphenUnits = advanceUnits(HYPHEN, request.weight, false)
        val breaker = LineBreaker(request.size, wrapWidth, request.reportBreaks, hyphenUnits)
        var paragraph = 0
        breaker.startParagraph(0, rtl[0])
        var run = 0
        var offset = 0
        while (offset < text.length) {
            val scalar = text.codePointAt(offset)
            val end = offset + if (scalar > 0xFFFF) 2 else 1
            if (scalar == NEWLINE) {
                breaker.endParagraph()
                paragraph++
                breaker.startParagraph(end, rtl[paragraph])
            } else {
                // The runs cover the text, and a scalar takes the style of its first unit.
                while (run + 1 < runs.size && runs[run].end <= offset) run++
                val style = runs[run].style
                breaker.add(scalar, end, style.weight, style.role == FontRole.MONOSPACE)
            }
            offset = end
        }
        breaker.endParagraph()
        return breaker
    }

    internal companion object {
        const val SPACE: Int = 0x20
        const val HYPHEN: Int = 0x2D
        const val NEWLINE: Int = 0x0A

        /** Advance of one scalar in 1/1000 em. Bold is `weight >= 600`. */
        fun advanceUnits(scalar: Int, weight: Int, monospace: Boolean): Int {
            var units = when {
                scalar == SPACE -> 300
                isZeroWidth(scalar) -> 0
                isWide(scalar) -> 1000
                else -> 600
            }
            if (monospace && units != 0) units = 600
            if (weight >= 600) units = units * 11 / 10
            return units
        }

        fun isZeroWidth(scalar: Int): Boolean =
            scalar in 0x0300..0x036F || scalar in 0x200B..0x200D || scalar == 0xFE0F

        /** The 1000-unit class. Breaks fall before and after each of these. */
        fun isWide(scalar: Int): Boolean =
            scalar in 0x1100..0x115F || scalar in 0x2E80..0xA4CF || scalar in 0xAC00..0xD7A3 ||
                scalar in 0xF900..0xFAFF || scalar in 0xFF00..0xFF60 || scalar in 0x1F300..0x1FAFF

        /**
         * Not strong in either direction: ASCII and Latin-1 punctuation, digits and symbols, combining
         * marks, Arabic digits, general punctuation and symbols, CJK punctuation, variation selectors,
         * fullwidth punctuation and digits, emoji. A small table, not the Unicode bidi classes
         * (`conformance/README.md`, test measurer choice 15).
         */
        fun isNeutral(scalar: Int): Boolean =
            scalar in 0x0000..0x0040 || scalar in 0x005B..0x0060 || scalar in 0x007B..0x00A9 ||
                scalar in 0x00AB..0x00B4 || scalar in 0x00B6..0x00B9 || scalar in 0x00BB..0x00BF ||
                scalar == 0x00D7 || scalar == 0x00F7 || scalar in 0x0300..0x036F || scalar in 0x0660..0x0669 ||
                scalar in 0x06F0..0x06F9 || scalar in 0x2000..0x200D || scalar in 0x2010..0x2BFF ||
                scalar in 0x3000..0x303F || scalar in 0xFE00..0xFE6F || scalar == 0xFEFF ||
                scalar in 0xFF00..0xFF20 || scalar in 0xFF3B..0xFF40 || scalar in 0xFF5B..0xFF65 ||
                scalar in 0x1F000..0x1FAFF

        /**
         * Strong right to left, unless [isNeutral]: Hebrew, Arabic, Syriac, Thaana, NKo, Samaritan,
         * Mandaic and the Arabic extensions (U+0590–U+08FF), the right-to-left mark, the Hebrew and
         * Arabic presentation forms, and the right-to-left blocks of plane 1 (U+10800–U+10FFF, U+1E800–U+1EFFF).
         * Every other scalar that is not neutral is strong left to right.
         */
        fun isStrongRtl(scalar: Int): Boolean =
            scalar in 0x0590..0x08FF || scalar == 0x200F || scalar in 0xFB1D..0xFDFF || scalar in 0xFE70..0xFEFE ||
                scalar in 0x10800..0x10FFF || scalar in 0x1E800..0x1EFFF

        /**
         * Whether each paragraph (text between `\n`s) runs right to left: [direction], or for
         * [TextDirection.AUTO] its first strong character, left to right when it has none.
         */
        fun paragraphDirections(text: String, direction: TextDirection): List<Boolean> {
            val result = ArrayList<Boolean>()
            var found = false
            var rtl = false
            var offset = 0
            while (offset < text.length) {
                val scalar = text.codePointAt(offset)
                offset += if (scalar > 0xFFFF) 2 else 1
                if (scalar == NEWLINE) {
                    result.add(resolve(direction, rtl))
                    found = false
                    rtl = false
                } else if (!found && !isNeutral(scalar)) {
                    found = true
                    rtl = isStrongRtl(scalar)
                }
            }
            result.add(resolve(direction, rtl))
            return result
        }

        private fun resolve(direction: TextDirection, firstStrongRtl: Boolean): Boolean = when (direction) {
            TextDirection.LTR -> false
            TextDirection.RTL -> true
            TextDirection.AUTO -> firstStrongRtl
        }
    }
}

/**
 * Splits a paragraph into segments at break opportunities, then fills lines greedily.
 * Offsets are UTF-16; widths are kept as 64-bit integer units until a line or break is closed.
 */
private class LineBreaker(
    private val size: Double,
    private val maxWidth: Double,
    private val reportBreaks: Boolean,
    private val hyphenUnits: Int,
) {
    val lines = ArrayList<Line>()

    // The segment being built: text since the last break opportunity.
    private var segmentStart = 0
    private var segmentEnd = 0
    private var segmentUnits = 0L
    private var segmentTrailingSpaceUnits = 0L
    private var segmentAllSpaces = true
    private var segmentEndsWithSpace = false

    // The segment's scalars, for breaking a word too wide for a line of its own: where each ends,
    // its units and whether it is zero width; and the widest word so far, without trailing spaces.
    private val scalarEnds = ArrayList<Int>()
    private val scalarUnits = ArrayList<Int>()
    private val scalarZeroWidth = ArrayList<Boolean>()
    private var segmentWordScalars = 0
    private var widestWordUnits = 0L

    // The line being filled.
    private var lineStart = 0
    private var lineEnd = 0
    private var lineUnits = 0L
    private var lineTrailingSpaceUnits = 0L
    private var lineEmpty = true

    // The paragraph: its direction, and for breaks the units since its start.
    private var paragraphRtl = false
    private var paragraphUnits = 0L
    private var paragraphTrailingSpaceUnits = 0L
    private var paragraphFirstBreak = 0
    private val pending = ArrayList<PendingBreak>()

    private class PendingBreak(val offset: Int, val units: Long, val trailingSpaceUnits: Long, var forced: Boolean)

    fun startParagraph(start: Int, rtl: Boolean) {
        segmentStart = start
        segmentEnd = start
        lineStart = start
        lineEnd = start
        paragraphRtl = rtl
        paragraphUnits = 0L
        paragraphTrailingSpaceUnits = 0L
        paragraphFirstBreak = pending.size
    }

    /** Adds one scalar that ends at UTF-16 offset [end], in [weight] and the monospace font if [monospace]. */
    fun add(scalar: Int, end: Int, weight: Int, monospace: Boolean) {
        val units = TestTextMeasurer.advanceUnits(scalar, weight, monospace)
        val wide = TestTextMeasurer.isWide(scalar)
        val space = scalar == TestTextMeasurer.SPACE
        // Break before a wide scalar, and after a run of spaces.
        if (segmentEnd > segmentStart && (wide || (!space && segmentEndsWithSpace))) closeSegment()
        segmentEnd = end
        segmentUnits += units
        scalarEnds.add(end)
        scalarUnits.add(units)
        scalarZeroWidth.add(TestTextMeasurer.isZeroWidth(scalar))
        if (space) {
            segmentTrailingSpaceUnits += units
        } else {
            segmentTrailingSpaceUnits = 0
            segmentAllSpaces = false
            segmentWordScalars = scalarEnds.size
        }
        segmentEndsWithSpace = space
        // Break after a wide scalar, and after a hyphen.
        if (wide || scalar == TestTextMeasurer.HYPHEN) closeSegment()
    }

    fun endParagraph() {
        closeSegment()
        closeLine()
        if (!reportBreaks) return
        // The paragraph's last break is its end; an empty paragraph has only that.
        if (pending.size > paragraphFirstBreak) {
            pending[pending.size - 1].forced = true
        } else {
            pending.add(PendingBreak(segmentEnd, 0L, 0L, true))
        }
    }

    /** The break opportunities, or null when the request did not ask for them. */
    fun breaks(): List<Break>? {
        if (!reportBreaks) return null
        val result = ArrayList<Break>(pending.size)
        for (b in pending) result.add(Break(b.offset, width(b.units), width(b.trailingSpaceUnits), b.forced))
        return result
    }

    /** The width of the widest word (a segment without its trailing spaces) seen. */
    fun widestWord(): Double = width(widestWordUnits)

    private fun closeSegment() {
        if (segmentEnd == segmentStart) return
        if (segmentUnits - segmentTrailingSpaceUnits > widestWordUnits) widestWordUnits = segmentUnits - segmentTrailingSpaceUnits
        // A segment of only spaces always hangs at the end of the line it follows.
        if (!lineEmpty && !segmentAllSpaces) {
            val units = lineUnits + segmentUnits
            if (width(units - segmentTrailingSpaceUnits) > maxWidth) closeLine()
        }
        if (lineEmpty && !segmentAllSpaces && width(segmentUnits - segmentTrailingSpaceUnits) > maxWidth) {
            breakWord()
        } else {
            lineUnits += segmentUnits
            lineTrailingSpaceUnits = if (segmentAllSpaces) lineTrailingSpaceUnits + segmentUnits else segmentTrailingSpaceUnits
        }
        lineEnd = segmentEnd
        lineEmpty = false
        if (reportBreaks) addBreak()

        segmentStart = segmentEnd
        segmentUnits = 0L
        segmentTrailingSpaceUnits = 0L
        segmentAllSpaces = true
        segmentEndsWithSpace = false
        scalarEnds.clear()
        scalarUnits.clear()
        scalarZeroWidth.clear()
        segmentWordScalars = 0
    }

    /**
     * Breaks the segment being closed, a word wider than [maxWidth] on an empty line, as Mermaid's
     * `breakString` does: scalars are taken one at a time, and a piece ends after the scalar that
     * brings its width to at least [maxWidth] (zero-width scalars after it stay with it). Every piece
     * but the last is a line of its own ending in a hyphen; the last, with the segment's trailing
     * spaces, is the line being filled.
     */
    private fun breakWord() {
        var pieceUnits = 0L
        var k = 0
        while (k < segmentWordScalars) {
            pieceUnits += scalarUnits[k]
            if (width(pieceUnits) >= maxWidth) {
                while (k + 1 < segmentWordScalars && scalarZeroWidth[k + 1]) {
                    k++
                    pieceUnits += scalarUnits[k]
                }
                if (k + 1 < segmentWordScalars) {
                    lineEnd = scalarEnds[k]
                    lineUnits = pieceUnits + hyphenUnits
                    lineTrailingSpaceUnits = 0L
                    closeLine(true)
                    pieceUnits = 0L
                }
            }
            k++
        }
        lineUnits = pieceUnits + segmentTrailingSpaceUnits
        lineTrailingSpaceUnits = segmentTrailingSpaceUnits
    }

    /**
     * The break at the end of the segment being closed. Spaces never start a line, so a segment of
     * only spaces moves the break before it (if any in this paragraph) to its end.
     */
    private fun addBreak() {
        val units = paragraphUnits + segmentUnits
        val trailing = if (segmentAllSpaces) paragraphTrailingSpaceUnits + segmentUnits else segmentTrailingSpaceUnits
        if (segmentAllSpaces && pending.size > paragraphFirstBreak) pending.removeAt(pending.size - 1)
        pending.add(PendingBreak(segmentEnd, units - trailing, trailing, false))
        paragraphUnits = units
        paragraphTrailingSpaceUnits = trailing
    }

    private fun closeLine(hyphen: Boolean = false) {
        val index = lines.size
        val baseline = index.toDouble() * 1.25 * size + 0.8 * size
        lines.add(
            Line(lineStart, lineEnd, width(lineUnits - lineTrailingSpaceUnits), 0.8 * size, 0.2 * size, baseline, paragraphRtl, hyphen),
        )
        lineStart = lineEnd
        lineUnits = 0L
        lineTrailingSpaceUnits = 0L
        lineEmpty = true
    }

    private fun width(units: Long): Double = units.toDouble() * size / 1000.0
}
