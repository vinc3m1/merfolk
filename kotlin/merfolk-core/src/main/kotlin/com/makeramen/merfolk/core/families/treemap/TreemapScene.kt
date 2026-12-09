package com.makeramen.merfolk.core

// The treemap's layout and scene: internal. Port changes line by line to TreemapScene.swift.
// Arithmetic only (tools/check-float-ops.sh).
//
// The geometry is Mermaid 12.2.0's treemap renderer (diagrams/treemap/renderer.ts, MIT, Copyright (c)
// 2014 - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md): d3's squarified treemap (TreemapLayout) of
// a box `nodeWidth × 10` by `nodeHeight × 10` (1000 by 400), below a title 30 tall when there is one;
// a node with children (a section) is padded 35 above (a 25-point header and 10) and 10 on its other
// sides, tiles `padding` (10) apart, every edge rounded to a whole point. Mermaid's view box then
// trims the drawing to what shows (the root's rectangle is hidden), with `diagramPadding` (8) around.
//
// A section is its rectangle (its colour slot's `cScale` at 0.6, outlined 2 wide in its `cScalePeer`
// at 0.4) with its name in bold 12 at its header's left, 6 in (cut with `...` to leave room for the
// value), and its value (`valueFormat`) in italic 10 at the header's right, 10 in. A leaf is its rectangle
// (its parent's slot's `cScale` at 0.3, outlined 3 wide in that colour) with its name centred, 38
// points tall at most (16 with more than 20 leaves), smaller until it fits the rectangle's width and,
// with its value below it at 0.6 of its size (room for it is kept with `showValues: false` too), its
// height; hidden when it cannot. Colour slots are
// Mermaid's d3 ordinal scales: names in the order the renderer first meets them (the sections breadth
// first, the root's empty name first, then the leaves), the fills cycling through `transparent` and
// the twelve `cScale` colours, the labels through the twelve `cScaleLabel` colours. A class's
// `classDef` styles apply over these (fill, stroke, width, dash; the colour, size, weight and style of
// its texts, though a leaf's label and value are still shrunk to fit, as Mermaid's are).
// A label on a tile with no fill is in `titleColor` (Mermaid: its `cScaleLabel`, unreadable on a dark
// canvas). The title is centred at the top, 14 points, in `titleColor`.
//
// Text is measured once at its starting size: a leaf's label shrinks in proportion (Mermaid measures
// again at each size, one point at a time), and a section's name is cut to the longest start that
// fits with `...`, found by halving.
//
// Adaptive, for a bounded width the drawing does not fit at readable size (section names 12 points):
// the treemap is laid out as wide as the width class allows, and as much taller as keeps its area
// (at most four times as tall as wide, at least Mermaid's height), so every tile keeps its size for
// its text (Adaptations.FIT_CHART).

internal object TreemapScene {
    /** The `cScale` colours Mermaid's scales cycle through. */
    const val SLOTS = 12

    private const val HEADER = 25.0
    private const val TITLE_HEIGHT = 30.0
    private const val TITLE_SIZE = 14.0
    private const val SECTION_LABEL_SIZE = 12.0
    private const val SECTION_VALUE_SIZE = 10.0
    private const val SECTION_LABEL_X = 6.0
    private const val SECTION_VALUE_RIGHT = 10.0
    private const val SECTION_STROKE = 2.0
    private const val LEAF_STROKE = 3.0
    private const val VALUE_SCALE = 0.6
    private const val ELLIPSIS = "..."

    /** The fill and outline opacities Mermaid draws with. */
    private const val SECTION_FILL_ALPHA = 153
    private const val SECTION_STROKE_ALPHA = 102
    private const val LEAF_FILL_ALPHA = 77

    /** The most a drawing is taller than wide when laid out for a width class. */
    private const val MAX_ASPECT = 4.0

    fun sectionFill(k: Int): String = "treemapSectionFill$k"

    fun sectionStroke(k: Int): String = "treemapSectionStroke$k"

    fun leafFill(k: Int): String = "treemapLeafFill$k"

    fun leafStroke(k: Int): String = "cScale$k"

    fun label(k: Int): String = "cScaleLabel$k"

    /**
     * The tokens a treemap scene derives from other colours: each slot's section fill (`cScale` at
     * 0.6), section outline (`cScalePeer` at 0.4) and leaf fill (`cScale` at 0.3).
     * [ResolvedColors.scenePalette] derives them again when a view resolves host colours.
     */
    fun derived(resolved: ResolvedColors, base: Palette): List<PaletteEntry> {
        val out = ArrayList<PaletteEntry>(SLOTS * 3)
        for (k in 0 until SLOTS) {
            val c = resolved.color("cScale$k") ?: base.color("cScale$k") ?: Rgba(0, 0, 0, 0xff)
            val peer = resolved.color("cScalePeer$k") ?: c
            out.add(PaletteEntry(sectionFill(k), faded(c, SECTION_FILL_ALPHA)))
            out.add(PaletteEntry(sectionStroke(k), faded(peer, SECTION_STROKE_ALPHA)))
            out.add(PaletteEntry(leafFill(k), faded(c, LEAF_FILL_ALPHA)))
        }
        return out
    }

