package com.makeramen.merfolk.core

import com.makeramen.merfolk.core.layout.pele.EdgePath
import com.makeramen.merfolk.core.layout.pele.PathOp
import com.makeramen.merfolk.core.layout.pele.PeleLayout
import com.makeramen.merfolk.core.layout.pele.routePath
import kotlin.math.abs
import kotlin.math.ceil

// The entity relationship diagram's scene: internal. merfolk's code. Port changes line by line to
// SceneEr.swift. Arithmetic and sqrt only (tools/check-float-ops.sh).
//
// - Entity boxes are measured as Mermaid 12.2.0's `erBox` shape measures them (HTML labels, root
//   `htmlLabels` unset): a header with the name (or alias), then one row per attribute with four
//   columns, type, name, keys and comment, each as wide as its widest cell plus 1.25 times
//   `er.diagramPadding` (25); the keys and comment columns only when some row has one; spare header
//   width shared between the columns. Rows and the header are their text plus 1.25 times
//   `er.entityPadding` (18.75) high (erBox's `if (!config.htmlLabels)`, which the default, unset,
//   takes; merfolk does not read `htmlLabels`). A box without attributes is
//   its name (wrapped at the node label width, 120, as drawRect's label wraps at
//   `flowchart.wrappingWidth`) padded `er.diagramPadding` across and 1.5 times that down, at least
//   `er.minEntityWidth` (100) wide. The `er:` settings are the model's (ErSettings). The colours are the
//   redux-color theme's for entities: each entity takes the palette slot of its index (Mermaid's
//   `data-color-id`), its outline `borderColorArray[i]` and its fill `bkgColorArray[i]`. Subgraphs
//   take no slot (Mermaid's ER styles: `clusterBkg` fill, `nodeBorder` outline under neo), and
//   relationship labels sit on `erEdgeLabelBackground`.
// - The layout is the flowchart's (LayoutFlowchart: Pele's compound layout, subgraphs as clusters, a
//   subgraph's own direction), on a flowchart model made from the diagram, with Mermaid's ER rank
//   spacing (80) and Pele's ER node, edge and port spacing (obsidianmd/pele@3a2f075,
//   src/diagrams/er/render.ts: 48, 20, 24); `er.nodeSpacing` and `er.rankSpacing` replace the first two. An entity whose name is a subgraph's id is the subgraph,
//   and so are the relationships to it, as Pele draws them (Mermaid draws no entity and leaves those
//   lines out).
// - Relationships are Pele's routes (`routePath`), straight for each end's marker, with Mermaid's ER
//   markers (SceneMarkers: ER_ONLY_ONE, ER_ZERO_OR_ONE, ER_ONE_OR_MORE, ER_ZERO_OR_MORE; none for
//   MD_PARENT, as in Mermaid's renderer) drawn as wide as the line; non-identifying ones dashed 2 and 2
//   (the neo look's `edge-pattern-dashed`). A relationship of an entity with itself loops out of its right
//   side (its bottom when the flow runs across) as Pele's ER renderer draws it, several stacked along
//   the side.

internal object SceneEr {
    // The layout: Mermaid's er.rankSpacing; Pele's ER node, edge and port spacing (er.nodeSpacing and
    // er.rankSpacing replace the first two when set and not 0, as Mermaid's `||` reads them).
    const val NODE_SPACING: Double = 48.0
    const val RANK_SPACING: Double = 80.0
    const val EDGE_SPACING: Double = 20.0
    const val PORT_SPACING: Double = 24.0
    const val CLUSTER_PADDING: Double = 20.0

    // Mermaid's default `er.minEntityWidth` and `er.diagramPadding`, which the size guess scales from.
    const val DEFAULT_ENTITY_WIDTH: Double = 100.0
    const val DEFAULT_PADDING: Double = 20.0

    // erBox's paddings for an entity with attributes: `er.diagramPadding` and `er.entityPadding` times
    // 1.25, as its `if (!config.htmlLabels)` does when the root `htmlLabels` is unset (its default).
    const val ATTRIBUTE_PADDING_SCALE: Double = 1.25

    // A dashed (non-identifying) relationship: 2 on, 2 off, as Mermaid 12.2.0's neo look draws dashed
    // edges (`generateDashArray` in `edges.js`), over the stylesheet's `stroke-dasharray: 8,8`.
    const val DASH: Double = 2.0

    // Self-relationships (Pele's ER renderer): how far the line runs out straight before it turns (the
    // longest marker), how far the turn reaches, the band each loop takes along the side, and the
    // room left beside the loop for its label.
    const val LOOP_STRAIGHT: Double = 36.0
    const val LOOP: Double = 28.0
    const val LOOP_BAND: Double = 52.0
    const val LOOP_LABEL_GAP: Double = 6.0

    // How far apart a loop's two ends are from its band's middle: room for a marker on each.
    const val LOOP_SPREAD: Double = 14.0

    /** The room the layout leaves beside an entity for one self-relationship, before its label. */
    const val LOOP_ROOM: Double = LOOP_STRAIGHT + LOOP * 0.75 + 10.0 - 12.0

    /** How many straight pieces each curve of a relationship becomes in its hit shape. */
    const val CURVE_PIECES: Int = 8

    /** How far back from a line's end each marker reaches. */
    fun markerReach(c: ErCardinality): Double = when (c) {
        ErCardinality.ONLY_ONE -> 15.0
        ErCardinality.ZERO_OR_ONE -> 27.0
        ErCardinality.ONE_OR_MORE -> 24.0
        ErCardinality.ZERO_OR_MORE -> 36.0
        ErCardinality.MD_PARENT -> 0.0
    }

    fun marker(c: ErCardinality): MarkerKind? = when (c) {
        ErCardinality.ONLY_ONE -> MarkerKind.ER_ONLY_ONE
        ErCardinality.ZERO_OR_ONE -> MarkerKind.ER_ZERO_OR_ONE
        ErCardinality.ONE_OR_MORE -> MarkerKind.ER_ONE_OR_MORE
        ErCardinality.ZERO_OR_MORE -> MarkerKind.ER_ZERO_OR_MORE
        ErCardinality.MD_PARENT -> null
    }

    /** What a cardinality is read as. */
    fun words(c: ErCardinality): String = when (c) {
        ErCardinality.ONLY_ONE -> "exactly one"
        ErCardinality.ZERO_OR_ONE -> "zero or one"
        ErCardinality.ONE_OR_MORE -> "one or more"
        ErCardinality.ZERO_OR_MORE -> "zero or more"
        ErCardinality.MD_PARENT -> "parent"
    }

    /** One entity's box: its size, the header's height, and per row its top and height, per column its left. */
    class EntityBox(
        val width: Double,
        val height: Double,
        val headerHeight: Double,
        val rowTops: DoubleArray,
        val rowHeights: DoubleArray,
        /** Left edges of the type, name, keys and comment columns; [keys] and [comment] false when not drawn. */
        val columns: DoubleArray,
        val keys: Boolean,
        val comment: Boolean,
    )

