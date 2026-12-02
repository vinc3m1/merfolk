// The block diagram's scene: internal. Port changes line by line to BlockScene.kt. Arithmetic and
// sqrt only (tools/check-float-ops.sh).
//
// What Mermaid 12.2.0's block renderer draws (diagrams/block/blockRenderer.ts and renderHelpers.ts,
// MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md): every block of the
// hierarchy but the spaces, in order (a composite before what is in it), each its shape
// (BlockShapes) at the size and place the grid layout gave it (BlockLayout); then each edge whose
// ends have sizes: d3's basis curve from one centre through the point halfway to the other, each end
// cut at its outline by the shape's intersect function (unless an end has none, as a block only the
// database holds), with the marker Mermaid's `pointEnd`, `circleEnd` or `crossEnd` at each end (the
// line stopping 4 short of a point, markerOffsets); its label centred halfway between the centres on
// the edge label background. The canvas is everything drawn and 5 around it, as Mermaid's view box is.
//
// Colours are neo-lite's, as Mermaid's redux themes and the neo look paint a block diagram: blocks
// `mainBkg` with a `nodeBorder` outline 2 wide and the hard shadow, labels `nodeTextColor`;
// composites their palette slot (`bkgColorArray`, `borderColorArray`, by declaration order) with a 1
// wide outline; edges `lineColor`, 2 wide, 3.5 thick (`==`), dotted 2 on 2 (`.-`). A block's
// `classDef` classes and then its `style` apply over these, as Mermaid's compileStyles merges them.
//
// Adaptive, for a bounded width the authored grid does not fit at readable size: every grid is laid
// out at most k columns wide (spans cut to k), for the largest k that fits, down to one column
// (Adaptations.reflowColumns). Each block keeps to its cell, its label wrapped at the cell's width less its
// shape's sides and the cell widened for what still does not fit; the links are routed again
// between the new places, each end cut at its outline towards the other block's centre
// and the link straight between the cuts (its label halfway along), since a reflowed row's halfway
// point can fall inside a block, where Mermaid's cut would turn the end back.

enum BlockScene {
    /// The view box's margin around what is drawn.
    private static let margin = 5.0

    /// Mermaid's padding when `block.padding` is not set.
    static let padding = 8.0

    /// How many times a reflowed grid is laid out again for shapes taller than their rows.
    private static let growRounds = 3

    /// createText's default wrapping width, which edge labels take.
    private static let edgeLabelWidth = 200.0

    private enum Failure: Error {
        case measurer
        case tooDeep
    }

    /// Measures batches with `measurer`; throws `Failure.measurer` when it fails.
    private final class Measure {
        let measurer: any TextMeasurer
        let control: Control
        var rounds = 0

        init(_ measurer: any TextMeasurer, _ control: Control) {
            self.measurer = measurer
            self.control = control
        }

        func all(_ requests: [TextRequest]) throws -> [TextMeasurement] {
            if requests.isEmpty { return [] }
            _ = control.charge(requests.count)
            rounds += 1
            guard let m = Planner.measureOnce(measurer, requests) else { throw Failure.measurer }
            return m
        }
    }

    /// From the start of the earliest block (the root left out) or edge to the end of the latest: an `MF3006`'s range.
    private static func diagramRange(_ model: BlockModel) -> SourceRange {
        var first: SourceRange?
        var last: SourceRange?
        func add(_ r: SourceRange) {
            if first == nil || r.start < (first?.start ?? 0) { first = r }
            if last == nil || r.end > (last?.end ?? 0) { last = r }
        }
        for node in model.nodes.dropFirst() { add(node.range) }
        for e in model.edges { add(e.range) }
        guard let f = first, let l = last else { return SourceRange(start: 0, end: 0, startLine: 1, startColumn: 1, endLine: 1, endColumn: 1) }
        return SourceRange(start: f.start, end: l.end, startLine: f.startLine, startColumn: f.startColumn, endLine: l.endLine, endColumn: l.endColumn)
    }

