package com.makeramen.merfolk.core

// The pie chart family's entry points: internal. Port changes line by line to PieFamily.swift.
//
// The parser is PieParser.kt (Mermaid 12.2.0's Langium grammar and PieDB), the model PieModel.kt,
// the scene PieScene.kt (Mermaid's pieRenderer.ts, with slice arcs drawn without trigonometry).
// [Families] and [DiagramModel] call only what is below.

internal object PieFamily : DiagramFamily<PieModel> {
    override val diagramType: DiagramType = DiagramType.PIE
    override val corpusName: String = "pie"
    override val mermaidIds: List<String> = listOf("pie")
    override val displayName: String = "Pie chart"
    override val nodeRole: ElementRole = ElementRole.SLICE
    override val summaryNouns: List<SummaryNoun> = listOf(SummaryNoun(ElementRole.SLICE, "slice", "slices"))
    override val codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(500, 20)

    override fun model(model: DiagramModel): PieModel? = model as? PieModel

    override val codes: List<DiagnosticCode> = listOf(PieParser.NEGATIVE_VALUE)

    /** The family's settings: the `pie:` object of the frontmatter `config:` and of directives. */
    override fun configSection(): ConfigSection = PieConfigSection()

    /**
     * Parses [context]'s source, which Mermaid detects as a pie chart. Strict mode accepts and rejects
     * as Mermaid 12.2.0 does; lenient mode skips bad statements with a warning.
     */
    override fun parse(context: ParseContext): ParseResult = PieParser(context).parse()

    /** [Merfolk.scene] for [model]: measure, lay out and build the scene, or say why not. */
    @Suppress("UNUSED_PARAMETER")
    override fun scene(
        model: PieModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
        now: Double?,
    ): SceneResult = PieScene.scene(model, measurer, theme, control, viewport, policy)

    /** [EstimatedSize.of] for [model], before it is fitted to a width: counts only, no text measured. */
    override fun estimate(model: PieModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize = PieScene.estimate(model, viewport, policy)

    /** The element ids of [model]'s scene, in its element-table order: one per section. */
    fun elementIds(model: PieModel): List<String> {
        val ids = ArrayList<String>(model.sections.size)
        for (s in model.sections) ids.add(s.elementId)
        return ids
    }

    override fun longLabels(model: PieModel, labels: LongLabels) {
        for (s in model.sections) labels.check(s.range, s.label)
        labels.check(null, model.title, model.frontmatterTitle)
    }

    override fun derivedColors(resolved: ResolvedColors, base: Palette, dark: Boolean): List<PaletteEntry> =
        PieScene.derived(resolved, base)
}
