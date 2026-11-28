package com.makeramen.merfolk.core

import com.makeramen.merfolk.core.layout.pele.CEdge
import com.makeramen.merfolk.core.layout.pele.CNode
import com.makeramen.merfolk.core.layout.pele.EdgePath
import com.makeramen.merfolk.core.layout.pele.LEAD
import com.makeramen.merfolk.core.layout.pele.PathOp
import com.makeramen.merfolk.core.layout.pele.loopPath
import com.makeramen.merfolk.core.layout.pele.routePath
import kotlin.math.sqrt

// Builds the scene from a planned layout: internal tier. Port changes line by line to SceneBuilder.swift.
// Arithmetic and sqrt only (tools/check-float-ops.sh).
//
// Edges are drawn as Pele draws them: `routePath` turns a route into curves (in the edge's curve:
// `linkStyle … interpolate` or edge data's `curve`, else `linkStyle default`'s, else the config's),
// leaving room at each end for its mark, and `loopPath` draws a self-loop. The marks are merfolk's
// (neo's `-margin` markers: arrowheads, circles and crosses, at either end), in the line's colour.
// Invisible links are laid out but only their labels are drawn.
//
// Element styles (`classDef`, `style`, `linkStyle`, resolved by the planner) are literal colours over
// the theme's tokens: fill, outline colour, width and dash, and label colour, size, weight and slant.

@MerfolkInternal
public object SceneBuilder {
    /** Label text weight. Mermaid's flowchart labels use the regular weight. */
    public const val LABEL_WEIGHT: Int = 400

    /** How many straight pieces each curve of an edge becomes in its hit shape. */
    public const val CURVE_PIECES: Int = 8

    /** How far the patch behind a cluster title that an edge runs through reaches past the text. */
    public const val TITLE_PATCH: Double = 2.0

