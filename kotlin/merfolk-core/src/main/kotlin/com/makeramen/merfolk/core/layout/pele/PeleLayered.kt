package com.makeramen.merfolk.core.layout.pele

import com.makeramen.merfolk.core.Js
import com.makeramen.merfolk.core.StableSort
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// Ported from obsidianmd/pele@3a2f075 (1.13.0), src/layout/layered.ts.
// Copyright (c) 2026 kepano. MIT License; the full notice is in THIRD_PARTY_NOTICES.md.
//
// Internal. A line-by-line port: the same functions, in the same order, with the same names and
// comments, so an upstream diff can be applied by hand. Port changes line by line to the Swift twin.
// Differences from upstream, all without effect on the result:
//  - typed arrays are IntArray/DoubleArray; Uint8Array flags are IntArray or BooleanArray;
//  - JavaScript arrays of numbers are IntList/DoubleList; sorts go through StableSort (Js.kt);
//  - a Set or Map that is only looked up is a HashSet/HashMap or a flag array; none is iterated;
//  - functions that return two numbers return them one at a time, or in a small array;
//  - [Work] is charged at loop level (PeleLayout.kt) and throws [Stopped] to end the layout;
//  - crossing counts are Long.
// Two differences with effect, merfolk's own. An edge can have a mark at its start (`<-->`, `x--x`,
// `o--o`), which upstream draws but does not lay out for. Such an end ([LEdge.startMark]) is
// End.MARKED rather than End.LEAVES, and gets a place of its own on its side (`sideEnds`), as the
// end of an edge into a node does at first; ends that leave side by side otherwise share one place
// when the side is short, and their marks would be drawn on top of each other. And where a run of
// ends that may move cannot fit between an end held in place (an edge through a group's border, at
// its member's place) and the side's start or end, or another held end, upstream centres the run on
// the room it has, which can put ends past the side, off the group's outline. There `settle`
// squeezes the run into that room instead, its ends closer than their pitch, and where there is no
// room keeps it on the side. Without start marks or such runs the result is upstream's.
//
// Layered (Sugiyama-style) layout of one flat graph. Ranks run down the y axis; callers
// rotate the result for other directions.
//
// What the layout of edges aims for, most important first. Where two aims pull apart, the one
// higher up decides, and each names where it is carried out.
//
// 1. Lines can be told apart. No two touch or run along each other, and none runs through a
//    node or a label. Ends on one side of a node have places of their own (`spread`), and
//    curves that would pass within a few pixels turn at levels of their own (`assignTracks`).
// 2. Lines cross as little as the order of the nodes allows (`reduceCrossings`, and the order
//    of the levels in `assignTracks`).
// 3. An edge takes the shortest and simplest way: straight if it can, else one curve, else a
//    curve with a level run. One that passes several ranks runs in line with one of its ends
//    and turns once, at the other (`alignLabels`, `straighten`). Ends slide along their sides,
//    and nodes move a little, where that makes an edge straight (`settle`, `snap`).
// 4. An edge meets the middle of a side. An end with a side to itself stays there, and ends
//    that share a side sit around the middle in the order of where they lead. An end moves off
//    the middle only for the aims above (`settle`).
// 5. The drawing is balanced, and what is alike is drawn alike. A label sits midway along the
//    line that shows, the curves either side of it have much the same room to turn in, and a gap
//    whose curves mostly cross has them all as the same plain curve rather than each on a
//    level of its own (`headRoom` in `layered`, the crossed gaps in `assignTracks`).
// 6. An edge leaves and reaches a node square to it, and an arrowhead points straight at the
//    node (`routePath` in svg/edges.ts, which draws the routes).
// 7. Nodes keep the order they were written in, where nothing above says otherwise.
// 8. The drawing stays compact. A gap between ranks grows only to hold the levels in it, or
//    to let curves that cross do so at a clear angle.

/** Upstream's `const enum Kind`. */
internal object Kind {
    const val NODE: Int = 0
    const val DUMMY: Int = 1
    const val LABEL: Int = 2
    const val START_PORT: Int = 3
    const val END_PORT: Int = 4
}

internal class LNode(var w: Double, var h: Double, var kind: Int) {
    var pin: Int = 0

    // Port's cross-flow destination; NaN if unknown. Fully hinted port ranks keep this order.
    var hint: Double = Double.NaN

    // Initial cross-flow position; NaN if unknown. Used only when every node in a rank has one.
    var key: Double = Double.NaN

    // How much of the side that edges meet may be shared out between them; 0 keeps them all at its middle.
    var span: Double = 0.0
    var x: Double = 0.0
    var y: Double = 0.0
    var rank: Int = 0
}

internal class LEdge(var tail: Int, var head: Int, var minlen: Int, var labelW: Double, var labelH: Double) {
    var tailDx: Double = 0.0
    var headDx: Double = 0.0

    // An end that is held where its offset puts it, and takes no part in sharing out a node's side.
    var tailFixed: Boolean = false
    var headFixed: Boolean = false
    var reversed: Boolean = false

    // merfolk's: the edge has a mark at its tail, so that end never shares a place (see the top).
    var startMark: Boolean = false
    var points: DoubleArray = DoubleArray(0)
    var labelX: Double = 0.0
    var labelY: Double = 0.0
}

/** Keep each group contiguous within ranks. [of] maps nodes to groups; [parent] maps groups to parents. Both use -1 for none. */
internal class LayeredGroups(val of: IntArray, val parent: IntArray)

internal class LayeredOptions(
    val nodeSep: Double,
    val edgeSep: Double,
    val rankSep: Double,
    val portSep: Double,
    // Route edges at right angles, each on a track of its own across the gap between two ranks.
    val tracks: Boolean = false,
    // Draw every edge straight from point to point: none is given a level to turn onto.
    val straight: Boolean = false,
    // The caller sets the ends of the edges on one side of a node apart itself, so two edges
    // between the same two nodes need no bend to keep them from being drawn as one.
    val apart: Boolean = false,
    // The room that the marker at the head of an edge takes. A rank of labels whose edges all
    // head the same way sits half of this nearer their tails, so that each label is midway along
    // the line that shows, and the curves either side of it have the same room to turn in.
    // Upstream's optional `headRoom`, read as `headRoom ?? 0`.
    val headRoom: Double = 0.0,
    // Keep each group contiguous within ranks.
    val groups: LayeredGroups? = null,
    // Compute cross-flow positions in `x` without full routing.
    val orderOnly: Boolean = false,
) {
    /** `{ ...opt, groups, orderOnly }`. */
    fun withGroups(groups: LayeredGroups, orderOnly: Boolean): LayeredOptions =
        LayeredOptions(nodeSep, edgeSep, rankSep, portSep, tracks, straight, apart, headRoom, groups, orderOnly)
}

internal class LayeredResult(
    val width: Double,
    val height: Double,
    // With `orderOnly`: final crossings and crossings before grouping or reordering.
    val crossings: Long? = null,
    val declared: Long? = null,
)

internal fun lnode(w: Double, h: Double, kind: Int = Kind.NODE): LNode = LNode(w, h, kind)

internal fun ledge(tail: Int, head: Int, minlen: Int = 1, labelW: Double = 0.0, labelH: Double = 0.0): LEdge =
    LEdge(tail, head, minlen, labelW, labelH)

private const val MAX_SWEEPS = 24

// An edge gets a bend point in every rank it skips. Past this many, the longest edges are
// drawn as one direct curve instead, which keeps huge graphs from exhausting time and memory.
private const val MAX_DUMMIES = 20000

// The room between two edges that meet one side of a node, and the least that keeps their arrowheads apart.
private const val PORT_PITCH = 16.0
private const val MIN_PITCH = 8.0

// Where edges are not given levels, a gap between ranks grows to keep the edges that cross it at
// least this steep, up to this many times its usual height. Shallower than that, the edges of a
// wide rank are hard to tell apart.
private const val MIN_SLOPE = 0.125
private const val MAX_GAP = 3.0

// Tracks: the room kept clear between a rank and the nearest track, the room between two tracks
// when the gap has to grow to hold them, and the most they spread to when it has room to spare.
private const val TRACK_MARGIN = 18.0
private const val TRACK_PITCH = 10.0
private const val TRACK_SPREAD = 14.0

// A curve is one plain S unless it runs more than this many times as far across as the gap is
// high, and so does another that it would run along. Then each turns onto a level of its own
// to run across on. The levels of a gap keep this far from its ranks, to leave room to turn
// in, and from each other.
private const val LEVEL_WIDE = 2.0
private const val LEVEL_MARGIN = 28.0
private const val LEVEL_PITCH = 12.0

// Two plain curves that would pass too near each other turn at levels of their own as well:
// nearer than LEVEL_CLEAR where one of them runs far across, since it stays near the other for
// a long way, and otherwise nearer than LEVEL_TOUCH. LEVEL_LEAD is the room a plain curve is
// taken to keep straight at each end of its gap.
private const val LEVEL_LEAD = 12.0
private const val LEVEL_CLEAR = 8.0
private const val LEVEL_TOUCH = 4.0

// Levels tell apart curves that run alongside each other. Where the curves of a gap cross each
// other more often than that, runs along levels only make the crossings long and shallow, so
// each curve is one plain S instead, and the gap is made this many times as tall as its widest
// curve runs across (and no taller than MAX_GAP allows), for them to cross at a clear angle.
private const val CROSSED_SLOPE = 0.5

// How far out of line two points may be and still count as in line.
private const val IN_LINE = 0.5

// How far apart two edges may be at both ends and still count as twins.
private const val TWIN = 1.0

// A node, with whatever it is already in line with, moves this far at most to bring one more of
// its edges into line.
private const val SNAP = 12.0

// Bends with no node in line with them move this far at most to bring an edge into line.
private const val BEND_SNAP = 24.0

// An end that cannot be brought into line leans towards where its edge goes, but keeps this far
// from the ends of the part of its side that edges spread along. On a narrow node that leaves
// it in the middle.
private const val LEAN_CLEAR = 40.0

// Past this many edges across one gap, tracks are given out in a plain order: weighing every
// pair of edges against each other would take too long.
private const val MAX_WEIGHED = 400

// Curve-sampling buffers. Upstream shares two across layouts; here each assignTracks call has its
// own, so layouts on different threads cannot meet.
private const val SAMPLES = 16

/** Upstream's `const enum End`. */
private object End {
    const val HELD: Int = 0
    const val LEAVES: Int = 1
    const val ARRIVES: Int = 2

    // merfolk's: the end of an edge with a mark at its start, where it leaves its node.
    const val MARKED: Int = 3
}

// merfolk's: what the tail of [e] is to its node, where it leaves it.
private fun leavingKind(e: LEdge): Int = if (e.startMark) End.MARKED else End.LEAVES

private fun isDummy(kind: Int): Boolean = kind == Kind.DUMMY || kind == Kind.LABEL

private fun sortRange(list: IntArray, from: Int, to: Int, key: IntArray) {
    for (i in from + 1 until to) {
        val item = list[i]
        val k = key[item]
        var j = i - 1
        while (j >= from && (key[list[j]] > k || (key[list[j]] == k && list[j] > item))) {
            list[j + 1] = list[j]
            j--
        }
        list[j + 1] = item
    }
}

// Avoid the comparator overhead of built-in sort.
private fun sortByBary(list: IntArray, count: Int, bary: DoubleArray, pos: IntArray, right: Boolean, spare: IntArray) {
    fun before(a: Int, b: Int): Boolean = bary[a] < bary[b] || (bary[a] == bary[b] && (if (right) pos[a] > pos[b] else pos[a] < pos[b]))
    val run = 8
    var s = 0
    while (s < count) {
        val end = min(count, s + run)
        for (i in s + 1 until end) {
            val item = list[i]
            var j = i - 1
            while (j >= s && before(item, list[j])) {
                list[j + 1] = list[j]
                j--
            }
            list[j + 1] = item
        }
        s += run
    }
    var from = list
    var to = spare
    var width = run
    while (width < count) {
        var t = 0
        while (t < count) {
            val mid = min(count, t + width)
            val end = min(count, t + 2 * width)
            var i = t
            var j = mid
            var k = t
            while (i < mid && j < end) {
                if (before(from[j], from[i])) {
                    to[k++] = from[j++]
                } else {
                    to[k++] = from[i++]
                }
            }
            while (i < mid) to[k++] = from[i++]
            while (j < end) to[k++] = from[j++]
            t += 2 * width
        }
        val swap = from
        from = to
        to = swap
        width *= 2
    }
    if (from !== list) for (i in 0 until count) list[i] = from[i]
}

