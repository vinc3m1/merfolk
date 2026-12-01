package com.makeramen.merfolk.core

// The C4 diagram parser: internal. Port changes line by line to C4Parser.swift.
//
// After Mermaid 12.2.0's c4Diagram.jison grammar (diagrams/c4/parser/, MIT, Copyright (c) 2022
// mzhx.meng@gmail.com and Copyright (c) 2014 - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md),
// walked by hand: no recursion, a frame per open boundary. merfolk's changes: merfolk's diagnostics,
// statement spans, limits and lenient mode, and each statement applied to the database once it has
// parsed (C4Db.kt).
//
// The grammar's statements, as its rules accept them:
// - The header (`C4Context`, …) and a line break, then at least one statement, then the end.
// - A statement is an element, relationship, update or boundary (a diagram statement), or a title,
//   `accDescription`, `accTitle:` or `accDescr` (another statement). Two statements need a line break
//   between them, except that a diagram statement may follow another statement directly
//   (`accDescr {…}Person(…)`); line breaks are one token, so a blank line is one break.
// - A boundary is its keyword and arguments, then `{` and a line break, or a line break and `{` (and
//   perhaps a line break); then at least one diagram statement first, any statements after; then `}`.
// - Every keyword takes at least one argument in `( … )`.
// Quirks kept, because Mermaid has them: `title` and `accDescription` take the rest of the line up to
// `#` or `;` without trimming it; `accTitle` sets the title, not an accessibility title; any direction
// token is rejected (the database has no setDirection); `System_Boundary(b)` with one argument puts
// its `SYSTEM` where the label belongs (JavaScript's splice past the end).

internal class C4Parser(private val ctx: ParseContext) {
    private val enc = ClassEntityText(ctx.text)
    private val t = enc.text
    private lateinit var tokens: C4Tokens
    private lateinit var db: C4Db
    private var serial = 0
    private var c4Type = ""

    /** One frame per open boundary, the top level first; the database's boundary stack moves with it ([closeBoundary]). */
    private val frames = arrayListOf(Frame(0, Place.START_TOP))

    /** Where the innermost block is. */
    private var place: Place
        get() = frames[frames.size - 1].place
        set(v) {
            frames[frames.size - 1].place = v
        }

    private val elementIds = ArrayList<String>()
    private val boundaryIds = ArrayList<String>()
    private val usedIds = HashSet<String>() // lookup only, never iterated
    private val heldFrom: Int = ctx.holdFrom(heldStart(ctx.text, ctx.virtualNewline))

