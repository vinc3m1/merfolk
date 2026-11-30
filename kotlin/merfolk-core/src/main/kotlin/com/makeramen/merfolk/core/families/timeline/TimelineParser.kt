package com.makeramen.merfolk.core

// The timeline lexer and parser: internal. Port changes line by line to TimelineParser.swift.
//
// After Mermaid 12.2.0's timeline.jison (diagrams/timeline/parser/) and timelineDb.js, and
// obsidianmd/pele@3a2f075 (1.13.0), src/diagrams/timeline/lexer.ts and parser.ts. Mermaid: MIT
// License, Copyright (c) 2014 - 2022 Knut Sveidqvist; Pele: MIT License, Copyright (c) 2026 kepano;
// the full notices are in THIRD_PARTY_NOTICES.md. merfolk's changes: merfolk's diagnostics, statement
// spans, limits and lenient mode, and Mermaid's own reading where Pele's differs (a bare `title`).
//
// The lexer tries Mermaid's rules in their order at each position (Jison takes the first that
// matches), case-insensitive, on the text as Mermaid's encodeEntities leaves it (`#amp;` is then
// `ﬂ°amp¶ß`, so it is text and not a `#` comment). Quirks kept, because Mermaid's database has them:
// - Statements need no separator, and white space (line breaks too) between them is skipped: a
//   `title`, `section` or event may take the next line when its own line ends after the keyword or
//   `:` (their rules start with `\s`).
// - A `%` not followed by `{` starts a comment to the end of the line wherever a token starts (the
//   grammar's `\%%` compiles to a single `%`), and so do `#` and a character then `%%`.
// - A time period runs to the next `:`, `#` or line break and keeps its white space before a `:`;
//   an event (`: text`) runs to the line break or to a `:` followed by white space.
// - An event before any time period is a TypeError in Mermaid's database.

/** The timeline's tokens, as Mermaid's lexer names them. */
internal object TimelineTok {
    const val NEWLINE = 0
    const val TIMELINE = 1
    const val TIMELINE_LR = 2
    const val TIMELINE_TD = 3
    const val TITLE = 4
    const val ACC_TITLE = 5
    const val ACC_TITLE_VALUE = 6
    const val ACC_DESCR = 7
    const val ACC_DESCR_VALUE = 8
    const val ACC_DESCR_MULTILINE_VALUE = 9
    const val SECTION = 10
    const val EVENT = 11
    const val PERIOD = 12
    const val EOF = 13
    const val INVALID = 14

    /** Past the last token: Jison's end of input (after `EOF`, or right after an empty value at the end). */
    const val END = 15
}

/**
 * The tokens of one source, ending with [TimelineTok.END]. [endState] is the lexer's state when the
 * input ran out: [TimelineLexer.INITIAL] (EOF comes before the END) unless it ran out in an
 * accessibility value or description, whose value at the end is then the last token before the END.
 */
internal class TimelineTokens(val types: IntArray, val starts: IntArray, val ends: IntArray, val size: Int, val endState: Int)

/** Lexes [text], the encoded text ([ClassEntityText.text]). Offsets are into [text]. */
internal class TimelineLexer(private val text: String) {
    private val n = text.length
    private var types = IntArray(64)
    private var starts = IntArray(64)
    private var ends = IntArray(64)
    private var size = 0

    // Jison's state when the input ran out: the accessibility states are the only ones it can end in.
    private var endState = INITIAL

    private fun put(type: Int, start: Int, end: Int) {
        if (size == types.size) {
            types = types.copyOf(size * 2)
            starts = starts.copyOf(size * 2)
            ends = ends.copyOf(size * 2)
        }
        types[size] = type
        starts[size] = start
        ends[size] = end
        size++
    }

    private fun at(i: Int): Char = if (i < n) text[i] else '\u0000'

    private fun space(i: Int): Boolean = i < n && CharClasses.isJsSpace(text[i])

    /** [word] (lower case) at [p] in ASCII letters of any case. */
    private fun letters(p: Int, word: String): Boolean {
        if (p + word.length > n) return false
        for (k in word.indices) {
            val c = text[p + k]
            if (c.code >= 128 || c.lowercaseChar() != word[k]) return false
        }
        return true
    }

