package com.makeramen.merfolk.core

import kotlin.math.abs
import kotlin.math.sqrt

// Node shapes after the first five: their size from the measured label, outline, decorations, label
// place and edge spans. Internal tier. Port changes line by line to NodeShapes.swift.
//
// Sizes and outlines follow Mermaid 12.2.0's `neo` look shape code
// (rendering-util/rendering-elements/shapes/*.ts), with the label box widened to
// `flowchart.minNodeWidth` as its labelHelper does. Mermaid draws curves as polygons or SVG arcs;
// here every curve is a cubic Bézier, from arithmetic and sqrt only (tools/check-float-ops.sh): a
// circular or elliptical arc is cut into pieces of at most a quarter turn by half-angle formulas,
// and a sine wave into tenths of a cycle with precomputed sines. The spans (how much of a side edges
// may spread along) are Pele's (src/svg/shapes.ts at 3a2f075), on the drawn size.
//
// Each shape is built in Mermaid's own coordinates and then moved so that its outline's bounding box
// is centred on (0, 0), the node's centre in the layout.

/** How a part of a node is painted: a theme token for the fill and for the outline, or null for none. */
@MerfolkInternal
public class ShapePaint(public val fill: String?, public val stroke: String?, public val shadow: Boolean)

/** One drawn part of a node, in coordinates relative to the node's centre. */
@MerfolkInternal
public sealed interface ShapePart {
    public val paint: ShapePaint

    public class Path(public val commands: List<PathCommand>, override val paint: ShapePaint) : ShapePart

    public class Ellipse(
        public val centerX: Double,
        public val centerY: Double,
        public val radiusX: Double,
        public val radiusY: Double,
        override val paint: ShapePaint,
    ) : ShapePart

    public class Rect(
        public val x: Double,
        public val y: Double,
        public val width: Double,
        public val height: Double,
        public val cornerRadius: Double,
        override val paint: ShapePaint,
    ) : ShapePart
}

/**
 * A node's drawing, relative to its centre: its parts in draw order, its outline as a closed polygon
 * (curves cut into [Pen.CURVE_PIECES] pieces; edges are clipped to it and taps tested against it), where
 * its label's centre goes, whether the label is drawn, and the spans of its sides for edges. [hitBox]
 * is true when taps are tested against the box instead of the outline: an outline that crosses
 * itself at the centre (the hourglass) would leave the centre on its boundary.
 */
@MerfolkInternal
public class NodeGeometry(
    public val parts: List<ShapePart>,
    public val outline: List<Point>,
    public val labelX: Double,
    public val labelY: Double,
    public val showLabel: Boolean,
    /** How much of the top and bottom edges may spread along (the flow runs down or up). */
    public val spanDown: Double,
    /** How much of the left and right sides edges may spread along (the flow runs across). */
    public val spanAcross: Double,
    public val hitBox: Boolean = false,
)

/** Builds a path and, alongside, its flattened points. */
internal class Pen {
    val commands = ArrayList<PathCommand>()
    val points = ArrayList<Point>()
    private var x = 0.0
    private var y = 0.0
    private var startX = 0.0
    private var startY = 0.0

    fun moveTo(px: Double, py: Double) {
        commands.add(PathCommand.MoveTo(px, py))
        points.add(Point(px, py))
        x = px
        y = py
        startX = px
        startY = py
    }

    fun lineTo(px: Double, py: Double) {
        commands.add(PathCommand.LineTo(px, py))
        points.add(Point(px, py))
        x = px
        y = py
    }

    fun cubicTo(x1: Double, y1: Double, x2: Double, y2: Double, px: Double, py: Double) {
        commands.add(PathCommand.CubicTo(x1, y1, x2, y2, px, py))
        for (k in 1..CURVE_PIECES) {
            val t = k.toDouble() / CURVE_PIECES
            val u = 1.0 - t
            val b0 = u * u * u
            val b1 = 3.0 * u * u * t
            val b2 = 3.0 * u * t * t
            val b3 = t * t * t
            points.add(Point(b0 * x + b1 * x1 + b2 * x2 + b3 * px, b0 * y + b1 * y1 + b2 * y2 + b3 * py))
        }
        x = px
        y = py
    }

    fun close() {
        commands.add(PathCommand.Close)
        x = startX
        y = startY
    }

    /**
     * SVG's elliptical arc (`A rx,ry 0 large,sweep px,py`, no rotation) from the current point, as
     * cubic curves of at most a quarter turn each. Radii too small for the chord are scaled up, as SVG does.
     */
    fun arcTo(rxIn: Double, ryIn: Double, large: Boolean, sweep: Boolean, px: Double, py: Double) {
        var rx = abs(rxIn)
        var ry = abs(ryIn)
        if (rx == 0.0 || ry == 0.0 || (px == x && py == y)) {
            lineTo(px, py)
            return
        }
        val hx = (x - px) / 2.0
        val hy = (y - py) / 2.0
        val lambda = (hx * hx) / (rx * rx) + (hy * hy) / (ry * ry)
        if (lambda > 1.0) {
            val s = sqrt(lambda)
            rx *= s
            ry *= s
        }
        val num = rx * rx * ry * ry - rx * rx * hy * hy - ry * ry * hx * hx
        val den = rx * rx * hy * hy + ry * ry * hx * hx
        var q = if (den > 0.0) num / den else 0.0
        if (q < 0.0) q = 0.0
        var coef = sqrt(q)
        if (large == sweep) coef = -coef
        val cx = coef * rx * hy / ry + (x + px) / 2.0
        val cy = -coef * ry * hx / rx + (y + py) / 2.0
        // On the unit circle: from a to b, turning the sweep's way (positive is clockwise on screen).
        val ax = (x - cx) / rx
        val ay = (y - cy) / ry
        val bx = (px - cx) / rx
        val by = (py - cy) / ry
        val dir = if (sweep) 1.0 else -1.0
        var cosD = ax * bx + ay * by
        if (cosD > 1.0) cosD = 1.0
        if (cosD < -1.0) cosD = -1.0
        val turn = dir * (ax * by - ay * bx) // > 0 when b is less than half a turn away
        // The angle in quarters: up to 1, 2 or 4 pieces, each found by halving.
        val pieces: Int
        var cosPiece: Double
        if (turn > 0.0 && cosD >= 0.0) {
            pieces = 1
            cosPiece = cosD
        } else if (turn > 0.0 || (turn == 0.0 && cosD < 0.0)) {
            pieces = 2
            cosPiece = halfCos(cosD, true)
        } else {
            pieces = 4
            // More than half a turn: half of it is past a quarter (its cosine is negative), a quarter is not.
            val half = if (turn == 0.0) -1.0 else -halfCos(cosD, true)
            cosPiece = halfCos(half, true)
        }
        if (cosPiece > 1.0) cosPiece = 1.0
        var sinPiece = 1.0 - cosPiece * cosPiece
        if (sinPiece < 0.0) sinPiece = 0.0
        sinPiece = dir * sqrt(sinPiece)
        // Control length on the unit circle: 4/3 of the tangent of a quarter of the piece.
        val c2 = halfCos(cosPiece, true)
        var s2 = 1.0 - c2 * c2
        if (s2 < 0.0) s2 = 0.0
        val k = 4.0 / 3.0 * sqrt(s2) / (1.0 + c2)
        var ux = ax
        var uy = ay
        for (i in 0 until pieces) {
            val vx: Double
            val vy: Double
            if (i == pieces - 1) {
                vx = bx
                vy = by
            } else {
                vx = ux * cosPiece - uy * sinPiece
                vy = ux * sinPiece + uy * cosPiece
            }
            // Tangents: the unit vector turned a quarter the sweep's way.
            val c1x = ux - dir * uy * k
            val c1y = uy + dir * ux * k
            val c2x = vx + dir * vy * k
            val c2y = vy - dir * vx * k
            val ex = if (i == pieces - 1) px else cx + rx * vx
            val ey = if (i == pieces - 1) py else cy + ry * vy
            cubicTo(cx + rx * c1x, cy + ry * c1y, cx + rx * c2x, cy + ry * c2y, ex, ey)
            ux = vx
            uy = vy
        }
    }

