package com.makeramen.merfolk.core

import kotlin.math.sqrt

// Measure and plan: internal tier. Port changes line by line to Planner.swift.
//
// The planner sits above measurement (native architecture doc, section 5): it builds one batch of
// text requests, calls the measurer once, sizes the nodes, and runs the layout engine. Milestone 1
// applies no adaptations; the slot where they go is marked below.

/** What the planner changed to fit the viewport, for the host and for tests. */
@MerfolkInternal
public class AdaptationReport(
    /** Adaptations applied, in order. Always empty in milestone 1. */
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
    /** Distinct requests in first-use order: node labels in node order, then edge labels in edge order. */
    public val requests: List<TextRequest>,
    /** Index into [requests] for each node. */
    public val nodeRequest: List<Int>,
    /** Index into [requests] for each edge, or -1 for an edge without a label. */
    public val edgeRequest: List<Int>,
)

/**
 * Styled spans for labels, by node and edge index (a missing or empty list is plain text). The
 * parser does not make spans yet (Markdown labels come later); hosts and tests set them here.
 */
@MerfolkInternal
public class LabelStyles(
    public val nodeSpans: List<List<TextSpan>> = emptyList(),
    public val edgeSpans: List<List<TextSpan>> = emptyList(),
) {
    public fun node(index: Int): List<TextSpan> = if (index < nodeSpans.size) nodeSpans[index] else emptyList()

    public fun edge(index: Int): List<TextSpan> = if (index < edgeSpans.size) edgeSpans[index] else emptyList()

    public companion object {
        @JvmField
        public val NONE: LabelStyles = LabelStyles()
    }
}

/** A flowchart with its label measurements and its layout. */
@MerfolkInternal
public class PlannedLayout(
    public val model: FlowchartModel,
    /** One per node. */
    public val nodeLabels: List<TextMeasurement>,
    /** One per edge; null for an edge without a label. */
    public val edgeLabels: List<TextMeasurement?>,
    public val graph: LayoutGraph,
    public val layout: PositionedLayout,
    public val report: AdaptationReport,
    /** The requests the labels were measured with; the scene draws their spans and direction. */
    public val labels: LabelBatch,
)

/** A plan, or why there is none. [tooLarge] is set when the layout's size cap stopped it (`MF3006`). */
@MerfolkInternal
public class PlanOutcome(public val planned: PlannedLayout?, public val error: String?, public val tooLarge: TooLarge? = null)

@MerfolkInternal
public class Planner(public val theme: Theme) {
    /**
     * Measures, sizes and lays out [model], its labels styled by [styles]. Calls [measurer] at most
     * once. When [control] stops the work, the outcome has no plan and [Control.stopReason] says why.
     */
    public fun run(
        model: FlowchartModel,
        measurer: TextMeasurer,
        control: Control = Control(),
        styles: LabelStyles = LabelStyles.NONE,
    ): PlanOutcome {
        // The layout's size cap depends only on the edges' ends and lengths, so it is checked before
        // anything is measured: a diagram too large to lay out costs no measuring.
        val options = layoutOptions(theme.metrics)
        val needed = LayeredLayout.layerNodeCount(model.nodes.size, edgeInputs(model, emptyList()))
        if (needed > options.maxLayerNodes.toLong()) {
            return PlanOutcome(null, "too many nodes and bend points to lay out ($needed)", TooLarge(needed, options.maxLayerNodes))
        }
        val batch = labelBatch(model, theme.metrics, styles)
        if (!control.charge(batch.requests.size.toLong())) return PlanOutcome(null, "stopped")
        var fallback = false
        var measurements = measureOnce(measurer, batch.requests)
        // Measuring is the host's code and may be slow: check again before laying out.
        if (!control.charge(0)) return PlanOutcome(null, "stopped")
        if (measurements == null) {
            fallback = true
            measurements = TestTextMeasurer().measure(batch.requests)
        }

        // Planner slot. Milestone 1 applies no adaptations. Later rules (fit to width, re-wrapping
        // labels from their break widths, a narrower wrap width measured once more, direction by
        // fit) go here, re-measuring at most twice more, and are listed in the report.
        val adaptations = ArrayList<String>()

        val nodeLabels = ArrayList<TextMeasurement>(model.nodes.size)
        for (i in model.nodes.indices) nodeLabels.add(measurements[batch.nodeRequest[i]])
        val edgeLabels = ArrayList<TextMeasurement?>(model.edges.size)
        for (e in model.edges.indices) {
            val r = batch.edgeRequest[e]
            edgeLabels.add(if (r < 0) null else measurements[r])
        }
        val graph = layoutGraph(model, nodeLabels, edgeLabels, theme)
        val invalid = LayoutValidation.validate(graph, options)
        if (invalid != null) return PlanOutcome(null, "invalid layout input: $invalid")
        val outcome = LayeredLayout.layout(graph, options, control)
        val layout = outcome.layout ?: return PlanOutcome(null, outcome.error ?: "layout failed", outcome.tooLarge)
        return PlanOutcome(PlannedLayout(model, nodeLabels, edgeLabels, graph, layout, AdaptationReport(adaptations, fallback), batch), null)
    }

