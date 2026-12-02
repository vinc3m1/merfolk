package com.makeramen.merfolk.core.layout.pele

import com.makeramen.merfolk.core.Js
import com.makeramen.merfolk.core.StableSort
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

// Ported from obsidianmd/pele@3a2f075 (1.13.0), src/layout/compound.ts.
// Copyright (c) 2026 kepano. MIT License; the full notice is in THIRD_PARTY_NOTICES.md.
//
// Internal. A line-by-line port, with the same changes as PeleLayered.kt. Also:
//  - the Maps from ids to levels, ports and routes are HashMaps that are only looked up;
//  - a route is a DoubleArray that is replaced, never changed in place, so a snapshot may keep
//    the array itself, as upstream keeps the JavaScript array (the Swift twin copies, which is
//    the same thing for a value that is never changed);
//  - a level's items are the same IntList as its group's children, as upstream shares one array.
// And merfolk's [CEdge.startMark], which PeleLayered.kt lays out for (see there).
// Port changes line by line to the Swift twin.

internal enum class Dir { TB, BT, LR, RL }

// The direction a diagram names, or top to bottom for anything else.
internal fun direction(dir: String?): Dir = when (dir) {
    "BT" -> Dir.BT
    "LR" -> Dir.LR
    "RL" -> Dir.RL
    else -> Dir.TB
}

internal class CNode(var w: Double, var h: Double, var parent: Int) {
    var isGroup: Boolean = false
    var dir: Dir? = null
    var padX: Double = 0.0
    var padTop: Double = 0.0
    var padBottom: Double = 0.0
    var minW: Double = 0.0

    // Declaration order; a group takes the smallest value among its members.
    var seq: Double = 0.0

    // How much of a side its edges may spread along, measured across the flow; 0 keeps them at its middle.
    var span: Double = 0.0
    var x: Double = 0.0
    var y: Double = 0.0
}

internal class CEdge(var src: Int, var dst: Int, var minlen: Int = 1, var labelW: Double = 0.0, var labelH: Double = 0.0) {
    // x, y, axis triples; axis is 0 where the edge runs vertically into the point, 1 horizontally.
    var route: DoubleArray = DoubleArray(0)
    var labelX: Double = 0.0
    var labelY: Double = 0.0

    // merfolk's: the edge has a mark at its start, so its end there takes a place of its own.
    var startMark: Boolean = false
}

internal class CompoundResult(val width: Double, val height: Double)

/** Upstream's `const enum Side`. */
private object Side {
    const val TOP: Int = 0
    const val RIGHT: Int = 1
    const val BOTTOM: Int = 2
    const val LEFT: Int = 3
}

private class PortEdge(val e: Int, val inner: Int, val out: Boolean) {
    var side: Int = Side.TOP

    // Cross-flow position outside the group from a previous layout; NaN if unknown.
    var hint: Double = Double.NaN
    var px: Double = 0.0
    var py: Double = 0.0
    var route: DoubleArray = DoubleArray(0)
}

private class LevelEdge(val e: Int, val a: Int, val b: Int)

private class Level(val id: Int, val dir: Dir) {
    var items: IntList = IntList()
    val edges = ArrayList<LevelEdge>()
    val ports = ArrayList<PortEdge>()
    val portOf = HashMap<Int, PortEdge>() // looked up only
    val routes = HashMap<Int, DoubleArray>() // looked up only
    var x: Double = 0.0
    var y: Double = 0.0

    /**
     * `portOf[key]`. Every key looked up was set when the edges were sorted into levels, so the
     * spare port (which goes nowhere) is never used; Swift has the same fallback.
     */
    fun port(key: Int): PortEdge = portOf[key] ?: PortEdge(-1, -1, false)
}

private const val MAX_PORTS = 40000

// Limit repeated layouts to small graphs.
private const val MAX_ORDERED_PORTS = 400
private const val MAX_ORDERED_EDGES = 500

// Crossing tolerance before trying independent group ordering.
private const val FLAT_SLACK = 1.5
private const val FLAT_SPARE = 4.0

private class Snapshot(
    val nodes: DoubleArray,
    val routes: Array<DoubleArray>,
    val labels: DoubleArray,
    val levels: DoubleArray,
    val total: CompoundResult,
)

private fun snapshot(nodes: List<CNode>, edges: List<CEdge>, levels: List<Level>, total: CompoundResult): Snapshot {
    val at = DoubleList()
    for (c in nodes) {
        at.add(c.x)
        at.add(c.y)
        at.add(c.w)
        at.add(c.h)
    }
    val labels = DoubleList()
    for (e in edges) {
        labels.add(e.labelX)
        labels.add(e.labelY)
    }
    val places = DoubleList()
    for (level in levels) {
        places.add(level.x)
        places.add(level.y)
        for (port in level.ports) {
            places.add(port.px)
            places.add(port.py)
        }
    }
    return Snapshot(at.toArray(), Array(edges.size) { edges[it].route }, labels.toArray(), places.toArray(), total)
}

private fun restore(s: Snapshot, nodes: List<CNode>, edges: List<CEdge>, levels: List<Level>): CompoundResult {
    for (i in nodes.indices) {
        val c = nodes[i]
        c.x = s.nodes[4 * i]
        c.y = s.nodes[4 * i + 1]
        c.w = s.nodes[4 * i + 2]
        c.h = s.nodes[4 * i + 3]
    }
    for (i in edges.indices) {
        val e = edges[i]
        e.route = s.routes[i]
        e.labelX = s.labels[2 * i]
        e.labelY = s.labels[2 * i + 1]
    }
    var k = 0
    for (level in levels) {
        level.x = s.levels[k++]
        level.y = s.levels[k++]
        for (port in level.ports) {
            port.px = s.levels[k++]
            port.py = s.levels[k++]
        }
    }
    return s.total
}

