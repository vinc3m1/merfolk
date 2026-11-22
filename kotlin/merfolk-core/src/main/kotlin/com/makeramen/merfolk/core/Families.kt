package com.makeramen.merfolk.core

// The one place that knows every diagram family: internal. Port changes line by line to Families.swift.
//
// Each family has its own entry points in its own file (FlowParser and the flowchart's planner and
// scene for flowcharts; SequenceFamily.kt, StateFamily.kt, ClassFamily.kt, ErFamily.kt,
// JourneyFamily.kt and QuadrantFamily.kt for the others), and its model in its own file
// (FlowchartModel.kt, SequenceModel.kt, StateModel.kt, ClassModel.kt, ErModel.kt, JourneyModel.kt,
// QuadrantModel.kt). Everything is wired here and in the sealed DiagramModel already, so a
// family adds code to its own files and never edits this one.

internal object Families {
    /**
     * Parses [source]: the source length limit, Mermaid's preprocessing, Mermaid's detectType, then
     * the family's parser. A source no detector matches goes to the flowchart parser, whose `MF1001`
     * ("Expected a 'flowchart' or 'graph' header") it has always reported; a diagram type merfolk has
     * no family for is an `MF1001` naming it.
     */
    fun parse(source: String, mode: ParseMode, limits: Limits, control: Control): ParseResult {
        ParseContext.sourceTooLong(source, limits)?.let { return it }
        val src = MermaidSource(source)
        val detected = DiagramDetector.detect(src.detectionText, src.text)
            ?: return FlowParser(source, mode, limits, control, src).parse()
        return when (detected.family) {
            DiagramFamily.FLOWCHART -> FlowParser(source, mode, limits, control, src).parse()
            DiagramFamily.SEQUENCE -> SequenceFamily.parse(ParseContext(source, mode, limits, control, src, detected))
            DiagramFamily.STATE -> StateFamily.parse(ParseContext(source, mode, limits, control, src, detected))
            DiagramFamily.CLASS -> ClassFamily.parse(ParseContext(source, mode, limits, control, src, detected))
            DiagramFamily.ER -> ErFamily.parse(ParseContext(source, mode, limits, control, src, detected))
            DiagramFamily.JOURNEY -> JourneyFamily.parse(ParseContext(source, mode, limits, control, src, detected))
            DiagramFamily.QUADRANT -> QuadrantFamily.parse(ParseContext(source, mode, limits, control, src, detected))
            null -> {
                // The type's own config key, if it has one, is where its settings would be.
                val id = detected.mermaidId
                ParseContext(source, mode, limits, control, src, detected).unsupportedFamily(IgnoredConfigSection(id, id))
            }
        }
    }

    /** The scene for [model]: [Merfolk.scene]'s work, by family. */
    fun scene(
        model: DiagramModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
    ): SceneResult = when (model) {
        is FlowchartModel -> flowchartScene(model, measurer, theme, control, viewport, noTranscript(policy), prior)
        is SequenceModel -> SequenceFamily.scene(model, measurer, theme, control, viewport, policy, prior)
        is StateModel -> StateFamily.scene(model, measurer, theme, control, viewport, noTranscript(policy), prior)
        is ClassModel -> ClassFamily.scene(model, measurer, theme, control, viewport, noTranscript(policy), prior)
        is ErModel -> ErFamily.scene(model, measurer, theme, control, viewport, noTranscript(policy), prior)
        is JourneyModel -> JourneyFamily.scene(model, measurer, theme, control, viewport, noTranscript(policy), prior)
        is QuadrantModel -> QuadrantFamily.scene(model, measurer, theme, control, viewport, noTranscript(policy), prior)
    }

