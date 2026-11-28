package com.makeramen.merfolk.core

// The one place that knows every diagram family: internal. Port changes line by line to Families.swift.
//
// Each family has its own entry points in its own file (FlowParser and the flowchart's planner and
// scene for flowcharts; one <Name>Family.kt for each other family, such as SequenceFamily.kt or
// PieFamily.kt), and its model in its own file (FlowchartModel.kt, then one <Name>Model.kt for
// each other family). Everything is wired here and in the sealed DiagramModel, so a family adds
// code to its own files and a line here.

internal object Families {
    /**
     * Parses [source]: the source length limit, Mermaid's preprocessing, Mermaid's detectType, then
     * the family's parser. A source no detector matches goes to the flowchart parser, which reports
     * it as an `MF1001` unknown diagram type (Mermaid's `UnknownDiagramError`) unless it is a
     * flowchart after all; a diagram type merfolk has no family for is an `MF1001` naming it.
     */
    fun parse(source: String, mode: ParseMode, limits: Limits, control: Control): ParseResult {
        ParseContext.sourceTooLong(source, limits)?.let { return it }
        val src = MermaidSource(source)
        val detected = DiagramDetector.detect(src.detectionText, src.text)
            ?: return FlowParser(source, mode, limits, control, src, detected = false).parse()
        return when (detected.family) {
            DiagramFamily.FLOWCHART -> FlowParser(source, mode, limits, control, src).parse()
            DiagramFamily.SEQUENCE -> SequenceFamily.parse(ParseContext(source, mode, limits, control, src, detected))
            DiagramFamily.STATE -> StateFamily.parse(ParseContext(source, mode, limits, control, src, detected))
            DiagramFamily.CLASS -> ClassFamily.parse(ParseContext(source, mode, limits, control, src, detected))
            DiagramFamily.ER -> ErFamily.parse(ParseContext(source, mode, limits, control, src, detected))
            DiagramFamily.PIE -> PieFamily.parse(ParseContext(source, mode, limits, control, src, detected))
            DiagramFamily.GANTT -> GanttFamily.parse(ParseContext(source, mode, limits, control, src, detected))
            DiagramFamily.MINDMAP -> MindmapFamily.parse(ParseContext(source, mode, limits, control, src, detected))
            DiagramFamily.TIMELINE -> TimelineFamily.parse(ParseContext(source, mode, limits, control, src, detected))
            DiagramFamily.GIT_GRAPH -> GitGraphFamily.parse(ParseContext(source, mode, limits, control, src, detected))
            DiagramFamily.JOURNEY -> JourneyFamily.parse(ParseContext(source, mode, limits, control, src, detected))
            DiagramFamily.QUADRANT -> QuadrantFamily.parse(ParseContext(source, mode, limits, control, src, detected))
            DiagramFamily.XY_CHART -> XyChartFamily.parse(ParseContext(source, mode, limits, control, src, detected))
            DiagramFamily.RADAR -> RadarFamily.parse(ParseContext(source, mode, limits, control, src, detected))
            DiagramFamily.SANKEY -> SankeyFamily.parse(ParseContext(source, mode, limits, control, src, detected))
            DiagramFamily.BLOCK -> BlockFamily.parse(ParseContext(source, mode, limits, control, src, detected))
            DiagramFamily.PACKET -> PacketFamily.parse(ParseContext(source, mode, limits, control, src, detected))
            DiagramFamily.ARCHITECTURE -> ArchitectureFamily.parse(ParseContext(source, mode, limits, control, src, detected))
            DiagramFamily.KANBAN -> KanbanFamily.parse(ParseContext(source, mode, limits, control, src, detected))
            DiagramFamily.REQUIREMENT -> RequirementFamily.parse(ParseContext(source, mode, limits, control, src, detected))
            DiagramFamily.C4 -> C4Family.parse(ParseContext(source, mode, limits, control, src, detected))
            null -> {
                // The type's own config key, if it has one, is where its settings would be.
                val id = detected.mermaidId
                ParseContext(source, mode, limits, control, src, detected).unsupportedFamily(IgnoredConfigSection(id, id))
            }
        }
    }

