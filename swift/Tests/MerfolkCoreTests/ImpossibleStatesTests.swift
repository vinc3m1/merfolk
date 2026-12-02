import Testing
@_spi(Preview) @testable import MerfolkCore

// States the core never makes today, which Kotlin once threw on where Swift fell back (the implicit
// state machines review, docs/research/2026-12-01-implicit-state-machines-second-pass.md, section 3):
// both languages now take the same fallback, so an edit that makes one reachable cannot make the two
// disagree. Same cases, in the same order, as kotlin/merfolk-core/src/test/.../ImpossibleStatesTest.kt.
struct ImpossibleStatesTests {
    private struct Failure: Error, CustomStringConvertible {
        let description: String
    }

    private func ops(_ list: [DrawOp], _ out: inout [DrawOp]) {
        for op in list {
            out.append(op)
            if case .group(let g) = op { ops(g.ops, &out) }
        }
    }

    private func all(_ list: [DrawOp]) -> [DrawOp] {
        var out: [DrawOp] = []
        ops(list, &out)
        return out
    }

    private func group(_ scene: Scene, _ id: String) throws -> DrawOp.Group {
        for op in all(scene.ops) {
            if case .group(let g) = op, g.elementId == id { return g }
        }
        throw Failure(description: "no \(id)")
    }

    private func paths(_ list: [DrawOp]) -> Int {
        all(list).filter { if case .path = $0 { true } else { false } }.count
    }

    @Test func aRouteWhoseAxesDoNotMatchItsPointsDrawsNoLine() throws {
        guard case .flowchart(let model) = Merfolk().parse("flowchart TD\n  A --> B").model else { throw Failure(description: "no model") }
        guard let planned = Planner(Theme.neoLite).run(model, TestTextMeasurer()).planned else { throw Failure(description: "no plan") }
        let l = planned.layout
        guard case .route(let route) = l.edges[0] else { throw Failure(description: "no route") }
        #expect(paths(try group(SceneBuilder.build(planned, Theme.neoLite), "edge:A->B#0").ops) > 0)
        let short = PositionedEdge.route(.init(route.points, Array(route.axes.dropLast(1)), route.label, route.startSide, route.endSide))
        let broken = PlannedLayout(
            planned.model, planned.nodeLabels, planned.edgeLabels, planned.clusterTitles, planned.shapes,
            PositionedLayout(l.width, l.height, l.nodes, l.clusters, [short]), planned.report, planned.labels,
            planned.direction, planned.nodeStyles, planned.edgeStyles, planned.clusterStyles
        )
        let scene = SceneBuilder.build(broken, Theme.neoLite)
        #expect(paths(try group(scene, "edge:A->B#0").ops) == 0)
        #expect(scene.elements.contains { $0.id == "edge:A->B#0" })
    }

    @Test func aMindmapNodeWhoseParentIsOutOfRangeHangsFromTheRoot() throws {
        guard case .mindmap(let m) = Merfolk().parse("mindmap\n  root\n    a\n    b\n").model else { throw Failure(description: "no model") }
        for parent in [99, 2, -5] {
            let nodes = m.nodes.map {
                $0.index != 2
                    ? $0
                    : MindmapNode(
                        $0.index, $0.id, $0.elementId, $0.label, $0.text, $0.spans, $0.shape, $0.level, parent, $0.section, $0.icon, $0.cssClass,
                        $0.range
                    )
            }
            let broken = MindmapModel(nodes, title: m.title, themeVariables: m.themeVariables, maxNodeWidth: m.maxNodeWidth, colorByDepth: m.colorByDepth)
            let r = Merfolk().scene(.mindmap(broken), TestTextMeasurer())
            #expect(r.scene != nil, "\(parent): \(r.diagnostics)")
            #expect(r.scene?.elements.count == 5, "\(parent)")
        }
    }
}
