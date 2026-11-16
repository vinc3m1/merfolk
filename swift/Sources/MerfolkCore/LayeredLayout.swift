// The milestone 1 layout: a small layered (Sugiyama-style) layout for flowcharts without subgraphs.
// Internal; replaced by the Pele port in milestone 2. Port changes line by line to LayeredLayout.kt.
//
// Steps:
//  1. Break cycles: a depth-first search from each node in declaration order, following out-edges in
//     declaration order, reverses every edge that points back to a node on the search stack.
//  2. Rank: longest path, with each edge spanning at least 2 × its minLength internal ranks (dagre's
//     trick: real nodes sit on even ranks, the odd ranks between hold edge bend points and labels, and
//     the gap between internal ranks is half the rank spacing). Then sources move down as far as
//     their out-edges allow.
//  3. Split every edge into one segment per rank with bend points ("dummies"); a labelled edge's
//     label sits on the bend point in its middle rank.
//  4. Order each rank: depth-first initial order, then down-and-up barycentre sweeps, keeping the
//     order with the fewest crossings.
//  5. Coordinates: pack each rank, then alternately pull every node towards the mean of its
//     neighbours in the rank above (or below), solving the spacing constraints exactly with
//     pool-adjacent-violators. Ranks are stacked by their thickest member.
//  6. Rotate for the direction, route edges through their bend points (straight across each rank,
//     diagonal only between ranks), clip the ends to the node outlines, translate everything by the
//     padding.
//
// Rules for portability (native architecture doc, section 6.3): Double everywhere; + - * / and sqrt
// only; no hash-ordered iteration; every sort has a total order.
//
// Swift notes: every index here is a node, edge or layer-node index built from a graph that
// `LayoutValidation` accepted, so plain subscripts cannot go out of range. Ranges that may be empty or
// start above zero use `stride`, because `a..<b` traps when `a > b` where Kotlin's `a until b` is empty.

struct LayeredLayout: LayoutEngine {
    /// Steps 1 and 2: which edges are reversed, each edge's tail and head after that, and the ranks.
    private struct Ranking {
        let reversed: [Bool]
        let tail: [Int]
        let head: [Int]
        let rank: [Int]
        let maxRank: Int
    }

    /// How many nodes plus bend points the layer graph of `nodeCount` nodes and `edges` has, or -1 when
    /// an edge's ends or length are out of range (validation reports those). It depends only on the
    /// edges' ends and lengths, not on any size, so the planner checks `LayoutOptions.maxLayerNodes`
    /// with it before measuring.
    static func layerNodeCount(_ nodeCount: Int, _ edges: [LayoutEdgeInput]) -> Int {
        for edge in edges {
            if edge.from < 0 || edge.from >= nodeCount || edge.to < 0 || edge.to >= nodeCount { return -1 }
            if edge.minLength < 1 || edge.minLength > 10 { return -1 }
        }
        guard let ranking = rankNodes(nodeCount, edges) else { return -1 }
        return layerNodeCount(nodeCount, ranking)
    }

    private static func layerNodeCount(_ n: Int, _ ranking: Ranking) -> Int {
        var count = n
        for e in 0..<ranking.tail.count {
            if ranking.tail[e] == ranking.head[e] { continue }
            count += ranking.rank[ranking.head[e]] - ranking.rank[ranking.tail[e]] - 1
        }
        return count
    }

