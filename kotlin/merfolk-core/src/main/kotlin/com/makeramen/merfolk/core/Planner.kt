package com.makeramen.merfolk.core

import com.makeramen.merfolk.core.layout.pele.PeleLayout
import kotlin.math.sqrt

// Measure and plan: internal tier. Port changes line by line to Planner.swift.
//
// The planner sits above measurement (native architecture doc, section 5): it builds one batch of
// text requests, calls the measurer once, sizes the nodes, and runs the layout (the Pele port,
// through LayoutFlowchart). No adaptations are applied yet; the slot where they go is marked below.

/** What the planner changed to fit the viewport, for the host and for tests. */
@MerfolkInternal
public class AdaptationReport(
    /** Adaptations applied, in order. Always empty so far. */
    public val adaptations: List<String>,
    /**
     * True when the host's measurer threw, returned the wrong count or a non-finite or negative size,
     * so every label was measured with [TestTextMeasurer] instead (section 4: never mix two metric
     * systems in one layout).
     */
    public val measurerFallback: Boolean,
)

/** One batch of measure requests and which request each label uses. */
@MerfolkInternal
public class LabelBatch(
    /**
     * Distinct requests in first-use order: node labels in node order, then edge labels in edge
     * order, then cluster titles in cluster order.
     */
    public val requests: List<TextRequest>,
    /** Index into [requests] for each node. */
    public val nodeRequest: List<Int>,
    /** Index into [requests] for each edge, or -1 for an edge without a label. */
    public val edgeRequest: List<Int>,
    /** Index into [requests] for each cluster, or -1 for a cluster with an empty title. */
    public val clusterRequest: List<Int>,
)

/** A flowchart with its label measurements and its layout. */
@MerfolkInternal
public class PlannedLayout(
    public val model: FlowchartModel,
    /** One per node. */
    public val nodeLabels: List<TextMeasurement>,
    /** One per edge; null for an edge without a label. */
    public val edgeLabels: List<TextMeasurement?>,
    /** One per cluster; null for a cluster with an empty title. */
    public val clusterTitles: List<TextMeasurement?>,
    /** Each node's drawn size and outline, in model order. */
    public val shapes: List<LayoutNodeInput>,
    public val layout: PositionedLayout,
    public val report: AdaptationReport,
    /** The requests the labels were measured with; the scene draws their spans and direction. */
    public val labels: LabelBatch,
    /** Each node's, edge's and cluster's style ([ElementStyles]), in model order; empty lists draw the theme's. */
    public val nodeStyles: List<ResolvedStyle> = emptyList(),
    public val edgeStyles: List<ResolvedStyle> = emptyList(),
    public val clusterStyles: List<ResolvedStyle> = emptyList(),
) {
    public fun nodeStyle(i: Int): ResolvedStyle = if (i < nodeStyles.size) nodeStyles[i] else ResolvedStyle.NONE

    public fun edgeStyle(i: Int): ResolvedStyle = if (i < edgeStyles.size) edgeStyles[i] else ResolvedStyle.NONE

    public fun clusterStyle(i: Int): ResolvedStyle = if (i < clusterStyles.size) clusterStyles[i] else ResolvedStyle.NONE
}

/**
 * A plan, or why there is none. [tooLarge] is set when the diagram is over the layout's size cap
 * (`MF3006`). Otherwise [error] is "stopped" when the [Control] stopped the work, or says what was
 * wrong with the layout's input (a bug: an internal error).
 */
@MerfolkInternal
public class PlanOutcome(public val planned: PlannedLayout?, public val error: String?, public val tooLarge: TooLarge? = null)

