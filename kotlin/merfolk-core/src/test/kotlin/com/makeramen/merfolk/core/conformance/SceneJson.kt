package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.Box
import com.makeramen.merfolk.core.ColorRef
import com.makeramen.merfolk.core.DrawOp
import com.makeramen.merfolk.core.ElementKind
import com.makeramen.merfolk.core.FontRole
import com.makeramen.merfolk.core.HitShape
import com.makeramen.merfolk.core.Palette
import com.makeramen.merfolk.core.PathCommand
import com.makeramen.merfolk.core.PlannedLayout
import com.makeramen.merfolk.core.Point
import com.makeramen.merfolk.core.Scene
import com.makeramen.merfolk.core.Stroke
import com.makeramen.merfolk.core.TextDirection
import com.makeramen.merfolk.core.TextSpan

// `layout.json` and `scene.json` (conformance/README.md, "layout.json and scene.json").
// Port changes line by line to swift/Tests/MerfolkCoreTests/SceneJson.swift.

internal object SceneJson {
    fun layout(planned: PlannedLayout): JsonValue {
        val model = planned.model
        val layout = planned.layout
        val nodes = ArrayList<JsonValue>()
        for (i in model.nodes.indices) {
            val n = layout.nodes[i]
            nodes.add(
                JsonObject(
                    mapOf(
                        "id" to JsonString(model.nodes[i].elementId),
                        "centerX" to Json.decimal(n.centerX),
                        "centerY" to Json.decimal(n.centerY),
                        "width" to Json.decimal(n.width),
                        "height" to Json.decimal(n.height),
                    ),
                ),
            )
        }
        val clusters = ArrayList<JsonValue>()
        for (j in model.clusters.indices) {
            val c = layout.clusters[j]
            clusters.add(
                JsonObject(
                    mapOf(
                        "id" to JsonString(model.clusters[j].elementId),
                        "box" to box(c.box),
                        "titleX" to Json.decimal(c.titleX),
                        "titleY" to Json.decimal(c.titleY),
                        "titleOverEdges" to JsonBool(c.titleOverEdges),
                        "direction" to JsonString(c.direction.name),
                    ),
                ),
            )
        }
        val edges = ArrayList<JsonValue>()
        for (e in model.edges.indices) {
            val edge = layout.edges[e]
            val label = edge.label
            edges.add(
                JsonObject(
                    mapOf(
                        "id" to JsonString(model.edges[e].elementId),
                        "points" to points(edge.points),
                        "axes" to JsonArray(edge.axes.map { Json.integer(it) }),
                        "sides" to JsonArray(listOf(Json.integer(edge.startSide), Json.integer(edge.endSide))),
                        "loop" to (if (edge.loop < 0) JsonNull else Json.integer(edge.loop)),
                        "loopSideways" to JsonBool(edge.loopSideways),
                        "label" to (if (label == null) JsonNull else box(label)),
                    ),
                ),
            )
        }
        return JsonObject(
            mapOf(
                "width" to Json.decimal(layout.width),
                "height" to Json.decimal(layout.height),
                "nodes" to JsonArray(nodes),
                "clusters" to JsonArray(clusters),
                "edges" to JsonArray(edges),
            ),
        )
    }

    fun scene(scene: Scene): JsonValue = JsonObject(
        mapOf(
            "width" to Json.decimal(scene.width),
            "height" to Json.decimal(scene.height),
            "palettes" to JsonObject(mapOf("light" to palette(scene.light), "dark" to palette(scene.dark))),
            "ops" to JsonArray(scene.ops.map { op(it) }),
            "elements" to JsonArray(
                scene.elements.map { el ->
                    val labelBounds = el.labelBounds
                    JsonObject(
                        mapOf(
                            "id" to JsonString(el.id),
                            "kind" to JsonString(kind(el.kind)),
                            "bounds" to box(el.bounds),
                            "hitShape" to hitShape(el.hitShape),
                            "labelBounds" to (if (labelBounds == null) JsonNull else box(labelBounds)),
                            "accessibilityLabel" to JsonString(el.accessibilityLabel),
                            "accessibilityOrder" to Json.integer(el.accessibilityOrder),
                            "parent" to (el.parent?.let { JsonString(it) } ?: JsonNull),
                            "sourceRange" to Fixtures.rangeJson(el.sourceRange),
                        ),
                    )
                },
            ),
            "report" to JsonObject(
                mapOf(
                    "adaptations" to JsonArray(scene.report.adaptations.map { JsonString(it) }),
                    "measurerFallback" to JsonBool(scene.report.measurerFallback),
                ),
            ),
        ),
    )

    private fun kind(k: ElementKind): String = when (k) {
        ElementKind.NODE -> "node"
        ElementKind.EDGE -> "edge"
        ElementKind.CLUSTER -> "cluster"
    }

    private fun palette(p: Palette): JsonValue {
        val members = LinkedHashMap<String, JsonValue>()
        for (entry in p.entries) members[entry.name] = JsonString(entry.color.hex())
        return JsonObject(members)
    }

    private fun color(c: ColorRef?): JsonValue = when (c) {
        null -> JsonNull
        is ColorRef.Token -> JsonObject(mapOf("token" to JsonString(c.name)))
        is ColorRef.Literal -> JsonObject(mapOf("literal" to JsonString(c.color.hex())))
    }

    private fun stroke(s: Stroke?): JsonValue {
        if (s == null) return JsonNull
        return JsonObject(
            mapOf(
                "color" to color(s.color),
                "width" to Json.decimal(s.width),
                "dash" to JsonArray(s.dash.map { Json.decimal(it) }),
            ),
        )
    }

