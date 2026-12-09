// The treemap's layout: d3-hierarchy's hierarchy (its sum and sort) and treemap (squarified tiles,
// paddings, rounding), as Mermaid 12.2.0's treemap renderer calls them. Internal. Port changes line by
// line to TreemapLayout.kt. Arithmetic only (tools/check-float-ops.sh), in d3's order, so both
// cores compute V8's numbers to the bit.
//
// Ported from d3/d3-hierarchy@3.1.3 (src/hierarchy/index.js, sum.js, sort.js, eachBefore.js,
// eachAfter.js, iterator.js, leaves.js; src/treemap/index.js, squarify.js, dice.js, slice.js,
// round.js; ISC License, Copyright 2010-2021 Mike Bostock); see THIRD_PARTY_NOTICES.md.

/// d3's treemap of `model` in a `width` × `height` box: node 0 is Mermaid's root (`{name: '', children:
/// outer nodes}`), node k + 1 the model's node k. Each node's `x0`, `y0`, `x1`, `y1` (rounded, as
/// `round(true)` leaves them), `value` (its sum), `depth` and `children` (sorted by value, largest
/// first, ties in source order), with the paddings Mermaid gives a node with children: `padding`
/// between tiles, 35 above (its 25-point header and 10) and 10 on the other sides.
final class TreemapLayout {
    let count: Int
    var x0: [Double]
    var y0: [Double]
    var x1: [Double]
    var y1: [Double]
    var value: [Double]
    var depth: [Int]
    var parent: [Int]

    /// Each node's children, sorted; nil for a node d3 counts as a leaf (no children, or an empty list).
    var children: [[Int]?]

    private let width: Double
    private let height: Double
    private let padding: Double

    init(_ model: TreemapModel, _ width: Double, _ height: Double, _ padding: Double) {
        self.width = width
        self.height = height
        self.padding = padding
        count = model.nodes.count + 1
        x0 = [Double](repeating: 0.0, count: count)
        y0 = [Double](repeating: 0.0, count: count)
        x1 = [Double](repeating: 0.0, count: count)
        y1 = [Double](repeating: 0.0, count: count)
        value = [Double](repeating: 0.0, count: count)
        depth = [Int](repeating: 0, count: count)
        parent = [Int](repeating: 0, count: count)
        children = [[Int]?](repeating: nil, count: count)
        parent[0] = -1
        children[0] = model.roots.isEmpty ? nil : model.roots.map { $0 + 1 }
        for k in model.nodes.indices {
            let node = model.nodes[k]
            parent[k + 1] = node.parent < 0 ? 0 : node.parent + 1
            depth[k + 1] = node.depth + 1
            children[k + 1] = node.children.isEmpty ? nil : node.children.map { $0 + 1 }
        }
        // sum: after every child, `+value(data) || 0` plus the children's sums, the last child first.
        for i in postOrder() {
            let own = i >= 1 && i - 1 < model.nodes.count ? model.nodes[i - 1].value ?? 0.0 : 0.0
            var sum = own.isNaN ? 0.0 : own
            if let c = children[i] {
                var k = c.count - 1
                while k >= 0 {
                    sum += value[c[k]]
                    k -= 1
                }
            }
            value[i] = sum
        }
        // sort: before its children, each child list by value, largest first, stable.
        for i in preOrder() {
            guard var c = children[i] else { continue }
            let v = value
            StableSort.sort(&c, 0, c.count) { a, b in Js.order(v[b] - v[a]) }
            children[i] = c
        }
        layout()
    }

    /// d3's eachAfter order: each node after its children.
    private func postOrder() -> [Int] {
        var next: [Int] = []
        next.reserveCapacity(count)
        var stack: [Int] = [0]
        while let node = stack.popLast() {
            next.append(node)
            guard let c = children[node] else { continue }
            for k in c.indices { stack.append(c[k]) }
        }
        return next.reversed()
    }

    /// d3's eachBefore order: each node before its children, in their (current) order.
    func preOrder() -> [Int] {
        var out: [Int] = []
        out.reserveCapacity(count)
        var stack: [Int] = [0]
        while let node = stack.popLast() {
            out.append(node)
            guard let c = children[node] else { continue }
            var k = c.count - 1
            while k >= 0 {
                stack.append(c[k])
                k -= 1
            }
        }
        return out
    }

    /// d3's descendants(): breadth first, each level in child order (Mermaid's order of sections).
    func breadthFirst() -> [Int] {
        var out: [Int] = [0]
        out.reserveCapacity(count)
        var head = 0
        while head < out.count {
            let node = out[head]
            head += 1
            guard let c = children[node] else { continue }
            for k in c.indices { out.append(c[k]) }
        }
        return out
    }

    /// d3's leaves(): the nodes without children, in eachBefore order.
    func leaves() -> [Int] {
        var out: [Int] = []
        for i in preOrder() where children[i] == nil { out.append(i) }
        return out
    }

    /// Whether d3 counts `i` as having children (Mermaid's section rectangles).
    func hasChildren(_ i: Int) -> Bool { children[i] != nil }

