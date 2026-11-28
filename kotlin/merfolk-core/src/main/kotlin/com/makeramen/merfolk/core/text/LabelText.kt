package com.makeramen.merfolk.core

// Clean-ups of label text that several families share: the text as Mermaid's SVG shows it, and the
// text on one line, as a screen reader reads a label and a message quotes one. Internal. Port changes
// line by line to LabelText.swift.

internal object LabelText {
    /** CSS's white space handling for SVG text: runs of white space as one space, none at either end. */
    fun displayText(s: String): String {
        val out = StringBuilder(s.length)
        var pending = false
        for (c in s) {
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\u000C') {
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
}
