// merfolk's entry to the Pele port: input validation, work budget and cancellation. Internal tier.
// merfolk's own code, not ported. Port changes line by line to PeleLayout.kt.
//
// Pele does not check its input: it hangs on NaN sizes and throws on an edge end out of range
// (layout bake-off, 2026-11-15). So every graph is validated before layout, and an invalid one
// gets a message instead of a layout call (native architecture doc, section 10). After validation
// every index the port reads is in range, so plain subscripts are safe.
//
// Work units (Control.swift) are charged at loop level, deterministically, so a budget cut falls at
// the same place in Kotlin and Swift. Where each charge goes is marked `work.charge` in
// PeleLayered.swift and PeleCompound.swift; in short, each pass over the layer graph (a crossing
// count, a sweep, a coordinate variant, a settle pass) costs its size, and the pairwise loops
// (transpose, tracks, crossing bands) cost the pairs they compare. A loop's steps are weighed by
// what they cost (``Weight``), so that a unit of Pele's takes about as long as the corpus's median
// unit; the passes that charge one unit an item (ranking, the layer graph, routing) already did.
//
// The crossing-reduction sweeps, swaps and tie-breaks are optional work (Control.swift): they stop at
// the end of their share of the budget with the best order so far (`reduceCrossings`).

/// Stops a layout: thrown by ``Work/charge(_:)`` once the ``Control`` says stop, caught by ``PeleLayout/layout(_:_:_:_:_:)``.
package struct Stopped: Error {}

/// What one step of each of Pele's loops costs, in 256ths of a work unit: about its time on the JVM
/// (1.3 ns a 256th, a unit being the corpus's median of about 330 ns), measured over the conformance
/// corpus and the render-limits probe's inputs (docs/design/2026-12-01-render-limits.md, "Pele's
/// units"). The passes not listed charge one whole unit an item, which takes about 330 ns too.
package enum Weight {
    /// A crossing count, per node and segment of the layer graph: about 9 ns.
    package static let count = 7

    /// An ordering sweep, per node and segment: about 9.5 ns.
    package static let sweep = 7

    /// A swap of neighbours tried (`transpose`), per unit of its pairs' degrees: about 2.7 ns.
    package static let transpose = 2

    /// Nodes out of their given order, per pair of places in a rank: under 1 ns.
    package static let outOfOrder = 1

    /// A coordinate pass, per node and segment: about 18 ns.
    package static let position = 14

    /// Settling ends along their sides, per end and side: about 63 ns.
    package static let settle = 49

    /// Snapping bends into line, per segment, node and near pair: about 18 ns.
    package static let snap = 14

    /// Finding the pieces of a gap that could meet, per piece and pair found: about 3.6 ns.
    package static let nearPairs = 3

    /// Giving the pieces of a gap their tracks, per step: about 12 ns.
    package static let lay = 9

    /// A pair of pieces checked for passing too near, per index of the pair (two a pair): about 2 ns.
    package static let pair = 2

    /// Two curves sampled and compared (`near`): about 0.8 µs.
    package static let near = 640

    /// Crossings between routes, per segment and pair compared: about 51 ns.
    package static let routeCrossings = 40
}

/// Charges a ``Control`` for the layout's work and stops the layout when it says so.
package final class Work {
    private let control: Control
    // 256ths of a unit charged by weighed steps and not yet whole: carried to the next charge.
    private var fine = 0

    package init(_ control: Control) {
        self.control = control
    }

    @inline(__always)
    package func charge(_ units: Int) throws(Stopped) {
        if !control.charge(units) { throw Stopped() }
    }

    /// Charges `steps` steps of a loop whose step costs `weight` 256ths of a unit (``Weight``).
    @inline(__always)
    package func charge(_ steps: Int, _ weight: Int) throws(Stopped) {
        fine += steps * weight
        let units = fine >> 8
        fine &= 255
        if !control.charge(units) { throw Stopped() }
    }

    /// Where optional work that starts now ends (`Control.shareEnd`).
    package func shareEnd() -> Int { control.shareEnd() }

    /// Charges `steps` steps of optional work, weighed as `charge(_:_:)` does, if the units charged stay
    /// within `end` (`shareEnd()`); returns false and charges nothing when they would not, which ends
    /// that optional work. Throws ``Stopped`` when the ``Control`` stops the render.
    package func optional(_ steps: Int, _ weight: Int, _ end: Int) throws(Stopped) -> Bool {
        let owed = fine + steps * weight
        if (owed >> 8) > end - control.workUsed {
            control.noteCut()
            return false
        }
        fine = owed & 255
        if !control.charge(owed >> 8) { throw Stopped() }
        return true
    }

    /// Whether optional work whose last steps are already done and charged has gone past `end`
    /// (`shareEnd()`), which ends it.
    package func past(_ end: Int) -> Bool {
        if control.workUsed <= end { return false }
        control.noteCut()
        return true
    }
}

/// A layout's size, or why there is none; `stopped` when the `Control` said stop (then `error` is "stopped").
package struct PeleOutcome {
    package let result: CompoundResult?
    package let error: String?
    package let stopped: Bool

    package init(_ result: CompoundResult?, _ error: String?, stopped: Bool = false) {
        self.result = result
        self.error = error
        self.stopped = stopped
    }
}

