// The architecture diagram's grid placement: internal. Port changes line by line to
// ArchitectureLayout.kt. Integers only.
//
// Mermaid 12.2.0 hands each edge's sides to cytoscape-fcose, a force-directed layout, as relative
// placement and alignment constraints, and its result depends on the solver's random numbers (seeded
// since 12.2.0, but still not reproducible outside a browser with the same floating point). merfolk lays
// the diagram out deterministically instead, by porting Pele's grid placement (obsidianmd/pele@3a2f075,
// src/diagrams/architecture/layout.ts, MIT; see THIRD_PARTY_NOTICES.md), which applies the side
// constraints directly: every service and junction takes a cell, an edge `a:R -- L:b` puts b in the
// cell to the right of a, an `align row` or `align column` hint puts its members side by side or one
// under another, and a group is a solid rectangle of cells, so a group never encloses a node that is
// not in it. Each container (every group, innermost first, then the diagram) is laid out on its own,
// and a finished group is placed in its parent as one block. Parts no edge joins go side by side,
// wrapping into rows that keep the whole roughly square.

struct ArchitectureGrid {
    /// Each node's cell, in `ArchitectureModel.nodes` order.
    let col: [Int]
    let row: [Int]
    /// Each group's cell rectangle and parent group (-1 for none); a group with nothing in it takes one cell.
    let groupCol: [Int]
    let groupRow: [Int]
    let groupCols: [Int]
    let groupRows: [Int]
    let groupParent: [Int]
    let groupEmpty: [Bool]
    /// Each node's group, or -1.
    let nodeParent: [Int]
}

enum ArchitectureLayout {
    private static let dxs = [-1, 1, 0, 0]
    private static let dys = [0, 0, -1, 1]

    /// Blocks up to this many cells are found through the cell map; larger ones are compared one by one.
    private static let small = 64
    private static let offset: Int64 = 1 << 25
    private static let span: Int64 = 1 << 26

    static func sideIndex(_ side: ArchitectureSide) -> Int {
        switch side {
        case .left: 0
        case .right: 1
        case .top: 2
        case .bottom: 3
        }
    }

    /// A side turned across the diagonal when `transposed`: left and top swap, right and bottom.
    static func turn(_ side: Int, _ transposed: Bool) -> Int {
        if !transposed { return side }
        switch side {
        case 0: return 2
        case 1: return 3
        case 2: return 0
        default: return 1
        }
    }

    private static func dx(_ s: Int) -> Int { s >= 0 && s < 4 ? dxs[s] : 0 }

    private static func dy(_ s: Int) -> Int { s >= 0 && s < 4 ? dys[s] : 0 }

    /// The state of one placement: what Pele's closures share.
    private final class Placer {
        let nCount: Int
        var parent: [Int]
        var x: [Int]
        var y: [Int]
        var w: [Int]
        var h: [Int]
        var placed: [Bool]
        var order: [Int] = []
        var cells: [Int64: Int] = [:] // lookup only, never iterated
        var large: [Int] = []
        // parity: ids the ID terminal reads, ASCII word characters and hyphens, which have no canonical twins.
        var reach: [String: Int] = [:] // lookup only, never iterated
        var first = 0
        var ax = 0
        var ay = 0
        var linkA: [Int] = []
        var linkB: [Int] = []
        var sideA: [Int] = []
        var sideB: [Int] = []
        var itemA: [Int] = []
        var itemB: [Int] = []
        var edgeLinks: [[Int]?]
        let control: Control

        init(_ nCount: Int, _ items: Int, _ root: Int, _ control: Control) {
            self.nCount = nCount
            self.control = control
            parent = [Int](repeating: root, count: items)
            x = [Int](repeating: 0, count: items)
            y = [Int](repeating: 0, count: items)
            w = [Int](repeating: 1, count: items)
            h = [Int](repeating: 1, count: items)
            placed = [Bool](repeating: false, count: items)
            edgeLinks = [[Int]?](repeating: nil, count: items)
        }

