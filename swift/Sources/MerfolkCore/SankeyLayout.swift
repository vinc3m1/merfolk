// The Sankey layout: d3-sankey 0.12.3's `sankey()` (src/sankey.js and src/align.js, BSD-3-Clause,
// Copyright 2015, Mike Bostock; see THIRD_PARTY_NOTICES.md), as Mermaid 12.2.0's sankey renderer runs
// it: node ids, `nodeWidth`, `nodePadding`, the alignment, the extent [[0, 0], [width, height]], six
// iterations, no node or link sort of its own. Internal. Port changes line by line to
// SankeyLayout.kt. Arithmetic only (tools/check-float-ops.sh), in d3's order of operations, so both
// cores and V8 compute the same doubles:
//
// - 0.99 raised to the power i for the six iterations (d3's alpha) is written out as the doubles V8 gives (1, 0.99, 0.9801,
//   0.970299, 0.96059601, 0.9509900498999999);
// - d3's `min`, `max` and `sum` skip what is not a number, JavaScript's max and min of two numbers give NaN for NaN;
// - every sort is stable and its comparator a consistent order (d3's `a.y0 - b.y0`, then the index
//   where `||` reaches it), so a stable merge sort gives V8's order. Before a column is placed its
//   nodes' `y0` is undefined in d3, so a comparison with it is NaN and falls to the index: here NaN.
//
// merfolk's changes, where d3's arithmetic gives no number and Mermaid draws nothing: a value that is
// not finite is laid out as 0; with one column the column step is 0 (d3 divides by zero); a scale
// (`ky`) that is not finite (every value 0) is 0. Circular links (d3 throws `circular link`) never get
// here: the scene leaves out each link that would close a loop first.
//
// Work: d3 sorts the link lists of a node's neighbours after every move, so the relaxation's cost
// grows with the squares of the degrees, not with the links. Each sort charges `control` the length
// of the list it sorts, plus one, after each node's reordering and each column's; when the charge
// fails, the layout stops where it is and `run` says so.

final class SankeyLayout {
    /// The number of nodes.
    private let n: Int
    /// Each link's source and target node and value, in link order.
    let linkSource: [Int]
    let linkTarget: [Int]
    private let value: [Double]
    private let alignment: SankeyAlignment
    /// d3's `nodeWidth` (dx), `nodePadding` (dy) and extent.
    private let dx: Double
    private let dy: Double
    private let x0: Double
    private let y0: Double
    private let x1: Double
    private let y1: Double
    private let m: Int

    /// Each node's `sourceLinks` and `targetLinks` (link indices), sorted in place as d3 sorts them.
    private(set) var sourceLinks: [[Int]]
    private(set) var targetLinks: [[Int]]

    private(set) var nodeValue: [Double]
    private(set) var depth: [Int]
    private(set) var height: [Int]
    private(set) var layer: [Int]
    private(set) var nx0: [Double]
    private(set) var nx1: [Double]

    /// Undefined (NaN) until a column is placed, as in d3.
    private(set) var ny0: [Double]
    private(set) var ny1: [Double]
    private(set) var linkWidth: [Double]
    private(set) var linkY0: [Double]
    private(set) var linkY1: [Double]

    /// The columns, by layer: node indices in d3's order after the last sort.
    private(set) var columns: [[Int]] = []

    private var py: Double

    /// Charged as the relaxation sorts; nil charges nothing.
    private let control: Control?

    /// Units sorted since the last charge, and whether a charge has failed.
    private var pending = 0
    private var stopped = false

    static let iterations = 6

    /// 0.99 raised to the power i, for i from 0 to 5, as V8 computes it.
    private static let alpha: [Double] = [1.0, 0.99, 0.9801, 0.970299, 0.96059601, 0.9509900498999999]

