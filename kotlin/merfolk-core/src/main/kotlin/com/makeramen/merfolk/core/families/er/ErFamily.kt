package com.makeramen.merfolk.core

// The entity relationship diagram family's entry points: internal. A stub until the family lands
// (milestone 5). Port changes line by line to ErFamily.swift.
//
// Extension point: the er family's code goes here and in new files of its own (Er*.kt):
// its parser (on [ParseContext] and [MermaidLexing]), its model (ErModel.kt), its scene (with
// [SceneMarkers] and [SceneText]), its size guess, its config section and its diagnostic codes.
// [Families] and [DiagramModel] call only what is below; keep the signatures.

internal object ErFamily : DiagramFamily<ErModel> {
    override val diagramType: DiagramType = DiagramType.ER
    override val corpusName: String = "er"
    override val mermaidIds: List<String> = listOf("er")
    override val displayName: String = "Entity relationship diagram"
    override val nodeRole: ElementRole = ElementRole.ENTITY
    override val edgeRole: ElementRole = ElementRole.RELATIONSHIP
    override val summaryNouns: List<SummaryNoun> = listOf(
        SummaryNoun(ElementRole.ENTITY, "entity", "entities"),
        SummaryNoun(ElementRole.RELATIONSHIP, "relationship", "relationships"),
    )
    override val codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(400, 100)

    override fun model(model: DiagramModel): ErModel? = model as? ErModel

    override val codes: List<DiagnosticCode> = emptyList()

    /**
     * The family's settings: the `er:` object of the frontmatter `config:` and of directives.
     * Mermaid moves a directive's top-level `config` to `er` ([ErConfigSection]).
     */
    override fun configSection(): ConfigSection = ErConfigSection()

    /**
     * Parses [context]'s source, which Mermaid detects as a entity relationship diagram ([ParseContext.detected]
     * has the header word). Strict mode must accept and reject as Mermaid 12.2.0 does; lenient mode
     * skips bad statements with a warning.
     */
    override fun parse(context: ParseContext): ParseResult = ErParser(context).parse()

    /** [Merfolk.scene] for [model]: measure, lay out and build the scene, or say why not. */
    @Suppress("UNUSED_PARAMETER")
    override fun scene(
        model: ErModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
        now: Double?,
    ): SceneResult = SceneEr.scene(model, measurer, theme, control, viewport, policy)

    /** [EstimatedSize.of] for [model], before it is fitted to a width: counts only, no text measured. */
    @Suppress("UNUSED_PARAMETER")
    override fun estimate(model: ErModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize = SceneEr.estimate(model)

    /**
     * The element ids of [model]'s scene, in its element-table order: the entities drawn (not those
     * whose name a subgraph took), the relationships, then the subgraphs (one per id).
     */
    fun elementIds(model: ErModel): List<String> {
        val ids = ArrayList<String>()
        val subgraphIds = HashSet<String>() // lookup only, never iterated
        for (s in model.subgraphs) subgraphIds.add(s.id)
        for (e in model.entities) if (!subgraphIds.contains(e.name)) ids.add(e.elementId)
        for (r in model.relationships) ids.add(r.elementId)
        val seen = HashSet<String>() // lookup only, never iterated
        for (s in model.subgraphs) if (seen.add(s.id)) ids.add(s.elementId)
        return ids
    }

    /** [model] drawn in [direction], for the streaming session's direction hold. */
    @Suppress("UNUSED_PARAMETER")
    override fun withDirection(model: ErModel, direction: FlowDirection): ErModel = ErModel(
        direction, model.entities, model.relationships, model.subgraphs, model.classDefs, model.accTitle, model.accDescr,
        model.title, model.themeVariables,
    )

    override fun longLabels(model: ErModel, labels: LongLabels) {
        for (e in model.entities) {
            val texts = ArrayList<String?>()
            texts.add(e.label)
            for (a in e.attributes) {
                texts.add(a.type)
                texts.add(a.name)
                texts.add(a.comment)
            }
            labels.check(e.range, *texts.toTypedArray())
        }
        for (r in model.relationships) labels.check(r.range, r.role)
        for (s in model.subgraphs) labels.check(s.range, s.title)
        labels.check(null, model.title)
    }
}
