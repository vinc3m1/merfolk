package com.makeramen.merfolk.core

// The info diagram family's entry points: internal. Port changes line by line to InfoFamily.swift.
//
// The parser is InfoParser.kt (Mermaid 12.2.0's Langium grammar), the model InfoModel.kt, the scene
// InfoScene.kt (Mermaid's infoRenderer.ts). [Families] and [DiagramModel] call only what is below.

internal object InfoFamily : DiagramFamily<InfoModel> {
    override val diagramType: DiagramType = DiagramType.INFO
    override val corpusName: String = "info"
    override val mermaidIds: List<String> = listOf("info")
    override val displayName: String = "Info diagram"
    override val summaryNouns: List<SummaryNoun> = emptyList()
    override val codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(820, 20)

    override fun model(model: DiagramModel): InfoModel? = model as? InfoModel

    /** None: every problem an info diagram can have is a shared one. */
    override val codes: List<DiagnosticCode> = emptyList()

    /** Mermaid has no info settings: every key of an `info:` object is ignored, with an `MF2008`. */
    override fun configSection(): ConfigSection = IgnoredConfigSection("info", "info")

    /**
     * Parses [context]'s source, which Mermaid detects as an info diagram. Strict mode accepts and
     * rejects as Mermaid 12.2.0 does; lenient mode skips bad statements with a warning.
     */
    override fun parse(context: ParseContext): ParseResult = InfoParser(context).parse()

    /** [Merfolk.scene] for [model]: measure, lay out and build the scene, or say why not. */
    @Suppress("UNUSED_PARAMETER")
    override fun scene(
        model: InfoModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
        now: Double?,
    ): SceneResult = InfoScene.scene(model, measurer, theme, control, viewport, policy)

    /** [EstimatedSize.of] for [model], before it is fitted to a width: counts only, no text measured. */
    override fun estimate(model: InfoModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize = InfoScene.estimate(model, viewport, policy)

    /** The element ids of [model]'s scene, in its element-table order: the version text. */
    fun elementIds(model: InfoModel): List<String> = listOf(model.elementId)

    /** The version is never long; the title and accessibility title are not drawn, so none is checked. */
    override fun longLabels(model: InfoModel, labels: LongLabels) {}
}
