package com.makeramen.merfolk.core.layout.pele

import com.makeramen.merfolk.core.Js
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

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
// Port changes line by line to the Swift twin.

internal const val ARROW: Double = 8.0

// The most a corner is rounded by in a stepped route.
private const val CORNER = 12.0

// How far the handles of a wide turn reach along its two legs. A little more than a circle's,
// which makes the turn fuller.
private const val HANDLE = 0.62

// How far an edge runs straight before a marker at its end, where it has the room.
internal const val LEAD: Double = 6.0

/** Path commands, by upstream's token codes: the SVG letter's character code. */
internal object PathOp {
    const val MOVE: Int = 77 // M x y
    const val LINE: Int = 76 // L x y
    const val CUBIC: Int = 67 // C x1 y1 x2 y2 x y
    const val QUAD: Int = 81 // Q x1 y1 x y
}

/**
 * Upstream's `EdgePath` without the string: [ops] holds one [PathOp] per command, and [args] their
 * numbers in order (2 for M and L, 6 for C, 4 for Q). The ends and their directions are as upstream.
 */
internal class EdgePath(
    val ops: IntArray,
    val args: DoubleArray,
    val sx: Double,
    val sy: Double,
    val sdx: Double,
    val sdy: Double,
    val ex: Double,
    val ey: Double,
    val edx: Double,
    val edy: Double,
)

// How far from each side of each node the edges that meet it start to turn: as far as the
// largest marker there needs, for every edge on the side, so that none turns sooner than its
// neighbour and crosses it. `add` takes a node, the side of it, and the marker of an end there.
internal class SideReach {
    private val reach = HashMap<Int, Double>() // looked up only

    fun add(node: Int, side: Int, type: String) {
        val trim = markerTrim(type)
        if (side >= 0 && trim > 0 && trim + LEAD > (reach[node * 4 + side] ?: 0.0)) reach[node * 4 + side] = trim + LEAD
    }

    fun of(node: Int, side: Int): Double = if (side >= 0) (reach[node * 4 + side] ?: 0.0) else 0.0
}

internal fun sideReach(): SideReach = SideReach()

