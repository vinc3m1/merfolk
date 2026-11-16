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
        val text = request.text
        val breaker = LineBreaker(request.size, request.maxWidth)
        var offset = 0
        while (offset < text.length) {
            val scalar = text.codePointAt(offset)
            val end = offset + if (scalar > 0xFFFF) 2 else 1
            if (scalar == NEWLINE) {
                breaker.endParagraph()
                breaker.startParagraph(end)
            } else {
                breaker.add(scalar, end)
            }
            offset = end
        }
        breaker.endParagraph()

        val lines = breaker.lines
        var width = 0.0
        var overflowed = false
        for (line in lines) {
            if (line.width > width) width = line.width
            if (line.width > request.maxWidth) overflowed = true
        }
        val height = lines.size.toDouble() * 1.25 * request.size
        return TextMeasurement(width, height, lines, overflowed)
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
    }
}

/**
 * Splits a paragraph into segments at break opportunities, then fills lines greedily.
 * Offsets are UTF-16; widths are kept as 64-bit integer units until a line is closed.
 */
private class LineBreaker(private val size: Double, private val maxWidth: Double) {
    val lines = ArrayList<Line>()

    // The segment being built: text since the last break opportunity.
    private var segmentStart = 0
    private var segmentEnd = 0
    private var segmentUnits = 0L
    private var segmentTrailingSpaceUnits = 0L
    private var segmentAllSpaces = true
    private var segmentEndsWithSpace = false

    // The line being filled.
    private var lineStart = 0
    private var lineEnd = 0
    private var lineUnits = 0L
    private var lineTrailingSpaceUnits = 0L
    private var lineEmpty = true

    fun startParagraph(start: Int) {
        segmentStart = start
        segmentEnd = start
        lineStart = start
        lineEnd = start
    }

    /** Adds one scalar that ends at UTF-16 offset [end]. */
    fun add(scalar: Int, end: Int) {
        val units = TestTextMeasurer.advanceUnits(scalar, 400, false)
        val wide = TestTextMeasurer.isWide(scalar)
        val space = scalar == TestTextMeasurer.SPACE
        // Break before a wide scalar, and after a run of spaces.
        if (segmentEnd > segmentStart && (wide || (!space && segmentEndsWithSpace))) closeSegment()
        segmentEnd = end
        segmentUnits += units
        if (space) {
            segmentTrailingSpaceUnits += units
        } else {
            segmentTrailingSpaceUnits = 0
            segmentAllSpaces = false
        }
        segmentEndsWithSpace = space
        // Break after a wide scalar, and after a hyphen.
        if (wide || scalar == TestTextMeasurer.HYPHEN) closeSegment()
    }

    fun endParagraph() {
        closeSegment()
        closeLine()
    }

    private fun closeSegment() {
        if (segmentEnd == segmentStart) return
        // A segment of only spaces always hangs at the end of the line it follows.
        if (!lineEmpty && !segmentAllSpaces) {
            val units = lineUnits + segmentUnits
            if (width(units - segmentTrailingSpaceUnits) > maxWidth) closeLine()
        }
        lineUnits += segmentUnits
        lineTrailingSpaceUnits = if (segmentAllSpaces) lineTrailingSpaceUnits + segmentUnits else segmentTrailingSpaceUnits
        lineEnd = segmentEnd
        lineEmpty = false

        segmentStart = segmentEnd
        segmentUnits = 0L
        segmentTrailingSpaceUnits = 0L
        segmentAllSpaces = true
        segmentEndsWithSpace = false
    }

    private fun closeLine() {
        val index = lines.size
        val baseline = index.toDouble() * 1.25 * size + 0.8 * size
        lines.add(Line(lineStart, lineEnd, width(lineUnits - lineTrailingSpaceUnits), 0.8 * size, 0.2 * size, baseline))
        lineStart = lineEnd
        lineUnits = 0L
        lineTrailingSpaceUnits = 0L
        lineEmpty = true
    }

    private fun width(units: Long): Double = units.toDouble() * size / 1000.0
}
