// Ported from obsidianmd/pele@3a2f075 (1.13.0), src/layout/compound.ts.
// Copyright (c) 2026 kepano. MIT License; the full notice is in THIRD_PARTY_NOTICES.md.
//
// Internal. A line-by-line port, with the same changes as PeleLayered.swift. Also:
//  - the Maps from ids to levels, ports and routes are Dictionaries that are only looked up;
//  - a route is a [Double] that is replaced, never changed in place, so a snapshot may copy it,
//    as upstream keeps the JavaScript array (the Kotlin twin keeps the array itself, which is the
//    same thing for a value that is never changed);
//  - a level's items are the same IntBox as its group's children, as upstream shares one array.
// And merfolk's `CEdge.startMark`, which PeleLayered.swift lays out for (see there).
// Port changes line by line to the Kotlin twin, PeleCompound.kt.

package enum Dir { case TB, BT, LR, RL }

// The direction a diagram names, or top to bottom for anything else.
package func direction(_ dir: String?) -> Dir {
    switch dir {
    case "BT": return .BT
    case "LR": return .LR
    case "RL": return .RL
    default: return .TB
    }
}

package final class CNode {
    package var w: Double
    package var h: Double
    package var parent: Int
    package var isGroup: Bool = false
    package var dir: Dir? = nil
    package var padX: Double = 0.0
    package var padTop: Double = 0.0
    package var padBottom: Double = 0.0
    package var minW: Double = 0.0

    // Declaration order; a group takes the smallest value among its members.
    package var seq: Double = 0.0

    // How much of a side its edges may spread along, measured across the flow; 0 keeps them at its middle.
    package var span: Double = 0.0
    package var x: Double = 0.0
    package var y: Double = 0.0

    package init(_ w: Double, _ h: Double, _ parent: Int) {
        self.w = w
        self.h = h
        self.parent = parent
    }
}

package final class CEdge {
    package var src: Int
    package var dst: Int
    package var minlen: Int
    package var labelW: Double
    package var labelH: Double

    // x, y, axis triples; axis is 0 where the edge runs vertically into the point, 1 horizontally.
    package var route: [Double] = []
    package var labelX: Double = 0.0
    package var labelY: Double = 0.0

    // merfolk's: the edge has a mark at its start, so its end there takes a place of its own.
    package var startMark = false

    package init(_ src: Int, _ dst: Int, _ minlen: Int = 1, _ labelW: Double = 0.0, _ labelH: Double = 0.0) {
        self.src = src
        self.dst = dst
        self.minlen = minlen
        self.labelW = labelW
        self.labelH = labelH
    }
}

package struct CompoundResult {
    package let width: Double
    package let height: Double

    package init(_ width: Double, _ height: Double) {
        self.width = width
        self.height = height
    }
}

/// Upstream's `const enum Side`.
private enum Side {
    static let TOP: Int = 0
    static let RIGHT: Int = 1
    static let BOTTOM: Int = 2
    static let LEFT: Int = 3
}

private final class PortEdge {
    let e: Int
    let inner: Int
    let out: Bool
    var side: Int = Side.TOP

    // Cross-flow position outside the group from a previous layout; NaN if unknown.
    var hint: Double = Double.nan
    var px: Double = 0.0
    var py: Double = 0.0
    var route: [Double] = []

    init(_ e: Int, _ inner: Int, _ out: Bool) {
        self.e = e
        self.inner = inner
        self.out = out
    }
}

private final class LevelEdge {
    let e: Int
    let a: Int
    let b: Int

    init(_ e: Int, _ a: Int, _ b: Int) {
        self.e = e
        self.a = a
        self.b = b
    }
}

// Swift: a list of ints held by reference, so that a level's items and its group's children are
// one array, as upstream (and the Kotlin twin's IntList) shares it; writes through one are seen
// through the other.
private final class IntBox {
    var a: [Int] = []
}

private final class Level {
    let id: Int
    let dir: Dir
    var items: IntBox = IntBox()
    var edges: [LevelEdge] = []
    var ports: [PortEdge] = []
    var portOf: [Int: PortEdge] = [:] // looked up only
    var routes: [Int: [Double]] = [:] // looked up only
    var x: Double = 0.0
    var y: Double = 0.0

    init(_ id: Int, _ dir: Dir) {
        self.id = id
        self.dir = dir
    }

    /// Swift: `portOf[key]!` without a force unwrap. Every key looked up was set when the edges were
    /// sorted into levels, so the spare port (which goes nowhere) is never used.
    func port(_ key: Int) -> PortEdge { portOf[key] ?? PortEdge(-1, -1, false) }
}

private let MAX_PORTS = 40000

// Limit repeated layouts to small graphs.
private let MAX_ORDERED_PORTS = 400
private let MAX_ORDERED_EDGES = 500

// Crossing tolerance before trying independent group ordering.
private let FLAT_SLACK = 1.5
private let FLAT_SPARE = 4.0

private final class Snapshot {
    let nodes: [Double]
    let routes: [[Double]]
    let labels: [Double]
    let levels: [Double]
    let total: CompoundResult

    init(_ nodes: [Double], _ routes: [[Double]], _ labels: [Double], _ levels: [Double], _ total: CompoundResult) {
        self.nodes = nodes
        self.routes = routes
        self.labels = labels
        self.levels = levels
        self.total = total
    }
}

private func snapshot(_ nodes: [CNode], _ edges: [CEdge], _ levels: [Level], _ total: CompoundResult) -> Snapshot {
    var at: [Double] = []
    for c in nodes {
        at.append(c.x)
        at.append(c.y)
        at.append(c.w)
        at.append(c.h)
    }
    var labels: [Double] = []
    for e in edges {
        labels.append(e.labelX)
        labels.append(e.labelY)
    }
    var places: [Double] = []
    for level in levels {
        places.append(level.x)
        places.append(level.y)
        for port in level.ports {
            places.append(port.px)
            places.append(port.py)
        }
    }
    var routes: [[Double]] = []
    for e in edges { routes.append(e.route) }
    return Snapshot(at, routes, labels, places, total)
}

