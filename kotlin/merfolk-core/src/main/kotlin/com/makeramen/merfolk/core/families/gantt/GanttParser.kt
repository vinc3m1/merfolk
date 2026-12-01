package com.makeramen.merfolk.core

// The Gantt chart parser: internal. Port changes line by line to GanttParser.swift.
//
// Mermaid 12.2.0's gantt.jison grammar and the parsing half of ganttDb.js (`addTask`, `addSection`,
// `setLink`, `setClickEvent`, the settings), after obsidianmd/pele@3a2f075, src/diagrams/gantt/
// parser.ts and db.ts (Copyright (c) 2026 kepano, MIT; Mermaid's grammar and database are (c) 2015
// Knut Sveidqvist, MIT); see THIRD_PARTY_NOTICES.md. merfolk's changes: merfolk's diagnostics,
// statement spans, limits and lenient mode; Mermaid's own failures kept (a task whose fields are all
// tags, `topAxis`), where Pele chose others; each statement applied once it has parsed.
//
// Grammar quirks kept, because Mermaid's lexer has them:
// - Statements need no separator, and a line break is one only because no rule but `\n` takes it.
// - A line that starts with `title `, `section `, `click `, `dateFormat ` and the like is that
//   statement, whatever follows (`Title of the task : 1d` is a title).
// - `#` and `;` end a task's data, but are not comments: what follows starts the next statement.
// - A `%` after any character but `}` (white space too) makes the rest of the line a comment.

internal class GanttParser(private val ctx: ParseContext) {
    private val text = ctx.text
    private lateinit var tokens: GanttTokens

    // The database, as ganttDb keeps it.
    private var dateFormat = ""
    private var axisFormat = ""
    private var tickInterval: String? = null
    private var todayMarker = ""
    private val includes = ArrayList<String>()
    private val excludes = ArrayList<String>()
    private val includeSet = HashSet<String>() // lookup only, never iterated
    private val excludeSet = HashSet<String>() // lookup only, never iterated
    private var inclusiveEndDates = false
    private var topAxisStatement = false
    private var weekday = "sunday"
    private var weekend = "saturday"
    private var diagramTitle: String? = null
    private var accTitle: String? = null
    private var accDescr: String? = null
    private val sections = ArrayList<String>()
    private val sectionRanges = ArrayList<SourceRange>()
    private var currentSection = ""
    private val tasks = ArrayList<TaskBuilder>()
    private val taskIndex = HashMap<String, Int>() // lookup only, never iterated
    private val elementIds = HashSet<String>() // lookup only, never iterated
    private val linkIds = ArrayList<String>()
    private val linkUrls = ArrayList<String>()
    private val linkIndex = HashMap<String, Int>() // lookup only, never iterated
    private var taskCount = 0
    private var lastOrder = 0
    private var lastTaskKey = UNDEFINED

    private class TaskBuilder(
        val id: String?,
        val elementId: String,
        val label: String,
        val section: String,
        val tags: BooleanArray,
        val order: Int,
        val start: String?,
        val end: String?,
        val fieldCount: Int,
        val previousKey: String,
        val range: SourceRange,
    ) {
        val classes = ArrayList<String>()
        var link: String? = null
        var callback: String? = null
        var callbackArgs: List<String> = emptyList()
    }

    // The last `\n` of the source (not the appended one): a statement is complete when one comes after it.
    private val lastNewline: Int

    // The source's last character that is not white space: a skipped statement is over only when
    // something comes after it, since the next line can still make it one (`dateFormat` and a line
    // break take the next line as the format; `click a` takes the next line's `href`).
    private val lastContent: Int

    init {
        var k = ctx.virtualNewline - 1
        while (k >= 0 && text[k] != '\n') k--
        lastNewline = k
        var c = ctx.virtualNewline - 1
        while (c >= 0 && CharClasses.isJsSpace(text[c])) c--
        lastContent = c
    }

