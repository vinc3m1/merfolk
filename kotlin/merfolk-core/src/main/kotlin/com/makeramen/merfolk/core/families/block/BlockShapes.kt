package com.makeramen.merfolk.core

import kotlin.math.abs
import kotlin.math.sqrt

// The block diagram's shapes: internal. Port changes line by line to BlockShapes.swift. Arithmetic
// and sqrt only (tools/check-float-ops.sh).
//
// Each block type is drawn by the Mermaid 12.2.0 shape its renderer picks (diagrams/block/
// renderHelpers.ts, getNodeFromBlock), under the neo look, with the block's padding (`block.padding`,
// 8) as the node's: rendering-util/rendering-elements/shapes/squareRect.ts and drawRect.ts (`na`,
// `square`, `round` with corners of 5), composite.ts, question.ts (the diamond), hexagon.ts,
// blockArrow.ts, rectLeftInvArrow.ts, leanRight.ts, leanLeft.ts, trapezoid.ts, invertedTrapezoid.ts,
// circle.ts, doubleCircle.ts, stadium.ts, subroutine.ts and cylinder.ts, with the intersect
// functions of rendering-elements/intersect/ (MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist; see
// THIRD_PARTY_NOTICES.md). A shape is drawn twice in Mermaid: once from its label alone, whose
// bounding box (shape and label) is the block's size for the layout ([natural]), and once at the
// size the layout gave it ([geometry]: most shapes stretch to it, the circles, the diamond and the
// stadium keep their own size). Curves are cubic Béziers; the stadium's caps are true half circles
// where Mermaid samples 50 points (its width for the layout is the sampled one, using
// the cosine of π / 98 as a constant), and every outline is a polygon for hits and edge clipping.

/** How an edge is clipped at a block: Mermaid's intersect for its shape. */
internal class BlockIntersect(
    val kind: Int,
    /** RECT and CYLINDER: the bounding box; POLYGON: the polygon's box, as updateNodeBounds measures it. */
    val width: Double,
    val height: Double,
    /** CIRCLE: the radius; CYLINDER: the ellipse's radii. */
    val rx: Double,
    val ry: Double,
    /** POLYGON: Mermaid's points, placed by their box's top-left corner at the node's. */
    val points: List<Point>,
) {
    companion object {
        const val RECT = 0
        const val POLYGON = 1
        const val CIRCLE = 2
        const val CYLINDER = 3
    }
}

/**
 * A block's drawing relative to its centre: the [parts] in draw order (their paints: the body with
 * shadow, outlines only, a body without shadow), the [outline] for hits, the shape's own bounding box
 * ([minX] … [maxY], what updateNodeBounds measures), where the label's centre is ([labelX],
 * [labelY]) and how edges are clipped ([intersect]).
 */
internal class BlockGeometry(
    val parts: List<ShapePart>,
    val outline: List<Point>,
    val minX: Double,
    val minY: Double,
    val maxX: Double,
    val maxY: Double,
    val labelX: Double,
    val labelY: Double,
    val intersect: BlockIntersect,
)

internal object BlockShapes {
    val BODY = ShapePaint(Tokens.MAIN_BKG, Tokens.NODE_BORDER, true)
    val LINE = ShapePaint(null, Tokens.NODE_BORDER, false)
    val PLAIN = ShapePaint(Tokens.MAIN_BKG, Tokens.NODE_BORDER, false)

    /** The cosine of π / 98: stadium.ts samples its half circles at 50 points, 49 gaps of π / 49, the far end between two of them. */
    const val STADIUM_COS: Double = 0.9994862162006879

