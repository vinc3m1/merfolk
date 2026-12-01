package com.makeramen.merfolk.core

// The block diagram parser: internal. Port changes line by line to BlockParser.swift.
//
// After Mermaid 12.2.0's block.jison grammar and blockDB.ts (MIT, Copyright (c) 2014 - 2022 Knut
// Sveidqvist), with obsidianmd/pele@3a2f075's parser and database (src/diagrams/block/parser.ts and
// db.ts, MIT, Copyright (c) 2026 kepano) as a guide. See THIRD_PARTY_NOTICES.md. The grammar is read
// with a loop and a stack of open blocks (no recursion on the input's nesting); each statement makes
// the values Mermaid's grammar actions make, and at the end they go through populateBlockDatabase as
// Mermaid's setHierarchy runs it, with a stack in place of its recursion. merfolk's changes: merfolk's
// diagnostics, statement spans, limits and lenient mode. A statement that ends in a block is complete
// (for streaming) once the next token shows nothing extends it; any other once a real line break or
// the next token after white space follows.
//
// Quirks kept, because Mermaid's database has them:
// - Statements need no separator; a line break is white space.
// - In a chain `a --> b --> c` the grammar builds the second link on the first link's list, so only
//   `c`, a block with no id, and the link from no id to `c` are kept; `a:2 --> b` loses `a`'s width.
// - `block:a --> b` makes a composite with no id (Mermaid spreads a list into it).
// - A block declared again keeps its place: a later type other than `na` and a label replace the
//   first, anything else is dropped (a composite declared again keeps the first one's children).
// - `class a, b c` looks up ` b` (untrimmed), misses, and puts a new block `b` in the database in the
//   old one's place, which the hierarchy still holds; a block named by `class` before it is declared
//   is never drawn.
// - `style x …` for a block the database does not hold yet is Mermaid's TypeError: the source is
//   rejected (`MF1701`).
// - `space:n` puts the space block and n copies `<id>-0` … in the database; the copies are its cells.

internal class BlockParser(private val ctx: ParseContext) {
    private val enc = ClassEntityText(ctx.text)
    private val t = enc.text
    private val lexer = BlockLexer(t)
    private var tok = BlockToken(BlockTok.END_INPUT, 0, 0, "")

    /** The end, in [t], of the last token taken (before the white space its rule took after it). */
    private var lastEnd = 0

    /** Index in [t] of the appended line break, which completes no statement. */
    private val virtualNewline: Int

    /** One value of the grammar's statements, as Mermaid's actions make them (a block, an edge, a setting). */
    private class Item(val kind: Int) {
        var id: String? = null
        var type: BlockType? = null
        var label: String? = null
        var widthInColumns: Double? = null
        var columns: Double? = null
        var spaceCount: Double? = null
        var directions: List<String>? = null
        var classes: ArrayList<String>? = null
        var styles: List<String>? = null
        var colorIndex: Int? = null
        var generated = false
        var range = NO_RANGE

        /** A composite's statements, as the grammar's `document` gives them, before populate. */
        var items: ArrayList<Item>? = null

        /** What populate puts under this block. */
        var children = ArrayList<Item>()

        // An edge's fields.
        var start: String? = null
        var end: String? = null
        var arrowStart = BlockArrow.OPEN
        var arrowEnd = BlockArrow.NONE
        var thick = false
        var dotted = false

        /** A classDef's styles, an apply statement's class or styles. */
        var text = ""

        /** es-toolkit's shallow `clone`, for a space block's copies. */
        fun copyBlock(): Item {
            val c = Item(kind)
            c.id = id
            c.type = type
            c.label = label
            c.widthInColumns = widthInColumns
            c.columns = columns
            c.spaceCount = spaceCount
            c.directions = directions
            c.classes = classes
            c.styles = styles
            c.colorIndex = colorIndex
            c.generated = generated
            c.range = range
            c.children = children
            return c
        }
    }

    /** An open `block` … `end` (its [opener], [anonymous] for `block` alone), or the diagram itself. */
    private class Frame(val opener: Item?, val anonymous: Boolean) {
        val items = ArrayList<Item>()
        var count = 0
    }

    private var generatedCount = 0
    private var edgeCount = 0
    private var composites = 0
    private val seenIds = HashSet<String?>() // lookup only, never iterated
    private var blockCount = 0