// Ignore crossings within this distance of a shared node.
private const val FAN = 24.0

// Tolerance for collinear points.
private const val IN_LINE = 0.5
private const val CURVE_PIECES = 3
private const val CORNER_PIECES = 2

// Allow for a step, an S-curve, or a straight segment plus a rounded corner.
private val STEP_PIECES = max(3, max(CURVE_PIECES, CORNER_PIECES + 1))

// Match the renderer's corner handles.
private const val HANDLE = 0.62
private const val MAX_INSERT = 128

/** Upstream's `const enum Style`. */
internal object Style {
    const val CURVED: Int = 0
    const val STEPPED: Int = 1
    const val LINEAR: Int = 2
}

internal fun styleOf(opt: LayeredOptions): Int = if (opt.tracks) Style.STEPPED else if (opt.straight) Style.LINEAR else Style.CURVED

internal fun routeCrossings(nodes: List<CNode>, edges: List<CEdge>, style: Int, work: Work): Long {
    var size = 0
    for (e in edges) if (e.src != e.dst && e.route.size > 3) size += (e.route.size / 3 - 1) * STEP_PIECES
    work.charge(size.toLong() + edges.size.toLong(), Weight.ROUTE_CROSSINGS)
    val ax = DoubleArray(size)
    val ay = DoubleArray(size)
    val bx = DoubleArray(size)
    val by = DoubleArray(size)
    val low = DoubleArray(size)
    val high = DoubleArray(size)
    val owner = IntArray(size)
    // Endpoint flags: 1 for the first segment, 2 for the last.
    val ends = IntArray(size)
    var count = 0
    var top = Double.POSITIVE_INFINITY
    var bottom = Double.NEGATIVE_INFINITY
    var fromX = Double.NaN
    var fromY = Double.NaN
    var toX = Double.NaN
    var toY = Double.NaN
    fun add(ei: Int, part: Int, x00: Double, y00: Double, x1: Double, y1: Double) {
        var x0 = x00
        var y0 = y00
        val p = count - 1
        val on = x0 == toX && y0 == toY && ((y1 == y0 && fromY == y0) || (x1 == x0 && fromX == x0))
        // Upstream reads owner[-1] as undefined on the very first segment; `on` is false there anyway.
        if (on && p >= 0 && owner[p] == ei && ends[p] == part && (x0 - fromX) * (x1 - x0) + (y0 - fromY) * (y1 - y0) > 0) {
            count--
            x0 = fromX
            y0 = fromY
        }
        fromX = x0
        fromY = y0
        toX = x1
        toY = y1
        ends[count] = part
        ax[count] = min(x0, x1)
        bx[count] = max(x0, x1)
        ay[count] = if (x0 <= x1) y0 else y1
        by[count] = if (x0 <= x1) y1 else y0
        low[count] = min(y0, y1)
        high[count] = max(y0, y1)
        if (low[count] < top) top = low[count]
        if (high[count] > bottom) bottom = high[count]
        owner[count++] = ei
    }
    for (ei in edges.indices) {
        val e = edges[ei]
        if (e.src == e.dst) continue
        val r = e.route
        fun aligned(k: Int): Boolean = abs(r[k] - r[k - 3]) < 0.01 || abs(r[k + 1] - r[k - 2]) < 0.01
        fun length(k: Int): Double = abs(r[k] - r[k - 3]) + abs(r[k + 1] - r[k - 2])
        fun turns(k: Int): Boolean =
            style == Style.CURVED &&
                k > 0 &&
                k < r.size - 3 &&
                aligned(k) &&
                aligned(k + 3) &&
                length(k) >= 0.01 &&
                length(k + 3) >= 0.01 &&
                (abs(r[k] - r[k - 3]) < 0.01) != (abs(r[k + 3] - r[k]) < 0.01)
        // An edge between a group and its own member ("stray") has no route yet when a flat layout
        // counts crossings; upstream reads undefined from it and adds no segment. Skip it.
        if (r.size < 3) continue
        var atX = r[0]
        var atY = r[1]
        var k = 3
        while (k < r.size) {
            val part = (if (k == 3) 1 else 0) or (if (k == r.size - 3) 2 else 0)
            val x0 = atX
            val y0 = atY
            val x1 = r[k]
            val y1 = r[k + 1]
            atX = x1
            atY = y1
            if (aligned(k) || style == Style.LINEAR) {
                if (!turns(k)) {
                    add(ei, part, x0, y0, x1, y1)
                    k += 3
                    continue
                }
                // Adjacent corners share a leg, so each gets half.
                val before = if (turns(k - 3)) length(k) / 2 else length(k)
                val after = if (turns(k + 3)) length(k + 3) / 2 else length(k + 3)
                val ux = (x1 - r[k - 3]) / length(k)
                val uy = (y1 - r[k - 2]) / length(k)
                val vx = (r[k + 3] - x1) / length(k + 3)
                val vy = (r[k + 4] - y1) / length(k + 3)
                val sx = x1 - ux * before
                val sy = y1 - uy * before
                add(ei, part, x0, y0, sx, sy)
                val c1x = x1 - ux * before * (1 - HANDLE)
                val c1y = y1 - uy * before * (1 - HANDLE)
                val c2x = x1 + vx * after * (1 - HANDLE)
                val c2y = y1 + vy * after * (1 - HANDLE)
                atX = x1 + vx * after
                atY = y1 + vy * after
                val turn = part or (if (k + 3 == r.size - 3) 2 else 0)
                var px = sx
                var py = sy
                for (i in 1..CORNER_PIECES) {
                    val t = i.toDouble() / CORNER_PIECES
                    val u = 1 - t
                    val x = u * u * u * sx + 3 * u * u * t * c1x + 3 * u * t * t * c2x + t * t * t * atX
                    val y = u * u * u * sy + 3 * u * u * t * c1y + 3 * u * t * t * c2y + t * t * t * atY
                    add(ei, turn, px, py, x, y)
                    px = x
                    py = y
                }
                k += 3
                continue
            }
            if (style == Style.STEPPED) {
                val down = r[k + 2] == 0.0
                val mx = if (down) x0 else (x0 + x1) / 2
                val my = if (down) (y0 + y1) / 2 else y0
                add(ei, part, x0, y0, mx, my)
                add(ei, part, mx, my, if (down) x1 else mx, if (down) my else y1)
                add(ei, part, if (down) x1 else mx, if (down) my else y1, x1, y1)
                k += 3
                continue
            }
            // Approximate the rendered S-curve with straight segments.
            val down = r[k + 2] == 0.0
            val c = if (down) ease(x1 - x0, y1 - y0) else ease(y1 - y0, x1 - x0)
            var px = x0
            var py = y0
            for (i in 1..CURVE_PIECES) {
                val t = i.toDouble() / CURVE_PIECES
                val u = 1 - t
                val across = t * t * (3 - 2 * t)
                val along = 3 * c * t * u * u + 3 * (1 - c) * t * t * u + t * t * t
                val x = x0 + (x1 - x0) * (if (down) across else along)
                val y = y0 + (y1 - y0) * (if (down) along else across)
                add(ei, part, px, py, x, y)
                px = x
                py = y
            }
            k += 3
        }
    }
    // Count each pair only in the first band shared by both segments.
    val bands = if (bottom > top) Js.round(sqrt(count.toDouble())).toInt() else 1
    val scale = if (bottom > top) bands / (bottom - top) else 0.0
    fun bandOf(y: Double): Int = min((bands - 1).toDouble(), floor((y - top) * scale)).toInt()
    val first = IntArray(count)
    val bandStart = IntArray(bands + 1)
    for (p in 0 until count) {
        first[p] = bandOf(low[p])
        val last = bandOf(high[p])
        for (b in first[p]..last) bandStart[b + 1]++
    }
    for (b in 0 until bands) bandStart[b + 1] += bandStart[b]
    val fill = bandStart.copyOf(bands)
    val inBand = IntArray(bandStart[bands])
    for (p in 0 until count) {
        val last = bandOf(high[p])
        for (b in first[p]..last) inBand[fill[b]++] = p
    }
    // Edges merging into a shared endpoint run do not count as crossings.
    val runs = DoubleArray(edges.size * 8)
    fun inLine(r: DoubleArray, a: Int, b: Int, c: Int): Boolean =
        (abs(r[a] - r[b]) < IN_LINE && abs(r[a] - r[c]) < IN_LINE) || (abs(r[a + 1] - r[b + 1]) < IN_LINE && abs(r[a + 1] - r[c + 1]) < IN_LINE)
    for (ei in edges.indices) {
        val r = edges[ei].route
        if (r.size < 6) continue
        var k = 3
        while (k + 3 < r.size && inLine(r, 0, k, k + 3)) k += 3
        val last = r.size - 3
        var j = last - 3
        while (j >= 3 && inLine(r, last, j, j - 3)) j -= 3
        val o = ei * 8
        runs[o] = r[0]
        runs[o + 1] = r[1]
        runs[o + 2] = r[k]
        runs[o + 3] = r[k + 1]
        runs[o + 4] = r[j]
        runs[o + 5] = r[j + 1]
        runs[o + 6] = r[last]
        runs[o + 7] = r[last + 1]
    }
    fun onRun(ei: Int, end: Int, x: Double, y: Double): Boolean {
        val o = ei * 8 + (if (end == 1) 0 else 4)
        val x0 = runs[o]
        val y0 = runs[o + 1]
        val dx = runs[o + 2] - x0
        val dy = runs[o + 3] - y0
        val length = dx * dx + dy * dy
        val t = if (length > 0) max(0.0, min(1.0, ((x - x0) * dx + (y - y0) * dy) / length)) else 0.0
        return Js.hypotOf(x - x0 - t * dx, y - y0 - t * dy) < IN_LINE
    }
    var total = 0L
    for (band in 0 until bands) {
        val bandEnd = bandStart[band + 1]
        if (bandEnd - bandStart[band] > MAX_INSERT) {
            StableSort.sort(inBand, bandStart[band], bandEnd) { p, q -> Js.order(Js.or(ax[p] - ax[q], (p - q).toDouble())) }
        } else {
            for (i in bandStart[band] + 1 until bandEnd) {
                val p = inBand[i]
                var j = i
                while (j > bandStart[band] && ax[inBand[j - 1]] > ax[p]) {
                    inBand[j] = inBand[j - 1]
                    j--
                }
                inBand[j] = p
            }
        }
        var compared = 0L
        for (s in bandStart[band] until bandEnd) {
            val p = inBand[s]
            val dx = bx[p] - ax[p]
            val dy = by[p] - ay[p]
            val here = first[p] == band
            for (t in s + 1 until bandEnd) {
                val q = inBand[t]
                compared++
                if (ax[q] > bx[p]) break
                if (high[q] < low[p] || low[q] > high[p] || owner[p] == owner[q] || (!here && first[q] != band)) continue
                val d1 = dx * (ay[q] - ay[p]) - dy * (ax[q] - ax[p])
                val d2 = dx * (by[q] - ay[p]) - dy * (bx[q] - ax[p])
                // Treat points on the line as one side to count segment-boundary crossings once.
                if ((d1 > 0) == (d2 > 0)) continue
                val ex = bx[q] - ax[q]
                val ey = by[q] - ay[q]
                val d3 = ex * (ay[p] - ay[q]) - ey * (ax[p] - ax[q])
                val d4 = ex * (by[p] - ay[q]) - ey * (bx[p] - ax[q])
                if ((d3 > 0) == (d4 > 0)) continue
                val ep = edges[owner[p]]
                val eq = edges[owner[q]]
                val at = d3 / (d3 - d4)
                val x = ax[p] + at * dx
                val y = ay[p] + at * dy
                // Exclude fan-in and fan-out at shared nodes.
                fun fan(v: Int, pe: Int, qe: Int): Boolean =
                    ((ends[p] and pe) != 0 && (ends[q] and qe) != 0) ||
                        (abs(x - nodes[v].x) < nodes[v].w / 2 + FAN && abs(y - nodes[v].y) < nodes[v].h / 2 + FAN) ||
                        (onRun(owner[p], pe, x, y) && onRun(owner[q], qe, x, y))
                if (ep.src == eq.src && fan(ep.src, 1, 1)) continue
                if (ep.src == eq.dst && fan(ep.src, 1, 2)) continue
                if (ep.dst == eq.src && fan(ep.dst, 2, 1)) continue
                if (ep.dst == eq.dst && fan(ep.dst, 2, 2)) continue
                total++
            }
        }
        work.charge(compared + (bandEnd - bandStart[band]).toLong(), Weight.ROUTE_CROSSINGS)
    }
    return total
}