    /// Steps 1 and 2 for `n` nodes and `edges`; nil if a cycle survived cycle breaking (a bug).
    private static func rankNodes(_ n: Int, _ edges: [LayoutEdgeInput]) -> Ranking? {
        let m = edges.count
        // 1. Break cycles.
        var outEdges = [[Int]](repeating: [], count: n)
        for e in 0..<m {
            let edge = edges[e]
            if edge.from != edge.to { outEdges[edge.from].append(e) }
        }
        var reversed = [Bool](repeating: false, count: m)
        var state = [Int](repeating: 0, count: n) // 0 unvisited, 1 on the stack, 2 done
        var stackNode = [Int](repeating: 0, count: n)
        var stackNext = [Int](repeating: 0, count: n)
        for root in 0..<n {
            if state[root] != 0 { continue }
            stackNode[0] = root
            stackNext[0] = 0
            state[root] = 1
            var top = 1
            while top > 0 {
                let v = stackNode[top - 1]
                let next = stackNext[top - 1]
                if next < outEdges[v].count {
                    stackNext[top - 1] = next + 1
                    let e = outEdges[v][next]
                    let w = edges[e].to
                    if state[w] == 1 {
                        reversed[e] = true
                    } else if state[w] == 0 {
                        state[w] = 1
                        stackNode[top] = w
                        stackNext[top] = 0
                        top += 1
                    }
                } else {
                    state[v] = 2
                    top -= 1
                }
            }
        }
        var tail = [Int](repeating: 0, count: m)
        var head = [Int](repeating: 0, count: m)
        for e in 0..<m {
            let edge = edges[e]
            tail[e] = reversed[e] ? edge.to : edge.from
            head[e] = reversed[e] ? edge.from : edge.to
        }

        // 2. Rank: longest path over a topological order (Kahn, ready nodes in first-ready order).
        var forward = [[Int]](repeating: [], count: n)
        var inDegree = [Int](repeating: 0, count: n)
        for e in 0..<m {
            if tail[e] == head[e] { continue }
            forward[tail[e]].append(e)
            inDegree[head[e]] += 1
        }
        var remaining = inDegree
        var topo = [Int](repeating: 0, count: n)
        var topoCount = 0
        for i in 0..<n {
            if remaining[i] == 0 {
                topo[topoCount] = i
                topoCount += 1
            }
        }
        var cursor = 0
        while cursor < topoCount {
            let v = topo[cursor]
            cursor += 1
            for e in forward[v] {
                let w = head[e]
                remaining[w] -= 1
                if remaining[w] == 0 {
                    topo[topoCount] = w
                    topoCount += 1
                }
            }
        }
        if topoCount != n { return nil }
        var rank = [Int](repeating: 0, count: n)
        for k in 0..<n {
            let v = topo[k]
            for e in forward[v] {
                let w = head[e]
                let r = rank[v] + 2 * edges[e].minLength
                if r > rank[w] { rank[w] = r }
            }
        }
        // Sources move down to just above their nearest successor.
        for k in stride(from: n - 1, through: 0, by: -1) {
            let v = topo[k]
            if inDegree[v] != 0 || forward[v].isEmpty { continue }
            var best = Int.max
            for e in forward[v] {
                let r = rank[head[e]] - 2 * edges[e].minLength
                if r < best { best = r }
            }
            rank[v] = best
        }
        var minRank = Int.max
        var maxRank = 0
        for i in 0..<n where rank[i] < minRank { minRank = rank[i] }
        if n == 0 { minRank = 0 }
        for i in 0..<n {
            rank[i] -= minRank
            if rank[i] > maxRank { maxRank = rank[i] }
        }
        return Ranking(reversed: reversed, tail: tail, head: head, rank: rank, maxRank: maxRank)
    }

