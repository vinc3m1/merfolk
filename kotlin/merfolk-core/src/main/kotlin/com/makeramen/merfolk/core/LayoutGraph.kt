package com.makeramen.merfolk.core

import kotlin.math.abs
import kotlin.math.sqrt

// The layout's inputs and outputs: internal tier. Port changes line by line to LayoutGraph.swift.
//
// Layout and scene code use only + - * / and sqrt, abs, floor, ceil, min, max (tools/check-float-ops.sh).

/** The outline an edge is clipped to. */
@MerfolkInternal
public enum class Boundary {
    /** A rectangle; with a corner radius, a rounded rectangle (stadiums use half the height). */
    BOX,

    /** `|x| / halfWidth + |y| / halfHeight = 1`. */
    DIAMOND,

    /** An ellipse filling the box (a circle when square). */
    ELLIPSE,
}

/** A node's drawn size and outline, from its measured label: not rotated by the direction. */
@MerfolkInternal
public class LayoutNodeInput(
    public val width: Double,
    public val height: Double,
    public val boundary: Boundary,
    public val cornerRadius: Double,
)

@MerfolkInternal
public class Point(public val x: Double, public val y: Double) {
    override fun equals(other: Any?): Boolean = other is Point && x.equals(other.x) && y.equals(other.y)

    override fun hashCode(): Int = 31 * x.hashCode() + y.hashCode()

    override fun toString(): String = "($x, $y)"
}

/** An axis-aligned box; [x], [y] is the top-left corner. */
@MerfolkInternal
public class Box(public val x: Double, public val y: Double, public val width: Double, public val height: Double) {
    override fun equals(other: Any?): Boolean =
        other is Box && x.equals(other.x) && y.equals(other.y) && width.equals(other.width) && height.equals(other.height)

    override fun hashCode(): Int {
        var result = x.hashCode()
        result = 31 * result + y.hashCode()
        result = 31 * result + width.hashCode()
        result = 31 * result + height.hashCode()
        return result
    }

    override fun toString(): String = "Box($x, $y, $width × $height)"
}

/** A placed node: its centre and its drawn size (the layout's box may be wider, to hold self-loops). */
@MerfolkInternal
public class PositionedNode(
    public val centerX: Double,
    public val centerY: Double,
    public val width: Double,
    public val height: Double,
)

/**
 * A placed cluster (subgraph): its box, and the centre of its title.
 *
 * @property direction the direction its contents flow in: its own, or the diagram's or its parent's
 *   when it has none or an edge crosses its border (Mermaid's rule).
 * @property titleOverEdges true when an edge runs through the title wherever it is put along the top,
 *   so the title is drawn over the edges instead of under them.
 */
@MerfolkInternal
public class PositionedCluster(
    public val box: Box,
    public val titleX: Double,
    public val titleY: Double,
    public val titleOverEdges: Boolean,
    public val direction: FlowDirection,
)

/**
 * A routed edge.
 *
 * For an edge between two different nodes or clusters, [points] is the route from the `from` end to
 * the `to` end, both ends on their outlines (a node's shape, a cluster's box), and [axes] says for
 * each point whether the route runs into it vertically (0) or horizontally (1). The scene turns it
 * into curves (Pele's `routePath`). [startSide] and [endSide] are the sides of the ends' layout boxes
 * that the route leaves and arrives at (0 top, 1 right, 2 bottom, 3 left, -1 none), which decide how
 * far from a node its edges start to turn.
 *
 * For a self-loop, [loop] is its index among the loops on its node (0 first; -1 for any other
 * edge), [loopSideways] says whether the loop sits below the node (a flow across) rather than to its
 * right, [points] is the loop's cubic (start, two control points, end) without room for an
 * arrowhead, and [axes] is empty.
 *
 * @property label the box behind the label, centred on its place; null when the edge has no label.
 */
@MerfolkInternal
public class PositionedEdge(
    public val points: List<Point>,
    public val axes: List<Int>,
    public val label: Box?,
    public val startSide: Int,
    public val endSide: Int,
    public val loop: Int,
    public val loopSideways: Boolean,
)

/** The layout: everything in diagram points, inside `0..width` × `0..height`. */
@MerfolkInternal
public class PositionedLayout(
    public val width: Double,
    public val height: Double,
    /** One per node, in model order. */
    public val nodes: List<PositionedNode>,
    /** One per cluster, in model order. */
    public val clusters: List<PositionedCluster>,
    /** One per edge, in model order. */
    public val edges: List<PositionedEdge>,
)

