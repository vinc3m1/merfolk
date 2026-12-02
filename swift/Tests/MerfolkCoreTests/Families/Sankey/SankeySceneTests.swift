import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../families/sankey/SankeySceneTest.kt.
// The Sankey diagram scene, where a fixture alone would not say what is wrong.
struct SankeySceneTests {
    private struct Failure: Error, CustomStringConvertible {
        let description: String
    }

    private func result(_ source: String, _ width: Double) throws -> SceneResult {
        guard let model = Merfolk().parse(source).model else { throw Failure(description: "no model") }
        return Merfolk().scene(model, TestTextMeasurer(), viewport: Viewport(WidthClass.of(width)), policy: .adaptive)
    }

    private func scene(_ source: String, _ width: Double) throws -> Scene {
        guard let scene = try result(source, width).scene else { throw Failure(description: "no scene") }
        return scene
    }

    private func texts(_ ops: [DrawOp]) -> [(String, Box)] {
        var out: [(String, Box)] = []
        var stack = Array(ops.reversed())
        while let op = stack.popLast() {
            switch op {
            case .group(let g): stack.append(contentsOf: g.ops.reversed())
            case .text(let t): out.append((t.text, t.box))
            default: break
            }
        }
        return out
    }

    private let energy = "sankey-beta\n"
        + "Agricultural 'waste',Bio-conversion,124.729\nBio-conversion,Liquid,0.597\nBio-conversion,Losses,26.862\n"
        + "Bio-conversion,Solid,280.322\nBio-conversion,Gas,81.144\nBiofuel imports,Liquid,35\nBiomass imports,Solid,35\n"
        + "Coal imports,Coal,11.606\nCoal reserves,Coal,63.965\nCoal,Solid,75.571\nDistrict heating,Industry,10.639\n"
        + "District heating,Heating and cooling - commercial,22.505\nDistrict heating,Heating and cooling - homes,46.184\n"
        + "Electricity grid,Over generation / exports,104.453\nElectricity grid,Heating and cooling - homes,113.726\n"
        + "Electricity grid,H2 conversion,27.14\nGas,Electricity grid,40\n"

    private let budget = "sankey\nSalary,Budget,4000\nFreelance,Budget,1200\nBudget,Housing,1500\nBudget,Food,600\n"
        + "Budget,Transport,300\nBudget,Savings,1800\nBudget,Fun and games,1000\n"

    @Test func fittedLabelsStayApartAndOnTheCanvas() throws {
        for width in [320.0, 360.0, 400.0] {
            let s = try scene(budget, width)
            #expect(s.report.adaptations == [Adaptations.fitChart], "\(width)")
            #expect(s.width <= width + 1e-9, "\(width): \(s.width) wide")
            let boxes = texts(s.ops)
            let e = 1e-9
            for (text, b) in boxes {
                #expect(b.x >= -e && b.y >= -e && b.x + b.width <= s.width + e && b.y + b.height <= s.height + e, "\(width): '\(text)' \(b) off the canvas")
            }
            for i in boxes.indices {
                for j in (i + 1)..<boxes.count {
                    let (ta, a) = boxes[i]
                    let (tb, b) = boxes[j]
                    let apart = a.x + a.width <= b.x + e || b.x + b.width <= a.x + e || a.y + a.height <= b.y + e || b.y + b.height <= a.y + e
                    #expect(apart, "\(width): '\(ta)' \(a) crosses '\(tb)' \(b)")
                }
            }
        }
    }

    @Test func tooManyColumnsStayAsAuthored() throws {
        // Eight columns leave each label less than 40 points at 320: Mermaid's 600, for the view to pan.
        let chain = "sankey\n" + (0..<7).map { "Stage \($0),Stage \($0 + 1),\(10 - $0)" }.joined(separator: "\n") + "\n"
        let s = try scene(chain, 320.0)
        #expect(s.report.adaptations.isEmpty)
        #expect(!s.report.fits)
        #expect(s.report.measureRounds == 1)
        #expect(s.width >= 600.0)
        // Five columns leave 43 points, and `Bio-conversion` is wider: measured again, kept as authored.
        let e = try scene(energy, 320.0)
        #expect(e.report.adaptations.isEmpty)
        #expect(e.report.measureRounds == 2)
    }

    @Test func aLabelPicksItsNodeAndALinkItsLink() throws {
        let s = try scene("sankey\nA,B,10\nA,C,5\n", 1000.0)
        guard let b = s.elements.first(where: { $0.id == "node:B" }), let label = b.labelBounds else { throw Failure(description: "no label") }
        #expect(s.hitTest(label.x + label.width / 2.0, label.y + label.height / 2.0, 0.0) == "node:B")
        guard let link = s.elements.first(where: { $0.id == "link:0" }), case .polyline(let shape) = link.hitShape else {
            throw Failure(description: "no link")
        }
        let mid = shape.points[shape.points.count / 2]
        #expect(s.hitTest(mid.x, mid.y, 0.0) == "link:0")
        // Reading order: A, its links (to B above C), then B and C.
        #expect(s.accessibilityOrder().map { $0.id } == ["node:A", "link:0", "link:1", "node:B", "node:C"])
        #expect(s.elements.first(where: { $0.id == "node:A" })?.accessibilityLabel == "A, 15")
        #expect(s.elements.first(where: { $0.id == "link:1" })?.accessibilityLabel == "A to C, 5")
    }

