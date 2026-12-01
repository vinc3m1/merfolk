// A flowchart's layout with the Pele port: internal tier (`package` access, Kotlin's internal).
// merfolk's code, after the layout half of Pele's flowchart renderer (src/diagrams/flowchart/render.ts
// at 3a2f075): how it builds the layout's nodes and edges from a flowchart, grows a node for its
// self-loops, places cluster titles and moves route ends onto the shapes. Port changes line by line
// to LayoutFlowchart.kt. Arithmetic and sqrt only (tools/check-float-ops.sh).
//
// Swift notes: ids are keyed by their UTF-16 code units, as the parser keys them (conformance/README.md,
// parser choice 12). The ancestor walks are loops with a hop cap, as in Kotlin. Every index read
// here is either built here or comes from a graph PeleLayout.validate accepted.

/// A layout, or why there is none ("stopped" when the ``Control`` said stop).
package struct FlowLayoutOutcome {
    package let layout: PositionedLayout?
    package let error: String?

    package init(_ layout: PositionedLayout?, _ error: String?) {
        self.layout = layout
        self.error = error
    }
}

/// The spacing the layout uses: the theme's (``of(_:)``), or Pele's tight variant of it
/// (``compact()``) when the planner tightens a diagram to fit a phone (layout strategy doc, section
/// 4.2, tier 1).
package struct LayoutSpacing: Hashable, Sendable {
    package let nodeSpacing: Double
    package let rankSpacing: Double
    package let edgeSpacing: Double
    package let portSpacing: Double
    package let clusterPadding: Double

    package init(_ nodeSpacing: Double, _ rankSpacing: Double, _ edgeSpacing: Double, _ portSpacing: Double, _ clusterPadding: Double) {
        self.nodeSpacing = nodeSpacing
        self.rankSpacing = rankSpacing
        self.edgeSpacing = edgeSpacing
        self.portSpacing = portSpacing
        self.clusterPadding = clusterPadding
    }

    /// Pele's tight flowchart (`src/diagrams/flowchart/render.ts` at 3a2f075): half the node spacing,
    /// three quarters of the rank spacing, and clusters padded 12 instead of 20. Edge and port
    /// spacing stay.
    package func compact() -> LayoutSpacing {
        LayoutSpacing(nodeSpacing * 0.5, rankSpacing * 0.75, edgeSpacing, portSpacing, Self.compactClusterPadding)
    }

    /// Pele's tight cluster padding.
    package static let compactClusterPadding: Double = 12.0

    /// The theme's spacing.
    package static func of(_ metrics: ThemeMetrics) -> LayoutSpacing {
        LayoutSpacing(metrics.nodeSpacing, metrics.rankSpacing, metrics.edgeSpacing, metrics.portSpacing, metrics.clusterPadding)
    }
}

