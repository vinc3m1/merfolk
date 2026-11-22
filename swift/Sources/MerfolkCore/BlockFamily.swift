// The block diagram family's entry points: internal. Port changes line by line to BlockFamily.kt.
//
// Its lexer and parser are BlockLexer.swift and BlockParser.swift, its model BlockModel.swift, its
// shapes BlockShapes.swift, its layout BlockLayout.swift and its scene BlockScene.swift. `Families`
// and `DiagramModel` call only what is below.

enum BlockFamily {
    /// The family parses and draws its diagrams.
    static let supported = true

    /// A `style` statement for a block Mermaid's database does not hold yet (not declared before it, or
    /// a list of ids, which Mermaid looks up as one): Mermaid's addStyle2Node throws a TypeError, so
    /// Mermaid rejects the source. Lenient mode skips the statement.
    static var styleUnknownBlock: DiagnosticCode { DiagnosticCode.family("MF1641") }

    /// Something Mermaid parses but its renderer cannot draw, which merfolk draws its own way: `columns 0`
    /// (laid out as `columns auto`), a link to or from a diamond (Mermaid's diamond has no edge clipping
    /// for block diagrams). A warning in both modes.
    static var notDrawnByMermaid: DiagnosticCode { DiagnosticCode.family("MF2641") }

    /// The family's own diagnostic codes, in registry order. Its range in conformance/diagnostics.md is
    /// MF1640-MF1659, MF2640-MF2659, MF3640-MF3659, MF4640-MF4659.
    static var codes: [DiagnosticCode] { [styleUnknownBlock, notDrawnByMermaid] }

    /// The family's settings: the `block:` object of the frontmatter `config:` and of directives, where
    /// Mermaid moves a directive's top-level `config`. merfolk reads `padding`.
    static func configSection() -> ConfigSection { BlockConfigSection() }

    /// Parses `context`'s source, which Mermaid detects as a block diagram.
    static func parse(_ context: ParseContext) -> ParseResult { BlockParser(context).parse() }

    /// `Merfolk.scene` for `model`.
    static func scene(
        _ model: BlockModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?
    ) -> SceneResult {
        BlockScene.scene(model, measurer, theme, control, viewport, policy)
    }

    /// `EstimatedSize.of` for `model`, before it is fitted to a width.
    static func estimate(_ model: BlockModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        BlockScene.estimate(model, viewport, policy)
    }

    /// The element ids of `model`'s scene, in its element-table order (the drawn blocks, then the drawn edges).
    static func elementIds(_ model: BlockModel) -> [String] { BlockScene.elementIds(model) }
}
