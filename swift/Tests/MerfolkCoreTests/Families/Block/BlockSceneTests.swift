import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../families/block/BlockSceneTest.kt.
// The block diagram scene, where a fixture alone would not say what is wrong.
struct BlockSceneTests {
    private struct Failure: Error, CustomStringConvertible {
        let description: String
    }

    private func scene(_ source: String, _ width: Double?) throws -> Scene {
        guard let model = Merfolk().parse(source).model else { throw Failure(description: "no model") }
        let viewport = width.map { Viewport(WidthClass.of($0)) } ?? Viewport.unbounded
        guard let scene = Merfolk().scene(model, TestTextMeasurer(), viewport: viewport, policy: .adaptive).scene else {
            throw Failure(description: "no scene")
        }
        return scene
    }

    private func centre(_ b: Box) -> Point { Point(b.x + b.width / 2.0, b.y + b.height / 2.0) }

    /// Every link's last piece runs towards its target, from outside the target's box: the arrowhead
    /// points into the block it ends at, never back out of it.
    private func expectLinksPointIn(_ source: String, _ s: Scene, _ label: String) throws {
        guard case .block(let model) = Merfolk().parse(source).model else { throw Failure(description: "\(label): no block model") }
        var byId: [String: SceneElement] = [:]
        for e in s.elements { byId[e.id] = e }
        var links = 0
        for link in model.edges {
            guard let e = byId[link.elementId] else { throw Failure(description: "\(label): no \(link.elementId)") }
            guard let from = byId["block:" + (link.start ?? "")]?.bounds, let to = byId["block:" + (link.end ?? "")]?.bounds else {
                throw Failure(description: "\(label): \(e.id) has no ends")
            }
            guard case .polyline(let line) = e.hitShape, line.points.count >= 2 else { throw Failure(description: "\(label): \(e.id) is no line") }
            let tip = line.points[line.points.count - 1]
            let before = line.points[line.points.count - 2]
            let a = centre(from)
            let b = centre(to)
            let dot = (tip.x - before.x) * (b.x - a.x) + (tip.y - before.y) * (b.y - a.y)
            #expect(dot > 0.0, "\(label): \(e.id) ends from \(before) to \(tip), away from its target")
            let inside = before.x > to.x + 0.5 && before.x < to.x + to.width - 0.5 && before.y > to.y + 0.5 && before.y < to.y + to.height - 0.5
            #expect(!inside, "\(label): \(e.id)'s last piece starts at \(before), inside its target \(to)")
            links += 1
        }
        #expect(links > 0, "\(label)")
    }

    @Test func reflowedLinksPointIntoTheirTargets() throws {
        // A short stadium reflowed right above a taller hexagon: the point halfway between their
        // centres is inside the hexagon, where Mermaid's cut would turn the arrowhead back.
        let source = "block-beta\n  columns 3\n  Frontend[\"Web app\"]:2 Mobile([\"Mobile app\"])\n  space:3\n"
            + "  block:services:3\n    columns 3\n    Gateway{{\"API gateway\"}} Auth[\"Auth\"] Billing[\"Billing\"]\n  end\n"
            + "  Users[(\"Users\")] Orders[(\"Orders\")] Invoices[(\"Invoices\")]\n"
            + "  Frontend --> Gateway\n  Mobile --> Gateway\n  Gateway --> Auth\n  Billing --> Invoices\n"
        for width in [240.0, 320.0, 390.0] {
            let s = try scene(source, width)
            #expect(s.report.adaptations == [Adaptations.reflowColumns], "\(width)")
            try expectLinksPointIn(source, s, "\(width)")
        }
    }

    @Test func aWhiteSpaceLabelTakesNoRoom() throws {
        // Mermaid's HTML label collapses `<p> </p>` to 0 × 0: its arrow down is the polygon
        // `12,0 0,-4 8,-4 8,-12 16,-12 16,-4 24,-4`, 24 by 12, with no text drawn.
        let s = try scene("block-beta\n  a<[\" \"]>(down)\n  b[\" \"] -- \" \" --> c\n", nil)
        guard let a = s.elements.first(where: { $0.id == "block:a" })?.bounds else { throw Failure(description: "no block:a") }
        #expect(abs(a.width - 24.0) < 1e-9, "\(a.width)")
        #expect(abs(a.height - 12.0) < 1e-9, "\(a.height)")
        var texts: [String] = []
        var stack = Array(s.ops.reversed())
        while let op = stack.popLast() {
            switch op {
            case .group(let g): stack.append(contentsOf: g.ops.reversed())
            case .text(let t): texts.append(t.text)
            default: break
            }
        }
        #expect(texts == ["c"])
        #expect(s.elements.first(where: { $0.kind == .edge })?.labelBounds == nil)
    }

