package com.makeramen.merfolk.core

// The requirement diagram parser: internal. Port changes line by line to RequirementParser.swift.
//
// After Mermaid 12.2.0's requirementDiagram.jison grammar and RequirementDB (diagrams/requirement/,
// MIT License, Copyright (c) 2014 - 2022 Knut Sveidqvist), with obsidianmd/pele@3a2f075's hand-written
// parser and database (src/diagrams/requirement/parser.ts, db.ts; MIT License, Copyright (c) 2026
// kepano) as the guide; see THIRD_PARTY_NOTICES.md. merfolk's changes: merfolk's diagnostics,
// statement spans, limits and lenient mode. What Mermaid does, kept:
// - Before `requirementDiagram` only `accTitle` and `accDescr`; the header needs a line break after it.
// - Statements need no separator between them; a requirement or element body needs a line break after
//   its `{` and after each field. A field given twice keeps its first value (the grammar is right
//   recursive, so the database sees the fields last to first). `risk` and `verifymethod` take their
//   keywords only (`high`, `test`, any case), the other fields a string.
// - A requirement or element declared again keeps its first fields (and gets the new `:::` classes).
// - `style a,b fill:red,stroke:blue` stops at the first name that is neither a requirement nor an
//   element; `class` and `:::` copy a class's styles when it is defined, `classDef` copies its styles
//   to every node that already has the class; `default` is every node's first class. A style is its
//   tokens joined without the spaces between them; `%` and `.` in one are errors.
// - A relationship may name what does not exist (Mermaid's renderer then fails; merfolk leaves the
//   line out of the drawing).

internal class RequirementParser(private val ctx: ParseContext) {
    private val enc = ClassEntityText(ctx.text)
    private val t = enc.text
    private lateinit var tokens: ReqTokens

    // The database.
    private var direction = FlowDirection.TB
    private var accTitle: String? = null
    private var accDescr: String? = null
    private val requirementNames = ArrayList<String>()
    private val requirements = HashMap<String, Node>() // lookup only, never iterated
    private val elementNames = ArrayList<String>()
    private val elements = HashMap<String, Node>() // lookup only, never iterated
    private val relationships = ArrayList<RequirementRelationship>()
    private val classIds = ArrayList<String>()
    private val classes = HashMap<String, ClassDef>() // lookup only, never iterated

    /** A requirement or element as the database holds it, its classes and styles still growing. */
    private class Node(
        val name: String,
        val type: String,
        val fields: Array<String>,
        val range: SourceRange,
    ) {
        val classes = arrayListOf("default")
        val styles = ArrayList<String>()

        /** [classes] as a set, for defineClass's `classes.includes(id)`. */
        val classSet = hashSetOf("default")
    }

    private class ClassDef(val id: String) {
        val styles = ArrayList<String>()
        val textStyles = ArrayList<String>()
    }

    // Where the appended line break is in the encoded text (its last character: anything from here on
    // is not in the source), and, in the parser's text, the line the next text may still turn into one
    // token (MermaidLexing.heldWordEnd: `direction`, `accTitle`, `accDescr`).
    private val sourceEnd: Int = t.length - 1
    private val heldStart: Int
    private val heldEnd: Int

    // A problem already said that the input ended inside something.
    private var endReported = false

    init {
        val held = ctx.heldWordEnd()
        heldEnd = held
        var h = held - 1
        while (h >= 0 && ctx.text[h] != '\n') h--
        heldStart = h + 1
    }

