package com.makeramen.merfolk.core

// The radar chart family's entry points: internal. Port changes line by line to RadarFamily.swift.
//
// Its lexer and parser are RadarParser.kt, its model RadarModel.kt, its layout and scene
// RadarScene.kt. [Families] and [DiagramModel] call only what is below.

internal object RadarFamily : DiagramFamily<RadarModel> {
    override val diagramType: DiagramType = DiagramType.RADAR
    override val corpusName: String = "radar"
    override val mermaidIds: List<String> = listOf("radar")
    override val displayName: String = "Radar chart"
    override val summaryNouns: List<SummaryNoun> = listOf(
        SummaryNoun(ElementRole.AXIS, "axis", "axes"),
        SummaryNoun(ElementRole.CURVE, "curve", "curves"),
    )
    override val codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(660, 20)

    override fun model(model: DiagramModel): RadarModel? = model as? RadarModel

    override val codes: List<DiagnosticCode> get() = listOf(RadarParser.MISSING_ENTRY, RadarParser.NO_AXES)

    /** The family's settings: the `radar:` object of the frontmatter `config:` and of `%%{init}%%` directives. */
    override fun configSection(): ConfigSection = RadarConfigSection()

    /** Parses [context]'s source, which Mermaid detects as a radar chart. */
    override fun parse(context: ParseContext): ParseResult = RadarParser(context).parse()

    /** [Merfolk.scene] for [model]. */
    @Suppress("UNUSED_PARAMETER")
    override fun scene(
        model: RadarModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
        now: Double?,
    ): SceneResult = RadarScene.scene(model, measurer, theme, control, viewport, policy)

    /** [EstimatedSize.of] for [model], before it is fitted to a width. */
    override fun estimate(model: RadarModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize = RadarScene.estimate(model, viewport, policy)

    /** The element ids of [model]'s scene, in its element-table order: the axes, then the curves. */
    fun elementIds(model: RadarModel): List<String> {
        val ids = ArrayList<String>()
        for (a in model.axes) ids.add(a.elementId)
        for (c in model.curves) ids.add(c.elementId)
        return ids
    }

    override fun longLabels(model: RadarModel, labels: LongLabels) {
        for (a in model.axes) labels.check(a.range, a.label)
        for (c in model.curves) labels.check(c.range, c.label)
        labels.check(null, model.title, model.frontmatterTitle)
    }

    override fun derivedColors(resolved: ResolvedColors, base: Palette, dark: Boolean): List<PaletteEntry> =
        RadarScene.derived(resolved, base)
}
