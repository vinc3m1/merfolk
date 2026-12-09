package com.makeramen.merfolk.core

// Fix hints for the mistakes models make most (docs/design/2026-11-29-validation.md, "Hints"): internal.
// A hint is one English sentence on a diagnostic, often with the fixed text; it never changes the
// verdict. Port changes line by line to ValidationHints.swift.

internal object ValidationHints {
    /**
     * The diagram headers a misspelt type is compared with, in the order a tie is settled: what merfolk
     * draws, as Mermaid's documentation writes each.
     */
    private val HEADERS: List<String> = listOf(
        "flowchart", "graph", "sequenceDiagram", "classDiagram", "stateDiagram-v2", "stateDiagram", "erDiagram", "journey",
        "gantt", "pie", "quadrantChart", "requirementDiagram", "gitGraph", "C4Context", "C4Container", "C4Component",
        "C4Dynamic", "C4Deployment", "mindmap", "timeline", "sankey-beta", "sankey", "xychart-beta", "xychart", "block-beta",
        "block", "packet-beta", "packet", "architecture-beta", "kanban", "radar-beta", "info", "eventmodeling",
        "treemap-beta", "treemap",
    )

    /**
     * How far from a diagnostic's start its line is read for a hint, in UTF-16 units each way, so a
     * source of thousands of diagnostics on one long line costs each of them this much, not the line.
     */
    private const val CONTEXT: Int = 200

    /**
     * The lenient parse's statements, each with the nearest one at or before it that was not skipped, so
     * finding the statement before a diagnostic is one search however many there are.
     */
    class Statements(private val spans: List<StatementSpan>) {
        private val kept = IntArray(spans.size)

        init {
            var last = -1
            for (i in spans.indices) {
                if (spans[i].kind != StatementKind.SKIPPED) last = i
                kept[i] = last
            }
        }