    /** The scene for [model]: [Merfolk.scene]'s work, by family. [now] is the host's clock, for Gantt charts. */
    fun scene(
        model: DiagramModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
        now: Double? = null,
    ): SceneResult = when (model) {
        is FlowchartModel -> flowchartScene(model, measurer, theme, control, viewport, noTranscript(policy), prior)
        is SequenceModel -> SequenceFamily.scene(model, measurer, theme, control, viewport, policy, prior)
        is StateModel -> StateFamily.scene(model, measurer, theme, control, viewport, noTranscript(policy), prior)
        is ClassModel -> ClassFamily.scene(model, measurer, theme, control, viewport, noTranscript(policy), prior)
        is ErModel -> ErFamily.scene(model, measurer, theme, control, viewport, noTranscript(policy), prior)
        is PieModel -> PieFamily.scene(model, measurer, theme, control, viewport, noTranscript(policy), prior)
        is GanttModel -> GanttFamily.scene(model, measurer, theme, control, viewport, noTranscript(policy), prior, now)
        is MindmapModel -> MindmapFamily.scene(model, measurer, theme, control, viewport, noTranscript(policy), prior)
        is TimelineModel -> TimelineFamily.scene(model, measurer, theme, control, viewport, noTranscript(policy), prior)
        is GitGraphModel -> GitGraphFamily.scene(model, measurer, theme, control, viewport, noTranscript(policy), prior)
        is JourneyModel -> JourneyFamily.scene(model, measurer, theme, control, viewport, noTranscript(policy), prior)
        is QuadrantModel -> QuadrantFamily.scene(model, measurer, theme, control, viewport, noTranscript(policy), prior)
        is XyChartModel -> XyChartFamily.scene(model, measurer, theme, control, viewport, noTranscript(policy), prior)
        is RadarModel -> RadarFamily.scene(model, measurer, theme, control, viewport, noTranscript(policy), prior)
        is SankeyModel -> SankeyFamily.scene(model, measurer, theme, control, viewport, noTranscript(policy), prior)
        is BlockModel -> BlockFamily.scene(model, measurer, theme, control, viewport, noTranscript(policy), prior)
        is PacketModel -> PacketFamily.scene(model, measurer, theme, control, viewport, noTranscript(policy), prior)
        is ArchitectureModel -> ArchitectureFamily.scene(model, measurer, theme, control, viewport, noTranscript(policy), prior)
        is KanbanModel -> KanbanFamily.scene(model, measurer, theme, control, viewport, noTranscript(policy), prior)
        is RequirementModel -> RequirementFamily.scene(model, measurer, theme, control, viewport, noTranscript(policy), prior)
        is C4Model -> C4Family.scene(model, measurer, theme, control, viewport, noTranscript(policy), prior)
    }