    func layout(_ graph: LayoutGraph, _ options: LayoutOptions, _ control: Control) -> LayoutOutcome {
        let n = graph.nodes.count
        let m = graph.edges.count
        // Work units (Control.swift): cycle breaking and ranking are linear in the graph.
        if !control.charge(n + m) { return Self.stopped() }
        let horizontal = graph.direction == .lr || graph.direction == .rl

        // Sizes in layout space: "order" runs along a rank (x in TB), "rank" across ranks (y in TB).
        var nodeOrderSize = [Double](repeating: 0.0, count: n)
        var nodeRankSize = [Double](repeating: 0.0, count: n)
        for i in 0..<n {
            let node = graph.nodes[i]
            nodeOrderSize[i] = horizontal ? node.height : node.width
            nodeRankSize[i] = horizontal ? node.width : node.height
        }
        var labelOrderSize = [Double](repeating: 0.0, count: m)
        var labelRankSize = [Double](repeating: 0.0, count: m)
        for e in 0..<m {
            let edge = graph.edges[e]
            if edge.hasLabel {
                labelOrderSize[e] = horizontal ? edge.labelHeight : edge.labelWidth
                labelRankSize[e] = horizontal ? edge.labelWidth : edge.labelHeight
            }
        }

        // 1 and 2. Break cycles and rank.
        guard let ranking = Self.rankNodes(n, graph.edges) else {
            return LayoutOutcome(nil, "internal: a cycle survived cycle breaking")
        }
        let reversed = ranking.reversed
        let tail = ranking.tail
        let head = ranking.head
        let rank = ranking.rank
        let maxRank = ranking.maxRank

        // Self-loops: drawn on the far side of their node (right in TB), nested outwards in
        // declaration order. A label is centred on its loop's far side and clears the node and the
        // loop inside it; the node reserves the room in its rank.
        var loopReach = [Double](repeating: 0.0, count: m)
        var extraAfter = [Double](repeating: 0.0, count: n)
        var rankSizeWithLoops = nodeRankSize
        for e in 0..<m {
            let edge = graph.edges[e]
            if edge.from != edge.to { continue }
            let v = edge.from
            loopReach[e] = extraAfter[v] + options.selfLoopSize + labelOrderSize[e] / 2.0
            extraAfter[v] = loopReach[e] + labelOrderSize[e] / 2.0
            if labelRankSize[e] > rankSizeWithLoops[v] { rankSizeWithLoops[v] = labelRankSize[e] }
        }

        // 3. The layer graph: real nodes first (ids 0 until n), then bend points edge by edge.
        let layerNodeCount = Self.layerNodeCount(n, ranking)
        if layerNodeCount > options.maxLayerNodes {
            return LayoutOutcome(
                nil, "too many nodes and bend points to lay out (\(layerNodeCount))",
                tooLarge: TooLarge(layerNodeCount, options.maxLayerNodes)
            )
        }
        let total = layerNodeCount
        if !control.charge(layerNodeCount) { return Self.stopped() }
        var lnRank = [Int](repeating: 0, count: total)
        var lnOrderSize = [Double](repeating: 0.0, count: total)
        var lnRankSize = [Double](repeating: 0.0, count: total)
        var lnDummy = [Bool](repeating: false, count: total)
        var lnExtraAfter = [Double](repeating: 0.0, count: total)
        var up = [[Int]](repeating: [], count: total)
        var down = [[Int]](repeating: [], count: total)
        for i in 0..<n {
            lnRank[i] = rank[i]
            lnOrderSize[i] = nodeOrderSize[i]
            lnRankSize[i] = rankSizeWithLoops[i]
            lnExtraAfter[i] = extraAfter[i]
        }
        var chainStart = [Int](repeating: 0, count: m) // first bend point id of each edge; chains run tail to head
        var chainLength = [Int](repeating: 0, count: m)
        var labelNode = [Int](repeating: 0, count: m)
        var nextId = n
        for e in 0..<m {
            labelNode[e] = -1
            if tail[e] == head[e] { continue }
            let span = rank[head[e]] - rank[tail[e]]
            chainStart[e] = nextId
            chainLength[e] = span - 1
            var previous = tail[e]
            for k in stride(from: 1, to: span, by: 1) {
                let id = nextId
                nextId += 1
                lnRank[id] = rank[tail[e]] + k
                lnDummy[id] = true
                if graph.edges[e].hasLabel && k == span / 2 {
                    lnOrderSize[id] = labelOrderSize[e]
                    lnRankSize[id] = labelRankSize[e]
                    labelNode[e] = id
                }
                down[previous].append(id)
                up[id].append(previous)
                previous = id
            }
            down[previous].append(head[e])
            up[head[e]].append(previous)
        }

        // 4. Order. Initial order: depth-first along down-segments, starting from every layer node
        // sorted by (rank, id).
        let layerCount = maxRank + 1
        var layers = [[Int]](repeating: [], count: layerCount)
        var starts: [Int] = []
        starts.reserveCapacity(total)
        for id in 0..<total { starts.append(id) }
        let sortedStarts = starts.sorted { a, b in
            lnRank[a] != lnRank[b] ? lnRank[a] < lnRank[b] : a < b
        }
        var visited = [Bool](repeating: false, count: total)
        var dfs: [Int] = []
        for start in sortedStarts {
            if visited[start] { continue }
            dfs.append(start)
            while !dfs.isEmpty {
                let v = dfs.removeLast()
                if visited[v] { continue }
                visited[v] = true
                layers[lnRank[v]].append(v)
                let children = down[v]
                for k in stride(from: children.count - 1, through: 0, by: -1) {
                    if !visited[children[k]] { dfs.append(children[k]) }
                }
            }
        }
        var pos = [Int](repeating: 0, count: total)
        Self.updatePositions(layers, &pos)
        var best = Self.copyLayers(layers)
        var bestCrossings = Self.crossings(layers, down, pos, control)
        if bestCrossings < 0 { return Self.stopped() }
        var bary = [Double](repeating: 0.0, count: total)
        for _ in 0..<max(options.orderingIterations, 0) {
            if bestCrossings == 0 { break }
            if !control.charge(total) { return Self.stopped() }
            for r in stride(from: 1, to: layerCount, by: 1) { Self.sortLayer(&layers, r, up, &pos, &bary) }
            for r in stride(from: layerCount - 2, through: 0, by: -1) { Self.sortLayer(&layers, r, down, &pos, &bary) }
            let c = Self.crossings(layers, down, pos, control)
            if c < 0 { return Self.stopped() }
            if c < bestCrossings {
                bestCrossings = c
                best = Self.copyLayers(layers)
            }
        }
        for r in 0..<layerCount {
            layers[r].removeAll()
            layers[r].append(contentsOf: best[r])
        }
        Self.updatePositions(layers, &pos)

        // 5. Coordinates along each rank.
        var x = [Double](repeating: 0.0, count: total)
        for r in 0..<layerCount {
            let layer = layers[r]
            for k in 0..<layer.count {
                let v = layer[k]
                x[v] = k == 0
                    ? lnOrderSize[v] / 2.0
                    : x[layer[k - 1]] + Self.gap(layer[k - 1], v, lnOrderSize, lnExtraAfter, lnDummy, options)
            }
        }
        for _ in 0..<max(options.coordinateIterations, 0) {
            if !control.charge(total) { return Self.stopped() }
            for r in stride(from: 1, to: layerCount, by: 1) {
                Self.placeLayer(layers[r], up, &x, lnOrderSize, lnExtraAfter, lnDummy, options)
            }
            for r in stride(from: layerCount - 2, through: 0, by: -1) {
                Self.placeLayer(layers[r], down, &x, lnOrderSize, lnExtraAfter, lnDummy, options)
            }
        }
        // Across ranks: each rank is as thick as its thickest member; internal ranks are half the
        // rank spacing apart.
        var rankCenter = [Double](repeating: 0.0, count: layerCount)
        var thickness = [Double](repeating: 0.0, count: layerCount)
        for r in 0..<layerCount {
            for v in layers[r] where lnRankSize[v] > thickness[r] { thickness[r] = lnRankSize[v] }
        }
        let halfRankGap = options.rankSpacing / 2.0
        for r in 0..<layerCount {
            rankCenter[r] = r == 0
                ? thickness[0] / 2.0
                : rankCenter[r - 1] + thickness[r - 1] / 2.0 + halfRankGap + thickness[r] / 2.0
        }
        let extent = n == 0 ? 0.0 : rankCenter[layerCount - 1] + thickness[layerCount - 1] / 2.0
        let flip = Flip(direction: graph.direction, extent: extent)

        // 6. Routes, in final coordinates before padding.
        if !control.charge(n + m) { return Self.stopped() }
        var centers: [Point] = []
        centers.reserveCapacity(n)
        for i in 0..<n { centers.append(flip.point(x[i], rankCenter[rank[i]])) }
        var routes: [[Point]] = []
        routes.reserveCapacity(m)
        var labels: [Box?] = []
        labels.reserveCapacity(m)
        for e in 0..<m {
            let edge = graph.edges[e]
            if edge.from == edge.to {
                routes.append(
                    Self.selfLoop(edge.from, loopReach[e], x[edge.from], rankCenter[rank[edge.from]], graph, nodeOrderSize, nodeRankSize, flip)
                )
                if edge.hasLabel {
                    let reachX = x[edge.from] + nodeOrderSize[edge.from] / 2.0 + loopReach[e]
                    let c = flip.point(reachX, rankCenter[rank[edge.from]])
                    labels.append(Box(c.x - edge.labelWidth / 2.0, c.y - edge.labelHeight / 2.0, edge.labelWidth, edge.labelHeight))
                } else {
                    labels.append(nil)
                }
                continue
            }
            // Built in layout space from tail to head, then flipped. A bend point crosses its whole
            // rank straight, entering and leaving at the rank's edges, so a route meets nothing in a
            // rank but its own column and runs diagonally only in the empty gaps between ranks.
            let t = tail[e]
            let h = head[e]
            var path: [Point] = []
            path.append(Point(x[t], rankCenter[rank[t]]))
            for k in 0..<chainLength[e] {
                let id = chainStart[e] + k
                let r = lnRank[id]
                let half = thickness[r] / 2.0
                if half > 0.0 {
                    path.append(Point(x[id], rankCenter[r] - half))
                    path.append(Point(x[id], rankCenter[r] + half))
                } else {
                    path.append(Point(x[id], rankCenter[r]))
                }
            }
            path.append(Point(x[h], rankCenter[rank[h]]))
            // An end segment that would pass a neighbour in its node's rank first runs to the edge of
            // the node's column.
            let tailCorner = Self.columnCorner(
                path[0], path[1], thickness[rank[t]] / 2.0, nodeOrderSize[t] / 2.0, t, layers[rank[t]], x, lnOrderSize
            )
            if let tailCorner { path.insert(tailCorner, at: 1) }
            let headCorner = Self.columnCorner(
                path[path.count - 1], path[path.count - 2], thickness[rank[h]] / 2.0, nodeOrderSize[h] / 2.0, h, layers[rank[h]], x,
                lnOrderSize
            )
            if let headCorner { path.insert(headCorner, at: path.count - 1) }
            let tailNode = graph.nodes[t]
            let headNode = graph.nodes[h]
            path[0] = Outline.clip(
                tailNode.boundary, tailNode.cornerRadius, path[0].x, path[0].y, nodeOrderSize[t] / 2.0, nodeRankSize[t] / 2.0, path[1].x,
                path[1].y
            )
            let last = path.count - 1
            path[last] = Outline.clip(
                headNode.boundary, headNode.cornerRadius, path[last].x, path[last].y, nodeOrderSize[h] / 2.0, nodeRankSize[h] / 2.0,
                path[last - 1].x, path[last - 1].y
            )
            var raw: [Point] = []
            raw.reserveCapacity(path.count)
            for p in path { raw.append(flip.point(p.x, p.y)) }
            if reversed[e] { raw.reverse() }
            routes.append(Self.simplify(raw))
            let ln = labelNode[e]
            if ln >= 0 {
                let c = flip.point(x[ln], rankCenter[lnRank[ln]])
                labels.append(Box(c.x - edge.labelWidth / 2.0, c.y - edge.labelHeight / 2.0, edge.labelWidth, edge.labelHeight))
            } else {
                labels.append(nil)
            }
        }

        // Translate so the drawing starts at the padding.
        var minX = Double.infinity
        var minY = Double.infinity
        var maxX = -Double.infinity
        var maxY = -Double.infinity
        func include(_ px: Double, _ py: Double) {
            if px < minX { minX = px }
            if py < minY { minY = py }
            if px > maxX { maxX = px }
            if py > maxY { maxY = py }
        }
        for i in 0..<n {
            let node = graph.nodes[i]
            include(centers[i].x - node.width / 2.0, centers[i].y - node.height / 2.0)
            include(centers[i].x + node.width / 2.0, centers[i].y + node.height / 2.0)
        }
        for e in 0..<m {
            for p in routes[e] { include(p.x, p.y) }
            if let label = labels[e] {
                include(label.x, label.y)
                include(label.x + label.width, label.y + label.height)
            }
        }
        if minX > maxX {
            minX = 0.0
            minY = 0.0
            maxX = 0.0
            maxY = 0.0
        }
        let dx = options.padding - minX
        let dy = options.padding - minY

        var orderInRank = [Int](repeating: 0, count: n)
        for r in 0..<layerCount {
            var k = 0
            for v in layers[r] where v < n {
                orderInRank[v] = k
                k += 1
            }
        }
        var nodes: [PositionedNode] = []
        nodes.reserveCapacity(n)
        for i in 0..<n {
            let node = graph.nodes[i]
            nodes.append(PositionedNode(centers[i].x + dx, centers[i].y + dy, node.width, node.height, rank[i] / 2, orderInRank[i]))
        }
        var edges: [PositionedEdge] = []
        edges.reserveCapacity(m)
        for e in 0..<m {
            var moved: [Point] = []
            moved.reserveCapacity(routes[e].count)
            for p in routes[e] { moved.append(Point(p.x + dx, p.y + dy)) }
            let label = labels[e]
            let movedLabel = label.map { Box($0.x + dx, $0.y + dy, $0.width, $0.height) }
            edges.append(PositionedEdge(moved, movedLabel, reversed[e]))
        }
        let width = maxX - minX + 2.0 * options.padding
        let height = maxY - minY + 2.0 * options.padding
        return LayoutOutcome(PositionedLayout(width, height, nodes, edges), nil)
    }

