// The pie chart scene: Mermaid 12.2.0's pieRenderer.ts (its fixed 450 × 450 chart, radius 185, the
// legend beside, above, below or over the pie, slices from d3's pie and arc generators, the
// percentages at the label arc's centroid, the title 200 above the centre) and pieStyles.ts (slice
// outlines and opacity, the outer circle, the text colours and sizes), drawn with merfolk's ops in the
// redux themes' colours. Internal. Port changes line by line to PieScene.kt. Arithmetic, floor,
// ceil and the sine and cosine below only (tools/check-float-ops.sh).
//
// pieRenderer.ts and pieStyles.ts are (c) 2014 - 2022 Knut Sveidqvist, MIT licence; see
// THIRD_PARTY_NOTICES.md.
//
// Mermaid draws with JavaScript's sine and cosine, which differ between platforms in the last
// bit; merfolk's two cores must agree to the bit. So angles are kept in turns (a slice's share of the
// whole), and `PieTrig` computes the sine and cosine of a turn with + - * / only: the turn is reduced
// to an eighth of a circle exactly (a power-of-two multiply and a floor), and two Taylor polynomials
// with fixed coefficients (1/3!, 1/5!, … 1/17! and 1/2!, … 1/16!, each the quotient of two exact
// integers) are evaluated in Horner form, the same operations in the same order in both languages.
// On an eighth of a circle the first term left out is below 2^-60, so the results are the correctly
// rounded ones to within an ulp or two. SVG draws an arc exactly; merfolk's paths have cubic Béziers,
// so each slice's arc is cut into pieces of at most an eighth of a turn, each the standard cubic whose
// control arms are 4/3 of the tangent of a quarter of the piece's angle, times the radius: at most
// 4.1e-6 of the radius off the circle (under a thousandth of a point at Mermaid's radius).

/// Sine and cosine of a fraction of a turn, in arithmetic only (see the file comment).
enum PieTrig {
    private static let halfPi = 1.5707963267948966

    private static let s1 = -1.0 / 6.0
    private static let s2 = 1.0 / 120.0
    private static let s3 = -1.0 / 5040.0
    private static let s4 = 1.0 / 362880.0
    private static let s5 = -1.0 / 39916800.0
    private static let s6 = 1.0 / 6227020800.0
    private static let s7 = -1.0 / 1307674368000.0
    private static let s8 = 1.0 / 355687428096000.0

    private static let c1 = -1.0 / 2.0
    private static let c2 = 1.0 / 24.0
    private static let c3 = -1.0 / 720.0
    private static let c4 = 1.0 / 40320.0
    private static let c5 = -1.0 / 3628800.0
    private static let c6 = 1.0 / 479001600.0
    private static let c7 = -1.0 / 87178291200.0
    private static let c8 = 1.0 / 20922789888000.0

    /// sin x for |x| ≤ π/4.
    private static func kernelSin(_ x: Double) -> Double {
        let x2 = x * x
        return x + x * x2 * (s1 + x2 * (s2 + x2 * (s3 + x2 * (s4 + x2 * (s5 + x2 * (s6 + x2 * (s7 + x2 * s8)))))))
    }

    /// cos x for |x| ≤ π/4.
    private static func kernelCos(_ x: Double) -> Double {
        let x2 = x * x
        return 1.0 + x2 * (c1 + x2 * (c2 + x2 * (c3 + x2 * (c4 + x2 * (c5 + x2 * (c6 + x2 * (c7 + x2 * c8)))))))
    }

    /// The sine of `t` turns (2π `t` radians), for a finite `t`.
    static func sinTurn(_ t: Double) -> Double { sincos(t, true) }

    /// The cosine of `t` turns, for a finite `t`.
    static func cosTurn(_ t: Double) -> Double { sincos(t, false) }

    /// The sine (`.0`) and cosine (`.1`) of `num`/`den` turns, for `num` at least 0 and `den` above 0, as
    /// a radar chart's axes need them: the quarter turn counted exactly in whole numbers
    /// (`4 num / den`), how far into it as one correctly rounded division (`(4 num mod den) / den`), so a
    /// multiple of a quarter turn is exactly 0 or ±1 and equal fractions give equal results.
    static func sinCosFraction(_ num: Int, _ den: Int) -> (Double, Double) {
        if den <= 0 || num < 0 { return (0.0, 1.0) }
        let q4 = 4 * num
        let quadrant = (q4 / den) % 4
        let f = Double(q4 % den) / Double(den)
        return (fromQuarter(quadrant, f, true), fromQuarter(quadrant, f, false))
    }

    private static func sincos(_ t: Double, _ sine: Bool) -> Double {
        // The quarter turn t falls in, and how far into it (both exact: 4t is a power-of-two multiply).
        let u = t * 4.0
        let q = u.rounded(.down)
        let f = u - q
        let r = q - (q / 4.0).rounded(.down) * 4.0
        // parity: finite and below 8, checked.
        var quadrant = r.isFinite && abs(r) < 8.0 ? Int(r) : 0
        if quadrant < 0 { quadrant += 4 }
        return fromQuarter(quadrant, f, sine)
    }

