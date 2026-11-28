package com.makeramen.merfolk.core

// The pie chart lexer and parser: internal. Port changes line by line to PieParser.swift.
//
// Mermaid 12.2.0 parses pie charts with a Langium grammar (packages/parser/src/language/pie/
// pie.langium and common/common.langium) and fills PieDB from the tree (diagrams/pie/pieParser.ts,
// pieDb.ts). Mermaid rejects the source on any lexer or parser error, so strict mode stops at the
// first problem. The lexer is Chevrotain's as Langium builds it: at each position the token types are
// tried in order and the first that matches wins (white space and line breaks first, then the
// keywords `showData`, `pie` and `:`, then NUMBER_PIE, ACC_DESCR, ACC_TITLE, TITLE, STRING, and the
// hidden YAML, DIRECTIVE and comment rules); where none matches, characters are skipped one at a time
// until one does, and that run is a lexer error. The token table follows Pele's (obsidianmd/pele@
// 3a2f075, src/diagrams/pie/parser.ts and common/tokens.ts, MIT; see THIRD_PARTY_NOTICES.md), which
// checks it against Mermaid's generated lexer.
//
// The grammar: `pie` and an optional `showData` on the first line, then any number of line breaks,
// `title`, `accTitle` and `accDescr` statements and sections (`"label" : value`), each statement
// followed by a line break. A statement may follow `pie` on its line (`pie title Pets`).
//
// Every rule runs in linear time: the patterns that look ahead (a string's closing quote, an
// accessibility block's `}`, a YAML block's closing `---`, a directive's `}%%`) remember where a search
// failed, so a later attempt in the same stretch fails at once.

internal class PieParser(private val ctx: ParseContext) {
    // Mermaid's cleanupText rewrites `="…"` inside HTML tags as `='…'` before anything else; the
    // rewrite keeps every offset, so the lexer reads this copy and ranges stay the text's.
    private val text: String = attributeQuotes(ctx.text)
    private val n = text.length

    // The current token.
    private var kind = EOF
    private var tokStart = 0
    private var tokEnd = 0

    /** Where the lexer reads the next token. */
    private var pos = 0

    /** End of the token before the current one. */
    private var prevEnd = 0

    /** Why the current error token failed: [PLAIN], or an unterminated construct. */
    private var errorWhy = PLAIN

    // Failed look-ahead searches: from these positions on, the search cannot succeed.
    private var stringFailFrom = intArrayOf(-1, -1)
    private var stringFailAt = intArrayOf(-1, -1)
    private val lastBrace: Int = text.lastIndexOf('}')
    private var yamlNoCloseFrom = -1
    private var directiveNoCloseFrom = -1

    /**
     * Where a `%%{` that is not (yet) a directive, or an opening `---` line with no closing one,
     * starts, or -1: Mermaid's hidden DIRECTIVE and YAML rules would take everything up to a `}%%`
     * or `---` written later, so no statement after it is complete.
     */
    private var heldFrom = -1

    // The database, as PieDB keeps it.
    private val labels = ArrayList<String>()
    private val values = ArrayList<Double>()
    private val ranges = ArrayList<SourceRange>()
    private val seen = HashSet<String>() // lookup only, never iterated
    private var showData = false
    private var title: String? = null
    private var accTitle: String? = null
    private var accDescr: String? = null

    fun parse(): ParseResult {
        val section = PieConfigSection()
        val reader = ctx.readConfig(section)
        if (ctx.stopped) return ctx.result(null)
        advance()
        while (kind == NEWLINE) advance()
        header()
        while (!ctx.stopped) {
            if (!ctx.charge(1)) break
            when (kind) {
                NEWLINE -> advance()
                EOF -> break
                TITLE, ACC_TITLE, ACC_DESCR -> textStatement()
                STRING -> section()
                else -> {
                    val s = tokStart
                    problem(statementMessage())
                    skip(s)
                }
            }
        }
        if (ctx.rejected) return ctx.result(null)
        return ctx.result(model(reader, section))
    }

