package com.makeramen.merfolk.core

// The class diagram parser: internal. Port changes line by line to ClassParser.swift.
//
// A hand-written port of the grammar in Mermaid 12.2.0's diagrams/class/parser/classDiagram.jison
// and of its database, diagrams/class/classDb.ts (MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist;
// see THIRD_PARTY_NOTICES.md). The grammar is LALR(1); this parser reads the same language with one
// token of look-ahead and calls the database in the same order jison's reductions do. Namespaces
// nest through an explicit stack of frames, never recursion.
//
// What jison's grammar comes to, since the lexer always gives `EOF` before the end:
//   classDiagram NEWLINE items EOF, items = item (NEWLINE item)* NEWLINE?
//   a namespace body = `{` NEWLINE? nsItems `}`, nsItems the same with class, note and namespace items only.
// Mermaid's DOMPurify (sanitizeText) is not ported (parser choice 3 of the flowchart, kept here).

/** Ends the parse: a strict-mode error, a limit or a stopped [Control]. */
private class ClassStop : RuntimeException(null, null, false, false)

/** A statement is bad: in lenient mode it is skipped from [at] (the token where the problem is). */
private class ClassFail(val at: Int) : RuntimeException(null, null, false, false)

internal class ClassParser(private val ctx: ParseContext) {
    private val enc = ClassEntityText(ctx.text)
    private val text = enc.text
    private val lexer = ClassLexer(text)

    /** The encoded text's end (its last `\n`, which Mermaid appends). */
    private val textEnd = maxOf(0, text.length - 1)
    private var la: ClassToken? = null
    private var lastEnd = 0
    private val strict = ctx.mode == ParseMode.STRICT
    private val limits = ctx.limits

    // ---- The database (ClassDB's fields) ----

    private class ClassEntry(val id: String, val type: String, val range: SourceRange) {
        var label = id
        var labelSet = false
        private val css = StringBuilder("default")
        private var cssText: String? = "default"

        /** `cssClasses`: built up with [addCssClass], made a string when read. */
        val cssClasses: String
            get() = cssText ?: css.toString().also { cssText = it }

        /** `cssClasses += ' ' + name`, without copying what is there already. */
        fun addCssClass(name: String) {
            css.append(' ').append(name)
            cssText = null
        }
        val members = ArrayList<ClassMemberModel>()
        val methods = ArrayList<ClassMemberModel>()
        val annotations = ArrayList<String>()
        val styles = ArrayList<String>()
        var parent: String? = null
        var link: String? = null
        var linkTarget: String? = null
        var haveCallback = false
        var tooltip: String? = null
        var callback: String? = null
        var callbackArgs: List<String> = emptyList()
    }

    /** An ordered set of ids. */
    private class IdSet {
        val list = ArrayList<String>()
        private val seen = HashSet<String>() // lookup only, never iterated

        fun add(id: String) {
            if (seen.add(id)) list.add(id)
        }
    }

    private class NamespaceEntry(val id: String, var label: String, var parent: String?, var explicit: Boolean, val range: SourceRange) {
        val classes = IdSet()
        val notes = IdSet()
        val children = IdSet()
    }

    private class NoteEntry(val id: String, val forClass: String?, val text: String, val range: SourceRange) {
        var parent: String? = null
    }

    private class StyleClass(val id: String) {
        val styles = ArrayList<String>()
        val textStyles = ArrayList<String>()
    }

    private val classes = ArrayList<ClassEntry>()
    private val classIndex = HashMap<String, Int>() // lookup only, never iterated
    private val relations = ArrayList<ClassRelationModel>()
    private val relationCount = HashMap<String, Int>() // lookup only, never iterated
    private val notes = ArrayList<NoteEntry>()
    private val noteIndex = HashMap<String, Int>() // lookup only, never iterated
    private val namespaces = ArrayList<NamespaceEntry>()
    private val namespaceIndex = HashMap<String, Int>() // lookup only, never iterated
    private val interfaces = ArrayList<ClassInterfaceModel>()
    private val styleClasses = ArrayList<StyleClass>()
    private val styleClassIndex = HashMap<String, Int>() // lookup only, never iterated
    private var memberCount = 0
    private var direction = FlowDirection.TB
    private var accTitle: String? = null
    private var accDescr: String? = null
    private var config = ClassConfig.DEFAULT
    private var title: String? = null

    // ---- Offsets: the encoded text's, mapped back to the cleaned text for ranges ----

    private fun range(s: Int, e: Int): SourceRange = ctx.range(enc.start(s), enc.end(s, e))

    private fun problem(code: DiagnosticCode, message: String, s: Int, e: Int) = ctx.problem(code, message, enc.start(s), enc.end(s, e))

    private fun warning(code: DiagnosticCode, message: String, s: Int, e: Int) = ctx.warning(code, message, enc.start(s), enc.end(s, e))

    private fun fatal(code: DiagnosticCode, message: String, s: Int, e: Int, reject: Boolean) =
        ctx.fatal(code, message, enc.start(s), enc.end(s, e), reject)

    private fun statement(s: Int, e: Int, kind: StatementKind, complete: Boolean) =
        ctx.addStatement(enc.start(s), enc.end(s, e), kind, complete)

    private fun overLimit(count: Int, limit: Int, code: DiagnosticCode, noun: String, s: Int, e: Int): Boolean =
        ctx.overLimit(count, limit, code, noun, enc.start(s), enc.end(s, e))

    // ---- Tokens ----

    private fun peek(): ClassToken {
        val t = la
        if (t != null) return t
        val n = lexer.next()
        lexed++
        la = n
        return n
    }

    // Tokens lexed, and how many of them the work budget has been charged for.
    private var lexed = 0L
    private var charged = 0L

    /**
     * One unit per token lexed since the last charge, plus one for the loop step, and the text read
     * ([ParseContext.step]); stops when the budget says so.
     */
    private fun chargeStep() {
        if (!ctx.step(enc.start(lexer.pos), lexed - charged + 1)) throw ClassStop()
        charged = lexed
    }

    private fun take(): ClassToken {
        val t = peek()
        // A token read at the end of the input inside a string, a callback or a description: jison's
        // end follows it, never the `EOF` an accepted source needs. Lenient mode keeps what it holds.
        if (strict && !headerless && t.atEnd && t.type != ClassTok.EOF && t.type != ClassTok.END) unexpected(t, "the rest of the statement")
        la = null
        if (t.end > t.start) lastEnd = t.end
        return t
    }

