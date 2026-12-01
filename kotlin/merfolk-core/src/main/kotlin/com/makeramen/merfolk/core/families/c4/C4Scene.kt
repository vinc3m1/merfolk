package com.makeramen.merfolk.core

import kotlin.math.abs
import kotlin.math.sqrt

// The C4 diagram's layout and scene: internal. Port changes line by line to C4Scene.swift.
// Arithmetic and square roots only (tools/check-float-ops.sh).
//
// As authored, the geometry is Mermaid 12.2.0's C4 renderer (diagrams/c4/c4Renderer.ts, svgDraw.ts and
// c4ShapeAdapter.ts, with the shared shapes it draws elements with: rendering-elements/shapes/
// roundedRect.ts, person.ts, cylinder.ts, tiltedCylinder.ts, subroutine.ts and c4LabelHelper.ts, and
// intersect/intersect-rect.js; MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist; see
// THIRD_PARTY_NOTICES.md), with its default `c4` settings:
// - The grid: each boundary's elements in rows (`Bounds.insert`: 50 apart, a new row past
//   `c4ShapeInRow` elements or past the width limit, which is the screen's width, 1920, at the top and
//   that over `min(c4BoundaryInRow, boundaries)` inside), then the boundaries inside it, `c4BoundaryInRow`
//   to a row, each pushed down by the height of its own name, type and description; every boundary,
//   the unnamed `global` one too, is measured that way.
// - Elements: Mermaid's shapes for each type (`resolveNodeShape`): a person (a head of 0.23 times the
//   width above a rounded body), a rounded box, a cylinder (databases), a cylinder on its side (queues)
//   or a framed box (`$shape="component"`), at least 216 wide, around a label of the name (bold), the
//   type line (`[Software System]`, `[Container: Node.js]`) and the description, wrapped at the width
//   less 20 each side, 3 apart.
// - Boundaries: a dashed rectangle (solid for deployment nodes) with the name, `[type]` and
//   description centred at its top.
// - Relationships: from where the line between the two centres leaves one shape to where it enters the
//   other (each shape's own intersection; a person's is its outline exactly, where Mermaid uses a
//   polygon of 24 and 12 points a curve, which needs trigonometry), the first straight and the others
//   Mermaid's quadratic curve, written as the cubic with the same points; an arrowhead at the end
//   (`Rel_Back` at the start instead, `BiRel` at both); the label from the middle rightwards, the
//   technology in brackets under it.
// - The canvas: Mermaid's viewBox, 60 taller with a title, which is drawn where Mermaid puts it, grown
//   on every side to hold what is drawn past it (a text wider than its box, a moved label), with
//   `$offsetX` and `$offsetY` at most the diagram's own width and height.
//
// Adaptive, for a bounded width the authored layout does not fit at readable size
// (Adaptations.WRAP_ROWS): the same grid with the width limit at the width class's floor less the
// margins each nesting level adds, one boundary to a row, the margins 12 instead of 50, each element at
// most as wide as its level leaves, boundary texts wrapped at their room and the elements below them
// (the box at least as wide as its texts), relationship labels centred on their lines, wrapped, on a
// patch of the page's colour and moved along the line to where they cover no element's or boundary's
// text. A layout that is still too wide (very deep nesting) is drawn anyway, for the view to pan.

internal object C4Scene {
    // Mermaid 12.2.0's `c4` defaults and the fonts its styles give.
    private const val SCREEN = 1920.0
    private const val NAME_SIZE = 14.0
    private const val TYPE_SIZE = 10.5 // 0.75em
    private const val DESCR_SIZE = 11.48 // 0.82em
    private const val SECTION_GAP = 3.0
    private const val MIN_WRAP = 32.0
    private const val BOUNDARY_SIZE = 16.0 // boundaryFontSize + 2, bold
    private const val BOUNDARY_TYPE_SIZE = 14.0
    private const val BOUNDARY_DESCR_SIZE = 12.0
    private const val MESSAGE_SIZE = 12.0
    private const val TITLE_SIZE = 16.0
    private const val TITLE_ROOM = 60.0
    private const val ELEMENT_STROKE = 2.0
    private const val CORNER = 12.0
    private const val BOUNDARY_CORNER = 2.5
    private const val FRAME = 8.0
    private const val KAPPA = 0.5522847498307936

    // The adaptive layout's margins.
    private const val TIGHT = 12.0
    private const val MIN_ELEMENT = 120.0

    // Element forms.
    private const val ROUNDED = 0
    private const val PERSON = 1
    private const val CYLINDER = 2
    private const val QUEUE = 3
    private const val FRAMED = 4
    private const val BOUNDARY = 5

    /** The theme tokens a C4 scene adds to the palettes. */
    const val BOUNDARY_STROKE = "c4BoundaryStroke"
    const val BOUNDARY_TEXT = "c4BoundaryText"
    const val REL_LINE = "c4RelLine"
    const val REL_TEXT = "c4RelText"
    const val ARROW = "c4Arrow"
    const val TITLE_TEXT = "c4TitleText"

    private val TOKENS = arrayOf(BOUNDARY_STROKE, BOUNDARY_TEXT, REL_LINE, REL_TEXT, ARROW, TITLE_TEXT)

    private val GREY = Rgba(0x44, 0x44, 0x44, 0xff)
    private val BLACK = Rgba(0x00, 0x00, 0x00, 0xff)
    private val WHITE = Rgba(0xff, 0xff, 0xff, 0xff)

    /**
     * The C4 tokens: Mermaid's own colours in the light scheme (`#444444` for boundaries and
     * relationships, black arrowheads, the title in `textColor`); in the dark scheme, where Mermaid draws
     * the same `#444444` on the dark page, the dark theme's `lineColor` and `textColor`.
     * [ResolvedColors.scenePalette] derives them again when a view resolves host colours.
     */
    fun derived(resolved: ResolvedColors, dark: Boolean): List<PaletteEntry> {
        val text = resolved.color("textColor") ?: BLACK
        if (!dark) {
            return listOf(
                PaletteEntry(BOUNDARY_STROKE, GREY), PaletteEntry(BOUNDARY_TEXT, GREY), PaletteEntry(REL_LINE, GREY),
                PaletteEntry(REL_TEXT, GREY), PaletteEntry(ARROW, BLACK), PaletteEntry(TITLE_TEXT, text),
            )
        }
        val line = resolved.color("lineColor") ?: GREY
        return listOf(
            PaletteEntry(BOUNDARY_STROKE, line), PaletteEntry(BOUNDARY_TEXT, text), PaletteEntry(REL_LINE, line),
            PaletteEntry(REL_TEXT, text), PaletteEntry(ARROW, line), PaletteEntry(TITLE_TEXT, text),
        )
    }

    /** [theme]'s palette for [dark] with the C4 tokens added, resolved with [source] overrides. */
    fun palette(theme: Theme, dark: Boolean, source: List<ThemeOverride>, control: Control): Palette {
        val base = if (dark) theme.dark else theme.light
        val resolved = ThemeResolver.forScene(dark, source, control)
        val entries = ArrayList<PaletteEntry>(base.entries.size + TOKENS.size)
        for (e in base.entries) entries.add(PaletteEntry(e.name, resolved.color(e.name) ?: e.color))
        entries.addAll(derived(resolved, dark))
        return Palette(entries)
    }

    /** Mermaid's `<type>_bg_color` and `<type>_border_color` defaults, by `typeC4Shape`. */
    private fun defaultColors(kind: String): Array<Rgba>? = when (kind) {
        "person" -> arrayOf(rgb(0x08427B), rgb(0x073B6F))
        "external_person" -> arrayOf(rgb(0x686868), rgb(0x8A8A8A))
        "system", "system_db", "system_queue" -> arrayOf(rgb(0x1168BD), rgb(0x3C7FC0))
        "external_system", "external_system_db", "external_system_queue" -> arrayOf(rgb(0x999999), rgb(0x8A8A8A))
        "container", "container_db", "container_queue" -> arrayOf(rgb(0x438DD5), rgb(0x3C7FC0))
        "external_container", "external_container_db", "external_container_queue" -> arrayOf(rgb(0xB3B3B3), rgb(0xA6A6A6))
        "component", "component_db", "component_queue" -> arrayOf(rgb(0x85BBF0), rgb(0x78A8D8))
        "external_component", "external_component_db", "external_component_queue" -> arrayOf(rgb(0xCCCCCC), rgb(0xBFBFBF))
        else -> null
    }

    private fun rgb(v: Int): Rgba = Rgba((v shr 16) and 0xff, (v shr 8) and 0xff, v and 0xff, 0xff)

    // ---- What is drawn ----

    /**
     * The boundaries and elements Mermaid's renderer reaches, in its order: from the boundaries whose
     * parent is `''` (the `global` one), each boundary's elements, then the boundaries inside it. A
     * boundary given again inside itself (c4Db finds it by its alias) becomes its own parent, and neither
     * reaches it. Each boundary is visited once, which only guards: c4Db's aliases are unique, so no
     * boundary list leads back to a boundary already reached. [boundaries] in drawing order, with
     * each one's [depth] (the top 0) and [parentOf] (the drawn boundary it is inside, -1 at the top);
     * [shapes] in drawing order, each with [shapeParent], the boundary it is in.
     */
    private class Reach(
        val boundaries: IntArray,
        val depth: IntArray,
        val parentOf: IntArray,
        val shapes: IntArray,
        val shapeParent: IntArray,
        val children: Array<IntArray>,
        val members: Array<IntArray>,
        val roots: IntArray,
    )

    private fun reach(model: C4Model): Reach {
        val nb = model.boundaries.size
        val aliases = arrayOfNulls<C4Value>(nb)
        val parents = arrayOfNulls<C4Value>(nb)
        for (k in 0 until nb) {
            aliases[k] = model.boundaries[k].field("alias")
            parents[k] = model.boundaries[k].field("parentBoundary")
        }
        val members = Array(nb) { IntArray(0) }
        val children = Array(nb) { IntArray(0) }
        val visited = BooleanArray(nb)
        val order = ArrayList<Int>()
        val depth = IntArray(nb)
        val parentOf = IntArray(nb) { -1 }
        val shapes = ArrayList<Int>()
        val shapeParent = ArrayList<Int>()
        val roots = ArrayList<Int>()
        val empty = C4Value.str("")
        for (k in 0 until nb) if (empty.same(parents[k])) roots.add(k)
        // Depth first, in Mermaid's order: a stack of (boundary list, next index).
        val lists = ArrayList<IntArray>()
        val next = ArrayList<Int>()
        val owners = ArrayList<Int>()
        val rootList = roots.toIntArray()
        for (r in rootList) visited[r] = true
        lists.add(rootList)
        next.add(0)
        owners.add(-1)
        while (lists.isNotEmpty()) {
            val top = lists.size - 1
            val list = lists[top]
            val i = next[top]
            if (i >= list.size) {
                lists.removeAt(top)
                next.removeAt(top)
                owners.removeAt(top)
                continue
            }
            next[top] = i + 1
            val b = list[i]
            order.add(b)
            depth[b] = top
            parentOf[b] = owners[top]
            val alias = aliases[b]
            val mine = ArrayList<Int>()
            for (s in model.elements.indices) {
                if (alias != null && alias.same(model.elements[s].field("parentBoundary"))) {
                    mine.add(s)
                    shapes.add(s)
                    shapeParent.add(b)
                }
            }
            members[b] = mine.toIntArray()
            val kids = ArrayList<Int>()
            for (c in 0 until nb) {
                if (!visited[c] && alias != null && alias.same(parents[c])) {
                    visited[c] = true
                    kids.add(c)
                }
            }
            children[b] = kids.toIntArray()
            if (kids.isNotEmpty()) {
                lists.add(children[b])
                next.add(0)
                owners.add(b)
            }
        }
        return Reach(order.toIntArray(), depth, parentOf, shapes.toIntArray(), shapeParent.toIntArray(), children, members, rootList)
    }

