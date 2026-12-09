package com.makeramen.merfolk.core

// The treemap family's entry points: internal. Port changes line by line to TreemapFamily.swift.
//
// Its lexer and parser are TreemapParser.kt (Mermaid 12.2.0's Langium grammar and TreeMapDB's
// populate), its model TreemapModel.kt, its layout TreemapLayout.kt (d3-hierarchy's squarified
// treemap) and its scene TreemapScene.kt (Mermaid's treemap renderer; values written with d3-format,
// D3Format.kt). [Families] and [DiagramModel] call only what is below.

internal object TreemapFamily : DiagramFamily<TreemapModel> {
    override val diagramType: DiagramType = DiagramType.TREEMAP
    override val corpusName: String = "treemap"
    override val mermaidIds: List<String> = listOf("treemap")
    override val displayName: String = "Treemap"

    /** A leaf's role: the id's first part, as for any element merfolk has no constant for. */
    private val LEAF = ElementRole("leaf")

    override val summaryNouns: List<SummaryNoun> = listOf(
        SummaryNoun(ElementRole.SECTION, "section", "sections"),
        SummaryNoun(LEAF, "leaf", "leaves"),
    )
    override val codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(840, 20)

    override fun model(model: DiagramModel): TreemapModel? = model as? TreemapModel

    override val codes: List<DiagnosticCode> get() = listOf(TreemapParser.TRAILING_WHITE_SPACE, TreemapParser.CLASS_DEF_SPANS_LINES)

    /** The family's settings: the `treemap:` object of the frontmatter `config:` and of directives. */
    override fun configSection(): ConfigSection = TreemapConfigSection()

    /**
     * Parses [context]'s source, which Mermaid detects as a treemap. Strict mode accepts and rejects as
     * Mermaid 12.2.0 does; lenient mode skips bad statements with a warning.
     */
    override fun parse(context: ParseContext): ParseResult = TreemapParser(context).parse()

    /**
     * [Merfolk.scene] for [model]. Under [LayoutPolicy.ADAPTIVE], a treemap that does not fit [viewport]
     * at readable size is laid out as wide as the width class allows and taller.
     */
    @Suppress("UNUSED_PARAMETER")
    override fun scene(
        model: TreemapModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
        now: Double?,
    ): SceneResult = TreemapScene.scene(model, measurer, theme, control, viewport, policy)

    /** [EstimatedSize.of] for [model], before it is fitted to a width: no text measured. */
    override fun estimate(model: TreemapModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize = TreemapScene.estimate(model, viewport, policy)

    /** The element ids of [model]'s scene, in its element-table order: one per item, in source order. */
    fun elementIds(model: TreemapModel): List<String> {
        val ids = ArrayList<String>(model.nodes.size)
        for (node in model.nodes) ids.add(node.elementId)
        return ids
    }

    override fun longLabels(model: TreemapModel, labels: LongLabels) {
        for (node in model.nodes) labels.check(node.range, node.name)
        labels.check(null, model.title, model.frontmatterTitle)
    }

    override fun derivedColors(resolved: ResolvedColors, base: Palette, dark: Boolean): List<PaletteEntry> =
        TreemapScene.derived(resolved, base)
}
