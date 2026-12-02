package com.makeramen.merfolk.core

// The block diagram's scene: internal. Port changes line by line to BlockScene.swift. Arithmetic and
// sqrt only (tools/check-float-ops.sh).
//
// What Mermaid 12.2.0's block renderer draws (diagrams/block/blockRenderer.ts and renderHelpers.ts,
// MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md): every block of the
// hierarchy but the spaces, in order (a composite before what is in it), each its shape
// (BlockShapes) at the size and place the grid layout gave it (BlockLayout); then each edge whose
// ends have sizes: d3's basis curve from one centre through the point halfway to the other, each end cut at its outline by the
// shape's intersect function (unless an end has none, as a block only the database holds), with the
// marker Mermaid's `pointEnd`, `circleEnd` or `crossEnd` at each end (the line stopping 4 short of a
// point, markerOffsets); its label centred halfway between the centres on the edge label background.
// The canvas is everything drawn and 5 around it, as Mermaid's view box is.
//
// Colours are neo-lite's, as Mermaid's redux themes and the neo look paint a block diagram: blocks
// `mainBkg` with a `nodeBorder` outline 2 wide and the hard shadow, labels `nodeTextColor`;
// composites their palette slot (`bkgColorArray`, `borderColorArray`, by declaration order) with a 1
// wide outline; edges `lineColor`, 2 wide, 3.5 thick (`==`), dotted 2 on 2 (`.-`). A block's
// `classDef` classes and then its `style` apply over these, as Mermaid's compileStyles merges them.
//
// Adaptive, for a bounded width the authored grid does not fit at readable size: every grid is laid
// out at most k columns wide (spans cut to k), for the largest k that fits, down to one column
// (Adaptations.REFLOW_COLUMNS). Each block keeps to its cell, its label wrapped at the cell's width less its
// shape's sides and the cell widened for what still does not fit; the links are routed again
// between the new places, each end cut at its outline towards the other block's centre
// and the link straight between the cuts (its label halfway along), since a reflowed row's halfway
// point can fall inside a block, where Mermaid's cut would turn the end back.

internal object BlockScene {
    /** The view box's margin around what is drawn. */
    private const val MARGIN = 5.0

    /** Mermaid's padding when `block.padding` is not set. */
    const val PADDING = 8.0

    /** How many times a reflowed grid is laid out again for shapes taller than their rows. */
    private const val GROW_ROUNDS = 3

    /** createText's default wrapping width, which edge labels take. */
    private const val EDGE_LABEL_WIDTH = 200.0

    private class MeasurerFailed : RuntimeException()

    private class TooDeep : RuntimeException()

    /** Measures batches with [measurer]; throws [MeasurerFailed] when it fails. */
    private class Measure(private val measurer: TextMeasurer, private val control: Control) {
        var rounds = 0

        fun all(requests: List<TextRequest>): List<TextMeasurement> {
            if (requests.isEmpty()) return emptyList()
            control.charge(requests.size.toLong())
            rounds++
            return Planner.measureOnce(measurer, requests) ?: throw MeasurerFailed()
        }
    }

    /** From the start of the earliest block (the root left out) or edge to the end of the latest: an `MF3006`'s range. */
    private fun diagramRange(model: BlockModel): SourceRange {
        var first: SourceRange? = null
        var last: SourceRange? = null
        fun add(r: SourceRange) {
            val f = first
            if (f == null || r.start < f.start) first = r
            val l = last
            if (l == null || r.end > l.end) last = r
        }
        for (k in 1 until model.nodes.size) add(model.nodes[k].range)
        for (e in model.edges) add(e.range)
        val f = first ?: return SourceRange(0, 0, 1, 1, 1, 1)
        val l = last ?: return SourceRange(0, 0, 1, 1, 1, 1)
        return SourceRange(f.start, l.end, f.startLine, f.startColumn, l.endLine, l.endColumn)
    }

    fun scene(model: BlockModel, measurer: TextMeasurer, theme: Theme, control: Control, viewport: Viewport, policy: LayoutPolicy): SceneResult {
        var fallback = false
        var built: Scene? = null
        try {
            built = build(model, Measure(measurer, control), theme, control, viewport, policy, false)
        } catch (e: MeasurerFailed) {
            fallback = true
        } catch (e: TooDeep) {
            return SceneResult(null, listOf(tooDeep()))
        }
        if (fallback && control.stopReason == null) {
            try {
                built = build(model, Measure(TestTextMeasurer(), control), theme, control, viewport, policy, true)
            } catch (e: TooDeep) {
                return SceneResult(null, listOf(tooDeep()))
            } catch (e: MeasurerFailed) {
                return SceneResult(null, listOf(Merfolk.tooLargeToLayOutDiagnostic(diagramRange(model))))
            }
        }
        if (control.stopReason != null || built == null) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        return SceneResult(built, emptyList())
    }

    private fun tooDeep(): Diagnostic = Diagnostic(
        DiagnosticCode.TOO_LARGE_TO_LAY_OUT, Severity.ERROR,
        "The block diagram's nesting makes Mermaid's sizing run more than ${BlockLayout.MAX_PASSES} passes; it is too large to lay out",
        SourceRange(0, 0, 1, 1, 1, 1),
    )