    /**
     * The width at which [type]'s label wraps when drawn at the layout's [width] and [height] (0 for
     * none: Mermaid's `node.width || node.wrappingWidth`, with the wrapping width infinite while the
     * block is being sized). The hexagon and the cylinder take room for their sides off first.
     */
    fun wrapWidth(type: BlockType?, width: Double, height: Double): Double {
        if (width == 0.0) return Double.POSITIVE_INFINITY
        return when (type) {
            BlockType.HEXAGON -> {
                val reduced = width - 2.0 * (height / 3.5) - 32.0
                if (reduced > 0.0) reduced else Double.POSITIVE_INFINITY
            }
            BlockType.CYLINDER -> {
                val reduced = width - 24.0
                if (reduced < 8.0) 8.0 else reduced
            }
            else -> width
        }
    }

    /**
     * The width at which [type]'s label wraps in a cell [width] wide of the phone reflow (merfolk's;
     * Mermaid wraps at [wrapWidth]): the cell's width less the shape's sides, so the shape drawn around
     * the label keeps to its cell. Sides that grow with the shape's height (a lean's, a trapezoid's, the
     * notch's, a hexagon's) are taken at the height the shape has from its label [lh] as measured, not
     * at its row's (a label wrapped narrower for a taller row would make the row taller still); sides
     * that grow with the label (a circle's, a diamond's, a stadium's, a block arrow's) at their least.
     * The reflow widens the cell for what is left, as for a word wider than its wrap width. [p] is the
     * block padding. At least 8, as the cylinder's.
     */
    fun fitWidth(type: BlockType?, width: Double, lh: Double, p: Double): Double {
        if (width == 0.0) return Double.POSITIVE_INFINITY
        val reduced = when (type) {
            BlockType.COMPOSITE -> return width
            BlockType.HEXAGON -> width - 2.0 * ((lh + 70.0) / 3.5) - 32.0
            BlockType.CYLINDER -> width - 24.0
            BlockType.LEAN_RIGHT, BlockType.LEAN_LEFT, BlockType.TRAPEZOID -> width - (lh + p) - 2.0 * p
            BlockType.INV_TRAPEZOID -> width - (lh + 2.0 * p) - 4.0 * p
            BlockType.ODD -> width - (lh + 24.0) / 4.0 - 42.0
            BlockType.SUBROUTINE -> width - 44.0
            BlockType.DOUBLE_CIRCLE -> width - 56.0
            BlockType.DIAMOND -> width - 2.0 * p
            BlockType.BLOCK_ARROW -> width - 3.0 * p
            BlockType.STADIUM -> width - 46.0
            else -> width - 32.0
        }
        return if (reduced < 8.0) 8.0 else reduced
    }

    /**
     * Mermaid's size for [type] from its label alone ([lw] × [lh]): the bounding box of the shape and
     * its label, as calculateBlockSize measures it with getBBox. [p] is the block padding.
     */
    fun natural(type: BlockType?, lw: Double, lh: Double, p: Double, directions: List<String>?, span: Double): DoubleArray {
        val g = geometry(type, lw, lh, 0.0, 0.0, p, directions, span, false, false)
        var minX = g.minX
        var minY = g.minY
        var maxX = g.maxX
        var maxY = g.maxY
        if (type == BlockType.STADIUM) {
            // Mermaid's 50-point caps miss the half circles' far ends by h (1 − STADIUM_COS) in all.
            val h = maxY - minY
            val trim = (h - h * STADIUM_COS) / 2.0
            minX += trim
            maxX -= trim
        }
        val l = g.labelX - lw / 2.0
        val t = g.labelY - lh / 2.0
        if (lw > 0.0 || lh > 0.0) {
            if (l < minX) minX = l
            if (t < minY) minY = t
            if (l + lw > maxX) maxX = l + lw
            if (t + lh > maxY) maxY = t + lh
        }
        return doubleArrayOf(maxX - minX, maxY - minY)
    }

