// Builds the scene from a planned layout: internal tier (`package` access, Kotlin's @MerfolkInternal).
// Port changes line by line to SceneBuilder.kt. Arithmetic and sqrt only (tools/check-float-ops.sh).
//
// Edges are drawn as Pele draws them: `routePath` turns a route into curves (in the edge's curve:
// `linkStyle … interpolate` or edge data's `curve`, else `linkStyle default`'s, else the config's),
// leaving room at each end for its mark, and `loopPath` draws a self-loop. The marks are merfolk's
// (neo's `-margin` markers: arrowheads, circles and crosses, at either end), in the line's colour.
// Invisible links are laid out but only their labels are drawn.
//
// Element styles (`classDef`, `style`, `linkStyle`, resolved by the planner) are literal colours over
// the theme's tokens: fill, outline colour, width and dash, and label colour, size, weight and slant.
//
// Swift notes: ids are keyed by their UTF-16 code units, as the parser keys them. Kotlin's
// `sortedWith` is stable; the sorts here go through StableSort, with comparators that break every
// tie, so any correct sort would agree.

package enum SceneBuilder {
    /// Label text weight. Mermaid's flowchart labels use the regular weight.
    package static let labelWeight = 400

    /// How many straight pieces each curve of an edge becomes in its hit shape.
    package static let curvePieces = 8

    /// How far the patch behind a cluster title that an edge runs through reaches past the text.
    package static let titlePatch = 2.0

    /// The scene for `planned`. Charges `control` one unit per element; once it says stop, the rest is
    /// left out, so check ``Control/stopReason`` before using the scene (``Merfolk/scene(_:_:_:control:)`` does).
    package static func build(_ planned: PlannedLayout, _ theme: Theme, _ control: Control = Control()) -> Scene {
        let model = planned.model
        let layout = planned.layout
        let g = theme.geometry
        let lineColor = ColorRef.token(Tokens.lineColor)
        let textColor = ColorRef.token(Tokens.nodeTextColor)
        let shadow = ColorRef.token(Tokens.shadowColor)
        let sx = g.shadowOffsetX
        let sy = g.shadowOffsetY
        let nn = model.nodes.count
        let nc = model.clusters.count

        // Ends by id: a node i is i, a cluster j is nodes + j.
        var endIndex: [[UInt16]: Int] = [:] // lookup only, never iterated
        for i in 0..<nn { endIndex[Array(model.nodes[i].id.utf16)] = i }
        for j in 0..<nc { endIndex[Array(model.clusters[j].id.utf16)] = nn + j }
        var clusterIndex: [[UInt16]: Int] = [:] // lookup only, never iterated
        for j in 0..<nc { clusterIndex[Array(model.clusters[j].id.utf16)] = j }

        var clusterOps: [DrawOp] = []
        var edgeOps: [DrawOp] = []
        var titleOps: [DrawOp] = []
        var labelOps: [DrawOp] = []
        var nodeOps: [DrawOp] = []
        var nodeElements: [SceneElement] = []
        var edgeElements: [SceneElement] = []
        var clusterElements: [SceneElement] = []
        // The flow drawn, which the planner may have flipped from the model's.
        let reading = readingOrder(model, layout, planned.direction)
        let baseCurve = model.defaultInterpolate ?? model.config.curve

        // Clusters, outer before inner: by depth, then last closed first (Pele's order).
        let slot = colorSlots(model)
        var depth = [Int](repeating: 0, count: nc)
        for j in 0..<nc {
            var d = 0
            var p = model.clusters[j].parent
            while let parent = p, d <= nc {
                d += 1
                guard let k = clusterIndex[Array(parent.utf16)] else { break }
                p = model.clusters[k].parent
            }
            depth[j] = d
        }
        var sortedClusters: [Int] = []
        sortedClusters.reserveCapacity(nc)
        for j in stride(from: nc - 1, through: 0, by: -1) { sortedClusters.append(j) }
        StableSort.sort(&sortedClusters, 0, sortedClusters.count) { a, b in
            depth[a] != depth[b] ? (depth[a] < depth[b] ? -1 : 1) : (b < a ? -1 : b > a ? 1 : 0)
        }
        for j in sortedClusters {
            if !control.charge(1) { break }
            let cluster = model.clusters[j]
            let placed = layout.clusters[j]
            let box = placed.box
            let style = planned.clusterStyle(j)
            let fill = paint(style.fill, ColorRef.token(Tokens.clusterFill(slot[j])))
            let border = stroke(style, ColorRef.token(Tokens.clusterBorder(slot[j])), g.clusterStrokeWidth, [])
            var ops: [DrawOp] = []
            ops.reserveCapacity(3)
            if fill != nil { ops.append(.rect(DrawOp.Rect(box.x + sx, box.y + sy, box.width, box.height, 0.0, shadow, nil))) }
            ops.append(.rect(DrawOp.Rect(box.x, box.y, box.width, box.height, 0.0, fill, border)))
            if let title = planned.clusterTitles[j] {
                let request = labelRequest(planned.labels, planned.labels.clusterRequest, j)
                let titleColor = literal(style.color) ?? ColorRef.token(Tokens.titleColor)
                let text = text(cluster.title, title, placed.titleX, placed.titleY, theme, titleColor, request)
                if placed.titleOverEdges {
                    // An edge runs through the title wherever it goes: draw it over the edges, on a
                    // patch of the cluster's fill, so the line stops short of the letters.
                    let b = text.box
                    let patch = DrawOp.rect(DrawOp.Rect(b.x - titlePatch, b.y, b.width + 2 * titlePatch, b.height, 0.0, fill, nil))
                    titleOps.append(.group(DrawOp.Group(cluster.elementId, fill == nil ? [.text(text)] : [patch, .text(text)])))
                } else {
                    ops.append(.text(text))
                }
            }
            clusterOps.append(.group(DrawOp.Group(cluster.elementId, ops)))
        }

        // How far from each side of each node and cluster its edges start to turn: as far as the
        // largest mark there needs, so that none turns sooner than its neighbour (Pele's sideReach).
        // Invisible links take no part, as in Pele.
        var reach: [Int: Double] = [:] // lookup only, never iterated
        for e in model.edges.indices {
            let edge = model.edges[e]
            let routed = layout.edges[e]
            if routed.loop >= 0 || routed.points.count < 2 || edge.stroke == .invisible { continue }
            if edge.head != .none && routed.endSide >= 0, let to = endIndex[Array(edge.to.utf16)] {
                let key = to * 4 + routed.endSide
                let r = markReach(edge.head, false, g) + LEAD
                if r > (reach[key] ?? 0.0) { reach[key] = r }
            }
            if edge.startHead != .none && routed.startSide >= 0, let from = endIndex[Array(edge.from.utf16)] {
                let key = from * 4 + routed.startSide
                let r = markReach(edge.startHead, true, g) + LEAD
                if r > (reach[key] ?? 0.0) { reach[key] = r }
            }
        }
        func reachOf(_ end: Int, _ side: Int) -> Double { side >= 0 && end >= 0 ? (reach[end * 4 + side] ?? 0.0) : 0.0 }

        for e in model.edges.indices {
            if !control.charge(1) { break }
            let edge = model.edges[e]
            // Nothing to draw, hit or read out: no element (scene choice 12).
            if !hasElement(edge) { continue }
            let routed = layout.edges[e]
            let style = planned.edgeStyle(e)
            let width = style.strokeWidth ?? (edge.stroke == .thick ? g.thickStrokeWidth : g.strokeWidth)
            let dash = style.strokeDash ?? (edge.stroke == .dotted ? [g.dottedDash, g.dottedGap] : [])
            // `stroke:none` hides the line and its marks.
            let edgeColor = paint(style.stroke, lineColor)
            let startTrim = markInset(edge.startHead, g)
            let endTrim = markInset(edge.head, g)
            let from = endIndex[Array(edge.from.utf16)] ?? -1
            let to = endIndex[Array(edge.to.utf16)] ?? -1
            let path: EdgePath?
            if edge.stroke == .invisible {
                // Laid out like any other edge, but not drawn (Mermaid's `edge-thickness-invisible`).
                path = nil
            } else if routed.loop >= 0 {
                let looped = loop(from, routed, layout, nn, theme, endTrim)
                if let looped, startTrim > 0.0 {
                    path = trimLoopStart(looped, startTrim)
                } else {
                    path = looped
                }
            } else if routed.points.count >= 2 && routed.axes.count == routed.points.count {
                var route = [Double](repeating: 0.0, count: routed.points.count * 3)
                for k in routed.points.indices {
                    route[3 * k] = routed.points[k].x
                    route[3 * k + 1] = routed.points[k].y
                    route[3 * k + 2] = Double(routed.axes[k])
                }
                path = routePath(
                    route, edge.interpolate ?? baseCurve, startTrim, endTrim, startReach: reachOf(from, routed.startSide),
                    endReach: reachOf(to, routed.endSide)
                )
            } else {
                path = nil
            }
            var ops: [DrawOp] = []
            ops.reserveCapacity(3)
            var hitPoints: [Point] = []
            var boundsPoints: [Point] = []
            if let path {
                ops.append(.path(DrawOp.Path(commands(path, &hitPoints), nil, edgeColor.map { Stroke($0, width, dash) })))
                boundsPoints.append(contentsOf: hitPoints)
                // The line stops short of a mark, under it; the hit shape reaches the end. A hidden line's
                // marks are not drawn but still count towards the bounds.
                var markOps: [DrawOp] = []
                let markColor = edgeColor ?? lineColor
                if edge.startHead != .none {
                    mark(edge.startHead, true, path.sx, path.sy, path.sdx, path.sdy, g, markColor, &markOps, &boundsPoints)
                    hitPoints.insert(Point(path.sx, path.sy), at: 0)
                }
                if edge.head != .none {
                    mark(edge.head, false, path.ex, path.ey, path.edx, path.edy, g, markColor, &markOps, &boundsPoints)
                    hitPoints.append(Point(path.ex, path.ey))
                }
                if edgeColor != nil { ops.append(contentsOf: markOps) }
            }
            edgeOps.append(.group(DrawOp.Group(edge.elementId, ops)))

            let label = routed.label
            let measured = planned.edgeLabels[e]
            if let label, let measured, let edgeLabel = edge.label {
                var labelGroup: [DrawOp] = []
                labelGroup.reserveCapacity(2)
                labelGroup.append(
                    .rect(DrawOp.Rect(label.x, label.y, label.width, label.height, 0.0, ColorRef.token(Tokens.edgeLabelBackground), nil))
                )
                let request = labelRequest(planned.labels, planned.labels.edgeRequest, e)
                let color = literal(style.color) ?? textColor
                labelGroup.append(
                    .text(text(edgeLabel, measured, label.x + label.width / 2.0, label.y + label.height / 2.0, theme, color, request))
                )
                labelOps.append(.group(DrawOp.Group(edge.elementId, labelGroup)))
                boundsPoints.append(Point(label.x, label.y))
                boundsPoints.append(Point(label.x + label.width, label.y + label.height))
            }
            var spoken = endLabel(model, from) + " to " + endLabel(model, to) + markWords(edge)
            if let edgeLabel = edge.label { spoken = spoken + ": " + speakable(edgeLabel) }
            edgeElements.append(
                SceneElement(
                    edge.elementId, .edge, boundsOf(boundsPoints),
                    .polyline(HitShape.Polyline(hitPoints, width / 2.0)), label, spoken,
                    reading[nn + nc + e], nil, edge.range
                )
            )
        }

        let nodeFill = ColorRef.token(Tokens.mainBkg)
        let nodeBorder = ColorRef.token(Tokens.nodeBorder)
        for i in model.nodes.indices {
            if !control.charge(1) { break }
            let node = model.nodes[i]
            let placed = layout.nodes[i]
            let input = planned.shapes[i]
            let style = planned.nodeStyle(i)
            let fill = paint(style.fill, nodeFill)
            let border = stroke(style, nodeBorder, g.strokeWidth, [])
            // A shape with no fill casts no shadow (Mermaid's drop shadow follows what is drawn).
            let nodeShadow: ColorRef? = fill == nil ? nil : shadow
            let x = placed.centerX - placed.width / 2.0
            let y = placed.centerY - placed.height / 2.0
            var ops: [DrawOp] = []
            ops.reserveCapacity(3)
            let hit: HitShape
            if let geometry = input.geometry {
                let hitShape = shapeOps(geometry, input, placed, theme, &ops)
                if geometry.showLabel && !node.label.isEmpty {
                    let request = labelRequest(planned.labels, planned.labels.nodeRequest, i)
                    ops.append(.text(text(
                        node.label, planned.nodeLabels[i], placed.centerX + geometry.labelX, placed.centerY + geometry.labelY, theme,
                        textColor, request)))
                }
                nodeOps.append(.group(DrawOp.Group(node.elementId, ops)))
                nodeElements.append(
                    SceneElement(
                        node.elementId, .node, Box(x, y, placed.width, placed.height), hitShape, nil,
                        speakable(node.label), reading[i], parentId(model, node.parent, clusterIndex), node.range
                    )
                )
                continue
            }
            switch node.shape {
            case .diamond:
                let points = diamond(placed.centerX, placed.centerY, placed.width / 2.0, placed.height / 2.0)
                var shifted: [Point] = []
                shifted.reserveCapacity(4)
                for p in points { shifted.append(Point(p.x + sx, p.y + sy)) }
                if let nodeShadow { ops.append(polygon(shifted, nodeShadow, nil)) }
                ops.append(polygon(points, fill, border))
                hit = .polygon(HitShape.Polygon(points))
            case .circle:
                let rx = placed.width / 2.0
                let ry = placed.height / 2.0
                if let nodeShadow { ops.append(.ellipse(DrawOp.Ellipse(placed.centerX + sx, placed.centerY + sy, rx, ry, nodeShadow, nil))) }
                ops.append(.ellipse(DrawOp.Ellipse(placed.centerX, placed.centerY, rx, ry, fill, border)))
                hit = .ellipse(HitShape.Ellipse(placed.centerX, placed.centerY, rx, ry))
            default:
                let r = Outline.clampRadius(input.cornerRadius, placed.width / 2.0, placed.height / 2.0)
                if let nodeShadow { ops.append(.rect(DrawOp.Rect(x + sx, y + sy, placed.width, placed.height, r, nodeShadow, nil))) }
                ops.append(.rect(DrawOp.Rect(x, y, placed.width, placed.height, r, fill, border)))
                hit = .roundedRect(HitShape.RoundedRect(Box(x, y, placed.width, placed.height), r))
            }
            let request = labelRequest(planned.labels, planned.labels.nodeRequest, i)
            let color = literal(style.color) ?? textColor
            ops.append(.text(text(node.label, planned.nodeLabels[i], placed.centerX, placed.centerY, theme, color, request)))
            nodeOps.append(.group(DrawOp.Group(node.elementId, ops)))
            nodeElements.append(
                SceneElement(
                    node.elementId, .node, Box(x, y, placed.width, placed.height), hit, nil,
                    speakable(node.label), reading[i], parentId(model, node.parent, clusterIndex), node.range,
                    click: node.click, tooltip: node.tooltip
                )
            )
        }

        for j in 0..<nc {
            if !control.charge(1) { break }
            let cluster = model.clusters[j]
            let box = layout.clusters[j].box
            clusterElements.append(
                SceneElement(
                    cluster.elementId, .cluster, box, .roundedRect(HitShape.RoundedRect(box, 0.0)), nil,
                    speakable(cluster.title), reading[nn + j], parentId(model, cluster.parent, clusterIndex), cluster.range
                )
            )
        }

        var ops: [DrawOp] = []
        ops.reserveCapacity(clusterOps.count + edgeOps.count + titleOps.count + labelOps.count + nodeOps.count)
        ops.append(contentsOf: clusterOps)
        ops.append(contentsOf: edgeOps)
        ops.append(contentsOf: titleOps)
        ops.append(contentsOf: labelOps)
        ops.append(contentsOf: nodeOps)
        var elements: [SceneElement] = []
        elements.reserveCapacity(nodeElements.count + edgeElements.count + clusterElements.count)
        elements.append(contentsOf: nodeElements)
        elements.append(contentsOf: edgeElements)
        elements.append(contentsOf: clusterElements)
        let sourceTheme = Self.sourceTheme(model)
        var light = theme.light
        var dark = theme.dark
        if !sourceTheme.isEmpty {
            light = ThemeResolver.resolve(false, [], sourceTheme).palette(theme.light)
            dark = ThemeResolver.resolve(true, [], sourceTheme).palette(theme.dark)
        }
        let title = model.accTitle ?? model.title
        return Scene(
            layout.width, layout.height, light, dark, ops, elements, planned.report, accessibilityTitle: title,
            accessibilityDescription: model.accDescr, sourceTheme: sourceTheme
        )
    }

    /// The source's `themeVariables` as theme overrides (theming doc, precedence level 3).
    package static func sourceTheme(_ model: FlowchartModel) -> [ThemeOverride] {
        let variables = model.config.themeVariables
        if variables.isEmpty { return [] }
        var out: [ThemeOverride] = []
        out.reserveCapacity(variables.count)
        for v in variables { out.append(ThemeOverride(v.name, v.value, range: v.range)) }
        return out
    }

    /// An element style's colour as a literal, or nil for the theme's.
    private static func literal(_ color: Rgba?) -> ColorRef? { color.map { ColorRef.literal($0) } }

    /// A fill or line colour: the style's literal over the theme's `token`; nil (not drawn) for `none`.
    private static func paint(_ color: Rgba?, _ token: ColorRef) -> ColorRef? {
        guard let color else { return token }
        if color.alpha == 0 { return nil }
        return .literal(color)
    }

    /// An outline: the style's colour, width and dash over the theme's; nil for `stroke:none` or no width.
    private static func stroke(_ style: ResolvedStyle, _ token: ColorRef, _ width: Double, _ dash: [Double]) -> Stroke? {
        guard let color = paint(style.stroke, token) else { return nil }
        let w = style.strokeWidth ?? width
        if w <= 0.0 { return nil }
        return Stroke(color, w, style.strokeDash ?? dash)
    }

    /// A shape from `NodeShapes` at its place: the shadows of the parts that cast one (the outline offset
    /// by the theme's shadow offset), then the parts. Returns its hit shape: the outline, or the exact
    /// box, ellipse or diamond its boundary says.
    private static func shapeOps(
        _ geometry: NodeGeometry, _ input: LayoutNodeInput, _ placed: PositionedNode, _ theme: Theme, _ ops: inout [DrawOp]
    ) -> HitShape {
        let g = theme.geometry
        let cx = placed.centerX
        let cy = placed.centerY
        let shadow = ColorRef.token(Tokens.shadowColor)
        for part in geometry.parts where part.paint.shadow {
            ops.append(partOp(part, cx + g.shadowOffsetX, cy + g.shadowOffsetY, shadow, nil))
        }
        for part in geometry.parts {
            let fill = part.paint.fill.map { ColorRef.token($0) }
            let stroke = part.paint.stroke.map { Stroke(ColorRef.token($0), g.strokeWidth, []) }
            ops.append(partOp(part, cx, cy, fill, stroke))
        }
        let hw = placed.width / 2.0
        let hh = placed.height / 2.0
        if geometry.hitBox { return .roundedRect(HitShape.RoundedRect(Box(cx - hw, cy - hh, placed.width, placed.height), 0.0)) }
        switch input.boundary {
        case .polygon:
            var points: [Point] = []
            points.reserveCapacity(geometry.outline.count)
            for p in geometry.outline { points.append(Point(p.x + cx, p.y + cy)) }
            return .polygon(HitShape.Polygon(points))
        case .ellipse:
            return .ellipse(HitShape.Ellipse(cx, cy, hw, hh))
        case .diamond:
            return .polygon(HitShape.Polygon(diamond(cx, cy, hw, hh)))
        case .box:
            return .roundedRect(HitShape.RoundedRect(Box(cx - hw, cy - hh, placed.width, placed.height), Outline.clampRadius(input.cornerRadius, hw, hh)))
        }
    }

    /// One part of a shape, its coordinates relative to (`cx`, `cy`).
    private static func partOp(_ part: ShapePart, _ cx: Double, _ cy: Double, _ fill: ColorRef?, _ stroke: Stroke?) -> DrawOp {
        switch part {
        case .path(let p): return .path(DrawOp.Path(NodeShapes.shiftCommands(p.commands, cx, cy), fill, stroke))
        case .ellipse(let e): return .ellipse(DrawOp.Ellipse(e.centerX + cx, e.centerY + cy, e.radiusX, e.radiusY, fill, stroke))
        case .rect(let r): return .rect(DrawOp.Rect(r.x + cx, r.y + cy, r.width, r.height, r.cornerRadius, fill, stroke))
        }
    }

    /// A self-loop's path (`loopPath`) on the node or cluster at `end`, with `trim` left for its arrowhead.
    private static func loop(
        _ end: Int, _ routed: PositionedEdge, _ layout: PositionedLayout, _ nn: Int, _ theme: Theme, _ trim: Double
    ) -> EdgePath? {
        if end < 0 { return nil }
        let c = CNode(0.0, 0.0, -1)
        let w: Double
        let h: Double
        if end < nn {
            let node = layout.nodes[end]
            c.x = node.centerX
            c.y = node.centerY
            w = node.width
            h = node.height
        } else {
            let box = layout.clusters[end - nn].box
            c.x = box.x + box.width / 2
            c.y = box.y + box.height / 2
            w = box.width
            h = box.height
        }
        // The label was placed by the layout; this edge only carries the path.
        return loopPath(c, w, h, routed.loop, routed.loopSideways, theme.metrics.selfLoopSize, trim, CEdge(end, end))
    }

    // ---- Edge ends ----
    //
    // The marks are neo's `-margin` markers (Mermaid 12.2.0's markers.js), drawn as scene ops: each is
    // placed from the end of the route (`x`, `y`) and the way the route runs into its node there
    // (`dx`, `dy`, a unit vector pointing into the node). An arrowhead's tip is on the outline; a
    // circle or a cross sits a little away from it, as Mermaid draws them.

    /// How far from the end of an edge its mark reaches back along it.
    private static func markReach(_ head: EdgeHead, _ atStart: Bool, _ g: ThemeGeometry) -> Double {
        switch head {
        case .none: return 0.0
        case .arrow: return atStart ? g.startArrowLength : g.arrowLength
        case .circle: return (atStart ? g.circleStartOffset : g.circleEndOffset) + g.circleRadius
        case .cross: return (atStart ? g.crossStartOffset : g.crossEndOffset) + g.crossHalf
        }
    }

    /// How far from the end of an edge its line stops, for the mark there.
    private static func markInset(_ head: EdgeHead, _ g: ThemeGeometry) -> Double {
        switch head {
        case .none: return 0.0
        case .arrow: return g.arrowLineInset
        case .circle, .cross: return g.markLineInset
        }
    }

    /// Adds the mark `head` at the end (`x`, `y`) running into its node along (`dx`, `dy`) to `ops`, and its extent to `bounds`.
    private static func mark(
        _ head: EdgeHead,
        _ atStart: Bool,
        _ x: Double,
        _ y: Double,
        _ dx: Double,
        _ dy: Double,
        _ g: ThemeGeometry,
        _ color: ColorRef,
        _ ops: inout [DrawOp],
        _ bounds: inout [Point]
    ) {
        switch head {
        case .none:
            break
        case .arrow:
            let length = atStart ? g.startArrowLength : g.arrowLength
            let half = (atStart ? g.startArrowWidth : g.arrowWidth) / 2.0
            let baseX = x - dx * length
            let baseY = y - dy * length
            let leftX = baseX - dy * half
            let leftY = baseY + dx * half
            let rightX = baseX + dy * half
            let rightY = baseY - dx * half
            var commands: [PathCommand] = []
            commands.reserveCapacity(4)
            commands.append(.moveTo(x: x, y: y))
            commands.append(.lineTo(x: leftX, y: leftY))
            commands.append(.lineTo(x: rightX, y: rightY))
            commands.append(.close)
            ops.append(.path(DrawOp.Path(commands, color, nil)))
            bounds.append(Point(x, y))
            bounds.append(Point(leftX, leftY))
            bounds.append(Point(rightX, rightY))
        case .circle:
            let offset = atStart ? g.circleStartOffset : g.circleEndOffset
            let cx = x - dx * offset
            let cy = y - dy * offset
            let r = g.circleRadius
            ops.append(.ellipse(DrawOp.Ellipse(cx, cy, r, r, color, nil)))
            bounds.append(Point(cx - r, cy - r))
            bounds.append(Point(cx + r, cy + r))
        case .cross:
            let offset = atStart ? g.crossStartOffset : g.crossEndOffset
            let cx = x - dx * offset
            let cy = y - dy * offset
            let a = g.crossHalf
            // The two strokes run along (d + n) and (d − n), n = d turned a quarter.
            let ux = (dx - dy) * a
            let uy = (dy + dx) * a
            let vx = (dx + dy) * a
            let vy = (dy - dx) * a
            var commands: [PathCommand] = []
            commands.reserveCapacity(4)
            commands.append(.moveTo(x: cx - ux, y: cy - uy))
            commands.append(.lineTo(x: cx + ux, y: cy + uy))
            commands.append(.moveTo(x: cx - vx, y: cy - vy))
            commands.append(.lineTo(x: cx + vx, y: cy + vy))
            ops.append(.path(DrawOp.Path(commands, nil, Stroke(color, g.crossStrokeWidth, []))))
            bounds.append(Point(cx - ux, cy - uy))
            bounds.append(Point(cx + ux, cy + uy))
            bounds.append(Point(cx - vx, cy - vy))
            bounds.append(Point(cx + vx, cy + vy))
        }
    }

    /// A self-loop (`loopPath`, one cubic) with room left at its start for a mark, which Pele does not
    /// leave: the start moves `trim` towards the first control point, as Pele's own end moves towards
    /// the second, and the mark there points back along that line into the node.
    private static func trimLoopStart(_ path: EdgePath, _ trim: Double) -> EdgePath {
        var args = path.args
        guard args.count >= 4 else { return path }
        let dx = args[2] - args[0]
        let dy = args[3] - args[1]
        var len = (dx * dx + dy * dy).squareRoot()
        if len == 0.0 { len = 1.0 }
        let ux = dx / len
        let uy = dy / len
        args[0] = path.sx + ux * trim
        args[1] = path.sy + uy * trim
        return EdgePath(path.ops, args, path.sx, path.sy, -ux, -uy, path.ex, path.ey, path.edx, path.edy)
    }

    /// What an edge's marks add to its accessibility label: `, both ways` for `<-->`, and so on.
    private static func markWords(_ edge: FlowEdge) -> String {
        if edge.stroke == .invisible { return ", invisible link" }
        switch edge.startHead {
        case .arrow: return ", both ways"
        case .cross: return ", crosses at both ends"
        case .circle: return ", circles at both ends"
        case .none: break
        }
        switch edge.head {
        case .cross: return ", ending in a cross"
        case .circle: return ", ending in a circle"
        case .arrow, .none: return ""
        }
    }

    /// `path` as scene commands, adding the points of its hit shape to `hit`: each curve becomes
    /// ``curvePieces`` straight pieces. A quadratic curve (only a stepped route has them) becomes the
    /// cubic that draws the same curve.
    private static func commands(_ path: EdgePath, _ hit: inout [Point]) -> [PathCommand] {
        var out: [PathCommand] = []
        out.reserveCapacity(path.ops.count)
        let args = path.args
        var a = 0
        var atX = 0.0
        var atY = 0.0
        for op in path.ops {
            switch op {
            case PathOp.MOVE, PathOp.LINE:
                guard a + 2 <= args.count else { return out }
                let x = args[a]
                let y = args[a + 1]
                a += 2
                out.append(op == PathOp.MOVE ? .moveTo(x: x, y: y) : .lineTo(x: x, y: y))
                hit.append(Point(x, y))
                atX = x
                atY = y
            case PathOp.CUBIC, PathOp.QUAD:
                let x1: Double
                let y1: Double
                let x2: Double
                let y2: Double
                let x: Double
                let y: Double
                if op == PathOp.CUBIC {
                    guard a + 6 <= args.count else { return out }
                    x1 = args[a]
                    y1 = args[a + 1]
                    x2 = args[a + 2]
                    y2 = args[a + 3]
                    x = args[a + 4]
                    y = args[a + 5]
                    a += 6
                } else {
                    guard a + 4 <= args.count else { return out }
                    let qx = args[a]
                    let qy = args[a + 1]
                    x = args[a + 2]
                    y = args[a + 3]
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
            default:
                // routePath and loopPath make no other command.
                return out
            }
        }
        return out
    }

    /// Each cluster's colour slot, as Mermaid 12.2.0 numbers them (`flowDb.getData`): a pre-order walk
    /// of the cluster tree, top-level clusters and each cluster's children in model order, mod
    /// ``Tokens/clusterSlots``. Mermaid's `subGraphs` list closes inner subgraphs first; the walk
    /// gives the order they appear in the source.
    package static func colorSlots(_ model: FlowchartModel) -> [Int] {
        let nc = model.clusters.count
        var index: [[UInt16]: Int] = [:] // lookup only, never iterated
        for j in 0..<nc { index[Array(model.clusters[j].id.utf16)] = j }
        var children = [[Int]](repeating: [], count: nc)
        var roots: [Int] = []
        for j in 0..<nc {
            let k = model.clusters[j].parent.flatMap { index[Array($0.utf16)] }
            if let k { children[k].append(j) } else { roots.append(j) }
        }
        var slot = [Int](repeating: 0, count: nc)
        var seen = [Bool](repeating: false, count: nc)
        var next = 0
        var stack: [Int] = []
        for r in roots.indices.reversed() { stack.append(roots[r]) }
        while let j = stack.popLast() {
            if seen[j] { continue }
            seen[j] = true
            slot[j] = next % Tokens.clusterSlots
            next += 1
            let kids = children[j]
            for k in kids.indices.reversed() { stack.append(kids[k]) }
        }
        return slot
    }

    /// Reading positions, indexed by element: nodes (0 until nodes), then clusters, then edges.
    ///
    /// Each cluster is read before what it holds, and what is directly inside the diagram or a cluster
    /// is read in rows along its flow: items whose extents along the flow overlap share a row (a rank,
    /// for nodes), rows go first to last in the flow's direction, and within a row items go left to
    /// right (top to bottom when the flow runs across); ties go to model order, nodes before clusters.
    /// Edges come after every node and cluster, in model order; an edge with no element (`hasElement`)
    /// takes no position (its slot holds 0). `direction` is the top level's flow as laid out.
    package static func readingOrder(_ model: FlowchartModel, _ layout: PositionedLayout, _ direction: FlowDirection? = nil) -> [Int] {
        let nn = model.nodes.count
        let nc = model.clusters.count
        var clusterIndex: [[UInt16]: Int] = [:] // lookup only, never iterated
        for j in 0..<nc { clusterIndex[Array(model.clusters[j].id.utf16)] = j }
        // Children of the diagram (level nc) and of each cluster (level j), as items: a node i is i,
        // a cluster j is nodes + j.
        var levels = [[Int]](repeating: [], count: nc + 1)
        for i in 0..<nn {
            let level = model.nodes[i].parent.map { clusterIndex[Array($0.utf16)] ?? nc } ?? nc
            levels[level].append(i)
        }
        for j in 0..<nc {
            let level = model.clusters[j].parent.map { clusterIndex[Array($0.utf16)] ?? nc } ?? nc
            levels[level].append(nn + j)
        }
        var lead = [Double](repeating: 0.0, count: nn + nc)
        var trail = [Double](repeating: 0.0, count: nn + nc)
        var cross = [Double](repeating: 0.0, count: nn + nc)
        func measure(_ item: Int, _ dir: FlowDirection) {
            let left: Double
            let top: Double
            let w: Double
            let h: Double
            if item < nn {
                let n = layout.nodes[item]
                left = n.centerX - n.width / 2
                top = n.centerY - n.height / 2
                w = n.width
                h = n.height
            } else {
                let b = layout.clusters[item - nn].box
                left = b.x
                top = b.y
                w = b.width
                h = b.height
            }
            switch dir {
            case .tb:
                lead[item] = top
                trail[item] = top + h
                cross[item] = left + w / 2
            case .bt:
                lead[item] = -(top + h)
                trail[item] = -top
                cross[item] = left + w / 2
            case .lr:
                lead[item] = left
                trail[item] = left + w
                cross[item] = top + h / 2
            case .rl:
                lead[item] = -(left + w)
                trail[item] = -left
                cross[item] = top + h / 2
            }
        }
        func byIndex(_ a: Int, _ b: Int) -> Int { a < b ? -1 : a > b ? 1 : 0 }
        var ordered: [[Int]] = []
        ordered.reserveCapacity(nc + 1)
        for level in 0...nc {
            let items = levels[level]
            let dir = level == nc ? (direction ?? model.direction) : layout.clusters[level].direction
            for item in items { measure(item, dir) }
            var byLead = items
            StableSort.sort(&byLead, 0, byLead.count) { a, b in
                lead[a] != lead[b] ? (lead[a] < lead[b] ? -1 : 1) : byIndex(a, b)
            }
            var result: [Int] = []
            result.reserveCapacity(items.count)
            var start = 0
            while start < byLead.count {
                var end = start + 1
                var rowEnd = trail[byLead[start]]
                while end < byLead.count && lead[byLead[end]] < rowEnd {
                    if trail[byLead[end]] > rowEnd { rowEnd = trail[byLead[end]] }
                    end += 1
                }
                var row = Array(byLead[start..<end])
                StableSort.sort(&row, 0, row.count) { a, b in
                    cross[a] != cross[b] ? (cross[a] < cross[b] ? -1 : 1) : byIndex(a, b)
                }
                result.append(contentsOf: row)
                start = end
            }
            ordered.append(result)
        }
        var position = [Int](repeating: 0, count: nn + nc + model.edges.count)
        var next = 0
        // Depth first, with an explicit stack of (level, next child).
        var stackLevel: [Int] = [nc]
        var stackAt: [Int] = [0]
        var visited = [Bool](repeating: false, count: nc)
        while !stackLevel.isEmpty {
            let top = stackLevel.count - 1
            let list = ordered[stackLevel[top]]
            let at = stackAt[top]
            if at >= list.count {
                stackLevel.removeLast()
                stackAt.removeLast()
                continue
            }
            stackAt[top] = at + 1
            let item = list[at]
            position[item] = next
            next += 1
            if item >= nn && !visited[item - nn] {
                visited[item - nn] = true
                stackLevel.append(item - nn)
                stackAt.append(0)
            }
        }
        for e in model.edges.indices where hasElement(model.edges[e]) {
            position[nn + nc + e] = next
            next += 1
        }
        return position
    }

    /// Whether `edge` has an element in the scene: every edge but an invisible link without a label,
    /// which is neither drawn nor hit nor read out, and so is left out of the table and the drawing.
    package static func hasElement(_ edge: FlowEdge) -> Bool { edge.stroke != .invisible || edge.label != nil }

    /// The request label `index` was measured with, through `requestIndex` (Kotlin indexes directly).
    private static func labelRequest(_ labels: LabelBatch, _ requestIndex: [Int], _ index: Int) -> TextRequest? {
        guard index >= 0 && index < requestIndex.count else { return nil }
        let r = requestIndex[index]
        return r >= 0 && r < labels.requests.count ? labels.requests[r] : nil
    }

    /// Text centred on (`centerX`, `centerY`); each line centred in the measured box, right-to-left
    /// lines included. Spans and direction come from the `request` it was measured with, if any.
    private static func text(
        _ value: String, _ measured: TextMeasurement, _ centerX: Double, _ centerY: Double, _ theme: Theme, _ color: ColorRef,
        _ request: TextRequest? = nil
    ) -> DrawOp.Text {
        let box = Box(centerX - measured.width / 2.0, centerY - measured.height / 2.0, measured.width, measured.height)
        var lines: [TextLine] = []
        lines.reserveCapacity(measured.lines.count)
        for line in measured.lines {
            lines.append(TextLine(line.start, line.end, box.x + (box.width - line.width) / 2.0, box.y + line.baseline, line.width, line.rtl, line.hyphen))
        }
        let spans = request?.spans ?? []
        let direction = request?.direction ?? .auto
        let weight = request?.weight ?? labelWeight
        let size = request?.size ?? theme.metrics.fontSize
        // The request's text: the label, cut when it is past the length limit, as it was measured.
        return DrawOp.Text(request?.text ?? value, size, weight, color, box, lines, spans, direction)
    }

    private static func polygon(_ points: [Point], _ fill: ColorRef?, _ stroke: Stroke?) -> DrawOp {
        var commands: [PathCommand] = []
        commands.reserveCapacity(points.count + 1)
        for k in points.indices {
            let p = points[k]
            commands.append(k == 0 ? .moveTo(x: p.x, y: p.y) : .lineTo(x: p.x, y: p.y))
        }
        commands.append(.close)
        return .path(DrawOp.Path(commands, fill, stroke))
    }

    /// Top, right, bottom, left.
    private static func diamond(_ cx: Double, _ cy: Double, _ hw: Double, _ hh: Double) -> [Point] {
        var points: [Point] = []
        points.reserveCapacity(4)
        points.append(Point(cx, cy - hh))
        points.append(Point(cx + hw, cy))
        points.append(Point(cx, cy + hh))
        points.append(Point(cx - hw, cy))
        return points
    }

    private static func boundsOf(_ points: [Point]) -> Box {
        if points.isEmpty { return Box(0.0, 0.0, 0.0, 0.0) }
        var minX = points[0].x
        var minY = points[0].y
        var maxX = points[0].x
        var maxY = points[0].y
        for p in points {
            if p.x < minX { minX = p.x }
            if p.y < minY { minY = p.y }
            if p.x > maxX { maxX = p.x }
            if p.y > maxY { maxY = p.y }
        }
        return Box(minX, minY, maxX - minX, maxY - minY)
    }

    /// What an edge end is read as: a node's label or a cluster's title.
    private static func endLabel(_ model: FlowchartModel, _ end: Int) -> String {
        if end < 0 { return "" }
        if end < model.nodes.count { return speakable(model.nodes[end].label) }
        return speakable(model.clusters[end - model.nodes.count].title)
    }

    private static func parentId(_ model: FlowchartModel, _ parent: String?, _ clusterIndex: [[UInt16]: Int]) -> String? {
        guard let parent, let j = clusterIndex[Array(parent.utf16)] else { return nil }
        return model.clusters[j].elementId
    }

    /// Line breaks read as spaces. Works on scalars: a `Character` holding `\r\n` is not `\n`.
    private static func speakable(_ label: String) -> String {
        var out = String.UnicodeScalarView()
        for scalar in label.unicodeScalars { out.append(scalar == "\n" ? " " : scalar) }
        return String(out)
    }
}
