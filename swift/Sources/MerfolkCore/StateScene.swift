// A state diagram's scene: internal. merfolk's drawing of what StateLayout.swift laid out, after the
// drawing half of Pele's state renderer (src/diagrams/state/render.ts at 3a2f075: which shapes, in
// which order, the title bar, the lines between regions, the note's folded corner), in neo-lite's
// tokens. Port changes line by line to StateScene.kt. Arithmetic only (tools/check-float-ops.sh).
//
// Draw order: composite states (outer before inner) with their titles and region lines, then the
// edges, then the edge labels, then the states, then the notes. Elements: drawn states and notes in
// model order, then the edges in model order, then the composite states in model order.

enum StateScene {
    private static let corner = 10.0
    private static let fold = 8.0
    private static let curvePieces = 8
    private static let labelPatchX = 8.0

    /// The note's colours: a palette slot whose colours are Mermaid's note colours (yellow, `#FACC15`).
    private static let noteSlot = 7

    private static func key(_ s: String) -> [UInt16] { Array(s.utf16) }

    static func build(_ model: StateModel, _ laidOut: StateLaidOut, _ theme: Theme, _ report: AdaptationReport, _ control: Control) -> Scene {
        let g = theme.geometry
        let views = laidOut.views
        let cnodes = laidOut.nodes
        let lineColor = ColorRef.token(Tokens.lineColor)
        let textColor = ColorRef.token(Tokens.nodeTextColor)
        let background = ColorRef.token(Tokens.background)
        let nodeFill = ColorRef.token(Tokens.mainBkg)
        let nodeBorder = ColorRef.token(Tokens.nodeBorder)
        let shadow = ColorRef.token(Tokens.shadowColor)
        let sx = g.shadowOffsetX
        let sy = g.shadowOffsetY

        var clusterOps: [DrawOp] = []
        var edgeOps: [DrawOp] = []
        var labelOps: [DrawOp] = []
        var nodeOps: [DrawOp] = []
        var noteOps: [DrawOp] = []
        var nodeElements = [SceneElement?](repeating: nil, count: model.nodes.count)
        var clusterElements = [SceneElement?](repeating: nil, count: model.nodes.count)

        var idIndex: [[UInt16]: Int] = [:] // lookup only, never iterated
        for k in 0..<model.nodes.count { idIndex[key(model.nodes[k].id)] = k }

        // The last `click` for each state.
        var links: [[UInt16]: StateLink] = [:] // lookup only, never iterated
        for link in model.links { links[key(link.id)] = link }

        // Dividers by the composite state they are in.
        var dividersOf: [Int: [StateDivider]] = [:] // lookup only, never iterated
        for d in laidOut.dividers { dividersOf[d.owner, default: []].append(d) }

        for i in laidOut.order {
            if !control.charge(1) { break }
            let view = views[i]
            if view.node < 0 || view.kind >= StateKind.region { continue }
            let node = model.nodes[view.node]
            let c = cnodes[i]
            let style = view.style
            let fill = paint(style.fill, nodeFill)
            let border = stroke(style, nodeBorder, g.strokeWidth)
            let color = literal(style.color) ?? textColor
            let w = view.w
            let h = view.h
            let x = c.x - w / 2.0
            let y = c.y - h / 2.0
            var ops: [DrawOp] = []
            var hit = HitShape.roundedRect(HitShape.RoundedRect(Box(x, y, w, h), 0.0))
            var bounds = Box(x, y, w, h)
            switch view.kind {
            case StateKind.composite:
                let left = c.x - c.w / 2.0
                let top = c.y - c.h / 2.0
                let slot = node.colorIndex
                let groupFill = paint(style.fill, slot.map { ColorRef.token(Tokens.clusterFill($0 % Tokens.clusterSlots)) } ?? background)
                let groupColor = slot.map { ColorRef.token(Tokens.clusterBorder($0 % Tokens.clusterSlots)) } ?? nodeBorder
                let groupBorder = stroke(style, groupColor, g.clusterStrokeWidth)
                if groupFill != nil { ops.append(.rect(DrawOp.Rect(left + sx, top + sy, c.w, c.h, corner, shadow, nil))) }
                ops.append(.rect(DrawOp.Rect(left, top, c.w, c.h, corner, groupFill, groupBorder)))
                if view.titleH > 0.0, let label = view.label {
                    let rule = groupBorder ?? Stroke(groupColor, g.clusterStrokeWidth, [])
                    ops.append(.path(DrawOp.Path([.moveTo(x: left, y: top + view.titleH), .lineTo(x: left + c.w, y: top + view.titleH)], nil, rule)))
                    let titleColor = literal(style.color) ?? ColorRef.token(Tokens.titleColor)
                    ops.append(.text(SceneText.centered(label.request, label.measured, centerX: view.titleX, centerY: top + view.titleH / 2.0, color: titleColor)))
                }
                if let dividers = dividersOf[i] {
                    let dash = Stroke(groupColor, g.clusterStrokeWidth, [4.0, 4.0])
                    for d in dividers {
                        if let box = d.box {
                            ops.append(.rect(DrawOp.Rect(box.x, box.y, box.width, box.height, corner, nil, dash)))
                        } else {
                            ops.append(.path(DrawOp.Path([.moveTo(x: d.x1, y: d.y1), .lineTo(x: d.x2, y: d.y2)], nil, dash)))
                        }
                    }
                }
                clusterOps.append(.group(DrawOp.Group(node.elementId, ops)))
                let box = Box(left, top, c.w, c.h)
                clusterElements[view.node] = SceneElement(
                    node.elementId, .cluster, box, .roundedRect(HitShape.RoundedRect(box, corner)), nil,
                    speakable(node.label), 0, parentOf(model, node, idIndex), node.range
                )
                continue
            case StateKind.start:
                ops.append(SceneMarkers.stateStart(c.x, c.y, fill: paint(style.fill, lineColor) ?? lineColor, radius: 7.0))
                hit = .ellipse(HitShape.Ellipse(c.x, c.y, 7.0, 7.0))
            case StateKind.end:
                let ring = paint(style.stroke, lineColor) ?? lineColor
                ops.append(contentsOf: SceneMarkers.stateEnd(c.x, c.y, ring: ring, dot: paint(style.fill, lineColor) ?? lineColor, inside: background, radius: 8.0))
                hit = .ellipse(HitShape.Ellipse(c.x, c.y, 9.0, 9.0))
            case StateKind.choice:
                let points = diamond(c.x, c.y, w / 2.0, h / 2.0)
                if fill != nil {
                    var shifted: [Point] = []
                    for p in points { shifted.append(Point(p.x + sx, p.y + sy)) }
                    ops.append(polygon(shifted, shadow, nil))
                }
                ops.append(polygon(points, fill, border))
                hit = .polygon(HitShape.Polygon(points))
            case StateKind.fork, StateKind.join:
                ops.append(.rect(DrawOp.Rect(x, y, w, h, 2.0, paint(style.fill, lineColor), nil)))
            case StateKind.note:
                let noteFill = ColorRef.token(Tokens.clusterFill(noteSlot))
                let noteBorder = Stroke(ColorRef.token(Tokens.clusterBorder(noteSlot)), g.clusterStrokeWidth, [])
                let r = x + w
                let b = y + h
                let foldX = r - fold
                let cornerY = y + fold
                ops.append(
                    .path(
                        DrawOp.Path(
                            [.moveTo(x: x, y: y), .lineTo(x: foldX, y: y), .lineTo(x: r, y: cornerY), .lineTo(x: r, y: b), .lineTo(x: x, y: b), .close],
                            noteFill, noteBorder
                        )
                    )
                )
                ops.append(.path(DrawOp.Path([.moveTo(x: foldX, y: y), .lineTo(x: foldX, y: cornerY), .lineTo(x: r, y: cornerY)], nil, noteBorder)))
                if let label = view.label {
                    ops.append(.text(SceneText.centered(label.request, label.measured, centerX: c.x, centerY: c.y, color: textColor)))
                }
            default:
                let radius = corner < h / 2.0 ? corner : h / 2.0
                if fill != nil { ops.append(.rect(DrawOp.Rect(x + sx, y + sy, w, h, radius, shadow, nil))) }
                ops.append(.rect(DrawOp.Rect(x, y, w, h, radius, fill, border)))
                hit = .roundedRect(HitShape.RoundedRect(Box(x, y, w, h), radius))
                let label = view.label
                if view.kind == StateKind.state {
                    if let label { ops.append(.text(SceneText.centered(label.request, label.measured, centerX: c.x, centerY: c.y, color: color))) }
                } else {
                    let lh = label?.measured.height ?? 0.0
                    var at = y + 10.0 + lh
                    let rule = border ?? Stroke(nodeBorder, g.strokeWidth, [])
                    ops.append(.path(DrawOp.Path([.moveTo(x: x, y: at + 6.0), .lineTo(x: x + w, y: at + 6.0)], nil, rule)))
                    if let label {
                        ops.append(.text(SceneText.centered(label.request, label.measured, centerX: c.x, centerY: at - lh / 2.0, color: color)))
                    }
                    at += 14.0
                    for line in view.lines {
                        ops.append(.text(SceneText.centered(line.request, line.measured, centerX: c.x, centerY: at + line.measured.height / 2.0, color: color)))
                        at += line.measured.height
                    }
                }
            }
            if view.kind == StateKind.start || view.kind == StateKind.end { bounds = Box(c.x - 9.0, c.y - 9.0, 18.0, 18.0) }
            if view.kind == StateKind.note {
                noteOps.append(.group(DrawOp.Group(node.elementId, ops)))
            } else {
                nodeOps.append(.group(DrawOp.Group(node.elementId, ops)))
            }
            let link = links[key(node.id)]
            let click = link.flatMap { l in LinkUrl.format(Array(unquote(l.url).utf16)).map { FlowClick(link: $0, target: "_blank", callback: nil, callbackArgs: []) } }
            let tooltip = link.flatMap { l -> String? in
                let t = unquote(l.tooltip)
                return t.isEmpty ? nil : t
            }
            nodeElements[view.node] = SceneElement(
                node.elementId, .node, bounds, hit, nil, spoken(node, view.kind), 0,
                parentOf(model, node, idIndex), node.range, click: click, tooltip: tooltip
            )
        }

        var edgeElements: [SceneElement] = []
        edgeElements.reserveCapacity(laidOut.routes.count)
        for route in laidOut.routes {
            if !control.charge(1) { break }
            let edge = model.edges[route.edge]
            var hitPoints: [Point] = []
            let commands = commands(route.path, &hitPoints)
            var bounds = hitPoints
            var ops: [DrawOp] = []
            if edge.isNote {
                ops.append(.path(DrawOp.Path(commands, nil, Stroke(nodeBorder, g.clusterStrokeWidth, [3.0, 4.0]))))
            } else {
                ops.append(.path(DrawOp.Path(commands, nil, Stroke(lineColor, g.strokeWidth, []))))
                let p = route.path
                let marker = SceneMarkers.place(.barb, p.ex, p.ey, p.edx, p.edy, line: lineColor, background: background, lineWidth: g.strokeWidth)
                ops.append(contentsOf: marker.ops)
                bounds.append(contentsOf: marker.points)
                hitPoints.append(Point(p.ex, p.ey))
            }
            edgeOps.append(.group(DrawOp.Group(edge.elementId, ops)))
            var labelBox: Box?
            if let label = route.label {
                let text = SceneText.centered(label.request, label.measured, centerX: route.labelX, centerY: route.labelY, color: textColor)
                labelOps.append(
                    .group(DrawOp.Group(edge.elementId, SceneText.withBackground(text, fill: ColorRef.token(Tokens.edgeLabelBackground), paddingX: labelPatchX / 2.0, paddingY: 0.0)))
                )
                let box = SceneText.backgroundBox(text, paddingX: labelPatchX / 2.0, paddingY: 0.0)
                labelBox = box
                bounds.append(Point(box.x, box.y))
                bounds.append(Point(box.x + box.width, box.y + box.height))
            }
            var said = endWords(model, laidOut, route.src) + " to " + endWords(model, laidOut, route.dst)
            if let l = edge.label, !l.isEmpty { said = said + ": " + speakable(l) }
            edgeElements.append(
                SceneElement(
                    edge.elementId, .edge, boundsOf(bounds), .polyline(HitShape.Polyline(hitPoints, g.strokeWidth / 2.0)), labelBox, said, 0, nil,
                    edge.range
                )
            )
        }

        var ops: [DrawOp] = []
        ops.reserveCapacity(clusterOps.count + edgeOps.count + labelOps.count + nodeOps.count + noteOps.count)
        ops.append(contentsOf: clusterOps)
        ops.append(contentsOf: edgeOps)
        ops.append(contentsOf: labelOps)
        ops.append(contentsOf: nodeOps)
        ops.append(contentsOf: noteOps)
        // Elements in table order; reading order is the table's.
        var table: [SceneElement] = []
        for e in nodeElements { if let e { table.append(e) } }
        table.append(contentsOf: edgeElements)
        for e in clusterElements { if let e { table.append(e) } }
        var elements: [SceneElement] = []
        elements.reserveCapacity(table.count)
        for k in 0..<table.count {
            let e = table[k]
            elements.append(
                SceneElement(
                    e.id, e.kind, e.bounds, e.hitShape, e.labelBounds, e.accessibilityLabel, k, e.parent, e.sourceRange, click: e.click,
                    tooltip: e.tooltip
                )
            )
        }
        let sourceTheme = sourceTheme(model)
        var light = theme.light
        var dark = theme.dark
        if !sourceTheme.isEmpty {
            light = ThemeResolver.resolve(false, [], sourceTheme).palette(theme.light)
            dark = ThemeResolver.resolve(true, [], sourceTheme).palette(theme.dark)
        }
        return Scene(
            laidOut.width, laidOut.height, light, dark, ops, elements, report, accessibilityTitle: model.accTitle ?? model.title,
            accessibilityDescription: model.accDescr, sourceTheme: sourceTheme
        )
    }

