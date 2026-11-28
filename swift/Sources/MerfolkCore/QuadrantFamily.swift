// The quadrant chart family's entry points: internal. Port changes line by line to QuadrantFamily.kt.
//
// Its lexer and parser are QuadrantLexer.swift and QuadrantParser.swift, its model QuadrantModel.swift,
// its layout and scene QuadrantScene.swift. `Families` and `DiagramModel` call only what is below.

enum QuadrantFamily: DiagramFamily {
    typealias Model = QuadrantModel

    static let diagramType = DiagramType.quadrant
    static let corpusName = "quadrant"
    static let mermaidIds: [String] = ["quadrantChart"]
    static let displayName = "Quadrant chart"
    static let summaryNouns: [SummaryNoun] = [SummaryNoun(.point, "point", "points")]
    static let codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(600, 20)

    static func model(_ model: DiagramModel) -> QuadrantModel? { if case .quadrant(let m) = model { m } else { nil } }

    static func wrap(_ model: QuadrantModel) -> DiagramModel { .quadrant(model) }

    /// A point or `classDef` style Mermaid's quadrant database throws on: a value its check turns away
    /// (`radius: x`, `color: red`, `stroke-width: 2`) or a style it does not have (`fill: #fff`).
    static var invalidPointStyle: DiagnosticCode { DiagnosticCode.family("MF1601") }

    static var codes: [DiagnosticCode] { [invalidPointStyle] }

    /// The family's settings: the `quadrantChart:` object of the frontmatter `config:` and of
    /// directives, where Mermaid moves a directive's top-level `config`. merfolk reads none yet (`MF2008`).
    static func configSection() -> ConfigSection { IgnoredConfigSection("quadrantChart", "quadrantChart") }

    /// Parses `context`'s source, which Mermaid detects as a quadrant chart.
    static func parse(_ context: ParseContext) -> ParseResult { QuadrantParser(context).parse() }

    /// `Merfolk.scene` for `model`.
    static func scene(
        _ model: QuadrantModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?, now: Double?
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

    static func longLabels(_ model: QuadrantModel, _ labels: inout LongLabels) {
        for p in model.points { labels.check(p.range, p.label) }
        labels.check(nil, model.quadrants)
        labels.check(nil, model.xAxisLeft, model.xAxisRight, model.yAxisBottom, model.yAxisTop)
        labels.check(nil, model.title, model.frontmatterTitle)
    }

    static func derivedColors(_ resolved: ResolvedColors, _ base: Palette, dark: Bool) -> [PaletteEntry] {
        QuadrantScene.derived(resolved)
    }
}
