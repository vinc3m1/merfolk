package com.makeramen.merfolk.core

// The requirement diagram family's entry points: internal. Port changes line by line to
// RequirementFamily.swift.
//
// Its lexer and parser are RequirementLexer.kt and RequirementParser.kt (Mermaid 12.2.0's
// requirementDiagram.jison and RequirementDB), its model RequirementModel.kt, its layout and scene
// RequirementScene.kt (Mermaid's requirementBox shape and markers on Pele's compound layout).
// [Families] and [DiagramModel] call only what is below.

internal object RequirementFamily {
    const val SUPPORTED: Boolean = true

    /**
     * The family's own diagnostic codes, in registry order: none, every problem is a shared code. Its
     * range in conformance/diagnostics.md is MF1780-MF1799, MF2780-MF2799, MF3780-MF3799, MF4780-MF4799.
     */
    val CODES: List<DiagnosticCode> get() = emptyList()

    /**
     * The family's settings: the `requirement:` object of the frontmatter `config:` and of directives,
     * where Mermaid moves a directive's top-level `config`. Mermaid's unified renderer reads none of its
     * keys, so merfolk reads none either (`MF2008`).
     */
    fun configSection(): ConfigSection = IgnoredConfigSection("requirement", "requirement")

    /** Parses [context]'s source, which Mermaid detects as a requirement diagram. */
    fun parse(context: ParseContext): ParseResult = RequirementParser(context).parse()

    /**
     * [Merfolk.scene] for [model]. Under [LayoutPolicy.ADAPTIVE], a diagram running across that does not
     * fit [viewport] at readable size is drawn running down instead when that is narrower; after that
     * ([prior]) the turn is kept.
     */
    fun scene(
        model: RequirementModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
    ): SceneResult = RequirementScene.scene(model, measurer, theme, control, viewport, policy, prior)

    /** [EstimatedSize.of] for [model], before it is fitted to a width: counts only, no text measured. */
    fun estimate(model: RequirementModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize =
        RequirementScene.estimate(model, viewport, policy)

    /**
     * The element ids of [model]'s scene, in its element-table order: the requirements, the elements,
     * then the relationships drawn (those whose ends both exist).
     */
    fun elementIds(model: RequirementModel): List<String> {
        val ids = ArrayList<String>()
        for (r in model.requirements) ids.add(r.elementId)
        for (e in model.elements) ids.add(e.elementId)
        val drawn = RequirementScene.drawn(model)
        for (k in model.relationships.indices) if (drawn.edgeOf[k] >= 0) ids.add(model.relationships[k].elementId)
        return ids
    }

    /** [model] drawn in [direction], for the streaming session's direction hold. */
    fun withDirection(model: RequirementModel, direction: FlowDirection): RequirementModel = RequirementModel(
        direction, model.requirements, model.elements, model.relationships, model.classDefs, model.accTitle, model.accDescr,
        model.title, model.themeVariables,
    )
}
