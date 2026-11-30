package com.makeramen.merfolk.core

// Markdown fences, a message split into its Markdown text and its mermaid fences
// (docs/design/2026-11-30-markdown-fences.md): stable tier. Port changes line by line to MermaidMarkdown.swift.
//
// Text is handled as UTF-16 code units. One pass over the lines, keeping CommonMark's block quotes and list
// items (the containers) and the open fenced code block.

/**
 * Splits a Markdown message into its Markdown text and its ```` ```mermaid ```` fences, so a host draws the
 * text with its Markdown library and each fence with a merfolk view. See [split].
 */
public object MermaidMarkdown {
    /**
     * The parts of [markdown], in order: Markdown text, and each mermaid fence (a fenced code block whose
     * info string's first word is `mermaid`, in any case) as a [MarkdownPart.Diagram]. Fences are read as
     * CommonMark reads them: backticks or tildes, three or more; a longer outer fence holds shorter inner
     * ones, so a mermaid example inside a ```` ````markdown ```` fence stays text; fences in list items and
     * block quotes are found, without the containers' markers. Text that is only white space is left out.
     *
     * Pass the whole message so far on every update, with [isComplete] false while it is still arriving:
     * an unclosed fence is then an incomplete diagram, and a last line that has not ended and could still
     * open or close a fence (`` ``` ``, `` ```mer ``) is held back, in no part. With [isComplete] true every
     * diagram is complete. Never throws; linear in the message's length.
     */
    @JvmStatic
    @JvmOverloads
    public fun split(markdown: String, isComplete: Boolean = true): List<MarkdownPart> = MarkdownFences(markdown, isComplete).split()
}

/** A piece of a Markdown message, from [MermaidMarkdown.split]: Markdown [Text], or a mermaid fence's [Diagram]. */
public sealed class MarkdownPart {
    /**
     * Where the part is in the message: UTF-16 offsets (end exclusive) and 1-based lines and columns, as a
     * diagnostic's range. A diagram's runs from the start of its opening fence's line to the end of its
     * closing fence's line, line break included. The parts are in order and do not overlap.
     */
    public abstract val range: SourceRange

    /**
     * Markdown text, for the host's Markdown library. It is the message's text as written, except that
     * after a diagram that closed inside a list item, the lines that still continue the item lose its
     * indentation (a block quote's `>` stays), so a paragraph there is not read as an indented code block.
     */
    public class Text internal constructor(
        public val markdown: String,
        override val range: SourceRange,
    ) : MarkdownPart() {
        override fun equals(other: Any?): Boolean = other is Text && markdown == other.markdown && range == other.range

        override fun hashCode(): Int = 31 * markdown.hashCode() + range.hashCode()

        override fun toString(): String = "MarkdownPart.Text($range, \"$markdown\")"
    }

