// The quadrant chart's layout and scene: internal. Port changes line by line to QuadrantScene.kt.
// Arithmetic only (tools/check-float-ops.sh).
//
// The geometry is Mermaid 12.2.0's QuadrantBuilder (diagrams/quadrant-chart/quadrantBuilder.ts, MIT,
// Copyright (c) 2014 - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md) with the default
// `quadrantChart` settings: a 500 × 500 chart, room for the title (20 + 2 × 10) at the top, for the
// x-axis labels (16 + 2 × 5) at the top, or at the bottom once there are points, and for the y-axis
// labels at the left, the four quadrants inside a 5 padding, their labels at the centre (or 5 from
// the top once there are points), points by d3's linear scale (`a × (1 − t) + b × t`) with their
// labels 5 below, the outer border 2 wide and the inner lines 1. The y-axis labels are turned −90°
// (DrawOp.Text.rotation). Colours are the redux themes' `quadrant*` tokens; a point with no colour
// of its own takes `quadrantPointFill`, which Mermaid's theme computes as no colour, so it is the
// drawing's `textColor` (the SVG's own fill) unless the source sets it.
//
// Adaptive, for a bounded width the 500-point chart does not fit at readable size: the chart is drawn
// as wide as the width class, its text sizes kept and its labels wrapped at the plot's room, the
// others measured again once the y-axis labels have set their band; the plot square, or taller to
// hold the y-axis and quadrant labels (Adaptations.fitChart). A plot that would be under 120 a side
// or a word wider than its room stays as authored.

enum QuadrantScene {
    private static let chartSize = 500.0
    private static let titlePadding = 10.0
    private static let titleSize = 20.0
    private static let quadrantPadding = 5.0
    private static let axisPadding = 5.0
    private static let axisSize = 16.0
    private static let quadrantSize = 16.0
    private static let quadrantTextTop = 5.0
    private static let pointTextPadding = 5.0
    private static let pointSize = 12.0
    private static let pointRadius = 5.0
    private static let innerBorder = 1.0
    private static let outerBorder = 2.0
    private static let maxRadius = 1000.0

    /// Fitted, the smallest plot side kept; a narrower one stays as authored.
    private static let minPlot = 120.0

    static func fill(_ q: Int) -> String { "quadrant" + String(q) + "Fill" }

    static func textFill(_ q: Int) -> String { "quadrant" + String(q) + "TextFill" }

    static let pointFill = "quadrantPointFill"
    static let pointText = "quadrantPointTextFill"
    static let xAxisText = "quadrantXAxisTextFill"
    static let yAxisText = "quadrantYAxisTextFill"
    static let innerStroke = "quadrantInternalBorderStrokeFill"
    static let outerStroke = "quadrantExternalBorderStrokeFill"
    static let titleToken = "quadrantTitleFill"

    /// merfolk's own: a point's outline with no `stroke-color` of its own, `quadrantPointFill` when the source sets it, else none.
    static let pointStroke = "quadrantPointStroke"

    private static let tokens = [
        fill(1), fill(2), fill(3), fill(4), textFill(1), textFill(2), textFill(3), textFill(4), pointText, xAxisText, yAxisText, innerStroke,
        outerStroke, titleToken,
    ]

    /// `theme`'s palette for `dark` with the quadrant tokens added, resolved with `source` overrides.
    static func palette(_ theme: Theme, _ dark: Bool, _ source: [ThemeOverride]) -> Palette {
        let base = dark ? theme.dark : theme.light
        let resolved = ThemeResolver.resolve(dark, [], source)
        var entries: [PaletteEntry] = []
        for e in base.entries { entries.append(PaletteEntry(e.name, resolved.color(e.name) ?? e.color)) }
        for t in tokens { entries.append(PaletteEntry(t, resolved.color(t) ?? Rgba(0, 0, 0, 0xff))) }
        entries.append(contentsOf: derived(resolved))
        return Palette(entries)
    }

