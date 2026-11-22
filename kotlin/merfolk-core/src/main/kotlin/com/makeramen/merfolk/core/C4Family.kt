package com.makeramen.merfolk.core

// The C4 diagram family's entry points: internal. Port changes line by line to C4Family.swift.
//
// Its lexer and parser are C4Lexer.kt and C4Parser.kt, its database C4Db.kt, its settings
// C4Config.kt, its model C4Model.kt, its layout and scene C4Scene.kt. [Families] and [DiagramModel]
// call only what is below.

internal object C4Family {
    /** The family parses and draws its diagrams. */
    const val SUPPORTED: Boolean = true

    /**
     * A `direction` line: Mermaid's C4 lexer reads `direction TB` (or `BT`, `RL`, `LR`) anywhere in a line
     * as a direction token, which no statement takes (and its database has no setDirection), so Mermaid
     * rejects the source.
     */
    val DIRECTION_STATEMENT: DiagnosticCode get() = DiagnosticCode.family("MF1641")

    /**
     * The family's own diagnostic codes, in registry order. Its range in conformance/diagnostics.md is
     * MF1640-MF1659, MF2640-MF2659, MF3640-MF3659, MF4640-MF4659.
     */
    val CODES: List<DiagnosticCode> get() = listOf(DIRECTION_STATEMENT)

    /** The family's settings: the `c4:` object of the frontmatter `config:` and of directives ([C4ConfigSection]). */
    fun configSection(): ConfigSection = C4ConfigSection()

    /** Parses [context]'s source, which Mermaid detects as a C4 diagram. */
    fun parse(context: ParseContext): ParseResult = C4Parser(context).parse()

    /** [Merfolk.scene] for [model]. */
    @Suppress("UNUSED_PARAMETER")
    fun scene(
        model: C4Model,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
    ): SceneResult = C4Scene.scene(model, measurer, theme, control, viewport, policy)

    /** [EstimatedSize.of] for [model], before it is fitted to a width. */
    fun estimate(model: C4Model, viewport: Viewport, policy: LayoutPolicy): EstimatedSize = C4Scene.estimate(model, viewport, policy)

    /** The element ids of [model]'s scene, in its element-table order. */
    fun elementIds(model: C4Model): List<String> = C4Scene.elementIds(model)
}