    /**
     * The scene for [planned]. Charges [control] one unit per element; once it says stop, the rest is
     * left out, so check [Control.stopReason] before using the scene ([Merfolk.scene] does).
     */
    public fun build(planned: PlannedLayout, theme: Theme, control: Control = Control()): Scene {
        val model = planned.model
        val layout = planned.layout
        val g = theme.geometry
        val lineColor = ColorRef.Token(Tokens.LINE_COLOR)
        val textColor = ColorRef.Token(Tokens.NODE_TEXT_COLOR)
        val shadow = ColorRef.Token(Tokens.SHADOW_COLOR)
        val sx = g.shadowOffsetX
        val sy = g.shadowOffsetY
        val nn = model.nodes.size
        val nc = model.clusters.size

        // Ends by id: a node i is i, a cluster j is nodes + j.
        val endIndex = HashMap<String, Int>() // lookup only, never iterated
        for (i in 0 until nn) endIndex[model.nodes[i].id] = i
        for (j in 0 until nc) endIndex[model.clusters[j].id] = nn + j
        val clusterIndex = HashMap<String, Int>() // lookup only, never iterated
        for (j in 0 until nc) clusterIndex[model.clusters[j].id] = j

        val clusterOps = ArrayList<DrawOp>()
        val edgeOps = ArrayList<DrawOp>()
        val titleOps = ArrayList<DrawOp>()
        val labelOps = ArrayList<DrawOp>()
        val nodeOps = ArrayList<DrawOp>()
        val nodeElements = ArrayList<SceneElement>()
        val edgeElements = ArrayList<SceneElement>()
        val clusterElements = ArrayList<SceneElement>()
        // The flow drawn, which the planner may have flipped from the model's.
        val reading = readingOrder(model, layout, planned.direction)
        val baseCurve = model.defaultInterpolate ?: model.config.curve

        // Clusters, outer before inner: by depth, then last closed first (Pele's order).
        val slot = colorSlots(model)
        val depth = IntArray(nc)
        for (j in 0 until nc) {
            var d = 0
            var p = model.clusters[j].parent
            while (p != null && d <= nc) {
                d++
                val k = clusterIndex[p] ?: break
                p = model.clusters[k].parent
            }
            depth[j] = d
        }
        val drawOrder = ArrayList<Int>(nc)
        for (j in nc - 1 downTo 0) drawOrder.add(j)
        val sortedClusters = drawOrder.sortedWith(
            Comparator { a, b -> if (depth[a] != depth[b]) depth[a].compareTo(depth[b]) else b.compareTo(a) },
        )
        for (j in sortedClusters) {
            if (!control.charge(1)) break
            val cluster = model.clusters[j]
            val placed = layout.clusters[j]
            val box = placed.box
            val style = planned.clusterStyle(j)
            val fill = paint(style.fill, ColorRef.Token(Tokens.clusterFill(slot[j])))
            val border = stroke(style, ColorRef.Token(Tokens.clusterBorder(slot[j])), g.clusterStrokeWidth, emptyList())
            val ops = ArrayList<DrawOp>(3)
            if (fill != null) ops.add(DrawOp.Rect(box.x + sx, box.y + sy, box.width, box.height, 0.0, shadow, null))
            ops.add(DrawOp.Rect(box.x, box.y, box.width, box.height, 0.0, fill, border))
            val title = planned.clusterTitles[j]
            if (title != null) {
                val request = planned.labels.requests[planned.labels.clusterRequest[j]]
                val titleColor = literal(style.color) ?: ColorRef.Token(Tokens.TITLE_COLOR)
                val text = text(cluster.title, title, placed.titleX, placed.titleY, theme, titleColor, request)
                if (placed.titleOverEdges) {
                    // An edge runs through the title wherever it goes: draw it over the edges, on a
                    // patch of the cluster's fill, so the line stops short of the letters.
                    val b = text.box
                    val patch = DrawOp.Rect(b.x - TITLE_PATCH, b.y, b.width + 2 * TITLE_PATCH, b.height, 0.0, fill, null)
                    titleOps.add(DrawOp.Group(cluster.elementId, if (fill == null) listOf(text) else listOf(patch, text)))
                } else {
                    ops.add(text)
                }
            }
            clusterOps.add(DrawOp.Group(cluster.elementId, ops))
        }

        // How far from each side of each node and cluster its edges start to turn: as far as the
        // largest mark there needs, so that none turns sooner than its neighbour (Pele's sideReach).
        // Invisible links take no part, as in Pele.
        val reach = HashMap<Int, Double>() // lookup only, never iterated
        for (e in model.edges.indices) {
            val edge = model.edges[e]
            val routed = layout.edges[e]
            if (routed.loop >= 0 || routed.points.size < 2 || edge.stroke == EdgeStroke.INVISIBLE) continue
            val to = endIndex[edge.to]
            if (edge.head != EdgeHead.NONE && routed.endSide >= 0 && to != null) {
                val key = to * 4 + routed.endSide
                val r = markReach(edge.head, false, g) + LEAD
                if (r > (reach[key] ?: 0.0)) reach[key] = r
            }
            val from = endIndex[edge.from]
            if (edge.startHead != EdgeHead.NONE && routed.startSide >= 0 && from != null) {
                val key = from * 4 + routed.startSide
                val r = markReach(edge.startHead, true, g) + LEAD
                if (r > (reach[key] ?: 0.0)) reach[key] = r
            }
        }
        fun reachOf(end: Int, side: Int): Double = if (side >= 0 && end >= 0) (reach[end * 4 + side] ?: 0.0) else 0.0

        for (e in model.edges.indices) {
            if (!control.charge(1)) break
            val edge = model.edges[e]
            // Nothing to draw, hit or read out: no element (scene choice 12).
            if (!hasElement(edge)) continue
            val routed = layout.edges[e]
            val style = planned.edgeStyle(e)
            val width = style.strokeWidth ?: if (edge.stroke == EdgeStroke.THICK) g.thickStrokeWidth else g.strokeWidth
            val dash = style.strokeDash ?: if (edge.stroke == EdgeStroke.DOTTED) listOf(g.dottedDash, g.dottedGap) else emptyList()
            // `stroke:none` hides the line and its marks.
            val edgeColor = paint(style.stroke, lineColor)
            val startTrim = markInset(edge.startHead, g)
            val endTrim = markInset(edge.head, g)
            val from = endIndex[edge.from] ?: -1
            val to = endIndex[edge.to] ?: -1
            val path: EdgePath? = if (edge.stroke == EdgeStroke.INVISIBLE) {
                // Laid out like any other edge, but not drawn (Mermaid's `edge-thickness-invisible`).
                null
            } else if (routed.loop >= 0) {
                val looped = loop(from, routed, layout, nn, theme, endTrim)
                if (looped == null || startTrim <= 0.0) looped else trimLoopStart(looped, startTrim)
            } else if (routed.points.size >= 2) {
                val route = DoubleArray(routed.points.size * 3)
                for (k in routed.points.indices) {
                    route[3 * k] = routed.points[k].x
                    route[3 * k + 1] = routed.points[k].y
                    route[3 * k + 2] = routed.axes[k].toDouble()
                }
                routePath(route, edge.interpolate ?: baseCurve, startTrim, endTrim, reachOf(from, routed.startSide), reachOf(to, routed.endSide))
            } else {
                null
            }
            val ops = ArrayList<DrawOp>(3)
            val hitPoints = ArrayList<Point>()
            val boundsPoints = ArrayList<Point>()
            if (path != null) {
                ops.add(DrawOp.Path(commands(path, hitPoints), null, if (edgeColor == null) null else Stroke(edgeColor, width, dash)))
                boundsPoints.addAll(hitPoints)
                // The line stops short of a mark, under it; the hit shape reaches the end. A hidden line's
                // marks are not drawn but still count towards the bounds.
                val markOps = ArrayList<DrawOp>()
                val markColor = edgeColor ?: lineColor
                if (edge.startHead != EdgeHead.NONE) {
                    mark(edge.startHead, true, path.sx, path.sy, path.sdx, path.sdy, g, markColor, markOps, boundsPoints)
                    hitPoints.add(0, Point(path.sx, path.sy))
                }
                if (edge.head != EdgeHead.NONE) {
                    mark(edge.head, false, path.ex, path.ey, path.edx, path.edy, g, markColor, markOps, boundsPoints)
                    hitPoints.add(Point(path.ex, path.ey))
                }
                if (edgeColor != null) ops.addAll(markOps)
            }
            edgeOps.add(DrawOp.Group(edge.elementId, ops))

            val label = routed.label
            val measured = planned.edgeLabels[e]
            if (label != null && measured != null && edge.label != null) {
                val labelGroup = ArrayList<DrawOp>(2)
                labelGroup.add(DrawOp.Rect(label.x, label.y, label.width, label.height, 0.0, ColorRef.Token(Tokens.EDGE_LABEL_BACKGROUND), null))
                val request = planned.labels.requests[planned.labels.edgeRequest[e]]
                val color = literal(style.color) ?: textColor
                labelGroup.add(text(edge.label, measured, label.x + label.width / 2.0, label.y + label.height / 2.0, theme, color, request))
                labelOps.add(DrawOp.Group(edge.elementId, labelGroup))
                boundsPoints.add(Point(label.x, label.y))
                boundsPoints.add(Point(label.x + label.width, label.y + label.height))
            }
            var spoken = endLabel(model, from) + " to " + endLabel(model, to) + markWords(edge)
            if (edge.label != null) spoken = spoken + ": " + speakable(edge.label)
            edgeElements.add(
                SceneElement(
                    edge.elementId, ElementKind.EDGE, boundsOf(boundsPoints),
                    HitShape.Polyline(hitPoints, width / 2.0), label, spoken,
                    reading[nn + nc + e], null, edge.range,
                ),
            )
        }

        val nodeFill = ColorRef.Token(Tokens.MAIN_BKG)
        val nodeBorder = ColorRef.Token(Tokens.NODE_BORDER)
        for (i in model.nodes.indices) {
            if (!control.charge(1)) break
            val node = model.nodes[i]
            val placed = layout.nodes[i]
            val input = planned.shapes[i]
            val style = planned.nodeStyle(i)
            val fill = paint(style.fill, nodeFill)
            val border = stroke(style, nodeBorder, g.strokeWidth, emptyList())
            // A shape with no fill casts no shadow (Mermaid's drop shadow follows what is drawn).
            val nodeShadow = if (fill == null) null else shadow
            val x = placed.centerX - placed.width / 2.0
            val y = placed.centerY - placed.height / 2.0
            val ops = ArrayList<DrawOp>(3)
            val hit: HitShape
            val geometry = input.geometry
            if (geometry != null) {
                val hitShape = shapeOps(geometry, input, placed, theme, ops)
                if (geometry.showLabel && node.label.isNotEmpty()) {
                    val request = planned.labels.requests[planned.labels.nodeRequest[i]]
                    ops.add(text(node.label, planned.nodeLabels[i], placed.centerX + geometry.labelX, placed.centerY + geometry.labelY, theme, textColor, request))
                }
                nodeOps.add(DrawOp.Group(node.elementId, ops))
                nodeElements.add(
                    SceneElement(
                        node.elementId, ElementKind.NODE, Box(x, y, placed.width, placed.height), hitShape, null,
                        speakable(node.label), reading[i], parentId(model, node.parent, clusterIndex), node.range,
                    ),
                )
                continue
            }
            when (node.shape) {
                NodeShape.DIAMOND -> {
                    val points = diamond(placed.centerX, placed.centerY, placed.width / 2.0, placed.height / 2.0)
                    val shifted = ArrayList<Point>(4)
                    for (p in points) shifted.add(Point(p.x + sx, p.y + sy))
                    if (nodeShadow != null) ops.add(polygon(shifted, nodeShadow, null))
                    ops.add(polygon(points, fill, border))
                    hit = HitShape.Polygon(points)
                }
                NodeShape.CIRCLE -> {
                    val rx = placed.width / 2.0
                    val ry = placed.height / 2.0
                    if (nodeShadow != null) ops.add(DrawOp.Ellipse(placed.centerX + sx, placed.centerY + sy, rx, ry, nodeShadow, null))
                    ops.add(DrawOp.Ellipse(placed.centerX, placed.centerY, rx, ry, fill, border))
                    hit = HitShape.Ellipse(placed.centerX, placed.centerY, rx, ry)
                }
                else -> {
                    val r = Outline.clampRadius(input.cornerRadius, placed.width / 2.0, placed.height / 2.0)
                    if (nodeShadow != null) ops.add(DrawOp.Rect(x + sx, y + sy, placed.width, placed.height, r, nodeShadow, null))
                    ops.add(DrawOp.Rect(x, y, placed.width, placed.height, r, fill, border))
                    hit = HitShape.RoundedRect(Box(x, y, placed.width, placed.height), r)
                }
            }
            val request = planned.labels.requests[planned.labels.nodeRequest[i]]
            val color = literal(style.color) ?: textColor
            ops.add(text(node.label, planned.nodeLabels[i], placed.centerX, placed.centerY, theme, color, request))
            nodeOps.add(DrawOp.Group(node.elementId, ops))
            nodeElements.add(
                SceneElement(
                    node.elementId, ElementKind.NODE, Box(x, y, placed.width, placed.height), hit, null,
                    speakable(node.label), reading[i], parentId(model, node.parent, clusterIndex), node.range,
                    node.click, node.tooltip,
                ),
            )
        }

        for (j in 0 until nc) {
            if (!control.charge(1)) break
            val cluster = model.clusters[j]
            val box = layout.clusters[j].box
            clusterElements.add(
                SceneElement(
                    cluster.elementId, ElementKind.CLUSTER, box, HitShape.RoundedRect(box, 0.0), null,
                    speakable(cluster.title), reading[nn + j], parentId(model, cluster.parent, clusterIndex), cluster.range,
                ),
            )
        }

        val ops = ArrayList<DrawOp>(clusterOps.size + edgeOps.size + titleOps.size + labelOps.size + nodeOps.size)
        ops.addAll(clusterOps)
        ops.addAll(edgeOps)
        ops.addAll(titleOps)
        ops.addAll(labelOps)
        ops.addAll(nodeOps)
        val elements = ArrayList<SceneElement>(nodeElements.size + edgeElements.size + clusterElements.size)
        elements.addAll(nodeElements)
        elements.addAll(edgeElements)
        elements.addAll(clusterElements)
        val sourceTheme = sourceTheme(model)
        var light = theme.light
        var dark = theme.dark
        if (sourceTheme.isNotEmpty()) {
            light = ThemeResolver.resolve(false, emptyList(), sourceTheme).palette(theme.light)
            dark = ThemeResolver.resolve(true, emptyList(), sourceTheme).palette(theme.dark)
        }
        val title = model.accTitle ?: model.title
        return Scene(
            layout.width, layout.height, light, dark, ops, elements, planned.report, title, model.accDescr, sourceTheme,
        )
    }

