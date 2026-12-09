// The event modeling diagram family's entry points: internal. Port changes line by line to
// EventModelingFamily.kt.
//
// Its lexer and parser are EventModelingParser.swift (Mermaid 12.2.0's Langium grammar and the checks of
// its database's setAst), its model EventModelingModel.swift, where its frames go EventModelingLayout.swift
// (Mermaid's getState) and its scene EventModelingScene.swift (Mermaid's renderer). `Families` and
// `DiagramModel` call only what is below.

enum EventModelingFamily: DiagramFamily {
    typealias Model = EventModelingModel

    static let diagramType = DiagramType.eventModeling
    static let corpusName = "eventmodeling"
    static let mermaidIds: [String] = ["eventmodeling"]
    static let displayName = "Event modeling diagram"
    static let summaryNouns: [SummaryNoun] = [
        SummaryNoun(.frame, "frame", "frames"),
        SummaryNoun(.swimlane, "swimlane", "swimlanes"),
        SummaryNoun(.relation, "relation", "relations"),
    ]
    static let codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(880, 20)

    static func model(_ model: DiagramModel) -> EventModelingModel? { if case .eventModeling(let m) = model { m } else { nil } }

    static func wrap(_ model: EventModelingModel) -> DiagramModel { .eventModeling(model) }

    static var codes: [DiagnosticCode] { [EventModelingParser.duplicateFrame] }

    /// The family's settings: the `eventmodeling:` object of the frontmatter `config:` and of directives.
    static func configSection() -> ConfigSection { EventModelingConfigSection() }

    /// Parses `context`'s source, which Mermaid detects as an event modeling diagram. Its database sets
    /// `preserveCommentsWhenParsing`, so Mermaid parses the text with its `%%` comment lines (the lexer
    /// hides them; inside a data block they are its text), unless that text is longer than Mermaid's
    /// `maxTextSize`, when it parses the text without them.
    static func parse(_ context: ParseContext) -> ParseResult {
        let src = MermaidSource(context.source, keepComments: true)
        if src.virtualNewline > maxTextSize { return EventModelingParser(context).parse() }
        return EventModelingParser(ParseContext(context.source, context.mode, context.limits, context.control, src, context.detected)).parse()
    }

    /// Mermaid's `maxTextSize`: past it, Mermaid parses the text without its comments.
    private static let maxTextSize = 50_000

    /// `Merfolk.scene` for `model`. Under `LayoutPolicy.adaptive`, a diagram that does not fit `viewport`
    /// at readable size has its timeline turned to run down when that is narrower; after that (`prior`)
    /// it stays turned or turns back by `FlipPolicy`'s rule.
    static func scene(
        _ model: EventModelingModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?, now: Double?
    ) -> SceneResult {
        EventModelingScene.scene(model, measurer, theme, control, viewport, policy, prior)
    }

    /// `EstimatedSize.of` for `model`, before it is fitted to a width: counts only, no text measured.
    static func estimate(_ model: EventModelingModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        EventModelingScene.estimate(model, viewport, policy)
    }

    /// A diagram with a frame: its timeline may be turned to run down.
    static func canFlip(_ model: EventModelingModel) -> Bool { !model.frames.isEmpty }

    /// The element ids of `model`'s scene, in its element-table order: the frames, the relations, then the swimlanes.
    static func elementIds(_ model: EventModelingModel) -> [String] {
        let s = EventModelingLayout.structure(model)
        var ids: [String] = []
        ids.reserveCapacity(model.frames.count + s.relations + s.lanes)
        for f in model.frames { ids.append(f.elementId) }
        for r in 0..<s.relations { ids.append("relation:" + String(r)) }
        for k in 0..<s.lanes { ids.append(EventModelingScene.laneId(s, k)) }
        return ids
    }

    static func longLabels(_ model: EventModelingModel, _ labels: inout LongLabels) {
        for f in model.frames { labels.check(f.range, f.identifier, f.dataInline) }
        for d in model.data { labels.check(d.range, d.block) }
    }

    static func derivedColors(_ resolved: ResolvedColors, _ base: Palette, dark: Bool) -> [PaletteEntry] {
        EventModelingScene.derived(resolved, dark)
    }
}
