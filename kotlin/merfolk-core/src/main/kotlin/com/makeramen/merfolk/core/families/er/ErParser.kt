package com.makeramen.merfolk.core

// The entity relationship diagram parser: internal. Port changes line by line to ErParser.swift.
//
// After obsidianmd/pele@3a2f075 (1.13.0), src/diagrams/er/parser.ts and db.ts, which reproduce
// Mermaid 12.2.0's erDiagram.jison grammar and ErDB (diagrams/er/erDb.ts) as a hand-written parser
// with an explicit stack of subgraphs. Copyright (c) 2026 kepano. MIT License; the full notice is in
// THIRD_PARTY_NOTICES.md. merfolk's changes: merfolk's diagnostics, statement spans, limits and
// lenient mode, and each statement applied to the database only once it has parsed.
//
// Grammar quirks kept, because Mermaid's database has them:
// - Statements need no separator: `A B` is two entities, and `title Some text` (the grammar's `title`
//   rule has no lexer rule) is the entities `title`, `Some` and `text`.
// - Inside a subgraph, the members are what each statement hands up: entity names, a nested
//   subgraph's id, but also the accessibility text and the keywords `classDef`, `class` and `style`
//   as written.
// - A relationship adds both its entities, even one whose name is a subgraph's id (the relationship
//   then links the subgraph).

internal class ErParser(private val ctx: ParseContext) {
    private val text = ctx.text
    private lateinit var tokens: ErTokens

    // The database, as ErDB keeps it.
    private val entityNames = ArrayList<String>()
    private val entityAlias = ArrayList<String?>()
    private val entityAttributes = ArrayList<ArrayList<ErAttribute>>()
    private val entityClasses = ArrayList<ArrayList<String>>()
    private val entityStyles = ArrayList<ArrayList<String>>()
    private val entityRanges = ArrayList<SourceRange>()
    private val entityIndex = HashMap<String, Int>() // lookup only, never iterated
    private val relationships = ArrayList<ErRelationship>()
    private val pairCount = HashMap<String, Int>() // lookup only, never iterated
    private val relationshipIds = HashSet<String>() // lookup only, never iterated
    private val classDefIds = ArrayList<String>()
    private val classDefStyles = ArrayList<ArrayList<String>>()
    private val classDefTextStyles = ArrayList<ArrayList<String>>()
    private val classDefIndex = HashMap<String, Int>() // lookup only, never iterated
    private val subgraphs = ArrayList<SubgraphBuilder>()
    private val subgraphLookup = HashMap<String, Int>() // lookup only, never iterated
    // The nesting subgraphs make by listing each other: each name a subgraph took and the subgraph
    // that took it (its parent: ErDB's getData puts a member in the first subgraph that lists it), and
    // each subgraph's height, the most subgraphs on a chain down from it (1 for one with none inside).
    private val claimer = HashMap<String, String>() // lookup only, never iterated
    private val height = HashMap<String, Int>() // lookup only, never iterated
    private var attributeCount = 0
    private var direction = FlowDirection.TB
    private var accTitle: String? = null
    private var accDescr: String? = null

    /** An open subgraph: what Mermaid's grammar hands to addSubGraph when its `end` comes. */
    private class Frame(val id: String, val title: String, val start: Int, val headerEnd: Int) {
        /** Each statement's value: names and texts as strings, a `direction` as its [FlowDirection]. */
        val list = ArrayList<Any>()
    }

    private class SubgraphBuilder(
        val id: String,
        val title: String,
        val members: List<String>,
        val direction: FlowDirection?,
        val range: SourceRange,
    ) {
        val classes = ArrayList<String>()
        val styles = ArrayList<String>()
    }

    private val frames = ArrayList<Frame>()

    // The last `\n` of the source (not the appended one): a statement is complete when one comes after it.
    private val lastNewline: Int

    // A line that the next text may still turn into one token: Mermaid's `.*direction\s+(TB|BT|RL|LR)`,
    // `accTitle\s*:` and `accDescr\s*[:{]` match across line breaks (`\s` takes `\n`). The statements
    // ending on it, from [heldStart] to [heldEnd], stay incomplete; [heldEnd] is -1 for none.
    private val heldStart: Int
    private val heldEnd: Int

    // Whether the token being parsed is inside an attribute block, for lenient mode's skip.
    private var inBlock = false

    // A problem already said that the input ended inside something (a block, a description).
    private var endReported = false

    init {
        var k = ctx.virtualNewline - 1
        while (k >= 0 && text[k] != '\n') k--
        lastNewline = k
        val held = ctx.heldWordEnd()
        heldEnd = held
        var h = held - 1
        while (h >= 0 && text[h] != '\n') h--
        heldStart = h + 1
    }

    /** Whether a statement whose content ends at [contentEnd] ends on the held line. */
    private fun held(contentEnd: Int): Boolean = heldEnd >= 0 && contentEnd > heldStart && contentEnd <= heldEnd