@MerfolkInternal
public class Planner(public val theme: Theme) {
    /**
     * Measures, sizes and lays out [model]: labels with the spans the model carries (Markdown) and the
     * size, weight and slant of each element's style, with the source config's spacings and wrap
     * width. Calls [measurer] at most once. When [control] stops the work, the outcome has no plan and
     * [Control.stopReason] says why.
     */
    public fun run(
        model: FlowchartModel,
        measurer: TextMeasurer,
        control: Control = Control(),
    ): PlanOutcome {
        // The layout's size cap counts nodes, clusters and edges, so it is checked before anything
        // is measured: a diagram too large to lay out costs no measuring.
        val items = model.nodes.size.toLong() + model.clusters.size.toLong() + model.edges.size.toLong()
        if (items > PeleLayout.MAX_ITEMS.toLong()) {
            return PlanOutcome(null, "too many nodes, clusters and edges to lay out ($items)", TooLarge(items, PeleLayout.MAX_ITEMS))
        }
        val theme = configured(this.theme, model.config)
        val nodeStyles = ArrayList<ResolvedStyle>(model.nodes.size)
        for (node in model.nodes) nodeStyles.add(ElementStyles.resolve(ElementStyles.node(model, node)))
        val edgeStyles = ArrayList<ResolvedStyle>(model.edges.size)
        for (edge in model.edges) edgeStyles.add(ElementStyles.resolve(ElementStyles.edge(model, edge)))
        val clusterStyles = ArrayList<ResolvedStyle>(model.clusters.size)
        for (cluster in model.clusters) clusterStyles.add(ElementStyles.resolve(ElementStyles.cluster(model, cluster)))
        val batch = labelBatch(model, theme.metrics, nodeStyles, edgeStyles, clusterStyles)
        if (!control.charge(batch.requests.size.toLong())) return PlanOutcome(null, "stopped")
        var fallback = false
        var measurements = measureOnce(measurer, batch.requests)
        // Measuring is the host's code and may be slow: check again before laying out.
        if (!control.charge(0)) return PlanOutcome(null, "stopped")
        if (measurements == null) {
            fallback = true
            measurements = TestTextMeasurer().measure(batch.requests)
        }

        // Planner slot. No adaptations yet. Later rules (fit to width, re-wrapping labels from their
        // break widths, a narrower wrap width measured once more, direction by fit) go here,
        // re-measuring at most twice more, and are listed in the report.
        val adaptations = ArrayList<String>()

        val nodeLabels = ArrayList<TextMeasurement>(model.nodes.size)
        for (i in model.nodes.indices) nodeLabels.add(measurements[batch.nodeRequest[i]])
        val edgeLabels = ArrayList<TextMeasurement?>(model.edges.size)
        for (e in model.edges.indices) {
            val r = batch.edgeRequest[e]
            edgeLabels.add(if (r < 0) null else measurements[r])
        }
        val titles = ArrayList<TextMeasurement?>(model.clusters.size)
        for (j in model.clusters.indices) {
            val r = batch.clusterRequest[j]
            titles.add(if (r < 0) null else measurements[r])
        }
        val shapes = ArrayList<LayoutNodeInput>(model.nodes.size)
        val sideways = model.direction == FlowDirection.LR || model.direction == FlowDirection.RL
        for (i in model.nodes.indices) {
            val node = model.nodes[i]
            val w = nodeLabels[i].width
            val h = nodeLabels[i].height
            shapes.add(NodeShapes.input(node, w, h, theme, sideways) ?: nodeInput(node.shape, w, h, theme))
        }
        val outcome = LayoutFlowchart.layout(model, shapes, edgeLabels, titles, theme, control)
        val layout = outcome.layout ?: return PlanOutcome(null, outcome.error ?: "layout failed")
        return PlanOutcome(
            PlannedLayout(
                model, nodeLabels, edgeLabels, titles, shapes, layout, AdaptationReport(adaptations, fallback), batch,
                nodeStyles, edgeStyles, clusterStyles,
            ),
            null,
        )
    }