private func restore(_ s: Snapshot, _ nodes: [CNode], _ edges: [CEdge], _ levels: [Level]) -> CompoundResult {
    for i in 0..<nodes.count {
        let c = nodes[i]
        c.x = s.nodes[4 * i]
        c.y = s.nodes[4 * i + 1]
        c.w = s.nodes[4 * i + 2]
        c.h = s.nodes[4 * i + 3]
    }
    for i in 0..<edges.count {
        let e = edges[i]
        e.route = s.routes[i]
        e.labelX = s.labels[2 * i]
        e.labelY = s.labels[2 * i + 1]
    }
    var k = 0
    for level in levels {
        level.x = s.levels[k]; k += 1
        level.y = s.levels[k]; k += 1
        for port in level.ports {
            port.px = s.levels[k]; k += 1
            port.py = s.levels[k]; k += 1
        }
    }
    return s.total
}

// Ignore crossings within this distance of a shared node.
private let FAN = 24.0

// Tolerance for collinear points.
private let IN_LINE = 0.5
private let CURVE_PIECES = 3
private let CORNER_PIECES = 2

// Allow for a step, an S-curve, or a straight segment plus a rounded corner.
private let STEP_PIECES = Swift.max(3, Swift.max(CURVE_PIECES, CORNER_PIECES + 1))

// Match the renderer's corner handles.
private let HANDLE = 0.62
private let MAX_INSERT = 128

/// Upstream's `const enum Style`.
package enum Style {
    package static let CURVED: Int = 0
    package static let STEPPED: Int = 1
    package static let LINEAR: Int = 2
}

package func styleOf(_ opt: LayeredOptions) -> Int { opt.tracks ? Style.STEPPED : opt.straight ? Style.LINEAR : Style.CURVED }

// Swift: Kotlin's Double.toInt(), which maps NaN to 0 and saturates to a 32-bit Int, where Int(_:)
// would trap on NaN.
private func kotlinToInt(_ x: Double) -> Int {
    if x.isNaN { return 0 }
    if x >= 2147483647.0 { return 2147483647 }
    if x <= -2147483648.0 { return -2147483648 }
    return Int(x)
}

