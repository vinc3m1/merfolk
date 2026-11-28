// The one place that knows every diagram family: internal. Port changes line by line to Families.kt.
//
// Each family has its own entry points in its own file (FlowParser and the flowchart's planner and
// scene for flowcharts; one <Name>Family.swift for each other family, such as SequenceFamily.swift or
// PieFamily.swift), and its model in its own file (FlowchartModel.swift, then one <Name>Model.swift for
// each other family). Everything is wired here and in DiagramModel, so a family adds
// code to its own files and a line here.

enum Families {
    /// Parses `source`: the source length limit, Mermaid's preprocessing, Mermaid's detectType, then
    /// the family's parser. A source no detector matches goes to the flowchart parser, which reports
    /// it as an `MF1001` unknown diagram type (Mermaid's `UnknownDiagramError`) unless it is a
    /// flowchart after all; a diagram type merfolk has no family for is an `MF1001` naming it. Nil when an index was out of range (Kotlin throws there;
    /// `Merfolk.parse` reports the same MF9001).
    static func parse(_ text: String, _ mode: ParseMode, _ limits: Limits, _ control: Control) -> ParseResult? {
        guard let result = parseFamily(text, mode, limits, control) else { return nil }
        guard let model = result.model else { return result }
        let long = longLabels(model)
        if long.isEmpty { return result }
        return ParseResult(model: model, diagnostics: result.diagnostics + long, statements: result.statements)
    }

    private static func parseFamily(_ text: String, _ mode: ParseMode, _ limits: Limits, _ control: Control) -> ParseResult? {
        if let tooLong = ParseContext.sourceTooLong(text, limits) { return tooLong }
        let source = Array(text.utf16)
        let src = MermaidSource(source)
        guard let detected = DiagramDetector.detect(src.detectionText, src.text) else {
            return flowchart(source, mode, limits, control, src, detected: false)
        }
        let result: ParseResult
        let context: ParseContext
        switch detected.family {
        case .flowchart:
            return flowchart(source, mode, limits, control, src)
        case .sequence:
            context = ParseContext(source, mode, limits, control, src, detected)
            result = SequenceFamily.parse(context)
        case .state:
            context = ParseContext(source, mode, limits, control, src, detected)
            result = StateFamily.parse(context)
        case .classDiagram:
            context = ParseContext(source, mode, limits, control, src, detected)
            result = ClassFamily.parse(context)
        case .er:
            context = ParseContext(source, mode, limits, control, src, detected)
            result = ErFamily.parse(context)
        case .pie:
            context = ParseContext(source, mode, limits, control, src, detected)
            result = PieFamily.parse(context)
        case .gantt:
            context = ParseContext(source, mode, limits, control, src, detected)
            result = GanttFamily.parse(context)
        case .mindmap:
            context = ParseContext(source, mode, limits, control, src, detected)
            result = MindmapFamily.parse(context)
        case .timeline:
            context = ParseContext(source, mode, limits, control, src, detected)
            result = TimelineFamily.parse(context)
        case .gitGraph:
            context = ParseContext(source, mode, limits, control, src, detected)
            result = GitGraphFamily.parse(context)
        case .journey:
            context = ParseContext(source, mode, limits, control, src, detected)
            result = JourneyFamily.parse(context)
        case .quadrant:
            context = ParseContext(source, mode, limits, control, src, detected)
            result = QuadrantFamily.parse(context)
        case .xyChart:
            context = ParseContext(source, mode, limits, control, src, detected)
            result = XyChartFamily.parse(context)
        case .radar:
            context = ParseContext(source, mode, limits, control, src, detected)
            result = RadarFamily.parse(context)
        case .sankey:
            context = ParseContext(source, mode, limits, control, src, detected)
            result = SankeyFamily.parse(context)
        case .block:
            context = ParseContext(source, mode, limits, control, src, detected)
            result = BlockFamily.parse(context)
        case .packet:
            context = ParseContext(source, mode, limits, control, src, detected)
            result = PacketFamily.parse(context)
        case .architecture:
            context = ParseContext(source, mode, limits, control, src, detected)
            result = ArchitectureFamily.parse(context)
        case .kanban:
            context = ParseContext(source, mode, limits, control, src, detected)
            result = KanbanFamily.parse(context)
        case .requirement:
            context = ParseContext(source, mode, limits, control, src, detected)
            result = RequirementFamily.parse(context)
        case .c4:
            context = ParseContext(source, mode, limits, control, src, detected)
            result = C4Family.parse(context)
        case nil:
            // The type's own config key, if it has one, is where its settings would be.
            let id = detected.mermaidId
            context = ParseContext(source, mode, limits, control, src, detected)
            result = context.unsupportedFamily(IgnoredConfigSection(id, id))
        }
        return context.faulted ? nil : result
    }