    fun parse(): ParseResult {
        val section = GanttConfigSection()
        val reader = ctx.readConfig(section)
        if (ctx.stopped) return ctx.result(null)
        tokens = GanttLexer(text).tokenize()
        if (!ctx.charge(tokens.size.toLong())) return ctx.result(null)
        var i = 0
        if (type(0) == GanttTok.GANTT) {
            statement(0, 1, StatementKind.HEADER)
            i = 1
        } else {
            // Mermaid's detector takes `ganttX`; its lexer does not.
            problem(0, "Expected 'gantt', found ${describe(0)}")
            if (ctx.stopped) return ctx.result(null)
            i = skip(0, 0)
        }
        while (!ctx.stopped) {
            if (!ctx.step(start(i))) break
            val t = type(i)
            if (t == GanttTok.NL) {
                i++
                continue
            }
            if (t == GanttTok.EOF) break
            if (endedInState(i)) {
                // The input ended inside a link, a callback or a description: Mermaid's grammar never sees its EOF.
                unterminated(i)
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
        return ctx.result(model(reader, section))
    }

    // ---- Tokens ----

    private fun type(i: Int): Int = if (i < tokens.size) tokens.types[i] else GanttTok.END

    private fun start(i: Int): Int = if (i < tokens.size) tokens.starts[i] else text.length

    private fun end(i: Int): Int = if (i < tokens.size) tokens.ends[i] else text.length

    private fun tokenText(i: Int): String = text.substring(start(i), end(i))

    /** What a token is called in a message. */
    private fun describe(i: Int): String = when (type(i)) {
        GanttTok.NL -> "a line break"
        GanttTok.EOF, GanttTok.END -> "the end of the input"
        GanttTok.DATE -> "the date '${tokenText(i)}'"
        else -> {
            val s = tokenText(i)
            var e = 0
            while (e < s.length && s[e] != '\n') e++
            "'" + ctx.quote(s.substring(0, e)) + "'"
        }
    }

    // ---- Problems ----

    private fun problem(i: Int, message: String) {
        val t = type(i)
        when (t) {
            GanttTok.OPEN_DIRECTIVE, GanttTok.INVALID ->
                ctx.problem(DiagnosticCode.UNRECOGNIZED_TEXT, "Unrecognized text ${describe(i)}", start(i), maxOf(start(i) + 1, end(i)).coerceAtMost(text.length))
            GanttTok.END -> unterminated(i)
            else -> ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, message, start(i), lineEndOf(i))
        }
    }

    /** The end of token [i] for a range, cut at its first line break. */
    private fun lineEndOf(i: Int): Int {
        val s = start(i)
        var e = end(i)
        var k = s
        while (k < e && text[k] != '\n') k++
        if (k > s) e = k
        return maxOf(e, s)
    }

    /**
     * Whether token [k] is the end, or the last token when the lexer used the input up in a state other
     * than INITIAL ([GanttTokens.endState]: the empty link, callback or description jison gave there):
     * Mermaid's grammar then never sees its EOF.
     */
    private fun endedInState(k: Int): Boolean = type(k) == GanttTok.END || (k == tokens.size - 1 && tokens.endState != GanttLexer.INITIAL)

    /** The input ended in a lexer state other than INITIAL ([endedInState] at [i]): what it was in is not closed. */
    private fun unterminated(i: Int) {
        val k = if (type(i) == GanttTok.END && i > 0) i - 1 else i
        val t = type(k)
        val message = when (t) {
            GanttTok.HREF -> "A link is not closed with '\"' before the end of the input"
            GanttTok.CALLBACK_ARGS -> "A click callback is not closed with ')' before the end of the input"
            GanttTok.CALLBACK_NAME -> "A click callback has no '(' before the end of the input"
            GanttTok.ACC_DESCR_MULTILINE_VALUE -> "An accessibility description is not closed with '}' before the end of the input"
            GanttTok.CLICK -> "Expected 'href \"…\"' or 'call name()' after 'click', found the end of the input"
            else -> "Expected a line break, found the end of the input"
        }
        val s = when (t) {
            GanttTok.CLICK, GanttTok.HREF, GanttTok.CALLBACK_ARGS, GanttTok.CALLBACK_NAME -> clickStart(k)
            GanttTok.ACC_DESCR_MULTILINE_VALUE -> tokens.values[k]
            else -> start(k)
        }
        ctx.problem(if (t == GanttTok.CLICK) DiagnosticCode.UNEXPECTED_TOKEN else DiagnosticCode.UNTERMINATED, message, minOf(s, ctx.virtualNewline), ctx.virtualNewline)
    }

    /** Where the `click` statement that token [k] is part of starts: its `click`. */
    private fun clickStart(k: Int): Int {
        var j = k
        while (j > 0 && type(j) != GanttTok.CLICK) j--
        return if (type(j) == GanttTok.CLICK) tokens.values[j] else start(k)
    }

    /** Where the statement that starts with token [i] starts in the text (a `click`'s or a description's keyword). */
    private fun statementStart(i: Int): Int = when (type(i)) {
        GanttTok.CLICK, GanttTok.ACC_DESCR_MULTILINE_VALUE -> tokens.values[i]
        else -> start(i)
    }

    /** A statement that failed at token [at]: `-(at + 1)`, after reporting [message] there. */
    private fun fail(at: Int, message: String): Int {
        problem(at, message)
        return -(at + 1)
    }

    /**
     * Lenient mode's skip over a statement that failed at token [at] and started at [first]: through
     * the next line break, stopping before the end of the input. Records the statement as skipped.
     */
    private fun skip(first: Int, at: Int): Int {
        var k = at
        var cutShort = false
        while (true) {
            val t = type(k)
            if (t == GanttTok.END || t == GanttTok.EOF) {
                cutShort = true
                break
            }
            if (t == GanttTok.NL) break
            k++
        }
        val last = if (k > first) k else first + 1
        statement(first, last, StatementKind.SKIPPED, !cutShort && contentEnd(last) <= lastContent)
        return last
    }

    /**
     * Records the statement of tokens [first] until [last] (exclusive): through the line break after
     * it when that is next, and complete when the source has a line break after it. [complete] false
     * keeps it incomplete regardless.
     */
    private fun statement(first: Int, last: Int, kind: StatementKind, complete: Boolean = true) {
        val s = statementStart(first)
        val contentEnd = maxOf(s, contentEnd(last))
        var e = contentEnd
        if (type(last) == GanttTok.NL && start(last) < ctx.virtualNewline && start(last) == contentEnd) e = start(last) + 1
        ctx.addStatement(s, maxOf(s, e), kind, complete && contentEnd <= lastNewline)
    }

    /** Where the statement's text ends: its last token's end, or a closing quote or bracket the lexer took without a token. */
    private fun contentEnd(last: Int): Int {
        var e = end(last - 1)
        val t = type(last - 1)
        if ((t == GanttTok.HREF || t == GanttTok.CALLBACK_ARGS || t == GanttTok.ACC_DESCR_MULTILINE_VALUE) && e < text.length) e++
        if (t == GanttTok.CALLBACK_NAME && e < text.length && text[e] == '(') {
            var q = e + 1
            while (q < text.length && CharClasses.isJsSpace(text[q])) q++
            if (q < text.length && text[q] == ')') e = q + 1
        }
        return e
    }

    // ---- Statements ----

    /**
     * Parses the statement at token [i]. Returns the token after it; or, when it fails, `-(k + 1)`
     * for the token [k] it failed at, after reporting the problem.
     */
    private fun statementAt(i: Int): Int {
        val t = type(i)
        val raw = tokenText(i)
        when (t) {
            GanttTok.DATE_FORMAT -> {
                dateFormat = raw.substring(11)
                return setting(i)
            }
            GanttTok.INCLUSIVE_END_DATES -> {
                inclusiveEndDates = true
                return setting(i)
            }
            GanttTok.TOP_AXIS -> {
                // `yy.TopAxis()`: Mermaid's database has no such function, so its parse fails.
                ctx.problem(
                    TOP_AXIS_STATEMENT,
                    "Mermaid's parser fails on 'topAxis' (its database has no 'TopAxis'); set 'gantt.topAxis' in the configuration instead",
                    start(i), end(i),
                )
                if (ctx.stopped) return -(i + 1)
                topAxisStatement = true
                return setting(i)
            }
            GanttTok.AXIS_FORMAT -> {
                axisFormat = raw.substring(11)
                return setting(i)
            }
            GanttTok.TICK_INTERVAL -> {
                tickInterval = raw.substring(13)
                return setting(i)
            }
            GanttTok.EXCLUDES -> {
                mergeTokens(excludes, excludeSet, raw.substring(9))
                return setting(i)
            }
            GanttTok.INCLUDES -> {
                mergeTokens(includes, includeSet, raw.substring(9))
                return setting(i)
            }
            GanttTok.TODAY_MARKER -> {
                todayMarker = raw.substring(12)
                return setting(i)
            }
            GanttTok.WEEKDAY -> {
                weekday = GanttTok.WEEKDAYS[tokens.values[i]]
                return setting(i)
            }
            GanttTok.WEEKEND -> {
                weekend = if (tokens.values[i] == 0) "friday" else "saturday"
                return setting(i)
            }
            GanttTok.TITLE -> {
                diagramTitle = raw.substring(6)
                statement(i, i + 1, StatementKind.TITLE)
                return i + 1
            }
            GanttTok.ACC_TITLE -> {
                if (type(i + 1) != GanttTok.ACC_TITLE_VALUE) return fail(i + 1, "Expected an accessibility title, found ${describe(i + 1)}")
                accTitle = MermaidLexing.accTitle(MermaidLexing.jsTrim(tokenText(i + 1)))
                statement(i, i + 2, StatementKind.ACCESSIBILITY)
                return i + 2
            }
            GanttTok.ACC_DESCR -> {
                if (type(i + 1) != GanttTok.ACC_DESCR_VALUE) return fail(i + 1, "Expected an accessibility description, found ${describe(i + 1)}")
                accDescr = MermaidLexing.accDescription(MermaidLexing.jsTrim(tokenText(i + 1)))
                statement(i, i + 2, StatementKind.ACCESSIBILITY)
                return i + 2
            }
            GanttTok.ACC_DESCR_MULTILINE_VALUE -> {
                if (endedInState(i + 1)) {
                    unterminated(i + 1)
                    return -(i + 2)
                }
                accDescr = MermaidLexing.accDescription(MermaidLexing.jsTrim(raw))
                statement(i, i + 1, StatementKind.ACCESSIBILITY)
                return i + 1
            }
            GanttTok.SECTION -> {
                val name = raw.substring(8)
                currentSection = name
                sections.add(name)
                sectionRanges.add(ctx.range(start(i), end(i)))
                statement(i, i + 1, StatementKind.SUBGRAPH)
                return i + 1
            }
            GanttTok.TASK_TXT -> return task(i)
            GanttTok.CLICK -> return click(i)
            GanttTok.DATE -> return fail(i, "A statement cannot start with a date: Mermaid reads ${describe(i)} as a date, not a task name")
            GanttTok.ACC_DESCRIPTION -> return fail(i, "'accDescription' is not a statement Mermaid's grammar has; use 'accDescr: …'")
            GanttTok.COLON, GanttTok.TASK_DATA -> return fail(i, "A task needs a name before ':'")
            GanttTok.GANTT -> return fail(i, "'gantt' can only start the diagram")
            else -> return fail(i, "Unexpected ${describe(i)}")
        }
    }

    private fun setting(i: Int): Int {
        statement(i, i + 1, StatementKind.SETTING)
        return i + 1
    }

    /**
     * ganttDb's `mergeTokens`: lower case, split at white space and commas, empty ones dropped, no
     * repeats ([seen] holds [into]'s tokens, so a list of thousands is not compared with every earlier one).
     */
    private fun mergeTokens(into: ArrayList<String>, seen: HashSet<String>, txt: String) {
        val lower = txt.lowercase()
        var k = 0
        while (k < lower.length) {
            while (k < lower.length && (CharClasses.isJsSpace(lower[k]) || lower[k] == ',')) k++
            val s = k
            while (k < lower.length && !CharClasses.isJsSpace(lower[k]) && lower[k] != ',') k++
            if (k > s) {
                val token = lower.substring(s, k)
                if (seen.add(token)) into.add(token)
            }
        }
    }

    /** `taskTxt taskData`: ganttDb's `addTask`. */
    private fun task(i: Int): Int {
        if (type(i + 1) != GanttTok.TASK_DATA) {
            return fail(i + 1, "Expected ':' and the task's data after '${ctx.quote(MermaidLexing.jsTrim(tokenText(i)))}', found ${describe(i + 1)}")
        }
        val label = tokenText(i)
        val dataRaw = tokenText(i + 1)
        // `ds.split(',')`, after the `:`.
        val fields = ArrayList<String>()
        var s = 1
        while (true) {
            val comma = dataRaw.indexOf(',', s)
            if (comma < 0) {
                fields.add(dataRaw.substring(s))
                break
            }
            fields.add(dataRaw.substring(s, comma))
            s = comma + 1
        }
        // getTaskTags: each tag at the front (`^\s*tag\s*$`), until none is; Mermaid's test of the next
        // field fails with a TypeError once there is none left.
        val tags = BooleanArray(5)
        var matched = true
        var first = 0
        while (matched) {
            matched = false
            for (k in TAGS.indices) {
                if (first >= fields.size) {
                    ctx.problem(
                        ONLY_TAGS,
                        "The task '${ctx.quote(MermaidLexing.jsTrim(label))}' has only tags; Mermaid needs an end date or a duration after them",
                        start(i), end(i + 1),
                    )
                    return if (ctx.stopped) -(i + 2) else skipTask(i)
                }
                if (MermaidLexing.jsTrim(fields[first]) == TAGS[k] && isTag(fields[first], TAGS[k])) {
                    tags[k] = true
                    first++
                    matched = true
                }
            }
        }
        val data = ArrayList<String>()
        for (k in first until fields.size) data.add(MermaidLexing.jsTrim(fields[k]))
        val id: String? = when (data.size) {
            1, 2 -> {
                taskCount++
                "task$taskCount"
            }
            3 -> data[0]
            else -> null
        }
        val startData = when (data.size) {
            2 -> data[0]
            3 -> data[1]
            else -> null
        }
        val endData = when (data.size) {
            1 -> data[0]
            2 -> data[1]
            3 -> data[2]
            else -> null
        }
        if (ctx.overLimit(tasks.size, ctx.limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "tasks", start(i), end(i + 1))) return -(i + 2)
        val vert = tags[4]
        val order = if (vert) -1 else lastOrder++
        val key = id ?: UNDEFINED
        val elementId = uniqueElementId(if (id == null) "task:@" + tasks.size else "task:$id")
        val builder = TaskBuilder(
            id, elementId, label, currentSection, tags, order, startData, endData, data.size, lastTaskKey,
            ctx.range(start(i), end(i + 1)),
        )
        tasks.add(builder)
        lastTaskKey = key
        // An own property named `__proto__` cannot be set on Mermaid's plain object.
        if (key != "__proto__") taskIndex[key] = tasks.size - 1
        statement(i, i + 2, StatementKind.DECLARATION)
        return i + 2
    }

    /** `^\s*tag\s*$` on the untrimmed field. */
    private fun isTag(field: String, tag: String): Boolean {
        var a = 0
        var b = field.length
        while (a < b && CharClasses.isJsSpace(field[a])) a++
        while (b > a && CharClasses.isJsSpace(field[b - 1])) b--
        return field.regionMatches(a, tag, 0, tag.length) && b - a == tag.length
    }

    /** Lenient mode: a task Mermaid fails on is left out, its statement skipped. */
    private fun skipTask(i: Int): Int {
        statement(i, i + 2, StatementKind.SKIPPED)
        return i + 2
    }

    private fun uniqueElementId(base: String): String {
        var id = base
        var n = 2
        while (!elementIds.add(id)) {
            id = "$base#$n"
            n++
        }
        return id
    }

    /** `click ids` with `href "…"` and `call name(args)` in either order: setClickEvent, then setLink. */
    private fun click(i: Int): Int {
        val ids = tokenText(i)
        var k = i + 1
        var name: String? = null
        var args: String? = null
        var href: String? = null
        if (type(k) == GanttTok.CALLBACK_NAME) {
            name = tokenText(k)
            k++
            if (type(k) == GanttTok.CALLBACK_ARGS) {
                args = tokenText(k)
                k++
            }
            if (type(k) == GanttTok.HREF) {
                href = tokenText(k)
                k++
            }
        } else if (type(k) == GanttTok.HREF) {
            href = tokenText(k)
            k++
            if (type(k) == GanttTok.CALLBACK_NAME) {
                name = tokenText(k)
                k++
                if (type(k) == GanttTok.CALLBACK_ARGS) {
                    args = tokenText(k)
                    k++
                }
            }
        } else {
            return fail(k, "Expected 'href \"…\"' or 'call name()' after 'click ${ctx.quote(ids)}', found ${describe(k)}")
        }
        if (endedInState(k)) {
            unterminated(k)
            return -(k + 1)
        }
        // A unit for each id (each is looked up, and given the callback, the link and the class).
        var idCount = 1L
        for (c in ids) if (c == ',') idCount++
        if (!ctx.charge(idCount)) return -(k + 1)
        if (name != null) {
            // The arguments are the same for every id (an id stands in only when there are none): split once.
            val split = if (args != null) CallbackArgs.split(args, "") else null
            for (id in ids.split(',')) {
                val t = find(id) ?: continue
                t.callback = name
                t.callbackArgs = split ?: CallbackArgs.split(null, id)
            }
            setClass(ids)
        }
        if (href != null) {
            val url = LinkUrl.sanitize(href)
            for (id in ids.split(',')) {
                val t = find(id) ?: continue
                t.link = url
                val at = linkIndex[id] ?: -1
                if (at >= 0) linkUrls[at] = url else {
                    linkIndex[id] = linkIds.size
                    linkIds.add(id)
                    linkUrls.add(url)
                }
            }
            setClass(ids)
        }
        statement(i, k, StatementKind.CLICK)
        return k
    }

    private fun setClass(ids: String) {
        for (id in ids.split(',')) find(id)?.classes?.add("clickable")
    }

    /** ganttDb's findTaskById: the last task with [id] so far. */
    private fun find(id: String): TaskBuilder? {
        val at = taskIndex[id] ?: return null
        return tasks[at]
    }

    private fun model(reader: ConfigReader?, section: GanttConfigSection): GanttModel {
        val out = ArrayList<GanttTask>(tasks.size)
        for (b in tasks) {
            val click = if (b.link != null || b.callback != null) GanttClick(b.link, b.callback, b.callbackArgs) else null
            out.add(
                GanttTask(
                    b.id, b.elementId, b.label, b.section, b.tags[0], b.tags[1], b.tags[2], b.tags[3], b.tags[4], b.order,
                    b.start, b.end, ArrayList(b.classes), click, b.range, b.previousKey, b.fieldCount,
                ),
            )
        }
        val links = ArrayList<Pair<String, String>>(linkIds.size)
        for (k in linkIds.indices) links.add(linkIds[k] to linkUrls[k])
        return GanttModel(
            dateFormat, axisFormat, tickInterval, todayMarker, ArrayList(includes), ArrayList(excludes), inclusiveEndDates,
            weekday, weekend, ArrayList(sections), out, links, diagramTitle, accTitle, accDescr, reader?.title,
            reader?.themeVariables() ?: emptyList(), section.settings(), topAxisStatement, ArrayList(sectionRanges),
        )
    }

    companion object {
        /** How Mermaid's object looks up an id that no task has (`String(undefined)`). */
        const val UNDEFINED = "undefined"

        /** The tags Mermaid reads at the front of a task's data, in its order. */
        val TAGS = arrayOf("active", "done", "crit", "milestone", "vert")

        /**
         * A task whose fields are all tags (`Task :done, crit`): Mermaid's `getTaskTags` then tests a
         * field that is not there and fails with a TypeError. Lenient mode leaves the task out.
         */
        val ONLY_TAGS: DiagnosticCode = DiagnosticCode.family("MF1521")

        /**
         * `topAxis` as a statement: the grammar calls `yy.TopAxis()`, which Mermaid 12.2.0's database
         * does not have, so its parse fails. Lenient mode draws the axis at the top too.
         */
        val TOP_AXIS_STATEMENT: DiagnosticCode = DiagnosticCode.family("MF1522")

        val CODES: List<DiagnosticCode> get() = listOf(ONLY_TAGS, TOP_AXIS_STATEMENT)
    }
}