    fun parse(): ParseResult {
        val reader = ctx.readConfig(RequirementFamily.configSection())
        if (ctx.stopped) return ctx.result(null)
        tokens = RequirementLexer(t).tokenize()
        var i = 0
        // `directive NEWLINE? …` before the header.
        while (isDirective(type(i)) && !ctx.stopped) {
            val next = statement(i)
            i = if (next < 0) skip(i, -next - 1) else next
            if (type(i) == ReqTok.NEWLINE) i++
        }
        if (ctx.stopped) return finish(reader)
        if (type(i) == ReqTok.RD && type(i + 1) == ReqTok.NEWLINE) {
            ctx.addStatement(start(i), lineEnd(i + 1), StatementKind.HEADER, inSource(i + 1))
            i += 2
        } else {
            val at = if (type(i) == ReqTok.RD) i + 1 else i
            // Mermaid's detector takes `requirement` and `requirementDiagramX`; its lexer does not.
            val message = if (type(i) == ReqTok.RD) "Expected a line break after 'requirementDiagram', found ${describe(at)}" else "Expected 'requirementDiagram', found ${describe(at)}"
            problem(at, message)
            if (ctx.stopped) return finish(reader)
            i = skip(i, at)
        }
        // Tokens the work budget has been charged for: one unit per token passed, plus one per loop step.
        var charged = 0
        while (!ctx.stopped) {
            if (!ctx.step(start(i), maxOf(0, i - charged) + 1L)) break
            charged = maxOf(charged, i)
            val k = type(i)
            if (k == ReqTok.NEWLINE) {
                i++
                continue
            }
            if (k == ReqTok.EOF || k == ReqTok.END) {
                if (k == ReqTok.END && !endReported) {
                    // The input ended in the style state: Mermaid's grammar gets no EOF token.
                    problem(i, "Expected a line break, found the end of the input")
                }
                break
            }
            val next = statement(i)
            i = if (next < 0) skip(i, -next - 1) else next
        }
        return finish(reader)
    }

    private fun finish(reader: ConfigReader?): ParseResult {
        if (ctx.stopped && ctx.rejected) return ctx.result(null)
        val reqs = ArrayList<Requirement>(requirementNames.size)
        for (name in requirementNames) {
            val n = requirements[name] ?: continue
            reqs.add(
                Requirement(
                    n.name, "requirement:" + n.name, n.type, n.fields[0], n.fields[1], n.fields[2], n.fields[3], n.classes,
                    n.styles, n.range,
                ),
            )
        }
        val els = ArrayList<RequirementElement>(elementNames.size)
        for (name in elementNames) {
            val n = elements[name] ?: continue
            els.add(RequirementElement(n.name, "element:" + n.name, n.type, n.fields[0], n.classes, n.styles, n.range))
        }
        val defs = ArrayList<RequirementClassDef>(classIds.size)
        for (id in classIds) {
            val c = classes[id] ?: continue
            defs.add(RequirementClassDef(c.id, c.styles.toList(), c.textStyles.toList()))
        }
        val model = RequirementModel(
            direction, reqs, els, relationships.toList(), defs, accTitle, accDescr, reader?.title, reader?.themeVariables() ?: emptyList(),
        )
        return ctx.result(model)
    }

    // ---- Tokens ----

    private fun type(i: Int): Int = if (i < tokens.size) tokens.types[i] else ReqTok.END

    private fun tokStart(i: Int): Int = if (i < tokens.size) tokens.starts[i] else t.length

    private fun tokEnd(i: Int): Int = if (i < tokens.size) tokens.ends[i] else t.length

    /** Token [i]'s start in the parser's text. */
    private fun start(i: Int): Int = enc.start(tokStart(i))

    /** Token [i]'s end in the parser's text. */
    private fun end(i: Int): Int = enc.end(tokStart(i), tokEnd(i))

    /** A string token's value, with Mermaid's entity placeholders turned back into `#name;`. */
    private fun value(i: Int): String = ClassEntityText.decode(tokens.texts[i] ?: t.substring(tokStart(i), tokEnd(i)))

    private fun isDirective(k: Int): Boolean = k == ReqTok.ACC_TITLE || k == ReqTok.ACC_DESCR || k == ReqTok.ACC_DESCR_BLOCK

    private fun isString(k: Int): Boolean = k == ReqTok.UNQSTRING || k == ReqTok.QSTRING

    private fun describe(i: Int): String = when (type(i)) {
        ReqTok.NEWLINE -> "a line break"
        ReqTok.EOF, ReqTok.END -> "the end of the input"
        ReqTok.QSTRING -> "\"" + ctx.quote(value(i)) + "\""
        else -> "'" + ctx.quote(ClassEntityText.decode(t.substring(tokStart(i), tokEnd(i)))) + "'"
    }

    /** Whether the line break token [i] (or what ends the statement before it) is in the source. */
    private fun inSource(i: Int): Boolean = type(i) == ReqTok.NEWLINE && tokStart(i) < sourceEnd