    /// The sine or cosine of `quadrant` quarter turns and `f` of the next.
    private static func fromQuarter(_ quadrant: Int, _ f: Double, _ sine: Bool) -> Double {
        let s: Double
        let c: Double
        if f <= 0.5 {
            let x = f * halfPi
            s = kernelSin(x)
            c = kernelCos(x)
        } else {
            // The sine of a quarter turn less x is the cosine of x: the rest of the quarter is under an eighth.
            let x = (1.0 - f) * halfPi
            s = kernelCos(x)
            c = kernelSin(x)
        }
        switch quadrant {
        case 0: return sine ? s : c
        case 1: return sine ? c : -s
        case 2: return sine ? -s : -c
        default: return sine ? -c : s
        }
    }

    /// The tangent of `t` turns, for |`t`| ≤ 1/32 (a quarter of a piece of arc).
    static func tanTurn(_ t: Double) -> Double { sinTurn(t) / cosTurn(t) }
}

enum PieScene {
    // Theme tokens: Mermaid's own names, so host and source overrides of them apply.
    static let titleText = "pieTitleTextColor"
    static let sectionText = "pieSectionTextColor"
    static let legendText = "pieLegendTextColor"
    static let stroke = "pieStrokeColor"
    static let outerStroke = "pieOuterStrokeColor"

    /// Slice colour `slot` (0 to 11): `pie1` to `pie12`.
    static func sliceColor(_ slot: Int) -> String { "pie" + String(slot + 1) }

    /// merfolk's: black with the alpha of `pieOpacity`, which the slice tokens below are drawn with.
    static let opacity = "pieOpacity"

    /// A slice's fill: `pie<k>` at `pieOpacity` (Mermaid's `.pieCircle` opacity).
    static func sliceFill(_ slot: Int) -> String { "pieSliceFill[\(slot)]" }

    /// A slice's outline: `pieStrokeColor` at `pieOpacity`.
    static let sliceStroke = "pieSliceStroke"

    private static let tokens = [titleText, sectionText, legendText, stroke, outerStroke]

    // pieRenderer.ts's constants.
    private static let margin = 40.0
    private static let legendRectSize = 18.0
    private static let legendSpacing = 4.0
    private static let height = 450.0
    private static let pieWidth = 450.0
    private static let radius = 185.0 // min(pieWidth, height) / 2 - margin
    private static let legendRow = legendRectSize + legendSpacing
    private static let titleBaseline = -(height - 50.0) / 2.0

    // The redux themes' sizes (themeVariables).
    private static let titleSize = 25.0
    private static let sectionSize = 17.0
    private static let legendSize = 17.0
    private static let strokeWidth = 2.0
    private static let outerStrokeWidth = 2.0
    private static let opacityDefault = 0.7

    /// d3's epsilon, and its full turn.
    private static let epsilon = 1e-12
    private static let tau = 6.283185307179586

    /// The `highlightSlice` value that highlights the hovered slice instead of a named one.
    private static let highlightHover = "hover"

    /// The scale of a highlighted slice (Mermaid's `.pieCircle.highlighted { scale: 1.05 }`).
    private static let highlightScale = 1.05

    /// The text sizes, widths and opacity a source's `themeVariables` set.
    private struct Style {
        let titleSize: Double
        let sectionSize: Double
        let legendSize: Double
        let strokeWidth: Double
        let outerStrokeWidth: Double
        let outerRadiusAdd: Double
        let opacity: Double
    }

    private static func style(_ model: PieModel) -> Style {
        var title = titleSize
        var section = sectionSize
        var legend = legendSize
        var stroke = strokeWidth
        var outer = outerStrokeWidth
        var outerAdd = outerStrokeWidth
        var opacity = opacityDefault
        for v in model.themeVariables {
            switch v.name {
            case "pieTitleTextSize": if let it = cssLength(v.value), it > 0.0 { title = it }
            case "pieSectionTextSize": if let it = cssLength(v.value), it > 0.0 { section = it }
            case "pieLegendTextSize": if let it = cssLength(v.value), it > 0.0 { legend = it }
            case "pieStrokeWidth": if let it = cssLength(v.value) { stroke = it }
            case "pieOuterStrokeWidth":
                if let it = cssLength(v.value) { outer = it }
                // The radius reads it with parseFontSize, whose parseInt keeps the whole number.
                // merfolk takes -200 to 200, as it takes the stroke up to 200, so the radius stays a size.
                if let it = parseInt(v.value) { outerAdd = it < -200.0 ? -200.0 : it > 200.0 ? 200.0 : it }
            case "pieOpacity": if let it = cssNumber(v.value) { opacity = it < 0.0 ? 0.0 : it > 1.0 ? 1.0 : it }
            default: break
            }
        }
        return Style(
            titleSize: title, sectionSize: section, legendSize: legend, strokeWidth: stroke, outerStrokeWidth: outer,
            outerRadiusAdd: outerAdd, opacity: opacity
        )
    }

    /// A CSS length as the redux themes write them: a number with `px` or none, up to 200; else nil.
    private static func cssLength(_ value: String) -> Double? {
        var s = Array(MermaidLexing.jsTrim(value).utf16)
        if s.count >= 2 && s[s.count - 2] == ch("p") && s[s.count - 1] == ch("x") { s.removeLast(2) }
        guard let d = cssNumber(utf16String(s)) else { return nil }
        return d < 0.0 || d > 200.0 ? nil : d
    }

