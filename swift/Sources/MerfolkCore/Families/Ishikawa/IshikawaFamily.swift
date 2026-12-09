// The Ishikawa (fishbone) diagram family's entry points: internal. Port changes line by line to
// IshikawaFamily.kt.
//
// The parser is IshikawaLexer.swift and IshikawaParser.swift (Mermaid 12.2.0's ishikawa.jison and
// IshikawaDB), the model IshikawaModel.swift, the layout and scene IshikawaScene.swift (Mermaid's fishbone
// geometry from ishikawaRenderer.ts). `Families` and `DiagramModel` call only what is below.

enum IshikawaFamily: DiagramFamily {
    typealias Model = IshikawaModel

    static let diagramType = DiagramType.ishikawa
    static let corpusName = "ishikawa"
    static let mermaidIds: [String] = ["ishikawa"]
    static let displayName = "Ishikawa diagram"
    static let summaryNouns: [SummaryNoun] = [SummaryNoun(.cause, "cause", "causes")]
    static let codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(860, 20)

    /// The effect's element id.
    static let effectId = "effect"

    /// A cause's element id: `cause:` and its place in source order.
    static func causeId(_ index: Int) -> String { "cause:\(index)" }

    static func model(_ model: DiagramModel) -> IshikawaModel? { if case .ishikawa(let m) = model { m } else { nil } }

    static func wrap(_ model: IshikawaModel) -> DiagramModel { .ishikawa(model) }

    /// `MF1861`: a line whose text starts with the word `ishikawa`, which Mermaid's lexer reads as the keyword.
    static var keywordLine: DiagnosticCode { DiagnosticCode.family("MF1861") }

    static var codes: [DiagnosticCode] { [keywordLine] }

    /// The family's settings: the `ishikawa:` object of the frontmatter `config:` and of directives.
    static func configSection() -> ConfigSection { IshikawaConfigSection() }

    /// Parses `context`'s source, which Mermaid detects as an Ishikawa diagram. Strict mode accepts and
    /// rejects as Mermaid 12.2.0 does; lenient mode skips bad lines with a warning.
    static func parse(_ context: ParseContext) -> ParseResult { IshikawaParser(context).parse() }

    /// `Merfolk.scene` for `model`. Under `LayoutPolicy.adaptive`, a fishbone that does not fit
    /// `viewport` at readable size is drawn as an outline running down instead, when that is narrower;
    /// after that (`prior`) it stays turned or turns back by `FlipPolicy`'s rule.
    static func scene(
        _ model: IshikawaModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?, now: Double?
    ) -> SceneResult {
        IshikawaScene.scene(model, measurer, theme, control, viewport: viewport, policy: policy, prior: prior)
    }

    /// `EstimatedSize.of` for `model`, before it is fitted to a width: counts only, no text measured.
    static func estimate(_ model: IshikawaModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        IshikawaScene.estimate(model, viewport: viewport, policy: policy)
    }

    /// The element ids of `model`'s scene, in its element-table order: the effect, then the causes.
    static func elementIds(_ model: IshikawaModel) -> [String] {
        var ids: [String] = []
        for n in model.nodes { ids.append(n.elementId) }
        return ids
    }

    /// A diagram with a cause: drawn as an outline running down instead.
    static func canFlip(_ model: IshikawaModel) -> Bool { model.nodes.count > 1 }

    /// An Ishikawa diagram has no direction; never called.
    static func withDirection(_ model: IshikawaModel, _ direction: FlowDirection) -> IshikawaModel { model }

    static func longLabels(_ model: IshikawaModel, _ labels: inout LongLabels) {
        for n in model.nodes { labels.check(n.range, n.label) }
        labels.check(nil, model.title)
    }
}

/// The `ishikawa:` settings merfolk draws with: `diagramPadding` (the margin round the diagram). The
/// others (`useMaxWidth`, the base diagram settings) are reported as ignored.
final class IshikawaConfigSection: ConfigSection {
    override var key: String { "ishikawa" }
    override var directiveConfigKey: String { "ishikawa" }

    var diagramPadding: Double?

    override func clear() {
        diagramPadding = nil
    }

    override func read(_ map: ConfigValue, _ clearOnNull: Bool, _ reader: ConfigReader) {
        for i in 0..<map.keys.count where i < map.values.count {
            let key = utf16String(map.keys[i])
            let v = map.values[i]
            if v.kind == ConfigValue.null {
                if !clearOnNull { continue }
                if key == "diagramPadding" { diagramPadding = nil }
                continue
            }
            switch key {
            case "diagramPadding":
                // A margin of 0 to 1,000 points, as every family's padding.
                let n = v.kind == ConfigValue.number ? Double(utf16String(v.text)) : nil
                if let n, !n.isNaN {
                    diagramPadding = reader.clamped("ishikawa.\(key)", v, 0.0, 1000.0) ?? n
                } else {
                    reader.ignoredValue("ishikawa.\(key)", "it is not a number", v.start, v.end)
                }
            default:
                reader.ignored("ishikawa.\(key)", map.keyStarts.checkedValue(i), map.keyEnds.checkedValue(i))
            }
        }
    }
}
