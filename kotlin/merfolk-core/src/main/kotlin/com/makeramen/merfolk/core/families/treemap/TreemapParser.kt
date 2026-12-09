package com.makeramen.merfolk.core

// The treemap lexer and parser: internal. Port changes line by line to TreemapParser.swift.
//
// Mermaid 12.2.0 parses treemaps with a Langium grammar (packages/parser/src/language/treemap/
// treemap.langium, its value converter and token builder) and fills TreeMapDB from the tree
// (diagrams/treemap/parser.ts, db.ts and utils.ts' buildHierarchy; MIT, Copyright (c) 2014 - 2022 Knut
// Sveidqvist; see THIRD_PARTY_NOTICES.md). Mermaid rejects the source on any lexer or parser error;
// the grammar's validator (one root) is never run, and populate throws on nothing.
//
// The grammar does not import Mermaid's common terminals, and its lexer is Chevrotain's as Langium
// builds it, the token types tried in the grammar's order (checked against the generated lexer):
// ACC_DESCR, ACC_TITLE and TITLE (each with the spaces and tabs before it), TREEMAP_KEYWORD
// (`treemap-beta` or `treemap`, no word boundary), CLASS_DEF (`classDef`, white space, a name of two or
// more word characters, then optionally white space and anything to a `;` or the line's end, then an
// optional `;`; `\s` runs across line breaks), `:::`, `:`, `,`, INDENTATION (`[ \t]+`; the hidden
// white space rule after it never matches), the hidden comment (`%%` to the line's end) and line break
// (`\r?\n`), ID2 (`[a-zA-Z_][a-zA-Z0-9_]*`), NUMBER2 (`[0-9_.,]+`) and STRING2 (`"[^"]*"` or `'[^']*'`,
// across lines, no escapes). Where none matches, characters are skipped until one does, and that run is
// a lexer error.
//
// Line breaks are hidden, so a row is its tokens wherever the lines break: the header, then any number
// of `title`, `accTitle`, `accDescr` and rows. A row is INDENTATION (optional: its length is the row's
// level), then a `classDef` or an item: a leaf `"name" [ws] (':' | ',') [ws] number [':::' class]` or a
// section `"name" [':::' class]`. White space anywhere but before an item is a token too: white space at
// a line's end indents the next row, and before an indented row, or at the end of the source, it is a
// parse error. Mermaid's cleanupText has run first, in MermaidSource: inside an HTML tag, `="…"` is
// `='…'`.

internal class TreemapParser(private val ctx: ParseContext) {
    // The text after Mermaid's cleanupText (MermaidSource rewrites attribute quotes in tags).
    private val text: String = ctx.text
    private val n = text.length
    private val t = LangiumTerminals(text, ctx.virtualNewline)

    // The current token, and whether a line break (or a comment) came before it.
    private var kind = EOF
    private var tokStart = 0
    private var tokEnd = 0
    private var lineBefore = false
    private var pos = 0
    private var prevEnd = 0
    private var errorWhy = LangiumTerminals.PLAIN

    // The token after it, read ahead by [peek].
    private var peeked = false
    private var peekKind = EOF
    private var peekStart = 0
    private var peekEnd = 0
    private var peekLine = false
    private var peekPos = 0
    private var peekWhy = LangiumTerminals.PLAIN

    // The rows, as Langium builds them: the items in order, with their rows' ranges.
    private val names = ArrayList<String>()
    private val leaf = ArrayList<Boolean>()
    private val values = ArrayList<Double?>()
    private val classes = ArrayList<String?>()
    private val levels = ArrayList<Int>()
    private val rowStarts = ArrayList<Int>()
    private val rowEnds = ArrayList<Int>()

    // The classDefs: names in the order first defined, their declarations as addClass splits them.
    private val classNames = ArrayList<String>()
    private val classStyles = ArrayList<ArrayList<String>>()
    private val classIndex = HashMap<String, Int>() // lookup only, never iterated

    private var title: String? = null
    private var accTitle: String? = null
    private var accDescr: String? = null