    /// A plain decimal number (digits, one `.`), or nil.
    private static func cssNumber(_ value: String) -> Double? {
        let s = MermaidLexing.jsTrim(value)
        if s.isEmpty { return nil }
        var dot = false
        var digits = 0
        for c in s.utf16 {
            if c == ch(".") && !dot {
                dot = true
            } else if CharClasses.isDigit(c) {
                digits += 1
            } else {
                return nil
            }
        }
        if digits == 0 { return nil }
        return Double(s)
    }

    /// JavaScript's `parseInt(value, 10)` for the leading digits, or nil for none (NaN).
    private static func parseInt(_ value: String) -> Double? {
        let u = Array(value.utf16)
        var i = 0
        while i < u.count && CharClasses.isJsSpace(u[i]) { i += 1 }
        var negative = false
        if i < u.count && (u[i] == ch("-") || u[i] == ch("+")) {
            negative = u[i] == ch("-")
            i += 1
        }
        var d = 0.0
        var digits = 0
        while i < u.count && CharClasses.isDigit(u[i]) && digits < 300 {
            d = d * 10.0 + Double(u[i] - ch("0"))
            digits += 1
            i += 1
        }
        if digits == 0 { return nil }
        return negative ? -d : d
    }

    /// `theme`'s palette for `dark` with the pie tokens added, resolved with `source` overrides.
    static func palette(_ theme: Theme, _ dark: Bool, _ source: [ThemeOverride], _ opacity: Double) -> Palette {
        let base = dark ? theme.dark : theme.light
        let resolved = ThemeResolver.resolve(dark, [], source)
        var entries: [PaletteEntry] = []
        entries.reserveCapacity(base.entries.count + tokens.count + 2 * Tokens.clusterSlots + 3)
        for e in base.entries { entries.append(PaletteEntry(e.name, resolved.color(e.name) ?? e.color)) }
        for k in 0..<Tokens.clusterSlots { entries.append(PaletteEntry(sliceColor(k), resolved.color(sliceColor(k)) ?? Rgba(0, 0, 0, 0xff))) }
        for t in tokens { entries.append(PaletteEntry(t, resolved.color(t) ?? Rgba(0, 0, 0, 0xff))) }
        let scaled = (opacity * 255.0 + 0.5).rounded(.down)
        // parity: finite and from 0 to 255, checked.
        let alpha = scaled.isFinite && scaled >= 0.0 && scaled <= 255.0 ? Int(scaled) : 255
        let carrier = Palette([PaletteEntry(PieScene.opacity, Rgba(0, 0, 0, alpha))])
        entries.append(PaletteEntry(PieScene.opacity, Rgba(0, 0, 0, alpha)))
        entries.append(contentsOf: derived(resolved, carrier))
        return Palette(entries)
    }

    /// The tokens a pie scene derives from others, from `resolved`, at the opacity `base` carries in
    /// `opacity`: each slice's fill and the slices' outline. `ResolvedColors.scenePalette` derives them
    /// again when a view resolves host colours onto the scene's palette. None when `base` has no opacity.
    static func derived(_ resolved: ResolvedColors, _ base: Palette) -> [PaletteEntry] {
        guard let carrier = base.color(PieScene.opacity) else { return [] }
        var entries: [PaletteEntry] = []
        entries.reserveCapacity(Tokens.clusterSlots + 1)
        for k in 0..<Tokens.clusterSlots {
            let c = resolved.color(sliceColor(k)) ?? base.color(sliceColor(k)) ?? Rgba(0, 0, 0, 0xff)
            entries.append(PaletteEntry(sliceFill(k), faded(c, carrier.alpha)))
        }
        let s = resolved.color(stroke) ?? base.color(stroke) ?? Rgba(0, 0, 0, 0xff)
        entries.append(PaletteEntry(sliceStroke, faded(s, carrier.alpha)))
        return entries
    }

    private static func faded(_ c: Rgba, _ alpha: Int) -> Rgba { Rgba(c.red, c.green, c.blue, (c.alpha * alpha + 127) / 255) }

    private static func tok(_ name: String) -> ColorRef { .token(name) }

    /// CSS's white space handling for SVG text: runs of white space as one space, none at either end.
    static func displayText(_ s: String) -> String {
        var out: [UInt16] = []
        out.reserveCapacity(s.utf16.count)
        var pending = false
        for c in s.utf16 {
            if c == ch(" ") || c == ch("\t") || c == ch("\n") || c == ch("\r") || c == 0x0C {
                pending = !out.isEmpty
                continue
            }
            if pending { out.append(ch(" ")) }
            pending = false
            out.append(c)
        }
        return utf16String(out)
    }

    /// JavaScript's `x.toFixed(0)` for a percentage: half rounds up, `NaN` and infinities as String() writes them.
    static func toFixed0(_ x: Double) -> String {
        if x.isNaN { return "NaN" }
        if x.isInfinite { return x > 0.0 ? "Infinity" : "-Infinity" }
        if !(x < 1e21 && x > -1e21) { return JsNumber.string(x) }
        let negative = x < 0.0
        let a = negative ? -x : x
        var whole = a.rounded(.down)
        if a - whole >= 0.5 { whole += 1.0 }
        let digits = JsNumber.string(whole)
        return negative && whole != 0.0 ? "-" + digits : digits
    }

