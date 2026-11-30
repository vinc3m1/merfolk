// The mindmap family's entry points: internal. Port changes line by line to MindmapFamily.kt.
//
// The parser is MindmapParser.swift (Mermaid 12.2.0's mindmap.jison and MindmapDB), the model
// MindmapModel.swift, the layout and scene MindmapScene.swift (Pele's tree layout, Mermaid's
// redux-color shapes and colours). `Families` and `DiagramModel` call only what is below.

enum MindmapFamily: DiagramFamily {
    typealias Model = MindmapModel

    static let diagramType = DiagramType.mindmap
    static let corpusName = "mindmap"
    static let mermaidIds: [String] = ["mindmap"]
    static let displayName = "Mindmap"
    static let summaryNouns: [SummaryNoun] = [SummaryNoun(.node, "node", "nodes")]
    static let codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(540, 20)

    static func model(_ model: DiagramModel) -> MindmapModel? { if case .mindmap(let m) = model { m } else { nil } }

    static func wrap(_ model: MindmapModel) -> DiagramModel { .mindmap(model) }

    /// `MF1541`: a node no more indented than the root (Mermaid: "There can be only one root").
    static var secondRoot: DiagnosticCode { DiagnosticCode.family("MF1541") }

    /// `MF1542`: `::icon(…)` or `:::class` before any node, which is a TypeError in Mermaid's MindmapDB.
    static var decorationWithoutNode: DiagnosticCode { DiagnosticCode.family("MF1542") }

    static var codes: [DiagnosticCode] { [secondRoot, decorationWithoutNode] }

    /// The family's settings: the `mindmap:` object of the frontmatter `config:` and of directives.
    static func configSection() -> ConfigSection { MindmapConfigSection() }

    /// Parses `context`'s source, which Mermaid detects as a mindmap. Strict mode accepts and rejects
    /// as Mermaid 12.2.0 does; lenient mode skips bad statements with a warning.
    static func parse(_ context: ParseContext) -> ParseResult { MindmapParser(context).parse() }

    /// `Merfolk.scene` for `model`. Under `LayoutPolicy.adaptive`, a map whose branches spread to both
    /// sides and do not fit `viewport` at readable size is drawn as an outline running down instead,
    /// when that is narrower (Pele's `turnToFit`); after that (`prior`) it stays turned or turns back by
    /// `FlipPolicy`'s rule.
    static func scene(
        _ model: MindmapModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?, now: Double?
    ) -> SceneResult {
        MindmapScene.scene(model, measurer, theme, control, viewport: viewport, policy: policy, prior: prior)
    }

    /// `EstimatedSize.of` for `model`, before it is fitted to a width: counts only, no text measured.
    static func estimate(_ model: MindmapModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        MindmapScene.estimate(model, viewport: viewport, policy: policy)
    }

    /// The element ids of `model`'s scene, in its element-table order: the nodes, then the edges.
    static func elementIds(_ model: MindmapModel) -> [String] {
        var ids: [String] = []
        for n in model.nodes { ids.append(n.elementId) }
        for e in model.edges { ids.append(e.elementId) }
        return ids
    }

    /// A map of more than one node: drawn as an outline instead.
    static func canFlip(_ model: MindmapModel) -> Bool { model.nodes.count > 1 }

    /// A mindmap has no direction; never called.
    static func withDirection(_ model: MindmapModel, _ direction: FlowDirection) -> MindmapModel { model }

    static func longLabels(_ model: MindmapModel, _ labels: inout LongLabels) {
        for n in model.nodes { labels.check(n.range, LongLabels.lexed(n.label)) }
        labels.check(nil, model.title)
    }

    /// A node's `::icon(…)`: merfolk has no icon font, and draws the node without it.
    static func notDrawn(_ model: MindmapModel, _ out: inout NotDrawn) {
        for n in model.nodes {
            guard let icon = n.icon else { continue }
            out.icon(n.range, icon, "the node without it")
        }
    }
}

/// The `mindmap:` settings merfolk draws with: `maxNodeWidth` (where labels wrap) and `colorBy`
/// (`depth` colours each level alike instead of each branch). The others (`padding`, `useMaxWidth`,
/// `layoutAlgorithm`, …) are reported as ignored.
final class MindmapConfigSection: ConfigSection {
    override var key: String { "mindmap" }
    override var directiveConfigKey: String { "mindmap" }

    var maxNodeWidth: Double?
    var colorByDepth = false

    override func clear() {
        maxNodeWidth = nil
        colorByDepth = false
    }

    override func read(_ map: ConfigValue, _ clearOnNull: Bool, _ reader: ConfigReader) {
        for i in 0..<map.keys.count where i < map.values.count {
            let key = utf16String(map.keys[i])
            let v = map.values[i]
            if v.kind == ConfigValue.null {
                if !clearOnNull { continue }
                switch key {
                case "maxNodeWidth": maxNodeWidth = nil
                case "colorBy": colorByDepth = false
                default: break
                }
                continue
            }
            switch key {
            case "colorBy":
                // MindmapDB tests `colorBy === 'depth'`.
                colorByDepth = v.kind == ConfigValue.string && v.text == Array("depth".utf16)
            case "maxNodeWidth":
                // merfolk wraps labels at up to 2,000 points.
                let n = v.kind == ConfigValue.number ? Double(utf16String(v.text)) : nil
                if let n, n > 0.0 {
                    maxNodeWidth = reader.clamped("mindmap.\(key)", v, 0.0, 2000.0) ?? n
                } else {
                    reader.ignored("mindmap.\(key)", map.keyStarts.checkedValue(i), map.keyEnds.checkedValue(i))
                }
            default:
                reader.ignored("mindmap.\(key)", map.keyStarts.checkedValue(i), map.keyEnds.checkedValue(i))
            }
        }
    }
}
