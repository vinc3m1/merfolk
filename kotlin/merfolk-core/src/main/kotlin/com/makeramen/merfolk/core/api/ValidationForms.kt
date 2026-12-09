package com.makeramen.merfolk.core

// Validation's JSON and plain-text forms (docs/design/2026-11-29-validation.md, "The JSON form" and "The
// plain-text form"): internal. Both are byte-identical in Kotlin and Swift, which the corpus checks
// (conformance/fixtures/validate/). No JSON library: the core depends on the standard library only.
// Port changes line by line to ValidationForms.swift.

internal object ValidationForms {
    /** Where each code's row is: conformance/diagnostics.md on GitHub, with an anchor per code (`#mf1003`). */
    const val CODE_DOCS: String = "https://github.com/vinc3m1/merfolk/blob/main/conformance/diagnostics.md#"

    /** The longest source line the text form shows whole, in UTF-16 units; a longer one is a window this long. */
    const val WINDOW: Int = 120

    /** How much of a long line the window shows before the range's start. */
    const val WINDOW_BEFORE: Int = 40

    /**
     * [Validation.toJson]: one line, no white space, keys in a fixed order. Each diagnostic is a Language
     * Server Protocol `Diagnostic`, with merfolk's own positions, the phase and the hint in `data`.
     */
    fun json(v: Validation): String {
        val out = StringBuilder()
        out.append("{\"verdict\":")
        quote(verdictName(v.verdict), out)
        out.append(",\"mermaidAccepts\":").append(if (v.mermaidAccepts) "true" else "false")
        out.append(",\"diagramType\":")
        val type = v.mermaidDiagramType
        if (type == null) out.append("null") else quote(type, out)
        out.append(",\"mermaidVersion\":")
        quote(Merfolk.MERMAID_VERSION, out)
        out.append(",\"workUsed\":").append(v.workUsed)
        out.append(",\"diagnostics\":[")
        var first = true
        for (d in v.diagnostics) {
            if (!first) out.append(',')
            first = false
            val r = d.range
            out.append("{\"range\":{\"start\":{\"line\":").append(r.startLine - 1).append(",\"character\":").append(r.startColumn - 1)
            out.append("},\"end\":{\"line\":").append(r.endLine - 1).append(",\"character\":").append(r.endColumn - 1).append("}}")
            out.append(",\"severity\":").append(severityNumber(d.severity))
            out.append(",\"code\":")
            quote(d.code.code, out)
            out.append(",\"codeDescription\":{\"href\":")
            quote(CODE_DOCS + anchor(d.code.code), out)
            out.append("},\"source\":\"merfolk\",\"message\":")
            quote(d.message, out)
            out.append(",\"data\":{\"phase\":")
            quote(phaseName(d.phase), out)
            out.append(",\"hint\":")
            val hint = d.hint
            if (hint == null) out.append("null") else quote(hint, out)
            out.append(",\"line\":").append(r.startLine).append(",\"column\":").append(r.startColumn)
            out.append(",\"endLine\":").append(r.endLine).append(",\"endColumn\":").append(r.endColumn)
            out.append(",\"offset\":").append(r.start).append(",\"endOffset\":").append(r.end).append("}}")
        }
        out.append("]}")
        return out.toString()
    }

    /**
     * [Validation.toPromptText]: the verdict, then for each diagnostic its severity, code, phase, place
     * and message, the source line with a caret under the range, and the hint. Ends with a line break.
     */
    fun promptText(v: Validation): String {
        val out = StringBuilder()
        out.append(verdictLine(v)).append('\n')
        for (d in v.diagnostics) {
            out.append('\n')
            out.append(severityName(d.severity)).append(' ').append(d.code.code).append(" (").append(phaseName(d.phase))
            out.append(") at line ").append(d.range.startLine).append(", column ").append(d.range.startColumn).append(": ")
            out.append(d.message).append('\n')
            excerpt(v.source, d.range, out)
            val hint = d.hint
            if (hint != null) out.append("  hint: ").append(hint).append('\n')
        }
        return wellFormed(out.toString())
    }