    private fun op(op: DrawOp): JsonValue = when (op) {
        is DrawOp.Group -> JsonObject(
            mapOf("op" to JsonString("group"), "element" to JsonString(op.elementId), "ops" to JsonArray(op.ops.map { op(it) })),
        )
        is DrawOp.Path -> JsonObject(
            mapOf(
                "op" to JsonString("path"),
                "commands" to JsonArray(op.commands.map { command(it) }),
                "fill" to color(op.fill),
                "stroke" to stroke(op.stroke),
            ),
        )
        is DrawOp.Rect -> JsonObject(
            mapOf(
                "op" to JsonString("rect"),
                "x" to Json.decimal(op.x),
                "y" to Json.decimal(op.y),
                "width" to Json.decimal(op.width),
                "height" to Json.decimal(op.height),
                "cornerRadius" to Json.decimal(op.cornerRadius),
                "fill" to color(op.fill),
                "stroke" to stroke(op.stroke),
            ),
        )
        is DrawOp.Ellipse -> JsonObject(
            mapOf(
                "op" to JsonString("ellipse"),
                "centerX" to Json.decimal(op.centerX),
                "centerY" to Json.decimal(op.centerY),
                "radiusX" to Json.decimal(op.radiusX),
                "radiusY" to Json.decimal(op.radiusY),
                "fill" to color(op.fill),
                "stroke" to stroke(op.stroke),
            ),
        )
        is DrawOp.Text -> text(op)
    }

    /**
     * A text op. `spans` is written only when there are some, `direction` only when it is not
     * `auto` and a line's `rtl` only when true, so files from before these existed stay as they were.
     */
    private fun text(op: DrawOp.Text): JsonValue {
        val members = LinkedHashMap<String, JsonValue>()
        members["op"] = JsonString("text")
        members["text"] = JsonString(op.text)
        members["size"] = Json.decimal(op.size)
        members["weight"] = Json.integer(op.weight)
        members["color"] = color(op.color)
        members["box"] = box(op.box)
        members["lines"] = JsonArray(
            op.lines.map { line ->
                val l = LinkedHashMap<String, JsonValue>()
                l["start"] = Json.integer(line.start)
                l["end"] = Json.integer(line.end)
                l["x"] = Json.decimal(line.x)
                l["baseline"] = Json.decimal(line.baseline)
                l["width"] = Json.decimal(line.width)
                if (line.rtl) l["rtl"] = JsonBool(true)
                JsonObject(l)
            },
        )
        if (op.spans.isNotEmpty()) members["spans"] = JsonArray(op.spans.map { span(it) })
        when (op.direction) {
            TextDirection.AUTO -> {}
            TextDirection.LTR -> members["direction"] = JsonString("ltr")
            TextDirection.RTL -> members["direction"] = JsonString("rtl")
        }
        return JsonObject(members)
    }

    fun span(span: TextSpan): JsonValue = JsonObject(
        mapOf(
            "start" to Json.integer(span.start),
            "end" to Json.integer(span.end),
            "weight" to Json.integer(span.style.weight),
            "italic" to JsonBool(span.style.italic),
            "role" to JsonString(if (span.style.role == FontRole.MONOSPACE) "monospace" else "body"),
        ),
    )

    private fun command(c: PathCommand): JsonValue = when (c) {
        is PathCommand.MoveTo -> JsonObject(mapOf("cmd" to JsonString("M"), "x" to Json.decimal(c.x), "y" to Json.decimal(c.y)))
        is PathCommand.LineTo -> JsonObject(mapOf("cmd" to JsonString("L"), "x" to Json.decimal(c.x), "y" to Json.decimal(c.y)))
        is PathCommand.CubicTo -> JsonObject(
            mapOf(
                "cmd" to JsonString("C"),
                "x1" to Json.decimal(c.x1),
                "y1" to Json.decimal(c.y1),
                "x2" to Json.decimal(c.x2),
                "y2" to Json.decimal(c.y2),
                "x" to Json.decimal(c.x),
                "y" to Json.decimal(c.y),
            ),
        )
        PathCommand.Close -> JsonObject(mapOf("cmd" to JsonString("Z")))
    }

    private fun hitShape(h: HitShape): JsonValue = when (h) {
        is HitShape.RoundedRect -> JsonObject(
            mapOf("type" to JsonString("roundedRect"), "box" to box(h.box), "cornerRadius" to Json.decimal(h.cornerRadius)),
        )
        is HitShape.Ellipse -> JsonObject(
            mapOf(
                "type" to JsonString("ellipse"),
                "centerX" to Json.decimal(h.centerX),
                "centerY" to Json.decimal(h.centerY),
                "radiusX" to Json.decimal(h.radiusX),
                "radiusY" to Json.decimal(h.radiusY),
            ),
        )
        is HitShape.Polygon -> JsonObject(mapOf("type" to JsonString("polygon"), "points" to points(h.points)))
        is HitShape.Polyline -> JsonObject(
            mapOf("type" to JsonString("polyline"), "points" to points(h.points), "halfWidth" to Json.decimal(h.halfWidth)),
        )
    }

    private fun points(list: List<Point>): JsonValue =
        JsonArray(list.map { JsonObject(mapOf("x" to Json.decimal(it.x), "y" to Json.decimal(it.y))) })

    private fun box(b: Box): JsonValue = JsonObject(
        mapOf("x" to Json.decimal(b.x), "y" to Json.decimal(b.y), "width" to Json.decimal(b.width), "height" to Json.decimal(b.height)),
    )
}
