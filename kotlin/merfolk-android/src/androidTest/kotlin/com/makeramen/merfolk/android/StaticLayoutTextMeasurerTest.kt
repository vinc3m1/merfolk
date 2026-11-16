package com.makeramen.merfolk.android

import android.graphics.Typeface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.makeramen.merfolk.core.TextMeasurement
import com.makeramen.merfolk.core.TextRequest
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
