// The info diagram family's entry points: internal. Port changes line by line to InfoFamily.kt.
//
// The parser is InfoParser.swift (Mermaid 12.2.0's Langium grammar), the model InfoModel.swift, the
// scene InfoScene.swift (Mermaid's infoRenderer.ts). `Families` and `DiagramModel` call only what is
// below.

enum InfoFamily: DiagramFamily {
    typealias Model = InfoModel

    static let diagramType = DiagramType.info
    static let corpusName = "info"
    static let mermaidIds: [String] = ["info"]
    static let displayName = "Info diagram"
    static let summaryNouns: [SummaryNoun] = []
    static let codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(820, 20)

    static func model(_ model: DiagramModel) -> InfoModel? { if case .info(let m) = model { m } else { nil } }

    static func wrap(_ model: InfoModel) -> DiagramModel { .info(model) }

    /// None: every problem an info diagram can have is a shared one.
    static var codes: [DiagnosticCode] { [] }

    /// Mermaid has no info settings: every key of an `info:` object is ignored, with an `MF2008`.
    static func configSection() -> ConfigSection { IgnoredConfigSection("info", "info") }

    /// Parses `context`'s source, which Mermaid detects as an info diagram. Strict mode accepts and
    /// rejects as Mermaid 12.2.0 does; lenient mode skips bad statements with a warning.
    static func parse(_ context: ParseContext) -> ParseResult { InfoParser(context).parse() }

    /// `Merfolk.scene` for `model`: measure, lay out and build the scene, or say why not.
    static func scene(
        _ model: InfoModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?, now: Double?
    ) -> SceneResult {
        InfoScene.scene(model, measurer, theme, control, viewport, policy)
    }

    /// `EstimatedSize.of` for `model`, before it is fitted to a width: counts only, no text measured.
    static func estimate(_ model: InfoModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        InfoScene.estimate(model, viewport, policy)
    }

    /// The element ids of `model`'s scene, in its element-table order: the version text.
    static func elementIds(_ model: InfoModel) -> [String] { [model.elementId] }

    /// The version is never long; the title and accessibility title are not drawn, so none is checked.
    static func longLabels(_ model: InfoModel, _ labels: inout LongLabels) {}
}