    private fun wordEndAt(i: Int): Boolean = i >= n || !CharClasses.isWord(text[i])

    private fun lineEnd(p: Int): Int = MermaidLexing.lineEnd(text, p)

    /** `word\s*X\s*` at [p] (X is `:` or `{`): the end, or -1. */
    private fun keywordThen(p: Int, word: String, punct: Char): Int {
        if (!letters(p, word)) return -1
        var q = p + word.length
        while (space(q)) q++
        if (at(q) != punct || q >= n) return -1
        q++
        while (space(q)) q++
        return q
    }

    /** `\s[^X\n]+` at [p] (after a keyword): the end, or -1. [stopAtColon] adds `:` to the class. */
    private fun spaceThenText(p: Int, stopAtColon: Boolean): Int {
        if (!space(p)) return -1
        var e = p + 1
        while (e < n && text[e] != '\n' && !(stopAtColon && text[e] == ':')) e++
        return if (e > p + 1) e else -1
    }

    fun tokenize(): TimelineTokens {
        var p = 0
        while (true) {
            if (p >= n) {
                put(TimelineTok.EOF, n, n)
                break
            }
            val c = text[p]
            // `%(?!\{)[^\n]*` and `[^\}]%%[^\n]*`: comments.
            if (c == '%' && at(p + 1) != '{') {
                p = lineEnd(p)
                continue
            }
            if (c != '}' && at(p + 1) == '%' && at(p + 2) == '%' && p + 2 < n) {
                p = lineEnd(p + 3)
                continue
            }
            if (c == '\n') {
                var e = p
                while (e < n && text[e] == '\n') e++
                put(TimelineTok.NEWLINE, p, e)
                p = e
                continue
            }
            if (CharClasses.isJsSpace(c)) {
                while (space(p)) p++
                continue
            }
            if (c == '#') {
                p = lineEnd(p)
                continue
            }
            if (letters(p, "timeline")) {
                var q = p + 8
                while (q < n && (text[q] == ' ' || text[q] == '\t')) q++
                if (q > p + 8 && (letters(q, "lr") || letters(q, "td")) && wordEndAt(q + 2)) {
                    put(if (letters(q, "lr")) TimelineTok.TIMELINE_LR else TimelineTok.TIMELINE_TD, p, q + 2)
                    p = q + 2
                    continue
                }
                if (wordEndAt(p + 8)) {
                    put(TimelineTok.TIMELINE, p, p + 8)
                    p += 8
                    continue
                }
            }
            if (letters(p, "title")) {
                val e = spaceThenText(p + 5, false)
                if (e >= 0) {
                    put(TimelineTok.TITLE, p, e)
                    p = e
                    continue
                }
            }
            var e = keywordThen(p, "acctitle", ':')
            if (e >= 0) {
                put(TimelineTok.ACC_TITLE, p, e)
                val v = lineEnd(e)
                put(TimelineTok.ACC_TITLE_VALUE, e, v)
                if (v >= n) {
                    // The value took nothing at the very end: no EOF token.
                    endState = ACC_TITLE
                    break
                }
                p = v
                continue
            }
            e = keywordThen(p, "accdescr", ':')
            if (e >= 0) {
                put(TimelineTok.ACC_DESCR, p, e)
                val v = lineEnd(e)
                put(TimelineTok.ACC_DESCR_VALUE, e, v)
                if (v >= n) {
                    endState = ACC_DESCR
                    break
                }
                p = v
                continue
            }
            e = keywordThen(p, "accdescr", '{')
            if (e >= 0) {
                val close = text.indexOf('}', e)
                if (close < 0) {
                    // `[^\}]*` to the end, then once more empty: no EOF token.
                    put(TimelineTok.ACC_DESCR_MULTILINE_VALUE, e, n)
                    put(TimelineTok.ACC_DESCR_MULTILINE_VALUE, n, n)
                    endState = ACC_DESCR_MULTILINE
                    break
                }
                if (close > e) put(TimelineTok.ACC_DESCR_MULTILINE_VALUE, e, close)
                p = close + 1
                continue
            }
            if (letters(p, "section")) {
                e = spaceThenText(p + 7, true)
                if (e >= 0) {
                    put(TimelineTok.SECTION, p, e)
                    p = e
                    continue
                }
            }
            if (c == ':' && space(p + 1)) {
                // `:\s(?:[^:\n]|:(?!\s))+`
                e = p + 2
                while (e < n && text[e] != '\n' && !(text[e] == ':' && space(e + 1))) e++
                if (e > p + 2) {
                    put(TimelineTok.EVENT, p, e)
                    p = e
                    continue
                }
            }
            if (c != '#' && c != ':' && c != '\n') {
                e = p
                while (e < n && text[e] != '#' && text[e] != ':' && text[e] != '\n') e++
                put(TimelineTok.PERIOD, p, e)
                p = e
                continue
            }
            put(TimelineTok.INVALID, p, p + 1)
            p++
        }
        put(TimelineTok.END, n, n)
        return TimelineTokens(types, starts, ends, size, endState)
    }

