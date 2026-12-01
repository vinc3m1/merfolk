package com.makeramen.merfolk.core

// The Sankey diagram's scene: internal. Port changes line by line to SankeyScene.swift. Arithmetic
// only (tools/check-float-ops.sh).
//
// As authored, what Mermaid 12.2.0's sankeyRenderer.ts draws (MIT, Copyright (c) 2014 - 2022 Knut
// Sveidqvist; see THIRD_PARTY_NOTICES.md): d3-sankey's layout ([SankeyLayout]) in the `width` ×
// `height` extent with `nodePadding` 15 larger when values are shown; each node a `nodeWidth` wide
// rectangle in its colour (`nodeColors`, else d3's Tableau 10 scheme in the order nodes take one); its
// label 14 points, 6 beside it (legacy: right of a node in the left half, else left; outlined: left of
// a node in a column before the one with the most flow, else right), its baseline at the node's middle
// with the value shown, else 0.35 em below it; each link d3's horizontal link (a cubic from the
// source's right edge to the target's left edge, its control points halfway across), stroked at
// least 1 wide at half opacity in the link colour mode: a gradient from the source's colour to the
// target's, the source's, the target's, or one colour. Nodes are drawn first, then labels, then links,
// as Mermaid appends them. The canvas is the box of everything drawn, as Mermaid's view box is.
//
// Text is drawn as SVG lays it out: the label `name\nvalue` reads as one line, `name value`.
//
// Adaptive, for a bounded width the chart does not fit at readable size (14-point labels): the
// drawing is as wide as the width class, every label right of its node and wrapped at the room before
// the next column (the last column's labels past the chart, its extent narrowed so they have the same
// room), the gap between nodes as tall as the tallest label, and the chart taller to keep half of its
// height for the flows (Adaptations.FIT_CHART). A room under 40 points or a word wider than its room
// keeps the chart as authored, for the view to pan.

internal object SankeyScene {
    const val LABEL_SIZE = 14.0
    private const val LABEL_GAP = 6.0
    private const val VALUE_PADDING = 15.0
    private const val BASELINE_SHIFT = 0.35

    /** Fitted, the narrowest room a label may wrap in. */
    private const val MIN_ROOM = 40.0
    private const val LABEL_CLEARANCE = 4.0

    /** The outlined label's halo: Mermaid's 4-point `mainBkg` stroke behind the text, as a patch. */
    private const val HALO = 2.0

    /** Links at Mermaid's `stroke-opacity: 0.5`. */
    private const val LINK_ALPHA = 128

    const val TEXT = "textColor"

    /** Node colour slot [k] (0 to 9): merfolk's tokens for d3's `schemeTableau10`. */
    fun nodeColor(k: Int): String = "sankeyNode$k"

    /** A link in slot [k]'s colour at half opacity, derived from [nodeColor]. */
    fun linkColor(k: Int): String = "sankeyLink[$k]"

    /** d3's `schemeTableau10`, which Mermaid's renderer colours nodes with in every theme. */
    private val TABLEAU10 = arrayOf(
        Rgba(0x4e, 0x79, 0xa7, 0xff), Rgba(0xf2, 0x8e, 0x2c, 0xff), Rgba(0xe1, 0x57, 0x59, 0xff), Rgba(0x76, 0xb7, 0xb2, 0xff),
        Rgba(0x59, 0xa1, 0x4f, 0xff), Rgba(0xed, 0xc9, 0x49, 0xff), Rgba(0xaf, 0x7a, 0xa1, 0xff), Rgba(0xff, 0x9d, 0xa7, 0xff),
        Rgba(0x9c, 0x75, 0x5f, 0xff), Rgba(0xba, 0xb0, 0xab, 0xff),
    )
    private const val SLOTS = 10

    /** [NodeColor.slot] for a `nodeColors` colour, and for `nodeColors` text that is not a colour. */
    private const val LITERAL = -1
    private const val UNPAINTED = -2

    /** What SVG paints where a colour is not one: a gradient stop black, a stroke nothing. */
    private val BLACK = Rgba(0, 0, 0, 0xff)
    private val NO_PAINT = Rgba(0, 0, 0, 0)

    /** A link that would close a loop, which d3-sankey cannot lay out: left out, with this warning. */
    val CIRCULAR_LINK: DiagnosticCode get() = DiagnosticCode.family("MF2681")