    fun parse(): ParseResult {
        val section = ErConfigSection()
        val reader = ctx.readConfig(section)
        if (ctx.stopped) return ctx.result(null)
        tokens = ErLexer(text).tokenize()
        var i = 0
        if (type(0) == ErTok.ER_DIAGRAM) {
            statement(0, 1, StatementKind.HEADER)
            i = 1
        } else {
            // Mermaid's detector takes `erDiagramX`; its lexer does not.
            problem(0, ErTok.ER_DIAGRAM, "Expected 'erDiagram', found ${describe(0)}")
            if (ctx.stopped) return ctx.result(null)
            i = skip(0, 0)
        }
        // Tokens the work budget has been charged for: one unit per token passed, plus one per loop step.
        var charged = 0
        while (!ctx.stopped) {
            if (!ctx.step(start(i), maxOf(0, i - charged) + 1L)) break
            charged = maxOf(charged, i)
            val t = type(i)
            if (t == ErTok.NEWLINE) {
                i++
                continue
            }
            if (t == ErTok.EOF || t == ErTok.END) {
                if (t == ErTok.END) {
                    // The input ended in the style state (white space took the last line break): no EOF token.
                    if (!endReported) problem(i, -1, "Expected a line break, found the end of the input")
                }
                closeAll()
                break
            }
            inBlock = false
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

    private fun type(i: Int): Int = if (i < tokens.size) tokens.types[i] else ErTok.END

    private fun start(i: Int): Int = if (i < tokens.size) tokens.starts[i] else text.length

    private fun end(i: Int): Int = if (i < tokens.size) tokens.ends[i] else text.length

    private fun tokenText(i: Int): String = text.substring(start(i), end(i))

    /** A quoted token's text without its quotes (Mermaid's `replace(/"/g, '')`: only the two are quotes). */
    private fun unquoted(i: Int): String {
        val s = start(i)
        val e = end(i)
        return if (e - s >= 2) text.substring(s + 1, e - 1) else ""
    }

    private fun isChar(i: Int, c: Char): Boolean = type(i) == ErTok.CHAR && end(i) == start(i) + 1 && text[start(i)] == c

    /** What a token is called in a message. */
    private fun describe(i: Int): String = when (type(i)) {
        ErTok.NEWLINE -> "a line break"
        ErTok.EOF, ErTok.END -> "the end of the input"
        ErTok.END_KW -> "'" + text.substring(start(i), minOf(end(i), start(i) + 3)) + "'"
        else -> "'" + ctx.quote(tokenText(i)) + "'"
    }

    // ---- Problems ----

    /**
     * Reports what is wrong at token [i], where [expected] (a token type, or -1) was wanted: an
     * unclosed quote, a character no rule reads, a keyword where a name goes, or [message].
     */
    private fun problem(i: Int, expected: Int, message: String) {
        val t = type(i)
        when {
            isChar(i, '"') -> ctx.problem(DiagnosticCode.UNTERMINATED, "A quoted text is not closed with '\"'", start(i), end(i))
            t == ErTok.ERROR || (t == ErTok.CHAR && !(inBlock && (isChar(i, '?') || isChar(i, ',')))) ->
                ctx.problem(DiagnosticCode.UNRECOGNIZED_TEXT, "Unrecognized text ${describe(i)}", start(i), end(i))
            expected == NAME && isKeyword(t) ->
                ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, "${describe(i)} is a keyword and cannot be an entity name", start(i), keywordEnd(i))
            else -> ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, message, start(i), keywordEnd(i))
        }
    }

    /** The end of token [i] for a range: `end` without the white space its rule takes. */
    private fun keywordEnd(i: Int): Int = if (type(i) == ErTok.END_KW) minOf(end(i), start(i) + 3) else end(i)

    private fun isKeyword(t: Int): Boolean =
        ErTok.isCardinality(t) || t == ErTok.IDENTIFYING || t == ErTok.NON_IDENTIFYING || t == ErTok.END_KW ||
            t == ErTok.SUBGRAPH || t == ErTok.CLASSDEF || t == ErTok.CLASS || t == ErTok.STYLE || t == ErTok.ER_DIAGRAM

    /**
     * Lenient mode's skip over a statement that failed at token [at] and started at [first]: to the
     * end of the attribute block it failed in, else through the next line break (blocks skipped
     * whole), stopping before an `end` or the end of the input. Records the statement as skipped.
     */
    private fun skip(first: Int, at: Int): Int {
        var k = at
        // A statement the end of the input cut short is not over: more text may mend it.
        var cutShort = type(at) == ErTok.END || type(at) == ErTok.EOF
        if (inBlock) {
            while (type(k) != ErTok.BLOCK_STOP && type(k) != ErTok.END) k++
            if (type(k) == ErTok.BLOCK_STOP) k++ else cutShort = true
        } else if (k == first && type(k) == ErTok.END_KW) {
            // A stray `end` took the line break with it.
            k++
        } else {
            var depth = 0
            while (true) {
                val t = type(k)
                if (t == ErTok.END || t == ErTok.EOF) {
                    // The lexer ended inside something (no EOF token): the statement runs to the end.
                    if (t == ErTok.END) cutShort = true
                    break
                }
                if (depth == 0 && t == ErTok.END_KW && k > first) break
                if (depth == 0 && t == ErTok.NEWLINE) break
                if (isChar(k, '"')) cutShort = true
                if (t == ErTok.BLOCK_START) depth++
                if (t == ErTok.BLOCK_STOP && depth > 0) depth--
                k++
            }
        }
        inBlock = false
        val last = if (k > first) k else first + 1
        statement(first, last, StatementKind.SKIPPED, !cutShort)
        return last
    }

