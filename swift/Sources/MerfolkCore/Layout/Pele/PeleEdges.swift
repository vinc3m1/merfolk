// Ported from obsidianmd/pele@3a2f075 (1.13.0), src/svg/edges.ts: the route geometry only
// (`sideReach`, `routePath`, `markerTrim`, `written`, `loopPath`). Copyright (c) 2026 kepano. MIT License; the
// full notice is in THIRD_PARTY_NOTICES.md.
//
// Internal. Upstream builds an SVG path string; this port returns the same path as commands and
// full-precision numbers ([EdgePath]), and the scene decides how to round them. [written] gives
// the value upstream's SVG would hold. Markers, casings and labels stay in the scene builder.
// One difference with effect, merfolk's own: in `routePath`, a `stepBefore` step out of the first
// point and a `stepAfter` step into the last turn short of the node (see there). Other curves
// are upstream's.
// Port changes line by line to PeleEdges.kt.
//
// Swift notes: the lists upstream grows in place (`xs`, `ys`, `axes`) are local `var` arrays, and
// `insert` takes them `inout`; `unit` writes its pair into an `inout` array. Swift cannot default a
// parameter from another one, so `routePath`'s two reaches are optionals that default inside.

package let ARROW: Double = 8.0

// The most a corner is rounded by in a stepped route.
private let CORNER = 12.0

// How far the handles of a wide turn reach along its two legs. A little more than a circle's,
// which makes the turn fuller.
private let HANDLE = 0.62

// How far an edge runs straight before a marker at its end, where it has the room.
package let LEAD: Double = 6.0

/// Path commands, by upstream's token codes: the SVG letter's character code.
package enum PathOp {
    package static let MOVE: Int = 77 // M x y
    package static let LINE: Int = 76 // L x y
    package static let CUBIC: Int = 67 // C x1 y1 x2 y2 x y
    package static let QUAD: Int = 81 // Q x1 y1 x y
}

/// Upstream's `EdgePath` without the string: [ops] holds one [PathOp] per command, and [args] their
/// numbers in order (2 for M and L, 6 for C, 4 for Q). The ends and their directions are as upstream.
package final class EdgePath {
    package let ops: [Int]
    package let args: [Double]
    package let sx: Double
    package let sy: Double
    package let sdx: Double
    package let sdy: Double
    package let ex: Double
    package let ey: Double
    package let edx: Double
    package let edy: Double

    package init(
        _ ops: [Int],
        _ args: [Double],
        _ sx: Double,
        _ sy: Double,
        _ sdx: Double,
        _ sdy: Double,
        _ ex: Double,
        _ ey: Double,
        _ edx: Double,
        _ edy: Double,
    ) {
        self.ops = ops
        self.args = args
        self.sx = sx
        self.sy = sy
        self.sdx = sdx
        self.sdy = sdy
        self.ex = ex
        self.ey = ey
        self.edx = edx
        self.edy = edy
    }
}

// How far from each side of each node the edges that meet it start to turn: as far as the
// largest marker there needs, for every edge on the side, so that none turns sooner than its
// neighbour and crosses it. `add` takes a node, the side of it, and the marker of an end there.
package final class SideReach {
    private var reach = [Int: Double]() // looked up only

    package func add(_ node: Int, _ side: Int, _ type: String) {
        let trim = markerTrim(type)
        if side >= 0 && trim > 0 && trim + LEAD > (reach[node * 4 + side] ?? 0.0) { reach[node * 4 + side] = trim + LEAD }
    }

    package func of(_ node: Int, _ side: Int) -> Double { side >= 0 ? (reach[node * 4 + side] ?? 0.0) : 0.0 }
}

package func sideReach() -> SideReach { SideReach() }