    /** The element ids of [model]'s scene in its table's order: the blocks drawn, in Mermaid's order, then the edges drawn. */
    fun elementIds(model: BlockModel): List<String> {
        val order = BlockLayout.preorder(model)
        val mapped = BlockLayout.mapped(model)
        val ids = ArrayList<String>()
        val drawn = BooleanArray(model.nodes.size)
        val sized = BooleanArray(model.nodes.size)
        sized[0] = true
        for (i in order) {
            val m = mapped[i]
            if (m >= 0) sized[m] = true
            sized[i] = true
            if (shown(model, mapped, i)) {
                ids.add(model.nodes[i].elementId)
                drawn[i] = true
            }
        }
        for (e in model.edges) {
            if (e.start == null || e.end == null) continue
            val s = model.indexOf(e.start)
            val t = model.indexOf(e.end)
            if (s >= 0 && t >= 0 && sized[s] && sized[t]) ids.add(e.elementId)
        }
        return ids
    }

    /** Whether hierarchy block [i] is drawn: insertBlockPositioned skips one whose database block is a space. */
    private fun shown(model: BlockModel, mapped: IntArray, i: Int): Boolean {
        val m = mapped[i]
        if (m < 0) return false
        return model.nodes[m].type != BlockType.SPACE
    }

    /** The declarations a block is drawn with: its classes' styles in order, then its own `style`. */
    /** Each class's declarations: its first classDef's. */
    private fun classStyles(model: BlockModel): ClassStyleCache = ClassStyleCache { name -> ElementStyles.resolve(model.classDef(name)?.styles ?: emptyList()) }

    /** A block's style: its classes' declarations ([classes]), then its own. */
    private fun styleOf(node: BlockNode, classes: ClassStyleCache): ResolvedStyle {
        var style = ResolvedStyle.NONE
        val names = node.classes
        if (names != null) for (c in names) style = ElementStyles.merge(style, classes.of(c))
        val styles = node.styles
        if (styles != null) style = ElementStyles.merge(style, ElementStyles.resolve(styles))
        return style
    }

    /** A block's label as drawn: `<br>` as a line break, nothing for none. */
    private fun labelText(node: BlockNode): String = MermaidLexing.breakLines(node.label ?: "")

    /**
     * Whether a label is HTML's white space only (space, tab, line feed, form feed, carriage return),
     * which Mermaid's HTML label collapses to a box of 0 × 0: such a label is no label.
     */
    private fun blank(s: String): Boolean {
        for (c in s) if (c != ' ' && c != '\t' && c != '\n' && c != '\u000C' && c != '\r') return false
        return true
    }

    private fun request(text: String, style: ResolvedStyle, fontSize: Double, maxWidth: Double): TextRequest {
        val weight = style.fontWeight ?: 400
        return TextRequest(text, style.fontSize ?: fontSize, maxWidth, weight, Planner.labelSpans(text, emptyList(), weight, style.italic == true))
    }

    /** Everything the scene needs that does not depend on the layout: styles, labels and natural sizes. */
    private class Prepared(
        val order: IntArray,
        val styles: Array<ResolvedStyle>,
        val requests: Array<TextRequest?>,
        val labels: Array<TextMeasurement?>,
        val naturalWidth: DoubleArray,
        val naturalHeight: DoubleArray,
        val edgeRequests: Array<TextRequest?>,
        val edgeLabels: Array<TextMeasurement?>,
    )

    private fun prepare(model: BlockModel, measure: Measure, fontSize: Double, padding: Double, sources: SourceFilter): Prepared {
        val n = model.nodes.size
        val order = BlockLayout.preorder(model)
        val mapped = BlockLayout.mapped(model)
        val styles = Array(n) { ResolvedStyle.NONE }
        val requests = arrayOfNulls<TextRequest>(n)
        val batch = ArrayList<TextRequest>()
        val slot = IntArray(n) { -1 }
        val classes = classStyles(model)
        for (i in order) {
            val node = model.nodes[i]
            styles[i] = sources.style(styleOf(node, classes))
            if (!shown(model, mapped, i)) continue
            val text = labelText(node)
            if (text.isEmpty() || blank(node.label ?: "")) continue
            val r = request(text, styles[i], fontSize, Double.POSITIVE_INFINITY)
            requests[i] = r
            slot[i] = batch.size
            batch.add(r)
        }
        val edgeRequests = arrayOfNulls<TextRequest>(model.edges.size)
        val edgeSlot = IntArray(model.edges.size) { -1 }
        for (k in model.edges.indices) {
            val text = MermaidLexing.breakLines(model.edges[k].label)
            if (text.isEmpty() || blank(model.edges[k].label)) continue
            val r = TextRequest(text, fontSize, EDGE_LABEL_WIDTH)
            edgeRequests[k] = r
            edgeSlot[k] = batch.size
            batch.add(r)
        }
        val measured = measure.all(batch)
        val labels = arrayOfNulls<TextMeasurement>(n)
        val naturalWidth = DoubleArray(n)
        val naturalHeight = DoubleArray(n)
        for (i in order) {
            val node = model.nodes[i]
            if (slot[i] >= 0) labels[i] = measured[slot[i]]
            if (node.type == BlockType.SPACE) {
                naturalWidth[i] = 1.0
                naturalHeight[i] = 1.0
                continue
            }
            val l = labels[i]
            val size = BlockShapes.natural(node.type, l?.width ?: 0.0, l?.height ?: 0.0, padding, node.directions, node.widthInColumns ?: 1.0)
            naturalWidth[i] = size[0]
            naturalHeight[i] = size[1]
        }
        val edgeLabels = arrayOfNulls<TextMeasurement>(model.edges.size)
        for (k in model.edges.indices) if (edgeSlot[k] >= 0) edgeLabels[k] = measured[edgeSlot[k]]
        return Prepared(order, styles, requests, labels, naturalWidth, naturalHeight, edgeRequests, edgeLabels)
    }