    init {
        // Blocks on one line are separated by spaces (`a b`), so any later character may complete
        // one: every parse is held.
        ctx.held = true
        var k = t.length - 1
        while (k >= 0 && t[k] != '\n') k--
        virtualNewline = if (k >= 0) k else t.length
    }

    fun parse(): ParseResult {
        val section = BlockConfigSection()
        val reader = ctx.readConfig(section)
        if (ctx.stopped) return ctx.result(null)
        advance()
        val frames = ArrayList<Frame>()
        frames.add(Frame(null, false))
        if (tok.type == BlockTok.KEY) {
            val s = start(tok)
            val e = end(tok)
            val te = trimmedEnd(tok)
            advance()
            ctx.addStatement(s, e, StatementKind.HEADER, completeAt(te))
        } else {
            problemAt(tok, "Expected 'block-beta' or 'block', found ${describe(tok)}")
            if (ctx.stopped) return ctx.result(null)
            recover(tok.start, tok.start)
        }
        while (!ctx.stopped) {
            if (!ctx.step(start(tok))) break
            val frame = frames[frames.size - 1]
            val type = tok.type
            if (type == BlockTok.EOF || type == BlockTok.END_INPUT) {
                if (type == BlockTok.END_INPUT) {
                    ctx.problem(DiagnosticCode.UNTERMINATED, "The input ends inside a statement", start(tok), start(tok))
                    if (ctx.stopped) break
                }
                while (frames.size > 1) {
                    val open = frames[frames.size - 1].opener ?: break
                    ctx.problemAt(DiagnosticCode.UNTERMINATED, "'block' is not closed with 'end' before the end of the input", open.range)
                    if (ctx.stopped) break
                    close(frames)
                }
                if (ctx.stopped) break
                if (frames[0].count == 0) problemAt(tok, "Expected a block, found the end of the input")
                break
            }
            if (type == BlockTok.END) {
                if (frames.size == 1) {
                    problemAt(tok, "'end' does not close a block")
                    if (ctx.stopped) break
                    recover(tok.start, tok.start)
                    continue
                }
                if (frame.count == 0) {
                    problemAt(tok, "Expected a block before 'end'")
                    if (ctx.stopped) break
                }
                val s = start(tok)
                val e = end(tok)
                val te = trimmedEnd(tok)
                advance()
                ctx.addStatement(s, e, StatementKind.END, completeAt(te))
                close(frames)
                continue
            }
            if (type == BlockTok.ID_BLOCK || type == BlockTok.KEY) {
                val opened = open(frames) ?: break
                frames.add(opened)
                frame.count++
                continue
            }
            val stmtStart = tok.start
            val items = statement(stmtStart)
            if (ctx.stopped) break
            if (items == null) {
                recover(stmtStart, tok.start)
                continue
            }
            frame.items.addAll(items)
            frame.count++
        }
        if (ctx.rejected) return ctx.result(null)
        val root = Item(BLOCK)
        root.id = "root"
        root.type = BlockType.COMPOSITE
        root.columns = -1.0
        root.items = frames[0].items
        val model = populate(root, reader, section) ?: return ctx.result(null)
        return ctx.result(model)
    }

    /**
     * `block:id …` or `block` alone: the frame for its statements, or null when parsing stops (a limit,
     * or a strict-mode problem in the header). In lenient mode a header that does not parse is
     * skipped, and the frame opens anyway, so its `end` still closes something.
     */
    private fun open(frames: ArrayList<Frame>): Frame? {
        val openStart = tok.start
        if (frames.size > ctx.limits.maxSubgraphDepth) {
            ctx.overLimit(ctx.limits.maxSubgraphDepth, ctx.limits.maxSubgraphDepth, DiagnosticCode.SUBGRAPHS_TOO_DEEP, "nested blocks", start(tok), end(tok))
            return null
        }
        if (ctx.overLimit(composites, ctx.limits.maxSubgraphs, DiagnosticCode.TOO_MANY_SUBGRAPHS, "composite blocks", start(tok), end(tok))) return null
        composites++
        val opener: Item
        val anonymous = tok.type == BlockTok.KEY
        if (anonymous) {
            advance()
            if (!countBlock(null, true, openStart)) return null
            opener = Item(BLOCK)
        } else {
            advance()
            val header = if (tok.type == BlockTok.NODE_ID) {
                nodeStatement(openStart)
            } else {
                problemAt(tok, "Expected the composite block's id after 'block:', found ${describe(tok)}")
                null
            }
            if (ctx.stopped) return null
            if (header == null) {
                recover(openStart, tok.start)
                opener = Item(BLOCK)
            } else {
                // `{ ...$2, type: 'composite', children: $3 }`: a link list has no id or label to spread.
                opener = if (header.size == 1) header[0] else Item(BLOCK)
            }
        }
        opener.type = BlockType.COMPOSITE
        opener.range = ctx.range(enc.start(openStart), enc.end(openStart, lastEnd))
        // `block:id` ends in a block, which a link on a later line may still take; `block` alone does not.
        val complete = if (anonymous) completeAt(lastEnd) else settles(tok)
        ctx.addStatement(enc.start(openStart), enc.end(openStart, lastEnd), StatementKind.SUBGRAPH, complete)
        return Frame(opener, anonymous)
    }

