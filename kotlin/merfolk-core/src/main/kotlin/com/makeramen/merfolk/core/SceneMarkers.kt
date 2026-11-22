package com.makeramen.merfolk.core

import kotlin.math.sqrt

// The edge-end markers every family draws, as scene ops: internal tier. Port changes line by line to
// SceneMarkers.swift. Arithmetic and sqrt only (tools/check-float-ops.sh).
//
// The marker shapes, reference points and line offsets are Mermaid 12.2.0's (MIT, Copyright (c)
// 2014 - 2022 Knut Sveidqvist): rendering-util/rendering-elements/markers.js (class, state, ER and
// flowchart markers), diagrams/sequence/svgDraw.js (the sequence diagram's arrowheads) and
// utils/lineWithOffset.ts (markerOffsets). See THIRD_PARTY_NOTICES.md.

/**
 * A marker at the end of a line, by the Mermaid marker it draws. Each is drawn pointing along the
 * line into what it touches; a start marker is the same marker placed at the line's start, pointing
 * back. Paint roles: filled ones in the line colour; open ones outlined in the line colour on the
 * background colour, so the line does not show through.
 */
@MerfolkInternal
public enum class MarkerKind {
    /** markers.js `pointEnd`: a filled triangle (flowchart-style arrow). Line offset 4. */
    POINT,

    /** markers.js `circleEnd`: a filled circle. */
    CIRCLE,

    /** markers.js `crossEnd`: an X, stroked 2 wide. */
    CROSS,

    /** markers.js `barbEnd`: the state diagram's barbed arrow, filled. Line offset 0 (the line runs under it). */
    BARB,

    /** markers.js `extensionEnd`: the class diagram's inheritance triangle, open. Line offset 17.25. */
    EXTENSION,

    /** markers.js `compositionEnd`: a filled diamond. Line offset 17.25. */
    COMPOSITION,

    /** markers.js `aggregationEnd`: an open diamond. Line offset 17.25. */
    AGGREGATION,

    /** markers.js `dependencyEnd`: the class diagram's dependency arrow, filled. Line offset 6. */
    DEPENDENCY,

    /** markers.js `lollipopEnd`: an open circle (a provided interface). Line offset 13.5. */
    LOLLIPOP,

    /** markers.js `onlyOneEnd`: ER exactly one, two bars. */
    ER_ONLY_ONE,

    /** markers.js `zeroOrOneEnd`: ER zero or one, a bar and an open circle. */
    ER_ZERO_OR_ONE,

    /** markers.js `oneOrMoreEnd`: ER one or more, a bar and a crow's foot. */
    ER_ONE_OR_MORE,

    /** markers.js `zeroOrMoreEnd`: ER zero or more, an open circle and a crow's foot. */
    ER_ZERO_OR_MORE,

    /** svgDraw.js `arrowhead`: the sequence diagram's filled arrowhead (`->>`, `-->>`). */
    SEQUENCE_ARROW,

    /** svgDraw.js `filled-head`: the sequence diagram's async arrowhead (`-)`), in stroke-width units. */
    SEQUENCE_ASYNC,

    /** svgDraw.js `crosshead`: the sequence diagram's cross (`-x`), in stroke-width units. */
    SEQUENCE_CROSS,

    /** svgDraw.js `solidTopArrowHead`: the upper half of an arrowhead (`-|\`). */
    SEQUENCE_HALF_TOP,

    /** svgDraw.js `solidBottomArrowHead`: the lower half of an arrowhead (`-|/`). */
    SEQUENCE_HALF_BOTTOM,

    /** svgDraw.js `stickTopArrowHead`: one stroke of an open arrowhead, above the line (`-\\`). */
    SEQUENCE_STICK_TOP,

    /** svgDraw.js `stickBottomArrowHead`: one stroke below the line (`-//`). */
    SEQUENCE_STICK_BOTTOM,

    /**
     * markers.js `requirement_contains_neo`: a circle with a cross, 20 long, its reference point on the
     * line's start. Mermaid orients it along the line, away from the node it touches: placed with the
     * line's direction there, not pointing into the node.
     */
    REQUIREMENT_CONTAINS,

    /** markers.js `requirement_arrow_neo`: an open arrowhead, its 25 × 20 viewBox drawn 20 wide (scale 0.8). */
    REQUIREMENT_ARROW,
}

/**
 * A placed marker: its [ops] (in draw order, after the line), the [points] its extent covers (for
 * bounds and hit shapes), and [lineEnd], where the line should stop: [MarkerKind]'s offset back from
 * the end point along the line.
 */