    /// The source's `themeVariables` as theme overrides.
    static func sourceTheme(_ model: StateModel) -> [ThemeOverride] {
        if model.themeVariables.isEmpty { return [] }
        var out: [ThemeOverride] = []
        for v in model.themeVariables { out.append(ThemeOverride(v.name, v.value, range: v.range)) }
        return out
    }

    /// The element id of the composite state `node` is in (through regions and notes' groups), or nil.
    private static func parentOf(_ model: StateModel, _ node: StateNode, _ idIndex: [[UInt16]: Int]) -> String? {
        var parent = node.parent
        var hops = 0
        while let current = parent, hops <= model.nodes.count {
            guard let at = idIndex[key(current)] else { return nil }
            let p = model.nodes[at]
            if p.isGroup && p.shape == .composite { return p.elementId }
            // A note's group is at the top level; the note reads as inside its state's composite state.
            if p.shape == .noteGroup, let owner = node.noteFor {
                parent = idIndex[key(owner)].flatMap { model.nodes[$0].parent }
            } else {
                parent = p.parent
            }
            hops += 1
        }
        return nil
    }

    private static func spoken(_ node: StateNode, _ kind: Int) -> String {
        switch kind {
        case StateKind.start: return "start"
        case StateKind.end: return "end"
        case StateKind.fork: return "fork " + node.id
        case StateKind.join: return "join " + node.id
        case StateKind.choice: return "choice " + node.id
        case StateKind.note: return "note: " + speakable(node.label)
        default:
            var s = speakable(MarkdownLabel.parse(node.label).text)
            for d in node.descriptions { s = s + ", " + speakable(MarkdownLabel.parse(d).text) }
            return s
        }
    }

