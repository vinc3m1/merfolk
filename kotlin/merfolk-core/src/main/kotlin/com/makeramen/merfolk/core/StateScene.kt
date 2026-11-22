package com.makeramen.merfolk.core

import com.makeramen.merfolk.core.layout.pele.EdgePath
import com.makeramen.merfolk.core.layout.pele.PathOp

// A state diagram's scene: internal. merfolk's drawing of what StateLayout.kt laid out, after the
// drawing half of Pele's state renderer (src/diagrams/state/render.ts at 3a2f075: which shapes, in
// which order, the title bar, the lines between regions, the note's folded corner), in neo-lite's
// tokens. Port changes line by line to StateScene.swift. Arithmetic only (tools/check-float-ops.sh).
//
// Draw order: composite states (outer before inner) with their titles and region lines, then the
// edges, then the edge labels, then the states, then the notes. Elements: drawn states and notes in
// model order, then the edges in model order, then the composite states in model order.

internal object StateScene {
    private const val CORNER = 10.0
    private const val FOLD = 8.0
    private const val CURVE_PIECES = 8
    private const val LABEL_PATCH_X = 8.0

    /** The note's colours: a palette slot whose colours are Mermaid's note colours (yellow, `#FACC15`). */
    private const val NOTE_SLOT = 7

