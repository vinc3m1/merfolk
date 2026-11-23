package com.makeramen.merfolk.core

// The radar chart family's entry points: internal. Port changes line by line to RadarFamily.swift.
//
// Its lexer and parser are RadarParser.kt, its model RadarModel.kt, its layout and scene
// RadarScene.kt. [Families] and [DiagramModel] call only what is below.

internal object RadarFamily {
    /** The family parses and draws its diagrams. */
    const val SUPPORTED: Boolean = true

    /**
     * The family's own diagnostic codes, in registry order. Its range in conformance/diagnostics.md is
     * MF1660-MF1679, MF2660-MF2679, MF3660-MF3679, MF4660-MF4679.
     */
    val CODES: List<DiagnosticCode> get() = listOf(RadarParser.MISSING_ENTRY, RadarParser.NO_AXES)

    /** The family's settings: the `radar:` object of the frontmatter `config:` and of `%%{init}%%` directives. */
    fun configSection(): ConfigSection = RadarConfigSection()

    /** Parses [context]'s source, which Mermaid detects as a radar chart. */
    fun parse(context: ParseContext): ParseResult = RadarParser(context).parse()

    /** [Merfolk.scene] for [model]. */
    @Suppress("UNUSED_PARAMETER")
    fun scene(
        model: RadarModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
    ): SceneResult = RadarScene.scene(model, measurer, theme, control, viewport, policy)

    /** [EstimatedSize.of] for [model], before it is fitted to a width. */
    fun estimate(model: RadarModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize = RadarScene.estimate(model, viewport, policy)

    /** The element ids of [model]'s scene, in its element-table order: the axes, then the curves. */
    fun elementIds(model: RadarModel): List<String> {
        val ids = ArrayList<String>()
        for (a in model.axes) ids.add(a.elementId)
        for (c in model.curves) ids.add(c.elementId)
        return ids
    }
}