    companion object {
        const val INITIAL = 0
        const val ACC_TITLE = 1
        const val ACC_DESCR = 2
        const val ACC_DESCR_MULTILINE = 3
    }
}

/**
 * Parses a timeline as Mermaid's grammar does (a header, then statements in any order, no separators)
 * and applies each as the timeline DB does.
 */
internal class TimelineParser(private val ctx: ParseContext) {
    private val enc = ClassEntityText(ctx.text)
    private val text = enc.text
    private lateinit var tokens: TimelineTokens

    private var direction = FlowDirection.LR
    private var title: String? = null
    private var accTitle: String? = null
    private var accDescr: String? = null
    private val sections = ArrayList<TimelineSection>()
    private val periods = ArrayList<TimelinePeriod>()
    private var currentSection = -1
    private var nodeCount = 0

    fun parse(): ParseResult {
        // A period or event is complete once anything follows it on its line (`2020` then ` :`), so
        // any later character may complete one: every parse is held.
        ctx.held = true
        val section = TimelineConfigSection()
        val reader = ctx.readConfig(section)
        if (ctx.stopped) return ctx.result(null)
        tokens = TimelineLexer(text).tokenize()
        var i = header()
        while (!ctx.stopped) {
            if (!ctx.charge(1)) break
            val t = type(i)
            if (t == TimelineTok.END) {
                if (!endReported) problem(i, "Expected more text after ${describeBefore(i)}")
                break
            }
            if (t == TimelineTok.EOF) {
                i++
                if (type(i) != TimelineTok.END) problem(i, "Expected the end of the input, found ${describe(i)}")
                break
            }
            i = statement(i)
        }
        if (ctx.stopped && ctx.rejected) return ctx.result(null)
        return ctx.result(
            TimelineModel(
                direction, sections, periods, title, accTitle, accDescr, reader?.title, reader?.themeVariables() ?: emptyList(),
                section.disableMulticolor,
            ),
        )
    }

    // ---- Tokens ----

    private fun type(i: Int): Int = if (i < tokens.size) tokens.types[i] else TimelineTok.END

    private fun start(i: Int): Int = if (i < tokens.size) tokens.starts[i] else text.length

    private fun end(i: Int): Int = if (i < tokens.size) tokens.ends[i] else text.length

    /** Token [i]'s text, with Mermaid's entity placeholders turned back into `#name;`. */
    private fun tokenText(i: Int): String = ClassEntityText.decode(text.substring(start(i), end(i)))

    /** [ctx.text] offsets of the encoded range `[s, e)`. */
    private fun sourceStart(s: Int): Int = enc.start(s)

    private fun sourceEnd(s: Int, e: Int): Int = enc.end(s, e)

    private fun describe(i: Int): String = when (type(i)) {
        TimelineTok.NEWLINE -> "a line break"
        TimelineTok.EOF, TimelineTok.END -> "the end of the input"
        else -> "'" + ctx.quote(tokenText(i)) + "'"
    }

    private fun describeBefore(i: Int): String = if (i > 0) describe(i - 1) else "the start"

