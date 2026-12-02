package com.makeramen.merfolk.core

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

// The XY chart's layout and scene: internal. Port changes line by line to XyChartScene.swift.
// Arithmetic only (tools/check-float-ops.sh).
//
// The geometry is Mermaid 12.2.0's chart builder (diagrams/xychart/chartBuilder/: orchestrator.ts,
// components/chartTitle.ts, legend.ts, axis/baseAxis.ts, bandAxis.ts, linearAxis.ts, plot/barPlot.ts,
// linePlot.ts) and its renderer's bar values (xychartRenderer.ts), MIT, Copyright (c) 2014 - 2022 Knut
// Sveidqvist; see THIRD_PARTY_NOTICES.md. With the default `xyChart` settings: a 700 × 500 chart, the
// plot given half of each first, then the title band (20 + 2 × 10), the x-axis (labels 14 + 2 × 5,
// ticks 5, line 2, title 16 + 2 × 5) and the y-axis take their room in that order, each part only
// where it fits, the legend at the right when it fits, the plot taking what is left; d3's ticks,
// linear and band scales (XyChartScale.kt); bars 95% of the smaller of twice the axis's outer padding
// and the tick distance, standing on the plot's bottom (or running from its left edge); lines through
// the points; a line's point labels 12 points, 10 above each point. A horizontal chart puts the
// x-axis at the left and the y-axis at the top. Text sizes are the host measurer's.
//
// Where merfolk draws differently: a bar with no value (a band axis with more categories than the
// series has values) or a height that is not above 0 is not drawn, as SVG drops a NaN or negative
// height; a line stops at its first missing value, as a browser stops drawing a path at its first NaN.
//
// Adaptive, for a bounded width the 700-point chart does not fit at readable size: the chart is laid
// out by the same arithmetic at the width class's floor, its text sizes kept, and when the x-axis
// labels at the bottom would run into each other they are turned −90° (Mermaid's own
// `xAxis.labelRotation`), the axis growing to hold them (Adaptations.FIT_CHART). When labels still
// meet (the values along the top of a horizontal chart, or turned labels taller than their step), the
// chart is laid out at the narrowest whole width up to the authored one at which they stand apart,
// found by halving, for the view to scale down; when only the authored width does, it is as authored.

internal object XyChartScene {
    /** The redux themes' plot colours (`xyChart.plotColorPalette`). */
    const val DEFAULT_PALETTE = "#FFF4DD,#FFD8B1,#FFA07A,#ECEFF1,#D6DBDF,#C3E0A8,#FFB6A4,#FFD74D,#738FA7,#FFFFF0"

    const val TITLE = "xyChart.titleColor"
    const val LEGEND_TEXT = "xyChart.legendTextColor"
    const val BACKGROUND = "xyChart.backgroundColor"

    /** Mermaid's redux themes leave `dataLabelColor` to theme-default's: its `primaryTextColor`, the inverse of `#ECECFF`. */
    const val DATA_LABEL = "xyChart.dataLabelColor"
    private val DATA_LABEL_DEFAULT = Rgba(0x13, 0x13, 0x00, 0xff)

    fun axisToken(x: Boolean, part: String): String = "xyChart." + (if (x) "xAxis" else "yAxis") + part + "Color"

    private val TOKENS = arrayOf(
        TITLE, LEGEND_TEXT, axisToken(true, "Title"), axisToken(true, "Label"), axisToken(true, "Tick"), axisToken(true, "Line"),
        axisToken(false, "Title"), axisToken(false, "Label"), axisToken(false, "Tick"), axisToken(false, "Line"), BACKGROUND,
    )

    private const val LEFT = 0
    private const val BOTTOM = 1
    private const val TOP = 2

    private const val H_LEFT = 0
    private const val H_CENTER = 1
    private const val H_RIGHT = 2
    private const val V_TOP = 0
    private const val V_MIDDLE = 1
    /** `dominant-baseline: auto`: the first line's baseline at y. */
    private const val V_BASELINE = 2

    private const val BAR_WIDTH_TO_TICK_WIDTH_RATIO = 0.7
    private const val MAX_OUTER_PADDING_PERCENT_FOR_WRT_LABEL = 0.2
    private const val BAR_PADDING_PERCENT = 0.05
    private const val LINE_WIDTH = 2.0
    private const val POINT_LABEL_SIZE = 12.0
    private const val POINT_LABEL_OFFSET = 10.0

    /** Fitted, the gap the turned-label test wants between two x-axis labels. */
    private const val LABEL_GAP = 4.0

    /** [theme]'s palette for [dark] with the XY chart tokens added, resolved with [source] overrides. */
    fun palette(theme: Theme, dark: Boolean, source: List<ThemeOverride>, control: Control): Palette {
        val base = if (dark) theme.dark else theme.light
        val resolved = ThemeResolver.forScene(dark, source, control)
        val entries = ArrayList<PaletteEntry>(base.entries.size + TOKENS.size + 1)
        for (e in base.entries) entries.add(PaletteEntry(e.name, resolved.color(e.name) ?: e.color))
        for (t in TOKENS) entries.add(PaletteEntry(t, resolved.color(t) ?: Rgba(0, 0, 0, 0xff)))
        entries.add(PaletteEntry(DATA_LABEL, resolved.color(DATA_LABEL) ?: DATA_LABEL_DEFAULT))
        return Palette(entries)
    }

    /** One axis's settings, resolved. */
    private class AxisCfg(s: XyChartAxisSettings) {
        val showLabel = s.showLabel ?: true
        val labelFontSize = s.labelFontSize ?: 14.0
        val labelPadding = s.labelPadding ?: 5.0
        val showTitle = s.showTitle ?: true
        val titleFontSize = s.titleFontSize ?: 16.0
        val titlePadding = s.titlePadding ?: 5.0
        val showTick = s.showTick ?: true
        val tickLength = s.tickLength ?: 5.0
        val tickWidth = s.tickWidth ?: 2.0
        val showAxisLine = s.showAxisLine ?: true
        val axisLineWidth = s.axisLineWidth ?: 2.0
        var labelRotation = s.labelRotation ?: 0.0
    }

    /** The chart's settings, resolved: the source's over Mermaid's defaults. */
    private class Cfg(s: XyChartSettings, model: XyChartModel) {
        var width = s.width ?: 700.0
        val height = s.height ?: 500.0
        val titleFontSize = s.titleFontSize ?: 20.0
        val titlePadding = s.titlePadding ?: 10.0
        val showTitle = s.showTitle ?: true
        val showLegend = s.showLegend ?: true
        val legendFontSize = s.legendFontSize ?: 14.0
        val legendPadding = s.legendPadding ?: 10.0
        val showDataLabel = s.showDataLabel ?: false
        val showDataLabelOutsideBar = s.showDataLabelOutsideBar ?: false
        val horizontal = model.drawnOrientation == XyChartOrientation.HORIZONTAL
        val plotReservedSpacePercent = s.plotReservedSpacePercent ?: 50.0
        val xAxis = AxisCfg(s.xAxis)
        val yAxis = AxisCfg(s.yAxis)
    }