        func anchor(_ node: Int, _ item: Int) {
            ax = 0
            ay = 0
            var cur = node
            var guardCount = 0
            while cur != item && cur >= 0 && cur < x.count && guardCount <= x.count {
                ax += x[cur]
                ay += y[cur]
                cur = nCount + parent[cur]
                guardCount += 1
            }
        }

        func put(_ item: Int, _ px: Int, _ py: Int) {
            x[item] = px
            y[item] = py
            placed[item] = true
            order.append(item)
            if w[item] * h[item] > ArchitectureLayout.small {
                large.append(item)
                return
            }
            var cy = py
            while cy < py + h[item] {
                var cx = px
                while cx < px + w[item] {
                    // parity: cx and cy are Ints.
                    cells[(Int64(cx) + ArchitectureLayout.offset) * ArchitectureLayout.span + Int64(cy) + ArchitectureLayout.offset] = item
                    cx += 1
                }
                cy += 1
            }
        }

        func overlaps(_ item: Int, _ rx: Int, _ ry: Int, _ rw: Int, _ rh: Int) -> Bool {
            x[item] < rx + rw && rx < x[item] + w[item] && y[item] < ry + rh && ry < y[item] + h[item]
        }

        // What a block of at most `small` cells hits: an item on one of its cells, or a large one.
        func collide(_ rx: Int, _ ry: Int, _ rw: Int, _ rh: Int) -> Int {
            var cy = ry
            while cy < ry + rh {
                var cx = rx
                while cx < rx + rw {
                    // parity: cx and cy are Ints.
                    if let hit = cells[(Int64(cx) + ArchitectureLayout.offset) * ArchitectureLayout.span + Int64(cy) + ArchitectureLayout.offset] {
                        return hit
                    }
                    cx += 1
                }
                cy += 1
            }
            for item in large where overlaps(item, rx, ry, rw, rh) { return item }
            return -1
        }

        // How far a block of more than `small` cells must slide from `from` steps along (sx, sy) to be
        // clear: the first place clear of every item, which is where slide's jumps stop too. The items
        // its path crosses, as spans along the path (growing the way it slides) by where they start,
        // in one pass; a check of every item at every jump was the product of their numbers. Charged
        // one unit an item; once stopped, the layout is not used, so it does not slide.
        func slideLarge(_ rx: Int, _ ry: Int, _ rw: Int, _ rh: Int, _ sx: Int, _ sy: Int, _ from: Int) -> Int {
            if !control.charge(order.count - first) { return from }
            let alongX = sx != 0
            let forward = alongX ? sx > 0 : sy > 0
            let start = alongX ? (forward ? rx : -(rx + rw)) : (forward ? ry : -(ry + rh))
            let length = alongX ? rw : rh
            var spans: [Int] = []
            spans.reserveCapacity(order.count - first)
            var i = first
            while i < order.count {
                let item = order[i]
                i += 1
                let crosses = alongX ? y[item] < ry + rh && ry < y[item] + h[item] : x[item] < rx + rw && rx < x[item] + w[item]
                if !crosses { continue }
                let s = alongX ? (forward ? x[item] : -(x[item] + w[item])) : (forward ? y[item] : -(y[item] + h[item]))
                let size = alongX ? w[item] : h[item]
                spans.append((s << 32) | size)
            }
            spans.sort() // parity: Ints; equal ones are the same span
            var k = from
            for span in spans {
                let s = span >> 32
                if s >= start + k + length { break }
                let e = s + (span & 0xffff_ffff)
                if e > start + k { k = e - start }
            }
            return k
        }

        // How far a block must slide along (sx, sy) to be clear. Each step jumps past what it hit, and
        // the result is kept, because a later block starting from the same place cannot stop sooner.
        func slide(_ rx: Int, _ ry: Int, _ rw: Int, _ rh: Int, _ sx: Int, _ sy: Int) -> Int {
            let key = "\(rx),\(ry),\(rw),\(rh),\(sx),\(sy)"
            var k = reach[key] ?? 0
            if rw * rh > ArchitectureLayout.small {
                k = slideLarge(rx, ry, rw, rh, sx, sy, k)
                reach[key] = k
                return k
            }
            while true {
                let hit = collide(rx + k * sx, ry + k * sy, rw, rh)
                if hit < 0 { break }
                k = sx > 0 ? x[hit] + w[hit] - rx : sx < 0 ? rx + rw - x[hit] : sy > 0 ? y[hit] + h[hit] - ry : ry + rh - y[hit]
            }
            reach[key] = k
            return k
        }

