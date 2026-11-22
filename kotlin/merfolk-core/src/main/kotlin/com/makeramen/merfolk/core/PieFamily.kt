package com.makeramen.merfolk.core

// The pie chart family's entry points: internal. Port changes line by line to PieFamily.swift.
//
// The parser is PieParser.kt (Mermaid 12.2.0's Langium grammar and PieDB), the model PieModel.kt,
// the scene PieScene.kt (Mermaid's pieRenderer.ts, with slice arcs drawn without trigonometry).
// [Families] and [DiagramModel] call only what is below.

internal object PieFamily {
    /** Pie charts parse and draw. */
    const val SUPPORTED: Boolean = true

    /**
     * The family's own diagnostic codes, in registry order: they join [DiagnosticCode.ALL]. Its range
     * in conformance/diagnostics.md is MF1500-MF1599, MF2500-MF2599, MF3500-MF3599, MF4500-MF4599.
     */
    val CODES: List<DiagnosticCode> = listOf(PieParser.NEGATIVE_VALUE)

    /** The family's settings: the `pie:` object of the frontmatter `config:` and of directives. */
    fun configSection(): ConfigSection = PieConfigSection()

    /**
     * Parses [context]'s source, which Mermaid detects as a pie chart. Strict mode accepts and rejects
     * as Mermaid 12.2.0 does; lenient mode skips bad statements with a warning.
     */
    fun parse(context: ParseContext): ParseResult = PieParser(context).parse()

    /** [Merfolk.scene] for [model]: measure, lay out and build the scene, or say why not. */
    @Suppress("UNUSED_PARAMETER")
    fun scene(
        model: PieModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
    ): SceneResult = PieScene.scene(model, measurer, theme, control, viewport, policy)

    /** [EstimatedSize.of] for [model], before it is fitted to a width: counts only, no text measured. */
    fun estimate(model: PieModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize = PieScene.estimate(model, viewport, policy)

    /** The element ids of [model]'s scene, in its element-table order: one per section. */
    fun elementIds(model: PieModel): List<String> {
        val ids = ArrayList<String>(model.sections.size)
        for (s in model.sections) ids.add(s.elementId)
        return ids
    }
}
