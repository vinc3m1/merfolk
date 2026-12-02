package com.makeramen.merfolk.core

import com.makeramen.merfolk.core.layout.pele.PeleLayout
import com.makeramen.merfolk.core.layout.pele.routePath
import kotlin.math.abs

// The requirement diagram's scene: internal. Port changes line by line to RequirementScene.swift.
// Arithmetic and abs only (tools/check-float-ops.sh).
//
// - Boxes are Mermaid 12.2.0's requirementBox shape (rendering-util/rendering-elements/shapes/
//   requirementBox.ts; MIT License, Copyright (c) 2014 - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md)
//   with HTML labels: one label per line, none wrapped (Mermaid gives each its own width plus 50),
//   all Markdown: `<<Requirement>>` (the kind) or `<<Element>>`, the name in bold, then 20 lower the
//   fields that are set, `ID: …`, `Text: …`, `Risk: …`, `Verification: …` (or `Type: …`, `Doc Ref: …`).
//   Each label is placed as Mermaid places it: its top at the lines above it, less half its own height,
//   20 below the box's top less half the box (so the kind sits 20 − h/2 below the top); the kind and
//   the name centred, the fields 10 from the left. The box is the labels' extent plus 20 each way, with
//   a divider under the name when an ID, text, risk or type is set. Colours: each node takes the redux-color palette
//   slot of its place (requirements, then elements: Mermaid's `data-color-id`), `bkgColorArray`
//   fill and `borderColorArray` outline, the shared neo shadow, text in `nodeTextColor`; its own
//   styles (`style`, `classDef`, `:::`, as the database copied them) over those.
// - The layout is the flowchart's (LayoutFlowchart: Pele's compound layout) with Pele's requirement
//   spacing (obsidianmd/pele@3a2f075, src/diagrams/requirement/render.ts: nodes 40 apart, ranks 56,
//   edges 16, ports 20). A relationship to a name that is neither a requirement nor an element is not
//   drawn (Mermaid's renderer fails on it); a name that is both is the requirement, as Mermaid's
//   getData() takes it.
// - Relationships are Pele's routes (`routePath`) as wide as the neo look's `strokeWidth` (2) in
//   `lineColor`; `contains` solid with Mermaid's `requirement_contains_neo` start marker (a circle with
//   a cross, 20 long, along the line from the node it leaves), the others dashed 10, 7 with
//   `requirement_arrow_neo` (an open arrowhead, its 0 0 25 20 viewBox at 20: 16 long) at their end. The
//   label `<<type>>` sits on `requirementEdgeLabelBackground` at the layout's label box.
//
// Adaptive, for a bounded width the diagram does not fit at readable size: a diagram running across is
// drawn running down instead when that is narrower (Adaptations.FLIP_DIRECTION; after that, [prior]
// keeps the turn or turns back by FlipPolicy's rule); then, if it still does not fit, the names and
// fields wrap at the width class less 60 (Adaptations.WRAP_LABELS).

internal object RequirementScene {
    // requirementBox's padding and the gap under the name.
    const val PADDING: Double = 20.0
    const val GAP: Double = 20.0

    // Pele's requirement spacing.
    const val NODE_SPACING: Double = 40.0
    const val RANK_SPACING: Double = 56.0
    const val EDGE_SPACING: Double = 16.0
    const val PORT_SPACING: Double = 20.0

    // The neo relationship line, its dash and its markers' length along the line.
    const val LINE_WIDTH: Double = 2.0
    const val CONTAINS_LENGTH: Double = 20.0
    const val ARROW_LENGTH: Double = 16.0

    const val LABEL_BACKGROUND: String = "requirementEdgeLabelBackground"

    /** Fitted, the narrowest wrap width. */
    private const val MIN_WRAP: Double = 120.0