    /** A mermaid fence: the [source] to draw, whether it [isComplete], and its [index] for the view's content id. */
    public class Diagram internal constructor(
        /**
         * The fence's body, for a view's `setSource`: the lines between the opening and the closing fence,
         * each with its line break, without the fence's indentation or the markers of the list items and
         * block quotes it is in. While the message streams, its last line may not have ended.
         */
        public val source: String,
        /**
         * True when the fence has closed (a closing fence, or the end of the list item or block quote it is
         * in) or the whole message is complete. Pass it as the view's `isComplete`: a diagram that has closed
         * finishes, and shows its errors, before the message ends.
         */
        public val isComplete: Boolean,
        /**
         * The fence's place among the message's mermaid fences, 0 for the first. It does not change as the
         * message grows, so `"$messageId-$index"` is the view's content id.
         */
        public val index: Int,
        override val range: SourceRange,
        // One entry per body line and one for the end of the body: the offset in [source], the offset in the
        // message, and the message's line and column there.
        private val map: IntArray,
    ) : MarkdownPart() {
        /**
         * The message offset of [sourceOffset], a UTF-16 offset in [source] (such as a diagnostic's start).
         * An offset outside [source] is clamped to it.
         */
        public fun messageOffset(sourceOffset: Int): Int {
            val o = clamp(sourceOffset)
            val k = entry(o)
            return map[k + 1] + (o - map[k])
        }

        /**
         * [range], a range in [source] (a diagnostic's from `validate`, `parse` or a view), as the same place
         * in the message: offsets, lines and columns. Only its offsets are read.
         */
        public fun messageRange(range: SourceRange): SourceRange {
            val s = clamp(range.start)
            val e = clamp(range.end)
            val ks = entry(s)
            val ke = entry(e)
            return SourceRange(
                map[ks + 1] + (s - map[ks]), map[ke + 1] + (e - map[ke]),
                map[ks + 2], map[ks + 3] + (s - map[ks]), map[ke + 2], map[ke + 3] + (e - map[ke]),
            )
        }

        private fun clamp(offset: Int): Int = if (offset < 0) 0 else if (offset > source.length) source.length else offset

        /** The index in [map] of the last entry at or before [offset]. */
        private fun entry(offset: Int): Int {
            var lo = 0
            var hi = map.size / 4 - 1
            while (lo < hi) {
                val mid = (lo + hi + 1) / 2
                if (map[mid * 4] <= offset) lo = mid else hi = mid - 1
            }
            return lo * 4
        }

        override fun equals(other: Any?): Boolean =
            other is Diagram && source == other.source && isComplete == other.isComplete && index == other.index &&
                range == other.range && map.contentEquals(other.map)

        override fun hashCode(): Int {
            var result = source.hashCode()
            result = 31 * result + isComplete.hashCode()
            result = 31 * result + index
            result = 31 * result + range.hashCode()
            result = 31 * result + map.contentHashCode()
            return result
        }

        override fun toString(): String =
            "MarkdownPart.Diagram(#$index, ${if (isComplete) "complete" else "incomplete"}, $range, \"$source\")"
    }
}

/** One split of a message (docs/design/2026-11-30-markdown-fences.md, "The rules"). */
internal class MarkdownFences(private val text: String, private val isComplete: Boolean) {
    private val n = text.length

    // The open containers, outermost first: a block quote or a list item; an item's content indentation in
    // columns, from where its marker's indentation starts; whether an item holds anything yet; and where each
    // one's markers end on the current line, as text (a tab partly taken is taken whole).
    private val kinds = IntArray(MAX_DEPTH)
    private val widths = IntArray(MAX_DEPTH)
    private val hasContent = BooleanArray(MAX_DEPTH)
    private val markersEnd = IntArray(MAX_DEPTH)
    private var depth = 0

    // The current line, and the cursor on it: the next unit, its column (a tab runs to the next multiple of
    // 4), and whether the tab there is partly taken.
    private var lineStart = 0
    private var lineEnd = 0
    private var pos = 0
    private var col = 0
    private var partial = false

    private var paragraphOpen = false

    // The open fenced code block: its character, length and indentation, and whether it is a mermaid fence.
    private var inFence = false
    private var fenceChar = ' '
    private var fenceLength = 0
    private var fenceIndent = 0
    private var inMermaid = false

    // The mermaid fence being read: where it starts, its body, the body's map (MarkdownPart.Diagram.map),
    // and the place after its last line read (the opening fence's or the body's).
    private var diagramStart = 0
    private var diagramLine = 0
    private val body = StringBuilder()
    private val map = ArrayList<Int>()
    private var bodyAfterOffset = 0
    private var bodyAfterLine = 0
    private var bodyAfterColumn = 0

    // The text part being gathered, from where it starts; and how many of the open containers held the last
    // diagram, whose list indentation the text after it loses.
    private val textOut = StringBuilder()
    private var textStartOffset = 0
    private var textStartLine = 1
    private var textStartColumn = 1
    private var stripDepth = 0

    // The place after the last line read.
    private var afterOffset = 0
    private var afterLine = 1
    private var afterColumn = 1