    /**
     * Records the statement of tokens [first] until [last] (exclusive): through the line break after
     * it when that is next, and complete when the source has a line break after it (statements need
     * no separator, so the last one on a line is not known to be over until the line ends). [complete]
     * false keeps it incomplete regardless.
     */
    private fun statement(first: Int, last: Int, kind: StatementKind, complete: Boolean = true) {
        val s = start(first)
        val contentEnd = keywordEnd(last - 1)
        var e = contentEnd
        if (type(last) == ErTok.NEWLINE && start(last) < ctx.virtualNewline) e = start(last) + 1
        ctx.addStatement(s, maxOf(s, e), kind, complete && contentEnd <= lastNewline && !held(contentEnd))
    }

    // ---- Statements ----

    /**
     * Parses the statement at token [i]. Returns the token after it; or, when it fails, `-(k + 1)`
     * for the token [k] it failed at, after reporting the problem.
     */
    private fun statementAt(i: Int): Int {
        val t = type(i)
        return when (t) {
            ErTok.END_KW -> closeSubgraph(i)
            ErTok.SUBGRAPH -> openSubgraph(i)
            ErTok.ACC_TITLE -> {
                if (type(i + 1) != ErTok.ACC_TITLE_VALUE) return fail(i + 1, -1, "Expected an accessibility title, found ${describe(i + 1)}")
                val value = MermaidLexing.accTitle(MermaidLexing.jsTrim(tokenText(i + 1)))
                accTitle = value
                hand(value)
                statement(i, i + 2, StatementKind.ACCESSIBILITY)
                i + 2
            }
            ErTok.ACC_DESCR -> {
                if (type(i + 1) != ErTok.ACC_DESCR_VALUE) return fail(i + 1, -1, "Expected an accessibility description, found ${describe(i + 1)}")
                val value = MermaidLexing.jsTrim(tokenText(i + 1))
                accDescr = MermaidLexing.accDescription(value)
                hand(value)
                statement(i, i + 2, StatementKind.ACCESSIBILITY)
                i + 2
            }
            ErTok.ACC_DESCR_MULTILINE_VALUE -> {
                val keyword = accDescrStart(start(i))
                if (end(i) >= text.length) {
                    // `accDescr {` with no `}`: Mermaid's lexer runs to the end and the grammar never sees EOF.
                    ctx.problem(DiagnosticCode.UNTERMINATED, "An accessibility description is not closed with '}'", keyword, keyword + 8)
                    endReported = true
                    return -(i + 1)
                }
                val value = MermaidLexing.jsTrim(tokenText(i))
                accDescr = MermaidLexing.accDescription(value)
                hand(value)
                // The span starts at `accDescr`, before the token (the rule that opens the block makes none).
                var close = end(i)
                if (close < text.length && text[close] == '}') close++
                val e = if (type(i + 1) == ErTok.NEWLINE && start(i + 1) < ctx.virtualNewline) start(i + 1) + 1 else close
                ctx.addStatement(keyword, e, StatementKind.ACCESSIBILITY, close <= lastNewline && !held(close))
                i + 1
            }
            ErTok.DIRECTION_TB, ErTok.DIRECTION_BT, ErTok.DIRECTION_RL, ErTok.DIRECTION_LR -> {
                val d = DIRECTIONS[t - ErTok.DIRECTION_TB]
                val frame = frames.lastOrNull()
                if (frame == null) direction = d else frame.list.add(d)
                statement(i, i + 1, StatementKind.DIRECTION)
                i + 1
            }
            ErTok.CLASSDEF, ErTok.STYLE -> styleStatement(i)
            ErTok.CLASS -> classStatement(i)
            else -> {
                if (!ErTok.isName(t)) {
                    val inside = if (frames.isEmpty()) "" else ", 'end'"
                    return fail(i, NAME, "Expected an entity, a relationship or a statement$inside, found ${describe(i)}")
                }
                entityStatement(i)
            }
        }
    }

    /** Where the `accDescr` keyword of the block whose value starts at [valueStart] starts. */
    private fun accDescrStart(valueStart: Int): Int {
        var s = valueStart - 1
        while (s > 0 && text[s] != '{') s--
        s--
        while (s > 0 && CharClasses.isJsSpace(text[s])) s--
        return maxOf(0, s - 7)
    }

