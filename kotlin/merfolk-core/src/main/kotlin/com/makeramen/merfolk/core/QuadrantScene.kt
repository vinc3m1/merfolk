package com.makeramen.merfolk.core

// The quadrant chart's layout and scene: internal. Port changes line by line to QuadrantScene.swift.
// Arithmetic only (tools/check-float-ops.sh).
//
// The geometry is Mermaid 12.2.0's QuadrantBuilder (diagrams/quadrant-chart/quadrantBuilder.ts, MIT,
// Copyright (c) 2014 - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md) with the default
// `quadrantChart` settings: a 500 × 500 chart, room for the title (20 + 2 × 10) at the top, for the
// x-axis labels (16 + 2 × 5) at the top, or at the bottom once there are points, and for the y-axis
// labels at the left, the four quadrants inside a 5 padding, their labels at the centre (or 5 from
// the top once there are points), points by d3's linear scale (`a × (1 − t) + b × t`) with their
// labels 5 below, the outer border 2 wide and the inner lines 1. The y-axis labels are turned −90°
// (DrawOp.Text.rotation). Colours are the redux themes' `quadrant*` tokens; a point with no colour
// of its own takes `quadrantPointFill`, which Mermaid's theme computes as no colour, so it is the
// drawing's `textColor` (the SVG's own fill) unless the source sets it.
//
// Adaptive, for a bounded width the 500-point chart does not fit at readable size: the chart is drawn
// as wide as the width class, its text sizes kept and its labels wrapped at the plot's room, the
// others measured again once the y-axis labels have set their band; the plot square, or taller to
// hold the y-axis and quadrant labels (Adaptations.FIT_CHART). A plot that would be under 120 a side
// or a word wider than its room stays as authored.

internal object QuadrantScene {
    private const val CHART = 500.0
    private const val TITLE_PADDING = 10.0
    private const val TITLE_SIZE = 20.0
    private const val QUADRANT_PADDING = 5.0
    private const val AXIS_PADDING = 5.0
    private const val AXIS_SIZE = 16.0
    private const val QUADRANT_SIZE = 16.0
    private const val QUADRANT_TEXT_TOP = 5.0
    private const val POINT_TEXT_PADDING = 5.0
    private const val POINT_SIZE = 12.0
    private const val POINT_RADIUS = 5.0
    private const val INNER_BORDER = 1.0
    private const val OUTER_BORDER = 2.0
    private const val MAX_RADIUS = 1000.0

    /** Fitted, the smallest plot side kept; a narrower one stays as authored. */
    private const val MIN_PLOT = 120.0

    fun fill(q: Int): String = "quadrant${q}Fill"

    fun textFill(q: Int): String = "quadrant${q}TextFill"

    const val POINT_FILL = "quadrantPointFill"
    const val POINT_TEXT = "quadrantPointTextFill"
    const val X_AXIS_TEXT = "quadrantXAxisTextFill"
    const val Y_AXIS_TEXT = "quadrantYAxisTextFill"
    const val INNER_STROKE = "quadrantInternalBorderStrokeFill"
    const val OUTER_STROKE = "quadrantExternalBorderStrokeFill"
    const val TITLE = "quadrantTitleFill"

    /** merfolk's own: a point's outline with no `stroke-color` of its own, `quadrantPointFill` when the source sets it, else none. */
    const val POINT_STROKE = "quadrantPointStroke"

    private val TOKENS = arrayOf(
        fill(1), fill(2), fill(3), fill(4), textFill(1), textFill(2), textFill(3), textFill(4), POINT_TEXT, X_AXIS_TEXT,
        Y_AXIS_TEXT, INNER_STROKE, OUTER_STROKE, TITLE,
    )

    /** [theme]'s palette for [dark] with the quadrant tokens added, resolved with [source] overrides. */
    fun palette(theme: Theme, dark: Boolean, source: List<ThemeOverride>): Palette {
        val base = if (dark) theme.dark else theme.light
        val resolved = ThemeResolver.resolve(dark, emptyList(), source)
        val entries = ArrayList<PaletteEntry>(base.entries.size + TOKENS.size + 2)
        for (e in base.entries) entries.add(PaletteEntry(e.name, resolved.color(e.name) ?: e.color))
        for (t in TOKENS) entries.add(PaletteEntry(t, resolved.color(t) ?: Rgba(0, 0, 0, 0xff)))
        entries.addAll(derived(resolved))
        return Palette(entries)
    }