    private fun build(
        model: BlockModel,
        measure: Measure,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        fallback: Boolean,
    ): Scene? {
        val fontSize = theme.metrics.fontSize
        val padding = model.padding ?: PADDING
        val budget = viewport.budget(fontSize)
        val adaptive = policy == LayoutPolicy.ADAPTIVE && budget != Double.POSITIVE_INFINITY
        val source = theme.sources.overrides(sourceTheme(model))
        var light = theme.light
        var dark = theme.dark
        if (source.isNotEmpty()) {
            light = ThemeResolver.forScene(false, source, control).palette(theme.light)
            dark = ThemeResolver.forScene(true, source, control).palette(theme.dark)
        }
        if (!control.charge(model.nodes.size.toLong() + model.edges.size.toLong() + 1)) return null
        val prepared = prepare(model, measure, fontSize, padding, theme.sources)
        if (control.stopReason != null) return null
        var drawing = draw(model, prepared, measure, theme, padding, 0, control) ?: return null
        val adaptations = ArrayList<String>()
        var layouts = 1
        if (adaptive && drawing.width > budget) {
            // The widest grid that fits: every grid at most k columns wide, the largest k below the widest
            // that fits found by halving (a grid's width grows with k), else one column.
            var lo = 1
            var hi = widestGrid(model) - 1
            var best: Drawing? = null
            var one: Drawing? = null
            while (lo <= hi) {
                val k = (lo + hi) / 2
                val reflowed = draw(model, prepared, measure, theme, padding, k, control) ?: return null
                layouts++
                if (k == 1) one = reflowed
                if (reflowed.width <= budget) {
                    best = reflowed
                    lo = k + 1
                } else {
                    hi = k - 1
                }
            }
            if (layouts > 1) {
                drawing = best ?: one ?: (draw(model, prepared, measure, theme, padding, 1, control) ?: return null).also { layouts++ }
                adaptations.add(Adaptations.REFLOW_COLUMNS)
            }
        }
        val widthClass = if (policy == LayoutPolicy.ADAPTIVE) viewport.widthClass else WidthClass.UNBOUNDED
        val fits = !viewport.widthClass.isBounded || drawing.width <= budget
        val fitScale = if (viewport.widthClass.isBounded && drawing.width > viewport.widthClass.floor) viewport.widthClass.floor / drawing.width else 1.0
        val report = AdaptationReport(
            adaptations, fallback, policy, widthClass, null, null, 0, fits, fontSize * fitScale, measure.rounds, layouts, AdaptationDecision.NONE,
        )
        return Scene(drawing.width, drawing.height, light, dark, drawing.ops, drawing.elements, report, null, null, source)
    }

    /** The source's `themeVariables` as theme overrides. */
    private fun sourceTheme(model: BlockModel): List<ThemeOverride> {
        if (model.themeVariables.isEmpty()) return emptyList()
        val out = ArrayList<ThemeOverride>(model.themeVariables.size)
        for (v in model.themeVariables) out.add(ThemeOverride(v.name, v.value, v.range))
        return out
    }

    /** The most columns any grid has as written: its `columns`, or all its blocks' spans on one row. */
    private fun widestGrid(model: BlockModel): Int {
        var widest = 1.0
        for (node in model.nodes) {
            if (node.children.isEmpty()) continue
            var c = node.columns ?: -1.0
            if (c <= 0.0) {
                c = 0.0
                for (k in node.children) {
                    if (k < 0 || k >= model.nodes.size) continue
                    var s = model.nodes[k].widthInColumns ?: 1.0
                    if (s < 1.0) s = 1.0
                    c += s
                }
            }
            if (c > widest) widest = c
        }
        if (widest > BlockLayout.MAX_COLUMNS) widest = BlockLayout.MAX_COLUMNS
        return widest.toInt()
    }

    private class Drawing(val width: Double, val height: Double, val ops: List<DrawOp>, val elements: List<SceneElement>)

    /** One block as drawn: its geometry, centre, label and box, before the canvas is moved. */
    private class Shown(
        val node: Int,
        val geometry: BlockGeometry,
        val cx: Double,
        val cy: Double,
        val request: TextRequest?,
        val label: TextMeasurement?,
        val box: DoubleArray,
    )

    /**
     * Each block's label as drawn ([requests], [labels], by node index): wrapped at its shape's width
     * in a layout ([at], infinite for as measured). Kept across the reflow's layouts, so a label is
     * measured again only at a width it was not last measured at. A label whose block the reflow
     * widened is wrapped at no more than it was then ([limit]), so the block keeps to its wider cell.
     */
    private class Wrapped(prepared: Prepared) {
        val at = DoubleArray(prepared.labels.size) { Double.POSITIVE_INFINITY }
        val limit = DoubleArray(prepared.labels.size) { Double.POSITIVE_INFINITY }
        val requests = prepared.requests.copyOf()
        val labels = prepared.labels.copyOf()
    }