    fun build(model: StateModel, laidOut: StateLaidOut, theme: Theme, report: AdaptationReport, control: Control): Scene {
        val g = theme.geometry
        val views = laidOut.views
        val cnodes = laidOut.nodes
        val lineColor = ColorRef.Token(Tokens.LINE_COLOR)
        val textColor = ColorRef.Token(Tokens.NODE_TEXT_COLOR)
        val background = ColorRef.Token(Tokens.BACKGROUND)
        val nodeFill = ColorRef.Token(Tokens.MAIN_BKG)
        val nodeBorder = ColorRef.Token(Tokens.NODE_BORDER)
        val shadow = ColorRef.Token(Tokens.SHADOW_COLOR)
        val sx = g.shadowOffsetX
        val sy = g.shadowOffsetY

        val clusterOps = ArrayList<DrawOp>()
        val edgeOps = ArrayList<DrawOp>()
        val labelOps = ArrayList<DrawOp>()
        val nodeOps = ArrayList<DrawOp>()
        val noteOps = ArrayList<DrawOp>()
        val nodeElements = arrayOfNulls<SceneElement>(model.nodes.size)
        val clusterElements = arrayOfNulls<SceneElement>(model.nodes.size)

        val idIndex = HashMap<String, Int>() // lookup only, never iterated
        for (k in model.nodes.indices) idIndex[model.nodes[k].id] = k

        // The last `click` for each state.
        val links = HashMap<String, StateLink>() // lookup only, never iterated
        for (link in model.links) links[link.id] = link

        // Dividers by the composite state they are in.
        val dividersOf = HashMap<Int, ArrayList<StateDivider>>() // lookup only, never iterated
        for (d in laidOut.dividers) dividersOf.getOrPut(d.owner) { ArrayList() }.add(d)

        for (i in laidOut.order) {
            if (!control.charge(1)) break
            val view = views[i]
            if (view.node < 0 || view.kind >= StateKind.REGION) continue
            val node = model.nodes[view.node]
            val c = cnodes[i]
            val style = view.style
            val fill = paint(style.fill, nodeFill)
            val border = stroke(style, nodeBorder, g.strokeWidth)
            val color = literal(style.color) ?: textColor
            val w = view.w
            val h = view.h
            val x = c.x - w / 2.0
            val y = c.y - h / 2.0
            val ops = ArrayList<DrawOp>()
            var hit: HitShape = HitShape.RoundedRect(Box(x, y, w, h), 0.0)
            var bounds = Box(x, y, w, h)
            when (view.kind) {
                StateKind.COMPOSITE -> {
                    val left = c.x - c.w / 2.0
                    val top = c.y - c.h / 2.0
                    val slot = node.colorIndex
                    val groupFill = paint(style.fill, if (slot == null) background else ColorRef.Token(Tokens.clusterFill(slot % Tokens.CLUSTER_SLOTS)))
                    val groupColor = if (slot == null) nodeBorder else ColorRef.Token(Tokens.clusterBorder(slot % Tokens.CLUSTER_SLOTS))
                    val groupBorder = stroke(style, groupColor, g.clusterStrokeWidth)
                    if (groupFill != null) ops.add(DrawOp.Rect(left + sx, top + sy, c.w, c.h, CORNER, shadow, null))
                    ops.add(DrawOp.Rect(left, top, c.w, c.h, CORNER, groupFill, groupBorder))
                    val label = view.label
                    if (view.titleH > 0.0 && label != null) {
                        val rule = groupBorder ?: Stroke(groupColor, g.clusterStrokeWidth, emptyList())
                        ops.add(DrawOp.Path(listOf(PathCommand.MoveTo(left, top + view.titleH), PathCommand.LineTo(left + c.w, top + view.titleH)), null, rule))
                        val titleColor = literal(style.color) ?: ColorRef.Token(Tokens.TITLE_COLOR)
                        ops.add(SceneText.centered(label.request, label.measured, view.titleX, top + view.titleH / 2.0, titleColor))
                    }
                    val dividers = dividersOf[i]
                    if (dividers != null) {
                        val dash = Stroke(groupColor, g.clusterStrokeWidth, listOf(4.0, 4.0))
                        for (d in dividers) {
                            val box = d.box
                            if (box != null) {
                                ops.add(DrawOp.Rect(box.x, box.y, box.width, box.height, CORNER, null, dash))
                            } else {
                                ops.add(DrawOp.Path(listOf(PathCommand.MoveTo(d.x1, d.y1), PathCommand.LineTo(d.x2, d.y2)), null, dash))
                            }
                        }
                    }
                    clusterOps.add(DrawOp.Group(node.elementId, ops))
                    val box = Box(left, top, c.w, c.h)
                    clusterElements[view.node] = SceneElement(
                        node.elementId, ElementKind.CLUSTER, box, HitShape.RoundedRect(box, CORNER), null,
                        speakable(node.label), 0, parentOf(model, node, idIndex), node.range,
                    )
                    continue
                }
                StateKind.START -> {
                    ops.add(SceneMarkers.stateStart(c.x, c.y, paint(style.fill, lineColor) ?: lineColor, 7.0))
                    hit = HitShape.Ellipse(c.x, c.y, 7.0, 7.0)
                }
                StateKind.END -> {
                    val ring = paint(style.stroke, lineColor) ?: lineColor
                    ops.addAll(SceneMarkers.stateEnd(c.x, c.y, ring, paint(style.fill, lineColor) ?: lineColor, background, 8.0))
                    hit = HitShape.Ellipse(c.x, c.y, 9.0, 9.0)
                }
                StateKind.CHOICE -> {
                    val points = diamond(c.x, c.y, w / 2.0, h / 2.0)
                    if (fill != null) {
                        val shifted = ArrayList<Point>(4)
                        for (p in points) shifted.add(Point(p.x + sx, p.y + sy))
                        ops.add(polygon(shifted, shadow, null))
                    }
                    ops.add(polygon(points, fill, border))
                    hit = HitShape.Polygon(points)
                }
                StateKind.FORK, StateKind.JOIN -> {
                    ops.add(DrawOp.Rect(x, y, w, h, 2.0, paint(style.fill, lineColor), null))
                }
                StateKind.NOTE -> {
                    val noteFill = ColorRef.Token(Tokens.clusterFill(NOTE_SLOT))
                    val noteBorder = Stroke(ColorRef.Token(Tokens.clusterBorder(NOTE_SLOT)), g.clusterStrokeWidth, emptyList())
                    val r = x + w
                    val b = y + h
                    val fold = r - FOLD
                    val corner = y + FOLD
                    ops.add(
                        DrawOp.Path(
                            listOf(
                                PathCommand.MoveTo(x, y), PathCommand.LineTo(fold, y), PathCommand.LineTo(r, corner),
                                PathCommand.LineTo(r, b), PathCommand.LineTo(x, b), PathCommand.Close,
                            ),
                            noteFill, noteBorder,
                        ),
                    )
                    ops.add(DrawOp.Path(listOf(PathCommand.MoveTo(fold, y), PathCommand.LineTo(fold, corner), PathCommand.LineTo(r, corner)), null, noteBorder))
                    val label = view.label
                    if (label != null) ops.add(SceneText.centered(label.request, label.measured, c.x, c.y, textColor))
                }
                else -> {
                    val radius = if (CORNER < h / 2.0) CORNER else h / 2.0
                    if (fill != null) ops.add(DrawOp.Rect(x + sx, y + sy, w, h, radius, shadow, null))
                    ops.add(DrawOp.Rect(x, y, w, h, radius, fill, border))
                    hit = HitShape.RoundedRect(Box(x, y, w, h), radius)
                    val label = view.label
                    if (view.kind == StateKind.STATE) {
                        if (label != null) ops.add(SceneText.centered(label.request, label.measured, c.x, c.y, color))
                    } else {
                        val lh = label?.measured?.height ?: 0.0
                        var at = y + 10.0 + lh
                        val rule = border ?: Stroke(nodeBorder, g.strokeWidth, emptyList())
                        ops.add(DrawOp.Path(listOf(PathCommand.MoveTo(x, at + 6.0), PathCommand.LineTo(x + w, at + 6.0)), null, rule))
                        if (label != null) ops.add(SceneText.centered(label.request, label.measured, c.x, at - lh / 2.0, color))
                        at += 14.0
                        for (line in view.lines) {
                            ops.add(SceneText.centered(line.request, line.measured, c.x, at + line.measured.height / 2.0, color))
                            at += line.measured.height
                        }
                    }
                }
            }
            if (view.kind == StateKind.START || view.kind == StateKind.END) bounds = Box(c.x - 9.0, c.y - 9.0, 18.0, 18.0)
            if (view.kind == StateKind.NOTE) noteOps.add(DrawOp.Group(node.elementId, ops)) else nodeOps.add(DrawOp.Group(node.elementId, ops))
            val link = links[node.id]
            val click = if (link == null) null else LinkUrl.format(unquote(link.url))?.let { FlowClick(it, "_blank", null, emptyList()) }
            val tooltip = if (link == null) null else unquote(link.tooltip).ifEmpty { null }
            nodeElements[view.node] = SceneElement(
                node.elementId, ElementKind.NODE, bounds, hit, null, spoken(node, view.kind), 0,
                parentOf(model, node, idIndex), node.range, click, tooltip,
            )
        }

        val edgeElements = ArrayList<SceneElement>(laidOut.routes.size)
        for (route in laidOut.routes) {
            if (!control.charge(1)) break
            val edge = model.edges[route.edge]
            val hitPoints = ArrayList<Point>()
            val commands = commands(route.path, hitPoints)
            val bounds = ArrayList<Point>(hitPoints)
            val ops = ArrayList<DrawOp>(3)
            if (edge.isNote) {
                ops.add(DrawOp.Path(commands, null, Stroke(nodeBorder, g.clusterStrokeWidth, listOf(3.0, 4.0))))
            } else {
                ops.add(DrawOp.Path(commands, null, Stroke(lineColor, g.strokeWidth, emptyList())))
                val p = route.path
                val marker = SceneMarkers.place(MarkerKind.BARB, p.ex, p.ey, p.edx, p.edy, lineColor, background, g.strokeWidth)
                ops.addAll(marker.ops)
                bounds.addAll(marker.points)
                hitPoints.add(Point(p.ex, p.ey))
            }
            edgeOps.add(DrawOp.Group(edge.elementId, ops))
            var labelBox: Box? = null
            val label = route.label
            if (label != null) {
                val text = SceneText.centered(label.request, label.measured, route.labelX, route.labelY, textColor)
                labelOps.add(DrawOp.Group(edge.elementId, SceneText.withBackground(text, ColorRef.Token(Tokens.EDGE_LABEL_BACKGROUND), LABEL_PATCH_X / 2.0, 0.0)))
                val box = SceneText.backgroundBox(text, LABEL_PATCH_X / 2.0, 0.0)
                labelBox = box
                bounds.add(Point(box.x, box.y))
                bounds.add(Point(box.x + box.width, box.y + box.height))
            }
            var said = endWords(model, laidOut, route.src) + " to " + endWords(model, laidOut, route.dst)
            if (!edge.label.isNullOrEmpty()) said = said + ": " + speakable(edge.label)
            edgeElements.add(
                SceneElement(edge.elementId, ElementKind.EDGE, boundsOf(bounds), HitShape.Polyline(hitPoints, g.strokeWidth / 2.0), labelBox, said, 0, null, edge.range),
            )
        }

        val ops = ArrayList<DrawOp>(clusterOps.size + edgeOps.size + labelOps.size + nodeOps.size + noteOps.size)
        ops.addAll(clusterOps)
        ops.addAll(edgeOps)
        ops.addAll(labelOps)
        ops.addAll(nodeOps)
        ops.addAll(noteOps)
        // Elements in table order; reading order is the table's.
        val table = ArrayList<SceneElement>()
        for (e in nodeElements) if (e != null) table.add(e)
        table.addAll(edgeElements)
        for (e in clusterElements) if (e != null) table.add(e)
        val elements = ArrayList<SceneElement>(table.size)
        for (k in table.indices) {
            val e = table[k]
            elements.add(
                SceneElement(e.id, e.kind, e.bounds, e.hitShape, e.labelBounds, e.accessibilityLabel, k, e.parent, e.sourceRange, e.click, e.tooltip),
            )
        }
        val sourceTheme = sourceTheme(model)
        var light = theme.light
        var dark = theme.dark
        if (sourceTheme.isNotEmpty()) {
            light = ThemeResolver.resolve(false, emptyList(), sourceTheme).palette(theme.light)
            dark = ThemeResolver.resolve(true, emptyList(), sourceTheme).palette(theme.dark)
        }
        return Scene(laidOut.width, laidOut.height, light, dark, ops, elements, report, model.accTitle ?: model.title, model.accDescr, sourceTheme)
    }