    /**
     * The tokens a quadrant scene derives from other colours: a point's fill, `quadrantPointFill` as
     * set, else `textColor`; its outline, `quadrantPointFill` as set, else none.
     * [ResolvedColors.scenePalette] derives them again when a view resolves host colours.
     */
    fun derived(resolved: ResolvedColors): List<PaletteEntry> {
        val set = resolved.color(POINT_FILL)
        val text = resolved.color("textColor") ?: Rgba(0, 0, 0, 0xff)
        return listOf(PaletteEntry(POINT_FILL, set ?: text), PaletteEntry(POINT_STROKE, set ?: Rgba(0, 0, 0, 0)))
    }

    private class MeasurerFailed : RuntimeException()

    fun scene(model: QuadrantModel, measurer: TextMeasurer, theme: Theme, control: Control, viewport: Viewport, policy: LayoutPolicy): SceneResult {
        var scene: Scene?
        try {
            scene = build(model, measurer, false, theme, control, viewport, policy)
        } catch (e: MeasurerFailed) {
            scene = try {
                build(model, TestTextMeasurer(), true, theme, control, viewport, policy)
            } catch (e: MeasurerFailed) {
                return SceneResult(null, listOf(Merfolk.internalErrorDiagnostic("the test measurer failed")))
            }
        }
        if (control.stopReason != null || scene == null) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        return SceneResult(scene, emptyList())
    }

    /** The chart's side: Mermaid's 500, or the width class's floor when adaptive and 500 does not fit. */
    private fun side(viewport: Viewport, policy: LayoutPolicy, fontSize: Double): Double {
        val budget = viewport.budget(fontSize)
        if (policy == LayoutPolicy.ADAPTIVE && budget != Double.POSITIVE_INFINITY && CHART > budget) {
            val floor = viewport.widthClass.floor
            return if (floor < CHART) floor else CHART
        }
        return CHART
    }

    /**
     * Whether [p] lands on the chart. Mermaid draws a point outside 0 to 1 (`0x5`, `015`) past the plot,
     * and one at NaN at its canvas's edge with the label at the top-left corner: merfolk leaves both out.
     */
    fun drawn(p: QuadrantPoint): Boolean = p.x >= 0.0 && p.x <= 1.0 && p.y >= 0.0 && p.y <= 1.0