    @Test func aReflowedRowGrowsForABlockWhoseIdAnotherTook() throws {
        // `class a, b foo` (with the space) puts a new `b` in the database, so the drawn cylinder `b` is
        // another block than the one its id maps to. Reflowed, it draws taller than its cell, and its
        // own row grows: no block overlaps another.
        let s = try scene(
            "block-beta\ncolumns 6\na[\"alpha alpha\"] b[(\"a tall cylinder here\")] c[\"gamma gamma\"] d[\"delta delta\"]"
                + " e[\"epsilon eps\"] f[\"zeta zeta\"]\nclass a, b foo\n",
            358.0
        )
        #expect(s.report.adaptations == [Adaptations.reflowColumns])
        let blocks = s.elements.filter { $0.kind == .node }
        #expect(blocks.count == 6)
        for p in blocks.indices {
            for q in (p + 1)..<blocks.count {
                let a = blocks[p].bounds
                let b = blocks[q].bounds
                let apart = a.x + a.width <= b.x || b.x + b.width <= a.x || a.y + a.height <= b.y || b.y + b.height <= a.y
                #expect(apart, "\(blocks[p].id) \(a) overlaps \(blocks[q].id) \(b)")
            }
        }
    }

    @Test func aReflowedRowHoldsItsBlocksAsDrawn() throws {
        // A label is drawn wrapped at its shape's width in its cell, onto more lines where the cell is
        // narrower than the label; its row grows to the block as drawn. The parallelogram spanning six
        // columns of a one-column group measured 18 points into the row below from its label on one
        // line; the cylinder wrapped a hair under its label's width measured a line short. And each block
        // keeps to its cell across: the cylinder whose id another took drew 200 points wide in a cell of
        // 120, over its neighbours; the double circle drew 56 points wider than its cell and the
        // parallelogram beside it, stretched to its row, 152 wider than its own; the right block arrow
        // sits 8.4 points right of its centre. A space's row, counted where the blocks are placed but not
        // where their group was sized, put the block after it below its group. A group holding a block
        // spanning seven columns, in a one-column group, grew by the gaps after its parent's column was set
        // and stuck out of it by 24 points; a group holding only spaces drew its label 9.5 points past its
        // cell, into its parent's padding. Blocks in a row share its centre: no two in a row overlap, no
        // block reaches into another row, and every block and group lies inside the padding of the group
        // it is in.
        let sources = [
            "block-beta\n  columns 6\n  block:orders:2\n    columns 1\n"
                + "    events[/\"Every order event waits in this queue for payments\"/]:6\n    payments>\"Payments service\"]:5\n"
                + "    audit((\"Order audits\"))\n    archive((\"Archived orders older than a year, kept for audits\")):6\n  end\n",
            "block-beta\ncolumns 3\nb0{{\"orders orders\"}} b1[(\"inventory queue payments cache\")] b2{\"orders queue\"} b3{\"authentication x queue\"}\n",
            "block-beta\ncolumns 6\na[\"alpha alpha\"] b[(\"a tall cylinder here\")] c[\"gamma gamma\"] d[\"delta delta\"]"
                + " e[\"epsilon eps\"] f[\"zeta zeta\"]\nclass a, b foo\n",
            "block-beta\ncolumns 6\na[\"alpha alpha\"] b[(\"authenticationservice\")] c[\"gamma gamma\"] d[\"delta delta\"]"
                + " e[\"epsilon eps\"] f[\"zeta zeta\"]\nclass a, b foo\n",
            "block-beta\n  columns 3\n  a[\"Square\"] b(\"Round\") c((\"Circle\"))\n  d{\"Diamond\"} e{{\"Hexagon\"}} f([\"Stadium\"])\n"
                + "  g[[\"Subroutine\"]] h[(\"Cylinder\")] i(((\"Double\")))\n  j[/\"Lean right\"/] k[\\\"Lean left\"\\] l[/\"Trapezoid\"\\]\n"
                + "  m[\\\"Inverted\"/] n>\"Odd\"] o<[\"Arrow\"]>(right)\n",
            "block-beta\ncolumns auto\nb0[/\"Customer\"\\]\nspace\nb1<[\"the x Customer\"]>(right)\nb2\n",
            "block-beta\ncolumns 4\na[\"alpha alpha\"] b[\"beta beta\"] c[\"gamma gamma\"] d[\"delta delta\"]\nblock:g\n  space\n"
                + "  e[\"epsilon\"]\nend\nf[\"the zeta zeta zeta zeta\"]\nclass f, e foo\n",
            "block-beta\nblock:g6\ncolumns 1\nA{{\"1\"}} B[/\"iiii\"/] block:g9\nC[\"gateway inventoryservice a\"]:7\nend\nend\n",
            "block-beta\nb3[\"日本語のラベル inventoryreconciliationservice\"]:4 block:g4\nblock:4[\"Users\"]\nspace:3\nend\nend\n",
        ]
        for source in sources {
            for width in [320.0, 358.0] {
                let s = try scene(source, width)
                #expect(s.report.adaptations == [Adaptations.reflowColumns], "\(width) \(source)")
                let blocks = s.elements.filter { $0.kind == .node }
                for p in blocks.indices {
                    for q in (p + 1)..<blocks.count {
                        let a = blocks[p].bounds
                        let b = blocks[q].bounds
                        if abs(centre(a).y - centre(b).y) < 1e-6 {
                            let beside = a.x + a.width <= b.x || b.x + b.width <= a.x
                            #expect(beside, "\(width): \(blocks[p].id) \(a) overlaps \(blocks[q].id) \(b) in its row in \(source)")
                            continue
                        }
                        let apart = a.y + a.height <= b.y || b.y + b.height <= a.y
                        #expect(apart, "\(width): \(blocks[p].id) \(a) reaches into the row of \(blocks[q].id) \(b) in \(source)")
                    }
                }
                // Inside the group's padding, within the wrapping code's point of slack.
                guard case .block(let model) = Merfolk().parse(source).model else { throw Failure(description: "no block model") }
                var byId: [String: SceneElement] = [:]
                for e in s.elements { byId[e.id] = e }
                let inset = BlockScene.padding - LabelWrap.slack
                for group in model.nodes {
                    guard let outer = byId[group.elementId]?.bounds else { continue }
                    for k in group.children {
                        guard let inner = byId[model.nodes[k].elementId]?.bounds else { continue }
                        let inside = inner.x >= outer.x + inset && inner.y >= outer.y + inset
                            && inner.x + inner.width <= outer.x + outer.width - inset
                            && inner.y + inner.height <= outer.y + outer.height - inset
                        #expect(inside, "\(width): \(model.nodes[k].elementId) \(inner) is not inside its group \(group.elementId) \(outer) in \(source)")
                    }
                }
            }
        }
    }