    private func layout() {
        x0[0] = 0.0
        y0[0] = 0.0
        x1[0] = width
        y1[0] = height
        var paddingStack = [Double](repeating: 0.0, count: count + 1)
        let half = padding / 2.0
        for node in preOrder() {
            let p = paddingStack[depth[node]]
            var a0 = x0[node] + p
            var b0 = y0[node] + p
            var a1 = x1[node] - p
            var b1 = y1[node] - p
            if a1 < a0 {
                a0 = (a0 + a1) / 2.0
                a1 = a0
            }
            if b1 < b0 {
                b0 = (b0 + b1) / 2.0
                b1 = b0
            }
            x0[node] = a0
            y0[node] = b0
            x1[node] = a1
            y1[node] = b1
            guard let c = children[node] else { continue }
            paddingStack[depth[node] + 1] = half
            a0 += TreemapLayout.side - half
            b0 += TreemapLayout.top - half
            a1 -= TreemapLayout.side - half
            b1 -= TreemapLayout.side - half
            if a1 < a0 {
                a0 = (a0 + a1) / 2.0
                a1 = a0
            }
            if b1 < b0 {
                b0 = (b0 + b1) / 2.0
                b1 = b0
            }
            squarify(node, c, a0, b0, a1, b1)
        }
        for i in 0..<count {
            x0[i] = Js.round(x0[i])
            y0[i] = Js.round(y0[i])
            x1[i] = Js.round(x1[i])
            y1[i] = Js.round(y1[i])
        }
    }

    /// d3's squarifyRatio with the golden ratio: rows of children whose aspect ratios stay near 1.
    private func squarify(_ node: Int, _ nodes: [Int], _ ax0: Double, _ ay0: Double, _ ax1: Double, _ ay1: Double) {
        var x0r = ax0
        var y0r = ay0
        let x1r = ax1
        let y1r = ay1
        let n = nodes.count
        var i0 = 0
        var i1 = 0
        var total = value[node]
        while i0 < n {
            let dx = x1r - x0r
            let dy = y1r - y0r
            // The next node that is not empty.
            var sumValue: Double
            repeat {
                sumValue = value[nodes[i1]]
                i1 += 1
            } while (sumValue == 0.0 || sumValue.isNaN) && i1 < n
            var minValue = sumValue
            var maxValue = sumValue
            let alpha = Js.max(dy / dx, dx / dy) / (total * TreemapLayout.phi)
            var beta = sumValue * sumValue * alpha
            var minRatio = Js.max(maxValue / beta, beta / minValue)
            // Keep adding nodes while the aspect ratio holds or improves.
            while i1 < n {
                let nodeValue = value[nodes[i1]]
                sumValue += nodeValue
                if nodeValue < minValue { minValue = nodeValue }
                if nodeValue > maxValue { maxValue = nodeValue }
                beta = sumValue * sumValue * alpha
                let newRatio = Js.max(maxValue / beta, beta / minValue)
                if newRatio > minRatio {
                    sumValue -= nodeValue
                    break
                }
                minRatio = newRatio
                i1 += 1
            }
            // Position the row: across the width (dice) when the box is taller than wide, else down it.
            let shares = total != 0.0 && !total.isNaN
            if dx < dy {
                let rowY0 = y0r
                if shares { y0r += dy * sumValue / total }
                dice(nodes, i0, i1, sumValue, x0r, rowY0, x1r, shares ? y0r : y1r)
            } else {
                let rowX0 = x0r
                if shares { x0r += dx * sumValue / total }
                slice(nodes, i0, i1, sumValue, rowX0, y0r, shares ? x0r : x1r, y1r)
            }
            total -= sumValue
            i0 = i1
        }
    }

    /// d3's treemapDice: the row's nodes side by side across `ax0` to `ax1`, each as wide as its share.
    private func dice(_ nodes: [Int], _ from: Int, _ to: Int, _ rowValue: Double, _ ax0: Double, _ ay0: Double, _ ax1: Double, _ ay1: Double) {
        var x = ax0
        let k = rowValue == 0.0 || rowValue.isNaN ? rowValue : (ax1 - ax0) / rowValue
        for i in from..<to {
            let node = nodes[i]
            y0[node] = ay0
            y1[node] = ay1
            x0[node] = x
            x += value[node] * k
            x1[node] = x
        }
    }

    /// d3's treemapSlice: the row's nodes stacked from `ay0` to `ay1`, each as tall as its share.
    private func slice(_ nodes: [Int], _ from: Int, _ to: Int, _ rowValue: Double, _ ax0: Double, _ ay0: Double, _ ax1: Double, _ ay1: Double) {
        var y = ay0
        let k = rowValue == 0.0 || rowValue.isNaN ? rowValue : (ay1 - ay0) / rowValue
        for i in from..<to {
            let node = nodes[i]
            x0[node] = ax0
            x1[node] = ax1
            y0[node] = y
            y += value[node] * k
            y1[node] = y
        }
    }

    /// d3's default squarify ratio, the golden ratio.
    static let phi: Double = (1.0 + (5.0).squareRoot()) / 2.0

    /// Mermaid's padding above a node with children: its 25-point header and 10.
    static let top = 35.0

    /// Mermaid's padding on a node with children's other three sides.
    static let side = 10.0
}