    /// The tokens a quadrant scene derives from other colours: a point's fill, `quadrantPointFill` as
    /// set, else `textColor`; its outline, `quadrantPointFill` as set, else none.
    /// `ResolvedColors.scenePalette` derives them again when a view resolves host colours.
    static func derived(_ resolved: ResolvedColors) -> [PaletteEntry] {
        let set = resolved.color(pointFill)
        let text = resolved.color("textColor") ?? Rgba(0, 0, 0, 0xff)
        return [PaletteEntry(pointFill, set ?? text), PaletteEntry(pointStroke, set ?? Rgba(0, 0, 0, 0))]
    }

    private struct MeasurerFailed: Error {}

    static func scene(
        _ model: QuadrantModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, _ viewport: Viewport, _ policy: LayoutPolicy
    ) -> SceneResult {
        var scene: Scene?
        do {
            scene = try build(model, measurer, false, theme, control, viewport, policy)
        } catch {
            do {
                scene = try build(model, TestTextMeasurer(), true, theme, control, viewport, policy)
            } catch {
                return SceneResult(nil, [Merfolk.internalErrorDiagnostic("the test measurer failed")])
            }
        }
        guard control.stopReason == nil, let scene else { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        return SceneResult(scene, [])
    }

    /// The chart's side: Mermaid's 500, or the width class's floor when adaptive and 500 does not fit.
    private static func side(_ viewport: Viewport, _ policy: LayoutPolicy, _ fontSize: Double) -> Double {
        let budget = viewport.budget(fontSize)
        if policy == .adaptive && budget != Double.infinity && chartSize > budget {
            let floor = viewport.widthClass.floor
            return floor < chartSize ? floor : chartSize
        }
        return chartSize
    }

    /// Whether `p` lands on the chart. Mermaid draws a point outside 0 to 1 (`0x5`, `015`) past the plot,
    /// and one at NaN at its canvas's edge with the label at the top-left corner: merfolk leaves both out.
    static func drawn(_ p: QuadrantPoint) -> Bool { p.x >= 0.0 && p.x <= 1.0 && p.y >= 0.0 && p.y <= 1.0 }

    private static func build(
        _ model: QuadrantModel, _ measurer: any TextMeasurer, _ fallback: Bool, _ theme: Theme, _ control: Control, _ viewport: Viewport,
        _ policy: LayoutPolicy
    ) throws -> Scene? {
        let fontSize = theme.metrics.fontSize
        var chart = side(viewport, policy, fontSize)
        var adapted = chart != chartSize
        if !control.charge(model.points.count + 8) { return nil }

        let title = model.drawnTitle ?? ""
        let showX = !model.xAxisLeft.isEmpty || !model.xAxisRight.isEmpty
        let showY = !model.yAxisBottom.isEmpty || !model.yAxisTop.isEmpty
        let showTitle = !title.isEmpty
        let xBottom = !model.points.isEmpty
        let middleX = !model.xAxisRight.isEmpty
        let middleY = !model.yAxisTop.isEmpty
        guard model.quadrants.count == 4 else { throw MeasurerFailed() }

        // The texts, measured in a batch: title, quadrants, axes, points. As authored nothing wraps,
        // as in Mermaid. Fitted to a narrow width, the title, quadrant and axis labels wrap at the room
        // the plot leaves them, and the bands grow to hold them: the y-axis labels at the plot's height
        // as Mermaid's 26 band would leave it (the plot is at least that tall), then, once their band is
        // known, the others again at the plot's width that band leaves. A plot under minPlot a side or a
        // word wider than its room keeps Mermaid's 500 (as authored; the view pans).
        let band = axisPadding * 2.0 + axisSize
        let bandTitle = titleSize + titlePadding * 2.0
        var ySpace = band
        let down = chart - quadrantPadding * 2.0 - (showY ? band : 0.0)
        var requests = Self.requests(model, title, chart, adapted, down, down, middleX, middleY)
        guard var measured = Planner.measureOnce(measurer, requests), measured.count == requests.count else { throw MeasurerFailed() }
        var rounds = 1
        if adapted {
            var held = down >= minPlot
            if held && showY {
                let yh = measured[7].height > measured[8].height ? measured[7].height : measured[8].height
                if yh > axisSize { ySpace = axisPadding * 2.0 + yh }
                if ySpace != band {
                    let across = chart - quadrantPadding * 2.0 - ySpace
                    held = across >= minPlot
                    if held {
                        requests = Self.requests(model, title, chart, adapted, across, down, middleX, middleY)
                        guard let again = Planner.measureOnce(measurer, requests), again.count == requests.count else { throw MeasurerFailed() }
                        rounds += 1
                        // The y-axis labels' requests are the same: their first measures, which set the band, stay.
                        var kept: [TextMeasurement] = []
                        kept.reserveCapacity(again.count)
                        for k in again.indices { kept.append(k == 7 || k == 8 ? measured[k] : again[k]) }
                        measured = kept
                    }
                }
            }
            if held { held = inRoom(requests, measured) }
            if !held {
                chart = chartSize
                adapted = false
                ySpace = band
                requests = Self.requests(model, title, chart, adapted, chart, chart, middleX, middleY)
                guard let authored = Planner.measureOnce(measurer, requests), authored.count == requests.count else { throw MeasurerFailed() }
                measured = authored
                rounds += 1
            }
        }

        // calculateSpace, with the bands as tall as their wrapped labels when fitted.
        var xSpace = band
        var titleTop = showTitle ? bandTitle : 0.0
        if adapted {
            let xh = measured[5].height > measured[6].height ? measured[5].height : measured[6].height
            if xh > axisSize { xSpace = axisPadding * 2.0 + xh }
            if showTitle && measured[0].height > titleSize { titleTop = measured[0].height + titlePadding * 2.0 }
        }
        let xTop = !xBottom && showX ? xSpace : 0.0
        let xBelow = xBottom && showX ? xSpace : 0.0
        let yLeft = showY ? ySpace : 0.0
        let left = quadrantPadding + yLeft
        let top = quadrantPadding + xTop + titleTop
        let width = chart - quadrantPadding * 2.0 - yLeft
        var height = adapted ? width : chart - quadrantPadding * 2.0 - xTop - xBelow - titleTop
        if adapted {
            // Square, or as tall as the y-axis labels' room, or taller when a wrapped quadrant label
            // needs it (5 above and below it).
            if down > height { height = down }
            for k in 0..<4 {
                if model.quadrants[k].isEmpty { continue }
                let need = (measured[1 + k].height + quadrantTextTop * 2.0) * 2.0
                if need > height { height = need }
            }
        }
        let sceneHeight = adapted ? top + height + quadrantPadding + xBelow : chart
        let halfWidth = width / 2.0
        let halfHeight = height / 2.0

        var ops: [DrawOp] = []
        var pointElements: [SceneElement] = []
        var axisElements: [SceneElement] = []
        var quadrantElements: [SceneElement] = []
        // Quadrants and axes have no statement of their own in the model: the start of the source.
        let headerRange = SourceRange(start: 0, end: 0, startLine: 1, startColumn: 1, endLine: 1, endColumn: 1)

        // Reading order: the axes, then each quadrant with the points in it (1 top right, 2 top left,
        // 3 bottom left, 4 bottom right; a point on a middle line is in the quadrant above or right). A
        // point has no `parent`: its label may cross its quadrant's edge.
        var quadrantOf = [Int](repeating: 0, count: model.points.count)
        for i in model.points.indices {
            let p = model.points[i]
            if !drawn(p) { continue }
            quadrantOf[i] = p.y >= 0.5 ? (p.x >= 0.5 ? 1 : 2) : (p.x >= 0.5 ? 4 : 3)
        }
        var next = 0
        var xOrder = 0
        if showX {
            xOrder = next
            next += 1
        }
        var yOrder = 0
        if showY {
            yOrder = next
            next += 1
        }
        var quadrantOrder = [Int](repeating: 0, count: 4)
        var pointOrder = [Int](repeating: 0, count: model.points.count)
        for k in 1...4 {
            quadrantOrder[k - 1] = next
            next += 1
            for i in model.points.indices where quadrantOf[i] == k {
                pointOrder[i] = next
                next += 1
            }
        }

        // getQuadrants: 1 top right, 2 top left, 3 bottom left, 4 bottom right.
        let qx = [left + halfWidth, left, left, left + halfWidth]
        let qy = [top, top, top + halfHeight, top + halfHeight]
        for k in 0..<4 {
            let box = Box(qx[k], qy[k], halfWidth, halfHeight)
            let req = requests[1 + k]
            let m = measured[1 + k]
            let cx = box.x + box.width / 2.0
            let label: DrawOp.Text
            if model.points.isEmpty {
                label = SceneText.placed(
                    req, m, left: cx - m.width / 2.0, top: box.y + box.height / 2.0 - m.height / 2.0, width: m.width, align: .center,
                    color: .token(textFill(k + 1))
                )
            } else {
                label = SceneText.placed(
                    req, m, left: cx - m.width / 2.0, top: box.y + quadrantTextTop, width: m.width, align: .center, color: .token(textFill(k + 1))
                )
            }
            var groupOps: [DrawOp] = []
            groupOps.append(.rect(DrawOp.Rect(box.x, box.y, box.width, box.height, 0.0, .token(fill(k + 1)), nil)))
            if !model.quadrants[k].isEmpty { groupOps.append(.text(label)) }
            let id = "quadrant:" + String(k + 1)
            ops.append(.group(DrawOp.Group(id, groupOps)))
            let spoken = "Quadrant \(k + 1)" + (model.quadrants[k].isEmpty ? "" : ": " + model.quadrants[k])
            quadrantElements.append(
                SceneElement(id, .cluster, box, .roundedRect(HitShape.RoundedRect(box, 0.0)), nil, spoken, quadrantOrder[k], nil, headerRange)
            )
        }

        // getBorders.
        let half = outerBorder / 2.0
        let outer = Stroke(.token(outerStroke), outerBorder, [])
        let inner = Stroke(.token(innerStroke), innerBorder, [])
        ops.append(line(left - half, top, left + width + half, top, outer))
        ops.append(line(left + width, top + half, left + width, top + height - half, outer))
        ops.append(line(left - half, top + height, left + width + half, top + height, outer))
        ops.append(line(left, top + half, left, top + height - half, outer))
        ops.append(line(left + halfWidth, top + half, left + halfWidth, top + height - half, inner))
        ops.append(line(left + half, top + halfHeight, left + width - half, top + halfHeight, inner))

        // getQuadrantPoints, drawn newest first as Mermaid's builder holds them (so the first is on top).
        var pointOps = [DrawOp?](repeating: nil, count: model.points.count)
        for i in model.points.indices {
            let p = model.points[i]
            if !drawn(p) { continue }
            let style = p.style.over(model.classDef(p.className)?.style)
            let x = left * (1.0 - p.x) + (width + left) * p.x
            let y = (height + top) * (1.0 - p.y) + top * p.y
            var r = style.radius ?? pointRadius
            if r > maxRadius { r = maxRadius }
            let fillColor: ColorRef = hex(style.color).map { .literal($0) } ?? .token(pointFill)
            let strokeWidth = pixels(style.strokeWidth)
            let stroke: Stroke? = strokeWidth > 0.0 ? Stroke(hex(style.strokeColor).map { .literal($0) } ?? .token(pointStroke), strokeWidth, []) : nil
            let req = requests[9 + i]
            let m = measured[9 + i]
            let label = SceneText.placed(
                req, m, left: x - m.width / 2.0, top: y + pointTextPadding, width: m.width, align: .center, color: .token(pointText)
            )
            pointOps[i] = .group(DrawOp.Group(p.elementId, [.ellipse(DrawOp.Ellipse(x, y, r, r, fillColor, stroke)), .text(label)]))
            let reach = r + strokeWidth / 2.0
            var bx0 = x - reach
            var bx1 = x + reach
            var by1 = y + reach
            if m.width > 0.0 {
                if label.box.x < bx0 { bx0 = label.box.x }
                if label.box.x + label.box.width > bx1 { bx1 = label.box.x + label.box.width }
                if label.box.y + label.box.height > by1 { by1 = label.box.y + label.box.height }
            }
            let bounds = Box(bx0, y - reach, bx1 - bx0, by1 - (y - reach))
            let spoken = p.label + ", x " + JsNumber.string(p.x) + ", y " + JsNumber.string(p.y)
            pointElements.append(
                SceneElement(
                    p.elementId, .node, bounds, .roundedRect(HitShape.RoundedRect(bounds, 0.0)), nil, spoken, pointOrder[i], nil, p.range
                )
            )
        }
        for i in model.points.indices.reversed() {
            if let op = pointOps[i] { ops.append(op) }
        }

        // getAxisLabels.
        let xLabelY = !xBottom ? axisPadding + titleTop : axisPadding + top + height + quadrantPadding
        var axisOps: [DrawOp] = []
        if showX {
            var parts: [DrawOp] = []
            var box: Box?
            if !model.xAxisLeft.isEmpty {
                let x = left + (middleX ? halfWidth / 2.0 : 0.0)
                let op = horizontal(requests[5], measured[5], x, xLabelY, middleX, xAxisText)
                parts.append(.text(op))
                box = op.box
            }
            if !model.xAxisRight.isEmpty {
                let x = left + halfWidth + (middleX ? halfWidth / 2.0 : 0.0)
                let op = horizontal(requests[6], measured[6], x, xLabelY, middleX, xAxisText)
                parts.append(.text(op))
                box = union(box, op.box)
            }
            if let box {
                axisOps.append(.group(DrawOp.Group("axis:x", parts)))
                axisElements.append(
                    SceneElement(
                        "axis:x", .node, box, .roundedRect(HitShape.RoundedRect(box, 0.0)), nil, axisSpoken("x-axis", model.xAxisLeft, model.xAxisRight),
                        xOrder, nil, headerRange
                    )
                )
            }
        }
        if showY {
            var parts: [DrawOp] = []
            var box: Box?
            if !model.yAxisBottom.isEmpty {
                let y = top + height - (middleY ? halfHeight / 2.0 : 0.0)
                let op = vertical(requests[7], measured[7], axisPadding, y, middleY, yAxisText)
                parts.append(.text(op))
                box = turned(op)
            }
            if !model.yAxisTop.isEmpty {
                let y = top + halfHeight - (middleY ? halfHeight / 2.0 : 0.0)
                let op = vertical(requests[8], measured[8], axisPadding, y, middleY, yAxisText)
                parts.append(.text(op))
                box = union(box, turned(op))
            }
            if let box {
                axisOps.append(.group(DrawOp.Group("axis:y", parts)))
                axisElements.append(
                    SceneElement(
                        "axis:y", .node, box, .roundedRect(HitShape.RoundedRect(box, 0.0)), nil, axisSpoken("y-axis", model.yAxisBottom, model.yAxisTop),
                        yOrder, nil, headerRange
                    )
                )
            }
        }
        ops.append(contentsOf: axisOps)

        // getTitle: centred, 10 from the top.
        if showTitle {
            let m = measured[0]
            ops.append(
                .text(
                    SceneText.placed(
                        requests[0], m, left: chart / 2.0 - m.width / 2.0, top: titlePadding, width: m.width, align: .center, color: .token(titleToken)
                    )
                )
            )
        }

        var elements: [SceneElement] = []
        elements.append(contentsOf: pointElements)
        elements.append(contentsOf: axisElements)
        elements.append(contentsOf: quadrantElements)

        var source: [ThemeOverride] = []
        for v in model.themeVariables { source.append(ThemeOverride(v.name, v.value, range: v.range)) }
        let light = palette(theme, false, source)
        let dark = palette(theme, true, source)
        let budget = viewport.budget(fontSize)
        let widthClass = policy == .adaptive ? viewport.widthClass : WidthClass.unbounded
        let fits = !viewport.widthClass.isBounded || chart <= budget
        let fitScale = viewport.widthClass.isBounded && chart > viewport.widthClass.floor ? viewport.widthClass.floor / chart : 1.0
        let report = AdaptationReport(
            adapted ? [Adaptations.fitChart] : [], fallback, policy, widthClass, nil, nil, 0, fits, fontSize * fitScale, rounds, 1, .none
        )
        return Scene(
            chart, sceneHeight, light, dark, ops, elements, report, accessibilityTitle: model.accTitle ?? model.drawnTitle,
            accessibilityDescription: model.accDescr, sourceTheme: source
        )
    }

    /// The texts to measure: title, quadrants, axes, points. Fitted (`adapted`), the title wraps at the
    /// chart less its padding, a quadrant label at its quadrant less 5 each side, an x-axis label at its
    /// half of the plot's width `across` (or all of it, alone), a y-axis label at its half of `down`.
    private static func requests(
        _ model: QuadrantModel, _ title: String, _ chart: Double, _ adapted: Bool, _ across: Double, _ down: Double, _ middleX: Bool,
        _ middleY: Bool
    ) -> [TextRequest] {
        let inf = Double.infinity
        var requests: [TextRequest] = []
        requests.reserveCapacity(9 + model.points.count)
        requests.append(TextRequest(title, size: titleSize, maxWidth: adapted ? chart - titlePadding * 2.0 : inf))
        for q in model.quadrants { requests.append(TextRequest(q, size: quadrantSize, maxWidth: adapted ? across / 2.0 - quadrantTextTop * 2.0 : inf)) }
        let xRoom = adapted ? (middleX ? across / 2.0 : across) : inf
        let yRoom = adapted ? (middleY ? down / 2.0 : down) : inf
        requests.append(TextRequest(model.xAxisLeft, size: axisSize, maxWidth: xRoom))
        requests.append(TextRequest(model.xAxisRight, size: axisSize, maxWidth: xRoom))
        requests.append(TextRequest(model.yAxisBottom, size: axisSize, maxWidth: yRoom))
        requests.append(TextRequest(model.yAxisTop, size: axisSize, maxWidth: yRoom))
        for p in model.points { requests.append(TextRequest(p.label, size: pointSize)) }
        return requests
    }

    /// Whether each fitted label is no wider than its room: a word wider than its line spills out. The
    /// title may take its padding, and a quadrant label its 5 each side, still in the chart and its quadrant.
    private static func inRoom(_ requests: [TextRequest], _ measured: [TextMeasurement]) -> Bool {
        for k in 0..<9 {
            let slack = k == 0 ? titlePadding * 2.0 : k < 5 ? quadrantTextTop * 2.0 : 0.0
            if measured[k].width > requests[k].maxWidth + slack { return false }
        }
        return true
    }

    private static func axisSpoken(_ axis: String, _ from: String, _ to: String) -> String {
        to.isEmpty ? axis + ": " + from : from.isEmpty ? axis + ": " + to : axis + ": " + from + " to " + to
    }

    private static func line(_ x1: Double, _ y1: Double, _ x2: Double, _ y2: Double, _ stroke: Stroke) -> DrawOp {
        .path(DrawOp.Path([.moveTo(x: x1, y: y1), .lineTo(x: x2, y: y2)], nil, stroke))
    }

    /// A label with its top at `y` (`hanging`), centred on `x` when `middle`, else starting there.
    private static func horizontal(_ req: TextRequest, _ m: TextMeasurement, _ x: Double, _ y: Double, _ middle: Bool, _ token: String) -> DrawOp.Text {
        let l = middle ? x - m.width / 2.0 : x
        return SceneText.placed(req, m, left: l, top: y, width: m.width, align: .center, color: .token(token))
    }

    /// A label turned −90° about (`x`, `y`) as Mermaid's `rotate(-90)` turns it: it reads upward, its
    /// top towards the left at `x`, ending at `y` (or centred on it when `middle`). The op's box is the
    /// unturned box with the same centre, and the turn is about that centre.
    private static func vertical(_ req: TextRequest, _ m: TextMeasurement, _ x: Double, _ y: Double, _ middle: Bool, _ token: String) -> DrawOp.Text {
        let cx = x + m.height / 2.0
        let cy = middle ? y : y - m.width / 2.0
        let op = SceneText.placed(req, m, left: cx - m.width / 2.0, top: cy - m.height / 2.0, width: m.width, align: .center, color: .token(token))
        let b = op.box
        let turn = TextRotation(-90.0, b.x + b.width / 2.0, b.y + b.height / 2.0)
        return DrawOp.Text(op.text, op.size, op.weight, op.color, op.box, op.lines, op.spans, op.direction, rotation: turn)
    }

    /// The box a −90° text op covers once turned.
    private static func turned(_ op: DrawOp.Text) -> Box {
        let b = op.box
        let cx = b.x + b.width / 2.0
        let cy = b.y + b.height / 2.0
        return Box(cx - b.height / 2.0, cy - b.width / 2.0, b.height, b.width)
    }

    private static func union(_ a: Box?, _ b: Box) -> Box {
        guard let a else { return b }
        let x0 = a.x < b.x ? a.x : b.x
        let y0 = a.y < b.y ? a.y : b.y
        let x1 = a.x + a.width > b.x + b.width ? a.x + a.width : b.x + b.width
        let y1 = a.y + a.height > b.y + b.height ? a.y + a.height : b.y + b.height
        return Box(x0, y0, x1 - x0, y1 - y0)
    }

    /// A colour SVG reads from Mermaid's checked value: `#rgb` or `#rrggbb` (without `#` it is no colour), else nil.
    private static func hex(_ s: String?) -> Rgba? {
        guard let s else { return nil }
        let u = Array(s.utf16)
        if u.first != ch("#") { return nil }
        let digits = Array(u[1...])
        func v(_ c: UInt16) -> Int {
            if c >= ch("0") && c <= ch("9") { return Int(c - ch("0")) }
            if c >= ch("a") && c <= ch("f") { return Int(c - ch("a")) + 10 }
            return Int(c &- ch("A")) + 10
        }
        if digits.count == 3 { return Rgba(v(digits[0]) * 17, v(digits[1]) * 17, v(digits[2]) * 17, 0xff) }
        if digits.count != 6 { return nil }
        return Rgba(v(digits[0]) * 16 + v(digits[1]), v(digits[2]) * 16 + v(digits[3]), v(digits[4]) * 16 + v(digits[5]), 0xff)
    }

    /// `stroke-width`'s digits (`2px`), at most 1000; 0 for none.
    private static func pixels(_ s: String?) -> Double {
        guard let s else { return 0.0 }
        let u = Array(s.utf16)
        if u.count < 3 { return 0.0 }
        var v = 0.0
        for k in 0..<(u.count - 2) {
            v = v * 10.0 + Double(Int(u[k]) - Int(ch("0")))
            if v > maxRadius { return maxRadius }
        }
        return v
    }

    /// `EstimatedSize.of` for `model`: Mermaid's 500-point square; fitted to a narrow width, as wide as
    /// the width class and taller by the title and axis bands (the plot is square).
    static func estimate(_ model: QuadrantModel, _ viewport: Viewport, _ policy: LayoutPolicy) -> EstimatedSize {
        if model.isEmpty { return EstimatedSize.zero }
        let side = side(viewport, policy, 14.0)
        if side == chartSize { return EstimatedSize(width: side, height: side) }
        let band = axisPadding * 2.0 + axisSize
        let showX = !model.xAxisLeft.isEmpty || !model.xAxisRight.isEmpty
        let showY = !model.yAxisBottom.isEmpty || !model.yAxisTop.isEmpty
        let plot = side - quadrantPadding * 2.0 - (showY ? band : 0.0)
        let title = (model.drawnTitle ?? "").isEmpty ? 0.0 : titleSize + titlePadding * 2.0
        return EstimatedSize(width: side, height: plot + quadrantPadding * 2.0 + (showX ? band : 0.0) + title)
    }
}
