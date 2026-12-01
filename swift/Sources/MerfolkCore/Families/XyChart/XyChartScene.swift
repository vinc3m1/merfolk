// The XY chart's layout and scene: internal. Port changes line by line to XyChartScene.kt.
// Arithmetic only (tools/check-float-ops.sh).
//
// The geometry is Mermaid 12.2.0's chart builder (diagrams/xychart/chartBuilder/: orchestrator.ts,
// components/chartTitle.ts, legend.ts, axis/baseAxis.ts, bandAxis.ts, linearAxis.ts, plot/barPlot.ts,
// linePlot.ts) and its renderer's bar values (xychartRenderer.ts), MIT, Copyright (c) 2014 - 2022 Knut
// Sveidqvist; see THIRD_PARTY_NOTICES.md. With the default `xyChart` settings: a 700 × 500 chart, the
// plot given half of each first, then the title band (20 + 2 × 10), the x-axis (labels 14 + 2 × 5,
// ticks 5, line 2, title 16 + 2 × 5) and the y-axis take their room in that order, each part only
// where it fits, the legend at the right when it fits, the plot taking what is left; d3's ticks,
// linear and band scales (XyChartScale.swift); bars 95% of the smaller of twice the axis's outer
// padding and the tick distance, standing on the plot's bottom (or running from its left edge); lines
// through the points; a line's point labels 12 points, 10 above each point. A horizontal chart puts
// the x-axis at the left and the y-axis at the top. Text sizes are the host measurer's.
//
// Where merfolk draws differently: a bar with no value (a band axis with more categories than the
// series has values) or a height that is not above 0 is not drawn, as SVG drops a NaN or negative
// height; a line stops at its first missing value, as a browser stops drawing a path at its first NaN.
//
// Adaptive, for a bounded width the 700-point chart does not fit at readable size: the chart is laid
// out by the same arithmetic at the width class's floor, its text sizes kept, and when the x-axis
// labels at the bottom would run into each other they are turned −90° (Mermaid's own
// `xAxis.labelRotation`), the axis growing to hold them (Adaptations.fitChart). When labels still
// meet (the values along the top of a horizontal chart, or turned labels taller than their step), the
// chart is laid out at the narrowest whole width up to the authored one at which they stand apart,
// found by halving, for the view to scale down; when only the authored width does, it is as authored.

enum XyChartScene {
    /// The redux themes' plot colours (`xyChart.plotColorPalette`).
    static let defaultPalette = "#FFF4DD,#FFD8B1,#FFA07A,#ECEFF1,#D6DBDF,#C3E0A8,#FFB6A4,#FFD74D,#738FA7,#FFFFF0"

    static let titleToken = "xyChart.titleColor"
    static let legendText = "xyChart.legendTextColor"
    static let background = "xyChart.backgroundColor"

    /// Mermaid's redux themes leave `dataLabelColor` to theme-default's: its `primaryTextColor`, the inverse of `#ECECFF`.
    static let dataLabel = "xyChart.dataLabelColor"
    private static let dataLabelDefault = Rgba(0x13, 0x13, 0x00, 0xff)

    static func axisToken(_ x: Bool, _ part: String) -> String { "xyChart." + (x ? "xAxis" : "yAxis") + part + "Color" }

    private static let tokens = [
        titleToken, legendText, axisToken(true, "Title"), axisToken(true, "Label"), axisToken(true, "Tick"), axisToken(true, "Line"),
        axisToken(false, "Title"), axisToken(false, "Label"), axisToken(false, "Tick"), axisToken(false, "Line"), background,
    ]

    private static let left = 0
    private static let bottom = 1
    private static let top = 2

    private static let hLeft = 0
    private static let hCenter = 1
    private static let hRight = 2
    private static let vTop = 0
    private static let vMiddle = 1
    /// `dominant-baseline: auto`: the first line's baseline at y.
    private static let vBaseline = 2

    private static let barWidthToTickWidthRatio = 0.7
    private static let maxOuterPaddingPercentForWrtLabel = 0.2
    private static let barPaddingPercent = 0.05
    private static let lineWidth = 2.0
    private static let pointLabelSize = 12.0
    private static let pointLabelOffset = 10.0

    /// Fitted, the gap the turned-label test wants between two x-axis labels.
    private static let labelGap = 4.0

    /// `theme`'s palette for `dark` with the XY chart tokens added, resolved with `source` overrides.
    static func palette(_ theme: Theme, _ dark: Bool, _ source: [ThemeOverride], _ control: Control) -> Palette {
        let base = dark ? theme.dark : theme.light
        let resolved = ThemeResolver.forScene(dark, source, control)
        var entries: [PaletteEntry] = []
        for e in base.entries { entries.append(PaletteEntry(e.name, resolved.color(e.name) ?? e.color)) }
        for t in tokens { entries.append(PaletteEntry(t, resolved.color(t) ?? Rgba(0, 0, 0, 0xff))) }
        entries.append(PaletteEntry(dataLabel, resolved.color(dataLabel) ?? dataLabelDefault))
        return Palette(entries)
    }

    /// One axis's settings, resolved.
    private final class AxisCfg {
        let showLabel: Bool
        let labelFontSize: Double
        let labelPadding: Double
        let showTitle: Bool
        let titleFontSize: Double
        let titlePadding: Double
        let showTick: Bool
        let tickLength: Double
        let tickWidth: Double
        let showAxisLine: Bool
        let axisLineWidth: Double
        var labelRotation: Double

        init(_ s: XyChartAxisSettings) {
            showLabel = s.showLabel ?? true
            labelFontSize = s.labelFontSize ?? 14.0
            labelPadding = s.labelPadding ?? 5.0
            showTitle = s.showTitle ?? true
            titleFontSize = s.titleFontSize ?? 16.0
            titlePadding = s.titlePadding ?? 5.0
            showTick = s.showTick ?? true
            tickLength = s.tickLength ?? 5.0
            tickWidth = s.tickWidth ?? 2.0
            showAxisLine = s.showAxisLine ?? true
            axisLineWidth = s.axisLineWidth ?? 2.0
            labelRotation = s.labelRotation ?? 0.0
        }
    }

    /// The chart's settings, resolved: the source's over Mermaid's defaults.
    private final class Cfg {
        var width: Double
        let height: Double
        let titleFontSize: Double
        let titlePadding: Double
        let showTitle: Bool
        let showLegend: Bool
        let legendFontSize: Double
        let legendPadding: Double
        let showDataLabel: Bool
        let showDataLabelOutsideBar: Bool
        let horizontal: Bool
        let plotReservedSpacePercent: Double
        let xAxis: AxisCfg
        let yAxis: AxisCfg