    /**
     * The sine wave `midY + amplitude * sine of 2π (tenths / 10) (x - x0) / (x1 - x0)`, as Mermaid's
     * generateFullSineWavePoints, from the current point at its [x0] end to [x1] (from [x1] to [x0]
     * when [reverse]), for a whole number of tenths of a cycle; each tenth is one cubic curve.
     */
    fun wave(x0: Double, x1: Double, midY: Double, amplitude: Double, tenths: Int, reverse: Boolean) {
        val step = (x1 - x0) / tenths
        for (n in 0 until tenths) {
            val i = if (reverse) tenths - 1 - n else n
            val a = i % 10
            val b = (i + 1) % 10
            val xa = x0 + step * i
            val xb = x0 + step * (i + 1)
            val ya = midY + amplitude * SIN_TENTHS[a]
            val yb = midY + amplitude * SIN_TENTHS[b]
            // The rise over a third of a tenth: amplitude * cos * (2π / 10) / 3.
            val da = amplitude * COS_TENTHS[a] * WAVE_TANGENT
            val db = amplitude * COS_TENTHS[b] * WAVE_TANGENT
            if (reverse) {
                cubicTo(xb - step / 3.0, yb - db, xa + step / 3.0, ya + da, xa, ya)
            } else {
                cubicTo(xa + step / 3.0, ya + da, xb - step / 3.0, yb - db, xb, yb)
            }
        }
    }

    companion object {
        /** How many straight pieces each curve becomes in the outline. */
        const val CURVE_PIECES: Int = 8

        // sin and cos of k * 36°, k = 0 to 9.
        val SIN_TENTHS: DoubleArray = doubleArrayOf(
            0.0, 0.5877852522924731, 0.9510565162951535, 0.9510565162951536, 0.5877852522924732,
            0.0, -0.587785252292473, -0.9510565162951535, -0.9510565162951536, -0.5877852522924734,
        )
        val COS_TENTHS: DoubleArray = doubleArrayOf(
            1.0, 0.8090169943749475, 0.30901699437494745, -0.30901699437494734, -0.8090169943749473,
            -1.0, -0.8090169943749475, -0.30901699437494756, 0.30901699437494723, 0.8090169943749473,
        )

        /** (2π / 10) / 3. */
        const val WAVE_TANGENT: Double = 0.20943951023931953

        /** 4/3 (√2 − 1): a quarter circle's control length. */
        const val KAPPA: Double = 0.5522847498307936

        /** The cosine of 45°. */
        const val COS45: Double = 0.7071067811865476

        /** The cosine of half an angle in 0..180° from the angle's cosine. */
        fun halfCos(c: Double, positive: Boolean): Double {
            var s = (1.0 + c) / 2.0
            if (s < 0.0) s = 0.0
            val r = sqrt(s)
            return if (positive) r else -r
        }
    }
}

/** Collects a shape's parts and its outline in Mermaid's coordinates, then centres them. */
internal class ShapeBuilder {
    private val parts = ArrayList<ShapePart>()
    private var outline: List<Point> = emptyList()

    fun path(pen: Pen, paint: ShapePaint) {
        parts.add(ShapePart.Path(ArrayList(pen.commands), paint))
    }

    fun ellipse(cx: Double, cy: Double, rx: Double, ry: Double, paint: ShapePaint) {
        parts.add(ShapePart.Ellipse(cx, cy, rx, ry, paint))
    }

    fun rect(x: Double, y: Double, w: Double, h: Double, r: Double, paint: ShapePaint) {
        parts.add(ShapePart.Rect(x, y, w, h, r, paint))
    }

    fun outline(points: List<Point>) {
        outline = ArrayList(points)
    }

    fun outlineRect(x: Double, y: Double, w: Double, h: Double) {
        val p = ArrayList<Point>(4)
        p.add(Point(x, y))
        p.add(Point(x + w, y))
        p.add(Point(x + w, y + h))
        p.add(Point(x, y + h))
        outline = p
    }

    fun outlineEllipse(cx: Double, cy: Double, rx: Double, ry: Double) {
        val pen = Pen()
        NodeShapes.ellipsePath(pen, cx, cy, rx, ry)
        outline = ArrayList(pen.points)
    }

    /**
     * The geometry, moved so that the outline's bounding box is centred on (0, 0). [labelX] and
     * [labelY] are the label's centre in the same coordinates as the parts.
     */
    fun finish(labelX: Double, labelY: Double, showLabel: Boolean, spanDown: Double, spanAcross: Double, hitBox: Boolean = false): ShapeResult {
        var minX = 0.0
        var minY = 0.0
        var maxX = 0.0
        var maxY = 0.0
        for (k in outline.indices) {
            val p = outline[k]
            if (k == 0 || p.x < minX) minX = p.x
            if (k == 0 || p.y < minY) minY = p.y
            if (k == 0 || p.x > maxX) maxX = p.x
            if (k == 0 || p.y > maxY) maxY = p.y
        }
        val dx = -(minX + maxX) / 2.0
        val dy = -(minY + maxY) / 2.0
        val moved = ArrayList<ShapePart>(parts.size)
        for (part in parts) moved.add(NodeShapes.shift(part, dx, dy))
        val points = ArrayList<Point>(outline.size)
        for (p in outline) points.add(Point(p.x + dx, p.y + dy))
        val w = maxX - minX
        val h = maxY - minY
        return ShapeResult(
            w, h, NodeGeometry(moved, points, labelX + dx, labelY + dy, showLabel, nonNegative(spanDown), nonNegative(spanAcross), hitBox),
        )
    }

    private fun nonNegative(v: Double): Double = if (v > 0.0) v else 0.0
}

internal class ShapeResult(val width: Double, val height: Double, val geometry: NodeGeometry)

@MerfolkInternal
public object NodeShapes {
    // Pele's spans: of a straight side, this much at each end is kept clear for the corner.
    private const val CORNER = 12.0

    private val BODY = ShapePaint(Tokens.MAIN_BKG, Tokens.NODE_BORDER, true)
    private val LINE = ShapePaint(null, Tokens.NODE_BORDER, false)
    private val FILLED = ShapePaint(Tokens.MAIN_BKG, Tokens.NODE_BORDER, false)
    private val SOLID_LINE = ShapePaint(Tokens.LINE_COLOR, Tokens.LINE_COLOR, true)
    private val SOLID_BORDER = ShapePaint(Tokens.NODE_BORDER, Tokens.NODE_BORDER, false)
    private val BACKGROUND = ShapePaint(Tokens.MAIN_BKG, null, true)