    /** The size guess for [model] laid out for [viewport] under [policy], before it is fitted to a width. */
    fun estimate(model: DiagramModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize = when (model) {
        is FlowchartModel -> EstimatedSize.ofFlowchart(model, viewport, noTranscript(policy))
        is SequenceModel -> SequenceFamily.estimate(model, viewport, policy)
        is StateModel -> StateFamily.estimate(model, viewport, noTranscript(policy))
        is ClassModel -> ClassFamily.estimate(model, viewport, noTranscript(policy))
        is ErModel -> ErFamily.estimate(model, viewport, noTranscript(policy))
        is JourneyModel -> JourneyFamily.estimate(model, viewport, noTranscript(policy))
        is QuadrantModel -> QuadrantFamily.estimate(model, viewport, noTranscript(policy))
    }

    /** Only sequence diagrams have a transcript: the other families draw [LayoutPolicy.TRANSCRIPT] as [LayoutPolicy.ADAPTIVE]. */
    private fun noTranscript(policy: LayoutPolicy): LayoutPolicy =
        if (policy == LayoutPolicy.TRANSCRIPT) LayoutPolicy.ADAPTIVE else policy

    /**
     * [model] drawn in [direction] instead of its own, for the streaming session's direction hold.
     * Only called for a model whose [DiagramModel.direction] is not null.
     */
    fun withDirection(model: DiagramModel, direction: FlowDirection): DiagramModel = when (model) {
        // Kept as the flowchart session always made it: the held model has the nodes, edges and
        // clusters only (styles and config come back with the final update).
        is FlowchartModel -> FlowchartModel(direction, model.nodes, model.edges, model.clusters)
        is SequenceModel -> SequenceFamily.withDirection(model, direction)
        is StateModel -> StateFamily.withDirection(model, direction)
        is ClassModel -> ClassFamily.withDirection(model, direction)
        is ErModel -> ErFamily.withDirection(model, direction)
        // Neither has a direction, so the streaming session never asks.
        is JourneyModel -> model
        is QuadrantModel -> model
    }

    /** Whether [family] parses its diagrams yet (each stub family's `SUPPORTED`; flowcharts always). */
    fun isSupported(family: DiagramFamily): Boolean = when (family) {
        DiagramFamily.FLOWCHART -> true
        DiagramFamily.SEQUENCE -> SequenceFamily.SUPPORTED
        DiagramFamily.STATE -> StateFamily.SUPPORTED
        DiagramFamily.CLASS -> ClassFamily.SUPPORTED
        DiagramFamily.ER -> ErFamily.SUPPORTED
        DiagramFamily.JOURNEY -> JourneyFamily.SUPPORTED
        DiagramFamily.QUADRANT -> QuadrantFamily.SUPPORTED
    }

    /** Every family's own diagnostic codes, in registry order (the shared ones are in [DiagnosticCode.ALL] first). */
    val familyCodes: List<DiagnosticCode>
        get() = SequenceFamily.CODES + StateFamily.CODES + ClassFamily.CODES + ErFamily.CODES + JourneyFamily.CODES +
            QuadrantFamily.CODES

    /** The flowchart's stages 3 to 5: the planner, then the scene builder. */
    private fun flowchartScene(
        flowchart: FlowchartModel,
        measurer: TextMeasurer,
        theme: Theme,
        c: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
    ): SceneResult {
        val outcome = Planner(theme).run(flowchart, measurer, c, viewport, policy, prior)
        if (c.stopReason != null) return SceneResult(null, listOf(Merfolk.stopDiagnostic(c)))
        val planned = outcome.planned
        if (planned == null) {
            val tooLarge = outcome.tooLarge
            if (tooLarge != null) return SceneResult(null, listOf(Merfolk.tooLargeDiagnostic(flowchart, tooLarge)))
            return SceneResult(null, listOf(Merfolk.internalErrorDiagnostic(outcome.error ?: "layout failed")))
        }
        val scene = SceneBuilder.build(planned, theme, c)
        if (c.stopReason != null) return SceneResult(null, listOf(Merfolk.stopDiagnostic(c)))
        return SceneResult(scene, emptyList())
    }

    /** The answer of a family that does not draw yet: no scene, and an internal error naming it. */
    fun notDrawnYet(what: String): SceneResult =
        SceneResult(null, listOf(Merfolk.internalErrorDiagnostic("$what are not drawn yet")))
}