        init(_ s: XyChartSettings, _ model: XyChartModel) {
            width = s.width ?? 700.0
            height = s.height ?? 500.0
            titleFontSize = s.titleFontSize ?? 20.0
            titlePadding = s.titlePadding ?? 10.0
            showTitle = s.showTitle ?? true
            showLegend = s.showLegend ?? true
            legendFontSize = s.legendFontSize ?? 14.0
            legendPadding = s.legendPadding ?? 10.0
            showDataLabel = s.showDataLabel ?? false
            showDataLabelOutsideBar = s.showDataLabelOutsideBar ?? false
            horizontal = model.drawnOrientation == .horizontal
            plotReservedSpacePercent = s.plotReservedSpacePercent ?? 50.0
            xAxis = AxisCfg(s.xAxis)
            yAxis = AxisCfg(s.yAxis)
        }
    }

    private struct MeasurerFailed: Error {}

    /// Measured texts by size and text, filled in batches.
    private final class Texts {
        private let measurer: any TextMeasurer
        private var index: [CodeUnitKey: Int] = [:] // lookup only, never iterated
        private(set) var requests: [TextRequest] = []
        private var measured: [TextMeasurement] = []
        var rounds = 0

        init(_ measurer: any TextMeasurer) { self.measurer = measurer }

        // Compared by code units, so that texts Swift calls equal but Kotlin does not stay apart, without
        // spelling them out (a category may be tens of thousands of units, looked up for every layout).
        private func key(_ text: String, _ size: Double) -> CodeUnitKey {
            CodeUnitKey(JsNumber.string(size) + "\u{0}" + text)
        }

        func want(_ text: String, _ size: Double) {
            let k = key(text, size)
            if index[k] != nil { return }
            index[k] = requests.count
            requests.append(TextRequest(text, size: size))
        }

        /// Measures what was asked for since the last time.
        func measure() throws {
            if measured.count == requests.count { return }
            let batch = Array(requests[measured.count...])
            guard let result = Planner.measureOnce(measurer, batch), result.count == batch.count else { throw MeasurerFailed() }
            measured.append(contentsOf: result)
            rounds += 1
        }

        func request(_ text: String, _ size: Double) -> TextRequest {
            let i = index[key(text, size)] ?? 0
            return i < requests.count ? requests[i] : TextRequest(text, size: size)
        }

        func get(_ text: String, _ size: Double) -> TextMeasurement {
            let i = index[key(text, size)] ?? 0
            return i < measured.count ? measured[i] : TextMeasurement(width: 0.0, height: 0.0, lines: [], overflowed: false)
        }

        /// Mermaid's getMaxDimension: the widest and the tallest of `texts` at `size`.
        func max(_ texts: [String], _ size: Double) -> (Double, Double) {
            var w = 0.0
            var h = 0.0
            for t in texts {
                let m = get(t, size)
                if m.width > w { w = m.width }
                if m.height > h { h = m.height }
            }
            return (w, h)
        }
    }

    /// An axis: baseAxis.ts with bandAxis.ts or linearAxis.ts.
    private final class Axis {
        let cfg: AxisCfg
        let title: String
        let band: Bool
        let categories: [String]
        private let domainMin: Double
        private let domainMax: Double
        private let texts: Texts
        var x = 0.0
        var y = 0.0
        var w = 0.0
        var h = 0.0
        var position = XyChartScene.left
        var r0 = 0.0
        var r1 = 10.0
        var showTitle = false
        var showLabel = false
        var showTick = false
        var showAxisLine = false
        var outerPadding = 0.0
        var titleTextHeight = 0.0

        /// The label turn in degrees: the setting when within ±90, else none.
        let rotation: Double

        private var bandMap: [[UInt16]: Double] = [:]

        /// Where each category is, by its index (`scaleDatum`, `tickPosition`).
        private var bandAt: [Double] = []
        private var d0: Double
        private var d1: Double
        private var tickCache: [Double]?
        private var tickCacheFrom = 0.0

        init(_ cfg: AxisCfg, _ title: String, _ band: Bool, _ categories: [String], _ domainMin: Double, _ domainMax: Double, _ texts: Texts) {
            self.cfg = cfg
            self.title = title
            self.band = band
            self.categories = categories
            self.domainMin = domainMin
            self.domainMax = domainMax
            self.texts = texts
            d0 = domainMin
            d1 = domainMax
            rotation = cfg.labelRotation >= -90.0 && cfg.labelRotation <= 90.0 ? cfg.labelRotation : 0.0
        }

        func start() -> Double { r0 + outerPadding }

        func end() -> Double { r1 - outerPadding }

        func setRange(_ a: Double, _ b: Double) {
            r0 = a
            r1 = b
            if position == XyChartScene.left { h = b - a } else { w = b - a }
            recalculateScale()
        }

        func placeAt(_ p: Int) {
            position = p
            setRange(r0, r1)
        }

        func recalculateScale() {
            if band {
                bandMap = XyChartScale.band(categories, start(), end())
                bandAt = categories.map { bandMap[Array($0.utf16)] ?? start() }
            } else if position == XyChartScene.left {
                // The y-axis at the left runs up: d3's domain reversed.
                d0 = domainMax
                d1 = domainMin
            } else {
                d0 = domainMin
                d1 = domainMax
            }
        }

        /// A linear axis's tick values, in the scale's domain order.
        func tickNumbers() -> [Double] {
            if let cached = tickCache, tickCacheFrom.bitPattern == d0.bitPattern { return cached }
            let t = XyChartScale.ticks(d0, d1, 10.0)
            tickCache = t
            tickCacheFrom = d0
            return t
        }

        /// The tick labels: the categories, or the tick values as JavaScript writes them.
        func tickLabels() -> [String] {
            if band { return categories }
            return tickNumbers().map { JsNumber.string($0) }
        }

        func tickCount() -> Int { band ? categories.count : tickNumbers().count }

        /// Where tick `k` is along the axis.
        func tickPosition(_ k: Int) -> Double {
            if band { return k < categories.count ? (k < bandAt.count ? bandAt[k] : scaleCategory(categories[k])) : start() }
            let t = tickNumbers()
            return k < t.count ? scaleNumber(t[k]) ?? Double.nan : Double.nan
        }

        func scaleCategory(_ value: String) -> Double { bandMap[Array(value.utf16)] ?? start() }

        func scaleNumber(_ value: Double) -> Double? { XyChartScale.linear(d0, d1, start(), end(), value) }

        /// getScaleValue of a datum's x: a band axis's category, a linear axis's number written as text.
        func scaleX(_ value: String) -> Double? { band ? scaleCategory(value) : scaleNumber(JsNumber.parse(value)) }

        /// `scaleX` of a plot's datum `c`, whose x is `value`: on a band axis the parser gives datum `c`
        /// the `c`th category's text, so it is found by the index, not looked up by a text that may be as
        /// long as the source on every plot's datum.
        func scaleDatum(_ c: Int, _ value: String) -> Double? {
            band && c < bandAt.count && value.utf16Equal(categories[c]) ? bandAt[c] : scaleX(value)
        }

        func tickDistance() -> Double { abs(start() - end()) / Double(tickCount()) }

        func labelDimension() -> (Double, Double) { texts.max(tickLabels(), cfg.labelFontSize) }

