package com.makeramen.merfolk.core

// The class diagram family's entry points: internal. Port changes line by line to ClassFamily.swift.
//
// [Families] and [DiagramModel] call only what is below; keep the signatures. The family itself is
// in Class*.kt: the lexer and parser (ClassLexer.kt, ClassParser.kt, on [ParseContext] and
// [MermaidLexing]), the model (ClassModel.kt), member and entity text (ClassText.kt,
// ClassEntityText.kt), and the layout, scene and size guess (ClassScene.kt, with [SceneMarkers] and
// [SceneText]). Its config section is in ClassParser.kt, and its diagnostic codes are listed here.

internal object ClassFamily {
    /**
     * The family parses its diagrams: the conformance runners compare its oracle fixtures with
     * Mermaid's database instead of counting them as `unsupported-family`.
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
    fun scene(
        model: ClassModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
    ): SceneResult = ClassScene.scene(model, measurer, theme, control, viewport, policy, prior)

    /** [EstimatedSize.of] for [model], before it is fitted to a width: counts only, no text measured. */
    fun estimate(model: ClassModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize = ClassScene.estimate(model, viewport, policy)

    /** [model] drawn in [direction], for the streaming session's direction hold. */
    fun withDirection(model: ClassModel, direction: FlowDirection): ClassModel = model.withDirection(direction)
}
