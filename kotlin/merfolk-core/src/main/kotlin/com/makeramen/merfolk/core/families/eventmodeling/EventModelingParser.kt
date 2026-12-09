package com.makeramen.merfolk.core

// The event modeling diagram lexer and parser: internal. Port changes line by line to
// EventModelingParser.swift.
//
// Mermaid 12.2.0 parses event modeling diagrams with a Langium grammar (packages/parser/src/language/
// eventmodeling/event-modeling.langium, its token builder and the common value converter) and keeps the
// tree in its database (diagrams/eventmodeling/db.ts, whose setAst throws on a frame name given twice;
// MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md). Mermaid rejects the
// source on any lexer or parser error and on a repeated frame name, so strict mode stops at the first.
//
// The lexer is Chevrotain's as Langium 4.4 builds it: at each position the token types are tried in
// order and the first match wins. The keywords first, longest first, each of letters giving way to an
// identifier that is longer (`events`, `tf01`), and `eventmodeling` only before white space, `%%` or
// the end; then EM_ID (`[_a-zA-Z][\w_]*`), EM_FID (`\d{1,3}`), the inline value
// (`\{(.*)\}|"(.*)"|'(.*)'`, greedy on its line), the block
// (`\{[\t ]*\r?\n(?:[\S\s]*?\r?\n)?\}(?:\r?\n|(?!\S))`); the grammar's `accDescr`, `accTitle` and
// `title` terminals, which start with `[\t ]*`, so they match after spaces or tabs on a line (at a
// letter EM_ID matches first); white space (`\s+`, line breaks included: the grammar has no line break
// token); then the hidden YAML, DIRECTIVE, `%%` comment, `/* */` and `//` rules. Where none matches,
// characters are skipped until one does, and that run is a lexer error.
//
// The grammar: `eventmodeling`, then any number of frames (`tf`/`timeframe`/`rf`/`resetframe`), data
// blocks, notes, entities and given-when-then specifications, in any order, on any lines.

internal class EventModelingParser(private val ctx: ParseContext) {
    private val text: String = MermaidLexing.attributeQuotes(ctx.text)
    private val n = text.length
    private val t = LangiumTerminals(text, ctx.virtualNewline)

    /** The source's last line break: a token that ends after it may still change as text is appended. */
    private val lastNewline: Int

    init {
        var i = ctx.virtualNewline - 1
        while (i >= 0 && text[i] != '\n') i--
        lastNewline = i
    }

    private var kind = EOF
    private var tokStart = 0
    private var tokEnd = 0
    private var pos = 0
    private var prevEnd = 0
    private var errorWhy = LangiumTerminals.PLAIN
    private var tokens = 0L

    /**
     * Where a construct starts that more text could change (a block's `{` with no closing `}` line yet,
     * an empty block a later `}` line would extend, an unclosed block comment), or -1: no statement after it is
     * complete. [LangiumTerminals.heldFrom] keeps the YAML and directive ones.
     */
    private var ownHeldFrom = -1

    // Searches that found nothing, kept so a later one in the same stretch fails at once.
    private var blockNoCloseFrom = -1
    private var commentNoCloseFrom = -1

    // The inline value's closing characters on the line of [lineFrom]: their last places, or -1.
    private var lineFrom = -1
    private var lineTo = -1
    private var lastBrace = -1
    private var lastDouble = -1
    private var lastSingle = -1

    // The tree.
    private val frames = ArrayList<EventModelingFrame>()
    private val data = ArrayList<EventModelingData>()
    private val notes = ArrayList<EventModelingNote>()
    private val entities = ArrayList<EventModelingEntity>()
    private val gwts = ArrayList<EventModelingGwt>()
    private val frameNames = HashSet<String>() // lookup only, never iterated
    private var statementCount = 0
    private var sourceCount = 0
    private var title: String? = null
    private var accTitle: String? = null
    private var accDescr: String? = null