    /** [theme]'s palette for [dark] with the Sankey tokens added, resolved with [source] overrides. */
    fun palette(theme: Theme, dark: Boolean, source: List<ThemeOverride>, control: Control): Palette {
        val base = if (dark) theme.dark else theme.light
        val resolved = ThemeResolver.forScene(dark, source, control)
        val entries = ArrayList<PaletteEntry>(base.entries.size + 1 + 2 * SLOTS)
        for (e in base.entries) entries.add(PaletteEntry(e.name, resolved.color(e.name) ?: e.color))
        entries.add(PaletteEntry(TEXT, resolved.color(TEXT) ?: Rgba(0, 0, 0, 0xff)))
        for (k in 0 until SLOTS) entries.add(PaletteEntry(nodeColor(k), resolved.color(nodeColor(k)) ?: TABLEAU10[k]))
        val p = Palette(entries)
        entries.addAll(derived(resolved, p))
        return Palette(entries)
    }

    /**
     * The tokens a Sankey scene derives from others: each slot's link colour, its node colour at half
     * opacity. [ResolvedColors.scenePalette] derives them again when a view resolves host colours.
     */
    fun derived(resolved: ResolvedColors, base: Palette): List<PaletteEntry> {
        if (base.color(nodeColor(0)) == null) return emptyList()
        val entries = ArrayList<PaletteEntry>(SLOTS)
        for (k in 0 until SLOTS) {
            val c = resolved.color(nodeColor(k)) ?: base.color(nodeColor(k)) ?: TABLEAU10[k]
            entries.add(PaletteEntry(linkColor(k), faded(c)))
        }
        return entries
    }

    private fun faded(c: Rgba): Rgba = Rgba(c.red, c.green, c.blue, (c.alpha * LINK_ALPHA + 127) / 255)

    private class MeasurerFailed : RuntimeException()

    fun scene(model: SankeyModel, measurer: TextMeasurer, theme: Theme, control: Control, viewport: Viewport, policy: LayoutPolicy): SceneResult {
        val kept = keptLinks(model, control) ?: return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        var scene: Scene?
        try {
            scene = build(model, kept, measurer, false, theme, control, viewport, policy)
        } catch (e: MeasurerFailed) {
            scene = try {
                build(model, kept, TestTextMeasurer(), true, theme, control, viewport, policy)
            } catch (e: MeasurerFailed) {
                return SceneResult(null, listOf(Merfolk.tooLargeToLayOutDiagnostic()))
            }
        }
        if (control.stopReason != null || scene == null) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        val diagnostics = ArrayList<Diagnostic>()
        for (k in model.links.indices) {
            if (kept[k]) continue
            val l = model.links[k]
            val s = model.nodes[l.source].id
            val t = model.nodes[l.target].id
            val what = if (l.source == l.target) "The link from '$s' to itself" else "The link from '$s' to '$t'"
            diagnostics.add(
                Diagnostic(
                    CIRCULAR_LINK, Severity.WARNING,
                    "$what closes a loop, which Mermaid's layout (d3-sankey) cannot draw; merfolk leaves it out", l.range,
                ),
            )
        }
        return SceneResult(scene, diagnostics)
    }

    /**
     * Which links are drawn: each in record order unless it would close a loop with those kept before
     * it (a link to its own source, or to a node that already reaches its source). Null when [control]
     * says stop.
     */
    fun keptLinks(model: SankeyModel, control: Control): BooleanArray? {
        val n = model.nodes.size
        val kept = BooleanArray(model.links.size)
        val out = Array(n) { IntList() }
        val seen = IntArray(n)
        var mark = 0
        val stack = IntList()
        for (k in model.links.indices) {
            val l = model.links[k]
            if (l.source == l.target) continue
            // Does the target already reach the source?
            mark++
            stack.clear()
            stack.add(l.target)
            seen[l.target] = mark
            var loop = false
            var work = 1L
            while (stack.size > 0 && !loop) {
                val i = stack.removeLast()
                for (q in 0 until out[i].size) {
                    val j = out[i][q]
                    work++
                    if (j == l.source) {
                        loop = true
                        break
                    }
                    if (seen[j] != mark) {
                        seen[j] = mark
                        stack.add(j)
                    }
                }
            }
            if (!control.charge(work)) return null
            if (loop) continue
            kept[k] = true
            out[l.source].add(l.target)
        }
        return kept
    }

    /** A growable list of ints. */
    private class IntList {
        private var items = IntArray(4)
        var size = 0
            private set