    /**
     * Declarations read a unit, as elements' styles are found: a declaration copied onto thousands of
     * elements is read in each one's list, about 10 ns a declaration on the API 24 emulator and in the
     * iOS Simulator, a thirtieth of the corpus's median unit (docs/design/2026-12-01-render-limits.md,
     * "Sizing the budget"). Each was stored by the parse first, and charged there ([StoreCharge]); a
     * list not seen before is then resolved at a unit per declaration unlike the one before it.
     */
    private const val DECLARATIONS_READ: Long = 32L

    /** What is drawn: the flowchart model the layout runs on, and each relationship's edge in it (-1 when an end does not exist). */
    class Drawn(val flow: FlowchartModel, val edgeOf: IntArray)

    /** The layout's node id of a requirement or an element (both may have one name). */
    private fun requirementId(name: String): String = "r:$name"

    private fun elementId(name: String): String = "e:$name"

    fun drawn(model: RequirementModel, direction: FlowDirection = model.direction): Drawn {
        val nodes = ArrayList<FlowNode>(model.requirements.size + model.elements.size)
        val requirementNames = HashSet<String>() // lookup only, never iterated
        val elementNames = HashSet<String>() // lookup only, never iterated
        for (r in model.requirements) {
            nodes.add(FlowNode(requirementId(r.name), r.elementId, r.name, NodeShape.RECTANGLE, r.range))
            requirementNames.add(r.name)
        }
        for (e in model.elements) {
            nodes.add(FlowNode(elementId(e.name), e.elementId, e.name, NodeShape.RECTANGLE, e.range))
            elementNames.add(e.name)
        }
        val edges = ArrayList<FlowEdge>(model.relationships.size)
        val edgeOf = IntArray(model.relationships.size)
        for (k in model.relationships.indices) {
            val r = model.relationships[k]
            val from = if (requirementNames.contains(r.source)) requirementId(r.source) else if (elementNames.contains(r.source)) elementId(r.source) else null
            val to = if (requirementNames.contains(r.target)) requirementId(r.target) else if (elementNames.contains(r.target)) elementId(r.target) else null
            if (from == null || to == null) {
                edgeOf[k] = -1
                continue
            }
            edgeOf[k] = edges.size
            val stroke = if (r.type == "contains") EdgeStroke.SOLID else EdgeStroke.DOTTED
            edges.add(FlowEdge(r.elementId, from, to, stroke, EdgeHead.NONE, 1, "<<" + r.type + ">>", r.range, r.elementId))
        }
        return Drawn(FlowchartModel(direction, nodes, edges, emptyList()), edgeOf)
    }

    /**
     * One node's lines: the kind, the name, then each field set, as Markdown; its style; and whether it
     * has the divider under the name. requirementBox draws it when its running height passed the name and
     * gap, which only the ID, text and risk (a requirement's) or the type (an element's) add to: a
     * verification method or a doc ref alone has none.
     */
    private class NodeText(val lines: List<MarkdownText>, val style: ResolvedStyle, val divided: Boolean)

    private fun boxes(model: RequirementModel, sources: SourceFilter, control: Control): List<NodeText> {
        val out = ArrayList<NodeText>(model.requirements.size + model.elements.size)
        // The parser copies a class's declarations onto each of its elements, as Mermaid's database
        // does: each distinct list is resolved once, a unit per declaration unlike the one before it,
        // and every list is read to find it (checked; charged by [DECLARATIONS_READ] in [scene]).
        val lists = StyleListCache(StyleChecks(control, chargeDistinct = true))
        for (r in model.requirements) {
            val lines = ArrayList<MarkdownText>(6)
            lines.add(MarkdownText("<<" + r.type + ">>", emptyList()))
            lines.add(display(r.name))
            if (r.requirementId.isNotEmpty()) lines.add(display("ID: " + r.requirementId))
            if (r.text.isNotEmpty()) lines.add(display("Text: " + r.text))
            if (r.risk.isNotEmpty()) lines.add(display("Risk: " + r.risk))
            if (r.verifyMethod.isNotEmpty()) lines.add(display("Verification: " + r.verifyMethod))
            val divided = r.requirementId.isNotEmpty() || r.text.isNotEmpty() || r.risk.isNotEmpty()
            out.add(NodeText(lines, sources.style(lists.resolve(r.styles)), divided))
        }
        for (e in model.elements) {
            val lines = ArrayList<MarkdownText>(4)
            lines.add(MarkdownText("<<Element>>", emptyList()))
            lines.add(display(e.name))
            if (e.type.isNotEmpty()) lines.add(display("Type: " + e.type))
            if (e.docRef.isNotEmpty()) lines.add(display("Doc Ref: " + e.docRef))
            out.add(NodeText(lines, sources.style(lists.resolve(e.styles)), e.type.isNotEmpty()))
        }
        return out
    }

