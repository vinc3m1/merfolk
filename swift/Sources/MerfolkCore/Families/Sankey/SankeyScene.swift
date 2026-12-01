// The Sankey diagram's scene: internal. Port changes line by line to SankeyScene.kt. Arithmetic
// only (tools/check-float-ops.sh).
//
// As authored, what Mermaid 12.2.0's sankeyRenderer.ts draws (MIT, Copyright (c) 2014 - 2022 Knut
// Sveidqvist; see THIRD_PARTY_NOTICES.md): d3-sankey's layout (`SankeyLayout`) in the `width` ×
// `height` extent with `nodePadding` 15 larger when values are shown; each node a `nodeWidth` wide
// rectangle in its colour (`nodeColors`, else d3's Tableau 10 scheme in the order nodes take one); its
// label 14 points, 6 beside it (legacy: right of a node in the left half, else left; outlined: left of
// a node in a column before the one with the most flow, else right), its baseline at the node's middle
// with the value shown, else 0.35 em below it; each link d3's horizontal link (a cubic from the
// source's right edge to the target's left edge, its control points halfway across), stroked at
// least 1 wide at half opacity in the link colour mode: a gradient from the source's colour to the
// target's, the source's, the target's, or one colour. Nodes are drawn first, then labels, then links,
// as Mermaid appends them. The canvas is the box of everything drawn, as Mermaid's view box is.
//
// Text is drawn as SVG lays it out: the label `name\nvalue` reads as one line, `name value`.
//
// Adaptive, for a bounded width the chart does not fit at readable size (14-point labels): the
// drawing is as wide as the width class, every label right of its node and wrapped at the room before
// the next column (the last column's labels past the chart, its extent narrowed so they have the same
// room), the gap between nodes as tall as the tallest label, and the chart taller to keep half of its
// height for the flows (Adaptations.fitChart). A room under 40 points or a word wider than its room
// keeps the chart as authored, for the view to pan.

enum SankeyScene {
    static let labelSize = 14.0
    private static let labelGap = 6.0
    private static let valuePadding = 15.0
    private static let baselineShift = 0.35

    /// Fitted, the narrowest room a label may wrap in.
    private static let minRoom = 40.0
    private static let labelClearance = 4.0

    /// The outlined label's halo: Mermaid's 4-point `mainBkg` stroke behind the text, as a patch.
    private static let halo = 2.0

    /// Links at Mermaid's `stroke-opacity: 0.5`.
    private static let linkAlpha = 128

    static let text = "textColor"

    /// Node colour slot `k` (0 to 9): merfolk's tokens for d3's `schemeTableau10`.
    static func nodeColor(_ k: Int) -> String { "sankeyNode" + String(k) }

    /// A link in slot `k`'s colour at half opacity, derived from `nodeColor`.
    static func linkColor(_ k: Int) -> String { "sankeyLink[" + String(k) + "]" }

    /// d3's `schemeTableau10`, which Mermaid's renderer colours nodes with in every theme.
    private static let tableau10 = [
        Rgba(0x4e, 0x79, 0xa7, 0xff), Rgba(0xf2, 0x8e, 0x2c, 0xff), Rgba(0xe1, 0x57, 0x59, 0xff), Rgba(0x76, 0xb7, 0xb2, 0xff),
        Rgba(0x59, 0xa1, 0x4f, 0xff), Rgba(0xed, 0xc9, 0x49, 0xff), Rgba(0xaf, 0x7a, 0xa1, 0xff), Rgba(0xff, 0x9d, 0xa7, 0xff),
        Rgba(0x9c, 0x75, 0x5f, 0xff), Rgba(0xba, 0xb0, 0xab, 0xff),
    ]
    private static let slots = 10

    /// A node colour's slot for a `nodeColors` colour, and for `nodeColors` text that is not a colour.
    private static let literalSlot = -1
    private static let unpainted = -2

    /// What SVG paints where a colour is not one: a gradient stop black, a stroke nothing.
    private static let black = Rgba(0, 0, 0, 0xff)
    private static let noPaint = Rgba(0, 0, 0, 0)

    /// A link that would close a loop, which d3-sankey cannot lay out: left out, with this warning.
    static var circularLink: DiagnosticCode { DiagnosticCode.family("MF2681") }