    public companion object {
        /**
         * [theme] with the source config's metric settings: `flowchart.wrappingWidth` for node labels,
         * `nodeSpacing` and `rankSpacing` for the layout.
         */
        public fun configured(theme: Theme, config: FlowConfig): Theme {
            val wrap = config.wrappingWidth
            val nodeSpacing = config.nodeSpacing
            val rankSpacing = config.rankSpacing
            if (wrap == null && nodeSpacing == null && rankSpacing == null) return theme
            val m = theme.metrics
            val metrics = ThemeMetrics(
                fontSize = m.fontSize,
                nodeLabelMaxWidth = wrap ?: m.nodeLabelMaxWidth,
                nodeLabelMinWidth = m.nodeLabelMinWidth,
                edgeLabelMaxWidth = m.edgeLabelMaxWidth,
                rectPaddingX = m.rectPaddingX,
                rectPaddingY = m.rectPaddingY,
                roundPadding = m.roundPadding,
                stadiumPaddingX = m.stadiumPaddingX,
                stadiumPaddingY = m.stadiumPaddingY,
                diamondPadding = m.diamondPadding,
                circlePadding = m.circlePadding,
                nodeSpacing = nodeSpacing ?: m.nodeSpacing,
                rankSpacing = rankSpacing ?: m.rankSpacing,
                edgeSpacing = m.edgeSpacing,
                portSpacing = m.portSpacing,
                clusterPadding = m.clusterPadding,
                diagramPadding = m.diagramPadding,
                selfLoopSize = m.selfLoopSize,
            )
            return Theme(metrics, theme.geometry, theme.light, theme.dark)
        }

        /**
         * A label's spans with its element's style: the base [weight] where a span is not bold, and italic
         * everywhere when [italic]. Plain text of the base style has none.
         */
        public fun labelSpans(text: String, spans: List<TextSpan>, weight: Int, italic: Boolean): List<TextSpan> {
            if (spans.isEmpty() && !italic) return spans
            val out = ArrayList<TextSpan>(spans.size + 1)
            if (italic) out.add(TextSpan(0, text.length, TextStyle(weight, true)))
            for (span in spans) {
                val st = span.style
                val w = if (st.weight >= BOLD) st.weight else weight
                out.add(TextSpan(span.start, span.end, TextStyle(w, st.italic || italic, st.role)))
            }
            return out
        }

        /** The weight from which a span counts as bold, as in the test measurer. */
        private const val BOLD = 600

        /**
         * The measure batch: one request per distinct (text, size, wrap width, weight, spans), the size,
         * weight and slant from each element's style (else the theme's). A Markdown label does not wrap
         * when the config turns `markdownAutoWrap` off. Cluster titles do not wrap (Pele and Mermaid give
         * them the room they need).
         */
        public fun labelBatch(
            model: FlowchartModel,
            metrics: ThemeMetrics,
            nodeStyles: List<ResolvedStyle> = emptyList(),
            edgeStyles: List<ResolvedStyle> = emptyList(),
            clusterStyles: List<ResolvedStyle> = emptyList(),
        ): LabelBatch {
            val requests = ArrayList<TextRequest>()
            val index = HashMap<TextRequest, Int>() // lookup only, never iterated
            fun add(request: TextRequest): Int {
                val existing = index[request]
                if (existing != null) return existing
                val i = requests.size
                requests.add(request)
                index[request] = i
                return i
            }
            fun request(text: String, spans: List<TextSpan>, maxWidth: Double, markdown: Boolean, style: ResolvedStyle): TextRequest {
                val weight = style.fontWeight ?: SceneBuilder.LABEL_WEIGHT
                val wrap = if (markdown && !model.config.markdownAutoWrap) Double.POSITIVE_INFINITY else maxWidth
                return TextRequest(text, style.fontSize ?: metrics.fontSize, wrap, weight, labelSpans(text, spans, weight, style.italic == true))
            }
            val nodeRequest = ArrayList<Int>(model.nodes.size)
            for (i in model.nodes.indices) {
                val node = model.nodes[i]
                val style = if (i < nodeStyles.size) nodeStyles[i] else ResolvedStyle.NONE
                nodeRequest.add(add(request(node.label, node.labelSpans, metrics.nodeLabelMaxWidth, node.labelMarkdown != null, style)))
            }
            val edgeRequest = ArrayList<Int>(model.edges.size)
            for (e in model.edges.indices) {
                val edge = model.edges[e]
                val label = edge.label
                val style = if (e < edgeStyles.size) edgeStyles[e] else ResolvedStyle.NONE
                edgeRequest.add(
                    if (label == null) -1 else add(request(label, edge.labelSpans, metrics.edgeLabelMaxWidth, edge.labelMarkdown != null, style)),
                )
            }
            val clusterRequest = ArrayList<Int>(model.clusters.size)
            for (j in model.clusters.indices) {
                val cluster = model.clusters[j]
                val title = cluster.title
                val style = if (j < clusterStyles.size) clusterStyles[j] else ResolvedStyle.NONE
                clusterRequest.add(
                    if (title.isEmpty()) -1 else add(request(title, cluster.titleSpans, Double.POSITIVE_INFINITY, cluster.titleMarkdown != null, style)),
                )
            }
            return LabelBatch(requests, nodeRequest, edgeRequest, clusterRequest)
        }

        /** The measurer's answer, or null if it is unusable (all or nothing). */
        private fun measureOnce(measurer: TextMeasurer, requests: List<TextRequest>): List<TextMeasurement>? {
            if (requests.isEmpty()) return emptyList()
            val result = try {
                measurer.measure(requests)
            } catch (e: Exception) {
                return null
            }
            if (result.size != requests.size) return null
            for (m in result) {
                if (!isSize(m.width) || !isSize(m.height)) return null
                for (line in m.lines) {
                    if (!line.width.isFinite() || !line.baseline.isFinite()) return null
                }
            }
            return result
        }

        private fun isSize(v: Double): Boolean = v.isFinite() && v >= 0.0 && v <= LayoutValidation.MAX_SIZE

        /**
         * A node's size from its measured label, following Mermaid 12.2.0's neo-look shape code.
         * The stadium uses an exact circle where Mermaid uses a 49-segment polygon (its
         * cosine-of-π/98 factor), so stadiums can be up to 0.05% narrower than Mermaid's.
         */
        public fun nodeInput(shape: NodeShape, labelWidth: Double, labelHeight: Double, theme: Theme): LayoutNodeInput {
            val m = theme.metrics
            val boxWidth = if (labelWidth < m.nodeLabelMinWidth) m.nodeLabelMinWidth else labelWidth
            return when (shape) {
                NodeShape.RECTANGLE ->
                    LayoutNodeInput(boxWidth + m.rectPaddingX * 2.0, labelHeight + m.rectPaddingY * 2.0, Boundary.BOX, 0.0)
                NodeShape.ROUND ->
                    LayoutNodeInput(boxWidth + m.roundPadding * 2.0, labelHeight + m.roundPadding * 2.0, Boundary.BOX, theme.geometry.cornerRadius)
                NodeShape.STADIUM -> {
                    val h = labelHeight + m.stadiumPaddingY
                    var cap = h * h - labelHeight * labelHeight
                    if (cap < 0.0) cap = 0.0
                    val capWidth = sqrt(cap)
                    var w = boxWidth + h / 4.0 + m.stadiumPaddingX
                    val minimum = 1.5 * h
                    if (minimum > w) w = minimum
                    val clear = boxWidth + m.stadiumPaddingX + h - capWidth
                    if (clear > w) w = clear
                    LayoutNodeInput(w, h, Boundary.BOX, h / 2.0)
                }
                NodeShape.DIAMOND -> {
                    val s = (boxWidth + m.diamondPadding) + (labelHeight + m.diamondPadding)
                    LayoutNodeInput(s, s, Boundary.DIAMOND, 0.0)
                }
                NodeShape.CIRCLE -> {
                    val r = sqrt(labelWidth * labelWidth + labelHeight * labelHeight) / 2.0 + m.circlePadding
                    LayoutNodeInput(r * 2.0, r * 2.0, Boundary.ELLIPSE, 0.0)
                }
                // The other shapes are NodeShapes.input's; a rectangle stands in here.
                else -> LayoutNodeInput(boxWidth + m.rectPaddingX * 2.0, labelHeight + m.rectPaddingY * 2.0, Boundary.BOX, 0.0)
            }
        }
    }
}
