package com.makeramen.merfolk.core

import kotlin.math.ceil
import kotlin.math.floor

// The pie chart scene: Mermaid 12.2.0's pieRenderer.ts (its fixed 450 × 450 chart, radius 185, the
// legend beside, above, below or over the pie, slices from d3's pie and arc generators, the
// percentages at the label arc's centroid, the title 200 above the centre) and pieStyles.ts (slice
// outlines and opacity, the outer circle, the text colours and sizes), drawn with merfolk's ops in the
// redux themes' colours. Internal. Port changes line by line to PieScene.swift. Arithmetic, floor,
// ceil and the sine and cosine below only (tools/check-float-ops.sh).
//
// pieRenderer.ts and pieStyles.ts are (c) 2014 - 2022 Knut Sveidqvist, MIT licence; see
// THIRD_PARTY_NOTICES.md.
//
// Mermaid draws with JavaScript's sine and cosine, which differ between platforms in the last
// bit; merfolk's two cores must agree to the bit. So angles are kept in turns (a slice's share of the
// whole), and [PieTrig] computes the sine and cosine of a turn with + - * / only: the turn is reduced
// to an eighth of a circle exactly (a power-of-two multiply and a floor), and two Taylor polynomials
// with fixed coefficients (1/3!, 1/5!, … 1/17! and 1/2!, … 1/16!, each the quotient of two exact
// integers) are evaluated in Horner form, the same operations in the same order in both languages.
// On an eighth of a circle the first term left out is below 2^-60, so the results are the correctly
// rounded ones to within an ulp or two. SVG draws an arc exactly; merfolk's paths have cubic Béziers,
// so each slice's arc is cut into pieces of at most an eighth of a turn, each the standard cubic whose
// control arms are 4/3 of the tangent of a quarter of the piece's angle, times the radius: at most
// 4.1e-6 of the radius off the circle (under a thousandth of a point at Mermaid's radius).

/** Sine and cosine of a fraction of a turn, in arithmetic only (see the file comment). */
internal object PieTrig {
    private const val HALF_PI = 1.5707963267948966

    private val S1 = -1.0 / 6.0
    private val S2 = 1.0 / 120.0
    private val S3 = -1.0 / 5040.0
    private val S4 = 1.0 / 362880.0
    private val S5 = -1.0 / 39916800.0
    private val S6 = 1.0 / 6227020800.0
    private val S7 = -1.0 / 1307674368000.0
    private val S8 = 1.0 / 355687428096000.0

    private val C1 = -1.0 / 2.0
    private val C2 = 1.0 / 24.0
    private val C3 = -1.0 / 720.0
    private val C4 = 1.0 / 40320.0
    private val C5 = -1.0 / 3628800.0
    private val C6 = 1.0 / 479001600.0
    private val C7 = -1.0 / 87178291200.0
    private val C8 = 1.0 / 20922789888000.0

    /** sin x for |x| ≤ π/4. */
    private fun kernelSin(x: Double): Double {
        val x2 = x * x
        return x + x * x2 * (S1 + x2 * (S2 + x2 * (S3 + x2 * (S4 + x2 * (S5 + x2 * (S6 + x2 * (S7 + x2 * S8)))))))
    }

    /** cos x for |x| ≤ π/4. */
    private fun kernelCos(x: Double): Double {
        val x2 = x * x
        return 1.0 + x2 * (C1 + x2 * (C2 + x2 * (C3 + x2 * (C4 + x2 * (C5 + x2 * (C6 + x2 * (C7 + x2 * C8)))))))
    }

    /** The sine of [t] turns (2π [t] radians), for a finite [t]. */
    fun sinTurn(t: Double): Double = sincos(t, true)

    /** The cosine of [t] turns, for a finite [t]. */
    fun cosTurn(t: Double): Double = sincos(t, false)

    /**
     * The sine (index 0) and cosine (index 1) of [num]/[den] turns, for [num] at least 0 and [den] above
     * 0, as a radar chart's axes need them: the quarter turn counted exactly in whole numbers
     * (`4 num / den`), how far into it as one correctly rounded division (`(4 num mod den) / den`), so a
     * multiple of a quarter turn is exactly 0 or ±1 and equal fractions give equal results.
     */
    fun sinCosFraction(num: Int, den: Int): DoubleArray {
        if (den <= 0 || num < 0) return doubleArrayOf(0.0, 1.0)
        val q4 = 4L * num.toLong()
        val quadrant = ((q4 / den.toLong()) % 4L).toInt()
        val f = (q4 % den.toLong()).toDouble() / den.toDouble()
        return doubleArrayOf(fromQuarter(quadrant, f, true), fromQuarter(quadrant, f, false))
    }

    private fun sincos(t: Double, sine: Boolean): Double {
        // The quarter turn t falls in, and how far into it (both exact: 4t is a power-of-two multiply).
        val u = t * 4.0
        val q = floor(u)
        val f = u - q
        var quadrant = (q - floor(q / 4.0) * 4.0).toInt()
        if (quadrant < 0) quadrant += 4
        return fromQuarter(quadrant, f, sine)
    }