    /** The source's `themeVariables` as theme overrides. */
    fun sourceTheme(model: StateModel): List<ThemeOverride> {
        if (model.themeVariables.isEmpty()) return emptyList()
        val out = ArrayList<ThemeOverride>(model.themeVariables.size)
        for (v in model.themeVariables) out.add(ThemeOverride(v.name, v.value, v.range))
        return out
    }

    /** The element id of the composite state [node] is in (through regions and notes' groups), or null. */
    private fun parentOf(model: StateModel, node: StateNode, idIndex: Map<String, Int>): String? {
        var parent = node.parent
        var hops = 0
        while (parent != null && hops <= model.nodes.size) {
            val at = idIndex[parent] ?: return null
            val p = model.nodes[at]
            if (p.isGroup && p.shape == StateShape.COMPOSITE) return p.elementId
            // A note's group is at the top level; the note reads as inside its state's composite state.
            val owner = node.noteFor
            parent = if (p.shape == StateShape.NOTE_GROUP && owner != null) idIndex[owner]?.let { model.nodes[it].parent } else p.parent
            hops++
        }
        return null
    }

    private fun spoken(node: StateNode, kind: Int): String = when (kind) {
        StateKind.START -> "start"
        StateKind.END -> "end"
        StateKind.FORK -> "fork " + node.id
        StateKind.JOIN -> "join " + node.id
        StateKind.CHOICE -> "choice " + node.id
        StateKind.NOTE -> "note: " + speakable(node.label)
        else -> {
            var s = speakable(MarkdownLabel.parse(node.label).text)
            for (d in node.descriptions) s = s + ", " + speakable(MarkdownLabel.parse(d).text)
            s
        }
    }

