package com.makeramen.merfolk.core

import kotlin.math.abs
import kotlin.math.sqrt

// The layout engine's inputs and outputs: internal tier. Port changes line by line to LayoutGraph.swift.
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

/** A node to place: its final size, not rotated by the direction. */
@MerfolkInternal
public class LayoutNodeInput(
    public val width: Double,
    public val height: Double,
    public val boundary: Boundary,
    public val cornerRadius: Double,
)

/**
 * An edge to route, between node indices.
 *
 * @property minLength Mermaid's link length (1 for `-->`): the least number of ranks the edge spans.
 * @property labelWidth the label's box, or 0 × 0 with [hasLabel] false.
 */
@MerfolkInternal
public class LayoutEdgeInput(
    public val from: Int,
    public val to: Int,
    public val minLength: Int,
    public val hasLabel: Boolean,
    public val labelWidth: Double,
    public val labelHeight: Double,
)

@MerfolkInternal
public class LayoutGraph(
    public val direction: FlowDirection,
    public val nodes: List<LayoutNodeInput>,
    public val edges: List<LayoutEdgeInput>,
)

/** Spacing and work caps. All iteration counts are fixed, so layout is deterministic. */
@MerfolkInternal
public class LayoutOptions(
    public val nodeSpacing: Double,
    public val rankSpacing: Double,
    public val edgeSpacing: Double,
    public val padding: Double,
    public val selfLoopSize: Double,
    /** Down-and-up barycentre sweep pairs. */
    public val orderingIterations: Int = 4,
    /** Down-and-up coordinate passes. */
    public val coordinateIterations: Int = 4,
    /** Most nodes plus bend points the layout will build; above it, layout fails with [LayoutOutcome.tooLarge]. */
    public val maxLayerNodes: Int = 100_000,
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

/**
 * A placed node.
 *
 * @property rank the layer, 0 first in the flow direction.
 * @property order the position among the nodes of its rank, 0 first (left in TB, top in LR).
 */
@MerfolkInternal
public class PositionedNode(
    public val centerX: Double,
    public val centerY: Double,
    public val width: Double,
    public val height: Double,
    public val rank: Int,
    public val order: Int,
)

/**
 * A routed edge: a polyline from the `from` node's outline to the `to` node's outline.
 *
 * @property reversed true when the edge closed a cycle and was laid out pointing backwards.
 * @property label the label box, centred on the line; null when the edge has no label.
 */
@MerfolkInternal
public class PositionedEdge(
    public val points: List<Point>,
    public val label: Box?,
    public val reversed: Boolean,
)

/** The layout: everything in diagram points, inside `0..width` × `0..height`. */
@MerfolkInternal
public class PositionedLayout(
    public val width: Double,
    public val height: Double,
    public val nodes: List<PositionedNode>,
    public val edges: List<PositionedEdge>,
)

/** A graph too large to lay out: its layer graph needs [layerNodes] nodes plus bend points, more than [limit]. */
@MerfolkInternal
public class TooLarge(public val layerNodes: Long, public val limit: Int)

/** A layout, or why there is none. [tooLarge] is set when the graph is over [LayoutOptions.maxLayerNodes]. */
@MerfolkInternal
public class LayoutOutcome(public val layout: PositionedLayout?, public val error: String?, public val tooLarge: TooLarge? = null)

/** The internal seam for layout engines: the simple layered layout now, the Pele port in milestone 2. */
internal interface LayoutEngine {
    /**
     * Lays out a graph that [LayoutValidation.validate] accepted. Pure: same input, same output.
     * Charges [control] at loop level and returns no layout once it says stop.
     */
    fun layout(graph: LayoutGraph, options: LayoutOptions, control: Control): LayoutOutcome
}

@MerfolkInternal
public object LayoutValidation {
    /** Largest accepted size or spacing, in points (native architecture doc, section 10). */
    public const val MAX_SIZE: Double = 1_000_000.0

    /** Why [graph] cannot be laid out, or null if it can. Never call a layout engine on an invalid graph. */
    public fun validate(graph: LayoutGraph, options: LayoutOptions): String? {
        if (!isSize(options.nodeSpacing) || !isSize(options.rankSpacing) || !isSize(options.edgeSpacing) ||
            !isSize(options.padding) || !isSize(options.selfLoopSize)
        ) {
            return "spacing must be finite, at least 0 and at most 1e6"
        }
        if (options.orderingIterations < 0 || options.coordinateIterations < 0 || options.maxLayerNodes < 0) {
            return "iteration caps must not be negative"
        }
        for (i in graph.nodes.indices) {
            val node = graph.nodes[i]
            if (!isSize(node.width) || !isSize(node.height) || !isSize(node.cornerRadius)) {
                return "node $i: sizes must be finite, at least 0 and at most 1e6"
            }
        }
        for (i in graph.edges.indices) {
            val edge = graph.edges[i]
            if (edge.from < 0 || edge.from >= graph.nodes.size || edge.to < 0 || edge.to >= graph.nodes.size) {
                return "edge $i: end out of range"
            }
            if (edge.minLength < 1 || edge.minLength > 10) return "edge $i: minLength must be 1 to 10"
            if (!isSize(edge.labelWidth) || !isSize(edge.labelHeight)) {
                return "edge $i: label sizes must be finite, at least 0 and at most 1e6"
            }
        }
        return null
    }

    private fun isSize(v: Double): Boolean = v.isFinite() && v >= 0.0 && v <= MAX_SIZE
}

/** Where outlines are. Arithmetic and sqrt only, so Kotlin and Swift agree to the bit. */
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

    /** The corner radius actually drawn: at most half the shorter side. */
    public fun clampRadius(cornerRadius: Double, halfWidth: Double, halfHeight: Double): Double {
        var r = cornerRadius
        if (r > halfWidth) r = halfWidth
        if (r > halfHeight) r = halfHeight
        if (r < 0.0) r = 0.0
        return r
    }
}