    private static func flowchart(
        _ source: [UInt16], _ mode: ParseMode, _ limits: Limits, _ control: Control, _ src: MermaidSource, detected: Bool = true
    ) -> ParseResult? {
        let parser = FlowParser(units: source, mode, limits, control, prepared: src, detected: detected)
        let result = parser.parse()
        return parser.faulted ? nil : result
    }

    /// `MF3011` warnings for `model`'s texts past the label length limit (``LabelLength``), which are drawn
    /// cut (a Markdown label's text as its lexer is given it, `lexed`): one per element with such a text,
    /// over the element's range, in model order, then one over 0..0 for each diagram-level text (a
    /// title, an axis or a quadrant's name, a section).
    static func longLabels(_ model: DiagramModel) -> [Diagnostic] {
        var w = LongLabels()
        switch model {
        case .flowchart(let m):
            for n in m.nodes { w.check(n.range, n.labelMarkdown.map(lexed) ?? n.label) }
            for e in m.edges { w.check(e.range, e.labelMarkdown.map(lexed) ?? e.label) }
            for c in m.clusters { w.check(c.range, c.titleMarkdown.map(lexed) ?? c.title) }
        case .sequence(let m):
            for p in m.participants { w.check(p.range, p.label) }
            for b in m.boxes { w.check(b.range, b.name) }
            for e in m.events { w.check(e.range, e.text) }
            w.check(nil, m.title, m.frontmatterTitle)
        case .state(let m):
            for n in m.nodes { w.check(n.range, [n.label] + n.descriptions) }
            for e in m.edges { w.check(e.range, e.label) }
            w.check(nil, m.title)
        case .classDiagram(let m):
            for c in m.classes {
                var texts: [String?] = [c.label]
                for x in c.members { texts.append(x.displayText) }
                for x in c.methods { texts.append(x.displayText) }
                for a in c.annotations { texts.append(a) }
                w.check(c.range, texts)
            }
            for r in m.relations { w.check(r.range, r.title, r.title1, r.title2) }
            for n in m.notes { w.check(n.range, n.text) }
            for n in m.namespaces { w.check(n.range, n.label) }
            for i in m.interfaces { w.check(i.range, i.label) }
            w.check(nil, m.title)
        case .er(let m):
            for e in m.entities {
                var texts: [String?] = [e.label]
                for a in e.attributes {
                    texts.append(a.type)
                    texts.append(a.name)
                    texts.append(a.comment)
                }
                w.check(e.range, texts)
            }
            for r in m.relationships { w.check(r.range, r.role) }
            for s in m.subgraphs { w.check(s.range, s.title) }
            w.check(nil, m.title)
        case .pie(let m):
            for s in m.sections { w.check(s.range, s.label) }
            w.check(nil, m.title, m.frontmatterTitle)
        case .gantt(let m):
            for t in m.tasks { w.check(t.range, t.label) }
            w.check(nil, m.sections)
            w.check(nil, m.title, m.diagramTitle)
        case .mindmap(let m):
            for n in m.nodes { w.check(n.range, lexed(n.label)) }
            w.check(nil, m.title)
        case .timeline(let m):
            for s in m.sections { w.check(s.range, s.name) }
            for p in m.periods {
                w.check(p.range, p.text)
                for e in p.events { w.check(e.range, e.text) }
            }
            w.check(nil, m.title, m.frontmatterTitle)
        case .gitGraph(let m):
            // A commit's message is not drawn; its id is, unless Mermaid leaves it out.
            for c in m.commits { w.check(c.range, [GitGraphScene.labelled(m, c) ? c.id : nil] + c.tags) }
            for b in m.branches { w.check(b.range, b.name) }
            w.check(nil, m.title, m.frontmatterTitle)
        case .journey(let m):
            for t in m.tasks { w.check(t.range, [t.name] + t.people) }
            w.check(nil, m.sections)
            w.check(nil, m.title, m.frontmatterTitle)
        case .quadrant(let m):
            for p in m.points { w.check(p.range, p.label) }
            w.check(nil, m.quadrants)
            w.check(nil, m.xAxisLeft, m.xAxisRight, m.yAxisBottom, m.yAxisTop)
            w.check(nil, m.title, m.frontmatterTitle)
        case .xyChart(let m):
            for p in m.plots { w.check(p.range, p.title) }
            w.check(nil, [m.xAxis.title, m.yAxis.title] + m.xAxis.categories)
            w.check(nil, m.title, m.frontmatterTitle)
        case .radar(let m):
            for a in m.axes { w.check(a.range, a.label) }
            for c in m.curves { w.check(c.range, c.label) }
            w.check(nil, m.title, m.frontmatterTitle)
        case .sankey(let m):
            for n in m.nodes { w.check(n.range, n.id) }
            w.check(nil, m.frontmatterTitle)
        case .block(let m):
            for n in m.nodes { w.check(n.range, n.label) }
            for e in m.edges { w.check(e.range, e.label) }
            w.check(nil, m.frontmatterTitle)
        case .packet(let m):
            for f in m.fields { w.check(f.range, f.label) }
            w.check(nil, m.title, m.frontmatterTitle)
        case .architecture(let m):
            for g in m.groups { w.check(g.range, g.title) }
            for n in m.nodes { w.check(n.range, n.title, n.iconText) }
            for e in m.edges { w.check(e.range, e.title) }
            w.check(nil, m.title, m.frontmatterTitle)
        case .kanban(let m):
            for c in m.columns {
                w.check(c.item.range, lexed(c.item.label))
                for card in c.cards { w.check(card.range, lexed(card.label), card.ticket, card.assigned) }
            }
            w.check(nil, m.title)
        case .requirement(let m):
            for r in m.requirements { w.check(r.range, r.name, r.type, r.requirementId, r.text, r.risk, r.verifyMethod) }
            for e in m.elements { w.check(e.range, e.name, e.type, e.docRef) }
            for r in m.relationships { w.check(r.range, r.type) }
            w.check(nil, m.title)
        case .c4(let m):
            for e in m.elements { w.check(e.range, e.fields.map { $0.value.text }) }
            for b in m.boundaries { w.check(b.range, b.fields.map { $0.value.text }) }
            for r in m.rels { w.check(r.range, r.fields.map { $0.value.text }) }
            w.check(nil, m.title, m.frontmatterTitle)
        }
        return w.diagnostics
    }