internal fun layered(nodes: List<LNode>, edges: List<LEdge>, opt: LayeredOptions, work: Work): LayeredResult {
    val real = nodes.size
    if (real == 0) return LayeredResult(0.0, 0.0)
    val m = edges.size
    if (real == 1 && m == 0 && nodes[0].kind == Kind.NODE) {
        val node = nodes[0]
        node.rank = 0
        node.x = node.w / 2
        node.y = node.h / 2
        return LayeredResult(node.w, node.h)
    }
    work.charge(real.toLong() + m.toLong())

    // Every edge gets a middle rank of its own when labels or parallel edges need the room.
    var step = 1
    if (m > 0) {
        val seen = HashSet<Long>() // looked up only
        for (e in edges) {
            val a = min(e.tail, e.head)
            val b = max(e.tail, e.head)
            val key = a.toLong() * real.toLong() + b.toLong()
            if (e.labelW > 0 || seen.contains(key)) {
                step = 2
                break
            }
            seen.add(key)
        }
    }

    orient(nodes, edges)
    rank(nodes, edges, step)

    val span = IntArray(m)
    var dummies = 0L
    for (ei in 0 until m) {
        val e = edges[ei]
        span[ei] = abs(nodes[e.head].rank - nodes[e.tail].rank)
        if (span[ei] > 1) dummies += (span[ei] - 1).toLong()
    }
    val direct = BooleanArray(m)
    if (dummies > MAX_DUMMIES) {
        val longest = IntList()
        for (ei in 0 until m) if (span[ei] > 1) longest.add(ei)
        StableSort.sort(longest) { a, b -> if (span[b] != span[a]) span[b] - span[a] else a - b }
        for (k in 0 until longest.size) {
            val ei = longest[k]
            if (dummies <= MAX_DUMMIES) break
            direct[ei] = true
            dummies -= (span[ei] - 1).toLong()
        }
    }

    val n = real + dummies.toInt()
    val W = DoubleArray(n)
    val H = DoubleArray(n)
    val KIND = IntArray(n)
    val RANK = IntArray(n)
    var maxRank = 0
    for (i in 0 until real) {
        val node = nodes[i]
        W[i] = node.w
        H[i] = node.h
        KIND[i] = node.kind
        RANK[i] = node.rank
        if (node.rank > maxRank) maxRank = node.rank
    }

    // The graph that gets ordered and positioned: every edge cut into rank-to-rank segments.
    var segments = 0
    for (ei in 0 until m) if (!direct[ei]) segments += span[ei]
    work.charge(n.toLong() + segments.toLong())
    val EF = IntArray(segments)
    val ET = IntArray(segments)
    val EFD = DoubleArray(segments)
    val ETD = DoubleArray(segments)
    val firstDummy = IntArray(m) { -1 }
    // Which way the edges with a label in each rank head: 1 down, 2 up, 3 both.
    val heads = IntArray(maxRank + 1)
    val labelNode = IntArray(m) { -1 }
    var spans = false
    for (i in 0 until real) if (nodes[i].span > 0 && nodes[i].kind == Kind.NODE) spans = true
    // What each segment's end is to the node it meets, for the ends that may move along the node's side.
    val EFK: IntArray? = if (spans) IntArray(segments) else null
    val ETK: IntArray? = if (spans) IntArray(segments) else null
    val firstSeg = IntArray(m) { -1 }
    val lastSeg = IntArray(m) { -1 }
    val KEY = DoubleArray(n) { Double.NaN }
    for (i in 0 until real) KEY[i] = nodes[i].key
    var offsets = false
    run {
        var next = real
        var ce = 0
        for (ei in 0 until m) {
            if (direct[ei]) continue
            val e = edges[ei]
            val a = if (e.reversed) e.head else e.tail
            val b = if (e.reversed) e.tail else e.head
            val aDx = if (e.reversed) e.headDx else e.tailDx
            val bDx = if (e.reversed) e.tailDx else e.headDx
            if (aDx != 0.0 || bDx != 0.0) offsets = true
            val ra = RANK[a]
            val rb = RANK[b]
            var labelRank = -1
            if (e.labelW > 0) {
                // The label goes halfway along. An edge that passes ranks of nodes on its way has its
                // label in one of those, beside the nodes, where it takes no height of its own: the one
                // halfway, or of the two either side of halfway, the one nearer the node the edge starts
                // from, which is the lower when the edge runs against the flow. An edge between two
                // neighbouring ranks has its label in the rank between them.
                labelRank = ra + ((rb - ra) shr 1)
                if (step == 2 && rb - ra >= 4) {
                    if ((labelRank and 1) == 1) labelRank += if (e.reversed) 1 else -1
                } else if (step == 2 && (labelRank and 1) == 0) {
                    labelRank += if (e.reversed) 1 else -1
                }
            }
            var prev = a
            if (rb - ra > 1) firstDummy[ei] = next
            firstSeg[ei] = ce
            if (EFK != null && !(if (e.reversed) e.headFixed else e.tailFixed)) EFK[ce] = if (e.reversed) End.ARRIVES else leavingKind(e)
            for (r in ra + 1 until rb) {
                val d = next++
                RANK[d] = r
                KEY[d] = KEY[a] + ((KEY[b] - KEY[a]) * (r - ra)) / (rb - ra)
                if (r == labelRank) {
                    W[d] = e.labelW
                    H[d] = e.labelH
                    KIND[d] = Kind.LABEL
                    labelNode[ei] = d
                    heads[r] = heads[r] or (if (e.reversed) 2 else 1)
                } else {
                    KIND[d] = Kind.DUMMY
                }
                EF[ce] = prev
                ET[ce] = d
                EFD[ce] = if (prev == a) aDx else 0.0
                ce++
                prev = d
            }
            EF[ce] = prev
            ET[ce] = b
            EFD[ce] = if (prev == a) aDx else 0.0
            ETD[ce] = bDx
            if (ETK != null && !(if (e.reversed) e.tailFixed else e.headFixed)) ETK[ce] = if (e.reversed) leavingKind(e) else End.ARRIVES
            lastSeg[ei] = ce
            ce++
        }
    }

    // Bends belong to the innermost group containing both edge endpoints.
    var GRP: IntArray? = null
    val groups = opt.groups
    if (groups != null) {
        val of = groups.of
        val parent = groups.parent
        val grp = IntArray(n)
        GRP = grp
        for (i in 0 until real) grp[i] = of[i]
        fun depth(start: Int): Int {
            var gr = start
            var d = 0
            while (gr >= 0) {
                d++
                gr = parent[gr]
            }
            return d
        }
        fun lca(x0: Int, y0: Int): Int {
            var x = x0
            var y = y0
            var dx = depth(x)
            var dy = depth(y)
            while (dx > dy) {
                x = parent[x]
                dx--
            }
            while (dy > dx) {
                y = parent[y]
                dy--
            }
            while (x != y) {
                x = parent[x]
                y = parent[y]
            }
            return x
        }
        for (ei in 0 until m) {
            if (firstDummy[ei] < 0) continue
            val e = edges[ei]
            val gr = lca(of[e.tail], of[e.head])
            val end = firstDummy[ei] + span[ei] - 1
            for (d in firstDummy[ei] until end) grp[d] = gr
        }
    }

    val succStart = IntArray(n + 1)
    val predStart = IntArray(n + 1)
    for (e in 0 until segments) {
        succStart[EF[e] + 1]++
        predStart[ET[e] + 1]++
    }
    for (i in 0 until n) {
        succStart[i + 1] += succStart[i]
        predStart[i + 1] += predStart[i]
    }
    val succE = IntArray(segments)
    val predE = IntArray(segments)
    run {
        val sf = succStart.copyOf(n)
        val pf = predStart.copyOf(n)
        for (e in 0 until segments) {
            succE[sf[EF[e]]++] = e
            predE[pf[ET[e]]++] = e
        }
    }

    val layerStart = IntArray(maxRank + 2)
    for (i in 0 until n) layerStart[RANK[i] + 1]++
    for (r in 0..maxRank) layerStart[r + 1] += layerStart[r]
    val order = IntArray(n)
    val pos = IntArray(n)

    // Initial order: depth-first from the top so that subtrees start out contiguous.
    run {
        val byRank = IntArray(n)
        val fill = layerStart.copyOf(maxRank + 1)
        for (i in 0 until n) byRank[fill[RANK[i]]++] = i
        for (r in 0..maxRank) fill[r] = layerStart[r]
        val visited = BooleanArray(n)
        val stack = IntList()
        for (k in 0 until n) {
            if (visited[byRank[k]]) continue
            stack.add(byRank[k])
            while (!stack.isEmpty()) {
                val v = stack.removeLast()
                if (visited[v]) continue
                visited[v] = true
                order[fill[RANK[v]]++] = v
                var j = succStart[v + 1] - 1
                while (j >= succStart[v]) {
                    val w = ET[succE[j]]
                    if (!visited[w]) stack.add(w)
                    j--
                }
            }
        }
    }

    // `layer.sort((a, b) => key(a) - key(b) || index.get(a) - index.get(b))`, with the index as
    // each node's place in the rank before sorting.
    val rankKeys = DoubleArray(n)
    fun sortLayer(r: Int) {
        val s = layerStart[r]
        val e = layerStart[r + 1]
        val layer = order.copyOfRange(s, e)
        val index = IntArray(e - s) { it }
        StableSort.sort(index, 0, e - s) { a, b ->
            val d = rankKeys[layer[a]] - rankKeys[layer[b]]
            if (d < 0.0) -1 else if (d > 0.0) 1 else a - b
        }
        for (i in 0 until e - s) order[s + i] = layer[index[i]]
    }
    fun sortRank(r: Int, useHint: Boolean): Boolean {
        val s = layerStart[r]
        val e = layerStart[r + 1]
        if (e - s < 2) return false
        for (i in s until e) {
            val v = order[i]
            val k = if (useHint) {
                if (v < real && (nodes[v].kind == Kind.START_PORT || nodes[v].kind == Kind.END_PORT)) nodes[v].hint else Double.NaN
            } else {
                KEY[v]
            }
            if (k.isNaN()) return false
            rankKeys[v] = k
        }
        sortLayer(r)
        return true
    }
    for (r in 0..maxRank) sortRank(r, false)

    var pinned = false
    for (i in 0 until real) if (nodes[i].pin != 0) pinned = true
    if (pinned) {
        for (r in 0..maxRank) {
            for (i in layerStart[r] until layerStart[r + 1]) {
                val v = order[i]
                rankKeys[v] = (if (v < real) nodes[v].pin else 0).toDouble()
            }
            sortLayer(r)
        }
    }
    // Preserve port order to avoid crossings outside the group.
    val fixed = IntArray(maxRank + 1)
    for (r in intArrayOf(0, maxRank)) if (sortRank(r, true)) fixed[r] = 1
    fun setPositions() {
        for (r in 0..maxRank) {
            val s = layerStart[r]
            for (i in s until layerStart[r + 1]) pos[order[i]] = i - s
        }
    }
    setPositions()

    val g = Graph(n, real, maxRank, W, KIND, RANK, EF, ET, EFD, ETD, succStart, succE, predStart, predE, layerStart, order, pos, offsets, fixed, GRP, opt.groups?.parent)

    var crossings = 0L
    var declared = 0L
    if (segments > 0 && maxRank > 0) {
        val counts = reduceCrossings(g, nodes, work)
        crossings = counts[0]
        declared = counts[1]
        setPositions()
    }
    if (opt.orderOnly) {
        // Points are (rank, cross-flow position) pairs.
        val at = position(g, opt, work)
        for (i in 0 until real) nodes[i].x = at[i]
        for (ei in 0 until m) {
            val e = edges[ei]
            val a = if (e.reversed) e.head else e.tail
            val b = if (e.reversed) e.tail else e.head
            val pts = DoubleList()
            pts.add(RANK[a].toDouble())
            pts.add(at[a])
            if (!direct[ei] && firstDummy[ei] >= 0) {
                val end = firstDummy[ei] + span[ei] - 1
                for (d in firstDummy[ei] until end) {
                    pts.add(RANK[d].toDouble())
                    pts.add(at[d])
                }
            }
            pts.add(RANK[b].toDouble())
            pts.add(at[b])
            e.points = pts.toArray()
        }
        return LayeredResult(0.0, 0.0, crossings, declared)
    }

    if (EFK != null && ETK != null) spread(g, nodes, EFK, ETK)

    val xs = position(g, opt, work)

    val empty = emptyRanks(g)
    if (EFK != null && ETK != null) {
        val free = freeEnds(g, EFK, ETK)
        alignLabels(g, nodes, xs, free, opt, empty)
        settle(g, nodes, xs, EFK, ETK, free, empty, work)
        snap(g, xs, empty, opt, work)
        for (ei in 0 until m) {
            if (direct[ei]) continue
            val e = edges[ei]
            val aDx = EFD[firstSeg[ei]]
            val bDx = ETD[lastSeg[ei]]
            e.tailDx = if (e.reversed) bDx else aDx
            e.headDx = if (e.reversed) aDx else bDx
        }
    }

    alignPorts(g, xs, empty)

    // A rank that holds nothing but the bends of edges is only there because some other edge has a
    // label or a twin. Its bends move onto the straight line between the ends of their edges, and
    // one that gets there is left out of the route, so that the edge is drawn as a single curve.
    val onLine = BooleanArray(n)
    if (empty != null && !opt.tracks) straighten(g, xs, empty, firstDummy, span, if (opt.apart) 0.0 else opt.edgeSep, onLine)
    if (!opt.tracks) pastLabels(g, xs, firstDummy, span, opt.edgeSep, onLine)
    // An edge is cut where it passes a rank that holds something, and each piece crosses one gap.
    // With `tracks`, every piece that does not run straight gets a track to run across on at
    // right angles. Otherwise, where edges spread along their nodes, a piece gets one only if it
    // needs a level to turn onto. `pieceStart` gives every edge's run of pieces.
    val pieceStart = IntArray(m + 1)
    val pieces: Pieces? = if (opt.tracks || (EFK != null && !opt.straight)) Pieces() else null
    val trackCount = IntArray(maxRank + 1)
    if (pieces != null) {
        for (ei in 0 until m) {
            pieceStart[ei] = pieces.from.size
            if (direct[ei]) continue
            val d0 = firstDummy[ei]
            // An edge that keeps a bend to stay clear of its twin is drawn through the bend, as it is.
            var twin = false
            val end = if (d0 < 0) d0 else d0 + span[ei] - 1
            for (d in d0 until end) {
                // So is one that has a bend left out in a rank of labels: its curve crosses that rank.
                val bare = empty != null && empty[RANK[d]] == 1
                if (!opt.tracks && bare != onLine[d]) twin = true
            }
            if (twin) continue
            var x = xs[EF[firstSeg[ei]]] + EFD[firstSeg[ei]]
            var rank = RANK[EF[firstSeg[ei]]]
            for (d in d0 until end) {
                if (empty != null && empty[RANK[d]] != 0) continue
                pieces.from.add(x)
                pieces.to.add(xs[d])
                pieces.rank.add(rank)
                pieces.lower.add(d)
                x = xs[d]
                rank = RANK[d]
            }
            pieces.from.add(x)
            pieces.to.add(xs[ET[lastSeg[ei]]] + ETD[lastSeg[ei]])
            pieces.rank.add(rank)
            pieces.lower.add(-1)
        }
        pieceStart[m] = pieces.from.size
    }

    // Ranks that hold only border ports or their pass-through dummies need little room of their own.
    fun portOnly(r: Int, kind: Int): Boolean {
        var found = false
        for (i in layerStart[r] until layerStart[r + 1]) {
            val k = KIND[order[i]]
            if (k == kind) {
                found = true
            } else if (k != Kind.DUMMY) {
                return false
            }
        }
        return found
    }
    val startRanks = if (portOnly(0, Kind.START_PORT)) step else 0
    val endRanks = if (portOnly(maxRank, Kind.END_PORT)) step else 0
    // The longest way across that any edge travels in the gap below each rank.
    val run = DoubleArray(maxRank + 1)
    for (e in 0 until segments) {
        val across = abs(xs[EF[e]] + EFD[e] - xs[ET[e]] - ETD[e])
        if (across > run[RANK[EF[e]]]) run[RANK[EF[e]]] = across
    }
    val bandTop = DoubleArray(maxRank + 1)
    val bandBottom = DoubleArray(maxRank + 1)
    fun usual(r: Int): Double = (if (r < startRanks || r >= maxRank - endRanks) opt.portSep else opt.rankSep) / step
    // The room under each rank. Edges that are not cut into pieces need more where they run far across.
    val gapUnder = DoubleArray(maxRank + 1)
    for (r in 0 until maxRank) {
        gapUnder[r] = if (pieces != null) usual(r) else max(usual(r), min((MAX_GAP * opt.rankSep) / step, run[r] * MIN_SLOPE))
    }
    // A rank between two ranks of nodes, which holds labels and bends only.
    val between = IntArray(maxRank + 1) { 1 }
    for (i in 0 until real) between[RANK[i]] = 0
    for (r in 1 until maxRank) {
        if (opt.tracks || between[r] == 0 || (heads[r] != 1 && heads[r] != 2)) continue
        val shift = min(opt.headRoom / 2, gapUnder[if (heads[r] == 1) r - 1 else r] / 2)
        gapUnder[r - 1] += if (heads[r] == 1) -shift else shift
        gapUnder[r] += if (heads[r] == 1) shift else -shift
    }
    // The part of its rank that an edge runs straight through at a bend or label. A bare bend
    // beside labels keeps to the middle half, which leaves the curves either side of it more room
    // and still keeps them clear of the labels' corners.
    fun inset(d: Int): Double =
        if (KIND[d] == Kind.DUMMY && between[RANK[d]] != 0 && !opt.tracks) (bandBottom[RANK[d]] - bandTop[RANK[d]]) / 4 else 0.0
    // The rank that the pieces leaving each rank arrive at, past any that hold only bends, and
    // the room between the two, which grows to hold the gap's tracks or levels: these keep
    // `margin` from the ranks, and between `leastPitch` and `mostPitch` from each other.
    val margin = if (opt.tracks) TRACK_MARGIN else LEVEL_MARGIN
    val leastPitch = if (opt.tracks) TRACK_PITCH else LEVEL_PITCH
    val mostPitch = if (opt.tracks) TRACK_SPREAD else LEVEL_PITCH
    val below = IntArray(maxRank + 1)
    if (pieces != null) {
        val room = DoubleArray(maxRank + 1)
        for (r in 0 until maxRank) {
            if (empty != null && empty[r] != 0) continue
            var next = r + 1
            room[r] = gapUnder[r]
            while (next < maxRank && empty != null && empty[next] != 0) room[r] += gapUnder[next++]
            below[r] = next
        }
        for (k in 0 until pieces.from.size) pieces.wide.add(if (abs(pieces.from[k] - pieces.to[k]) > LEVEL_WIDE * room[pieces.rank[k]]) 1 else 0)
        val tall = DoubleArray(maxRank + 1)
        assignTracks(pieces, trackCount, !opt.tracks, room, tall, work)
        for (r in 0 until maxRank) {
            if (trackCount[r] > 0) {
                gapUnder[r] += max(0.0, 2 * margin + (trackCount[r] - 1) * leastPitch - room[r])
            } else if (tall[r] > 0) {
                gapUnder[r] += max(0.0, min(MAX_GAP * opt.rankSep, tall[r]) - room[r])
            }
        }
    }
    var y = 0.0
    for (r in 0..maxRank) {
        var h = 0.0
        for (i in layerStart[r] until layerStart[r + 1]) if (H[order[i]] > h) h = H[order[i]]
        bandTop[r] = y
        bandBottom[r] = y + h
        y += h + gapUnder[r]
    }
    val height = y
    // Where a piece runs across its gap, or would on another track of its group: its tracks sit
    // in the middle of the gap, the first at the top.
    fun trackY(piece: Int, onTrack: Int): Double {
        // Called only where there are pieces; Swift has the same fallback.
        val p = pieces ?: return 0.0
        val r = p.rank[piece]
        val top = bandBottom[r]
        val bottom = bandTop[below[r]]
        val count = if (opt.tracks) trackCount[r] else p.levels[piece]
        val pitch = if (count > 1) min(mostPitch, (bottom - top - 2 * margin) / (count - 1)) else 0.0
        return (top + bottom) / 2 + (onTrack - (count - 1) / 2.0) * pitch
    }

    var minX = Double.POSITIVE_INFINITY
    var maxX = Double.NEGATIVE_INFINITY
    for (i in 0 until n) {
        val half = W[i] / 2
        if (xs[i] - half < minX) minX = xs[i] - half
        if (xs[i] + half > maxX) maxX = xs[i] + half
    }
    // Where edges spread along their nodes, a rank whose nodes only send edges on stands on one
    // line, and a rank whose nodes only receive them hangs from one, so that the edges of nodes of
    // different heights set out from, or arrive at, the same level. In any other rank the nodes
    // are centered.
    val arrives = BooleanArray(maxRank + 1)
    val leaves = BooleanArray(maxRank + 1)
    for (i in 0 until real) {
        if (KIND[i] != Kind.NODE || EFK == null) continue
        if (predStart[i + 1] > predStart[i]) arrives[RANK[i]] = true
        if (succStart[i + 1] > succStart[i]) leaves[RANK[i]] = true
    }
    for (i in 0 until real) {
        val node = nodes[i]
        val r = node.rank
        node.x = xs[i] - minX
        if (KIND[i] == Kind.NODE && leaves[r] && !arrives[r]) {
            node.y = bandBottom[r] - node.h / 2
        } else if (KIND[i] == Kind.NODE && arrives[r] && !leaves[r]) {
            node.y = bandTop[r] + node.h / 2
        } else {
            node.y = (bandTop[r] + bandBottom[r]) / 2
        }
    }

    work.charge(m.toLong() + n.toLong())
    for (ei in 0 until m) {
        val e = edges[ei]
        val first = nodes[if (e.reversed) e.head else e.tail]
        val last = nodes[if (e.reversed) e.tail else e.head]
        val pts = DoubleList()
        pts.add(first.x + (if (e.reversed) e.headDx else e.tailDx))
        pts.add(first.y + first.h / 2)
        val d0 = firstDummy[ei]
        if (pieces != null && pieceStart[ei + 1] > pieceStart[ei]) {
            for (k in pieceStart[ei] until pieceStart[ei + 1]) {
                if (pieces.track[k] >= 0 && (opt.tracks || pieces.wide[k] == 1)) {
                    val across = trackY(k, pieces.track[k])
                    pts.add(pieces.from[k] - minX)
                    pts.add(across)
                    pts.add(pieces.to[k] - minX)
                    pts.add(across)
                } else if (pieces.track[k] > 0) {
                    // A short piece among levels runs straight until it is past the level before its
                    // own, and turns in one S from there, so that it crosses none of them.
                    pts.add(pieces.from[k] - minX)
                    pts.add(trackY(k, pieces.track[k] - 1))
                }
                val d = pieces.lower[k]
                if (d < 0) continue
                pts.add(xs[d] - minX)
                pts.add(bandTop[RANK[d]] + inset(d))
                if (bandBottom[RANK[d]] > bandTop[RANK[d]]) {
                    pts.add(xs[d] - minX)
                    pts.add(bandBottom[RANK[d]] - inset(d))
                }
            }
        } else if (d0 >= 0) {
            val end = d0 + span[ei] - 1
            for (d in d0 until end) {
                if (onLine[d]) continue
                val x = xs[d] - minX
                val top = bandTop[RANK[d]]
                val bottom = bandBottom[RANK[d]]
                pts.add(x)
                pts.add(top + inset(d))
                if (bottom > top) {
                    pts.add(x)
                    pts.add(bottom - inset(d))
                }
            }
        }
        pts.add(last.x + (if (e.reversed) e.tailDx else e.headDx))
        pts.add(last.y - last.h / 2)
        if (e.reversed) {
            var i = 0
            var j = pts.size - 2
            while (i < j) {
                val tx = pts[i]
                val ty = pts[i + 1]
                pts[i] = pts[j]
                pts[i + 1] = pts[j + 1]
                pts[j] = tx
                pts[j + 1] = ty
                i += 2
                j -= 2
            }
        }
        e.points = pts.toArray()
        val ln = labelNode[ei]
        if (ln >= 0) {
            e.labelX = xs[ln] - minX
            e.labelY = (bandTop[RANK[ln]] + bandBottom[RANK[ln]]) / 2
        } else if (e.labelW > 0) {
            e.labelX = (pts[0] + pts[pts.size - 2]) / 2
            e.labelY = (pts[1] + pts[pts.size - 1]) / 2
        }
    }

    return LayeredResult(maxX - minX, height)
}

