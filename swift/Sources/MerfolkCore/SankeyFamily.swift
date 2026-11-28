// The Sankey diagram family's entry points: internal. Port changes line by line to SankeyFamily.kt.
//
// Its parser is SankeyParser.swift, its model SankeyModel.swift, its layout SankeyLayout.swift
// (d3-sankey) and its scene SankeyScene.swift. `Families` and `DiagramModel` call only what is below.

enum SankeyFamily: DiagramFamily {
    typealias Model = SankeyModel

    static let diagramType = DiagramType.sankey
    static let corpusName = "sankey"
    static let mermaidIds: [String] = ["sankey"]
    static let displayName = "Sankey diagram"
    static let summaryNouns: [SummaryNoun] = [SummaryNoun(.node, "node", "nodes"), SummaryNoun(.link, "flow", "flows")]
    static let codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(680, 20)

    static func model(_ model: DiagramModel) -> SankeyModel? { if case .sankey(let m) = model { m } else { nil } }

    static func wrap(_ model: SankeyModel) -> DiagramModel { .sankey(model) }

    static var codes: [DiagnosticCode] { [SankeyScene.circularLink] }

    /// The family's settings: the `sankey:` object of the frontmatter `config:` and of directives.
    static func configSection() -> ConfigSection { SankeyConfigSection() }

    /// Parses `context`'s source, which Mermaid detects as a Sankey diagram.
    static func parse(_ context: ParseContext) -> ParseResult { SankeyParser(context).parse() }

    /// `Merfolk.scene` for `model`.
    static func scene(
        _ model: SankeyModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?, now: Double?
    ) -> SceneResult {
        SankeyScene.scene(model, measurer, theme, control, viewport, policy)
    }

    /// `EstimatedSize.of` for `model`, before it is fitted to a width.
    static func estimate(_ model: SankeyModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        SankeyScene.estimate(model, viewport, policy)
    }

    /// The element ids of `model`'s scene, in its element-table order: the nodes, then the links drawn.
    static func elementIds(_ model: SankeyModel) -> [String] {
        var ids: [String] = []
        for node in model.nodes { ids.append(node.elementId) }
        guard let kept = SankeyScene.keptLinks(model, Control()) else { return ids }
        for k in model.links.indices where k < kept.count && kept[k] { ids.append(model.links[k].elementId) }
        return ids
    }

    static func longLabels(_ model: SankeyModel, _ labels: inout LongLabels) {
        for n in model.nodes { labels.check(n.range, n.id) }
        labels.check(nil, model.frontmatterTitle)
    }

    static func derivedColors(_ resolved: ResolvedColors, _ base: Palette, dark: Bool) -> [PaletteEntry] {
        SankeyScene.derived(resolved, base)
    }
}
