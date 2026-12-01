package com.makeramen.merfolk.core

// Clean-ups of label text that several families share: the text as Mermaid's SVG shows it, the text
// on one line, as a screen reader reads a label and a message quotes one, and a text built from pieces
// cut as a label is. Internal. Port changes line by line to LabelText.swift.

internal object LabelText {
    /** CSS's white space handling for SVG text: runs of white space as one space, none at either end. */
    fun displayText(s: String): String {
        val out = StringBuilder(s.length)
        var pending = false
        for (c in s) {
            if (isDisplaySpace(c)) {
                pending = out.isNotEmpty()
                continue
            }
            if (pending) out.append(' ')
            pending = false
            out.append(c)
        }
        return out.toString()
    }

    /** [s] on one line: each line break (`\n`) as a space. */
    fun oneLine(s: String): String = s.replace('\n', ' ')

    /**
     * [s] with each run of the white space [displayText] drops or joins as one space: the same to
     * [displayText] wherever [s] is joined, and never longer than twice what it shows, plus one.
     */
    fun joinedSpace(s: String): String {
        val out = StringBuilder(s.length)
        var space = false
        for (c in s) {
            val white = isDisplaySpace(c)
            if (!white || !space) out.append(if (white) ' ' else c)
            space = white
        }
        return out.toString()
    }

    fun isDisplaySpace(c: Char): Boolean = c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\u000C'
}

/**
 * [LabelText.displayText] of pieces joined, kept only as far as a [TextRequest] keeps it: once it is
 * longer than the label length limit, the rest of the pieces is not read, so [text]'s cut
 * ([LabelLength.cut]) is the one the whole text would have. For a label that joins another text on
 * every element (Sankey's `prefix` and `suffix` on every node's value), with long white space runs
 * joined first ([LabelText.joinedSpace]), so that it costs the limit each time, not its length.
 */
internal class CutDisplayText {
    private val out = StringBuilder()
    private var pending = false

    /** Appends [s] as [LabelText.displayText] would, until the text is past the limit. */
    fun add(s: String): CutDisplayText {
        for (c in s) {
            if (out.length > LabelLength.MAX_LENGTH) break
            if (LabelText.isDisplaySpace(c)) {
                pending = out.isNotEmpty()
                continue
            }
            if (pending) out.append(' ')
            pending = false
            out.append(c)
        }
        return this
    }

    fun text(): String = out.toString()
}

/**
 * A text made of pieces and kept only as far as the label length limit keeps it ([LabelLength.cut]):
 * for a text that repeats other texts on every element (a curve's spoken text names every axis, a
 * bar's its category), so that a long text repeated on every element costs the limit each time, not
 * its length. [text] is what [LabelLength.cut] makes of all the pieces joined.
 */
internal class CutText {
    private val out = StringBuilder()

    /** The UTF-16 units kept so far: at most one more than the limit. */
    val length: Int get() = out.length

    /** Whether more pieces would change nothing: the text is already past the limit. */
    val isFull: Boolean get() = out.length > LabelLength.MAX_LENGTH

    /** Appends [s], or as much of it as the limit keeps. */
    fun add(s: String): CutText {
        val room = LabelLength.MAX_LENGTH + 1 - out.length
        if (room > 0) out.append(s, 0, if (s.length < room) s.length else room)
        return this
    }

    fun text(): String = if (out.length <= LabelLength.MAX_LENGTH) out.toString() else LabelLength.head(out.toString()) + LabelLength.MARKER

    /**
     * Charges [control] for building this text, which a scene does for every element (its spoken
     * label): a unit for every [TEXT_PER_UNIT] UTF-16 units kept, and a check. False once work must stop.
     */
    fun charge(control: Control): Boolean = control.charge((out.length / TEXT_PER_UNIT).toLong())

    companion object {
        /** UTF-16 units built per work unit, as for class text searched and Gantt text read. */
        const val TEXT_PER_UNIT: Int = 16
    }
}
