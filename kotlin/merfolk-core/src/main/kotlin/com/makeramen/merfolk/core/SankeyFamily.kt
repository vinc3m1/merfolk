package com.makeramen.merfolk.core

// The Sankey diagram family's entry points: internal. Port changes line by line to SankeyFamily.swift.
//
// Its parser is SankeyParser.kt, its model SankeyModel.kt, its layout SankeyLayout.kt (d3-sankey) and
// its scene SankeyScene.kt. [Families] and [DiagramModel] call only what is below.

internal object SankeyFamily : DiagramFamily<SankeyModel> {
    override val diagramType: DiagramType = DiagramType.SANKEY
    override val corpusName: String = "sankey"
    override val mermaidIds: List<String> = listOf("sankey")
    override val displayName: String = "Sankey diagram"
    override val summaryNouns: List<SummaryNoun> = listOf(
        SummaryNoun(ElementRole.NODE, "node", "nodes"),
        SummaryNoun(ElementRole.LINK, "flow", "flows"),
    )
    override val codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(680, 20)

    override fun model(model: DiagramModel): SankeyModel? = model as? SankeyModel

    override val codes: List<DiagnosticCode> get() = listOf(SankeyScene.CIRCULAR_LINK)

    /** The family's settings: the `sankey:` object of the frontmatter `config:` and of directives. */
    override fun configSection(): ConfigSection = SankeyConfigSection()

    /** Parses [context]'s source, which Mermaid detects as a Sankey diagram. */
    override fun parse(context: ParseContext): ParseResult = SankeyParser(context).parse()

    /** [Merfolk.scene] for [model]. */
    @Suppress("UNUSED_PARAMETER")
    override fun scene(
        model: SankeyModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
        now: Double?,
    ): SceneResult = SankeyScene.scene(model, measurer, theme, control, viewport, policy)

    /** [EstimatedSize.of] for [model], before it is fitted to a width. */
    override fun estimate(model: SankeyModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize = SankeyScene.estimate(model, viewport, policy)

    /** The element ids of [model]'s scene, in its element-table order: the nodes, then the links drawn. */
    fun elementIds(model: SankeyModel): List<String> {
        val ids = ArrayList<String>(model.nodes.size + model.links.size)
        for (node in model.nodes) ids.add(node.elementId)
        val kept = SankeyScene.keptLinks(model, Control()) ?: return ids
        for (k in model.links.indices) if (kept[k]) ids.add(model.links[k].elementId)
        return ids
    }

    override fun longLabels(model: SankeyModel, labels: LongLabels) {
        for (n in model.nodes) labels.check(n.range, n.id)
        labels.check(null, model.frontmatterTitle)
    }

    override fun derivedColors(resolved: ResolvedColors, base: Palette, dark: Boolean): List<PaletteEntry> =
        SankeyScene.derived(resolved, base)
}