    /** Whether boundary [k] is Mermaid's `global` one, which is laid out but never drawn. */
    private fun isGlobal(model: C4Model, k: Int): Boolean = model.boundaries[k].field("alias")?.string == "global"

    /**
     * The element ids of [model]'s scene, in its element-table order: the elements drawn, the boundaries
     * drawn (not `global`), then the relationships whose two ends are drawn.
     */
    fun elementIds(model: C4Model): List<String> {
        val r = reach(model)
        val ids = ArrayList<String>()
        for (s in r.shapes) ids.add(model.elements[s].elementId)
        for (b in r.boundaries) if (!isGlobal(model, b)) ids.add(model.boundaries[b].elementId)
        val drawnShapes = BooleanArray(model.elements.size)
        for (s in r.shapes) drawnShapes[s] = true
        val drawnBoundaries = BooleanArray(model.boundaries.size)
        for (b in r.boundaries) if (!isGlobal(model, b)) drawnBoundaries[b] = true
        for (rel in model.rels) {
            if (end(model, rel.field("from"), drawnShapes, drawnBoundaries) != null && end(model, rel.field("to"), drawnShapes, drawnBoundaries) != null) {
                ids.add(rel.elementId)
            }
        }
        return ids
    }

    /**
     * getC4Shape(alias): the element with [alias], else the boundary; as an index (elements first,
     * boundaries after them), or null when it is not drawn.
     */
    private fun end(model: C4Model, alias: C4Value?, drawnShapes: BooleanArray, drawnBoundaries: BooleanArray): Int? {
        if (alias == null) return null
        for (s in model.elements.indices) {
            if (alias.same(model.elements[s].field("alias"))) return if (drawnShapes[s]) s else null
        }
        for (b in model.boundaries.indices) {
            if (alias.same(model.boundaries[b].field("alias"))) return if (drawnBoundaries[b]) model.elements.size + b else null
        }
        return null
    }

    // ---- Texts ----

    /** A text as Mermaid's SVG shows it: `<br>` breaks lines; a line break in the text is a space. */
    private fun shown(s: String): String = MermaidLexing.breakLines(LabelText.oneLine(s))

    /** An element's label lines: the name, the type line, the description (each only when not empty). */
    private fun sections(e: C4Element): Array<String> {
        val kind = e.kind
        var base = if (kind.startsWith("external_")) kind.substring(9) else kind
        if (base.endsWith("_db")) base = base.substring(0, base.length - 3) else if (base.endsWith("_queue")) base = base.substring(0, base.length - 6)
        val stereotype = when (base) {
            "person" -> "Person"
            "system" -> "Software System"
            "container" -> "Container"
            "component" -> "Component"
            else -> base.replace('_', ' ')
        }
        val techn = e.techn ?: ""
        val type = if (techn.isNotEmpty()) "[$stereotype: $techn]" else "[$stereotype]"
        return arrayOf(e.label, type, e.descr ?: "")
    }

    private fun stereotypeName(e: C4Element): String {
        val s = sections(e)[1]
        val colon = s.indexOf(':')
        return if (colon >= 0) s.substring(1, colon) else s.substring(1, s.length - 1)
    }

    /** resolveNodeShape: an explicit `$shape` or `$sprite` keyword, then a `$tags` one, then the type. */
    private fun form(e: C4Element): Int {
        keyword(e.string("shape"))?.let { return it }
        keyword(e.string("sprite"))?.let { return it }
        val tags = e.string("tags")
        if (tags != null) {
            for (tag in tags.split(',')) keyword(MermaidLexing.jsTrim(tag))?.let { return it }
        }
        val kind = e.kind
        if (kind == "person" || kind == "external_person") return PERSON
        if (kind.endsWith("_db") && defaultColors(kind) != null) return CYLINDER
        if (kind.endsWith("_queue") && defaultColors(kind) != null) return QUEUE
        return ROUNDED
    }

    /** Mermaid's Structurizr shape keywords, any case (ASCII only: no other letter lower-cases to these). */
    private fun keyword(v: String?): Int? {
        if (v == null) return null
        val sb = StringBuilder(v.length)
        for (c in v) {
            if (c.code >= 128) return null
            sb.append(if (c in 'A'..'Z') c + 32 else c)
        }
        return when (sb.toString()) {
            "person" -> PERSON
            "box", "rounded" -> ROUNDED
            "cylinder", "database", "db" -> CYLINDER
            "queue", "pipe" -> QUEUE
            "component" -> FRAMED
            else -> null
        }
    }

    /** JavaScript truthiness of a recorded `wrap`. */
    private fun truthy(v: C4Value?): Boolean {
        if (v == null) return false
        return when (v.form) {
            C4ValueForm.BOOLEAN -> v.text == "true"
            C4ValueForm.NUMBER -> v.number != 0.0 && !v.number.isNaN()
            C4ValueForm.STRING -> v.text.isNotEmpty()
            else -> true
        }
    }

    // ---- Layout ----

    /** One layout's settings: Mermaid's (as authored) or the adaptive ones. */
    private class Plan(
        val marginX: Double,
        val marginY: Double,
        val margin: Double,
        val padding: Double,
        val width: Double,
        val nextLinePaddingX: Double,
        val shapeInRow: Double,
        val boundaryInRow: Double,
        val wrapLabels: Boolean,
        /** Adaptive: the floor width it fits, else 0. */
        val fit: Double,
    )

    /** Mermaid's Bounds: the box drawn so far and the row being filled ([n…]), NaN for undefined. */
    private class Bounds {
        var startx = Double.NaN
        var stopx = Double.NaN
        var starty = Double.NaN
        var stopy = Double.NaN
        var widthLimit = Double.NaN
        var nStartx = Double.NaN
        var nStopx = Double.NaN
        var nStarty = Double.NaN
        var nStopy = Double.NaN
        var cnt = 0

        fun setData(sx: Double, ex: Double, sy: Double, ey: Double) {
            startx = sx
            nStartx = sx
            stopx = ex
            nStopx = ex
            starty = sy
            nStarty = sy
            stopy = ey
            nStopy = ey
        }
    }

    private fun minOr(old: Double, v: Double): Double = if (old.isNaN()) v else if (v < old) v else old

    private fun maxOr(old: Double, v: Double): Double = if (old.isNaN()) v else if (v > old) v else old

    /** One element's measured shape: its form, size, and its label's block and parts. */
    private class Shape(val form: Int, val width: Double, val height: Double, val labelHeight: Double) {
        var x = 0.0
        var y = 0.0

        // The person's head and body; a cylinder's or queue's radii.
        var headRadius = 0.0
        var bodyTop = 0.0
        var bodyHeight = 0.0
        var bodyRadius = 0.0
        var rx = 0.0
        var ry = 0.0

        /** The label block's centre, from the shape's centre. */
        var labelDx = 0.0
        var labelDy = 0.0
    }

    private class Layout(
        val requests: List<TextRequest>,
        val measured: List<TextMeasurement>,
        /** Each drawn element's first request (name, type, description), else -1. */
        val elementReq: IntArray,
        val shapes: Array<Shape?>,
        val boxes: Array<Box?>,
        val textY: List<DoubleArray>,
        val boundaryText: List<List<TextMeasurement>>,
        val boundaryRequests: List<List<TextRequest>>,
        val maxX: Double,
        val maxY: Double,
    )

    /**
     * The element's shape at the measured label ([w] × [h]), as Mermaid's shape functions size it, with
     * the c4 element width [width] and padding [padding].
     */
    private fun shapeOf(form: Int, w: Double, h: Double, width: Double, padding: Double): Shape {
        when (form) {
            PERSON -> {
                var tw = w + padding * 2.0
                if (width > tw) tw = width
                if (100.0 > tw) tw = 100.0
                var r = tw * 0.23
                if (r < 16.0) r = 16.0
                if (r > 56.0) r = 56.0
                val overlap = r * 0.27
                var bodyHeight = h + padding * 2.0
                if (0.0 > bodyHeight) bodyHeight = 0.0
                var bodyRadius = tw * 0.177
                if (bodyHeight * 0.45 < bodyRadius) bodyRadius = bodyHeight * 0.45
                val total = bodyHeight + 2.0 * r - overlap
                val s = Shape(PERSON, tw, total, h)
                s.headRadius = r
                s.bodyTop = 2.0 * r - overlap
                s.bodyHeight = bodyHeight
                s.bodyRadius = bodyRadius
                s.labelDy = -total / 2.0 + s.bodyTop + bodyHeight / 2.0
                return s
            }
            CYLINDER -> {
                // classic look: the label padding is the node's.
                var nodeWidth = width - padding
                if (nodeWidth < 8.0) nodeWidth = 8.0
                val cw = (if (nodeWidth > w) nodeWidth else w) + padding
                val rx = cw / 2.0
                val ry = rx / (2.5 + cw / 50.0)
                val ch = (if (0.0 > h) 0.0 else h) + padding + ry
                val s = Shape(CYLINDER, cw, ch + 2.0 * ry, h)
                s.rx = rx
                s.ry = ry
                s.labelDy = padding / 1.5
                return s
            }
            QUEUE -> {
                val lp = padding / 2.0
                var nodeWidth = width - lp
                if (nodeWidth < 10.0) nodeWidth = 10.0
                val qh = (if (0.0 > h) 0.0 else h) + lp
                val ry = qh / 2.0
                val rx = ry / (2.5 + qh / 50.0)
                val qw = (if (nodeWidth > w) nodeWidth else w) + rx + lp
                val s = Shape(QUEUE, qw + 2.0 * rx, qh, h)
                s.rx = rx
                s.ry = ry
                s.labelDx = -rx
                return s
            }
            FRAMED -> {
                var tw = w + 2.0 * FRAME + padding
                if (width > tw) tw = width
                val th = h + padding
                return Shape(FRAMED, tw, th, h)
            }
            else -> {
                var tw = w + padding * 2.0
                if (width > tw) tw = width
                val th = h + padding * 2.0
                return Shape(ROUNDED, tw, th, h)
            }
        }
    }

