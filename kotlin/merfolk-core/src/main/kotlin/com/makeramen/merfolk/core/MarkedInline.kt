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
// Bounded work. marked's rules scan ahead, and on text that never closes (`**a ` thousands of times,
// `<!--` or `[a](` repeated) they scan the rest of the text again from every start: quadratic in the
// label, seconds for a long one. The same answers come from indexes built once per text or per frame:
// where each closer next occurs, each forward walk's answer remembered for every position it passed,
// and for emphasis the right-delimiter regex's matches with, per left delimiter, the least running
// total a closing match reaches, so one that never closes is known at once. Two bounds change what is
// drawn, only for text no one writes: emphasis nested more than MAX_DEPTH deep is lexed as text,
// and a URL's trailing punctuation is dropped in at most MAX_BACKPEDAL passes. Each lex charges its
// text's length to the render's Control.
//
// Port changes line by line to MarkedInline.swift.

internal object MarkedInline {
    /** Bold, as a style bit for [lex]. */
    const val BOLD: Int = 1

    /** Italic, as a style bit for [lex]. */
    const val ITALIC: Int = 2

    private const val NONE = -1

    /** Most emphasis frames open at once, the paragraph's own included: deeper emphasis is lexed as text. */
    const val MAX_DEPTH: Int = 32

    /** Most passes of a URL's `_backpedal`; marked repeats it until nothing changes, one character a pass. */
    const val MAX_BACKPEDAL: Int = 64

    /** A memo entry not yet known. */
    private const val UNKNOWN = -2

    /** One inlineTokens call: the text `[start, end)` of [s], its masked copy, and where it has got to. */
    private class Frame(val start: Int, val end: Int, val masked: String, val style: Int) {
        var pos = start
        var prevChar = NONE
        var keepPrev = false

        /** The right delimiters of `*` and of `_` in [masked], indexed at the first emphasis tried here. */
        var ast: Delims? = null
        var und: Delims? = null

        /** Per position up to [end]: where a link label from there ends, and a strikethrough of one and of two tildes. */
        var labelEnds: IntArray? = null
        var dels1: IntArray? = null
        var dels2: IntArray? = null

        /** Per position from [start] to [end]: the last link destination end at or before it that a title and `)` can follow. */
        var tails: IntArray? = null
    }

    /**
     * Appends paragraph [text] as Mermaid draws it to [out], and each appended unit's style bits
     * ([BOLD], [ITALIC]) to [styles]. Charges [control] one unit per unit of [text]; when it says stop,
     * appends the text as it is.
     */
    fun lex(text: String, out: StringBuilder, styles: MutableList<Int>, control: Control? = null) {
        if (control != null && !control.charge(text.length.toLong())) {
            out.append(text)
            for (k in text.indices) styles.add(0)
            return
        }
        val lexer = Lexer(text, out, styles)
        lexer.run()
    }

    /** Index arrays from the end of [s]: `next[i]` is the first position at or after `i` where [at] holds, or `s.length`. */
    private inline fun nextWhere(n: Int, at: (Int) -> Boolean): IntArray {
        val next = IntArray(n + 1)
        next[n] = n
        for (i in n - 1 downTo 0) next[i] = if (at(i)) i else next[i + 1]
        return next
    }

    /**
     * emStrongRDelimAst ([ast]) or emStrongRDelimUnd over a frame's masked text [m], indexed: the match
     * the global regex finds at each position (all but the alternative anchored at the start, which
     * [Lexer.emStrong] checks itself), the first match at or after each position, and for each class of
     * left delimiter (its length mod 3) the least running total that any closing match brings it to,
     * from each match on. A left delimiter that never closes, which marked finds by scanning the rest of
     * the text, is then known in constant time; one that closes walks the matches up to its closer, text
     * the frame then steps over.
     */
    private class Delims(val m: String, val ast: Boolean) {
        val len = m.length
        val d = if (ast) '*' else '_'