    private class MeasurerFailed : RuntimeException()

    /** Measured texts by size and text, filled in batches. */
    private class Texts(private val measurer: TextMeasurer) {
        private val index = HashMap<String, Int>() // lookup only, never iterated
        val requests = ArrayList<TextRequest>()
        private val measured = ArrayList<TextMeasurement>()
        var rounds = 0

        private fun key(text: String, size: Double): String = JsNumber.string(size) + "\u0000" + text

        fun want(text: String, size: Double) {
            val k = key(text, size)
            if (index.containsKey(k)) return
            index[k] = requests.size
            requests.add(TextRequest(text, size))
        }

        /** Measures what was asked for since the last time. */
        fun measure() {
            if (measured.size == requests.size) return
            val batch = requests.subList(measured.size, requests.size)
            val result = Planner.measureOnce(measurer, ArrayList(batch))
            if (result == null || result.size != batch.size) throw MeasurerFailed()
            measured.addAll(result)
            rounds++
        }

        // A text never asked for reads the first one, as both languages always have; one asked for and
        // not measured yet (none is, today) reads as nothing.
        fun request(text: String, size: Double): TextRequest {
            val i = index[key(text, size)] ?: 0
            return if (i < requests.size) requests[i] else TextRequest(text, size)
        }

        fun get(text: String, size: Double): TextMeasurement {
            val i = index[key(text, size)] ?: 0
            return if (i < measured.size) measured[i] else TextMeasurement(0.0, 0.0, emptyList(), false)
        }

        /** Mermaid's getMaxDimension: the widest and the tallest of [texts] at [size]. */
        fun max(texts: List<String>, size: Double): DoubleArray {
            var w = 0.0
            var h = 0.0
            for (t in texts) {
                val m = get(t, size)
                if (m.width > w) w = m.width
                if (m.height > h) h = m.height
            }
            return doubleArrayOf(w, h)
        }
    }

    /** An axis: baseAxis.ts with bandAxis.ts or linearAxis.ts. */
    private class Axis(
        val cfg: AxisCfg,
        val title: String,
        val band: Boolean,
        val categories: List<String>,
        private val domainMin: Double,
        private val domainMax: Double,
        private val texts: Texts,
    ) {
        var x = 0.0
        var y = 0.0
        var w = 0.0
        var h = 0.0
        var position = LEFT
        var r0 = 0.0
        var r1 = 10.0
        var showTitle = false
        var showLabel = false
        var showTick = false
        var showAxisLine = false
        var outerPadding = 0.0
        var titleTextHeight = 0.0

        /** The label turn in degrees: the setting when within ±90, else none. */
        val rotation: Double = if (cfg.labelRotation >= -90.0 && cfg.labelRotation <= 90.0) cfg.labelRotation else 0.0

        private var bandMap: HashMap<String, Double> = HashMap()

        /** Where each category is, by its index ([scaleDatum], [tickPosition]). */
        private var bandAt = DoubleArray(0)
        private var d0 = domainMin
        private var d1 = domainMax
        private var tickCache: List<Double>? = null
        private var tickCacheFrom = 0.0

        fun start(): Double = r0 + outerPadding

        fun end(): Double = r1 - outerPadding

        fun setRange(a: Double, b: Double) {
            r0 = a
            r1 = b
            if (position == LEFT) h = b - a else w = b - a
            recalculateScale()
        }

        fun placeAt(p: Int) {
            position = p
            setRange(r0, r1)
        }

        fun recalculateScale() {
            if (band) {
                bandMap = XyChartScale.band(categories, start(), end())
                bandAt = DoubleArray(categories.size) { bandMap[categories[it]] ?: start() }
            } else if (position == LEFT) {
                // The y-axis at the left runs up: d3's domain reversed.
                d0 = domainMax
                d1 = domainMin
            } else {
                d0 = domainMin
                d1 = domainMax
            }
        }

        /** A linear axis's tick values, in the scale's domain order. */
        fun tickNumbers(): List<Double> {
            val cached = tickCache
            if (cached != null && tickCacheFrom.toBits() == d0.toBits()) return cached
            val t = XyChartScale.ticks(d0, d1, 10.0)
            tickCache = t
            tickCacheFrom = d0
            return t
        }

        /** The tick labels: the categories, or the tick values as JavaScript writes them. */
        fun tickLabels(): List<String> {
            if (band) return categories
            val out = ArrayList<String>()
            for (v in tickNumbers()) out.add(JsNumber.string(v))
            return out
        }

        fun tickCount(): Int = if (band) categories.size else tickNumbers().size

        /** Where tick [k] is along the axis. */
        fun tickPosition(k: Int): Double =
            if (band) (if (k < bandAt.size) bandAt[k] else scaleCategory(categories[k])) else scaleNumber(tickNumbers()[k]) ?: Double.NaN

        fun scaleCategory(value: String): Double = bandMap[value] ?: start()

        fun scaleNumber(value: Double): Double? = XyChartScale.linear(d0, d1, start(), end(), value)

        /** getScaleValue of a datum's x: a band axis's category, a linear axis's number written as text. */
        fun scaleX(value: String): Double? = if (band) scaleCategory(value) else scaleNumber(JsNumber.parse(value))

        /**
         * [scaleX] of a plot's datum [c], whose x is [value]: on a band axis the parser gives datum [c]
         * the [c]th category's text, so it is found by the index, not looked up by a text that may be as
         * long as the source on every plot's datum.
         */
        fun scaleDatum(c: Int, value: String): Double? = if (band && c < bandAt.size && value == categories[c]) bandAt[c] else scaleX(value)

        fun tickDistance(): Double = abs(start() - end()) / tickCount().toDouble()

        fun labelDimension(): DoubleArray = texts.max(tickLabels(), cfg.labelFontSize)

        /**
         * Fitted, whether two neighbouring tick labels come within [gap] of each other along the axis:
         * each label takes its width about its tick, or its height when [turned].
         */
        fun crowded(turned: Boolean, gap: Double): Boolean {
            val labels = tickLabels()
            for (k in 1 until labels.size) {
                val a = texts.get(labels[k - 1], cfg.labelFontSize)
                val b = texts.get(labels[k], cfg.labelFontSize)
                val extent = if (turned) (a.height + b.height) / 2.0 else (a.width + b.width) / 2.0
                if (abs(tickPosition(k) - tickPosition(k - 1)) < extent + gap) return true
            }
            return false
        }

        fun recalculateOuterPaddingToDrawBar() {
            // No ticks (a range too large for a double) give an infinite distance, which Mermaid draws as NaN.
            val distance = tickDistance()
            if (!distance.isNaN() && !distance.isInfinite() && BAR_WIDTH_TO_TICK_WIDTH_RATIO * distance > outerPadding * 2.0) {
                outerPadding = floor((BAR_WIDTH_TO_TICK_WIDTH_RATIO * distance) / 2.0)
            }
            recalculateScale()
        }

        private fun sinRotation(): Double = Trig.sinTurn(rotation / 360.0)

        private fun cosRotation(): Double = Trig.cosTurn(rotation / 360.0)

        private fun spaceHorizontally(availableWidth: Double, availableHeightIn: Double) {
            var availableHeight = availableHeightIn
            if (cfg.showAxisLine && availableHeight > cfg.axisLineWidth) {
                availableHeight -= cfg.axisLineWidth
                showAxisLine = true
            }
            if (cfg.showLabel) {
                val space = labelDimension()
                val maxPadding = MAX_OUTER_PADDING_PERCENT_FOR_WRT_LABEL * availableWidth
                outerPadding = if (space[0] / 2.0 < maxPadding) space[0] / 2.0 else maxPadding
                var heightRequired = space[1]
                if (position == BOTTOM && rotation != 0.0) {
                    val turned = abs(sinRotation() * space[0]) + abs(cosRotation() * space[1])
                    if (turned > heightRequired) heightRequired = turned
                }
                heightRequired += cfg.labelPadding * 2.0
                if (heightRequired <= availableHeight) {
                    availableHeight -= heightRequired
                    showLabel = true
                }
            }
            if (cfg.showTick && availableHeight >= cfg.tickLength) {
                showTick = true
                availableHeight -= cfg.tickLength
            }
            if (cfg.showTitle && title.isNotEmpty()) {
                val space = texts.max(listOf(title), cfg.titleFontSize)
                val heightRequired = space[1] + cfg.titlePadding * 2.0
                titleTextHeight = space[1]
                if (heightRequired <= availableHeight) {
                    availableHeight -= heightRequired
                    showTitle = true
                }
            }
            w = availableWidth
            h = availableHeightIn - availableHeight
        }

        private fun spaceVertically(availableWidthIn: Double, availableHeight: Double) {
            var availableWidth = availableWidthIn
            if (cfg.showAxisLine && availableWidth > cfg.axisLineWidth) {
                availableWidth -= cfg.axisLineWidth
                showAxisLine = true
            }
            if (cfg.showLabel) {
                val space = labelDimension()
                val maxPadding = MAX_OUTER_PADDING_PERCENT_FOR_WRT_LABEL * availableHeight
                outerPadding = if (space[1] / 2.0 < maxPadding) space[1] / 2.0 else maxPadding
                val widthRequired = space[0] + cfg.labelPadding * 2.0
                if (widthRequired <= availableWidth) {
                    availableWidth -= widthRequired
                    showLabel = true
                }
            }
            if (cfg.showTick && availableWidth >= cfg.tickLength) {
                showTick = true
                availableWidth -= cfg.tickLength
            }
            if (cfg.showTitle && title.isNotEmpty()) {
                val space = texts.max(listOf(title), cfg.titleFontSize)
                val widthRequired = space[1] + cfg.titlePadding * 2.0
                titleTextHeight = space[1]
                if (widthRequired <= availableWidth) {
                    availableWidth -= widthRequired
                    showTitle = true
                }
            }
            w = availableWidthIn - availableWidth
            h = availableHeight
        }

        /** calculateSpace: the room the axis takes of the room given, as (width, height). */
        fun calculateSpace(availableWidth: Double, availableHeight: Double): DoubleArray {
            if (position == LEFT) spaceVertically(availableWidth, availableHeight) else spaceHorizontally(availableWidth, availableHeight)
            recalculateScale()
            return doubleArrayOf(w, h)
        }

        /** calculateOffsetByRotation: half the label box's [height] or width, by the turn's sine. */
        fun offsetByRotation(height: Boolean): Double {
            if (rotation == 0.0) return 0.0
            val d = labelDimension()
            return (sinRotation() * (if (height) d[1] else d[0])) / 2.0
        }
    }

