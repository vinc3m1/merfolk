package com.makeramen.merfolk.core

// The user journey family's entry points: internal. Port changes line by line to JourneyFamily.swift.
//
// Its parser is JourneyParser.kt, its model JourneyModel.kt, its layout and scene JourneyScene.kt.
// [Families] and [DiagramModel] call only what is below.

internal object JourneyFamily : DiagramFamily<JourneyModel> {
    override val diagramType: DiagramType = DiagramType.JOURNEY
    override val corpusName: String = "journey"
    override val mermaidIds: List<String> = listOf("journey")
    override val displayName: String = "User journey"
    override val summaryNouns: List<SummaryNoun> = listOf(
        SummaryNoun(ElementRole.TASK, "task", "tasks"),
        SummaryNoun(ElementRole.SECTION, "section", "sections"),
    )
    override val codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(620, 20)

    override fun model(model: DiagramModel): JourneyModel? = model as? JourneyModel

    override val codes: List<DiagnosticCode> get() = emptyList()

    /**
     * The family's settings: the `journey:` object of the frontmatter `config:` and of directives,
     * where Mermaid moves a directive's top-level `config`. merfolk reads none of them yet (`MF2008`).
     */
    override fun configSection(): ConfigSection = IgnoredConfigSection("journey", "journey")

    /** Parses [context]'s source, which Mermaid detects as a user journey. */
    override fun parse(context: ParseContext): ParseResult = JourneyParser(context).parse()

    /** [Merfolk.scene] for [model]. */
    @Suppress("UNUSED_PARAMETER")
    override fun scene(
        model: JourneyModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
        now: Double?,
    ): SceneResult = JourneyScene.scene(model, measurer, theme, control, viewport, policy)

    /** [EstimatedSize.of] for [model], before it is fitted to a width: counts only, no text measured. */
    @Suppress("UNUSED_PARAMETER")
    override fun estimate(model: JourneyModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize = JourneyScene.estimate(model, viewport, policy)

    /**
     * The element ids of [model]'s scene as authored, in its element-table order: the tasks, the
     * actors of the legend, then a section box for each run of tasks of one section (`section:` and
     * the run's number; tasks before the first section have none).
     */
    fun elementIds(model: JourneyModel): List<String> {
        val ids = ArrayList<String>()
        for (t in model.tasks) ids.add(t.elementId)
        for (a in model.actors) if (JourneyScene.inLegend(a)) ids.add("actor:$a")
        var last = ""
        var number = 0
        for (i in model.tasks.indices) {
            val s = model.tasks[i].section
            if (i > 0 && s == model.tasks[i - 1].section) continue
            if (s != last) {
                ids.add("section:$number")
                number++
                last = s
            }
        }
        return ids
    }

    override fun longLabels(model: JourneyModel, labels: LongLabels) {
        for (t in model.tasks) labels.check(t.range, t.name, *t.people.toTypedArray())
        labels.check(null, *model.sections.toTypedArray())
        labels.check(null, model.title, model.frontmatterTitle)
    }
}