// Builds the path for a route of x, y, axis triples, trimming both ends to leave room for markers.
// Between two points that are not in line, a route is one S that leaves and arrives along the
// flow, or a step in a stepped route. Where the route itself turns a corner, a stepped route
// rounds it a little, and any other but a linear one turns as widely as it can: the turn takes
// the whole of a leg that ends at a node and half of a leg it shares with the next turn.
// `startReach` and `endReach` say how far from its nodes the edge starts to turn, where the
// other edges on the same side of a node need it to; by default, far enough to clear its own marker.
package func routePath(
    _ route: [Double],
    _ curve: String?,
    _ startTrim: Double,
    _ endTrim: Double,
    startReach: Double? = nil,
    endReach: Double? = nil,
) -> EdgePath {
    // Swift: a default cannot read another parameter, so nil stands for the Kotlin default.
    let startReach = startReach ?? (startTrim > 0 ? startTrim + LEAD : 0.0)
    let endReach = endReach ?? (endTrim > 0 ? endTrim + LEAD : 0.0)
    let linear = curve == "linear"
    let stepped = curve == "step" || curve == "stepBefore" || curve == "stepAfter"
    var xs = [Double]()
    var ys = [Double]()
    var axes = [Double]()
    func near(_ ax: Double, _ ay: Double, _ bx: Double, _ by: Double) -> Bool { abs(ax - bx) < 0.01 && abs(ay - by) < 0.01 }
    var r = 0
    while r < route.count {
        let x = route[r]
        let y = route[r + 1]
        let axis = route[r + 2]
        let last = xs.count - 1
        // A stepped route turns at right angles where a smooth one would curve.
        if stepped && last >= 0 && abs(x - xs[last]) >= 0.01 && abs(y - ys[last]) >= 0.01 {
            let px = xs[last]
            let py = ys[last]
            var my = curve == "stepBefore" ? py : curve == "stepAfter" ? y : (py + y) / 2
            var mx = curve == "stepBefore" ? px : curve == "stepAfter" ? x : (px + x) / 2
            // merfolk's: upstream turns right at the node, which lays the first or last leg (and its
            // marker) along the node's side. A step out of the first point or into the last turns
            // as far from the node as its marker needs, plus a corner, so the edge leaves and meets
            // its nodes along the flow.
            if curve == "stepBefore" && last == 0 {
                my = py + Js.sign(y - py) * Js.min(abs(y - py) / 2, startReach + CORNER)
                mx = px + Js.sign(x - px) * Js.min(abs(x - px) / 2, startReach + CORNER)
            } else if curve == "stepAfter" && r == route.count - 3 {
                my = y - Js.sign(y - py) * Js.min(abs(y - py) / 2, endReach + CORNER)
                mx = x - Js.sign(x - px) * Js.min(abs(x - px) / 2, endReach + CORNER)
            }
            let turns = axis == 0.0 ? [px, my, x, my] : [mx, py, mx, y]
            var k = 0
            while k < 4 {
                if !(near(turns[k], turns[k + 1], px, py) || near(turns[k], turns[k + 1], x, y)) {
                    xs.append(turns[k])
                    ys.append(turns[k + 1])
                    axes.append(axis)
                }
                k += 2
            }
        }
        xs.append(x)
        ys.append(y)
        axes.append(axis)
        r += 3
    }
    var last = xs.count - 1
    func aligned(_ i: Int) -> Bool { abs(xs[i] - xs[i - 1]) < 0.01 || abs(ys[i] - ys[i - 1]) < 0.01 }
    func straight(_ i: Int) -> Bool { linear || aligned(i) }
    // The way the route heads from point i to point j: along the flow where an S joins them.
    // Upstream returns the pair; here it goes into `out`.
    func unit(_ i: Int, _ j: Int, _ axis: Double, _ out: inout [Double]) {
        if !straight(Swift.max(i, j)) {
            if axis == 0.0 {
                out[0] = 0.0
                out[1] = Js.or(Js.sign(ys[j] - ys[i]), 1.0)
            } else {
                out[0] = Js.or(Js.sign(xs[j] - xs[i]), 1.0)
                out[1] = 0.0
            }
            return
        }
        let dx = xs[j] - xs[i]
        let dy = ys[j] - ys[i]
        let len = Js.or(Js.hypotOf(dx, dy), 1.0)
        out[0] = dx / len
        out[1] = dy / len
    }
    var u = [Double](repeating: 0.0, count: 2)
    unit(0, 1, axes[1], &u)
    let sdx = u[0]
    let sdy = u[1]
    unit(last - 1, last, axes[last], &u)
    let edx = u[0]
    let edy = u[1]
    let sx = xs[0]
    let sy = ys[0]
    let ex = xs[last]
    let ey = ys[last]
    xs[0] = xs[0] + sdx * startTrim
    ys[0] = ys[0] + sdy * startTrim
    xs[last] = xs[last] - edx * endTrim
    ys[last] = ys[last] - edy * endTrim
    func length(_ i: Int) -> Double { abs(xs[i] - xs[i - 1]) + abs(ys[i] - ys[i - 1]) }
    // Whether the route turns a corner at point i, from running one way to running the other.
    func turns(_ i: Int) -> Bool {
        !linear && i > 0 && i < last && aligned(i) && aligned(i + 1) && length(i) >= 0.01 && length(i + 1) >= 0.01 &&
            (abs(xs[i] - xs[i - 1]) < 0.01) != (abs(xs[i + 1] - xs[i]) < 0.01)
    }
    // An edge that curves into a marker runs straight for a little way first, where it has the
    // room, so that the marker does not sit on the bend.
    func along(_ i: Int, _ ux: Double, _ uy: Double) -> Double { abs(xs[i] - xs[i - 1]) * abs(ux) + abs(ys[i] - ys[i - 1]) * abs(uy) }
    // Of the way from the end of a run to where it turns, the part that makes up for a larger
    // marker beside this one is kept where it can be, and the rest is at most a quarter of what
    // is left, so that ends on one side of a node turn equally far from it.
    func lead(_ reach: Double, _ trim: Double, _ run: Double) -> Double {
        let room = Js.min(Js.max(0.0, reach - LEAD - trim), run / 4)
        return room + Js.min(reach - trim - room, (run - room) / 4)
    }
    let arrives = endReach > endTrim && (!straight(last) || turns(last - 1)) ? lead(endReach, endTrim, along(last, edx, edy)) : 0.0
    let leaves = startReach > startTrim && (!straight(1) || turns(1)) ? lead(startReach, startTrim, along(1, sdx, sdy)) : 0.0
    if arrives >= 1 {
        insert(&xs, last, xs[last] - edx * arrives)
        insert(&ys, last, ys[last] - edy * arrives)
        insert(&axes, last, axes[last])
        last += 1
    }
    if leaves >= 1 {
        insert(&xs, 1, xs[0] + sdx * leaves)
        insert(&ys, 1, ys[0] + sdy * leaves)
        insert(&axes, 1, axes[1])
        last += 1
    }

    var ops = [Int]()
    var args = [Double]()
    ops.append(PathOp.MOVE)
    args.append(xs[0])
    args.append(ys[0])
    var atX = xs[0]
    var atY = ys[0]
    func lineTo(_ x: Double, _ y: Double) {
        if near(x, y, atX, atY) { return }
        ops.append(PathOp.LINE)
        args.append(x)
        args.append(y)
        atX = x
        atY = y
    }
    var v = [Double](repeating: 0.0, count: 2)
    // Swift: a stride, since `1...last` traps where Kotlin's `1..last` would be empty.
    for i in stride(from: 1, through: last, by: 1) {
        let x = xs[i]
        let y = ys[i]
        if !straight(i) {
            let down = axes[i] == 0.0
            let alongBy = down ? y - atY : x - atX
            let k = abs(alongBy) * ease(down ? x - atX : y - atY, alongBy)
            let ux = down ? 0.0 : Js.sign(alongBy) * k
            let uy = down ? Js.sign(alongBy) * k : 0.0
            ops.append(PathOp.CUBIC)
            args.append(atX + ux)
            args.append(atY + uy)
            args.append(x - ux)
            args.append(y - uy)
            args.append(x)
            args.append(y)
            atX = x
            atY = y
            continue
        }
        if !turns(i) {
            // A point part of the way along one straight run adds nothing to the path.
            if i < last && aligned(i) && aligned(i + 1) && (x - xs[i - 1]) * (xs[i + 1] - x) + (y - ys[i - 1]) * (ys[i + 1] - y) > 0 { continue }
            lineTo(x, y)
            continue
        }
        // How much of the leg before the turn and of the leg after it the turn takes: all of one
        // that ends at a node, short of the straight run into a marker, and half of one it shares.
        var before = turns(i - 1) ? length(i) / 2 : length(i)
        var after = turns(i + 1) ? length(i + 1) / 2 : length(i + 1)
        if stepped {
            after = Js.min(Js.min(CORNER, before), after)
            before = after
        }
        unit(i - 1, i, axes[i], &u)
        let ux = u[0]
        let uy = u[1]
        unit(i, i + 1, axes[i + 1], &v)
        let vx = v[0]
        let vy = v[1]
        lineTo(x - ux * before, y - uy * before)
        atX = x + vx * after
        atY = y + vy * after
        if stepped {
            ops.append(PathOp.QUAD)
            args.append(x)
            args.append(y)
            args.append(atX)
            args.append(atY)
        } else {
            ops.append(PathOp.CUBIC)
            args.append(x - ux * before * (1 - HANDLE))
            args.append(y - uy * before * (1 - HANDLE))
            args.append(x + vx * after * (1 - HANDLE))
            args.append(y + vy * after * (1 - HANDLE))
            args.append(atX)
            args.append(atY)
        }
    }
    return EdgePath(ops, args, sx, sy, -sdx, -sdy, ex, ey, edx, edy)
}