    /** The element width a nesting [depth] leaves in [plan] (Mermaid's 216 as authored). */
    private fun elementWidth(plan: Plan, depth: Int): Double {
        if (plan.fit <= 0.0) return plan.width
        val room = plan.fit - (depth + 3).toDouble() * (plan.marginX + plan.margin)
        var w = plan.width
        if (room < w) w = room
        if (w < MIN_ELEMENT) w = MIN_ELEMENT
        return w
    }

    /** The wrap width of an element's label at element width [width]: c4LabelHelper's. */
    private fun wrapWidth(plan: Plan, model: C4Model, width: Double, form: Int): Double {
        if (!model.settings.wrap) return Double.POSITIVE_INFINITY
        // cylinder and tiltedCylinder narrow the node before the label is laid out.
        var node = width
        if (form == CYLINDER) {
            node = width - plan.padding
            if (node < 8.0) node = 8.0
        } else if (form == QUEUE) {
            node = width - plan.padding / 2.0
            if (node < 10.0) node = 10.0
        }
        var w = node - 2.0 * plan.padding
        if (w < MIN_WRAP) w = MIN_WRAP
        return w
    }

    private class MeasurerFailed : RuntimeException()

    private class Measure(private val measurer: TextMeasurer, private val control: Control) {
        var rounds = 0

        fun all(requests: List<TextRequest>): List<TextMeasurement> {
            control.charge(requests.size.toLong() + 1)
            rounds++
            return Planner.measureOnce(measurer, requests) ?: throw MeasurerFailed()
        }
    }

    private val EMPTY = TextMeasurement(0.0, 0.0, emptyList(), false)

    /**
     * Mermaid's drawInsideBoundary, without recursion: each boundary's texts push it down, its elements
     * go into rows, then the boundaries inside it, then its box is known.
     */
    private fun layout(model: C4Model, r: Reach, plan: Plan, measure: Measure, control: Control): Layout? {
        val ne = model.elements.size
        val nb = model.boundaries.size
        // The element width and the boundary width limit depend only on where things are: work them out,
        // then measure everything at once.
        val limit = DoubleArray(nb)
        val listLimit = HashMap<Int, Double>() // lookup only, never iterated: a child list's limit, by its owner (-1 for the top)
        val topLimit = if (plan.fit > 0.0) plan.fit else SCREEN
        run {
            val n = if (r.roots.isEmpty()) 1 else r.roots.size
            listLimit[-1] = topLimit / minD(plan.boundaryInRow, n.toDouble())
        }
        for (b in r.boundaries) {
            val owner = r.parentOf[b]
            val base = listLimit[owner] ?: topLimit
            limit[b] = if (plan.fit > 0.0) plan.fit - plan.marginX - (r.depth[b] + 2).toDouble() * plan.margin + 1.0 else base
            val kids = r.children[b].size
            if (kids > 0) listLimit[b] = (if (plan.fit > 0.0) plan.fit else base) / minD(plan.boundaryInRow, kids.toDouble())
        }
        val requests = ArrayList<TextRequest>()
        val elementReq = IntArray(ne) { -1 }
        val depthOfShape = IntArray(ne)
        for (k in r.shapes.indices) depthOfShape[r.shapes[k]] = r.depth[r.shapeParent[k]]
        val forms = IntArray(ne)
        for (s in r.shapes) {
            val e = model.elements[s]
            forms[s] = form(e)
            val wrap = wrapWidth(plan, model, elementWidth(plan, depthOfShape[s]), forms[s])
            val parts = sections(e)
            elementReq[s] = requests.size
            requests.add(TextRequest(shown(parts[0]), NAME_SIZE, wrap, 700))
            requests.add(TextRequest(shown(parts[1]), TYPE_SIZE, wrap))
            requests.add(TextRequest(shown(parts[2]), DESCR_SIZE, wrap))
        }
        val boundaryReq = IntArray(nb) { -1 }
        for (b in r.boundaries) {
            val rec = model.boundaries[b]
            val wrap = plan.wrapLabels || (truthy(rec.field("wrap")) && model.settings.wrap)
            val room = if (!wrap) Double.POSITIVE_INFINITY else if (plan.fit > 0.0) boundaryRoom(plan, r.depth[b]) else limit[b]
            boundaryReq[b] = requests.size
            val type = rec.type ?: ""
            requests.add(TextRequest(shown(rec.label), BOUNDARY_SIZE, room, 700))
            requests.add(TextRequest(if (type.isNotEmpty()) shown("[$type]") else "", BOUNDARY_TYPE_SIZE, room))
            requests.add(TextRequest(shown(rec.descr ?: ""), BOUNDARY_DESCR_SIZE, room))
        }
        val measured = measureSkippingEmpty(measure, requests)
        if (control.stopReason != null) return null

        val shapes = arrayOfNulls<Shape>(ne)
        for (s in r.shapes) {
            val at = elementReq[s]
            var w = 0.0
            var h = 0.0
            var parts = 0
            for (k in 0 until 3) {
                val m = measured[at + k]
                if (requests[at + k].text.isEmpty()) continue
                if (m.width > w) w = m.width
                h += m.height
                parts++
            }
            if (parts > 1) h += SECTION_GAP * (parts - 1).toDouble()
            shapes[s] = shapeOf(forms[s], w, h, elementWidth(plan, depthOfShape[s]), plan.padding)
        }

        val boxes = arrayOfNulls<Box>(nb)
        val textY = ArrayList<DoubleArray>(nb)
        val boundaryText = ArrayList<List<TextMeasurement>>(nb)
        val boundaryRequests = ArrayList<List<TextRequest>>(nb)
        for (b in 0 until nb) {
            textY.add(DoubleArray(3))
            boundaryText.add(emptyList())
            boundaryRequests.add(emptyList())
        }
        val screen = Bounds()
        screen.setData(plan.marginX, plan.marginX, plan.marginY, plan.marginY)
        screen.widthLimit = topLimit
        var maxX = plan.marginX
        var maxY = plan.marginY

        // A frame per boundary list being laid out: its parent's bounds, the list, the next index, and its own bounds.
        val parentStack = ArrayList<Bounds>()
        val listStack = ArrayList<IntArray>()
        val indexStack = ArrayList<Int>()
        val boundsStack = ArrayList<Bounds>()
        val enteredStack = ArrayList<Boolean>()
        run {
            val cb = Bounds()
            cb.widthLimit = listLimit[-1] ?: topLimit
            parentStack.add(screen)
            listStack.add(r.roots)
            indexStack.add(0)
            boundsStack.add(cb)
            enteredStack.add(false)
        }
        while (listStack.isNotEmpty()) {
            if (!control.charge(1)) return null
            val top = listStack.size - 1
            val list = listStack[top]
            val i = indexStack[top]
            if (i >= list.size) {
                parentStack.removeAt(top)
                listStack.removeAt(top)
                indexStack.removeAt(top)
                boundsStack.removeAt(top)
                enteredStack.removeAt(top)
                continue
            }
            val b = list[i]
            val parentBounds = parentStack[top]
            val current = boundsStack[top]
            if (!enteredStack[top]) {
                enteredStack[top] = true
                // The texts at its top: name 8 down, the type 5 under it, the description 20 under that.
                val at = boundaryReq[b]
                val tm = ArrayList<TextMeasurement>(3)
                val treq = ArrayList<TextRequest>(3)
                for (k in 0 until 3) {
                    tm.add(measured[at + k])
                    treq.add(requests[at + k])
                }
                boundaryText[b] = tm
                boundaryRequests[b] = treq
                val ys = DoubleArray(3)
                var y = 0.0
                if (model.boundaries[b].string("sprite") != null) y = 48.0
                val global = isGlobal(model, b)
                val skipTexts = plan.fit > 0.0 && global
                if (!skipTexts) {
                    ys[0] = y + 8.0
                    y = ys[0] + tm[0].height
                    if (treq[1].text.isNotEmpty()) {
                        ys[1] = y + 5.0
                        y = ys[1] + tm[1].height
                    }
                    if (treq[2].text.isNotEmpty()) {
                        ys[2] = y + 20.0
                        y = ys[2] + tm[2].height
                    }
                } else {
                    y = 0.0
                }
                textY[b] = ys
                current.widthLimit = limit[b]
                if (i == 0 || i.toDouble() % plan.boundaryInRow == 0.0) {
                    val x0 = parentBounds.startx + plan.marginX
                    val y0 = if (plan.fit > 0.0) parentBounds.stopy + plan.marginY else parentBounds.stopy + plan.marginY + y
                    current.setData(x0, x0, y0, y0)
                } else {
                    val x0 = if (current.stopx != current.startx) current.stopx + plan.marginX else current.startx
                    val y0 = current.starty
                    current.setData(x0, x0, y0, y0)
                }
                if (plan.fit > 0.0) {
                    // Adaptive: the texts inside the box's top, the elements below them.
                    current.stopy = current.starty + y
                    current.nStopy = current.stopy
                    current.nStarty = current.starty + y - plan.margin
                }
                // setData leaves the row count alone: a boundary's first row goes on from the last one's.
                val mine = r.members[b]
                if (mine.isNotEmpty()) {
                    for (s in mine) {
                        val shape = shapes[s]
                        if (shape != null) insert(current, shape, plan)
                    }
                    current.stopx += plan.margin
                    current.stopy += plan.margin
                }
                val kids = r.children[b]
                if (kids.isNotEmpty()) {
                    val cb = Bounds()
                    cb.widthLimit = listLimit[b] ?: current.widthLimit
                    parentStack.add(current)
                    listStack.add(kids)
                    indexStack.add(0)
                    boundsStack.add(cb)
                    enteredStack.add(false)
                }
                continue
            }
            // Back from the boundaries inside it: its box, then its parent grows to hold it.
            if (plan.fit > 0.0 && !isGlobal(model, b)) {
                // Adaptive: at least as wide as its texts, which are centred on it, and the margins.
                var textWidth = 0.0
                for (m in boundaryText[b]) if (m.width > textWidth) textWidth = m.width
                if (textWidth > 0.0) current.stopx = maxD(current.stopx, current.startx + textWidth + 2.0 * plan.margin)
            }
            if (!isGlobal(model, b)) {
                boxes[b] = Box(current.startx, current.starty, current.stopx - current.startx, current.stopy - current.starty)
            }
            parentBounds.stopy = maxD(current.stopy + plan.margin, parentBounds.stopy)
            parentBounds.stopx = maxD(current.stopx + plan.margin, parentBounds.stopx)
            maxX = maxD(maxX, parentBounds.stopx)
            maxY = maxD(maxY, parentBounds.stopy)
            indexStack[top] = i + 1
            enteredStack[top] = false
        }
        return Layout(requests, measured, elementReq, shapes, boxes, textY, boundaryText, boundaryRequests, maxX, maxY)
    }

