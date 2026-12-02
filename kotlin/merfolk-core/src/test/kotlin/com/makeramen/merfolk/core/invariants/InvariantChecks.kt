package com.makeramen.merfolk.core.invariants

import com.makeramen.merfolk.core.Box
import com.makeramen.merfolk.core.ColorRef
import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.DrawOp
import com.makeramen.merfolk.core.ElementKind
import com.makeramen.merfolk.core.HitShape
import com.makeramen.merfolk.core.HitTest
import com.makeramen.merfolk.core.LayoutPolicy
import com.makeramen.merfolk.core.Merfolk
import com.makeramen.merfolk.core.ParseMode
import com.makeramen.merfolk.core.ParseResult
import com.makeramen.merfolk.core.PathCommand
import com.makeramen.merfolk.core.Point
import com.makeramen.merfolk.core.Scene
import com.makeramen.merfolk.core.SceneElement
import com.makeramen.merfolk.core.SceneResult
import com.makeramen.merfolk.core.Severity
import com.makeramen.merfolk.core.Stroke
import com.makeramen.merfolk.core.TestTextMeasurer
import com.makeramen.merfolk.core.Theme
import com.makeramen.merfolk.core.Viewport
import com.makeramen.merfolk.core.AdaptationDecision
import com.makeramen.merfolk.core.conformance.Json
import com.makeramen.merfolk.core.conformance.JsonObject
import com.makeramen.merfolk.core.conformance.SceneJson

// Helpers for the invariant tests: one source run through the pipeline (cached), and the geometry
// the checks share. Port changes line by line to swift/Tests/MerfolkCoreTests/Invariants/InvariantChecks.swift.

/** One generated source and what the pipeline makes of it, each stage built once on first use. */
internal class InvariantCase(val family: InvariantFamily, val index: Int, val source: String) {
    val parse: ParseResult by lazy { Merfolk().parse(source, ParseMode.LENIENT) }

    val model: DiagramModel? get() = parse.model

    val authoredResult: SceneResult by lazy { scene() }

    /** The scene as authored; null (and a failure in the scene check) when there is none. */
    val authored: Scene? get() = authoredResult.scene

    /** Fitted to a phone: the adaptive planner for a 358-point content width. */
    val phoneResult: SceneResult by lazy { scene(PHONE, LayoutPolicy.ADAPTIVE) }

    fun scene(
        viewport: Viewport = Viewport.UNBOUNDED,
        policy: LayoutPolicy = LayoutPolicy.AS_AUTHORED,
        prior: AdaptationDecision? = null,
        theme: Theme = Theme.NEO_LITE,
        merfolk: Merfolk = Merfolk(),
    ): SceneResult {
        val m = model ?: return SceneResult(null, parse.diagnostics)
        return merfolk.scene(m, TestTextMeasurer(), theme = theme, viewport = viewport, policy = policy, prior = prior)
    }

    /** A short name for failure messages: the family, the index and the source. */
    fun describe(): String {
        val offset = InvariantSources.offset
        return "${family.name} #$index" + (if (offset != 0) " (MERFOLK_INVARIANT_OFFSET=$offset)" else "") + ":\n$source"
    }

    override fun toString(): String = "${family.name} #$index"

    companion object {
        /** A phone's content width, as the fuzzers and the phone-fit fixtures use. */
        val PHONE = Viewport(com.makeramen.merfolk.core.WidthClass.of(358.0))
    }
}

/** Collects failures, so one test reports every broken case at once (up to a cap). */
internal class Failures(val what: String) {
    private val messages = ArrayList<String>()
    var count = 0
        private set

    /** Put before each message: what the case was checked under (the phone-fit invariants' width). */
    var context = ""

    fun add(case: InvariantCase, message: String) {
        count++
        if (messages.size < MAX_MESSAGES) messages.add("$context$message\n  in ${case.describe().replace("\n", "\n    ")}")
    }

    fun check(case: InvariantCase, ok: Boolean, message: () -> String) {
        if (!ok) add(case, message())
    }

    private companion object {
        /** How many failures a test lists: 12, or the `MERFOLK_INVARIANT_MESSAGES` environment variable. */
        val MAX_MESSAGES = System.getenv("MERFOLK_INVARIANT_MESSAGES")?.toIntOrNull() ?: 12
    }

    fun assertNone() {
        if (count == 0) return
        throw AssertionError("$what: $count failure(s); the first ${messages.size}:\n\n" + messages.joinToString("\n\n"))
    }
}