package func routeCrossings(_ nodes: [CNode], _ edges: [CEdge], _ style: Int, _ work: Work) throws(Stopped) -> Int {
    var size = 0
    for e in edges { if e.src != e.dst && e.route.count > 3 { size += (e.route.count / 3 - 1) * STEP_PIECES } }
    try work.charge(size + edges.count)
    var ax = [Double](repeating: 0.0, count: size)
    var ay = [Double](repeating: 0.0, count: size)
    var bx = [Double](repeating: 0.0, count: size)
    var by = [Double](repeating: 0.0, count: size)
    var low = [Double](repeating: 0.0, count: size)
    var high = [Double](repeating: 0.0, count: size)
    var owner = [Int](repeating: 0, count: size)
    // Endpoint flags: 1 for the first segment, 2 for the last.
    var ends = [Int](repeating: 0, count: size)
    var count = 0
    var top = Double.infinity
    var bottom = -Double.infinity
    var fromX = Double.nan
    var fromY = Double.nan
    var toX = Double.nan
    var toY = Double.nan
    func add(_ ei: Int, _ part: Int, _ x00: Double, _ y00: Double, _ x1: Double, _ y1: Double) {
        var x0 = x00
        var y0 = y00
        let p = count - 1
        let on = x0 == toX && y0 == toY && ((y1 == y0 && fromY == y0) || (x1 == x0 && fromX == x0))
        // Upstream reads owner[-1] as undefined on the very first segment; `on` is false there anyway.
        if on && p >= 0 && owner[p] == ei && ends[p] == part && (x0 - fromX) * (x1 - x0) + (y0 - fromY) * (y1 - y0) > 0 {
            count -= 1
            x0 = fromX
            y0 = fromY
        }
        fromX = x0
        fromY = y0
        toX = x1
        toY = y1
        ends[count] = part
        ax[count] = Js.min(x0, x1)
        bx[count] = Js.max(x0, x1)
        ay[count] = x0 <= x1 ? y0 : y1
        by[count] = x0 <= x1 ? y1 : y0
        low[count] = Js.min(y0, y1)
        high[count] = Js.max(y0, y1)
        if low[count] < top { top = low[count] }
        if high[count] > bottom { bottom = high[count] }
        owner[count] = ei
        count += 1
    }
    for ei in 0..<edges.count {
        let e = edges[ei]
        if e.src == e.dst { continue }
        let r = e.route
        func aligned(_ k: Int) -> Bool { (r[k] - r[k - 3]).magnitude < 0.01 || (r[k + 1] - r[k - 2]).magnitude < 0.01 }
        func length(_ k: Int) -> Double { (r[k] - r[k - 3]).magnitude + (r[k + 1] - r[k - 2]).magnitude }
        func turns(_ k: Int) -> Bool {
            style == Style.CURVED &&
                k > 0 &&
                k < r.count - 3 &&
                aligned(k) &&
                aligned(k + 3) &&
                length(k) >= 0.01 &&
                length(k + 3) >= 0.01 &&
                ((r[k] - r[k - 3]).magnitude < 0.01) != ((r[k + 3] - r[k]).magnitude < 0.01)
        }
        // Swift: an edge between a group and its own member ("stray") has no route yet when a flat
        // layout counts crossings; upstream reads undefined from it and adds no segment. Skip it.
        if r.count < 3 { continue }
        var atX = r[0]
        var atY = r[1]
        var k = 3
        while k < r.count {
            let part = (k == 3 ? 1 : 0) | (k == r.count - 3 ? 2 : 0)
            let x0 = atX
            let y0 = atY
            let x1 = r[k]
            let y1 = r[k + 1]
            atX = x1
            atY = y1
            if aligned(k) || style == Style.LINEAR {
                if !turns(k) {
                    add(ei, part, x0, y0, x1, y1)
                    k += 3
                    continue
                }
                // Adjacent corners share a leg, so each gets half.
                let before = turns(k - 3) ? length(k) / 2 : length(k)
                let after = turns(k + 3) ? length(k + 3) / 2 : length(k + 3)
                let ux = (x1 - r[k - 3]) / length(k)
                let uy = (y1 - r[k - 2]) / length(k)
                let vx = (r[k + 3] - x1) / length(k + 3)
                let vy = (r[k + 4] - y1) / length(k + 3)
                let sx = x1 - ux * before
                let sy = y1 - uy * before
                add(ei, part, x0, y0, sx, sy)
                let c1x = x1 - ux * before * (1 - HANDLE)
                let c1y = y1 - uy * before * (1 - HANDLE)
                let c2x = x1 + vx * after * (1 - HANDLE)
                let c2y = y1 + vy * after * (1 - HANDLE)
                atX = x1 + vx * after
                atY = y1 + vy * after
                let turn = part | (k + 3 == r.count - 3 ? 2 : 0)
                var px = sx
                var py = sy
                for i in 1...CORNER_PIECES {
                    let t = Double(i) / Double(CORNER_PIECES)
                    let u = 1 - t
                    let x: Double = u * u * u * sx + 3 * u * u * t * c1x + 3 * u * t * t * c2x + t * t * t * atX
                    let y: Double = u * u * u * sy + 3 * u * u * t * c1y + 3 * u * t * t * c2y + t * t * t * atY
                    add(ei, turn, px, py, x, y)
                    px = x
                    py = y
                }
                k += 3
                continue
            }
            if style == Style.STEPPED {
                let down = r[k + 2] == 0.0
                let mx = down ? x0 : (x0 + x1) / 2
                let my = down ? (y0 + y1) / 2 : y0
                add(ei, part, x0, y0, mx, my)
                add(ei, part, mx, my, down ? x1 : mx, down ? my : y1)
                add(ei, part, down ? x1 : mx, down ? my : y1, x1, y1)
                k += 3
                continue
            }
            // Approximate the rendered S-curve with straight segments.
            let down = r[k + 2] == 0.0
            let c = down ? ease(x1 - x0, y1 - y0) : ease(y1 - y0, x1 - x0)
            var px = x0
            var py = y0
            for i in 1...CURVE_PIECES {
                let t = Double(i) / Double(CURVE_PIECES)
                let u = 1 - t
                let across: Double = t * t * (3 - 2 * t)
                let along: Double = 3 * c * t * u * u + 3 * (1 - c) * t * t * u + t * t * t
                let x = x0 + (x1 - x0) * (down ? across : along)
                let y = y0 + (y1 - y0) * (down ? along : across)
                add(ei, part, px, py, x, y)
                px = x
                py = y
            }
            k += 3
        }
    }
    // Count each pair only in the first band shared by both segments.
    // Swift: count >= 1 whenever bottom > top, so the rounded root is a small finite number.
    let bands = bottom > top ? Int(Js.round(Double(count).squareRoot())) : 1
    let scale = bottom > top ? Double(bands) / (bottom - top) : 0.0
    func bandOf(_ y: Double) -> Int { kotlinToInt(Js.min(Double(bands - 1), ((y - top) * scale).rounded(.down))) }
    var first = [Int](repeating: 0, count: count)
    var bandStart = [Int](repeating: 0, count: bands + 1)
    for p in 0..<count {
        first[p] = bandOf(low[p])
        let last = bandOf(high[p])
        // Swift: stride, as Kotlin's `first[p]..last` is empty when first[p] > last.
        for b in stride(from: first[p], through: last, by: 1) { bandStart[b + 1] += 1 }
    }
    for b in 0..<bands { bandStart[b + 1] += bandStart[b] }
    var fill = Array(bandStart[0..<bands])
    var inBand = [Int](repeating: 0, count: bandStart[bands])
    for p in 0..<count {
        let last = bandOf(high[p])
        for b in stride(from: first[p], through: last, by: 1) {
            inBand[fill[b]] = p
            fill[b] += 1
        }
    }
    // Edges merging into a shared endpoint run do not count as crossings.
    var runs = [Double](repeating: 0.0, count: edges.count * 8)
    func inLine(_ r: [Double], _ a: Int, _ b: Int, _ c: Int) -> Bool {
        ((r[a] - r[b]).magnitude < IN_LINE && (r[a] - r[c]).magnitude < IN_LINE) ||
            ((r[a + 1] - r[b + 1]).magnitude < IN_LINE && (r[a + 1] - r[c + 1]).magnitude < IN_LINE)
    }
    for ei in 0..<edges.count {
        let r = edges[ei].route
        if r.count < 6 { continue }
        var k = 3
        while k + 3 < r.count && inLine(r, 0, k, k + 3) { k += 3 }
        let last = r.count - 3
        var j = last - 3
        while j >= 3 && inLine(r, last, j, j - 3) { j -= 3 }
        let o = ei * 8
        runs[o] = r[0]
        runs[o + 1] = r[1]
        runs[o + 2] = r[k]
        runs[o + 3] = r[k + 1]
        runs[o + 4] = r[j]
        runs[o + 5] = r[j + 1]
        runs[o + 6] = r[last]
        runs[o + 7] = r[last + 1]
    }
    func onRun(_ ei: Int, _ end: Int, _ x: Double, _ y: Double) -> Bool {
        let o = ei * 8 + (end == 1 ? 0 : 4)
        let x0 = runs[o]
        let y0 = runs[o + 1]
        let dx = runs[o + 2] - x0
        let dy = runs[o + 3] - y0
        let length = dx * dx + dy * dy
        let t = length > 0 ? Js.max(0.0, Js.min(1.0, ((x - x0) * dx + (y - y0) * dy) / length)) : 0.0
        return Js.hypotOf(x - x0 - t * dx, y - y0 - t * dy) < IN_LINE
    }
    var total = 0
    for band in 0..<bands {
        let bandEnd = bandStart[band + 1]
        if bandEnd - bandStart[band] > MAX_INSERT {
            StableSort.sort(&inBand, bandStart[band], bandEnd) { p, q in Js.order(Js.or(ax[p] - ax[q], Double(p - q))) }
        } else {
            for i in stride(from: bandStart[band] + 1, to: bandEnd, by: 1) {
                let p = inBand[i]
                var j = i
                while j > bandStart[band] && ax[inBand[j - 1]] > ax[p] {
                    inBand[j] = inBand[j - 1]
                    j -= 1
                }
                inBand[j] = p
            }
        }
        var compared = 0
        for s in stride(from: bandStart[band], to: bandEnd, by: 1) {
            let p = inBand[s]
            let dx = bx[p] - ax[p]
            let dy = by[p] - ay[p]
            let here = first[p] == band
            for t in stride(from: s + 1, to: bandEnd, by: 1) {
                let q = inBand[t]
                compared += 1
                if ax[q] > bx[p] { break }
                if high[q] < low[p] || low[q] > high[p] || owner[p] == owner[q] || (!here && first[q] != band) { continue }
                let d1 = dx * (ay[q] - ay[p]) - dy * (ax[q] - ax[p])
                let d2 = dx * (by[q] - ay[p]) - dy * (bx[q] - ax[p])
                // Treat points on the line as one side to count segment-boundary crossings once.
                if (d1 > 0) == (d2 > 0) { continue }
                let ex = bx[q] - ax[q]
                let ey = by[q] - ay[q]
                let d3 = ex * (ay[p] - ay[q]) - ey * (ax[p] - ax[q])
                let d4 = ex * (by[p] - ay[q]) - ey * (bx[p] - ax[q])
                if (d3 > 0) == (d4 > 0) { continue }
                let ep = edges[owner[p]]
                let eq = edges[owner[q]]
                let at = d3 / (d3 - d4)
                let x = ax[p] + at * dx
                let y = ay[p] + at * dy
                // Exclude fan-in and fan-out at shared nodes.
                func fan(_ v: Int, _ pe: Int, _ qe: Int) -> Bool {
                    ((ends[p] & pe) != 0 && (ends[q] & qe) != 0) ||
                        ((x - nodes[v].x).magnitude < nodes[v].w / 2 + FAN && (y - nodes[v].y).magnitude < nodes[v].h / 2 + FAN) ||
                        (onRun(owner[p], pe, x, y) && onRun(owner[q], qe, x, y))
                }
                if ep.src == eq.src && fan(ep.src, 1, 1) { continue }
                if ep.src == eq.dst && fan(ep.src, 1, 2) { continue }
                if ep.dst == eq.src && fan(ep.dst, 2, 1) { continue }
                if ep.dst == eq.dst && fan(ep.dst, 2, 2) { continue }
                total += 1
            }
        }
        try work.charge(compared + (bandEnd - bandStart[band]))
    }
    return total
}