        operator fun get(i: Int): Int = items[i]

        fun add(v: Int) {
            if (size == items.size) items = items.copyOf(size * 2)
            items[size++] = v
        }

        fun removeLast(): Int = items[--size]

        fun clear() {
            size = 0
        }
    }

    /**
     * The layout of [model]'s kept links in a [width] × [height] extent with node gap [padding],
     * charging [control] as it sorts; null when [control] says stop.
     */
    private fun layout(model: SankeyModel, kept: BooleanArray, width: Double, height: Double, padding: Double, control: Control): Laid? {
        var count = 0
        for (b in kept) if (b) count++
        val src = IntArray(count)
        val tgt = IntArray(count)
        val value = DoubleArray(count)
        val index = IntArray(count)
        var j = 0
        for (k in model.links.indices) {
            if (!kept[k]) continue
            val l = model.links[k]
            src[j] = l.source
            tgt[j] = l.target
            value[j] = l.value
            index[j] = k
            j++
        }
        val s = model.settings
        val layout = SankeyLayout(model.nodes.size, src, tgt, value, s.alignment, s.nodeWidth, padding, 0.0, 0.0, width, height, control)
        if (!layout.run()) return null
        return Laid(layout, index)
    }

    /** A layout and, for each of its links, the model's link index. */
    private class Laid(val layout: SankeyLayout, val modelLink: IntArray)

    /** Whether node [i]'s label goes right of it (`start`), else left (`end`); fitted, always right. */
    private fun labelRight(model: SankeyModel, l: SankeyLayout, i: Int, width: Double, central: Int, fitted: Boolean): Boolean {
        if (fitted) return true
        if (model.settings.labelStyle == SankeyLabelStyle.OUTLINED) return l.layer[i] >= central
        return l.nx0[i] < width / 2.0
    }

    /** findCentralNodeLayer: the layer of the first node with the most flow (0 when none has any). */
    private fun centralLayer(l: SankeyLayout, n: Int): Int {
        var most = 0.0
        var layer = 0
        for (i in 0 until n) {
            val v = l.nodeValue[i]
            if (v > most) {
                most = v
                layer = l.layer[i]
            }
        }
        return layer
    }

    /**
     * A node's label text as SVG shows it: its name, then its value when values are shown, between
     * [prefix] and [suffix] (the settings' own, their white space runs joined): read only as far as a
     * [TextRequest] keeps it, since the two are on every node's label and may each be as long as the
     * source.
     */
    fun labelText(model: SankeyModel, value: Double, name: String, prefix: String, suffix: String): String {
        val s = model.settings
        if (!s.showValues) return LabelText.displayText(name)
        return CutDisplayText().add(name).add("\n").add(prefix).add(valueText(value)).add(suffix).text()
    }

    /** JavaScript's `round(value * 100) / 100` as String() writes it (Mermaid's label value). */
    fun valueText(value: Double): String = JsNumber.string(Js.round(value * 100.0) / 100.0)

