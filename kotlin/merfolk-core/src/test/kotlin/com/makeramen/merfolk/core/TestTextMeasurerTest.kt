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

    @Test
    fun styleRunsCoverTheText() {
        val bold = TextStyle(700)
        val mono = TextStyle(400, false, FontRole.MONOSPACE)
        fun runs(text: String, spans: List<TextSpan>, weight: Int = 400) =
            TextSpan.styleRuns(text, weight, spans).map { Triple(it.start, it.end, it.style) }

        assertEquals(emptyList(), runs("", listOf(TextSpan(0, 1, bold))))
        assertEquals(listOf(Triple(0, 3, TextStyle())), runs("abc", emptyList()))
        assertEquals(listOf(Triple(0, 3, TextStyle(700))), runs("abc", emptyList(), weight = 700))
        assertEquals(
            listOf(Triple(0, 1, TextStyle()), Triple(1, 2, bold), Triple(2, 3, TextStyle())),
            runs("abc", listOf(TextSpan(1, 2, bold))),
        )
        // Later spans win; equal neighbours merge; offsets are clamped; an empty or reversed span does nothing.
        assertEquals(listOf(Triple(0, 2, bold), Triple(2, 6, mono)), runs("abcdef", listOf(TextSpan(0, 4, bold), TextSpan(2, 6, mono))))
        assertEquals(listOf(Triple(0, 3, bold)), runs("abc", listOf(TextSpan(-1, 2, bold), TextSpan(2, 9, bold), TextSpan(2, 1, mono))))
        // A scalar takes the style of its first unit.
        assertEquals(listOf(Triple(0, 3, TextStyle()), Triple(3, 4, bold)), runs("a😀b", listOf(TextSpan(2, 4, bold))))
        assertEquals(
            listOf(Triple(0, 1, TextStyle()), Triple(1, 3, bold), Triple(3, 4, TextStyle())),
            runs("a😀b", listOf(TextSpan(1, 2, bold))),
        )
    }

    @Test
    fun spansChangeAdvances() {
        val bold = TextStyle(700)
        assertEquals(66.0, measurer.measure(TextRequest("abcdefghij", 10.0, weight = 700)).width)
        assertEquals(60.0, measurer.measure(TextRequest("abcdefghij", 10.0, weight = 599)).width)
        assertEquals(18.6, measurer.measure(TextRequest("abc", 10.0, spans = listOf(TextSpan(1, 2, bold)))).width)
        assertEquals(18.0, measurer.measure(TextRequest("abc", 10.0, spans = listOf(TextSpan(0, 3, TextStyle(400, true))))).width)
        val mono = TextStyle(400, false, FontRole.MONOSPACE)
        assertEquals(24.0, measurer.measure(TextRequest("a 中b", 10.0, spans = listOf(TextSpan(0, 4, mono)))).width)
    }

    @Test
    fun weightsAreClamped() {
        assertEquals(listOf(1, 1, 1, 400, 1000, 1000), listOf(-5, 0, 1, 400, 1000, 5000).map { TextStyle(it).weight })
        assertEquals(listOf(1, 1000), listOf(Int.MIN_VALUE, Int.MAX_VALUE).map { TextRequest("a", 10.0, weight = it).weight })
        // Clamping never changes which side of 600 a weight is on.
        assertEquals(66.0, measurer.measure(TextRequest("abcdefghij", 10.0, weight = 5000)).width)
        assertEquals(60.0, measurer.measure(TextRequest("abcdefghij", 10.0, spans = listOf(TextSpan(0, 10, TextStyle(-5))))).width)
    }

    /** Many overlapping spans resolve as a unit-by-unit "later span wins" would, and fast. */
    @Test
    fun manySpansResolveLaterFirst() {
        val styles = listOf(TextStyle(), TextStyle(700), TextStyle(400, true), TextStyle(400, false, FontRole.MONOSPACE))
        var seed = 7L
        fun next(bound: Int): Int {
            seed = seed * 6364136223846793005L + 1442695040888963407L
            return ((seed ushr 33) % bound).toInt()
        }
        for (case in 0 until 200) {
            val text = "ab😀c d".repeat(1 + next(4))
            val spans = List(next(8)) { TextSpan(next(text.length + 2) - 1, next(text.length + 2) - 1, styles[next(styles.size)]) }
            val expected = arrayOfNulls<TextStyle>(text.length)
            for (span in spans) for (i in span.start.coerceAtLeast(0) until span.end.coerceAtMost(text.length)) expected[i] = span.style
            for (i in 1 until text.length) if (Character.isLowSurrogate(text[i])) expected[i] = expected[i - 1]
            val actual = arrayOfNulls<TextStyle>(text.length)
            for (run in TextSpan.styleRuns(text, 400, spans)) for (i in run.start until run.end) actual[i] = run.style
            assertEquals(expected.map { it ?: TextStyle() }, actual.toList(), "case $case")
        }
        // 20 000 spans over a 20 000-unit label: linear, not 400 million steps.
        val long = "a".repeat(20_000)
        val all = List(20_000) { TextSpan(0, long.length, styles[1 + it % 3]) }
        assertEquals(listOf(TextSpan(0, long.length, styles[1 + 19_999 % 3])), TextSpan.styleRuns(long, 400, all))
    }

    @Test
    fun strongDirectionTable() {
        val rtl = listOf(
            0x05D0, 0x0627, 0x0710, 0x0780, 0x07CA, 0x0800, 0x08FF, 0x200F, 0xFB1D, 0xFDFF, 0xFE70, 0xFEFE,
            0x10800, 0x10FFF, 0x1E800, 0x1E900, 0x1EFFF,
        )
        for (scalar in rtl) {
            assertEquals(true, TestTextMeasurer.isStrongRtl(scalar) && !TestTextMeasurer.isNeutral(scalar), "U+%04X".format(scalar))
        }
        val neutral = listOf(
            0x20, 0x31, 0x40, 0x5B, 0x7B, 0xA0, 0xAB, 0xB6, 0xBB, 0xD7, 0xF7, 0x0301, 0x0661, 0x06F5, 0x200B, 0x2014,
            0x3001, 0xFE0F, 0xFEFF, 0xFF01, 0xFF3B, 0xFF5B, 0x1F600,
        )
        for (scalar in neutral) assertEquals(true, TestTextMeasurer.isNeutral(scalar), "U+%04X".format(scalar))
        val ltr = listOf(0x41, 0x7A, 0xAA, 0xB5, 0xBA, 0xC0, 0xE9, 0x0370, 0x0915, 0x200E, 0x4E2D, 0xAC00, 0xFB00, 0xFF21, 0x10000, 0x1D400)
        for (scalar in ltr) {
            assertEquals(false, TestTextMeasurer.isNeutral(scalar) || TestTextMeasurer.isStrongRtl(scalar), "U+%04X".format(scalar))
        }
    }

    @Test
    fun linesCarryTheirParagraphDirection() {
        fun rtl(text: String, direction: TextDirection = TextDirection.AUTO, maxWidth: Double = Double.POSITIVE_INFINITY) =
            measurer.measure(TextRequest(text, 10.0, maxWidth, direction = direction)).lines.map { it.rtl }

        assertEquals(listOf(false), rtl(""))
        assertEquals(listOf(true), rtl("שלום"))
        assertEquals(listOf(true), rtl("12 (שלום) abc"))
        assertEquals(listOf(false), rtl("abc שלום"))
        assertEquals(listOf(false, true, false), rtl("a\nשלום\n1"))
        assertEquals(listOf(true, true), rtl("שלום abcd", maxWidth = 30.0))
        assertEquals(listOf(true, true), rtl("a\nb", TextDirection.RTL))
        assertEquals(listOf(false), rtl("שלום", TextDirection.LTR))
    }

    @Test
    fun breaksOnlyWhenAsked() {
        assertEquals(null, measure("a b").breaks)
        val m = measurer.measure(TextRequest("a b", 10.0, reportBreaks = true))
        assertEquals(listOf(Break(2, 6.0, 3.0, false), Break(3, 15.0, 0.0, true)), m.breaks)
    }

    /**
     * Re-wraps by arithmetic from the breaks, as the planner will: the same greedy fill as the
     * measurer, so it must give the measurer's own lines. Size 1000 keeps every width an integer.
     */
    @Test
    fun breaksRewrapToTheMeasuredLines() {
        val alphabet = listOf("a", "bb", " ", "  ", "-", "中", "\n", "é", "😀", "שׁ")
        var seed = 20261121L
        fun next(bound: Int): Int {
            seed = seed * 6364136223846793005L + 1442695040888963407L
            return ((seed ushr 33) % bound).toInt()
        }
        for (case in 0 until 300) {
            val text = StringBuilder()
            repeat(next(12)) { text.append(alphabet[next(alphabet.size)]) }
            val spans = ArrayList<TextSpan>()
            repeat(next(3)) {
                val start = next(text.length + 1)
                val weight = if (next(2) == 0) 700 else 400
                val role = if (next(2) == 0) FontRole.MONOSPACE else FontRole.BODY
                spans.add(TextSpan(start, start + next(4), TextStyle(weight, false, role)))
            }
            val maxWidth = (next(8) * 500).toDouble()
            val m = measurer.measure(TextRequest(text.toString(), 1000.0, maxWidth, spans = spans, reportBreaks = true))
            val expected = m.lines.map { Span(it.start, it.end, it.width) }
            // A word wider than maxWidth widens the fill to it (TextRequest.breakWords false).
            val fill = maxOf(maxWidth, LabelWrap.widestWord(m.breaks!!))
            assertEquals(expected, rewrap(m.breaks!!, fill), "case $case: \"$text\" at $maxWidth")
        }
    }

    /** Greedy fill over break widths: the first segment of a line is always taken. */
    private fun rewrap(breaks: List<Break>, maxWidth: Double): List<Span> {
        val lines = ArrayList<Span>()
        var lineStart = 0
        var lineStartWidth = 0.0
        var current: Break? = null
        for (b in breaks) {
            val c = current
            if (c != null && b.widthBefore - lineStartWidth > maxWidth) {
                lines.add(Span(lineStart, c.offset, c.widthBefore - lineStartWidth))
                lineStart = c.offset
                lineStartWidth = c.widthBefore + c.trailingSpace
            }
            current = b
            if (b.forced) {
                lines.add(Span(lineStart, b.offset, b.widthBefore - lineStartWidth))
                lineStart = b.offset + 1
                lineStartWidth = 0.0
                current = null
            }
        }
        return lines
    }
}