    private val parts = ArrayList<MarkdownPart>()
    private var diagrams = 0

    fun split(): List<MarkdownPart> {
        var start = 0
        var lineNo = 1
        while (start < n) {
            var end = start
            while (end < n && text[end] != '\n' && text[end] != '\r') end++
            val next = if (end == n) n else if (text[end] == '\r' && end + 1 < n && text[end + 1] == '\n') end + 2 else end + 1
            // While streaming, a line has not ended until its line break has, and a lone \r at the very end may
            // still be the first half of \r\n.
            val unfinished = !isComplete && (end == n || (text[end] == '\r' && end + 1 == n))
            if (!line(start, end, next, lineNo, unfinished)) break
            start = next
            lineNo++
        }
        if (inFence && inMermaid) finishDiagram(bodyAfterOffset, bodyAfterLine, bodyAfterColumn, false)
        flushText(afterOffset, afterLine, afterColumn)
        return parts
    }

    /** Reads one line; false when it is held back, which ends the split. */
    private fun line(start: Int, end: Int, next: Int, lineNo: Int, unfinished: Boolean): Boolean {
        lineStart = start
        lineEnd = end
        pos = start
        col = 0
        partial = false
        // Continue the open containers.
        var matched = 0
        while (matched < depth) {
            if (kinds[matched] == QUOTE) {
                if (!quoteMarker()) break
            } else {
                val ind = indent()
                if (restBlank()) {
                    if (!hasContent[matched]) break
                    advanceColumns(ind)
                } else if (ind >= widths[matched]) {
                    advanceColumns(widths[matched])
                } else {
                    break
                }
            }
            markersEnd[matched] = restStart()
            matched++
        }
        val allMatched = matched == depth
        // Only spaces so far where a container's markers should be: the line may still continue it.
        if (unfinished && !allMatched && restBlank()) return false
        if (inFence) {
            if (allMatched) {
                if (unfinished && mayClose()) return false
                if (closingFence()) {
                    setAfter(start, end, next, lineNo)
                    inFence = false
                    if (inMermaid) {
                        finishDiagram(afterOffset, afterLine, afterColumn, true)
                        stripDepth = depth
                    } else {
                        appendText(start, next, matched)
                    }
                    return true
                }
                if (inMermaid) {
                    advanceColumns(minOf(indent(), fenceIndent))
                    addBodyLine(restStart(), end, next, lineNo)
                } else {
                    appendText(start, next, matched)
                }
                setAfter(start, end, next, lineNo)
                return true
            }
            // The container the fence is in has ended, and the fence with it.
            inFence = false
            if (inMermaid) {
                finishDiagram(bodyAfterOffset, bodyAfterLine, bodyAfterColumn, true)
                stripDepth = matched
            }
        }
        // Open new containers. An empty item, or an ordered one that does not start at 1, does not
        // interrupt a paragraph.
        val mayInterrupt = allMatched && paragraphOpen
        var opened = 0
        while (matched + opened < MAX_DEPTH) {
            val ind = indent()
            if (ind > 3) break
            val f = firstNonSpace()
            if (f >= lineEnd) break
            if (text[f] == '>') {
                quoteMarker()
                push(matched + opened, QUOTE, 0, false)
                opened++
                continue
            }
            val markerEnd = listMarkerEnd(f)
            if (markerEnd < 0 || thematicBreak(f)) break
            val empty = skipSpaces(markerEnd) >= lineEnd
            if (mayInterrupt && opened == 0 && (empty || (isDigit(text[f]) && !isOne(f, markerEnd - 1)))) break
            advanceColumns(ind)
            val markerWidth = markerEnd - pos
            pos = markerEnd
            col += markerWidth
            val spaces = indent()
            val width: Int
            if (empty || spaces >= 5) {
                width = ind + markerWidth + 1
                if (!empty) advanceColumns(1)
            } else {
                width = ind + markerWidth + spaces
                advanceColumns(spaces)
            }
            push(matched + opened, ITEM, width, !empty)
            opened++
        }
        val blank = restBlank()
        if (unfinished && mayOpenMermaid()) return false
        // A paragraph's lazy continuation line keeps its containers open.
        val lazy = !allMatched && opened == 0 && paragraphOpen && !blank && !startsBlock()
        if (!lazy) {
            if (stripDepth > matched) stripDepth = matched
            if (opened > 0 || !allMatched) paragraphOpen = false
            depth = matched + opened
        }
        if (lazy) {
            markContent()
            appendText(start, next, matched)
        } else if (blank) {
            paragraphOpen = false
            appendText(start, next, matched)
        } else {
            val ind = indent()
            val f = firstNonSpace()
            val run = if (ind <= 3) fenceRun(f) else 0
            markContent()
            if (run > 0) {
                paragraphOpen = false
                inFence = true
                fenceChar = text[f]
                fenceLength = run
                fenceIndent = ind
                inMermaid = isMermaidInfo(f + run)
                if (inMermaid) {
                    startDiagram(start, lineNo)
                    setAfter(start, end, next, lineNo)
                    bodyAfterOffset = afterOffset
                    bodyAfterLine = afterLine
                    bodyAfterColumn = afterColumn
                    return true
                }
            } else if (ind >= 4) {
                // An indented code block, or a paragraph's continuation: the paragraph stays as it was.
            } else if (atxHeading(f) || thematicBreak(f)) {
                paragraphOpen = false
            } else {
                paragraphOpen = true
            }
            appendText(start, next, matched)
        }
        setAfter(start, end, next, lineNo)
        return true
    }

