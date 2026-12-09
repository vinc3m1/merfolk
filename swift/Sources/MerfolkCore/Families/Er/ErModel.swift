// The entity relationship diagram model: preview tier. Port changes line by line to ErModel.kt.
//
// The fields are Mermaid 12.2.0's ErDB (diagrams/er/erDb.ts), in its order: entities by first
// mention, relationships in source order, subgraphs in the order their `end` closes them, classDefs
// in first-definition order. Names are kept as written (`#quot;` stays as it is, as Mermaid's
// database holds it after its entity placeholders are turned back).

/// A relationship end's cardinality, as Mermaid's ErDB names it. The symbols and words for each are
/// erDiagram.jison's: `zeroOrOne` `|o`, `o|`, `zero or one`, `one or zero`; `zeroOrMore` `}o`,
/// `o{`, `zero or more`, `zero or many`, `many`, `many(0)`, `0+`; `oneOrMore` `}|`, `|{`,
/// `one or more`, `one or many`, `many(1)`, `1+`; `onlyOne` `||`, `one`, `only one`, `1`;
/// `mdParent` `u`, which Mermaid 12.2.0 parses but draws no marker for. The raw value is Mermaid's name.
@_spi(Preview)
public enum ErCardinality: String, Hashable, Sendable {
    case zeroOrOne = "ZERO_OR_ONE"
    case zeroOrMore = "ZERO_OR_MORE"
    case oneOrMore = "ONE_OR_MORE"
    case onlyOne = "ONLY_ONE"
    case mdParent = "MD_PARENT"
}

/// One attribute row: its `type` (with a trailing `?` when written), `name`, `keys` (`PK`, `FK`,
/// `UK` as written, in order) and `comment` (empty for none).
@_spi(Preview)
public struct ErAttribute: Hashable, Sendable, CustomStringConvertible {
    public let type: String
    public let name: String
    public let keys: [String]
    public let comment: String

    package init(_ type: String, _ name: String, _ keys: [String], _ comment: String) {
        self.type = type
        self.name = name
        self.keys = keys
        self.comment = comment
    }

    public var description: String {
        "ErAttribute(\(type) \(name)" + (keys.isEmpty ? "" : " \(keys)") + (comment.isEmpty ? "" : " \"\(comment)\"") + ")"
    }
}

/// An entity: its `name` (as written, without the quotes), `elementId` (`node:` + name), its `alias`
/// (`name["Alias"]`, the text drawn in its header; nil for none), its `attributes` in order (every
/// block of the entity adds to them), the `classes` given by `:::` and `class` (Mermaid's `default`
/// class is not listed), its `style` declarations, and the `range` of its first mention.
@_spi(Preview)
public struct ErEntity: Hashable, Sendable, CustomStringConvertible {
    public let name: String
    public let elementId: String
    public let alias: String?
    public let attributes: [ErAttribute]
    public let classes: [String]
    public let styles: [String]
    public let range: SourceRange

    package init(
        _ name: String, _ elementId: String, _ alias: String?, _ attributes: [ErAttribute], _ classes: [String], _ styles: [String],
        _ range: SourceRange
    ) {
        self.name = name
        self.elementId = elementId
        self.alias = alias
        self.attributes = attributes
        self.classes = classes
        self.styles = styles
        self.range = range
    }

    /// What the header shows: the alias, else the name.
    public var label: String { alias ?? name }

    public var description: String {
        "ErEntity(\(elementId)" + (alias.map { ", alias=\($0)" } ?? "") + ", attributes=\(attributes)"
            + (classes.isEmpty ? "" : ", classes=\(classes)") + (styles.isEmpty ? "" : ", styles=\(styles)") + ", \(range))"
    }
}

/// A relationship `entityA cardB--cardA entityB : role`. `entityA` and `entityB` are entity names, or
/// the id of a subgraph that existed when it was written (Mermaid then links the subgraph).
/// `cardA` is the cardinality at `entityB`'s end and `cardB` the one at `entityA`'s, as Mermaid names
/// them (`A |o--|{ B` has `cardB` zeroOrOne and `cardA` oneOrMore). `identifying` is `--` (or
/// `to`), drawn solid; `..`, `.-`, `-.` and `optionally to` are non-identifying, drawn dashed.
/// `elementId` is `edge:` + entityA + `--` + entityB + `#` and how many relationships between the two
/// came before it, raised past any id an earlier relationship has (names may begin or end with `-`,
/// so `A-` with `B` and `A` with `-B` join to the same text).
@_spi(Preview)
public struct ErRelationship: Hashable, Sendable, CustomStringConvertible {
    public let elementId: String
    public let entityA: String
    public let entityB: String
    public let role: String
    public let cardA: ErCardinality
    public let cardB: ErCardinality
    public let identifying: Bool
    public let range: SourceRange

    package init(
        _ elementId: String, _ entityA: String, _ entityB: String, _ role: String, _ cardA: ErCardinality, _ cardB: ErCardinality,
        _ identifying: Bool, _ range: SourceRange
    ) {
        self.elementId = elementId
        self.entityA = entityA
        self.entityB = entityB
        self.role = role
        self.cardA = cardA
        self.cardB = cardB
        self.identifying = identifying
        self.range = range
    }

