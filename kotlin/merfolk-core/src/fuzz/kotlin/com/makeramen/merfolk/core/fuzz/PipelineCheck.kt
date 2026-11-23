package com.makeramen.merfolk.core.fuzz

import com.makeramen.merfolk.core.AdaptationDecision
import com.makeramen.merfolk.core.Adaptations
import com.makeramen.merfolk.core.Box
import com.makeramen.merfolk.core.C4Model
import com.makeramen.merfolk.core.ColorRef
import com.makeramen.merfolk.core.DiagramModel
import com.makeramen.merfolk.core.Diagnostic
import com.makeramen.merfolk.core.DiagnosticCode
import com.makeramen.merfolk.core.DrawOp
import com.makeramen.merfolk.core.EdgeStroke
import com.makeramen.merfolk.core.ElementKind
import com.makeramen.merfolk.core.FlowCluster
import com.makeramen.merfolk.core.FlowDirection
import com.makeramen.merfolk.core.FlowNode
import com.makeramen.merfolk.core.FlowchartModel
import com.makeramen.merfolk.core.GanttModel
import com.makeramen.merfolk.core.HitShape
import com.makeramen.merfolk.core.LayoutPolicy
import com.makeramen.merfolk.core.Limits
import com.makeramen.merfolk.core.Merfolk
import com.makeramen.merfolk.core.ParseMode
import com.makeramen.merfolk.core.ParseResult
import com.makeramen.merfolk.core.PathCommand
import com.makeramen.merfolk.core.Planner
import com.makeramen.merfolk.core.Point
import com.makeramen.merfolk.core.Scene
import com.makeramen.merfolk.core.Severity
import com.makeramen.merfolk.core.SourceRange
import com.makeramen.merfolk.core.Stroke
import com.makeramen.merfolk.core.TestTextMeasurer
import com.makeramen.merfolk.core.Theme
import com.makeramen.merfolk.core.Viewport
import com.makeramen.merfolk.core.WidthClass

// The checks every fuzz input goes through, shared by both fuzz targets. Port changes line by line to
// swift/Fuzz/MerfolkFuzz/PipelineCheck.swift.
//
// One input runs the whole pipeline: parse in strict and lenient mode, then (for each model, of any
// family) measure with the test measurer, lay out, build the scene, and hit test at a few points; the
// default model is also planned adaptively for a phone, and for a narrow width with a flip held while
// streaming (the planner's tier 1; its own invariants are checked for flowcharts). Checks that only
// hold for one family's model say so. It runs twice and
// the two runs must agree exactly. Any failed check throws FuzzFinding, which Jazzer reports as a
// finding and saves the input for.

/** A broken invariant. Jazzer saves the input that caused it. */
internal class FuzzFinding(message: String) : AssertionError(message)

internal object PipelineCheck {
    /** Generous: the slowest input in the corpus takes about 50 ms for a whole run under Jazzer. */
    const val MAX_MILLIS_PER_RUN = 2_000L

    private val defaultMerfolk = Merfolk()

    /** Small limits, so the node, edge, length and subgraph limits are reached by small inputs too. */
    private val tightMerfolk = Merfolk(Limits(maxSourceLength = 400, maxNodes = 6, maxEdges = 4, maxSubgraphDepth = 2, maxSubgraphs = 3))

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
        checkParse(source, strict, "strict", out, defaultMerfolk.limits)
        checkParse(source, lenient, "lenient", out, defaultMerfolk.limits)
        val strictModel = strict.model
        if (strict.hasErrors != (strictModel == null)) fail("strict mode: hasErrors=${strict.hasErrors} but model ${if (strictModel == null) "null" else "present"}", source)
        if (strictModel != null && strictModel != lenient.model) fail("strict model differs from the lenient model without errors", source)
        lenient.model?.let { model ->
            val authored = scene(source, defaultMerfolk, model, out)
            val adapted = scene(source, defaultMerfolk, model, out, PHONE, LayoutPolicy.ADAPTIVE, null, FUZZ_NOW)
            if (authored != null && adapted != null && model is FlowchartModel) checkAdapted(source, model, authored, adapted)
            scene(source, defaultMerfolk, model, out, NARROW_STREAMING, LayoutPolicy.ADAPTIVE, AdaptationDecision.FLIPPED)
        }

