// The requirement diagram family's entry points: internal. Port changes line by line to
// RequirementFamily.kt.
//
// Its lexer and parser are RequirementLexer.swift and RequirementParser.swift (Mermaid 12.2.0's
// requirementDiagram.jison and RequirementDB), its model RequirementModel.swift, its layout and scene
// RequirementScene.swift (Mermaid's requirementBox shape and markers on Pele's compound layout).
// `Families` and `DiagramModel` call only what is below.

enum RequirementFamily: DiagramFamily {
    typealias Model = RequirementModel

    static let diagramType = DiagramType.requirement
    static let corpusName = "requirement"
    static let mermaidIds: [String] = ["requirement"]
    static let displayName = "Requirement diagram"
    static let summaryNouns: [SummaryNoun] = [
        SummaryNoun(.requirement, "requirement", "requirements"),
        SummaryNoun(.element, "element", "elements"),
        SummaryNoun(.relationship, "relationship", "relationships"),
    ]
    static let codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(780, 20)

    static func model(_ model: DiagramModel) -> RequirementModel? { if case .requirement(let m) = model { m } else { nil } }

    static func wrap(_ model: RequirementModel) -> DiagramModel { .requirement(model) }

    static var codes: [DiagnosticCode] { [] }

    /// The family's settings: the `requirement:` object of the frontmatter `config:` and of directives,
    /// where Mermaid moves a directive's top-level `config`. Mermaid's unified renderer reads none of its
    /// keys, so merfolk reads none either (`MF2008`).
    static func configSection() -> ConfigSection { IgnoredConfigSection("requirement", "requirement") }

    /// Parses `context`'s source, which Mermaid detects as a requirement diagram.
    static func parse(_ context: ParseContext) -> ParseResult { RequirementParser(context).parse() }

    /// `Merfolk.scene` for `model`. Under `LayoutPolicy.adaptive`, a diagram running across that does not
    /// fit `viewport` at readable size is drawn running down instead when that is narrower; after that
    /// (`prior`) it stays turned or turns back by `FlipPolicy`'s rule.
    static func scene(
        _ model: RequirementModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?, now: Double?
    ) -> SceneResult {
        RequirementScene.scene(model, measurer, theme, control, viewport, policy, prior)
    }

    /// `EstimatedSize.of` for `model`, before it is fitted to a width: counts only, no text measured.
    static func estimate(_ model: RequirementModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        RequirementScene.estimate(model, viewport, policy)
    }

    /// The element ids of `model`'s scene, in its element-table order: the requirements, the elements,
    /// then the relationships drawn (those whose ends both exist).
    static func elementIds(_ model: RequirementModel) -> [String] {
        var ids: [String] = []
        for r in model.requirements { ids.append(r.elementId) }
        for e in model.elements { ids.append(e.elementId) }
        let drawn = RequirementScene.drawn(model)
        for k in model.relationships.indices where k < drawn.edgeOf.count && drawn.edgeOf[k] >= 0 { ids.append(model.relationships[k].elementId) }
        return ids
    }

    /// A diagram running across (LR, RL).
    static func canFlip(_ model: RequirementModel) -> Bool { model.direction == .lr || model.direction == .rl }

    /// `model` drawn in `direction`, for the streaming session's direction hold.
    static func withDirection(_ model: RequirementModel, _ direction: FlowDirection) -> RequirementModel {
        RequirementModel(
            direction, model.requirements, model.elements, model.relationships, classDefs: model.classDefs, accTitle: model.accTitle,
            accDescr: model.accDescr, title: model.title, themeVariables: model.themeVariables
        )
    }

    static func longLabels(_ model: RequirementModel, _ labels: inout LongLabels) {
        for r in model.requirements { labels.check(r.range, r.name, r.type, r.requirementId, r.text, r.risk, r.verifyMethod) }
        for e in model.elements { labels.check(e.range, e.name, e.type, e.docRef) }
        for r in model.relationships { labels.check(r.range, r.type) }
        labels.check(nil, model.title)
    }
}