    fun parse(): ParseResult {
        val section = TreemapConfigSection()
        val reader = ctx.readConfig(section)
        if (ctx.stopped) return ctx.result(null)
        advance()
        header()
        while (!ctx.stopped) {
            if (!ctx.step(tokStart)) break
            when (kind) {
                EOF -> break
                TITLE, ACC_TITLE, ACC_DESCR -> textStatement()
                INDENT, STRING, CLASS_DEF -> row()
                else -> {
                    val s = tokStart
                    problem(statementMessage())
                    skip(s)
                }
            }
        }
        ctx.holdFrom(t.heldFrom)
        if (ctx.rejected) return ctx.result(null)
        val model = populate(reader, section) ?: return ctx.result(null)
        return ctx.result(model)
    }

    // ---- Statements ----

    private fun header() {
        val s = tokStart
        if (kind != KEYWORD) {
            problem("Expected 'treemap' or 'treemap-beta', found ${describe()}")
            if (ctx.stopped) return
            skip(s)
            return
        }
        val e = tokEnd
        advance()
        // `treemap` may still become `treemap-beta`: complete once something follows it.
        ctx.addStatement(s, e, StatementKind.HEADER, kind != EOF)
    }

    /** `title`, `accTitle` or `accDescr`: Langium keeps the last of each; populateCommonDb sets only a non-empty one. */
    private fun textStatement() {
        val s = tokStart
        val e = tokEnd
        val k = kind
        // The token holds the spaces and tabs before the word.
        var w = s
        while (text[w] == ' ' || text[w] == '\t') w++
        val value = when (k) {
            TITLE -> t.titleValue(w, e)
            ACC_TITLE -> t.accTitleValue(w, e)
            else -> t.accDescrValue(w, e)
        }
        advance()
        // A line runs to its end, so it is complete once a real line break (or a `%%`) ends it; a block at its `}`.
        val complete = e < ctx.virtualNewline || (k == ACC_DESCR && text[e - 1] == '}')
        ctx.addStatement(w, e, if (k == TITLE) StatementKind.TITLE else StatementKind.ACCESSIBILITY, complete)
        val v = if (value.isEmpty()) null else value
        when (k) {
            TITLE -> title = v
            ACC_TITLE -> accTitle = v
            else -> accDescr = v
        }
    }

    /** A row: its indentation, then a `classDef` or an item. */
    private fun row() {
        val s = tokStart
        var level = 0
        if (kind == INDENT) {
            level = tokEnd - tokStart
            val first = tokStart
            val firstEnd = tokEnd
            advance()
            if (kind == EOF || (lineBefore && kind != STRING && kind != CLASS_DEF)) {
                // White space at a line's end (or the source's) before more of it, a title or nothing:
                // Mermaid's grammar has no rule for an indentation there.
                ctx.problem(
                    TRAILING_WHITE_SPACE,
                    when (kind) {
                        EOF -> "White space at the end of the source: Mermaid rejects it"
                        INDENT -> "White space at the end of a line before an indented row: Mermaid reads it as more of the row's indentation and rejects it"
                        else -> "White space at the end of a line before ${describe()}: Mermaid reads it as an indentation and rejects it"
                    },
                    first, firstEnd,
                )
                if (ctx.stopped) return
                if (kind != INDENT) {
                    // Lenient: the white space is dropped; what follows is read on its own.
                    ctx.addStatement(s, firstEnd, StatementKind.SKIPPED, kind != EOF)
                    return
                }
                // Lenient: the row's own line's indentation.
                while (kind == INDENT) {
                    level = tokEnd - tokStart
                    advance()
                }
                if (kind == EOF) {
                    ctx.addStatement(s, firstEnd, StatementKind.SKIPPED, false)
                    return
                }
            }
        }
        when (kind) {
            CLASS_DEF -> classDef(s)
            STRING -> item(s, level)
            else -> {
                problem("Expected a quoted name or 'classDef' after the indentation, found ${describe()}")
                skip(s)
            }
        }
    }

