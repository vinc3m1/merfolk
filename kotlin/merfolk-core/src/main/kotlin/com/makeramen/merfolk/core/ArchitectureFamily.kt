package com.makeramen.merfolk.core

// The architecture diagram family's entry points: internal. Port changes line by line to
// ArchitectureFamily.swift.
//
// Its lexer and parser are ArchitectureParser.kt (Mermaid 12.2.0's Langium grammar and
// ArchitectureDB's checks), its model ArchitectureModel.kt, its grid placement ArchitectureLayout.kt
// (Pele's), its geometry and scene ArchitectureScene.kt, its built-in icons ArchitectureIcons.kt.
// [Families] and [DiagramModel] call only what is below.

internal object ArchitectureFamily {
    /** The family parses and draws its diagrams. */
    const val SUPPORTED: Boolean = true

    /**
     * The family's own diagnostic codes, in registry order. Its range in conformance/diagnostics.md is
     * MF1740-MF1759, MF2740-MF2759, MF3740-MF3759, MF4740-MF4759.
     */
    val CODES: List<DiagnosticCode>
        get() = listOf(ArchitectureParser.INVALID_ID, ArchitectureParser.INVALID_EDGE, ArchitectureParser.INVALID_ALIGNMENT)

    /** The family's settings: the `architecture:` object of the frontmatter `config:` and of directives. */
    fun configSection(): ConfigSection = ArchitectureConfigSection()

    /** Parses [context]'s source, which Mermaid detects as an architecture diagram. */
    fun parse(context: ParseContext): ParseResult = ArchitectureParser(context).parse()

    /** [Merfolk.scene] for [model]. */
    fun scene(
        model: ArchitectureModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
    ): SceneResult = ArchitectureScene.scene(model, measurer, theme, control, viewport, policy, prior)

    /** [EstimatedSize.of] for [model], before it is fitted to a width: no text measured. */
    fun estimate(model: ArchitectureModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize =
        ArchitectureScene.estimate(model, viewport, policy)

    /** The element ids of [model]'s scene, in its element-table order: the nodes, the edges, then the groups. */
    fun elementIds(model: ArchitectureModel): List<String> {
        val ids = ArrayList<String>(model.nodes.size + model.edges.size + model.groups.size)
        for (n in model.nodes) ids.add(n.elementId)
        for (e in model.edges) ids.add(e.elementId)
        for (g in model.groups) ids.add(g.elementId)
        return ids
    }
}
