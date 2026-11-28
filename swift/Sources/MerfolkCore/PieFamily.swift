// The pie chart family's entry points: internal. Port changes line by line to PieFamily.kt.
//
// The parser is PieParser.swift (Mermaid 12.2.0's Langium grammar and PieDB), the model
// PieModel.swift, the scene PieScene.swift (Mermaid's pieRenderer.ts, with slice arcs drawn without
// trigonometry). `Families` and `DiagramModel` call only what is below.

enum PieFamily: DiagramFamily {
    typealias Model = PieModel

    static let diagramType = DiagramType.pie
    static let corpusName = "pie"
    static let mermaidIds: [String] = ["pie"]
    static let displayName = "Pie chart"
    static let nodeRole = ElementRole.slice
    static let summaryNouns: [SummaryNoun] = [SummaryNoun(.slice, "slice", "slices")]
    static let codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(500, 20)

    static func model(_ model: DiagramModel) -> PieModel? { if case .pie(let m) = model { m } else { nil } }

    static func wrap(_ model: PieModel) -> DiagramModel { .pie(model) }

    static let codes: [DiagnosticCode] = [PieParser.negativeValue]

    /// The family's settings: the `pie:` object of the frontmatter `config:` and of directives.
    static func configSection() -> ConfigSection { PieConfigSection() }

    /// Parses `context`'s source, which Mermaid detects as a pie chart. Strict mode accepts and rejects
    /// as Mermaid 12.2.0 does; lenient mode skips bad statements with a warning.
    static func parse(_ context: ParseContext) -> ParseResult { PieParser(context).parse() }

    /// `Merfolk.scene` for `model`: measure, lay out and build the scene, or say why not.
    static func scene(
        _ model: PieModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?, now: Double?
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

    static func longLabels(_ model: PieModel, _ labels: inout LongLabels) {
        for s in model.sections { labels.check(s.range, s.label) }
        labels.check(nil, model.title, model.frontmatterTitle)
    }

    static func derivedColors(_ resolved: ResolvedColors, _ base: Palette, dark: Bool) -> [PaletteEntry] {
        PieScene.derived(resolved, base)
    }
}
