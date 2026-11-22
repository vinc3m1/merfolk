package com.makeramen.merfolk.core

// The XY chart family's entry points: internal. Port changes line by line to XyChartFamily.swift.
//
// Its lexer and parser are XyChartLexer.kt and XyChartParser.kt, its model XyChartModel.kt, its scales
// XyChartScale.kt, its layout and scene XyChartScene.kt. [Families] and [DiagramModel] call only what
// is below.

internal object XyChartFamily {
    /** The family parses and draws its diagrams. */
    const val SUPPORTED: Boolean = true

    /**
     * The family's own diagnostic codes, in registry order: none (it reports the shared ones). Its
     * range in conformance/diagnostics.md is MF1640-MF1659, MF2640-MF2659, MF3640-MF3659, MF4640-MF4659.
     */
    val CODES: List<DiagnosticCode> get() = emptyList()

    /** The family's settings: the `xyChart:` object of the frontmatter `config:` and of `%%{init}%%` directives. */
    fun configSection(): ConfigSection = XyChartConfigSection()

    /** Parses [context]'s source, which Mermaid detects as an XY chart. */
    fun parse(context: ParseContext): ParseResult = XyChartParser(context).parse()

    /** [Merfolk.scene] for [model]. */
    @Suppress("UNUSED_PARAMETER")
    fun scene(
        model: XyChartModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
    ): SceneResult = XyChartScene.scene(model, measurer, theme, control, viewport, policy)

    /** [EstimatedSize.of] for [model], before it is fitted to a width. */
    fun estimate(model: XyChartModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize = XyChartScene.estimate(model, viewport, policy)

    /**
     * The element ids of [model]'s scene, in its element-table order: the x-axis and the y-axis, then
     * each plot: a line series (`plot:<k>`), or each bar of a bar series (`plot:<k>:<i>`, drawn or not).
     */
    fun elementIds(model: XyChartModel): List<String> {
        val ids = ArrayList<String>()
        if (model.isEmpty) return ids
        ids.add("axis:x")
        ids.add("axis:y")
        for (p in model.plots) {
            if (p.kind == XyChartPlotKind.LINE) {
                ids.add(p.elementId)
            } else {
                for (i in p.data.indices) ids.add(p.elementId + ":" + i)
            }
        }
        return ids
    }
}