    /** A token's text with Mermaid's entity placeholders turned back ([ClassEntityText.decode]). */
    private fun str(t: ClassToken): String = ClassEntityText.decode(text.substring(t.start, t.end))

    /** A token's text as Mermaid's database sees it, placeholders and all. */
    private fun raw(t: ClassToken): String = text.substring(t.start, t.end)

    private fun isAlphaNum(t: ClassTok): Boolean =
        t == ClassTok.UNICODE_TEXT || t == ClassTok.NUM || t == ClassTok.ALPHA || t == ClassTok.MINUS

    private fun isRelationType(t: ClassTok): Boolean =
        t == ClassTok.AGGREGATION || t == ClassTok.EXTENSION || t == ClassTok.COMPOSITION || t == ClassTok.DEPENDENCY || t == ClassTok.LOLLIPOP

    private fun isLineType(t: ClassTok): Boolean = t == ClassTok.LINE || t == ClassTok.DOTTED_LINE

    private fun relationType(t: ClassTok): ClassRelationType = when (t) {
        ClassTok.AGGREGATION -> ClassRelationType.AGGREGATION
        ClassTok.EXTENSION -> ClassRelationType.EXTENSION
        ClassTok.COMPOSITION -> ClassRelationType.COMPOSITION
        ClassTok.DEPENDENCY -> ClassRelationType.DEPENDENCY
        ClassTok.LOLLIPOP -> ClassRelationType.LOLLIPOP
        else -> ClassRelationType.NONE
    }

    // ---- Problems ----

    /** The diagnostic for [t] where the grammar does not allow it: its code, message and range. */
    private class Problem(val code: DiagnosticCode, val message: String, val start: Int, val end: Int)

    private fun describe(t: ClassToken, expected: String): Problem {
        if (t.type == ClassTok.UNRECOGNIZED) {
            var end = t.start + 1
            if (end < text.length && Character.isHighSurrogate(text[t.start]) && Character.isLowSurrogate(text[end])) end++
            return Problem(DiagnosticCode.UNRECOGNIZED_TEXT, "Unrecognized text '${text.substring(t.start, end)}'", t.start, end)
        }
        if (t.type == ClassTok.EOF_IN_STRUCT || (t.atEnd && t.type != ClassTok.EOF && t.type != ClassTok.END)) {
            val from = if (t.type == ClassTok.EOF_IN_STRUCT) bodyStart(t) else maxOf(lexer.openedAt, 0)
            return Problem(DiagnosticCode.UNTERMINATED, unterminatedMessage(t), minOf(from, textEnd), textEnd)
        }
        if (t.type == ClassTok.EOF || t.type == ClassTok.END) {
            val at = minOf(t.start, textEnd)
            return Problem(DiagnosticCode.UNEXPECTED_TOKEN, "Unexpected end of input; expected $expected", at, at)
        }
        return Problem(DiagnosticCode.UNEXPECTED_TOKEN, "Unexpected '${ctx.quote(str(t))}'; expected $expected", t.start, t.end)
    }

    /** Reports [t] where the grammar does not allow it, then fails the statement. */
    private fun unexpected(t: ClassToken, expected: String): Nothing {
        val p = describe(t, expected)
        problem(p.code, p.message, p.start, p.end)
        if (ctx.stopped) throw ClassStop()
        throw ClassFail(t.start)
    }

    private var bodyOpenedAt = -1

    private fun bodyStart(t: ClassToken): Int = if (bodyOpenedAt >= 0) bodyOpenedAt else t.start

    private fun unterminatedMessage(t: ClassToken): String = when {
        t.type == ClassTok.EOF_IN_STRUCT && t.inside == ClassLexer.CLASS_BODY -> "A class body is not closed with '}' before the end of the input"
        t.type == ClassTok.EOF_IN_STRUCT -> "A namespace is not closed with '}' before the end of the input"
        t.inside == ClassLexer.STRING -> "A string (\") is not closed before the end of the input"
        t.inside == ClassLexer.GENERIC -> "A generic type (~) is not closed before the end of the input"
        t.inside == ClassLexer.BQSTRING -> "A backquoted name (`) is not closed before the end of the input"
        t.inside == ClassLexer.CALLBACK_NAME || t.inside == ClassLexer.CALLBACK_ARGS -> "A click callback is not closed with ')'"
        t.inside == ClassLexer.ACC_DESCR_MULTILINE -> "An accessibility description is not closed with '}'"
        else -> "The input ended inside a statement"
    }

    /** A problem Mermaid's database throws on: the statement fails. */
    private fun dbProblem(code: DiagnosticCode, message: String, start: Int, end: Int): Nothing {
        problem(code, message, start, end)
        if (ctx.stopped) throw ClassStop()
        throw ClassFail(start)
    }

    private fun expect(type: ClassTok, expected: String): ClassToken {
        val t = peek()
        if (t.type != type) unexpected(t, expected)
        return take()
    }

    // ---- The parse ----

    /** Where a block is between its statements. */
    private enum class Phase {
        /** A namespace body has just opened: a line break may come first, then an item must. */
        OPENING,

        /** An item must come. */
        EXPECT_ITEM,

        /** After an item: a line break, or the block's end. The statement span, if one is open, ends here. */
        AFTER_ITEM,

        /** After a line break: an item, or the block's end. */
        AFTER_SEPARATOR,
    }

    /**
     * A block being read: the top level ([namespace] null), or a namespace body, which owns its
     * qualified id (the prefix of the namespaces nested in it, so the frames are ClassDB's namespace
     * stack), the lexer's conditions it opened in, and the classes and notes it gives.
     */
    private class Frame(val namespace: String?, val start: Int, val conditions: IntArray, var phase: Phase) {
        val classNames = ArrayList<String>()
        val noteIds = ArrayList<String>()
    }

    /** The top level's condition stack, for recovery outside any namespace. */
    private val topConditions = intArrayOf(ClassLexer.INITIAL)

    /** The source has no `classDiagram` header (it starts with `classDiagramX`, a class name). */
    private var headerless = false

    private var pendingStart = -1
    private var pendingKind = StatementKind.SKIPPED

    /** Starts a statement span at [start]; [closePending] ends it. */
    private fun openPending(start: Int, kind: StatementKind) {
        pendingStart = start
        pendingKind = kind
    }

    /**
     * Whether NEWLINE token [t] holds a line break of the source, not only the `\n` Mermaid appends:
     * a statement is complete only when the source holds its separator.
     */
    private fun realNewline(t: ClassToken): Boolean {
        var i = t.start
        while (i < t.end && i < textEnd) {
            if (text[i] == '\n') return true
            i++
        }
        return false
    }

