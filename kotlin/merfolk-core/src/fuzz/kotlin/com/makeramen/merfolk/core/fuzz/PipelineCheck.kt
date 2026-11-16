package com.makeramen.merfolk.core.fuzz

import com.makeramen.merfolk.core.Box
import com.makeramen.merfolk.core.ColorRef
import com.makeramen.merfolk.core.Diagnostic
import com.makeramen.merfolk.core.DiagnosticCode
import com.makeramen.merfolk.core.DrawOp
import com.makeramen.merfolk.core.ElementKind
import com.makeramen.merfolk.core.FlowchartModel
import com.makeramen.merfolk.core.HitShape
import com.makeramen.merfolk.core.Limits
import com.makeramen.merfolk.core.Merfolk
import com.makeramen.merfolk.core.ParseMode
import com.makeramen.merfolk.core.ParseResult
import com.makeramen.merfolk.core.PathCommand
import com.makeramen.merfolk.core.Point
import com.makeramen.merfolk.core.Scene
import com.makeramen.merfolk.core.SourceRange
import com.makeramen.merfolk.core.Stroke
import com.makeramen.merfolk.core.TestTextMeasurer

// The checks every fuzz input goes through, shared by both fuzz targets. Port changes line by line to
// swift/Fuzz/MerfolkFuzz/PipelineCheck.swift.
//
// One input runs the whole pipeline: parse in strict and lenient mode, then (for each model) measure
// with the test measurer, lay out, build the scene, and hit test at a few points. It runs twice and
// the two runs must agree exactly. Any failed check throws FuzzFinding, which Jazzer reports as a
// finding and saves the input for.

/** A broken invariant. Jazzer saves the input that caused it. */
internal class FuzzFinding(message: String) : AssertionError(message)

internal object PipelineCheck {
    /** Generous: the slowest input in the corpus takes about 50 ms for a whole run under Jazzer. */
    const val MAX_MILLIS_PER_RUN = 2_000L

    private val defaultMerfolk = Merfolk()

    /** Small limits, so the node, edge and length limits are reached by small inputs too. */
    private val tightMerfolk = Merfolk(Limits(maxSourceLength = 400, maxNodes = 6, maxEdges = 4))

    private val points = doubleArrayOf(-1.0, 0.0, 0.5, 1.0, 7.25, 40.0, 100.0)

    fun check(source: String) {
        val start = System.nanoTime()
        val first = run(source)
        val millis = (System.nanoTime() - start) / 1_000_000
        if (millis > MAX_MILLIS_PER_RUN) fail("one run took $millis ms (limit $MAX_MILLIS_PER_RUN)", source)
        val second = run(source)
        if (first != second) fail("two runs differ:\n--- first\n$first\n--- second\n$second", source)
    }

    /** Runs the pipeline once and returns a dump of everything it produced, for the determinism check. */
    private fun run(source: String): String {
        val out = StringBuilder()
        val strict = defaultMerfolk.parse(source, ParseMode.STRICT)
        val lenient = defaultMerfolk.parse(source, ParseMode.LENIENT)
        checkParse(source, strict, "strict", out)
        checkParse(source, lenient, "lenient", out)
        val strictModel = strict.model
        if (strict.hasErrors != (strictModel == null)) fail("strict mode: hasErrors=${strict.hasErrors} but model ${if (strictModel == null) "null" else "present"}", source)
        if (strictModel != null && strictModel != lenient.model) fail("strict model differs from the lenient model without errors", source)
        (lenient.model as FlowchartModel?)?.let { scene(source, defaultMerfolk, it, out) }

        val tight = tightMerfolk.parse(source, ParseMode.LENIENT)
        checkParse(source, tight, "tight", out)
        val tightModel = tight.model as FlowchartModel?
        if (tightModel != null) {
            if (tightModel.nodes.size > tightMerfolk.limits.maxNodes) fail("tight: ${tightModel.nodes.size} nodes over the limit", source)
            if (tightModel.edges.size > tightMerfolk.limits.maxEdges) fail("tight: ${tightModel.edges.size} edges over the limit", source)
            scene(source, tightMerfolk, tightModel, out)
        }
        return out.toString()
    }