    /// Maps layout space (order axis, rank axis) to the direction's x and y.
    private struct Flip {
        let direction: FlowDirection
        let extent: Double

        func point(_ order: Double, _ rank: Double) -> Point {
            switch direction {
            case .tb: Point(order, rank)
            case .bt: Point(order, extent - rank)
            case .lr: Point(rank, order)
            case .rl: Point(extent - rank, order)
            }
        }
    }

    /// Centre distance between neighbours `a` (first) and `b` in a rank.
    private static func gap(
        _ a: Int, _ b: Int, _ orderSize: [Double], _ extraAfter: [Double], _ dummy: [Bool], _ options: LayoutOptions
    ) -> Double {
        let halfA = dummy[a] ? options.edgeSpacing / 2.0 : options.nodeSpacing / 2.0
        let halfB = dummy[b] ? options.edgeSpacing / 2.0 : options.nodeSpacing / 2.0
        return orderSize[a] / 2.0 + extraAfter[a] + halfA + halfB + orderSize[b] / 2.0
    }

    private static func updatePositions(_ layers: [[Int]], _ pos: inout [Int]) {
        for layer in layers {
            for k in 0..<layer.count { pos[layer[k]] = k }
        }
    }

    /// A copy of the order (Swift arrays are values; kept for line-by-line parity with Kotlin).
    private static func copyLayers(_ layers: [[Int]]) -> [[Int]] {
        var copy: [[Int]] = []
        copy.reserveCapacity(layers.count)
        for layer in layers { copy.append(layer) }
        return copy
    }