    /** One text to draw, as Mermaid's TextElem: anchored at ([x], [y]) by its horizontal and vertical position, turned about it. */
    private class TextItem(
        val text: String,
        val size: Double,
        val x: Double,
        val y: Double,
        val h: Int,
        val v: Int,
        val color: ColorRef,
        val rotation: Double,
    )

    /** One laid-out chart: the components' positions and what each draws. */
    private class Layout(
        val cfg: Cfg,
        val xAxis: Axis,
        val yAxis: Axis,
        val titleShown: Boolean,
        val titleX: Double,
        val titleW: Double,
        val titleH: Double,
        val plotX: Double,
        val plotY: Double,
        val plotH: Double,
        val legend: List<Int>,
        val legendX: Double,
        val legendY: Double,
    )

    fun scene(model: XyChartModel, measurer: TextMeasurer, theme: Theme, control: Control, viewport: Viewport, policy: LayoutPolicy): SceneResult {
        var scene: Scene?
        try {
            scene = build(model, measurer, false, theme, control, viewport, policy)
        } catch (e: MeasurerFailed) {
            scene = try {
                build(model, TestTextMeasurer(), true, theme, control, viewport, policy)
            } catch (e: MeasurerFailed) {
                return SceneResult(null, listOf(Merfolk.tooLargeToLayOutDiagnostic()))
            }
        }
        if (control.stopReason != null || scene == null) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        return SceneResult(scene, emptyList())
    }

    /** The chart's width: the setting (700), or the width class's floor when adaptive and that does not fit. */
    private fun width(viewport: Viewport, policy: LayoutPolicy, fontSize: Double, authored: Double): Double {
        val budget = viewport.budget(fontSize)
        if (policy == LayoutPolicy.ADAPTIVE && budget != Double.POSITIVE_INFINITY && authored > budget) {
            val floor = viewport.widthClass.floor
            return if (floor < authored) floor else authored
        }
        return authored
    }