    /** Sets the place after the line from [start] to [end] (its line break up to [next]). */
    private fun setAfter(start: Int, end: Int, next: Int, lineNo: Int) {
        if (next > end) {
            afterOffset = next
            afterLine = lineNo + 1
            afterColumn = 1
        } else {
            afterOffset = end
            afterLine = lineNo
            afterColumn = end - start + 1
        }
    }

    private fun push(index: Int, kind: Int, width: Int, content: Boolean) {
        if (index > 0 && kinds[index - 1] == ITEM) hasContent[index - 1] = true
        kinds[index] = kind
        widths[index] = width
        hasContent[index] = content
        markersEnd[index] = restStart()
    }

    /** The innermost container now holds something. */
    private fun markContent() {
        if (depth > 0 && kinds[depth - 1] == ITEM) hasContent[depth - 1] = true
    }

    /** The text line from [start] to [next], without the list indentation of the containers that held the last diagram. */
    private fun appendText(start: Int, next: Int, matched: Int) {
        val k = minOf(stripDepth, matched)
        var from = start
        for (i in 0 until k) {
            val to = markersEnd[i]
            if (kinds[i] == QUOTE) textOut.append(text, from, to)
            from = to
        }
        textOut.append(text, from, next)
    }

    /** Ends the text part at the given place: a part unless it is only white space. */
    private fun flushText(offset: Int, line: Int, column: Int) {
        var blank = true
        for (i in 0 until textOut.length) {
            val u = textOut[i]
            if (u != ' ' && u != '\t' && u != '\n' && u != '\r') {
                blank = false
                break
            }
        }
        if (!blank) {
            parts.add(MarkdownPart.Text(textOut.toString(), SourceRange(textStartOffset, offset, textStartLine, textStartColumn, line, column)))
        }
        textOut.setLength(0)
    }

    private fun startDiagram(start: Int, lineNo: Int) {
        flushText(start, lineNo, 1)
        diagramStart = start
        diagramLine = lineNo
        body.setLength(0)
        map.clear()
    }