    public companion object {
        /** The measure batch: one request per distinct (text, wrap width, spans), size from the theme. */
        public fun labelBatch(model: FlowchartModel, metrics: ThemeMetrics, styles: LabelStyles = LabelStyles.NONE): LabelBatch {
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
            val nodeRequest = ArrayList<Int>(model.nodes.size)
            for (i in model.nodes.indices) {
                val request = TextRequest(model.nodes[i].label, metrics.fontSize, metrics.nodeLabelMaxWidth, SceneBuilder.LABEL_WEIGHT, styles.node(i))
                nodeRequest.add(add(request))
            }
            val edgeRequest = ArrayList<Int>(model.edges.size)
            for (e in model.edges.indices) {
                val label = model.edges[e].label
                val request = if (label == null) null else TextRequest(label, metrics.fontSize, metrics.edgeLabelMaxWidth, SceneBuilder.LABEL_WEIGHT, styles.edge(e))
                edgeRequest.add(if (request == null) -1 else add(request))
            }
            return LabelBatch(requests, nodeRequest, edgeRequest)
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

        public fun layoutOptions(metrics: ThemeMetrics): LayoutOptions = LayoutOptions(
            nodeSpacing = metrics.nodeSpacing,
            rankSpacing = metrics.rankSpacing,
            edgeSpacing = metrics.edgeSpacing,
            padding = metrics.diagramPadding,
            selfLoopSize = metrics.selfLoopSize,
        )

        public fun layoutGraph(
            model: FlowchartModel,
            nodeLabels: List<TextMeasurement>,
            edgeLabels: List<TextMeasurement?>,
            theme: Theme,
        ): LayoutGraph {
            val nodes = ArrayList<LayoutNodeInput>(model.nodes.size)
            for (i in model.nodes.indices) {
                nodes.add(nodeInput(model.nodes[i].shape, nodeLabels[i].width, nodeLabels[i].height, theme))
            }
            return LayoutGraph(model.direction, nodes, edgeInputs(model, edgeLabels))
        }

        /** The layout's edges, between node indices. Without [edgeLabels] (empty), no edge has a label. */
        private fun edgeInputs(model: FlowchartModel, edgeLabels: List<TextMeasurement?>): List<LayoutEdgeInput> {
            val ids = HashMap<String, Int>() // lookup only, never iterated
            for (i in model.nodes.indices) ids[model.nodes[i].id] = i
            val edges = ArrayList<LayoutEdgeInput>(model.edges.size)
            for (e in model.edges.indices) {
                val edge = model.edges[e]
                val label = if (e < edgeLabels.size) edgeLabels[e] else null
                val from = ids[edge.from] ?: -1
                val to = ids[edge.to] ?: -1
                edges.add(
                    LayoutEdgeInput(
                        from, to, edge.length, label != null,
                        label?.width ?: 0.0, label?.height ?: 0.0,
                    ),
                )
            }
            return edges
        }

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
            }
        }
    }
}