    /** Reports the problem at token [k] and returns the failure value for [statementAt]. */
    private fun fail(k: Int, expected: Int, message: String): Int {
        problem(k, expected, message)
        return -(k + 1)
    }

    /** Hands [value] up to the open subgraph, as the grammar's `document` collects statement values. */
    private fun hand(value: Any) {
        frames.lastOrNull()?.list?.add(value)
    }

    /** An entity name at [i] (quotes removed from a quoted one), or null. */
    private fun nameAt(i: Int): String? {
        val t = type(i)
        if (!ErTok.isName(t)) return null
        return if (t == ErTok.ENTITY_NAME) unquoted(i) else tokenText(i)
    }

    /** `idList`: names separated by commas, from [i]. Returns the token after it; [out] gets the names. */
    private fun idList(i: Int, out: MutableList<String>, what: String): Int {
        var k = i
        while (true) {
            val t = type(k)
            if (t != ErTok.UNICODE_TEXT && t != ErTok.STYLE_TEXT) return fail(k, -1, "Expected $what, found ${describe(k)}")
            out.add(tokenText(k))
            k++
            if (type(k) != ErTok.COMMA) return k
            k++
        }
    }

    private fun isStyleComponent(t: Int): Boolean = t == ErTok.STYLE_TEXT || t == ErTok.NUM || t == ErTok.COLON || t == ErTok.BRKT

    /** `classDef ids styles` and `style ids styles`, then `;` or a line break. */
    private fun styleStatement(i: Int): Int {
        val isClassDef = type(i) == ErTok.CLASSDEF
        val ids = ArrayList<String>()
        var k = idList(i + 1, ids, if (isClassDef) "a class name" else "an entity name")
        if (k < 0) return k
        val styles = ArrayList<String>()
        val styleStarts = ArrayList<Int>()
        val styleEnds = ArrayList<Int>()
        while (true) {
            if (!isStyleComponent(type(k))) return styleFail(i, k)
            val s = start(k)
            val b = StringBuilder()
            while (isStyleComponent(type(k))) {
                b.append(tokenText(k))
                k++
            }
            styles.add(b.toString())
            styleStarts.add(s)
            styleEnds.add(end(k - 1))
            if (type(k) != ErTok.COMMA) break
            k++
        }
        val sep = type(k)
        if (sep != ErTok.SEMI && sep != ErTok.NEWLINE && sep != ErTok.EOF) {
            return styleFail(i, k)
        }
        for (n in styles.indices) {
            val why = ElementStyles.problem(styles[n]) ?: continue
            ctx.warning(DiagnosticCode.INVALID_STYLE_VALUE, why, styleStarts[n], styleEnds[n])
        }
        if (isClassDef) addClass(ids, styles) else addCssStyles(ids, styles)
        hand(tokenText(i))
        return separated(i, k, StatementKind.STYLE)
    }

    /**
     * Records the statement from token [i] whose separator (`;`, a line break or EOF) is token [k],
     * and returns the token after it. It is complete when the source holds the separator; EOF is left
     * for the loop.
     */
    private fun separated(i: Int, k: Int, kind: StatementKind): Int {
        val s = start(i)
        when (type(k)) {
            ErTok.SEMI -> {
                ctx.addStatement(s, end(k), kind, !held(end(k)))
                return k + 1
            }
            ErTok.NEWLINE -> {
                val real = start(k) < ctx.virtualNewline
                ctx.addStatement(s, if (real) start(k) + 1 else end(k - 1), kind, real && !held(end(k - 1)))
                return k + 1
            }
            else -> {
                statement(i, k, kind)
                return k
            }
        }
    }

    /**
     * The first line break inside the style statement at token [i], before token [k]: white space
     * before a line break takes the break with it in Mermaid's style lexer, so the statement goes on
     * into the next line. -1 when there is none.
     */
    private fun joinedBreak(i: Int, k: Int): Int {
        val to = minOf(start(k), text.length)
        for (q in start(i) until to) if (text[q] == '\n') return q
        return -1
    }

    /** The problem of the style statement at [i] at token [k]: why the styles stop there. */
    private fun styleFail(i: Int, k: Int): Int {
        val br = joinedBreak(i, k)
        if (br < 0) {
            val t = type(k)
            if (t == ErTok.SEMI || t == ErTok.NEWLINE || t == ErTok.EOF || t == ErTok.COMMA || t == ErTok.END) {
                return fail(k, -1, "Expected a style such as 'fill:#f9f', found ${describe(k)}")
            }
            return fail(k, -1, "Expected a line break or ';' after the styles, found ${describe(k)}")
        }
        var ws = br
        while (ws > 0 && text[ws - 1] != '\n' && CharClasses.isJsSpace(text[ws - 1])) ws--
        val code = if (type(k) == ErTok.ERROR) DiagnosticCode.UNRECOGNIZED_TEXT else DiagnosticCode.UNEXPECTED_TOKEN
        val message = "White space at the end of a '${tokenText(i)}' line joins the next line to it, which Mermaid then rejects; remove it"
        ctx.problem(code, message, ws, br)
        return -(k + 1)
    }