    /** A line as drawn: Markdown, `<br>` a line break. */
    private fun display(s: String): MarkdownText = MarkdownLabel.parse(MermaidLexing.breakLines(MermaidLexing.jsTrim(s)))

    /** The measured box of a node: its size, and each label's top-left corner from the box's centre. */
    private class Placed(val width: Double, val height: Double, val lefts: DoubleArray, val tops: DoubleArray, val divider: Double)

    private fun place(measured: List<TextMeasurement>, at: Int, count: Int, divided: Boolean): Placed {
        // requirementBox's labels: each moved down by the heights above it (and the gap under the
        // name). Mermaid centres each on its own offset, so a label taller than the kind's (one with a
        // line break, or wrapped to fit) would overlap the one above; merfolk stacks them from the
        // kind's place instead, which is Mermaid's placement when every label is one line.
        val offsets = DoubleArray(count)
        var acc = 0.0
        var widest = 0.0
        for (k in 0 until count) {
            offsets[k] = acc
            acc += measured[at + k].height
            if (k == 1 && count > 2) acc += GAP
            if (measured[at + k].width > widest) widest = measured[at + k].width
        }
        val width = widest + PADDING
        val height = acc + PADDING
        val first = measured[at].height
        val lefts = DoubleArray(count)
        val tops = DoubleArray(count)
        for (k in 0 until count) {
            val m = measured[at + k]
            tops[k] = -height / 2.0 + PADDING - first / 2.0 + offsets[k]
            lefts[k] = if (k < 2) -m.width / 2.0 else -width / 2.0 + PADDING / 2.0
        }
        val divider = if (count > 2 && divided) -height / 2.0 + measured[at].height + measured[at + 1].height + GAP else Double.NaN
        return Placed(width, height, lefts, tops, divider)
    }

    /** The layout's theme: Pele's requirement spacing, no room for arrowheads (the markers are drawn on the line). */
    private fun layoutTheme(theme: Theme): Theme {
        val m = theme.metrics
        val metrics = ThemeMetrics(
            m.fontSize, m.nodeLabelMaxWidth, m.nodeLabelMinWidth, m.edgeLabelMaxWidth, m.rectPaddingX, m.rectPaddingY,
            m.roundPadding, m.stadiumPaddingX, m.stadiumPaddingY, m.diamondPadding, m.circlePadding, NODE_SPACING, RANK_SPACING,
            EDGE_SPACING, PORT_SPACING, m.clusterPadding, m.diagramPadding, m.selfLoopSize, m.nodePadding,
        )
        return Theme(metrics, ThemeGeometry(arrowLength = 0.0), theme.light, theme.dark, theme.sources)
    }

    /** [theme]'s palette for [dark] with the requirement tokens added, resolved with [source] overrides. */
    private fun palette(theme: Theme, dark: Boolean, source: List<ThemeOverride>, control: Control): Palette {
        val base = if (dark) theme.dark else theme.light
        val resolved = ThemeResolver.forScene(dark, source, control)
        val palette = if (source.isEmpty()) base else resolved.palette(base)
        val entries = ArrayList<PaletteEntry>(palette.entries.size + 1)
        entries.addAll(palette.entries)
        entries.add(PaletteEntry(LABEL_BACKGROUND, resolved.color(LABEL_BACKGROUND) ?: Rgba(0xff, 0xff, 0xff, 0xff)))
        return Palette(entries)
    }