// `list.splice(at, 0, value)`.
private func insert(_ list: inout [Double], _ at: Int, _ value: Double) {
    list.append(0.0)
    var i = list.count - 1
    while i > at {
        list[i] = list[i - 1]
        i -= 1
    }
    list[at] = value
}

package func markerTrim(_ type: String) -> Double {
    type == "arrow_point" ? ARROW - 1 : type == "arrow_circle" ? ARROW : type == "arrow_cross" ? 4.0 : 0.0
}

/// The value upstream's SVG holds for a coordinate: rounded to hundredths, as its `num` writes it.
package func written(_ v: Double) -> Double {
    let n = Js.round(v * 100)
    return n == 0.0 ? 0.0 : n / 100
}

// A self-loop beside a node of drawn size w by h: out of the side that lies across the flow and
// back in. `k` counts the loops already on the node, so each one reaches a little further.
// Also places the edge's label beyond the loop.
// Upstream writes the path as a string; here it is M then one C, in [EdgePath.ops] and [EdgePath.args].
package func loopPath(_ c: CNode, _ w: Double, _ h: Double, _ k: Int, _ sideways: Bool, _ base: Double, _ trim: Double, _ e: CEdge) -> EdgePath {
    let half = (sideways ? w : h) / 2
    let spread = Js.min(half - 4, 8.0 + Double(k) * 6)
    let reach = base + Double(k) * 8
    let len = Js.or(Js.hypotOf(reach, spread), 1.0)
    // Local frame: `out` points away from the node, `along` runs along its side.
    var args = [Double](repeating: 0.0, count: 8)
    func at(_ i: Int, _ out: Double, _ along: Double) {
        args[i] = sideways ? c.x + along : c.x + w / 2 + out
        args[i + 1] = sideways ? c.y + h / 2 + out : c.y + along
    }
    let tx = (reach / len) * trim
    let ty = (spread / len) * trim
    if sideways {
        e.labelX = c.x
        e.labelY = c.y + h / 2 + reach + 4 + e.labelH / 2
    } else {
        e.labelX = c.x + w / 2 + reach + 4 + e.labelW / 2
        e.labelY = c.y
    }
    at(0, 0.0, -spread)
    at(2, reach, -spread * 2)
    at(4, reach, spread * 2)
    at(6, tx, spread + ty)
    return EdgePath(
        [PathOp.MOVE, PathOp.CUBIC],
        args,
        sideways ? c.x - spread : c.x + w / 2,
        sideways ? c.y + h / 2 : c.y - spread,
        sideways ? 0.0 : -1.0,
        sideways ? -1.0 : 0.0,
        sideways ? c.x + spread : c.x + w / 2,
        sideways ? c.y + h / 2 : c.y + spread,
        sideways ? -spread / len : -reach / len,
        sideways ? -reach / len : -spread / len,
    )
}