    /**
     * Wraps each label in [wrapped] at its shape's width in [laid], as Mermaid draws a label at the
     * layout's size (most fit as measured), measuring those at a new width in one batch; [reflowed], at
     * the width that keeps its shape to its cell ([BlockShapes.fitWidth], [padding] the block padding).
     */
    private fun wrap(
        model: BlockModel,
        prepared: Prepared,
        laid: BlockLaidOut,
        wrapped: Wrapped,
        measure: Measure,
        padding: Double,
        reflowed: Boolean,
    ) {
        val again = ArrayList<TextRequest>()
        val againOf = ArrayList<Int>()
        for (i in prepared.order) {
            val r = prepared.requests[i] ?: continue
            val l = prepared.labels[i] ?: continue
            val node = model.nodes[i]
            val w = if (laid.sized[i]) laid.width[i] else 0.0
            val h = if (laid.sized[i]) laid.height[i] else 0.0
            var at = if (reflowed) BlockShapes.fitWidth(node.type, w, l.height, padding) else BlockShapes.wrapWidth(node.type, w, h)
            if (at > wrapped.limit[i]) at = wrapped.limit[i]
            // A shape's width less its sides can come out a rounding error under the label it was sized
            // from (a cylinder's 263.4 − 24 is 239.39999…): within the wrapping code's slack it still fits.
            if (at + LabelWrap.SLACK >= l.width) at = Double.POSITIVE_INFINITY
            if (at == wrapped.at[i]) continue
            wrapped.at[i] = at
            if (at == Double.POSITIVE_INFINITY) {
                wrapped.requests[i] = r
                wrapped.labels[i] = l
            } else {
                againOf.add(i)
                again.add(TextRequest(r.text, r.size, at, r.weight, r.spans))
            }
        }
        val remeasured = measure.all(again)
        for (k in again.indices) {
            wrapped.requests[againOf[k]] = again[k]
            wrapped.labels[againOf[k]] = remeasured[k]
        }
    }

    /** [geo] with its [label] as drawn, relative to the block's centre: left, top, right and bottom. */
    private fun drawnBox(geo: BlockGeometry, label: TextMeasurement?): DoubleArray {
        var x0 = geo.minX
        var y0 = geo.minY
        var x1 = geo.maxX
        var y1 = geo.maxY
        if (label != null) {
            val l = geo.labelX - label.width / 2.0
            val t = geo.labelY - label.height / 2.0
            if (l < x0) x0 = l
            if (t < y0) y0 = t
            if (l + label.width > x1) x1 = l + label.width
            if (t + label.height > y1) y1 = t + label.height
        }
        return doubleArrayOf(x0, y0, x1, y1)
    }

    /** One edge as drawn: its ends, markers and label place. */
    private class Routed(val edge: Int, val from: Point, val to: Point, val midX: Double, val midY: Double)

