package com.makeramen.merfolk.core

// marked 16's inline lexer (GitHub-flavoured, no `breaks`), as Mermaid 12.2.0 draws its tokens: the
// text of a paragraph in a Markdown label, with `strong` and `em` as bold and italic, an `escape` as its
// character, and every other token (code span, link, strikethrough, autolink, HTML, line break) as its
// source text. Ported from marked's Lexer.inlineTokens and Tokenizer (marked: MIT License, Copyright
// (c) 2018+ MarkedJS, (c) 2011-2018 Christopher Jeffrey; the full notice is in THIRD_PARTY_NOTICES.md).
// marked's rules are regular expressions; each is a hand-written scanner here, so both languages match
// to the unit, and Unicode's P, S, L and N classes come from MermaidTables. marked lexes the text of an
// emphasis again for what is inside it: here an explicit stack of frames, never recursion.
//
// Port changes line by line to MarkedInline.swift.

internal object MarkedInline {
    /** Bold, as a style bit for [lex]. */
    const val BOLD: Int = 1

    /** Italic, as a style bit for [lex]. */
    const val ITALIC: Int = 2

    private const val NONE = -1

    /** One inlineTokens call: the text `[start, end)` of [s], its masked copy, and where it has got to. */
    private class Frame(val start: Int, val end: Int, val masked: String, val style: Int) {
        var pos = start
        var prevChar = NONE
        var keepPrev = false
    }

    /**
     * Appends paragraph [text] as Mermaid draws it to [out], and each appended unit's style bits
     * ([BOLD], [ITALIC]) to [styles].
     */
    fun lex(text: String, out: StringBuilder, styles: MutableList<Int>) {
        val lexer = Lexer(text, out, styles)
        lexer.run()
    }

    private class Lexer(val s: String, val out: StringBuilder, val styles: MutableList<Int>) {
        /** marked's `state.inLink`: inside `<a …>`, where bare URLs are not links. */
        var inLink = false
        val stack = ArrayList<Frame>()

        fun run() {
            stack.add(Frame(0, s.length, mask(0, s.length), 0))
            while (stack.isNotEmpty()) {
                val f = stack[stack.size - 1]
                if (f.pos >= f.end) {
                    stack.removeAt(stack.size - 1)
                    continue
                }
                step(f)
            }
        }

        private fun emit(from: Int, to: Int, style: Int) {
            for (k in from until to) {
                out.append(s[k])
                styles.add(style)
            }
        }

        /** One token of frame [f], as inlineTokens' loop takes it. */
        private fun step(f: Frame) {
            if (!f.keepPrev) f.prevChar = NONE
            f.keepPrev = false
            val i = f.pos
            val end = f.end
            // escape
            if (s[i] == '\\' && i + 1 < end && isAsciiPunctuation(s[i + 1])) {
                emit(i + 1, i + 2, f.style)
                f.pos = i + 2
                return
            }
            // tag
            var n = tag(i, end)
            if (n > 0) {
                val raw = s.substring(i, i + n)
                if (!inLink && startsWithIgnoreCase(raw, "<a ")) {
                    inLink = true
                } else if (inLink && startsWithIgnoreCase(raw, "</a>")) {
                    inLink = false
                }
                emitRaw(f, n)
                return
            }
            n = link(i, end)
            if (n > 0) {
                emitRaw(f, n)
                return
            }
            if (reflink(i, end)) {
                // No link definitions: marked gives the first character as text.
                emitRaw(f, 1)
                return
            }
            val em = emStrong(f, i)
            if (em != null) {
                val rawLength = em[0]
                val strong = em[1] == 0
                val d = if (strong) 2 else 1
                f.pos = i + rawLength
                val innerStart = i + d
                val innerEnd = maxOf(innerStart, i + rawLength - d)
                stack.add(Frame(innerStart, innerEnd, mask(innerStart, innerEnd), f.style or (if (strong) BOLD else ITALIC)))
                return
            }
            n = codespan(i, end)
            if (n <= 0) n = br(i, end)
            if (n <= 0) n = del(i, end)
            if (n <= 0) n = autolink(i, end)
            if (n <= 0 && !inLink) n = url(i, end)
            if (n > 0) {
                emitRaw(f, n)
                return
            }
            n = inlineText(i, end)
            emit(i, i + n, f.style)
            f.pos = i + n
            if (s[i + n - 1] != '_') f.prevChar = s[i + n - 1].code
            f.keepPrev = true
        }

        private fun emitRaw(f: Frame, n: Int) {
            emit(f.pos, f.pos + n, f.style)
            f.pos += n
        }

        // ---- Characters ----

