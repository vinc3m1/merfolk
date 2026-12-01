// Measure and plan: internal tier (`package` access, Kotlin's @MerfolkInternal).
// Port changes line by line to Planner.kt.
//
// The planner sits above measurement (native architecture doc, section 5): it builds one batch of
// text requests, calls the measurer once, sizes the nodes, and runs the layout (the Pele port,
// through LayoutFlowchart). Under LayoutPolicy.adaptive it may then adapt the layout to the
// viewport (PlannerAdapt.swift), measuring once more at most.

/// What the planner changed to fit the viewport, for the host and for tests.
package struct AdaptationReport: Hashable, Sendable {
    /// Adaptations applied, in the order of ``Adaptations``; empty when the layout is as authored.
    package let adaptations: [String]
    /// True when the host's measurer returned the wrong count or a non-finite or negative size, so
    /// every label was measured with ``TestTextMeasurer`` instead (section 4: never mix two metric
    /// systems in one layout). Kotlin also falls back when the measurer throws; a Swift measurer cannot.
    package let measurerFallback: Bool
    /// The policy planned with.
    package let policy: LayoutPolicy
    /// The width class planned for.
    package let widthClass: WidthClass
    /// The top-level direction drawn: the model's, or the flipped one. Nil only in reports made by hand.
    package let direction: FlowDirection?
    /// The width long labels were wrapped and nodes narrowed to, in points, or nil when neither was done.
    package let wrapWidth: Double?
    /// How many node and edge labels were wrapped narrower.
    package let wrappedLabels: Int
    /// The layout fits the width class at readable size (``Viewport/budget(_:)``); always true when unbounded.
    package let fits: Bool
    /// Body text size, in points, when the whole diagram is scaled to the class's floor width: the
    /// font size times the fit scale (at most 1). The font size itself when unbounded.
    package let fitTextSize: Double
    /// How many times the measurer was called: 1, or more when labels were measured again (2 for wrapped graph labels, up to 3 for a fitted quadrant chart).
    package let measureRounds: Int
    /// How many layouts the planner ran, the one kept included.
    package let layouts: Int
    /// What the view passes back as the prior decision next time.
    package let decision: AdaptationDecision

    package init(_ adaptations: [String], _ measurerFallback: Bool) {
        self.init(
            adaptations, measurerFallback, .asAuthored, .unbounded, nil, nil, 0, true, 0.0, 1, 1, .none
        )
    }

    package init(
        _ adaptations: [String], _ measurerFallback: Bool, _ policy: LayoutPolicy, _ widthClass: WidthClass,
        _ direction: FlowDirection?, _ wrapWidth: Double?, _ wrappedLabels: Int, _ fits: Bool, _ fitTextSize: Double,
        _ measureRounds: Int, _ layouts: Int, _ decision: AdaptationDecision
    ) {
        self.adaptations = adaptations
        self.measurerFallback = measurerFallback
        self.policy = policy
        self.widthClass = widthClass
        self.direction = direction
        self.wrapWidth = wrapWidth
        self.wrappedLabels = wrappedLabels
        self.fits = fits
        self.fitTextSize = fitTextSize
        self.measureRounds = measureRounds
        self.layouts = layouts
        self.decision = decision
    }
}

/// One batch of measure requests and which request each label uses.
package struct LabelBatch: Hashable, Sendable {
    /// Distinct requests in first-use order: node labels in node order, then edge labels in edge
    /// order, then cluster titles in cluster order.
    package let requests: [TextRequest]
    /// Index into `requests` for each node.
    package let nodeRequest: [Int]
    /// Index into `requests` for each edge, or -1 for an edge without a label.
    package let edgeRequest: [Int]
    /// Index into `requests` for each cluster, or -1 for a cluster with an empty title.
    package let clusterRequest: [Int]

    package init(_ requests: [TextRequest], _ nodeRequest: [Int], _ edgeRequest: [Int], _ clusterRequest: [Int]) {
        self.requests = requests
        self.nodeRequest = nodeRequest
        self.edgeRequest = edgeRequest
        self.clusterRequest = clusterRequest
    }
}