    /// Sorts rank `r` by the mean position of each node's neighbours in `adjacent`; ties keep the current order.
    private static func sortLayer(_ layers: inout [[Int]], _ r: Int, _ adjacent: [[Int]], _ pos: inout [Int], _ bary: inout [Double]) {
        let layer = layers[r]
        for v in layer {
            let neighbours = adjacent[v]
            if neighbours.isEmpty {
                bary[v] = Double(pos[v])
            } else {
                var sum = 0.0
                for w in neighbours { sum += Double(pos[w]) }
                bary[v] = sum / Double(neighbours.count)
            }
        }
        let sorted = layer.sorted { a, b in
            if bary[a] < bary[b] {
                return true
            } else if bary[a] > bary[b] {
                return false
            } else {
                return pos[a] < pos[b]
            }
        }
        layers[r].removeAll()
        layers[r].append(contentsOf: sorted)
        for k in 0..<sorted.count { pos[sorted[k]] = k }
    }

    private static func stopped() -> LayoutOutcome { LayoutOutcome(nil, "stopped") }

    /// Segment crossings between all neighbouring ranks, or -1 when `control` says stop. Each rank
    /// pair costs the square of its segment count.
    private static func crossings(_ layers: [[Int]], _ down: [[Int]], _ pos: [Int], _ control: Control) -> Int {
        var count = 0
        var ends: [Int] = []
        var starts: [Int] = []
        for r in stride(from: 0, to: layers.count - 1, by: 1) {
            starts.removeAll(keepingCapacity: true)
            ends.removeAll(keepingCapacity: true)
            for v in layers[r] {
                for w in down[v] {
                    starts.append(pos[v])
                    ends.append(pos[w])
                }
            }
            if !control.charge(ends.count * ends.count) { return -1 }
            for i in 0..<ends.count {
                for j in stride(from: i + 1, to: ends.count, by: 1) {
                    if starts[i] < starts[j] && ends[i] > ends[j] { count += 1 }
                }
            }
        }
        return count
    }

