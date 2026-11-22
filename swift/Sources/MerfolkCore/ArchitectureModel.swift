// The architecture diagram model: preview tier. Port changes line by line to ArchitectureModel.kt.
//
// The fields are what Mermaid 12.2.0's ArchitectureDB (diagrams/architecture/architectureDb.ts) holds
// after its parser's populateDb: the groups in order, the services then the junctions (populateDb
// adds every service before any junction), the edges and the `align` hints, each checked as the
// database checks them; the common title and accessibility texts; and the `architecture:` settings
// the renderer reads. Icons are names only: merfolk never fetches an icon pack.

/// A side of a service, junction or group an edge leaves or enters by: `L`, `R`, `T`, `B`.
@_spi(Preview)
public enum ArchitectureSide: String, Hashable, Sendable {
    case left = "L"
    case right = "R"
    case top = "T"
    case bottom = "B"

    /// The letter Mermaid writes: `L`, `R`, `T`, `B`.
    public var letter: String { rawValue }
}

/// What a node of an architecture diagram is: a `service` or a `junction`.
@_spi(Preview)
public enum ArchitectureNodeKind: Hashable, Sendable {
    case service
    case junction
}

/// A `group id(icon)[title] in parent`: its `id`, `icon` (the name in parentheses, such as `cloud` or
/// `logos:aws`; nil for none), `title` (nil for none), `parent` (the group it is in, or nil),
/// `elementId` (`cluster:` and its id) and the `range` of its statement.
@_spi(Preview)
public struct ArchitectureGroup: Hashable, Sendable, CustomStringConvertible {
    public let id: String
    public let icon: String?
    public let title: String?
    public let parent: String?
    public let elementId: String
    public let range: SourceRange

    package init(_ id: String, _ icon: String?, _ title: String?, _ parent: String?, _ elementId: String, _ range: SourceRange) {
        self.id = id
        self.icon = icon
        self.title = title
        self.parent = parent
        self.elementId = elementId
        self.range = range
    }

    public static func == (a: ArchitectureGroup, b: ArchitectureGroup) -> Bool {
        same(a.id, b.id) && same(a.icon, b.icon) && same(a.title, b.title) && same(a.parent, b.parent) && same(a.elementId, b.elementId)
            && a.range == b.range
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(Array(id.utf16))
        hasher.combine(range)
    }

    public var description: String { "ArchitectureGroup(\(id)" + (parent.map { " in \($0)" } ?? "") + ")" }
}

/// A `service id(icon)[title] in parent`, `service id "text"[title] in parent` or `junction id in parent`:
/// its `id`, `kind`, `icon` (a name, nil for none), `iconText` (a service's text in place of an icon,
/// after Langium's string escapes; nil for none), `title`, `parent` (its group, or nil), `elementId`
/// (`node:` and its id) and the `range` of its statement.
@_spi(Preview)
public struct ArchitectureNode: Hashable, Sendable, CustomStringConvertible {
    public let id: String
    public let kind: ArchitectureNodeKind
    public let icon: String?
    public let iconText: String?
    public let title: String?
    public let parent: String?
    public let elementId: String
    public let range: SourceRange

    package init(
        _ id: String, _ kind: ArchitectureNodeKind, _ icon: String?, _ iconText: String?, _ title: String?, _ parent: String?,
        _ elementId: String, _ range: SourceRange
    ) {
        self.id = id
        self.kind = kind
        self.icon = icon
        self.iconText = iconText
        self.title = title
        self.parent = parent
        self.elementId = elementId
        self.range = range
    }

    public static func == (a: ArchitectureNode, b: ArchitectureNode) -> Bool {
        same(a.id, b.id) && a.kind == b.kind && same(a.icon, b.icon) && same(a.iconText, b.iconText) && same(a.title, b.title)
            && same(a.parent, b.parent) && same(a.elementId, b.elementId) && a.range == b.range
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(Array(id.utf16))
        hasher.combine(kind)
        hasher.combine(range)
    }

    public var description: String { "ArchitectureNode(\(kind) \(id)" + (parent.map { " in \($0)" } ?? "") + ")" }
}

/// An edge, `lhs{group}:R <-[title]-> L:rhs{group}`: each end's id, the side it is joined at, whether
/// an arrow points into it (`lhsInto`, `rhsInto`) and whether the edge runs to the border of the end's
/// group instead (`{group}`: `lhsGroup`, `rhsGroup`); its `title` (nil for none), `elementId`
/// (`edge:lhs-rhs`, and `#` with a count for a repeat) and the `range` of its statement.
@_spi(Preview)
public struct ArchitectureEdge: Hashable, Sendable, CustomStringConvertible {
    public let lhsId: String
    public let lhsSide: ArchitectureSide
    public let lhsInto: Bool
    public let lhsGroup: Bool
    public let rhsId: String
    public let rhsSide: ArchitectureSide
    public let rhsInto: Bool
    public let rhsGroup: Bool
    public let title: String?
    public let elementId: String
    public let range: SourceRange

