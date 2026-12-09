package com.makeramen.merfolk.core

// The user journey parser: internal. Port changes line by line to JourneyParser.swift.
//
// After Mermaid 12.2.0's journey.jison (diagrams/user-journey/parser/, MIT, Copyright (c) 2014 - 2022
// Knut Sveidqvist) as its compiled lexer has the rules (first match wins, case-insensitive), and its
// journeyDb.js, with obsidianmd/pele@3a2f075's hand-written journey lexer as the model for doing
// that by hand (src/diagrams/journey/lexer.ts and parser.ts, MIT, Copyright (c) 2026 kepano). See
// THIRD_PARTY_NOTICES.md. merfolk's changes: merfolk's diagnostics, statement spans, limits and lenient
// mode; bare `title` and `section` read as Mermaid reads them (the next line becomes the text).
//
// Rules kept because Mermaid has them:
// - Jison compiles the comment rule `\%%(?!\{)[^\n]*` to `%(?!\{)[^\n]*`: one `%` where a token starts
//   begins a comment. `[^\}]%%[^\n]*` also skips any character but `}` followed by `%%`, and `#` starts
//   a comment too, except in an entity (`#amp;`, which Mermaid's encodeEntities hides first).
// - Statements need no separator; `;` is a lexer error.
// - `journey` (a word) where a statement could start is the header's token again, which the grammar
//   rejects. `title` and `section` need white space after them, which may be a line break: then the
//   next line is the text.
// - `accTitle\s*:\s*` and `accDescr\s*:\s*` take every line break after the colon; one at the end of
//   the source takes the last line break, and the grammar then never sees EOF, so Mermaid rejects it.

/** Token types of [JourneyLexer]. */
internal object JourneyTok {
    const val END = 0 // Jison's $end, after EOF (or alone, when a rule ran on the empty rest)
    const val EOF = 1
    const val NEWLINE = 2
    const val JOURNEY = 3
    const val TITLE = 4
    const val ACC_TITLE = 5
    const val ACC_TITLE_VALUE = 6
    const val ACC_DESCR = 7
    const val ACC_DESCR_VALUE = 8
    const val ACC_DESCR_MULTILINE_VALUE = 9
    const val SECTION = 10
    const val TASK_NAME = 11
    const val TASK_DATA = 12
    const val COLON = 13
    const val INVALID = 14
}

/**
 * The tokens of one source, offsets into the encoded text. [endState] is the lexer's state when the
 * input ran out: [JourneyLexer.INITIAL] (the last token is EOF) unless it ran out in an accessibility
 * value or description, whose empty value is then the last token.
 */
internal class JourneyTokens(val types: IntArray, val starts: IntArray, val ends: IntArray, val size: Int, val endState: Int)

/** journey.jison's lexer on [t], the entity-encoded text (see the file comment). */
internal class JourneyLexer(private val t: String) {
    private val n = t.length
    private var types = IntArray(64)
    private var starts = IntArray(64)
    private var ends = IntArray(64)
    private var size = 0

    // Jison's state when the input ran out: the accessibility states are the only ones it can end in.
    private var endState = INITIAL

    private fun emit(type: Int, s: Int, e: Int) {
        if (size == types.size) {
            types = types.copyOf(size * 2)
            starts = starts.copyOf(size * 2)
            ends = ends.copyOf(size * 2)
        }
        types[size] = type
        starts[size] = s
        ends[size] = e
        size++
    }

    private fun lineEnd(p: Int): Int {
        var e = p
        while (e < n && t[e] != '\n') e++
        return e
    }

    private fun spaces(p: Int): Int {
        var e = p
        while (e < n && CharClasses.isJsSpace(t[e])) e++
        return e
    }

    /** [word] (lower-case ASCII) at [p], any case. */
    private fun word(p: Int, word: String): Boolean {
        if (p + word.length > n) return false
        for (k in word.indices) {
            val c = t[p + k]
            if (c != word[k] && !(c in 'A'..'Z' && c + 32 == word[k])) return false
        }
        return true
    }

    /** The end of `[^#\n;]+` (or with `:` too, when [colon]) from [p]: [p] when it matches nothing. */
    private fun textEnd(p: Int, colon: Boolean): Int {
        var e = p
        while (e < n) {
            val c = t[e]
            if (c == '#' || c == '\n' || c == ';' || (colon && c == ':')) break
            e++
        }
        return e
    }