    private fun build(
        model: XyChartModel,
        measurer: TextMeasurer,
        fallback: Boolean,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
    ): Scene? {
        var points = 0L
        for (p in model.plots) points += p.data.size.toLong()
        if (!control.charge(points + model.xAxis.categories.size.toLong() + 16)) return null
        val fontSize = theme.metrics.fontSize
        val texts = Texts(measurer)
        val cfg = Cfg(model.settings, model)
        val authored = cfg.width
        cfg.width = width(viewport, policy, fontSize, authored)
        val fitted = cfg.width != authored
        val title = model.drawnTitle ?: ""
        wantTexts(model, cfg, title, texts)
        texts.measure()
        var layout = layout(model, cfg, title, texts)
        var layouts = 1
        var turned = false
        if (fitted && !cfg.horizontal && layout.xAxis.showLabel && layout.xAxis.rotation == 0.0 && model.settings.xAxis.labelRotation == null) {
            // The labels at the bottom run into each other: turn them as Mermaid's labelRotation does.
            val d = layout.xAxis.labelDimension()
            if (d[0] + LABEL_GAP > layout.xAxis.tickDistance()) {
                cfg.xAxis.labelRotation = -90.0
                layout = layout(model, cfg, title, texts)
                layouts++
                turned = true
            }
        }
        if (fitted && crowded(layout, turned)) {
            // Still too close (the values along the top of a horizontal chart, or turned labels thicker
            // than their step): the narrowest whole width up to the authored one at which they part,
            // found by halving; when only the authored width does, the chart as authored.
            var lo = cfg.width
            var hi = authored
            while (hi - lo > 1.0) {
                if (!control.charge(points + model.xAxis.categories.size.toLong() + 16)) return null
                val mid = floor((lo + hi) / 2.0)
                if (!(mid > lo && mid < hi)) break
                cfg.width = mid
                layouts++
                if (crowded(layout(model, cfg, title, texts), turned)) lo = mid else hi = mid
            }
            cfg.width = hi
            if (hi == authored) {
                cfg.xAxis.labelRotation = model.settings.xAxis.labelRotation ?: 0.0
                turned = false
            }
            layout = layout(model, cfg, title, texts)
            layouts++
        }
        val adapted = cfg.width != authored
        val elements = ArrayList<SceneElement>()
        val ops = draw(model, theme.sources.variables(model.themeVariables), layout, title, texts, elements, control) ?: return null

        val source = ArrayList<ThemeOverride>(model.themeVariables.size)
        for (v in theme.sources.variables(model.themeVariables)) source.add(ThemeOverride(v.name, v.value, v.range))
        val light = palette(theme, false, source, control)
        val dark = palette(theme, true, source, control)
        val budget = viewport.budget(fontSize)
        val widthClass = if (policy == LayoutPolicy.ADAPTIVE) viewport.widthClass else WidthClass.UNBOUNDED
        val fits = !viewport.widthClass.isBounded || cfg.width <= budget
        val fitScale = if (viewport.widthClass.isBounded && cfg.width > viewport.widthClass.floor) viewport.widthClass.floor / cfg.width else 1.0
        val report = AdaptationReport(
            if (adapted) listOf(Adaptations.FIT_CHART) else emptyList(), fallback, policy, widthClass, null, null, 0, fits,
            fontSize * fitScale, texts.rounds, layouts, AdaptationDecision.NONE,
        )
        return Scene(cfg.width, cfg.height, light, dark, ops, elements, report, model.accTitle ?: model.drawnTitle, model.accDescr, source)
    }

    /**
     * Fitted, whether [l]'s labels run into each other where narrowing the chart brings them closer: the
     * values along the top of a horizontal chart ([LABEL_GAP] apart, as the turn test wants), or the
     * bottom labels once [turned] (their heights side by side).
     */
    private fun crowded(l: Layout, turned: Boolean): Boolean {
        if (l.cfg.horizontal) return l.yAxis.showLabel && l.yAxis.crowded(false, LABEL_GAP)
        return turned && l.xAxis.showLabel && l.xAxis.crowded(true, 0.0)
    }

    private fun xAxisOf(model: XyChartModel, cfg: Cfg, texts: Texts): Axis {
        val a = model.xAxis
        return Axis(cfg.xAxis, a.title, a.kind == XyChartAxisKind.BAND, a.categories, a.min, a.max, texts)
    }

    private fun yAxisOf(model: XyChartModel, cfg: Cfg, texts: Texts): Axis {
        val a = model.yAxis
        return Axis(cfg.yAxis, a.title, false, emptyList(), a.min, a.max, texts)
    }

    /** Every text the layout measures, asked for at once. */
    private fun wantTexts(model: XyChartModel, cfg: Cfg, title: String, texts: Texts) {
        texts.want(title, cfg.titleFontSize)
        for ((axis, ac) in listOf(xAxisOf(model, cfg, texts) to cfg.xAxis, yAxisOf(model, cfg, texts) to cfg.yAxis)) {
            for (label in axis.tickLabels()) texts.want(label, ac.labelFontSize)
            texts.want(axis.title, ac.titleFontSize)
        }
        for (p in model.plots) {
            if (p.title.isNotEmpty()) texts.want(p.title, cfg.legendFontSize)
            val labels = p.pointLabels ?: continue
            for (l in labels) if (l.isNotEmpty()) texts.want(l, POINT_LABEL_SIZE)
        }
    }

