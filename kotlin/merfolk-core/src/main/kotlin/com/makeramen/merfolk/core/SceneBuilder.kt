package com.makeramen.merfolk.core

import kotlin.math.sqrt

// Builds the scene from a planned layout: internal tier. Port changes line by line to SceneBuilder.swift.
// Arithmetic and sqrt only (tools/check-float-ops.sh).

@MerfolkInternal
public object SceneBuilder {
    /** Label text weight. Mermaid's flowchart labels use the regular weight. */
    public const val LABEL_WEIGHT: Int = 400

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

        val edgeOps = ArrayList<DrawOp>()
        val labelOps = ArrayList<DrawOp>()
        val nodeOps = ArrayList<DrawOp>()
        val nodeElements = ArrayList<SceneElement>()
        val edgeElements = ArrayList<SceneElement>()

        // Reading order: nodes by rank, then position in the rank, then model order; then edges in
        // model order.
        val readingOrder = ArrayList<Int>(model.nodes.size)
        for (i in model.nodes.indices) readingOrder.add(i)
        val sortedReading = readingOrder.sortedWith(
            Comparator { a, b ->
                val na = layout.nodes[a]
                val nb = layout.nodes[b]
                if (na.rank != nb.rank) {
                    na.rank.compareTo(nb.rank)
                } else if (na.order != nb.order) {
                    na.order.compareTo(nb.order)
                } else {
                    a.compareTo(b)
                }
            },
        )
        val nodeReading = IntArray(model.nodes.size)
        for (k in sortedReading.indices) nodeReading[sortedReading[k]] = k

        for (e in model.edges.indices) {
            if (!control.charge(1)) break
            val edge = model.edges[e]
            val routed = layout.edges[e]
            val width = if (edge.stroke == EdgeStroke.THICK) g.thickStrokeWidth else g.strokeWidth
            val dash = if (edge.stroke == EdgeStroke.DOTTED) listOf(g.dottedDash, g.dottedGap) else emptyList()
            val points = routed.points
            val ops = ArrayList<DrawOp>()
            val linePoints = ArrayList<Point>(points)
            val boundsPoints = ArrayList<Point>(points)
            if (edge.head == EdgeHead.ARROW && points.size >= 2) {
                val tip = points[points.size - 1]
                val before = points[points.size - 2]
                val dx = tip.x - before.x
                val dy = tip.y - before.y
                val len = sqrt(dx * dx + dy * dy)
                if (len > 0.0) {
                    val ux = dx / len
                    val uy = dy / len
                    val inset = if (g.arrowLineInset < len) g.arrowLineInset else len
                    linePoints[linePoints.size - 1] = Point(tip.x - ux * inset, tip.y - uy * inset)
                    val baseX = tip.x - ux * g.arrowLength
                    val baseY = tip.y - uy * g.arrowLength
                    val half = g.arrowWidth / 2.0
                    val leftX = baseX - uy * half
                    val leftY = baseY + ux * half
                    val rightX = baseX + uy * half
                    val rightY = baseY - ux * half
                    ops.add(polyline(linePoints, null, Stroke(lineColor, width, dash)))
                    val arrow = ArrayList<PathCommand>(4)
                    arrow.add(PathCommand.MoveTo(tip.x, tip.y))
                    arrow.add(PathCommand.LineTo(leftX, leftY))
                    arrow.add(PathCommand.LineTo(rightX, rightY))
                    arrow.add(PathCommand.Close)
                    ops.add(DrawOp.Path(arrow, lineColor, null))
                    boundsPoints.add(Point(leftX, leftY))
                    boundsPoints.add(Point(rightX, rightY))
                } else {
                    ops.add(polyline(linePoints, null, Stroke(lineColor, width, dash)))
                }
            } else {
                ops.add(polyline(linePoints, null, Stroke(lineColor, width, dash)))
            }
            edgeOps.add(DrawOp.Group(edge.elementId, ops))

            val label = routed.label
            val measured = planned.edgeLabels[e]
            if (label != null && measured != null && edge.label != null) {
                val labelGroup = ArrayList<DrawOp>(2)
                labelGroup.add(DrawOp.Rect(label.x, label.y, label.width, label.height, 0.0, ColorRef.Token(Tokens.EDGE_LABEL_BACKGROUND), null))
                val request = planned.labels.requests[planned.labels.edgeRequest[e]]
                labelGroup.add(text(edge.label, measured, label.x + label.width / 2.0, label.y + label.height / 2.0, theme, textColor, request))
                labelOps.add(DrawOp.Group(edge.elementId, labelGroup))
                boundsPoints.add(Point(label.x, label.y))
                boundsPoints.add(Point(label.x + label.width, label.y + label.height))
            }
            val fromLabel = labelOf(model, edge.from)
            val toLabel = labelOf(model, edge.to)
            var spoken = "$fromLabel to $toLabel"
            if (edge.label != null) spoken = spoken + ": " + speakable(edge.label)
            edgeElements.add(
                SceneElement(
                    edge.elementId, ElementKind.EDGE, boundsOf(boundsPoints),
                    HitShape.Polyline(points, width / 2.0), label, spoken,
                    model.nodes.size + e, null, edge.range,
                ),
            )
        }

