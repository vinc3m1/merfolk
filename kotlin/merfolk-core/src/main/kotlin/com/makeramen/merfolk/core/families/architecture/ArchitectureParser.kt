package com.makeramen.merfolk.core

// The architecture diagram lexer and parser: internal. Port changes line by line to
// ArchitectureParser.swift.
//
// Mermaid 12.2.0 parses architecture diagrams with a Langium grammar (packages/parser/src/language/
// architecture/architecture.langium, arch.langium and common/common.langium, with the value
// converter's ARCH_ICON and ARCH_TITLE rules) and fills ArchitectureDB from the tree
// (diagrams/architecture/architectureParser.ts and architectureDb.ts, MIT, Copyright (c) 2014 - 2022
// Knut Sveidqvist; see THIRD_PARTY_NOTICES.md). Mermaid rejects the source on any lexer or parser
// error, and the database then throws on an id used twice, a parent that is not a group defined
// before, an edge to an id it does not have or to a group, a `{group}` that crosses no group's border,
// and an `align` hint with a member that is not a service or junction or that is named twice; so strict
// mode stops at the first problem.
//
// The lexer is Chevrotain's as Langium builds it, its token types in the order of Mermaid's generated
// lexer (as Pele's obsidianmd/pele@3a2f075 src/diagrams/architecture/parser.ts lists them, MIT): white
// space, the keywords `architecture-beta`, `junction`, `service`, `column`, `group`, `align`, `row`,
// `in` (each unless an ID that starts there is longer), `--` and `-` (unless a hidden YAML block
// starts there), `:`, ARROW_DIRECTION (`L`, `R`, `T` or `B`, with no longer alternative: an id that
// starts with one of those letters reads as a side and the rest), ARROW_GROUP (`{group}`), ARROW_INTO
// (`<`, `>`), ACC_DESCR, ACC_TITLE, TITLE (before ID, so `titles` reads `title` and `s`), STRING, ID,
// NEWLINE, the hidden YAML, DIRECTIVE and comment rules, ARCH_ICON (`(name)`) and ARCH_TITLE
// (`[text]`). Where none matches, characters are skipped until one does, and that run is a lexer error.
//
// The grammar: line breaks, `architecture-beta`, then any number of line breaks, `title`, `accTitle`
// and `accDescr` statements, and statements (`group`, `service`, `junction`, edges `a:R -- L:b`,
// `align`), each followed by a line break or the end.

internal class ArchitectureParser(private val ctx: ParseContext) {
    private val text: String = MermaidLexing.attributeQuotes(ctx.text)
    private val n = text.length
    private val t = LangiumTerminals(text, ctx.virtualNewline)

    private var kind = EOF
    private var tokStart = 0
    private var tokEnd = 0
    private var pos = 0
    private var prevEnd = 0
    private var errorWhy = LangiumTerminals.PLAIN

    // The tree, as Langium builds it: each kind of statement in order, with its range.
    private class GroupAst(val id: String, val icon: String?, val title: String?, val parent: String?, val s: Int, val e: Int)
    private class NodeAst(
        val id: String,
        val icon: String?,
        val iconText: String?,
        val title: String?,
        val parent: String?,
        val s: Int,
        val e: Int,
    )
    private class EdgeAst(
        val lhsId: String,
        val lhsGroup: Boolean,
        val lhsSide: ArchitectureSide,
        val lhsInto: Boolean,
        val title: String?,
        val rhsInto: Boolean,
        val rhsSide: ArchitectureSide,
        val rhsId: String,
        val rhsGroup: Boolean,
        val s: Int,
        val e: Int,
    )
    private class AlignAst(val row: Boolean, val members: List<String>, val s: Int, val e: Int)

    private val groupAsts = ArrayList<GroupAst>()
    private val serviceAsts = ArrayList<NodeAst>()
    private val junctionAsts = ArrayList<NodeAst>()
    private val edgeAsts = ArrayList<EdgeAst>()
    private val alignAsts = ArrayList<AlignAst>()
    private var title: String? = null
    private var accTitle: String? = null
    private var accDescr: String? = null

