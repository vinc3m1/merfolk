package com.makeramen.merfolk.core

import com.makeramen.merfolk.core.layout.pele.PeleLayout
import kotlin.math.sqrt

// Measure and plan: internal tier. Port changes line by line to Planner.swift.
//
// The planner sits above measurement (native architecture doc, section 5): it builds one batch of
// text requests, calls the measurer once, sizes the nodes, and runs the layout (the Pele port,
// through LayoutFlowchart). Under LayoutPolicy.ADAPTIVE it may then adapt the layout to the
// viewport (PlannerAdapt.kt), measuring once more at most.

/** What the planner changed to fit the viewport, for the host and for tests. */
@MerfolkInternal
public class AdaptationReport(
    /** Adaptations applied, in the order of [Adaptations]; empty when the layout is as authored. */
    public val adaptations: List<String>,
    /**
     * True when the host's measurer threw, returned the wrong count or a non-finite or negative size,
     * so every label was measured with [TestTextMeasurer] instead (section 4: never mix two metric
     * systems in one layout).
     */
    public val measurerFallback: Boolean,
    /** The policy planned with. */
    public val policy: LayoutPolicy = LayoutPolicy.AS_AUTHORED,
    /** The width class planned for. */
    public val widthClass: WidthClass = WidthClass.UNBOUNDED,
    /** The top-level direction drawn: the model's, or the flipped one. Null only in reports made by hand. */
    public val direction: FlowDirection? = null,
    /** The width long labels were wrapped and nodes narrowed to, in points, or null when neither was done. */
    public val wrapWidth: Double? = null,
    /** How many node and edge labels were wrapped narrower. */
    public val wrappedLabels: Int = 0,
    /** The layout fits the width class at readable size ([Viewport.budget]); always true when unbounded. */
    public val fits: Boolean = true,
    /**
     * Body text size, in points, when the whole diagram is scaled to the class's floor width:
     * the font size times the fit scale (at most 1). The font size itself when unbounded.
     */
    public val fitTextSize: Double = 0.0,
    /** How many times the measurer was called: 1, or more when labels were measured again (2 for wrapped graph labels, up to 3 for a fitted quadrant chart). */
    public val measureRounds: Int = 1,
    /** How many layouts the planner ran, the one kept included. */
    public val layouts: Int = 1,
    /** What the view passes back as the prior decision next time. */
    public val decision: AdaptationDecision = AdaptationDecision.NONE,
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
    /** The top-level direction the layout flows in: the model's, unless the planner flipped it. */
    public val direction: FlowDirection = model.direction,
    /** Each node's, edge's and cluster's style ([ElementStyles]), in model order; empty lists draw the theme's. */
    public val nodeStyles: List<ResolvedStyle> = emptyList(),
    public val edgeStyles: List<ResolvedStyle> = emptyList(),
    public val clusterStyles: List<ResolvedStyle> = emptyList(),
) {
    public fun nodeStyle(i: Int): ResolvedStyle = if (i < nodeStyles.size) nodeStyles[i] else ResolvedStyle.NONE

    public fun edgeStyle(i: Int): ResolvedStyle = if (i < edgeStyles.size) edgeStyles[i] else ResolvedStyle.NONE

    public fun clusterStyle(i: Int): ResolvedStyle = if (i < clusterStyles.size) clusterStyles[i] else ResolvedStyle.NONE
}

/** Each node's, edge's and cluster's resolved style ([ElementStyles]), in model order. */
internal class ResolvedStyles(val nodes: List<ResolvedStyle>, val edges: List<ResolvedStyle>, val clusters: List<ResolvedStyle>) {
    companion object {
        /** The styles, with [control] checked as their declarations are read ([StyleChecks]); see its stopReason after. */
        fun of(model: FlowchartModel, sources: SourceFilter, control: Control? = null): ResolvedStyles {
            val checks = StyleChecks(control)
            val classes = ElementStyles.classStyles(model, checks)
            val nodes = ArrayList<ResolvedStyle>(model.nodes.size)
            for (node in model.nodes) nodes.add(sources.style(ElementStyles.nodeStyle(model, node, classes)))
            val edges = ArrayList<ResolvedStyle>(model.edges.size)
            val defaults = ElementStyles.resolve(model.defaultEdgeStyles)
            val lists = StyleListCache(checks)
            for (edge in model.edges) edges.add(sources.style(ElementStyles.edgeStyle(edge, classes, defaults, lists)))
            val clusters = ArrayList<ResolvedStyle>(model.clusters.size)
            for (cluster in model.clusters) clusters.add(sources.style(ElementStyles.clusterStyle(cluster, classes)))
            return ResolvedStyles(nodes, edges, clusters)
        }
    }
}