@MerfolkInternal
public class PlacedMarker(public val ops: List<DrawOp>, public val points: List<Point>, public val lineEnd: Point)

/** How a marker part is painted. */
private enum class MarkerPaint {
    /** Filled with the line colour, no outline. */
    FILL,

    /** Filled and outlined with the line colour. */
    FILL_STROKE,

    /** Outlined in the line colour, filled with the background (hides the line under it). */
    OPEN,

    /** Outlined only (strokes such as bars and crosses). */
    STROKE,
}

/**
 * One marker's geometry in Mermaid's marker coordinates: [parts] (each a path, as `M`/`L`/`Q`/`Z`
 * opcodes with absolute coordinates, or a circle), the reference point ([refX], [refY]) that sits
 * on the line's end, the viewBox [scale], the [offset] Mermaid shortens the line by, the default
 * outline [strokeWidth], and whether it scales with the line's stroke width (`markerUnits="strokeWidth"`).
 */
private class MarkerSpec(
    val parts: List<MarkerPart>,
    val refX: Double,
    val refY: Double,
    val scale: Double,
    val offset: Double,
    val strokeWidth: Double,
    val strokeUnits: Boolean = false,
)

private sealed interface MarkerPart {
    val paint: MarkerPaint

    /** Opcodes: 0 = M x y, 1 = L x y, 2 = Q x1 y1 x y, 3 = Z. */
    class Shape(override val paint: MarkerPaint, val code: DoubleArray) : MarkerPart

    class Circle(override val paint: MarkerPaint, val cx: Double, val cy: Double, val r: Double) : MarkerPart
}

@MerfolkInternal
public object SceneMarkers {
    private const val M = 0.0
    private const val L = 1.0
    private const val Q = 2.0
    private const val Z = 3.0

    private fun shape(paint: MarkerPaint, vararg code: Double): MarkerPart = MarkerPart.Shape(paint, code)