        /** The code point at [i] (a pair read whole only when both halves are before [end]). */
        fun cp(t: CharSequence, i: Int, end: Int): Int {
            val c = t[i]
            if (c.isHighSurrogate() && i + 1 < end && t[i + 1].isLowSurrogate()) return Character.toCodePoint(c, t[i + 1])
            return c.code
        }

        fun cpLen(t: CharSequence, i: Int, end: Int): Int = if (cp(t, i, end) >= 0x10000) 2 else 1

        fun isSpace(cp: Int): Boolean = cp < 0x10000 && CharClasses.isJsSpace(cp.toChar())

        fun isPunct(cp: Int): Boolean = MermaidTables.isPunctuationOrSymbol(cp)

        fun isAsciiPunctuation(c: Char): Boolean =
            (c in '!'..'/') || (c in ':'..'@') || (c in '['..'`') || (c in '{'..'~')

        fun isAsciiWord(c: Char): Boolean = CharClasses.isWord(c)

        fun isAsciiAlpha(c: Char): Boolean = (c in 'a'..'z') || (c in 'A'..'Z')

        fun isAsciiAlnum(c: Char): Boolean = isAsciiAlpha(c) || (c in '0'..'9')

        /** ASCII lower case, as JavaScript's `/i` compares the ASCII patterns here. */
        fun lower(c: Char): Char = if (c in 'A'..'Z') c + 32 else c

        fun startsWithIgnoreCase(t: String, prefix: String): Boolean {
            if (t.length < prefix.length) return false
            for (k in prefix.indices) {
                if (lower(t[k]) != prefix[k]) return false
            }
            return true
        }

        fun startsWith(at: Int, end: Int, prefix: String): Boolean {
            if (at + prefix.length > end) return false
            for (k in prefix.indices) {
                if (s[at + k] != prefix[k]) return false
            }
            return true
        }

        // ---- The masked source (inlineTokens' first pass) ----

        /**
         * The frame text `[start, end)` as inlineTokens masks it for emphasis: each `\` before a
         * punctuation or symbol character becomes `++` (anyPunctuation), then each link `[…](…)`, code
         * span and HTML tag becomes `[aaa]` of its length (blockSkip). An escaped astral character makes
         * the copy shorter, as in marked.
         */
        fun mask(start: Int, end: Int): String {
            val n = StringBuilder(end - start)
            n.append(s, start, end)
            // anyPunctuation, with the regex's lastIndex kept from the text before each replacement.
            var last = 0
            while (true) {
                var p = last
                var found = -1
                while (p < n.length) {
                    if (n[p] == '\\' && p + 1 < n.length && isPunct(cp(n, p + 1, n.length))) {
                        found = p
                        break
                    }
                    p += cpLen(n, p, n.length)
                }
                if (found < 0) break
                val matchLength = 1 + cpLen(n, found + 1, n.length)
                n.replace(found, found + matchLength, "++")
                last = found + matchLength
            }
            // blockSkip.
            var p = 0
            while (p < n.length) {
                val m = blockSkipAt(n, p)
                if (m > 0) {
                    n.setCharAt(p, '[')
                    for (k in p + 1 until p + m - 1) n.setCharAt(k, 'a')
                    n.setCharAt(p + m - 1, ']')
                    p += m
                } else {
                    p++
                }
            }
            return n.toString()
        }

        /** blockSkip at [p]: a link `[…](…)`, a code span not after a backtick, or `<…>`; its length or 0. */
        private fun blockSkipAt(n: CharSequence, p: Int): Int {
            val len = n.length
            val c = n[p]
            if (c == '[') {
                var q = p + 1
                while (q < len) {
                    val d = n[q]
                    if (d == ']') {
                        if (q + 1 < len && n[q + 1] == '(') {
                            val close = maskedParens(n, q + 2)
                            if (close > 0) return close - p
                        }
                        return 0
                    }
                    if (d == '[') return 0
                    if (d == '`') {
                        val e = backtickSpan(n, q, len)
                        if (e < 0) return 0
                        q = e
                        continue
                    }
                    q++
                }
                return 0
            }
            if (c == '`') {
                if (p > 0 && n[p - 1] == '`') return 0
                val e = backtickSpan(n, p, len)
                return if (e > 0) e - p else 0
            }
            if (c == '<') {
                if (p + 1 < len && n[p + 1] == ' ') return 0
                var q = p + 1
                while (q < len) {
                    if (n[q] == '<') return 0
                    if (n[q] == '>') return q + 1 - p
                    q++
                }
            }
            return 0
        }

        /** `` (`+)[^`]+\1(?!`) `` at [p]: the end of the span, or -1. */
        private fun backtickSpan(n: CharSequence, p: Int, len: Int): Int {
            var q = p
            while (q < len && n[q] == '`') q++
            val count = q - p
            if (q >= len || n[q] == '`') return -1
            while (q < len && n[q] != '`') q++
            if (q >= len) return -1
            var r = q
            while (r < len && n[r] == '`') r++
            return if (r - q == count) r else -1
        }

