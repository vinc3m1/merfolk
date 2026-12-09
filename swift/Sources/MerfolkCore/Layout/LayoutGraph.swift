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

    /// The closed polygon `NodeGeometry.outline`, centred on the box.
    case polygon
}

/// A node's drawn size and outline, from its measured label: not rotated by the direction. `geometry`
/// is how to draw it, for every shape but the first five (which the scene draws from `boundary`).
package struct LayoutNodeInput: Hashable, Sendable {
    package let width: Double
    package let height: Double
    package let boundary: Boundary
    package let cornerRadius: Double
    package let geometry: NodeGeometry?

    package init(_ width: Double, _ height: Double, _ boundary: Boundary, _ cornerRadius: Double, _ geometry: NodeGeometry? = nil) {
        self.width = width
        self.height = height
        self.boundary = boundary
        self.cornerRadius = cornerRadius
        self.geometry = geometry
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

/// A routed edge: a route between two different nodes or clusters, or a self-loop.
package enum PositionedEdge: Hashable, Sendable {
    case route(Route)
    case loop(Loop)

    /// The route, or the loop's cubic.
    package var points: [Point] {
        switch self {
        case .route(let r): r.points
        case .loop(let l): l.points
        }
    }

    /// The box behind the label, centred on its place; nil when the edge has no label.
    package var label: Box? {
        switch self {
        case .route(let r): r.label
        case .loop(let l): l.label
        }
    }

    /// An edge between two different nodes or clusters: `points` is the route from the `from` end to
    /// the `to` end, both ends on their outlines (a node's shape, a cluster's box), and `axes` says for
    /// each point whether the route runs into it vertically (0) or horizontally (1). The scene turns it
    /// into curves (Pele's `routePath`). `startSide` and `endSide` are the sides of the ends' layout
    /// boxes that the route leaves and arrives at (0 top, 1 right, 2 bottom, 3 left, -1 none), which
    /// decide how far from a node its edges start to turn.
    package struct Route: Hashable, Sendable {
        package let points: [Point]
        package let axes: [Int]
        package let label: Box?
        package let startSide: Int
        package let endSide: Int

        package init(_ points: [Point], _ axes: [Int], _ label: Box?, _ startSide: Int, _ endSide: Int) {
            self.points = points
            self.axes = axes
            self.label = label
            self.startSide = startSide
            self.endSide = endSide
        }
    }

    /// A self-loop: `index` is its index among the loops on its node (0 first), `sideways` says whether
    /// it sits below the node (a flow across) rather than to its right, and `points` is its cubic
    /// (start, two control points, end) without room for an arrowhead.
    package struct Loop: Hashable, Sendable {
        package let points: [Point]
        package let label: Box?
        package let index: Int
        package let sideways: Bool

        package init(_ points: [Point], _ label: Box?, _ index: Int, _ sideways: Bool) {
            self.points = points
            self.label = label
            self.index = index
            self.sideways = sideways
        }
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

    /// How a layout's error starts when its input was valid but too large (a size past ``maxSize``, more
    /// items than the layout takes, or groups nested deeper): an `MF3006` for the host, not a bug.
    static let tooLarge = "too large to lay out: "

    /// The layout's error for groups nested more than ``PeleLayout/maxNesting`` deep, which only a
    /// `Limits.maxSubgraphDepth` above it lets a parser make.
    static let tooDeep = tooLarge + "groups nested more than \(PeleLayout.maxNesting) deep"

    /// Whether a layout `error` says the input was only too large (``tooLarge``).
    static func isTooLarge(_ error: String?) -> Bool {
        guard let error else { return false }
        return error.utf16HasPrefix(tooLarge)
    }
}

/// Where outlines are. Arithmetic and sqrt only, so Kotlin and Swift agree to the bit.
package enum Outline {
    /// The point where the ray from the centre (`centerX`, `centerY`) towards (`towardX`, `towardY`)
    /// leaves the outline. A degenerate ray (toward the centre itself) leaves through the bottom.
    /// `polygon` is the outline for `Boundary.polygon`, relative to the centre; the ray leaves it at its
    /// farthest crossing (a box when it crosses none).
    package static func clip(
        _ boundary: Boundary,
        _ cornerRadius: Double,
        _ centerX: Double,
        _ centerY: Double,
        _ halfWidth: Double,
        _ halfHeight: Double,
        _ towardX: Double,
        _ towardY: Double,
        _ polygon: [Point]? = nil
    ) -> Point {
        let dx = towardX - centerX
        var dy = towardY - centerY
        if dx == 0.0 && dy == 0.0 {
            dy = 1.0
        }
        if halfWidth <= 0.0 || halfHeight <= 0.0 { return Point(centerX, centerY) }
        if boundary == .polygon, let polygon {
            let t = polygonExit(polygon, dx, dy)
            if t > 0.0 { return Point(centerX + dx * t, centerY + dy * t) }
            return clip(.box, 0.0, centerX, centerY, halfWidth, halfHeight, towardX, towardY)
        }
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
        case .box, .polygon:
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
        _ boundary: Boundary, _ cornerRadius: Double, _ halfWidth: Double, _ halfHeight: Double, _ side: Int, _ along: Double,
        _ polygon: [Point]? = nil
    ) -> Double {
        // The half-length of the side and the depth of the shape behind it.
        let across = side == 1 || side == 3
        let half = across ? halfHeight : halfWidth
        let depth = across ? halfWidth : halfHeight
        if half <= 0.0 || depth <= 0.0 { return 0.0 }
        if boundary == .polygon, let polygon {
            var a = along
            if a > half { a = half }
            if a < -half { a = -half }
            var d = polygonInset(polygon, halfWidth, halfHeight, side, a)
            // A line that misses the outline (a narrow part of it) takes the middle's depth.
            if d < 0.0 { d = polygonInset(polygon, halfWidth, halfHeight, side, 0.0) }
            return d < 0.0 ? 0.0 : d
        }
        var t = abs(along)
        if t > half { t = half }
        switch boundary {
        case .box, .polygon:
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

    /// How far along the ray (`dx`, `dy`) from the centre it last crosses `polygon` (points relative to
    /// the centre), in units of the ray; 0 when it crosses none.
    private static func polygonExit(_ polygon: [Point], _ dx: Double, _ dy: Double) -> Double {
        var best = 0.0
        let n = polygon.count
        for k in 0..<n {
            let a = polygon[k]
            let b = polygon[k + 1 == n ? 0 : k + 1]
            let ex = b.x - a.x
            let ey = b.y - a.y
            let denom = dx * ey - dy * ex
            if denom == 0.0 { continue }
            let t = (a.x * ey - a.y * ex) / denom
            let s = (a.x * dy - a.y * dx) / denom
            if s < 0.0 || s > 1.0 || t <= 0.0 { continue }
            if t > best { best = t }
        }
        return best
    }

    /// How far inside its box `polygon` is from `side`, on the line `along` from the middle of that side
    /// (to the right on the top and bottom, down on the left and right); -1 when the line misses it.
    private static func polygonInset(_ polygon: [Point], _ halfWidth: Double, _ halfHeight: Double, _ side: Int, _ along: Double) -> Double {
        let vertical = side == 0 || side == 2
        var found = false
        var nearest = 0.0
        let n = polygon.count
        for k in 0..<n {
            let a = polygon[k]
            let b = polygon[k + 1 == n ? 0 : k + 1]
            // The line is x = along on the top and bottom, y = along on the sides.
            let a0 = vertical ? a.x : a.y
            let b0 = vertical ? b.x : b.y
            if a0 == b0 { continue }
            let lo = a0 < b0 ? a0 : b0
            let hi = a0 < b0 ? b0 : a0
            if along < lo || along > hi { continue }
            let a1 = vertical ? a.y : a.x
            let b1 = vertical ? b.y : b.x
            let v = a1 + (along - a0) * (b1 - a1) / (b0 - a0)
            // Nearest to the side: the smallest y from the top, the largest from the bottom, and so on.
            let score = side == 0 || side == 3 ? v : -v
            if !found || score < nearest {
                nearest = score
                found = true
            }
        }
        if !found { return -1.0 }
        switch side {
        case 0: return nearest + halfHeight
        case 2: return halfHeight + nearest
        case 3: return nearest + halfWidth
        default: return halfWidth + nearest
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
