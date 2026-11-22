package com.makeramen.merfolk.core

// The Sankey diagram family's entry points: internal. Port changes line by line to SankeyFamily.swift.
//
// Its parser is SankeyParser.kt, its model SankeyModel.kt, its layout SankeyLayout.kt (d3-sankey) and
// its scene SankeyScene.kt. [Families] and [DiagramModel] call only what is below.

internal object SankeyFamily {
    /** The family parses and draws its diagrams. */
    const val SUPPORTED: Boolean = true

    /**
     * The family's own diagnostic codes, in registry order. Its range in conformance/diagnostics.md is
     * MF1680-MF1699, MF2680-MF2699, MF3680-MF3699, MF4680-MF4699.
     */
    val CODES: List<DiagnosticCode> get() = listOf(SankeyScene.CIRCULAR_LINK)

    /** The family's settings: the `sankey:` object of the frontmatter `config:` and of directives. */
    fun configSection(): ConfigSection = SankeyConfigSection()

    /** Parses [context]'s source, which Mermaid detects as a Sankey diagram. */
    fun parse(context: ParseContext): ParseResult = SankeyParser(context).parse()

    /** [Merfolk.scene] for [model]. */
    @Suppress("UNUSED_PARAMETER")
    fun scene(
        model: SankeyModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
    ): SceneResult = SankeyScene.scene(model, measurer, theme, control, viewport, policy)

    /** [EstimatedSize.of] for [model], before it is fitted to a width. */
    fun estimate(model: SankeyModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize = SankeyScene.estimate(model, viewport, policy)

    /** The element ids of [model]'s scene, in its element-table order: the nodes, then the links drawn. */
    fun elementIds(model: SankeyModel): List<String> {
        val ids = ArrayList<String>(model.nodes.size + model.links.size)
        for (node in model.nodes) ids.add(node.elementId)
        val kept = SankeyScene.keptLinks(model, Control()) ?: return ids
        for (k in model.links.indices) if (kept[k]) ids.add(model.links[k].elementId)
        return ids
    }
}
