// The radar chart family's entry points: internal. Port changes line by line to RadarFamily.kt.
//
// Its lexer and parser are RadarParser.swift, its model RadarModel.swift, its layout and scene
// RadarScene.swift. `Families` and `DiagramModel` call only what is below.

enum RadarFamily: DiagramFamily {
    typealias Model = RadarModel

    static let diagramType = DiagramType.radar
    static let corpusName = "radar"
    static let mermaidIds: [String] = ["radar"]
    static let displayName = "Radar chart"
    static let summaryNouns: [SummaryNoun] = [SummaryNoun(.axis, "axis", "axes"), SummaryNoun(.curve, "curve", "curves")]
    static let codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(660, 20)

    static func model(_ model: DiagramModel) -> RadarModel? { if case .radar(let m) = model { m } else { nil } }

    static func wrap(_ model: RadarModel) -> DiagramModel { .radar(model) }

    static var codes: [DiagnosticCode] { [RadarParser.missingEntry, RadarParser.noAxes] }

    /// The family's settings: the `radar:` object of the frontmatter `config:` and of `%%{init}%%` directives.
    static func configSection() -> ConfigSection { RadarConfigSection() }

    /// Parses `context`'s source, which Mermaid detects as a radar chart.
    static func parse(_ context: ParseContext) -> ParseResult { RadarParser(context).parse() }

    /// `Merfolk.scene` for `model`.
    static func scene(
        _ model: RadarModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?, now: Double?
    ) -> SceneResult {
        RadarScene.scene(model, measurer, theme, control, viewport, policy)
    }

    /// `EstimatedSize.of` for `model`, before it is fitted to a width.
    static func estimate(_ model: RadarModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        RadarScene.estimate(model, viewport, policy)
    }

    /// The element ids of `model`'s scene, in its element-table order: the axes, then the curves.
    static func elementIds(_ model: RadarModel) -> [String] {
        var ids: [String] = []
        for a in model.axes { ids.append(a.elementId) }
        for c in model.curves { ids.append(c.elementId) }
        return ids
    }

    static func longLabels(_ model: RadarModel, _ labels: inout LongLabels) {
        for a in model.axes { labels.check(a.range, a.label) }
        for c in model.curves { labels.check(c.range, c.label) }
        labels.check(nil, model.title, model.frontmatterTitle)
    }

    static func derivedColors(_ resolved: ResolvedColors, _ base: Palette, dark: Bool) -> [PaletteEntry] {
        RadarScene.derived(resolved, base)
    }
}
