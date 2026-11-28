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
        val result = parseFamily(source, mode, limits, control)
        val model = result.model ?: return result
        val long = longLabels(model)
        if (long.isEmpty()) return result
        return ParseResult(model, result.diagnostics + long, result.statements)
    }

    private fun parseFamily(source: String, mode: ParseMode, limits: Limits, control: Control): ParseResult {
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

    /**
     * `MF3011` warnings for [model]'s texts past the label length limit ([LabelLength]), which are
     * drawn cut (a Markdown label's text as its lexer is given it, [lexed]): one per element with such a
     * text, over the element's range, in model order, then one over 0..0 for each diagram-level text (a
     * title, an axis or a quadrant's name, a section).
     */
    fun longLabels(model: DiagramModel): List<Diagnostic> {
        val w = LongLabels()
        when (model) {
            is FlowchartModel -> {
                for (n in model.nodes) w.check(n.range, if (n.labelMarkdown != null) lexed(n.labelMarkdown) else n.label)
                for (e in model.edges) w.check(e.range, if (e.labelMarkdown != null) lexed(e.labelMarkdown) else e.label)
                for (c in model.clusters) w.check(c.range, if (c.titleMarkdown != null) lexed(c.titleMarkdown) else c.title)
            }
            is SequenceModel -> {
                for (p in model.participants) w.check(p.range, p.label)
                for (b in model.boxes) w.check(b.range, b.name)
                for (e in model.events) w.check(e.range, e.text)
                w.check(null, model.title, model.frontmatterTitle)
            }
            is StateModel -> {
                for (n in model.nodes) w.check(n.range, n.label, *n.descriptions.toTypedArray())
                for (e in model.edges) w.check(e.range, e.label)
                w.check(null, model.title)
            }
            is ClassModel -> {
                for (c in model.classes) {
                    val texts = ArrayList<String?>()
                    texts.add(c.label)
                    for (m in c.members) texts.add(m.displayText)
                    for (m in c.methods) texts.add(m.displayText)
                    texts.addAll(c.annotations)
                    w.check(c.range, *texts.toTypedArray())
                }
                for (r in model.relations) w.check(r.range, r.title, r.title1, r.title2)
                for (n in model.notes) w.check(n.range, n.text)
                for (n in model.namespaces) w.check(n.range, n.label)
                for (i in model.interfaces) w.check(i.range, i.label)
                w.check(null, model.title)
            }
            is ErModel -> {
                for (e in model.entities) {
                    val texts = ArrayList<String?>()
                    texts.add(e.label)
                    for (a in e.attributes) {
                        texts.add(a.type)
                        texts.add(a.name)
                        texts.add(a.comment)
                    }
                    w.check(e.range, *texts.toTypedArray())
                }
                for (r in model.relationships) w.check(r.range, r.role)
                for (s in model.subgraphs) w.check(s.range, s.title)
                w.check(null, model.title)
            }
            is PieModel -> {
                for (s in model.sections) w.check(s.range, s.label)
                w.check(null, model.title, model.frontmatterTitle)
            }
            is GanttModel -> {
                for (t in model.tasks) w.check(t.range, t.label)
                w.check(null, *model.sections.toTypedArray())
                w.check(null, model.title, model.diagramTitle)
            }
            is MindmapModel -> {
                for (n in model.nodes) w.check(n.range, lexed(n.label))
                w.check(null, model.title)
            }
            is TimelineModel -> {
                for (s in model.sections) w.check(s.range, s.name)
                for (p in model.periods) {
                    w.check(p.range, p.text)
                    for (e in p.events) w.check(e.range, e.text)
                }
                w.check(null, model.title, model.frontmatterTitle)
            }
            is GitGraphModel -> {
                // A commit's message is not drawn; its id is, unless Mermaid leaves it out.
                for (c in model.commits) w.check(c.range, if (GitGraphScene.labelled(model, c)) c.id else null, *c.tags.toTypedArray())
                for (b in model.branches) w.check(b.range, b.name)
                w.check(null, model.title, model.frontmatterTitle)
            }
            is JourneyModel -> {
                for (t in model.tasks) w.check(t.range, t.name, *t.people.toTypedArray())
                w.check(null, *model.sections.toTypedArray())
                w.check(null, model.title, model.frontmatterTitle)
            }
            is QuadrantModel -> {
                for (p in model.points) w.check(p.range, p.label)
                w.check(null, *model.quadrants.toTypedArray())
                w.check(null, model.xAxisLeft, model.xAxisRight, model.yAxisBottom, model.yAxisTop)
                w.check(null, model.title, model.frontmatterTitle)
            }
            is XyChartModel -> {
                for (p in model.plots) w.check(p.range, p.title)
                w.check(null, model.xAxis.title, model.yAxis.title, *model.xAxis.categories.toTypedArray())
                w.check(null, model.title, model.frontmatterTitle)
            }
            is RadarModel -> {
                for (a in model.axes) w.check(a.range, a.label)
                for (c in model.curves) w.check(c.range, c.label)
                w.check(null, model.title, model.frontmatterTitle)
            }
            is SankeyModel -> {
                for (n in model.nodes) w.check(n.range, n.id)
                w.check(null, model.frontmatterTitle)
            }
            is BlockModel -> {
                for (n in model.nodes) w.check(n.range, n.label)
                for (e in model.edges) w.check(e.range, e.label)
                w.check(null, model.frontmatterTitle)
            }
            is PacketModel -> {
                for (f in model.fields) w.check(f.range, f.label)
                w.check(null, model.title, model.frontmatterTitle)
            }
            is ArchitectureModel -> {
                for (g in model.groups) w.check(g.range, g.title)
                for (n in model.nodes) w.check(n.range, n.title, n.iconText)
                for (e in model.edges) w.check(e.range, e.title)
                w.check(null, model.title, model.frontmatterTitle)
            }
            is KanbanModel -> {
                for (c in model.columns) {
                    w.check(c.item.range, lexed(c.item.label))
                    for (card in c.cards) w.check(card.range, lexed(card.label), card.ticket, card.assigned)
                }
                w.check(null, model.title)
            }
            is RequirementModel -> {
                for (r in model.requirements) w.check(r.range, r.name, r.type, r.requirementId, r.text, r.risk, r.verifyMethod)
                for (e in model.elements) w.check(e.range, e.name, e.type, e.docRef)
                for (r in model.relationships) w.check(r.range, r.type)
                w.check(null, model.title)
            }
            is C4Model -> {
                for (e in model.elements) w.check(e.range, *c4Texts(e))
                for (b in model.boundaries) w.check(b.range, *c4Texts(b))
                for (r in model.rels) w.check(r.range, *c4Texts(r))
                w.check(null, model.title, model.frontmatterTitle)
            }
        }
        return w.diagnostics
    }

    private fun c4Texts(r: C4Record): Array<String?> = Array(r.fields.size) { r.fields[it].value.text }

    /**
     * What [MarkdownLabel.parse] is given for a Markdown label written [raw], trimmed and with `<br>` a
     * line break, which is what its cut is made on: a label past the limit only by its `<br>`s is drawn
     * whole. Never longer than [raw], so a short one is [raw] itself.
     */
    private fun lexed(raw: String): String =
        if (raw.length <= LabelLength.MAX_LENGTH) raw else MermaidLexing.breakLines(MermaidLexing.jsTrim(raw))

    /** [longLabels]' list: one warning per call that has a text past the limit. */
    private class LongLabels {
        val diagnostics = ArrayList<Diagnostic>()

        fun check(range: SourceRange?, vararg texts: String?) {
            for (t in texts) {
                if (t != null && t.length > LabelLength.MAX_LENGTH) {
                    diagnostics.add(
                        Diagnostic(
                            DiagnosticCode.LABEL_TOO_LONG, Severity.WARNING,
                            "A label is longer than the limit of ${LabelLength.MAX_LENGTH} characters; it is drawn cut, ending in …",
                            range ?: SourceRange(0, 0, 1, 1, 1, 1),
                        ),
                    )
                    return
                }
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
            return SceneResult(null, listOf(Merfolk.layoutFailedDiagnostic(outcome.error, Merfolk.diagramRange(flowchart))))
        }
        val scene = SceneBuilder.build(planned, theme, c)
        if (c.stopReason != null) return SceneResult(null, listOf(Merfolk.stopDiagnostic(c)))
        return SceneResult(scene, emptyList())
    }

    /** The answer of a family that does not draw yet: no scene, and an internal error naming it. */
    fun notDrawnYet(what: String): SceneResult =
        SceneResult(null, listOf(Merfolk.internalErrorDiagnostic("$what are not drawn yet")))
}