    /// What `MarkdownLabel.parse` is given for a Markdown label written `raw`, trimmed and with `<br>` a
    /// line break, which is what its cut is made on: a label past the limit only by its `<br>`s is drawn
    /// whole. Never longer than `raw`, so a short one is `raw` itself.
    private static func lexed(_ raw: String) -> String {
        LabelLength.isLong(raw) ? MermaidLexing.breakLines(MermaidLexing.jsTrim(raw)) : raw
    }

    /// `longLabels`' list: one warning per call that has a text past the limit.
    private struct LongLabels {
        var diagnostics: [Diagnostic] = []

        mutating func check(_ range: SourceRange?, _ texts: String?...) { check(range, texts) }

        mutating func check(_ range: SourceRange?, _ texts: [String?]) {
            for t in texts {
                guard let t, LabelLength.isLong(t) else { continue }
                diagnostics.append(
                    Diagnostic(
                        code: .labelTooLong, severity: .warning,
                        message: "A label is longer than the limit of \(LabelLength.maxLength) characters; it is drawn cut, ending in …",
                        range: range ?? SourceRange(start: 0, end: 0, startLine: 1, startColumn: 1, endLine: 1, endColumn: 1)
                    )
                )
                return
            }
        }
    }

    /// The scene for `model`: `Merfolk.scene`'s work, by family. `now` is the host's clock, for Gantt charts.
    static func scene(
        _ model: DiagramModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?, now: Double? = nil
    ) -> SceneResult {
        switch model {
        case .flowchart(let m): flowchartScene(m, measurer, theme, control, viewport: viewport, policy: noTranscript(policy), prior: prior)
        case .sequence(let m): SequenceFamily.scene(m, measurer, theme, control, viewport: viewport, policy: policy, prior: prior)
        case .state(let m): StateFamily.scene(m, measurer, theme, control, viewport: viewport, policy: noTranscript(policy), prior: prior)
        case .classDiagram(let m): ClassFamily.scene(m, measurer, theme, control, viewport: viewport, policy: noTranscript(policy), prior: prior)
        case .er(let m): ErFamily.scene(m, measurer, theme, control, viewport: viewport, policy: noTranscript(policy), prior: prior)
        case .pie(let m): PieFamily.scene(m, measurer, theme, control, viewport: viewport, policy: noTranscript(policy), prior: prior)
        case .gantt(let m):
            GanttFamily.scene(m, measurer, theme, control, viewport: viewport, policy: noTranscript(policy), prior: prior, now: now)
        case .mindmap(let m): MindmapFamily.scene(m, measurer, theme, control, viewport: viewport, policy: noTranscript(policy), prior: prior)
        case .timeline(let m): TimelineFamily.scene(m, measurer, theme, control, viewport: viewport, policy: noTranscript(policy), prior: prior)
        case .gitGraph(let m): GitGraphFamily.scene(m, measurer, theme, control, viewport: viewport, policy: noTranscript(policy), prior: prior)
        case .journey(let m): JourneyFamily.scene(m, measurer, theme, control, viewport: viewport, policy: noTranscript(policy), prior: prior)
        case .quadrant(let m): QuadrantFamily.scene(m, measurer, theme, control, viewport: viewport, policy: noTranscript(policy), prior: prior)
        case .xyChart(let m): XyChartFamily.scene(m, measurer, theme, control, viewport: viewport, policy: noTranscript(policy), prior: prior)
        case .radar(let m): RadarFamily.scene(m, measurer, theme, control, viewport: viewport, policy: noTranscript(policy), prior: prior)
        case .sankey(let m): SankeyFamily.scene(m, measurer, theme, control, viewport: viewport, policy: noTranscript(policy), prior: prior)
        case .block(let m): BlockFamily.scene(m, measurer, theme, control, viewport: viewport, policy: noTranscript(policy), prior: prior)
        case .packet(let m): PacketFamily.scene(m, measurer, theme, control, viewport: viewport, policy: noTranscript(policy), prior: prior)
        case .architecture(let m):
            ArchitectureFamily.scene(m, measurer, theme, control, viewport: viewport, policy: noTranscript(policy), prior: prior)
        case .kanban(let m): KanbanFamily.scene(m, measurer, theme, control, viewport: viewport, policy: noTranscript(policy), prior: prior)
        case .requirement(let m):
            RequirementFamily.scene(m, measurer, theme, control, viewport: viewport, policy: noTranscript(policy), prior: prior)
        case .c4(let m): C4Family.scene(m, measurer, theme, control, viewport: viewport, policy: noTranscript(policy), prior: prior)
        }
    }