// Match Mermaid: groups crossed by edges inherit their parent's direction.
package func inheritCrossedDirections(_ nodes: [CNode], _ ends: [[Int]]) {
    // Upstream's ancestor Sets: only looked up and iterated to clear a direction, which does not
    // depend on the order.
    // Swift: each Set comes with the same ancestors in an array, in the order they were added, and
    // the loops below go over the array, so no Set is iterated.
    func ancestors(_ i: Int) -> (list: [Int], set: Set<Int>) {
        var list: [Int] = []
        var set = Set<Int>()
        var p = nodes[i].parent
        while p >= 0 && !set.contains(p) {
            set.insert(p)
            list.append(p)
            p = nodes[p].parent
        }
        return (list, set)
    }
    for pair in ends {
        let src = pair[0]
        let dst = pair[1]
        if src < 0 || dst < 0 || src == dst { continue }
        let a = ancestors(src)
        let b = ancestors(dst)
        for g in a.list { if !b.set.contains(g) { nodes[g].dir = nil } }
        for g in b.list { if !a.set.contains(g) { nodes[g].dir = nil } }
    }
}

package func shiftLayout(_ nodes: [CNode], _ edges: [CEdge], _ ox: Double, _ oy: Double) {
    for c in nodes {
        c.x += ox
        c.y += oy
    }
    for e in edges {
        var k = 0
        while k < e.route.count {
            e.route[k] += ox
            e.route[k + 1] += oy
            k += 3
        }
        e.labelX += ox
        e.labelY += oy
    }
}

package func cnode(_ w: Double, _ h: Double, _ parent: Int = -1) -> CNode { CNode(w, h, parent) }

private func startSide(_ dir: Dir) -> Int {
    dir == .TB ? Side.TOP : dir == .BT ? Side.BOTTOM : dir == .LR ? Side.LEFT : Side.RIGHT
}

private func opposite(_ side: Int) -> Int { (side + 2) & 3 }

private final class Built {
    let lnodes: [LNode]
    let ledges: [LEdge]
    let dummies: [Int]

    init(_ lnodes: [LNode], _ ledges: [LEdge], _ dummies: [Int]) {
        self.lnodes = lnodes
        self.ledges = ledges
        self.dummies = dummies
    }
}

private final class Laid {
    let given: [Double]
    let lnodes: [LNode]
    let ledges: [LEdge]
    let size: LayeredResult

    init(_ given: [Double], _ lnodes: [LNode], _ ledges: [LEdge], _ size: LayeredResult) {
        self.given = given
        self.lnodes = lnodes
        self.ledges = ledges
        self.size = size
    }
}