    /// Moves the nodes of one rank as close as the spacing allows to the mean x of their neighbours
    /// in `adjacent` (nodes without neighbours stay put): least squares under the minimum gaps, solved
    /// exactly by pool-adjacent-violators.
    private static func placeLayer(
        _ layer: [Int],
        _ adjacent: [[Int]],
        _ x: inout [Double],
        _ orderSize: [Double],
        _ extraAfter: [Double],
        _ dummy: [Bool],
        _ options: LayoutOptions
    ) {
        let k = layer.count
        if k == 0 { return }
        var offset = [Double](repeating: 0.0, count: k)
        for i in stride(from: 1, to: k, by: 1) {
            offset[i] = offset[i - 1] + gap(layer[i - 1], layer[i], orderSize, extraAfter, dummy, options)
        }
        var blockSum = [Double](repeating: 0.0, count: k)
        var blockCount = [Int](repeating: 0, count: k)
        var blockEnd = [Int](repeating: 0, count: k)
        var top = 0
        for i in 0..<k {
            let v = layer[i]
            let neighbours = adjacent[v]
            var desired = x[v]
            if !neighbours.isEmpty {
                var sum = 0.0
                for w in neighbours { sum += x[w] }
                desired = sum / Double(neighbours.count)
            }
            blockSum[top] = desired - offset[i]
            blockCount[top] = 1
            blockEnd[top] = i
            top += 1
            while top >= 2 && blockSum[top - 2] / Double(blockCount[top - 2]) > blockSum[top - 1] / Double(blockCount[top - 1]) {
                blockSum[top - 2] = blockSum[top - 2] + blockSum[top - 1]
                blockCount[top - 2] = blockCount[top - 2] + blockCount[top - 1]
                blockEnd[top - 2] = blockEnd[top - 1]
                top -= 1
            }
        }
        var start = 0
        for b in 0..<top {
            let mean = blockSum[b] / Double(blockCount[b])
            for i in stride(from: start, through: blockEnd[b], by: 1) { x[layer[i]] = mean + offset[i] }
            start = blockEnd[b] + 1
        }
    }

