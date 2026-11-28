// The C4 diagram family's entry points: internal. Port changes line by line to C4Family.kt.
//
// Its lexer and parser are C4Lexer.swift and C4Parser.swift, its database C4Db.swift, its settings
// C4Config.swift, its model C4Model.swift, its layout and scene C4Scene.swift. `Families` and
// `DiagramModel` call only what is below.

enum C4Family: DiagramFamily {
    typealias Model = C4Model

    static let diagramType = DiagramType.c4
    static let corpusName = "c4"
    static let mermaidIds: [String] = ["c4"]
    static let displayName = "C4 diagram"
    static let summaryNouns: [SummaryNoun] = [
        SummaryNoun(.element, "element", "elements"),
        SummaryNoun(.rel, "relationship", "relationships"),
        SummaryNoun(.boundary, "boundary", "boundaries"),
    ]
    static let codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(800, 20)

    static func model(_ model: DiagramModel) -> C4Model? { if case .c4(let m) = model { m } else { nil } }

    static func wrap(_ model: C4Model) -> DiagramModel { .c4(model) }

    /// A `direction` line: Mermaid's C4 lexer reads `direction TB` (or `BT`, `RL`, `LR`) anywhere in a line
    /// as a direction token, which no statement takes (and its database has no setDirection), so Mermaid
    /// rejects the source.
    static var directionStatement: DiagnosticCode { DiagnosticCode.family("MF1801") }

    static var codes: [DiagnosticCode] { [directionStatement] }

    /// The family's settings: the `c4:` object of the frontmatter `config:` and of directives (`C4ConfigSection`).
    static func configSection() -> ConfigSection { C4ConfigSection() }

    /// Parses `context`'s source, which Mermaid detects as a C4 diagram.
    static func parse(_ context: ParseContext) -> ParseResult { C4Parser(context).parse() }

    /// `Merfolk.scene` for `model`.
    static func scene(
        _ model: C4Model, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?, now: Double?
    ) -> SceneResult {
        C4Scene.scene(model, measurer, theme, control, viewport, policy)
    }

    /// `EstimatedSize.of` for `model`, before it is fitted to a width.
    static func estimate(_ model: C4Model, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        C4Scene.estimate(model, viewport, policy)
    }

    /// The element ids of `model`'s scene, in its element-table order.
    static func elementIds(_ model: C4Model) -> [String] { C4Scene.elementIds(model) }

    static func longLabels(_ model: C4Model, _ labels: inout LongLabels) {
        for e in model.elements { labels.check(e.range, e.fields.map { $0.value.text }) }
        for b in model.boundaries { labels.check(b.range, b.fields.map { $0.value.text }) }
        for r in model.rels { labels.check(r.range, r.fields.map { $0.value.text }) }
        labels.check(nil, model.title, model.frontmatterTitle)
    }

    static func derivedColors(_ resolved: ResolvedColors, _ base: Palette, dark: Bool) -> [PaletteEntry] {
        C4Scene.derived(resolved, dark)
    }
}
