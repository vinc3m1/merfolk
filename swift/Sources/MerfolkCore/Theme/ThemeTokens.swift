// Which theme tokens merfolk reads (docs/design/2026-11-30-host-styling.md, section 4): for the views'
// debug-build warning about a host colour no family draws with, such as Mermaid's classic `git0`.
// Internal tier. Port changes line by line to ThemeTokens.kt.

package enum ThemeTokens {
    private static let names: [String] = [
        "activeTaskBkgColor", "activeTaskBorderColor", "actorBorder", "actorLineColor", "actorTextColor", "altSectionBkgColor",
        "archEdgeArrowColor", "archEdgeColor", "archGroupBorderColor", "background", "c4Arrow", "c4BoundaryStroke", "c4BoundaryText",
        "c4RelLine", "c4RelText", "c4TitleText", "clusterBkg", "commitLineColor", "critBkgColor", "critBorderColor",
        "doneTaskBkgColor", "doneTaskBorderColor", "edgeLabelBackground", "emArrowhead", "emCommandFill", "emCommandStroke",
        "emEventFill", "emEventStroke", "emProcessorFill", "emProcessorStroke", "emReadModelFill", "emReadModelStroke",
        "emRelationStroke", "emSwimlaneBackgroundOdd", "emSwimlaneBackgroundStroke", "emUiFill", "emUiStroke",
        "erEdgeLabelBackground", "excludeBkgColor",
        "ganttAxisText", "ganttGridLine", "labelBoxBkgColor", "labelBoxBorderColor", "labelTextColor", "lineColor",
        "loopTextColor", "mainBkg", "nodeBorder", "nodeTextColor", "noteBkgColor", "noteBorderColor", "noteTextColor",
        "packetBlockFill", "packetBlockStroke", "packetEndByte", "packetLabel", "packetStartByte", "packetTitle",
        "pieLegendTextColor", "pieOpacity", "pieOuterStrokeColor", "pieSectionTextColor", "pieSliceStroke", "pieStrokeColor",
        "pieTitleTextColor", "quadrant1Fill", "quadrant1TextFill", "quadrant2Fill", "quadrant2TextFill", "quadrant3Fill",
        "quadrant3TextFill", "quadrant4Fill", "quadrant4TextFill", "quadrantExternalBorderStrokeFill",
        "quadrantInternalBorderStrokeFill", "quadrantPointFill", "quadrantPointStroke", "quadrantPointTextFill",
        "quadrantTitleFill", "quadrantXAxisTextFill", "quadrantYAxisTextFill", "radar.axisColor", "radar.graticuleColor",
        "radarCurveOpacity", "radarGraticuleFill", "radarGraticuleOpacity", "rectBkgColor", "requirementEdgeLabelBackground",
        "sectionBkgColor", "sectionBkgColor2", "sequenceNumberColor", "shadowColor", "signalColor", "signalTextColor",
        "tagLabelColor", "taskBkgColor", "taskBorderColor", "taskTextClickableColor", "taskTextColor", "taskTextDarkColor",
        "taskTextOutsideColor", "textColor", "titleColor", "todayLineColor", "vertLineColor", "xyChart.backgroundColor",
        "xyChart.dataLabelColor", "xyChart.legendTextColor", "xyChart.titleColor", "xyChart.xAxisLabelColor",
        "xyChart.xAxisLineColor", "xyChart.xAxisTickColor", "xyChart.xAxisTitleColor", "xyChart.yAxisLabelColor",
        "xyChart.yAxisLineColor", "xyChart.yAxisTickColor", "xyChart.yAxisTitleColor",
    ]

    /// Palette arrays with 12 slots, `name[0]` to `name[11]`.
    private static let slotted: [String] = [
        "activationFill", "actorFill", "bkgColorArray", "borderColorArray", "gitBranchLabelFill", "pieSliceFill", "radarCurveFill",
        "timelineEventFill", "timelineEventStroke", "timelineFill",
    ]

    /// Every token some family draws with: the union of the families' scene palettes, which the
    /// conformance corpus's palettes must stay inside (HostStylingTests). Merfolk's own derived names
    /// (`actorFill[3]`) are here too; the Mermaid names they come from count as read through `isRead(_:)`.
    package static let drawn: [String] = {
        var out: [String] = []
        out.append(contentsOf: names)
        for name in slotted { for k in 0..<12 { out.append("\(name)[\(k)]") } }
        for k in 0..<4 { out.append("ganttSection[\(k)]") }
        for k in 0..<10 { out.append("sankeyLink[\(k)]") }
        for k in 0..<12 { out.append("cScale\(k)") }
        for k in 0..<12 { out.append("cScaleLabel\(k)") }
        for k in 0..<10 { out.append("kanbanSectionFill\(k)") }
        for k in 1...12 { out.append("pie\(k)") }
        for k in 0..<10 { out.append("sankeyNode\(k)") }
        for k in 0..<8 { out.append("fillType\(k)") }
        for k in 0..<12 { out.append("treemapSectionFill\(k)") }
        for k in 0..<12 { out.append("treemapSectionStroke\(k)") }
        for k in 0..<12 { out.append("treemapLeafFill\(k)") }
        return out
    }()

    /// A colour no default resolves to, set to see what a token changes.
    private static let probe = "#010203"

    /// Whether a host colour for the token `name` changes what some family draws: it is drawn, or
    /// setting it changes a drawn token in the light or dark scheme (Mermaid's derivation, then each
    /// family's own). `primaryColor` is read (it colours pie slices); `git0` is not (the redux theme
    /// colours git branches from `borderColorArray`).
    package static func isRead(_ name: String) -> Bool {
        if drawn.contains(where: { $0.utf16.elementsEqual(name.utf16) }) { return true }
        return changes(name, false) || changes(name, true)
    }

    private static func changes(_ name: String, _ dark: Bool) -> Bool {
        let plain = ThemeResolver.resolve(dark, [])
        var entries: [PaletteEntry] = []
        entries.reserveCapacity(drawn.count)
        for t in drawn { entries.append(PaletteEntry(t, plain.color(t) ?? Rgba(0, 0, 0, 0xff))) }
        let base = Palette(entries)
        let before = plain.scenePalette(base, dark: dark)
        let after = ThemeResolver.resolve(dark, [ThemeOverride(name, probe)]).scenePalette(base, dark: dark)
        for i in before.entries.indices where before.entries[i].color != after.entries[i].color { return true }
        return false
    }
}
