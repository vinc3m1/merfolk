// The Sankey diagram model: preview tier. Port changes line by line to SankeyModel.kt.
//
// The fields are what Mermaid 12.2.0's sankey database (diagrams/sankey/sankeyDB.ts) holds after a
// parse: the nodes in the order a record first names them, the links in record order with
// `parseFloat` of their value, and the `sankey:` settings its renderer reads (sankeyRenderer.ts).

/// How the layout puts a node in a column: d3-sankey's `sankeyJustify`, `sankeyLeft`, `sankeyRight`, `sankeyCenter`.
@_spi(Preview)
public enum SankeyAlignment: String, Hashable, Sendable {
    /// Mermaid's default: as left, but a node with no outgoing link goes to the last column.
    case justify
    /// Each node at its depth: the longest run of links from a node with none coming in.
    case left
    /// Each node as far right as the longest run of links after it allows.
    case right
    /// As left, but a node with no incoming link moves next to the nearest node it links to.
    case center
}

/// How node labels are drawn: Mermaid's `labelStyle`.
@_spi(Preview)
public enum SankeyLabelStyle: String, Hashable, Sendable {
    /// Plain text beside the node, on the side towards the middle of the chart.
    case legacy
    /// Text with an outline of the background colour, on the side away from the node with the most flow.
    case outlined
}

/// One `sankey.nodeColors` entry: the node `id` and the `color` written for it.
@_spi(Preview)
public struct SankeyNodeColor: Hashable, Sendable, CustomStringConvertible {
    public let id: String
    public let color: String

    package init(_ id: String, _ color: String) {
        self.id = id
        self.color = color
    }

    public var description: String { "SankeyNodeColor(\(id), \(color))" }
}

/// The `sankey:` settings Mermaid's renderer reads, with its defaults: the chart's `width` and
/// `height` (the extent d3-sankey lays the nodes out in; labels may reach past it), `nodeWidth`,
/// `nodePadding` (the gap between the nodes of a column, 15 more with `showValues`), `alignment`,
/// `showValues` (a node's label adds its value, rounded to two decimals, between `prefix` and
/// `suffix`), `labelStyle`, `linkColor` as written (`gradient`, `source`, `target`, a colour, or other
/// text, which leaves the links unstroked as SVG does), and `nodeColors` (each id once, the last text
/// given for it; a node whose text is not a colour is drawn in the text colour, as SVG falls back).
@_spi(Preview)
public struct SankeySettings: Hashable, Sendable, CustomStringConvertible {
    public let width: Double
    public let height: Double
    public let nodeWidth: Double
    public let nodePadding: Double
    public let alignment: SankeyAlignment
    public let showValues: Bool
    public let prefix: String
    public let suffix: String
    public let labelStyle: SankeyLabelStyle
    public let linkColor: String
    public let nodeColors: [SankeyNodeColor]

    package init(
        width: Double = 600.0, height: Double = 400.0, nodeWidth: Double = 10.0, nodePadding: Double = 12.0,
        alignment: SankeyAlignment = .justify, showValues: Bool = true, prefix: String = "", suffix: String = "",
        labelStyle: SankeyLabelStyle = .legacy, linkColor: String = "gradient", nodeColors: [SankeyNodeColor] = []
    ) {
        self.width = width
        self.height = height
        self.nodeWidth = nodeWidth
        self.nodePadding = nodePadding
        self.alignment = alignment
        self.showValues = showValues
        self.prefix = prefix
        self.suffix = suffix
        self.labelStyle = labelStyle
        self.linkColor = linkColor
        self.nodeColors = nodeColors
    }

    /// The colour written for node `id` in `nodeColors`, or nil.
    public func colorOf(_ id: String) -> String? {
        let u = Array(id.utf16)
        for c in nodeColors where Array(c.id.utf16) == u { return c.color }
        return nil
    }

    public var description: String {
        "SankeySettings(width=\(width), height=\(height), nodeWidth=\(nodeWidth), nodePadding=\(nodePadding), alignment=\(alignment), "
            + "showValues=\(showValues), prefix=\(prefix), suffix=\(suffix), labelStyle=\(labelStyle), linkColor=\(linkColor), "
            + "nodeColors=\(nodeColors))"
    }

    package static let standard = SankeySettings()
}

/// A node: its `id` (the field as Mermaid keeps it: trimmed, `""` read as `"`), its `elementId`
/// (`node:` + id) and the `range` of the field that first names it.
@_spi(Preview)
public struct SankeyNode: Hashable, Sendable, CustomStringConvertible {
    public let id: String
    public let elementId: String
    public let range: SourceRange

    package init(_ id: String, _ elementId: String, _ range: SourceRange) {
        self.id = id
        self.elementId = elementId
        self.range = range
    }

    public var description: String { "SankeyNode(\(id))" }
}

/// A link, one record `source,target,value`: its `elementId` (`link:` + its index), the indices of its
/// `source` and `target` in `SankeyModel.nodes`, its `value` (JavaScript's `parseFloat` of the third
/// field: `12abc` is 12, `abc` is NaN) and the `range` of the record.
@_spi(Preview)
public struct SankeyLink: Hashable, Sendable, CustomStringConvertible {
    public let elementId: String
    public let source: Int
    public let target: Int
    public let value: Double
    public let range: SourceRange

    package init(_ elementId: String, _ source: Int, _ target: Int, _ value: Double, _ range: SourceRange) {
        self.elementId = elementId
        self.source = source
        self.target = target
        self.value = value
        self.range = range
    }

    // The value by its bits, so a NaN value equals itself, as in Kotlin.
    public static func == (a: SankeyLink, b: SankeyLink) -> Bool {
        a.elementId == b.elementId && a.source == b.source && a.target == b.target && a.value.bitPattern == b.value.bitPattern
            && a.range == b.range
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(elementId)
        hasher.combine(source)
        hasher.combine(target)
        hasher.combine(value.bitPattern)
        hasher.combine(range)
    }

    public var description: String { "SankeyLink(\(elementId), \(source) -> \(target), \(value))" }
}

/// A Sankey diagram (`sankey` or `sankey-beta`): its `nodes` in first-mention order, its `links` in
/// record order, the `settings`, the frontmatter `title` (Mermaid's renderer does not draw it; merfolk
/// reads it out as the diagram's accessibility title) and the source's `themeVariables`.
@_spi(Preview)
public struct SankeyModel: Hashable, Sendable, CustomStringConvertible {
    public let nodes: [SankeyNode]
    public let links: [SankeyLink]
    public let settings: SankeySettings
    public let frontmatterTitle: String?
    public let themeVariables: [ThemeVariable]

    package init(
        _ nodes: [SankeyNode], _ links: [SankeyLink], settings: SankeySettings = .standard, frontmatterTitle: String? = nil,
        themeVariables: [ThemeVariable] = []
    ) {
        self.nodes = nodes
        self.links = links
        self.settings = settings
        self.frontmatterTitle = frontmatterTitle
        self.themeVariables = themeVariables
    }

    /// Sankey diagrams have no direction: they always flow left to right.
    public var direction: FlowDirection? { nil }

    /// True when there is nothing to draw yet.
    public var isEmpty: Bool { nodes.isEmpty }

    public var description: String { "SankeyModel(nodes=\(nodes), links=\(links))" }
}
