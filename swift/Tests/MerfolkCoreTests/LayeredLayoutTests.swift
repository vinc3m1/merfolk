import Testing
@_spi(Preview) @testable import MerfolkCore

// Layout invariants. Same cases, in the same order, as kotlin/merfolk-core/src/test/.../LayeredLayoutTest.kt.
struct LayeredLayoutTests {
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

    /// The samples, then 200 random flowcharts from seed 20261116.
    static func allSources() -> [String] {
        var random = KotlinRandom(seed: 20_261_116)
        var list = samples
        for _ in 0..<200 { list.append(randomSource(&random)) }
        return list
    }

    @Test func randomSourcesArePinned() {
        // Pins the generator: the Kotlin test checks the same total.
        var total = 0
        for source in Self.allSources().dropFirst(Self.samples.count) { total += source.utf16.count }
        #expect(total == Self.randomSourcesTotalLength)
    }

    /// The total UTF-16 length of the 200 random flowcharts, the same in Kotlin's LayeredLayoutTest.
    static let randomSourcesTotalLength = 35_280

    @Test func coordinatesAreFiniteAndInsideTheDiagram() throws {
        for source in Self.allSources() {
            let layout = try plan(source).layout
            #expect(layout.width.isFinite && layout.height.isFinite && layout.width > 0.0 && layout.height > 0.0, "\(source)")
            func inside(_ x: Double, _ y: Double) {
                #expect(x.isFinite && y.isFinite, "non-finite point in \(source)")
                #expect(x >= -1e-9 && y >= -1e-9 && x <= layout.width + 1e-9 && y <= layout.height + 1e-9, "(\(x), \(y)) outside in \(source)")
            }
            for node in layout.nodes {
                inside(node.centerX - node.width / 2.0, node.centerY - node.height / 2.0)
                inside(node.centerX + node.width / 2.0, node.centerY + node.height / 2.0)
            }
            for edge in layout.edges {
                #expect(edge.points.count >= 2, "\(source)")
                for p in edge.points { inside(p.x, p.y) }
                if let label = edge.label {
                    inside(label.x, label.y)
                    inside(label.x + label.width, label.y + label.height)
                }
            }
        }
    }

    @Test func nodesDoNotOverlap() throws {
        for source in Self.allSources() {
            let layout = try plan(source).layout
            let boxes = layout.nodes.map { Box($0.centerX - $0.width / 2.0, $0.centerY - $0.height / 2.0, $0.width, $0.height) }
            for i in boxes.indices {
                for j in stride(from: i + 1, to: boxes.count, by: 1) {
                    #expect(!overlap(boxes[i], boxes[j]), "nodes \(i) and \(j) overlap in \(source)")
                }
            }
        }
    }

    @Test func edgeLabelsDoNotOverlapNodes() throws {
        for source in Self.allSources() {
            let layout = try plan(source).layout
            for edge in layout.edges {
                guard let label = edge.label else { continue }
                for node in layout.nodes {
                    let box = Box(node.centerX - node.width / 2.0, node.centerY - node.height / 2.0, node.width, node.height)
                    #expect(!overlap(label, box), "a label overlaps a node in \(source)")
                }
            }
        }
    }

    @Test func edgeEndsAreOnTheirNodesOutlines() throws {
        for source in Self.allSources() {
            let planned = try plan(source)
            var index: [[UInt16]: Int] = [:]
            for i in planned.model.nodes.indices { index[Array(planned.model.nodes[i].id.utf16)] = i }
            for e in planned.model.edges.indices {
                let edge = planned.model.edges[e]
                let points = planned.layout.edges[e].points
                let from = try #require(index[Array(edge.from.utf16)])
                let to = try #require(index[Array(edge.to.utf16)])
                assertOnOutline(planned, from, points[0], source)
                assertOnOutline(planned, to, points[points.count - 1], source)
            }
        }
    }

