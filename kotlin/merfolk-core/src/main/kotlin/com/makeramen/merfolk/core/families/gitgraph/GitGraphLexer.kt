package com.makeramen.merfolk.core

// The git graph lexer: internal. Port changes line by line to GitGraphLexer.swift.
//
// Mermaid 12.2.0 parses git graphs with Langium (@mermaid-js/parser 2.0.1, gitGraph.langium,
// reference.langium and common.langium; MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist), whose lexer is
// Chevrotain's: the token types are tried in a fixed order at each position and the first that
// matches wins, except that a keyword gives way to a longer REFERENCE (Chevrotain's LONGER_ALT). The
// order, as Langium builds it: the keywords, longest first (`gitGraph` only before white space, `%%`
// or the end, as Mermaid's token builder adds), then the terminals in grammar order: ACC_DESCR,
// ACC_TITLE, TITLE, INT, STRING, NEWLINE, WHITESPACE, YAML, DIRECTIVE, SINGLE_LINE_COMMENT and
// REFERENCE. White space, YAML blocks, directives and comments are dropped. Where nothing matches,
// Chevrotain skips characters until something does; each such run is one ERROR token here.
//
// Every pattern is matched by hand in linear time. The three that can reach far ahead (a block
// `accDescr { … }`, a YAML block and a directive) find their closers through tables built once.

internal object GitTok {
    const val CHERRY_PICK = 0
    const val GIT_GRAPH_COLON = 1
    const val HIGHLIGHT = 2
    const val GIT_GRAPH = 3
    const val CHECKOUT = 4
    const val REVERSE = 5
    const val PARENT = 6
    const val COMMIT = 7
    const val NORMAL = 8
    const val BRANCH = 9
    const val ORDER = 10
    const val SWITCH = 11
    const val TYPE = 12
    const val MERGE = 13
    const val MSG = 14
    const val TAG = 15
    const val ID = 16
    const val LR = 17
    const val TB = 18
    const val BT = 19
    const val COLON = 20
    const val ACC_DESCR = 21
    const val ACC_TITLE = 22
    const val TITLE = 23
    const val INT = 24
    const val STRING = 25
    const val NEWLINE = 26
    const val REFERENCE = 27

    /** Characters no token matches (Chevrotain's lexer error). */
    const val ERROR = 28

    /** A quote that starts no string: its string is not closed (also a lexer error to Mermaid). */
    const val UNCLOSED_STRING = 29
    const val EOF = 30

    /** The keywords in Langium's order (longest first), and whether REFERENCE may take over one. */
    val KEYWORDS = arrayOf(
        "cherry-pick", "gitGraph:", "HIGHLIGHT", "gitGraph", "checkout", "REVERSE", "parent:", "commit", "NORMAL",
        "branch", "order:", "switch", "type:", "merge", "msg:", "tag:", "id:", "LR", "TB", "BT", ":",
    )

    /** A keyword's own text for messages, or a terminal's name. */
    fun describe(kind: Int): String = when (kind) {
        in 0..COLON -> "'" + KEYWORDS[kind] + "'"
        ACC_DESCR -> "an accessibility description"
        ACC_TITLE -> "an accessibility title"
        TITLE -> "a title"
        INT -> "a number"
        STRING -> "a string"
        NEWLINE -> "a line break"
        REFERENCE -> "a name"
        EOF -> "the end of the input"
        else -> "text"
    }
}

/**
 * The tokens of one text: kinds, and start and end offsets, ending with [GitTok.EOF]. [unstableFrom]
 * is where the first opener without a closer starts (a quote, `accDescr {`, a YAML block's `---`, a
 * directive's `%%{`; the text's length when there is none): text added at the end could close it and
 * turn everything after it into one token, so no statement from there on is complete while streaming.
 */
internal class GitTokens(val kinds: IntArray, val starts: IntArray, val ends: IntArray, val count: Int, val unstableFrom: Int)

internal class GitGraphLexer(private val text: String) {
    private val n = text.length