    /** `"name"`, then for a leaf `: value` (or `, value`), then `:::class`. */
    private fun item(s: Int, level: Int) {
        val name = text.substring(tokStart + 1, tokEnd - 1)
        advance()
        val isLeaf = kind == SEP || kind == COMMA || (kind == INDENT && (peek() == SEP || peekKind == COMMA))
        var value: Double? = null
        if (isLeaf) {
            if (kind == INDENT) advance()
            advance()
            if (kind == INDENT) advance()
            if (kind != NUMBER) {
                problem("Expected a number after the ':', found ${describe()}")
                skip(s)
                return
            }
            // Langium's value converter: parseFloat of the digits without their commas.
            value = JsNumber.parseFloat(text.substring(tokStart, tokEnd).replace(",", ""))
            advance()
        }
        var cls: String? = null
        if (kind == STYLE_SEP) {
            advance()
            if (kind != ID) {
                problem("Expected a class name after ':::', found ${describe()}")
                skip(s)
                return
            }
            cls = text.substring(tokStart, tokEnd)
            advance()
        }
        val e = prevEnd
        // Complete once a token follows that cannot continue it (white space then nothing may still
        // turn a section into a leaf).
        val complete = kind != EOF && !(kind == INDENT && peek() == EOF)
        ctx.addStatement(s, e, StatementKind.DECLARATION, complete)
        // The next token on its line may still complete it (`"a" "b"`: the second starts once its quote
        // comes), so the streaming session parses again however the text grows.
        if (!complete) ctx.holdIfLast(e)
        names.add(name)
        leaf.add(isLeaf)
        values.add(value)
        classes.add(cls)
        levels.add(level)
        rowStarts.add(s)
        rowEnds.add(e)
    }

    /** `classDef name styles;`: Mermaid's addClass, run before any item reads it. */
    private fun classDef(s: Int) {
        val ts = tokStart
        val te = tokEnd
        var i = ts + CLASS_DEF_WORD.length
        while (CharClasses.isJsSpace(text[i])) i++
        val nameStart = i
        while (i < te && isWordChar(text[i])) i++
        val name = text.substring(nameStart, i)
        var style = ""
        var styleStart = i
        if (i < te && CharClasses.isJsSpace(text[i])) {
            while (i < te && CharClasses.isJsSpace(text[i])) i++
            styleStart = i
            while (i < te && text[i] != ';' && text[i] != '\n' && text[i] != '\r') i++
            style = text.substring(styleStart, i)
        }
        advance()
        // A line break inside the token: the name's line had no styles, so the next line became them.
        val spans = style.isNotEmpty() && text.lastIndexOf('\n', styleStart - 1) >= nameStart
        if (spans) {
            ctx.warning(
                CLASS_DEF_SPANS_LINES,
                "'classDef $name' has no styles on its line, so Mermaid reads the next line as its styles; what is on that line is not drawn",
                ts, te,
            )
        }
        // Complete at its `;`, or once its line has ended.
        ctx.addStatement(s, te, StatementKind.STYLE, te < ctx.virtualNewline || text[te - 1] == ';')
        addClass(name, style, ts, te)
    }

    /** TreeMapDB.addClass: `\,` kept, every other `,` a `;`, split at `;`; the declarations added to the class's. */
    private fun addClass(name: String, style: String, start: Int, end: Int) {
        val declarations = style.replace("\\,", "§§§").replace(',', ';').replace("§§§", ",").split(';')
        if (!ctx.charge(StoreCharge.units(declarations.size.toLong()))) return
        var k = classIndex[name]
        if (k == null) {
            k = classNames.size
            classIndex[name] = k
            classNames.add(name)
            classStyles.add(ArrayList())
        }
        for (d in declarations) {
            classStyles[k].add(d)
            val problem = ElementStyles.problem(d)
            if (problem != null) ctx.warning(DiagnosticCode.INVALID_STYLE_VALUE, problem, start, end)
        }
    }

    private fun statementMessage(): String = when (kind) {
        KEYWORD -> "'${text.substring(tokStart, tokEnd)}' only belongs at the start"
        else -> "Expected an item such as \"name\": 10, a section \"name\", 'classDef', a title or an accessibility statement, found ${describe()}"
    }

    // ---- TreeMapDB ----

