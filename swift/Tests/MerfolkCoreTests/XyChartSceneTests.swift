import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../XyChartSceneTest.kt.
// The XY chart scene, where a fixture alone would not say what is wrong (or, for a chart too large for
// scene.json, cannot be written).
struct XyChartSceneTests {
    private struct Failure: Error, CustomStringConvertible {
        let description: String
    }

    private func scene(_ source: String, _ width: Double) throws -> Scene {
        guard let model = Merfolk().parse(source).model else { throw Failure(description: "no model") }
        guard let scene = Merfolk().scene(model, TestTextMeasurer(), viewport: Viewport(WidthClass.of(width)), policy: .adaptive).scene else {
            throw Failure(description: "no scene")
        }
        return scene
    }

    /// Every text op, in drawing order.
    private func texts(_ ops: [DrawOp]) -> [DrawOp.Text] {
        var out: [DrawOp.Text] = []
        var stack = Array(ops.reversed())
        while let op = stack.popLast() {
            switch op {
            case .group(let g): stack.append(contentsOf: g.ops.reversed())
            case .text(let t): out.append(t)
            default: break
            }
        }
        return out
    }

    @Test func barValuesOnAVastChartAreLeftOut() throws {
        // The value's size search would start past 9e15, where Mermaid's step-by-one loop never ends.
        for (key, horizontal) in [("width", ""), ("height", " horizontal")] {
            for (size, values) in [("100000000000000000000", 0), ("1e300", 0), ("700", 1)] {
                let source = "---\nconfig:\n  xyChart:\n    \(key): \(size)\n    showDataLabel: true\n---\nxychart-beta\(horizontal)\n  x-axis [a]\n  bar [5]\n"
                let drawn = texts(try scene(source, Double.infinity).ops).filter { $0.color == ColorRef.token(XyChartScene.dataLabel) }.count
                #expect(drawn == values, "\(key) \(size)")
            }
        }
    }
}
