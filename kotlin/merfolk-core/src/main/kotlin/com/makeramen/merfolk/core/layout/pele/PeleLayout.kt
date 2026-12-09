package com.makeramen.merfolk.core.layout.pele

import com.makeramen.merfolk.core.Control
import com.makeramen.merfolk.core.LayoutValidation

// merfolk's entry to the Pele port: input validation, work budget and cancellation. Internal.
// merfolk's own code, not ported. Port changes line by line to the Swift twin.
//
// Pele does not check its input: it hangs on NaN sizes and throws on an edge end out of range
// (layout bake-off, 2026-11-15). So every graph is validated before layout, and an invalid one
// gets a message instead of a layout call (native architecture doc, section 10).
//
// Work units (Control.kt) are charged at loop level, deterministically, so a budget cut falls at
// the same place in Kotlin and Swift. Where each charge goes is marked `work.charge` in
// PeleLayered.kt and PeleCompound.kt; in short, each pass over the layer graph (a crossing
// count, a sweep, a coordinate variant, a settle pass) costs its size, and the pairwise loops
// (transpose, tracks, crossing bands) cost the pairs they compare. A loop's steps are weighed by
// what they cost ([Weight]), so that a unit of Pele's takes about as long as the corpus's median
// unit; the passes that charge one unit an item (ranking, the layer graph, routing) already did.
//
// The crossing-reduction sweeps, swaps and tie-breaks are optional work (Control.kt): they stop at
// the end of their share of the budget with the best order so far (`reduceCrossings`).

/** Stops a layout: thrown by [Work.charge] once the [Control] says stop, caught by [PeleLayout.layout]. */
internal class Stopped : RuntimeException("layout stopped", null, false, false)

/**
 * What one step of each of Pele's loops costs, in 256ths of a work unit: about its time on the JVM
 * (1.3 ns a 256th, a unit being the corpus's median of about 330 ns), measured over the conformance
 * corpus and the render-limits probe's inputs (docs/design/2026-12-01-render-limits.md, "Pele's
 * units"). The passes not listed charge one whole unit an item, which takes about 330 ns too.
 */
internal object Weight {
    /** A crossing count, per node and segment of the layer graph: about 9 ns. */
    const val COUNT: Int = 7

    /** An ordering sweep, per node and segment: about 9.5 ns. */
    const val SWEEP: Int = 7

    /** A swap of neighbours tried (`transpose`), per unit of its pairs' degrees: about 2.7 ns. */
    const val TRANSPOSE: Int = 2

    /** Nodes out of their given order, per pair of places in a rank: under 1 ns. */
    const val OUT_OF_ORDER: Int = 1

    /** A coordinate pass, per node and segment: about 18 ns. */
    const val POSITION: Int = 14

    /** Settling ends along their sides, per end and side: about 63 ns. */
    const val SETTLE: Int = 49

    /** Snapping bends into line, per segment, node and near pair: about 18 ns. */
    const val SNAP: Int = 14

    /** Finding the pieces of a gap that could meet, per piece and pair found: about 3.6 ns. */
    const val NEAR_PAIRS: Int = 3

    /** Giving the pieces of a gap their tracks, per step: about 12 ns. */
    const val LAY: Int = 9

    /** A pair of pieces checked for passing too near, per index of the pair (two a pair): about 2 ns. */
    const val PAIR: Int = 2

    /** Two curves sampled and compared (`near`): about 0.8 µs. */
    const val NEAR: Int = 640

    /** Crossings between routes, per segment and pair compared: about 51 ns. */
    const val ROUTE_CROSSINGS: Int = 40
}

/** Charges a [Control] for the layout's work and stops the layout when it says so. */
internal class Work(private val control: Control) {
    // 256ths of a unit charged by weighed steps and not yet whole: carried to the next charge.
    private var fine = 0L

    fun charge(units: Long) {
        if (!control.charge(units)) throw Stopped()
    }

    /** Charges [steps] steps of a loop whose step costs [weight] 256ths of a unit ([Weight]). */
    fun charge(steps: Long, weight: Int) {
        fine += steps * weight
        val units = fine shr 8
        fine = fine and 255L
        if (!control.charge(units)) throw Stopped()
    }

    /** Where optional work that starts now ends ([Control.shareEnd]). */
    fun shareEnd(): Long = control.shareEnd()

    /**
     * Charges [steps] steps of optional work, weighed as [charge] does, if the units charged stay
     * within [end] ([shareEnd]); returns false and charges nothing when they would not, which ends
     * that optional work. Throws [Stopped] when the [Control] stops the render.
     */
    fun optional(steps: Long, weight: Int, end: Long): Boolean {
        val owed = fine + steps * weight
        if ((owed shr 8) > end - control.workUsed) {
            control.noteCut()
            return false
        }
        fine = owed and 255L
        if (!control.charge(owed shr 8)) throw Stopped()
        return true
    }

    /**
     * Whether optional work whose last steps are already done and charged has gone past [end]
     * ([shareEnd]), which ends it.
     */
    fun past(end: Long): Boolean {
        if (control.workUsed <= end) return false
        control.noteCut()
        return true
    }
}

