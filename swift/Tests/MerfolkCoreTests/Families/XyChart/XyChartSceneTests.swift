import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../families/xychart/XyChartSceneTest.kt.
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

    @Test func barValuesOnAVastChartAreDrawnAtTheLargestSize() throws {
        // The value's size search would start past 9e15, where Mermaid's step-by-one loop never ends (the
        // scene leaves such values out); the config's width and height are taken up to 10,000.
        for (key, horizontal) in [("width", ""), ("height", " horizontal")] {
            for (size, values) in [("100000000000000000000", 1), ("1e300", 1), ("700", 1)] {
                let source = "---\nconfig:\n  xyChart:\n    \(key): \(size)\n    showDataLabel: true\n---\nxychart-beta\(horizontal)\n  x-axis [a]\n  bar [5]\n"
                let drawn = texts(try scene(source, Double.infinity).ops).filter { $0.color == ColorRef.token(XyChartScene.dataLabel) }.count
                #expect(drawn == values, "\(key) \(size)")
            }
        }
    }

    @Test func fittedHorizontalValuesStayApart() throws {
        // At 320 and 360 the values 0 to 100 along the top would run into each other; the chart is laid
        // out wider, for the view to scale down.
        let source = "xychart-beta horizontal\n  title \"Downloads by platform\"\n  x-axis [Android, iOS, Web, Desktop]\n"
            + "  y-axis \"Thousands\" 0 --> 100\n  bar \"2025\" [82, 64, 40, 18]\n  line \"2024\" [70 \"70k\", 55 \"55k\", 46 \"46k\", 20 \"20k\"]\n"
        for width in [320.0, 360.0] {
            let s = try scene(source, width)
            #expect(s.report.adaptations == [Adaptations.fitChart], "\(width)")
            #expect(s.width > width && s.width < 700.0, "\(width): laid out at \(s.width)")
            let values = texts(s.ops).filter { t in !t.text.isEmpty && t.text.utf16.count <= 3 && t.text.allSatisfy { $0 >= "0" && $0 <= "9" } }
                .sorted { $0.box.x < $1.box.x }
            #expect(values.count == 11, "\(width): \(values.map { $0.text })")
            var k = 1
            while k < values.count {
                let a = values[k - 1].box
                let b = values[k].box
                #expect(a.x + a.width + 4.0 <= b.x + 1e-9, "\(width): '\(values[k - 1].text)' \(a) and '\(values[k].text)' \(b)")
                k += 1
            }
        }
    }
}