    /** The orchestrator: each component's room and place (calculateVerticalSpace or calculateHorizontalSpace). */
    private fun layout(model: XyChartModel, cfg: Cfg, title: String, texts: Texts): Layout {
        val xAxis = xAxisOf(model, cfg, texts)
        val yAxis = yAxisOf(model, cfg, texts)
        var availableWidth = cfg.width
        var availableHeight = cfg.height
        var chartWidth = floor((availableWidth * cfg.plotReservedSpacePercent) / 100.0)
        var chartHeight = floor((availableHeight * cfg.plotReservedSpacePercent) / 100.0)
        availableWidth -= chartWidth
        availableHeight -= chartHeight

        // ChartTitle.calculateSpace.
        val titleDim = texts.max(listOf(title), cfg.titleFontSize)
        val titleHeightRequired = titleDim[1] + 2.0 * cfg.titlePadding
        val titleShown = titleHeightRequired <= availableHeight && cfg.showTitle && title.isNotEmpty()
        val titleH = if (titleShown) titleHeightRequired else 0.0
        val titleWidth = if (titleShown) titleDim[0] else 0.0

        // ChartLegend.calculateSpace, run after the axes with what they leave.
        val legendFont = cfg.legendFontSize
        val markerSize = legendFont * 0.75
        val markerSpacing = legendFont * 0.35
        val itemSpacing = legendFont * 0.5
        fun legend(width: Double, height: Double): Triple<List<Int>, Double, Double> {
            val visible = ArrayList<Int>()
            if (cfg.showLegend) for ((k, p) in model.plots.withIndex()) if (p.title.isNotEmpty()) visible.add(k)
            if (visible.isEmpty()) return Triple(emptyList(), 0.0, 0.0)
            val names = ArrayList<String>()
            for (k in visible) names.add(model.plots[k].title)
            val textDim = texts.max(names, legendFont)
            val widthRequired = cfg.legendPadding * 2.0 + markerSize + markerSpacing + textDim[0]
            val heightRequired = cfg.legendPadding * 2.0 + visible.size.toDouble() * legendFont + (visible.size - 1).toDouble() * itemSpacing
            if (widthRequired <= width && heightRequired <= height) return Triple(visible, widthRequired, heightRequired)
            return Triple(emptyList(), 0.0, 0.0)
        }

        val plotX: Double
        val plotY: Double
        val legend: Triple<List<Int>, Double, Double>
        if (!cfg.horizontal) {
            plotY = titleH
            availableHeight -= titleH
            xAxis.placeAt(BOTTOM)
            var space = xAxis.calculateSpace(availableWidth, availableHeight)
            availableHeight -= space[1]
            yAxis.placeAt(LEFT)
            space = yAxis.calculateSpace(availableWidth, availableHeight)
            plotX = space[0]
            availableWidth -= space[0]
            legend = legend(availableWidth, chartHeight)
            availableWidth -= legend.second
            if (availableWidth > 0.0) chartWidth += availableWidth
            if (availableHeight > 0.0) chartHeight += availableHeight
            xAxis.setRange(plotX, plotX + chartWidth)
            xAxis.x = plotX
            xAxis.y = plotY + chartHeight
            yAxis.setRange(plotY, plotY + chartHeight)
            yAxis.x = 0.0
            yAxis.y = plotY
        } else {
            val titleYEnd = titleH
            availableHeight -= titleH
            xAxis.placeAt(LEFT)
            var space = xAxis.calculateSpace(availableWidth, availableHeight)
            availableWidth -= space[0]
            plotX = space[0]
            yAxis.placeAt(TOP)
            space = yAxis.calculateSpace(availableWidth, availableHeight)
            availableHeight -= space[1]
            plotY = titleYEnd + space[1]
            legend = legend(availableWidth, chartHeight)
            availableWidth -= legend.second
            if (availableWidth > 0.0) chartWidth += availableWidth
            if (availableHeight > 0.0) chartHeight += availableHeight
            yAxis.setRange(plotX, plotX + chartWidth)
            yAxis.x = plotX
            yAxis.y = titleYEnd
            xAxis.setRange(plotY, plotY + chartHeight)
            xAxis.x = 0.0
            xAxis.y = plotY
        }
        var anyBar = false
        for (p in model.plots) if (p.kind == XyChartPlotKind.BAR) anyBar = true
        if (anyBar) xAxis.recalculateOuterPaddingToDrawBar()

        // ChartTitle.alignTo: centred over the plot, kept inside the chart.
        val halfWidth = (if (titleWidth < cfg.width) titleWidth else cfg.width) / 2.0
        var center = (plotX + plotX + chartWidth) / 2.0
        if (center < halfWidth) center = halfWidth
        if (center > cfg.width - halfWidth) center = cfg.width - halfWidth
        val legendY = plotY + (if ((chartHeight - legend.third) / 2.0 > 0.0) (chartHeight - legend.third) / 2.0 else 0.0)
        return Layout(
            cfg, xAxis, yAxis, titleShown, center - halfWidth, halfWidth * 2.0, titleH, plotX, plotY, chartHeight,
            legend.first, plotX + chartWidth, legendY,
        )
    }

