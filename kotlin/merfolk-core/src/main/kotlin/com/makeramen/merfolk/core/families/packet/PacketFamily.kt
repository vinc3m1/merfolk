package com.makeramen.merfolk.core

// The packet diagram family's entry points: internal. Port changes line by line to PacketFamily.swift.
//
// Its lexer and parser are PacketParser.kt (Mermaid 12.2.0's Langium grammar and PacketDB's
// populate), its model PacketModel.kt, its layout and scene PacketScene.kt (Mermaid's packet
// renderer). [Families] and [DiagramModel] call only what is below.

internal object PacketFamily : DiagramFamily<PacketModel> {
    override val diagramType: DiagramType = DiagramType.PACKET
    override val corpusName: String = "packet"
    override val mermaidIds: List<String> = listOf("packet")
    override val displayName: String = "Packet diagram"
    override val summaryNouns: List<SummaryNoun> = listOf(SummaryNoun(ElementRole.FIELD, "field", "fields"))
    override val codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(740, 20)

    override fun model(model: DiagramModel): PacketModel? = model as? PacketModel

    override val codes: List<DiagnosticCode> get() = listOf(PacketParser.INVALID_FIELD)

    /** The family's settings: the `packet:` object of the frontmatter `config:` and of directives. */
    override fun configSection(): ConfigSection = PacketConfigSection()

    /** Parses [context]'s source, which Mermaid detects as a packet diagram. */
    override fun parse(context: ParseContext): ParseResult = PacketParser(context).parse()

    /** [Merfolk.scene] for [model]. */
    @Suppress("UNUSED_PARAMETER")
    override fun scene(
        model: PacketModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
        now: Double?,
    ): SceneResult = PacketScene.scene(model, measurer, theme, control, viewport, policy)

    /** [EstimatedSize.of] for [model], before it is fitted to a width: no text measured. */
    override fun estimate(model: PacketModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize = PacketScene.estimate(model, viewport, policy)

    /** The element ids of [model]'s scene, in its element-table order: one per field. */
    fun elementIds(model: PacketModel): List<String> {
        val ids = ArrayList<String>(model.fields.size)
        for (f in model.fields) ids.add(f.elementId)
        return ids
    }

    override fun longLabels(model: PacketModel, labels: LongLabels) {
        for (f in model.fields) labels.check(f.range, f.label)
        labels.check(null, model.title, model.frontmatterTitle)
    }

    override fun derivedColors(resolved: ResolvedColors, base: Palette, dark: Boolean): List<PaletteEntry> =
        PacketScene.derived(resolved, dark)
}
