import Testing
@_spi(Preview) @testable import MerfolkCore

// Layout invariants for flowcharts laid out with the Pele port (LayoutFlowchart). Same cases, in the
// same order, as kotlin/merfolk-core/src/test/.../LayoutTest.kt, from the same random sources
// (KotlinRandom is Kotlin's Random). Not checked any more: that an edge passes no other node. Pele
// routes between ranks as if they were as wide as their widest node needs, so a long edge leaving a
// narrow node can cut the corner of a wide neighbour in its rank; Pele itself does the same.
struct LayoutTests {
    private struct Failure: Error, CustomStringConvertible {
        let description: String
    }

    private let theme = Theme.neoLite

    private func model(_ source: String) throws -> FlowchartModel {
        let result = Merfolk().parse(source, mode: .lenient)
        guard case .flowchart(let m) = result.model else { throw Failure(description: "no model for \(source): \(result.diagnostics)") }
        return m
    }

    private func plan(_ source: String, _ measurer: any TextMeasurer = TestTextMeasurer()) throws -> PlannedLayout {
        let outcome = Planner(theme).run(try model(source), measurer)
        guard let planned = outcome.planned else { throw Failure(description: "layout failed: \(outcome.error ?? "nil")") }
        return planned
    }

    private static let samples: [String] = {
        var list: [String] = []
        for dir in ["TB", "BT", "LR", "RL"] {
            list.append("flowchart \(dir)\n  A[Start] --> B(Round) --> C([Stadium])\n  C --> D{Diamond?} -->|yes| E((Circle))\n  D -- no --> A")
        }
        list.append("flowchart TD\n  A --> B & C")
        list.append("flowchart TD\n  A --> B\n  A --> C\n  A --> D\n  A --> E\n  A --> F\n  A --> G")
        list.append("flowchart LR\n  A --> B --> C --> D --> E\n  A ---> E\n  A ----> C")
        list.append("flowchart TD\n  A --> B --> C --> A\n  C --> D")
        list.append("flowchart TD\n  A --> A\n  A -->|again| A\n  A --> B")
        list.append("flowchart LR\n  A -- a long label that wraps over several lines --> B\n  B -.-> C\n  C ==> D\n  D --- A")
        list.append("flowchart TD\n  A\n  B\n  C[Lonely node with a long label]")
        list.append("flowchart TD\n  A --> B\n  A --> B\n  B --> A")
        list.append("flowchart RL\n  X((x)) --> Y{y} --> Z([z])\n  X --> Z")
        // Subgraphs: nested, with their own directions, edges into and out of them and to them.
        list.append("flowchart TD\n  subgraph one [First group]\n    a1 --> a2\n  end\n  subgraph two\n    b1 --> b2\n  end\n  a2 --> b1\n  c --> one\n  two --> d")
        list.append("flowchart LR\n  subgraph outer\n    direction TB\n    subgraph inner\n      x --> y\n    end\n    z\n  end\n  start --> x\n  y --> z --> stop")
        list.append("flowchart TD\n  subgraph s\n    direction LR\n    p --> q --> r\n  end\n  subgraph t\n    u\n  end\n  s --> t\n  q --> q")
        list.append("flowchart BT\n  subgraph a\n    subgraph b\n      subgraph c\n        n1\n      end\n    end\n  end\n  n1 --> n2\n  n2 --> a")
        list.append("flowchart TD\n  subgraph empty\n  end\n  subgraph x [Self loop inside]\n    m --> m\n  end\n  m --> empty")
        return list
    }()

    /// The same generator as the Kotlin test: `KotlinRandom` (FlowParserTests.swift) is Kotlin's `Random`.
    static func randomSource(_ random: inout KotlinRandom) -> String {
        let shapes = ["[r]", "(o)", "([s])", "{d}", "((c))"]
        let dirs = ["TB", "BT", "LR", "RL"]
        let n = 1 + Int(random.nextInt(12))
        var sb = "flowchart " + dirs[Int(random.nextInt(4))] + "\n"
        for i in 0..<n { sb += "  n\(i)" + shapes[Int(random.nextInt(Int32(shapes.count)))] + "\n" }
        let edges = Int(random.nextInt(Int32(2 * n + 1)))
        for k in 0..<edges {
            let a = Int(random.nextInt(Int32(n)))
            let b = Int(random.nextInt(Int32(n)))
            let link = ["-->", "--->", "-.->", "==>", "---"][Int(random.nextInt(5))]
            sb += "  n\(a) " + link
            if random.nextInt(3) == 0 { sb += "|label \(k)|" }
            sb += " n\(b)\n"
        }
        return sb
    }