    /**
     * [type]'s drawing at the layout's [width] and [height] (0 for none, as Mermaid passes `undefined`
     * for a zero size) when [positioned], or from the label alone. [lw] × [lh] is the label as
     * measured for it, [p] the block padding, [directions] a block arrow's, [span] its width in columns;
     * [reflowed] in a grid the phone reflow laid out, where a shape keeps to its cell (merfolk's).
     */
    fun geometry(
        type: BlockType?,
        lw: Double,
        lh: Double,
        width: Double,
        height: Double,
        p: Double,
        directions: List<String>?,
        span: Double,
        positioned: Boolean,
        reflowed: Boolean,
    ): BlockGeometry {
        return when (type) {
            BlockType.COMPOSITE -> {
                val w = if (positioned) width else lw
                val h = if (positioned) height else lh
                rect(-w / 2.0, -h / 2.0, w, h, 0.0)
            }
            BlockType.ROUND -> rect(-max(lw + 32.0, width) / 2.0, -max(lh + 24.0, height) / 2.0, max(lw + 32.0, width), max(lh + 24.0, height), 5.0)
            BlockType.DIAMOND -> {
                val s = lw + p + (lh + p)
                // question.ts: the points, moved by (−s / 2 + 0.5, s / 2).
                polygon(
                    listOf(Point(s / 2.0, 0.0), Point(s, -s / 2.0), Point(s / 2.0, -s), Point(0.0, -s / 2.0)),
                    -s / 2.0 + 0.5, s / 2.0, 0.0, 0.0,
                )
            }
            BlockType.HEXAGON -> {
                val f = 3.5
                var nw = 0.0
                var nh = 0.0
                if (width != 0.0 || height != 0.0) {
                    val m0 = height / f
                    nw = width - 2.0 * m0 - 32.0
                    nh = height - 70.0
                }
                val h = (if (nh != 0.0) nh else lh) + 70.0
                val m = h / f
                val w = (if (nw != 0.0) nw else lw) + 2.0 * m + 32.0
                polygon(
                    listOf(Point(m, 0.0), Point(w - m, 0.0), Point(w, -h / 2.0), Point(w - m, -h), Point(m, -h), Point(0.0, -h / 2.0)),
                    -w / 2.0, h / 2.0, 0.0, 0.0,
                )
            }
            BlockType.BLOCK_ARROW -> {
                val h = lh + 2.0 * p
                val mid = h / 2.0
                val natural = lw + 2.0 * mid + p
                val spanning = positioned && span > 1.0 && width > natural
                val w = if (spanning) width else natural
                polygon(arrowPoints(directions ?: emptyList(), lh, p, w), -w / 2.0, h / 2.0, 0.0, 0.0)
            }
            BlockType.ODD -> {
                var h = max(lh + 24.0, height)
                // The notch is a quarter of the height across: reflowed, the shape stretches to its row only as
                // far as its cell's width leaves room for, so its width never grows with its row (merfolk's).
                if (reflowed && width != 0.0) h = stretched(lh + 24.0, h, 4.0 * (width - (lw + 42.0)))
                val notchWidth = h / 4.0
                val w = max(lw + 42.0, width - notchWidth)
                val x = -w / 2.0
                val y = -h / 2.0
                val notch = y / 2.0
                polygon(
                    listOf(Point(x + notch, y), Point(x, 0.0), Point(x + notch, -y), Point(-x, -y), Point(-x, y)),
                    -notch / 2.0, 0.0, -notch / 2.0, 0.0,
                )
            }
            BlockType.LEAN_RIGHT, BlockType.LEAN_LEFT, BlockType.TRAPEZOID, BlockType.INV_TRAPEZOID -> {
                val inv = type == BlockType.INV_TRAPEZOID
                var h = max(lh + (if (inv) 2.0 * p else p), height)
                // The slanted sides take half the height across each: as the notch, reflowed.
                if (reflowed && width != 0.0) h = stretched(lh + (if (inv) 2.0 * p else p), h, width - (lw + (if (inv) 4.0 * p else 2.0 * p)))
                val w = max(lw + (if (inv) 4.0 * p else 2.0 * p), width - h)
                val s = (3.0 * h) / 6.0
                val points = when (type) {
                    BlockType.LEAN_RIGHT -> listOf(Point(-s, 0.0), Point(w, 0.0), Point(w + s, -h), Point(0.0, -h))
                    BlockType.LEAN_LEFT -> listOf(Point(0.0, 0.0), Point(w + s, 0.0), Point(w, -h), Point(-s, -h))
                    BlockType.TRAPEZOID -> listOf(Point(-s, 0.0), Point(w + s, 0.0), Point(w, -h), Point(0.0, -h))
                    else -> listOf(Point(0.0, 0.0), Point(w, 0.0), Point(w + s, -h), Point(-s, -h))
                }
                polygon(points, -w / 2.0, h / 2.0, 0.0, 0.0)
            }
            BlockType.CIRCLE -> {
                val r = sqrt(lw * lw + lh * lh) / 2.0 + 16.0
                circles(r, -1.0)
            }
            BlockType.DOUBLE_CIRCLE -> {
                val labelRadius = sqrt(lw * lw + lh * lh) / 2.0
                // Mermaid's inner ring is half the layout's width and 16 more, so its outer ring is 56 wider than
                // its cell; reflowed, it keeps its own size, as the circle does.
                val inner = (if (width != 0.0 && !reflowed) width / 2.0 else labelRadius) + 16.0
                circles(inner + 12.0, inner)
            }
            BlockType.STADIUM -> stadium(lw, lh)
            BlockType.SUBROUTINE -> {
                val totalW = max(lw + 2.0 * 8.0 + 28.0, width)
                val h = max(lh + 12.0, height)
                val w = totalW - 16.0
                val b = ArrayList<ShapePart>()
                b.add(ShapePart.Rect(-totalW / 2.0, -h / 2.0, totalW, h, 0.0, BODY))
                val pen = Pen()
                pen.moveTo(-w / 2.0, -h / 2.0)
                pen.lineTo(-w / 2.0, h / 2.0)
                pen.moveTo(w / 2.0, -h / 2.0)
                pen.lineTo(w / 2.0, h / 2.0)
                b.add(ShapePart.Path(ArrayList(pen.commands), LINE))
                val points = listOf(
                    Point(0.0, 0.0), Point(w, 0.0), Point(w, -h), Point(0.0, -h), Point(0.0, 0.0),
                    Point(-8.0, 0.0), Point(w + 8.0, 0.0), Point(w + 8.0, -h), Point(-8.0, -h), Point(-8.0, 0.0),
                )
                val outline = listOf(Point(-totalW / 2.0, -h / 2.0), Point(totalW / 2.0, -h / 2.0), Point(totalW / 2.0, h / 2.0), Point(-totalW / 2.0, h / 2.0))
                built(b, outline, -totalW / 2.0, -h / 2.0, totalW / 2.0, h / 2.0, 0.0, 0.0, BlockIntersect(BlockIntersect.POLYGON, totalW, h, 0.0, 0.0, points))
            }
            BlockType.CYLINDER -> cylinder(lw, lh, width, height, p, reflowed)
            else -> {
                // drawRect: the label padded 16 across and 12 down (neo), at least the layout's size.
                val w = max(lw + 32.0, width)
                val h = max(lh + 24.0, height)
                rect(-w / 2.0, -h / 2.0, w, h, 0.0)
            }
        }
    }