    /**
     * The drawn size and outline of [node] from its measured label, or null for the five shapes
     * [Planner.nodeInput] sizes. [sideways] is true when the diagram flows across (Mermaid turns a
     * fork bar upright then).
     */
    public fun input(
        node: FlowNode,
        labelWidth: Double,
        labelHeight: Double,
        theme: Theme,
        sideways: Boolean,
        minLabelWidth: Double = theme.metrics.nodeLabelMinWidth,
    ): LayoutNodeInput? {
        val asset = node.asset
        if (asset != null && (asset.image != null || asset.icon != null)) {
            return assetShape(node, asset, labelWidth, labelHeight, theme)
        }
        val m = theme.metrics
        // Mermaid's labelHelper widens a label to flowchart.minNodeWidth (less when the planner narrows
        // nodes to fit), but not an empty one.
        val bw = if (node.label.isEmpty() || labelWidth >= minLabelWidth) labelWidth else minLabelWidth
        val bh = labelHeight
        val p = m.nodePadding
        val b = ShapeBuilder()
        val r: ShapeResult
        when (node.shape) {
            NodeShape.RECTANGLE, NodeShape.ROUND, NodeShape.STADIUM, NodeShape.DIAMOND, NodeShape.CIRCLE -> return null
            NodeShape.SUBROUTINE -> {
                // subroutine.ts: the label + 28 + an 8 frame each side, + 12 high.
                val w = bw + 28.0
                val h = bh + 12.0
                b.rect(-w / 2.0 - 8.0, -h / 2.0, w + 16.0, h, 0.0, BODY)
                val pen = Pen()
                pen.moveTo(-w / 2.0, -h / 2.0)
                pen.lineTo(-w / 2.0, h / 2.0)
                pen.moveTo(w / 2.0, -h / 2.0)
                pen.lineTo(w / 2.0, h / 2.0)
                b.path(pen, LINE)
                b.outlineRect(-w / 2.0 - 8.0, -h / 2.0, w + 16.0, h)
                r = b.finish(0.0, 0.0, true, flat(w + 16.0), flat(h))
                return box(r, 0.0)
            }
            NodeShape.CYLINDER, NodeShape.LINED_CYLINDER -> {
                // cylinder.ts / linedCylinder.ts: rx half the width, ry = rx / (2.5 + w / 50).
                val lined = node.shape == NodeShape.LINED_CYLINDER
                val w = if (lined) bw + 32.0 else bw + 24.0
                val rx = w / 2.0
                val ry = rx / (2.5 + w / 50.0)
                val h = if (lined) bh + ry + 48.0 else bh + 24.0 + ry
                val top = -h / 2.0
                val bottom = h / 2.0
                val body = Pen()
                body.moveTo(-rx, top)
                body.arcTo(rx, ry, false, true, rx, top)
                body.lineTo(rx, bottom)
                body.arcTo(rx, ry, false, true, -rx, bottom)
                body.close()
                b.path(body, BODY)
                val rim = Pen()
                rim.moveTo(-rx, top)
                rim.arcTo(rx, ry, false, false, rx, top)
                if (lined) {
                    val offset = h * 0.1
                    rim.moveTo(-rx, top + offset)
                    rim.arcTo(rx, ry, false, false, rx, top + offset)
                }
                b.path(rim, LINE)
                b.outline(body.points)
                // The label sits ry lower (lined) or flowchart.padding / 1.5 lower.
                val labelY = if (lined) ry else p / 1.5
                r = b.finish(0.0, labelY, true, w * 0.6, h + 2.0 * ry - 2.0 * CORNER - (if (lined) 20.0 else 12.0))
            }
            NodeShape.DOUBLE_CIRCLE -> {
                // doubleCircle.ts: the label's half diagonal + 16, and a ring 12 further out.
                val inner = sqrt(labelWidth * labelWidth + labelHeight * labelHeight) / 2.0 + m.circlePadding
                val outer = inner + 12.0
                b.ellipse(0.0, 0.0, outer, outer, BODY)
                b.ellipse(0.0, 0.0, inner, inner, LINE)
                b.outlineEllipse(0.0, 0.0, outer, outer)
                r = b.finish(0.0, 0.0, true, outer * 2.0 * 0.6, outer * 2.0 * 0.6)
                return LayoutNodeInput(r.width, r.height, Boundary.ELLIPSE, 0.0, r.geometry)
            }
            NodeShape.ODD -> {
                // rectLeftInvArrow.ts: 21 and 12 each side, a notch h / 4 deep on the left. merfolk
                // keeps the notch at most half the width, so a very tall node still holds its centre.
                val w = bw + 42.0
                val h = bh + 24.0
                val x = -w / 2.0
                val y = -h / 2.0
                var depth = h / 4.0
                if (depth > w / 2.0) depth = w / 2.0
                val notch = -depth
                val shift = -notch / 2.0
                val pen = Pen()
                pen.moveTo(x + notch + shift, y)
                pen.lineTo(x + shift, 0.0)
                pen.lineTo(x + notch + shift, -y)
                pen.lineTo(-x + shift, -y)
                pen.lineTo(-x + shift, y)
                pen.close()
                b.path(pen, BODY)
                b.outline(pen.points)
                r = b.finish(shift, 0.0, true, w + depth - 2.0 * CORNER, 0.0)
            }
            NodeShape.HEXAGON -> {
                // hexagon.ts under neo: 70 more height, the points h / 3.5 out, 32 more width.
                val h = bh + 70.0
                val mm = h / 3.5
                val w = bw + 2.0 * mm + 32.0
                val pen = Pen()
                pen.moveTo(-w / 2.0 + mm, -h / 2.0)
                pen.lineTo(w / 2.0 - mm, -h / 2.0)
                pen.lineTo(w / 2.0, 0.0)
                pen.lineTo(w / 2.0 - mm, h / 2.0)
                pen.lineTo(-w / 2.0 + mm, h / 2.0)
                pen.lineTo(-w / 2.0, 0.0)
                pen.close()
                b.path(pen, BODY)
                b.outline(pen.points)
                r = b.finish(0.0, 0.0, true, w - h / 2.0 - CORNER, h * 0.5)
            }
            NodeShape.LEAN_RIGHT, NodeShape.LEAN_LEFT, NodeShape.TRAPEZOID, NodeShape.INV_TRAPEZOID -> {
                // leanRight.ts and friends: flowchart.padding (twice for the top-wide trapezoid) high,
                // twice that wide, and a slant of h / 2 across.
                val inv = node.shape == NodeShape.INV_TRAPEZOID
                val h = if (inv) bh + 2.0 * p else bh + p
                val w = if (inv) bw + 4.0 * p else bw + 2.0 * p
                val s = h / 2.0
                val topLeft: Double
                val topRight: Double
                val bottomLeft: Double
                val bottomRight: Double
                when (node.shape) {
                    NodeShape.LEAN_RIGHT -> {
                        topLeft = -w / 2.0
                        topRight = w / 2.0 + s
                        bottomLeft = -w / 2.0 - s
                        bottomRight = w / 2.0
                    }
                    NodeShape.LEAN_LEFT -> {
                        topLeft = -w / 2.0 - s
                        topRight = w / 2.0
                        bottomLeft = -w / 2.0
                        bottomRight = w / 2.0 + s
                    }
                    NodeShape.TRAPEZOID -> {
                        topLeft = -w / 2.0
                        topRight = w / 2.0
                        bottomLeft = -w / 2.0 - s
                        bottomRight = w / 2.0 + s
                    }
                    else -> {
                        topLeft = -w / 2.0 - s
                        topRight = w / 2.0 + s
                        bottomLeft = -w / 2.0
                        bottomRight = w / 2.0
                    }
                }
                val pen = Pen()
                pen.moveTo(topLeft, -h / 2.0)
                pen.lineTo(topRight, -h / 2.0)
                pen.lineTo(bottomRight, h / 2.0)
                pen.lineTo(bottomLeft, h / 2.0)
                pen.close()
                b.path(pen, BODY)
                b.outline(pen.points)
                // Pele's flatAcross(h / 4) on the drawn width w + h.
                r = b.finish(0.0, 0.0, true, w + h - 2.0 * (h / 4.0) - 2.0 * CORNER, 0.0)
            }
            NodeShape.ELLIPSE -> {
                // Mermaid cannot draw it; Pele's ellipse: the label 1.3 wide + 36 and 1.2 high + 24.
                val w = bw * 1.3 + 36.0
                val h = bh * 1.2 + 24.0
                b.ellipse(0.0, 0.0, w / 2.0, h / 2.0, BODY)
                b.outlineEllipse(0.0, 0.0, w / 2.0, h / 2.0)
                r = b.finish(0.0, 0.0, true, w * 0.6, h * 0.6)
                return LayoutNodeInput(r.width, r.height, Boundary.ELLIPSE, 0.0, r.geometry)
            }
            NodeShape.DATASTORE -> {
                // datastore.ts: a rectangle twice flowchart.padding wider and once higher, with only
                // its top and bottom drawn.
                val w = bw + 4.0 * p
                val h = bh + 2.0 * p
                b.rect(-w / 2.0, -h / 2.0, w, h, 0.0, BACKGROUND)
                val pen = Pen()
                pen.moveTo(-w / 2.0, -h / 2.0)
                pen.lineTo(w / 2.0, -h / 2.0)
                pen.moveTo(-w / 2.0, h / 2.0)
                pen.lineTo(w / 2.0, h / 2.0)
                b.path(pen, LINE)
                b.outlineRect(-w / 2.0, -h / 2.0, w, h)
                r = b.finish(0.0, 0.0, true, flat(w), flat(h))
                return box(r, 0.0)
            }
            NodeShape.FOLDER -> {
                // folder.ts: at least 90 wide, a tab 38% of the width on top.
                var w = bw + 2.0 * p
                if (w < 90.0) w = 90.0
                val content = bh + 2.0 * p
                var tab = content * 0.16
                if (tab > 14.0) tab = 14.0
                if (tab < 8.0) tab = 8.0
                val total = content + tab
                var tabW = w * 0.38
                if (tabW < 28.0) tabW = 28.0
                val top = -total / 2.0
                val pen = Pen()
                pen.moveTo(-w / 2.0, top)
                pen.lineTo(-w / 2.0 + tabW, top)
                pen.lineTo(-w / 2.0 + tabW, top + tab)
                pen.lineTo(w / 2.0, top + tab)
                pen.lineTo(w / 2.0, total / 2.0)
                pen.lineTo(-w / 2.0, total / 2.0)
                pen.close()
                b.path(pen, BODY)
                b.outline(pen.points)
                r = b.finish(0.0, top + tab + (total - tab) / 2.0, true, 0.0, 0.0)
            }
            NodeShape.BUCKET -> {
                // bucket.ts: at least 80 wide, a rim ellipse on top, the bottom 72% as wide.
                var w = bw + 2.0 * p
                if (w < 80.0) w = 80.0
                var rim = w * 0.08
                if (rim > 12.0) rim = 12.0
                if (rim < 5.0) rim = 5.0
                val total = bh + 2.0 * p + rim
                val topY = -total / 2.0 + rim
                val bottomY = total / 2.0
                val bottomW = w * 0.72
                val pen = Pen()
                pen.moveTo(-w / 2.0, topY)
                pen.lineTo(-bottomW / 2.0, bottomY)
                pen.arcTo(bottomW / 2.0, rim, false, false, bottomW / 2.0, bottomY)
                pen.lineTo(w / 2.0, topY)
                pen.arcTo(w / 2.0, rim, false, false, -w / 2.0, topY)
                pen.close()
                b.path(pen, BODY)
                b.ellipse(0.0, topY, w / 2.0, rim, FILLED)
                b.outline(pen.points)
                r = b.finish(0.0, topY + (bottomY - topY) / 2.0, true, 0.0, 0.0)
            }
            NodeShape.CONSOLE, NodeShape.BROWSER -> {
                // console.ts / browser.ts: at least 90 wide, a band of 20 (18) on top, corners 12.
                val console = node.shape == NodeShape.CONSOLE
                val band = if (console) 20.0 else 18.0
                var w = bw + 2.0 * p
                if (w < 90.0) w = 90.0
                val h = bh + 2.0 * p + band
                val top = -h / 2.0
                b.rect(-w / 2.0, top, w, h, 12.0, BODY)
                val pen = Pen()
                if (console) {
                    // The `>_` prompt, drawn as lines.
                    val gx = -w / 2.0 + 12.0
                    val gy = top + 6.0
                    pen.moveTo(gx, gy)
                    pen.lineTo(gx + 5.0, gy + 4.0)
                    pen.lineTo(gx, gy + 8.0)
                    pen.moveTo(gx + 8.0, gy + 9.0)
                    pen.lineTo(gx + 15.0, gy + 9.0)
                    b.path(pen, LINE)
                } else {
                    pen.moveTo(-w / 2.0, top + band)
                    pen.lineTo(w / 2.0, top + band)
                    b.path(pen, LINE)
                    for (i in 0 until 3) b.ellipse(-w / 2.0 + 12.0 + i * 9.0, top + band / 2.0, 2.5, 2.5, LINE)
                    var bar = w - 56.0
                    if (bar < 10.0) bar = 10.0
                    b.rect(-w / 2.0 + 44.0, top + 4.0, bar, band - 8.0, 3.0, LINE)
                }
                b.outlineRect(-w / 2.0, top, w, h)
                r = b.finish(0.0, top + band + (h - band) / 2.0, true, flat(w), flat(h))
                return box(r, 12.0)
            }
            NodeShape.PERSON -> {
                // person.ts: at least 100 wide, a head above a rounded body, overlapping by 27% of its radius.
                var w = bw + 2.0 * p
                if (w < 100.0) w = 100.0
                var head = w * 0.23
                if (head < 16.0) head = 16.0
                if (head > 56.0) head = 56.0
                val overlap = head * 0.27
                val bodyH = bh + 2.0 * p
                var bodyR = w * 0.177
                if (bodyR > bodyH * 0.45) bodyR = bodyH * 0.45
                val total = bodyH + 2.0 * head - overlap
                val top = -total / 2.0
                val bodyTop = top + 2.0 * head - overlap
                val headY = top + head
                b.rect(-w / 2.0, bodyTop, w, bodyH, bodyR, BODY)
                b.ellipse(0.0, headY, head, head, BODY)
                // The outline: over the head, then round the body.
                val dy = bodyTop - headY
                var xs = head * head - dy * dy
                if (xs < 0.0) xs = 0.0
                val xi = sqrt(xs)
                val pen = Pen()
                pen.moveTo(-xi, bodyTop)
                pen.arcTo(head, head, true, true, xi, bodyTop)
                pen.lineTo(w / 2.0 - bodyR, bodyTop)
                pen.arcTo(bodyR, bodyR, false, true, w / 2.0, bodyTop + bodyR)
                pen.lineTo(w / 2.0, total / 2.0 - bodyR)
                pen.arcTo(bodyR, bodyR, false, true, w / 2.0 - bodyR, total / 2.0)
                pen.lineTo(-w / 2.0 + bodyR, total / 2.0)
                pen.arcTo(bodyR, bodyR, false, true, -w / 2.0, total / 2.0 - bodyR)
                pen.lineTo(-w / 2.0, bodyTop + bodyR)
                pen.arcTo(bodyR, bodyR, false, true, -w / 2.0 + bodyR, bodyTop)
                pen.close()
                b.outline(pen.points)
                r = b.finish(0.0, bodyTop + bodyH / 2.0, true, 0.0, 0.0)
            }
            NodeShape.BANG -> {
                // bang.ts: the label + 5 and 4 times flowchart.padding, scalloped arcs of 0.15 w.
                val w = bw + 5.0 * p
                val h = bh + 4.0 * p
                val rr = 0.15 * w
                val ox = -w / 2.0
                val oy = -h / 2.0
                val pen = Pen()
                pen.moveTo(ox, oy)
                val steps = doubleArrayOf(
                    0.25, -0.1, 1.0, 0.25, 0.0, 1.0, 0.25, 0.0, 1.0, 0.25, 0.1, 1.0, 0.15, 0.33, 1.0, 0.0, 0.34, 0.8,
                    -0.15, 0.33, 1.0, -0.25, 0.15, 1.0, -0.25, 0.0, 1.0, -0.25, 0.0, 1.0, -0.25, -0.15, 1.0,
                    -0.1, -0.33, 1.0, 0.0, -0.34, 0.8, 0.1, -0.33, 1.0,
                )
                relativeArcs(pen, steps, ox, oy, w, h, rr, rr, false)
                pen.close()
                b.path(pen, BODY)
                b.outline(pen.points)
                r = b.finish(0.0, 0.0, true, 0.0, 0.0)
            }
            NodeShape.CLOUD -> {
                // cloud.ts: the label + flowchart.padding, ten arcs bulging out.
                val w = bw + p
                val h = bh + p
                val ox = -w / 2.0
                val oy = -h / 2.0
                val pen = Pen()
                pen.moveTo(ox, oy)
                cloudArcs(pen, ox, oy, w, h)
                pen.close()
                b.path(pen, BODY)
                b.outline(pen.points)
                r = b.finish(0.0, 0.0, true, 0.0, 0.0)
            }
            NodeShape.TEXT -> {
                // text.ts: the label + flowchart.padding, nothing drawn.
                val w = bw + p
                val h = bh + p
                b.outlineRect(-w / 2.0, -h / 2.0, w, h)
                r = b.finish(0.0, 0.0, true, flat(w), flat(h))
                return box(r, 0.0)
            }
            NodeShape.CARD -> {
                // card.ts under neo: 28 and 24 each side, the top left corner cut by 12.
                val w = bw + 56.0
                val h = bh + 48.0
                val pen = Pen()
                pen.moveTo(-w / 2.0 + 12.0, -h / 2.0)
                pen.lineTo(w / 2.0, -h / 2.0)
                pen.lineTo(w / 2.0, h / 2.0)
                pen.lineTo(-w / 2.0, h / 2.0)
                pen.lineTo(-w / 2.0, -h / 2.0 + 12.0)
                pen.close()
                b.path(pen, BODY)
                b.outline(pen.points)
                r = b.finish(0.0, 0.0, true, flat(w), flat(h))
            }
            NodeShape.LINED_RECTANGLE -> {
                // shadedProcess.ts under neo: 16 and 12 each side and an 8 frame on the left.
                val w = bw + 40.0
                val h = bh + 24.0
                b.rect(-w / 2.0, -h / 2.0, w, h, 0.0, BODY)
                val pen = Pen()
                pen.moveTo(-w / 2.0 + 8.0, -h / 2.0)
                pen.lineTo(-w / 2.0 + 8.0, h / 2.0)
                b.path(pen, LINE)
                b.outlineRect(-w / 2.0, -h / 2.0, w, h)
                r = b.finish(4.0, 0.0, true, flat(w), flat(h))
                return box(r, 0.0)
            }
            NodeShape.SMALL_CIRCLE, NodeShape.FILLED_CIRCLE -> {
                // stateStart.ts / filledCircle.ts: 14 across, filled with the line or border colour.
                val paint = if (node.shape == NodeShape.SMALL_CIRCLE) SOLID_LINE else SOLID_BORDER
                b.ellipse(0.0, 0.0, 7.0, 7.0, paint)
                b.outlineEllipse(0.0, 0.0, 7.0, 7.0)
                r = b.finish(0.0, 0.0, false, 14.0 * 0.6, 14.0 * 0.6)
                return LayoutNodeInput(r.width, r.height, Boundary.ELLIPSE, 0.0, r.geometry)
            }
            NodeShape.FRAMED_CIRCLE -> {
                // stateEnd.ts: 14 across, a ring in the line colour round a dot of radius 5.
                b.ellipse(0.0, 0.0, 7.0, 7.0, ShapePaint(Tokens.MAIN_BKG, Tokens.LINE_COLOR, true))
                b.ellipse(0.0, 0.0, 5.0, 5.0, SOLID_BORDER)
                b.outlineEllipse(0.0, 0.0, 7.0, 7.0)
                r = b.finish(0.0, 0.0, false, 14.0 * 0.6, 14.0 * 0.6)
                return LayoutNodeInput(r.width, r.height, Boundary.ELLIPSE, 0.0, r.geometry)
            }
            NodeShape.FORK -> {
                // forkJoin.ts: a 70 by 10 bar, upright when the diagram flows across.
                val w = if (sideways) 10.0 else 70.0
                val h = if (sideways) 70.0 else 10.0
                b.rect(-w / 2.0, -h / 2.0, w, h, 0.0, SOLID_LINE)
                b.outlineRect(-w / 2.0, -h / 2.0, w, h)
                r = b.finish(0.0, 0.0, false, w - 8.0, h - 8.0)
                return box(r, 0.0)
            }
            NodeShape.HOURGLASS -> {
                // hourglass.ts: 30 by 30, two triangles meeting in the middle.
                val pen = Pen()
                pen.moveTo(-15.0, -15.0)
                pen.lineTo(15.0, -15.0)
                pen.lineTo(-15.0, 15.0)
                pen.lineTo(15.0, 15.0)
                pen.close()
                b.path(pen, BODY)
                b.outline(pen.points)
                // The triangles meet at the centre, which a tap must still hit: hit the box.
                r = b.finish(0.0, 0.0, false, 0.0, 0.0, true)
            }
            NodeShape.BRACE_LEFT, NodeShape.BRACE_RIGHT, NodeShape.BRACES -> {
                // curlyBraceLeft.ts, curlyBraceRight.ts, curlyBraces.ts under neo: 18 and 12 (each
                // side for the right and both), a brace of radius max(5, h / 10) reaching r above
                // and below; the left one's box reaches 10% of the width further left.
                val left = node.shape != NodeShape.BRACE_RIGHT
                val right = node.shape != NodeShape.BRACE_LEFT
                val single = !(left && right)
                val w = if (left && single) bw + 18.0 else bw + 36.0
                val h = if (left && single) bh + 12.0 else bh + 24.0
                var rr = h * 0.1
                if (rr < 5.0) rr = 5.0
                val out = if (single) 0.0 else rr / 4.0
                val pen = Pen()
                if (left) brace(pen, -w / 2.0 - out, h + 2.0 * rr, rr, -1.0)
                if (right) brace(pen, w / 2.0 + out, h + 2.0 * rr, rr, 1.0)
                b.path(pen, LINE)
                val minX = if (left && single) -w / 2.0 - w * 0.1 + rr else -w / 2.0 - rr - out
                val maxX = w / 2.0 + rr + out
                b.outlineRect(minX, -h / 2.0 - rr, maxX - minX, h + 2.0 * rr)
                val labelX = if (left && single) -w / 2.0 + rr + bw / 2.0 else -w / 2.0 + p / 2.0 + bw / 2.0
                r = b.finish(labelX, -h / 2.0 + p / 2.0 + bh / 2.0, true, 0.0, 0.0)
                return box(r, 0.0)
            }
            NodeShape.BOLT -> {
                // lightningBolt.ts: 35 wide, 70 high.
                val w = 35.0
                val hh = 35.0
                val gap = 7.0
                val ox = -w / 2.0
                val oy = -hh
                val pen = Pen()
                pen.moveTo(ox + w, oy)
                pen.lineTo(ox, oy + hh + gap / 2.0)
                pen.lineTo(ox + w - 2.0 * gap, oy + hh + gap / 2.0)
                pen.lineTo(ox, oy + 2.0 * hh)
                pen.lineTo(ox + w, oy + hh - gap / 2.0)
                pen.lineTo(ox + 2.0 * gap, oy + hh - gap / 2.0)
                pen.close()
                b.path(pen, BODY)
                b.outline(pen.points)
                r = b.finish(0.0, 0.0, false, 0.0, 0.0)
            }
            else -> return inputMore(node, labelWidth, labelHeight, theme, bw, bh, b)
        }
        return LayoutNodeInput(r.width, r.height, Boundary.POLYGON, 0.0, r.geometry)
    }

