package com.makeramen.merfolk.core

// The radar chart lexer and parser: internal. Port changes line by line to RadarParser.swift.
//
// Mermaid 12.2.0 parses radar charts with a Langium grammar (packages/parser/src/language/radar/
// radar.langium and common/common.langium) and fills its database from the tree (diagrams/radar/
// parser.ts and db.ts), MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md.
// Mermaid rejects the source on any lexer or parser error and on what its database throws, so strict
// mode stops at the first problem.
//
// The lexer is Chevrotain's as Langium builds it, in the token order Mermaid's generated lexer has: at
// each position the first token type that matches wins. The keywords first, longest first
// (`radar-beta:`, `radar-beta` followed by white space, `%%` or the end, `showLegend`, `graticule`,
// `curve`, `ticks`, `axis`, `max`, `min`, then `:`, `,`, `[`, `]`, `{`, `}`), each word giving way to a
// longer ID (`maxi` is a name); then GRATICULE (`circle`, `polygon`) and BOOLEAN (`true`, `false`),
// which do not give way (`circles` is `circle` and `s`); ACC_DESCR, ACC_TITLE and TITLE, each with the
// spaces and tabs before it (`axis title` is `axis` and a title); NUMBER
// (`[0-9]+\.[0-9]+(?!\.)|0|[1-9][0-9]*(?!\.)`, with a regular expression's backtracking: `01` is `0`
// and `1`); STRING; ID (`[\w]([-\w]*\w)?`); the line break; and the hidden white space, YAML,
// directive and comment rules. Where none matches, characters are skipped until one does: a lexer error.
// After obsidianmd/pele@3a2f075's radar parser (src/diagrams/radar/parser.ts, MIT, Copyright (c) 2026
// kepano), which merfolk's differs from where Mermaid 12.2.0's generated lexer does (GRATICULE and
// BOOLEAN never give way to a name).
//
// The grammar: line breaks, the header (`radar-beta`, `radar-beta:` or `radar-beta :`), then any number
// of line breaks, `title`, `accTitle` and `accDescr` statements (each followed by line breaks or the
// end), `axis a["A"], b`, `curve c["C"]{1, 2}` or `curve c{a: 1, b 2}` (one kind of entry in a curve;
// line breaks after `{`, after each `,` and before `}`), and options (`showLegend true, ticks 5,
// max 10, min 0, graticule polygon`), none needing a separator from the next. The database then reads
// every axis, then every curve (one written with axis names takes, for each axis in order, the first
// entry naming it: `Missing entry for axis X` when there is none, `Axes must be populated before curves
// for reference entries` when there are no axes), then the options, the last of each kind winning
// (`ticks` at most 32).

internal class RadarParser(private val ctx: ParseContext) {
    // Mermaid's cleanupText (attribute quotes) keeps every offset; encodeEntities' placeholders are mapped back.
    private val enc = ClassEntityText(MermaidLexing.attributeQuotes(ctx.text))
    private val text: String = enc.text
    private val n = text.length

    // The current token.
    private var kind = EOF
    private var tokStart = 0
    private var tokEnd = 0
    private var pos = 0
    private var prevEnd = 0
    private var errorWhy = PLAIN

    // Failed look-ahead searches: from these positions on, the search cannot succeed.
    private var stringFailFrom = intArrayOf(-1, -1)
    private var stringFailAt = intArrayOf(-1, -1)
    private val lastBrace: Int = text.lastIndexOf('}')
    private var yamlNoCloseFrom = -1
    private var directiveNoCloseFrom = -1

    /** Where a `%%{` that is not (yet) a directive, or an opening `---` line with no closing one, starts, or -1. */
    private var heldFrom = -1

    /** Where the last line break of the source itself (not the virtual one) is, or -1. */
    private val lastSourceNewline: Int