    /// The size guess for `model` laid out for `viewport` under `policy`, before it is fitted to a width.
    static func estimate(_ model: DiagramModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        switch model {
        case .flowchart(let m): EstimatedSize.ofFlowchart(m, viewport: viewport, policy: noTranscript(policy))
        case .sequence(let m): SequenceFamily.estimate(m, viewport: viewport, policy: policy)
        case .state(let m): StateFamily.estimate(m, viewport: viewport, policy: noTranscript(policy))
        case .classDiagram(let m): ClassFamily.estimate(m, viewport: viewport, policy: noTranscript(policy))
        case .er(let m): ErFamily.estimate(m, viewport: viewport, policy: noTranscript(policy))
        case .pie(let m): PieFamily.estimate(m, viewport: viewport, policy: noTranscript(policy))
        case .gantt(let m): GanttFamily.estimate(m, viewport: viewport, policy: noTranscript(policy))
        case .mindmap(let m): MindmapFamily.estimate(m, viewport: viewport, policy: noTranscript(policy))
        case .timeline(let m): TimelineFamily.estimate(m, viewport: viewport, policy: noTranscript(policy))
        case .gitGraph(let m): GitGraphFamily.estimate(m, viewport: viewport, policy: noTranscript(policy))
        case .journey(let m): JourneyFamily.estimate(m, viewport: viewport, policy: noTranscript(policy))
        case .quadrant(let m): QuadrantFamily.estimate(m, viewport: viewport, policy: noTranscript(policy))
        case .xyChart(let m): XyChartFamily.estimate(m, viewport: viewport, policy: noTranscript(policy))
        case .radar(let m): RadarFamily.estimate(m, viewport: viewport, policy: noTranscript(policy))
        case .sankey(let m): SankeyFamily.estimate(m, viewport: viewport, policy: noTranscript(policy))
        case .block(let m): BlockFamily.estimate(m, viewport: viewport, policy: noTranscript(policy))
        case .packet(let m): PacketFamily.estimate(m, viewport: viewport, policy: noTranscript(policy))
        case .architecture(let m): ArchitectureFamily.estimate(m, viewport: viewport, policy: noTranscript(policy))
        case .kanban(let m): KanbanFamily.estimate(m, viewport: viewport, policy: noTranscript(policy))
        case .requirement(let m): RequirementFamily.estimate(m, viewport: viewport, policy: noTranscript(policy))
        case .c4(let m): C4Family.estimate(m, viewport: viewport, policy: noTranscript(policy))
        }
    }

