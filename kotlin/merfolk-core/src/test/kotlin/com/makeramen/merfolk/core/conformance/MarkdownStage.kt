package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.MarkdownPart
import com.makeramen.merfolk.core.MermaidMarkdown
import com.makeramen.merfolk.core.SourceRange
import java.io.File

// The `markdown` stage (conformance/README.md): `MermaidMarkdown.split(message.txt, isComplete)` for the message
// complete and still streaming, as `markdown.json`; and, not in the file, what the splitter promises, checked on
// both splits of every prefix of the message (docs/design/2026-11-30-markdown-fences.md). Port changes line by
// line to swift/Tests/MerfolkCoreTests/Conformance/MarkdownStage.swift.

internal object MarkdownStage {
    const val STAGE = "markdown"

    fun json(fixture: Fixtures.Fixture): JsonValue {
        val message = File(fixture.dir, "message.txt").readText(Charsets.UTF_8)
        val complete = MermaidMarkdown.split(message, true)
        val streaming = MermaidMarkdown.split(message, false)
        checkParts(message, complete)
        checkParts(message, streaming)
        checkPrefixes(message)
        return JsonObject(mapOf("complete" to partsJson(complete), "streaming" to partsJson(streaming)))
    }

    internal fun partsJson(parts: List<MarkdownPart>): JsonValue = JsonArray(
        parts.map { part ->
            when (part) {
                is MarkdownPart.Text -> JsonObject(
                    mapOf("kind" to JsonString("text"), "markdown" to JsonString(part.markdown), "range" to Fixtures.rangeJson(part.range)),
                )
                is MarkdownPart.Diagram -> JsonObject(
                    mapOf(
                        "kind" to JsonString("diagram"),
                        "index" to Json.integer(part.index),
                        "isComplete" to JsonBool(part.isComplete),
                        "source" to JsonString(part.source),
                        "range" to Fixtures.rangeJson(part.range),
                        "map" to JsonArray(
                            mapPoints(part.source).map { o ->
                                val r = part.messageRange(SourceRange(o, o, 1, 1, 1, 1))
                                JsonObject(
                                    mapOf(
                                        "source" to Json.integer(o),
                                        "offset" to Json.integer(r.start),
                                        "line" to Json.integer(r.startLine),
                                        "column" to Json.integer(r.startColumn),
                                    ),
                                )
                            },
                        ),
                    ),
                )
            }
        },
    )

    /** The start of each of [source]'s lines, and its end. */
    private fun mapPoints(source: String): List<Int> {
        val points = ArrayList<Int>()
        points.add(0)
        var i = 0
        while (i < source.length) {
            val c = source[i]
            if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < source.length && source[i + 1] == '\n') i++
                if (i + 1 < source.length) points.add(i + 1)
            }
            i++
        }
        if (points.last() != source.length) points.add(source.length)
        return points
    }

    /** The line and column of each offset of [text], as merfolk's ranges count them. */
    private fun positions(text: String): Array<IntArray> {
        val lines = IntArray(text.length + 1)
        val columns = IntArray(text.length + 1)
        var line = 1
        var lineStart = 0
        var i = 0
        while (i <= text.length) {
            lines[i] = line
            columns[i] = i - lineStart + 1
            if (i < text.length) {
                val c = text[i]
                if (c == '\n' || (c == '\r' && !(i + 1 < text.length && text[i + 1] == '\n'))) {
                    line++
                    lineStart = i + 1
                }
            }
            i++
        }
        return arrayOf(lines, columns)
    }

    private fun checkRange(what: String, r: SourceRange, at: Array<IntArray>, length: Int) {
        if (r.start < 0 || r.start > r.end || r.end > length) throw IllegalStateException("$what: range $r is not inside the message")
        if (at[0][r.start] != r.startLine || at[1][r.start] != r.startColumn || at[0][r.end] != r.endLine || at[1][r.end] != r.endColumn) {
            throw IllegalStateException("$what: the lines and columns of $r do not match its offsets")
        }
    }

    /**
     * Whether a source line is the message's text at its place, unit for unit, except for the one line break the
     * splitter writes as another: an empty line [afterLoneCarriageReturn], after a source line that ends with a
     * lone `\r`, is `\r` in the source where the message has `\n`.
     */
    internal fun sameLine(inMessage: String, inSource: String, afterLoneCarriageReturn: Boolean): Boolean =
        inMessage == inSource || (afterLoneCarriageReturn && inSource == "\r" && inMessage == "\n")

    /** The parts are in order, inside the message and apart; ranges agree with offsets; indexes count from 0; each body line maps onto the same text. */
    internal fun checkParts(message: String, parts: List<MarkdownPart>) {
        val at = positions(message)
        var end = 0
        var index = 0
        for ((i, part) in parts.withIndex()) {
            val r = part.range
            checkRange("part $i", r, at, message.length)
            if (r.start < end) throw IllegalStateException("part $i starts at ${r.start}, before the previous part's end $end")
            end = r.end
            if (part !is MarkdownPart.Diagram) continue
            if (part.index != index) throw IllegalStateException("diagram $index has index ${part.index}")
            index++
            val points = mapPoints(part.source)
            for ((k, a) in points.withIndex()) {
                val r0 = part.messageRange(SourceRange(a, a, 1, 1, 1, 1))
                if (r0.start != part.messageOffset(a)) throw IllegalStateException("diagram ${part.index}: messageRange and messageOffset differ at $a")
                checkRange("diagram ${part.index} at $a", r0, at, message.length)
                if (r0.start < r.start || r0.start > r.end) throw IllegalStateException("diagram ${part.index}: source offset $a maps outside the diagram")
                if (k + 1 >= points.size) break
                val b = points[k + 1]
                val m = r0.start
                // The message's last line, with no line break and empty once its markers and indentation are off,
                // is a line break at the source's end.
                if (m == message.length && b == part.source.length && b - a == 1 && (part.source[a] == '\n' || part.source[a] == '\r')) break
                if (m + (b - a) > message.length || !sameLine(message.substring(m, m + (b - a)), part.source.substring(a, b), a > 0 && part.source[a - 1] == '\r')) {
                    throw IllegalStateException("diagram ${part.index}: source line at $a does not map onto the same text in the message")
                }
            }
        }
    }

    /**
     * For each prefix of [message] that does not split a surrogate pair, both splits keep the rules above; and
     * while streaming, diagrams are only added, keep their index and start, never change once complete, and an
     * incomplete one's source only grows at its end.
     */
    internal fun checkPrefixes(message: String) {
        var previous: List<MarkdownPart.Diagram> = emptyList()
        for (end in 0..message.length) {
            if (end in 1 until message.length && message[end].isLowSurrogate() && message[end - 1].isHighSurrogate()) continue
            val prefix = message.substring(0, end)
            val streaming = MermaidMarkdown.split(prefix, false)
            checkParts(prefix, streaming)
            checkParts(prefix, MermaidMarkdown.split(prefix, true))
            val diagrams = streaming.filterIsInstance<MarkdownPart.Diagram>()
            if (diagrams.size < previous.size) throw IllegalStateException("prefix $end: ${diagrams.size} diagrams, ${previous.size} before")
            for (d in previous) {
                val now = diagrams[d.index]
                if (d.isComplete && now != d) throw IllegalStateException("prefix $end: complete diagram ${d.index} changed: $d to $now")
                if (now.range.start != d.range.start || !now.source.startsWith(d.source)) {
                    throw IllegalStateException("prefix $end: diagram ${d.index} did not only grow: $d to $now")
                }
            }
            previous = diagrams
        }
    }
}
