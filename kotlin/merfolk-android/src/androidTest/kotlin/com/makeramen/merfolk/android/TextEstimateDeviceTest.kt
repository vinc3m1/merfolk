package com.makeramen.merfolk.android

import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.makeramen.merfolk.core.EstimatedSize
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What the first frame of a list row costs the main thread for its placeholder's height: the guess
 * from the text, `EstimatedSize.ofText` (list defaults design, section 1), on the main thread of a
 * device, for a chat-sized diagram, one at the scan's limit and the longest a source can be. Each is
 * timed as the best of five runs of 200 calls, after a warm-up, and logged under the tag
 * `TextEstimate`. A smoke timing, on a device, with a generous bound (the CI emulator takes about
 * 90 µs a call): what the guess reads is counted exactly in the core (`EstimatedSizeTest
 * .theGuessReadsAtMostTheScanWhateverTheSource`: at most about two reads of each of the scan's 8,192
 * code units whatever the source, so the longest source costs what one at the limit does).
 */
@RunWith(AndroidJUnit4::class)
class TextEstimateDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun lines(header: String, line: String, units: Int): String {
        val sb = StringBuilder(header)
        var i = 0
        while (sb.length < units) sb.append(line.replace("#", (i++).toString()))
        return sb.toString()
    }

    /** Microseconds per call on the main thread: the best of five runs of 200. */
    private fun microsPerCall(source: String): Double {
        var best = Double.MAX_VALUE
        instrumentation.runOnMainSync {
            repeat(200) { EstimatedSize.ofText(source) }
            repeat(5) {
                val start = SystemClock.elapsedRealtimeNanos()
                repeat(200) { EstimatedSize.ofText(source) }
                val each = (SystemClock.elapsedRealtimeNanos() - start) / 200.0 / 1000.0
                if (each < best) best = each
            }
        }
        return best
    }

    @Test
    fun theGuessFromTheTextIsCheapOnTheMainThread() {
        val cases = listOf(
            "a chat-sized flowchart (12 statements)" to lines("flowchart TD\n", "  n#[Step #] --> n#b[Next #]\n", 360),
            "a sequence diagram at the scan's limit (8,192 units)" to lines("sequenceDiagram\n", "  Alice->>Bob: message number #\n", 8_192),
            "the core's longest source (50,000 units)" to lines("sequenceDiagram\n", "  Alice->>Bob: message number #\n", 50_000),
            "the same, not ASCII (50,000 units)" to lines("sequenceDiagram\n", "  Алиса->>Боб: сообщение номер #\n", 50_000),
        )
        var worst = 0.0
        for ((name, source) in cases) {
            val us = microsPerCall(source)
            Log.i("TextEstimate", "%s: %.1f µs a call (%s)".format(name, us, EstimatedSize.ofText(source)))
            if (us > worst) worst = us
        }
        assertTrue("the guess takes at most 2 ms a call on the main thread (worst %.1f µs)".format(worst), worst < 2_000.0)
    }
}
