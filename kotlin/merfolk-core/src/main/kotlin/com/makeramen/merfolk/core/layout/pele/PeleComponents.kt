package com.makeramen.merfolk.core.layout.pele

import kotlin.math.max
import kotlin.math.min

// Ported from obsidianmd/pele@3a2f075 (1.13.0), src/layout/components.ts. Copyright (c) 2026 kepano.
// MIT License; the full notice is in THIRD_PARTY_NOTICES.md.
//
// Internal. Port changes line by line to the Swift twin. Arithmetic, min and max only
// (tools/check-float-ops.sh). The parts are kept in a list in the order their first node comes,
// as upstream's Map iterates them.

private class Part {
    val nodes = ArrayList<CNode>()
    val edges = ArrayList<CEdge>()
    var left = Double.POSITIVE_INFINITY
    var top = Double.POSITIVE_INFINITY
    var right = Double.NEGATIVE_INFINITY
    var bottom = Double.NEGATIVE_INFINITY
}

// Moves disconnected parts into rows without changing the layout inside a part.
internal fun wrapComponents(nodes: List<CNode>, edges: List<CEdge>, width: Double, gap: Double): CompoundResult? {
    val parent = IntArray(nodes.size) { it }
    fun root(start: Int): Int {
        var i = start
        while (parent[i] != i) {
            parent[i] = parent[parent[i]]
            i = parent[i]
        }
        return i
    }
    fun join(a: Int, b: Int) {
        parent[root(a)] = root(b)
    }
    for (i in nodes.indices) if (nodes[i].parent >= 0) join(i, nodes[i].parent)
    for (e in edges) join(e.src, e.dst)

    val partOf = IntArray(nodes.size) { -1 }
    val parts = ArrayList<Part>()
    fun include(p: Part, x: Double, y: Double, w: Double, h: Double) {
        p.left = min(p.left, x - w / 2)
        p.top = min(p.top, y - h / 2)
        p.right = max(p.right, x + w / 2)
        p.bottom = max(p.bottom, y + h / 2)
    }
    for (i in nodes.indices) {
        val id = root(i)
        var k = partOf[id]
        if (k < 0) {
            k = parts.size
            partOf[id] = k
            parts.add(Part())
        }
        val part = parts[k]
        val c = nodes[i]
        part.nodes.add(c)
        include(part, c.x, c.y, c.w, c.h)
    }
    if (parts.size < 2) return null
    for (e in edges) {
        val part = parts[partOf[root(e.src)]]
        part.edges.add(e)
        var i = 0
        while (i < e.route.size) {
            include(part, e.route[i], e.route[i + 1], 0.0, 0.0)
            i += 3
        }
        if (e.labelW > 0) include(part, e.labelX, e.labelY, e.labelW, e.labelH)
    }

    var x = 0.0
    var y = 0.0
    var rowHeight = 0.0
    var right = 0.0
    var from = Double.POSITIVE_INFINITY
    var to = Double.NEGATIVE_INFINITY
    val shifts = DoubleArray(parts.size * 2)
    var s = 0
    for (part in parts) {
        val w = part.right - part.left
        val h = part.bottom - part.top
        if (x > 0 && x + w > width) {
            y += rowHeight + gap
            x = 0.0
            rowHeight = 0.0
        }
        shifts[s++] = x - part.left
        shifts[s++] = y - part.top
        from = min(from, part.left)
        to = max(to, part.right)
        right = max(right, x + w)
        rowHeight = max(rowHeight, h)
        x += w + gap
    }
    if (right >= to - from) return null
    var k = 0
    for (part in parts) {
        shiftLayout(part.nodes, part.edges, shifts[k], shifts[k + 1])
        k += 2
    }
    return CompoundResult(right, y + rowHeight)
}