        /// Fitted, whether two neighbouring tick labels come within `gap` of each other along the axis:
        /// each label takes its width about its tick, or its height when `turned`.
        func crowded(_ turned: Bool, _ gap: Double) -> Bool {
            let labels = tickLabels()
            var k = 1
            while k < labels.count {
                let a = texts.get(labels[k - 1], cfg.labelFontSize)
                let b = texts.get(labels[k], cfg.labelFontSize)
                let extent = turned ? (a.height + b.height) / 2.0 : (a.width + b.width) / 2.0
                if abs(tickPosition(k) - tickPosition(k - 1)) < extent + gap { return true }
                k += 1
            }
            return false
        }

        func recalculateOuterPaddingToDrawBar() {
            // No ticks (a range too large for a double) give an infinite distance, which Mermaid draws as NaN.
            let distance = tickDistance()
            if !distance.isNaN && !distance.isInfinite && XyChartScene.barWidthToTickWidthRatio * distance > outerPadding * 2.0 {
                outerPadding = ((XyChartScene.barWidthToTickWidthRatio * distance) / 2.0).rounded(.down)
            }
            recalculateScale()
        }

        private func sinRotation() -> Double { Trig.sinTurn(rotation / 360.0) }

        private func cosRotation() -> Double { Trig.cosTurn(rotation / 360.0) }

        private func spaceHorizontally(_ availableWidth: Double, _ availableHeightIn: Double) {
            var availableHeight = availableHeightIn
            if cfg.showAxisLine && availableHeight > cfg.axisLineWidth {
                availableHeight -= cfg.axisLineWidth
                showAxisLine = true
            }
            if cfg.showLabel {
                let space = labelDimension()
                let maxPadding = XyChartScene.maxOuterPaddingPercentForWrtLabel * availableWidth
                outerPadding = space.0 / 2.0 < maxPadding ? space.0 / 2.0 : maxPadding
                var heightRequired = space.1
                if position == XyChartScene.bottom && rotation != 0.0 {
                    let turned = abs(sinRotation() * space.0) + abs(cosRotation() * space.1)
                    if turned > heightRequired { heightRequired = turned }
                }
                heightRequired += cfg.labelPadding * 2.0
                if heightRequired <= availableHeight {
                    availableHeight -= heightRequired
                    showLabel = true
                }
            }
            if cfg.showTick && availableHeight >= cfg.tickLength {
                showTick = true
                availableHeight -= cfg.tickLength
            }
            if cfg.showTitle && !title.isEmpty {
                let space = texts.max([title], cfg.titleFontSize)
                let heightRequired = space.1 + cfg.titlePadding * 2.0
                titleTextHeight = space.1
                if heightRequired <= availableHeight {
                    availableHeight -= heightRequired
                    showTitle = true
                }
            }
            w = availableWidth
            h = availableHeightIn - availableHeight
        }

        private func spaceVertically(_ availableWidthIn: Double, _ availableHeight: Double) {
            var availableWidth = availableWidthIn
            if cfg.showAxisLine && availableWidth > cfg.axisLineWidth {
                availableWidth -= cfg.axisLineWidth
                showAxisLine = true
            }
            if cfg.showLabel {
                let space = labelDimension()
                let maxPadding = XyChartScene.maxOuterPaddingPercentForWrtLabel * availableHeight
                outerPadding = space.1 / 2.0 < maxPadding ? space.1 / 2.0 : maxPadding
                let widthRequired = space.0 + cfg.labelPadding * 2.0
                if widthRequired <= availableWidth {
                    availableWidth -= widthRequired
                    showLabel = true
                }
            }
            if cfg.showTick && availableWidth >= cfg.tickLength {
                showTick = true
                availableWidth -= cfg.tickLength
            }
            if cfg.showTitle && !title.isEmpty {
                let space = texts.max([title], cfg.titleFontSize)
                let widthRequired = space.1 + cfg.titlePadding * 2.0
                titleTextHeight = space.1
                if widthRequired <= availableWidth {
                    availableWidth -= widthRequired
                    showTitle = true
                }
            }
            w = availableWidthIn - availableWidth
            h = availableHeight
        }

        /// calculateSpace: the room the axis takes of the room given, as (width, height).
        func calculateSpace(_ availableWidth: Double, _ availableHeight: Double) -> (Double, Double) {
            if position == XyChartScene.left { spaceVertically(availableWidth, availableHeight) } else { spaceHorizontally(availableWidth, availableHeight) }
            recalculateScale()
            return (w, h)
        }

        /// calculateOffsetByRotation: half the label box's height or width, by the turn's sine.
        func offsetByRotation(_ height: Bool) -> Double {
            if rotation == 0.0 { return 0.0 }
            let d = labelDimension()
            return (sinRotation() * (height ? d.1 : d.0)) / 2.0
        }
    }

    /// One text to draw, as Mermaid's TextElem: anchored at (`x`, `y`) by its horizontal and vertical position, turned about it.
    private struct TextItem {
        let text: String
        let size: Double
        let x: Double
        let y: Double
        let h: Int
        let v: Int
        let color: ColorRef
        let rotation: Double
    }

    /// One laid-out chart: the components' positions and what each draws.
    private struct Layout {
        let cfg: Cfg
        let xAxis: Axis
        let yAxis: Axis
        let titleShown: Bool
        let titleX: Double
        let titleW: Double
        let titleH: Double
        let plotX: Double
        let plotY: Double
        let plotH: Double
        let legend: [Int]
        let legendX: Double
        let legendY: Double
    }