// Builds the path for a route of x, y, axis triples, trimming both ends to leave room for markers.
// Between two points that are not in line, a route is one S that leaves and arrives along the
// flow, or a step in a stepped route. Where the route itself turns a corner, a stepped route
// rounds it a little, and any other but a linear one turns as widely as it can: the turn takes
// the whole of a leg that ends at a node and half of a leg it shares with the next turn.
// `startReach` and `endReach` say how far from its nodes the edge starts to turn, where the
// other edges on the same side of a node need it to; by default, far enough to clear its own marker.
internal fun routePath(
    route: DoubleArray,
    curve: String?,
    startTrim: Double,
    endTrim: Double,
    startReach: Double = if (startTrim > 0) startTrim + LEAD else 0.0,
    endReach: Double = if (endTrim > 0) endTrim + LEAD else 0.0,
): EdgePath {
    val linear = curve == "linear"
    val stepped = curve == "step" || curve == "stepBefore" || curve == "stepAfter"
    val xs = DoubleList()
    val ys = DoubleList()
    val axes = DoubleList()
    fun near(ax: Double, ay: Double, bx: Double, by: Double): Boolean = abs(ax - bx) < 0.01 && abs(ay - by) < 0.01
    var r = 0
    while (r < route.size) {
        val x = route[r]
        val y = route[r + 1]
        val axis = route[r + 2]
        val last = xs.size - 1
        // A stepped route turns at right angles where a smooth one would curve.
        if (stepped && last >= 0 && abs(x - xs[last]) >= 0.01 && abs(y - ys[last]) >= 0.01) {
            val px = xs[last]
            val py = ys[last]
            var my = if (curve == "stepBefore") py else if (curve == "stepAfter") y else (py + y) / 2
            var mx = if (curve == "stepBefore") px else if (curve == "stepAfter") x else (px + x) / 2
            // merfolk's: upstream turns right at the node, which lays the first or last leg (and its
            // marker) along the node's side. A step out of the first point or into the last turns
            // as far from the node as its marker needs, plus a corner, so the edge leaves and meets
            // its nodes along the flow.
            if (curve == "stepBefore" && last == 0) {
                my = py + Js.sign(y - py) * min(abs(y - py) / 2, startReach + CORNER)
                mx = px + Js.sign(x - px) * min(abs(x - px) / 2, startReach + CORNER)
            } else if (curve == "stepAfter" && r == route.size - 3) {
                my = y - Js.sign(y - py) * min(abs(y - py) / 2, endReach + CORNER)
                mx = x - Js.sign(x - px) * min(abs(x - px) / 2, endReach + CORNER)
            }
            val turns = if (axis == 0.0) doubleArrayOf(px, my, x, my) else doubleArrayOf(mx, py, mx, y)
            var k = 0
            while (k < 4) {
                if (!(near(turns[k], turns[k + 1], px, py) || near(turns[k], turns[k + 1], x, y))) {
                    xs.add(turns[k])
                    ys.add(turns[k + 1])
                    axes.add(axis)
                }
                k += 2
            }
        }
        xs.add(x)
        ys.add(y)
        axes.add(axis)
        r += 3
    }
    var last = xs.size - 1
    fun aligned(i: Int): Boolean = abs(xs[i] - xs[i - 1]) < 0.01 || abs(ys[i] - ys[i - 1]) < 0.01
    fun straight(i: Int): Boolean = linear || aligned(i)
    // The way the route heads from point i to point j: along the flow where an S joins them.
    // Upstream returns the pair; here it goes into `out`.
    fun unit(i: Int, j: Int, axis: Double, out: DoubleArray) {
        if (!straight(max(i, j))) {
            if (axis == 0.0) {
                out[0] = 0.0
                out[1] = Js.or(Js.sign(ys[j] - ys[i]), 1.0)
            } else {
                out[0] = Js.or(Js.sign(xs[j] - xs[i]), 1.0)
                out[1] = 0.0
            }
            return
        }
        val dx = xs[j] - xs[i]
        val dy = ys[j] - ys[i]
        val len = Js.or(Js.hypotOf(dx, dy), 1.0)
        out[0] = dx / len
        out[1] = dy / len
    }
    val u = DoubleArray(2)
    unit(0, 1, axes[1], u)
    val sdx = u[0]
    val sdy = u[1]
    unit(last - 1, last, axes[last], u)
    val edx = u[0]
    val edy = u[1]
    val sx = xs[0]
    val sy = ys[0]
    val ex = xs[last]
    val ey = ys[last]
    xs[0] = xs[0] + sdx * startTrim
    ys[0] = ys[0] + sdy * startTrim
    xs[last] = xs[last] - edx * endTrim
    ys[last] = ys[last] - edy * endTrim
    fun length(i: Int): Double = abs(xs[i] - xs[i - 1]) + abs(ys[i] - ys[i - 1])
    // Whether the route turns a corner at point i, from running one way to running the other.
    fun turns(i: Int): Boolean =
        !linear && i > 0 && i < last && aligned(i) && aligned(i + 1) && length(i) >= 0.01 && length(i + 1) >= 0.01 &&
            (abs(xs[i] - xs[i - 1]) < 0.01) != (abs(xs[i + 1] - xs[i]) < 0.01)
    // An edge that curves into a marker runs straight for a little way first, where it has the
    // room, so that the marker does not sit on the bend.
    fun along(i: Int, ux: Double, uy: Double): Double = abs(xs[i] - xs[i - 1]) * abs(ux) + abs(ys[i] - ys[i - 1]) * abs(uy)
    // Of the way from the end of a run to where it turns, the part that makes up for a larger
    // marker beside this one is kept where it can be, and the rest is at most a quarter of what
    // is left, so that ends on one side of a node turn equally far from it.
    fun lead(reach: Double, trim: Double, run: Double): Double {
        val room = min(max(0.0, reach - LEAD - trim), run / 4)
        return room + min(reach - trim - room, (run - room) / 4)
    }
    val arrives = if (endReach > endTrim && (!straight(last) || turns(last - 1))) lead(endReach, endTrim, along(last, edx, edy)) else 0.0
    val leaves = if (startReach > startTrim && (!straight(1) || turns(1))) lead(startReach, startTrim, along(1, sdx, sdy)) else 0.0
    if (arrives >= 1) {
        insert(xs, last, xs[last] - edx * arrives)
        insert(ys, last, ys[last] - edy * arrives)
        insert(axes, last, axes[last])
        last++
    }
    if (leaves >= 1) {
        insert(xs, 1, xs[0] + sdx * leaves)
        insert(ys, 1, ys[0] + sdy * leaves)
        insert(axes, 1, axes[1])
        last++
    }

    val ops = IntList()
    val args = DoubleList()
    ops.add(PathOp.MOVE)
    args.add(xs[0])
    args.add(ys[0])
    var atX = xs[0]
    var atY = ys[0]
    fun lineTo(x: Double, y: Double) {
        if (near(x, y, atX, atY)) return
        ops.add(PathOp.LINE)
        args.add(x)
        args.add(y)
        atX = x
        atY = y
    }
    val v = DoubleArray(2)
    for (i in 1..last) {
        val x = xs[i]
        val y = ys[i]
        if (!straight(i)) {
            val down = axes[i] == 0.0
            val alongBy = if (down) y - atY else x - atX
            val k = abs(alongBy) * ease(if (down) x - atX else y - atY, alongBy)
            val ux = if (down) 0.0 else Js.sign(alongBy) * k
            val uy = if (down) Js.sign(alongBy) * k else 0.0
            ops.add(PathOp.CUBIC)
            args.add(atX + ux)
            args.add(atY + uy)
            args.add(x - ux)
            args.add(y - uy)
            args.add(x)
            args.add(y)
            atX = x
            atY = y
            continue
        }
        if (!turns(i)) {
            // A point part of the way along one straight run adds nothing to the path.
            if (i < last && aligned(i) && aligned(i + 1) && (x - xs[i - 1]) * (xs[i + 1] - x) + (y - ys[i - 1]) * (ys[i + 1] - y) > 0) continue
            lineTo(x, y)
            continue
        }
        // How much of the leg before the turn and of the leg after it the turn takes: all of one
        // that ends at a node, short of the straight run into a marker, and half of one it shares.
        var before = if (turns(i - 1)) length(i) / 2 else length(i)
        var after = if (turns(i + 1)) length(i + 1) / 2 else length(i + 1)
        if (stepped) {
            after = min(min(CORNER, before), after)
            before = after
        }
        unit(i - 1, i, axes[i], u)
        val ux = u[0]
        val uy = u[1]
        unit(i, i + 1, axes[i + 1], v)
        val vx = v[0]
        val vy = v[1]
        lineTo(x - ux * before, y - uy * before)
        atX = x + vx * after
        atY = y + vy * after
        if (stepped) {
            ops.add(PathOp.QUAD)
            args.add(x)
            args.add(y)
            args.add(atX)
            args.add(atY)
        } else {
            ops.add(PathOp.CUBIC)
            args.add(x - ux * before * (1 - HANDLE))
            args.add(y - uy * before * (1 - HANDLE))
            args.add(x + vx * after * (1 - HANDLE))
            args.add(y + vy * after * (1 - HANDLE))
            args.add(atX)
            args.add(atY)
        }
    }
    return EdgePath(ops.toArray(), args.toArray(), sx, sy, -sdx, -sdy, ex, ey, edx, edy)
}