        func follow(_ from: Int, _ k: Int) {
            let forward = itemA[k] == from
            let to = forward ? itemB[k] : itemA[k]
            if placed[to] { return }
            let sp = forward ? sideA[k] : sideB[k]
            let sq = forward ? sideB[k] : sideA[k]
            anchor(forward ? linkA[k] : linkB[k], from)
            let pax = ax
            let pay = ay
            anchor(forward ? linkB[k] : linkA[k], to)
            var dx = ArchitectureLayout.dx(sp)
            var dy = ArchitectureLayout.dy(sp)
            var shiftX = 0
            var shiftY = 0
            let facing = ArchitectureLayout.dx(sp) + ArchitectureLayout.dx(sq) == 0 && ArchitectureLayout.dy(sp) + ArchitectureLayout.dy(sq) == 0
            if sp == sq {
                // Like sides: the edge loops around, so the nodes stack across the direction it leaves in.
                dx = ArchitectureLayout.dx(sp) == 0 ? 1 : 0
                dy = 1 - dx
            } else if !facing {
                // A bend: one step along the side the edge leaves, one step back from the side it enters.
                shiftX = -ArchitectureLayout.dx(sq)
                shiftY = -ArchitectureLayout.dy(sq)
            }
            var bx: Int
            var by: Int
            if dx != 0 {
                bx = dx > 0 ? x[from] + w[from] : x[from] - w[to]
                by = y[from] + pay + shiftY - ay
            } else {
                by = dy > 0 ? y[from] + h[from] : y[from] - h[to]
                bx = x[from] + pax + shiftX - ax
            }
            if facing {
                // When several placed nodes reach this one through the same pair of sides, line it up
                // with the middle one, not with whichever happened to be visited first.
                if let list = edgeLinks[to], list.count > 1 {
                    var wanted: [Int] = []
                    for j in list {
                        let toIsB = itemB[j] == to
                        let other = toIsB ? itemA[j] : itemB[j]
                        if !placed[other] || (toIsB ? sideA[j] : sideB[j]) != sp || (toIsB ? sideB[j] : sideA[j]) != sq { continue }
                        anchor(toIsB ? linkA[j] : linkB[j], other)
                        let at = dx != 0 ? y[other] + ay : x[other] + ax
                        anchor(toIsB ? linkB[j] : linkA[j], to)
                        wanted.append(at - (dx != 0 ? ay : ax))
                    }
                    if wanted.count > 1 {
                        // parity: Ints: equal elements cannot be told apart.
                        wanted.sort()
                        if dx != 0 { by = wanted[(wanted.count - 1) >> 1] } else { bx = wanted[(wanted.count - 1) >> 1] }
                    }
                }
                // Taken: move sideways, to whichever side is nearer, so the edge can still leave straight.
                let px = dx == 0 ? 1 : 0
                let py = 1 - px
                let forth = slide(bx, by, w[to], h[to], px, py)
                let back = forth == 0 ? 0 : slide(bx, by, w[to], h[to], -px, -py)
                let near = forth <= back ? forth : -back
                bx += px * near
                by += py * near
            } else {
                let far = slide(bx, by, w[to], h[to], dx, dy)
                bx += dx * far
                by += dy * far
            }
            put(to, bx, by)
        }
    }