    /**
     * Mermaid's populate: the classDefs first, then each item's level (its indentation), name, value
     * and class, and buildHierarchy's tree: an item goes under the last section before it with a lower
     * level, else to the top; a leaf holds nothing. Null when a limit stops the parse.
     */
    private fun populate(reader: ConfigReader?, section: TreemapConfigSection): TreemapModel? {
        val count = names.size
        val parents = IntArray(count)
        val depths = IntArray(count)
        val childLists = ArrayList<ArrayList<Int>>(count)
        val roots = ArrayList<Int>()
        // The open sections, innermost last: node index and level.
        val stackNode = IntArray(count)
        val stackLevel = IntArray(count)
        var top = 0
        for (k in 0 until count) {
            if (!ctx.charge(1)) return null
            if (ctx.overLimit(k, ctx.limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "treemap items", rowStarts[k], rowEnds[k])) return null
            val level = levels[k]
            while (top > 0 && stackLevel[top - 1] >= level) top--
            if (ctx.overLimit(top, ctx.limits.maxSubgraphDepth, DiagnosticCode.SUBGRAPHS_TOO_DEEP, "levels of nested sections", rowStarts[k], rowEnds[k])) return null
            childLists.add(ArrayList())
            if (top == 0) {
                parents[k] = -1
                roots.add(k)
            } else {
                parents[k] = stackNode[top - 1]
                childLists[stackNode[top - 1]].add(k)
            }
            depths[k] = top
            if (!leaf[k]) {
                stackNode[top] = k
                stackLevel[top] = level
                top++
            }
        }
        val empty = emptyList<String>()
        val nodes = ArrayList<TreemapNode>(count)
        for (k in 0 until count) {
            val cls = classes[k]
            val styleIndex = if (cls == null) null else classIndex[cls]
            val styles: List<String> = if (styleIndex == null) empty else classStyles[styleIndex]
            val id = (if (leaf[k]) "leaf:" else "section:") + k
            nodes.add(
                TreemapNode(
                    names[k], leaf[k], values[k], cls, styles, parents[k], childLists[k], depths[k], levels[k], id,
                    ctx.range(rowStarts[k], rowEnds[k]),
                ),
            )
        }
        val defs = ArrayList<TreemapClassDef>(classNames.size)
        for (k in classNames.indices) defs.add(TreemapClassDef(classNames[k], classStyles[k]))
        val fmTitle = reader?.title
        return TreemapModel(
            nodes, roots, defs, title, accTitle, accDescr, if (fmTitle.isNullOrEmpty()) null else fmTitle, section.settings(),
            reader?.themeVariables() ?: emptyList(),
        )
    }

    // ---- Problems ----