    /** The scene's ops and elements for the layout with every grid at most [cap] columns (0: as written). */
    private fun draw(model: BlockModel, prepared: Prepared, measure: Measure, theme: Theme, padding: Double, cap: Int, control: Control): Drawing? {
        val g = theme.geometry
        val order = prepared.order
        // Reflowed, each block keeps to its cell: its label wraps at the cell's width less the shape's
        // sides, and a block drawn wider or taller than its cell all the same (a word wider than its wrap
        // width, a circle or diamond sized by its label, a stretched cylinder, a label that wraps onto
        // more lines in a cell narrower than it, a block whose id another took) is laid out again at
        // least as wide and tall as drawn, its grid's columns widened and its row grown (sizes only grow
        // and a widened block's label keeps its wrap width, so a few rounds settle it). Each block is
        // measured as it is drawn, its label with it. The least sizes are by hierarchy block, as the
        // layout's sizes are: the natural sizes go on the database's block for each id, which is another
        // block when a `class a, b` or a space's cell took the id.
        val reflowed = cap != 0
        var leastWidth: DoubleArray? = null
        var leastHeight: DoubleArray? = null
        var laid: BlockLaidOut
        val wrapped = Wrapped(prepared)
        var round = 0
        while (true) {
            laid = BlockLayout.layout(
                model, order, prepared.naturalWidth, prepared.naturalHeight, leastWidth, leastHeight, padding, cap, control,
            ) ?: run {
                if (control.stopReason != null) return null
                throw TooDeep()
            }
            if (!reflowed || round == GROW_ROUNDS) break
            round++
            wrap(model, prepared, laid, wrapped, measure, padding, true)
            var wider: DoubleArray? = null
            var taller: DoubleArray? = null
            for (i in order) {
                if (!laid.sized[i] || !shown(model, laid.mapped, i)) continue
                val node = model.nodes[i]
                val l = wrapped.labels[i]
                val geo = BlockShapes.geometry(
                    node.type, l?.width ?: 0.0, l?.height ?: 0.0, laid.width[i], laid.height[i], padding, node.directions,
                    node.widthInColumns ?: 1.0, true, true,
                )
                val box = drawnBox(geo, l)
                val drawnHeight = box[3] - box[1]
                if (drawnHeight > laid.height[i] && drawnHeight > (leastHeight?.get(i) ?: 0.0)) {
                    val next = taller ?: (leastHeight?.copyOf() ?: DoubleArray(model.nodes.size)).also { taller = it }
                    next[i] = drawnHeight
                }
                // Across, as much as the cell must hold on each side of the block's centre, as a right block arrow
                // sits a quarter of its height off it; a composite is as wide as its grid, its label wrapped at that
                // width, but one holding nothing has no grid and widens for a word of its label as a block does.
                // Within the wrapping code's slack a block fits its cell (a label kept as measured within it, a shape
                // a rounding error over, Mermaid's diamond half a point off its centre).
                val drawnWidth = 2.0 * (if (-box[0] > box[2]) -box[0] else box[2])
                val grid = node.type == BlockType.COMPOSITE && node.children.isNotEmpty()
                if (!grid && drawnWidth > laid.width[i] + LabelWrap.SLACK && drawnWidth > (leastWidth?.get(i) ?: 0.0)) {
                    val next = wider ?: (leastWidth?.copyOf() ?: DoubleArray(model.nodes.size)).also { wider = it }
                    next[i] = drawnWidth
                    wrapped.limit[i] = wrapped.at[i]
                }
            }
            if (wider == null && taller == null) break
            if (wider != null) leastWidth = wider
            if (taller != null) leastHeight = taller
        }
        wrap(model, prepared, laid, wrapped, measure, padding, reflowed)
        val shown = ArrayList<Shown>()
        val geometryOf = arrayOfNulls<BlockGeometry>(model.nodes.size)
        var minX = Double.POSITIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        for (i in order) {
            if (!control.charge(1)) return null
            if (!shown(model, laid.mapped, i)) continue
            val node = model.nodes[i]
            val request = wrapped.requests[i]
            val label = wrapped.labels[i]
            val w = if (laid.sized[i]) laid.width[i] else 0.0
            val h = if (laid.sized[i]) laid.height[i] else 0.0
            val cx = if (laid.sized[i]) laid.x[i] else 0.0
            val cy = if (laid.sized[i]) laid.y[i] else 0.0
            val lw = label?.width ?: 0.0
            val lh = label?.height ?: 0.0
            val geo = BlockShapes.geometry(node.type, lw, lh, w, h, padding, node.directions, node.widthInColumns ?: 1.0, true, cap != 0)
            geometryOf[i] = geo
            var bx0 = cx + geo.minX
            var by0 = cy + geo.minY
            var bx1 = cx + geo.maxX
            var by1 = cy + geo.maxY
            if (label != null) {
                val l = cx + geo.labelX - lw / 2.0
                val t = cy + geo.labelY - lh / 2.0
                if (l < bx0) bx0 = l
                if (t < by0) by0 = t
                if (l + lw > bx1) bx1 = l + lw
                if (t + lh > by1) by1 = t + lh
            }
            if (bx0 < minX) minX = bx0
            if (by0 < minY) minY = by0
            if (bx1 > maxX) maxX = bx1
            if (by1 > maxY) maxY = by1
            shown.add(Shown(i, geo, cx, cy, request, label, doubleArrayOf(bx0, by0, bx1, by1)))
        }
        // Reflowed, a link to a block whose id a `class a, b` statement gave a new database block runs to the
        // block drawn with that id. Mermaid draws it to the database's block, which no grid places: it stays at
        // the point the grid is laid out from, a padding off the reflowed grid's corner.
        val drawnAs = IntArray(model.nodes.size) { it }
        if (reflowed) {
            val placed = BooleanArray(model.nodes.size)
            for (i in order) placed[i] = true
            for (i in order) {
                val m = laid.mapped[i]
                if (m >= 0 && !placed[m] && drawnAs[m] == m && shown(model, laid.mapped, i)) drawnAs[m] = i
            }
        }
        // The edges: straight between the centres, cut at each end's outline when both ends have one.
        val routed = ArrayList<Routed>()
        for (k in model.edges.indices) {
            if (!control.charge(1)) return null
            val e = model.edges[k]
            // `if (edge.start && edge.end)`: a link from a chain's block with no id is not drawn.
            if (e.start == null || e.end == null) continue
            val s0 = model.indexOf(e.start)
            val t0 = model.indexOf(e.end)
            if (s0 < 0 || t0 < 0 || !laid.sized[s0] || !laid.sized[t0]) continue
            val s = drawnAs[s0]
            val t = drawnAs[t0]
            val sx = laid.x[s]
            val sy = laid.y[s]
            val ex = laid.x[t]
            val ey = laid.y[t]
            var mid = Point(sx + (ex - sx) / 2.0, sy + (ey - sy) / 2.0)
            val tail = geometryOf[s]
            val head = geometryOf[t]
            var from = Point(sx, sy)
            var to = Point(ex, ey)
            if (tail != null && head != null) {
                // A link from a block to itself is routed as Mermaid routes it, reflowed too: both ends at one
                // point of the outline and the label at the block's centre (halfway between the cuts would put
                // the label across the outline, past the grid, and widen the canvas for it).
                if (cap == 0 || s == t) {
                    from = BlockShapes.intersect(tail.intersect, sx, sy, mid)
                    to = BlockShapes.intersect(head.intersect, ex, ey, mid)
                } else {
                    // Reflowed rows differ in height, so the halfway point often falls inside a block, and
                    // Mermaid's cut there would turn the end back past it. Each end is cut towards the other
                    // block's centre instead, and the link runs straight between the cuts.
                    from = BlockShapes.intersect(tail.intersect, sx, sy, Point(ex, ey))
                    to = BlockShapes.intersect(head.intersect, ex, ey, Point(sx, sy))
                    mid = Point(from.x + (to.x - from.x) / 2.0, from.y + (to.y - from.y) / 2.0)
                }
            }
            routed.add(Routed(k, from, to, mid.x, mid.y))
            val pts = ArrayList<Point>()
            edgeOps(e, from, mid, to, g, pts)
            for (q in pts) {
                if (q.x < minX) minX = q.x
                if (q.y < minY) minY = q.y
                if (q.x > maxX) maxX = q.x
                if (q.y > maxY) maxY = q.y
            }
            val l = prepared.edgeLabels[k]
            if (l != null) {
                val lx = mid.x - l.width / 2.0
                val ly = mid.y - l.height / 2.0
                if (lx < minX) minX = lx
                if (ly < minY) minY = ly
                if (lx + l.width > maxX) maxX = lx + l.width
                if (ly + l.height > maxY) maxY = ly + l.height
            }
        }
        if (minX > maxX) {
            minX = 0.0
            minY = 0.0
            maxX = 0.0
            maxY = 0.0
        }
        val dx = MARGIN - minX
        val dy = MARGIN - minY
        val width = maxX - minX + 2.0 * MARGIN
        val height = maxY - minY + 2.0 * MARGIN
        return emit(model, prepared, shown, routed, dx, dy, width, height, theme)
    }

