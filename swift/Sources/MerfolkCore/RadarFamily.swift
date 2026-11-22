// The radar chart family's entry points: internal. Port changes line by line to RadarFamily.kt.
//
// Its lexer and parser are RadarParser.swift, its model RadarModel.swift, its layout and scene
// RadarScene.swift. `Families` and `DiagramModel` call only what is below.

enum RadarFamily {
    /// The family parses and draws its diagrams.
    static let supported = true

    /// The family's own diagnostic codes, in registry order. Its range in conformance/diagnostics.md is
    /// MF1660-MF1679, MF2660-MF2679, MF3660-MF3679, MF4660-MF4679.
    static var codes: [DiagnosticCode] { [RadarParser.missingEntry, RadarParser.noAxes] }

    /// The family's settings: the `radar:` object of the frontmatter `config:` and of `%%{init}%%` directives.
    static func configSection() -> ConfigSection { RadarConfigSection() }

    /// Parses `context`'s source, which Mermaid detects as a radar chart.
    static func parse(_ context: ParseContext) -> ParseResult { RadarParser(context).parse() }

    /// `Merfolk.scene` for `model`.
    static func scene(
        _ model: RadarModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?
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
}
