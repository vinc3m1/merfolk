// The size guess for placeholders: stable tier (EstimatedSize, Merfolk.estimatedSize); the
// model-based entry point is preview. Port changes line by line to EstimatedSize.kt.
// Arithmetic only (+ - * /), so Kotlin and Swift agree to the bit.

/// A guessed diagram size in points, before any text is measured (native architecture doc,
/// section 8, "Before layout"). Zero for nothing to draw.
///
/// The guess uses only counts and the direction, with neo-lite's metrics: every node is a one-line
/// rectangle at its minimum width (152 × 41.5), nodes are packed into ranks of
/// `1 + (nodes - 1) / 6` (integer division) side by side, ranks are `rankSpacing` (50) apart plus
/// room for edge labels in proportion to the labelled edges (17.5 for TB and BT, 60 for LR and RL),
/// nodes in a rank `nodeSpacing` (50) apart, and `diagramPadding` (8) on every side.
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

    /// The natural-size guess for `model` (no width limit); ``zero`` for none or no nodes.
    @_spi(Preview)
    public static func of(_ model: DiagramModel?) -> EstimatedSize {
        guard case .flowchart(let flowchart) = model else { return zero }
        let n = flowchart.nodes.count
        if n == 0 { return zero }
        let e = flowchart.edges.count
        var labelled = 0
        for edge in flowchart.edges where edge.label != nil { labelled += 1 }
        let m = Theme.neoLite.metrics
        let nodeWidth = m.nodeLabelMinWidth + m.rectPaddingX * 2.0
        let lineHeight = m.fontSize * 1.25
        let nodeHeight = lineHeight + m.rectPaddingY * 2.0
        let breadth = 1 + (n - 1) / 6
        let ranks = (n + breadth - 1) / breadth
        let horizontal = flowchart.direction == .lr || flowchart.direction == .rl
        let labelRoom = horizontal ? m.nodeLabelMinWidth / 2.0 : lineHeight
        let share = e == 0 ? 0.0 : Double(labelled) / Double(e)
        let rankGap = m.rankSpacing + labelRoom * share
        let pad = m.diagramPadding * 2.0
        let across = Double(breadth)
        let along = Double(ranks)
        if horizontal {
            return EstimatedSize(
                width: pad + along * nodeWidth + (along - 1.0) * rankGap,
                height: pad + across * nodeHeight + (across - 1.0) * m.nodeSpacing
            )
        } else {
            return EstimatedSize(
                width: pad + across * nodeWidth + (across - 1.0) * m.nodeSpacing,
                height: pad + along * nodeHeight + (along - 1.0) * rankGap
            )
        }
    }
}
