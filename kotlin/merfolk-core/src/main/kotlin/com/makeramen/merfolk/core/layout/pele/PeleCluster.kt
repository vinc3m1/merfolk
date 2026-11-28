package com.makeramen.merfolk.core.layout.pele

import com.makeramen.merfolk.core.Js
import kotlin.math.abs
import kotlin.math.min

// Ported from obsidianmd/pele@3a2f075 (1.13.0), src/svg/cluster.ts: where a cluster's title sits
// (`markCrossings`, `clusterTitleX`, `titleCrossed`). Copyright (c) 2026 kepano. MIT License; the
// full notice is in THIRD_PARTY_NOTICES.md.
//
// Internal. `struckTitle` (the halo drawing) stays in the scene builder, which draws a struck title
// over the edges on a patch of its cluster's fill. Port changes line by line to the Swift twin.

// The x of every route point, by its rounded y: the edges that cross a cluster's top border.
// Upstream's `Map<number, number[]>`: looked up only, and each list kept in insertion order.
internal class Crossings {
    private val byY = HashMap<Double, DoubleList>() // looked up only

    // A JavaScript Map key compares -0 and 0 as the same; a Kotlin Double key does not.
    private fun key(y: Double): Double = if (y == 0.0) 0.0 else y

    fun get(y: Double): DoubleList? = byY[key(y)]

    fun add(y: Double, x: Double) {
        val k = key(y)
        val list = byY[k]
        if (list != null) {
            list.add(x)
        } else {
            val fresh = DoubleList()
            fresh.add(x)
            byY[k] = fresh
        }
    }
}

internal fun markCrossings(crossings: Crossings, route: DoubleArray) {
    var k = 0
    while (k < route.size) {
        crossings.add(Js.round(route[k + 1]), route[k])
        k += 3
    }
}

// Picks where a cluster title sits along the top edge so that edges entering there do not cross it.
internal fun clusterTitleX(c: CNode, width: Double, crossings: Crossings, pad: Double): Double {
    if (width == 0.0) return c.x
    val top = c.y - c.h / 2
    val left = c.x - c.w / 2
    val half = width / 2
    val candidates = doubleArrayOf(left + pad - 6 + half, c.x, left + c.w - pad + 6 - half)
    val xs = crossings.get(Js.round(top)) ?: return candidates[0]
    var best = candidates[0]
    var bestGap = -1.0
    for (x in candidates) {
        var gap = Double.POSITIVE_INFINITY
        for (i in 0 until xs.size) {
            val cx = xs[i]
            if (cx > left && cx < left + c.w) gap = min(gap, abs(cx - x) - half)
        }
        if (gap >= 6) return x
        if (gap > bestGap + 0.5) {
            bestGap = gap
            best = x
        }
    }
    return best
}

// Whether an edge that enters at the top runs through a title placed at `x`.
internal fun titleCrossed(c: CNode, width: Double, x: Double, crossings: Crossings): Boolean {
    val xs = (if (width > 0) crossings.get(Js.round(c.y - c.h / 2)) else null) ?: return false
    val left = c.x - c.w / 2
    for (i in 0 until xs.size) {
        val cx = xs[i]
        if (cx > left && cx < left + c.w && abs(cx - x) < width / 2 + 4) return true
    }
    return false
}
