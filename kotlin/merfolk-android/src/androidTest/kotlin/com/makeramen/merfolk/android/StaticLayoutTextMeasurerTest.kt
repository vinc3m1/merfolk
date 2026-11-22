package com.makeramen.merfolk.android

import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.style.MetricAffectingSpan
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.makeramen.merfolk.core.Break
import com.makeramen.merfolk.core.FontRole
import com.makeramen.merfolk.core.TextDirection
import com.makeramen.merfolk.core.TextMeasurement
import com.makeramen.merfolk.core.TextRequest
import com.makeramen.merfolk.core.TextSpan
import com.makeramen.merfolk.core.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors

@RunWith(AndroidJUnit4::class)
class StaticLayoutTextMeasurerTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val measurer = StaticLayoutTextMeasurer.create(context)

    private fun one(text: String, maxWidth: Double = Double.POSITIVE_INFINITY): TextMeasurement =
        measurer.measure(listOf(TextRequest(text, 14.0, maxWidth)))[0]

    @Test
    fun oneLineHasItsRangeAndMetrics() {
        val m = one("Hello")
        assertEquals(1, m.lines.size)
        val line = m.lines[0]
        assertEquals(0, line.start)
        assertEquals(5, line.end)
        assertTrue(line.width > 20.0 && line.width < 60.0)
        assertTrue(line.ascent > 0.0 && line.descent > 0.0)
        assertEquals(line.ascent, line.baseline, 0.01)
        assertEquals(line.width, m.width, 0.0)
        assertEquals(line.ascent + line.descent, m.height, 0.6)
        assertFalse(m.overflowed)
    }

    /** The text of each line, with a hyphen where the line has one. */
    private fun texts(text: String, m: TextMeasurement): List<String> =
        m.lines.map { text.substring(it.start, it.end).trimEnd() + if (it.hyphen) "-" else "" }

    @Test
    fun aWordWiderThanTheWidthIsNeverSplit() {
        val text = "[everything in stock]"
        val word = one("[everything").width
        // Narrower than the first word: the text wraps at that word instead of splitting it.
        val m = one(text, word - 10.0)
        assertEquals(listOf("[everything", "in stock]"), texts(text, m))
        assertTrue(m.overflowed)
    }

    @Test
    fun textThatFitsSkipsTheWidestWordPass() {
        val before = measurer.wordPasses.get()
        // A short label well within its width: one layout, no word pass.
        val m = one("Short label", 200.0)
        assertEquals(1, m.lines.size)
        assertEquals(before, measurer.wordPasses.get())
        // Text that wraps still looks for its widest word.
        one("[everything in stock]", 40.0)
        assertEquals(before + 1, measurer.wordPasses.get())
    }

    @Test
    fun breakWordsBreaksAnOverlongWordWithHyphensAsMermaid() {
        val text = "one Supercalifragilisticexpialidocious two"
        val maxWidth = one("Supercalifra").width
        val m = measurer.measure(listOf(TextRequest(text, 14.0, maxWidth, breakWords = true)))[0]
        val lines = texts(text, m)
        assertEquals("one", lines[0])
        assertTrue("$lines", lines.size >= 3)
        // The long word's pieces but its last end with a hyphen and reach the width; words that fit stay whole.
        assertTrue("$lines", m.lines[1].hyphen)
        for (line in m.lines) if (line.hyphen) assertTrue("$lines", line.width >= maxWidth)
        assertFalse("$lines", m.lines.last().hyphen)
        assertEquals("two", lines.last().substringAfterLast(' '))
        assertEquals(text.replace(" ", ""), lines.joinToString("") { it.removeSuffix("-") }.replace(" ", ""))
    }

    @Test
    fun breakWordsKeepsAWordThatFits() {
        val text = "[everything in stock]"
        val maxWidth = one("[everything").width + 1.0
        val m = measurer.measure(listOf(TextRequest(text, 14.0, maxWidth, breakWords = true)))[0]
        assertEquals(listOf("[everything", "in stock]"), texts(text, m))
        assertTrue(m.lines.none { it.hyphen })
    }

    @Test
    fun trailingSpacesAreInTheRangeButNotTheWidth() {
        val bare = one("ab")
        val spaced = one("ab   ")
        assertEquals(5, spaced.lines[0].end)
        assertEquals(bare.width, spaced.width, 0.01)
    }

    @Test
    fun aNewlineEndsALineAndIsNotInEitherRange() {
        val m = one("one\ntwo")
        assertEquals(2, m.lines.size)
        assertEquals(0, m.lines[0].start)
        assertEquals(3, m.lines[0].end)
        assertEquals(4, m.lines[1].start)
        assertEquals(7, m.lines[1].end)
        assertTrue(m.lines[1].baseline > m.lines[0].baseline)
    }

    @Test
    fun longTextWrapsWithinTheWidthAndCoversEveryCodeUnit() {
        val text = "A node label that is long enough to wrap onto more lines"
        val m = one(text, 120.0)
        assertTrue(m.lines.size >= 3)
        var expectedStart = 0
        for (line in m.lines) {
            assertEquals(expectedStart, line.start)
            assertTrue("${line.width} fits 120", line.width <= 120.0 + 1e-6)
            expectedStart = line.end
        }
        assertEquals(text.length, m.lines.last().end)
        assertTrue(m.width <= 120.0 + 1e-6)
        assertEquals(text.length, one(text).lines.single().end)
    }

    @Test
    fun aBiggerFontScaleMeasuresWiderAndChangesTheFingerprint() {
        val scaled = StaticLayoutTextMeasurer(Typeface.DEFAULT, "system", measurer.density, 2f, Locale.US) { it * measurer.density * 2f }
        val normal = StaticLayoutTextMeasurer(Typeface.DEFAULT, "system", measurer.density, 1f, Locale.US) { it * measurer.density }
        val a = normal.measure(listOf(TextRequest("Diamond", 14.0)))[0]
        val b = scaled.measure(listOf(TextRequest("Diamond", 14.0)))[0]
        assertEquals(a.width * 2.0, b.width, a.width * 0.05)
        assertNotEquals(normal.fingerprint, scaled.fingerprint)
        val german = StaticLayoutTextMeasurer(Typeface.DEFAULT, "system", measurer.density, 1f, Locale.GERMANY) { it * measurer.density }
        assertNotEquals(normal.fingerprint, german.fingerprint)
    }

    private fun width(request: TextRequest): Double = measurer.measure(listOf(request))[0].width

    /** [text]'s width in dp with [style]'s font on its [start] until [end] and [base] elsewhere, measured directly. */
    private fun expected(text: String, base: TextStyle, start: Int = 0, end: Int = 0, style: TextStyle = base): Double {
        val paint = measurer.textPaint(14.0, base.weight)
        paint.typeface = measurer.typeface(base)
        val spanned = SpannableString(text)
        if (end > start) {
            val face = measurer.typeface(style)
            spanned.setSpan(
                object : MetricAffectingSpan() {
                    override fun updateMeasureState(p: TextPaint) { p.typeface = face }

                    override fun updateDrawState(p: TextPaint) { p.typeface = face }
                },
                start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
        }
        return Layout.getDesiredWidth(spanned, 0, text.length, paint).toDouble() / measurer.density.toDouble()
    }

    @Test
    fun weightAndSpansUseTheirFonts() {
        // Bold need not be wider in every system font, so compare with the fonts measured directly.
        val text = "Bold and code"
        val regular = TextStyle()
        val bold = TextStyle(700)
        val code = TextStyle(400, false, FontRole.MONOSPACE)
        assertEquals(expected(text, regular), width(TextRequest(text, 14.0)), 0.01)
        assertEquals(expected(text, bold), width(TextRequest(text, 14.0, weight = 700)), 0.01)
        assertEquals(expected(text, regular, 0, 4, bold), width(TextRequest(text, 14.0, spans = listOf(TextSpan(0, 4, bold)))), 0.01)
        assertEquals(expected(text, regular, 9, 13, code), width(TextRequest(text, 14.0, spans = listOf(TextSpan(9, 13, code)))), 0.01)
        // A weight-400 span inside a bold request is regular again.
        assertEquals(expected(text, regular), width(TextRequest(text, 14.0, weight = 700, spans = listOf(TextSpan(0, 13, regular)))), 0.01)
        // Monospace: narrow letters get a full cell.
        assertTrue(width(TextRequest("iiii", 14.0, spans = listOf(TextSpan(0, 4, code)))) > width(TextRequest("iiii", 14.0)) * 1.3)
    }

    @Test
    fun styledSpansWrapByTheirOwnWidths() {
        val text = "iiii iiii iiii"
        val fits = one(text).width + 1.0
        assertEquals(1, measurer.measure(listOf(TextRequest(text, 14.0, fits)))[0].lines.size)
        val code = TextStyle(400, false, FontRole.MONOSPACE)
        val m = measurer.measure(listOf(TextRequest(text, 14.0, fits, spans = listOf(TextSpan(5, 14, code)))))[0]
        assertTrue("${m.lines.size} lines", m.lines.size > 1)
    }

    @Test
    fun linesReportTheirParagraphDirection() {
        fun rtl(text: String, direction: TextDirection = TextDirection.AUTO, maxWidth: Double = Double.POSITIVE_INFINITY) =
            measurer.measure(listOf(TextRequest(text, 14.0, maxWidth, direction = direction)))[0].lines.map { it.rtl }

        assertEquals(listOf(true), rtl("שלום עולם"))
        assertEquals(listOf(true), rtl("123 مرحبا"))
        assertEquals(listOf(false), rtl("abc שלום"))
        assertEquals(listOf(false, true), rtl("abc\nשלום"))
        assertEquals(listOf(true), rtl("abc", TextDirection.RTL))
        assertEquals(listOf(false), rtl("שלום", TextDirection.LTR))
        val wrapped = rtl("שלום עולם abc def ghi", maxWidth = 50.0)
        assertTrue("$wrapped", wrapped.size > 1 && wrapped.all { it })
        // A line's width does not depend on its direction.
        val ltr = measurer.measure(listOf(TextRequest("abc def", 14.0, direction = TextDirection.LTR)))[0].width
        assertEquals(ltr, measurer.measure(listOf(TextRequest("abc def", 14.0, direction = TextDirection.RTL)))[0].width, 0.5)
    }

    @Test
    fun breakWidthsWhenAsked() {
        assertEquals(null, one("Start the process").breaks)
        val m = measurer.measure(listOf(TextRequest("Start the process", 14.0, reportBreaks = true)))[0]
        val breaks = m.breaks!!
        assertEquals(listOf(6, 10, 17), breaks.map { it.offset })
        assertEquals(listOf(false, false, true), breaks.map { it.forced })
        assertTrue(breaks[0].trailingSpace > 0.0 && breaks[1].trailingSpace > 0.0)
        assertEquals(0.0, breaks[2].trailingSpace, 0.01)
        assertTrue(breaks[0].widthBefore < breaks[1].widthBefore && breaks[1].widthBefore < breaks[2].widthBefore)
        assertEquals(m.width, breaks[2].widthBefore, 0.01)

        val paragraphs = measurer.measure(listOf(TextRequest("ab\n\ncd", 14.0, reportBreaks = true)))[0].breaks!!
        assertEquals(listOf(2, 3, 6), paragraphs.map { it.offset })
        assertEquals(listOf(true, true, true), paragraphs.map { it.forced })
        assertEquals(0.0, paragraphs[1].widthBefore, 0.0)
        assertEquals(paragraphs[0].widthBefore, paragraphs[2].widthBefore, 1.0)
    }

    @Test
    fun breakWidthsRewrapLikeTheLayout() {
        val text = "A node label that is long enough to wrap onto more lines"
        for (maxWidth in listOf(60.0, 90.0, 120.0, 200.0)) {
            val m = measurer.measure(listOf(TextRequest(text, 14.0, maxWidth, reportBreaks = true)))[0]
            // Greedy fill over the breaks, the first segment of a line always taken.
            val ends = ArrayList<Int>()
            var lineStartWidth = 0.0
            var current: Break? = null
            for (b in m.breaks!!) {
                val c = current
                if (c != null && b.widthBefore - lineStartWidth > maxWidth + 0.01) {
                    ends.add(c.offset)
                    lineStartWidth = c.widthBefore + c.trailingSpace
                }
                current = b
            }
            ends.add(text.length)
            assertEquals("at $maxWidth", m.lines.map { it.end }, ends)
        }
    }

    @Test
    fun isSafeToCallFromManyThreadsAtOnce() {
        val batch = (0 until 50).map { TextRequest("Label number $it with some words", 14.0, 120.0) }
        val expected = measurer.measure(batch)
        val pool = Executors.newFixedThreadPool(4)
        try {
            val results = pool.invokeAll((0 until 8).map { Callable { measurer.measure(batch) } }).map { it.get() }
            for (r in results) assertEquals(expected, r)
        } finally {
            pool.shutdown()
        }
    }
}
