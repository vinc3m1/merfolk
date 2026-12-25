// The mindmap's layout and scene: internal. Port changes line by line to MindmapScene.kt.
// Arithmetic, sqrt, floor, ceil, min, max and abs only (tools/check-float-ops.sh).
//
// The layout is obsidianmd/pele@3a2f075 (1.13.0), src/diagrams/mindmap/render.ts (MIT License,
// Copyright (c) 2026 kepano; the full notice is in THIRD_PARTY_NOTICES.md): a tidy tree, not
// Mermaid's. Mermaid 12.2.0 lays mindmaps out with cose-bilkent, a force-directed layout that
// starts from random positions; merfolk needs the same picture in both languages every time, so it
// takes Pele's deterministic layout instead: the root's branches split to its right and left where
// the two sides are closest in height, each subtree stacked in a band of its own, children one
// column further out, curves between a parent's side and its child's. For a narrow view (the
// adaptive policy, Pele's `turnToFit`) the same tree is drawn as an outline running down: each
// level set in under its parent, links dropping from under the parent and turning in.
//
// What is drawn is Mermaid's redux-color mindmap in the neo look (neo-lite's): each node in its shape
// (Mermaid's node type; a node without brackets is a rounded box, as the redux themes draw it),
// filled and outlined (2 wide) in its branch's colour `cScale<section + 1>` and labelled in
// `cScaleLabel<section + 1>`; the root filled with `mainBkg`, outlined in `cScale0` and labelled in
// `nodeBorder`; every node casting the shared 4,4 `shadowColor` shadow; each link in `nodeBorder`, as
// wide as Mermaid's neo `.edge-depth-<n>` rules make it (8 from the root down to 2). Shapes are sized as
// Pele sizes them, except the cloud and the bang, which are Mermaid's outlines (NodeShapes, its
// arcs as Bézier curves). Labels are Markdown, wrapped at `mindmap.maxNodeWidth` (200) unless
// `markdownAutoWrap` is false. Icons are data only: merfolk has no icon font, and Pele too gives an
// icon it has not got no room.

enum MindmapScene {
    // Pele's spacing.
    private static let gapX = 36.0
    private static let gapY = 8.0
    private static let groupGap = 18.0
    private static let branchGapX = 52.0
    private static let branchGapY = 28.0
    private static let textPad = 6.0
    private static let indent = 28.0
    private static let stem = 12.0
    private static let bendSize = 8.0
    private static let rowGap = 10.0
    private static let padX = 18.0
    private static let padY = 12.0
    private static let minFit = 72.0

    /// A node's shape as drawn.
    private static let box = 0
    private static let rounded = 1
    private static let circle = 2
    private static let hexagon = 3
    private static let outlineKind = 4 // the cloud and the bang: NodeShapes' outline
    private static let stadium = 5

    /// The colour tokens a mindmap draws with, besides the base palette's.
    static func fill(_ section: Int?) -> String { section.map { "cScale\($0 + 1)" } ?? Tokens.mainBkg }

    static func outline(_ section: Int?) -> String { section.map { "cScale\($0 + 1)" } ?? "cScale0" }

    static func labelColor(_ section: Int?) -> String { section.map { "cScaleLabel\($0 + 1)" } ?? Tokens.nodeBorder }

    private static let extraTokens: [String] = {
        var out: [String] = []
        for k in 0...11 { out.append("cScale\(k)") }
        for k in 1...11 { out.append("cScaleLabel\(k)") }
        return out
    }()

    /// Mermaid's `.edge-depth-<k>` stroke width for a link whose parent has `parentLevel`: `k` is the
    /// level plus one; up to 10 the width is `max(10 - 2k, 2)`, past that the plain `.edge` rule's 3.
    static func edgeWidth(_ parentLevel: Int) -> Double {
        let k = parentLevel + 1
        if k > 10 { return 3.0 }
        let w = 10.0 - 2.0 * Double(k)
        return w > 2.0 ? w : 2.0
    }

    /// One laid-out map: node boxes (centre x, top y), shapes, and the links.
    private final class Laid {
        var w: [Double]
        var h: [Double]
        var x: [Double]
        var y: [Double]
        var kind: [Int]
        var outline: [NodeGeometry?]
        var edges: [[PathCommand]] = []
        var edgePoints: [[Point]] = []
        var minX = 0.0
        var minY = 0.0
        var width = 0.0
        var height = 0.0