    /// A random flowchart with subgraphs: nodes in nested blocks, some with a direction, edges anywhere.
    static func randomSubgraphSource(_ random: inout KotlinRandom) -> String {
        let dirs = ["TB", "BT", "LR", "RL"]
        let n = 2 + Int(random.nextInt(10))
        var sb = "flowchart " + dirs[Int(random.nextInt(4))] + "\n"
        var open = 0
        var groups = 0
        for i in 0..<n {
            if random.nextInt(3) == 0 && open < 3 {
                sb += "subgraph g\(groups)\n"
                groups += 1
                if random.nextInt(3) == 0 { sb += "direction " + dirs[Int(random.nextInt(4))] + "\n" }
                open += 1
            }
            sb += "n\(i)\n"
            if open > 0 && random.nextInt(3) == 0 {
                sb += "end\n"
                open -= 1
            }
        }
        while open > 0 {
            sb += "end\n"
            open -= 1
        }
        let edges = Int(random.nextInt(Int32(2 * n + 1)))
        for k in 0..<edges {
            func end() -> String {
                groups > 0 && random.nextInt(5) == 0 ? "g\(random.nextInt(Int32(groups)))" : "n\(random.nextInt(Int32(n)))"
            }
            sb += end() + " --> "
            if random.nextInt(4) == 0 { sb += "|l\(k)| " }
            sb += end() + "\n"
        }
        return sb
    }

    /// The samples, then 200 random flowcharts from seed 20261116, then 200 with subgraphs from 20261121.
    static func allSources() -> [String] {
        var random = KotlinRandom(seed: 20_261_116)
        var list = samples
        for _ in 0..<200 { list.append(randomSource(&random)) }
        var sub = KotlinRandom(seed: 20_261_121)
        for _ in 0..<200 { list.append(randomSubgraphSource(&sub)) }
        return list
    }

    @Test func randomSourcesArePinned() {
        // Pins the generators: the Kotlin test checks the same totals.
        var random = KotlinRandom(seed: 20_261_116)
        var total = 0
        for _ in 0..<200 { total += Self.randomSource(&random).utf16.count }
        #expect(total == Self.randomSourcesTotalLength)
        var sub = KotlinRandom(seed: 20_261_121)
        var subTotal = 0
        for _ in 0..<200 { subTotal += Self.randomSubgraphSource(&sub).utf16.count }
        #expect(subTotal == Self.randomSubgraphSourcesTotalLength)
    }

    private func nodeBox(_ n: PositionedNode) -> Box { Box(n.centerX - n.width / 2.0, n.centerY - n.height / 2.0, n.width, n.height) }

    @Test func coordinatesAreFiniteAndInsideTheDiagram() throws {
        for source in Self.allSources() {
            let layout = try plan(source).layout
            #expect(layout.width.isFinite && layout.height.isFinite && layout.width > 0.0 && layout.height > 0.0, "\(source)")
            func inside(_ x: Double, _ y: Double) {
                #expect(x.isFinite && y.isFinite, "non-finite point in \(source)")
                #expect(x >= -1e-9 && y >= -1e-9 && x <= layout.width + 1e-9 && y <= layout.height + 1e-9, "(\(x), \(y)) outside in \(source)")
            }
            func inside(_ b: Box) {
                inside(b.x, b.y)
                inside(b.x + b.width, b.y + b.height)
            }
            for node in layout.nodes { inside(nodeBox(node)) }
            for cluster in layout.clusters {
                inside(cluster.box)
                inside(cluster.titleX, cluster.titleY)
            }
            for edge in layout.edges {
                #expect(edge.points.count >= 2, "\(source)")
                for p in edge.points { inside(p.x, p.y) }
                if let label = edge.label { inside(label) }
            }
        }
    }

