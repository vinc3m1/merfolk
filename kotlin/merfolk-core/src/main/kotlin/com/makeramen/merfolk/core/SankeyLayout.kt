package com.makeramen.merfolk.core

import com.makeramen.merfolk.core.layout.pele.IntCompare
import com.makeramen.merfolk.core.layout.pele.StableSort

// The Sankey layout: d3-sankey 0.12.3's `sankey()` (src/sankey.js and src/align.js, BSD-3-Clause,
// Copyright 2015, Mike Bostock; see THIRD_PARTY_NOTICES.md), as Mermaid 12.2.0's sankey renderer runs
// it: node ids, `nodeWidth`, `nodePadding`, the alignment, the extent [[0, 0], [width, height]], six
// iterations, no node or link sort of its own. Internal. Port changes line by line to
// SankeyLayout.swift. Arithmetic only (tools/check-float-ops.sh), in d3's order of operations, so both
// cores and V8 compute the same doubles:
//
// - 0.99 raised to the power i for the six iterations (d3's alpha) is written out as the doubles V8 gives (1, 0.99, 0.9801,
//   0.970299, 0.96059601, 0.9509900498999999);
// - d3's `min`, `max` and `sum` skip what is not a number, JavaScript's max and min of two numbers give NaN for NaN;
// - every sort is stable and its comparator a consistent order (d3's `a.y0 - b.y0`, then the index
//   where `||` reaches it), so a stable merge sort gives V8's order. Before a column is placed its
//   nodes' `y0` is undefined in d3, so a comparison with it is NaN and falls to the index: here NaN.
//
// merfolk's changes, where d3's arithmetic gives no number and Mermaid draws nothing: a value that is
// not finite is laid out as 0; with one column the column step is 0 (d3 divides by zero); a scale
// (`ky`) that is not finite (every value 0) is 0. Circular links (d3 throws `circular link`) never get
// here: the scene leaves out each link that would close a loop first.
//
// Work: d3 sorts the link lists of a node's neighbours after every move, so the relaxation's cost
// grows with the squares of the degrees, not with the links. Each sort charges [control] the length
// of the list it sorts, plus one, after each node's reordering and each column's; when the charge
// fails, the layout stops where it is and [run] says so.

