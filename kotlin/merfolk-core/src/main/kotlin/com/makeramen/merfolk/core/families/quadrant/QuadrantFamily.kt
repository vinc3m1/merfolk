package com.makeramen.merfolk.core

// The quadrant chart family's entry points: internal. Port changes line by line to QuadrantFamily.swift.
//
// Its lexer and parser are QuadrantLexer.kt and QuadrantParser.kt, its model QuadrantModel.kt, its
// layout and scene QuadrantScene.kt. [Families] and [DiagramModel] call only what is below.

internal object QuadrantFamily : DiagramFamily<QuadrantModel> {
    override val diagramType: DiagramType = DiagramType.QUADRANT
    override val corpusName: String = "quadrant"
    override val mermaidIds: List<String> = listOf("quadrantChart")
    override val displayName: String = "Quadrant chart"
    override val summaryNouns: List<SummaryNoun> = listOf(SummaryNoun(ElementRole.POINT, "point", "points"))
    override val codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(600, 20)

    override fun model(model: DiagramModel): QuadrantModel? = model as? QuadrantModel

    /**
     * A point or `classDef` style Mermaid's quadrant database throws on: a value its check turns away
     * (`radius: x`, `color: red`, `stroke-width: 2`) or a style it does not have (`fill: #fff`).
     */
    val INVALID_POINT_STYLE: DiagnosticCode get() = DiagnosticCode.family("MF1601")

    override val codes: List<DiagnosticCode> get() = listOf(INVALID_POINT_STYLE)

    /**
     * The family's settings: the `quadrantChart:` object of the frontmatter `config:` and of
     * directives, where Mermaid moves a directive's top-level `config`. merfolk reads none yet (`MF2008`).
     */
    override fun configSection(): ConfigSection = IgnoredConfigSection("quadrantChart", "quadrantChart")

    /** Parses [context]'s source, which Mermaid detects as a quadrant chart. */
    override fun parse(context: ParseContext): ParseResult = QuadrantParser(context).parse()

    /** [Merfolk.scene] for [model]. */
    @Suppress("UNUSED_PARAMETER")
    override fun scene(
        model: QuadrantModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
        now: Double?,
    ): SceneResult = QuadrantScene.scene(model, measurer, theme, control, viewport, policy)

    /** [EstimatedSize.of] for [model], before it is fitted to a width. */
    @Suppress("UNUSED_PARAMETER")
    override fun estimate(model: QuadrantModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize = QuadrantScene.estimate(model, viewport, policy)

    /**
     * The element ids of [model]'s scene, in its element-table order: the points drawn (not those whose
     * coordinates land off the chart), the x and y axes when they have labels, then the four quadrants.
     */
    fun elementIds(model: QuadrantModel): List<String> {
        val ids = ArrayList<String>()
        for (p in model.points) if (QuadrantScene.drawn(p)) ids.add(p.elementId)
        if (model.xAxisLeft.isNotEmpty() || model.xAxisRight.isNotEmpty()) ids.add("axis:x")
        if (model.yAxisBottom.isNotEmpty() || model.yAxisTop.isNotEmpty()) ids.add("axis:y")
        for (k in 1..4) ids.add("quadrant:$k")
        return ids
    }

    override fun longLabels(model: QuadrantModel, labels: LongLabels) {
        for (p in model.points) labels.check(p.range, p.label)
        labels.check(null, *model.quadrants.toTypedArray())
        labels.check(null, model.xAxisLeft, model.xAxisRight, model.yAxisBottom, model.yAxisTop)
        labels.check(null, model.title, model.frontmatterTitle)
    }

    override fun derivedColors(resolved: ResolvedColors, base: Palette, dark: Boolean): List<PaletteEntry> =
        QuadrantScene.derived(resolved)
}
