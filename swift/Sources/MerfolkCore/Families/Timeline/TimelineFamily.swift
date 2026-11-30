// The timeline family's entry points: internal. Port changes line by line to TimelineFamily.kt.
//
// The parser is TimelineParser.swift (Mermaid 12.2.0's timeline.jison and timelineDb.js), the model
// TimelineModel.swift, the layout and scene TimelineScene.swift (Pele's timeline renderer, Mermaid's
// redux-color section colours). `Families` and `DiagramModel` call only what is below.

enum TimelineFamily: DiagramFamily {
    typealias Model = TimelineModel

    static let diagramType = DiagramType.timeline
    static let corpusName = "timeline"
    static let mermaidIds: [String] = ["timeline"]
    static let displayName = "Timeline"
    static let summaryNouns: [SummaryNoun] = [
        SummaryNoun(.period, "period", "periods"),
        SummaryNoun(.event, "event", "events"),
        SummaryNoun(.section, "section", "sections"),
    ]
    static let codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(560, 20)

    static func model(_ model: DiagramModel) -> TimelineModel? { if case .timeline(let m) = model { m } else { nil } }

    static func wrap(_ model: TimelineModel) -> DiagramModel { .timeline(model) }

    /// `MF1561`: an event (`: text`) before any time period, a TypeError in Mermaid's timeline DB.
    static var eventWithoutPeriod: DiagnosticCode { DiagnosticCode.family("MF1561") }

    static var codes: [DiagnosticCode] { [eventWithoutPeriod] }

    /// The family's settings: the `timeline:` object of the frontmatter `config:` and of directives.
    static func configSection() -> ConfigSection { TimelineConfigSection() }

    /// Parses `context`'s source, which Mermaid detects as a timeline. Strict mode accepts and rejects
    /// as Mermaid 12.2.0 does; lenient mode skips bad statements with a warning.
    static func parse(_ context: ParseContext) -> ParseResult { TimelineParser(context).parse() }

    /// `Merfolk.scene` for `model`. Under `LayoutPolicy.adaptive`, a timeline that runs across and does
    /// not fit `viewport` at readable size is drawn running down instead (as `timeline TD` draws it)
    /// when that is narrower (Pele's `turnToFit`); after that (`prior`) it stays turned or turns back by
    /// `FlipPolicy`'s rule.
    static func scene(
        _ model: TimelineModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?, now: Double?
    ) -> SceneResult {
        TimelineScene.scene(model, measurer, theme, control, viewport: viewport, policy: policy, prior: prior)
    }

    /// `EstimatedSize.of` for `model`, before it is fitted to a width: counts only, no text measured.
    static func estimate(_ model: TimelineModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        TimelineScene.estimate(model, viewport: viewport, policy: policy)
    }

    /// The element ids of `model`'s scene, in its element-table order: the time periods, each followed
    /// by its events, then the sections.
    static func elementIds(_ model: TimelineModel) -> [String] {
        var ids: [String] = []
        for p in model.periods {
            ids.append(p.elementId)
            for e in p.events { ids.append(e.elementId) }
        }
        for s in model.sections { ids.append(s.elementId) }
        return ids
    }

    /// A timeline that runs across and has a period.
    static func canFlip(_ model: TimelineModel) -> Bool { model.direction != .tb && !model.periods.isEmpty }

    /// `model` drawn in `direction`, for the streaming session's direction hold.
    static func withDirection(_ model: TimelineModel, _ direction: FlowDirection) -> TimelineModel {
        TimelineModel(
            direction == .tb || direction == .bt ? .tb : .lr, model.sections, model.periods, title: model.title,
            accTitle: model.accTitle, accDescr: model.accDescr, frontmatterTitle: model.frontmatterTitle,
            themeVariables: model.themeVariables, disableMulticolor: model.disableMulticolor
        )
    }

    static func longLabels(_ model: TimelineModel, _ labels: inout LongLabels) {
        for s in model.sections { labels.check(s.range, s.name) }
        for p in model.periods {
            labels.check(p.range, p.text)
            for e in p.events { labels.check(e.range, e.text) }
        }
        labels.check(nil, model.title, model.frontmatterTitle)
    }

    static func derivedColors(_ resolved: ResolvedColors, _ base: Palette, dark: Bool) -> [PaletteEntry] {
        TimelineScene.derived(resolved, dark)
    }
}

/// The `timeline:` settings merfolk draws with: `disableMulticolor` (JavaScript truthiness, as
/// Mermaid's renderer tests it). The others (`padding`, `leftMargin`, `useMaxWidth`, …) are reported
/// as ignored.
final class TimelineConfigSection: ConfigSection {
    override var key: String { "timeline" }
    override var directiveConfigKey: String { "timeline" }

    var disableMulticolor = false

    override func clear() {
        disableMulticolor = false
    }

    override func read(_ map: ConfigValue, _ clearOnNull: Bool, _ reader: ConfigReader) {
        for i in 0..<map.keys.count where i < map.values.count {
            let key = utf16String(map.keys[i])
            let v = map.values[i]
            if v.kind == ConfigValue.null {
                if clearOnNull && key == "disableMulticolor" { disableMulticolor = false }
                continue
            }
            if key == "disableMulticolor" {
                disableMulticolor = v.truthy()
            } else {
                reader.ignored("timeline.\(key)", map.keyStarts.checkedValue(i), map.keyEnds.checkedValue(i))
            }
        }
    }
}