/// A flowchart with its label measurements and its layout.
package struct PlannedLayout: Hashable, Sendable {
    package let model: FlowchartModel
    /// One per node.
    package let nodeLabels: [TextMeasurement]
    /// One per edge; nil for an edge without a label.
    package let edgeLabels: [TextMeasurement?]
    /// One per cluster; nil for a cluster with an empty title.
    package let clusterTitles: [TextMeasurement?]
    /// Each node's drawn size and outline, in model order.
    package let shapes: [LayoutNodeInput]
    package let layout: PositionedLayout
    package let report: AdaptationReport
    /// The requests the labels were measured with; the scene draws their spans and direction.
    package let labels: LabelBatch
    /// The top-level direction the layout flows in: the model's, unless the planner flipped it.
    package let direction: FlowDirection
    /// Each node's, edge's and cluster's style (`ElementStyles`), in model order; empty lists draw the theme's.
    package let nodeStyles: [ResolvedStyle]
    package let edgeStyles: [ResolvedStyle]
    package let clusterStyles: [ResolvedStyle]

    package init(
        _ model: FlowchartModel, _ nodeLabels: [TextMeasurement], _ edgeLabels: [TextMeasurement?],
        _ clusterTitles: [TextMeasurement?], _ shapes: [LayoutNodeInput], _ layout: PositionedLayout, _ report: AdaptationReport,
        _ labels: LabelBatch, _ direction: FlowDirection? = nil, _ nodeStyles: [ResolvedStyle] = [], _ edgeStyles: [ResolvedStyle] = [],
        _ clusterStyles: [ResolvedStyle] = []
    ) {
        self.model = model
        self.nodeLabels = nodeLabels
        self.edgeLabels = edgeLabels
        self.clusterTitles = clusterTitles
        self.shapes = shapes
        self.layout = layout
        self.report = report
        self.labels = labels
        self.direction = direction ?? model.direction
        self.nodeStyles = nodeStyles
        self.edgeStyles = edgeStyles
        self.clusterStyles = clusterStyles
    }

    package func nodeStyle(_ i: Int) -> ResolvedStyle { i >= 0 && i < nodeStyles.count ? nodeStyles[i] : .none }

    package func edgeStyle(_ i: Int) -> ResolvedStyle { i >= 0 && i < edgeStyles.count ? edgeStyles[i] : .none }

    package func clusterStyle(_ i: Int) -> ResolvedStyle { i >= 0 && i < clusterStyles.count ? clusterStyles[i] : .none }
}

/// Each node's, edge's and cluster's resolved style (`ElementStyles`), in model order.
struct ResolvedStyles {
    let nodes: [ResolvedStyle]
    let edges: [ResolvedStyle]
    let clusters: [ResolvedStyle]

    /// The styles, with `control` checked as their declarations are read (``StyleChecks``); see its stopReason after.
    static func of(_ model: FlowchartModel, _ sources: SourceFilter, _ control: Control? = nil) -> ResolvedStyles {
        let checks = StyleChecks(control)
        let classes = ElementStyles.classStyles(model, checks)
        var nodes: [ResolvedStyle] = []
        nodes.reserveCapacity(model.nodes.count)
        for node in model.nodes { nodes.append(sources.style(ElementStyles.nodeStyle(model, node, classes))) }
        var edges: [ResolvedStyle] = []
        edges.reserveCapacity(model.edges.count)
        let defaults = ElementStyles.resolve(model.defaultEdgeStyles)
        let lists = StyleListCache(checks)
        for edge in model.edges { edges.append(sources.style(ElementStyles.edgeStyle(edge, classes, defaults, lists))) }
        var clusters: [ResolvedStyle] = []
        clusters.reserveCapacity(model.clusters.count)
        for cluster in model.clusters { clusters.append(sources.style(ElementStyles.clusterStyle(cluster, classes))) }
        return ResolvedStyles(nodes: nodes, edges: edges, clusters: clusters)
    }
}

/// The measured labels of one layout, per node, edge and cluster, in model order.
struct LabelSet: Sendable {
    let nodes: [TextMeasurement]
    /// Nil for an edge without a label.
    let edges: [TextMeasurement?]
    /// Nil for a cluster with an empty title.
    let titles: [TextMeasurement?]

    init(_ nodes: [TextMeasurement], _ edges: [TextMeasurement?], _ titles: [TextMeasurement?]) {
        self.nodes = nodes
        self.edges = edges
        self.titles = titles
    }