    /** The sine or cosine of [quadrant] quarter turns and [f] of the next. */
    private fun fromQuarter(quadrant: Int, f: Double, sine: Boolean): Double {
        val s: Double
        val c: Double
        if (f <= 0.5) {
            val x = f * HALF_PI
            s = kernelSin(x)
            c = kernelCos(x)
        } else {
            // The sine of a quarter turn less x is the cosine of x: the rest of the quarter is under an eighth.
            val x = (1.0 - f) * HALF_PI
            s = kernelCos(x)
            c = kernelSin(x)
        }
        return when (quadrant) {
            0 -> if (sine) s else c
            1 -> if (sine) c else -s
            2 -> if (sine) -s else -c
            else -> if (sine) -c else s
        }
    }

    /** The tangent of [t] turns, for |[t]| ≤ 1/32 (a quarter of a piece of arc). */
    fun tanTurn(t: Double): Double = sinTurn(t) / cosTurn(t)
}

internal object PieScene {
    // Theme tokens: Mermaid's own names, so host and source overrides of them apply.
    const val TITLE_TEXT = "pieTitleTextColor"
    const val SECTION_TEXT = "pieSectionTextColor"
    const val LEGEND_TEXT = "pieLegendTextColor"
    const val STROKE = "pieStrokeColor"
    const val OUTER_STROKE = "pieOuterStrokeColor"

    /** Slice colour [slot] (0 to 11): `pie1` to `pie12`. */
    fun sliceColor(slot: Int): String = "pie" + (slot + 1)

    /** merfolk's: black with the alpha of `pieOpacity`, which the slice tokens below are drawn with. */
    const val OPACITY = "pieOpacity"

    /** A slice's fill: `pie<k>` at `pieOpacity` (Mermaid's `.pieCircle` opacity). */
    fun sliceFill(slot: Int): String = "pieSliceFill[$slot]"

    /** A slice's outline: `pieStrokeColor` at `pieOpacity`. */
    const val SLICE_STROKE = "pieSliceStroke"

    private val TOKENS = arrayOf(TITLE_TEXT, SECTION_TEXT, LEGEND_TEXT, STROKE, OUTER_STROKE)

    // pieRenderer.ts's constants.
    private const val MARGIN = 40.0
    private const val LEGEND_RECT_SIZE = 18.0
    private const val LEGEND_SPACING = 4.0
    private const val HEIGHT = 450.0
    private const val PIE_WIDTH = 450.0
    private const val RADIUS = 185.0 // min(PIE_WIDTH, HEIGHT) / 2 - MARGIN
    private const val LEGEND_ROW = LEGEND_RECT_SIZE + LEGEND_SPACING
    private const val TITLE_BASELINE = -(HEIGHT - 50.0) / 2.0

    // The redux themes' sizes (themeVariables).
    private const val TITLE_SIZE = 25.0
    private const val SECTION_SIZE = 17.0
    private const val LEGEND_SIZE = 17.0
    private const val STROKE_WIDTH = 2.0
    private const val OUTER_STROKE_WIDTH = 2.0
    private const val OPACITY_DEFAULT = 0.7

    /** d3's epsilon, and its full turn. */
    private const val EPSILON = 1e-12
    private const val TAU = 6.283185307179586

    /** The `highlightSlice` value that highlights the hovered slice instead of a named one. */
    private const val HIGHLIGHT_HOVER = "hover"

    /** The scale of a highlighted slice (Mermaid's `.pieCircle.highlighted { scale: 1.05 }`). */
    private const val HIGHLIGHT_SCALE = 1.05

    /** The text sizes, widths and opacity a source's `themeVariables` set. */
    private class Style(
        val titleSize: Double,
        val sectionSize: Double,
        val legendSize: Double,
        val strokeWidth: Double,
        val outerStrokeWidth: Double,
        val outerRadiusAdd: Double,
        val opacity: Double,
    )

    private fun style(model: PieModel): Style {
        var title = TITLE_SIZE
        var section = SECTION_SIZE
        var legend = LEGEND_SIZE
        var stroke = STROKE_WIDTH
        var outer = OUTER_STROKE_WIDTH
        var outerAdd = OUTER_STROKE_WIDTH
        var opacity = OPACITY_DEFAULT
        for (v in model.themeVariables) {
            when (v.name) {
                "pieTitleTextSize" -> cssLength(v.value)?.let { if (it > 0.0) title = it }
                "pieSectionTextSize" -> cssLength(v.value)?.let { if (it > 0.0) section = it }
                "pieLegendTextSize" -> cssLength(v.value)?.let { if (it > 0.0) legend = it }
                "pieStrokeWidth" -> cssLength(v.value)?.let { stroke = it }
                "pieOuterStrokeWidth" -> {
                    cssLength(v.value)?.let { outer = it }
                    // The radius reads it with parseFontSize, whose parseInt keeps the whole number; merfolk
                    // takes -200 to 200, as it takes the stroke up to 200, so the radius stays a size.
                    parseInt(v.value)?.let { outerAdd = if (it < -200.0) -200.0 else if (it > 200.0) 200.0 else it }
                }
                "pieOpacity" -> cssNumber(v.value)?.let { opacity = if (it < 0.0) 0.0 else if (it > 1.0) 1.0 else it }
            }
        }
        return Style(title, section, legend, stroke, outer, outerAdd, opacity)
    }

