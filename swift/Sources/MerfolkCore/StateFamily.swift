// The state diagram family's entry points: internal. A stub until the family lands
// (milestone 5). Port changes line by line to StateFamily.kt.
//
// Extension point: the state family's code goes here and in new files of its own (State*.swift):
// its parser (on `ParseContext` and `MermaidLexing`), its model (StateModel.swift), its scene (with
// `SceneMarkers` and `SceneText`), its size guess, its config section and its diagnostic codes.
// `Families` and `DiagramModel` call only what is below; keep the signatures.

enum StateFamily {
    /// True once the family parses its diagrams. Until then its parser is the stub below, and the
    /// conformance runners count its oracle fixtures as `unsupported-family`. Set it when the family lands.
    static let supported = false

    /// The family's own diagnostic codes, in registry order: they join `DiagnosticCode.all`. Its range
    /// in conformance/diagnostics.md is MF1200-MF1299, MF2200-MF2299, MF3200-MF3299, MF4200-MF4299.
    static let codes: [DiagnosticCode] = []

    /// The family's settings: the `state:` object of the frontmatter `config:` and of directives.
    /// Mermaid moves a directive's top-level `config` to `stateDiagram`.
    static func configSection() -> ConfigSection { IgnoredConfigSection("state", "stateDiagram") }

    /// Parses `context`'s source, which Mermaid detects as a state diagram (`ParseContext.detected`
    /// has the header word). Strict mode must accept and reject as Mermaid 12.2.0 does; lenient mode
    /// skips bad statements with a warning.
    static func parse(_ context: ParseContext) -> ParseResult { context.unsupportedFamily(configSection()) }

    /// `Merfolk.scene` for `model`: measure, lay out and build the scene, or say why not.
    static func scene(
        _ model: StateModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?
    ) -> SceneResult {
        Families.notDrawnYet("State diagrams")
    }

    /// `EstimatedSize.of` for `model`, before it is fitted to a width: counts only, no text measured.
    static func estimate(_ model: StateModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize { .zero }

    /// `model` drawn in `direction`, for the streaming session's direction hold.
    static func withDirection(_ model: StateModel, _ direction: FlowDirection) -> StateModel { model }
}