    /** `class ids classes`. */
    private fun classStatement(i: Int): Int {
        val ids = ArrayList<String>()
        var k = idList(i + 1, ids, "an entity name")
        if (k < 0) return k
        val names = ArrayList<String>()
        k = idList(k, names, "a class name")
        if (k < 0) return k
        setClass(ids, names)
        hand(tokenText(i))
        statement(i, k, StatementKind.STYLE)
        return k
    }

    /** The parts of an attribute block, from its `{` at [i]; the token after its `}`, or a failure. */
    private fun attributeBlock(i: Int, out: MutableList<ErAttribute>): Int {
        inBlock = true
        var k = i + 1
        if (type(k) == ErTok.BLOCK_STOP) {
            inBlock = false
            return k + 1
        }
        while (true) {
            if (type(k) == ErTok.END) {
                ctx.problem(DiagnosticCode.UNTERMINATED, "An attribute block is not closed with '}'", start(i), end(i))
                endReported = true
                return -(k + 1)
            }
            if (type(k) != ErTok.ATTRIBUTE_WORD) return fail(k, -1, "Expected an attribute type, found ${describe(k)}")
            var attrType = tokenText(k)
            k++
            if (isChar(k, '?')) {
                attrType += "?"
                k++
            }
            if (type(k) == ErTok.END) {
                ctx.problem(DiagnosticCode.UNTERMINATED, "An attribute block is not closed with '}'", start(i), end(i))
                endReported = true
                return -(k + 1)
            }
            if (type(k) != ErTok.ATTRIBUTE_WORD) return fail(k, -1, "Expected an attribute name after the type, found ${describe(k)}")
            val name = tokenText(k)
            k++
            val keys = ArrayList<String>()
            if (type(k) == ErTok.ATTRIBUTE_KEY) {
                keys.add(tokenText(k))
                k++
                while (isChar(k, ',')) {
                    k++
                    if (type(k) != ErTok.ATTRIBUTE_KEY) return fail(k, -1, "Expected a key (PK, FK or UK) after ',', found ${describe(k)}")
                    keys.add(tokenText(k))
                    k++
                }
            }
            var comment = ""
            if (type(k) == ErTok.COMMENT) {
                comment = unquoted(k)
                k++
            }
            out.add(ErAttribute(attrType, name, keys, comment))
            if (type(k) == ErTok.BLOCK_STOP) {
                inBlock = false
                return k + 1
            }
        }
    }

    /** An entity, its alias, classes and attributes, or a relationship. */
    private fun entityStatement(i: Int): Int {
        val a = nameAt(i) ?: return fail(i, NAME, "Expected an entity name, found ${describe(i)}")
        var k = i + 1
        if (type(k) == ErTok.SQS) {
            val alias = nameAt(k + 1) ?: return fail(k + 1, NAME, "Expected an alias after '[', found ${describe(k + 1)}")
            k += 2
            if (type(k) != ErTok.SQE) return fail(k, -1, "Expected ']' after the alias, found ${describe(k)}")
            k++
            val classes = ArrayList<String>()
            if (type(k) == ErTok.STYLE_SEPARATOR) {
                k = idList(k + 1, classes, "a class name after ':::'")
                if (k < 0) return k
            }
            var attributes: ArrayList<ErAttribute>? = null
            if (type(k) == ErTok.BLOCK_START) {
                attributes = ArrayList()
                k = attributeBlock(k, attributes)
                if (k < 0) return k
            }
            if (!fits(a, null, attributes?.size ?: 0, false, i, k)) return -(k + 1)
            addEntity(a, alias, i)
            if (attributes != null) addAttributes(a, attributes)
            if (classes.isNotEmpty()) setClass(listOf(a), classes)
            hand(a)
            statement(i, k, StatementKind.DECLARATION)
            return k
        }
        val classes = ArrayList<String>()
        if (type(k) == ErTok.STYLE_SEPARATOR) {
            k = idList(k + 1, classes, "a class name after ':::'")
            if (k < 0) return k
        }
        if (ErTok.isCardinality(type(k))) {
            val cardB = cardinality(type(k))
            k++
            val rel = type(k)
            if (rel != ErTok.IDENTIFYING && rel != ErTok.NON_IDENTIFYING) {
                return fail(k, -1, "Expected '--' or '..' after the cardinality, found ${describe(k)}")
            }
            k++
            if (!ErTok.isCardinality(type(k))) return fail(k, -1, "Expected a cardinality such as '|{' or 'o{', found ${describe(k)}")
            val cardA = cardinality(type(k))
            k++
            val bAt = k
            val b = nameAt(k) ?: return fail(k, NAME, "Expected an entity name after the relationship, found ${describe(k)}")
            k++
            val classesB = ArrayList<String>()
            if (type(k) == ErTok.STYLE_SEPARATOR) {
                k = idList(k + 1, classesB, "a class name after ':::'")
                if (k < 0) return k
            }
            if (type(k) != ErTok.COLON) return fail(k, -1, "Expected ':' and a label after the relationship, found ${describe(k)}")
            k++
            val rt = type(k)
            if (rt != ErTok.WORD && rt != ErTok.ENTITY_NAME && rt != ErTok.UNICODE_TEXT) {
                return fail(k, -1, "Expected a relationship label after ':', found ${describe(k)}")
            }
            val role = if (rt == ErTok.UNICODE_TEXT) tokenText(k) else unquoted(k)
            k++
            if (!fits(a, b, 0, true, i, k)) return -(k + 1)
            addEntity(a, null, i)
            addEntity(b, null, bAt)
            addRelationship(a, role, b, cardA, cardB, rel == ErTok.IDENTIFYING, i, k)
            if (classes.isNotEmpty()) setClass(listOf(a), classes)
            if (classesB.isNotEmpty()) setClass(listOf(b), classesB)
            hand(a)
            hand(b)
            statement(i, k, StatementKind.GRAPH)
            return k
        }
        var attributes: ArrayList<ErAttribute>? = null
        if (type(k) == ErTok.BLOCK_START) {
            attributes = ArrayList()
            k = attributeBlock(k, attributes)
            if (k < 0) return k
        }
        if (!fits(a, null, attributes?.size ?: 0, false, i, k)) return -(k + 1)
        addEntity(a, null, i)
        if (attributes != null) addAttributes(a, attributes)
        if (classes.isNotEmpty()) setClass(listOf(a), classes)
        hand(a)
        statement(i, k, StatementKind.DECLARATION)
        return k
    }