    @Test func nodesDoNotOverlap() throws {
        for source in Self.allSources() {
            let layout = try plan(source).layout
            let boxes = layout.nodes.map { nodeBox($0) }
            for i in boxes.indices {
                for j in stride(from: i + 1, to: boxes.count, by: 1) {
                    #expect(!overlap(boxes[i], boxes[j]), "nodes \(i) and \(j) overlap in \(source)")
                }
            }
        }
    }

    @Test func childrenAreInsideTheirClustersAndNothingElseIs() throws {
        for source in Self.allSources() {
            let planned = try plan(source)
            let model = planned.model
            let layout = planned.layout
            var index: [[UInt16]: Int] = [:]
            for j in model.clusters.indices { index[Array(model.clusters[j].id.utf16)] = j }
            // Every ancestor of a node or cluster holds it; no other cluster overlaps it.
            func ancestors(_ parent: String?) throws -> Set<Int> {
                var set = Set<Int>()
                var p = parent
                while let id = p {
                    let j = try #require(index[Array(id.utf16)])
                    set.insert(j)
                    p = model.clusters[j].parent
                }
                return set
            }
            func check(_ box: Box, _ parent: String?, _ selfIndex: Int, _ what: String) throws {
                let holders = try ancestors(parent)
                for j in model.clusters.indices {
                    if j == selfIndex { continue }
                    let c = layout.clusters[j].box
                    if holders.contains(j) {
                        #expect(contains(c, box), "\(what) is outside its cluster \(model.clusters[j].id) in \(source)")
                    } else if try selfIndex < 0 || !descendants(model, selfIndex, index).contains(j) {
                        #expect(!overlap(c, box), "\(what) overlaps cluster \(model.clusters[j].id) in \(source)")
                    }
                }
            }
            for i in model.nodes.indices { try check(nodeBox(layout.nodes[i]), model.nodes[i].parent, -1, model.nodes[i].elementId) }
            for j in model.clusters.indices { try check(layout.clusters[j].box, model.clusters[j].parent, j, model.clusters[j].elementId) }
        }
    }

    private func descendants(_ model: FlowchartModel, _ j: Int, _ index: [[UInt16]: Int]) throws -> Set<Int> {
        var set = Set<Int>()
        for k in model.clusters.indices {
            var p = model.clusters[k].parent
            while let id = p {
                let q = try #require(index[Array(id.utf16)])
                if q == j {
                    set.insert(k)
                    break
                }
                p = model.clusters[q].parent
            }
        }
        return set
    }

    @Test func clusterTitlesSitInTheRoomAboveTheContents() throws {
        for source in Self.allSources() {
            let planned = try plan(source)
            for j in planned.model.clusters.indices {
                guard let title = planned.clusterTitles[j] else { continue }
                let c = planned.layout.clusters[j]
                let top = c.titleY - title.height / 2.0
                let left = c.titleX - title.width / 2.0
                #expect(abs(top - (c.box.y + 8.0)) < 1e-9, "title of \(planned.model.clusters[j].id) not 8 below the top in \(source)")
                #expect(left >= c.box.x - 1e-9 && left + title.width <= c.box.x + c.box.width + 1e-9, "title outside its cluster in \(source)")
            }
        }
    }

