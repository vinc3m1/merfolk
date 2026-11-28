// The radar chart's layout and scene: internal. Port changes line by line to RadarScene.kt.
// Arithmetic only (tools/check-float-ops.sh).
//
// The geometry is Mermaid 12.2.0's radar renderer (diagrams/radar/renderer.ts and styles.ts, MIT,
// Copyright (c) 2014 - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md) with the default `radar`
// settings: a 600 × 600 chart in 50-point margins, the radius half the smaller side, a ring for each
// tick at `radius × (i + 1) / ticks` (circles, or polygons through the axes), each axis from the
// centre to `radius × axisScaleFactor` with its label at `radius × axisLabelFactor + 4` along it,
// anchored away from the centre, the curves through each entry's `radius × (v − min) / (max − min)`
// (clipped to min and max) along its axis, closed Catmull-Rom curves (tension 0.17) as cubic Béziers
// with the circle rings, polygons with the polygon rings, the legend's 12-point boxes 20 apart at
// three quarters of the way to the top-right corner, the title at the top.
//
// No trigonometry: axis i of n points at `i / n` of a turn from twelve o'clock, so its direction is
// (sin, −cos) of that turn, which PieTrig.sinCosFraction gives: the quarter turns counted exactly in
// whole numbers and the rest by the pie chart's polynomials (exact 0 and ±1 at the quarter turns; for
// any other axis count Mermaid's JavaScript cosines and sines differ from these in the last bits only).
//
// Colours are the redux themes' as Mermaid's radar styles take them: the curves `cScale0` to
// `cScale11` at `radar.curveOpacity` (0.5) with a solid outline, the rings `radar.graticuleColor`
// (`#DEDEDE`) at `radar.graticuleOpacity` (0.3), the axes `radar.axisColor` (theme-default's
// `lineColor`, `#333333`, which the radar styles read in every theme), the texts the drawing's
// `textColor`. Mermaid styles only twelve curves; merfolk takes the colours round again for more.
// Dark, Mermaid's axes are that same `#333333` on the redux-dark-color background `#333`, so they
// cannot be seen; where the source sets no `radar.axisColor` merfolk draws them in the dark theme's
// `lineColor` (`#CCCCCC`).
//
// Where Mermaid's view box cuts what it draws (a long label at the left or right, the legend, rings
// past the radius when `ticks` is not whole), merfolk widens the scene to hold it.
//
// Adaptive, for a bounded width the 700-point chart does not fit at readable size: the chart is as
// wide as the width class, the radius as large as the axis labels at their sizes leave room for, the
// title above it and the legend below (Adaptations.fitChart, Adaptations.legendBelow). A radius that
// would be under 60 keeps Mermaid's chart, as authored, for the view to pan.

enum RadarScene {
    static let axis = "radar.axisColor"
    static let graticule = "radar.graticuleColor"
    static let text = "textColor"

    /// merfolk's: black with the alpha of `radar.curveOpacity`, which the curve fills are drawn with.
    static let curveOpacity = "radarCurveOpacity"

    /// merfolk's: black with the alpha of `radar.graticuleOpacity`, which the ring fill is drawn with.
    static let graticuleOpacity = "radarGraticuleOpacity"

    /// merfolk's: the rings' fill, `radar.graticuleColor` at `radar.graticuleOpacity`.
    static let graticuleFill = "radarGraticuleFill"

    /// A curve's colour: `cScale<k>`.
    static func curveColor(_ k: Int) -> String { "cScale" + String(k % slots) }

    /// merfolk's: curve `k`'s fill, `cScale<k>` at `radar.curveOpacity`.
    static func curveFill(_ k: Int) -> String { "radarCurveFill[" + String(k % slots) + "]" }

    private static let slots = 12
    private static let axisDefault = Rgba(0x33, 0x33, 0x33, 0xff)
    private static let graticuleDefault = Rgba(0xDE, 0xDE, 0xDE, 0xff)

    // renderer.ts's and the radar theme's defaults.
    private static let defaultWidth = 600.0
    private static let defaultHeight = 600.0
    private static let margin = 50.0
    private static let axisScale = 1.0
    private static let axisLabel = 1.05
    private static let tension = 0.17
    private static let labelPad = 4.0
    private static let legendBox = 12.0
    private static let legendTextX = 16.0
    private static let legendLine = 20.0
    private static let titleSize = 14.0
    private static let axisStroke = 2.0
    private static let axisLabelSize = 12.0
    private static let curveOpacityDefault = 0.5
    private static let curveStroke = 2.0
    private static let graticuleOpacityDefault = 0.3
    private static let graticuleStroke = 1.0
    private static let legendSize = 12.0