    private fun build(
        model: SankeyModel,
        kept: BooleanArray,
        measurer: TextMeasurer,
        fallback: Boolean,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
    ): Scene? {
        val s = model.settings
        val n = model.nodes.size
        if (!control.charge(n.toLong() + model.links.size.toLong() * SankeyLayout.ITERATIONS + 8)) return null
        val padding = s.nodePadding + (if (s.showValues) VALUE_PADDING else 0.0)
        var laid = layout(model, kept, s.width, s.height, padding, control) ?: return null
        var l = laid.layout
        var central = centralLayer(l, n)
        val texts = ArrayList<String>(n)
        val prefix = LabelText.joinedSpace(s.prefix)
        val suffix = LabelText.joinedSpace(s.suffix)
        var requests = ArrayList<TextRequest>(n)
        // A check a node: each label reads the prefix and suffix, as far as the label limit.
        for (i in 0 until n) {
            if (!control.charge(0)) return null
            val t = labelText(model, l.nodeValue[i], model.nodes[i].id, prefix, suffix)
            texts.add(t)
            requests.add(TextRequest(t, LABEL_SIZE))
        }
        var measured = Planner.measureOnce(measurer, requests) ?: throw MeasurerFailed()
        var rounds = 1
        var width = s.width
        var fitted = false

        // As authored, how wide the drawing is: does it fit the width class at readable size?
        val budget = viewport.budget(LABEL_SIZE)
        var placed = place(model, l, measured, requests, width, central, false)
        val authoredWidth = placed.maxX - placed.minX
        if (policy == LayoutPolicy.ADAPTIVE && budget != Double.POSITIVE_INFINITY && authoredWidth > budget && n > 0) {
            val w = viewport.widthClass.floor
            val again = BooleanArray(1)
            val fit = fit(model, kept, measurer, texts, w, padding, again, control)
            if (control.stopReason != null) return null
            if (again[0]) rounds++
            if (fit != null) {
                laid = fit.laid
                l = laid.layout
                central = centralLayer(l, n)
                requests = fit.requests
                measured = fit.measured
                width = w
                fitted = true
                placed = place(model, l, measured, requests, width, central, true)
            }
        }
        if (!control.charge(n.toLong() + model.links.size.toLong())) return null

        // The canvas: the box of everything drawn, its top-left corner at the origin.
        val ox = -placed.minX
        val oy = -placed.minY
        val sceneWidth = placed.maxX - placed.minX
        val sceneHeight = placed.maxY - placed.minY

        val nodeOps = ArrayList<DrawOp>(n)
        val labelOps = ArrayList<DrawOp>(n)
        val linkOps = ArrayList<DrawOp>(l.linkWidth.size)
        val nodeElements = arrayOfNulls<SceneElement>(n)
        val linkElements = arrayOfNulls<SceneElement>(model.links.size)
        val colors = nodeColors(model, theme.sources)
        for (i in 0 until n) {
            val x = l.nx0[i] + ox
            val y = l.ny0[i] + oy
            val w = l.nx1[i] - l.nx0[i]
            val h = l.ny1[i] - l.ny0[i]
            if (!(x.isFinite() && y.isFinite() && w.isFinite() && h.isFinite())) continue
            val node = model.nodes[i]
            if (w > 0.0 && h > 0.0) nodeOps.add(DrawOp.Group(node.elementId, listOf(DrawOp.Rect(x, y, w, h, 0.0, colors[i].color, null))))
            val label = placed.labels[i]
            var labelBox: Box? = null
            if (label != null && texts[i].isNotEmpty()) {
                val moved = moved(label, ox, oy)
                labelBox = moved.box
                val ops: List<DrawOp>
                if (s.labelStyle == SankeyLabelStyle.OUTLINED) {
                    ops = SceneText.withBackground(moved, ColorRef.Token(Tokens.MAIN_BKG), HALO, 0.0, HALO)
                    labelBox = SceneText.backgroundBox(moved, HALO, 0.0)
                } else {
                    ops = listOf(moved)
                }
                labelOps.add(DrawOp.Group(node.elementId, ops))
            }
            val rect = Box(x, y, if (w > 0.0) w else 0.0, if (h > 0.0) h else 0.0)
            val bounds = if (labelBox == null) rect else Boxes.union(rect, labelBox)
            // Cut as a label is: the prefix and suffix are on every node's and link's.
            val spoken = CutText().add(node.id).add(", ").add(s.prefix).add(valueText(l.nodeValue[i])).add(s.suffix)
            if (!spoken.charge(control)) return null
            nodeElements[i] = SceneElement(node.elementId, ElementKind.NODE, bounds, HitShape.RoundedRect(rect, 0.0), labelBox, spoken.text(), 0, null, node.range)
        }
        for (j in laid.modelLink.indices) {
            val k = laid.modelLink[j]
            val link = model.links[k]
            val sx = l.nx1[link.source] + ox
            val tx = l.nx0[link.target] + ox
            val y0 = l.linkY0[j] + oy
            val y1 = l.linkY1[j] + oy
            val lw = l.linkWidth[j]
            val strokeWidth = if (lw > 1.0) lw else 1.0
            if (!(sx.isFinite() && tx.isFinite() && y0.isFinite() && y1.isFinite() && strokeWidth.isFinite())) continue
            val mid = (sx + tx) / 2.0
            val path = listOf(PathCommand.MoveTo(sx, y0), PathCommand.CubicTo(mid, y0, mid, y1, tx, y1))
            linkOps.add(DrawOp.Group(link.elementId, listOf(DrawOp.Path(path, null, linkStroke(model, link, colors, sx, tx, strokeWidth)))))
            val half = strokeWidth / 2.0
            val top = (if (y0 < y1) y0 else y1) - half
            val bottom = (if (y0 > y1) y0 else y1) + half
            val bounds = Box(if (sx < tx) sx else tx, top, if (tx > sx) tx - sx else sx - tx, bottom - top)
            val points = ArrayList<Point>(HIT_SAMPLES + 1)
            for (q in 0..HIT_SAMPLES) {
                val t = q.toDouble() / HIT_SAMPLES.toDouble()
                val u = 1.0 - t
                val a = u * u * u
                val b = 3.0 * u * u * t
                val c = 3.0 * u * t * t
                val d = t * t * t
                points.add(Point(a * sx + b * mid + c * mid + d * tx, a * y0 + b * y0 + c * y1 + d * y1))
            }
            val spoken = CutText().add(model.nodes[link.source].id).add(" to ").add(model.nodes[link.target].id).add(", ").add(s.prefix)
                .add(valueText(link.value)).add(s.suffix)
            if (!spoken.charge(control)) return null
            linkElements[k] = SceneElement(link.elementId, ElementKind.EDGE, bounds, HitShape.Polyline(points, half), null, spoken.text(), 0, null, link.range)
        }

        // Reading order: column by column, top to bottom, each node followed by the links leaving it
        // in the order they leave (top to bottom).
        val order = IntArray(n) { it }
        val layers = l.layer
        val tops = l.ny0
        StableSort.sort(order, 0, order.size) { a, b ->
            if (layers[a] != layers[b]) layers[a] - layers[b] else SankeyLayout.order(tops[a] - tops[b], 0)
        }
        var next = 0
        val nodeOrder = IntArray(n)
        val linkOrder = IntArray(model.links.size) { -1 }
        for (i in order) {
            nodeOrder[i] = next++
            for (j in l.sourceLinks[i]) linkOrder[laid.modelLink[j]] = next++
        }
        val elements = ArrayList<SceneElement>(n + model.links.size)
        for (i in 0 until n) {
            val e = nodeElements[i] ?: continue
            elements.add(withOrder(e, nodeOrder[i]))
        }
        for (k in model.links.indices) {
            val e = linkElements[k] ?: continue
            elements.add(withOrder(e, linkOrder[k]))
        }

        val ops = ArrayList<DrawOp>(nodeOps.size + labelOps.size + linkOps.size)
        ops.addAll(nodeOps)
        ops.addAll(labelOps)
        ops.addAll(linkOps)

        val source = ArrayList<ThemeOverride>(model.themeVariables.size)
        for (v in theme.sources.variables(model.themeVariables)) source.add(ThemeOverride(v.name, v.value, v.range))
        val light = palette(theme, false, source, control)
        val dark = palette(theme, true, source, control)
        val widthClass = if (policy == LayoutPolicy.ADAPTIVE) viewport.widthClass else WidthClass.UNBOUNDED
        val fits = !viewport.widthClass.isBounded || sceneWidth <= budget
        val fitScale = if (viewport.widthClass.isBounded && sceneWidth > viewport.widthClass.floor) viewport.widthClass.floor / sceneWidth else 1.0
        val report = AdaptationReport(
            if (fitted) listOf(Adaptations.FIT_CHART) else emptyList(), fallback, policy, widthClass, null, null, 0, fits,
            LABEL_SIZE * fitScale, rounds, if (fitted) 2 else 1, AdaptationDecision.NONE,
        )
        return Scene(sceneWidth, sceneHeight, light, dark, ops, elements, report, model.frontmatterTitle, null, source)
    }