    private fun faded(c: Rgba, alpha: Int): Rgba = Rgba(c.red, c.green, c.blue, (c.alpha * alpha + 127) / 255)

    /** [theme]'s palette for [dark] with the treemap tokens added, resolved with [source] overrides. */
    private fun palette(theme: Theme, dark: Boolean, source: List<ThemeOverride>, control: Control): Palette {
        val base = if (dark) theme.dark else theme.light
        val resolved = ThemeResolver.forScene(dark, source, control)
        val entries = ArrayList<PaletteEntry>(base.entries.size + SLOTS * 5)
        for (e in base.entries) entries.add(PaletteEntry(e.name, resolved.color(e.name) ?: e.color))
        for (k in 0 until SLOTS) {
            entries.add(PaletteEntry(leafStroke(k), resolved.color(leafStroke(k)) ?: Rgba(0, 0, 0, 0xff)))
            entries.add(PaletteEntry(label(k), resolved.color(label(k)) ?: Rgba(0, 0, 0, 0xff)))
        }
        entries.addAll(derived(resolved, Palette(entries)))
        return Palette(entries)
    }

    private class MeasurerFailed : RuntimeException()

    fun scene(model: TreemapModel, measurer: TextMeasurer, theme: Theme, control: Control, viewport: Viewport, policy: LayoutPolicy): SceneResult {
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

    /** The box d3 lays the tiles out in: Mermaid's, or for a width class it does not fit, one as wide as the class. */
    private class Frame(val width: Double, val height: Double, val fitted: Boolean)

    /**
     * The box to lay out in and its layout: Mermaid's, unless adaptive at a bounded width that the
     * tiles as authored (Mermaid's view box, without the title) do not fit at readable size: then as
     * wide as the width class allows (the tiles' margins kept), as tall as keeps the area.
     */
    private fun frame(model: TreemapModel, viewport: Viewport, policy: LayoutPolicy): Pair<Frame, TreemapLayout> {
        val s = model.settings
        val w = s.width
        val h = s.height
        val authored = TreemapLayout(model, w, h, s.padding)
        val budget = viewport.budget(SECTION_LABEL_SIZE)
        if (policy != LayoutPolicy.ADAPTIVE || budget == Double.POSITIVE_INFINITY) return Frame(w, h, false) to authored
        val b = tileBounds(authored, 0.0) ?: return Frame(w, h, false) to authored
        val drawn = b[2] - b[0] + 2.0 * s.diagramPadding
        if (!(drawn > budget)) return Frame(w, h, false) to authored
        var fitted = budget - drawn + w
        if (fitted < MIN_FITTED) fitted = MIN_FITTED
        var tall = w * h / fitted
        if (tall > MAX_ASPECT * fitted) tall = MAX_ASPECT * fitted
        if (tall < h) tall = h
        return Frame(fitted, tall, true) to TreemapLayout(model, fitted, tall, s.padding)
    }

    /**
     * The extent of what [layout] draws with an area, as a browser's getBBox measures Mermaid's
     * drawing (the hidden root and rectangles of no area left out), [titleHeight] lower: left, top,
     * right, bottom; null for none.
     */
    private fun tileBounds(layout: TreemapLayout, titleHeight: Double): DoubleArray? {
        var minX = Double.POSITIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        for (i in 0 until layout.count) {
            if (i == 0 && layout.hasChildren(0)) continue
            if (!shows(layout, i)) continue
            if (layout.x0[i] < minX) minX = layout.x0[i]
            if (layout.x1[i] > maxX) maxX = layout.x1[i]
            if (layout.y0[i] + titleHeight < minY) minY = layout.y0[i] + titleHeight
            if (layout.y1[i] + titleHeight > maxY) maxY = layout.y1[i] + titleHeight
        }
        return if (minX == Double.POSITIVE_INFINITY) null else doubleArrayOf(minX, minY, maxX, maxY)
    }

    /**
     * Whether tile [i] is drawn: it has an area, at a finite place. Values near the largest double, or
     * past it (Infinity), overflow d3's arithmetic and leave tiles at infinite or NaN places, which
     * Mermaid draws where nothing shows.
     */
    private fun shows(layout: TreemapLayout, i: Int): Boolean =
        layout.x1[i] > layout.x0[i] && layout.y1[i] > layout.y0[i] && layout.x0[i].isFinite() && layout.x1[i].isFinite() &&
            layout.y0[i].isFinite() && layout.y1[i].isFinite()

    /** The narrowest box the adaptive layout uses. */
    private const val MIN_FITTED = 100.0

    /** The section and leaf sizes Mermaid picks by how many leaves there are. */
    private class LeafSizes(complex: Boolean) {
        val label = if (complex) 16.0 else 38.0
        val value = if (complex) 14.0 else 28.0
        val minLabel = if (complex) 4.0 else 8.0
        val minValue = if (complex) 4.0 else 6.0
        val padding = if (complex) 2.0 else 4.0
        val threshold = if (complex) 8.0 else 10.0
        val spacing = if (complex) 1.0 else 2.0
        val complex = complex
    }

    private fun build(
        model: TreemapModel,
        measurer: TextMeasurer,
        fallback: Boolean,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
    ): Scene? {
        val s = model.settings
        val count = model.nodes.size
        if (!control.charge(count.toLong() * 4L + 8L)) return null
        val (frame, layout) = frame(model, viewport, policy)
        val values = TreemapValues.of(s.valueFormat)
        val title = model.drawnTitle ?: ""
        val titleHeight = if (title.isNotEmpty()) TITLE_HEIGHT else 0.0

        val colors = TreemapColors(model, layout)
        val sections = colors.sections
        val leaves = colors.leaves
        val fillSlot = colors.fill
        val labelSlot = colors.label
        val sizes = LeafSizes(leaves.size > 20)

        val styles = arrayOfNulls<ResolvedStyle>(layout.count)
        val checks = StyleChecks(control)
        val cache = StyleListCache(checks)
        for (k in 0 until count) {
            val list = model.nodes[k].styles
            if (list.isEmpty()) continue
            if (!checks.read(list.size)) return null
            styles[k + 1] = cache.resolve(list)
        }

        // The first batch: the title, each section's name and value, each leaf's label and value at its starting size.
        val requests = ArrayList<TextRequest>()
        val titleAt = requests.size
        requests.add(TextRequest(title, TITLE_SIZE))
        val labelAt = IntArray(layout.count) { -1 }
        val valueAt = IntArray(layout.count) { -1 }
        val valueText = arrayOfNulls<String>(layout.count)
        for (i in sections) {
            if (i == 0) continue
            val st = styles[i]
            labelAt[i] = requests.size
            requests.add(styled(display(model, i), st?.fontSize ?: SECTION_LABEL_SIZE, st?.fontWeight ?: 700, st?.italic == true))
            if (s.showValues) {
                valueText[i] = valueOf(values, layout.value[i])
                valueAt[i] = requests.size
                // Italic, as Mermaid draws it; a class's size, weight and style apply over that.
                requests.add(styled(valueText[i] ?: "", st?.fontSize ?: SECTION_VALUE_SIZE, st?.fontWeight ?: 400, st?.italic ?: true))
            }
        }
        for (i in leaves) {
            val st = styles[i]
            labelAt[i] = requests.size
            requests.add(styled(display(model, i), st?.fontSize ?: sizes.label, st?.fontWeight ?: 400, st?.italic == true))
            if (s.showValues) {
                valueText[i] = valueOf(values, layout.value[i])
                valueAt[i] = requests.size
                requests.add(styled(valueText[i] ?: "", sizes.value, st?.fontWeight ?: 400, st?.italic == true))
            }
        }
        if (!control.charge(requests.size.toLong())) return null
        val first = Planner.measureOnce(measurer, requests) ?: throw MeasurerFailed()
        var rounds = 1

        // Sections: the name cut to fit beside the value, and within the header's clip (its width less
        // 12); nothing for a section shorter than its header, whose header Mermaid draws over the tiles
        // below it.
        val sectionText = arrayOfNulls<String>(layout.count)
        val headerShown = BooleanArray(layout.count)
        val pending = ArrayList<Int>()
        val avail = DoubleArray(layout.count)
        for (i in sections) {
            if (i == 0) continue
            val w = layout.x1[i] - layout.x0[i]
            if (layout.y1[i] - layout.y0[i] < HEADER || !shows(layout, i)) continue
            headerShown[i] = true
            val space = if (s.showValues && layout.value[i] != 0.0 && !layout.value[i].isNaN()) {
                w - SECTION_VALUE_RIGHT - 30.0 - 10.0 - SECTION_LABEL_X
            } else {
                w - SECTION_LABEL_X - 6.0
            }
            var room = if (space > 15.0) space else 15.0
            if (room > w - 2.0 * SECTION_LABEL_X) room = w - 2.0 * SECTION_LABEL_X
            avail[i] = room
            val full = requests[labelAt[i]].text
            sectionText[i] = full
            if (first[labelAt[i]].width > avail[i]) pending.add(i)
        }
        if (pending.isNotEmpty()) {
            rounds += cutNames(pending, requests, labelAt, avail, sectionText, measurer, control) ?: return null
        }

        // Leaves: Mermaid's sizes, from the first measurement in proportion.
        val leafSize = DoubleArray(layout.count)
        val leafShown = BooleanArray(layout.count)
        val valueSize = DoubleArray(layout.count)
        val valueShown = BooleanArray(layout.count)
        for (i in leaves) {
            val w = layout.x1[i] - layout.x0[i]
            val h = layout.y1[i] - layout.y0[i]
            val base = requests[labelAt[i]].size
            val measured = first[labelAt[i]].width
            // Heights are the text boxes' (the line height), where Mermaid's checks take the font size.
            val tall = first[labelAt[i]].height / base
            // Mermaid leaves room for a value below the label even with `showValues: false`, where none
            // is drawn: its line is then taken as tall as the label's, for its size.
            val valueBase = if (s.showValues) requests[valueAt[i]].size else 1.0
            val valueTall = if (s.showValues) first[valueAt[i]].height / valueBase else tall
            val availW = w - 2.0 * sizes.padding
            val availH = h - 2.0 * sizes.padding
            // A tile with no place has no label either (Mermaid draws it where nothing shows).
            if (!shows(layout, i) || availW < sizes.threshold || availH < sizes.threshold) continue
            // Width: a point smaller at a time while too wide.
            var size = base
            while (measured * size / base > availW && size > sizes.minLabel) size -= 1.0
            // Height: the label and its value below it.
            var prospective = valueFontSize(size, sizes)
            var combined = size * tall + sizes.spacing + prospective * valueTall
            while (combined > availH && size > sizes.minLabel) {
                size -= 1.0
                prospective = valueFontSize(size, sizes)
                if (prospective < sizes.minValue && size == sizes.minLabel) break
                combined = size * tall + sizes.spacing + prospective * valueTall
            }
            val width = measured * size / base
            val shown = if (sizes.complex) {
                !(size < sizes.minLabel || availH < sizes.minLabel || availH < size * tall)
            } else {
                !(width > availW || size < sizes.minLabel || availH < size * tall)
            }
            if (!shown || display(model, i).isEmpty()) continue
            leafShown[i] = true
            leafSize[i] = size
            if (!s.showValues) continue
            val vs = valueFontSize(size, sizes)
            val top = h / 2.0 + size * tall / 2.0 + sizes.spacing
            val vw = first[valueAt[i]].width * vs / valueBase
            if (vw > availW || top + vs * valueTall > h - 4.0 || vs < sizes.minValue || (valueText[i] ?: "").isEmpty()) continue
            valueShown[i] = true
            valueSize[i] = vs
        }

        // The second batch: what is drawn, at its size.
        val drawn = ArrayList<TextRequest>()
        val drawnLabel = IntArray(layout.count) { -1 }
        val drawnValue = IntArray(layout.count) { -1 }
        for (i in sections) {
            if (i == 0) continue
            val text = sectionText[i] ?: ""
            if (text.isNotEmpty()) {
                drawnLabel[i] = drawn.size
                drawn.add(like(requests[labelAt[i]], text))
            }
            if (s.showValues && headerShown[i] && (valueText[i] ?: "").isNotEmpty()) {
                drawnValue[i] = drawn.size
                drawn.add(requests[valueAt[i]])
            }
        }
        for (i in leaves) {
            val st = styles[i]
            if (leafShown[i]) {
                drawnLabel[i] = drawn.size
                drawn.add(styled(display(model, i), leafSize[i], st?.fontWeight ?: 400, st?.italic == true))
            }
            if (valueShown[i]) {
                drawnValue[i] = drawn.size
                drawn.add(styled(valueText[i] ?: "", valueSize[i], st?.fontWeight ?: 400, st?.italic == true))
            }
        }
        if (!control.charge(drawn.size.toLong())) return null
        val measured = Planner.measureOnce(measurer, drawn) ?: throw MeasurerFailed()
        rounds++

        // Mermaid's view box: the title and the tiles that show, with diagramPadding around.
        val titleMeasure = first[titleAt]
        val bounds = viewBox(layout, frame.width, title, titleMeasure.width, titleMeasure.height)
        val minX = bounds[0]
        val minY = bounds[1]
        val maxX = bounds[2]
        val maxY = bounds[3]
        val pad = s.diagramPadding
        val dx = pad - minX
        val dy = pad - minY + titleHeight
        val sceneWidth = maxX - minX + 2.0 * pad
        val sceneHeight = maxY - minY + 2.0 * pad

        val ops = ArrayList<DrawOp>()
        if (title.isNotEmpty()) {
            ops.add(SceneText.centered(requests[titleAt], titleMeasure, frame.width / 2.0 + dx, TITLE_HEIGHT / 2.0 + pad - minY, ColorRef.Token(Tokens.TITLE_COLOR)))
        }
        for (i in sections) {
            if (i == 0) continue
            if (!control.charge(0)) return null
            val k = i - 1
            val st = styles[i]
            val x = layout.x0[i] + dx
            val y = layout.y0[i] + dy
            val w = layout.x1[i] - layout.x0[i]
            val h = layout.y1[i] - layout.y0[i]
            val slot = fillSlot[i]
            val fill: ColorRef? = st?.fill?.let { literal(it, SECTION_FILL_ALPHA) } ?: if (slot == 0) null else ColorRef.Token(sectionFill(slot - 1))
            val strokeColor: ColorRef? = st?.stroke?.let { literal(it, SECTION_STROKE_ALPHA) } ?: if (slot == 0) null else ColorRef.Token(sectionStroke(slot - 1))
            val stroke = strokeColor?.let { Stroke(it, st?.strokeWidth ?: SECTION_STROKE, st?.strokeDash ?: emptyList()) }
            val group = ArrayList<DrawOp>(3)
            if (shows(layout, i)) group.add(DrawOp.Rect(x, y, w, h, 0.0, fill, stroke))
            val color = st?.color?.let { ColorRef.Literal(it) } ?: labelColor(fill, labelSlot[i])
            if (drawnLabel[i] >= 0) {
                val m = measured[drawnLabel[i]]
                group.add(SceneText.placed(drawn[drawnLabel[i]], m, x + SECTION_LABEL_X, y + HEADER / 2.0 - m.height / 2.0, m.width, TextAlign.LEFT, color))
            }
            if (drawnValue[i] >= 0) {
                val m = measured[drawnValue[i]]
                group.add(SceneText.placed(drawn[drawnValue[i]], m, x + w - SECTION_VALUE_RIGHT - m.width, y + HEADER / 2.0 - m.height / 2.0, m.width, TextAlign.RIGHT, color))
            }
            ops.add(DrawOp.Group(model.nodes[k].elementId, group))
        }
        for (i in leaves) {
            if (!control.charge(0)) return null
            // The root itself, for a treemap with no items: Mermaid's empty, transparent rectangle,
            // which only sizes the drawing.
            if (i == 0) continue
            val st = styles[i]
            val x = layout.x0[i] + dx
            val y = layout.y0[i] + dy
            val w = layout.x1[i] - layout.x0[i]
            val h = layout.y1[i] - layout.y0[i]
            val slot = fillSlot[i]
            val fill: ColorRef? = st?.fill?.let { literal(it, LEAF_FILL_ALPHA) } ?: if (slot == 0) null else ColorRef.Token(leafFill(slot - 1))
            val strokeColor: ColorRef? = st?.stroke?.let { ColorRef.Literal(it) } ?: if (slot == 0) null else ColorRef.Token(leafStroke(slot - 1))
            val stroke = strokeColor?.let { Stroke(it, st?.strokeWidth ?: LEAF_STROKE, st?.strokeDash ?: emptyList()) }
            val group = ArrayList<DrawOp>(3)
            if (shows(layout, i)) group.add(DrawOp.Rect(x, y, w, h, 0.0, fill, stroke))
            val color = st?.color?.let { ColorRef.Literal(it) } ?: labelColor(fill, labelSlot[i])
            if (drawnLabel[i] >= 0) {
                group.add(SceneText.centered(drawn[drawnLabel[i]], measured[drawnLabel[i]], x + w / 2.0, y + h / 2.0, color))
            }
            if (drawnValue[i] >= 0) {
                val m = measured[drawnValue[i]]
                val top = h / 2.0 + measured[drawnLabel[i]].height / 2.0 + sizes.spacing
                group.add(SceneText.placed(drawn[drawnValue[i]], m, x + w / 2.0 - m.width / 2.0, y + top, m.width, TextAlign.CENTER, color))
            }
            ops.add(DrawOp.Group(model.nodes[i - 1].elementId, group))
        }

        // The elements, in source order. A tile of no area may lie where d3's paddings put it, past its
        // section: its box is kept inside its section's (and the drawing's).
        val elements = ArrayList<SceneElement>(count)
        val boxes = arrayOfNulls<Box>(count)
        val drawing = Box(pad, pad, maxX - minX, maxY - minY)
        for (k in 0 until count) {
            if (!control.charge(0)) return null
            val i = k + 1
            val node = model.nodes[k]
            val outer = if (node.parent < 0) drawing else boxes[node.parent] ?: drawing
            val box = clamp(Box(layout.x0[i] + dx, layout.y0[i] + dy, layout.x1[i] - layout.x0[i], layout.y1[i] - layout.y0[i]), outer)
            boxes[k] = box
            val kind = if (node.isLeaf) ElementKind.NODE else ElementKind.CLUSTER
            val name = LabelText.oneLine(node.name)
            val v = valueText[i]
            val spoken = if (v.isNullOrEmpty()) name else "$name, $v"
            val parent = if (node.parent < 0) null else model.nodes[node.parent].elementId
            elements.add(SceneElement(node.elementId, kind, box, HitShape.RoundedRect(box, 0.0), null, spoken, k, parent, node.range))
        }

        val source = ArrayList<ThemeOverride>(model.themeVariables.size)
        for (v in theme.sources.variables(model.themeVariables)) source.add(ThemeOverride(v.name, v.value, v.range))
        val light = palette(theme, false, source, control)
        val dark = palette(theme, true, source, control)
        val budget = viewport.budget(SECTION_LABEL_SIZE)
        val widthClass = if (policy == LayoutPolicy.ADAPTIVE) viewport.widthClass else WidthClass.UNBOUNDED
        val fits = !viewport.widthClass.isBounded || sceneWidth <= budget
        val fitScale = if (viewport.widthClass.isBounded && sceneWidth > viewport.widthClass.floor) viewport.widthClass.floor / sceneWidth else 1.0
        val report = AdaptationReport(
            if (frame.fitted) listOf(Adaptations.FIT_CHART) else emptyList(), fallback, policy, widthClass, null, null, 0, fits,
            SECTION_LABEL_SIZE * fitScale, rounds, 1, AdaptationDecision.NONE,
        )
        return Scene(sceneWidth, sceneHeight, light, dark, ops, elements, report, model.accTitle ?: model.drawnTitle, model.accDescr, source)
    }

    /**
     * [b] inside [outer]: each edge that lies past it moved onto it, and one that is NaN (a tile an
     * infinite value left with no place) onto its near side.
     */
    private fun clamp(b: Box, outer: Box): Box {
        val ox1 = outer.x + outer.width
        val oy1 = outer.y + outer.height
        var x0 = b.x
        var y0 = b.y
        var x1 = b.x + b.width
        var y1 = b.y + b.height
        if (!(x0 >= outer.x)) x0 = outer.x
        if (x0 > ox1) x0 = ox1
        if (!(y0 >= outer.y)) y0 = outer.y
        if (y0 > oy1) y0 = oy1
        if (!(x1 >= x0)) x1 = x0
        if (x1 > ox1) x1 = ox1
        if (!(y1 >= y0)) y1 = y0
        if (y1 > oy1) y1 = oy1
        if (x0 == b.x && y0 == b.y && x1 == b.x + b.width && y1 == b.y + b.height) return b
        return Box(x0, y0, x1 - x0, y1 - y0)
    }

    /**
     * Mermaid's view box before its padding, in the layout's coordinates (the tiles below the title):
     * the title ([titleWidth] by [titleHeight], centred on [width]) and the tiles that show; left, top,
     * right, bottom, all 0 for nothing.
     */
    private fun viewBox(layout: TreemapLayout, width: Double, title: String, titleWidth: Double, titleHeight: Double): DoubleArray {
        val shift = if (title.isNotEmpty()) TITLE_HEIGHT else 0.0
        val b = tileBounds(layout, shift)
        if (title.isEmpty()) return b ?: doubleArrayOf(0.0, 0.0, 0.0, 0.0)
        val t = doubleArrayOf(
            width / 2.0 - titleWidth / 2.0, TITLE_HEIGHT / 2.0 - titleHeight / 2.0,
            width / 2.0 + titleWidth / 2.0, TITLE_HEIGHT / 2.0 + titleHeight / 2.0,
        )
        if (b == null) return t
        return doubleArrayOf(
            if (t[0] < b[0]) t[0] else b[0], if (t[1] < b[1]) t[1] else b[1],
            if (t[2] > b[2]) t[2] else b[2], if (t[3] > b[3]) t[3] else b[3],
        )
    }

    /** Mermaid's value text: `valueFormat` of a value that is not 0, else nothing. */
    fun valueOf(values: TreemapValues, v: Double): String = if (v != 0.0 && !v.isNaN()) values.text(v) else ""

    /** The size of a leaf's value below a label of [size]: 0.6 of it, rounded, within the value's sizes. */
    private fun valueFontSize(size: Double, sizes: LeafSizes): Double {
        var v = Js.round(size * VALUE_SCALE)
        if (v > sizes.value) v = sizes.value
        if (v < sizes.minValue) v = sizes.minValue
        return v
    }

    /** Node [i]'s name ([i] is the layout's index, 0 the root's empty one). */
    fun nameOf(model: TreemapModel, i: Int): String = if (i == 0) "" else model.nodes[i - 1].name

    /** Node [i]'s name as SVG shows it: runs of white space as one space. */
    private fun display(model: TreemapModel, i: Int): String = LabelText.displayText(nameOf(model, i))

    /** [text] at [size] in [weight], italic when [italic] (one span over it all). */
    private fun styled(text: String, size: Double, weight: Int, italic: Boolean): TextRequest =
        TextRequest(text, size, weight = weight, spans = Planner.labelSpans(text, emptyList(), weight, italic))

    /** [text] in [full]'s size, weight and style. */
    private fun like(full: TextRequest, text: String): TextRequest = styled(text, full.size, full.weight, full.spans.isNotEmpty())

    private fun literal(c: Rgba, alpha: Int): ColorRef = ColorRef.Literal(faded(c, alpha))

    /**
     * A label's colour: its slot's `cScaleLabel`, or on a tile with no fill (the root's transparent
     * slot: a top-level leaf, or a name the fill scale cycles back to) `titleColor`, the canvas's text
     * colour, where Mermaid keeps `cScaleLabel` (dark ink on a dark canvas).
     */
    private fun labelColor(fill: ColorRef?, slot: Int): ColorRef = if (fill == null) ColorRef.Token(Tokens.TITLE_COLOR) else ColorRef.Token(label(slot))

    /**
     * Each of [pending]'s names cut to the longest start that, with `...`, is no wider than its room
     * (Mermaid's loop, found by halving: a batch a round), or `...` alone, or nothing. The measuring
     * rounds, or null when the control says stop.
     */
    private fun cutNames(
        pending: List<Int>,
        requests: List<TextRequest>,
        labelAt: IntArray,
        avail: DoubleArray,
        out: Array<String?>,
        measurer: TextMeasurer,
        control: Control,
    ): Int? {
        val lo = IntArray(pending.size)
        val hi = IntArray(pending.size)
        for (j in pending.indices) {
            lo[j] = 0
            hi[j] = requests[labelAt[pending[j]]].text.length - 1
        }
        var rounds = 0
        while (true) {
            val batch = ArrayList<TextRequest>()
            val which = ArrayList<Int>()
            val mids = ArrayList<Int>()
            for (j in pending.indices) {
                if (lo[j] >= hi[j]) continue
                val full = requests[labelAt[pending[j]]]
                val mid = cutAt(full.text, (lo[j] + hi[j] + 1) / 2)
                if (mid <= lo[j]) {
                    hi[j] = lo[j]
                    continue
                }
                batch.add(like(full, full.text.substring(0, mid) + ELLIPSIS))
                which.add(j)
                mids.add(mid)
            }
            if (batch.isEmpty()) break
            if (!control.charge(batch.size.toLong())) return null
            val m = Planner.measureOnce(measurer, batch) ?: throw MeasurerFailed()
            rounds++
            for (b in batch.indices) {
                val j = which[b]
                if (m[b].width <= avail[pending[j]]) lo[j] = mids[b] else hi[j] = mids[b] - 1
            }
        }
        // `...` alone where no start fits: shown when it fits.
        val alone = ArrayList<TextRequest>()
        val aloneOf = ArrayList<Int>()
        for (j in pending.indices) {
            val full = requests[labelAt[pending[j]]]
            if (lo[j] > 0) {
                out[pending[j]] = full.text.substring(0, lo[j]) + ELLIPSIS
            } else {
                alone.add(like(full, ELLIPSIS))
                aloneOf.add(j)
            }
        }
        if (alone.isNotEmpty()) {
            if (!control.charge(alone.size.toLong())) return null
            val m = Planner.measureOnce(measurer, alone) ?: throw MeasurerFailed()
            rounds++
            for (b in alone.indices) {
                val i = pending[aloneOf[b]]
                out[i] = if (m[b].width <= avail[i]) ELLIPSIS else ""
            }
        }
        return rounds
    }

    /** [k], or one less where [k] would split a surrogate pair of [s]. */
    private fun cutAt(s: String, k: Int): Int = if (k > 0 && k < s.length && Character.isHighSurrogate(s[k - 1]) && Character.isLowSurrogate(s[k])) k - 1 else k

    /**
     * [EstimatedSize.of] for [model]: Mermaid's view box for the tiles as laid out (as authored, or for
     * the width class), with the title an average 0.6 em a character.
     */
    fun estimate(model: TreemapModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize {
        if (model.isEmpty) return EstimatedSize.ZERO
        val (frame, layout) = frame(model, viewport, policy)
        val title = model.drawnTitle ?: ""
        val b = viewBox(layout, frame.width, title, title.length.toDouble() * TITLE_SIZE * 0.6, TITLE_SIZE * 1.25)
        val pad = model.settings.diagramPadding
        return EstimatedSize(b[2] - b[0] + 2.0 * pad, b[3] - b[1] + 2.0 * pad)
    }
}

/**
 * What Mermaid's treemap renderer draws in which order and colour slot, for [layout] of [model]: the
 * [sections] (nodes with children, breadth first, the hidden root first), the [leaves] (d3's order), and
 * each node's [fill] slot (0 for `transparent`, k + 1 for `cScale<k>`: a section's by its name, a leaf's
 * its parent's) and [label] slot (`cScaleLabel<k>`, by its own name). The slots are d3's ordinal
 * scales: a slot per name in the order first asked (the sections' fills, then the sections' labels, then
 * the leaves'), cycling.
 */
internal class TreemapColors(model: TreemapModel, layout: TreemapLayout) {
    val sections: IntArray
    val leaves: IntArray = layout.leaves()
    val fill = IntArray(layout.count)
    val label = IntArray(layout.count)

    init {
        var n = 0
        val order = layout.breadthFirst()
        for (i in order) if (layout.hasChildren(i)) n++
        sections = IntArray(n)
        n = 0
        for (i in order) if (layout.hasChildren(i)) sections[n++] = i
        val fills = Slots(TreemapScene.SLOTS + 1)
        for (i in sections) fill[i] = fills.of(TreemapScene.nameOf(model, i))
        for (i in leaves) {
            val p = layout.parent[i]
            fill[i] = if (p >= 0) fill[p] else fills.of(TreemapScene.nameOf(model, i))
        }
        val labels = Slots(TreemapScene.SLOTS)
        for (i in sections) if (i != 0) label[i] = labels.of(TreemapScene.nameOf(model, i))
        for (i in leaves) label[i] = labels.of(TreemapScene.nameOf(model, i))
    }

    /** A d3 ordinal scale's domain: a slot per name, in the order first asked, modulo [size]. */
    private class Slots(private val size: Int) {
        private val seen = HashMap<String, Int>() // lookup only, never iterated

        fun of(name: String): Int {
            val k = seen[name] ?: seen.size.also { seen[name] = it }
            return k % size
        }
    }
}

/**
 * Mermaid's treemap value text: `valueFormat` (`,` when empty) as its renderer reads it: `$0,0` is `$`
 * then `,`; another that starts with `$` and holds a `,` is `$` then `,` with its first `.digits`; one
 * that starts with `$` is `$` then the rest; anything else d3's own. Where d3 cannot read the
 * specifier, Mermaid formats with `,`.
 */
internal class TreemapValues private constructor(private val dollar: Boolean, private val format: D3Format) {
    /** [value] as Mermaid writes it. */
    fun text(value: Double): String = (if (dollar) "$" else "") + format.format(value)

    internal companion object {
        fun of(spec: String): TreemapValues = read(spec) ?: TreemapValues(false, D3Format.parse(",")!!)

        /**
         * Why merfolk does not format with [spec] as written (d3 cannot read what Mermaid hands it), for
         * an `MF2008` information; null when it does. After a `$` the rest is formatted as each value is
         * drawn, outside Mermaid's `try`, so its render fails there.
         */
        fun problem(spec: String): String? {
            if (read(spec) != null) return null
            return if (spec.startsWith("$")) {
                "d3 cannot read '${spec.substring(1)}' as a format, so Mermaid's render fails; merfolk formats the values with ','"
            } else {
                "d3 cannot read '$spec' as a format, so Mermaid formats the values with ','"
            }
        }

        private fun read(spec: String): TreemapValues? {
            val s = if (spec.isEmpty()) "," else spec
            if (s == "$0,0") return D3Format.parse(",")?.let { TreemapValues(true, it) }
            if (s.startsWith("$") && s.indexOf(',') >= 0) {
                // `/\.\d+/`: the first point followed by digits, with all of them.
                var precision = ""
                var i = s.indexOf('.')
                while (i >= 0) {
                    var e = i + 1
                    while (e < s.length && s[e] in '0'..'9') e++
                    if (e > i + 1) {
                        precision = s.substring(i, e)
                        break
                    }
                    i = s.indexOf('.', i + 1)
                }
                return D3Format.parse(",$precision")?.let { TreemapValues(true, it) }
            }
            if (s.startsWith("$")) return D3Format.parse(s.substring(1))?.let { TreemapValues(true, it) }
            return D3Format.parse(s)?.let { TreemapValues(false, it) }
        }
    }
}