    /// Fitted: the room kept at the canvas's sides, the smallest radius kept, the gap above the legend.
    private static let fitPad = 8.0
    private static let minRadius = 60.0
    private static let legendGap = 16.0

    private static let hLeft = 0
    private static let hCenter = 1
    private static let hRight = 2
    private static let vTop = 0
    private static let vMiddle = 1
    /// `dominant-baseline: auto`: the first line's baseline at y.
    private static let vBaseline = 2

    /// The settings and theme values a source sets, over Mermaid's defaults.
    private struct Style {
        let width: Double
        let height: Double
        let marginTop: Double
        let marginRight: Double
        let marginBottom: Double
        let marginLeft: Double
        let axisScale: Double
        let axisLabel: Double
        let tension: Double
        var titleSize = RadarScene.titleSize
        var axisStroke = RadarScene.axisStroke
        var axisLabelSize = RadarScene.axisLabelSize
        var curveOpacity = RadarScene.curveOpacityDefault
        var curveStroke = RadarScene.curveStroke
        var graticuleOpacity = RadarScene.graticuleOpacityDefault
        var graticuleStroke = RadarScene.graticuleStroke
        var legendSize = RadarScene.legendSize

        init(_ model: RadarModel) {
            width = model.settings.width ?? RadarScene.defaultWidth
            height = model.settings.height ?? RadarScene.defaultHeight
            marginTop = model.settings.marginTop ?? RadarScene.margin
            marginRight = model.settings.marginRight ?? RadarScene.margin
            marginBottom = model.settings.marginBottom ?? RadarScene.margin
            marginLeft = model.settings.marginLeft ?? RadarScene.margin
            axisScale = model.settings.axisScaleFactor ?? RadarScene.axisScale
            axisLabel = model.settings.axisLabelFactor ?? RadarScene.axisLabel
            tension = model.settings.curveTension ?? RadarScene.tension
            for v in model.themeVariables {
                guard let d = RadarScene.number(v.value) else { continue }
                switch v.name {
                case "fontSize": if d > 0.0 { titleSize = d }
                case "radar.axisStrokeWidth": axisStroke = d
                case "radar.axisLabelFontSize": if d > 0.0 { axisLabelSize = d }
                case "radar.curveOpacity": curveOpacity = RadarScene.clamp01(d)
                case "radar.curveStrokeWidth": curveStroke = d
                case "radar.graticuleOpacity": graticuleOpacity = RadarScene.clamp01(d)
                case "radar.graticuleStrokeWidth": graticuleStroke = d
                case "radar.legendFontSize": if d > 0.0 { legendSize = d }
                default: break
                }
            }
        }
    }

    private static func clamp01(_ d: Double) -> Double { d < 0.0 ? 0.0 : d > 1.0 ? 1.0 : d }

    /// A theme value as a number: digits with one `.`, `px` after it or not, at most 1000; else nil.
    private static func number(_ value: String) -> Double? {
        let t = Array(MermaidLexing.jsTrim(value).utf16)
        let s = t.count >= 2 && t[t.count - 2] == ch("p") && t[t.count - 1] == ch("x") ? Array(t[0..<(t.count - 2)]) : t
        if s.isEmpty { return nil }
        var dot = false
        for c in s {
            if c == ch(".") && !dot { dot = true } else if !(c >= ch("0") && c <= ch("9")) { return nil }
        }
        if s == [ch(".")] { return nil }
        let d = JsNumber.parse(utf16String(s))
        return d > 1000.0 ? nil : d
    }

