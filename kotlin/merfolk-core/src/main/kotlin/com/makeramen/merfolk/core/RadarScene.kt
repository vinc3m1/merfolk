package com.makeramen.merfolk.core

// The radar chart's layout and scene: internal. Port changes line by line to RadarScene.swift.
// Arithmetic only (tools/check-float-ops.sh).
//
// The geometry is Mermaid 12.2.0's radar renderer (diagrams/radar/renderer.ts and styles.ts, MIT,
// Copyright (c) 2014 - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md) with the default `radar`
// settings: a 600 × 600 chart in 50-point margins, the radius half the smaller side, a ring for each
// tick at `radius × (i + 1) / ticks` (circles, or polygons through the axes), each axis from the
// centre to `radius × axisScaleFactor` with its label at `radius × axisLabelFactor + 4` along it,
// anchored away from the centre, the curves through each entry's `radius × (v − min) / (max − min)`
// (clipped to min and max) along its axis, closed Catmull-Rom curves (tension 0.17) as cubic Béziers
// with the circle rings, polygons with the polygon rings, the legend's 12-point boxes 20 apart at
// three quarters of the way to the top-right corner, the title at the top.
//
// No trigonometry: axis i of n points at `i / n` of a turn from twelve o'clock, so its direction is
// (sin, −cos) of that turn, which PieTrig.sinCosFraction gives: the quarter turns counted exactly in
// whole numbers and the rest by the pie chart's polynomials (exact 0 and ±1 at the quarter turns; for
// any other axis count Mermaid's JavaScript cosines and sines differ from these in the last bits only).
//
// Colours are the redux themes' as Mermaid's radar styles take them: the curves `cScale0` to
// `cScale11` at `radar.curveOpacity` (0.5) with a solid outline, the rings `radar.graticuleColor`
// (`#DEDEDE`) at `radar.graticuleOpacity` (0.3), the axes `radar.axisColor` (theme-default's
// `lineColor`, `#333333`, which the radar styles read in every theme), the texts the drawing's
// `textColor`. Mermaid styles only twelve curves; merfolk takes the colours round again for more.
// Dark, Mermaid's axes are that same `#333333` on the redux-dark-color background `#333`, so they
// cannot be seen; where the source sets no `radar.axisColor` merfolk draws them in the dark theme's
// `lineColor` (`#CCCCCC`).
//
// Where Mermaid's view box cuts what it draws (a long label at the left or right, the legend, rings
// past the radius when `ticks` is not whole), merfolk widens the scene to hold it.
//
// Adaptive, for a bounded width the 700-point chart does not fit at readable size: the chart is as
// wide as the width class, the radius as large as the axis labels at their sizes leave room for, the
// title above it and the legend below (Adaptations.FIT_CHART, Adaptations.LEGEND_BELOW). A radius that
// would be under 60 keeps Mermaid's chart, as authored, for the view to pan.

internal object RadarScene {
    const val AXIS = "radar.axisColor"
    const val GRATICULE = "radar.graticuleColor"
    const val TEXT = "textColor"

    /** merfolk's: black with the alpha of `radar.curveOpacity`, which the curve fills are drawn with. */
    const val CURVE_OPACITY = "radarCurveOpacity"

    /** merfolk's: black with the alpha of `radar.graticuleOpacity`, which the ring fill is drawn with. */
    const val GRATICULE_OPACITY = "radarGraticuleOpacity"

    /** merfolk's: the rings' fill, `radar.graticuleColor` at `radar.graticuleOpacity`. */
    const val GRATICULE_FILL = "radarGraticuleFill"

    /** A curve's colour: `cScale<k>`. */
    fun curveColor(k: Int): String = "cScale" + (k % SLOTS)

    /** merfolk's: curve [k]'s fill, `cScale<k>` at `radar.curveOpacity`. */
    fun curveFill(k: Int): String = "radarCurveFill[" + (k % SLOTS) + "]"

    private const val SLOTS = 12
    private val AXIS_DEFAULT = Rgba(0x33, 0x33, 0x33, 0xff)
    private val GRATICULE_DEFAULT = Rgba(0xDE, 0xDE, 0xDE, 0xff)

