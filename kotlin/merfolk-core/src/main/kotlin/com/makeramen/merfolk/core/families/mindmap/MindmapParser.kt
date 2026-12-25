package com.makeramen.merfolk.core

// The mindmap parser: internal. Port changes line by line to MindmapParser.swift. Its tokens are
// OutlineLexer's (OutlineLexer.kt).
//
// After Mermaid 12.2.0's mindmap.jison (diagrams/mindmap/parser/) and MindmapDB (mindmapDb.ts), and
// obsidianmd/pele@3a2f075 (1.13.0), src/diagrams/common/outline.ts, which reproduces that grammar's
// lexer and parser by hand. Mermaid: MIT License, Copyright (c) 2014 - 2022 Knut Sveidqvist; Pele:
// MIT License, Copyright (c) 2026 kepano; the full notices are in THIRD_PARTY_NOTICES.md. merfolk's
// changes: merfolk's diagnostics, statement spans, limits and lenient mode.

/**
 * Parses a mindmap as Mermaid's grammar does and applies each statement as MindmapDB's addNode and
 * decorateNode do: a node's parent is the last node before it with a smaller level (the root has
 * level 0, the others their indentation less the root's); a node with none is a second root, which
 * Mermaid rejects; a decoration before any node is a TypeError in Mermaid.
 */
internal class MindmapParser(private val ctx: ParseContext) {
    private val text = ctx.text
    private lateinit var tokens: OutlineTokens

    // The database, as MindmapDB keeps it.
    private val nodes = ArrayList<MindmapNode>()
    private var baseLevel = 0

    // The chain of nodes that can still take children: strictly increasing levels (the "previous
    // smaller" stack, which finds the same parent as Mermaid's backward search).
    private val open = ArrayList<Int>()
    private val idCount = HashMap<String, Int>() // lookup only, never iterated
    private val elementIds = HashSet<String>() // lookup only, never iterated