    private fun cardinality(t: Int): ErCardinality = when (t) {
        ErTok.ZERO_OR_ONE -> ErCardinality.ZERO_OR_ONE
        ErTok.ZERO_OR_MORE -> ErCardinality.ZERO_OR_MORE
        ErTok.ONE_OR_MORE -> ErCardinality.ONE_OR_MORE
        ErTok.ONLY_ONE -> ErCardinality.ONLY_ONE
        else -> ErCardinality.MD_PARENT
    }

    /**
     * Whether a statement adding the entities [a] and [b] (null for none), [attributes] attributes and
     * (with [relationship]) a relationship fits the limits; if not, the limit error over tokens
     * [first] until [last].
     */
    private fun fits(a: String, b: String?, attributes: Int, relationship: Boolean, first: Int, last: Int): Boolean {
        val s = start(first)
        val e = end(last - 1)
        var added = 0
        if (!entityIndex.containsKey(a)) added++
        if (b != null && b != a && !entityIndex.containsKey(b)) added++
        if (added > 0 && ctx.overLimit(entityNames.size + added - 1, ctx.limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "entities", s, e)) return false
        if (relationship && ctx.overLimit(relationships.size, ctx.limits.maxEdges, DiagnosticCode.TOO_MANY_EDGES, "relationships", s, e)) return false
        if (attributes > 0 && ctx.overLimit(attributeCount + attributes - 1, ctx.limits.maxMembers, DiagnosticCode.TOO_MANY_MEMBERS, "attributes", s, e)) return false
        return true
    }

    // ---- Subgraphs ----

    private fun openSubgraph(i: Int): Int {
        val id = nameAt(i + 1) ?: return fail(i + 1, NAME, "Expected a subgraph id after 'subgraph', found ${describe(i + 1)}")
        var k = i + 2
        var title = id
        if (type(k) == ErTok.SQS) {
            k++
            val first = nameAt(k) ?: return fail(k, NAME, "Expected a subgraph title after '[', found ${describe(k)}")
            val b = StringBuilder(first)
            k++
            while (true) {
                val more = nameAt(k) ?: break
                b.append(' ').append(more)
                k++
            }
            if (type(k) != ErTok.SQE) return fail(k, -1, "Expected ']' after the subgraph title, found ${describe(k)}")
            k++
            title = b.toString()
        }
        val sep = type(k)
        if (sep != ErTok.NEWLINE && sep != ErTok.EOF) {
            return fail(k, -1, "Expected a line break after the subgraph header, found ${describe(k)}")
        }
        if (frames.size + 1 > ctx.limits.maxSubgraphDepth) {
            val message = "Subgraph '${ctx.quote(MermaidLexing.jsTrim(id))}' would be nested more than ${ctx.limits.maxSubgraphDepth} deep"
            ctx.fatal(DiagnosticCode.SUBGRAPHS_TOO_DEEP, message, start(i), end(k - 1), ctx.mode == ParseMode.STRICT)
            return -(k + 1)
        }
        frames.add(Frame(id, title, start(i), end(k - 1)))
        return separated(i, k, StatementKind.SUBGRAPH)
    }

