// The XY chart family's entry points: internal. Port changes line by line to XyChartFamily.kt.
//
// Its lexer and parser are XyChartLexer.swift and XyChartParser.swift, its model XyChartModel.swift,
// its scales XyChartScale.swift, its layout and scene XyChartScene.swift. `Families` and
// `DiagramModel` call only what is below.

enum XyChartFamily: DiagramFamily {
    typealias Model = XyChartModel

    static let diagramType = DiagramType.xyChart
    static let corpusName = "xychart"
    static let mermaidIds: [String] = ["xychart"]
    static let displayName = "XY chart"
    static let summaryNouns: [SummaryNoun] = [SummaryNoun(.value, "value", "values"), SummaryNoun(.line, "line", "lines")]
    static let codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(640, 20)

    static func model(_ model: DiagramModel) -> XyChartModel? { if case .xyChart(let m) = model { m } else { nil } }

    static func wrap(_ model: XyChartModel) -> DiagramModel { .xyChart(model) }

    static var codes: [DiagnosticCode] { [] }

    /// The family's settings: the `xyChart:` object of the frontmatter `config:` and of `%%{init}%%` directives.
    static func configSection() -> ConfigSection { XyChartConfigSection() }

    /// Parses `context`'s source, which Mermaid detects as an XY chart.
    static func parse(_ context: ParseContext) -> ParseResult { XyChartParser(context).parse() }

    /// `Merfolk.scene` for `model`.
    static func scene(
        _ model: XyChartModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?, now: Double?
    ) -> SceneResult {
        XyChartScene.scene(model, measurer, theme, control, viewport, policy)
    }

    /// `EstimatedSize.of` for `model`, before it is fitted to a width.
    static func estimate(_ model: XyChartModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        XyChartScene.estimate(model, viewport, policy)
    }

    /// The element ids of `model`'s scene, in its element-table order: the x-axis and the y-axis, then
    /// each plot: a line series (`plot:<k>`), or each bar of a bar series (`plot:<k>:<i>`, drawn or not).
    static func elementIds(_ model: XyChartModel) -> [String] {
        var ids: [String] = []
        if model.isEmpty { return ids }
        ids.append("axis:x")
        ids.append("axis:y")
        for p in model.plots {
            if p.kind == .line {
                ids.append(p.elementId)
            } else {
                for i in p.data.indices { ids.append(p.elementId + ":" + String(i)) }
            }
        }
        return ids
    }

    static func longLabels(_ model: XyChartModel, _ labels: inout LongLabels) {
        for p in model.plots { labels.check(p.range, p.title) }
        labels.check(nil, [model.xAxis.title, model.yAxis.title] + model.xAxis.categories)
        labels.check(nil, model.title, model.frontmatterTitle)
    }
}