    private val SPECS: Map<MarkerKind, MarkerSpec> = mapOf(
        // 'M 0 0 L 10 5 L 0 10 z', viewBox 10 × 10 drawn 8 wide: scale 0.8.
        MarkerKind.POINT to MarkerSpec(listOf(shape(MarkerPaint.FILL_STROKE, M, 0.0, 0.0, L, 10.0, 5.0, L, 0.0, 10.0, Z)), 5.0, 5.0, 0.8, 4.0, 1.0),
        // circle (5, 5) r 5, viewBox 10 × 10 drawn 11 wide: scale 1.1.
        MarkerKind.CIRCLE to MarkerSpec(listOf(MarkerPart.Circle(MarkerPaint.FILL_STROKE, 5.0, 5.0, 5.0)), 11.0, 5.0, 1.1, 0.0, 1.0),
        // 'M 1,1 l 9,9 M 10,1 l -9,9', viewBox 11 × 11 drawn 11 wide.
        MarkerKind.CROSS to MarkerSpec(listOf(shape(MarkerPaint.STROKE, M, 1.0, 1.0, L, 10.0, 10.0, M, 10.0, 1.0, L, 1.0, 10.0)), 12.0, 5.2, 1.0, 0.0, 2.0),
        MarkerKind.BARB to MarkerSpec(listOf(shape(MarkerPaint.FILL, M, 19.0, 7.0, L, 9.0, 13.0, L, 14.0, 7.0, L, 9.0, 1.0, Z)), 19.0, 7.0, 1.0, 0.0, 1.0),
        MarkerKind.EXTENSION to MarkerSpec(listOf(shape(MarkerPaint.OPEN, M, 1.0, 1.0, L, 1.0, 13.0, L, 18.0, 7.0, Z)), 1.0, 7.0, 1.0, 17.25, 1.0),
        MarkerKind.COMPOSITION to MarkerSpec(listOf(shape(MarkerPaint.FILL_STROKE, M, 18.0, 7.0, L, 9.0, 13.0, L, 1.0, 7.0, L, 9.0, 1.0, Z)), 1.0, 7.0, 1.0, 17.25, 1.0),
        MarkerKind.AGGREGATION to MarkerSpec(listOf(shape(MarkerPaint.OPEN, M, 18.0, 7.0, L, 9.0, 13.0, L, 1.0, 7.0, L, 9.0, 1.0, Z)), 1.0, 7.0, 1.0, 17.25, 1.0),
        MarkerKind.DEPENDENCY to MarkerSpec(listOf(shape(MarkerPaint.FILL_STROKE, M, 18.0, 7.0, L, 9.0, 13.0, L, 14.0, 7.0, L, 9.0, 1.0, Z)), 13.0, 7.0, 1.0, 6.0, 1.0),
        MarkerKind.LOLLIPOP to MarkerSpec(listOf(MarkerPart.Circle(MarkerPaint.OPEN, 7.0, 7.0, 6.0)), 1.0, 7.0, 1.0, 13.5, 1.0),
        MarkerKind.ER_ONLY_ONE to MarkerSpec(listOf(shape(MarkerPaint.STROKE, M, 3.0, 0.0, L, 3.0, 18.0, M, 9.0, 0.0, L, 9.0, 18.0)), 18.0, 9.0, 1.0, 0.0, 1.0),
        MarkerKind.ER_ZERO_OR_ONE to MarkerSpec(
            listOf(MarkerPart.Circle(MarkerPaint.OPEN, 9.0, 9.0, 6.0), shape(MarkerPaint.STROKE, M, 21.0, 0.0, L, 21.0, 18.0)),
            30.0, 9.0, 1.0, 0.0, 1.0,
        ),
        MarkerKind.ER_ONE_OR_MORE to MarkerSpec(
            listOf(shape(MarkerPaint.STROKE, M, 3.0, 9.0, L, 3.0, 27.0, M, 9.0, 18.0, Q, 27.0, 0.0, 45.0, 18.0, Q, 27.0, 36.0, 9.0, 18.0)),
            27.0, 18.0, 1.0, 0.0, 1.0,
        ),
        MarkerKind.ER_ZERO_OR_MORE to MarkerSpec(
            listOf(
                MarkerPart.Circle(MarkerPaint.OPEN, 9.0, 18.0, 6.0),
                shape(MarkerPaint.STROKE, M, 21.0, 18.0, Q, 39.0, 0.0, 57.0, 18.0, Q, 39.0, 36.0, 21.0, 18.0),
            ),
            39.0, 18.0, 1.0, 0.0, 1.0,
        ),
        MarkerKind.SEQUENCE_ARROW to MarkerSpec(listOf(shape(MarkerPaint.FILL_STROKE, M, -1.0, 0.0, L, 10.0, 5.0, L, 0.0, 10.0, Z)), 7.9, 5.0, 1.0, 0.0, 1.0),
        MarkerKind.SEQUENCE_ASYNC to MarkerSpec(
            listOf(shape(MarkerPaint.FILL_STROKE, M, 18.0, 7.0, L, 9.0, 13.0, L, 14.0, 7.0, L, 9.0, 1.0, Z)), 15.5, 7.0, 1.0, 0.0, 1.0, strokeUnits = true,
        ),
        // 'M 1,2 L 6,7 M 6,2 L 1,7', stroked 1pt (4/3 px).
        MarkerKind.SEQUENCE_CROSS to MarkerSpec(
            listOf(shape(MarkerPaint.STROKE, M, 1.0, 2.0, L, 6.0, 7.0, M, 6.0, 2.0, L, 1.0, 7.0)), 4.0, 4.5, 1.0, 0.0, 4.0 / 3.0, strokeUnits = true,
        ),
        MarkerKind.SEQUENCE_HALF_TOP to MarkerSpec(listOf(shape(MarkerPaint.FILL_STROKE, M, 0.0, 0.0, L, 10.0, 8.0, L, 0.0, 8.0, Z)), 7.9, 7.25, 1.0, 0.0, 1.0),
        MarkerKind.SEQUENCE_HALF_BOTTOM to MarkerSpec(listOf(shape(MarkerPaint.FILL_STROKE, M, 0.0, 0.0, L, 10.0, 0.0, L, 0.0, 8.0, Z)), 7.9, 0.75, 1.0, 0.0, 1.0),
        MarkerKind.SEQUENCE_STICK_TOP to MarkerSpec(listOf(shape(MarkerPaint.STROKE, M, 0.0, 0.0, L, 7.0, 7.0)), 7.5, 7.0, 1.0, 0.0, 1.5),
        MarkerKind.SEQUENCE_STICK_BOTTOM to MarkerSpec(listOf(shape(MarkerPaint.STROKE, M, 0.0, 7.0, L, 7.0, 0.0)), 7.5, 0.0, 1.0, 0.0, 1.5),
        // circle (10, 10) r 9 unfilled, lines (1, 10)-(19, 10) and (10, 1)-(10, 19); refX 0 refY 10.
        MarkerKind.REQUIREMENT_CONTAINS to MarkerSpec(
            listOf(MarkerPart.Circle(MarkerPaint.STROKE, 10.0, 10.0, 9.0), shape(MarkerPaint.STROKE, M, 1.0, 10.0, L, 19.0, 10.0, M, 10.0, 1.0, L, 10.0, 19.0)),
            0.0, 10.0, 1.0, 0.0, 1.0,
        ),
        // 'M0,0 L20,10 M20,10 L0,20', refX 20 refY 10, viewBox 0 0 25 20 in a 20 × 20 marker: scale 0.8.
        MarkerKind.REQUIREMENT_ARROW to MarkerSpec(listOf(shape(MarkerPaint.STROKE, M, 0.0, 0.0, L, 20.0, 10.0, M, 20.0, 10.0, L, 0.0, 20.0)), 20.0, 10.0, 0.8, 0.0, 1.0),
    )