// The pieces of edges that each cross one gap: where they leave the rank above and reach the
// one below, the rank above, the bend they end at (or -1 at the edge's last node), and the
// track they run across on (or -1 when they have none). Where only some pieces are given a
// level to turn onto, `wide` marks those that run far across, `levels` is how many tracks the
// group a piece belongs to takes, or 0 for a piece that needs none, and each piece's track
// counts from its group's first. A piece that is not `wide` curves from the level above its own.
private class Pieces {
    val from = DoubleList()
    val to = DoubleList()
    val rank = IntList()
    val lower = IntList()
    val track = IntList()
    val levels = IntList()
    val wide = IntList()
}

// The arrays a phase changes in place (`EFD`, `ETD`, `succE`, `predE`, `order`, `pos`) are read
// live by every helper, so one that writes an array reads its own change back: a local here
// (`val pos = g.pos`) is the same array; Swift reads them through `g` at each use, since a local
// there would be a snapshot. A copy meant as one is a `copyOf`.
private class Graph(
    val n: Int,
    val real: Int,
    val maxRank: Int,
    val W: DoubleArray,
    val KIND: IntArray,
    val RANK: IntArray,
    // Segment endpoints, and where each segment attaches on them.
    val EF: IntArray,
    val ET: IntArray,
    val EFD: DoubleArray,
    val ETD: DoubleArray,
    val succStart: IntArray,
    val succE: IntArray,
    val predStart: IntArray,
    val predE: IntArray,
    val layerStart: IntArray,
    val order: IntArray,
    val pos: IntArray,
    val offsets: Boolean,
    // Ranks whose order must remain fixed.
    val fixed: IntArray,
    val GRP: IntArray?,
    val groupParent: IntArray?,
)

// Reverses the edges that close a cycle, found by depth-first search in declaration order.
internal fun orient(nodes: List<LNode>, edges: List<LEdge>) {
    val n = nodes.size
    val m = edges.size
    val start = IntArray(n + 1)
    for (i in 0 until m) {
        val e = edges[i]
        e.reversed = nodes[e.head].kind == Kind.START_PORT || nodes[e.tail].kind == Kind.END_PORT
        if (!e.reversed) start[e.tail + 1]++
    }
    for (i in 0 until n) start[i + 1] += start[i]
    val out = IntArray(start[n])
    run {
        val fill = start.copyOf(n)
        for (i in 0 until m) if (!edges[i].reversed) out[fill[edges[i].tail]++] = i
    }
    val state = IntArray(n)
    val cursor = start.copyOf(n)
    val stack = IntList()
    for (root in 0 until n) {
        if (state[root] != 0) continue
        stack.add(root)
        state[root] = 1
        while (!stack.isEmpty()) {
            val v = stack.last()
            if (cursor[v] < start[v + 1]) {
                val e = edges[out[cursor[v]++]]
                val w = e.head
                if (state[w] == 1) {
                    e.reversed = true
                } else if (state[w] == 0) {
                    state[w] = 1
                    stack.add(w)
                }
            } else {
                state[v] = 2
                stack.removeLast()
            }
        }
    }
}

