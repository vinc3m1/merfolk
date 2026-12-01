package com.makeramen.merfolk.core

// The kanban board parser: internal. Port changes line by line to KanbanParser.swift.
//
// After Mermaid 12.2.0's kanban.jison and its kanban database (diagrams/kanban/, MIT License,
// Copyright (c) 2014 - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md), whose grammar is the
// mindmap's with `kanban` for `mindmap` and shape data after a node: the tokens are OutlineLexer's in
// its kanban mode, and the statements are MindmapParser's. What the database does with them:
//
// - The first node's indentation is the column level: a node as indented is a column, any other node
//   a card of the last column (however deep it is indented). A node indented less than the first one
//   is still a card, but Mermaid's database then throws on every node after it ("Items without section
//   detected"): strict mode rejects there; lenient mode warns and goes on.
// - Shape data (`@{ ticket: MC-1, assigned: knsv, priority: 'High' }`) is joined and loaded as YAML
//   with the flowchart's reader (ShapeData.kt): `label` replaces the text; `ticket`, `assigned` and
//   `icon` are JavaScript's `String()` of the value, `priority` the value itself; a `shape` must be
//   all lower case without `_` (anything else throws, `kanbanItem` included), and is not drawn.
//   Block shape data with nothing in it loads as null, which Mermaid's database then reads a field of
//   and throws.
// - `::icon(…)` and `:::class` change the node added last; before any node they are a TypeError.

internal class KanbanParser(private val ctx: ParseContext) {
    private val text = ctx.text
    private lateinit var tokens: OutlineTokens

    // The database, as Mermaid's kanban database keeps it: the columns, each with its cards.
    private val columns = ArrayList<KanbanItem>()
    private val cards = ArrayList<ArrayList<KanbanItem>>()
    private var columnLevel = 0
    private var count = 0

    // A card less indented than the columns (Mermaid's database throws on any node after it), and its label.
    private var misplaced: String? = null
    private var endReported = false
    private val idCount = HashMap<String, Int>() // lookup only, never iterated
    private val elementIds = HashSet<String>() // lookup only, never iterated

    fun parse(): ParseResult {
        val section = KanbanConfigSection()
        val reader = ctx.readConfig(section)
        if (ctx.stopped) return ctx.result(null)
        tokens = OutlineLexer(text, true).tokenize()
        var i = header()
        while (!ctx.stopped) {
            if (!ctx.step(start(i))) break
            val t = type(i)
            if (t == OutlineTok.END) {
                if (tokens.endState != OutlineLexer.INITIAL) problem(i, "")
                break
            }
            i = statement(i)
        }
        if (ctx.stopped && ctx.rejected) return ctx.result(null)
        return ctx.result(model(reader, section))
    }

    // ---- Tokens ----

    private fun type(i: Int): Int = if (i < tokens.size) tokens.types[i] else OutlineTok.END

    private fun start(i: Int): Int = if (i < tokens.size) tokens.starts[i] else text.length

    private fun end(i: Int): Int = if (i < tokens.size) tokens.ends[i] else text.length

    private fun tokenText(i: Int): String = text.substring(start(i), end(i))

    private fun isStop(t: Int): Boolean = t == OutlineTok.SPACELINE || t == OutlineTok.NL || t == OutlineTok.EOF

    private fun isShapeData(t: Int): Boolean =
        t == OutlineTok.SHAPE_DATA_START || t == OutlineTok.SHAPE_DATA || t == OutlineTok.SHAPE_DATA_STR || t == OutlineTok.SHAPE_DATA_END

    private fun hasComment(i: Int): Boolean = text.indexOf("%%", start(i)) in start(i) until end(i)

    private fun describe(i: Int): String = when (type(i)) {
        OutlineTok.NL -> "a line break"
        OutlineTok.SPACELINE -> if (hasComment(i)) "a comment" else "a blank line"
        OutlineTok.EOF, OutlineTok.END -> "the end of the input"
        OutlineTok.SPACELIST -> "white space"
        OutlineTok.SHAPE_DATA_START -> "shape data"
        else -> "'" + ctx.quote(tokenText(i)) + "'"
    }