    /** A boundary's texts' room when adaptive: the floor less its level's margins on both sides. */
    private fun boundaryRoom(plan: Plan, depth: Int): Double {
        var room = plan.fit - 2.0 * (depth + 1).toDouble() * plan.marginX - 2.0 * plan.margin
        if (room < 80.0) room = 80.0
        return room
    }

    private fun minD(a: Double, b: Double): Double = if (b < a) b else a

    private fun maxD(a: Double, b: Double): Double = if (b > a) b else a

    /** Mermaid's Bounds.insert: the next place in the row, or the start of the next row. */
    private fun insert(bounds: Bounds, s: Shape, plan: Plan) {
        bounds.cnt = bounds.cnt + 1
        val m = plan.margin
        var sx = if (bounds.nStartx == bounds.nStopx) bounds.nStopx + m else bounds.nStopx + m * 2.0
        var ex = sx + s.width
        var sy = bounds.nStarty + m * 2.0
        var ey = sy + s.height
        if (sx >= bounds.widthLimit || ex >= bounds.widthLimit || bounds.cnt.toDouble() > plan.shapeInRow) {
            sx = bounds.nStartx + m + plan.nextLinePaddingX
            sy = bounds.nStopy + m * 2.0
            ex = sx + s.width
            bounds.nStopx = ex
            bounds.nStarty = bounds.nStopy
            ey = sy + s.height
            bounds.nStopy = ey
            bounds.cnt = 1
        }
        s.x = sx
        s.y = sy
        bounds.startx = minOr(bounds.startx, sx)
        bounds.starty = minOr(bounds.starty, sy)
        bounds.stopx = maxOr(bounds.stopx, ex)
        bounds.stopy = maxOr(bounds.stopy, ey)
        bounds.nStartx = minOr(bounds.nStartx, sx)
        bounds.nStarty = minOr(bounds.nStarty, sy)
        bounds.nStopx = maxOr(bounds.nStopx, ex)
        bounds.nStopy = maxOr(bounds.nStopy, ey)
    }

    /** Measures [requests], an empty text as nothing (Mermaid's text sizes are 0 for no text). */
    private fun measureSkippingEmpty(measure: Measure, requests: List<TextRequest>): List<TextMeasurement> {
        val asked = ArrayList<TextRequest>()
        for (q in requests) if (q.text.isNotEmpty()) asked.add(q)
        val got = measure.all(asked)
        val out = ArrayList<TextMeasurement>(requests.size)
        var k = 0
        for (q in requests) {
            if (q.text.isEmpty()) {
                out.add(EMPTY)
            } else {
                out.add(got[k])
                k++
            }
        }
        return out
    }

    // ---- Intersections ----

    /** Where the line from shape [s]'s centre towards ([px], [py]) leaves it, as its Mermaid shape's intersect does. */
    private fun intersect(s: Shape, px: Double, py: Double): Point {
        val cx = s.x + s.width / 2.0
        val cy = s.y + s.height / 2.0
        when (s.form) {
            PERSON -> return personIntersect(s, cx, cy, px, py)
            CYLINDER -> {
                val pos = rect(cx, cy, s.width, s.height, px, py)
                val x = pos.x - cx
                var y = pos.y
                if (s.rx != 0.0 && (abs(x) < s.width / 2.0 || (abs(x) == s.width / 2.0 && abs(pos.y - cy) > s.height / 2.0 - s.ry))) {
                    var d = s.ry * s.ry * (1.0 - (x * x) / (s.rx * s.rx))
                    if (d > 0.0) d = sqrt(d)
                    d = s.ry - d
                    if (py - cy > 0.0) d = -d
                    y += d
                }
                return Point(pos.x, y)
            }
            QUEUE -> {
                val pos = rect(cx, cy, s.width, s.height, px, py)
                val y = pos.y - cy
                var x = pos.x
                if (s.ry != 0.0 && (abs(y) < s.height / 2.0 || (abs(y) == s.height / 2.0 && abs(pos.x - cx) > s.width / 2.0 - s.rx))) {
                    var d = s.rx * s.rx * (1.0 - (y * y) / (s.ry * s.ry))
                    if (d != 0.0) d = sqrt(abs(d))
                    d = s.rx - d
                    if (px - cx > 0.0) d = -d
                    x += d
                }
                return Point(x, pos.y)
            }
            else -> return rect(cx, cy, s.width, s.height, px, py)
        }
    }

    /** intersect-rect.js: the edge of a [w] × [h] box centred on ([x], [y]) towards ([px], [py]). */
    private fun rect(x: Double, y: Double, w0: Double, h0: Double, px: Double, py: Double): Point {
        val dx = px - x
        val dy = py - y
        var w = w0 / 2.0
        var h = h0 / 2.0
        val sx: Double
        val sy: Double
        if (abs(dy) * w > abs(dx) * h) {
            if (dy < 0.0) h = -h
            sx = if (dy == 0.0) 0.0 else (h * dx) / dy
            sy = h
        } else {
            if (dx < 0.0) w = -w
            sx = w
            sy = if (dx == 0.0) 0.0 else (w * dy) / dx
        }
        return Point(x + sx, y + sy)
    }

    /**
     * A person's outline (the head circle and the rounded body) crossed by the segment from its centre to
     * ([px], [py]): the crossing nearest that point, as Mermaid's polygon intersection picks, on the exact
     * curves. The centre when the segment does not leave the outline.
     */
    private fun personIntersect(s: Shape, cx: Double, cy: Double, px: Double, py: Double): Point {
        val dx = px - cx
        val dy = py - cy
        val top = s.y
        val r = s.headRadius
        val hx = cx
        val hy = top + r
        val left = s.x
        val right = s.x + s.width
        val bodyTop = top + s.bodyTop
        val bottom = top + s.height
        val br = s.bodyRadius
        var best: Point? = null
        var bestD = 0.0
        fun consider(t: Double, onHead: Boolean) {
            if (!(t >= 0.0 && t <= 1.0)) return
            val x = cx + t * dx
            val y = cy + t * dy
            if (onHead) {
                if (insideBody(x, y, left, right, bodyTop, bottom, br)) return
            } else {
                val ex = x - hx
                val ey = y - hy
                if (ex * ex + ey * ey < r * r) return
            }
            val ddx = x - px
            val ddy = y - py
            val d = ddx * ddx + ddy * ddy
            if (best == null || d < bestD) {
                best = Point(x, y)
                bestD = d
            }
        }
        val a = dx * dx + dy * dy
        if (a == 0.0) return Point(cx, cy)
        // The head.
        circle(cx, cy, dx, dy, hx, hy, r) { t -> consider(t, true) }
        // The body's straight edges.
        if (dy != 0.0) {
            for (ey in doubleArrayOf(bodyTop, bottom)) {
                val t = (ey - cy) / dy
                val x = cx + t * dx
                if (x >= left + br && x <= right - br) consider(t, false)
            }
        }
        if (dx != 0.0) {
            for (ex in doubleArrayOf(left, right)) {
                val t = (ex - cx) / dx
                val y = cy + t * dy
                if (y >= bodyTop + br && y <= bottom - br) consider(t, false)
            }
        }
        // Its corners.
        if (br > 0.0) {
            val ccx = doubleArrayOf(left + br, right - br, right - br, left + br)
            val ccy = doubleArrayOf(bodyTop + br, bodyTop + br, bottom - br, bottom - br)
            for (k in 0 until 4) {
                circle(cx, cy, dx, dy, ccx[k], ccy[k], br) { t ->
                    val x = cx + t * dx
                    val y = cy + t * dy
                    val outX = if (k == 0 || k == 3) x <= ccx[k] else x >= ccx[k]
                    val outY = if (k < 2) y <= ccy[k] else y >= ccy[k]
                    if (outX && outY) consider(t, false)
                }
            }
        }
        return best ?: Point(cx, cy)
    }

    /** Whether ([x], [y]) is strictly inside the rounded body. */
    private fun insideBody(x: Double, y: Double, left: Double, right: Double, top: Double, bottom: Double, br: Double): Boolean {
        if (!(x > left && x < right && y > top && y < bottom)) return false
        val cxl = left + br
        val cxr = right - br
        val cyt = top + br
        val cyb = bottom - br
        val qx = if (x < cxl) cxl else if (x > cxr) cxr else x
        val qy = if (y < cyt) cyt else if (y > cyb) cyb else y
        val ex = x - qx
        val ey = y - qy
        return ex * ex + ey * ey < br * br
    }

    /** The parameters where the line ([cx], [cy]) + t([dx], [dy]) meets the circle at ([ox], [oy]) of radius [r]. */
    private inline fun circle(cx: Double, cy: Double, dx: Double, dy: Double, ox: Double, oy: Double, r: Double, each: (Double) -> Unit) {
        val fx = cx - ox
        val fy = cy - oy
        val a = dx * dx + dy * dy
        val b = 2.0 * (fx * dx + fy * dy)
        val c = fx * fx + fy * fy - r * r
        val disc = b * b - 4.0 * a * c
        if (disc < 0.0) return
        val root = sqrt(disc)
        each((-b - root) / (2.0 * a))
        each((-b + root) / (2.0 * a))
    }

    // ---- The scene ----

    fun scene(model: C4Model, measurer: TextMeasurer, theme: Theme, control: Control, viewport: Viewport, policy: LayoutPolicy): SceneResult {
        var fallback = false
        var built: Scene?
        try {
            built = build(model, Measure(measurer, control), theme, control, viewport, policy, false)
        } catch (e: MeasurerFailed) {
            fallback = true
            built = null
        }
        if (fallback && control.stopReason == null) {
            built = try {
                build(model, Measure(TestTextMeasurer(), control), theme, control, viewport, policy, true)
            } catch (e: MeasurerFailed) {
                return SceneResult(null, listOf(Merfolk.tooLargeToLayOutDiagnostic()))
            }
        }
        if (control.stopReason != null || built == null) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        return SceneResult(built, emptyList())
    }

    private fun authoredPlan(model: C4Model): Plan {
        val s = model.settings
        return Plan(s.diagramMarginX, s.diagramMarginY, s.shapeMargin, s.shapePadding, s.width, s.nextLinePaddingX, model.shapeInRow, model.boundaryInRow, false, 0.0)
    }

    private fun adaptivePlan(model: C4Model, floor: Double): Plan {
        val s = model.settings
        return Plan(TIGHT, TIGHT, TIGHT, s.shapePadding, s.width, 0.0, model.shapeInRow, 1.0, true, floor)
    }