    /// `theme`'s palette for `dark` with the Sankey tokens added, resolved with `source` overrides.
    static func palette(_ theme: Theme, _ dark: Bool, _ source: [ThemeOverride], _ control: Control) -> Palette {
        let base = dark ? theme.dark : theme.light
        let resolved = ThemeResolver.forScene(dark, source, control)
        var entries: [PaletteEntry] = []
        for e in base.entries { entries.append(PaletteEntry(e.name, resolved.color(e.name) ?? e.color)) }
        entries.append(PaletteEntry(text, resolved.color(text) ?? Rgba(0, 0, 0, 0xff)))
        for k in 0..<slots { entries.append(PaletteEntry(nodeColor(k), resolved.color(nodeColor(k)) ?? tableau10[k])) }
        let p = Palette(entries)
        entries.append(contentsOf: derived(resolved, p))
        return Palette(entries)
    }

    /// The tokens a Sankey scene derives from others: each slot's link colour, its node colour at half
    /// opacity. `ResolvedColors.scenePalette` derives them again when a view resolves host colours.
    static func derived(_ resolved: ResolvedColors, _ base: Palette) -> [PaletteEntry] {
        if base.color(nodeColor(0)) == nil { return [] }
        var entries: [PaletteEntry] = []
        for k in 0..<slots {
            let c = resolved.color(nodeColor(k)) ?? base.color(nodeColor(k)) ?? tableau10[k]
            entries.append(PaletteEntry(linkColor(k), faded(c)))
        }
        return entries
    }

    private static func faded(_ c: Rgba) -> Rgba { Rgba(c.red, c.green, c.blue, (c.alpha * linkAlpha + 127) / 255) }

    private struct MeasurerFailed: Error {}