    private fun build(
        model: QuadrantModel,
        measurer: TextMeasurer,
        fallback: Boolean,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
    ): Scene? {
        val fontSize = theme.metrics.fontSize
        var chart = side(viewport, policy, fontSize)
        var adapted = chart != CHART
        if (!control.charge(model.points.size.toLong() + 8)) return null

        val title = model.drawnTitle ?: ""
        val showX = model.xAxisLeft.isNotEmpty() || model.xAxisRight.isNotEmpty()
        val showY = model.yAxisBottom.isNotEmpty() || model.yAxisTop.isNotEmpty()
        val showTitle = title.isNotEmpty()
        val xBottom = model.points.isNotEmpty()
        val middleX = model.xAxisRight.isNotEmpty()
        val middleY = model.yAxisTop.isNotEmpty()

        // The texts, measured in a batch: title, quadrants, axes, points. As authored nothing wraps,
        // as in Mermaid. Fitted to a narrow width, the title, quadrant and axis labels wrap at the room
        // the plot leaves them, and the bands grow to hold them: the y-axis labels at the plot's height
        // as Mermaid's 26 band would leave it (the plot is at least that tall), then, once their band is
        // known, the others again at the plot's width that band leaves. A plot under MIN_PLOT a side or a
        // word wider than its room keeps Mermaid's 500 (as authored; the view pans).
        val band = AXIS_PADDING * 2.0 + AXIS_SIZE
        val bandTitle = TITLE_SIZE + TITLE_PADDING * 2.0
        var ySpace = band
        val down = chart - QUADRANT_PADDING * 2.0 - (if (showY) band else 0.0)
        var requests = requests(model, title, chart, adapted, down, down, middleX, middleY)
        var measured = Planner.measureOnce(measurer, requests) ?: throw MeasurerFailed()
        var rounds = 1
        if (adapted) {
            var held = down >= MIN_PLOT
            if (held && showY) {
                val yh = if (measured[7].height > measured[8].height) measured[7].height else measured[8].height
                if (yh > AXIS_SIZE) ySpace = AXIS_PADDING * 2.0 + yh
                if (ySpace != band) {
                    val across = chart - QUADRANT_PADDING * 2.0 - ySpace
                    held = across >= MIN_PLOT
                    if (held) {
                        requests = requests(model, title, chart, adapted, across, down, middleX, middleY)
                        val again = Planner.measureOnce(measurer, requests) ?: throw MeasurerFailed()
                        rounds++
                        // The y-axis labels' requests are the same: their first measures, which set the band, stay.
                        val kept = ArrayList<TextMeasurement>(again.size)
                        for (k in again.indices) kept.add(if (k == 7 || k == 8) measured[k] else again[k])
                        measured = kept
                    }
                }
            }
            if (held) held = inRoom(requests, measured)
            if (!held) {
                chart = CHART
                adapted = false
                ySpace = band
                requests = requests(model, title, chart, adapted, chart, chart, middleX, middleY)
                measured = Planner.measureOnce(measurer, requests) ?: throw MeasurerFailed()
                rounds++
            }
        }

        // calculateSpace, with the bands as tall as their wrapped labels when fitted.
        var xSpace = band
        var titleTop = if (showTitle) bandTitle else 0.0
        if (adapted) {
            val xh = if (measured[5].height > measured[6].height) measured[5].height else measured[6].height
            if (xh > AXIS_SIZE) xSpace = AXIS_PADDING * 2.0 + xh
            if (showTitle && measured[0].height > TITLE_SIZE) titleTop = measured[0].height + TITLE_PADDING * 2.0
        }
        val xTop = if (!xBottom && showX) xSpace else 0.0
        val xBelow = if (xBottom && showX) xSpace else 0.0
        val yLeft = if (showY) ySpace else 0.0
        val left = QUADRANT_PADDING + yLeft
        val top = QUADRANT_PADDING + xTop + titleTop
        val width = chart - QUADRANT_PADDING * 2.0 - yLeft
        var height = if (adapted) width else chart - QUADRANT_PADDING * 2.0 - xTop - xBelow - titleTop
        if (adapted) {
            // Square, or as tall as the y-axis labels' room, or taller when a wrapped quadrant label
            // needs it (5 above and below it).
            if (down > height) height = down
            for (k in 0 until 4) {
                if (model.quadrants[k].isEmpty()) continue
                val need = (measured[1 + k].height + QUADRANT_TEXT_TOP * 2.0) * 2.0
                if (need > height) height = need
            }
        }
        val sceneHeight = if (adapted) top + height + QUADRANT_PADDING + xBelow else chart
        val halfWidth = width / 2.0
        val halfHeight = height / 2.0

        val ops = ArrayList<DrawOp>()
        val pointElements = ArrayList<SceneElement>()
        val axisElements = ArrayList<SceneElement>()
        val quadrantElements = ArrayList<SceneElement>()
        // Quadrants and axes have no statement of their own in the model: the start of the source.
        val headerRange = SourceRange(0, 0, 1, 1, 1, 1)

        // Reading order: the axes, then each quadrant with the points in it (1 top right, 2 top left,
        // 3 bottom left, 4 bottom right; a point on a middle line is in the quadrant above or right). A
        // point has no `parent`: its label may cross its quadrant's edge.
        val quadrantOf = IntArray(model.points.size)
        for (i in model.points.indices) {
            val p = model.points[i]
            if (!drawn(p)) continue
            quadrantOf[i] = if (p.y >= 0.5) (if (p.x >= 0.5) 1 else 2) else (if (p.x >= 0.5) 4 else 3)
        }
        var next = 0
        val xOrder = if (showX) next++ else 0
        val yOrder = if (showY) next++ else 0
        val quadrantOrder = IntArray(4)
        val pointOrder = IntArray(model.points.size)
        for (k in 1..4) {
            quadrantOrder[k - 1] = next++
            for (i in model.points.indices) if (quadrantOf[i] == k) pointOrder[i] = next++
        }

        // getQuadrants: 1 top right, 2 top left, 3 bottom left, 4 bottom right.
        val qx = doubleArrayOf(left + halfWidth, left, left, left + halfWidth)
        val qy = doubleArrayOf(top, top, top + halfHeight, top + halfHeight)
        for (k in 0 until 4) {
            val box = Box(qx[k], qy[k], halfWidth, halfHeight)
            val req = requests[1 + k]
            val m = measured[1 + k]
            val cx = box.x + box.width / 2.0
            val label = if (model.points.isEmpty()) {
                SceneText.placed(req, m, cx - m.width / 2.0, box.y + box.height / 2.0 - m.height / 2.0, m.width, TextAlign.CENTER, ColorRef.Token(textFill(k + 1)))
            } else {
                SceneText.placed(req, m, cx - m.width / 2.0, box.y + QUADRANT_TEXT_TOP, m.width, TextAlign.CENTER, ColorRef.Token(textFill(k + 1)))
            }
            val groupOps = ArrayList<DrawOp>()
            groupOps.add(DrawOp.Rect(box.x, box.y, box.width, box.height, 0.0, ColorRef.Token(fill(k + 1)), null))
            if (model.quadrants[k].isNotEmpty()) groupOps.add(label)
            val id = "quadrant:${k + 1}"
            ops.add(DrawOp.Group(id, groupOps))
            val spoken = "Quadrant ${k + 1}" + if (model.quadrants[k].isEmpty()) "" else ": " + model.quadrants[k]
            quadrantElements.add(SceneElement(id, ElementKind.CLUSTER, box, HitShape.RoundedRect(box, 0.0), null, spoken, quadrantOrder[k], null, headerRange))
        }

        // getBorders.
        val half = OUTER_BORDER / 2.0
        val outer = Stroke(ColorRef.Token(OUTER_STROKE), OUTER_BORDER, emptyList())
        val inner = Stroke(ColorRef.Token(INNER_STROKE), INNER_BORDER, emptyList())
        ops.add(line(left - half, top, left + width + half, top, outer))
        ops.add(line(left + width, top + half, left + width, top + height - half, outer))
        ops.add(line(left - half, top + height, left + width + half, top + height, outer))
        ops.add(line(left, top + half, left, top + height - half, outer))
        ops.add(line(left + halfWidth, top + half, left + halfWidth, top + height - half, inner))
        ops.add(line(left + half, top + halfHeight, left + width - half, top + halfHeight, inner))

        // getQuadrantPoints, drawn newest first as Mermaid's builder holds them (so the first is on top).
        val pointOps = arrayOfNulls<DrawOp>(model.points.size)
        for (i in model.points.indices) {
            val p = model.points[i]
            if (!drawn(p)) continue
            val style = p.style.over(model.classDef(p.className)?.style)
            val x = left * (1.0 - p.x) + (width + left) * p.x
            val y = (height + top) * (1.0 - p.y) + top * p.y
            var r = style.radius ?: POINT_RADIUS
            if (r > MAX_RADIUS) r = MAX_RADIUS
            val fillColor = hex(style.color)?.let { ColorRef.Literal(it) } ?: ColorRef.Token(POINT_FILL)
            val strokeWidth = pixels(style.strokeWidth)
            val stroke = if (strokeWidth > 0.0) Stroke(hex(style.strokeColor)?.let { ColorRef.Literal(it) } ?: ColorRef.Token(POINT_STROKE), strokeWidth, emptyList()) else null
            val req = requests[9 + i]
            val m = measured[9 + i]
            val label = SceneText.placed(req, m, x - m.width / 2.0, y + POINT_TEXT_PADDING, m.width, TextAlign.CENTER, ColorRef.Token(POINT_TEXT))
            pointOps[i] = DrawOp.Group(p.elementId, listOf(DrawOp.Ellipse(x, y, r, r, fillColor, stroke), label))
            val reach = r + strokeWidth / 2.0
            var bx0 = x - reach
            var bx1 = x + reach
            var by1 = y + reach
            if (m.width > 0.0) {
                if (label.box.x < bx0) bx0 = label.box.x
                if (label.box.x + label.box.width > bx1) bx1 = label.box.x + label.box.width
                if (label.box.y + label.box.height > by1) by1 = label.box.y + label.box.height
            }
            val bounds = Box(bx0, y - reach, bx1 - bx0, by1 - (y - reach))
            val spoken = p.label + ", x " + JsNumber.string(p.x) + ", y " + JsNumber.string(p.y)
            pointElements.add(
                SceneElement(p.elementId, ElementKind.NODE, bounds, HitShape.RoundedRect(bounds, 0.0), null, spoken, pointOrder[i], null, p.range),
            )
        }
        for (i in model.points.indices.reversed()) pointOps[i]?.let { ops.add(it) }

        // getAxisLabels.
        val xLabelY = if (!xBottom) AXIS_PADDING + titleTop else AXIS_PADDING + top + height + QUADRANT_PADDING
        val axisOps = ArrayList<DrawOp>()
        if (showX) {
            val parts = ArrayList<DrawOp>()
            var box: Box? = null
            if (model.xAxisLeft.isNotEmpty()) {
                val x = left + (if (middleX) halfWidth / 2.0 else 0.0)
                val op = horizontal(requests[5], measured[5], x, xLabelY, middleX, X_AXIS_TEXT)
                parts.add(op)
                box = op.box
            }
            if (model.xAxisRight.isNotEmpty()) {
                val x = left + halfWidth + (if (middleX) halfWidth / 2.0 else 0.0)
                val op = horizontal(requests[6], measured[6], x, xLabelY, middleX, X_AXIS_TEXT)
                parts.add(op)
                box = union(box, op.box)
            }
            if (box != null) {
                axisOps.add(DrawOp.Group("axis:x", parts))
                axisElements.add(SceneElement("axis:x", ElementKind.NODE, box, HitShape.RoundedRect(box, 0.0), null, axisSpoken("x-axis", model.xAxisLeft, model.xAxisRight), xOrder, null, headerRange))
            }
        }
        if (showY) {
            val parts = ArrayList<DrawOp>()
            var box: Box? = null
            if (model.yAxisBottom.isNotEmpty()) {
                val y = top + height - (if (middleY) halfHeight / 2.0 else 0.0)
                val op = vertical(requests[7], measured[7], AXIS_PADDING, y, middleY, Y_AXIS_TEXT)
                parts.add(op)
                box = turned(op)
            }
            if (model.yAxisTop.isNotEmpty()) {
                val y = top + halfHeight - (if (middleY) halfHeight / 2.0 else 0.0)
                val op = vertical(requests[8], measured[8], AXIS_PADDING, y, middleY, Y_AXIS_TEXT)
                parts.add(op)
                box = union(box, turned(op))
            }
            if (box != null) {
                axisOps.add(DrawOp.Group("axis:y", parts))
                axisElements.add(SceneElement("axis:y", ElementKind.NODE, box, HitShape.RoundedRect(box, 0.0), null, axisSpoken("y-axis", model.yAxisBottom, model.yAxisTop), yOrder, null, headerRange))
            }
        }
        ops.addAll(axisOps)

        // getTitle: centred, 10 from the top.
        if (showTitle) {
            val m = measured[0]
            ops.add(SceneText.placed(requests[0], m, chart / 2.0 - m.width / 2.0, TITLE_PADDING, m.width, TextAlign.CENTER, ColorRef.Token(TITLE)))
        }

        val elements = ArrayList<SceneElement>(pointElements.size + axisElements.size + 4)
        elements.addAll(pointElements)
        elements.addAll(axisElements)
        elements.addAll(quadrantElements)

        val source = ArrayList<ThemeOverride>(model.themeVariables.size)
        for (v in model.themeVariables) source.add(ThemeOverride(v.name, v.value, v.range))
        val light = palette(theme, false, source)
        val dark = palette(theme, true, source)
        val budget = viewport.budget(fontSize)
        val widthClass = if (policy == LayoutPolicy.ADAPTIVE) viewport.widthClass else WidthClass.UNBOUNDED
        val fits = !viewport.widthClass.isBounded || chart <= budget
        val fitScale = if (viewport.widthClass.isBounded && chart > viewport.widthClass.floor) viewport.widthClass.floor / chart else 1.0
        val report = AdaptationReport(
            if (adapted) listOf(Adaptations.FIT_CHART) else emptyList(), fallback, policy, widthClass, null, null, 0, fits,
            fontSize * fitScale, rounds, 1, AdaptationDecision.NONE,
        )
        return Scene(chart, sceneHeight, light, dark, ops, elements, report, model.accTitle ?: model.drawnTitle, model.accDescr, source)
    }

