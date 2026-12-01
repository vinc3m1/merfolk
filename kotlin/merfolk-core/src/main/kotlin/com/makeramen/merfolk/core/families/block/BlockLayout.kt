package com.makeramen.merfolk.core

import kotlin.math.floor

// The block diagram's grid layout: internal. Port changes line by line to BlockLayout.swift.
// Arithmetic only (tools/check-float-ops.sh).
//
// Mermaid 12.2.0's diagrams/block/layout.ts (MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist; see
// THIRD_PARTY_NOTICES.md), operation for operation, with stacks in place of its recursion:
// setBlockSizes gives every child of a block the widest child's width per column and the tallest
// child's height, then sizes the block from its grid (`columns`, or one row), stretching its children
// to a wider size the parent gave it; it sizes each child twice (before and after its siblings are
// evened out), so a block nested d deep is sized 2^d times, and a block spanning columns grows a
// little each time, as in Mermaid. layoutBlocks then places each child left to right in its row,
// rows as tall as their tallest block, `padding` apart and around. Sizes start as calculateBlockSize
// measures them (BlockShapes.natural) and are kept on the database's block for each id, as Mermaid's
// getBlock keeps them; the hierarchy's blocks are laid out.
//
// merfolk's changes: `columns 0`, which Mermaid's calculateBlockPosition throws on, is laid out as
// `columns auto`; a width in columns of 0 (which makes Mermaid's widths infinite) counts as 1, and
// widths and column counts above 1,000 as 1,000; the sizing passes are counted against [Control] and
// stop at [MAX_PASSES]. For a phone, a column cap lays every grid out at most that many columns wide,
// each row as tall as its own tallest block (merfolk's adaptation, not Mermaid's arithmetic: with one
// column, Mermaid's rule would make every block as tall as the tallest composite), a block the
// scene drew wider or taller than its cell at least that wide or tall, and a block spanning columns
// spread over them gaps and all, so it keeps its width when it is sized again.

/** Every block's centre and size after layout, by index into [BlockModel.nodes]; [sized] is false for a block with none. */
internal class BlockLaidOut(
    val x: DoubleArray,
    val y: DoubleArray,
    val width: DoubleArray,
    val height: DoubleArray,
    val sized: BooleanArray,
    /** The index of the database's block for each block's id (Mermaid's getBlock), or -1. */
    val mapped: IntArray,
)

internal object BlockLayout {
    /** The widest span and the most columns merfolk lays out. */
    const val MAX_COLUMNS = 1000.0

    /** The most sizing passes merfolk runs before it calls the diagram too large to lay out. */
    const val MAX_PASSES = 250_000L

    /** The blocks of the hierarchy under the root, in Mermaid's order (performOperations: a block, then what is under it). */
    fun preorder(model: BlockModel): IntArray {
        val out = ArrayList<Int>()
        val stack = ArrayList<Int>()
        val root = model.root.children
        for (k in root.indices.reversed()) stack.add(root[k])
        val seen = BooleanArray(model.nodes.size)
        while (stack.isNotEmpty()) {
            val i = stack.removeAt(stack.size - 1)
            if (seen[i]) continue
            seen[i] = true
            out.add(i)
            val c = model.nodes[i].children
            for (k in c.indices.reversed()) stack.add(c[k])
        }
        val result = IntArray(out.size)
        for (k in out.indices) result[k] = out[k]
        return result
    }

    /** For each block, the index of the database's block with its id (Mermaid's getBlock), or -1. */
    fun mapped(model: BlockModel): IntArray {
        val byId = HashMap<String?, Int>() // lookup only, never iterated
        for (i in model.database) byId[model.nodes[i].id] = i
        val out = IntArray(model.nodes.size)
        for (i in model.nodes.indices) out[i] = byId[model.nodes[i].id] ?: -1
        return out
    }

