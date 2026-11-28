import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../families/quadrant/QuadrantSceneTest.kt.
// The quadrant chart scene, where a fixture alone would not say what is wrong.
struct QuadrantSceneTests {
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

    /// Every text op's box as drawn (a turned op's box turned), with its text.
    private func texts(_ ops: [DrawOp]) -> [(String, Box)] {
        var out: [(String, Box)] = []
        var stack = Array(ops.reversed())
        while let op = stack.popLast() {
            switch op {
            case .group(let g): stack.append(contentsOf: g.ops.reversed())
            case .text(let t):
                let b = t.box
                if t.rotation == nil {
                    out.append((t.text, b))
                } else {
                    let cx = b.x + b.width / 2.0
                    let cy = b.y + b.height / 2.0
                    out.append((t.text, Box(cx - b.height / 2.0, cy - b.width / 2.0, b.height, b.width)))
                }
            default: break
            }
        }
        return out
    }

    @Test func fittedLabelsStayApartAndOnTheCanvas() throws {
        // The y-axis labels wrap and widen their band, so the plot narrows: the other labels wrap
        // again at the narrower plot's room, and the plot grows down to hold the y-axis and quadrant labels.
        let source = "quadrantChart\n  title Reach and engagement of the spring campaign\n"
            + "  x-axis Very low reach of the ads --> Very high reach of the ads\n"
            + "  y-axis Low --> High interest over a long label\n"
            + "  quadrant-1 We should expand right now please\n  quadrant-2 Promote it a bit more\n"
            + "  quadrant-3 Look at it again\n  quadrant-4 May be made better\n"
        for width in [240.0, 280.0, 320.0] {
            let s = try scene(source, width)
            #expect(s.report.adaptations == [Adaptations.fitChart], "\(width)")
            let boxes = texts(s.ops)
            let e = 1e-9
            for (text, b) in boxes {
                #expect(
                    b.x >= -e && b.y >= -e && b.x + b.width <= s.width + e && b.y + b.height <= s.height + e,
                    "\(width): '\(text)' \(b) off the \(s.width) × \(s.height) canvas"
                )
            }
            for i in boxes.indices {
                for j in (i + 1)..<boxes.count {
                    let (ta, a) = boxes[i]
                    let (tb, b) = boxes[j]
                    let apart = a.x + a.width <= b.x + e || b.x + b.width <= a.x + e || a.y + a.height <= b.y + e || b.y + b.height <= a.y + e
                    #expect(apart, "\(width): '\(ta)' \(a) crosses '\(tb)' \(b)")
                }
            }
            // Each quadrant label stays in its quadrant.
            for k in 1...4 {
                var found = false
                for op in s.ops {
                    guard case .group(let g) = op, g.elementId == "quadrant:\(k)" else { continue }
                    var rect: DrawOp.Rect?
                    var label: Box?
                    for inner in g.ops {
                        if case .rect(let r) = inner, rect == nil { rect = r }
                        if case .text(let t) = inner, label == nil { label = t.box }
                    }
                    guard let rect, let label else { throw Failure(description: "\(width): quadrant \(k) has no rect or label") }
                    #expect(
                        label.x >= rect.x - e && label.x + label.width <= rect.x + rect.width + e,
                        "\(width): quadrant \(k) label \(label) outside \(rect.x) to \(rect.x + rect.width)"
                    )
                    found = true
                }
                #expect(found, "\(width): no quadrant \(k)")
            }
        }
    }

    @Test func aPlotTooSmallOrAWordTooWideStaysAsAuthored() throws {
        // At 160 the wrapped y-axis labels would leave a plot under 120 a side; at 240 `Extremely` is
        // wider than its half of the plot. Both keep Mermaid's 500, and the view pans; at 320 it fits.
        let source =
            "quadrantChart\n  x-axis Very low reach --> Extremely high reach\n  y-axis Low engagement of all --> High engagement over a long label\n  quadrant-1 Expand\n"
        // Measured once fitted, (at 240) again at the narrower plot, and once more as authored.
        for (width, rounds) in [(160.0, 2), (240.0, 3)] {
            let s = try scene(source, width)
            #expect(s.report.adaptations.isEmpty, "\(width)")
            #expect(s.width == 500.0, "\(width)")
            #expect(s.height == 500.0, "\(width)")
            #expect(!s.report.fits, "\(width)")
            #expect(s.report.measureRounds == rounds, "\(width)")
        }
        #expect(try scene(source, 320.0).report.adaptations == [Adaptations.fitChart])
    }
}