    private fun closeSubgraph(i: Int): Int {
        val frame = frames.lastOrNull() ?: return fail(i, -1, "'end' closes no subgraph")
        if (ctx.overLimit(subgraphs.size, ctx.limits.maxSubgraphs, DiagnosticCode.TOO_MANY_SUBGRAPHS, "subgraphs", frame.start, frame.headerEnd)) {
            return -(i + 1)
        }
        val id = MermaidLexing.jsTrim(frame.id)
        val members = membersOf(frame)
        if (nestingWith(id, members) > ctx.limits.maxSubgraphDepth) {
            val message = "Subgraph '${ctx.quote(id)}' would be nested more than ${ctx.limits.maxSubgraphDepth} deep"
            ctx.fatal(DiagnosticCode.SUBGRAPHS_TOO_DEEP, message, frame.start, frame.headerEnd, ctx.mode == ParseMode.STRICT)
            return -(i + 1)
        }
        frames.removeAt(frames.size - 1)
        addSubGraph(frame, id, members, ctx.range(frame.start, keywordEnd(i)))
        hand(id)
        statement(i, i + 1, StatementKind.END)
        return i + 1
    }

    /** At the end of the input: each subgraph still open is not closed (an error in strict mode). */
    private fun closeAll() {
        while (frames.isNotEmpty() && !ctx.stopped) {
            val frame = frames.removeAt(frames.size - 1)
            ctx.problem(DiagnosticCode.UNTERMINATED, "A subgraph is not closed with 'end'", frame.start, frame.headerEnd)
        }
    }

    // ---- The database (ErDB) ----

    private fun addEntity(name: String, alias: String?, at: Int) {
        val k = entityIndex[name]
        if (k == null) {
            entityIndex[name] = entityNames.size
            entityNames.add(name)
            entityAlias.add(alias)
            entityAttributes.add(ArrayList())
            entityClasses.add(ArrayList())
            entityStyles.add(ArrayList())
            entityRanges.add(ctx.range(start(at), end(at)))
        } else if (entityAlias[k] == null && alias != null) {
            entityAlias[k] = alias
        }
    }

    private fun addAttributes(name: String, attributes: List<ErAttribute>) {
        val k = entityIndex[name] ?: return
        entityAttributes[k].addAll(attributes)
        attributeCount += attributes.size
    }

    private fun addRelationship(a: String, role: String, b: String, cardA: ErCardinality, cardB: ErCardinality, identifying: Boolean, first: Int, last: Int) {
        val pair = a + "\u0000" + b
        // Names may begin or end with '-', so two pairs can join to the same text ("A-" and "B", "A"
        // and "-B"): raise n past the ids earlier relationships have, so each id is unique.
        var n = pairCount[pair] ?: 0
        var id = "edge:" + a + "--" + b + "#" + n
        while (relationshipIds.contains(id)) {
            n++
            id = "edge:" + a + "--" + b + "#" + n
        }
        pairCount[pair] = n + 1
        relationshipIds.add(id)
        relationships.add(ErRelationship(id, a, b, role, cardA, cardB, identifying, ctx.range(start(first), end(last - 1))))
    }

    /**
     * One unit per item [ids] store: [count] each for the entity and the subgraph an id names. Ids may
     * repeat, and each stores every item again (ids × items, as Mermaid does), so the statement's items
     * are charged before any is stored: one past the budget stops before it builds anything. Then each
     * id is a unit and a check as it stores its items ([chargeId]). False once the work budget stops the
     * parse.
     */
    private fun chargeItems(ids: List<String>, count: Int): Boolean {
        var items = 0L
        for (id in ids) {
            if (entityIndex.containsKey(id)) items += count
            if (subgraphLookup.containsKey(id)) items += count
        }
        return !ctx.rejected && ctx.charge(items)
    }

    /** One unit for an id about to store its items, a check; false once the work budget stops the parse. */
    private fun chargeId(): Boolean = !ctx.rejected && ctx.charge(1)

    private fun addCssStyles(ids: List<String>, styles: List<String>) {
        if (!chargeItems(ids, styles.size)) return
        for (id in ids) {
            if (!chargeId()) return
            val k = entityIndex[id]
            if (k != null) entityStyles[k].addAll(styles)
            val s = subgraphLookup[id]
            if (s != null) subgraphs[s].styles.addAll(styles)
        }
    }

    /**
     * addClass: the text styles made once for all the ids; one unit per declaration stored, charged before
     * any is (ids × declarations), and one per id, a check as it stores them.
     */
    private fun addClass(ids: List<String>, styles: List<String>) {
        val textStyles = ArrayList<String>()
        for (s in styles) {
            if (s.indexOf("color") >= 0) {
                val at = s.indexOf("fill")
                textStyles.add(if (at < 0) s else s.substring(0, at) + "bgFill" + s.substring(at + 4))
            }
        }
        if (ctx.rejected || !ctx.charge(ids.size.toLong() * (styles.size + textStyles.size))) return
        for (id in ids) {
            if (!chargeId()) return
            var k = classDefIndex[id]
            if (k == null) {
                k = classDefIds.size
                classDefIndex[id] = k
                classDefIds.add(id)
                classDefStyles.add(ArrayList())
                classDefTextStyles.add(ArrayList())
            }
            classDefTextStyles[k].addAll(textStyles)
            classDefStyles[k].addAll(styles)
        }
    }