    static func scene(
        _ model: SankeyModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, _ viewport: Viewport, _ policy: LayoutPolicy
    ) -> SceneResult {
        guard let kept = keptLinks(model, control) else { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        var scene: Scene?
        do {
            scene = try build(model, kept, measurer, false, theme, control, viewport, policy)
        } catch {
            do {
                scene = try build(model, kept, TestTextMeasurer(), true, theme, control, viewport, policy)
            } catch {
                return SceneResult(nil, [Merfolk.tooLargeToLayOutDiagnostic()])
            }
        }
        guard control.stopReason == nil, let scene else { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        var diagnostics: [Diagnostic] = []
        for k in model.links.indices where k < kept.count && !kept[k] {
            let l = model.links[k]
            let s = model.nodes[l.source].id
            let t = model.nodes[l.target].id
            let what = l.source == l.target ? "The link from '\(s)' to itself" : "The link from '\(s)' to '\(t)'"
            diagnostics.append(
                Diagnostic(
                    code: circularLink, severity: .warning,
                    message: what + " closes a loop, which Mermaid's layout (d3-sankey) cannot draw; merfolk leaves it out", range: l.range
                )
            )
        }
        return SceneResult(scene, diagnostics)
    }

    /// Which links are drawn: each in record order unless it would close a loop with those kept before
    /// it (a link to its own source, or to a node that already reaches its source). Nil when `control`
    /// says stop.
    static func keptLinks(_ model: SankeyModel, _ control: Control) -> [Bool]? {
        let n = model.nodes.count
        var kept = [Bool](repeating: false, count: model.links.count)
        var out = [[Int]](repeating: [], count: n)
        var seen = [Int](repeating: 0, count: n)
        var mark = 0
        var stack: [Int] = []
        for k in model.links.indices {
            let l = model.links[k]
            if l.source == l.target { continue }
            // Does the target already reach the source?
            mark += 1
            stack.removeAll(keepingCapacity: true)
            stack.append(l.target)
            seen[l.target] = mark
            var loop = false
            var work = 1
            while !stack.isEmpty && !loop {
                let i = stack.removeLast()
                for j in out[i] {
                    work += 1
                    if j == l.source {
                        loop = true
                        break
                    }
                    if seen[j] != mark {
                        seen[j] = mark
                        stack.append(j)
                    }
                }
            }
            if !control.charge(work) { return nil }
            if loop { continue }
            kept[k] = true
            out[l.source].append(l.target)
        }
        return kept
    }

    /// A layout and, for each of its links, the model's link index.
    private struct Laid {
        let layout: SankeyLayout
        let modelLink: [Int]
    }

    /// The layout of `model`'s kept links in a `width` × `height` extent with node gap `padding`,
    /// charging `control` as it sorts; nil when `control` says stop.
    private static func layout(_ model: SankeyModel, _ kept: [Bool], _ width: Double, _ height: Double, _ padding: Double, _ control: Control) -> Laid? {
        var src: [Int] = []
        var tgt: [Int] = []
        var value: [Double] = []
        var index: [Int] = []
        for k in model.links.indices where k < kept.count && kept[k] {
            let l = model.links[k]
            src.append(l.source)
            tgt.append(l.target)
            value.append(l.value)
            index.append(k)
        }
        let s = model.settings
        let layout = SankeyLayout(model.nodes.count, src, tgt, value, s.alignment, s.nodeWidth, padding, 0.0, 0.0, width, height, control)
        if !layout.run() { return nil }
        return Laid(layout: layout, modelLink: index)
    }

    /// Whether node `i`'s label goes right of it (`start`), else left (`end`); fitted, always right.
    private static func labelRight(_ model: SankeyModel, _ l: SankeyLayout, _ i: Int, _ width: Double, _ central: Int, _ fitted: Bool) -> Bool {
        if fitted { return true }
        if model.settings.labelStyle == .outlined { return l.layer[i] >= central }
        return l.nx0[i] < width / 2.0
    }

    /// findCentralNodeLayer: the layer of the first node with the most flow (0 when none has any).
    private static func centralLayer(_ l: SankeyLayout, _ n: Int) -> Int {
        var most = 0.0
        var layer = 0
        for i in 0..<n {
            let v = l.nodeValue[i]
            if v > most {
                most = v
                layer = l.layer[i]
            }
        }
        return layer
    }

    /// A node's label text as SVG shows it: its name, then its value when values are shown, between
    /// `prefix` and `suffix` (the settings' own, their white space runs joined): read only as far as a
    /// `TextRequest` keeps it, since the two are on every node's label and may each be as long as the
    /// source.
    static func labelText(_ model: SankeyModel, _ value: Double, _ name: String, _ prefix: String, _ suffix: String) -> String {
        let s = model.settings
        if !s.showValues { return LabelText.displayText(name) }
        return CutDisplayText().add(name).add("\n").add(prefix).add(valueText(value)).add(suffix).text()
    }

    /// JavaScript's `round(value * 100) / 100` as String() writes it (Mermaid's label value).
    static func valueText(_ value: Double) -> String { JsNumber.string(Js.round(value * 100.0) / 100.0) }

    private static func build(
        _ model: SankeyModel, _ kept: [Bool], _ measurer: any TextMeasurer, _ fallback: Bool, _ theme: Theme, _ control: Control,
        _ viewport: Viewport, _ policy: LayoutPolicy
    ) throws -> Scene? {
        let s = model.settings
        let n = model.nodes.count
        if !control.charge(n + model.links.count * SankeyLayout.iterations + 8) { return nil }
        let padding = s.nodePadding + (s.showValues ? valuePadding : 0.0)
        guard var laid = layout(model, kept, s.width, s.height, padding, control) else { return nil }
        var l = laid.layout
        var central = centralLayer(l, n)
        var texts: [String] = []
        let prefix = LabelText.joinedSpace(s.prefix)
        let suffix = LabelText.joinedSpace(s.suffix)
        var requests: [TextRequest] = []
        // A check a node: each label reads the prefix and suffix, as far as the label limit.
        for i in 0..<n {
            if !control.charge(0) { return nil }
            let t = labelText(model, l.nodeValue[i], model.nodes[i].id, prefix, suffix)
            texts.append(t)
            requests.append(TextRequest(t, size: labelSize))
        }
        guard var measured = Planner.measureOnce(measurer, requests) else { throw MeasurerFailed() }
        var rounds = 1
        var width = s.width
        var fitted = false

        // As authored, how wide the drawing is: does it fit the width class at readable size?
        let budget = viewport.budget(labelSize)
        var placed = place(model, l, measured, requests, width, central, false)
        let authoredWidth = placed.maxX - placed.minX
        if policy == .adaptive && budget != Double.infinity && authoredWidth > budget && n > 0 {
            let w = viewport.widthClass.floor
            var again = false
            let fit = try self.fit(model, kept, measurer, texts, w, padding, &again, control)
            if control.stopReason != nil { return nil }
            if again { rounds += 1 }
            if let fit {
                laid = fit.laid
                l = laid.layout
                central = centralLayer(l, n)
                requests = fit.requests
                measured = fit.measured
                width = w
                fitted = true
                placed = place(model, l, measured, requests, width, central, true)
            }
        }
        if !control.charge(n + model.links.count) { return nil }

        // The canvas: the box of everything drawn, its top-left corner at the origin.
        let ox = -placed.minX
        let oy = -placed.minY
        let sceneWidth = placed.maxX - placed.minX
        let sceneHeight = placed.maxY - placed.minY

        var nodeOps: [DrawOp] = []
        var labelOps: [DrawOp] = []
        var linkOps: [DrawOp] = []
        var nodeElements = [SceneElement?](repeating: nil, count: n)
        var linkElements = [SceneElement?](repeating: nil, count: model.links.count)
        let colors = nodeColors(model, theme.sources)
        for i in 0..<n {
            let x = l.nx0[i] + ox
            let y = l.ny0[i] + oy
            let w = l.nx1[i] - l.nx0[i]
            let h = l.ny1[i] - l.ny0[i]
            if !(x.isFinite && y.isFinite && w.isFinite && h.isFinite) { continue }
            let node = model.nodes[i]
            if w > 0.0 && h > 0.0 { nodeOps.append(.group(DrawOp.Group(node.elementId, [.rect(DrawOp.Rect(x, y, w, h, 0.0, colors[i].0, nil))]))) }
            var labelBox: Box?
            if i < placed.labels.count, let label = placed.labels[i], !texts[i].isEmpty {
                let moved = self.moved(label, ox, oy)
                labelBox = moved.box
                let ops: [DrawOp]
                if s.labelStyle == .outlined {
                    ops = SceneText.withBackground(moved, fill: .token(Tokens.mainBkg), paddingX: halo, paddingY: 0.0, cornerRadius: halo)
                    labelBox = SceneText.backgroundBox(moved, paddingX: halo, paddingY: 0.0)
                } else {
                    ops = [.text(moved)]
                }
                labelOps.append(.group(DrawOp.Group(node.elementId, ops)))
            }
            let rect = Box(x, y, w > 0.0 ? w : 0.0, h > 0.0 ? h : 0.0)
            let bounds = labelBox.map { Boxes.union(rect, $0) } ?? rect
            // Cut as a label is: the prefix and suffix are on every node's and link's.
            let spoken = CutText().add(node.id).add(", ").add(s.prefix).add(valueText(l.nodeValue[i])).add(s.suffix)
            if !spoken.charge(control) { return nil }
            nodeElements[i] = SceneElement(node.elementId, .node, bounds, .roundedRect(HitShape.RoundedRect(rect, 0.0)), labelBox, spoken.text(), 0, nil, node.range)
        }
        for j in laid.modelLink.indices {
            let k = laid.modelLink[j]
            let link = model.links[k]
            let sx = l.nx1[link.source] + ox
            let tx = l.nx0[link.target] + ox
            let y0 = l.linkY0[j] + oy
            let y1 = l.linkY1[j] + oy
            let lw = l.linkWidth[j]
            let strokeWidth = lw > 1.0 ? lw : 1.0
            if !(sx.isFinite && tx.isFinite && y0.isFinite && y1.isFinite && strokeWidth.isFinite) { continue }
            let mid = (sx + tx) / 2.0
            let path: [PathCommand] = [.moveTo(x: sx, y: y0), .cubicTo(x1: mid, y1: y0, x2: mid, y2: y1, x: tx, y: y1)]
            linkOps.append(.group(DrawOp.Group(link.elementId, [.path(DrawOp.Path(path, nil, linkStroke(model, link, colors, sx, tx, strokeWidth)))])))
            let half = strokeWidth / 2.0
            let top = (y0 < y1 ? y0 : y1) - half
            let bottom = (y0 > y1 ? y0 : y1) + half
            let bounds = Box(sx < tx ? sx : tx, top, tx > sx ? tx - sx : sx - tx, bottom - top)
            var points: [Point] = []
            for q in 0...hitSamples {
                let t = Double(q) / Double(hitSamples)
                let u = 1.0 - t
                let a = u * u * u
                let b = 3.0 * u * u * t
                let c = 3.0 * u * t * t
                let d = t * t * t
                points.append(Point(a * sx + b * mid + c * mid + d * tx, a * y0 + b * y0 + c * y1 + d * y1))
            }
            let spoken = CutText().add(model.nodes[link.source].id).add(" to ").add(model.nodes[link.target].id).add(", ").add(s.prefix)
                .add(valueText(link.value)).add(s.suffix)
            if !spoken.charge(control) { return nil }
            linkElements[k] = SceneElement(link.elementId, .edge, bounds, .polyline(HitShape.Polyline(points, half)), nil, spoken.text(), 0, nil, link.range)
        }

        // Reading order: column by column, top to bottom, each node followed by the links leaving it
        // in the order they leave (top to bottom).
        var order = Array(0..<n)
        let layers = l.layer
        let tops = l.ny0
        StableSort.sort(&order, 0, order.count) { a, b in
            layers[a] != layers[b] ? layers[a] - layers[b] : SankeyLayout.order(tops[a] - tops[b], 0)
        }
        var next = 0
        var nodeOrder = [Int](repeating: 0, count: n)
        var linkOrder = [Int](repeating: -1, count: model.links.count)
        for i in order {
            nodeOrder[i] = next
            next += 1
            for j in l.sourceLinks[i] {
                linkOrder[laid.modelLink[j]] = next
                next += 1
            }
        }
        var elements: [SceneElement] = []
        for i in 0..<n {
            guard let e = nodeElements[i] else { continue }
            elements.append(withOrder(e, nodeOrder[i]))
        }
        for k in model.links.indices {
            guard let e = linkElements[k] else { continue }
            elements.append(withOrder(e, linkOrder[k]))
        }

        var ops: [DrawOp] = []
        ops.append(contentsOf: nodeOps)
        ops.append(contentsOf: labelOps)
        ops.append(contentsOf: linkOps)

        var source: [ThemeOverride] = []
        for v in theme.sources.variables(model.themeVariables) { source.append(ThemeOverride(v.name, v.value, range: v.range)) }
        let light = palette(theme, false, source, control)
        let dark = palette(theme, true, source, control)
        let widthClass = policy == .adaptive ? viewport.widthClass : WidthClass.unbounded
        let fits = !viewport.widthClass.isBounded || sceneWidth <= budget
        let fitScale = viewport.widthClass.isBounded && sceneWidth > viewport.widthClass.floor ? viewport.widthClass.floor / sceneWidth : 1.0
        let report = AdaptationReport(
            fitted ? [Adaptations.fitChart] : [], fallback, policy, widthClass, nil, nil, 0, fits, labelSize * fitScale, rounds, fitted ? 2 : 1, .none
        )
        return Scene(
            sceneWidth, sceneHeight, light, dark, ops, elements, report, accessibilityTitle: model.frontmatterTitle, accessibilityDescription: nil,
            sourceTheme: source
        )
    }

    private static let hitSamples = 16

    private static func withOrder(_ e: SceneElement, _ order: Int) -> SceneElement {
        SceneElement(e.id, e.kind, e.bounds, e.hitShape, e.labelBounds, e.accessibilityLabel, order, e.parent, e.sourceRange)
    }

    /// Each node's colour: its `nodeColors` colour (as a literal), else the next Tableau 10 slot (only
    /// nodes without one take a slot), with the slot. A `nodeColors` text that is not a colour takes no
    /// slot either (Mermaid's lookup finds it) and SVG ignores it as a fill: the rectangle inherits the
    /// diagram's fill, the text colour.
    private static func nodeColors(_ model: SankeyModel, _ sources: SourceFilter) -> [(ColorRef, Int)] {
        var slot = 0
        var out: [(ColorRef, Int)] = []
        for node in model.nodes {
            // A colour the host's `sources` drop: as a node without one.
            let written = sources.keepsElementColors ? model.settings.colorOf(node.id) : nil
            let custom = written.flatMap { ThemeColor.parseOverride($0) }
            if let custom {
                out.append((.literal(custom.toRgba()), literalSlot))
            } else if written != nil {
                out.append((.token(text), unpainted))
            } else {
                out.append((.token(nodeColor(slot % slots)), slot % slots))
                slot += 1
            }
        }
        return out
    }

    /// A node colour at the links' half opacity, as a gradient's stop (`stop`) or a stroke takes it.
    /// For a node SVG cannot paint: a stop's colour falls back to black (`stop-color` is not
    /// inherited), a stroke to none (nothing above the links sets one).
    private static func linkPaint(_ c: (ColorRef, Int), _ stop: Bool) -> ColorRef {
        if c.1 == unpainted { return .literal(stop ? faded(black) : noPaint) }
        switch c.0 {
        case .literal(let rgba): return .literal(faded(rgba))
        default: return .token(linkColor(c.1))
        }
    }

    private static func linkStroke(_ model: SankeyModel, _ link: SankeyLink, _ colors: [(ColorRef, Int)], _ sx: Double, _ tx: Double, _ width: Double) -> Stroke {
        let source = colors[link.source]
        let target = colors[link.target]
        let mode = model.settings.linkColor
        switch mode {
        case "gradient":
            let from = linkPaint(source, true)
            return Stroke(from, width, [], StrokeGradient(sx, 0.0, tx, 0.0, from, linkPaint(target, true)))
        case "source": return Stroke(linkPaint(source, false), width, [])
        case "target": return Stroke(linkPaint(target, false), width, [])
        default:
            // Any other text is the stroke itself: a colour, or text SVG ignores (no stroke).
            let c = ThemeColor.parseOverride(mode)
            return Stroke(.literal(c.map { faded($0.toRgba()) } ?? noPaint), width, [])
        }
    }

    /// The labels placed (in layout coordinates) and the box of everything drawn.
    private struct Placed {
        let labels: [DrawOp.Text?]
        let minX: Double
        let minY: Double
        let maxX: Double
        let maxY: Double
    }

    private static func place(
        _ model: SankeyModel, _ l: SankeyLayout, _ measured: [TextMeasurement], _ requests: [TextRequest], _ width: Double, _ central: Int,
        _ fitted: Bool
    ) -> Placed {
        let n = model.nodes.count
        let s = model.settings
        var labels = [DrawOp.Text?](repeating: nil, count: n)
        var minX = Double.infinity
        var minY = Double.infinity
        var maxX = -Double.infinity
        var maxY = -Double.infinity
        func take(_ x0: Double, _ y0: Double, _ x1: Double, _ y1: Double) {
            if !(x0.isFinite && y0.isFinite && x1.isFinite && y1.isFinite) { return }
            if x0 < minX { minX = x0 }
            if y0 < minY { minY = y0 }
            if x1 > maxX { maxX = x1 }
            if y1 > maxY { maxY = y1 }
        }
        for i in 0..<n {
            take(l.nx0[i], l.ny0[i], l.nx1[i], l.ny1[i])
            if i >= measured.count || i >= requests.count { continue }
            let m = measured[i]
            if requests[i].text.isEmpty { continue }
            let right = labelRight(model, l, i, width, central, fitted)
            let x = right ? l.nx1[i] + labelGap : l.nx0[i] - labelGap
            let cy = (l.ny1[i] + l.ny0[i]) / 2.0
            let left = right ? x : x - m.width
            let top: Double
            if fitted {
                top = cy - m.height / 2.0
            } else {
                let baseline = cy + (s.showValues ? 0.0 : baselineShift * labelSize)
                top = baseline - (m.lines.first?.baseline ?? 0.0)
            }
            let op = SceneText.placed(requests[i], m, left: left, top: top, width: m.width, align: right ? .left : .right, color: .token(text))
            labels[i] = op
            take(op.box.x, op.box.y, op.box.x + op.box.width, op.box.y + op.box.height)
            if s.labelStyle == .outlined { take(op.box.x - halo, op.box.y, op.box.x + op.box.width + halo, op.box.y + op.box.height) }
        }
        for j in l.linkWidth.indices {
            let w = l.linkWidth[j] > 1.0 ? l.linkWidth[j] : 1.0
            let half = w / 2.0
            let a = l.linkY0[j]
            let b = l.linkY1[j]
            take(l.nx1[l.linkSource[j]], (a < b ? a : b) - half, l.nx0[l.linkTarget[j]], (a > b ? a : b) + half)
        }
        if minX == Double.infinity { return Placed(labels: labels, minX: 0.0, minY: 0.0, maxX: 0.0, maxY: 0.0) }
        return Placed(labels: labels, minX: minX, minY: minY, maxX: maxX, maxY: maxY)
    }

    /// `t` moved by (`dx`, `dy`).
    private static func moved(_ t: DrawOp.Text, _ dx: Double, _ dy: Double) -> DrawOp.Text {
        let b = t.box
        var lines: [TextLine] = []
        for line in t.lines { lines.append(TextLine(line.start, line.end, line.x + dx, line.baseline + dy, line.width, line.rtl, line.hyphen)) }
        return DrawOp.Text(t.text, t.size, t.weight, t.color, Box(b.x + dx, b.y + dy, b.width, b.height), lines, t.spans, t.direction)
    }

    /// A fitted layout, its label requests (wrapped) and their measures.
    private struct Fit {
        let laid: Laid
        let requests: [TextRequest]
        let measured: [TextMeasurement]
    }

    /// The chart fitted to `width` points: every label right of its node, wrapped at the room before the
    /// next column (the last column's before the canvas's edge, the chart's extent narrowed to leave it
    /// as much), the node gap as tall as the tallest label and the chart tall enough for the gaps to take
    /// at most half of its most crowded column. Nil when the room is under `minRoom` or a label does
    /// not fit it, or when `control` says stop.
    private static func fit(
        _ model: SankeyModel, _ kept: [Bool], _ measurer: any TextMeasurer, _ texts: [String], _ width: Double, _ padding: Double,
        _ measuredAgain: inout Bool, _ control: Control
    ) throws -> Fit? {
        let s = model.settings
        let n = model.nodes.count
        // The number of columns depends only on the links: a first layout gives it.
        guard let first = layout(model, kept, width, s.height, padding, control)?.layout else { return nil }
        let columns = first.columns.count
        // Every label right of its column, the last column's past the chart, all rooms the same: the
        // chart's extent leaves the last column's labels as much room as a gap leaves the others.
        let step = (width + labelGap) / Double(columns)
        let extent = columns > 1 ? width + labelGap - step + s.nodeWidth : s.nodeWidth
        let room = columns > 1 ? step - s.nodeWidth - labelGap * 2.0 : width - s.nodeWidth - labelGap * 2.0
        if room < minRoom || extent > width { return nil }
        var requests: [TextRequest] = []
        for i in 0..<n {
            if !control.charge(0) { return nil }
            requests.append(TextRequest(texts[i], size: labelSize, maxWidth: room))
        }
        guard let measured = Planner.measureOnce(measurer, requests) else { throw MeasurerFailed() }
        measuredAgain = true
        var tallest = 0.0
        for i in 0..<n where i < measured.count {
            if texts[i].isEmpty { continue }
            if measured[i].width > requests[i].maxWidth { return nil }
            if measured[i].height > tallest { tallest = measured[i].height }
        }
        let fittedPadding = tallest + labelClearance > padding ? tallest + labelClearance : padding
        var crowded = 1
        for c in first.columns where c.count > crowded { crowded = c.count }
        let needed = 2.0 * Double(crowded - 1) * fittedPadding
        let height = needed > s.height ? needed : s.height
        guard let laid = layout(model, kept, extent, height, fittedPadding, control) else { return nil }
        return Fit(laid: laid, requests: requests, measured: measured)
    }

    /// `EstimatedSize.of` for `model`: the scene's size with each label counted by the test measurer,
    /// fitted as the scene would be.
    static func estimate(_ model: SankeyModel, _ viewport: Viewport, _ policy: LayoutPolicy) -> EstimatedSize {
        if model.isEmpty { return EstimatedSize.zero }
        let control = Control()
        guard let kept = keptLinks(model, control) else { return EstimatedSize.zero }
        // `try?` flattens the optional scene: nil when the build stopped.
        guard let scene = try? build(model, kept, TestTextMeasurer(), false, Theme.neoLite, control, viewport, policy) else { return EstimatedSize.zero }
        return EstimatedSize(width: scene.width, height: scene.height)
    }
}
