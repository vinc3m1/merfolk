// Ported from obsidianmd/pele@3a2f075 (1.13.0), src/svg/cluster.ts: where a cluster's title sits
// (`markCrossings`, `clusterTitleX`, `titleCrossed`). Copyright (c) 2026 kepano. MIT License; the
// full notice is in THIRD_PARTY_NOTICES.md.
//
// Internal. `struckTitle` (the halo drawing) stays in the scene builder, which draws a struck title
// over the edges on a patch of its cluster's fill. Port changes line by line to PeleCluster.kt.

// The x of every route point, by its rounded y: the edges that cross a cluster's top border.
// Upstream's `Map<number, number[]>`: looked up only, and each list kept in insertion order.
package final class Crossings {
    // parity: key(_:) folds -0.0 into 0.0, as a JavaScript Map does; route ys are finite.
    private var byY = [Double: [Double]]() // looked up only

    package init() {}

    // A JavaScript Map key compares -0 and 0 as the same; so does a Swift Double key, but the
    // Kotlin twin needs this, so it stays.
    private func key(_ y: Double) -> Double { y == 0.0 ? 0.0 : y }

    package func get(_ y: Double) -> [Double]? { byY[key(y)] }

    package func add(_ y: Double, _ x: Double) {
        let k = key(y)
        if byY[k] != nil {
            byY[k]?.append(x)
        } else {
            byY[k] = [x]
        }
    }
}

package func markCrossings(_ crossings: Crossings, _ route: [Double]) {
    var k = 0
    while k < route.count {
        crossings.add(Js.round(route[k + 1]), route[k])
        k += 3
    }
}

// Picks where a cluster title sits along the top edge so that edges entering there do not cross it.
package func clusterTitleX(_ c: CNode, _ width: Double, _ crossings: Crossings, _ pad: Double) -> Double {
    if width == 0.0 { return c.x }
    let top = c.y - c.h / 2
    let left = c.x - c.w / 2
    let half = width / 2
    let candidates = [left + pad - 6 + half, c.x, left + c.w - pad + 6 - half]
    guard let xs = crossings.get(Js.round(top)) else { return candidates[0] }
    var best = candidates[0]
    var bestGap = -1.0
    for x in candidates {
        var gap = Double.infinity
        for cx in xs {
            if cx > left && cx < left + c.w { gap = Js.min(gap, abs(cx - x) - half) }
        }
        if gap >= 6 { return x }
        if gap > bestGap + 0.5 {
            bestGap = gap
            best = x
        }
    }
    return best
}

// Whether an edge that enters at the top runs through a title placed at `x`.
package func titleCrossed(_ c: CNode, _ width: Double, _ x: Double, _ crossings: Crossings) -> Bool {
    guard let xs = width > 0 ? crossings.get(Js.round(c.y - c.h / 2)) : nil else { return false }
    let left = c.x - c.w / 2
    for cx in xs {
        if cx > left && cx < left + c.w && abs(cx - x) < width / 2 + 4 { return true }
    }
    return false
}