        val tight = tightMerfolk.parse(source, ParseMode.LENIENT)
        checkParse(source, tight, "tight", out, tightMerfolk.limits)
        val tightModel = tight.model
        if (tightModel != null) {
            if (tightModel is FlowchartModel) {
                if (tightModel.nodes.size > tightMerfolk.limits.maxNodes) fail("tight: ${tightModel.nodes.size} nodes over the limit", source)
                if (tightModel.edges.size > tightMerfolk.limits.maxEdges) fail("tight: ${tightModel.edges.size} edges over the limit", source)
            }
            scene(source, tightMerfolk, tightModel, out)
        }
        return out.toString()
    }

    private fun checkParse(source: String, result: ParseResult, what: String, out: StringBuilder, limits: Limits) {
        for (d in result.diagnostics) {
            if (d.code == DiagnosticCode.INTERNAL_ERROR) fail("$what: internal error: ${d.message}", source)
            checkRange(source, d.range, "$what: diagnostic ${d.code}")
        }
        for (s in result.statements) checkRange(source, s.range, "$what: statement")
        val model = result.model as? FlowchartModel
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
            checkClusters(source, model, what, limits)
        }
        out.append(what).append(": ").append(result.diagnostics.joinToString { describe(it) }).append('\n')
        out.append(result.statements.joinToString()).append('\n')
        out.append(result.model?.toString() ?: "no model").append('\n')
    }

    /**
     * The cluster invariants the layout relies on: unique ids, no node with a cluster's id, edge ends
     * that exist, parents that exist and agree with `children` both ways, parent chains no deeper than
     * the limit (so no cycle), and no more clusters than the limit.
     */
    private fun checkClusters(source: String, model: FlowchartModel, what: String, limits: Limits) {
        val clusters = HashMap<String, FlowCluster>()
        for (c in model.clusters) {
            if (clusters.put(c.id, c) != null) fail("$what: duplicate cluster ${c.id}", source)
            if (c.elementId != "cluster:" + c.id) fail("$what: cluster ${c.id} has element id ${c.elementId}", source)
            checkRange(source, c.range, "$what: cluster ${c.id}")
        }
        if (model.clusters.size > limits.maxSubgraphs) fail("$what: ${model.clusters.size} clusters over the limit", source)
        val nodes = HashMap<String, FlowNode>()
        for (n in model.nodes) {
            nodes[n.id] = n
            if (clusters.containsKey(n.id)) fail("$what: node and cluster share the id ${n.id}", source)
            val p = n.parent
            if (p != null && clusters[p]?.children?.contains(n.elementId) != true) fail("$what: node ${n.id} is not among its parent's children", source)
        }
        for (e in model.edges) {
            if (!nodes.containsKey(e.from) && !clusters.containsKey(e.from)) fail("$what: edge ${e.elementId} starts nowhere", source)
            if (!nodes.containsKey(e.to) && !clusters.containsKey(e.to)) fail("$what: edge ${e.elementId} ends nowhere", source)
        }
        for (c in model.clusters) {
            var depth = 1
            var p = c.parent
            while (p != null) {
                depth++
                if (depth > limits.maxSubgraphDepth) fail("$what: cluster ${c.id} is nested deeper than ${limits.maxSubgraphDepth}", source)
                val parent = clusters[p] ?: fail("$what: cluster ${c.id} has an unknown parent $p", source)
                p = parent.parent
            }
            val p0 = c.parent
            if (p0 != null && !clusters.getValue(p0).children.contains(c.elementId)) fail("$what: cluster ${c.id} is not among its parent's children", source)
            for (child in c.children) {
                val parent = if (child.startsWith("node:")) nodes[child.removePrefix("node:")]?.parent else clusters[child.removePrefix("cluster:")]?.parent
                if (parent != c.id) fail("$what: child $child of ${c.id} has parent $parent", source)
            }
        }
    }

    private fun describe(d: Diagnostic): String = "${d.code} ${d.severity} ${d.message} ${d.range}"

    private fun checkRange(source: String, r: SourceRange, what: String) {
        if (r.start < 0 || r.end < r.start || r.end > source.length) fail("$what: range ${r.start}..${r.end} outside 0..${source.length}", source)
        if (r.startLine < 1 || r.startColumn < 1 || r.endLine < r.startLine || r.endColumn < 1) fail("$what: bad line or column in $r", source)
    }

    /** A phone's content width, and a narrow one while streaming (a flip held). */
    private val PHONE = Viewport(WidthClass.of(358.0))
    private val NARROW_STREAMING = Viewport(WidthClass.of(200.0), streaming = true)

    /** The host clock for the phone scene: 2024-05-16T12:34:56.789, as the Gantt fixtures record. */
    private const val FUZZ_NOW = 1715862896789.0

    /** What the adaptive plan for [PHONE] must keep, against the authored one. */
    private fun checkAdapted(source: String, model: FlowchartModel, authored: Scene, adapted: Scene) {
        val r = adapted.report
        val budget = PHONE.budget(14.0)
        if (r.fits != (adapted.width <= budget)) fail("adapted: report says fits=${r.fits} at width ${adapted.width}", source)
        if (authored.width <= budget && r.adaptations.isNotEmpty()) fail("adapted: fits as authored but adapted ${r.adaptations}", source)
        if (adapted.width > authored.width + 1.0) fail("adapted: ${adapted.width} wider than authored ${authored.width}", source)
        val flips = Adaptations.FLIP_DIRECTION in r.adaptations
        if (flips && !(model.direction == FlowDirection.LR || model.direction == FlowDirection.RL)) fail("adapted: flipped a ${model.direction} diagram", source)
        if (flips && !r.fits) fail("adapted: flipped but does not fit", source)
        if (r.measureRounds > 2 || r.layouts > 7) fail("adapted: ${r.measureRounds} measure rounds, ${r.layouts} layouts", source)
        if ((Adaptations.WRAP_LABELS in r.adaptations) != (r.wrappedLabels > 0)) fail("adapted: ${r.adaptations} with ${r.wrappedLabels} labels wrapped", source)
        val wrapWidth = r.wrapWidth
        if (Adaptations.NARROW_NODES in r.adaptations && !(wrapWidth != null && wrapWidth < 120.0)) fail("adapted: narrowNodes with wrap width $wrapWidth", source)
        checkOwnDirections(source, model)
    }

    /** Every cluster with its own `direction` is drawn in the same direction on [PHONE] as authored. */
    private fun checkOwnDirections(source: String, model: FlowchartModel) {
        if (model.clusters.none { it.direction != null }) return
        val planner = Planner(Theme.NEO_LITE)
        val authored = planner.run(model, TestTextMeasurer()).planned ?: return
        val adapted = planner.run(model, TestTextMeasurer(), viewport = PHONE, policy = LayoutPolicy.ADAPTIVE).planned ?: return
        for (j in model.clusters.indices) {
            if (model.clusters[j].direction == null) continue
            val a = authored.layout.clusters[j].direction
            val b = adapted.layout.clusters[j].direction
            if (a != b) fail("adapted: cluster ${model.clusters[j].id} drawn $a as authored but $b adapted", source)
        }
    }

    private fun scene(
        source: String,
        merfolk: Merfolk,
        model: DiagramModel,
        out: StringBuilder,
        viewport: Viewport = Viewport.UNBOUNDED,
        policy: LayoutPolicy = LayoutPolicy.AS_AUTHORED,
        prior: AdaptationDecision? = null,
        now: Double? = null,
    ): Scene? {
        val result = merfolk.scene(model, TestTextMeasurer(), viewport = viewport, policy = policy, prior = prior, now = now)
        for (d in result.diagnostics) {
            if (d.code == DiagnosticCode.INTERNAL_ERROR) fail("scene: internal error: ${d.message}", source)
        }
        val scene = result.scene
        // A scene comes with no diagnostics, but a Gantt chart Mermaid cannot schedule (MF2521, a warning)
        // and a Sankey link left out because it closes a loop (MF2681, a warning).
        if (scene != null && result.diagnostics.any { (it.code.code != "MF2521" && it.code.code != "MF2681") || it.severity != Severity.WARNING }) {
            fail("scene: diagnostics ${result.diagnostics} with a scene", source)
        }
        if (scene != null) for (d in result.diagnostics) checkRange(source, d.range, "scene: diagnostic ${d.code}")
        if (scene == null) {
            // A diagram too large to lay out is an MF3006 error, not a finding.
            val d = result.diagnostics.singleOrNull()
            if (d == null || d.code != DiagnosticCode.TOO_LARGE_TO_LAY_OUT) fail("scene: no scene and diagnostics ${result.diagnostics}", source)
            checkRange(source, d.range, "scene: diagnostic ${d.code}")
            out.append("scene: ").append(describe(d)).append('\n')
            return null
        }
        // The flowchart's own checks below need its model; every family gets the rest.
        val flow = model as? FlowchartModel
        val dump = Dump(source, flow?.edges?.filter { it.stroke == EdgeStroke.INVISIBLE }?.map { it.elementId }?.toSet() ?: emptySet())
        dump.scene(scene)
        out.append(dump.out).append('\n')

        val ids = HashSet<String>()
        for (el in scene.elements) {
            if (!ids.add(el.id)) fail("scene: duplicate element id ${el.id}", source)
        }
        // A flowchart: one element per node, edge and cluster, in that order; an invisible link without
        // a label has none (scene choice 12).
        if (flow != null) {
            val listed = flow.edges.filter { it.stroke != EdgeStroke.INVISIBLE || it.label != null }
            val expectedIds = flow.nodes.map { it.elementId } + listed.map { it.elementId } + flow.clusters.map { it.elementId }
            if (scene.elements.map { it.id } != expectedIds) {
                fail("scene: elements ${scene.elements.size} for ${flow.nodes.size} nodes, ${flow.edges.size} edges and ${flow.clusters.size} clusters", source)
            }
        }
        // Reading positions are 0 until the table's size, each once.
        if (scene.elements.map { it.accessibilityOrder }.sorted() != scene.elements.indices.toList()) fail("scene: reading positions are not a permutation", source)
        // Every node and cluster lies inside the cluster it is in.
        val boxes = HashMap<String, Box>()
        for (el in scene.elements) boxes[el.id] = el.bounds
        for (el in scene.elements) {
            val parent = el.parent ?: continue
            val outer = boxes[parent] ?: fail("scene: ${el.id} has an unknown parent $parent", source)
            val b = el.bounds
            val eps = 1e-6
            if (b.x < outer.x - eps || b.y < outer.y - eps || b.x + b.width > outer.x + outer.width + eps || b.y + b.height > outer.y + outer.height + eps) {
                fail("scene: ${el.id} is outside its cluster $parent", source)
            }
        }
        if (model is C4Model) checkC4Texts(source, scene)
        // Every top-level op is an element's group; outside flowcharts a text, an ellipse or a path may
        // stand alone (decoration with no element: a sequence diagram's, pie chart's title, a pie chart's
        // outer circle, a journey's timeline arrow, a quadrant chart's borders), and a Gantt chart's grid,
        // axis, excluded days, today line, title and the bands of Mermaid's section '' are decoration too.
        val gantt = model is GanttModel
        for (op in scene.ops) {
            if (flow == null && (op is DrawOp.Text || op is DrawOp.Ellipse || op is DrawOp.Path)) continue
            if (gantt && op !is DrawOp.Group) continue
            val group = op as? DrawOp.Group ?: fail("scene: top-level op is not a group", source)
            if (group.elementId !in ids) fail("scene: group for unknown element ${group.elementId}", source)
        }

        // Hit testing: fixed points, each flowchart node's centre (which must hit that node: nodes do
        // not overlap), and points that are not numbers.
        for (x in points) for (y in points) out.append(scene.hitTest(x * scene.width / 100.0, y * scene.height / 100.0, 4.0)).append(' ')
        for (el in scene.elements) {
            if (flow == null || el.kind != ElementKind.NODE) continue
            val cx = el.bounds.x + el.bounds.width / 2.0
            val cy = el.bounds.y + el.bounds.height / 2.0
            val hit = scene.hitTest(cx, cy, 0.0)
            if (hit != el.id) fail("hit test at the centre of ${el.id} ($cx, $cy) returned $hit", source)
        }
        out.append(scene.hitTest(Double.NaN, 1.0, 4.0)).append(' ')
        out.append(scene.hitTest(1.0, 1.0, Double.NaN)).append(' ')
        out.append(scene.hitTest(Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY)).append('\n')
        out.append(scene.report.adaptations).append(' ').append(scene.report.decision).append('\n')
        return scene
    }

    /**
     * A C4 diagram's texts: every one on the canvas (which grows on every side to hold them); with rows
     * wrapped for a phone, each boundary's texts inside its box.
     */
    private fun checkC4Texts(source: String, scene: Scene) {
        val eps = 1e-6
        fun inside(b: Box, x: Double, y: Double, w: Double, h: Double): Boolean =
            b.x >= x - eps && b.y >= y - eps && b.x + b.width <= x + w + eps && b.y + b.height <= y + h + eps
        for (op in scene.ops) {
            val inner = if (op is DrawOp.Group) op.ops else listOf(op)
            for (o in inner) {
                if (o is DrawOp.Text && !inside(o.box, 0.0, 0.0, scene.width, scene.height)) {
                    fail("scene: C4 text '${o.text}' ${o.box} is off the ${scene.width} × ${scene.height} canvas", source)
                }
            }
        }
        if (Adaptations.WRAP_ROWS !in scene.report.adaptations) return
        for (el in scene.elements) {
            if (el.kind != ElementKind.CLUSTER) continue
            val label = el.labelBounds ?: continue
            val rect = (el.hitShape as? HitShape.RoundedRect)?.box ?: continue
            if (!inside(label, rect.x, rect.y, rect.width, rect.height)) fail("scene: the texts of ${el.id} $label reach out of its box $rect", source)
        }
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
    private class Dump(val source: String, val invisible: Set<String> = emptySet()) {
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
                            is PathCommand.CubicTo -> {
                                out.append("C "); num(c.x1, "path x"); num(c.y1, "path y"); num(c.x2, "path x"); num(c.y2, "path y")
                                num(c.x, "path x"); num(c.y, "path y")
                            }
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
                val g = stroke.gradient
                if (g != null) {
                    color(g.from)
                    color(g.to)
                    num(g.x1, "gradient x1")
                    num(g.y1, "gradient y1")
                    num(g.x2, "gradient x2")
                    num(g.y2, "gradient y2")
                }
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
                    // An invisible link is hit only on its label: its polyline is empty.
                    if (if (id in invisible) h.points.isNotEmpty() else h.points.size < 2) fail("scene: $id hit polyline has ${h.points.size} points", source)
                    points(h.points, "$id hit polyline"); num(h.halfWidth, "$id hit half width")
                }
            }
        }
    }
}