    private fun edgeStroke(e: BlockEdge, g: ThemeGeometry): Stroke =
        Stroke(ColorRef.Token(Tokens.LINE_COLOR), if (e.thick) g.thickStrokeWidth else g.strokeWidth, if (e.dotted) listOf(g.dottedDash, g.dottedGap) else emptyList())

    private fun startMarker(a: BlockArrow): MarkerKind? = when (a) {
        BlockArrow.POINT -> MarkerKind.POINT
        BlockArrow.CROSS -> MarkerKind.CROSS
        BlockArrow.CIRCLE -> MarkerKind.CIRCLE
        else -> null
    }

    private fun endMarker(a: BlockArrow): MarkerKind? = startMarker(a)

    /**
     * An edge's ops from [from] to [to], [points] getting what is drawn. Mermaid's path is d3's
     * curveBasis through [from], [mid] (halfway between the centres) and [to], each end moved back by
     * its marker's line offset: a straight line when the three are in a row, a bend where the end on a
     * cylinder moved off the centre line, and out towards the centre and back for a link from a block
     * to itself.
     */
    private fun edgeOps(e: BlockEdge, from: Point, mid: Point, to: Point, g: ThemeGeometry, points: MutableList<Point>): List<DrawOp> {
        val stroke = edgeStroke(e, g)
        val background = ColorRef.Token(Tokens.BACKGROUND)
        val start = startMarker(e.arrowStart)
        val end = endMarker(e.arrowEnd)
        if ((mid.x == from.x && mid.y == from.y) || (mid.x == to.x && mid.y == to.y)) {
            return SceneMarkers.line(listOf(from, to), stroke, start, end, background, points)
        }
        val ops = ArrayList<DrawOp>()
        var a = from
        var c = to
        var startPlaced: PlacedMarker? = null
        var endPlaced: PlacedMarker? = null
        if (start != null) {
            val u = SceneMarkers.unit(mid.x - from.x, mid.y - from.y)
            startPlaced = SceneMarkers.place(start, from.x, from.y, -u.x, -u.y, stroke.color, background, stroke.width)
            a = startPlaced.lineEnd
        }
        if (end != null) {
            val u = SceneMarkers.unit(to.x - mid.x, to.y - mid.y)
            endPlaced = SceneMarkers.place(end, to.x, to.y, u.x, u.y, stroke.color, background, stroke.width)
            c = endPlaced.lineEnd
        }
        val b = mid
        val commands = listOf(
            PathCommand.MoveTo(a.x, a.y),
            PathCommand.LineTo((5.0 * a.x + b.x) / 6.0, (5.0 * a.y + b.y) / 6.0),
            PathCommand.CubicTo(
                (2.0 * a.x + b.x) / 3.0, (2.0 * a.y + b.y) / 3.0, (a.x + 2.0 * b.x) / 3.0, (a.y + 2.0 * b.y) / 3.0,
                (a.x + 4.0 * b.x + c.x) / 6.0, (a.y + 4.0 * b.y + c.y) / 6.0,
            ),
            PathCommand.CubicTo(
                (2.0 * b.x + c.x) / 3.0, (2.0 * b.y + c.y) / 3.0, (b.x + 2.0 * c.x) / 3.0, (b.y + 2.0 * c.y) / 3.0,
                (b.x + 5.0 * c.x) / 6.0, (b.y + 5.0 * c.y) / 6.0,
            ),
            PathCommand.LineTo(c.x, c.y),
        )
        ops.add(DrawOp.Path(commands, null, stroke))
        for (p in curvePoints(a, b, c)) points.add(p)
        for (m in listOf(startPlaced, endPlaced)) {
            if (m == null) continue
            ops.addAll(m.ops)
            points.addAll(m.points)
        }
        return ops
    }