    /** Ends the open span with the token that follows it: a NEWLINE is its separator. */
    private fun closePending(next: ClassToken) {
        if (pendingStart < 0) return
        val end: Int
        val complete: Boolean
        when (next.type) {
            ClassTok.NEWLINE -> {
                end = next.end
                complete = realNewline(next)
            }
            ClassTok.STRUCT_STOP -> {
                end = lastEnd
                complete = true
            }
            else -> {
                end = lastEnd
                complete = false
            }
        }
        statement(pendingStart, maxOf(end, pendingStart), pendingKind, complete)
        pendingStart = -1
    }

    fun parse(): ParseResult {
        val section = ClassConfigSection()
        val reader = ctx.readConfig(section)
        if (ctx.stopped) return ctx.result(null)
        if (reader != null) {
            config = section.config(reader)
            title = reader.title
        }
        try {
            run()
        } catch (e: ClassStop) {
            // Stopped: the diagnostics say why.
        }
        return ctx.result(model())
    }

    private fun run() {
        val header = peek()
        headerless = header.type != ClassTok.CLASS_DIAGRAM
        if (headerless) {
            // jison's other start, `start: statements`: the statements with no header, then the end
            // itself, with no `EOF` token before it. The lexer gives `EOF` at the end of every
            // source but one that ends inside an accessibility description or a value, or right
            // after `call`, so Mermaid accepts `classDiagramX` (a class name) only there.
            if (!strict) warning(DiagnosticCode.UNEXPECTED_TOKEN, "A class diagram starts with 'classDiagram' and a line break", header.start, header.end)
        } else {
            take()
            openPending(header.start, StatementKind.HEADER)
            val sep = peek()
            if (sep.type != ClassTok.NEWLINE) {
                try {
                    unexpected(sep, "a line break after 'classDiagram'")
                } catch (e: ClassFail) {
                    closePending(sep)
                    recover(topConditions, e.at)
                }
            } else {
                closePending(sep)
                take()
            }
        }
        val frames = ArrayList<Frame>()
        // After a bad header line (its span still open), a line break is due.
        frames.add(Frame(null, 0, topConditions, if (pendingStart >= 0) Phase.AFTER_ITEM else Phase.EXPECT_ITEM))
        while (true) {
            chargeStep()
            val frame = frames[frames.size - 1]
            val t = peek()
            val top = frame.namespace == null
            // Without a header the statements end at the end itself; jison's `EOF` token is an error there.
            val ends = if (!top) {
                t.type == ClassTok.STRUCT_STOP
            } else if (headerless && strict) {
                t.type == ClassTok.END
            } else {
                t.type == ClassTok.EOF || t.type == ClassTok.END
            }
            // The end of the input inside a namespace: in lenient mode the namespace closes there.
            val cutOff = !top && (t.type == ClassTok.EOF || t.type == ClassTok.END || t.type == ClassTok.EOF_IN_STRUCT)
            if (frame.phase == Phase.AFTER_ITEM) {
                closePending(t)
                if (t.type == ClassTok.NEWLINE) {
                    take()
                    frame.phase = Phase.AFTER_SEPARATOR
                    continue
                }
                if (ends) {
                    if (top) return
                    closeNamespace(frames)
                    continue
                }
                if (cutOff) {
                    unclosedNamespace(frames, t)
                    continue
                }
                try {
                    unexpected(t, if (top) "a line break" else "a line break or '}'")
                } catch (e: ClassFail) {
                    recover(frame.conditions, e.at)
                    continue
                }
            }
            if (frame.phase == Phase.AFTER_SEPARATOR && ends) {
                if (top) return
                closeNamespace(frames)
                continue
            }
            if (frame.phase == Phase.OPENING && t.type == ClassTok.NEWLINE) {
                // `namespace X {` and a line break: part of the opening.
                frame.phase = Phase.EXPECT_ITEM
                take()
                continue
            }
            if (cutOff) {
                unclosedNamespace(frames, t)
                continue
            }
            if (!top && t.type == ClassTok.STRUCT_STOP) {
                // `namespace X {}`: Mermaid's grammar wants something in it. Lenient mode closes it.
                problem(DiagnosticCode.UNEXPECTED_TOKEN, "Unexpected '}'; expected a class, a note or a namespace", t.start, t.end)
                if (ctx.stopped) throw ClassStop()
                closeNamespace(frames)
                continue
            }
            try {
                item(frames, frame)
            } catch (e: ClassFail) {
                recover(frame.conditions, e.at)
            }
        }
    }

    /**
     * Lenient recovery after a bad statement: skip to the end of the line the problem is on, in the
     * statement's own start condition, as a skipped statement; then a line break is due.
     */
    private fun recover(conditions: IntArray, at: Int) {
        if (ctx.stopped) throw ClassStop()
        val start = if (pendingStart >= 0) pendingStart else at
        pendingStart = -1
        var end = MermaidLexing.lineEnd(text, minOf(at, text.length))
        if (end < at) end = at
        la = null
        lexer.resetTo(conditions, end)
        lastEnd = end
        openPending(start, StatementKind.SKIPPED)
        bodyOpenedAt = -1
    }