    // renderer.ts's and the radar theme's defaults.
    private const val WIDTH = 600.0
    private const val HEIGHT = 600.0
    private const val MARGIN = 50.0
    private const val AXIS_SCALE = 1.0
    private const val AXIS_LABEL = 1.05
    private const val TENSION = 0.17
    private const val LABEL_PAD = 4.0
    private const val LEGEND_BOX = 12.0
    private const val LEGEND_TEXT_X = 16.0
    private const val LEGEND_LINE = 20.0
    private const val TITLE_SIZE = 14.0
    private const val AXIS_STROKE = 2.0
    private const val AXIS_LABEL_SIZE = 12.0
    private const val CURVE_OPACITY_DEFAULT = 0.5
    private const val CURVE_STROKE = 2.0
    private const val GRATICULE_OPACITY_DEFAULT = 0.3
    private const val GRATICULE_STROKE = 1.0
    private const val LEGEND_SIZE = 12.0

    /** Fitted: the room kept at the canvas's sides, the smallest radius kept, the gap above the legend. */
    private const val FIT_PAD = 8.0
    private const val MIN_RADIUS = 60.0
    private const val LEGEND_GAP = 16.0

    private const val H_LEFT = 0
    private const val H_CENTER = 1
    private const val H_RIGHT = 2
    private const val V_TOP = 0
    private const val V_MIDDLE = 1
    /** `dominant-baseline: auto`: the first line's baseline at y. */
    private const val V_BASELINE = 2

    /** The settings and theme values a source sets, over Mermaid's defaults. */
    private class Style(model: RadarModel) {
        val width = model.settings.width ?: WIDTH
        val height = model.settings.height ?: HEIGHT
        val marginTop = model.settings.marginTop ?: MARGIN
        val marginRight = model.settings.marginRight ?: MARGIN
        val marginBottom = model.settings.marginBottom ?: MARGIN
        val marginLeft = model.settings.marginLeft ?: MARGIN
        val axisScale = model.settings.axisScaleFactor ?: AXIS_SCALE
        val axisLabel = model.settings.axisLabelFactor ?: AXIS_LABEL
        val tension = model.settings.curveTension ?: TENSION
        var titleSize = TITLE_SIZE
        var axisStroke = AXIS_STROKE
        var axisLabelSize = AXIS_LABEL_SIZE
        var curveOpacity = CURVE_OPACITY_DEFAULT
        var curveStroke = CURVE_STROKE
        var graticuleOpacity = GRATICULE_OPACITY_DEFAULT
        var graticuleStroke = GRATICULE_STROKE
        var legendSize = LEGEND_SIZE

        init {
            for (v in model.themeVariables) {
                val d = number(v.value) ?: continue
                when (v.name) {
                    "fontSize" -> if (d > 0.0) titleSize = d
                    "radar.axisStrokeWidth" -> axisStroke = d
                    "radar.axisLabelFontSize" -> if (d > 0.0) axisLabelSize = d
                    "radar.curveOpacity" -> curveOpacity = clamp01(d)
                    "radar.curveStrokeWidth" -> curveStroke = d
                    "radar.graticuleOpacity" -> graticuleOpacity = clamp01(d)
                    "radar.graticuleStrokeWidth" -> graticuleStroke = d
                    "radar.legendFontSize" -> if (d > 0.0) legendSize = d
                }
            }
        }
    }

    private fun clamp01(d: Double): Double = if (d < 0.0) 0.0 else if (d > 1.0) 1.0 else d

    /** A theme value as a number: digits with one `.`, `px` after it or not, at most 1000; else null. */
    private fun number(value: String): Double? {
        val t = MermaidLexing.jsTrim(value)
        val s = if (t.endsWith("px")) t.substring(0, t.length - 2) else t
        if (s.isEmpty()) return null
        var dot = false
        for (c in s) {
            if (c == '.' && !dot) dot = true else if (c !in '0'..'9') return null
        }
        if (s == ".") return null
        val d = JsNumber.parse(s)
        return if (d > 1000.0) null else d
    }