package enum PeleLayout {
    /// Deepest group nesting accepted (native architecture doc, section 10: subgraph nesting 64).
    package static let maxNesting = 64

    /// Most nodes plus edges accepted; above it the graph is too large to lay out.
    package static let maxItems = 100_000

    /// Most ranks an edge may span (Mermaid's link lengths, as LayoutValidation allows).
    package static let maxMinlen = 10

    /// Why `nodes`, `edges` and `opt` cannot be laid out, or nil if they can. Checks, in order:
    /// spacing; no `groups` and no `orderOnly` (the compound layout sets those itself, for each group
    /// it lays out, so a caller's are never valid); the graph's size; every size finite, at least 0 and at most 1e6 (a side span may
    /// also be +∞, Pele's "no limit"); every parent -1 or a node, with no cycle and at most
    /// ``maxNesting`` deep (deeper is ``LayoutValidation/tooDeep``, too large rather than a bug); every
    /// edge end a node; every edge length 1 to ``maxMinlen``.
    package static func validate(_ nodes: [CNode], _ edges: [CEdge], _ opt: LayeredOptions) -> String? {
        if !isSize(opt.nodeSep) || !isSize(opt.edgeSep) || !isSize(opt.rankSep) || !isSize(opt.portSep) || !isSize(opt.headRoom) {
            return sizeProblem("spacing", [opt.nodeSep, opt.edgeSep, opt.rankSep, opt.portSep, opt.headRoom])
        }
        if opt.groups != nil || opt.orderOnly { return "groups and orderOnly are set by the compound layout, not the caller" }
        let n = nodes.count
        if n + edges.count > maxItems { return LayoutValidation.tooLarge + "too many nodes and edges (\(n + edges.count))" }
        for i in 0..<n {
            let c = nodes[i]
            if !isSize(c.w) || !isSize(c.h) || !isSize(c.padX) || !isSize(c.padTop) || !isSize(c.padBottom) || !isSize(c.minW) {
                return sizeProblem("node \(i): sizes", [c.w, c.h, c.padX, c.padTop, c.padBottom, c.minW])
            }
            if !(c.span == Double.infinity || isSize(c.span)) { return "node \(i): span must be at least 0, and at most 1e6 or infinite" }
            if !c.seq.isFinite { return "node \(i): seq must be finite" }
            if c.parent < -1 || c.parent >= n { return "node \(i): parent out of range" }
        }
        for i in 0..<n {
            var p = nodes[i].parent
            var depth = 0
            while p >= 0 {
                depth += 1
                if depth > maxNesting {
                    // Deeper than the layout takes, or a cycle: a cycle comes round within n steps.
                    while p >= 0 && depth <= n {
                        depth += 1
                        p = nodes[p].parent
                    }
                    return p >= 0 ? "node \(i): groups in a cycle" : LayoutValidation.tooDeep
                }
                p = nodes[p].parent
            }
        }
        for i in 0..<edges.count {
            let e = edges[i]
            if e.src < 0 || e.src >= n || e.dst < 0 || e.dst >= n { return "edge \(i): end out of range" }
            if e.minlen < 1 || e.minlen > maxMinlen { return "edge \(i): minlen must be 1 to \(maxMinlen)" }
            if !isSize(e.labelW) || !isSize(e.labelH) { return sizeProblem("edge \(i): label sizes", [e.labelW, e.labelH]) }
        }
        return nil
    }

    /// Validates, then lays out `nodes` and `edges` with Pele's compound layout, writing each node's
    /// centre and size and each edge's route and label position. Charges `control` at loop level; when
    /// it says stop, or the input is invalid, returns no result and leaves the outputs undefined.
    package static func layout(_ nodes: [CNode], _ edges: [CEdge], _ rootDir: Dir, _ opt: LayeredOptions, _ control: Control) -> PeleOutcome {
        if let invalid = validate(nodes, edges, opt) {
            return PeleOutcome(nil, LayoutValidation.isTooLarge(invalid) ? invalid : "invalid layout input: \(invalid)")
        }
        do {
            return PeleOutcome(try compoundLayout(nodes, edges, rootDir, opt, Work(control)), nil)
        } catch {
            return PeleOutcome(nil, "stopped", stopped: true)
        }
    }

    private static func isSize(_ v: Double) -> Bool { v.isFinite && v >= 0.0 && v <= LayoutValidation.maxSize }

    /// Why `what` (`values`, one or more not a size) cannot be laid out: too large when every value is
    /// finite and at least 0, so some are past 1e6 (a diagram larger than the layout takes, `MF3006`);
    /// else invalid (NaN, infinite or negative: a bug).
    private static func sizeProblem(_ what: String, _ values: [Double]) -> String {
        for v in values where !v.isFinite || v < 0.0 {
            return "\(what) must be finite, at least 0 and at most 1e6"
        }
        return LayoutValidation.tooLarge + "\(what) must be at most 1e6"
    }
}