    @Test func aLinkThatClosesALoopIsLeftOut() throws {
        let r = try result("sankey\nA,B,10\nB,C,5\nC,A,2\nC,C,1\n", 1000.0)
        guard let s = r.scene else { throw Failure(description: "no scene") }
        #expect(s.elements.map { $0.id } == ["node:A", "node:B", "node:C", "link:0", "link:1"])
        #expect(r.diagnostics.map { $0.code.code } == ["MF2681", "MF2681"])
        #expect(r.diagnostics.first?.message == "The link from 'C' to 'A' closes a loop, which Mermaid's layout (d3-sankey) cannot draw; merfolk leaves it out")
        #expect(r.diagnostics.last?.message == "The link from 'C' to itself closes a loop, which Mermaid's layout (d3-sankey) cannot draw; merfolk leaves it out")
    }

    @Test func linksAreGradientsUnlessTheSourceSaysOtherwise() throws {
        func strokes(_ source: String) throws -> [Stroke] {
            var out: [Stroke] = []
            for op in try scene(source, 1000.0).ops {
                guard case .group(let g) = op, g.elementId.hasPrefix("link:"), case .path(let p) = g.ops.first, let stroke = p.stroke else { continue }
                out.append(stroke)
            }
            return out
        }
        let gradient = try strokes("sankey\nA,B,10\n")
        #expect(gradient.count == 1)
        #expect(gradient.first?.gradient?.from == .token("sankeyLink[0]"))
        #expect(gradient.first?.gradient?.to == .token("sankeyLink[1]"))
        let target = try strokes("---\nconfig:\n  sankey:\n    linkColor: target\n---\nsankey\nA,B,10\n")
        #expect(target.first?.gradient == nil)
        #expect(target.first?.color == .token("sankeyLink[1]"))
        let custom = try strokes("---\nconfig:\n  sankey:\n    linkColor: '#ff0000'\n    nodeColors:\n      B: '#00ff00'\n---\nsankey\nA,B,10\n")
        #expect(custom.first?.color == .literal(Rgba(0xff, 0, 0, 128)))
    }

    @Test func colourTextIsDrawnAsABrowserDrawsIt() throws {
        func ops(_ source: String) throws -> ([DrawOp.Rect], [Stroke]) {
            var rects: [DrawOp.Rect] = []
            var strokes: [Stroke] = []
            for op in try scene(source, 1000.0).ops {
                guard case .group(let g) = op, let inner = g.ops.first else { continue }
                if g.elementId.hasPrefix("node:"), case .rect(let r) = inner { rects.append(r) }
                if g.elementId.hasPrefix("link:"), case .path(let p) = inner, let stroke = p.stroke { strokes.append(stroke) }
            }
            return (rects, strokes)
        }
        // CSS names khroma's table lacks are colours a browser paints.
        let (named, tomato) = try ops("---\nconfig:\n  sankey:\n    linkColor: tomato\n    nodeColors:\n      A: steelblue\n---\nsankey\nA,B,10\n")
        #expect(named.first?.fill == .literal(Rgba(70, 130, 180, 0xff)))
        #expect(tomato.count == 1)
        #expect(tomato.first?.color == .literal(Rgba(255, 99, 71, 128)))
        // Text that is not a colour: the node in the text colour and taking no slot, a gradient stop black.
        let (rects, strokes) = try ops("---\nconfig:\n  sankey:\n    nodeColors:\n      A: nope\n---\nsankey\nA,B,10\n")
        #expect(rects.map { $0.fill } == [.token("textColor"), .token("sankeyNode0")])
        #expect(strokes.count == 1)
        #expect(strokes.first?.gradient?.from == .literal(Rgba(0, 0, 0, 128)))
        #expect(strokes.first?.gradient?.to == .token("sankeyLink[0]"))
        // A stroke SVG cannot paint is none.
        let (_, none) = try ops("---\nconfig:\n  sankey:\n    linkColor: nope\n---\nsankey\nA,B,10\n")
        #expect(none.count == 1)
        #expect(none.first?.color == .literal(Rgba(0, 0, 0, 0)))
    }

    @Test func theRelaxationIsChargedAndAWorkBudgetStopsIt() throws {
        // A star: d3 re-sorts the hub's 500 links after each leaf moves, work the links alone do not count.
        var source = "sankey\n"
        for i in 0..<500 { source += "Hub,T" + String(i) + "," + String(i % 7 + 1) + "\n" }
        guard let model = Merfolk().parse(source).model else { throw Failure(description: "no model") }
        let whole = Control()
        #expect(Merfolk().scene(model, TestTextMeasurer(), control: whole).scene != nil)
        #expect(whole.workUsed == Self.wholeStarUnits)
        let cut = Control(workBudget: 100_000)
        #expect(Merfolk().scene(model, TestTextMeasurer(), control: cut).scene == nil)
        #expect(cut.stopReason == .workBudget)
    }

    /// The star's units, the same in Kotlin.
    private static let wholeStarUnits = 1_519_031

    @Test func valuesThatAreNotNumbersStillDraw() throws {
        // Every value 0, NaN or infinite: d3's arithmetic gives no numbers; merfolk lays them out as 0.
        for source in ["sankey\nA,B,0\n", "sankey\nA,B,abc\nB,C,1e400\n"] {
            let s = try scene(source, 1000.0)
            #expect(s.width.isFinite && s.height.isFinite && s.width > 0.0, "\(source)")
            #expect(!s.elements.isEmpty, "\(source)")
        }
    }

    @Test func aLayoutHasNoColumnsUntilItRuns() {
        // Read before `run`, the columns are none in both languages (not an exception in one).
        let layout = SankeyLayout(2, [0], [1], [1.0], .justify, 10.0, 10.0, 0.0, 0.0, 100.0, 100.0)
        #expect(layout.columns.count == 0)
        #expect(layout.run())
        #expect(layout.columns == [[0], [1]])
    }
}