    private static func endWords(_ model: StateModel, _ laidOut: StateLaidOut, _ view: Int) -> String {
        // An anchor inside a composite state reads as the composite.
        var at = view
        var hops = 0
        while laidOut.views[at].node < 0 && hops <= laidOut.views.count {
            at = laidOut.nodes[at].parent
            if at < 0 { return "" }
            hops += 1
        }
        let v = laidOut.views[at]
        if v.node < 0 { return "" }
        return spoken(model.nodes[v.node], v.kind)
    }

    /// Mermaid keeps the quotes of a click statement's strings and strips them when it draws.
    private static func unquote(_ text: String) -> String {
        let u = Array(text.utf16)
        var from = 0
        var to = u.count
        while from < to && u[from] == ch("\"") { from += 1 }
        while to > from && u[to - 1] == ch("\"") { to -= 1 }
        return utf16String(u[from..<to])
    }

    private static func literal(_ color: Rgba?) -> ColorRef? { color.map { .literal($0) } }

    private static func paint(_ color: Rgba?, _ token: ColorRef) -> ColorRef? {
        guard let color else { return token }
        if color.alpha == 0 { return nil }
        return .literal(color)
    }

    private static func stroke(_ style: ResolvedStyle, _ token: ColorRef, _ width: Double) -> Stroke? {
        guard let color = paint(style.stroke, token) else { return nil }
        let w = style.strokeWidth ?? width
        if w <= 0.0 { return nil }
        return Stroke(color, w, style.strokeDash ?? [])
    }