    fun parse(): ParseResult {
        val section = MindmapConfigSection()
        val reader = ctx.readConfig(section)
        if (ctx.stopped) return ctx.result(null)
        tokens = OutlineLexer(text).tokenize()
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

    /**
     * Where [needle] first starts from [from] until [to], or -1: a scan that stops at [to] (one to the
     * end of the text, for every blank line, was quadratic in its length).
     */
    private fun find(needle: String, from: Int, to: Int): Int {
        var k = from
        while (k < to) {
            if (text.startsWith(needle, k)) return k
            k++
        }
        return -1
    }

    private fun hasComment(i: Int): Boolean = find("%%", start(i), end(i)) >= 0

    private fun hasNewline(i: Int): Boolean = find("\n", start(i), end(i)) >= 0

    private fun describe(i: Int): String = when (type(i)) {
        OutlineTok.NL -> "a line break"
        OutlineTok.SPACELINE -> if (hasComment(i)) "a comment" else "a blank line"
        OutlineTok.EOF, OutlineTok.END -> "the end of the input"
        OutlineTok.SPACELIST -> "white space"
        else -> "'" + ctx.quote(tokenText(i)) + "'"
    }

    /** The stop (or the end) of the line token [i] is on: where lenient mode goes on after a problem. */
    private fun lineEndToken(i: Int): Int {
        var k = i
        while (true) {
            val t = type(k)
            if (t == OutlineTok.END || t == OutlineTok.EOF || t == OutlineTok.NL) return k
            // A SPACELINE with a line break in it; a comment alone runs to the line break that follows.
            if (t == OutlineTok.SPACELINE && hasNewline(k)) return k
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
                // The input ended in a state with no `<<EOF>>` rule: inside brackets, a string or an icon.
                val what = when (tokens.endState) {
                    OutlineLexer.NSTR -> "A quoted text is not closed with '\"'"
                    OutlineLexer.NSTR2 -> "A Markdown text is not closed with '`\"'"
                    OutlineLexer.ICON -> "An icon is not closed with ')'"
                    else -> "A node's text is not closed with a bracket"
                }
                var s = i - 1
                while (s > 0 && type(s) != OutlineTok.NODE_DSTART && type(s) != OutlineTok.NL && type(s) != OutlineTok.SPACELINE) s--
                val from = if (s >= 0 && type(s) == OutlineTok.NODE_DSTART) start(s) else if (s >= 0) end(s) else 0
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
        val nl = find("\n", start(i), end(i))
        return if (nl >= 0) nl + 1 else fallback
    }

    /** Whether the source holds the line break of the stop at token [i] (not the appended one). */
    private fun complete(i: Int): Boolean {
        val t = type(i)
        if (t == OutlineTok.END || t == OutlineTok.EOF) return false
        val nl = find("\n", start(i), end(i))
        return nl >= 0 && nl < ctx.virtualNewline
    }

    // ---- Grammar ----

    /** `spaceLines? MINDMAP NL?`: the index of the first statement token. */
    private fun header(): Int {
        var i = 0
        if (type(0) == OutlineTok.SPACELINE) {
            i++
            while (type(i) == OutlineTok.SPACELINE || type(i) == OutlineTok.NL) i++
        }
        if (type(i) != OutlineTok.MINDMAP) {
            // Mermaid's detector takes `mindmapX`; its lexer does not.
            problem(i, "Expected 'mindmap', found ${describe(i)}")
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
            var shape = MindmapShape.DEFAULT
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
                shape = shapeOf(opener, tokenText(i))
                i++
                if (!isStop(type(i))) {
                    problem(i, "Expected a line break after the node, found ${describe(i)}")
                    return skip(first, i)
                }
            } else {
                if (!isStop(type(i))) {
                    problem(i, "Expected a line break or a bracket after the node, found ${describe(i)}")
                    return skip(first, i)
                }
                descr = id ?: ""
            }
            val nodeEnd = end(i - 1)
            if (!addNode(level, id ?: descr, descr, shape, nodeStart, nodeEnd)) return skipStatement(first, i)
            return finish(first, i, StatementKind.DECLARATION)
        }
        if (t == OutlineTok.ICON || t == OutlineTok.CLASS) {
            val value = tokenText(i)
            i++
            if (!isStop(type(i))) {
                problem(i, "Expected a line break after the decoration, found ${describe(i)}")
                return skip(first, i)
            }
            if (nodes.isEmpty()) {
                val what = if (t == OutlineTok.ICON) "An icon" else "A class"
                ctx.problem(MindmapFamily.DECORATION_WITHOUT_NODE, "$what needs a node before it", start(first), end(i - 1))
                return skipStatement(first, i)
            }
            val last = nodes.size - 1
            val node = nodes[last]
            nodes[last] = if (t == OutlineTok.ICON) node.decorated(value, node.cssClass) else node.decorated(node.icon, value)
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
            // blank line right after `mindmap`. Lenient mode goes on with the next statement.
            if (!isStop(type(i + 1))) {
                val afterHeader = i > 0 && (type(i - 1) == OutlineTok.MINDMAP || type(i - 1) == OutlineTok.NL)
                val what = if (hasComment(i)) "a comment" else "a blank line"
                val where = if (afterHeader) "right after 'mindmap'" else "before ${describe(i + 1)}"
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

    /** MindmapDB.getType: the shape of a node opened with [opener] and closed with [closer]. */
    private fun shapeOf(opener: String, closer: String): MindmapShape = when (opener) {
        "[" -> MindmapShape.RECT
        "(" -> if (closer == ")") MindmapShape.ROUNDED_RECT else MindmapShape.CLOUD
        "((" -> MindmapShape.CIRCLE
        ")" -> MindmapShape.CLOUD
        "))" -> MindmapShape.BANG
        "{{" -> MindmapShape.HEXAGON
        else -> MindmapShape.DEFAULT
    }

    /**
     * MindmapDB.addNode: false (and a problem) when the node has no parent (a second root), or a limit
     * stops the parse.
     */
    private fun addNode(rawLevel: Int, id: String, descr: String, shape: MindmapShape, nodeStart: Int, nodeEnd: Int): Boolean {
        val isRoot = nodes.isEmpty()
        val level = if (isRoot) 0 else rawLevel - baseLevel
        var depth = open.size
        while (depth > 0 && nodes[open[depth - 1]].level >= level) depth--
        val parent = if (depth > 0) open[depth - 1] else -1
        if (!isRoot && parent < 0) {
            ctx.problem(
                MindmapFamily.SECOND_ROOT,
                "A mindmap has one root: '${ctx.quote(LabelText.oneLine(descr))}' is not indented more than the root",
                nodeStart, nodeEnd,
            )
            return false
        }
        if (ctx.overLimit(nodes.size, ctx.limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "nodes", nodeStart, nodeEnd)) return false
        if (!isRoot && ctx.overLimit(nodes.size - 1, ctx.limits.maxEdges, DiagnosticCode.TOO_MANY_EDGES, "edges", nodeStart, nodeEnd)) return false
        if (isRoot) baseLevel = rawLevel
        // `node:<id>`, then `#2`, `#3`, … for a repeat; an id may itself end in `#<n>` (`a#2`), so the
        // counter is raised past element ids earlier nodes have, and each id is unique.
        var seen = (idCount[id] ?: 0) + 1
        var elementId = if (seen == 1) "node:$id" else "node:$id#$seen"
        while (!elementIds.add(elementId)) {
            seen++
            elementId = "node:$id#$seen"
        }
        idCount[id] = seen
        val drawn = MarkdownLabel.parse(MermaidLexing.breakLines(MermaidLexing.jsTrim(descr)), ctx.control)
        val index = nodes.size
        nodes.add(
            MindmapNode(
                index, id, elementId, descr, drawn.text, drawn.spans, shape, level, if (parent < 0) null else parent, null,
                null, null, ctx.range(nodeStart, nodeEnd),
            ),
        )
        while (open.size > depth) open.removeAt(open.size - 1)
        open.add(index)
        return true
    }

    private fun model(reader: ConfigReader?, section: MindmapConfigSection): MindmapModel {
        // MindmapDB.assignSections: the root's children by index mod 11 and their subtrees with them,
        // or each node's depth less one, mod 11.
        val byDepth = section.colorByDepth
        val depth = IntArray(nodes.size)
        val childCount = IntArray(nodes.size)
        val sections = IntArray(nodes.size)
        for (k in nodes.indices) {
            val p = nodes[k].parent ?: continue
            depth[k] = depth[p] + 1
            sections[k] = when {
                byDepth -> (depth[k] - 1) % 11
                p == 0 -> childCount[0] % 11
                else -> sections[p]
            }
            childCount[p]++
        }
        val out = ArrayList<MindmapNode>(nodes.size)
        for (k in nodes.indices) out.add(nodes[k].withSection(if (k == 0) null else sections[k]))
        return MindmapModel(
            out, reader?.title, reader?.themeVariables() ?: emptyList(), section.maxNodeWidth ?: MindmapModel.DEFAULT_MAX_NODE_WIDTH,
            byDepth, reader?.markdownAutoWrap ?: true,
        )
    }
}