    /** The drawn result of one layout: its ops, elements and size. */
    private class Drawn(val ops: List<DrawOp>, val elements: List<SceneElement>, val width: Double, val height: Double)

    private fun build(
        model: C4Model,
        measure: Measure,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        fallback: Boolean,
    ): Scene? {
        val fontSize = theme.metrics.fontSize
        val budget = viewport.budget(fontSize)
        val r = reach(model)
        if (!control.charge(model.elements.size.toLong() + model.boundaries.size.toLong() + model.rels.size.toLong() + 4)) return null
        var plan = authoredPlan(model)
        var drawn = draw(model, r, plan, measure, control, theme.sources) ?: return null
        var adapted = false
        if (policy == LayoutPolicy.ADAPTIVE && budget != Double.POSITIVE_INFINITY && drawn.width > budget) {
            plan = adaptivePlan(model, viewport.widthClass.floor)
            drawn = draw(model, r, plan, measure, control, theme.sources) ?: return null
            adapted = true
        }
        val source = ArrayList<ThemeOverride>(model.themeVariables.size)
        for (v in theme.sources.variables(model.themeVariables)) source.add(ThemeOverride(v.name, v.value, v.range))
        val light = palette(theme, false, source, control)
        val dark = palette(theme, true, source, control)
        val widthClass = if (policy == LayoutPolicy.ADAPTIVE) viewport.widthClass else WidthClass.UNBOUNDED
        val fits = !viewport.widthClass.isBounded || drawn.width <= budget
        val fitScale = if (viewport.widthClass.isBounded && drawn.width > viewport.widthClass.floor) viewport.widthClass.floor / drawn.width else 1.0
        val report = AdaptationReport(
            if (adapted) listOf(Adaptations.WRAP_ROWS) else emptyList(), fallback, policy, widthClass, null, null, 0, fits,
            fontSize * fitScale, measure.rounds, if (adapted) 2 else 1, AdaptationDecision.NONE,
        )
        val title = model.title?.ifEmpty { null }
        return Scene(drawn.width, drawn.height, light, dark, drawn.ops, drawn.elements, report, title ?: model.frontmatterTitle, model.accDescr?.ifEmpty { null }, source)
    }

    /**
     * What [draw] builds up: the ops in drawing order, the element tables, each drawn element's shape
     * box, and the canvas so far, from ([minX], [minY]) (0 or less) to ([width], [height]).
     */
    private class Sheet(var width: Double, var height: Double, val sources: SourceFilter) {
        val ops = ArrayList<DrawOp>()
        val shapeElements = ArrayList<SceneElement>()
        val shapeBoxes = ArrayList<Box>()
        val boundaryElements = ArrayList<SceneElement>()
        val relElements = ArrayList<SceneElement>()
        var minX = 0.0
        var minY = 0.0

        /** Grows the canvas to hold [b], on every side. */
        fun hold(b: Box) {
            if (b.x + b.width > width) width = b.x + b.width
            if (b.y + b.height > height) height = b.y + b.height
            if (b.x < minX) minX = b.x
            if (b.y < minY) minY = b.y
        }
    }

    /** Lays out and draws [model] with [plan]. */
    private fun draw(model: C4Model, r: Reach, plan: Plan, measure: Measure, control: Control, sources: SourceFilter): Drawn? {
        val l = layout(model, r, plan, measure, control) ?: return null
        val adaptive = plan.fit > 0.0
        val title = model.title ?: ""
        // Relationship texts and the title, measured after the layout (their room is known now).
        val relRoom = if (adaptive) maxD(80.0, plan.fit * 0.45) else Double.POSITIVE_INFINITY
        val requests = ArrayList<TextRequest>()
        val dynamic = model.c4Type == "C4Dynamic"
        for (k in model.rels.indices) {
            val rel = model.rels[k]
            var label = rel.label
            if (dynamic) label = (k + 1).toString() + ": " + label
            val techn = rel.techn ?: ""
            requests.add(TextRequest(shown(label), MESSAGE_SIZE, relRoom))
            requests.add(TextRequest(shown(techn), MESSAGE_SIZE, relRoom))
            val bracketed = shown("[$techn]")
            requests.add(
                TextRequest(
                    if (techn.isEmpty()) "" else bracketed, MESSAGE_SIZE, relRoom, 400,
                    listOf(TextSpan(0, bracketed.length, TextStyle(400, true))),
                ),
            )
        }
        val titleWidth = if (adaptive) plan.fit - 2.0 * plan.marginX else Double.POSITIVE_INFINITY
        requests.add(TextRequest(shown(title), TITLE_SIZE, titleWidth))
        val measured = measureSkippingEmpty(measure, requests)
        if (control.stopReason != null) return null
        val titleM = measured[requests.size - 1]

        // Mermaid's canvas: its viewBox starts at (0, -(marginY + 60 with a title)); the scene's origin is there.
        val titleBand = if (title.isEmpty()) 0.0 else if (adaptive) titleM.height + plan.marginY else TITLE_ROOM
        val dy = plan.marginY + titleBand
        val sheet = Sheet(l.maxX + plan.marginX, l.maxY + plan.marginY + titleBand, sources)

        // Reading order: each boundary, then what is in it, depth first; the relationships after.
        var order = 0
        val orderOfBoundary = IntArray(model.boundaries.size)
        val orderOfShape = IntArray(model.elements.size)
        var si = 0
        for (b in r.boundaries) {
            if (!isGlobal(model, b)) {
                orderOfBoundary[b] = order
                order++
            }
            while (si < r.shapes.size && r.shapeParent[si] == b) {
                orderOfShape[r.shapes[si]] = order
                order++
                si++
            }
        }
        // A check a boundary, an element and a relationship drawn: each was charged with the layout.
        drawBoundaries(model, r, l, dy, adaptive, orderOfBoundary, sheet, control)
        drawElements(model, r, l, dy, orderOfShape, sheet, control)
        if (control.stopReason != null) return null
        enclose(model, r, sheet)
        drawRels(model, r, l, dy, adaptive, requests, measured, order, sheet, control)
        if (control.stopReason != null) return null
        drawTitle(title, plan, l, dy, adaptive, requests[requests.size - 1], titleM, sheet)
        val elements = ArrayList<SceneElement>(sheet.shapeElements.size + sheet.boundaryElements.size + sheet.relElements.size)
        elements.addAll(sheet.shapeElements)
        elements.addAll(sheet.boundaryElements)
        elements.addAll(sheet.relElements)
        // Boundaries under elements, elements under relationships: in the op list as drawn.
        if (sheet.minX < 0.0 || sheet.minY < 0.0) {
            // Something reaches past the top or left edge (a centred text wider than its box, a label
            // moved up or left): the whole drawing moves right and down, the canvas grows.
            val mx = -sheet.minX
            val my = -sheet.minY
            val ops = ArrayList<DrawOp>(sheet.ops.size)
            for (op in sheet.ops) ops.add(moved(op, mx, my))
            val els = ArrayList<SceneElement>(elements.size)
            for (e in elements) {
                els.add(
                    SceneElement(
                        e.id, e.kind, Boxes.moved(e.bounds, mx, my), movedShape(e.hitShape, mx, my), e.labelBounds?.let { Boxes.moved(it, mx, my) },
                        e.accessibilityLabel, e.accessibilityOrder, e.parent, e.sourceRange,
                    ),
                )
            }
            return Drawn(ops, els, sheet.width + mx, sheet.height + my)
        }
        return Drawn(sheet.ops, elements, sheet.width, sheet.height)
    }

    private fun movedShape(s: HitShape, dx: Double, dy: Double): HitShape = when (s) {
        is HitShape.Ellipse -> HitShape.Ellipse(s.centerX + dx, s.centerY + dy, s.radiusX, s.radiusY)
        is HitShape.Polygon -> HitShape.Polygon(s.points.map { Point(it.x + dx, it.y + dy) })
        is HitShape.RoundedRect -> HitShape.RoundedRect(Boxes.moved(s.box, dx, dy), s.cornerRadius)
        is HitShape.Polyline -> HitShape.Polyline(s.points.map { Point(it.x + dx, it.y + dy) }, s.halfWidth)
    }

    private fun movedText(op: DrawOp.Text, dx: Double, dy: Double): DrawOp.Text {
        val lines = ArrayList<TextLine>(op.lines.size)
        for (line in op.lines) lines.add(TextLine(line.start, line.end, line.x + dx, line.baseline + dy, line.width, line.rtl, line.hyphen))
        val r = op.rotation?.let { TextRotation(it.degrees, it.pivotX + dx, it.pivotY + dy) }
        return DrawOp.Text(op.text, op.size, op.weight, op.color, Boxes.moved(op.box, dx, dy), lines, op.spans, op.direction, r)
    }

    /** [op] moved by ([dx], [dy]); a group's ops one level down (a C4 scene's groups hold no groups). */
    private fun moved(op: DrawOp, dx: Double, dy: Double): DrawOp = when (op) {
        is DrawOp.Group -> {
            val inner = ArrayList<DrawOp>(op.ops.size)
            for (o in op.ops) inner.add(if (o is DrawOp.Group) o else moved(o, dx, dy))
            DrawOp.Group(op.elementId, inner)
        }
        is DrawOp.Path -> {
            val c = ArrayList<PathCommand>(op.commands.size)
            for (it in op.commands) {
                c.add(
                    when (it) {
                        is PathCommand.MoveTo -> PathCommand.MoveTo(it.x + dx, it.y + dy)
                        is PathCommand.LineTo -> PathCommand.LineTo(it.x + dx, it.y + dy)
                        is PathCommand.CubicTo -> PathCommand.CubicTo(it.x1 + dx, it.y1 + dy, it.x2 + dx, it.y2 + dy, it.x + dx, it.y + dy)
                        is PathCommand.Close -> it
                    },
                )
            }
            DrawOp.Path(c, op.fill, op.stroke)
        }
        is DrawOp.Rect -> DrawOp.Rect(op.x + dx, op.y + dy, op.width, op.height, op.cornerRadius, op.fill, op.stroke)
        is DrawOp.Ellipse -> DrawOp.Ellipse(op.centerX + dx, op.centerY + dy, op.radiusX, op.radiusY, op.fill, op.stroke)
        is DrawOp.Text -> movedText(op, dx, dy)
    }