    private fun max(a: Double, b: Double): Double = if (a > b) a else b

    /** A height [h] stretched to its row, kept to the [room] its cell's width leaves, but at least its [own]. */
    private fun stretched(own: Double, h: Double, room: Double): Double = if (h > room) max(own, room) else h

    private fun rect(x: Double, y: Double, w: Double, h: Double, r: Double): BlockGeometry {
        val b = ArrayList<ShapePart>()
        b.add(ShapePart.Rect(x, y, w, h, r, BODY))
        val outline = listOf(Point(x, y), Point(x + w, y), Point(x + w, y + h), Point(x, y + h))
        return built(b, outline, x, y, x + w, y + h, 0.0, 0.0, BlockIntersect(BlockIntersect.RECT, w, h, 0.0, 0.0, emptyList()))
    }

    /** insertPolygonShape: [points] moved by ([dx], [dy]); the label's centre at ([lx], [ly]). */
    private fun polygon(points: List<Point>, dx: Double, dy: Double, lx: Double, ly: Double): BlockGeometry {
        val moved = ArrayList<Point>(points.size)
        for (q in points) moved.add(Point(q.x + dx, q.y + dy))
        val pen = Pen()
        for (k in moved.indices) {
            if (k == 0) pen.moveTo(moved[k].x, moved[k].y) else pen.lineTo(moved[k].x, moved[k].y)
        }
        pen.close()
        val b = ArrayList<ShapePart>()
        b.add(ShapePart.Path(ArrayList(pen.commands), BODY))
        var minX = 0.0
        var minY = 0.0
        var maxX = 0.0
        var maxY = 0.0
        for (k in moved.indices) {
            val q = moved[k]
            if (k == 0 || q.x < minX) minX = q.x
            if (k == 0 || q.y < minY) minY = q.y
            if (k == 0 || q.x > maxX) maxX = q.x
            if (k == 0 || q.y > maxY) maxY = q.y
        }
        return built(b, moved, minX, minY, maxX, maxY, lx, ly, BlockIntersect(BlockIntersect.POLYGON, maxX - minX, maxY - minY, 0.0, 0.0, points))
    }