    /** A body line: from [contentStart], after the markers and the fence's indentation, to [next]. */
    private fun addBodyLine(contentStart: Int, end: Int, next: Int, lineNo: Int) {
        map.add(body.length)
        map.add(contentStart)
        map.add(lineNo)
        map.add(contentStart - lineStart + 1)
        body.append(text, contentStart, next)
        if (next > end) {
            bodyAfterOffset = next
            bodyAfterLine = lineNo + 1
            bodyAfterColumn = 1
        } else {
            bodyAfterOffset = end
            bodyAfterLine = lineNo
            bodyAfterColumn = end - lineStart + 1
        }
    }

    /** The diagram ends at the given place: [closed] by its closing fence or its container. */
    private fun finishDiagram(offset: Int, line: Int, column: Int, closed: Boolean) {
        map.add(body.length)
        map.add(bodyAfterOffset)
        map.add(bodyAfterLine)
        map.add(bodyAfterColumn)
        val range = SourceRange(diagramStart, offset, diagramLine, 1, line, column)
        parts.add(MarkdownPart.Diagram(body.toString(), closed || isComplete, diagrams, range, map.toIntArray()))
        diagrams++
        inMermaid = false
        textStartOffset = offset
        textStartLine = line
        textStartColumn = column
    }

    /** Takes a block quote's marker: `>` after at most 3 columns, and one space or tab after it. */
    private fun quoteMarker(): Boolean {
        val ind = indent()
        val f = firstNonSpace()
        if (ind > 3 || f >= lineEnd || text[f] != '>') return false
        advanceColumns(ind)
        pos++
        col++
        partial = false
        if (pos < lineEnd && isSpace(text[pos])) advanceColumns(1)
        return true
    }

    /** The end of the list marker at [f] (`-`, `+`, `*`, or 1 to 9 digits and `.` or `)`, then a space, a tab or the line's end), or -1. */
    private fun listMarkerEnd(f: Int): Int {
        val c = text[f]
        var i = f
        if (c == '-' || c == '+' || c == '*') {
            i = f + 1
        } else {
            while (i < lineEnd && isDigit(text[i])) i++
            if (i == f || i - f > 9 || i >= lineEnd || (text[i] != '.' && text[i] != ')')) return -1
            i++
        }
        return if (i >= lineEnd || isSpace(text[i])) i else -1
    }

    /** Whether the digits from [f] up to [end] (not included) are the number 1. */
    private fun isOne(f: Int, end: Int): Boolean {
        for (i in f until end - 1) {
            if (text[i] != '0') return false
        }
        return text[end - 1] == '1'
    }

    /** Three or more `-`, `*` or `_` from [f], with only spaces and tabs between and after. */
    private fun thematicBreak(f: Int): Boolean {
        if (f >= lineEnd) return false
        val c = text[f]
        if (c != '-' && c != '*' && c != '_') return false
        var count = 0
        for (i in f until lineEnd) {
            val u = text[i]
            if (u == c) count++ else if (!isSpace(u)) return false
        }
        return count >= 3
    }

    /** One to six `#` from [f], then a space, a tab or the line's end. */
    private fun atxHeading(f: Int): Boolean {
        var i = f
        while (i < lineEnd && text[i] == '#') i++
        val count = i - f
        return count in 1..6 && (i >= lineEnd || isSpace(text[i]))
    }

    /** Whether the rest of the line starts another block (a fence, a heading, a thematic break), so is not a lazy line. */
    private fun startsBlock(): Boolean {
        if (indent() > 3) return false
        val f = firstNonSpace()
        return fenceRun(f) > 0 || atxHeading(f) || thematicBreak(f)
    }

    /** The length of the opening fence at [f] (three or more backticks or tildes; no backtick after backticks), or 0. */
    private fun fenceRun(f: Int): Int {
        if (f >= lineEnd) return 0
        val c = text[f]
        if (c != '`' && c != '~') return 0
        var i = f
        while (i < lineEnd && text[i] == c) i++
        val run = i - f
        if (run < 3) return 0
        if (c == '`') {
            while (i < lineEnd) {
                if (text[i] == '`') return 0
                i++
            }
        }
        return run
    }