    /**
     * Lays out [model]: [naturalWidth] and [naturalHeight] are each hierarchy block's size from
     * calculateBlockSize (by node index; kept on the database's block for its id), [leastWidth] and
     * [leastHeight] the least width and height each block is laid out at (by node index, the block
     * itself; null for none: the scene's reflow grows a block drawn wider or taller than its cell, its
     * grid's columns as wide as that takes across the columns it fills), [padding] the block padding, [cap] the most
     * columns a grid may have (0 for as written). Null when [control] stops it, or after [MAX_PASSES]
     * passes.
     */
    fun layout(
        model: BlockModel,
        order: IntArray,
        naturalWidth: DoubleArray,
        naturalHeight: DoubleArray,
        leastWidth: DoubleArray?,
        leastHeight: DoubleArray?,
        padding: Double,
        cap: Int,
        control: Control,
    ): BlockLaidOut? {
        val n = model.nodes.size
        val mapped = mapped(model)
        val w = DoubleArray(n)
        val h = DoubleArray(n)
        val x = DoubleArray(n)
        val y = DoubleArray(n)
        val sized = BooleanArray(n)
        // calculateBlockSize: each hierarchy block's size goes on the database's block for its id.
        for (i in order) {
            val m = mapped[i]
            if (m < 0) continue
            sized[m] = true
            w[m] = naturalWidth[i]
            h[m] = naturalHeight[i]
            x[m] = 0.0
            y[m] = 0.0
        }
        val columns = DoubleArray(n)
        val span = DoubleArray(n)
        for (i in 0 until n) {
            val node = model.nodes[i]
            var c = node.columns ?: -1.0
            if (c == 0.0) c = -1.0
            if (c > MAX_COLUMNS) c = MAX_COLUMNS
            var s = node.widthInColumns ?: 1.0
            if (s < 1.0) s = 1.0
            if (s > MAX_COLUMNS) s = MAX_COLUMNS
            if (cap > 0) {
                val limit = cap.toDouble()
                if (c < 0.0 || c > limit) c = limit
                if (s > limit) s = limit
            }
            columns[i] = c
            span[i] = s
        }
        if (!setBlockSizes(model, w, h, x, y, sized, leastWidth, leastHeight, columns, span, padding, cap > 0, control)) return null
        layoutBlocks(model, w, h, x, y, columns, span, padding, cap > 0)
        return BlockLaidOut(x, y, w, h, sized, mapped)
    }

    /** One call of setBlockSizes on the stack. */
    private class Sizing(val block: Int, val siblingWidth: Double, val siblingHeight: Double) {
        var phase = 0
        var next = 0
        var maxWidth = 0.0
        var maxHeight = 0.0

        /** Reflowed: the rows' heights added up, and how many rows. */
        var rowSum = 0.0
        var rowCount = 0

        /** Reflowed: the columns each child fills in its row. */
        var fills = DoubleArray(0)
    }