internal fun rank(nodes: List<LNode>, edges: List<LEdge>, step: Int) {
    val n = nodes.size
    val m = edges.size
    val from = IntArray(m)
    val to = IntArray(m)
    val len = IntArray(m)
    val outStart = IntArray(n + 1)
    val inStart = IntArray(n + 1)
    for (i in 0 until m) {
        val e = edges[i]
        val a = if (e.reversed) e.head else e.tail
        val b = if (e.reversed) e.tail else e.head
        from[i] = a
        to[i] = b
        len[i] = max(1, e.minlen) * step
        outStart[a + 1]++
        inStart[b + 1]++
    }
    for (i in 0 until n) {
        outStart[i + 1] += outStart[i]
        inStart[i + 1] += inStart[i]
    }
    val outE = IntArray(m)
    val inE = IntArray(m)
    run {
        val of = outStart.copyOf(n)
        val inf = inStart.copyOf(n)
        for (i in 0 until m) {
            outE[of[from[i]]++] = i
            inE[inf[to[i]]++] = i
        }
    }

    val r = IntArray(n)
    // Start ports go above every node later, so they don't push their targets down a rank.
    for (i in 0 until n) if (nodes[i].kind == Kind.START_PORT) r[i] = -step
    val indeg = IntArray(n)
    for (i in 0 until n) indeg[i] = inStart[i + 1] - inStart[i]
    val topo = IntArray(n)
    var count = 0
    for (i in 0 until n) if (indeg[i] == 0) topo[count++] = i
    var q = 0
    while (q < count) {
        val v = topo[q]
        for (k in outStart[v] until outStart[v + 1]) {
            val ei = outE[k]
            val w = to[ei]
            if (r[v] + len[ei] > r[w]) r[w] = r[v] + len[ei]
            if (--indeg[w] == 0) topo[count++] = w
        }
        q++
    }

    // Longest-path ranking leaves loosely attached nodes far from their neighbours.
    // Move each node toward the side that has more edges.
    for (pass in 0 until 8) {
        var changed = false
        for (p in count - 1 downTo 0) {
            val v = topo[p]
            val ins = inStart[v + 1] - inStart[v]
            val outs = outStart[v + 1] - outStart[v]
            if (ins == 0 && outs == 0) continue
            var lo = Double.NEGATIVE_INFINITY
            var hi = Double.POSITIVE_INFINITY
            for (k in inStart[v] until inStart[v + 1]) {
                val ei = inE[k]
                lo = max(lo, (r[from[ei]] + len[ei]).toDouble())
            }
            for (k in outStart[v] until outStart[v + 1]) {
                val ei = outE[k]
                hi = min(hi, (r[to[ei]] - len[ei]).toDouble())
            }
            var next = r[v]
            if (outs > ins && hi != Double.POSITIVE_INFINITY) {
                next = hi.toInt()
            } else if (ins > outs && lo != Double.NEGATIVE_INFINITY) {
                next = lo.toInt()
            }
            if (next != r[v]) {
                r[v] = next
                changed = true
            }
        }
        if (!changed) break
    }

    var min = Double.POSITIVE_INFINITY
    var max = Double.NEGATIVE_INFINITY
    var startPorts = false
    for (i in 0 until n) {
        val kind = nodes[i].kind
        if (kind == Kind.START_PORT) startPorts = true
        if (kind == Kind.START_PORT || kind == Kind.END_PORT) continue
        if (r[i] < min) min = r[i].toDouble()
        if (r[i] > max) max = r[i].toDouble()
    }
    if (min == Double.POSITIVE_INFINITY) {
        min = 0.0
        max = 0.0
    }
    for (i in 0 until n) {
        if (nodes[i].kind == Kind.START_PORT) {
            r[i] = (min - step).toInt()
        } else if (nodes[i].kind == Kind.END_PORT) {
            r[i] = (max + step).toInt()
        }
    }
    if (startPorts) min -= step
    for (i in 0 until n) nodes[i].rank = (r[i] - min).toInt()
}

// The ends of edges that may move along one side of a node (0 the side its edges arrive at, 1 the
// other), ordered by their opposite nodes to avoid crossings. `ids` and `room` must start empty.
// `ids` receives the ends; `room` receives their minimum gaps. Returns the sum of the gaps.
// When there is too little room for a full pitch between each pair, the edges that leave side by
// side move closer together, since they have no arrowheads to keep apart. With less room still,
// neighbours that run the same way share a place, which keeps an arrowhead apart from an edge
// that leaves beside it. An end with a mark at the start of its edge (merfolk's End.MARKED)
// always has a full place: its mark is not drawn on another's.
private fun sideEnds(g: Graph, v: Int, side: Int, span: Double, kinds: IntArray, ids: IntList, room: DoubleList): Double {
    val start = if (side == 0) g.predStart else g.succStart
    val list = if (side == 0) g.predE else g.succE
    val other = if (side == 0) g.EF else g.ET
    val pos = g.pos
    for (k in start[v] until start[v + 1]) if (kinds[list[k]] != End.HELD) ids.add(list[k])
    if (ids.size < 2) return 0.0
    StableSort.sort(ids) { a, b -> if (pos[other[a]] != pos[other[b]]) pos[other[a]] - pos[other[b]] else a - b }
    // `share(leaves, same)`: 0 gives every pair a full place, 1 half a place between ends that
    // leave side by side, 2 none between neighbours that run the same way.
    fun fill(share: Int): Double {
        var total = 0.0
        room.put(0, 0.0)
        for (k in 1 until ids.size) {
            val same = kinds[ids[k]] == kinds[ids[k - 1]]
            val leaves = same && kinds[ids[k]] == End.LEAVES
            val marked = kinds[ids[k]] == End.MARKED || kinds[ids[k - 1]] == End.MARKED
            val gap = if (share == 0 || marked) 1.0 else if (share == 1) (if (leaves) 0.5 else 1.0) else (if (same) 0.0 else 1.0)
            room.put(k, gap)
            total += room[k]
        }
        return total
    }
    var total = fill(0)
    if (span / total < MIN_PITCH) total = fill(1)
    if (span / total < MIN_PITCH) total = fill(2)
    if (total == 0.0) return 0.0
    val pitch = min(PORT_PITCH, span / total)
    for (k in 1 until ids.size) room[k] = room[k] * pitch
    return total * pitch
}

// Gives the edges that meet one side of a node places of their own along it, around its middle.
private fun spread(g: Graph, nodes: List<LNode>, EFK: IntArray, ETK: IntArray) {
    val real = g.real
    val W = g.W
    val EFD = g.EFD
    val ETD = g.ETD
    for (v in 0 until real) {
        val span = min(nodes[v].span, W[v])
        if (span <= 0 || nodes[v].kind != Kind.NODE) continue
        for (side in 0 until 2) {
            val ids = IntList()
            val room = DoubleList()
            val total = sideEnds(g, v, side, span, if (side == 0) ETK else EFK, ids, room)
            if (total == 0.0) continue
            val dx = if (side == 0) ETD else EFD
            var at = -total / 2
            for (k in 0 until ids.size) {
                at += room[k]
                dx[ids[k]] = at
            }
        }
    }
}

// The segment of an edge that reaches the next point held in place, on the way up from segment
// `e` (side 0) or down: past the bends in ranks that hold nothing else.
private fun follow(g: Graph, empty: IntArray?, e0: Int, side: Int): Int {
    if (empty == null) return e0
    var e = e0
    val KIND = g.KIND
    val RANK = g.RANK
    for (hops in 0 until 100000) {
        val u = if (side == 0) g.EF[e] else g.ET[e]
        if (KIND[u] != Kind.DUMMY || empty[RANK[u]] == 0) break
        e = if (side == 0) g.predE[g.predStart[u]] else g.succE[g.succStart[u]]
    }
    return e
}

// Aligns border ports with the ends on their nodes so edges run straight across the gap.
// Ports are kept `edgeSep` apart while placed, more than ends on a short side get, so
// without this an edge turns outside the border and again in the gap.
// Leaves a rank alone unless every port can move without passing or meeting its neighbors.
private fun alignPorts(g: Graph, xs: DoubleArray, empty: IntArray?) {
    val KIND = g.KIND
    val order = g.order
    for (pair in 0 until 2) {
        val r = if (pair == 0) 0 else g.maxRank
        val kind = if (pair == 0) Kind.START_PORT else Kind.END_PORT
        val s = g.layerStart[r]
        val end = g.layerStart[r + 1]
        val to = DoubleList()
        for (i in s until end) {
            val v = order[i]
            val start = kind == Kind.START_PORT
            val degree = if (start) g.succStart[v + 1] - g.succStart[v] else g.predStart[v + 1] - g.predStart[v]
            if (KIND[v] != kind || degree != 1) break
            val e = follow(g, empty, if (start) g.succE[g.succStart[v]] else g.predE[g.predStart[v]], if (start) 1 else 0)
            val at = if (start) xs[g.ET[e]] + g.ETD[e] else xs[g.EF[e]] + g.EFD[e]
            if (to.size > 0 && at < to[to.size - 1] + TWIN) break
            to.add(at)
        }
        if (to.size == 0 || to.size != end - s) continue
        for (i in s until end) xs[order[i]] = to[i - s]
    }
}

// How many ends that may move along it each node has on the side its edges arrive at, and on
// the other. An end that has a side to itself keeps to the middle; ends that share one cannot
// all be there, so those may move.
private fun freeEnds(g: Graph, EFK: IntArray, ETK: IntArray): Array<IntArray> {
    val free = arrayOf(IntArray(g.n), IntArray(g.n))
    for (e in 0 until g.EF.size) {
        if (ETK[e] != End.HELD) free[0][g.ET[e]]++
        if (EFK[e] != End.HELD) free[1][g.EF[e]]++
    }
    return free
}

// How far along the flow the handles of a plain S reach, as a share of the way it travels along
// it. Half gives an even S. One that runs more than eight times as far across as along turns
// sooner and crosses in a straighter line, down to a quarter at sixteen times. The layout uses
// this to tell how near two curves will pass, and the drawing to draw them.
internal fun ease(across: Double, along: Double): Double = max(0.25, min(0.5, (4 * abs(along)) / Js.or(abs(across), 1.0)))

// Brings the labels and bends of each edge into line with an end of the edge, so that it runs
// straight from that end and turns once, at the other: with the end that has fewer edges beside
// it on its node, which is the one nearer the middle of its side, or else with the other, and
// as near to that as what is beside them in their ranks leaves room. The other end may then move
// along its node to meet the line. Bends in ranks that hold nothing else are left to `straighten`.
// An edge with no one line that all of its labels and bends have room on has each brought into
// line with the nearest point above or below that is held in place.
private fun alignLabels(g: Graph, nodes: List<LNode>, xs: DoubleArray, free: Array<IntArray>, opt: LayeredOptions, empty: IntArray?) {
    val sep = opt.edgeSep
    val n = g.n
    val real = g.real
    val maxRank = g.maxRank
    val KIND = g.KIND
    val RANK = g.RANK
    val W = g.W
    val EF = g.EF
    val ET = g.ET
    val EFD = g.EFD
    val ETD = g.ETD
    val succStart = g.succStart
    val succE = g.succE
    val predStart = g.predStart
    val predE = g.predE
    val layerStart = g.layerStart
    val order = g.order
    val pos = g.pos
    fun placed(v: Int): Boolean = KIND[v] == Kind.LABEL || (KIND[v] == Kind.DUMMY && !(empty != null && empty[RANK[v]] == 1))
    // Where segment `e` ends on the way up (side 0) or down, and how many ends share that side of
    // the node there: none for a point that is not on a node. Upstream returns both as a pair.
    fun endX(e: Int, side: Int): Double {
        val u = if (side == 0) EF[e] else ET[e]
        return if (side == 0) xs[u] + EFD[e] else xs[u] + ETD[e]
    }
    fun endShared(e: Int, side: Int): Int {
        val u = if (side == 0) EF[e] else ET[e]
        return if (u < real && nodes[u].kind == Kind.NODE) free[1 - side][u] else 0
    }
    // The room the neighbours in its rank leave a label or bend: a full gap from a node or between
    // two labels, half of one between a label and a line that passes it. Upstream returns both
    // bounds as a pair.
    fun clear(v: Int, other: Int): Double =
        W[other] / 2 + W[v] / 2 + (if (KIND[other] == Kind.NODE) opt.nodeSep / 2 + sep / 2 else if (KIND[other] == KIND[v]) sep else sep / 2)
    fun roomLeast(v: Int): Double {
        val s = layerStart[RANK[v]]
        val i = s + pos[v]
        return if (i > s) xs[order[i - 1]] + clear(v, order[i - 1]) else Double.NEGATIVE_INFINITY
    }
    fun roomMost(v: Int): Double {
        val s = layerStart[RANK[v]]
        val i = s + pos[v]
        return if (i + 1 < layerStart[RANK[v] + 1]) xs[order[i + 1]] - clear(v, order[i + 1]) else Double.POSITIVE_INFINITY
    }
    // The place between `lo` and `hi` that is in line with one of two ends, or else nearest the first choice.
    fun choose(x: Double, upX: Double, upShared: Int, downX: Double, downShared: Int, lo: Double, hi: Double): Double {
        val upFirst = if (upShared != downShared) upShared < downShared else abs(upX - x) <= abs(downX - x)
        val first = if (upFirst) upX else downX
        val second = if (upFirst) downX else upX
        if (first >= lo && first <= hi) return first
        if (second >= lo && second <= hi) return second
        return max(lo, min(hi, first))
    }
    val done = BooleanArray(n)
    val chain = IntList()
    for (r in 1 until maxRank) {
        for (i in layerStart[r] until layerStart[r + 1]) {
            if (!placed(order[i]) || done[order[i]]) continue
            // The edge's labels and bends from its first node to its last, and the room they share.
            var top = order[i]
            while (isDummy(KIND[EF[predE[predStart[top]]]])) top = EF[predE[predStart[top]]]
            var bottom = top
            var lo = Double.NEGATIVE_INFINITY
            var hi = Double.POSITIVE_INFINITY
            chain.clear()
            var d = top
            while (isDummy(KIND[d])) {
                bottom = d
                if (placed(d)) {
                    done[d] = true
                    chain.add(d)
                    val least = roomLeast(d)
                    val most = roomMost(d)
                    if (least > lo) lo = least
                    if (most < hi) hi = most
                }
                d = ET[succE[succStart[d]]]
            }
            if (lo <= hi) {
                val up = predE[predStart[top]]
                val down = succE[succStart[bottom]]
                val x = choose(xs[chain[0]], endX(up, 0), endShared(up, 0), endX(down, 1), endShared(down, 1), lo, hi)
                for (c in 0 until chain.size) xs[chain[c]] = x
                continue
            }
            for (c in 0 until chain.size) {
                val v = chain[c]
                val least = roomLeast(v)
                val most = roomMost(v)
                if (least > most) continue
                val up = follow(g, empty, predE[predStart[v]], 0)
                val down = follow(g, empty, succE[succStart[v]], 1)
                xs[v] = choose(xs[v], endX(up, 0), endShared(up, 0), endX(down, 1), endShared(down, 1), least, most)
            }
        }
    }
}

