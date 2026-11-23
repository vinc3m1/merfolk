// The requirement diagram family's entry points: internal. Port changes line by line to
// RequirementFamily.kt.
//
// Its lexer and parser are RequirementLexer.swift and RequirementParser.swift (Mermaid 12.2.0's
// requirementDiagram.jison and RequirementDB), its model RequirementModel.swift, its layout and scene
// RequirementScene.swift (Mermaid's requirementBox shape and markers on Pele's compound layout).
// `Families` and `DiagramModel` call only what is below.

enum RequirementFamily {
    static let supported = true

    /// The family's own diagnostic codes, in registry order: none, every problem is a shared code. Its
    /// range in conformance/diagnostics.md is MF1780-MF1799, MF2780-MF2799, MF3780-MF3799, MF4780-MF4799.
    static var codes: [DiagnosticCode] { [] }

    /// The family's settings: the `requirement:` object of the frontmatter `config:` and of directives,
    /// where Mermaid moves a directive's top-level `config`. Mermaid's unified renderer reads none of its
    /// keys, so merfolk reads none either (`MF2008`).
    static func configSection() -> ConfigSection { IgnoredConfigSection("requirement", "requirement") }

    /// Parses `context`'s source, which Mermaid detects as a requirement diagram.
    static func parse(_ context: ParseContext) -> ParseResult { RequirementParser(context).parse() }

    /// `Merfolk.scene` for `model`. Under `LayoutPolicy.adaptive`, a diagram running across that does not
    /// fit `viewport` at readable size is drawn running down instead when that is narrower; after that
    /// (`prior`) the turn is kept.
    static func scene(
        _ model: RequirementModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?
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

    /// `model` drawn in `direction`, for the streaming session's direction hold.
    static func withDirection(_ model: RequirementModel, _ direction: FlowDirection) -> RequirementModel {
        RequirementModel(
            direction, model.requirements, model.elements, model.relationships, classDefs: model.classDefs, accTitle: model.accTitle,
            accDescr: model.accDescr, title: model.title, themeVariables: model.themeVariables
        )
    }
}