    /** [theme]'s palette for [dark] with the radar tokens added, resolved with [source] overrides, at the opacities [style] sets. */
    private fun palette(theme: Theme, dark: Boolean, source: List<ThemeOverride>, style: Style): Palette {
        val base = if (dark) theme.dark else theme.light
        val resolved = ThemeResolver.resolve(dark, emptyList(), source)
        val entries = ArrayList<PaletteEntry>(base.entries.size + 2 * SLOTS + 8)
        for (e in base.entries) entries.add(PaletteEntry(e.name, resolved.color(e.name) ?: e.color))
        val names = HashSet<String>() // lookup only, never iterated
        for (e in base.entries) names.add(e.name)
        fun add(name: String, c: Rgba) {
            if (names.add(name)) entries.add(PaletteEntry(name, c))
        }
        add(TEXT, resolved.color(TEXT) ?: Rgba(0, 0, 0, 0xff))
        // Dark, Mermaid's #333333 is the background's colour: the axes take the line colour instead.
        add(AXIS, resolved.color(AXIS) ?: if (dark) resolved.color(Tokens.LINE_COLOR) ?: AXIS_DEFAULT else AXIS_DEFAULT)
        add(GRATICULE, resolved.color(GRATICULE) ?: GRATICULE_DEFAULT)
        for (k in 0 until SLOTS) add(curveColor(k), resolved.color(curveColor(k)) ?: Rgba(0, 0, 0, 0xff))
        val carrier = Palette(
            listOf(
                PaletteEntry(CURVE_OPACITY, Rgba(0, 0, 0, alpha(style.curveOpacity))),
                PaletteEntry(GRATICULE_OPACITY, Rgba(0, 0, 0, alpha(style.graticuleOpacity))),
            ),
        )
        for (e in carrier.entries) add(e.name, e.color)
        for (e in derived(resolved, carrier)) add(e.name, e.color)
        return Palette(entries)
    }

    private fun alpha(opacity: Double): Int = floor(opacity * 255.0 + 0.5).toInt()

    /**
     * The tokens a radar scene derives from others, from [resolved], at the opacities [base] carries:
     * each curve's fill and the rings' fill. [ResolvedColors.scenePalette] derives them again when a
     * view resolves host colours onto the scene's palette. None when [base] has no radar opacities.
     */
    fun derived(resolved: ResolvedColors, base: Palette): List<PaletteEntry> {
        val curve = base.color(CURVE_OPACITY) ?: return emptyList()
        val rings = base.color(GRATICULE_OPACITY) ?: return emptyList()
        val out = ArrayList<PaletteEntry>(SLOTS + 1)
        for (k in 0 until SLOTS) {
            val c = resolved.color(curveColor(k)) ?: base.color(curveColor(k)) ?: Rgba(0, 0, 0, 0xff)
            out.add(PaletteEntry(curveFill(k), faded(c, curve.alpha)))
        }
        val g = resolved.color(GRATICULE) ?: base.color(GRATICULE) ?: GRATICULE_DEFAULT
        out.add(PaletteEntry(GRATICULE_FILL, faded(g, rings.alpha)))
        return out
    }

    private fun faded(c: Rgba, alpha: Int): Rgba = Rgba(c.red, c.green, c.blue, (c.alpha * alpha + 127) / 255)

    private fun floor(x: Double): Double = kotlin.math.floor(x)

    private class MeasurerFailed : RuntimeException()

