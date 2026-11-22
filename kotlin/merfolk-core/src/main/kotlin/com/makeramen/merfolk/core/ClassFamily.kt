package com.makeramen.merfolk.core

// The class diagram family's entry points: internal. A stub until the family lands
// (milestone 5). Port changes line by line to ClassFamily.swift.
//
// Extension point: the class family's code goes here and in new files of its own (Class*.kt):
// its parser (on [ParseContext] and [MermaidLexing]), its model (ClassModel.kt), its scene (with
// [SceneMarkers] and [SceneText]), its size guess, its config section and its diagnostic codes.
// [Families] and [DiagramModel] call only what is below; keep the signatures.

internal object ClassFamily {
    /**
     * True once the family parses its diagrams. Until then its parser is the stub below, and the
     * conformance runners count its oracle fixtures as `unsupported-family`. Set it when the family lands.
     */
    const val SUPPORTED: Boolean = true

    /**
     * The family's own diagnostic codes, in registry order: they join [DiagnosticCode.ALL]. Its range
     * in conformance/diagnostics.md is MF1300-MF1399, MF2300-MF2399, MF3300-MF3399, MF4300-MF4399.
     */
    val CODES: List<DiagnosticCode>
        get() = listOf(ClassParser.CLASS_NOT_DECLARED, ClassParser.INVALID_METHOD)

    /**
     * The family's settings: the `class:` object of the frontmatter `config:` and of directives.
     * Mermaid moves a directive's top-level `config` to `classDiagram`.
     */
    fun configSection(): ConfigSection = ClassConfigSection()

    /**
     * Parses [context]'s source, which Mermaid detects as a class diagram ([ParseContext.detected]
     * has the header word). Strict mode must accept and reject as Mermaid 12.2.0 does; lenient mode
     * skips bad statements with a warning.
     */
    fun parse(context: ParseContext): ParseResult = ClassParser(context).parse()

    /** [Merfolk.scene] for [model]: measure, lay out and build the scene, or say why not. */
    @Suppress("UNUSED_PARAMETER")
    fun scene(
        model: ClassModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
    ): SceneResult = Families.notDrawnYet("Class diagrams")

    /** [EstimatedSize.of] for [model], before it is fitted to a width: counts only, no text measured. */
    @Suppress("UNUSED_PARAMETER")
    fun estimate(model: ClassModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize = EstimatedSize.ZERO

    /** [model] drawn in [direction], for the streaming session's direction hold. */
    fun withDirection(model: ClassModel, direction: FlowDirection): ClassModel = model.withDirection(direction)
}