    /**
     * Boundaries first, under what is inside them (Mermaid draws a boundary's box after its contents,
     * over them; with a fill, that hides them). Each text is centred on its line's `y` as Mermaid's
     * byTspan centres it; adaptive, it hangs from it, inside the box's top.
     */
    private fun drawBoundaries(
        model: C4Model,
        r: Reach,
        l: Layout,
        dy: Double,
        adaptive: Boolean,
        orderOfBoundary: IntArray,
        sheet: Sheet,
        control: Control,
    ) {
        for (b in r.boundaries) {
            if (!control.charge(0)) return
            val box = l.boxes[b] ?: continue
            val rec = model.boundaries[b]
            val moved = Box(box.x, box.y + dy, box.width, box.height)
            val fillColor = color(rec.string("bgColor"), sheet)
            val fill = fillColor?.let { ColorRef.Literal(it) }
            val strokeColor = color(rec.string("borderColor"), sheet)?.let { ColorRef.Literal(it) } ?: ColorRef.Token(BOUNDARY_STROKE)
            // On a fill of its own, the same in both schemes, the texts are Mermaid's #444444 or white,
            // whichever stands out more from it; else the scheme's token.
            val textColor = if (fillColor != null && fillColor.alpha > 0) ColorRef.Literal(textOn(fillColor)) else ColorRef.Token(BOUNDARY_TEXT)
            val dash = if (rec.field("nodeType") != null) emptyList() else listOf(7.0, 7.0)
            val group = ArrayList<DrawOp>()
            group.add(DrawOp.Rect(moved.x, moved.y, moved.width, moved.height, BOUNDARY_CORNER, fill, Stroke(strokeColor, 1.0, dash)))
            val tm = l.boundaryText[b]
            val treq = l.boundaryRequests[b]
            val ys = l.textY[b]
            var textBounds: Box? = null
            for (k in 0 until 3) {
                if (k >= treq.size || k >= tm.size || treq[k].text.isEmpty()) continue
                val ty = if (adaptive) moved.y + ys[k] + tm[k].height / 2.0 else moved.y + ys[k]
                val op = SceneText.centered(treq[k], tm[k], moved.x + moved.width / 2.0, ty, textColor)
                group.add(op)
                textBounds = union(textBounds, op.box)
            }
            sheet.ops.add(DrawOp.Group(rec.elementId, group))
            val bounds = union(moved, textBounds)
            val parent = r.parentOf[b]
            val parentId = if (parent >= 0 && !isGlobal(model, parent)) model.boundaries[parent].elementId else null
            sheet.boundaryElements.add(
                SceneElement(
                    rec.elementId, ElementKind.CLUSTER, bounds, HitShape.RoundedRect(moved, BOUNDARY_CORNER), textBounds,
                    boundarySpoken(rec), orderOfBoundary[b], parentId, rec.range,
                ),
            )
            sheet.hold(bounds)
        }
    }

    /** The elements, with the layout's measures. */
    private fun drawElements(model: C4Model, r: Reach, l: Layout, dy: Double, orderOfShape: IntArray, sheet: Sheet, control: Control) {
        for (k in r.shapes.indices) {
            if (!control.charge(0)) return
            val s = r.shapes[k]
            val e = model.elements[s]
            val shape = l.shapes[s] ?: continue
            val x = shape.x
            val y = shape.y + dy
            // `$bgColor` and `$borderColor`, then the config's `<type>_bg_color` and `<type>_border_color`.
            val colors = defaultColors(e.kind)
            val fillColor = color(e.string("bgColor"), sheet) ?: sheet.sources.color(model.settings.color(e.kind, false)) ?: colors?.get(0)
            val borderColor = color(e.string("borderColor"), sheet) ?: sheet.sources.color(model.settings.color(e.kind, true)) ?: colors?.get(1)
            val fill: ColorRef? = fillColor?.let { ColorRef.Literal(it) }
            val strokeColor: ColorRef? = borderColor?.let { ColorRef.Literal(it) }
            val stroke = strokeColor?.let { Stroke(it, ELEMENT_STROKE, emptyList()) }
            val text = ColorRef.Literal(color(e.string("fontColor"), sheet) ?: WHITE)
            val group = ArrayList<DrawOp>()
            shapeOps(shape, x, y, fill, stroke, group)
            // The label block: the parts stacked 3 apart, each centred, the block centred where the shape puts it.
            val base = l.elementReq[s]
            val cx = x + shape.width / 2.0 + shape.labelDx
            val cy = y + shape.height / 2.0 + shape.labelDy
            var ty = cy - shape.labelHeight / 2.0
            var labelBounds: Box? = null
            for (p in 0 until 3) {
                if (base < 0 || base + p >= l.requests.size) continue
                val q = l.requests[base + p]
                if (q.text.isEmpty()) continue
                val m = l.measured[base + p]
                val op = SceneText.placed(q, m, cx - m.width / 2.0, ty, m.width, TextAlign.CENTER, text)
                group.add(op)
                labelBounds = union(labelBounds, op.box)
                ty += m.height + SECTION_GAP
            }
            sheet.ops.add(DrawOp.Group(e.elementId, group))
            val box = Box(x, y, shape.width, shape.height)
            val parent = r.shapeParent[k]
            val parentId = if (!isGlobal(model, parent)) model.boundaries[parent].elementId else null
            val hit = if (shape.form == ROUNDED || shape.form == FRAMED) {
                HitShape.RoundedRect(box, if (shape.form == ROUNDED) CORNER else 0.0)
            } else {
                HitShape.RoundedRect(box, 0.0)
            }
            sheet.shapeElements.add(SceneElement(e.elementId, ElementKind.NODE, union(box, labelBounds), hit, labelBounds, elementSpoken(e), orderOfShape[s], parentId, e.range))
            sheet.shapeBoxes.add(box)
            sheet.hold(union(box, labelBounds))
        }
    }

    /**
     * Each boundary's bounds grown to hold what is inside it: a name wider than its box (an empty
     * boundary's box has no size, as in Mermaid) or an element's word wider than the element.
     */
    private fun enclose(model: C4Model, r: Reach, sheet: Sheet) {
        val bounds = HashMap<String, Box>() // lookup only, never iterated
        for (e in sheet.shapeElements) bounds[e.id] = e.bounds
        for (e in sheet.boundaryElements) bounds[e.id] = e.bounds
        for (i in r.boundaries.indices.reversed()) {
            val b = r.boundaries[i]
            val id = model.boundaries[b].elementId
            var box = bounds[id] ?: continue
            for (s in r.members[b]) bounds[model.elements[s].elementId]?.let { box = union(box, it) }
            for (c in r.children[b]) bounds[model.boundaries[c].elementId]?.let { box = union(box, it) }
            bounds[id] = box
        }
        for (k in sheet.boundaryElements.indices) {
            val e = sheet.boundaryElements[k]
            val box = bounds[e.id] ?: continue
            sheet.boundaryElements[k] = SceneElement(e.id, e.kind, box, e.hitShape, e.labelBounds, e.accessibilityLabel, e.accessibilityOrder, e.parent, e.sourceRange)
            sheet.hold(box)
        }
    }

    /**
     * The relationships, over everything: the first straight, the others Mermaid's curve, the arrowheads,
     * the label from the middle rightwards, the technology under it; adaptive, centred on the line where
     * [placeLabel] finds room.
     */
    private fun drawRels(
        model: C4Model,
        r: Reach,
        l: Layout,
        dy: Double,
        adaptive: Boolean,
        requests: List<TextRequest>,
        measured: List<TextMeasurement>,
        firstOrder: Int,
        sheet: Sheet,
        control: Control,
    ) {
        val drawnShapes = BooleanArray(model.elements.size)
        for (s in r.shapes) drawnShapes[s] = true
        val drawnBoundaries = BooleanArray(model.boundaries.size)
        for (b in r.boundaries) if (!isGlobal(model, b)) drawnBoundaries[b] = true
        var relOrder = firstOrder
        // Offsets reach at most the diagram's own size past where Mermaid puts the label.
        val reachX = sheet.width
        val reachY = sheet.height
        // Adaptive: the texts a label must not cover (each element's and boundary's, then the labels
        // placed), and the elements' shapes it had better miss too.
        val texts = ArrayList<Box>()
        if (adaptive) {
            for (e in sheet.shapeElements) e.labelBounds?.let { texts.add(it) }
            for (e in sheet.boundaryElements) e.labelBounds?.let { texts.add(it) }
        }
        for (k in model.rels.indices) {
            if (!control.charge(0)) return
            val rel = model.rels[k]
            val ends = relEnds(model, l, rel, dy, drawnShapes, drawnBoundaries)
            if (ends.size != 2) continue
            val start = ends[0]
            val stop = ends[1]
            val lineColor = color(rel.string("lineColor"), sheet)?.let { ColorRef.Literal(it) } ?: ColorRef.Token(REL_LINE)
            val textColor = color(rel.string("textColor"), sheet)?.let { ColorRef.Literal(it) } ?: ColorRef.Token(REL_TEXT)
            val group = ArrayList<DrawOp>()
            val commands = ArrayList<PathCommand>()
            commands.add(PathCommand.MoveTo(start.x, start.y))
            val hitPoints = ArrayList<Point>()
            var startDir = Point(stop.x - start.x, stop.y - start.y)
            var endDir = startDir
            var qx = start.x + (stop.x - start.x) / 2.0
            var qy = start.y + (stop.y - start.y) / 2.0
            if (k == 0) {
                commands.add(PathCommand.LineTo(stop.x, stop.y))
                hitPoints.add(start)
                hitPoints.add(stop)
            } else {
                // Mermaid's `Q`: the control point a quarter back from the middle across, the middle down.
                qx = start.x + (stop.x - start.x) / 2.0 - (stop.x - start.x) / 4.0
                qy = start.y + (stop.y - start.y) / 2.0
                val c1x = start.x + 2.0 / 3.0 * (qx - start.x)
                val c1y = start.y + 2.0 / 3.0 * (qy - start.y)
                val c2x = stop.x + 2.0 / 3.0 * (qx - stop.x)
                val c2y = stop.y + 2.0 / 3.0 * (qy - stop.y)
                commands.add(PathCommand.CubicTo(c1x, c1y, c2x, c2y, stop.x, stop.y))
                startDir = Point(qx - start.x, qy - start.y)
                endDir = Point(stop.x - qx, stop.y - qy)
                for (step in 0..8) {
                    val t = step.toDouble() / 8.0
                    val u = 1.0 - t
                    hitPoints.add(Point(u * u * start.x + 2.0 * u * t * qx + t * t * stop.x, u * u * start.y + 2.0 * u * t * qy + t * t * stop.y))
                }
            }
            group.add(DrawOp.Path(commands, null, Stroke(lineColor, 1.0, emptyList())))
            val type = rel.type
            if (type != "rel_b") arrow(stop, endDir, 9.0, group)
            if (type == "birel" || type == "rel_b") arrow(start, Point(-startDir.x, -startDir.y), 9.0, group)
            val offsetX = bounded(offset(rel.field("offsetX")), reachX)
            val offsetY = bounded(offset(rel.field("offsetY")), reachY)
            val lq = requests[k * 3]
            val lm = measured[k * 3]
            val technM = measured[k * 3 + 1]
            val tq = requests[k * 3 + 2]
            val tm = measured[k * 3 + 2]
            var labelBounds: Box? = null
            if (adaptive) {
                if (!control.charge(texts.size.toLong() + sheet.shapeBoxes.size.toLong() + ALONG.size.toLong() + ASIDE.size.toLong())) return
                val placed = placeLabel(start, Point(qx, qy), stop, offsetX, offsetY, lq, lm, tq, tm, textColor, sheet, texts)
                for (op in placed) {
                    group.addAll(SceneText.withBackground(op, ColorRef.Token(Tokens.BACKGROUND), 2.0, 0.0, 2.0))
                    labelBounds = union(labelBounds, op.box)
                    texts.add(SceneText.backgroundBox(op, 2.0, 0.0))
                }
            } else {
                val mx = minD(start.x, stop.x) + abs(stop.x - start.x) / 2.0 + offsetX
                val my = minD(start.y, stop.y) + abs(stop.y - start.y) / 2.0 + offsetY
                if (lq.text.isNotEmpty()) {
                    val op = SceneText.centered(lq, lm, mx + lm.width / 2.0, my, textColor)
                    group.add(op)
                    labelBounds = op.box
                }
                if (tq.text.isNotEmpty()) {
                    val w = if (lm.width > technM.width) lm.width else technM.width
                    val op = SceneText.centered(tq, tm, mx + w / 2.0, my + MESSAGE_SIZE + 5.0, textColor)
                    group.add(op)
                    labelBounds = union(labelBounds, op.box)
                }
            }
            sheet.ops.add(DrawOp.Group(rel.elementId, group))
            var bx0 = minD(start.x, stop.x)
            var by0 = minD(start.y, stop.y)
            var bx1 = maxD(start.x, stop.x)
            var by1 = maxD(start.y, stop.y)
            for (p in hitPoints) {
                bx0 = minD(bx0, p.x)
                by0 = minD(by0, p.y)
                bx1 = maxD(bx1, p.x)
                by1 = maxD(by1, p.y)
            }
            var bounds = Box(bx0 - 5.0, by0 - 5.0, bx1 - bx0 + 10.0, by1 - by0 + 10.0)
            if (labelBounds != null) bounds = union(bounds, labelBounds)
            sheet.relElements.add(
                SceneElement(
                    rel.elementId, ElementKind.EDGE, bounds, HitShape.Polyline(hitPoints, 6.0), labelBounds, relSpoken(model, rel, k), relOrder,
                    null, rel.range,
                ),
            )
            relOrder++
            sheet.hold(bounds)
        }
    }