    /** One circle of radius [r], or two (doubleCircle.ts) with an [inner] one 12 inside; edges stop at the outer. */
    private fun circles(r: Double, inner: Double): BlockGeometry {
        val b = ArrayList<ShapePart>()
        b.add(ShapePart.Ellipse(0.0, 0.0, r, r, BODY))
        if (inner > 0.0) b.add(ShapePart.Ellipse(0.0, 0.0, inner, inner, PLAIN))
        val pen = Pen()
        NodeShapes.ellipsePath(pen, 0.0, 0.0, r, r)
        return built(b, ArrayList(pen.points), -r, -r, r, r, 0.0, 0.0, BlockIntersect(BlockIntersect.CIRCLE, 2.0 * r, 2.0 * r, r, r, emptyList()))
    }

    /** stadium.ts under neo: the label padded 40 across and 24 down, half circles at the ends. */
    private fun stadium(lw: Double, lh: Double): BlockGeometry {
        val h = lh + 24.0
        val inscribed = h * STADIUM_COS
        var cap = inscribed * inscribed - lh * lh
        cap = sqrt(if (cap > 0.0) cap else 0.0)
        var w = lw + h / 4.0 + 40.0
        val second = 1.5 * h + (h - inscribed)
        if (second > w) w = second
        val third = lw + 40.0 + h - cap
        if (third > w) w = third
        val r = h / 2.0
        val pen = Pen()
        pen.moveTo(-w / 2.0 + r, -h / 2.0)
        pen.lineTo(w / 2.0 - r, -h / 2.0)
        pen.arcTo(r, r, false, true, w / 2.0 - r, h / 2.0)
        pen.lineTo(-w / 2.0 + r, h / 2.0)
        pen.arcTo(r, r, false, true, -w / 2.0 + r, -h / 2.0)
        pen.close()
        val b = ArrayList<ShapePart>()
        b.add(ShapePart.Path(ArrayList(pen.commands), BODY))
        val outline = ArrayList(pen.points)
        return built(b, outline, -w / 2.0, -h / 2.0, w / 2.0, h / 2.0, 0.0, 0.0, BlockIntersect(BlockIntersect.POLYGON, w, h, 0.0, 0.0, outline))
    }