    /** Closes the innermost open block: the grammar's `blockStatement`, the composite with its statements. */
    private fun close(frames: ArrayList<Frame>) {
        val inner = frames.removeAt(frames.size - 1)
        val opener = inner.opener ?: return
        // Both forms call generateId (`id-block`'s result is unused); an anonymous block takes its id.
        generatedCount++
        if (inner.anonymous) {
            opener.id = "id-$generatedCount"
            opener.generated = true
            opener.label = ""
        }
        opener.items = inner.items
        frames[frames.size - 1].items.add(opener)
    }

    // ---- Tokens ----

    private fun advance() {
        lastEnd = trimmedEnd(tok)
        tok = lexer.next()
    }

    private fun start(k: BlockToken): Int = enc.start(k.start)

    private fun end(k: BlockToken): Int = enc.end(k.start, trimmedEnd(k))

    /** A token's end without the white space its rule took after it (`end `, a link's spaces, `classDef `). */
    private fun trimmedEnd(k: BlockToken): Int {
        var e = k.end
        while (e > k.start && CharClasses.isJsSpace(t[e - 1])) e--
        return e
    }

    /** Whether a real line break follows [e] (in [t]) before the next token: the statement ending there is complete. */
    private fun completeAfter(e: Int): Boolean {
        var i = e
        while (i < t.length && CharClasses.isJsSpace(t[i])) {
            if (t[i] == '\n' && i < virtualNewline) return true
            i++
        }
        return false
    }

    /**
     * Whether the statement whose last token ends at [e] (in [t]) is complete, [tok] being the token
     * after it, for a statement that does not end in a block: a real line break follows, or the next
     * token, past white space, is in the text (no token after white space extends such a statement).
     */
    private fun completeAt(e: Int): Boolean =
        completeAfter(e) || (tok.start > e && tok.type != BlockTok.ERROR && tok.type != BlockTok.EOF && tok.type != BlockTok.END_INPUT)

    /**
     * Whether [k], the token after a statement that ends in a block, shows the statement is complete:
     * any token but one that would extend the block (a link, a width, a shape or a block arrow) or one
     * that more text may still turn into such a token (a character no rule reads yet, or the end of the
     * text). Line breaks are white space, so a line break alone does not end such a statement (a link
     * may follow on the next line), but the next block on the same line does.
     */
    private fun settles(k: BlockToken): Boolean = when (k.type) {
        BlockTok.LINK, BlockTok.START_LINK, BlockTok.SIZE, BlockTok.NODE_DSTART, BlockTok.BLOCK_ARROW_START,
        BlockTok.ERROR, BlockTok.EOF, BlockTok.END_INPUT,
        -> false
        else -> true
    }

    private fun describe(k: BlockToken): String = when (k.type) {
        BlockTok.EOF, BlockTok.END_INPUT -> "the end of the input"
        BlockTok.ERROR -> "'" + ClassEntityText.decode(t.substring(k.start, minOf(k.start + 1, t.length))) + "'"
        BlockTok.STR -> "the text \"" + ctx.quote(ClassEntityText.decode(k.value)) + "\""
        BlockTok.MD_STR -> "a Markdown text, which block diagrams do not take"
        BlockTok.ACC_TITLE -> "'accTitle', which block diagrams do not take"
        BlockTok.ACC_DESCR -> "'accDescr', which block diagrams do not take"
        BlockTok.ACC_DESCR_MULTILINE_VALUE -> "an accessibility description, which block diagrams do not take"
        else -> {
            val text = MermaidLexing.jsTrim(t.substring(k.start, k.end))
            if (text.isEmpty()) "a line break" else "'" + ctx.quote(ClassEntityText.decode(text)) + "'"
        }
    }