    private fun setBlockSizes(
        model: BlockModel,
        w: DoubleArray,
        h: DoubleArray,
        x: DoubleArray,
        y: DoubleArray,
        sized: BooleanArray,
        leastWidth: DoubleArray?,
        leastHeight: DoubleArray?,
        columns: DoubleArray,
        span: DoubleArray,
        p: Double,
        compact: Boolean,
        control: Control,
    ): Boolean {
        val stack = ArrayList<Sizing>()
        stack.add(Sizing(0, 0.0, 0.0))
        var passes = 0L
        while (stack.isNotEmpty()) {
            val f = stack[stack.size - 1]
            val b = f.block
            val children = model.nodes[b].children
            when (f.phase) {
                0 -> {
                    passes++
                    if (passes > MAX_PASSES || !control.charge(1)) return false
                    // `if (!block?.size?.width)`: no size, or a width of 0 (or NaN).
                    if (!sized[b] || !(w[b] != 0.0 && w[b] == w[b])) {
                        // Reflowed, a block its parent sized keeps the height its row was counted with: an empty group
                        // in columns of no width, taking its siblings' height after its parent's rows were added up,
                        // would sit below its parent (merfolk's).
                        if (!compact || !sized[b]) h[b] = f.siblingHeight
                        sized[b] = true
                        w[b] = f.siblingWidth
                        x[b] = 0.0
                        y[b] = 0.0
                    }
                    // merfolk's reflow: a block drawn taller than its cell is laid out at least that tall.
                    if (leastHeight != null && h[b] < leastHeight[b]) h[b] = leastHeight[b]
                    if (children.isEmpty()) {
                        stack.removeAt(stack.size - 1)
                        continue
                    }
                    f.phase = 1
                    f.next = 0
                }
                1 -> {
                    if (f.next < children.size) {
                        stack.add(Sizing(children[f.next++], 0.0, 0.0))
                        continue
                    }
                    // Reflowed, the columns each child fills in its row: its span, cut at the end of the row.
                    val fills = DoubleArray(children.size)
                    if (compact) {
                        var colPos = 0.0
                        for (k in children.indices) {
                            fills[k] = filled(span[children[k]], columns[b], colPos)
                            colPos += fills[k]
                        }
                    }
                    // getMaxChildSize: spaces left out, each width over its span.
                    var maxWidth = 0.0
                    var maxHeight = 0.0
                    for (k in children.indices) {
                        val c = children[k]
                        if (model.nodes[c].type == BlockType.SPACE) continue
                        val width = if (sized[c]) w[c] else 0.0
                        val height = if (sized[c]) h[c] else 0.0
                        var normalized = width / span[c]
                        if (compact) {
                            // Reflowed, a composite's width is its grid's, which cannot wrap: it is spread over the columns it
                            // fills, so a composite cut at the end of its row still holds its grid (merfolk's); a block over its
                            // span, as in Mermaid, its label wrapping where its row cuts the span short. Across the n columns it
                            // fills a block has the n − 1 gaps between them too, so its width less those is spread, as the block
                            // is sized below: sized again (Mermaid sizes each block twice), a block spanning columns keeps its
                            // width, where Mermaid's arithmetic grows it by the gaps after its parent's columns are set; and a
                            // span its row cuts short is not charged for gaps it does not reach.
                            val across = if (model.nodes[c].children.isNotEmpty()) fills[k] else span[c]
                            normalized = (width - p * (fills[k] - 1.0)) / across
                            // merfolk's reflow: a block drawn wider than its cell is that wide across the columns it fills.
                            if (leastWidth != null) {
                                val need = (leastWidth[c] - p * (fills[k] - 1.0)) / fills[k]
                                if (need > normalized) normalized = need
                            }
                        }
                        if (normalized > maxWidth) maxWidth = normalized
                        if (height > maxHeight) maxHeight = height
                    }
                    // Reflowed for a phone, each row as tall as its own tallest block (Mermaid: all as the tallest).
                    val rowOfChild = DoubleArray(children.size)
                    val rowMax = HashMap<Double, Double>() // lookup only, never iterated
                    val rows = ArrayList<Double>()
                    if (compact) {
                        var colPos = 0.0
                        for (k in children.indices) {
                            val c = children[k]
                            val r = rowOf(columns[b], colPos)
                            rowOfChild[k] = r
                            if (rowMax[r] == null) {
                                rowMax[r] = 0.0
                                rows.add(r)
                            }
                            val height = if (sized[c]) h[c] else 0.0
                            if (model.nodes[c].type != BlockType.SPACE && height > (rowMax[r] ?: 0.0)) rowMax[r] = height
                            colPos += fills[k]
                        }
                        // A row of spaces alone takes no room: spaces are not drawn.
                        var sum = 0.0
                        var count = 0
                        for (r in rows) {
                            val m = rowMax[r] ?: 0.0
                            if (m > 0.0) {
                                sum += m
                                count++
                            }
                        }
                        f.rowSum = sum
                        f.rowCount = count
                    }
                    for (k in children.indices) {
                        val c = children[k]
                        if (!sized[c]) continue
                        // Reflowed, a block is as wide as the columns it fills, so it stays in its grid (Mermaid: as its
                        // span, wider than the grid or its row where the span is cut).
                        val across = if (compact) fills[k] else span[c]
                        w[c] = maxWidth * across + p * (across - 1.0)
                        h[c] = if (compact) rowMax[rowOfChild[k]] ?: 0.0 else maxHeight
                        x[c] = 0.0
                        y[c] = 0.0
                    }
                    f.maxWidth = maxWidth
                    f.maxHeight = maxHeight
                    f.fills = fills
                    f.phase = 2
                    f.next = 0
                }
                2 -> {
                    if (f.next < children.size) {
                        stack.add(Sizing(children[f.next++], f.maxWidth, f.maxHeight))
                        continue
                    }
                    val cols = columns[b]
                    var numItems = 0.0
                    for (c in children) numItems += span[c]
                    var xSize = children.size.toDouble()
                    if (cols > 0.0 && cols < numItems) xSize = cols
                    if (compact) {
                        // Reflowed, the grid is as many columns wide as its blocks fill (Mermaid: as it has blocks,
                        // when they fit on one row, so a block spanning columns is wider than its grid).
                        var used = 0.0
                        for (fill in f.fills) used += fill
                        xSize = if (cols > 0.0 && cols < used) cols else used
                    }
                    val ySize = ceilOf(numItems / xSize)
                    var width = xSize * (f.maxWidth + p) + p
                    var height = if (compact) f.rowSum + f.rowCount * p + p else ySize * (f.maxHeight + p) + p
                    if (width < f.siblingWidth) {
                        width = f.siblingWidth
                        if (!compact) height = f.siblingHeight
                        val childWidth = (f.siblingWidth - xSize * p - p) / xSize
                        val childHeight = (f.siblingHeight - ySize * p - p) / ySize
                        for (k in children.indices) {
                            val c = children[k]
                            if (!sized[c]) continue
                            // Reflowed, each block as wide as the columns it fills.
                            w[c] = if (compact) childWidth * f.fills[k] + p * (f.fills[k] - 1.0) else childWidth
                            if (!compact) h[c] = childHeight
                            x[c] = 0.0
                            y[c] = 0.0
                        }
                    }
                    val own = if (sized[b] && w[b] == w[b]) w[b] else 0.0
                    if (width < own) {
                        width = own
                        val num = if (compact) xSize else if (cols > 0.0) minOf(children.size.toDouble(), cols) else children.size.toDouble()
                        if (num > 0.0) {
                            val childWidth = (width - num * p - p) / num
                            for (k in children.indices) {
                                val c = children[k]
                                if (sized[c]) w[c] = if (compact) childWidth * f.fills[k] + p * (f.fills[k] - 1.0) else childWidth
                            }
                        }
                    }
                    // merfolk's reflow: a group drawn taller than its grid (a label taller than what it holds) is laid out
                    // at least that tall, as a block is, so its row grows to it once.
                    if (compact && leastHeight != null && height < leastHeight[b]) height = leastHeight[b]
                    sized[b] = true
                    w[b] = width
                    h[b] = height
                    x[b] = 0.0
                    y[b] = 0.0
                    stack.removeAt(stack.size - 1)
                }
            }
        }
        return true
    }