internal object InvariantChecks {
    const val EPS = 1e-6

    /** Every op of the scene, groups opened, the sticky header's and column's too. */
    fun allOps(scene: Scene): List<DrawOp> {
        val out = ArrayList<DrawOp>()
        fun walk(op: DrawOp) {
            out.add(op)
            if (op is DrawOp.Group) for (child in op.ops) walk(child)
        }
        for (op in scene.ops) walk(op)
        scene.stickyHeader?.let { for (op in it.ops) walk(op) }
        scene.stickyColumn?.let {
            for (op in it.ops) walk(op)
            for (op in it.corner) walk(op)
        }
        return out
    }

    /** Every number an op draws with, named for the message. */
    fun numbers(op: DrawOp, out: (Double, String) -> Unit) {
        fun stroke(s: Stroke?) {
            if (s == null) return
            out(s.width, "stroke width")
            for (d in s.dash) out(d, "dash")
            val g = s.gradient ?: return
            out(g.x1, "gradient"); out(g.y1, "gradient"); out(g.x2, "gradient"); out(g.y2, "gradient")
        }
        when (op) {
            is DrawOp.Group -> {}
            is DrawOp.Path -> {
                for (c in op.commands) {
                    when (c) {
                        is PathCommand.MoveTo -> { out(c.x, "path x"); out(c.y, "path y") }
                        is PathCommand.LineTo -> { out(c.x, "path x"); out(c.y, "path y") }
                        is PathCommand.CubicTo -> {
                            out(c.x1, "path x"); out(c.y1, "path y"); out(c.x2, "path x"); out(c.y2, "path y"); out(c.x, "path x"); out(c.y, "path y")
                        }
                        PathCommand.Close -> {}
                    }
                }
                stroke(op.stroke)
            }
            is DrawOp.Rect -> {
                out(op.x, "rect x"); out(op.y, "rect y"); out(op.width, "rect width"); out(op.height, "rect height"); out(op.cornerRadius, "rect radius")
                stroke(op.stroke)
            }
            is DrawOp.Ellipse -> {
                out(op.centerX, "ellipse x"); out(op.centerY, "ellipse y"); out(op.radiusX, "ellipse rx"); out(op.radiusY, "ellipse ry")
                stroke(op.stroke)
            }
            is DrawOp.Text -> {
                out(op.size, "text size")
                box(op.box, "text box", out)
                for (line in op.lines) { out(line.x, "line x"); out(line.baseline, "line baseline"); out(line.width, "line width") }
                op.rotation?.let { out(it.degrees, "rotation"); out(it.pivotX, "pivot x"); out(it.pivotY, "pivot y") }
            }
        }
    }

    fun box(b: Box, what: String, out: (Double, String) -> Unit) {
        out(b.x, "$what x"); out(b.y, "$what y"); out(b.width, "$what width"); out(b.height, "$what height")
    }

    fun hitShapeNumbers(h: HitShape, out: (Double, String) -> Unit) {
        when (h) {
            is HitShape.RoundedRect -> { box(h.box, "hit box", out); out(h.cornerRadius, "hit radius") }
            is HitShape.Ellipse -> { out(h.centerX, "hit x"); out(h.centerY, "hit y"); out(h.radiusX, "hit rx"); out(h.radiusY, "hit ry") }
            is HitShape.Polygon -> for (p in h.points) { out(p.x, "hit x"); out(p.y, "hit y") }
            is HitShape.Polyline -> { for (p in h.points) { out(p.x, "hit x"); out(p.y, "hit y") }; out(h.halfWidth, "hit half width") }
        }
    }

    /** The colour references of an op. */
    fun colors(op: DrawOp): List<ColorRef> {
        val out = ArrayList<ColorRef>()
        fun stroke(s: Stroke?) {
            if (s == null) return
            out.add(s.color)
            s.gradient?.let { out.add(it.from); out.add(it.to) }
        }
        when (op) {
            is DrawOp.Group -> {}
            is DrawOp.Path -> { op.fill?.let { out.add(it) }; stroke(op.stroke) }
            is DrawOp.Rect -> { op.fill?.let { out.add(it) }; stroke(op.stroke) }
            is DrawOp.Ellipse -> { op.fill?.let { out.add(it) }; stroke(op.stroke) }
            is DrawOp.Text -> out.add(op.color)
        }
        return out
    }

