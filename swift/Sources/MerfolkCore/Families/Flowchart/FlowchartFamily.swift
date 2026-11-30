// The flowchart family's entry points: internal. Port changes line by line to FlowchartFamily.kt.
//
// The lexer is FlowLexer.swift, the parser FlowParser.swift with ConfigReader.swift, the model
// FlowchartModel.swift, the planner Planner.swift (PlannerAdapt.swift and PlannerViewport.swift for
// phone fit), the layout LayoutFlowchart.swift and the scene SceneBuilder.swift. `Families` calls only
// what is below.

enum FlowchartFamily: DiagramFamily {
    typealias Model = FlowchartModel

    static let diagramType = DiagramType.flowchart
    static let corpusName = "flowchart"
    static let mermaidIds: [String] = ["flowchart-v2", "flowchart-elk"]
    static let displayName = "Flowchart"
    static let summaryNouns: [SummaryNoun] = [
        SummaryNoun(.node, "node", "nodes"),
        SummaryNoun(.edge, "connection", "connections"),
        SummaryNoun(.subgraph, "group", "groups"),
    ]

    /// None: the flowchart's codes are the shared ones, `MFx001` to `MFx099`.
    static let codeBlock: DiagnosticCodeBlock? = nil

    static var codes: [DiagnosticCode] { [] }

    /// The `flowchart:` settings of the frontmatter `config:` and of directives.
    static func configSection() -> ConfigSection { FlowchartConfigSection() }

    static func model(_ model: DiagramModel) -> FlowchartModel? { if case .flowchart(let m) = model { m } else { nil } }

    static func wrap(_ model: FlowchartModel) -> DiagramModel { .flowchart(model) }

    static func parse(_ context: ParseContext) -> ParseResult {
        let parser = FlowParser(units: context.source, context.mode, context.limits, context.control, prepared: context.src)
        let result = parser.parse()
        if parser.faulted { context.fault = true }
        return result
    }

    /// The flowchart's stages 3 to 5: the planner, then the scene builder.
    static func scene(
        _ model: FlowchartModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?, now: Double?
    ) -> SceneResult {
        let outcome = Planner(theme).run(model, measurer, control, viewport: viewport, policy: policy, prior: prior)
        if control.stopReason != nil { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        guard let planned = outcome.planned else {
            if let tooLarge = outcome.tooLarge {
                return SceneResult(nil, [Merfolk.tooLargeDiagnostic(model, tooLarge)])
            }
            return SceneResult(nil, [Merfolk.layoutFailedDiagnostic(outcome.error, Merfolk.diagramRange(model))])
        }
        let scene = SceneBuilder.build(planned, theme, control)
        if control.stopReason != nil { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        return SceneResult(scene, [])
    }

    static func estimate(_ model: FlowchartModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        EstimatedSize.ofFlowchart(model, viewport: viewport, policy: policy)
    }

    /// Kept as the flowchart session always made it: the held model has the nodes, edges and clusters
    /// only (styles and config come back with the final update).
    static func withDirection(_ model: FlowchartModel, _ direction: FlowDirection) -> FlowchartModel {
        FlowchartModel(direction: direction, nodes: model.nodes, edges: model.edges, clusters: model.clusters)
    }

    /// A top level that runs across, no cluster's own direction drawn as it (PlannerAdapt.swift).
    static func canFlip(_ model: FlowchartModel) -> Bool { PlannerAdapt.canFlip(model) }

    static func longLabels(_ model: FlowchartModel, _ labels: inout LongLabels) {
        for n in model.nodes { labels.check(n.range, n.labelMarkdown.map(LongLabels.lexed) ?? n.label) }
        for e in model.edges { labels.check(e.range, e.labelMarkdown.map(LongLabels.lexed) ?? e.label) }
        for c in model.clusters { labels.check(c.range, c.titleMarkdown.map(LongLabels.lexed) ?? c.title) }
    }

    /// A node's shape data `icon` or `img`: merfolk fetches neither, and draws a box with a cross in its place.
    static func notDrawn(_ model: FlowchartModel, _ out: inout NotDrawn) {
        for n in model.nodes {
            guard let asset = n.asset else { continue }
            if let icon = asset.icon {
                out.icon(n.range, icon, "a box with a cross in its place")
            } else if let image = asset.image {
                out.image(n.range, image, "a box with a cross in its place")
            }
        }
    }
}