        /** blockSkip's `\((?:\\[\s\S]|[^\\\(\)]|\((?:\\[\s\S]|[^\\\(\)])*\))*\)` content from [q]: the end after `)`, or -1. */
        private fun maskedParens(n: CharSequence, q0: Int): Int {
            val len = n.length
            var q = q0
            while (q < len) {
                val d = n[q]
                if (d == '\\') {
                    if (q + 1 >= len) return -1
                    q += 2
                    continue
                }
                if (d == ')') return q + 1
                if (d == '(') {
                    var r = q + 1
                    while (r < len) {
                        val e = n[r]
                        if (e == '\\') {
                            if (r + 1 >= len) return -1
                            r += 2
                            continue
                        }
                        if (e == '(') return -1
                        if (e == ')') break
                        r++
                    }
                    if (r >= len) return -1
                    q = r + 1
                    continue
                }
                q++
            }
            return -1
        }

        // ---- emStrong ----

        /**
         * marked's emStrong at [i] in [f]: the raw length and 0 for `strong` or 1 for `em`, or null. The
         * left delimiter is emStrongLDelim; the right one is found by running emStrongRDelimAst (for `*`)
         * or emStrongRDelimUnd (for `_`) over the masked text after it, counting delimiters as marked does.
         */
        private fun emStrong(f: Frame, i: Int): IntArray? {
            val end = f.end
            val c = s[i]
            if (c != '*' && c != '_') return null
            var k = i
            while (k < end && s[k] == c) k++
            if (k >= end) return null
            val next = cp(s, k, end)
            if (isSpace(next)) return null
            var punctAfter = false
            var wordAfter = false
            if (c == '*') {
                punctAfter = isPunct(next) && next != '~'.code
            } else {
                if (next != '~'.code && isPunct(next)) punctAfter = true else wordAfter = true
            }
            val lLength = k - i
            // `_` cannot open between letters or digits.
            if (wordAfter && f.prevChar != NONE && MermaidTables.isLetterOrNumber(f.prevChar)) return null
            if (punctAfter && f.prevChar != NONE && !isPrevPunctuation(f.prevChar)) return null
            val m = f.masked
            val srcLength = end - i
            val from = maxOf(0, m.length - srcLength + lLength)
            val ms = m.substring(from)
            var delimTotal = lLength
            var midDelimTotal = 0
            var last = 0
            val ast = c == '*'
            while (true) {
                val r = rDelim(ms, last, ast) ?: return null
                last = r[1]
                val group = r[2]
                if (group == 0) continue
                var rLength = r[4] - r[3]
                if (group == 3 || group == 4) {
                    delimTotal += rLength
                    continue
                } else if (group == 5 || group == 6) {
                    if (lLength % 3 != 0 && (lLength + rLength) % 3 == 0) {
                        midDelimTotal += rLength
                        continue
                    }
                }
                delimTotal -= rLength
                if (delimTotal > 0) continue
                rLength = minOf(rLength, rLength + delimTotal + midDelimTotal)
                val lastCharLength = cpLen(ms, r[0], ms.length)
                val rawLength = minOf(srcLength, lLength + r[0] + lastCharLength + rLength)
                return intArrayOf(rawLength, if (minOf(lLength, rLength) % 2 == 1) 1 else 0)
            }
        }

        /** marked's `punctuation` rule on the character before a delimiter: white space, punctuation or a symbol, not `*` or `_`. */
        private fun isPrevPunctuation(unit: Int): Boolean {
            if (unit == '*'.code || unit == '_'.code) return false
            if (unit in 0xD800..0xDFFF) return false
            return isSpace(unit) || isPunct(unit)
        }

        /**
         * The next match of emStrongRDelimAst ([ast]) or emStrongRDelimUnd in [m] at or after [from], as a
         * global regex finds it: start, end, the capture group that matched (0 for none, 1 to 6), and the
         * group's start and end; null when there is none.
         */
        private fun rDelim(m: String, from: Int, ast: Boolean): IntArray? {
            val d = if (ast) '*' else '_'
            val len = m.length
            var p = from
            while (p < len) {
                val r = rDelimAt(m, p, ast, d)
                if (r != null) return r
                p += cpLen(m, p, len)
            }
            return null
        }

        private fun notPunctSpace(cp: Int, ast: Boolean): Boolean = (!isSpace(cp) && !isPunct(cp)) || (ast && cp == '~'.code)

        private fun punctSpace(cp: Int, ast: Boolean): Boolean = (isSpace(cp) || isPunct(cp)) && !(ast && cp == '~'.code)

        private fun punctOnly(cp: Int, ast: Boolean): Boolean = isPunct(cp) && !(ast && cp == '~'.code)