        init(_ n: Int) {
            w = [Double](repeating: 0, count: n)
            h = [Double](repeating: 0, count: n)
            x = [Double](repeating: 0, count: n)
            y = [Double](repeating: 0, count: n)
            kind = [Int](repeating: 0, count: n)
            outline = [NodeGeometry?](repeating: nil, count: n)
        }
    }

    /// Label sizes for a layout: measured, or guessed for the size estimate.
    private struct Labels {
        let width: [Double]
        let height: [Double]
    }

    static func scene(
        _ model: MindmapModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?
    ) -> SceneResult {
        let n = model.nodes.count
        let size = theme.metrics.fontSize
        let budget = viewport.budget(size)
        let adaptive = policy == .adaptive && budget != Double.infinity
        var fallback = false

        func measure(_ down: Bool) -> ([TextRequest], [TextMeasurement])? {
            let reqs = requests(model, theme, down, budget)
            if !control.charge(reqs.count) { return nil }
            var measured = Planner.measureOnce(measurer, reqs)
            if !control.charge(0) { return nil }
            if measured == nil {
                fallback = true
                measured = TestTextMeasurer().measure(reqs)
            }
            return (reqs, measured ?? [])
        }

        guard var m = measure(false) else { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        var laid = layout(model, theme, labelsOf(m.1), false)
        var down = false
        var layouts = 1
        var rounds = 1
        var adaptations: [String] = []
        var decision = AdaptationDecision.none
        let flip = FlipPolicy.of(canFlip: adaptive && MindmapFamily.canFlip(model), budget: budget, streaming: viewport.streaming, prior: prior)
        if flip.tries(laid.width) {
            guard let m2 = measure(true) else { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
            rounds += 1
            let turned = layout(model, theme, labelsOf(m2.1), true)
            layouts += 1
            if flip.narrower(turned.width, laid.width) {
                laid = turned
                m = m2
                down = true
                adaptations.append(Adaptations.flipDirection)
                decision = AdaptationDecision.flippedDecision
            }
        }
        if !control.charge(n) { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        let floor = viewport.widthClass.floor
        let fitTextSize = !viewport.widthClass.isBounded || !(laid.width > floor) ? size : size * (floor / laid.width)
        let report = AdaptationReport(
            adaptations, fallback, policy, policy == .adaptive ? viewport.widthClass : WidthClass.unbounded,
            down ? .tb : nil, nil, 0, !viewport.widthClass.isBounded || laid.width <= budget, fitTextSize,
            rounds, layouts, decision
        )
        return SceneResult(build(model, laid, m.0, m.1, theme, report, control), [])
    }

    /// The size guess for `model`: the layout run on labels guessed from their length (0.6 em a
    /// character, wrapped at the wrap width, 1.25 em a line), turned into an outline under
    /// `LayoutPolicy.adaptive` as the scene does when that is narrower.
    static func estimate(_ model: MindmapModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        if model.nodes.isEmpty { return EstimatedSize.zero }
        let theme = Theme.neoLite
        let budget = viewport.budget(theme.metrics.fontSize)
        let across = layout(model, theme, guess(model, theme, false, budget), false)
        var w = across.width
        var h = across.height
        if policy == .adaptive && budget != Double.infinity && w > budget && model.nodes.count > 1 {
            let turned = layout(model, theme, guess(model, theme, true, budget), true)
            if turned.width < w {
                w = turned.width
                h = turned.height
            }
        }
        return EstimatedSize(width: w, height: h)
    }

    // MARK: Labels

    /// Each node's depth (the root's 0): parents come before their children.
    private static func depths(_ model: MindmapModel) -> [Int] {
        var depth = [Int](repeating: 0, count: model.nodes.count)
        for k in 0..<model.nodes.count {
            guard let p = model.nodes[k].parent, p >= 0, p < k else { continue }
            depth[k] = depth[p] + 1
        }
        return depth
    }

    /// Where each label wraps: the wrap width, or in an outline the room the view has less what the
    /// node's level is set in (at least 72), as Pele fits its outline rows; nowhere when the config turns
    /// `markdownAutoWrap` off, as in a flowchart.
    private static func fit(_ model: MindmapModel, _ theme: Theme, _ down: Bool, _ budget: Double, _ depth: Int) -> Double {
        if !model.markdownAutoWrap { return Double.infinity }
        let wrap = model.maxNodeWidth
        if !down || budget == Double.infinity { return wrap }
        let room = budget - 2.0 * theme.metrics.diagramPadding
        var f = room - Double(depth) * indent - 2.0 * textPad
        if f < minFit { f = minFit }
        return f < wrap ? f : wrap
    }

    private static func requests(_ model: MindmapModel, _ theme: Theme, _ down: Bool, _ budget: Double) -> [TextRequest] {
        let depth = depths(model)
        var out: [TextRequest] = []
        for k in 0..<model.nodes.count {
            let node = model.nodes[k]
            out.append(TextRequest(node.text, size: theme.metrics.fontSize, maxWidth: fit(model, theme, down, budget, depth[k]), weight: 400, spans: node.spans))
        }
        return out
    }

    private static func labelsOf(_ measured: [TextMeasurement]) -> Labels {
        Labels(width: measured.map { $0.width }, height: measured.map { $0.height })
    }

    private static func guess(_ model: MindmapModel, _ theme: Theme, _ down: Bool, _ budget: Double) -> Labels {
        let size = theme.metrics.fontSize
        let depth = depths(model)
        var w: [Double] = []
        var h: [Double] = []
        for k in 0..<model.nodes.count {
            let wrap = fit(model, theme, down, budget, depth[k])
            if wrap == Double.infinity {
                // Kept on the lines written: as wide as the longest.
                var longest = 0
                var count = 1
                var length = 0
                for u in model.nodes[k].text.utf16 {
                    if u == 0x0A {
                        count += 1
                        length = 0
                        continue
                    }
                    length += 1
                    if length > longest { longest = length }
                }
                w.append(Double(longest) * 0.6 * size)
                h.append(Double(count) * 1.25 * size)
                continue
            }
            let natural = Double(model.nodes[k].text.utf16.count) * 0.6 * size
            let lines = natural > wrap ? (natural / wrap).rounded(.up) : 1.0
            w.append(natural > wrap ? wrap : natural)
            h.append(lines * 1.25 * size)
        }
        return Labels(width: w, height: h)
    }

    // MARK: Layout

    /// The node's drawn shape: its own, except an outline's root, which is a pill unless it is a box.
    private static func kindOf(_ shape: MindmapShape, _ root: Bool, _ down: Bool) -> Int {
        if down && root && shape != .rect && shape != .roundedRect && shape != .defaultShape { return stadium }
        switch shape {
        case .rect: return box
        case .defaultShape, .roundedRect: return rounded
        case .circle: return circle
        case .hexagon: return hexagon
        case .cloud, .bang: return outlineKind
        }
    }

    /// How far in from its box a link meets node `i` on `side` (1 right, 3 left) at its middle: 0 for
    /// every shape Pele draws there, the outline's own distance for the cloud and the bang.
    private static func inset(_ laid: Laid, _ i: Int, _ side: Int) -> Double {
        guard let g = laid.outline[i] else { return 0.0 }
        let pts = g.outline
        var best = 0.0
        var found = false
        for k in 0..<pts.count {
            let a = pts[k]
            let b = pts[k + 1 < pts.count ? k + 1 : 0]
            if (a.y <= 0.0 && b.y >= 0.0) || (a.y >= 0.0 && b.y <= 0.0) {
                let x = a.y == b.y ? (side == 1 ? mx(a.x, b.x) : mn(a.x, b.x)) : a.x + (b.x - a.x) * (0.0 - a.y) / (b.y - a.y)
                if !found || (side == 1 && x > best) || (side == 3 && x < best) { best = x }
                found = true
            }
        }
        if !found { return 0.0 }
        let d = side == 1 ? laid.w[i] / 2.0 - best : best + laid.w[i] / 2.0
        return d > 0.0 ? d : 0.0
    }

    private static func layout(_ model: MindmapModel, _ theme: Theme, _ labels: Labels, _ down: Bool) -> Laid {
        let nodes = model.nodes
        let n = nodes.count
        let laid = Laid(n)
        if n == 0 {
            laid.width = 2.0 * theme.metrics.diagramPadding
            laid.height = laid.width
            return laid
        }
        let size = theme.metrics.fontSize
        let pad = theme.metrics.diagramPadding
        let lineFloor = (size * 1.5 + 0.5).rounded(.down)
        // Children in order, as index ranges into one array (parents come before children).
        var parent = [Int](repeating: 0, count: n)
        var depth = [Int](repeating: 0, count: n)
        var childCount = [Int](repeating: 0, count: n)
        for i in 1..<max(n, 1) where i < n {
            var p = nodes[i].parent ?? 0
            if p < 0 || p >= i { p = 0 }
            parent[i] = p
            depth[i] = depth[p] + 1
            childCount[p] += 1
        }
        var childStart = [Int](repeating: 0, count: n + 1)
        for i in 0..<n { childStart[i + 1] = childStart[i] + childCount[i] }
        var fillAt = [Int](repeating: 0, count: n)
        var children = [Int](repeating: 0, count: n - 1)
        for i in 1..<max(n, 1) where i < n {
            let p = parent[i]
            children[childStart[p] + fillAt[p]] = i
            fillAt[p] += 1
        }

        var anchor = [Double](repeating: 0, count: n)
        for i in 0..<n {
            let tw = labels.width[i]
            let th = labels.height[i] > lineFloor ? labels.height[i] : lineFloor
            let kind = kindOf(nodes[i].shape, i == 0, down)
            laid.kind[i] = kind
            switch kind {
            case box, rounded:
                laid.w[i] = mx(tw + 2.0 * padX, 2.0 * padX + 12.0)
                laid.h[i] = th + 2.0 * padY
            case stadium:
                laid.h[i] = th + 2.0 * padY
                laid.w[i] = tw + laid.h[i] * 0.5 + 2.0 * padX - 8.0
            case circle:
                let d = mx((tw * tw + th * th).squareRoot() + 16.0, 44.0)
                laid.w[i] = d
                laid.h[i] = d
            case hexagon:
                laid.h[i] = th + 2.0 * padY
                laid.w[i] = tw + 2.0 * padX + laid.h[i] / 2.0
            default:
                let shape: NodeShape = nodes[i].shape == .bang ? .bang : .cloud
                let flow = FlowNode(id: nodes[i].id, elementId: nodes[i].elementId, label: nodes[i].text, shape: shape, range: nodes[i].range)
                if let input = NodeShapes.input(flow, tw, labels.height[i], theme, false, minLabelWidth: 0.0), let g = input.geometry {
                    laid.w[i] = input.width
                    laid.h[i] = input.height
                    laid.outline[i] = g
                } else {
                    laid.w[i] = mx(tw + 2.0 * padX, 2.0 * padX + 12.0)
                    laid.h[i] = th + 2.0 * padY
                    laid.kind[i] = rounded
                }
            }
            anchor[i] = laid.h[i] / 2.0
        }
        let w = laid.w
        let h = laid.h

        // Each subtree takes a band of height `extent`. `rel` is a subtree's offset among its
        // siblings, `own` the node's offset inside its band, and `kids` the offset of its children's bands.
        var extent = [Double](repeating: 0, count: n)
        var rel = [Double](repeating: 0, count: n)
        var own = [Double](repeating: 0, count: n)
        var kids = [Double](repeating: 0, count: n)
        var stacked = 0.0

        // Stacks the subtrees children[base + from ..< base + to] top to bottom and returns the height
        // at which their parent's anchor belongs.
        func stack(_ base: Int, _ from: Int, _ to: Int, _ gap: Double) -> Double {
            var y = 0.0
            var last = 0.0
            for k in from..<to {
                let c = children[base + k]
                rel[c] = y
                let grouped = childCount[c] > 0 || (k + 1 < to && childCount[children[base + k + 1]] > 0)
                last = grouped ? mx(gap, groupGap) : gap
                y += extent[c] + last
            }
            stacked = y - last
            let a = children[base + from]
            let b = children[base + to - 1]
            return (rel[a] + own[a] + anchor[a] + rel[b] + own[b] + anchor[b]) / 2.0
        }

        // Nodes are in depth-first order, so going backwards visits children before their parent.
        var i = n - 1
        while i >= 1 {
            if childCount[i] == 0 {
                extent[i] = h[i]
                i -= 1
                continue
            }
            let top = stack(childStart[i], 0, childCount[i], gapY) - anchor[i]
            let low = mn(0.0, top)
            extent[i] = mx(stacked, top + h[i]) - low
            own[i] = top - low
            kids[i] = -low
            i -= 1
        }

        var band = [Double](repeating: 0, count: n)
        var side = [Int](repeating: 0, count: n)
        if down {
            var row = 0.0
            for i in 0..<n {
                if i > 0 && parent[i] == 0 { row += rowGap }
                laid.x[i] = Double(depth[i]) * indent + w[i] / 2.0
                laid.y[i] = row
                row += h[i] + rowGap
            }
        } else {
            // The first branches go right and the rest left, split where the two sides are closest in height.
            let count = childCount[0]
            var total = 0.0
            for k in 0..<count { total += extent[children[k]] }
            var split = count
            var best = Double.infinity
            var right = 0.0
            var k = 1
            while k < count {
                right += extent[children[k - 1]]
                let diff = ab(2.0 * right - total + Double(2 * k - count) * branchGapY)
                if diff < best {
                    best = diff
                    split = k
                }
                k += 1
            }
            var from = 0
            var to = split
            var dir = 1
            while from < count {
                let middle = stack(0, from, to, branchGapY)
                for k in from..<to {
                    let c = children[k]
                    band[c] = rel[c] - middle
                    side[c] = dir
                }
                from = to
                to = count
                dir = -1
            }
            laid.y[0] = -h[0] / 2.0
            for i in 0..<n {
                if i > 0 { laid.y[i] = band[i] + own[i] }
                for k in childStart[i]..<childStart[i + 1] {
                    let c = children[k]
                    if i > 0 {
                        side[c] = side[i]
                        band[c] = band[i] + kids[i] + rel[c]
                    }
                    laid.x[c] = laid.x[i] + Double(side[c]) * (w[i] / 2.0 + (i > 0 ? gapX : branchGapX) + w[c] / 2.0)
                }
            }
        }

        // Links, in node order: from the parent's side to the child's, or, in an outline, down from
        // under the parent and in to the child's left.
        var trunk = [Double](repeating: 0, count: n)
        for i in 1..<max(n, 1) where i < n {
            let p = parent[i]
            let cx = laid.x[i]
            let top = laid.y[i]
            let pen = Pen()
            if down {
                // It starts where the link to the sibling above turned in, so a shared trunk has no gap.
                // Under the root's rounded end, the trunk starts where that end has come down to the bottom.
                let st = p == 0 ? mn(mx(stem, h[0] / 2.0), indent - bendSize) : stem
                let x1 = laid.x[p] - w[p] / 2.0 + mn(st, w[p] / 2.0)
                let y1 = trunk[p] != 0.0 ? trunk[p] : laid.y[p] + h[p]
                let left = cx - w[i] / 2.0
                let x2 = left + inset(laid, i, 3)
                let y2 = top + anchor[i]
                let bend = mx(0.0, mn(bendSize, mn(x2 - x1, y2 - y1)))
                trunk[p] = y2 - bend
                pen.moveTo(x1, y1)
                pen.lineTo(x1, y2 - bend)
                // Pele's quadratic `Q x1,y2 x1+bend,y2`, as a cubic.
                pen.cubicTo(x1, y2 - bend / 3.0, x1 + bend / 3.0, y2, x1 + bend, y2)
                pen.lineTo(x2, y2)
            } else {
                let dir = side[i]
                let from = dir > 0 ? 1 : 3
                let x1 = laid.x[p] + Double(dir) * (w[p] / 2.0 - inset(laid, p, from))
                let y1 = laid.y[p] + anchor[p]
                let near = cx - Double(dir) * w[i] / 2.0
                let x2 = near + Double(dir) * inset(laid, i, 4 - from)
                let y2 = top + anchor[i]
                let mid = (x1 + x2) / 2.0
                pen.moveTo(x1, y1)
                pen.cubicTo(mid, y1, mid, y2, x2, y2)
            }
            laid.edges.append(pen.commands)
            laid.edgePoints.append(pen.points)
        }

        var minX = 0.0
        var maxX = 0.0
        var minY = 0.0
        var maxY = 0.0
        for i in 0..<n {
            minX = mn(minX, laid.x[i] - w[i] / 2.0)
            maxX = mx(maxX, laid.x[i] + w[i] / 2.0)
            minY = mn(minY, laid.y[i])
            maxY = mx(maxY, laid.y[i] + h[i])
        }
        laid.minX = minX - pad
        laid.minY = minY - pad
        laid.width = (maxX - minX + 2.0 * pad).rounded(.up)
        laid.height = (maxY - minY + 2.0 * pad).rounded(.up)
        return laid
    }

    // MARK: Scene

    /// `theme`'s palette for `dark` with the mindmap's tokens added, resolved with `source` overrides.
    private static func palette(_ theme: Theme, _ dark: Bool, _ source: [ThemeOverride], _ control: Control) -> Palette {
        let base = dark ? theme.dark : theme.light
        let resolved = ThemeResolver.forScene(dark, source, control)
        var entries: [PaletteEntry] = []
        for e in base.entries { entries.append(PaletteEntry(e.name, resolved.color(e.name) ?? e.color)) }
        for t in extraTokens { entries.append(PaletteEntry(t, resolved.color(t) ?? Rgba(0, 0, 0, 0xff))) }
        return Palette(entries)
    }

    private static func build(
        _ model: MindmapModel, _ laid: Laid, _ requests: [TextRequest], _ measured: [TextMeasurement], _ theme: Theme,
        _ report: AdaptationReport, _ control: Control
    ) -> Scene {
        let nodes = model.nodes
        let n = nodes.count
        let ox = -laid.minX
        let oy = -laid.minY
        var ops: [DrawOp] = []
        var nodeElements: [SceneElement] = []
        var edgeElements: [SceneElement] = []

        // Links first, under the nodes.
        for k in 1..<max(n, 1) where k < n && k - 1 < laid.edges.count {
            let child = nodes[k]
            var p = child.parent ?? 0
            if p < 0 || p >= k { p = 0 }
            let width = edgeWidth(nodes[p].level)
            let stroke = Stroke(.token(Tokens.nodeBorder), width, [])
            let commands = NodeShapes.shiftCommands(laid.edges[k - 1], ox, oy)
            ops.append(.group(DrawOp.Group(edgeId(model, k), [.path(DrawOp.Path(commands, nil, stroke))])))
            var pts: [Point] = []
            var minX = Double.infinity
            var minY = Double.infinity
            var maxX = -Double.infinity
            var maxY = -Double.infinity
            for pt in laid.edgePoints[k - 1] {
                let q = Point(pt.x + ox, pt.y + oy)
                pts.append(q)
                minX = mn(minX, q.x)
                minY = mn(minY, q.y)
                maxX = mx(maxX, q.x)
                maxY = mx(maxY, q.y)
            }
            let half = width / 2.0
            let bounds = Box(minX - half, minY - half, maxX - minX + width, maxY - minY + width)
            let spoken = LabelText.oneLine(nodes[p].text) + " to " + LabelText.oneLine(child.text)
            edgeElements.append(
                SceneElement(edgeId(model, k), .edge, bounds, .polyline(HitShape.Polyline(pts, mx(half, 4.0))), nil, spoken, n + k - 1, nil, child.range)
            )
        }

        // Nodes, the root last so that it is on top of the links that leave it.
        var nodeOps: [DrawOp?] = [DrawOp?](repeating: nil, count: n)
        let shadow = ColorRef.token(Tokens.shadowColor)
        let sx = theme.geometry.shadowOffsetX
        let sy = theme.geometry.shadowOffsetY
        for i in 0..<n {
            let node = nodes[i]
            let cx = laid.x[i] + ox
            let top = laid.y[i] + oy
            let w = laid.w[i]
            let h = laid.h[i]
            let cy = top + h / 2.0
            let fillRef = ColorRef.token(fill(node.section))
            let border = Stroke(.token(outline(node.section)), theme.geometry.strokeWidth, [])
            var group: [DrawOp] = []
            let b = Box(cx - w / 2.0, top, w, h)
            let hit: HitShape
            // Each shape: its shadow (the outline offset by the theme's shadow offset), then itself.
            switch laid.kind[i] {
            case box:
                group.append(.rect(DrawOp.Rect(b.x + sx, b.y + sy, w, h, 0.0, shadow, nil)))
                group.append(.rect(DrawOp.Rect(b.x, b.y, w, h, 0.0, fillRef, border)))
                hit = .roundedRect(HitShape.RoundedRect(b, 0.0))
            case rounded:
                let r = mn(theme.geometry.cornerRadius, h / 2.0)
                group.append(.rect(DrawOp.Rect(b.x + sx, b.y + sy, w, h, r, shadow, nil)))
                group.append(.rect(DrawOp.Rect(b.x, b.y, w, h, r, fillRef, border)))
                hit = .roundedRect(HitShape.RoundedRect(b, r))
            case stadium:
                group.append(.rect(DrawOp.Rect(b.x + sx, b.y + sy, w, h, h / 2.0, shadow, nil)))
                group.append(.rect(DrawOp.Rect(b.x, b.y, w, h, h / 2.0, fillRef, border)))
                hit = .roundedRect(HitShape.RoundedRect(b, h / 2.0))
            case circle:
                group.append(.ellipse(DrawOp.Ellipse(cx + sx, cy + sy, w / 2.0, w / 2.0, shadow, nil)))
                group.append(.ellipse(DrawOp.Ellipse(cx, cy, w / 2.0, w / 2.0, fillRef, border)))
                hit = .ellipse(HitShape.Ellipse(cx, cy, w / 2.0, w / 2.0))
            case hexagon:
                let mm = h / 4.0
                let pen = Pen()
                pen.moveTo(cx - w / 2.0 + mm, top)
                pen.lineTo(cx + w / 2.0 - mm, top)
                pen.lineTo(cx + w / 2.0, cy)
                pen.lineTo(cx + w / 2.0 - mm, top + h)
                pen.lineTo(cx - w / 2.0 + mm, top + h)
                pen.lineTo(cx - w / 2.0, cy)
                pen.close()
                group.append(.path(DrawOp.Path(NodeShapes.shiftCommands(pen.commands, sx, sy), shadow, nil)))
                group.append(.path(DrawOp.Path(pen.commands, fillRef, border)))
                hit = .polygon(HitShape.Polygon(pen.points))
            default:
                var pts: [Point] = []
                if let g = laid.outline[i] {
                    for part in g.parts {
                        if case .path(let path) = part {
                            group.append(.path(DrawOp.Path(NodeShapes.shiftCommands(path.commands, cx + sx, cy + sy), shadow, nil)))
                        }
                    }
                    for part in g.parts {
                        if case .path(let path) = part {
                            group.append(.path(DrawOp.Path(NodeShapes.shiftCommands(path.commands, cx, cy), fillRef, border)))
                        }
                    }
                    for pt in g.outline { pts.append(Point(pt.x + cx, pt.y + cy)) }
                }
                hit = .polygon(HitShape.Polygon(pts))
            }
            group.append(.text(SceneText.centered(requests[i], measured[i], centerX: cx, centerY: cy, color: .token(labelColor(node.section)))))
            nodeOps[i] = .group(DrawOp.Group(node.elementId, group))
            nodeElements.append(SceneElement(node.elementId, .node, b, hit, nil, LabelText.oneLine(node.text), i, nil, node.range))
        }
        for i in 1..<max(n, 1) where i < n {
            if let op = nodeOps[i] { ops.append(op) }
        }
        if n > 0, let op = nodeOps[0] { ops.append(op) }

        let elements = nodeElements + edgeElements
        let source = theme.sources.overrides(sourceTheme(model))
        return Scene(
            laid.width, laid.height, palette(theme, false, source, control), palette(theme, true, source, control), ops, elements, report,
            accessibilityTitle: model.title, accessibilityDescription: nil, sourceTheme: source
        )
    }

    /// The link to node `k`'s element id: `edge:` + node `k`'s, as `MindmapEdge.elementId`.
    private static func edgeId(_ model: MindmapModel, _ k: Int) -> String {
        // parity: drops the five ASCII scalars of node:, five UTF-16 units.
        "edge:" + String(model.nodes[k].elementId.unicodeScalars.dropFirst(5))
    }

    private static func sourceTheme(_ model: MindmapModel) -> [ThemeOverride] {
        model.themeVariables.map { ThemeOverride($0.name, $0.value, range: $0.range) }
    }

    private static func mn(_ a: Double, _ b: Double) -> Double { a < b ? a : b }

    private static func mx(_ a: Double, _ b: Double) -> Double { a > b ? a : b }

    private static func ab(_ a: Double) -> Double { a < 0.0 ? -a : a }
}