    // Closers found ahead, built on first use: the next `}` at or after an index, the YAML closers
    // (`---` at a line start, then white space or the end) and the directive closers (`}%%`, then
    // white space or the end), each in increasing order.
    private var braceFrom = -1
    private var braceAt = -1
    private var yamlClosers: IntArray? = null
    private var directiveClosers: IntArray? = null
    private var unstableFrom = text.length

    // Where a string that reaches each index ends (its end, or -1), by quote, built on first use: a
    // scan that reaches an index another scan with the same quote reached ends as that one did, so
    // no index is scanned twice (a scan from every quote of `"\"\"\…` to the end was quadratic).
    private var doubleEnds: IntArray? = null
    private var singleEnds: IntArray? = null

    private fun unclosed(p: Int) {
        if (p < unstableFrom) unstableFrom = p
    }

    fun tokenize(): GitTokens {
        var kinds = IntArray(64)
        var starts = IntArray(64)
        var ends = IntArray(64)
        var count = 0
        fun add(kind: Int, start: Int, end: Int) {
            if (count == kinds.size) {
                kinds = kinds.copyOf(count * 2)
                starts = starts.copyOf(count * 2)
                ends = ends.copyOf(count * 2)
            }
            kinds[count] = kind
            starts[count] = start
            ends[count] = end
            count++
        }
        var p = 0
        var errorStart = -1
        while (p < n) {
            val m = match(p)
            if (m == null) {
                if (errorStart < 0) errorStart = p
                // A quote that starts no string yet: one added later could close it.
                if (text[p] == '"' || text[p] == '\'') unclosed(p)
                p++
                continue
            }
            if (errorStart >= 0) {
                addError(errorStart, p, ::add)
                errorStart = -1
            }
            if (m[0] >= 0) add(m[0], p, m[1])
            p = m[1]
        }
        if (errorStart >= 0) addError(errorStart, n, ::add)
        add(GitTok.EOF, n, n)
        return GitTokens(kinds, starts, ends, count, unstableFrom)
    }

    /** A run of unmatched characters; one that starts with a quote is an unclosed string. */
    private fun addError(start: Int, end: Int, add: (Int, Int, Int) -> Unit) {
        val c = text[start]
        add(if (c == '"' || c == '\'') GitTok.UNCLOSED_STRING else GitTok.ERROR, start, end)
    }

    /** The token at [p]: its kind (-1 for a dropped one) and end, or null when none matches. */
    private fun match(p: Int): IntArray? {
        val c = text[p]
        // Keywords, longest first; REFERENCE takes over a keyword it matches more of.
        for (k in GitTok.KEYWORDS.indices) {
            val word = GitTok.KEYWORDS[k]
            if (c != word[0] || !text.startsWith(word, p)) continue
            val end = p + word.length
            if (k == GitTok.GIT_GRAPH && !(end >= n || CharClasses.isJsSpace(text[end]) || text.startsWith("%%", end))) continue
            if (word[word.length - 1] != ':') {
                val ref = reference(p)
                if (ref > end) return intArrayOf(GitTok.REFERENCE, ref)
            }
            return intArrayOf(k, end)
        }
        accDescr(p).let { if (it >= 0) return intArrayOf(GitTok.ACC_DESCR, it) }
        accTitle(p).let { if (it >= 0) return intArrayOf(GitTok.ACC_TITLE, it) }
        title(p).let { if (it >= 0) return intArrayOf(GitTok.TITLE, it) }
        int(p).let { if (it >= 0) return intArrayOf(GitTok.INT, it) }
        string(p).let { if (it >= 0) return intArrayOf(GitTok.STRING, it) }
        if (c == '\n') return intArrayOf(GitTok.NEWLINE, p + 1)
        if (c == '\r' && p + 1 < n && text[p + 1] == '\n') return intArrayOf(GitTok.NEWLINE, p + 2)
        if (c == ' ' || c == '\t') {
            var e = p
            while (e < n && (text[e] == ' ' || text[e] == '\t')) e++
            return intArrayOf(-1, e)
        }
        yaml(p).let { if (it >= 0) return intArrayOf(-1, it) }
        directive(p).let { if (it >= 0) return intArrayOf(-1, it) }
        comment(p).let { if (it >= 0) return intArrayOf(-1, it) }
        reference(p).let { if (it >= 0) return intArrayOf(GitTok.REFERENCE, it) }
        return null
    }

