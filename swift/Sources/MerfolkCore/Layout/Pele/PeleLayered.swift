// Ported from obsidianmd/pele@3a2f075 (1.13.0), src/layout/layered.ts.
// Copyright (c) 2026 kepano. MIT License; the full notice is in THIRD_PARTY_NOTICES.md.
//
// Internal tier. A line-by-line port: the same functions, in the same order, with the same names and
// comments, so an upstream diff can be applied by hand. Port changes line by line to PeleLayered.kt.
// Differences from upstream, all without effect on the result:
//  - typed arrays are [Int] and [Double]; Uint8Array flags are [Int] or [Bool], as in the Kotlin twin;
//  - JavaScript arrays of numbers are Swift arrays; sorts go through StableSort (Js.swift);
//  - a Set or Map that is only looked up is a Set/Dictionary or a flag array; none is iterated;
//  - functions that return two numbers return them one at a time, or in a small array;
//  - `Work` is charged at loop level (PeleLayout.swift) and throws `Stopped` to end the layout;
//  - JavaScript's min, max and hypot on doubles are Js.min, Js.max and Js.hypotOf, which match V8 to the bit.
// Two differences with effect, merfolk's own. An edge can have a mark at its start (`<-->`, `x--x`,
// `o--o`), which upstream draws but does not lay out for. Such an end (`LEdge.startMark`) is
// End.MARKED rather than End.LEAVES, and gets a place of its own on its side (`sideEnds`), as the
// end of an edge into a node does at first; ends that leave side by side otherwise share one place
// when the side is short, and their marks would be drawn on top of each other. And where a run of
// ends that may move cannot fit between an end held in place (an edge through a group's border, at
// its member's place) and the side's start or end, or another held end, upstream centres the run on
// the room it has, which can put ends past the side, off the group's outline. There `settle`
// squeezes the run into that room instead, its ends closer than their pitch, and where there is no
// room keeps it on the side. Without start marks or such runs the result is upstream's.
//
// Swift notes: Swift arrays are values, so the arrays upstream changes in place through `g` (the
// order, positions, end offsets and sorted adjacency) are `var`s of the `Graph` class and are only
// ever read and written through `g`, never through a local copy; a function that changes `xs` takes
// it `inout`. Every index is in range for a graph that PeleLayout.validate accepted.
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

/// Upstream's `const enum Kind`.
package enum Kind {
    package static let NODE = 0
    package static let DUMMY = 1
    package static let LABEL = 2
    package static let START_PORT = 3
    package static let END_PORT = 4
}

package final class LNode {
    package var w: Double
    package var h: Double
    package var kind: Int
    package var pin: Int = 0
    // Port's cross-flow destination; NaN if unknown. Fully hinted port ranks keep this order.
    package var hint: Double = Double.nan
    // Initial cross-flow position; NaN if unknown. Used only when every node in a rank has one.
    package var key: Double = Double.nan
    // How much of the side that edges meet may be shared out between them; 0 keeps them all at its middle.
    package var span: Double = 0.0
    package var x: Double = 0.0
    package var y: Double = 0.0
    package var rank: Int = 0

    package init(_ w: Double, _ h: Double, _ kind: Int) {
        self.w = w
        self.h = h
        self.kind = kind
    }
}

package final class LEdge {
    package var tail: Int
    package var head: Int
    package var minlen: Int
    package var labelW: Double
    package var labelH: Double
    package var tailDx: Double = 0.0
    package var headDx: Double = 0.0
    // An end that is held where its offset puts it, and takes no part in sharing out a node's side.
    package var tailFixed = false
    package var headFixed = false
    package var reversed = false

    // merfolk's: the edge has a mark at its tail, so that end never shares a place (see the top).
    package var startMark = false
    package var points: [Double] = []
    package var labelX: Double = 0.0
    package var labelY: Double = 0.0

    package init(_ tail: Int, _ head: Int, _ minlen: Int, _ labelW: Double, _ labelH: Double) {
        self.tail = tail
        self.head = head
        self.minlen = minlen
        self.labelW = labelW
        self.labelH = labelH
    }
}

/// Keep each group contiguous within ranks. `of` maps nodes to groups; `parent` maps groups to parents. Both use -1 for none.
package struct LayeredGroups {
    package let of: [Int]
    package let parent: [Int]

    package init(_ of: [Int], _ parent: [Int]) {
        self.of = of
        self.parent = parent
    }
}

package struct LayeredOptions {
    package let nodeSep: Double
    package let edgeSep: Double
    package let rankSep: Double
    package let portSep: Double
    // Route edges at right angles, each on a track of its own across the gap between two ranks.
    package let tracks: Bool
    // Draw every edge straight from point to point: none is given a level to turn onto.
    package let straight: Bool
    // The caller sets the ends of the edges on one side of a node apart itself, so two edges
    // between the same two nodes need no bend to keep them from being drawn as one.
    package let apart: Bool
    // The room that the marker at the head of an edge takes. A rank of labels whose edges all
    // head the same way sits half of this nearer their tails, so that each label is midway along
    // the line that shows, and the curves either side of it have the same room to turn in.
    // Upstream's optional `headRoom`, read as `headRoom ?? 0`.
    package let headRoom: Double
    // Keep each group contiguous within ranks.
    package let groups: LayeredGroups?
    // Compute cross-flow positions in `x` without full routing.
    package let orderOnly: Bool

    package init(
        nodeSep: Double, edgeSep: Double, rankSep: Double, portSep: Double, tracks: Bool = false, straight: Bool = false,
        apart: Bool = false, headRoom: Double = 0.0, groups: LayeredGroups? = nil, orderOnly: Bool = false
    ) {
        self.nodeSep = nodeSep
        self.edgeSep = edgeSep
        self.rankSep = rankSep
        self.portSep = portSep
        self.tracks = tracks
        self.straight = straight
        self.apart = apart
        self.headRoom = headRoom
        self.groups = groups
        self.orderOnly = orderOnly
    }

    /// `{ ...opt, groups, orderOnly }`.
    package func withGroups(_ groups: LayeredGroups, _ orderOnly: Bool) -> LayeredOptions {
        LayeredOptions(
            nodeSep: nodeSep, edgeSep: edgeSep, rankSep: rankSep, portSep: portSep, tracks: tracks, straight: straight,
            apart: apart, headRoom: headRoom, groups: groups, orderOnly: orderOnly)
    }
}

package struct LayeredResult {
    package let width: Double
    package let height: Double
    // With `orderOnly`: final crossings and crossings before grouping or reordering.
    package let crossings: Int?
    package let declared: Int?

    package init(_ width: Double, _ height: Double, _ crossings: Int? = nil, _ declared: Int? = nil) {
        self.width = width
        self.height = height
        self.crossings = crossings
        self.declared = declared
    }
}

package func lnode(_ w: Double, _ h: Double, _ kind: Int = Kind.NODE) -> LNode { LNode(w, h, kind) }

package func ledge(_ tail: Int, _ head: Int, _ minlen: Int = 1, _ labelW: Double = 0.0, _ labelH: Double = 0.0) -> LEdge {
    LEdge(tail, head, minlen, labelW, labelH)
}

private let MAX_SWEEPS = 24

// An edge gets a bend point in every rank it skips. Past this many, the longest edges are
// drawn as one direct curve instead, which keeps huge graphs from exhausting time and memory.
private let MAX_DUMMIES = 20000

// The room between two edges that meet one side of a node, and the least that keeps their arrowheads apart.
private let PORT_PITCH = 16.0
private let MIN_PITCH = 8.0

// Where edges are not given levels, a gap between ranks grows to keep the edges that cross it at
// least this steep, up to this many times its usual height. Shallower than that, the edges of a
// wide rank are hard to tell apart.
private let MIN_SLOPE = 0.125
private let MAX_GAP = 3.0

// Tracks: the room kept clear between a rank and the nearest track, the room between two tracks
// when the gap has to grow to hold them, and the most they spread to when it has room to spare.
private let TRACK_MARGIN = 18.0
private let TRACK_PITCH = 10.0
private let TRACK_SPREAD = 14.0

// A curve is one plain S unless it runs more than this many times as far across as the gap is
// high, and so does another that it would run along. Then each turns onto a level of its own
// to run across on. The levels of a gap keep this far from its ranks, to leave room to turn
// in, and from each other.
private let LEVEL_WIDE = 2.0
private let LEVEL_MARGIN = 28.0
private let LEVEL_PITCH = 12.0

// Two plain curves that would pass too near each other turn at levels of their own as well:
// nearer than LEVEL_CLEAR where one of them runs far across, since it stays near the other for
// a long way, and otherwise nearer than LEVEL_TOUCH. LEVEL_LEAD is the room a plain curve is
// taken to keep straight at each end of its gap.
private let LEVEL_LEAD = 12.0
private let LEVEL_CLEAR = 8.0
private let LEVEL_TOUCH = 4.0

// Levels tell apart curves that run alongside each other. Where the curves of a gap cross each
// other more often than that, runs along levels only make the crossings long and shallow, so
// each curve is one plain S instead, and the gap is made this many times as tall as its widest
// curve runs across (and no taller than MAX_GAP allows), for them to cross at a clear angle.
private let CROSSED_SLOPE = 0.5

// How far out of line two points may be and still count as in line.
private let IN_LINE = 0.5

// How far apart two edges may be at both ends and still count as twins.
private let TWIN = 1.0

// A node, with whatever it is already in line with, moves this far at most to bring one more of
// its edges into line.
private let SNAP = 12.0

// Bends with no node in line with them move this far at most to bring an edge into line.
private let BEND_SNAP = 24.0

// An end that cannot be brought into line leans towards where its edge goes, but keeps this far
// from the ends of the part of its side that edges spread along. On a narrow node that leaves
// it in the middle.
private let LEAN_CLEAR = 40.0

// Past this many edges across one gap, tracks are given out in a plain order: weighing every
// pair of edges against each other would take too long.
private let MAX_WEIGHED = 400

// Curve-sampling buffers. Upstream shares two across layouts; here each assignTracks call has its
// own, so layouts on different threads cannot meet.
private let SAMPLES = 16

/// Upstream's `const enum End`.
private enum End {
    static let HELD = 0
    static let LEAVES = 1
    static let ARRIVES = 2

    // merfolk's: the end of an edge with a mark at its start, where it leaves its node.
    static let MARKED = 3
}

// merfolk's: what the tail of `e` is to its node, where it leaves it.
private func leavingKind(_ e: LEdge) -> Int { e.startMark ? End.MARKED : End.LEAVES }

private func isDummy(_ kind: Int) -> Bool { kind == Kind.DUMMY || kind == Kind.LABEL }

private func sortRange(_ list: inout [Int], _ from: Int, _ to: Int, _ key: [Int]) {
    var i = from + 1
    while i < to {
        let item = list[i]
        let k = key[item]
        var j = i - 1
        while j >= from && (key[list[j]] > k || (key[list[j]] == k && list[j] > item)) {
            list[j + 1] = list[j]
            j -= 1
        }
        list[j + 1] = item
        i += 1
    }
}

// Avoid the comparator overhead of built-in sort.
private func sortByBary(_ list: inout [Int], _ count: Int, _ bary: [Double], _ pos: [Int], _ right: Bool, _ spare: inout [Int]) {
    func before(_ a: Int, _ b: Int) -> Bool { bary[a] < bary[b] || (bary[a] == bary[b] && (right ? pos[a] > pos[b] : pos[a] < pos[b])) }
    let run = 8
    var s = 0
    while s < count {
        let end = Swift.min(count, s + run)
        var i = s + 1
        while i < end {
            let item = list[i]
            var j = i - 1
            while j >= s && before(item, list[j]) {
                list[j + 1] = list[j]
                j -= 1
            }
            list[j + 1] = item
            i += 1
        }
        s += run
    }
    // Upstream merges back and forth between `list` and `spare`; the result ends in one of them.
    var fromList = true
    var width = run
    while width < count {
        var t = 0
        while t < count {
            let mid = Swift.min(count, t + width)
            let end = Swift.min(count, t + 2 * width)
            var i = t
            var j = mid
            var k = t
            if fromList {
                while i < mid && j < end {
                    if before(list[j], list[i]) {
                        spare[k] = list[j]
                        j += 1
                    } else {
                        spare[k] = list[i]
                        i += 1
                    }
                    k += 1
                }
                while i < mid { spare[k] = list[i]; i += 1; k += 1 }
                while j < end { spare[k] = list[j]; j += 1; k += 1 }
            } else {
                while i < mid && j < end {
                    if before(spare[j], spare[i]) {
                        list[k] = spare[j]
                        j += 1
                    } else {
                        list[k] = spare[i]
                        i += 1
                    }
                    k += 1
                }
                while i < mid { list[k] = spare[i]; i += 1; k += 1 }
                while j < end { list[k] = spare[j]; j += 1; k += 1 }
            }
            t += 2 * width
        }
        fromList.toggle()
        width *= 2
    }
    if !fromList { for i in 0..<count { list[i] = spare[i] } }
}