    /**
     * The texts to measure: title, quadrants, axes, points. Fitted ([adapted]), the title wraps at the
     * chart less its padding, a quadrant label at its quadrant less 5 each side, an x-axis label at its
     * half of the plot's width [across] (or all of it, alone), a y-axis label at its half of [down].
     */
    private fun requests(
        model: QuadrantModel,
        title: String,
        chart: Double,
        adapted: Boolean,
        across: Double,
        down: Double,
        middleX: Boolean,
        middleY: Boolean,
    ): List<TextRequest> {
        val inf = Double.POSITIVE_INFINITY
        val requests = ArrayList<TextRequest>(9 + model.points.size)
        requests.add(TextRequest(title, TITLE_SIZE, if (adapted) chart - TITLE_PADDING * 2.0 else inf))
        for (q in model.quadrants) requests.add(TextRequest(q, QUADRANT_SIZE, if (adapted) across / 2.0 - QUADRANT_TEXT_TOP * 2.0 else inf))
        val xRoom = if (adapted) (if (middleX) across / 2.0 else across) else inf
        val yRoom = if (adapted) (if (middleY) down / 2.0 else down) else inf
        requests.add(TextRequest(model.xAxisLeft, AXIS_SIZE, xRoom))
        requests.add(TextRequest(model.xAxisRight, AXIS_SIZE, xRoom))
        requests.add(TextRequest(model.yAxisBottom, AXIS_SIZE, yRoom))
        requests.add(TextRequest(model.yAxisTop, AXIS_SIZE, yRoom))
        for (p in model.points) requests.add(TextRequest(p.label, POINT_SIZE))
        return requests
    }