    /** How far back from the end point Mermaid stops the line for [kind] (its `markerOffsets`). */
    public fun lineOffset(kind: MarkerKind): Double = SPECS[kind]?.offset ?: 0.0

    /**
     * [kind] at the end ([x], [y]) of a line that arrives there going along ([dx], [dy]) (a unit
     * vector, pointing into what the marker touches; for a start marker, from the line's second point
     * towards its first). As Mermaid places it: its reference point on the line's end after the line
     * is shortened by [lineOffset], its x axis along the line. [line] paints filled parts and outlines,
     * [background] the inside of open ones. [lineWidth] is the line's stroke width: markers that
     * Mermaid sizes in stroke widths scale by it, and outlines are [MarkerSpec.strokeWidth] wide
     * (times [lineWidth] for those). [scale] scales the whole marker, for a family that draws it
     * larger or smaller than Mermaid.
     */
    public fun place(
        kind: MarkerKind,
        x: Double,
        y: Double,
        dx: Double,
        dy: Double,
        line: ColorRef,
        background: ColorRef,
        lineWidth: Double = 1.0,
        scale: Double = 1.0,
    ): PlacedMarker {
        val spec = SPECS[kind] ?: return PlacedMarker(emptyList(), emptyList(), Point(x, y))
        val units = if (spec.strokeUnits) lineWidth else 1.0
        val s = spec.scale * scale * units
        val baseX = x - dx * spec.offset * scale
        val baseY = y - dy * spec.offset * scale
        val strokeWidth = spec.strokeWidth * units
        val ops = ArrayList<DrawOp>(spec.parts.size)
        val points = ArrayList<Point>()
        for (part in spec.parts) {
            val fill: ColorRef? = when (part.paint) {
                MarkerPaint.FILL, MarkerPaint.FILL_STROKE -> line
                MarkerPaint.OPEN -> background
                MarkerPaint.STROKE -> null
            }
            val stroke: Stroke? = if (part.paint == MarkerPaint.FILL) null else Stroke(line, strokeWidth, emptyList())
            when (part) {
                is MarkerPart.Circle -> {
                    val lx = part.cx - spec.refX
                    val ly = part.cy - spec.refY
                    val cx = baseX + s * (lx * dx - ly * dy)
                    val cy = baseY + s * (lx * dy + ly * dx)
                    val r = part.r * s
                    ops.add(DrawOp.Ellipse(cx, cy, r, r, fill, stroke))
                    points.add(Point(cx - r, cy - r))
                    points.add(Point(cx + r, cy + r))
                }
                is MarkerPart.Shape -> {
                    val commands = ArrayList<PathCommand>()
                    var atX = baseX
                    var atY = baseY
                    var i = 0
                    val code = part.code
                    while (i < code.size) {
                        when (code[i]) {
                            M, L -> {
                                val lx = code[i + 1] - spec.refX
                                val ly = code[i + 2] - spec.refY
                                val wx = baseX + s * (lx * dx - ly * dy)
                                val wy = baseY + s * (lx * dy + ly * dx)
                                commands.add(if (code[i] == M) PathCommand.MoveTo(wx, wy) else PathCommand.LineTo(wx, wy))
                                points.add(Point(wx, wy))
                                atX = wx
                                atY = wy
                                i += 3
                            }
                            Q -> {
                                val qlx = code[i + 1] - spec.refX
                                val qly = code[i + 2] - spec.refY
                                val qx = baseX + s * (qlx * dx - qly * dy)
                                val qy = baseY + s * (qlx * dy + qly * dx)
                                val lx = code[i + 3] - spec.refX
                                val ly = code[i + 4] - spec.refY
                                val wx = baseX + s * (lx * dx - ly * dy)
                                val wy = baseY + s * (lx * dy + ly * dx)
                                // The cubic that draws the same quadratic curve.
                                val c1x = atX + (qx - atX) * 2.0 / 3.0
                                val c1y = atY + (qy - atY) * 2.0 / 3.0
                                val c2x = wx + (qx - wx) * 2.0 / 3.0
                                val c2y = wy + (qy - wy) * 2.0 / 3.0
                                commands.add(PathCommand.CubicTo(c1x, c1y, c2x, c2y, wx, wy))
                                points.add(Point(qx, qy))
                                points.add(Point(wx, wy))
                                atX = wx
                                atY = wy
                                i += 5
                            }
                            else -> {
                                commands.add(PathCommand.Close)
                                i += 1
                            }
                        }
                    }
                    ops.add(DrawOp.Path(commands, fill, stroke))
                }
            }
        }
        return PlacedMarker(ops, points, Point(baseX, baseY))
    }