        private fun rDelimAt(m: String, p: Int, ast: Boolean, d: Char): IntArray? {
            val len = m.length
            val other = if (ast) '_' else '*'
            if (p == 0) {
                // ^[^_*]*?__[^_*]*?\*[^_*]*?(?=__) (for `_`: the same with ** and _).
                var q = 0
                while (q < len && m[q] != '_' && m[q] != '*') q++
                if (q + 1 < len && m[q] == other && m[q + 1] == other) {
                    q += 2
                    while (q < len && m[q] != '_' && m[q] != '*') q++
                    if (q < len && m[q] == d) {
                        q++
                        while (q < len && m[q] != '_' && m[q] != '*') q++
                        if (q + 1 < len && m[q] == other && m[q + 1] == other) return intArrayOf(0, q, 0, 0, 0)
                    }
                }
            }
            val c0 = cp(m, p, len)
            // [^d]+(?=[^d]): a run of other characters, all but its last.
            if (c0 != d.code) {
                var q = p
                var count = 0
                var lastStart = p
                while (q < len && m[q] != d) {
                    lastStart = q
                    q += cpLen(m, q, len)
                    count++
                }
                if (count >= 2) return intArrayOf(p, lastStart, 0, 0, 0)
            }
            val l0 = cpLen(m, p, len)
            val runStart = p + l0
            var runEnd = runStart
            while (runEnd < len && m[runEnd] == d) runEnd++
            if (runEnd == runStart || c0 == d.code) return null
            val after = if (runEnd < len) cp(m, runEnd, len) else NONE
            // (?!d)punct(d+)(?=\s|$)
            if (punctOnly(c0, ast) && (after == NONE || isSpace(after))) return intArrayOf(p, runEnd, 1, runStart, runEnd)
            // notPunctSpace(d+)(?!d)(?=punctSpace|$)
            if (notPunctSpace(c0, ast) && (after == NONE || punctSpace(after, ast))) return intArrayOf(p, runEnd, 2, runStart, runEnd)
            // (?!d)punctSpace(d+)(?=notPunctSpace)
            if (punctSpace(c0, ast) && after != NONE && notPunctSpace(after, ast)) return intArrayOf(p, runEnd, 3, runStart, runEnd)
            // \s(d+)(?!d)(?=punct)
            if (isSpace(c0) && after != NONE && punctOnly(after, ast)) return intArrayOf(p, runEnd, 4, runStart, runEnd)
            // (?!d)punct(d+)(?!d)(?=punct)
            if (punctOnly(c0, ast) && after != NONE && punctOnly(after, ast)) return intArrayOf(p, runEnd, 5, runStart, runEnd)
            // notPunctSpace(\*+)(?=notPunctSpace), for `*` only
            if (ast && notPunctSpace(c0, true) && after != NONE && notPunctSpace(after, true)) return intArrayOf(p, runEnd, 6, runStart, runEnd)
            return null
        }

        // ---- The other tokenizers, each anchored at [i] and ending by [end]; a length, or 0 ----