    private fun setClass(ids: List<String>, classNames: List<String>) {
        if (!chargeItems(ids, classNames.size)) return
        for (id in ids) {
            if (!chargeId()) return
            val k = entityIndex[id]
            if (k != null) entityClasses[k].addAll(classNames)
            val s = subgraphLookup[id]
            if (s != null) subgraphs[s].classes.addAll(classNames)
        }
    }

    /** ErDB's addSubGraph's members: without duplicates, directions or names an earlier subgraph has. */
    private fun membersOf(frame: Frame): List<String> {
        val seen = HashSet<String>() // lookup only, never iterated
        val members = ArrayList<String>()
        for (item in frame.list) {
            val s = item as? String ?: continue
            val trimmed = MermaidLexing.jsTrim(s)
            if (trimmed.isEmpty() || !seen.add(trimmed)) continue
            if (!claimer.containsKey(s)) members.add(s)
        }
        return members
    }

    /**
     * How deep subgraph [id] would nest subgraphs once it takes [members]: [id]'s own chain of
     * subgraphs up, each counted once, or a member's height added to the chain above it. That bounds
     * the scene's nesting, which only leaves links out ([SceneEr] breaks a ring of subgraphs that take
     * each other wherever it comes to it). Where [id] takes the top of its own chain, closing a ring,
     * the count may take some of the ring's subgraphs twice, which only makes the limit stricter for
     * rings, which Mermaid does not lay out either. Earlier `end`s kept every chain within the depth
     * limit, so this takes at most that many steps.
     */
    private fun nestingWith(id: String, members: List<String>): Int {
        val taken = HashSet<String>(members) // lookup only, never iterated
        // [id]'s chain up as it will be: a member on it leads back to [id], closing a ring.
        val position = HashMap<String, Int>() // lookup only, never iterated
        var up = 0
        var at: String? = id
        while (at != null && !position.containsKey(at)) {
            up++
            position[at] = up
            if (up > ctx.limits.maxSubgraphDepth) return up
            at = if (taken.contains(at)) id else claimer[at]
        }
        var deepest = up
        for (m in members) {
            val below = height[m] ?: continue
            // A member on the chain: from below it the chain comes round to the subgraphs before it.
            val p = position[m]
            val depth = below + (if (p == null) up else p - 1)
            if (depth > deepest) deepest = depth
        }
        return deepest
    }

    /** ErDB's addSubGraph, with [members] from [membersOf]; also the heights of [id] and the subgraphs above it. */
    private fun addSubGraph(frame: Frame, id: String, members: List<String>, range: SourceRange) {
        var dir: FlowDirection? = null
        for (item in frame.list) {
            if (item is FlowDirection) dir = item
        }
        var h = height[id] ?: 1
        for (m in members) {
            claimer[m] = id
            val below = height[m]
            if (m != id && below != null && below + 1 > h) h = below + 1
        }
        height[id] = h
        // Up the chain while a height grows, once round a ring at most.
        val seen = HashSet<String>() // lookup only, never iterated
        seen.add(id)
        var child = id
        var p = claimer[id]
        while (p != null && seen.add(p)) {
            val grown = (height[child] ?: 1) + 1
            if ((height[p] ?: 1) >= grown) break
            height[p] = grown
            child = p
            p = claimer[p]
        }
        subgraphLookup[id] = subgraphs.size
        subgraphs.add(SubgraphBuilder(id, MermaidLexing.jsTrim(frame.title), members, dir, range))
    }

    private fun model(reader: ConfigReader?, section: ErConfigSection): ErModel {
        val entities = ArrayList<ErEntity>(entityNames.size)
        for (k in entityNames.indices) {
            val name = entityNames[k]
            entities.add(ErEntity(name, "node:$name", entityAlias[k], entityAttributes[k], entityClasses[k], entityStyles[k], entityRanges[k]))
        }
        val subs = ArrayList<ErSubgraph>(subgraphs.size)
        for (s in subgraphs) subs.add(ErSubgraph(s.id, "cluster:" + s.id, s.title, s.members, s.direction, s.classes, s.styles, s.range))
        val defs = ArrayList<FlowClassDef>(classDefIds.size)
        for (k in classDefIds.indices) defs.add(FlowClassDef(classDefIds[k], classDefStyles[k], classDefTextStyles[k]))
        return ErModel(
            direction, entities, relationships, subs, defs, accTitle, accDescr, reader?.title,
            reader?.themeVariables() ?: emptyList(), section.settings(),
        )
    }

    companion object {
        /** `expected` for a place an entity name goes. */
        private const val NAME = -2

        private val DIRECTIONS = arrayOf(FlowDirection.TB, FlowDirection.BT, FlowDirection.RL, FlowDirection.LR)
    }
}
