import Testing
@testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../layout/pele/PeleLayoutTest.kt.
// The Pele port: determinism, finite output, nesting, validation, work budget and cancellation, and
// the JavaScript helpers. Exactness against Pele itself is the differential test
// (tools/layout-bakeoff/README.md). The random graphs come from a small generator of our own (Kotlin's
// Random has no Swift twin), so they are not the Kotlin test's graphs; the checks are the same.
struct PeleLayoutTests {
    /// A small deterministic generator.
    private struct Random {
        var state: UInt64
        init(_ seed: Int) { state = UInt64(seed) &* 0x9E37_79B9_7F4A_7C15 &+ 1 }
        mutating func nextInt(_ n: Int) -> Int {
            state = state &* 6_364_136_223_846_793_005 &+ 1_442_695_040_888_963_407
            return Int((state >> 33) % UInt64(n))
        }
        mutating func nextBoolean() -> Bool { nextInt(2) == 1 }
    }

    private let opt = LayeredOptions(nodeSep: 50.0, edgeSep: 16.0, rankSep: 50.0, portSep: 20.0, headRoom: 7.0)

    /// A random compound graph, like Pele's own fuzz test: up to 5 groups, 3 to 33 leaves, labels on 30%.
    private struct Graph {
        let nodes: [CNode]
        let edges: [CEdge]
        let dir: Dir
    }

    private func randomGraph(_ seed: Int) -> Graph {
        var random = Random(seed)
        let groups = random.nextInt(6)
        let leaves = 3 + random.nextInt(31)
        var nodes: [CNode] = []
        let dirs: [Dir] = [.TB, .BT, .LR, .RL]
        for g in 0..<groups {
            let c = cnode(0.0, 0.0, g > 0 && random.nextBoolean() ? random.nextInt(g) : -1)
            c.isGroup = true
            c.padX = 20.0
            c.padTop = 30.0
            c.padBottom = 20.0
            c.span = Double.infinity
            if random.nextInt(3) == 0 { c.dir = dirs[random.nextInt(4)] }
            nodes.append(c)
        }
        for _ in 0..<leaves {
            let w = 40.0 + Double(random.nextInt(120))
            let h = 30.0 + Double(random.nextInt(40))
            let c = cnode(w, h, groups > 0 && random.nextBoolean() ? random.nextInt(groups) : -1)
            c.span = c.w - 24
            nodes.append(c)
        }
        for i in 0..<nodes.count { nodes[i].seq = Double(i) }
        var edges: [CEdge] = []
        let m = random.nextInt(2 * leaves + 1)
        for _ in 0..<m {
            let a = groups + random.nextInt(leaves)
            let b = groups + random.nextInt(leaves)
            let labelled = random.nextInt(10) < 3
            edges.append(CEdge(a, b, 1 + random.nextInt(2), labelled ? 40.0 : 0.0, labelled ? 20.0 : 0.0))
        }
        return Graph(nodes: nodes, edges: edges, dir: dirs[random.nextInt(4)])
    }

    private func lay(_ g: Graph, _ options: LayeredOptions? = nil, control: Control = Control()) -> PeleOutcome {
        PeleLayout.layout(g.nodes, g.edges, g.dir, options ?? opt, control)
    }

    private func geometry(_ g: Graph) -> [Double] {
        var v: [Double] = []
        for c in g.nodes { v += [c.x, c.y, c.w, c.h] }
        for e in g.edges { v += e.route + [e.labelX, e.labelY] }
        return v
    }

    @Test func theSameGraphGivesTheSameBitsEveryTime() {
        for seed in 0..<40 {
            let a = randomGraph(seed)
            let b = randomGraph(seed)
            #expect(lay(a).result != nil)
            #expect(lay(b).result != nil)
            let ga = geometry(a)
            let gb = geometry(b)
            #expect(ga.count == gb.count)
            for i in 0..<Swift.min(ga.count, gb.count) where ga[i].bitPattern != gb[i].bitPattern {
                Issue.record("seed \(seed), value \(i)")
            }
        }
    }

