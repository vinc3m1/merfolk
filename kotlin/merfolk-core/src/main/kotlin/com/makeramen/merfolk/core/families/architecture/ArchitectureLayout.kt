package com.makeramen.merfolk.core

import kotlin.math.ceil
import kotlin.math.sqrt

// The architecture diagram's grid placement: internal. Port changes line by line to
// ArchitectureLayout.swift. Integers only.
//
// Mermaid 12.2.0 hands each edge's sides to cytoscape-fcose, a force-directed layout, as relative
// placement and alignment constraints, and its result depends on the solver's random numbers (seeded
// since 12.2.0, but still not reproducible outside a browser with the same floating point). merfolk lays
// the diagram out deterministically instead, by porting Pele's grid placement (obsidianmd/pele@3a2f075,
// src/diagrams/architecture/layout.ts, MIT; see THIRD_PARTY_NOTICES.md), which applies the side
// constraints directly: every service and junction takes a cell, an edge `a:R -- L:b` puts b in the
// cell to the right of a, an `align row` or `align column` hint puts its members side by side or one
// under another, and a group is a solid rectangle of cells, so a group never encloses a node that is
// not in it. Each container (every group, innermost first, then the diagram) is laid out on its own,
// and a finished group is placed in its parent as one block. Parts no edge joins go side by side,
// wrapping into rows that keep the whole roughly square.

internal class ArchitectureGrid(
    /** Each node's cell, in [ArchitectureModel.nodes] order. */
    val col: IntArray,
    val row: IntArray,
    /** Each group's cell rectangle and parent group (-1 for none); a group with nothing in it takes one cell. */
    val groupCol: IntArray,
    val groupRow: IntArray,
    val groupCols: IntArray,
    val groupRows: IntArray,
    val groupParent: IntArray,
    val groupEmpty: BooleanArray,
    /** Each node's group, or -1. */
    val nodeParent: IntArray,
)

internal object ArchitectureLayout {
    private val DX = intArrayOf(-1, 1, 0, 0)
    private val DY = intArrayOf(0, 0, -1, 1)

    /** Blocks up to this many cells are found through the cell map; larger ones are compared one by one. */
    private const val SMALL = 64
    private const val OFFSET = 1L shl 25
    private const val SPAN = 1L shl 26

    fun sideIndex(side: ArchitectureSide): Int = when (side) {
        ArchitectureSide.LEFT -> 0
        ArchitectureSide.RIGHT -> 1
        ArchitectureSide.TOP -> 2
        ArchitectureSide.BOTTOM -> 3
    }