/** A graph too large to lay out: [items] nodes, clusters and edges, more than [limit]. */
@MerfolkInternal
public class TooLarge(public val items: Long, public val limit: Int)

@MerfolkInternal
public object LayoutValidation {
    /** Largest accepted size or spacing, in points (native architecture doc, section 10). */
    public const val MAX_SIZE: Double = 1_000_000.0
}

@MerfolkInternal
public object Outline {
    /**
     * The point where the ray from the centre ([centerX], [centerY]) towards ([towardX], [towardY])
     * leaves the outline. A degenerate ray (toward the centre itself) leaves through the bottom.
     */
    public fun clip(
        boundary: Boundary,
        cornerRadius: Double,
        centerX: Double,
        centerY: Double,
        halfWidth: Double,
        halfHeight: Double,
        towardX: Double,
        towardY: Double,
    ): Point {
        val dx = towardX - centerX
        var dy = towardY - centerY
        if (dx == 0.0 && dy == 0.0) {
            dy = 1.0
        }
        if (halfWidth <= 0.0 || halfHeight <= 0.0) return Point(centerX, centerY)
        val adx = abs(dx)
        val ady = abs(dy)
        var t: Double
        when (boundary) {
            Boundary.ELLIPSE -> {
                val a = dx / halfWidth
                val b = dy / halfHeight
                t = 1.0 / sqrt(a * a + b * b)
            }
            Boundary.DIAMOND -> {
                t = 1.0 / (adx / halfWidth + ady / halfHeight)
            }
            Boundary.BOX -> {
                val tx = if (adx > 0.0) halfWidth / adx else Double.POSITIVE_INFINITY
                val ty = if (ady > 0.0) halfHeight / ady else Double.POSITIVE_INFINITY
                t = if (tx < ty) tx else ty
                val r = clampRadius(cornerRadius, halfWidth, halfHeight)
                val cornerX = halfWidth - r
                val cornerY = halfHeight - r
                if (r > 0.0 && t * adx > cornerX && t * ady > cornerY) {
                    // The ray leaves through a rounded corner: the far root of |s * d - c| = r.
                    val a = adx * adx + ady * ady
                    val b = -2.0 * (adx * cornerX + ady * cornerY)
                    val c = cornerX * cornerX + cornerY * cornerY - r * r
                    var disc = b * b - 4.0 * a * c
                    if (disc < 0.0) disc = 0.0
                    t = (-b + sqrt(disc)) / (2.0 * a)
                }
            }
        }
        return Point(centerX + dx * t, centerY + dy * t)
    }

    /**
     * How far inside its bounding box an outline is on one side, [along] from the middle of that
     * side (to the right on the top and bottom, down on the left and right): 0 where the outline
     * touches the box. [side] is 0 top, 1 right, 2 bottom, 3 left. Used to move a route end from a
     * node's box onto its outline straight in from the side, as Pele's `insetRoute` does, so the
     * route keeps its direction into the node.
     */
    public fun inset(boundary: Boundary, cornerRadius: Double, halfWidth: Double, halfHeight: Double, side: Int, along: Double): Double {
        // The half-length of the side and the depth of the shape behind it.
        val across = side == 1 || side == 3
        val half = if (across) halfHeight else halfWidth
        val depth = if (across) halfWidth else halfHeight
        if (half <= 0.0 || depth <= 0.0) return 0.0
        var t = abs(along)
        if (t > half) t = half
        return when (boundary) {
            Boundary.BOX -> {
                val r = clampRadius(cornerRadius, halfWidth, halfHeight)
                var k = t - (half - r)
                if (k <= 0.0) {
                    0.0
                } else {
                    if (k > r) k = r
                    var s = r * r - k * k
                    if (s < 0.0) s = 0.0
                    r - sqrt(s)
                }
            }
            Boundary.DIAMOND -> depth * t / half
            Boundary.ELLIPSE -> {
                val k = t / half
                var s = 1.0 - k * k
                if (s < 0.0) s = 0.0
                depth * (1.0 - sqrt(s))
            }
        }
    }

    /** The corner radius actually drawn: at most half the shorter side. */
    public fun clampRadius(cornerRadius: Double, halfWidth: Double, halfHeight: Double): Double {
        var r = cornerRadius
        if (r > halfWidth) r = halfWidth
        if (r > halfHeight) r = halfHeight
        if (r < 0.0) r = 0.0
        return r
    }
}