    /** The source's `themeVariables` as theme overrides (theming doc, precedence level 3). */
    public fun sourceTheme(model: FlowchartModel): List<ThemeOverride> {
        val variables = model.config.themeVariables
        if (variables.isEmpty()) return emptyList()
        val out = ArrayList<ThemeOverride>(variables.size)
        for (v in variables) out.add(ThemeOverride(v.name, v.value, v.range))
        return out
    }

    /** An element style's colour as a literal, or null for the theme's. */
    private fun literal(color: Rgba?): ColorRef? = if (color == null) null else ColorRef.Literal(color)

    /** A fill or line colour: the style's literal over the theme's [token]; null (not drawn) for `none`. */
    private fun paint(color: Rgba?, token: ColorRef): ColorRef? {
        if (color == null) return token
        if (color.alpha == 0) return null
        return ColorRef.Literal(color)
    }

    /** An outline: the style's colour, width and dash over the theme's; null for `stroke:none` or no width. */
    private fun stroke(style: ResolvedStyle, token: ColorRef, width: Double, dash: List<Double>): Stroke? {
        val color = paint(style.stroke, token) ?: return null
        val w = style.strokeWidth ?: width
        if (w <= 0.0) return null
        return Stroke(color, w, style.strokeDash ?: dash)
    }