    static func scene(
        _ model: BlockModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, _ viewport: Viewport, _ policy: LayoutPolicy
    ) -> SceneResult {
        var fallback = false
        var built: Scene?
        do {
            built = try build(model, Measure(measurer, control), theme, control, viewport, policy, false)
        } catch Failure.tooDeep {
            return SceneResult(nil, [tooDeep()])
        } catch {
            fallback = true
        }
        if fallback && control.stopReason == nil {
            do {
                built = try build(model, Measure(TestTextMeasurer(), control), theme, control, viewport, policy, true)
            } catch Failure.tooDeep {
                return SceneResult(nil, [tooDeep()])
            } catch {
                return SceneResult(nil, [Merfolk.tooLargeToLayOutDiagnostic(diagramRange(model))])
            }
        }
        guard control.stopReason == nil, let scene = built else { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        return SceneResult(scene, [])
    }

    private static func tooDeep() -> Diagnostic {
        Diagnostic(
            code: .tooLargeToLayOut, severity: .error,
            message: "The block diagram's nesting makes Mermaid's sizing run more than \(BlockLayout.maxPasses) passes; it is too large to lay out",
            range: SourceRange(start: 0, end: 0, startLine: 1, startColumn: 1, endLine: 1, endColumn: 1)
        )
    }

    /// The database's index for each id (Mermaid's getBlock), by UTF-16 units.
    private static func byId(_ model: BlockModel) -> [[UInt16]?: Int] {
        var out: [[UInt16]?: Int] = [:] // lookup only, never iterated
        for i in model.database where i >= 0 && i < model.nodes.count {
            let key = model.nodes[i].id.map { Array($0.utf16) }
            if out[key] == nil { out[key] = i }
        }
        return out
    }

    private static func indexOf(_ ids: [[UInt16]?: Int], _ id: String?) -> Int { ids[id.map { Array($0.utf16) }] ?? -1 }

    /// The element ids of `model`'s scene in its table's order: the blocks drawn, in Mermaid's order, then the edges drawn.
    static func elementIds(_ model: BlockModel) -> [String] {
        let order = BlockLayout.preorder(model)
        let mapped = BlockLayout.mapped(model)
        let ids = byId(model)
        var out: [String] = []
        var sized = [Bool](repeating: false, count: model.nodes.count)
        if !sized.isEmpty { sized[0] = true }
        for i in order {
            let m = mapped[i]
            if m >= 0 && m < sized.count { sized[m] = true }
            sized[i] = true
            if shown(model, mapped, i) { out.append(model.nodes[i].elementId) }
        }
        for e in model.edges {
            if e.start == nil || e.end == nil { continue }
            let s = indexOf(ids, e.start)
            let t = indexOf(ids, e.end)
            if s >= 0 && t >= 0 && sized[s] && sized[t] { out.append(e.elementId) }
        }
        return out
    }

    /// Whether hierarchy block `i` is drawn: insertBlockPositioned skips one whose database block is a space.
    private static func shown(_ model: BlockModel, _ mapped: [Int], _ i: Int) -> Bool {
        guard i >= 0 && i < mapped.count else { return false }
        let m = mapped[i]
        if m < 0 || m >= model.nodes.count { return false }
        return model.nodes[m].type != .space
    }

    /// The declarations a block is drawn with: its classes' styles in order, then its own `style`.
    /// Each class's declarations: its first classDef's.
    private static func classStyles(_ model: BlockModel) -> ClassStyleCache {
        ClassStyleCache { name in ElementStyles.resolve(model.classDef(name)?.styles ?? []) }
    }

    /// A block's style: its classes' declarations (`classes`), then its own.
    private static func styleOf(_ node: BlockNode, _ classes: ClassStyleCache) -> ResolvedStyle {
        var style = ResolvedStyle.none
        if let names = node.classes {
            for c in names { style = ElementStyles.merge(style, classes.of(c)) }
        }
        if let styles = node.styles { style = ElementStyles.merge(style, ElementStyles.resolve(styles)) }
        return style
    }

    /// A block's label as drawn: `<br>` as a line break, nothing for none.
    private static func labelText(_ node: BlockNode) -> String { MermaidLexing.breakLines(node.label ?? "") }

    /// Whether a label is HTML's white space only (space, tab, line feed, form feed, carriage return),
    /// which Mermaid's HTML label collapses to a box of 0 × 0: such a label is no label.
    private static func blank(_ s: String) -> Bool {
        for c in s.utf16 where c != 0x20 && c != 0x09 && c != 0x0A && c != 0x0C && c != 0x0D { return false }
        return true
    }

    private static func request(_ text: String, _ style: ResolvedStyle, _ fontSize: Double, _ maxWidth: Double) -> TextRequest {
        let weight = style.fontWeight ?? 400
        return TextRequest(
            text, size: style.fontSize ?? fontSize, maxWidth: maxWidth, weight: weight,
            spans: Planner.labelSpans(text, [], weight, style.italic == true)
        )
    }

    /// Everything the scene needs that does not depend on the layout: styles, labels and natural sizes.
    private struct Prepared {
        let order: [Int]
        let styles: [ResolvedStyle]
        let requests: [TextRequest?]
        let labels: [TextMeasurement?]
        let naturalWidth: [Double]
        let naturalHeight: [Double]
        let edgeRequests: [TextRequest?]
        let edgeLabels: [TextMeasurement?]
    }

    private static func prepare(
        _ model: BlockModel, _ measure: Measure, _ fontSize: Double, _ padding: Double, _ sources: SourceFilter
    ) throws -> Prepared {
        let n = model.nodes.count
        let order = BlockLayout.preorder(model)
        let mapped = BlockLayout.mapped(model)
        var styles = [ResolvedStyle](repeating: .none, count: n)
        var requests = [TextRequest?](repeating: nil, count: n)
        var batch: [TextRequest] = []
        var slot = [Int](repeating: -1, count: n)
        let classes = classStyles(model)
        for i in order {
            let node = model.nodes[i]
            styles[i] = sources.style(styleOf(node, classes))
            if !shown(model, mapped, i) { continue }
            let text = labelText(node)
            if text.isEmpty || blank(node.label ?? "") { continue }
            let r = request(text, styles[i], fontSize, Double.infinity)
            requests[i] = r
            slot[i] = batch.count
            batch.append(r)
        }
        var edgeRequests = [TextRequest?](repeating: nil, count: model.edges.count)
        var edgeSlot = [Int](repeating: -1, count: model.edges.count)
        for (k, e) in model.edges.enumerated() {
            let text = MermaidLexing.breakLines(e.label)
            if text.isEmpty || blank(e.label) { continue }
            let r = TextRequest(text, size: fontSize, maxWidth: edgeLabelWidth)
            edgeRequests[k] = r
            edgeSlot[k] = batch.count
            batch.append(r)
        }
        let measured = try measure.all(batch)
        var labels = [TextMeasurement?](repeating: nil, count: n)
        var naturalWidth = [Double](repeating: 0.0, count: n)
        var naturalHeight = [Double](repeating: 0.0, count: n)
        for i in order {
            let node = model.nodes[i]
            if slot[i] >= 0 && slot[i] < measured.count { labels[i] = measured[slot[i]] }
            if node.type == .space {
                naturalWidth[i] = 1.0
                naturalHeight[i] = 1.0
                continue
            }
            let l = labels[i]
            let size = BlockShapes.natural(node.type, l?.width ?? 0.0, l?.height ?? 0.0, padding, node.directions, node.widthInColumns ?? 1.0)
            naturalWidth[i] = size.0
            naturalHeight[i] = size.1
        }
        var edgeLabels = [TextMeasurement?](repeating: nil, count: model.edges.count)
        for k in model.edges.indices where edgeSlot[k] >= 0 && edgeSlot[k] < measured.count { edgeLabels[k] = measured[edgeSlot[k]] }
        return Prepared(
            order: order, styles: styles, requests: requests, labels: labels, naturalWidth: naturalWidth, naturalHeight: naturalHeight,
            edgeRequests: edgeRequests, edgeLabels: edgeLabels
        )
    }

    private static func build(
        _ model: BlockModel, _ measure: Measure, _ theme: Theme, _ control: Control, _ viewport: Viewport, _ policy: LayoutPolicy,
        _ fallback: Bool
    ) throws -> Scene? {
        let fontSize = theme.metrics.fontSize
        let padding = model.padding ?? BlockScene.padding
        let budget = viewport.budget(fontSize)
        let adaptive = policy == .adaptive && budget != Double.infinity
        let source = theme.sources.overrides(sourceTheme(model))
        var light = theme.light
        var dark = theme.dark
        if !source.isEmpty {
            light = ThemeResolver.forScene(false, source, control).palette(theme.light)
            dark = ThemeResolver.forScene(true, source, control).palette(theme.dark)
        }
        if !control.charge(model.nodes.count + model.edges.count + 1) { return nil }
        let prepared = try prepare(model, measure, fontSize, padding, theme.sources)
        if control.stopReason != nil { return nil }
        guard var drawing = try draw(model, prepared, measure, theme, padding, 0, control) else { return nil }
        var adaptations: [String] = []
        var layouts = 1
        if adaptive && drawing.width > budget {
            // The widest grid that fits: every grid at most k columns wide, the largest k below the widest
            // that fits found by halving (a grid's width grows with k), else one column.
            var lo = 1
            var hi = widestGrid(model) - 1
            var best: Drawing?
            var one: Drawing?
            while lo <= hi {
                let k = (lo + hi) / 2
                guard let reflowed = try draw(model, prepared, measure, theme, padding, k, control) else { return nil }
                layouts += 1
                if k == 1 { one = reflowed }
                if reflowed.width <= budget {
                    best = reflowed
                    lo = k + 1
                } else {
                    hi = k - 1
                }
            }
            if layouts > 1 {
                if let chosen = best ?? one {
                    drawing = chosen
                } else {
                    guard let reflowed = try draw(model, prepared, measure, theme, padding, 1, control) else { return nil }
                    layouts += 1
                    drawing = reflowed
                }
                adaptations.append(Adaptations.reflowColumns)
            }
        }
        let widthClass = policy == .adaptive ? viewport.widthClass : WidthClass.unbounded
        let fits = !viewport.widthClass.isBounded || drawing.width <= budget
        let fitScale = viewport.widthClass.isBounded && drawing.width > viewport.widthClass.floor ? viewport.widthClass.floor / drawing.width : 1.0
        let report = AdaptationReport(
            adaptations, fallback, policy, widthClass, nil, nil, 0, fits, fontSize * fitScale, measure.rounds, layouts, .none
        )
        return Scene(drawing.width, drawing.height, light, dark, drawing.ops, drawing.elements, report, sourceTheme: source)
    }

    /// The source's `themeVariables` as theme overrides.
    private static func sourceTheme(_ model: BlockModel) -> [ThemeOverride] {
        model.themeVariables.map { ThemeOverride($0.name, $0.value, range: $0.range) }
    }

    /// The most columns any grid has as written: its `columns`, or all its blocks' spans on one row.
    private static func widestGrid(_ model: BlockModel) -> Int {
        var widest = 1.0
        for node in model.nodes {
            if node.children.isEmpty { continue }
            var c = node.columns ?? -1.0
            if c <= 0.0 {
                c = 0.0
                for k in node.children where k >= 0 && k < model.nodes.count {
                    var s = model.nodes[k].widthInColumns ?? 1.0
                    if s < 1.0 { s = 1.0 }
                    c += s
                }
            }
            if c > widest { widest = c }
        }
        if widest > BlockLayout.maxColumns { widest = BlockLayout.maxColumns }
        // parity: widest is from 1 to maxColumns.
        return Int(widest)
    }

    private struct Drawing {
        let width: Double
        let height: Double
        let ops: [DrawOp]
        let elements: [SceneElement]
    }

    /// One block as drawn: its geometry, centre, label and box, before the canvas is moved.
    private struct Shown {
        let node: Int
        let geometry: BlockGeometry
        let cx: Double
        let cy: Double
        let request: TextRequest?
        let label: TextMeasurement?
        let box: (Double, Double, Double, Double)
    }

    /// Each block's label as drawn (`requests`, `labels`, by node index): wrapped at its shape's width
    /// in a layout (`at`, infinite for as measured). Kept across the reflow's layouts, so a label is
    /// measured again only at a width it was not last measured at. A label whose block the reflow
    /// widened is wrapped at no more than it was then (`limit`), so the block keeps to its wider cell.
    private struct Wrapped {
        var at: [Double]
        var limit: [Double]
        var requests: [TextRequest?]
        var labels: [TextMeasurement?]

        init(_ prepared: Prepared) {
            at = [Double](repeating: Double.infinity, count: prepared.labels.count)
            limit = [Double](repeating: Double.infinity, count: prepared.labels.count)
            requests = prepared.requests
            labels = prepared.labels
        }
    }

    /// Wraps each label in `wrapped` at its shape's width in `laid`, as Mermaid draws a label at the
    /// layout's size (most fit as measured), measuring those at a new width in one batch; `reflowed`, at
    /// the width that keeps its shape to its cell (`BlockShapes.fitWidth`, `padding` the block padding).
    private static func wrap(
        _ model: BlockModel, _ prepared: Prepared, _ laid: BlockLaidOut, _ wrapped: inout Wrapped, _ measure: Measure,
        _ padding: Double, _ reflowed: Bool
    ) throws {
        var again: [TextRequest] = []
        var againOf: [Int] = []
        for i in prepared.order {
            guard let r = prepared.requests[i], let l = prepared.labels[i] else { continue }
            let node = model.nodes[i]
            let w = laid.sized[i] ? laid.width[i] : 0.0
            let h = laid.sized[i] ? laid.height[i] : 0.0
            var at = reflowed ? BlockShapes.fitWidth(node.type, w, l.height, padding) : BlockShapes.wrapWidth(node.type, w, h)
            if at > wrapped.limit[i] { at = wrapped.limit[i] }
            // A shape's width less its sides can come out a rounding error under the label it was sized
            // from (a cylinder's 263.4 − 24 is 239.39999…): within the wrapping code's slack it still fits.
            if at + LabelWrap.slack >= l.width { at = Double.infinity }
            if at == wrapped.at[i] { continue }
            wrapped.at[i] = at
            if at == Double.infinity {
                wrapped.requests[i] = r
                wrapped.labels[i] = l
            } else {
                againOf.append(i)
                again.append(TextRequest(r.text, size: r.size, maxWidth: at, weight: r.weight, spans: r.spans))
            }
        }
        let remeasured = try measure.all(again)
        for k in again.indices where k < remeasured.count {
            wrapped.requests[againOf[k]] = again[k]
            wrapped.labels[againOf[k]] = remeasured[k]
        }
    }

    /// `geo` with its `label` as drawn, relative to the block's centre: left, top, right and bottom.
    private static func drawnBox(_ geo: BlockGeometry, _ label: TextMeasurement?) -> (Double, Double, Double, Double) {
        var x0 = geo.minX
        var y0 = geo.minY
        var x1 = geo.maxX
        var y1 = geo.maxY
        if let label {
            let l = geo.labelX - label.width / 2.0
            let t = geo.labelY - label.height / 2.0
            if l < x0 { x0 = l }
            if t < y0 { y0 = t }
            if l + label.width > x1 { x1 = l + label.width }
            if t + label.height > y1 { y1 = t + label.height }
        }
        return (x0, y0, x1, y1)
    }

    /// One edge as drawn: its ends, markers and label place.
    private struct Routed {
        let edge: Int
        let from: Point
        let to: Point
        let midX: Double
        let midY: Double
    }

    /// The scene's ops and elements for the layout with every grid at most `cap` columns (0: as written).
    private static func draw(
        _ model: BlockModel, _ prepared: Prepared, _ measure: Measure, _ theme: Theme, _ padding: Double, _ cap: Int, _ control: Control
    ) throws -> Drawing? {
        let g = theme.geometry
        let order = prepared.order
        // Reflowed, each block keeps to its cell: its label wraps at the cell's width less the shape's
        // sides, and a block drawn wider or taller than its cell all the same (a word wider than its wrap
        // width, a circle or diamond sized by its label, a stretched cylinder, a label that wraps onto
        // more lines in a cell narrower than it, a block whose id another took) is laid out again at
        // least as wide and tall as drawn, its grid's columns widened and its row grown (sizes only grow
        // and a widened block's label keeps its wrap width, so a few rounds settle it). Each block is
        // measured as it is drawn, its label with it. The least sizes are by hierarchy block, as the
        // layout's sizes are: the natural sizes go on the database's block for each id, which is another
        // block when a `class a, b` or a space's cell took the id.
        let reflowed = cap != 0
        var leastWidth: [Double]?
        var leastHeight: [Double]?
        var laid: BlockLaidOut
        var wrapped = Wrapped(prepared)
        var round = 0
        while true {
            guard
                let next = BlockLayout.layout(
                    model, order, prepared.naturalWidth, prepared.naturalHeight, leastWidth, leastHeight, padding, cap, control
                )
            else {
                if control.stopReason != nil { return nil }
                throw Failure.tooDeep
            }
            laid = next
            if !reflowed || round == growRounds { break }
            round += 1
            try wrap(model, prepared, laid, &wrapped, measure, padding, true)
            var wider: [Double]?
            var taller: [Double]?
            for i in order {
                if !laid.sized[i] || !shown(model, laid.mapped, i) { continue }
                let node = model.nodes[i]
                let l = wrapped.labels[i]
                let geo = BlockShapes.geometry(
                    node.type, l?.width ?? 0.0, l?.height ?? 0.0, laid.width[i], laid.height[i], padding, node.directions,
                    node.widthInColumns ?? 1.0, true, true
                )
                let box = drawnBox(geo, l)
                let drawnHeight = box.3 - box.1
                if drawnHeight > laid.height[i] && drawnHeight > (leastHeight?[i] ?? 0.0) {
                    if taller == nil { taller = leastHeight ?? [Double](repeating: 0.0, count: model.nodes.count) }
                    taller?[i] = drawnHeight
                }
                // Across, as much as the cell must hold on each side of the block's centre, as a right block arrow
                // sits a quarter of its height off it; a composite is as wide as its grid, its label wrapped at that
                // width, but one holding nothing has no grid and widens for a word of its label as a block does.
                // Within the wrapping code's slack a block fits its cell (a label kept as measured within it, a shape
                // a rounding error over, Mermaid's diamond half a point off its centre).
                let drawnWidth = 2.0 * (-box.0 > box.2 ? -box.0 : box.2)
                let grid = node.type == .composite && !node.children.isEmpty
                if !grid && drawnWidth > laid.width[i] + LabelWrap.slack && drawnWidth > (leastWidth?[i] ?? 0.0) {
                    if wider == nil { wider = leastWidth ?? [Double](repeating: 0.0, count: model.nodes.count) }
                    wider?[i] = drawnWidth
                    wrapped.limit[i] = wrapped.at[i]
                }
            }
            if wider == nil && taller == nil { break }
            if let wider { leastWidth = wider }
            if let taller { leastHeight = taller }
        }
        let ids = byId(model)
        try wrap(model, prepared, laid, &wrapped, measure, padding, reflowed)
        var shownList: [Shown] = []
        var geometryOf = [BlockGeometry?](repeating: nil, count: model.nodes.count)
        var minX = Double.infinity
        var minY = Double.infinity
        var maxX = -Double.infinity
        var maxY = -Double.infinity
        for i in order {
            if !control.charge(1) { return nil }
            if !shown(model, laid.mapped, i) { continue }
            let node = model.nodes[i]
            let request = wrapped.requests[i]
            let label = wrapped.labels[i]
            let w = laid.sized[i] ? laid.width[i] : 0.0
            let h = laid.sized[i] ? laid.height[i] : 0.0
            let cx = laid.sized[i] ? laid.x[i] : 0.0
            let cy = laid.sized[i] ? laid.y[i] : 0.0
            let lw = label?.width ?? 0.0
            let lh = label?.height ?? 0.0
            let geo = BlockShapes.geometry(node.type, lw, lh, w, h, padding, node.directions, node.widthInColumns ?? 1.0, true, cap != 0)
            geometryOf[i] = geo
            var bx0 = cx + geo.minX
            var by0 = cy + geo.minY
            var bx1 = cx + geo.maxX
            var by1 = cy + geo.maxY
            if label != nil {
                let l = cx + geo.labelX - lw / 2.0
                let t = cy + geo.labelY - lh / 2.0
                if l < bx0 { bx0 = l }
                if t < by0 { by0 = t }
                if l + lw > bx1 { bx1 = l + lw }
                if t + lh > by1 { by1 = t + lh }
            }
            if bx0 < minX { minX = bx0 }
            if by0 < minY { minY = by0 }
            if bx1 > maxX { maxX = bx1 }
            if by1 > maxY { maxY = by1 }
            shownList.append(Shown(node: i, geometry: geo, cx: cx, cy: cy, request: request, label: label, box: (bx0, by0, bx1, by1)))
        }
        // Reflowed, a link to a block whose id a `class a, b` statement gave a new database block runs to the
        // block drawn with that id. Mermaid draws it to the database's block, which no grid places: it stays at
        // the point the grid is laid out from, a padding off the reflowed grid's corner.
        var drawnAs = Array(0..<model.nodes.count)
        if reflowed {
            var placed = [Bool](repeating: false, count: model.nodes.count)
            for i in order { placed[i] = true }
            for i in order {
                let m = laid.mapped[i]
                if m >= 0 && !placed[m] && drawnAs[m] == m && shown(model, laid.mapped, i) { drawnAs[m] = i }
            }
        }
        // The edges: a basis curve between the centres, cut at each end's outline when both ends have one.
        var routed: [Routed] = []
        for (k, e) in model.edges.enumerated() {
            if !control.charge(1) { return nil }
            // `if (edge.start && edge.end)`: a link from a chain's block with no id is not drawn.
            if e.start == nil || e.end == nil { continue }
            let s0 = indexOf(ids, e.start)
            let t0 = indexOf(ids, e.end)
            if s0 < 0 || t0 < 0 || !laid.sized[s0] || !laid.sized[t0] { continue }
            let s = drawnAs[s0]
            let t = drawnAs[t0]
            let sx = laid.x[s]
            let sy = laid.y[s]
            let ex = laid.x[t]
            let ey = laid.y[t]
            var mid = Point(sx + (ex - sx) / 2.0, sy + (ey - sy) / 2.0)
            var from = Point(sx, sy)
            var to = Point(ex, ey)
            if let tail = geometryOf[s], let head = geometryOf[t] {
                // A link from a block to itself is routed as Mermaid routes it, reflowed too: both ends at one
                // point of the outline and the label at the block's centre (halfway between the cuts would put
                // the label across the outline, past the grid, and widen the canvas for it).
                if cap == 0 || s == t {
                    from = BlockShapes.intersect(tail.intersect, sx, sy, mid)
                    to = BlockShapes.intersect(head.intersect, ex, ey, mid)
                } else {
                    // Reflowed rows differ in height, so the halfway point often falls inside a block, and
                    // Mermaid's cut there would turn the end back past it. Each end is cut towards the other
                    // block's centre instead, and the link runs straight between the cuts.
                    from = BlockShapes.intersect(tail.intersect, sx, sy, Point(ex, ey))
                    to = BlockShapes.intersect(head.intersect, ex, ey, Point(sx, sy))
                    mid = Point(from.x + (to.x - from.x) / 2.0, from.y + (to.y - from.y) / 2.0)
                }
            }
            routed.append(Routed(edge: k, from: from, to: to, midX: mid.x, midY: mid.y))
            var pts: [Point] = []
            _ = edgeOps(e, from, mid, to, g, &pts)
            for q in pts {
                if q.x < minX { minX = q.x }
                if q.y < minY { minY = q.y }
                if q.x > maxX { maxX = q.x }
                if q.y > maxY { maxY = q.y }
            }
            if let l = prepared.edgeLabels[k] {
                let lx = mid.x - l.width / 2.0
                let ly = mid.y - l.height / 2.0
                if lx < minX { minX = lx }
                if ly < minY { minY = ly }
                if lx + l.width > maxX { maxX = lx + l.width }
                if ly + l.height > maxY { maxY = ly + l.height }
            }
        }
        if minX > maxX {
            minX = 0.0
            minY = 0.0
            maxX = 0.0
            maxY = 0.0
        }
        let dx = margin - minX
        let dy = margin - minY
        let width = maxX - minX + 2.0 * margin
        let height = maxY - minY + 2.0 * margin
        return emit(model, prepared, shownList, routed, dx, dy, width, height, theme)
    }

    private static func edgeStroke(_ e: BlockEdge, _ g: ThemeGeometry) -> Stroke {
        Stroke(.token(Tokens.lineColor), e.thick ? g.thickStrokeWidth : g.strokeWidth, e.dotted ? [g.dottedDash, g.dottedGap] : [])
    }

    private static func startMarker(_ a: BlockArrow) -> MarkerKind? {
        switch a {
        case .point: return .point
        case .cross: return .cross
        case .circle: return .circle
        default: return nil
        }
    }

    private static func endMarker(_ a: BlockArrow) -> MarkerKind? { startMarker(a) }

    /// An edge's ops from `from` to `to`, `points` getting what is drawn. Mermaid's path is d3's
    /// curveBasis through `from`, `mid` (halfway between the centres) and `to`, each end moved back by
    /// its marker's line offset: a straight line when the three are in a row, a bend where the end on a
    /// cylinder moved off the centre line, and out towards the centre and back for a link from a block
    /// to itself.
    private static func edgeOps(_ e: BlockEdge, _ from: Point, _ mid: Point, _ to: Point, _ g: ThemeGeometry, _ points: inout [Point]) -> [DrawOp] {
        let stroke = edgeStroke(e, g)
        let background = ColorRef.token(Tokens.background)
        let start = startMarker(e.arrowStart)
        let end = endMarker(e.arrowEnd)
        if (mid.x == from.x && mid.y == from.y) || (mid.x == to.x && mid.y == to.y) {
            return SceneMarkers.line([from, to], stroke, start: start, end: end, background: background, bounds: &points)
        }
        var ops: [DrawOp] = []
        var a = from
        var c = to
        var startPlaced: PlacedMarker?
        var endPlaced: PlacedMarker?
        if let start {
            let u = SceneMarkers.unit(mid.x - from.x, mid.y - from.y)
            let placed = SceneMarkers.place(start, from.x, from.y, -u.x, -u.y, line: stroke.color, background: background, lineWidth: stroke.width)
            startPlaced = placed
            a = placed.lineEnd
        }
        if let end {
            let u = SceneMarkers.unit(to.x - mid.x, to.y - mid.y)
            let placed = SceneMarkers.place(end, to.x, to.y, u.x, u.y, line: stroke.color, background: background, lineWidth: stroke.width)
            endPlaced = placed
            c = placed.lineEnd
        }
        let b = mid
        let commands: [PathCommand] = [
            .moveTo(x: a.x, y: a.y),
            .lineTo(x: (5.0 * a.x + b.x) / 6.0, y: (5.0 * a.y + b.y) / 6.0),
            .cubicTo(
                x1: (2.0 * a.x + b.x) / 3.0, y1: (2.0 * a.y + b.y) / 3.0, x2: (a.x + 2.0 * b.x) / 3.0, y2: (a.y + 2.0 * b.y) / 3.0,
                x: (a.x + 4.0 * b.x + c.x) / 6.0, y: (a.y + 4.0 * b.y + c.y) / 6.0
            ),
            .cubicTo(
                x1: (2.0 * b.x + c.x) / 3.0, y1: (2.0 * b.y + c.y) / 3.0, x2: (b.x + 2.0 * c.x) / 3.0, y2: (b.y + 2.0 * c.y) / 3.0,
                x: (b.x + 5.0 * c.x) / 6.0, y: (b.y + 5.0 * c.y) / 6.0
            ),
            .lineTo(x: c.x, y: c.y),
        ]
        ops.append(.path(DrawOp.Path(commands, nil, stroke)))
        points.append(contentsOf: curvePoints(a, b, c))
        for m in [startPlaced, endPlaced] {
            guard let m else { continue }
            ops.append(contentsOf: m.ops)
            points.append(contentsOf: m.points)
        }
        return ops
    }

    /// Points on the basis curve through `a`, `b` and `c`: its ends and where its pieces meet, for hits and bounds.
    private static func curvePoints(_ a: Point, _ b: Point, _ c: Point) -> [Point] {
        [
            a,
            Point((5.0 * a.x + b.x) / 6.0, (5.0 * a.y + b.y) / 6.0),
            Point((a.x + 4.0 * b.x + c.x) / 6.0, (a.y + 4.0 * b.y + c.y) / 6.0),
            Point((b.x + 5.0 * c.x) / 6.0, (b.y + 5.0 * c.y) / 6.0),
            c,
        ]
    }

    /// The ops and elements, moved by (`dx`, `dy`) onto the canvas.
    private static func emit(
        _ model: BlockModel, _ prepared: Prepared, _ shownList: [Shown], _ routed: [Routed], _ dx: Double, _ dy: Double, _ width: Double,
        _ height: Double, _ theme: Theme
    ) -> Drawing {
        let g = theme.geometry
        let shadow = ColorRef.token(Tokens.shadowColor)
        var ops: [DrawOp] = []
        var elements: [SceneElement] = []
        // The composite each block is drawn in, for the element's parent: only when the block lies inside it,
        // as Mermaid's grid can push a block out of its composite (a span wider than the columns).
        var boxOf = [Box?](repeating: nil, count: model.nodes.count)
        for s in shownList { boxOf[s.node] = Box(s.box.0 + dx, s.box.1 + dy, s.box.2 - s.box.0, s.box.3 - s.box.1) }
        var parent = [String?](repeating: nil, count: model.nodes.count)
        for s in shownList {
            let node = model.nodes[s.node]
            if node.type != .composite { continue }
            guard let outer = boxOf[s.node] else { continue }
            for c in node.children where c >= 0 && c < parent.count {
                guard let b = boxOf[c] else { continue }
                if b.x >= outer.x && b.y >= outer.y && b.x + b.width <= outer.x + outer.width && b.y + b.height <= outer.y + outer.height {
                    parent[c] = node.elementId
                }
            }
        }
        var labelOf: [[UInt16]?: String] = [:] // lookup only, never iterated
        for s in shownList {
            let node = model.nodes[s.node]
            let style = prepared.styles[s.node]
            let composite = node.type == .composite
            let slot = node.colorIndex
            let fillToken = composite && slot != nil ? Tokens.clusterFill((slot ?? 0) % Tokens.clusterSlots) : Tokens.mainBkg
            let strokeToken = composite && slot != nil ? Tokens.clusterBorder((slot ?? 0) % Tokens.clusterSlots) : Tokens.nodeBorder
            let strokeWidth = style.strokeWidth ?? (composite ? g.clusterStrokeWidth : g.strokeWidth)
            let cx = s.cx + dx
            let cy = s.cy + dy
            var group: [DrawOp] = []
            for part in s.geometry.parts {
                let paint = part.paint
                var fill: ColorRef?
                if let f = paint.fill { fill = paintOf(style.fill, f == Tokens.mainBkg ? fillToken : f) }
                var stroke: Stroke?
                if let k = paint.stroke { stroke = strokeOf(style, k == Tokens.nodeBorder ? strokeToken : k, strokeWidth) }
                if paint.shadow && fill != nil { group.append(shifted(part, cx + g.shadowOffsetX, cy + g.shadowOffsetY, shadow, nil)) }
                group.append(shifted(part, cx, cy, fill, stroke))
            }
            if let label = s.label, let request = s.request {
                let color: ColorRef = style.color.map { .literal($0) } ?? .token(Tokens.nodeTextColor)
                group.append(.text(SceneText.centered(request, label, centerX: cx + s.geometry.labelX, centerY: cy + s.geometry.labelY, color: color)))
            }
            ops.append(.group(DrawOp.Group(node.elementId, group)))
            let outline = s.geometry.outline.map { Point($0.x + cx, $0.y + cy) }
            let box = boxOf[s.node] ?? Box(0.0, 0.0, 0.0, 0.0)
            let spoken = speakable(node.label ?? "")
            labelOf[node.id.map { Array($0.utf16) }] = !spoken.isEmpty ? spoken : composite ? "group" : node.id ?? "block"
            let words = composite ? (spoken.isEmpty ? "Group" : "Group: \(spoken)") : (spoken.isEmpty ? node.id ?? "block" : spoken)
            // A circle is hit as the circle it is, where its links end: its outline's chords cut inside it by up
            // to half a percent of its radius, over a point for a circle sized by a long label.
            let ring = s.geometry.intersect
            let hit: HitShape = ring.kind == BlockIntersect.circle ? .ellipse(HitShape.Ellipse(cx, cy, ring.rx, ring.ry)) : .polygon(HitShape.Polygon(outline))
            elements.append(
                SceneElement(
                    node.elementId, composite ? .cluster : .node, box, hit, nil,
                    node.type == .blockArrow ? "\(words), arrow" : words, elements.count, parent[s.node], node.range
                )
            )
        }
        var edgeOpsList: [DrawOp] = []
        var labelOps: [DrawOp] = []
        for r in routed {
            let e = model.edges[r.edge]
            let from = Point(r.from.x + dx, r.from.y + dy)
            let to = Point(r.to.x + dx, r.to.y + dy)
            let mid = Point(r.midX + dx, r.midY + dy)
            var points: [Point] = []
            edgeOpsList.append(.group(DrawOp.Group(e.elementId, edgeOps(e, from, mid, to, g, &points))))
            let hit = curvePoints(from, mid, to)
            var labelBox: Box?
            if let request = prepared.edgeRequests[r.edge], let l = prepared.edgeLabels[r.edge] {
                let text = SceneText.centered(request, l, centerX: r.midX + dx, centerY: r.midY + dy, color: .token(Tokens.nodeTextColor))
                labelOps.append(.group(DrawOp.Group(e.elementId, SceneText.withBackground(text, fill: .token(Tokens.edgeLabelBackground), paddingX: 0.0, paddingY: 0.0))))
                labelBox = text.box
                points.append(Point(text.box.x, text.box.y))
                points.append(Point(text.box.x + text.box.width, text.box.y + text.box.height))
            }
            var said = (labelOf[e.start.map { Array($0.utf16) }] ?? e.start ?? "block") + " to " + (labelOf[e.end.map { Array($0.utf16) }] ?? e.end ?? "block")
            if !e.label.isEmpty { said += ": " + speakable(e.label) }
            elements.append(
                SceneElement(
                    e.elementId, .edge, Boxes.boundsOf(points), .polyline(HitShape.Polyline(hit, edgeStroke(e, g).width / 2.0)), labelBox,
                    said, elements.count, nil, e.range
                )
            )
        }
        ops.append(contentsOf: edgeOpsList)
        ops.append(contentsOf: labelOps)
        return Drawing(width: width, height: height, ops: ops, elements: elements)
    }

    /// A label read out: line breaks as spaces, trimmed.
    private static func speakable(_ s: String) -> String { MermaidLexing.jsTrim(LabelText.oneLine(MermaidLexing.breakLines(s))) }

    private static func paintOf(_ color: Rgba?, _ token: String) -> ColorRef? {
        guard let color else { return .token(token) }
        if color.alpha == 0 { return nil }
        return .literal(color)
    }

    private static func strokeOf(_ style: ResolvedStyle, _ token: String, _ width: Double) -> Stroke? {
        let color = style.stroke
        if let color, color.alpha == 0 { return nil }
        if !(width > 0.0) { return nil }
        return Stroke(color.map { .literal($0) } ?? .token(token), width, style.strokeDash ?? [])
    }

    /// `part` moved to (`x`, `y`) as one op with `fill` and `stroke`.
    private static func shifted(_ part: ShapePart, _ x: Double, _ y: Double, _ fill: ColorRef?, _ stroke: Stroke?) -> DrawOp {
        switch part {
        case .rect(let r): return .rect(DrawOp.Rect(r.x + x, r.y + y, r.width, r.height, r.cornerRadius, fill, stroke))
        case .ellipse(let e): return .ellipse(DrawOp.Ellipse(e.centerX + x, e.centerY + y, e.radiusX, e.radiusY, fill, stroke))
        case .path(let p): return .path(DrawOp.Path(NodeShapes.shiftCommands(p.commands, x, y), fill, stroke))
        }
    }

    // MARK: The size guess

    /// `EstimatedSize.of` for `model`: the layout itself with every label guessed at 0.6 em a UTF-16 unit
    /// on its longest line and 1.5 em a line, as `GuessMeasurer` measures, through the same reflow for a
    /// bounded width.
    static func estimate(_ model: BlockModel, _ viewport: Viewport, _ policy: LayoutPolicy) -> EstimatedSize {
        if model.isEmpty { return .zero }
        guard let result = try? build(model, Measure(GuessMeasurer(), Control()), Theme.neoLite, Control(), viewport, policy, false) else {
            return .zero
        }
        return EstimatedSize(width: result.width, height: result.height)
    }

    /// Text guessed without fonts: 0.6 em a UTF-16 unit on the longest line, lines 1.5 em, wrapped at nothing.
    private struct GuessMeasurer: TextMeasurer {
        var fingerprint: String { "merfolk-block-guess" }

        func measure(_ batch: [TextRequest]) -> [TextMeasurement] {
            batch.map { r in
                var longest = 0
                var current = 0
                var lines = 1
                for c in r.text.utf16 {
                    if c == ch("\n") {
                        lines += 1
                        current = 0
                    } else {
                        current += 1
                        if current > longest { longest = current }
                    }
                }
                var w = Double(longest) * r.size * 0.6
                if w > r.maxWidth { w = r.maxWidth }
                return TextMeasurement(width: w, height: Double(lines) * r.size * 1.5, lines: [], overflowed: false)
            }
        }
    }
}
