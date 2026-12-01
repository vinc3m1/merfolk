package com.makeramen.merfolk.core

import com.makeramen.merfolk.core.conformance.Json
import com.makeramen.merfolk.core.conformance.MarkdownStage
import kotlin.test.Test
import kotlin.test.assertEquals

// MermaidMarkdown.split on seeded random messages (MarkdownMessages.kt), beyond what the corpus's hand-written
// messages pin (conformance/fixtures/markdown/): setext headings, lists with diagrams and text after them, nested
// lists and quotes, fences left open, CR, CRLF and LF mixed, tabs. For each message, both splits keep the parts'
// rules and every prefix keeps the streaming promises (no diagram removed, index and start fixed, a complete
// diagram never changes, an incomplete one's source only grows), as the conformance runner checks them
// (MarkdownStage); and the complete split finds exactly the generator's diagrams, line for line, with a part
// starting at each line that leaves a list item that held one. Port changes line by line to
// swift/Tests/MerfolkCoreTests/MarkdownSplitPropertyTests.swift, which splits the same messages: the second test
// pins the messages and both splits of each, so the two languages agree on them.
class MarkdownSplitPropertyTest {
    @Test
    fun everyMessageKeepsTheSplittersPromises() {
        val gen = MarkdownMessages(SEED + OFFSET)
        val failures = ArrayList<String>()
        var count = 0
        for (i in 0 until COUNT) {
            val m = gen.next()
            val problem = try {
                problem(m)
            } catch (e: IllegalStateException) {
                e.message
            }
            if (problem == null) continue
            count++
            if (failures.size < MAX_MESSAGES) failures.add("message #$i" + (if (OFFSET != 0) " (MERFOLK_MARKDOWN_OFFSET=$OFFSET)" else "") + ": $problem\n  ${Json.write(com.makeramen.merfolk.core.conformance.JsonString(m.text))}")
        }
        if (count > 0) throw AssertionError("$count of $COUNT messages break a promise; the first ${failures.size}:\n\n" + failures.joinToString("\n\n"))
    }

    /** What is wrong with [m]'s splits, or null. */
    private fun problem(m: MarkdownMessage): String? {
        val complete = MermaidMarkdown.split(m.text, true)
        val streaming = MermaidMarkdown.split(m.text, false)
        MarkdownStage.checkParts(m.text, complete)
        MarkdownStage.checkParts(m.text, streaming)
        MarkdownStage.checkPrefixes(m.text)
        val found = complete.filterIsInstance<MarkdownPart.Diagram>()
        val bodies = found.map { lines(it.source) }
        if (bodies != m.diagrams) return "the diagrams are $bodies, not ${m.diagrams}"
        if (found.any { !it.isComplete }) return "a diagram of the complete message is incomplete"
        val streamed = streaming.count { it is MarkdownPart.Diagram }
        if (streamed != m.diagrams.size) return "streaming, $streamed diagrams, not ${m.diagrams.size}"
        val starts = complete.map { it.range.start }.toSet()
        for (cut in m.cuts) {
            if (cut !in starts) return "no part starts at $cut, where a line leaves a list item that held a diagram (parts at ${complete.map { it.range.start }})"
        }
        return null
    }

    /** A diagram's source as lines: cut at each line break, white space at their ends dropped, no line after the last break. */
    private fun lines(source: String): List<String> {
        val out = ArrayList<String>()
        var start = 0
        var i = 0
        while (i < source.length) {
            val c = source[i]
            if (c == '\n' || c == '\r') {
                out.add(source.substring(start, i).trimEnd(' ', '\t'))
                if (c == '\r' && i + 1 < source.length && source[i + 1] == '\n') i++
                start = i + 1
            }
            i++
        }
        if (start < source.length) out.add(source.substring(start).trimEnd(' ', '\t'))
        return out
    }

    @Test
    fun bothLanguagesSplitTheMessagesAlike() {
        // FNV-1a (32 bits) over the messages' UTF-16 units, and over both splits of each as the corpus writes them,
        // each followed by the unit 0xFFFF; the same numbers in MarkdownSplitPropertyTests.swift.
        val gen = MarkdownMessages(SEED)
        var messages = 0x811c9dc5.toInt()
        var splits = 0x811c9dc5.toInt()
        var length = 0
        for (i in 0 until PINNED) {
            val m = gen.next()
            length += m.text.length
            for (c in m.text) messages = (messages xor c.code) * 16777619
            messages = (messages xor 0xFFFF) * 16777619
            for (complete in listOf(true, false)) {
                for (c in Json.write(MarkdownStage.partsJson(MermaidMarkdown.split(m.text, complete)))) splits = (splits xor c.code) * 16777619
                splits = (splits xor 0xFFFF) * 16777619
            }
        }
        assertEquals(MESSAGES_PIN, "$length ${Integer.toHexString(messages)}", "the messages")
        assertEquals(SPLITS_PIN, Integer.toHexString(splits), "both splits of the messages")
    }

    private companion object {
        const val SEED = 20261201

        /** Messages a run checks: 300, or the `MERFOLK_MARKDOWN_MESSAGES` environment variable (the nightly run). */
        val COUNT = System.getenv("MERFOLK_MARKDOWN_MESSAGES")?.toIntOrNull()?.takeIf { it > 0 } ?: 300

        /** Added to the seed by the `MERFOLK_MARKDOWN_OFFSET` environment variable: the nightly run's number. */
        val OFFSET = System.getenv("MERFOLK_MARKDOWN_OFFSET")?.toIntOrNull() ?: 0

        val MAX_MESSAGES = System.getenv("MERFOLK_INVARIANT_MESSAGES")?.toIntOrNull() ?: 12

        /** The messages the pins cover, the first of the pinned seed. */
        const val PINNED = 300
        const val MESSAGES_PIN = "73238 33d3ced2"
        const val SPLITS_PIN = "376b151f"
    }
}