    /// The share of the whole that Mermaid prints for a section: `((value / sum) * 100).toFixed(0)`.
    private static func percent(_ value: Double, _ sum: Double) -> String { toFixed0(value / sum * 100.0) }

    /// One drawn slice: the section it is, and where its arc starts and ends, in turns.
    private struct Arc {
        let index: Int
        let start: Double
        let end: Double
    }

    /// The slices Mermaid draws: sections of at least 1% (of every section's sum), as d3's pie lays them out.
    private static func arcs(_ model: PieModel) -> [Arc] {
        var sum = 0.0
        for s in model.sections { sum += s.value }
        var kept: [Int] = []
        for k in model.sections.indices where model.sections[k].value / sum * 100.0 >= 1.0 { kept.append(k) }
        // d3.pie: the sum of the values it draws (only those above 0), each slice its share, in order.
        var pieSum = 0.0
        for k in kept {
            let v = model.sections[k].value
            if v > 0.0 { pieSum += v }
        }
        var out: [Arc] = []
        out.reserveCapacity(kept.count)
        var t = 0.0
        for k in kept {
            let v = model.sections[k].value
            let end = pieSum > 0.0 && v > 0.0 ? t + v / pieSum : t
            if percent(v, sum) != "0" { out.append(Arc(index: k, start: t, end: end)) }
            t = end
        }
        return out
    }

    /// Where everything goes, in Mermaid's coordinates (the chart's group at 225, 225 is the origin).
    private struct Geometry {
        let position: PieLegendPosition
        let pieX: Double
        let pieY: Double
        let legendX: [Double]
        let legendY: [Double]
        /// Mermaid's view box: left, right and height.
        let viewLeft: Double
        let viewRight: Double
        let viewHeight: Double
    }

    /// pieRenderer.ts's legend placement and view box for `position`, with legend widths `legendWidths` and a `titleWidth`.
    private static func geometry(_ position: PieLegendPosition, _ legendWidths: [Double], _ titleWidth: Double) -> Geometry {
        let count = legendWidths.count
        // The largest of no widths is -Infinity in Mermaid, which breaks its view box; merfolk takes 0.
        var longest = 0.0
        for k in 0..<count where legendWidths[k] > longest { longest = legendWidths[k] }
        var h = height
        var width = pieWidth + margin
        let totalLegendHeight = Double(count) * legendRow
        var pieX = 0.0
        var pieY = 0.0
        var xs = [Double](repeating: 0.0, count: count)
        var ys = [Double](repeating: 0.0, count: count)
        for k in 0..<count {
            let i = Double(k)
            switch position {
            case .center:
                xs[k] = -longest / 2.0 - legendRow
                ys[k] = i * legendRow - legendRow * Double(count) / 2.0
            case .top:
                xs[k] = -longest / 2.0 - legendRow
                ys[k] = i * legendRow - radius
            case .bottom:
                xs[k] = -longest / 2.0 - legendRow
                ys[k] = i * legendRow - (-radius - legendRow)
            case .left:
                xs[k] = -radius - legendRow
                ys[k] = i * legendRow - legendRow * Double(count) / 2.0
            case .right:
                xs[k] = 12.0 * legendRectSize
                ys[k] = i * legendRow - legendRow * Double(count) / 2.0
            }
        }
        switch position {
        case .top:
            h += totalLegendHeight
            pieY = totalLegendHeight + legendRow
        case .bottom: h += totalLegendHeight
        case .left:
            width += legendRow + longest
            pieX = longest + legendRow
        case .right: width += legendRow + longest
        case .center: break
        }
        // The title is centred over the pie's 450: the view box widens to hold it.
        let titleLeft = pieWidth / 2.0 - titleWidth / 2.0
        let titleRight = pieWidth / 2.0 + titleWidth / 2.0
        let left = titleLeft < 0.0 ? titleLeft : 0.0
        let right = width > titleRight ? width : titleRight
        return Geometry(
            position: position, pieX: pieX, pieY: pieY, legendX: xs, legendY: ys, viewLeft: left, viewRight: right, viewHeight: h
        )
    }

    /// The adaptive layout's choice of legend position: beside the pie as authored, or below it.
    private struct Plan {
        let position: PieLegendPosition
        let adaptations: [String]
        let layouts: Int
    }

    private static func plan(
        _ model: PieModel, _ legendWidths: [Double], _ titleWidth: Double, _ legendSize: Double, _ viewport: Viewport, _ policy: LayoutPolicy
    ) -> Plan {
        let authored = model.legendPosition
        if policy != .adaptive || !viewport.widthClass.isBounded { return Plan(position: authored, adaptations: [], layouts: 1) }
        if authored != .left && authored != .right { return Plan(position: authored, adaptations: [], layouts: 1) }
        let budget = viewport.budget(legendSize)
        let g = geometry(authored, legendWidths, titleWidth)
        if g.viewRight - g.viewLeft <= budget { return Plan(position: authored, adaptations: [], layouts: 1) }
        let below = geometry(.bottom, legendWidths, titleWidth)
        if below.viewRight - below.viewLeft < g.viewRight - g.viewLeft {
            return Plan(position: .bottom, adaptations: [Adaptations.legendBelow], layouts: 2)
        }
        return Plan(position: authored, adaptations: [], layouts: 2)
    }

