// The block diagram model: preview tier. Port changes line by line to BlockModel.kt.
//
// The fields are what Mermaid 12.2.0's block database (diagrams/block/blockDB.ts) holds after a parse:
// its map of blocks in insertion order (getBlocksFlat), the hierarchy of blocks under the root
// (getBlocks and each composite's children), the edges and the style classes. Texts are as written,
// with Mermaid's entity placeholders turned back into the source's `#name;` (as the oracle's
// projection does). Mermaid's quirks are kept, because its renderer draws from the same database: a
// block in a chain of links after the first link, and a composite whose header is a link, have no id
// (nil here, `undefined` in Mermaid); a block that a `class` statement names before it is declared
// is in the map but never in the hierarchy.

/// A block's type: Mermaid's `BlockType` for a block, by its `mermaidName`.
@_spi(Preview)
public enum BlockType: String, Hashable, Sendable, CaseIterable {
    /// A bare id, or brackets that do not pair (`a("x"]`): drawn as a rectangle.
    case na = "na"
    /// `a["x"]`.
    case square = "square"
    /// `a("x")`: a rectangle with corners of radius 5.
    case round = "round"
    /// `a(("x"))`.
    case circle = "circle"
    /// `a>"x"]`: a rectangle with a notch on the left.
    case odd = "rect_left_inv_arrow"
    /// `a{"x"}`.
    case diamond = "diamond"
    /// `a{{"x"}}`.
    case hexagon = "hexagon"
    /// `a(["x"])`.
    case stadium = "stadium"
    /// `a[["x"]]`.
    case subroutine = "subroutine"
    /// `a[("x")]`.
    case cylinder = "cylinder"
    /// `a((("x")))`.
    case doubleCircle = "doublecircle"
    /// `a[/"x"/]`.
    case leanRight = "lean_right"
    /// `a[\"x"\]`.
    case leanLeft = "lean_left"
    /// `a[/"x"\]`.
    case trapezoid = "trapezoid"
    /// `a[\"x"/]`.
    case invTrapezoid = "inv_trapezoid"
    /// `a<["x"]>(right)`.
    case blockArrow = "block_arrow"
    /// `space` or `space:n`: an empty cell.
    case space = "space"
    /// `block:id` … `end` or `block` … `end`, and the root.
    case composite = "composite"

    /// Mermaid's name for the type.
    public var mermaidName: String { rawValue }

    /// blockDB's typeStr2Type: the type an opening and a closing bracket make.
    static func ofBrackets(_ typeStr: String) -> BlockType {
        switch typeStr {
        case "[]": return .square
        case "()": return .round
        case "(())": return .circle
        case ">]": return .odd
        case "{}": return .diamond
        case "{{}}": return .hexagon
        case "([])": return .stadium
        case "[[]]": return .subroutine
        case "[()]": return .cylinder
        case "((()))": return .doubleCircle
        case "[//]": return .leanRight
        case "[\\\\]": return .leanLeft
        case "[/\\]": return .trapezoid
        case "[\\/]": return .invTrapezoid
        case "<[]>": return .blockArrow
        default: return .na
        }
    }
}

/// One block as Mermaid's database holds it: its `id` (nil for a block Mermaid gives no id), `type`
/// (nil where Mermaid's is undefined), `label` (nil where undefined; a composite's is empty unless its
/// header gives one), `widthInColumns` (`a:3`; 1 for a lone block, nil for one written in a link),
/// `columns` (a composite's `columns n`, -1 for `columns auto` or none at the root; nil where
/// unset), `spaceCount` (`space:n`), the block arrow's `directions` as lexed (`right`, ` down`, `x `),
/// `classes` and `styles` (from `class` and `style` statements), `colorIndex` (a composite's palette
/// slot, in declaration order), the blocks the hierarchy holds under it (`children`, indices into
/// `BlockModel.nodes`), whether Mermaid made the id up (`generated`: a space block, its copies and a
/// composite without an id), its `elementId` in scenes and the `range` of the statement that made it.
@_spi(Preview)
public struct BlockNode: Hashable, Sendable, CustomStringConvertible {
    public let id: String?
    public let type: BlockType?
    public let label: String?
    public let widthInColumns: Double?
    public let columns: Double?
    public let spaceCount: Double?
    public let directions: [String]?
    public let classes: [String]?
    public let styles: [String]?
    public let colorIndex: Int?
    public let children: [Int]
    public let generated: Bool
    public let elementId: String
    public let range: SourceRange

    package init(
        _ id: String?, _ type: BlockType?, _ label: String?, _ widthInColumns: Double?, _ columns: Double?, _ spaceCount: Double?,
        _ directions: [String]?, _ classes: [String]?, _ styles: [String]?, _ colorIndex: Int?, _ children: [Int], _ generated: Bool,
        _ elementId: String, _ range: SourceRange
    ) {
        self.id = id
        self.type = type
        self.label = label
        self.widthInColumns = widthInColumns
        self.columns = columns
        self.spaceCount = spaceCount
        self.directions = directions
        self.classes = classes
        self.styles = styles
        self.colorIndex = colorIndex
        self.children = children
        self.generated = generated
        self.elementId = elementId
        self.range = range
    }

