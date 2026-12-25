package com.makeramen.merfolk.core

// The state diagram parser: internal. The grammar of Mermaid 12.2.0's stateDiagram.jison and what its
// StateDB does with the statements (stateDb.ts: docTranslator, extract; dataFetcher.ts: the nodes and
// edges getData() hands the renderer), ported from packages/mermaid/src/diagrams/state/ (MIT, Copyright
// (c) 2014-2022 Knut Sveidqvist). Recursion on the input's nesting is replaced by explicit stacks.
// Port changes line by line to StateParser.swift.
//
// Mermaid's quirks are kept, since its renderer draws them: classes, styles and `classDef`s count only at
// the top level (`extract` reads the root document only), `A:::c` alone gives no class (only in a
// transition), a state a note names first has no shape, `classDef default` does not parse, a `--` that
// ends a composite's last region makes no regions, and so on (conformance/README.md, state parser choices).

/** A parsed statement, as the grammar's actions build it (the objects StateDB walks). */
internal sealed class StateStmt

/**
 * `{stmt: 'state'}`: [description] is null where Mermaid's is falsy, a one-item list for a string, and the
 * list itself for `state "a" as b:c`'s array ([descriptionArray]).
 */
internal class SState(
    var id: String,
    var type: String?,
    var description: List<String>?,
    var descriptionArray: Boolean,
    var doc: ArrayList<StateStmt>?,
    var note: SNote?,
    val classes: List<String>?,
    val start: Int,
    val end: Int,
) : StateStmt() {
    /** docTranslator's `start`: true for `[*]` on the left, false on the right, null otherwise. */
    var startFlag: Boolean? = null
}

internal class SNote(val position: String, val text: String)

internal class SRelation(val state1: SState, val state2: SState, val description: String?, val start: Int, val end: Int) : StateStmt()

internal class SClassDef(val id: String, val classes: String, val start: Int, val end: Int) : StateStmt()

internal class SStyle(val id: String, val styleClass: String, val start: Int, val end: Int) : StateStmt()

internal class SApplyClass(val id: String, val styleClass: String) : StateStmt()

internal class SDirection(val value: String) : StateStmt()

internal class SClick(val state: SState, val url: String, val tooltip: String) : StateStmt()

/** A statement the grammar keeps as text and StateDB ignores (`hide empty description`, `scale`, a bare `state x`, a floating note, accessibility). */
internal object SOther : StateStmt()

internal class StateParser(private val ctx: ParseContext) {
    private val text = ctx.text
    private val n = text.length
    private val lexer = StateLexer(text)
    private var ahead: StateToken? = null

    // A line that the next text may still turn into one token (MermaidLexing.heldWordEnd: Mermaid's
    // `.*direction\s+(TB|BT|RL|LR)`, `accTitle\s*":"` and `accDescr\s*[:{]` match across line breaks, so
    // `direction L` is two states until an `R` makes it a direction). The statements ending on it, from
    // [heldStart] to [heldEnd], stay incomplete; [heldEnd] is -1 for none.
    private val heldEnd: Int = ctx.heldWordEnd()
    private val heldStart: Int

    init {
        // A statement is complete once the next token on its line is in the source (`A --> B` then
        // ` C`, `[*]` then ` -`), so any later character may complete one: every parse is held.
        ctx.held = true
        var h = heldEnd - 1
        while (h >= 0 && text[h] != '\n') h--
        heldStart = h + 1
    }

    /** Whether a statement whose content ends at [contentEnd] ends on the held line. */
    private fun held(contentEnd: Int): Boolean = heldEnd >= 0 && contentEnd > heldStart && contentEnd <= heldEnd

    // The open composite states, innermost last.
    private val blocks = ArrayList<Block>()
    private val rootDoc = ArrayList<StateStmt>()
    private var dividerCount = 0
    private var accTitle: String? = null
    private var accDescr: String? = null

    // Limits: an upper bound on the nodes the statements make, the transitions and note lines, composite
    // states and regions, and their nesting.
    private val namedStates = HashSet<String>() // lookup only, never iterated
    private var otherNodes = 0
    private var edgeCount = 0
    private var groupCount = 0

    private class Block(val state: SState, val doc: ArrayList<StateStmt>, val start: Int, val depth: Int) {
        var regioned = false

        /** The deepest level of this composite or of the composites and regions closed inside it. */
        var deepest = depth
    }

    fun parse(): ParseResult {
        val reader = ctx.readConfig(StateFamily.configSection())
        if (ctx.stopped) return ctx.result(null)
        if (!header()) return ctx.result(null)
        statements()
        if (ctx.rejected) return ctx.result(null)
        // A limit stopped lenient mode: the model holds the statements before, open composite states closed.
        while (blocks.isNotEmpty()) add(blocks.removeAt(blocks.size - 1).state)
        val model = StateDb(ctx, rootDoc, accTitle, accDescr, reader).build() ?: return ctx.result(null)
        return ctx.result(model)
    }

    // ---- Tokens ----

    private fun peek(): StateToken {
        val a = ahead
        if (a != null) return a
        val t = lexer.next()
        lexed++
        ahead = t
        return t
    }

    // Tokens lexed, and how many of them the work budget has been charged for.
    private var lexed = 0L
    private var charged = 0L

    private fun take(): StateToken {
        val t = peek()
        ahead = null
        return t
    }

    // ---- Header ----

    /** `start: NL* SD document`. False when parsing cannot go on. */
    private fun header(): Boolean {
        while (peek().type == StateTok.NL) take()
        val t = peek()
        if (t.type == StateTok.SD) {
            take()
            val nl = indexOfNewline(t.start, t.end)
            val end = if (nl >= 0) nl + 1 else t.end
            ctx.addStatement(t.start, end, StatementKind.HEADER, t.end <= ctx.virtualNewline)
            return true
        }
        val lineEnd = MermaidLexing.lineEnd(text, t.start)
        val word = text.substring(t.start, if (lineEnd < ctx.virtualNewline) lineEnd else ctx.virtualNewline)
        ctx.problem(
            DiagnosticCode.UNEXPECTED_TOKEN,
            "Expected a 'stateDiagram' or 'stateDiagram-v2' header; found '${ctx.quote(word)}'",
            t.start, if (lineEnd > t.start) lineEnd else t.end,
        )
        if (ctx.stopped) return false
        skipBad(t)
        return true
    }