    /** One layout attempt: the measured texts, the layout, and how it was made. */
    private class Attempt(
        val drawn: Drawn,
        val requests: List<TextRequest>,
        val measured: List<TextMeasurement>,
        val placed: List<Placed>,
        val lineAt: IntArray,
        val layout: PositionedLayout,
        val direction: FlowDirection,
        val wrap: Double?,
    )

    private class Failed(val result: SceneResult) : RuntimeException()

    /** How many names and fields [a] wrapped onto more lines than they have line breaks (0 when it wrapped none). */
    private fun wrapped(a: Attempt): Int {
        if (a.wrap == null) return 0
        var n = 0
        for (k in a.requests.indices) {
            val req = a.requests[k]
            if (req.maxWidth == Double.POSITIVE_INFINITY) continue
            var breaks = 1
            for (c in req.text) if (c == '\n') breaks++
            if (a.measured[k].lines.size > breaks) n++
        }
        return n
    }

    fun scene(
        model: RequirementModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
    ): SceneResult {
        val drawn = drawn(model)
        val items = drawn.flow.nodes.size.toLong() + drawn.flow.edges.size
        if (items > PeleLayout.MAX_ITEMS) {
            return SceneResult(null, listOf(Merfolk.tooLargeDiagnostic(drawn.flow, TooLarge(items, PeleLayout.MAX_ITEMS))))
        }
        // Each requirement's and element's declarations are read to find its style (a class on many
        // elements copies its declarations to each): one unit per [DECLARATIONS_READ], or part of it.
        var styleWork = 0L
        for (r in model.requirements) styleWork += r.styles.size
        for (e in model.elements) styleWork += e.styles.size
        if (!control.charge((styleWork + DECLARATIONS_READ - 1L) / DECLARATIONS_READ)) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        val boxes = boxes(model, theme.sources, control)
        if (control.stopReason != null) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        var fallback = false
        var rounds = 0
        var layouts = 0
        fun attempt(direction: FlowDirection, wrap: Double?): Attempt {
            val d = if (direction == model.direction) drawn else drawn(model, direction)
            val requests = ArrayList<TextRequest>()
            val lineAt = IntArray(boxes.size)
            val m = theme.metrics
            for (i in boxes.indices) {
                val b = boxes[i]
                lineAt[i] = requests.size
                val size = b.style.fontSize ?: m.fontSize
                val weight = b.style.fontWeight ?: SceneBuilder.LABEL_WEIGHT
                for (k in b.lines.indices) {
                    val line = b.lines[k]
                    val w = if (k == 1) 700 else weight
                    requests.add(TextRequest(line.text, size, if (k >= 1 && wrap != null) wrap else Double.POSITIVE_INFINITY, w, line.spans))
                }
            }
            val edgeAt = requests.size
            for (e in d.flow.edges) requests.add(TextRequest(e.label ?: "", m.fontSize))
            if (!control.charge(requests.size.toLong())) throw Failed(SceneResult(null, listOf(Merfolk.stopDiagnostic(control))))
            var measured = Planner.measureOnce(measurer, requests)
            rounds++
            if (!control.charge(0)) throw Failed(SceneResult(null, listOf(Merfolk.stopDiagnostic(control))))
            if (measured == null) {
                fallback = true
                measured = TestTextMeasurer().measure(requests)
            }
            val placed = ArrayList<Placed>(boxes.size)
            val shapes = ArrayList<LayoutNodeInput>(boxes.size)
            for (i in boxes.indices) {
                val p = place(measured, lineAt[i], boxes[i].lines.size, boxes[i].divided)
                placed.add(p)
                shapes.add(LayoutNodeInput(p.width, p.height, Boundary.BOX, 0.0))
            }
            val edgeLabels = ArrayList<TextMeasurement?>(d.flow.edges.size)
            for (k in d.flow.edges.indices) edgeLabels.add(measured[edgeAt + k])
            val lt = layoutTheme(theme)
            val outcome = LayoutFlowchart.layout(d.flow, shapes, edgeLabels, emptyList(), lt, control, LayoutSpacing.of(lt.metrics), direction)
            layouts++
            if (control.stopReason != null) throw Failed(SceneResult(null, listOf(Merfolk.stopDiagnostic(control))))
            val layout = outcome.layout ?: throw Failed(SceneResult(null, listOf(Merfolk.layoutFailedDiagnostic(outcome.error, Merfolk.diagramRange(d.flow)))))
            return Attempt(d, requests, measured, placed, lineAt, layout, direction, wrap)
        }
        try {
            val budget = viewport.budget(theme.metrics.fontSize)
            val adaptive = policy == LayoutPolicy.ADAPTIVE && budget != Double.POSITIVE_INFINITY
            val flip = FlipPolicy.of(adaptive && RequirementFamily.canFlip(model), budget, viewport.streaming, prior)
            val turned = if (model.direction == FlowDirection.RL) FlowDirection.BT else FlowDirection.TB
            val adaptations = ArrayList<String>()
            var decision = AdaptationDecision.NONE
            // While a turn holds, across is not laid out at all.
            var best = attempt(if (flip.holds) turned else model.direction, null)
            if (best.direction != model.direction) {
                adaptations.add(Adaptations.FLIP_DIRECTION)
                decision = AdaptationDecision(true)
            } else if (flip.tries(best.layout.width)) {
                val other = attempt(turned, null)
                if (flip.narrower(other.layout.width, best.layout.width)) {
                    best = other
                    adaptations.add(Adaptations.FLIP_DIRECTION)
                    decision = AdaptationDecision(true)
                }
            }
            if (adaptive && best.layout.width > budget) {
                var wrap = viewport.widthClass.floor - 60.0
                if (wrap < MIN_WRAP) wrap = MIN_WRAP
                val wrapped = attempt(best.direction, wrap)
                if (wrapped.layout.width < best.layout.width) {
                    best = wrapped
                    adaptations.add(Adaptations.WRAP_LABELS)
                }
            }
            val layout = best.layout
            val floor = viewport.widthClass.floor
            val fitSize = if (!viewport.widthClass.isBounded || !(layout.width > floor)) theme.metrics.fontSize else theme.metrics.fontSize * (floor / layout.width)
            val report = AdaptationReport(
                adaptations, fallback, policy, viewport.widthClass, best.direction, best.wrap, wrapped(best), layout.width <= budget, fitSize, rounds,
                layouts, decision,
            )
            val scene = build(model, boxes, best, theme, control, report)
            if (control.stopReason != null) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
            return SceneResult(scene, emptyList())
        } catch (e: Failed) {
            return e.result
        }
    }