    /**
     * What is drawn: the entities (those whose name no subgraph took), each subgraph once (its last
     * definition), the flowchart model the layout runs on, and what each relationship links.
     */
    class Drawn(
        val entities: List<ErEntity>,
        val subgraphs: List<ErSubgraph>,
        val flow: FlowchartModel,
        /** Per relationship, its edge in [flow], or -1 when an end is not drawn. */
        val edgeOf: IntArray,
        /** The classes' declarations, each resolved once. */
        val classes: ClassStyleCache,
    )

    /** The diagram as the layout sees it. */
    fun drawn(model: ErModel): Drawn {
        val subgraphIds = HashSet<String>() // lookup only, never iterated
        for (s in model.subgraphs) subgraphIds.add(s.id)
        // Each subgraph id once: its last definition, as Mermaid's lookup keeps it.
        val lastOf = HashMap<String, Int>() // lookup only, never iterated
        for (j in model.subgraphs.indices) lastOf[model.subgraphs[j].id] = j
        val subgraphs = ArrayList<ErSubgraph>()
        for (j in model.subgraphs.indices) {
            if (lastOf[model.subgraphs[j].id] == j) subgraphs.add(model.subgraphs[j])
        }
        // Mermaid's getData: a member's parent is the first subgraph that lists it.
        val parent = HashMap<String, String>() // lookup only, never iterated
        for (j in model.subgraphs.indices.reversed()) {
            for (m in model.subgraphs[j].members) parent[m] = model.subgraphs[j].id
        }
        // A subgraph inside itself, directly or through others, is drawn at the top level.
        val clusterParent = HashMap<String, String?>() // lookup only, never iterated
        for (s in subgraphs) clusterParent[s.id] = parent[s.id]
        for (s in subgraphs) {
            var p = clusterParent[s.id]
            var hops = 0
            while (p != null && p != s.id && hops <= subgraphs.size) {
                p = clusterParent[p]
                hops++
            }
            if (p != null) clusterParent[s.id] = null
        }
        val entities = ArrayList<ErEntity>()
        for (e in model.entities) if (!subgraphIds.contains(e.name)) entities.add(e)
        val nodes = ArrayList<FlowNode>(entities.size)
        for (e in entities) {
            nodes.add(FlowNode(e.name, e.elementId, e.label, NodeShape.RECTANGLE, e.range, parent[e.name]))
        }
        val clusters = ArrayList<FlowCluster>(subgraphs.size)
        for (s in subgraphs) {
            clusters.add(FlowCluster(s.id, s.elementId, s.title, clusterParent[s.id], s.direction, emptyList(), s.range))
        }
        val ends = HashSet<String>() // lookup only, never iterated
        for (e in entities) ends.add(e.name)
        for (s in subgraphs) ends.add(s.id)
        val edges = ArrayList<FlowEdge>(model.relationships.size)
        val edgeOf = IntArray(model.relationships.size)
        for (k in model.relationships.indices) {
            val r = model.relationships[k]
            if (!ends.contains(r.entityA) || !ends.contains(r.entityB)) {
                edgeOf[k] = -1
                continue
            }
            edgeOf[k] = edges.size
            val stroke = if (r.identifying) EdgeStroke.SOLID else EdgeStroke.DOTTED
            edges.add(FlowEdge(r.elementId, r.entityA, r.entityB, stroke, EdgeHead.NONE, 1, r.role.ifEmpty { null }, r.range, r.elementId))
        }
        val classes = ClassStyleCache { name ->
            val out = ArrayList<String>()
            compile(model, name, out)
            ElementStyles.resolve(out)
        }
        return Drawn(entities, subgraphs, FlowchartModel(model.direction, nodes, edges, clusters), edgeOf, classes)
    }

    /** An entity's declarations, in the order they apply: the `default` class's, its classes', its `style`s. */
    fun declarations(model: ErModel, entity: ErEntity): List<String> {
        val out = ArrayList<String>()
        compile(model, ElementStyles.DEFAULT_CLASS, out)
        for (c in entity.classes) compile(model, c, out)
        out.addAll(entity.styles)
        return out
    }

    /** What [entity] is drawn with: [declarations] resolved, the classes' from [classes]. */
    fun style(entity: ErEntity, classes: ClassStyleCache): ResolvedStyle {
        var style = classes.of(ElementStyles.DEFAULT_CLASS)
        for (c in entity.classes) style = ElementStyles.merge(style, classes.of(c))
        return ElementStyles.merge(style, ElementStyles.resolve(entity.styles))
    }

    /** What [subgraph] is drawn with: [declarations] resolved, the classes' from [classes]. */
    fun style(subgraph: ErSubgraph, classes: ClassStyleCache): ResolvedStyle {
        var style = ResolvedStyle.NONE
        for (c in subgraph.classes) style = ElementStyles.merge(style, classes.of(c))
        return ElementStyles.merge(style, ElementStyles.resolve(subgraph.styles))
    }

    /** A subgraph's declarations: its classes', then its `style`s. */
    fun declarations(model: ErModel, subgraph: ErSubgraph): List<String> {
        val out = ArrayList<String>()
        for (c in subgraph.classes) compile(model, c, out)
        out.addAll(subgraph.styles)
        return out
    }

    private fun compile(model: ErModel, name: String, out: MutableList<String>) {
        for (def in model.classDefs) {
            if (def.id != name) continue
            for (s in def.styles) out.add(MermaidLexing.jsTrim(s))
            for (s in def.textStyles) out.add(MermaidLexing.jsTrim(s))
            return
        }
    }

    /**
     * Text as drawn: Mermaid's `createText` reads every ER text as Markdown (marked: `**strong**`,
     * `*em*`), `<br>` as a line break; with [generics] (attribute cells, and the name of an entity with
     * attributes: erBox's `addText`), `~T~` as `<T>` first (Mermaid's parseGenericTypes). When that
     * changes the text, addText's work-around sets the label's `textContent` after rendering, which
     * leaves the text and drops the styles.
     */
    fun display(s: String, generics: Boolean): MarkdownText {
        val typed = if (generics) genericTypes(s) else s
        val drawn = MarkdownLabel.parse(MermaidLexing.breakLines(MermaidLexing.jsTrim(typed)))
        return if (typed == s) drawn else MarkdownText(drawn.text, emptyList())
    }

    private fun request(t: MarkdownText, size: Double, maxWidth: Double, weight: Int): TextRequest = TextRequest(t.text, size, maxWidth, weight, t.spans)

    private fun tildes(s: String): Int {
        var n = 0
        for (c in s) if (c == '~') n++
        return n
    }

    // Pairs tildes from the outside in: the first with the last, the second with the one before it.
    private fun pairTildes(s: String): String {
        val count = tildes(s)
        if (count <= 1) return s
        val lead = count % 2 != 0 && s.startsWith("~")
        val chars = s.toCharArray()
        val at = ArrayList<Int>()
        for (i in (if (lead) 1 else 0) until chars.size) if (chars[i] == '~') at.add(i)
        var lo = 0
        var hi = at.size - 1
        while (lo < hi) {
            chars[at[lo]] = '<'
            chars[at[hi]] = '>'
            lo++
            hi--
        }
        return String(chars)
    }