    /// Only sequence diagrams have a transcript: the other families draw `.transcript` as `.adaptive`.
    private static func noTranscript(_ policy: LayoutPolicy) -> LayoutPolicy {
        policy == .transcript ? .adaptive : policy
    }

    /// `model` drawn in `direction` instead of its own, for the streaming session's direction hold.
    /// Only called for a model whose `DiagramModel.direction` is not nil.
    static func withDirection(_ model: DiagramModel, _ direction: FlowDirection) -> DiagramModel {
        switch model {
        case .flowchart(let m):
            // Kept as the flowchart session always made it: the held model has the nodes, edges and
            // clusters only (styles and config come back with the final update).
            .flowchart(FlowchartModel(direction: direction, nodes: m.nodes, edges: m.edges, clusters: m.clusters))
        case .sequence(let m): .sequence(SequenceFamily.withDirection(m, direction))
        case .state(let m): .state(StateFamily.withDirection(m, direction))
        case .classDiagram(let m): .classDiagram(ClassFamily.withDirection(m, direction))
        case .er(let m): .er(ErFamily.withDirection(m, direction))
        // A pie chart has no direction, so the session never holds one for it.
        case .pie: model
        case .gantt(let m): .gantt(GanttFamily.withDirection(m, direction))
        case .mindmap(let m): .mindmap(MindmapFamily.withDirection(m, direction))
        case .timeline(let m): .timeline(TimelineFamily.withDirection(m, direction))
        case .gitGraph(let m): .gitGraph(GitGraphFamily.withDirection(m, direction))
        // Nor do user journeys, quadrant charts, XY charts and radar charts.
        case .journey: model
        case .quadrant: model
        case .xyChart: model
        case .radar: model
        // Nor does a Sankey diagram: it always flows left to right.
        case .sankey: model
        // Nor do block diagrams.
        case .block: model
        // Nor do packet and architecture diagrams.
        case .packet: model
        case .architecture: model
        // Nor do kanban boards.
        case .kanban: model
        case .requirement(let m): .requirement(RequirementFamily.withDirection(m, direction))
        // Nor do C4 diagrams.
        case .c4: model
        }
    }