    /** The scene's JSON without its palettes: what a theme's colours must not change. */
    fun geometryJson(scene: Scene): String {
        val json = SceneJson.scene(scene) as JsonObject
        return Json.write(JsonObject(json.members.filterKeys { it != "palettes" }))
    }

    fun sceneJson(scene: Scene): String = Json.write(SceneJson.scene(scene))

    /**
     * A point inside [shape] (on the line, for a polyline): a box's or an ellipse's centre, a polygon's
     * vertex centroid or the centroid of a triangle of its fan that is inside, a polyline's longest
     * segment's middle. Null when none of those is inside (a degenerate shape).
     */
    fun interiorPoint(shape: HitShape): Point? {
        when (shape) {
            is HitShape.RoundedRect -> return Point(shape.box.x + shape.box.width / 2.0, shape.box.y + shape.box.height / 2.0)
            is HitShape.Ellipse -> return Point(shape.centerX, shape.centerY)
            is HitShape.Polygon -> {
                val pts = shape.points
                if (pts.size < 3) return null
                var sx = 0.0
                var sy = 0.0
                for (p in pts) { sx += p.x; sy += p.y }
                val c = Point(sx / pts.size, sy / pts.size)
                if (HitTest.distance(shape, c.x, c.y) < 0.0) return c
                for (i in 1 until pts.size - 1) {
                    val t = Point((pts[0].x + pts[i].x + pts[i + 1].x) / 3.0, (pts[0].y + pts[i].y + pts[i + 1].y) / 3.0)
                    if (HitTest.distance(shape, t.x, t.y) < 0.0) return t
                }
                return null
            }
            is HitShape.Polyline -> {
                val pts = shape.points
                if (pts.isEmpty()) return null
                if (pts.size == 1) return pts[0]
                var best = 0
                var bestLength = -1.0
                for (i in 1 until pts.size) {
                    val dx = pts[i].x - pts[i - 1].x
                    val dy = pts[i].y - pts[i - 1].y
                    val l = dx * dx + dy * dy
                    if (l > bestLength) {
                        bestLength = l
                        best = i
                    }
                }
                return Point((pts[best - 1].x + pts[best].x) / 2.0, (pts[best - 1].y + pts[best].y) / 2.0)
            }
        }
    }

    /**
     * Where [el] stands in hit testing's priority at ([x], [y]), 0 first: a node; an element whose
     * label box holds the point, as hit testing decides it (at a distance of 0 or less: a point an ulp
     * outside, as a line's middle can be at a label starting on the line, is not in it); an edge; a cluster.
     */
    fun tier(el: SceneElement, x: Double, y: Double): Int {
        if (el.kind == ElementKind.NODE) return 0
        val label = el.labelBounds
        if (label != null && HitTest.distance(HitShape.RoundedRect(label, 0.0), x, y) <= 0.0) return 1
        return if (el.kind == ElementKind.EDGE) 2 else 3
    }

    /** How far ([x], [y]) is from [el] as hit testing measures it (negative inside). */
    fun hitDistance(el: SceneElement, x: Double, y: Double): Double {
        var d = HitTest.distance(el.hitShape, x, y)
        val label = el.labelBounds
        if (label != null && el.kind == ElementKind.NODE) {
            val e = HitTest.distance(HitShape.RoundedRect(label, 0.0), x, y)
            if (e < d) d = e
        }
        return d
    }

    /** How far ([x], [y]) is from [el] as hit testing compares elements of [tier]: a node's shape or own label, a label box, an edge's line. */
    fun tierDistance(el: SceneElement, tier: Int, x: Double, y: Double): Double {
        val label = el.labelBounds
        return when (tier) {
            0 -> hitDistance(el, x, y)
            1 -> if (label == null) Double.POSITIVE_INFINITY else HitTest.distance(HitShape.RoundedRect(label, 0.0), x, y)
            else -> HitTest.distance(el.hitShape, x, y)
        }
    }

    /** Do the interiors of [a] and [b] overlap (by more than [eps])? */
    fun overlap(a: Box, b: Box, eps: Double = EPS): Boolean =
        a.x + a.width > b.x + eps && b.x + b.width > a.x + eps && a.y + a.height > b.y + eps && b.y + b.height > a.y + eps

    fun contains(outer: Box, inner: Box, eps: Double = EPS): Boolean =
        inner.x >= outer.x - eps && inner.y >= outer.y - eps &&
            inner.x + inner.width <= outer.x + outer.width + eps && inner.y + inner.height <= outer.y + outer.height + eps