        /** marked's `tag`: an HTML comment, closing tag, opening tag, processing instruction, declaration or CDATA. */
        fun tag(i: Int, end: Int): Int {
            if (s[i] != '<' || i + 1 >= end) return 0
            if (startsWith(i, end, "<!--")) {
                var q = i + 4
                if (q < end && s[q] == '>') return q + 1 - i
                if (q + 1 < end && s[q] == '-' && s[q + 1] == '>') return q + 2 - i
                while (q + 2 < end) {
                    if (s[q] == '-' && s[q + 1] == '-' && s[q + 2] == '>') return q + 3 - i
                    q++
                }
                return 0
            }
            if (s[i + 1] == '/') {
                var q = i + 2
                if (q >= end || !isAsciiAlpha(s[q])) return 0
                q++
                while (q < end && (isAsciiWord(s[q]) || s[q] == ':' || s[q] == '-')) q++
                while (q < end && CharClasses.isJsSpace(s[q])) q++
                return if (q < end && s[q] == '>') q + 1 - i else 0
            }
            if (isAsciiAlpha(s[i + 1])) {
                var q = i + 2
                while (q < end && (isAsciiWord(s[q]) || s[q] == '-')) q++
                while (true) {
                    // \s*\/?> ends the tag (the attributes are lazy).
                    var e = q
                    while (e < end && CharClasses.isJsSpace(s[e])) e++
                    if (e < end && s[e] == '/') e++
                    if (e < end && s[e] == '>') return e + 1 - i
                    // \s+[a-zA-Z:_][\w.:-]*(?:\s*=\s*value)?
                    var a = q
                    while (a < end && CharClasses.isJsSpace(s[a])) a++
                    if (a == q || a >= end || !(isAsciiAlpha(s[a]) || s[a] == ':' || s[a] == '_')) return 0
                    a++
                    while (a < end && (isAsciiWord(s[a]) || s[a] == '.' || s[a] == ':' || s[a] == '-')) a++
                    var v = a
                    while (v < end && CharClasses.isJsSpace(s[v])) v++
                    if (v < end && s[v] == '=') {
                        v++
                        while (v < end && CharClasses.isJsSpace(s[v])) v++
                        if (v < end && (s[v] == '"' || s[v] == '\'')) {
                            val quote = s[v]
                            var w = v + 1
                            while (w < end && s[w] != quote) w++
                            if (w >= end) return 0
                            a = w + 1
                        } else {
                            var w = v
                            while (w < end && !CharClasses.isJsSpace(s[w]) && s[w] != '"' && s[w] != '\'' && s[w] != '=' &&
                                s[w] != '<' && s[w] != '>' && s[w] != '`'
                            ) {
                                w++
                            }
                            if (w == v) return 0
                            a = w
                        }
                    }
                    q = a
                }
            }
            if (s[i + 1] == '?') {
                var q = i + 2
                while (q + 1 < end) {
                    if (s[q] == '?' && s[q + 1] == '>') return q + 2 - i
                    q++
                }
                return 0
            }
            if (s[i + 1] == '!') {
                if (startsWith(i, end, "<![CDATA[")) {
                    var q = i + 9
                    while (q + 2 < end) {
                        if (s[q] == ']' && s[q + 1] == ']' && s[q + 2] == '>') return q + 3 - i
                        q++
                    }
                    return 0
                }
                var q = i + 2
                if (q >= end || !isAsciiAlpha(s[q])) return 0
                while (q < end && isAsciiAlpha(s[q])) q++
                if (q >= end || !CharClasses.isJsSpace(s[q])) return 0
                q++
                while (q < end) {
                    if (s[q] == '>') return q + 1 - i
                    q++
                }
            }
            return 0
        }

        /**
         * A link label (marked's `_label`) from [q], up to its `]`: nested `[…]`, escapes, code spans and
         * other characters, lazily. The index of the `]`, or -1.
         */
        private fun labelEnd(q0: Int, end: Int): Int {
            var q = q0
            while (q < end) {
                val c = s[q]
                if (c == ']') return q
                if (c == '[') {
                    var r = q + 1
                    while (r < end && s[r] != ']') {
                        if (s[r] == '[') return -1
                        r += if (s[r] == '\\' && r + 1 < end) 2 else 1
                    }
                    if (r >= end) return -1
                    q = r + 1
                    continue
                }
                if (c == '\\') {
                    if (q + 1 >= end) return -1
                    q += 2
                    continue
                }
                if (c == '`') {
                    var r = q
                    while (r < end && s[r] == '`') r++
                    val count = r - q
                    var t = r
                    while (t < end && s[t] != '`') t++
                    if (t < end) {
                        while (t < end && s[t] == '`') t++
                        q = t
                        continue
                    }
                    // No later backtick: a run of two or more closes itself.
                    if (count >= 2) {
                        q = r
                        continue
                    }
                    return -1
                }
                q++
            }
            return -1
        }

        /** marked's `link`, with its checks of the destination: the raw length, or 0. */
        fun link(i: Int, end: Int): Int {
            var q = i
            if (s[q] == '!') q++
            if (q >= end || s[q] != '[') return 0
            val labelStart = q + 1
            val close = labelEnd(labelStart, end)
            if (close < 0 || close + 1 >= end || s[close + 1] != '(') return 0
            var h = close + 2
            while (h < end && CharClasses.isJsSpace(s[h])) h++
            val hrefStart = h
            // The destination: <…>, else the longest run that lets a title and `)` follow.
            if (h < end && s[h] == '<') {
                var e = h + 1
                var ok = false
                while (e < end) {
                    val c = s[e]
                    if (c == '\\' && e + 1 < end && !CharClasses.isDotLineEnd(s[e + 1])) {
                        e += 2
                        continue
                    }
                    if (c == '>') {
                        ok = e > h + 1
                        break
                    }
                    if (c == '\n' || c == '<' || c == '\\') break
                    e++
                }
                if (ok) {
                    val after = linkTail(e + 1, end)
                    if (after > 0) return linkChecked(i, labelStart, close, hrefStart, e + 1, after)
                }
            }
            var longest = h
            while (longest < end && s[longest] != ' ' && s[longest] != '\t' && s[longest] != '\n' && s[longest].code > 0x1f) longest++
            var e = longest
            while (e >= h) {
                val after = linkTail(e, end)
                if (after > 0) return linkChecked(i, labelStart, close, hrefStart, e, after)
                e--
            }
            return 0
        }

