package com.makeramen.merfolk.core

// The entity relationship diagram family's entry points: internal. A stub until the family lands
// (milestone 5). Port changes line by line to ErFamily.swift.
//
// Extension point: the er family's code goes here and in new files of its own (Er*.kt):
// its parser (on [ParseContext] and [MermaidLexing]), its model (ErModel.kt), its scene (with
// [SceneMarkers] and [SceneText]), its size guess, its config section and its diagnostic codes.
// [Families] and [DiagramModel] call only what is below; keep the signatures.

internal object ErFamily {
    /**
     * True once the family parses its diagrams. Until then its parser is the stub below, and the
     * conformance runners count its oracle fixtures as `unsupported-family`. Set it when the family lands.
     */
    const val SUPPORTED: Boolean = true

    /**
     * The family's own diagnostic codes, in registry order: they join [DiagnosticCode.ALL]. Its range
     * in conformance/diagnostics.md is MF1400-MF1499, MF2400-MF2499, MF3400-MF3499, MF4400-MF4499.
     */
    val CODES: List<DiagnosticCode> = emptyList()

    /**
     * The family's settings: the `er:` object of the frontmatter `config:` and of directives.
     * Mermaid moves a directive's top-level `config` to `er`.
     */
    fun configSection(): ConfigSection = IgnoredConfigSection("er", "er")

    /**
     * Parses [context]'s source, which Mermaid detects as a entity relationship diagram ([ParseContext.detected]
     * has the header word). Strict mode must accept and reject as Mermaid 12.2.0 does; lenient mode
     * skips bad statements with a warning.
     */
    fun parse(context: ParseContext): ParseResult = ErParser(context).parse()

    /** [Merfolk.scene] for [model]: measure, lay out and build the scene, or say why not. */
    @Suppress("UNUSED_PARAMETER")
    fun scene(
        model: ErModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
    ): SceneResult = SceneEr.scene(model, measurer, theme, control, viewport, policy)

    /** [EstimatedSize.of] for [model], before it is fitted to a width: counts only, no text measured. */
    @Suppress("UNUSED_PARAMETER")
    fun estimate(model: ErModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize = SceneEr.estimate(model)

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
    fun withDirection(model: ErModel, direction: FlowDirection): ErModel = ErModel(
        direction, model.entities, model.relationships, model.subgraphs, model.classDefs, model.accTitle, model.accDescr,
        model.title, model.themeVariables,
    )
}