    /** The problem at the current token: a lexer error as such, otherwise [message]. */
    private fun problem(message: String) {
        if (kind == ERROR) {
            when (errorWhy) {
                LangiumTerminals.UNCLOSED_DOUBLE ->
                    ctx.problem(DiagnosticCode.UNTERMINATED, "A quoted text is not closed with '\"'", tokStart, tokStart + 1)
                LangiumTerminals.UNCLOSED_SINGLE ->
                    ctx.problem(DiagnosticCode.UNTERMINATED, "A quoted text is not closed with \"'\"", tokStart, tokStart + 1)
                LangiumTerminals.UNCLOSED_DESCRIPTION ->
                    ctx.problem(DiagnosticCode.UNTERMINATED, "An accessibility description is not closed with '}'", tokStart, tokEnd)
                else -> ctx.problem(DiagnosticCode.UNRECOGNIZED_TEXT, "Unrecognized text ${describe()}", tokStart, tokEnd)
            }
            return
        }
        ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, message, tokStart, tokEnd)
    }

    /**
     * Lenient mode's skip over a statement that began at [s] and failed at the current token: on from
     * the first line that starts after [s]'s (read again from there when the statement ran past it),
     * recorded as skipped. It is incomplete when the input ended first or an unterminated quote made it
     * fail: more text may mend it. It is incomplete too when it ran past its line, as it is recorded only
     * to its line's end: a streaming cut there would read that line alone as a row the whole text drops.
     */
    private fun skip(s: Int) {
        if (ctx.stopped) return
        var cutShort = kind == ERROR && errorWhy != LangiumTerminals.PLAIN
        // The line the statement's first word is on (past an indentation that ends the line before).
        var q = s
        while (q < n && (text[q] == ' ' || text[q] == '\t' || text[q] == '\n' || text[q] == '\r')) q++
        val lineEnd = text.indexOf('\n', q)
        if (kind != EOF && lineEnd >= 0 && lineEnd < tokStart) {
            if (lineBefore) {
                // It failed at the first token of a later line: what starts a statement is read as one;
                // anything else has had its problem reported, and its line is skipped with it.
                if (kind == STRING || kind == INDENT || kind == CLASS_DEF || kind == TITLE || kind == ACC_TITLE || kind == ACC_DESCR) {
                    addStatementSkipped(s, prevEnd, true)
                    return
                }
            } else {
                // The statement ran onto later lines: go on from the first of them. Its span ends at its
                // line's end, where its line alone may read as a row, so the stream holds it to the end.
                addStatementSkipped(s, lineEnd, false)
                reset(lineEnd + 1)
                return
            }
        }
        // The rest of the statement's line.
        if (kind != EOF) advance()
        while (kind != EOF && !lineBefore) {
            if (kind == ERROR && errorWhy != LangiumTerminals.PLAIN) cutShort = true
            advance()
        }
        val complete = kind != EOF && !cutShort
        addStatementSkipped(s, prevEnd, complete)
        // More text on its line may still mend it (`"a":` then ` 1`, a quote closed), so the streaming
        // session parses again however the text grows.
        if (!complete) ctx.holdIfLast(prevEnd)
    }

    private fun addStatementSkipped(s: Int, e: Int, complete: Boolean) {
        ctx.addStatement(s, if (e > s) e else s, StatementKind.SKIPPED, complete)
    }

    private fun describe(): String = when (kind) {
        EOF -> "the end of the input"
        INDENT -> "white space"
        else -> "'" + ctx.quote(text.substring(tokStart, tokEnd)) + "'"
    }

    // ---- Lexer ----

    /** Reads the next visible token into [kind], [tokStart] and [tokEnd], skipping hidden ones. */
    private fun advance() {
        prevEnd = tokEnd
        if (peeked) {
            peeked = false
            kind = peekKind
            tokStart = peekStart
            tokEnd = peekEnd
            lineBefore = peekLine
            pos = peekPos
            errorWhy = peekWhy
            return
        }
        lex()
    }

    /** Lexing goes on from [p] (a line's start), as if the tokens before it had been read. */
    private fun reset(p: Int) {
        peeked = false
        pos = p
        tokEnd = p
        lex()
        lineBefore = true
    }

    /** The kind of the token after the current one, read ahead (its place in the peek fields). */
    private fun peek(): Int {
        if (peeked) return peekKind
        val k = kind
        val s = tokStart
        val e = tokEnd
        val l = lineBefore
        val w = errorWhy
        val p = pos
        lex()
        peekKind = kind
        peekStart = tokStart
        peekEnd = tokEnd
        peekLine = lineBefore
        peekPos = pos
        peekWhy = errorWhy
        peeked = true
        kind = k
        tokStart = s
        tokEnd = e
        lineBefore = l
        errorWhy = w
        pos = p
        return peekKind
    }

    private fun lex() {
        var line = false
        while (true) {
            if (pos >= n) {
                kind = EOF
                tokStart = n
                tokEnd = n
                lineBefore = line
                return
            }
            val m = match(pos)
            if (m.matched) {
                if (matched == HIDDEN) {
                    line = true
                    pos = m.end
                    continue
                }
                kind = matched
                tokStart = pos
                tokEnd = m.end
                lineBefore = line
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
            lineBefore = line
            pos = p
            return
        }
    }

    /** What [match] matched: a token kind or [HIDDEN]. */
    private var matched = EOF

    /**
     * The end of the first rule that matches at [p] (its kind in [matched]), or why none does: the
     * reason of the last matcher tried that gave one (LangiumTerminals' rule).
     */
    private fun match(p: Int): TerminalMatch {
        var failed = TerminalMatch.NO_MATCH
        val c = text[p]
        // ACC_DESCR, ACC_TITLE and TITLE, each with the spaces and tabs before its word.
        if (c == ' ' || c == '\t' || c == 'a' || c == 't') {
            var w = p
            while (w < n && (text[w] == ' ' || text[w] == '\t')) w++
            if (w < n && text[w] == 'a') {
                val d = t.accDescrEnd(w)
                if (d.matched) {
                    matched = ACC_DESCR
                    return d
                }
                failed = d
                val e = t.accTitleEnd(w)
                if (e >= 0) {
                    matched = ACC_TITLE
                    return TerminalMatch(e)
                }
            }
            if (w < n && text[w] == 't') {
                val e = t.titleEnd(w)
                if (e >= 0) {
                    matched = TITLE
                    return TerminalMatch(e)
                }
            }
        }
        if (c == 't') {
            if (MermaidSource.startsWith(text, KEYWORD_BETA, p)) {
                matched = KEYWORD
                return TerminalMatch(p + KEYWORD_BETA.length)
            }
            if (MermaidSource.startsWith(text, KEYWORD_WORD, p)) {
                matched = KEYWORD
                return TerminalMatch(p + KEYWORD_WORD.length)
            }
        }
        if (c == 'c') {
            val e = classDefEnd(p)
            if (e >= 0) {
                matched = CLASS_DEF
                return TerminalMatch(e)
            }
        }
        if (c == ':') {
            if (p + 2 < n && text[p + 1] == ':' && text[p + 2] == ':') {
                matched = STYLE_SEP
                return TerminalMatch(p + 3)
            }
            matched = SEP
            return TerminalMatch(p + 1)
        }
        if (c == ',') {
            matched = COMMA
            return TerminalMatch(p + 1)
        }
        if (c == ' ' || c == '\t') {
            matched = INDENT
            return TerminalMatch(t.whitespaceEnd(p))
        }
        if (c == '%' && p + 1 < n && text[p + 1] == '%') {
            // `%%[^\n]*`.
            var e = p + 2
            while (e < n && text[e] != '\n') e++
            matched = HIDDEN
            return TerminalMatch(e)
        }
        if (c == '\n' || c == '\r') {
            val e = t.newlineEnd(p)
            if (e >= 0) {
                matched = HIDDEN
                return TerminalMatch(e)
            }
        }
        if ((c in 'a'..'z') || (c in 'A'..'Z') || c == '_') {
            var e = p + 1
            while (e < n && isWordChar(text[e])) e++
            matched = ID
            return TerminalMatch(e)
        }
        if ((c in '0'..'9') || c == '.') {
            var e = p + 1
            while (e < n && ((text[e] in '0'..'9') || text[e] == '_' || text[e] == '.' || text[e] == ',')) e++
            matched = NUMBER
            return TerminalMatch(e)
        }
        if (c == '"' || c == '\'') {
            val close = text.indexOf(c, p + 1)
            if (close >= 0) {
                matched = STRING
                return TerminalMatch(close + 1)
            }
            failed = TerminalMatch.failed(if (c == '"') LangiumTerminals.UNCLOSED_DOUBLE else LangiumTerminals.UNCLOSED_SINGLE)
        }
        return failed
    }

    /**
     * CLASS_DEF, `classDef\s+([a-zA-Z_][a-zA-Z0-9_]+)(?:\s+([^;\r\n]*))?(?:;)?`, at [p], or -1. Every
     * part after the name is optional and greedy, so the first match is the longest: all the white space
     * after the name (line breaks too), then the rest of that line up to a `;`, then the `;`.
     */
    private fun classDefEnd(p: Int): Int {
        if (!MermaidSource.startsWith(text, CLASS_DEF_WORD, p)) return -1
        var i = p + CLASS_DEF_WORD.length
        if (i >= n || !CharClasses.isJsSpace(text[i])) return -1
        while (i < n && CharClasses.isJsSpace(text[i])) i++
        if (i >= n || !(isWordChar(text[i]) && !(text[i] in '0'..'9'))) return -1
        val nameStart = i
        i++
        while (i < n && isWordChar(text[i])) i++
        if (i - nameStart < 2) return -1
        if (i < n && CharClasses.isJsSpace(text[i])) {
            while (i < n && CharClasses.isJsSpace(text[i])) i++
            while (i < n && text[i] != ';' && text[i] != '\r' && text[i] != '\n') i++
        }
        if (i < n && text[i] == ';') i++
        return i
    }

    private fun isWordChar(c: Char): Boolean = (c in 'a'..'z') || (c in 'A'..'Z') || (c in '0'..'9') || c == '_'

    internal companion object {
        /**
         * White space at the end of a line that Mermaid reads as an indentation no rule takes: before
         * an indented row (two indentations in a row) or at the end of the source. Strict mode rejects
         * the source, as Mermaid does; lenient mode warns and takes the row's own indentation.
         */
        val TRAILING_WHITE_SPACE: DiagnosticCode get() = DiagnosticCode.family("MF1841")

        /**
         * A warning in both modes: a `classDef` with nothing after its name on its line, whose pattern's
         * white space runs over the line break and takes the next line as its styles, as Mermaid reads it.
         */
        val CLASS_DEF_SPANS_LINES: DiagnosticCode get() = DiagnosticCode.family("MF2841")

        private const val EOF = 0
        private const val KEYWORD = 1
        private const val ACC_DESCR = 2
        private const val ACC_TITLE = 3
        private const val TITLE = 4
        private const val CLASS_DEF = 5
        private const val STYLE_SEP = 6
        private const val SEP = 7
        private const val COMMA = 8
        private const val INDENT = 9
        private const val ID = 10
        private const val NUMBER = 11
        private const val STRING = 12
        private const val ERROR = 13
        private const val HIDDEN = 14

        private const val KEYWORD_WORD = "treemap"
        private const val KEYWORD_BETA = "treemap-beta"
        private const val CLASS_DEF_WORD = "classDef"
    }
}