    private fun ceilOf(v: Double): Double = -floor(-v)

    /** layoutBlocks: each block's children placed in its grid, the root's first, then each block's in turn. */
    private fun layoutBlocks(
        model: BlockModel,
        w: DoubleArray,
        h: DoubleArray,
        x: DoubleArray,
        y: DoubleArray,
        columns: DoubleArray,
        span: DoubleArray,
        p: Double,
        compact: Boolean,
    ) {
        val queue = ArrayList<Int>()
        queue.add(0)
        var q = 0
        while (q < queue.size) {
            val b = queue[q++]
            val children = model.nodes[b].children
            if (children.isEmpty()) continue
            val cols = columns[b]
            // Each row as tall as its tallest block, the rows' tops `padding` apart.
            val rowHeight = HashMap<Double, Double>() // lookup only, never iterated
            val rows = ArrayList<Double>()
            var colPos = 0.0
            for (c in children) {
                val py = rowOf(cols, colPos)
                val current = rowHeight[py]
                // A row is in the map only once a block taller than 0 is in it, as in Mermaid. Reflowed, a space
                // is not one: a row of spaces alone takes no room, as setBlockSizes sized the grid.
                if ((!compact || model.nodes[c].type != BlockType.SPACE) && h[c] > (current ?: 0.0)) {
                    if (current == null) rows.add(py)
                    rowHeight[py] = h[c]
                }
                colPos += filled(span[c], cols, colPos)
            }
            rows.sort()
            val rowOffset = HashMap<Double, Double>() // lookup only, never iterated
            var offset = 0.0
            for (r in rows) {
                rowOffset[r] = offset
                offset += (rowHeight[r] ?: 0.0) + p
            }
            var columnPos = 0.0
            var startingX = rowStart(x[b], w[b], p)
            var rowPos = 0.0
            for (c in children) {
                val py = rowOf(cols, columnPos)
                if (py != rowPos) {
                    rowPos = py
                    startingX = rowStart(x[b], w[b], p)
                }
                val halfWidth = w[c] / 2.0
                x[c] = startingX + p + halfWidth
                startingX = x[c] + halfWidth
                val rowYOffset = rowOffset[py] ?: 0.0
                val rh = rowHeight[py] ?: h[c]
                y[c] = y[b] - h[b] / 2.0 + rowYOffset + rh / 2.0 + p
                queue.add(c)
                columnPos += filled(span[c], cols, columnPos)
            }
        }
    }

    /** `block?.size?.x ? block.size.x + (-block.size.width / 2 || 0) : -padding`. */
    private fun rowStart(x: Double, width: Double, p: Double): Double {
        if (x == 0.0 || x != x) return -p
        val half = -width / 2.0
        return x + (if (half == 0.0 || half != half) 0.0 else half)
    }

    /** calculateBlockPosition's row: one row for auto columns, one block a row for 1, else the integer division. */
    private fun rowOf(columns: Double, position: Double): Double {
        if (columns < 0.0) return 0.0
        if (columns == 1.0) return position
        return floor(position / columns)
    }

    /** The columns a block fills: its span, cut at the end of its row when there are columns. */
    private fun filled(span: Double, columns: Double, position: Double): Double {
        if (columns > 0.0) {
            val room = columns - position % columns
            if (room < span) return room
        }
        return span
    }
}