    /**
     * Whether each fitted label is no wider than its room: a word wider than its line spills out. The
     * title may take its padding, and a quadrant label its 5 each side, still in the chart and its quadrant.
     */
    private fun inRoom(requests: List<TextRequest>, measured: List<TextMeasurement>): Boolean {
        for (k in 0 until 9) {
            val slack = if (k == 0) TITLE_PADDING * 2.0 else if (k < 5) QUADRANT_TEXT_TOP * 2.0 else 0.0
            if (measured[k].width > requests[k].maxWidth + slack) return false
        }
        return true
    }

    private fun axisSpoken(axis: String, from: String, to: String): String =
        if (to.isEmpty()) "$axis: $from" else if (from.isEmpty()) "$axis: $to" else "$axis: $from to $to"

    private fun line(x1: Double, y1: Double, x2: Double, y2: Double, stroke: Stroke): DrawOp =
        DrawOp.Path(listOf(PathCommand.MoveTo(x1, y1), PathCommand.LineTo(x2, y2)), null, stroke)

    /** A label with its top at [y] (`hanging`), centred on [x] when [middle], else starting there. */
    private fun horizontal(req: TextRequest, m: TextMeasurement, x: Double, y: Double, middle: Boolean, token: String): DrawOp.Text {
        val l = if (middle) x - m.width / 2.0 else x
        return SceneText.placed(req, m, l, y, m.width, TextAlign.CENTER, ColorRef.Token(token))
    }