    @Test func edgeLabelsDoNotOverlapNodes() throws {
        // Edges to a cluster are left out: Pele draws an edge between a cluster and its own member
        // centre to centre (the bake-off's known quality item), so its label can land on a node.
        for source in Self.allSources() {
            let planned = try plan(source)
            var clusters = Set<[UInt16]>()
            for c in planned.model.clusters { clusters.insert(Array(c.id.utf16)) }
            for e in planned.model.edges.indices {
                let edge = planned.model.edges[e]
                if clusters.contains(Array(edge.from.utf16)) || clusters.contains(Array(edge.to.utf16)) { continue }
                guard let label = planned.layout.edges[e].label else { continue }
                for node in planned.layout.nodes { #expect(!overlap(label, nodeBox(node)), "a label overlaps a node in \(source)") }
            }
        }
    }

    @Test func edgeEndsAreOnTheirOutlines() throws {
        for source in Self.allSources() {
            let planned = try plan(source)
            let model = planned.model
            var nodes: [[UInt16]: Int] = [:]
            for i in model.nodes.indices { nodes[Array(model.nodes[i].id.utf16)] = i }
            var clusters: [[UInt16]: Int] = [:]
            for j in model.clusters.indices { clusters[Array(model.clusters[j].id.utf16)] = j }
            for e in model.edges.indices {
                let edge = model.edges[e]
                let routed = planned.layout.edges[e]
                if edge.from.utf16.elementsEqual(edge.to.utf16) {
                    #expect(Self.selfLoop(routed) != nil, "\(source)")
                    continue
                }
                let points = routed.points
                for (id, p) in [(edge.from, points[0]), (edge.to, points[points.count - 1])] {
                    if let i = nodes[Array(id.utf16)] {
                        assertOnOutline(planned, i, p, source)
                    } else {
                        let box = planned.layout.clusters[try #require(clusters[Array(id.utf16)])].box
                        let d = HitTest.distance(.roundedRect(HitShape.RoundedRect(box, 0.0)), p.x, p.y)
                        #expect(abs(d) < 0.5, "end \(p) of \(edge.elementId) is \(d) off cluster \(id)'s box in \(source)")
                    }
                }
            }
        }
    }

    @Test func layoutIsDeterministic() throws {
        for source in Self.allSources() {
            let first = try plan(source)
            let second = try plan(source)
            #expect(Json.write(try SceneJson.layout(first)) == Json.write(try SceneJson.layout(second)), "\(source)")
            #expect(
                Json.write(try SceneJson.scene(SceneBuilder.build(first, theme))) == Json.write(try SceneJson.scene(SceneBuilder.build(second, theme))),
                "\(source)"
            )
        }
    }

    @Test func aBackEdgeStillRunsFromItsSource() throws {
        let planned = try plan("flowchart TD\n  A --> B --> C --> A")
        let ys = planned.layout.nodes.map(\.centerY)
        #expect(ys[0] < ys[1] && ys[1] < ys[2], "ranks follow the edges: \(ys)")
        // The edge that closes the cycle runs from C, at the bottom, up to A.
        let back = planned.layout.edges[2].points
        #expect(back[0].y > back[back.count - 1].y)
    }

    @Test func linkLengthStretchesRanks() throws {
        let nodes = try plan("flowchart TD\n  A ---> B\n  A --> C").layout.nodes
        #expect(nodes[1].centerY > nodes[2].centerY && nodes[2].centerY > nodes[0].centerY, "B two ranks down, C one")
    }

    @Test func directionsMapRanksToAxes() throws {
        func centers(_ dir: String) throws -> [Point] {
            try plan("flowchart \(dir)\n  A --> B").layout.nodes.map { Point($0.centerX, $0.centerY) }
        }
        let tb = try centers("TB")
        #expect(tb[1].y > tb[0].y && tb[1].x == tb[0].x)
        let bt = try centers("BT")
        #expect(bt[1].y < bt[0].y)
        let lr = try centers("LR")
        #expect(lr[1].x > lr[0].x && lr[1].y == lr[0].y)
        let rl = try centers("RL")
        #expect(rl[1].x < rl[0].x)
    }

    @Test func aSubgraphFlowsInItsOwnDirectionUnlessAnEdgeCrossesIt() throws {
        let own = try plan("flowchart TD\n  subgraph s\n    direction LR\n    a --> b\n  end")
        #expect(own.layout.clusters[0].direction == .lr)
        #expect(own.layout.nodes[1].centerX > own.layout.nodes[0].centerX)
        #expect(own.layout.nodes[0].centerY == own.layout.nodes[1].centerY)
        // An edge from outside into the subgraph: it takes its parent's direction (Mermaid's rule).
        let crossed = try plan("flowchart TD\n  subgraph s\n    direction LR\n    a --> b\n  end\n  c --> a")
        #expect(crossed.layout.clusters[0].direction == .tb)
        #expect(crossed.layout.nodes[1].centerY > crossed.layout.nodes[0].centerY)
    }

    @Test func fanOutSpreadsInDeclarationOrder() throws {
        let layout = try plan("flowchart TD\n  A --> B\n  A --> C\n  A --> D").layout
        let xs = layout.nodes.dropFirst().map(\.centerX)
        #expect(xs[0] < xs[1] && xs[1] < xs[2], "B, C, D left to right: \(xs)")
        #expect(abs(layout.nodes[0].centerX - layout.nodes[2].centerX) < 1e-9, "A above C")
    }

    @Test func nodeSizesFollowTheNeoPaddingTables() throws {
        // Test measurer, 14 pt: "Start" is 5 × 600 / 1000 × 14 = 42 wide, 17.5 tall; below the 120 minimum.
        let planned = try plan("flowchart TD\n  a[Start]\n  b(Start)\n  c{Start}\n  d((Start))")
        let layout = planned.layout
        #expect(layout.nodes[0].width == 152.0)
        #expect(layout.nodes[0].height == 41.5)
        #expect(layout.nodes[1].width == 150.0)
        #expect(layout.nodes[1].height == 47.5)
        #expect(layout.nodes[2].width == 167.5)
        #expect(layout.nodes[2].height == 167.5)
        let r = (42.0 * 42.0 + 17.5 * 17.5).squareRoot() / 2.0 + 16.0
        #expect(layout.nodes[3].width == r * 2.0)
        for i in 0..<4 { #expect(layout.nodes[i].width == planned.shapes[i].width) }
    }

    @Test func outlineInsetsFollowTheShapes() {
        // A rounded box 100 × 40 with radius 12: flat for 38 either side of the middle, then the corner.
        #expect(Outline.inset(.box, 12.0, 50.0, 20.0, 0, 0.0) == 0.0)
        #expect(Outline.inset(.box, 12.0, 50.0, 20.0, 2, -38.0) == 0.0)
        #expect(Outline.inset(.box, 12.0, 50.0, 20.0, 0, 44.0) == 12.0 - (144.0 - 36.0).squareRoot())
        #expect(Outline.inset(.box, 12.0, 50.0, 20.0, 0, 50.0) == 12.0)
        // On the right side the side is the box's height: a stadium's end is a half circle.
        #expect(Outline.inset(.box, 20.0, 50.0, 20.0, 1, 12.0) == 20.0 - (400.0 - 144.0).squareRoot())
        #expect(Outline.inset(.diamond, 0.0, 50.0, 20.0, 0, 25.0) == 10.0)
        #expect(Outline.inset(.diamond, 0.0, 50.0, 20.0, 3, -10.0) == 25.0)
        #expect(Outline.inset(.ellipse, 0.0, 50.0, 20.0, 0, 0.0) == 0.0)
        #expect(Outline.inset(.ellipse, 0.0, 50.0, 20.0, 2, 80.0) == 20.0)
    }

    @Test func selfLoopsSitBesideTheirNodeAcrossTheFlow() throws {
        let down = try plan("flowchart TD\n  A --> A\n  A -->|again| A\n  A --> B")
        let a = down.layout.nodes[0]
        let first = try #require(Self.selfLoop(down.layout.edges[0]))
        let second = try #require(Self.selfLoop(down.layout.edges[1]))
        #expect([first.index, second.index] == [0, 1])
        #expect(!first.sideways)
        // The loop leaves and comes back on A's right side, and reaches out to its right.
        #expect(first.points[0].x == a.centerX + a.width / 2.0)
        #expect(first.points[3].x == a.centerX + a.width / 2.0)
        #expect(first.points[1].x > a.centerX + a.width / 2.0)
        #expect(second.points[1].x > first.points[1].x, "a second loop reaches further")
        let label = try #require(second.label, "no label")
        #expect(label.x > second.points[1].x, "the label is beyond the loop")
        // The node's box grew for the loops, so B is not under A's right side only.
        #expect(Self.selfLoop(down.layout.edges[2]) == nil)
        let across = try plan("flowchart LR\n  A --> A").layout
        #expect(try #require(Self.selfLoop(across.edges[0])).sideways)
        #expect(across.edges[0].points[0].y == across.nodes[0].centerY + across.nodes[0].height / 2.0)
    }

    private struct ShortMeasurer: TextMeasurer {
        var fingerprint: String { "short" }
        func measure(_ batch: [TextRequest]) -> [TextMeasurement] { [] }
    }

    private struct NanMeasurer: TextMeasurer {
        var fingerprint: String { "nan" }
        func measure(_ batch: [TextRequest]) -> [TextMeasurement] {
            batch.map { _ in TextMeasurement(width: .nan, height: 1.0, lines: [], overflowed: false) }
        }
    }

    @Test func aBrokenMeasurerFallsBackToTheTestMeasurer() throws {
        // Kotlin also checks a measurer that throws; a Swift TextMeasurer cannot throw.
        let reference = Json.write(try SceneJson.layout(plan("flowchart TD\n  A --> B")))
        let measurers: [any TextMeasurer] = [ShortMeasurer(), NanMeasurer()]
        for measurer in measurers {
            let planned = try plan("flowchart TD\n  A --> B", measurer)
            #expect(planned.report.measurerFallback, "\(measurer.fingerprint)")
            #expect(reference == Json.write(try SceneJson.layout(planned)))
        }
        #expect(!(try plan("flowchart TD\n  A --> B").report.measurerFallback))
    }

    /// Records each call. A class so the test can read what the planner passed.
    private final class CountingMeasurer: TextMeasurer, @unchecked Sendable {
        var calls = 0
        var seen: [TextRequest] = []
        var fingerprint: String { "counting" }

        func measure(_ batch: [TextRequest]) -> [TextMeasurement] {
            calls += 1
            seen = batch
            return TestTextMeasurer().measure(batch)
        }
    }

    @Test func theMeasurerIsCalledOnceWithDeduplicatedLabelsAndTitles() throws {
        let counting = CountingMeasurer()
        _ = try plan("flowchart TD\n  subgraph s [Same]\n    A[Same] --> B[Same]\n  end\n  A -->|Same| B\n  B -->|Same| A", counting)
        #expect(counting.calls == 1)
        #expect(
            counting.seen == [
                TextRequest("Same", size: 14.0, maxWidth: 120.0), TextRequest("Same", size: 14.0, maxWidth: 200.0),
                TextRequest("Same", size: 14.0, maxWidth: .infinity),
            ]
        )
    }

    @Test func theSceneEntryPointNeverThrows() throws {
        let result = Merfolk().scene(.flowchart(try model("flowchart TD\n  A --> B")), TestTextMeasurer())
        #expect(result.scene != nil)
        #expect(result.diagnostics.isEmpty)
    }

    @Test func aDiagramWithSubgraphsHasAScene() throws {
        let result = Merfolk().scene(
            .flowchart(try model("flowchart LR\nsubgraph A\na1\nend\nsubgraph B\nb1\nend\nstart --> A\nA --> B\na1 --> b1")), TestTextMeasurer()
        )
        let scene = try #require(result.scene)
        #expect(result.diagnostics.isEmpty)
        #expect(
            scene.elements.map(\.id)
                == ["node:a1", "node:b1", "node:start", "edge:start->A#0", "edge:A->B#0", "edge:a1->b1#0", "cluster:A", "cluster:B"]
        )
        #expect(scene.elements.prefix(3).map(\.parent) == ["cluster:A", "cluster:B", nil])
    }