    private const val HIT_SAMPLES = 16

    private fun withOrder(e: SceneElement, order: Int): SceneElement =
        SceneElement(e.id, e.kind, e.bounds, e.hitShape, e.labelBounds, e.accessibilityLabel, order, e.parent, e.sourceRange)

    /** A node's colour and its Tableau 10 slot ([LITERAL] for a literal, [UNPAINTED] for text SVG cannot paint). */
    private class NodeColor(val color: ColorRef, val slot: Int)

    /**
     * Each node's colour: its `nodeColors` colour (as a literal), else the next Tableau 10 slot (only
     * nodes without one take a slot), with the slot. A `nodeColors` text that is not a colour takes no
     * slot either (Mermaid's lookup finds it) and SVG ignores it as a fill: the rectangle inherits the
     * diagram's fill, the text colour.
     */
    private fun nodeColors(model: SankeyModel, sources: SourceFilter): Array<NodeColor> {
        var slot = 0
        val out = ArrayList<NodeColor>(model.nodes.size)
        for (node in model.nodes) {
            // A colour the host's [sources] drop: as a node without one.
            val written = if (sources.keepsElementColors) model.settings.colorOf(node.id) else null
            val custom = if (written == null) null else ThemeColor.parseOverride(written)
            if (custom != null) {
                out.add(NodeColor(ColorRef.Literal(custom.toRgba()), LITERAL))
            } else if (written != null) {
                out.add(NodeColor(ColorRef.Token(TEXT), UNPAINTED))
            } else {
                out.add(NodeColor(ColorRef.Token(nodeColor(slot % SLOTS)), slot % SLOTS))
                slot++
            }
        }
        return out.toTypedArray()
    }