    init(
        _ n: Int, _ linkSource: [Int], _ linkTarget: [Int], _ linkValue: [Double], _ alignment: SankeyAlignment, _ dx: Double, _ dy: Double,
        _ x0: Double, _ y0: Double, _ x1: Double, _ y1: Double, _ control: Control? = nil
    ) {
        self.n = n
        self.control = control
        self.linkSource = linkSource
        self.linkTarget = linkTarget
        self.alignment = alignment
        self.dx = dx
        self.dy = dy
        self.x0 = x0
        self.y0 = y0
        self.x1 = x1
        self.y1 = y1
        m = linkSource.count
        value = (0..<linkSource.count).map { k in
            let v = k < linkValue.count ? linkValue[k] : 0.0
            return v.isNaN || v.isInfinite ? 0.0 : v
        }
        py = dy
        nodeValue = [Double](repeating: 0.0, count: n)
        depth = [Int](repeating: 0, count: n)
        height = [Int](repeating: 0, count: n)
        layer = [Int](repeating: 0, count: n)
        nx0 = [Double](repeating: 0.0, count: n)
        nx1 = [Double](repeating: 0.0, count: n)
        ny0 = [Double](repeating: Double.nan, count: n)
        ny1 = [Double](repeating: Double.nan, count: n)
        linkWidth = [Double](repeating: 0.0, count: linkSource.count)
        linkY0 = [Double](repeating: 0.0, count: linkSource.count)
        linkY1 = [Double](repeating: 0.0, count: linkSource.count)
        // computeNodeLinks.
        var out = [[Int]](repeating: [], count: n)
        var into = [[Int]](repeating: [], count: n)
        for k in 0..<linkSource.count {
            let s = linkSource[k]
            let t = k < linkTarget.count ? linkTarget[k] : -1
            if s >= 0 && s < n { out[s].append(k) }
            if t >= 0 && t < n { into[t].append(k) }
        }
        sourceLinks = out
        targetLinks = into
    }

    /// Runs d3's `sankey()`: values, depths, heights, columns, breadths, link breadths. False when
    /// `control` said stop, leaving the layout unfinished.
    @discardableResult
    func run() -> Bool {
        computeNodeValues()
        computeNodeDepths()
        computeNodeHeights()
        computeNodeBreadths()
        if stopped { return false }
        computeLinkBreadths()
        return true
    }

    /// Charges the units sorted since the last charge; false once a charge has failed.
    private func charge() -> Bool {
        if stopped { return false }
        guard let c = control else { return true }
        let units = pending
        pending = 0
        if !c.charge(units) { stopped = true }
        return !stopped
    }

    private func source(_ k: Int) -> Int { linkSource[k] }

    private func target(_ k: Int) -> Int { linkTarget[k] }

    private func computeNodeValues() {
        for i in 0..<n {
            nodeValue[i] = SankeyLayout.jsMax(sum(sourceLinks[i]), sum(targetLinks[i]))
        }
    }

    /// d3's `sum` of link values: what is 0 or not a number is skipped.
    private func sum(_ links: [Int]) -> Double {
        var s = 0.0
        for k in links {
            let v = value[k]
            if v != 0.0 && !v.isNaN { s += v }
        }
        return s
    }

    /// d3's breadth-first rounds give each node the length of the longest run of links that ends at it
    /// (its depth) or starts at it (its height). The links form no loop here, so a topological order
    /// gives the same numbers in linear time.
    private func computeNodeDepths() {
        let order = topological()
        for i in order {
            for k in sourceLinks[i] {
                let t = target(k)
                if depth[t] < depth[i] + 1 { depth[t] = depth[i] + 1 }
            }
        }
    }

    private func computeNodeHeights() {
        let order = topological()
        for q in order.indices.reversed() {
            let i = order[q]
            for k in sourceLinks[i] {
                let t = target(k)
                if height[i] < height[t] + 1 { height[i] = height[t] + 1 }
            }
        }
    }

    /// Kahn's order of the nodes (sources first, ties by index).
    private func topological() -> [Int] {
        var pending = [Int](repeating: 0, count: n)
        for i in 0..<n { pending[i] = targetLinks[i].count }
        var order: [Int] = []
        order.reserveCapacity(n)
        for i in 0..<n where pending[i] == 0 { order.append(i) }
        var q = 0
        while q < order.count {
            let i = order[q]
            q += 1
            for k in sourceLinks[i] {
                let t = target(k)
                pending[t] -= 1
                if pending[t] == 0 { order.append(t) }
            }
        }
        return order
    }

    private func align(_ i: Int, _ columnsCount: Int) -> Double {
        switch alignment {
        case .left: return Double(depth[i])
        case .right: return Double(columnsCount - 1 - height[i])
        case .justify: return !sourceLinks[i].isEmpty ? Double(depth[i]) : Double(columnsCount - 1)
        case .center:
            if !targetLinks[i].isEmpty { return Double(depth[i]) }
            if !sourceLinks[i].isEmpty {
                var least = Int.max
                for k in sourceLinks[i] where depth[target(k)] < least { least = depth[target(k)] }
                return Double(least - 1)
            }
            return 0.0
        }
    }