    /** Reads one statement of [frame]. */
    private fun item(frames: ArrayList<Frame>, frame: Frame) {
        val t = peek()
        val top = frame.namespace == null
        frame.phase = Phase.AFTER_ITEM
        if (!top && t.type != ClassTok.CLASS && t.type != ClassTok.NOTE && t.type != ClassTok.NOTE_FOR && t.type != ClassTok.NAMESPACE) {
            openPending(t.start, StatementKind.SKIPPED)
            unexpected(t, "a class, a note or a namespace")
        }
        when (t.type) {
            ClassTok.NAMESPACE -> {
                openPending(t.start, StatementKind.SUBGRAPH)
                openNamespace(frames, frame)
            }
            ClassTok.CLASS -> {
                openPending(t.start, StatementKind.DECLARATION)
                val name = classStatement()
                frame.classNames.add(name)
            }
            ClassTok.NOTE, ClassTok.NOTE_FOR -> {
                openPending(t.start, StatementKind.NOTE)
                frame.noteIds.add(noteStatement())
            }
            ClassTok.ANNOTATION_START -> {
                openPending(t.start, StatementKind.DECLARATION)
                take()
                val a = peek()
                if (!isAlphaNum(a.type)) unexpected(a, "an annotation name")
                take()
                expect(ClassTok.ANNOTATION_END, "'>>'")
                val name = className()
                addAnnotation(name.text, str(a), name.start, name.end)
            }
            ClassTok.CALLBACK, ClassTok.LINK, ClassTok.CLICK -> {
                openPending(t.start, StatementKind.CLICK)
                clickStatement()
            }
            ClassTok.STYLE -> {
                openPending(t.start, StatementKind.STYLE)
                take()
                val id = expect(ClassTok.ALPHA, "a class id after 'style'")
                setCssStyle(str(id), styles())
            }
            ClassTok.CSSCLASS -> {
                openPending(t.start, StatementKind.STYLE)
                take()
                val ids = expect(ClassTok.STR, "a quoted list of class ids after 'cssClass'")
                val name = expect(ClassTok.ALPHA, "a style class name")
                setCssClass(str(ids), str(name))
            }
            ClassTok.CLASSDEF -> {
                openPending(t.start, StatementKind.STYLE)
                take()
                val ids = ArrayList<String>()
                ids.add(str(expect(ClassTok.ALPHA, "a style class name after 'classDef'")))
                while (peek().type == ClassTok.COMMA) {
                    take()
                    ids.add(str(expect(ClassTok.ALPHA, "a style class name after ','")))
                }
                defineClass(ids, styles())
            }
            ClassTok.DIRECTION_TB, ClassTok.DIRECTION_BT, ClassTok.DIRECTION_RL, ClassTok.DIRECTION_LR -> {
                openPending(t.start, StatementKind.DIRECTION)
                take()
                direction = when (t.type) {
                    ClassTok.DIRECTION_BT -> FlowDirection.BT
                    ClassTok.DIRECTION_RL -> FlowDirection.RL
                    ClassTok.DIRECTION_LR -> FlowDirection.LR
                    else -> FlowDirection.TB
                }
            }
            ClassTok.ACC_TITLE -> {
                openPending(t.start, StatementKind.ACCESSIBILITY)
                take()
                val v = expect(ClassTok.ACC_TITLE_VALUE, "an accessibility title")
                accTitle = MermaidLexing.accTitle(MermaidLexing.jsTrim(str(v)))
            }
            ClassTok.ACC_DESCR -> {
                openPending(t.start, StatementKind.ACCESSIBILITY)
                take()
                val v = expect(ClassTok.ACC_DESCR_VALUE, "an accessibility description")
                accDescr = MermaidLexing.accDescription(MermaidLexing.jsTrim(str(v)))
            }
            ClassTok.ACC_DESCR_MULTILINE_VALUE -> {
                openPending(t.start, StatementKind.ACCESSIBILITY)
                take()
                accDescr = MermaidLexing.accDescription(MermaidLexing.jsTrim(str(t)))
            }
            ClassTok.MEMBER -> {
                // memberStatement: MEMBER, which does nothing.
                openPending(t.start, StatementKind.DECLARATION)
                take()
            }
            else -> {
                if (!isAlphaNum(t.type) && t.type != ClassTok.BQUOTE_STR) {
                    openPending(t.start, StatementKind.SKIPPED)
                    unexpected(t, "a statement")
                }
                openPending(t.start, StatementKind.DECLARATION)
                classNameStatement()
            }
        }
    }

    /** A class name and where it was: jison's `$$` for `className`. */
    private class Name(val text: String, val start: Int, val end: Int)

    /**
     * `className`: alphanumeric tokens, optionally joined by `.`, or a backquoted name, then an
     * optional generic (`~T~`), as one string (`A.B~T~`).
     */
    private fun className(): Name {
        val sb = StringBuilder()
        val start = peek().start
        while (true) {
            val t = peek()
            if (isAlphaNum(t.type)) {
                take()
                sb.append(str(t))
                val n = peek()
                if (n.type == ClassTok.DOT) {
                    take()
                    sb.append('.')
                    val m = peek()
                    if (!isAlphaNum(m.type) && m.type != ClassTok.BQUOTE_STR) unexpected(m, "a class name after '.'")
                    continue
                }
                if (n.type == ClassTok.GENERICTYPE) {
                    take()
                    sb.append('~').append(str(n)).append('~')
                    return Name(sb.toString(), start, lastEnd)
                }
                if (isAlphaNum(n.type) || n.type == ClassTok.BQUOTE_STR) continue
                return Name(sb.toString(), start, lastEnd)
            }
            if (t.type == ClassTok.BQUOTE_STR) {
                take()
                sb.append(str(t))
                val n = peek()
                if (n.type == ClassTok.GENERICTYPE) {
                    take()
                    sb.append('~').append(str(n)).append('~')
                }
                return Name(sb.toString(), start, lastEnd)
            }
            unexpected(t, "a class name")
        }
    }

    /** `namespaceName`: as [className] without the generic. */
    private fun namespaceName(): Name {
        val sb = StringBuilder()
        val start = peek().start
        while (true) {
            val t = peek()
            if (isAlphaNum(t.type)) {
                take()
                sb.append(str(t))
                val n = peek()
                if (n.type == ClassTok.DOT) {
                    take()
                    sb.append('.')
                    val m = peek()
                    if (!isAlphaNum(m.type) && m.type != ClassTok.BQUOTE_STR) unexpected(m, "a namespace name after '.'")
                    continue
                }
                if (isAlphaNum(n.type) || n.type == ClassTok.BQUOTE_STR) continue
                return Name(sb.toString(), start, lastEnd)
            }
            if (t.type == ClassTok.BQUOTE_STR) {
                take()
                sb.append(str(t))
                return Name(sb.toString(), start, lastEnd)
            }
            unexpected(t, "a namespace name")
        }
    }

    /** `classLabel`: `["text"]`. */
    private fun classLabel(): String {
        expect(ClassTok.SQS, "'['")
        val s = expect(ClassTok.STR, "a quoted label")
        expect(ClassTok.SQE, "']'")
        return str(s)
    }