// One side of a node whose ends `settle` moves: upstream's `{ v, side, span, ids, room, all }`.
private class SettleSide(val v: Int, val side: Int, val span: Double, val ids: IntList, val room: DoubleList, val all: IntList)

// Once the nodes have their places, moves an end along its side when that lets its edge run
// straight: when the point the edge runs to, or some part of the side it runs to, is in line
// with the end's own side. Any other end leans towards the point its edge runs to, where its
// side is long enough, and an end with a side to itself stays in the middle. On a group, the
// ends keep clear of the points where other edges pass through its border.
private fun settle(g: Graph, nodes: List<LNode>, xs: DoubleArray, EFK: IntArray, ETK: IntArray, free: Array<IntArray>, empty: IntArray?, work: Work) {
    val real = g.real
    val W = g.W
    val EF = g.EF
    val ET = g.ET
    val EFD = g.EFD
    val ETD = g.ETD
    val succStart = g.succStart
    val succE = g.succE
    val predStart = g.predStart
    val predE = g.predE
    val pos = g.pos
    // Where the end of segment `e` on node `v` should be, from the middle of its side. The edge is
    // followed up from the segment (side 0) or down, past the bends in ranks that hold nothing
    // else, to where it next comes to a point that is held in place or to another node's side.
    fun wanted(e0: Int, side: Int, v: Int, span: Double, again: Boolean): Double {
        if (free[side][v] < 2) return 0.0
        val e = follow(g, empty, e0, side)
        val u = if (side == 0) EF[e] else ET[e]
        val point = if (side == 0) xs[u] + EFD[e] else xs[u] + ETD[e]
        // Once the other end has its place, this one comes into line with it if it can.
        if (again && abs(point - xs[v]) <= span / 2 + IN_LINE) return max(-span / 2, min(span / 2, point - xs[v]))
        // The part of the other side that its end may move along, if it may move.
        var middle = point
        var width = 0.0
        if (u < real && nodes[u].kind == Kind.NODE && (if (side == 0) EFK else ETK)[e] != End.HELD && free[1 - side][u] >= 2) {
            width = max(0.0, min(nodes[u].span, W[u]))
            if (width > 0) middle = xs[u]
        }
        val lo = max(xs[v] - span / 2, middle - width / 2)
        val hi = min(xs[v] + span / 2, middle + width / 2)
        // Two sides with no part in line: the end leans towards the other, if its side is long enough.
        if (lo > hi + IN_LINE) {
            val lean = max(0.0, span / 2 - LEAN_CLEAR)
            return max(-lean, min(lean, point - xs[v]))
        }
        // Both ends settle on one place in the part the two sides share: nearer the middle of the narrower.
        val place = (xs[v] * width + middle * span) / (width + span)
        return max(lo, min(hi, place)) - xs[v]
    }
    // End order and spacing stay fixed across passes; held ends divide free ends into runs.
    val sides = ArrayList<SettleSide>()
    var ends = 0L
    for (v in 0 until real) {
        val span = min(nodes[v].span, W[v])
        if (span <= 0 || nodes[v].kind != Kind.NODE) continue
        for (side in 0 until 2) {
            val other = if (side == 0) EF else ET
            val start = if (side == 0) predStart else succStart
            val list = if (side == 0) predE else succE
            val ids = IntList()
            val room = DoubleList()
            sideEnds(g, v, side, span, if (side == 0) ETK else EFK, ids, room)
            if (ids.size == 0) continue
            if (ids.size == 1) room.put(0, 0.0)
            val all = IntList()
            for (k in start[v] until start[v + 1]) all.add(list[k])
            StableSort.sort(all) { a, b -> if (pos[other[a]] != pos[other[b]]) pos[other[a]] - pos[other[b]] else a - b }
            sides.add(SettleSide(v, side, span, ids, room, all))
            ends += all.size.toLong()
        }
    }
    // The ends of an edge follow each other, so the nodes are gone over until none moves: a few
    // times at most, in practice.
    var pass = 0
    var moved = true
    val sum = DoubleList()
    val count = IntList()
    while (moved && pass < 6) {
        moved = false
        work.charge(ends + sides.size.toLong(), Weight.SETTLE)
        for (sd in sides) {
            val v = sd.v
            val side = sd.side
            val span = sd.span
            val ids = sd.ids
            val room = sd.room
            val all = sd.all
            val kinds = if (side == 0) ETK else EFK
            val dx = if (side == 0) ETD else EFD
            var k = 0
            var lo = -span / 2
            var afterHeld = false // merfolk's
            for (i in 0..all.size) {
                val held = i < all.size && kinds[all[i]] == End.HELD
                if (i < all.size && !held) continue
                // Free ends since the last held end occupy ids[k..k + size).
                var size = 0
                var j0 = i - 1
                while (j0 >= 0 && kinds[all[j0]] != End.HELD) {
                    size++
                    j0--
                }
                val hi = if (held) dx[all[i]] - PORT_PITCH else span / 2
                if (size > 0) {
                    // Isotonic fitting preserves order and spacing by pooling neighbours that are too close.
                    sum.clear()
                    count.clear()
                    var before = 0.0
                    for (j in 0 until size) {
                        if (j > 0) before += room[k + j]
                        sum.add(wanted(ids[k + j], side, v, span, pass > 0) - before)
                        count.add(1)
                        // Keep ends together when spacing forced them to share a place.
                        var together = j > 0 && room[k + j] == 0.0
                        while (sum.size > 1 && (together || sum[sum.size - 2] / count[count.size - 2] > sum[sum.size - 1] / count[count.size - 1])) {
                            together = false
                            val top = sum.removeLast()
                            val pooled = count.removeLast()
                            sum[sum.size - 1] = sum[sum.size - 1] + top
                            count[count.size - 1] = count[count.size - 1] + pooled
                        }
                    }
                    val total = before
                    // merfolk's (see the top): a run beside a held end that cannot fit in the room it has there, and
                    // that centred on that room would reach past the end of the side, off the node, is squeezed into
                    // the room, if there is any, and kept on the part of the side edges spread along if there is
                    // none. (A run with no held end beside it fits that part, but for rounding.)
                    val centred = (lo + hi - total) / 2
                    val off = (held || afterHeld) && hi - total < lo && (centred < -W[v] / 2 || centred + total > W[v] / 2)
                    val squeeze = if (off && hi > lo) (hi - lo) / total else 1.0
                    val kept = if (off) max(-span / 2, min(span / 2 - total, centred)) else centred
                    var j = 0
                    before = 0.0
                    for (b in 0 until sum.size) {
                        // Center the run if it cannot fit between held ends.
                        val level = if (squeeze < 1.0) lo else if (hi - total < lo) kept else max(lo, min(hi - total, sum[b] / count[b]))
                        for (c in 0 until count[b]) {
                            if (j > 0) before += room[k + j] * squeeze
                            if (abs(dx[ids[k + j]] - level - before) > 0.01) moved = true
                            dx[ids[k + j]] = level + before
                            j++
                        }
                    }
                    k += size
                }
                if (held) {
                    lo = dx[all[i]] + PORT_PITCH
                    afterHeld = true
                }
            }
        }
        pass++
    }
}

// Brings edges that are nearly straight into line, by moving a node or bend a little across the
// flow along with everything it is in line with already, where the nodes beside them leave room.
// What is in line stays in line, so each move leaves one more edge straight.
private fun snap(g: Graph, xs: DoubleArray, empty: IntArray?, opt: LayeredOptions, work: Work) {
    val n = g.n
    val KIND = g.KIND
    val RANK = g.RANK
    val EF = g.EF
    val ET = g.ET
    val EFD = g.EFD
    val ETD = g.ETD
    val layerStart = g.layerStart
    val order = g.order
    val pos = g.pos
    fun passed(u: Int): Boolean = empty != null && KIND[u] == Kind.DUMMY && empty[RANK[u]] == 1
    // Each edge from one point that is held in place to the next, past the bends in ranks that hold nothing else.
    val a = IntList()
    val b = IntList()
    val da = DoubleList()
    val db = DoubleList()
    for (e in 0 until EF.size) {
        if (passed(EF[e])) continue
        val f = follow(g, empty, e, 1)
        a.add(EF[e])
        b.add(ET[f])
        da.add(EFD[e])
        db.add(ETD[f])
    }
    work.charge(EF.size.toLong() + n.toLong(), Weight.SNAP)
    fun off(k: Int): Double = xs[b[k]] + db[k] - xs[a[k]] - da[k]
    // The nodes in line with each other move as one.
    val block = IntArray(n)
    val members = Array(n) { IntList(1) }
    for (i in 0 until n) {
        block[i] = i
        members[i].add(i)
    }
    fun join(x: Int, y: Int) {
        var keep = block[x]
        var drop = block[y]
        if (keep == drop) return
        if (members[keep].size < members[drop].size) {
            val t = keep
            keep = drop
            drop = t
        }
        val dropped = members[drop]
        val kept = members[keep]
        for (i in 0 until dropped.size) {
            val v = dropped[i]
            block[v] = keep
            kept.add(v)
        }
        members[drop] = IntList(1)
    }
    val near = IntList()
    for (k in 0 until a.size) {
        val d = abs(off(k))
        if (d < 0.01) {
            join(a[k], b[k])
        } else if (d <= BEND_SNAP) {
            near.add(k)
        }
    }
    if (near.size == 0) return
    StableSort.sort(near) { x, y ->
        val d = abs(off(x)) - abs(off(y))
        if (d < 0.0) -1 else if (d > 0.0) 1 else x - y
    }
    fun gap(v: Int): Double = halfRoom(g, opt, v)
    // Whether every node of a block can move by `shift` and keep its room from those beside it.
    fun free(id: Int, shift: Double): Boolean {
        val list = members[id]
        for (t in 0 until list.size) {
            val v = list[t]
            val s = layerStart[RANK[v]]
            val end = layerStart[RANK[v] + 1]
            val i = s + pos[v]
            if (i > s && block[order[i - 1]] != id && xs[v] + shift - xs[order[i - 1]] < gap(v) + gap(order[i - 1]) - 0.01) return false
            if (i + 1 < end && block[order[i + 1]] != id && xs[order[i + 1]] - xs[v] - shift < gap(v) + gap(order[i + 1]) - 0.01) return false
        }
        return true
    }
    fun allDummies(id: Int): Boolean {
        val list = members[id]
        for (t in 0 until list.size) if (KIND[list[t]] != Kind.DUMMY) return false
        return true
    }
    work.charge(near.size.toLong(), Weight.SNAP)
    for (t in 0 until near.size) {
        val k = near[t]
        val d = off(k)
        if (abs(d) < 0.01) {
            join(a[k], b[k])
            continue
        }
        if (abs(d) > BEND_SNAP || block[a[k]] == block[b[k]]) continue
        // The smaller of the two blocks moves, if it can; else the other.
        val upper = block[a[k]]
        val lower = block[b[k]]
        val first = if (members[upper].size <= members[lower].size) upper else lower
        for (choice in 0 until 2) {
            val id = if (choice == 0) first else (if (first == upper) lower else upper)
            val shift = if (id == upper) d else -d
            if (abs(d) > SNAP && !allDummies(id)) continue
            if (!free(id, shift)) continue
            val list = members[id]
            for (u in 0 until list.size) xs[list[u]] += shift
            join(a[k], b[k])
            break
        }
    }
}

// Marks the ranks that hold nothing but the bends of edges, if there are any.
private fun emptyRanks(g: Graph): IntArray? {
    val maxRank = g.maxRank
    val KIND = g.KIND
    val layerStart = g.layerStart
    val order = g.order
    val empty = IntArray(maxRank + 1)
    var any = false
    for (r in 1 until maxRank) {
        var only = layerStart[r + 1] > layerStart[r]
        var i = layerStart[r]
        while (only && i < layerStart[r + 1]) {
            if (KIND[order[i]] != Kind.DUMMY) only = false
            i++
        }
        if (only) {
            empty[r] = 1
            any = true
        }
    }
    return if (any) empty else null
}