    @Test
    func aReflowedEmptyGroupWidensForItsLabel() throws {
        // A group with nothing in it (lenient mode, or a stream before its first block) has no grid to be
        // as wide as: reflowed, its label's long word drew 252 points wide in a cell of 154, over the
        // block beside it. It widens for its label as a block does.
        let source = "block-beta\nB0[\\\"zeta queue API\"\\]\nblock:g1[\"inventoryreconciliationservice gateway\"]:3\nend\n"
        for width in [320.0, 358.0, 390.0] {
            let s = try scene(source, width)
            #expect(s.report.adaptations == [Adaptations.reflowColumns], "\(width)")
            guard let a = s.elements.first(where: { $0.id == "block:B0" })?.bounds,
                let b = s.elements.first(where: { $0.id == "block:g1" })?.bounds
            else { throw Failure(description: "\(width): no B0 or g1") }
            let apart = a.x + a.width <= b.x || b.x + b.width <= a.x || a.y + a.height <= b.y || b.y + b.height <= a.y
            #expect(apart, "\(width): block:B0 \(a) overlaps block:g1 \(b)")
        }
    }

    @Test
    func aCircleIsHitAsTheCircleItsLinksEndOn() throws {
        // A circle sized by a long label: its link ends on the circle (Mermaid's intersect-circle), and the
        // hit shape is that circle, not its outline polygon, whose chords lie 1.1 inside it here.
        let s = try scene("block-beta\n  columns 1\n  b7((\"a long-word Order iota kappa epsilon Cache a long-word epsilon\"))\n  g[\"delta Payment\"]\n  b7 ==> g\n", nil)
        guard let circle = s.elements.first(where: { $0.id == "block:b7" }), case .ellipse(let hit) = circle.hitShape,
            let edge = s.elements.first(where: { $0.kind == .edge }), case .polyline(let line) = edge.hitShape, let p = line.points.first
        else { throw Failure(description: "no circle hit as an ellipse, or no link") }
        #expect(hit.radiusX == hit.radiusY)
        #expect(abs(hit.centerX - centre(circle.bounds).x) < 1e-9)
        let dx = p.x - hit.centerX
        let dy = p.y - hit.centerY
        #expect(abs((dx * dx + dy * dy).squareRoot() - hit.radiusX) < 1e-9)
        #expect(abs(HitTest.distance(.ellipse(hit), p.x, p.y)) < 1e-9)
    }