/**
 * The `treemap:` settings Mermaid's renderer reads (`TreemapDiagramConfig`): `padding` (0 to 100 here),
 * `diagramPadding` (0 to 1,000), `nodeWidth` and `nodeHeight` (0 to 1,000; 0 is Mermaid's 960 by 500),
 * `showValues` (a boolean) and `valueFormat` (a string: a d3-format specifier, or Mermaid's `$` forms).
 * Any other key (`useMaxWidth`: the views fit anyway; `borderWidth`, `labelFontSize`, `valueFontSize`,
 * which Mermaid's renderer does not read), a value of the wrong kind or out of range, and a
 * `valueFormat` d3 cannot read (Mermaid formats with `,` then, or after a `$` fails to render; merfolk
 * formats with `,`), is an `MF2008` information.
 */
internal class TreemapConfigSection : ConfigSection() {
    override val key: String get() = "treemap"
    override val directiveConfigKey: String get() = "treemap"

    var padding: Double? = null
    var diagramPadding: Double? = null
    var showValues: Boolean? = null
    var nodeWidth: Double? = null
    var nodeHeight: Double? = null
    var valueFormat: String? = null

    override fun clear() {
        padding = null
        diagramPadding = null
        showValues = null
        nodeWidth = null
        nodeHeight = null
        valueFormat = null
    }

