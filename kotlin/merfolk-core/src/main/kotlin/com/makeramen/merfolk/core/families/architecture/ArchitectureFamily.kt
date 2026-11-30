package com.makeramen.merfolk.core

// The architecture diagram family's entry points: internal. Port changes line by line to
// ArchitectureFamily.swift.
//
// Its lexer and parser are ArchitectureParser.kt (Mermaid 12.2.0's Langium grammar and
// ArchitectureDB's checks), its model ArchitectureModel.kt, its grid placement ArchitectureLayout.kt
// (Pele's), its geometry and scene ArchitectureScene.kt, its built-in icons ArchitectureIcons.kt.
// [Families] and [DiagramModel] call only what is below.

internal object ArchitectureFamily : DiagramFamily<ArchitectureModel> {
    override val diagramType: DiagramType = DiagramType.ARCHITECTURE
    override val corpusName: String = "architecture"
    override val mermaidIds: List<String> = listOf("architecture")
    override val displayName: String = "Architecture diagram"
    override val nodeRole: ElementRole = ElementRole.SERVICE
    override val clusterRole: ElementRole = ElementRole.GROUP
    override val summaryNouns: List<SummaryNoun> = listOf(
        SummaryNoun(ElementRole.SERVICE, "service", "services"),
        SummaryNoun(ElementRole.EDGE, "connection", "connections"),
        SummaryNoun(ElementRole.GROUP, "group", "groups"),
    )
    override val codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(720, 20)

    override fun model(model: DiagramModel): ArchitectureModel? = model as? ArchitectureModel

    override val codes: List<DiagnosticCode>
        get() = listOf(ArchitectureParser.INVALID_ID, ArchitectureParser.INVALID_EDGE, ArchitectureParser.INVALID_ALIGNMENT)

    /** The family's settings: the `architecture:` object of the frontmatter `config:` and of directives. */
    override fun configSection(): ConfigSection = ArchitectureConfigSection()

    /** Parses [context]'s source, which Mermaid detects as an architecture diagram. */
    override fun parse(context: ParseContext): ParseResult = ArchitectureParser(context).parse()

    /** [Merfolk.scene] for [model]. */
    override fun scene(
        model: ArchitectureModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
        now: Double?,
    ): SceneResult = ArchitectureScene.scene(model, measurer, theme, control, viewport, policy, prior)

    /** [EstimatedSize.of] for [model], before it is fitted to a width: no text measured. */
    override fun estimate(model: ArchitectureModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize =
        ArchitectureScene.estimate(model, viewport, policy)

    /** The element ids of [model]'s scene, in its element-table order: the nodes, the edges, then the groups. */
    fun elementIds(model: ArchitectureModel): List<String> {
        val ids = ArrayList<String>(model.nodes.size + model.edges.size + model.groups.size)
        for (n in model.nodes) ids.add(n.elementId)
        for (e in model.edges) ids.add(e.elementId)
        for (g in model.groups) ids.add(g.elementId)
        return ids
    }

    /** A diagram of more than one node: its grid may turn across its diagonal. */
    override fun canFlip(model: ArchitectureModel): Boolean = model.nodes.size > 1

    override fun longLabels(model: ArchitectureModel, labels: LongLabels) {
        for (g in model.groups) labels.check(g.range, g.title)
        for (n in model.nodes) labels.check(n.range, n.title, n.iconText)
        for (e in model.edges) labels.check(e.range, e.title)
        labels.check(null, model.title, model.frontmatterTitle)
    }

    /**
     * A group's or a service's icon other than Mermaid's five built-in ones ([ArchitectureIcons]): an icon
     * pack's, which merfolk never fetches; it draws a plain square in a group's title, and a square with
     * the icon's name for a service.
     */
    override fun notDrawn(model: ArchitectureModel, out: NotDrawn) {
        for (g in model.groups) {
            val icon = g.icon ?: continue
            if (!ArchitectureIcons.isBuiltIn(icon)) out.icon(g.range, icon, "a plain square in its place")
        }
        for (n in model.nodes) {
            val icon = n.icon ?: continue
            if (!ArchitectureIcons.isBuiltIn(icon)) out.icon(n.range, icon, "a square with its name in its place")
        }
    }
}