    /** The size guess for [model] laid out for [viewport] under [policy], before it is fitted to a width. */
    fun estimate(model: DiagramModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize = when (model) {
        is FlowchartModel -> EstimatedSize.ofFlowchart(model, viewport, noTranscript(policy))
        is SequenceModel -> SequenceFamily.estimate(model, viewport, policy)
        is StateModel -> StateFamily.estimate(model, viewport, noTranscript(policy))
        is ClassModel -> ClassFamily.estimate(model, viewport, noTranscript(policy))
        is ErModel -> ErFamily.estimate(model, viewport, noTranscript(policy))
        is PieModel -> PieFamily.estimate(model, viewport, noTranscript(policy))
        is GanttModel -> GanttFamily.estimate(model, viewport, noTranscript(policy))
        is MindmapModel -> MindmapFamily.estimate(model, viewport, noTranscript(policy))
        is TimelineModel -> TimelineFamily.estimate(model, viewport, noTranscript(policy))
        is GitGraphModel -> GitGraphFamily.estimate(model, viewport, noTranscript(policy))
        is JourneyModel -> JourneyFamily.estimate(model, viewport, noTranscript(policy))
        is QuadrantModel -> QuadrantFamily.estimate(model, viewport, noTranscript(policy))
        is XyChartModel -> XyChartFamily.estimate(model, viewport, noTranscript(policy))
        is RadarModel -> RadarFamily.estimate(model, viewport, noTranscript(policy))
        is SankeyModel -> SankeyFamily.estimate(model, viewport, noTranscript(policy))
        is BlockModel -> BlockFamily.estimate(model, viewport, noTranscript(policy))
        is PacketModel -> PacketFamily.estimate(model, viewport, noTranscript(policy))
        is ArchitectureModel -> ArchitectureFamily.estimate(model, viewport, noTranscript(policy))
        is KanbanModel -> KanbanFamily.estimate(model, viewport, noTranscript(policy))
        is RequirementModel -> RequirementFamily.estimate(model, viewport, noTranscript(policy))
        is C4Model -> C4Family.estimate(model, viewport, noTranscript(policy))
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
        // A pie chart has no direction, so the session never holds one for it.
        is PieModel -> model
        is GanttModel -> GanttFamily.withDirection(model, direction)
        is MindmapModel -> MindmapFamily.withDirection(model, direction)
        is TimelineModel -> TimelineFamily.withDirection(model, direction)
        is GitGraphModel -> GitGraphFamily.withDirection(model, direction)
        // Nor do user journeys, quadrant charts, XY charts and radar charts.
        is JourneyModel -> model
        is QuadrantModel -> model
        is XyChartModel -> model
        is RadarModel -> model
        // Nor does a Sankey diagram: it always flows left to right.
        is SankeyModel -> model
        // Nor do block diagrams.
        is BlockModel -> model
        // Nor do packet and architecture diagrams.
        is PacketModel -> model
        is ArchitectureModel -> model
        // Nor do kanban boards.
        is KanbanModel -> model
        is RequirementModel -> RequirementFamily.withDirection(model, direction)
        // Nor do C4 diagrams.
        is C4Model -> model
    }

    /** Whether [family] parses its diagrams yet (each stub family's `SUPPORTED`; flowcharts always). */
    fun isSupported(family: DiagramFamily): Boolean = when (family) {
        DiagramFamily.FLOWCHART -> true
        DiagramFamily.SEQUENCE -> SequenceFamily.SUPPORTED
        DiagramFamily.STATE -> StateFamily.SUPPORTED
        DiagramFamily.CLASS -> ClassFamily.SUPPORTED
        DiagramFamily.ER -> ErFamily.SUPPORTED
        DiagramFamily.PIE -> PieFamily.SUPPORTED
        DiagramFamily.GANTT -> GanttFamily.SUPPORTED
        DiagramFamily.MINDMAP -> MindmapFamily.SUPPORTED
        DiagramFamily.TIMELINE -> TimelineFamily.SUPPORTED
        DiagramFamily.GIT_GRAPH -> GitGraphFamily.SUPPORTED
        DiagramFamily.JOURNEY -> JourneyFamily.SUPPORTED
        DiagramFamily.QUADRANT -> QuadrantFamily.SUPPORTED
        DiagramFamily.XY_CHART -> XyChartFamily.SUPPORTED
        DiagramFamily.RADAR -> RadarFamily.SUPPORTED
        DiagramFamily.SANKEY -> SankeyFamily.SUPPORTED
        DiagramFamily.BLOCK -> BlockFamily.SUPPORTED
        DiagramFamily.PACKET -> PacketFamily.SUPPORTED
        DiagramFamily.ARCHITECTURE -> ArchitectureFamily.SUPPORTED
        DiagramFamily.KANBAN -> KanbanFamily.SUPPORTED
        DiagramFamily.REQUIREMENT -> RequirementFamily.SUPPORTED
        DiagramFamily.C4 -> C4Family.SUPPORTED
    }

    /** Every family's own diagnostic codes, in registry order (the shared ones are in [DiagnosticCode.ALL] first). */
    val familyCodes: List<DiagnosticCode>
        get() = SequenceFamily.CODES + StateFamily.CODES + ClassFamily.CODES + ErFamily.CODES + PieFamily.CODES +
            GanttFamily.CODES + MindmapFamily.CODES + TimelineFamily.CODES + GitGraphFamily.CODES + JourneyFamily.CODES +
            QuadrantFamily.CODES + XyChartFamily.CODES + RadarFamily.CODES + SankeyFamily.CODES + BlockFamily.CODES +
            PacketFamily.CODES + ArchitectureFamily.CODES + KanbanFamily.CODES + RequirementFamily.CODES + C4Family.CODES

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