    /**
     * A shape from [NodeShapes] at its place: the shadows of the parts that cast one (the outline
     * offset by the theme's shadow offset), then the parts. Returns its hit shape: the outline, or the
     * exact box, ellipse or diamond its boundary says.
     */
    private fun shapeOps(geometry: NodeGeometry, input: LayoutNodeInput, placed: PositionedNode, theme: Theme, ops: MutableList<DrawOp>): HitShape {
        val g = theme.geometry
        val cx = placed.centerX
        val cy = placed.centerY
        val shadow = ColorRef.Token(Tokens.SHADOW_COLOR)
        for (part in geometry.parts) {
            if (!part.paint.shadow) continue
            ops.add(partOp(part, cx + g.shadowOffsetX, cy + g.shadowOffsetY, shadow, null))
        }
        for (part in geometry.parts) {
            val fill = part.paint.fill?.let { ColorRef.Token(it) }
            val stroke = part.paint.stroke?.let { Stroke(ColorRef.Token(it), g.strokeWidth, emptyList()) }
            ops.add(partOp(part, cx, cy, fill, stroke))
        }
        val hw = placed.width / 2.0
        val hh = placed.height / 2.0
        if (geometry.hitBox) return HitShape.RoundedRect(Box(cx - hw, cy - hh, placed.width, placed.height), 0.0)
        return when (input.boundary) {
            Boundary.POLYGON -> {
                val points = ArrayList<Point>(geometry.outline.size)
                for (p in geometry.outline) points.add(Point(p.x + cx, p.y + cy))
                HitShape.Polygon(points)
            }
            Boundary.ELLIPSE -> HitShape.Ellipse(cx, cy, hw, hh)
            Boundary.DIAMOND -> HitShape.Polygon(diamond(cx, cy, hw, hh))
            Boundary.BOX -> HitShape.RoundedRect(Box(cx - hw, cy - hh, placed.width, placed.height), Outline.clampRadius(input.cornerRadius, hw, hh))
        }
    }