// Gives every piece that does not run straight down a track across its gap, and counts the
// tracks of each gap. Two pieces in one gap share a track only where they cannot be mistaken
// for each other: where they do not overlap, or where they leave from or arrive at the same
// point, as the branches of a tree do. Which of two goes above the other is whichever makes
// them cross less. With `curved`, the tracks are levels for curves to turn onto, and only the
// pieces that would run along or too near another get one: each group of those counts its
// tracks from its own first. `room` is the height of the gap under each rank, and `tall`
// receives the height that a gap whose curves mostly cross each other should have instead of levels.
private fun assignTracks(pieces: Pieces, trackCount: IntArray, curved: Boolean, room: DoubleArray, tall: DoubleArray, work: Work) {
    val from = pieces.from
    val to = pieces.to
    val rank = pieces.rank
    val track = pieces.track
    val levels = pieces.levels
    val wide = pieces.wide
    val total = from.size
    // Upstream's `byRank` Map, in insertion order: the ranks as first seen, and each rank's pieces.
    val byRank = arrayOfNulls<IntList>(trackCount.size)
    val rankOrder = IntList()
    for (k in 0 until total) {
        track.add(-1)
        levels.add(0)
        if (abs(from[k] - to[k]) < IN_LINE) continue
        val list = byRank[rank[k]]
        if (list != null) {
            list.add(k)
        } else {
            val created = IntList()
            created.add(k)
            byRank[rank[k]] = created
            rankOrder.add(rank[k])
        }
    }
    if (rankOrder.size == 0) return
    // The pieces are compared pair by pair, so where each begins and ends across the flow is worked out once.
    val LO = DoubleArray(total)
    val HI = DoubleArray(total)
    for (k in 0 until total) {
        LO[k] = min(from[k], to[k])
        HI[k] = max(from[k], to[k])
    }
    fun within(x: Double, k: Int): Int = if (x >= LO[k] - IN_LINE && x <= HI[k] + IN_LINE) 1 else 0
    fun mates(a: Int, b: Int): Boolean = abs(from[a] - from[b]) < IN_LINE || abs(to[a] - to[b]) < IN_LINE
    fun overlap(a: Int, b: Int): Boolean = LO[a] < HI[b] - IN_LINE && LO[b] < HI[a] - IN_LINE
    // Whether a and b need tracks of their own.
    fun clash(a: Int, b: Int): Boolean = overlap(a, b) && !mates(a, b)
    // Whether one of a and b could cross the other, depending on which is above.
    fun meet(a: Int, b: Int): Boolean = overlap(a, b) || within(to[a], b) + within(from[b], a) + within(to[b], a) + within(from[a], b) > 0
    // How often a and b cross with a on the higher track: a's way down through b, and b's way down to itself through a.
    fun crossings(a: Int, b: Int): Int = within(to[a], b) + within(from[b], a)
    // Returns pairs of list indices, smaller first. Omitted pairs cannot meet or clash.
    fun nearPairs(list: IntList): IntList {
        val byLo = IntArray(list.size) { it }
        StableSort.sort(byLo, 0, list.size) { a, b -> Js.order(LO[list[a]] - LO[list[b]]) }
        val pairs = IntList()
        for (x in 0 until byLo.size) {
            val i = byLo[x]
            val reach = HI[list[i]] + 4 * IN_LINE
            var y = x + 1
            while (y < byLo.size && LO[list[byLo[y]]] <= reach) {
                val j = byLo[y]
                pairs.add(min(i, j))
                pairs.add(max(i, j))
                y++
            }
        }
        work.charge(list.size.toLong() + pairs.size.toLong(), Weight.NEAR_PAIRS)
        return pairs
    }

    // Gives the pieces of one gap in `list` their tracks, and each the number of tracks that the
    // pieces it has to do with take between them, counting its own from the first of those.
    // Returns the number of tracks. The pieces come without tracks.
    fun lay(list: IntList): Int {
        // A plain order to start from, and to keep where nothing says otherwise: the pieces that
        // reach furthest go first, so that those of one fan nest.
        StableSort.sort(list) { a, b ->
            val d = Js.or(HI[b] - LO[b] - (HI[a] - LO[a]), Js.or(LO[a] - LO[b], (a - b).toDouble()))
            Js.order(d)
        }
        val count = list.size
        val above = ArrayList<IntList>()
        val group = IntArray(count) { it }
        fun find(i0: Int): Int {
            var i = i0
            while (group[i] != i) {
                val next = group[group[i]]
                group[i] = next
                i = next
            }
            return i
        }
        val weighed = count <= MAX_WEIGHED
        // Avoid storing quadratically many pairs in dense gaps.
        val pairs = if (weighed) nearPairs(list) else IntList()
        val clashes = ArrayList<IntList>()
        if (weighed) for (i in 0 until count) clashes.add(IntList())
        var p = 0
        while (p < pairs.size) {
            val i = pairs[p]
            val j = pairs[p + 1]
            p += 2
            if (!clash(list[i], list[j])) continue
            clashes[i].add(j)
            clashes[j].add(i)
        }
        var sequence = IntList(count)
        for (i in 0 until count) sequence.add(i)
        if (weighed) {
            // above[j] lists the pieces that should be above list[j]. The order follows as many of
            // these as it can: a piece is placed once all that should be above it are, and when
            // none is free, the one with the fewest still waiting.
            val waiting = IntArray(count)
            val after = ArrayList<IntList>()
            for (i in 0 until count) {
                above.add(IntList())
                after.add(IntList())
            }
            p = 0
            while (p < pairs.size) {
                val i = pairs[p]
                val j = pairs[p + 1]
                p += 2
                val a = list[i]
                val b = list[j]
                if (!meet(a, b)) continue
                val gi = find(i)
                val gj = find(j)
                group[gi] = gj
                val ab = crossings(a, b)
                val ba = crossings(b, a)
                if (ab == ba) continue
                val first = if (ab < ba) i else j
                val second = if (ab < ba) j else i
                above[second].add(first)
                after[first].add(second)
                waiting[second]++
            }
            val placed = BooleanArray(count)
            sequence = IntList(count)
            work.charge(count.toLong() * count.toLong(), Weight.LAY)
            for (done in 0 until count) {
                var pick = -1
                for (i in 0 until count) {
                    if (placed[i]) continue
                    if (pick < 0 || waiting[i] < waiting[pick]) pick = i
                    if (waiting[i] == 0) break
                }
                placed[pick] = true
                sequence.add(pick)
                val next = after[pick]
                for (t in 0 until next.size) waiting[next[t]]--
            }
        }
        // `taken` holds the tracks of the pieces a piece clashes with; a stamp per track marks them.
        val takenStamp = IntArray(count + 1)
        var stamp = 0
        val onTrack = ArrayList<IntList>()
        var rows = 0
        var steps = 0L
        for (s in 0 until sequence.size) {
            val at = sequence[s]
            val k = list[at]
            var t = 0
            if (at < above.size) {
                val list2 = above[at]
                for (q in 0 until list2.size) {
                    val i = list2[q]
                    if (track[list[i]] >= t) t = track[list[i]] + 1
                }
            }
            if (weighed) {
                stamp++
                val mine = clashes[at]
                for (q in 0 until mine.size) {
                    val value = track[list[mine[q]]]
                    if (value >= 0 && value <= count) takenStamp[value] = stamp
                }
                while (t <= count && takenStamp[t] == stamp) t++
            } else {
                while (t < onTrack.size && clashesAny(onTrack[t], k, ::clash)) {
                    steps += onTrack[t].size.toLong()
                    t++
                }
                if (t == onTrack.size) onTrack.add(IntList())
                onTrack[t].add(k)
            }
            track[k] = t
            if (t >= rows) rows = t + 1
        }
        work.charge(steps + count.toLong(), Weight.LAY)
        val first = IntArray(count) { rows }
        val last = IntArray(count) { -1 }
        for (i in 0 until count) {
            val root = find(i)
            first[root] = min(first[root], track[list[i]])
            last[root] = max(last[root], track[list[i]])
        }
        for (i in 0 until count) {
            val root = find(i)
            levels[list[i]] = last[root] - first[root] + 1
            if (curved) track[list[i]] = track[list[i]] - first[root]
        }
        return rows
    }

    val lineA = DoubleArray(2 * SAMPLES + 2)
    val lineB = DoubleArray(2 * SAMPLES + 2)
    fun sample(k: Int, h: Double, out: DoubleArray) {
        val c = ease(to[k] - from[k], h)
        for (i in 0..SAMPLES) {
            val t = i.toDouble() / SAMPLES
            val u = 1 - t
            out[2 * i] = from[k] + (to[k] - from[k]) * t * t * (3 - 2 * t)
            out[2 * i + 1] = h * (3 * c * t * u * u + 3 * (1 - c) * t * t * u + t * t * t)
        }
    }
    fun reaches(points: DoubleArray, line: DoubleArray, limit: Double): Boolean {
        // Allow rounding error in the cheap distance check before calling the exact hypot.
        val bound = limit * limit * (1 + 1e-9)
        for (i in 0..SAMPLES) {
            val px = points[2 * i]
            val py = points[2 * i + 1]
            for (j in 0 until SAMPLES) {
                val dx = line[2 * j + 2] - line[2 * j]
                val dy = line[2 * j + 3] - line[2 * j + 1]
                val t = max(0.0, min(1.0, ((px - line[2 * j]) * dx + (py - line[2 * j + 1]) * dy) / Js.or(dx * dx + dy * dy, 1.0)))
                val ex = px - line[2 * j] - t * dx
                val ey = py - line[2 * j + 1] - t * dy
                if (ex * ex + ey * ey < bound && Js.hypotOf(ex, ey) < limit) return true
            }
        }
        return false
    }
    fun near(a: Int, b: Int, height: Double, limit: Double): Boolean {
        val h = max(height / 2, height - 2 * LEVEL_LEAD)
        sample(a, h, lineA)
        sample(b, h, lineB)
        return reaches(lineA, lineB, limit) || reaches(lineB, lineA, limit)
    }

    val level = BooleanArray(total)
    val beside = BooleanArray(total)
    for (ro in 0 until rankOrder.size) {
        val r = rankOrder[ro]
        val all = byRank[r] ?: IntList()
        if (!curved) {
            trackCount[r] = lay(all)
            continue
        }
        if (all.size > MAX_WEIGHED) continue
        // The pieces that turn onto levels: first those that run far across and have another such
        // piece to be told apart from, then any two that would pass too near each other as plain
        // curves.
        val far = IntList()
        for (q in 0 until all.size) if (wide[all[q]] == 1) far.add(all[q])
        lay(far)
        // Upstream's `level` Set: membership only, and how many members.
        var levelSize = 0
        for (q in 0 until far.size) {
            val k = far[q]
            if (levels[k] > 1 && !level[k]) {
                level[k] = true
                levelSize++
            }
        }
        val pairs = nearPairs(all)
        work.charge(pairs.size.toLong(), Weight.PAIR)
        var p = 0
        while (p < pairs.size) {
            val a = all[pairs[p]]
            val b = all[pairs[p + 1]]
            p += 2
            if ((level[a] && level[b]) || !clash(a, b) || (from[a] < to[a]) != (from[b] < to[b])) continue
            work.charge(1, Weight.NEAR)
            if (near(a, b, room[r], if (wide[a] == 1 || wide[b] == 1) LEVEL_CLEAR else LEVEL_TOUCH)) {
                if (!level[a]) {
                    level[a] = true
                    levelSize++
                }
                if (!level[b]) {
                    level[b] = true
                    levelSize++
                }
            }
        }
        for (q in 0 until far.size) {
            val k = far[q]
            track[k] = -1
            levels[k] = 0
        }
        if (levelSize == 0) continue
        var crossing = 0
        var alongside = 0
        p = 0
        while (p < pairs.size) {
            val a = all[pairs[p]]
            val b = all[pairs[p + 1]]
            p += 2
            if (level[a] && level[b]) {
                if (!overlap(a, b)) continue
                if ((from[a] < to[a]) != (from[b] < to[b])) {
                    crossing++
                } else if (!mates(a, b)) {
                    alongside++
                }
            } else if ((level[a] || level[b]) && meet(a, b)) {
                beside[a] = true
                beside[b] = true
            }
        }
        if (crossing > alongside) {
            for (q in 0 until all.size) {
                val k = all[q]
                if ((HI[k] - LO[k]) * CROSSED_SLOPE > tall[r]) tall[r] = (HI[k] - LO[k]) * CROSSED_SLOPE
            }
            continue
        }
        // With them go the short pieces that could cross one of them, so that each has its place
        // among the levels and crosses none.
        val members = IntList()
        for (q in 0 until all.size) {
            val k = all[q]
            if (level[k] || (wide[k] != 1 && beside[k])) members.add(k)
        }
        lay(members)
        var most = 0
        for (q in 0 until members.size) if (levels[members[q]] > most) most = levels[members[q]]
        trackCount[r] = most
    }
}

// `onTrack[t]?.some((other) => clash(k, other))`.
private inline fun clashesAny(list: IntList, k: Int, clash: (Int, Int) -> Boolean): Boolean {
    for (i in 0 until list.size) if (clash(k, list[i])) return true
    return false
}

// Moves the bends in ranks that hold only bends onto the straight line between the nearest points
// of their edges that are held in place, and marks the ones that can be left out of the route.
// `firstDummy` and `span` give each edge's run of bends, one in every rank. `sep` is the room
// kept between the bends of twin edges, or 0 to leave those out as well.
private fun straighten(g: Graph, xs: DoubleArray, empty: IntArray, firstDummy: IntArray, span: IntArray, sep: Double, onLine: BooleanArray) {
    val maxRank = g.maxRank
    val EF = g.EF
    val ET = g.ET
    val EFD = g.EFD
    val ETD = g.ETD
    val succStart = g.succStart
    val succE = g.succE
    val predStart = g.predStart
    val predE = g.predE
    val layerStart = g.layerStart
    val order = g.order

    val want = DoubleArray(xs.size)
    // The points that each bend's edge runs between, across the ranks that hold only bends.
    val from = DoubleArray(xs.size)
    val to = DoubleArray(xs.size)
    for (ei in 0 until firstDummy.size) {
        val d0 = firstDummy[ei]
        if (d0 < 0) continue
        val end = d0 + span[ei] - 1
        // A bend's rank is its place in the run, counted from the rank after the edge's first node.
        val base = g.RANK[d0]
        var d = d0
        while (d < end) {
            if (empty[base + d - d0] == 0) {
                d++
                continue
            }
            var last = d
            while (last + 1 < end && empty[base + last + 1 - d0] != 0) last++
            val above = predE[predStart[d]]
            val below = succE[succStart[last]]
            val x0 = xs[EF[above]] + EFD[above]
            val x1 = xs[ET[below]] + ETD[below]
            val steps = last - d + 2
            for (k in d..last) {
                want[k] = x0 + ((x1 - x0) * (k - d + 1)) / steps
                from[k] = x0
                to[k] = x1
            }
            d = last + 1
        }
    }

    // Nothing in such a rank is in a bend's way, so each one goes onto its line and out of the
    // route. Only twins stay: bends of edges that run between the same two points, which would
    // otherwise be drawn as one. They take places a little apart, around the line.
    val twins = IntList()
    for (r in 1 until maxRank) {
        if (empty[r] == 0) continue
        val s = layerStart[r]
        val end = layerStart[r + 1]
        val row = order.copyOfRange(s, end)
        StableSort.sort(row, 0, row.size) { a, b -> Js.order(Js.or(from[a] - from[b], Js.or(to[a] - to[b], (a - b).toDouble()))) }
        var i = 0
        while (i < row.size) {
            twins.clear()
            var j = i
            while (j < row.size && abs(from[row[j]] - from[row[i]]) < TWIN && abs(to[row[j]] - to[row[i]]) < TWIN) {
                twins.add(row[j])
                j++
            }
            // The twins keep the order the rank gave them, so that two edges do not swap sides on the way.
            StableSort.sort(twins) { a, b -> g.pos[a] - g.pos[b] }
            for (k in 0 until twins.size) {
                val d = twins[k]
                xs[d] = want[d] + (k - (twins.size - 1) / 2.0) * sep
                if (twins.size == 1 || sep == 0.0) onLine[d] = true
            }
            i = j
        }
    }
}