    private fun checkParse(source: String, result: ParseResult, what: String, out: StringBuilder) {
        for (d in result.diagnostics) {
            if (d.code == DiagnosticCode.INTERNAL_ERROR) fail("$what: internal error: ${d.message}", source)
            checkRange(source, d.range, "$what: diagnostic ${d.code}")
        }
        for (s in result.statements) checkRange(source, s.range, "$what: statement")
        val model = result.model as FlowchartModel?
        if (model != null) {
            val ids = HashSet<String>()
            for (n in model.nodes) {
                if (!ids.add(n.elementId)) fail("$what: duplicate node ${n.elementId}", source)
                checkRange(source, n.range, "$what: node ${n.elementId}")
            }
            for (e in model.edges) {
                if (!ids.add(e.elementId)) fail("$what: duplicate edge ${e.elementId}", source)
                if (e.length !in 1..10) fail("$what: edge ${e.elementId} has length ${e.length}", source)
                checkRange(source, e.range, "$what: edge ${e.elementId}")
            }
        }
        out.append(what).append(": ").append(result.diagnostics.joinToString { describe(it) }).append('\n')
        out.append(result.statements.joinToString()).append('\n')
        out.append(model?.toString() ?: "no model").append('\n')
    }

    private fun describe(d: Diagnostic): String = "${d.code} ${d.severity} ${d.message} ${d.range}"

    private fun checkRange(source: String, r: SourceRange, what: String) {
        if (r.start < 0 || r.end < r.start || r.end > source.length) fail("$what: range ${r.start}..${r.end} outside 0..${source.length}", source)
        if (r.startLine < 1 || r.startColumn < 1 || r.endLine < r.startLine || r.endColumn < 1) fail("$what: bad line or column in $r", source)
    }

    private fun scene(source: String, merfolk: Merfolk, model: FlowchartModel, out: StringBuilder) {
        val result = merfolk.scene(model, TestTextMeasurer())
        for (d in result.diagnostics) {
            if (d.code == DiagnosticCode.INTERNAL_ERROR) fail("scene: internal error: ${d.message}", source)
        }
        val scene = result.scene
        if (scene == null) {
            // A diagram too large to lay out is an MF3006 error, not a finding.
            val d = result.diagnostics.singleOrNull()
            if (d == null || d.code != DiagnosticCode.TOO_LARGE_TO_LAY_OUT) fail("scene: no scene and diagnostics ${result.diagnostics}", source)
            checkRange(source, d.range, "scene: diagnostic ${d.code}")
            out.append("scene: ").append(describe(d)).append('\n')
            return
        }
        val dump = Dump(source)
        dump.scene(scene)
        out.append(dump.out).append('\n')

        val ids = HashSet<String>()
        for (el in scene.elements) {
            if (!ids.add(el.id)) fail("scene: duplicate element id ${el.id}", source)
        }
        if (scene.elements.size != model.nodes.size + model.edges.size) {
            fail("scene: ${scene.elements.size} elements for ${model.nodes.size} nodes and ${model.edges.size} edges", source)
        }
        for (op in scene.ops) {
            val group = op as? DrawOp.Group ?: fail("scene: top-level op is not a group", source)
            if (group.elementId !in ids) fail("scene: group for unknown element ${group.elementId}", source)
        }

        // Hit testing: fixed points, each node's centre (which must hit that node: nodes do not
        // overlap), and points that are not numbers.
        for (x in points) for (y in points) out.append(scene.hitTest(x * scene.width / 100.0, y * scene.height / 100.0, 4.0)).append(' ')
        for (el in scene.elements) {
            if (el.kind != ElementKind.NODE) continue
            val cx = el.bounds.x + el.bounds.width / 2.0
            val cy = el.bounds.y + el.bounds.height / 2.0
            val hit = scene.hitTest(cx, cy, 0.0)
            if (hit != el.id) fail("hit test at the centre of ${el.id} ($cx, $cy) returned $hit", source)
        }
        out.append(scene.hitTest(Double.NaN, 1.0, 4.0)).append(' ')
        out.append(scene.hitTest(1.0, 1.0, Double.NaN)).append(' ')
        out.append(scene.hitTest(Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY)).append('\n')
    }

    fun fail(message: String, source: String): Nothing {
        throw FuzzFinding("$message\n--- input (${source.length} UTF-16 units): ${escape(source.take(2_000))}")
    }