    /// `theme`'s palette for `dark` with the radar tokens added, resolved with `source` overrides, at the opacities `style` sets.
    private static func palette(_ theme: Theme, _ dark: Bool, _ source: [ThemeOverride], _ style: Style) -> Palette {
        let base = dark ? theme.dark : theme.light
        let resolved = ThemeResolver.resolve(dark, [], source)
        var entries: [PaletteEntry] = []
        for e in base.entries { entries.append(PaletteEntry(e.name, resolved.color(e.name) ?? e.color)) }
        // parity: theme token names, fixed ASCII.
        var names = Set<String>() // lookup only, never iterated
        for e in base.entries { names.insert(e.name) }
        func add(_ name: String, _ c: Rgba) {
            if names.insert(name).inserted { entries.append(PaletteEntry(name, c)) }
        }
        add(text, resolved.color(text) ?? Rgba(0, 0, 0, 0xff))
        // Dark, Mermaid's #333333 is the background's colour: the axes take the line colour instead.
        add(axis, resolved.color(axis) ?? (dark ? resolved.color(Tokens.lineColor) ?? axisDefault : axisDefault))
        add(graticule, resolved.color(graticule) ?? graticuleDefault)
        for k in 0..<slots { add(curveColor(k), resolved.color(curveColor(k)) ?? Rgba(0, 0, 0, 0xff)) }
        let carrier = Palette([
            PaletteEntry(curveOpacity, Rgba(0, 0, 0, alpha(style.curveOpacity))),
            PaletteEntry(graticuleOpacity, Rgba(0, 0, 0, alpha(style.graticuleOpacity))),
        ])
        for e in carrier.entries { add(e.name, e.color) }
        for e in derived(resolved, carrier) { add(e.name, e.color) }
        return Palette(entries)
    }

    // parity: opacity is clamped to 0...1 from a digits-only number.
    private static func alpha(_ opacity: Double) -> Int { Int((opacity * 255.0 + 0.5).rounded(.down)) }

    /// The tokens a radar scene derives from others, from `resolved`, at the opacities `base` carries:
    /// each curve's fill and the rings' fill. `ResolvedColors.scenePalette` derives them again when a
    /// view resolves host colours onto the scene's palette. None when `base` has no radar opacities.
    static func derived(_ resolved: ResolvedColors, _ base: Palette) -> [PaletteEntry] {
        guard let curve = base.color(curveOpacity), let rings = base.color(graticuleOpacity) else { return [] }
        var out: [PaletteEntry] = []
        for k in 0..<slots {
            let c = resolved.color(curveColor(k)) ?? base.color(curveColor(k)) ?? Rgba(0, 0, 0, 0xff)
            out.append(PaletteEntry(curveFill(k), faded(c, curve.alpha)))
        }
        let g = resolved.color(graticule) ?? base.color(graticule) ?? graticuleDefault
        out.append(PaletteEntry(graticuleFill, faded(g, rings.alpha)))
        return out
    }

    private static func faded(_ c: Rgba, _ alpha: Int) -> Rgba { Rgba(c.red, c.green, c.blue, (c.alpha * alpha + 127) / 255) }

    private struct MeasurerFailed: Error {}