    // ---- Statements ----

    private fun statements() {
        while (!ctx.stopped) {
            // One unit per token lexed since the last step, plus one for the step, and the text read.
            if (!ctx.step(lexer.position, lexed - charged + 1)) return
            charged = lexed
            val t = peek()
            when (t.type) {
                StateTok.EOF -> {
                    closeUnclosed()
                    return
                }
                StateTok.NL -> take()
                StateTok.STRUCT_STOP -> closeBlock(take())
                else -> statement(t)
            }
        }
    }

    private fun currentDoc(): ArrayList<StateStmt> = if (blocks.isEmpty()) rootDoc else blocks[blocks.size - 1].doc

    /** One statement starting at [t] (not yet taken). */
    private fun statement(t: StateToken) {
        val start = statementStart(t)
        when (t.type) {
            StateTok.CLASSDEF -> {
                take()
                val id = expect(StateTok.CLASSDEF_ID, "a class name") ?: return fail(start)
                val opts = expect(StateTok.CLASSDEF_STYLEOPTS, "styles") ?: return fail(start)
                checkStyles(opts.value, opts.start, StateStyles::removeFirstSemicolon)
                add(SClassDef(MermaidLexing.jsTrim(id.value), MermaidLexing.jsTrim(opts.value), start, opts.end))
                finish(start, opts.end, StatementKind.STYLE)
            }
            StateTok.STYLE -> {
                take()
                val ids = expect(StateTok.STYLE_IDS, "state ids") ?: return fail(start)
                val opts = expect(StateTok.STYLEDEF_STYLEOPTS, "styles") ?: return fail(start)
                checkStyles(opts.value, opts.start, StateStyles::removeSemicolons)
                add(SStyle(MermaidLexing.jsTrim(ids.value), MermaidLexing.jsTrim(opts.value), start, opts.end))
                finish(start, opts.end, StatementKind.STYLE)
            }
            StateTok.CLASS -> {
                take()
                val ids = expect(StateTok.CLASSENTITY_IDS, "state ids") ?: return fail(start)
                val cls = expect(StateTok.STYLECLASS, "a class name") ?: return fail(start)
                add(SApplyClass(MermaidLexing.jsTrim(ids.value), MermaidLexing.jsTrim(cls.value)))
                finish(start, cls.end, StatementKind.STYLE)
            }
            StateTok.ID, StateTok.EDGE_STATE -> idStatementLine(start)
            StateTok.HIDE_EMPTY -> {
                take()
                add(SOther)
                finish(start, t.end, StatementKind.SETTING)
            }
            StateTok.SCALE -> {
                take()
                val w = expect(StateTok.WIDTH, "a width") ?: return fail(start)
                add(SOther)
                finish(start, w.end, StatementKind.SETTING)
            }
            StateTok.COMPOSIT_STATE -> {
                take()
                if (peek().type == StateTok.STRUCT_START) {
                    val open = take()
                    openBlock(SState(t.value, "default", null, false, null, null, null, start, open.end), start, open.end)
                } else {
                    add(SOther)
                    finish(start, t.end, StatementKind.DECLARATION)
                }
            }
            StateTok.STATE_DESCR -> {
                take()
                expect(StateTok.AS, "'as'") ?: return fail(start)
                val id = expect(StateTok.ID, "a state id") ?: return fail(start)
                if (peek().type == StateTok.STRUCT_START) {
                    val open = take()
                    // `{ stmt: 'state', id: $3, type: 'default', description: $1, doc: $5 }`: untrimmed.
                    val d = if (t.value.isEmpty()) null else listOf(t.value)
                    openBlock(SState(id.value, "default", d, false, null, null, null, start, open.end), start, open.end)
                    return
                }
                val description = MermaidLexing.jsTrim(t.value)
                val colon = id.value.indexOf(':')
                val s = if (colon >= 0) {
                    // `id.split(':')`: the id is the first part, the description the description and the second part.
                    val parts = id.value.split(":")
                    SState(parts[0], "default", listOf(description, parts[1]), true, null, null, null, start, id.end)
                } else {
                    SState(id.value, "default", if (description.isEmpty()) null else listOf(description), false, null, null, null, start, id.end)
                }
                if (!countState(s.id, start, id.end)) return
                add(s)
                finish(start, id.end, StatementKind.DECLARATION)
            }
            StateTok.FORK, StateTok.JOIN, StateTok.CHOICE -> {
                take()
                val type = if (t.type == StateTok.FORK) "fork" else if (t.type == StateTok.JOIN) "join" else "choice"
                if (!countState(t.value, start, t.end)) return
                add(SState(t.value, type, null, false, null, null, null, start, t.end))
                finish(start, t.end, StatementKind.DECLARATION)
            }
            StateTok.CONCURRENT -> {
                take()
                if (!countOther(2, start, t.end)) return
                val b = if (blocks.isEmpty()) null else blocks[blocks.size - 1]
                if (b != null && !b.regioned) {
                    // The regions are groups inside the composite: one level more for it and for every
                    // composite already closed inside it, which a region will hold, and up to two groups.
                    if (b.deepest + 1 > ctx.limits.maxSubgraphDepth) {
                        ctx.fatal(DiagnosticCode.SUBGRAPHS_TOO_DEEP, "Composite state '${ctx.quote(b.state.id)}' would be nested more than ${ctx.limits.maxSubgraphDepth} deep", b.start, b.start, ctx.mode == ParseMode.STRICT)
                        return
                    }
                    b.regioned = true
                    b.deepest++
                }
                if (!countGroups(1, start, t.end)) return
                dividerCount++
                add(SState("divider-id-$dividerCount", "divider", null, false, null, null, null, start, t.end))
                finish(start, t.end, StatementKind.DIVIDER)
            }
            StateTok.NOTE -> note(start)
            StateTok.DIRECTION_TB, StateTok.DIRECTION_BT, StateTok.DIRECTION_RL, StateTok.DIRECTION_LR -> {
                take()
                val value = when (t.type) {
                    StateTok.DIRECTION_TB -> "TB"
                    StateTok.DIRECTION_BT -> "BT"
                    StateTok.DIRECTION_RL -> "RL"
                    else -> "LR"
                }
                add(SDirection(value))
                finish(start, t.end, StatementKind.DIRECTION)
            }
            StateTok.ACC_TITLE -> {
                take()
                val v = expect(StateTok.ACC_TITLE_VALUE, "a title") ?: return fail(start)
                accTitle = MermaidLexing.accTitle(MermaidLexing.jsTrim(v.value))
                add(SOther)
                finish(start, v.end, StatementKind.ACCESSIBILITY)
            }
            StateTok.ACC_DESCR -> {
                take()
                val v = expect(StateTok.ACC_DESCR_VALUE, "a description") ?: return fail(start)
                accDescr = MermaidLexing.accDescription(MermaidLexing.jsTrim(v.value))
                add(SOther)
                finish(start, v.end, StatementKind.ACCESSIBILITY)
            }
            StateTok.ACC_DESCR_MULTILINE_VALUE -> {
                take()
                accDescr = MermaidLexing.accDescription(MermaidLexing.jsTrim(t.value))
                add(SOther)
                if (t.closed) {
                    finish(start, t.end + 1, StatementKind.ACCESSIBILITY)
                } else {
                    ctx.addStatement(start, t.end, StatementKind.ACCESSIBILITY, false)
                }
            }
            StateTok.CLICK -> click(start)
            else -> {
                take()
                unexpected(t, "a statement")
                if (!ctx.stopped) skipBad(t)
            }
        }
    }

