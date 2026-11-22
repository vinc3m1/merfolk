package com.makeramen.merfolk.core

/**
 * The source after Mermaid's preprocessing, with a map back to the original offsets.
 *
 * Steps, as `mermaid.parse` does them: line endings become `\n`; frontmatter at the start and
 * `%%{ … }%%` directives at a line start are cut out (the parser reads them with [ConfigReader]);
 * lines that start with `%%` plus at least one more character are comments and are removed with their
 * newline; leading white space is trimmed; the last `;` of a `style` or `classDef` line with a `#`
 * colour is dropped (Mermaid's encodeEntities, [styleSemicolons]); and one `\n` is appended, as
 * Mermaid does before lexing.
 *
 * Port changes line by line to `FlowSource.swift`.
 */
internal class FlowSource(private val original: String) {
    /** The cleaned text. Always ends with the appended `\n`. */
    val text: String

    /** Index in [text] of the appended `\n`: anything from here on is not in the source. */
    val virtualNewline: Int

    /** Frontmatter and directives that were cut out, as (start, end) pairs of original offsets. */
    val frontmatter: IntArray?
    val directives: List<IntArray>

    /** For each index of [text], the original offset of its first unit. */
    private val origStart: IntArray

    /** Original offsets where a line starts. */
    private val lineStarts: IntArray

    init {
        // 1. Line endings: "\r\n" and a lone "\r" become "\n".
        val norm = StringBuilder(original.length)
        val normOrig = IntArray(original.length + 1)
        var i = 0
        while (i < original.length) {
            val c = original[i]
            normOrig[norm.length] = i
            if (c == '\r') {
                norm.append('\n')
                i += if (i + 1 < original.length && original[i + 1] == '\n') 2 else 1
            } else {
                norm.append(c)
                i++
            }
        }
        normOrig[norm.length] = original.length
        val n = norm.length

        // 2. Regions to remove, as (start, end) pairs of indices into norm, in order.
        val removed = ArrayList<Int>()
        var pos = 0
        val fm = frontmatterEnd(norm)
        var fmRange: IntArray? = null
        if (fm > 0) {
            removed.add(0)
            removed.add(fm)
            fmRange = intArrayOf(normOrig[0], normOrig[fm])
            pos = fm
        }
        val directiveRanges = ArrayList<IntArray>()
        while (pos < n) {
            val lineStart = pos
            var q = pos
            while (q < n && norm[q] != '\n' && CharClasses.isJsSpace(norm[q])) q++
            var lineEnd = q
            while (lineEnd < n && norm[lineEnd] != '\n') lineEnd++
            if (startsWith(norm, "%%{", q)) {
                val close = indexOf(norm, "}%%", q + 3)
                val end = if (close < 0) n else close + 3
                removed.add(q)
                removed.add(end)
                directiveRanges.add(intArrayOf(normOrig[q], normOrig[end]))
                pos = end
                // The rest of the line after a directive is ordinary text.
                while (pos < n && norm[pos] != '\n') pos++
                if (pos < n) pos++
                continue
            }
            if (startsWith(norm, "%%", q) && q + 2 < n && norm[q + 2] != '\n' && norm[q + 2] != '{') {
                val end = if (lineEnd < n) lineEnd + 1 else n
                removed.add(lineStart)
                removed.add(end)
                pos = end
                continue
            }
            pos = if (lineEnd < n) lineEnd + 1 else n
        }

        // 3. Copy what is left, trimming leading white space, then append "\n".
        val out = StringBuilder(n + 1)
        val map = IntArray(n + 2)
        var r = 0
        var k = 0
        var started = false
        while (k < n) {
            if (r < removed.size && k >= removed[r]) {
                k = maxOf(k, removed[r + 1])
                r += 2
                continue
            }
            val c = norm[k]
            if (!started && CharClasses.isJsSpace(c)) {
                k++
                continue
            }
            started = true
            map[out.length] = normOrig[k]
            out.append(c)
            k++
        }
        // 4. Mermaid's encodeEntities drops the last `;` of a line with a `style` or `classDef` colour.
        val dropped = styleSemicolons(out)
        if (dropped.isNotEmpty()) {
            var w = 0
            var d = 0
            for (r in 0 until out.length) {
                if (d < dropped.size && dropped[d] == r) {
                    d++
                    continue
                }
                out.setCharAt(w, out[r])
                map[w] = map[r]
                w++
            }
            out.setLength(w)
        }
        virtualNewline = out.length
        map[out.length] = original.length
        out.append('\n')
        map[out.length] = original.length
        text = out.toString()
        origStart = map
        frontmatter = fmRange
        directives = directiveRanges

        // Line starts in the original: after "\n", after "\r\n", after a lone "\r".
        val starts = ArrayList<Int>()
        starts.add(0)
        var j = 0
        while (j < original.length) {
            val c = original[j]
            if (c == '\n') {
                starts.add(j + 1)
            } else if (c == '\r') {
                if (j + 1 < original.length && original[j + 1] == '\n') j++
                starts.add(j + 1)
            }
            j++
        }
        lineStarts = IntArray(starts.size)
        for (s in starts.indices) lineStarts[s] = starts[s]
    }

    /** The original offset of text index [i]. The appended `\n` maps to the end of the source. */
    fun originalStart(i: Int): Int = if (i >= virtualNewline) original.length else origStart[i]

