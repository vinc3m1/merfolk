// The entity relationship diagram family's entry points: internal. A stub until the family lands
// (milestone 5). Port changes line by line to ErFamily.kt.
//
// Extension point: the er family's code goes here and in new files of its own (Er*.swift):
// its parser (on `ParseContext` and `MermaidLexing`), its model (ErModel.swift), its scene (with
// `SceneMarkers` and `SceneText`), its size guess, its config section and its diagnostic codes.
// `Families` and `DiagramModel` call only what is below; keep the signatures.

enum ErFamily {
    /// True once the family parses its diagrams. Until then its parser is the stub below, and the
    /// conformance runners count its oracle fixtures as `unsupported-family`. Set it when the family lands.
    static let supported = false

    /// The family's own diagnostic codes, in registry order: they join `DiagnosticCode.all`. Its range
    /// in conformance/diagnostics.md is MF1400-MF1499, MF2400-MF2499, MF3400-MF3499, MF4400-MF4499.
    static let codes: [DiagnosticCode] = []

    /// The family's settings: the `er:` object of the frontmatter `config:` and of directives.
    /// Mermaid moves a directive's top-level `config` to `er`.
    static func configSection() -> ConfigSection { IgnoredConfigSection("er", "er") }

    /// Parses `context`'s source, which Mermaid detects as a entity relationship diagram (`ParseContext.detected`
    /// has the header word). Strict mode must accept and reject as Mermaid 12.2.0 does; lenient mode
    /// skips bad statements with a warning.
    static func parse(_ context: ParseContext) -> ParseResult { context.unsupportedFamily(configSection()) }

    /// `Merfolk.scene` for `model`: measure, lay out and build the scene, or say why not.
    static func scene(
        _ model: ErModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?
    ) -> SceneResult {
        Families.notDrawnYet("Entity relationship diagrams")
    }

    /// `EstimatedSize.of` for `model`, before it is fitted to a width: counts only, no text measured.
    static func estimate(_ model: ErModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize { .zero }

    /// `model` drawn in `direction`, for the streaming session's direction hold.
    static func withDirection(_ model: ErModel, _ direction: FlowDirection) -> ErModel { model }
}