    // ---- Statements ----

    private fun header() {
        val s = tokStart
        if (kind != PIE) {
            problem("Expected 'pie', found ${describe()}")
            if (ctx.stopped) return
            skip(s)
            return
        }
        advance()
        if (kind == SHOW_DATA) {
            showData = true
            advance()
        }
        if (kind == NEWLINE) {
            val real = tokStart < ctx.virtualNewline
            val e = tokEnd
            advance()
            addStatement(s, e, StatementKind.HEADER, real)
        } else {
            // A statement on the header's line (`pie title Pets`), or the end.
            addStatement(s, prevEnd, StatementKind.HEADER, kind != EOF)
        }
    }

    /** `title`, `accTitle` or `accDescr`, then a line break. */
    private fun textStatement() {
        val s = tokStart
        val k = kind
        val value = when (k) {
            TITLE -> titleValue(tokStart, tokEnd)
            ACC_TITLE -> MermaidLexing.accTitle(accTitleValue(tokStart, tokEnd))
            else -> MermaidLexing.accDescription(accDescrValue(tokStart, tokEnd))
        }
        advance()
        val what = when (k) {
            TITLE -> "the title"
            ACC_TITLE -> "the accessibility title"
            else -> "the accessibility description"
        }
        if (!lineEnd(s, if (k == TITLE) StatementKind.TITLE else StatementKind.ACCESSIBILITY, what)) return
        // Langium keeps the last value; populateCommonDb sets only a non-empty one.
        val v = if (value.isEmpty()) null else value
        when (k) {
            TITLE -> title = v
            ACC_TITLE -> accTitle = v
            else -> accDescr = v
        }
    }

    /** `"label" : value`, then a line break. */
    private fun section() {
        val s = tokStart
        val label = stringValue(tokStart, tokEnd)
        advance()
        if (kind != COLON) {
            problem("Expected ':' after the label, found ${describe()}")
            skip(s)
            return
        }
        advance()
        if (kind != NUMBER) {
            problem("Expected a number after ':', found ${describe()}")
            skip(s)
            return
        }
        val numberStart = tokStart
        val numberEnd = tokEnd
        val value = text.substring(tokStart, tokEnd).toDouble()
        advance()
        val separator = kind
        val newlineStart = tokStart
        val newlineEnd = tokEnd
        if (separator != NEWLINE && separator != EOF) {
            problem("Expected a line break after the section, found ${describe()}")
            skip(s)
            return
        }
        // PieDB's addSection: a negative value throws, a label it has keeps its first value.
        if (value < 0.0) {
            ctx.problem(
                NEGATIVE_VALUE,
                "\"$label\" has invalid value: ${JsNumber.string(value)}. Negative values are not allowed in pie charts. " +
                    "All slice values must be >= 0.",
                numberStart, numberEnd,
            )
            if (ctx.stopped) return
            skip(s)
            return
        }
        if (!seen.contains(label)) {
            if (ctx.overLimit(labels.size, ctx.limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "slices", s, numberEnd)) return
            seen.add(label)
            labels.add(label)
            values.add(value)
            ranges.add(ctx.range(s, numberEnd))
        }
        if (separator == NEWLINE) {
            advance()
            addStatement(s, newlineEnd, StatementKind.DECLARATION, newlineStart < ctx.virtualNewline)
        } else {
            addStatement(s, prevEnd, StatementKind.DECLARATION, false)
        }
    }

    /**
     * The line break (or the end) after a statement that began at [s]: its span, as [statementKind].
     * False, with the problem reported and the statement skipped, when something else follows.
     */
    private fun lineEnd(s: Int, statementKind: StatementKind, what: String): Boolean {
        if (kind == NEWLINE) {
            val real = tokStart < ctx.virtualNewline
            val e = tokEnd
            advance()
            addStatement(s, e, statementKind, real)
            return true
        }
        if (kind == EOF) {
            addStatement(s, prevEnd, statementKind, false)
            return true
        }
        problem("Expected a line break after $what, found ${describe()}")
        skip(s)
        return false
    }