    private func computeNodeLayers() -> [[Int]] {
        var deepest = 0
        for i in 0..<n where depth[i] > deepest { deepest = depth[i] }
        let x = deepest + 1
        // d3 divides by x - 1, which is 0 for one column: merfolk's step is 0 there.
        let kx = x > 1 ? (x1 - x0 - dx) / Double(x - 1) : 0.0
        var cols = [[Int]](repeating: [], count: x)
        for i in 0..<n {
            let a = align(i, x).rounded(.down)
            var l = a < Double(x - 1) ? a : Double(x - 1)
            if l < 0.0 { l = 0.0 }
            // parity: l is clamped to 0...x - 1 and NaN is checked.
            layer[i] = l.isNaN ? 0 : Int(l) // Kotlin's toInt() of NaN is 0
            nx0[i] = x0 + Double(layer[i]) * kx
            nx1[i] = nx0[i] + dx
            cols[layer[i]].append(i)
        }
        return cols
    }

    private func computeNodeBreadths() {
        columns = computeNodeLayers()
        var longest = 0
        for c in columns where c.count > longest { longest = c.count }
        py = SankeyLayout.jsMin(dy, (y1 - y0) / Double(longest - 1))
        initializeNodeBreadths()
        if !charge() { return }
        for i in 0..<SankeyLayout.iterations {
            if stopped { return }
            let alpha = SankeyLayout.alpha[i]
            let beta = SankeyLayout.jsMax(1.0 - alpha, Double(i + 1) / Double(SankeyLayout.iterations))
            relaxRightToLeft(alpha, beta)
            if stopped { return }
            relaxLeftToRight(alpha, beta)
        }
    }

    private func initializeNodeBreadths() {
        // d3's `min` over the columns, skipping what is not a number; merfolk's 0 where none is finite.
        var ky = Double.nan
        for c in columns {
            var s = 0.0
            for i in c {
                let v = nodeValue[i]
                if v != 0.0 && !v.isNaN { s += v }
            }
            let v = (y1 - y0 - Double(c.count - 1) * py) / s
            if !v.isNaN && (ky.isNaN || ky > v) { ky = v }
        }
        if ky.isNaN || ky.isInfinite { ky = 0.0 }
        for nodes in columns {
            var y = y0
            for i in nodes {
                ny0[i] = y
                ny1[i] = y + nodeValue[i] * ky
                y = ny1[i] + py
                for k in sourceLinks[i] { linkWidth[k] = value[k] * ky }
            }
            y = (y1 - y + py) / Double(nodes.count + 1)
            for j in nodes.indices {
                let i = nodes[j]
                ny0[i] += y * Double(j + 1)
                ny1[i] += y * Double(j + 1)
            }
            reorderLinks(nodes)
            if !charge() { return }
        }
    }

    // Reposition each node based on its incoming (target) links.
    private func relaxLeftToRight(_ alpha: Double, _ beta: Double) {
        if columns.count < 2 { return }
        for c in 1..<columns.count {
            let column = columns[c]
            for target in column {
                var y = 0.0
                var w = 0.0
                for k in targetLinks[target] {
                    let source = self.source(k)
                    let v = value[k] * Double(layer[target] - layer[source])
                    y += targetTop(source, target) * v
                    w += v
                }
                if !(w > 0.0) { continue }
                let d = (y / w - ny0[target]) * alpha
                ny0[target] += d
                ny1[target] += d
                reorderNodeLinks(target)
                if !charge() { return }
            }
            sortByBreadth(c)
            resolveCollisions(columns[c], beta)
            if !charge() { return }
        }
    }

    // Reposition each node based on its outgoing (source) links.
    private func relaxRightToLeft(_ alpha: Double, _ beta: Double) {
        if columns.count < 2 { return }
        for c in stride(from: columns.count - 2, through: 0, by: -1) {
            let column = columns[c]
            for source in column {
                var y = 0.0
                var w = 0.0
                for k in sourceLinks[source] {
                    let target = self.target(k)
                    let v = value[k] * Double(layer[target] - layer[source])
                    y += sourceTop(source, target) * v
                    w += v
                }
                if !(w > 0.0) { continue }
                let d = (y / w - ny0[source]) * alpha
                ny0[source] += d
                ny1[source] += d
                reorderNodeLinks(source)
                if !charge() { return }
            }
            sortByBreadth(c)
            resolveCollisions(columns[c], beta)
            if !charge() { return }
        }
    }

    private func resolveCollisions(_ nodes: [Int], _ alpha: Double) {
        if nodes.isEmpty { return }
        let i = nodes.count >> 1
        let subject = nodes[i]
        resolveCollisionsBottomToTop(nodes, ny0[subject] - py, i - 1, alpha)
        resolveCollisionsTopToBottom(nodes, ny1[subject] + py, i + 1, alpha)
        resolveCollisionsBottomToTop(nodes, y1, nodes.count - 1, alpha)
        resolveCollisionsTopToBottom(nodes, y0, 0, alpha)
    }

