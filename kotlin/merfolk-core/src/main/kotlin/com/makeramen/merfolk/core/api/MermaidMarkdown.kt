package com.makeramen.merfolk.core

// Markdown fences, a message split into its Markdown text and its mermaid fences
// (docs/design/2026-11-30-markdown-fences.md): stable tier. Port changes line by line to MermaidMarkdown.swift.
//
// Text is handled as UTF-16 code units. One pass over the lines, keeping CommonMark's block quotes and list
// items (the containers) and the open leaf block (a paragraph or a fenced code block).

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
     * Tabs before a block's text (or in a line's indentation that decides what the line is) are spaces there,
     * and a lazy line that would start a block there (a setext underline) is indented 4 columns more, so each
     * reads as in the message. That text ends where a line leaves the item, and the next part starts there, so
     * a later item of the list (`2. Next step`) is read as a list item, not as more of the text before it.
     *
     * Each text part is read alone, so a reference link (`[x][a]`, `[a]`) whose definition (`[a]: /url`) is in
     * another part of the message is not a link in it. To keep such links, give the Markdown library the whole
     * message's definitions: put the definition lines, in the message's order, and a blank line before each text
     * part (a definition draws nothing), or pass them as the library's reference map where it takes one.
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
         * block quotes it is in. An empty line after one that ends with a lone `\r` ends with `\r` too, so the
         * two are not read as one `\r\n`. The message's last line, with no line break, that is empty once the
         * indentation and markers are off is a line break, so it is not lost. While the message streams, its
         * last line may not have ended.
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

    /** A block quote or a list item. */
    private enum class ContainerKind { QUOTE, ITEM }

    /**
     * An open container: its [kind]; an item's content indentation in columns, from where its marker's
     * indentation starts; whether an item holds anything yet; and where its markers end on the current line:
     * the unit (a tab partly taken is the tab) and the column.
     */
    private class Container(val kind: ContainerKind, val width: Int, var hasContent: Boolean, var markersPos: Int, var markersColumn: Int)

    /**
     * The open leaf block, which decides what the next line can be. Each line leaves one of these, so every
     * kind of line is a decision about it.
     */
    private sealed class Leaf {
        /**
         * Nothing a line can continue: before the first line, and after a blank line, a heading (ATX or setext),
         * a thematic break, an indented code block or a fence.
         */
        data object None : Leaf()

        /**
         * A paragraph: a lazy line continues it, a setext underline makes it a heading, and an empty item or an
         * ordered one that does not start at 1 cannot interrupt it.
         */
        data object Paragraph : Leaf()

        /**
         * A fenced code block: its character, length and indentation; and the diagram being read when it is a
         * mermaid fence, null for any other (whose lines are text).
         */
        class Fence(val char: Char, val length: Int, val indent: Int, val diagram: OpenDiagram?) : Leaf()
    }

    /**
     * A mermaid fence being read: where it starts, its body, the body's map (MarkdownPart.Diagram.map), and the
     * place after its last line read (the opening fence's or the body's).
     */
    private class OpenDiagram(val start: Int, val line: Int) {
        val body = StringBuilder()
        val map = ArrayList<Int>()
        var afterOffset = 0
        var afterLine = 0
        var afterColumn = 0
    }

    // The open containers, outermost first; past [depth] are closed ones whose places are reused.
    private val containers = ArrayList<Container>()
    private var depth = 0

    // The current line, and the cursor on it: the next unit, its column (a tab runs to the next multiple of
    // 4), and whether the tab there is partly taken.
    private var lineStart = 0
    private var lineEnd = 0
    private var pos = 0
    private var col = 0
    private var partial = false

    private var leaf: Leaf = Leaf.None

    // The open paragraph's text while it may still be only link reference definitions (its first line starts
    // with `[`): each line from its first unit that is not a space or tab, with `\n`, as CommonMark keeps it.
    private val paragraphText = StringBuilder()
    private var mayBeDefinitions = false

    // The text part being gathered, from where it starts; and how many of the open containers held the last
    // diagram, whose list indentation the text after it loses.
    private val textOut = StringBuilder()
    private var textStartOffset = 0
    private var textStartLine = 1
    private var textStartColumn = 1
    private var stripDepth = 0

    // The cursor of a text line being written without the list indentation: the next unit and its column.
    private var outPos = 0
    private var outColumn = 0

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
        val open = leaf
        if (open is Leaf.Fence && open.diagram != null) {
            finishDiagram(open.diagram, open.diagram.afterOffset, open.diagram.afterLine, open.diagram.afterColumn, false)
        }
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
            if (containers[matched].kind == ContainerKind.QUOTE) {
                if (!quoteMarker()) break
            } else {
                val ind = indent()
                if (restBlank()) {
                    if (!containers[matched].hasContent) break
                    advanceColumns(ind)
                } else if (ind >= containers[matched].width) {
                    advanceColumns(containers[matched].width)
                } else {
                    break
                }
            }
            containers[matched].markersPos = pos
            containers[matched].markersColumn = col
            matched++
        }
        val allMatched = matched == depth
        // Whether the line leaves a list item that was open before it, which its indentation kept it out of.
        val outOfItem = !allMatched && containers[matched].kind == ContainerKind.ITEM
        // Only spaces so far where a container's markers should be: the line may still continue it.
        if (unfinished && !allMatched && restBlank()) return false
        val fence = leaf
        if (fence is Leaf.Fence) {
            val diagram = fence.diagram
            if (allMatched) {
                if (unfinished && mayClose(fence)) return false
                if (closingFence(fence)) {
                    setAfter(start, end, next, lineNo)
                    leaf = Leaf.None
                    if (diagram != null) {
                        finishDiagram(diagram, afterOffset, afterLine, afterColumn, true)
                        stripDepth = depth
                    } else {
                        appendText(start, next, matched, col + indent(), 0, 0)
                    }
                    return true
                }
                if (diagram != null) {
                    advanceColumns(minOf(indent(), fence.indent))
                    addBodyLine(diagram, restStart(), end, next, lineNo)
                } else {
                    // CommonMark takes up to the fence's indentation off the line, and a tab it or the containers
                    // take in part is spaces. Whether a line closes the fence depends on its indentation being under
                    // 4 columns.
                    val taken = minOf(indent(), fence.indent)
                    val limit = if (closingRun(fence)) 4 else 0
                    appendText(start, next, matched, col + if (partial && taken == 0) 1 else taken, 0, limit)
                }
                setAfter(start, end, next, lineNo)
                return true
            }
            // The container the fence is in has ended, and the fence with it.
            leaf = Leaf.None
            if (diagram != null) {
                finishDiagram(diagram, diagram.afterOffset, diagram.afterLine, diagram.afterColumn, true)
                stripDepth = matched
            }
        }
        // Whether the line leaves a list item that held the last diagram (which matters if it is not lazy).
        var leavesItem = false
        for (i in matched until stripDepth) {
            if (containers[i].kind == ContainerKind.ITEM) leavesItem = true
        }
        // Open new containers. A line in every container of an open paragraph may interrupt it, but not with
        // an empty item or an ordered one that does not start at 1; or it may be its setext underline.
        val inParagraph = allMatched && isParagraph
        var opened = 0
        while (matched + opened < MAX_DEPTH) {
            val ind = indent()
            if (ind > 3) break
            val f = firstNonSpace()
            if (f >= lineEnd) break
            if (text[f] == '>') {
                quoteMarker()
                push(matched + opened, ContainerKind.QUOTE, 0, false)
                opened++
                continue
            }
            val markerEnd = listMarkerEnd(f)
            if (markerEnd < 0 || thematicBreak(f)) break
            val empty = skipSpaces(markerEnd) >= lineEnd
            if (inParagraph && opened == 0 && (empty || (isDigit(text[f]) && !isOne(f, markerEnd - 1)))) break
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
            push(matched + opened, ContainerKind.ITEM, width, !empty)
            opened++
        }
        val blank = restBlank()
        if (unfinished && mayOpenMermaid()) return false
        // A paragraph's lazy continuation line keeps its containers open.
        val lazy = !allMatched && opened == 0 && isParagraph && !blank && !startsBlock()
        if (!lazy) {
            if (stripDepth > matched) {
                // The text after the diagram, read without the item's indentation, ends here: a host's Markdown
                // library reads each text part alone, and would take `2. Next` as more of a paragraph before it.
                if (leavesItem) flushText(start, lineNo, 1)
                stripDepth = matched
            }
            // A paragraph ends with its container, and cannot go on in a new one.
            if (opened > 0 || !allMatched) leaf = Leaf.None
            depth = matched + opened
        }
        if (lazy) {
            markContent()
            paragraphLine(true)
            appendText(start, next, matched, col + indent(), shieldColumns(matched), 0)
        } else if (blank) {
            leaf = Leaf.None
            // In an indented code block, a blank line's text starts 4 columns in.
            appendText(start, next, matched, col + minOf(indent(), 4), 0, 0)
        } else {
            val ind = indent()
            val f = firstNonSpace()
            val run = if (ind <= 3) fenceRun(f) else 0
            // Where the leaf's text starts: after the line's indentation, or 4 columns in for an indented code block.
            var textColumn = col + ind
            // The indentation that would make the line something else, when its widths still decide what it is.
            var limit = 0
            markContent()
            if (run > 0) {
                val diagram = if (isMermaidInfo(f + run)) startDiagram(start, lineNo) else null
                leaf = Leaf.Fence(text[f], run, ind, diagram)
                if (diagram != null) {
                    setAfter(start, end, next, lineNo)
                    diagram.afterOffset = afterOffset
                    diagram.afterLine = afterLine
                    diagram.afterColumn = afterColumn
                    return true
                }
            } else if (ind >= 4) {
                // An indented code block, or a paragraph's continuation: the leaf stays as it was. A code line that
                // leaves an item is not indented as far as the item's width.
                if (isParagraph) {
                    paragraphLine(true)
                } else {
                    textColumn = col + 4
                    if (outOfItem && opened == 0) limit = containers[matched].width
                }
            } else if (atxHeading(f) || thematicBreak(f)) {
                leaf = Leaf.None
            } else if (inParagraph && opened == 0 && setextUnderline(f)) {
                if (mayBeDefinitions && onlyDefinitions()) {
                    // CommonMark takes the definitions off first, and with nothing left the underline is the
                    // paragraph's text, which goes on; it cannot be a definition, nor can what follows it.
                    mayBeDefinitions = false
                    paragraphText.setLength(0)
                } else {
                    // The paragraph is a heading now, which no line continues.
                    leaf = Leaf.None
                }
            } else {
                paragraphLine(isParagraph)
                leaf = Leaf.Paragraph
            }
            appendText(start, next, matched, textColumn, 0, limit)
        }
        setAfter(start, end, next, lineNo)
        return true
    }

    /** Whether the open leaf is a paragraph. */
    private val isParagraph: Boolean
        get() = leaf == Leaf.Paragraph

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

    private fun push(index: Int, kind: ContainerKind, width: Int, content: Boolean) {
        if (index > 0 && containers[index - 1].kind == ContainerKind.ITEM) containers[index - 1].hasContent = true
        val container = Container(kind, width, content, pos, col)
        if (index < containers.size) containers[index] = container else containers.add(container)
    }

    /** The innermost container now holds something. */
    private fun markContent() {
        if (depth > 0 && containers[depth - 1].kind == ContainerKind.ITEM) containers[depth - 1].hasContent = true
    }

    /**
     * The text line from [start] to [next], without the list indentation of the containers that held the last
     * diagram (their block quotes' markers stay). Once indentation is gone a tab after it may span other columns,
     * so on such a line the tabs before [textColumn], where its leaf block's text starts (all of a tab that runs
     * past it), are written as the spaces they span in the message. A lazy line that would start a block without
     * that indentation is written [shield] columns further in (one more after a `>` with no space, which takes
     * one), where it is the paragraph's text again (see [shieldColumns]). A tab past [textColumn] is kept, so code
     * shows as written, except in the indentation of a line whose width decides what it is: with a [limit] (0 for
     * none), the line's indentation from the cursor reaching [limit] columns makes it something else (it would not
     * close its fence, or would continue an item it leaves). When the tabs' widths in the text put it on the other
     * side of [limit] than in the message, that indentation is the spaces it spans in the message too.
     */
    private fun appendText(start: Int, next: Int, matched: Int, textColumn: Int, shield: Int, limit: Int) {
        val k = minOf(stripDepth, matched)
        var strips = shield > 0
        for (i in 0 until k) {
            if (containers[i].kind == ContainerKind.ITEM) strips = true
        }
        if (!strips) {
            appendLine(textOut, start, next)
            return
        }
        val before = textOut.length
        outPos = start
        outColumn = 0
        for (i in 0 until k) {
            if (containers[i].kind == ContainerKind.QUOTE) writeColumns(containers[i].markersColumn, false)
            outPos = containers[i].markersPos
            outColumn = containers[i].markersColumn
        }
        // A `>` with no space after it would take the first of those columns as its own.
        val pad = if (shield > 0 && textOut.length > before && textOut[textOut.length - 1] == '>') shield + 1 else shield
        for (i in 0 until pad) textOut.append(' ')
        writeColumns(textColumn, true)
        if (limit > 0 && reachesInText(before, limit) != (indent() >= limit)) writeColumns(col + indent(), true)
        appendLine(textOut, outPos, next)
        if (textOut.length == before && next == lineEnd) appendBreak(textOut)
    }

    /**
     * Whether the line's indentation from the cursor reaches [limit] columns in the text being written (which holds
     * [before] units before this line), where the tabs past the write cursor span their widths from the text's
     * columns, not the message's.
     */
    private fun reachesInText(before: Int, limit: Int): Boolean {
        // The columns the text has lost before the write cursor: the stripped indentation.
        val lost = outColumn - (textOut.length - before)
        var c = outColumn - lost
        var i = outPos
        while (i < lineEnd && isSpace(text[i])) {
            c = if (text[i] == '\t') (c / 4 + 1) * 4 else c + 1
            i++
        }
        return c - (col - lost) >= limit
    }

    /**
     * Writes the line from the write cursor up to column [to], each tab as the spaces it spans: the part of a tab
     * before [to] when it runs past, or all of it when [wholeTabs].
     */
    private fun writeColumns(to: Int, wholeTabs: Boolean) {
        while (outColumn < to && outPos < lineEnd) {
            if (text[outPos] == '\t') {
                val tabEnd = (outColumn / 4 + 1) * 4
                val stop = if (wholeTabs || tabEnd <= to) tabEnd else to
                while (outColumn < stop) {
                    textOut.append(' ')
                    outColumn++
                }
                if (stop == tabEnd) outPos++
            } else {
                textOut.append(text[outPos])
                outPos++
                outColumn++
            }
        }
    }

    /**
     * How many columns further in a lazy line, which matched only the first [matched] containers, is written in the
     * text after a diagram, or 0 when it needs none. Where only list items are missing, once the indentation of those
     * that held the diagram is gone the line continues as many of the items opened since as it is indented for; with
     * less than 4 columns left it may then start a block, which a lazy line never does: a setext underline (when it
     * is in every container of its paragraph), or, when the line is indented 4 or more in the message (which kept it
     * from starting one there), a fence, a heading, a thematic break, a block quote or a list item. 4 columns more,
     * and the widths of the items it falls short of, put it in every container with 4 left: the paragraph's text. A
     * missing block quote's `>` keeps it lazy there.
     */
    private fun shieldColumns(matched: Int): Int {
        if (matched >= stripDepth) return 0
        var width = 0
        for (i in matched until depth) {
            if (containers[i].kind == ContainerKind.QUOTE) return 0
            if (i >= stripDepth) width += containers[i].width
        }
        val ind = indent()
        // The columns left after the items it continues, which it takes in order.
        var rest = ind
        for (i in stripDepth until depth) {
            if (rest < containers[i].width) break
            rest -= containers[i].width
        }
        if (rest >= 4) return 0
        val all = ind - rest == width
        val f = firstNonSpace()
        val opens = (all && setextUnderline(f)) ||
            (ind >= 4 && (fenceRun(f) > 0 || atxHeading(f) || thematicBreak(f) || text[f] == '>' || listMarkerEnd(f) >= 0))
        return if (opens) 4 + width - (ind - rest) else 0
    }

    /**
     * Writes the message's line from [from] to [next] (its end, line break included) to [out]. When [out] ends
     * with a lone `\r` and the piece is an empty line's `\n` (its indentation or markers were taken off), the
     * two would read as one `\r\n`, which merges two lines: the `\n` is written as `\r`, so the lines stay one
     * to one with the message's.
     */
    private fun appendLine(out: StringBuilder, from: Int, next: Int) {
        if (from < next && text[from] == '\n' && out.isNotEmpty() && out[out.length - 1] == '\r') {
            out.append('\r')
            out.append(text, from + 1, next)
        } else {
            out.append(text, from, next)
        }
    }

    /**
     * Ends [out] with a line break for the message's last line, which has none and is empty once its indentation
     * or markers are off: written as nothing it would be lost, where CommonMark still reads a line (a fence's last,
     * empty, line). `\r` after a lone `\r`, as in [appendLine].
     */
    private fun appendBreak(out: StringBuilder) {
        out.append(if (out.isNotEmpty() && out[out.length - 1] == '\r') '\r' else '\n')
    }

    /** Ends the text part at the given place, where the next one starts: a part unless it is only white space. */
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
        textStartOffset = offset
        textStartLine = line
        textStartColumn = column
    }

    /** A mermaid fence opens on the line at [start]: the text part before it ends. */
    private fun startDiagram(start: Int, lineNo: Int): OpenDiagram {
        flushText(start, lineNo, 1)
        return OpenDiagram(start, lineNo)
    }

    /** A body line of [diagram]: from [contentStart], after the markers and the fence's indentation, to [next]. */
    private fun addBodyLine(diagram: OpenDiagram, contentStart: Int, end: Int, next: Int, lineNo: Int) {
        diagram.map.add(diagram.body.length)
        diagram.map.add(contentStart)
        diagram.map.add(lineNo)
        diagram.map.add(contentStart - lineStart + 1)
        appendLine(diagram.body, contentStart, next)
        if (contentStart == next) appendBreak(diagram.body)
        if (next > end) {
            diagram.afterOffset = next
            diagram.afterLine = lineNo + 1
            diagram.afterColumn = 1
        } else {
            diagram.afterOffset = end
            diagram.afterLine = lineNo
            diagram.afterColumn = end - lineStart + 1
        }
    }

    /** [diagram] ends at the given place: [closed] by its closing fence or its container. */
    private fun finishDiagram(diagram: OpenDiagram, offset: Int, line: Int, column: Int, closed: Boolean) {
        diagram.map.add(diagram.body.length)
        diagram.map.add(diagram.afterOffset)
        diagram.map.add(diagram.afterLine)
        diagram.map.add(diagram.afterColumn)
        val range = SourceRange(diagram.start, offset, diagram.line, 1, line, column)
        parts.add(MarkdownPart.Diagram(diagram.body.toString(), closed || isComplete, diagrams, range, diagram.map.toIntArray()))
        diagrams++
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

    /** A setext heading's underline from [f]: a run of `=` or of `-`, then only spaces and tabs. */
    private fun setextUnderline(f: Int): Boolean {
        if (f >= lineEnd) return false
        val c = text[f]
        if (c != '=' && c != '-') return false
        var i = f
        while (i < lineEnd && text[i] == c) i++
        return skipSpaces(i) >= lineEnd
    }

    /**
     * The rest of the line, from its first unit that is not a space or tab, is the open paragraph's first line,
     * or [more] of it: kept while the paragraph may still be only link reference definitions.
     */
    private fun paragraphLine(more: Boolean) {
        val f = firstNonSpace()
        if (!more) {
            paragraphText.setLength(0)
            mayBeDefinitions = f < lineEnd && text[f] == '['
        }
        if (mayBeDefinitions) {
            paragraphText.append(text, f, lineEnd)
            paragraphText.append('\n')
        }
    }

    /**
     * Whether the open paragraph is only link reference definitions, as CommonMark takes them off its start
     * before a setext underline. Each is read once: the underline ends the paragraph or this text.
     */
    private fun onlyDefinitions(): Boolean {
        var i = 0
        while (i < paragraphText.length) {
            i = definitionEnd(paragraphText, i)
            if (i < 0) return false
        }
        return true
    }

    /**
     * The end of the link reference definition at [start] in [s] (after its line break), or -1: a label, `:`, a
     * destination, an optional title, then only spaces and tabs on the line. Each part may start on the next
     * line. As commonmark.js 0.31 reads them, except that tabs count as spaces, as the spec and cmark 0.31.1 have it.
     */
    private fun definitionEnd(s: CharSequence, start: Int): Int {
        val n = s.length
        // The label: `[`, at most 999 units with no unescaped bracket and not only white space, `]`.
        if (s[start] != '[') return -1
        var i = start + 1
        var blank = true
        while (true) {
            if (i >= n || i - start > 1000) return -1
            val c = s[i]
            if (c == ']') break
            if (c == '[') return -1
            if (c != ' ' && c != '\t' && c != '\n') blank = false
            if (c == '\\') {
                if (i + 1 >= n) return -1
                i++
            }
            i++
        }
        if (blank || i + 1 >= n || s[i + 1] != ':') return -1
        i = skipSpaceAndLine(s, i + 2)
        // The destination: `<…>` without line breaks or unescaped angle brackets, or units up to white space
        // with balanced parentheses (not empty).
        if (i < n && s[i] == '<') {
            i++
            while (true) {
                if (i >= n) return -1
                val c = s[i]
                if (c == '>') break
                if (c == '<' || c == '\n') return -1
                if (c == '\\') {
                    if (i + 1 >= n || s[i + 1] == '\n') return -1
                    i++
                }
                i++
            }
            i++
        } else {
            val from = i
            var parens = 0
            while (i < n) {
                val c = s[i]
                if (c == '\\' && i + 1 < n && isPunctuation(s[i + 1])) {
                    i += 2
                } else if (c == '(') {
                    parens++
                    i++
                } else if (c == ')') {
                    if (parens < 1) break
                    parens--
                    i++
                } else if (c == ' ' || c == '\t' || c == '\n' || c == '\u000B' || c == '\u000C' || c == '\r') {
                    break
                } else {
                    i++
                }
            }
            if ((i == from && (i >= n || s[i] != ')')) || parens != 0) return -1
        }
        // The title, after a space, a tab or a line break: `"…"`, `'…'` or `(…)`; a definition whose title is not
        // the end of its line ends with its destination, if that is.
        val beforeTitle = i
        val t = skipSpaceAndLine(s, i)
        if (t > beforeTitle && t < n) {
            val close = when (s[t]) {
                '"' -> '"'
                '\'' -> '\''
                '(' -> ')'
                else -> ' '
            }
            var j = t + 1
            while (close != ' ' && j < n) {
                val c = s[j]
                if (c == close) {
                    val end = definitionLineEnd(s, j + 1)
                    if (end >= 0) return end
                    break
                }
                if (close == ')' && c == '(') break
                if (c == '\\') j++
                j++
            }
        }
        return definitionLineEnd(s, beforeTitle)
    }

    /** Spaces and tabs from [from] in [s], then at most one line break and the spaces and tabs after it. */
    private fun skipSpaceAndLine(s: CharSequence, from: Int): Int {
        var i = from
        while (i < s.length && (s[i] == ' ' || s[i] == '\t')) i++
        if (i < s.length && s[i] == '\n') {
            i++
            while (i < s.length && (s[i] == ' ' || s[i] == '\t')) i++
        }
        return i
    }

    /** After spaces and tabs from [from] in [s], the end of the line (after its line break), or -1 if more follows. */
    private fun definitionLineEnd(s: CharSequence, from: Int): Int {
        var i = from
        while (i < s.length && (s[i] == ' ' || s[i] == '\t')) i++
        return if (i == s.length) i else if (s[i] == '\n') i + 1 else -1
    }

    /** ASCII punctuation, which a backslash escapes. */
    private fun isPunctuation(u: Char): Boolean = u in '!'..'/' || u in ':'..'@' || u in '['..'`' || u in '{'..'~'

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

    /** A closing fence for [fence]: its character, at least as many, after at most 3 columns, then only spaces and tabs. */
    private fun closingFence(fence: Leaf.Fence): Boolean = indent() <= 3 && closingRun(fence)

    /** The rest of the line, after its indentation, is a run of [fence]'s character as long as its, then only spaces and tabs. */
    private fun closingRun(fence: Leaf.Fence): Boolean {
        val f = firstNonSpace()
        var i = f
        while (i < lineEnd && text[i] == fence.char) i++
        if (i - f < fence.length) return false
        return skipSpaces(i) >= lineEnd
    }

    /** An unfinished line in [fence] that may still become its closing fence: spaces, perhaps a run of its character, spaces. */
    private fun mayClose(fence: Leaf.Fence): Boolean {
        var i = firstNonSpace()
        while (i < lineEnd && text[i] == fence.char) i++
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
        /** At most this many containers are open at once; a marker past that is text. */
        const val MAX_DEPTH = 64

        const val MERMAID = "mermaid"
    }
}