    /**
     * [input] for the shapes from the documents on, with [input]'s widened label size [bw] by [bh] and
     * its builder [b]. Split off because HotSpot never compiles a method of more than 8,000 bytes of
     * bytecode, and the whole of [input] was 10,500 (performance note, docs/research/2026-11-22-performance.md).
     */
    private fun inputMore(
        node: FlowNode,
        labelWidth: Double,
        labelHeight: Double,
        theme: Theme,
        bw: Double,
        bh: Double,
        b: ShapeBuilder,
    ): LayoutNodeInput? {
        val m = theme.metrics
        val p = m.nodePadding
        val r: ShapeResult
        when (node.shape) {
            NodeShape.DOCUMENT, NodeShape.LINED_DOCUMENT -> {
                // waveEdgedRectangle.ts / linedWaveEdgedRect.ts under neo: 16 and 12 each side, a
                // bottom wave of a quarter of the height over 0.8 of a cycle; the lined one is 10%
                // wider with a line down its left.
                val lined = node.shape == NodeShape.LINED_DOCUMENT
                val w = bw + 32.0
                val h = bh + 24.0
                val a = h / 4.0
                val fh = h + a
                val half = if (lined) w / 2.0 + w / 2.0 * 0.1 else w / 2.0
                val shift = -a / 2.0
                val pen = Pen()
                pen.moveTo(-half, fh / 2.0 + shift)
                pen.wave(-half, half, fh / 2.0 + shift, a, 8, false)
                pen.lineTo(half, -fh / 2.0 + shift)
                pen.lineTo(-half, -fh / 2.0 + shift)
                pen.close()
                b.path(pen, BODY)
                if (lined) {
                    val line = Pen()
                    line.moveTo(-w / 2.0, -fh / 2.0 + shift)
                    line.lineTo(-w / 2.0, fh / 2.0 * 1.1 + shift)
                    b.path(line, LINE)
                }
                b.outline(pen.points)
                val labelX = if (lined) -1.0 + w / 40.0 else -1.0
                r = b.finish(labelX, 3.0 - a, true, 0.0, 0.0)
            }
            NodeShape.TAGGED_DOCUMENT -> {
                // taggedWaveEdgedRectangle.ts: flowchart.padding each side, a wave of h / 8, 10% wider,
                // and a folded corner at the bottom right.
                val w = bw + 2.0 * p
                val h = bh + 2.0 * p
                val a = h / 8.0
                val fh = h + a
                val half = w / 2.0 + w / 2.0 * 0.1
                val shift = -a / 2.0
                val pen = Pen()
                pen.moveTo(-half, fh / 2.0 + shift)
                pen.wave(-half, half, fh / 2.0 + shift, a, 8, false)
                pen.lineTo(half, -fh / 2.0 + shift)
                pen.lineTo(-half, -fh / 2.0 + shift)
                pen.close()
                b.path(pen, BODY)
                // The tag, as Mermaid places it: from y + h, y the top less 0.4 of the tag height.
                val tagW = 0.2 * w
                val tagH = 0.2 * h
                val yy = -fh / 2.0 - tagH * 0.4 + h
                val tag = Pen()
                tag.moveTo(half - tagW, yy * 1.3 + shift)
                tag.lineTo(half, yy - tagH + shift)
                tag.lineTo(half, yy * 1.25 + shift)
                tag.close()
                b.path(tag, FILLED)
                b.outline(pen.points)
                r = b.finish(0.0, -a / 2.0, true, 0.0, 0.0)
            }
            NodeShape.DELAY -> {
                // halfRoundedRectangle.ts under neo: 16 and 12 each side, a half circle on the right.
                var lh = bh
                if (lh < 10.0) lh = 10.0
                val h = lh + 24.0
                val rr = h / 2.0
                var c = rr * rr - (bh / 2.0) * (bh / 2.0)
                if (c < 0.0) c = 0.0
                val clearance = rr - sqrt(c)
                var lw = bw
                if (lw < 15.0) lw = 15.0
                val w = lw + clearance * 2.0 + 32.0
                val pen = Pen()
                pen.moveTo(-w / 2.0, -h / 2.0)
                pen.lineTo(w / 2.0 - rr, -h / 2.0)
                pen.arcTo(rr, rr, false, true, w / 2.0 - rr, h / 2.0)
                pen.lineTo(-w / 2.0, h / 2.0)
                pen.close()
                b.path(pen, BODY)
                b.outline(pen.points)
                r = b.finish(0.0, 0.0, true, 0.0, 0.0)
            }
            NodeShape.HORIZONTAL_CYLINDER -> {
                // tiltedCylinder.ts under neo: 12 more height and width, caps ry = h / 2, rx = ry / (2.5 + h / 50).
                val h = bh + 12.0
                val ry = h / 2.0
                val rx = ry / (2.5 + h / 50.0)
                val w = bw + rx + 12.0
                val pen = Pen()
                pen.moveTo(-w / 2.0, h / 2.0)
                pen.arcTo(rx, ry, false, true, -w / 2.0, -h / 2.0)
                pen.lineTo(w / 2.0, -h / 2.0)
                pen.arcTo(rx, ry, false, true, w / 2.0, h / 2.0)
                pen.close()
                b.path(pen, BODY)
                val rim = Pen()
                rim.moveTo(w / 2.0, -h / 2.0)
                rim.arcTo(rx, ry, false, false, w / 2.0, h / 2.0)
                b.path(rim, LINE)
                b.outline(pen.points)
                r = b.finish(-rx, 0.0, true, 0.0, 0.0)
            }
            NodeShape.CURVED_TRAPEZOID -> {
                // curvedTrapezoid.ts under neo: 16 and 12 each side, a point on the left, round on the right.
                var h = bh + 24.0
                if (h < 5.0) h = 5.0
                val rr = h / 2.0
                var c = rr * rr - (bh / 2.0) * (bh / 2.0)
                if (c < 0.0) c = 0.0
                val cap = rr - sqrt(c)
                var side = h / 4.0
                if (cap > side) side = cap
                var w = bw + 32.0 + side * 2.0
                val wide = (bw + 32.0) * 1.25
                if (wide > w) w = wide
                val ox = -w / 2.0
                val oy = -h / 2.0
                val rw = w - rr
                val tw = h / 4.0
                val pen = Pen()
                pen.moveTo(ox + rw, oy)
                pen.lineTo(ox + tw, oy)
                pen.lineTo(ox, oy + h / 2.0)
                pen.lineTo(ox + tw, oy + h)
                pen.lineTo(ox + rw, oy + h)
                pen.arcTo(rr, rr, false, false, ox + rw, oy)
                pen.close()
                b.path(pen, BODY)
                b.outline(pen.points)
                r = b.finish(0.0, 0.0, true, 0.0, 0.0)
            }
            NodeShape.DIVIDED_RECTANGLE -> {
                // dividedRect.ts under neo: 16 more width and height, a band of h / 5 across the top.
                val w = bw + 16.0
                val h = bh + 16.0
                val band = h * 0.2
                val x = -w / 2.0
                val y = -h / 2.0 - band / 2.0
                b.rect(x, y, w, h + band, 0.0, BODY)
                val pen = Pen()
                pen.moveTo(x, y + band)
                pen.lineTo(-x, y + band)
                b.path(pen, LINE)
                b.outlineRect(x, y, w, h + band)
                r = b.finish(x + p / 2.0 + bw / 2.0, y + band + p / 2.0 + bh / 2.0, true, flat(w), flat(h + band))
                return box(r, 0.0)
            }
            NodeShape.TRIANGLE, NodeShape.FLIPPED_TRIANGLE -> {
                // triangle.ts / flippedTriangle.ts: as wide as high, h = the label + 2 × flowchart.padding + its height.
                val up = node.shape == NodeShape.TRIANGLE
                val w = bw + 2.0 * p
                val h = w + bh
                val pen = Pen()
                if (up) {
                    pen.moveTo(-h / 2.0, h / 2.0)
                    pen.lineTo(h / 2.0, h / 2.0)
                    pen.lineTo(0.0, -h / 2.0)
                } else {
                    pen.moveTo(-h / 2.0, -h / 2.0)
                    pen.lineTo(h / 2.0, -h / 2.0)
                    pen.lineTo(0.0, h / 2.0)
                }
                pen.close()
                b.path(pen, BODY)
                b.outline(pen.points)
                val labelY = if (up) h / 2.0 - bh / 2.0 - p / 2.0 else -h / 2.0 + p / 2.0 + bh / 2.0
                r = b.finish(0.0, labelY, true, 0.0, 0.0)
            }
            NodeShape.WINDOW_PANE -> {
                // windowPane.ts under neo: 16 and 12 each side and a 10 band on the top and left.
                val w = bw + 32.0
                val h = bh + 24.0
                val x = -w / 2.0 - 5.0
                val y = -h / 2.0 - 5.0
                b.rect(x, y, w + 10.0, h + 10.0, 0.0, BODY)
                val pen = Pen()
                pen.moveTo(x, y + 10.0)
                pen.lineTo(x + w + 10.0, y + 10.0)
                pen.moveTo(x + 10.0, y)
                pen.lineTo(x + 10.0, y + h + 10.0)
                b.path(pen, LINE)
                b.outlineRect(x, y, w + 10.0, h + 10.0)
                r = b.finish(5.0, 5.0, true, flat(w + 10.0), flat(h + 10.0))
                return box(r, 0.0)
            }
            NodeShape.NOTCHED_PENTAGON -> {
                // trapezoidalPentagon.ts under neo: 16 and 12 each side, the top corners cut.
                val w = bw + 32.0
                val h = bh + 24.0
                val pen = Pen()
                pen.moveTo(-w / 2.0 * 0.8, -h / 2.0)
                pen.lineTo(w / 2.0 * 0.8, -h / 2.0)
                pen.lineTo(w / 2.0, -h / 2.0 * 0.6)
                pen.lineTo(w / 2.0, h / 2.0)
                pen.lineTo(-w / 2.0, h / 2.0)
                pen.lineTo(-w / 2.0, -h / 2.0 * 0.6)
                pen.close()
                b.path(pen, BODY)
                b.outline(pen.points)
                r = b.finish(0.0, 0.0, true, flat(w), flat(h))
            }
            NodeShape.SLOPED_RECTANGLE -> {
                // slopedRect.ts under neo: 16 and 12 each side, the top sloping up by half the height.
                val w = bw + 32.0
                val h = bh + 24.0
                val x = -w / 2.0
                val y = -h / 2.0 + h / 4.0
                val pen = Pen()
                pen.moveTo(x, y)
                pen.lineTo(x, y + h)
                pen.lineTo(x + w, y + h)
                pen.lineTo(x + w, y - h / 2.0)
                pen.close()
                b.path(pen, BODY)
                b.outline(pen.points)
                r = b.finish(-w / 2.0 + p + bw / 2.0, -h / 4.0 + p + bh / 2.0, true, 0.0, 0.0)
            }
            NodeShape.DOCUMENTS -> {
                // multiWaveEdgedRectangle.ts under neo: 16 each side, 36 more height, two sheets 10
                // behind, a wave of a quarter of the height.
                val w = bw + 32.0
                val h = bh + 36.0
                val a = h / 4.0
                val fh = h + a / 2.0
                val x = -w / 2.0
                val y = -fh / 2.0
                val shift = -a / 2.0
                val waveY = y + fh + 10.0
                val lastY = waveY + a * Pen.SIN_TENTHS[8]
                val outer = Pen()
                outer.moveTo(x - 10.0, y + 10.0 + shift)
                outer.lineTo(x - 10.0, waveY + shift)
                outer.wave(x - 10.0, x + w - 10.0, waveY + shift, a, 8, false)
                outer.lineTo(x + w - 10.0, lastY - 10.0 + shift)
                outer.lineTo(x + w, lastY - 10.0 + shift)
                outer.lineTo(x + w, lastY - 20.0 + shift)
                outer.lineTo(x + w + 10.0, lastY - 20.0 + shift)
                outer.lineTo(x + w + 10.0, y - 10.0 + shift)
                outer.lineTo(x + 10.0, y - 10.0 + shift)
                outer.lineTo(x + 10.0, y + shift)
                outer.lineTo(x, y + shift)
                outer.lineTo(x, y + 10.0 + shift)
                outer.close()
                b.path(outer, BODY)
                val inner = Pen()
                inner.moveTo(x, y + 10.0 + shift)
                inner.lineTo(x + w - 10.0, y + 10.0 + shift)
                inner.lineTo(x + w - 10.0, lastY - 10.0 + shift)
                inner.lineTo(x + w, lastY - 10.0 + shift)
                inner.lineTo(x + w, y + shift)
                inner.lineTo(x, y + shift)
                inner.close()
                b.path(inner, FILLED)
                b.outline(outer.points)
                r = b.finish(-10.0, 10.0 - a, true, 0.0, 0.0)
            }
            NodeShape.STACKED_RECTANGLE -> {
                // multiRect.ts under neo: 16 and 12 each side, two rectangles 10 behind.
                val w = bw + 32.0
                val h = bh + 24.0
                val x = -w / 2.0
                val y = -h / 2.0
                val o = 10.0
                val outer = Pen()
                outer.moveTo(x - o, y + o)
                outer.lineTo(x - o, y + h + o)
                outer.lineTo(x + w - o, y + h + o)
                outer.lineTo(x + w - o, y + h)
                outer.lineTo(x + w, y + h)
                outer.lineTo(x + w, y + h - o)
                outer.lineTo(x + w + o, y + h - o)
                outer.lineTo(x + w + o, y - o)
                outer.lineTo(x + o, y - o)
                outer.lineTo(x + o, y)
                outer.lineTo(x, y)
                outer.lineTo(x, y + o)
                outer.close()
                b.path(outer, BODY)
                val inner = Pen()
                inner.moveTo(x, y + o)
                inner.lineTo(x + w - o, y + o)
                inner.lineTo(x + w - o, y + h)
                inner.lineTo(x + w, y + h)
                inner.lineTo(x + w, y)
                inner.lineTo(x, y)
                inner.close()
                b.path(inner, FILLED)
                b.outline(outer.points)
                r = b.finish(-o, o, true, w + 2.0 * o - 2.0 * CORNER - 8.0, h + 2.0 * o - 2.0 * CORNER - 8.0)
            }
            NodeShape.BOW_TIE_RECTANGLE -> {
                // bowTieRect.ts under neo: 16 each side, 12 more height, half ellipses of
                // ry = h / 2, rx = ry / (2.5 + h / 50) at both ends, bulging left.
                val h = bh + 12.0
                val ry = h / 2.0
                val rx = ry / (2.5 + h / 50.0)
                val w = bw + 32.0
                val s = rx / 2.0
                val pen = Pen()
                pen.moveTo(w / 2.0 + s, -h / 2.0)
                pen.lineTo(-w / 2.0 + s, -h / 2.0)
                pen.arcTo(rx, ry, false, false, -w / 2.0 + s, h / 2.0)
                pen.lineTo(w / 2.0 + s, h / 2.0)
                pen.arcTo(rx, ry, false, true, w / 2.0 + s, -h / 2.0)
                pen.close()
                b.path(pen, BODY)
                b.outline(pen.points)
                r = b.finish(0.0, 0.0, true, 0.0, 0.0)
            }
            NodeShape.CROSSED_CIRCLE -> {
                // crossedCircle.ts: radius 30, crossed at 45°.
                val rr = 30.0
                val k = rr * Pen.COS45
                b.ellipse(0.0, 0.0, rr, rr, BODY)
                val pen = Pen()
                pen.moveTo(-k, k)
                pen.lineTo(k, -k)
                pen.moveTo(k, k)
                pen.lineTo(-k, -k)
                b.path(pen, LINE)
                b.outlineEllipse(0.0, 0.0, rr, rr)
                r = b.finish(0.0, 0.0, false, rr * 2.0 * 0.6, rr * 2.0 * 0.6)
                return LayoutNodeInput(r.width, r.height, Boundary.ELLIPSE, 0.0, r.geometry)
            }
            NodeShape.TAGGED_RECTANGLE -> {
                // taggedRect.ts under neo: 16 and 12 each side, a tag a fifth of the height at the bottom right.
                val h = bh + 24.0
                val tag = 0.2 * h
                val w = bw + 32.0
                val x = -w / 2.0
                val y = -h / 2.0
                b.rect(x - tag / 2.0, y, w + tag, h, 0.0, BODY)
                val pen = Pen()
                pen.moveTo(x + w - tag / 2.0, y + h)
                pen.lineTo(x + w + tag / 2.0, y + h)
                pen.lineTo(x + w + tag / 2.0, y + h - tag)
                pen.close()
                b.path(pen, FILLED)
                b.outlineRect(x - tag / 2.0, y, w + tag, h)
                r = b.finish(0.0, 0.0, true, flat(w + tag), flat(h))
                return box(r, 0.0)
            }
            NodeShape.FLAG -> {
                // waveRectangle.ts under neo: 16 each side, 20 more height, waves of h / 8 top and bottom.
                val w = bw + 32.0
                val h = bh + 20.0
                val a = h / 8.0
                val fh = h + 2.0 * a
                // Both waves are `± fh / 2 + a` times the sine of `2π (x + w / 2) / w`.
                val pen = Pen()
                pen.moveTo(-w / 2.0, fh / 2.0)
                pen.wave(-w / 2.0, w / 2.0, fh / 2.0, a, 10, false)
                pen.lineTo(w / 2.0, -fh / 2.0)
                pen.wave(-w / 2.0, w / 2.0, -fh / 2.0, a, 10, true)
                pen.close()
                b.path(pen, BODY)
                b.outline(pen.points)
                r = b.finish(0.0, 0.0, true, 0.0, 0.0)
            }
            NodeShape.STATE, NodeShape.COMPOSITE, NodeShape.NOTE -> {
                // state.ts (a rectangle with corners of 3), composite.ts (the label + flowchart.padding)
                // and note.ts (+ flowchart.padding each side; drawn in the node colours here).
                val w: Double
                val h: Double
                val radius: Double
                when (node.shape) {
                    NodeShape.STATE -> {
                        w = bw + m.rectPaddingX * 2.0
                        h = bh + m.rectPaddingY * 2.0
                        radius = 3.0
                    }
                    NodeShape.COMPOSITE -> {
                        w = bw + p
                        h = bh + p
                        radius = 0.0
                    }
                    else -> {
                        w = bw + 2.0 * p
                        h = bh + 2.0 * p
                        radius = 0.0
                    }
                }
                b.rect(-w / 2.0, -h / 2.0, w, h, radius, BODY)
                b.outlineRect(-w / 2.0, -h / 2.0, w, h)
                r = b.finish(0.0, 0.0, true, flat(w), flat(h))
                return box(r, radius)
            }
            NodeShape.CHOICE -> {
                // choice.ts: a 28 diamond with no label.
                val pen = Pen()
                pen.moveTo(0.0, -14.0)
                pen.lineTo(14.0, 0.0)
                pen.lineTo(0.0, 14.0)
                pen.lineTo(-14.0, 0.0)
                pen.close()
                b.path(pen, BODY)
                b.outline(pen.points)
                r = b.finish(0.0, 0.0, false, 28.0 * 0.6, 28.0 * 0.6)
                return LayoutNodeInput(r.width, r.height, Boundary.DIAMOND, 0.0, r.geometry)
            }
            NodeShape.ANCHOR -> {
                // anchor.ts: a dot of radius 1 with no label.
                b.ellipse(0.0, 0.0, 1.0, 1.0, SOLID_BORDER)
                b.outlineEllipse(0.0, 0.0, 1.0, 1.0)
                r = b.finish(0.0, 0.0, false, 0.0, 0.0)
                return LayoutNodeInput(r.width, r.height, Boundary.ELLIPSE, 0.0, r.geometry)
            }
            NodeShape.ICON -> return assetShape(node, NodeAsset(), labelWidth, labelHeight, theme)
            // The shapes before the documents: input's.
            else -> return null
        }
        return LayoutNodeInput(r.width, r.height, Boundary.POLYGON, 0.0, r.geometry)
    }