    /** A statement that starts with a class name: a bare name, a member line or a relation. */
    private fun classNameStatement() {
        val first = className()
        val t = peek()
        if (t.type == ClassTok.LABEL) {
            take()
            addMember(first.text, cleanupLabel(raw(t)), first.start, first.end, t.start, t.end)
            return
        }
        if (t.type != ClassTok.STR && !isRelationType(t.type) && !isLineType(t.type)) {
            // memberStatement: className, which does nothing.
            return
        }
        // A relation: a `graph` statement.
        pendingKind = StatementKind.GRAPH
        var title1 = "none"
        if (t.type == ClassTok.STR) {
            take()
            title1 = str(t)
        }
        var type1 = ClassRelationType.NONE
        var type2 = ClassRelationType.NONE
        val r = peek()
        val dotted: Boolean
        if (isRelationType(r.type)) {
            take()
            type1 = relationType(r.type)
            val l = peek()
            if (!isLineType(l.type)) unexpected(l, "'--' or '..'")
            take()
            dotted = l.type == ClassTok.DOTTED_LINE
        } else if (isLineType(r.type)) {
            take()
            dotted = r.type == ClassTok.DOTTED_LINE
        } else {
            unexpected(r, "a relation such as '<|--', '--' or '..>'")
        }
        if (isRelationType(peek().type)) type2 = relationType(take().type)
        var title2 = "none"
        if (peek().type == ClassTok.STR) title2 = str(take())
        val second = className()
        var label: String? = null
        if (peek().type == ClassTok.LABEL) label = cleanupLabel(str(take()))
        addRelation(first, second, type1, type2, dotted, title1, title2, label)
    }

    /** `classStatement`; returns its class name as written (jison's `$$`). */
    private fun classStatement(): String {
        take()
        val name = className()
        var label: String? = null
        if (peek().type == ClassTok.SQS) label = classLabel()
        addClass(name.text, name.start, name.end)
        if (label != null) setClassLabel(name.text, label)
        val t = peek()
        when (t.type) {
            ClassTok.STYLE_SEPARATOR -> {
                take()
                val css = peek()
                if (!isAlphaNum(css.type)) unexpected(css, "a style class name after ':::'")
                take()
                if (peek().type == ClassTok.STRUCT_START) {
                    val members = body(true)
                    setCssClass(name.text, str(css))
                    addMembers(name.text, members, name.start, name.end)
                } else {
                    setCssClass(name.text, str(css))
                }
            }
            ClassTok.STRUCT_START -> {
                val members = body(false)
                if (members.isNotEmpty()) addMembers(name.text, members, name.start, name.end)
            }
            ClassTok.ANNOTATION_START -> {
                take()
                val a = peek()
                if (!isAlphaNum(a.type)) unexpected(a, "an annotation name")
                take()
                expect(ClassTok.ANNOTATION_END, "'>>'")
                if (peek().type == ClassTok.STRUCT_START) {
                    val members = body(false)
                    addAnnotation(name.text, str(a), name.start, name.end)
                    if (members.isNotEmpty()) addMembers(name.text, members, name.start, name.end)
                } else {
                    addAnnotation(name.text, str(a), name.start, name.end)
                }
            }
            else -> {}
        }
        return name.text
    }

    /**
     * A class body, `{` members `}`: the MEMBER tokens, each with its range. [needsMembers] is true
     * where the grammar has no empty body (after `:::name`).
     */
    private fun body(needsMembers: Boolean): List<ClassToken> {
        val open = take()
        bodyOpenedAt = open.start
        val members = ArrayList<ClassToken>()
        while (peek().type == ClassTok.MEMBER) {
            chargeStep()
            members.add(take())
        }
        val t = peek()
        if (t.type == ClassTok.EOF_IN_STRUCT && !strict) {
            // Lenient mode keeps what the unclosed body has.
            warning(DiagnosticCode.UNTERMINATED, unterminatedMessage(t), open.start, textEnd)
            take()
            bodyOpenedAt = -1
            return members
        }
        if (needsMembers && members.isEmpty()) unexpected(t, "a member")
        expect(ClassTok.STRUCT_STOP, "'}' or a member")
        bodyOpenedAt = -1
        return members
    }

    /** `noteStatement`; returns the note's id. */
    private fun noteStatement(): String {
        val t = take()
        var forClass: String? = null
        if (t.type == ClassTok.NOTE_FOR) forClass = className().text
        val s = expect(ClassTok.STR, "a quoted note text")
        return addNote(str(s), forClass, t.start, lastEnd)
    }

    /** `clickStatement`: `callback`, `link`, `click … call` or `click … href`. */
    private fun clickStatement() {
        val t = take()
        val name = className()
        when (t.type) {
            ClassTok.CALLBACK -> {
                val fn = expect(ClassTok.STR, "a quoted callback name")
                var tooltip: String? = null
                if (peek().type == ClassTok.STR) tooltip = str(take())
                setClickEvent(name.text, str(fn), null)
                if (tooltip != null) setTooltip(name.text, tooltip)
            }
            ClassTok.LINK -> {
                val url = expect(ClassTok.STR, "a quoted link")
                linkTail(name.text, str(url))
            }
            else -> {
                val n = peek()
                if (n.type == ClassTok.CALLBACK_NAME) {
                    take()
                    var args: String? = null
                    if (peek().type == ClassTok.CALLBACK_ARGS) args = str(take())
                    var tooltip: String? = null
                    if (peek().type == ClassTok.STR) tooltip = str(take())
                    setClickEvent(name.text, str(n), args)
                    if (tooltip != null) setTooltip(name.text, tooltip)
                } else if (n.type == ClassTok.HREF) {
                    take()
                    val url = expect(ClassTok.STR, "a quoted link after 'href'")
                    linkTail(name.text, str(url))
                } else {
                    unexpected(n, "'call' or 'href'")
                }
            }
        }
    }

    /** After a link: an optional tooltip, then an optional target. */
    private fun linkTail(ids: String, url: String) {
        var tooltip: String? = null
        var target: String? = null
        if (peek().type == ClassTok.STR) tooltip = str(take())
        if (peek().type == ClassTok.LINK_TARGET) target = str(take())
        setLink(ids, url, target)
        if (tooltip != null) setTooltip(ids, tooltip)
    }

    /** `stylesOpt`: styles split at COMMA tokens, each the text of its components. */
    private fun styles(): List<String> {
        val out = ArrayList<String>()
        while (true) {
            val sb = StringBuilder()
            var any = false
            while (true) {
                val t = peek()
                if (t.type == ClassTok.ALPHA || t.type == ClassTok.NUM || t.type == ClassTok.COLON || t.type == ClassTok.SPACE ||
                    t.type == ClassTok.BRKT || t.type == ClassTok.STYLE || t.type == ClassTok.PCT || t.type == ClassTok.LABEL
                ) {
                    take()
                    sb.append(str(t))
                    any = true
                } else {
                    break
                }
            }
            if (!any) unexpected(peek(), "a style")
            out.add(sb.toString())
            if (peek().type != ClassTok.COMMA) return out
            take()
        }
    }