    /** A CSS length as the redux themes write them: a number with `px` or none, up to 200; else null. */
    private fun cssLength(value: String): Double? {
        val s = MermaidLexing.jsTrim(value)
        val body = if (s.endsWith("px")) s.substring(0, s.length - 2) else s
        val d = cssNumber(body) ?: return null
        return if (d < 0.0 || d > 200.0) null else d
    }

    /** A plain decimal number (digits, one `.`), or null. */
    private fun cssNumber(value: String): Double? {
        val s = MermaidLexing.jsTrim(value)
        if (s.isEmpty()) return null
        var dot = false
        var digits = 0
        for (c in s) {
            if (c == '.' && !dot) dot = true else if (c in '0'..'9') digits++ else return null
        }
        if (digits == 0) return null
        return s.toDoubleOrNull()
    }

    /** JavaScript's `parseInt(value, 10)` for the leading digits, or null for none (NaN). */
    private fun parseInt(value: String): Double? {
        var i = 0
        while (i < value.length && CharClasses.isJsSpace(value[i])) i++
        var negative = false
        if (i < value.length && (value[i] == '-' || value[i] == '+')) {
            negative = value[i] == '-'
            i++
        }
        var d = 0.0
        var digits = 0
        while (i < value.length && value[i] in '0'..'9' && digits < 300) {
            d = d * 10.0 + (value[i] - '0').toDouble()
            digits++
            i++
        }
        if (digits == 0) return null
        return if (negative) -d else d
    }

    /** [theme]'s palette for [dark] with the pie tokens added, resolved with [source] overrides. */
    fun palette(theme: Theme, dark: Boolean, source: List<ThemeOverride>, opacity: Double): Palette {
        val base = if (dark) theme.dark else theme.light
        val resolved = ThemeResolver.resolve(dark, emptyList(), source)
        val entries = ArrayList<PaletteEntry>(base.entries.size + TOKENS.size + 2 * Tokens.CLUSTER_SLOTS + 3)
        for (e in base.entries) entries.add(PaletteEntry(e.name, resolved.color(e.name) ?: e.color))
        for (k in 0 until Tokens.CLUSTER_SLOTS) entries.add(PaletteEntry(sliceColor(k), resolved.color(sliceColor(k)) ?: Rgba(0, 0, 0, 0xff)))
        for (t in TOKENS) entries.add(PaletteEntry(t, resolved.color(t) ?: Rgba(0, 0, 0, 0xff)))
        val alpha = floor(opacity * 255.0 + 0.5).toInt()
        val carrier = Palette(listOf(PaletteEntry(OPACITY, Rgba(0, 0, 0, alpha))))
        entries.add(PaletteEntry(OPACITY, Rgba(0, 0, 0, alpha)))
        entries.addAll(derived(resolved, carrier))
        return Palette(entries)
    }

    /**
     * The tokens a pie scene derives from others, from [resolved], at the opacity [base] carries in
     * [OPACITY]: each slice's fill and the slices' outline. [ResolvedColors.scenePalette] derives them
     * again when a view resolves host colours onto the scene's palette. None when [base] has no opacity.
     */
    fun derived(resolved: ResolvedColors, base: Palette): List<PaletteEntry> {
        val carrier = base.color(OPACITY) ?: return emptyList()
        val entries = ArrayList<PaletteEntry>(Tokens.CLUSTER_SLOTS + 1)
        for (k in 0 until Tokens.CLUSTER_SLOTS) {
            val c = resolved.color(sliceColor(k)) ?: base.color(sliceColor(k)) ?: Rgba(0, 0, 0, 0xff)
            entries.add(PaletteEntry(sliceFill(k), faded(c, carrier.alpha)))
        }
        val stroke = resolved.color(STROKE) ?: base.color(STROKE) ?: Rgba(0, 0, 0, 0xff)
        entries.add(PaletteEntry(SLICE_STROKE, faded(stroke, carrier.alpha)))
        return entries
    }

    private fun faded(c: Rgba, alpha: Int): Rgba = Rgba(c.red, c.green, c.blue, (c.alpha * alpha + 127) / 255)

    private fun tok(name: String): ColorRef = ColorRef.Token(name)

