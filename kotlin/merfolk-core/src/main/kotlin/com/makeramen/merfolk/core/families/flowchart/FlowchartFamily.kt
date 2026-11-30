package com.makeramen.merfolk.core

// The flowchart family's entry points: internal. Port changes line by line to FlowchartFamily.swift.
//
// The lexer is FlowLexer.kt, the parser FlowParser.kt with ConfigReader.kt, the model FlowchartModel.kt,
// the planner Planner.kt (PlannerAdapt.kt and PlannerViewport.kt for phone fit), the layout
// LayoutFlowchart.kt and the scene SceneBuilder.kt. [Families] calls only what is below.

internal object FlowchartFamily : DiagramFamily<FlowchartModel> {
    override val diagramType: DiagramType = DiagramType.FLOWCHART
    override val corpusName: String = "flowchart"
    override val mermaidIds: List<String> = listOf("flowchart-v2", "flowchart-elk")
    override val displayName: String = "Flowchart"
    override val summaryNouns: List<SummaryNoun> = listOf(
        SummaryNoun(ElementRole.NODE, "node", "nodes"),
        SummaryNoun(ElementRole.EDGE, "connection", "connections"),
        SummaryNoun(ElementRole.SUBGRAPH, "group", "groups"),
    )

    /** None: the flowchart's codes are the shared ones, `MFx001` to `MFx099`. */
    override val codeBlock: DiagnosticCodeBlock? = null

    override val codes: List<DiagnosticCode> get() = emptyList()

    /** The `flowchart:` settings of the frontmatter `config:` and of directives. */
    override fun configSection(): ConfigSection = FlowchartConfigSection()

    override fun model(model: DiagramModel): FlowchartModel? = model as? FlowchartModel

    override fun parse(context: ParseContext): ParseResult =
        FlowParser(context.source, context.mode, context.limits, context.control, context.src).parse()

    /** The flowchart's stages 3 to 5: the planner, then the scene builder. */
    override fun scene(
        model: FlowchartModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
        now: Double?,
    ): SceneResult {
        val outcome = Planner(theme).run(model, measurer, control, viewport, policy, prior)
        if (control.stopReason != null) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        val planned = outcome.planned
        if (planned == null) {
            val tooLarge = outcome.tooLarge
            if (tooLarge != null) return SceneResult(null, listOf(Merfolk.tooLargeDiagnostic(model, tooLarge)))
            return SceneResult(null, listOf(Merfolk.layoutFailedDiagnostic(outcome.error, Merfolk.diagramRange(model))))
        }
        val scene = SceneBuilder.build(planned, theme, control)
        if (control.stopReason != null) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        return SceneResult(scene, emptyList())
    }

    override fun estimate(model: FlowchartModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize =
        EstimatedSize.ofFlowchart(model, viewport, policy)

    /**
     * Kept as the flowchart session always made it: the held model has the nodes, edges and clusters
     * only (styles and config come back with the final update).
     */
    override fun withDirection(model: FlowchartModel, direction: FlowDirection): FlowchartModel =
        FlowchartModel(direction, model.nodes, model.edges, model.clusters)

    /** A top level that runs across, no cluster's own direction drawn as it (PlannerAdapt.kt). */
    override fun canFlip(model: FlowchartModel): Boolean = PlannerAdapt.canFlip(model)

    override fun longLabels(model: FlowchartModel, labels: LongLabels) {
        for (n in model.nodes) labels.check(n.range, if (n.labelMarkdown != null) LongLabels.lexed(n.labelMarkdown) else n.label)
        for (e in model.edges) labels.check(e.range, if (e.labelMarkdown != null) LongLabels.lexed(e.labelMarkdown) else e.label)
        for (c in model.clusters) labels.check(c.range, if (c.titleMarkdown != null) LongLabels.lexed(c.titleMarkdown) else c.title)
    }

    /** A node's shape data `icon` or `img`: merfolk fetches neither, and draws a box with a cross in its place. */
    override fun notDrawn(model: FlowchartModel, out: NotDrawn) {
        for (n in model.nodes) {
            val asset = n.asset ?: continue
            val icon = asset.icon
            val image = asset.image
            if (icon != null) {
                out.icon(n.range, icon, "a box with a cross in its place")
            } else if (image != null) {
                out.image(n.range, image, "a box with a cross in its place")
            }
        }
    }
}
