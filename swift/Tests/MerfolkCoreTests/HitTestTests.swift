import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../HitTestTest.kt.
struct HitTestTests {
    private struct Failure: Error, CustomStringConvertible {
        let description: String
    }

    private func scene(_ source: String) throws -> Scene {
        guard let model = Merfolk().parse(source, mode: .lenient).model else { throw Failure(description: "no model") }
        guard let scene = Merfolk().scene(model, TestTextMeasurer()).scene else { throw Failure(description: "no scene") }
        return scene
    }

    private func element(_ scene: Scene, _ id: String) throws -> SceneElement {
        try #require(scene.elements.first { $0.id == id })
    }

    private func polyline(_ element: SceneElement) throws -> [Point] {
        guard case .polyline(let line) = element.hitShape else { throw Failure(description: "not a polyline") }
        return line.points
    }

    @Test func nodesEdgeLabelsAndEdges() throws {
        let s = try scene("flowchart TD\n  A -->|label| B")
        let a = try element(s, "node:A").bounds
        #expect(s.hitTest(a.x + a.width / 2.0, a.y + a.height / 2.0, 0.0) == "node:A")
        let edge = try element(s, "edge:A->B#0")
        let label = try #require(edge.labelBounds, "no label")
        #expect(s.hitTest(label.x + 1.0, label.y + 1.0, 0.0) == "edge:A->B#0")
        let line = try polyline(edge)
        let start = line[0]
        // The edge starts on A's outline: the node wins.
        #expect(s.hitTest(start.x, start.y, 4.0) == "node:A")
        // Just below A, on the line, outside A's tolerance band.
        #expect(s.hitTest(start.x + 0.5, start.y + 8.0, 4.0) == "edge:A->B#0")
        #expect(s.hitTest(-100.0, -100.0, 10.0) == nil)
        #expect(s.hitTest(s.width - 1.0, 1.0, 0.0) == nil)
    }

    @Test func marksAndInvisibleLinks() throws {
        let s = try scene("flowchart TD\n  A x--o B\n  A x--x C\n  A ~~~ D\n  A ~~~|hidden| E")
        // A mark at each end: the hit shape reaches both ends, past where the line stops.
        let line = try polyline(try element(s, "edge:A->C#0"))
        let a = try element(s, "node:A").bounds
        let c = try element(s, "node:C").bounds
        let first = try #require(line.first)
        let last = try #require(line.last)
        #expect(first.y <= a.y + a.height + 0.001, "starts at A: \(first)")
        #expect(last.y >= c.y - 0.001, "ends at C: \(last)")
        #expect(try element(s, "edge:A->C#0").accessibilityLabel == "A to C, crosses at both ends")
        // An invisible link without a label has no element and draws nothing: nothing to hit or read out.
        #expect(!s.elements.contains { $0.id == "edge:A->D#0" })
        #expect(!s.ops.contains { if case .group(let g) = $0 { return g.elementId == "edge:A->D#0" } else { return false } })
        #expect(s.accessibilityOrder().map(\.id).last == "edge:A->E#0")
        #expect(s.elements.filter { $0.kind == .edge }.count == 3)
        // One with a label is hit only on its label, which is drawn.
        let labelled = try element(s, "edge:A->E#0")
        #expect(try polyline(labelled).isEmpty)
        let label = try #require(labelled.labelBounds, "no label")
        #expect(s.hitTest(label.x + 1.0, label.y + 1.0, 0.0) == "edge:A->E#0")
        #expect(labelled.accessibilityLabel == "A to E, invisible link: hidden")
    }

    @Test func toleranceWidensTheTarget() throws {
        let s = try scene("flowchart TD\n  A")
        let a = try element(s, "node:A").bounds
        let x = a.x + a.width + 3.0
        let y = a.y + a.height / 2.0
        #expect(s.hitTest(x, y, 2.0) == nil)
        #expect(s.hitTest(x, y, 3.5) == "node:A")
        #expect(s.hitTest(x, y, -5.0) == nil)
    }