    private fun endWords(model: StateModel, laidOut: StateLaidOut, view: Int): String {
        // An anchor inside a composite state reads as the composite.
        var at = view
        var hops = 0
        while (laidOut.views[at].node < 0 && hops <= laidOut.views.size) {
            at = laidOut.nodes[at].parent
            if (at < 0) return ""
            hops++
        }
        val v = laidOut.views[at]
        if (v.node < 0) return ""
        return spoken(model.nodes[v.node], v.kind)
    }

    /** Mermaid keeps the quotes of a click statement's strings and strips them when it draws. */
    private fun unquote(text: String): String {
        var from = 0
        var to = text.length
        while (from < to && text[from] == '"') from++
        while (to > from && text[to - 1] == '"') to--
        return text.substring(from, to)
    }

    private fun literal(color: Rgba?): ColorRef? = if (color == null) null else ColorRef.Literal(color)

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

    private fun speakable(label: String): String = label.replace('\n', ' ')

    private fun polygon(points: List<Point>, fill: ColorRef?, stroke: Stroke?): DrawOp.Path {
        val commands = ArrayList<PathCommand>(points.size + 1)
        for (k in points.indices) {
            val p = points[k]
            commands.add(if (k == 0) PathCommand.MoveTo(p.x, p.y) else PathCommand.LineTo(p.x, p.y))
        }
        commands.add(PathCommand.Close)
        return DrawOp.Path(commands, fill, stroke)
    }

    private fun diamond(cx: Double, cy: Double, hw: Double, hh: Double): List<Point> =
        listOf(Point(cx, cy - hh), Point(cx + hw, cy), Point(cx, cy + hh), Point(cx - hw, cy))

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

    /** [path] as scene commands; [hit] gets its points, each curve as [CURVE_PIECES] straight pieces. */
    private fun commands(path: EdgePath, hit: MutableList<Point>): List<PathCommand> {
        val out = ArrayList<PathCommand>(path.ops.size)
        var a = 0
        var atX = 0.0
        var atY = 0.0
        for (op in path.ops) {
            if (op == PathOp.MOVE || op == PathOp.LINE) {
                val x = path.args[a]
                val y = path.args[a + 1]
                a += 2
                out.add(if (op == PathOp.MOVE) PathCommand.MoveTo(x, y) else PathCommand.LineTo(x, y))
                hit.add(Point(x, y))
                atX = x
                atY = y
                continue
            }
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
        return out
    }
}