    fun settings(): TreemapSettings {
        val d = TreemapSettings.DEFAULT
        return TreemapSettings(
            padding ?: d.padding, diagramPadding ?: d.diagramPadding, showValues ?: d.showValues, nodeWidth ?: d.nodeWidth,
            nodeHeight ?: d.nodeHeight, valueFormat ?: d.valueFormat,
        )
    }

    override fun read(map: ConfigValue, clearOnNull: Boolean, reader: ConfigReader) {
        for (i in map.keys.indices) {
            val key = map.keys[i]
            val v = map.values[i]
            if (v.kind == ConfigValue.NULL) {
                if (!clearOnNull) continue
                when (key) {
                    "padding" -> padding = null
                    "diagramPadding" -> diagramPadding = null
                    "showValues" -> showValues = null
                    "nodeWidth" -> nodeWidth = null
                    "nodeHeight" -> nodeHeight = null
                    "valueFormat" -> valueFormat = null
                }
                continue
            }
            val name = "treemap.$key"
            // Why a value of a key merfolk reads is ignored, or null when it is read.
            val why: String? = when (key) {
                "padding" -> if (reader.clamped(name, v, 0.0, 100.0)?.let { padding = it } != null) null else NOT_A_NUMBER
                "diagramPadding" -> if (reader.clamped(name, v, 0.0, 1000.0)?.let { diagramPadding = it } != null) null else NOT_A_NUMBER
                "nodeWidth" -> if (reader.clamped(name, v, 0.0, 1000.0)?.let { nodeWidth = it } != null) null else NOT_A_NUMBER
                "nodeHeight" -> if (reader.clamped(name, v, 0.0, 1000.0)?.let { nodeHeight = it } != null) null else NOT_A_NUMBER
                "showValues" -> {
                    if (v.kind == ConfigValue.BOOL) showValues = v.text == "true"
                    if (v.kind == ConfigValue.BOOL) null else "it is not true or false"
                }
                "valueFormat" -> {
                    if (v.kind == ConfigValue.STRING) {
                        valueFormat = v.text
                        TreemapValues.problem(v.text)?.let { reader.ignoredValue(name, it, v.start, v.end) }
                    }
                    if (v.kind == ConfigValue.STRING) null else "it is not a string"
                }
                else -> {
                    reader.ignored(name, map.keyStarts[i], map.keyEnds[i])
                    null
                }
            }
            if (why != null) reader.ignoredValue(name, why, v.start, v.end)
        }
    }

    private companion object {
        const val NOT_A_NUMBER = "it is not a number"
    }
}
