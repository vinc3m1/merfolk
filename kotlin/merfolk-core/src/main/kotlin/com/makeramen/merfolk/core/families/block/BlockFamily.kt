package com.makeramen.merfolk.core

// The block diagram family's entry points: internal. Port changes line by line to BlockFamily.swift.
//
// Its lexer and parser are BlockLexer.kt and BlockParser.kt, its model BlockModel.kt, its shapes
// BlockShapes.kt, its layout BlockLayout.kt and its scene BlockScene.kt. [Families] and
// [DiagramModel] call only what is below.

internal object BlockFamily : DiagramFamily<BlockModel> {
    override val diagramType: DiagramType = DiagramType.BLOCK
    override val corpusName: String = "block"
    override val mermaidIds: List<String> = listOf("block")
    override val displayName: String = "Block diagram"
    override val summaryNouns: List<SummaryNoun> = listOf(
        SummaryNoun(ElementRole.BLOCK, "block", "blocks"),
        SummaryNoun(ElementRole.EDGE, "connection", "connections"),
    )
    override val codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(700, 20)

    override fun model(model: DiagramModel): BlockModel? = model as? BlockModel

    /**
     * A `style` statement for a block Mermaid's database does not hold yet (not declared before it, or
     * a list of ids, which Mermaid looks up as one): Mermaid's addStyle2Node throws a TypeError, so
     * Mermaid rejects the source. Lenient mode skips the statement.
     */
    val STYLE_UNKNOWN_BLOCK: DiagnosticCode get() = DiagnosticCode.family("MF1701")

    /**
     * Something Mermaid parses but its renderer cannot draw, which merfolk draws its own way: `columns 0`
     * (laid out as `columns auto`), a link to or from a diamond (Mermaid's diamond has no edge clipping
     * for block diagrams). A warning in both modes.
     */
    val NOT_DRAWN_BY_MERMAID: DiagnosticCode get() = DiagnosticCode.family("MF2701")

    override val codes: List<DiagnosticCode> get() = listOf(STYLE_UNKNOWN_BLOCK, NOT_DRAWN_BY_MERMAID)

    /**
     * The family's settings: the `block:` object of the frontmatter `config:` and of directives, where
     * Mermaid moves a directive's top-level `config`. merfolk reads `padding`.
     */
    override fun configSection(): ConfigSection = BlockConfigSection()

    /** Parses [context]'s source, which Mermaid detects as a block diagram. */
    override fun parse(context: ParseContext): ParseResult = BlockParser(context).parse()

    /** [Merfolk.scene] for [model]. */
    @Suppress("UNUSED_PARAMETER")
    override fun scene(
        model: BlockModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
        now: Double?,
    ): SceneResult = BlockScene.scene(model, measurer, theme, control, viewport, policy)

    /** [EstimatedSize.of] for [model], before it is fitted to a width. */
    override fun estimate(model: BlockModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize = BlockScene.estimate(model, viewport, policy)

    /** The element ids of [model]'s scene, in its element-table order (the drawn blocks, then the drawn edges). */
    fun elementIds(model: BlockModel): List<String> = BlockScene.elementIds(model)

    override fun longLabels(model: BlockModel, labels: LongLabels) {
        for (n in model.nodes) labels.check(n.range, n.label)
        for (e in model.edges) labels.check(e.range, e.label)
        labels.check(null, model.frontmatterTitle)
    }
}