    /** A shape whose outline is its bounding box (corners of [radius]): edges are clipped exactly. */
    private fun box(r: ShapeResult, radius: Double): LayoutNodeInput = LayoutNodeInput(r.width, r.height, Boundary.BOX, radius, r.geometry)

    /** Pele's span for a straight side. */
    private fun flat(side: Double): Double = side - 2.0 * CORNER

    /**
     * An icon or image (icon.ts, iconSquare.ts, iconCircle.ts, iconRounded.ts, imageSquare.ts):
     * merfolk does not fetch either, so the icon's or image's place is a box with a cross, framed as
     * `form` says, with the label below it (above with `pos: t`).
     */
    private fun assetShape(node: FlowNode, asset: NodeAsset, labelWidth: Double, labelHeight: Double, theme: Theme): LayoutNodeInput {
        val p = theme.metrics.nodePadding
        val hasLabel = node.label.isNotEmpty()
        val labelGap = if (hasLabel) 8.0 else 0.0
        val bw = if (hasLabel) labelWidth else 0.0
        val bh = if (hasLabel) labelHeight else 0.0
        val topLabel = asset.pos == "t"
        val assetWidth = assetSize(asset.width)
        val assetHeight = assetSize(asset.height)
        val b = ShapeBuilder()
        val frameW: Double
        val frameH: Double
        val frame: Int // 0 none, 1 square, 2 circle, 3 rounded
        val inner: Double
        if (asset.image != null) {
            // imageSquare.ts with an image whose size is unknown (taken as square, 48 when nothing
            // says): w, at least the wrap width with a label, by h; with `constraint: on`, h by h.
            var raw = assetWidth ?: 0.0
            if (hasLabel && theme.metrics.nodeLabelMaxWidth > raw) raw = theme.metrics.nodeLabelMaxWidth
            if (raw <= 0.0) raw = 48.0
            val iw = if (asset.constraint == "on") (assetHeight ?: raw) else raw
            val ih = if (asset.constraint == "on") iw else (assetHeight ?: iw)
            frameW = iw
            frameH = ih
            frame = 1
            inner = 0.0
        } else {
            val iconSize = maxOf(assetHeight ?: 48.0, assetWidth ?: 48.0)
            when (asset.form) {
                "square" -> {
                    frameW = iconSize + p
                    frameH = iconSize + p
                    frame = 1
                }
                "rounded" -> {
                    frameW = iconSize + p
                    frameH = iconSize + p
                    frame = 3
                }
                "circle" -> {
                    // iconCircle.ts: the icon's diagonal + 20 each side.
                    val d = iconSize * SQRT2 + 40.0
                    frameW = d
                    frameH = d
                    frame = 2
                }
                else -> {
                    frameW = iconSize
                    frameH = iconSize
                    frame = 0
                }
            }
            inner = iconSize
        }
        val outerW = if (bw > frameW) bw else frameW
        val outerH = frameH + bh + labelGap
        val frameY = if (topLabel) bh / 2.0 + labelGap / 2.0 else -bh / 2.0 - labelGap / 2.0
        val labelY = if (topLabel) -outerH / 2.0 + bh / 2.0 else outerH / 2.0 - bh / 2.0
        when (frame) {
            1 -> b.rect(-frameW / 2.0, frameY - frameH / 2.0, frameW, frameH, 0.0, BODY)
            2 -> b.ellipse(0.0, frameY, frameW / 2.0, frameH / 2.0, BODY)
            3 -> b.rect(-frameW / 2.0, frameY - frameH / 2.0, frameW, frameH, 5.0, BODY)
            else -> {}
        }
        // The placeholder: a box with a cross where the icon or image would be.
        val pw = if (inner > 0.0) inner else frameW
        val ph = if (inner > 0.0) inner else frameH
        val pen = Pen()
        pen.moveTo(-pw / 2.0, frameY - ph / 2.0)
        pen.lineTo(pw / 2.0, frameY - ph / 2.0)
        pen.lineTo(pw / 2.0, frameY + ph / 2.0)
        pen.lineTo(-pw / 2.0, frameY + ph / 2.0)
        pen.close()
        pen.moveTo(-pw / 2.0, frameY - ph / 2.0)
        pen.lineTo(pw / 2.0, frameY + ph / 2.0)
        pen.moveTo(pw / 2.0, frameY - ph / 2.0)
        pen.lineTo(-pw / 2.0, frameY + ph / 2.0)
        b.path(pen, LINE)
        b.outlineRect(-outerW / 2.0, -outerH / 2.0, outerW, outerH)
        val r = b.finish(0.0, labelY, hasLabel, 0.0, 0.0)
        return LayoutNodeInput(r.width, r.height, Boundary.BOX, 0.0, r.geometry)
    }