/** The measured labels of one layout, per node, edge and cluster, in model order. */
internal class LabelSet(
    val nodes: List<TextMeasurement>,
    /** Null for an edge without a label. */
    val edges: List<TextMeasurement?>,
    /** Null for a cluster with an empty title. */
    val titles: List<TextMeasurement?>,
) {
    companion object {
        /** The labels of [model] from [measured], which answers [batch]'s requests in order. */
        fun of(model: FlowchartModel, batch: LabelBatch, measured: List<TextMeasurement>): LabelSet {
            val nodes = ArrayList<TextMeasurement>(model.nodes.size)
            for (i in model.nodes.indices) nodes.add(measured[batch.nodeRequest[i]])
            val edges = ArrayList<TextMeasurement?>(model.edges.size)
            for (e in model.edges.indices) {
                val r = batch.edgeRequest[e]
                edges.add(if (r < 0) null else measured[r])
            }
            val titles = ArrayList<TextMeasurement?>(model.clusters.size)
            for (j in model.clusters.indices) {
                val r = batch.clusterRequest[j]
                titles.add(if (r < 0) null else measured[r])
            }
            return LabelSet(nodes, edges, titles)
        }
    }
}

/** One layout of measured labels: the shapes sized from them, and where everything went. */
internal class Attempt(val labels: LabelSet, val shapes: List<LayoutNodeInput>, val layout: PositionedLayout)