    /**
     * `fails: the phone draws nothing; Mermaid 12.2.0 rejects it (flowchart-v2)`. A drawing with
     * warnings names what the list holds: the warnings, the errors, or the errors and warnings below.
     * Mermaid's verdict only where merfolk knows it: for a type merfolk does not read, syntax it does
     * not support, a limit or an internal error the line says it cannot tell.
     */
    private fun verdictLine(v: Validation): String {
        val phone = when (v.verdict) {
            Verdict.DRAWS -> "draws: the phone draws it"
            Verdict.DRAWS_WITH_WARNINGS -> "draws with warnings: the phone draws it, with the " + listed(v) + " below"
            Verdict.FAILS -> "fails: the phone draws nothing"
        }
        val version = "Mermaid " + Merfolk.MERMAID_VERSION
        val mermaid = when (v.mermaidCheck) {
            MermaidCheck.ACCEPTS -> "$version accepts it"
            MermaidCheck.REJECTS -> "$version rejects it"
            MermaidCheck.TYPE_NOT_READ -> "merfolk does not read this type, which $version draws, so it cannot say whether Mermaid accepts it"
            MermaidCheck.PART_NOT_READ -> "merfolk does not read part of it yet, so it cannot say whether $version accepts it"
            MermaidCheck.PAST_LIMITS -> "it is past merfolk's limits, so merfolk cannot say whether $version accepts it"
            MermaidCheck.INTERNAL_ERROR -> "merfolk failed with an internal error, so it cannot say whether $version accepts it"
        }
        val known = v.mermaidCheck == MermaidCheck.ACCEPTS || v.mermaidCheck == MermaidCheck.REJECTS
        val type = v.mermaidDiagramType ?: if (known) "no diagram type detected" else "diagram type not read"
        return "$phone; $mermaid ($type)"
    }

    /** `errors and warnings`, `errors` or `warnings`: what [v]'s diagnostics are, information aside. */
    private fun listed(v: Validation): String {
        var errors = false
        var warnings = false
        for (d in v.diagnostics) {
            if (d.severity == Severity.ERROR) errors = true
            if (d.severity == Severity.WARNING) warnings = true
        }
        return if (errors && warnings) "errors and warnings" else if (errors) "errors" else "warnings"
    }

    /**
     * The source line [range] starts on, numbered, and a caret line under the range: one `^` per UTF-16
     * unit to the range's end or its line's, at least one, with the line's tabs copied so it lines up. A
     * line longer than [WINDOW] is shown as a window around the range's start, `…` where it is cut. None
     * for a range over `0..0`.
     */
    private fun excerpt(source: String, range: SourceRange, out: StringBuilder) {
        if (range.start == 0 && range.end == 0) return
        val column = range.startColumn - 1
        var lineStart = range.start - column
        if (lineStart < 0) lineStart = 0
        if (lineStart > source.length) lineStart = source.length
        // From the range's start (the line has no break before it) and no further than the window can
        // reach: a longer line shows the same window and `…`.
        var lineEnd = if (lineStart + column < source.length) lineStart + column else source.length
        val cap = if (column + WINDOW + 1 < source.length - lineStart) lineStart + column + WINDOW + 1 else source.length
        while (lineEnd < cap && source[lineEnd] != '\n' && source[lineEnd] != '\r') lineEnd++
        val length = lineEnd - lineStart
        val caretStart = if (column < length) column else length
        val carets = if (range.endLine == range.startLine) range.endColumn - range.startColumn else length - caretStart
        var caretEnd = caretStart + (if (carets > 1) carets else 1)
        var from = 0
        var to = length
        if (length > WINDOW) {
            from = caretStart - WINDOW_BEFORE
            if (from < 0) from = 0
            to = from + WINDOW
            if (to > length) {
                to = length
                from = to - WINDOW
            }
            // Never half of a surrogate pair at either cut.
            if (from > 0 && isLow(source, lineStart + from) && isHigh(source, lineStart + from - 1)) from++
            if (to < length && isLow(source, lineStart + to) && isHigh(source, lineStart + to - 1)) to--
        }
        if (caretEnd > to && to > caretStart) caretEnd = to
        val number = range.startLine.toString()
        out.append("  ").append(number).append(" | ")
        if (from > 0) out.append('…')
        out.append(source, lineStart + from, lineStart + to)
        if (to < length) out.append('…')
        out.append('\n')
        out.append("  ")
        for (i in 0 until number.length) out.append(' ')
        out.append(" | ")
        if (from > 0) out.append(' ')
        for (i in from until caretStart) out.append(if (source[lineStart + i] == '\t') '\t' else ' ')
        for (i in caretStart until caretEnd) out.append('^')
        out.append('\n')
    }