    @Test func longLinksToOneNodeAreLaidOut() throws {
        // 49 links of length 10, then every node linked five times to the last: 50 nodes, 294 edges.
        // The milestone 1 layout refused this (123,236 nodes and bend points); Pele draws the longest
        // edges straight once a layer graph would have more than 20,000 bend points.
        var text = "flowchart TD\n"
        for i in 0..<49 { text += "  n\(i) -----------> n\(i + 1)\n" }
        for i in 0..<49 { for _ in 0..<5 { text += "  n\(i) --> n49\n" } }
        let result = Merfolk().scene(.flowchart(try model(text)), TestTextMeasurer())
        #expect(result.scene != nil)
        #expect(result.diagnostics.isEmpty)
    }

    @Test func aDiagramTooLargeToLayOutIsAnErrorBeforeMeasuring() throws {
        // 100,001 nodes: only raised limits let the parser build this, so the model is made directly.
        var nodes: [FlowNode] = []
        nodes.reserveCapacity(100_001)
        for i in 0...100_000 {
            nodes.append(
                FlowNode(
                    id: "n\(i)", elementId: "node:n\(i)", label: "n\(i)", shape: .rectangle,
                    range: SourceRange(start: i, end: i + 1, startLine: 1, startColumn: i + 1, endLine: 1, endColumn: i + 2)
                )
            )
        }
        let big = FlowchartModel(direction: .tb, nodes: nodes, edges: [])
        let counting = CountingMeasurer()
        let control = Control()
        let result = Merfolk().scene(.flowchart(big), counting, control: control)
        #expect(result.scene == nil)
        #expect(result.diagnostics.count == 1)
        let d = try #require(result.diagnostics.first)
        #expect(d.code == .tooLargeToLayOut)
        #expect(d.severity == .error)
        #expect(d.message == "The diagram has 100001 nodes, subgraphs and edges to lay out; the limit is 100000")
        #expect(d.range == SourceRange(start: 0, end: 100_001, startLine: 1, startColumn: 1, endLine: 1, endColumn: 100_002))
        #expect(counting.calls == 0)
        #expect(control.workUsed == 0)
    }