    /** `List~int~` as `List<int>`, with the quirks of Mermaid's parseGenericTypes around commas (Pele's generics.ts). */
    fun genericTypes(input: String): String {
        if (input.indexOf('~') < 0) return input
        val sets = ArrayList<String>()
        var from = 0
        for (i in input.indices) {
            if (input[i] == ',') {
                sets.add(input.substring(from, i))
                sets.add(",")
                from = i + 1
            }
        }
        sets.add(input.substring(from))
        val output = ArrayList<String>()
        var i = 0
        while (i < sets.size) {
            var set = sets[i]
            if (set == "," && i > 0 && i + 1 < sets.size && tildes(sets[i - 1]) == 1 && tildes(sets[i + 1]) == 1) {
                set = sets[i - 1] + "," + sets[i + 1]
                i++
                output.removeAt(output.size - 1)
            }
            output.add(pairTildes(set))
            i++
        }
        val b = StringBuilder()
        for (s in output) b.append(s)
        return b.toString()
    }

    /**
     * The text requests of [drawn]: per entity its name, then per attribute its type, name, keys and
     * comment (an empty cell gets none); per edge its label; per cluster its title. [nodeAt],
     * [cellAt] (four per attribute, -1 for none), [edgeAt] and [titleAt] index into the list.
     */
    class Requests(
        val requests: List<TextRequest>,
        val nodeAt: IntArray,
        val cellStart: IntArray,
        val cellAt: IntArray,
        val edgeAt: IntArray,
        val titleAt: IntArray,
    )

    fun requests(model: ErModel, drawn: Drawn, theme: Theme): Requests {
        val m = theme.metrics
        val requests = ArrayList<TextRequest>()
        val nodeAt = IntArray(drawn.entities.size)
        val cellStart = IntArray(drawn.entities.size)
        val cells = ArrayList<Int>()
        for (i in drawn.entities.indices) {
            val e = drawn.entities[i]
            val style = theme.sources.style(style(e, drawn.classes))
            val size = style.fontSize ?: m.fontSize
            val weight = style.fontWeight ?: SceneBuilder.LABEL_WEIGHT
            nodeAt[i] = requests.size
            // erBox draws a name without attributes with drawRect's label, which wraps at
            // `flowchart.wrappingWidth` (120 in 12.2.0); a header over attributes gets its own width
            // plus 100, so it never wraps.
            val nameWrap = if (e.attributes.isEmpty()) m.nodeLabelMaxWidth else Double.POSITIVE_INFINITY
            requests.add(request(display(e.label, e.attributes.isNotEmpty()), size, nameWrap, weight))
            cellStart[i] = cells.size
            for (a in e.attributes) {
                val texts = arrayOf(display(a.type, true), display(a.name, true), display(a.keys.joinToString(","), true), display(a.comment, true))
                for (t in texts) {
                    if (t.text.isEmpty()) {
                        cells.add(-1)
                    } else {
                        cells.add(requests.size)
                        requests.add(request(t, size, Double.POSITIVE_INFINITY, weight))
                    }
                }
            }
        }
        val edgeAt = IntArray(drawn.flow.edges.size)
        for (k in drawn.flow.edges.indices) {
            val label = drawn.flow.edges[k].label
            if (label == null) {
                edgeAt[k] = -1
            } else {
                edgeAt[k] = requests.size
                requests.add(request(display(label, false), m.fontSize, m.edgeLabelMaxWidth, SceneBuilder.LABEL_WEIGHT))
            }
        }
        val titleAt = IntArray(drawn.subgraphs.size)
        for (j in drawn.subgraphs.indices) {
            val title = drawn.subgraphs[j].title
            if (title.isEmpty()) {
                titleAt[j] = -1
            } else {
                titleAt[j] = requests.size
                requests.add(request(display(title, false), m.fontSize, Double.POSITIVE_INFINITY, SceneBuilder.LABEL_WEIGHT))
            }
        }
        return Requests(requests, nodeAt, cellStart, cells.toIntArray(), edgeAt, titleAt)
    }

    /**
     * [entity]'s box from its measured [name] and attribute [cells] (four per attribute, null for an
     * empty one). [loops] is the room its self-relationships take along the side they loop out of
     * (0 for none), the bottom when [below]: the box is at least that long there, as Pele grows it
     * (a box with attributes keeps its height).
     */
    fun box(entity: ErEntity, name: TextMeasurement, cells: List<TextMeasurement?>, loops: Double, below: Boolean, settings: ErSettings): EntityBox {
        // Mermaid's erBox: er.diagramPadding beside the texts and er.minEntityWidth for a box without
        // attributes; for one with them, er.diagramPadding beside the texts and er.entityPadding above
        // and below them, both times 1.25 (attributePadding, attributeTextPadding).
        val minEntityWidth = settings.minEntityWidth
        val minWidth = if (below && loops > 0.0 && loops + 8.0 > minEntityWidth) loops + 8.0 else minEntityWidth
        if (entity.attributes.isEmpty()) {
            val p = settings.diagramPadding
            var w = name.width + p * 2.0
            if (w < minWidth) w = minWidth
            var h = name.height + p * 1.5 * 2.0
            if (!below && loops > 0.0 && loops + 8.0 > h) h = loops + 8.0
            return EntityBox(w, h, h, DoubleArray(0), DoubleArray(0), DoubleArray(4), false, false)
        }
        val padding = attributePadding(settings)
        val textPadding = attributeTextPadding(settings)
        val headerHeight = name.height + textPadding
        val n = entity.attributes.size
        val rowTops = DoubleArray(n)
        val rowHeights = DoubleArray(n)
        val widths = DoubleArray(4)
        var widest = name.width
        var y = 0.0
        for (r in 0 until n) {
            var h = 0.0
            for (c in 0 until 4) {
                val cell = cells[r * 4 + c]
                val cw = cell?.width ?: 0.0
                val ch = cell?.height ?: 0.0
                if (cw + padding > widths[c]) widths[c] = cw + padding
                if (ch > h) h = ch
                if (cw > widest) widest = cw
            }
            rowTops[r] = y
            rowHeights[r] = h + textPadding
            y += h + textPadding
        }
        val keys = widths[2] > padding
        val comment = widths[3] > padding
        if (!keys) widths[2] = 0.0
        if (!comment) widths[3] = 0.0
        var sections = 4
        if (!keys) sections--
        if (!comment) sections--
        val sum = widths[0] + widths[1] + widths[2] + widths[3]
        val difference = name.width + padding * 2.0 - sum
        if (difference > 0.0) {
            widths[0] += difference / sections
            widths[1] += difference / sections
            if (widths[2] > 0.0) widths[2] += difference / sections
            if (widths[3] > 0.0) widths[3] += difference / sections
        }
        val columns = doubleArrayOf(0.0, widths[0], widths[0] + widths[1], widths[0] + widths[1] + widths[2])
        val total = widths[0] + widths[1] + widths[2] + widths[3]
        var w = widest + padding * 2.0
        if (total > w) w = total
        if (below && loops > 0.0 && loops + 8.0 > w) w = loops + 8.0
        return EntityBox(w, y + headerHeight, headerHeight, rowTops, rowHeights, columns, keys, comment)
    }