    fun parse(): ParseResult {
        val section = C4ConfigSection()
        val reader = ctx.readConfig(section)
        if (ctx.stopped) return ctx.result(null)
        db = C4Db(section.wrapValue())
        boundaryIds.add("boundary:global")
        usedIds.add("boundary:global")
        tokens = C4Lexer(t).tokenize()
        var i = 0
        // `graphConfig: C4_* NEWLINE statements EOF`.
        if (type(i) == C4Tok.HEADER) {
            c4Type = C4Tok.HEADERS[tokens.aux[i]]
            val nl = i + 1
            if (type(nl) == C4Tok.NEWLINE) {
                ctx.addStatement(start(i), breakEnd(nl), StatementKind.HEADER, complete(nl))
                i = nl + 1
            } else {
                ctx.addStatement(start(i), end(i), StatementKind.HEADER, false)
                problem(nl, "Expected a line break after '$c4Type', found ${describe(nl)}")
                if (ctx.stopped) return ctx.result(null)
                i = nl
            }
        } else {
            if (type(i) == C4Tok.DIRECTION) {
                directionProblem(i)
            } else {
                problem(i, "Expected 'C4Context', 'C4Container', 'C4Component', 'C4Dynamic' or 'C4Deployment', found ${describe(i)}")
            }
            if (ctx.stopped) return ctx.result(null)
            i = skip(i, i)
        }
        while (!ctx.stopped) {
            if (!ctx.step(start(i))) break
            val ty = type(i)
            if (ty == C4Tok.END) {
                if (ctx.mode == ParseMode.STRICT) problem(i, "Expected the end of the input")
                break
            }
            if (ty == C4Tok.EOF) {
                if (frames.size > 1) {
                    problem(i, "Expected '}' to close '${keywordAt(frames[frames.size - 1].opener)}', found the end of the input")
                    if (ctx.stopped) break
                    while (frames.size > 1) closeBoundary()
                }
                if (place == Place.START_TOP) {
                    problem(i, "Expected a C4 statement, found the end of the input")
                    if (ctx.stopped) break
                }
                if (type(i + 1) != C4Tok.END) problem(i + 1, "Expected the end of the input, found ${describe(i + 1)}")
                break
            }
            if (ty == C4Tok.NEWLINE) {
                if (place == Place.AFTER_OTHER || place == Place.AFTER_DIAGRAM) {
                    place = if (place == Place.AFTER_OTHER) Place.AFTER_OTHER_BREAK else Place.AFTER_DIAGRAM_BREAK
                    i++
                    continue
                }
                problem(i, "Expected a C4 statement, found a line break")
                if (ctx.stopped) break
                i++
                continue
            }
            if (ty == C4Tok.RBRACE) {
                if (frames.size == 1) {
                    problem(i, "Unexpected '}': no boundary is open")
                    if (ctx.stopped) break
                    i = skip(i, i)
                    continue
                }
                if (place == Place.START_BODY) {
                    problem(i, "A boundary needs an element, a relationship or another boundary first, found '}'")
                    if (ctx.stopped) break
                }
                closeBoundary()
                place = Place.AFTER_DIAGRAM
                val after = i + 1
                span(i, after, StatementKind.END)
                i = after
                continue
            }
            val other = isOther(ty)
            if (!other && ty != C4Tok.KEYWORD) {
                when (ty) {
                    C4Tok.DIRECTION -> directionProblem(i)
                    C4Tok.HEADER -> problem(i, "'${C4Tok.HEADERS[tokens.aux[i]]}' may only start the diagram")
                    else -> problem(i, "Expected a C4 statement, found ${describe(i)}")
                }
                if (ctx.stopped) break
                i = skip(i, i)
                continue
            }
            // Where the statement may stand.
            if (place == Place.START_BODY && other) {
                problem(i, "A boundary needs an element, a relationship or another boundary first, found ${describe(i)}")
                if (ctx.stopped) break
            } else if (place == Place.AFTER_DIAGRAM || (place == Place.AFTER_OTHER && other)) {
                problem(i, "Expected a line break before ${describe(i)}")
                if (ctx.stopped) break
            }
            val after = if (other) otherStatement(i) else diagramStatement(i)
            if (after < 0) {
                if (ctx.stopped) break
                i = skip(i, -after - 1)
                continue
            }
            i = after
        }
        if (ctx.stopped && ctx.rejected) return ctx.result(null)
        return ctx.result(model(section, reader))
    }

    private fun model(section: C4ConfigSection, reader: ConfigReader?): C4Model {
        val elements = ArrayList<C4Element>(db.shapes.size)
        for (k in db.shapes.indices) elements.add(C4Element(elementIds[k], db.shapes[k].fields(), db.shapes[k].range))
        val boundaries = ArrayList<C4Boundary>(db.boundaries.size)
        for (k in db.boundaries.indices) boundaries.add(C4Boundary(boundaryIds[k], db.boundaries[k].fields(), db.boundaries[k].range))
        val rels = ArrayList<C4Rel>(db.rels.size)
        for (k in db.rels.indices) rels.add(C4Rel("rel:$k", db.rels[k].fields(), db.rels[k].range))
        return C4Model(
            c4Type, elements, boundaries, rels, db.title, db.accDescr, db.shapeInRow, db.boundaryInRow, section.settings(),
            reader?.title, reader?.themeVariables() ?: emptyList(),
        )
    }

    // ---- Tokens ----

    private fun type(i: Int): Int = if (i < tokens.size) tokens.types[i] else C4Tok.END

    private fun start(i: Int): Int = if (i < tokens.size) enc.start(tokens.starts[i]) else ctx.text.length

    private fun end(i: Int): Int = if (i < tokens.size) enc.end(tokens.starts[i], tokens.ends[i]) else ctx.text.length

    /** Token [i]'s text as Mermaid's database sees it (placeholders and all). */
    private fun raw(i: Int): String = t.substring(tokens.starts[i], tokens.ends[i])

    private fun isOther(ty: Int): Boolean =
        ty == C4Tok.TITLE || ty == C4Tok.ACC_DESCRIPTION || ty == C4Tok.ACC_TITLE || ty == C4Tok.ACC_DESCR ||
            ty == C4Tok.ACC_DESCR_MULTILINE_VALUE

    private fun keywordAt(i: Int): String = if (type(i) == C4Tok.KEYWORD) C4Tok.KEYWORDS[tokens.aux[i]].word else "?"