    /**
     * A line through [points] (at least two) with optional markers at its start and end: the line
     * shortened at each end by its marker's [lineOffset], drawn with [stroke] (solid, dashed or dotted:
     * the markers are always solid), then the markers. [background] fills open markers. The ops go
     * in one element's group; [bounds] gets every point drawn, for the element's bounds.
     */
    public fun line(
        points: List<Point>,
        stroke: Stroke,
        start: MarkerKind?,
        end: MarkerKind?,
        background: ColorRef,
        bounds: MutableList<Point>? = null,
        scale: Double = 1.0,
    ): List<DrawOp> {
        if (points.size < 2) return emptyList()
        val n = points.size
        val first = points[0]
        val second = points[1]
        val last = points[n - 1]
        val beforeLast = points[n - 2]
        val ops = ArrayList<DrawOp>()
        var startPoint = first
        var endPoint = last
        var startMarker: PlacedMarker? = null
        var endMarker: PlacedMarker? = null
        if (start != null) {
            val u = unit(second.x - first.x, second.y - first.y)
            // The marker points back along the line, into what the start touches.
            startMarker = place(start, first.x, first.y, -u.x, -u.y, stroke.color, background, stroke.width, scale)
            startPoint = startMarker.lineEnd
        }
        if (end != null) {
            val u = unit(last.x - beforeLast.x, last.y - beforeLast.y)
            endMarker = place(end, last.x, last.y, u.x, u.y, stroke.color, background, stroke.width, scale)
            endPoint = endMarker.lineEnd
        }
        val commands = ArrayList<PathCommand>(n)
        commands.add(PathCommand.MoveTo(startPoint.x, startPoint.y))
        for (k in 1 until n - 1) commands.add(PathCommand.LineTo(points[k].x, points[k].y))
        commands.add(PathCommand.LineTo(endPoint.x, endPoint.y))
        ops.add(DrawOp.Path(commands, null, stroke))
        if (bounds != null) {
            bounds.add(startPoint)
            for (k in 1 until n - 1) bounds.add(points[k])
            bounds.add(endPoint)
        }
        for (m in listOf(startMarker, endMarker)) {
            if (m == null) continue
            ops.addAll(m.ops)
            bounds?.addAll(m.points)
        }
        return ops
    }

    /**
     * A state diagram's start state (rendering-elements/shapes/stateStart.ts): a filled circle,
     * [radius] 7 by default (14 across).
     */
    public fun stateStart(cx: Double, cy: Double, fill: ColorRef, radius: Double = 7.0): DrawOp =
        DrawOp.Ellipse(cx, cy, radius, radius, fill, null)

    /**
     * A state diagram's end state (shapes/stateEnd.ts): a ring [radius] 7 by default, outlined 2 wide
     * in [ring] on [inside], and a dot 5/14 of the diameter across, filled and outlined 2 wide in [dot].
     */
    public fun stateEnd(cx: Double, cy: Double, ring: ColorRef, dot: ColorRef, inside: ColorRef?, radius: Double = 7.0): List<DrawOp> {
        val inner = radius * 2.0 * 5.0 / 14.0 / 2.0
        return listOf(
            DrawOp.Ellipse(cx, cy, radius, radius, inside, Stroke(ring, 2.0, emptyList())),
            DrawOp.Ellipse(cx, cy, inner, inner, dot, Stroke(dot, 2.0, emptyList())),
        )
    }

    /** ([dx], [dy]) made a unit vector; (1, 0) for a zero vector. */
    public fun unit(dx: Double, dy: Double): Point {
        val len = sqrt(dx * dx + dy * dy)
        if (len == 0.0) return Point(1.0, 0.0)
        return Point(dx / len, dy / len)
    }
}