    /**
     * A label turned −90° about ([x], [y]) as Mermaid's `rotate(-90)` turns it: it reads upward, its
     * top towards the left at [x], ending at [y] (or centred on it when [middle]). The op's box is the
     * unturned box with the same centre, and the turn is about that centre.
     */
    private fun vertical(req: TextRequest, m: TextMeasurement, x: Double, y: Double, middle: Boolean, token: String): DrawOp.Text {
        val cx = x + m.height / 2.0
        val cy = if (middle) y else y - m.width / 2.0
        val op = SceneText.placed(req, m, cx - m.width / 2.0, cy - m.height / 2.0, m.width, TextAlign.CENTER, ColorRef.Token(token))
        val b = op.box
        val turn = TextRotation(-90.0, b.x + b.width / 2.0, b.y + b.height / 2.0)
        return DrawOp.Text(op.text, op.size, op.weight, op.color, op.box, op.lines, op.spans, op.direction, turn)
    }

    /** The box a −90° text op covers once turned. */
    private fun turned(op: DrawOp.Text): Box {
        val b = op.box
        val cx = b.x + b.width / 2.0
        val cy = b.y + b.height / 2.0
        return Box(cx - b.height / 2.0, cy - b.width / 2.0, b.height, b.width)
    }

    private fun union(a: Box?, b: Box): Box {
        if (a == null) return b
        val x0 = if (a.x < b.x) a.x else b.x
        val y0 = if (a.y < b.y) a.y else b.y
        val x1 = if (a.x + a.width > b.x + b.width) a.x + a.width else b.x + b.width
        val y1 = if (a.y + a.height > b.y + b.height) a.y + a.height else b.y + b.height
        return Box(x0, y0, x1 - x0, y1 - y0)
    }

