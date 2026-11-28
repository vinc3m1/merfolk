package com.makeramen.merfolk.core

// Box arithmetic that the scenes share: the bounds of a set of points and of two boxes, and a box
// moved, for the elements' bounds and hit areas. Internal. Port changes line by line to
// BoxMath.swift. Comparisons and arithmetic only (tools/check-float-ops.sh).
//
// The bounds compare with `<` and `>`, keeping the first value on a tie or a NaN, as the scenes that
// share them always have; the scenes that take min and max instead (their results differ for NaN
// and signed zeros) keep their own.

internal object BoxMath {
    /** The smallest box around [points], from the first point on; an empty box at 0, 0 for none. */
    fun boundsOf(points: List<Point>): Box {
        if (points.isEmpty()) return Box(0.0, 0.0, 0.0, 0.0)
        var minX = points[0].x
        var minY = points[0].y
        var maxX = points[0].x
        var maxY = points[0].y
        for (p in points) {
            if (p.x < minX) minX = p.x
            if (p.y < minY) minY = p.y
            if (p.x > maxX) maxX = p.x
            if (p.y > maxY) maxY = p.y
        }
        return Box(minX, minY, maxX - minX, maxY - minY)
    }

    /** [b] moved by [dx], [dy]. */
    fun moved(b: Box, dx: Double, dy: Double): Box = Box(b.x + dx, b.y + dy, b.width, b.height)

    /** The smallest box around [a] and [b]. */
    fun union(a: Box, b: Box): Box {
        val x0 = if (a.x < b.x) a.x else b.x
        val y0 = if (a.y < b.y) a.y else b.y
        val x1 = if (a.x + a.width > b.x + b.width) a.x + a.width else b.x + b.width
        val y1 = if (a.y + a.height > b.y + b.height) a.y + a.height else b.y + b.height
        return Box(x0, y0, x1 - x0, y1 - y0)
    }
}
