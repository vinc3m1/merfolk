package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals

// Same cases, in the same order, as swift/Tests/MerfolkCoreTests/TestTextMeasurerTests.swift.
class TestTextMeasurerTest {
    private val measurer = TestTextMeasurer()

    private fun measure(text: String, size: Double = 10.0, maxWidth: Double = Double.POSITIVE_INFINITY) =
        measurer.measure(TextRequest(text, size, maxWidth))

    /** The parts of a line that vary between cases. */
    private data class Span(val start: Int, val end: Int, val width: Double)

    private fun spans(measurement: TextMeasurement) = measurement.lines.map { Span(it.start, it.end, it.width) }

    @Test
    fun fingerprint() {
        assertEquals("merfolk-test-1", measurer.fingerprint)
    }

    @Test
    fun advanceUnits() {
        fun units(scalar: Int, weight: Int = 400, monospace: Boolean = false) =
            TestTextMeasurer.advanceUnits(scalar, weight, monospace)

        assertEquals(300, units(0x20))
        assertEquals(600, units('a'.code))
        assertEquals(600, units('-'.code))
        for (zero in listOf(0x0300, 0x0301, 0x036F, 0x200B, 0x200C, 0x200D, 0xFE0F)) assertEquals(0, units(zero), "U+%04X".format(zero))
        for (wide in listOf(0x1100, 0x115F, 0x2E80, 0x4E2D, 0xA4CF, 0xAC00, 0xD55C, 0xD7A3, 0xF900, 0xFAFF, 0xFF00, 0xFF60, 0x1F300, 0x1F600, 0x1FAFF)) {
            assertEquals(1000, units(wide), "U+%04X".format(wide))
        }
        for (normal in listOf(0x02FF, 0x0370, 0x10FF, 0x1160, 0x2E7F, 0xA4D0, 0xD7A4, 0xFE0E, 0xFF61, 0x1F2FF, 0x1FB00)) {
            assertEquals(600, units(normal), "U+%04X".format(normal))
        }
        // Bold: times 11, integer-divided by 10.
        assertEquals(330, units(0x20, weight = 600))
        assertEquals(660, units('a'.code, weight = 700))
        assertEquals(1100, units(0x4E2D, weight = 600))
        assertEquals(0, units(0x0301, weight = 600))
        assertEquals(600, units('a'.code, weight = 599))
        // Monospace: 600 for every scalar that is not zero-width; bold applies after.
        assertEquals(600, units(0x20, monospace = true))
        assertEquals(600, units(0x4E2D, monospace = true))
        assertEquals(0, units(0x200B, monospace = true))
        assertEquals(660, units(0x20, weight = 600, monospace = true))
    }

    @Test
    fun emptyTextIsOneEmptyLine() {
        val m = measure("")
        assertEquals(listOf(Span(0, 0, 0.0)), spans(m))
        assertEquals(0.0, m.width)
        assertEquals(12.5, m.height)
        assertEquals(false, m.overflowed)
    }

    @Test
    fun singleLineMetrics() {
        val m = measure("abc")
        assertEquals(listOf(Line(0, 3, 18.0, 8.0, 2.0, 8.0)), m.lines)
        assertEquals(TextMeasurement(18.0, 12.5, m.lines, false), m)
    }

    @Test
    fun widthIsOneMultiplyThenOneDivide() {
        assertEquals(23.4, measure("abc", size = 13.0).width)
        assertEquals(1800.0 * 13.0 / 1000.0, measure("abc", size = 13.0).width)
        val m = measure("a\nb", size = 14.0)
        assertEquals(0.8 * 14.0, m.lines[0].ascent)
        assertEquals(0.2 * 14.0, m.lines[0].descent)
        assertEquals(1.0 * 1.25 * 14.0 + 0.8 * 14.0, m.lines[1].baseline)
        assertEquals(2.0 * 1.25 * 14.0, m.height)
    }

    @Test
    fun wrapsAfterSpaces() {
        val m = measure("aaa bbb", maxWidth = 30.0)
        assertEquals(listOf(Span(0, 4, 18.0), Span(4, 7, 18.0)), spans(m))
        assertEquals(listOf(8.0, 20.5), m.lines.map { it.baseline })
        assertEquals(25.0, m.height)
        assertEquals(false, m.overflowed)
    }

    @Test
    fun widthEqualToMaxWidthFits() {
        assertEquals(listOf(Span(0, 5, 27.0)), spans(measure("aa bb", maxWidth = 27.0)))
        assertEquals(listOf(Span(0, 3, 12.0), Span(3, 5, 12.0)), spans(measure("aa bb", maxWidth = 26.9)))
    }

    @Test
    fun trailingSpacesAreNotCounted() {
        val m = measure("ab   ")
        assertEquals(listOf(Span(0, 5, 12.0)), spans(m))
    }

    @Test
    fun leadingSpacesAreCounted() {
        assertEquals(listOf(Span(0, 4, 18.0)), spans(measure("  ab")))
    }

    @Test
    fun newlineForcesBreak() {
        assertEquals(listOf(Span(0, 1, 6.0), Span(2, 3, 6.0)), spans(measure("a\nb")))
        assertEquals(listOf(Span(0, 1, 6.0), Span(2, 2, 0.0)), spans(measure("a\n")))
        assertEquals(listOf(Span(0, 0, 0.0), Span(1, 1, 0.0)), spans(measure("\n")))
    }

    @Test
    fun breaksAfterHyphen() {
        val m = measure("well-known", maxWidth = 40.0)
        assertEquals(listOf(Span(0, 5, 30.0), Span(5, 10, 30.0)), spans(m))
    }

    @Test
    fun overlongSegmentOverflows() {
        val m = measure("abcdefgh", maxWidth = 20.0)
        assertEquals(listOf(Span(0, 8, 48.0)), spans(m))
        assertEquals(true, m.overflowed)
        val n = measure("ab abcdefgh ab", maxWidth = 20.0)
        assertEquals(listOf(Span(0, 3, 12.0), Span(3, 12, 48.0), Span(12, 14, 12.0)), spans(n))
        assertEquals(48.0, n.width)
        assertEquals(true, n.overflowed)
    }

    @Test
    fun breaksAroundWideScalars() {
        val m = measure("中文字", maxWidth = 25.0)
        assertEquals(listOf(Span(0, 2, 20.0), Span(2, 3, 10.0)), spans(m))
        assertEquals(listOf(Span(0, 2, 12.0), Span(2, 3, 10.0), Span(3, 5, 12.0)), spans(measure("ab中cd", maxWidth = 15.0)))
    }

    @Test
    fun spacesHangAfterAnOverflowingLine() {
        val m = measure("中 x", maxWidth = 5.0)
        assertEquals(listOf(Span(0, 2, 10.0), Span(2, 3, 6.0)), spans(m))
        assertEquals(true, m.overflowed)
    }

    @Test
    fun offsetsAreUtf16() {
        // U+1F600 is two UTF-16 units and one wide scalar.
        assertEquals(listOf(Span(0, 4, 22.0)), spans(measure("a😀b")))
        // A combining mark adds no width.
        assertEquals(listOf(Span(0, 2, 6.0)), spans(measure("é")))
    }

    @Test
    fun batchKeepsOrder() {
        val batch = listOf(TextRequest("abc", 10.0), TextRequest("a", 20.0), TextRequest("", 10.0))
        assertEquals(listOf(18.0, 12.0, 0.0), measurer.measure(batch).map { it.width })
    }
}