    // Push any overlapping nodes down.
    private func resolveCollisionsTopToBottom(_ nodes: [Int], _ from: Double, _ start: Int, _ alpha: Double) {
        var y = from
        var i = start
        while i < nodes.count {
            let node = nodes[i]
            let d = (y - ny0[node]) * alpha
            if d > 1e-6 {
                ny0[node] += d
                ny1[node] += d
            }
            y = ny1[node] + py
            i += 1
        }
    }

    // Push any overlapping nodes up.
    private func resolveCollisionsBottomToTop(_ nodes: [Int], _ from: Double, _ start: Int, _ alpha: Double) {
        var y = from
        var i = start
        while i >= 0 {
            let node = nodes[i]
            let d = (ny1[node] - y) * alpha
            if d > 1e-6 {
                ny0[node] -= d
                ny1[node] -= d
            }
            y = ny0[node] - py
            i -= 1
        }
    }

    private func reorderNodeLinks(_ i: Int) {
        for k in targetLinks[i] { sortSourceLinks(source(k)) }
        for k in sourceLinks[i] { sortTargetLinks(target(k)) }
    }

    private func reorderLinks(_ nodes: [Int]) {
        for i in nodes {
            sortSourceLinks(i)
            sortTargetLinks(i)
        }
    }

    // Returns the target.y0 that would produce an ideal link from source to target.
    private func targetTop(_ source: Int, _ target: Int) -> Double {
        var y = ny0[source] - Double(sourceLinks[source].count - 1) * py / 2.0
        for k in sourceLinks[source] {
            if self.target(k) == target { break }
            y += linkWidth[k] + py
        }
        for k in targetLinks[target] {
            if self.source(k) == source { break }
            y -= linkWidth[k]
        }
        return y
    }

    // Returns the source.y0 that would produce an ideal link from source to target.
    private func sourceTop(_ source: Int, _ target: Int) -> Double {
        var y = ny0[target] - Double(targetLinks[target].count - 1) * py / 2.0
        for k in targetLinks[target] {
            if self.source(k) == source { break }
            y += linkWidth[k] + py
        }
        for k in sourceLinks[source] {
            if self.target(k) == target { break }
            y -= linkWidth[k]
        }
        return y
    }

    private func computeLinkBreadths() {
        for i in 0..<n {
            var a = ny0[i]
            var b = a
            for k in sourceLinks[i] {
                linkY0[k] = a + linkWidth[k] / 2.0
                a += linkWidth[k]
            }
            for k in targetLinks[i] {
                linkY1[k] = b + linkWidth[k] / 2.0
                b += linkWidth[k]
            }
        }
    }

    /// `ascendingTargetBreadth`: the targets' `y0`, then the link index where `||` reaches it (0 or NaN).
    private func sortSourceLinks(_ i: Int) {
        var list = sourceLinks[i]
        pending += list.count + 1
        let top = ny0
        let tgt = linkTarget
        StableSort.sort(&list, 0, list.count) { a, b in SankeyLayout.order(top[tgt[a]] - top[tgt[b]], a - b) }
        sourceLinks[i] = list
    }

    /// `ascendingSourceBreadth`.
    private func sortTargetLinks(_ i: Int) {
        var list = targetLinks[i]
        pending += list.count + 1
        let top = ny0
        let src = linkSource
        StableSort.sort(&list, 0, list.count) { a, b in SankeyLayout.order(top[src[a]] - top[src[b]], a - b) }
        targetLinks[i] = list
    }

    /// `ascendingBreadth` on column `c`'s nodes: `a.y0 - b.y0`, NaN counting as equal.
    private func sortByBreadth(_ c: Int) {
        var list = columns[c]
        pending += list.count + 1
        let top = ny0
        StableSort.sort(&list, 0, list.count) { a, b in SankeyLayout.order(top[a] - top[b], 0) }
        columns[c] = list
    }

    /// A comparator's sign for `d || tie`: `tie` when `d` is 0, -0 or NaN.
    static func order(_ d: Double, _ tie: Int) -> Int { d < 0.0 ? -1 : d > 0.0 ? 1 : tie }

    /// JavaScript's max of two numbers: NaN when either is, +0 over -0.
    static func jsMax(_ a: Double, _ b: Double) -> Double {
        if a.isNaN || b.isNaN { return Double.nan }
        if a > b { return a }
        if b > a { return b }
        return a == 0.0 && 1.0 / a < 0.0 ? b : a
    }

    /// JavaScript's min of two numbers: NaN when either is, -0 over +0.
    static func jsMin(_ a: Double, _ b: Double) -> Double {
        if a.isNaN || b.isNaN { return Double.nan }
        if a < b { return a }
        if b < a { return b }
        return a == 0.0 && 1.0 / a > 0.0 ? b : a
    }
}