    fun scene(model: RadarModel, measurer: TextMeasurer, theme: Theme, control: Control, viewport: Viewport, policy: LayoutPolicy): SceneResult {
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

    /** The authored canvas's width: the chart and its side margins (700). */
    private fun authoredWidth(model: RadarModel): Double {
        val s = model.settings
        return (s.width ?: WIDTH) + (s.marginLeft ?: MARGIN) + (s.marginRight ?: MARGIN)
    }

    /** Whether adaptive layout fits the chart to [viewport]: bounded, and the authored canvas too wide to read. */
    private fun fitted(model: RadarModel, viewport: Viewport, policy: LayoutPolicy, fontSize: Double): Boolean {
        val budget = viewport.budget(fontSize)
        return policy == LayoutPolicy.ADAPTIVE && budget != Double.POSITIVE_INFINITY && authoredWidth(model) > budget &&
            viewport.widthClass.floor < authoredWidth(model)
    }

    /** One text placed relative to the centre: anchored at ([x], [y]) by its horizontal and vertical position. */
    private class Label(val text: String, val size: Double, val x: Double, val y: Double, val h: Int, val v: Int) {
        var m: TextMeasurement? = null
        var req: TextRequest? = null

        fun left(): Double {
            val w = m?.width ?: 0.0
            return when (h) {
                H_LEFT -> x
                H_CENTER -> x - w / 2.0
                else -> x - w
            }
        }

        fun top(): Double {
            val hh = m?.height ?: 0.0
            return when (v) {
                V_TOP -> y
                V_MIDDLE -> y - hh / 2.0
                else -> {
                    // `dominant-baseline: auto`: the first line's baseline at y, its descenders below.
                    val lines = m?.lines
                    if (lines.isNullOrEmpty()) y - hh else y - lines[0].baseline
                }
            }
        }
    }

    /** The extent of what is drawn, about the centre. */
    private class Extent {
        var x0 = Double.POSITIVE_INFINITY
        var y0 = Double.POSITIVE_INFINITY
        var x1 = Double.NEGATIVE_INFINITY
        var y1 = Double.NEGATIVE_INFINITY

        fun add(x: Double, y: Double) {
            if (x.isNaN() || y.isNaN() || x.isInfinite() || y.isInfinite()) return
            if (x < x0) x0 = x
            if (y < y0) y0 = y
            if (x > x1) x1 = x
            if (y > y1) y1 = y
        }

        fun box(x: Double, y: Double, w: Double, h: Double) {
            add(x, y)
            add(x + w, y + h)
        }
    }

    private fun build(
        model: RadarModel,
        measurer: TextMeasurer,
        fallback: Boolean,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
    ): Scene? {
        var work = 0L
        for (c in model.curves) work += c.entries.size.toLong()
        val ringCount = ringCount(model.ticks)
        if (!control.charge(work + model.axes.size.toLong() * (ringCount.toLong() + 2L) + 16)) return null
        val style = Style(model)
        val fontSize = theme.metrics.fontSize
        val n = model.axes.size

        val cosA = DoubleArray(n)
        val sinA = DoubleArray(n)
        directions(cosA, sinA)

        // The texts, measured in one batch: the axis labels, the legend names, the title.
        val requests = ArrayList<TextRequest>(n + model.curves.size + 1)
        for (a in model.axes) requests.add(TextRequest(a.label, style.axisLabelSize))
        for (c in model.curves) requests.add(TextRequest(c.label, style.legendSize))
        val title = model.drawnTitle ?: ""
        requests.add(TextRequest(title, style.titleSize))
        val measured = Planner.measureOnce(measurer, requests) ?: throw MeasurerFailed()

        var adapted = fitted(model, viewport, policy, fontSize)
        var radius = (if (style.width < style.height) style.width else style.height) / 2.0
        val canvasWidth = viewport.widthClass.floor
        if (adapted) {
            val widths = DoubleArray(n)
            for (i in 0 until n) widths[i] = measured[i].width
            val r = fitRadius(model, style, cosA, widths, canvasWidth)
            if (r == null) adapted = false else radius = r
        }

        // relativeRadius's ends: max is the option, else the largest entry of any curve.
        var maxValue = model.max ?: Double.NEGATIVE_INFINITY
        if (model.max == null) {
            for (c in model.curves) {
                var m = Double.NEGATIVE_INFINITY
                for (e in c.entries) m = XyChartParser.jsMax(m, e)
                maxValue = XyChartParser.jsMax(maxValue, m)
            }
        }
        val minValue = model.min

        val extent = Extent()
        val ops = ArrayList<DrawOp>()
        val labels = ArrayList<Label>()

        // The rings.
        val rings = ArrayList<Double>()
        var i = 0
        while (i.toDouble() < model.ticks && i < MAX_RINGS) {
            rings.add((radius * (i + 1).toDouble()) / model.ticks)
            i++
        }

        // The axes and their labels.
        val axisEnds = ArrayList<Point>(n)
        for (k in 0 until n) {
            val x2 = radius * style.axisScale * cosA[k]
            val y2 = radius * style.axisScale * sinA[k]
            axisEnds.add(Point(x2, y2))
            extent.add(x2, y2)
            val h = if (cosA[k] > 0.01) H_LEFT else if (cosA[k] < -0.01) H_RIGHT else H_CENTER
            val v = if (sinA[k] > 0.01) V_TOP else if (sinA[k] < -0.01) V_BASELINE else V_MIDDLE
            val label = Label(
                model.axes[k].label, style.axisLabelSize, radius * style.axisLabel * cosA[k] + LABEL_PAD * cosA[k],
                radius * style.axisLabel * sinA[k] + LABEL_PAD * sinA[k], h, v,
            )
            label.m = measured[k]
            label.req = requests[k]
            labels.add(label)
            extent.box(label.left(), label.top(), measured[k].width, measured[k].height)
        }
        for (r in rings) extent.box(-r, -r, 2.0 * r, 2.0 * r)
        extent.add(0.0, 0.0)

        // The curves' points.
        val curvePoints = ArrayList<List<Point>?>(model.curves.size)
        for (c in model.curves) {
            if (c.entries.size != n || n == 0) {
                curvePoints.add(null)
                continue
            }
            val pts = ArrayList<Point>(n)
            for (k in 0 until n) {
                val clipped = XyChartParser.jsMin(XyChartParser.jsMax(c.entries[k], minValue), maxValue)
                val r = (radius * (clipped - minValue)) / (maxValue - minValue)
                pts.add(Point(r * cosA[k], r * sinA[k]))
            }
            curvePoints.add(pts)
        }
        val curveCommands = ArrayList<List<PathCommand>?>(model.curves.size)
        for (pts in curvePoints) {
            if (pts == null || !finite(pts)) {
                curveCommands.add(null)
                continue
            }
            val cmds = if (model.graticule == RadarGraticule.CIRCLE) roundCurve(pts, style.tension) else polygon(pts)
            for (cmd in cmds) {
                when (cmd) {
                    is PathCommand.MoveTo -> extent.add(cmd.x, cmd.y)
                    is PathCommand.LineTo -> extent.add(cmd.x, cmd.y)
                    is PathCommand.CubicTo -> {
                        extent.add(cmd.x1, cmd.y1)
                        extent.add(cmd.x2, cmd.y2)
                        extent.add(cmd.x, cmd.y)
                    }
                    else -> {}
                }
            }
            curveCommands.add(cmds)
        }

        // The title above, the legend at the top right (as authored) or below (fitted).
        val titleLabel: Label?
        val legendX: Double
        val legendY: Double
        if (!adapted) {
            titleLabel = if (title.isEmpty()) null else Label(title, style.titleSize, 0.0, -style.height / 2.0 - style.marginTop, H_CENTER, V_TOP)
            legendX = ((style.width / 2.0 + style.marginRight) * 3.0) / 4.0
            legendY = (-(style.height / 2.0 + style.marginTop) * 3.0) / 4.0
            // Mermaid's canvas.
            extent.box(-(style.marginLeft + style.width / 2.0), -(style.marginTop + style.height / 2.0), authoredWidth(model), style.height + style.marginTop + style.marginBottom)
        } else {
            val top = extent.y0
            titleLabel = if (title.isEmpty()) null else Label(title, style.titleSize, 0.0, top - FIT_PAD - measured[requests.size - 1].height, H_CENTER, V_TOP)
            legendX = -canvasWidth / 2.0 + FIT_PAD
            legendY = extent.y1 + LEGEND_GAP
            extent.box(-canvasWidth / 2.0, top, canvasWidth, 0.0)
        }
        if (titleLabel != null) {
            titleLabel.m = measured[requests.size - 1]
            titleLabel.req = requests[requests.size - 1]
            extent.box(titleLabel.left(), titleLabel.top(), titleLabel.m!!.width, titleLabel.m!!.height)
        }
        val legendRows = ArrayList<Box>()
        if (model.showLegend) {
            for ((k, _) in model.curves.withIndex()) {
                val y = legendY + k.toDouble() * LEGEND_LINE
                val m = measured[n + k]
                val h = if (m.height > LEGEND_BOX) m.height else LEGEND_BOX
                val row = Box(legendX, y, LEGEND_TEXT_X + m.width, h)
                legendRows.add(row)
                extent.box(row.x, row.y, row.width, row.height)
            }
        }

        // The scene's origin: the extent's top-left, padded where fitted.
        val pad = if (adapted) FIT_PAD else 0.0
        val ox = -extent.x0
        val oy = -extent.y0 + pad
        val sceneWidth = extent.x1 - extent.x0
        val sceneHeight = extent.y1 - extent.y0 + 2.0 * pad

        // Draw: rings, axes, curves, legend, title.
        val ringFill = ColorRef.Token(GRATICULE_FILL)
        val ringStroke = Stroke(ColorRef.Token(GRATICULE), style.graticuleStroke, emptyList())
        for (r in rings) {
            if (model.graticule == RadarGraticule.CIRCLE) {
                ops.add(DrawOp.Ellipse(ox, oy, r, r, ringFill, ringStroke))
            } else if (n > 0) {
                val cmds = ArrayList<PathCommand>(n + 1)
                for (k in 0 until n) {
                    val x = r * cosA[k] + ox
                    val y = r * sinA[k] + oy
                    cmds.add(if (k == 0) PathCommand.MoveTo(x, y) else PathCommand.LineTo(x, y))
                }
                cmds.add(PathCommand.Close)
                ops.add(DrawOp.Path(cmds, ringFill, ringStroke))
            }
        }
        val elements = ArrayList<SceneElement>()
        val axisStroke = Stroke(ColorRef.Token(AXIS), style.axisStroke, emptyList())
        for (k in 0 until n) {
            val a = model.axes[k]
            val label = labels[k]
            val m = label.m!!
            val text = SceneText.placed(label.req!!, m, label.left() + ox, label.top() + oy, m.width, TextAlign.CENTER, ColorRef.Token(TEXT))
            val line = DrawOp.Path(listOf(PathCommand.MoveTo(ox, oy), PathCommand.LineTo(axisEnds[k].x + ox, axisEnds[k].y + oy)), null, axisStroke)
            ops.add(DrawOp.Group(a.elementId, listOf(line, text)))
            val box = Box(label.left() + ox, label.top() + oy, m.width, m.height)
            elements.add(SceneElement(a.elementId, ElementKind.NODE, box, HitShape.RoundedRect(box, 0.0), null, "Axis: " + a.label, k, null, a.range))
        }
        for ((k, c) in model.curves.withIndex()) {
            val cmds = curveCommands[k]
            val color = ColorRef.Token(curveColor(k))
            val fill = ColorRef.Token(curveFill(k))
            if (cmds != null) {
                val moved = ArrayList<PathCommand>(cmds.size)
                for (cmd in cmds) moved.add(shift(cmd, ox, oy))
                ops.add(DrawOp.Group(c.elementId, listOf(DrawOp.Path(moved, fill, Stroke(color, style.curveStroke, emptyList())))))
            }
        }
        for ((k, row) in legendRows.withIndex()) {
            val c = model.curves[k]
            val m = measured[n + k]
            val x = row.x + ox
            val y = row.y + oy
            val box = DrawOp.Rect(x, y, LEGEND_BOX, LEGEND_BOX, 0.0, ColorRef.Token(curveFill(k)), Stroke(ColorRef.Token(curveColor(k)), 1.0, emptyList()))
            val text = SceneText.placed(requests[n + k], m, x + LEGEND_TEXT_X, y, m.width, TextAlign.CENTER, ColorRef.Token(TEXT))
            ops.add(DrawOp.Group(c.elementId, listOf(box, text)))
        }
        if (titleLabel != null) {
            val m = titleLabel.m!!
            ops.add(SceneText.placed(titleLabel.req!!, m, titleLabel.left() + ox, titleLabel.top() + oy, m.width, TextAlign.CENTER, ColorRef.Token(TEXT)))
        }
        for ((k, c) in model.curves.withIndex()) {
            val pts = curvePoints[k]
            val legendBox = if (k < legendRows.size) Box(legendRows[k].x + ox, legendRows[k].y + oy, legendRows[k].width, legendRows[k].height) else null
            var bounds: Box? = null
            var hit: HitShape? = null
            if (pts != null && finite(pts) && curveCommands[k] != null) {
                val moved = ArrayList<Point>(pts.size)
                for (p in pts) moved.add(Point(p.x + ox, p.y + oy))
                bounds = boundsOf(moved)
                hit = if (moved.size >= 3) HitShape.Polygon(moved) else if (moved.size == 2) HitShape.Polyline(moved, style.curveStroke / 2.0) else null
            }
            val b = bounds ?: legendBox ?: Box(ox, oy, 0.0, 0.0)
            val parts = ArrayList<String>()
            for ((e, v) in c.entries.withIndex()) {
                val name = if (e < n && c.entries.size == n) model.axes[e].label + " " else ""
                parts.add(name + JsNumber.string(v))
            }
            elements.add(
                SceneElement(
                    c.elementId, ElementKind.NODE, b, hit ?: HitShape.RoundedRect(b, 0.0), legendBox, c.label + ": " + parts.joinToString(", "),
                    n + k, null, c.range,
                ),
            )
        }

        val source = ArrayList<ThemeOverride>(model.themeVariables.size)
        for (v in model.themeVariables) source.add(ThemeOverride(v.name, v.value, v.range))
        val light = palette(theme, false, source, style)
        val dark = palette(theme, true, source, style)
        val budget = viewport.budget(fontSize)
        val widthClass = if (policy == LayoutPolicy.ADAPTIVE) viewport.widthClass else WidthClass.UNBOUNDED
        val fits = !viewport.widthClass.isBounded || sceneWidth <= budget
        val fitScale = if (viewport.widthClass.isBounded && sceneWidth > viewport.widthClass.floor) viewport.widthClass.floor / sceneWidth else 1.0
        val adaptations = if (!adapted) emptyList() else if (legendRows.isEmpty()) listOf(Adaptations.FIT_CHART) else listOf(Adaptations.FIT_CHART, Adaptations.LEGEND_BELOW)
        val report = AdaptationReport(adaptations, fallback, policy, widthClass, null, null, 0, fits, fontSize * fitScale, 1, 1, AdaptationDecision.NONE)
        return Scene(sceneWidth, sceneHeight, light, dark, ops, elements, report, model.accTitle ?: model.drawnTitle, model.accDescr, source)
    }

    /** The axes' directions into [cosA] and [sinA]: (sin, -cos) of i / n of a turn. */
    private fun directions(cosA: DoubleArray, sinA: DoubleArray) {
        val n = cosA.size
        for (i in 0 until n) {
            val sc = PieTrig.sinCosFraction(i, n)
            cosA[i] = sc[0]
            sinA[i] = -sc[1]
        }
    }

    /**
     * Fitted, the radius as large as the axis labels at the sides ([widths] wide) leave room for in half
     * of [canvasWidth]; null for one under 60, where Mermaid's chart is kept.
     */
    private fun fitRadius(model: RadarModel, style: Style, cosA: DoubleArray, widths: DoubleArray, canvasWidth: Double): Double? {
        val half = canvasWidth / 2.0 - FIT_PAD
        var r = half / (if (style.axisScale > 0.0) style.axisScale else 1.0)
        val outer = ringOuter(model.ticks)
        if (outer > 0.0 && half / outer < r) r = half / outer
        for (i in cosA.indices) {
            val c = if (cosA[i] < 0.0) -cosA[i] else cosA[i]
            if (c <= 0.01 || !(style.axisLabel > 0.0)) continue
            val room = ((half - widths[i]) / c - LABEL_PAD) / style.axisLabel
            if (room < r) r = room
        }
        return if (r < MIN_RADIUS || r.isNaN()) null else r
    }

    /** At most this many rings: `ticks` is at most 32, so only a fraction can ask for one more. */
    private const val MAX_RINGS = 33

    /** How many rings Mermaid's `for (i = 0; i < ticks; i++)` draws. */
    private fun ringCount(ticks: Double): Int {
        var i = 0
        while (i.toDouble() < ticks && i < MAX_RINGS) i++
        return i
    }

    /** The outermost ring as a share of the radius: `ceil(ticks) / ticks`, 0 for none. */
    private fun ringOuter(ticks: Double): Double {
        val count = ringCount(ticks)
        return if (count == 0) 0.0 else count.toDouble() / ticks
    }

    private fun finite(pts: List<Point>): Boolean {
        for (p in pts) if (p.x.isNaN() || p.y.isNaN() || p.x.isInfinite() || p.y.isInfinite()) return false
        return true
    }

    private fun shift(cmd: PathCommand, dx: Double, dy: Double): PathCommand = when (cmd) {
        is PathCommand.MoveTo -> PathCommand.MoveTo(cmd.x + dx, cmd.y + dy)
        is PathCommand.LineTo -> PathCommand.LineTo(cmd.x + dx, cmd.y + dy)
        is PathCommand.CubicTo -> PathCommand.CubicTo(cmd.x1 + dx, cmd.y1 + dy, cmd.x2 + dx, cmd.y2 + dy, cmd.x + dx, cmd.y + dy)
        else -> cmd
    }

    /** closedRoundCurve: from each point to the next, a cubic Bézier with Catmull-Rom control points at [tension]. */
    private fun roundCurve(points: List<Point>, tension: Double): List<PathCommand> {
        val count = points.size
        val out = ArrayList<PathCommand>(count + 2)
        out.add(PathCommand.MoveTo(points[0].x, points[0].y))
        for (i in 0 until count) {
            val p0 = points[(i - 1 + count) % count]
            val p1 = points[i]
            val p2 = points[(i + 1) % count]
            val p3 = points[(i + 2) % count]
            out.add(
                PathCommand.CubicTo(
                    p1.x + (p2.x - p0.x) * tension, p1.y + (p2.y - p0.y) * tension, p2.x - (p3.x - p1.x) * tension,
                    p2.y - (p3.y - p1.y) * tension, p2.x, p2.y,
                ),
            )
        }
        out.add(PathCommand.Close)
        return out
    }

    private fun polygon(points: List<Point>): List<PathCommand> {
        val out = ArrayList<PathCommand>(points.size + 1)
        for ((k, p) in points.withIndex()) out.add(if (k == 0) PathCommand.MoveTo(p.x, p.y) else PathCommand.LineTo(p.x, p.y))
        out.add(PathCommand.Close)
        return out
    }

    private fun boundsOf(pts: List<Point>): Box {
        var x0 = pts[0].x
        var y0 = pts[0].y
        var x1 = x0
        var y1 = y0
        for (p in pts) {
            if (p.x < x0) x0 = p.x
            if (p.y < y0) y0 = p.y
            if (p.x > x1) x1 = p.x
            if (p.y > y1) y1 = p.y
        }
        return Box(x0, y0, x1 - x0, y1 - y0)
    }

    /**
     * [EstimatedSize.of] for [model], with each text's width guessed at 0.6 em a character and its height
     * 1.25 em: Mermaid's 700-point square, wider where axis labels or the legend reach past its sides;
     * fitted to a narrow width, the width class's floor by the fitted scene's height (rings, axes and
     * labels about the centre at [fitRadius]'s radius, the title above, the legend below), or the
     * authored chart where that radius would be under 60.
     */
    fun estimate(model: RadarModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize {
        if (model.isEmpty) return EstimatedSize.ZERO
        val style = Style(model)
        val n = model.axes.size
        val cosA = DoubleArray(n)
        val sinA = DoubleArray(n)
        directions(cosA, sinA)
        val widths = DoubleArray(n)
        for (i in 0 until n) widths[i] = guessWidth(model.axes[i].label, style.axisLabelSize)
        val r = if (fitted(model, viewport, policy, 14.0)) fitRadius(model, style, cosA, widths, viewport.widthClass.floor) else null
        if (r == null) {
            // Mermaid's canvas, widened for the labels and the legend rows past its sides.
            val radius = (if (style.width < style.height) style.width else style.height) / 2.0
            var x0 = -(style.marginLeft + style.width / 2.0)
            var x1 = style.width / 2.0 + style.marginRight
            for (k in 0 until n) {
                val x = radius * style.axisLabel * cosA[k] + LABEL_PAD * cosA[k]
                val left = if (cosA[k] > 0.01) x else if (cosA[k] < -0.01) x - widths[k] else x - widths[k] / 2.0
                if (left < x0) x0 = left
                if (left + widths[k] > x1) x1 = left + widths[k]
            }
            if (model.showLegend) {
                val legendX = ((style.width / 2.0 + style.marginRight) * 3.0) / 4.0
                for (c in model.curves) {
                    val right = legendX + LEGEND_TEXT_X + guessWidth(c.label, style.legendSize)
                    if (right > x1) x1 = right
                }
            }
            return EstimatedSize(x1 - x0, style.height + style.marginTop + style.marginBottom)
        }
        var top = 0.0
        var bottom = 0.0
        val outer = r * ringOuter(model.ticks)
        if (-outer < top) top = -outer
        if (outer > bottom) bottom = outer
        val labelHeight = style.axisLabelSize * 1.25
        for (k in 0 until n) {
            val end = r * style.axisScale * sinA[k]
            if (end < top) top = end
            if (end > bottom) bottom = end
            val y = r * style.axisLabel * sinA[k] + LABEL_PAD * sinA[k]
            // Hanging below, standing on its baseline (0.8 em down) above, centred at the sides.
            val t = if (sinA[k] > 0.01) y else if (sinA[k] < -0.01) y - style.axisLabelSize * 0.8 else y - labelHeight / 2.0
            if (t < top) top = t
            if (t + labelHeight > bottom) bottom = t + labelHeight
        }
        // As wide as the canvas, or the title or a legend row where wider.
        var width = viewport.widthClass.floor
        if (model.showLegend && model.curves.isNotEmpty()) {
            val row = if (style.legendSize * 1.25 > LEGEND_BOX) style.legendSize * 1.25 else LEGEND_BOX
            bottom += LEGEND_GAP + (model.curves.size - 1).toDouble() * LEGEND_LINE + row
            for (c in model.curves) {
                val w = FIT_PAD + LEGEND_TEXT_X + guessWidth(c.label, style.legendSize)
                if (w > width) width = w
            }
        }
        val title = model.drawnTitle ?: ""
        if (title.isNotEmpty()) {
            top -= FIT_PAD + style.titleSize * 1.25
            if (guessWidth(title, style.titleSize) > width) width = guessWidth(title, style.titleSize)
        }
        return EstimatedSize(width, bottom - top + 2.0 * FIT_PAD)
    }

    /** A guess at a text's width without measuring: 0.6 em a character. */
    private fun guessWidth(text: String, size: Double): Double = text.length.toDouble() * size * 0.6
}