    @Test func shapesHitTheirOutlineNotTheirBox() throws {
        let s = try scene("flowchart LR\n  r(Round) --- d{Diamond} --- c((Circle))")
        let r = try element(s, "node:r").bounds
        // The very corner of a rounded box is outside its outline.
        #expect(s.hitTest(r.x + 1.0, r.y + 1.0, 0.0) == nil)
        #expect(s.hitTest(r.x + 12.0, r.y + 1.0, 0.0) == "node:r")
        let d = try element(s, "node:d").bounds
        #expect(s.hitTest(d.x + 2.0, d.y + 2.0, 0.0) == nil)
        #expect(s.hitTest(d.x + d.width / 2.0, d.y + 2.0, 0.0) == "node:d")
        let c = try element(s, "node:c").bounds
        #expect(s.hitTest(c.x + 2.0, c.y + 2.0, 0.0) == nil)
        #expect(s.hitTest(c.x + c.width / 2.0, c.y + 1.0, 0.0) == "node:c")
    }

    @Test func everyShapeIsHitAtItsCentre() throws {
        // A short label and one 40 lines tall, which once pushed the odd shape's notch past its centre.
        let tall = Array(repeating: "line", count: 40).joined(separator: "<br>")
        let covered = Set(Self.shapeNames.map { $0 == "ellipse" ? NodeShape.ellipse : NodeShape.forName(Array($0.utf16)) })
        #expect(Set(NodeShape.allCases.map { Optional($0) }) == covered)
        for name in Self.shapeNames {
            for label in ["x", tall] {
                let node = name == "ellipse" ? "A(-\(label)-)" : "A@{ shape: \(name), label: \"\(label)\" }"
                let s = try scene("flowchart TD\n  \(node)")
                let a = try element(s, "node:A").bounds
                #expect(s.hitTest(a.x + a.width / 2.0, a.y + a.height / 2.0, 0.0) == "node:A", "\(name), \(label.utf16.count) characters")
            }
        }
    }

    @Test func anHourglassIsHitAtItsCentreWhereverItIs() throws {
        // Planned for a phone, the hourglass sits at x = 498.137…, where its centre worked out from
        // its bounds is an ulp off the point its triangles meet at (a Swift fuzzer finding): it is hit
        // in its box, not on its outline.
        guard case .flowchart(let model) = Merfolk().parse("flowchart LR\nA1@{ shape: bang, label: bang }\nA2@{ shape: notch-rect, label: notch-rect }\nA3@{ shape: cloud, label: cloud }\nA4@{ shape: hourglass, label: hourglass }\nA5@{ shape: bolt, label: bolt }\nA6@{ shape: brace, label: brace }\n", mode: .lenient).model else {
            throw Failure(description: "no model")
        }
        let phone = Viewport(WidthClass.of(358.0))
        guard let planned = Planner(Theme.neoLite).run(model, TestTextMeasurer(), viewport: phone, policy: .adaptive).planned else {
            throw Failure(description: "no plan")
        }
        let s = SceneBuilder.build(planned, Theme.neoLite)
        for el in s.elements {
            let b = el.bounds
            #expect(s.hitTest(b.x + b.width / 2.0, b.y + b.height / 2.0, 0.0) == el.id)
        }
        guard case .roundedRect = try element(s, "node:A4").hitShape else {
            Issue.record("the hourglass is not hit in its box")
            return
        }
    }

    /// One shape data name per shape (the ellipse has none: it is written `(- -)`).
    private static let shapeNames = [
        "rect", "rounded", "stadium", "diamond", "circle", "subroutine", "cylinder", "doublecircle", "odd", "hexagon",
        "lean-right", "lean-left", "trapezoid", "inv-trapezoid", "ellipse", "datastore", "folder", "bucket", "console",
        "browser", "person", "bang", "cloud", "text", "card", "lin-rect", "sm-circ", "fr-circ", "fork", "hourglass",
        "brace", "brace-r", "braces", "bolt", "doc", "delay", "h-cyl", "lin-cyl", "curv-trap", "div-rect", "tri",
        "win-pane", "f-circ", "notch-pent", "flip-tri", "sl-rect", "docs", "st-rect", "bow-rect", "cross-circ",
        "tag-doc", "tag-rect", "flag", "lin-doc", "state", "choice", "note", "composite", "anchor", "icon",
    ]

