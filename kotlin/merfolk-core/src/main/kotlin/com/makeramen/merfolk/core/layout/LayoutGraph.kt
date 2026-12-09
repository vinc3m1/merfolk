package com.makeramen.merfolk.core

import com.makeramen.merfolk.core.layout.pele.PeleLayout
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

    /** The closed polygon [NodeGeometry.outline], centred on the box. */
    POLYGON,
}

/**
 * A node's drawn size and outline, from its measured label: not rotated by the direction. [geometry]
 * is how to draw it, for every shape but the first five (which the scene draws from [boundary]).
 */
@MerfolkInternal
public class LayoutNodeInput(
    public val width: Double,
    public val height: Double,
    public val boundary: Boundary,
    public val cornerRadius: Double,
    public val geometry: NodeGeometry? = null,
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
 * A routed edge: a [Route] between two different nodes or clusters, or a self-[Loop].
 *
 * @property points the route, or the loop's cubic.
 * @property label the box behind the label, centred on its place; null when the edge has no label.
 */
@MerfolkInternal
public sealed class PositionedEdge(
    public val points: List<Point>,
    public val label: Box?,
) {
    /**
     * An edge between two different nodes or clusters: [points] is the route from the `from` end to
     * the `to` end, both ends on their outlines (a node's shape, a cluster's box), and [axes] says for
     * each point whether the route runs into it vertically (0) or horizontally (1). The scene turns it
     * into curves (Pele's `routePath`). [startSide] and [endSide] are the sides of the ends' layout
     * boxes that the route leaves and arrives at (0 top, 1 right, 2 bottom, 3 left, -1 none), which
     * decide how far from a node its edges start to turn.
     */
    public class Route(
        points: List<Point>,
        public val axes: List<Int>,
        label: Box?,
        public val startSide: Int,
        public val endSide: Int,
    ) : PositionedEdge(points, label)

    /**
     * A self-loop: [index] is its index among the loops on its node (0 first), [sideways] says whether
     * it sits below the node (a flow across) rather than to its right, and [points] is its cubic
     * (start, two control points, end) without room for an arrowhead.
     */
    public class Loop(
        points: List<Point>,
        label: Box?,
        public val index: Int,
        public val sideways: Boolean,
    ) : PositionedEdge(points, label)
}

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

    /**
     * How a layout's error starts when its input was valid but too large (a size past [MAX_SIZE], more
     * items than the layout takes, or groups nested deeper): an `MF3006` for the host, not a bug.
     */
    internal const val TOO_LARGE: String = "too large to lay out: "

    /**
     * The layout's error for groups nested more than [PeleLayout.MAX_NESTING] deep, which only a
     * `Limits.maxSubgraphDepth` above it lets a parser make.
     */
    internal const val TOO_DEEP: String = TOO_LARGE + "groups nested more than " + PeleLayout.MAX_NESTING + " deep"

    /** Whether a layout [error] says the input was only too large ([TOO_LARGE]). */
    internal fun isTooLarge(error: String?): Boolean = error != null && error.startsWith(TOO_LARGE)
}

@MerfolkInternal
public object Outline {
    /**
     * The point where the ray from the centre ([centerX], [centerY]) towards ([towardX], [towardY])
     * leaves the outline. A degenerate ray (toward the centre itself) leaves through the bottom.
     * [polygon] is the outline for [Boundary.POLYGON], relative to the centre; the ray leaves it at
     * its farthest crossing (a box when it crosses none).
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
        polygon: List<Point>? = null,
    ): Point {
        val dx = towardX - centerX
        var dy = towardY - centerY
        if (dx == 0.0 && dy == 0.0) {
            dy = 1.0
        }
        if (halfWidth <= 0.0 || halfHeight <= 0.0) return Point(centerX, centerY)
        if (boundary == Boundary.POLYGON && polygon != null) {
            val t = polygonExit(polygon, dx, dy)
            if (t > 0.0) return Point(centerX + dx * t, centerY + dy * t)
            return clip(Boundary.BOX, 0.0, centerX, centerY, halfWidth, halfHeight, towardX, towardY)
        }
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
            Boundary.BOX, Boundary.POLYGON -> {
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
    public fun inset(
        boundary: Boundary,
        cornerRadius: Double,
        halfWidth: Double,
        halfHeight: Double,
        side: Int,
        along: Double,
        polygon: List<Point>? = null,
    ): Double {
        // The half-length of the side and the depth of the shape behind it.
        val across = side == 1 || side == 3
        val half = if (across) halfHeight else halfWidth
        val depth = if (across) halfWidth else halfHeight
        if (half <= 0.0 || depth <= 0.0) return 0.0
        if (boundary == Boundary.POLYGON && polygon != null) {
            var a = along
            if (a > half) a = half
            if (a < -half) a = -half
            var d = polygonInset(polygon, halfWidth, halfHeight, side, a)
            // A line that misses the outline (a narrow part of it) takes the middle's depth.
            if (d < 0.0) d = polygonInset(polygon, halfWidth, halfHeight, side, 0.0)
            return if (d < 0.0) 0.0 else d
        }
        var t = abs(along)
        if (t > half) t = half
        return when (boundary) {
            Boundary.BOX, Boundary.POLYGON -> {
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

    /**
     * How far along the ray ([dx], [dy]) from the centre it last crosses [polygon] (points relative
     * to the centre), in units of the ray; 0 when it crosses none.
     */
    private fun polygonExit(polygon: List<Point>, dx: Double, dy: Double): Double {
        var best = 0.0
        val n = polygon.size
        for (k in 0 until n) {
            val a = polygon[k]
            val b = polygon[if (k + 1 == n) 0 else k + 1]
            val ex = b.x - a.x
            val ey = b.y - a.y
            val denom = dx * ey - dy * ex
            if (denom == 0.0) continue
            val t = (a.x * ey - a.y * ex) / denom
            val s = (a.x * dy - a.y * dx) / denom
            if (s < 0.0 || s > 1.0 || t <= 0.0) continue
            if (t > best) best = t
        }
        return best
    }

    /**
     * How far inside its box [polygon] is from [side], on the line [along] from the middle of that
     * side (to the right on the top and bottom, down on the left and right); -1 when the line misses it.
     */
    private fun polygonInset(polygon: List<Point>, halfWidth: Double, halfHeight: Double, side: Int, along: Double): Double {
        val vertical = side == 0 || side == 2
        var found = false
        var nearest = 0.0
        val n = polygon.size
        for (k in 0 until n) {
            val a = polygon[k]
            val b = polygon[if (k + 1 == n) 0 else k + 1]
            // The line is x = along on the top and bottom, y = along on the sides.
            val a0 = if (vertical) a.x else a.y
            val b0 = if (vertical) b.x else b.y
            if (a0 == b0) continue
            val lo = if (a0 < b0) a0 else b0
            val hi = if (a0 < b0) b0 else a0
            if (along < lo || along > hi) continue
            val a1 = if (vertical) a.y else a.x
            val b1 = if (vertical) b.y else b.x
            val v = a1 + (along - a0) * (b1 - a1) / (b0 - a0)
            // Nearest to the side: the smallest y from the top, the largest from the bottom, and so on.
            val score = if (side == 0 || side == 3) v else -v
            if (!found || score < nearest) {
                nearest = score
                found = true
            }
        }
        if (!found) return -1.0
        return when (side) {
            0 -> nearest + halfHeight
            2 -> halfHeight + nearest
            3 -> nearest + halfWidth
            else -> halfWidth + nearest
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