    /// The grid for `model`'s nodes and groups. With `transposed`, every side is turned across the
    /// diagonal (left and top, right and bottom swap), which lays a row out as a column.
    static func place(_ model: ArchitectureModel, _ transposed: Bool, _ control: Control) -> ArchitectureGrid? {
        let nCount = model.nodes.count
        let gCount = model.groups.count
        let root = gCount
        // parity: ids the ID terminal reads, ASCII word characters and hyphens, which have no canonical twins.
        var nodeIndex: [String: Int] = [:] // lookup only, never iterated
        // parity: ids the ID terminal reads, ASCII word characters and hyphens, which have no canonical twins.
        var groupIndex: [String: Int] = [:] // lookup only, never iterated
        // Items are nodes (0..<N) then groups (N..<N + G). Containers are groups (0..<G) then the root.
        let p = Placer(nCount, nCount + gCount, root, control)
        var depth = [Int](repeating: 0, count: gCount + 1)
        var kids = [[Int]](repeating: [], count: gCount + 1)
        for g in 0..<gCount {
            let group = model.groups[g]
            groupIndex[group.id] = g
            if let pg = group.parent.flatMap({ groupIndex[$0] }), pg != g {
                p.parent[nCount + g] = pg
                depth[g] = depth[pg] + 1
            } else {
                depth[g] = 1
            }
        }
        for i in 0..<nCount {
            let node = model.nodes[i]
            nodeIndex[node.id] = i
            if let pg = node.parent.flatMap({ groupIndex[$0] }) { p.parent[i] = pg }
            kids[p.parent[i]].append(i)
        }
        for g in 0..<gCount { kids[p.parent[nCount + g]].append(nCount + g) }

        // A link asks for one node to sit beside another. It belongs to the innermost container that
        // holds both ends, and there it relates the two children of that container the ends are in.
        var hintLinks = [[Int]?](repeating: nil, count: nCount + gCount)
        func addLink(_ a: Int, _ b: Int, _ sa: Int, _ sb: Int, _ hint: Bool) {
            if a == b { return }
            var ia = a
            var ib = b
            var ca = p.parent[a]
            var cb = p.parent[b]
            while ca != cb {
                if depth[ca] >= depth[cb] {
                    ia = nCount + ca
                    ca = p.parent[ia]
                } else {
                    ib = nCount + cb
                    cb = p.parent[ib]
                }
            }
            let k = p.linkA.count
            p.linkA.append(a)
            p.linkB.append(b)
            p.sideA.append(sa)
            p.sideB.append(sb)
            p.itemA.append(ia)
            p.itemB.append(ib)
            for item in [ia, ib] {
                if hint {
                    if hintLinks[item] == nil { hintLinks[item] = [] }
                    hintLinks[item]?.append(k)
                } else {
                    if p.edgeLinks[item] == nil { p.edgeLinks[item] = [] }
                    p.edgeLinks[item]?.append(k)
                }
            }
        }
        for hint in model.alignments {
            let row = hint.row != transposed
            var i = 1
            while i < hint.members.count {
                if let a = nodeIndex[hint.members[i - 1]], let b = nodeIndex[hint.members[i]] { addLink(a, b, row ? 1 : 3, row ? 0 : 2, true) }
                i += 1
            }
        }
        // An edge between two like sides says least about where its ends go, so those come last.
        for likeSides in [false, true] {
            for edge in model.edges where (edge.lhsSide == edge.rhsSide) == likeSides {
                if let a = nodeIndex[edge.lhsId], let b = nodeIndex[edge.rhsId] {
                    addLink(a, b, turn(sideIndex(edge.lhsSide), transposed), turn(sideIndex(edge.rhsSide), transposed), false)
                }
            }
        }
        if !control.charge(p.linkA.count + nCount + gCount) { return nil }

        func layout(_ c: Int) {
            let items = kids[c]
            if items.isEmpty { return }
            p.order.removeAll()
            var starts: [Int] = []
            for start in items where !p.placed[start] {
                p.first = p.order.count
                starts.append(p.first)
                p.cells.removeAll()
                p.large.removeAll()
                p.reach.removeAll()
                p.put(start, 0, 0)
                // Declared alignments are followed as soon as a node is placed, ahead of any edge.
                var hintAt = p.first
                var edgeAt = p.first
                var linkAt = 0
                while true {
                    if hintAt < p.order.count {
                        let from = p.order[hintAt]
                        hintAt += 1
                        if let list = hintLinks[from] { for k in list { p.follow(from, k) } }
                        continue
                    }
                    if edgeAt >= p.order.count { break }
                    guard let list = p.edgeLinks[p.order[edgeAt]], linkAt < list.count else {
                        edgeAt += 1
                        linkAt = 0
                        continue
                    }
                    let k = list[linkAt]
                    linkAt += 1
                    p.follow(p.order[edgeAt], k)
                }
            }
            starts.append(p.order.count)

            // Unconnected parts go side by side, wrapping into rows that keep the whole roughly square.
            let count = starts.count - 1
            var minX = [Int](repeating: 0, count: count)
            var minY = [Int](repeating: 0, count: count)
            var partW = [Int](repeating: 0, count: count)
            var partH = [Int](repeating: 0, count: count)
            var area: Int64 = 0
            var widest = 0
            for part in 0..<count {
                var x0 = Int.max
                var y0 = Int.max
                var x1 = Int.min
                var y1 = Int.min
                for i in starts[part]..<starts[part + 1] {
                    let item = p.order[i]
                    if p.x[item] < x0 { x0 = p.x[item] }
                    if p.y[item] < y0 { y0 = p.y[item] }
                    if p.x[item] + p.w[item] > x1 { x1 = p.x[item] + p.w[item] }
                    if p.y[item] + p.h[item] > y1 { y1 = p.y[item] + p.h[item] }
                }
                minX[part] = x0
                minY[part] = y0
                partW[part] = x1 - x0
                partH[part] = y1 - y0
                // parity: the part sizes are Ints.
                area += Int64(partW[part]) * Int64(partH[part])
                if partW[part] > widest { widest = partW[part] }
            }
            // parity: the square root of an Int64 area that the node limits keep small.
            let root2 = Int((Double(area) * 2.0).squareRoot().rounded(.up))
            let limit = widest > root2 ? widest : root2
            var cx = 0
            var cy = 0
            var shelf = 0
            var width = 0
            for part in 0..<count {
                if cx > 0 && cx + partW[part] > limit {
                    cy += shelf
                    cx = 0
                    shelf = 0
                }
                for i in starts[part]..<starts[part + 1] {
                    p.x[p.order[i]] += cx - minX[part]
                    p.y[p.order[i]] += cy - minY[part]
                }
                cx += partW[part]
                if partH[part] > shelf { shelf = partH[part] }
                if cx > width { width = cx }
            }
            if c < gCount {
                p.w[nCount + c] = width
                p.h[nCount + c] = cy + shelf
            }
        }
        var c = gCount - 1
        while c >= 0 {
            if !control.charge(kids[c].count + 1) { return nil }
            layout(c)
            c -= 1
        }
        if !control.charge(kids[root].count + 1) { return nil }
        layout(root)

        var groupCol = [Int](repeating: 0, count: gCount)
        var groupRow = [Int](repeating: 0, count: gCount)
        var groupParent = [Int](repeating: 0, count: gCount)
        var groupEmpty = [Bool](repeating: false, count: gCount)
        for g in 0..<gCount {
            let pg = p.parent[nCount + g]
            groupParent[g] = pg == root ? -1 : pg
            groupCol[g] = p.x[nCount + g] + (pg == root ? 0 : groupCol[pg])
            groupRow[g] = p.y[nCount + g] + (pg == root ? 0 : groupRow[pg])
            if kids[g].isEmpty { groupEmpty[g] = true }
        }
        var col = [Int](repeating: 0, count: nCount)
        var row = [Int](repeating: 0, count: nCount)
        var nodeParent = [Int](repeating: 0, count: nCount)
        for i in 0..<nCount {
            let pg = p.parent[i]
            nodeParent[i] = pg == root ? -1 : pg
            col[i] = p.x[i] + (pg == root ? 0 : groupCol[pg])
            row[i] = p.y[i] + (pg == root ? 0 : groupRow[pg])
        }
        var groupCols: [Int] = []
        var groupRows: [Int] = []
        for g in 0..<gCount {
            groupCols.append(p.w[nCount + g])
            groupRows.append(p.h[nCount + g])
        }
        return ArchitectureGrid(
            col: col, row: row, groupCol: groupCol, groupRow: groupRow, groupCols: groupCols, groupRows: groupRows, groupParent: groupParent,
            groupEmpty: groupEmpty, nodeParent: nodeParent
        )
    }
}