    private fun problem(i: Int, message: String) {
        val s = sourceStart(start(i))
        val e = sourceEnd(start(i), end(i))
        val t = type(i)
        when {
            t == TimelineTok.INVALID -> ctx.problem(DiagnosticCode.UNRECOGNIZED_TEXT, "Unrecognized text ${describe(i)}" + invalidHint(i), s, e)
            t == TimelineTok.END && i > 0 && tokens.endState == TimelineLexer.ACC_DESCR_MULTILINE ->
                ctx.problem(DiagnosticCode.UNTERMINATED, "An accessibility description is not closed with '}'", sourceStart(start(i - 1)), maxOf(sourceStart(start(i - 1)), ctx.virtualNewline))
            t == TimelineTok.END ->
                ctx.problem(DiagnosticCode.UNTERMINATED, "The accessibility text is missing at the end of the input", sourceStart(start(maxOf(0, i - 2))), ctx.virtualNewline)
            else -> ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, message, s, maxOf(s, e))
        }
    }

    private fun invalidHint(i: Int): String =
        if (text[start(i)] == ':') ": an event needs white space after ':'" else ""

    /**
     * Whether a statement ending at encoded offset [e] is complete: text after it in the source, or a
     * line break after it that no later text can join it across. Mermaid's `title`, `section`, event
     * and accessibility rules start with `\s` (or `\s*`), which takes line breaks: a line that ends
     * with one of those words, or with a `:`, waits for the next line.
     */
    private fun complete(i: Int, e: Int): Boolean {
        val src = ctx.text
        var k = sourceEnd(start(i), e)
        var newline = false
        val limit = ctx.virtualNewline
        while (k < limit && CharClasses.isJsSpace(src[k])) {
            if (src[k] == '\n') newline = true
            k++
        }
        if (k < limit) return true
        if (!newline) return false
        val t = type(i)
        if (t == TimelineTok.INVALID || t == TimelineTok.ACC_TITLE_VALUE || t == TimelineTok.ACC_DESCR_VALUE) return false
        if (t == TimelineTok.PERIOD) {
            val w = MermaidLexing.jsTrim(text.substring(start(i), end(i))).lowercase()
            if (w == "title" || w == "section" || w == "acctitle" || w == "accdescr") return false
        }
        return true
    }

    /** Records a statement over tokens [first] to [last], through the line break after it when there is one. */
    private fun span(first: Int, last: Int, kind: StatementKind) {
        val s = sourceStart(start(first))
        var e = sourceEnd(start(last), end(last))
        val src = ctx.text
        var k = e
        while (k < ctx.virtualNewline && src[k] != '\n' && CharClasses.isJsSpace(src[k])) k++
        if (k < ctx.virtualNewline && src[k] == '\n') e = k + 1
        ctx.addStatement(s, maxOf(s, e), kind, complete(last, end(last)))
    }

    // ---- Grammar ----

    private fun header(): Int {
        val t = type(0)
        if (t != TimelineTok.TIMELINE && t != TimelineTok.TIMELINE_LR && t != TimelineTok.TIMELINE_TD) {
            // Mermaid's detector takes `timelineX`; its lexer does not.
            problem(0, "Expected 'timeline', 'timeline LR' or 'timeline TD', found ${describe(0)}")
            if (ctx.stopped) return tokens.size
            ctx.addStatement(sourceStart(start(0)), sourceEnd(start(0), end(0)), StatementKind.SKIPPED, complete(0, end(0)))
            return 1
        }
        if (t == TimelineTok.TIMELINE_TD) direction = FlowDirection.TB
        span(0, 0, StatementKind.HEADER)
        return 1
    }

    /** One statement at token [i]: the index after it. */
    private fun statement(i: Int): Int {
        val t = type(i)
        when (t) {
            TimelineTok.NEWLINE -> return i + 1
            TimelineTok.TITLE -> {
                title = tokenText(i).substring(6)
                span(i, i, StatementKind.TITLE)
                return i + 1
            }
            TimelineTok.ACC_TITLE, TimelineTok.ACC_DESCR -> {
                if (endedInState(i + 1)) {
                    // The value took nothing at the very end: Jison then has no EOF token.
                    return unterminated(i, i + 2)
                }
                val value = MermaidLexing.jsTrim(tokenText(i + 1))
                if (t == TimelineTok.ACC_TITLE) accTitle = MermaidLexing.accTitle(value) else accDescr = MermaidLexing.accDescription(value)
                span(i, i + 1, StatementKind.ACCESSIBILITY)
                return i + 2
            }
            TimelineTok.ACC_DESCR_MULTILINE_VALUE -> {
                // The input ended inside it ([TimelineTokens.endState]): its text runs to the end and the
                // lexer gave one more empty value there. A description straight after a closed one
                // (`accDescr {a} accDescr {b}`) is read as unclosed too, though Mermaid takes both.
                if (endedInState(i + 1) || endedInState(i) || type(i + 1) == TimelineTok.ACC_DESCR_MULTILINE_VALUE) {
                    return unterminated(i, tokens.size - 1)
                }
                accDescr = MermaidLexing.accDescription(MermaidLexing.jsTrim(tokenText(i)))
                span(i, i, StatementKind.ACCESSIBILITY)
                return i + 1
            }
            TimelineTok.SECTION -> {
                if (ctx.overLimit(sections.size, ctx.limits.maxSubgraphs, DiagnosticCode.TOO_MANY_SUBGRAPHS, "sections", sourceStart(start(i)), sourceEnd(start(i), end(i)))) {
                    return tokens.size
                }
                val name = tokenText(i).substring(8)
                currentSection = sections.size
                sections.add(TimelineSection(name, "section:${sections.size}", ctx.range(sourceStart(start(i)), sourceEnd(start(i), end(i)))))
                span(i, i, StatementKind.SUBGRAPH)
                return i + 1
            }
            TimelineTok.PERIOD -> {
                if (ctx.overLimit(nodeCount, ctx.limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "time periods and events", sourceStart(start(i)), sourceEnd(start(i), end(i)))) {
                    return tokens.size
                }
                nodeCount++
                val k = periods.size
                val name = if (currentSection >= 0) sections[currentSection].name else ""
                periods.add(
                    TimelinePeriod(
                        tokenText(i), "period:$k", if (currentSection >= 0) currentSection else null, name, emptyList(),
                        ctx.range(sourceStart(start(i)), sourceEnd(start(i), end(i))),
                    ),
                )
                span(i, i, StatementKind.DECLARATION)
                return i + 1
            }
            TimelineTok.EVENT -> {
                if (periods.isEmpty()) {
                    ctx.problem(
                        TimelineFamily.EVENT_WITHOUT_PERIOD, "An event needs a time period before it",
                        sourceStart(start(i)), sourceEnd(start(i), end(i)),
                    )
                    return skip(i, i)
                }
                if (ctx.overLimit(nodeCount, ctx.limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "time periods and events", sourceStart(start(i)), sourceEnd(start(i), end(i)))) {
                    return tokens.size
                }
                nodeCount++
                val k = periods.size - 1
                val period = periods[k]
                val event = TimelineEvent(
                    tokenText(i).substring(2), "event:$k.${period.events.size}",
                    ctx.range(sourceStart(start(i)), sourceEnd(start(i), end(i))),
                )
                periods[k] = period.withEvent(event)
                span(i, i, StatementKind.DECLARATION)
                return i + 1
            }
            TimelineTok.TIMELINE, TimelineTok.TIMELINE_LR, TimelineTok.TIMELINE_TD -> {
                problem(i, "'timeline' only belongs on the first line")
                return skip(i, i)
            }
            else -> { // INVALID
                problem(i, "")
                return skip(i, i)
            }
        }
    }

    /**
     * Whether token [k] is the last before the END, a value the lexer gave as the input ran out in an
     * accessibility state ([TimelineTokens.endState]): no EOF follows it.
     */
    private fun endedInState(k: Int): Boolean = k == tokens.size - 2 && tokens.endState != TimelineLexer.INITIAL

    /**
     * The input ended inside the statement at token [first] (an accessibility value or description),
     * where Jison gives no EOF token: the problem at [endToken] (the END), and the END to stop at.
     */
    private fun unterminated(first: Int, endToken: Int): Int {
        problem(endToken, "")
        endReported = true
        if (ctx.stopped) return tokens.size
        span(first, endToken - 1, StatementKind.SKIPPED)
        return endToken
    }

    private var endReported = false

    /** After a problem at token [i] (the statement from [first]): in lenient mode, a skipped statement. */
    private fun skip(first: Int, i: Int): Int {
        if (ctx.stopped) return tokens.size
        span(first, i, StatementKind.SKIPPED)
        return i + 1
    }
}