        /** After a link destination at [q]: an optional title, then `\s*\)`. The end, or 0. */
        private fun linkTail(q: Int, end: Int): Int {
            // (?:[ \t]*(?:\n[ \t]*)?)(title) first.
            var t = q
            while (t < end && (s[t] == ' ' || s[t] == '\t')) t++
            if (t < end && s[t] == '\n') {
                t++
                while (t < end && (s[t] == ' ' || s[t] == '\t')) t++
            }
            if (t < end && (s[t] == '"' || s[t] == '\'' || s[t] == '(')) {
                val closer = if (s[t] == '(') ')' else s[t]
                // Closers that the content can reach, furthest first.
                val candidates = ArrayList<Int>()
                var r = t + 1
                while (r < end) {
                    if (s[r] == closer) {
                        candidates.add(r)
                        if (r == t + 1 || s[r - 1] != '\\') break
                    }
                    r++
                }
                for (k in candidates.indices.reversed()) {
                    var e = candidates[k] + 1
                    while (e < end && CharClasses.isJsSpace(s[e])) e++
                    if (e < end && s[e] == ')') return e + 1
                }
            }
            var e = q
            while (e < end && CharClasses.isJsSpace(s[e])) e++
            return if (e < end && s[e] == ')') e + 1 else 0
        }

        /** marked's checks on a matched link (`[label](href…)` from [i] to [matchEnd]); the raw length or 0. */
        private fun linkChecked(i: Int, labelStart: Int, labelEnd: Int, hrefStart: Int, hrefEnd: Int, matchEnd: Int): Int {
            var ts = hrefStart
            var te = hrefEnd
            while (ts < te && CharClasses.isJsSpace(s[ts])) ts++
            while (te > ts && CharClasses.isJsSpace(s[te - 1])) te--
            if (ts < te && s[ts] == '<') {
                if (s[te - 1] != '>') return 0
                var b = te - 1
                while (b > ts && s[b - 1] == '\\') b--
                if ((te - b) % 2 == 0) return 0
                return matchEnd - i
            }
            // findClosingBracket(href, "()"): an unbalanced `)` cuts the link there.
            var depth = 0
            var k = hrefStart
            var cut = -1
            var hasClose = false
            for (x in hrefStart until hrefEnd) if (s[x] == ')') hasClose = true
            if (hasClose) {
                while (k < hrefEnd) {
                    val c = s[k]
                    if (c == '\\') {
                        k += 2
                        continue
                    }
                    if (c == '(') {
                        depth++
                    } else if (c == ')') {
                        depth--
                        if (depth < 0) {
                            cut = k - hrefStart
                            break
                        }
                    }
                    k++
                }
                if (cut < 0 && depth > 0) return 0
            }
            if (cut < 0) return matchEnd - i
            val o = (if (s[i] == '!') 5 else 4) + (labelEnd - labelStart) + cut
            var rawEnd = minOf(i + o, matchEnd)
            var rawStart = i
            while (rawEnd > rawStart && CharClasses.isJsSpace(s[rawEnd - 1])) rawEnd--
            while (rawStart < rawEnd && CharClasses.isJsSpace(s[rawStart])) rawStart++
            return rawEnd - i
        }

        /** marked's `reflink` or `nolink`: whether one matches at [i] (with no definitions, a text token of one character). */
        fun reflink(i: Int, end: Int): Boolean {
            var q = i
            if (s[q] == '!') q++
            if (q >= end || s[q] != '[') return false
            // nolink: \[(?!\s*\])(?:\\[\s\S]|[^\[\]\\])+\](?:\[\])?
            if (refEnd(q + 1, end) >= 0) return true
            // reflink: \[label\]\[ref\]
            val close = labelEnd(q + 1, end)
            if (close < 0 || close + 1 >= end || s[close + 1] != '[') return false
            return refEnd(close + 2, end) >= 0
        }

        /** `(?!\s*\])(?:\\[\s\S]|[^\[\]\\])+\]` from [q]: the index of the `]`, or -1. */
        private fun refEnd(q0: Int, end: Int): Int {
            var w = q0
            while (w < end && CharClasses.isJsSpace(s[w])) w++
            if (w < end && s[w] == ']') return -1
            var q = q0
            while (q < end) {
                val c = s[q]
                if (c == ']') return if (q > q0) q else -1
                if (c == '[') return -1
                if (c == '\\') {
                    if (q + 1 >= end) return -1
                    q += 2
                    continue
                }
                q++
            }
            return -1
        }

        /** marked's `codespan`: `` ^(`+)([^`]|[^`][\s\S]*?[^`])\1(?!`) ``. */
        fun codespan(i: Int, end: Int): Int {
            if (s[i] != '`') return 0
            var q = i
            while (q < end && s[q] == '`') q++
            val count = q - i
            if (q >= end) return 0
            var e = q + 1
            while (e < end) {
                if (s[e] == '`' && s[e - 1] != '`') {
                    var r = e
                    while (r < end && s[r] == '`') r++
                    if (r - e == count) return r - i
                    e = r
                    continue
                }
                e++
            }
            return 0
        }