    /// `Merfolk.scene` for a pie chart.
    static func scene(
        _ model: PieModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, _ viewport: Viewport, _ policy: LayoutPolicy
    ) -> SceneResult {
        let st = style(model)
        let arcs = arcs(model)
        var sum = 0.0
        for s in model.sections { sum += s.value }
        // Measure: each legend entry, each drawn percentage, the title.
        var requests: [TextRequest] = []
        requests.reserveCapacity(model.sections.count + arcs.count + 1)
        var legendTexts: [String] = []
        for s in model.sections {
            let label = displayText(s.label)
            let text = model.showData ? label + " [" + JsNumber.string(s.value) + "]" : label
            legendTexts.append(text)
            requests.append(TextRequest(text, size: st.legendSize))
        }
        for a in arcs { requests.append(TextRequest(percent(model.sections[a.index].value, sum) + "%", size: st.sectionSize)) }
        let title = model.drawnTitle.map { displayText($0) } ?? ""
        requests.append(TextRequest(title, size: st.titleSize))
        if !control.charge(requests.count) { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        var fallback = false
        var measuredOrNil = Planner.measureOnce(measurer, requests)
        if !control.charge(0) { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        if measuredOrNil == nil {
            fallback = true
            measuredOrNil = TestTextMeasurer().measure(requests)
        }
        let measured = measuredOrNil ?? []
        if measured.count != requests.count { return SceneResult(nil, [Merfolk.internalErrorDiagnostic("measured the wrong count")]) }
        let n = model.sections.count
        var legendWidths = [Double](repeating: 0.0, count: n)
        for k in 0..<n { legendWidths[k] = measured[k].width }
        let titleMeasured = measured[n + arcs.count]
        let titleWidth = title.isEmpty ? 0.0 : titleMeasured.width
        let p = plan(model, legendWidths, titleWidth, st.legendSize, viewport, policy)
        let g = geometry(p.position, legendWidths, titleWidth)
        let scene = build(model, st, arcs, g, p, legendTexts, requests, measured, theme, control, viewport, policy, fallback)
        guard let scene, control.stopReason == nil else { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        return SceneResult(scene, [])
    }

    private static func build(
        _ model: PieModel, _ st: Style, _ arcs: [Arc], _ g: Geometry, _ p: Plan, _ legendTexts: [String], _ requests: [TextRequest],
        _ measured: [TextMeasurement], _ theme: Theme, _ control: Control, _ viewport: Viewport, _ policy: LayoutPolicy, _ fallback: Bool
    ) -> Scene? {
        let n = model.sections.count
        let r = radius
        let hole = model.donutHole > 0.0 && model.donutHole <= 0.9 ? model.donutHole : 0.0
        let inner = hole * r
        let textRadius = r * model.textPosition
        // The chart's centre in Mermaid's view box coordinates (its group's translate), and the pie's.
        let cx = pieWidth / 2.0
        let cy = height / 2.0
        let px = cx + g.pieX
        let py = cy + g.pieY

        // Everything is placed in Mermaid's coordinates first, then moved so the scene starts at 0, 0.
        var sliceOps: [DrawOp] = []
        var labelOps: [DrawOp] = []
        var legendOps: [DrawOp] = []
        var sliceShapes = [HitShape?](repeating: nil, count: n)
        var sliceBoxes = [Box?](repeating: nil, count: n)
        var minX = g.viewLeft
        var maxX = g.viewRight
        var minY = 0.0
        var maxY = g.viewHeight
        let outerR = r + st.outerRadiusAdd / 2.0
        if px - outerR - st.outerStrokeWidth / 2.0 < minX { minX = px - outerR - st.outerStrokeWidth / 2.0 }
        if px + outerR + st.outerStrokeWidth / 2.0 > maxX { maxX = px + outerR + st.outerStrokeWidth / 2.0 }
        if py - outerR - st.outerStrokeWidth / 2.0 < minY { minY = py - outerR - st.outerStrokeWidth / 2.0 }
        if py + outerR + st.outerStrokeWidth / 2.0 > maxY { maxY = py + outerR + st.outerStrokeWidth / 2.0 }

        for j in arcs.indices {
            if !control.charge(1) { return nil }
            let a = arcs[j]
            let section = model.sections[a.index]
            let slot = a.index % Tokens.clusterSlots
            // `hover` asks for the slice under the pointer to grow (Mermaid's highlightedOnHover), never
            // for the section of that name; a static scene draws no slice highlighted then.
            let highlighted = !model.highlightSlice.isEmpty && !model.highlightSlice.utf16.elementsEqual(PieScene.highlightHover.utf16)
                && model.highlightSlice.utf16.elementsEqual(section.label.utf16)
            let scale = highlighted ? highlightScale : 1.0
            let r1 = r * scale
            let r0 = inner * scale
            let fill = tok(highlighted ? sliceColor(slot) : sliceFill(slot))
            let outline = Stroke(tok(highlighted ? stroke : sliceStroke), st.strokeWidth * scale, [])
            sliceOps.append(.group(DrawOp.Group(section.elementId, [.path(DrawOp.Path(arcPath(px, py, r1, r0, a.start, a.end), fill, outline))])))
            let points = outlinePoints(px, py, r1, r0, a.start, a.end)
            let full = (a.end - a.start) * tau > tau - epsilon
            sliceShapes[a.index] = full ? .ellipse(HitShape.Ellipse(px, py, r1, r1)) : .polygon(HitShape.Polygon(points))
            let box = bounds(points)
            sliceBoxes[a.index] = box
            let half = st.strokeWidth * scale / 2.0
            if box.x - half < minX { minX = box.x - half }
            if box.x + box.width + half > maxX { maxX = box.x + box.width + half }
            if box.y - half < minY { minY = box.y - half }
            if box.y + box.height + half > maxY { maxY = box.y + box.height + half }
            // The percentage: centred on the label arc's centroid, its baseline there.
            let mid = (a.start + a.end) / 2.0
            let lx = px + textRadius * PieTrig.sinTurn(mid)
            let ly = py - textRadius * PieTrig.cosTurn(mid)
            let m = measured[n + j]
            let top = ly - (m.lines.first?.baseline ?? 0.0)
            let text = SceneText.placed(requests[n + j], m, left: lx - m.width / 2.0, top: top, width: m.width, align: .center, color: tok(sectionText))
            labelOps.append(.group(DrawOp.Group(section.elementId, [.text(text)])))
            if text.box.x < minX { minX = text.box.x }
            if text.box.x + text.box.width > maxX { maxX = text.box.x + text.box.width }
            if text.box.y < minY { minY = text.box.y }
            if text.box.y + text.box.height > maxY { maxY = text.box.y + text.box.height }
        }

        // The title: centred on the chart's group, its baseline 200 above the centre.
        var titleOp: DrawOp.Text?
        if !requests[n + arcs.count].text.isEmpty {
            let m = measured[n + arcs.count]
            let top = cy + titleBaseline - (m.lines.first?.baseline ?? 0.0)
            let t = SceneText.placed(
                requests[n + arcs.count], m, left: cx - m.width / 2.0, top: top, width: m.width, align: .center, color: tok(titleText)
            )
            titleOp = t
            if t.box.x < minX { minX = t.box.x }
            if t.box.x + t.box.width > maxX { maxX = t.box.x + t.box.width }
            if t.box.y < minY { minY = t.box.y }
            if t.box.y + t.box.height > maxY { maxY = t.box.y + t.box.height }
        }

        // The legend: a swatch filled and outlined in the slice's colour, the text 4 to its right.
        var legendBoxes = [Box?](repeating: nil, count: n)
        for k in 0..<n {
            if !control.charge(1) { return nil }
            let section = model.sections[k]
            let slot = k % Tokens.clusterSlots
            let x = cx + g.legendX[k]
            let y = cy + g.legendY[k]
            let swatch = DrawOp.Rect(
                x, y, legendRectSize, legendRectSize, 0.0, tok(sliceColor(slot)), Stroke(tok(sliceColor(slot)), 1.0, [])
            )
            let m = measured[k]
            let top = y + (legendRectSize - legendSpacing) - (m.lines.first?.baseline ?? 0.0)
            let text = SceneText.placed(requests[k], m, left: x + legendRow, top: top, width: m.width, align: .left, color: tok(legendText))
            legendOps.append(.group(DrawOp.Group(section.elementId, [.rect(swatch), .text(text)])))
            let bx0 = x - 0.5
            var by0 = y - 0.5
            var bx1 = x + legendRectSize + 0.5
            var by1 = y + legendRectSize + 0.5
            if !legendTexts[k].isEmpty {
                if text.box.x + text.box.width > bx1 { bx1 = text.box.x + text.box.width }
                if text.box.y < by0 { by0 = text.box.y }
                if text.box.y + text.box.height > by1 { by1 = text.box.y + text.box.height }
            }
            legendBoxes[k] = Box(bx0, by0, bx1 - bx0, by1 - by0)
            if bx0 < minX { minX = bx0 }
            if bx1 > maxX { maxX = bx1 }
            if by0 < minY { minY = by0 }
            if by1 > maxY { maxY = by1 }
        }

        // Move everything so the scene starts at 0, 0: Mermaid's view box, widened to hold what it cuts.
        let dx = -minX
        let dy = -minY
        let width = (maxX - minX).rounded(.up)
        let sceneHeight = (maxY - minY).rounded(.up)
        var ops: [DrawOp] = []
        ops.reserveCapacity(2 + sliceOps.count + labelOps.count + legendOps.count)
        ops.append(.ellipse(DrawOp.Ellipse(px + dx, py + dy, outerR, outerR, nil, Stroke(tok(outerStroke), st.outerStrokeWidth, []))))
        for op in sliceOps { ops.append(moved(op, dx, dy)) }
        for op in labelOps { ops.append(moved(op, dx, dy)) }
        if let titleOp { ops.append(moved(.text(titleOp), dx, dy)) }
        for op in legendOps { ops.append(moved(op, dx, dy)) }

        var sum = 0.0
        for s in model.sections { sum += s.value }
        var elements: [SceneElement] = []
        elements.reserveCapacity(n)
        for k in 0..<n {
            let section = model.sections[k]
            let legend = movedBox(legendBoxes[k] ?? Box(0.0, 0.0, 0.0, 0.0), dx, dy)
            let sliceBox = sliceBoxes[k]
            let shape = sliceShapes[k]
            let bounds = sliceBox.map { movedBox($0, dx, dy) } ?? legend
            let hit = shape.map { movedShape($0, dx, dy) } ?? .roundedRect(HitShape.RoundedRect(legend, 0.0))
            let spoken = displayText(section.label) + ", " + percent(section.value, sum) + "% (" + JsNumber.string(section.value) + ")"
            elements.append(SceneElement(section.elementId, .node, bounds, hit, legend, spoken, k, nil, section.range))
        }

        let budget = viewport.budget(st.legendSize)
        let floorWidth = viewport.widthClass.floor
        let fitSize = !viewport.widthClass.isBounded || !(width > floorWidth) ? st.legendSize : st.legendSize * (floorWidth / width)
        let report = AdaptationReport(
            p.adaptations, fallback, policy, policy == .adaptive ? viewport.widthClass : .unbounded, nil, nil, 0,
            !viewport.widthClass.isBounded || width <= budget, fitSize, 1, p.layouts, .none
        )
        var source: [ThemeOverride] = []
        source.reserveCapacity(model.themeVariables.count)
        for v in model.themeVariables { source.append(ThemeOverride(v.name, v.value, range: v.range)) }
        let light = palette(theme, false, source, st.opacity)
        let dark = palette(theme, true, source, st.opacity)
        return Scene(
            width, sceneHeight, light, dark, ops, elements, report, accessibilityTitle: model.accTitle ?? model.drawnTitle,
            accessibilityDescription: model.accDescr, sourceTheme: source
        )
    }

    /// d3's arc path for a slice from `t0` to `t1` turns (clockwise from twelve o'clock) around
    /// (`cx`, `cy`): outer radius `r1`, inner `r0` (0 for a pie). A whole turn is a circle (and, with a
    /// hole, the inner circle the other way); a slice runs along the outer arc, then to the inner arc
    /// and back along it, or to the centre.
    private static func arcPath(_ cx: Double, _ cy: Double, _ r1: Double, _ r0: Double, _ t0: Double, _ t1: Double) -> [PathCommand] {
        var out: [PathCommand] = []
        let full = (t1 - t0) * tau > tau - epsilon
        out.append(.moveTo(x: cx + r1 * PieTrig.sinTurn(t0), y: cy - r1 * PieTrig.cosTurn(t0)))
        arcTo(&out, cx, cy, r1, t0, t1)
        if full {
            out.append(.close)
            if r0 > epsilon {
                out.append(.moveTo(x: cx + r0 * PieTrig.sinTurn(t1), y: cy - r0 * PieTrig.cosTurn(t1)))
                arcTo(&out, cx, cy, r0, t1, t0)
                out.append(.close)
            }
            return out
        }
        if r0 > epsilon {
            out.append(.lineTo(x: cx + r0 * PieTrig.sinTurn(t1), y: cy - r0 * PieTrig.cosTurn(t1)))
            arcTo(&out, cx, cy, r0, t1, t0)
        } else {
            out.append(.lineTo(x: cx, y: cy))
        }
        out.append(.close)
        return out
    }

    /// Cubic pieces along the circle of radius `r` from `from` to `to` turns (either way), each at most an eighth of a turn.
    private static func arcTo(_ out: inout [PathCommand], _ cx: Double, _ cy: Double, _ r: Double, _ from: Double, _ to: Double) {
        let span = to > from ? to - from : from - to
        let rawPieces = (span * 8.0).rounded(.up)
        // parity: finite and below 1000, checked.
        var pieces = rawPieces.isFinite && rawPieces < 1_000.0 ? Int(rawPieces) : 1
        if pieces < 1 { pieces = 1 }
        let step = (to - from) / Double(pieces)
        // The control arms: 4/3 of the tangent of a quarter of a piece's angle (negative going back), times the radius.
        let arm = 4.0 / 3.0 * PieTrig.tanTurn(step / 4.0) * r
        for j in 0..<pieces {
            let a = from + step * Double(j)
            let b = j == pieces - 1 ? to : from + step * Double(j + 1)
            let sa = PieTrig.sinTurn(a)
            let ca = PieTrig.cosTurn(a)
            let sb = PieTrig.sinTurn(b)
            let cb = PieTrig.cosTurn(b)
            out.append(
                .cubicTo(
                    x1: cx + r * sa + arm * ca, y1: cy - r * ca + arm * sa,
                    x2: cx + r * sb - arm * cb, y2: cy - r * cb - arm * sb,
                    x: cx + r * sb, y: cy - r * cb
                )
            )
        }
    }

    /// The slice's outline as points, for its hit shape and bounds: the arcs sampled every 1/64 turn or closer.
    private static func outlinePoints(_ cx: Double, _ cy: Double, _ r1: Double, _ r0: Double, _ t0: Double, _ t1: Double) -> [Point] {
        var points: [Point] = []
        let rawSteps = ((t1 - t0) * 64.0).rounded(.up)
        // parity: finite and below 10,000, checked.
        var steps = rawSteps.isFinite && rawSteps < 10_000.0 ? Int(rawSteps) : 1
        if steps < 1 { steps = 1 }
        for j in 0...steps {
            let t = j == steps ? t1 : t0 + (t1 - t0) * Double(j) / Double(steps)
            points.append(Point(cx + r1 * PieTrig.sinTurn(t), cy - r1 * PieTrig.cosTurn(t)))
        }
        if r0 > epsilon {
            for j in stride(from: steps, through: 0, by: -1) {
                let t = j == steps ? t1 : t0 + (t1 - t0) * Double(j) / Double(steps)
                points.append(Point(cx + r0 * PieTrig.sinTurn(t), cy - r0 * PieTrig.cosTurn(t)))
            }
        } else {
            points.append(Point(cx, cy))
        }
        return points
    }

    private static func bounds(_ points: [Point]) -> Box {
        guard let first = points.first else { return Box(0.0, 0.0, 0.0, 0.0) }
        var x0 = first.x
        var y0 = first.y
        var x1 = x0
        var y1 = y0
        for pt in points {
            if pt.x < x0 { x0 = pt.x }
            if pt.x > x1 { x1 = pt.x }
            if pt.y < y0 { y0 = pt.y }
            if pt.y > y1 { y1 = pt.y }
        }
        return Box(x0, y0, x1 - x0, y1 - y0)
    }

    private static func movedBox(_ b: Box, _ dx: Double, _ dy: Double) -> Box { Box(b.x + dx, b.y + dy, b.width, b.height) }

    private static func movedShape(_ s: HitShape, _ dx: Double, _ dy: Double) -> HitShape {
        switch s {
        case .ellipse(let e): .ellipse(HitShape.Ellipse(e.centerX + dx, e.centerY + dy, e.radiusX, e.radiusY))
        case .polygon(let p): .polygon(HitShape.Polygon(p.points.map { Point($0.x + dx, $0.y + dy) }))
        case .roundedRect(let r): .roundedRect(HitShape.RoundedRect(movedBox(r.box, dx, dy), r.cornerRadius))
        case .polyline(let p): .polyline(HitShape.Polyline(p.points.map { Point($0.x + dx, $0.y + dy) }, p.halfWidth))
        }
    }

    private static func moved(_ op: DrawOp, _ dx: Double, _ dy: Double) -> DrawOp {
        switch op {
        case .group(let g):
            return .group(DrawOp.Group(g.elementId, g.ops.map { moved($0, dx, dy) }))
        case .path(let p):
            let commands = p.commands.map { (c: PathCommand) -> PathCommand in
                switch c {
                case .moveTo(let x, let y): .moveTo(x: x + dx, y: y + dy)
                case .lineTo(let x, let y): .lineTo(x: x + dx, y: y + dy)
                case .cubicTo(let x1, let y1, let x2, let y2, let x, let y):
                    .cubicTo(x1: x1 + dx, y1: y1 + dy, x2: x2 + dx, y2: y2 + dy, x: x + dx, y: y + dy)
                case .close: .close
                }
            }
            return .path(DrawOp.Path(commands, p.fill, p.stroke))
        case .rect(let r):
            return .rect(DrawOp.Rect(r.x + dx, r.y + dy, r.width, r.height, r.cornerRadius, r.fill, r.stroke))
        case .ellipse(let e):
            return .ellipse(DrawOp.Ellipse(e.centerX + dx, e.centerY + dy, e.radiusX, e.radiusY, e.fill, e.stroke))
        case .text(let t):
            return .text(
                DrawOp.Text(
                    t.text, t.size, t.weight, t.color, movedBox(t.box, dx, dy),
                    t.lines.map { TextLine($0.start, $0.end, $0.x + dx, $0.baseline + dy, $0.width, $0.rtl) }, t.spans, t.direction
                )
            )
        }
    }

    /// The size guess for `model` before anything is measured (EstimatedSize): Mermaid's chart with
    /// each text an average 0.6 em per character, the legend placed as the adaptive layout would.
    static func estimate(_ model: PieModel, _ viewport: Viewport, _ policy: LayoutPolicy) -> EstimatedSize {
        if model.isEmpty { return .zero }
        let st = style(model)
        var widths = [Double](repeating: 0.0, count: model.sections.count)
        for k in model.sections.indices {
            let s = model.sections[k]
            var chars = displayText(s.label).utf16.count
            if model.showData { chars += 3 + JsNumber.string(s.value).utf16.count }
            widths[k] = Double(chars) * st.legendSize * 0.6
        }
        let title = model.drawnTitle.map { displayText($0) } ?? ""
        let titleWidth = Double(title.utf16.count) * st.titleSize * 0.6
        let p = plan(model, widths, titleWidth, st.legendSize, viewport, policy)
        let g = geometry(p.position, widths, titleWidth)
        // A legend above, below or over the pie is centred on it, and the scene widens to hold its
        // longest row (from the swatch to the end of the text), as the scene does.
        var left = g.viewLeft
        var right = g.viewRight
        if p.position == .top || p.position == .bottom || p.position == .center {
            var longest = 0.0
            for w in widths where w > longest { longest = w }
            let cx = pieWidth / 2.0
            if cx - longest / 2.0 - legendRow < left { left = cx - longest / 2.0 - legendRow }
            if cx + longest / 2.0 > right { right = cx + longest / 2.0 }
        }
        var h = g.viewHeight
        // A legend of more than 20 rows beside the pie reaches past Mermaid's 450.
        let rows = Double(model.sections.count) * legendRow
        if p.position != .top && p.position != .bottom && rows > h { h = rows }
        return EstimatedSize(width: right - left, height: h)
    }
}