    @Test func randomCompoundGraphsKeepPelesInvariants() throws {
        let styles = [
            opt, LayeredOptions(nodeSep: 50.0, edgeSep: 16.0, rankSep: 50.0, portSep: 20.0, tracks: true),
            LayeredOptions(nodeSep: 50.0, edgeSep: 16.0, rankSep: 50.0, portSep: 20.0, straight: true),
        ]
        for seed in 0..<300 {
            for style in styles {
                let g = randomGraph(1000 + seed)
                let result = try #require(lay(g, style).result, "seed \(seed): no layout")
                let at = "seed \(seed), tracks \(style.tracks), straight \(style.straight)"
                #expect(result.width.isFinite && result.height.isFinite, "\(at)")
                for (i, c) in g.nodes.enumerated() {
                    #expect(c.x.isFinite && c.y.isFinite && c.w.isFinite && c.h.isFinite, "\(at): node \(i)")
                    // Inside the bounds, and inside its parent.
                    #expect(c.x - c.w / 2 >= -0.01 && c.x + c.w / 2 <= result.width + 0.01, "\(at): node \(i) out of bounds")
                    #expect(c.y - c.h / 2 >= -0.01 && c.y + c.h / 2 <= result.height + 0.01, "\(at): node \(i) out of bounds")
                    let p = c.parent
                    if p >= 0 {
                        let q = g.nodes[p]
                        #expect(
                            c.x - c.w / 2 >= q.x - q.w / 2 - 0.01 && c.x + c.w / 2 <= q.x + q.w / 2 + 0.01, "\(at): node \(i) outside \(p)")
                        #expect(
                            c.y - c.h / 2 >= q.y - q.h / 2 - 0.01 && c.y + c.h / 2 <= q.y + q.h / 2 + 0.01, "\(at): node \(i) outside \(p)")
                    }
                }
                // No two siblings overlap.
                for i in 0..<g.nodes.count {
                    for j in stride(from: i + 1, to: g.nodes.count, by: 1) {
                        let a = g.nodes[i]
                        let b = g.nodes[j]
                        if a.parent != b.parent { continue }
                        let apart = abs(a.x - b.x) >= (a.w + b.w) / 2 - 0.01 || abs(a.y - b.y) >= (a.h + b.h) / 2 - 0.01
                        #expect(apart, "\(at): siblings \(i) and \(j) overlap")
                    }
                }
                for (k, e) in g.edges.enumerated() {
                    #expect(e.route.allSatisfy { $0.isFinite }, "\(at): edge \(k)")
                    if e.src == e.dst { continue }
                    #expect(e.route.count >= 6, "\(at): edge \(k) has fewer than two points")
                    if e.route.count < 6 { continue }
                    // Ends on the borders of their nodes.
                    #expect(onBorder(e.route[0], e.route[1], g.nodes[e.src]), "\(at): edge \(k) does not start on its node")
                    let last = e.route.count - 3
                    #expect(onBorder(e.route[last], e.route[last + 1], g.nodes[e.dst]), "\(at): edge \(k) does not end on its node")
                }
            }
        }
    }

    private func onBorder(_ x: Double, _ y: Double, _ c: CNode) -> Bool {
        let dx = abs(x - c.x)
        let dy = abs(y - c.y)
        let tol = 0.5
        return (abs(dx - c.w / 2) <= tol && dy <= c.h / 2 + tol) || (abs(dy - c.h / 2) <= tol && dx <= c.w / 2 + tol)
    }

    @Test func groupsThatContainEachOtherAreLiftedOut() throws {
        let a = cnode(0.0, 0.0, 1)
        a.isGroup = true
        let b = cnode(0.0, 0.0, 0)
        b.isGroup = true
        let x = cnode(60.0, 40.0, 0)
        let y = cnode(60.0, 40.0, 1)
        let nodes = [a, b, x, y]
        // Validation rejects the cycle, as a bug (not too large); compoundLayout itself survives it, as upstream does.
        #expect(PeleLayout.validate(nodes, [CEdge(2, 3)], opt) == "node 0: groups in a cycle")
        let result = try compoundLayout(nodes, [CEdge(2, 3)], .TB, opt, Work(Control()))
        #expect(result.width.isFinite && result.height.isFinite)
        for c in nodes { #expect(c.x.isFinite && c.y.isFinite) }
    }

    @Test func aLongGraphPastTheDummyCapStillFinishes() throws {
        // A chain of 400 nodes with an edge from the first to every one: about 80,000 bend points,
        // far past MAX_DUMMIES, so the longest edges are drawn as single curves.
        var nodes: [CNode] = []
        for i in 0..<400 {
            let c = cnode(80.0, 40.0)
            c.seq = Double(i)
            nodes.append(c)
        }
        var edges: [CEdge] = []
        for i in 1..<400 { edges.append(CEdge(i - 1, i)) }
        for i in 2..<400 { edges.append(CEdge(0, i)) }
        let outcome = PeleLayout.layout(nodes, edges, .TB, opt, Control())
        let result = try #require(outcome.result, "no layout: \(outcome.error ?? "")")
        #expect(result.width.isFinite && result.height.isFinite)
        for e in edges { #expect(e.route.allSatisfy { $0.isFinite }) }
    }

    @Test func aStrayEdgeInAFlatLayoutIsLaidOutAsPeleDoes() throws {
        // Group G {a, b} and node c, with c -> a, c -> b and G -> a: the edge from G to its own member
        // has no route yet when the flat layout counts crossings. Pele gives 250 x 190.
        let nodes = [cnode(0.0, 0.0), cnode(80.0, 40.0, 0), cnode(80.0, 40.0, 0), cnode(80.0, 40.0)]
        nodes[0].isGroup = true
        nodes[0].padX = 20.0
        nodes[0].padTop = 20.0
        nodes[0].padBottom = 20.0
        nodes[0].span = Double.infinity
        for i in 1..<4 { nodes[i].span = 56.0 }
        for i in 0..<nodes.count { nodes[i].seq = Double(i) }
        let outcome = PeleLayout.layout(nodes, [CEdge(3, 1), CEdge(3, 2), CEdge(0, 1)], .TB, opt, Control())
        let result = try #require(outcome.result, "no layout: \(outcome.error ?? "")")
        #expect(result.width == 250.0)
        #expect(result.height == 190.0)
    }

    // Validation: every bad input gets a message and no layout, never a hang or a crash.

    private func simple() -> ([CNode], [CEdge]) {
        let nodes = [cnode(60.0, 40.0), cnode(60.0, 40.0), cnode(60.0, 40.0)]
        nodes[1].seq = 1.0
        nodes[2].seq = 2.0
        return (nodes, [CEdge(0, 1), CEdge(1, 2)])
    }

    private func rejected(_ nodes: [CNode], _ edges: [CEdge], _ options: LayeredOptions? = nil) -> String {
        let outcome = PeleLayout.layout(nodes, edges, .TB, options ?? opt, Control())
        #expect(outcome.result == nil)
        return outcome.error ?? "no error"
    }

    @Test func validInputIsAccepted() {
        let (nodes, edges) = simple()
        #expect(PeleLayout.validate(nodes, edges, opt) == nil)
        #expect(PeleLayout.layout(nodes, edges, .TB, opt, Control()).result != nil)
    }

    @Test func nonFiniteOrNegativeSizesAreRejected() {
        for bad in [Double.nan, Double.infinity, -1.0, 2e6] {
            let (nodes, edges) = simple()
            nodes[1].w = bad
            #expect(rejected(nodes, edges).contains("node 1: sizes"), "width \(bad)")
            let (nodes2, edges2) = simple()
            nodes2[2].padTop = bad
            #expect(rejected(nodes2, edges2).contains("node 2: sizes"), "padTop \(bad)")
        }
        // Pele hangs on many NaN sizes (layout bake-off): they never reach it.
        var nodes: [CNode] = []
        for i in 0..<40 { nodes.append(cnode(i % 3 == 0 ? Double.nan : 60.0, 40.0)) }
        var edges: [CEdge] = []
        for i in 1..<40 { edges.append(CEdge(i - 1, i)) }
        #expect(rejected(nodes, edges).contains("sizes"))
    }

    @Test func anInfiniteSpanIsAcceptedButNaNIsNot() {
        let (nodes, edges) = simple()
        nodes[0].span = Double.infinity
        #expect(PeleLayout.validate(nodes, edges, opt) == nil)
        nodes[0].span = Double.nan
        #expect(rejected(nodes, edges).contains("span"))
    }

    @Test func edgeEndsOutOfRangeAreRejected() {
        for end in [-1, 3, 1000] {
            let (nodes, _) = simple()
            #expect(rejected(nodes, [CEdge(0, end)]).contains("edge 0: end out of range"), "end \(end)")
            #expect(rejected(nodes, [CEdge(end, 0)]).contains("edge 0: end out of range"), "end \(end)")
        }
    }

    @Test func badParentsAndNestingAreRejected() {
        let (nodes, edges) = simple()
        nodes[1].parent = 7
        #expect(rejected(nodes, edges).contains("parent out of range"))
        // A chain of 65 groups is one too deep: too large to lay out, which only raised limits allow.
        var deep: [CNode] = []
        for i in 0..<66 {
            let c = cnode(0.0, 0.0, i - 1)
            c.isGroup = i < 65
            deep.append(c)
        }
        #expect(rejected(deep, []) == LayoutValidation.tooDeep)
        #expect(LayoutValidation.isTooLarge(LayoutValidation.tooDeep))
        var ok: [CNode] = []
        for i in 0..<65 {
            let c = cnode(10.0, 10.0, i - 1)
            c.isGroup = i < 64
            ok.append(c)
        }
        #expect(PeleLayout.validate(ok, [], opt) == nil)
    }

    @Test func badLengthsSpacingAndLabelsAreRejected() {
        let (nodes, _) = simple()
        #expect(rejected(nodes, [CEdge(0, 1, 0)]).contains("minlen"))
        #expect(rejected(nodes, [CEdge(0, 1, 11)]).contains("minlen"))
        #expect(rejected(nodes, [CEdge(0, 1, 1, Double.nan)]).contains("label sizes"))
        let nanSpacing = LayeredOptions(nodeSep: Double.nan, edgeSep: 16.0, rankSep: 50.0, portSep: 20.0)
        #expect(rejected(nodes, [CEdge(0, 1)], nanSpacing).contains("spacing"))
        let negativeHeadRoom = LayeredOptions(nodeSep: 50.0, edgeSep: 16.0, rankSep: 50.0, portSep: 20.0, headRoom: -1.0)
        #expect(rejected(nodes, [CEdge(0, 1)], negativeHeadRoom).contains("spacing"))
    }

    @Test func sizesPastTheCapAreTooLargeAndOthersInvalid() {
        // Finite sizes past 1e6 are a diagram too large to lay out (MF3006); NaN, infinite or
        // negative ones are a bug (MF9001).
        let (nodes, _) = simple()
        let wide = rejected(nodes, [CEdge(0, 1, 1, 2e6)])
        #expect(LayoutValidation.isTooLarge(wide), "\(wide)")
        let spaced = rejected(nodes, [CEdge(0, 1)], LayeredOptions(nodeSep: 50.0, edgeSep: 16.0, rankSep: 2e6, portSep: 20.0))
        #expect(LayoutValidation.isTooLarge(spaced), "\(spaced)")
        let (big, edges) = simple()
        big[0].w = 1e6 + 1.0
        #expect(LayoutValidation.isTooLarge(rejected(big, edges)))
        big[0].h = -1.0
        #expect(!LayoutValidation.isTooLarge(rejected(big, edges)))
        #expect(!LayoutValidation.isTooLarge(rejected(nodes, [CEdge(0, 1, 1, Double.infinity)])))
    }

    @Test func aCallersGroupsAndOrderOnlyAreRejected() {
        // Only the compound layout sets these, per group. A caller's could index out of range
        // (`of` 5 in a graph of 3), loop for ever (groups that are each other's parent) or return
        // an empty layout (orderOnly), so the entry rejects them.
        let bad = [
            opt.withGroups(LayeredGroups([5, 5, 5], [0]), false),
            opt.withGroups(LayeredGroups([0, 0, 1], [1, 0]), false),
            LayeredOptions(nodeSep: 50.0, edgeSep: 16.0, rankSep: 50.0, portSep: 20.0, orderOnly: true),
        ]
        for options in bad {
            let (nodes, edges) = simple()
            #expect(rejected(nodes, edges, options).contains("groups and orderOnly"))
        }
    }

    @Test func tooManyItemsAreRejected() {
        var nodes: [CNode] = []
        for _ in 0..<(PeleLayout.maxItems + 1) { nodes.append(cnode(1.0, 1.0)) }
        #expect(rejected(nodes, []).contains("too many"))
    }

    // Work budget and cancellation.

    @Test func workIsChargedTheSameEveryTime() {
        var used = [0, 0]
        for k in 0..<2 {
            let g = randomGraph(7)
            let control = Control()
            #expect(lay(g, control: control).result != nil)
            used[k] = control.workUsed
        }
        #expect(used[0] > 0)
        #expect(used[0] == used[1])
    }

    /// A fixed compound graph, built the same way in the Kotlin test: two groups (one LR inside one TB), eight leaves.
    private func fixedGraph() -> Graph {
        var nodes: [CNode] = []
        for g in 0..<2 {
            let c = cnode(0.0, 0.0, g - 1)
            c.isGroup = true
            c.padX = 20.0
            c.padTop = 30.0
            c.padBottom = 20.0
            c.span = Double.infinity
            if g == 1 { c.dir = .LR }
            nodes.append(c)
        }
        for i in 2..<10 {
            let c = cnode(40.0 + Double((i * 37) % 120), 30.0 + Double((i * 11) % 40), i % 3 == 0 ? 1 : i % 3 == 1 ? 0 : -1)
            c.span = c.w - 24
            nodes.append(c)
        }
        for i in 0..<nodes.count { nodes[i].seq = Double(i) }
        var edges: [CEdge] = []
        for i in 2..<9 { edges.append(CEdge(i, i + 1, i == 4 ? 2 : 1, i % 2 == 0 ? 40.0 : 0.0, i % 2 == 0 ? 20.0 : 0.0)) }
        edges.append(CEdge(2, 9))
        edges.append(CEdge(3, 7))
        edges.append(CEdge(9, 2))
        return Graph(nodes: nodes, edges: edges, dir: .TB)
    }

    /// The same constant is in the Kotlin test.
    private static let fixedGraphWork = 610

    @Test func workUnitsMatchTheKotlinPort() {
        // A budget stops both ports at the same place only while they charge the same units.
        // Change both, and this number, together.
        let control = Control()
        #expect(lay(fixedGraph(), control: control).result != nil)
        #expect(control.workUsed == Self.fixedGraphWork)
    }

    @Test func aBudgetStopsTheLayoutAtTheSamePlace() {
        let full = Control()
        #expect(lay(randomGraph(11), control: full).result != nil)
        for budget in [0, 10, full.workUsed / 2, full.workUsed - 1] {
            let control = Control(workBudget: budget)
            let outcome = lay(randomGraph(11), control: control)
            #expect(outcome.result == nil, "budget \(budget)")
            #expect(outcome.error == "stopped")
            #expect(control.stopReason == .workBudget)
        }
        let exact = Control(workBudget: full.workUsed)
        #expect(lay(randomGraph(11), control: exact).result != nil)
    }

    /// A counter a `@Sendable` cancellation check can bump.
    private final class Counter: @unchecked Sendable {
        var value = 0
    }

    @Test func cancellingStopsTheLayout() {
        let cancelled = Control()
        cancelled.cancel()
        let outcome = lay(randomGraph(3), control: cancelled)
        #expect(outcome.result == nil)
        #expect(cancelled.stopReason == .cancelled)
        // A host check that says stop part of the way through.
        let checks = Counter()
        let partway = Control(isCancelled: {
            checks.value += 1
            return checks.value > 5
        })
        #expect(lay(randomGraph(3), control: partway).result == nil)
        #expect(partway.stopReason == .cancelled)
    }

    // The JavaScript helpers.

    @Test func roundIsJavaScriptsRound() {
        let cases: [(Double, Double)] = [
            (0.5, 1.0), (-0.5, -0.0), (1.5, 2.0), (-1.5, -1.0), (2.5, 3.0), (-2.5, -2.0), (0.49999999999999994, 0.0), (-0.3, -0.0),
            (4503599627370495.5, 4503599627370496.0),
        ]
        for (x, want) in cases { #expect(want.bitPattern == Js.round(x).bitPattern, "round(\(x))") }
        #expect(Js.round(Double.nan).isNaN)
    }

    @Test func hypotMatchesV8() {
        // Values V8's Math.hypot gives (node 24).
        #expect(Js.hypotOf(3.0, 4.0) == 5.0)
        #expect(Js.hypotOf(0.0, -0.0) == 0.0)
        #expect(Js.hypotOf(Double.nan, -Double.infinity) == Double.infinity)
        #expect(Js.hypotOf(Double.nan, 1.0).isNaN)
        #expect(Js.hypotOf(1.0, 1.0) == 1.4142135623730951)
        #expect(Js.hypotOf(1e300, 1e300) == 1e300 * 1.4142135623730951)
    }

    @Test func stableSortKeepsTiesInOrder() {
        var random = Random(5)
        for size in [0, 1, 7, 8, 9, 31, 100, 1000] {
            var keys: [Int] = []
            for _ in 0..<size { keys.append(random.nextInt(10)) }
            var list = Array(0..<size)
            StableSort.sort(&list, 0, size) { a, b in keys[a] - keys[b] }
            let want = Array(0..<size).map { (keys[$0], $0) }.sorted { $0 < $1 }.map { $0.1 }
            #expect(list == want, "size \(size)")
        }
    }

    @Test func routePathDrawsAnSBetweenPointsOutOfLine() {
        let path = routePath([0.0, 0.0, 0.0, 40.0, 100.0, 0.0], nil, 0.0, 0.0)
        #expect(path.ops == [PathOp.MOVE, PathOp.CUBIC])
        #expect(path.args == [0.0, 0.0, 0.0, 50.0, 40.0, 50.0, 40.0, 100.0])
        let straight = routePath([0.0, 0.0, 0.0, 0.0, 100.0, 0.0], nil, 7.0, 7.0)
        #expect(straight.ops == [PathOp.MOVE, PathOp.LINE])
        #expect(straight.args == [0.0, 7.0, 0.0, 93.0])
        #expect(written(1.005) == 1.0)
        #expect(written(-0.004).bitPattern == 0.0.bitPattern)
    }

    @Test func aSelfLoopLeavesAcrossTheFlowAndComesBack() {
        let c = cnode(80.0, 40.0)
        c.x = 100.0
        c.y = 50.0
        let e = CEdge(0, 0, 1, 30.0, 14.0)
        let path = loopPath(c, 80.0, 40.0, 0, false, 26.0, 7.0, e)
        let len = Js.hypotOf(26.0, 8.0)
        #expect(path.ops == [PathOp.MOVE, PathOp.CUBIC])
        #expect(path.args == [140.0, 42.0, 166.0, 34.0, 166.0, 66.0, 140.0 + 26.0 / len * 7.0, 58.0 + 8.0 / len * 7.0])
        #expect(path.ex == 140.0)
        #expect(path.ey == 58.0)
        #expect(path.edx == -26.0 / len)
        #expect(path.edy == -8.0 / len)
        // The label sits beyond the loop.
        #expect(e.labelX == 140.0 + 26.0 + 4.0 + 15.0)
        #expect(e.labelY == 50.0)
        // Across the flow, the loop hangs below the node; a second loop reaches further.
        let below = loopPath(c, 80.0, 40.0, 1, true, 26.0, 0.0, e)
        #expect(below.args == [86.0, 70.0, 72.0, 104.0, 128.0, 104.0, 114.0, 70.0])
        #expect(e.labelX == 100.0)
        #expect(e.labelY == 70.0 + 34.0 + 4.0 + 7.0)
    }

    @Test func aClusterTitleMovesOutOfTheWayOfEdgesThroughTheTop() {
        let c = cnode(200.0, 100.0)
        c.x = 100.0
        c.y = 100.0
        let none = Crossings()
        #expect(clusterTitleX(c, 40.0, none, 20.0) == 34.0)
        #expect(clusterTitleX(c, 0.0, none, 20.0) == 100.0)
        let one = Crossings()
        markCrossings(one, [34.0, 20.0, 0.0, 34.0, 50.2, 0.0])
        #expect(clusterTitleX(c, 40.0, one, 20.0) == 100.0)
        #expect(!titleCrossed(c, 40.0, 100.0, one))
        #expect(titleCrossed(c, 40.0, 34.0, one))
        let all = Crossings()
        markCrossings(all, [34.0, 50.0, 0.0, 100.0, 49.6, 0.0, 166.0, 50.0, 0.0])
        #expect(clusterTitleX(c, 40.0, all, 20.0) == 34.0)
        #expect(titleCrossed(c, 40.0, 34.0, all))
    }

    @Test func routeEndsAreOnTheSideTheyTouch() {
        let c = cnode(100.0, 40.0)
        c.x = 50.0
        c.y = 20.0
        #expect(endSide([60.0, 0.2, 0.0], 0, c) == 0)
        #expect(endSide([0.0, 0.0, 0.0, 60.0, 40.0, 0.0], 3, c) == 2)
        #expect(endSide([100.4, 20.0, 1.0], 0, c) == 1)
        #expect(endSide([0.0, 10.0, 1.0], 0, c) == 3)
        #expect(endSide([50.0, 20.0, 0.0], 0, c) == -1)
    }
}
