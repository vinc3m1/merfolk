// The kanban board model: preview tier. Port changes line by line to KanbanModel.kt.
//
// The model keeps what Mermaid 12.2.0's kanban database holds after a parse (diagrams/kanban/kanbanDb.ts):
// the columns (its sections: the nodes as indented as the first one) in source order, each with the
// cards (every other node) added after it, and each node's metadata from its shape data
// (`@{ ticket: …, assigned: …, priority: … }`) and decorations. Element ids come from the source
// (node ids), which a line appended later never changes.

/// One column or card of a kanban board.
///
/// `id` is the id as written (`id1` in `id1[Todo]`; the text itself for `[Todo]` or a bare id, white
/// space after it included, as Mermaid keeps it); `elementId` the scene element's id, `column:` or
/// `card:` + `id`, with `#2`, `#3`, … for a later node of the same id; `label` the text as written
/// (Mermaid's `descr`, or the shape data's `label`), read as Markdown; `text` and `spans` what is
/// drawn; `level` the node's indentation in UTF-16 units (a tab counts one), as Mermaid keeps it;
/// `ticket` the shape data's `ticket` as JavaScript's `String()` writes it; `priority` its `priority`
/// as written (`Very High`, `High`, `Low`, `Very Low` mark a card; others, `Medium` among them, do
/// not); `assigned` its `assigned`; `icon` the `::icon(…)` decoration or the shape data's `icon` (merfolk
/// draws no icon fonts); `cssClass` the `:::` decoration (CSS classes; merfolk keeps them as data).
@_spi(Preview)
public struct KanbanItem: Hashable, Sendable, CustomStringConvertible {
    public let id: String
    public let elementId: String
    public let label: String
    public let text: String
    public let spans: [TextSpan]
    public let level: Int
    public let ticket: String?
    public let priority: String?
    public let assigned: String?
    public let icon: String?
    public let cssClass: String?
    public let range: SourceRange

    package init(
        _ id: String, _ elementId: String, _ label: String, _ text: String, _ spans: [TextSpan], _ level: Int, _ ticket: String?,
        _ priority: String?, _ assigned: String?, _ icon: String?, _ cssClass: String?, _ range: SourceRange
    ) {
        self.id = id
        self.elementId = elementId
        self.label = label
        self.text = text
        self.spans = spans
        self.level = level
        self.ticket = ticket
        self.priority = priority
        self.assigned = assigned
        self.icon = icon
        self.cssClass = cssClass
        self.range = range
    }

    public var description: String { "KanbanItem(\(elementId), \"\(label)\")" }

    /// This node with its decorations set.
    func decorated(_ icon: String?, _ cssClass: String?) -> KanbanItem {
        KanbanItem(id, elementId, label, text, spans, level, ticket, priority, assigned, icon, cssClass, range)
    }
}

/// A column: its own `item` (its title and metadata) and its `cards`, in source order.
@_spi(Preview)
public struct KanbanColumn: Hashable, Sendable, CustomStringConvertible {
    public let item: KanbanItem
    public let cards: [KanbanItem]

    package init(_ item: KanbanItem, _ cards: [KanbanItem]) {
        self.item = item
        self.cards = cards
    }

    public var description: String { "KanbanColumn(\(item.elementId), cards=\(cards))" }
}

/// A kanban board (`kanban`): `columns` in source order, the frontmatter `title` (Mermaid draws none),
/// the source's `themeVariables`, and the `kanban:` settings merfolk draws with: `sectionWidth` (a
/// column's width, Mermaid's `kanban.sectionWidth`, 200 by default) and `ticketBaseUrl` (a card's
/// ticket link, `#TICKET#` replaced by the ticket). Mermaid's kanban grammar has no `accTitle`,
/// `accDescr` or `title` statement; a board has no direction.
@_spi(Preview)
public struct KanbanModel: Hashable, Sendable, CustomStringConvertible {
    public let columns: [KanbanColumn]
    public let title: String?
    public let themeVariables: [ThemeVariable]
    public let sectionWidth: Double
    public let ticketBaseUrl: String

    static let defaultSectionWidth = 200.0
    static let mark = "#TICKET#"