    /**
     * cylinder.ts under neo: 24 more each way, an ellipse of rx = w / 2, ry = rx / (2.5 + w / 50) at each end.
     * Mermaid takes the ends off the layout's height at their depth for the layout's width; [reflowed],
     * at their depth for the width drawn, so a cylinder wider than its cell (a word wider than its wrap
     * width) is drawn as tall as its cell, and the reflow's row grows to a height that holds it.
     */
    private fun cylinder(lw: Double, lh: Double, width: Double, height: Double, p: Double, reflowed: Boolean): BlockGeometry {
        var nw = 0.0
        var nh = 0.0
        if (width != 0.0) {
            nw = width - 24.0
            if (nw < 8.0) nw = 8.0
        }
        if (height != 0.0) {
            val ends = if (reflowed) max(nw, lw) + 24.0 else width
            val rx0 = ends / 2.0
            val ry0 = rx0 / (2.5 + ends / 50.0)
            nh = height - 24.0 - ry0 * 3.0
            if (nh < 8.0) nh = 8.0
        }
        val w = max(nw, lw) + 24.0
        val rx = w / 2.0
        val ry = rx / (2.5 + w / 50.0)
        val h = max(nh, lh) + 24.0 + ry
        val top = -h / 2.0
        val bottom = h / 2.0
        val body = Pen()
        body.moveTo(-rx, top)
        body.arcTo(rx, ry, false, true, rx, top)
        body.lineTo(rx, bottom)
        body.arcTo(rx, ry, false, true, -rx, bottom)
        body.close()
        val rim = Pen()
        rim.moveTo(-rx, top)
        rim.arcTo(rx, ry, false, false, rx, top)
        val b = ArrayList<ShapePart>()
        b.add(ShapePart.Path(ArrayList(body.commands), BODY))
        b.add(ShapePart.Path(ArrayList(rim.commands), LINE))
        return built(
            b, ArrayList(body.points), -w / 2.0, top - ry, w / 2.0, bottom + ry, 0.0, p / 1.5,
            BlockIntersect(BlockIntersect.CYLINDER, w, h + 2.0 * ry, rx, ry, emptyList()),
        )
    }

    private fun built(
        b: List<ShapePart>,
        outline: List<Point>,
        minX: Double,
        minY: Double,
        maxX: Double,
        maxY: Double,
        lx: Double,
        ly: Double,
        intersect: BlockIntersect,
    ): BlockGeometry {
        return BlockGeometry(b, outline, minX, minY, maxX, maxY, lx, ly, intersect)
    }

    // ---- Block arrows ----