    /** One part of a shape, its coordinates relative to ([cx], [cy]). */
    private fun partOp(part: ShapePart, cx: Double, cy: Double, fill: ColorRef?, stroke: Stroke?): DrawOp = when (part) {
        is ShapePart.Path -> DrawOp.Path(NodeShapes.shiftCommands(part.commands, cx, cy), fill, stroke)
        is ShapePart.Ellipse -> DrawOp.Ellipse(part.centerX + cx, part.centerY + cy, part.radiusX, part.radiusY, fill, stroke)
        is ShapePart.Rect -> DrawOp.Rect(part.x + cx, part.y + cy, part.width, part.height, part.cornerRadius, fill, stroke)
    }

    /** A self-loop's path ([loopPath]) on the node or cluster at [end], with [trim] left for its arrowhead. */
    private fun loop(end: Int, routed: PositionedEdge, layout: PositionedLayout, nn: Int, theme: Theme, trim: Double): EdgePath? {
        if (end < 0) return null
        val c: CNode
        val w: Double
        val h: Double
        if (end < nn) {
            val node = layout.nodes[end]
            c = CNode(0.0, 0.0, -1)
            c.x = node.centerX
            c.y = node.centerY
            w = node.width
            h = node.height
        } else {
            val box = layout.clusters[end - nn].box
            c = CNode(0.0, 0.0, -1)
            c.x = box.x + box.width / 2
            c.y = box.y + box.height / 2
            w = box.width
            h = box.height
        }
        // The label was placed by the layout; this edge only carries the path.
        return loopPath(c, w, h, routed.loop, routed.loopSideways, theme.metrics.selfLoopSize, trim, CEdge(end, end))
    }

    // ---- Edge ends ----
    //
    // The marks are neo's `-margin` markers (Mermaid 12.2.0's markers.js), drawn as scene ops: each is
    // placed from the end of the route ([x], [y]) and the way the route runs into its node there
    // ([dx], [dy], a unit vector pointing into the node). An arrowhead's tip is on the outline; a
    // circle or a cross sits a little away from it, as Mermaid draws them.

    /** How far from the end of an edge its mark reaches back along it. */
    private fun markReach(head: EdgeHead, atStart: Boolean, g: ThemeGeometry): Double = when (head) {
        EdgeHead.NONE -> 0.0
        EdgeHead.ARROW -> if (atStart) g.startArrowLength else g.arrowLength
        EdgeHead.CIRCLE -> (if (atStart) g.circleStartOffset else g.circleEndOffset) + g.circleRadius
        EdgeHead.CROSS -> (if (atStart) g.crossStartOffset else g.crossEndOffset) + g.crossHalf
    }

    /** How far from the end of an edge its line stops, for the mark there. */
    private fun markInset(head: EdgeHead, g: ThemeGeometry): Double = when (head) {
        EdgeHead.NONE -> 0.0
        EdgeHead.ARROW -> g.arrowLineInset
        EdgeHead.CIRCLE, EdgeHead.CROSS -> g.markLineInset
    }

    /** Adds the mark [head] at the end ([x], [y]) running into its node along ([dx], [dy]) to [ops], and its extent to [bounds]. */
    private fun mark(
        head: EdgeHead,
        atStart: Boolean,
        x: Double,
        y: Double,
        dx: Double,
        dy: Double,
        g: ThemeGeometry,
        color: ColorRef,
        ops: MutableList<DrawOp>,
        bounds: MutableList<Point>,
    ) {
        when (head) {
            EdgeHead.NONE -> {}
            EdgeHead.ARROW -> {
                val length = if (atStart) g.startArrowLength else g.arrowLength
                val half = (if (atStart) g.startArrowWidth else g.arrowWidth) / 2.0
                val baseX = x - dx * length
                val baseY = y - dy * length
                val leftX = baseX - dy * half
                val leftY = baseY + dx * half
                val rightX = baseX + dy * half
                val rightY = baseY - dx * half
                val commands = ArrayList<PathCommand>(4)
                commands.add(PathCommand.MoveTo(x, y))
                commands.add(PathCommand.LineTo(leftX, leftY))
                commands.add(PathCommand.LineTo(rightX, rightY))
                commands.add(PathCommand.Close)
                ops.add(DrawOp.Path(commands, color, null))
                bounds.add(Point(x, y))
                bounds.add(Point(leftX, leftY))
                bounds.add(Point(rightX, rightY))
            }
            EdgeHead.CIRCLE -> {
                val offset = if (atStart) g.circleStartOffset else g.circleEndOffset
                val cx = x - dx * offset
                val cy = y - dy * offset
                val r = g.circleRadius
                ops.add(DrawOp.Ellipse(cx, cy, r, r, color, null))
                bounds.add(Point(cx - r, cy - r))
                bounds.add(Point(cx + r, cy + r))
            }
            EdgeHead.CROSS -> {
                val offset = if (atStart) g.crossStartOffset else g.crossEndOffset
                val cx = x - dx * offset
                val cy = y - dy * offset
                val a = g.crossHalf
                // The two strokes run along (d + n) and (d − n), n = d turned a quarter.
                val ux = (dx - dy) * a
                val uy = (dy + dx) * a
                val vx = (dx + dy) * a
                val vy = (dy - dx) * a
                val commands = ArrayList<PathCommand>(4)
                commands.add(PathCommand.MoveTo(cx - ux, cy - uy))
                commands.add(PathCommand.LineTo(cx + ux, cy + uy))
                commands.add(PathCommand.MoveTo(cx - vx, cy - vy))
                commands.add(PathCommand.LineTo(cx + vx, cy + vy))
                ops.add(DrawOp.Path(commands, null, Stroke(color, g.crossStrokeWidth, emptyList())))
                bounds.add(Point(cx - ux, cy - uy))
                bounds.add(Point(cx + ux, cy + uy))
                bounds.add(Point(cx - vx, cy - vy))
                bounds.add(Point(cx + vx, cy + vy))
            }
        }
    }

