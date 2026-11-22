// The class diagram family's entry points: internal. Port changes line by line to ClassFamily.kt.
//
// `Families` and `DiagramModel` call only what is below; keep the signatures. The family itself is
// in Class*.swift: the lexer and parser (ClassLexer.swift, ClassParser.swift, on `ParseContext` and
// `MermaidLexing`), the model (ClassModel.swift), member and entity text (ClassText.swift,
// ClassEntityText.swift), and the layout, scene and size guess (ClassScene.swift, with `SceneMarkers`
// and `SceneText`). Its config section is in ClassParser.swift, and its diagnostic codes are listed here.

enum ClassFamily {
    /// The family parses its diagrams: the conformance runners compare its oracle fixtures with
    /// Mermaid's database instead of counting them as `unsupported-family`.
    static let supported = true

    /// The family's own diagnostic codes, in registry order: they join `DiagnosticCode.all`. Its range
    /// in conformance/diagnostics.md is MF1300-MF1399, MF2300-MF2399, MF3300-MF3399, MF4300-MF4399.
    static let codes: [DiagnosticCode] = [ClassParser.classNotDeclared, ClassParser.invalidMethod]

    /// The family's settings: the `class:` object of the frontmatter `config:` and of directives.
    /// Mermaid moves a directive's top-level `config` to `classDiagram`.
    static func configSection() -> ConfigSection { ClassConfigSection() }

    /// Parses `context`'s source, which Mermaid detects as a class diagram (`ParseContext.detected`
    /// has the header word). Strict mode must accept and reject as Mermaid 12.2.0 does; lenient mode
    /// skips bad statements with a warning.
    static func parse(_ context: ParseContext) -> ParseResult { ClassParser(context).parse() }

    /// `Merfolk.scene` for `model`: measure, lay out and build the scene, or say why not.
    static func scene(
        _ model: ClassModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?
    ) -> SceneResult {
        ClassScene.scene(model, measurer, theme, control, viewport: viewport, policy: policy, prior: prior)
    }

    /// `EstimatedSize.of` for `model`, before it is fitted to a width: counts only, no text measured.
    static func estimate(_ model: ClassModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        ClassScene.estimate(model, viewport: viewport, policy: policy)
    }

    /// `model` drawn in `direction`, for the streaming session's direction hold.
    static func withDirection(_ model: ClassModel, _ direction: FlowDirection) -> ClassModel { model.withDirection(direction) }
}