    /** √2. */
    private const val SQRT2: Double = 1.4142135623730951

    /** The largest icon or image size (`w`, `h`) merfolk draws: well inside the layout's 1e6 limit. */
    private const val MAX_ASSET_SIZE: Double = 10000.0

    /**
     * Shape data's `w` or `h` as drawn: unset when not finite, otherwise clamped to 0 through
     * [MAX_ASSET_SIZE]. Mermaid takes any number (a negative size draws the label outside the node;
     * a huge one cannot be laid out), so merfolk draws within these bounds and the model keeps the
     * number as written.
     */
    private fun assetSize(v: Double?): Double? {
        if (v == null || !v.isFinite()) return null
        if (v < 0.0) return 0.0
        if (v > MAX_ASSET_SIZE) return MAX_ASSET_SIZE
        return v
    }

    /**
     * Relative arcs as bang.ts writes them: each step is (dx in widths, dy in heights, radius
     * factor), all with the same flags, from the pen's current point.
     */
    private fun relativeArcs(pen: Pen, steps: DoubleArray, ox: Double, oy: Double, w: Double, h: Double, rx: Double, ry: Double, sweep: Boolean) {
        var x = ox
        var y = oy
        var i = 0
        while (i + 2 < steps.size) {
            x += steps[i] * w
            y += steps[i + 1] * h
            pen.arcTo(rx * steps[i + 2], ry * steps[i + 2], false, sweep, x, y)
            i += 3
        }
    }