    private fun isWord(c: Char): Boolean = CharClasses.isWord(c)

    private fun isLineBreak(c: Char): Boolean = c == '\n' || c == '\r'

    /** `[\t ]*`: the index after the tabs and spaces at [p]. */
    private fun blanks(p: Int): Int {
        var e = p
        while (e < n && (text[e] == ' ' || text[e] == '\t')) e++
        return e
    }

    /** `[^\n\r]*?(?=%%)|[^\n\r]*` from [p]: the first `%%` on the line, else the line's end. */
    private fun restOfLine(p: Int): Int {
        var e = p
        while (e < n && !isLineBreak(text[e])) {
            if (text[e] == '%' && e + 1 < n && text[e + 1] == '%') return e
            e++
        }
        return e
    }

    /** `\w([-./\w]*[-\w])?`: a REFERENCE, or -1. */
    fun reference(p: Int): Int {
        if (p >= n || !isWord(text[p])) return -1
        var end = p + 1
        var e = p + 1
        while (e < n) {
            val c = text[e]
            if (isWord(c) || c == '-') {
                e++
                end = e
            } else if (c == '.' || c == '/') {
                e++
            } else {
                break
            }
        }
        return end
    }

    /** `[\t ]*accDescr(?:[\t ]*:([^\n\r]*?(?=%%)|[^\n\r]*)|\s*{([^}]*)})`, or -1. */
    private fun accDescr(p: Int): Int {
        val q = blanks(p)
        if (!text.startsWith("accDescr", q)) return -1
        val after = q + 8
        val colon = blanks(after)
        if (colon < n && text[colon] == ':') return restOfLine(colon + 1)
        var b = after
        while (b < n && CharClasses.isJsSpace(text[b])) b++
        if (b >= n || text[b] != '{') return -1
        val close = nextBrace(b + 1)
        if (close < 0) unclosed(p)
        return if (close < 0) -1 else close + 1
    }

    /** The first `}` at or after [from], or -1; the queries only move forward, so this is linear. */
    private fun nextBrace(from: Int): Int {
        if (braceFrom >= 0 && from >= braceFrom && (braceAt < 0 || from <= braceAt)) return braceAt
        braceFrom = from
        braceAt = text.indexOf('}', from)
        return braceAt
    }

    /** `[\t ]*accTitle[\t ]*:(?:[^\n\r]*?(?=%%)|[^\n\r]*)`, or -1. */
    private fun accTitle(p: Int): Int {
        val q = blanks(p)
        if (!text.startsWith("accTitle", q)) return -1
        val colon = blanks(q + 8)
        if (colon >= n || text[colon] != ':') return -1
        return restOfLine(colon + 1)
    }

    /** `[\t ]*title(?:[\t ][^\n\r]*?(?=%%)|[\t ][^\n\r]*|)`, or -1. */
    private fun title(p: Int): Int {
        val q = blanks(p)
        if (!text.startsWith("title", q)) return -1
        val after = q + 5
        if (after < n && (text[after] == ' ' || text[after] == '\t')) return restOfLine(after + 1)
        return after
    }

    /** `0|[1-9][0-9]*(?!\.)`, with the backtracking that gives `12.5` the INT `1`; or -1. */
    private fun int(p: Int): Int {
        val c = text[p]
        if (c == '0') return p + 1
        if (c < '1' || c > '9') return -1
        var e = p + 1
        while (e < n && CharClasses.isDigit(text[e])) e++
        if (e < n && text[e] == '.') {
            // The last digit gives way, so the lookahead sees a digit; a single digit cannot.
            return if (e - p >= 2) e - 1 else -1
        }
        return e
    }

