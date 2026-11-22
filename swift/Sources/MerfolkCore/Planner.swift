// Measure and plan: internal tier (`package` access, Kotlin's @MerfolkInternal).
// Port changes line by line to Planner.kt.
//
// The planner sits above measurement (native architecture doc, section 5): it builds one batch of
// text requests, calls the measurer once, sizes the nodes, and runs the layout engine. Milestone 1
// applies no adaptations; the slot where they go is marked below.

/// What the planner changed to fit the viewport, for the host and for tests.
package struct AdaptationReport: Hashable, Sendable {
    /// Adaptations applied, in order. Always empty in milestone 1.
    package let adaptations: [String]
    /// True when the host's measurer returned the wrong count or a non-finite or negative size, so
    /// every label was measured with ``TestTextMeasurer`` instead (section 4: never mix two metric
    /// systems in one layout). Kotlin also falls back when the measurer throws; a Swift measurer cannot.
    package let measurerFallback: Bool

    package init(_ adaptations: [String], _ measurerFallback: Bool) {
        self.adaptations = adaptations
        self.measurerFallback = measurerFallback
    }
}

/// One batch of measure requests and which request each label uses.
package struct LabelBatch: Hashable, Sendable {
    /// Distinct requests in first-use order: node labels in node order, then edge labels in edge order.
    package let requests: [TextRequest]
    /// Index into `requests` for each node.
    package let nodeRequest: [Int]
    /// Index into `requests` for each edge, or -1 for an edge without a label.
    package let edgeRequest: [Int]

    package init(_ requests: [TextRequest], _ nodeRequest: [Int], _ edgeRequest: [Int]) {
        self.requests = requests
        self.nodeRequest = nodeRequest
        self.edgeRequest = edgeRequest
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
    package let graph: LayoutGraph
    package let layout: PositionedLayout
    package let report: AdaptationReport
    /// The requests the labels were measured with; the scene draws their spans and direction.
    package let labels: LabelBatch

    package init(
        _ model: FlowchartModel, _ nodeLabels: [TextMeasurement], _ edgeLabels: [TextMeasurement?], _ graph: LayoutGraph,
        _ layout: PositionedLayout, _ report: AdaptationReport, _ labels: LabelBatch
    ) {
        self.model = model
        self.nodeLabels = nodeLabels
        self.edgeLabels = edgeLabels
        self.graph = graph
        self.layout = layout
        self.report = report
        self.labels = labels
    }
}

/// A plan, or why there is none. `tooLarge` is set when the layout's size cap stopped it (`MF3006`).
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

    /// Measures, sizes and lays out `model`, its labels styled by `styles`. Calls `measurer` at most
    /// once. When `control` stops the work, the outcome has no plan and ``Control/stopReason`` says why.
    package func run(
        _ model: FlowchartModel, _ measurer: any TextMeasurer, _ control: Control = Control(), styles: LabelStyles = .none
    ) -> PlanOutcome {
        // The layout's size cap depends only on the edges' ends and lengths, so it is checked before
        // anything is measured: a diagram too large to lay out costs no measuring.
        let options = Self.layoutOptions(theme.metrics)
        let needed = LayeredLayout.layerNodeCount(model.nodes.count, Self.edgeInputs(model, []))
        if needed > options.maxLayerNodes {
            return PlanOutcome(
                nil, "too many nodes and bend points to lay out (\(needed))",
                tooLarge: TooLarge(needed, options.maxLayerNodes)
            )
        }
        let batch = Self.labelBatch(model, theme.metrics, styles)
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

        // Planner slot. Milestone 1 applies no adaptations. Later rules (fit to width, re-wrapping
        // labels from their break widths, a narrower wrap width measured once more, direction by
        // fit) go here, re-measuring at most twice more, and are listed in the report.
        let adaptations: [String] = []

        var nodeLabels: [TextMeasurement] = []
        nodeLabels.reserveCapacity(model.nodes.count)
        for i in model.nodes.indices { nodeLabels.append(measured[batch.nodeRequest[i]]) }
        var edgeLabels: [TextMeasurement?] = []
        edgeLabels.reserveCapacity(model.edges.count)
        for e in model.edges.indices {
            let r = batch.edgeRequest[e]
            edgeLabels.append(r < 0 ? nil : measured[r])
        }
        let graph = Self.layoutGraph(model, nodeLabels, edgeLabels, theme)
        if let invalid = LayoutValidation.validate(graph, options) { return PlanOutcome(nil, "invalid layout input: \(invalid)") }
        let outcome = LayeredLayout().layout(graph, options, control)
        guard let layout = outcome.layout else {
            return PlanOutcome(nil, outcome.error ?? "layout failed", tooLarge: outcome.tooLarge)
        }
        return PlanOutcome(PlannedLayout(model, nodeLabels, edgeLabels, graph, layout, AdaptationReport(adaptations, fallback), batch), nil)
    }

    /// A `TextRequest` compared as Kotlin's `TextRequest.equals` does: text by UTF-16 code units (Swift's
    /// `String ==` would merge canonically equivalent labels), sizes by `Double.equals` (bit patterns,
    /// all NaNs equal).
    private struct RequestKey: Hashable {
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
    package static func labelBatch(_ model: FlowchartModel, _ metrics: ThemeMetrics, _ styles: LabelStyles = .none) -> LabelBatch {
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
                spans: styles.node(i)
            )
            nodeRequest.append(add(request))
        }
        var edgeRequest: [Int] = []
        edgeRequest.reserveCapacity(model.edges.count)
        for e in model.edges.indices {
            let label = model.edges[e].label
            let request = label.map {
                TextRequest($0, size: metrics.fontSize, maxWidth: metrics.edgeLabelMaxWidth, weight: SceneBuilder.labelWeight, spans: styles.edge(e))
            }
            edgeRequest.append(request.map { add($0) } ?? -1)
        }
        return LabelBatch(requests, nodeRequest, edgeRequest)
    }

    /// The measurer's answer, or nil if it is unusable (all or nothing).
    private static func measureOnce(_ measurer: any TextMeasurer, _ requests: [TextRequest]) -> [TextMeasurement]? {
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

    package static func layoutOptions(_ metrics: ThemeMetrics) -> LayoutOptions {
        LayoutOptions(
            nodeSpacing: metrics.nodeSpacing,
            rankSpacing: metrics.rankSpacing,
            edgeSpacing: metrics.edgeSpacing,
            padding: metrics.diagramPadding,
            selfLoopSize: metrics.selfLoopSize
        )
    }

    package static func layoutGraph(
        _ model: FlowchartModel,
        _ nodeLabels: [TextMeasurement],
        _ edgeLabels: [TextMeasurement?],
        _ theme: Theme
    ) -> LayoutGraph {
        var nodes: [LayoutNodeInput] = []
        nodes.reserveCapacity(model.nodes.count)
        for i in model.nodes.indices {
            nodes.append(nodeInput(model.nodes[i].shape, nodeLabels[i].width, nodeLabels[i].height, theme))
        }
        return LayoutGraph(model.direction, nodes, edgeInputs(model, edgeLabels))
    }

    /// The layout's edges, between node indices. Without `edgeLabels` (empty), no edge has a label.
    private static func edgeInputs(_ model: FlowchartModel, _ edgeLabels: [TextMeasurement?]) -> [LayoutEdgeInput] {
        // Keyed by UTF-16 code units, as the parser keys ids (conformance/README.md, parser choice 12).
        var ids: [[UInt16]: Int] = [:] // lookup only, never iterated
        for i in model.nodes.indices { ids[Array(model.nodes[i].id.utf16)] = i }
        var edges: [LayoutEdgeInput] = []
        edges.reserveCapacity(model.edges.count)
        for e in model.edges.indices {
            let edge = model.edges[e]
            let label = e < edgeLabels.count ? edgeLabels[e] : nil
            let from = ids[Array(edge.from.utf16)] ?? -1
            let to = ids[Array(edge.to.utf16)] ?? -1
            edges.append(
                LayoutEdgeInput(
                    from, to, edge.length, label != nil,
                    label?.width ?? 0.0, label?.height ?? 0.0
                )
            )
        }
        return edges
    }

    /// A node's size from its measured label, following Mermaid 12.2.0's neo-look shape code.
    /// The stadium uses an exact circle where Mermaid uses a 49-segment polygon (its
    /// cosine-of-π/98 factor), so stadiums can be up to 0.05% narrower than Mermaid's.
    package static func nodeInput(_ shape: NodeShape, _ labelWidth: Double, _ labelHeight: Double, _ theme: Theme) -> LayoutNodeInput {
        let m = theme.metrics
        let boxWidth = labelWidth < m.nodeLabelMinWidth ? m.nodeLabelMinWidth : labelWidth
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