    /** blockArrow.ts's getArrowPoints: the directions (`x` both ways across, `y` both ways down) as Mermaid keys them. */
    fun arrowPoints(directions: List<String>, lh: Double, p: Double, width: Double): List<Point> {
        var right = false
        var left = false
        var up = false
        var down = false
        for (d in directions) {
            when (d) {
                "x" -> {
                    right = true
                    left = true
                }
                "y" -> {
                    up = true
                    down = true
                }
                "right" -> right = true
                "left" -> left = true
                "up" -> up = true
                "down" -> down = true
            }
        }
        val pad = p / 2.0
        val height = lh + 4.0 * pad
        val mid = height / 2.0
        val w = width
        fun pt(x: Double, y: Double) = Point(x, y)
        return when {
            right && left && up && down -> listOf(
                pt(0.0, 0.0), pt(mid, 0.0), pt(w / 2.0, 2.0 * pad), pt(w - mid, 0.0), pt(w, 0.0), pt(w, -height / 3.0),
                pt(w + 2.0 * pad, -height / 2.0), pt(w, (-2.0 * height) / 3.0), pt(w, -height), pt(w - mid, -height),
                pt(w / 2.0, -height - 2.0 * pad), pt(mid, -height), pt(0.0, -height), pt(0.0, (-2.0 * height) / 3.0),
                pt(-2.0 * pad, -height / 2.0), pt(0.0, -height / 3.0),
            )
            right && left && up -> listOf(pt(mid, 0.0), pt(w - mid, 0.0), pt(w, -height / 2.0), pt(w - mid, -height), pt(mid, -height), pt(0.0, -height / 2.0))
            right && left && down -> listOf(pt(0.0, 0.0), pt(mid, -height), pt(w - mid, -height), pt(w, 0.0))
            right && up && down -> listOf(pt(0.0, 0.0), pt(w, -mid), pt(w, -height + mid), pt(0.0, -height))
            left && up && down -> listOf(pt(w, 0.0), pt(0.0, -mid), pt(0.0, -height + mid), pt(w, -height))
            right && left -> listOf(
                pt(mid, 0.0), pt(mid, -pad), pt(w - mid, -pad), pt(w - mid, 0.0), pt(w, -height / 2.0), pt(w - mid, -height),
                pt(w - mid, -height + pad), pt(mid, -height + pad), pt(mid, -height), pt(0.0, -height / 2.0),
            )
            up && down -> listOf(
                pt(w / 2.0, 0.0), pt(0.0, -pad), pt(mid, -pad), pt(mid, -height + pad), pt(0.0, -height + pad), pt(w / 2.0, -height),
                pt(w, -height + pad), pt(w - mid, -height + pad), pt(w - mid, -pad), pt(w, -pad),
            )
            right && up -> listOf(pt(0.0, 0.0), pt(w, -mid), pt(0.0, -height))
            right && down -> listOf(pt(0.0, 0.0), pt(w, 0.0), pt(0.0, -height))
            left && up -> listOf(pt(w, 0.0), pt(0.0, -mid), pt(w, -height))
            left && down -> listOf(pt(w, 0.0), pt(0.0, 0.0), pt(w, -height))
            right -> listOf(
                pt(mid, -pad), pt(mid, -pad), pt(w - mid, -pad), pt(w - mid, 0.0), pt(w, -height / 2.0), pt(w - mid, -height),
                pt(w - mid, -height + pad), pt(mid, -height + pad), pt(mid, -height + pad),
            )
            left -> listOf(
                pt(mid, 0.0), pt(mid, -pad), pt(w - mid, -pad), pt(w - mid, -height + pad), pt(mid, -height + pad), pt(mid, -height),
                pt(0.0, -height / 2.0),
            )
            up -> listOf(
                pt(mid, -pad), pt(mid, -height + pad), pt(0.0, -height + pad), pt(w / 2.0, -height), pt(w, -height + pad),
                pt(w - mid, -height + pad), pt(w - mid, -pad),
            )
            down -> listOf(
                pt(w / 2.0, 0.0), pt(0.0, -pad), pt(mid, -pad), pt(mid, -height + pad), pt(w - mid, -height + pad),
                pt(w - mid, -pad), pt(w, -pad),
            )
            else -> listOf(pt(0.0, 0.0))
        }
    }

    // ---- Edge clipping ----

    /**
     * Where the line from the centre ([cx], [cy]) towards [toward] leaves the shape, as Mermaid's
     * intersect functions compute it (intersect-rect, intersect-polygon with intersect-line,
     * intersect-circle, and cylinder.ts's own).
     */
    fun intersect(i: BlockIntersect, cx: Double, cy: Double, toward: Point): Point = when (i.kind) {
        BlockIntersect.RECT -> rectIntersect(cx, cy, i.width, i.height, toward)
        BlockIntersect.CIRCLE -> ellipseIntersect(cx, cy, i.rx, i.ry, toward)
        BlockIntersect.CYLINDER -> {
            val pos = rectIntersect(cx, cy, i.width, i.height, toward)
            val x = pos.x - cx
            var py = pos.y
            if (i.rx != 0.0 && (abs(x) < i.width / 2.0 || (abs(x) == i.width / 2.0 && abs(pos.y - cy) > i.height / 2.0 - i.ry))) {
                var y = i.ry * i.ry * (1.0 - (x * x) / (i.rx * i.rx))
                if (y > 0.0) y = sqrt(y)
                y = i.ry - y
                if (toward.y - cy > 0.0) y = -y
                py += y
            }
            Point(pos.x, py)
        }
        else -> polygonIntersect(cx, cy, i.width, i.height, i.points, toward)
    }