    fun parse(): ParseResult {
        val section = EventModelingConfigSection()
        val reader = ctx.readConfig(section)
        if (ctx.stopped) return ctx.result(null)
        advance()
        header()
        while (!ctx.stopped) {
            if (!ctx.step(tokStart, tokens)) break
            tokens = 0
            when (kind) {
                EOF -> break
                TF, TIMEFRAME, RF, RESETFRAME -> frame()
                DATA -> dataStatement()
                NOTE -> note()
                ENTITY -> entity()
                GWT -> gwt()
                TITLE, ACC_TITLE, ACC_DESCR -> textStatement()
                else -> {
                    val s = tokStart
                    problem(statementMessage())
                    skip(s)
                }
            }
        }
        ctx.holdFrom(heldFrom())
        if (ctx.rejected) return ctx.result(null)
        val fmTitle = reader?.title
        val model = EventModelingModel(
            frames, data, notes, entities, gwts, title, accTitle, accDescr, section.padding ?: EventModelingModel.DEFAULT_PADDING,
            if (fmTitle.isNullOrEmpty()) null else fmTitle, reader?.themeVariables() ?: emptyList(),
        )
        return ctx.result(model)
    }

    // ---- Statements ----

    private fun header() {
        val s = tokStart
        if (kind != HEADER) {
            problem("Expected 'eventmodeling', found ${describe()}")
            skip(s)
            return
        }
        val e = tokEnd
        advance()
        // The keyword is followed by white space, `%%` or the end: once anything follows, it is final.
        ctx.addStatement(s, e, StatementKind.HEADER, e < ctx.virtualNewline && (heldFrom() < 0 || e <= heldFrom()))
    }

    /**
     * EM_TITLE, EM_ACC_TITLE or EM_ACC_DESCR (after spaces or tabs on a line): the last of each is kept,
     * the whole token as Langium keeps it (no clean-up: the value converter cleans only the common
     * grammar's rules), through commonDb's setter (`accTitle` without its leading white space,
     * `accDescr` without the white space after each line break).
     */
    private fun textStatement() {
        val s = tokStart
        val k = kind
        val value = word()
        advance()
        when (k) {
            TITLE -> title = value
            ACC_TITLE -> accTitle = MermaidLexing.accTitle(value)
            else -> accDescr = MermaidLexing.accDescription(value)
        }
        // The token starts with the white space before the word: the statement starts at the word.
        var w = s
        while (w < prevEnd && (text[w] == ' ' || text[w] == '\t')) w++
        addStatement(w, prevEnd, if (k == TITLE) StatementKind.TITLE else StatementKind.ACCESSIBILITY)
    }

    /** `tf`, `timeframe`, `rf` or `resetframe`, its name, type, qualified name, sources, data reference and inline value. */
    private fun frame() {
        val s = tokStart
        val reset = kind == RF || kind == RESETFRAME
        val keyword = word()
        advance()
        if (kind != FID) return fail(s, "Expected the frame's name (one to three digits) after '$keyword', found ${describe()}")
        val name = word()
        advance()
        if (kind != TYPE) return fail(s, "Expected a model entity type (ui, pcr, rmo, cmd, evt or their long names) after frame $name, found ${describe()}")
        val entityType = word()
        advance()
        val identifier = qualifiedName(s, "frame $name") ?: return
        val sources = ArrayList<String>()
        while (kind == ARROW) {
            advance()
            if (kind != FID) return fail(s, "Expected a frame name after '->>', found ${describe()}")
            if (ctx.overLimit(sourceCount, ctx.limits.maxEdges, DiagnosticCode.TOO_MANY_EDGES, "frame sources", tokStart, tokEnd)) return
            sourceCount++
            sources.add(word())
            advance()
        }
        var dataReference: String? = null
        if (kind == OPEN_REF) {
            advance()
            if (kind != ID) return fail(s, "Expected a data block's name after '[[', found ${describe()}")
            dataReference = word()
            advance()
            if (kind != CLOSE_REF) return fail(s, "Expected ']]' after the data block's name, found ${describe()}")
            advance()
        }
        var dataType: String? = null
        var dataInline: String? = null
        if (kind == BACKTICK) {
            dataType = dataType(s) ?: return
            if (kind != INLINE) return fail(s, "Expected an inline value ({…}, \"…\" or '…') after the data type, found ${describe()}")
        }
        if (kind == INLINE) {
            dataInline = word()
            advance()
        }
        val e = prevEnd
        if (!counted(s, e)) return
        if (!frameNames.add(name)) {
            ctx.problem(DUPLICATE_FRAME, "Duplicate event modeling frame ID \"$name\"", s, e)
            if (ctx.stopped) return
            addStatement(s, e, StatementKind.SKIPPED)
            return
        }
        frames.add(EventModelingFrame(name, reset, entityType, identifier, sources, dataReference, dataType, dataInline, "frame:$name", ctx.range(s, e)))
        addStatement(s, e, StatementKind.DECLARATION)
    }