    /** The padding beside the texts of an entity with attributes: `er.diagramPadding` times 1.25. */
    fun attributePadding(settings: ErSettings): Double = settings.diagramPadding * ATTRIBUTE_PADDING_SCALE

    /** The padding above and below the texts of an entity with attributes: `er.entityPadding` times 1.25. */
    fun attributeTextPadding(settings: ErSettings): Double = settings.entityPadding * ATTRIBUTE_PADDING_SCALE

    /** [value] when it is set and not 0 (Mermaid's `||`), else [fallback]. */
    private fun spacing(value: Double?, fallback: Double): Double = if (value != null && value > 0.0) value else fallback

    /** The node spacing [settings] give: `er.nodeSpacing`, else Pele's 48. */
    fun layoutNodeSpacing(settings: ErSettings): Double = spacing(settings.nodeSpacing, NODE_SPACING)

    /** The rank spacing [settings] give: `er.rankSpacing`, else Mermaid's 80. */
    fun layoutRankSpacing(settings: ErSettings): Double = spacing(settings.rankSpacing, RANK_SPACING)

    /**
     * The layout's theme: [theme] with the spacing [settings] give, room beside entities for
     * self-relationships and no head room (Pele's ER layout).
     */
    fun layoutTheme(theme: Theme, settings: ErSettings): Theme {
        val m = theme.metrics
        val metrics = ThemeMetrics(
            m.fontSize, m.nodeLabelMaxWidth, m.nodeLabelMinWidth, m.edgeLabelMaxWidth, m.rectPaddingX, m.rectPaddingY,
            m.roundPadding, m.stadiumPaddingX, m.stadiumPaddingY, m.diamondPadding, m.circlePadding, layoutNodeSpacing(settings),
            layoutRankSpacing(settings), EDGE_SPACING, PORT_SPACING, CLUSTER_PADDING, m.diagramPadding, LOOP_ROOM, m.nodePadding,
        )
        return Theme(metrics, ThemeGeometry(arrowLength = 0.0), theme.light, theme.dark, theme.sources)
    }

    /** [Merfolk.scene] for an ER diagram. */
    fun scene(model: ErModel, measurer: TextMeasurer, theme: Theme, control: Control, viewport: Viewport, policy: LayoutPolicy): SceneResult {
        val drawn = drawn(model)
        val items = drawn.flow.nodes.size.toLong() + drawn.flow.clusters.size + drawn.flow.edges.size
        if (items > PeleLayout.MAX_ITEMS) {
            return SceneResult(null, listOf(Merfolk.tooLargeDiagnostic(drawn.flow, TooLarge(items, PeleLayout.MAX_ITEMS))))
        }
        // Each entity's and subgraph's style merges every class it names (a `class` statement may name
        // one many times) and reads its declarations, and every classDef is resolved once: one unit each.
        var styleWork = 0L
        for (e in model.entities) styleWork += e.classes.size.toLong() + e.styles.size
        for (s in model.subgraphs) styleWork += s.classes.size.toLong() + s.styles.size
        for (d in model.classDefs) styleWork += d.styles.size.toLong() + d.textStyles.size
        if (!control.charge(styleWork)) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        val req = requests(model, drawn, theme)
        if (!control.charge(req.requests.size.toLong())) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        var fallback = false
        var measured = Planner.measureOnce(measurer, req.requests)
        if (!control.charge(0)) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        if (measured == null) {
            fallback = true
            measured = TestTextMeasurer().measure(req.requests)
        }
        // Whether each entity's and subgraph's self-relationships loop out of its bottom (the flow it
        // is laid out in runs across) or its side, worked out once by the layout's own rule, for the
        // box and the loops alike: entity i at i, subgraph j after the entities.
        val below = LayoutFlowchart.flowsSideways(drawn.flow, model.direction)
        // The room each entity's self-relationships take along its side: a band each.
        val loopRoom = DoubleArray(drawn.entities.size)
        val entityAt = HashMap<String, Int>() // lookup only, never iterated
        for (i in drawn.entities.indices) entityAt[drawn.entities[i].name] = i
        for (k in drawn.flow.edges.indices) {
            val edge = drawn.flow.edges[k]
            if (edge.from != edge.to) continue
            val i = entityAt[edge.from] ?: continue
            val at = req.edgeAt[k]
            var band = if (at < 0) 0.0 else if (below[i]) measured[at].width + 12.0 else measured[at].height + 6.0
            if (band < LOOP_BAND) band = LOOP_BAND
            loopRoom[i] += band
        }
        val boxes = ArrayList<EntityBox>(drawn.entities.size)
        val shapes = ArrayList<LayoutNodeInput>(drawn.entities.size)
        for (i in drawn.entities.indices) {
            val e = drawn.entities[i]
            val cells = ArrayList<TextMeasurement?>(e.attributes.size * 4)
            for (k in 0 until e.attributes.size * 4) {
                val at = req.cellAt[req.cellStart[i] + k]
                cells.add(if (at < 0) null else measured[at])
            }
            val b = box(e, measured[req.nodeAt[i]], cells, loopRoom[i], below[i], model.settings)
            boxes.add(b)
            shapes.add(LayoutNodeInput(b.width, b.height, Boundary.BOX, 0.0))
        }
        val edgeLabels = ArrayList<TextMeasurement?>(drawn.flow.edges.size)
        for (k in drawn.flow.edges.indices) edgeLabels.add(if (req.edgeAt[k] < 0) null else measured[req.edgeAt[k]])
        val titles = ArrayList<TextMeasurement?>(drawn.subgraphs.size)
        for (j in drawn.subgraphs.indices) titles.add(if (req.titleAt[j] < 0) null else measured[req.titleAt[j]])
        val lt = layoutTheme(theme, model.settings)
        val outcome = LayoutFlowchart.layout(drawn.flow, shapes, edgeLabels, titles, lt, control, LayoutSpacing.of(lt.metrics), model.direction)
        if (control.stopReason != null) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        val layout = outcome.layout ?: return SceneResult(null, listOf(Merfolk.layoutFailedDiagnostic(outcome.error, Merfolk.diagramRange(drawn.flow))))
        val budget = viewport.budget(theme.metrics.fontSize)
        val floor = viewport.widthClass.floor
        val fitSize = if (!viewport.widthClass.isBounded || !(layout.width > floor)) theme.metrics.fontSize else theme.metrics.fontSize * (floor / layout.width)
        val report = AdaptationReport(
            emptyList(), fallback, policy, viewport.widthClass, model.direction, null, 0, layout.width <= budget, fitSize, 1, 1,
            AdaptationDecision.NONE,
        )
        val scene = build(model, drawn, req, measured, boxes, below, layout, theme, control, report)
        if (control.stopReason != null) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        return SceneResult(scene, emptyList())
    }