    /** The original offset just past text index [i]. */
    fun originalEnd(i: Int): Int {
        if (i >= virtualNewline) return original.length
        val o = origStart[i]
        if (original[o] == '\r' && o + 1 < original.length && original[o + 1] == '\n') return o + 2
        return o + 1
    }

    /** A range of text indices `[start, end)` as an original source range. */
    fun range(start: Int, end: Int): SourceRange {
        val s = originalStart(start)
        val e = if (end <= start) s else originalEnd(end - 1)
        return originalRange(s, maxOf(s, e))
    }

    /** A range of original offsets with its lines and columns. */
    fun originalRange(start: Int, end: Int): SourceRange {
        val startLine = lineIndex(start)
        val endLine = lineIndex(end)
        return SourceRange(
            start, end,
            startLine + 1, start - lineStarts[startLine] + 1,
            endLine + 1, end - lineStarts[endLine] + 1,
        )
    }

    private fun lineIndex(offset: Int): Int {
        var lo = 0
        var hi = lineStarts.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (lineStarts[mid] <= offset) lo = mid else hi = mid - 1
        }
        return lo
    }

    companion object {
        /**
         * The `;` that Mermaid's encodeEntities removes, in order: on each line, `/style.*:\S*#.*;/` and then
         * `/classDef.*:\S*#.*;/` each drop the last `;` of their match (so `style A fill:#f9f;` reads as
         * `style A fill:#f9f`). A match runs from the first `style` (or `classDef`) on the line, needs a
         * `:` after it with a `#` after that and no white space between, and ends at the last `;` after
         * that `#`. Lines end where JavaScript's `.` stops.
         */
        fun styleSemicolons(s: CharSequence): IntArray {
            val dropped = ArrayList<Int>()
            var lineStart = 0
            val n = s.length
            while (lineStart <= n) {
                var lineEnd = lineStart
                while (lineEnd < n && !isJsLineEnd(s[lineEnd])) lineEnd++
                var first = -1
                for (keyword in KEYWORDS) {
                    val semi = matchEnd(s, lineStart, lineEnd, keyword, first)
                    if (semi >= 0) {
                        dropped.add(semi)
                        first = semi
                    }
                }
                lineStart = lineEnd + 1
            }
            dropped.sort()
            val result = IntArray(dropped.size)
            for (i in dropped.indices) result[i] = dropped[i]
            return result
        }

        private val KEYWORDS = arrayOf("style", "classDef")

        private fun isJsLineEnd(c: Char): Boolean = c == '\n' || c == '\r' || c == ' ' || c == ' '

        /**
         * The `;` the keyword's regex drops on the line [start] to [end], or -1. [skip] is a `;` an earlier
         * regex already dropped (it is no longer in the text).
         */
        private fun matchEnd(s: CharSequence, start: Int, end: Int, keyword: String, skip: Int): Int {
            val at = indexOf(s.subSequence(start, end), keyword, 0)
            if (at < 0) return -1
            var lastSemi = -1
            for (i in start until end) {
                if (s[i] == ';' && i != skip) lastSemi = i
            }
            if (lastSemi < 0) return -1
            // A `:` after the keyword, then non-space characters to a `#` before the last `;`.
            var c = start + at + keyword.length
            while (c < lastSemi) {
                if (s[c] == ':') {
                    var h = c + 1
                    while (h < lastSemi && s[h] != '#' && (h == skip || !CharClasses.isJsSpace(s[h]))) h++
                    if (h < lastSemi && s[h] == '#') return lastSemi
                }
                c++
            }
            return -1
        }

        fun startsWith(s: CharSequence, prefix: String, at: Int): Boolean {
            if (at < 0 || at + prefix.length > s.length) return false
            for (i in prefix.indices) {
                if (s[at + i] != prefix[i]) return false
            }
            return true
        }

        fun indexOf(s: CharSequence, needle: String, from: Int): Int {
            var i = from
            while (i + needle.length <= s.length) {
                if (startsWith(s, needle, i)) return i
                i++
            }
            return -1
        }

        /**
         * End of a frontmatter block at the start of [s], or 0 if there is none. As Mermaid's
         * matchFrontMatter: optional indent, `---`, white space up to a newline, then a later line
         * that is the same indent and `---`, followed by white space that holds a newline.
         */
        fun frontmatterEnd(s: CharSequence): Int {
            val n = s.length
            var cursor = 0
            while (cursor < n && s[cursor] != '\n' && CharClasses.isJsSpace(s[cursor])) cursor++
            if (!startsWith(s, "---", cursor)) return 0
            var i = cursor + 3
            var openingEnd = -1
            while (i < n && CharClasses.isJsSpace(s[i])) {
                if (s[i] == '\n' && openingEnd < 0) openingEnd = i
                i++
            }
            if (openingEnd < 0) return 0
            val fence = s.subSequence(0, cursor).toString() + "---"
            var j = openingEnd + 1
            while (j < n) {
                if (s[j] == '\n' && startsWith(s, fence, j + 1)) {
                    var k = j + 1 + fence.length
                    var lastBreak = -1
                    while (k < n && CharClasses.isJsSpace(s[k])) {
                        if (s[k] == '\n') lastBreak = k
                        k++
                    }
                    if (lastBreak >= 0) return lastBreak + 1
                }
                j++
            }
            return 0
        }
    }
}