    /** Where the statement that [t] begins starts: before the `state` or `accDescr {` its lexer rule skipped. */
    private fun statementStart(t: StateToken): Int = when (t.type) {
        StateTok.COMPOSIT_STATE, StateTok.STATE_DESCR, StateTok.FORK, StateTok.JOIN, StateTok.CHOICE, StateTok.NOT_ONE_WORD ->
            if (lexer.stateKeywordAt in 0..t.start) lexer.stateKeywordAt else t.start
        StateTok.ACC_DESCR_MULTILINE_VALUE -> if (lexer.accDescrBlockAt in 0..t.start) lexer.accDescrBlockAt else t.start
        else -> t.start
    }

    /** `idStatement`, `idStatement DESCR`, `idStatement '-->' idStatement` and `idStatement '-->' idStatement DESCR`. */
    private fun idStatementLine(start: Int) {
        val first = idStatement() ?: return fail(start)
        val next = peek()
        if (next.type == StateTok.DESCR) {
            take()
            first.description = nonEmpty(trimColon(next.value))
            if (!countState(first.id, first.start, first.end)) return
            add(first)
            finish(start, next.end, StatementKind.DECLARATION)
            return
        }
        if (next.type != StateTok.ARROW) {
            if (!countState(first.id, first.start, first.end)) return
            add(first)
            finish(start, first.end, StatementKind.DECLARATION)
            return
        }
        take()
        val second = idStatement() ?: return fail(start)
        var end = second.end
        var description: String? = null
        if (peek().type == StateTok.DESCR) {
            val d = take()
            description = trimColon(d.value)
            end = d.end
        }
        if (!countState(first.id, first.start, first.end) || !countState(second.id, second.start, second.end)) return
        if (ctx.overLimit(edgeCount, ctx.limits.maxEdges, DiagnosticCode.TOO_MANY_EDGES, "transitions", start, end)) return
        edgeCount++
        add(SRelation(first, second, description, start, end))
        finish(start, end, StatementKind.GRAPH)
    }

    /** `ID`, `EDGE_STATE`, `ID ::: ID`, `EDGE_STATE ::: ID`; null (reported) when it is none of these. */
    private fun idStatement(): SState? {
        val t = peek()
        if (t.type != StateTok.ID && t.type != StateTok.EDGE_STATE) {
            take()
            unexpected(t, "a state id")
            return null
        }
        take()
        val id = MermaidLexing.jsTrim(t.value)
        if (peek().type != StateTok.STYLE_SEPARATOR) return SState(id, "default", null, false, null, null, null, t.start, t.end)
        take()
        val cls = peek()
        if (cls.type != StateTok.ID) {
            take()
            unexpected(cls, "a class name after ':::'")
            return null
        }
        take()
        return SState(id, "default", null, false, null, null, listOf(MermaidLexing.jsTrim(cls.value)), t.start, cls.end)
    }

    /** `note notePosition ID NOTE_TEXT` and the floating `note NOTE_TEXT AS ID`, which Mermaid keeps as text. */
    private fun note(start: Int) {
        take()
        val t = peek()
        if (t.type == StateTok.NOTE_TEXT) {
            take()
            expect(StateTok.AS, "'as'") ?: return fail(start)
            val id = expect(StateTok.ID, "a note id") ?: return fail(start)
            add(SOther)
            finish(start, id.end, StatementKind.NOTE)
            return
        }
        if (t.type != StateTok.LEFT_OF && t.type != StateTok.RIGHT_OF) {
            take()
            unexpected(t, "'left of', 'right of' or a quoted note")
            return fail(start)
        }
        take()
        val id = expect(StateTok.ID, "a state id") ?: return fail(start)
        val body = peek()
        if (body.type != StateTok.NOTE_TEXT) {
            take()
            if (body.type == StateTok.UNRECOGNIZED && lexer.condition == StateLexer.NOTE_TEXT) {
                // Neither `: text` nor lines ending at `end note`: the note runs to the end of the input.
                ctx.problem(DiagnosticCode.UNTERMINATED, "A note is not closed with 'end note' before the end of the input", start, ctx.virtualNewline)
                if (ctx.stopped) return
                ctx.addStatement(start, ctx.virtualNewline, StatementKind.SKIPPED, false)
                lexer.recover(n, blocks.size)
                ahead = null
                return
            }
            unexpected(body, "the note's text")
            return fail(start)
        }
        take()
        val stateId = MermaidLexing.jsTrim(id.value)
        if (!countState(stateId, id.start, id.end) || !countOther(2, start, body.end)) return
        if (ctx.overLimit(edgeCount, ctx.limits.maxEdges, DiagnosticCode.TOO_MANY_EDGES, "transitions", start, body.end)) return
        edgeCount++
        val noteNode = SState(stateId, null, null, false, null, SNote(MermaidLexing.jsTrim(t.value), MermaidLexing.jsTrim(body.value)), null, start, body.end)
        add(noteNode)
        finish(start, body.end, StatementKind.NOTE)
    }