    /**
     * A self-loop ([loopPath], one cubic) with room left at its start for a mark, which Pele does not
     * leave: the start moves [trim] towards the first control point, as Pele's own end moves towards
     * the second, and the mark there points back along that line into the node.
     */
    private fun trimLoopStart(path: EdgePath, trim: Double): EdgePath {
        val args = path.args.copyOf()
        val dx = args[2] - args[0]
        val dy = args[3] - args[1]
        var len = sqrt(dx * dx + dy * dy)
        if (len == 0.0) len = 1.0
        val ux = dx / len
        val uy = dy / len
        args[0] = path.sx + ux * trim
        args[1] = path.sy + uy * trim
        return EdgePath(path.ops, args, path.sx, path.sy, -ux, -uy, path.ex, path.ey, path.edx, path.edy)
    }

    /** What an edge's marks add to its accessibility label: `, both ways` for `<-->`, and so on. */
    private fun markWords(edge: FlowEdge): String = when {
        edge.stroke == EdgeStroke.INVISIBLE -> ", invisible link"
        edge.startHead == EdgeHead.ARROW -> ", both ways"
        edge.startHead == EdgeHead.CROSS -> ", crosses at both ends"
        edge.startHead == EdgeHead.CIRCLE -> ", circles at both ends"
        edge.head == EdgeHead.CROSS -> ", ending in a cross"
        edge.head == EdgeHead.CIRCLE -> ", ending in a circle"
        else -> ""
    }

    /**
     * [path] as scene commands, adding the points of its hit shape to [hit]: each curve becomes
     * [CURVE_PIECES] straight pieces. A quadratic curve (only a stepped route has them) becomes the
     * cubic that draws the same curve.
     */
    private fun commands(path: EdgePath, hit: MutableList<Point>): List<PathCommand> {
        val out = ArrayList<PathCommand>(path.ops.size)
        var a = 0
        var atX = 0.0
        var atY = 0.0
        for (op in path.ops) {
            when (op) {
                PathOp.MOVE, PathOp.LINE -> {
                    val x = path.args[a]
                    val y = path.args[a + 1]
                    a += 2
                    out.add(if (op == PathOp.MOVE) PathCommand.MoveTo(x, y) else PathCommand.LineTo(x, y))
                    hit.add(Point(x, y))
                    atX = x
                    atY = y
                }
                PathOp.CUBIC, PathOp.QUAD -> {
                    val x1: Double
                    val y1: Double
                    val x2: Double
                    val y2: Double
                    val x: Double
                    val y: Double
                    if (op == PathOp.CUBIC) {
                        x1 = path.args[a]
                        y1 = path.args[a + 1]
                        x2 = path.args[a + 2]
                        y2 = path.args[a + 3]
                        x = path.args[a + 4]
                        y = path.args[a + 5]
                        a += 6
                    } else {
                        val qx = path.args[a]
                        val qy = path.args[a + 1]
                        x = path.args[a + 2]
                        y = path.args[a + 3]
                        a += 4
                        x1 = atX + (qx - atX) * 2.0 / 3.0
                        y1 = atY + (qy - atY) * 2.0 / 3.0
                        x2 = x + (qx - x) * 2.0 / 3.0
                        y2 = y + (qy - y) * 2.0 / 3.0
                    }
                    out.add(PathCommand.CubicTo(x1, y1, x2, y2, x, y))
                    for (k in 1..CURVE_PIECES) {
                        val t = k.toDouble() / CURVE_PIECES
                        val u = 1.0 - t
                        val b0 = u * u * u
                        val b1 = 3.0 * u * u * t
                        val b2 = 3.0 * u * t * t
                        val b3 = t * t * t
                        hit.add(Point(b0 * atX + b1 * x1 + b2 * x2 + b3 * x, b0 * atY + b1 * y1 + b2 * y2 + b3 * y))
                    }
                    atX = x
                    atY = y
                }
            }
        }
        return out
    }

