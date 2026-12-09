package com.makeramen.merfolk.core

// The treemap's layout: d3-hierarchy's hierarchy (its sum and sort) and treemap (squarified tiles,
// paddings, rounding), as Mermaid 12.2.0's treemap renderer calls them. Internal. Port changes line by
// line to TreemapLayout.swift. Arithmetic only (tools/check-float-ops.sh), in d3's order, so both
// cores compute V8's numbers to the bit.
//
// Ported from d3/d3-hierarchy@3.1.3 (src/hierarchy/index.js, sum.js, sort.js, eachBefore.js,
// eachAfter.js, iterator.js, leaves.js; src/treemap/index.js, squarify.js, dice.js, slice.js,
// round.js; ISC License, Copyright 2010-2021 Mike Bostock); see THIRD_PARTY_NOTICES.md.

/**
 * d3's treemap of [model] in a [width] × [height] box: node 0 is Mermaid's root (`{name: '', children:
 * outer nodes}`), node k + 1 the model's node k. Each node's [x0], [y0], [x1], [y1] (rounded, as
 * `round(true)` leaves them), [value] (its sum), [depth] and [children] (sorted by value, largest
 * first, ties in source order), with the paddings Mermaid gives a node with children: [padding]
 * between tiles, 35 above (its 25-point header and 10) and 10 on the other sides.
 */
internal class TreemapLayout(model: TreemapModel, private val width: Double, private val height: Double, private val padding: Double) {
    val count: Int = model.nodes.size + 1
    val x0 = DoubleArray(count)
    val y0 = DoubleArray(count)
    val x1 = DoubleArray(count)
    val y1 = DoubleArray(count)
    val value = DoubleArray(count)
    val depth = IntArray(count)
    val parent = IntArray(count)

    /** Each node's children, sorted; null for a node d3 counts as a leaf (no children, or an empty list). */
    val children: Array<IntArray?> = arrayOfNulls(count)

    init {
        parent[0] = -1
        children[0] = if (model.roots.isEmpty()) null else IntArray(model.roots.size) { model.roots[it] + 1 }
        for (k in model.nodes.indices) {
            val node = model.nodes[k]
            parent[k + 1] = if (node.parent < 0) 0 else node.parent + 1
            depth[k + 1] = node.depth + 1
            children[k + 1] = if (node.children.isEmpty()) null else IntArray(node.children.size) { node.children[it] + 1 }
        }
        // sum: after every child, `+value(data) || 0` plus the children's sums, the last child first.
        for (i in postOrder()) {
            val own = model.nodes.getOrNull(i - 1)?.value ?: 0.0
            var sum = if (own.isNaN()) 0.0 else own
            val c = children[i]
            if (c != null) {
                var k = c.size - 1
                while (k >= 0) {
                    sum += value[c[k]]
                    k--
                }
            }
            value[i] = sum
        }
        // sort: before its children, each child list by value, largest first, stable.
        for (i in preOrder()) {
            val c = children[i] ?: continue
            StableSort.sort(c, 0, c.size) { a, b -> Js.order(value[b] - value[a]) }
        }
        layout()
    }

    /** d3's eachAfter order: each node after its children. */
    private fun postOrder(): IntArray {
        val out = IntArray(count)
        val next = IntArray(count)
        var n = 0
        val stack = IntArray(count)
        var top = 0
        stack[top++] = 0
        while (top > 0) {
            val node = stack[--top]
            next[n++] = node
            val c = children[node] ?: continue
            for (k in c.indices) stack[top++] = c[k]
        }
        for (k in 0 until n) out[k] = next[n - 1 - k]
        return out
    }

    /** d3's eachBefore order: each node before its children, in their (current) order. */
    fun preOrder(): IntArray {
        val out = IntArray(count)
        var n = 0
        val stack = IntArray(count)
        var top = 0
        stack[top++] = 0
        while (top > 0) {
            val node = stack[--top]
            out[n++] = node
            val c = children[node] ?: continue
            var k = c.size - 1
            while (k >= 0) {
                stack[top++] = c[k]
                k--
            }
        }
        return out
    }

    /** d3's descendants(): breadth first, each level in child order (Mermaid's order of sections). */
    fun breadthFirst(): IntArray {
        val out = IntArray(count)
        var n = 0
        out[n++] = 0
        var head = 0
        while (head < n) {
            val c = children[out[head++]] ?: continue
            for (k in c.indices) out[n++] = c[k]
        }
        return out
    }

    /** d3's leaves(): the nodes without children, in eachBefore order. */
    fun leaves(): IntArray {
        val order = preOrder()
        var n = 0
        for (i in order) if (children[i] == null) n++
        val out = IntArray(n)
        n = 0
        for (i in order) if (children[i] == null) out[n++] = i
        return out
    }

    /** Whether d3 counts [i] as having children (Mermaid's section rectangles). */
    fun hasChildren(i: Int): Boolean = children[i] != null