    private fun build(model: RequirementModel, boxes: List<NodeText>, a: Attempt, theme: Theme, control: Control, report: AdaptationReport): Scene {
        val g = theme.geometry
        val flow = a.drawn.flow
        val layout = a.layout
        val nn = flow.nodes.size
        val lineColor = ColorRef.Token(Tokens.LINE_COLOR)
        val textColor = ColorRef.Token(Tokens.NODE_TEXT_COLOR)
        val background = ColorRef.Token(Tokens.MAIN_BKG)
        val shadow = ColorRef.Token(Tokens.SHADOW_COLOR)
        val reading = SceneBuilder.readingOrder(flow, layout, a.direction)

        // Relationships, under the boxes; their labels over the lines.
        val edgeOps = ArrayList<DrawOp>()
        val labelOps = ArrayList<DrawOp>()
        val edgeElements = ArrayList<SceneElement>()
        val edgeAt = if (boxes.isEmpty()) 0 else a.lineAt[boxes.size - 1] + boxes[boxes.size - 1].lines.size
        val names = HashMap<String, String>() // lookup only, never iterated
        for (n in flow.nodes) names[n.id] = n.label
        for (k in model.relationships.indices) {
            val e = a.drawn.edgeOf[k]
            if (e < 0) continue
            if (!control.charge(1)) break
            val r = model.relationships[k]
            val contains = r.type == "contains"
            val routed = layout.edges[e]
            val stroke = Stroke(lineColor, LINE_WIDTH, if (contains) emptyList() else listOf(10.0, 7.0))
            val ops = ArrayList<DrawOp>()
            val hit = ArrayList<Point>()
            val bounds = ArrayList<Point>()
            var sx = 0.0
            var sy = 0.0
            var sdx = 0.0
            var sdy = 0.0
            var ex = 0.0
            var ey = 0.0
            var edx = 0.0
            var edy = 0.0
            var drawnLine = false
            if (routed is PositionedEdge.Loop && routed.points.size == 4) {
                val p = routed.points
                val commands = listOf(PathCommand.MoveTo(p[0].x, p[0].y), PathCommand.CubicTo(p[1].x, p[1].y, p[2].x, p[2].y, p[3].x, p[3].y))
                ops.add(DrawOp.Path(commands, null, stroke))
                SceneEr.piecesOf(commands, hit)
                bounds.addAll(hit)
                sx = p[0].x
                sy = p[0].y
                // As routePath's ends: the start's direction points back at the node it leaves.
                val su = SceneMarkers.unit(p[0].x - p[1].x, p[0].y - p[1].y)
                sdx = su.x
                sdy = su.y
                ex = p[3].x
                ey = p[3].y
                val eu = SceneMarkers.unit(p[3].x - p[2].x, p[3].y - p[2].y)
                edx = eu.x
                edy = eu.y
                drawnLine = true
            } else if (routed is PositionedEdge.Route && routed.points.size >= 2 && routed.axes.size == routed.points.size) {
                val route = DoubleArray(routed.points.size * 3)
                for (q in routed.points.indices) {
                    route[3 * q] = routed.points[q].x
                    route[3 * q + 1] = routed.points[q].y
                    route[3 * q + 2] = routed.axes[q].toDouble()
                }
                // A straight route needs no stub; any other runs straight under each marker first.
                val n = route.size
                val direct = n == 6 && (abs(route[n - 3] - route[0]) < 0.01 || abs(route[n - 2] - route[1]) < 0.01)
                val startStub = if (direct || !contains) 0.0 else CONTAINS_LENGTH
                val endStub = if (direct || contains) 0.0 else ARROW_LENGTH
                val path = routePath(route, null, startStub, endStub)
                val commands = ArrayList<PathCommand>()
                if (startStub > 0.0) commands.add(PathCommand.MoveTo(path.sx, path.sy))
                val curve = SceneEr.commands(path, hit)
                for (q in curve.indices) {
                    val c = curve[q]
                    if (q == 0 && startStub > 0.0 && c is PathCommand.MoveTo) commands.add(PathCommand.LineTo(c.x, c.y)) else commands.add(c)
                }
                if (endStub > 0.0) commands.add(PathCommand.LineTo(path.ex, path.ey))
                if (startStub > 0.0) hit.add(0, Point(path.sx, path.sy))
                if (endStub > 0.0) hit.add(Point(path.ex, path.ey))
                ops.add(DrawOp.Path(commands, null, stroke))
                bounds.addAll(hit)
                sx = path.sx
                sy = path.sy
                sdx = path.sdx
                sdy = path.sdy
                ex = path.ex
                ey = path.ey
                edx = path.edx
                edy = path.edy
                drawnLine = true
            }
            if (drawnLine) {
                // requirement_contains at the start, along the line away from the node; the arrow at the end.
                val placed = if (contains) {
                    SceneMarkers.place(MarkerKind.REQUIREMENT_CONTAINS, sx, sy, -sdx, -sdy, lineColor, background)
                } else {
                    SceneMarkers.place(MarkerKind.REQUIREMENT_ARROW, ex, ey, edx, edy, lineColor, background)
                }
                ops.addAll(SceneEr.widened(placed.ops, LINE_WIDTH))
                bounds.addAll(placed.points)
            }
            edgeOps.add(DrawOp.Group(r.elementId, ops))
            val label = routed.label
            val m = a.measured[edgeAt + e]
            var labelBox: Box? = null
            if (label != null) {
                labelBox = label
                labelOps.add(
                    DrawOp.Group(
                        r.elementId,
                        listOf(
                            DrawOp.Rect(label.x, label.y, label.width, label.height, 0.0, ColorRef.Token(LABEL_BACKGROUND), null),
                            SceneText.centered(a.requests[edgeAt + e], m, label.x + label.width / 2.0, label.y + label.height / 2.0, textColor),
                        ),
                    ),
                )
                bounds.add(Point(label.x, label.y))
                bounds.add(Point(label.x + label.width, label.y + label.height))
            }
            val spoken = speakable(names[flow.edges[e].from] ?: r.source) + " " + r.type + " " + speakable(names[flow.edges[e].to] ?: r.target)
            edgeElements.add(
                SceneElement(r.elementId, ElementKind.EDGE, Boxes.boundsOf(bounds), HitShape.Polyline(hit, LINE_WIDTH / 2.0), labelBox, spoken, reading[nn + e], null, r.range),
            )
        }

        val nodeOps = ArrayList<DrawOp>()
        val nodeElements = ArrayList<SceneElement>()
        for (i in 0 until nn) {
            if (!control.charge(1)) break
            val b = boxes[i]
            val p = a.placed[i]
            val positioned = layout.nodes[i]
            val style = b.style
            val s = i % Tokens.CLUSTER_SLOTS
            val fill = paint(style.fill, ColorRef.Token(Tokens.clusterFill(s)))
            val border = stroke(style, ColorRef.Token(Tokens.clusterBorder(s)), g.strokeWidth)
            val color = if (style.color == null) textColor else ColorRef.Literal(style.color)
            val cx = positioned.centerX
            val cy = positioned.centerY
            val x = cx - p.width / 2.0
            val y = cy - p.height / 2.0
            val ops = ArrayList<DrawOp>()
            if (fill != null) ops.add(DrawOp.Rect(x + g.shadowOffsetX, y + g.shadowOffsetY, p.width, p.height, 0.0, shadow, null))
            ops.add(DrawOp.Rect(x, y, p.width, p.height, 0.0, fill, border))
            if (border != null && !p.divider.isNaN()) {
                ops.add(DrawOp.Path(listOf(PathCommand.MoveTo(x, cy + p.divider), PathCommand.LineTo(x + p.width, cy + p.divider)), null, border))
            }
            for (k in b.lines.indices) {
                val at = a.lineAt[i] + k
                val m = a.measured[at]
                ops.add(SceneText.placed(a.requests[at], m, cx + p.lefts[k], cy + p.tops[k], m.width, if (k < 2) TextAlign.CENTER else TextAlign.LEFT, color))
            }
            val node = flow.nodes[i]
            nodeOps.add(DrawOp.Group(node.elementId, ops))
            val box = Box(x, y, p.width, p.height)
            nodeElements.add(SceneElement(node.elementId, ElementKind.NODE, box, HitShape.RoundedRect(box, 0.0), null, spoken(b), reading[i], null, node.range))
        }

        val ops = ArrayList<DrawOp>(edgeOps.size + labelOps.size + nodeOps.size)
        ops.addAll(edgeOps)
        ops.addAll(labelOps)
        ops.addAll(nodeOps)
        val elements = ArrayList<SceneElement>(nodeElements.size + edgeElements.size)
        elements.addAll(nodeElements)
        elements.addAll(edgeElements)
        val sourceTheme = ArrayList<ThemeOverride>(model.themeVariables.size)
        for (v in theme.sources.variables(model.themeVariables)) sourceTheme.add(ThemeOverride(v.name, v.value, v.range))
        val light = palette(theme, false, sourceTheme, control)
        val dark = palette(theme, true, sourceTheme, control)
        // Self-relationships hang outside their box, and may reach past the layout.
        var right = layout.width
        var bottom = layout.height
        val pad = theme.metrics.diagramPadding
        for (el in edgeElements) {
            val bx = el.bounds
            if (bx.x + bx.width + pad > right) right = bx.x + bx.width + pad
            if (bx.y + bx.height + pad > bottom) bottom = bx.y + bx.height + pad
        }
        return Scene(right, bottom, light, dark, ops, elements, report, model.accTitle ?: model.title, model.accDescr, sourceTheme)
    }