    /// The labels of `model` from `measured`, which answers `batch`'s requests in order.
    static func of(_ model: FlowchartModel, _ batch: LabelBatch, _ measured: [TextMeasurement]) -> LabelSet {
        var nodes: [TextMeasurement] = []
        nodes.reserveCapacity(model.nodes.count)
        for i in model.nodes.indices { nodes.append(measured[batch.nodeRequest[i]]) }
        var edges: [TextMeasurement?] = []
        edges.reserveCapacity(model.edges.count)
        for e in model.edges.indices {
            let r = batch.edgeRequest[e]
            edges.append(r < 0 ? nil : measured[r])
        }
        var titles: [TextMeasurement?] = []
        titles.reserveCapacity(model.clusters.count)
        for j in model.clusters.indices {
            let r = batch.clusterRequest[j]
            titles.append(r < 0 ? nil : measured[r])
        }
        return LabelSet(nodes, edges, titles)
    }
}

/// One layout of measured labels: the shapes sized from them, and where everything went.
struct Attempt: Sendable {
    let labels: LabelSet
    let shapes: [LayoutNodeInput]
    let layout: PositionedLayout
}

/// An ``Attempt``, or why there is none ("stopped" when the ``Control`` said stop).
struct AttemptOutcome: Sendable {
    let attempt: Attempt?
    let error: String?
}

/// A plan, or why there is none. `tooLarge` is set when the diagram is over the layout's size cap
/// (`MF3006`). Otherwise `error` is "stopped" when the ``Control`` stopped the work, or says what was
/// wrong with the layout's input (a bug: an internal error).
package struct PlanOutcome: Sendable {
    package let planned: PlannedLayout?
    package let error: String?
    package let tooLarge: TooLarge?

    package init(_ planned: PlannedLayout?, _ error: String?, tooLarge: TooLarge? = nil) {
        self.planned = planned
        self.error = error
        self.tooLarge = tooLarge
    }
}