package enum LayoutFlowchart {
    // Pele's flowchart renderer: the title's room above a cluster's contents is its height plus
    // this, and the title's centre sits this far below the cluster's top plus half its height.
    private static let titleRoom = 16.0
    private static let titleTop = 8.0

    // A cluster is at least as wide as its title plus its padding on both sides, less this.
    private static let titleWidthSlack = 12.0

    // Pele's edge label room: the measured label plus 12 across and 4 along; the patch drawn
    // behind it is the label plus 8 across.
    private static let labelRoomX = 12.0
    private static let labelRoomY = 4.0
    package static let labelPatchX: Double = 8.0

    // A self-loop's label: the node grows by this much beyond the label on each side, across the
    // flow (12) or along it (8).
    private static let loopLabelAcross = 12.0
    private static let loopLabelAlong = 8.0

    // Of a straight side, this much at each end is kept clear of edges, for the corner.
    private static let corner = 12.0

    /// Lays out `model`. `shapes`, `edgeLabels` and `titles` are per node, edge and cluster, in model
    /// order. Charges `control` at loop level; returns "stopped" when it says stop. `spacing` and
    /// `direction` (the top level's; a cluster's own stays) are the theme's and the model's unless the
    /// planner adapts them.
    package static func layout(
        _ model: FlowchartModel,
        _ shapes: [LayoutNodeInput],
        _ edgeLabels: [TextMeasurement?],
        _ titles: [TextMeasurement?],
        _ theme: Theme,
        _ control: Control,
        spacing: LayoutSpacing? = nil,
        direction topDirection: FlowDirection? = nil
    ) -> FlowLayoutOutcome {
        let m = theme.metrics
        let nc = model.clusters.count
        let nn = model.nodes.count
        let spacing = spacing ?? LayoutSpacing.of(m)
        let pad = spacing.clusterPadding

        // Layout nodes: the clusters, last closed first (Pele's order: outer before inner), then the
        // nodes. `seq` is that order; a cluster takes the smallest of its members' in the layout.
        var cnodes: [CNode] = []
        cnodes.reserveCapacity(nc + nn)
        var clusterAt = [Int](repeating: 0, count: nc)
        var index: [[UInt16]: Int] = [:] // lookup only, never iterated
        for j in stride(from: nc - 1, through: 0, by: -1) {
            let cluster = model.clusters[j]
            let title = titles[j]
            let tw = title?.width ?? 0.0
            let th = title?.height ?? 0.0
            let c = cnode(0.0, 0.0)
            c.isGroup = true
            c.dir = cluster.direction.map { dir($0) }
            c.padX = pad
            // Without a title, Pele keeps its untightened group padding above the contents.
            c.padTop = th > 0.0 ? th + titleRoom : m.clusterPadding
            c.padBottom = pad
            c.minW = tw + 2 * pad - titleWidthSlack
            c.seq = Double(cnodes.count)
            clusterAt[j] = cnodes.count
            index[Array(cluster.id.utf16)] = cnodes.count
            cnodes.append(c)
        }
        let nodeAt = cnodes.count
        for i in 0..<nn {
            let c = cnode(shapes[i].width, shapes[i].height)
            c.seq = Double(cnodes.count)
            index[Array(model.nodes[i].id.utf16)] = cnodes.count
            cnodes.append(c)
        }
        for j in 0..<nc {
            let parent = model.clusters[j].parent
            cnodes[clusterAt[j]].parent = parent.map { index[Array($0.utf16)] ?? -1 } ?? -1
        }
        for i in 0..<nn {
            let parent = model.nodes[i].parent
            cnodes[nodeAt + i].parent = parent.map { index[Array($0.utf16)] ?? -1 } ?? -1
        }
        var ends: [[Int]] = []
        ends.reserveCapacity(model.edges.count)
        for edge in model.edges { ends.append([index[Array(edge.from.utf16)] ?? -1, index[Array(edge.to.utf16)] ?? -1]) }
        inheritCrossedDirections(cnodes, ends)

        let rootDir = dir(topDirection ?? model.direction)
        // The direction a node's or cluster's contents flow in: its own, else its nearest ancestor's.
        func flowOf(_ i: Int) -> Dir {
            var d: Dir? = cnodes[i].dir
            var p = cnodes[i].parent
            var hops = 0
            while d == nil && p >= 0 && hops < 10000 {
                d = cnodes[p].dir
                p = cnodes[p].parent
                hops += 1
            }
            return d ?? rootDir
        }
        // Whether the flow around a node runs across: its first ancestor with a direction decides.
        func flowsSideways(_ i: Int) -> Bool { sideways(cnodes, i, rootDir) }
        // How much of each side edges may spread along (Pele's shape spans, for merfolk's shapes).
        for j in 0..<nc { cnodes[clusterAt[j]].span = Double.infinity }
        for i in 0..<nn {
            let s = shapes[i]
            let sideways = flowsSideways(nodeAt + i)
            if let g = s.geometry {
                cnodes[nodeAt + i].span = sideways ? g.spanAcross : g.spanDown
            } else {
                cnodes[nodeAt + i].span = span(model.nodes[i].shape, s.width, s.height, sideways)
            }
        }

        var cedges: [CEdge] = []
        cedges.reserveCapacity(model.edges.count)
        for e in model.edges.indices {
            let edge = model.edges[e]
            let src = ends[e][0]
            let dst = ends[e][1]
            if src < 0 || dst < 0 { return FlowLayoutOutcome(nil, "edge \(e): an end is not in the model") }
            let label = edgeLabels[e]
            let lw = label?.width ?? 0.0
            let lh = label?.height ?? 0.0
            if src == dst && !cnodes[src].isGroup {
                // A self-loop sits beside the node, across the flow, and the node's box grows to hold it.
                if flowsSideways(src) {
                    cnodes[src].h += 2 * (m.selfLoopSize + (lh > 0.0 ? lh + loopLabelAlong : 0.0))
                } else {
                    cnodes[src].w += 2 * (m.selfLoopSize + (lw > 0.0 ? lw + loopLabelAcross : 0.0))
                }
            }
            let ce = CEdge(
                src, dst, edge.length,
                lw > 0.0 ? lw + labelRoomX : 0.0,
                lh > 0.0 ? lh + labelRoomY : 0.0
            )
            // A mark at the start gets a place of its own on its node's side (PeleLayered.swift).
            ce.startMark = edge.startHead != .none && edge.stroke != .invisible
            cedges.append(ce)
        }

        let options = LayeredOptions(
            nodeSep: spacing.nodeSpacing,
            edgeSep: spacing.edgeSpacing,
            rankSep: spacing.rankSpacing,
            portSep: spacing.portSpacing,
            headRoom: theme.geometry.arrowLength
        )
        let outcome = PeleLayout.layout(cnodes, cedges, rootDir, options, control)
        guard let result = outcome.result else { return FlowLayoutOutcome(nil, outcome.error ?? "layout failed") }

        let margin = m.diagramPadding
        shiftLayout(cnodes, cedges, margin, margin)
        let width = (result.width + 2 * margin).rounded(.up)
        let height = (result.height + 2 * margin).rounded(.up)

        // Where edges cross the clusters' top borders, so that titles keep clear of them.
        let crossings = Crossings()
        if nc > 0 {
            for ce in cedges { markCrossings(crossings, ce.route) }
        }
        var clusters: [PositionedCluster] = []
        clusters.reserveCapacity(nc)
        for j in 0..<nc {
            let c = cnodes[clusterAt[j]]
            let tw = titles[j]?.width ?? 0.0
            let th = titles[j]?.height ?? 0.0
            let titleX = clusterTitleX(c, tw, crossings, pad)
            let titleY = c.y - c.h / 2 + titleTop + th / 2
            clusters.append(
                PositionedCluster(
                    Box(c.x - c.w / 2, c.y - c.h / 2, c.w, c.h), titleX, titleY,
                    titleCrossed(c, tw, titleX, crossings), direction(flowOf(clusterAt[j]))
                )
            )
        }
        var nodes: [PositionedNode] = []
        nodes.reserveCapacity(nn)
        for i in 0..<nn {
            let c = cnodes[nodeAt + i]
            nodes.append(PositionedNode(c.x, c.y, shapes[i].width, shapes[i].height))
        }

        var edges: [PositionedEdge] = []
        edges.reserveCapacity(model.edges.count)
        // Edges between a cluster and something inside it, whose labels merfolk places (below).
        var inner = [Bool](repeating: false, count: cedges.count)
        var loopSeen = [Int](repeating: 0, count: cnodes.count)
        for e in cedges.indices {
            let ce = cedges[e]
            let label = edgeLabels[e]
            if ce.src == ce.dst {
                let c = cnodes[ce.src]
                let w = c.isGroup ? c.w : shapes[ce.src - nodeAt].width
                let h = c.isGroup ? c.h : shapes[ce.src - nodeAt].height
                let k = loopSeen[ce.src]
                loopSeen[ce.src] = k + 1
                let sideways = flowsSideways(ce.src)
                let path = loopPath(c, w, h, k, sideways, m.selfLoopSize, 0.0, ce)
                var points: [Point] = []
                points.reserveCapacity(4)
                var a = 0
                while a < path.args.count {
                    points.append(Point(path.args[a], path.args[a + 1]))
                    a += 2
                }
                edges.append(.loop(PositionedEdge.Loop(points, labelBox(ce, label), k, sideways)))
                continue
            }
            var route = ce.route
            if route.count < 6 {
                // No route (Pele leaves none only for self-loops, but a layout must not crash on it):
                // centre to centre, as Pele draws an edge to a cluster's own member.
                let a = cnodes[ce.src]
                let b = cnodes[ce.dst]
                route = [a.x, a.y, 0.0, b.x, b.y, 0.0]
            }
            let last = route.count - 3
            // Swift: qualified, since the local `endSide` hides the function in its own initial value.
            let startSide = MerfolkCore.endSide(route, 0, cnodes[ce.src])
            let endSide = MerfolkCore.endSide(route, last, cnodes[ce.dst])
            ontoOutline(&route, 0, 3, startSide, ce.src, cnodes, nodeAt, shapes)
            ontoOutline(&route, last, last - 3, endSide, ce.dst, cnodes, nodeAt, shapes)
            if encloses(cnodes, ce.src, ce.dst) || encloses(cnodes, ce.dst, ce.src) {
                // An edge between a cluster and something inside it: Pele draws it centre to centre
                // with the label halfway, which is inside the node. merfolk puts the label halfway
                // along the part that shows.
                ce.labelX = (route[0] + route[last]) / 2
                ce.labelY = (route[1] + route[last + 1]) / 2
                inner[e] = true
            }
            var points: [Point] = []
            points.reserveCapacity(route.count / 3)
            var axes: [Int] = []
            axes.reserveCapacity(route.count / 3)
            var r = 0
            while r < route.count {
                points.append(Point(route[r], route[r + 1]))
                axes.append(route[r + 2] == 0.0 ? 0 : 1)
                r += 3
            }
            edges.append(.route(PositionedEdge.Route(points, axes, labelBox(ce, label), startSide, endSide)))
        }
        // A self-loop on a cluster reaches out of its box, which the layout did not grow for it
        // (Pele grows only nodes), and the label of a self-loop, or of an edge between a cluster and
        // its own member (placed above), can be wider or taller than the room the layout made for it:
        // the diagram grows to the right and down to hold them, and when one reaches past the left or
        // top edge, everything moves right or down to hold it, with the diagram's padding.
        var right = width
        var bottom = height
        var minX = 0.0
        var minY = 0.0
        for e in edges.indices {
            let edge = edges[e]
            if case .loop = edge {
                for p in edge.points {
                    if p.x + margin > right { right = (p.x + margin).rounded(.up) }
                    if p.y + margin > bottom { bottom = (p.y + margin).rounded(.up) }
                    if p.x < minX { minX = p.x }
                    if p.y < minY { minY = p.y }
                }
            } else if !inner[e] {
                continue
            }
            guard let label = edge.label else { continue }
            if label.x + label.width + margin > right { right = (label.x + label.width + margin).rounded(.up) }
            if label.y + label.height + margin > bottom { bottom = (label.y + label.height + margin).rounded(.up) }
            if label.x < minX { minX = label.x }
            if label.y < minY { minY = label.y }
        }
        if minX < 0.0 || minY < 0.0 {
            let dx = minX < 0.0 ? (margin - minX).rounded(.up) : 0.0
            let dy = minY < 0.0 ? (margin - minY).rounded(.up) : 0.0
            return FlowLayoutOutcome(moved(PositionedLayout(right + dx, bottom + dy, nodes, clusters, edges), dx, dy), nil)
        }
        return FlowLayoutOutcome(PositionedLayout(right, bottom, nodes, clusters, edges), nil)
    }

    /// `layout` moved right by `dx` and down by `dy`; its size is already the moved one.
    private static func moved(_ layout: PositionedLayout, _ dx: Double, _ dy: Double) -> PositionedLayout {
        func box(_ b: Box) -> Box { Box(b.x + dx, b.y + dy, b.width, b.height) }
        var nodes: [PositionedNode] = []
        nodes.reserveCapacity(layout.nodes.count)
        for n in layout.nodes { nodes.append(PositionedNode(n.centerX + dx, n.centerY + dy, n.width, n.height)) }
        var clusters: [PositionedCluster] = []
        clusters.reserveCapacity(layout.clusters.count)
        for c in layout.clusters { clusters.append(PositionedCluster(box(c.box), c.titleX + dx, c.titleY + dy, c.titleOverEdges, c.direction)) }
        var edges: [PositionedEdge] = []
        edges.reserveCapacity(layout.edges.count)
        for e in layout.edges {
            var points: [Point] = []
            points.reserveCapacity(e.points.count)
            for p in e.points { points.append(Point(p.x + dx, p.y + dy)) }
            let label = e.label.map { box($0) }
            switch e {
            case .route(let r): edges.append(.route(PositionedEdge.Route(points, r.axes, label, r.startSide, r.endSide)))
            case .loop(let l): edges.append(.loop(PositionedEdge.Loop(points, label, l.index, l.sideways)))
            }
        }
        return PositionedLayout(layout.width, layout.height, nodes, clusters, edges)
    }

    /// Whether the cluster `outer` holds `inner`, directly or further down.
    private static func encloses(_ cnodes: [CNode], _ outer: Int, _ inner: Int) -> Bool {
        if !cnodes[outer].isGroup { return false }
        var p = cnodes[inner].parent
        var hops = 0
        while p >= 0 && hops <= cnodes.count {
            if p == outer { return true }
            p = cnodes[p].parent
            hops += 1
        }
        return false
    }

    /// The patch behind an edge's label, centred where the layout put it; nil without a label.
    private static func labelBox(_ ce: CEdge, _ label: TextMeasurement?) -> Box? {
        guard let label, label.width > 0.0 else { return nil }
        let w = label.width + labelPatchX
        let h = label.height
        return Box(ce.labelX - w / 2, ce.labelY - h / 2, w, h)
    }

    /// Moves the route end at `at` from its layout box onto the drawn outline: straight in from the
    /// `side` it lies on (Pele's `insetRoute`, with merfolk's outlines), so the route keeps its
    /// direction into the node. An end on no side (an edge between a node and a cluster it is in,
    /// drawn centre to centre) is clipped along the ray from the centre towards the point at `toward`.
    /// A cluster end on a side stays where it is: the route meets the cluster's box there.
    private static func ontoOutline(
        _ route: inout [Double],
        _ at: Int,
        _ toward: Int,
        _ side: Int,
        _ i: Int,
        _ cnodes: [CNode],
        _ nodeAt: Int,
        _ shapes: [LayoutNodeInput]
    ) {
        let c = cnodes[i]
        if c.isGroup {
            if side >= 0 { return }
            let p = Outline.clip(.box, 0.0, c.x, c.y, c.w / 2, c.h / 2, route[toward], route[toward + 1])
            route[at] = p.x
            route[at + 1] = p.y
            return
        }
        let shape = shapes[i - nodeAt]
        let hw = shape.width / 2
        let hh = shape.height / 2
        let polygon = shape.geometry?.outline
        if side == 0 || side == 2 {
            let amount = Outline.inset(shape.boundary, shape.cornerRadius, hw, hh, side, route[at] - c.x, polygon) + (c.h - shape.height) / 2
            route[at + 1] += side == 0 ? amount : -amount
        } else if side >= 0 {
            let amount = Outline.inset(shape.boundary, shape.cornerRadius, hw, hh, side, route[at + 1] - c.y, polygon) + (c.w - shape.width) / 2
            route[at] += side == 3 ? amount : -amount
        } else {
            let p = Outline.clip(shape.boundary, shape.cornerRadius, c.x, c.y, hw, hh, route[toward], route[toward + 1], polygon)
            route[at] = p.x
            route[at + 1] = p.y
        }
    }

    /// How much of a side of a node edges may spread along, centred on its middle: Pele's shape
    /// spans (`svg/shapes.ts`) for the shapes merfolk has, from its drawn size. `sideways` is true
    /// when the flow runs across, so edges meet the left and right sides.
    package static func span(_ shape: NodeShape, _ w: Double, _ h: Double, _ sideways: Bool) -> Double {
        let side = sideways ? h : w
        let s: Double
        switch shape {
        case .rectangle, .round: s = side - 2 * corner
        case .stadium: s = sideways ? h * 0.6 : w - h
        case .diamond, .circle: s = side * 0.6
        // The other shapes carry their own spans (NodeGeometry).
        default: s = side - 2 * corner
        }
        return s > 0.0 ? s : 0.0
    }

    /// Whether a cluster's own `direction` is drawn as the top level's: an edge crosses the cluster
    /// (one end inside, one outside), so the layout drops its direction (Mermaid's rule,
    /// `inheritCrossedDirections`, run on the graph `layout` builds), and no cluster around it keeps
    /// one of its own. Turning the top level would then turn a direction the source wrote.
    package static func ownDirectionFollowsTop(_ model: FlowchartModel) -> Bool {
        let nc = model.clusters.count
        let nn = model.nodes.count
        // The layout's graph, without sizes: cluster j at j, node i at nc + i. Ids map as in
        // `layout`, clusters first and then nodes, so a node that shares a cluster's id wins.
        var cnodes: [CNode] = []
        cnodes.reserveCapacity(nc + nn)
        var index: [[UInt16]: Int] = [:] // lookup only, never iterated
        for j in 0..<nc {
            let c = cnode(0.0, 0.0)
            c.isGroup = true
            c.dir = model.clusters[j].direction.map { dir($0) }
            index[Array(model.clusters[j].id.utf16)] = j
            cnodes.append(c)
        }
        for i in 0..<nn {
            index[Array(model.nodes[i].id.utf16)] = nc + i
            cnodes.append(cnode(0.0, 0.0))
        }
        for j in 0..<nc {
            let parent = model.clusters[j].parent
            cnodes[j].parent = parent.map { index[Array($0.utf16)] ?? -1 } ?? -1
        }
        for i in 0..<nn {
            let parent = model.nodes[i].parent
            cnodes[nc + i].parent = parent.map { index[Array($0.utf16)] ?? -1 } ?? -1
        }
        var ends: [[Int]] = []
        ends.reserveCapacity(model.edges.count)
        for edge in model.edges { ends.append([index[Array(edge.from.utf16)] ?? -1, index[Array(edge.to.utf16)] ?? -1]) }
        inheritCrossedDirections(cnodes, ends)
        for j in 0..<nc where model.clusters[j].direction != nil {
            // Its own direction, else the nearest one kept around it; none is the top level's.
            var kept = cnodes[j].dir != nil
            var p = cnodes[j].parent
            var hops = 0
            while !kept && p >= 0 && hops < nc + nn {
                kept = cnodes[p].dir != nil
                p = cnodes[p].parent
                hops += 1
            }
            if !kept { return true }
        }
        return false
    }

    /// Whether the flow around each node and cluster of `model` runs across, as `layout` decides it
    /// with `direction` at the top level: node i at i, cluster j at the node count plus j. A
    /// cluster's own direction counts unless an edge crosses it (`inheritCrossedDirections`); then
    /// the nearest one kept around it does, else `direction`. A scene that sizes a node before layout
    /// for what goes on one of its sides (ER's self-relationships) asks this, so its box and the
    /// layout agree.
    package static func flowsSideways(_ model: FlowchartModel, _ direction: FlowDirection) -> [Bool] {
        let nc = model.clusters.count
        let nn = model.nodes.count
        // The layout's graph, without sizes, built as `layout` builds it: the clusters last first,
        // then the nodes, ids mapped in that order.
        var cnodes: [CNode] = []
        cnodes.reserveCapacity(nc + nn)
        var clusterAt = [Int](repeating: 0, count: nc)
        var index: [[UInt16]: Int] = [:] // lookup only, never iterated
        for j in stride(from: nc - 1, through: 0, by: -1) {
            let c = cnode(0.0, 0.0)
            c.isGroup = true
            c.dir = model.clusters[j].direction.map { dir($0) }
            clusterAt[j] = cnodes.count
            index[Array(model.clusters[j].id.utf16)] = cnodes.count
            cnodes.append(c)
        }
        let nodeAt = cnodes.count
        for i in 0..<nn {
            index[Array(model.nodes[i].id.utf16)] = cnodes.count
            cnodes.append(cnode(0.0, 0.0))
        }
        for j in 0..<nc {
            let parent = model.clusters[j].parent
            cnodes[clusterAt[j]].parent = parent.map { index[Array($0.utf16)] ?? -1 } ?? -1
        }
        for i in 0..<nn {
            let parent = model.nodes[i].parent
            cnodes[nodeAt + i].parent = parent.map { index[Array($0.utf16)] ?? -1 } ?? -1
        }
        var ends: [[Int]] = []
        ends.reserveCapacity(model.edges.count)
        for edge in model.edges { ends.append([index[Array(edge.from.utf16)] ?? -1, index[Array(edge.to.utf16)] ?? -1]) }
        inheritCrossedDirections(cnodes, ends)
        let rootDir = dir(direction)
        var out = [Bool](repeating: false, count: nn + nc)
        for i in 0..<nn { out[i] = sideways(cnodes, nodeAt + i, rootDir) }
        for j in 0..<nc { out[nn + j] = sideways(cnodes, clusterAt[j], rootDir) }
        return out
    }

    /// Whether the flow around layout node `i` runs across: its first ancestor with a direction decides, else `rootDir`.
    private static func sideways(_ cnodes: [CNode], _ i: Int, _ rootDir: Dir) -> Bool {
        var d: Dir? = nil
        var p = cnodes[i].parent
        var hops = 0
        while p >= 0 && d == nil && hops < 10000 {
            d = cnodes[p].dir
            p = cnodes[p].parent
            hops += 1
        }
        let flow = d ?? rootDir
        return flow == .LR || flow == .RL
    }

    private static func dir(_ d: FlowDirection) -> Dir {
        switch d {
        case .tb: .TB
        case .bt: .BT
        case .lr: .LR
        case .rl: .RL
        }
    }

    private static func direction(_ d: Dir) -> FlowDirection {
        switch d {
        case .TB: .tb
        case .BT: .bt
        case .LR: .lr
        case .RL: .rl
        }
    }
}
