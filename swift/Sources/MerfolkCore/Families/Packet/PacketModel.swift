// The packet diagram model: preview tier. Port changes line by line to PacketModel.kt.
//
// The fields are what Mermaid 12.2.0's PacketDB (diagrams/packet/db.ts) holds after its parser's
// populate (diagrams/packet/parser.ts): the fields as written and checked, packed into rows of
// `bitsPerRow` bits (a field across a row's end split into pieces, each piece's `bits` one less than
// its width, as Mermaid counts it), the common title and accessibility texts, and the `packet:`
// settings the renderer reads.

/// One field as written, `start-end: "label"`, `start: "label"` or `+bits: "label"`: its bits `start`
/// to `end` (JavaScript numbers, as Langium's INT converts them; integers unless the source wrote
/// digits past 2^53), its `label` (after Langium's string escapes), `elementId` (`field:` and its
/// index) and the `range` of its statement.
@_spi(Preview)
public struct PacketField: Hashable, Sendable, CustomStringConvertible {
    public let start: Double
    public let end: Double
    public let label: String
    public let elementId: String
    public let range: SourceRange

    package init(_ start: Double, _ end: Double, _ label: String, _ elementId: String, _ range: SourceRange) {
        self.start = start
        self.end = end
        self.label = label
        self.elementId = elementId
        self.range = range
    }

    public static func == (a: PacketField, b: PacketField) -> Bool {
        a.start.bitPattern == b.start.bitPattern && a.end.bitPattern == b.end.bitPattern && a.label.utf16.elementsEqual(b.label.utf16)
            && a.elementId.utf16.elementsEqual(b.elementId.utf16) && a.range == b.range
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(start.bitPattern)
        hasher.combine(end.bitPattern)
        hasher.combine(Array(label.utf16))
        hasher.combine(range)
    }

    public var description: String { "PacketField(\(elementId), \(JsNumber.string(start))-\(JsNumber.string(end)), \"\(label)\")" }
}

/// One piece of a field in one row, as PacketDB holds it: bits `start` to `end`, `bits` (the width, or
/// one less for a piece of a field split across rows, as Mermaid's getNextFittingBlock counts it), the
/// `label`, and `field`, the index of its field in `PacketModel.fields`.
@_spi(Preview)
public struct PacketBlock: Hashable, Sendable, CustomStringConvertible {
    public let start: Double
    public let end: Double
    public let bits: Double
    public let label: String
    public let field: Int

    package init(_ start: Double, _ end: Double, _ bits: Double, _ label: String, _ field: Int) {
        self.start = start
        self.end = end
        self.bits = bits
        self.label = label
        self.field = field
    }

    public static func == (a: PacketBlock, b: PacketBlock) -> Bool {
        a.start.bitPattern == b.start.bitPattern && a.end.bitPattern == b.end.bitPattern && a.bits.bitPattern == b.bits.bitPattern
            && a.label.utf16.elementsEqual(b.label.utf16) && a.field == b.field
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(start.bitPattern)
        hasher.combine(end.bitPattern)
        hasher.combine(field)
    }

    public var description: String { "PacketBlock(\(JsNumber.string(start))-\(JsNumber.string(end)), \"\(label)\")" }
}

/// A packet diagram (`packet`, `packet-beta`): its `fields` in source order, the `rows` PacketDB packs
/// them into, the `title` of a `title` statement (the last one; nil for none or an empty one),
/// `accTitle`, `accDescr`, the frontmatter title (`frontmatterTitle`, which Mermaid's render draws when
/// no `title` statement gives one), the `packet:` settings as written (`paddingY` without the 10 that
/// Mermaid's getConfig adds for `showBits`) and the source's `themeVariables`.
@_spi(Preview)
public struct PacketModel: Hashable, Sendable, CustomStringConvertible {
    public let fields: [PacketField]
    public let rows: [[PacketBlock]]
    public let title: String?
    public let accTitle: String?
    public let accDescr: String?
    public let frontmatterTitle: String?
    public let bitsPerRow: Int
    public let bitWidth: Double
    public let rowHeight: Double
    public let paddingX: Double
    public let paddingY: Double
    public let showBits: Bool
    public let descending: Bool
    public let themeVariables: [ThemeVariable]

    package static let defaultBitsPerRow = 32
    package static let defaultBitWidth = 32.0
    package static let defaultRowHeight = 32.0
    package static let defaultPadding = 5.0

    package init(
        _ fields: [PacketField], _ rows: [[PacketBlock]], title: String? = nil, accTitle: String? = nil, accDescr: String? = nil,
        frontmatterTitle: String? = nil, bitsPerRow: Int = PacketModel.defaultBitsPerRow, bitWidth: Double = PacketModel.defaultBitWidth,
        rowHeight: Double = PacketModel.defaultRowHeight, paddingX: Double = PacketModel.defaultPadding,
        paddingY: Double = PacketModel.defaultPadding, showBits: Bool = true, descending: Bool = false, themeVariables: [ThemeVariable] = []
    ) {
        self.fields = fields
        self.rows = rows
        self.title = title
        self.accTitle = accTitle
        self.accDescr = accDescr
        self.frontmatterTitle = frontmatterTitle
        self.bitsPerRow = bitsPerRow
        self.bitWidth = bitWidth
        self.rowHeight = rowHeight
        self.paddingX = paddingX
        self.paddingY = paddingY
        self.showBits = showBits
        self.descending = descending
        self.themeVariables = themeVariables
    }

    /// Packet diagrams have no direction.
    public var direction: FlowDirection? { nil }

    /// True with no field and no title: nothing to draw.
    public var isEmpty: Bool { fields.isEmpty && title == nil && frontmatterTitle == nil }

    /// The title the diagram draws (below its rows, as Mermaid's renderer puts it): the `title` statement's, else the frontmatter's.
    public var drawnTitle: String? { title ?? frontmatterTitle }

    public static func == (a: PacketModel, b: PacketModel) -> Bool {
        a.fields == b.fields && a.rows == b.rows && same(a.title, b.title) && same(a.accTitle, b.accTitle) && same(a.accDescr, b.accDescr)
            && same(a.frontmatterTitle, b.frontmatterTitle) && a.bitsPerRow == b.bitsPerRow && a.bitWidth.bitPattern == b.bitWidth.bitPattern
            && a.rowHeight.bitPattern == b.rowHeight.bitPattern && a.paddingX.bitPattern == b.paddingX.bitPattern
            && a.paddingY.bitPattern == b.paddingY.bitPattern && a.showBits == b.showBits && a.descending == b.descending
            && a.themeVariables == b.themeVariables
    }

    private static func same(_ a: String?, _ b: String?) -> Bool {
        guard let a, let b else { return a == nil && b == nil }
        return a.utf16.elementsEqual(b.utf16)
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(fields)
        hasher.combine(rows)
        hasher.combine(title.map { Array($0.utf16) })
        hasher.combine(bitsPerRow)
        hasher.combine(showBits)
        hasher.combine(descending)
    }

    public var description: String { "PacketModel(fields=\(fields)" + (title.map { ", title=\($0)" } ?? "") + ")" }
}
