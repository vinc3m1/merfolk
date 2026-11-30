// The architecture diagram family's entry points: internal. Port changes line by line to
// ArchitectureFamily.kt.
//
// Its lexer and parser are ArchitectureParser.swift (Mermaid 12.2.0's Langium grammar and
// ArchitectureDB's checks), its model ArchitectureModel.swift, its grid placement
// ArchitectureLayout.swift (Pele's), its geometry and scene ArchitectureScene.swift, its built-in icons
// ArchitectureIcons.swift. `Families` and `DiagramModel` call only what is below.

enum ArchitectureFamily: DiagramFamily {
    typealias Model = ArchitectureModel

    static let diagramType = DiagramType.architecture
    static let corpusName = "architecture"
    static let mermaidIds: [String] = ["architecture"]
    static let displayName = "Architecture diagram"
    static let nodeRole = ElementRole.service
    static let clusterRole = ElementRole.group
    static let summaryNouns: [SummaryNoun] = [
        SummaryNoun(.service, "service", "services"),
        SummaryNoun(.edge, "connection", "connections"),
        SummaryNoun(.group, "group", "groups"),
    ]
    static let codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(720, 20)

    static func model(_ model: DiagramModel) -> ArchitectureModel? { if case .architecture(let m) = model { m } else { nil } }

    static func wrap(_ model: ArchitectureModel) -> DiagramModel { .architecture(model) }

    static var codes: [DiagnosticCode] { [ArchitectureParser.invalidId, ArchitectureParser.invalidEdge, ArchitectureParser.invalidAlignment] }

    /// The family's settings: the `architecture:` object of the frontmatter `config:` and of directives.
    static func configSection() -> ConfigSection { ArchitectureConfigSection() }

    /// Parses `context`'s source, which Mermaid detects as an architecture diagram.
    static func parse(_ context: ParseContext) -> ParseResult { ArchitectureParser(context).parse() }

    /// `Merfolk.scene` for `model`.
    static func scene(
        _ model: ArchitectureModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?, now: Double?
    ) -> SceneResult {
        ArchitectureScene.scene(model, measurer, theme, control, viewport, policy, prior)
    }

    /// `EstimatedSize.of` for `model`, before it is fitted to a width: no text measured.
    static func estimate(_ model: ArchitectureModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        ArchitectureScene.estimate(model, viewport, policy)
    }

    /// The element ids of `model`'s scene, in its element-table order: the nodes, the edges, then the groups.
    static func elementIds(_ model: ArchitectureModel) -> [String] {
        var ids: [String] = []
        ids.reserveCapacity(model.nodes.count + model.edges.count + model.groups.count)
        for n in model.nodes { ids.append(n.elementId) }
        for e in model.edges { ids.append(e.elementId) }
        for g in model.groups { ids.append(g.elementId) }
        return ids
    }

    /// A diagram of more than one node: its grid may turn across its diagonal.
    static func canFlip(_ model: ArchitectureModel) -> Bool { model.nodes.count > 1 }

    static func longLabels(_ model: ArchitectureModel, _ labels: inout LongLabels) {
        for g in model.groups { labels.check(g.range, g.title) }
        for n in model.nodes { labels.check(n.range, n.title, n.iconText) }
        for e in model.edges { labels.check(e.range, e.title) }
        labels.check(nil, model.title, model.frontmatterTitle)
    }

    /// A group's or a service's icon other than Mermaid's five built-in ones (`ArchitectureIcons`): an icon
    /// pack's, which merfolk never fetches; it draws a plain square in a group's title, and a square with
    /// the icon's name for a service.
    static func notDrawn(_ model: ArchitectureModel, _ out: inout NotDrawn) {
        for g in model.groups {
            guard let icon = g.icon else { continue }
            if !ArchitectureIcons.isBuiltIn(icon) { out.icon(g.range, icon, "a plain square in its place") }
        }
        for n in model.nodes {
            guard let icon = n.icon else { continue }
            if !ArchitectureIcons.isBuiltIn(icon) { out.icon(n.range, icon, "a square with its name in its place") }
        }
    }
}
