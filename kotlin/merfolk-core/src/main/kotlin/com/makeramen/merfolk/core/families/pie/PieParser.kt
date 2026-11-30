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
// The common terminals (white space, the line break, ACC_DESCR, ACC_TITLE, TITLE, STRING and the
// hidden rules) are LangiumTerminals'; only NUMBER_PIE is the pie grammar's own. An `accDescr {` with
// no `}` yet does not hold back what follows it here, as it does in packet and architecture.

internal class PieParser(private val ctx: ParseContext) {
    // Mermaid's cleanupText rewrites `="…"` inside HTML tags as `='…'` before anything else; the
    // rewrite keeps every offset, so the lexer reads this copy and ranges stay the text's.
    private val text: String = MermaidLexing.attributeQuotes(ctx.text)
    private val n = text.length
    private val t = LangiumTerminals(text, ctx.virtualNewline, holdAtOpenDescription = false)

    // The current token.
    private var kind = EOF
    private var tokStart = 0
    private var tokEnd = 0

    /** Where the lexer reads the next token. */
    private var pos = 0

    /** End of the token before the current one. */
    private var prevEnd = 0

    /** Why the current error token failed: [LangiumTerminals.PLAIN], or an unterminated construct. */
    private var errorWhy = LangiumTerminals.PLAIN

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
        ctx.holdFrom(t.heldFrom)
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
            TITLE -> t.titleValue(tokStart, tokEnd)
            ACC_TITLE -> t.accTitleValue(tokStart, tokEnd)
            else -> t.accDescrValue(tokStart, tokEnd)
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
        val label = t.stringValue(tokStart, tokEnd)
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
        ctx.addStatement(s, e, statementKind, complete && (t.heldFrom < 0 || e <= t.heldFrom))
    }

    // ---- Problems ----

    /** The problem at the current token: a lexer error as such, otherwise [message]. */
    private fun problem(message: String) {
        if (kind == ERROR) {
            when (errorWhy) {
                LangiumTerminals.UNCLOSED_DOUBLE ->
                    ctx.problem(DiagnosticCode.UNTERMINATED, "A quoted text is not closed with '\"'", tokStart, tokStart + 1)
                LangiumTerminals.UNCLOSED_SINGLE ->
                    ctx.problem(DiagnosticCode.UNTERMINATED, "A quoted text is not closed with \"'\"", tokStart, tokStart + 1)
                LangiumTerminals.UNCLOSED_DESCRIPTION ->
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
            if (kind == ERROR && errorWhy != LangiumTerminals.PLAIN) cutShort = true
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
            val m = match(pos)
            if (m.matched) {
                if (matched == HIDDEN) {
                    pos = m.end
                    continue
                }
                kind = matched
                tokStart = pos
                tokEnd = m.end
                pos = m.end
                return
            }
            // A lexer error: skip characters until some rule matches again.
            val s = pos
            errorWhy = m.failure
            var p = pos + 1
            while (p < n && !match(p).matched) p++
            kind = ERROR
            tokStart = s
            tokEnd = p
            pos = p
            return
        }
    }

    /** What [match] matched: a token kind or [HIDDEN]. */
    private var matched = EOF

    /**
     * The end of the first rule that matches at [p] (its kind in [matched]), or why none does: the
     * reason of the last matcher tried that gave one (LangiumTerminals' rule).
     */
    private fun match(p: Int): TerminalMatch {
        var failed = TerminalMatch.NO_MATCH
        val c = text[p]
        if (c == ' ' || c == '\t') {
            matched = HIDDEN
            return TerminalMatch(t.whitespaceEnd(p))
        }
        if (c == '\n') {
            matched = NEWLINE
            return TerminalMatch(t.newlineEnd(p))
        }
        if (c == 's' && t.keywordAt(SHOW_DATA_WORD, p)) {
            matched = SHOW_DATA
            return TerminalMatch(p + SHOW_DATA_WORD.length)
        }
        if (c == 'p' && t.keywordAt(PIE_WORD, p)) {
            matched = PIE
            return TerminalMatch(p + PIE_WORD.length)
        }
        if (c == ':') {
            matched = COLON
            return TerminalMatch(p + 1)
        }
        if (c == '-' || (c in '0'..'9')) {
            val e = numberEnd(p)
            if (e >= 0) {
                matched = NUMBER
                return TerminalMatch(e)
            }
        }
        if (c == 'a') {
            val d = t.accDescrEnd(p)
            if (d.matched) {
                matched = ACC_DESCR
                return d
            }
            failed = d
            val e = t.accTitleEnd(p)
            if (e >= 0) {
                matched = ACC_TITLE
                return TerminalMatch(e)
            }
        }
        if (c == 't') {
            val e = t.titleEnd(p)
            if (e >= 0) {
                matched = TITLE
                return TerminalMatch(e)
            }
        }
        if (c == '"' || c == '\'') {
            val e = t.stringEnd(p)
            if (e.matched) {
                matched = STRING
                return e
            }
            failed = e
        }
        if (c == '-') {
            val e = t.yamlEnd(p)
            if (e >= 0) {
                matched = HIDDEN
                return TerminalMatch(e)
            }
        }
        if (c == '%') {
            val e = t.commentEnd(p)
            if (e >= 0) {
                matched = HIDDEN
                return TerminalMatch(e)
            }
        }
        return failed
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

        private const val PIE_WORD = "pie"
        private const val SHOW_DATA_WORD = "showData"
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