    /** CSS's white space handling for SVG text: runs of white space as one space, none at either end. */
    fun displayText(s: String): String {
        val out = StringBuilder(s.length)
        var pending = false
        for (c in s) {
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\u000C') {
                pending = out.isNotEmpty()
                continue
            }
            if (pending) out.append(' ')
            pending = false
            out.append(c)
        }
        return out.toString()
    }

    /** JavaScript's `x.toFixed(0)` for a percentage: half rounds up, `NaN` and infinities as String() writes them. */
    fun toFixed0(x: Double): String {
        if (x.isNaN()) return "NaN"
        if (x.isInfinite()) return if (x > 0.0) "Infinity" else "-Infinity"
        if (!(x < 1e21 && x > -1e21)) return JsNumber.string(x)
        val negative = x < 0.0
        val a = if (negative) -x else x
        var whole = floor(a)
        if (a - whole >= 0.5) whole += 1.0
        val digits = JsNumber.string(whole)
        return if (negative && whole != 0.0) "-$digits" else digits
    }

    /** The share of the whole that Mermaid prints for a section: `((value / sum) * 100).toFixed(0)`. */
    private fun percent(value: Double, sum: Double): String = toFixed0(value / sum * 100.0)

    /** One drawn slice: the section it is, and where its arc starts and ends, in turns. */
    private class Arc(val index: Int, val start: Double, val end: Double)

    /** The slices Mermaid draws: sections of at least 1% (of every section's sum), as d3's pie lays them out. */
    private fun arcs(model: PieModel): List<Arc> {
        var sum = 0.0
        for (s in model.sections) sum += s.value
        val kept = ArrayList<Int>()
        for (k in model.sections.indices) {
            if (model.sections[k].value / sum * 100.0 >= 1.0) kept.add(k)
        }
        // d3.pie: the sum of the values it draws (only those above 0), each slice its share, in order.
        var pieSum = 0.0
        for (k in kept) {
            val v = model.sections[k].value
            if (v > 0.0) pieSum += v
        }
        val out = ArrayList<Arc>(kept.size)
        var t = 0.0
        for (k in kept) {
            val v = model.sections[k].value
            val end = if (pieSum > 0.0 && v > 0.0) t + v / pieSum else t
            if (percent(v, sum) != "0") out.add(Arc(k, t, end))
            t = end
        }
        return out
    }

    /** Where everything goes, in Mermaid's coordinates (the chart's group at 225, 225 is the origin). */
    private class Geometry(
        val position: PieLegendPosition,
        val pieX: Double,
        val pieY: Double,
        val legendX: DoubleArray,
        val legendY: DoubleArray,
        /** Mermaid's view box: left, right and height. */
        val viewLeft: Double,
        val viewRight: Double,
        val viewHeight: Double,
    )

    /** pieRenderer.ts's legend placement and view box for [position], with legend widths [legendWidths] and a [titleWidth]. */
    private fun geometry(position: PieLegendPosition, legendWidths: DoubleArray, titleWidth: Double): Geometry {
        val count = legendWidths.size
        // The largest of no widths is -Infinity in Mermaid, which breaks its view box; merfolk takes 0.
        var longest = 0.0
        for (k in 0 until count) if (legendWidths[k] > longest) longest = legendWidths[k]
        var height = HEIGHT
        var width = PIE_WIDTH + MARGIN
        val totalLegendHeight = count * LEGEND_ROW
        var pieX = 0.0
        var pieY = 0.0
        val xs = DoubleArray(count)
        val ys = DoubleArray(count)
        for (k in 0 until count) {
            val i = k.toDouble()
            when (position) {
                PieLegendPosition.CENTER -> {
                    xs[k] = -longest / 2.0 - LEGEND_ROW
                    ys[k] = i * LEGEND_ROW - LEGEND_ROW * count / 2.0
                }
                PieLegendPosition.TOP -> {
                    xs[k] = -longest / 2.0 - LEGEND_ROW
                    ys[k] = i * LEGEND_ROW - RADIUS
                }
                PieLegendPosition.BOTTOM -> {
                    xs[k] = -longest / 2.0 - LEGEND_ROW
                    ys[k] = i * LEGEND_ROW - (-RADIUS - LEGEND_ROW)
                }
                PieLegendPosition.LEFT -> {
                    xs[k] = -RADIUS - LEGEND_ROW
                    ys[k] = i * LEGEND_ROW - LEGEND_ROW * count / 2.0
                }
                PieLegendPosition.RIGHT -> {
                    xs[k] = 12.0 * LEGEND_RECT_SIZE
                    ys[k] = i * LEGEND_ROW - LEGEND_ROW * count / 2.0
                }
            }
        }
        when (position) {
            PieLegendPosition.TOP -> {
                height += totalLegendHeight
                pieY = totalLegendHeight + LEGEND_ROW
            }
            PieLegendPosition.BOTTOM -> height += totalLegendHeight
            PieLegendPosition.LEFT -> {
                width += LEGEND_ROW + longest
                pieX = longest + LEGEND_ROW
            }
            PieLegendPosition.RIGHT -> width += LEGEND_ROW + longest
            PieLegendPosition.CENTER -> {}
        }
        // The title is centred over the pie's 450: the view box widens to hold it.
        val titleLeft = PIE_WIDTH / 2.0 - titleWidth / 2.0
        val titleRight = PIE_WIDTH / 2.0 + titleWidth / 2.0
        val left = if (titleLeft < 0.0) titleLeft else 0.0
        val right = if (width > titleRight) width else titleRight
        return Geometry(position, pieX, pieY, xs, ys, left, right, height)
    }

    /** The adaptive layout's choice of legend position: beside the pie as authored, or below it. */
    private class Plan(val position: PieLegendPosition, val adaptations: List<String>, val layouts: Int)

    private fun plan(model: PieModel, legendWidths: DoubleArray, titleWidth: Double, legendSize: Double, viewport: Viewport, policy: LayoutPolicy): Plan {
        val authored = model.legendPosition
        if (policy != LayoutPolicy.ADAPTIVE || !viewport.widthClass.isBounded) return Plan(authored, emptyList(), 1)
        if (authored != PieLegendPosition.LEFT && authored != PieLegendPosition.RIGHT) return Plan(authored, emptyList(), 1)
        val budget = viewport.budget(legendSize)
        val g = geometry(authored, legendWidths, titleWidth)
        if (g.viewRight - g.viewLeft <= budget) return Plan(authored, emptyList(), 1)
        val below = geometry(PieLegendPosition.BOTTOM, legendWidths, titleWidth)
        if (below.viewRight - below.viewLeft < g.viewRight - g.viewLeft) {
            return Plan(PieLegendPosition.BOTTOM, listOf(Adaptations.LEGEND_BELOW), 2)
        }
        return Plan(authored, emptyList(), 2)
    }

    /** [Merfolk.scene] for a pie chart. */
    fun scene(model: PieModel, measurer: TextMeasurer, theme: Theme, control: Control, viewport: Viewport, policy: LayoutPolicy): SceneResult {
        val st = style(model)
        val arcs = arcs(model)
        var sum = 0.0
        for (s in model.sections) sum += s.value
        // Measure: each legend entry, each drawn percentage, the title.
        val requests = ArrayList<TextRequest>(model.sections.size + arcs.size + 1)
        val legendTexts = ArrayList<String>(model.sections.size)
        for (s in model.sections) {
            val label = displayText(s.label)
            val text = if (model.showData) label + " [" + JsNumber.string(s.value) + "]" else label
            legendTexts.add(text)
            requests.add(TextRequest(text, st.legendSize))
        }
        for (a in arcs) requests.add(TextRequest(percent(model.sections[a.index].value, sum) + "%", st.sectionSize))
        val title = model.drawnTitle?.let { displayText(it) } ?: ""
        requests.add(TextRequest(title, st.titleSize))
        if (!control.charge(requests.size.toLong())) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        var fallback = false
        var measured = Planner.measureOnce(measurer, requests)
        if (!control.charge(0)) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        if (measured == null) {
            fallback = true
            measured = TestTextMeasurer().measure(requests)
        }
        val n = model.sections.size
        val legendWidths = DoubleArray(n)
        for (k in 0 until n) legendWidths[k] = measured[k].width
        val titleMeasured = measured[n + arcs.size]
        val titleWidth = if (title.isEmpty()) 0.0 else titleMeasured.width
        val p = plan(model, legendWidths, titleWidth, st.legendSize, viewport, policy)
        val g = geometry(p.position, legendWidths, titleWidth)
        val scene = build(model, st, arcs, g, p, legendTexts, requests, measured, theme, control, viewport, policy, fallback)
        if (scene == null || control.stopReason != null) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        return SceneResult(scene, emptyList())
    }

    private fun build(
        model: PieModel,
        st: Style,
        arcs: List<Arc>,
        g: Geometry,
        p: Plan,
        legendTexts: List<String>,
        requests: List<TextRequest>,
        measured: List<TextMeasurement>,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        fallback: Boolean,
    ): Scene? {
        val n = model.sections.size
        val radius = RADIUS
        val hole = if (model.donutHole > 0.0 && model.donutHole <= 0.9) model.donutHole else 0.0
        val inner = hole * radius
        val textRadius = radius * model.textPosition
        // The chart's centre in Mermaid's view box coordinates (its group's translate), and the pie's.
        val cx = PIE_WIDTH / 2.0
        val cy = HEIGHT / 2.0
        val px = cx + g.pieX
        val py = cy + g.pieY

        // Everything is placed in Mermaid's coordinates first, then moved so the scene starts at 0, 0.
        val sliceOps = ArrayList<DrawOp>(arcs.size)
        val labelOps = ArrayList<DrawOp>(arcs.size)
        val legendOps = ArrayList<DrawOp>(n)
        val sliceShapes = arrayOfNulls<HitShape>(n)
        val sliceBoxes = arrayOfNulls<Box>(n)
        var minX = g.viewLeft
        var maxX = g.viewRight
        var minY = 0.0
        var maxY = g.viewHeight
        val outerR = radius + st.outerRadiusAdd / 2.0
        if (px - outerR - st.outerStrokeWidth / 2.0 < minX) minX = px - outerR - st.outerStrokeWidth / 2.0
        if (px + outerR + st.outerStrokeWidth / 2.0 > maxX) maxX = px + outerR + st.outerStrokeWidth / 2.0
        if (py - outerR - st.outerStrokeWidth / 2.0 < minY) minY = py - outerR - st.outerStrokeWidth / 2.0
        if (py + outerR + st.outerStrokeWidth / 2.0 > maxY) maxY = py + outerR + st.outerStrokeWidth / 2.0

        for (j in arcs.indices) {
            if (!control.charge(1)) return null
            val a = arcs[j]
            val section = model.sections[a.index]
            val slot = a.index % Tokens.CLUSTER_SLOTS
            // `hover` asks for the slice under the pointer to grow (Mermaid's highlightedOnHover), never
            // for the section of that name; a static scene draws no slice highlighted then.
            val highlighted = model.highlightSlice.isNotEmpty() && model.highlightSlice != HIGHLIGHT_HOVER && model.highlightSlice == section.label
            val scale = if (highlighted) HIGHLIGHT_SCALE else 1.0
            val r1 = radius * scale
            val r0 = inner * scale
            val fill = tok(if (highlighted) sliceColor(slot) else sliceFill(slot))
            val stroke = Stroke(tok(if (highlighted) STROKE else SLICE_STROKE), st.strokeWidth * scale, emptyList())
            sliceOps.add(DrawOp.Group(section.elementId, listOf(DrawOp.Path(arcPath(px, py, r1, r0, a.start, a.end), fill, stroke))))
            val points = outline(px, py, r1, r0, a.start, a.end)
            val full = (a.end - a.start) * TAU > TAU - EPSILON
            sliceShapes[a.index] = if (full) HitShape.Ellipse(px, py, r1, r1) else HitShape.Polygon(points)
            val box = bounds(points)
            sliceBoxes[a.index] = box
            val half = st.strokeWidth * scale / 2.0
            if (box.x - half < minX) minX = box.x - half
            if (box.x + box.width + half > maxX) maxX = box.x + box.width + half
            if (box.y - half < minY) minY = box.y - half
            if (box.y + box.height + half > maxY) maxY = box.y + box.height + half
            // The percentage: centred on the label arc's centroid, its baseline there.
            val mid = (a.start + a.end) / 2.0
            val lx = px + textRadius * PieTrig.sinTurn(mid)
            val ly = py - textRadius * PieTrig.cosTurn(mid)
            val m = measured[n + j]
            val top = ly - (if (m.lines.isEmpty()) 0.0 else m.lines[0].baseline)
            val text = SceneText.placed(requests[n + j], m, lx - m.width / 2.0, top, m.width, TextAlign.CENTER, tok(SECTION_TEXT))
            labelOps.add(DrawOp.Group(section.elementId, listOf(text)))
            if (text.box.x < minX) minX = text.box.x
            if (text.box.x + text.box.width > maxX) maxX = text.box.x + text.box.width
            if (text.box.y < minY) minY = text.box.y
            if (text.box.y + text.box.height > maxY) maxY = text.box.y + text.box.height
        }

        // The title: centred on the chart's group, its baseline 200 above the centre.
        var titleOp: DrawOp.Text? = null
        if (requests[n + arcs.size].text.isNotEmpty()) {
            val m = measured[n + arcs.size]
            val top = cy + TITLE_BASELINE - (if (m.lines.isEmpty()) 0.0 else m.lines[0].baseline)
            val t = SceneText.placed(requests[n + arcs.size], m, cx - m.width / 2.0, top, m.width, TextAlign.CENTER, tok(TITLE_TEXT))
            titleOp = t
            if (t.box.x < minX) minX = t.box.x
            if (t.box.x + t.box.width > maxX) maxX = t.box.x + t.box.width
            if (t.box.y < minY) minY = t.box.y
            if (t.box.y + t.box.height > maxY) maxY = t.box.y + t.box.height
        }

        // The legend: a swatch filled and outlined in the slice's colour, the text 4 to its right.
        val legendBoxes = arrayOfNulls<Box>(n)
        for (k in 0 until n) {
            if (!control.charge(1)) return null
            val section = model.sections[k]
            val slot = k % Tokens.CLUSTER_SLOTS
            val x = cx + g.legendX[k]
            val y = cy + g.legendY[k]
            val swatch = DrawOp.Rect(x, y, LEGEND_RECT_SIZE, LEGEND_RECT_SIZE, 0.0, tok(sliceColor(slot)), Stroke(tok(sliceColor(slot)), 1.0, emptyList()))
            val m = measured[k]
            val top = y + (LEGEND_RECT_SIZE - LEGEND_SPACING) - (if (m.lines.isEmpty()) 0.0 else m.lines[0].baseline)
            val text = SceneText.placed(requests[k], m, x + LEGEND_ROW, top, m.width, TextAlign.LEFT, tok(LEGEND_TEXT))
            legendOps.add(DrawOp.Group(section.elementId, listOf(swatch, text)))
            val bx0 = x - 0.5
            var by0 = y - 0.5
            var bx1 = x + LEGEND_RECT_SIZE + 0.5
            var by1 = y + LEGEND_RECT_SIZE + 0.5
            if (legendTexts[k].isNotEmpty()) {
                if (text.box.x + text.box.width > bx1) bx1 = text.box.x + text.box.width
                if (text.box.y < by0) by0 = text.box.y
                if (text.box.y + text.box.height > by1) by1 = text.box.y + text.box.height
            }
            legendBoxes[k] = Box(bx0, by0, bx1 - bx0, by1 - by0)
            if (bx0 < minX) minX = bx0
            if (bx1 > maxX) maxX = bx1
            if (by0 < minY) minY = by0
            if (by1 > maxY) maxY = by1
        }

        // Move everything so the scene starts at 0, 0: Mermaid's view box, widened to hold what it cuts.
        val dx = -minX
        val dy = -minY
        val width = ceil(maxX - minX)
        val height = ceil(maxY - minY)
        val ops = ArrayList<DrawOp>(2 + sliceOps.size + labelOps.size + legendOps.size)
        ops.add(DrawOp.Ellipse(px + dx, py + dy, outerR, outerR, null, Stroke(tok(OUTER_STROKE), st.outerStrokeWidth, emptyList())))
        for (op in sliceOps) ops.add(moved(op, dx, dy))
        for (op in labelOps) ops.add(moved(op, dx, dy))
        titleOp?.let { ops.add(moved(it, dx, dy)) }
        for (op in legendOps) ops.add(moved(op, dx, dy))

        var sum = 0.0
        for (s in model.sections) sum += s.value
        val elements = ArrayList<SceneElement>(n)
        for (k in 0 until n) {
            val section = model.sections[k]
            val legend = movedBox(legendBoxes[k] ?: Box(0.0, 0.0, 0.0, 0.0), dx, dy)
            val sliceBox = sliceBoxes[k]
            val shape = sliceShapes[k]
            val bounds = if (sliceBox == null) legend else movedBox(sliceBox, dx, dy)
            val hit = if (shape == null) HitShape.RoundedRect(legend, 0.0) else movedShape(shape, dx, dy)
            val spoken = displayText(section.label) + ", " + percent(section.value, sum) + "% (" + JsNumber.string(section.value) + ")"
            elements.add(SceneElement(section.elementId, ElementKind.NODE, bounds, hit, legend, spoken, k, null, section.range))
        }

        val budget = viewport.budget(st.legendSize)
        val floorWidth = viewport.widthClass.floor
        val fitSize = if (!viewport.widthClass.isBounded || !(width > floorWidth)) st.legendSize else st.legendSize * (floorWidth / width)
        val report = AdaptationReport(
            p.adaptations, fallback, policy, if (policy == LayoutPolicy.ADAPTIVE) viewport.widthClass else WidthClass.UNBOUNDED, null,
            null, 0, !viewport.widthClass.isBounded || width <= budget, fitSize, 1, p.layouts, AdaptationDecision.NONE,
        )
        val source = ArrayList<ThemeOverride>(model.themeVariables.size)
        for (v in model.themeVariables) source.add(ThemeOverride(v.name, v.value, v.range))
        val light = palette(theme, false, source, st.opacity)
        val dark = palette(theme, true, source, st.opacity)
        return Scene(width, height, light, dark, ops, elements, report, model.accTitle ?: model.drawnTitle, model.accDescr, source)
    }

    /**
     * d3's arc path for a slice from [t0] to [t1] turns (clockwise from twelve o'clock) around
     * ([cx], [cy]): outer radius [r1], inner [r0] (0 for a pie). A whole turn is a circle (and, with a
     * hole, the inner circle the other way); a slice runs along the outer arc, then to the inner arc
     * and back along it, or to the centre.
     */
    private fun arcPath(cx: Double, cy: Double, r1: Double, r0: Double, t0: Double, t1: Double): List<PathCommand> {
        val out = ArrayList<PathCommand>()
        val full = (t1 - t0) * TAU > TAU - EPSILON
        out.add(PathCommand.MoveTo(cx + r1 * PieTrig.sinTurn(t0), cy - r1 * PieTrig.cosTurn(t0)))
        arcTo(out, cx, cy, r1, t0, t1)
        if (full) {
            out.add(PathCommand.Close)
            if (r0 > EPSILON) {
                out.add(PathCommand.MoveTo(cx + r0 * PieTrig.sinTurn(t1), cy - r0 * PieTrig.cosTurn(t1)))
                arcTo(out, cx, cy, r0, t1, t0)
                out.add(PathCommand.Close)
            }
            return out
        }
        if (r0 > EPSILON) {
            out.add(PathCommand.LineTo(cx + r0 * PieTrig.sinTurn(t1), cy - r0 * PieTrig.cosTurn(t1)))
            arcTo(out, cx, cy, r0, t1, t0)
        } else {
            out.add(PathCommand.LineTo(cx, cy))
        }
        out.add(PathCommand.Close)
        return out
    }

    /** Cubic pieces along the circle of radius [r] from [from] to [to] turns (either way), each at most an eighth of a turn. */
    private fun arcTo(out: MutableList<PathCommand>, cx: Double, cy: Double, r: Double, from: Double, to: Double) {
        val span = if (to > from) to - from else from - to
        var pieces = ceil(span * 8.0).toInt()
        if (pieces < 1) pieces = 1
        val step = (to - from) / pieces
        // The control arms: 4/3 of the tangent of a quarter of a piece's angle (negative going back), times the radius.
        val arm = 4.0 / 3.0 * PieTrig.tanTurn(step / 4.0) * r
        for (j in 0 until pieces) {
            val a = from + step * j
            val b = if (j == pieces - 1) to else from + step * (j + 1)
            val sa = PieTrig.sinTurn(a)
            val ca = PieTrig.cosTurn(a)
            val sb = PieTrig.sinTurn(b)
            val cb = PieTrig.cosTurn(b)
            out.add(
                PathCommand.CubicTo(
                    cx + r * sa + arm * ca, cy - r * ca + arm * sa,
                    cx + r * sb - arm * cb, cy - r * cb - arm * sb,
                    cx + r * sb, cy - r * cb,
                ),
            )
        }
    }

    /** The slice's outline as points, for its hit shape and bounds: the arcs sampled every 1/64 turn or closer. */
    private fun outline(cx: Double, cy: Double, r1: Double, r0: Double, t0: Double, t1: Double): List<Point> {
        val points = ArrayList<Point>()
        var steps = ceil((t1 - t0) * 64.0).toInt()
        if (steps < 1) steps = 1
        for (j in 0..steps) {
            val t = if (j == steps) t1 else t0 + (t1 - t0) * j / steps
            points.add(Point(cx + r1 * PieTrig.sinTurn(t), cy - r1 * PieTrig.cosTurn(t)))
        }
        if (r0 > EPSILON) {
            for (j in steps downTo 0) {
                val t = if (j == steps) t1 else t0 + (t1 - t0) * j / steps
                points.add(Point(cx + r0 * PieTrig.sinTurn(t), cy - r0 * PieTrig.cosTurn(t)))
            }
        } else {
            points.add(Point(cx, cy))
        }
        return points
    }

    private fun bounds(points: List<Point>): Box {
        var x0 = points[0].x
        var y0 = points[0].y
        var x1 = x0
        var y1 = y0
        for (pt in points) {
            if (pt.x < x0) x0 = pt.x
            if (pt.x > x1) x1 = pt.x
            if (pt.y < y0) y0 = pt.y
            if (pt.y > y1) y1 = pt.y
        }
        return Box(x0, y0, x1 - x0, y1 - y0)
    }

    private fun movedBox(b: Box, dx: Double, dy: Double): Box = Box(b.x + dx, b.y + dy, b.width, b.height)

    private fun movedShape(s: HitShape, dx: Double, dy: Double): HitShape = when (s) {
        is HitShape.Ellipse -> HitShape.Ellipse(s.centerX + dx, s.centerY + dy, s.radiusX, s.radiusY)
        is HitShape.Polygon -> HitShape.Polygon(s.points.map { Point(it.x + dx, it.y + dy) })
        is HitShape.RoundedRect -> HitShape.RoundedRect(movedBox(s.box, dx, dy), s.cornerRadius)
        is HitShape.Polyline -> HitShape.Polyline(s.points.map { Point(it.x + dx, it.y + dy) }, s.halfWidth)
    }

    private fun moved(op: DrawOp, dx: Double, dy: Double): DrawOp = when (op) {
        is DrawOp.Group -> DrawOp.Group(op.elementId, op.ops.map { moved(it, dx, dy) })
        is DrawOp.Path -> DrawOp.Path(
            op.commands.map {
                when (it) {
                    is PathCommand.MoveTo -> PathCommand.MoveTo(it.x + dx, it.y + dy)
                    is PathCommand.LineTo -> PathCommand.LineTo(it.x + dx, it.y + dy)
                    is PathCommand.CubicTo -> PathCommand.CubicTo(it.x1 + dx, it.y1 + dy, it.x2 + dx, it.y2 + dy, it.x + dx, it.y + dy)
                    is PathCommand.Close -> it
                }
            },
            op.fill, op.stroke,
        )
        is DrawOp.Rect -> DrawOp.Rect(op.x + dx, op.y + dy, op.width, op.height, op.cornerRadius, op.fill, op.stroke)
        is DrawOp.Ellipse -> DrawOp.Ellipse(op.centerX + dx, op.centerY + dy, op.radiusX, op.radiusY, op.fill, op.stroke)
        is DrawOp.Text -> DrawOp.Text(
            op.text, op.size, op.weight, op.color, movedBox(op.box, dx, dy),
            op.lines.map { TextLine(it.start, it.end, it.x + dx, it.baseline + dy, it.width, it.rtl) }, op.spans, op.direction,
        )
    }

    /**
     * The size guess for [model] before anything is measured (EstimatedSize): Mermaid's chart with
     * each text an average 0.6 em per character, the legend placed as the adaptive layout would.
     */
    fun estimate(model: PieModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize {
        if (model.isEmpty) return EstimatedSize.ZERO
        val st = style(model)
        val widths = DoubleArray(model.sections.size)
        for (k in model.sections.indices) {
            val s = model.sections[k]
            var chars = displayText(s.label).length
            if (model.showData) chars += 3 + JsNumber.string(s.value).length
            widths[k] = chars * st.legendSize * 0.6
        }
        val title = model.drawnTitle?.let { displayText(it) } ?: ""
        val titleWidth = title.length * st.titleSize * 0.6
        val p = plan(model, widths, titleWidth, st.legendSize, viewport, policy)
        val g = geometry(p.position, widths, titleWidth)
        // A legend above, below or over the pie is centred on it, and the scene widens to hold its
        // longest row (from the swatch to the end of the text), as the scene does.
        var left = g.viewLeft
        var right = g.viewRight
        if (p.position == PieLegendPosition.TOP || p.position == PieLegendPosition.BOTTOM || p.position == PieLegendPosition.CENTER) {
            var longest = 0.0
            for (w in widths) if (w > longest) longest = w
            val cx = PIE_WIDTH / 2.0
            if (cx - longest / 2.0 - LEGEND_ROW < left) left = cx - longest / 2.0 - LEGEND_ROW
            if (cx + longest / 2.0 > right) right = cx + longest / 2.0
        }
        var height = g.viewHeight
        // A legend of more than 20 rows beside the pie reaches past Mermaid's 450.
        val rows = model.sections.size * LEGEND_ROW
        if (p.position != PieLegendPosition.TOP && p.position != PieLegendPosition.BOTTOM && rows > height) height = rows
        return EstimatedSize(right - left, height)
    }
}