// Match Mermaid: groups crossed by edges inherit their parent's direction.
internal fun inheritCrossedDirections(nodes: List<CNode>, ends: List<IntArray>) {
    // Upstream's ancestor Sets: only looked up and iterated to clear a direction, which does not
    // depend on the order.
    fun ancestors(i: Int): HashSet<Int> {
        val set = HashSet<Int>()
        var p = nodes[i].parent
        while (p >= 0 && !set.contains(p)) {
            set.add(p)
            p = nodes[p].parent
        }
        return set
    }
    for (pair in ends) {
        val src = pair[0]
        val dst = pair[1]
        if (src < 0 || dst < 0 || src == dst) continue
        val a = ancestors(src)
        val b = ancestors(dst)
        for (g in a) if (!b.contains(g)) nodes[g].dir = null
        for (g in b) if (!a.contains(g)) nodes[g].dir = null
    }
}

internal fun shiftLayout(nodes: List<CNode>, edges: List<CEdge>, ox: Double, oy: Double) {
    for (c in nodes) {
        c.x += ox
        c.y += oy
    }
    for (e in edges) {
        var k = 0
        while (k < e.route.size) {
            e.route[k] += ox
            e.route[k + 1] += oy
            k += 3
        }
        e.labelX += ox
        e.labelY += oy
    }
}

