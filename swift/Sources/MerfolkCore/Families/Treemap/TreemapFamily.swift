// The treemap family's entry points: internal. Port changes line by line to TreemapFamily.kt.
//
// Its lexer and parser are TreemapParser.swift (Mermaid 12.2.0's Langium grammar and TreeMapDB's
// populate), its model TreemapModel.swift, its layout TreemapLayout.swift (d3-hierarchy's squarified
// treemap) and its scene TreemapScene.swift (Mermaid's treemap renderer; values written with d3-format,
// D3Format.swift). `Families` and `DiagramModel` call only what is below.

enum TreemapFamily: DiagramFamily {
    typealias Model = TreemapModel

    static let diagramType = DiagramType.treemap
    static let corpusName = "treemap"
    static let mermaidIds: [String] = ["treemap"]
    static let displayName = "Treemap"

    /// A leaf's role: the id's first part, as for any element merfolk has no constant for.
    private static let leaf = ElementRole("leaf")

    static let summaryNouns: [SummaryNoun] = [
        SummaryNoun(.section, "section", "sections"),
        SummaryNoun(leaf, "leaf", "leaves"),
    ]
    static let codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(840, 20)

    static func model(_ model: DiagramModel) -> TreemapModel? { if case .treemap(let m) = model { m } else { nil } }

    static func wrap(_ model: TreemapModel) -> DiagramModel { .treemap(model) }

    static var codes: [DiagnosticCode] { [TreemapParser.trailingWhiteSpace, TreemapParser.classDefSpansLines] }

    /// The family's settings: the `treemap:` object of the frontmatter `config:` and of directives.
    static func configSection() -> ConfigSection { TreemapConfigSection() }

    /// Parses `context`'s source, which Mermaid detects as a treemap. Strict mode accepts and rejects as
    /// Mermaid 12.2.0 does; lenient mode skips bad statements with a warning.
    static func parse(_ context: ParseContext) -> ParseResult { TreemapParser(context).parse() }

    /// `Merfolk.scene` for `model`. Under `LayoutPolicy.adaptive`, a treemap that does not fit `viewport`
    /// at readable size is laid out as wide as the width class allows and taller.
    static func scene(
        _ model: TreemapModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?, now: Double?
    ) -> SceneResult {
        TreemapScene.scene(model, measurer, theme, control, viewport, policy)
    }

    /// `EstimatedSize.of` for `model`, before it is fitted to a width: no text measured.
    static func estimate(_ model: TreemapModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        TreemapScene.estimate(model, viewport, policy)
    }

    /// The element ids of `model`'s scene, in its element-table order: one per item, in source order.
    static func elementIds(_ model: TreemapModel) -> [String] {
        var ids: [String] = []
        ids.reserveCapacity(model.nodes.count)
        for node in model.nodes { ids.append(node.elementId) }
        return ids
    }

    static func longLabels(_ model: TreemapModel, _ labels: inout LongLabels) {
        for node in model.nodes { labels.check(node.range, node.name) }
        labels.check(nil, model.title, model.frontmatterTitle)
    }

    static func derivedColors(_ resolved: ResolvedColors, _ base: Palette, dark: Bool) -> [PaletteEntry] {
        TreemapScene.derived(resolved, base)
    }
}