// In a rank that holds labels and bends but no nodes, a bend is there to take its edge straight
// through between the labels. Where the edge would pass clear of every label anyway, the bend
// is left out, and the edge turns in the whole height between the ranks on either side.
private fun pastLabels(g: Graph, xs: DoubleArray, firstDummy: IntArray, span: IntArray, clear: Double, onLine: BooleanArray) {
    val maxRank = g.maxRank
    val W = g.W
    val KIND = g.KIND
    val RANK = g.RANK
    val EF = g.EF
    val ET = g.ET
    val EFD = g.EFD
    val ETD = g.ETD
    val succStart = g.succStart
    val succE = g.succE
    val predStart = g.predStart
    val predE = g.predE
    val layerStart = g.layerStart
    val order = g.order
    val labelled = BooleanArray(maxRank + 1)
    var any = false
    for (r in 1 until maxRank) {
        var labels = false
        var others = false
        for (i in layerStart[r] until layerStart[r + 1]) {
            val kind = KIND[order[i]]
            if (kind == Kind.LABEL) {
                labels = true
            } else if (kind != Kind.DUMMY) {
                others = true
            }
        }
        if (labels && !others) {
            labelled[r] = true
            any = true
        }
    }
    if (!any) return
    for (ei in 0 until firstDummy.size) {
        val d0 = firstDummy[ei]
        if (d0 < 0) continue
        val end = d0 + span[ei] - 1
        for (d in d0 until end) {
            if (KIND[d] != Kind.DUMMY || !labelled[RANK[d]]) continue
            // The points on either side that the edge is held at, past any bends already left out.
            var first = d
            var last = d
            while (first > d0 && onLine[first - 1]) first--
            while (last + 1 < end && onLine[last + 1]) last++
            val above = predE[predStart[first]]
            val below = succE[succStart[last]]
            val from = xs[EF[above]] + EFD[above]
            val to = xs[ET[below]] + ETD[below]
            val lo = min(from, to) - clear
            val hi = max(from, to) + clear
            var free = true
            val r = RANK[d]
            var i = layerStart[r]
            while (free && i < layerStart[r + 1]) {
                val label = order[i]
                if (KIND[label] == Kind.LABEL && xs[label] + W[label] / 2 > lo && xs[label] - W[label] / 2 < hi) free = false
                i++
            }
            if (!free) continue
            onLine[d] = true
            // The bends left out between the two points lie on the line between them.
            val steps = last - first + 2
            for (k in first..last) xs[k] = from + ((to - from) * (k - first + 1)) / steps
        }
    }
}

// Returns [final crossings, crossings before grouping or reordering].
private fun reduceCrossings(g: Graph, nodes: List<LNode>, work: Work): LongArray {
    val n = g.n
    val real = g.real
    val maxRank = g.maxRank
    val W = g.W
    val EF = g.EF
    val ET = g.ET
    val EFD = g.EFD
    val ETD = g.ETD
    val succStart = g.succStart
    val succE = g.succE
    val predStart = g.predStart
    val predE = g.predE
    val layerStart = g.layerStart
    val order = g.order
    val pos = g.pos
    val offsets = g.offsets
    val fixed = g.fixed
    val GRP = g.GRP
    val groupParent = g.groupParent
    var widest = 0
    for (r in 0..maxRank) widest = max(widest, layerStart[r + 1] - layerStart[r])
    if (widest < 2) return longArrayOf(0, 0)
    // With offsets, edges that reach one node at different offsets take separate places along it.
    val place: IntArray? = if (offsets) IntArray(EF.size) else null
    // Local offset indices and counts do not depend on node order.
    val placeIn = IntArray(if (place != null) EF.size else 0)
    val places = IntArray(if (place != null) n else 0)
    // A copy, sorted in place with offsets (Swift's is a copy either way).
    val leaving = succE.copyOf()
    val mixed = BooleanArray(if (place != null) n else 0)
    if (place != null) {
        val arriving = predE.copyOf()
        fun byOffset(list: IntArray, from: Int, to: Int, dx: DoubleArray): Boolean {
            for (k in from + 1 until to) {
                if (dx[list[k]] == dx[list[from]]) continue
                StableSort.sort(list, from, to) { a, b -> Js.order(dx[a] - dx[b]) }
                return true
            }
            return false
        }
        for (v in 0 until n) {
            places[v] = 1
            if (byOffset(arriving, predStart[v], predStart[v + 1], ETD)) {
                for (k in predStart[v] + 1 until predStart[v + 1]) {
                    if (ETD[arriving[k]] != ETD[arriving[k - 1]]) places[v]++
                    placeIn[arriving[k]] = places[v] - 1
                }
            }
            if (byOffset(leaving, succStart[v], succStart[v + 1], EFD)) mixed[v] = true
        }
    }
    var size = 1
    while (size < (if (place != null) widest + EF.size else widest)) size = size shl 1
    val tree = IntArray(2 * size)
    val targets = IntArray(EF.size)
    val countUnits = n.toLong() + EF.size.toLong()

    // merfolk: [charged] false where the caller charged the count as optional work.
    fun count(charged: Boolean = true): Long {
        if (charged) work.charge(countUnits, Weight.COUNT)
        var total = 0L
        for (r in 0 until maxRank) {
            var southLen = layerStart[r + 2] - layerStart[r + 1]
            if (place != null) {
                var next = 0
                for (i in layerStart[r + 1] until layerStart[r + 2]) {
                    val v = order[i]
                    for (k in predStart[v] until predStart[v + 1]) place[predE[k]] = next + placeIn[predE[k]]
                    next += places[v]
                }
                southLen = next
            }
            if (southLen < 2) continue
            var t = 0
            for (i in layerStart[r] until layerStart[r + 1]) {
                val v = order[i]
                val from = succStart[v]
                val to = succStart[v + 1]
                val t0 = t
                for (k in from until to) targets[t++] = if (place != null) place[leaving[k]] else pos[ET[succE[k]]]
                val d = t - t0
                if (d < 2) continue
                if (place != null && mixed[v]) {
                    // Sort equal-offset edges by destination to avoid counting shared endpoints as crossings.
                    for (a in t0 + 1 until t) {
                        val item = targets[a]
                        val dx = EFD[leaving[from + a - t0]]
                        var b = a - 1
                        while (b >= t0 && EFD[leaving[from + b - t0]] == dx && targets[b] > item) {
                            targets[b + 1] = targets[b]
                            b--
                        }
                        targets[b + 1] = item
                    }
                } else if (d <= 12) {
                    for (a in t0 + 1 until t) {
                        val item = targets[a]
                        var b = a - 1
                        while (b >= t0 && targets[b] > item) {
                            targets[b + 1] = targets[b]
                            b--
                        }
                        targets[b + 1] = item
                    }
                } else {
                    targets.sort(t0, t)
                }
            }
            if (t < 2) continue
            var leaves = 1
            while (leaves < southLen) leaves = leaves shl 1
            tree.fill(0, 0, 2 * leaves)
            for (k in 0 until t) {
                var i = targets[k] + leaves
                tree[i]++
                while (i > 1) {
                    if ((i and 1) == 0) total += tree[i + 1].toLong()
                    i = i shr 1
                    tree[i]++
                }
            }
        }
        return total
    }

    val declared = count()
    val bary = DoubleArray(n)
    val moving = IntArray(widest)
    val spare = IntArray(widest)

    // Keep groups contiguous, ordering each by its mean key.
    val groups = groupParent?.size ?: 0
    val depth = IntArray(groups)
    if (groupParent != null) {
        for (gr in 0 until groups) {
            var p = gr
            while (p >= 0) {
                depth[gr]++
                p = groupParent[p]
            }
        }
    }
    val groupSum = DoubleArray(groups)
    val groupCount = IntArray(groups)
    val groupFirst = IntArray(groups)
    fun arrange(r: Int, key: DoubleArray) {
        // Called only with groups; Swift has the same fallback.
        val grp = GRP ?: return
        val parent = groupParent ?: return
        val s = layerStart[r]
        val e = layerStart[r + 1]
        for (i in s until e) {
            var gr = grp[order[i]]
            while (gr >= 0) {
                groupSum[gr] = 0.0
                groupCount[gr] = 0
                gr = parent[gr]
            }
        }
        for (i in s until e) {
            val v = order[i]
            var gr = grp[v]
            while (gr >= 0) {
                if (groupCount[gr] == 0) groupFirst[gr] = i
                groupSum[gr] += key[v]
                groupCount[gr]++
                gr = parent[gr]
            }
        }
        // Compare siblings in their nearest common group; group items use n + group ID.
        fun value(item: Int): Double = if (item >= n) groupSum[item - n] / groupCount[item - n] else key[item]
        fun first(item: Int): Int = if (item >= n) groupFirst[item - n] else s + pos[item]
        val row = order.copyOfRange(s, e)
        StableSort.sort(row, 0, row.size) { a, b ->
            var ia = a
            var ib = b
            var ca = grp[a]
            var cb = grp[b]
            var da = if (ca < 0) 0 else depth[ca]
            var db = if (cb < 0) 0 else depth[cb]
            while (da > db) {
                ia = n + ca
                ca = parent[ca]
                da--
            }
            while (db > da) {
                ib = n + cb
                cb = parent[cb]
                db--
            }
            while (ca != cb) {
                ia = n + ca
                ca = parent[ca]
                ib = n + cb
                cb = parent[cb]
            }
            Js.order(Js.or(value(ia) - value(ib), (first(ia) - first(ib)).toDouble()))
        }
        for (i in s until e) order[i] = row[i - s]
        for (i in s until e) pos[order[i]] = i - s
    }
    if (GRP != null) {
        val at = DoubleArray(n)
        for (r in 0..maxRank) {
            for (i in layerStart[r] until layerStart[r + 1]) at[order[i]] = (i - layerStart[r]).toDouble()
            arrange(r, at)
        }
    }
    var best = if (GRP != null) count() else declared
    if (best == 0L) return longArrayOf(0, declared)
    val bestOrder = order.copyOf()
    // Require improvements over both the grouped and ungrouped starting orders.
    val start = min(best, declared)
    val sweepUnits = n.toLong() + EF.size.toLong()
    // merfolk: what follows is optional work (Control.kt), which stops at the end of its share of the
    // budget with the best order found by then: each sweep with the count after it, the swaps, a
    // second run and the tie-breaks between orders are made only while the share has room for them.
    val end = work.shareEnd()
    var cut = false
    var outUnits = 0L
    for (r in 0..maxRank) outUnits += (layerStart[r + 1] - layerStart[r]).toLong() * (layerStart[r + 1] - layerStart[r]).toLong()

    fun sweep(down: Boolean, biasRight: Boolean) {
        val first = if (down) predStart else succStart
        val list = if (down) predE else succE
        val other = if (down) EF else ET
        val otherDx = if (down) EFD else ETD
        for (step in 1..maxRank) {
            val r = if (down) step else maxRank - step
            if (fixed[r] != 0) continue
            val s = layerStart[r]
            val e = layerStart[r + 1]
            var movable = 0
            for (i in s until e) {
                val v = order[i]
                val pin = if (v < real) nodes[v].pin else 0
                if (pin != 0) {
                    bary[v] = pin * 1e9
                    moving[movable++] = v
                    continue
                }
                val from = first[v]
                val to = first[v + 1]
                if (from == to) {
                    if (GRP != null) {
                        // Preserve relative position when there are no neighbours in the adjacent rank.
                        val across = if (down) layerStart[r] - layerStart[r - 1] else layerStart[r + 2] - layerStart[r + 1]
                        bary[v] = ((i - s) * across).toDouble() / (e - s)
                        continue
                    }
                    bary[v] = -1.0
                    continue
                }
                var sum = 0.0
                for (k in from until to) {
                    val u = other[list[k]]
                    sum += pos[u]
                    if (offsets && W[u] > 0) sum += otherDx[list[k]] / W[u]
                }
                bary[v] = sum / (to - from)
                moving[movable++] = v
            }
            if (GRP != null) {
                arrange(r, bary)
                continue
            }
            if (movable < 2) continue
            sortByBary(moving, movable, bary, pos, biasRight, spare)
            var k = 0
            for (i in s until e) if (bary[order[i]] != -1.0) order[i] = moving[k++]
            for (i in s until e) pos[order[i]] = i - s
        }
    }

    // How many pairs of nodes in one rank are not in the order they were given.
    fun outOfOrder(): Long {
        var total = 0L
        for (r in 0..maxRank) {
            for (i in layerStart[r] until layerStart[r + 1]) {
                if (order[i] >= real) continue
                for (j in i + 1 until layerStart[r + 1]) if (order[j] < order[i]) total++
            }
        }
        return total
    }
    fun settlePositions() {
        for (r in 0..maxRank) for (i in layerStart[r] until layerStart[r + 1]) pos[order[i]] = i - layerStart[r]
    }

    // Adjacent swaps can remove crossings missed by barycenter sweeps.
    fun pinOf(v: Int): Int = if (v < real) nodes[v].pin else 0
    fun at(e: Int, up: Boolean): Double {
        val u = if (up) EF[e] else ET[e]
        return if (offsets && W[u] > 0) pos[u] + (if (up) EFD[e] else ETD[e]) / W[u] else pos[u].toDouble()
    }
    // Crossings between a and b, assuming a is left of b.
    fun between(a: Int, b: Int): Int {
        var c = 0
        for (k in predStart[a] until predStart[a + 1]) {
            val x = at(predE[k], true)
            for (j in predStart[b] until predStart[b + 1]) if (x > at(predE[j], true)) c++
        }
        for (k in succStart[a] until succStart[a + 1]) {
            val x = at(succE[k], false)
            for (j in succStart[b] until succStart[b + 1]) if (x > at(succE[j], false)) c++
        }
        return c
    }
    // merfolk: false when it stopped at the end of its share, after the rank it was on.
    fun transpose(): Boolean {
        for (pass in 0 until 8) {
            var improved = false
            for (r in 0..maxRank) {
                if (fixed[r] != 0) continue
                val s = layerStart[r]
                var units = 0L
                var i = s
                while (i + 1 < layerStart[r + 1]) {
                    val a = order[i]
                    val b = order[i + 1]
                    if (pinOf(a) != pinOf(b) || (GRP != null && GRP[a] != GRP[b])) {
                        i++
                        continue
                    }
                    units += 1L + 2L * ((predStart[a + 1] - predStart[a]).toLong() * (predStart[b + 1] - predStart[b]).toLong() +
                        (succStart[a + 1] - succStart[a]).toLong() * (succStart[b + 1] - succStart[b]).toLong())
                    if (between(b, a) >= between(a, b)) {
                        i++
                        continue
                    }
                    order[i] = b
                    order[i + 1] = a
                    pos[b] = i - s
                    pos[a] = i + 1 - s
                    improved = true
                    i++
                }
                work.charge(units, Weight.TRANSPOSE)
                if (work.past(end)) return false
            }
            if (!improved) break
        }
        return true
    }

    // The sweeps are run twice from the same start, going down first and going up first. They
    // often end with as few crossings either way but a different order, and then the one that
    // keeps more of the nodes in the order they were given is the less surprising.
    // Only for graphs small enough to be read node by node: a second run costs as much as the first.
    val initial = order.copyOf()
    val small = n <= 600
    var chosen = bestOrder
    var chosenOut = Long.MAX_VALUE // upstream: Infinity
    for (attempt in 0 until (if (small) 2 else 1)) {
        if (cut) break
        if (attempt > 0) {
            initial.copyInto(order)
            settlePositions()
        }
        var found = start
        val foundOrder = initial.copyOf()
        var i = 0
        var stale = 0
        while (stale < 4 && i < MAX_SWEEPS) {
            if (!work.optional(sweepUnits * Weight.SWEEP + countUnits * Weight.COUNT, 1, end)) {
                cut = true
                break
            }
            sweep((i + attempt) % 2 == 0, i % 4 >= 2)
            val c = count(false)
            if (c < found) {
                found = c
                order.copyInto(foundOrder)
                stale = 0
                if (c == 0L) break
            }
            i++
            stale++
        }
        foundOrder.copyInto(order)
        if (small && found > 0 && !cut) {
            settlePositions()
            if (transpose() && work.optional(countUnits, Weight.COUNT, end)) {
                val c = count(false)
                if (c < found) {
                    found = c
                    order.copyInto(foundOrder)
                }
            } else {
                // Swaps not counted are not kept: the order found before them is.
                cut = true
            }
        }
        val out = if (!small) {
            0L
        } else if (!cut && work.optional(outUnits, Weight.OUT_OF_ORDER, end)) {
            outOfOrder()
        } else {
            cut = true
            Long.MAX_VALUE
        }
        if (attempt == 0 || found < best || (found == best && out < chosenOut)) {
            best = found
            chosen = foundOrder
            chosenOut = out
        }
    }
    chosen.copyInto(order)
    settlePositions()
    chosen.copyInto(bestOrder)
    // The retained grouped order may exceed the ungrouped threshold; recount it.
    if (GRP != null) best = count()

    // A drawing and its mirror image cross as often too. Of those two, likewise.
    if (!small) return longArrayOf(best, declared)
    for (i in 0 until real) if (nodes[i].pin != 0) return longArrayOf(best, declared)
    if (chosenOut == 0L || fixed[0] != 0 || fixed[maxRank] != 0) return longArrayOf(best, declared)
    if (cut || !work.optional(countUnits, Weight.COUNT, end)) return longArrayOf(best, declared)
    for (r in 0..maxRank) order.reverse(layerStart[r], layerStart[r + 1])
    settlePositions()
    if (count(false) > best || !work.optional(outUnits, Weight.OUT_OF_ORDER, end) || outOfOrder() >= chosenOut) bestOrder.copyInto(order)
    return longArrayOf(best, declared)
}

