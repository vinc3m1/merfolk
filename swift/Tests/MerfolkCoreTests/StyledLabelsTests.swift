import Testing
@_spi(Preview) @testable import MerfolkCore

// Label spans from LabelStyles through the planner, the measurer and the scene. Same cases, in the
// same order, as kotlin/merfolk-core/src/test/.../StyledLabelsTest.kt.
struct StyledLabelsTests {
    private struct Failure: Error, CustomStringConvertible {
        let description: String
    }

    private let bold = TextStyle(weight: 700)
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

    @Test func spansReachTheMeasurerAndTheScene() throws {
        let recording = RecordingMeasurer()
        let m = try model("flowchart TD\n  A[Bold and code] -->|via| B[plain]")
        let styles = LabelStyles(
            nodeSpans: [[TextSpan(0, 4, bold), TextSpan(9, 13, code)]],
            edgeSpans: [[TextSpan(0, 3, TextStyle(weight: 400, italic: true))]]
        )
        guard let planned = Planner(Theme.neoLite).run(m, recording, styles: styles).planned else { throw Failure(description: "no plan") }
        let seen = recording.seen
        try #require(seen.count == 3)
        #expect(seen[0].spans == [TextSpan(0, 4, bold), TextSpan(9, 13, code)])
        #expect(seen[1].spans == [])
        #expect(seen[2].spans == [TextSpan(0, 3, TextStyle(weight: 400, italic: true))])

        let scene = SceneBuilder.build(planned, Theme.neoLite)
        let ops = byText(scene.ops)
        let styled = try #require(ops["Bold and code"])
        #expect(styled.spans == seen[0].spans)
        #expect(ops["plain"]?.spans == [])
        #expect(ops["via"]?.spans == seen[2].spans)
        // Bold "Bold" (4 x 660) and monospace "code" (4 x 600): 1.1 em wider than plain.
        let plain = TestTextMeasurer().measure(TextRequest("Bold and code", size: 14.0, maxWidth: 120.0)).width
        #expect(abs(styled.box.width - (plain + 4.0 * 60.0 * 14.0 / 1000.0)) < 1e-9)
    }

    @Test func labelsDifferingOnlyInSpansAreMeasuredApart() throws {
        let m = try model("flowchart TD\n  A[Same] --> B[Same]")
        let styles = LabelStyles(nodeSpans: [[], [TextSpan(0, 4, bold)]])
        let batch = Planner.labelBatch(m, Theme.neoLite.metrics, styles)
        #expect(batch.requests.count == 2)
        #expect(batch.nodeRequest == [0, 1])
        #expect(Planner.labelBatch(m, Theme.neoLite.metrics).requests.count == 1)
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