    /** `CLICK idStatement STRING STRING NL` and `CLICK idStatement HREF STRING NL`. */
    private fun click(start: Int) {
        take()
        val state = idStatement() ?: return fail(start)
        val a = peek()
        val url: String
        val tooltip: String
        var end: Int
        if (a.type == StateTok.STRING) {
            take()
            val b = expect(StateTok.STRING, "a tooltip string") ?: return fail(start)
            url = a.value
            tooltip = b.value
            end = b.end
        } else if (a.type == StateTok.HREF) {
            take()
            val b = expect(StateTok.STRING, "a URL string") ?: return fail(start)
            url = b.value
            tooltip = ""
            end = b.end
        } else {
            take()
            unexpected(a, "a URL string or 'href'")
            return fail(start)
        }
        val nl = peek()
        if (nl.type != StateTok.NL) {
            take()
            unexpected(nl, "the end of the line")
            return fail(start)
        }
        add(SClick(state, url, tooltip))
        finish(start, end, StatementKind.CLICK)
    }

    // ---- Composite states ----

    private fun openBlock(state: SState, start: Int, end: Int) {
        // A composite inside one with regions is inside a region too: one level more.
        val parent = if (blocks.isEmpty()) null else blocks[blocks.size - 1]
        val depth = if (parent == null) 1 else parent.depth + (if (parent.regioned) 2 else 1)
        if (depth > ctx.limits.maxSubgraphDepth) {
            ctx.fatal(DiagnosticCode.SUBGRAPHS_TOO_DEEP, "Composite state '${ctx.quote(MermaidLexing.jsTrim(state.id))}' would be nested more than ${ctx.limits.maxSubgraphDepth} deep", start, end, ctx.mode == ParseMode.STRICT)
            return
        }
        if (!countState(MermaidLexing.jsTrim(state.id), start, end)) return
        if (!countGroups(1, start, end)) return
        val doc = ArrayList<StateStmt>()
        state.doc = doc
        blocks.add(Block(state, doc, start, depth))
        finish(start, end, StatementKind.SUBGRAPH)
    }

    private fun closeBlock(t: StateToken) {
        if (blocks.isEmpty()) {
            // The lexer only gives `}` inside a composite state; at the top level it is an id.
            unexpected(t, "a statement")
            if (!ctx.stopped) skipBad(t)
            return
        }
        val b = blocks.removeAt(blocks.size - 1)
        if (blocks.isNotEmpty()) {
            val parent = blocks[blocks.size - 1]
            parent.deepest = maxOf(parent.deepest, b.deepest)
        }
        add(b.state)
        finish(t.start, t.end, StatementKind.END)
    }

    /** At the end of the input: each open composite state is an error (Mermaid rejects); lenient mode closes them. */
    private fun closeUnclosed() {
        if (blocks.isEmpty()) return
        val b = blocks[0]
        ctx.problem(
            DiagnosticCode.UNTERMINATED,
            "Composite state '${ctx.quote(MermaidLexing.jsTrim(b.state.id))}' is not closed with '}' before the end of the input",
            b.start, ctx.virtualNewline,
        )
        if (ctx.stopped) return
        while (blocks.isNotEmpty()) {
            val inner = blocks.removeAt(blocks.size - 1)
            add(inner.state)
        }
    }

    // ---- Limits ----

    /** Counts a named state (or one more `[*]`); false (reported) past [Limits.maxNodes]. */
    private fun countState(id: String, start: Int, end: Int): Boolean {
        val key = MermaidLexing.jsTrim(id)
        if (key != "[*]" && namedStates.contains(key)) return true
        if (ctx.overLimit(namedStates.size + otherNodes, ctx.limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "states", start, end)) return false
        if (key == "[*]") otherNodes++ else namedStates.add(key)
        return true
    }

    /** Counts [k] nodes that are not named states (a note and its group, a region); false (reported) past the limit. */
    private fun countOther(k: Int, start: Int, end: Int): Boolean {
        if (ctx.overLimit(namedStates.size + otherNodes + k - 1, ctx.limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "states", start, end)) return false
        otherNodes += k
        return true
    }

    /** Counts [k] composite states or regions; false (reported) past [Limits.maxSubgraphs]. */
    private fun countGroups(k: Int, start: Int, end: Int): Boolean {
        if (groupCount + k > ctx.limits.maxSubgraphs) {
            ctx.fatal(DiagnosticCode.TOO_MANY_SUBGRAPHS, "More than ${ctx.limits.maxSubgraphs} composite states and regions", start, end, ctx.mode == ParseMode.STRICT)
            return false
        }
        groupCount += k
        return true
    }

    // ---- Helpers ----

    private fun add(s: StateStmt) {
        currentDoc().add(s)
    }

    /** grammar's trimColon. */
    private fun trimColon(s: String): String = if (s.startsWith(":")) MermaidLexing.jsTrim(s.substring(1)) else MermaidLexing.jsTrim(s)

    private fun nonEmpty(s: String): List<String>? = if (s.isEmpty()) null else listOf(s)

    /** The next token, taken, if it is [type]; else null, reported. */
    private fun expect(type: StateTok, what: String): StateToken? {
        val t = peek()
        if (t.type == type) return take()
        take()
        unexpected(t, what)
        return null
    }

