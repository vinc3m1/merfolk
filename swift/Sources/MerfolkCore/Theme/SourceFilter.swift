// What a scene takes from the source's own styling (docs/design/2026-11-30-host-styling.md, sections
// 1 and 2): the host's MermaidSourceStyles and its smallest element text, read where each family
// reads the source's `themeVariables`, element styles and colour statements. Internal tier. Port
// changes line by line to SourceFilter.kt.

/// The source styling a scene is built with (``Theme/sources``). ``all`` keeps everything as written, so
/// the default scene is exactly what it was before the filter existed.
///
/// Each level trusts the source less than the one before: 0 every style; 1 no `themeVariables`
/// colours; 2 no colours at all; 3 no styles (layout settings always apply). `minFontSize` above 0
/// raises every size the source writes for text to at least it.
package struct SourceFilter: Hashable, Sendable {
    private let level: Int
    package let minFontSize: Double

    private init(_ level: Int, _ minFontSize: Double) {
        self.level = level
        self.minFontSize = minFontSize
    }

    /// True when the scene takes every source style as written: the default.
    package var isAll: Bool { level == 0 && !(minFontSize > 0.0) }

    /// Whether colours a source sets on elements (element styles, family statements) are drawn.
    package var keepsElementColors: Bool { level <= 1 }

    /// Whether the source's non-colour element styles (sizes, weights, dashes, a point's radius) apply.
    package var keepsStyles: Bool { level <= 2 }

    /// `list` as kept: colours dropped below level 0, everything at level 3, text sizes raised to `minFontSize`.
    package func variables(_ list: [ThemeVariable]) -> [ThemeVariable] {
        if isAll || list.isEmpty { return list }
        var out: [ThemeVariable] = []
        out.reserveCapacity(list.count)
        for v in list {
            guard let value = value(v.name, v.value) else { continue }
            out.append(value.utf16.elementsEqual(v.value.utf16) ? v : ThemeVariable(name: v.name, value: value, range: v.range))
        }
        return out
    }

    /// `list` as kept, as `variables(_:)` keeps the variables they came from.
    package func overrides(_ list: [ThemeOverride]) -> [ThemeOverride] {
        if isAll || list.isEmpty { return list }
        var out: [ThemeOverride] = []
        out.reserveCapacity(list.count)
        for o in list {
            guard let value = value(o.name, o.value) else { continue }
            out.append(value.utf16.elementsEqual(o.value.utf16) ? o : ThemeOverride(o.name, value, range: o.range))
        }
        return out
    }

    /// An element's style as kept: without its colours below level 1, nothing at level 3, its text size raised to `minFontSize`.
    package func style(_ style: ResolvedStyle) -> ResolvedStyle {
        if isAll || style.isEmpty { return style }
        if level >= 3 { return .none }
        let colors = level <= 1
        var size = style.fontSize
        if let s = size, s < minFontSize { size = minFontSize }
        if colors && size == style.fontSize { return style }
        let out = ResolvedStyle(
            fill: colors ? style.fill : nil, stroke: colors ? style.stroke : nil, strokeWidth: style.strokeWidth, strokeDash: style.strokeDash,
            color: colors ? style.color : nil, fontWeight: style.fontWeight, italic: style.italic, fontSize: size
        )
        return out.isEmpty ? .none : out
    }

    /// A colour a family's own statement set (C4's styles, a quadrant point's, a sequence `rect`'s), or nil when dropped.
    package func color(_ color: Rgba?) -> Rgba? { level <= 1 ? color : nil }

    /// The value of the variable `name` as kept, or nil when dropped.
    private func value(_ name: String, _ value: String) -> String? {
        if level >= 3 { return nil }
        let size = Self.contains(ThemeResolver.nonColorNames, name) && !Self.contains(Self.paintNames, name)
        if !size { return level >= 1 ? nil : value }
        if minFontSize > 0.0 && Self.contains(Self.textSizeNames, name) {
            let v = JsNumber.parseFloat(value)
            if v < minFontSize { return JsNumber.string(minFontSize) + "px" }
        }
        return value
    }

    private static func contains(_ names: [String], _ name: String) -> Bool {
        names.contains { $0.utf16.elementsEqual(name.utf16) }
    }

    /// Every source style as written, no text floor.
    package static let all = SourceFilter(0, 0.0)

    /// The filter for `styles` with the text floor `minFontSize` (0 or less: none).
    package static func of(_ styles: MermaidSourceStyles, _ minFontSize: Double) -> SourceFilter {
        let floor = minFontSize > 0.0 ? minFontSize : 0.0
        if styles.level == 0 && floor == 0.0 { return all }
        return SourceFilter(styles.level, floor)
    }

    /// `themeVariables` that `ThemeResolver.nonColorNames` lists but that paint: a colour list and
    /// opacities. Dropped with the colours.
    private static let paintNames: [String] = ["xyChart.plotColorPalette", "pieOpacity", "radar.curveOpacity", "radar.graticuleOpacity"]

    /// `themeVariables` that size text, raised to the floor.
    private static let textSizeNames: [String] = [
        "fontSize", "pieTitleTextSize", "pieSectionTextSize", "pieLegendTextSize", "tagLabelFontSize", "commitLabelFontSize",
        "radar.axisLabelFontSize", "radar.legendFontSize", "packet.byteFontSize", "packet.labelFontSize", "packet.titleFontSize",
    ]
}
