// The C4 diagram family's entry points: internal. Port changes line by line to C4Family.kt.
//
// Its lexer and parser are C4Lexer.swift and C4Parser.swift, its database C4Db.swift, its settings
// C4Config.swift, its model C4Model.swift, its layout and scene C4Scene.swift. `Families` and
// `DiagramModel` call only what is below.

enum C4Family {
    /// The family parses and draws its diagrams.
    static let supported = true

    /// A `direction` line: Mermaid's C4 lexer reads `direction TB` (or `BT`, `RL`, `LR`) anywhere in a line
    /// as a direction token, which no statement takes (and its database has no setDirection), so Mermaid
    /// rejects the source.
    static var directionStatement: DiagnosticCode { DiagnosticCode.family("MF1801") }

    /// The family's own diagnostic codes, in registry order. Its range in conformance/diagnostics.md is
    /// MF1800-MF1819, MF2800-MF2819, MF3800-MF3819, MF4800-MF4819.
    static var codes: [DiagnosticCode] { [directionStatement] }

    /// The family's settings: the `c4:` object of the frontmatter `config:` and of directives (`C4ConfigSection`).
    static func configSection() -> ConfigSection { C4ConfigSection() }

    /// Parses `context`'s source, which Mermaid detects as a C4 diagram.
    static func parse(_ context: ParseContext) -> ParseResult { C4Parser(context).parse() }

    /// `Merfolk.scene` for `model`.
    static func scene(
        _ model: C4Model, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?
    ) -> SceneResult {
        C4Scene.scene(model, measurer, theme, control, viewport, policy)
    }

    /// `EstimatedSize.of` for `model`, before it is fitted to a width.
    static func estimate(_ model: C4Model, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        C4Scene.estimate(model, viewport, policy)
    }

    /// The element ids of `model`'s scene, in its element-table order.
    static func elementIds(_ model: C4Model) -> [String] { C4Scene.elementIds(model) }
}
