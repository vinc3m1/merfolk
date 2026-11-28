package com.makeramen.merfolk.core

// The XY chart family's entry points: internal. Port changes line by line to XyChartFamily.swift.
//
// Its lexer and parser are XyChartLexer.kt and XyChartParser.kt, its model XyChartModel.kt, its scales
// XyChartScale.kt, its layout and scene XyChartScene.kt. [Families] and [DiagramModel] call only what
// is below.

internal object XyChartFamily : DiagramFamily<XyChartModel> {
    override val diagramType: DiagramType = DiagramType.XY_CHART
    override val corpusName: String = "xychart"
    override val mermaidIds: List<String> = listOf("xychart")
    override val displayName: String = "XY chart"
    override val summaryNouns: List<SummaryNoun> = listOf(
        SummaryNoun(ElementRole.VALUE, "value", "values"),
        SummaryNoun(ElementRole.LINE, "line", "lines"),
    )
    override val codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(640, 20)

    override fun model(model: DiagramModel): XyChartModel? = model as? XyChartModel

    override val codes: List<DiagnosticCode> get() = emptyList()

    /** The family's settings: the `xyChart:` object of the frontmatter `config:` and of `%%{init}%%` directives. */
    override fun configSection(): ConfigSection = XyChartConfigSection()

    /** Parses [context]'s source, which Mermaid detects as an XY chart. */
    override fun parse(context: ParseContext): ParseResult = XyChartParser(context).parse()

    /** [Merfolk.scene] for [model]. */
    @Suppress("UNUSED_PARAMETER")
    override fun scene(
        model: XyChartModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
        now: Double?,
    ): SceneResult = XyChartScene.scene(model, measurer, theme, control, viewport, policy)

    /** [EstimatedSize.of] for [model], before it is fitted to a width. */
    override fun estimate(model: XyChartModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize = XyChartScene.estimate(model, viewport, policy)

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

    override fun longLabels(model: XyChartModel, labels: LongLabels) {
        for (p in model.plots) labels.check(p.range, p.title)
        labels.check(null, model.xAxis.title, model.yAxis.title, *model.xAxis.categories.toTypedArray())
        labels.check(null, model.title, model.frontmatterTitle)
    }
}
