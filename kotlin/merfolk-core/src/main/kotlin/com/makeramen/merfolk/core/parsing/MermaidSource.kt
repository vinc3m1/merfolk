package com.makeramen.merfolk.core

/**
 * The source after Mermaid's preprocessing, with a map back to the original offsets. Every diagram
 * family parses this text: `mermaid.parse` preprocesses the same way whatever the diagram type, and
 * [DiagramDetector.detect] reads its first word.
 *
 * Steps, as `mermaid.parse` does them: line endings become `\n`, and in each `<tag …>` `="…"`
 * becomes `='…'` (Mermaid's cleanupText, [MermaidLexing.attributeQuotes]); frontmatter at the start and
 * every `%%{ … }%%` directive, wherever it starts, are cut out ([matchDirective]; the parser reads
 * them with [ConfigReader]); then lines that start with `%%` plus at least one more character, not
 * `{`, are comments and are removed with their newline (and any blank lines before them); leading white space is trimmed; the last `;` of a `style` or `classDef` line with a `#`
 * colour is dropped (Mermaid's encodeEntities, [styleSemicolons]); and one `\n` is appended, as
 * Mermaid does before lexing.
 *
 * With [keepComments] the comment lines stay (Mermaid's `code.withComments`, which a diagram whose
 * database sets `preserveCommentsWhenParsing` parses: event modeling diagrams); [detectionText] then
 * has them too, so such a source is for a family's parser, never for [DiagramDetector].
 *
 * Port changes line by line to `MermaidSource.swift`.
 */
internal class MermaidSource(private val original: String, keepComments: Boolean = false) {
    /** The cleaned text. Always ends with the appended `\n`. */
    val text: String

    /** Index in [text] of the appended `\n`: anything from here on is not in the source. */
    val virtualNewline: Int

    /**
     * Mermaid's `code.cleaned`: the text before encodeEntities and the appended `\n`, which Mermaid's
     * detectType reads ([DiagramDetector.detect]). The same as [text] up to [virtualNewline] unless a
     * style line lost a `;`.
     */
    val detectionText: String

    /**
     * The original source with cleanupText's attribute quotes rewritten, at the same offsets: what the
     * frontmatter and directive readers read ([frontmatter] and [directives] are offsets into it).
     */
    val quotedSource: String

    /** The frontmatter that was cut out, as a (start, end) pair of original offsets. */
    val frontmatter: IntArray?

    /**
     * The directives that were cut out, in order, each as original offsets: start, end, the type's
     * start and end, the arguments' kind ([ARGS_NONE], [ARGS_WORD] or [ARGS_BODY]) and their start
     * and end (untrimmed).
     */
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

        // Then, still in cleanupText, `/<(\w+)([^>]*)>/g` rewrites `="([^"]*)"` as `='$1'` in each tag's
        // attributes. Each `"` becomes a `'` in place, so every offset stays.
        val quoted = MermaidLexing.attributeQuotes(norm.toString())
        var rewritten: CharArray? = null
        for (k in 0 until n) {
            if (quoted[k] == norm[k]) continue
            norm.setCharAt(k, quoted[k])
            val r = rewritten ?: original.toCharArray().also { rewritten = it }
            r[normOrig[k]] = quoted[k]
        }
        quotedSource = rewritten?.let { String(it) } ?: original

        // 2. Frontmatter, then every directive wherever it starts (Mermaid's removeDirectives), as
        // (start, end) pairs of indices into norm, in order.
        val cut = ArrayList<Int>()
        var pos = 0
        val fm = frontmatterEnd(norm)
        var fmRange: IntArray? = null
        if (fm > 0) {
            cut.add(0)
            cut.add(fm)
            fmRange = intArrayOf(normOrig[0], normOrig[fm])
            pos = fm
        }
        val directiveRanges = ArrayList<IntArray>()
        while (pos < n) {
            val at = indexOf(norm, "%%{", pos)
            if (at < 0) break
            val match = matchDirective(norm, at)
            if (match == null) {
                pos = at + 1
                continue
            }
            cut.add(at)
            cut.add(match[0])
            directiveRanges.add(
                intArrayOf(
                    normOrig[at], normOrig[match[0]], normOrig[match[1]], normOrig[match[2]], match[3], normOrig[match[4]],
                    normOrig[match[5]],
                ),
            )
            pos = match[0]
        }