    /// A loop from the far side of node `v` back to it, `reach` beyond its edge.
    private static func selfLoop(
        _ v: Int,
        _ reach: Double,
        _ orderCenter: Double,
        _ rankCenter: Double,
        _ graph: LayoutGraph,
        _ orderSize: [Double],
        _ rankSize: [Double],
        _ flip: Flip
    ) -> [Point] {
        let node = graph.nodes[v]
        let halfOrder = orderSize[v] / 2.0
        let halfRank = rankSize[v] / 2.0
        let start = Outline.clip(
            node.boundary, node.cornerRadius, orderCenter, rankCenter, halfOrder, halfRank, orderCenter + halfOrder, rankCenter - halfRank / 2.0
        )
        let end = Outline.clip(
            node.boundary, node.cornerRadius, orderCenter, rankCenter, halfOrder, halfRank, orderCenter + halfOrder, rankCenter + halfRank / 2.0
        )
        let far = orderCenter + halfOrder + reach
        var points: [Point] = []
        points.reserveCapacity(4)
        points.append(flip.point(start.x, start.y))
        points.append(flip.point(far, start.y))
        points.append(flip.point(far, end.y))
        points.append(flip.point(end.x, end.y))
        return points
    }

    /// Where the segment from a node's centre `center` to `toward` (in the next gap) leaves the node's
    /// rank, which is `halfThickness` either side of the centre. When that is outside the node's own
    /// column (`halfOrder` either side) and a sized member of the rank (`layer`) lies between, returns
    /// the nearest point on the column's edge as an extra corner, so the segment cannot cross it.
    /// Otherwise nil: the straight segment is clear.
    private static func columnCorner(
        _ center: Point,
        _ toward: Point,
        _ halfThickness: Double,
        _ halfOrder: Double,
        _ self_: Int,
        _ layer: [Int],
        _ x: [Double],
        _ orderSize: [Double]
    ) -> Point? {
        let dy = toward.y - center.y
        if dy == 0.0 { return nil }
        let edgeY = dy > 0.0 ? center.y + halfThickness : center.y - halfThickness
        let crossX = center.x + (toward.x - center.x) * ((edgeY - center.y) / dy)
        let left = center.x - halfOrder
        let right = center.x + halfOrder
        if crossX >= left && crossX <= right { return nil }
        let columnEdge = crossX < left ? left : right
        let lo = crossX < columnEdge ? crossX : columnEdge
        let hi = crossX < columnEdge ? columnEdge : crossX
        for w in layer {
            if w == self_ || orderSize[w] <= 0.0 { continue }
            if x[w] + orderSize[w] / 2.0 > lo && x[w] - orderSize[w] / 2.0 < hi { return Point(columnEdge, edgeY) }
        }
        return nil
    }

    /// Drops interior points that lie exactly on the straight line between their neighbours.
    private static func simplify(_ points: [Point]) -> [Point] {
        var out: [Point] = []
        out.reserveCapacity(points.count)
        out.append(points[0])
        for i in stride(from: 1, to: points.count - 1, by: 1) {
            let a = out[out.count - 1]
            let p = points[i]
            let b = points[i + 1]
            let cross = (p.x - a.x) * (b.y - a.y) - (p.y - a.y) * (b.x - a.x)
            let dot = (p.x - a.x) * (b.x - p.x) + (p.y - a.y) * (b.y - p.y)
            if cross == 0.0 && dot >= 0.0 { continue }
            out.append(p)
        }
        out.append(points[points.count - 1])
        return out
    }
}