/** An [Attempt], or why there is none ("stopped" when the [Control] said stop). */
internal class AttemptOutcome(val attempt: Attempt?, val error: String?)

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
     * width. Calls [measurer] once, or twice when [policy] is [LayoutPolicy.ADAPTIVE] and labels are
     * wrapped narrower to fit [viewport] (PlannerAdapt.kt; [prior] is the view's last
     * [AdaptationReport.decision]). When [control] stops the work, the outcome has no plan and
     * [Control.stopReason] says why.
     */
    public fun run(
        model: FlowchartModel,
        measurer: TextMeasurer,
        control: Control = Control(),
        viewport: Viewport = Viewport.UNBOUNDED,
        policy: LayoutPolicy = LayoutPolicy.AS_AUTHORED,
        prior: AdaptationDecision? = null,
    ): PlanOutcome {
        // The layout's size cap counts nodes, clusters and edges, so it is checked before anything
        // is measured: a diagram too large to lay out costs no measuring.
        val items = model.nodes.size.toLong() + model.clusters.size.toLong() + model.edges.size.toLong()
        if (items > PeleLayout.MAX_ITEMS.toLong()) {
            return PlanOutcome(null, "too many nodes, clusters and edges to lay out ($items)", TooLarge(items, PeleLayout.MAX_ITEMS))
        }
        // The source config's metric settings, for this diagram only (the adaptive planner reads them too).
        val configured = configured(theme, model.config)
        if (configured !== theme) return Planner(configured).plan(model, measurer, control, viewport, policy, prior)
        return plan(model, measurer, control, viewport, policy, prior)
    }

    /** [run] with [theme] already configured for [model]. */
    private fun plan(
        model: FlowchartModel,
        measurer: TextMeasurer,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
    ): PlanOutcome {
        // Each class an element uses is resolved once, reading all its declarations: charged as every
        // class's declarations, which `classDef a,a,…` multiplies.
        var declarations = 0L
        for (d in model.classDefs) declarations += d.styles.size.toLong() + d.textStyles.size
        if (!control.charge(declarations)) return PlanOutcome(null, "stopped")
        val styles = ResolvedStyles.of(model, theme.sources, control)
        if (control.stopReason != null) return PlanOutcome(null, "stopped")
        val budget = viewport.budget(theme.metrics.fontSize)
        // Adapting needs a width to fit; it asks for break widths, to re-wrap labels by arithmetic.
        val adaptive = policy == LayoutPolicy.ADAPTIVE && budget != Double.POSITIVE_INFINITY
        val batch = labelBatch(model, theme.metrics, styles.nodes, styles.edges, styles.clusters, adaptive)
        if (!control.charge(batch.requests.size.toLong())) return PlanOutcome(null, "stopped")
        var fallback = false
        var measurements = measureOnce(measurer, batch.requests)
        // Measuring is the host's code and may be slow: check again before laying out.
        if (!control.charge(0)) return PlanOutcome(null, "stopped")
        if (measurements == null) {
            fallback = true
            measurements = TestTextMeasurer().measure(batch.requests)
        }
        if (adaptive) return PlannerAdapt(this, model, measurer, control, viewport, prior, styles).plan(batch, measurements, fallback)

        val outcome = attempt(model, LabelSet.of(model, batch, measurements), LayoutSpacing.of(theme.metrics), theme.metrics.nodeLabelMinWidth, model.direction, control)
        val a = outcome.attempt ?: return PlanOutcome(null, outcome.error ?: "layout failed")
        val report = AdaptationReport(
            emptyList(), fallback, policy, viewport.widthClass, model.direction, null, 0,
            a.layout.width <= budget, fitTextSize(viewport, a.layout.width), 1, 1, AdaptationDecision.NONE,
        )
        return PlanOutcome(
            PlannedLayout(
                model, a.labels.nodes, a.labels.edges, a.labels.titles, a.shapes, a.layout, report, batch, model.direction,
                styles.nodes, styles.edges, styles.clusters,
            ),
            null,
        )
    }

    /**
     * Sizes the nodes from [labels], each at least [minLabelWidth] wide inside, and lays out [model]
     * with [spacing], its top level flowing in [direction].
     */
    internal fun attempt(
        model: FlowchartModel,
        labels: LabelSet,
        spacing: LayoutSpacing,
        minLabelWidth: Double,
        direction: FlowDirection,
        control: Control,
    ): AttemptOutcome {
        val shapes = ArrayList<LayoutNodeInput>(model.nodes.size)
        // The fork stands upright when the diagram is drawn flowing across.
        val sideways = direction == FlowDirection.LR || direction == FlowDirection.RL
        for (i in model.nodes.indices) {
            val node = model.nodes[i]
            val w = labels.nodes[i].width
            val h = labels.nodes[i].height
            shapes.add(NodeShapes.input(node, w, h, theme, sideways, minLabelWidth) ?: nodeInput(node.shape, w, h, theme, minLabelWidth))
        }
        val outcome = LayoutFlowchart.layout(model, shapes, labels.edges, labels.titles, theme, control, spacing, direction)
        val layout = outcome.layout ?: return AttemptOutcome(null, outcome.error ?: "layout failed")
        return AttemptOutcome(Attempt(labels, shapes, layout), null)
    }

    /** Body text size when a layout [width] wide is scaled to [viewport]'s floor (never up). */
    internal fun fitTextSize(viewport: Viewport, width: Double): Double {
        val size = theme.metrics.fontSize
        val floor = viewport.widthClass.floor
        if (!viewport.widthClass.isBounded || !(width > floor)) return size
        return size * (floor / width)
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
            return Theme(metrics, theme.geometry, theme.light, theme.dark, theme.sources)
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
         * them the room they need). [reportBreaks] asks for node and edge labels' break widths, which the
         * adaptive planner re-wraps labels from.
         */
        public fun labelBatch(
            model: FlowchartModel,
            metrics: ThemeMetrics,
            nodeStyles: List<ResolvedStyle> = emptyList(),
            edgeStyles: List<ResolvedStyle> = emptyList(),
            clusterStyles: List<ResolvedStyle> = emptyList(),
            reportBreaks: Boolean = false,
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
            fun request(text: String, spans: List<TextSpan>, maxWidth: Double, markdown: Boolean, style: ResolvedStyle, breaks: Boolean): TextRequest {
                val weight = style.fontWeight ?: SceneBuilder.LABEL_WEIGHT
                val wrap = if (markdown && !model.config.markdownAutoWrap) Double.POSITIVE_INFINITY else maxWidth
                return TextRequest(
                    text, style.fontSize ?: metrics.fontSize, wrap, weight, labelSpans(text, spans, weight, style.italic == true),
                    reportBreaks = breaks,
                )
            }
            val nodeRequest = ArrayList<Int>(model.nodes.size)
            for (i in model.nodes.indices) {
                val node = model.nodes[i]
                val style = if (i < nodeStyles.size) nodeStyles[i] else ResolvedStyle.NONE
                nodeRequest.add(add(request(node.label, node.labelSpans, metrics.nodeLabelMaxWidth, node.labelMarkdown != null, style, reportBreaks)))
            }
            val edgeRequest = ArrayList<Int>(model.edges.size)
            for (e in model.edges.indices) {
                val edge = model.edges[e]
                val label = edge.label
                val style = if (e < edgeStyles.size) edgeStyles[e] else ResolvedStyle.NONE
                edgeRequest.add(
                    if (label == null) -1 else add(request(label, edge.labelSpans, metrics.edgeLabelMaxWidth, edge.labelMarkdown != null, style, reportBreaks)),
                )
            }
            val clusterRequest = ArrayList<Int>(model.clusters.size)
            for (j in model.clusters.indices) {
                val cluster = model.clusters[j]
                val title = cluster.title
                val style = if (j < clusterStyles.size) clusterStyles[j] else ResolvedStyle.NONE
                clusterRequest.add(
                    if (title.isEmpty()) -1 else add(request(title, cluster.titleSpans, Double.POSITIVE_INFINITY, cluster.titleMarkdown != null, style, false)),
                )
            }
            return LabelBatch(requests, nodeRequest, edgeRequest, clusterRequest)
        }

        /** The measurer's answer, or null if it is unusable (all or nothing). */
        internal fun measureOnce(measurer: TextMeasurer, requests: List<TextRequest>): List<TextMeasurement>? {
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
        public fun nodeInput(
            shape: NodeShape,
            labelWidth: Double,
            labelHeight: Double,
            theme: Theme,
            minLabelWidth: Double = theme.metrics.nodeLabelMinWidth,
        ): LayoutNodeInput {
            val m = theme.metrics
            val boxWidth = if (labelWidth < minLabelWidth) minLabelWidth else labelWidth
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
