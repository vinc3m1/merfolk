// The kanban board family's entry points: internal. Port changes line by line to KanbanFamily.kt.
//
// The lexer is OutlineLexer's kanban mode (OutlineLexer.swift), the parser KanbanParser.swift (Mermaid
// 12.2.0's kanban.jison and kanban database), the model KanbanModel.swift, the layout and scene
// KanbanScene.swift (Mermaid's kanban renderer and its kanbanSection and kanbanItem shapes). `Families`
// and `DiagramModel` call only what is below.

enum KanbanFamily: DiagramFamily {
    typealias Model = KanbanModel

    static let diagramType = DiagramType.kanban
    static let corpusName = "kanban"
    static let mermaidIds: [String] = ["kanban"]
    static let displayName = "Kanban board"
    static let summaryNouns: [SummaryNoun] = [SummaryNoun(.column, "column", "columns"), SummaryNoun(.card, "card", "cards")]
    static let codeBlock: DiagnosticCodeBlock? = DiagnosticCodeBlock(760, 20)

    static func model(_ model: DiagramModel) -> KanbanModel? { if case .kanban(let m) = model { m } else { nil } }

    static func wrap(_ model: KanbanModel) -> DiagramModel { .kanban(model) }

    /// `MF1761`: a node after a card indented less than the first column (Mermaid's database: "Items
    /// without section detected").
    static var cardWithoutColumn: DiagnosticCode { DiagnosticCode.family("MF1761") }

    /// `MF1762`: `::icon(…)` or `:::class` before any node, which is a TypeError in Mermaid's database.
    static var decorationWithoutNode: DiagnosticCode { DiagnosticCode.family("MF1762") }

    static var codes: [DiagnosticCode] { [cardWithoutColumn, decorationWithoutNode] }

    /// The family's settings: the `kanban:` object of the frontmatter `config:` and of directives.
    static func configSection() -> ConfigSection { KanbanConfigSection() }

    /// Parses `context`'s source, which Mermaid detects as a kanban board. Strict mode accepts and
    /// rejects as Mermaid 12.2.0 does; lenient mode skips bad statements with a warning.
    static func parse(_ context: ParseContext) -> ParseResult { KanbanParser(context).parse() }

    /// `Merfolk.scene` for `model`. Under `LayoutPolicy.adaptive`, a board whose row of columns does not
    /// fit `viewport` at readable size is folded into rows of columns as wide as the width class allows.
    static func scene(
        _ model: KanbanModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?, now: Double?
    ) -> SceneResult {
        KanbanScene.scene(model, measurer, theme, control, viewport, policy)
    }

    /// `EstimatedSize.of` for `model`, before it is fitted to a width: counts only, no text measured.
    static func estimate(_ model: KanbanModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        KanbanScene.estimate(model, viewport, policy)
    }

    /// The element ids of `model`'s scene, in its element-table order: each column, then its cards.
    static func elementIds(_ model: KanbanModel) -> [String] {
        var ids: [String] = []
        for c in model.columns {
            ids.append(c.item.elementId)
            for card in c.cards { ids.append(card.elementId) }
        }
        return ids
    }

    /// A kanban board has no direction; never called.
    static func withDirection(_ model: KanbanModel, _ direction: FlowDirection) -> KanbanModel { model }

    static func longLabels(_ model: KanbanModel, _ labels: inout LongLabels) {
        for c in model.columns {
            labels.check(c.item.range, LongLabels.lexed(c.item.label))
            for card in c.cards { labels.check(card.range, LongLabels.lexed(card.label), card.ticket, card.assigned) }
        }
        labels.check(nil, model.title)
    }

    /// A column's or a card's `::icon(…)` or shape data `icon`: merfolk has no icon font, and draws it without the icon.
    static func notDrawn(_ model: KanbanModel, _ out: inout NotDrawn) {
        for c in model.columns {
            if let icon = c.item.icon { out.icon(c.item.range, icon, "the column without it") }
            for card in c.cards {
                guard let icon = card.icon else { continue }
                out.icon(card.range, icon, "the card without it")
            }
        }
    }

    static func derivedColors(_ resolved: ResolvedColors, _ base: Palette, dark: Bool) -> [PaletteEntry] {
        KanbanScene.derived(resolved)
    }
}

/// The `kanban:` settings merfolk draws with: `sectionWidth` (a column's width) and `ticketBaseUrl` (a
/// card's ticket link). The others (`padding`, `useMaxWidth`) are reported as ignored.
final class KanbanConfigSection: ConfigSection {
    override var key: String { "kanban" }
    override var directiveConfigKey: String { "kanban" }

    var sectionWidth: Double?
    var ticketBaseUrl: String?

    override func clear() {
        sectionWidth = nil
        ticketBaseUrl = nil
    }

    override func read(_ map: ConfigValue, _ clearOnNull: Bool, _ reader: ConfigReader) {
        for i in 0..<map.keys.count where i < map.values.count {
            let key = utf16String(map.keys[i])
            let v = map.values[i]
            if v.kind == ConfigValue.null {
                if !clearOnNull { continue }
                switch key {
                case "sectionWidth": sectionWidth = nil
                case "ticketBaseUrl": ticketBaseUrl = nil
                default: break
                }
                continue
            }
            switch key {
            case "sectionWidth":
                // Mermaid's renderer takes `sectionWidth || 200`; merfolk draws a number from 80 to 2000.
                let n = v.kind == ConfigValue.number ? Double(utf16String(v.text)) : nil
                if let n, n > 0.0 {
                    sectionWidth = reader.clamped("kanban.\(key)", v, 80.0, 2000.0) ?? n
                } else {
                    reader.ignored("kanban.\(key)", map.keyStarts.checkedValue(i), map.keyEnds.checkedValue(i))
                }
            case "ticketBaseUrl":
                if v.kind == ConfigValue.string {
                    ticketBaseUrl = utf16String(v.text)
                } else {
                    reader.ignored("kanban.\(key)", map.keyStarts.checkedValue(i), map.keyEnds.checkedValue(i))
                }
            default:
                reader.ignored("kanban.\(key)", map.keyStarts.checkedValue(i), map.keyEnds.checkedValue(i))
            }
        }
    }
}