    /** `namespace X {` in [frame]: the namespace opens and a frame for its body starts. */
    private fun openNamespace(frames: ArrayList<Frame>, frame: Frame) {
        val t = take()
        val name = namespaceName()
        var label: String? = null
        if (peek().type == ClassTok.SQS) label = classLabel()
        val open = peek()
        if (open.type != ClassTok.STRUCT_START) unexpected(open, "'{'")
        if (frames.size > limits.maxSubgraphDepth) {
            fatal(
                DiagnosticCode.SUBGRAPHS_TOO_DEEP, "Namespace '${ctx.quote(name.text)}' would be nested more than ${limits.maxSubgraphDepth} deep",
                t.start, open.end, strict,
            )
            throw ClassStop()
        }
        take()
        val id = addNamespace(frame.namespace, name.text, label, t.start, open.end)
        frames.add(Frame(id, t.start, lexer.conditions(), Phase.OPENING))
        // The opening's span ends at its `{`, or the line break after it.
        val next = peek()
        if (next.type == ClassTok.NEWLINE) {
            statement(pendingStart, next.end, StatementKind.SUBGRAPH, realNewline(next))
        } else {
            statement(pendingStart, open.end, StatementKind.SUBGRAPH, next.type != ClassTok.EOF && next.type != ClassTok.END && !next.atEnd)
        }
        pendingStart = -1
    }

    /** The `}` of the innermost namespace. */
    private fun closeNamespace(frames: ArrayList<Frame>) {
        val stop = take()
        openPending(stop.start, StatementKind.END)
        finishNamespace(frames)
    }

    /** The input ends inside the innermost namespace: lenient mode closes it there, with a warning. */
    private fun unclosedNamespace(frames: ArrayList<Frame>, t: ClassToken) {
        val frame = frames[frames.size - 1]
        problem(
            DiagnosticCode.UNTERMINATED, "Namespace '${ctx.quote(frame.namespace ?: "")}' is not closed with '}' before the end of the input",
            frame.start, textEnd,
        )
        if (ctx.stopped) throw ClassStop()
        if (t.type == ClassTok.EOF_IN_STRUCT) take()
        finishNamespace(frames)
        pendingStart = -1
    }

    private fun finishNamespace(frames: ArrayList<Frame>) {
        val frame = frames.removeAt(frames.size - 1)
        addClassesToNamespace(frame.namespace ?: "", frame.classNames, frame.noteIds)
        frames[frames.size - 1].phase = Phase.AFTER_ITEM
    }

    // ---- ClassDB ----

    /** `splitClassNameAndType`: the name before the first `~` (when it is not the first character), and the generic. */
    private fun splitName(id: String): String {
        val at = id.indexOf('~')
        if (at > 0) return id.substring(0, at)
        return id
    }

    private fun splitType(id: String): String {
        val at = id.indexOf('~')
        if (at <= 0) return ""
        val next = id.indexOf('~', at + 1)
        return if (next < 0) id.substring(at + 1) else id.substring(at + 1, next)
    }

    private fun classOf(id: String): ClassEntry? {
        val i = classIndex[id] ?: return null
        return classes[i]
    }

    private fun nodeCount(): Int = classes.size + notes.size + interfaces.size

    private fun addClass(id: String, start: Int, end: Int) {
        val name = splitName(id)
        if (classIndex.containsKey(name)) return
        if (overLimit(nodeCount(), limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "classes, notes and interfaces", start, end)) throw ClassStop()
        classIndex[name] = classes.size
        classes.add(ClassEntry(name, splitType(id), range(start, end)))
    }

    private fun setClassLabel(id: String, label: String) {
        val c = classOf(splitName(id)) ?: return
        c.label = label
        c.labelSet = true
    }

    private fun addInterface(label: String, classId: String, start: Int, end: Int): String {
        if (overLimit(nodeCount(), limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "classes, notes and interfaces", start, end)) throw ClassStop()
        val id = "interface" + interfaces.size
        interfaces.add(ClassInterfaceModel(id, "interface:$id", label, classId, range(start, end)))
        return id
    }

    private fun addRelation(
        first: Name,
        second: Name,
        type1: ClassRelationType,
        type2: ClassRelationType,
        dotted: Boolean,
        title1: String,
        title2: String,
        label: String?,
    ) {
        val start = first.start
        val end = lastEnd
        if (overLimit(relations.size, limits.maxEdges, DiagnosticCode.TOO_MANY_EDGES, "relations", start, end)) throw ClassStop()
        var id1 = first.text
        var id2 = second.text
        if (type1 == ClassRelationType.LOLLIPOP && type2 == ClassRelationType.NONE) {
            addClass(id2, second.start, second.end)
            id1 = addInterface(id1, id2, first.start, first.end)
        } else if (type2 == ClassRelationType.LOLLIPOP && type1 == ClassRelationType.NONE) {
            addClass(id1, first.start, first.end)
            id2 = addInterface(id2, id1, second.start, second.end)
        } else {
            addClass(id1, first.start, first.end)
            addClass(id2, second.start, second.end)
        }
        id1 = splitName(id1)
        id2 = splitName(id2)
        val key = id1 + "\u0000" + id2
        val n = relationCount[key] ?: 0
        relationCount[key] = n + 1
        relations.add(
            ClassRelationModel(
                id1, id2, "edge:$id1->$id2#$n", "id_${id1}_${id2}_${relations.size + 1}", type1, type2, dotted,
                MermaidLexing.jsTrim(title1),
                MermaidLexing.jsTrim(title2),
                label, range(start, end),
            ),
        )
    }

    private fun addAnnotation(className: String, annotation: String, start: Int, end: Int) {
        val c = classOf(splitName(className))
            ?: dbProblem(CLASS_NOT_DECLARED, "The annotation <<${ctx.quote(annotation)}>> names class '${ctx.quote(splitName(className))}', which is not declared before it", start, end)
        c.annotations.add(annotation)
    }

    private fun addMembers(className: String, members: List<ClassToken>, start: Int, end: Int) {
        for (m in members) addMember(className, raw(m), start, end, m.start, m.end)
    }

    /** `addMember`: an annotation (`<<x>>`), a method (a `)` after the first character) or an attribute. */
    private fun addMember(className: String, member: String, start: Int, end: Int, memberStart: Int, memberEnd: Int) {
        addClass(className, start, end)
        val c = classOf(splitName(className)) ?: return
        val m = MermaidLexing.jsTrim(member)
        if (m.startsWith("<<") && m.endsWith(">>")) {
            c.annotations.add(ClassEntityText.decode(m.substring(2, m.length - 2)))
            return
        }
        val method = m.indexOf(')') > 0
        if (!method && m.isEmpty()) return
        if (overLimit(memberCount, limits.maxMembers, DiagnosticCode.TOO_MANY_MEMBERS, "members and methods", memberStart, memberEnd)) throw ClassStop()
        val parsed = ClassText.member(m, method)?.decoded()
        if (parsed == null) {
            val shown = ClassEntityText.decode(m)
            problem(INVALID_METHOD, "Mermaid cannot read the method '${ctx.quote(shown)}': it needs a name, then '(' and ')' on one line", memberStart, memberEnd)
            if (ctx.stopped) throw ClassStop()
            return
        }
        memberCount++
        if (method) c.methods.add(parsed) else c.members.add(parsed)
    }