    /** `data <name>`, an optional data type and a block. */
    private fun dataStatement() {
        val s = tokStart
        advance()
        if (kind != ID) return fail(s, "Expected the data block's name after 'data', found ${describe()}")
        val name = word()
        advance()
        var dataType: String? = null
        if (kind == BACKTICK) dataType = dataType(s) ?: return
        if (kind != BLOCK) return fail(s, blockMessage("data $name"))
        val block = word()
        advance()
        val e = prevEnd
        if (!counted(s, e)) return
        data.add(EventModelingData(name, dataType, block, ctx.range(s, e)))
        addStatement(s, e, StatementKind.DECLARATION)
    }

    /** `note <frame>`, an optional data type and a block. */
    private fun note() {
        val s = tokStart
        advance()
        if (kind != FID) return fail(s, "Expected a frame name after 'note', found ${describe()}")
        val frame = word()
        advance()
        var dataType: String? = null
        if (kind == BACKTICK) dataType = dataType(s) ?: return
        if (kind != BLOCK) return fail(s, blockMessage("the note"))
        val block = word()
        advance()
        val e = prevEnd
        if (!counted(s, e)) return
        notes.add(EventModelingNote(frame, dataType, block, ctx.range(s, e)))
        addStatement(s, e, StatementKind.NOTE)
    }

    /** `entity <qualified name>`. */
    private fun entity() {
        val s = tokStart
        advance()
        val name = qualifiedName(s, "'entity'") ?: return
        val e = prevEnd
        if (!counted(s, e)) return
        entities.add(EventModelingEntity(name, ctx.range(s, e)))
        addStatement(s, e, StatementKind.DECLARATION)
    }

    /** `gwt <frame> given <entries> [when <entries>] then <entries>`. */
    private fun gwt() {
        val s = tokStart
        advance()
        if (kind != FID) return fail(s, "Expected a frame name after 'gwt', found ${describe()}")
        val frame = word()
        advance()
        if (kind != GIVEN) return fail(s, "Expected 'given' after the frame name, found ${describe()}")
        advance()
        val given = entries(s, "given") ?: return
        var whens: List<EventModelingGwtEntry> = emptyList()
        if (kind == WHEN) {
            advance()
            whens = entries(s, "when") ?: return
        }
        if (kind != THEN) return fail(s, "Expected 'when' or 'then' after the 'given' entries, found ${describe()}")
        advance()
        val thens = entries(s, "then") ?: return
        val e = prevEnd
        if (!counted(s, e)) return
        gwts.add(EventModelingGwt(frame, given, whens, thens, ctx.range(s, e)))
        addStatement(s, e, StatementKind.DECLARATION)
    }

    /** One or more `<type> <name>` entries after [after]; null, with the problem reported, when there is none or one is cut short. */
    private fun entries(s: Int, after: String): List<EventModelingGwtEntry>? {
        val out = ArrayList<EventModelingGwtEntry>()
        if (kind != TYPE) {
            fail(s, "Expected a model entity type and a name after '$after', found ${describe()}")
            return null
        }
        while (kind == TYPE) {
            val type = word()
            advance()
            if (kind != ID) {
                fail(s, "Expected an entity's name after '$type', found ${describe()}")
                return null
            }
            out.add(EventModelingGwtEntry(type, word()))
            advance()
        }
        return out
    }

    /**
     * EM_ID (`.` EM_ID)*, the parts joined with `.`; null, with the problem reported and the statement
     * from [s] skipped, when it is cut short.
     */
    private fun qualifiedName(s: Int, after: String): String? {
        if (kind != ID) {
            fail(s, "Expected a name after $after, found ${nameDescription()}")
            return null
        }
        val b = StringBuilder(word())
        advance()
        while (kind == DOT) {
            advance()
            if (kind != ID) {
                fail(s, "Expected a name after '.', found ${nameDescription()}")
                return null
            }
            b.append('.').append(word())
            advance()
        }
        return b.toString()
    }