    static func scene(
        _ model: RadarModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, _ viewport: Viewport, _ policy: LayoutPolicy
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

    /// The authored canvas's width: the chart and its side margins (700).
    private static func authoredWidth(_ model: RadarModel) -> Double {
        let s = model.settings
        return (s.width ?? defaultWidth) + (s.marginLeft ?? margin) + (s.marginRight ?? margin)
    }

    /// Whether adaptive layout fits the chart to `viewport`: bounded, and the authored canvas too wide to read.
    private static func fitted(_ model: RadarModel, _ viewport: Viewport, _ policy: LayoutPolicy, _ fontSize: Double) -> Bool {
        let budget = viewport.budget(fontSize)
        return policy == .adaptive && budget != Double.infinity && authoredWidth(model) > budget && viewport.widthClass.floor < authoredWidth(model)
    }

    /// One text placed relative to the centre: anchored at (`x`, `y`) by its horizontal and vertical position.
    private struct Label {
        let req: TextRequest
        let m: TextMeasurement
        let x: Double
        let y: Double
        let h: Int
        let v: Int

        func left() -> Double {
            let w = m.width
            return h == RadarScene.hLeft ? x : h == RadarScene.hCenter ? x - w / 2.0 : x - w
        }

        func top() -> Double {
            let hh = m.height
            // `dominant-baseline: auto`: the first line's baseline at y, its descenders below.
            return v == RadarScene.vTop ? y : v == RadarScene.vMiddle ? y - hh / 2.0 : y - (m.lines.first?.baseline ?? hh)
        }
    }

    /// The extent of what is drawn, about the centre.
    private struct Extent {
        var x0 = Double.infinity
        var y0 = Double.infinity
        var x1 = -Double.infinity
        var y1 = -Double.infinity

        mutating func add(_ x: Double, _ y: Double) {
            if x.isNaN || y.isNaN || x.isInfinite || y.isInfinite { return }
            if x < x0 { x0 = x }
            if y < y0 { y0 = y }
            if x > x1 { x1 = x }
            if y > y1 { y1 = y }
        }

        mutating func box(_ x: Double, _ y: Double, _ w: Double, _ h: Double) {
            add(x, y)
            add(x + w, y + h)
        }
    }

    private static func build(
        _ model: RadarModel, _ measurer: any TextMeasurer, _ fallback: Bool, _ theme: Theme, _ control: Control, _ viewport: Viewport,
        _ policy: LayoutPolicy
    ) throws -> Scene? {
        var work = 0
        for c in model.curves { work += c.entries.count }
        let ringTotal = ringCount(model.ticks)
        if !control.charge(work + model.axes.count * (ringTotal + 2) + 16) { return nil }
        let style = Style(model)
        let fontSize = theme.metrics.fontSize
        let n = model.axes.count

        let (cosA, sinA) = directions(n)

        // The texts, measured in one batch: the axis labels, the legend names, the title.
        var requests: [TextRequest] = []
        for a in model.axes { requests.append(TextRequest(a.label, size: style.axisLabelSize)) }
        for c in model.curves { requests.append(TextRequest(c.label, size: style.legendSize)) }
        let title = model.drawnTitle ?? ""
        requests.append(TextRequest(title, size: style.titleSize))
        guard let measured = Planner.measureOnce(measurer, requests), measured.count == requests.count else { throw MeasurerFailed() }

        var adapted = fitted(model, viewport, policy, fontSize)
        var radius = (style.width < style.height ? style.width : style.height) / 2.0
        let canvasWidth = viewport.widthClass.floor
        if adapted {
            var widths = [Double](repeating: 0.0, count: n)
            for i in 0..<n { widths[i] = measured[i].width }
            if let r = fitRadius(model, style, cosA, widths, canvasWidth) { radius = r } else { adapted = false }
        }

        // relativeRadius's ends: max is the option, else the largest entry of any curve.
        var maxValue = model.max ?? -Double.infinity
        if model.max == nil {
            for c in model.curves {
                var m = -Double.infinity
                for e in c.entries { m = XyChartParser.jsMax(m, e) }
                maxValue = XyChartParser.jsMax(maxValue, m)
            }
        }
        let minValue = model.min

        var extent = Extent()
        var ops: [DrawOp] = []
        var labels: [Label] = []

        // The rings.
        var rings: [Double] = []
        var i = 0
        while Double(i) < model.ticks && i < maxRings {
            rings.append((radius * Double(i + 1)) / model.ticks)
            i += 1
        }

        // The axes and their labels.
        var axisEnds: [Point] = []
        for k in 0..<n {
            let x2 = radius * style.axisScale * cosA[k]
            let y2 = radius * style.axisScale * sinA[k]
            axisEnds.append(Point(x2, y2))
            extent.add(x2, y2)
            let h = cosA[k] > 0.01 ? hLeft : cosA[k] < -0.01 ? hRight : hCenter
            let v = sinA[k] > 0.01 ? vTop : sinA[k] < -0.01 ? vBaseline : vMiddle
            let label = Label(
                req: requests[k], m: measured[k], x: radius * style.axisLabel * cosA[k] + labelPad * cosA[k],
                y: radius * style.axisLabel * sinA[k] + labelPad * sinA[k], h: h, v: v
            )
            labels.append(label)
            extent.box(label.left(), label.top(), measured[k].width, measured[k].height)
        }
        for r in rings { extent.box(-r, -r, 2.0 * r, 2.0 * r) }
        extent.add(0.0, 0.0)

        // The curves' points.
        var curvePoints: [[Point]?] = []
        for c in model.curves {
            if c.entries.count != n || n == 0 {
                curvePoints.append(nil)
                continue
            }
            var pts: [Point] = []
            for k in 0..<n {
                let clipped = XyChartParser.jsMin(XyChartParser.jsMax(c.entries[k], minValue), maxValue)
                let r = (radius * (clipped - minValue)) / (maxValue - minValue)
                pts.append(Point(r * cosA[k], r * sinA[k]))
            }
            curvePoints.append(pts)
        }
        var curveCommands: [[PathCommand]?] = []
        for pts in curvePoints {
            guard let pts, finite(pts) else {
                curveCommands.append(nil)
                continue
            }
            let cmds = model.graticule == .circle ? roundCurve(pts, style.tension) : polygon(pts)
            for cmd in cmds {
                switch cmd {
                case .moveTo(let x, let y): extent.add(x, y)
                case .lineTo(let x, let y): extent.add(x, y)
                case .cubicTo(let x1, let y1, let x2, let y2, let x, let y):
                    extent.add(x1, y1)
                    extent.add(x2, y2)
                    extent.add(x, y)
                case .close: break
                }
            }
            curveCommands.append(cmds)
        }

        // The title above, the legend at the top right (as authored) or below (fitted).
        let titleMeasure = measured[requests.count - 1]
        let titleRequest = requests[requests.count - 1]
        var titleLabel: Label?
        let legendX: Double
        let legendY: Double
        if !adapted {
            titleLabel = title.isEmpty
                ? nil : Label(req: titleRequest, m: titleMeasure, x: 0.0, y: -style.height / 2.0 - style.marginTop, h: hCenter, v: vTop)
            legendX = ((style.width / 2.0 + style.marginRight) * 3.0) / 4.0
            legendY = (-(style.height / 2.0 + style.marginTop) * 3.0) / 4.0
            // Mermaid's canvas.
            extent.box(
                -(style.marginLeft + style.width / 2.0), -(style.marginTop + style.height / 2.0), authoredWidth(model),
                style.height + style.marginTop + style.marginBottom
            )
        } else {
            let top = extent.y0
            titleLabel = title.isEmpty ? nil : Label(req: titleRequest, m: titleMeasure, x: 0.0, y: top - fitPad - titleMeasure.height, h: hCenter, v: vTop)
            legendX = -canvasWidth / 2.0 + fitPad
            legendY = extent.y1 + legendGap
            extent.box(-canvasWidth / 2.0, top, canvasWidth, 0.0)
        }
        if let titleLabel { extent.box(titleLabel.left(), titleLabel.top(), titleLabel.m.width, titleLabel.m.height) }
        var legendRows: [Box] = []
        if model.showLegend {
            for k in model.curves.indices {
                let y = legendY + Double(k) * legendLine
                let m = measured[n + k]
                let h = m.height > legendBox ? m.height : legendBox
                let row = Box(legendX, y, legendTextX + m.width, h)
                legendRows.append(row)
                extent.box(row.x, row.y, row.width, row.height)
            }
        }

        // The scene's origin: the extent's top-left, padded where fitted.
        let pad = adapted ? fitPad : 0.0
        let ox = -extent.x0
        let oy = -extent.y0 + pad
        let sceneWidth = extent.x1 - extent.x0
        let sceneHeight = extent.y1 - extent.y0 + 2.0 * pad

        // Draw: rings, axes, curves, legend, title.
        let ringFill = ColorRef.token(graticuleFill)
        let ringStroke = Stroke(.token(graticule), style.graticuleStroke, [])
        for r in rings {
            if model.graticule == .circle {
                ops.append(.ellipse(DrawOp.Ellipse(ox, oy, r, r, ringFill, ringStroke)))
            } else if n > 0 {
                var cmds: [PathCommand] = []
                for k in 0..<n {
                    let x = r * cosA[k] + ox
                    let y = r * sinA[k] + oy
                    cmds.append(k == 0 ? .moveTo(x: x, y: y) : .lineTo(x: x, y: y))
                }
                cmds.append(.close)
                ops.append(.path(DrawOp.Path(cmds, ringFill, ringStroke)))
            }
        }
        var elements: [SceneElement] = []
        let axisLine = Stroke(.token(axis), style.axisStroke, [])
        for k in 0..<n {
            let a = model.axes[k]
            let label = labels[k]
            let m = label.m
            let textOp = SceneText.placed(label.req, m, left: label.left() + ox, top: label.top() + oy, width: m.width, align: .center, color: .token(text))
            let line = DrawOp.path(DrawOp.Path([.moveTo(x: ox, y: oy), .lineTo(x: axisEnds[k].x + ox, y: axisEnds[k].y + oy)], nil, axisLine))
            ops.append(.group(DrawOp.Group(a.elementId, [line, .text(textOp)])))
            let box = Box(label.left() + ox, label.top() + oy, m.width, m.height)
            elements.append(SceneElement(a.elementId, .node, box, .roundedRect(HitShape.RoundedRect(box, 0.0)), nil, "Axis: " + a.label, k, nil, a.range))
        }
        for (k, c) in model.curves.enumerated() {
            let color = ColorRef.token(curveColor(k))
            let fill = ColorRef.token(curveFill(k))
            if let cmds = curveCommands[k] {
                let moved = cmds.map { shift($0, ox, oy) }
                ops.append(.group(DrawOp.Group(c.elementId, [.path(DrawOp.Path(moved, fill, Stroke(color, style.curveStroke, [])))])))
            }
        }
        for (k, row) in legendRows.enumerated() {
            let c = model.curves[k]
            let m = measured[n + k]
            let x = row.x + ox
            let y = row.y + oy
            let box = DrawOp.rect(DrawOp.Rect(x, y, legendBox, legendBox, 0.0, .token(curveFill(k)), Stroke(.token(curveColor(k)), 1.0, [])))
            let textOp = SceneText.placed(requests[n + k], m, left: x + legendTextX, top: y, width: m.width, align: .center, color: .token(text))
            ops.append(.group(DrawOp.Group(c.elementId, [box, .text(textOp)])))
        }
        if let titleLabel {
            let m = titleLabel.m
            ops.append(
                .text(SceneText.placed(titleLabel.req, m, left: titleLabel.left() + ox, top: titleLabel.top() + oy, width: m.width, align: .center,
                                       color: .token(text)))
            )
        }
        for (k, c) in model.curves.enumerated() {
            let legendRow: Box? = k < legendRows.count ? Box(legendRows[k].x + ox, legendRows[k].y + oy, legendRows[k].width, legendRows[k].height) : nil
            var bounds: Box?
            var hit: HitShape?
            if let pts = curvePoints[k], finite(pts), curveCommands[k] != nil {
                let moved = pts.map { Point($0.x + ox, $0.y + oy) }
                bounds = boundsOf(moved)
                hit = moved.count >= 3 ? .polygon(HitShape.Polygon(moved)) : moved.count == 2 ? .polyline(HitShape.Polyline(moved, style.curveStroke / 2.0)) : nil
            }
            let b = bounds ?? legendRow ?? Box(ox, oy, 0.0, 0.0)
            var parts: [String] = []
            for (e, v) in c.entries.enumerated() {
                let name = e < n && c.entries.count == n ? model.axes[e].label + " " : ""
                parts.append(name + JsNumber.string(v))
            }
            elements.append(
                SceneElement(
                    c.elementId, .node, b, hit ?? .roundedRect(HitShape.RoundedRect(b, 0.0)), legendRow, c.label + ": " + parts.joined(separator: ", "),
                    n + k, nil, c.range
                )
            )
        }

        var source: [ThemeOverride] = []
        for v in model.themeVariables { source.append(ThemeOverride(v.name, v.value, range: v.range)) }
        let light = palette(theme, false, source, style)
        let dark = palette(theme, true, source, style)
        let budget = viewport.budget(fontSize)
        let widthClass = policy == .adaptive ? viewport.widthClass : WidthClass.unbounded
        let fits = !viewport.widthClass.isBounded || sceneWidth <= budget
        let fitScale = viewport.widthClass.isBounded && sceneWidth > viewport.widthClass.floor ? viewport.widthClass.floor / sceneWidth : 1.0
        let adaptations = !adapted ? [] : legendRows.isEmpty ? [Adaptations.fitChart] : [Adaptations.fitChart, Adaptations.legendBelow]
        let report = AdaptationReport(adaptations, fallback, policy, widthClass, nil, nil, 0, fits, fontSize * fitScale, 1, 1, .none)
        return Scene(
            sceneWidth, sceneHeight, light, dark, ops, elements, report, accessibilityTitle: model.accTitle ?? model.drawnTitle,
            accessibilityDescription: model.accDescr, sourceTheme: source
        )
    }

    /// The axes' directions, (cos, sin): (sin, -cos) of i / n of a turn.
    private static func directions(_ n: Int) -> ([Double], [Double]) {
        var cosA = [Double](repeating: 0.0, count: n)
        var sinA = [Double](repeating: 0.0, count: n)
        for i in 0..<n {
            let sc = PieTrig.sinCosFraction(i, n)
            cosA[i] = sc.0
            sinA[i] = -sc.1
        }
        return (cosA, sinA)
    }

    /// Fitted, the radius as large as the axis labels at the sides (`widths` wide) leave room for in half
    /// of `canvasWidth`; nil for one under 60, where Mermaid's chart is kept.
    private static func fitRadius(_ model: RadarModel, _ style: Style, _ cosA: [Double], _ widths: [Double], _ canvasWidth: Double) -> Double? {
        let half = canvasWidth / 2.0 - fitPad
        var r = half / (style.axisScale > 0.0 ? style.axisScale : 1.0)
        let outer = ringOuter(model.ticks)
        if outer > 0.0 && half / outer < r { r = half / outer }
        for i in cosA.indices {
            let c = cosA[i] < 0.0 ? -cosA[i] : cosA[i]
            if c <= 0.01 || !(style.axisLabel > 0.0) { continue }
            let room = ((half - (i < widths.count ? widths[i] : 0.0)) / c - labelPad) / style.axisLabel
            if room < r { r = room }
        }
        return r < minRadius || r.isNaN ? nil : r
    }

    /// At most this many rings: `ticks` is at most 32, so only a fraction can ask for one more.
    private static let maxRings = 33

    /// How many rings Mermaid's `for (i = 0; i < ticks; i++)` draws.
    private static func ringCount(_ ticks: Double) -> Int {
        var i = 0
        while Double(i) < ticks && i < maxRings { i += 1 }
        return i
    }

    /// The outermost ring as a share of the radius: `ceil(ticks) / ticks`, 0 for none.
    private static func ringOuter(_ ticks: Double) -> Double {
        let count = ringCount(ticks)
        return count == 0 ? 0.0 : Double(count) / ticks
    }

    private static func finite(_ pts: [Point]) -> Bool {
        for p in pts where p.x.isNaN || p.y.isNaN || p.x.isInfinite || p.y.isInfinite { return false }
        return true
    }

    private static func shift(_ cmd: PathCommand, _ dx: Double, _ dy: Double) -> PathCommand {
        switch cmd {
        case .moveTo(let x, let y): return .moveTo(x: x + dx, y: y + dy)
        case .lineTo(let x, let y): return .lineTo(x: x + dx, y: y + dy)
        case .cubicTo(let x1, let y1, let x2, let y2, let x, let y): return .cubicTo(x1: x1 + dx, y1: y1 + dy, x2: x2 + dx, y2: y2 + dy, x: x + dx, y: y + dy)
        case .close: return .close
        }
    }

    /// closedRoundCurve: from each point to the next, a cubic Bézier with Catmull-Rom control points at `tension`.
    private static func roundCurve(_ points: [Point], _ tension: Double) -> [PathCommand] {
        let count = points.count
        guard let first = points.first else { return [] }
        var out: [PathCommand] = [.moveTo(x: first.x, y: first.y)]
        for i in 0..<count {
            let p0 = points[(i - 1 + count) % count]
            let p1 = points[i]
            let p2 = points[(i + 1) % count]
            let p3 = points[(i + 2) % count]
            out.append(
                .cubicTo(
                    x1: p1.x + (p2.x - p0.x) * tension, y1: p1.y + (p2.y - p0.y) * tension, x2: p2.x - (p3.x - p1.x) * tension,
                    y2: p2.y - (p3.y - p1.y) * tension, x: p2.x, y: p2.y
                )
            )
        }
        out.append(.close)
        return out
    }

    private static func polygon(_ points: [Point]) -> [PathCommand] {
        var out: [PathCommand] = []
        for (k, p) in points.enumerated() { out.append(k == 0 ? .moveTo(x: p.x, y: p.y) : .lineTo(x: p.x, y: p.y)) }
        out.append(.close)
        return out
    }

    private static func boundsOf(_ pts: [Point]) -> Box {
        guard let first = pts.first else { return Box(0.0, 0.0, 0.0, 0.0) }
        var x0 = first.x
        var y0 = first.y
        var x1 = x0
        var y1 = y0
        for p in pts {
            if p.x < x0 { x0 = p.x }
            if p.y < y0 { y0 = p.y }
            if p.x > x1 { x1 = p.x }
            if p.y > y1 { y1 = p.y }
        }
        return Box(x0, y0, x1 - x0, y1 - y0)
    }

    /// `EstimatedSize.of` for `model`, with each text's width guessed at 0.6 em a character and its height
    /// 1.25 em: Mermaid's 700-point square, wider where axis labels or the legend reach past its sides;
    /// fitted to a narrow width, the width class's floor by the fitted scene's height (rings, axes and
    /// labels about the centre at `fitRadius`'s radius, the title above, the legend below), or the
    /// authored chart where that radius would be under 60.
    static func estimate(_ model: RadarModel, _ viewport: Viewport, _ policy: LayoutPolicy) -> EstimatedSize {
        if model.isEmpty { return EstimatedSize.zero }
        let style = Style(model)
        let n = model.axes.count
        let (cosA, sinA) = directions(n)
        var widths = [Double](repeating: 0.0, count: n)
        for i in 0..<n { widths[i] = guessWidth(model.axes[i].label, style.axisLabelSize) }
        let fittedRadius = fitted(model, viewport, policy, 14.0) ? fitRadius(model, style, cosA, widths, viewport.widthClass.floor) : nil
        guard let r = fittedRadius else {
            // Mermaid's canvas, widened for the labels and the legend rows past its sides.
            let radius = (style.width < style.height ? style.width : style.height) / 2.0
            var x0 = -(style.marginLeft + style.width / 2.0)
            var x1 = style.width / 2.0 + style.marginRight
            for k in 0..<n {
                let x = radius * style.axisLabel * cosA[k] + labelPad * cosA[k]
                let left = cosA[k] > 0.01 ? x : cosA[k] < -0.01 ? x - widths[k] : x - widths[k] / 2.0
                if left < x0 { x0 = left }
                if left + widths[k] > x1 { x1 = left + widths[k] }
            }
            if model.showLegend {
                let legendX = ((style.width / 2.0 + style.marginRight) * 3.0) / 4.0
                for c in model.curves {
                    let right = legendX + legendTextX + guessWidth(c.label, style.legendSize)
                    if right > x1 { x1 = right }
                }
            }
            return EstimatedSize(width: x1 - x0, height: style.height + style.marginTop + style.marginBottom)
        }
        var top = 0.0
        var bottom = 0.0
        let outer = r * ringOuter(model.ticks)
        if -outer < top { top = -outer }
        if outer > bottom { bottom = outer }
        let labelHeight = style.axisLabelSize * 1.25
        for k in 0..<n {
            let end = r * style.axisScale * sinA[k]
            if end < top { top = end }
            if end > bottom { bottom = end }
            let y = r * style.axisLabel * sinA[k] + labelPad * sinA[k]
            // Hanging below, standing on its baseline (0.8 em down) above, centred at the sides.
            let t = sinA[k] > 0.01 ? y : sinA[k] < -0.01 ? y - style.axisLabelSize * 0.8 : y - labelHeight / 2.0
            if t < top { top = t }
            if t + labelHeight > bottom { bottom = t + labelHeight }
        }
        // As wide as the canvas, or the title or a legend row where wider.
        var width = viewport.widthClass.floor
        if model.showLegend && !model.curves.isEmpty {
            let row = style.legendSize * 1.25 > legendBox ? style.legendSize * 1.25 : legendBox
            bottom += legendGap + Double(model.curves.count - 1) * legendLine + row
            for c in model.curves {
                let w = fitPad + legendTextX + guessWidth(c.label, style.legendSize)
                if w > width { width = w }
            }
        }
        let title = model.drawnTitle ?? ""
        if !title.isEmpty {
            top -= fitPad + style.titleSize * 1.25
            if guessWidth(title, style.titleSize) > width { width = guessWidth(title, style.titleSize) }
        }
        return EstimatedSize(width: width, height: bottom - top + 2.0 * fitPad)
    }

    /// A guess at a text's width without measuring: 0.6 em a character.
    private static func guessWidth(_ text: String, _ size: Double) -> Double { Double(text.utf16.count) * size * 0.6 }
}