    /**
     * Each cluster's colour slot, as Mermaid 12.2.0 numbers them (`flowDb.getData`): a pre-order walk
     * of the cluster tree, top-level clusters and each cluster's children in model order, mod
     * [Tokens.CLUSTER_SLOTS]. Mermaid's `subGraphs` list closes inner subgraphs first; the walk
     * gives the order they appear in the source.
     */
    public fun colorSlots(model: FlowchartModel): IntArray {
        val nc = model.clusters.size
        val index = HashMap<String, Int>() // lookup only, never iterated
        for (j in 0 until nc) index[model.clusters[j].id] = j
        val children = ArrayList<ArrayList<Int>>(nc)
        for (j in 0 until nc) children.add(ArrayList())
        val roots = ArrayList<Int>()
        for (j in 0 until nc) {
            val p = model.clusters[j].parent
            val k = if (p == null) null else index[p]
            if (k == null) roots.add(j) else children[k].add(j)
        }
        val slot = IntArray(nc)
        val seen = BooleanArray(nc)
        var next = 0
        val stack = ArrayList<Int>()
        for (r in roots.indices.reversed()) stack.add(roots[r])
        while (stack.isNotEmpty()) {
            val j = stack.removeAt(stack.size - 1)
            if (seen[j]) continue
            seen[j] = true
            slot[j] = next % Tokens.CLUSTER_SLOTS
            next++
            val kids = children[j]
            for (k in kids.indices.reversed()) stack.add(kids[k])
        }
        return slot
    }

    /**
     * Reading positions, indexed by element: nodes (0 until nodes), then clusters, then edges.
     *
     * Each cluster is read before what it holds, and what is directly inside the diagram or a cluster
     * is read in rows along its flow: items whose extents along the flow overlap share a row (a rank,
     * for nodes), rows go first to last in the flow's direction, and within a row items go left to
     * right (top to bottom when the flow runs across); ties go to model order, nodes before clusters.
     * Edges come after every node and cluster, in model order; an edge with no element ([hasElement])
     * takes no position (its slot holds 0). [direction] is the top level's flow as laid out.
     */
    public fun readingOrder(model: FlowchartModel, layout: PositionedLayout, direction: FlowDirection = model.direction): IntArray {
        val nn = model.nodes.size
        val nc = model.clusters.size
        val clusterIndex = HashMap<String, Int>() // lookup only, never iterated
        for (j in 0 until nc) clusterIndex[model.clusters[j].id] = j
        // Children of the diagram (level nc) and of each cluster (level j), as items: a node i is i,
        // a cluster j is nodes + j.
        val levels = ArrayList<ArrayList<Int>>(nc + 1)
        for (j in 0..nc) levels.add(ArrayList())
        for (i in 0 until nn) {
            val p = model.nodes[i].parent
            levels[if (p == null) nc else (clusterIndex[p] ?: nc)].add(i)
        }
        for (j in 0 until nc) {
            val p = model.clusters[j].parent
            levels[if (p == null) nc else (clusterIndex[p] ?: nc)].add(nn + j)
        }
        val lead = DoubleArray(nn + nc)
        val trail = DoubleArray(nn + nc)
        val cross = DoubleArray(nn + nc)
        fun measure(item: Int, dir: FlowDirection) {
            val left: Double
            val top: Double
            val w: Double
            val h: Double
            if (item < nn) {
                val n = layout.nodes[item]
                left = n.centerX - n.width / 2
                top = n.centerY - n.height / 2
                w = n.width
                h = n.height
            } else {
                val b = layout.clusters[item - nn].box
                left = b.x
                top = b.y
                w = b.width
                h = b.height
            }
            when (dir) {
                FlowDirection.TB -> {
                    lead[item] = top
                    trail[item] = top + h
                    cross[item] = left + w / 2
                }
                FlowDirection.BT -> {
                    lead[item] = -(top + h)
                    trail[item] = -top
                    cross[item] = left + w / 2
                }
                FlowDirection.LR -> {
                    lead[item] = left
                    trail[item] = left + w
                    cross[item] = top + h / 2
                }
                FlowDirection.RL -> {
                    lead[item] = -(left + w)
                    trail[item] = -left
                    cross[item] = top + h / 2
                }
            }
        }
        val ordered = ArrayList<List<Int>>(nc + 1)
        for (level in 0..nc) {
            val items = levels[level]
            val dir = if (level == nc) direction else layout.clusters[level].direction
            for (item in items) measure(item, dir)
            val byLead = items.sortedWith(Comparator { a, b -> if (lead[a] != lead[b]) lead[a].compareTo(lead[b]) else a.compareTo(b) })
            val result = ArrayList<Int>(items.size)
            var start = 0
            while (start < byLead.size) {
                var end = start + 1
                var rowEnd = trail[byLead[start]]
                while (end < byLead.size && lead[byLead[end]] < rowEnd) {
                    if (trail[byLead[end]] > rowEnd) rowEnd = trail[byLead[end]]
                    end++
                }
                val row = byLead.subList(start, end).sortedWith(
                    Comparator { a, b -> if (cross[a] != cross[b]) cross[a].compareTo(cross[b]) else a.compareTo(b) },
                )
                result.addAll(row)
                start = end
            }
            ordered.add(result)
        }
        val position = IntArray(nn + nc + model.edges.size)
        var next = 0
        // Depth first, with an explicit stack of (level, next child).
        val stackLevel = ArrayList<Int>()
        val stackAt = ArrayList<Int>()
        stackLevel.add(nc)
        stackAt.add(0)
        val visited = BooleanArray(nc)
        while (stackLevel.isNotEmpty()) {
            val top = stackLevel.size - 1
            val list = ordered[stackLevel[top]]
            val at = stackAt[top]
            if (at >= list.size) {
                stackLevel.removeAt(top)
                stackAt.removeAt(top)
                continue
            }
            stackAt[top] = at + 1
            val item = list[at]
            position[item] = next++
            if (item >= nn && !visited[item - nn]) {
                visited[item - nn] = true
                stackLevel.add(item - nn)
                stackAt.add(0)
            }
        }
        for (e in model.edges.indices) {
            if (hasElement(model.edges[e])) position[nn + nc + e] = next++
        }
        return position
    }