    /** `` `type` ``: the data type; null, with the problem reported and the statement from [s] skipped, when it is not one. */
    private fun dataType(s: Int): String? {
        advance()
        if (kind != DATATYPE) {
            fail(s, "Expected a data type (json, jsobj, figma, salt, uri, md, html or text) after '`', found ${describe()}")
            return null
        }
        val type = word()
        advance()
        if (kind != BACKTICK) {
            fail(s, "Expected '`' after the data type, found ${describe()}")
            return null
        }
        advance()
        return type
    }

    private fun blockMessage(what: String): String =
        "Expected a block after $what: '{' at the end of its line, then lines, then '}' at the start of a line; found ${describe()}"

    /** One more statement against the node limit; false, with the limit's error, when it would go over. */
    private fun counted(s: Int, e: Int): Boolean {
        if (ctx.overLimit(statementCount, ctx.limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "event modeling frames and other statements", s, e)) return false
        statementCount++
        return true
    }

    /** A statement span from [s] to [e], complete once the token after it can no longer change. */
    private fun addStatement(s: Int, e: Int, statementKind: StatementKind) {
        ctx.addStatement(s, e, statementKind, nextStable())
    }

    /**
     * Whether the current token (the one after a statement) is final: it ends before the source's
     * last line break, and no construct that more text could change starts before it. Only then can
     * appended text not continue the statement before it.
     */
    private fun nextStable(): Boolean {
        if (kind == EOF || tokEnd > lastNewline) return false
        val h = heldFrom()
        return h < 0 || tokStart < h
    }

    private fun heldFrom(): Int {
        val a = ownHeldFrom
        val b = t.heldFrom
        if (a < 0) return b
        if (b < 0) return a
        return if (a < b) a else b
    }

    private fun statementMessage(): String {
        if (kind == HEADER) return "'eventmodeling' only belongs at the start"
        if (kind == ID) {
            val w = word()
            if (w == LangiumTerminals.TITLE_WORD || w == LangiumTerminals.ACC_TITLE_WORD || w == LangiumTerminals.ACC_DESCR_WORD) {
                return "Mermaid's lexer reads '$w' here as a name: it reads a '$w' statement only after a space or tab on a line, as in 'eventmodeling $w …'"
            }
        }
        return "Expected a frame (tf, rf), data, note, entity or gwt, found ${describe()}"
    }

    // ---- Problems ----

    /** [problem] at the current token, then the statement from [s] skipped. */
    private fun fail(s: Int, message: String) {
        problem(message)
        skip(s)
    }