    private fun isHigh(s: String, i: Int): Boolean = i >= 0 && i < s.length && Character.isHighSurrogate(s[i])

    private fun isLow(s: String, i: Int): Boolean = i >= 0 && i < s.length && Character.isLowSurrogate(s[i])

    private fun verdictName(v: Verdict): String = when (v) {
        Verdict.DRAWS -> "draws"
        Verdict.DRAWS_WITH_WARNINGS -> "drawsWithWarnings"
        Verdict.FAILS -> "fails"
    }

    private fun phaseName(p: DiagnosticPhase): String = when (p) {
        DiagnosticPhase.PARSE -> "parse"
        DiagnosticPhase.LAYOUT -> "layout"
        DiagnosticPhase.LIMIT -> "limit"
    }

    private fun severityName(s: Severity): String = when (s) {
        Severity.ERROR -> "error"
        Severity.WARNING -> "warning"
        Severity.INFO -> "info"
    }

    /** The protocol's `DiagnosticSeverity`: 1 error, 2 warning, 3 information (4, a hint, is not used). */
    private fun severityNumber(s: Severity): Int = when (s) {
        Severity.ERROR -> 1
        Severity.WARNING -> 2
        Severity.INFO -> 3
    }

    /** `MF1003` as its anchor in conformance/diagnostics.md, `mf1003`. */
    private fun anchor(code: String): String {
        val out = StringBuilder(code.length)
        for (c in code) out.append(if (c in 'A'..'Z') (c + 32) else c)
        return out.toString()
    }

    private const val HEX = "0123456789abcdef"

    /**
     * [s] as a JSON string, appended to [out]: `"` and `\` escaped, `\b \f \n \r \t`, any other unit
     * below U+0020 and U+2028, U+2029 as `\u` and four lower-case hex digits, everything else as it is;
     * a lone surrogate as U+FFFD, as a Swift string holds it.
     */
    fun quote(s: String, out: StringBuilder) {
        out.append('"')
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '"' -> out.append("\\\"")
                c == '\\' -> out.append("\\\\")
                c == '\b' -> out.append("\\b")
                c == '\u000C' -> out.append("\\f")
                c == '\n' -> out.append("\\n")
                c == '\r' -> out.append("\\r")
                c == '\t' -> out.append("\\t")
                c.code < 0x20 || c == ' ' || c == ' ' -> {
                    out.append("\\u")
                    val n = c.code
                    out.append(HEX[(n shr 12) and 15]).append(HEX[(n shr 8) and 15]).append(HEX[(n shr 4) and 15]).append(HEX[n and 15])
                }
                Character.isHighSurrogate(c) && i + 1 < s.length && Character.isLowSurrogate(s[i + 1]) -> {
                    out.append(c).append(s[i + 1])
                    i++
                }
                Character.isSurrogate(c) -> out.append('�')
                else -> out.append(c)
            }
            i++
        }
        out.append('"')
    }
}
