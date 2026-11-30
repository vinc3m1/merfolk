package com.makeramen.merfolk.core

import java.io.File
import kotlin.test.Test
import kotlin.test.fail

// The streaming session's no-parse answer never changes a step. Port changes line by line to
// StreamingShortcutSweepTests.swift.
//
// Every conformance source (its first 1,500 units) streams in twice, as every prefix and in chunks of
// one to seven units, into a session with the no-parse answer and one without; the steps must be the
// same. By default every 32nd source, in path order; MERFOLK_STREAM_SWEEP=all runs every one (the
// nightly workflow does).
class StreamingShortcutSweepTest {
    @Test
    fun theNoParseAnswerNeverChangesAStep() {
        val dir = File(System.getProperty("merfolk.conformanceDir") ?: fail("merfolk.conformanceDir is not set; run the tests through Gradle"), "fixtures")
        val files = dir.walkTopDown().filter { it.isFile && it.name == "source.mmd" }.map { it.relativeTo(dir).invariantSeparatorsPath }.sorted().toList()
        val all = System.getenv("MERFOLK_STREAM_SWEEP") == "all"
        val failures = ArrayList<String>()
        var count = 0
        for ((index, name) in files.withIndex()) {
            if (!all && index % STRIDE != 0) continue
            count++
            val source = capped(File(dir, name).readText(Charsets.UTF_8))
            for (chunked in booleanArrayOf(false, true)) {
                val difference = firstDifference(source, updates(source, chunked, index)) ?: continue
                failures.add("$name (${if (chunked) "chunks" else "every prefix"}): $difference")
                break
            }
        }
        if (failures.isNotEmpty()) {
            fail("${failures.size} of $count sources stream differently with the no-parse answer:\n" + failures.take(20).joinToString("\n"))
        }
    }

    internal companion object {
        const val STRIDE = 32
        const val CAP = 1500

        /** The first [CAP] units of [source], not splitting a surrogate pair. */
        fun capped(source: String): String {
            if (source.length <= CAP) return source
            return source.substring(0, if (Character.isHighSurrogate(source[CAP - 1])) CAP - 1 else CAP)
        }

        /**
         * The streaming updates of [source]: every prefix that does not split a surrogate pair, or
         * chunks of one to seven units (from [seed]), then the whole source as final.
         */
        fun updates(source: String, chunked: Boolean, seed: Int): List<String> {
            val out = ArrayList<String>()
            var state = seed * 2654435761L + 1
            var end = 0
            out.add("")
            while (end < source.length) {
                var step = 1
                if (chunked) {
                    state = (state * 6364136223846793005L + 1442695040888963407L)
                    step = 1 + ((state ushr 33) % 7).toInt()
                }
                end = minOf(source.length, end + step)
                if (end < source.length && Character.isHighSurrogate(source[end - 1])) end++
                out.add(source.substring(0, end))
            }
            return out
        }

        /** Where a session with the no-parse answer first answers [updates] differently from one without; null when never. */
        fun firstDifference(source: String, updates: List<String>): String? {
            val fast = StreamingSession()
            val slow = StreamingSession()
            slow.fastPath = false
            for (k in 0..updates.size) {
                val text = if (k < updates.size) updates[k] else source
                val final = k == updates.size
                val a = describe(fast.update(text, final))
                val b = describe(slow.update(text, final))
                if (a != b) return "at ${text.length} units ('${tail(text)}'): $a, without it $b"
            }
            return null
        }

        fun describe(step: StreamStep): String = when (step) {
            StreamStep.Unchanged -> "unchanged"
            is StreamStep.Render -> {
                val r = step.request
                "render(${r.source.length} units, isComplete=${r.isComplete}, directionHeld=${r.directionHeld})"
            }
        }

        private fun tail(text: String): String = text.takeLast(40).replace("\n", "\\n").replace("\r", "\\r")
    }
}
