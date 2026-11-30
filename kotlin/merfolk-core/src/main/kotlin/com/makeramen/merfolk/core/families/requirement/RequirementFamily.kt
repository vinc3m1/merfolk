package com.makeramen.merfolk.core

// The requirement diagram family's entry points: internal. Port changes line by line to
// RequirementFamily.swift.
//
// Its lexer and parser are RequirementLexer.kt and RequirementParser.kt (Mermaid 12.2.0's
// requirementDiagram.jison and RequirementDB), its model RequirementModel.kt, its layout and scene
// RequirementScene.kt (Mermaid's requirementBox shape and markers on Pele's compound layout).
// [Families] and [DiagramModel] call only what is below.

internal object RequirementFamily : DiagramFamily<RequirementModel> {
    override val diagramType: DiagramType = DiagramType.REQUIREMENT
    override val corpusName: String = "requirement"
    override val mermaidIds: List<String> = listOf("requirement")
    override val displayName: String = "Requirement diagram"
    override val summaryNouns: List<SummaryNoun> = listOf(
        SummaryNoun(ElementRole.REQUIREMENT, "requirement", "requirements"),
        SummaryNoun(ElementRole.ELEMENT, "element", "elements"),
        SummaryNoun(ElementRole.RELATIONSHIP, "relationship", "relationships"),
    )
    override val codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(780, 20)

    override fun model(model: DiagramModel): RequirementModel? = model as? RequirementModel

    override val codes: List<DiagnosticCode> get() = emptyList()

    /**
     * The family's settings: the `requirement:` object of the frontmatter `config:` and of directives,
     * where Mermaid moves a directive's top-level `config`. Mermaid's unified renderer reads none of its
     * keys, so merfolk reads none either (`MF2008`).
     */
    override fun configSection(): ConfigSection = IgnoredConfigSection("requirement", "requirement")

    /** Parses [context]'s source, which Mermaid detects as a requirement diagram. */
    override fun parse(context: ParseContext): ParseResult = RequirementParser(context).parse()

    /**
     * [Merfolk.scene] for [model]. Under [LayoutPolicy.ADAPTIVE], a diagram running across that does not
     * fit [viewport] at readable size is drawn running down instead when that is narrower; after that
     * ([prior]) it stays turned or turns back by [FlipPolicy]'s rule.
     */
    override fun scene(
        model: RequirementModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
        now: Double?,
    ): SceneResult = RequirementScene.scene(model, measurer, theme, control, viewport, policy, prior)

    /** [EstimatedSize.of] for [model], before it is fitted to a width: counts only, no text measured. */
    override fun estimate(model: RequirementModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize =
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

    /** A diagram running across (LR, RL). */
    override fun canFlip(model: RequirementModel): Boolean = model.direction == FlowDirection.LR || model.direction == FlowDirection.RL

    /** [model] drawn in [direction], for the streaming session's direction hold. */
    override fun withDirection(model: RequirementModel, direction: FlowDirection): RequirementModel = RequirementModel(
        direction, model.requirements, model.elements, model.relationships, model.classDefs, model.accTitle, model.accDescr,
        model.title, model.themeVariables,
    )

    override fun longLabels(model: RequirementModel, labels: LongLabels) {
        for (r in model.requirements) labels.check(r.range, r.name, r.type, r.requirementId, r.text, r.risk, r.verifyMethod)
        for (e in model.elements) labels.check(e.range, e.name, e.type, e.docRef)
        for (r in model.relationships) labels.check(r.range, r.type)
        labels.check(null, model.title)
    }
}