        /**
         * The message or note whose text a `;` ended on [line], before [start]: the last statement
         * before [start] that was not skipped, when it is a message or a note on that line, its
         * separator is a `;`, and that `;` is after the text's colon (within [CONTEXT] units of the
         * statement's start). Else null.
         */
        fun cutBySemicolon(source: String, start: Int, line: Int): StatementSpan? {
            var lo = 0
            var hi = spans.size
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (spans[mid].range.end <= start) lo = mid + 1 else hi = mid
            }
            if (lo == 0) return null
            val k = kept[lo - 1]
            if (k < 0) return null
            val p = spans[k]
            if (p.kind != StatementKind.MESSAGE && p.kind != StatementKind.NOTE) return null
            if (p.range.startLine != line || p.range.endLine != line) return null
            val end = p.range.end
            if (end < 1 || end > source.length || source[end - 1] != ';' || endsEntity(source, p.range.start, end - 1)) return null
            if (colonIn(source, p.range.start, end - 1) < 0) return null
            return p
        }
    }

    /** Whether the `;` at [semicolon] ends an entity code such as `#59;` (`#\w+;`) that starts at [start] or after. */
    private fun endsEntity(source: String, start: Int, semicolon: Int): Boolean {
        var i = semicolon - 1
        val floor = maxOf(start, semicolon - CONTEXT)
        while (i >= floor && isWordUnit(source[i])) i--
        return i >= floor && i < semicolon - 1 && source[i] == '#'
    }

    /** The first `:` from [start] to [end] (not included), at most [CONTEXT] units on, or -1. */
    private fun colonIn(source: String, start: Int, end: Int): Int {
        val to = minOf(end, start + CONTEXT, source.length)
        for (i in start until to) {
            if (source[i] == ':') return i
        }
        return -1
    }

    /** The hint for [d], a diagnostic of [source] (of Mermaid's type [type], with the lenient parse's [statements]), or null. */
    fun hint(d: Diagnostic, source: String, type: String?, statements: Statements): String? {
        val h = find(d, source, type, statements) ?: return null
        return wellFormed(h)
    }

    private fun find(d: Diagnostic, source: String, type: String?, statements: Statements): String? {
        when (d.code) {
            DiagnosticCode.NOT_DRAWN -> return when {
                d.message.startsWith("The image") -> "Leave the image out: merfolk does not fetch images"
                type == "architecture" -> "Use one of the built-in icons (cloud, database, disk, internet, server), or leave the icon out"
                else -> "Leave the icon out: merfolk has no icon fonts or icon packs"
            }
            DiagnosticCode.CODE_FENCE -> return "Remove the code fence line: it is Markdown, not part of the diagram"
            DiagnosticCode.WORK_BUDGET_EXCEEDED, DiagnosticCode.NEAR_WORK_BUDGET ->
                return "Make the diagram smaller, or split it into several: fewer elements, links and statements, or shorter labels"
            DiagnosticCode.NOTHING_TO_DRAW -> {
                val example = example(type)
                return if (example == null) "Add the diagram's statements after the header" else "Add the diagram's statements after the header, such as $example"
            }
        }
        if (d.severity == Severity.INFO) return null
        // The diagnostic's line, at most CONTEXT units on either side of its start; `whole` when that is all of it.
        val start = minOf(d.range.start, source.length)
        val lineStart = lineStart(source, d.range)
        val from = maxOf(lineStart, start - CONTEXT)
        var to = from
        val cap = minOf(source.length, start + CONTEXT)
        while (to < cap && source[to] != '\n' && source[to] != '\r') to++
        val whole = from == lineStart && (to == source.length || source[to] == '\n' || source[to] == '\r')
        val line = source.substring(from, to)
        if (line.indexOf('\u201C') >= 0 || line.indexOf('\u201D') >= 0) {
            val quotes = "Use straight double quotes (\") around the label; \u201C and \u201D are text to Mermaid, not quotes"
            return if (!whole) quotes else quotes + ": " + trimmed(line).replace('\u201C', '"').replace('\u201D', '"')
        }
        if (d.code == DiagnosticCode.UNKNOWN_DIAGRAM_TYPE) return header(source, d, type)
        val tokenish = d.code == DiagnosticCode.UNEXPECTED_TOKEN || d.code == DiagnosticCode.UNRECOGNIZED_TEXT
        if (type == "flowchart-v2" && d.code == DiagnosticCode.UNEXPECTED_TOKEN && d.range.end - start == 3 &&
            source.startsWith("end", start) && !isBlank(source, from, start)
        ) {
            return "'end' is a keyword: write the id as 'End' or 'END', or give the node a label, such as endNode[end]"
        }
        if (type == "flowchart-v2" && tokenish) {
            val quoted = quotedLabel(source, from, to, start)
            if (quoted != null) return "Put the label in double quotes: $quoted"
        }
        if (type == "sequence" && tokenish) {
            val cut = statements.cutBySemicolon(source, start, d.range.startLine)
            if (cut != null) return semicolon(source, cut)
            return pipeLabel(line, whole)
        }
        return null
    }

    /** An example statement for a diagram of Mermaid's type [type], quoted, or null for none. */
    private fun example(type: String?): String? = when (type) {
        "flowchart-v2" -> "'A --> B'"
        "sequence" -> "'Alice->>Bob: Hello'"
        "classDiagram" -> "'Animal <|-- Duck'"
        "stateDiagram" -> "'[*] --> Still'"
        "er" -> "'CUSTOMER ||--o{ ORDER : places'"
        "pie" -> "'\"Dogs\" : 386'"
        "gantt" -> "'Write the draft : 2026-01-05, 3d'"
        else -> null
    }

    /**
     * For an `MF1001`: a code fence before the header (remove it, and its closing fence), text before a
     * header on a later line (remove it), or a first word near a header merfolk draws (did you mean).
     */
    private fun header(source: String, d: Diagnostic, type: String?): String? {
        val first = trimmed(text(source, d.range))
        if (first.isEmpty()) return null
        val later = laterHeader(source, d.range.end)
        if (first.startsWith("```") || first.startsWith("~~~")) {
            val closing = hasClosingFence(source, d.range.end, first[0])
            val fence = "Remove the Markdown code fence line '$first'" + (if (closing) " and the closing '" + first[0] + first[0] + first[0] + "'" else "")
            return if (later != null) "$fence; the source starts with the diagram type, here '$later'" else "$fence; the source starts with the diagram type"
        }
        if (later != null) return "Remove the text before '$later'; the source starts with the diagram type"
        // A type Mermaid knows and merfolk does not draw is spelt right.
        if (type != null && type != "flowchart-v2") return null
        var wordEnd = 0
        while (wordEnd < first.length && !CharClasses.isJsSpace(first[wordEnd])) wordEnd++
        val word = first.substring(0, wordEnd)
        val near = nearest(word) ?: return null
        return "Did you mean '$near'? Write the first line as '" + near + first.substring(wordEnd) + "'"
    }

    /** The first line after [from] whose first word is one of [HEADERS], trimmed, or null. */
    private fun laterHeader(source: String, from: Int): String? {
        var start = from
        while (start < source.length) {
            var end = start
            while (end < source.length && source[end] != '\n' && source[end] != '\r') end++
            val text = trimmed(source.substring(start, end))
            var wordEnd = 0
            while (wordEnd < text.length && !CharClasses.isJsSpace(text[wordEnd])) wordEnd++
            if (wordEnd > 0 && text.substring(0, wordEnd) in HEADERS) return text
            start = end + 1
        }
        return null
    }

    /** Whether a line after [from] is a fence of [mark]s. */
    private fun hasClosingFence(source: String, from: Int, mark: Char): Boolean {
        var start = from
        while (start < source.length) {
            var end = start
            while (end < source.length && source[end] != '\n' && source[end] != '\r') end++
            val text = trimmed(source.substring(start, end))
            if (text.length >= 3 && text[0] == mark && text[1] == mark && text[2] == mark) return true
            start = end + 1
        }
        return false
    }

    /**
     * The header nearest [word]: the same in any case, else the nearest by edit distance (a swap of two
     * letters counts once) of at most 2 and at most a third of [word]'s length, else one [word] begins
     * (four letters or more: `sequence`, `class`, `state`). Ties go to the earlier of [HEADERS].
     */
    private fun nearest(word: String): String? {
        if (word.isEmpty()) return null
        val w = asciiLower(word)
        var best: String? = null
        var bestDistance = Int.MAX_VALUE
        for (h in HEADERS) {
            val d = distance(w, asciiLower(h))
            if (d < bestDistance) {
                best = h
                bestDistance = d
            }
        }
        if (best != null && bestDistance <= 2 && bestDistance * 3 <= word.length) return best
        if (word.length >= 4) {
            for (h in HEADERS) {
                if (asciiLower(h).startsWith(w)) return h
            }
        }
        return null
    }

    /** The optimal string alignment distance: insertions, deletions, substitutions and swaps of neighbours. */
    private fun distance(a: String, b: String): Int {
        val rows = a.length + 1
        val cols = b.length + 1
        val d = IntArray(rows * cols)
        for (i in 0 until rows) d[i * cols] = i
        for (j in 0 until cols) d[j] = j
        for (i in 1 until rows) {
            for (j in 1 until cols) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var v = d[(i - 1) * cols + j] + 1
                val insert = d[i * cols + j - 1] + 1
                if (insert < v) v = insert
                val substitute = d[(i - 1) * cols + j - 1] + cost
                if (substitute < v) v = substitute
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    val swap = d[(i - 2) * cols + j - 2] + 1
                    if (swap < v) v = swap
                }
                d[i * cols + j] = v
            }
        }
        return d[rows * cols - 1]
    }

    /**
     * For a `(`, `)`, `[`, `]`, `{`, `}` or `|` at [at] inside a node's label on the line [lineStart] to
     * [lineEnd]: the node with its label in double quotes (`A["foo (bar)"]`), or null when the line has
     * no such node.
     */
    private fun quotedLabel(source: String, lineStart: Int, lineEnd: Int, at: Int): String? {
        if (at >= lineEnd) return null
        val c = source[at]
        if (c != '(' && c != ')' && c != '[' && c != ']' && c != '{' && c != '}' && c != '|') return null
        // The shape's opening bracket: the nearest one before [at] that follows an id or another bracket.
        var open = at - 1
        while (open >= lineStart) {
            val o = source[open]
            if ((o == '[' || o == '(' || o == '{') && open > lineStart && (isIdUnit(source[open - 1]) || isOpening(source[open - 1]))) break
            open--
        }
        if (open < lineStart) return null
        var openStart = open
        while (openStart - 1 > lineStart && isOpening(source[openStart - 1])) openStart--
        var idStart = openStart
        while (idStart > lineStart && isIdUnit(source[idStart - 1])) idStart--
        if (idStart == openStart) return null
        val opener = source.substring(openStart, open + 1)
        val closer = StringBuilder()
        for (k in opener.length - 1 downTo 0) closer.append(closing(opener[k]))
        val close = source.lastIndexOf(closer.toString(), lineEnd - closer.length)
        if (close <= at || close + closer.length > lineEnd) return null
        val label = source.substring(open + 1, close)
        if (label.indexOf('"') >= 0) return null
        return source.substring(idStart, openStart) + opener + "\"" + label + "\"" + closer
    }

    /**
     * For a sequence message written with a flowchart's pipe label (`Alice->>|hello| Bob`): the hint, with
     * the message rewritten when it has that shape and [line] is [whole], else in general.
     */
    private fun pipeLabel(line: String, whole: Boolean): String? {
        val t = trimmed(line)
        val first = t.indexOf('|')
        if (first < 0) return null
        val second = t.indexOf('|', first + 1)
        val general = "A sequence message's text goes after a colon, as in Alice->>Bob: hello; |text| is flowchart syntax"
        if (second < 0 || !whole) return general
        val before = trimmed(t.substring(0, first))
        val label = trimmed(t.substring(first + 1, second))
        val after = trimmed(t.substring(second + 1))
        if (before.isEmpty() || after.isEmpty() || after.indexOf(':') >= 0 || label.isEmpty()) return general
        val end = before[before.length - 1]
        if (end != '>' && end != ')' && end != 'x') return general
        return "A sequence message's text goes after a colon: $before$after: $label (|text| is flowchart syntax)"
    }

    /**
     * For a message or note [p] whose text a `;` ended, so the rest of its line is a statement of its
     * own: the hint, with the line from [p] on rewritten when it is at most [CONTEXT] units long, each
     * `;` after the text's colon that more text follows written `#59;` (an entity code such as `#59;`
     * kept as it is). Mermaid turns `#59;` into a semicolon when it draws the text.
     */
    private fun semicolon(source: String, p: StatementSpan): String {
        val what = if (p.kind == StatementKind.NOTE) "note" else "message"
        val general = "A ';' ends a statement in Mermaid, so the $what's text stops there; write #59; for a semicolon in the text"
        val from = p.range.start
        val colon = colonIn(source, from, p.range.end - 1)
        var end = p.range.end
        while (end - from <= CONTEXT && end < source.length && source[end] != '\n' && source[end] != '\r') end++
        if (end - from > CONTEXT) return general
        while (end > colon && CharClasses.isJsSpace(source[end - 1])) end--
        // The last unit of text: a `;` after it ends the statement, as it should.
        var last = end - 1
        while (last > colon && (source[last] == ';' || CharClasses.isJsSpace(source[last]))) last--
        val out = StringBuilder(end - from + 8)
        out.append(source, from, colon + 1)
        var i = colon + 1
        while (i < end) {
            val c = source[i]
            if (c == '#') {
                var j = i + 1
                while (j < end && isWordUnit(source[j])) j++
                if (j > i + 1 && j < end && source[j] == ';') {
                    out.append(source, i, j + 1)
                    i = j + 1
                    continue
                }
            }
            if (c == ';' && i < last) out.append("#59;") else out.append(c)
            i++
        }
        return "$general: $out"
    }

    /** A unit of JavaScript's `\w`, as Mermaid's entity code pattern `#\w+;` reads it: an ASCII letter, digit or `_`. */
    private fun isWordUnit(c: Char): Boolean = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_'

    private fun isOpening(c: Char): Boolean = c == '[' || c == '(' || c == '{'

    private fun closing(c: Char): Char = when (c) {
        '[' -> ']'
        '(' -> ')'
        else -> '}'
    }

    /** A unit a node id may have: an ASCII letter, digit, `_` or `-`, or anything outside ASCII but white space. */
    private fun isIdUnit(c: Char): Boolean =
        c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_' || c == '-' || (c.code > 127 && !CharClasses.isJsSpace(c))

    /** The text of [range], cut to [source]. */
    private fun text(source: String, range: SourceRange): String {
        val start = minOf(range.start, source.length)
        val end = maxOf(start, minOf(range.end, source.length))
        return source.substring(start, end)
    }

    /** Where the line of [range]'s start begins. */
    private fun lineStart(source: String, range: SourceRange): Int {
        val s = range.start - (range.startColumn - 1)
        return if (s < 0) 0 else if (s > source.length) source.length else s
    }

    private fun isBlank(source: String, start: Int, end: Int): Boolean {
        for (i in start until end) {
            if (!CharClasses.isJsSpace(source[i])) return false
        }
        return true
    }

    /** [s] without JavaScript white space at either end. */
    private fun trimmed(s: String): String {
        var a = 0
        var b = s.length
        while (a < b && CharClasses.isJsSpace(s[a])) a++
        while (b > a && CharClasses.isJsSpace(s[b - 1])) b--
        return s.substring(a, b)
    }

    /** [s] with ASCII capitals made small: the headers are ASCII. */
    private fun asciiLower(s: String): String {
        val out = StringBuilder(s.length)
        for (c in s) out.append(if (c in 'A'..'Z') c + 32 else c)
        return out.toString()
    }
}
