package com.makeramen.merfolk.core

// The packet diagram family's entry points: internal. Port changes line by line to PacketFamily.swift.
//
// Its lexer and parser are PacketParser.kt (Mermaid 12.2.0's Langium grammar and PacketDB's
// populate), its model PacketModel.kt, its layout and scene PacketScene.kt (Mermaid's packet
// renderer). [Families] and [DiagramModel] call only what is below.

internal object PacketFamily {
    /** The family parses and draws its diagrams. */
    const val SUPPORTED: Boolean = true

    /**
     * The family's own diagnostic codes, in registry order. Its range in conformance/diagnostics.md is
     * MF1740-MF1759, MF2740-MF2759, MF3740-MF3759, MF4740-MF4759.
     */
    val CODES: List<DiagnosticCode> get() = listOf(PacketParser.INVALID_FIELD)

    /** The family's settings: the `packet:` object of the frontmatter `config:` and of directives. */
    fun configSection(): ConfigSection = PacketConfigSection()

    /** Parses [context]'s source, which Mermaid detects as a packet diagram. */
    fun parse(context: ParseContext): ParseResult = PacketParser(context).parse()

    /** [Merfolk.scene] for [model]. */
    @Suppress("UNUSED_PARAMETER")
    fun scene(
        model: PacketModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
    ): SceneResult = PacketScene.scene(model, measurer, theme, control, viewport, policy)

    /** [EstimatedSize.of] for [model], before it is fitted to a width: no text measured. */
    fun estimate(model: PacketModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize = PacketScene.estimate(model, viewport, policy)

    /** The element ids of [model]'s scene, in its element-table order: one per field. */
    fun elementIds(model: PacketModel): List<String> {
        val ids = ArrayList<String>(model.fields.size)
        for (f in model.fields) ids.add(f.elementId)
        return ids
    }
}