    /**
     * Whether [edge] has an element in the scene: every edge but an invisible link without a label,
     * which is neither drawn nor hit nor read out, and so is left out of the table and the drawing.
     */
    public fun hasElement(edge: FlowEdge): Boolean = edge.stroke != EdgeStroke.INVISIBLE || edge.label != null

    /**
     * Text centred on ([centerX], [centerY]); each line centred in the measured box, right-to-left
     * lines included. Spans and direction come from the [request] it was measured with, if any.
     */
    private fun text(
        value: String,
        measured: TextMeasurement,
        centerX: Double,
        centerY: Double,
        theme: Theme,
        color: ColorRef,
        request: TextRequest? = null,
    ): DrawOp.Text {
        val box = Box(centerX - measured.width / 2.0, centerY - measured.height / 2.0, measured.width, measured.height)
        val lines = ArrayList<TextLine>(measured.lines.size)
        for (line in measured.lines) {
            lines.add(TextLine(line.start, line.end, box.x + (box.width - line.width) / 2.0, box.y + line.baseline, line.width, line.rtl, line.hyphen))
        }
        val spans = request?.spans ?: emptyList()
        val direction = request?.direction ?: TextDirection.AUTO
        val weight = request?.weight ?: LABEL_WEIGHT
        val size = request?.size ?: theme.metrics.fontSize
        // The request's text: the label, cut when it is past the length limit, as it was measured.
        return DrawOp.Text(request?.text ?: value, size, weight, color, box, lines, spans, direction)
    }

    private fun polygon(points: List<Point>, fill: ColorRef?, stroke: Stroke?): DrawOp.Path {
        val commands = ArrayList<PathCommand>(points.size + 1)
        for (k in points.indices) {
            val p = points[k]
            commands.add(if (k == 0) PathCommand.MoveTo(p.x, p.y) else PathCommand.LineTo(p.x, p.y))
        }
        commands.add(PathCommand.Close)
        return DrawOp.Path(commands, fill, stroke)
    }

    /** Top, right, bottom, left. */
    private fun diamond(cx: Double, cy: Double, hw: Double, hh: Double): List<Point> {
        val points = ArrayList<Point>(4)
        points.add(Point(cx, cy - hh))
        points.add(Point(cx + hw, cy))
        points.add(Point(cx, cy + hh))
        points.add(Point(cx - hw, cy))
        return points
    }

    private fun boundsOf(points: List<Point>): Box {
        if (points.isEmpty()) return Box(0.0, 0.0, 0.0, 0.0)
        var minX = points[0].x
        var minY = points[0].y
        var maxX = points[0].x
        var maxY = points[0].y
        for (p in points) {
            if (p.x < minX) minX = p.x
            if (p.y < minY) minY = p.y
            if (p.x > maxX) maxX = p.x
            if (p.y > maxY) maxY = p.y
        }
        return Box(minX, minY, maxX - minX, maxY - minY)
    }

    /** What an edge end is read as: a node's label or a cluster's title. */
    private fun endLabel(model: FlowchartModel, end: Int): String {
        if (end < 0) return ""
        if (end < model.nodes.size) return speakable(model.nodes[end].label)
        return speakable(model.clusters[end - model.nodes.size].title)
    }

    private fun parentId(model: FlowchartModel, parent: String?, clusterIndex: Map<String, Int>): String? {
        if (parent == null) return null
        val j = clusterIndex[parent] ?: return null
        return model.clusters[j].elementId
    }

    /** Line breaks read as spaces. */
    private fun speakable(label: String): String = label.replace('\n', ' ')
}
