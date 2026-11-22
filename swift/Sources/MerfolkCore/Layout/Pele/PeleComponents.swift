// Ported from obsidianmd/pele@3a2f075 (1.13.0), src/layout/components.ts. Copyright (c) 2026 kepano.
// MIT License; the full notice is in THIRD_PARTY_NOTICES.md.
//
// Package access. Port changes line by line to PeleComponents.kt. Arithmetic, min and max only
// (tools/check-float-ops.sh); min and max are JavaScript's (`Js.min`, `Js.max`). The parts are kept
// in a list in the order their first node comes, as upstream's Map iterates them.

private final class Part {
    var nodes: [CNode] = []
    var edges: [CEdge] = []
    var left = Double.infinity
    var top = Double.infinity
    var right = -Double.infinity
    var bottom = -Double.infinity
}

// Moves disconnected parts into rows without changing the layout inside a part.
package func wrapComponents(_ nodes: [CNode], _ edges: [CEdge], _ width: Double, _ gap: Double) -> CompoundResult? {
    var parent = [Int](0..<nodes.count)
    func root(_ start: Int) -> Int {
        var i = start
        while parent[i] != i {
            parent[i] = parent[parent[i]]
            i = parent[i]
        }
        return i
    }
    func join(_ a: Int, _ b: Int) {
        parent[root(a)] = root(b)
    }
    for i in 0..<nodes.count where nodes[i].parent >= 0 { join(i, nodes[i].parent) }
    for e in edges { join(e.src, e.dst) }

    var partOf = [Int](repeating: -1, count: nodes.count)
    var parts: [Part] = []
    func include(_ p: Part, _ x: Double, _ y: Double, _ w: Double, _ h: Double) {
        p.left = Js.min(p.left, x - w / 2)
        p.top = Js.min(p.top, y - h / 2)
        p.right = Js.max(p.right, x + w / 2)
        p.bottom = Js.max(p.bottom, y + h / 2)
    }
    for i in 0..<nodes.count {
        let id = root(i)
        var k = partOf[id]
        if k < 0 {
            k = parts.count
            partOf[id] = k
            parts.append(Part())
        }
        let part = parts[k]
        let c = nodes[i]
        part.nodes.append(c)
        include(part, c.x, c.y, c.w, c.h)
    }
    if parts.count < 2 { return nil }
    for e in edges {
        let part = parts[partOf[root(e.src)]]
        part.edges.append(e)
        var i = 0
        while i < e.route.count {
            include(part, e.route[i], e.route[i + 1], 0.0, 0.0)
            i += 3
        }
        if e.labelW > 0 { include(part, e.labelX, e.labelY, e.labelW, e.labelH) }
    }

    var x = 0.0
    var y = 0.0
    var rowHeight = 0.0
    var right = 0.0
    var from = Double.infinity
    var to = -Double.infinity
    var shifts = [Double](repeating: 0.0, count: parts.count * 2)
    var s = 0
    for part in parts {
        let w = part.right - part.left
        let h = part.bottom - part.top
        if x > 0 && x + w > width {
            y += rowHeight + gap
            x = 0.0
            rowHeight = 0.0
        }
        shifts[s] = x - part.left
        shifts[s + 1] = y - part.top
        s += 2
        from = Js.min(from, part.left)
        to = Js.max(to, part.right)
        right = Js.max(right, x + w)
        rowHeight = Js.max(rowHeight, h)
        x += w + gap
    }
    if right >= to - from { return nil }
    var k = 0
    for part in parts {
        shiftLayout(part.nodes, part.edges, shifts[k], shifts[k + 1])
        k += 2
    }
    return CompoundResult(right, y + rowHeight)
}