    static func scene(
        _ model: XyChartModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, _ viewport: Viewport, _ policy: LayoutPolicy
    ) -> SceneResult {
        var scene: Scene?
        do {
            scene = try build(model, measurer, false, theme, control, viewport, policy)
        } catch {
            do {
                scene = try build(model, TestTextMeasurer(), true, theme, control, viewport, policy)
            } catch {
                return SceneResult(nil, [Merfolk.tooLargeToLayOutDiagnostic()])
            }
        }
        guard control.stopReason == nil, let scene else { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        return SceneResult(scene, [])
    }

    /// The chart's width: the setting (700), or the width class's floor when adaptive and that does not fit.
    private static func width(_ viewport: Viewport, _ policy: LayoutPolicy, _ fontSize: Double, _ authored: Double) -> Double {
        let budget = viewport.budget(fontSize)
        if policy == .adaptive && budget != Double.infinity && authored > budget {
            let floor = viewport.widthClass.floor
            return floor < authored ? floor : authored
        }
        return authored
    }

    private static func build(
        _ model: XyChartModel, _ measurer: any TextMeasurer, _ fallback: Bool, _ theme: Theme, _ control: Control, _ viewport: Viewport,
        _ policy: LayoutPolicy
    ) throws -> Scene? {
        var points = 0
        for p in model.plots { points += p.data.count }
        if !control.charge(points + model.xAxis.categories.count + 16) { return nil }
        let fontSize = theme.metrics.fontSize
        let texts = Texts(measurer)
        let cfg = Cfg(model.settings, model)
        let authored = cfg.width
        cfg.width = width(viewport, policy, fontSize, authored)
        let fitted = cfg.width != authored
        let title = model.drawnTitle ?? ""
        wantTexts(model, cfg, title, texts)
        try texts.measure()
        var layout = Self.layout(model, cfg, title, texts)
        var layouts = 1
        var turned = false
        if fitted && !cfg.horizontal && layout.xAxis.showLabel && layout.xAxis.rotation == 0.0 && model.settings.xAxis.labelRotation == nil {
            // The labels at the bottom run into each other: turn them as Mermaid's labelRotation does.
            let d = layout.xAxis.labelDimension()
            if d.0 + labelGap > layout.xAxis.tickDistance() {
                cfg.xAxis.labelRotation = -90.0
                layout = Self.layout(model, cfg, title, texts)
                layouts += 1
                turned = true
            }
        }
        if fitted && crowded(layout, turned) {
            // Still too close (the values along the top of a horizontal chart, or turned labels thicker
            // than their step): the narrowest whole width up to the authored one at which they part,
            // found by halving; when only the authored width does, the chart as authored.
            var lo = cfg.width
            var hi = authored
            while hi - lo > 1.0 {
                if !control.charge(points + model.xAxis.categories.count + 16) { return nil }
                let mid = ((lo + hi) / 2.0).rounded(.down)
                if !(mid > lo && mid < hi) { break }
                cfg.width = mid
                layouts += 1
                if crowded(Self.layout(model, cfg, title, texts), turned) { lo = mid } else { hi = mid }
            }
            cfg.width = hi
            if hi == authored {
                cfg.xAxis.labelRotation = model.settings.xAxis.labelRotation ?? 0.0
                turned = false
            }
            layout = Self.layout(model, cfg, title, texts)
            layouts += 1
        }
        let adapted = cfg.width != authored
        var elements: [SceneElement] = []
        guard let ops = try draw(model, theme.sources.variables(model.themeVariables), layout, title, texts, &elements, control) else { return nil }

        var source: [ThemeOverride] = []
        for v in theme.sources.variables(model.themeVariables) { source.append(ThemeOverride(v.name, v.value, range: v.range)) }
        let light = palette(theme, false, source, control)
        let dark = palette(theme, true, source, control)
        let budget = viewport.budget(fontSize)
        let widthClass = policy == .adaptive ? viewport.widthClass : WidthClass.unbounded
        let fits = !viewport.widthClass.isBounded || cfg.width <= budget
        let fitScale = viewport.widthClass.isBounded && cfg.width > viewport.widthClass.floor ? viewport.widthClass.floor / cfg.width : 1.0
        let report = AdaptationReport(
            adapted ? [Adaptations.fitChart] : [], fallback, policy, widthClass, nil, nil, 0, fits, fontSize * fitScale, texts.rounds, layouts, .none
        )
        return Scene(
            cfg.width, cfg.height, light, dark, ops, elements, report, accessibilityTitle: model.accTitle ?? model.drawnTitle,
            accessibilityDescription: model.accDescr, sourceTheme: source
        )
    }

    /// Fitted, whether `l`'s labels run into each other where narrowing the chart brings them closer: the
    /// values along the top of a horizontal chart (`labelGap` apart, as the turn test wants), or the
    /// bottom labels once `turned` (their heights side by side).
    private static func crowded(_ l: Layout, _ turned: Bool) -> Bool {
        if l.cfg.horizontal { return l.yAxis.showLabel && l.yAxis.crowded(false, labelGap) }
        return turned && l.xAxis.showLabel && l.xAxis.crowded(true, 0.0)
    }

    private static func xAxisOf(_ model: XyChartModel, _ cfg: Cfg, _ texts: Texts) -> Axis {
        let a = model.xAxis
        return Axis(cfg.xAxis, a.title, a.kind == .band, a.categories, a.min, a.max, texts)
    }

    private static func yAxisOf(_ model: XyChartModel, _ cfg: Cfg, _ texts: Texts) -> Axis {
        let a = model.yAxis
        return Axis(cfg.yAxis, a.title, false, [], a.min, a.max, texts)
    }

    /// Every text the layout measures, asked for at once.
    private static func wantTexts(_ model: XyChartModel, _ cfg: Cfg, _ title: String, _ texts: Texts) {
        texts.want(title, cfg.titleFontSize)
        for (axis, ac) in [(xAxisOf(model, cfg, texts), cfg.xAxis), (yAxisOf(model, cfg, texts), cfg.yAxis)] {
            for label in axis.tickLabels() { texts.want(label, ac.labelFontSize) }
            texts.want(axis.title, ac.titleFontSize)
        }
        for p in model.plots {
            if !p.title.isEmpty { texts.want(p.title, cfg.legendFontSize) }
            guard let labels = p.pointLabels else { continue }
            for l in labels where !l.isEmpty { texts.want(l, pointLabelSize) }
        }
    }

    /// The orchestrator: each component's room and place (calculateVerticalSpace or calculateHorizontalSpace).
    private static func layout(_ model: XyChartModel, _ cfg: Cfg, _ title: String, _ texts: Texts) -> Layout {
        let xAxis = xAxisOf(model, cfg, texts)
        let yAxis = yAxisOf(model, cfg, texts)
        var availableWidth = cfg.width
        var availableHeight = cfg.height
        var chartWidth = ((availableWidth * cfg.plotReservedSpacePercent) / 100.0).rounded(.down)
        var chartHeight = ((availableHeight * cfg.plotReservedSpacePercent) / 100.0).rounded(.down)
        availableWidth -= chartWidth
        availableHeight -= chartHeight

        // ChartTitle.calculateSpace.
        let titleDim = texts.max([title], cfg.titleFontSize)
        let titleHeightRequired = titleDim.1 + 2.0 * cfg.titlePadding
        let titleShown = titleHeightRequired <= availableHeight && cfg.showTitle && !title.isEmpty
        let titleH = titleShown ? titleHeightRequired : 0.0
        let titleWidth = titleShown ? titleDim.0 : 0.0

        // ChartLegend.calculateSpace, run after the axes with what they leave.
        let legendFont = cfg.legendFontSize
        let markerSize = legendFont * 0.75
        let markerSpacing = legendFont * 0.35
        let itemSpacing = legendFont * 0.5
        func legend(_ width: Double, _ height: Double) -> ([Int], Double, Double) {
            var visible: [Int] = []
            if cfg.showLegend { for (k, p) in model.plots.enumerated() where !p.title.isEmpty { visible.append(k) } }
            if visible.isEmpty { return ([], 0.0, 0.0) }
            let names = visible.map { model.plots[$0].title }
            let textDim = texts.max(names, legendFont)
            let widthRequired = cfg.legendPadding * 2.0 + markerSize + markerSpacing + textDim.0
            let heightRequired = cfg.legendPadding * 2.0 + Double(visible.count) * legendFont + Double(visible.count - 1) * itemSpacing
            if widthRequired <= width && heightRequired <= height { return (visible, widthRequired, heightRequired) }
            return ([], 0.0, 0.0)
        }

        let plotX: Double
        let plotY: Double
        let legendSpace: ([Int], Double, Double)
        if !cfg.horizontal {
            plotY = titleH
            availableHeight -= titleH
            xAxis.placeAt(bottom)
            var space = xAxis.calculateSpace(availableWidth, availableHeight)
            availableHeight -= space.1
            yAxis.placeAt(left)
            space = yAxis.calculateSpace(availableWidth, availableHeight)
            plotX = space.0
            availableWidth -= space.0
            legendSpace = legend(availableWidth, chartHeight)
            availableWidth -= legendSpace.1
            if availableWidth > 0.0 { chartWidth += availableWidth }
            if availableHeight > 0.0 { chartHeight += availableHeight }
            xAxis.setRange(plotX, plotX + chartWidth)
            xAxis.x = plotX
            xAxis.y = plotY + chartHeight
            yAxis.setRange(plotY, plotY + chartHeight)
            yAxis.x = 0.0
            yAxis.y = plotY
        } else {
            let titleYEnd = titleH
            availableHeight -= titleH
            xAxis.placeAt(left)
            var space = xAxis.calculateSpace(availableWidth, availableHeight)
            availableWidth -= space.0
            plotX = space.0
            yAxis.placeAt(top)
            space = yAxis.calculateSpace(availableWidth, availableHeight)
            availableHeight -= space.1
            plotY = titleYEnd + space.1
            legendSpace = legend(availableWidth, chartHeight)
            availableWidth -= legendSpace.1
            if availableWidth > 0.0 { chartWidth += availableWidth }
            if availableHeight > 0.0 { chartHeight += availableHeight }
            yAxis.setRange(plotX, plotX + chartWidth)
            yAxis.x = plotX
            yAxis.y = titleYEnd
            xAxis.setRange(plotY, plotY + chartHeight)
            xAxis.x = 0.0
            xAxis.y = plotY
        }
        var anyBar = false
        for p in model.plots where p.kind == .bar { anyBar = true }
        if anyBar { xAxis.recalculateOuterPaddingToDrawBar() }

        // ChartTitle.alignTo: centred over the plot, kept inside the chart.
        let halfWidth = (titleWidth < cfg.width ? titleWidth : cfg.width) / 2.0
        var center = (plotX + plotX + chartWidth) / 2.0
        if center < halfWidth { center = halfWidth }
        if center > cfg.width - halfWidth { center = cfg.width - halfWidth }
        let legendY = plotY + ((chartHeight - legendSpace.2) / 2.0 > 0.0 ? (chartHeight - legendSpace.2) / 2.0 : 0.0)
        return Layout(
            cfg: cfg, xAxis: xAxis, yAxis: yAxis, titleShown: titleShown, titleX: center - halfWidth, titleW: halfWidth * 2.0, titleH: titleH,
            plotX: plotX, plotY: plotY, plotH: chartHeight, legend: legendSpace.0, legendX: plotX + chartWidth, legendY: legendY
        )
    }

    /// The draw ops, in Mermaid's order (title, plots, legend, x-axis, y-axis), and the element table into
    /// `elements`; nil once `control` says stop (each bar's and line's spoken label is charged as built).
    private static func draw(
        _ model: XyChartModel, _ variables: [ThemeVariable], _ l: Layout, _ title: String, _ texts: Texts, _ elements: inout [SceneElement],
        _ control: Control
    ) throws -> [DrawOp]? {
        let cfg = l.cfg
        var ops: [DrawOp] = []
        if variables.contains(where: { $0.name == background }) {
            ops.append(.path(DrawOp.Path(rectangle(0.0, 0.0, cfg.width, cfg.height), .token(background), nil)))
        }
        var items: [TextItem] = []
        if l.titleShown {
            items.append(TextItem(text: title, size: cfg.titleFontSize, x: l.titleX + l.titleW / 2.0, y: l.titleH / 2.0, h: hCenter, v: vMiddle,
                                  color: .token(titleToken), rotation: 0.0))
        }
        try flush(&items, texts, &ops)

        let palette = plotPalette(variables)
        var plotElements: [SceneElement] = []
        let headerRange = SourceRange(start: 0, end: 0, startLine: 1, startColumn: 1, endLine: 1, endColumn: 1)
        var order = 2
        // Data labels read the first plot's values for every bar series, as Mermaid's renderer does.
        let labelData = model.plots.isEmpty ? [] : model.plots[0].data
        for (k, plot) in model.plots.enumerated() {
            let color = ColorRef.literal(palette[k == 0 ? 0 : k % palette.count])
            if plot.kind == .bar {
                let barWidth = (l.xAxis.outerPadding * 2.0 < l.xAxis.tickDistance() ? l.xAxis.outerPadding * 2.0 : l.xAxis.tickDistance())
                    * (1.0 - barPaddingPercent)
                let half = barWidth / 2.0
                var labelled: [Box] = []
                var labels: [String] = []
                for (i, d) in plot.data.enumerated() {
                    let px = finite(l.xAxis.scaleDatum(i, d.x))
                    let py = finite(d.value.flatMap { l.yAxis.scaleNumber($0) })
                    var box: Box?
                    if let px, let py {
                        box = cfg.horizontal ? Box(l.plotX, px - half, py - l.plotX, barWidth) : Box(px - half, py, barWidth, l.plotY + l.plotH - py)
                    }
                    let id = plot.elementId + ":" + String(i)
                    var drawn = false
                    if let box, box.width > 0.0, box.height > 0.0 { drawn = true }
                    if drawn, let box {
                        ops.append(.group(DrawOp.Group(id, [.rect(DrawOp.Rect(box.x, box.y, box.width, box.height, 0.0, color, nil))])))
                        if cfg.showDataLabel && i < labelData.count, let v = labelData[i].value {
                            labelled.append(box)
                            labels.append(JsNumber.string(v))
                        }
                    }
                    // A bar that is not drawn keeps its element, with no extent, where the axis starts.
                    let bounds: Box
                    if drawn, let box {
                        bounds = box
                    } else if cfg.horizontal {
                        bounds = Box(l.plotX, px ?? l.plotY, 0.0, 0.0)
                    } else {
                        bounds = Box(px ?? l.plotX, l.plotY + l.plotH, 0.0, 0.0)
                    }
                    let value = d.value.map { JsNumber.string($0) } ?? "no value"
                    // Cut as a label is: the plot's title and a category are on every bar's.
                    let spoken = CutText()
                    if !plot.title.isEmpty { spoken.add(plot.title).add(", ") }
                    spoken.add(d.x).add(": ").add(value)
                    if !spoken.charge(control) { return nil }
                    plotElements.append(
                        SceneElement(id, .node, bounds, .roundedRect(HitShape.RoundedRect(bounds, 0.0)), nil, spoken.text(), order, nil, plot.range)
                    )
                    order += 1
                }
                if !labelled.isEmpty { try drawDataLabels(labelled, labels, cfg, texts, &ops) }
            } else {
                var pts: [Point] = []
                for (i, d) in plot.data.enumerated() {
                    guard let px = finite(l.xAxis.scaleDatum(i, d.x)) else { break }
                    guard let py = finite(d.value.flatMap({ l.yAxis.scaleNumber($0) })) else { break }
                    pts.append(cfg.horizontal ? Point(py, px) : Point(px, py))
                }
                var group: [DrawOp] = []
                if !pts.isEmpty {
                    var cmds: [PathCommand] = []
                    for (j, p) in pts.enumerated() { cmds.append(j == 0 ? .moveTo(x: p.x, y: p.y) : .lineTo(x: p.x, y: p.y)) }
                    group.append(.path(DrawOp.Path(cmds, nil, Stroke(color, lineWidth, []))))
                }
                if let labels = plot.pointLabels {
                    for (i, p) in pts.enumerated() {
                        let label = i < labels.count ? labels[i] : ""
                        if label.isEmpty { continue }
                        if cfg.horizontal {
                            items.append(TextItem(text: label, size: pointLabelSize, x: p.x + pointLabelOffset, y: p.y, h: hLeft, v: vMiddle, color: color,
                                                  rotation: 0.0))
                        } else {
                            items.append(TextItem(text: label, size: pointLabelSize, x: p.x, y: p.y - pointLabelOffset, h: hCenter, v: vMiddle, color: color,
                                                  rotation: 0.0))
                        }
                    }
                    try flush(&items, texts, &group)
                }
                ops.append(.group(DrawOp.Group(plot.elementId, group)))
                let bounds = Boxes.boundsOf(pts)
                let hit: HitShape = pts.count >= 2 ? .polyline(HitShape.Polyline(pts, lineWidth / 2.0)) : .roundedRect(HitShape.RoundedRect(bounds, 0.0))
                // Cut as a label is: every line's names every category.
                let spoken = CutText().add(plot.title.isEmpty ? "Line" : plot.title).add(": ")
                for (j, d) in plot.data.enumerated() {
                    if spoken.isFull { break }
                    if j > 0 { spoken.add(", ") }
                    spoken.add(d.x).add(" ").add(d.value.map { JsNumber.string($0) } ?? "no value")
                }
                if !spoken.charge(control) { return nil }
                plotElements.append(SceneElement(plot.elementId, .edge, bounds, hit, nil, spoken.text(), order, nil, plot.range))
                order += 1
            }
        }

        // ChartLegend.getDrawableElements: the bar markers, the line markers, then the names.
        if !l.legend.isEmpty {
            let font = cfg.legendFontSize
            let markerSize = font * 0.75
            let rowHeight = font + font * 0.5
            let startX = l.legendX + cfg.legendPadding
            let startY = l.legendY + cfg.legendPadding
            var markers: [DrawOp] = []
            var lines: [DrawOp] = []
            for (index, k) in l.legend.enumerated() {
                let plot = model.plots[k]
                let color = ColorRef.literal(palette[k == 0 ? 0 : k % palette.count])
                if plot.kind == .bar {
                    markers.append(.path(DrawOp.Path(rectangle(startX, startY + Double(index) * rowHeight, markerSize, markerSize), color, nil)))
                } else {
                    let markerY = startY + Double(index) * rowHeight + markerSize / 2.0
                    lines.append(
                        .path(DrawOp.Path([.moveTo(x: startX, y: markerY), .lineTo(x: startX + markerSize, y: markerY)], nil, Stroke(color, lineWidth, [])))
                    )
                }
            }
            ops.append(contentsOf: markers)
            ops.append(contentsOf: lines)
            for (index, k) in l.legend.enumerated() {
                items.append(
                    TextItem(
                        text: model.plots[k].title, size: font, x: startX + markerSize + font * 0.35, y: startY + Double(index) * rowHeight + markerSize / 2.0,
                        h: hLeft, v: vMiddle, color: .token(legendText), rotation: 0.0
                    )
                )
            }
            try flush(&items, texts, &ops)
        }

        var axisElements: [SceneElement] = []
        for (n, axis) in [l.xAxis, l.yAxis].enumerated() {
            let isX = n == 0
            var group: [DrawOp] = []
            axisOps(axis, isX, &items, &group)
            try flush(&items, texts, &group)
            let id = isX ? "axis:x" : "axis:y"
            ops.append(.group(DrawOp.Group(id, group)))
            let bounds = Box(axis.x, axis.y, axis.w, axis.h)
            axisElements.append(
                SceneElement(id, .node, bounds, .roundedRect(HitShape.RoundedRect(bounds, 0.0)), nil, axisSpoken(axis, isX), n, nil, headerRange)
            )
        }
        elements.append(contentsOf: axisElements)
        elements.append(contentsOf: plotElements)
        return ops
    }

    /// `v` when it is a finite number, else nil: what a browser cannot draw is not drawn.
    private static func finite(_ v: Double?) -> Double? {
        guard let v, !v.isNaN, !v.isInfinite else { return nil }
        return v
    }

    /// A filled rectangle as a path, so that it may stand outside an element's group (legend markers, the background).
    private static func rectangle(_ x: Double, _ y: Double, _ w: Double, _ h: Double) -> [PathCommand] {
        [.moveTo(x: x, y: y), .lineTo(x: x + w, y: y), .lineTo(x: x + w, y: y + h), .lineTo(x: x, y: y + h), .close]
    }

    /// "x-axis: Month, jan to may", "y-axis: Revenue, 4000 to 11000".
    private static func axisSpoken(_ axis: Axis, _ isX: Bool) -> String {
        let name = isX ? "x-axis" : "y-axis"
        let labels = axis.tickLabels()
        var span = ""
        if labels.count == 1 {
            span = labels[0]
        } else if let a = labels.first, let b = labels.last {
            // A linear axis at the left lists its ticks from the top: read it from the bottom.
            span = !axis.band && axis.position == left ? b + " to " + a : a + " to " + b
        }
        var parts: [String] = []
        if !axis.title.isEmpty { parts.append(axis.title) }
        if !span.isEmpty { parts.append(span) }
        return parts.isEmpty ? name : name + ": " + parts.joined(separator: ", ")
    }

    /// One axis's line, labels, ticks and title, as baseAxis.ts draws them at its position.
    private static func axisOps(_ a: Axis, _ isX: Bool, _ items: inout [TextItem], _ group: inout [DrawOp]) {
        let c = a.cfg
        let lineColor = ColorRef.token(axisToken(isX, "Line"))
        let labelColor = ColorRef.token(axisToken(isX, "Label"))
        let tickColor = ColorRef.token(axisToken(isX, "Tick"))
        let titleColor = ColorRef.token(axisToken(isX, "Title"))
        let labels = a.tickLabels()
        let lineStroke = Stroke(lineColor, c.axisLineWidth, [])
        let tickStroke = Stroke(tickColor, c.tickWidth, [])
        switch a.position {
        case left:
            if a.showAxisLine {
                let x = a.x + a.w - c.axisLineWidth / 2.0
                group.append(segment(x, a.y, x, a.y + a.h, lineStroke))
            }
            if a.showLabel {
                let x = a.x + a.w - c.labelPadding - (a.showTick ? c.tickLength : 0.0) - (a.showAxisLine ? c.axisLineWidth : 0.0)
                for k in labels.indices {
                    items.append(TextItem(text: labels[k], size: c.labelFontSize, x: x, y: a.tickPosition(k), h: hRight, v: vMiddle, color: labelColor,
                                          rotation: 0.0))
                }
            }
            if a.showTick {
                let x = a.x + a.w - (a.showAxisLine ? c.axisLineWidth : 0.0)
                for k in labels.indices {
                    let y = a.tickPosition(k)
                    group.append(segment(x, y, x - c.tickLength, y, tickStroke))
                }
            }
            if a.showTitle {
                items.append(TextItem(text: a.title, size: c.titleFontSize, x: a.x + c.titlePadding, y: a.y + a.h / 2.0, h: hCenter, v: vTop,
                                      color: titleColor, rotation: -90.0))
            }
        case bottom:
            if a.showAxisLine {
                let y = a.y + c.axisLineWidth / 2.0
                group.append(segment(a.x, y, a.x + a.w, y, lineStroke))
            }
            if a.showLabel {
                let y = a.y + c.labelPadding + (a.showTick ? c.tickLength : 0.0) + (a.showAxisLine ? c.axisLineWidth : 0.0) + abs(a.offsetByRotation(false))
                let dx = a.offsetByRotation(true)
                for k in labels.indices {
                    items.append(TextItem(text: labels[k], size: c.labelFontSize, x: a.tickPosition(k) + dx, y: y, h: hCenter, v: vTop, color: labelColor,
                                          rotation: a.rotation))
                }
            }
            if a.showTick {
                let y = a.y + (a.showAxisLine ? c.axisLineWidth : 0.0)
                for k in labels.indices {
                    let x = a.tickPosition(k)
                    group.append(segment(x, y, x, y + c.tickLength, tickStroke))
                }
            }
            if a.showTitle {
                items.append(
                    TextItem(text: a.title, size: c.titleFontSize, x: a.r0 + (a.r1 - a.r0) / 2.0, y: a.y + a.h - c.titlePadding - a.titleTextHeight,
                             h: hCenter, v: vTop, color: titleColor, rotation: 0.0)
                )
            }
        default:
            if a.showAxisLine {
                let y = a.y + a.h - c.axisLineWidth / 2.0
                group.append(segment(a.x, y, a.x + a.w, y, lineStroke))
            }
            if a.showLabel {
                let y = a.y + (a.showTitle ? a.titleTextHeight + c.titlePadding * 2.0 : 0.0) + c.labelPadding
                for k in labels.indices {
                    items.append(TextItem(text: labels[k], size: c.labelFontSize, x: a.tickPosition(k), y: y, h: hCenter, v: vTop, color: labelColor,
                                          rotation: 0.0))
                }
            }
            if a.showTick {
                let y = a.y
                let line = a.showAxisLine ? c.axisLineWidth : 0.0
                for k in labels.indices {
                    let x = a.tickPosition(k)
                    group.append(segment(x, y + a.h - line, x, y + a.h - c.tickLength - line, tickStroke))
                }
            }
            if a.showTitle {
                items.append(TextItem(text: a.title, size: c.titleFontSize, x: a.x + a.w / 2.0, y: a.y + c.titlePadding, h: hCenter, v: vTop,
                                      color: titleColor, rotation: 0.0))
            }
        }
    }

    private static func segment(_ x1: Double, _ y1: Double, _ x2: Double, _ y2: Double, _ stroke: Stroke) -> DrawOp {
        .path(DrawOp.Path([.moveTo(x: x1, y: y1), .lineTo(x: x2, y: y2)], nil, stroke))
    }

    /// The text ops of `items` into `out`, placed as the renderer anchors them (`text-anchor`, `dominant-baseline`, `rotate`).
    private static func flush(_ items: inout [TextItem], _ texts: Texts, _ out: inout [DrawOp]) throws {
        if items.isEmpty { return }
        for it in items { texts.want(it.text, it.size) }
        try texts.measure()
        for it in items {
            let m = texts.get(it.text, it.size)
            let lx = it.h == hLeft ? it.x : it.h == hCenter ? it.x - m.width / 2.0 : it.x - m.width
            let ty = it.v == vTop ? it.y : it.v == vBaseline ? it.y - firstBaseline(m) : it.y - m.height / 2.0
            let op = SceneText.placed(texts.request(it.text, it.size), m, left: lx, top: ty, width: m.width, align: .center, color: it.color)
            if it.rotation == 0.0 {
                out.append(.text(op))
            } else {
                out.append(
                    .text(DrawOp.Text(op.text, op.size, op.weight, op.color, op.box, op.lines, op.spans, op.direction,
                                      rotation: TextRotation(it.rotation, it.x, it.y)))
                )
            }
        }
        items.removeAll()
    }

    /// Where `m`'s first line's baseline is below its top; its height when it has no lines.
    private static func firstBaseline(_ m: TextMeasurement) -> Double { m.lines.first?.baseline ?? m.height }

    /// The renderer's bar values (`showDataLabel`) for one bar series: each drawn bar's value (the first
    /// series', as Mermaid reads it for every bar series) at one size for the series, the largest whole
    /// step down from the bar's width over 0.7 em a character (vertical) or 70% of its height
    /// (horizontal) at which the value fits, 10 inside the bar's end or 10 past it.
    private static func drawDataLabels(_ bars: [Box], _ labels: [String], _ cfg: Cfg, _ texts: Texts, _ ops: inout [DrawOp]) throws {
        var size = Double.infinity
        for (i, b) in bars.enumerated() {
            let len = Double(i < labels.count ? labels[i].utf16.count : 0)
            let f: Double
            if cfg.horizontal {
                f = stepDown(b.height * 0.7) { s in s * len * 0.7 <= b.width - 10.0 }
            } else {
                f = stepDown(b.width / (len * 0.7)) { s in
                    let textWidth = s * len * 0.7
                    let centerX = b.x + b.width / 2.0
                    return centerX - textWidth / 2.0 >= b.x && centerX + textWidth / 2.0 <= b.x + b.width && b.y + 10.0 + s <= b.y + b.height
                }
            }
            if f < size || f.isNaN { size = f }
        }
        let uniform = size.rounded(.down)
        if !(uniform > 0.0) || uniform.isInfinite { return }
        var items: [TextItem] = []
        let color = ColorRef.token(dataLabel)
        for (i, b) in bars.enumerated() {
            let label = i < labels.count ? labels[i] : ""
            if cfg.horizontal {
                if cfg.showDataLabelOutsideBar {
                    items.append(TextItem(text: label, size: uniform, x: b.x + b.width + 10.0, y: b.y + b.height / 2.0, h: hLeft, v: vMiddle, color: color,
                                          rotation: 0.0))
                } else {
                    items.append(TextItem(text: label, size: uniform, x: b.x + b.width - 10.0, y: b.y + b.height / 2.0, h: hRight, v: vMiddle, color: color,
                                          rotation: 0.0))
                }
            } else if cfg.showDataLabelOutsideBar {
                // `dominant-baseline: auto`: the text stands on y, its descenders below.
                items.append(TextItem(text: label, size: uniform, x: b.x + b.width / 2.0, y: b.y - 10.0, h: hCenter, v: vBaseline, color: color, rotation: 0.0))
            } else {
                items.append(TextItem(text: label, size: uniform, x: b.x + b.width / 2.0, y: b.y + 10.0, h: hCenter, v: vTop, color: color, rotation: 0.0))
            }
        }
        try flush(&items, texts, &ops)
    }

    /// Mermaid's `while (!fits(f) && f > 0) f -= 1`. The steps that keep f at 1 or more are exact (a
    /// double from 1 to 2^53 less a whole number is exact), so they are found by halving rather than
    /// one at a time; the last ones are taken one at a time, as Mermaid takes them. From 9e15 up
    /// (a chart millions of millions wide, or an infinite size) Mermaid's loop never ends, since
    /// f - 1 is f or nearly so; merfolk draws no values there (NaN, which `drawDataLabels` skips).
    private static func stepDown(_ start: Double, _ fits: (Double) -> Bool) -> Double {
        if !(start > 0.0) || fits(start) { return start }
        if !(start < 9.0e15) { return Double.nan }
        var f = start
        if start >= 2.0 && start < 9.0e15 {
            // start - i for i in 1...k is at least 1; find the first that fits, if any does.
            let k = (start - 1.0).rounded(.down)
            if fits(start - k) {
                var lo = 0.0
                var hi = k
                while hi - lo > 1.0 {
                    let mid = ((lo + hi) / 2.0).rounded(.down)
                    if fits(start - mid) { hi = mid } else { lo = mid }
                }
                return start - hi
            }
            f = start - k
        }
        while !fits(f) && f > 0.0 { f -= 1.0 }
        return f
    }

    /// The plot colours: the source's `xyChart.plotColorPalette`, split at commas and trimmed, or the default.
    private static func plotPalette(_ variables: [ThemeVariable]) -> [Rgba] {
        var text = defaultPalette
        for v in variables where v.name == "xyChart.plotColorPalette" { text = v.value }
        var out: [Rgba] = []
        let u = Array(text.utf16)
        var from = 0
        for k in 0...u.count where k == u.count || u[k] == ch(",") {
            let c = ThemeColor.parseOverride(MermaidLexing.jsTrim(utf16String(u[from..<k])))
            out.append(c?.toRgba() ?? Rgba(0, 0, 0, 0xff))
            from = k + 1
        }
        return out
    }

    /// `EstimatedSize.of` for `model`: the chart's settings (700 × 500); fitted to a narrow width, the
    /// width class's floor by the same height, or for a horizontal chart the width its values along the
    /// top need (`widened`).
    static func estimate(_ model: XyChartModel, _ viewport: Viewport, _ policy: LayoutPolicy) -> EstimatedSize {
        if model.isEmpty { return EstimatedSize.zero }
        let authored = model.settings.width ?? 700.0
        let w = width(viewport, policy, 14.0, authored)
        let height = model.settings.height ?? 500.0
        if w == authored || model.drawnOrientation != .horizontal { return EstimatedSize(width: w, height: height) }
        let wide = widened(model)
        return EstimatedSize(width: wide <= w ? w : wide < authored ? wide : authored, height: height)
    }

    /// A guess at a text's width without measuring: 0.6 em a character.
    private static func guessWidth(_ text: String, _ size: Double) -> Double { Double(text.utf16.count) * size * 0.6 }

    /// The estimate's guess at the width `build` widens a fitted horizontal chart to: the values along the
    /// top `labelGap` apart (each `guessWidth`), beside the left axis's labels, ticks, line and title and
    /// the legend, at Mermaid's default sizes where the source sets none.
    private static func widened(_ model: XyChartModel) -> Double {
        let s = model.settings
        let ys = s.yAxis
        if ys.showLabel == false { return 0.0 }
        let ySize = ys.labelFontSize ?? 14.0
        let ticks = XyChartScale.ticks(model.yAxis.min, model.yAxis.max, 10.0)
        if ticks.count < 2 { return 0.0 }
        // The widest label (the axis's outer padding takes half of it at each end) and the widest
        // neighbouring pair, which sets the step.
        var widest = 0.0
        var pair = 0.0
        var before = 0.0
        for (k, t) in ticks.enumerated() {
            let w = guessWidth(JsNumber.string(t), ySize)
            if w > widest { widest = w }
            if k > 0 && (before + w) / 2.0 > pair { pair = (before + w) / 2.0 }
            before = w
        }
        let span = abs(model.yAxis.max - model.yAxis.min)
        let step = abs(ticks[1] - ticks[0])
        if !(step > 0.0) || !(span > 0.0) || span.isInfinite { return 0.0 }
        let plot = (pair + labelGap) * span / step + widest

        let xs = s.xAxis
        var left = 0.0
        if xs.showAxisLine != false { left += xs.axisLineWidth ?? 2.0 }
        if xs.showLabel != false {
            let xSize = xs.labelFontSize ?? 14.0
            var labels = 0.0
            if model.xAxis.kind == .band {
                for c in model.xAxis.categories where guessWidth(c, xSize) > labels { labels = guessWidth(c, xSize) }
            } else {
                for t in XyChartScale.ticks(model.xAxis.min, model.xAxis.max, 10.0) {
                    let w = guessWidth(JsNumber.string(t), xSize)
                    if w > labels { labels = w }
                }
            }
            left += labels + (xs.labelPadding ?? 5.0) * 2.0
        }
        if xs.showTick != false { left += xs.tickLength ?? 5.0 }
        if xs.showTitle != false && !model.xAxis.title.isEmpty { left += (xs.titleFontSize ?? 16.0) * 1.25 + (xs.titlePadding ?? 5.0) * 2.0 }

        var legend = 0.0
        if s.showLegend != false {
            let size = s.legendFontSize ?? 14.0
            var names = -1.0
            for p in model.plots where !p.title.isEmpty && guessWidth(p.title, size) > names { names = guessWidth(p.title, size) }
            if names >= 0.0 { legend = (s.legendPadding ?? 10.0) * 2.0 + size * 0.75 + size * 0.35 + names }
        }
        return (plot + left + legend).rounded(.up)
    }
}