package func layered(_ nodes: [LNode], _ edges: [LEdge], _ opt: LayeredOptions, _ work: Work) throws(Stopped) -> LayeredResult {
    let real = nodes.count
    if real == 0 { return LayeredResult(0.0, 0.0) }
    let m = edges.count
    if real == 1 && m == 0 && nodes[0].kind == Kind.NODE {
        let node = nodes[0]
        node.rank = 0
        node.x = node.w / 2
        node.y = node.h / 2
        return LayeredResult(node.w, node.h)
    }
    try work.charge(real + m)

    // Every edge gets a middle rank of its own when labels or parallel edges need the room.
    var step = 1
    if m > 0 {
        var seen = Set<Int>() // looked up only
        for e in edges {
            let a = Swift.min(e.tail, e.head)
            let b = Swift.max(e.tail, e.head)
            let key = a * real + b
            if e.labelW > 0 || seen.contains(key) {
                step = 2
                break
            }
            seen.insert(key)
        }
    }

    orient(nodes, edges)
    rank(nodes, edges, step)

    var span = [Int].filled(0, m)
    var dummies = 0
    for ei in 0..<m {
        let e = edges[ei]
        span[ei] = abs(nodes[e.head].rank - nodes[e.tail].rank)
        if span[ei] > 1 { dummies += span[ei] - 1 }
    }
    var direct = [Bool].filled(false, m)
    if dummies > MAX_DUMMIES {
        var longest: [Int] = []
        for ei in 0..<m where span[ei] > 1 { longest.append(ei) }
        StableSort.sort(&longest) { a, b in span[b] != span[a] ? span[b] - span[a] : a - b }
        for k in 0..<longest.count {
            let ei = longest[k]
            if dummies <= MAX_DUMMIES { break }
            direct[ei] = true
            dummies -= span[ei] - 1
        }
    }

    let n = real + dummies
    var W = [Double].filled(0.0, n)
    var H = [Double].filled(0.0, n)
    var KIND = [Int].filled(0, n)
    var RANK = [Int].filled(0, n)
    var maxRank = 0
    for i in 0..<real {
        let node = nodes[i]
        W[i] = node.w
        H[i] = node.h
        KIND[i] = node.kind
        RANK[i] = node.rank
        if node.rank > maxRank { maxRank = node.rank }
    }

    // The graph that gets ordered and positioned: every edge cut into rank-to-rank segments.
    var segments = 0
    for ei in 0..<m where !direct[ei] { segments += span[ei] }
    try work.charge(n + segments)
    var EF = [Int].filled(0, segments)
    var ET = [Int].filled(0, segments)
    var EFD = [Double].filled(0.0, segments)
    var ETD = [Double].filled(0.0, segments)
    var firstDummy = [Int].filled(-1, m)
    // Which way the edges with a label in each rank head: 1 down, 2 up, 3 both.
    var heads = [Int].filled(0, maxRank + 1)
    var labelNode = [Int].filled(-1, m)
    var spans = false
    for i in 0..<real where nodes[i].span > 0 && nodes[i].kind == Kind.NODE { spans = true }
    // What each segment's end is to the node it meets, for the ends that may move along the node's side.
    var EFK: [Int]? = spans ? [Int].filled(0, segments) : nil
    var ETK: [Int]? = spans ? [Int].filled(0, segments) : nil
    var firstSeg = [Int].filled(-1, m)
    var lastSeg = [Int].filled(-1, m)
    var KEY = [Double].filled(Double.nan, n)
    for i in 0..<real { KEY[i] = nodes[i].key }
    var offsets = false
    do {
        var next = real
        var ce = 0
        for ei in 0..<m {
            if direct[ei] { continue }
            let e = edges[ei]
            let a = e.reversed ? e.head : e.tail
            let b = e.reversed ? e.tail : e.head
            let aDx = e.reversed ? e.headDx : e.tailDx
            let bDx = e.reversed ? e.tailDx : e.headDx
            if aDx != 0.0 || bDx != 0.0 { offsets = true }
            let ra = RANK[a]
            let rb = RANK[b]
            var labelRank = -1
            if e.labelW > 0 {
                // The label goes halfway along. An edge that passes ranks of nodes on its way has its
                // label in one of those, beside the nodes, where it takes no height of its own: the one
                // halfway, or of the two either side of halfway, the one nearer the node the edge starts
                // from, which is the lower when the edge runs against the flow. An edge between two
                // neighbouring ranks has its label in the rank between them.
                labelRank = ra + ((rb - ra) >> 1)
                if step == 2 && rb - ra >= 4 {
                    if (labelRank & 1) == 1 { labelRank += e.reversed ? 1 : -1 }
                } else if step == 2 && (labelRank & 1) == 0 {
                    labelRank += e.reversed ? 1 : -1
                }
            }
            var prev = a
            if rb - ra > 1 { firstDummy[ei] = next }
            firstSeg[ei] = ce
            if EFK != nil && !(e.reversed ? e.headFixed : e.tailFixed) { EFK?[ce] = e.reversed ? End.ARRIVES : leavingKind(e) }
            // Swift: stride, since `ra + 1 ..< rb` traps where Kotlin's `until` is just empty.
            for r in stride(from: ra + 1, to: rb, by: 1) {
                let d = next
                next += 1
                RANK[d] = r
                KEY[d] = KEY[a] + ((KEY[b] - KEY[a]) * Double(r - ra)) / Double(rb - ra)
                if r == labelRank {
                    W[d] = e.labelW
                    H[d] = e.labelH
                    KIND[d] = Kind.LABEL
                    labelNode[ei] = d
                    heads[r] = heads[r] | (e.reversed ? 2 : 1)
                } else {
                    KIND[d] = Kind.DUMMY
                }
                EF[ce] = prev
                ET[ce] = d
                EFD[ce] = prev == a ? aDx : 0.0
                ce += 1
                prev = d
            }
            EF[ce] = prev
            ET[ce] = b
            EFD[ce] = prev == a ? aDx : 0.0
            ETD[ce] = bDx
            if ETK != nil && !(e.reversed ? e.tailFixed : e.headFixed) { ETK?[ce] = e.reversed ? leavingKind(e) : End.ARRIVES }
            lastSeg[ei] = ce
            ce += 1
        }
    }

    // Bends belong to the innermost group containing both edge endpoints.
    var GRP: [Int]? = nil
    let groups = opt.groups
    if let groups {
        let of = groups.of
        let parent = groups.parent
        var grp = [Int].filled(0, n)
        for i in 0..<real { grp[i] = of[i] }
        func depth(_ start: Int) -> Int {
            var gr = start
            var d = 0
            while gr >= 0 {
                d += 1
                gr = parent[gr]
            }
            return d
        }
        func lca(_ x0: Int, _ y0: Int) -> Int {
            var x = x0
            var y = y0
            var dx = depth(x)
            var dy = depth(y)
            while dx > dy {
                x = parent[x]
                dx -= 1
            }
            while dy > dx {
                y = parent[y]
                dy -= 1
            }
            while x != y {
                x = parent[x]
                y = parent[y]
            }
            return x
        }
        for ei in 0..<m {
            if firstDummy[ei] < 0 { continue }
            let e = edges[ei]
            let gr = lca(of[e.tail], of[e.head])
            let end = firstDummy[ei] + span[ei] - 1
            for d in stride(from: firstDummy[ei], to: end, by: 1) { grp[d] = gr }
        }
        // Swift: Kotlin sets GRP to `grp` before filling it and shares the array; here it is stored once filled.
        GRP = grp
    }

    var succStart = [Int].filled(0, n + 1)
    var predStart = [Int].filled(0, n + 1)
    for e in 0..<segments {
        succStart[EF[e] + 1] += 1
        predStart[ET[e] + 1] += 1
    }
    for i in 0..<n {
        succStart[i + 1] += succStart[i]
        predStart[i + 1] += predStart[i]
    }
    var succE = [Int].filled(0, segments)
    var predE = [Int].filled(0, segments)
    do {
        var sf = Array(succStart[0..<n])
        var pf = Array(predStart[0..<n])
        for e in 0..<segments {
            succE[sf[EF[e]]] = e
            sf[EF[e]] += 1
            predE[pf[ET[e]]] = e
            pf[ET[e]] += 1
        }
    }

    var layerStart = [Int].filled(0, maxRank + 2)
    for i in 0..<n { layerStart[RANK[i] + 1] += 1 }
    for r in 0...maxRank { layerStart[r + 1] += layerStart[r] }
    var order = [Int].filled(0, n)
    var pos = [Int].filled(0, n)

    // Initial order: depth-first from the top so that subtrees start out contiguous.
    do {
        var byRank = [Int].filled(0, n)
        var fill = Array(layerStart[0..<(maxRank + 1)])
        for i in 0..<n {
            byRank[fill[RANK[i]]] = i
            fill[RANK[i]] += 1
        }
        for r in 0...maxRank { fill[r] = layerStart[r] }
        var visited = [Bool].filled(false, n)
        var stack: [Int] = []
        for k in 0..<n {
            if visited[byRank[k]] { continue }
            stack.append(byRank[k])
            while !stack.isEmpty {
                let v = stack.removeLast()
                if visited[v] { continue }
                visited[v] = true
                order[fill[RANK[v]]] = v
                fill[RANK[v]] += 1
                var j = succStart[v + 1] - 1
                while j >= succStart[v] {
                    let w = ET[succE[j]]
                    if !visited[w] { stack.append(w) }
                    j -= 1
                }
            }
        }
    }

    // `layer.sort((a, b) => key(a) - key(b) || index.get(a) - index.get(b))`, with the index as
    // each node's place in the rank before sorting.
    var rankKeys = [Double].filled(0.0, n)
    func sortLayer(_ r: Int) {
        let s = layerStart[r]
        let e = layerStart[r + 1]
        let layer = Array(order[s..<e])
        var index = Array(0..<(e - s))
        StableSort.sort(&index, 0, e - s) { a, b in
            let d = rankKeys[layer[a]] - rankKeys[layer[b]]
            return d < 0.0 ? -1 : d > 0.0 ? 1 : a - b
        }
        for i in 0..<(e - s) { order[s + i] = layer[index[i]] }
    }
    func sortRank(_ r: Int, _ useHint: Bool) -> Bool {
        let s = layerStart[r]
        let e = layerStart[r + 1]
        if e - s < 2 { return false }
        for i in s..<e {
            let v = order[i]
            let k: Double
            if useHint {
                k = v < real && (nodes[v].kind == Kind.START_PORT || nodes[v].kind == Kind.END_PORT) ? nodes[v].hint : Double.nan
            } else {
                k = KEY[v]
            }
            if k.isNaN { return false }
            rankKeys[v] = k
        }
        sortLayer(r)
        return true
    }
    for r in 0...maxRank { _ = sortRank(r, false) }

    var pinned = false
    for i in 0..<real where nodes[i].pin != 0 { pinned = true }
    if pinned {
        for r in 0...maxRank {
            for i in stride(from: layerStart[r], to: layerStart[r + 1], by: 1) {
                let v = order[i]
                rankKeys[v] = Double(v < real ? nodes[v].pin : 0)
            }
            sortLayer(r)
        }
    }
    // Preserve port order to avoid crossings outside the group.
    var fixed = [Int].filled(0, maxRank + 1)
    for r in [0, maxRank] { if sortRank(r, true) { fixed[r] = 1 } }
    // Swift: takes the order and the positions to fill, since once `g` is built they live in `g`.
    func setPositions(_ order: [Int], _ pos: inout [Int]) {
        for r in 0...maxRank {
            let s = layerStart[r]
            for i in stride(from: s, to: layerStart[r + 1], by: 1) { pos[order[i]] = i - s }
        }
    }
    setPositions(order, &pos)

    // Swift: from here on `order`, `pos`, `EFD`, `ETD`, `succE` and `predE` are read through `g`, which
    // other parts change in place; the locals of the same names are stale.
    let g = Graph(
        n: n, real: real, maxRank: maxRank, W: W, KIND: KIND, RANK: RANK, EF: EF, ET: ET, EFD: EFD, ETD: ETD, succStart: succStart,
        succE: succE, predStart: predStart, predE: predE, layerStart: layerStart, order: order, pos: pos, offsets: offsets, fixed: fixed,
        GRP: GRP, groupParent: opt.groups?.parent)

    var crossings = 0
    var declared = 0
    if segments > 0 && maxRank > 0 {
        let counts = try reduceCrossings(g, nodes, work)
        crossings = counts[0]
        declared = counts[1]
        // parity: `order` is read and only `pos` is written.
        setPositions(g.order, &g.pos)
    }
    if opt.orderOnly {
        // Points are (rank, cross-flow position) pairs.
        let at = try position(g, opt, work)
        for i in 0..<real { nodes[i].x = at[i] }
        for ei in 0..<m {
            let e = edges[ei]
            let a = e.reversed ? e.head : e.tail
            let b = e.reversed ? e.tail : e.head
            var pts: [Double] = []
            pts.append(Double(RANK[a]))
            pts.append(at[a])
            if !direct[ei] && firstDummy[ei] >= 0 {
                let end = firstDummy[ei] + span[ei] - 1
                for d in stride(from: firstDummy[ei], to: end, by: 1) {
                    pts.append(Double(RANK[d]))
                    pts.append(at[d])
                }
            }
            pts.append(Double(RANK[b]))
            pts.append(at[b])
            e.points = pts
        }
        return LayeredResult(0.0, 0.0, crossings, declared)
    }

    if let EFK, let ETK { spread(g, nodes, EFK, ETK) }

    var xs = try position(g, opt, work)

    let empty = emptyRanks(g)
    if let EFK, let ETK {
        let free = freeEnds(g, EFK, ETK)
        alignLabels(g, nodes, &xs, free, opt, empty)
        try settle(g, nodes, xs, EFK, ETK, free, empty, work)
        try snap(g, &xs, empty, opt, work)
        for ei in 0..<m {
            if direct[ei] { continue }
            let e = edges[ei]
            let aDx = g.EFD[firstSeg[ei]]
            let bDx = g.ETD[lastSeg[ei]]
            e.tailDx = e.reversed ? bDx : aDx
            e.headDx = e.reversed ? aDx : bDx
        }
    }

    alignPorts(g, &xs, empty)

    // A rank that holds nothing but the bends of edges is only there because some other edge has a
    // label or a twin. Its bends move onto the straight line between the ends of their edges, and
    // one that gets there is left out of the route, so that the edge is drawn as a single curve.
    var onLine = [Bool].filled(false, n)
    if let empty, !opt.tracks { straighten(g, &xs, empty, firstDummy, span, opt.apart ? 0.0 : opt.edgeSep, &onLine) }
    if !opt.tracks { pastLabels(g, &xs, firstDummy, span, opt.edgeSep, &onLine) }
    // An edge is cut where it passes a rank that holds something, and each piece crosses one gap.
    // With `tracks`, every piece that does not run straight gets a track to run across on at
    // right angles. Otherwise, where edges spread along their nodes, a piece gets one only if it
    // needs a level to turn onto. `pieceStart` gives every edge's run of pieces.
    var pieceStart = [Int].filled(0, m + 1)
    let pieces: Pieces? = opt.tracks || (EFK != nil && !opt.straight) ? Pieces() : nil
    var trackCount = [Int].filled(0, maxRank + 1)
    if let pieces {
        for ei in 0..<m {
            pieceStart[ei] = pieces.from.count
            if direct[ei] { continue }
            let d0 = firstDummy[ei]
            // An edge that keeps a bend to stay clear of its twin is drawn through the bend, as it is.
            var twin = false
            let end = d0 < 0 ? d0 : d0 + span[ei] - 1
            for d in stride(from: d0, to: end, by: 1) {
                // So is one that has a bend left out in a rank of labels: its curve crosses that rank.
                let bare = (empty?[RANK[d]] ?? 0) == 1
                if !opt.tracks && bare != onLine[d] { twin = true }
            }
            if twin { continue }
            var x = xs[EF[firstSeg[ei]]] + g.EFD[firstSeg[ei]]
            var rank = RANK[EF[firstSeg[ei]]]
            for d in stride(from: d0, to: end, by: 1) {
                if (empty?[RANK[d]] ?? 0) != 0 { continue }
                pieces.from.append(x)
                pieces.to.append(xs[d])
                pieces.rank.append(rank)
                pieces.lower.append(d)
                x = xs[d]
                rank = RANK[d]
            }
            pieces.from.append(x)
            pieces.to.append(xs[ET[lastSeg[ei]]] + g.ETD[lastSeg[ei]])
            pieces.rank.append(rank)
            pieces.lower.append(-1)
        }
        pieceStart[m] = pieces.from.count
    }

    // Ranks that hold only border ports or their pass-through dummies need little room of their own.
    func portOnly(_ r: Int, _ kind: Int) -> Bool {
        var found = false
        for i in stride(from: layerStart[r], to: layerStart[r + 1], by: 1) {
            let k = KIND[g.order[i]]
            if k == kind {
                found = true
            } else if k != Kind.DUMMY {
                return false
            }
        }
        return found
    }
    let startRanks = portOnly(0, Kind.START_PORT) ? step : 0
    let endRanks = portOnly(maxRank, Kind.END_PORT) ? step : 0
    // The longest way across that any edge travels in the gap below each rank.
    var run = [Double].filled(0.0, maxRank + 1)
    for e in 0..<segments {
        let across = (xs[EF[e]] + g.EFD[e] - xs[ET[e]] - g.ETD[e]).magnitude
        if across > run[RANK[EF[e]]] { run[RANK[EF[e]]] = across }
    }
    var bandTop = [Double].filled(0.0, maxRank + 1)
    var bandBottom = [Double].filled(0.0, maxRank + 1)
    func usual(_ r: Int) -> Double { (r < startRanks || r >= maxRank - endRanks ? opt.portSep : opt.rankSep) / Double(step) }
    // The room under each rank. Edges that are not cut into pieces need more where they run far across.
    var gapUnder = [Double].filled(0.0, maxRank + 1)
    for r in 0..<maxRank {
        gapUnder[r] = pieces != nil ? usual(r) : Js.max(usual(r), Js.min((MAX_GAP * opt.rankSep) / Double(step), run[r] * MIN_SLOPE))
    }
    // A rank between two ranks of nodes, which holds labels and bends only.
    var between = [Int].filled(1, maxRank + 1)
    for i in 0..<real { between[RANK[i]] = 0 }
    for r in stride(from: 1, to: maxRank, by: 1) {
        if opt.tracks || between[r] == 0 || (heads[r] != 1 && heads[r] != 2) { continue }
        let shift = Js.min(opt.headRoom / 2, gapUnder[heads[r] == 1 ? r - 1 : r] / 2)
        gapUnder[r - 1] += heads[r] == 1 ? -shift : shift
        gapUnder[r] += heads[r] == 1 ? shift : -shift
    }
    // The part of its rank that an edge runs straight through at a bend or label. A bare bend
    // beside labels keeps to the middle half, which leaves the curves either side of it more room
    // and still keeps them clear of the labels' corners.
    func inset(_ d: Int) -> Double {
        KIND[d] == Kind.DUMMY && between[RANK[d]] != 0 && !opt.tracks ? (bandBottom[RANK[d]] - bandTop[RANK[d]]) / 4 : 0.0
    }
    // The rank that the pieces leaving each rank arrive at, past any that hold only bends, and
    // the room between the two, which grows to hold the gap's tracks or levels: these keep
    // `margin` from the ranks, and between `leastPitch` and `mostPitch` from each other.
    let margin = opt.tracks ? TRACK_MARGIN : LEVEL_MARGIN
    let leastPitch = opt.tracks ? TRACK_PITCH : LEVEL_PITCH
    let mostPitch = opt.tracks ? TRACK_SPREAD : LEVEL_PITCH
    var below = [Int].filled(0, maxRank + 1)
    if let pieces {
        var room = [Double].filled(0.0, maxRank + 1)
        for r in 0..<maxRank {
            if (empty?[r] ?? 0) != 0 { continue }
            var next = r + 1
            room[r] = gapUnder[r]
            while next < maxRank && (empty?[next] ?? 0) != 0 {
                room[r] += gapUnder[next]
                next += 1
            }
            below[r] = next
        }
        for k in 0..<pieces.from.count { pieces.wide.append((pieces.from[k] - pieces.to[k]).magnitude > LEVEL_WIDE * room[pieces.rank[k]] ? 1 : 0) }
        var tall = [Double].filled(0.0, maxRank + 1)
        try assignTracks(pieces, &trackCount, !opt.tracks, room, &tall, work)
        for r in 0..<maxRank {
            if trackCount[r] > 0 {
                gapUnder[r] += Js.max(0.0, 2 * margin + Double(trackCount[r] - 1) * leastPitch - room[r])
            } else if tall[r] > 0 {
                gapUnder[r] += Js.max(0.0, Js.min(MAX_GAP * opt.rankSep, tall[r]) - room[r])
            }
        }
    }
    var y = 0.0
    for r in 0...maxRank {
        var h = 0.0
        for i in stride(from: layerStart[r], to: layerStart[r + 1], by: 1) where H[g.order[i]] > h { h = H[g.order[i]] }
        bandTop[r] = y
        bandBottom[r] = y + h
        y += h + gapUnder[r]
    }
    let height = y
    // Where a piece runs across its gap, or would on another track of its group: its tracks sit
    // in the middle of the gap, the first at the top.
    func trackY(_ piece: Int, _ onTrack: Int) -> Double {
        // Swift: called only where there are pieces; Kotlin's `pieces!!`.
        guard let p = pieces else { return 0.0 }
        let r = p.rank[piece]
        let top = bandBottom[r]
        let bottom = bandTop[below[r]]
        let count = opt.tracks ? trackCount[r] : p.levels[piece]
        let pitch = count > 1 ? Js.min(mostPitch, (bottom - top - 2 * margin) / Double(count - 1)) : 0.0
        return (top + bottom) / 2 + (Double(onTrack) - Double(count - 1) / 2.0) * pitch
    }

    var minX = Double.infinity
    var maxX = -Double.infinity
    for i in 0..<n {
        let half = W[i] / 2
        if xs[i] - half < minX { minX = xs[i] - half }
        if xs[i] + half > maxX { maxX = xs[i] + half }
    }
    // Where edges spread along their nodes, a rank whose nodes only send edges on stands on one
    // line, and a rank whose nodes only receive them hangs from one, so that the edges of nodes of
    // different heights set out from, or arrive at, the same level. In any other rank the nodes
    // are centered.
    var arrives = [Bool].filled(false, maxRank + 1)
    var leaves = [Bool].filled(false, maxRank + 1)
    for i in 0..<real {
        if KIND[i] != Kind.NODE || EFK == nil { continue }
        if predStart[i + 1] > predStart[i] { arrives[RANK[i]] = true }
        if succStart[i + 1] > succStart[i] { leaves[RANK[i]] = true }
    }
    for i in 0..<real {
        let node = nodes[i]
        let r = node.rank
        node.x = xs[i] - minX
        if KIND[i] == Kind.NODE && leaves[r] && !arrives[r] {
            node.y = bandBottom[r] - node.h / 2
        } else if KIND[i] == Kind.NODE && arrives[r] && !leaves[r] {
            node.y = bandTop[r] + node.h / 2
        } else {
            node.y = (bandTop[r] + bandBottom[r]) / 2
        }
    }

    try work.charge(m + n)
    for ei in 0..<m {
        let e = edges[ei]
        let first = nodes[e.reversed ? e.head : e.tail]
        let last = nodes[e.reversed ? e.tail : e.head]
        var pts: [Double] = []
        pts.append(first.x + (e.reversed ? e.headDx : e.tailDx))
        pts.append(first.y + first.h / 2)
        let d0 = firstDummy[ei]
        if let pieces, pieceStart[ei + 1] > pieceStart[ei] {
            for k in stride(from: pieceStart[ei], to: pieceStart[ei + 1], by: 1) {
                if pieces.track[k] >= 0 && (opt.tracks || pieces.wide[k] == 1) {
                    let across = trackY(k, pieces.track[k])
                    pts.append(pieces.from[k] - minX)
                    pts.append(across)
                    pts.append(pieces.to[k] - minX)
                    pts.append(across)
                } else if pieces.track[k] > 0 {
                    // A short piece among levels runs straight until it is past the level before its
                    // own, and turns in one S from there, so that it crosses none of them.
                    pts.append(pieces.from[k] - minX)
                    pts.append(trackY(k, pieces.track[k] - 1))
                }
                let d = pieces.lower[k]
                if d < 0 { continue }
                pts.append(xs[d] - minX)
                pts.append(bandTop[RANK[d]] + inset(d))
                if bandBottom[RANK[d]] > bandTop[RANK[d]] {
                    pts.append(xs[d] - minX)
                    pts.append(bandBottom[RANK[d]] - inset(d))
                }
            }
        } else if d0 >= 0 {
            let end = d0 + span[ei] - 1
            for d in stride(from: d0, to: end, by: 1) {
                if onLine[d] { continue }
                let x = xs[d] - minX
                let top = bandTop[RANK[d]]
                let bottom = bandBottom[RANK[d]]
                pts.append(x)
                pts.append(top + inset(d))
                if bottom > top {
                    pts.append(x)
                    pts.append(bottom - inset(d))
                }
            }
        }
        pts.append(last.x + (e.reversed ? e.tailDx : e.headDx))
        pts.append(last.y - last.h / 2)
        if e.reversed {
            var i = 0
            var j = pts.count - 2
            while i < j {
                let tx = pts[i]
                let ty = pts[i + 1]
                pts[i] = pts[j]
                pts[i + 1] = pts[j + 1]
                pts[j] = tx
                pts[j + 1] = ty
                i += 2
                j -= 2
            }
        }
        e.points = pts
        let ln = labelNode[ei]
        if ln >= 0 {
            e.labelX = xs[ln] - minX
            e.labelY = (bandTop[RANK[ln]] + bandBottom[RANK[ln]]) / 2
        } else if e.labelW > 0 {
            e.labelX = (pts[0] + pts[pts.count - 2]) / 2
            e.labelY = (pts[1] + pts[pts.count - 1]) / 2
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
private final class Pieces {
    var from: [Double] = []
    var to: [Double] = []
    var rank: [Int] = []
    var lower: [Int] = []
    var track: [Int] = []
    var levels: [Int] = []
    var wide: [Int] = []
}

// The arrays a phase changes in place (`EFD`, `ETD`, `succE`, `predE`, `order`, `pos`) are read
// live by every helper, so one that writes an array reads its own change back: Kotlin's locals
// alias them; Swift's are `var`s read and written only through `g`, never through a local copy
// (`let pos = g.pos` would be a snapshot). tools/check-parity.py flags such a copy here; a copy
// meant as one (Kotlin's `copyOf`) is annotated.
private final class Graph {
    let n: Int
    let real: Int
    let maxRank: Int
    let W: [Double]
    let KIND: [Int]
    let RANK: [Int]
    // Segment endpoints, and where each segment attaches on them.
    let EF: [Int]
    let ET: [Int]
    var EFD: [Double]
    var ETD: [Double]
    let succStart: [Int]
    var succE: [Int]
    let predStart: [Int]
    var predE: [Int]
    let layerStart: [Int]
    var order: [Int]
    var pos: [Int]
    let offsets: Bool
    // Ranks whose order must remain fixed.
    let fixed: [Int]
    let GRP: [Int]?
    let groupParent: [Int]?

    init(
        n: Int, real: Int, maxRank: Int, W: [Double], KIND: [Int], RANK: [Int], EF: [Int], ET: [Int], EFD: [Double], ETD: [Double],
        succStart: [Int], succE: [Int], predStart: [Int], predE: [Int], layerStart: [Int], order: [Int], pos: [Int], offsets: Bool,
        fixed: [Int], GRP: [Int]?, groupParent: [Int]?
    ) {
        self.n = n
        self.real = real
        self.maxRank = maxRank
        self.W = W
        self.KIND = KIND
        self.RANK = RANK
        self.EF = EF
        self.ET = ET
        self.EFD = EFD
        self.ETD = ETD
        self.succStart = succStart
        self.succE = succE
        self.predStart = predStart
        self.predE = predE
        self.layerStart = layerStart
        self.order = order
        self.pos = pos
        self.offsets = offsets
        self.fixed = fixed
        self.GRP = GRP
        self.groupParent = groupParent
    }
}

// Reverses the edges that close a cycle, found by depth-first search in declaration order.
package func orient(_ nodes: [LNode], _ edges: [LEdge]) {
    let n = nodes.count
    let m = edges.count
    var start = [Int].filled(0, n + 1)
    for i in 0..<m {
        let e = edges[i]
        e.reversed = nodes[e.head].kind == Kind.START_PORT || nodes[e.tail].kind == Kind.END_PORT
        if !e.reversed { start[e.tail + 1] += 1 }
    }
    for i in 0..<n { start[i + 1] += start[i] }
    var out = [Int].filled(0, start[n])
    do {
        var fill = Array(start[0..<n])
        for i in 0..<m where !edges[i].reversed {
            out[fill[edges[i].tail]] = i
            fill[edges[i].tail] += 1
        }
    }
    var state = [Int].filled(0, n)
    var cursor = Array(start[0..<n])
    var stack: [Int] = []
    for root in 0..<n {
        if state[root] != 0 { continue }
        stack.append(root)
        state[root] = 1
        while let v = stack.last {
            if cursor[v] < start[v + 1] {
                let e = edges[out[cursor[v]]]
                cursor[v] += 1
                let w = e.head
                if state[w] == 1 {
                    e.reversed = true
                } else if state[w] == 0 {
                    state[w] = 1
                    stack.append(w)
                }
            } else {
                state[v] = 2
                stack.removeLast()
            }
        }
    }
}

package func rank(_ nodes: [LNode], _ edges: [LEdge], _ step: Int) {
    let n = nodes.count
    let m = edges.count
    var from = [Int].filled(0, m)
    var to = [Int].filled(0, m)
    var len = [Int].filled(0, m)
    var outStart = [Int].filled(0, n + 1)
    var inStart = [Int].filled(0, n + 1)
    for i in 0..<m {
        let e = edges[i]
        let a = e.reversed ? e.head : e.tail
        let b = e.reversed ? e.tail : e.head
        from[i] = a
        to[i] = b
        len[i] = Swift.max(1, e.minlen) * step
        outStart[a + 1] += 1
        inStart[b + 1] += 1
    }
    for i in 0..<n {
        outStart[i + 1] += outStart[i]
        inStart[i + 1] += inStart[i]
    }
    var outE = [Int].filled(0, m)
    var inE = [Int].filled(0, m)
    do {
        var of = Array(outStart[0..<n])
        var inf = Array(inStart[0..<n])
        for i in 0..<m {
            outE[of[from[i]]] = i
            of[from[i]] += 1
            inE[inf[to[i]]] = i
            inf[to[i]] += 1
        }
    }

    var r = [Int].filled(0, n)
    // Start ports go above every node later, so they don't push their targets down a rank.
    for i in 0..<n where nodes[i].kind == Kind.START_PORT { r[i] = -step }
    var indeg = [Int].filled(0, n)
    for i in 0..<n { indeg[i] = inStart[i + 1] - inStart[i] }
    var topo = [Int].filled(0, n)
    var count = 0
    for i in 0..<n where indeg[i] == 0 {
        topo[count] = i
        count += 1
    }
    var q = 0
    while q < count {
        let v = topo[q]
        for k in stride(from: outStart[v], to: outStart[v + 1], by: 1) {
            let ei = outE[k]
            let w = to[ei]
            if r[v] + len[ei] > r[w] { r[w] = r[v] + len[ei] }
            indeg[w] -= 1
            if indeg[w] == 0 {
                topo[count] = w
                count += 1
            }
        }
        q += 1
    }

    // Longest-path ranking leaves loosely attached nodes far from their neighbours.
    // Move each node toward the side that has more edges.
    for _ in 0..<8 {
        var changed = false
        for p in stride(from: count - 1, through: 0, by: -1) {
            let v = topo[p]
            let ins = inStart[v + 1] - inStart[v]
            let outs = outStart[v + 1] - outStart[v]
            if ins == 0 && outs == 0 { continue }
            var lo = -Double.infinity
            var hi = Double.infinity
            for k in stride(from: inStart[v], to: inStart[v + 1], by: 1) {
                let ei = inE[k]
                lo = Js.max(lo, Double(r[from[ei]] + len[ei]))
            }
            for k in stride(from: outStart[v], to: outStart[v + 1], by: 1) {
                let ei = outE[k]
                hi = Js.min(hi, Double(r[to[ei]] - len[ei]))
            }
            var next = r[v]
            // Swift: `Int(_:)` is safe here, since a bound that is not infinite is a whole rank.
            if outs > ins && hi != Double.infinity {
                // parity: a bound that is not infinite is a whole rank.
                next = Int(hi)
            } else if ins > outs && lo != -Double.infinity {
                // parity: a bound that is not infinite is a whole rank.
                next = Int(lo)
            }
            if next != r[v] {
                r[v] = next
                changed = true
            }
        }
        if !changed { break }
    }

    var min = Double.infinity
    var max = -Double.infinity
    var startPorts = false
    for i in 0..<n {
        let kind = nodes[i].kind
        if kind == Kind.START_PORT { startPorts = true }
        if kind == Kind.START_PORT || kind == Kind.END_PORT { continue }
        if Double(r[i]) < min { min = Double(r[i]) }
        if Double(r[i]) > max { max = Double(r[i]) }
    }
    if min == Double.infinity {
        min = 0.0
        max = 0.0
    }
    for i in 0..<n {
        if nodes[i].kind == Kind.START_PORT {
            // parity: ranks are whole numbers within the node count.
            r[i] = Int(min - Double(step))
        } else if nodes[i].kind == Kind.END_PORT {
            // parity: ranks are whole numbers within the node count.
            r[i] = Int(max + Double(step))
        }
    }
    if startPorts { min -= Double(step) }
    // parity: ranks are whole numbers within the node count.
    for i in 0..<n { nodes[i].rank = Int(Double(r[i]) - min) }
}

// The ends of edges that may move along one side of a node (0 the side its edges arrive at, 1 the
// other), ordered by their opposite nodes to avoid crossings. `ids` and `room` must start empty.
// `ids` receives the ends; `room` receives their minimum gaps. Returns the sum of the gaps.
// When there is too little room for a full pitch between each pair, the edges that leave side by
// side move closer together, since they have no arrowheads to keep apart. With less room still,
// neighbours that run the same way share a place, which keeps an arrowhead apart from an edge
// that leaves beside it. An end with a mark at the start of its edge (merfolk's End.MARKED)
// always has a full place: its mark is not drawn on another's.
// Swift: `ids` and `room` are `inout`, since the caller reads back what this fills in.
private func sideEnds(_ g: Graph, _ v: Int, _ side: Int, _ span: Double, _ kinds: [Int], _ ids: inout [Int], _ room: inout [Double]) -> Double {
    let start = side == 0 ? g.predStart : g.succStart
    let other = side == 0 ? g.EF : g.ET
    for k in start[v]..<start[v + 1] {
        let e = side == 0 ? g.predE[k] : g.succE[k]
        if kinds[e] != End.HELD { ids.append(e) }
    }
    if ids.count < 2 { return 0.0 }
    StableSort.sort(&ids) { a, b in g.pos[other[a]] != g.pos[other[b]] ? g.pos[other[a]] - g.pos[other[b]] : a - b }
    // `share(leaves, same)`: 0 gives every pair a full place, 1 half a place between ends that
    // leave side by side, 2 none between neighbours that run the same way.
    func fill(_ share: Int) -> Double {
        var total = 0.0
        // Swift: DoubleList.put(i, v), which appends when i is the length.
        if room.count == 0 { room.append(0.0) } else { room[0] = 0.0 }
        for k in stride(from: 1, to: ids.count, by: 1) {
            let same = kinds[ids[k]] == kinds[ids[k - 1]]
            let leaves = same && kinds[ids[k]] == End.LEAVES
            let marked = kinds[ids[k]] == End.MARKED || kinds[ids[k - 1]] == End.MARKED
            let gap = share == 0 || marked ? 1.0 : share == 1 ? (leaves ? 0.5 : 1.0) : (same ? 0.0 : 1.0)
            if k == room.count { room.append(gap) } else { room[k] = gap }
            total += room[k]
        }
        return total
    }
    var total = fill(0)
    if span / total < MIN_PITCH { total = fill(1) }
    if span / total < MIN_PITCH { total = fill(2) }
    if total == 0.0 { return 0.0 }
    let pitch = Js.min(PORT_PITCH, span / total)
    for k in stride(from: 1, to: ids.count, by: 1) { room[k] = room[k] * pitch }
    return total * pitch
}

// Gives the edges that meet one side of a node places of their own along it, around its middle.
// Swift: the end offsets are written through `g.EFD` and `g.ETD`, which the caller reads back.
private func spread(_ g: Graph, _ nodes: [LNode], _ EFK: [Int], _ ETK: [Int]) {
    let real = g.real
    let W = g.W
    for v in 0..<real {
        let span = Js.min(nodes[v].span, W[v])
        if span <= 0 || nodes[v].kind != Kind.NODE { continue }
        for side in 0..<2 {
            var ids: [Int] = []
            var room: [Double] = []
            let total = sideEnds(g, v, side, span, side == 0 ? ETK : EFK, &ids, &room)
            if total == 0.0 { continue }
            var at = -total / 2
            for k in 0..<ids.count {
                at += room[k]
                if side == 0 { g.ETD[ids[k]] = at } else { g.EFD[ids[k]] = at }
            }
        }
    }
}

// The segment of an edge that reaches the next point held in place, on the way up from segment
// `e` (side 0) or down: past the bends in ranks that hold nothing else.
private func follow(_ g: Graph, _ empty: [Int]?, _ e0: Int, _ side: Int) -> Int {
    guard let empty else { return e0 }
    var e = e0
    let KIND = g.KIND
    let RANK = g.RANK
    for _ in 0..<100000 {
        let u = side == 0 ? g.EF[e] : g.ET[e]
        if KIND[u] != Kind.DUMMY || empty[RANK[u]] == 0 { break }
        e = side == 0 ? g.predE[g.predStart[u]] : g.succE[g.succStart[u]]
    }
    return e
}

// Aligns border ports with the ends on their nodes so edges run straight across the gap.
// Ports are kept `edgeSep` apart while placed, more than ends on a short side get, so
// without this an edge turns outside the border and again in the gap.
// Leaves a rank alone unless every port can move without passing or meeting its neighbors.
private func alignPorts(_ g: Graph, _ xs: inout [Double], _ empty: [Int]?) {
    let KIND = g.KIND
    for pair in 0..<2 {
        let r = pair == 0 ? 0 : g.maxRank
        let kind = pair == 0 ? Kind.START_PORT : Kind.END_PORT
        let s = g.layerStart[r]
        let end = g.layerStart[r + 1]
        var to: [Double] = []
        for i in s..<end {
            let v = g.order[i]
            let start = kind == Kind.START_PORT
            let degree = start ? g.succStart[v + 1] - g.succStart[v] : g.predStart[v + 1] - g.predStart[v]
            if KIND[v] != kind || degree != 1 { break }
            let e = follow(g, empty, start ? g.succE[g.succStart[v]] : g.predE[g.predStart[v]], start ? 1 : 0)
            let at = start ? xs[g.ET[e]] + g.ETD[e] : xs[g.EF[e]] + g.EFD[e]
            if to.count > 0 && at < to[to.count - 1] + TWIN { break }
            to.append(at)
        }
        if to.count == 0 || to.count != end - s { continue }
        for i in s..<end { xs[g.order[i]] = to[i - s] }
    }
}

// How many ends that may move along it each node has on the side its edges arrive at, and on
// the other. An end that has a side to itself keeps to the middle; ends that share one cannot
// all be there, so those may move.
private func freeEnds(_ g: Graph, _ EFK: [Int], _ ETK: [Int]) -> [[Int]] {
    var free = [[Int].filled(0, g.n), [Int].filled(0, g.n)]
    for e in 0..<g.EF.count {
        if ETK[e] != End.HELD { free[0][g.ET[e]] += 1 }
        if EFK[e] != End.HELD { free[1][g.EF[e]] += 1 }
    }
    return free
}

// How far along the flow the handles of a plain S reach, as a share of the way it travels along
// it. Half gives an even S. One that runs more than eight times as far across as along turns
// sooner and crosses in a straighter line, down to a quarter at sixteen times. The layout uses
// this to tell how near two curves will pass, and the drawing to draw them.
package func ease(_ across: Double, _ along: Double) -> Double { Js.max(0.25, Js.min(0.5, (4 * along.magnitude) / Js.or(across.magnitude, 1.0))) }

// Brings the labels and bends of each edge into line with an end of the edge, so that it runs
// straight from that end and turns once, at the other: with the end that has fewer edges beside
// it on its node, which is the one nearer the middle of its side, or else with the other, and
// as near to that as what is beside them in their ranks leaves room. The other end may then move
// along its node to meet the line. Bends in ranks that hold nothing else are left to `straighten`.
// An edge with no one line that all of its labels and bends have room on has each brought into
// line with the nearest point above or below that is held in place.
private func alignLabels(_ g: Graph, _ nodes: [LNode], _ xs: inout [Double], _ free: [[Int]], _ opt: LayeredOptions, _ empty: [Int]?) {
    let sep = opt.edgeSep
    let n = g.n
    let real = g.real
    let maxRank = g.maxRank
    let KIND = g.KIND
    let RANK = g.RANK
    let W = g.W
    let EF = g.EF
    let ET = g.ET
    let succStart = g.succStart
    let predStart = g.predStart
    let layerStart = g.layerStart
    func placed(_ v: Int) -> Bool { KIND[v] == Kind.LABEL || (KIND[v] == Kind.DUMMY && !((empty?[RANK[v]] ?? 0) == 1)) }
    // Where segment `e` ends on the way up (side 0) or down, and how many ends share that side of
    // the node there: none for a point that is not on a node. Upstream returns both as a pair.
    func endX(_ e: Int, _ side: Int) -> Double {
        let u = side == 0 ? EF[e] : ET[e]
        return side == 0 ? xs[u] + g.EFD[e] : xs[u] + g.ETD[e]
    }
    func endShared(_ e: Int, _ side: Int) -> Int {
        let u = side == 0 ? EF[e] : ET[e]
        return u < real && nodes[u].kind == Kind.NODE ? free[1 - side][u] : 0
    }
    // The room the neighbours in its rank leave a label or bend: a full gap from a node or between
    // two labels, half of one between a label and a line that passes it. Upstream returns both
    // bounds as a pair.
    func clear(_ v: Int, _ other: Int) -> Double {
        W[other] / 2 + W[v] / 2 + (KIND[other] == Kind.NODE ? opt.nodeSep / 2 + sep / 2 : KIND[other] == KIND[v] ? sep : sep / 2)
    }
    func roomLeast(_ v: Int) -> Double {
        let s = layerStart[RANK[v]]
        let i = s + g.pos[v]
        return i > s ? xs[g.order[i - 1]] + clear(v, g.order[i - 1]) : -Double.infinity
    }
    func roomMost(_ v: Int) -> Double {
        let s = layerStart[RANK[v]]
        let i = s + g.pos[v]
        return i + 1 < layerStart[RANK[v] + 1] ? xs[g.order[i + 1]] - clear(v, g.order[i + 1]) : Double.infinity
    }
    // The place between `lo` and `hi` that is in line with one of two ends, or else nearest the first choice.
    func choose(_ x: Double, _ upX: Double, _ upShared: Int, _ downX: Double, _ downShared: Int, _ lo: Double, _ hi: Double) -> Double {
        let upFirst = upShared != downShared ? upShared < downShared : (upX - x).magnitude <= (downX - x).magnitude
        let first = upFirst ? upX : downX
        let second = upFirst ? downX : upX
        if first >= lo && first <= hi { return first }
        if second >= lo && second <= hi { return second }
        return Js.max(lo, Js.min(hi, first))
    }
    var done = [Bool].filled(false, n)
    var chain: [Int] = []
    // Swift: a stride, since `1..<maxRank` traps when maxRank is 0.
    for r in stride(from: 1, to: maxRank, by: 1) {
        for i in layerStart[r]..<layerStart[r + 1] {
            if !placed(g.order[i]) || done[g.order[i]] { continue }
            // The edge's labels and bends from its first node to its last, and the room they share.
            var top = g.order[i]
            while isDummy(KIND[EF[g.predE[predStart[top]]]]) { top = EF[g.predE[predStart[top]]] }
            var bottom = top
            var lo = -Double.infinity
            var hi = Double.infinity
            chain.removeAll(keepingCapacity: true)
            var d = top
            while isDummy(KIND[d]) {
                bottom = d
                if placed(d) {
                    done[d] = true
                    chain.append(d)
                    let least = roomLeast(d)
                    let most = roomMost(d)
                    if least > lo { lo = least }
                    if most < hi { hi = most }
                }
                d = ET[g.succE[succStart[d]]]
            }
            if lo <= hi {
                let up = g.predE[predStart[top]]
                let down = g.succE[succStart[bottom]]
                let x = choose(xs[chain[0]], endX(up, 0), endShared(up, 0), endX(down, 1), endShared(down, 1), lo, hi)
                for c in 0..<chain.count { xs[chain[c]] = x }
                continue
            }
            for c in 0..<chain.count {
                let v = chain[c]
                let least = roomLeast(v)
                let most = roomMost(v)
                if least > most { continue }
                let up = follow(g, empty, g.predE[predStart[v]], 0)
                let down = follow(g, empty, g.succE[succStart[v]], 1)
                // Swift: the new place is worked out before `xs` is written, as Kotlin does.
                let x = choose(xs[v], endX(up, 0), endShared(up, 0), endX(down, 1), endShared(down, 1), least, most)
                xs[v] = x
            }
        }
    }
}

// One side of a node whose ends `settle` moves: upstream's `{ v, side, span, ids, room, all }`.
private final class SettleSide {
    let v: Int
    let side: Int
    let span: Double
    let ids: [Int]
    let room: [Double]
    let all: [Int]

    init(_ v: Int, _ side: Int, _ span: Double, _ ids: [Int], _ room: [Double], _ all: [Int]) {
        self.v = v
        self.side = side
        self.span = span
        self.ids = ids
        self.room = room
        self.all = all
    }
}

// Once the nodes have their places, moves an end along its side when that lets its edge run
// straight: when the point the edge runs to, or some part of the side it runs to, is in line
// with the end's own side. Any other end leans towards the point its edge runs to, where its
// side is long enough, and an end with a side to itself stays in the middle. On a group, the
// ends keep clear of the points where other edges pass through its border.
// Swift: Kotlin's `EFD`, `ETD` and `dx` are the Graph's own arrays, written here and read back by
// `wanted` within the same pass, so every read and write of them goes through `g.EFD` and `g.ETD`.
private func settle(
    _ g: Graph, _ nodes: [LNode], _ xs: [Double], _ EFK: [Int], _ ETK: [Int], _ free: [[Int]], _ empty: [Int]?, _ work: Work
) throws(Stopped) {
    let real = g.real
    let W = g.W
    let EF = g.EF
    let ET = g.ET
    let succStart = g.succStart
    let predStart = g.predStart
    // Where the end of segment `e` on node `v` should be, from the middle of its side. The edge is
    // followed up from the segment (side 0) or down, past the bends in ranks that hold nothing
    // else, to where it next comes to a point that is held in place or to another node's side.
    func wanted(_ e0: Int, _ side: Int, _ v: Int, _ span: Double, _ again: Bool) -> Double {
        if free[side][v] < 2 { return 0.0 }
        let e = follow(g, empty, e0, side)
        let u = side == 0 ? EF[e] : ET[e]
        let point = side == 0 ? xs[u] + g.EFD[e] : xs[u] + g.ETD[e]
        // Once the other end has its place, this one comes into line with it if it can.
        if again && (point - xs[v]).magnitude <= span / 2 + IN_LINE { return Js.max(-span / 2, Js.min(span / 2, point - xs[v])) }
        // The part of the other side that its end may move along, if it may move.
        var middle = point
        var width = 0.0
        if u < real && nodes[u].kind == Kind.NODE && (side == 0 ? EFK : ETK)[e] != End.HELD && free[1 - side][u] >= 2 {
            width = Js.max(0.0, Js.min(nodes[u].span, W[u]))
            if width > 0 { middle = xs[u] }
        }
        let lo = Js.max(xs[v] - span / 2, middle - width / 2)
        let hi = Js.min(xs[v] + span / 2, middle + width / 2)
        // Two sides with no part in line: the end leans towards the other, if its side is long enough.
        if lo > hi + IN_LINE {
            let lean = Js.max(0.0, span / 2 - LEAN_CLEAR)
            return Js.max(-lean, Js.min(lean, point - xs[v]))
        }
        // Both ends settle on one place in the part the two sides share: nearer the middle of the narrower.
        let place = (xs[v] * width + middle * span) / (width + span)
        return Js.max(lo, Js.min(hi, place)) - xs[v]
    }
    // End order and spacing stay fixed across passes; held ends divide free ends into runs.
    var sides: [SettleSide] = []
    var ends = 0
    for v in 0..<real {
        let span = Js.min(nodes[v].span, W[v])
        if span <= 0 || nodes[v].kind != Kind.NODE { continue }
        for side in 0..<2 {
            let other = side == 0 ? EF : ET
            let start = side == 0 ? predStart : succStart
            var ids: [Int] = []
            var room: [Double] = []
            _ = sideEnds(g, v, side, span, side == 0 ? ETK : EFK, &ids, &room)
            if ids.count == 0 { continue }
            // Swift: DoubleList.put(0, 0.0); `room` is empty here, as sideEnds returns before filling it for one end.
            if ids.count == 1 { if room.count == 0 { room.append(0.0) } else { room[0] = 0.0 } }
            var all: [Int] = []
            for k in start[v]..<start[v + 1] { all.append(side == 0 ? g.predE[k] : g.succE[k]) }
            StableSort.sort(&all) { a, b in g.pos[other[a]] != g.pos[other[b]] ? g.pos[other[a]] - g.pos[other[b]] : a - b }
            sides.append(SettleSide(v, side, span, ids, room, all))
            ends += all.count
        }
    }
    // The ends of an edge follow each other, so the nodes are gone over until none moves: a few
    // times at most, in practice.
    var pass = 0
    var moved = true
    var sum: [Double] = []
    var count: [Int] = []
    while moved && pass < 6 {
        moved = false
        try work.charge(ends + sides.count, Weight.settle)
        for sd in sides {
            let v = sd.v
            let side = sd.side
            let span = sd.span
            let ids = sd.ids
            let room = sd.room
            let all = sd.all
            let kinds = side == 0 ? ETK : EFK
            // Swift: Kotlin's `dx`, read and written through the Graph.
            func dxAt(_ i: Int) -> Double { side == 0 ? g.ETD[i] : g.EFD[i] }
            func setDx(_ i: Int, _ x: Double) { if side == 0 { g.ETD[i] = x } else { g.EFD[i] = x } }
            var k = 0
            var lo = -span / 2
            var afterHeld = false // merfolk's
            for i in 0...all.count {
                let held = i < all.count && kinds[all[i]] == End.HELD
                if i < all.count && !held { continue }
                // Free ends since the last held end occupy ids[k..k + size).
                var size = 0
                var j0 = i - 1
                while j0 >= 0 && kinds[all[j0]] != End.HELD {
                    size += 1
                    j0 -= 1
                }
                let hi = held ? dxAt(all[i]) - PORT_PITCH : span / 2
                if size > 0 {
                    // Isotonic fitting preserves order and spacing by pooling neighbours that are too close.
                    sum.removeAll(keepingCapacity: true)
                    count.removeAll(keepingCapacity: true)
                    var before = 0.0
                    for j in 0..<size {
                        if j > 0 { before += room[k + j] }
                        sum.append(wanted(ids[k + j], side, v, span, pass > 0) - before)
                        count.append(1)
                        // Keep ends together when spacing forced them to share a place.
                        var together = j > 0 && room[k + j] == 0.0
                        while sum.count > 1
                            && (together
                                || sum[sum.count - 2] / Double(count[count.count - 2]) > sum[sum.count - 1] / Double(count[count.count - 1])) {
                            together = false
                            let top = sum.removeLast()
                            let pooled = count.removeLast()
                            sum[sum.count - 1] = sum[sum.count - 1] + top
                            count[count.count - 1] = count[count.count - 1] + pooled
                        }
                    }
                    let total = before
                    // merfolk's (see the top): a run beside a held end that cannot fit in the room it has there, and
                    // that centred on that room would reach past the end of the side, off the node, is squeezed into
                    // the room, if there is any, and kept on the part of the side edges spread along if there is
                    // none. (A run with no held end beside it fits that part, but for rounding.)
                    let centred = (lo + hi - total) / 2
                    let off = (held || afterHeld) && hi - total < lo && (centred < -W[v] / 2 || centred + total > W[v] / 2)
                    let squeeze = off && hi > lo ? (hi - lo) / total : 1.0
                    let kept = off ? Js.max(-span / 2, Js.min(span / 2 - total, centred)) : centred
                    var j = 0
                    before = 0.0
                    for b in 0..<sum.count {
                        // Center the run if it cannot fit between held ends.
                        let level = squeeze < 1.0 ? lo : hi - total < lo ? kept : Js.max(lo, Js.min(hi - total, sum[b] / Double(count[b])))
                        for _ in 0..<count[b] {
                            if j > 0 { before += room[k + j] * squeeze }
                            if (dxAt(ids[k + j]) - level - before).magnitude > 0.01 { moved = true }
                            setDx(ids[k + j], level + before)
                            j += 1
                        }
                    }
                    k += size
                }
                if held {
                    lo = dxAt(all[i]) + PORT_PITCH
                    afterHeld = true
                }
            }
        }
        pass += 1
    }
}

// Brings edges that are nearly straight into line, by moving a node or bend a little across the
// flow along with everything it is in line with already, where the nodes beside them leave room.
// What is in line stays in line, so each move leaves one more edge straight.
private func snap(_ g: Graph, _ xs: inout [Double], _ empty: [Int]?, _ opt: LayeredOptions, _ work: Work) throws(Stopped) {
    let n = g.n
    let KIND = g.KIND
    let RANK = g.RANK
    let EF = g.EF
    let ET = g.ET
    let layerStart = g.layerStart
    func passed(_ u: Int) -> Bool { empty != nil && KIND[u] == Kind.DUMMY && empty?[RANK[u]] == 1 }
    // Each edge from one point that is held in place to the next, past the bends in ranks that hold nothing else.
    var a: [Int] = []
    var b: [Int] = []
    var da: [Double] = []
    var db: [Double] = []
    for e in 0..<EF.count {
        if passed(EF[e]) { continue }
        let f = follow(g, empty, e, 1)
        a.append(EF[e])
        b.append(ET[f])
        da.append(g.EFD[e])
        db.append(g.ETD[f])
    }
    try work.charge(EF.count + n, Weight.snap)
    func off(_ k: Int) -> Double { xs[b[k]] + db[k] - xs[a[k]] - da[k] }
    // The nodes in line with each other move as one.
    var block = [Int].filled(0, n)
    // Swift: Kotlin's nullable IntList array, every slot filled below; the lists live in `members` itself.
    var members = [[Int]].filled([], n)
    for i in 0..<n {
        block[i] = i
        members[i] = [i]
    }
    func join(_ x: Int, _ y: Int) {
        var keep = block[x]
        var drop = block[y]
        if keep == drop { return }
        if members[keep].count < members[drop].count {
            let t = keep
            keep = drop
            drop = t
        }
        let dropped = members[drop]
        for i in 0..<dropped.count {
            let v = dropped[i]
            block[v] = keep
            members[keep].append(v)
        }
        members[drop] = []
    }
    var near: [Int] = []
    for k in 0..<a.count {
        let d = off(k).magnitude
        if d < 0.01 {
            join(a[k], b[k])
        } else if d <= BEND_SNAP {
            near.append(k)
        }
    }
    if near.count == 0 { return }
    StableSort.sort(&near) { x, y in
        let d = off(x).magnitude - off(y).magnitude
        return d < 0.0 ? -1 : d > 0.0 ? 1 : x - y
    }
    func gap(_ v: Int) -> Double { halfRoom(g, opt, v) }
    // Whether every node of a block can move by `shift` and keep its room from those beside it.
    func free(_ id: Int, _ shift: Double) -> Bool {
        let list = members[id]
        for t in 0..<list.count {
            let v = list[t]
            let s = layerStart[RANK[v]]
            let end = layerStart[RANK[v] + 1]
            let i = s + g.pos[v]
            if i > s && block[g.order[i - 1]] != id && xs[v] + shift - xs[g.order[i - 1]] < gap(v) + gap(g.order[i - 1]) - 0.01 { return false }
            if i + 1 < end && block[g.order[i + 1]] != id && xs[g.order[i + 1]] - xs[v] - shift < gap(v) + gap(g.order[i + 1]) - 0.01 { return false }
        }
        return true
    }
    func allDummies(_ id: Int) -> Bool {
        let list = members[id]
        for t in 0..<list.count where KIND[list[t]] != Kind.DUMMY { return false }
        return true
    }
    try work.charge(near.count, Weight.snap)
    for t in 0..<near.count {
        let k = near[t]
        let d = off(k)
        if d.magnitude < 0.01 {
            join(a[k], b[k])
            continue
        }
        if d.magnitude > BEND_SNAP || block[a[k]] == block[b[k]] { continue }
        // The smaller of the two blocks moves, if it can; else the other.
        let upper = block[a[k]]
        let lower = block[b[k]]
        let first = members[upper].count <= members[lower].count ? upper : lower
        for choice in 0..<2 {
            let id = choice == 0 ? first : (first == upper ? lower : upper)
            let shift = id == upper ? d : -d
            if d.magnitude > SNAP && !allDummies(id) { continue }
            if !free(id, shift) { continue }
            let list = members[id]
            for u in 0..<list.count { xs[list[u]] += shift }
            join(a[k], b[k])
            break
        }
    }
}

// Marks the ranks that hold nothing but the bends of edges, if there are any.
private func emptyRanks(_ g: Graph) -> [Int]? {
    let maxRank = g.maxRank
    let KIND = g.KIND
    let layerStart = g.layerStart
    // Swift: `order` is a `var` of Graph, so it is read through `g`.
    var empty = [Int].filled(0, maxRank + 1)
    var any = false
    // Swift: stride, since `1..<maxRank` traps when maxRank is 0.
    for r in stride(from: 1, to: maxRank, by: 1) {
        var only = layerStart[r + 1] > layerStart[r]
        var i = layerStart[r]
        while only && i < layerStart[r + 1] {
            if KIND[g.order[i]] != Kind.DUMMY { only = false }
            i += 1
        }
        if only {
            empty[r] = 1
            any = true
        }
    }
    return any ? empty : nil
}

// Gives every piece that does not run straight down a track across its gap, and counts the
// tracks of each gap. Two pieces in one gap share a track only where they cannot be mistaken
// for each other: where they do not overlap, or where they leave from or arrive at the same
// point, as the branches of a tree do. Which of two goes above the other is whichever makes
// them cross less. With `curved`, the tracks are levels for curves to turn onto, and only the
// pieces that would run along or too near another get one: each group of those counts its
// tracks from its own first. `room` is the height of the gap under each rank, and `tall`
// receives the height that a gap whose curves mostly cross each other should have instead of levels.
private func assignTracks(
    _ pieces: Pieces, _ trackCount: inout [Int], _ curved: Bool, _ room: [Double], _ tall: inout [Double], _ work: Work
) throws(Stopped) {
    let from = pieces.from
    let to = pieces.to
    let rank = pieces.rank
    // Swift: `track` and `levels` are local copies of the lists in `pieces`, which this function
    // alone changes; the defer writes them back on every way out.
    var track = pieces.track
    var levels = pieces.levels
    defer {
        pieces.track = track
        pieces.levels = levels
    }
    let wide = pieces.wide
    let total = from.count
    // Upstream's `byRank` Map, in insertion order: the ranks as first seen, and each rank's pieces.
    var byRank = [[Int]?].filled(nil, trackCount.count)
    var rankOrder: [Int] = []
    for k in 0..<total {
        track.append(-1)
        levels.append(0)
        if abs(from[k] - to[k]) < IN_LINE { continue }
        if byRank[rank[k]] != nil {
            byRank[rank[k]]?.append(k)
        } else {
            var created: [Int] = []
            created.append(k)
            byRank[rank[k]] = created
            rankOrder.append(rank[k])
        }
    }
    if rankOrder.count == 0 { return }
    // The pieces are compared pair by pair, so where each begins and ends across the flow is worked out once.
    var LO = [Double].filled(0, total)
    var HI = [Double].filled(0, total)
    for k in 0..<total {
        LO[k] = Js.min(from[k], to[k])
        HI[k] = Js.max(from[k], to[k])
    }
    func within(_ x: Double, _ k: Int) -> Int { x >= LO[k] - IN_LINE && x <= HI[k] + IN_LINE ? 1 : 0 }
    func mates(_ a: Int, _ b: Int) -> Bool { abs(from[a] - from[b]) < IN_LINE || abs(to[a] - to[b]) < IN_LINE }
    func overlap(_ a: Int, _ b: Int) -> Bool { LO[a] < HI[b] - IN_LINE && LO[b] < HI[a] - IN_LINE }
    // Whether a and b need tracks of their own.
    func clash(_ a: Int, _ b: Int) -> Bool { overlap(a, b) && !mates(a, b) }
    // Whether one of a and b could cross the other, depending on which is above.
    func meet(_ a: Int, _ b: Int) -> Bool {
        overlap(a, b) || within(to[a], b) + within(from[b], a) + within(to[b], a) + within(from[a], b) > 0
    }
    // How often a and b cross with a on the higher track: a's way down through b, and b's way down to itself through a.
    func crossings(_ a: Int, _ b: Int) -> Int { within(to[a], b) + within(from[b], a) }
    // Returns pairs of list indices, smaller first. Omitted pairs cannot meet or clash.
    func nearPairs(_ list: [Int]) throws(Stopped) -> [Int] {
        var byLo = Array(0..<list.count)
        StableSort.sort(&byLo, 0, list.count) { a, b in Js.order(LO[list[a]] - LO[list[b]]) }
        var pairs: [Int] = []
        for x in 0..<byLo.count {
            let i = byLo[x]
            let reach = HI[list[i]] + 4 * IN_LINE
            var y = x + 1
            while y < byLo.count && LO[list[byLo[y]]] <= reach {
                let j = byLo[y]
                pairs.append(Swift.min(i, j))
                pairs.append(Swift.max(i, j))
                y += 1
            }
        }
        try work.charge(list.count + pairs.count, Weight.nearPairs)
        return pairs
    }

    // Gives the pieces of one gap in `list` their tracks, and each the number of tracks that the
    // pieces it has to do with take between them, counting its own from the first of those.
    // Returns the number of tracks. The pieces come without tracks.
    // Swift: `list` is inout because it is sorted in place, as the Kotlin list is.
    func lay(_ list: inout [Int]) throws(Stopped) -> Int {
        // A plain order to start from, and to keep where nothing says otherwise: the pieces that
        // reach furthest go first, so that those of one fan nest.
        StableSort.sort(&list) { a, b in
            let d = Js.or(HI[b] - LO[b] - (HI[a] - LO[a]), Js.or(LO[a] - LO[b], Double(a - b)))
            return Js.order(d)
        }
        let count = list.count
        var above: [[Int]] = []
        var group = Array(0..<count)
        func find(_ i0: Int) -> Int {
            var i = i0
            while group[i] != i {
                let next = group[group[i]]
                group[i] = next
                i = next
            }
            return i
        }
        let weighed = count <= MAX_WEIGHED
        // Avoid storing quadratically many pairs in dense gaps.
        let pairs = try weighed ? nearPairs(list) : []
        var clashes: [[Int]] = []
        if weighed { for _ in 0..<count { clashes.append([]) } }
        var p = 0
        while p < pairs.count {
            let i = pairs[p]
            let j = pairs[p + 1]
            p += 2
            if !clash(list[i], list[j]) { continue }
            clashes[i].append(j)
            clashes[j].append(i)
        }
        var sequence: [Int] = []
        sequence.reserveCapacity(count)
        for i in 0..<count { sequence.append(i) }
        if weighed {
            // above[j] lists the pieces that should be above list[j]. The order follows as many of
            // these as it can: a piece is placed once all that should be above it are, and when
            // none is free, the one with the fewest still waiting.
            var waiting = [Int].filled(0, count)
            var after: [[Int]] = []
            for _ in 0..<count {
                above.append([])
                after.append([])
            }
            p = 0
            while p < pairs.count {
                let i = pairs[p]
                let j = pairs[p + 1]
                p += 2
                let a = list[i]
                let b = list[j]
                if !meet(a, b) { continue }
                let gi = find(i)
                let gj = find(j)
                group[gi] = gj
                let ab = crossings(a, b)
                let ba = crossings(b, a)
                if ab == ba { continue }
                let first = ab < ba ? i : j
                let second = ab < ba ? j : i
                above[second].append(first)
                after[first].append(second)
                waiting[second] += 1
            }
            var placed = [Bool].filled(false, count)
            sequence = []
            sequence.reserveCapacity(count)
            try work.charge(count * count, Weight.lay)
            for _ in 0..<count {
                var pick = -1
                for i in 0..<count {
                    if placed[i] { continue }
                    if pick < 0 || waiting[i] < waiting[pick] { pick = i }
                    if waiting[i] == 0 { break }
                }
                placed[pick] = true
                sequence.append(pick)
                let next = after[pick]
                for t in 0..<next.count { waiting[next[t]] -= 1 }
            }
        }
        // `taken` holds the tracks of the pieces a piece clashes with; a stamp per track marks them.
        var takenStamp = [Int].filled(0, count + 1)
        var stamp = 0
        var onTrack: [[Int]] = []
        var rows = 0
        var steps = 0
        for s in 0..<sequence.count {
            let at = sequence[s]
            let k = list[at]
            var t = 0
            if at < above.count {
                let list2 = above[at]
                for q in 0..<list2.count {
                    let i = list2[q]
                    if track[list[i]] >= t { t = track[list[i]] + 1 }
                }
            }
            if weighed {
                stamp += 1
                let mine = clashes[at]
                for q in 0..<mine.count {
                    let value = track[list[mine[q]]]
                    if value >= 0 && value <= count { takenStamp[value] = stamp }
                }
                while t <= count && takenStamp[t] == stamp { t += 1 }
            } else {
                while t < onTrack.count && clashesAny(onTrack[t], k, clash) {
                    steps += onTrack[t].count
                    t += 1
                }
                if t == onTrack.count { onTrack.append([]) }
                onTrack[t].append(k)
            }
            track[k] = t
            if t >= rows { rows = t + 1 }
        }
        try work.charge(steps + count, Weight.lay)
        var first = [Int].filled(rows, count)
        var last = [Int].filled(-1, count)
        for i in 0..<count {
            let root = find(i)
            first[root] = Swift.min(first[root], track[list[i]])
            last[root] = Swift.max(last[root], track[list[i]])
        }
        for i in 0..<count {
            let root = find(i)
            levels[list[i]] = last[root] - first[root] + 1
            if curved { track[list[i]] = track[list[i]] - first[root] }
        }
        return rows
    }

    var lineA = [Double].filled(0, 2 * SAMPLES + 2)
    var lineB = [Double].filled(0, 2 * SAMPLES + 2)
    // Swift: `out` is inout, since the Kotlin writes into the buffer it is given.
    func sample(_ k: Int, _ h: Double, _ out: inout [Double]) {
        let c = ease(to[k] - from[k], h)
        for i in 0...SAMPLES {
            let t = Double(i) / Double(SAMPLES)
            let u = 1 - t
            out[2 * i] = from[k] + (to[k] - from[k]) * t * t * (3 - 2 * t)
            out[2 * i + 1] = h * (3 * c * t * u * u + 3 * (1 - c) * t * t * u + t * t * t)
        }
    }
    func reaches(_ points: [Double], _ line: [Double], _ limit: Double) -> Bool {
        // Allow rounding error in the cheap distance check before calling the exact hypot.
        let bound = limit * limit * (1 + 1e-9)
        for i in 0...SAMPLES {
            let px = points[2 * i]
            let py = points[2 * i + 1]
            for j in 0..<SAMPLES {
                let dx = line[2 * j + 2] - line[2 * j]
                let dy = line[2 * j + 3] - line[2 * j + 1]
                let t = Js.max(0.0, Js.min(1.0, ((px - line[2 * j]) * dx + (py - line[2 * j + 1]) * dy) / Js.or(dx * dx + dy * dy, 1.0)))
                let ex = px - line[2 * j] - t * dx
                let ey = py - line[2 * j + 1] - t * dy
                if ex * ex + ey * ey < bound && Js.hypotOf(ex, ey) < limit { return true }
            }
        }
        return false
    }
    func near(_ a: Int, _ b: Int, _ height: Double, _ limit: Double) -> Bool {
        let h = Js.max(height / 2, height - 2 * LEVEL_LEAD)
        sample(a, h, &lineA)
        sample(b, h, &lineB)
        return reaches(lineA, lineB, limit) || reaches(lineB, lineA, limit)
    }

    var level = [Bool].filled(false, total)
    var beside = [Bool].filled(false, total)
    for ro in 0..<rankOrder.count {
        let r = rankOrder[ro]
        var all = byRank[r] ?? []
        if !curved {
            trackCount[r] = try lay(&all)
            // Swift: Kotlin's `lay` sorts the list held in byRank itself; write it back to match.
            byRank[r] = all
            continue
        }
        if all.count > MAX_WEIGHED { continue }
        // The pieces that turn onto levels: first those that run far across and have another such
        // piece to be told apart from, then any two that would pass too near each other as plain
        // curves.
        var far: [Int] = []
        for q in 0..<all.count where wide[all[q]] == 1 { far.append(all[q]) }
        _ = try lay(&far)
        // Upstream's `level` Set: membership only, and how many members.
        var levelSize = 0
        for q in 0..<far.count {
            let k = far[q]
            if levels[k] > 1 && !level[k] {
                level[k] = true
                levelSize += 1
            }
        }
        let pairs = try nearPairs(all)
        try work.charge(pairs.count, Weight.pair)
        var p = 0
        while p < pairs.count {
            let a = all[pairs[p]]
            let b = all[pairs[p + 1]]
            p += 2
            if (level[a] && level[b]) || !clash(a, b) || (from[a] < to[a]) != (from[b] < to[b]) { continue }
            try work.charge(1, Weight.near)
            if near(a, b, room[r], wide[a] == 1 || wide[b] == 1 ? LEVEL_CLEAR : LEVEL_TOUCH) {
                if !level[a] {
                    level[a] = true
                    levelSize += 1
                }
                if !level[b] {
                    level[b] = true
                    levelSize += 1
                }
            }
        }
        for q in 0..<far.count {
            let k = far[q]
            track[k] = -1
            levels[k] = 0
        }
        if levelSize == 0 { continue }
        var crossing = 0
        var alongside = 0
        p = 0
        while p < pairs.count {
            let a = all[pairs[p]]
            let b = all[pairs[p + 1]]
            p += 2
            if level[a] && level[b] {
                if !overlap(a, b) { continue }
                if (from[a] < to[a]) != (from[b] < to[b]) {
                    crossing += 1
                } else if !mates(a, b) {
                    alongside += 1
                }
            } else if (level[a] || level[b]) && meet(a, b) {
                beside[a] = true
                beside[b] = true
            }
        }
        if crossing > alongside {
            for q in 0..<all.count {
                let k = all[q]
                if (HI[k] - LO[k]) * CROSSED_SLOPE > tall[r] { tall[r] = (HI[k] - LO[k]) * CROSSED_SLOPE }
            }
            continue
        }
        // With them go the short pieces that could cross one of them, so that each has its place
        // among the levels and crosses none.
        var members: [Int] = []
        for q in 0..<all.count {
            let k = all[q]
            if level[k] || (wide[k] != 1 && beside[k]) { members.append(k) }
        }
        _ = try lay(&members)
        var most = 0
        for q in 0..<members.count where levels[members[q]] > most { most = levels[members[q]] }
        trackCount[r] = most
    }
}

// `onTrack[t]?.some((other) => clash(k, other))`.
private func clashesAny(_ list: [Int], _ k: Int, _ clash: (Int, Int) -> Bool) -> Bool {
    for i in 0..<list.count where clash(k, list[i]) { return true }
    return false
}

// Moves the bends in ranks that hold only bends onto the straight line between the nearest points
// of their edges that are held in place, and marks the ones that can be left out of the route.
// `firstDummy` and `span` give each edge's run of bends, one in every rank. `sep` is the room
// kept between the bends of twin edges, or 0 to leave those out as well.
private func straighten(
    _ g: Graph, _ xs: inout [Double], _ empty: [Int], _ firstDummy: [Int], _ span: [Int], _ sep: Double, _ onLine: inout [Bool]
) {
    let maxRank = g.maxRank
    let EF = g.EF
    let ET = g.ET
    // Swift: EFD, ETD, succE, predE, order and pos are `var`s of Graph, so they are read through `g`.
    let succStart = g.succStart
    let predStart = g.predStart
    let layerStart = g.layerStart

    var want = [Double].filled(0, xs.count)
    // The points that each bend's edge runs between, across the ranks that hold only bends.
    var from = [Double].filled(0, xs.count)
    var to = [Double].filled(0, xs.count)
    for ei in 0..<firstDummy.count {
        let d0 = firstDummy[ei]
        if d0 < 0 { continue }
        let end = d0 + span[ei] - 1
        // A bend's rank is its place in the run, counted from the rank after the edge's first node.
        let base = g.RANK[d0]
        var d = d0
        while d < end {
            if empty[base + d - d0] == 0 {
                d += 1
                continue
            }
            var last = d
            while last + 1 < end && empty[base + last + 1 - d0] != 0 { last += 1 }
            let above = g.predE[predStart[d]]
            let below = g.succE[succStart[last]]
            let x0 = xs[EF[above]] + g.EFD[above]
            let x1 = xs[ET[below]] + g.ETD[below]
            let steps = last - d + 2
            for k in d...last {
                want[k] = x0 + ((x1 - x0) * Double(k - d + 1)) / Double(steps)
                from[k] = x0
                to[k] = x1
            }
            d = last + 1
        }
    }

    // Nothing in such a rank is in a bend's way, so each one goes onto its line and out of the
    // route. Only twins stay: bends of edges that run between the same two points, which would
    // otherwise be drawn as one. They take places a little apart, around the line.
    var twins: [Int] = []
    // Swift: stride, since `1..<maxRank` traps when maxRank is 0.
    for r in stride(from: 1, to: maxRank, by: 1) {
        if empty[r] == 0 { continue }
        let s = layerStart[r]
        let end = layerStart[r + 1]
        var row = Array(g.order[s..<end])
        StableSort.sort(&row, 0, row.count) { a, b in Js.order(Js.or(from[a] - from[b], Js.or(to[a] - to[b], Double(a - b)))) }
        var i = 0
        while i < row.count {
            twins.removeAll(keepingCapacity: true)
            var j = i
            while j < row.count && abs(from[row[j]] - from[row[i]]) < TWIN && abs(to[row[j]] - to[row[i]]) < TWIN {
                twins.append(row[j])
                j += 1
            }
            // The twins keep the order the rank gave them, so that two edges do not swap sides on the way.
            StableSort.sort(&twins) { a, b in g.pos[a] - g.pos[b] }
            for k in 0..<twins.count {
                let d = twins[k]
                xs[d] = want[d] + (Double(k) - Double(twins.count - 1) / 2.0) * sep
                if twins.count == 1 || sep == 0.0 { onLine[d] = true }
            }
            i = j
        }
    }
}

// In a rank that holds labels and bends but no nodes, a bend is there to take its edge straight
// through between the labels. Where the edge would pass clear of every label anyway, the bend
// is left out, and the edge turns in the whole height between the ranks on either side.
private func pastLabels(
    _ g: Graph, _ xs: inout [Double], _ firstDummy: [Int], _ span: [Int], _ clear: Double, _ onLine: inout [Bool]
) {
    let maxRank = g.maxRank
    let W = g.W
    let KIND = g.KIND
    let RANK = g.RANK
    let EF = g.EF
    let ET = g.ET
    // Swift: EFD, ETD, succE, predE and order are `var`s of Graph, so they are read through `g`.
    let succStart = g.succStart
    let predStart = g.predStart
    let layerStart = g.layerStart
    var labelled = [Bool].filled(false, maxRank + 1)
    var any = false
    // Swift: stride, since `1..<maxRank` traps when maxRank is 0.
    for r in stride(from: 1, to: maxRank, by: 1) {
        var labels = false
        var others = false
        for i in stride(from: layerStart[r], to: layerStart[r + 1], by: 1) {
            let kind = KIND[g.order[i]]
            if kind == Kind.LABEL {
                labels = true
            } else if kind != Kind.DUMMY {
                others = true
            }
        }
        if labels && !others {
            labelled[r] = true
            any = true
        }
    }
    if !any { return }
    for ei in 0..<firstDummy.count {
        let d0 = firstDummy[ei]
        if d0 < 0 { continue }
        let end = d0 + span[ei] - 1
        // Swift: stride, since `d0..<end` traps if a span were 0.
        for d in stride(from: d0, to: end, by: 1) {
            if KIND[d] != Kind.DUMMY || !labelled[RANK[d]] { continue }
            // The points on either side that the edge is held at, past any bends already left out.
            var first = d
            var last = d
            while first > d0 && onLine[first - 1] { first -= 1 }
            while last + 1 < end && onLine[last + 1] { last += 1 }
            let above = g.predE[predStart[first]]
            let below = g.succE[succStart[last]]
            let from = xs[EF[above]] + g.EFD[above]
            let to = xs[ET[below]] + g.ETD[below]
            let lo = Js.min(from, to) - clear
            let hi = Js.max(from, to) + clear
            var free = true
            let r = RANK[d]
            var i = layerStart[r]
            while free && i < layerStart[r + 1] {
                let label = g.order[i]
                if KIND[label] == Kind.LABEL && xs[label] + W[label] / 2 > lo && xs[label] - W[label] / 2 < hi { free = false }
                i += 1
            }
            if !free { continue }
            onLine[d] = true
            // The bends left out between the two points lie on the line between them.
            let steps = last - first + 2
            for k in first...last { xs[k] = from + ((to - from) * Double(k - first + 1)) / Double(steps) }
        }
    }
}

// Returns [final crossings, crossings before grouping or reordering].
// Swift: the order and positions are changed in place through `g.order` and `g.pos`, never through a local copy.
private func reduceCrossings(_ g: Graph, _ nodes: [LNode], _ work: Work) throws(Stopped) -> [Int] {
    let n = g.n
    let real = g.real
    let maxRank = g.maxRank
    let W = g.W
    let EF = g.EF
    let ET = g.ET
    let succStart = g.succStart
    let predStart = g.predStart
    let layerStart = g.layerStart
    let offsets = g.offsets
    let fixed = g.fixed
    let GRP = g.GRP
    let groupParent = g.groupParent
    var widest = 0
    for r in 0...maxRank { widest = Swift.max(widest, layerStart[r + 1] - layerStart[r]) }
    if widest < 2 { return [0, 0] }
    // With offsets, edges that reach one node at different offsets take separate places along it.
    var place: [Int]? = offsets ? [Int].filled(0, EF.count) : nil
    // Local offset indices and counts do not depend on node order.
    var placeIn = [Int].filled(0, place != nil ? EF.count : 0)
    var places = [Int].filled(0, place != nil ? n : 0)
    // parity: a copy, as Kotlin's `copyOf`; sorted in place with offsets.
    var leaving = g.succE
    var mixed = [Bool].filled(false, place != nil ? n : 0)
    if place != nil {
        // parity: a copy, as Kotlin's `copyOf`.
        var arriving = g.predE
        func byOffset(_ list: inout [Int], _ from: Int, _ to: Int, _ dx: [Double]) -> Bool {
            for k in stride(from: from + 1, to: to, by: 1) {
                if dx[list[k]] == dx[list[from]] { continue }
                StableSort.sort(&list, from, to) { a, b in Js.order(dx[a] - dx[b]) }
                return true
            }
            return false
        }
        for v in 0..<n {
            places[v] = 1
            // parity: `byOffset` reads the offsets and has no `g` to write them through.
            if byOffset(&arriving, predStart[v], predStart[v + 1], g.ETD) {
                for k in stride(from: predStart[v] + 1, to: predStart[v + 1], by: 1) {
                    if g.ETD[arriving[k]] != g.ETD[arriving[k - 1]] { places[v] += 1 }
                    placeIn[arriving[k]] = places[v] - 1
                }
            }
            // parity: `byOffset` reads the offsets and has no `g` to write them through.
            if byOffset(&leaving, succStart[v], succStart[v + 1], g.EFD) { mixed[v] = true }
        }
    }
    var size = 1
    while size < (place != nil ? widest + EF.count : widest) { size = size << 1 }
    var tree = [Int].filled(0, 2 * size)
    var targets = [Int].filled(0, EF.count)
    let countUnits = n + EF.count

    // merfolk: `charged` false where the caller charged the count as optional work.
    func count(charged: Bool = true) throws(Stopped) -> Int {
        if charged { try work.charge(countUnits, Weight.count) }
        var total = 0
        for r in 0..<maxRank {
            var southLen = layerStart[r + 2] - layerStart[r + 1]
            if place != nil {
                var next = 0
                for i in layerStart[r + 1]..<layerStart[r + 2] {
                    let v = g.order[i]
                    for k in predStart[v]..<predStart[v + 1] { place?[g.predE[k]] = next + placeIn[g.predE[k]] }
                    next += places[v]
                }
                southLen = next
            }
            if southLen < 2 { continue }
            var t = 0
            for i in layerStart[r]..<layerStart[r + 1] {
                let v = g.order[i]
                let from = succStart[v]
                let to = succStart[v + 1]
                let t0 = t
                for k in from..<to {
                    targets[t] = place?[leaving[k]] ?? g.pos[ET[g.succE[k]]]
                    t += 1
                }
                let d = t - t0
                if d < 2 { continue }
                if place != nil && mixed[v] {
                    // Sort equal-offset edges by destination to avoid counting shared endpoints as crossings.
                    for a in stride(from: t0 + 1, to: t, by: 1) {
                        let item = targets[a]
                        let dx = g.EFD[leaving[from + a - t0]]
                        var b = a - 1
                        while b >= t0 && g.EFD[leaving[from + b - t0]] == dx && targets[b] > item {
                            targets[b + 1] = targets[b]
                            b -= 1
                        }
                        targets[b + 1] = item
                    }
                } else if d <= 12 {
                    for a in stride(from: t0 + 1, to: t, by: 1) {
                        let item = targets[a]
                        var b = a - 1
                        while b >= t0 && targets[b] > item {
                            targets[b + 1] = targets[b]
                            b -= 1
                        }
                        targets[b + 1] = item
                    }
                } else {
                    // Swift: Kotlin's `targets.sort(t0, t)`; the items are plain numbers, so any correct sort gives the same result.
                    StableSort.sort(&targets, t0, t) { a, b in a < b ? -1 : a > b ? 1 : 0 }
                }
            }
            if t < 2 { continue }
            var leaves = 1
            while leaves < southLen { leaves = leaves << 1 }
            for i in 0..<(2 * leaves) { tree[i] = 0 }
            for k in 0..<t {
                var i = targets[k] + leaves
                tree[i] += 1
                while i > 1 {
                    if (i & 1) == 0 { total += tree[i + 1] }
                    i = i >> 1
                    tree[i] += 1
                }
            }
        }
        return total
    }

    let declared = try count()
    var bary = [Double].filled(0.0, n)
    var moving = [Int].filled(0, widest)
    var spare = [Int].filled(0, widest)

    // Keep groups contiguous, ordering each by its mean key.
    let groups = groupParent?.count ?? 0
    var depth = [Int].filled(0, groups)
    if let groupParent {
        for gr in 0..<groups {
            var p = gr
            while p >= 0 {
                depth[gr] += 1
                p = groupParent[p]
            }
        }
    }
    var groupSum = [Double].filled(0.0, groups)
    var groupCount = [Int].filled(0, groups)
    var groupFirst = [Int].filled(0, groups)
    func arrange(_ r: Int, _ key: [Double]) {
        // Swift: called only with groups; Kotlin's `GRP!!` and `groupParent!!`.
        guard let grp = GRP, let parent = groupParent else { return }
        let s = layerStart[r]
        let e = layerStart[r + 1]
        for i in s..<e {
            var gr = grp[g.order[i]]
            while gr >= 0 {
                groupSum[gr] = 0.0
                groupCount[gr] = 0
                gr = parent[gr]
            }
        }
        for i in s..<e {
            let v = g.order[i]
            var gr = grp[v]
            while gr >= 0 {
                if groupCount[gr] == 0 { groupFirst[gr] = i }
                groupSum[gr] += key[v]
                groupCount[gr] += 1
                gr = parent[gr]
            }
        }
        // Compare siblings in their nearest common group; group items use n + group ID.
        func value(_ item: Int) -> Double { item >= n ? groupSum[item - n] / Double(groupCount[item - n]) : key[item] }
        func first(_ item: Int) -> Int { item >= n ? groupFirst[item - n] : s + g.pos[item] }
        var row = Array(g.order[s..<e])
        StableSort.sort(&row, 0, row.count) { a, b in
            var ia = a
            var ib = b
            var ca = grp[a]
            var cb = grp[b]
            var da = ca < 0 ? 0 : depth[ca]
            var db = cb < 0 ? 0 : depth[cb]
            while da > db {
                ia = n + ca
                ca = parent[ca]
                da -= 1
            }
            while db > da {
                ib = n + cb
                cb = parent[cb]
                db -= 1
            }
            while ca != cb {
                ia = n + ca
                ca = parent[ca]
                ib = n + cb
                cb = parent[cb]
            }
            return Js.order(Js.or(value(ia) - value(ib), Double(first(ia) - first(ib))))
        }
        for i in s..<e { g.order[i] = row[i - s] }
        for i in s..<e { g.pos[g.order[i]] = i - s }
    }
    if GRP != nil {
        var at = [Double].filled(0.0, n)
        for r in 0...maxRank {
            for i in layerStart[r]..<layerStart[r + 1] { at[g.order[i]] = Double(i - layerStart[r]) }
            arrange(r, at)
        }
    }
    var best = try GRP != nil ? count() : declared
    if best == 0 { return [0, declared] }
    // parity: a copy, as Kotlin's `copyOf`.
    var bestOrder = g.order
    // Require improvements over both the grouped and ungrouped starting orders.
    let start = Swift.min(best, declared)
    let sweepUnits = n + EF.count
    // merfolk: what follows is optional work (Control.swift), which stops at the end of its share of
    // the budget with the best order found by then: each sweep with the count after it, the swaps, a
    // second run and the tie-breaks between orders are made only while the share has room for them.
    let end = work.shareEnd()
    var cut = false
    var outUnits = 0
    for r in 0...maxRank { outUnits += (layerStart[r + 1] - layerStart[r]) * (layerStart[r + 1] - layerStart[r]) }

    func sweep(_ down: Bool, _ biasRight: Bool) {
        let first = down ? predStart : succStart
        let other = down ? EF : ET
        // Swift: Kotlin's `1..maxRank` is empty when maxRank is 0; a Swift closed range would trap.
        for step in stride(from: 1, through: maxRank, by: 1) {
            let r = down ? step : maxRank - step
            if fixed[r] != 0 { continue }
            let s = layerStart[r]
            let e = layerStart[r + 1]
            var movable = 0
            for i in s..<e {
                let v = g.order[i]
                let pin = v < real ? nodes[v].pin : 0
                if pin != 0 {
                    bary[v] = Double(pin) * 1e9
                    moving[movable] = v
                    movable += 1
                    continue
                }
                let from = first[v]
                let to = first[v + 1]
                if from == to {
                    if GRP != nil {
                        // Preserve relative position when there are no neighbours in the adjacent rank.
                        let across = down ? layerStart[r] - layerStart[r - 1] : layerStart[r + 2] - layerStart[r + 1]
                        bary[v] = Double((i - s) * across) / Double(e - s)
                        continue
                    }
                    bary[v] = -1.0
                    continue
                }
                var sum = 0.0
                for k in from..<to {
                    let ek = down ? g.predE[k] : g.succE[k]
                    let u = other[ek]
                    sum += Double(g.pos[u])
                    if offsets && W[u] > 0 { sum += (down ? g.EFD[ek] : g.ETD[ek]) / W[u] }
                }
                bary[v] = sum / Double(to - from)
                moving[movable] = v
                movable += 1
            }
            if GRP != nil {
                arrange(r, bary)
                continue
            }
            if movable < 2 { continue }
            // parity: `sortByBary` reads the positions and has no `g` to write them through.
            sortByBary(&moving, movable, bary, g.pos, biasRight, &spare)
            var k = 0
            for i in s..<e {
                if bary[g.order[i]] != -1.0 {
                    g.order[i] = moving[k]
                    k += 1
                }
            }
            for i in s..<e { g.pos[g.order[i]] = i - s }
        }
    }

    // How many pairs of nodes in one rank are not in the order they were given.
    func outOfOrder() -> Int {
        var total = 0
        for r in 0...maxRank {
            for i in layerStart[r]..<layerStart[r + 1] {
                if g.order[i] >= real { continue }
                for j in (i + 1)..<layerStart[r + 1] where g.order[j] < g.order[i] { total += 1 }
            }
        }
        return total
    }
    func settlePositions() {
        for r in 0...maxRank { for i in layerStart[r]..<layerStart[r + 1] { g.pos[g.order[i]] = i - layerStart[r] } }
    }

    // Adjacent swaps can remove crossings missed by barycenter sweeps.
    func pinOf(_ v: Int) -> Int { v < real ? nodes[v].pin : 0 }
    func at(_ e: Int, _ up: Bool) -> Double {
        let u = up ? EF[e] : ET[e]
        return offsets && W[u] > 0 ? Double(g.pos[u]) + (up ? g.EFD[e] : g.ETD[e]) / W[u] : Double(g.pos[u])
    }
    // Crossings between a and b, assuming a is left of b.
    func between(_ a: Int, _ b: Int) -> Int {
        var c = 0
        for k in predStart[a]..<predStart[a + 1] {
            let x = at(g.predE[k], true)
            for j in predStart[b]..<predStart[b + 1] where x > at(g.predE[j], true) { c += 1 }
        }
        for k in succStart[a]..<succStart[a + 1] {
            let x = at(g.succE[k], false)
            for j in succStart[b]..<succStart[b + 1] where x > at(g.succE[j], false) { c += 1 }
        }
        return c
    }
    // merfolk: false when it stopped at the end of its share, after the rank it was on.
    func transpose() throws(Stopped) -> Bool {
        for _ in 0..<8 {
            var improved = false
            for r in 0...maxRank {
                if fixed[r] != 0 { continue }
                let s = layerStart[r]
                var units = 0
                var i = s
                while i + 1 < layerStart[r + 1] {
                    let a = g.order[i]
                    let b = g.order[i + 1]
                    if pinOf(a) != pinOf(b) || (GRP != nil && GRP?[a] != GRP?[b]) {
                        i += 1
                        continue
                    }
                    units += 1 + 2 * ((predStart[a + 1] - predStart[a]) * (predStart[b + 1] - predStart[b]) +
                        (succStart[a + 1] - succStart[a]) * (succStart[b + 1] - succStart[b]))
                    if between(b, a) >= between(a, b) {
                        i += 1
                        continue
                    }
                    g.order[i] = b
                    g.order[i + 1] = a
                    g.pos[b] = i - s
                    g.pos[a] = i + 1 - s
                    improved = true
                    i += 1
                }
                try work.charge(units, Weight.transpose)
                if work.past(end) { return false }
            }
            if !improved { break }
        }
        return true
    }

    // The sweeps are run twice from the same start, going down first and going up first. They
    // often end with as few crossings either way but a different order, and then the one that
    // keeps more of the nodes in the order they were given is the less surprising.
    // Only for graphs small enough to be read node by node: a second run costs as much as the first.
    // parity: a copy, as Kotlin's `copyOf`.
    let initial = g.order
    let small = n <= 600
    var chosen = bestOrder
    var chosenOut = Int.max // upstream: Infinity
    for attempt in 0..<(small ? 2 : 1) {
        if cut { break }
        if attempt > 0 {
            g.order = initial
            settlePositions()
        }
        var found = start
        var foundOrder = initial
        var i = 0
        var stale = 0
        while stale < 4 && i < MAX_SWEEPS {
            if try !work.optional(sweepUnits * Weight.sweep + countUnits * Weight.count, 1, end) {
                cut = true
                break
            }
            sweep((i + attempt) % 2 == 0, i % 4 >= 2)
            let c = try count(charged: false)
            if c < found {
                found = c
                // parity: a copy, as Kotlin's `copyInto`.
                foundOrder = g.order
                stale = 0
                if c == 0 { break }
            }
            i += 1
            stale += 1
        }
        g.order = foundOrder
        if small && found > 0 && !cut {
            settlePositions()
            // Swift: `&&` with a throwing right side loses the typed throw, so the short circuit is spelled out.
            var counted = try transpose()
            if counted { counted = try work.optional(countUnits, Weight.count, end) }
            if counted {
                let c = try count(charged: false)
                if c < found {
                    found = c
                    // parity: a copy, as Kotlin's `copyInto`.
                    foundOrder = g.order
                }
            } else {
                // Swaps not counted are not kept: the order found before them is.
                cut = true
            }
        }
        var out = 0
        if small {
            var counted = !cut
            if counted { counted = try work.optional(outUnits, Weight.outOfOrder, end) }
            if counted {
                out = outOfOrder()
            } else {
                cut = true
                out = Int.max
            }
        }
        if attempt == 0 || found < best || (found == best && out < chosenOut) {
            best = found
            chosen = foundOrder
            chosenOut = out
        }
    }
    g.order = chosen
    settlePositions()
    bestOrder = chosen
    // The retained grouped order may exceed the ungrouped threshold; recount it.
    if GRP != nil { best = try count() }

    // A drawing and its mirror image cross as often too. Of those two, likewise.
    if !small { return [best, declared] }
    for i in 0..<real where nodes[i].pin != 0 { return [best, declared] }
    if chosenOut == 0 || fixed[0] != 0 || fixed[maxRank] != 0 { return [best, declared] }
    if cut { return [best, declared] }
    if try !work.optional(countUnits, Weight.count, end) { return [best, declared] }
    for r in 0...maxRank { g.order[layerStart[r]..<layerStart[r + 1]].reverse() }
    settlePositions()
    // Swift: `||` with a throwing right side loses the typed throw, so the short circuit is spelled out.
    var worse = try count(charged: false) > best
    if !worse { worse = try !work.optional(outUnits, Weight.outOfOrder, end) }
    if !worse { worse = outOfOrder() >= chosenOut }
    if worse { g.order = bestOrder }
    return [best, declared]
}

// Half the room a node, bend or port takes across the flow, with its share of the gap beside it.
// A port on a group's border is a point that an edge passes through, and needs no more than a bend.
private func halfRoom(_ g: Graph, _ opt: LayeredOptions, _ v: Int) -> Double {
    g.W[v] / 2 + (g.KIND[v] == Kind.NODE ? opt.nodeSep : opt.edgeSep) / 2
}

// Brandes-Köpf horizontal coordinate assignment: four aligned layouts, balanced.
private func position(_ g: Graph, _ opt: LayeredOptions, _ work: Work) throws(Stopped) -> [Double] {
    let n = g.n
    let maxRank = g.maxRank
    let W = g.W
    let KIND = g.KIND
    let EF = g.EF
    let ET = g.ET
    let succStart = g.succStart
    let predStart = g.predStart
    let layerStart = g.layerStart
    let segments = EF.count
    let units = n + segments
    try work.charge(units, Weight.position)
    var gap = [Double].filled(0.0, n)
    for i in 0..<n { gap[i] = halfRoom(g, opt, i) }

    // Neighbours in left-to-right order, so the medians can be read off directly.
    var key = [Int].filled(0, segments)
    for e in 0..<segments { key[e] = g.pos[ET[e]] }
    for v in 0..<n where succStart[v + 1] - succStart[v] > 1 { sortRange(&g.succE, succStart[v], succStart[v + 1], key) }
    for e in 0..<segments { key[e] = g.pos[EF[e]] }
    for v in 0..<n where predStart[v + 1] - predStart[v] > 1 { sortRange(&g.predE, predStart[v], predStart[v + 1], key) }

    // An edge between two real nodes may not cross a dummy-to-dummy segment; mark those that would.
    var conflict = [Bool].filled(false, segments)
    // Swift: Kotlin's `1..maxRank` is empty when maxRank is 0; a Swift closed range would trap.
    for r in stride(from: 1, through: maxRank, by: 1) {
        let prevLen = layerStart[r] - layerStart[r - 1]
        let s = layerStart[r]
        let end = layerStart[r + 1]
        var k0 = 0
        var scan = s
        for i in s..<end {
            let v = g.order[i]
            var inner = -1
            if isDummy(KIND[v]) {
                let u = EF[g.predE[predStart[v]]]
                if isDummy(KIND[u]) { inner = u }
            }
            let k1 = inner >= 0 ? g.pos[inner] : prevLen
            if inner >= 0 || i == end - 1 {
                for j in stride(from: scan, through: i, by: 1) {
                    let w = g.order[j]
                    let wDummy = isDummy(KIND[w])
                    for k in predStart[w]..<predStart[w + 1] {
                        let e = g.predE[k]
                        let up = g.pos[EF[e]]
                        if (up < k0 || k1 < up) && !(wDummy && isDummy(KIND[EF[e]])) { conflict[e] = true }
                    }
                }
                scan = i + 1
                k0 = k1
            }
        }
    }

    var results: [[Double]] = []
    results.reserveCapacity(4)
    var root = [Int].filled(0, n)
    var align = [Int].filled(0, n)
    // Offset of each node from its block's root, so that aligned edges meet at their attachment points.
    var shift = [Double].filled(0.0, n)
    var eFrom = [Int].filled(0, n)
    var eTo = [Int].filled(0, n)
    var eW = [Double].filled(0.0, n)
    var indeg = [Int].filled(0, n)
    var outStart = [Int].filled(0, n + 1)
    var outE = [Int].filled(0, n)
    var fill = [Int].filled(0, n)
    var topo = [Int].filled(0, n)
    var x = [Double].filled(0.0, n)

    for variant in 0..<4 {
        try work.charge(units, Weight.position)
        let up = variant < 2
        let right = (variant & 1) == 1
        let start = up ? predStart : succStart
        let other = up ? EF : ET
        for i in 0..<n {
            root[i] = i
            align[i] = i
            shift[i] = 0.0
            indeg[i] = 0
            outStart[i + 1] = 0
            x[i] = 0.0
        }

        for step in 0...maxRank {
            let r = up ? step : maxRank - step
            let s = layerStart[r]
            let end = layerStart[r + 1]
            let adjacent = up ? r - 1 : r + 1
            let adjacentLast = adjacent >= 0 && adjacent <= maxRank ? layerStart[adjacent + 1] - layerStart[adjacent] - 1 : 0
            var prevIdx = -1
            var i = right ? end - 1 : s
            while right ? i >= s : i < end {
                let v = g.order[i]
                let from = start[v]
                let d = start[v + 1] - from
                if d != 0 {
                    let lo = from + ((d - 1) >> 1)
                    let hi = from + (d >> 1)
                    for pass in 0..<2 {
                        if pass == 1 && lo == hi { break }
                        let at = (pass == 0) != right ? lo : hi
                        let e = up ? g.predE[at] : g.succE[at]
                        let w = other[e]
                        let idx = right ? adjacentLast - g.pos[w] : g.pos[w]
                        if align[v] == v && prevIdx < idx && !conflict[e] {
                            align[w] = v
                            root[v] = root[w]
                            align[v] = root[v]
                            shift[v] = shift[w] + (up ? g.EFD[e] : g.ETD[e]) - (up ? g.ETD[e] : g.EFD[e])
                            prevIdx = idx
                        }
                    }
                }
                if right { i -= 1 } else { i += 1 }
            }
        }

        var blockEdges = 0
        for r in 0...maxRank {
            let s = layerStart[r]
            let end = layerStart[r + 1]
            for i in stride(from: s + 1, to: end, by: 1) {
                let a = right ? g.order[i] : g.order[i - 1]
                let b = right ? g.order[i - 1] : g.order[i]
                let sep = gap[a] + gap[b]
                eFrom[blockEdges] = root[a]
                eTo[blockEdges] = root[b]
                eW[blockEdges] = right ? sep - shift[a] + shift[b] : sep + shift[a] - shift[b]
                indeg[root[b]] += 1
                outStart[root[a] + 1] += 1
                blockEdges += 1
            }
        }
        for i in 0..<n { outStart[i + 1] += outStart[i] }
        for i in 0..<n { fill[i] = outStart[i] }
        for e in 0..<blockEdges {
            outE[fill[eFrom[e]]] = e
            fill[eFrom[e]] += 1
        }

        var count = 0
        for i in 0..<n where root[i] == i && indeg[i] == 0 {
            topo[count] = i
            count += 1
        }
        var q = 0
        while q < count {
            let v = topo[q]
            for k in outStart[v]..<outStart[v + 1] {
                let e = outE[k]
                let w = eTo[e]
                if x[v] + eW[e] > x[w] { x[w] = x[v] + eW[e] }
                indeg[w] -= 1
                if indeg[w] == 0 {
                    topo[count] = w
                    count += 1
                }
            }
            q += 1
        }
        for p in stride(from: count - 1, through: 0, by: -1) {
            let v = topo[p]
            var min = Double.infinity
            for k in outStart[v]..<outStart[v + 1] {
                let e = outE[k]
                let cand = x[eTo[e]] - eW[e]
                if cand < min { min = cand }
            }
            if min != Double.infinity && min > x[v] { x[v] = min }
        }
        var xs = [Double].filled(0.0, n)
        for i in 0..<n { xs[i] = (right ? -x[root[i]] : x[root[i]]) + shift[i] }
        results.append(xs)
    }

    var narrowest = 0
    var bestWidth = Double.infinity
    var mins = [Double].filled(0.0, 4)
    var maxs = [Double].filled(0.0, 4)
    for k in 0..<4 {
        var lo = Double.infinity
        var hi = -Double.infinity
        let xs = results[k]
        for i in 0..<n {
            let half = W[i] / 2
            if xs[i] - half < lo { lo = xs[i] - half }
            if xs[i] + half > hi { hi = xs[i] + half }
        }
        mins[k] = lo
        maxs[k] = hi
        if hi - lo < bestWidth {
            bestWidth = hi - lo
            narrowest = k
        }
    }
    for k in 0..<4 {
        let delta = (k & 1) == 0 ? mins[narrowest] - mins[k] : maxs[narrowest] - maxs[k]
        if delta != 0.0 {
            // Swift: written through `results`, as the Kotlin writes through its reference `xs`.
            for i in 0..<n { results[k][i] += delta }
        }
    }

    var out = [Double].filled(0.0, n)
    for i in 0..<n {
        var a = results[0][i]
        var b = results[1][i]
        var c = results[2][i]
        var d = results[3][i]
        var t: Double
        if a > b {
            t = a
            a = b
            b = t
        }
        if c > d {
            t = c
            c = d
            d = t
        }
        if a > c {
            t = a
            a = c
            c = t
        }
        if b > d {
            t = b
            b = d
            d = t
        }
        if b > c {
            t = b
            b = c
            c = t
        }
        out[i] = (b + c) / 2
    }
    return out
}
