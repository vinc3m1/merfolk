package com.makeramen.merfolk.core

// The C4 diagram family's entry points: internal. Port changes line by line to C4Family.swift.
//
// Its lexer and parser are C4Lexer.kt and C4Parser.kt, its database C4Db.kt, its settings
// C4Config.kt, its model C4Model.kt, its layout and scene C4Scene.kt. [Families] and [DiagramModel]
// call only what is below.

internal object C4Family : DiagramFamily<C4Model> {
    override val diagramType: DiagramType = DiagramType.C4
    override val corpusName: String = "c4"
    override val mermaidIds: List<String> = listOf("c4")
    override val displayName: String = "C4 diagram"
    override val summaryNouns: List<SummaryNoun> = listOf(
        SummaryNoun(ElementRole.ELEMENT, "element", "elements"),
        SummaryNoun(ElementRole.REL, "relationship", "relationships"),
        SummaryNoun(ElementRole.BOUNDARY, "boundary", "boundaries"),
    )
    override val codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(800, 20)

    override fun model(model: DiagramModel): C4Model? = model as? C4Model

    /**
     * A `direction` line: Mermaid's C4 lexer reads `direction TB` (or `BT`, `RL`, `LR`) anywhere in a line
     * as a direction token, which no statement takes (and its database has no setDirection), so Mermaid
     * rejects the source.
     */
    val DIRECTION_STATEMENT: DiagnosticCode get() = DiagnosticCode.family("MF1801")

    override val codes: List<DiagnosticCode> get() = listOf(DIRECTION_STATEMENT)

    /** The family's settings: the `c4:` object of the frontmatter `config:` and of directives ([C4ConfigSection]). */
    override fun configSection(): ConfigSection = C4ConfigSection()

    /** Parses [context]'s source, which Mermaid detects as a C4 diagram. */
    override fun parse(context: ParseContext): ParseResult = C4Parser(context).parse()

    /** [Merfolk.scene] for [model]. */
    @Suppress("UNUSED_PARAMETER")
    override fun scene(
        model: C4Model,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
        now: Double?,
    ): SceneResult = C4Scene.scene(model, measurer, theme, control, viewport, policy)

    /** [EstimatedSize.of] for [model], before it is fitted to a width. */
    override fun estimate(model: C4Model, viewport: Viewport, policy: LayoutPolicy): EstimatedSize = C4Scene.estimate(model, viewport, policy)

    /** The element ids of [model]'s scene, in its element-table order. */
    fun elementIds(model: C4Model): List<String> = C4Scene.elementIds(model)

    override fun longLabels(model: C4Model, labels: LongLabels) {
        for (e in model.elements) labels.check(e.range, *texts(e))
        for (b in model.boundaries) labels.check(b.range, *texts(b))
        for (r in model.rels) labels.check(r.range, *texts(r))
        labels.check(null, model.title, model.frontmatterTitle)
    }

    private fun texts(r: C4Record): Array<String?> = Array(r.fields.size) { r.fields[it].value.text }

    override fun derivedColors(resolved: ResolvedColors, base: Palette, dark: Boolean): List<PaletteEntry> =
        C4Scene.derived(resolved, dark)
}