    /** `accTitle\s*:\s*`, `accDescr\s*:\s*` or `accDescr\s*\{\s*` at [p]: the end, or -1; [punct] is ':' or '{'. */
    private fun accStart(p: Int, keyword: String, punct: Char): Int {
        if (!word(p, keyword)) return -1
        val q = spaces(p + keyword.length)
        if (q >= n || t[q] != punct) return -1
        return spaces(q + 1)
    }

    fun tokenize(): JourneyTokens {
        var p = 0
        while (true) {
            if (p >= n) {
                // The rest is empty: Jison marks the lexer done and tries its rules once more; `$` gives EOF.
                emit(JourneyTok.EOF, n, n)
                break
            }
            val c = t[p]
            // `%(?!\{)[^\n]*`
            if (c == '%' && (p + 1 >= n || t[p + 1] != '{')) {
                p = lineEnd(p)
                continue
            }
            // `[^\}]%%[^\n]*`
            if (c != '}' && p + 2 < n && t[p + 1] == '%' && t[p + 2] == '%') {
                p = lineEnd(p + 3)
                continue
            }
            if (c == '\n') {
                var e = p + 1
                while (e < n && t[e] == '\n') e++
                emit(JourneyTok.NEWLINE, p, e)
                p = e
                continue
            }
            if (CharClasses.isJsSpace(c)) {
                p = spaces(p)
                continue
            }
            if (c == '#') {
                p = lineEnd(p)
                continue
            }
            if (word(p, "journey") && (p + 7 >= n || !CharClasses.isWord(t[p + 7]))) {
                emit(JourneyTok.JOURNEY, p, p + 7)
                p += 7
                continue
            }
            if (word(p, "title") && p + 5 < n && CharClasses.isJsSpace(t[p + 5])) {
                val e = textEnd(p + 6, false)
                if (e > p + 6) {
                    emit(JourneyTok.TITLE, p, e)
                    p = e
                    continue
                }
            }
            var a = accStart(p, "acctitle", ':')
            if (a >= 0) {
                emit(JourneyTok.ACC_TITLE, p, a)
                p = value(a, JourneyTok.ACC_TITLE_VALUE)
                if (p < 0) return result()
                continue
            }
            a = accStart(p, "accdescr", ':')
            if (a >= 0) {
                emit(JourneyTok.ACC_DESCR, p, a)
                p = value(a, JourneyTok.ACC_DESCR_VALUE)
                if (p < 0) return result()
                continue
            }
            a = accStart(p, "accdescr", '{')
            if (a >= 0) {
                p = a
                // `[\}]` pops the state; `[^\}]*` is the value (empty too, at the end of the input).
                while (true) {
                    if (p < n && t[p] == '}') {
                        p++
                        break
                    }
                    var e = p
                    while (e < n && t[e] != '}') e++
                    emit(JourneyTok.ACC_DESCR_MULTILINE_VALUE, p, e)
                    if (p >= n) {
                        endState = ACC_DESCR_MULTILINE
                        return result()
                    }
                    p = e
                }
                continue
            }
            if (word(p, "section") && p + 7 < n && CharClasses.isJsSpace(t[p + 7])) {
                val e = textEnd(p + 8, true)
                if (e > p + 8) {
                    emit(JourneyTok.SECTION, p, e)
                    p = e
                    continue
                }
            }
            if (c != '#' && c != ':' && c != '\n' && c != ';') {
                val e = textEnd(p + 1, true)
                emit(JourneyTok.TASK_NAME, p, e)
                p = e
                continue
            }
            if (c == ':') {
                val e = textEnd(p + 1, false)
                if (e > p + 1) {
                    emit(JourneyTok.TASK_DATA, p, e)
                } else {
                    emit(JourneyTok.COLON, p, p + 1)
                }
                p = maxOf(e, p + 1)
                continue
            }
            emit(JourneyTok.INVALID, p, p + 1)
            p++
        }
        return result()
    }

    /**
     * An accessibility value `[^\n]*` at [p]. At the end of the input it is empty and the lexer is
     * done: no EOF follows, so -1 (the caller stops). Otherwise the index after it.
     */
    private fun value(p: Int, type: Int): Int {
        val e = lineEnd(p)
        emit(type, p, e)
        if (p < n) return e
        endState = if (type == JourneyTok.ACC_TITLE_VALUE) ACC_TITLE else ACC_DESCR
        return -1
    }

    private fun result(): JourneyTokens = JourneyTokens(types, starts, ends, size, endState)