    private fun unexpected(t: StateToken, what: String) {
        when (t.type) {
            StateTok.UNRECOGNIZED -> ctx.problem(DiagnosticCode.UNRECOGNIZED_TEXT, "Unrecognized text '${ctx.quote(t.value)}'", t.start, t.end)
            StateTok.NOT_ONE_WORD -> ctx.problem(StateFamily.STATE_NAME_NOT_ONE_WORD, "State name must be a single word. Found: '${ctx.quote(t.value)}'", t.start, t.end)
            StateTok.EOF -> ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, "Unexpected end of input; expected $what", t.start, t.start)
            StateTok.NL -> ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, "Unexpected end of line; expected $what", t.start, t.start)
            else -> ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, "Unexpected '${ctx.quote(t.value)}'; expected $what", t.start, t.end)
        }
    }

    /** After a reported problem in a statement from [start]: in lenient mode, skip the rest of its line. */
    private fun fail(start: Int) {
        if (ctx.stopped) return
        skipFrom(start, lexer.position)
    }

    /** Lenient mode: skips the line [t] is on, as one skipped statement. */
    private fun skipBad(t: StateToken) {
        skipFrom(t.start, t.end)
    }

    private fun skipFrom(start: Int, reached: Int) {
        val from = if (reached > start) reached - 1 else start
        val lineEnd = lexer.lineEndFrom(if (from > start) from else start)
        val complete = lineEnd < ctx.virtualNewline && !held(minOf(lineEnd, heldEnd))
        val end = if (lineEnd < n) lineEnd + 1 else lineEnd
        ctx.addStatement(start, end, StatementKind.SKIPPED, complete)
        lexer.recover(lineEnd, blocks.size)
        ahead = null
    }

    /**
     * The statement from [start] whose last token ends at [lastEnd]: its span runs through its separator,
     * the newline after it, and it is complete when the source holds that newline (or, with no newline
     * before the next token, when that token is in the source), unless it ends on the held line.
     */
    private fun finish(start: Int, lastEnd: Int, kind: StatementKind) {
        val la = peek()
        val free = !held(lastEnd)
        if (la.type == StateTok.NL && la.start >= lastEnd) {
            ctx.addStatement(start, la.start + 1, kind, la.start < ctx.virtualNewline && free)
            return
        }
        val nl = indexOfNewline(lastEnd, if (la.start > lastEnd) la.start else lastEnd)
        if (nl >= 0) {
            ctx.addStatement(start, nl + 1, kind, nl < ctx.virtualNewline && free)
            return
        }
        ctx.addStatement(start, lastEnd, kind, la.type != StateTok.EOF && la.start < ctx.virtualNewline && free)
    }

    private fun indexOfNewline(from: Int, to: Int): Int {
        var i = from
        while (i < to && i < n) {
            if (text[i] == '\n') return i
            i++
        }
        return -1
    }

    /**
     * `MF4002` for each `style` or `classDef` declaration merfolk cannot draw, as the flowchart parser
     * warns. Each is checked as StateDB stores it: [stored] drops its `;`, as it does there.
     */
    private fun checkStyles(opts: String, at: Int, stored: (String) -> String) {
        var start = 0
        while (start <= opts.length) {
            var comma = opts.indexOf(',', start)
            if (comma < 0) comma = opts.length
            val declaration = opts.substring(start, comma)
            val problem = ElementStyles.problem(stored(declaration))
            if (problem != null) ctx.warning(DiagnosticCode.INVALID_STYLE_VALUE, problem, at + start, at + comma)
            start = comma + 1
        }
    }
}

/**
 * Mermaid's StateDB after the parse: docTranslator (start and end states named after their scope, `--`
 * regions made groups), `extract` (the top level's states, classes, styles, `classDef`s and links) and
 * `dataFetcher` (the nodes and edges), into the model.
 */