        /** marked's `br`: two spaces or a backslash, a line break, and more than white space after it. */
        fun br(i: Int, end: Int): Int {
            var q = i
            if (s[q] == '\\') {
                q++
            } else {
                while (q < end && s[q] == ' ') q++
                if (q - i < 2) return 0
            }
            if (q >= end || s[q] != '\n') return 0
            var r = q + 1
            while (r < end && CharClasses.isJsSpace(s[r])) r++
            return if (r < end) q + 1 - i else 0
        }

        /** marked's GFM `del`: `~text~` or `~~text~~`. */
        fun del(i: Int, end: Int): Int {
            if (s[i] != '~') return 0
            var q = i
            while (q < end && s[q] == '~') q++
            val count = q - i
            if (count > 2 || q >= end || CharClasses.isJsSpace(s[q])) return 0
            // Lazily: content elements (an escape pair or one other character), the last not white
            // space, ~ or \, then the same tildes and no tilde after them.
            var e = q
            while (e < end) {
                val step = if (s[e] == '\\' && e + 1 < end) 2 else 1
                val lastOk = step == 2 || (!CharClasses.isJsSpace(s[e]) && s[e] != '~' && s[e] != '\\')
                val next = e + step
                if (lastOk && next + count <= end) {
                    var tildes = true
                    for (k in 0 until count) if (s[next + k] != '~') tildes = false
                    if (tildes && (next + count >= end || s[next + count] != '~')) return next + count - i
                }
                if (s[e] == '\\' && e + 1 >= end) return 0
                e = next
            }
            return 0
        }

        private fun isEmailLocal(c: Char): Boolean =
            isAsciiAlnum(c) || ".!#$%&'*+/=?_`{|}~-".indexOf(c) >= 0

        /** marked's `autolink`: `<scheme:…>` or `<address@example.org>`. */
        fun autolink(i: Int, end: Int): Int {
            if (s[i] != '<') return 0
            var q = i + 1
            if (q < end && isAsciiAlpha(s[q])) {
                var r = q + 1
                while (r < end && r - q <= 32 && (isAsciiAlnum(s[r]) || s[r] == '+' || s[r] == '.' || s[r] == '-')) r++
                if (r < end && s[r] == ':' && r - q >= 2 && r - q <= 32) {
                    var e = r + 1
                    while (e < end && !CharClasses.isJsSpace(s[e]) && s[e].code > 0x1f && s[e] != '<' && s[e] != '>') e++
                    if (e < end && s[e] == '>') return e + 1 - i
                }
            }
            // An address: local@label(.label)+ with labels of letters, digits and inner hyphens.
            while (q < end && isEmailLocal(s[q])) q++
            if (q == i + 1 || q >= end || s[q] != '@') return 0
            var close = q + 1
            while (close < end && s[close] != '>') close++
            if (close >= end) return 0
            if (!domainLabels(q + 1, close)) return 0
            return close + 1 - i
        }

        /** `[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?(?:\.same)+` over exactly `[a, b)`. */
        private fun domainLabels(a: Int, b: Int): Boolean {
            var labels = 0
            var p = a
            while (true) {
                var e = p
                while (e < b && s[e] != '.') e++
                val n = e - p
                if (n < 1 || n > 63 || !isAsciiAlnum(s[p]) || !isAsciiAlnum(s[e - 1])) return false
                for (k in p until e) if (!isAsciiAlnum(s[k]) && s[k] != '-') return false
                labels++
                if (e >= b) break
                p = e + 1
            }
            return labels >= 2
        }

