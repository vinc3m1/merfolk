package com.makeramen.merfolk.core

// The state diagram family's entry points: internal. Port changes line by line to StateFamily.swift.
//
// The parser is StateLexer.kt and StateParser.kt (Mermaid 12.2.0's stateDiagram.jison and StateDB),
// the model StateModel.kt, the layout StateLayout.kt (Pele's state renderer on the compound layout)
// and the scene StateScene.kt. [Families] and [DiagramModel] call only what is below.

internal object StateFamily {
    // Getters, not fields: DiagnosticCode.ALL reads CODES while it initializes, which may be during this
    // object's own initialization.

    /** `MF1201`: Mermaid's lexer throws on a composite state whose name has a space (`state a b {`). */
    val STATE_NAME_NOT_ONE_WORD: DiagnosticCode get() = DiagnosticCode.family("MF1201")

    /** `MF1202`: a composite state with descriptions besides its label, which Mermaid's StateDB throws on. */
    val GROUP_DESCRIPTION: DiagnosticCode get() = DiagnosticCode.family("MF1202")

    /**
     * True once the family parses its diagrams. Until then its parser is the stub below, and the
     * conformance runners count its oracle fixtures as `unsupported-family`. Set it when the family lands.
     */
    const val SUPPORTED: Boolean = true

    /**
     * The family's own diagnostic codes, in registry order: they join [DiagnosticCode.ALL]. Its range
     * in conformance/diagnostics.md is MF1200-MF1299, MF2200-MF2299, MF3200-MF3299, MF4200-MF4299.
     */
    val CODES: List<DiagnosticCode> get() = listOf(STATE_NAME_NOT_ONE_WORD, GROUP_DESCRIPTION)

    /**
     * The family's settings: the `state:` object of the frontmatter `config:` and of directives.
     * Mermaid moves a directive's top-level `config` to `stateDiagram`.
     */
    fun configSection(): ConfigSection = IgnoredConfigSection("state", "stateDiagram")

    /**
     * Parses [context]'s source, which Mermaid detects as a state diagram ([ParseContext.detected]
     * has the header word). Strict mode must accept and reject as Mermaid 12.2.0 does; lenient mode
     * skips bad statements with a warning.
     */
    fun parse(context: ParseContext): ParseResult = StateParser(context).parse()

    /** [Merfolk.scene] for [model]: measure, lay out and build the scene, or say why not. */
    @Suppress("UNUSED_PARAMETER")
    fun scene(
        model: StateModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
    ): SceneResult = Families.notDrawnYet("State diagrams")

    /** [EstimatedSize.of] for [model], before it is fitted to a width: counts only, no text measured. */
    @Suppress("UNUSED_PARAMETER")
    fun estimate(model: StateModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize = EstimatedSize.ZERO

    /** [model] drawn in [direction], for the streaming session's direction hold. */
    @Suppress("UNUSED_PARAMETER")
    fun withDirection(model: StateModel, direction: FlowDirection): StateModel = model
}