    // The tree, as Langium builds it.
    private var title: String? = null
    private var accTitle: String? = null
    private var accDescr: String? = null
    private val axisNames = ArrayList<String>()
    private val axisLabels = ArrayList<String?>()
    private val axisRanges = ArrayList<SourceRange>()
    private val curveNames = ArrayList<String>()
    private val curveLabels = ArrayList<String?>()
    private val curveEntries = ArrayList<List<Double>>()
    private val curveAxes = ArrayList<List<String>?>()
    private val curveRanges = ArrayList<SourceRange>()
    private val curveStarts = ArrayList<Int>()
    private val curveEnds = ArrayList<Int>()

    /** Set by [label] when it reported a problem. */
    private var labelFailed = false
    private var showLegend: Boolean? = null
    private var ticks: Double? = null
    private var maxOption: Double? = null
    private var minOption: Double? = null
    private var graticule: RadarGraticule? = null
    private var hasOptions = false

    init {
        var k = ctx.virtualNewline - 1
        while (k >= 0 && ctx.text[k] != '\n') k--
        lastSourceNewline = k
    }

    fun parse(): ParseResult {
        val section = RadarConfigSection()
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
                AXIS -> axisStatement()
                CURVE -> curveStatement()
                SHOW_LEGEND, TICKS, MAX, MIN, GRATICULE_KEY -> optionStatement()
                else -> {
                    val s = tokStart
                    problem(statementMessage())
                    skip(s)
                }
            }
        }
        ctx.holdFrom(heldFrom)
        if (ctx.rejected) return ctx.result(null)
        val curves = curves() ?: return ctx.result(null)
        if (ctx.rejected) return ctx.result(null)
        val axes = ArrayList<RadarAxis>(axisNames.size)
        for (k in axisNames.indices) axes.add(RadarAxis("axis:$k", axisNames[k], axisLabels[k] ?: axisNames[k], axisRanges[k]))
        val fmTitle = reader?.title
        var t = ticks ?: 5.0
        if (t > MAX_TICKS) t = MAX_TICKS
        return ctx.result(
            RadarModel(
                title, axes, curves, showLegend ?: true, t, maxOption, minOption ?: 0.0, graticule ?: RadarGraticule.CIRCLE, accTitle, accDescr,
                if (fmTitle.isNullOrEmpty()) null else fmTitle, section.settings(), reader?.themeVariables() ?: emptyList(), hasOptions,
            ),
        )
    }

    /**
     * The database's setCurves: each curve's entries, in the axes' order for entries written with axis
     * names. Null, after the problem, where Mermaid throws (strict mode); lenient mode leaves such a
     * curve out.
     */
    private fun curves(): List<RadarCurve>? {
        val out = ArrayList<RadarCurve>(curveNames.size)
        for (k in curveNames.indices) {
            val named = curveAxes[k]
            val values = curveEntries[k]
            var entries: List<Double> = values
            if (named != null) {
                val s = curveStarts[k]
                val e = curveEnds[k]
                if (axisNames.isEmpty()) {
                    ctx.problem(NO_AXES, "Axes must be populated before curves for reference entries", s, e)
                    if (ctx.stopped) return null
                    continue
                }
                val ordered = ArrayList<Double>(axisNames.size)
                var missing: String? = null
                for (a in axisNames.indices) {
                    val at = named.indexOf(axisNames[a])
                    if (at < 0) {
                        missing = axisLabels[a] ?: axisNames[a]
                        break
                    }
                    ordered.add(values[at])
                }
                if (missing != null) {
                    ctx.problem(MISSING_ENTRY, "Missing entry for axis $missing", s, e)
                    if (ctx.stopped) return null
                    continue
                }
                entries = ordered
            }
            out.add(RadarCurve("curve:$k", curveNames[k], curveLabels[k] ?: curveNames[k], entries, curveRanges[k]))
        }
        return out
    }

    // ---- Statements ----

    private fun header() {
        val s = tokStart
        if (kind == RADAR_COLON) {
            advance()
        } else if (kind == RADAR) {
            advance()
            if (kind == COLON) advance()
        } else {
            problem("Expected 'radar-beta', found ${describe()}")
            if (ctx.stopped) return
            skip(s)
            return
        }
        addStatement(s, prevEnd, StatementKind.HEADER)
    }

    /** `title`, `accTitle` or `accDescr`, then line breaks or the end. */
    private fun textStatement() {
        val s = tokStart
        val k = kind
        val value = when (k) {
            TITLE -> titleValue(tokStart, tokEnd)
            ACC_TITLE -> MermaidLexing.accTitle(accTitleValue(tokStart, tokEnd))
            else -> MermaidLexing.accDescription(accDescrValue(tokStart, tokEnd))
        }
        advance()
        if (kind != NEWLINE && kind != EOF) {
            val what = when (k) {
                TITLE -> "the title"
                ACC_TITLE -> "the accessibility title"
                else -> "the accessibility description"
            }
            problem("Expected a line break after $what, found ${describe()}")
            skip(s)
            return
        }
        addStatement(s, prevEnd, if (k == TITLE) StatementKind.TITLE else StatementKind.ACCESSIBILITY)
        // Langium keeps the last value; populateCommonDb sets only a non-empty one.
        val v = if (value.isEmpty()) null else value
        when (k) {
            TITLE -> title = v
            ACC_TITLE -> accTitle = v
            else -> accDescr = v
        }
    }

    /** `axis` Axis (`,` Axis)*: Axis is `name ["label"]?`. */
    private fun axisStatement() {
        val s = tokStart
        advance()
        val names = ArrayList<String>()
        val labels = ArrayList<String?>()
        val starts = ArrayList<Int>()
        val ends = ArrayList<Int>()
        while (true) {
            if (kind != ID) {
                problem("Expected an axis name, found ${describe()}")
                skip(s)
                return
            }
            starts.add(tokStart)
            names.add(decoded(tokStart, tokEnd))
            advance()
            val label = label()
            if (labelFailed) {
                skip(s)
                return
            }
            labels.add(label)
            ends.add(prevEnd)
            if (kind != COMMA) break
            advance()
        }
        if (ctx.overLimit(axisNames.size + names.size - 1, ctx.limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "axes", s, prevEnd)) return
        for (k in names.indices) {
            axisNames.add(names[k])
            axisLabels.add(labels[k])
            axisRanges.add(ctx.range(enc.start(starts[k]), enc.end(starts[k], ends[k])))
        }
        addStatement(s, prevEnd, StatementKind.DECLARATION)
    }

    /** `curve` Curve (`,` Curve)*: Curve is `name ["label"]? { entries }`. */
    private fun curveStatement() {
        val s = tokStart
        advance()
        val names = ArrayList<String>()
        val labels = ArrayList<String?>()
        val entryLists = ArrayList<List<Double>>()
        val axisLists = ArrayList<List<String>?>()
        val starts = ArrayList<Int>()
        val ends = ArrayList<Int>()
        while (true) {
            if (kind != ID) {
                problem("Expected a curve name, found ${describe()}")
                skip(s)
                return
            }
            starts.add(tokStart)
            names.add(decoded(tokStart, tokEnd))
            advance()
            val label = label()
            if (labelFailed) {
                skip(s)
                return
            }
            labels.add(label)
            if (kind != LBRACE) {
                problem("Expected '{' and the curve's values, found ${describe()}")
                skip(s)
                return
            }
            advance()
            while (kind == NEWLINE) advance()
            val values = ArrayList<Double>()
            var axes: ArrayList<String>? = null
            if (kind == ID) axes = ArrayList()
            while (true) {
                if (axes != null) {
                    if (kind != ID) {
                        problem("Expected an axis name, found ${describe()}")
                        skip(s)
                        return
                    }
                    axes.add(decoded(tokStart, tokEnd))
                    advance()
                    if (kind == COLON) advance()
                }
                if (kind != NUMBER) {
                    problem(if (axes == null && values.isEmpty()) "Expected a number or an axis name, found ${describe()}" else "Expected a number, found ${describe()}")
                    skip(s)
                    return
                }
                values.add(JsNumber.parse(text.substring(tokStart, tokEnd)))
                advance()
                if (kind != COMMA) break
                advance()
                while (kind == NEWLINE) advance()
            }
            while (kind == NEWLINE) advance()
            if (kind != RBRACE) {
                problem("Expected ',' or '}' after a value, found ${describe()}")
                skip(s)
                return
            }
            advance()
            entryLists.add(values)
            axisLists.add(axes)
            ends.add(prevEnd)
            if (kind != COMMA) break
            advance()
        }
        if (ctx.overLimit(curveNames.size + names.size - 1, ctx.limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "curves", s, prevEnd)) return
        for (k in names.indices) {
            curveNames.add(names[k])
            curveLabels.add(labels[k])
            curveEntries.add(entryLists[k])
            curveAxes.add(axisLists[k])
            curveStarts.add(enc.start(starts[k]))
            curveEnds.add(enc.end(starts[k], ends[k]))
            curveRanges.add(ctx.range(enc.start(starts[k]), enc.end(starts[k], ends[k])))
        }
        addStatement(s, prevEnd, StatementKind.DECLARATION)
    }

    /** Option (`,` Option)*. */
    private fun optionStatement() {
        val s = tokStart
        var legend: Boolean? = null
        var tickCount: Double? = null
        var maxValue: Double? = null
        var minValue: Double? = null
        var rings: RadarGraticule? = null
        while (true) {
            val k = kind
            if (k != SHOW_LEGEND && k != TICKS && k != MAX && k != MIN && k != GRATICULE_KEY) {
                problem("Expected an option (showLegend, ticks, max, min or graticule), found ${describe()}")
                skip(s)
                return
            }
            advance()
            when (k) {
                SHOW_LEGEND -> {
                    if (kind != BOOLEAN) {
                        problem("Expected true or false after 'showLegend', found ${describe()}")
                        skip(s)
                        return
                    }
                    legend = text.substring(tokStart, tokEnd) == "true"
                }
                GRATICULE_KEY -> {
                    if (kind != GRATICULE) {
                        problem("Expected circle or polygon after 'graticule', found ${describe()}")
                        skip(s)
                        return
                    }
                    rings = if (text.substring(tokStart, tokEnd) == "polygon") RadarGraticule.POLYGON else RadarGraticule.CIRCLE
                }
                else -> {
                    if (kind != NUMBER) {
                        problem("Expected a number after '${if (k == TICKS) "ticks" else if (k == MAX) "max" else "min"}', found ${describe()}")
                        skip(s)
                        return
                    }
                    val v = JsNumber.parse(text.substring(tokStart, tokEnd))
                    when (k) {
                        TICKS -> tickCount = v
                        MAX -> maxValue = v
                        else -> minValue = v
                    }
                }
            }
            advance()
            if (kind != COMMA) break
            advance()
        }
        if (legend != null) showLegend = legend
        if (tickCount != null) ticks = tickCount
        if (maxValue != null) maxOption = maxValue
        if (minValue != null) minOption = minValue
        if (rings != null) graticule = rings
        hasOptions = true
        addStatement(s, prevEnd, StatementKind.SETTING)
    }

    /** `[ "label" ]` if there: its text, null when there is none or after a problem ([labelFailed]). */
    private fun label(): String? {
        labelFailed = false
        if (kind != LBRACKET) return null
        advance()
        if (kind != STRING) {
            problem("Expected a quoted label after '[', found ${describe()}")
            labelFailed = true
            return null
        }
        val value = ClassEntityText.decode(stringValue(tokStart, tokEnd))
        advance()
        if (kind != RBRACKET) {
            problem("Expected ']' after the label, found ${describe()}")
            labelFailed = true
            return null
        }
        advance()
        return value
    }

    private fun decoded(s: Int, e: Int): String = ClassEntityText.decode(text.substring(s, e))

    private fun statementMessage(): String = when (kind) {
        RADAR, RADAR_COLON -> "'radar-beta' only belongs at the start"
        else -> "Expected an axis, a curve, an option, a title or an accessibility statement, found ${describe()}"
    }

    /**
     * A statement span from [s] to [e] in the encoded text, through the line break after it when one
     * follows. It is complete once a line break of the source comes after it (the text before can no
     * longer change), and not after a `%%{` or `---` that later text may close.
     */
    private fun addStatement(s: Int, e: Int, statementKind: StatementKind, cutShort: Boolean = false) {
        val os = enc.start(s)
        var oe = if (e > s) enc.end(s, e) else os
        if (kind == NEWLINE) oe = enc.end(tokStart, tokEnd)
        oe = minOf(maxOf(os, oe), ctx.virtualNewline)
        val complete = !cutShort && oe <= lastSourceNewline + 1 && lastSourceNewline >= os && (heldFrom < 0 || oe <= enc.start(heldFrom))
        ctx.addStatement(os, maxOf(os, oe), statementKind, complete)
    }

    // ---- Problems ----

    private fun problem(message: String) {
        val s = enc.start(tokStart)
        val e = maxOf(s, minOf(enc.end(tokStart, tokEnd), ctx.virtualNewline))
        if (kind == ERROR) {
            when (errorWhy) {
                UNCLOSED_DOUBLE -> ctx.problem(DiagnosticCode.UNTERMINATED, "A quoted text is not closed with '\"'", s, s + 1)
                UNCLOSED_SINGLE -> ctx.problem(DiagnosticCode.UNTERMINATED, "A quoted text is not closed with \"'\"", s, s + 1)
                UNCLOSED_DESCRIPTION -> ctx.problem(DiagnosticCode.UNTERMINATED, "An accessibility description is not closed with '}'", s, e)
                else -> ctx.problem(DiagnosticCode.UNRECOGNIZED_TEXT, "Unrecognized text ${describe()}", s, e)
            }
            return
        }
        if (kind == EOF) {
            ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, message, ctx.virtualNewline, ctx.virtualNewline)
            return
        }
        ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, message, s, e)
    }

    /** Lenient mode's skip over a statement that began at [s] and failed at the current token: through the next line break. */
    private fun skip(s: Int) {
        if (ctx.stopped) return
        // A statement the end of the input cut short (an open brace, a comma at the end) may still be mended.
        val cutShort = kind == EOF || (kind == ERROR && errorWhy != PLAIN)
        while (kind != NEWLINE && kind != EOF) advance()
        addStatement(s, prevEnd, StatementKind.SKIPPED, cutShort)
        if (kind == NEWLINE) advance()
    }

    private fun describe(): String = when (kind) {
        NEWLINE -> "a line break"
        EOF -> "the end of the input"
        else -> "'" + ctx.quote(ClassEntityText.decode(text.substring(tokStart, tokEnd)).trimStart(' ', '\t')) + "'"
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

    /** The token's text after its leading spaces and tabs and [word]. */
    private fun after(s: Int, word: String): Int {
        var i = s
        while (text[i] == ' ' || text[i] == '\t') i++
        return i + word.length
    }

    /** TITLE's value (`title([\t ][^\n\r]*|)`): trimmed, runs of two or more tabs and spaces as one space. */
    private fun titleValue(s: Int, e: Int): String = ClassEntityText.decode(LangiumTerminals.single(text.substring(after(s, TITLE_WORD), e)))

    /** ACC_TITLE's value (`accTitle[\t ]*:([^\n\r]*)`), as [titleValue]. */
    private fun accTitleValue(s: Int, e: Int): String {
        var i = after(s, ACC_TITLE_WORD)
        while (text[i] != ':') i++
        return ClassEntityText.decode(LangiumTerminals.single(text.substring(i + 1, e)))
    }

    /** ACC_DESCR's value: a line as [titleValue]; a block with Langium's line clean-ups. */
    private fun accDescrValue(s: Int, e: Int): String {
        var i = after(s, ACC_DESCR_WORD)
        while (text[i] == ' ' || text[i] == '\t') i++
        if (text[i] == ':') return ClassEntityText.decode(LangiumTerminals.single(text.substring(i + 1, e)))
        while (text[i] != '{') i++
        return ClassEntityText.decode(LangiumTerminals.block(text.substring(i + 1, e - 1)))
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

    /** The end of the first token type that matches at [p] (its kind in [matched]), or -1. */
    private fun match(p: Int): Int {
        failure = PLAIN
        val c = text[p]
        if (c == 'r' && MermaidSource.startsWith(text, "radar-beta:", p)) {
            matched = RADAR_COLON
            return p + 11
        }
        if (c == 'r' && MermaidSource.startsWith(text, "radar-beta", p)) {
            val e = p + 10
            if (e >= n || MermaidSource.startsWith(text, "%%", e) || CharClasses.isJsSpace(text[e])) {
                if (idEnd(p) <= e) {
                    matched = RADAR
                    return e
                }
            }
        }
        for (k in KEYWORDS.indices) {
            val w = KEYWORDS[k]
            if (c == w[0] && MermaidSource.startsWith(text, w, p)) {
                val e = p + w.length
                val alt = idEnd(p)
                if (alt > e) {
                    matched = ID
                    return alt
                }
                matched = KEYWORD_KINDS[k]
                return e
            }
        }
        when (c) {
            ':' -> return single(COLON, p)
            ',' -> return single(COMMA, p)
            '[' -> return single(LBRACKET, p)
            ']' -> return single(RBRACKET, p)
            '{' -> return single(LBRACE, p)
            '}' -> return single(RBRACE, p)
        }
        if (MermaidSource.startsWith(text, "circle", p)) {
            matched = GRATICULE
            return p + 6
        }
        if (MermaidSource.startsWith(text, "polygon", p)) {
            matched = GRATICULE
            return p + 7
        }
        if (MermaidSource.startsWith(text, "true", p)) {
            matched = BOOLEAN
            return p + 4
        }
        if (MermaidSource.startsWith(text, "false", p)) {
            matched = BOOLEAN
            return p + 5
        }
        if (c == 'a' || c == 't' || c == ' ' || c == '\t') {
            var w = p
            while (w < n && (text[w] == ' ' || text[w] == '\t')) w++
            var e = accDescrEnd(w)
            if (e >= 0) {
                matched = ACC_DESCR
                return e
            }
            e = accTitleEnd(w)
            if (e >= 0) {
                matched = ACC_TITLE
                return e
            }
            if (MermaidSource.startsWith(text, TITLE_WORD, w)) {
                matched = TITLE
                return titleEnd(w + TITLE_WORD.length)
            }
        }
        if (CharClasses.isDigit(c)) {
            val e = numberEnd(p)
            if (e >= 0) {
                matched = NUMBER
                return e
            }
        }
        if (c == '"' || c == '\'') {
            val e = stringEnd(p)
            if (e >= 0) {
                matched = STRING
                return e
            }
        }
        if (CharClasses.isWord(c)) {
            matched = ID
            return idEnd(p)
        }
        if (c == '\n') {
            matched = NEWLINE
            return p + 1
        }
        if (c == '\r' && p + 1 < n && text[p + 1] == '\n') {
            matched = NEWLINE
            return p + 2
        }
        if (c == ' ' || c == '\t') {
            var e = p + 1
            while (e < n && (text[e] == ' ' || text[e] == '\t')) e++
            matched = HIDDEN
            return e
        }
        if (c == '-') {
            val e = yamlEnd(p)
            if (e >= 0) {
                matched = HIDDEN
                return e
            }
            if (heldFrom < 0 && enc.start(p) < ctx.virtualNewline && yamlOpenEnd(p) >= 0) heldFrom = p
        }
        if (c == '%' && MermaidSource.startsWith(text, "%%", p)) {
            if (p + 2 < n && text[p + 2] == '{') {
                val e = directiveEnd(p)
                if (e >= 0) {
                    matched = HIDDEN
                    return e
                }
                if (heldFrom < 0 && enc.start(p) < ctx.virtualNewline) heldFrom = p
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

    private fun single(k: Int, p: Int): Int {
        matched = k
        return p + 1
    }

    /** ID, `[\w]([-\w]*\w)?`, at [p]: its end (a run of word characters and dashes, back to its last word character), or -1. */
    private fun idEnd(p: Int): Int {
        if (p >= n || !CharClasses.isWord(text[p])) return -1
        var q = p + 1
        var last = p
        while (q < n && (CharClasses.isWord(text[q]) || text[q] == '-')) {
            if (text[q] != '-') last = q
            q++
        }
        return last + 1
    }

    /**
     * NUMBER, `[0-9]+\.[0-9]+(?!\.)|0|[1-9][0-9]*(?!\.)`, with a regular expression's backtracking: a
     * fraction followed by `.` gives up its last digit, `0` never looks past itself, and `12.` is `1`.
     */
    private fun numberEnd(p: Int): Int {
        val intEnd = digitsEnd(p)
        if (intEnd == p) return -1
        if (intEnd < n && text[intEnd] == '.') {
            val stop = digitsEnd(intEnd + 1)
            val length = stop - intEnd - 1
            if (length > 0 && !(stop < n && text[stop] == '.')) return stop
            if (length > 1) return stop - 1
        }
        if (text[p] == '0') return p + 1
        if (!(intEnd < n && text[intEnd] == '.')) return intEnd
        return if (intEnd - 1 > p) intEnd - 1 else -1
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

    /** ACC_TITLE at [p] (after the spaces before it), `accTitle[\t ]*:` and the line to a `%%` or its end. */
    private fun accTitleEnd(p: Int): Int {
        if (!MermaidSource.startsWith(text, ACC_TITLE_WORD, p)) return -1
        var i = p + ACC_TITLE_WORD.length
        while (i < n && (text[i] == ' ' || text[i] == '\t')) i++
        if (i >= n || text[i] != ':') return -1
        return valueEnd(i + 1)
    }

    /** ACC_DESCR at [p]: `accDescr[\t ]*:` and the line to a `%%` or its end, or `accDescr\s*{[^}]*}`. */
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

    /** STRING, `"([^"\\]|\\.)*"|'([^'\\]|\\.)*'`. */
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
        stringFailFrom[slot] = p
        stringFailAt[slot] = i
        failure = if (slot == 0) UNCLOSED_DOUBLE else UNCLOSED_SINGLE
        return -1
    }

    /** The hidden YAML rule, `---[\t ]*\r?\n(?:[\S\s]*?\r?\n)?---(?:\r?\n|(?!\S))`. */
    private fun yamlEnd(p: Int): Int {
        val open = yamlOpenEnd(p)
        if (open < 0) return -1
        if (yamlNoCloseFrom < 0 || open < yamlNoCloseFrom) {
            var c = open
            while (true) {
                c = text.indexOf('\n', c)
                if (c < 0) break
                if (MermaidSource.startsWith(text, "---", c + 1)) {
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

    private fun yamlOpenEnd(p: Int): Int {
        if (!MermaidSource.startsWith(text, "---", p)) return -1
        var i = p + 3
        while (i < n && (text[i] == ' ' || text[i] == '\t')) i++
        if (i < n && text[i] == '\r') i++
        if (i >= n || text[i] != '\n') return -1
        return i + 1
    }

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
        /** `Missing entry for axis X`: a curve written with axis names lacks one. */
        val MISSING_ENTRY: DiagnosticCode = DiagnosticCode.family("MF1661")

        /** `Axes must be populated before curves for reference entries`: a curve names axes and there are none. */
        val NO_AXES: DiagnosticCode = DiagnosticCode.family("MF1662")

        private const val MAX_TICKS = 32.0

        private const val EOF = 0
        private const val NEWLINE = 1
        private const val RADAR_COLON = 2
        private const val RADAR = 3
        private const val SHOW_LEGEND = 4
        private const val GRATICULE_KEY = 5
        private const val CURVE = 6
        private const val TICKS = 7
        private const val AXIS = 8
        private const val MAX = 9
        private const val MIN = 10
        private const val COLON = 11
        private const val COMMA = 12
        private const val LBRACKET = 13
        private const val RBRACKET = 14
        private const val LBRACE = 15
        private const val RBRACE = 16
        private const val GRATICULE = 17
        private const val BOOLEAN = 18
        private const val ACC_DESCR = 19
        private const val ACC_TITLE = 20
        private const val TITLE = 21
        private const val NUMBER = 22
        private const val STRING = 23
        private const val ID = 24
        private const val ERROR = 25
        private const val HIDDEN = 26

        private const val PLAIN = 0
        private const val UNCLOSED_DOUBLE = 1
        private const val UNCLOSED_SINGLE = 2
        private const val UNCLOSED_DESCRIPTION = 3

        private val KEYWORDS = arrayOf("showLegend", "graticule", "curve", "ticks", "axis", "max", "min")
        private val KEYWORD_KINDS = intArrayOf(SHOW_LEGEND, GRATICULE_KEY, CURVE, TICKS, AXIS, MAX, MIN)

        private const val TITLE_WORD = "title"
        private const val ACC_TITLE_WORD = "accTitle"
        private const val ACC_DESCR_WORD = "accDescr"
    }
}

/**
 * The `radar:` settings Mermaid's renderer reads (`config.schema.yaml`, RadarDiagramConfig): numbers.
 * A value of the wrong kind and any other key (`useMaxWidth` among them: the views fit anyway) is an
 * `MF2008` information.
 */
internal class RadarConfigSection : ConfigSection() {
    override val key: String get() = "radar"
    override val directiveConfigKey: String get() = "radar"

    private val numbers = HashMap<String, Double>() // lookup only, never iterated

    override fun clear() {
        numbers.clear()
    }

    override fun read(map: ConfigValue, clearOnNull: Boolean, reader: ConfigReader) {
        for (i in map.keys.indices) {
            val key = map.keys[i]
            val v = map.values[i]
            if (v.kind == ConfigValue.NULL) {
                if (clearOnNull) numbers.remove(key)
                continue
            }
            if (key !in KEYS) {
                reader.ignored("radar.$key", map.keyStarts[i], map.keyEnds[i])
                continue
            }
            val range = RANGES.getValue(key)
            val d = reader.clamped("radar.$key", v, range[0], range[1])
            if (d == null) reader.ignored("radar.$key", map.keyStarts[i], map.keyEnds[i]) else numbers[key] = d
        }
    }

    fun settings(): RadarSettings = RadarSettings(
        numbers["width"], numbers["height"], numbers["marginTop"], numbers["marginRight"], numbers["marginBottom"], numbers["marginLeft"],
        numbers["axisScaleFactor"], numbers["axisLabelFactor"], numbers["curveTension"],
    )

    private companion object {
        val KEYS = setOf("width", "height", "marginTop", "marginRight", "marginBottom", "marginLeft", "axisScaleFactor", "axisLabelFactor", "curveTension")

        /** The range each number is taken in: the factors scale the radius, the tension bends the curves. */
        val RANGES: Map<String, DoubleArray> = mapOf(
            "width" to doubleArrayOf(1.0, ConfigLimits.MAX_EXTENT),
            "height" to doubleArrayOf(1.0, ConfigLimits.MAX_EXTENT),
            "marginTop" to doubleArrayOf(0.0, ConfigLimits.MAX_GAP),
            "marginRight" to doubleArrayOf(0.0, ConfigLimits.MAX_GAP),
            "marginBottom" to doubleArrayOf(0.0, ConfigLimits.MAX_GAP),
            "marginLeft" to doubleArrayOf(0.0, ConfigLimits.MAX_GAP),
            "axisScaleFactor" to doubleArrayOf(0.0, 10.0),
            "axisLabelFactor" to doubleArrayOf(0.0, 10.0),
            "curveTension" to doubleArrayOf(0.0, 1.0),
        )
    }
}