        /** The match at each position: its end ([NONE] for none), capture group (0 to 6) and group length. */
        val matchEnd = IntArray(len)
        val group = IntArray(len)
        val rLen = IntArray(len)

        /** The first match at or after each position, stepping by code points as the regex does; [NONE] for none. */
        val next = IntArray(len + 1)

        /** Per class (left length mod 3), per match: the least running total over the closing matches from it ([INF] for none). */
        val least = Array(3) { IntArray(len) }

        init {
            val nextD = nextWhere(len) { m[it] == d }
            val runEnd = nextWhere(len) { m[it] != d }
            for (q in 0 until len) {
                matchEnd[q] = NONE
                val c0 = cp(m, q, len)
                if (c0 != d.code) {
                    // [^d]+(?=[^d]): the run of other characters to the next d (or the end), all but its last.
                    val nd = nextD[q]
                    val lastStart = if (nd - 2 >= q && m[nd - 2].isHighSurrogate() && m[nd - 1].isLowSurrogate()) nd - 2 else nd - 1
                    if (lastStart > q) {
                        matchEnd[q] = lastStart
                        group[q] = 0
                        continue
                    }
                }
                val runStart = q + cpLen(m, q, len)
                val rEnd = if (runStart < len) runEnd[runStart] else runStart
                if (rEnd == runStart || c0 == d.code) continue
                val after = if (rEnd < len) cp(m, rEnd, len) else NONE
                val g = when {
                    punctOnly(c0, ast) && (after == NONE || isSpace(after)) -> 1
                    notPunctSpace(c0, ast) && (after == NONE || punctSpace(after, ast)) -> 2
                    punctSpace(c0, ast) && after != NONE && notPunctSpace(after, ast) -> 3
                    isSpace(c0) && after != NONE && punctOnly(after, ast) -> 4
                    punctOnly(c0, ast) && after != NONE && punctOnly(after, ast) -> 5
                    ast && notPunctSpace(c0, true) && after != NONE && notPunctSpace(after, true) -> 6
                    else -> -1
                }
                if (g < 0) continue
                matchEnd[q] = rEnd
                group[q] = g
                rLen[q] = rEnd - runStart
            }
            next[len] = NONE
            for (q in len - 1 downTo 0) {
                if (matchEnd[q] != NONE) {
                    next[q] = q
                } else {
                    val s = q + cpLen(m, q, len)
                    next[q] = if (s >= len) NONE else next[s]
                }
            }
            for (q in len - 1 downTo 0) {
                if (matchEnd[q] == NONE) continue
                val nx = next[matchEnd[q]]
                for (c in 0 until 3) {
                    val g = group[q]
                    val r = rLen[q]
                    var delta = 0
                    var closing = false
                    if (g == 3 || g == 4) {
                        delta = r
                    } else if (g == 1 || g == 2 || ((g == 5 || g == 6) && !(c != 0 && (c + r) % 3 == 0))) {
                        delta = -r
                        closing = true
                    }
                    val rest = if (nx == NONE) INF else least[c][nx]
                    var best = if (closing) delta else INF
                    if (rest != INF && delta + rest < best) best = delta + rest
                    least[c][q] = best
                }
            }
        }

        companion object {
            const val INF = Int.MAX_VALUE / 4
        }
    }

    // ---- Characters ----

    /** The code point at [i] (a pair read whole only when both halves are before [end]). */
    private fun cp(t: CharSequence, i: Int, end: Int): Int {
        val c = t[i]
        if (c.isHighSurrogate() && i + 1 < end && t[i + 1].isLowSurrogate()) return Character.toCodePoint(c, t[i + 1])
        return c.code
    }

    private fun cpLen(t: CharSequence, i: Int, end: Int): Int = if (cp(t, i, end) >= 0x10000) 2 else 1

    private fun isSpace(cp: Int): Boolean = cp < 0x10000 && CharClasses.isJsSpace(cp.toChar())

    private fun isPunct(cp: Int): Boolean = MermaidTables.isPunctuationOrSymbol(cp)