    /** Whether the info string from [from] has `mermaid`, in any case, as its first word. */
    private fun isMermaidInfo(from: Int): Boolean {
        val j = skipSpaces(from)
        var k = j
        while (k < lineEnd && !isSpace(text[k])) k++
        return k - j == MERMAID.length && matchesMermaid(j, k)
    }

    /** Whether the units from [from] to [to] are the start of `mermaid`, in any ASCII case. */
    private fun matchesMermaid(from: Int, to: Int): Boolean {
        if (to - from > MERMAID.length) return false
        for (i in from until to) {
            var u = text[i]
            if (u in 'A'..'Z') u += 32
            if (u != MERMAID[i - from]) return false
        }
        return true
    }

    /** A closing fence: the open fence's character, at least as many, after at most 3 columns, then only spaces and tabs. */
    private fun closingFence(): Boolean {
        if (indent() > 3) return false
        val f = firstNonSpace()
        var i = f
        while (i < lineEnd && text[i] == fenceChar) i++
        if (i - f < fenceLength) return false
        return skipSpaces(i) >= lineEnd
    }

    /** An unfinished line in a fence that may still become its closing fence: spaces, perhaps a run of the fence's character, spaces. */
    private fun mayClose(): Boolean {
        var i = firstNonSpace()
        while (i < lineEnd && text[i] == fenceChar) i++
        return skipSpaces(i) >= lineEnd
    }

    /** An unfinished line that is, or may still become, an opening mermaid fence. */
    private fun mayOpenMermaid(): Boolean {
        if (indent() > 3) return false
        val f = firstNonSpace()
        if (f >= lineEnd) return true
        val c = text[f]
        if (c != '`' && c != '~') return false
        var i = f
        while (i < lineEnd && text[i] == c) i++
        if (i >= lineEnd) return true
        if (i - f < 3) return false
        if (c == '`') {
            for (k in i until lineEnd) {
                if (text[k] == '`') return false
            }
        }
        val j = skipSpaces(i)
        var k = j
        while (k < lineEnd && !isSpace(text[k])) k++
        // A word that has ended must be `mermaid`; one still arriving, the start of it.
        return if (k < lineEnd) k - j == MERMAID.length && matchesMermaid(j, k) else matchesMermaid(j, k)
    }

    /** Columns of spaces and tabs from the cursor. */
    private fun indent(): Int {
        var i = pos
        var c = col
        while (i < lineEnd) {
            val u = text[i]
            if (u == ' ') c++ else if (u == '\t') c = (c / 4 + 1) * 4 else break
            i++
        }
        return c - col
    }

    /** Takes [count] columns of spaces and tabs; a tab wider than what is left is taken in part. */
    private fun advanceColumns(count: Int) {
        var left = count
        while (left > 0 && pos < lineEnd) {
            val u = text[pos]
            if (u == ' ') {
                pos++
                col++
                left--
                partial = false
            } else if (u == '\t') {
                val tabEnd = (col / 4 + 1) * 4
                val width = tabEnd - col
                if (width <= left) {
                    pos++
                    col = tabEnd
                    left -= width
                    partial = false
                } else {
                    col += left
                    left = 0
                    partial = true
                }
            } else {
                break
            }
        }
    }

    /** Where the rest of the line starts as text: a tab partly taken is taken whole. */
    private fun restStart(): Int = if (partial) pos + 1 else pos

    private fun firstNonSpace(): Int = skipSpaces(pos)

    private fun skipSpaces(from: Int): Int {
        var i = from
        while (i < lineEnd && isSpace(text[i])) i++
        return i
    }

    private fun restBlank(): Boolean = firstNonSpace() >= lineEnd

    private fun isSpace(u: Char): Boolean = u == ' ' || u == '\t'

    private fun isDigit(u: Char): Boolean = u in '0'..'9'

    private companion object {
        const val QUOTE = 0
        const val ITEM = 1

        /** At most this many containers are open at once; a marker past that is text. */
        const val MAX_DEPTH = 64

        const val MERMAID = "mermaid"
    }
}
