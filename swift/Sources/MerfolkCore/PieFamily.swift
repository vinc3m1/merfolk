// The pie chart family's entry points: internal. Port changes line by line to PieFamily.kt.
//
// The parser is PieParser.swift (Mermaid 12.2.0's Langium grammar and PieDB), the model
// PieModel.swift, the scene PieScene.swift (Mermaid's pieRenderer.ts, with slice arcs drawn without
// trigonometry). `Families` and `DiagramModel` call only what is below.

enum PieFamily {
    /// Pie charts parse and draw.
    static let supported = true

    /// The family's own diagnostic codes, in registry order: they join `DiagnosticCode.all`. Its range
    /// in conformance/diagnostics.md is MF1500-MF1599, MF2500-MF2599, MF3500-MF3599, MF4500-MF4599.
    static let codes: [DiagnosticCode] = [PieParser.negativeValue]

    /// The family's settings: the `pie:` object of the frontmatter `config:` and of directives.
    static func configSection() -> ConfigSection { PieConfigSection() }

    /// Parses `context`'s source, which Mermaid detects as a pie chart. Strict mode accepts and rejects
    /// as Mermaid 12.2.0 does; lenient mode skips bad statements with a warning.
    static func parse(_ context: ParseContext) -> ParseResult { PieParser(context).parse() }

    /// `Merfolk.scene` for `model`: measure, lay out and build the scene, or say why not.
    static func scene(
        _ model: PieModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?
    ) -> SceneResult {
        PieScene.scene(model, measurer, theme, control, viewport, policy)
    }

    /// `EstimatedSize.of` for `model`, before it is fitted to a width: counts only, no text measured.
    static func estimate(_ model: PieModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        PieScene.estimate(model, viewport, policy)
    }

    /// The element ids of `model`'s scene, in its element-table order: one per section.
    static func elementIds(_ model: PieModel) -> [String] {
        var ids: [String] = []
        ids.reserveCapacity(model.sections.count)
        for s in model.sections { ids.append(s.elementId) }
        return ids
    }
}