    /** A problem at token [k]: a character no rule reads is `MF1004`, a quoted text the input ends inside `MF1005`, anything else `MF1003`. */
    private fun problemAt(k: BlockToken, message: String) {
        val s = enc.start(k.start)
        when {
            k.type == BlockTok.ERROR -> {
                val stop = if (k.start < t.length) k.start + 1 else k.start
                ctx.problem(DiagnosticCode.UNRECOGNIZED_TEXT, "Unrecognized text ${describe(k)}", s, enc.end(k.start, stop))
            }
            k.type == BlockTok.STR && k.end >= t.length -> {
                ctx.problem(DiagnosticCode.UNTERMINATED, "A quoted text is not closed with '\"'", s, enc.end(k.start, trimmedEnd(k)))
            }
            else -> ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, message, s, enc.end(k.start, trimmedEnd(k)))
        }
    }

    /**
     * Lenient mode's recovery after a problem in the statement from [from] (in [t]) at [at]: the rest
     * of the line of [at] is skipped (a SKIPPED span from [from]) and lexing starts again on the next
     * line, in Mermaid's INITIAL state.
     */
    private fun recover(from: Int, at: Int) {
        var e = if (at < t.length) MermaidLexing.lineEnd(t, at) else t.length
        if (e < from) e = from
        ctx.addStatement(enc.start(from), enc.end(from, e), StatementKind.SKIPPED, false)
        lexer.restart(if (e < t.length) e + 1 else e)
        tok = lexer.next()
        lastEnd = e
    }

    // ---- Statements ----

    private fun statement(stmtStart: Int): List<Item>? {
        when (tok.type) {
            BlockTok.NODE_ID -> {
                val items = nodeStatement(stmtStart) ?: return null
                ctx.addStatement(enc.start(stmtStart), enc.end(stmtStart, lastEnd), StatementKind.GRAPH, settles(tok))
                return items
            }
            BlockTok.COLUMNS -> {
                val item = Item(COLUMNS)
                item.columns = parseInt(tok.value)
                if (item.columns == 0.0) {
                    // calculateBlockPosition throws `Columns must be an integer !== 0.` when Mermaid draws it.
                    ctx.warning(BlockFamily.NOT_DRAWN_BY_MERMAID, "Mermaid cannot draw 'columns 0'; merfolk lays the blocks out as with 'columns auto'", start(tok), end(tok))
                }
                advance()
                span(stmtStart, StatementKind.SETTING)
                return listOf(item)
            }
            BlockTok.SPACE_BLOCK -> {
                val item = Item(BLOCK)
                generatedCount++
                item.id = "id-$generatedCount"
                item.generated = true
                item.type = BlockType.SPACE
                item.label = ""
                val count = parseInt(tok.value)
                item.spaceCount = count
                item.range = ctx.range(start(tok), end(tok))
                if (blockCount.toDouble() + 1.0 + count > ctx.limits.maxNodes.toDouble()) {
                    ctx.fatal(DiagnosticCode.TOO_MANY_NODES, "More than ${ctx.limits.maxNodes} blocks", start(tok), end(tok), ctx.mode == ParseMode.STRICT)
                    return null
                }
                blockCount += 1 + count.toInt()
                advance()
                span(stmtStart, StatementKind.DECLARATION)
                return listOf(item)
            }
            BlockTok.CLASSDEF -> {
                advance()
                if (tok.type != BlockTok.CLASSDEF_ID) {
                    problemAt(tok, "Expected a class name and white space after 'classDef', found ${describe(tok)}")
                    return null
                }
                val item = Item(CLASS_DEF)
                item.id = MermaidLexing.jsTrim(tok.value)
                advance()
                if (tok.type != BlockTok.CLASSDEF_STYLEOPTS) {
                    problemAt(tok, "Expected styles after the class name, found ${describe(tok)}")
                    return null
                }
                item.text = MermaidLexing.jsTrim(tok.value)
                advance()
                item.range = ctx.range(enc.start(stmtStart), enc.end(stmtStart, lastEnd))
                span(stmtStart, StatementKind.STYLE)
                return listOf(item)
            }
            BlockTok.CLASS, BlockTok.STYLE -> {
                val isClass = tok.type == BlockTok.CLASS
                val word = if (isClass) "class" else "style"
                advance()
                if (tok.type != (if (isClass) BlockTok.CLASSENTITY_IDS else BlockTok.STYLE_ENTITY_IDS)) {
                    problemAt(tok, "Expected block ids after '$word', found ${describe(tok)}")
                    return null
                }
                val item = Item(if (isClass) APPLY_CLASS else APPLY_STYLES)
                item.id = MermaidLexing.jsTrim(tok.value)
                advance()
                if (tok.type != (if (isClass) BlockTok.STYLECLASS else BlockTok.STYLE_DEFINITION_DATA)) {
                    problemAt(tok, "Expected ${if (isClass) "a class name" else "styles"} after the ids, found ${describe(tok)}")
                    return null
                }
                item.text = MermaidLexing.jsTrim(tok.value)
                advance()
                item.range = ctx.range(enc.start(stmtStart), enc.end(stmtStart, lastEnd))
                span(stmtStart, StatementKind.STYLE)
                return listOf(item)
            }
            else -> {
                problemAt(tok, "Expected a block, found ${describe(tok)}")
                return null
            }
        }
    }

    private fun span(stmtStart: Int, kind: StatementKind) {
        ctx.addStatement(enc.start(stmtStart), enc.end(stmtStart, lastEnd), kind, completeAt(lastEnd))
    }

    /** One `node`: NODE_ID and an optional shape with its label. */
    private class Node(val id: String, val label: String?, val typeStr: String, val directions: List<String>?, val start: Int, val end: Int)

    /** `node` at a NODE_ID token; null after a problem in its shape. */
    private fun node(): Node? {
        val id = ClassEntityText.decode(tok.value)
        val s = tok.start
        advance()
        if (tok.type == BlockTok.NODE_DSTART) {
            val open = tok.value
            advance()
            if (tok.type != BlockTok.STR) {
                problemAt(tok, "Expected a quoted label after '$open', found ${describe(tok)}")
                return null
            }
            val label = ClassEntityText.decode(tok.value)
            advance()
            if (tok.type != BlockTok.NODE_DEND) {
                problemAt(tok, "Expected a closing bracket right after the label, found ${describe(tok)}")
                return null
            }
            val typeStr = open + tok.value
            advance()
            return Node(id, label, typeStr, null, s, lastEnd)
        }
        if (tok.type == BlockTok.BLOCK_ARROW_START) {
            advance()
            if (tok.type != BlockTok.STR) {
                problemAt(tok, "Expected a quoted label after '<[', found ${describe(tok)}")
                return null
            }
            val label = ClassEntityText.decode(tok.value)
            advance()
            if (tok.type != BlockTok.DIR) {
                problemAt(tok, "Expected ']>(' and a direction (right, left, up, down, x or y), found ${describe(tok)}")
                return null
            }
            val dirs = ArrayList<String>()
            while (tok.type == BlockTok.DIR) {
                dirs.add(tok.value)
                advance()
            }
            if (tok.type != BlockTok.BLOCK_ARROW_END) {
                problemAt(tok, "Expected ')' after the directions, found ${describe(tok)}")
                return null
            }
            advance()
            return Node(id, label, "<[]>", dirs, s, lastEnd)
        }
        return Node(id, null, "", null, s, lastEnd)
    }

    /**
     * `nodeStatement` at a NODE_ID: a node with an optional `:n` width, then links and nodes. The
     * value Mermaid's grammar makes: one block, or a list of block, edge, block. Null after a problem.
     */
    private fun nodeStatement(stmtStart: Int): List<Item>? {
        val first = node() ?: return null
        if (!countBlock(first.id, false, first.start)) return null
        var single: Item? = blockOf(first)
        var triple: List<Item>? = null
        if (tok.type == BlockTok.SIZE) {
            single?.widthInColumns = parseInt(tok.value)
            advance()
        } else {
            single?.widthInColumns = 1.0
        }
        while (tok.type == BlockTok.LINK || tok.type == BlockTok.START_LINK) {
            val linkStart = tok.start
            val edgeType: String
            var label = ""
            if (tok.type == BlockTok.LINK) {
                edgeType = tok.value
                advance()
            } else {
                advance()
                if (tok.type != BlockTok.LINK_LABEL) {
                    problemAt(tok, "Expected a quoted label after the link, found ${describe(tok)}")
                    return null
                }
                advance()
                if (tok.type != BlockTok.STR) {
                    problemAt(tok, "Expected the link's label, found ${describe(tok)}")
                    return null
                }
                label = ClassEntityText.decode(tok.value)
                advance()
                if (tok.type != BlockTok.LINK) {
                    problemAt(tok, "Expected the rest of the link after its label, found ${describe(tok)}")
                    return null
                }
                edgeType = tok.value
                advance()
            }
            if (tok.type != BlockTok.NODE_ID) {
                problemAt(tok, "Expected a block after the link, found ${describe(tok)}")
                return null
            }
            val to = node() ?: return null
            if (!countBlock(to.id, false, to.start)) return null
            if (ctx.overLimit(edgeCount, ctx.limits.maxEdges, DiagnosticCode.TOO_MANY_EDGES, "edges", enc.start(linkStart), enc.end(linkStart, lastEnd))) {
                return null
            }
            edgeCount++
            // `{id: $1.id, label: $1.label, type: $1.type, directions: $1.directions}`: a list has none of them.
            val left = Item(BLOCK)
            val prev = single
            if (prev != null) {
                left.id = prev.id
                left.label = prev.label
                left.type = prev.type
                left.directions = prev.directions
                left.range = prev.range
            } else {
                left.range = ctx.range(enc.start(stmtStart), enc.end(stmtStart, linkStart))
            }
            val right = blockOf(to)
            val edge = Item(EDGE)
            edge.id = idText(left.id) + "-" + idText(right.id)
            edge.start = left.id
            edge.end = right.id
            edge.label = label
            edge.directions = to.directions
            edge.arrowEnd = arrowEnd(edgeType)
            edge.arrowStart = arrowStart(edgeType)
            edge.thick = edgeType.contains("==")
            edge.dotted = edgeType.contains(".-")
            edge.range = ctx.range(enc.start(stmtStart), enc.end(stmtStart, lastEnd))
            triple = listOf(left, edge, right)
            single = null
        }
        return triple ?: listOf(single ?: Item(BLOCK))
    }

    /** JavaScript's `String(id)` for an id that may be undefined. */
    private fun idText(id: String?): String = id ?: "undefined"

    private fun blockOf(n: Node): Item {
        val item = Item(BLOCK)
        item.id = n.id
        item.label = n.label
        item.type = BlockType.ofBrackets(n.typeStr)
        item.directions = n.directions
        item.range = ctx.range(enc.start(n.start), enc.end(n.start, n.end))
        return item
    }

    /** Counts a block for `maxNodes` (each id once; [always] counts it anyway); false after the limit's error. */
    private fun countBlock(id: String?, always: Boolean, at: Int): Boolean {
        if (!always && seenIds.contains(id)) return true
        if (ctx.overLimit(blockCount, ctx.limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "blocks", enc.start(at), enc.end(at, at + 1))) return false
        if (!always) seenIds.add(id)
        blockCount++
        return true
    }

    /** blockDB's edgeStrToEdgeData: the trimmed link's last character. */
    private fun arrowEnd(s: String): BlockArrow {
        val trimmed = MermaidLexing.jsTrim(s)
        if (trimmed.isEmpty()) return BlockArrow.NONE
        return when (trimmed[trimmed.length - 1]) {
            'x' -> BlockArrow.CROSS
            'o' -> BlockArrow.CIRCLE
            '>' -> BlockArrow.POINT
            else -> BlockArrow.NONE
        }
    }

    /** blockDB's edgeStrToEdgeStartData: the trimmed link's first character. */
    private fun arrowStart(s: String): BlockArrow {
        val trimmed = MermaidLexing.jsTrim(s)
        if (trimmed.isEmpty()) return BlockArrow.OPEN
        return when (trimmed[0]) {
            'x' -> BlockArrow.CROSS
            'o' -> BlockArrow.CIRCLE
            '<' -> BlockArrow.POINT
            else -> BlockArrow.OPEN
        }
    }

    /** JavaScript's `parseInt` of digits (or `-1`, `columns auto`'s), as a number. */
    private fun parseInt(digits: String): Double {
        if (digits == "-1") return -1.0
        return digits.toDoubleOrNull() ?: 0.0
    }

    // ---- The database ----

    /** One call of populateBlockDatabase on the stack: its list, where it is, its parent and the children so far. */
    private class Populating(val items: List<Item>, val parent: Item) {
        var index = 0
        val children = ArrayList<Item>()
    }

    /**
     * populateBlockDatabase over the whole document, with a stack in place of Mermaid's recursion, then
     * the model. Null when Mermaid's database throws (a `style` for a block it does not hold), which
     * rejects the source in strict mode; in lenient mode that statement is skipped with a warning.
     */
    private fun populate(root: Item, reader: ConfigReader?, section: BlockConfigSection): BlockModel? {
        val map = LinkedHashMap<String?, Item>()
        map["root"] = root
        val classNames = ArrayList<String>()
        val classStyles = HashMap<String, ArrayList<String>>() // lookup only, never iterated
        val classText = HashMap<String, ArrayList<String>>() // lookup only, never iterated
        val edges = ArrayList<Item>()
        val edgeCounts = HashMap<String, Int>() // lookup only, never iterated
        var nextColor = 0
        val stack = ArrayList<Populating>()
        stack.add(Populating(root.items ?: emptyList(), root))
        while (stack.isNotEmpty()) {
            val f = stack[stack.size - 1]
            if (f.index == f.items.size) {
                f.parent.children = f.children
                stack.removeAt(stack.size - 1)
                continue
            }
            val block = f.items[f.index++]
            when (block.kind) {
                CLASS_DEF -> {
                    val id = block.id ?: ""
                    if (classStyles[id] == null) {
                        classNames.add(id)
                        classStyles[id] = ArrayList()
                        classText[id] = ArrayList()
                    }
                    val styles = classStyles.getValue(id)
                    val text = classText.getValue(id)
                    for (attrib in block.text.split(",")) {
                        val fixed = MermaidLexing.jsTrim(removeFirstSemicolon(attrib))
                        if (attrib.contains("color")) text.add(ClassEntityText.decode(fixed.replaceFirst("fill", "bgFill").replaceFirst("color", "fill")))
                        styles.add(ClassEntityText.decode(fixed))
                    }
                    continue
                }
                APPLY_CLASS -> {
                    // setCssClass looks each id up as split, and adds a block under the trimmed id when that misses.
                    for (id in (block.id ?: "").split(",")) {
                        var found = map[id]
                        if (found == null) {
                            val trimmed = MermaidLexing.jsTrim(id)
                            val made = Item(BLOCK)
                            made.id = trimmed
                            made.type = BlockType.NA
                            made.range = block.range
                            map[trimmed] = made
                            found = made
                        }
                        var list = found.classes
                        if (list == null) {
                            list = ArrayList()
                            found.classes = list
                        }
                        list.add(ClassEntityText.decode(block.text))
                    }
                    continue
                }
                APPLY_STYLES -> {
                    if (block.text.isEmpty()) continue
                    val found = map[block.id]
                    if (found == null) {
                        // addStyle2Node: `foundBlock.styles = …` on undefined is a TypeError.
                        ctx.problemAt(BlockFamily.STYLE_UNKNOWN_BLOCK, "There is no block '${ctx.quote(block.id ?: "")}' to style yet", block.range)
                        if (ctx.rejected) return null
                        continue
                    }
                    found.styles = block.text.split(",").map { ClassEntityText.decode(it) }
                    continue
                }
                COLUMNS -> {
                    f.parent.columns = block.columns ?: -1.0
                    continue
                }
                EDGE -> {
                    val key = block.id ?: ""
                    val count = (edgeCounts[key] ?: 0) + 1
                    edgeCounts[key] = count
                    block.id = "$count-$key"
                    edges.add(block)
                    continue
                }
            }
            if (block.label.isNullOrEmpty()) block.label = if (block.type == BlockType.COMPOSITE) "" else block.id
            val existing = map[block.id]
            if (existing == null) {
                if (block.type == BlockType.COMPOSITE) block.colorIndex = nextColor++
                map[block.id] = block
            } else {
                if (block.type != BlockType.NA) existing.type = block.type
                if (block.label != block.id) existing.label = block.label
            }
            if (block.type == BlockType.SPACE) {
                val w = block.spaceCount ?: 1.0
                var j = 0
                while (j.toDouble() < w) {
                    val copy = block.copyBlock()
                    copy.id = block.id + "-" + j
                    map[copy.id] = copy
                    f.children.add(copy)
                    j++
                }
            } else if (existing == null) {
                f.children.add(block)
            }
            val inner = block.items
            if (inner != null) stack.add(Populating(inner, block))
        }
        val classes = ArrayList<BlockClassDef>(classNames.size)
        for (name in classNames) classes.add(BlockClassDef(name, classStyles.getValue(name), classText.getValue(name)))
        return model(map, edges, classes, reader, section)
    }

    /** `attrib.replace(/([^;]*);/, '$1')`: the first `;` goes. */
    private fun removeFirstSemicolon(s: String): String {
        val k = s.indexOf(';')
        return if (k < 0) s else s.substring(0, k) + s.substring(k + 1)
    }

    private fun model(
        map: LinkedHashMap<String?, Item>,
        edgeItems: List<Item>,
        classes: List<BlockClassDef>,
        reader: ConfigReader?,
        section: BlockConfigSection,
    ): BlockModel {
        // Every object: the database's in its order (the root first), then those only the hierarchy holds.
        val order = ArrayList<Item>()
        val index = java.util.IdentityHashMap<Item, Int>() // lookup only, never iterated
        for (item in map.values) {
            if (index.containsKey(item)) continue
            index[item] = order.size
            order.add(item)
        }
        val database = ArrayList<Int>(order.size)
        for (k in order.indices) database.add(k)
        var k = 0
        while (k < order.size) {
            for (c in order[k].children) {
                if (index.containsKey(c)) continue
                index[c] = order.size
                order.add(c)
            }
            k++
        }
        val nodes = ArrayList<BlockNode>(order.size)
        for (item in order) {
            val children = ArrayList<Int>(item.children.size)
            for (c in item.children) children.add(index[c] ?: 0)
            nodes.add(
                BlockNode(
                    item.id, item.type, item.label, item.widthInColumns, item.columns, item.spaceCount, item.directions,
                    item.classes?.let { ArrayList(it) }, item.styles, item.colorIndex, children, item.generated,
                    "block:" + (item.id ?: ""), item.range,
                ),
            )
        }
        val edges = ArrayList<BlockEdge>(edgeItems.size)
        for (e in edgeItems) {
            val id = e.id ?: ""
            edges.add(BlockEdge(id, e.start, e.end, e.label ?: "", e.arrowStart, e.arrowEnd, e.thick, e.dotted, e.directions, "edge:$id", e.range))
            // A diamond's intersect calls `this.calcIntersect` on graphlib's node, which has none: Mermaid's render throws.
            if (map[e.start]?.type == BlockType.DIAMOND || map[e.end]?.type == BlockType.DIAMOND) {
                ctx.diagnostics.add(
                    Diagnostic(
                        BlockFamily.NOT_DRAWN_BY_MERMAID, Severity.WARNING,
                        "Mermaid cannot draw a link to or from a diamond block; merfolk draws it to the diamond's outline", e.range,
                    ),
                )
            }
        }
        return BlockModel(nodes, database, edges, classes, section.padding, reader?.title, reader?.themeVariables() ?: emptyList())
    }

    private companion object {
        const val BLOCK = 0
        const val EDGE = 1
        const val COLUMNS = 2
        const val CLASS_DEF = 3
        const val APPLY_CLASS = 4
        const val APPLY_STYLES = 5

        /** The range of a block no statement made (the root). */
        val NO_RANGE = SourceRange(0, 0, 1, 1, 1, 1)
    }
}

/**
 * The `block:` settings Mermaid's renderer reads (`config.schema.yaml`, BlockDiagramConfig): `padding`,
 * a number of 0 or more (the gap between blocks and around a composite's grid; Mermaid's default 8).
 * Any other key (`useMaxWidth`: the views fit anyway), and a value of the wrong kind, is an `MF2008`
 * information.
 */
internal class BlockConfigSection : ConfigSection() {
    override val key: String get() = "block"
    override val directiveConfigKey: String get() = "block"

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
                val d = if (v.kind == ConfigValue.NUMBER) v.text.toDoubleOrNull() else null
                if (d == null || d.isNaN() || d.isInfinite() || d < 0.0 || d > MAX_PADDING) {
                    reader.ignored("block.$key", map.keyStarts[i], map.keyEnds[i])
                } else {
                    padding = d
                }
            } else {
                reader.ignored("block.$key", map.keyStarts[i], map.keyEnds[i])
            }
        }
    }

    private companion object {
        /** merfolk draws a padding up to this; a larger one is ignored. */
        const val MAX_PADDING = 1000.0
    }
}