    private fun build(
        model: ErModel,
        drawn: Drawn,
        req: Requests,
        measured: List<TextMeasurement>,
        boxes: List<EntityBox>,
        below: BooleanArray,
        layout: PositionedLayout,
        theme: Theme,
        control: Control,
        report: AdaptationReport,
    ): Scene {
        val g = theme.geometry
        val settings = model.settings
        val flow = drawn.flow
        val nn = flow.nodes.size
        val nc = flow.clusters.size
        val lineColor = ColorRef.Token(Tokens.LINE_COLOR)
        val textColor = ColorRef.Token(Tokens.NODE_TEXT_COLOR)
        val background = ColorRef.Token(Tokens.MAIN_BKG)
        val shadow = ColorRef.Token(Tokens.SHADOW_COLOR)
        val reading = SceneBuilder.readingOrder(flow, layout, model.direction)

        val endIndex = HashMap<String, Int>() // lookup only, never iterated
        for (i in 0 until nn) endIndex[flow.nodes[i].id] = i
        for (j in 0 until nc) endIndex[flow.clusters[j].id] = nn + j
        val clusterIndex = HashMap<String, Int>() // lookup only, never iterated
        for (j in 0 until nc) clusterIndex[flow.clusters[j].id] = j

        // Subgraphs, outer before inner, as the flowchart scene draws clusters. Mermaid's ER styles
        // stamp no palette slot on them: `clusterBkg` fill and, under neo, a `nodeBorder` outline.
        val clusterOps = ArrayList<DrawOp>()
        val titleOps = ArrayList<DrawOp>()
        val depth = IntArray(nc)
        for (j in 0 until nc) {
            var d = 0
            var p = flow.clusters[j].parent
            while (p != null && d <= nc) {
                d++
                val k = clusterIndex[p] ?: break
                p = flow.clusters[k].parent
            }
            depth[j] = d
        }
        val order = ArrayList<Int>(nc)
        for (j in nc - 1 downTo 0) order.add(j)
        val sorted = order.sortedWith(Comparator { a, b -> if (depth[a] != depth[b]) depth[a].compareTo(depth[b]) else b.compareTo(a) })
        for (j in sorted) {
            if (!control.charge(1)) break
            val s = drawn.subgraphs[j]
            val placed = layout.clusters[j]
            val box = placed.box
            val style = theme.sources.style(style(s, drawn.classes))
            val fill = paint(style.fill, ColorRef.Token(Tokens.CLUSTER_BKG))
            val border = stroke(style, ColorRef.Token(Tokens.NODE_BORDER), g.clusterStrokeWidth)
            val ops = ArrayList<DrawOp>(3)
            if (fill != null) ops.add(DrawOp.Rect(box.x + g.shadowOffsetX, box.y + g.shadowOffsetY, box.width, box.height, 0.0, shadow, null))
            ops.add(DrawOp.Rect(box.x, box.y, box.width, box.height, 0.0, fill, border))
            val at = req.titleAt[j]
            if (at >= 0) {
                val color = literal(style.color) ?: ColorRef.Token(Tokens.TITLE_COLOR)
                val text = SceneText.centered(req.requests[at], measured[at], placed.titleX, placed.titleY, color)
                if (placed.titleOverEdges) {
                    val b = text.box
                    val patch = DrawOp.Rect(b.x - SceneBuilder.TITLE_PATCH, b.y, b.width + 2 * SceneBuilder.TITLE_PATCH, b.height, 0.0, fill, null)
                    titleOps.add(DrawOp.Group(s.elementId, if (fill == null) listOf(text) else listOf(patch, text)))
                } else {
                    ops.add(text)
                }
            }
            clusterOps.add(DrawOp.Group(s.elementId, ops))
        }

        // How far from each side of each entity and subgraph its relationships run straight: as far as
        // the longest marker there reaches, so that none turns sooner than its neighbour (Pele's ER
        // renderer draws a straight stub for the marker and the curve after it).
        val reach = HashMap<Int, Double>() // lookup only, never iterated
        for (k in model.relationships.indices) {
            val e = drawn.edgeOf[k]
            if (e < 0) continue
            val routed = layout.edges[e] as? PositionedEdge.Route ?: continue
            if (routed.points.size < 2) continue
            val r = model.relationships[k]
            val to = endIndex[r.entityB] ?: -1
            val from = endIndex[r.entityA] ?: -1
            if (to >= 0 && routed.endSide >= 0) {
                val key = to * 4 + routed.endSide
                val v = markerReach(r.cardA)
                if (v > (reach[key] ?: 0.0)) reach[key] = v
            }
            if (from >= 0 && routed.startSide >= 0) {
                val key = from * 4 + routed.startSide
                val v = markerReach(r.cardB)
                if (v > (reach[key] ?: 0.0)) reach[key] = v
            }
        }
        fun reachOf(end: Int, side: Int): Double = if (side >= 0 && end >= 0) (reach[end * 4 + side] ?: 0.0) else 0.0

        // Self-relationships of each entity, in order: each takes a band along the side it loops out of.
        val loops = HashMap<Int, ArrayList<Int>>() // lookup only, never iterated
        for (k in model.relationships.indices) {
            val e = drawn.edgeOf[k]
            if (e < 0 || layout.edges[e] !is PositionedEdge.Loop) continue
            val end = endIndex[model.relationships[k].entityA] ?: continue
            loops.getOrPut(end) { ArrayList() }.add(k)
        }
        val loopAt = DoubleArray(model.relationships.size)
        val loopBand = DoubleArray(model.relationships.size)
        for (end in 0 until nn + nc) {
            val own = loops[end] ?: continue
            var total = 0.0
            for (k in own) {
                val at = req.edgeAt[drawn.edgeOf[k]]
                val lw = if (at < 0) 0.0 else measured[at].width
                val lh = if (at < 0) 0.0 else measured[at].height
                var band = if (below[end]) lw + 12.0 else lh + 6.0
                if (band < LOOP_BAND) band = LOOP_BAND
                loopBand[k] = band
                total += band
            }
            val side = if (end < nn) (if (below[end]) layout.nodes[end].width else layout.nodes[end].height) else {
                val b = layout.clusters[end - nn].box
                if (below[end]) b.width else b.height
            }
            var room = side - 8.0
            if (room < 0.0) room = 0.0
            var scale = room / total
            if (scale > 1.0) scale = 1.0
            var at = -total * scale / 2.0
            for (k in own) {
                loopBand[k] = loopBand[k] * scale
                loopAt[k] = at + loopBand[k] / 2.0
                at += loopBand[k]
            }
        }

        val edgeOps = ArrayList<DrawOp>()
        val labelOps = ArrayList<DrawOp>()
        val edgeElements = ArrayList<SceneElement>()
        val width = g.strokeWidth
        for (k in model.relationships.indices) {
            val e = drawn.edgeOf[k]
            if (e < 0) continue
            if (!control.charge(1)) break
            val r = model.relationships[k]
            val routed = layout.edges[e]
            val from = endIndex[r.entityA] ?: -1
            val to = endIndex[r.entityB] ?: -1
            val dash = if (r.identifying) emptyList() else listOf(DASH, DASH)
            val lineStroke = Stroke(lineColor, width, dash)
            val ops = ArrayList<DrawOp>()
            val hit = ArrayList<Point>()
            val bounds = ArrayList<Point>()
            val at = req.edgeAt[e]
            var labelBox: Box? = null
            var sx = 0.0
            var sy = 0.0
            var sdx = 0.0
            var sdy = 0.0
            var ex = 0.0
            var ey = 0.0
            var edx = 0.0
            var edy = 0.0
            var drawnLine = false
            if (routed is PositionedEdge.Loop && from >= 0) {
                // Pele's ER loop: out straight, a turn, and back, in the band this loop has on the side.
                val cx: Double
                val cy: Double
                val w: Double
                val h: Double
                if (from < nn) {
                    cx = layout.nodes[from].centerX
                    cy = layout.nodes[from].centerY
                    w = layout.nodes[from].width
                    h = layout.nodes[from].height
                } else {
                    val b = layout.clusters[from - nn].box
                    cx = b.x + b.width / 2.0
                    cy = b.y + b.height / 2.0
                    w = b.width
                    h = b.height
                }
                var spread = loopBand[k] / 2.0 - 6.0
                if (spread > LOOP_SPREAD) spread = LOOP_SPREAD
                if (spread < 1.0) spread = 1.0
                val far = LOOP_STRAIGHT + LOOP * 0.75 + LOOP_LABEL_GAP
                val commands = ArrayList<PathCommand>(4)
                val lw = if (at < 0) 0.0 else measured[at].width
                val lh = if (at < 0) 0.0 else measured[at].height
                var lx: Double
                var ly: Double
                if (below[from]) {
                    val x = cx + loopAt[k]
                    val y = cy + h / 2.0
                    val turn = y + LOOP_STRAIGHT
                    val out = turn + LOOP
                    commands.add(PathCommand.MoveTo(x - spread, y))
                    commands.add(PathCommand.LineTo(x - spread, turn))
                    commands.add(PathCommand.CubicTo(x - spread, out, x + spread, out, x + spread, turn))
                    commands.add(PathCommand.LineTo(x + spread, y))
                    sx = x - spread
                    sy = y
                    sdx = 0.0
                    sdy = -1.0
                    ex = x + spread
                    ey = y
                    edx = 0.0
                    edy = -1.0
                    lx = x
                    ly = y + far + lh / 2.0
                } else {
                    val x = cx + w / 2.0
                    val y = cy + loopAt[k]
                    val turn = x + LOOP_STRAIGHT
                    val out = turn + LOOP
                    commands.add(PathCommand.MoveTo(x, y - spread))
                    commands.add(PathCommand.LineTo(turn, y - spread))
                    commands.add(PathCommand.CubicTo(out, y - spread, out, y + spread, turn, y + spread))
                    commands.add(PathCommand.LineTo(x, y + spread))
                    sx = x
                    sy = y - spread
                    sdx = -1.0
                    sdy = 0.0
                    ex = x
                    ey = y + spread
                    edx = -1.0
                    edy = 0.0
                    lx = x + far + lw / 2.0
                    ly = y
                }
                ops.add(DrawOp.Path(commands, null, lineStroke))
                piecesOf(commands, hit)
                bounds.addAll(hit)
                if (at >= 0) labelBox = Box(lx - (lw + LayoutFlowchart.LABEL_PATCH_X) / 2.0, ly - lh / 2.0, lw + LayoutFlowchart.LABEL_PATCH_X, lh)
                drawnLine = true
            } else if (routed is PositionedEdge.Route && routed.points.size >= 2 && routed.axes.size == routed.points.size) {
                val route = DoubleArray(routed.points.size * 3)
                for (q in routed.points.indices) {
                    route[3 * q] = routed.points[q].x
                    route[3 * q + 1] = routed.points[q].y
                    route[3 * q + 2] = routed.axes[q].toDouble()
                }
                // A straight route needs no stub; any other curves only past each end's stub.
                val n = route.size
                val dx = abs(route[n - 3] - route[0])
                val dy = abs(route[n - 2] - route[1])
                val direct = n == 6 && (dx < 0.01 || dy < 0.01)
                val startStub = if (direct) 0.0 else reachOf(from, routed.startSide)
                val endStub = if (direct) 0.0 else reachOf(to, routed.endSide)
                val path = routePath(route, null, startStub, endStub)
                val commands = ArrayList<PathCommand>()
                if (startStub > 0.0) commands.add(PathCommand.MoveTo(path.sx, path.sy))
                val curve = commands(path, hit)
                for (q in curve.indices) {
                    val c = curve[q]
                    if (q == 0 && startStub > 0.0 && c is PathCommand.MoveTo) {
                        commands.add(PathCommand.LineTo(c.x, c.y))
                    } else {
                        commands.add(c)
                    }
                }
                if (endStub > 0.0) commands.add(PathCommand.LineTo(path.ex, path.ey))
                if (startStub > 0.0) hit.add(0, Point(path.sx, path.sy))
                if (endStub > 0.0) hit.add(Point(path.ex, path.ey))
                ops.add(DrawOp.Path(commands, null, lineStroke))
                bounds.addAll(hit)
                sx = path.sx
                sy = path.sy
                sdx = path.sdx
                sdy = path.sdy
                ex = path.ex
                ey = path.ey
                edx = path.edx
                edy = path.edy
                labelBox = routed.label
                drawnLine = true
            }
            if (drawnLine) {
                // cardB is at entityA's end (the start), cardA at entityB's (the end), as Mermaid draws them.
                val startKind = marker(r.cardB)
                if (startKind != null) {
                    val placed = SceneMarkers.place(startKind, sx, sy, sdx, sdy, lineColor, background)
                    ops.addAll(widened(placed.ops, width))
                    bounds.addAll(placed.points)
                }
                val endKind = marker(r.cardA)
                if (endKind != null) {
                    val placed = SceneMarkers.place(endKind, ex, ey, edx, edy, lineColor, background)
                    ops.addAll(widened(placed.ops, width))
                    bounds.addAll(placed.points)
                }
            }
            edgeOps.add(DrawOp.Group(r.elementId, ops))
            val label = labelBox
            if (label != null && at >= 0) {
                val group = ArrayList<DrawOp>(2)
                group.add(DrawOp.Rect(label.x, label.y, label.width, label.height, 0.0, ColorRef.Token(Tokens.ER_EDGE_LABEL_BACKGROUND), null))
                group.add(SceneText.centered(req.requests[at], measured[at], label.x + label.width / 2.0, label.y + label.height / 2.0, textColor))
                labelOps.add(DrawOp.Group(r.elementId, group))
                bounds.add(Point(label.x, label.y))
                bounds.add(Point(label.x + label.width, label.y + label.height))
            }
            var spoken = endLabel(drawn, from) + " to " + endLabel(drawn, to) + ", " + words(r.cardB) + " to " + words(r.cardA)
            if (!r.identifying) spoken += ", non-identifying"
            if (r.role.isNotEmpty()) spoken += ": " + speakable(r.role, false)
            edgeElements.add(
                SceneElement(r.elementId, ElementKind.EDGE, Boxes.boundsOf(bounds), HitShape.Polyline(hit, width / 2.0), label, spoken, reading[nn + nc + e], null, r.range),
            )
        }

        val nodeOps = ArrayList<DrawOp>()
        val nodeElements = ArrayList<SceneElement>()
        for (i in 0 until nn) {
            if (!control.charge(1)) break
            val entity = drawn.entities[i]
            val b = boxes[i]
            val placed = layout.nodes[i]
            val style = theme.sources.style(style(entity, drawn.classes))
            val s = i % Tokens.CLUSTER_SLOTS
            val fill = paint(style.fill, ColorRef.Token(Tokens.clusterFill(s)))
            val borderColor = paint(style.stroke, ColorRef.Token(Tokens.clusterBorder(s)))
            val border = stroke(style, ColorRef.Token(Tokens.clusterBorder(s)), g.strokeWidth)
            val color = literal(style.color) ?: textColor
            val x = placed.centerX - b.width / 2.0
            val y = placed.centerY - b.height / 2.0
            val ops = ArrayList<DrawOp>()
            if (fill != null) ops.add(DrawOp.Rect(x + g.shadowOffsetX, y + g.shadowOffsetY, b.width, b.height, 0.0, shadow, null))
            ops.add(DrawOp.Rect(x, y, b.width, b.height, 0.0, fill, border))
            val nameAt = req.nodeAt[i]
            val name = measured[nameAt]
            if (entity.attributes.isEmpty()) {
                ops.add(SceneText.centered(req.requests[nameAt], name, placed.centerX, placed.centerY, color))
            } else {
                ops.add(SceneText.placed(req.requests[nameAt], name, placed.centerX - name.width / 2.0, y + attributeTextPadding(settings) / 2.0, name.width, TextAlign.CENTER, color))
                // Dividers: under the header, between the rows (Mermaid outlines each row's rectangle,
                // `row-rect-odd` and `row-rect-even`) and between the columns drawn.
                if (borderColor != null) {
                    // As wide as the outline: each row rectangle takes the entity's stroke width.
                    val divider = Stroke(borderColor, border?.width ?: g.strokeWidth, emptyList())
                    val top = y + b.headerHeight
                    val bottom = y + b.height
                    val lines = ArrayList<PathCommand>()
                    lines.add(PathCommand.MoveTo(x, top))
                    lines.add(PathCommand.LineTo(x + b.width, top))
                    for (r in 1 until b.rowTops.size) {
                        lines.add(PathCommand.MoveTo(x, top + b.rowTops[r]))
                        lines.add(PathCommand.LineTo(x + b.width, top + b.rowTops[r]))
                    }
                    lines.add(PathCommand.MoveTo(x + b.columns[1], top))
                    lines.add(PathCommand.LineTo(x + b.columns[1], bottom))
                    if (b.keys) {
                        lines.add(PathCommand.MoveTo(x + b.columns[2], top))
                        lines.add(PathCommand.LineTo(x + b.columns[2], bottom))
                    }
                    if (b.comment) {
                        lines.add(PathCommand.MoveTo(x + b.columns[3], top))
                        lines.add(PathCommand.LineTo(x + b.columns[3], bottom))
                    }
                    ops.add(DrawOp.Path(lines, null, divider))
                }
                for (r in entity.attributes.indices) {
                    val top = y + b.headerHeight + b.rowTops[r] + attributeTextPadding(settings) / 2.0
                    for (c in 0 until 4) {
                        val cellAt = req.cellAt[req.cellStart[i] + r * 4 + c]
                        if (cellAt < 0) continue
                        val m = measured[cellAt]
                        ops.add(SceneText.placed(req.requests[cellAt], m, x + attributePadding(settings) / 2.0 + b.columns[c], top, m.width, TextAlign.LEFT, color))
                    }
                }
            }
            nodeOps.add(DrawOp.Group(entity.elementId, ops))
            val box = Box(x, y, b.width, b.height)
            val parent = flow.nodes[i].parent?.let { p -> clusterIndex[p]?.let { flow.clusters[it].elementId } }
            nodeElements.add(
                SceneElement(entity.elementId, ElementKind.NODE, box, HitShape.RoundedRect(box, 0.0), null, spokenEntity(entity), reading[i], parent, entity.range),
            )
        }

        val clusterElements = ArrayList<SceneElement>()
        for (j in 0 until nc) {
            if (!control.charge(1)) break
            val s = drawn.subgraphs[j]
            val box = layout.clusters[j].box
            val parent = flow.clusters[j].parent?.let { p -> clusterIndex[p]?.let { flow.clusters[it].elementId } }
            clusterElements.add(SceneElement(s.elementId, ElementKind.CLUSTER, box, HitShape.RoundedRect(box, 0.0), null, speakable(s.title, false), reading[nn + j], parent, s.range))
        }

        val ops = ArrayList<DrawOp>(clusterOps.size + edgeOps.size + titleOps.size + labelOps.size + nodeOps.size)
        ops.addAll(clusterOps)
        ops.addAll(edgeOps)
        ops.addAll(titleOps)
        ops.addAll(labelOps)
        ops.addAll(nodeOps)
        val elements = ArrayList<SceneElement>(nodeElements.size + edgeElements.size + clusterElements.size)
        elements.addAll(nodeElements)
        elements.addAll(edgeElements)
        elements.addAll(clusterElements)
        val sourceTheme = ArrayList<ThemeOverride>(model.themeVariables.size)
        for (v in theme.sources.variables(model.themeVariables)) sourceTheme.add(ThemeOverride(v.name, v.value, v.range))
        var light = theme.light
        var dark = theme.dark
        if (sourceTheme.isNotEmpty()) {
            light = ThemeResolver.forScene(false, sourceTheme, control).palette(theme.light)
            dark = ThemeResolver.forScene(true, sourceTheme, control).palette(theme.dark)
        }
        // Self-relationships of a subgraph hang outside its box, and may reach past the layout.
        var right = layout.width
        var bottom = layout.height
        for (el in edgeElements) {
            val bx = el.bounds
            if (bx.x + bx.width + theme.metrics.diagramPadding > right) right = ceilOf(bx.x + bx.width + theme.metrics.diagramPadding)
            if (bx.y + bx.height + theme.metrics.diagramPadding > bottom) bottom = ceilOf(bx.y + bx.height + theme.metrics.diagramPadding)
        }
        return Scene(right, bottom, light, dark, ops, elements, report, model.accTitle ?: model.title, model.accDescr, sourceTheme)
    }