    /// The most of a ticket link kept: the default source length limit.
    static let maxLinkLength = 50_000

    package init(
        _ columns: [KanbanColumn], title: String? = nil, themeVariables: [ThemeVariable] = [],
        sectionWidth: Double = KanbanModel.defaultSectionWidth, ticketBaseUrl: String = ""
    ) {
        self.columns = columns
        self.title = title
        self.themeVariables = themeVariables
        self.sectionWidth = sectionWidth
        self.ticketBaseUrl = ticketBaseUrl
    }

    public var direction: FlowDirection? { nil }

    public var isEmpty: Bool { columns.isEmpty }

    public var description: String { "KanbanModel(columns=\(columns))" }

    /// The link of `card`'s ticket: `ticketBaseUrl` with its first `#TICKET#` replaced by the ticket as
    /// JavaScript's `String.replace` does it (`$&`, `$$`, `` $` `` and `$'` in the ticket are patterns),
    /// or nil when there is no ticket or no base URL. This is the raw link Mermaid writes as the anchor's
    /// href, not sanitised: the card's tap (`SceneElement.click`) carries it after Mermaid's URL sanitising,
    /// so a `javascript:` base URL reaches the host as `about:blank`.
    ///
    /// Each `` $` `` and `$'` repeats part of the base URL, so a ticket of them can make a link as long as
    /// the square of the source: Mermaid writes all of it; merfolk keeps its first 50,000 UTF-16 units (the
    /// default source length limit, ``Limits/maxSourceLength``), never ending inside a surrogate pair, and
    /// builds no more than that.
    public func ticketLink(_ card: KanbanItem) -> String? {
        guard let ticket = card.ticket, !ticket.isEmpty, !ticketBaseUrl.isEmpty else { return nil }
        let base = Array(ticketBaseUrl.utf16)
        let markUnits = Array(KanbanModel.mark.utf16)
        guard let at = KanbanModel.indexOf(base, markUnits) else { return ticketBaseUrl }
        let after = at + markUnits.count
        let t = Array(ticket.utf16)
        // The whole link's length, then as much of it as is kept.
        var length = at + (base.count - after)
        var i = 0
        while i < t.count {
            if t[i] == ch("$") && i + 1 < t.count {
                let d = t[i + 1]
                let expanded = d == ch("$") ? 1 : d == ch("&") ? markUnits.count : d == ch("`") ? at : d == ch("'") ? base.count - after : -1
                if expanded >= 0 {
                    length += expanded
                    i += 2
                    continue
                }
            }
            length += 1
            i += 1
        }
        let limit = KanbanModel.maxLinkLength
        var b: [UInt16] = []
        b.reserveCapacity(min(length, limit))
        func put(_ s: [UInt16], _ from: Int, _ to: Int) {
            let room = limit - b.count
            if room > 0 { b.append(contentsOf: s[from..<(to - from < room ? to : from + room)]) }
        }
        put(base, 0, at)
        i = 0
        while i < t.count && b.count < limit {
            let c = t[i]
            if c == ch("$") && i + 1 < t.count {
                let d = t[i + 1]
                if d == ch("$") {
                    b.append(ch("$"))
                    i += 2
                    continue
                }
                if d == ch("&") {
                    put(markUnits, 0, markUnits.count)
                    i += 2
                    continue
                }
                if d == ch("`") {
                    put(base, 0, at)
                    i += 2
                    continue
                }
                if d == ch("'") {
                    put(base, after, base.count)
                    i += 2
                    continue
                }
            }
            b.append(c)
            i += 1
        }
        put(base, after, base.count)
        if length > limit, let last = b.last, UTF16.isLeadSurrogate(last) { b.removeLast() }
        return utf16String(b)
    }

    /// The first index of `needle` in `haystack`, or nil.
    private static func indexOf(_ haystack: [UInt16], _ needle: [UInt16]) -> Int? {
        if needle.isEmpty || haystack.count < needle.count { return needle.isEmpty ? 0 : nil }
        var i = 0
        while i + needle.count <= haystack.count {
            var same = true
            for k in 0..<needle.count where haystack[i + k] != needle[k] {
                same = false
                break
            }
            if same { return i }
            i += 1
        }
        return nil
    }
}