    /** A colour SVG reads from Mermaid's checked value: `#rgb` or `#rrggbb` (without `#` it is no colour), else null. */
    private fun hex(s: String?): Rgba? {
        if (s == null || !s.startsWith("#")) return null
        val digits = s.substring(1)
        fun v(c: Char): Int = when (c) {
            in '0'..'9' -> c - '0'
            in 'a'..'f' -> c - 'a' + 10
            else -> c - 'A' + 10
        }
        if (digits.length == 3) return Rgba(v(digits[0]) * 17, v(digits[1]) * 17, v(digits[2]) * 17, 0xff)
        return Rgba(v(digits[0]) * 16 + v(digits[1]), v(digits[2]) * 16 + v(digits[3]), v(digits[4]) * 16 + v(digits[5]), 0xff)
    }

    /** `stroke-width`'s digits (`2px`), at most 1000; 0 for none. */
    private fun pixels(s: String?): Double {
        if (s == null || s.length < 3) return 0.0
        var v = 0.0
        for (k in 0 until s.length - 2) {
            v = v * 10.0 + (s[k] - '0')
            if (v > MAX_RADIUS) return MAX_RADIUS
        }
        return v
    }

    /**
     * [EstimatedSize.of] for [model]: Mermaid's 500-point square; fitted to a narrow width, as wide as
     * the width class and taller by the title and axis bands (the plot is square).
     */
    fun estimate(model: QuadrantModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize {
        if (model.isEmpty) return EstimatedSize.ZERO
        val side = side(viewport, policy, 14.0)
        if (side == CHART) return EstimatedSize(side, side)
        val band = AXIS_PADDING * 2.0 + AXIS_SIZE
        val showX = model.xAxisLeft.isNotEmpty() || model.xAxisRight.isNotEmpty()
        val showY = model.yAxisBottom.isNotEmpty() || model.yAxisTop.isNotEmpty()
        val plot = side - QUADRANT_PADDING * 2.0 - (if (showY) band else 0.0)
        val title = if (model.drawnTitle.isNullOrEmpty()) 0.0 else TITLE_SIZE + TITLE_PADDING * 2.0
        return EstimatedSize(side, plot + QUADRANT_PADDING * 2.0 + (if (showX) band else 0.0) + title)
    }
}
