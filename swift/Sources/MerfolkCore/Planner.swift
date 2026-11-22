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
    /// How many times the measurer was called: 1, or 2 when wrapped labels were measured again.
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

/// Styled spans for labels, by node and edge index (a missing or empty list is plain text). The
/// parser does not make spans yet (Markdown labels come later); hosts and tests set them here.
package struct LabelStyles: Hashable, Sendable {
    package let nodeSpans: [[TextSpan]]
    package let edgeSpans: [[TextSpan]]

    package init(nodeSpans: [[TextSpan]] = [], edgeSpans: [[TextSpan]] = []) {
        self.nodeSpans = nodeSpans
        self.edgeSpans = edgeSpans
    }

    package func node(_ index: Int) -> [TextSpan] { index >= 0 && index < nodeSpans.count ? nodeSpans[index] : [] }

    package func edge(_ index: Int) -> [TextSpan] { index >= 0 && index < edgeSpans.count ? edgeSpans[index] : [] }

    package static let none = LabelStyles()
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

    package init(
        _ model: FlowchartModel, _ nodeLabels: [TextMeasurement], _ edgeLabels: [TextMeasurement?],
        _ clusterTitles: [TextMeasurement?], _ shapes: [LayoutNodeInput], _ layout: PositionedLayout, _ report: AdaptationReport,
        _ labels: LabelBatch, _ direction: FlowDirection? = nil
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

    /// Measures, sizes and lays out `model`, its labels styled by `styles`. Calls `measurer` once, or
    /// twice when `policy` is ``LayoutPolicy/adaptive`` and labels are wrapped narrower to fit
    /// `viewport` (PlannerAdapt.swift; `prior` is the view's last ``AdaptationReport/decision``). When
    /// `control` stops the work, the outcome has no plan and ``Control/stopReason`` says why.
    package func run(
        _ model: FlowchartModel, _ measurer: any TextMeasurer, _ control: Control = Control(), styles: LabelStyles = .none,
        viewport: Viewport = .unbounded, policy: LayoutPolicy = .asAuthored, prior: AdaptationDecision? = nil
    ) -> PlanOutcome {
        // The layout's size cap counts nodes, clusters and edges, so it is checked before anything
        // is measured: a diagram too large to lay out costs no measuring.
        let items = model.nodes.count + model.clusters.count + model.edges.count
        if items > PeleLayout.maxItems {
            return PlanOutcome(nil, "too many nodes, clusters and edges to lay out (\(items))", tooLarge: TooLarge(items, PeleLayout.maxItems))
        }
        let budget = viewport.budget(theme.metrics.fontSize)
        // Adapting needs a width to fit; it asks for break widths, to re-wrap labels by arithmetic.
        let adaptive = policy == .adaptive && budget != Double.infinity
        let batch = Self.labelBatch(model, theme.metrics, styles, reportBreaks: adaptive)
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
            var adapt = PlannerAdapt(self, model, measurer, control, viewport, prior)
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
        return PlanOutcome(PlannedLayout(model, a.labels.nodes, a.labels.edges, a.labels.titles, a.shapes, a.layout, report, batch), nil)
    }

    /// Sizes the nodes from `labels`, each at least `minLabelWidth` wide inside, and lays out `model`
    /// with `spacing`, its top level flowing in `direction`.
    func attempt(
        _ model: FlowchartModel, _ labels: LabelSet, _ spacing: LayoutSpacing, _ minLabelWidth: Double, _ direction: FlowDirection,
        _ control: Control
    ) -> AttemptOutcome {
        var shapes: [LayoutNodeInput] = []
        shapes.reserveCapacity(model.nodes.count)
        for i in model.nodes.indices {
            shapes.append(Self.nodeInput(model.nodes[i].shape, labels.nodes[i].width, labels.nodes[i].height, theme, minLabelWidth: minLabelWidth))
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

        init(_ request: TextRequest) {
            text = Array(request.text.utf16)
            size = Self.bits(request.size)
            maxWidth = Self.bits(request.maxWidth)
            weight = request.weight
            spans = request.spans
            direction = request.direction
            reportBreaks = request.reportBreaks
        }

        private static func bits(_ v: Double) -> UInt64 { v.isNaN ? Double.nan.bitPattern : v.bitPattern }
    }

    /// The measure batch: one request per distinct (text, wrap width, spans), size from the theme.
    /// Cluster titles do not wrap (Pele and Mermaid give them the room they need). `reportBreaks` asks
    /// for break widths, which the adaptive planner re-wraps labels from.
    package static func labelBatch(
        _ model: FlowchartModel, _ metrics: ThemeMetrics, _ styles: LabelStyles = .none, reportBreaks: Bool = false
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
        var nodeRequest: [Int] = []
        nodeRequest.reserveCapacity(model.nodes.count)
        for i in model.nodes.indices {
            let request = TextRequest(
                model.nodes[i].label, size: metrics.fontSize, maxWidth: metrics.nodeLabelMaxWidth, weight: SceneBuilder.labelWeight,
                spans: styles.node(i), reportBreaks: reportBreaks
            )
            nodeRequest.append(add(request))
        }
        var edgeRequest: [Int] = []
        edgeRequest.reserveCapacity(model.edges.count)
        for e in model.edges.indices {
            let label = model.edges[e].label
            let request = label.map {
                TextRequest(
                    $0, size: metrics.fontSize, maxWidth: metrics.edgeLabelMaxWidth, weight: SceneBuilder.labelWeight, spans: styles.edge(e),
                    reportBreaks: reportBreaks
                )
            }
            edgeRequest.append(request.map { add($0) } ?? -1)
        }
        var clusterRequest: [Int] = []
        clusterRequest.reserveCapacity(model.clusters.count)
        for cluster in model.clusters {
            let title = cluster.title
            clusterRequest.append(title.isEmpty ? -1 : add(TextRequest(title, size: metrics.fontSize, maxWidth: Double.infinity, weight: SceneBuilder.labelWeight)))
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
        }
    }
}