    private struct HugeMeasurer: TextMeasurer {
        var fingerprint: String { "huge" }
        func measure(_ batch: [TextRequest]) -> [TextMeasurement] {
            batch.map {
                TextMeasurement(
                    width: 999_999.0, height: 10.0,
                    lines: [Line(start: 0, end: $0.text.utf16.count, width: 999_999.0, ascent: 8.0, descent: 2.0, baseline: 8.0)],
                    overflowed: false
                )
            }
        }
    }

    @Test func aLabelTooWideToLayOutIsTooLarge() throws {
        // A label 999,999 wide is a valid measurement, but the node around it is wider than the layout
        // takes (1e6): the diagram is too large to lay out (MF3006), not a bug.
        let result = Merfolk().scene(.flowchart(try model("flowchart TD\n  A --> B")), HugeMeasurer())
        #expect(result.scene == nil)
        #expect(result.diagnostics.count == 1)
        let d = try #require(result.diagnostics.first)
        #expect(d.code == .tooLargeToLayOut)
        #expect(d.message == "The diagram is too large to lay out: a label or a size in it is more than 1,000,000 points")
        #expect(d.range == SourceRange(start: 15, end: 22, startLine: 2, startColumn: 3, endLine: 2, endColumn: 10))
    }

    @Test func aClassDiagramTooLargeToLayOutIsOverTheDiagram() throws {
        // As a flowchart's: from the earliest class, relation or note to the latest.
        let parsed = Merfolk().parse("classDiagram\n  class A\n  A <|-- B\n  note for B \"n\"\n")
        let result = Merfolk().scene(try #require(parsed.model), HugeMeasurer())
        #expect(result.scene == nil)
        #expect(result.diagnostics.count == 1)
        let d = try #require(result.diagnostics.first)
        #expect(d.code == .tooLargeToLayOut)
        #expect(d.range == SourceRange(start: 21, end: 49, startLine: 2, startColumn: 9, endLine: 4, endColumn: 16))
    }

    @Test func groupsNestedDeeperThanTheLayoutTakesAreTooLarge() throws {
        // The layout takes groups 64 deep. Only a maxSubgraphDepth above that lets a flowchart, an ER
        // or a class diagram nest deeper: too large to lay out (MF3006), as one too wide is, not a bug.
        // At 64 each draws.
        let merfolk = Merfolk(limits: try Limits(maxSubgraphDepth: 100))
        for n in [64, 65, 70] {
            var subgraphs = ""
            for k in 1...n { subgraphs += "subgraph s\(k)\n" }
            subgraphs += "x\n"
            for _ in 1...n { subgraphs += "end\n" }
            let namespace = (1...n).map { "n\($0)" }.joined(separator: ".")
            for source in ["flowchart TD\n" + subgraphs, "erDiagram\n" + subgraphs, "classDiagram\nnamespace \(namespace) {\nclass X\n}\n"] {
                let parsed = merfolk.parse(source)
                #expect(parsed.diagnostics.map { $0.message } == [], "\(source)")
                let result = merfolk.scene(try #require(parsed.model), TestTextMeasurer())
                if n <= 64 {
                    #expect(result.scene != nil, "\(source): \(result.diagnostics.map { $0.message })")
                    continue
                }
                #expect(result.scene == nil, "\(source)")
                #expect(result.diagnostics.count == 1, "\(source)")
                let d = try #require(result.diagnostics.first)
                #expect(d.code == .tooLargeToLayOut, "\(source)")
                #expect(d.message == "The diagram is too large to lay out: its groups are nested more than 64 deep", "\(source)")
            }
        }
    }

    private func overlap(_ a: Box, _ b: Box) -> Bool {
        let eps = 1e-9
        return a.x + a.width > b.x + eps && b.x + b.width > a.x + eps && a.y + a.height > b.y + eps && b.y + b.height > a.y + eps
    }

    private func contains(_ outer: Box, _ inner: Box) -> Bool {
        let eps = 1e-9
        return inner.x >= outer.x - eps && inner.y >= outer.y - eps
            && inner.x + inner.width <= outer.x + outer.width + eps && inner.y + inner.height <= outer.y + outer.height + eps
    }

    private func assertOnOutline(_ planned: PlannedLayout, _ node: Int, _ p: Point, _ source: String) {
        let placed = planned.layout.nodes[node]
        let input = planned.shapes[node]
        let hw = placed.width / 2.0
        let hh = placed.height / 2.0
        let dx = abs(p.x - placed.centerX)
        let dy = abs(p.y - placed.centerY)
        let residual: Double
        switch input.boundary {
        case .ellipse:
            residual = (((dx / hw) * (dx / hw) + (dy / hh) * (dy / hh)).squareRoot() - 1.0) * min(hw, hh)
        case .diamond:
            residual = (dx / hw + dy / hh - 1.0) * min(hw, hh)
        case .box:
            let r = Outline.clampRadius(input.cornerRadius, hw, hh)
            let qx = dx - (hw - r)
            let qy = dy - (hh - r)
            let outside = ((qx > 0.0 ? qx * qx : 0.0) + (qy > 0.0 ? qy * qy : 0.0)).squareRoot()
            let inside = min(max(qx, qy), 0.0)
            residual = outside + inside - r
        case .polygon:
            // The distance to the nearest edge of the outline.
            let outline = input.geometry?.outline ?? []
            var best = Double.infinity
            for k in 0..<outline.count {
                let a = outline[k]
                let b = outline[(k + 1) % outline.count]
                let ex = b.x - a.x
                let ey = b.y - a.y
                let px = p.x - placed.centerX - a.x
                let py = p.y - placed.centerY - a.y
                let len = ex * ex + ey * ey
                var t = len > 0.0 ? (px * ex + py * ey) / len : 0.0
                if t < 0.0 { t = 0.0 }
                if t > 1.0 { t = 1.0 }
                let qx = px - t * ex
                let qy = py - t * ey
                let d = (qx * qx + qy * qy).squareRoot()
                if d < best { best = d }
            }
            residual = best
        }
        #expect(abs(residual) < 1e-6, "point \(p) is \(residual) off node \(node)'s outline in \(source)")
    }

    /// `edge` as a self-loop; nil for a route.
    private static func selfLoop(_ edge: PositionedEdge) -> PositionedEdge.Loop? {
        if case .loop(let l) = edge { return l }
        return nil
    }

    /// The total UTF-16 length of the 200 random flowcharts, the same in Kotlin's LayoutTest.
    static let randomSourcesTotalLength = 35_280

    /// The total UTF-16 length of the 200 random flowcharts with subgraphs.
    static let randomSubgraphSourcesTotalLength = 27_426
}