    private fun statementMessage(): String = when (kind) {
        SHOW_DATA -> "'showData' only belongs right after 'pie'"
        PIE -> "'pie' only belongs at the start"
        else -> "Expected a section such as \"label\" : 1, a title or an accessibility statement, found ${describe()}"
    }

    /** A statement span, held incomplete after a `%%{` that is not a directive yet. */
    private fun addStatement(s: Int, e: Int, statementKind: StatementKind, complete: Boolean) {
        ctx.addStatement(s, e, statementKind, complete && (heldFrom < 0 || e <= heldFrom))
    }

    // ---- Problems ----

    /** The problem at the current token: a lexer error as such, otherwise [message]. */
    private fun problem(message: String) {
        if (kind == ERROR) {
            when (errorWhy) {
                UNCLOSED_DOUBLE -> ctx.problem(DiagnosticCode.UNTERMINATED, "A quoted text is not closed with '\"'", tokStart, tokStart + 1)
                UNCLOSED_SINGLE -> ctx.problem(DiagnosticCode.UNTERMINATED, "A quoted text is not closed with \"'\"", tokStart, tokStart + 1)
                UNCLOSED_DESCRIPTION ->
                    ctx.problem(DiagnosticCode.UNTERMINATED, "An accessibility description is not closed with '}'", tokStart, tokEnd)
                else -> ctx.problem(DiagnosticCode.UNRECOGNIZED_TEXT, "Unrecognized text ${describe()}", tokStart, tokEnd)
            }
            return
        }
        ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, message, tokStart, tokEnd)
    }

    /**
     * Lenient mode's skip over a statement that began at [s] and failed at the current token: through
     * the next line break, recorded as skipped. It is incomplete when the input ended first or an
     * unterminated quote, block or `accDescr` with nothing after it made it fail: more text may mend it.
     */
    private fun skip(s: Int) {
        if (ctx.stopped) return
        var cutShort = false
        while (kind != NEWLINE && kind != EOF) {
            if (kind == ERROR && errorWhy != PLAIN) cutShort = true
            advance()
        }
        if (kind == NEWLINE) {
            val e = tokEnd
            val real = tokStart < ctx.virtualNewline
            advance()
            addStatement(s, e, StatementKind.SKIPPED, real && !cutShort)
        } else {
            addStatement(s, prevEnd, StatementKind.SKIPPED, false)
        }
    }

    private fun describe(): String = when (kind) {
        NEWLINE -> "a line break"
        EOF -> "the end of the input"
        else -> "'" + ctx.quote(text.substring(tokStart, tokEnd)) + "'"
    }

    // ---- Values ----

    /** Langium's STRING conversion: the quotes off, `\b`, `\f`, `\n`, `\r`, `\t`, `\v`, `\0` decoded, any other `\c` as `c`. */
    private fun stringValue(s: Int, e: Int): String {
        val out = StringBuilder(e - s)
        var i = s + 1
        while (i < e - 1) {
            val c = text[i]
            if (c == '\\' && i + 1 < e - 1) {
                i++
                out.append(
                    when (val d = text[i]) {
                        'b' -> '\b'
                        'f' -> '\u000C'
                        'n' -> '\n'
                        'r' -> '\r'
                        't' -> '\t'
                        'v' -> '\u000B'
                        '0' -> '\u0000'
                        else -> d
                    },
                )
            } else {
                out.append(c)
            }
            i++
        }
        return out.toString()
    }

    /** TITLE's value (`title([\t ][^\n\r]*|)`): trimmed, runs of two or more tabs and spaces as one space. */
    private fun titleValue(s: Int, e: Int): String = single(text.substring(s + TITLE_WORD.length, e))

    /** ACC_TITLE's value (`accTitle[\t ]*:([^\n\r]*)`), as [titleValue]. */
    private fun accTitleValue(s: Int, e: Int): String {
        var i = s + ACC_TITLE_WORD.length
        while (text[i] != ':') i++
        return single(text.substring(i + 1, e))
    }

    /** ACC_DESCR's value: a line as [titleValue]; a block with Mermaid's line clean-ups. */
    private fun accDescrValue(s: Int, e: Int): String {
        var i = s + ACC_DESCR_WORD.length
        while (text[i] == ' ' || text[i] == '\t') i++
        if (text[i] == ':') return single(text.substring(i + 1, e))
        while (text[i] != '{') i++
        return block(text.substring(i + 1, e - 1))
    }

    private fun model(reader: ConfigReader?, section: PieConfigSection): PieModel {
        val sections = ArrayList<PieSection>(labels.size)
        for (k in labels.indices) sections.add(PieSection(labels[k], values[k], "node:" + labels[k], ranges[k]))
        val fmTitle = reader?.title
        return PieModel(
            sections, showData, title, accTitle, accDescr, if (fmTitle.isNullOrEmpty()) null else fmTitle,
            section.textPosition ?: PieModel.DEFAULT_TEXT_POSITION, section.donutHole ?: 0.0,
            section.legendPosition ?: PieLegendPosition.RIGHT, section.highlightSlice ?: "",
            reader?.themeVariables() ?: emptyList(),
        )
    }

    // ---- Lexer ----

    /** Reads the next visible token into [kind], [tokStart] and [tokEnd], skipping hidden ones. */
    private fun advance() {
        prevEnd = tokEnd
        while (true) {
            if (pos >= n) {
                kind = EOF
                tokStart = n
                tokEnd = n
                return
            }
            val e = match(pos)
            if (e >= 0) {
                if (matched == HIDDEN) {
                    pos = e
                    continue
                }
                kind = matched
                tokStart = pos
                tokEnd = e
                pos = e
                return
            }
            // A lexer error: skip characters until some rule matches again.
            val s = pos
            errorWhy = failure
            var p = pos + 1
            while (p < n && match(p) < 0) p++
            kind = ERROR
            tokStart = s
            tokEnd = p
            pos = p
            return
        }
    }

    /** What [match] matched: a token kind or [HIDDEN]. */
    private var matched = EOF

    /** Why [match] failed at its position: [PLAIN], or the construct that is not closed. */
    private var failure = PLAIN

    /** The end of the first rule that matches at [p] (its kind in [matched]), or -1. */
    private fun match(p: Int): Int {
        failure = PLAIN
        val c = text[p]
        if (c == ' ' || c == '\t') {
            var e = p + 1
            while (e < n && (text[e] == ' ' || text[e] == '\t')) e++
            matched = HIDDEN
            return e
        }
        if (c == '\n') {
            matched = NEWLINE
            return p + 1
        }
        if (c == 's' && keywordAt(SHOW_DATA_WORD, p)) {
            matched = SHOW_DATA
            return p + SHOW_DATA_WORD.length
        }
        if (c == 'p' && keywordAt(PIE_WORD, p)) {
            matched = PIE
            return p + PIE_WORD.length
        }
        if (c == ':') {
            matched = COLON
            return p + 1
        }
        if (c == '-' || (c in '0'..'9')) {
            val e = numberEnd(p)
            if (e >= 0) {
                matched = NUMBER
                return e
            }
        }
        if (c == 'a') {
            var e = accDescrEnd(p)
            if (e >= 0) {
                matched = ACC_DESCR
                return e
            }
            e = accTitleEnd(p)
            if (e >= 0) {
                matched = ACC_TITLE
                return e
            }
        }
        if (c == 't' && MermaidSource.startsWith(text, TITLE_WORD, p)) {
            matched = TITLE
            return titleEnd(p + TITLE_WORD.length)
        }
        if (c == '"' || c == '\'') {
            val e = stringEnd(p)
            if (e >= 0) {
                matched = STRING
                return e
            }
        }
        if (c == '-') {
            val e = yamlEnd(p)
            if (e >= 0) {
                matched = HIDDEN
                return e
            }
            // An opening `---` line with no closing one yet: a `---` written later would hide what
            // comes after it, as a `}%%` would after a `%%{`.
            if (heldFrom < 0 && p < ctx.virtualNewline && yamlOpenEnd(p) >= 0) heldFrom = p
        }
        if (c == '%' && MermaidSource.startsWith(text, "%%", p)) {
            if (p + 2 < n && text[p + 2] == '{') {
                val e = directiveEnd(p)
                if (e >= 0) {
                    matched = HIDDEN
                    return e
                }
                if (heldFrom < 0 && p < ctx.virtualNewline) heldFrom = p
            }
            matched = HIDDEN
            return lineEndFrom(p + 2)
        }
        if (failure == PLAIN && c == 'a' && MermaidSource.startsWith(text, ACC_DESCR_WORD, p)) {
            // `accDescr` with nothing but white space after it: a `{` may still come.
            if (MermaidLexing.skipSpaces(text, p + ACC_DESCR_WORD.length) >= ctx.virtualNewline) failure = UNCLOSED_DESCRIPTION
        }
        return -1
    }

    /** [word] at [p], then a `%%` or no non-space character (`word(?:(?=%%)|(?!\S))`). */
    private fun keywordAt(word: String, p: Int): Boolean {
        if (!MermaidSource.startsWith(text, word, p)) return false
        val e = p + word.length
        if (e >= n) return true
        if (MermaidSource.startsWith(text, "%%", e)) return true
        return CharClasses.isJsSpace(text[e])
    }

    /**
     * NUMBER_PIE, `-?[0-9]+\.[0-9]+(?!\.)|-?(0|[1-9][0-9]*)(?!\.)`, with the backtracking a regular
     * expression does: a fraction followed by `.` gives up its last digit, so `1.25.` reads `1.2`.
     */
    private fun numberEnd(p: Int): Int {
        val a = if (text[p] == '-') p + 1 else p
        val intEnd = digitsEnd(a)
        if (intEnd == a) return -1
        if (intEnd < n && text[intEnd] == '.') {
            val stop = digitsEnd(intEnd + 1)
            val length = stop - intEnd - 1
            if (length > 0 && !(stop < n && text[stop] == '.')) return stop
            if (length > 1) return stop - 1
        }
        if (text[a] == '0') return if (a + 1 < n && text[a + 1] == '.') -1 else a + 1
        if (!(intEnd < n && text[intEnd] == '.')) return intEnd
        return if (intEnd - 1 > a) intEnd - 1 else -1
    }

    private fun digitsEnd(from: Int): Int {
        var i = from
        while (i < n && text[i] in '0'..'9') i++
        return i
    }

    private fun lineEndFrom(p: Int): Int {
        var i = p
        while (i < n && text[i] != '\n' && text[i] != '\r') i++
        return i
    }

    /** The first `%%` from [p] on its line, or the line's end: where `[^\n\r]*?(?=%%)|[^\n\r]*` stops. */
    private fun valueEnd(p: Int): Int {
        var i = p
        while (i < n && text[i] != '\n' && text[i] != '\r') {
            if (text[i] == '%' && i + 1 < n && text[i + 1] == '%') return i
            i++
        }
        return i
    }

    /** TITLE after its word at [p]: `[\t ]` and the line to a `%%` or its end, or nothing. */
    private fun titleEnd(p: Int): Int {
        if (p < n && (text[p] == ' ' || text[p] == '\t')) return valueEnd(p + 1)
        return p
    }

    /** ACC_TITLE, `accTitle[\t ]*:` and the line to a `%%` or its end. */
    private fun accTitleEnd(p: Int): Int {
        if (!MermaidSource.startsWith(text, ACC_TITLE_WORD, p)) return -1
        var i = p + ACC_TITLE_WORD.length
        while (i < n && (text[i] == ' ' || text[i] == '\t')) i++
        if (i >= n || text[i] != ':') return -1
        return valueEnd(i + 1)
    }

    /** ACC_DESCR: `accDescr[\t ]*:` and the line to a `%%` or its end, or `accDescr\s*{[^}]*}`. */
    private fun accDescrEnd(p: Int): Int {
        if (!MermaidSource.startsWith(text, ACC_DESCR_WORD, p)) return -1
        var i = p + ACC_DESCR_WORD.length
        while (i < n && (text[i] == ' ' || text[i] == '\t')) i++
        if (i < n && text[i] == ':') return valueEnd(i + 1)
        i = MermaidLexing.skipSpaces(text, p + ACC_DESCR_WORD.length)
        if (i >= n || text[i] != '{') return -1
        if (lastBrace <= i) {
            failure = UNCLOSED_DESCRIPTION
            return -1
        }
        return text.indexOf('}', i + 1) + 1
    }

    /** STRING, `"([^"\\]|\\.)*"|'([^'\\]|\\.)*'`: a quote, then other characters or escapes up to the same quote. */
    private fun stringEnd(p: Int): Int {
        val q = text[p]
        val slot = if (q == '"') 0 else 1
        if (p > stringFailFrom[slot] && p < stringFailAt[slot]) {
            failure = if (slot == 0) UNCLOSED_DOUBLE else UNCLOSED_SINGLE
            return -1
        }
        var i = p + 1
        while (i < n) {
            val c = text[i]
            if (c == q) return i + 1
            if (c == '\\') {
                if (i + 1 >= n || CharClasses.isDotLineEnd(text[i + 1])) break
                i += 2
                continue
            }
            i++
        }
        // A later quote inside this stretch was escaped content here, so its search ends the same way.
        stringFailFrom[slot] = p
        stringFailAt[slot] = i
        failure = if (slot == 0) UNCLOSED_DOUBLE else UNCLOSED_SINGLE
        return -1
    }

    /** The hidden YAML rule, `---[\t ]*\r?\n(?:[\S\s]*?\r?\n)?---(?:\r?\n|(?!\S))`. */
    private fun yamlEnd(p: Int): Int {
        val open = yamlOpenEnd(p)
        if (open < 0) return -1
        // The optional group first: the shortest stretch that ends with a line break before `---`.
        if (yamlNoCloseFrom < 0 || open < yamlNoCloseFrom) {
            var c = open
            while (true) {
                c = text.indexOf('\n', c)
                if (c < 0) break
                val lf = if (c > open && text[c - 1] == '\r') c - 1 else c
                if (lf >= open && MermaidSource.startsWith(text, "---", c + 1)) {
                    val e = fenceEnd(c + 4)
                    if (e >= 0) return e
                }
                c++
            }
            yamlNoCloseFrom = open
        }
        if (MermaidSource.startsWith(text, "---", open)) return fenceEnd(open + 3)
        return -1
    }

    /** The YAML rule's opening line, `---[\t ]*\r?\n`, at [p]: where the line after it starts, or -1. */
    private fun yamlOpenEnd(p: Int): Int {
        if (!MermaidSource.startsWith(text, "---", p)) return -1
        var i = p + 3
        while (i < n && (text[i] == ' ' || text[i] == '\t')) i++
        if (i < n && text[i] == '\r') i++
        if (i >= n || text[i] != '\n') return -1
        return i + 1
    }

    /** `(?:\r?\n|(?!\S))` at [p]: past a line break, or [p] before white space or the end; -1 otherwise. */
    private fun fenceEnd(p: Int): Int {
        if (p >= n) return p
        if (text[p] == '\n') return p + 1
        if (text[p] == '\r' && p + 1 < n && text[p + 1] == '\n') return p + 2
        return if (CharClasses.isJsSpace(text[p])) p else -1
    }

    /** The hidden DIRECTIVE rule at a `%%{`: `%%{[\S\s]*?}%%(?:\r?\n|(?!\S))`. */
    private fun directiveEnd(p: Int): Int {
        val from = p + 3
        if (directiveNoCloseFrom >= 0 && from >= directiveNoCloseFrom) return -1
        var r = from
        while (true) {
            r = text.indexOf("}%%", r)
            if (r < 0) break
            val e = fenceEnd(r + 3)
            if (e >= 0) return e
            r++
        }
        directiveNoCloseFrom = from
        return -1
    }

    internal companion object {
        /** `"label" has invalid value: -1. …`: PieDB's addSection throws on a negative value. */
        val NEGATIVE_VALUE: DiagnosticCode = DiagnosticCode.family("MF1501")

        private const val EOF = 0
        private const val NEWLINE = 1
        private const val PIE = 2
        private const val SHOW_DATA = 3
        private const val COLON = 4
        private const val NUMBER = 5
        private const val ACC_DESCR = 6
        private const val ACC_TITLE = 7
        private const val TITLE = 8
        private const val STRING = 9
        private const val ERROR = 10
        private const val HIDDEN = 11

        private const val PLAIN = 0
        private const val UNCLOSED_DOUBLE = 1
        private const val UNCLOSED_SINGLE = 2
        private const val UNCLOSED_DESCRIPTION = 3

        private const val PIE_WORD = "pie"
        private const val SHOW_DATA_WORD = "showData"
        private const val TITLE_WORD = "title"
        private const val ACC_TITLE_WORD = "accTitle"
        private const val ACC_DESCR_WORD = "accDescr"

        /** Langium's single-line clean-up: JavaScript's trim, then `[\t ]{2,}` as one space. */
        fun single(s: String): String = collapse(MermaidLexing.jsTrim(s))

        /** `replace(/[\t ]{2,}/gm, ' ')`. */
        private fun collapse(s: String): String {
            val out = StringBuilder(s.length)
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if ((c == ' ' || c == '\t') && i + 1 < s.length && (s[i + 1] == ' ' || s[i + 1] == '\t')) {
                    while (i < s.length && (s[i] == ' ' || s[i] == '\t')) i++
                    out.append(' ')
                    continue
                }
                out.append(c)
                i++
            }
            return out.toString()
        }

        /**
         * Langium's block clean-up for `accDescr { … }`, four global multi-line replacements as JavaScript
         * runs them: `^\s*` and `\s+$` removed, `[\t ]{2,}` as one space, `[\n\r]{2,}` as one line break.
         */
        fun block(s: String): String {
            // ^\s* at every line start: white space runs that start a line go (blank lines with them).
            val a = StringBuilder(s.length)
            var i = 0
            while (i < s.length) {
                if (i == 0 || CharClasses.isDotLineEnd(s[i - 1])) {
                    var j = i
                    while (j < s.length && CharClasses.isJsSpace(s[j])) j++
                    if (j > i) {
                        i = j
                        continue
                    }
                }
                a.append(s[i])
                i++
            }
            // \s+$: from each white space character, the longest run that ends at a line terminator
            // (not taken) or at the end goes.
            val t = a.toString()
            val b = StringBuilder(t.length)
            i = 0
            while (i < t.length) {
                if (!CharClasses.isJsSpace(t[i])) {
                    b.append(t[i])
                    i++
                    continue
                }
                var e = i
                while (e < t.length && CharClasses.isJsSpace(t[e])) e++
                var q = -1
                if (e == t.length) {
                    q = e
                } else {
                    var k = e - 1
                    while (k > i) {
                        if (CharClasses.isDotLineEnd(t[k])) {
                            q = k
                            break
                        }
                        k--
                    }
                }
                if (q < 0) {
                    b.append(t[i])
                    i++
                } else {
                    i = q
                }
            }
            val c = collapse(b.toString())
            val d = StringBuilder(c.length)
            i = 0
            while (i < c.length) {
                val ch = c[i]
                if ((ch == '\n' || ch == '\r') && i + 1 < c.length && (c[i + 1] == '\n' || c[i + 1] == '\r')) {
                    while (i < c.length && (c[i] == '\n' || c[i] == '\r')) i++
                    d.append('\n')
                    continue
                }
                d.append(ch)
                i++
            }
            return d.toString()
        }

        /**
         * Mermaid's cleanupText: in each `<tag …>` (`<(\w+)([^>]*)>`), `="…"` becomes `='…'`. The
         * length stays the same.
         */
        fun attributeQuotes(s: String): String {
            if (s.indexOf('<') < 0 || s.indexOf("=\"") < 0) return s
            val chars = s.toCharArray()
            var i = 0
            while (i + 1 < chars.size) {
                if (chars[i] != '<' || !CharClasses.isWord(chars[i + 1])) {
                    i++
                    continue
                }
                // The tag runs to the next `>` (a word character is never one); with none, no tag
                // starts here or later.
                val gt = s.indexOf('>', i + 2)
                if (gt < 0) break
                var k = i + 2
                while (k < gt) {
                    if (chars[k] == '=' && chars[k + 1] == '"') {
                        // `="([^"]*)"`: with no closing quote before the `>`, no later `="` has one.
                        val close = s.indexOf('"', k + 2)
                        if (close < 0 || close >= gt) break
                        chars[k + 1] = '\''
                        chars[close] = '\''
                        k = close + 1
                        continue
                    }
                    k++
                }
                i = gt + 1
            }
            return String(chars)
        }
    }
}

