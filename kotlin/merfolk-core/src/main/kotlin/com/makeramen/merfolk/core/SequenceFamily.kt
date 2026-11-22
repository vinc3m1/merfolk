package com.makeramen.merfolk.core

// The sequence diagram family's entry points: internal. Port changes line by line to SequenceFamily.swift.
//
// The parser is SequenceParser.kt (over SequenceLexer.kt), the model SequenceModel.kt, the settings
// SequenceConfig.kt, the layout SequenceLayout.kt (Mermaid's sequenceRenderer maths) and the scene
// SequenceScene.kt; SequenceTranscript.kt is the transcript a host can ask for instead.
// [Families] and [DiagramModel] call only what is below.

internal object SequenceFamily {
    /** The family parses and draws its diagrams. */
    const val SUPPORTED: Boolean = true

    /** The family's own diagnostic codes (conformance/diagnostics.md, "Sequence diagrams"). */
    val CODES: List<DiagnosticCode> = SequenceParser.CODES

    /** The `sequence:` settings of the frontmatter `config:` and of directives. */
    fun configSection(): ConfigSection = SequenceConfigSection()

    /** Parses [context]'s source, which Mermaid detects as a sequence diagram. */
    fun parse(context: ParseContext): ParseResult = SequenceParser(context).parse()

    /** [Merfolk.scene] for [model]: measure, lay out and build the scene. */
    @Suppress("UNUSED_PARAMETER")
    fun scene(
        model: SequenceModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
    ): SceneResult = Families.notDrawnYet("Sequence diagrams")

    /** [EstimatedSize.of] for [model], before it is fitted to a width: counts only, no text measured. */
    @Suppress("UNUSED_PARAMETER")
    fun estimate(model: SequenceModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize = EstimatedSize.ZERO

    /** Sequence diagrams have no direction: the model as it is. */
    @Suppress("UNUSED_PARAMETER")
    fun withDirection(model: SequenceModel, direction: FlowDirection): SequenceModel = model
}