    /** cloud.ts's ten arcs (each relative to the last point, some in widths where Mermaid writes w for h). */
    private fun cloudArcs(pen: Pen, ox: Double, oy: Double, w: Double, h: Double) {
        val r1 = 0.15 * w
        val r2 = 0.25 * w
        val r3 = 0.35 * w
        val r4 = 0.2 * w
        var x = ox
        var y = oy
        x += w * 0.25
        y += -w * 0.1
        pen.arcTo(r1, r1, false, true, x, y)
        x += w * 0.4
        y += -w * 0.1
        pen.arcTo(r3, r3, false, true, x, y)
        x += w * 0.35
        y += w * 0.2
        pen.arcTo(r2, r2, false, true, x, y)
        x += w * 0.15
        y += h * 0.35
        pen.arcTo(r1, r1, false, true, x, y)
        x += -w * 0.15
        y += h * 0.65
        pen.arcTo(r4, r4, false, true, x, y)
        x += -w * 0.25
        y += w * 0.15
        pen.arcTo(r2, r1, false, true, x, y)
        x += -w * 0.5
        pen.arcTo(r3, r3, false, true, x, y)
        x += -w * 0.25
        y += -w * 0.15
        pen.arcTo(r1, r1, false, true, x, y)
        x += -w * 0.1
        y += -h * 0.35
        pen.arcTo(r1, r1, false, true, x, y)
        x += w * 0.1
        y += -h * 0.65
        pen.arcTo(r4, r4, false, true, x, y)
    }