internal class StateDb(
    private val ctx: ParseContext,
    private val rootDoc: ArrayList<StateStmt>,
    private val accTitle: String?,
    private val accDescr: String?,
    private val reader: ConfigReader?,
) {
    private val root = SState("root", "default", null, false, rootDoc, null, null, 0, 0)

    // A stream never changes these names: see [StateNode.elementId]. A start or end state is named
    // after its scope's [scopeNames] entry: a composite state's first region names its start and end
    // states as the composite does, so they keep their names when a `--` makes the regions.
    private val stableNames = HashMap<String, String>() // lookup only, never iterated
    private val scopeNames = HashMap<String, String>() // lookup only, never iterated
    private var generated = 0

    private class DbState {
        val classes = ArrayList<String>()
        var styles: List<String> = emptyList()

        /** [classes] joined with spaces, made once (every visit of the state reads it), and whether it is more than white space. */
        var joined: String? = null
        var styled = false
    }

    private val states = HashMap<String, DbState>() // lookup only, never iterated
    private val classDefNames = ArrayList<String>()
    private val classDefs = HashMap<String, Pair<ArrayList<String>, ArrayList<String>>>() // lookup only
    private val links = ArrayList<StateLink>()

    /** dataFetcher's nodeDb entry. */
    private class Draft(val id: String, var shape: StateShape?, var description: ArrayList<String>, var isArray: Boolean, var cssClasses: String, val cssStyles: List<String>) {
        var group = false
        var dir: String? = null
        var colorIndex: Int? = null
    }

    /** A node of getData(), as insertOrUpdateNode merges them. */
    private class Out(val id: String) {
        var shape: StateShape? = null
        var label: List<String> = emptyList()

        // Or the label is the first [labelSize] descriptions of the draft [labelSource]: dataFetcher
        // copies the descriptions at every visit, and keeping how many there were instead makes a state
        // described thousands of times linear. Each visit of a state changes only its own draft, before
        // its node is updated, so the draft holds them still when [labels] makes them [label].
        var labelSource: Draft? = null
        var labelSize = 0
        var labelArray = false
        var cssClasses = ""
        var cssStyles: List<String> = emptyList()
        var dir: String? = null
        var type: String? = null
        var isGroup = false
        var colorIndex: Int? = null
        var parentId: String? = null
        var position: String? = null
        var noteFor: String? = null
        var start = 0
        var end = 0
    }

    private class EdgeOut(val id: String, val from: String, val to: String, val label: String?, val isNote: Boolean, val start: Int, val end: Int)

    private val drafts = HashMap<String, Draft>() // lookup only, never iterated
    private val outs = ArrayList<Out>()
    private val outIndex = HashMap<String, Int>() // lookup only, never iterated
    private val edges = ArrayList<EdgeOut>()
    private var graphItemCount = 0
    private var nextColorIndex = 0
    private val containerColor = HashMap<String, Int?>() // lookup only, never iterated

    fun build(): StateModel? {
        translate()
        extract()
        // The work budget stopped extract (a limit may have stopped the statements already, which leaves a model).
        if (ctx.rejected) return null
        fetch()
        if (!ctx.charge(outs.size.toLong() + edges.size.toLong())) return null
        return model()
    }

    // ---- docTranslator ----

    private class Visit(val parent: SState, val node: StateStmt, val first: Boolean)

    private fun translate() {
        val stack = ArrayList<Visit>()
        stack.add(Visit(root, root, true))
        while (stack.isNotEmpty()) {
            val v = stack.removeAt(stack.size - 1)
            val node = v.node
            if (node is SRelation) {
                stack.add(Visit(v.parent, node.state2, false))
                stack.add(Visit(v.parent, node.state1, true))
                continue
            }
            if (node !is SState) continue
            if (node !== root) {
                if (node.id == "[*]") {
                    startOrEnd(v, node)
                } else {
                    node.id = MermaidLexing.jsTrim(node.id)
                }
            }
            val doc = node.doc ?: continue
            // Concurrency: the statements between `--` lines become regions, each a divider state.
            val regions = ArrayList<SState>()
            var current = ArrayList<StateStmt>()
            val chunks = ArrayList<ArrayList<StateStmt>>()
            for (stmt in doc) {
                if (stmt is SState && stmt.type == "divider") {
                    regions.add(stmt)
                    chunks.add(current)
                    current = ArrayList()
                } else {
                    current.add(stmt)
                }
            }
            if (regions.isNotEmpty() && current.isNotEmpty()) {
                val replaced = ArrayList<StateStmt>()
                for (k in regions.indices) {
                    regions[k].doc = chunks[k]
                    replaced.add(regions[k])
                }
                generated++
                val last = SState("id-region-$generated", "divider", null, false, current, null, null, node.start, node.end)
                replaced.add(last)
                node.doc = replaced
                for (k in replaced.indices) {
                    val r = replaced[k] as SState
                    stableNames[r.id] = stable(node.id) + "/region-" + (k + 1)
                    scopeNames[r.id] = if (k == 0) stable(node.id) else stable(node.id) + "/region-" + (k + 1)
                }
            }
            val children = node.doc ?: continue
            for (k in children.indices.reversed()) stack.add(Visit(node, children[k], true))
        }
        // Mermaid translates the root document again (getRootDocV2, from extract and getData): an id that
        // is `[*]` only once the first pass trimmed it (`state "w" as [*] {`, or with white space after
        // it) becomes its scope's start or end state then. The regions are split already, and a second
        // split leaves them as they are; other ids are trimmed already.
        stack.add(Visit(root, root, true))
        while (stack.isNotEmpty()) {
            val v = stack.removeAt(stack.size - 1)
            val node = v.node
            if (node is SRelation) {
                stack.add(Visit(v.parent, node.state2, false))
                stack.add(Visit(v.parent, node.state1, true))
                continue
            }
            if (node !is SState) continue
            if (node !== root && node.id == "[*]") startOrEnd(v, node)
            val children = node.doc ?: continue
            for (k in children.indices.reversed()) stack.add(Visit(node, children[k], true))
        }
    }

    /** docTranslator's `[*]`: named after its scope, a start state where it comes first, else an end state. */
    private fun startOrEnd(v: Visit, node: SState) {
        node.id = v.parent.id + if (v.first) "_start" else "_end"
        node.startFlag = v.first
        if (!stableNames.containsKey(node.id)) stableNames[node.id] = scope(v.parent.id) + if (v.first) "_start" else "_end"
    }

    private fun stable(id: String): String = stableNames[id] ?: id

    private fun scope(id: String): String = scopeNames[id] ?: stable(id)

    // ---- extract ----

    private fun extract() {
        for (item in rootDoc) {
            if (ctx.rejected) return
            when (item) {
                is SState -> addState(MermaidLexing.jsTrim(item.id))
                is SRelation -> {
                    addRelationEnd(item.state1)
                    addRelationEnd(item.state2)
                }
                is SClassDef -> addStyleClass(MermaidLexing.jsTrim(item.id), item.classes)
                is SStyle -> handleStyleDef(item)
                is SApplyClass -> setCssClass(MermaidLexing.jsTrim(item.id), item.styleClass)
                is SClick -> links.add(StateLink(item.state.id, item.url, item.tooltip))
                else -> {}
            }
        }
    }

    private fun addState(id: String): DbState {
        val existing = states[id]
        if (existing != null) return existing
        val s = DbState()
        states[id] = s
        return s
    }

    private fun addRelationEnd(s: SState) {
        val id = MermaidLexing.jsTrim(s.id)
        addState(id)
        val classes = s.classes ?: return
        for (c in classes) setCssClass(id, MermaidLexing.jsTrim(c))
    }

    /**
     * setCssClass: each of the comma-separated ids gets the class, made a state if it is not one. The ids
     * may repeat, and a state's classes are joined into its class text when it is drawn: the UTF-16
     * units each id adds to that text (the name and a space) charged as a store ([StoreCharge]) before
     * any is added, and one unit per id, a check as it is.
     */
    private fun setCssClass(itemIds: String, cssClassName: String) {
        val ids = itemIds.split(",")
        if (ctx.rejected || !ctx.charge(StoreCharge.units(ids.size.toLong() * (1L + cssClassName.length)))) return
        for (id in ids) {
            if (!ctx.charge(1)) return
            val found = states[id] ?: addState(MermaidLexing.jsTrim(id))
            found.classes.add(cssClassName)
            found.joined = null
        }
    }

    /**
     * handleStyleDef: each id gets the styles, cleaned. Each gets a list of its own in Mermaid, all the
     * same: here they share one, which nothing changes after (ids × styles of copying otherwise). One
     * unit per style, before, and one per id, a check as it gets them.
     */
    private fun handleStyleDef(item: SStyle) {
        val ids = MermaidLexing.jsTrim(item.id).split(",")
        val styles = item.styleClass.split(",")
        if (!ctx.charge(styles.size.toLong())) return
        val list = ArrayList<String>(styles.size)
        for (s in styles) list.add(MermaidLexing.jsTrim(StateStyles.removeSemicolons(s)))
        for (id in ids) {
            if (!ctx.charge(1)) return
            val state = states[id] ?: addState(MermaidLexing.jsTrim(id))
            state.styles = list
        }
    }

    private fun addStyleClass(id: String, attributes: String) {
        var def = classDefs[id]
        if (def == null) {
            def = Pair(ArrayList(), ArrayList())
            classDefs[id] = def
            classDefNames.add(id)
        }
        if (attributes.isEmpty()) return
        for (attrib in attributes.split(",")) {
            val fixed = MermaidLexing.jsTrim(StateStyles.removeFirstSemicolon(attrib))
            if (attrib.contains("color")) {
                def.second.add(StateStyles.replaceFirst(StateStyles.replaceFirst(fixed, "fill", "bgFill"), "color", "fill"))
            }
            def.first.add(fixed)
        }
    }

    // ---- dataFetcher ----

    private class Frame(val parent: SState, val doc: List<StateStmt>, val alt: Boolean) {
        var at = 0
    }

    private fun fetch() {
        val stack = ArrayList<Frame>()
        stack.add(Frame(root, rootDoc, false))
        while (stack.isNotEmpty()) {
            val frame = stack[stack.size - 1]
            if (frame.at >= frame.doc.size) {
                stack.removeAt(stack.size - 1)
                continue
            }
            val item = frame.doc[frame.at]
            frame.at++
            if (item is SState) {
                visit(frame.parent, item, frame.alt)
                val doc = item.doc
                if (doc != null) stack.add(Frame(item, doc, !frame.alt))
            } else if (item is SRelation) {
                visit(frame.parent, item.state1, frame.alt)
                visit(frame.parent, item.state2, frame.alt)
                edges.add(EdgeOut("edge$graphItemCount", item.state1.id, item.state2.id, item.description ?: "", false, item.start, item.end))
                graphItemCount++
            }
        }
        labels()
        // extract's label pass: an array label is the first description and the rest.
        for (o in outs) {
            if (!o.labelArray) continue
            if (o.isGroup && o.label.size > 1) {
                ctx.problem(
                    StateFamily.GROUP_DESCRIPTION,
                    "Group nodes can only have label. Remove the additional description for node [${ctx.quote(o.id)}]",
                    o.start, o.end,
                )
                if (ctx.stopped) return
                o.label = listOf(o.label[0])
            }
        }
    }

    /** Each node's label from where its last visit left its draft's descriptions ([Out.labelSource]). */
    private fun labels() {
        for (o in outs) {
            val source = o.labelSource ?: continue
            o.label = ArrayList(source.description.subList(0, o.labelSize))
            o.labelSource = null
        }
    }

    private fun shapeOf(type: String?): StateShape? = when (type) {
        "fork" -> StateShape.FORK
        "join" -> StateShape.JOIN
        "choice" -> StateShape.CHOICE
        "divider" -> StateShape.DIVIDER
        else -> null
    }

    private fun visit(parent: SState, item: SState, alt: Boolean) {
        val itemId = item.id
        // dataFetcher makes no node for the id `root` (its root document's), but walks its document.
        if (itemId == "root") return
        val dbState = states[itemId]
        var classStr = ""
        if (dbState != null) {
            classStr = dbState.joined ?: dbState.classes.joinToString(" ").also {
                dbState.joined = it
                dbState.styled = MermaidLexing.jsTrim(it) != ""
            }
        }
        val style = dbState?.styles ?: emptyList()
        val userStyled = (dbState != null && dbState.styled) || style.isNotEmpty()

        var newNode = drafts[itemId]
        if (newNode == null) {
            var shape: StateShape? = StateShape.RECT
            if (item.startFlag == true) shape = StateShape.START else if (item.startFlag == false) shape = StateShape.END
            if (item.type != "default") shape = shapeOf(item.type)
            newNode = Draft(itemId, shape, arrayListOf(itemId), false, "$classStr statediagram-state", style)
            drafts[itemId] = newNode
        }

        val described = item.description
        if (described != null) {
            if (newNode.isArray) {
                newNode.shape = StateShape.RECT_WITH_TITLE
                newNode.description.addAll(described)
            } else {
                val cur = newNode.description[0]
                if (cur.isNotEmpty()) {
                    newNode.shape = StateShape.RECT_WITH_TITLE
                    val next = ArrayList<String>()
                    if (cur != itemId) next.add(cur)
                    next.addAll(described)
                    newNode.description = next
                    newNode.isArray = true
                } else {
                    newNode.shape = StateShape.RECT
                    newNode.description = ArrayList(described)
                    newNode.isArray = item.descriptionArray
                }
            }
        }
        // `description?.length === 1`: a string's length, or an array's.
        val length = if (newNode.isArray) newNode.description.size else newNode.description[0].length
        if (length == 1 && newNode.shape == StateShape.RECT_WITH_TITLE) {
            newNode.shape = if (newNode.group) StateShape.COMPOSITE else StateShape.RECT
        }

        val itemDoc = item.doc
        if (!newNode.group && itemDoc != null) {
            newNode.group = true
            newNode.dir = dirOf(itemDoc)
            newNode.shape = if (item.type == "divider") StateShape.DIVIDER else StateShape.COMPOSITE
            newNode.colorIndex = colorSlot(newNode.shape, itemId, parent, userStyled)
            newNode.cssClasses = newNode.cssClasses + " statediagram-cluster " + if (alt) "statediagram-cluster-alt" else ""
        }

        // The label: the descriptions as they are now (see Out.labelSource), or none for a divider.
        val label: List<String>?
        val labelArray: Boolean
        if (newNode.shape == StateShape.DIVIDER) {
            label = listOf("")
            labelArray = false
        } else {
            label = null
            labelArray = newNode.isArray
        }
        val parentId = if (parent !== root && parent.id != "root") parent.id else null

        val note = item.note
        if (note == null) {
            insertState(newNode, label, labelArray, parentId, item)
            return
        }
        val noteId = itemId + "----note-" + graphItemCount
        val groupId = "$itemId----parent"
        if (!stableNames.containsKey(noteId)) stableNames[noteId] = stable(itemId) + "----note-" + graphItemCount
        if (!stableNames.containsKey(groupId)) stableNames[groupId] = stable(itemId) + "----parent"
        graphItemCount++
        if (insertable(groupId)) {
            val g = out(groupId, item)
            g.shape = StateShape.NOTE_GROUP
            g.label = listOf(note.text)
            g.labelSource = null
            g.labelArray = false
            g.cssClasses = newNode.cssClasses
            g.cssStyles = emptyList()
            g.type = "group"
            g.isGroup = true
            g.position = note.position
        }
        if (insertable(noteId)) {
            val nd = out(noteId, item)
            nd.shape = StateShape.NOTE
            nd.label = listOf(note.text)
            nd.labelSource = null
            nd.labelArray = false
            nd.cssClasses = "statediagram-note"
            nd.cssStyles = emptyList()
            nd.type = "node"
            nd.isGroup = false
            nd.position = note.position
            nd.parentId = groupId
            nd.noteFor = itemId
        }
        insertState(newNode, label, labelArray, parentId, item)
        val left = note.position == "left of"
        val from = if (left) noteId else itemId
        val to = if (left) itemId else noteId
        edges.add(EdgeOut("$from-$to", from, to, null, true, item.start, item.end))
    }

    /** [label] null: the draft's descriptions as they are now. */
    private fun insertState(newNode: Draft, label: List<String>?, labelArray: Boolean, parentId: String?, item: SState) {
        if (!insertable(newNode.id)) return
        val o = out(newNode.id, item)
        o.shape = newNode.shape
        if (label != null) {
            o.label = label
            o.labelSource = null
        } else {
            o.labelSource = newNode
            o.labelSize = newNode.description.size
        }
        o.labelArray = labelArray
        o.cssClasses = newNode.cssClasses
        o.cssStyles = newNode.cssStyles
        o.dir = newNode.dir
        o.type = if (newNode.group) "group" else null
        o.isGroup = newNode.group
        o.colorIndex = newNode.colorIndex
        if (parentId != null) o.parentId = parentId
    }

    /** insertOrUpdateNode's check: Mermaid skips an empty id and two that DOMPurify leaves of `<<fork>>` and `<<choice>>`. */
    private fun insertable(id: String): Boolean = id.isNotEmpty() && id != "</join></fork>" && id != "</choice>"

    /** The node [id], added in first-insertion order if it is new. */
    private fun out(id: String, item: SState): Out {
        val at = outIndex[id]
        if (at != null) return outs[at]
        val o = Out(id)
        o.start = item.start
        o.end = item.end
        outIndex[id] = outs.size
        outs.add(o)
        return o
    }

    /** getDir: the doc's last `direction`, else TB. */
    private fun dirOf(doc: List<StateStmt>): String {
        var dir = "TB"
        for (s in doc) if (s is SDirection) dir = s.value
        return dir
    }

    /** colorSlotFor: the next palette slot, none for a styled container, and a region shares its composite's. */
    private fun colorSlot(shape: StateShape?, itemId: String, parent: SState, userStyled: Boolean): Int? {
        if (shape == StateShape.DIVIDER && containerColor.containsKey(parent.id)) {
            val inherited = containerColor[parent.id]
            containerColor[itemId] = inherited
            return inherited
        }
        val slot = nextColorIndex
        nextColorIndex++
        val effective = if (userStyled) null else slot
        containerColor[itemId] = effective
        return effective
    }

    // ---- The model ----

    private fun direction(value: String): FlowDirection = DirectionRules.direction(value)

    private fun model(): StateModel {
        var first: String? = null
        var last: String? = null
        for (s in rootDoc) {
            if (s is SDirection) {
                if (first == null) first = s.value
                last = s.value
            }
        }
        val elementIds = HashSet<String>() // lookup only, never iterated
        fun unique(base: String): String {
            var id = base
            var k = 2
            while (!elementIds.add(id)) {
                id = "$base~$k"
                k++
            }
            return id
        }
        val nodes = ArrayList<StateNode>(outs.size)
        for (o in outs) {
            val name = stable(o.id)
            val prefix = if (o.isGroup && o.shape == StateShape.COMPOSITE) "cluster:" else "node:"
            // Labels as drawn: `<br>` is a line break (Markdown is read when the scene is drawn).
            val label = if (o.label.isEmpty()) "" else MermaidLexing.breakLines(o.label[0])
            val descriptions = ArrayList<String>()
            if (o.labelArray) {
                for (k in 1 until o.label.size) descriptions.add(MermaidLexing.breakLines(o.label[k]))
            }
            val mermaidClasses = ArrayList<String>()
            for (c in o.cssClasses.split(' ')) if (c.isNotEmpty()) mermaidClasses.add(c)
            val classes = ArrayList<String>()
            for (c in mermaidClasses) if (!c.startsWith("statediagram-")) classes.add(c)
            nodes.add(
                StateNode(
                    o.id, unique(prefix + name), o.shape, label, descriptions, o.parentId, o.isGroup,
                    if (o.dir == null) null else direction(o.dir!!), o.position, o.noteFor, classes, o.cssStyles,
                    o.colorIndex, ctx.range(o.start, o.end), mermaidClasses,
                ),
            )
        }
        val pairCounts = HashMap<String, Int>() // lookup only, never iterated
        val modelEdges = ArrayList<StateEdge>(edges.size)
        for (e in edges) {
            val pair = stable(e.from) + "->" + stable(e.to)
            val k = pairCounts[pair] ?: 0
            pairCounts[pair] = k + 1
            val label = if (e.label == null) null else MermaidLexing.breakLines(e.label)
            modelEdges.add(StateEdge(unique("edge:$pair#$k"), e.id, e.from, e.to, label, e.isNote, ctx.range(e.start, e.end)))
        }
        val defs = ArrayList<StateClassDef>(classDefNames.size)
        for (name in classDefNames) {
            val d = classDefs[name] ?: continue
            defs.add(StateClassDef(name, d.first.toList(), d.second.toList()))
        }
        return StateModel(
            direction(last ?: "TB"), nodes, modelEdges, defs, links, accTitle, accDescr, reader?.title,
            reader?.themeVariables() ?: emptyList(), reader?.markdownAutoWrap ?: true, direction(first ?: "TB"),
        )
    }
}