    /** The problem at the current token: a lexer error as such, otherwise [message]. */
    private fun problem(message: String) {
        if (kind == ERROR) {
            when (errorWhy) {
                LangiumTerminals.UNCLOSED_DOUBLE ->
                    ctx.problem(DiagnosticCode.UNTERMINATED, "A quoted value is not closed with '\"' on its line", tokStart, tokStart + 1)
                LangiumTerminals.UNCLOSED_SINGLE ->
                    ctx.problem(DiagnosticCode.UNTERMINATED, "A quoted value is not closed with \"'\" on its line", tokStart, tokStart + 1)
                UNCLOSED_INLINE ->
                    ctx.problem(DiagnosticCode.UNTERMINATED, "An inline value is not closed with '}' on its line", tokStart, tokStart + 1)
                UNCLOSED_BLOCK ->
                    ctx.problem(DiagnosticCode.UNTERMINATED, "A block is not closed with '}' at the start of a line", tokStart, tokStart + 1)
                UNCLOSED_COMMENT ->
                    ctx.problem(DiagnosticCode.UNTERMINATED, "A comment is not closed with '*/'", tokStart, tokStart + 2)
                else -> ctx.problem(DiagnosticCode.UNRECOGNIZED_TEXT, "Unrecognized text ${describe()}", tokStart, tokEnd)
            }
            return
        }
        ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, message, tokStart, tokEnd)
    }

    /**
     * Lenient mode's skip over a statement that began at [s] and failed at the current token: up to the
     * next statement keyword (`tf`, `timeframe`, `rf`, `resetframe`, `data`, `note`, `entity`, `gwt`,
     * which no statement takes elsewhere) or the end, recorded as skipped.
     */
    private fun skip(s: Int) {
        if (ctx.stopped) return
        while (kind != EOF && !isStatementStart(kind)) advance()
        ctx.addStatement(s, if (prevEnd > s) prevEnd else tokStart, StatementKind.SKIPPED, nextStable())
    }

    private fun isStatementStart(k: Int): Boolean =
        k == TF || k == TIMEFRAME || k == RF || k == RESETFRAME || k == DATA || k == NOTE || k == ENTITY || k == GWT

    private fun word(): String = text.substring(tokStart, tokEnd)

    private fun describe(): String = when (kind) {
        EOF -> "the end of the input"
        else -> "'" + ctx.quote(text.substring(tokStart, tokEnd)) + "'"
    }

    /** [describe], saying when a keyword stands where a name goes (`tf 01 ui data`). */
    private fun nameDescription(): String =
        if (kind != EOF && kind != ERROR && kind != ID && kind != FID && CharClasses.isWord(text[tokStart]) && !CharClasses.isDigit(text[tokStart])) {
            describe() + ", a keyword, which cannot be a name"
        } else {
            describe()
        }

    // ---- Lexer ----

    /** Reads the next visible token into [kind], [tokStart] and [tokEnd], skipping hidden ones. */
    private fun advance() {
        prevEnd = tokEnd
        tokens++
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

    /** The end of the first rule that matches at [p] (its kind in [matched]), or why none does. */
    private fun match(p: Int): TerminalMatch {
        val c = text[p]
        if (c == ' ' || c == '\t') {
            // EM_ACC_DESCR, EM_ACC_TITLE and EM_TITLE start with `[\t ]*` and come before white space:
            // after spaces or tabs on a line they win (at a letter, EM_ID does).
            var q = p + 1
            while (q < n && (text[q] == ' ' || text[q] == '\t')) q++
            if (q < n && text[q] == 'a') {
                val d = t.accDescrEnd(q)
                if (d.matched) {
                    matched = ACC_DESCR
                    return d
                }
                val e = t.accTitleEnd(q)
                if (e >= 0) {
                    matched = ACC_TITLE
                    return TerminalMatch(e)
                }
            }
            if (q < n && text[q] == 't') {
                val e = t.titleEnd(q)
                if (e >= 0) {
                    matched = TITLE
                    return TerminalMatch(e)
                }
            }
        }
        if (CharClasses.isJsSpace(c)) {
            var e = p + 1
            while (e < n && CharClasses.isJsSpace(text[e])) e++
            matched = HIDDEN
            return TerminalMatch(e)
        }
        if ((c in 'a'..'z') || (c in 'A'..'Z') || c == '_') {
            var e = p + 1
            while (e < n && CharClasses.isWord(text[e])) e++
            matched = keyword(p, e)
            return TerminalMatch(e)
        }
        if (c in '0'..'9') {
            var e = p + 1
            while (e < n && e < p + 3 && text[e] in '0'..'9') e++
            matched = FID
            return TerminalMatch(e)
        }
        when (c) {
            '-' -> {
                if (MermaidSource.startsWith(text, "->>", p)) {
                    matched = ARROW
                    return TerminalMatch(p + 3)
                }
                val y = t.yamlEnd(p)
                if (y >= 0) {
                    matched = HIDDEN
                    return TerminalMatch(y)
                }
            }
            '[' -> if (p + 1 < n && text[p + 1] == '[') {
                matched = OPEN_REF
                return TerminalMatch(p + 2)
            }
            ']' -> if (p + 1 < n && text[p + 1] == ']') {
                matched = CLOSE_REF
                return TerminalMatch(p + 2)
            }
            '`' -> {
                matched = BACKTICK
                return TerminalMatch(p + 1)
            }
            '.' -> {
                matched = DOT
                return TerminalMatch(p + 1)
            }
            '{' -> {
                val e = inlineEnd(p)
                if (e >= 0) {
                    matched = INLINE
                    return TerminalMatch(e)
                }
                val b = blockEnd(p)
                if (b >= 0) {
                    matched = BLOCK
                    return TerminalMatch(b)
                }
                return TerminalMatch.failed(if (blockOpener(p) >= 0) UNCLOSED_BLOCK else UNCLOSED_INLINE)
            }
            '"', '\'' -> {
                val e = inlineEnd(p)
                if (e >= 0) {
                    matched = INLINE
                    return TerminalMatch(e)
                }
                return TerminalMatch.failed(if (c == '"') LangiumTerminals.UNCLOSED_DOUBLE else LangiumTerminals.UNCLOSED_SINGLE)
            }
            '%' -> {
                val e = t.commentEnd(p)
                if (e >= 0) {
                    matched = HIDDEN
                    return TerminalMatch(e)
                }
            }
            '/' -> {
                if (p + 1 < n && text[p + 1] == '*') {
                    val e = commentClose(p)
                    if (e >= 0) {
                        matched = HIDDEN
                        return TerminalMatch(e)
                    }
                    return TerminalMatch.failed(UNCLOSED_COMMENT)
                }
                if (p + 1 < n && text[p + 1] == '/') {
                    var e = p + 2
                    while (e < n && text[e] != '\n' && text[e] != '\r') e++
                    matched = HIDDEN
                    return TerminalMatch(e)
                }
            }
        }
        return TerminalMatch.NO_MATCH
    }

    /**
     * The token of the word `[p, e)`: a keyword when it is one (`eventmodeling` only before white space,
     * `%%` or the end; otherwise the keyword `event` gives way to the longer identifier), else EM_ID.
     */
    private fun keyword(p: Int, e: Int): Int {
        val len = e - p
        for (k in KEYWORDS.indices) {
            val w = KEYWORDS[k]
            if (w.length != len || !text.regionMatches(p, w, 0, len)) continue
            if (KEYWORD_KINDS[k] == HEADER && !(e >= n || CharClasses.isJsSpace(text[e]) || MermaidSource.startsWith(text, "%%", e))) return ID
            return KEYWORD_KINDS[k]
        }
        return ID
    }

    /**
     * EM_DATA_INLINE at [p] (`{`, `"` or `'`): through the last closing character (`}`, or the same quote)
     * after [p] on its line (`.` stops at `\n`, `\r`, U+2028 and U+2029), or -1 when there is none.
     */
    private fun inlineEnd(p: Int): Int {
        if (p < lineFrom || p >= lineTo) {
            lineFrom = p
            var e = p
            lastBrace = -1
            lastDouble = -1
            lastSingle = -1
            while (e < n && !CharClasses.isDotLineEnd(text[e])) {
                when (text[e]) {
                    '}' -> lastBrace = e
                    '"' -> lastDouble = e
                    '\'' -> lastSingle = e
                }
                e++
            }
            lineTo = e
        }
        val last = when (text[p]) {
            '{' -> lastBrace
            '"' -> lastDouble
            else -> lastSingle
        }
        return if (last > p) last + 1 else -1
    }

    /** Where a block opener at [p] (`{`, spaces and tabs, a line break) ends, or -1 when [p] has none. */
    private fun blockOpener(p: Int): Int {
        var i = p + 1
        while (i < n && (text[i] == ' ' || text[i] == '\t')) i++
        if (i < n && text[i] == '\r') i++
        if (i >= n || text[i] != '\n') return -1
        return i + 1
    }

    /**
     * EM_DATA_BLOCK at [p]: the opener, then the optional group first (the shortest stretch that ends
     * with a line break before a `}` and its fence), else a `}` right after the opener. An opener with
     * neither, or one that closes only with the group skipped (a later `}` line would extend it), holds
     * back what follows.
     */
    private fun blockEnd(p: Int): Int {
        val open = blockOpener(p)
        if (open < 0) return -1
        if (blockNoCloseFrom < 0 || open < blockNoCloseFrom) {
            var c = open
            while (true) {
                c = text.indexOf('\n', c)
                if (c < 0) break
                if (c + 1 < n && text[c + 1] == '}') {
                    val e = fenceEnd(c + 2)
                    if (e >= 0) return e
                }
                c++
            }
            blockNoCloseFrom = open
        }
        if (p < ctx.virtualNewline && (ownHeldFrom < 0 || p < ownHeldFrom)) ownHeldFrom = p
        if (open < n && text[open] == '}') return fenceEnd(open + 1)
        return -1
    }

    /** The end of a block comment (slash and star to star and slash) at [p], or -1 (holding back what follows) when it is not closed. */
    private fun commentClose(p: Int): Int {
        if (commentNoCloseFrom < 0 || p + 2 < commentNoCloseFrom) {
            val e = text.indexOf("*/", p + 2)
            if (e >= 0) return e + 2
            commentNoCloseFrom = p + 2
        }
        if (p < ctx.virtualNewline && (ownHeldFrom < 0 || p < ownHeldFrom)) ownHeldFrom = p
        return -1
    }

    /** `(?:\r?\n|(?!\S))` at [p]: past a line break, or [p] before white space or the end; -1 otherwise. */
    private fun fenceEnd(p: Int): Int {
        if (p >= n) return p
        if (text[p] == '\n') return p + 1
        if (text[p] == '\r' && p + 1 < n && text[p + 1] == '\n') return p + 2
        return if (CharClasses.isJsSpace(text[p])) p else -1
    }

    internal companion object {
        /** A frame name given twice: Mermaid's database throws (`Duplicate event modeling frame ID "01" on line 4`). */
        val DUPLICATE_FRAME: DiagnosticCode get() = DiagnosticCode.family("MF1881")

        private const val EOF = 0
        private const val HEADER = 1
        private const val TF = 2
        private const val TIMEFRAME = 3
        private const val RF = 4
        private const val RESETFRAME = 5
        private const val DATA = 6
        private const val NOTE = 7
        private const val ENTITY = 8
        private const val GWT = 9
        private const val GIVEN = 10
        private const val WHEN = 11
        private const val THEN = 12
        private const val TYPE = 13
        private const val DATATYPE = 14
        private const val ARROW = 15
        private const val OPEN_REF = 16
        private const val CLOSE_REF = 17
        private const val BACKTICK = 18
        private const val DOT = 19
        private const val ID = 20
        private const val FID = 21
        private const val INLINE = 22
        private const val BLOCK = 23
        private const val ERROR = 24
        private const val HIDDEN = 25
        private const val TITLE = 26
        private const val ACC_TITLE = 27
        private const val ACC_DESCR = 28

        // Why a match failed, beyond LangiumTerminals' reasons.
        private const val UNCLOSED_INLINE = 10
        private const val UNCLOSED_BLOCK = 11
        private const val UNCLOSED_COMMENT = 12

        /** The grammar's keywords made of letters, and their token kinds. */
        private val KEYWORDS = arrayOf(
            "eventmodeling", "tf", "timeframe", "rf", "resetframe", "data", "note", "entity", "gwt", "given", "when", "then",
            "rmo", "readmodel", "ui", "cmd", "command", "evt", "event", "pcr", "processor",
            "json", "jsobj", "figma", "salt", "uri", "md", "html", "text",
        )
        private val KEYWORD_KINDS = intArrayOf(
            HEADER, TF, TIMEFRAME, RF, RESETFRAME, DATA, NOTE, ENTITY, GWT, GIVEN, WHEN, THEN,
            TYPE, TYPE, TYPE, TYPE, TYPE, TYPE, TYPE, TYPE, TYPE,
            DATATYPE, DATATYPE, DATATYPE, DATATYPE, DATATYPE, DATATYPE, DATATYPE, DATATYPE,
        )
    }
}

/**
 * The `eventmodeling:` settings: `padding`, the space around the drawing (0 to 1,000). `useMaxWidth`
 * (the views fit anyway) and `rowHeight` (which Mermaid's renderer never reads) are `MF2008`
 * information, as is a padding that is not a number.
 */
internal class EventModelingConfigSection : ConfigSection() {
    override val key: String get() = "eventmodeling"
    override val directiveConfigKey: String get() = "eventmodeling"

    var padding: Double? = null

    override fun clear() {
        padding = null
    }

    override fun read(map: ConfigValue, clearOnNull: Boolean, reader: ConfigReader) {
        for (i in map.keys.indices) {
            val key = map.keys[i]
            val v = map.values[i]
            if (v.kind == ConfigValue.NULL) {
                if (clearOnNull && key == "padding") padding = null
                continue
            }
            if (key == "padding") {
                val d = reader.clamped("eventmodeling.padding", v, 0.0, ConfigLimits.MAX_GAP)
                if (d != null) padding = d else reader.ignoredValue("eventmodeling.padding", "it is not a number", v.start, v.end)
                continue
            }
            reader.ignored("eventmodeling.$key", map.keyStarts[i], map.keyEnds[i])
        }
    }
}
