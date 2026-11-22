import Testing
@testable import MerfolkCore

// The Pele port (swift/Sources/MerfolkCore/Layout/Pele): determinism, finite output, nesting,
// validation, work budgets, and the JavaScript number helpers. Bit-identity with Pele itself is
// checked by the differential runner (tools/layout-bakeoff/README.md), not here.
struct PeleLayoutTests {
    private struct Rng {
        var state: UInt64
        mutating func next() -> Double {
            state = state &* 6_364_136_223_846_793_005 &+ 1_442_695_040_888_963_407
            return Double(state >> 11) / Double(1 << 53)
        }
        mutating func int(_ n: Int) -> Int { Swift.min(n - 1, Int(next() * Double(n))) }
    }

    private static let opt = LayeredOptions(nodeSep: 50, edgeSep: 16, rankSep: 50, portSep: 20, headRoom: 7)

    /// A random graph of `leaves` leaves in up to `groups` groups (nested at random), with labelled
    /// edges and a direction per group, built as the bake-off runner builds its graphs.
    private static func graph(seed: UInt64, leaves: Int = 24, groups: Int = 5) -> ([CNode], [CEdge]) {
        var rng = Rng(state: seed)
        var nodes: [CNode] = []
        let dirs: [Dir?] = [nil, .TB, .BT, .LR, .RL]
        for g in 0..<groups {
            let c = cnode(0, 0, g == 0 ? -1 : rng.int(g + 1) - 1)
            c.isGroup = true
            c.padX = 20
            c.padTop = 20
            c.padBottom = 20
            c.span = Double.infinity
            c.dir = dirs[rng.int(dirs.count)]
            nodes.append(c)
        }
        for _ in 0..<leaves {
            let w = Double(60 + rng.int(100))
            let c = cnode(w, 40, rng.int(groups + 1) - 1)
            c.span = Swift.max(0, w - 24)
            nodes.append(c)
        }
        for (i, c) in nodes.enumerated() { c.seq = Double(i) }
        var edges: [CEdge] = []
        for _ in 0..<(leaves * 3 / 2) {
            let a = groups + rng.int(leaves)
            let b = groups + rng.int(leaves)
            if a == b { continue }
            let labelled = rng.next() < 0.3
            edges.append(CEdge(a, b, 1, labelled ? 50 : 0, labelled ? 20 : 0))
        }
        return (nodes, edges)
    }

    private static func layout(_ nodes: [CNode], _ edges: [CEdge], _ dir: Dir = .TB, control: Control = Control()) -> PeleOutcome {
        PeleLayout.layout(nodes, edges, dir, opt, control)
    }

    private static func geometry(_ nodes: [CNode], _ edges: [CEdge]) -> [Double] {
        var v: [Double] = []
        for c in nodes { v += [c.x, c.y, c.w, c.h] }
        for e in edges { v += e.route + [e.labelX, e.labelY] }
        return v
    }

    @Test func emptyAndSingleNode() {
        #expect(Self.layout([], []).result != nil)
        let one = [cnode(80, 40, -1)]
        let out = Self.layout(one, [])
        #expect(out.result?.width == 80)
        #expect(out.result?.height == 40)
        #expect(one[0].x == 40 && one[0].y == 20)
    }

    @Test func deterministic() {
        for seed in UInt64(1)...20 {
            for dir in [Dir.TB, .LR] {
                let (n1, e1) = Self.graph(seed: seed)
                let (n2, e2) = Self.graph(seed: seed)
                #expect(Self.layout(n1, e1, dir).error == nil)
                #expect(Self.layout(n2, e2, dir).error == nil)
                let a = Self.geometry(n1, e1)
                let b = Self.geometry(n2, e2)
                #expect(a.count == b.count)
                #expect(zip(a, b).allSatisfy { Js.same($0, $1) }, "seed \(seed) \(dir)")
            }
        }
    }

