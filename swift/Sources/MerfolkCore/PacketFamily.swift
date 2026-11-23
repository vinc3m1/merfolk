// The packet diagram family's entry points: internal. Port changes line by line to PacketFamily.kt.
//
// Its lexer and parser are PacketParser.swift (Mermaid 12.2.0's Langium grammar and PacketDB's
// populate), its model PacketModel.swift, its layout and scene PacketScene.swift (Mermaid's packet
// renderer). `Families` and `DiagramModel` call only what is below.

enum PacketFamily {
    /// The family parses and draws its diagrams.
    static let supported = true

    /// The family's own diagnostic codes, in registry order. Its range in conformance/diagnostics.md is
    /// MF1740-MF1759, MF2740-MF2759, MF3740-MF3759, MF4740-MF4759.
    static var codes: [DiagnosticCode] { [PacketParser.invalidField] }

    /// The family's settings: the `packet:` object of the frontmatter `config:` and of directives.
    static func configSection() -> ConfigSection { PacketConfigSection() }

    /// Parses `context`'s source, which Mermaid detects as a packet diagram.
    static func parse(_ context: ParseContext) -> ParseResult { PacketParser(context).parse() }

    /// `Merfolk.scene` for `model`.
    static func scene(
        _ model: PacketModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?
    ) -> SceneResult {
        PacketScene.scene(model, measurer, theme, control, viewport, policy)
    }

    /// `EstimatedSize.of` for `model`, before it is fitted to a width: no text measured.
    static func estimate(_ model: PacketModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        PacketScene.estimate(model, viewport, policy)
    }

    /// The element ids of `model`'s scene, in its element-table order: one per field.
    static func elementIds(_ model: PacketModel) -> [String] {
        var ids: [String] = []
        ids.reserveCapacity(model.fields.count)
        for f in model.fields { ids.append(f.elementId) }
        return ids
    }
}