package struct Planner: Sendable {
    package let theme: Theme

    package init(_ theme: Theme) {
        self.theme = theme
    }

    /// Measures, sizes and lays out `model`: labels with the spans the model carries (Markdown) and the
    /// size, weight and slant of each element's style, with the source config's spacings and wrap
    /// width. Calls `measurer` once, or twice when `policy` is ``LayoutPolicy/adaptive`` and labels are
    /// wrapped narrower to fit `viewport` (PlannerAdapt.swift; `prior` is the view's last
    /// ``AdaptationReport/decision``). When `control` stops the work, the outcome has no plan and
    /// ``Control/stopReason`` says why.
    package func run(
        _ model: FlowchartModel, _ measurer: any TextMeasurer, _ control: Control = Control(),
        viewport: Viewport = .unbounded, policy: LayoutPolicy = .asAuthored, prior: AdaptationDecision? = nil
    ) -> PlanOutcome {
        // The layout's size cap counts nodes, clusters and edges, so it is checked before anything
        // is measured: a diagram too large to lay out costs no measuring.
        let items = model.nodes.count + model.clusters.count + model.edges.count
        if items > PeleLayout.maxItems {
            return PlanOutcome(nil, "too many nodes, clusters and edges to lay out (\(items))", tooLarge: TooLarge(items, PeleLayout.maxItems))
        }
        // The source config's metric settings, for this diagram only (the adaptive planner reads them too).
        let configured = Self.configured(theme, model.config)
        if configured != theme {
            return Planner(configured).plan(model, measurer, control, viewport, policy, prior)
        }
        return plan(model, measurer, control, viewport, policy, prior)
    }

    /// `run` with `theme` already configured for `model`.
    private func plan(
        _ model: FlowchartModel, _ measurer: any TextMeasurer, _ control: Control, _ viewport: Viewport, _ policy: LayoutPolicy,
        _ prior: AdaptationDecision?
    ) -> PlanOutcome {
        // Each class an element uses is resolved once, reading all its declarations: charged as every
        // class's declarations, which `classDef a,a,…` multiplies.
        var declarations = 0
        for d in model.classDefs { declarations += d.styles.count + d.textStyles.count }
        if !control.charge(declarations) { return PlanOutcome(nil, "stopped") }
        let styles = ResolvedStyles.of(model, theme.sources, control)
        if control.stopReason != nil { return PlanOutcome(nil, "stopped") }
        let budget = viewport.budget(theme.metrics.fontSize)
        // Adapting needs a width to fit; it asks for break widths, to re-wrap labels by arithmetic.
        let adaptive = policy == .adaptive && budget != Double.infinity
        let batch = Self.labelBatch(model, theme.metrics, styles.nodes, styles.edges, styles.clusters, reportBreaks: adaptive)
        if !control.charge(batch.requests.count) { return PlanOutcome(nil, "stopped") }
        var fallback = false
        var measurements = Self.measureOnce(measurer, batch.requests)
        // Measuring is the host's code and may be slow: check again before laying out.
        if !control.charge(0) { return PlanOutcome(nil, "stopped") }
        if measurements == nil {
            fallback = true
            measurements = TestTextMeasurer().measure(batch.requests)
        }
        let measured = measurements ?? []
        if adaptive {
            var adapt = PlannerAdapt(self, model, measurer, control, viewport, prior, styles)
            return adapt.plan(batch, measured, fallback)
        }

        let outcome = attempt(
            model, LabelSet.of(model, batch, measured), LayoutSpacing.of(theme.metrics), theme.metrics.nodeLabelMinWidth, model.direction, control
        )
        guard let a = outcome.attempt else { return PlanOutcome(nil, outcome.error ?? "layout failed") }
        let report = AdaptationReport(
            [], fallback, policy, viewport.widthClass, model.direction, nil, 0,
            a.layout.width <= budget, fitTextSize(viewport, a.layout.width), 1, 1, .none
        )
        return PlanOutcome(
            PlannedLayout(
                model, a.labels.nodes, a.labels.edges, a.labels.titles, a.shapes, a.layout, report, batch, model.direction,
                styles.nodes, styles.edges, styles.clusters
            ),
            nil
        )
    }

    /// Sizes the nodes from `labels`, each at least `minLabelWidth` wide inside, and lays out `model`
    /// with `spacing`, its top level flowing in `direction`.
    func attempt(
        _ model: FlowchartModel, _ labels: LabelSet, _ spacing: LayoutSpacing, _ minLabelWidth: Double, _ direction: FlowDirection,
        _ control: Control
    ) -> AttemptOutcome {
        var shapes: [LayoutNodeInput] = []
        shapes.reserveCapacity(model.nodes.count)
        // The fork stands upright when the diagram is drawn flowing across.
        let sideways = direction == .lr || direction == .rl
        for i in model.nodes.indices {
            let node = model.nodes[i]
            let w = labels.nodes[i].width
            let h = labels.nodes[i].height
            shapes.append(
                NodeShapes.input(node, w, h, theme, sideways, minLabelWidth: minLabelWidth)
                    ?? Self.nodeInput(node.shape, w, h, theme, minLabelWidth: minLabelWidth)
            )
        }
        let outcome = LayoutFlowchart.layout(model, shapes, labels.edges, labels.titles, theme, control, spacing: spacing, direction: direction)
        guard let layout = outcome.layout else { return AttemptOutcome(attempt: nil, error: outcome.error ?? "layout failed") }
        return AttemptOutcome(attempt: Attempt(labels: labels, shapes: shapes, layout: layout), error: nil)
    }

    /// Body text size when a layout `width` wide is scaled to `viewport`'s floor (never up).
    func fitTextSize(_ viewport: Viewport, _ width: Double) -> Double {
        let size = theme.metrics.fontSize
        let floor = viewport.widthClass.floor
        if !viewport.widthClass.isBounded || !(width > floor) { return size }
        return size * (floor / width)
    }

    /// `theme` with the source config's metric settings: `flowchart.wrappingWidth` for node labels,
    /// `nodeSpacing` and `rankSpacing` for the layout.
    package static func configured(_ theme: Theme, _ config: FlowConfig) -> Theme {
        let wrap = config.wrappingWidth
        let nodeSpacing = config.nodeSpacing
        let rankSpacing = config.rankSpacing
        if wrap == nil && nodeSpacing == nil && rankSpacing == nil { return theme }
        let m = theme.metrics
        let metrics = ThemeMetrics(
            fontSize: m.fontSize,
            nodeLabelMaxWidth: wrap ?? m.nodeLabelMaxWidth,
            nodeLabelMinWidth: m.nodeLabelMinWidth,
            edgeLabelMaxWidth: m.edgeLabelMaxWidth,
            rectPaddingX: m.rectPaddingX,
            rectPaddingY: m.rectPaddingY,
            roundPadding: m.roundPadding,
            stadiumPaddingX: m.stadiumPaddingX,
            stadiumPaddingY: m.stadiumPaddingY,
            diamondPadding: m.diamondPadding,
            circlePadding: m.circlePadding,
            nodeSpacing: nodeSpacing ?? m.nodeSpacing,
            rankSpacing: rankSpacing ?? m.rankSpacing,
            edgeSpacing: m.edgeSpacing,
            portSpacing: m.portSpacing,
            clusterPadding: m.clusterPadding,
            diagramPadding: m.diagramPadding,
            selfLoopSize: m.selfLoopSize
        )
        return Theme(metrics: metrics, geometry: theme.geometry, light: theme.light, dark: theme.dark, sources: theme.sources)
    }

    /// A label's spans with its element's style: the base `weight` where a span is not bold, and italic
    /// everywhere when `italic`. Plain text of the base style has none.
    package static func labelSpans(_ text: String, _ spans: [TextSpan], _ weight: Int, _ italic: Bool) -> [TextSpan] {
        if spans.isEmpty && !italic { return spans }
        var out: [TextSpan] = []
        out.reserveCapacity(spans.count + 1)
        if italic { out.append(TextSpan(0, text.utf16.count, TextStyle(weight: weight, italic: true))) }
        for span in spans {
            let st = span.style
            let w = st.weight >= bold ? st.weight : weight
            out.append(TextSpan(span.start, span.end, TextStyle(weight: w, italic: st.italic || italic, role: st.role)))
        }
        return out
    }

    /// The weight from which a span counts as bold, as in the test measurer.
    private static let bold = 600

    /// A `TextRequest` compared as Kotlin's `TextRequest.equals` does: text by UTF-16 code units (Swift's
    /// `String ==` would merge canonically equivalent labels), sizes by `Double.equals` (bit patterns,
    /// all NaNs equal).
    struct RequestKey: Hashable {
        let text: [UInt16]
        let size: UInt64
        let maxWidth: UInt64
        let weight: Int
        let spans: [TextSpan]
        let direction: TextDirection
        let reportBreaks: Bool
        let breakWords: Bool

        init(_ request: TextRequest) {
            text = Array(request.text.utf16)
            size = Self.bits(request.size)
            maxWidth = Self.bits(request.maxWidth)
            weight = request.weight
            spans = request.spans
            direction = request.direction
            reportBreaks = request.reportBreaks
            breakWords = request.breakWords
        }

        private static func bits(_ v: Double) -> UInt64 { v.isNaN ? Double.nan.bitPattern : v.bitPattern }
    }

    /// The measure batch: one request per distinct (text, size, wrap width, weight, spans), the size,
    /// weight and slant from each element's style (else the theme's). A Markdown label does not wrap
    /// when the config turns `markdownAutoWrap` off. Cluster titles do not wrap (Pele and Mermaid give
    /// them the room they need). `reportBreaks` asks for node and edge labels' break widths, which the
    /// adaptive planner re-wraps labels from.
    package static func labelBatch(
        _ model: FlowchartModel, _ metrics: ThemeMetrics, _ nodeStyles: [ResolvedStyle] = [], _ edgeStyles: [ResolvedStyle] = [],
        _ clusterStyles: [ResolvedStyle] = [], reportBreaks: Bool = false
    ) -> LabelBatch {
        var requests: [TextRequest] = []
        var index: [RequestKey: Int] = [:] // lookup only, never iterated
        func add(_ request: TextRequest) -> Int {
            let key = RequestKey(request)
            if let existing = index[key] { return existing }
            let i = requests.count
            requests.append(request)
            index[key] = i
            return i
        }
        func request(
            _ text: String, _ spans: [TextSpan], _ maxWidth: Double, _ markdown: Bool, _ style: ResolvedStyle, _ breaks: Bool
        ) -> TextRequest {
            let weight = style.fontWeight ?? SceneBuilder.labelWeight
            let wrap = markdown && !model.config.markdownAutoWrap ? Double.infinity : maxWidth
            return TextRequest(
                text, size: style.fontSize ?? metrics.fontSize, maxWidth: wrap, weight: weight,
                spans: labelSpans(text, spans, weight, style.italic == true), reportBreaks: breaks
            )
        }
        var nodeRequest: [Int] = []
        nodeRequest.reserveCapacity(model.nodes.count)
        for i in model.nodes.indices {
            let node = model.nodes[i]
            let style = i < nodeStyles.count ? nodeStyles[i] : .none
            nodeRequest.append(add(request(node.label, node.labelSpans, metrics.nodeLabelMaxWidth, node.labelMarkdown != nil, style, reportBreaks)))
        }
        var edgeRequest: [Int] = []
        edgeRequest.reserveCapacity(model.edges.count)
        for e in model.edges.indices {
            let edge = model.edges[e]
            let style = e < edgeStyles.count ? edgeStyles[e] : .none
            if let label = edge.label {
                edgeRequest.append(add(request(label, edge.labelSpans, metrics.edgeLabelMaxWidth, edge.labelMarkdown != nil, style, reportBreaks)))
            } else {
                edgeRequest.append(-1)
            }
        }
        var clusterRequest: [Int] = []
        clusterRequest.reserveCapacity(model.clusters.count)
        for j in model.clusters.indices {
            let cluster = model.clusters[j]
            let title = cluster.title
            let style = j < clusterStyles.count ? clusterStyles[j] : .none
            clusterRequest.append(
                title.isEmpty ? -1 : add(request(title, cluster.titleSpans, Double.infinity, cluster.titleMarkdown != nil, style, false))
            )
        }
        return LabelBatch(requests, nodeRequest, edgeRequest, clusterRequest)
    }

    /// The measurer's answer, or nil if it is unusable (all or nothing).
    static func measureOnce(_ measurer: any TextMeasurer, _ requests: [TextRequest]) -> [TextMeasurement]? {
        if requests.isEmpty { return [] }
        let result = measurer.measure(requests)
        if result.count != requests.count { return nil }
        for m in result {
            if !isSize(m.width) || !isSize(m.height) { return nil }
            for line in m.lines {
                if !line.width.isFinite || !line.baseline.isFinite { return nil }
            }
        }
        return result
    }

    private static func isSize(_ v: Double) -> Bool { v.isFinite && v >= 0.0 && v <= LayoutValidation.maxSize }

    /// A node's size from its measured label, following Mermaid 12.2.0's neo-look shape code.
    /// The stadium uses an exact circle where Mermaid uses a 49-segment polygon (its
    /// cosine-of-π/98 factor), so stadiums can be up to 0.05% narrower than Mermaid's.
    package static func nodeInput(
        _ shape: NodeShape, _ labelWidth: Double, _ labelHeight: Double, _ theme: Theme, minLabelWidth: Double? = nil
    ) -> LayoutNodeInput {
        let m = theme.metrics
        let minWidth = minLabelWidth ?? m.nodeLabelMinWidth
        let boxWidth = labelWidth < minWidth ? minWidth : labelWidth
        switch shape {
        case .rectangle:
            return LayoutNodeInput(boxWidth + m.rectPaddingX * 2.0, labelHeight + m.rectPaddingY * 2.0, .box, 0.0)
        case .round:
            return LayoutNodeInput(boxWidth + m.roundPadding * 2.0, labelHeight + m.roundPadding * 2.0, .box, theme.geometry.cornerRadius)
        case .stadium:
            let h = labelHeight + m.stadiumPaddingY
            var cap = h * h - labelHeight * labelHeight
            if cap < 0.0 { cap = 0.0 }
            let capWidth = cap.squareRoot()
            var w = boxWidth + h / 4.0 + m.stadiumPaddingX
            let minimum = 1.5 * h
            if minimum > w { w = minimum }
            let clear = boxWidth + m.stadiumPaddingX + h - capWidth
            if clear > w { w = clear }
            return LayoutNodeInput(w, h, .box, h / 2.0)
        case .diamond:
            let s = (boxWidth + m.diamondPadding) + (labelHeight + m.diamondPadding)
            return LayoutNodeInput(s, s, .diamond, 0.0)
        case .circle:
            let r = (labelWidth * labelWidth + labelHeight * labelHeight).squareRoot() / 2.0 + m.circlePadding
            return LayoutNodeInput(r * 2.0, r * 2.0, .ellipse, 0.0)
        // The other shapes are NodeShapes.input's; a rectangle stands in here.
        default:
            return LayoutNodeInput(boxWidth + m.rectPaddingX * 2.0, labelHeight + m.rectPaddingY * 2.0, .box, 0.0)
        }
    }
}