    /**
     * The draw ops, in Mermaid's order (title, plots, legend, x-axis, y-axis), and the element table into
     * [elements]; null once [control] says stop (each bar's and line's spoken label is charged as built).
     */
    private fun draw(
        model: XyChartModel,
        variables: List<ThemeVariable>,
        l: Layout,
        title: String,
        texts: Texts,
        elements: MutableList<SceneElement>,
        control: Control,
    ): List<DrawOp>? {
        val cfg = l.cfg
        val ops = ArrayList<DrawOp>()
        if (variables.any { it.name == BACKGROUND }) {
            ops.add(DrawOp.Path(rectangle(0.0, 0.0, cfg.width, cfg.height), ColorRef.Token(BACKGROUND), null))
        }
        val items = ArrayList<TextItem>()
        if (l.titleShown) {
            items.add(TextItem(title, cfg.titleFontSize, l.titleX + l.titleW / 2.0, l.titleH / 2.0, H_CENTER, V_MIDDLE, ColorRef.Token(TITLE), 0.0))
        }
        flush(items, texts, ops)

        val palette = plotPalette(variables)
        val plotElements = ArrayList<SceneElement>()
        val headerRange = SourceRange(0, 0, 1, 1, 1, 1)
        var order = 2
        // Data labels read the first plot's values for every bar series, as Mermaid's renderer does.
        val labelData = if (model.plots.isEmpty()) emptyList() else model.plots[0].data
        for ((k, plot) in model.plots.withIndex()) {
            val color = ColorRef.Literal(palette[if (k == 0) 0 else k % palette.size])
            if (plot.kind == XyChartPlotKind.BAR) {
                val barWidth = (if (l.xAxis.outerPadding * 2.0 < l.xAxis.tickDistance()) l.xAxis.outerPadding * 2.0 else l.xAxis.tickDistance()) *
                    (1.0 - BAR_PADDING_PERCENT)
                val half = barWidth / 2.0
                val labelled = ArrayList<Box>()
                val labels = ArrayList<String>()
                for ((i, d) in plot.data.withIndex()) {
                    val px = finite(l.xAxis.scaleDatum(i, d.x))
                    val py = finite(if (d.value == null) null else l.yAxis.scaleNumber(d.value))
                    var box: Box? = null
                    if (px != null && py != null) {
                        box = if (cfg.horizontal) {
                            Box(l.plotX, px - half, py - l.plotX, barWidth)
                        } else {
                            Box(px - half, py, barWidth, l.plotY + l.plotH - py)
                        }
                    }
                    val id = plot.elementId + ":" + i
                    val drawn = box != null && box.width > 0.0 && box.height > 0.0
                    if (drawn && box != null) {
                        ops.add(DrawOp.Group(id, listOf(DrawOp.Rect(box.x, box.y, box.width, box.height, 0.0, color, null))))
                        if (cfg.showDataLabel && i < labelData.size) {
                            val v = labelData[i].value
                            if (v != null) {
                                labelled.add(box)
                                labels.add(JsNumber.string(v))
                            }
                        }
                    }
                    // A bar that is not drawn keeps its element, with no extent, where the axis starts.
                    val bounds = if (drawn && box != null) {
                        box
                    } else if (cfg.horizontal) {
                        Box(l.plotX, px ?: l.plotY, 0.0, 0.0)
                    } else {
                        Box(px ?: l.plotX, l.plotY + l.plotH, 0.0, 0.0)
                    }
                    val value = d.value?.let { JsNumber.string(it) } ?: "no value"
                    // Cut as a label is: the plot's title and a category are on every bar's.
                    val spoken = CutText()
                    if (plot.title.isNotEmpty()) spoken.add(plot.title).add(", ")
                    spoken.add(d.x).add(": ").add(value)
                    if (!spoken.charge(control)) return null
                    plotElements.add(SceneElement(id, ElementKind.NODE, bounds, HitShape.RoundedRect(bounds, 0.0), null, spoken.text(), order++, null, plot.range))
                }
                if (labelled.isNotEmpty()) drawDataLabels(labelled, labels, cfg, texts, ops)
            } else {
                val pts = ArrayList<Point>()
                for ((i, d) in plot.data.withIndex()) {
                    val px = finite(l.xAxis.scaleDatum(i, d.x)) ?: break
                    val py = finite(if (d.value == null) null else l.yAxis.scaleNumber(d.value)) ?: break
                    pts.add(if (cfg.horizontal) Point(py, px) else Point(px, py))
                }
                val group = ArrayList<DrawOp>()
                if (pts.isNotEmpty()) {
                    val cmds = ArrayList<PathCommand>(pts.size)
                    for ((j, p) in pts.withIndex()) cmds.add(if (j == 0) PathCommand.MoveTo(p.x, p.y) else PathCommand.LineTo(p.x, p.y))
                    group.add(DrawOp.Path(cmds, null, Stroke(color, LINE_WIDTH, emptyList())))
                }
                val labels = plot.pointLabels
                if (labels != null) {
                    for ((i, p) in pts.withIndex()) {
                        val label = if (i < labels.size) labels[i] else ""
                        if (label.isEmpty()) continue
                        items.add(
                            if (cfg.horizontal) {
                                TextItem(label, POINT_LABEL_SIZE, p.x + POINT_LABEL_OFFSET, p.y, H_LEFT, V_MIDDLE, color, 0.0)
                            } else {
                                TextItem(label, POINT_LABEL_SIZE, p.x, p.y - POINT_LABEL_OFFSET, H_CENTER, V_MIDDLE, color, 0.0)
                            },
                        )
                    }
                    flush(items, texts, group)
                }
                ops.add(DrawOp.Group(plot.elementId, group))
                val bounds = Boxes.boundsOf(pts)
                val hit: HitShape = if (pts.size >= 2) HitShape.Polyline(pts, LINE_WIDTH / 2.0) else HitShape.RoundedRect(bounds, 0.0)
                // Cut as a label is: every line's names every category.
                val spoken = CutText().add(if (plot.title.isEmpty()) "Line" else plot.title).add(": ")
                for ((j, d) in plot.data.withIndex()) {
                    if (spoken.isFull) break
                    if (j > 0) spoken.add(", ")
                    spoken.add(d.x).add(" ").add(d.value?.let { JsNumber.string(it) } ?: "no value")
                }
                if (!spoken.charge(control)) return null
                plotElements.add(SceneElement(plot.elementId, ElementKind.EDGE, bounds, hit, null, spoken.text(), order++, null, plot.range))
            }
        }

        // ChartLegend.getDrawableElements: the bar markers, the line markers, then the names.
        if (l.legend.isNotEmpty()) {
            val font = cfg.legendFontSize
            val markerSize = font * 0.75
            val rowHeight = font + font * 0.5
            val startX = l.legendX + cfg.legendPadding
            val startY = l.legendY + cfg.legendPadding
            val markers = ArrayList<DrawOp>()
            val lines = ArrayList<DrawOp>()
            for ((index, k) in l.legend.withIndex()) {
                val plot = model.plots[k]
                val color = ColorRef.Literal(palette[if (k == 0) 0 else k % palette.size])
                if (plot.kind == XyChartPlotKind.BAR) {
                    markers.add(DrawOp.Path(rectangle(startX, startY + index.toDouble() * rowHeight, markerSize, markerSize), color, null))
                } else {
                    val markerY = startY + index.toDouble() * rowHeight + markerSize / 2.0
                    lines.add(DrawOp.Path(listOf(PathCommand.MoveTo(startX, markerY), PathCommand.LineTo(startX + markerSize, markerY)), null, Stroke(color, LINE_WIDTH, emptyList())))
                }
            }
            ops.addAll(markers)
            ops.addAll(lines)
            for ((index, k) in l.legend.withIndex()) {
                items.add(
                    TextItem(
                        model.plots[k].title, font, startX + markerSize + font * 0.35, startY + index.toDouble() * rowHeight + markerSize / 2.0, H_LEFT, V_MIDDLE,
                        ColorRef.Token(LEGEND_TEXT), 0.0,
                    ),
                )
            }
            flush(items, texts, ops)
        }

        val axisElements = ArrayList<SceneElement>()
        for ((n, axis) in listOf(l.xAxis, l.yAxis).withIndex()) {
            val isX = n == 0
            val group = ArrayList<DrawOp>()
            axisOps(axis, isX, items, group)
            flush(items, texts, group)
            val id = if (isX) "axis:x" else "axis:y"
            ops.add(DrawOp.Group(id, group))
            val bounds = Box(axis.x, axis.y, axis.w, axis.h)
            axisElements.add(SceneElement(id, ElementKind.NODE, bounds, HitShape.RoundedRect(bounds, 0.0), null, axisSpoken(axis, isX), n, null, headerRange))
        }
        elements.addAll(axisElements)
        elements.addAll(plotElements)
        return ops
    }

    /** [v] when it is a finite number, else null: what a browser cannot draw is not drawn. */
    private fun finite(v: Double?): Double? = if (v == null || v.isNaN() || v.isInfinite()) null else v

    /** A filled rectangle as a path, so that it may stand outside an element's group (legend markers, the background). */
    private fun rectangle(x: Double, y: Double, w: Double, h: Double): List<PathCommand> = listOf(
        PathCommand.MoveTo(x, y), PathCommand.LineTo(x + w, y), PathCommand.LineTo(x + w, y + h), PathCommand.LineTo(x, y + h), PathCommand.Close,
    )

    /** "x-axis: Month, jan to may", "y-axis: Revenue, 4000 to 11000". */
    private fun axisSpoken(axis: Axis, isX: Boolean): String {
        val name = if (isX) "x-axis" else "y-axis"
        val labels = axis.tickLabels()
        val span = if (labels.isEmpty()) "" else if (labels.size == 1) labels[0] else {
            val a = labels[0]
            val b = labels[labels.size - 1]
            // A linear axis at the left lists its ticks from the top: read it from the bottom.
            if (!axis.band && axis.position == LEFT) "$b to $a" else "$a to $b"
        }
        val parts = ArrayList<String>()
        if (axis.title.isNotEmpty()) parts.add(axis.title)
        if (span.isNotEmpty()) parts.add(span)
        return if (parts.isEmpty()) name else name + ": " + parts.joinToString(", ")
    }

