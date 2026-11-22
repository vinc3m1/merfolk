// The layout's inputs and outputs: internal tier (`package` access, Kotlin's @MerfolkInternal).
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

/// A node's drawn size and outline, from its measured label: not rotated by the direction.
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

/// A placed node: its centre and its drawn size (the layout's box may be wider, to hold self-loops).
package struct PositionedNode: Hashable, Sendable {
    package let centerX: Double
    package let centerY: Double
    package let width: Double
    package let height: Double

    package init(_ centerX: Double, _ centerY: Double, _ width: Double, _ height: Double) {
        self.centerX = centerX
        self.centerY = centerY
        self.width = width
        self.height = height
    }
}

/// A placed cluster (subgraph): its box, and the centre of its title.
///
/// `direction` is the direction its contents flow in: its own, or the diagram's or its parent's when
/// it has none or an edge crosses its border (Mermaid's rule). `titleOverEdges` is true when an edge
/// runs through the title wherever it is put along the top, so the title is drawn over the edges
/// instead of under them.
package struct PositionedCluster: Hashable, Sendable {
    package let box: Box
    package let titleX: Double
    package let titleY: Double
    package let titleOverEdges: Bool
    package let direction: FlowDirection

    package init(_ box: Box, _ titleX: Double, _ titleY: Double, _ titleOverEdges: Bool, _ direction: FlowDirection) {
        self.box = box
        self.titleX = titleX
        self.titleY = titleY
        self.titleOverEdges = titleOverEdges
        self.direction = direction
    }
}

/// A routed edge.
///
/// For an edge between two different nodes or clusters, `points` is the route from the `from` end to
/// the `to` end, both ends on their outlines (a node's shape, a cluster's box), and `axes` says for
/// each point whether the route runs into it vertically (0) or horizontally (1). The scene turns it
/// into curves (Pele's `routePath`). `startSide` and `endSide` are the sides of the ends' layout boxes
/// that the route leaves and arrives at (0 top, 1 right, 2 bottom, 3 left, -1 none), which decide how
/// far from a node its edges start to turn.
///
/// For a self-loop, `loop` is its index among the loops on its node (0 first; -1 for any other
/// edge), `loopSideways` says whether the loop sits below the node (a flow across) rather than to its
/// right, `points` is the loop's cubic (start, two control points, end) without room for an
/// arrowhead, and `axes` is empty.
///
/// `label` is the box behind the label, centred on its place; nil when the edge has no label.
package struct PositionedEdge: Hashable, Sendable {
    package let points: [Point]
    package let axes: [Int]
    package let label: Box?
    package let startSide: Int
    package let endSide: Int
    package let loop: Int
    package let loopSideways: Bool

    package init(_ points: [Point], _ axes: [Int], _ label: Box?, _ startSide: Int, _ endSide: Int, _ loop: Int, _ loopSideways: Bool) {
        self.points = points
        self.axes = axes
        self.label = label
        self.startSide = startSide
        self.endSide = endSide
        self.loop = loop
        self.loopSideways = loopSideways
    }
}

/// The layout: everything in diagram points, inside `0..width` × `0..height`.
package struct PositionedLayout: Hashable, Sendable {
    package let width: Double
    package let height: Double
    /// One per node, in model order.
    package let nodes: [PositionedNode]
    /// One per cluster, in model order.
    package let clusters: [PositionedCluster]
    /// One per edge, in model order.
    package let edges: [PositionedEdge]

    package init(_ width: Double, _ height: Double, _ nodes: [PositionedNode], _ clusters: [PositionedCluster], _ edges: [PositionedEdge]) {
        self.width = width
        self.height = height
        self.nodes = nodes
        self.clusters = clusters
        self.edges = edges
    }
}

/// A graph too large to lay out: `items` nodes, clusters and edges, more than `limit`.
package struct TooLarge: Hashable, Sendable {
    package let items: Int
    package let limit: Int

    package init(_ items: Int, _ limit: Int) {
        self.items = items
        self.limit = limit
    }
}

package enum LayoutValidation {
    /// Largest accepted size or spacing, in points (native architecture doc, section 10).
    package static let maxSize: Double = 1_000_000.0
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

    /// How far inside its bounding box an outline is on one side, `along` from the middle of that
    /// side (to the right on the top and bottom, down on the left and right): 0 where the outline
    /// touches the box. `side` is 0 top, 1 right, 2 bottom, 3 left. Used to move a route end from a
    /// node's box onto its outline straight in from the side, as Pele's `insetRoute` does, so the
    /// route keeps its direction into the node.
    package static func inset(
        _ boundary: Boundary, _ cornerRadius: Double, _ halfWidth: Double, _ halfHeight: Double, _ side: Int, _ along: Double
    ) -> Double {
        // The half-length of the side and the depth of the shape behind it.
        let across = side == 1 || side == 3
        let half = across ? halfHeight : halfWidth
        let depth = across ? halfWidth : halfHeight
        if half <= 0.0 || depth <= 0.0 { return 0.0 }
        var t = abs(along)
        if t > half { t = half }
        switch boundary {
        case .box:
            let r = clampRadius(cornerRadius, halfWidth, halfHeight)
            var k = t - (half - r)
            if k <= 0.0 {
                return 0.0
            } else {
                if k > r { k = r }
                var s = r * r - k * k
                if s < 0.0 { s = 0.0 }
                return r - s.squareRoot()
            }
        case .diamond:
            return depth * t / half
        case .ellipse:
            let k = t / half
            var s = 1.0 - k * k
            if s < 0.0 { s = 0.0 }
            return depth * (1.0 - s.squareRoot())
        }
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