    @Test func theNearestEdgeWins() throws {
        let s = try scene("flowchart TD\n  A --> B\n  A --> C")
        let first = try polyline(element(s, "edge:A->B#0"))
        let second = try polyline(element(s, "edge:A->C#0"))
        let p = first[first.count - 2]
        let q = second[second.count - 2]
        #expect(s.hitTest(p.x, p.y, 1.0) == "edge:A->B#0")
        #expect(s.hitTest(q.x, q.y, 1.0) == "edge:A->C#0")
    }

    @Test func distancesAreSigned() {
        let box = HitShape.roundedRect(HitShape.RoundedRect(Box(0.0, 0.0, 10.0, 10.0), 0.0))
        #expect(HitTest.distance(box, 5.0, 5.0) == -5.0)
        #expect(HitTest.distance(box, 12.0, 5.0) == 2.0)
        let circle = HitShape.ellipse(HitShape.Ellipse(0.0, 0.0, 5.0, 5.0))
        #expect(HitTest.distance(circle, 3.0, 4.0) == 0.0)
        let diamond = HitShape.polygon(HitShape.Polygon([Point(0.0, -5.0), Point(5.0, 0.0), Point(0.0, 5.0), Point(-5.0, 0.0)]))
        #expect(HitTest.distance(diamond, 0.0, 0.0) < 0.0)
        #expect(HitTest.distance(diamond, 4.0, 4.0) > 0.0)
        let line = HitShape.polyline(HitShape.Polyline([Point(0.0, 0.0), Point(10.0, 0.0)], 1.0))
        #expect(HitTest.distance(line, 5.0, 3.0) == 2.0)
        #expect(HitTest.distance(line, 15.0, 0.0) == 4.0)
    }

    @Test func clustersComeLastAndTheInnermostWins() throws {
        let s = try scene("flowchart TD\n  subgraph outer\n    subgraph inner\n      a --> b\n    end\n  end\n  b --> c")
        let inner = try element(s, "cluster:inner").bounds
        let outer = try element(s, "cluster:outer").bounds
        let a = try element(s, "node:a").bounds
        // A node inside a cluster wins over the cluster.
        #expect(s.hitTest(a.x + a.width / 2.0, a.y + a.height / 2.0, 0.0) == "node:a")
        // Inside both clusters, away from nodes and edges: the inner one.
        #expect(s.hitTest(inner.x + 2.0, inner.y + 2.0, 0.0) == "cluster:inner")
        // Inside the outer one only.
        #expect(s.hitTest(outer.x + 2.0, outer.y + 2.0, 0.0) == "cluster:outer")
        // Near the inner one's border from outside but inside the outer: inside beats near.
        #expect(s.hitTest(inner.x - 1.0, inner.y + 2.0, 2.0) == "cluster:outer")
        // An edge inside a cluster wins over the cluster.
        let line = try polyline(try element(s, "edge:a->b#0"))
        let mid = line[line.count / 2]
        #expect(s.hitTest(mid.x, mid.y, 1.0) == "edge:a->b#0")
        #expect(s.hitTest(outer.x - 6.0, outer.y - 6.0, 2.0) == nil)
    }