    /** `"([^"\\]|\\.)*"|'([^'\\]|\\.)*'` (strings may span lines; an escape may not end one), or -1. */
    private fun string(p: Int): Int {
        val quote = text[p]
        if (quote != '"' && quote != '\'') return -1
        val ends = (if (quote == '"') doubleEnds else singleEnds) ?: IntArray(n).also {
            it.fill(UNSCANNED)
            if (quote == '"') doubleEnds = it else singleEnds = it
        }
        var e = p + 1
        var result = -1
        while (e < n) {
            val known = ends[e]
            if (known != UNSCANNED) {
                result = known
                break
            }
            val c = text[e]
            if (c == quote) {
                result = e + 1
                break
            }
            if (c == '\\') {
                if (e + 1 >= n || CharClasses.isDotLineEnd(text[e + 1])) break
                e += 2
            } else {
                e++
            }
        }
        // Every index this scan reached ends as it did.
        var f = p + 1
        while (f < e) {
            ends[f] = result
            f += if (text[f] == '\\') 2 else 1
        }
        return result
    }

    /** `---[\t ]*\r?\n(?:[\S\s]*?\r?\n)?---(?:\r?\n|(?!\S))`, or -1. */
    private fun yaml(p: Int): Int {
        if (!text.startsWith("---", p)) return -1
        var e = blanks(p + 3)
        if (e < n && text[e] == '\r') e++
        if (e >= n || text[e] != '\n') return -1
        val open = e + 1
        val closers = yamlClosers ?: buildYamlClosers().also { yamlClosers = it }
        val at = firstAtOrAfter(closers, open)
        if (at < 0) {
            unclosed(p)
            return -1
        }
        var end = at + 3
        if (end < n && text[end] == '\r' && end + 1 < n && text[end + 1] == '\n') end += 2 else if (end < n && text[end] == '\n') end++
        return end
    }

    /** Where `---` starts a line and is followed by white space or the end. */
    private fun buildYamlClosers(): IntArray {
        val out = ArrayList<Int>()
        var i = text.indexOf("---", 1)
        while (i >= 0) {
            if (text[i - 1] == '\n' && (i + 3 >= n || CharClasses.isJsSpace(text[i + 3]))) out.add(i)
            i = text.indexOf("---", i + 1)
        }
        return out.toIntArray()
    }

    /** `[\t ]*%%{[\S\s]*?}%%(?:\r?\n|(?!\S))`, or -1. */
    private fun directive(p: Int): Int {
        val q = blanks(p)
        if (!text.startsWith("%%{", q)) return -1
        val closers = directiveClosers ?: buildDirectiveClosers().also { directiveClosers = it }
        val at = firstAtOrAfter(closers, q + 3)
        if (at < 0) {
            unclosed(p)
            return -1
        }
        var end = at + 3
        if (end < n && text[end] == '\r' && end + 1 < n && text[end + 1] == '\n') end += 2 else if (end < n && text[end] == '\n') end++
        return end
    }

    /** Where `}%%` is followed by white space or the end. */
    private fun buildDirectiveClosers(): IntArray {
        val out = ArrayList<Int>()
        var i = text.indexOf("}%%")
        while (i >= 0) {
            if (i + 3 >= n || CharClasses.isJsSpace(text[i + 3])) out.add(i)
            i = text.indexOf("}%%", i + 1)
        }
        return out.toIntArray()
    }

    /** `[\t ]*%%[^\n\r]*`, or -1. */
    private fun comment(p: Int): Int {
        val q = blanks(p)
        if (!text.startsWith("%%", q)) return -1
        var e = q + 2
        while (e < n && !isLineBreak(text[e])) e++
        return e
    }

    private fun firstAtOrAfter(sorted: IntArray, from: Int): Int {
        var lo = 0
        var hi = sorted.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (sorted[mid] < from) lo = mid + 1 else hi = mid
        }
        return if (lo < sorted.size) sorted[lo] else -1
    }

    private companion object {
        /** No string scan has reached the index yet. */
        const val UNSCANNED = Int.MIN_VALUE
    }
}
