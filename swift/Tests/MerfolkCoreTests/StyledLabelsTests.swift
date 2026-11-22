import Testing
@_spi(Preview) @testable import MerfolkCore

// Label spans carried by the model (Markdown labels, or set by a host) through the planner, the
// measurer and the scene, and element styles' font settings. Same cases, in the same order, as
// kotlin/merfolk-core/src/test/.../StyledLabelsTest.kt.
struct StyledLabelsTests {
    private struct Failure: Error, CustomStringConvertible {
        let description: String
    }

    private let bold = TextStyle(weight: 700)
    private let italic = TextStyle(weight: 400, italic: true)
    private let code = TextStyle(weight: 400, italic: false, role: .monospace)

    private func model(_ source: String) throws -> FlowchartModel {
        let result = Merfolk().parse(source, mode: .lenient)
        guard case .flowchart(let m) = result.model else { throw Failure(description: "no model for \(source)") }
        return m
    }

    private func texts(_ ops: [DrawOp]) -> [DrawOp.Text] {
        var out: [DrawOp.Text] = []
        var stack: [[DrawOp]] = [ops]
        while let top = stack.popLast() {
            for op in top {
                switch op {
                case .group(let g): stack.append(g.ops)
                case .text(let t): out.append(t)
                default: break
                }
            }
        }
        return out
    }

    private func byText(_ ops: [DrawOp]) -> [String: DrawOp.Text] {
        var result: [String: DrawOp.Text] = [:]
        for t in texts(ops) { result[t.text] = t }
        return result
    }

    /// Records each call. A class so the test can read what the planner passed.
    private final class RecordingMeasurer: TextMeasurer, @unchecked Sendable {
        var seen: [TextRequest] = []
        var fingerprint: String { "recording" }

        func measure(_ batch: [TextRequest]) -> [TextMeasurement] {
            seen = batch
            return TestTextMeasurer().measure(batch)
        }
    }

    @Test func markdownSpansReachTheMeasurerAndTheScene() throws {
        let recording = RecordingMeasurer()
        let m = try model("flowchart TD\n  A[\"`**Bold** and *code*`\"] -->|\"`_via_`\"| B[plain]")
        #expect(m.nodes[0].label == "Bold and code")
        #expect(m.nodes[0].labelMarkdown == "**Bold** and *code*")
        guard let planned = Planner(Theme.neoLite).run(m, recording).planned else { throw Failure(description: "no plan") }
        let seen = recording.seen
        try #require(seen.count == 3)
        #expect(seen[0].spans == [TextSpan(0, 4, bold), TextSpan(9, 13, italic)])
        #expect(seen[1].spans == [])
        #expect(seen[2].spans == [TextSpan(0, 3, italic)])

        let scene = SceneBuilder.build(planned, Theme.neoLite)
        let ops = byText(scene.ops)
        let styled = try #require(ops["Bold and code"])
        #expect(styled.spans == seen[0].spans)
        #expect(ops["plain"]?.spans == [])
        #expect(ops["via"]?.spans == seen[2].spans)
        // Bold "Bold" (4 x 660): 0.24 em wider than plain.
        let plain = TestTextMeasurer().measure(TextRequest("Bold and code", size: 14.0, maxWidth: 120.0)).width
        #expect(abs(styled.box.width - (plain + 4.0 * 60.0 * 14.0 / 1000.0)) < 1e-9)
    }

    @Test func hostSpansInTheModelReachTheMeasurer() throws {
        let recording = RecordingMeasurer()
        let m = try model("flowchart TD\n  A[Bold and code] --> B[plain]")
        let n = m.nodes[0]
        let spans = [TextSpan(0, 4, bold), TextSpan(9, 13, code)]
        let styled = FlowchartModel(
            direction: m.direction,
            nodes: [
                FlowNode(id: n.id, elementId: n.elementId, label: n.label, shape: n.shape, range: n.range, parent: n.parent, labelSpans: spans),
                m.nodes[1],
            ],
            edges: m.edges
        )
        _ = Planner(Theme.neoLite).run(styled, recording)
        #expect(recording.seen.first?.spans == spans)
    }

    @Test func labelsDifferingOnlyInSpansAreMeasuredApart() throws {
        let m = try model("flowchart TD\n  A[\"`Same`\"] --> B[\"`**Same**`\"]")
        let batch = Planner.labelBatch(m, Theme.neoLite.metrics)
        #expect(batch.requests.count == 2)
        #expect(batch.nodeRequest == [0, 1])
        #expect(Planner.labelBatch(try model("flowchart TD\n  A[Same] --> B[Same]"), Theme.neoLite.metrics).requests.count == 1)
    }

    @Test func elementStylesSetTheLabelFont() throws {
        let recording = RecordingMeasurer()
        let m = try model(
            "flowchart TD\n  A[\"`a *b*`\"] --> B[plain]\n  classDef big font-size:20px,font-weight:bold\n"
                + "  class A big\n  style B font-style:italic"
        )
        _ = Planner(Theme.neoLite).run(m, recording)
        try #require(recording.seen.count == 2)
        let a = recording.seen[0]
        #expect(a.size == 20.0)
        #expect(a.weight == 700)
        // The emphasis keeps the element's weight.
        #expect(a.spans == [TextSpan(2, 3, TextStyle(weight: 700, italic: true))])
        let b = recording.seen[1]
        #expect(b.size == 14.0)
        #expect(b.spans == [TextSpan(0, 5, italic)])
    }

    @Test func markdownLabelsWrapUnlessTheConfigSaysNot() throws {
        let wraps = Planner.labelBatch(try model("flowchart TD\n  A[\"`a b`\"]"), Theme.neoLite.metrics)
        #expect(wraps.requests[0].maxWidth == Theme.neoLite.metrics.nodeLabelMaxWidth)
        let config = "%%{init: {\"markdownAutoWrap\": false}}%%\n"
        let keeps = Planner.labelBatch(try model(config + "flowchart TD\n  A[\"`a b`\"] --> B[c d]"), Theme.neoLite.metrics)
        #expect(keeps.requests[0].maxWidth == Double.infinity)
        // Plain labels still wrap.
        #expect(keeps.requests[1].maxWidth == Theme.neoLite.metrics.nodeLabelMaxWidth)
    }

    @Test func rightToLeftLinesReachTheScene() throws {
        let m = try model("flowchart TD\n  A[שלום עולם] --> B[abc]")
        guard let planned = Planner(Theme.neoLite).run(m, TestTextMeasurer()).planned else { throw Failure(description: "no plan") }
        let ops = byText(SceneBuilder.build(planned, Theme.neoLite).ops)
        let hebrew = try #require(ops["שלום עולם"])
        #expect(hebrew.lines.allSatisfy { $0.rtl })
        #expect(hebrew.direction == .auto)
        // The box is the same either way: lines are still centred from their left edge.
        #expect(abs(hebrew.box.x - hebrew.lines[0].x) < 1e-9)
        #expect(ops["abc"]?.lines.contains { $0.rtl } == false)
    }
}