    /** Points on the basis curve through [a], [b] and [c]: its ends and where its pieces meet, for hits and bounds. */
    private fun curvePoints(a: Point, b: Point, c: Point): List<Point> = listOf(
        a,
        Point((5.0 * a.x + b.x) / 6.0, (5.0 * a.y + b.y) / 6.0),
        Point((a.x + 4.0 * b.x + c.x) / 6.0, (a.y + 4.0 * b.y + c.y) / 6.0),
        Point((b.x + 5.0 * c.x) / 6.0, (b.y + 5.0 * c.y) / 6.0),
        c,
    )

    /** The ops and elements, moved by ([dx], [dy]) onto the canvas. */
    private fun emit(
        model: BlockModel,
        prepared: Prepared,
        shown: List<Shown>,
        routed: List<Routed>,
        dx: Double,
        dy: Double,
        width: Double,
        height: Double,
        theme: Theme,
    ): Drawing {
        val g = theme.geometry
        val shadow = ColorRef.Token(Tokens.SHADOW_COLOR)
        val ops = ArrayList<DrawOp>()
        val elements = ArrayList<SceneElement>()
        // The composite each block is drawn in, for the element's parent: only when the block lies inside it,
        // as Mermaid's grid can push a block out of its composite (a span wider than the columns).
        val boxOf = arrayOfNulls<Box>(model.nodes.size)
        for (s in shown) boxOf[s.node] = Box(s.box[0] + dx, s.box[1] + dy, s.box[2] - s.box[0], s.box[3] - s.box[1])
        val parent = arrayOfNulls<String>(model.nodes.size)
        for (s in shown) {
            val node = model.nodes[s.node]
            if (node.type != BlockType.COMPOSITE) continue
            val outer = boxOf[s.node] ?: continue
            for (c in node.children) {
                if (c < 0 || c >= parent.size) continue
                val b = boxOf[c] ?: continue
                if (b.x >= outer.x && b.y >= outer.y && b.x + b.width <= outer.x + outer.width && b.y + b.height <= outer.y + outer.height) {
                    parent[c] = node.elementId
                }
            }
        }
        val labelOf = HashMap<String?, String>() // lookup only, never iterated
        for (s in shown) {
            val node = model.nodes[s.node]
            val style = prepared.styles[s.node]
            val composite = node.type == BlockType.COMPOSITE
            val slot = node.colorIndex
            val fillToken = if (composite && slot != null) Tokens.clusterFill(slot % Tokens.CLUSTER_SLOTS) else Tokens.MAIN_BKG
            val strokeToken = if (composite && slot != null) Tokens.clusterBorder(slot % Tokens.CLUSTER_SLOTS) else Tokens.NODE_BORDER
            val strokeWidth = style.strokeWidth ?: if (composite) g.clusterStrokeWidth else g.strokeWidth
            val cx = s.cx + dx
            val cy = s.cy + dy
            val group = ArrayList<DrawOp>()
            for (part in s.geometry.parts) {
                val paint = part.paint
                val fill: ColorRef? = if (paint.fill == null) null else paintOf(style.fill, if (paint.fill == Tokens.MAIN_BKG) fillToken else paint.fill)
                val stroke: Stroke? = if (paint.stroke == null) null else strokeOf(style, if (paint.stroke == Tokens.NODE_BORDER) strokeToken else paint.stroke, strokeWidth)
                if (paint.shadow && fill != null) group.add(shifted(part, cx + g.shadowOffsetX, cy + g.shadowOffsetY, shadow, null))
                group.add(shifted(part, cx, cy, fill, stroke))
            }
            val label = s.label
            val request = s.request
            if (label != null && request != null) {
                val color = style.color?.let { ColorRef.Literal(it) } ?: ColorRef.Token(Tokens.NODE_TEXT_COLOR)
                group.add(SceneText.centered(request, label, cx + s.geometry.labelX, cy + s.geometry.labelY, color))
            }
            ops.add(DrawOp.Group(node.elementId, group))
            val outline = ArrayList<Point>(s.geometry.outline.size)
            for (q in s.geometry.outline) outline.add(Point(q.x + cx, q.y + cy))
            val box = boxOf[s.node] ?: Box(0.0, 0.0, 0.0, 0.0)
            val spoken = spokenLabel(node)
            labelOf[node.id] = if (spoken.isNotEmpty()) spoken else if (composite) "group" else node.id ?: "block"
            val words = if (composite) (if (spoken.isEmpty()) "Group" else "Group: $spoken") else spoken.ifEmpty { node.id ?: "block" }
            // A circle is hit as the circle it is, where its links end: its outline's chords cut inside it by up
            // to half a percent of its radius, over a point for a circle sized by a long label.
            val ring = s.geometry.intersect
            val hit = if (ring.kind == BlockIntersect.CIRCLE) HitShape.Ellipse(cx, cy, ring.rx, ring.ry) else HitShape.Polygon(outline)
            elements.add(
                SceneElement(
                    node.elementId, if (composite) ElementKind.CLUSTER else ElementKind.NODE, box, hit, null,
                    if (node.type == BlockType.BLOCK_ARROW) "$words, arrow" else words, elements.size, parent[s.node], node.range,
                ),
            )
        }
        val edgeOps = ArrayList<DrawOp>()
        val labelOps = ArrayList<DrawOp>()
        for (r in routed) {
            val e = model.edges[r.edge]
            val from = Point(r.from.x + dx, r.from.y + dy)
            val to = Point(r.to.x + dx, r.to.y + dy)
            val mid = Point(r.midX + dx, r.midY + dy)
            val points = ArrayList<Point>()
            edgeOps.add(DrawOp.Group(e.elementId, edgeOps(e, from, mid, to, g, points)))
            val hit = curvePoints(from, mid, to)
            var labelBox: Box? = null
            val request = prepared.edgeRequests[r.edge]
            val l = prepared.edgeLabels[r.edge]
            if (request != null && l != null) {
                val text = SceneText.centered(request, l, r.midX + dx, r.midY + dy, ColorRef.Token(Tokens.NODE_TEXT_COLOR))
                labelOps.add(DrawOp.Group(e.elementId, SceneText.withBackground(text, ColorRef.Token(Tokens.EDGE_LABEL_BACKGROUND), 0.0, 0.0)))
                labelBox = text.box
                points.add(Point(text.box.x, text.box.y))
                points.add(Point(text.box.x + text.box.width, text.box.y + text.box.height))
            }
            var said = (labelOf[e.start] ?: e.start ?: "block") + " to " + (labelOf[e.end] ?: e.end ?: "block")
            if (e.label.isNotEmpty()) said += ": " + speakable(e.label)
            elements.add(
                SceneElement(
                    e.elementId, ElementKind.EDGE, Boxes.boundsOf(points), HitShape.Polyline(hit, edgeStroke(e, g).width / 2.0), labelBox,
                    said, elements.size, null, e.range,
                ),
            )
        }
        ops.addAll(edgeOps)
        ops.addAll(labelOps)
        return Drawing(width, height, ops, elements)
    }