// Half the room a node, bend or port takes across the flow, with its share of the gap beside it.
// A port on a group's border is a point that an edge passes through, and needs no more than a bend.
private fun halfRoom(g: Graph, opt: LayeredOptions, v: Int): Double =
    g.W[v] / 2 + (if (g.KIND[v] == Kind.NODE) opt.nodeSep else opt.edgeSep) / 2

// Brandes-Köpf horizontal coordinate assignment: four aligned layouts, balanced.
private fun position(g: Graph, opt: LayeredOptions, work: Work): DoubleArray {
    val n = g.n
    val maxRank = g.maxRank
    val W = g.W
    val KIND = g.KIND
    val EF = g.EF
    val ET = g.ET
    val EFD = g.EFD
    val ETD = g.ETD
    val succStart = g.succStart
    val succE = g.succE
    val predStart = g.predStart
    val predE = g.predE
    val layerStart = g.layerStart
    val order = g.order
    val pos = g.pos
    val segments = EF.size
    val units = n.toLong() + segments.toLong()
    work.charge(units, Weight.POSITION)
    val gap = DoubleArray(n)
    for (i in 0 until n) gap[i] = halfRoom(g, opt, i)

    // Neighbours in left-to-right order, so the medians can be read off directly.
    val key = IntArray(segments)
    for (e in 0 until segments) key[e] = pos[ET[e]]
    for (v in 0 until n) if (succStart[v + 1] - succStart[v] > 1) sortRange(succE, succStart[v], succStart[v + 1], key)
    for (e in 0 until segments) key[e] = pos[EF[e]]
    for (v in 0 until n) if (predStart[v + 1] - predStart[v] > 1) sortRange(predE, predStart[v], predStart[v + 1], key)

    // An edge between two real nodes may not cross a dummy-to-dummy segment; mark those that would.
    val conflict = BooleanArray(segments)
    for (r in 1..maxRank) {
        val prevLen = layerStart[r] - layerStart[r - 1]
        val s = layerStart[r]
        val end = layerStart[r + 1]
        var k0 = 0
        var scan = s
        for (i in s until end) {
            val v = order[i]
            var inner = -1
            if (isDummy(KIND[v])) {
                val u = EF[predE[predStart[v]]]
                if (isDummy(KIND[u])) inner = u
            }
            val k1 = if (inner >= 0) pos[inner] else prevLen
            if (inner >= 0 || i == end - 1) {
                for (j in scan..i) {
                    val w = order[j]
                    val wDummy = isDummy(KIND[w])
                    for (k in predStart[w] until predStart[w + 1]) {
                        val e = predE[k]
                        val up = pos[EF[e]]
                        if ((up < k0 || k1 < up) && !(wDummy && isDummy(KIND[EF[e]]))) conflict[e] = true
                    }
                }
                scan = i + 1
                k0 = k1
            }
        }
    }

    val results = ArrayList<DoubleArray>(4)
    val root = IntArray(n)
    val align = IntArray(n)
    // Offset of each node from its block's root, so that aligned edges meet at their attachment points.
    val shift = DoubleArray(n)
    val eFrom = IntArray(n)
    val eTo = IntArray(n)
    val eW = DoubleArray(n)
    val indeg = IntArray(n)
    val outStart = IntArray(n + 1)
    val outE = IntArray(n)
    val fill = IntArray(n)
    val topo = IntArray(n)
    val x = DoubleArray(n)

    for (variant in 0 until 4) {
        work.charge(units, Weight.POSITION)
        val up = variant < 2
        val right = (variant and 1) == 1
        val start = if (up) predStart else succStart
        val list = if (up) predE else succE
        val other = if (up) EF else ET
        val ownDx = if (up) ETD else EFD
        val otherDx = if (up) EFD else ETD
        for (i in 0 until n) {
            root[i] = i
            align[i] = i
            shift[i] = 0.0
            indeg[i] = 0
            outStart[i + 1] = 0
            x[i] = 0.0
        }

        for (step in 0..maxRank) {
            val r = if (up) step else maxRank - step
            val s = layerStart[r]
            val end = layerStart[r + 1]
            val adjacent = if (up) r - 1 else r + 1
            val adjacentLast = if (adjacent >= 0 && adjacent <= maxRank) layerStart[adjacent + 1] - layerStart[adjacent] - 1 else 0
            var prevIdx = -1
            var i = if (right) end - 1 else s
            while (if (right) i >= s else i < end) {
                val v = order[i]
                val from = start[v]
                val d = start[v + 1] - from
                if (d != 0) {
                    val lo = from + ((d - 1) shr 1)
                    val hi = from + (d shr 1)
                    for (pass in 0 until 2) {
                        if (pass == 1 && lo == hi) break
                        val e = list[if ((pass == 0) != right) lo else hi]
                        val w = other[e]
                        val idx = if (right) adjacentLast - pos[w] else pos[w]
                        if (align[v] == v && prevIdx < idx && !conflict[e]) {
                            align[w] = v
                            root[v] = root[w]
                            align[v] = root[v]
                            shift[v] = shift[w] + otherDx[e] - ownDx[e]
                            prevIdx = idx
                        }
                    }
                }
                if (right) i-- else i++
            }
        }

        var blockEdges = 0
        for (r in 0..maxRank) {
            val s = layerStart[r]
            val end = layerStart[r + 1]
            for (i in s + 1 until end) {
                val a = if (right) order[i] else order[i - 1]
                val b = if (right) order[i - 1] else order[i]
                val sep = gap[a] + gap[b]
                eFrom[blockEdges] = root[a]
                eTo[blockEdges] = root[b]
                eW[blockEdges] = if (right) sep - shift[a] + shift[b] else sep + shift[a] - shift[b]
                indeg[root[b]]++
                outStart[root[a] + 1]++
                blockEdges++
            }
        }
        for (i in 0 until n) outStart[i + 1] += outStart[i]
        for (i in 0 until n) fill[i] = outStart[i]
        for (e in 0 until blockEdges) outE[fill[eFrom[e]]++] = e

        var count = 0
        for (i in 0 until n) if (root[i] == i && indeg[i] == 0) topo[count++] = i
        var q = 0
        while (q < count) {
            val v = topo[q]
            for (k in outStart[v] until outStart[v + 1]) {
                val e = outE[k]
                val w = eTo[e]
                if (x[v] + eW[e] > x[w]) x[w] = x[v] + eW[e]
                if (--indeg[w] == 0) topo[count++] = w
            }
            q++
        }
        for (p in count - 1 downTo 0) {
            val v = topo[p]
            var min = Double.POSITIVE_INFINITY
            for (k in outStart[v] until outStart[v + 1]) {
                val e = outE[k]
                val cand = x[eTo[e]] - eW[e]
                if (cand < min) min = cand
            }
            if (min != Double.POSITIVE_INFINITY && min > x[v]) x[v] = min
        }
        val xs = DoubleArray(n)
        for (i in 0 until n) xs[i] = (if (right) -x[root[i]] else x[root[i]]) + shift[i]
        results.add(xs)
    }

    var narrowest = 0
    var bestWidth = Double.POSITIVE_INFINITY
    val mins = DoubleArray(4)
    val maxs = DoubleArray(4)
    for (k in 0 until 4) {
        var lo = Double.POSITIVE_INFINITY
        var hi = Double.NEGATIVE_INFINITY
        val xs = results[k]
        for (i in 0 until n) {
            val half = W[i] / 2
            if (xs[i] - half < lo) lo = xs[i] - half
            if (xs[i] + half > hi) hi = xs[i] + half
        }
        mins[k] = lo
        maxs[k] = hi
        if (hi - lo < bestWidth) {
            bestWidth = hi - lo
            narrowest = k
        }
    }
    for (k in 0 until 4) {
        val delta = if ((k and 1) == 0) mins[narrowest] - mins[k] else maxs[narrowest] - maxs[k]
        if (delta != 0.0) {
            val xs = results[k]
            for (i in 0 until n) xs[i] += delta
        }
    }

    val out = DoubleArray(n)
    for (i in 0 until n) {
        var a = results[0][i]
        var b = results[1][i]
        var c = results[2][i]
        var d = results[3][i]
        var t: Double
        if (a > b) {
            t = a
            a = b
            b = t
        }
        if (c > d) {
            t = c
            c = d
            d = t
        }
        if (a > c) {
            t = a
            a = c
            c = t
        }
        if (b > d) {
            t = b
            b = d
            d = t
        }
        if (b > c) {
            t = b
            b = c
            c = t
        }
        out[i] = (b + c) / 2
    }
    return out
}
