package com.makeramen.merfolk.core

// The Gantt chart family's entry points: internal. Port changes line by line to GanttFamily.swift.
//
// The lexer is GanttLexer.kt, the parser GanttParser.kt, the model GanttModel.kt, the settings
// GanttConfig.kt, the dates GanttDates.kt, the scheduling GanttSchedule.kt (Mermaid's getTasks), the
// time axis GanttAxis.kt (d3's ticks and time format), the layout GanttLayout.kt and the scene
// GanttScene.kt. [Families] and [DiagramModel] call only what is below.

internal object GanttFamily : DiagramFamily<GanttModel> {
    override val diagramType: DiagramType = DiagramType.GANTT
    override val corpusName: String = "gantt"
    override val mermaidIds: List<String> = listOf("gantt")
    override val displayName: String = "Gantt chart"
    override val summaryNouns: List<SummaryNoun> = listOf(
        SummaryNoun(ElementRole.TASK, "task", "tasks"),
        SummaryNoun(ElementRole.SECTION, "section", "sections"),
    )
    override val codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(520, 20)

    override fun model(model: DiagramModel): GanttModel? = model as? GanttModel

    override val codes: List<DiagnosticCode> get() = GanttParser.CODES + GanttScene.CODES

    /** The `gantt:` settings of the frontmatter `config:` and of directives. */
    override fun configSection(): ConfigSection = GanttConfigSection()

    /** Parses [context]'s source, which Mermaid detects as a Gantt chart. */
    override fun parse(context: ParseContext): ParseResult = GanttParser(context).parse()

    /** [Merfolk.scene] for [model]: schedule, lay out and build the scene, or say why not. */
    override fun scene(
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
    override fun estimate(model: GanttModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize = GanttScene.estimate(model, viewport, policy)

    /** The element ids of [model]'s scene, in its element-table order: the tasks (vert markers too), then the sections. */
    fun elementIds(model: GanttModel): List<String> = GanttScene.elementIds(model)

    /** Gantt charts have no direction: the model as it is. */
    @Suppress("UNUSED_PARAMETER")
    override fun withDirection(model: GanttModel, direction: FlowDirection): GanttModel = model

    override fun longLabels(model: GanttModel, labels: LongLabels) {
        for (t in model.tasks) labels.check(t.range, t.label)
        labels.check(null, *model.sections.toTypedArray())
        labels.check(null, model.title, model.diagramTitle)
    }

    override fun derivedColors(resolved: ResolvedColors, base: Palette, dark: Boolean): List<PaletteEntry> =
        GanttScene.derived(resolved)
}