    /** `cleanupLabel`: the `:` and the white space around the text removed. */
    private fun cleanupLabel(label: String): String {
        val l = if (label.startsWith(":")) label.substring(1) else label
        return MermaidLexing.jsTrim(l)
    }

    private fun addNote(text: String, forClass: String?, start: Int, end: Int): String {
        if (overLimit(nodeCount(), limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "classes, notes and interfaces", start, end)) throw ClassStop()
        val id = "note" + notes.size
        noteIndex[id] = notes.size
        notes.add(NoteEntry(id, forClass, text, range(start, end)))
        return id
    }

    /** JavaScript's `s.split(',')`. */
    private fun splitCommas(s: String): List<String> {
        val out = ArrayList<String>()
        var from = 0
        for (i in s.indices) {
            if (s[i] == ',') {
                out.add(s.substring(from, i))
                from = i + 1
            }
        }
        out.add(s.substring(from))
        return out
    }

    /** setCssClass's and setLink's id rule: an id starting with a digit is looked up as `classId-` + id. */
    private fun domIdRule(id: String): String = if (id.isNotEmpty() && CharClasses.isDigit(id[0])) "classId-$id" else id

    /**
     * setCssClass: ` ` and [className] appended to each class's `cssClasses`. The ids are one token and
     * may repeat: one unit per id, and the UTF-16 units appended as a store ([StoreCharge]), charged
     * before they are.
     */
    private fun setCssClass(ids: String, className: String) {
        for (raw in splitCommas(ids)) {
            val c = classOf(splitName(domIdRule(raw)))
            if (!ctx.charge(if (c == null) 1L else 1L + StoreCharge.units(1L + className.length))) throw ClassStop()
            c?.addCssClass(className)
        }
    }

    /**
     * defineClass: for each id, the style class's declarations, and the split declarations for every
     * class whose `cssClasses` holds the id (as text: `includes`). The classes an id matches do not
     * change within the statement, so a repeated id is looked up once. Charged before the work: one
     * unit per id and per declaration it stores, one per class looked at plus one per 16 UTF-16 units
     * of its `cssClasses` searched, and one per declaration copied to a class.
     */
    private fun defineClass(ids: List<String>, style: List<String>) {
        val textStyles = ArrayList<String>()
        for (s in style) {
            if (s.contains("color")) textStyles.add(s.replaceFirst("fill", "bgFill"))
        }
        val split = ArrayList<String>()
        for (s in style) split.addAll(splitCommas(s))
        val matches = HashMap<String, List<ClassEntry>>() // lookup only, never iterated
        for (id in ids) {
            var found = matches[id]
            if (found == null) {
                // The classes searched [CHECK_CLASSES] at a time, each batch charged before it is (a check
                // each: thousands of classes of long `cssClasses` are a long search).
                val list = ArrayList<ClassEntry>()
                var from = 0
                while (from < classes.size) {
                    val to = minOf(classes.size, from + CHECK_CLASSES)
                    var scanned = 0L
                    for (j in from until to) scanned += 1L + classes[j].cssClasses.length / 16
                    if (!ctx.charge(scanned)) throw ClassStop()
                    for (j in from until to) {
                        if (classes[j].cssClasses.contains(id)) list.add(classes[j])
                    }
                    from = to
                }
                matches[id] = list
                found = list
            }
            if (!ctx.charge(1L + style.size + textStyles.size + found.size.toLong() * split.size)) throw ClassStop()
            var k = styleClassIndex[id]
            if (k == null) {
                k = styleClasses.size
                styleClassIndex[id] = k
                styleClasses.add(StyleClass(id))
            }
            val sc = styleClasses[k]
            sc.textStyles.addAll(textStyles)
            sc.styles.addAll(style)
            for (c in found) c.styles.addAll(split)
        }
    }

    private fun setTooltip(ids: String, tooltip: String) {
        for (id in splitCommas(ids)) {
            val c = classOf(splitName(id)) ?: continue
            c.tooltip = tooltip
        }
    }

    private fun setLink(ids: String, link: String, target: String?) {
        for (raw in splitCommas(ids)) {
            val c = classOf(splitName(domIdRule(raw))) ?: continue
            c.link = LinkUrl.format(link)
            c.linkTarget = target ?: "_blank"
        }
        setCssClass(ids, "clickable")
    }

    private fun setClickEvent(ids: String, functionName: String, functionArgs: String?) {
        for (id in splitCommas(ids)) {
            val c = classOf(splitName(id)) ?: continue
            c.haveCallback = true
            c.callback = functionName
            c.callbackArgs = CallbackArgs.split(functionArgs, splitName(id))
        }
        setCssClass(ids, "clickable")
    }

    private fun setCssStyle(id: String, styles: List<String>) {
        val c = classOf(id) ?: return
        for (s in styles) {
            if (s.contains(",")) c.styles.addAll(splitCommas(s)) else c.styles.add(s)
        }
    }

    /**
     * `addNamespace`, inside [prefix] (the enclosing namespace's id, null at the top level): the
     * parser's frames are ClassDB's namespace stack, so the two cannot disagree.
     */
    private fun addNamespace(prefix: String?, id: String, label: String?, start: Int, end: Int): String {
        val qualified = if (prefix != null && prefix.isNotEmpty()) "$prefix.$id" else id
        // A dotted name nests too: `a.b.c` is three deep, under its enclosing namespaces' prefix.
        val parts = splitDots(qualified)
        if (parts.size > limits.maxSubgraphDepth) {
            fatal(
                DiagnosticCode.SUBGRAPHS_TOO_DEEP, "Namespace '${ctx.quote(qualified)}' would be nested more than ${limits.maxSubgraphDepth} deep",
                start, end, strict,
            )
            throw ClassStop()
        }
        val existing = namespaceIndex[qualified]
        if (existing != null) {
            val ns = namespaces[existing]
            ns.explicit = true
            if (label != null && label.isNotEmpty()) ns.label = label
            return qualified
        }
        var ancestor = ""
        var parentId: String? = null
        for (i in parts.indices) {
            ancestor = if (i == 0) parts[0] else ancestor + "." + parts[i]
            val leaf = i == parts.size - 1
            val nodeLabel = if (leaf && label != null && label.isNotEmpty()) label else parts[i]
            val at = namespaceIndex[ancestor]
            if (at == null) {
                if (overLimit(namespaces.size, limits.maxSubgraphs, DiagnosticCode.TOO_MANY_SUBGRAPHS, "namespaces", start, end)) throw ClassStop()
                namespaceIndex[ancestor] = namespaces.size
                namespaces.add(NamespaceEntry(ancestor, nodeLabel, parentId, leaf, range(start, end)))
            } else if (leaf) {
                namespaces[at].explicit = true
            }
            if (parentId != null) {
                val p = namespaces[namespaceIndex[parentId] ?: 0]
                val child = namespaces[namespaceIndex[ancestor] ?: 0]
                p.children.add(ancestor)
                if (child.parent == null) child.parent = parentId
            }
            parentId = ancestor
        }
        return qualified
    }