    /**
     * A node colour at the links' half opacity, as a gradient's stop ([stop]) or a stroke takes it.
     * For a node SVG cannot paint: a stop's colour falls back to black (`stop-color` is not
     * inherited), a stroke to none (nothing above the links sets one).
     */
    private fun linkPaint(c: NodeColor, stop: Boolean): ColorRef {
        if (c.slot == UNPAINTED) return ColorRef.Literal(if (stop) faded(BLACK) else NO_PAINT)
        val color = c.color
        return if (color is ColorRef.Literal) ColorRef.Literal(faded(color.color)) else ColorRef.Token(linkColor(c.slot))
    }

    private fun linkStroke(model: SankeyModel, link: SankeyLink, colors: Array<NodeColor>, sx: Double, tx: Double, width: Double): Stroke {
        val source = colors[link.source]
        val target = colors[link.target]
        return when (val mode = model.settings.linkColor) {
            "gradient" -> {
                val from = linkPaint(source, true)
                Stroke(from, width, emptyList(), StrokeGradient(sx, 0.0, tx, 0.0, from, linkPaint(target, true)))
            }
            "source" -> Stroke(linkPaint(source, false), width, emptyList())
            "target" -> Stroke(linkPaint(target, false), width, emptyList())
            else -> {
                // Any other text is the stroke itself: a colour, or text SVG ignores (no stroke).
                val c = ThemeColor.parseOverride(mode)
                Stroke(ColorRef.Literal(if (c == null) NO_PAINT else faded(c.toRgba())), width, emptyList())
            }
        }
    }

    /** The labels placed (in layout coordinates) and the box of everything drawn. */
    private class Placed(val labels: Array<DrawOp.Text?>, val minX: Double, val minY: Double, val maxX: Double, val maxY: Double)

    private fun place(
        model: SankeyModel,
        l: SankeyLayout,
        measured: List<TextMeasurement>,
        requests: List<TextRequest>,
        width: Double,
        central: Int,
        fitted: Boolean,
    ): Placed {
        val n = model.nodes.size
        val s = model.settings
        val labels = arrayOfNulls<DrawOp.Text>(n)
        var minX = Double.POSITIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        fun take(x0: Double, y0: Double, x1: Double, y1: Double) {
            if (!(x0.isFinite() && y0.isFinite() && x1.isFinite() && y1.isFinite())) return
            if (x0 < minX) minX = x0
            if (y0 < minY) minY = y0
            if (x1 > maxX) maxX = x1
            if (y1 > maxY) maxY = y1
        }
        for (i in 0 until n) {
            take(l.nx0[i], l.ny0[i], l.nx1[i], l.ny1[i])
            val m = measured[i]
            if (requests[i].text.isEmpty()) continue
            val right = labelRight(model, l, i, width, central, fitted)
            val x = if (right) l.nx1[i] + LABEL_GAP else l.nx0[i] - LABEL_GAP
            val cy = (l.ny1[i] + l.ny0[i]) / 2.0
            val left = if (right) x else x - m.width
            val top = if (fitted) {
                cy - m.height / 2.0
            } else {
                val baseline = cy + (if (s.showValues) 0.0 else BASELINE_SHIFT * LABEL_SIZE)
                baseline - (if (m.lines.isEmpty()) 0.0 else m.lines[0].baseline)
            }
            val op = SceneText.placed(requests[i], m, left, top, m.width, if (right) TextAlign.LEFT else TextAlign.RIGHT, ColorRef.Token(TEXT))
            labels[i] = op
            take(op.box.x, op.box.y, op.box.x + op.box.width, op.box.y + op.box.height)
            if (s.labelStyle == SankeyLabelStyle.OUTLINED) take(op.box.x - HALO, op.box.y, op.box.x + op.box.width + HALO, op.box.y + op.box.height)
        }
        for (j in l.linkWidth.indices) {
            val w = if (l.linkWidth[j] > 1.0) l.linkWidth[j] else 1.0
            val half = w / 2.0
            val a = l.linkY0[j]
            val b = l.linkY1[j]
            take(l.nx1[l.linkSource[j]], (if (a < b) a else b) - half, l.nx0[l.linkTarget[j]], (if (a > b) a else b) + half)
        }
        if (minX == Double.POSITIVE_INFINITY) return Placed(labels, 0.0, 0.0, 0.0, 0.0)
        return Placed(labels, minX, minY, maxX, maxY)
    }