    companion object {
        const val INITIAL = 0
        const val ACC_TITLE = 1
        const val ACC_DESCR = 2
        const val ACC_DESCR_MULTILINE = 3
    }
}

internal class JourneyParser(private val ctx: ParseContext) {
    private val enc = ClassEntityText(ctx.text)
    private val t = enc.text
    private lateinit var tokens: JourneyTokens

    private var title: String? = null
    private var accTitle: String? = null
    private var accDescr: String? = null
    private var currentSection = ""
    private val sections = ArrayList<String>()
    private val tasks = ArrayList<JourneyTask>()

    // A problem already said that the input ended inside a statement.
    private var endReported = false

    // The last `\n` of the source (not the appended one): a statement is complete when one comes after it.
    private val lastNewline: Int

    // Where the source ends with a keyword that later text may still join to a later line (`title`,
    // `section`, `accTitle`, `accDescr` and white space): statements ending after it are incomplete.
    private val heldFrom: Int

    init {
        var k = ctx.virtualNewline - 1
        while (k >= 0 && ctx.text[k] != '\n') k--
        lastNewline = k
        heldFrom = ctx.holdFrom(heldStart(ctx.text, ctx.virtualNewline))
    }

    fun parse(): ParseResult {
        val section = JourneyConfigSection()
        val reader = ctx.readConfig(section)
        if (ctx.stopped) return ctx.result(null)
        tokens = JourneyLexer(t).tokenize()
        var i = 0
        if (type(0) == JourneyTok.JOURNEY) {
            statement(0, 1, StatementKind.HEADER)
            i = 1
        } else {
            // Mermaid's detector takes `journeyX`; its lexer does not.
            ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, "Expected 'journey', found ${describe(0)}", start(0), end(0))
            if (ctx.stopped) return ctx.result(null)
            i = skip(0, 0)
        }
        while (!ctx.stopped) {
            if (!ctx.step(start(i))) break
            val ty = type(i)
            if (ty == JourneyTok.NEWLINE) {
                i++
                continue
            }
            if (ty == JourneyTok.EOF) break
            if (ty == JourneyTok.END) {
                // Past the last token with no EOF: the lexer ended in an accessibility state
                // ([JourneyTokens.endState]), so the grammar never got its EOF.
                if (!endReported) endWithoutEof(i)
                break
            }
            val next = statementAt(i)
            if (next < 0) {
                if (ctx.stopped) break
                i = skip(i, -next - 1)
            } else {
                i = next
            }
        }
        if (ctx.stopped && ctx.rejected) return ctx.result(null)
        return ctx.result(
            JourneyModel(
                title, ArrayList(sections), ArrayList(tasks), accTitle, accDescr, reader?.title,
                reader?.themeVariables() ?: emptyList(), section.settings(),
            ),
        )
    }

    // ---- Tokens ----

    private fun type(i: Int): Int = if (i < tokens.size) tokens.types[i] else JourneyTok.END

    /** Token [i]'s start in [ctx]'s text. */
    private fun start(i: Int): Int = if (i < tokens.size) enc.start(tokens.starts[i]) else ctx.text.length

    private fun end(i: Int): Int = if (i < tokens.size) enc.end(tokens.starts[i], tokens.ends[i]) else ctx.text.length

    /** Encoded text from [s] to [e], with the placeholders turned back. */
    private fun decoded(s: Int, e: Int): String = ClassEntityText.decode(t.substring(s, e))

    private fun tokenText(i: Int): String = decoded(tokens.starts[i], tokens.ends[i])

    private fun describe(i: Int): String = when (type(i)) {
        JourneyTok.NEWLINE -> "a line break"
        JourneyTok.EOF, JourneyTok.END -> "the end of the input"
        else -> "'" + ctx.quote(tokenText(i)) + "'"
    }

    // ---- Statements ----

    private fun statement(first: Int, last: Int, kind: StatementKind) {
        val s = start(first)
        val contentEnd = end(last - 1)
        var e = contentEnd
        if (type(last) == JourneyTok.NEWLINE && start(last) < ctx.virtualNewline) e = start(last) + 1
        val complete = contentEnd <= lastNewline && !(heldFrom >= 0 && contentEnd > heldFrom)
        ctx.addStatement(s, maxOf(s, e), kind, complete)
    }

    /** The statement at token [i]: the token after it, or `-(k + 1)` for the token [k] it failed at. */
    private fun statementAt(i: Int): Int {
        when (type(i)) {
            JourneyTok.TITLE -> {
                // `$1.substr(6)`: after `title` and the one white space character.
                title = decoded(tokens.starts[i] + 6, tokens.ends[i])
                statement(i, i + 1, StatementKind.TITLE)
                return i + 1
            }
            JourneyTok.ACC_TITLE -> {
                if (type(i + 1) != JourneyTok.ACC_TITLE_VALUE) return fail(i + 1, "Expected an accessibility title, found ${describe(i + 1)}")
                if (endedInState(i + 1)) return accAtEnd(i)
                accTitle = MermaidLexing.accTitle(MermaidLexing.jsTrim(tokenText(i + 1)))
                statement(i, i + 2, StatementKind.ACCESSIBILITY)
                return i + 2
            }
            JourneyTok.ACC_DESCR -> {
                if (type(i + 1) != JourneyTok.ACC_DESCR_VALUE) return fail(i + 1, "Expected an accessibility description, found ${describe(i + 1)}")
                if (endedInState(i + 1)) return accAtEnd(i)
                accDescr = MermaidLexing.accDescription(MermaidLexing.jsTrim(tokenText(i + 1)))
                statement(i, i + 2, StatementKind.ACCESSIBILITY)
                return i + 2
            }
            JourneyTok.ACC_DESCR_MULTILINE_VALUE -> {
                if (endedInState(i)) {
                    // `accDescr {` with no `}`: the lexer runs to the end and the grammar never sees EOF.
                    // The keyword is before the first value of the block, not the empty one at the end
                    // (from there the scan back could stop at a `{` inside the description).
                    var f = i
                    while (f > 0 && type(f - 1) == JourneyTok.ACC_DESCR_MULTILINE_VALUE && tokens.ends[f - 1] == tokens.starts[f]) f--
                    val keyword = accDescrKeyword(start(f))
                    endReported = true
                    ctx.problem(DiagnosticCode.UNTERMINATED, "An accessibility description is not closed with '}'", keyword, ctx.virtualNewline)
                    return -(i + 2)
                }
                accDescr = MermaidLexing.accDescription(MermaidLexing.jsTrim(tokenText(i)))
                var e = end(i)
                // The closing `}`, which the lexer drops.
                if (e < ctx.text.length && ctx.text[e] == '}') e++
                val s = accDescrKeyword(start(i))
                var stop = e
                if (type(i + 1) == JourneyTok.NEWLINE && start(i + 1) == e && e < ctx.virtualNewline) stop = e + 1
                ctx.addStatement(s, stop, StatementKind.ACCESSIBILITY, e <= lastNewline && !(heldFrom >= 0 && e > heldFrom))
                return i + 1
            }
            JourneyTok.SECTION -> {
                val name = decoded(tokens.starts[i] + 8, tokens.ends[i])
                currentSection = name
                sections.add(name)
                statement(i, i + 1, StatementKind.DIVIDER)
                return i + 1
            }
            JourneyTok.TASK_NAME -> {
                if (type(i + 1) != JourneyTok.TASK_DATA) {
                    val task = ctx.quote(MermaidLexing.jsTrim(tokenText(i)))
                    if (type(i + 1) == JourneyTok.COLON) {
                        return fail(i + 1, "Expected a score after '$task:', found ${describe(i + 2)}")
                    }
                    return fail(i + 1, "Expected ':' and a score after the task '$task', found ${describe(i + 1)}")
                }
                if (ctx.overLimit(tasks.size, ctx.limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "tasks", start(i), end(i + 1))) {
                    return -(i + 1)
                }
                addTask(i)
                statement(i, i + 2, StatementKind.DECLARATION)
                return i + 2
            }
            JourneyTok.JOURNEY -> return fail(i, "'journey' may only start the diagram")
            JourneyTok.INVALID -> {
                ctx.problem(DiagnosticCode.UNRECOGNIZED_TEXT, "Unrecognized text ${describe(i)}", start(i), end(i))
                return -(i + 1)
            }
            else -> return fail(i, "Expected a task, a section, a title or an accessibility statement, found ${describe(i)}")
        }
    }

    /** journeyDb's addTask: `data` is `:score` or `:score:people`; more colons are ignored. */
    private fun addTask(i: Int) {
        val name = tokenText(i)
        val data = t.substring(tokens.starts[i + 1] + 1, tokens.ends[i + 1])
        val colon = data.indexOf(':')
        val scoreText = if (colon < 0) data else data.substring(0, colon)
        val people = ArrayList<String>()
        if (colon >= 0) {
            val next = data.indexOf(':', colon + 1)
            val list = if (next < 0) data.substring(colon + 1) else data.substring(colon + 1, next)
            var from = 0
            while (true) {
                val comma = list.indexOf(',', from)
                val piece = if (comma < 0) list.substring(from) else list.substring(from, comma)
                people.add(ClassEntityText.decode(MermaidLexing.jsTrim(piece)))
                if (comma < 0) break
                from = comma + 1
            }
        }
        val score = JsNumber.parse(ClassEntityText.decode(scoreText))
        tasks.add(JourneyTask("task:" + tasks.size, name, currentSection, score, people, ctx.range(start(i), end(i + 1))))
    }

    /**
     * Whether token [k] is the last, the value the lexer gave as the input ran out in an accessibility
     * state ([JourneyTokens.endState]): no EOF follows it.
     */
    private fun endedInState(k: Int): Boolean = k == tokens.size - 1 && tokens.endState != JourneyLexer.INITIAL

    /** Where the `accDescr` keyword before a multi-line value at [valueStart] starts. */
    private fun accDescrKeyword(valueStart: Int): Int {
        var k = valueStart - 1
        while (k >= 0 && ctx.text[k] != '{') k--
        k--
        while (k >= 0 && CharClasses.isJsSpace(ctx.text[k])) k--
        return maxOf(0, k - 7)
    }

    /** `accTitle:` or `accDescr:` with only white space after it: its value took the last line break. */
    private fun accAtEnd(i: Int): Int {
        val what = if (type(i) == JourneyTok.ACC_TITLE) "accTitle" else "accDescr"
        endReported = true
        ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, "Expected text after '$what:', found the end of the input", start(i), end(i))
        return -(i + 3)
    }

    /** A rule ran on the empty rest of the input before an accessibility value or description ended. */
    private fun endWithoutEof(i: Int) {
        ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, "Expected the end of the input, found ${describe(i)}", ctx.virtualNewline, ctx.virtualNewline)
    }

    private fun fail(at: Int, message: String): Int {
        ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, message, start(at), end(at))
        return -(at + 1)
    }

    /**
     * Lenient mode's skip over a statement that failed at token [at] and started at [first]: through
     * the next line break (or to the end). Records the statement as skipped.
     */
    private fun skip(first: Int, at: Int): Int {
        var k = maxOf(at, first + 1)
        while (type(k) != JourneyTok.NEWLINE && type(k) != JourneyTok.EOF && type(k) != JourneyTok.END) k++
        val s = start(first)
        var e = if (k > first) end(k - 1) else start(first)
        val cutShort = type(k) != JourneyTok.NEWLINE || start(k) >= ctx.virtualNewline
        if (type(k) == JourneyTok.NEWLINE && start(k) < ctx.virtualNewline) e = start(k) + 1
        val complete = !cutShort && !(heldFrom >= 0 && e > heldFrom)
        ctx.addStatement(s, maxOf(s, e), StatementKind.SKIPPED, complete)
        return if (type(k) == JourneyTok.NEWLINE) k + 1 else k
    }

    private companion object {
        val HELD_WORDS = arrayOf("title", "section", "acctitle", "accdescr")

        /**
         * Where [text] before [end] ends with a word that may yet take a later line: `title` or
         * `section` and white space with a line break, or `accTitle` or `accDescr`, white space and
         * perhaps their `:` or `{` and more white space. -1 when not.
         */
        fun heldStart(text: String, end: Int): Int {
            var q = end - 1
            while (q >= 0 && CharClasses.isJsSpace(text[q])) q--
            if (q < 0) return -1
            var acc = false
            if (text[q] == ':' || text[q] == '{') {
                acc = true
                q--
                while (q >= 0 && CharClasses.isJsSpace(text[q])) q--
                if (q < 0) return -1
            }
            for (w in HELD_WORDS) {
                if (acc && !w.startsWith("acc")) continue
                val s = q - w.length + 1
                if (s < 0) continue
                var ok = true
                for (k in w.indices) {
                    val c = text[s + k]
                    if (c != w[k] && !(c in 'A'..'Z' && c + 32 == w[k])) ok = false
                }
                if (!ok) continue
                if (s > 0 && !CharClasses.isJsSpace(text[s - 1])) continue
                return s
            }
            return -1
        }
    }
}