    private static func speakable(_ label: String) -> String {
        utf16String(label.utf16.map { $0 == ch("\n") ? ch(" ") : $0 })
    }

    private static func polygon(_ points: [Point], _ fill: ColorRef?, _ stroke: Stroke?) -> DrawOp {
        var commands: [PathCommand] = []
        for k in 0..<points.count {
            let p = points[k]
            commands.append(k == 0 ? .moveTo(x: p.x, y: p.y) : .lineTo(x: p.x, y: p.y))
        }
        commands.append(.close)
        return .path(DrawOp.Path(commands, fill, stroke))
    }

    private static func diamond(_ cx: Double, _ cy: Double, _ hw: Double, _ hh: Double) -> [Point] {
        [Point(cx, cy - hh), Point(cx + hw, cy), Point(cx, cy + hh), Point(cx - hw, cy)]
    }

    private static func boundsOf(_ points: [Point]) -> Box {
        guard let first = points.first else { return Box(0.0, 0.0, 0.0, 0.0) }
        var minX = first.x
        var minY = first.y
        var maxX = first.x
        var maxY = first.y
        for p in points {
            if p.x < minX { minX = p.x }
            if p.y < minY { minY = p.y }
            if p.x > maxX { maxX = p.x }
            if p.y > maxY { maxY = p.y }
        }
        return Box(minX, minY, maxX - minX, maxY - minY)
    }