    fun center(b: Box): Point = Point(b.x + b.width / 2.0, b.y + b.height / 2.0)

    /** The box around [shape] (around a polyline's points, not its width). */
    fun shapeBounds(shape: HitShape): Box = when (shape) {
        is HitShape.RoundedRect -> shape.box
        is HitShape.Ellipse -> Box(shape.centerX - shape.radiusX, shape.centerY - shape.radiusY, 2.0 * shape.radiusX, 2.0 * shape.radiusY)
        is HitShape.Polygon -> pointsBounds(shape.points)
        is HitShape.Polyline -> pointsBounds(shape.points)
    }

    fun pointsBounds(points: List<Point>): Box {
        if (points.isEmpty()) return Box(0.0, 0.0, 0.0, 0.0)
        var x0 = points[0].x
        var y0 = points[0].y
        var x1 = x0
        var y1 = y0
        for (p in points) {
            if (p.x < x0) x0 = p.x
            if (p.y < y0) y0 = p.y
            if (p.x > x1) x1 = p.x
            if (p.y > y1) y1 = p.y
        }
        return Box(x0, y0, x1 - x0, y1 - y0)
    }

    /** The end points of an edge's hit polyline, or null when it has fewer than two points. */
    fun ends(el: SceneElement): Pair<Point, Point>? {
        val line = el.hitShape as? HitShape.Polyline ?: return null
        if (line.points.size < 2) return null
        return line.points[0] to line.points[line.points.size - 1]
    }

    /** How far [p] is from [el]'s outline: its hit shape's, or its bounds' when that is nearer. */
    fun outlineDistance(el: SceneElement, p: Point): Double {
        val a = kotlin.math.abs(HitTest.distance(el.hitShape, p.x, p.y))
        val b = kotlin.math.abs(HitTest.distance(HitShape.RoundedRect(el.bounds, 0.0), p.x, p.y))
        return if (a < b) a else b
    }

    /**
     * How far [p] is from the nearest outline among [ops]: a rect's, an ellipse's, a path's (its
     * curves flattened to 16 segments each); infinity when [ops] draw no shape.
     */
    fun drawnOutlineDistance(ops: List<DrawOp>, p: Point): Double {
        var best = Double.POSITIVE_INFINITY
        for (op in ops) {
            val d = when (op) {
                is DrawOp.Rect -> kotlin.math.abs(HitTest.distance(HitShape.RoundedRect(Box(op.x, op.y, op.width, op.height), op.cornerRadius), p.x, p.y))
                is DrawOp.Ellipse -> kotlin.math.abs(HitTest.distance(HitShape.Ellipse(op.centerX, op.centerY, op.radiusX, op.radiusY), p.x, p.y))
                is DrawOp.Path -> pathDistance(op.commands, p)
                else -> Double.POSITIVE_INFINITY
            }
            if (d < best) best = d
        }
        return best
    }

    private fun pathDistance(commands: List<PathCommand>, p: Point): Double {
        var best = Double.POSITIVE_INFINITY
        val line = ArrayList<Point>()
        var start: Point? = null
        fun flush() {
            if (line.size >= 2) best = minOf(best, HitTest.distance(HitShape.Polyline(ArrayList(line), 0.0), p.x, p.y))
            line.clear()
        }
        for (c in commands) {
            when (c) {
                is PathCommand.MoveTo -> {
                    flush()
                    start = Point(c.x, c.y)
                    line.add(Point(c.x, c.y))
                }
                is PathCommand.LineTo -> line.add(Point(c.x, c.y))
                is PathCommand.CubicTo -> {
                    val a = line.lastOrNull() ?: Point(c.x1, c.y1)
                    for (i in 1..16) {
                        val t = i / 16.0
                        val u = 1.0 - t
                        val x = u * u * u * a.x + 3.0 * u * u * t * c.x1 + 3.0 * u * t * t * c.x2 + t * t * t * c.x
                        val y = u * u * u * a.y + 3.0 * u * u * t * c.y1 + 3.0 * u * t * t * c.y2 + t * t * t * c.y
                        line.add(Point(x, y))
                    }
                }
                PathCommand.Close -> {
                    start?.let { line.add(it) }
                    flush()
                    start?.let { line.add(it) }
                }
            }
        }
        flush()
        return best
    }

    /** Diagnostics that are errors. */
    fun errors(result: ParseResult) = result.diagnostics.filter { it.severity == Severity.ERROR }
}