    /**
     * The title: where Mermaid puts it (`x = width / 2 − 4 × marginX`, its baseline at 2 × marginY);
     * centred at the top when adaptive.
     */
    private fun drawTitle(title: String, plan: Plan, l: Layout, dy: Double, adaptive: Boolean, request: TextRequest, titleM: TextMeasurement, sheet: Sheet) {
        if (title.isEmpty()) return
        val op = if (adaptive) {
            SceneText.placed(request, titleM, maxD(plan.marginX, sheet.width / 2.0 - titleM.width / 2.0), plan.marginY, titleM.width, TextAlign.CENTER, ColorRef.Token(TITLE_TEXT))
        } else {
            val boxWidth = l.maxX - plan.marginX
            val baseline = 2.0 * plan.marginY + dy
            // Mermaid's x can be negative for a narrow diagram, where its viewBox cuts the title: kept at 0 or more.
            SceneText.placed(request, titleM, maxD(0.0, boxWidth / 2.0 - 4.0 * plan.marginX), baseline - TITLE_SIZE * 0.8, titleM.width, TextAlign.LEFT, ColorRef.Token(TITLE_TEXT))
        }
        sheet.ops.add(op)
        sheet.hold(op.box)
    }

    /**
     * Where relationship [rel] starts and stops (the line between its ends' centres, cut at each end's
     * outline), or nothing when an end is not drawn.
     */
    private fun relEnds(model: C4Model, l: Layout, rel: C4Rel, dy: Double, drawnShapes: BooleanArray, drawnBoundaries: BooleanArray): List<Point> {
        val from = end(model, rel.field("from"), drawnShapes, drawnBoundaries) ?: return emptyList()
        val to = end(model, rel.field("to"), drawnShapes, drawnBoundaries) ?: return emptyList()
        val fromCenter = center(model, l, from, dy) ?: return emptyList()
        val toCenter = center(model, l, to, dy) ?: return emptyList()
        val start = intersectAt(model, l, from, dy, toCenter.x, toCenter.y) ?: return emptyList()
        val stop = intersectAt(model, l, to, dy, fromCenter.x, fromCenter.y) ?: return emptyList()
        return listOf(start, stop)
    }

    /**
     * Where along its line [placeLabel] tries a label: the middle, then 1/64 of the way further each
     * side in turn, to 1/16 from either end; the first [NEAR_MIDDLE] are within a quarter of the middle.
     */
    private val ALONG = DoubleArray(57) { k -> if (k == 0) 0.5 else if (k % 2 == 1) 0.5 - ((k + 1) / 2).toDouble() / 64.0 else 0.5 + (k / 2).toDouble() / 64.0 }
    private const val NEAR_MIDDLE = 33

    /** How far [placeLabel] then moves a label down or up from the middle: 8 at a time, down first, to 128. */
    private val ASIDE = DoubleArray(32) { k -> (if (k % 2 == 0) 1.0 else -1.0) * (k / 2 + 1).toDouble() * 8.0 }

    /**
     * An adaptive relationship's label and technology ([lq], [tq], when not empty), centred on its line
     * (from [start] through Mermaid's control point [q] to [stop], moved by the offsets), each kept inside
     * the canvas. On a phone the line often crosses elements, and the label sits on a patch of the page's
     * colour: it goes to the first place in [ALONG] near the middle that covers neither a text in [texts]
     * nor an element's shape, else the first that covers no text, else the first of the middle moved
     * [ASIDE] that covers no text (a line between two elements side by side: the gap between rows),
     * else the place that covers the least.
     */
    private fun placeLabel(
        start: Point,
        q: Point,
        stop: Point,
        offsetX: Double,
        offsetY: Double,
        lq: TextRequest,
        lm: TextMeasurement,
        tq: TextRequest,
        tm: TextMeasurement,
        color: ColorRef,
        sheet: Sheet,
        texts: List<Box>,
    ): List<DrawOp.Text> {
        if (lq.text.isEmpty() && tq.text.isEmpty()) return emptyList()
        // Every place's ops and patches, and the texts and shapes any of them can reach.
        val count = ALONG.size + ASIDE.size
        val tries = ArrayList<List<DrawOp.Text>>(count)
        val patches = ArrayList<List<Box>>(count)
        var reach: Box? = null
        for (c in 0 until count) {
            val t = if (c < ALONG.size) ALONG[c] else 0.5
            val u = 1.0 - t
            val ax = u * u * start.x
            val bx = 2.0 * u * t * q.x
            val cx = t * t * stop.x
            val px = ax + bx + cx + offsetX
            val ay = u * u * start.y
            val by = 2.0 * u * t * q.y
            val cy = t * t * stop.y
            val shift = if (c < ALONG.size) 0.0 else ASIDE[c - ALONG.size]
            val py = ay + by + cy + offsetY + shift
            val ops = ArrayList<DrawOp.Text>(2)
            if (lq.text.isNotEmpty()) ops.add(placeInside(SceneText.centered(lq, lm, px, py, color), sheet.width))
            if (tq.text.isNotEmpty()) {
                val ty = if (lq.text.isNotEmpty()) py + lm.height / 2.0 + tm.height / 2.0 else py
                ops.add(placeInside(SceneText.centered(tq, tm, px, ty, color), sheet.width))
            }
            val boxes = ArrayList<Box>(2)
            for (op in ops) {
                val b = SceneText.backgroundBox(op, 2.0, 0.0)
                boxes.add(b)
                reach = union(reach, b)
            }
            tries.add(ops)
            patches.add(boxes)
        }
        val area = reach ?: return tries[0]
        val nearTexts = ArrayList<Box>()
        for (o in texts) if (overlap(area, o) > 0.0) nearTexts.add(o)
        val nearShapes = ArrayList<Box>()
        for (o in sheet.shapeBoxes) if (overlap(area, o) > 0.0) nearShapes.add(o)
        var clearOfText = -1
        var least = 0
        var leastCovered = Double.POSITIVE_INFINITY
        for (c in 0 until count) {
            var covered = 0.0
            var onShape = false
            for (b in patches[c]) {
                for (o in nearTexts) covered += overlap(b, o)
                if (!onShape) for (o in nearShapes) if (overlap(b, o) > 0.0) onShape = true
            }
            if (covered == 0.0 && !onShape && c < NEAR_MIDDLE) return tries[c]
            if (covered == 0.0 && clearOfText < 0) clearOfText = c
            if (covered < leastCovered) {
                leastCovered = covered
                least = c
            }
        }
        return tries[if (clearOfText >= 0) clearOfText else least]
    }

    /** The area [a] and [b] share (0 when they only touch). */
    private fun overlap(a: Box, b: Box): Double {
        val w = minD(a.x + a.width, b.x + b.width) - maxD(a.x, b.x)
        val h = minD(a.y + a.height, b.y + b.height) - maxD(a.y, b.y)
        return if (w > 0.0 && h > 0.0) w * h else 0.0
    }

    /** [v] kept within [reach] either way. */
    private fun bounded(v: Double, reach: Double): Double = if (v > reach) reach else if (v < -reach) -reach else v

    /** A centred text moved left or right to stay inside 0 to [limit] (infinite: not moved). */
    private fun placeInside(op: DrawOp.Text, limit: Double): DrawOp.Text {
        if (limit == Double.POSITIVE_INFINITY) return op
        var shift = 0.0
        if (op.box.x + op.box.width > limit - 4.0) shift = limit - 4.0 - (op.box.x + op.box.width)
        if (op.box.x + shift < 4.0) shift = 4.0 - op.box.x
        if (shift == 0.0) return op
        val b = op.box
        val lines = ArrayList<TextLine>(op.lines.size)
        for (line in op.lines) lines.add(TextLine(line.start, line.end, line.x + shift, line.baseline, line.width, line.rtl, line.hyphen))
        return DrawOp.Text(op.text, op.size, op.weight, op.color, Box(b.x + shift, b.y, b.width, b.height), lines, op.spans, op.direction, op.rotation)
    }

    /** `offsetX`/`offsetY` as svgDraw reads them: `parseInt(String(v))` when truthy, else 0 (and 0 for NaN). */
    private fun offset(v: C4Value?): Double {
        if (v == null) return 0.0
        val d = when (v.form) {
            C4ValueForm.NUMBER -> v.number
            C4ValueForm.STRING -> if (v.text.isEmpty()) 0.0 else JsNumber.parseInt(v.text)
            else -> 0.0
        }
        return if (d.isNaN()) 0.0 else d
    }