// `list.splice(at, 0, value)`.
private fun insert(list: DoubleList, at: Int, value: Double) {
    list.add(0.0)
    var i = list.size - 1
    while (i > at) {
        list[i] = list[i - 1]
        i--
    }
    list[at] = value
}

internal fun markerTrim(type: String): Double =
    if (type == "arrow_point") ARROW - 1 else if (type == "arrow_circle") ARROW else if (type == "arrow_cross") 4.0 else 0.0

/** The value upstream's SVG holds for a coordinate: rounded to hundredths, as its `num` writes it. */
internal fun written(v: Double): Double {
    val n = Js.round(v * 100)
    return if (n == 0.0) 0.0 else n / 100
}

// A self-loop beside a node of drawn size w by h: out of the side that lies across the flow and
// back in. `k` counts the loops already on the node, so each one reaches a little further.
// Also places the edge's label beyond the loop.
// Upstream writes the path as a string; here it is M then one C, in [EdgePath.ops] and [EdgePath.args].
internal fun loopPath(c: CNode, w: Double, h: Double, k: Int, sideways: Boolean, base: Double, trim: Double, e: CEdge): EdgePath {
    val half = (if (sideways) w else h) / 2
    val spread = min(half - 4, 8.0 + k * 6)
    val reach = base + k * 8
    val len = Js.or(Js.hypotOf(reach, spread), 1.0)
    // Local frame: `out` points away from the node, `along` runs along its side.
    val args = DoubleArray(8)
    fun at(i: Int, out: Double, along: Double) {
        args[i] = if (sideways) c.x + along else c.x + w / 2 + out
        args[i + 1] = if (sideways) c.y + h / 2 + out else c.y + along
    }
    val tx = (reach / len) * trim
    val ty = (spread / len) * trim
    if (sideways) {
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
        intArrayOf(PathOp.MOVE, PathOp.CUBIC),
        args,
        if (sideways) c.x - spread else c.x + w / 2,
        if (sideways) c.y + h / 2 else c.y - spread,
        if (sideways) 0.0 else -1.0,
        if (sideways) -1.0 else 0.0,
        if (sideways) c.x + spread else c.x + w / 2,
        if (sideways) c.y + h / 2 else c.y + spread,
        if (sideways) -spread / len else -reach / len,
        if (sideways) -reach / len else -spread / len,
    )
}