// Lays out a graph whose nodes may be nested in groups. Each group is laid out on its own,
// in its own direction, and then placed in its parent as a single box. An edge that crosses
// a group's border passes through a port on the side facing its other end.
package func compoundLayout(_ nodes: [CNode], _ edges: [CEdge], _ rootDir: Dir, _ opt: LayeredOptions, _ work: Work) throws(Stopped)
    -> CompoundResult
{
    let n = nodes.count
    try work.charge(n + edges.count)
    var levelOf: [Int: Level] = [:] // looked up only
    var order: [Level] = []
    func makeLevel(_ id: Int, _ dir: Dir) -> Level {
        let level = Level(id, dir)
        levelOf[id] = level
        return level
    }
    let root = makeLevel(-1, rootDir)
    // Swift: `levelOf[id]!` without a force unwrap. Every id looked up is a level made above (the root
    // or a group), so the fallback to the root is never used.
    func levelAt(_ id: Int) -> Level { levelOf[id] ?? root }

    var children: [IntBox] = []
    children.reserveCapacity(n)
    for _ in 0..<n { children.append(IntBox()) }
    let rootItems = IntBox()
    for i in 0..<n {
        let p = nodes[i].parent
        if p >= 0 && p < n && p != i && nodes[p].isGroup {
            children[p].a.append(i)
        } else {
            nodes[i].parent = -1
            rootItems.a.append(i)
        }
    }
    root.items = rootItems
    order.append(root)
    var depth = [Int](repeating: 0, count: n)
    var placed = [Bool](repeating: false, count: n)
    func descend(_ from: Int) {
        var q = from
        while q < order.count {
            let level = order[q]
            for t in 0..<level.items.a.count {
                let item = level.items.a[t]
                placed[item] = true
                depth[item] = level.id < 0 ? 0 : depth[level.id] + 1
                if nodes[item].isGroup {
                    let child = makeLevel(item, nodes[item].dir ?? level.dir)
                    child.items = children[item]
                    order.append(child)
                }
            }
            q += 1
        }
    }
    descend(0)
    // Groups that contain each other are unreachable from the root; lift them out.
    for i in 0..<n {
        if placed[i] { continue }
        let former = nodes[i].parent
        let kept = IntBox()
        let old = children[former]
        for t in 0..<old.a.count { if old.a[t] != i { kept.a.append(old.a[t]) } }
        children[former] = kept
        nodes[i].parent = -1
        root.items.a.append(i)
        placed[i] = true
        depth[i] = 0
        if nodes[i].isGroup {
            let from = order.count
            let child = makeLevel(i, nodes[i].dir ?? rootDir)
            child.items = children[i]
            order.append(child)
            descend(from)
        }
    }

    for q in stride(from: order.count - 1, through: 1, by: -1) {
        let level = order[q]
        var seq = Double.infinity
        for t in 0..<level.items.a.count {
            let item = level.items.a[t]
            if nodes[item].seq < seq { seq = nodes[item].seq }
        }
        if seq != Double.infinity { nodes[level.id].seq = seq }
    }
    for level in order { StableSort.sort(&level.items.a) { a, b in Js.order(Js.or(nodes[a].seq - nodes[b].seq, Double(a - b))) } }

    // Every group border an edge crosses costs a port. Past the budget, an edge is drawn between
    // the groups that hold its ends, at the level they share.
    var ports = 0
    for e in edges {
        var a = e.src
        var b = e.dst
        var crossed = 0
        while depth[a] > depth[b] {
            a = nodes[a].parent
            crossed += 1
        }
        while depth[b] > depth[a] {
            b = nodes[b].parent
            crossed += 1
        }
        while a != b && nodes[a].parent != nodes[b].parent {
            a = nodes[a].parent
            b = nodes[b].parent
            crossed += 2
        }
        if a == b { continue }
        if ports + crossed > MAX_PORTS {
            e.src = a
            e.dst = b
        } else {
            ports += crossed
        }
    }

    var loops: [Int] = []
    var stray: [Int] = []
    for ei in 0..<edges.count {
        let e = edges[ei]
        e.route = []
        if e.src == e.dst {
            loops.append(ei)
            continue
        }
        var a = e.src
        var b = e.dst
        var aPath: [Int] = []
        var bPath: [Int] = []
        while depth[a] > depth[b] {
            aPath.append(a)
            a = nodes[a].parent
        }
        while depth[b] > depth[a] {
            bPath.append(b)
            b = nodes[b].parent
        }
        if a == b {
            stray.append(ei)
            continue
        }
        while nodes[a].parent != nodes[b].parent {
            aPath.append(a)
            bPath.append(b)
            a = nodes[a].parent
            b = nodes[b].parent
        }
        levelAt(nodes[a].parent).edges.append(LevelEdge(ei, a, b))
        for pass in 0..<2 {
            let path = pass == 0 ? aPath : bPath
            let out = pass == 0
            for t in 0..<path.count {
                let inner = path[t]
                let level = levelAt(nodes[inner].parent)
                let port = PortEdge(ei, inner, out)
                level.ports.append(port)
                level.portOf[ei * 2 + (out ? 0 : 1)] = port
            }
        }
    }

    var local = [Int](repeating: 0, count: n)
    func endpointBelow(_ item: Int, _ e: CEdge, _ out: Bool) -> Bool { (out ? e.src : e.dst) != item }

    // Use a flat layout to coordinate node and port order across groups (filled in below; `build`
    // reads them).
    var key = [Double](repeating: Double.nan, count: n)
    var keyed = false
    var flatCrossings = 0
    var farHint: ((Level, PortEdge) -> Double)? = nil

    func build(_ level: Level, _ sized: Bool) -> Built {
        let vertical = level.dir == .TB || level.dir == .BT
        let start = startSide(level.dir)
        var lnodes: [LNode] = []
        var ledges: [LEdge] = []
        for i in 0..<level.items.a.count {
            let item = level.items.a[i]
            local[item] = i
            let node = nodes[item]
            let ln = sized ? lnode(vertical ? node.w : node.h, vertical ? node.h : node.w) : lnode(0.0, 0.0)
            ln.span = node.isGroup ? Js.min(node.span, ln.w - 2 * node.padX) : node.span
            ln.key = keyed ? key[item] : Double.nan
            lnodes.append(ln)
        }
        func held(_ item: Int, _ ei: Int, _ out: Bool) -> Bool { nodes[item].isGroup && endpointBelow(item, edges[ei], out) }
        func offset(_ item: Int, _ ei: Int, _ out: Bool) -> Double {
            if !sized || !nodes[item].isGroup || !endpointBelow(item, edges[ei], out) { return 0.0 }
            let port = levelAt(item).port(ei * 2 + (out ? 0 : 1))
            return vertical ? port.px - nodes[item].w / 2 : port.py - nodes[item].h / 2
        }
        for le in level.edges {
            let e = edges[le.e]
            let edge = ledge(local[le.a], local[le.b], e.minlen)
            edge.startMark = e.startMark && le.a == e.src
            if sized {
                edge.labelW = vertical ? e.labelW : e.labelH
                edge.labelH = vertical ? e.labelH : e.labelW
                edge.tailDx = offset(le.a, le.e, true)
                edge.headDx = offset(le.b, le.e, false)
                edge.tailFixed = held(le.a, le.e, true)
                edge.headFixed = held(le.b, le.e, false)
            }
            ledges.append(edge)
        }
        var dummies = [Int](repeating: -1, count: level.ports.count)
        for i in 0..<level.ports.count {
            let port = level.ports[i]
            if port.side == start || port.side == opposite(start) {
                let d = lnodes.count
                let ln = lnode(0.0, 0.0, port.side == start ? Kind.START_PORT : Kind.END_PORT)
                ln.key = keyed ? key[port.out ? edges[port.e].dst : edges[port.e].src] : Double.nan
                let hint = farHint
                if port.hint.isNaN && keyed, let hint { ln.hint = hint(level, port) } else { ln.hint = port.hint }
                lnodes.append(ln)
                dummies[i] = d
                let edge = port.out ? ledge(local[port.inner], d) : ledge(d, local[port.inner])
                if port.out {
                    edge.startMark = edges[port.e].startMark && port.inner == edges[port.e].src
                    edge.tailDx = offset(port.inner, port.e, true)
                    edge.tailFixed = held(port.inner, port.e, true)
                } else {
                    edge.headDx = offset(port.inner, port.e, false)
                    edge.headFixed = held(port.inner, port.e, false)
                }
                ledges.append(edge)
            } else {
                lnodes[local[port.inner]].pin = port.side == Side.TOP || port.side == Side.LEFT ? -1 : 1
            }
        }
        return Built(lnodes, ledges, dummies)
    }

    let ordered = ports > 1 && ports <= MAX_ORDERED_PORTS && edges.count <= MAX_ORDERED_EDGES

    var flat = order.count > 1 && ordered
    for level in order { if level.dir != rootDir { flat = false } }
    if flat {
        let vertical = rootDir == .TB || rootDir == .BT
        var leaf = [Int](repeating: -1, count: n)
        var group = [Int](repeating: -1, count: n)
        var flatNodes: [LNode] = []
        var of: [Int] = []
        var parent: [Int] = []
        for i in 0..<n {
            if !nodes[i].isGroup { continue }
            group[i] = parent.count
            parent.append(-1)
        }
        for i in 0..<n {
            let p = nodes[i].parent
            if nodes[i].isGroup {
                parent[group[i]] = p >= 0 ? group[p] : -1
            } else {
                leaf[i] = flatNodes.count
                flatNodes.append(lnode(vertical ? nodes[i].w : nodes[i].h, vertical ? nodes[i].h : nodes[i].w))
                of.append(p >= 0 ? group[p] : -1)
            }
        }
        var flatEdges: [LEdge] = []
        var ledgeOf = [Int](repeating: -1, count: edges.count)
        for ei in 0..<edges.count {
            let e = edges[ei]
            if e.src == e.dst || leaf[e.src] < 0 || leaf[e.dst] < 0 { continue }
            ledgeOf[ei] = flatEdges.count
            flatEdges.append(ledge(leaf[e.src], leaf[e.dst], e.minlen, vertical ? e.labelW : e.labelH, vertical ? e.labelH : e.labelW))
        }
        let flatLayout = try layered(flatNodes, flatEdges, opt.withGroups(LayeredGroups(of, parent), true), work)
        flatCrossings = Swift.min(flatLayout.crossings ?? 0, flatLayout.declared ?? 0)
        var sum = [Double](repeating: 0.0, count: n)
        var count = [Int](repeating: 0, count: n)
        // Last rank occupied by each group.
        var last = [Int](repeating: -1, count: n)
        for i in 0..<n {
            if leaf[i] < 0 { continue }
            key[i] = flatNodes[leaf[i]].x
            var p = nodes[i].parent
            while p >= 0 {
                sum[p] += key[i]
                count[p] += 1
                last[p] = Swift.max(last[p], flatNodes[leaf[i]].rank)
                p = nodes[p].parent
            }
        }
        for i in 0..<n { if count[i] > 0 { key[i] = sum[i] / Double(count[i]) } }
        // Order outgoing ports at the group's last rank; break ties using the next rank.
        farHint = { (level: Level, port: PortEdge) -> Double in
            let le = ledgeOf[port.e]
            if le < 0 || level.id < 0 || !port.out || port.side != opposite(startSide(level.dir)) {
                return Double.nan
            } else {
                let points = flatEdges[le].points
                var inside = key[edges[port.e].src]
                var outside = 0.0
                var k = 0
                while k < points.count {
                    if points[k] == Double(last[level.id]) { inside = points[k + 1] }
                    if points[k] == Double(last[level.id] + 1) { outside = points[k + 1] }
                    k += 2
                }
                return inside + outside * 1e-6
            }
        }
    }

    // Reuse unchanged levels across layout attempts.
    var laid: [Int: [Laid]] = [:] // looked up only
    func layOut(_ level: Level, _ lnodes: [LNode], _ ledges: [LEdge]) throws(Stopped) -> Laid {
        if !ordered { return Laid([], lnodes, ledges, try layered(lnodes, ledges, opt, work)) }
        var given: [Double] = []
        for ln in lnodes {
            given.append(ln.w)
            given.append(ln.h)
            given.append(Double(ln.kind))
            given.append(Double(ln.pin))
            given.append(ln.hint)
            given.append(ln.key)
            given.append(ln.span)
        }
        for le in ledges {
            given.append(Double(le.tail))
            given.append(Double(le.head))
            given.append(Double(le.minlen))
            given.append(le.labelW)
            given.append(le.labelH)
            given.append(le.tailDx)
            given.append(le.headDx)
            given.append(le.tailFixed ? 1.0 : 0.0)
            given.append(le.headFixed ? 1.0 : 0.0)
            given.append(le.startMark ? 1.0 : 0.0)
        }
        // Swift: upstream makes the list on first use; a missing list is an empty one here.
        var past = laid[level.id] ?? []
        for p in past {
            var same = p.given.count == given.count
            var i = 0
            while same && i < given.count {
                same = Js.same(p.given[i], given[i])
                i += 1
            }
            if same { return p }
        }
        let done = Laid(given, lnodes, ledges, try layered(lnodes, ledges, opt, work))
        past.append(done)
        // Swift: `past` is a copy of the cached list, so the grown list is written back.
        laid[level.id] = past
        return done
    }

    var total = CompoundResult(0.0, 0.0)
    func place() throws(Stopped) {
        try work.charge(n + edges.count)
        // Rank parents first to determine which group sides edges cross.
        for level in order {
            for port in level.ports {
                if nodes[port.inner].isGroup && endpointBelow(port.inner, edges[port.e], port.out) {
                    levelAt(port.inner).port(port.e * 2 + (port.out ? 0 : 1)).side = port.side
                }
            }
            if level.edges.count == 0 { continue }
            var needed = false
            for le in level.edges {
                let e = edges[le.e]
                if (nodes[le.a].isGroup && e.src != le.a) || (nodes[le.b].isGroup && e.dst != le.b) { needed = true }
            }
            if !needed { continue }
            let unsized = build(level, false)
            orient(unsized.lnodes, unsized.ledges)
            rank(unsized.lnodes, unsized.ledges, 1)
            let start = startSide(level.dir)
            for i in 0..<level.edges.count {
                let le = level.edges[i]
                let e = edges[le.e]
                let aAbove = !unsized.ledges[i].reversed
                if nodes[le.a].isGroup && e.src != le.a {
                    levelAt(le.a).port(le.e * 2).side = aAbove ? opposite(start) : start
                }
                if nodes[le.b].isGroup && e.dst != le.b {
                    levelAt(le.b).port(le.e * 2 + 1).side = aAbove ? start : opposite(start)
                }
            }
        }

        // Lay out children first so their sizes are known.
        for q in stride(from: order.count - 1, through: 0, by: -1) {
            let level = order[q]
            let group = level.id >= 0 ? nodes[level.id] : nil
            let vertical = level.dir == .TB || level.dir == .BT
            let flip = level.dir == .BT || level.dir == .RL
            let built = build(level, true)
            let done = try layOut(level, built.lnodes, built.ledges)
            let lnodes = done.lnodes
            let ledges = done.ledges
            let size = done.size
            let dummies = built.dummies
            let contentW = vertical ? size.width : size.height
            let contentH = vertical ? size.height : size.width
            let padX = group?.padX ?? 0.0
            let padTop = group?.padTop ?? 0.0
            let boxW = Js.max(contentW + 2 * padX, group?.minW ?? 0.0)
            let boxH = contentH + padTop + (group?.padBottom ?? 0.0)
            let offX = (boxW - contentW) / 2
            let offY = padTop
            func tx(_ lx: Double, _ ly: Double) -> Double { offX + (vertical ? lx : flip ? size.height - ly : ly) }
            func ty(_ lx: Double, _ ly: Double) -> Double { offY + (vertical ? (flip ? size.height - ly : ly) : lx) }
            let axis = vertical ? 0.0 : 1.0
            func convert(_ points: [Double]) -> [Double] {
                var out: [Double] = []
                out.reserveCapacity(points.count / 2 * 3 + 3)
                var i = 0
                while i < points.count {
                    out.append(tx(points[i], points[i + 1]))
                    out.append(ty(points[i], points[i + 1]))
                    out.append(axis)
                    i += 2
                }
                return out
            }

            for i in 0..<level.items.a.count {
                let item = level.items.a[i]
                nodes[item].x = tx(lnodes[i].x, lnodes[i].y)
                nodes[item].y = ty(lnodes[i].x, lnodes[i].y)
            }
            for i in 0..<level.edges.count {
                let le = level.edges[i]
                let edge = ledges[i]
                level.routes[le.e] = convert(edge.points)
                let e = edges[le.e]
                if e.labelW > 0 {
                    e.labelX = tx(edge.labelX, edge.labelY)
                    e.labelY = ty(edge.labelX, edge.labelY)
                }
            }
            var k = level.edges.count
            for i in 0..<level.ports.count {
                let port = level.ports[i]
                let item = nodes[port.inner]
                if dummies[i] >= 0 {
                    var route = convert(ledges[k].points)
                    k += 1
                    let at = port.out ? route.count - 3 : 0
                    var bx = route[at]
                    var by = route[at + 1]
                    if port.side == Side.TOP {
                        by = 0.0
                    } else if port.side == Side.BOTTOM {
                        by = boxH
                    } else if port.side == Side.LEFT {
                        bx = 0.0
                    } else {
                        bx = boxW
                    }
                    port.px = bx
                    port.py = by
                    if port.out {
                        route.append(bx)
                        route.append(by)
                        route.append(axis)
                        port.route = route
                    } else {
                        // `route.unshift(bx, by, axis)`.
                        var withStart = [Double](repeating: 0.0, count: route.count + 3)
                        withStart[0] = bx
                        withStart[1] = by
                        withStart[2] = axis
                        for t in 0..<route.count { withStart[t + 3] = route[t] }
                        port.route = withStart
                    }
                    continue
                }
                var ix = item.x
                var iy = item.y
                if item.isGroup && endpointBelow(port.inner, edges[port.e], port.out) {
                    let inner = levelAt(port.inner).port(port.e * 2 + (port.out ? 0 : 1))
                    ix += inner.px - item.w / 2
                    iy += inner.py - item.h / 2
                } else if port.side == Side.TOP {
                    iy -= item.h / 2
                } else if port.side == Side.BOTTOM {
                    iy += item.h / 2
                } else if port.side == Side.LEFT {
                    ix -= item.w / 2
                } else {
                    ix += item.w / 2
                }
                var bx = ix
                var by = iy
                if port.side == Side.TOP {
                    by = 0.0
                } else if port.side == Side.BOTTOM {
                    by = boxH
                } else if port.side == Side.LEFT {
                    bx = 0.0
                } else {
                    bx = boxW
                }
                let a = port.side == Side.TOP || port.side == Side.BOTTOM ? 0.0 : 1.0
                port.px = bx
                port.py = by
                port.route = port.out ? [ix, iy, a, bx, by, a] : [bx, by, a, ix, iy, a]
            }

            if let group {
                group.w = boxW
                group.h = boxH
            } else {
                total = CompoundResult(boxW, boxH)
            }
        }

        for level in order {
            let ox = level.x
            let oy = level.y
            for t in 0..<level.items.a.count {
                let item = level.items.a[t]
                let node = nodes[item]
                node.x += ox
                node.y += oy
                if node.isGroup {
                    let child = levelAt(item)
                    child.x = node.x - node.w / 2
                    child.y = node.y - node.h / 2
                }
            }
        }

        func append(_ route: inout [Double], _ part: [Double], _ ox: Double, _ oy: Double) {
            var i = 0
            while i < part.count {
                let x = part[i] + ox
                let y = part[i + 1] + oy
                let len = route.count
                if len >= 3 && (route[len - 3] - x).magnitude < 0.01 && (route[len - 2] - y).magnitude < 0.01 {
                    i += 3
                    continue
                }
                route.append(x)
                route.append(y)
                route.append(part[i + 2])
                i += 3
            }
        }

        for level in order {
            for le in level.edges {
                let e = edges[le.e]
                var route: [Double] = []
                var outward: [Level] = []
                var item = e.src
                while nodes[item].parent != level.id {
                    outward.append(levelAt(nodes[item].parent))
                    item = nodes[item].parent
                }
                for lv in outward { append(&route, lv.port(le.e * 2).route, lv.x, lv.y) }
                append(&route, (level.routes[le.e] ?? []), level.x, level.y)
                var inward: [Level] = []
                item = e.dst
                while nodes[item].parent != level.id {
                    inward.append(levelAt(nodes[item].parent))
                    item = nodes[item].parent
                }
                for i in stride(from: inward.count - 1, through: 0, by: -1) {
                    append(&route, inward[i].port(le.e * 2 + 1).route, inward[i].x, inward[i].y)
                }
                e.route = route
                if e.labelW > 0 {
                    e.labelX += level.x
                    e.labelY += level.y
                }
            }
        }
    }
    // The flat layout ignores group boxes, so independent ordering may yield fewer crossings.
    let style = styleOf(opt)
    keyed = flat
    try place()
    var crossings = -1
    if flat {
        crossings = try routeCrossings(nodes, edges, style, work)
        if Double(crossings) > Double(flatCrossings) * FLAT_SLACK + FLAT_SPARE {
            let first = snapshot(nodes, edges, order, total)
            keyed = false
            try place()
            let own = try routeCrossings(nodes, edges, style, work)
            if own >= crossings {
                keyed = true
                total = restore(first, nodes, edges, order)
            } else {
                crossings = own
            }
        }
    }

    // Refine port order using routes outside each group. Skip this if independent ordering won;
    // it rarely helps enough to justify another layout.
    if keyed == flat && ordered {
        var again = false
        for level in order {
            if level.id < 0 { continue }
            let box = nodes[level.id]
            let vertical = level.dir == .TB || level.dir == .BT
            let end = opposite(startSide(level.dir))
            // Upstream's `seen` pairs: where each port is along the border, and its hint.
            var seenAt: [Double] = []
            var seenHint: [Double] = []
            for port in level.ports {
                if port.side != end { continue }
                // Skip the straight run out of the port to find where the edge turns.
                let route = edges[port.e].route
                let bx = level.x + port.px
                let by = level.y + port.py
                var at = -1
                var k = 0
                while k < route.count && (at < 0 || port.out) {
                    if (route[k] - bx).magnitude < 0.01 && (route[k + 1] - by).magnitude < 0.01 { at = k }
                    k += 3
                }
                if at < 0 { continue }
                let a = vertical ? 0 : 1
                var next = port.out ? at + 3 : at - 3
                while next >= 0 && next < route.count && (route[next + a] - route[at + a]).magnitude < IN_LINE { next += port.out ? 3 : -3 }
                if next < 0 || next >= route.count { continue }
                port.hint = route[next + a] - (vertical ? box.x - box.w / 2 : box.y - box.h / 2)
                seenAt.append(vertical ? port.px : port.py)
                seenHint.append(port.hint)
            }
            var seen = Array(0..<seenAt.count)
            StableSort.sort(&seen, 0, seen.count) { p, q in Js.order(seenAt[p] - seenAt[q]) }
            for i in stride(from: 1, to: seen.count, by: 1) { if seenHint[seen[i - 1]] > seenHint[seen[i]] { again = true } }
        }
        if again {
            let before = try crossings >= 0 ? crossings : routeCrossings(nodes, edges, style, work)
            let first = before > 0 ? snapshot(nodes, edges, order, total) : nil
            if let first {
                try place()
                if try routeCrossings(nodes, edges, style, work) >= before { total = restore(first, nodes, edges, order) }
            }
        }
    }

    for t in 0..<stray.count {
        let e = edges[stray[t]]
        let a = nodes[e.src]
        let b = nodes[e.dst]
        e.route = [a.x, a.y, 0.0, b.x, b.y, 0.0]
        e.labelX = (a.x + b.x) / 2
        e.labelY = (a.y + b.y) / 2
    }
    for t in 0..<loops.count {
        let e = edges[loops[t]]
        let node = nodes[e.src]
        e.labelX = node.x + node.w / 2 + 28 + e.labelW / 2
        e.labelY = node.y
    }

    return total
}