    private fun layout() {
        x0[0] = 0.0
        y0[0] = 0.0
        x1[0] = width
        y1[0] = height
        val paddingStack = DoubleArray(count + 1)
        val half = padding / 2.0
        for (node in preOrder()) {
            val p = paddingStack[depth[node]]
            var a0 = x0[node] + p
            var b0 = y0[node] + p
            var a1 = x1[node] - p
            var b1 = y1[node] - p
            if (a1 < a0) {
                a0 = (a0 + a1) / 2.0
                a1 = a0
            }
            if (b1 < b0) {
                b0 = (b0 + b1) / 2.0
                b1 = b0
            }
            x0[node] = a0
            y0[node] = b0
            x1[node] = a1
            y1[node] = b1
            val c = children[node] ?: continue
            paddingStack[depth[node] + 1] = half
            a0 += SIDE - half
            b0 += TOP - half
            a1 -= SIDE - half
            b1 -= SIDE - half
            if (a1 < a0) {
                a0 = (a0 + a1) / 2.0
                a1 = a0
            }
            if (b1 < b0) {
                b0 = (b0 + b1) / 2.0
                b1 = b0
            }
            squarify(node, c, a0, b0, a1, b1)
        }
        for (i in 0 until count) {
            x0[i] = Js.round(x0[i])
            y0[i] = Js.round(y0[i])
            x1[i] = Js.round(x1[i])
            y1[i] = Js.round(y1[i])
        }
    }

    /** d3's squarifyRatio with the golden ratio: rows of children whose aspect ratios stay near 1. */
    private fun squarify(node: Int, nodes: IntArray, ax0: Double, ay0: Double, ax1: Double, ay1: Double) {
        var x0r = ax0
        var y0r = ay0
        val x1r = ax1
        val y1r = ay1
        val n = nodes.size
        var i0 = 0
        var i1 = 0
        var total = value[node]
        while (i0 < n) {
            val dx = x1r - x0r
            val dy = y1r - y0r
            // The next node that is not empty.
            var sumValue: Double
            do {
                sumValue = value[nodes[i1++]]
            } while ((sumValue == 0.0 || sumValue.isNaN()) && i1 < n)
            var minValue = sumValue
            var maxValue = sumValue
            val alpha = Js.max(dy / dx, dx / dy) / (total * PHI)
            var beta = sumValue * sumValue * alpha
            var minRatio = Js.max(maxValue / beta, beta / minValue)
            // Keep adding nodes while the aspect ratio holds or improves.
            while (i1 < n) {
                val nodeValue = value[nodes[i1]]
                sumValue += nodeValue
                if (nodeValue < minValue) minValue = nodeValue
                if (nodeValue > maxValue) maxValue = nodeValue
                beta = sumValue * sumValue * alpha
                val newRatio = Js.max(maxValue / beta, beta / minValue)
                if (newRatio > minRatio) {
                    sumValue -= nodeValue
                    break
                }
                minRatio = newRatio
                i1++
            }
            // Position the row: across the width (dice) when the box is taller than wide, else down it.
            val shares = total != 0.0 && !total.isNaN()
            if (dx < dy) {
                val rowY0 = y0r
                if (shares) y0r += dy * sumValue / total
                dice(nodes, i0, i1, sumValue, x0r, rowY0, x1r, if (shares) y0r else y1r)
            } else {
                val rowX0 = x0r
                if (shares) x0r += dx * sumValue / total
                slice(nodes, i0, i1, sumValue, rowX0, y0r, if (shares) x0r else x1r, y1r)
            }
            total -= sumValue
            i0 = i1
        }
    }

    /** d3's treemapDice: the row's nodes side by side across [ax0] to [ax1], each as wide as its share. */
    private fun dice(nodes: IntArray, from: Int, to: Int, rowValue: Double, ax0: Double, ay0: Double, ax1: Double, ay1: Double) {
        var x = ax0
        val k = if (rowValue == 0.0 || rowValue.isNaN()) rowValue else (ax1 - ax0) / rowValue
        for (i in from until to) {
            val node = nodes[i]
            y0[node] = ay0
            y1[node] = ay1
            x0[node] = x
            x += value[node] * k
            x1[node] = x
        }
    }

    /** d3's treemapSlice: the row's nodes stacked from [ay0] to [ay1], each as tall as its share. */
    private fun slice(nodes: IntArray, from: Int, to: Int, rowValue: Double, ax0: Double, ay0: Double, ax1: Double, ay1: Double) {
        var y = ay0
        val k = if (rowValue == 0.0 || rowValue.isNaN()) rowValue else (ay1 - ay0) / rowValue
        for (i in from until to) {
            val node = nodes[i]
            x0[node] = ax0
            x1[node] = ax1
            y0[node] = y
            y += value[node] * k
            y1[node] = y
        }
    }

    internal companion object {
        /** d3's default squarify ratio, the golden ratio. */
        val PHI: Double = (1.0 + kotlin.math.sqrt(5.0)) / 2.0

        /** Mermaid's padding above a node with children: its 25-point header and 10. */
        const val TOP = 35.0

        /** Mermaid's padding on a node with children's other three sides. */
        const val SIDE = 10.0
    }
}