    /** What a node is read as: its kind and name, then its fields. */
    private fun spoken(b: NodeText): String {
        val kind = b.lines[0].text.removePrefix("<<").removeSuffix(">>")
        val s = StringBuilder(kind).append(' ').append(LabelText.oneLine(b.lines[1].text))
        for (k in 2 until b.lines.size) {
            s.append(if (k == 2) ": " else ", ").append(LabelText.oneLine(b.lines[k].text))
        }
        return s.toString()
    }

    /** A name as read aloud: as drawn, on one line. */
    private fun speakable(s: String): String = LabelText.oneLine(display(s).text)

    private fun paint(color: Rgba?, token: ColorRef): ColorRef? {
        if (color == null) return token
        if (color.alpha == 0) return null
        return ColorRef.Literal(color)
    }

    private fun stroke(style: ResolvedStyle, token: ColorRef, width: Double): Stroke? {
        val color = paint(style.stroke, token) ?: return null
        val w = style.strokeWidth ?: width
        if (w <= 0.0) return null
        return Stroke(color, w, style.strokeDash ?: emptyList())
    }

    /**
     * The size guess for [model] before anything is measured (EstimatedSize): boxes of a typical
     * width, as tall as their lines, in a grid of up to four across, with Pele's requirement spacing.
     */
    fun estimate(model: RequirementModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize {
        val n = model.requirements.size + model.elements.size
        if (n == 0) return EstimatedSize.ZERO
        val m = Theme.NEO_LITE.metrics
        val line = m.fontSize * 1.5
        var lines = 0
        for (r in model.requirements) {
            lines += 2
            if (r.requirementId.isNotEmpty()) lines++
            if (r.text.isNotEmpty()) lines++
            if (r.risk.isNotEmpty()) lines++
            if (r.verifyMethod.isNotEmpty()) lines++
        }
        for (e in model.elements) {
            lines += 2
            if (e.type.isNotEmpty()) lines++
            if (e.docRef.isNotEmpty()) lines++
        }
        val boxHeight = lines.toDouble() / n * line + GAP + PADDING
        val boxWidth = 180.0
        val breadth = 1 + (n - 1) / 4
        val ranks = (n + breadth - 1) / breadth
        var horizontal = model.direction == FlowDirection.LR || model.direction == FlowDirection.RL
        val budget = viewport.budget(m.fontSize)
        val pad = m.diagramPadding * 2.0
        val rankGap = RANK_SPACING + line
        val across = breadth.toDouble()
        val along = ranks.toDouble()
        if (horizontal && policy == LayoutPolicy.ADAPTIVE && budget != Double.POSITIVE_INFINITY &&
            pad + along * boxWidth + (along - 1.0) * rankGap > budget
        ) {
            horizontal = false
        }
        return if (horizontal) {
            EstimatedSize(pad + along * boxWidth + (along - 1.0) * rankGap, pad + across * boxHeight + (across - 1.0) * NODE_SPACING)
        } else {
            EstimatedSize(pad + across * boxWidth + (across - 1.0) * NODE_SPACING, pad + along * boxHeight + (along - 1.0) * rankGap)
        }
    }
}