    /// `path` as scene commands; `hit` gets its points, each curve as `curvePieces` straight pieces.
    private static func commands(_ path: EdgePath, _ hit: inout [Point]) -> [PathCommand] {
        var out: [PathCommand] = []
        var a = 0
        var atX = 0.0
        var atY = 0.0
        let args = path.args
        func arg(_ i: Int) -> Double { i >= 0 && i < args.count ? args[i] : 0.0 }
        for op in path.ops {
            if op == PathOp.MOVE || op == PathOp.LINE {
                let x = arg(a)
                let y = arg(a + 1)
                a += 2
                out.append(op == PathOp.MOVE ? .moveTo(x: x, y: y) : .lineTo(x: x, y: y))
                hit.append(Point(x, y))
                atX = x
                atY = y
                continue
            }
            let x1: Double
            let y1: Double
            let x2: Double
            let y2: Double
            let x: Double
            let y: Double
            if op == PathOp.CUBIC {
                x1 = arg(a)
                y1 = arg(a + 1)
                x2 = arg(a + 2)
                y2 = arg(a + 3)
                x = arg(a + 4)
                y = arg(a + 5)
                a += 6
            } else {
                let qx = arg(a)
                let qy = arg(a + 1)
                x = arg(a + 2)
                y = arg(a + 3)
                a += 4
                x1 = atX + (qx - atX) * 2.0 / 3.0
                y1 = atY + (qy - atY) * 2.0 / 3.0
                x2 = x + (qx - x) * 2.0 / 3.0
                y2 = y + (qy - y) * 2.0 / 3.0
            }
            out.append(.cubicTo(x1: x1, y1: y1, x2: x2, y2: y2, x: x, y: y))
            for k in 1...curvePieces {
                let t = Double(k) / Double(curvePieces)
                let u = 1.0 - t
                let b0 = u * u * u
                let b1 = 3.0 * u * u * t
                let b2 = 3.0 * u * t * t
                let b3 = t * t * t
                hit.append(Point(b0 * atX + b1 * x1 + b2 * x2 + b3 * x, b0 * atY + b1 * y1 + b2 * y2 + b3 * y))
            }
            atX = x
            atY = y
        }
        return out
    }
}