    /// Whether `family` parses its diagrams yet (each stub family's `supported`; flowcharts always).
    static func isSupported(_ family: DiagramFamily) -> Bool {
        switch family {
        case .flowchart: true
        case .sequence: SequenceFamily.supported
        case .state: StateFamily.supported
        case .classDiagram: ClassFamily.supported
        case .er: ErFamily.supported
        case .pie: PieFamily.supported
        case .gantt: GanttFamily.supported
        case .mindmap: MindmapFamily.supported
        case .timeline: TimelineFamily.supported
        case .gitGraph: GitGraphFamily.supported
        case .journey: JourneyFamily.supported
        case .quadrant: QuadrantFamily.supported
        case .xyChart: XyChartFamily.supported
        case .radar: RadarFamily.supported
        case .sankey: SankeyFamily.supported
        case .block: BlockFamily.supported
        case .packet: PacketFamily.supported
        case .architecture: ArchitectureFamily.supported
        case .kanban: KanbanFamily.supported
        case .requirement: RequirementFamily.supported
        case .c4: C4Family.supported
        }
    }

    /// Every family's own diagnostic codes, in registry order (the shared ones are in `DiagnosticCode.all` first).
    static var familyCodes: [DiagnosticCode] {
        SequenceFamily.codes + StateFamily.codes + ClassFamily.codes + ErFamily.codes + PieFamily.codes
            + GanttFamily.codes + MindmapFamily.codes + TimelineFamily.codes + GitGraphFamily.codes + JourneyFamily.codes
            + QuadrantFamily.codes + XyChartFamily.codes + RadarFamily.codes + SankeyFamily.codes + BlockFamily.codes
            + PacketFamily.codes + ArchitectureFamily.codes + KanbanFamily.codes + RequirementFamily.codes + C4Family.codes
    }

    /// The flowchart's stages 3 to 5: the planner, then the scene builder.
    private static func flowchartScene(
        _ flowchart: FlowchartModel, _ measurer: any TextMeasurer, _ theme: Theme, _ c: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?
    ) -> SceneResult {
        let outcome = Planner(theme).run(flowchart, measurer, c, viewport: viewport, policy: policy, prior: prior)
        if c.stopReason != nil { return SceneResult(nil, [Merfolk.stopDiagnostic(c)]) }
        guard let planned = outcome.planned else {
            if let tooLarge = outcome.tooLarge {
                return SceneResult(nil, [Merfolk.tooLargeDiagnostic(flowchart, tooLarge)])
            }
            return SceneResult(nil, [Merfolk.layoutFailedDiagnostic(outcome.error, Merfolk.diagramRange(flowchart))])
        }
        let scene = SceneBuilder.build(planned, theme, c)
        if c.stopReason != nil { return SceneResult(nil, [Merfolk.stopDiagnostic(c)]) }
        return SceneResult(scene, [])
    }

    /// The answer of a family that does not draw yet: no scene, and an internal error naming it.
    static func notDrawnYet(_ what: String) -> SceneResult {
        SceneResult(nil, [Merfolk.internalErrorDiagnostic("\(what) are not drawn yet")])
    }
}
