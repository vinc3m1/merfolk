// Builds the scene from a planned layout: internal tier (`package` access, Kotlin's @MerfolkInternal).
// Port changes line by line to SceneBuilder.kt. Arithmetic and sqrt only (tools/check-float-ops.sh).

package enum SceneBuilder {
    /// Label text weight. Mermaid's flowchart labels use the regular weight.
    package static let labelWeight = 400

    /// The scene for `planned`. Charges `control` one unit per element; once it says stop, the rest is
    /// left out, so check ``Control/stopReason`` before using the scene (``Merfolk/scene(_:_:_:control:)`` does).
    package static func build(_ planned: PlannedLayout, _ theme: Theme, _ control: Control = Control()) -> Scene {
        let model = planned.model
        let layout = planned.layout
        let g = theme.geometry
        let lineColor = ColorRef.token(Tokens.lineColor)
        let textColor = ColorRef.token(Tokens.nodeTextColor)

        var edgeOps: [DrawOp] = []
        var labelOps: [DrawOp] = []
        var nodeOps: [DrawOp] = []
        var nodeElements: [SceneElement] = []
        var edgeElements: [SceneElement] = []

        // Reading order: nodes by rank, then position in the rank, then model order; then edges in
        // model order.
        var readingOrder: [Int] = []
        readingOrder.reserveCapacity(model.nodes.count)
        for i in model.nodes.indices { readingOrder.append(i) }
        let sortedReading = readingOrder.sorted { a, b in
            let na = layout.nodes[a]
            let nb = layout.nodes[b]
            if na.rank != nb.rank {
                return na.rank < nb.rank
            } else if na.order != nb.order {
                return na.order < nb.order
            } else {
                return a < b
            }
        }
        var nodeReading = [Int](repeating: 0, count: model.nodes.count)
        for k in sortedReading.indices { nodeReading[sortedReading[k]] = k }

        for e in model.edges.indices {
            if !control.charge(1) { break }
            let edge = model.edges[e]
            let routed = layout.edges[e]
            let width = edge.stroke == .thick ? g.thickStrokeWidth : g.strokeWidth
            let dash = edge.stroke == .dotted ? [g.dottedDash, g.dottedGap] : []
            let points = routed.points
            var ops: [DrawOp] = []
            var linePoints = points
            var boundsPoints = points
            if edge.head == .arrow && points.count >= 2 {
                let tip = points[points.count - 1]
                let before = points[points.count - 2]
                let dx = tip.x - before.x
                let dy = tip.y - before.y
                let len = (dx * dx + dy * dy).squareRoot()
                if len > 0.0 {
                    let ux = dx / len
                    let uy = dy / len
                    let inset = g.arrowLineInset < len ? g.arrowLineInset : len
                    linePoints[linePoints.count - 1] = Point(tip.x - ux * inset, tip.y - uy * inset)
                    let baseX = tip.x - ux * g.arrowLength
                    let baseY = tip.y - uy * g.arrowLength
                    let half = g.arrowWidth / 2.0
                    let leftX = baseX - uy * half
                    let leftY = baseY + ux * half
                    let rightX = baseX + uy * half
                    let rightY = baseY - ux * half
                    ops.append(polyline(linePoints, nil, Stroke(lineColor, width, dash)))
                    var arrow: [PathCommand] = []
                    arrow.reserveCapacity(4)
                    arrow.append(.moveTo(x: tip.x, y: tip.y))
                    arrow.append(.lineTo(x: leftX, y: leftY))
                    arrow.append(.lineTo(x: rightX, y: rightY))
                    arrow.append(.close)
                    ops.append(.path(DrawOp.Path(arrow, lineColor, nil)))
                    boundsPoints.append(Point(leftX, leftY))
                    boundsPoints.append(Point(rightX, rightY))
                } else {
                    ops.append(polyline(linePoints, nil, Stroke(lineColor, width, dash)))
                }
            } else {
                ops.append(polyline(linePoints, nil, Stroke(lineColor, width, dash)))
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
                labelGroup.append(text(edgeLabel, measured, label.x + label.width / 2.0, label.y + label.height / 2.0, theme, textColor, request))
                labelOps.append(.group(DrawOp.Group(edge.elementId, labelGroup)))
                boundsPoints.append(Point(label.x, label.y))
                boundsPoints.append(Point(label.x + label.width, label.y + label.height))
            }
            let fromLabel = labelOf(model, edge.from)
            let toLabel = labelOf(model, edge.to)
            var spoken = "\(fromLabel) to \(toLabel)"
            if let edgeLabel = edge.label { spoken = spoken + ": " + speakable(edgeLabel) }
            edgeElements.append(
                SceneElement(
                    edge.elementId, .edge, boundsOf(boundsPoints),
                    .polyline(HitShape.Polyline(points, width / 2.0)), label, spoken,
                    model.nodes.count + e, nil, edge.range
                )
            )
        }

        let sx = g.shadowOffsetX
        let sy = g.shadowOffsetY
        let fill = ColorRef.token(Tokens.mainBkg)
        let shadow = ColorRef.token(Tokens.shadowColor)
        let border = Stroke(ColorRef.token(Tokens.nodeBorder), g.strokeWidth, [])
        for i in model.nodes.indices {
            if !control.charge(1) { break }
            let node = model.nodes[i]
            let placed = layout.nodes[i]
            let input = planned.graph.nodes[i]
            let x = placed.centerX - placed.width / 2.0
            let y = placed.centerY - placed.height / 2.0
            var ops: [DrawOp] = []
            ops.reserveCapacity(3)
            let hit: HitShape
            switch node.shape {
            case .diamond:
                let points = diamond(placed.centerX, placed.centerY, placed.width / 2.0, placed.height / 2.0)
                var shifted: [Point] = []
                shifted.reserveCapacity(4)
                for p in points { shifted.append(Point(p.x + sx, p.y + sy)) }
                ops.append(polygon(shifted, shadow, nil))
                ops.append(polygon(points, fill, border))
                hit = .polygon(HitShape.Polygon(points))
            case .circle:
                let rx = placed.width / 2.0
                let ry = placed.height / 2.0
                ops.append(.ellipse(DrawOp.Ellipse(placed.centerX + sx, placed.centerY + sy, rx, ry, shadow, nil)))
                ops.append(.ellipse(DrawOp.Ellipse(placed.centerX, placed.centerY, rx, ry, fill, border)))
                hit = .ellipse(HitShape.Ellipse(placed.centerX, placed.centerY, rx, ry))
            default:
                let r = Outline.clampRadius(input.cornerRadius, placed.width / 2.0, placed.height / 2.0)
                ops.append(.rect(DrawOp.Rect(x + sx, y + sy, placed.width, placed.height, r, shadow, nil)))
                ops.append(.rect(DrawOp.Rect(x, y, placed.width, placed.height, r, fill, border)))
                hit = .roundedRect(HitShape.RoundedRect(Box(x, y, placed.width, placed.height), r))
            }
            let request = labelRequest(planned.labels, planned.labels.nodeRequest, i)
            ops.append(text(node.label, planned.nodeLabels[i], placed.centerX, placed.centerY, theme, textColor, request))
            nodeOps.append(.group(DrawOp.Group(node.elementId, ops)))
            nodeElements.append(
                SceneElement(
                    node.elementId, .node, Box(x, y, placed.width, placed.height), hit, nil,
                    speakable(node.label), nodeReading[i], nil, node.range
                )
            )
        }

        var ops: [DrawOp] = []
        ops.reserveCapacity(edgeOps.count + labelOps.count + nodeOps.count)
        ops.append(contentsOf: edgeOps)
        ops.append(contentsOf: labelOps)
        ops.append(contentsOf: nodeOps)
        var elements: [SceneElement] = []
        elements.reserveCapacity(nodeElements.count + edgeElements.count)
        elements.append(contentsOf: nodeElements)
        elements.append(contentsOf: edgeElements)
        return Scene(layout.width, layout.height, theme.light, theme.dark, ops, elements, planned.report)
    }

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
    ) -> DrawOp {
        let box = Box(centerX - measured.width / 2.0, centerY - measured.height / 2.0, measured.width, measured.height)
        var lines: [TextLine] = []
        lines.reserveCapacity(measured.lines.count)
        for line in measured.lines {
            lines.append(TextLine(line.start, line.end, box.x + (box.width - line.width) / 2.0, box.y + line.baseline, line.width, line.rtl))
        }
        let spans = request?.spans ?? []
        let direction = request?.direction ?? .auto
        let weight = request?.weight ?? labelWeight
        return .text(DrawOp.Text(value, theme.metrics.fontSize, weight, color, box, lines, spans, direction))
    }

    private static func polyline(_ points: [Point], _ fill: ColorRef?, _ stroke: Stroke?) -> DrawOp {
        var commands: [PathCommand] = []
        commands.reserveCapacity(points.count)
        for k in points.indices {
            let p = points[k]
            commands.append(k == 0 ? .moveTo(x: p.x, y: p.y) : .lineTo(x: p.x, y: p.y))
        }
        return .path(DrawOp.Path(commands, fill, stroke))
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

    /// Ids compared by UTF-16 code units, as Kotlin's `==` compares them.
    private static func labelOf(_ model: FlowchartModel, _ id: String) -> String {
        for node in model.nodes {
            if node.id.utf16.elementsEqual(id.utf16) { return speakable(node.label) }
        }
        return id
    }

    /// Line breaks read as spaces. Works on scalars: a `Character` holding `\r\n` is not `\n`.
    private static func speakable(_ label: String) -> String {
        var out = String.UnicodeScalarView()
        for scalar in label.unicodeScalars { out.append(scalar == "\n" ? " " : scalar) }
        return String(out)
    }
}