    fun parse(): ParseResult {
        val section = ArchitectureConfigSection()
        val reader = ctx.readConfig(section)
        if (ctx.stopped) return ctx.result(null)
        advance()
        while (kind == NEWLINE) advance()
        header()
        while (!ctx.stopped) {
            if (!ctx.step(tokStart)) break
            when (kind) {
                NEWLINE -> advance()
                EOF -> break
                TITLE, ACC_TITLE, ACC_DESCR -> textStatement()
                GROUP -> group()
                SERVICE -> service()
                JUNCTION -> junction()
                ID -> edge()
                ALIGN -> align()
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
        if (kind != HEADER) {
            problem("Expected 'architecture-beta', found ${describe()}")
            if (ctx.stopped) return
            skip(s)
            return
        }
        advance()
        if (kind == NEWLINE) {
            val real = tokStart < ctx.virtualNewline
            val e = tokEnd
            advance()
            addStatement(s, e, StatementKind.HEADER, real)
        } else {
            // A statement on the header's line, or the end.
            addStatement(s, prevEnd, StatementKind.HEADER, kind != EOF)
        }
    }

    /** `title`, `accTitle` or `accDescr`, then a line break or the end. */
    private fun textStatement() {
        val s = tokStart
        val k = kind
        val value = when (k) {
            TITLE -> t.titleValue(tokStart, tokEnd)
            ACC_TITLE -> t.accTitleValue(tokStart, tokEnd)
            else -> t.accDescrValue(tokStart, tokEnd)
        }
        advance()
        val what = when (k) {
            TITLE -> "the title"
            ACC_TITLE -> "the accessibility title"
            else -> "the accessibility description"
        }
        if (!lineEnd(s, if (k == TITLE) StatementKind.TITLE else StatementKind.ACCESSIBILITY, what)) return
        // Langium keeps the last value; populateCommonDb sets only a non-empty one.
        val v = if (value.isEmpty()) null else value
        when (k) {
            TITLE -> title = v
            ACC_TITLE -> accTitle = v
            else -> accDescr = v
        }
    }

    /** `group id(icon)[title] in parent`. */
    private fun group() {
        val s = tokStart
        advance()
        val id = expectId("after 'group'", s) ?: return
        var icon: String? = null
        if (kind == ICON) {
            icon = iconValue()
            advance()
        }
        var title: String? = null
        if (kind == LABEL) {
            title = labelValue()
            advance()
        }
        val parent = parentOf(s) ?: return
        val e = prevEnd
        if (!lineEnd(s, StatementKind.DECLARATION, "the group")) return
        groupAsts.add(GroupAst(id, icon, title, parent.value, s, e))
    }

    /** `service id(icon)[title] in parent` or `service id "text"[title] in parent`. */
    private fun service() {
        val s = tokStart
        advance()
        val id = expectId("after 'service'", s) ?: return
        var icon: String? = null
        var iconText: String? = null
        if (kind == STRING) {
            iconText = t.stringValue(tokStart, tokEnd)
            advance()
        } else if (kind == ICON) {
            icon = iconValue()
            advance()
        }
        var title: String? = null
        if (kind == LABEL) {
            title = labelValue()
            advance()
        }
        val parent = parentOf(s) ?: return
        val e = prevEnd
        if (!lineEnd(s, StatementKind.DECLARATION, "the service")) return
        serviceAsts.add(NodeAst(id, icon, iconText, title, parent.value, s, e))
    }

    /** `junction id in parent`. */
    private fun junction() {
        val s = tokStart
        advance()
        val id = expectId("after 'junction'", s) ?: return
        val parent = parentOf(s) ?: return
        val e = prevEnd
        if (!lineEnd(s, StatementKind.DECLARATION, "the junction")) return
        junctionAsts.add(NodeAst(id, null, null, null, parent.value, s, e))
    }

    /** An optional `in parent`: its id (a null value for none), or null when the statement failed. */
    private fun parentOf(s: Int): Holder? {
        if (kind != IN) return Holder(null)
        advance()
        val id = expectId("after 'in'", s) ?: return null
        return Holder(id)
    }

    private class Holder(val value: String?)

    /** An edge: `lhs{group}:R <-[title]-> L:rhs{group}`. */
    private fun edge() {
        val s = tokStart
        val lhsId = text.substring(tokStart, tokEnd)
        advance()
        var lhsGroup = false
        if (kind == ARROW_GROUP) {
            lhsGroup = true
            advance()
        }
        if (!expect(COLON, "':' and a side after '$lhsId'", s)) return
        val lhsSide = side() ?: return fail("a side (L, R, T or B) after ':'", s)
        advance()
        var lhsInto = false
        if (kind == ARROW_INTO) {
            lhsInto = true
            advance()
        }
        var title: String? = null
        if (kind == DASHES) {
            advance()
        } else if (kind == DASH) {
            advance()
            if (kind != LABEL) return fail("a label in brackets after '-'", s)
            title = labelValue()
            advance()
            if (!expect(DASH, "'-' after the edge's label", s)) return
        } else {
            return fail("'--' or '-[label]-'", s)
        }
        var rhsInto = false
        if (kind == ARROW_INTO) {
            rhsInto = true
            advance()
        }
        val rhsSide = side() ?: return fail("a side (L, R, T or B)", s)
        advance()
        if (!expect(COLON, "':' after the side", s)) return
        val rhsId = expectId("after ':'", s) ?: return
        var rhsGroup = false
        if (kind == ARROW_GROUP) {
            rhsGroup = true
            advance()
        }
        val e = prevEnd
        if (!lineEnd(s, StatementKind.GRAPH, "the edge")) return
        edgeAsts.add(EdgeAst(lhsId, lhsGroup, lhsSide, lhsInto, title, rhsInto, rhsSide, rhsId, rhsGroup, s, e))
    }

    /** `align row a b c` or `align column a b`. */
    private fun align() {
        val s = tokStart
        advance()
        val row = when (kind) {
            ROW -> true
            COLUMN -> false
            else -> return fail("'row' or 'column' after 'align'", s)
        }
        advance()
        val members = ArrayList<String>()
        while (kind == ID) {
            members.add(text.substring(tokStart, tokEnd))
            advance()
        }
        if (members.size < 2) return fail("an id", s)
        val e = prevEnd
        if (!lineEnd(s, StatementKind.SETTING, "the alignment")) return
        alignAsts.add(AlignAst(row, members, s, e))
    }

    private fun side(): ArchitectureSide? {
        if (kind != DIRECTION) return null
        return when (text[tokStart]) {
            'L' -> ArchitectureSide.LEFT
            'R' -> ArchitectureSide.RIGHT
            'T' -> ArchitectureSide.TOP
            else -> ArchitectureSide.BOTTOM
        }
    }

    private fun expectId(what: String, s: Int): String? {
        if (kind != ID) {
            fail("an id $what", s)
            return null
        }
        val id = text.substring(tokStart, tokEnd)
        advance()
        return id
    }

    private fun expect(k: Int, what: String, s: Int): Boolean {
        if (kind != k) {
            fail(what, s)
            return false
        }
        advance()
        return true
    }

    private fun fail(what: String, s: Int) {
        problem("Expected $what, found ${describe()}")
        skip(s)
    }

    /** ARCH_ICON's value: the parentheses off, trimmed. */
    private fun iconValue(): String = MermaidLexing.jsTrim(text.substring(tokStart + 1, tokEnd - 1))

    /** ARCH_TITLE's value: the brackets off, trimmed; a text in matching quotes loses them and its `\"` and `\'` escapes. */
    private fun labelValue(): String {
        var r = MermaidLexing.jsTrim(text.substring(tokStart + 1, tokEnd - 1))
        if (r.isNotEmpty() && (r[0] == '"' || r[0] == '\'') && r[r.length - 1] == r[0]) {
            r = r.substring(1, if (r.length > 1) r.length - 1 else 1).replace("\\\"", "\"").replace("\\'", "'")
        }
        return MermaidLexing.jsTrim(r)
    }

    /**
     * The line break (or the end) after a statement that began at [s]: its span, as [statementKind].
     * False, with the problem reported and the statement skipped, when something else follows.
     */
    private fun lineEnd(s: Int, statementKind: StatementKind, what: String): Boolean {
        if (kind == NEWLINE) {
            val real = tokStart < ctx.virtualNewline
            val e = tokEnd
            advance()
            addStatement(s, e, statementKind, real)
            return true
        }
        if (kind == EOF) {
            addStatement(s, prevEnd, statementKind, false)
            return true
        }
        problem("Expected a line break after $what, found ${describe()}")
        skip(s)
        return false
    }

    private fun statementMessage(): String = when (kind) {
        HEADER -> "'architecture-beta' only belongs at the start"
        DIRECTION -> "Expected a statement, found ${describe()} (an id may not start with L, R, T or B, which Mermaid reads as a side)"
        else -> "Expected a group, service, junction, edge, alignment, title or accessibility statement, found ${describe()}"
    }

    /** A statement span, held incomplete after a `%%{` or `---` that may still hide what follows. */
    private fun addStatement(s: Int, e: Int, statementKind: StatementKind, complete: Boolean) {
        ctx.addStatement(s, e, statementKind, complete && (t.heldFrom < 0 || e <= t.heldFrom))
    }

    // ---- ArchitectureDB ----

    /**
     * Mermaid's populateDb: every group, then every service, every junction, every edge and every
     * `align` hint, each checked as ArchitectureDB checks it. Null when strict mode rejects one.
     */
    private fun populate(reader: ConfigReader?, section: ArchitectureConfigSection): ArchitectureModel? {
        // What each id is: 'node' or 'group' (Mermaid's registeredIds); lookup only, never iterated.
        val registered = HashMap<String, Boolean>() // true for a group
        val groups = ArrayList<ArchitectureGroup>()
        val nodes = ArrayList<ArchitectureNode>()
        val nodeIndex = HashMap<String, Int>() // lookup only, never iterated
        val groupIds = HashSet<String>() // lookup only, never iterated
        val depth = HashMap<String, Int>() // lookup only, never iterated
        for (g in groupAsts) {
            if (!ctx.charge(1)) return null
            if (ctx.overLimit(groups.size, ctx.limits.maxSubgraphs, DiagnosticCode.TOO_MANY_SUBGRAPHS, "groups", g.s, g.e)) return null
            val parent = checkParent("group", g.id, g.parent, registered, g.s, g.e) ?: return null
            if (parent.value == DUPLICATE) continue
            // Nested groups no deeper than maxSubgraphDepth (Mermaid has no limit).
            val d = (parent.value?.let { depth[it] } ?: 0) + 1
            if (d > ctx.limits.maxSubgraphDepth) {
                ctx.fatal(DiagnosticCode.SUBGRAPHS_TOO_DEEP, "Groups nested more than ${ctx.limits.maxSubgraphDepth} deep", g.s, g.e, ctx.mode == ParseMode.STRICT)
                return null
            }
            depth[g.id] = d
            registered[g.id] = true
            groupIds.add(g.id)
            groups.add(ArchitectureGroup(g.id, g.icon, g.title, parent.value, "cluster:" + g.id, ctx.range(g.s, g.e)))
        }
        for (k in 0 until 2) {
            val asts = if (k == 0) serviceAsts else junctionAsts
            val what = if (k == 0) "service" else "junction"
            for (a in asts) {
                if (!ctx.charge(1)) return null
                if (ctx.overLimit(nodes.size, ctx.limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "services and junctions", a.s, a.e)) return null
                val parent = checkParent(what, a.id, a.parent, registered, a.s, a.e) ?: return null
                if (parent.value == DUPLICATE) continue
                registered[a.id] = false
                nodeIndex[a.id] = nodes.size
                val nodeKind = if (k == 0) ArchitectureNodeKind.SERVICE else ArchitectureNodeKind.JUNCTION
                nodes.add(ArchitectureNode(a.id, nodeKind, a.icon, a.iconText, a.title, parent.value, "node:" + a.id, ctx.range(a.s, a.e)))
            }
        }
        val edges = ArrayList<ArchitectureEdge>()
        val edgeIdCounts = HashMap<String, Int>() // lookup only, never iterated
        for (a in edgeAsts) {
            if (!ctx.charge(1)) return null
            if (ctx.overLimit(edges.size, ctx.limits.maxEdges, DiagnosticCode.TOO_MANY_EDGES, "edges", a.s, a.e)) return null
            if (!edgeOk(a, nodeIndex, groupIds, nodes)) {
                if (ctx.stopped) return null
                continue
            }
            val base = "edge:" + a.lhsId + "-" + a.rhsId
            val count = edgeIdCounts[base] ?: 0
            edgeIdCounts[base] = count + 1
            val id = if (count == 0) base else "$base#$count"
            edges.add(
                ArchitectureEdge(
                    a.lhsId, a.lhsSide, a.lhsInto, a.lhsGroup, a.rhsId, a.rhsSide, a.rhsInto, a.rhsGroup, a.title, id, ctx.range(a.s, a.e),
                ),
            )
        }
        val alignments = ArrayList<ArchitectureAlignment>()
        for (a in alignAsts) {
            if (!ctx.charge(a.members.size.toLong())) return null
            val word = if (a.row) "row" else "column"
            val seen = HashSet<String>() // lookup only, never iterated
            var ok = true
            for (m in a.members) {
                if (registered[m] != false) {
                    ctx.problem(INVALID_ALIGNMENT, "align $word references [$m], which is not a service or junction", a.s, a.e)
                    ok = false
                    break
                }
                if (!seen.add(m)) {
                    ctx.problem(INVALID_ALIGNMENT, "align $word lists [$m] more than once", a.s, a.e)
                    ok = false
                    break
                }
            }
            if (!ok) {
                if (ctx.stopped) return null
                continue
            }
            alignments.add(ArchitectureAlignment(a.row, a.members, ctx.range(a.s, a.e)))
        }
        val fmTitle = reader?.title
        return ArchitectureModel(
            groups, nodes, edges, alignments, title, accTitle, accDescr, if (fmTitle.isNullOrEmpty()) null else fmTitle,
            section.iconSize ?: ArchitectureModel.DEFAULT_ICON_SIZE, section.padding ?: ArchitectureModel.DEFAULT_PADDING,
            section.fontSize ?: ArchitectureModel.DEFAULT_FONT_SIZE, reader?.themeVariables() ?: emptyList(),
        )
    }

    /**
     * ArchitectureDB's checks of an id and its parent, for [what] (`group`, `service`, `junction`): the
     * parent to keep (lenient mode drops a bad one), [DUPLICATE] for an id already used (lenient mode
     * leaves the statement out), or null when strict mode rejects.
     */
    private fun checkParent(what: String, id: String, parent: String?, registered: HashMap<String, Boolean>, s: Int, e: Int): Holder? {
        val used = registered[id]
        if (used != null) {
            ctx.problem(INVALID_ID, "The $what id [$id] is already in use by another " + (if (used) "group" else "node"), s, e)
            return if (ctx.stopped) null else Holder(DUPLICATE)
        }
        if (parent == null) return Holder(null)
        val message = when {
            id == parent -> "The $what [$id] cannot be placed within itself"
            registered[parent] == null ->
                "The $what [$id]'s parent does not exist. Please make sure the parent is created before this $what"
            registered[parent] == false -> "The $what [$id]'s parent is not a group"
            else -> return Holder(parent)
        }
        ctx.problem(INVALID_ID, message, s, e)
        return if (ctx.stopped) null else Holder(null)
    }

    /** ArchitectureDB's addEdge checks: both ends exist and are not groups, and `{group}` crosses a group's border. */
    private fun edgeOk(a: EdgeAst, nodeIndex: HashMap<String, Int>, groupIds: HashSet<String>, nodes: List<ArchitectureNode>): Boolean {
        for (k in 0 until 2) {
            val id = if (k == 0) a.lhsId else a.rhsId
            if (nodeIndex[id] == null && !groupIds.contains(id)) {
                val hand = if (k == 0) "left" else "right"
                ctx.problem(
                    INVALID_EDGE,
                    "The $hand-hand id [$id] does not yet exist. Please create the service/group before declaring an edge to it.",
                    a.s, a.e,
                )
                return false
            }
        }
        for (k in 0 until 2) {
            val id = if (k == 0) a.lhsId else a.rhsId
            if (nodeIndex[id] == null) {
                // Mermaid reads the end's `in` from its node map, where a group is not: a TypeError.
                ctx.problem(
                    INVALID_EDGE,
                    "The ${if (k == 0) "left" else "right"}-hand id [$id] is a group; Mermaid's database fails reading its parent " +
                        "(Cannot read properties of undefined (reading 'in'))",
                    a.s, a.e,
                )
                return false
            }
        }
        val lhsParent = nodes[nodeIndex[a.lhsId] ?: 0].parent
        val rhsParent = nodes[nodeIndex[a.rhsId] ?: 0].parent
        val same = lhsParent != null && rhsParent != null && lhsParent == rhsParent
        if (same && (a.lhsGroup || a.rhsGroup)) {
            val hand = if (a.lhsGroup) "left" else "right"
            val id = if (a.lhsGroup) a.lhsId else a.rhsId
            ctx.problem(
                INVALID_EDGE,
                "The $hand-hand id [$id] is modified to traverse the group boundary, but the edge does not pass through two groups.",
                a.s, a.e,
            )
            return false
        }
        return true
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
     * Lenient mode's skip over a statement that began at [s] and failed at the current token: through
     * the next line break, recorded as skipped. It is incomplete when the input ended first, an
     * unterminated quote or block made it fail, or it is an `accDescr` with only white space after it
     * (which a `{` written later turns into a block): more text may mend it.
     */
    private fun skip(s: Int) {
        if (ctx.stopped) return
        var cutShort = false
        if (MermaidSource.startsWith(text, LangiumTerminals.ACC_DESCR_WORD, s) &&
            MermaidLexing.skipSpaces(text, s + LangiumTerminals.ACC_DESCR_WORD.length) >= ctx.virtualNewline
        ) {
            cutShort = true
        }
        while (kind != NEWLINE && kind != EOF) {
            if (kind == ERROR && errorWhy != LangiumTerminals.PLAIN) cutShort = true
            advance()
        }
        if (kind == NEWLINE) {
            val e = tokEnd
            val real = tokStart < ctx.virtualNewline
            advance()
            addStatement(s, e, StatementKind.SKIPPED, real && !cutShort)
        } else {
            addStatement(s, prevEnd, StatementKind.SKIPPED, false)
        }
    }

    private fun describe(): String = when (kind) {
        NEWLINE -> "a line break"
        EOF -> "the end of the input"
        else -> "'" + ctx.quote(text.substring(tokStart, tokEnd)) + "'"
    }

    // ---- Lexer ----

    /** Reads the next visible token into [kind], [tokStart] and [tokEnd], skipping hidden ones. */
    private fun advance() {
        prevEnd = tokEnd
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

    /** A keyword at [p] unless an ID that starts there is longer (Chevrotain's LONGER_ALT): its end, or -1. */
    private fun keyword(word: String, k: Int, p: Int): Int {
        if (!MermaidSource.startsWith(text, word, p)) return -1
        val e = p + word.length
        val id = t.idEnd(p)
        if (id > e) {
            matched = ID
            return id
        }
        matched = k
        return e
    }

    /**
     * The end of the first rule that matches at [p] (its kind in [matched]), or why none does: the
     * reason of the last matcher tried that gave one (LangiumTerminals' rule).
     */
    private fun match(p: Int): TerminalMatch {
        var failed = TerminalMatch.NO_MATCH
        val c = text[p]
        if (c == ' ' || c == '\t') {
            matched = HIDDEN
            return TerminalMatch(t.whitespaceEnd(p))
        }
        if (c == '\n' || c == '\r') {
            val e = t.newlineEnd(p)
            if (e >= 0) {
                matched = NEWLINE
                return TerminalMatch(e)
            }
        }
        val kw = when (c) {
            'a' -> {
                val e = keyword(HEADER_WORD, HEADER, p)
                if (e >= 0) e else keyword("align", ALIGN, p)
            }
            'j' -> keyword("junction", JUNCTION, p)
            's' -> keyword("service", SERVICE, p)
            'c' -> keyword("column", COLUMN, p)
            'g' -> keyword("group", GROUP, p)
            'r' -> keyword("row", ROW, p)
            'i' -> keyword("in", IN, p)
            else -> -1
        }
        if (kw >= 0) return TerminalMatch(kw)
        if (c == '-') {
            // `--` or `-`, unless the hidden YAML rule (their longer alternative) matches more.
            val y = t.yamlEnd(p)
            val e = if (p + 1 < n && text[p + 1] == '-') p + 2 else p + 1
            if (y > e) {
                matched = HIDDEN
                return TerminalMatch(y)
            }
            matched = if (e == p + 2) DASHES else DASH
            return TerminalMatch(e)
        }
        when (c) {
            ':' -> {
                matched = COLON
                return TerminalMatch(p + 1)
            }
            'L', 'R', 'T', 'B' -> {
                matched = DIRECTION
                return TerminalMatch(p + 1)
            }
            '{' -> if (MermaidSource.startsWith(text, "{group}", p)) {
                matched = ARROW_GROUP
                return TerminalMatch(p + 7)
            }
            '<', '>' -> {
                matched = ARROW_INTO
                return TerminalMatch(p + 1)
            }
        }
        if (c == 'a') {
            val d = t.accDescrEnd(p)
            if (d.matched) {
                matched = ACC_DESCR
                return d
            }
            failed = d
            val e = t.accTitleEnd(p)
            if (e >= 0) {
                matched = ACC_TITLE
                return TerminalMatch(e)
            }
        }
        if (c == 't') {
            val e = t.titleEnd(p)
            if (e >= 0) {
                matched = TITLE
                return TerminalMatch(e)
            }
        }
        if (c == '"' || c == '\'') {
            val e = t.stringEnd(p)
            if (e.matched) {
                matched = STRING
                return e
            }
            failed = e
        }
        if (LangiumTerminals.isWord(c)) {
            matched = ID
            return TerminalMatch(t.idEnd(p))
        }
        if (c == '%') {
            val e = t.commentEnd(p)
            if (e >= 0) {
                matched = HIDDEN
                return TerminalMatch(e)
            }
        }
        if (c == '(') {
            val e = iconEnd(p)
            if (e >= 0) {
                matched = ICON
                return TerminalMatch(e)
            }
        }
        if (c == '[') {
            val e = labelEnd(p)
            if (e >= 0) {
                matched = LABEL
                return TerminalMatch(e)
            }
        }
        return failed
    }

    /** ARCH_ICON, `\([\w-:]+\)`. */
    private fun iconEnd(p: Int): Int {
        var i = p + 1
        while (i < n && (LangiumTerminals.isWord(text[i]) || text[i] == '-' || text[i] == ':')) i++
        return if (i > p + 1 && i < n && text[i] == ')') i + 1 else -1
    }

    /**
     * ARCH_TITLE, `\[(?:"([^"\\]|\\.)*"|'([^'\\]|\\.)*'|[^\[\]\r\n]+)\]`, its alternatives in order. An
     * unclosed quote only makes the first fail: its reason is not ARCH_TITLE's.
     */
    private fun labelEnd(p: Int): Int {
        if (p + 1 < n && (text[p + 1] == '"' || text[p + 1] == '\'')) {
            val q = t.quotedEnd(p + 1)
            if (q.matched && q.end < n && text[q.end] == ']') return q.end + 1
        }
        var i = p + 1
        while (i < n && text[i] != '[' && text[i] != ']' && text[i] != '\r' && text[i] != '\n') i++
        return if (i > p + 1 && i < n && text[i] == ']') i + 1 else -1
    }

    internal companion object {
        /** An id used twice, or a parent that is not a group defined before (ArchitectureDB's addGroup, addService, addJunction). */
        val INVALID_ID: DiagnosticCode get() = DiagnosticCode.family("MF1721")

        /** An edge ArchitectureDB's addEdge throws on: an end it does not have or that is a group, or a `{group}` that crosses no border. */
        val INVALID_EDGE: DiagnosticCode get() = DiagnosticCode.family("MF1722")

        /** An `align` hint ArchitectureDB's addLayoutHint throws on: a member that is not a service or junction, or one named twice. */
        val INVALID_ALIGNMENT: DiagnosticCode get() = DiagnosticCode.family("MF1723")

        private const val DUPLICATE = "\u0000duplicate"

        private const val EOF = 0
        private const val NEWLINE = 1
        private const val HEADER = 2
        private const val JUNCTION = 3
        private const val SERVICE = 4
        private const val COLUMN = 5
        private const val GROUP = 6
        private const val ALIGN = 7
        private const val ROW = 8
        private const val DASHES = 9
        private const val IN = 10
        private const val COLON = 11
        private const val DASH = 12
        private const val DIRECTION = 13
        private const val ARROW_GROUP = 14
        private const val ARROW_INTO = 15
        private const val ACC_DESCR = 16
        private const val ACC_TITLE = 17
        private const val TITLE = 18
        private const val STRING = 19
        private const val ID = 20
        private const val ICON = 21
        private const val LABEL = 22
        private const val ERROR = 23
        private const val HIDDEN = 24

        private const val HEADER_WORD = "architecture-beta"
    }
}

/**
 * The `architecture:` settings Mermaid's renderer reads (`config.schema.yaml`,
 * ArchitectureDiagramConfig): `iconSize` (from 16 to 400 here), `padding` (from 0 to 400) and
 * `fontSize` (from 4 to 100). The layout's own settings (`randomize`, `nodeSeparation`,
 * `idealEdgeLengthMultiplier`, `edgeElasticity`, `numIter`, `seed`) tune Mermaid's force-directed
 * layout, which merfolk does not run; they, `useMaxWidth`, other keys and a value of the wrong kind or
 * out of range are each an `MF2008` information.
 */
internal class ArchitectureConfigSection : ConfigSection() {
    override val key: String get() = "architecture"
    override val directiveConfigKey: String get() = "architecture"

    var iconSize: Double? = null
    var padding: Double? = null
    var fontSize: Double? = null

    override fun clear() {
        iconSize = null
        padding = null
        fontSize = null
    }

    override fun read(map: ConfigValue, clearOnNull: Boolean, reader: ConfigReader) {
        for (i in map.keys.indices) {
            val key = map.keys[i]
            val v = map.values[i]
            if (v.kind == ConfigValue.NULL) {
                if (!clearOnNull) continue
                when (key) {
                    "iconSize" -> iconSize = null
                    "padding" -> padding = null
                    "fontSize" -> fontSize = null
                }
                continue
            }
            val d = if (v.kind == ConfigValue.NUMBER) v.text.toDoubleOrNull() else null
            val ok = when (key) {
                "iconSize" -> (d != null && d >= 16.0 && d <= 400.0).also { if (it) iconSize = d }
                "padding" -> (d != null && d >= 0.0 && d <= 400.0).also { if (it) padding = d }
                "fontSize" -> (d != null && d >= 4.0 && d <= 100.0).also { if (it) fontSize = d }
                else -> false
            }
            if (!ok) reader.ignored("architecture.$key", map.keyStarts[i], map.keyEnds[i])
        }
    }
}