    private fun spokenLabel(node: BlockNode): String = speakable(node.label ?: "")

    private fun speakable(s: String): String = MermaidLexing.jsTrim(LabelText.oneLine(MermaidLexing.breakLines(s)))

    private fun paintOf(color: Rgba?, token: String): ColorRef? {
        if (color == null) return ColorRef.Token(token)
        if (color.alpha == 0) return null
        return ColorRef.Literal(color)
    }

    private fun strokeOf(style: ResolvedStyle, token: String, width: Double): Stroke? {
        val color = style.stroke
        if (color != null && color.alpha == 0) return null
        if (!(width > 0.0)) return null
        return Stroke(if (color == null) ColorRef.Token(token) else ColorRef.Literal(color), width, style.strokeDash ?: emptyList())
    }

    /** [part] moved to ([x], [y]) as one op with [fill] and [stroke]. */
    private fun shifted(part: ShapePart, x: Double, y: Double, fill: ColorRef?, stroke: Stroke?): DrawOp = when (part) {
        is ShapePart.Rect -> DrawOp.Rect(part.x + x, part.y + y, part.width, part.height, part.cornerRadius, fill, stroke)
        is ShapePart.Ellipse -> DrawOp.Ellipse(part.centerX + x, part.centerY + y, part.radiusX, part.radiusY, fill, stroke)
        is ShapePart.Path -> DrawOp.Path(NodeShapes.shiftCommands(part.commands, x, y), fill, stroke)
    }

    // ---- The size guess ----

    /**
     * [EstimatedSize.of] for [model]: the layout itself with every label guessed at 0.6 em a UTF-16 unit
     * on its longest line and 1.5 em a line, as [GuessMeasurer] measures, through the same reflow for a
     * bounded width.
     */
    fun estimate(model: BlockModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize {
        if (model.isEmpty) return EstimatedSize.ZERO
        val result = try {
            build(model, Measure(GuessMeasurer(), Control()), Theme.NEO_LITE, Control(), viewport, policy, false)
        } catch (e: TooDeep) {
            null
        } catch (e: MeasurerFailed) {
            null
        }
        return if (result == null) EstimatedSize.ZERO else EstimatedSize(result.width, result.height)
    }

    /** Text guessed without fonts: 0.6 em a UTF-16 unit on the longest line, lines 1.5 em, wrapped at nothing. */
    private class GuessMeasurer : TextMeasurer {
        override val fingerprint: String get() = "merfolk-block-guess"

        override fun measure(batch: List<TextRequest>): List<TextMeasurement> {
            val out = ArrayList<TextMeasurement>(batch.size)
            for (r in batch) {
                var longest = 0
                var current = 0
                var lines = 1
                for (c in r.text) {
                    if (c == '\n') {
                        lines++
                        current = 0
                    } else {
                        current++
                        if (current > longest) longest = current
                    }
                }
                var w = longest * r.size * 0.6
                if (w > r.maxWidth) w = r.maxWidth
                out.add(TextMeasurement(w, lines * r.size * 1.5, emptyList(), false))
            }
            return out
        }
    }
}