    /** The stop (or the end) of the line token [i] is on: where lenient mode goes on after a problem. */
    private fun lineEndToken(i: Int): Int {
        var k = i
        while (true) {
            val t = type(k)
            if (t == OutlineTok.END || t == OutlineTok.EOF || t == OutlineTok.NL) return k
            // A SPACELINE with a line break in it; a comment alone runs to the line break that follows.
            if (t == OutlineTok.SPACELINE && text.indexOf('\n', start(k)) in start(k) until end(k)) return k
            k++
        }
    }

    /**
     * Reports what is wrong at token [i] ([message] for a token the grammar does not allow), as a
     * strict-mode error or a lenient warning.
     */
    private fun problem(i: Int, message: String) {
        val t = type(i)
        when {
            t == OutlineTok.ERROR -> {
                val s = start(i)
                ctx.problem(DiagnosticCode.UNRECOGNIZED_TEXT, "Unrecognized text '" + text.substring(s, s + 1) + "'", s, s + 1)
            }
            t == OutlineTok.END && tokens.endState != OutlineLexer.INITIAL -> {
                // The input ended in a state with no `<<EOF>>` rule: inside brackets, a string, an icon or
                // shape data. Reported once, by the statement it cuts short or else at the end.
                if (endReported) return
                endReported = true
                val what = when (tokens.endState) {
                    OutlineLexer.NSTR -> "A quoted text is not closed with '\"'"
                    OutlineLexer.NSTR2 -> "A Markdown text is not closed with '`\"'"
                    OutlineLexer.ICON -> "An icon is not closed with ')'"
                    OutlineLexer.SHAPE_DATA -> "Shape data is not closed with '}'"
                    OutlineLexer.SHAPE_DATA_STR -> "A quoted text in shape data is not closed with '\"'"
                    else -> "A node's text is not closed with a bracket"
                }
                var s = i - 1
                while (s > 0 && type(s) != OutlineTok.NODE_DSTART && type(s) != OutlineTok.SHAPE_DATA_START &&
                    type(s) != OutlineTok.NL && type(s) != OutlineTok.SPACELINE
                ) {
                    s--
                }
                val opened = s >= 0 && (type(s) == OutlineTok.NODE_DSTART || type(s) == OutlineTok.SHAPE_DATA_START)
                val from = if (opened) start(s) else if (s >= 0) end(s) else 0
                ctx.problem(DiagnosticCode.UNTERMINATED, what, from, maxOf(from, ctx.virtualNewline))
            }
            else -> ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, message, start(i), maxOf(end(i), start(i)))
        }
    }

    /**
     * After a problem at token [at] in the statement that starts at token [first]: in strict mode
     * parsing has stopped; in lenient mode the rest of the line is skipped and recorded as a skipped
     * statement. Returns the token to go on from.
     */
    private fun skip(first: Int, at: Int): Int {
        if (ctx.stopped) return tokens.size
        // Shape data runs over lines in SHAPE_DATA tokens, never NL ones: it goes with the statement.
        val e = lineEndToken(at)
        val t = type(e)
        if (t == OutlineTok.END) {
            ctx.addStatement(start(first), maxOf(start(first), ctx.virtualNewline), StatementKind.SKIPPED, false)
            return e
        }
        ctx.addStatement(start(first), separatorEnd(e, end(e)), StatementKind.SKIPPED, complete(e))
        return after(e)
    }

    /** Where a statement whose stop is token [i] ends: after the first line break of the stop. */
    private fun separatorEnd(i: Int, fallback: Int): Int {
        val s = start(i)
        val e = end(i)
        val nl = text.indexOf('\n', s)
        return if (nl in s until e) nl + 1 else fallback
    }

    /** Whether the source holds the line break of the stop at token [i] (not the appended one). */
    private fun complete(i: Int): Boolean {
        val t = type(i)
        if (t == OutlineTok.END || t == OutlineTok.EOF) return false
        val nl = text.indexOf('\n', start(i))
        return nl in start(i) until end(i) && nl < ctx.virtualNewline
    }

    // ---- Grammar ----

    /** `spaceLines? KANBAN NL?`: the index of the first statement token. */
    private fun header(): Int {
        var i = 0
        if (type(0) == OutlineTok.SPACELINE) {
            i++
            while (type(i) == OutlineTok.SPACELINE || type(i) == OutlineTok.NL) i++
        }
        if (type(i) != OutlineTok.MINDMAP) {
            // Mermaid's detector takes `kanbanX`; its lexer does not.
            problem(i, "Expected 'kanban', found ${describe(i)}")
            return skip(i, i)
        }
        val keyword = i
        i++
        if (type(i) == OutlineTok.NL) {
            ctx.addStatement(start(keyword), end(i), StatementKind.HEADER, start(i) < ctx.virtualNewline)
            return i + 1
        }
        ctx.addStatement(start(keyword), end(keyword), StatementKind.HEADER, false)
        return i
    }

    /**
     * One `statement stop`, then the stop's extra `NL` and `EOF` tokens: the index after them. The
     * statement is applied to the database once its stop has been read.
     */
    private fun statement(first: Int): Int {
        var i = first
        var level = 0
        val indented = type(i) == OutlineTok.SPACELIST
        if (indented) {
            level = end(i) - start(i)
            i++
        }
        val t = type(i)
        if (t == OutlineTok.NODE_ID || t == OutlineTok.NODE_DSTART) {
            val nodeStart = start(i)
            var id: String? = null
            if (t == OutlineTok.NODE_ID) {
                id = tokenText(i)
                i++
            }
            val descr: String
            if (type(i) == OutlineTok.NODE_DSTART) {
                val opener = tokenText(i)
                i++
                if (type(i) != OutlineTok.NODE_DESCR) {
                    problem(i, "Expected the node's text after '$opener', found ${describe(i)}")
                    return skip(first, i)
                }
                descr = tokenText(i)
                i++
                if (type(i) != OutlineTok.NODE_DEND) {
                    problem(i, "Expected a closing bracket after the node's text, found ${describe(i)}")
                    return skip(first, i)
                }
                i++
            } else {
                descr = id ?: ""
            }
            val nodeEnd = end(i - 1)
            // `shapeData`: SHAPE_DATA tokens, joined. Jison drops the `}`, so blocks one after another join.
            var metadata: String? = null
            if (type(i) == OutlineTok.SHAPE_DATA_START) {
                val b = StringBuilder()
                while (isShapeData(type(i))) {
                    val k = type(i)
                    if (k == OutlineTok.SHAPE_DATA) b.append(tokenText(i))
                    if (k == OutlineTok.SHAPE_DATA_STR) b.append(lineBreaksAsBr(tokenText(i)))
                    i++
                }
                metadata = b.toString()
            }
            if (!isStop(type(i))) {
                val what = if (metadata != null) "the shape data" else "the node"
                problem(i, "Expected a line break after $what, found ${describe(i)}")
                return skip(first, i)
            }
            if (!addNode(level, id ?: descr, descr, metadata, nodeStart, nodeEnd, end(i - 1))) return skipStatement(first, i)
            return finish(first, i, StatementKind.DECLARATION)
        }
        if (t == OutlineTok.ICON || t == OutlineTok.CLASS) {
            val value = tokenText(i)
            i++
            if (!isStop(type(i))) {
                problem(i, "Expected a line break after the decoration, found ${describe(i)}")
                return skip(first, i)
            }
            if (count == 0) {
                val what = if (t == OutlineTok.ICON) "An icon" else "A class"
                ctx.problem(KanbanFamily.DECORATION_WITHOUT_NODE, "$what needs a node before it", start(first), end(i - 1))
                return skipStatement(first, i)
            }
            decorateLast(if (t == OutlineTok.ICON) value else null, if (t == OutlineTok.CLASS) value else null)
            return finish(first, i, StatementKind.STYLE)
        }
        if (indented) {
            // White space alone on a line (or before a comment).
            if (!isStop(t)) {
                problem(i, "Expected a node, found ${describe(i)}")
                return skip(first, i)
            }
            return after(i)
        }
        if (t == OutlineTok.SPACELINE) {
            // A blank line (or a comment) as a statement needs a stop after it: so Mermaid rejects a
            // blank line right after `kanban`. Lenient mode goes on with the next statement.
            if (!isStop(type(i + 1))) {
                val afterHeader = i > 0 && (type(i - 1) == OutlineTok.MINDMAP || type(i - 1) == OutlineTok.NL)
                val what = if (hasComment(i)) "a comment" else "a blank line"
                val where = if (afterHeader) "right after 'kanban'" else "before ${describe(i + 1)}"
                ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, "Mermaid does not allow $what $where", start(i), end(i))
                return if (ctx.stopped) tokens.size else i + 1
            }
            return after(i + 1)
        }
        problem(i, "Expected a node, found ${describe(i)}")
        return skip(first, i)
    }

    /** The statement from [first] ends with the stop [stop]: its span, and the index after its stop. */
    private fun finish(first: Int, stop: Int, kind: StatementKind): Int {
        ctx.addStatement(start(first), separatorEnd(stop, end(stop - 1)), kind, complete(stop))
        return after(stop)
    }

    /** A statement lenient mode leaves out after a database problem: skipped, and the index after its stop. */
    private fun skipStatement(first: Int, stop: Int): Int {
        if (ctx.stopped) return tokens.size
        ctx.addStatement(start(first), separatorEnd(stop, end(stop - 1)), StatementKind.SKIPPED, complete(stop))
        return after(stop)
    }

    /** After the stop [stop]: the `stop NL` and `stop EOF` tokens that extend it, then the next statement. */
    private fun after(stop: Int): Int {
        var i = stop + 1
        while (type(i) == OutlineTok.NL || type(i) == OutlineTok.EOF) i++
        return i
    }

    /** flow.jison's shape data string rule: each line break and the white space after it becomes `<br/>`. */
    private fun lineBreaksAsBr(s: String): String {
        if (s.indexOf('\n') < 0) return s
        val b = StringBuilder(s.length)
        var k = 0
        while (k < s.length) {
            if (s[k] == '\n') {
                b.append("<br/>")
                k++
                while (k < s.length && CharClasses.isJsSpace(s[k])) k++
            } else {
                b.append(s[k])
                k++
            }
        }
        return b.toString()
    }

    /** The node's fields its shape data sets, or why Mermaid throws (or merfolk cannot tell). */
    private class Fields(
        val label: String?,
        val ticket: String?,
        val priority: String?,
        val assigned: String?,
        val icon: String?,
        val code: DiagnosticCode?,
        val message: String?,
    )

    private fun failed(code: DiagnosticCode, message: String): Fields = Fields(null, null, null, null, null, code, message)

    /** Mermaid's kanban `addNode` reading [metadata] with js-yaml's JSON schema. */
    private fun fields(metadata: String): Fields {
        val loaded = ShapeDataYaml.load(metadata)
        if (loaded.invalid != null) return failed(DiagnosticCode.INVALID_SHAPE_DATA, "Mermaid cannot read this shape data: ${loaded.invalid}")
        val values = loaded.values
        if (values == null) {
            // A block holding one scalar, not a mapping: Mermaid reads `shape`, `label` and the rest of a
            // string, a number or a boolean, all undefined, so the node keeps its text; null throws.
            val scalar = ShapeDataYaml.scalarDocument(metadata)
                ?: return failed(DiagnosticCode.UNSUPPORTED_SYNTAX, "Shape data with ${loaded.unsupported} is not supported yet")
            if (scalar == YamlScalar.Null) return failed(DiagnosticCode.INVALID_SHAPE_DATA, "Mermaid cannot read shape data that is null")
            return Fields(null, null, null, null, null, null, null)
        }
        // A block with nothing in it is YAML's null, whose `shape` Mermaid's database reads.
        if (metadata.indexOf('\n') >= 0 && values.isEmpty()) {
            return failed(DiagnosticCode.INVALID_SHAPE_DATA, "Mermaid cannot read shape data with nothing in it")
        }
        val shape = values["shape"]
        if (shape != null && shape.truthy()) {
            if (shape !is YamlScalar.Text) return failed(DiagnosticCode.INVALID_SHAPE_DATA, "Mermaid cannot read a shape that is not text")
            for (ch in shape.value) {
                if ((ch in 'A'..'Z') || ch == '_') {
                    return failed(DiagnosticCode.UNKNOWN_SHAPE, "No such shape: ${shape.value}. Shape names should be lowercase.")
                }
            }
        }
        val texts = arrayOfNulls<String>(5)
        val keys = arrayOf("label", "ticket", "priority", "assigned", "icon")
        for (k in keys.indices) {
            val v = values[keys[k]] ?: continue
            if (!v.truthy()) continue
            texts[k] = when (v) {
                is YamlScalar.Text -> v.value
                is YamlScalar.Number -> JsNumber.string(v.value)
                is YamlScalar.Bool -> "true"
                else -> return failed(DiagnosticCode.UNSUPPORTED_SYNTAX, "Shape data with a '${keys[k]}' that merfolk cannot read is not supported yet")
            }
        }
        return Fields(texts[0], texts[1], texts[2], texts[3], texts[4], null, null)
    }

    /**
     * The kanban database's addNode: false (and a problem) when the shape data does not load, a node
     * comes after a misplaced card, or a limit stops the parse.
     */
    private fun addNode(level: Int, id: String, descr: String, metadata: String?, nodeStart: Int, nodeEnd: Int, statementEnd: Int): Boolean {
        var f: Fields? = null
        if (metadata != null) {
            val read = fields(metadata)
            if (read.code != null) {
                ctx.problem(read.code, read.message ?: "", nodeEnd, maxOf(nodeEnd, statementEnd))
                return false
            }
            f = read
        }
        val wrong = misplaced
        if (wrong != null) {
            ctx.problem(
                KanbanFamily.CARD_WITHOUT_COLUMN,
                "'${ctx.quote(LabelText.oneLine(wrong))}' is indented less than the first column, so Mermaid rejects the nodes after it",
                nodeStart, nodeEnd,
            )
            if (ctx.stopped) return false
            // Lenient: warned once; the board goes on.
            misplaced = null
        }
        if (ctx.overLimit(count, ctx.limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "nodes", nodeStart, nodeEnd)) return false
        val isColumn = columns.isEmpty() || level == columnLevel
        if (columns.isEmpty()) columnLevel = level
        val prefix = if (isColumn) "column:" else "card:"
        // `column:<id>` or `card:<id>`, then `#2`, `#3`, … for a repeat; an id may itself end in `#<n>`,
        // so the counter is raised past element ids earlier nodes have, and each id is unique.
        val key = prefix + id
        var seen = (idCount[key] ?: 0) + 1
        var elementId = if (seen == 1) key else "$key#$seen"
        while (!elementIds.add(elementId)) {
            seen++
            elementId = "$key#$seen"
        }
        idCount[key] = seen
        val label = f?.label ?: descr
        val drawn = MarkdownLabel.parse(MermaidLexing.breakLines(MermaidLexing.jsTrim(label)), ctx.control)
        val item = KanbanItem(
            id, elementId, label, drawn.text, drawn.spans, level, f?.ticket, f?.priority, f?.assigned, f?.icon, null,
            ctx.range(nodeStart, nodeEnd),
        )
        count++
        if (isColumn) {
            columns.add(item)
            cards.add(ArrayList())
        } else {
            cards[cards.size - 1].add(item)
            if (level < columnLevel) misplaced = label
        }
        return true
    }

    /** The kanban database's decorateNode: the node added last gets the icon or the class. */
    private fun decorateLast(icon: String?, cssClass: String?) {
        val last = cards.size - 1
        val list = cards[last]
        if (list.isNotEmpty() && lastWasCard) {
            val n = list[list.size - 1]
            list[list.size - 1] = n.decorated(icon ?: n.icon, cssClass ?: n.cssClass)
        } else {
            val n = columns[last]
            columns[last] = n.decorated(icon ?: n.icon, cssClass ?: n.cssClass)
        }
    }

    /** Whether the node added last is a card (else a column). */
    private val lastWasCard: Boolean
        get() = cards.isNotEmpty() && cards[cards.size - 1].isNotEmpty()

    private fun model(reader: ConfigReader?, section: KanbanConfigSection): KanbanModel {
        val out = ArrayList<KanbanColumn>(columns.size)
        for (k in columns.indices) out.add(KanbanColumn(columns[k], cards[k]))
        return KanbanModel(
            out, reader?.title, reader?.themeVariables() ?: emptyList(), section.sectionWidth ?: KanbanModel.DEFAULT_SECTION_WIDTH,
            section.ticketBaseUrl ?: "",
        )
    }
}