    /** One axis's line, labels, ticks and title, as baseAxis.ts draws them at its position. */
    private fun axisOps(a: Axis, isX: Boolean, items: MutableList<TextItem>, group: MutableList<DrawOp>) {
        val c = a.cfg
        val lineColor = ColorRef.Token(axisToken(isX, "Line"))
        val labelColor = ColorRef.Token(axisToken(isX, "Label"))
        val tickColor = ColorRef.Token(axisToken(isX, "Tick"))
        val titleColor = ColorRef.Token(axisToken(isX, "Title"))
        val labels = a.tickLabels()
        val lineStroke = Stroke(lineColor, c.axisLineWidth, emptyList())
        val tickStroke = Stroke(tickColor, c.tickWidth, emptyList())
        when (a.position) {
            LEFT -> {
                if (a.showAxisLine) {
                    val x = a.x + a.w - c.axisLineWidth / 2.0
                    group.add(segment(x, a.y, x, a.y + a.h, lineStroke))
                }
                if (a.showLabel) {
                    val x = a.x + a.w - c.labelPadding - (if (a.showTick) c.tickLength else 0.0) - (if (a.showAxisLine) c.axisLineWidth else 0.0)
                    for (k in labels.indices) items.add(TextItem(labels[k], c.labelFontSize, x, a.tickPosition(k), H_RIGHT, V_MIDDLE, labelColor, 0.0))
                }
                if (a.showTick) {
                    val x = a.x + a.w - (if (a.showAxisLine) c.axisLineWidth else 0.0)
                    for (k in labels.indices) {
                        val y = a.tickPosition(k)
                        group.add(segment(x, y, x - c.tickLength, y, tickStroke))
                    }
                }
                if (a.showTitle) {
                    items.add(TextItem(a.title, c.titleFontSize, a.x + c.titlePadding, a.y + a.h / 2.0, H_CENTER, V_TOP, titleColor, -90.0))
                }
            }
            BOTTOM -> {
                if (a.showAxisLine) {
                    val y = a.y + c.axisLineWidth / 2.0
                    group.add(segment(a.x, y, a.x + a.w, y, lineStroke))
                }
                if (a.showLabel) {
                    val y = a.y + c.labelPadding + (if (a.showTick) c.tickLength else 0.0) + (if (a.showAxisLine) c.axisLineWidth else 0.0) +
                        abs(a.offsetByRotation(false))
                    val dx = a.offsetByRotation(true)
                    for (k in labels.indices) items.add(TextItem(labels[k], c.labelFontSize, a.tickPosition(k) + dx, y, H_CENTER, V_TOP, labelColor, a.rotation))
                }
                if (a.showTick) {
                    val y = a.y + (if (a.showAxisLine) c.axisLineWidth else 0.0)
                    for (k in labels.indices) {
                        val x = a.tickPosition(k)
                        group.add(segment(x, y, x, y + c.tickLength, tickStroke))
                    }
                }
                if (a.showTitle) {
                    items.add(
                        TextItem(
                            a.title, c.titleFontSize, a.r0 + (a.r1 - a.r0) / 2.0, a.y + a.h - c.titlePadding - a.titleTextHeight, H_CENTER, V_TOP,
                            titleColor, 0.0,
                        ),
                    )
                }
            }
            else -> {
                if (a.showAxisLine) {
                    val y = a.y + a.h - c.axisLineWidth / 2.0
                    group.add(segment(a.x, y, a.x + a.w, y, lineStroke))
                }
                if (a.showLabel) {
                    val y = a.y + (if (a.showTitle) a.titleTextHeight + c.titlePadding * 2.0 else 0.0) + c.labelPadding
                    for (k in labels.indices) items.add(TextItem(labels[k], c.labelFontSize, a.tickPosition(k), y, H_CENTER, V_TOP, labelColor, 0.0))
                }
                if (a.showTick) {
                    val y = a.y
                    val line = if (a.showAxisLine) c.axisLineWidth else 0.0
                    for (k in labels.indices) {
                        val x = a.tickPosition(k)
                        group.add(segment(x, y + a.h - line, x, y + a.h - c.tickLength - line, tickStroke))
                    }
                }
                if (a.showTitle) {
                    items.add(TextItem(a.title, c.titleFontSize, a.x + a.w / 2.0, a.y + c.titlePadding, H_CENTER, V_TOP, titleColor, 0.0))
                }
            }
        }
    }

    private fun segment(x1: Double, y1: Double, x2: Double, y2: Double, stroke: Stroke): DrawOp =
        DrawOp.Path(listOf(PathCommand.MoveTo(x1, y1), PathCommand.LineTo(x2, y2)), null, stroke)

    /** The text ops of [items] into [out], placed as the renderer anchors them (`text-anchor`, `dominant-baseline`, `rotate`). */
    private fun flush(items: MutableList<TextItem>, texts: Texts, out: MutableList<DrawOp>) {
        if (items.isEmpty()) return
        for (it in items) texts.want(it.text, it.size)
        texts.measure()
        for (it in items) {
            val m = texts.get(it.text, it.size)
            val lx = when (it.h) {
                H_LEFT -> it.x
                H_CENTER -> it.x - m.width / 2.0
                else -> it.x - m.width
            }
            val ty = if (it.v == V_TOP) it.y else if (it.v == V_BASELINE) it.y - firstBaseline(m) else it.y - m.height / 2.0
            val op = SceneText.placed(texts.request(it.text, it.size), m, lx, ty, m.width, TextAlign.CENTER, it.color)
            out.add(if (it.rotation == 0.0) op else DrawOp.Text(op.text, op.size, op.weight, op.color, op.box, op.lines, op.spans, op.direction, TextRotation(it.rotation, it.x, it.y)))
        }
        items.clear()
    }

    /** Where [m]'s first line's baseline is below its top; its height when it has no lines. */
    private fun firstBaseline(m: TextMeasurement): Double = if (m.lines.isEmpty()) m.height else m.lines[0].baseline

    /**
     * The renderer's bar values (`showDataLabel`) for one bar series: each drawn bar's value (the first
     * series', as Mermaid reads it for every bar series) at one size for the series, the largest whole
     * step down from the bar's width over 0.7 em a character (vertical) or 70% of its height
     * (horizontal) at which the value fits, 10 inside the bar's end or 10 past it.
     */
    private fun drawDataLabels(bars: List<Box>, labels: List<String>, cfg: Cfg, texts: Texts, ops: MutableList<DrawOp>) {
        var size = Double.POSITIVE_INFINITY
        for ((i, b) in bars.withIndex()) {
            val len = labels[i].length.toDouble()
            val f = if (cfg.horizontal) {
                stepDown(b.height * 0.7) { s -> s * len * 0.7 <= b.width - 10.0 }
            } else {
                stepDown(b.width / (len * 0.7)) { s ->
                    val textWidth = s * len * 0.7
                    val centerX = b.x + b.width / 2.0
                    centerX - textWidth / 2.0 >= b.x && centerX + textWidth / 2.0 <= b.x + b.width && b.y + 10.0 + s <= b.y + b.height
                }
            }
            if (f < size || f.isNaN()) size = f
        }
        val uniform = floor(size)
        if (!(uniform > 0.0) || uniform.isInfinite()) return
        val items = ArrayList<TextItem>()
        val color = ColorRef.Token(DATA_LABEL)
        for ((i, b) in bars.withIndex()) {
            val label = labels[i]
            items.add(
                if (cfg.horizontal) {
                    if (cfg.showDataLabelOutsideBar) {
                        TextItem(label, uniform, b.x + b.width + 10.0, b.y + b.height / 2.0, H_LEFT, V_MIDDLE, color, 0.0)
                    } else {
                        TextItem(label, uniform, b.x + b.width - 10.0, b.y + b.height / 2.0, H_RIGHT, V_MIDDLE, color, 0.0)
                    }
                } else if (cfg.showDataLabelOutsideBar) {
                    // `dominant-baseline: auto`: the text stands on y, its descenders below.
                    TextItem(label, uniform, b.x + b.width / 2.0, b.y - 10.0, H_CENTER, V_BASELINE, color, 0.0)
                } else {
                    TextItem(label, uniform, b.x + b.width / 2.0, b.y + 10.0, H_CENTER, V_TOP, color, 0.0)
                },
            )
        }
        flush(items, texts, ops)
    }

