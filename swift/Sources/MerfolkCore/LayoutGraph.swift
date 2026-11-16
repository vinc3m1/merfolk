// The layout engine's inputs and outputs: internal tier (`package` access, Kotlin's @MerfolkInternal).
// Port changes line by line to LayoutGraph.kt.
//
// Layout and scene code use only + - * / and sqrt, abs, floor, ceil, min, max (tools/check-float-ops.sh).

/// The outline an edge is clipped to.
package enum Boundary: Hashable, Sendable {
    /// A rectangle; with a corner radius, a rounded rectangle (stadiums use half the height).
    case box

    /// `|x| / halfWidth + |y| / halfHeight = 1`.
    case diamond

    /// An ellipse filling the box (a circle when square).
    case ellipse
}

/// A node to place: its final size, not rotated by the direction.
package struct LayoutNodeInput: Hashable, Sendable {
    package let width: Double
    package let height: Double
    package let boundary: Boundary
    package let cornerRadius: Double

    package init(_ width: Double, _ height: Double, _ boundary: Boundary, _ cornerRadius: Double) {
        self.width = width
        self.height = height
        self.boundary = boundary
        self.cornerRadius = cornerRadius
    }
}

/// An edge to route, between node indices.
///
/// `minLength` is Mermaid's link length (1 for `-->`): the least number of ranks the edge spans.
/// `labelWidth` and `labelHeight` are the label's box, or 0 × 0 with `hasLabel` false.
package struct LayoutEdgeInput: Hashable, Sendable {
    package let from: Int
    package let to: Int
    package let minLength: Int
    package let hasLabel: Bool
    package let labelWidth: Double
    package let labelHeight: Double

    package init(_ from: Int, _ to: Int, _ minLength: Int, _ hasLabel: Bool, _ labelWidth: Double, _ labelHeight: Double) {
        self.from = from
        self.to = to
        self.minLength = minLength
        self.hasLabel = hasLabel
        self.labelWidth = labelWidth
        self.labelHeight = labelHeight
    }
}

package struct LayoutGraph: Hashable, Sendable {
    package let direction: FlowDirection
    package let nodes: [LayoutNodeInput]
    package let edges: [LayoutEdgeInput]

    package init(_ direction: FlowDirection, _ nodes: [LayoutNodeInput], _ edges: [LayoutEdgeInput]) {
        self.direction = direction
        self.nodes = nodes
        self.edges = edges
    }
}

/// Spacing and work caps. All iteration counts are fixed, so layout is deterministic.
package struct LayoutOptions: Hashable, Sendable {
    package let nodeSpacing: Double
    package let rankSpacing: Double
    package let edgeSpacing: Double
    package let padding: Double
    package let selfLoopSize: Double
    /// Down-and-up barycentre sweep pairs.
    package let orderingIterations: Int
    /// Down-and-up coordinate passes.
    package let coordinateIterations: Int
    /// Most nodes plus bend points the layout will build; above it, layout fails with `LayoutOutcome.tooLarge`.
    package let maxLayerNodes: Int

    package init(
        nodeSpacing: Double,
        rankSpacing: Double,
        edgeSpacing: Double,
        padding: Double,
        selfLoopSize: Double,
        orderingIterations: Int = 4,
        coordinateIterations: Int = 4,
        maxLayerNodes: Int = 100_000
    ) {
        self.nodeSpacing = nodeSpacing
        self.rankSpacing = rankSpacing
        self.edgeSpacing = edgeSpacing
        self.padding = padding
        self.selfLoopSize = selfLoopSize
        self.orderingIterations = orderingIterations
        self.coordinateIterations = coordinateIterations
        self.maxLayerNodes = maxLayerNodes
    }
}

package struct Point: Hashable, Sendable, CustomStringConvertible {
    package let x: Double
    package let y: Double

    package init(_ x: Double, _ y: Double) {
        self.x = x
        self.y = y
    }

    package var description: String { "(\(x), \(y))" }
}

/// An axis-aligned box; `x`, `y` is the top-left corner.
package struct Box: Hashable, Sendable, CustomStringConvertible {
    package let x: Double
    package let y: Double
    package let width: Double
    package let height: Double

    package init(_ x: Double, _ y: Double, _ width: Double, _ height: Double) {
        self.x = x
        self.y = y
        self.width = width
        self.height = height
    }

    package var description: String { "Box(\(x), \(y), \(width) × \(height))" }
}

/// A placed node.
///
/// `rank` is the layer, 0 first in the flow direction. `order` is the position among the nodes of its
/// rank, 0 first (left in TB, top in LR).
package struct PositionedNode: Hashable, Sendable {
    package let centerX: Double
    package let centerY: Double
    package let width: Double
    package let height: Double
    package let rank: Int
    package let order: Int

    package init(_ centerX: Double, _ centerY: Double, _ width: Double, _ height: Double, _ rank: Int, _ order: Int) {
        self.centerX = centerX
        self.centerY = centerY
        self.width = width
        self.height = height
        self.rank = rank
        self.order = order
    }
}

/// A routed edge: a polyline from the `from` node's outline to the `to` node's outline.
///
/// `reversed` is true when the edge closed a cycle and was laid out pointing backwards. `label` is the
/// label box, centred on the line; nil when the edge has no label.
package struct PositionedEdge: Hashable, Sendable {
    package let points: [Point]
    package let label: Box?
    package let reversed: Bool

    package init(_ points: [Point], _ label: Box?, _ reversed: Bool) {
        self.points = points
        self.label = label
        self.reversed = reversed
    }
}