internal fun cnode(w: Double, h: Double, parent: Int = -1): CNode = CNode(w, h, parent)

private fun startSide(dir: Dir): Int =
    if (dir == Dir.TB) Side.TOP else if (dir == Dir.BT) Side.BOTTOM else if (dir == Dir.LR) Side.LEFT else Side.RIGHT

private fun opposite(side: Int): Int = (side + 2) and 3

private class Built(val lnodes: ArrayList<LNode>, val ledges: ArrayList<LEdge>, val dummies: IntArray)

private class Laid(val given: DoubleArray, val lnodes: List<LNode>, val ledges: List<LEdge>, val size: LayeredResult)

// Lays out a graph whose nodes may be nested in groups. Each group is laid out on its own,
// in its own direction, and then placed in its parent as a single box. An edge that crosses
// a group's border passes through a port on the side facing its other end.
internal fun compoundLayout(nodes: List<CNode>, edges: List<CEdge>, rootDir: Dir, opt: LayeredOptions, work: Work): CompoundResult {
    val n = nodes.size
    work.charge(n.toLong() + edges.size.toLong())
    val levelOf = HashMap<Int, Level>() // looked up only
    val order = ArrayList<Level>()
    fun makeLevel(id: Int, dir: Dir): Level {
        val level = Level(id, dir)
        levelOf[id] = level
        return level
    }
    val root = makeLevel(-1, rootDir)
    // `levelOf[id]`. Every id looked up is a level made above (the root or a group), so the fallback
    // to the root is never used; Swift has the same one.
    fun levelAt(id: Int): Level = levelOf[id] ?: root

    val children = ArrayList<IntList>(n)
    for (i in 0 until n) children.add(IntList())
    val rootItems = IntList()
    for (i in 0 until n) {
        val p = nodes[i].parent
        if (p >= 0 && p < n && p != i && nodes[p].isGroup) {
            children[p].add(i)
        } else {
            nodes[i].parent = -1
            rootItems.add(i)
        }
    }
    root.items = rootItems
    order.add(root)
    val depth = IntArray(n)
    val placed = BooleanArray(n)
    fun descend(from: Int) {
        var q = from
        while (q < order.size) {
            val level = order[q]
            for (t in 0 until level.items.size) {
                val item = level.items[t]
                placed[item] = true
                depth[item] = if (level.id < 0) 0 else depth[level.id] + 1
                if (nodes[item].isGroup) {
                    val child = makeLevel(item, nodes[item].dir ?: level.dir)
                    child.items = children[item]
                    order.add(child)
                }
            }
            q++
        }
    }
    descend(0)
    // Groups that contain each other are unreachable from the root; lift them out.
    for (i in 0 until n) {
        if (placed[i]) continue
        val former = nodes[i].parent
        val kept = IntList()
        val old = children[former]
        for (t in 0 until old.size) if (old[t] != i) kept.add(old[t])
        children[former] = kept
        nodes[i].parent = -1
        root.items.add(i)
        placed[i] = true
        depth[i] = 0
        if (nodes[i].isGroup) {
            val from = order.size
            val child = makeLevel(i, nodes[i].dir ?: rootDir)
            child.items = children[i]
            order.add(child)
            descend(from)
        }
    }

    for (q in order.size - 1 downTo 1) {
        val level = order[q]
        var seq = Double.POSITIVE_INFINITY
        for (t in 0 until level.items.size) {
            val item = level.items[t]
            if (nodes[item].seq < seq) seq = nodes[item].seq
        }
        if (seq != Double.POSITIVE_INFINITY) nodes[level.id].seq = seq
    }
    for (level in order) StableSort.sort(level.items) { a, b -> Js.order(Js.or(nodes[a].seq - nodes[b].seq, (a - b).toDouble())) }

    // Every group border an edge crosses costs a port. Past the budget, an edge is drawn between
    // the groups that hold its ends, at the level they share.
    var ports = 0
    for (e in edges) {
        var a = e.src
        var b = e.dst
        var crossed = 0
        while (depth[a] > depth[b]) {
            a = nodes[a].parent
            crossed++
        }
        while (depth[b] > depth[a]) {
            b = nodes[b].parent
            crossed++
        }
        while (a != b && nodes[a].parent != nodes[b].parent) {
            a = nodes[a].parent
            b = nodes[b].parent
            crossed += 2
        }
        if (a == b) continue
        if (ports + crossed > MAX_PORTS) {
            e.src = a
            e.dst = b
        } else {
            ports += crossed
        }
    }

    val loops = IntList()
    val stray = IntList()
    for (ei in edges.indices) {
        val e = edges[ei]
        e.route = DoubleArray(0)
        if (e.src == e.dst) {
            loops.add(ei)
            continue
        }
        var a = e.src
        var b = e.dst
        val aPath = IntList()
        val bPath = IntList()
        while (depth[a] > depth[b]) {
            aPath.add(a)
            a = nodes[a].parent
        }
        while (depth[b] > depth[a]) {
            bPath.add(b)
            b = nodes[b].parent
        }
        if (a == b) {
            stray.add(ei)
            continue
        }
        while (nodes[a].parent != nodes[b].parent) {
            aPath.add(a)
            bPath.add(b)
            a = nodes[a].parent
            b = nodes[b].parent
        }
        levelAt(nodes[a].parent).edges.add(LevelEdge(ei, a, b))
        for (pass in 0 until 2) {
            val path = if (pass == 0) aPath else bPath
            val out = pass == 0
            for (t in 0 until path.size) {
                val inner = path[t]
                val level = levelAt(nodes[inner].parent)
                val port = PortEdge(ei, inner, out)
                level.ports.add(port)
                level.portOf[ei * 2 + (if (out) 0 else 1)] = port
            }
        }
    }

    val local = IntArray(n)
    fun endpointBelow(item: Int, e: CEdge, out: Boolean): Boolean = (if (out) e.src else e.dst) != item

    // Use a flat layout to coordinate node and port order across groups (filled in below; `build`
    // reads them).
    val key = DoubleArray(n) { Double.NaN }
    var keyed = false
    var flatCrossings = 0L
    var farHint: ((Level, PortEdge) -> Double)? = null

    fun build(level: Level, sized: Boolean): Built {
        val vertical = level.dir == Dir.TB || level.dir == Dir.BT
        val start = startSide(level.dir)
        val lnodes = ArrayList<LNode>()
        val ledges = ArrayList<LEdge>()
        for (i in 0 until level.items.size) {
            val item = level.items[i]
            local[item] = i
            val node = nodes[item]
            val ln = if (sized) lnode(if (vertical) node.w else node.h, if (vertical) node.h else node.w) else lnode(0.0, 0.0)
            ln.span = if (node.isGroup) min(node.span, ln.w - 2 * node.padX) else node.span
            ln.key = if (keyed) key[item] else Double.NaN
            lnodes.add(ln)
        }
        fun held(item: Int, ei: Int, out: Boolean): Boolean = nodes[item].isGroup && endpointBelow(item, edges[ei], out)
        fun offset(item: Int, ei: Int, out: Boolean): Double {
            if (!sized || !nodes[item].isGroup || !endpointBelow(item, edges[ei], out)) return 0.0
            val port = levelAt(item).port(ei * 2 + (if (out) 0 else 1))
            return if (vertical) port.px - nodes[item].w / 2 else port.py - nodes[item].h / 2
        }
        for (le in level.edges) {
            val e = edges[le.e]
            val edge = ledge(local[le.a], local[le.b], e.minlen)
            edge.startMark = e.startMark && le.a == e.src
            if (sized) {
                edge.labelW = if (vertical) e.labelW else e.labelH
                edge.labelH = if (vertical) e.labelH else e.labelW
                edge.tailDx = offset(le.a, le.e, true)
                edge.headDx = offset(le.b, le.e, false)
                edge.tailFixed = held(le.a, le.e, true)
                edge.headFixed = held(le.b, le.e, false)
            }
            ledges.add(edge)
        }
        val dummies = IntArray(level.ports.size) { -1 }
        for (i in level.ports.indices) {
            val port = level.ports[i]
            if (port.side == start || port.side == opposite(start)) {
                val d = lnodes.size
                val ln = lnode(0.0, 0.0, if (port.side == start) Kind.START_PORT else Kind.END_PORT)
                ln.key = if (keyed) key[if (port.out) edges[port.e].dst else edges[port.e].src] else Double.NaN
                val hint = farHint
                ln.hint = if (port.hint.isNaN() && keyed && hint != null) hint(level, port) else port.hint
                lnodes.add(ln)
                dummies[i] = d
                val edge = if (port.out) ledge(local[port.inner], d) else ledge(d, local[port.inner])
                if (port.out) {
                    edge.startMark = edges[port.e].startMark && port.inner == edges[port.e].src
                    edge.tailDx = offset(port.inner, port.e, true)
                    edge.tailFixed = held(port.inner, port.e, true)
                } else {
                    edge.headDx = offset(port.inner, port.e, false)
                    edge.headFixed = held(port.inner, port.e, false)
                }
                ledges.add(edge)
            } else {
                lnodes[local[port.inner]].pin = if (port.side == Side.TOP || port.side == Side.LEFT) -1 else 1
            }
        }
        return Built(lnodes, ledges, dummies)
    }

    val ordered = ports > 1 && ports <= MAX_ORDERED_PORTS && edges.size <= MAX_ORDERED_EDGES

    var flat = order.size > 1 && ordered
    for (level in order) if (level.dir != rootDir) flat = false
    if (flat) {
        val vertical = rootDir == Dir.TB || rootDir == Dir.BT
        val leaf = IntArray(n) { -1 }
        val group = IntArray(n) { -1 }
        val flatNodes = ArrayList<LNode>()
        val of = IntList()
        val parent = IntList()
        for (i in 0 until n) {
            if (!nodes[i].isGroup) continue
            group[i] = parent.size
            parent.add(-1)
        }
        for (i in 0 until n) {
            val p = nodes[i].parent
            if (nodes[i].isGroup) {
                parent[group[i]] = if (p >= 0) group[p] else -1
            } else {
                leaf[i] = flatNodes.size
                flatNodes.add(lnode(if (vertical) nodes[i].w else nodes[i].h, if (vertical) nodes[i].h else nodes[i].w))
                of.add(if (p >= 0) group[p] else -1)
            }
        }
        val flatEdges = ArrayList<LEdge>()
        val ledgeOf = IntArray(edges.size) { -1 }
        for (ei in edges.indices) {
            val e = edges[ei]
            if (e.src == e.dst || leaf[e.src] < 0 || leaf[e.dst] < 0) continue
            ledgeOf[ei] = flatEdges.size
            flatEdges.add(ledge(leaf[e.src], leaf[e.dst], e.minlen, if (vertical) e.labelW else e.labelH, if (vertical) e.labelH else e.labelW))
        }
        val flatLayout = layered(flatNodes, flatEdges, opt.withGroups(LayeredGroups(of.toArray(), parent.toArray()), true), work)
        flatCrossings = min(flatLayout.crossings ?: 0L, flatLayout.declared ?: 0L)
        val sum = DoubleArray(n)
        val count = IntArray(n)
        // Last rank occupied by each group.
        val last = IntArray(n) { -1 }
        for (i in 0 until n) {
            if (leaf[i] < 0) continue
            key[i] = flatNodes[leaf[i]].x
            var p = nodes[i].parent
            while (p >= 0) {
                sum[p] += key[i]
                count[p]++
                last[p] = max(last[p], flatNodes[leaf[i]].rank)
                p = nodes[p].parent
            }
        }
        for (i in 0 until n) if (count[i] > 0) key[i] = sum[i] / count[i]
        // Order outgoing ports at the group's last rank; break ties using the next rank.
        farHint = { level: Level, port: PortEdge ->
            val le = ledgeOf[port.e]
            if (le < 0 || level.id < 0 || !port.out || port.side != opposite(startSide(level.dir))) {
                Double.NaN
            } else {
                val points = flatEdges[le].points
                var inside = key[edges[port.e].src]
                var outside = 0.0
                var k = 0
                while (k < points.size) {
                    if (points[k] == last[level.id].toDouble()) inside = points[k + 1]
                    if (points[k] == (last[level.id] + 1).toDouble()) outside = points[k + 1]
                    k += 2
                }
                inside + outside * 1e-6
            }
        }
    }

    // Reuse unchanged levels across layout attempts.
    val laid = HashMap<Int, ArrayList<Laid>>() // looked up only
    fun layOut(level: Level, lnodes: List<LNode>, ledges: List<LEdge>): Laid {
        if (!ordered) return Laid(DoubleArray(0), lnodes, ledges, layered(lnodes, ledges, opt, work))
        val given = DoubleList()
        for (ln in lnodes) {
            given.add(ln.w)
            given.add(ln.h)
            given.add(ln.kind.toDouble())
            given.add(ln.pin.toDouble())
            given.add(ln.hint)
            given.add(ln.key)
            given.add(ln.span)
        }
        for (le in ledges) {
            given.add(le.tail.toDouble())
            given.add(le.head.toDouble())
            given.add(le.minlen.toDouble())
            given.add(le.labelW)
            given.add(le.labelH)
            given.add(le.tailDx)
            given.add(le.headDx)
            given.add(if (le.tailFixed) 1.0 else 0.0)
            given.add(if (le.headFixed) 1.0 else 0.0)
            given.add(if (le.startMark) 1.0 else 0.0)
        }
        var past = laid[level.id]
        if (past == null) {
            past = ArrayList()
            laid[level.id] = past
        }
        for (p in past) {
            var same = p.given.size == given.size
            var i = 0
            while (same && i < given.size) {
                same = Js.same(p.given[i], given[i])
                i++
            }
            if (same) return p
        }
        val done = Laid(given.toArray(), lnodes, ledges, layered(lnodes, ledges, opt, work))
        past.add(done)
        return done
    }

    var total = CompoundResult(0.0, 0.0)
    fun place() {
        work.charge(n.toLong() + edges.size.toLong())
        // Rank parents first to determine which group sides edges cross.
        for (level in order) {
            for (port in level.ports) {
                if (nodes[port.inner].isGroup && endpointBelow(port.inner, edges[port.e], port.out)) {
                    levelAt(port.inner).port(port.e * 2 + (if (port.out) 0 else 1)).side = port.side
                }
            }
            if (level.edges.size == 0) continue
            var needed = false
            for (le in level.edges) {
                val e = edges[le.e]
                if ((nodes[le.a].isGroup && e.src != le.a) || (nodes[le.b].isGroup && e.dst != le.b)) needed = true
            }
            if (!needed) continue
            val unsized = build(level, false)
            orient(unsized.lnodes, unsized.ledges)
            rank(unsized.lnodes, unsized.ledges, 1)
            val start = startSide(level.dir)
            for (i in level.edges.indices) {
                val le = level.edges[i]
                val e = edges[le.e]
                val aAbove = !unsized.ledges[i].reversed
                if (nodes[le.a].isGroup && e.src != le.a) {
                    levelAt(le.a).port(le.e * 2).side = if (aAbove) opposite(start) else start
                }
                if (nodes[le.b].isGroup && e.dst != le.b) {
                    levelAt(le.b).port(le.e * 2 + 1).side = if (aAbove) start else opposite(start)
                }
            }
        }

        // Lay out children first so their sizes are known.
        for (q in order.size - 1 downTo 0) {
            val level = order[q]
            val group = if (level.id >= 0) nodes[level.id] else null
            val vertical = level.dir == Dir.TB || level.dir == Dir.BT
            val flip = level.dir == Dir.BT || level.dir == Dir.RL
            val built = build(level, true)
            val done = layOut(level, built.lnodes, built.ledges)
            val lnodes = done.lnodes
            val ledges = done.ledges
            val size = done.size
            val dummies = built.dummies
            val contentW = if (vertical) size.width else size.height
            val contentH = if (vertical) size.height else size.width
            val padX = group?.padX ?: 0.0
            val padTop = group?.padTop ?: 0.0
            val boxW = max(contentW + 2 * padX, group?.minW ?: 0.0)
            val boxH = contentH + padTop + (group?.padBottom ?: 0.0)
            val offX = (boxW - contentW) / 2
            val offY = padTop
            fun tx(lx: Double, ly: Double): Double = offX + (if (vertical) lx else if (flip) size.height - ly else ly)
            fun ty(lx: Double, ly: Double): Double = offY + (if (vertical) (if (flip) size.height - ly else ly) else lx)
            val axis = if (vertical) 0.0 else 1.0
            fun convert(points: DoubleArray): DoubleList {
                val out = DoubleList(points.size / 2 * 3 + 3)
                var i = 0
                while (i < points.size) {
                    out.add(tx(points[i], points[i + 1]))
                    out.add(ty(points[i], points[i + 1]))
                    out.add(axis)
                    i += 2
                }
                return out
            }

            for (i in 0 until level.items.size) {
                val item = level.items[i]
                nodes[item].x = tx(lnodes[i].x, lnodes[i].y)
                nodes[item].y = ty(lnodes[i].x, lnodes[i].y)
            }
            for (i in level.edges.indices) {
                val le = level.edges[i]
                val edge = ledges[i]
                level.routes[le.e] = convert(edge.points).toArray()
                val e = edges[le.e]
                if (e.labelW > 0) {
                    e.labelX = tx(edge.labelX, edge.labelY)
                    e.labelY = ty(edge.labelX, edge.labelY)
                }
            }
            var k = level.edges.size
            for (i in level.ports.indices) {
                val port = level.ports[i]
                val item = nodes[port.inner]
                if (dummies[i] >= 0) {
                    val route = convert(ledges[k++].points)
                    val at = if (port.out) route.size - 3 else 0
                    var bx = route[at]
                    var by = route[at + 1]
                    if (port.side == Side.TOP) {
                        by = 0.0
                    } else if (port.side == Side.BOTTOM) {
                        by = boxH
                    } else if (port.side == Side.LEFT) {
                        bx = 0.0
                    } else {
                        bx = boxW
                    }
                    port.px = bx
                    port.py = by
                    if (port.out) {
                        route.add(bx)
                        route.add(by)
                        route.add(axis)
                        port.route = route.toArray()
                    } else {
                        // `route.unshift(bx, by, axis)`.
                        val withStart = DoubleArray(route.size + 3)
                        withStart[0] = bx
                        withStart[1] = by
                        withStart[2] = axis
                        for (t in 0 until route.size) withStart[t + 3] = route[t]
                        port.route = withStart
                    }
                    continue
                }
                var ix = item.x
                var iy = item.y
                if (item.isGroup && endpointBelow(port.inner, edges[port.e], port.out)) {
                    val inner = levelAt(port.inner).port(port.e * 2 + (if (port.out) 0 else 1))
                    ix += inner.px - item.w / 2
                    iy += inner.py - item.h / 2
                } else if (port.side == Side.TOP) {
                    iy -= item.h / 2
                } else if (port.side == Side.BOTTOM) {
                    iy += item.h / 2
                } else if (port.side == Side.LEFT) {
                    ix -= item.w / 2
                } else {
                    ix += item.w / 2
                }
                var bx = ix
                var by = iy
                if (port.side == Side.TOP) {
                    by = 0.0
                } else if (port.side == Side.BOTTOM) {
                    by = boxH
                } else if (port.side == Side.LEFT) {
                    bx = 0.0
                } else {
                    bx = boxW
                }
                val a = if (port.side == Side.TOP || port.side == Side.BOTTOM) 0.0 else 1.0
                port.px = bx
                port.py = by
                port.route = if (port.out) doubleArrayOf(ix, iy, a, bx, by, a) else doubleArrayOf(bx, by, a, ix, iy, a)
            }

            if (group != null) {
                group.w = boxW
                group.h = boxH
            } else {
                total = CompoundResult(boxW, boxH)
            }
        }

        for (level in order) {
            val ox = level.x
            val oy = level.y
            for (t in 0 until level.items.size) {
                val item = level.items[t]
                val node = nodes[item]
                node.x += ox
                node.y += oy
                if (node.isGroup) {
                    val child = levelAt(item)
                    child.x = node.x - node.w / 2
                    child.y = node.y - node.h / 2
                }
            }
        }

        fun append(route: DoubleList, part: DoubleArray, ox: Double, oy: Double) {
            var i = 0
            while (i < part.size) {
                val x = part[i] + ox
                val y = part[i + 1] + oy
                val len = route.size
                if (len >= 3 && abs(route[len - 3] - x) < 0.01 && abs(route[len - 2] - y) < 0.01) {
                    i += 3
                    continue
                }
                route.add(x)
                route.add(y)
                route.add(part[i + 2])
                i += 3
            }
        }

        for (level in order) {
            for (le in level.edges) {
                val e = edges[le.e]
                val route = DoubleList()
                val outward = ArrayList<Level>()
                var item = e.src
                while (nodes[item].parent != level.id) {
                    outward.add(levelAt(nodes[item].parent))
                    item = nodes[item].parent
                }
                for (lv in outward) append(route, lv.port(le.e * 2).route, lv.x, lv.y)
                append(route, level.routes[le.e] ?: DoubleArray(0), level.x, level.y)
                val inward = ArrayList<Level>()
                item = e.dst
                while (nodes[item].parent != level.id) {
                    inward.add(levelAt(nodes[item].parent))
                    item = nodes[item].parent
                }
                for (i in inward.size - 1 downTo 0) {
                    append(route, inward[i].port(le.e * 2 + 1).route, inward[i].x, inward[i].y)
                }
                e.route = route.toArray()
                if (e.labelW > 0) {
                    e.labelX += level.x
                    e.labelY += level.y
                }
            }
        }
    }
    // The flat layout ignores group boxes, so independent ordering may yield fewer crossings.
    val style = styleOf(opt)
    keyed = flat
    place()
    var crossings = -1L
    if (flat) {
        crossings = routeCrossings(nodes, edges, style, work)
        if (crossings > flatCrossings * FLAT_SLACK + FLAT_SPARE) {
            val first = snapshot(nodes, edges, order, total)
            keyed = false
            place()
            val own = routeCrossings(nodes, edges, style, work)
            if (own >= crossings) {
                keyed = true
                total = restore(first, nodes, edges, order)
            } else {
                crossings = own
            }
        }
    }

    // Refine port order using routes outside each group. Skip this if independent ordering won;
    // it rarely helps enough to justify another layout.
    if (keyed == flat && ordered) {
        var again = false
        for (level in order) {
            if (level.id < 0) continue
            val box = nodes[level.id]
            val vertical = level.dir == Dir.TB || level.dir == Dir.BT
            val end = opposite(startSide(level.dir))
            // Upstream's `seen` pairs: where each port is along the border, and its hint.
            val seenAt = DoubleList()
            val seenHint = DoubleList()
            for (port in level.ports) {
                if (port.side != end) continue
                // Skip the straight run out of the port to find where the edge turns.
                val route = edges[port.e].route
                val bx = level.x + port.px
                val by = level.y + port.py
                var at = -1
                var k = 0
                while (k < route.size && (at < 0 || port.out)) {
                    if (abs(route[k] - bx) < 0.01 && abs(route[k + 1] - by) < 0.01) at = k
                    k += 3
                }
                if (at < 0) continue
                val a = if (vertical) 0 else 1
                var next = if (port.out) at + 3 else at - 3
                while (next >= 0 && next < route.size && abs(route[next + a] - route[at + a]) < IN_LINE) next += if (port.out) 3 else -3
                if (next < 0 || next >= route.size) continue
                port.hint = route[next + a] - (if (vertical) box.x - box.w / 2 else box.y - box.h / 2)
                seenAt.add(if (vertical) port.px else port.py)
                seenHint.add(port.hint)
            }
            val seen = IntArray(seenAt.size) { it }
            StableSort.sort(seen, 0, seen.size) { p, q -> Js.order(seenAt[p] - seenAt[q]) }
            for (i in 1 until seen.size) if (seenHint[seen[i - 1]] > seenHint[seen[i]]) again = true
        }
        if (again) {
            val before = if (crossings >= 0) crossings else routeCrossings(nodes, edges, style, work)
            val first = if (before > 0) snapshot(nodes, edges, order, total) else null
            if (first != null) {
                place()
                if (routeCrossings(nodes, edges, style, work) >= before) total = restore(first, nodes, edges, order)
            }
        }
    }

    for (t in 0 until stray.size) {
        val e = edges[stray[t]]
        val a = nodes[e.src]
        val b = nodes[e.dst]
        e.route = doubleArrayOf(a.x, a.y, 0.0, b.x, b.y, 0.0)
        e.labelX = (a.x + b.x) / 2
        e.labelY = (a.y + b.y) / 2
    }
    for (t in 0 until loops.size) {
        val e = edges[loops[t]]
        val node = nodes[e.src]
        e.labelX = node.x + node.w / 2 + 28 + e.labelW / 2
        e.labelY = node.y
    }

    return total
}