    @Test func finiteAndNested() {
        for seed in UInt64(100)...160 {
            let (nodes, edges) = Self.graph(seed: seed, leaves: 30, groups: 6)
            let out = Self.layout(nodes, edges, [Dir.TB, .BT, .LR, .RL][Int(seed % 4)])
            guard let size = out.result else {
                Issue.record("seed \(seed): \(out.error ?? "no result")")
                continue
            }
            #expect(size.width.isFinite && size.height.isFinite)
            #expect(Self.geometry(nodes, edges).allSatisfy { $0.isFinite }, "seed \(seed)")
            for (i, c) in nodes.enumerated() {
                // Inside the drawing, and inside the parent's box (1 px tolerance).
                #expect(c.x - c.w / 2 >= -1 && c.x + c.w / 2 <= size.width + 1, "seed \(seed) node \(i)")
                #expect(c.y - c.h / 2 >= -1 && c.y + c.h / 2 <= size.height + 1, "seed \(seed) node \(i)")
                if c.parent >= 0 {
                    let p = nodes[c.parent]
                    #expect(c.x - c.w / 2 >= p.x - p.w / 2 - 1 && c.x + c.w / 2 <= p.x + p.w / 2 + 1, "seed \(seed) node \(i)")
                    #expect(c.y - c.h / 2 >= p.y - p.h / 2 - 1 && c.y + c.h / 2 <= p.y + p.h / 2 + 1, "seed \(seed) node \(i)")
                }
            }
            // Siblings do not overlap.
            for i in 0..<nodes.count {
                for j in (i + 1)..<Swift.max(i + 1, nodes.count) where nodes[i].parent == nodes[j].parent {
                    let a = nodes[i]
                    let b = nodes[j]
                    let apart = abs(a.x - b.x) >= (a.w + b.w) / 2 - 1 || abs(a.y - b.y) >= (a.h + b.h) / 2 - 1
                    #expect(apart, "seed \(seed): nodes \(i) and \(j) overlap")
                }
            }
            // Every edge has a route of at least two points.
            for e in edges { #expect(e.route.count >= 6 && e.route.count % 3 == 0) }
        }
    }

    @Test func strayEdgeInFlatLayout() {
        // Group G {a, b} and node c, with c -> a, c -> b and G -> a: the edge from G to its own member
        // has no route yet when the flat layout counts crossings. Pele gives 250 x 190.
        let nodes = [cnode(0, 0, -1), cnode(80, 40, 0), cnode(80, 40, 0), cnode(80, 40, -1)]
        nodes[0].isGroup = true
        nodes[0].padX = 20
        nodes[0].padTop = 20
        nodes[0].padBottom = 20
        nodes[0].span = Double.infinity
        for i in 1..<4 { nodes[i].span = 56 }
        for (i, c) in nodes.enumerated() { c.seq = Double(i) }
        let out = Self.layout(nodes, [CEdge(3, 1), CEdge(3, 2), CEdge(0, 1)])
        #expect(out.error == nil)
        #expect(out.result?.width == 250 && out.result?.height == 190)
    }

    @Test func validation() {
        func invalid(_ nodes: [CNode], _ edges: [CEdge], _ opt: LayeredOptions = PeleLayoutTests.opt) -> Bool {
            PeleLayout.layout(nodes, edges, .TB, opt, Control()).error?.hasPrefix("invalid layout input") == true
        }
        let ok = { [cnode(80, 40, -1), cnode(80, 40, -1)] }
        #expect(!invalid(ok(), [CEdge(0, 1)]))
        // Pele hangs on NaN sizes and throws on an end out of range; both are rejected first.
        let nan = ok()
        nan[0].w = Double.nan
        #expect(invalid(nan, [CEdge(0, 1)]))
        let inf = ok()
        inf[1].h = Double.infinity
        #expect(invalid(inf, []))
        let negative = ok()
        negative[0].padX = -1
        #expect(invalid(negative, []))
        let span = ok()
        span[0].span = Double.nan
        #expect(invalid(span, []))
        let infiniteSpan = ok()
        infiniteSpan[0].span = Double.infinity
        #expect(!invalid(infiniteSpan, [CEdge(0, 1)]))
        #expect(invalid(ok(), [CEdge(0, 2)]))
        #expect(invalid(ok(), [CEdge(-1, 1)]))
        #expect(invalid(ok(), [CEdge(0, 1, 0)]))
        #expect(invalid(ok(), [CEdge(0, 1, 1, Double.nan, 0)]))
        let cycle = ok()
        cycle[0].isGroup = true
        cycle[1].isGroup = true
        cycle[0].parent = 1
        cycle[1].parent = 0
        #expect(invalid(cycle, []))
        let parent = ok()
        parent[0].parent = 5
        #expect(invalid(parent, []))
        #expect(invalid(ok(), [], LayeredOptions(nodeSep: Double.nan, edgeSep: 16, rankSep: 50, portSep: 20)))
    }

    @Test func workBudgetAndCancel() {
        let (nodes, edges) = Self.graph(seed: 7)
        let full = Control()
        #expect(Self.layout(nodes, edges, control: full).result != nil)
        #expect(full.workUsed > 0)
        // The same graph uses the same units every time.
        let again = Control()
        let (n2, e2) = Self.graph(seed: 7)
        _ = Self.layout(n2, e2, control: again)
        #expect(again.workUsed == full.workUsed)
        // A budget one unit short stops the layout.
        let short = Control(workBudget: full.workUsed - 1)
        let (n3, e3) = Self.graph(seed: 7)
        let cut = Self.layout(n3, e3, control: short)
        #expect(cut.result == nil && cut.error == "stopped")
        #expect(short.stopReason == .workBudget)
        let cancelled = Control()
        cancelled.cancel()
        let (n4, e4) = Self.graph(seed: 7)
        #expect(Self.layout(n4, e4, control: cancelled).error == "stopped")
        #expect(cancelled.stopReason == .cancelled)
    }

    @Test func javaScriptNumbers() {
        #expect(Js.round(2.5) == 3 && Js.round(-2.5) == -2 && Js.round(0.49999999999999994) == 0)
        #expect(Js.round(-0.5).sign == .minus && Js.round(-0.2) == 0 && Js.round(-0.2).sign == .minus)
        #expect(Js.round(4503599627370495.5) == 4503599627370496)
        #expect(Js.hypotOf(3, 4) == 5 && Js.hypotOf(0, -0.0) == 0 && Js.hypotOf(Double.nan, Double.infinity) == Double.infinity)
        #expect(Js.min(0, -0.0).sign == .minus && Js.max(-0.0, 0).sign == .plus)
        #expect(Js.min(1, Double.nan).isNaN && Js.max(Double.nan, 1).isNaN)
        #expect(Js.or(0, 5) == 5 && Js.or(Double.nan, 5) == 5 && Js.or(-0.0, 5) == 5 && Js.or(2, 5) == 2)
        #expect(Js.sign(-3) == -1 && Js.sign(-0.0).sign == .minus && Js.sign(Double.nan).isNaN)
        #expect(Js.same(Double.nan, Double.nan) && !Js.same(0, -0.0))
        var list = [5, 3, 9, 1, 3, 7, 2, 8, 6, 4, 0, 3, 11, 10, 12, 3]
        let tags = list.enumerated().map { ($0.element, $0.offset) }
        var idx = Array(0..<list.count)
        StableSort.sort(&idx) { a, b in tags[a].0 - tags[b].0 }
        // Stable: equal keys keep their order.
        #expect(idx.map { tags[$0].0 } == [0, 1, 2, 3, 3, 3, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12])
        #expect(idx.filter { tags[$0].0 == 3 } == [1, 4, 11, 15])
        StableSort.sort(&list) { a, b in a - b }
        #expect(list == list.sorted())
    }
}
