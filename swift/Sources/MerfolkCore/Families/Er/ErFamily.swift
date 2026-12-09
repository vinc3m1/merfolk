// The entity relationship diagram family's entry points: internal. A stub until the family lands
// (milestone 5). Port changes line by line to ErFamily.kt.
//
// Extension point: the er family's code goes here and in new files of its own (Er*.swift):
// its parser (on `ParseContext` and `MermaidLexing`), its model (ErModel.swift), its scene (with
// `SceneMarkers` and `SceneText`), its size guess, its config section and its diagnostic codes.
// `Families` and `DiagramModel` call only what is below; keep the signatures.

enum ErFamily: DiagramFamily {
    typealias Model = ErModel

    static let diagramType = DiagramType.er
    static let corpusName = "er"
    static let mermaidIds: [String] = ["er"]
    static let displayName = "Entity relationship diagram"
    static let nodeRole = ElementRole.entity
    static let edgeRole = ElementRole.relationship
    static let summaryNouns: [SummaryNoun] = [
        SummaryNoun(.entity, "entity", "entities"),
        SummaryNoun(.relationship, "relationship", "relationships"),
    ]
    static let codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(400, 100)

    static func model(_ model: DiagramModel) -> ErModel? { if case .er(let m) = model { m } else { nil } }

    static func wrap(_ model: ErModel) -> DiagramModel { .er(model) }

    static let codes: [DiagnosticCode] = []

    /// The family's settings: the `er:` object of the frontmatter `config:` and of directives.
    /// Mermaid moves a directive's top-level `config` to `er` (`ErConfigSection`).
    static func configSection() -> ConfigSection { ErConfigSection() }

    /// Parses `context`'s source, which Mermaid detects as a entity relationship diagram (`ParseContext.detected`
    /// has the header word). Strict mode must accept and reject as Mermaid 12.2.0 does; lenient mode
    /// skips bad statements with a warning.
    static func parse(_ context: ParseContext) -> ParseResult { ErParser(context).parse() }

    /// `Merfolk.scene` for `model`: measure, lay out and build the scene, or say why not.
    static func scene(
        _ model: ErModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?, now: Double?
    ) -> SceneResult {
        SceneEr.scene(model, measurer, theme, control, viewport, policy)
    }

    /// `EstimatedSize.of` for `model`, before it is fitted to a width: counts only, no text measured.
    static func estimate(_ model: ErModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize { SceneEr.estimate(model) }

    /// The element ids of `model`'s scene, in its element-table order: the entities drawn (not those
    /// whose name a subgraph took), the relationships, then the subgraphs (one per id).
    static func elementIds(_ model: ErModel) -> [String] {
        var ids: [String] = []
        var subgraphIds = Set<[UInt16]>() // lookup only, never iterated
        for s in model.subgraphs { subgraphIds.insert(Array(s.id.utf16)) }
        for e in model.entities where !subgraphIds.contains(Array(e.name.utf16)) { ids.append(e.elementId) }
        for r in model.relationships { ids.append(r.elementId) }
        var seen = Set<[UInt16]>() // lookup only, never iterated
        for s in model.subgraphs where seen.insert(Array(s.id.utf16)).inserted { ids.append(s.elementId) }
        return ids
    }

    /// `model` drawn in `direction`, for the streaming session's direction hold.
    static func withDirection(_ model: ErModel, _ direction: FlowDirection) -> ErModel {
        ErModel(
            direction, model.entities, model.relationships, subgraphs: model.subgraphs, classDefs: model.classDefs,
            accTitle: model.accTitle, accDescr: model.accDescr, title: model.title, themeVariables: model.themeVariables
        )
    }

    static func longLabels(_ model: ErModel, _ labels: inout LongLabels) {
        for e in model.entities {
            var texts: [String?] = [e.label]
            for a in e.attributes {
                texts.append(a.type)
                texts.append(a.name)
                texts.append(a.comment)
            }
            labels.check(e.range, texts)
        }
        for r in model.relationships { labels.check(r.range, r.role) }
        for s in model.subgraphs { labels.check(s.range, s.title) }
        labels.check(nil, model.title)
    }
}