    /** [t] moved by ([dx], [dy]). */
    private fun moved(t: DrawOp.Text, dx: Double, dy: Double): DrawOp.Text {
        val b = t.box
        val lines = ArrayList<TextLine>(t.lines.size)
        for (line in t.lines) lines.add(TextLine(line.start, line.end, line.x + dx, line.baseline + dy, line.width, line.rtl, line.hyphen))
        return DrawOp.Text(t.text, t.size, t.weight, t.color, Box(b.x + dx, b.y + dy, b.width, b.height), lines, t.spans, t.direction)
    }

    /** A fitted layout, its label requests (wrapped) and their measures. */
    private class Fit(val laid: Laid, val requests: ArrayList<TextRequest>, val measured: List<TextMeasurement>)

    /**
     * The chart fitted to [width] points: every label right of its node, wrapped at the room before the
     * next column (the last column's before the canvas's edge, the chart's extent narrowed to leave it
     * as much), the node gap as tall as the tallest label and the chart tall enough for the gaps to take
     * at most half of its most crowded column. Null when the room is under [MIN_ROOM] or a label does
     * not fit it, or when [control] says stop.
     */
    private fun fit(
        model: SankeyModel,
        kept: BooleanArray,
        measurer: TextMeasurer,
        texts: List<String>,
        width: Double,
        padding: Double,
        measuredAgain: BooleanArray,
        control: Control,
    ): Fit? {
        val s = model.settings
        val n = model.nodes.size
        // The number of columns depends only on the links: a first layout gives it.
        val first = (layout(model, kept, width, s.height, padding, control) ?: return null).layout
        val columns = first.columns.size
        // Every label right of its column, the last column's past the chart, all rooms the same: the
        // chart's extent leaves the last column's labels as much room as a gap leaves the others.
        val step = (width + LABEL_GAP) / columns.toDouble()
        val extent = if (columns > 1) width + LABEL_GAP - step + s.nodeWidth else s.nodeWidth
        val room = if (columns > 1) step - s.nodeWidth - LABEL_GAP * 2.0 else width - s.nodeWidth - LABEL_GAP * 2.0
        if (room < MIN_ROOM || extent > width) return null
        val requests = ArrayList<TextRequest>(n)
        for (i in 0 until n) {
            if (!control.charge(0)) return null
            requests.add(TextRequest(texts[i], LABEL_SIZE, room))
        }
        val measured = Planner.measureOnce(measurer, requests) ?: throw MeasurerFailed()
        measuredAgain[0] = true
        var tallest = 0.0
        for (i in 0 until n) {
            if (texts[i].isEmpty()) continue
            if (measured[i].width > requests[i].maxWidth) return null
            if (measured[i].height > tallest) tallest = measured[i].height
        }
        val fittedPadding = if (tallest + LABEL_CLEARANCE > padding) tallest + LABEL_CLEARANCE else padding
        var crowded = 1
        for (c in first.columns) if (c.size > crowded) crowded = c.size
        val needed = 2.0 * (crowded - 1).toDouble() * fittedPadding
        val height = if (needed > s.height) needed else s.height
        return Fit(layout(model, kept, extent, height, fittedPadding, control) ?: return null, requests, measured)
    }

    /**
     * [EstimatedSize.of] for [model]: the scene's size with each label counted by the test measurer,
     * fitted as the scene would be.
     */
    fun estimate(model: SankeyModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize {
        if (model.isEmpty) return EstimatedSize.ZERO
        val control = Control()
        val kept = keptLinks(model, control) ?: return EstimatedSize.ZERO
        val scene = build(model, kept, TestTextMeasurer(), false, Theme.NEO_LITE, control, viewport, policy) ?: return EstimatedSize.ZERO
        return EstimatedSize(scene.width, scene.height)
    }
}