    @Test
    func aReflowedSelfLinkKeepsItsLabelOnItsBlock() throws {
        // Reflowed, a link from a block to itself put its label halfway between its two cuts, on the
        // outline: across the block's right side, past the grid, 33.6 points of canvas for nothing.
        let source = "block-beta\n  space\n  b1\n  b2(\"iota\"):2\n  b3[\"Cache\"]\n  b4((\"Payment Customer beta alpha eta delta\"))\n  b5\n"
            + "  b3 -- \"Shipping\" --> b3\n"
        for width in [240.0, 320.0] {
            let s = try scene(source, width)
            #expect(s.report.adaptations == [Adaptations.reflowColumns], "\(width)")
            guard let block = s.elements.first(where: { $0.id == "block:b3" })?.bounds,
                let label = s.elements.first(where: { $0.kind == .edge })?.labelBounds
            else { throw Failure(description: "\(width): no b3 or no link label") }
            #expect(abs(centre(block).x - centre(label).x) < 1e-9, "\(width)")
            #expect(abs(centre(block).y - centre(label).y) < 1e-9, "\(width)")
            var right = 0.0
            for e in s.elements where e.kind != .edge && e.bounds.x + e.bounds.width > right { right = e.bounds.x + e.bounds.width }
            #expect(abs(right + 5.0 - s.width) < 1e-9, "\(width): the canvas is the blocks and its margin")
        }
    }

    @Test
    func aReflowedLinkToABlockAClassListTookRunsToTheBlockDrawn() throws {
        // `class b0, b0 foo` gives b0 a new database block, which no grid places. As authored the links to
        // b0 run to the grid's origin, as Mermaid draws them; reflowed they run to the block drawn as b0,
        // and the self-link's marker no longer widens the canvas by a padding at the left.
        let source = "block-beta\n  columns 3\n  b0[\"x Order\"] b1[\"mu Queue Customer\"]\n  b1 --> b0\n  b0 --> b0\n"
            + "  classDef foo fill:#f96\n  class b0, b0 foo\n"
        let authored = try scene(source, nil)
        guard let loop = authored.elements.first(where: { $0.id == "edge:1-b0-b0" })?.bounds,
            let a0 = authored.elements.first(where: { $0.id == "block:b0" })?.bounds
        else { throw Failure(description: "no b0 or its loop as authored") }
        #expect(abs(a0.x - (loop.x + loop.width)) < 1e-9, "as authored, left of b0")
        let s = try scene(source, 240.0)
        #expect(s.report.adaptations == [Adaptations.reflowColumns])
        guard let b0 = s.elements.first(where: { $0.id == "block:b0" })?.bounds else { throw Failure(description: "no b0") }
        #expect(abs(b0.x - 5.0) < 1e-9)
        for id in ["edge:1-b1-b0", "edge:1-b0-b0"] {
            guard case .polyline(let line) = s.elements.first(where: { $0.id == id })?.hitShape, let tip = line.points.last else {
                throw Failure(description: "no \(id)")
            }
            let inside = tip.x >= b0.x - 4.5 && tip.x <= b0.x + b0.width + 4.5 && tip.y >= b0.y - 4.5 && tip.y <= b0.y + b0.height + 4.5
            #expect(inside, "\(id) ends at \(tip), away from block:b0 \(b0)")
        }
    }
}
