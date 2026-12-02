// The user journey family's entry points: internal. Port changes line by line to JourneyFamily.kt.
//
// Its parser is JourneyParser.swift, its model JourneyModel.swift, its layout and scene
// JourneyScene.swift. `Families` and `DiagramModel` call only what is below.

enum JourneyFamily: DiagramFamily {
    typealias Model = JourneyModel

    static let diagramType = DiagramType.journey
    static let corpusName = "journey"
    static let mermaidIds: [String] = ["journey"]
    static let displayName = "User journey"
    static let summaryNouns: [SummaryNoun] = [SummaryNoun(.task, "task", "tasks"), SummaryNoun(.section, "section", "sections")]
    static let codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(620, 20)

    static func model(_ model: DiagramModel) -> JourneyModel? { if case .journey(let m) = model { m } else { nil } }

    static func wrap(_ model: JourneyModel) -> DiagramModel { .journey(model) }

    static var codes: [DiagnosticCode] { [] }

    /// The family's settings: the `journey:` object of the frontmatter `config:` and of directives,
    /// where Mermaid moves a directive's top-level `config`. merfolk reads none of them yet (`MF2008`).
    static func configSection() -> ConfigSection { IgnoredConfigSection("journey", "journey") }

    /// Parses `context`'s source, which Mermaid detects as a user journey.
    static func parse(_ context: ParseContext) -> ParseResult { JourneyParser(context).parse() }

    /// `Merfolk.scene` for `model`.
    static func scene(
        _ model: JourneyModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?, now: Double?
    ) -> SceneResult {
        JourneyScene.scene(model, measurer, theme, control, viewport, policy)
    }

    /// `EstimatedSize.of` for `model`, before it is fitted to a width: counts only, no text measured.
    static func estimate(_ model: JourneyModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        JourneyScene.estimate(model, viewport, policy)
    }

    /// The element ids of `model`'s scene as authored, in its element-table order: the tasks, the
    /// actors of the legend, then a section box for each run of tasks of one section (`section:` and
    /// the run's number; tasks before the first section have none).
    static func elementIds(_ model: JourneyModel) -> [String] {
        var ids: [String] = []
        for t in model.tasks { ids.append(t.elementId) }
        for a in model.actors where JourneyScene.inLegend(a) { ids.append("actor:" + a) }
        var last: [UInt16] = []
        var number = 0
        for i in model.tasks.indices {
            let s = Array(model.tasks[i].section.utf16)
            if i > 0 && s == Array(model.tasks[i - 1].section.utf16) { continue }
            if s != last {
                ids.append("section:" + String(number))
                number += 1
                last = s
            }
        }
        return ids
    }

    static func longLabels(_ model: JourneyModel, _ labels: inout LongLabels) {
        for t in model.tasks { labels.check(t.range, [t.name] + t.people) }
        labels.check(nil, model.sections)
        labels.check(nil, model.title, model.frontmatterTitle)
    }
}