    /** The end of the first line break of the NEWLINE token [i], in the parser's text, or its start for another token. */
    private fun lineEnd(i: Int): Int {
        if (type(i) != ReqTok.NEWLINE) return start(i)
        val s = tokStart(i)
        val nl = t.indexOf('\n', s)
        return enc.start(if (nl in s until tokEnd(i)) nl + 1 else tokEnd(i))
    }

    /** Whether a statement whose last token is [last] is complete: the source holds what ends it, and its line is not held. */
    private fun completeAfter(last: Int): Boolean {
        val e = end(last)
        if (heldEnd >= 0 && e > heldStart && e <= heldEnd) return false
        if (type(last + 1) == ReqTok.END || type(last + 1) == ReqTok.EOF) return false
        // A string runs to what stops it: that must be in the source (not the appended line break).
        return tokStart(last + 1) < sourceEnd
    }

    /** Reports what is wrong at token [i]: a strict-mode error or a lenient warning. */
    private fun problem(i: Int, message: String) {
        val k = type(i)
        when {
            k == ReqTok.ERROR -> {
                val s = start(i)
                ctx.problem(DiagnosticCode.UNRECOGNIZED_TEXT, "Unrecognized text '" + ctx.text.substring(s, end(i)) + "'", s, end(i))
            }
            (k == ReqTok.END || k == ReqTok.EOF || (k == ReqTok.QSTRING && tokStart(i) >= sourceEnd)) &&
                tokens.endState == RequirementLexer.STRING -> {
                if (endReported) return
                endReported = true
                // The string the input ends inside: the last one that is not the empty one at the end.
                var s = i
                while (s > 0 && (type(s) != ReqTok.QSTRING || tokStart(s) >= t.length)) s--
                val from = maxOf(0, start(s) - 1)
                ctx.problem(DiagnosticCode.UNTERMINATED, "A quoted text is not closed with '\"'", from, maxOf(from, ctx.virtualNewline))
            }
            else -> {
                if (k == ReqTok.END || k == ReqTok.EOF) {
                    if (endReported) return
                    endReported = true
                }
                ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, message, start(i), maxOf(end(i), start(i)))
            }
        }
    }

    /**
     * After a problem at token [at] in the statement that starts at token [first]: in strict mode
     * parsing has stopped; in lenient mode the rest of the line is skipped and recorded as a skipped
     * statement. Returns the token to go on from.
     */
    private fun skip(first: Int, at: Int): Int {
        if (ctx.stopped) return tokens.size
        var k = at
        while (type(k) != ReqTok.NEWLINE && type(k) != ReqTok.EOF && type(k) != ReqTok.END) k++
        // A requirement or element whose header failed: its body goes with it, to its `}`.
        val head = type(first)
        if ((head == ReqTok.ELEMENT || (head >= ReqTok.REQUIREMENT && head <= ReqTok.DESIGN_CONSTRAINT)) && at < k) {
            var opened = false
            for (q in first until k) if (type(q) == ReqTok.STRUCT_START) opened = true
            if (opened) {
                var q = k
                while (type(q) != ReqTok.STRUCT_STOP && type(q) != ReqTok.EOF && type(q) != ReqTok.END) q++
                if (type(q) == ReqTok.STRUCT_STOP) {
                    ctx.addStatement(start(first), end(q), StatementKind.SKIPPED, tokStart(q) < sourceEnd)
                    return q + 1
                }
                k = q
            }
        }
        if (type(k) != ReqTok.NEWLINE) {
            ctx.addStatement(start(first), maxOf(start(first), ctx.virtualNewline), StatementKind.SKIPPED, false)
            return k
        }
        ctx.addStatement(start(first), lineEnd(k), StatementKind.SKIPPED, inSource(k))
        return k + 1
    }

    // ---- Statements ----

    /** One statement from token [i]: the index after it, or `-(at) - 1` for a problem at token `at`. */
    private fun statement(i: Int): Int {
        val k = type(i)
        when {
            k == ReqTok.ACC_TITLE -> {
                val v = i + 1
                accTitle = MermaidLexing.accTitle(MermaidLexing.jsTrim(value(v)))
                ctx.addStatement(start(i), end(v), StatementKind.ACCESSIBILITY, completeAfter(v))
                return v + 1
            }
            k == ReqTok.ACC_DESCR -> {
                val v = i + 1
                accDescr = MermaidLexing.accDescription(MermaidLexing.jsTrim(value(v)))
                ctx.addStatement(start(i), end(v), StatementKind.ACCESSIBILITY, completeAfter(v))
                return v + 1
            }
            k == ReqTok.ACC_DESCR_BLOCK -> {
                // `accDescr {` (no token in Mermaid), its value (none when the block is empty), then `}`.
                var v = i + 1
                val hasValue = type(v) == ReqTok.ACC_DESCR_MULTILINE_VALUE
                val e = if (hasValue) tokEnd(v) else tokEnd(i)
                if (e >= t.length || t[e] != '}') {
                    if (!endReported) {
                        endReported = true
                        ctx.problem(DiagnosticCode.UNTERMINATED, "An accessibility description is not closed with '}'", start(i), maxOf(start(i), ctx.virtualNewline))
                    }
                    return -(i + 1) - 1
                }
                if (hasValue) {
                    accDescr = MermaidLexing.accDescription(MermaidLexing.jsTrim(value(v)))
                    v++
                }
                ctx.addStatement(start(i), enc.start(e + 1), StatementKind.ACCESSIBILITY, e < sourceEnd)
                return v
            }
            k >= ReqTok.DIRECTION_TB && k <= ReqTok.DIRECTION_LR -> {
                direction = when (k) {
                    ReqTok.DIRECTION_TB -> FlowDirection.TB
                    ReqTok.DIRECTION_BT -> FlowDirection.BT
                    ReqTok.DIRECTION_RL -> FlowDirection.RL
                    else -> FlowDirection.LR
                }
                ctx.addStatement(start(i), end(i), StatementKind.DIRECTION, completeAfter(i))
                return i + 1
            }
            k >= ReqTok.REQUIREMENT && k <= ReqTok.DESIGN_CONSTRAINT -> return block(i, true)
            k == ReqTok.ELEMENT -> return block(i, false)
            k == ReqTok.STYLE || k == ReqTok.CLASSDEF || k == ReqTok.CLASS -> return styleStatement(i)
            isString(k) -> return relationship(i)
            k == ReqTok.TITLE -> {
                problem(i, "Mermaid's requirement diagrams have no 'title' statement")
                return -i - 1
            }
            else -> {
                problem(i, "Expected a requirement, an element, a relationship or a style, found ${describe(i)}")
                return -i - 1
            }
        }
    }

    /** A comma-separated list of names from token [i] (ALPHA, or a string): the names and the index after them, or null. */
    private fun idList(i: Int, out: MutableList<String>): Int {
        var k = i
        while (true) {
            val tk = type(k)
            if (tk != ReqTok.ALPHA && !isString(tk)) {
                problem(k, "Expected a name, found ${describe(k)}")
                return -k - 1
            }
            out.add(value(k))
            k++
            if (type(k) != ReqTok.COMMA) return k
            k++
        }
    }

    /** A requirement or element: its header, its body, then the database's addRequirement or addElement. */
    private fun block(first: Int, requirement: Boolean): Int {
        var i = first
        val kind = type(i)
        i++
        if (!isString(type(i))) {
            problem(i, "Expected the ${if (requirement) "requirement" else "element"}'s name, found ${describe(i)}")
            return -i - 1
        }
        val name = value(i)
        val nameAt = i
        i++
        val classNames = ArrayList<String>()
        var hasClasses = false
        if (type(i) == ReqTok.STYLE_SEPARATOR) {
            hasClasses = true
            val next = idList(i + 1, classNames)
            if (next < 0) return next
            i = next
        }
        if (type(i) != ReqTok.STRUCT_START) {
            problem(i, "Expected '{' after the name, found ${describe(i)}")
            return -i - 1
        }
        i++
        if (type(i) != ReqTok.NEWLINE) {
            problem(i, "Expected a line break after '{', found ${describe(i)}")
            return -i - 1
        }
        i++
        // The body: fields, each on a line of its own, then `}`. The first of a repeated field wins.
        val fields = arrayOf("", "", "", "")
        val given = BooleanArray(4)
        var closed = -1
        while (!ctx.stopped) {
            val k = type(i)
            if (k == ReqTok.STRUCT_STOP) {
                closed = i
                i++
                break
            }
            if (k == ReqTok.NEWLINE) {
                i++
                continue
            }
            if (k == ReqTok.EOF || k == ReqTok.END) {
                if (!endReported) {
                    endReported = true
                    ctx.problem(
                        DiagnosticCode.UNTERMINATED,
                        "The ${if (requirement) "requirement" else "element"} '${ctx.quote(name)}' is not closed with '}'",
                        start(first), maxOf(start(first), ctx.virtualNewline),
                    )
                }
                if (ctx.stopped) return tokens.size
                break
            }
            val slot = field(k, requirement)
            var bad = -1
            if (slot < 0) {
                val expected = if (requirement) "'id', 'text', 'risk', 'verifymethod' or '}'" else "'type', 'docref' or '}'"
                problem(i, "Expected $expected, found ${describe(i)}")
                bad = i
            } else if (type(i + 1) != ReqTok.COLONSEP) {
                problem(i + 1, "Expected ':' after '${ctx.quote(t.substring(tokStart(i), tokEnd(i)))}', found ${describe(i + 1)}")
                bad = i + 1
            } else {
                val v = i + 2
                val vk = type(v)
                val text: String? = when {
                    requirement && slot == 2 -> if (vk >= ReqTok.LOW_RISK && vk <= ReqTok.HIGH_RISK) RISKS[vk - ReqTok.LOW_RISK] else null
                    requirement && slot == 3 -> if (vk >= ReqTok.VERIFY_ANALYSIS && vk <= ReqTok.VERIFY_TEST) METHODS[vk - ReqTok.VERIFY_ANALYSIS] else null
                    isString(vk) -> value(v)
                    else -> null
                }
                if (text == null) {
                    val what = if (requirement && slot == 2) {
                        "'low', 'medium' or 'high'"
                    } else if (requirement && slot == 3) {
                        "'analysis', 'demonstration', 'inspection' or 'test'"
                    } else {
                        "a string"
                    }
                    problem(v, "Expected $what, found ${describe(v)}")
                    bad = v
                } else if (type(v + 1) != ReqTok.NEWLINE) {
                    problem(v + 1, "Expected a line break after the field, found ${describe(v + 1)}")
                    bad = v + 1
                } else {
                    if (!given[slot]) {
                        given[slot] = true
                        fields[slot] = text
                    }
                    i = v + 2
                }
            }
            if (bad >= 0) {
                if (ctx.stopped) return tokens.size
                // Lenient: the field's line is left out; the body goes on.
                var q = bad
                while (type(q) != ReqTok.NEWLINE && type(q) != ReqTok.STRUCT_STOP && type(q) != ReqTok.EOF && type(q) != ReqTok.END) q++
                i = q
            }
        }
        if (ctx.stopped) return tokens.size
        val endAt = if (closed >= 0) end(closed) else maxOf(start(first), ctx.virtualNewline)
        val complete = closed >= 0 && tokStart(closed) < sourceEnd
        val range = ctx.range(start(first), end(nameAt))
        if (closed < 0) {
            // Lenient: a body the input ends inside is left out.
            ctx.addStatement(start(first), endAt, StatementKind.SKIPPED, false)
            return i
        }
        if (requirement) {
            if (!requirements.containsKey(name)) {
                if (ctx.overLimit(requirements.size + elements.size, ctx.limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "requirements and elements", start(first), endAt)) return tokens.size
                requirements[name] = Node(name, TYPES[kind - ReqTok.REQUIREMENT], fields, range)
                requirementNames.add(name)
            }
        } else {
            if (!elements.containsKey(name)) {
                if (ctx.overLimit(requirements.size + elements.size, ctx.limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "requirements and elements", start(first), endAt)) return tokens.size
                elements[name] = Node(name, fields[0], arrayOf(fields[1]), range)
                elementNames.add(name)
            }
        }
        if (hasClasses) setClass(listOf(name), classNames)
        ctx.addStatement(start(first), endAt, StatementKind.DECLARATION, complete)
        return i
    }

    /** The field a body token [k] names, by its place in the node's fields; -1 for none. */
    private fun field(k: Int, requirement: Boolean): Int = if (requirement) {
        when (k) {
            ReqTok.ID -> 0
            ReqTok.TEXT -> 1
            ReqTok.RISK -> 2
            ReqTok.VERIFYMTHD -> 3
            else -> -1
        }
    } else {
        when (k) {
            ReqTok.TYPE -> 0
            ReqTok.DOCREF -> 1
            else -> -1
        }
    }

    /** `style`, `classDef` or `class`, in the style state: names, then styles or class names. */
    private fun styleStatement(first: Int): Int {
        val k = type(first)
        val ids = ArrayList<String>()
        var i = idList(first + 1, ids)
        if (i < 0) return i
        if (k == ReqTok.CLASS) {
            val names = ArrayList<String>()
            i = idList(i, names)
            if (i < 0) return i
            setClass(ids, names)
        } else {
            // stylesOpt: styles separated by commas, each its tokens joined.
            val styles = ArrayList<String>()
            while (true) {
                if (!isStylePart(type(i))) {
                    problem(i, "Expected a style such as 'fill:#f9f', found ${describe(i)}")
                    return -i - 1
                }
                val b = StringBuilder()
                while (isStylePart(type(i))) {
                    b.append(t, tokStart(i), tokEnd(i))
                    i++
                }
                styles.add(ClassEntityText.decode(b.toString()))
                if (type(i) != ReqTok.COMMA) break
                i++
            }
            if (k == ReqTok.STYLE) setCssStyle(ids, styles) else defineClass(ids, styles)
        }
        // The statement ends at the line break that ends the style state, which no token stands for.
        val last = i - 1
        var q = tokEnd(last)
        while (q < t.length && t[q] == ' ') q++
        val ended = q < t.length && t[q] == '\n'
        val stmtEnd = if (ended) enc.start(q + 1) else end(last)
        ctx.addStatement(start(first), stmtEnd, StatementKind.STYLE, ended && q < sourceEnd)
        if (!ended && type(i) != ReqTok.END && type(i) != ReqTok.EOF) {
            problem(i, "Expected a line break after the styles, found ${describe(i)}")
            return -i - 1
        }
        return i
    }

    private fun isStylePart(k: Int): Boolean =
        k == ReqTok.ALPHA || k == ReqTok.COLON || k == ReqTok.BRKT || k == ReqTok.MINUS || k == ReqTok.SEMICOLON

    /** A relationship (`a - satisfies -> b`, `b <- copies - a`) or `a:::cls`. */
    private fun relationship(first: Int): Int {
        val a = value(first)
        var i = first + 1
        if (type(i) == ReqTok.STYLE_SEPARATOR) {
            val names = ArrayList<String>()
            i = idList(i + 1, names)
            if (i < 0) return i
            setClass(listOf(a), names)
            ctx.addStatement(start(first), end(i - 1), StatementKind.STYLE, completeAfter(i - 1))
            return i
        }
        val arrow = type(i)
        if (arrow != ReqTok.LINE && arrow != ReqTok.END_ARROW_L) {
            problem(i, "Expected '-', '<-' or ':::' after '${ctx.quote(a)}', found ${describe(i)}")
            return -i - 1
        }
        i++
        val rk = type(i)
        if (rk < ReqTok.CONTAINS || rk > ReqTok.TRACES) {
            problem(i, "Expected a relationship (contains, copies, derives, satisfies, verifies, refines or traces), found ${describe(i)}")
            return -i - 1
        }
        val rel = RELATIONSHIPS[rk - ReqTok.CONTAINS]
        i++
        val close = if (arrow == ReqTok.LINE) ReqTok.END_ARROW_R else ReqTok.LINE
        if (type(i) != close) {
            problem(i, "Expected '${if (close == ReqTok.LINE) "-" else "->"}' after '$rel', found ${describe(i)}")
            return -i - 1
        }
        i++
        if (!isString(type(i))) {
            problem(i, "Expected a name, found ${describe(i)}")
            return -i - 1
        }
        val b = value(i)
        if (ctx.overLimit(relationships.size, ctx.limits.maxEdges, DiagnosticCode.TOO_MANY_EDGES, "relationships", start(first), end(i))) return tokens.size
        val src = if (arrow == ReqTok.LINE) a else b
        val dst = if (arrow == ReqTok.LINE) b else a
        relationships.add(RequirementRelationship(rel, src, dst, "relationship:" + relationships.size, ctx.range(start(first), end(i))))
        ctx.addStatement(start(first), end(i), StatementKind.GRAPH, completeAfter(i))
        return i + 1
    }

    // ---- The database ----

    private fun node(id: String): Node? = requirements[id] ?: elements[id]

    /**
     * Copies [styles] onto [node], charging the work budget (a class on many nodes copies many times):
     * a store of references, charged by [StoreCharge].
     */
    private fun copy(node: Node, styles: List<String>) {
        if (ctx.rejected || !ctx.charge(StoreCharge.units(styles.size.toLong()))) return
        node.styles.addAll(styles)
    }

    /** RequirementDB.setCssStyle: stops at the first name that is no node. */
    private fun setCssStyle(ids: List<String>, styles: List<String>) {
        for (id in ids) {
            val n = node(id) ?: return
            copy(n, styles)
        }
    }

    /**
     * RequirementDB.setClass: each class name added, and its styles when it is defined. Ids may repeat,
     * and each adds every name again (ids × names, as Mermaid does): one unit per name added, the
     * statement's charged before any is (one past the budget stops before it builds anything), and one
     * per id, a check as it adds them.
     */
    private fun setClass(ids: List<String>, names: List<String>) {
        var added = 0L
        val named = HashMap<Node, Int>() // lookup only, never iterated; a Node is its own identity
        for (id in ids) {
            val n = node(id) ?: continue
            added += names.size
            named[n] = (named[n] ?: 0) + names.size
        }
        if (ctx.rejected || !ctx.charge(added)) return
        for (id in ids) {
            val n = node(id)
            if (ctx.rejected || !ctx.charge(1)) return
            if (n == null) continue
            // A node's class list is made the size the statement leaves it before the first name is
            // added, so a node named thousands of times grows in one allocation (charged above), not in
            // copies of millions between two checks.
            val more = named.remove(n)
            if (more != null) n.classes.ensureCapacity(n.classes.size + more)
            for (c in names) {
                n.classes.add(c)
                n.classSet.add(c)
                val def = classes[c] ?: continue
                copy(n, def.styles)
            }
        }
    }

    /**
     * RequirementDB.defineClass: the class's styles, and a copy to every node that has it already. The
     * nodes that have a class do not change within the statement, so a repeated id finds them once (one
     * unit per node looked at). One unit per id and per declaration it stores.
     */
    private fun defineClass(ids: List<String>, styles: List<String>) {
        val textStyles = ArrayList<String>()
        for (s in styles) {
            if (s.contains("color")) textStyles.add(s.replaceFirst("fill", "bgFill"))
        }
        val holders = HashMap<String, List<Node>>() // lookup only, never iterated
        for (id in ids) {
            if (ctx.rejected || !ctx.charge(1L + styles.size + textStyles.size)) return
            var def = classes[id]
            if (def == null) {
                def = ClassDef(id)
                classes[id] = def
                classIds.add(id)
            }
            def.textStyles.addAll(textStyles)
            def.styles.addAll(styles)
            var found = holders[id]
            if (found == null) {
                if (!ctx.charge(requirementNames.size.toLong() + elementNames.size)) return
                val list = ArrayList<Node>()
                for (name in requirementNames) {
                    val n = requirements[name] ?: continue
                    if (n.classSet.contains(id)) list.add(n)
                }
                for (name in elementNames) {
                    val n = elements[name] ?: continue
                    if (n.classSet.contains(id)) list.add(n)
                }
                holders[id] = list
                found = list
            }
            for (n in found) copy(n, styles)
        }
    }

    private companion object {
        val TYPES = arrayOf(
            "Requirement", "Functional Requirement", "Interface Requirement", "Performance Requirement", "Physical Requirement",
            "Design Constraint",
        )
        val RISKS = arrayOf("Low", "Medium", "High")
        val METHODS = arrayOf("Analysis", "Demonstration", "Inspection", "Test")
        val RELATIONSHIPS = arrayOf("contains", "copies", "derives", "satisfies", "verifies", "refines", "traces")
    }
}
