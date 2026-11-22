package com.makeramen.merfolk.core

// The quadrant chart family's entry points: internal. Port changes line by line to QuadrantFamily.swift.
//
// Its lexer and parser are QuadrantLexer.kt and QuadrantParser.kt, its model QuadrantModel.kt, its
// layout and scene QuadrantScene.kt. [Families] and [DiagramModel] call only what is below.

internal object QuadrantFamily {
    /** The family parses and draws its diagrams. */
    const val SUPPORTED: Boolean = true

    /**
     * A point or `classDef` style Mermaid's quadrant database throws on: a value its check turns away
     * (`radius: x`, `color: red`, `stroke-width: 2`) or a style it does not have (`fill: #fff`).
     */
    val INVALID_POINT_STYLE: DiagnosticCode get() = DiagnosticCode.family("MF1601")

    /**
     * The family's own diagnostic codes, in registry order. Its range in conformance/diagnostics.md is
     * MF1600-MF1699, MF2600-MF2699, MF3600-MF3699, MF4600-MF4699.
     */
    val CODES: List<DiagnosticCode> get() = listOf(INVALID_POINT_STYLE)

    /**
     * The family's settings: the `quadrantChart:` object of the frontmatter `config:` and of
     * directives, where Mermaid moves a directive's top-level `config`. merfolk reads none yet (`MF2008`).
     */
    fun configSection(): ConfigSection = IgnoredConfigSection("quadrantChart", "quadrantChart")

    /** Parses [context]'s source, which Mermaid detects as a quadrant chart. */
    fun parse(context: ParseContext): ParseResult = QuadrantParser(context).parse()

    /** [Merfolk.scene] for [model]. */
    @Suppress("UNUSED_PARAMETER")
    fun scene(
        model: QuadrantModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
    ): SceneResult = QuadrantScene.scene(model, measurer, theme, control, viewport, policy)

    /** [EstimatedSize.of] for [model], before it is fitted to a width. */
    @Suppress("UNUSED_PARAMETER")
    fun estimate(model: QuadrantModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize = QuadrantScene.estimate(model, viewport, policy)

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
}