    /** JavaScript's `s.split('.')`. */
    private fun splitDots(s: String): List<String> {
        val out = ArrayList<String>()
        var from = 0
        for (i in s.indices) {
            if (s[i] == '.') {
                out.add(s.substring(from, i))
                from = i + 1
            }
        }
        out.add(s.substring(from))
        return out
    }

    private fun addClassesToNamespace(id: String, classNames: List<String>, noteIds: List<String>) {
        val k = namespaceIndex[id] ?: return
        val ns = namespaces[k]
        for (name in classNames) {
            val className = splitName(name)
            val c = classOf(className) ?: continue
            c.parent = id
            ns.classes.add(className)
        }
        for (noteId in noteIds) {
            val n = noteIndex[noteId] ?: continue
            notes[n].parent = id
            ns.notes.add(noteId)
        }
    }

    // ---- The model ----

    private fun model(): ClassModel {
        val outClasses = ArrayList<ClassNodeModel>(classes.size)
        for (c in classes) {
            outClasses.add(
                ClassNodeModel(
                    c.id, "class:" + c.id, c.type, c.label, c.cssClasses, ArrayList(c.members), ArrayList(c.methods),
                    ArrayList(c.annotations), ArrayList(c.styles), c.parent, c.link, c.linkTarget, c.haveCallback, c.tooltip,
                    c.callback, c.callbackArgs, c.range, c.labelSet,
                ),
            )
        }
        val outNotes = ArrayList<ClassNoteModel>(notes.size)
        for (n in notes) outNotes.add(ClassNoteModel(n.id, "note:" + n.id, n.forClass, n.text, n.parent, n.range))
        val outNamespaces = ArrayList<ClassNamespaceModel>(namespaces.size)
        for (ns in namespaces) {
            outNamespaces.add(
                ClassNamespaceModel(
                    ns.id, "cluster:" + ns.id, ns.label, ns.parent, ns.explicit, ArrayList(ns.classes.list), ArrayList(ns.notes.list),
                    ArrayList(ns.children.list), ns.range,
                ),
            )
        }
        val defs = ArrayList<FlowClassDef>(styleClasses.size)
        for (sc in styleClasses) defs.add(FlowClassDef(sc.id, ArrayList(sc.styles), ArrayList(sc.textStyles)))
        return ClassModel(
            direction, outClasses, ArrayList(relations), outNotes, outNamespaces, ArrayList(interfaces), defs, accTitle, accDescr, title, config,
        )
    }

    companion object {
        /** Classes searched between two checks when a `classDef` id looks for the classes that have it. */
        private const val CHECK_CLASSES = 64

        // Getters, not stored values: DiagnosticCode.ALL reads ClassFamily.codes while it initializes.

        /** `MF1301`: an annotation statement names a class not declared before it (Mermaid's database throws). */
        val CLASS_NOT_DECLARED: DiagnosticCode
            get() = DiagnosticCode.family("MF1301")

        /** `MF1302`: a member Mermaid takes for a method has no method shape (Mermaid's ClassMember throws). */
        val INVALID_METHOD: DiagnosticCode
            get() = DiagnosticCode.family("MF1302")
    }
}

/** The `class:` settings: `hideEmptyMembersBox`, `hierarchicalNamespaces`, `nodeSpacing`, `rankSpacing`. */
internal class ClassConfigSection : ConfigSection() {
    override val key: String get() = "class"
    override val directiveConfigKey: String get() = "classDiagram"

    var hideEmptyMembersBox = false
    var hierarchicalNamespaces = true
    var nodeSpacing: Double? = null
    var rankSpacing: Double? = null

    override fun clear() {
        hideEmptyMembersBox = false
        hierarchicalNamespaces = true
        nodeSpacing = null
        rankSpacing = null
    }

    override fun read(map: ConfigValue, clearOnNull: Boolean, reader: ConfigReader) {
        for (i in map.keys.indices) {
            val key = map.keys[i]
            val v = map.values[i]
            if (v.kind == ConfigValue.NULL) {
                if (!clearOnNull) continue
                when (key) {
                    "hideEmptyMembersBox" -> hideEmptyMembersBox = false
                    "hierarchicalNamespaces" -> hierarchicalNamespaces = true
                    "nodeSpacing" -> nodeSpacing = null
                    "rankSpacing" -> rankSpacing = null
                }
                continue
            }
            when (key) {
                "hideEmptyMembersBox" -> hideEmptyMembersBox = v.kind == ConfigValue.BOOL && v.truthy()
                "hierarchicalNamespaces" -> hierarchicalNamespaces = !(v.kind == ConfigValue.BOOL && !v.truthy())
                // The scene takes up to 2,000 (and 0 as unset).
                "nodeSpacing" -> reader.clamped("class.$key", v, 0.0, 2000.0)?.let { nodeSpacing = it }
                "rankSpacing" -> reader.clamped("class.$key", v, 0.0, 2000.0)?.let { rankSpacing = it }
                else -> reader.ignored("class.$key", map.keyStarts[i], map.keyEnds[i])
            }
        }
    }

    /** The diagram's [ClassConfig]: [reader]'s theme variables with these settings. */
    fun config(reader: ConfigReader): ClassConfig {
        val variables = reader.themeVariables()
        if (variables.isEmpty() && !hideEmptyMembersBox && hierarchicalNamespaces && nodeSpacing == null && rankSpacing == null) return ClassConfig.DEFAULT
        return ClassConfig(variables, hideEmptyMembersBox, hierarchicalNamespaces, nodeSpacing, rankSpacing)
    }
}