    /**
     * A curly brace down the side at [x], [h] high: its hooks turn towards the label, its point
     * [r] away from it ([dir] -1 on the left, 1 on the right).
     */
    private fun brace(pen: Pen, x: Double, h: Double, r: Double, dir: Double) {
        val top = -h / 2.0
        val bottom = h / 2.0
        val k = r * Pen.KAPPA
        pen.moveTo(x - dir * r, top)
        pen.cubicTo(x - dir * r + dir * k, top, x, top + r - k, x, top + r)
        pen.lineTo(x, -r)
        pen.cubicTo(x, -r + k, x + dir * r - dir * k, 0.0, x + dir * r, 0.0)
        pen.cubicTo(x + dir * r - dir * k, 0.0, x, r - k, x, r)
        pen.lineTo(x, bottom - r)
        pen.cubicTo(x, bottom - r + k, x - dir * r + dir * k, bottom, x - dir * r, bottom)
    }

    /** A full ellipse as four quarter curves, clockwise from the top. */
    internal fun ellipsePath(pen: Pen, cx: Double, cy: Double, rx: Double, ry: Double) {
        val kx = rx * Pen.KAPPA
        val ky = ry * Pen.KAPPA
        pen.moveTo(cx, cy - ry)
        pen.cubicTo(cx + kx, cy - ry, cx + rx, cy - ky, cx + rx, cy)
        pen.cubicTo(cx + rx, cy + ky, cx + kx, cy + ry, cx, cy + ry)
        pen.cubicTo(cx - kx, cy + ry, cx - rx, cy + ky, cx - rx, cy)
        pen.cubicTo(cx - rx, cy - ky, cx - kx, cy - ry, cx, cy - ry)
        pen.close()
    }

    /** [part] moved by ([dx], [dy]). */
    internal fun shift(part: ShapePart, dx: Double, dy: Double): ShapePart = when (part) {
        is ShapePart.Ellipse -> ShapePart.Ellipse(part.centerX + dx, part.centerY + dy, part.radiusX, part.radiusY, part.paint)
        is ShapePart.Rect -> ShapePart.Rect(part.x + dx, part.y + dy, part.width, part.height, part.cornerRadius, part.paint)
        is ShapePart.Path -> ShapePart.Path(shiftCommands(part.commands, dx, dy), part.paint)
    }

    /** Path commands moved by ([dx], [dy]). */
    public fun shiftCommands(commands: List<PathCommand>, dx: Double, dy: Double): List<PathCommand> {
        val out = ArrayList<PathCommand>(commands.size)
        for (c in commands) {
            out.add(
                when (c) {
                    is PathCommand.MoveTo -> PathCommand.MoveTo(c.x + dx, c.y + dy)
                    is PathCommand.LineTo -> PathCommand.LineTo(c.x + dx, c.y + dy)
                    is PathCommand.CubicTo -> PathCommand.CubicTo(c.x1 + dx, c.y1 + dy, c.x2 + dx, c.y2 + dy, c.x + dx, c.y + dy)
                    PathCommand.Close -> PathCommand.Close
                },
            )
        }
        return out
    }

}
