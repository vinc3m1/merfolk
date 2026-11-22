// The size guess for placeholders: stable tier (EstimatedSize, Merfolk.estimatedSize); the
// model-based entry point is preview. Port changes line by line to EstimatedSize.kt.
// Arithmetic only (+ - * /), so Kotlin and Swift agree to the bit.

/// A guessed diagram size in points, before any text is measured (native architecture doc,
/// section 8, "Before layout"). Zero for nothing to draw.
///
/// The guess uses only counts and the direction, with neo-lite's metrics: every node is a one-line
/// rectangle at its minimum width (152 × 41.5), nodes are packed into ranks of
/// `1 + (nodes - 1) / 6` (integer division) side by side, ranks are `rankSpacing` (48) apart plus
/// room for edge labels in proportion to the labelled edges (17.5 for TB and BT, 60 for LR and RL),
/// nodes in a rank `nodeSpacing` (40) apart, and `diagramPadding` (8) on every side.
///
/// For a view that adapts the layout to its width (`LayoutPolicy.adaptive`), the guess follows the
/// planner's ladder without measuring anything, each rung only when the one before is wider than the
/// width class's budget: Pele's tight spacing (half the node spacing, three quarters of the rank
/// spacing); then nodes narrower, as wrapped labels make them, just enough to fit (2 points under the
/// budget, as wrap widths aim) but never below the planner's wrap floor of 5 ems; then, for a
/// top-level `LR` or `RL` flowchart the planner may turn, running down (`TB` or `BT`) with tight
/// spacing, and then narrower too. Otherwise the narrowest guess across: as the planner, the guess
/// turns only when that makes it fit. Nodes stay one line tall.
///
/// Equality is Kotlin's `Double.equals`: by bit pattern, with every NaN equal.
public struct EstimatedSize: Hashable, Sendable, CustomStringConvertible {
    public let width: Double
    public let height: Double

    public init(width: Double, height: Double) {
        self.width = width
        self.height = height
    }

    /// Nothing to draw.
    public static let zero = EstimatedSize(width: 0.0, height: 0.0)

    /// This size fitted to `width` as views fit diagrams: scaled down to fit, never up. An infinite or
    /// larger `width` keeps the size; a negative or NaN one gives zero.
    public func fitted(_ width: Double) -> EstimatedSize {
        if !(width >= 0.0) { return EstimatedSize.zero }
        if self.width <= width { return self }
        return EstimatedSize(width: width, height: height * width / self.width)
    }

    public static func == (a: EstimatedSize, b: EstimatedSize) -> Bool {
        bits(a.width) == bits(b.width) && bits(a.height) == bits(b.height)
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(Self.bits(width))
        hasher.combine(Self.bits(height))
    }

    private static func bits(_ v: Double) -> UInt64 { v.isNaN ? Double.nan.bitPattern : v.bitPattern }

    public var description: String { "EstimatedSize(\(width) × \(height))" }

    /// The natural-size guess for `model` (no width limit, as authored); ``zero`` for none or no nodes.
    @_spi(Preview)
    public static func of(_ model: DiagramModel?) -> EstimatedSize { of(model, viewport: .unbounded, policy: .asAuthored) }

    /// The guess for `model` laid out for `viewport` under `policy`, before it is fitted to a width:
    /// as authored, or with `.adaptive` following the planner's spacing and flip rungs (see the type).
    /// ``zero`` for none or no nodes.
    package static func of(_ model: DiagramModel?, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        guard let model else { return zero }
        return Families.estimate(model, viewport: viewport, policy: policy)
    }

    /// `of` for a flowchart: the guess the type describes.
    static func ofFlowchart(_ flowchart: FlowchartModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        if flowchart.nodes.isEmpty { return zero }
        let m = Theme.neoLite.metrics
        let normal = LayoutSpacing.of(m)
        let authored = guess(flowchart, flowchart.direction, normal, m.nodeLabelMinWidth)
        // A transcript is a sequence diagram's; a flowchart asked for one draws adaptive.
        if policy == .asAuthored { return authored }
        let budget = viewport.budget(m.fontSize)
        if authored.width <= budget { return authored }
        let compact = normal.compact()
        let tight = guess(flowchart, flowchart.direction, compact, m.nodeLabelMinWidth)
        if tight.width <= budget { return tight }
        let narrow = narrowed(flowchart, flowchart.direction, compact, budget)
        if narrow.width <= budget { return narrow }
        let across = flowchart.direction == .lr || flowchart.direction == .rl
        if !across || LayoutFlowchart.ownDirectionFollowsTop(flowchart) { return narrow }
        let down: FlowDirection = flowchart.direction == .rl ? .bt : .tb
        let turned = guess(flowchart, down, compact, m.nodeLabelMinWidth)
        if turned.width <= budget { return turned }
        let turnedNarrow = narrowed(flowchart, down, compact, budget)
        return turnedNarrow.width <= budget ? turnedNarrow : narrow
    }

    /// The guess for `flowchart` in `direction` with `spacing` and node labels as wide as fits
    /// 2 points under `budget`, between the wrap floor (5 ems) and the minimum label width.
    private static func narrowed(_ flowchart: FlowchartModel, _ direction: FlowDirection, _ spacing: LayoutSpacing, _ budget: Double) -> EstimatedSize {
        let m = Theme.neoLite.metrics
        let floor = m.fontSize * PlannerAdapt.wrapFloorEm
        let atFloor = guess(flowchart, direction, spacing, floor)
        let atMin = guess(flowchart, direction, spacing, m.nodeLabelMinWidth)
        // The width grows by the same amount for each point of label width: solve for the target.
        let perPoint = (atMin.width - atFloor.width) / (m.nodeLabelMinWidth - floor)
        var label = floor + (budget - PlannerAdapt.wrapMargin - atFloor.width) / perPoint
        if label < floor { label = floor }
        if label > m.nodeLabelMinWidth { label = m.nodeLabelMinWidth }
        return guess(flowchart, direction, spacing, label)
    }

    /// The guess for `flowchart` drawn in `direction` with `spacing` and node labels `labelWidth` wide.
    private static func guess(_ flowchart: FlowchartModel, _ direction: FlowDirection, _ spacing: LayoutSpacing, _ labelWidth: Double) -> EstimatedSize {
        let n = flowchart.nodes.count
        let e = flowchart.edges.count
        var labelled = 0
        for edge in flowchart.edges where edge.label != nil { labelled += 1 }
        let m = Theme.neoLite.metrics
        let nodeWidth = labelWidth + m.rectPaddingX * 2.0
        let lineHeight = m.fontSize * 1.25
        let nodeHeight = lineHeight + m.rectPaddingY * 2.0
        let breadth = 1 + (n - 1) / 6
        let ranks = (n + breadth - 1) / breadth
        let horizontal = direction == .lr || direction == .rl
        let labelRoom = horizontal ? m.nodeLabelMinWidth / 2.0 : lineHeight
        let share = e == 0 ? 0.0 : Double(labelled) / Double(e)
        let rankGap = spacing.rankSpacing + labelRoom * share
        let pad = m.diagramPadding * 2.0
        let across = Double(breadth)
        let along = Double(ranks)
        if horizontal {
            return EstimatedSize(
                width: pad + along * nodeWidth + (along - 1.0) * rankGap,
                height: pad + across * nodeHeight + (across - 1.0) * spacing.nodeSpacing
            )
        } else {
            return EstimatedSize(
                width: pad + across * nodeWidth + (across - 1.0) * spacing.nodeSpacing,
                height: pad + along * nodeHeight + (along - 1.0) * rankGap
            )
        }
    }
}
