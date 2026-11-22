// The Gantt chart family's entry points: internal. Port changes line by line to GanttFamily.kt.
//
// The lexer is GanttLexer.swift, the parser GanttParser.swift, the model GanttModel.swift, the
// settings GanttConfig.swift, the dates GanttDates.swift, the scheduling GanttSchedule.swift
// (Mermaid's getTasks), the time axis GanttAxis.swift (d3's ticks and time format), the layout
// GanttLayout.swift and the scene GanttScene.swift. `Families` and `DiagramModel` call only what is below.

enum GanttFamily {
    /// The family parses and draws its diagrams.
    static let supported = true

    /// The family's own diagnostic codes, in registry order: they join `DiagnosticCode.all`. Its range
    /// in conformance/diagnostics.md is MF1500-MF1599, MF2500-MF2599, MF3500-MF3599, MF4500-MF4599.
    static let codes: [DiagnosticCode] = GanttParser.codes + GanttScene.codes

    /// The `gantt:` settings of the frontmatter `config:` and of directives.
    static func configSection() -> ConfigSection { GanttConfigSection() }

    /// Parses `context`'s source, which Mermaid detects as a Gantt chart.
    static func parse(_ context: ParseContext) -> ParseResult { GanttParser(context).parse() }

    /// `Merfolk.scene` for `model`: schedule, lay out and build the scene, or say why not.
    static func scene(
        _ model: GanttModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?, now: Double?
    ) -> SceneResult {
        GanttScene.scene(model, measurer, theme, control, viewport: viewport, policy: policy, now: now)
    }

    /// `EstimatedSize.of` for `model`, before it is fitted to a width: counts only, no text measured.
    static func estimate(_ model: GanttModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        GanttScene.estimate(model, viewport: viewport, policy: policy)
    }

    /// The element ids of `model`'s scene, in its element-table order: the tasks (vert markers too), then the sections.
    static func elementIds(_ model: GanttModel) -> [String] { GanttScene.elementIds(model) }

    /// Gantt charts have no direction: the model as it is.
    static func withDirection(_ model: GanttModel, _ direction: FlowDirection) -> GanttModel { model }
}