        val sx = g.shadowOffsetX
        val sy = g.shadowOffsetY
        val fill = ColorRef.Token(Tokens.MAIN_BKG)
        val shadow = ColorRef.Token(Tokens.SHADOW_COLOR)
        val border = Stroke(ColorRef.Token(Tokens.NODE_BORDER), g.strokeWidth, emptyList())
        for (i in model.nodes.indices) {
            if (!control.charge(1)) break
            val node = model.nodes[i]
            val placed = layout.nodes[i]
            val input = planned.graph.nodes[i]
            val x = placed.centerX - placed.width / 2.0
            val y = placed.centerY - placed.height / 2.0
            val ops = ArrayList<DrawOp>(3)
            val hit: HitShape
            when (node.shape) {
                NodeShape.DIAMOND -> {
                    val points = diamond(placed.centerX, placed.centerY, placed.width / 2.0, placed.height / 2.0)
                    val shifted = ArrayList<Point>(4)
                    for (p in points) shifted.add(Point(p.x + sx, p.y + sy))
                    ops.add(polygon(shifted, shadow, null))
                    ops.add(polygon(points, fill, border))
                    hit = HitShape.Polygon(points)
                }
                NodeShape.CIRCLE -> {
                    val rx = placed.width / 2.0
                    val ry = placed.height / 2.0
                    ops.add(DrawOp.Ellipse(placed.centerX + sx, placed.centerY + sy, rx, ry, shadow, null))
                    ops.add(DrawOp.Ellipse(placed.centerX, placed.centerY, rx, ry, fill, border))
                    hit = HitShape.Ellipse(placed.centerX, placed.centerY, rx, ry)
                }
                else -> {
                    val r = Outline.clampRadius(input.cornerRadius, placed.width / 2.0, placed.height / 2.0)
                    ops.add(DrawOp.Rect(x + sx, y + sy, placed.width, placed.height, r, shadow, null))
                    ops.add(DrawOp.Rect(x, y, placed.width, placed.height, r, fill, border))
                    hit = HitShape.RoundedRect(Box(x, y, placed.width, placed.height), r)
                }
            }
            val request = planned.labels.requests[planned.labels.nodeRequest[i]]
            ops.add(text(node.label, planned.nodeLabels[i], placed.centerX, placed.centerY, theme, textColor, request))
            nodeOps.add(DrawOp.Group(node.elementId, ops))
            nodeElements.add(
                SceneElement(
                    node.elementId, ElementKind.NODE, Box(x, y, placed.width, placed.height), hit, null,
                    speakable(node.label), nodeReading[i], null, node.range,
                ),
            )
        }

        val ops = ArrayList<DrawOp>(edgeOps.size + labelOps.size + nodeOps.size)
        ops.addAll(edgeOps)
        ops.addAll(labelOps)
        ops.addAll(nodeOps)
        val elements = ArrayList<SceneElement>(nodeElements.size + edgeElements.size)
        elements.addAll(nodeElements)
        elements.addAll(edgeElements)
        return Scene(layout.width, layout.height, theme.light, theme.dark, ops, elements, planned.report)
    }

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
            lines.add(TextLine(line.start, line.end, box.x + (box.width - line.width) / 2.0, box.y + line.baseline, line.width, line.rtl))
        }
        val spans = request?.spans ?: emptyList()
        val direction = request?.direction ?: TextDirection.AUTO
        val weight = request?.weight ?: LABEL_WEIGHT
        return DrawOp.Text(value, theme.metrics.fontSize, weight, color, box, lines, spans, direction)
    }

    private fun polyline(points: List<Point>, fill: ColorRef?, stroke: Stroke?): DrawOp.Path {
        val commands = ArrayList<PathCommand>(points.size)
        for (k in points.indices) {
            val p = points[k]
            commands.add(if (k == 0) PathCommand.MoveTo(p.x, p.y) else PathCommand.LineTo(p.x, p.y))
        }
        return DrawOp.Path(commands, fill, stroke)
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

    private fun labelOf(model: FlowchartModel, id: String): String {
        for (node in model.nodes) {
            if (node.id == id) return speakable(node.label)
        }
        return id
    }

    /** Line breaks read as spaces. */
    private fun speakable(label: String): String = label.replace('\n', ' ')
}
