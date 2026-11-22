// The quadrant chart family's entry points: internal. Port changes line by line to QuadrantFamily.kt.
//
// Its lexer and parser are QuadrantLexer.swift and QuadrantParser.swift, its model QuadrantModel.swift,
// its layout and scene QuadrantScene.swift. `Families` and `DiagramModel` call only what is below.

enum QuadrantFamily {
    /// The family parses and draws its diagrams.
    static let supported = true

    /// A point or `classDef` style Mermaid's quadrant database throws on: a value its check turns away
    /// (`radius: x`, `color: red`, `stroke-width: 2`) or a style it does not have (`fill: #fff`).
    static var invalidPointStyle: DiagnosticCode { DiagnosticCode.family("MF1601") }

    /// The family's own diagnostic codes, in registry order. Its range in conformance/diagnostics.md is
    /// MF1600-MF1699, MF2600-MF2699, MF3600-MF3699, MF4600-MF4699.
    static var codes: [DiagnosticCode] { [invalidPointStyle] }

    /// The family's settings: the `quadrantChart:` object of the frontmatter `config:` and of
    /// directives, where Mermaid moves a directive's top-level `config`. merfolk reads none yet (`MF2008`).
    static func configSection() -> ConfigSection { IgnoredConfigSection("quadrantChart", "quadrantChart") }

    /// Parses `context`'s source, which Mermaid detects as a quadrant chart.
    static func parse(_ context: ParseContext) -> ParseResult { QuadrantParser(context).parse() }

    /// `Merfolk.scene` for `model`.
    static func scene(
        _ model: QuadrantModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?
    ) -> SceneResult {
        QuadrantScene.scene(model, measurer, theme, control, viewport, policy)
    }

    /// `EstimatedSize.of` for `model`, before it is fitted to a width.
    static func estimate(_ model: QuadrantModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        QuadrantScene.estimate(model, viewport, policy)
    }

    /// The element ids of `model`'s scene, in its element-table order: the points drawn (not those whose
    /// coordinates land off the chart), the x and y axes when they have labels, then the four quadrants.
    static func elementIds(_ model: QuadrantModel) -> [String] {
        var ids: [String] = []
        for p in model.points where QuadrantScene.drawn(p) { ids.append(p.elementId) }
        if !model.xAxisLeft.isEmpty || !model.xAxisRight.isEmpty { ids.append("axis:x") }
        if !model.yAxisBottom.isEmpty || !model.yAxisTop.isEmpty { ids.append("axis:y") }
        for k in 1...4 { ids.append("quadrant:" + String(k)) }
        return ids
    }
}