/** Mermaid's style text clean-ups, aware of entity codes (whose `;` Mermaid has encoded away). */
internal object StateStyles {
    /** Whether the `;` at [i] of [s] ends an entity code `#\w+;`. */
    private fun entitySemicolon(s: String, i: Int): Boolean {
        var j = i - 1
        while (j >= 0 && CharClasses.isWord(s[j])) j--
        return j >= 0 && j < i - 1 && s[j] == '#'
    }

    /** `s.replace(/;/g, '')`. */
    fun removeSemicolons(s: String): String {
        if (s.indexOf(';') < 0) return s
        val out = StringBuilder(s.length)
        for (i in s.indices) {
            if (s[i] == ';' && !entitySemicolon(s, i)) continue
            out.append(s[i])
        }
        return out.toString()
    }

    /** `attrib.replace(/([^;]*);/, '$1')`: the first `;` removed. */
    fun removeFirstSemicolon(s: String): String {
        for (i in s.indices) {
            if (s[i] == ';' && !entitySemicolon(s, i)) return s.substring(0, i) + s.substring(i + 1)
        }
        return s
    }

    /** JavaScript's `String.replace` with a string pattern: the first occurrence only. */
    fun replaceFirst(s: String, find: String, with: String): String {
        val i = s.indexOf(find)
        if (i < 0) return s
        return s.substring(0, i) + with + s.substring(i + find.length)
    }
}