    private fun describe(i: Int): String = when (type(i)) {
        C4Tok.NEWLINE -> "a line break"
        C4Tok.EOF, C4Tok.END -> "the end of the input"
        C4Tok.EOF_IN_STRUCT -> "the end of the input"
        C4Tok.ERROR -> "'" + unrecognized(i) + "'"
        C4Tok.LBRACE -> "'{'"
        C4Tok.RBRACE -> "'}'"
        C4Tok.KEYWORD -> "'" + C4Tok.KEYWORDS[tokens.aux[i]].word + "'"
        C4Tok.HEADER -> "'" + C4Tok.HEADERS[tokens.aux[i]] + "'"
        C4Tok.TITLE -> "'title'"
        C4Tok.ACC_DESCRIPTION -> "'accDescription'"
        C4Tok.ACC_TITLE -> "'accTitle'"
        C4Tok.ACC_DESCR, C4Tok.ACC_DESCR_MULTILINE_VALUE -> "'accDescr'"
        C4Tok.DIRECTION -> "a direction"
        else -> "'" + ctx.quote(ClassEntityText.decode(MermaidLexing.jsTrim(raw(i)))) + "'"
    }

    /** The character no rule reads at error token [i] (a surrogate pair whole). */
    private fun unrecognized(i: Int): String {
        val s = start(i)
        val text = ctx.text
        if (s >= text.length) return ""
        val e = if (Character.isHighSurrogate(text[s]) && s + 1 < text.length && Character.isLowSurrogate(text[s + 1])) s + 2 else s + 1
        return text.substring(s, e)
    }

    /** Whether the line break of NEWLINE token [i] is in the source, and nothing after it could still join the statement. */
    private fun complete(i: Int): Boolean {
        // A `}` after a statement on its line ends it too.
        if (type(i) == C4Tok.RBRACE) return !(heldFrom >= 0 && start(i) >= heldFrom)
        if (type(i) != C4Tok.NEWLINE) return false
        val b = firstBreak(i)
        return b < ctx.virtualNewline && !(heldFrom >= 0 && b >= heldFrom)
    }

    /** The first line break in NEWLINE token [i], in [ctx]'s text. */
    private fun firstBreak(i: Int): Int {
        var k = start(i)
        val e = end(i)
        while (k < e && ctx.text[k] != '\n') k++
        return k
    }

    /** Where a statement ending at separator token [i] ends: after its line break, else where the token starts. */
    private fun breakEnd(i: Int): Int {
        if (type(i) != C4Tok.NEWLINE) return minOf(start(i), ctx.virtualNewline)
        val b = firstBreak(i)
        return if (b < ctx.virtualNewline) b + 1 else minOf(start(i), ctx.virtualNewline)
    }

    /** A statement span from token [first] to its separator, token [after] (a line break makes it complete). */
    private fun span(first: Int, after: Int, kind: StatementKind) {
        val s = start(first)
        val e = maxOf(s, breakEnd(after))
        ctx.addStatement(s, e, kind, complete(after))
    }

    // ---- Problems ----

