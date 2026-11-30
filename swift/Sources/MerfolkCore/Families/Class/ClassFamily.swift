// The class diagram family's entry points: internal. Port changes line by line to ClassFamily.kt.
//
// `Families` and `DiagramModel` call only what is below; keep the signatures. The family itself is
// in Class*.swift: the lexer and parser (ClassLexer.swift, ClassParser.swift, on `ParseContext` and
// `MermaidLexing`), the model (ClassModel.swift), member and entity text (ClassText.swift,
// ClassEntityText.swift), and the layout, scene and size guess (ClassScene.swift, with `SceneMarkers`
// and `SceneText`). Its config section is in ClassParser.swift, and its diagnostic codes are listed here.

enum ClassFamily: DiagramFamily {
    typealias Model = ClassModel

    static let diagramType = DiagramType.classDiagram
    static let corpusName = "class"
    static let mermaidIds: [String] = ["classDiagram"]
    static let displayName = "Class diagram"
    static let edgeRole = ElementRole.relation
    static let clusterRole = ElementRole.namespace
    static let summaryNouns: [SummaryNoun] = [
        SummaryNoun(.class, "class", "classes"),
        SummaryNoun(.interface, "interface", "interfaces"),
        SummaryNoun(.relation, "relation", "relations"),
        SummaryNoun(.namespace, "namespace", "namespaces"),
        SummaryNoun(.note, "note", "notes"),
    ]
    static let codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(300, 100)

    static func model(_ model: DiagramModel) -> ClassModel? { if case .classDiagram(let m) = model { m } else { nil } }

    static func wrap(_ model: ClassModel) -> DiagramModel { .classDiagram(model) }

    static let codes: [DiagnosticCode] = [ClassParser.classNotDeclared, ClassParser.invalidMethod]

    /// The family's settings: the `class:` object of the frontmatter `config:` and of directives.
    /// Mermaid moves a directive's top-level `config` to `classDiagram`.
    static func configSection() -> ConfigSection { ClassConfigSection() }

    /// Parses `context`'s source, which Mermaid detects as a class diagram (`ParseContext.detected`
    /// has the header word). Strict mode must accept and reject as Mermaid 12.2.0 does; lenient mode
    /// skips bad statements with a warning.
    static func parse(_ context: ParseContext) -> ParseResult { ClassParser(context).parse() }

    /// `Merfolk.scene` for `model`: measure, lay out and build the scene, or say why not.
    static func scene(
        _ model: ClassModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?, now: Double?
    ) -> SceneResult {
        ClassScene.scene(model, measurer, theme, control, viewport: viewport, policy: policy, prior: prior)
    }

    /// `EstimatedSize.of` for `model`, before it is fitted to a width: counts only, no text measured.
    static func estimate(_ model: ClassModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        ClassScene.estimate(model, viewport: viewport, policy: policy)
    }

    /// A diagram running across (LR, RL).
    static func canFlip(_ model: ClassModel) -> Bool { model.dir == .lr || model.dir == .rl }

    /// `model` drawn in `direction`, for the streaming session's direction hold.
    static func withDirection(_ model: ClassModel, _ direction: FlowDirection) -> ClassModel { model.withDirection(direction) }

    static func longLabels(_ model: ClassModel, _ labels: inout LongLabels) {
        for c in model.classes {
            var texts: [String?] = [c.label]
            for x in c.members { texts.append(x.displayText) }
            for x in c.methods { texts.append(x.displayText) }
            for a in c.annotations { texts.append(a) }
            labels.check(c.range, texts)
        }
        for r in model.relations { labels.check(r.range, r.title, r.title1, r.title2) }
        for n in model.notes { labels.check(n.range, n.text) }
        for n in model.namespaces { labels.check(n.range, n.label) }
        for i in model.interfaces { labels.check(i.range, i.label) }
        labels.check(nil, model.title)
    }
}