    package init(
        _ lhsId: String, _ lhsSide: ArchitectureSide, _ lhsInto: Bool, _ lhsGroup: Bool, _ rhsId: String, _ rhsSide: ArchitectureSide,
        _ rhsInto: Bool, _ rhsGroup: Bool, _ title: String?, _ elementId: String, _ range: SourceRange
    ) {
        self.lhsId = lhsId
        self.lhsSide = lhsSide
        self.lhsInto = lhsInto
        self.lhsGroup = lhsGroup
        self.rhsId = rhsId
        self.rhsSide = rhsSide
        self.rhsInto = rhsInto
        self.rhsGroup = rhsGroup
        self.title = title
        self.elementId = elementId
        self.range = range
    }

    public static func == (a: ArchitectureEdge, b: ArchitectureEdge) -> Bool {
        same(a.lhsId, b.lhsId) && a.lhsSide == b.lhsSide && a.lhsInto == b.lhsInto && a.lhsGroup == b.lhsGroup && same(a.rhsId, b.rhsId)
            && a.rhsSide == b.rhsSide && a.rhsInto == b.rhsInto && a.rhsGroup == b.rhsGroup && same(a.title, b.title)
            && same(a.elementId, b.elementId) && a.range == b.range
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(Array(elementId.utf16))
        hasher.combine(range)
    }

    public var description: String { "ArchitectureEdge(\(lhsId):\(lhsSide.letter) -- \(rhsSide.letter):\(rhsId))" }
}

/// An `align row a b c` or `align column a b` hint: `row` (else a column), its `members` in order, and its `range`.
@_spi(Preview)
public struct ArchitectureAlignment: Hashable, Sendable, CustomStringConvertible {
    public let row: Bool
    public let members: [String]
    public let range: SourceRange

    package init(_ row: Bool, _ members: [String], _ range: SourceRange) {
        self.row = row
        self.members = members
        self.range = range
    }

    public static func == (a: ArchitectureAlignment, b: ArchitectureAlignment) -> Bool {
        a.row == b.row && a.members.count == b.members.count && zip(a.members, b.members).allSatisfy { same($0, $1) } && a.range == b.range
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(row)
        hasher.combine(range)
    }

    public var description: String { "ArchitectureAlignment(" + (row ? "row" : "column") + " \(members))" }
}

/// An architecture diagram (`architecture-beta`): its `groups`, `nodes` (the services, then the
/// junctions, as Mermaid's database holds them), `edges` and `alignments`; the `title` of a `title`
/// statement (Mermaid's renderer does not draw it), `accTitle`, `accDescr`, the frontmatter title, the
/// `architecture:` settings (`iconSize`, `padding`, `fontSize`, as written) and the source's
/// `themeVariables`.
@_spi(Preview)
public struct ArchitectureModel: Hashable, Sendable, CustomStringConvertible {
    public let groups: [ArchitectureGroup]
    public let nodes: [ArchitectureNode]
    public let edges: [ArchitectureEdge]
    public let alignments: [ArchitectureAlignment]
    public let title: String?
    public let accTitle: String?
    public let accDescr: String?
    public let frontmatterTitle: String?
    public let iconSize: Double
    public let padding: Double
    public let fontSize: Double
    public let themeVariables: [ThemeVariable]

    package static let defaultIconSize = 80.0
    package static let defaultPadding = 40.0
    package static let defaultFontSize = 16.0

    package init(
        _ groups: [ArchitectureGroup], _ nodes: [ArchitectureNode], _ edges: [ArchitectureEdge], alignments: [ArchitectureAlignment] = [],
        title: String? = nil, accTitle: String? = nil, accDescr: String? = nil, frontmatterTitle: String? = nil,
        iconSize: Double = ArchitectureModel.defaultIconSize, padding: Double = ArchitectureModel.defaultPadding,
        fontSize: Double = ArchitectureModel.defaultFontSize, themeVariables: [ThemeVariable] = []
    ) {
        self.groups = groups
        self.nodes = nodes
        self.edges = edges
        self.alignments = alignments
        self.title = title
        self.accTitle = accTitle
        self.accDescr = accDescr
        self.frontmatterTitle = frontmatterTitle
        self.iconSize = iconSize
        self.padding = padding
        self.fontSize = fontSize
        self.themeVariables = themeVariables
    }

    /// Architecture diagrams have no direction: each edge says which sides it joins.
    public var direction: FlowDirection? { nil }

    /// True with no group and no node: nothing to draw.
    public var isEmpty: Bool { groups.isEmpty && nodes.isEmpty }

    public static func == (a: ArchitectureModel, b: ArchitectureModel) -> Bool {
        a.groups == b.groups && a.nodes == b.nodes && a.edges == b.edges && a.alignments == b.alignments && same(a.title, b.title)
            && same(a.accTitle, b.accTitle) && same(a.accDescr, b.accDescr) && same(a.frontmatterTitle, b.frontmatterTitle)
            && a.iconSize.bitPattern == b.iconSize.bitPattern && a.padding.bitPattern == b.padding.bitPattern
            && a.fontSize.bitPattern == b.fontSize.bitPattern && a.themeVariables == b.themeVariables
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(groups)
        hasher.combine(nodes)
        hasher.combine(edges)
    }

    public var description: String { "ArchitectureModel(groups=\(groups), nodes=\(nodes), edges=\(edges))" }
}

/// Two optional strings equal by UTF-16 units, as Kotlin compares them (Swift's `==` is canonical equivalence).
private func same(_ a: String?, _ b: String?) -> Bool {
    guard let a, let b else { return a == nil && b == nil }
    return a.utf16.elementsEqual(b.utf16)
}