/**
 * The `pie:` settings Mermaid's renderer reads (`config.schema.yaml`, PieDiagramConfig):
 * `textPosition` and `donutHole` (numbers, kept as written), `legendPosition` (`top`, `bottom`,
 * `left`, `right`, `center`) and `highlightSlice` (a label). Any other key, and a value of the wrong
 * kind, is an `MF2008` information.
 */
internal class PieConfigSection : ConfigSection() {
    override val key: String get() = "pie"
    override val directiveConfigKey: String get() = "pie"

    var textPosition: Double? = null
    var donutHole: Double? = null
    var legendPosition: PieLegendPosition? = null
    var highlightSlice: String? = null

    override fun clear() {
        textPosition = null
        donutHole = null
        legendPosition = null
        highlightSlice = null
    }

    override fun read(map: ConfigValue, clearOnNull: Boolean, reader: ConfigReader) {
        for (i in map.keys.indices) {
            val key = map.keys[i]
            val v = map.values[i]
            if (v.kind == ConfigValue.NULL) {
                if (!clearOnNull) continue
                when (key) {
                    "textPosition" -> textPosition = null
                    "donutHole" -> donutHole = null
                    "legendPosition" -> legendPosition = null
                    "highlightSlice" -> highlightSlice = null
                }
                continue
            }
            when (key) {
                "textPosition", "donutHole" -> {
                    // The labels' radius is 185 × textPosition; the scene draws a hole only from 0 to 0.9.
                    val d = if (key == "textPosition") {
                        reader.clamped("pie.$key", v, 0.0, 10.0)
                    } else {
                        (if (v.kind == ConfigValue.NUMBER) v.text.toDoubleOrNull() else null)?.takeIf { !it.isNaN() && !it.isInfinite() }
                    }
                    if (d == null) {
                        reader.ignored("pie.$key", map.keyStarts[i], map.keyEnds[i])
                    } else if (key == "textPosition") {
                        textPosition = d
                    } else {
                        donutHole = d
                    }
                }
                "legendPosition" -> {
                    val p = if (v.kind == ConfigValue.STRING) LEGEND_POSITIONS[v.text] else null
                    if (p == null) reader.ignored("pie.$key", map.keyStarts[i], map.keyEnds[i]) else legendPosition = p
                }
                "highlightSlice" -> {
                    if (v.kind == ConfigValue.STRING) highlightSlice = v.text else reader.ignored("pie.$key", map.keyStarts[i], map.keyEnds[i])
                }
                else -> reader.ignored("pie.$key", map.keyStarts[i], map.keyEnds[i])
            }
        }
    }

    private companion object {
        val LEGEND_POSITIONS: Map<String, PieLegendPosition> = mapOf(
            "top" to PieLegendPosition.TOP,
            "bottom" to PieLegendPosition.BOTTOM,
            "left" to PieLegendPosition.LEFT,
            "right" to PieLegendPosition.RIGHT,
            "center" to PieLegendPosition.CENTER,
        )
    }
}