    fun escape(s: String): String {
        val sb = StringBuilder()
        for (c in s) {
            when {
                c == '\n' -> sb.append("\\n")
                c == '\r' -> sb.append("\\r")
                c == '\t' -> sb.append("\\t")
                c < ' ' || c in '\u007f'..'\u009f' || Character.isSurrogate(c) -> sb.append("\\u").append(String.format("%04x", c.code))
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    /** Writes every number exactly and checks that it is finite. */
    private class Dump(val source: String) {
        val out = StringBuilder()

        fun num(v: Double, what: String) {
            if (!v.isFinite()) fail("scene: $what is $v", source)
            out.append(v).append(' ')
        }

        fun scene(s: Scene) {
            num(s.width, "width")
            num(s.height, "height")
            if (s.width < 0.0 || s.height < 0.0) fail("scene: negative size ${s.width} x ${s.height}", source)
            for (e in s.light.entries) out.append(e.name).append('=').append(e.color.hex()).append(' ')
            for (e in s.dark.entries) out.append(e.name).append('=').append(e.color.hex()).append(' ')
            out.append('\n')
            for (op in s.ops) op(op)
            for (el in s.elements) {
                out.append(el.id).append(' ').append(el.kind).append(' ')
                box(el.bounds, "${el.id} bounds")
                hitShape(el.hitShape, el.id)
                el.labelBounds?.let { box(it, "${el.id} label bounds") }
                out.append(el.accessibilityLabel).append(' ').append(el.accessibilityOrder).append(' ').append(el.parent).append(' ').append(el.sourceRange).append('\n')
            }
            out.append(s.report.adaptations).append(' ').append(s.report.measurerFallback).append('\n')
        }

        fun op(op: DrawOp) {
            when (op) {
                is DrawOp.Group -> {
                    out.append("group ").append(op.elementId).append('\n')
                    for (child in op.ops) op(child)
                }
                is DrawOp.Path -> {
                    out.append("path ")
                    for (c in op.commands) {
                        when (c) {
                            is PathCommand.MoveTo -> { out.append("M "); num(c.x, "path x"); num(c.y, "path y") }
                            is PathCommand.LineTo -> { out.append("L "); num(c.x, "path x"); num(c.y, "path y") }
                            PathCommand.Close -> out.append("Z ")
                        }
                    }
                    paint(op.fill, op.stroke)
                }
                is DrawOp.Rect -> {
                    out.append("rect ")
                    num(op.x, "rect x"); num(op.y, "rect y"); num(op.width, "rect width"); num(op.height, "rect height"); num(op.cornerRadius, "rect corner radius")
                    paint(op.fill, op.stroke)
                }
                is DrawOp.Ellipse -> {
                    out.append("ellipse ")
                    num(op.centerX, "ellipse x"); num(op.centerY, "ellipse y"); num(op.radiusX, "ellipse radius"); num(op.radiusY, "ellipse radius")
                    paint(op.fill, op.stroke)
                }
                is DrawOp.Text -> {
                    out.append("text ").append(op.text).append(' ').append(op.weight).append(' ')
                    num(op.size, "text size")
                    color(op.color)
                    box(op.box, "text box")
                    for (line in op.lines) {
                        if (line.start < 0 || line.end < line.start || line.end > op.text.length) fail("scene: text line ${line.start}..${line.end} outside the text", source)
                        out.append(line.start).append(' ').append(line.end).append(' ')
                        num(line.x, "line x"); num(line.baseline, "line baseline"); num(line.width, "line width")
                    }
                }
            }
            out.append('\n')
        }

        fun paint(fill: ColorRef?, stroke: Stroke?) {
            color(fill)
            if (stroke != null) {
                color(stroke.color)
                num(stroke.width, "stroke width")
                for (d in stroke.dash) num(d, "dash")
            }
        }

        fun color(c: ColorRef?) {
            when (c) {
                null -> out.append("- ")
                is ColorRef.Token -> out.append(c.name).append(' ')
                is ColorRef.Literal -> out.append(c.color.hex()).append(' ')
            }
        }

        fun box(b: Box, what: String) {
            num(b.x, what); num(b.y, what); num(b.width, what); num(b.height, what)
            if (b.width < 0.0 || b.height < 0.0) fail("scene: $what has a negative size", source)
        }

        fun points(list: List<Point>, what: String) {
            for (p in list) { num(p.x, what); num(p.y, what) }
        }

        fun hitShape(h: HitShape, id: String) {
            when (h) {
                is HitShape.RoundedRect -> { out.append("rr "); box(h.box, "$id hit box"); num(h.cornerRadius, "$id hit radius") }
                is HitShape.Ellipse -> { out.append("el "); num(h.centerX, id); num(h.centerY, id); num(h.radiusX, id); num(h.radiusY, id) }
                is HitShape.Polygon -> { out.append("pg "); points(h.points, "$id hit polygon") }
                is HitShape.Polyline -> {
                    out.append("pl ")
                    if (h.points.size < 2) fail("scene: $id hit polyline has ${h.points.size} points", source)
                    points(h.points, "$id hit polyline"); num(h.halfWidth, "$id hit half width")
                }
            }
        }
    }
}
