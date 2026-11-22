package com.makeramen.merfolk.core

// The Gantt chart family's entry points: internal. Port changes line by line to GanttFamily.swift.
//
// The lexer is GanttLexer.kt, the parser GanttParser.kt, the model GanttModel.kt, the settings
// GanttConfig.kt, the dates GanttDates.kt, the scheduling GanttSchedule.kt (Mermaid's getTasks), the
// time axis GanttAxis.kt (d3's ticks and time format), the layout GanttLayout.kt and the scene
// GanttScene.kt. [Families] and [DiagramModel] call only what is below.

internal object GanttFamily {
    /** The family parses and draws its diagrams. */
    const val SUPPORTED: Boolean = true

    /**
     * The family's own diagnostic codes, in registry order: they join [DiagnosticCode.ALL]. Its range
     * in conformance/diagnostics.md is MF1500-MF1599, MF2500-MF2599, MF3500-MF3599, MF4500-MF4599.
     */
    val CODES: List<DiagnosticCode> get() = GanttParser.CODES + GanttScene.CODES

    /** The `gantt:` settings of the frontmatter `config:` and of directives. */
    fun configSection(): ConfigSection = GanttConfigSection()

    /** Parses [context]'s source, which Mermaid detects as a Gantt chart. */
    fun parse(context: ParseContext): ParseResult = GanttParser(context).parse()

    /** [Merfolk.scene] for [model]: schedule, lay out and build the scene, or say why not. */
    fun scene(
        model: GanttModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        @Suppress("UNUSED_PARAMETER") prior: AdaptationDecision?,
        now: Double?,
    ): SceneResult = GanttScene.scene(model, measurer, theme, control, viewport, policy, now)

    /** [EstimatedSize.of] for [model], before it is fitted to a width: counts only, no text measured. */
    fun estimate(model: GanttModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize = GanttScene.estimate(model, viewport, policy)

    /** The element ids of [model]'s scene, in its element-table order: the tasks (vert markers too), then the sections. */
    fun elementIds(model: GanttModel): List<String> = GanttScene.elementIds(model)

    /** Gantt charts have no direction: the model as it is. */
    @Suppress("UNUSED_PARAMETER")
    fun withDirection(model: GanttModel, direction: FlowDirection): GanttModel = model
}