    /** Reports what is wrong at token [i]: a lexical error, the end of the input, or [message]. */
    private fun problem(i: Int, message: String) {
        val ty = type(i)
        if (ty == C4Tok.ERROR) {
            val s = start(i)
            ctx.problem(DiagnosticCode.UNRECOGNIZED_TEXT, "Unrecognized text '${unrecognized(i)}'", s, s + unrecognized(i).length)
            return
        }
        if (ty == C4Tok.END || i >= tokens.size) {
            ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, message, ctx.virtualNewline, ctx.virtualNewline)
            return
        }
        ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, message, start(i), maxOf(start(i), minOf(end(i), ctx.virtualNewline)))
    }

    private fun directionProblem(i: Int) {
        ctx.problem(
            C4Family.DIRECTION_STATEMENT,
            "A C4 diagram has no direction: Mermaid's C4 grammar reads 'direction' here and then fails",
            start(i), maxOf(start(i), minOf(end(i), ctx.virtualNewline)),
        )
    }

    private fun fail(at: Int, message: String): Int {
        problem(at, message)
        return -(at + 1)
    }

    /**
     * Lenient mode's skip over a statement that failed at token [at] and started at token [first]:
     * through the next line break (or to the end). Records the statement as skipped; what follows
     * stands as it would after the line break.
     */
    private fun skip(first: Int, at: Int): Int {
        var k = maxOf(at, first)
        while (type(k) != C4Tok.NEWLINE && type(k) != C4Tok.EOF && type(k) != C4Tok.END) k++
        val s = start(first)
        ctx.addStatement(s, maxOf(s, breakEnd(k)), StatementKind.SKIPPED, complete(k))
        if (place != Place.START_TOP && place != Place.START_BODY) place = Place.AFTER_DIAGRAM_BREAK
        return if (type(k) == C4Tok.NEWLINE) k + 1 else k
    }

    // ---- Statements ----

    /** A title or accessibility statement at token [i]: the token after it, or `-(k + 1)` for the token [k] it failed at. */
    private fun otherStatement(i: Int): Int {
        val ty = type(i)
        var k = i + 1
        when (ty) {
            C4Tok.TITLE -> db.title = ClassEntityText.decode(raw(i).substring(6))
            C4Tok.ACC_DESCRIPTION -> db.accDescr = MermaidLexing.accDescription(ClassEntityText.decode(raw(i).substring(15)))
            C4Tok.ACC_TITLE, C4Tok.ACC_DESCR -> {
                // The lexer always follows them with their value; at the end of the input it is empty and Jison's end follows.
                val value = ClassEntityText.decode(MermaidLexing.jsTrim(raw(k)))
                if (type(k + 1) == C4Tok.END) {
                    return fail(k + 1, "Expected a value after '${if (ty == C4Tok.ACC_TITLE) "accTitle" else "accDescr"}:' on the same line, found the end of the input")
                }
                if (ty == C4Tok.ACC_TITLE) db.title = value else db.accDescr = MermaidLexing.accDescription(value)
                k++
            }
            else -> {
                if (tokens.ends[i] >= t.length) {
                    ctx.problem(DiagnosticCode.UNTERMINATED, "An accessibility description is not closed with '}'", accDescrKeyword(start(i)), ctx.virtualNewline)
                    return -(i + 2)
                }
                db.accDescr = MermaidLexing.accDescription(ClassEntityText.decode(MermaidLexing.jsTrim(raw(i))))
            }
        }
        val kind = if (ty == C4Tok.TITLE) StatementKind.TITLE else StatementKind.ACCESSIBILITY
        span(i, k, kind)
        place = Place.AFTER_OTHER
        return k
    }

    /** Where the `accDescr` keyword before a multi-line value at [valueStart] starts. */
    private fun accDescrKeyword(valueStart: Int): Int {
        var k = valueStart - 1
        while (k >= 0 && ctx.text[k] != '{') k--
        k--
        while (k >= 0 && CharClasses.isJsSpace(ctx.text[k])) k--
        return maxOf(0, k - 7)
    }

    /** An element, relationship, update or boundary at keyword token [i]: the token after it, or a failure. */
    private fun diagramStatement(i: Int): Int {
        val kw = C4Tok.KEYWORDS[tokens.aux[i]]
        val args = ArrayList<C4Value>()
        var k = i + 1
        while (C4Tok.isAttribute(type(k))) {
            when (type(k)) {
                C4Tok.STR -> args.add(C4Value.str(ClassEntityText.decode(MermaidLexing.jsTrim(raw(k)))))
                C4Tok.ATTRIBUTE_EMPTY -> args.add(C4Value.str(""))
                else -> {
                    if (type(k + 1) != C4Tok.STR_VALUE) {
                        return fail(k + 1, "Expected a value in quotes after '$" + ctx.quote(ClassEntityText.decode(MermaidLexing.jsTrim(raw(k)))) + "=', found ${valueFound(k + 1)}")
                    }
                    serial++
                    args.add(
                        C4Value(
                            C4ValueForm.OBJECT, ClassEntityText.decode(MermaidLexing.jsTrim(raw(k + 1))),
                            ClassEntityText.decode(MermaidLexing.jsTrim(raw(k))), 0.0, serial,
                        ),
                    )
                    k++
                }
            }
            k++
        }
        if (args.isEmpty()) {
            if (type(k) == C4Tok.EOF_IN_STRUCT || type(k) == C4Tok.END) return fail(k, "Expected '(' and the arguments of '${kw.word}', found the end of the input")
            return fail(k, "Expected the arguments of '${kw.word}' in '( … )', found ${describe(k)}")
        }
        if (type(k) == C4Tok.END) {
            ctx.problem(DiagnosticCode.UNTERMINATED, "The arguments of '${kw.word}' are not closed with ')'", start(i), ctx.virtualNewline)
            return -(k + 1)
        }
        val range = ctx.range(start(i), maxOf(start(i), minOf(start(k), ctx.virtualNewline)))
        if (C4Tok.opensBoundary(tokens.aux[i])) return boundaryStart(i, k, kw, args, range)
        // The separator after it: a line break, `}`, the end; nothing else.
        val ty = type(k)
        if (ty != C4Tok.NEWLINE && ty != C4Tok.RBRACE && ty != C4Tok.EOF) {
            return fail(k, "Expected a line break after '${kw.word}( … )', found ${describe(k)}")
        }
        if (!apply(kw, args, range, i, k)) return -(k + 1)
        span(i, k, statementKind(kw.action))
        place = Place.AFTER_DIAGRAM
        return k
    }

    private fun valueFound(k: Int): String = when (type(k)) {
        C4Tok.END -> "the end of the input"
        C4Tok.ERROR -> "'" + unrecognized(k) + "'"
        else -> describe(k)
    }

    private fun statementKind(action: Int): StatementKind = when (action) {
        C4Tok.REL, C4Tok.REL_INDEX -> StatementKind.GRAPH
        C4Tok.UPDATE_ELEMENT_STYLE, C4Tok.UPDATE_REL_STYLE -> StatementKind.STYLE
        C4Tok.UPDATE_LAYOUT_CONFIG -> StatementKind.SETTING
        else -> StatementKind.DECLARATION
    }

    /**
     * `boundaryStartStatement`: after the arguments at token [k0], `{` and a line break, or a line break,
     * `{` and perhaps another. The boundary opens; the token after it starts the body.
     */
    private fun boundaryStart(i: Int, k0: Int, kw: C4Tok.Keyword, args: ArrayList<C4Value>, range: SourceRange): Int {
        val last: Int // the separator token the statement's span ends at
        if (type(k0) == C4Tok.LBRACE) {
            if (type(k0 + 1) != C4Tok.NEWLINE) return fail(k0 + 1, "Expected a line break after '{', found ${describe(k0 + 1)}")
            last = k0 + 1
        } else if (type(k0) == C4Tok.NEWLINE) {
            if (type(k0 + 1) != C4Tok.LBRACE) return fail(k0 + 1, "Expected '{' after '${kw.word}( … )', found ${describe(k0 + 1)}")
            last = if (type(k0 + 2) == C4Tok.NEWLINE) k0 + 2 else k0 + 1
        } else {
            return fail(k0, "Expected '{' after '${kw.word}( … )', found ${describe(k0)}")
        }
        if (ctx.overLimit(frames.size - 1, ctx.limits.maxSubgraphDepth, DiagnosticCode.SUBGRAPHS_TOO_DEEP, "nested boundaries", start(i), start(last))) return -(last + 1)
        if (!apply(kw, args, range, i, k0)) return -(last + 1)
        if (type(last) == C4Tok.LBRACE) {
            // `{` with the body on its line: the statement is the keyword through the `{`.
            ctx.addStatement(start(i), maxOf(start(i), end(last)), StatementKind.SUBGRAPH, !(heldFrom >= 0 && end(last) > heldFrom))
        } else {
            span(i, last, StatementKind.SUBGRAPH)
        }
        // The database opened the boundary in [apply]; its frame opens here.
        place = Place.AFTER_DIAGRAM
        frames.add(Frame(i, Place.START_BODY))
        return last + 1
    }

    /** The innermost boundary closes: its frame, and the database's boundary with it. */
    private fun closeBoundary() {
        db.close()
        frames.removeAt(frames.size - 1)
    }

    /** The grammar's action for keyword [kw] with [args]; false after a limit stopped the parse. */
    private fun apply(kw: C4Tok.Keyword, args: ArrayList<C4Value>, range: SourceRange, i: Int, k: Int): Boolean {
        when (kw.action) {
            C4Tok.PERSON_OR_SYSTEM, C4Tok.CONTAINER, C4Tok.COMPONENT -> {
                val alias = args[0]
                val isNew = !db.hasShape(alias)
                if (isNew && ctx.overLimit(db.shapes.size + db.boundaries.size - 1, ctx.limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "elements", start(i), start(k))) return false
                if (kw.action == C4Tok.PERSON_OR_SYSTEM) db.addPersonOrSystem(kw.kind, args, range) else db.addContainer(kw.kind, args, range)
                if (isNew) elementIds.add(newId("element:", alias, db.shapes.size - 1))
            }
            C4Tok.BOUNDARY, C4Tok.CONTAINER_BOUNDARY, C4Tok.NODE -> {
                val alias = args[0]
                val isNew = !db.hasBoundary(alias)
                if (isNew && ctx.overLimit(db.boundaries.size - 1, ctx.limits.maxSubgraphs, DiagnosticCode.TOO_MANY_SUBGRAPHS, "boundaries", start(i), start(k))) return false
                if (isNew && ctx.overLimit(db.shapes.size + db.boundaries.size - 1, ctx.limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "elements", start(i), start(k))) return false
                if (kw.action == C4Tok.NODE) {
                    db.addDeploymentNode(kw.kind, args, range)
                } else {
                    // `$2.splice(2, 0, kind)`: past the end of a shorter list it goes last.
                    if (kw.kind.isNotEmpty()) args.add(minOf(2, args.size), C4Value.str(kw.kind))
                    db.addBoundary(if (kw.action == C4Tok.CONTAINER_BOUNDARY) "container" else "system", args, range)
                }
                if (isNew) boundaryIds.add(newId("boundary:", alias, db.boundaries.size - 1))
            }
            C4Tok.REL, C4Tok.REL_INDEX -> {
                val list: List<C4Value> = if (kw.action == C4Tok.REL_INDEX) args.subList(minOf(1, args.size), args.size) else args
                val adds = list.size >= 3 && !db.hasRel(list[0], list[1])
                if (adds && ctx.overLimit(db.rels.size, ctx.limits.maxEdges, DiagnosticCode.TOO_MANY_EDGES, "relationships", start(i), start(k))) return false
                db.addRel(kw.kind, list, range)
            }
            C4Tok.UPDATE_ELEMENT_STYLE -> db.updateElementStyle(args)
            C4Tok.UPDATE_REL_STYLE -> db.updateRelStyle(args)
            else -> db.updateLayoutConfig(args)
        }
        return true
    }

    /** [prefix] and [alias] when it is a string no other element has taken, else [prefix], `#` and [index]. */
    private fun newId(prefix: String, alias: C4Value, index: Int): String {
        val id = if (alias.form == C4ValueForm.STRING && !usedIds.contains(prefix + alias.text)) prefix + alias.text else "$prefix#$index"
        usedIds.add(id)
        return id
    }

    /**
     * What came last in a block, and whether a line break followed it: a diagram statement may
     * follow another statement directly, any other statement needs the break.
     */
    private enum class Place {
        /** Nothing yet at the top level. */
        START_TOP,

        /** A boundary's body has just opened: a diagram statement must come first. */
        START_BODY,

        /** A title or accessibility statement. */
        AFTER_OTHER,

        /** A title or accessibility statement and a line break. */
        AFTER_OTHER_BREAK,

        /** A diagram statement (an element, relationship, update or boundary). */
        AFTER_DIAGRAM,

        /** A diagram statement and a line break, or a skipped statement and its line. */
        AFTER_DIAGRAM_BREAK,
    }

    /** A block being read: the top level, or the boundary keyword token [opener] opened. */
    private class Frame(val opener: Int, var place: Place)

    private companion object {
        val HELD_WORDS = arrayOf("acctitle", "accdescr", "title", "accdescription")

        /**
         * Where [text] before [end] ends with something later text may still join across a line break:
         * `accTitle` or `accDescr` and white space (perhaps with their `:` or `{`), or a bare `title` or
         * `accDescription` (their `\s` may be the line break, and the value the next line). -1 when not.
         */
        fun heldStart(text: String, end: Int): Int {
            var q = end - 1
            while (q >= 0 && CharClasses.isJsSpace(text[q])) q--
            if (q < 0) return -1
            var r = q
            val punct = text[r] == ':' || text[r] == '{'
            if (punct) {
                r--
                while (r >= 0 && CharClasses.isJsSpace(text[r])) r--
            }
            if (r < 0) return -1
            for (w in HELD_WORDS) {
                if (punct && (w == "title" || w == "accdescription")) continue
                val s = r - w.length + 1
                if (s < 0) continue
                var ok = true
                for (k in w.indices) {
                    val c = text[s + k]
                    if (c != w[k] && !(c in 'A'..'Z' && c + 32 == w[k])) ok = false
                }
                if (ok && (s == 0 || !CharClasses.isWord(text[s - 1]))) return s
            }
            return -1
        }
    }
}