    private fun ceilOf(v: Double): Double = ceil(v)

    /** [ops] (a marker's) with their outlines [width] wide, as Mermaid's neo markers are as wide as the line. */
    fun widened(ops: List<DrawOp>, width: Double): List<DrawOp> {
        val out = ArrayList<DrawOp>(ops.size)
        for (op in ops) {
            out.add(
                when (op) {
                    is DrawOp.Path -> DrawOp.Path(op.commands, op.fill, op.stroke?.let { Stroke(it.color, width, it.dash) })
                    is DrawOp.Ellipse -> DrawOp.Ellipse(op.centerX, op.centerY, op.radiusX, op.radiusY, op.fill, op.stroke?.let { Stroke(it.color, width, it.dash) })
                    else -> op
                },
            )
        }
        return out
    }

    /** What an entity is read as: its name, then its attributes. */
    private fun spokenEntity(e: ErEntity): String {
        val b = StringBuilder(speakable(e.label, e.attributes.isNotEmpty()))
        for (k in e.attributes.indices) {
            val a = e.attributes[k]
            b.append(if (k == 0) ": " else ", ")
            b.append(speakable(a.type, true)).append(' ').append(speakable(a.name, true))
            if (a.keys.isNotEmpty()) b.append(" (").append(a.keys.joinToString(", ")).append(')')
            if (a.comment.isNotEmpty()) b.append(", ").append(speakable(a.comment, true))
        }
        return b.toString()
    }