    private fun rectIntersect(x: Double, y: Double, width: Double, height: Double, point: Point): Point {
        val dx = point.x - x
        val dy = point.y - y
        var w = width / 2.0
        var h = height / 2.0
        val sx: Double
        val sy: Double
        if (abs(dy) * w > abs(dx) * h) {
            if (dy < 0.0) h = -h
            sx = if (dy == 0.0) 0.0 else (h * dx) / dy
            sy = h
        } else {
            if (dx < 0.0) w = -w
            sx = w
            sy = if (dx == 0.0) 0.0 else (w * dy) / dx
        }
        return Point(x + sx, y + sy)
    }

    private fun ellipseIntersect(cx: Double, cy: Double, rx: Double, ry: Double, point: Point): Point {
        val px = cx - point.x
        val py = cy - point.y
        val det = sqrt(rx * rx * py * py + ry * ry * px * px)
        // Towards the centre itself (a link from a circle to itself) Mermaid's answer is NaN: the right side here.
        if (det == 0.0) return Point(cx + rx, cy)
        var dx = abs((rx * ry * px) / det)
        if (point.x < cx) dx = -dx
        var dy = abs((rx * ry * py) / det)
        if (point.y < cy) dy = -dy
        return Point(cx + dx, cy + dy)
    }

    private fun polygonIntersect(x1: Double, y1: Double, width: Double, height: Double, poly: List<Point>, point: Point): Point {
        var minX = Double.POSITIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        for (e in poly) {
            if (e.x < minX) minX = e.x
            if (e.y < minY) minY = e.y
        }
        val left = x1 - width / 2.0 - minX
        val top = y1 - height / 2.0 - minY
        var best: Point? = null
        var bestDistance = 0.0
        for (i in poly.indices) {
            val p1 = poly[i]
            val p2 = poly[if (i < poly.size - 1) i + 1 else 0]
            val hit = lineIntersect(x1, y1, point.x, point.y, left + p1.x, top + p1.y, left + p2.x, top + p2.y) ?: continue
            val dx = hit.x - point.x
            val dy = hit.y - point.y
            val d = sqrt(dx * dx + dy * dy)
            // The sort is stable and keeps the first of equals.
            if (best == null || d < bestDistance) {
                best = hit
                bestDistance = d
            }
        }
        return best ?: Point(x1, y1)
    }

    /** intersect-line.js: where the line p1–p2 meets the segment q1–q2, or null. */
    private fun lineIntersect(p1x: Double, p1y: Double, p2x: Double, p2y: Double, q1x: Double, q1y: Double, q2x: Double, q2y: Double): Point? {
        val a1 = p2y - p1y
        val b1 = p1x - p2x
        val c1 = p2x * p1y - p1x * p2y
        val r3 = a1 * q1x + b1 * q1y + c1
        val r4 = a1 * q2x + b1 * q2y + c1
        if (r3 != 0.0 && r4 != 0.0 && r3 * r4 > 0.0) return null
        val a2 = q2y - q1y
        val b2 = q1x - q2x
        val c2 = q2x * q1y - q1x * q2y
        val r1 = a2 * p1x + b2 * p1y + c2
        val r2 = a2 * p2x + b2 * p2y + c2
        if (abs(r1) < 1e-6 && abs(r2) < 1e-6 && r1 * r2 > 0.0) return null
        val denom = a1 * b2 - a2 * b1
        if (denom == 0.0) return null
        return Point((b1 * c2 - b2 * c1) / denom, (a2 * c1 - a1 * c2) / denom)
    }
}
