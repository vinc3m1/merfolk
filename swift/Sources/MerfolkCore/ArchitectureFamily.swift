// The architecture diagram family's entry points: internal. Port changes line by line to
// ArchitectureFamily.kt.
//
// Its lexer and parser are ArchitectureParser.swift (Mermaid 12.2.0's Langium grammar and
// ArchitectureDB's checks), its model ArchitectureModel.swift, its grid placement
// ArchitectureLayout.swift (Pele's), its geometry and scene ArchitectureScene.swift, its built-in icons
// ArchitectureIcons.swift. `Families` and `DiagramModel` call only what is below.

enum ArchitectureFamily {
    /// The family parses and draws its diagrams.
    static let supported = true

    /// The family's own diagnostic codes, in registry order. Its range in conformance/diagnostics.md is
    /// MF1720-MF1739, MF2720-MF2739, MF3720-MF3739, MF4720-MF4739.
    static var codes: [DiagnosticCode] { [ArchitectureParser.invalidId, ArchitectureParser.invalidEdge, ArchitectureParser.invalidAlignment] }

    /// The family's settings: the `architecture:` object of the frontmatter `config:` and of directives.
    static func configSection() -> ConfigSection { ArchitectureConfigSection() }

    /// Parses `context`'s source, which Mermaid detects as an architecture diagram.
    static func parse(_ context: ParseContext) -> ParseResult { ArchitectureParser(context).parse() }

    /// `Merfolk.scene` for `model`.
    static func scene(
        _ model: ArchitectureModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?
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
}