    private fun endLabel(drawn: Drawn, end: Int): String {
        if (end < 0) return ""
        if (end < drawn.entities.size) return speakable(drawn.entities[end].label, drawn.entities[end].attributes.isNotEmpty())
        return speakable(drawn.subgraphs[end - drawn.entities.size].title, false)
    }

    /** [s] as read aloud: as drawn ([display]), on one line. */
    private fun speakable(s: String, generics: Boolean): String = LabelText.oneLine(display(s, generics).text)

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

    /** The points of [commands] for a hit shape: each curve as [CURVE_PIECES] straight pieces. */
    fun piecesOf(commands: List<PathCommand>, hit: MutableList<Point>) {
        var atX = 0.0
        var atY = 0.0
        for (c in commands) {
            when (c) {
                is PathCommand.MoveTo -> {
                    hit.add(Point(c.x, c.y))
                    atX = c.x
                    atY = c.y
                }
                is PathCommand.LineTo -> {
                    hit.add(Point(c.x, c.y))
                    atX = c.x
                    atY = c.y
                }
                is PathCommand.CubicTo -> {
                    cubicPieces(atX, atY, c.x1, c.y1, c.x2, c.y2, c.x, c.y, hit)
                    atX = c.x
                    atY = c.y
                }
                is PathCommand.Close -> {}
            }
        }
    }