internal class SankeyLayout(
    /** The number of nodes. */
    private val n: Int,
    /** Each link's source and target node and value, in link order. */
    val linkSource: IntArray,
    val linkTarget: IntArray,
    linkValue: DoubleArray,
    private val alignment: SankeyAlignment,
    /** d3's `nodeWidth` (dx), `nodePadding` (dy) and extent. */
    private val dx: Double,
    private val dy: Double,
    private val x0: Double,
    private val y0: Double,
    private val x1: Double,
    private val y1: Double,
    /** Charged as the relaxation sorts; null charges nothing. */
    private val control: Control? = null,
) {
    private val m = linkSource.size
    private val value = DoubleArray(m) { k -> if (linkValue[k].isNaN() || linkValue[k].isInfinite()) 0.0 else linkValue[k] }

    /** Each node's `sourceLinks` and `targetLinks` (link indices), sorted in place as d3 sorts them. */
    val sourceLinks: Array<IntArray>
    val targetLinks: Array<IntArray>

    val nodeValue = DoubleArray(n)
    val depth = IntArray(n)
    val height = IntArray(n)
    val layer = IntArray(n)
    val nx0 = DoubleArray(n)
    val nx1 = DoubleArray(n)

    /** Undefined (NaN) until a column is placed, as in d3. */
    val ny0 = DoubleArray(n) { Double.NaN }
    val ny1 = DoubleArray(n) { Double.NaN }
    val linkWidth = DoubleArray(m)
    val linkY0 = DoubleArray(m)
    val linkY1 = DoubleArray(m)

    /** The columns, by layer: node indices in d3's order after the last sort. */
    lateinit var columns: Array<IntArray>
        private set

    private var py = dy

    /** Units sorted since the last charge, and whether a charge has failed. */
    private var pending = 0L
    private var stopped = false

    init {
        // computeNodeLinks.
        val outCount = IntArray(n)
        val inCount = IntArray(n)
        for (k in 0 until m) {
            outCount[linkSource[k]]++
            inCount[linkTarget[k]]++
        }
        sourceLinks = Array(n) { IntArray(outCount[it]) }
        targetLinks = Array(n) { IntArray(inCount[it]) }
        val outAt = IntArray(n)
        val inAt = IntArray(n)
        for (k in 0 until m) {
            sourceLinks[linkSource[k]][outAt[linkSource[k]]++] = k
            targetLinks[linkTarget[k]][inAt[linkTarget[k]]++] = k
        }
    }

    /**
     * Runs d3's `sankey()`: values, depths, heights, columns, breadths, link breadths. False when
     * [control] said stop, leaving the layout unfinished.
     */
    fun run(): Boolean {
        computeNodeValues()
        computeNodeDepths()
        computeNodeHeights()
        computeNodeBreadths()
        if (stopped) return false
        computeLinkBreadths()
        return true
    }

    /** Charges the units sorted since the last charge; false once a charge has failed. */
    private fun charge(): Boolean {
        if (stopped) return false
        val c = control ?: return true
        val units = pending
        pending = 0L
        if (!c.charge(units)) stopped = true
        return !stopped
    }

    private fun computeNodeValues() {
        for (i in 0 until n) {
            nodeValue[i] = jsMax(sum(sourceLinks[i]), sum(targetLinks[i]))
        }
    }

    /** d3's `sum` of link values: what is 0 or not a number is skipped. */
    private fun sum(links: IntArray): Double {
        var s = 0.0
        for (k in links) {
            val v = value[k]
            if (v != 0.0 && !v.isNaN()) s += v
        }
        return s
    }

    /**
     * d3's breadth-first rounds give each node the length of the longest run of links that ends at it
     * (its depth) or starts at it (its height). The links form no loop here, so a topological order
     * gives the same numbers in linear time.
     */
    private fun computeNodeDepths() {
        val order = topological()
        for (i in order) {
            for (k in sourceLinks[i]) {
                val t = linkTarget[k]
                if (depth[t] < depth[i] + 1) depth[t] = depth[i] + 1
            }
        }
    }

    private fun computeNodeHeights() {
        val order = topological()
        for (q in order.indices.reversed()) {
            val i = order[q]
            for (k in sourceLinks[i]) {
                val t = linkTarget[k]
                if (height[i] < height[t] + 1) height[i] = height[t] + 1
            }
        }
    }

    /** Kahn's order of the nodes (sources first, ties by index). */
    private fun topological(): IntArray {
        val pending = IntArray(n)
        for (i in 0 until n) pending[i] = targetLinks[i].size
        val order = IntArray(n)
        var count = 0
        for (i in 0 until n) if (pending[i] == 0) order[count++] = i
        var q = 0
        while (q < count) {
            val i = order[q++]
            for (k in sourceLinks[i]) {
                val t = linkTarget[k]
                pending[t]--
                if (pending[t] == 0) order[count++] = t
            }
        }
        return order.copyOf(count)
    }

    private fun align(i: Int, columnsCount: Int): Double = when (alignment) {
        SankeyAlignment.LEFT -> depth[i].toDouble()
        SankeyAlignment.RIGHT -> (columnsCount - 1 - height[i]).toDouble()
        SankeyAlignment.JUSTIFY -> if (sourceLinks[i].isNotEmpty()) depth[i].toDouble() else (columnsCount - 1).toDouble()
        SankeyAlignment.CENTER -> if (targetLinks[i].isNotEmpty()) {
            depth[i].toDouble()
        } else if (sourceLinks[i].isNotEmpty()) {
            var least = Int.MAX_VALUE
            for (k in sourceLinks[i]) if (depth[linkTarget[k]] < least) least = depth[linkTarget[k]]
            (least - 1).toDouble()
        } else {
            0.0
        }
    }

    private fun computeNodeLayers(): Array<IntArray> {
        var deepest = 0
        for (i in 0 until n) if (depth[i] > deepest) deepest = depth[i]
        val x = deepest + 1
        // d3 divides by x - 1, which is 0 for one column: merfolk's step is 0 there.
        val kx = if (x > 1) (x1 - x0 - dx) / (x - 1).toDouble() else 0.0
        val count = IntArray(x)
        for (i in 0 until n) {
            val a = floor(align(i, x))
            var l = if (a < (x - 1).toDouble()) a else (x - 1).toDouble()
            if (l < 0.0) l = 0.0
            layer[i] = l.toInt()
            nx0[i] = x0 + layer[i].toDouble() * kx
            nx1[i] = nx0[i] + dx
            count[layer[i]]++
        }
        val cols = Array(x) { IntArray(count[it]) }
        val at = IntArray(x)
        for (i in 0 until n) cols[layer[i]][at[layer[i]]++] = i
        return cols
    }

    private fun computeNodeBreadths() {
        columns = computeNodeLayers()
        var longest = 0
        for (c in columns) if (c.size > longest) longest = c.size
        py = jsMin(dy, (y1 - y0) / (longest - 1).toDouble())
        initializeNodeBreadths()
        if (!charge()) return
        for (i in 0 until ITERATIONS) {
            if (stopped) return
            val alpha = ALPHA[i]
            val beta = jsMax(1.0 - alpha, (i + 1).toDouble() / ITERATIONS.toDouble())
            relaxRightToLeft(alpha, beta)
            if (stopped) return
            relaxLeftToRight(alpha, beta)
        }
    }

    private fun initializeNodeBreadths() {
        // d3's `min` over the columns, skipping what is not a number; merfolk's 0 where none is finite.
        var ky = Double.NaN
        for (c in columns) {
            var s = 0.0
            for (i in c) {
                val v = nodeValue[i]
                if (v != 0.0 && !v.isNaN()) s += v
            }
            val v = (y1 - y0 - (c.size - 1).toDouble() * py) / s
            if (!v.isNaN() && (ky.isNaN() || ky > v)) ky = v
        }
        if (ky.isNaN() || ky.isInfinite()) ky = 0.0
        for (nodes in columns) {
            var y = y0
            for (i in nodes) {
                ny0[i] = y
                ny1[i] = y + nodeValue[i] * ky
                y = ny1[i] + py
                for (k in sourceLinks[i]) linkWidth[k] = value[k] * ky
            }
            y = (y1 - y + py) / (nodes.size + 1).toDouble()
            for (j in nodes.indices) {
                val i = nodes[j]
                ny0[i] += y * (j + 1).toDouble()
                ny1[i] += y * (j + 1).toDouble()
            }
            reorderLinks(nodes)
            if (!charge()) return
        }
    }

    // Reposition each node based on its incoming (target) links.
    private fun relaxLeftToRight(alpha: Double, beta: Double) {
        for (c in 1 until columns.size) {
            val column = columns[c]
            for (target in column) {
                var y = 0.0
                var w = 0.0
                for (k in targetLinks[target]) {
                    val source = linkSource[k]
                    val v = value[k] * (layer[target] - layer[source]).toDouble()
                    y += targetTop(source, target) * v
                    w += v
                }
                if (!(w > 0.0)) continue
                val d = (y / w - ny0[target]) * alpha
                ny0[target] += d
                ny1[target] += d
                reorderNodeLinks(target)
                if (!charge()) return
            }
            sortByBreadth(column)
            resolveCollisions(column, beta)
            if (!charge()) return
        }
    }

    // Reposition each node based on its outgoing (source) links.
    private fun relaxRightToLeft(alpha: Double, beta: Double) {
        for (c in columns.size - 2 downTo 0) {
            val column = columns[c]
            for (source in column) {
                var y = 0.0
                var w = 0.0
                for (k in sourceLinks[source]) {
                    val target = linkTarget[k]
                    val v = value[k] * (layer[target] - layer[source]).toDouble()
                    y += sourceTop(source, target) * v
                    w += v
                }
                if (!(w > 0.0)) continue
                val d = (y / w - ny0[source]) * alpha
                ny0[source] += d
                ny1[source] += d
                reorderNodeLinks(source)
                if (!charge()) return
            }
            sortByBreadth(column)
            resolveCollisions(column, beta)
            if (!charge()) return
        }
    }

    private fun resolveCollisions(nodes: IntArray, alpha: Double) {
        if (nodes.isEmpty()) return
        val i = nodes.size shr 1
        val subject = nodes[i]
        resolveCollisionsBottomToTop(nodes, ny0[subject] - py, i - 1, alpha)
        resolveCollisionsTopToBottom(nodes, ny1[subject] + py, i + 1, alpha)
        resolveCollisionsBottomToTop(nodes, y1, nodes.size - 1, alpha)
        resolveCollisionsTopToBottom(nodes, y0, 0, alpha)
    }

    // Push any overlapping nodes down.
    private fun resolveCollisionsTopToBottom(nodes: IntArray, from: Double, start: Int, alpha: Double) {
        var y = from
        var i = start
        while (i < nodes.size) {
            val node = nodes[i]
            val d = (y - ny0[node]) * alpha
            if (d > 1e-6) {
                ny0[node] += d
                ny1[node] += d
            }
            y = ny1[node] + py
            i++
        }
    }

    // Push any overlapping nodes up.
    private fun resolveCollisionsBottomToTop(nodes: IntArray, from: Double, start: Int, alpha: Double) {
        var y = from
        var i = start
        while (i >= 0) {
            val node = nodes[i]
            val d = (ny1[node] - y) * alpha
            if (d > 1e-6) {
                ny0[node] -= d
                ny1[node] -= d
            }
            y = ny0[node] - py
            i--
        }
    }

    private fun reorderNodeLinks(i: Int) {
        for (k in targetLinks[i]) sortBy(sourceLinks[linkSource[k]], byTarget)
        for (k in sourceLinks[i]) sortBy(targetLinks[linkTarget[k]], bySource)
    }

    private fun reorderLinks(nodes: IntArray) {
        for (i in nodes) {
            sortBy(sourceLinks[i], byTarget)
            sortBy(targetLinks[i], bySource)
        }
    }

    // Returns the target.y0 that would produce an ideal link from source to target.
    private fun targetTop(source: Int, target: Int): Double {
        var y = ny0[source] - (sourceLinks[source].size - 1).toDouble() * py / 2.0
        for (k in sourceLinks[source]) {
            if (linkTarget[k] == target) break
            y += linkWidth[k] + py
        }
        for (k in targetLinks[target]) {
            if (linkSource[k] == source) break
            y -= linkWidth[k]
        }
        return y
    }

    // Returns the source.y0 that would produce an ideal link from source to target.
    private fun sourceTop(source: Int, target: Int): Double {
        var y = ny0[target] - (targetLinks[target].size - 1).toDouble() * py / 2.0
        for (k in targetLinks[target]) {
            if (linkSource[k] == source) break
            y += linkWidth[k] + py
        }
        for (k in sourceLinks[source]) {
            if (linkTarget[k] == target) break
            y -= linkWidth[k]
        }
        return y
    }

    private fun computeLinkBreadths() {
        for (i in 0 until n) {
            var a = ny0[i]
            var b = a
            for (k in sourceLinks[i]) {
                linkY0[k] = a + linkWidth[k] / 2.0
                a += linkWidth[k]
            }
            for (k in targetLinks[i]) {
                linkY1[k] = b + linkWidth[k] / 2.0
                b += linkWidth[k]
            }
        }
    }

    /** `ascendingTargetBreadth`: the targets' `y0`, then the link index where `||` reaches it (0 or NaN). */
    private val byTarget = IntCompare { a, b -> order(ny0[linkTarget[a]] - ny0[linkTarget[b]], a - b) }

    /** `ascendingSourceBreadth`. */
    private val bySource = IntCompare { a, b -> order(ny0[linkSource[a]] - ny0[linkSource[b]], a - b) }

    /** `ascendingBreadth` on nodes: `a.y0 - b.y0`, NaN counting as equal. */
    private val byBreadth = IntCompare { a, b -> order(ny0[a] - ny0[b], 0) }

    private fun sortBy(list: IntArray, cmp: IntCompare) {
        pending += list.size.toLong() + 1L
        StableSort.sort(list, 0, list.size, cmp)
    }

    private fun sortByBreadth(column: IntArray) {
        pending += column.size.toLong() + 1L
        StableSort.sort(column, 0, column.size, byBreadth)
    }

    internal companion object {
        const val ITERATIONS = 6

        /** 0.99 raised to the power i, for i from 0 to 5, as V8 computes it. */
        private val ALPHA = doubleArrayOf(1.0, 0.99, 0.9801, 0.970299, 0.96059601, 0.9509900498999999)

        /** A comparator's sign for `d || tie`: [tie] when [d] is 0, -0 or NaN. */
        fun order(d: Double, tie: Int): Int = if (d < 0.0) -1 else if (d > 0.0) 1 else tie

        /** JavaScript's max of two numbers: NaN when either is, +0 over -0. */
        fun jsMax(a: Double, b: Double): Double {
            if (a.isNaN() || b.isNaN()) return Double.NaN
            if (a > b) return a
            if (b > a) return b
            return if (a == 0.0 && 1.0 / a < 0.0) b else a
        }

        /** JavaScript's min of two numbers: NaN when either is, -0 over +0. */
        fun jsMin(a: Double, b: Double): Double {
            if (a.isNaN() || b.isNaN()) return Double.NaN
            if (a < b) return a
            if (b < a) return b
            return if (a == 0.0 && 1.0 / a > 0.0) b else a
        }

        private fun floor(v: Double): Double = kotlin.math.floor(v)
    }
}