    /** A filled arrowhead 10 long and 10 wide whose reference point, 9 along it, is at [at], pointing along [dir]. */
    private fun arrow(at: Point, dir: Point, ref: Double, out: MutableList<DrawOp>) {
        val len = sqrt(dir.x * dir.x + dir.y * dir.y)
        if (len == 0.0) return
        val ux = dir.x / len
        val uy = dir.y / len
        val tipX = at.x + ux * (10.0 - ref)
        val tipY = at.y + uy * (10.0 - ref)
        val baseX = tipX - ux * 10.0
        val baseY = tipY - uy * 10.0
        out.add(
            DrawOp.Path(
                listOf(
                    PathCommand.MoveTo(baseX - uy * 5.0, baseY + ux * 5.0),
                    PathCommand.LineTo(tipX, tipY),
                    PathCommand.LineTo(baseX + uy * 5.0, baseY - ux * 5.0),
                    PathCommand.Close,
                ),
                ColorRef.Token(ARROW), null,
            ),
        )
    }

    private fun center(model: C4Model, l: Layout, end: Int, dy: Double): Point? {
        val ne = model.elements.size
        if (end < ne) {
            val s = l.shapes[end] ?: return null
            return Point(s.x + s.width / 2.0, s.y + dy + s.height / 2.0)
        }
        if (end - ne >= l.boxes.size) return null
        val b = l.boxes[end - ne] ?: return null
        return Point(b.x + b.width / 2.0, b.y + dy + b.height / 2.0)
    }

    private fun intersectAt(model: C4Model, l: Layout, end: Int, dy: Double, px: Double, py: Double): Point? {
        val ne = model.elements.size
        if (end < ne) {
            val s = l.shapes[end] ?: return null
            val p = intersect(s, px, py - dy)
            return Point(p.x, p.y + dy)
        }
        if (end - ne >= l.boxes.size) return null
        val b = l.boxes[end - ne] ?: return null
        return rect(b.x + b.width / 2.0, b.y + dy + b.height / 2.0, b.width, b.height, px, py)
    }

    /** The ops of shape [s] with its top-left at ([x], [y]). */
    private fun shapeOps(s: Shape, x: Double, y: Double, fill: ColorRef?, stroke: Stroke?, out: MutableList<DrawOp>) {
        when (s.form) {
            PERSON -> {
                out.add(DrawOp.Rect(x, y + s.bodyTop, s.width, s.bodyHeight, s.bodyRadius, fill, stroke))
                out.add(DrawOp.Ellipse(x + s.width / 2.0, y + s.headRadius, s.headRadius, s.headRadius, fill, stroke))
            }
            CYLINDER -> {
                val rx = s.rx
                val ry = s.ry
                val left = x
                val right = x + s.width
                val cx = x + rx
                val bodyBottom = y + s.height - ry
                val c = ArrayList<PathCommand>()
                // The top ellipse's far half, the right side, the bottom's near half, the left side.
                c.add(PathCommand.MoveTo(left, y + ry))
                c.addAll(quarter(left, y + ry, cx, y, rx, ry, true))
                c.addAll(quarter(cx, y, right, y + ry, rx, ry, false))
                c.add(PathCommand.LineTo(right, bodyBottom))
                c.addAll(quarter(right, bodyBottom, cx, bodyBottom + ry, rx, ry, true))
                c.addAll(quarter(cx, bodyBottom + ry, left, bodyBottom, rx, ry, false))
                c.add(PathCommand.Close)
                out.add(DrawOp.Path(c, fill, stroke))
                // The top ellipse's near half.
                val front = ArrayList<PathCommand>()
                front.add(PathCommand.MoveTo(left, y + ry))
                front.addAll(quarter(left, y + ry, cx, y + 2.0 * ry, rx, ry, true))
                front.addAll(quarter(cx, y + 2.0 * ry, right, y + ry, rx, ry, false))
                out.add(DrawOp.Path(front, null, stroke))
            }
            QUEUE -> {
                val rx = s.rx
                val ry = s.ry
                val bodyLeft = x + rx
                val bodyRight = x + s.width - rx
                val cy = y + ry
                val bottom = y + s.height
                val c = ArrayList<PathCommand>()
                c.add(PathCommand.MoveTo(bodyLeft, bottom))
                c.addAll(quarter(bodyLeft, bottom, x, cy, rx, ry, false))
                c.addAll(quarter(x, cy, bodyLeft, y, rx, ry, true))
                c.add(PathCommand.LineTo(bodyRight, y))
                c.addAll(quarter(bodyRight, y, bodyRight + rx, cy, rx, ry, false))
                c.addAll(quarter(bodyRight + rx, cy, bodyRight, bottom, rx, ry, true))
                c.add(PathCommand.Close)
                out.add(DrawOp.Path(c, fill, stroke))
                val front = ArrayList<PathCommand>()
                front.add(PathCommand.MoveTo(bodyRight, y))
                front.addAll(quarter(bodyRight, y, bodyRight - rx, cy, rx, ry, false))
                front.addAll(quarter(bodyRight - rx, cy, bodyRight, bottom, rx, ry, true))
                out.add(DrawOp.Path(front, null, stroke))
            }
            FRAMED -> {
                out.add(DrawOp.Rect(x, y, s.width, s.height, 0.0, fill, stroke))
                out.add(
                    DrawOp.Path(
                        listOf(
                            PathCommand.MoveTo(x + FRAME, y), PathCommand.LineTo(x + FRAME, y + s.height),
                            PathCommand.MoveTo(x + s.width - FRAME, y), PathCommand.LineTo(x + s.width - FRAME, y + s.height),
                        ),
                        null, stroke,
                    ),
                )
            }
            else -> out.add(DrawOp.Rect(x, y, s.width, s.height, CORNER, fill, stroke))
        }
    }

    /**
     * A quarter of an ellipse with radii [rx] and [ry] from ([x0], [y0]) to ([x1], [y1]) as one cubic Bézier
     * (the 4/3 (√2 − 1) constant): [verticalFirst] when it leaves the start along y (the start is at the
     * end of a horizontal axis), else along x.
     */
    private fun quarter(x0: Double, y0: Double, x1: Double, y1: Double, rx: Double, ry: Double, verticalFirst: Boolean): List<PathCommand> {
        val dx = x1 - x0
        val dy = y1 - y0
        if (verticalFirst) {
            return listOf(PathCommand.CubicTo(x0, y0 + dy * KAPPA, x1 - dx * KAPPA, y1, x1, y1))
        }
        return listOf(PathCommand.CubicTo(x0 + dx * KAPPA, y0, x1, y1 - dy * KAPPA, x1, y1))
    }

    private fun union(a: Box?, b: Box?): Box {
        if (a == null) return b ?: Box(0.0, 0.0, 0.0, 0.0)
        if (b == null) return a
        return Boxes.union(a, b)
    }

    private val GREY_LUMINANCE = ThemeColor.luminance(GREY)

    /** Mermaid's boundary text colour #444444 on [fill], or white when that stands out more (WCAG contrast). */
    private fun textOn(fill: Rgba): Rgba {
        val f = ThemeColor.luminance(fill)
        val grey = if (f > GREY_LUMINANCE) (f + 0.05) / (GREY_LUMINANCE + 0.05) else (GREY_LUMINANCE + 0.05) / (f + 0.05)
        val white = 1.05 / (f + 0.05)
        return if (grey >= white) GREY else WHITE
    }

    /**
     * A CSS colour Mermaid's style would draw, or null when it is none merfolk reads or the host's
     * [Sheet.sources] drop the source's colours (the default stays).
     */
    private fun color(s: String?, sheet: Sheet): Rgba? {
        if (s == null || s.isEmpty()) return null
        return sheet.sources.color(ThemeColor.parseOverride(s)?.toRgba())
    }

    private fun elementSpoken(e: C4Element): String {
        val ext = if (e.kind.startsWith("external_")) "External " else ""
        val sb = StringBuilder()
        sb.append(ext).append(stereotypeName(e))
        if (e.label.isNotEmpty()) sb.append(": ").append(e.label)
        val techn = e.techn
        if (!techn.isNullOrEmpty()) sb.append(" [").append(techn).append(']')
        val descr = e.descr
        if (!descr.isNullOrEmpty()) sb.append(". ").append(descr)
        return LabelText.oneLine(MermaidLexing.breakLines(sb.toString()))
    }

    private fun boundarySpoken(b: C4Boundary): String {
        val what = if (b.field("nodeType") != null) "Deployment node" else "Boundary"
        val sb = StringBuilder(what)
        if (b.label.isNotEmpty()) sb.append(": ").append(b.label)
        val type = b.type
        if (!type.isNullOrEmpty()) sb.append(" [").append(type).append(']')
        val descr = b.descr
        if (!descr.isNullOrEmpty()) sb.append(". ").append(descr)
        return LabelText.oneLine(MermaidLexing.breakLines(sb.toString()))
    }

    private fun relSpoken(model: C4Model, rel: C4Rel, k: Int): String {
        // Rel_Back's arrowhead is at its first end (C4-PlantUML's `from <-- to`): read the way it points.
        val back = rel.type == "rel_b"
        val from = name(model, rel.field(if (back) "to" else "from"))
        val to = name(model, rel.field(if (back) "from" else "to"))
        val sb = StringBuilder()
        if (model.c4Type == "C4Dynamic") sb.append(k + 1).append(": ")
        sb.append(from).append(if (rel.type == "birel") " and " else " to ").append(to)
        if (rel.label.isNotEmpty()) sb.append(": ").append(rel.label)
        val techn = rel.techn
        if (!techn.isNullOrEmpty()) sb.append(" [").append(techn).append(']')
        return LabelText.oneLine(MermaidLexing.breakLines(sb.toString()))
    }

    /** What a relationship end is called: the element's or boundary's label, else its alias. */
    private fun name(model: C4Model, alias: C4Value?): String {
        if (alias == null) return ""
        for (e in model.elements) if (alias.same(e.field("alias"))) return e.label.ifEmpty { alias.text }
        for (b in model.boundaries) if (alias.same(b.field("alias"))) return b.label.ifEmpty { alias.text }
        return alias.text
    }

    // ---- Size guess ----

    /**
     * [EstimatedSize.of] for [model]: the layout run on [TestTextMeasurer]'s counted text, as authored or,
     * when that is wider than the width class allows at readable size, adaptive.
     */
    fun estimate(model: C4Model, viewport: Viewport, policy: LayoutPolicy): EstimatedSize {
        if (model.isEmpty) return EstimatedSize.ZERO
        val control = Control()
        val result = scene(model, TestTextMeasurer(), Theme.NEO_LITE, control, viewport, policy)
        val s = result.scene ?: return EstimatedSize.ZERO
        return EstimatedSize(s.width, s.height)
    }
}