        /** marked's GFM `url`: `http://…`, `https://…`, `ftp://…` or `www.…` (trailing punctuation dropped), or an address. */
        fun url(i: Int, end: Int): Int {
            var q = -1
            if (startsWithIgnoreCase(s.substring(i, minOf(end, i + 8)), "https://")) {
                q = i + 8
            } else if (startsWithIgnoreCase(s.substring(i, minOf(end, i + 7)), "http://") ||
                startsWithIgnoreCase(s.substring(i, minOf(end, i + 6)), "ftp://")
            ) {
                q = i + if (s[i] == 'f' || s[i] == 'F') 6 else 7
            } else if (startsWith(i, end, "www.")) {
                q = i + 4
            }
            if (q >= 0) {
                if (q >= end || !(isAsciiAlnum(s[q]) || s[q] == '-')) return 0
                var e = q
                while (e < end && !CharClasses.isJsSpace(s[e]) && s[e] != '<') e++
                // _backpedal until it stops changing.
                var text = s.substring(i, e)
                while (true) {
                    val back = backpedal(text)
                    if (back == text.length) break
                    text = text.substring(0, back)
                }
                return text.length
            }
            // ^[A-Za-z0-9._+-]+(@)[a-zA-Z0-9-_]+(?:\.[a-zA-Z0-9-_]*[a-zA-Z0-9])+(?![-_])
            var p = i
            while (p < end && (isAsciiAlnum(s[p]) || s[p] == '.' || s[p] == '_' || s[p] == '+' || s[p] == '-')) p++
            if (p == i || p >= end || s[p] != '@') return 0
            var e = p + 1
            while (e < end && (isAsciiAlnum(s[e]) || s[e] == '-' || s[e] == '_' || s[e] == '.')) e++
            // The longest end that the domain pattern takes whole, with no - or _ after it.
            var cand = e
            while (cand > p + 1) {
                if (emailDomain(p + 1, cand) && (cand >= end || (s[cand] != '-' && s[cand] != '_'))) return cand - i
                cand--
            }
            return 0
        }

        private fun emailDomain(a: Int, b: Int): Boolean {
            var e = a
            while (e < b && s[e] != '.') e++
            if (e == a || e >= b) return false
            for (k in a until e) if (!(isAsciiAlnum(s[k]) || s[k] == '-' || s[k] == '_')) return false
            var p = e
            while (p < b) {
                // \.[a-zA-Z0-9-_]*[a-zA-Z0-9]
                var r = p + 1
                while (r < b && s[r] != '.') r++
                if (r == p + 1 || !isAsciiAlnum(s[r - 1])) return false
                for (k in p + 1 until r) if (!(isAsciiAlnum(s[k]) || s[k] == '-' || s[k] == '_')) return false
                p = r
            }
            return true
        }

        /**
         * One pass of marked's `_backpedal` over [t]:
         * `(?:[^?!.,:;*_'"~()&]+|\([^)]*\)|&(?![a-zA-Z0-9]+;$)|[?!.,:;*_'"~)]+(?!$))+`, from the start; the
         * length of the match (0 when none).
         */
        private fun backpedal(t: String): Int {
            val n = t.length
            val stops = "?!.,:;*_'\"~()&"
            val trailing = "?!.,:;*_'\"~)"
            var p = 0
            while (p < n) {
                val c = t[p]
                if (stops.indexOf(c) < 0) {
                    while (p < n && stops.indexOf(t[p]) < 0) p++
                    continue
                }
                if (c == '(') {
                    val r = t.indexOf(')', p + 1)
                    if (r < 0) break
                    p = r + 1
                    continue
                }
                if (c == '&') {
                    var r = p + 1
                    while (r < n && isAsciiAlnum(t[r])) r++
                    if (r > p + 1 && r == n - 1 && t[r] == ';') break
                    p++
                    continue
                }
                var r = p
                while (r < n && trailing.indexOf(t[r]) >= 0) r++
                if (r >= n) r = n - 1
                if (r <= p) break
                p = r
            }
            return p
        }

        /** marked's GFM `text`: text up to the next character that may start another token. */
        fun inlineText(i: Int, end: Int): Int {
            var q = i
            if (s[q] == '`' || s[q] == '~') {
                while (q < end && (s[q] == '`' || s[q] == '~')) q++
            } else {
                q += 1
            }
            // (?= {2,}\n) or (?=email@) right after the first part.
            if (spacesThenBreak(q, end) || emailAhead(q, end)) return q - i
            var p = q
            while (true) {
                if (p >= end) return p - i
                val c = s[p]
                if (c == '\\' || c == '<' || c == '!' || c == '[' || c == '`' || c == '*' || c == '~' || c == '_') {
                    // The `_` case of \b_ is covered here too.
                    return p - i
                }
                if (startsWithIgnoreCase(s.substring(p, minOf(end, p + 4)), "http") || startsWithIgnoreCase(s.substring(p, minOf(end, p + 6)), "ftp://") ||
                    startsWith(p, end, "www.")
                ) {
                    return p - i
                }
                // [^ ](?= {2,}\n): one more character, then stop.
                if (c != ' ' && spacesThenBreak(p + 1, end)) return p + 1 - i
                // [^emailchars](?=emailchars+@): one more character, then stop.
                if (!isEmailLocal(c) && emailAhead(p + 1, end)) return p + 1 - i
                p++
            }
        }

        private fun spacesThenBreak(q: Int, end: Int): Boolean {
            var r = q
            while (r < end && s[r] == ' ') r++
            return r - q >= 2 && r < end && s[r] == '\n'
        }

        private fun emailAhead(q: Int, end: Int): Boolean {
            var r = q
            while (r < end && isEmailLocal(s[r])) r++
            return r > q && r < end && s[r] == '@'
        }
    }
}