    private fun cubicPieces(x0: Double, y0: Double, x1: Double, y1: Double, x2: Double, y2: Double, x: Double, y: Double, hit: MutableList<Point>) {
        for (k in 1..CURVE_PIECES) {
            val t = k.toDouble() / CURVE_PIECES
            val u = 1.0 - t
            val b0 = u * u * u
            val b1 = 3.0 * u * u * t
            val b2 = 3.0 * u * t * t
            val b3 = t * t * t
            hit.add(Point(b0 * x0 + b1 * x1 + b2 * x2 + b3 * x, b0 * y0 + b1 * y1 + b2 * y2 + b3 * y))
        }
    }

    /** [path] as scene commands, the points of its hit shape added to [hit] (SceneBuilder's, for Pele's paths). */
    fun commands(path: EdgePath, hit: MutableList<Point>): List<PathCommand> {
        val out = ArrayList<PathCommand>(path.ops.size)
        var a = 0
        var atX = 0.0
        var atY = 0.0
        for (op in path.ops) {
            when (op) {
                PathOp.MOVE, PathOp.LINE -> {
                    val x = path.args[a]
                    val y = path.args[a + 1]
                    a += 2
                    out.add(if (op == PathOp.MOVE) PathCommand.MoveTo(x, y) else PathCommand.LineTo(x, y))
                    hit.add(Point(x, y))
                    atX = x
                    atY = y
                }
                else -> {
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
                    cubicPieces(atX, atY, x1, y1, x2, y2, x, y, hit)
                    atX = x
                    atY = y
                }
            }
        }
        return out
    }

    /**
     * The size guess for [model] before anything is measured (EstimatedSize): entities as boxes of
     * a typical width, as tall as their rows, in a grid of up to six across, with the ER spacing.
     */
    fun estimate(model: ErModel): EstimatedSize {
        val n = model.entities.size
        if (n == 0) return EstimatedSize.ZERO
        val m = Theme.NEO_LITE.metrics
        val line = m.fontSize * 1.25
        var rows = 0
        var withRows = 0
        for (e in model.entities) {
            rows += e.attributes.size
            if (e.attributes.isNotEmpty()) withRows++
        }
        val plain = n - withRows
        // The average box: a header and its share of the rows, or a name alone.
        val s = model.settings
        val rowPadding = attributeTextPadding(s)
        val tallBox = line + rowPadding + (if (withRows == 0) 0.0 else rows.toDouble() / withRows * (line + rowPadding))
        val shortBox = line + s.diagramPadding * 3.0
        val boxHeight = (tallBox * withRows + shortBox * plain) / n
        // A box without attributes is about its minimum and its padding; one with them about 1.8 times
        // the default minimum, its three columns each as much wider as the padding is.
        val boxWidth = if (withRows == 0) {
            (if (s.minEntityWidth > DEFAULT_ENTITY_WIDTH) s.minEntityWidth else DEFAULT_ENTITY_WIDTH) + s.diagramPadding
        } else {
            DEFAULT_ENTITY_WIDTH * 1.8 + (attributePadding(s) - DEFAULT_PADDING) * 3.0
        }
        val e = model.relationships.size
        var labelled = 0
        for (r in model.relationships) if (r.role.isNotEmpty()) labelled++
        val breadth = 1 + (n - 1) / 6
        val ranks = (n + breadth - 1) / breadth
        val horizontal = model.direction == FlowDirection.LR || model.direction == FlowDirection.RL
        val labelRoom = if (horizontal) m.nodeLabelMinWidth / 2.0 else line
        val share = if (e == 0) 0.0 else labelled.toDouble() / e.toDouble()
        val rankGap = layoutRankSpacing(s) + labelRoom * share
        val nodeGap = layoutNodeSpacing(s)
        val pad = m.diagramPadding * 2.0
        val across = breadth.toDouble()
        val along = ranks.toDouble()
        return if (horizontal) {
            EstimatedSize(pad + along * boxWidth + (along - 1.0) * rankGap, pad + across * boxHeight + (across - 1.0) * nodeGap)
        } else {
            EstimatedSize(pad + across * boxWidth + (across - 1.0) * nodeGap, pad + along * boxHeight + (along - 1.0) * rankGap)
        }
    }
}