    private fun notPunctSpace(cp: Int, ast: Boolean): Boolean = (!isSpace(cp) && !isPunct(cp)) || (ast && cp == '~'.code)

    private fun punctSpace(cp: Int, ast: Boolean): Boolean = (isSpace(cp) || isPunct(cp)) && !(ast && cp == '~'.code)

    private fun punctOnly(cp: Int, ast: Boolean): Boolean = isPunct(cp) && !(ast && cp == '~'.code)

    private class Lexer(val s: String, val out: StringBuilder, val styles: MutableList<Int>) {
        /** marked's `state.inLink`: inside `<a …>`, where bare URLs are not links. */
        var inLink = false
        val stack = ArrayList<Frame>()

        /** The frame being lexed: the one whose end the tokenizers are given. */
        var frame: Frame? = null

        val n = s.length

        // Where each closer next occurs in [s] (each built at its first use): `-->`, `?>`, `]]>`, `>`;
        // a space, tab, line feed or control character; anything but a space or tab; anything but
        // JavaScript white space.
        private var commentEnds: IntArray? = null
        private var piEnds: IntArray? = null
        private var cdataEnds: IntArray? = null
        private var gts: IntArray? = null
        private var hrefStops: IntArray? = null
        private var nonBlanks: IntArray? = null
        private var nonSpaces: IntArray? = null

        // For link titles, per closer (`"`, `'`, `)`): the next one not after a backslash, and the last
        // one at or before each position that JavaScript white space and `)` follow.
        private var unescaped: Array<IntArray>? = null
        private var closing: Array<IntArray>? = null

        private fun commentEnd(q: Int): Int {
            val a = commentEnds ?: nextWhere(n) { it + 2 < n && s[it] == '-' && s[it + 1] == '-' && s[it + 2] == '>' }.also { commentEnds = it }
            return a[minOf(q, n)]
        }

        private fun piEnd(q: Int): Int {
            val a = piEnds ?: nextWhere(n) { it + 1 < n && s[it] == '?' && s[it + 1] == '>' }.also { piEnds = it }
            return a[minOf(q, n)]
        }

        private fun cdataEnd(q: Int): Int {
            val a = cdataEnds ?: nextWhere(n) { it + 2 < n && s[it] == ']' && s[it + 1] == ']' && s[it + 2] == '>' }.also { cdataEnds = it }
            return a[minOf(q, n)]
        }

        private fun gt(q: Int): Int {
            val a = gts ?: nextWhere(n) { s[it] == '>' }.also { gts = it }
            return a[minOf(q, n)]
        }

        private fun hrefStop(q: Int): Int {
            val a = hrefStops ?: nextWhere(n) { s[it] == ' ' || s[it] == '\t' || s[it] == '\n' || s[it].code <= 0x1f }.also { hrefStops = it }
            return a[minOf(q, n)]
        }

        private fun nonBlank(q: Int): Int {
            val a = nonBlanks ?: nextWhere(n) { s[it] != ' ' && s[it] != '\t' }.also { nonBlanks = it }
            return a[minOf(q, n)]
        }

        private fun nonSpace(q: Int): Int {
            val a = nonSpaces ?: nextWhere(n) { !CharClasses.isJsSpace(s[it]) }.also { nonSpaces = it }
            return a[minOf(q, n)]
        }

        private fun closerIndex(c: Char): Int = if (c == '"') 0 else if (c == '\'') 1 else 2

        private fun titleIndexes() {
            if (unescaped != null) return
            val closers = charArrayOf('"', '\'', ')')
            unescaped = Array(3) { k -> nextWhere(n) { s[it] == closers[k] && it > 0 && s[it - 1] != '\\' } }
            closing = Array(3) { k ->
                val last = IntArray(n + 1)
                var found = NONE
                for (i in 0..n) {
                    if (i < n && s[i] == closers[k]) {
                        val e = nonSpace(i + 1)
                        if (e < n && s[e] == ')') found = i
                    }
                    last[i] = found
                }
                last
            }
        }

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
            frame = f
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
            val em = if (stack.size < MAX_DEPTH) emStrong(f, i) else null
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