    /**
     * Mermaid's `while (!fits(f) && f > 0) f -= 1`. The steps that keep f at 1 or more are exact (a
     * double from 1 to 2^53 less a whole number is exact), so they are found by halving rather than
     * one at a time; the last ones are taken one at a time, as Mermaid takes them. From 9e15 up
     * (a chart millions of millions wide, or an infinite size) Mermaid's loop never ends, since
     * f - 1 is f or nearly so; merfolk draws no values there (NaN, which [drawDataLabels] skips).
     */
    private fun stepDown(start: Double, fits: (Double) -> Boolean): Double {
        if (!(start > 0.0) || fits(start)) return start
        if (!(start < 9.0e15)) return Double.NaN
        var f = start
        if (start >= 2.0 && start < 9.0e15) {
            // start - i for i in 1..k is at least 1; find the first that fits, if any does.
            val k = floor(start - 1.0)
            if (fits(start - k)) {
                var lo = 0.0
                var hi = k
                while (hi - lo > 1.0) {
                    val mid = floor((lo + hi) / 2.0)
                    if (fits(start - mid)) hi = mid else lo = mid
                }
                return start - hi
            }
            f = start - k
        }
        while (!fits(f) && f > 0.0) f -= 1.0
        return f
    }

    /** The plot colours: the source's `xyChart.plotColorPalette`, split at commas and trimmed, or the default. */
    private fun plotPalette(variables: List<ThemeVariable>): List<Rgba> {
        var text = DEFAULT_PALETTE
        for (v in variables) if (v.name == "xyChart.plotColorPalette") text = v.value
        val out = ArrayList<Rgba>()
        var from = 0
        for (k in 0..text.length) {
            if (k < text.length && text[k] != ',') continue
            val c = ThemeColor.parseOverride(MermaidLexing.jsTrim(text.substring(from, k)))
            out.add(c?.toRgba() ?: Rgba(0, 0, 0, 0xff))
            from = k + 1
        }
        return out
    }

    /**
     * [EstimatedSize.of] for [model]: the chart's settings (700 × 500); fitted to a narrow width, the
     * width class's floor by the same height, or for a horizontal chart the width its values along the
     * top need ([widened]).
     */
    fun estimate(model: XyChartModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize {
        if (model.isEmpty) return EstimatedSize.ZERO
        val authored = model.settings.width ?: 700.0
        val w = width(viewport, policy, 14.0, authored)
        val height = model.settings.height ?: 500.0
        if (w == authored || model.drawnOrientation != XyChartOrientation.HORIZONTAL) return EstimatedSize(w, height)
        val wide = widened(model)
        return EstimatedSize(if (wide <= w) w else if (wide < authored) wide else authored, height)
    }

    /** A guess at a text's width without measuring: 0.6 em a character. */
    private fun guessWidth(text: String, size: Double): Double = text.length.toDouble() * size * 0.6

    /**
     * The estimate's guess at the width [build] widens a fitted horizontal chart to: the values along the
     * top [LABEL_GAP] apart (each [guessWidth]), beside the left axis's labels, ticks,
     * line and title and the legend, at Mermaid's default sizes where the source sets none.
     */
    private fun widened(model: XyChartModel): Double {
        val s = model.settings
        val ys = s.yAxis
        if (ys.showLabel == false) return 0.0
        val ySize = ys.labelFontSize ?: 14.0
        val ticks = XyChartScale.ticks(model.yAxis.min, model.yAxis.max, 10.0)
        if (ticks.size < 2) return 0.0
        // The widest label (the axis's outer padding takes half of it at each end) and the widest
        // neighbouring pair, which sets the step.
        var widest = 0.0
        var pair = 0.0
        var before = 0.0
        for ((k, t) in ticks.withIndex()) {
            val w = guessWidth(JsNumber.string(t), ySize)
            if (w > widest) widest = w
            if (k > 0 && (before + w) / 2.0 > pair) pair = (before + w) / 2.0
            before = w
        }
        val span = abs(model.yAxis.max - model.yAxis.min)
        val step = abs(ticks[1] - ticks[0])
        if (!(step > 0.0) || !(span > 0.0) || span.isInfinite()) return 0.0
        val plot = (pair + LABEL_GAP) * span / step + widest

        val xs = s.xAxis
        var left = 0.0
        if (xs.showAxisLine != false) left += xs.axisLineWidth ?: 2.0
        if (xs.showLabel != false) {
            val xSize = xs.labelFontSize ?: 14.0
            var labels = 0.0
            if (model.xAxis.kind == XyChartAxisKind.BAND) {
                for (c in model.xAxis.categories) if (guessWidth(c, xSize) > labels) labels = guessWidth(c, xSize)
            } else {
                for (t in XyChartScale.ticks(model.xAxis.min, model.xAxis.max, 10.0)) {
                    val w = guessWidth(JsNumber.string(t), xSize)
                    if (w > labels) labels = w
                }
            }
            left += labels + (xs.labelPadding ?: 5.0) * 2.0
        }
        if (xs.showTick != false) left += xs.tickLength ?: 5.0
        if (xs.showTitle != false && model.xAxis.title.isNotEmpty()) left += (xs.titleFontSize ?: 16.0) * 1.25 + (xs.titlePadding ?: 5.0) * 2.0

        var legend = 0.0
        if (s.showLegend != false) {
            val size = s.legendFontSize ?: 14.0
            var names = -1.0
            for (p in model.plots) if (p.title.isNotEmpty() && guessWidth(p.title, size) > names) names = guessWidth(p.title, size)
            if (names >= 0.0) legend = (s.legendPadding ?: 10.0) * 2.0 + size * 0.75 + size * 0.35 + names
        }
        return ceil(plot + left + legend)
    }
}