        // 3. What is left, then Mermaid's cleanupComments on it, `/^\s*%%(?!{)[^\n]+\n?/gm`: from a line
        // start (the start, or after `\n`, `\r`, U+2028 or U+2029, as JavaScript's multiline `^` takes
        // them), white space (newlines too), `%%`, at least one more character, not `{`, to the next
        // `\n` (U+2028 and U+2029 do not end it), and that `\n`, are removed. A blank line before a
        // comment goes with it, as the white space matches across it.
        val kept = StringBuilder(n)
        val keptNorm = IntArray(n + 1)
        var c0 = 0
        var k0 = 0
        while (k0 < n) {
            if (c0 < cut.size && k0 >= cut[c0]) {
                k0 = maxOf(k0, cut[c0 + 1])
                c0 += 2
                continue
            }
            keptNorm[kept.length] = k0
            kept.append(norm[k0])
            k0++
        }
        val m = kept.length
        val removed = ArrayList<Int>()
        pos = if (keepComments) m else 0
        while (pos < m) {
            val lineStart = pos
            var q = pos
            while (q < m && CharClasses.isJsSpace(kept[q])) q++
            if (startsWith(kept, "%%", q) && q + 2 < m && kept[q + 2] != '\n' && kept[q + 2] != '{') {
                var lineEnd = q + 2
                while (lineEnd < m && kept[lineEnd] != '\n') lineEnd++
                val end = if (lineEnd < m) lineEnd + 1 else m
                removed.add(lineStart)
                removed.add(end)
                pos = end
                continue
            }
            // Every line start up to q reaches the same q and fails too: the next try is a line start after it.
            var next = if (q > pos) q + 1 else pos + 1
            while (next < m && !CharClasses.isDotLineEnd(kept[next - 1])) next++
            pos = next
        }

        // 4. Copy the rest, trimming leading white space, then append "\n".
        val out = StringBuilder(m + 1)
        val map = IntArray(m + 2)
        var r = 0
        var k = 0
        var started = false
        while (k < m) {
            if (r < removed.size && k >= removed[r]) {
                k = maxOf(k, removed[r + 1])
                r += 2
                continue
            }
            val c = kept[k]
            if (!started && CharClasses.isJsSpace(c)) {
                k++
                continue
            }
            started = true
            map[out.length] = normOrig[keptNorm[k]]
            out.append(c)
            k++
        }
        // 5. Mermaid's encodeEntities drops the last `;` of a line with a `style` or `classDef` colour.
        val cleaned = out.toString()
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
        detectionText = cleaned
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

        const val ARGS_NONE = 0
        const val ARGS_WORD = 1
        const val ARGS_BODY = 2

        /**
         * Mermaid's directiveRegex at [at] (on `%%{`):
         * `%%{\s*(?:(\w+)\s*:|(\w+))\s*(?:(\w+)|((?:(?!}%%).|\r?\n)*))?\s*(?:}%%)?`. Returns the match end,
         * the type's start and end, the arguments' kind and their start and end, or null when it does not
         * match (no word after `%%{`). The body runs to `}%%`, to a U+2028 or U+2029 (which `.` does not
         * match), or to the end of the text; the close is optional.
         */
        fun matchDirective(s: CharSequence, at: Int): IntArray? {
            val n = s.length
            var p = at + 3
            while (p < n && CharClasses.isJsSpace(s[p])) p++
            val typeStart = p
            while (p < n && CharClasses.isWord(s[p])) p++
            val typeEnd = p
            if (typeEnd == typeStart) return null
            var q = p
            while (q < n && CharClasses.isJsSpace(s[q])) q++
            if (q < n && s[q] == ':') p = q + 1
            while (p < n && CharClasses.isJsSpace(s[p])) p++
            val argsStart = p
            val kind: Int
            if (p < n && CharClasses.isWord(s[p])) {
                while (p < n && CharClasses.isWord(s[p])) p++
                kind = ARGS_WORD
            } else {
                while (p < n && !startsWith(s, "}%%", p) && (s[p] == '\n' || !CharClasses.isDotLineEnd(s[p]))) p++
                kind = if (p > argsStart) ARGS_BODY else ARGS_NONE
            }
            val argsEnd = p
            while (p < n && CharClasses.isJsSpace(s[p])) p++
            if (startsWith(s, "}%%", p)) p += 3
            return intArrayOf(p, typeStart, typeEnd, kind, argsStart, argsEnd)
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
            // A `:` after the keyword, then non-space characters to a `#` before the last `;`: one pass,
            // remembering whether a `:` came since the last white space (a scan from every `:` was
            // quadratic in the line's length).
            var colon = false
            for (c in start + at + keyword.length until lastSemi) {
                val ch = s[c]
                if (ch == '#' && colon) return lastSemi
                if (ch == ':') {
                    colon = true
                } else if (c != skip && CharClasses.isJsSpace(ch)) {
                    colon = false
                }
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