    @Test func aPieLegendRowOverTheSlicesHitsItsSection() throws {
        // The legend in the middle of a pie with no hole: every row lies over a slice, mostly Big's.
        let s = try scene("%%{init: {\"pie\": {\"legendPosition\": \"center\"}}}%%\npie\n  \"Big\" : 9\n  \"Small\" : 1")
        let big = try element(s, "node:Big")
        let small = try element(s, "node:Small")
        let row = try #require(small.labelBounds, "no legend row")
        let cx = row.x + row.width / 2.0
        let cy = row.y + row.height / 2.0
        #expect(HitTest.distance(big.hitShape, cx, cy) < 0.0, "the row is over Big's slice")
        #expect(s.hitTest(cx, cy, 0.0) == "node:Small")
        #expect(s.hitTest(cx, cy, 12.0) == "node:Small")
        // Inside Big's slice, just below the last row: the slice it is inside beats the row it is near.
        #expect(s.hitTest(cx, row.y + row.height + 2.0, 4.0) == "node:Big")
        // Big's own row.
        let bigRow = try #require(big.labelBounds, "no legend row")
        #expect(s.hitTest(bigRow.x + 1.0, bigRow.y + bigRow.height / 2.0, 0.0) == "node:Big")
    }

    @Test func theNearestOfASliceAndALegendRowWins() throws {
        // The legend at the right: a point outside both, nearer the row than the pie.
        let s = try scene("pie\n  \"A\" : 1\n  \"B\" : 1")
        let b = try element(s, "node:B")
        let row = try #require(b.labelBounds, "no legend row")
        let y = row.y + row.height / 2.0
        let x = row.x - 3.0
        let toSlice = HitTest.distance(try element(s, "node:A").hitShape, x, y)
        #expect(toSlice > 3.0, "outside A's slice by more than 3: \(toSlice)")
        #expect(s.hitTest(x, y, toSlice + 1.0) == "node:B")
    }

    @Test func aPointOnABoxSideIsOnIt() throws {
        // A C4 relationship's label starts at its vertical line, x 674; measured from the box's centre
        // (674 + 21.6 − 674 − 21.6) its left side was 2e-14 away, so a tap there missed the label for the
        // line under it of another relationship.
        let label = Box(674.0, 886.7396627565982, 43.2, 15.0)
        #expect(HitTest.distance(.roundedRect(HitShape.RoundedRect(label, 0.0)), 674.0, 900.4896627565984) == 0.0)
        #expect(HitTest.distance(.roundedRect(HitShape.RoundedRect(label, 0.0)), label.x + label.width, 890.0) == 0.0)
        #expect(HitTest.distance(.roundedRect(HitShape.RoundedRect(label, 0.0)), 690.0, label.y + label.height) == 0.0)
        #expect(HitTest.distance(.roundedRect(HitShape.RoundedRect(label, 4.0)), 674.0, 894.0) == 0.0)
        #expect(HitTest.distance(.roundedRect(HitShape.RoundedRect(Box(0.0, 0.0, 10.0, 5.0), 0.0)), 5.0, 2.5) == -2.5)
        // The invariant tests' C4 source (#205 at offset 34): rel:3 and rel:4 run up one line from e4; a tap on
        // that line at rel:4's label is rel:4's (a label before a line).
        let s = try scene(
            "C4Context\n  title epsilon\n  Enterprise_Boundary(b0, \"Login epsilon lambda\") {\n"
                + "  Component(e0, \"lambda delta Login eta Login Queue iota alpha Order\", \"Payment Shipping a long-word\")\n  }\n"
                + "  System(e1, \"kappa Payment\", \"theta Customer\")\n  Boundary(b1, \"Payment beta zeta\") {\n  SystemDb(e2, \"Order\")\n"
                + "  SystemDb(e3, \"kappa Customer\")\n  ContainerDb(e4, \"Queue alpha x\")\n  SystemDb(e5, \"a long-word kappa\")\n  }\n"
                + "  Rel_R(e1, e1, \"gamma Payment x\")\n  Rel_U(e1, e0, \"beta alpha\")\n"
                + "  Rel(e3, e0, \"kappa beta gamma Order delta lambda delta a long-word alpha\")\n"
                + "  Rel_D(e4, e2, \"lambda Login\")\n  Rel_U(e4, e3, \"lambda\")\n"
        )
        let rel = try #require(try element(s, "rel:4").labelBounds)
        #expect(rel.x == 674.0)
        #expect(s.hitTest(rel.x, 900.4896627565984, 0.0) == "rel:4")
    }
}