    /**
     * The grid for [model]'s nodes and groups. With [transposed], every side is turned across the
     * diagonal (left and top, right and bottom swap), which lays a row out as a column.
     */
    fun place(model: ArchitectureModel, transposed: Boolean, control: Control): ArchitectureGrid? {
        val nCount = model.nodes.size
        val gCount = model.groups.size
        val root = gCount
        val nodeIndex = HashMap<String, Int>() // lookup only, never iterated
        val groupIndex = HashMap<String, Int>() // lookup only, never iterated
        // Items are nodes (0 until N) then groups (N until N + G). Containers are groups (0 until G) then the root.
        val parent = IntArray(nCount + gCount) { root }
        val depth = IntArray(gCount + 1)
        val kids = ArrayList<ArrayList<Int>>(gCount + 1)
        for (c in 0..gCount) kids.add(ArrayList())
        for (g in 0 until gCount) {
            val group = model.groups[g]
            groupIndex[group.id] = g
            val p = group.parent?.let { groupIndex[it] }
            if (p != null && p != g) {
                parent[nCount + g] = p
                depth[g] = depth[p] + 1
            } else {
                depth[g] = 1
            }
        }
        for (i in 0 until nCount) {
            val node = model.nodes[i]
            nodeIndex[node.id] = i
            val p = node.parent?.let { groupIndex[it] }
            if (p != null) parent[i] = p
            kids[parent[i]].add(i)
        }
        for (g in 0 until gCount) kids[parent[nCount + g]].add(nCount + g)

        // A link asks for one node to sit beside another. It belongs to the innermost container that
        // holds both ends, and there it relates the two children of that container the ends are in.
        val linkA = ArrayList<Int>()
        val linkB = ArrayList<Int>()
        val sideA = ArrayList<Int>()
        val sideB = ArrayList<Int>()
        val itemA = ArrayList<Int>()
        val itemB = ArrayList<Int>()
        val hintLinks = arrayOfNulls<ArrayList<Int>>(nCount + gCount)
        val edgeLinks = arrayOfNulls<ArrayList<Int>>(nCount + gCount)
        fun addLink(a: Int, b: Int, sa: Int, sb: Int, lists: Array<ArrayList<Int>?>) {
            if (a == b) return
            var ia = a
            var ib = b
            var ca = parent[a]
            var cb = parent[b]
            while (ca != cb) {
                if (depth[ca] >= depth[cb]) {
                    ia = nCount + ca
                    ca = parent[ia]
                } else {
                    ib = nCount + cb
                    cb = parent[ib]
                }
            }
            val k = linkA.size
            linkA.add(a)
            linkB.add(b)
            sideA.add(sa)
            sideB.add(sb)
            itemA.add(ia)
            itemB.add(ib)
            (lists[ia] ?: ArrayList<Int>().also { lists[ia] = it }).add(k)
            (lists[ib] ?: ArrayList<Int>().also { lists[ib] = it }).add(k)
        }
        for (hint in model.alignments) {
            val row = hint.row != transposed
            for (i in 1 until hint.members.size) {
                val a = nodeIndex[hint.members[i - 1]]
                val b = nodeIndex[hint.members[i]]
                if (a != null && b != null) addLink(a, b, if (row) 1 else 3, if (row) 0 else 2, hintLinks)
            }
        }
        // An edge between two like sides says least about where its ends go, so those come last.
        for (likeSides in booleanArrayOf(false, true)) {
            for (edge in model.edges) {
                if ((edge.lhsSide == edge.rhsSide) != likeSides) continue
                val a = nodeIndex[edge.lhsId]
                val b = nodeIndex[edge.rhsId]
                if (a != null && b != null) addLink(a, b, turn(sideIndex(edge.lhsSide), transposed), turn(sideIndex(edge.rhsSide), transposed), edgeLinks)
            }
        }
        if (!control.charge((linkA.size + nCount + gCount).toLong())) return null

        // Position of each item in its container, and its size in cells.
        val x = IntArray(nCount + gCount)
        val y = IntArray(nCount + gCount)
        val w = IntArray(nCount + gCount) { 1 }
        val h = IntArray(nCount + gCount) { 1 }
        val placed = BooleanArray(nCount + gCount)

        val order = ArrayList<Int>()
        val cells = HashMap<Long, Int>() // lookup only, never iterated
        val large = ArrayList<Int>()
        val reach = HashMap<String, Int>() // lookup only, never iterated
        var first = 0
        var ax = 0
        var ay = 0

        fun anchor(node: Int, item: Int) {
            ax = 0
            ay = 0
            var cur = node
            while (cur != item) {
                ax += x[cur]
                ay += y[cur]
                cur = nCount + parent[cur]
            }
        }

        fun put(item: Int, px: Int, py: Int) {
            x[item] = px
            y[item] = py
            placed[item] = true
            order.add(item)
            if (w[item] * h[item] > SMALL) {
                large.add(item)
                return
            }
            for (cy in py until py + h[item]) {
                for (cx in px until px + w[item]) cells[(cx + OFFSET) * SPAN + cy + OFFSET] = item
            }
        }

        fun overlaps(item: Int, rx: Int, ry: Int, rw: Int, rh: Int): Boolean =
            x[item] < rx + rw && rx < x[item] + w[item] && y[item] < ry + rh && ry < y[item] + h[item]

        // What a block of at most SMALL cells hits: an item on one of its cells, or a large one.
        fun collide(rx: Int, ry: Int, rw: Int, rh: Int): Int {
            for (cy in ry until ry + rh) {
                for (cx in rx until rx + rw) {
                    val hit = cells[(cx + OFFSET) * SPAN + cy + OFFSET]
                    if (hit != null) return hit
                }
            }
            for (item in large) if (overlaps(item, rx, ry, rw, rh)) return item
            return -1
        }

        // How far a block of more than SMALL cells must slide from [from] steps along (sx, sy) to be
        // clear: the first place clear of every item, which is where slide's jumps stop too. The items
        // its path crosses, as spans along the path (growing the way it slides) by where they start,
        // in one pass; a check of every item at every jump was the product of their numbers. Charged
        // one unit an item; once stopped, the layout is not used, so it does not slide.
        fun slideLarge(rx: Int, ry: Int, rw: Int, rh: Int, sx: Int, sy: Int, from: Int): Int {
            if (!control.charge((order.size - first).toLong())) return from
            val alongX = sx != 0
            val forward = if (alongX) sx > 0 else sy > 0
            val start = if (alongX) (if (forward) rx else -(rx + rw)) else (if (forward) ry else -(ry + rh))
            val length = if (alongX) rw else rh
            val spans = LongArray(order.size - first)
            var count = 0
            for (i in first until order.size) {
                val item = order[i]
                val crosses = if (alongX) y[item] < ry + rh && ry < y[item] + h[item] else x[item] < rx + rw && rx < x[item] + w[item]
                if (!crosses) continue
                val s = if (alongX) (if (forward) x[item] else -(x[item] + w[item])) else (if (forward) y[item] else -(y[item] + h[item]))
                val size = if (alongX) w[item] else h[item]
                spans[count++] = (s.toLong() shl 32) or size.toLong()
            }
            spans.sort(0, count)
            var k = from
            for (j in 0 until count) {
                val s = (spans[j] shr 32).toInt()
                if (s >= start + k + length) break
                val e = s + (spans[j] and 0xffffffffL).toInt()
                if (e > start + k) k = e - start
            }
            return k
        }

        // How far a block must slide along (sx, sy) to be clear. Each step jumps past what it hit, and
        // the result is kept, because a later block starting from the same place cannot stop sooner.
        fun slide(rx: Int, ry: Int, rw: Int, rh: Int, sx: Int, sy: Int): Int {
            val key = "$rx,$ry,$rw,$rh,$sx,$sy"
            var k = reach[key] ?: 0
            if (rw * rh > SMALL) {
                k = slideLarge(rx, ry, rw, rh, sx, sy, k)
                reach[key] = k
                return k
            }
            while (true) {
                val hit = collide(rx + k * sx, ry + k * sy, rw, rh)
                if (hit < 0) break
                k = if (sx > 0) x[hit] + w[hit] - rx else if (sx < 0) rx + rw - x[hit] else if (sy > 0) y[hit] + h[hit] - ry else ry + rh - y[hit]
            }
            reach[key] = k
            return k
        }

        fun follow(from: Int, k: Int) {
            val forward = itemA[k] == from
            val to = if (forward) itemB[k] else itemA[k]
            if (placed[to]) return
            val sp = if (forward) sideA[k] else sideB[k]
            val sq = if (forward) sideB[k] else sideA[k]
            anchor(if (forward) linkA[k] else linkB[k], from)
            val pax = ax
            val pay = ay
            anchor(if (forward) linkB[k] else linkA[k], to)
            var dx = DX[sp]
            var dy = DY[sp]
            var shiftX = 0
            var shiftY = 0
            val facing = DX[sp] + DX[sq] == 0 && DY[sp] + DY[sq] == 0
            if (sp == sq) {
                // Like sides: the edge loops around, so the nodes stack across the direction it leaves in.
                dx = if (DX[sp] == 0) 1 else 0
                dy = 1 - dx
            } else if (!facing) {
                // A bend: one step along the side the edge leaves, one step back from the side it enters.
                shiftX = -DX[sq]
                shiftY = -DY[sq]
            }
            var bx: Int
            var by: Int
            if (dx != 0) {
                bx = if (dx > 0) x[from] + w[from] else x[from] - w[to]
                by = y[from] + pay + shiftY - ay
            } else {
                by = if (dy > 0) y[from] + h[from] else y[from] - h[to]
                bx = x[from] + pax + shiftX - ax
            }
            if (facing) {
                // When several placed nodes reach this one through the same pair of sides, line it up
                // with the middle one, not with whichever happened to be visited first.
                val list = edgeLinks[to]
                if (list != null && list.size > 1) {
                    val wanted = ArrayList<Int>()
                    for (j in list) {
                        val toIsB = itemB[j] == to
                        val other = if (toIsB) itemA[j] else itemB[j]
                        if (!placed[other] || (if (toIsB) sideA[j] else sideB[j]) != sp || (if (toIsB) sideB[j] else sideA[j]) != sq) continue
                        anchor(if (toIsB) linkA[j] else linkB[j], other)
                        val at = if (dx != 0) y[other] + ay else x[other] + ax
                        anchor(if (toIsB) linkB[j] else linkA[j], to)
                        wanted.add(at - (if (dx != 0) ay else ax))
                    }
                    if (wanted.size > 1) {
                        wanted.sort()
                        if (dx != 0) by = wanted[(wanted.size - 1) shr 1] else bx = wanted[(wanted.size - 1) shr 1]
                    }
                }
                // Taken: move sideways, to whichever side is nearer, so the edge can still leave straight.
                val px = if (dx == 0) 1 else 0
                val py = 1 - px
                val forth = slide(bx, by, w[to], h[to], px, py)
                val back = if (forth == 0) 0 else slide(bx, by, w[to], h[to], -px, -py)
                val near = if (forth <= back) forth else -back
                bx += px * near
                by += py * near
            } else {
                val far = slide(bx, by, w[to], h[to], dx, dy)
                bx += dx * far
                by += dy * far
            }
            put(to, bx, by)
        }

        fun layout(c: Int) {
            val items = kids[c]
            if (items.isEmpty()) return
            order.clear()
            val starts = ArrayList<Int>()
            for (start in items) {
                if (placed[start]) continue
                first = order.size
                starts.add(first)
                cells.clear()
                large.clear()
                reach.clear()
                put(start, 0, 0)
                // Declared alignments are followed as soon as a node is placed, ahead of any edge.
                var hintAt = first
                var edgeAt = first
                var linkAt = 0
                while (true) {
                    if (hintAt < order.size) {
                        val from = order[hintAt++]
                        val list = hintLinks[from]
                        if (list != null) for (k in list) follow(from, k)
                        continue
                    }
                    if (edgeAt >= order.size) break
                    val list = edgeLinks[order[edgeAt]]
                    if (list == null || linkAt >= list.size) {
                        edgeAt++
                        linkAt = 0
                        continue
                    }
                    follow(order[edgeAt], list[linkAt++])
                }
            }
            starts.add(order.size)

            // Unconnected parts go side by side, wrapping into rows that keep the whole roughly square.
            val count = starts.size - 1
            val minX = IntArray(count)
            val minY = IntArray(count)
            val partW = IntArray(count)
            val partH = IntArray(count)
            var area = 0L
            var widest = 0
            for (p in 0 until count) {
                var x0 = Int.MAX_VALUE
                var y0 = Int.MAX_VALUE
                var x1 = Int.MIN_VALUE
                var y1 = Int.MIN_VALUE
                for (i in starts[p] until starts[p + 1]) {
                    val item = order[i]
                    if (x[item] < x0) x0 = x[item]
                    if (y[item] < y0) y0 = y[item]
                    if (x[item] + w[item] > x1) x1 = x[item] + w[item]
                    if (y[item] + h[item] > y1) y1 = y[item] + h[item]
                }
                minX[p] = x0
                minY[p] = y0
                partW[p] = x1 - x0
                partH[p] = y1 - y0
                area += partW[p].toLong() * partH[p].toLong()
                if (partW[p] > widest) widest = partW[p]
            }
            val root2 = ceil(sqrt(area.toDouble() * 2.0)).toInt()
            val limit = if (widest > root2) widest else root2
            var cx = 0
            var cy = 0
            var shelf = 0
            var width = 0
            for (p in 0 until count) {
                if (cx > 0 && cx + partW[p] > limit) {
                    cy += shelf
                    cx = 0
                    shelf = 0
                }
                for (i in starts[p] until starts[p + 1]) {
                    x[order[i]] += cx - minX[p]
                    y[order[i]] += cy - minY[p]
                }
                cx += partW[p]
                if (partH[p] > shelf) shelf = partH[p]
                if (cx > width) width = cx
            }
            if (c < gCount) {
                w[nCount + c] = width
                h[nCount + c] = cy + shelf
            }
        }
        for (c in gCount - 1 downTo 0) {
            if (!control.charge(kids[c].size.toLong() + 1)) return null
            layout(c)
        }
        if (!control.charge(kids[root].size.toLong() + 1)) return null
        layout(root)

        val groupCol = IntArray(gCount)
        val groupRow = IntArray(gCount)
        val groupParent = IntArray(gCount)
        val groupEmpty = BooleanArray(gCount)
        for (g in 0 until gCount) {
            val p = parent[nCount + g]
            groupParent[g] = if (p == root) -1 else p
            groupCol[g] = x[nCount + g] + (if (p == root) 0 else groupCol[p])
            groupRow[g] = y[nCount + g] + (if (p == root) 0 else groupRow[p])
            if (kids[g].isEmpty()) groupEmpty[g] = true
        }
        val col = IntArray(nCount)
        val row = IntArray(nCount)
        val nodeParent = IntArray(nCount)
        for (i in 0 until nCount) {
            val p = parent[i]
            nodeParent[i] = if (p == root) -1 else p
            col[i] = x[i] + (if (p == root) 0 else groupCol[p])
            row[i] = y[i] + (if (p == root) 0 else groupRow[p])
        }
        val groupCols = IntArray(gCount) { w[nCount + it] }
        val groupRows = IntArray(gCount) { h[nCount + it] }
        return ArchitectureGrid(col, row, groupCol, groupRow, groupCols, groupRows, groupParent, groupEmpty, nodeParent)
    }

    /** A side turned across the diagonal when [transposed]: left and top swap, right and bottom. */
    fun turn(side: Int, transposed: Boolean): Int = if (!transposed) side else when (side) {
        0 -> 2
        1 -> 3
        2 -> 0
        else -> 1
    }
}
