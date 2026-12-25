// The mindmap model: preview tier. Port changes line by line to MindmapModel.kt.
//
// The model keeps what Mermaid 12.2.0's MindmapDB holds after a parse (diagrams/mindmap/mindmapDb.ts):
// the nodes in source order, which is the tree's preorder, each with its parent, its shape (Mermaid's
// node type), its level (its indentation less the root's) and its decorations, and the colour section
// MindmapDB's getData() assigns. Element ids come from the source (node ids), which a line appended
// later never changes.

/// A node's shape: Mermaid's node type, by the brackets around its text. `defaultShape` is a node
/// written without brackets, which Mermaid's redux themes draw as a rounded box. The raw value is
/// Mermaid's name.
@_spi(Preview)
public enum MindmapShape: String, Hashable, Sendable {
    /// `id` alone (Mermaid's `DEFAULT`, `NO_BORDER`).
    case defaultShape = "DEFAULT"
    /// `id(text)`.
    case roundedRect = "ROUNDED_RECT"
    /// `id[text]`.
    case rect = "RECT"
    /// `id((text))`.
    case circle = "CIRCLE"
    /// `id)text(`, and `(` opened with a closer other than `)`.
    case cloud = "CLOUD"
    /// `id))text((`.
    case bang = "BANG"
    /// `id{{text}}`.
    case hexagon = "HEXAGON"
}

/// One mindmap node.
///
/// `index` is Mermaid's id for the node (its place in source order, 0 for the root); `id` the id as
/// written (the text itself for a node without one); `elementId` the scene element's id, `node:` +
/// `id`, with `#2`, `#3`, … for a later node of the same id; `label` the text as written (Mermaid's
/// `descr`, read as Markdown); `text` and `spans` what is drawn; `level` the indentation less the
/// root's, in UTF-16 units; `parent` the `index` of the node it hangs from (nil for the root);
/// `section` the colour section (nil for the root); `icon` and `cssClass` the decorations as written.
@_spi(Preview)
public struct MindmapNode: Hashable, Sendable, CustomStringConvertible {
    public let index: Int
    public let id: String
    public let elementId: String
    public let label: String
    public let text: String
    public let spans: [TextSpan]
    public let shape: MindmapShape
    public let level: Int
    public let parent: Int?
    public let section: Int?
    public let icon: String?
    public let cssClass: String?
    public let range: SourceRange

    package init(
        _ index: Int, _ id: String, _ elementId: String, _ label: String, _ text: String, _ spans: [TextSpan], _ shape: MindmapShape,
        _ level: Int, _ parent: Int?, _ section: Int?, _ icon: String?, _ cssClass: String?, _ range: SourceRange
    ) {
        self.index = index
        self.id = id
        self.elementId = elementId
        self.label = label
        self.text = text
        self.spans = spans
        self.shape = shape
        self.level = level
        self.parent = parent
        self.section = section
        self.icon = icon
        self.cssClass = cssClass
        self.range = range
    }

    public var description: String {
        "MindmapNode(\(elementId), \"\(label)\", \(shape), level=\(level), parent=\(parent.map { String($0) } ?? "nil"))"
    }

    /// This node with `section` for its colour section.
    func withSection(_ section: Int?) -> MindmapNode {
        MindmapNode(index, id, elementId, label, text, spans, shape, level, parent, section, icon, cssClass, range)
    }

    /// This node with its decorations set.
    func decorated(_ icon: String?, _ cssClass: String?) -> MindmapNode {
        MindmapNode(index, id, elementId, label, text, spans, shape, level, parent, section, icon, cssClass, range)
    }
}

/// The line from `from` (the parent) to `to` (the child): Mermaid's `edge_<parent>_<child>`.
/// `elementId` is `edge:` + the child's element id without `node:`: each node but the root has one
/// link, to its parent, and node element ids are unique, so link ids are too (two ids joined by `->`
/// were not, since an id may hold `->`).
@_spi(Preview)
public struct MindmapEdge: Hashable, Sendable {
    public let from: MindmapNode
    public let to: MindmapNode

    package init(_ from: MindmapNode, _ to: MindmapNode) {
        self.from = from
        self.to = to
    }

    public var elementId: String {
        // `node:` is five code units; dropping five Characters would also take a combining mark or
        // variation selector that starts the id, as Kotlin's substring(5) does not.
        // parity: drops the five ASCII scalars of node:, five UTF-16 units.
        "edge:" + String(to.elementId.unicodeScalars.dropFirst(5))
    }
}

/// A mindmap (`mindmap`): `nodes` in source order (the root first, then the tree in preorder), the
/// frontmatter `title`, the source's `themeVariables`, and the `mindmap:` settings merfolk draws with:
/// `maxNodeWidth` (where labels wrap, 200 by default) and `colorByDepth` (`mindmap.colorBy: depth`),
/// and `markdownAutoWrap` (`markdownAutoWrap`: false keeps labels on the lines they are written on).
/// Mermaid's mindmap grammar has no `accTitle` or `accDescr`; a mindmap has no direction.
@_spi(Preview)
public struct MindmapModel: Hashable, Sendable, CustomStringConvertible {
    public let nodes: [MindmapNode]
    public let title: String?
    public let themeVariables: [ThemeVariable]
    public let maxNodeWidth: Double
    public let colorByDepth: Bool
    public let markdownAutoWrap: Bool

    static let defaultMaxNodeWidth = 200.0

    package init(
        _ nodes: [MindmapNode], title: String? = nil, themeVariables: [ThemeVariable] = [], maxNodeWidth: Double = 200.0,
        colorByDepth: Bool = false, markdownAutoWrap: Bool = true
    ) {
        self.nodes = nodes
        self.title = title
        self.themeVariables = themeVariables
        self.maxNodeWidth = maxNodeWidth
        self.colorByDepth = colorByDepth
        self.markdownAutoWrap = markdownAutoWrap
    }

    /// A mindmap has no direction.
    public var direction: FlowDirection? { nil }

    /// True when there is nothing to draw yet.
    public var isEmpty: Bool { nodes.isEmpty }

    /// The edges: one from each node but the root to its parent, as Mermaid's generateEdges makes them, in preorder.
    public var edges: [MindmapEdge] {
        var out: [MindmapEdge] = []
        for n in nodes {
            guard let p = n.parent, p >= 0, p < nodes.count else { continue }
            out.append(MindmapEdge(nodes[p], n))
        }
        return out
    }

    public var description: String { "MindmapModel(nodes=\(nodes))" }
}