    public var description: String { "BlockNode(\(id ?? "nil"), \(type?.mermaidName ?? "nil"), \"\(label ?? "nil")\", \(children.count) children)" }
}

/// An edge's end, by Mermaid's arrow type name (`mermaidName`).
@_spi(Preview)
public enum BlockArrow: String, Hashable, Sendable, CaseIterable {
    /// No arrowhead: `---` at the end.
    case none = ""
    /// No arrowhead at the start (Mermaid's `arrow_open`).
    case open = "arrow_open"
    /// `>` or `<`.
    case point = "arrow_point"
    /// `x`.
    case cross = "arrow_cross"
    /// `o`.
    case circle = "arrow_circle"

    /// Mermaid's name for the arrow type.
    public var mermaidName: String { rawValue }
}

/// An edge, `a --> b` or `a -- "label" --> b`: its `id` as Mermaid makes it (`<count>-<start>-<end>`),
/// the ids of its `start` and `end` blocks (nil where Mermaid's is undefined), its `label` (empty for
/// none), the arrows at each end, `thick` (`==`) and `dotted` (`.-`), the block arrow `directions` of
/// its end block as Mermaid copies them, its `elementId` and the `range` of the statement.
@_spi(Preview)
public struct BlockEdge: Hashable, Sendable, CustomStringConvertible {
    public let id: String
    public let start: String?
    public let end: String?
    public let label: String
    public let arrowStart: BlockArrow
    public let arrowEnd: BlockArrow
    public let thick: Bool
    public let dotted: Bool
    public let directions: [String]?
    public let elementId: String
    public let range: SourceRange

    package init(
        _ id: String, _ start: String?, _ end: String?, _ label: String, _ arrowStart: BlockArrow, _ arrowEnd: BlockArrow, _ thick: Bool,
        _ dotted: Bool, _ directions: [String]?, _ elementId: String, _ range: SourceRange
    ) {
        self.id = id
        self.start = start
        self.end = end
        self.label = label
        self.arrowStart = arrowStart
        self.arrowEnd = arrowEnd
        self.thick = thick
        self.dotted = dotted
        self.directions = directions
        self.elementId = elementId
        self.range = range
    }

    public var description: String { "BlockEdge(\(id), \(start ?? "nil") -> \(end ?? "nil"), \"\(label)\")" }
}

/// A `classDef id styles`: its `styles` and the `textStyles` Mermaid derives from those that name a colour.
@_spi(Preview)
public struct BlockClassDef: Hashable, Sendable, CustomStringConvertible {
    public let id: String
    public let styles: [String]
    public let textStyles: [String]

    package init(_ id: String, _ styles: [String], _ textStyles: [String]) {
        self.id = id
        self.styles = styles
        self.textStyles = textStyles
    }

    public var description: String { "BlockClassDef(\(id), \(styles))" }
}

/// A block diagram (`block-beta` or `block`). `nodes` holds every block object: the root first, then
/// the database's blocks in its order (`database` lists their indices, the root's 0 first, as
/// getBlocksFlat returns them), then any block the hierarchy holds that the database no longer does (a
/// `class a, b` statement replaces `b` in the database with a new block of its own). Each block's
/// `BlockNode.children` index `nodes`; the root's are the diagram's top row. Also the `edges`, the
/// style classes (`classDefs`), the `block.padding` setting (`padding`, nil for Mermaid's 8), the
/// frontmatter `title` (Mermaid does not draw it) and the source's `themeVariables`.
@_spi(Preview)
public struct BlockModel: Hashable, Sendable, CustomStringConvertible {
    public let nodes: [BlockNode]
    public let database: [Int]
    public let edges: [BlockEdge]
    public let classDefs: [BlockClassDef]
    public let padding: Double?
    public let frontmatterTitle: String?
    public let themeVariables: [ThemeVariable]

    package init(
        _ nodes: [BlockNode], _ database: [Int], _ edges: [BlockEdge], _ classDefs: [BlockClassDef], padding: Double? = nil,
        frontmatterTitle: String? = nil, themeVariables: [ThemeVariable] = []
    ) {
        self.nodes = nodes
        self.database = database
        self.edges = edges
        self.classDefs = classDefs
        self.padding = padding
        self.frontmatterTitle = frontmatterTitle
        self.themeVariables = themeVariables
    }

    public var direction: FlowDirection? { nil }

    public var isEmpty: Bool { root.children.isEmpty }

    /// The root composite.
    public var root: BlockNode { nodes.first ?? BlockModel.noRoot }

    /// A root for a model with no blocks, which the parser never makes.
    private static let noRoot = BlockNode(
        "root", .composite, nil, nil, -1.0, nil, nil, nil, nil, nil, [], false, "block:root", SourceRange(start: 0, end: 0, startLine: 1, startColumn: 1, endLine: 1, endColumn: 1)
    )

    /// The index in `nodes` of the block the database holds for `id` (Mermaid's getBlock), or -1.
    public func indexOf(_ id: String?) -> Int {
        for i in database where i >= 0 && i < nodes.count && nodes[i].id == id { return i }
        return -1
    }

    /// The class named `id`, or nil.
    public func classDef(_ id: String) -> BlockClassDef? {
        for c in classDefs where c.id == id { return c }
        return nil
    }

    public var description: String { "BlockModel(\(nodes.count) blocks, \(edges.count) edges)" }
}