/** A layout's size, or why there is none; [stopped] when the [Control] said stop (then [error] is "stopped"). */
internal class PeleOutcome(val result: CompoundResult?, val error: String?, val stopped: Boolean = false)

internal object PeleLayout {
    /** Deepest group nesting accepted (native architecture doc, section 10: subgraph nesting 64). */
    const val MAX_NESTING: Int = 64

    /** Most nodes plus edges accepted; above it the graph is too large to lay out. */
    const val MAX_ITEMS: Int = 100_000

    /** Most ranks an edge may span (Mermaid's link lengths, as LayoutValidation allows). */
    const val MAX_MINLEN: Int = 10

    /**
     * Why [nodes], [edges] and [opt] cannot be laid out, or null if they can. Checks, in order:
     * spacing; no `groups` and no `orderOnly` (the compound layout sets those itself, for each group
     * it lays out, so a caller's are never valid); the graph's size; every size finite, at least 0 and at most 1e6 (a side span may
     * also be +∞, Pele's "no limit"); every parent -1 or a node, with no cycle and at most
     * [MAX_NESTING] deep (deeper is [LayoutValidation.TOO_DEEP], too large rather than a bug); every
     * edge end a node; every edge length 1 to [MAX_MINLEN].
     */
    fun validate(nodes: List<CNode>, edges: List<CEdge>, opt: LayeredOptions): String? {
        if (!isSize(opt.nodeSep) || !isSize(opt.edgeSep) || !isSize(opt.rankSep) || !isSize(opt.portSep) || !isSize(opt.headRoom)) {
            return sizeProblem("spacing", doubleArrayOf(opt.nodeSep, opt.edgeSep, opt.rankSep, opt.portSep, opt.headRoom))
        }
        if (opt.groups != null || opt.orderOnly) return "groups and orderOnly are set by the compound layout, not the caller"
        val n = nodes.size
        if (n.toLong() + edges.size.toLong() > MAX_ITEMS) return LayoutValidation.TOO_LARGE + "too many nodes and edges (${n.toLong() + edges.size})"
        for (i in 0 until n) {
            val c = nodes[i]
            if (!isSize(c.w) || !isSize(c.h) || !isSize(c.padX) || !isSize(c.padTop) || !isSize(c.padBottom) || !isSize(c.minW)) {
                return sizeProblem("node $i: sizes", doubleArrayOf(c.w, c.h, c.padX, c.padTop, c.padBottom, c.minW))
            }
            if (!(c.span == Double.POSITIVE_INFINITY || isSize(c.span))) return "node $i: span must be at least 0, and at most 1e6 or infinite"
            if (!c.seq.isFinite()) return "node $i: seq must be finite"
            if (c.parent < -1 || c.parent >= n) return "node $i: parent out of range"
        }
        for (i in 0 until n) {
            var p = nodes[i].parent
            var depth = 0
            while (p >= 0) {
                depth++
                if (depth > MAX_NESTING) {
                    // Deeper than the layout takes, or a cycle: a cycle comes round within n steps.
                    while (p >= 0 && depth <= n) {
                        depth++
                        p = nodes[p].parent
                    }
                    return if (p >= 0) "node $i: groups in a cycle" else LayoutValidation.TOO_DEEP
                }
                p = nodes[p].parent
            }
        }
        for (i in edges.indices) {
            val e = edges[i]
            if (e.src < 0 || e.src >= n || e.dst < 0 || e.dst >= n) return "edge $i: end out of range"
            if (e.minlen < 1 || e.minlen > MAX_MINLEN) return "edge $i: minlen must be 1 to $MAX_MINLEN"
            if (!isSize(e.labelW) || !isSize(e.labelH)) return sizeProblem("edge $i: label sizes", doubleArrayOf(e.labelW, e.labelH))
        }
        return null
    }

    /**
     * Validates, then lays out [nodes] and [edges] with Pele's compound layout, writing each node's
     * centre and size and each edge's route and label position. Charges [control] at loop level; when
     * it says stop, or the input is invalid, returns no result and leaves the outputs undefined.
     */
    fun layout(nodes: List<CNode>, edges: List<CEdge>, rootDir: Dir, opt: LayeredOptions, control: Control): PeleOutcome {
        val invalid = validate(nodes, edges, opt)
        if (invalid != null) return PeleOutcome(null, if (LayoutValidation.isTooLarge(invalid)) invalid else "invalid layout input: $invalid")
        return try {
            PeleOutcome(compoundLayout(nodes, edges, rootDir, opt, Work(control)), null)
        } catch (e: Stopped) {
            PeleOutcome(null, "stopped", stopped = true)
        }
    }

    private fun isSize(v: Double): Boolean = v.isFinite() && v >= 0.0 && v <= LayoutValidation.MAX_SIZE

    /**
     * Why [what] ([values], one or more not a size) cannot be laid out: too large when every value is
     * finite and at least 0, so some are past 1e6 (a diagram larger than the layout takes, `MF3006`);
     * else invalid (NaN, infinite or negative: a bug).
     */
    private fun sizeProblem(what: String, values: DoubleArray): String {
        for (v in values) {
            if (!v.isFinite() || v < 0.0) return "$what must be finite, at least 0 and at most 1e6"
        }
        return LayoutValidation.TOO_LARGE + "$what must be at most 1e6"
    }
}