/// The layout: everything in diagram points, inside `0..width` × `0..height`.
package struct PositionedLayout: Hashable, Sendable {
    package let width: Double
    package let height: Double
    package let nodes: [PositionedNode]
    package let edges: [PositionedEdge]

    package init(_ width: Double, _ height: Double, _ nodes: [PositionedNode], _ edges: [PositionedEdge]) {
        self.width = width
        self.height = height
        self.nodes = nodes
        self.edges = edges
    }
}

/// A graph too large to lay out: its layer graph needs `layerNodes` nodes plus bend points, more than `limit`.
package struct TooLarge: Hashable, Sendable {
    package let layerNodes: Int
    package let limit: Int

    package init(_ layerNodes: Int, _ limit: Int) {
        self.layerNodes = layerNodes
        self.limit = limit
    }
}

/// A layout, or why there is none. `tooLarge` is set when the graph is over `LayoutOptions.maxLayerNodes`.
package struct LayoutOutcome: Sendable {
    package let layout: PositionedLayout?
    package let error: String?
    package let tooLarge: TooLarge?

    package init(_ layout: PositionedLayout?, _ error: String?, tooLarge: TooLarge? = nil) {
        self.layout = layout
        self.error = error
        self.tooLarge = tooLarge
    }
}

/// The internal seam for layout engines: the simple layered layout now, the Pele port in milestone 2.
protocol LayoutEngine {
    /// Lays out a graph that `LayoutValidation.validate` accepted. Pure: same input, same output.
    /// Charges `control` at loop level and returns no layout once it says stop.
    func layout(_ graph: LayoutGraph, _ options: LayoutOptions, _ control: Control) -> LayoutOutcome
}

package enum LayoutValidation {
    /// Largest accepted size or spacing, in points (native architecture doc, section 10).
    package static let maxSize: Double = 1_000_000.0

    /// Why `graph` cannot be laid out, or nil if it can. Never call a layout engine on an invalid graph.
    package static func validate(_ graph: LayoutGraph, _ options: LayoutOptions) -> String? {
        if !isSize(options.nodeSpacing) || !isSize(options.rankSpacing) || !isSize(options.edgeSpacing)
            || !isSize(options.padding) || !isSize(options.selfLoopSize)
        {
            return "spacing must be finite, at least 0 and at most 1e6"
        }
        if options.orderingIterations < 0 || options.coordinateIterations < 0 || options.maxLayerNodes < 0 {
            return "iteration caps must not be negative"
        }
        for i in graph.nodes.indices {
            let node = graph.nodes[i]
            if !isSize(node.width) || !isSize(node.height) || !isSize(node.cornerRadius) {
                return "node \(i): sizes must be finite, at least 0 and at most 1e6"
            }
        }
        for i in graph.edges.indices {
            let edge = graph.edges[i]
            if edge.from < 0 || edge.from >= graph.nodes.count || edge.to < 0 || edge.to >= graph.nodes.count {
                return "edge \(i): end out of range"
            }
            if edge.minLength < 1 || edge.minLength > 10 { return "edge \(i): minLength must be 1 to 10" }
            if !isSize(edge.labelWidth) || !isSize(edge.labelHeight) {
                return "edge \(i): label sizes must be finite, at least 0 and at most 1e6"
            }
        }
        return nil
    }

    private static func isSize(_ v: Double) -> Bool { v.isFinite && v >= 0.0 && v <= maxSize }
}

/// Where outlines are. Arithmetic and sqrt only, so Kotlin and Swift agree to the bit.
package enum Outline {
    /// The point where the ray from the centre (`centerX`, `centerY`) towards (`towardX`, `towardY`)
    /// leaves the outline. A degenerate ray (toward the centre itself) leaves through the bottom.
    package static func clip(
        _ boundary: Boundary,
        _ cornerRadius: Double,
        _ centerX: Double,
        _ centerY: Double,
        _ halfWidth: Double,
        _ halfHeight: Double,
        _ towardX: Double,
        _ towardY: Double
    ) -> Point {
        let dx = towardX - centerX
        var dy = towardY - centerY
        if dx == 0.0 && dy == 0.0 {
            dy = 1.0
        }
        if halfWidth <= 0.0 || halfHeight <= 0.0 { return Point(centerX, centerY) }
        let adx = abs(dx)
        let ady = abs(dy)
        var t: Double
        switch boundary {
        case .ellipse:
            let a = dx / halfWidth
            let b = dy / halfHeight
            t = 1.0 / (a * a + b * b).squareRoot()
        case .diamond:
            t = 1.0 / (adx / halfWidth + ady / halfHeight)
        case .box:
            let tx = adx > 0.0 ? halfWidth / adx : Double.infinity
            let ty = ady > 0.0 ? halfHeight / ady : Double.infinity
            t = tx < ty ? tx : ty
            let r = clampRadius(cornerRadius, halfWidth, halfHeight)
            let cornerX = halfWidth - r
            let cornerY = halfHeight - r
            if r > 0.0 && t * adx > cornerX && t * ady > cornerY {
                // The ray leaves through a rounded corner: the far root of |s * d - c| = r.
                let a = adx * adx + ady * ady
                let b = -2.0 * (adx * cornerX + ady * cornerY)
                let c = cornerX * cornerX + cornerY * cornerY - r * r
                var disc = b * b - 4.0 * a * c
                if disc < 0.0 { disc = 0.0 }
                t = (-b + disc.squareRoot()) / (2.0 * a)
            }
        }
        return Point(centerX + dx * t, centerY + dy * t)
    }

    /// The corner radius actually drawn: at most half the shorter side.
    package static func clampRadius(_ cornerRadius: Double, _ halfWidth: Double, _ halfHeight: Double) -> Double {
        var r = cornerRadius
        if r > halfWidth { r = halfWidth }
        if r > halfHeight { r = halfHeight }
        if r < 0.0 { r = 0.0 }
        return r
    }
}