        /** Whether [s] has [prefix] (lower case) at [at] before [end], in ASCII lower case. */
        fun startsWithIgnoreCaseAt(at: Int, end: Int, prefix: String): Boolean {
            if (at + prefix.length > end) return false
            for (k in prefix.indices) {
                if (lower(s[at + k]) != prefix[k]) return false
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
            // anyPunctuation, with the regex's lastIndex kept from the text before each replacement: in
            // one pass over the text, so the search goes on that many units past the `++` (one more
            // after an astral character, whose match is a unit longer than its replacement).
            var copied = start
            var q = start
            while (q < end) {
                if (s[q] == '\\' && q + 1 < end && isPunct(cp(s, q + 1, end))) {
                    val matchLength = 1 + cpLen(s, q + 1, end)
                    n.append(s, copied, q)
                    n.append("++")
                    copied = q + matchLength
                    q = copied + (matchLength - 2)
                    continue
                }
                q += cpLen(s, q, end)
            }
            if (copied < end) n.append(s, copied, end)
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
            val ast = c == '*'
            val delims = (if (ast) f.ast else f.und) ?: Delims(m, ast).also { if (ast) f.ast = it else f.und = it }
            // The regex runs over the masked text from `from` (as marked's over its tail): first the
            // alternative anchored there, then the matches from where each ends.
            val anchored = anchoredEnd(m, from, ast)
            var node = if (anchored >= 0) delims.next[anchored] else delims.next[minOf(from, m.length)]
            if (node == NONE || lLength.toLong() + delims.least[lLength % 3][node] > 0L) return null
            var delimTotal = lLength
            var midDelimTotal = 0
            while (node != NONE) {
                val group = delims.group[node]
                val following = delims.next[delims.matchEnd[node]]
                if (group == 0) {
                    node = following
                    continue
                }
                var rLength = delims.rLen[node]
                if (group == 3 || group == 4) {
                    delimTotal += rLength
                    node = following
                    continue
                } else if (group == 5 || group == 6) {
                    if (lLength % 3 != 0 && (lLength + rLength) % 3 == 0) {
                        midDelimTotal += rLength
                        node = following
                        continue
                    }
                }
                delimTotal -= rLength
                if (delimTotal > 0) {
                    node = following
                    continue
                }
                rLength = minOf(rLength, rLength + delimTotal + midDelimTotal)
                val lastCharLength = cpLen(m, node, m.length)
                val rawLength = minOf(srcLength, lLength + (node - from) + lastCharLength + rLength)
                return intArrayOf(rawLength, if (minOf(lLength, rLength) % 2 == 1) 1 else 0)
            }
            return null
        }

        /** marked's `punctuation` rule on the character before a delimiter: white space, punctuation or a symbol, not `*` or `_`. */
        private fun isPrevPunctuation(unit: Int): Boolean {
            if (unit == '*'.code || unit == '_'.code) return false
            if (unit in 0xD800..0xDFFF) return false
            return isSpace(unit) || isPunct(unit)
        }

        /**
         * The right-delimiter regex's alternative anchored at the start of the text after a left
         * delimiter, at [from] in [m]: `^[^_*]*?__[^_*]*?\*[^_*]*?(?=__)` (for `_`: the same with `**` and
         * `_`). Where its match ends, or [NONE]. The other alternatives are [Delims]': (?!d)punct(d+)(?=\s|$)
         * is group 1, notPunctSpace(d+)(?!d)(?=punctSpace|$) 2, (?!d)punctSpace(d+)(?=notPunctSpace) 3,
         * \s(d+)(?!d)(?=punct) 4, (?!d)punct(d+)(?!d)(?=punct) 5, notPunctSpace(\*+)(?=notPunctSpace) 6 (for
         * `*` only), and [^d]+(?=[^d]) none.
         */
        private fun anchoredEnd(m: String, from: Int, ast: Boolean): Int {
            val len = m.length
            val d = if (ast) '*' else '_'
            val other = if (ast) '_' else '*'
            var q = from
            while (q < len && m[q] != '_' && m[q] != '*') q++
            if (q + 1 < len && m[q] == other && m[q + 1] == other) {
                q += 2
                while (q < len && m[q] != '_' && m[q] != '*') q++
                if (q < len && m[q] == d) {
                    q++
                    while (q < len && m[q] != '_' && m[q] != '*') q++
                    if (q + 1 < len && m[q] == other && m[q + 1] == other) return q
                }
            }
            return NONE
        }

        // ---- The other tokenizers, each anchored at [i] and ending by [end]; a length, or 0 ----

        /** marked's `tag`: an HTML comment, closing tag, opening tag, processing instruction, declaration or CDATA. */
        fun tag(i: Int, end: Int): Int {
            if (s[i] != '<' || i + 1 >= end) return 0
            if (startsWith(i, end, "<!--")) {
                val q = i + 4
                if (q < end && s[q] == '>') return q + 1 - i
                if (q + 1 < end && s[q] == '-' && s[q + 1] == '>') return q + 2 - i
                val e = commentEnd(q)
                return if (e + 2 < end) e + 3 - i else 0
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
                val e = piEnd(i + 2)
                return if (e + 1 < end) e + 2 - i else 0
            }
            if (s[i + 1] == '!') {
                if (startsWith(i, end, "<![CDATA[")) {
                    val e = cdataEnd(i + 9)
                    return if (e + 2 < end) e + 3 - i else 0
                }
                var q = i + 2
                if (q >= end || !isAsciiAlpha(s[q])) return 0
                while (q < end && isAsciiAlpha(s[q])) q++
                if (q >= end || !CharClasses.isJsSpace(s[q])) return 0
                val e = gt(q + 1)
                if (e < end) return e + 1 - i
            }
            return 0
        }

        /**
         * A link label (marked's `_label`) from [q0], up to its `]`: nested `[…]`, escapes, code spans and
         * other characters, lazily. The index of the `]`, or -1. The walk depends only on where it is and
         * on [end] (the frame's), so its answer is kept for every position it passed: each link and
         * reference link tried in the frame walks only text no earlier one did.
         */
        private fun labelEnd(q0: Int, end: Int): Int {
            val f = frame
            if (f == null || f.end != end) return labelWalk(q0, end, null)
            val memo = f.labelEnds ?: IntArray(end + 1) { UNKNOWN }.also { f.labelEnds = it }
            return labelWalk(q0, end, memo)
        }

        private fun labelWalk(q0: Int, end: Int, memo: IntArray?): Int {
            val passed = if (memo != null) ArrayList<Int>() else null
            val answer = labelSteps(q0, end, memo, passed)
            if (memo != null && passed != null) for (q in passed) memo[q] = answer
            return answer
        }

        private fun labelSteps(q0: Int, end: Int, memo: IntArray?, passed: MutableList<Int>?): Int {
            var q = q0
            while (q < end) {
                if (memo != null && passed != null) {
                    if (memo[q] != UNKNOWN) return memo[q]
                    passed.add(q)
                }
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
            // The longest run that lets a title and `)` follow: the last end at or before the run's end.
            val longest = minOf(hrefStop(h), end)
            val e = lastTail(longest, end)
            if (e >= h) return linkChecked(i, labelStart, close, hrefStart, e, linkTail(e, end))
            return 0
        }

        /**
         * The last position at or before [x] where [linkTail] matches, or [NONE]: from the frame's index of
         * them (built at its first link), so a destination costs its run's length once, not at every link
         * tried in it.
         */
        private fun lastTail(x: Int, end: Int): Int {
            val f = frame
            if (f == null || f.end != end || x < f.start) {
                var e = x
                while (e >= 0 && linkTail(e, end) <= 0) e--
                return if (e >= 0) e else NONE
            }
            val tails = f.tails ?: IntArray(end - f.start + 1).also { a ->
                var last = NONE
                for (q in f.start..end) {
                    if (linkTail(q, end) > 0) last = q
                    a[q - f.start] = last
                }
                f.tails = a
            }
            return tails[x - f.start]
        }

        /**
         * After a link destination at [q]: an optional title, then `\s*\)`. The end, or 0. The title's
         * closers that the content can reach are those up to the first not after a backslash (or right
         * after the opener), and the furthest of them that white space and `)` follow wins: both come
         * from indexes of [s], so this takes constant time.
         */
        private fun linkTail(q: Int, end: Int): Int {
            // (?:[ \t]*(?:\n[ \t]*)?)(title) first.
            var t = minOf(nonBlank(q), end)
            if (t < end && s[t] == '\n') t = minOf(nonBlank(t + 1), end)
            if (t < end && (s[t] == '"' || s[t] == '\'' || s[t] == '(')) {
                val closer = if (s[t] == '(') ')' else s[t]
                titleIndexes()
                val k = closerIndex(closer)
                val first = if (t + 1 < end && s[t + 1] == closer) t + 1 else (if (t + 2 <= n) unescaped!![k][t + 2] else n)
                val upper = if (first < end) first else end - 1
                if (upper > t) {
                    var r = closing!![k][upper]
                    while (r > t && nonSpace(r + 1) >= end) r = if (r > 0) closing!![k][r - 1] else NONE
                    if (r > t) return nonSpace(r + 1) + 1
                }
            }
            val e = nonSpace(q)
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
            // space, ~ or \, then the same tildes and no tilde after them. The walk depends only on where
            // it is, the tildes and [end] (the frame's), so its answer is kept for every position it passed.
            val f = frame
            val memo = if (f == null || f.end != end) {
                null
            } else if (count == 1) {
                f.dels1 ?: IntArray(end + 1) { UNKNOWN }.also { f.dels1 = it }
            } else {
                f.dels2 ?: IntArray(end + 1) { UNKNOWN }.also { f.dels2 = it }
            }
            val passed = if (memo != null) ArrayList<Int>() else null
            val stop = delSteps(q, end, count, memo, passed)
            if (memo != null && passed != null) for (e in passed) memo[e] = stop
            return if (stop > 0) stop - i else 0
        }

        /** [del]'s walk from [q]: where the strikethrough ends, or 0 for none. */
        private fun delSteps(q: Int, end: Int, count: Int, memo: IntArray?, passed: MutableList<Int>?): Int {
            var e = q
            while (e < end) {
                if (memo != null && passed != null) {
                    if (memo[e] != UNKNOWN) return memo[e]
                    passed.add(e)
                }
                val step = if (s[e] == '\\' && e + 1 < end) 2 else 1
                val lastOk = step == 2 || (!CharClasses.isJsSpace(s[e]) && s[e] != '~' && s[e] != '\\')
                val next = e + step
                if (lastOk && next + count <= end) {
                    var tildes = true
                    for (k in 0 until count) if (s[next + k] != '~') tildes = false
                    if (tildes && (next + count >= end || s[next + count] != '~')) return next + count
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
            val close = gt(q + 1)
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
                // _backpedal until it stops changing, at most MAX_BACKPEDAL times.
                // Each pass over the text's first `length` units, the part kept so far.
                val text = s.substring(i, e)
                var length = text.length
                for (pass in 0 until MAX_BACKPEDAL) {
                    val back = backpedal(text, length)
                    if (back == length) break
                    length = back
                }
                return length
            }
            // ^[A-Za-z0-9._+-]+(@)[a-zA-Z0-9-_]+(?:\.[a-zA-Z0-9-_]*[a-zA-Z0-9])+(?![-_])
            var p = i
            while (p < end && (isAsciiAlnum(s[p]) || s[p] == '.' || s[p] == '_' || s[p] == '+' || s[p] == '-')) p++
            if (p == i || p >= end || s[p] != '@') return 0
            var e = p + 1
            while (e < end && (isAsciiAlnum(s[e]) || s[e] == '-' || s[e] == '_' || s[e] == '.')) e++
            // The longest end that the domain pattern takes whole, with no - or _ after it. Every unit
            // from p + 1 to e is a letter, digit, -, _ or dot, so an end b takes the pattern whole when
            // a dot after the first unit comes before b - 1, the unit before b is a letter or digit, and
            // so is the one before every dot after the first (no label after the first ends otherwise):
            // so b is at most the first such dot that is not, and the ends are tried down from there.
            var firstDot = p + 1
            while (firstDot < e && s[firstDot] != '.') firstDot++
            if (firstDot == p + 1 || firstDot >= e) return 0
            var top = e
            for (k in firstDot + 1 until e) {
                if (s[k] == '.' && !isAsciiAlnum(s[k - 1])) {
                    top = k
                    break
                }
            }
            var cand = top
            while (cand > firstDot + 1) {
                if (isAsciiAlnum(s[cand - 1]) && (cand >= end || (s[cand] != '-' && s[cand] != '_'))) return cand - i
                cand--
            }
            return 0
        }

        /**
         * One pass of marked's `_backpedal` over the first [n] units of [t]:
         * `(?:[^?!.,:;*_'"~()&]+|\([^)]*\)|&(?![a-zA-Z0-9]+;$)|[?!.,:;*_'"~)]+(?!$))+`, from the start; the
         * length of the match (0 when none).
         */
        private fun backpedal(t: String, n: Int): Int {
            var p = 0
            while (p < n) {
                val c = t[p]
                if (!isBackpedalStop(c)) {
                    while (p < n && !isBackpedalStop(t[p])) p++
                    continue
                }
                if (c == '(') {
                    var r = p + 1
                    while (r < n && t[r] != ')') r++
                    if (r >= n) break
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
                while (r < n && isBackpedalTrailing(t[r])) r++
                if (r >= n) r = n - 1
                if (r <= p) break
                p = r
            }
            return p
        }

        /** `?!.,:;*_'"~()&`, which `_backpedal`'s plain run stops at. */
        private fun isBackpedalStop(c: Char): Boolean = c == '(' || c == '&' || isBackpedalTrailing(c)

        /** `?!.,:;*_'"~)`, the punctuation `_backpedal` drops at the end. */
        private fun isBackpedalTrailing(c: Char): Boolean = when (c) {
            '?', '!', '.', ',', ':', ';', '*', '_', '\'', '"', '~', ')' -> true
            else -> false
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
                if (startsWithIgnoreCaseAt(p, end, "http") || startsWithIgnoreCaseAt(p, end, "ftp://") || startsWith(p, end, "www.")) {
                    return p - i
                }
                // [^ ](?= {2,}\n): one more character, then stop.
                if (c != ' ' && spacesThenBreak(p + 1, end)) return p + 1 - i
                // [^emailchars](?=emailchars+@): one more character, then stop.
                if (!isEmailLocal(c) && emailAhead(p + 1, end)) return p + 1 - i
                p++
            }
        }

        // The ends of runs of spaces and of an address's local characters, which inlineText looks past at
        // every character it takes: indexed, or a long run costs its length at each.
        private var spaceRuns: IntArray? = null
        private var localRuns: IntArray? = null

        private fun spacesThenBreak(q: Int, end: Int): Boolean {
            val runs = spaceRuns ?: nextWhere(n) { s[it] != ' ' }.also { spaceRuns = it }
            val r = minOf(runs[minOf(q, n)], end)
            return r - q >= 2 && r < end && s[r] == '\n'
        }

        private fun emailAhead(q: Int, end: Int): Boolean {
            val runs = localRuns ?: nextWhere(n) { !isEmailLocal(s[it]) }.also { localRuns = it }
            val r = minOf(runs[minOf(q, n)], end)
            return r > q && r < end && s[r] == '@'
        }
    }
}
