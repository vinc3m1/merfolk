package com.makeramen.merfolk.core

// Which theme tokens merfolk reads (docs/design/2026-11-30-host-styling.md, section 4): for the views'
// debug-build warning about a host colour no family draws with, such as Mermaid's classic `git0`.
// Internal tier. Port changes line by line to ThemeTokens.swift.

@MerfolkInternal
public object ThemeTokens {
    private val NAMES: List<String> = listOf(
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
    )

    /** Palette arrays with 12 slots, `name[0]` to `name[11]`. */
    private val SLOTTED: List<String> = listOf(
        "activationFill", "actorFill", "bkgColorArray", "borderColorArray", "gitBranchLabelFill", "pieSliceFill", "radarCurveFill",
        "timelineEventFill", "timelineEventStroke", "timelineFill",
    )

    /**
     * Every token some family draws with: the union of the families' scene palettes, which the
     * conformance corpus's palettes must stay inside (ThemeTokensTest). Merfolk's own derived names
     * (`actorFill[3]`) are here too; the Mermaid names they come from count as read through [isRead].
     */
    public val DRAWN: List<String> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val out = ArrayList<String>()
        out.addAll(NAMES)
        for (name in SLOTTED) for (k in 0 until 12) out.add("$name[$k]")
        for (k in 0 until 4) out.add("ganttSection[$k]")
        for (k in 0 until 10) out.add("sankeyLink[$k]")
        for (k in 0 until 12) out.add("cScale$k")
        for (k in 0 until 12) out.add("cScaleLabel$k")
        for (k in 0 until 10) out.add("kanbanSectionFill$k")
        for (k in 1..12) out.add("pie$k")
        for (k in 0 until 10) out.add("sankeyNode$k")
        for (k in 0 until 8) out.add("fillType$k")
        for (k in 0 until 12) out.add("treemapSectionFill$k")
        for (k in 0 until 12) out.add("treemapSectionStroke$k")
        for (k in 0 until 12) out.add("treemapLeafFill$k")
        out
    }

    /** A colour no default resolves to, set to see what a token changes. */
    private const val PROBE = "#010203"

    /**
     * Whether a host colour for the token [name] changes what some family draws: it is drawn, or
     * setting it changes a drawn token in the light or dark scheme (Mermaid's derivation, then each
     * family's own). `primaryColor` is read (it colours pie slices); `git0` is not (the redux theme
     * colours git branches from `borderColorArray`).
     */
    public fun isRead(name: String): Boolean {
        if (name in DRAWN) return true
        return changes(name, false) || changes(name, true)
    }

    private fun changes(name: String, dark: Boolean): Boolean {
        val plain = ThemeResolver.resolve(dark, emptyList())
        val entries = ArrayList<PaletteEntry>(DRAWN.size)
        for (t in DRAWN) entries.add(PaletteEntry(t, plain.color(t) ?: Rgba(0, 0, 0, 0xff)))
        val base = Palette(entries)
        val before = plain.scenePalette(base, dark)
        val after = ThemeResolver.resolve(dark, listOf(ThemeOverride(name, PROBE))).scenePalette(base, dark)
        for (i in before.entries.indices) {
            if (before.entries[i].color != after.entries[i].color) return true
        }
        return false
    }
}