    public var description: String {
        "ErRelationship(\(elementId), \(cardB.rawValue) \(identifying ? "--" : "..") \(cardA.rawValue), \"\(role)\", \(range))"
    }
}

/// A subgraph (`subgraph id [title] … end`): its `id`, `elementId` (`cluster:` + id), `title`, the
/// `members` Mermaid's grammar lists for it (entity names and the ids of the subgraphs inside, but also
/// what other statements inside hand up, such as `classDef` or an accessibility title, as Mermaid's
/// database holds them; a name already in an earlier subgraph is left out), its own `direction` (nil
/// for none), its `classes` and `style` declarations, and the `range` from `subgraph` through `end`.
@_spi(Preview)
public struct ErSubgraph: Hashable, Sendable, CustomStringConvertible {
    public let id: String
    public let elementId: String
    public let title: String
    public let members: [String]
    public let direction: FlowDirection?
    public let classes: [String]
    public let styles: [String]
    public let range: SourceRange

    package init(
        _ id: String, _ elementId: String, _ title: String, _ members: [String], _ direction: FlowDirection?, _ classes: [String],
        _ styles: [String], _ range: SourceRange
    ) {
        self.id = id
        self.elementId = elementId
        self.title = title
        self.members = members
        self.direction = direction
        self.classes = classes
        self.styles = styles
        self.range = range
    }

    public var description: String {
        "ErSubgraph(\(elementId), \"\(title)\", members=\(members), direction=\(direction.map { "\($0)" } ?? "nil"), \(range))"
    }
}

/// The `er:` settings merfolk draws with, Mermaid 12.2.0's defaults unless the source's configuration
/// sets them: the padding beside an entity's texts (`diagramPadding`, Mermaid's name for erBox's
/// column padding), the padding above and below them (`entityPadding`; an entity with attributes
/// takes both 1.25 times, as erBox does), the width a box without attributes is at least
/// (`minEntityWidth`), and the layout's `nodeSpacing` and `rankSpacing` (nil,
/// or 0 as Mermaid's `||` reads it, for merfolk's own: 48 and 80).
@_spi(Preview)
public struct ErSettings: Hashable, Sendable, CustomStringConvertible {
    public let diagramPadding: Double
    public let entityPadding: Double
    public let minEntityWidth: Double
    public let nodeSpacing: Double?
    public let rankSpacing: Double?

    package init(
        diagramPadding: Double = 20.0, entityPadding: Double = 15.0, minEntityWidth: Double = 100.0, nodeSpacing: Double? = nil,
        rankSpacing: Double? = nil
    ) {
        self.diagramPadding = diagramPadding
        self.entityPadding = entityPadding
        self.minEntityWidth = minEntityWidth
        self.nodeSpacing = nodeSpacing
        self.rankSpacing = rankSpacing
    }

    public var description: String {
        "ErSettings(diagramPadding=\(diagramPadding), entityPadding=\(entityPadding), minEntityWidth=\(minEntityWidth), "
            + "nodeSpacing=\(nodeSpacing.map { "\($0)" } ?? "nil"), rankSpacing=\(rankSpacing.map { "\($0)" } ?? "nil"))"
    }

    static let standard = ErSettings()
}

/// An entity relationship diagram (`erDiagram`): `entities`, `relationships`, `subgraphs` and
/// `classDefs` as Mermaid 12.2.0's ErDB holds them, the `direction` (`direction` outside a subgraph;
/// TB by default), `accTitle`, `accDescr`, the frontmatter `title`, the source's `themeVariables` and
/// the `er:` `settings`.
@_spi(Preview)
public struct ErModel: Hashable, Sendable, CustomStringConvertible {
    public let direction: FlowDirection
    public let entities: [ErEntity]
    public let relationships: [ErRelationship]
    public let subgraphs: [ErSubgraph]
    public let classDefs: [FlowClassDef]
    public let accTitle: String?
    public let accDescr: String?
    public let title: String?
    public let themeVariables: [ThemeVariable]
    public let settings: ErSettings

    package init(
        _ direction: FlowDirection, _ entities: [ErEntity], _ relationships: [ErRelationship], subgraphs: [ErSubgraph] = [],
        classDefs: [FlowClassDef] = [], accTitle: String? = nil, accDescr: String? = nil, title: String? = nil,
        themeVariables: [ThemeVariable] = [], settings: ErSettings = ErSettings.standard
    ) {
        self.direction = direction
        self.entities = entities
        self.relationships = relationships
        self.subgraphs = subgraphs
        self.classDefs = classDefs
        self.accTitle = accTitle
        self.accDescr = accDescr
        self.title = title
        self.themeVariables = themeVariables
        self.settings = settings
    }

    /// True when there is nothing to draw yet.
    public var isEmpty: Bool { entities.isEmpty && subgraphs.isEmpty }

    public var description: String {
        "ErModel(\(direction), entities=\(entities), relationships=\(relationships)"
            + (subgraphs.isEmpty ? "" : ", subgraphs=\(subgraphs)") + ")"
    }
}