    @Test func edgesDoNotCrossOtherNodes() throws {
        for source in Self.allSources() {
            let planned = try plan(source)
            var index: [[UInt16]: Int] = [:]
            for i in planned.model.nodes.indices { index[Array(planned.model.nodes[i].id.utf16)] = i }
            for e in planned.model.edges.indices {
                let edge = planned.model.edges[e]
                let points = planned.layout.edges[e].points
                let from = try #require(index[Array(edge.from.utf16)])
                let to = try #require(index[Array(edge.to.utf16)])
                for i in planned.layout.nodes.indices {
                    if i == from || i == to { continue }
                    let node = planned.layout.nodes[i]
                    let box = Box(node.centerX - node.width / 2.0, node.centerY - node.height / 2.0, node.width, node.height)
                    for k in stride(from: 1, to: points.count, by: 1) {
                        #expect(
                            !segmentEntersBox(points[k - 1], points[k], box),
                            "\(edge.elementId) crosses \(planned.model.nodes[i].elementId) in \(source)"
                        )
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

    @Test func ranksFollowEdgesAndBackEdgesAreReversed() throws {
        let planned = try plan("flowchart TD\n  A --> B --> C --> A")
        let ranks = planned.layout.nodes.map(\.rank)
        #expect(ranks == [0, 1, 2])
        #expect(planned.layout.edges.map(\.reversed) == [false, false, true])
        // The reversed edge still runs from C to A.
        let back = planned.layout.edges[2].points
        #expect(back[0].y > back[back.count - 1].y)
    }

    @Test func linkLengthStretchesRanks() throws {
        let planned = try plan("flowchart TD\n  A ---> B\n  A --> C")
        #expect(planned.layout.nodes.map(\.rank) == [0, 2, 1])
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

    @Test func fanOutIsCentredUnderItsSource() throws {
        let layout = try plan("flowchart TD\n  A --> B\n  A --> C\n  A --> D").layout
        let a = layout.nodes[0]
        let c = layout.nodes[2]
        #expect(abs(a.centerX - c.centerX) < 1e-9, "A at \(a.centerX), C at \(c.centerX)")
        #expect(layout.nodes.dropFirst().map(\.order) == [0, 1, 2])
    }

    @Test func nodeSizesFollowTheNeoPaddingTables() throws {
        // Test measurer, 14 pt: "Start" is 5 × 600 / 1000 × 14 = 42 wide, 17.5 tall; below the 120 minimum.
        let layout = try plan("flowchart TD\n  a[Start]\n  b(Start)\n  c{Start}\n  d((Start))").layout
        #expect(layout.nodes[0].width == 152.0)
        #expect(layout.nodes[0].height == 41.5)
        #expect(layout.nodes[1].width == 150.0)
        #expect(layout.nodes[1].height == 47.5)
        #expect(layout.nodes[2].width == 167.5)
        #expect(layout.nodes[2].height == 167.5)
        let r = (42.0 * 42.0 + 17.5 * 17.5).squareRoot() / 2.0 + 16.0
        #expect(layout.nodes[3].width == r * 2.0)
    }

    @Test func validationRejectsBadInput() {
        let options = Planner.layoutOptions(theme.metrics)
        let ok = LayoutNodeInput(10.0, 10.0, .box, 0.0)
        func graph(_ nodes: [LayoutNodeInput], _ edges: [LayoutEdgeInput] = []) -> LayoutGraph { LayoutGraph(.tb, nodes, edges) }
        #expect(LayoutValidation.validate(graph([ok]), options) == nil)
        #expect(LayoutValidation.validate(graph([LayoutNodeInput(.nan, 10.0, .box, 0.0)]), options) != nil)
        #expect(LayoutValidation.validate(graph([LayoutNodeInput(10.0, .infinity, .box, 0.0)]), options) != nil)
        #expect(LayoutValidation.validate(graph([LayoutNodeInput(-1.0, 10.0, .box, 0.0)]), options) != nil)
        #expect(LayoutValidation.validate(graph([LayoutNodeInput(2e6, 10.0, .box, 0.0)]), options) != nil)
        #expect(LayoutValidation.validate(graph([ok], [LayoutEdgeInput(0, 1, 1, false, 0.0, 0.0)]), options) != nil)
        #expect(LayoutValidation.validate(graph([ok], [LayoutEdgeInput(-1, 0, 1, false, 0.0, 0.0)]), options) != nil)
        #expect(LayoutValidation.validate(graph([ok], [LayoutEdgeInput(0, 0, 0, false, 0.0, 0.0)]), options) != nil)
        #expect(LayoutValidation.validate(graph([ok], [LayoutEdgeInput(0, 0, 1, true, .nan, 0.0)]), options) != nil)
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

    @Test func theMeasurerIsCalledOnceWithDeduplicatedLabels() throws {
        let counting = CountingMeasurer()
        _ = try plan("flowchart TD\n  A[Same] --> B[Same]\n  A -->|Same| B\n  B -->|Same| A", counting)
        #expect(counting.calls == 1)
        #expect(counting.seen == [TextRequest("Same", size: 14.0, maxWidth: 120.0), TextRequest("Same", size: 14.0, maxWidth: 200.0)])
    }

    @Test func theSceneEntryPointNeverThrows() throws {
        let result = Merfolk().scene(.flowchart(try model("flowchart TD\n  A --> B")), TestTextMeasurer())
        #expect(result.scene != nil)
        #expect(result.diagnostics.isEmpty)
    }

    @Test func aDiagramTooLargeToLayOutIsAnErrorBeforeMeasuring() throws {
        // 49 links of length 10, then every node linked five times to the last: 50 nodes, 294 edges.
        var source = "flowchart TD\n"
        for i in 0..<49 { source += "  n\(i) -----------> n\(i + 1)\n" }
        for i in 0..<49 { for _ in 0..<5 { source += "  n\(i) --> n49\n" } }
        let counting = CountingMeasurer()
        let control = Control()
        let result = Merfolk().scene(.flowchart(try model(source)), counting, control: control)
        #expect(result.scene == nil)
        #expect(result.diagnostics.count == 1)
        let d = try #require(result.diagnostics.first)
        #expect(d.code == .tooLargeToLayOut)
        #expect(d.severity == .error)
        #expect(d.message == "The diagram needs 123236 nodes and bend points to lay out; the limit is 100000")
        #expect(d.range == SourceRange(start: 15, end: source.utf16.count - 1, startLine: 2, startColumn: 3, endLine: 295, endColumn: 14))
        #expect(counting.calls == 0)
        #expect(control.workUsed == 0)

        // The layout checks its cap too, before it builds the layer graph.
        let graph = try plan("flowchart TD\n  A --> B --> C").graph
        let options = Planner.layoutOptions(theme.metrics)
        let tight = LayoutOptions(
            nodeSpacing: options.nodeSpacing, rankSpacing: options.rankSpacing, edgeSpacing: options.edgeSpacing,
            padding: options.padding, selfLoopSize: options.selfLoopSize, maxLayerNodes: 4
        )
        let outcome = LayeredLayout().layout(graph, tight, Control())
        #expect(outcome.layout == nil)
        #expect(outcome.tooLarge?.layerNodes == 5)
        #expect(outcome.tooLarge?.limit == 4)
        #expect(LayeredLayout.layerNodeCount(graph.nodes.count, graph.edges) == 5)
        #expect(LayeredLayout().layout(graph, options, Control()).layout != nil)
    }

    /// Liang–Barsky: does the segment pass through the box's interior (shrunk by 1e-6)?
    private func segmentEntersBox(_ a: Point, _ b: Point, _ box: Box) -> Bool {
        let eps = 1e-6
        var t0 = 0.0
        var t1 = 1.0
        let dx = b.x - a.x
        let dy = b.y - a.y
        let p = [-dx, dx, -dy, dy]
        let q = [a.x - (box.x + eps), (box.x + box.width - eps) - a.x, a.y - (box.y + eps), (box.y + box.height - eps) - a.y]
        for i in 0..<4 {
            if p[i] == 0.0 {
                if q[i] < 0.0 { return false }
            } else {
                let t = q[i] / p[i]
                if p[i] < 0.0 {
                    if t > t1 { return false }
                    if t > t0 { t0 = t }
                } else {
                    if t < t0 { return false }
                    if t < t1 { t1 = t }
                }
            }
        }
        return t0 < t1
    }

    private func overlap(_ a: Box, _ b: Box) -> Bool {
        let eps = 1e-9
        return a.x + a.width > b.x + eps && b.x + b.width > a.x + eps && a.y + a.height > b.y + eps && b.y + b.height > a.y + eps
    }

    private func assertOnOutline(_ planned: PlannedLayout, _ node: Int, _ p: Point, _ source: String) {
        let placed = planned.layout.nodes[node]
        let input = planned.graph.nodes[node]
        let hw = placed.width / 2.0
        let hh = placed.height / 2.0
        let dx = abs(p.x - placed.centerX)
        let dy = abs(p.y - placed.centerY)
        let residual: Double
        switch input.boundary {
        case .ellipse:
            residual = ((dx / hw) * (dx / hw) + (dy / hh) * (dy / hh)).squareRoot() - 1.0
        case .diamond:
            residual = dx / hw + dy / hh - 1.0
        case .box:
            let r = Outline.clampRadius(input.cornerRadius, hw, hh)
            let qx = dx - (hw - r)
            let qy = dy - (hh - r)
            let outside = ((qx > 0.0 ? qx * qx : 0.0) + (qy > 0.0 ? qy * qy : 0.0)).squareRoot()
            let inside = min(max(qx, qy), 0.0)
            residual = outside + inside - r
        }
        #expect(abs(residual) < 1e-6, "point \(p) is \(residual) off node \(node)'s outline in \(source)")
    }
}
