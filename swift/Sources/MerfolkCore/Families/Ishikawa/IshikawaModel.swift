// The Ishikawa (fishbone) diagram model: preview tier. Port changes line by line to IshikawaModel.kt.
//
// The model keeps what Mermaid 12.2.0's IshikawaDB holds after a parse (diagrams/ishikawa/ishikawaDb.ts):
// the tree from the effect (its root) down, node by node in source order, which is the tree's preorder,
// each with its parent and the level the database gave it. Element ids come from the source order
// (`effect`, then `cause:1`, `cause:2`, …), which a line appended later never changes.

/// One node of an Ishikawa diagram: the effect (the problem, `index` 0) or a cause.
@_spi(Preview)
public struct IshikawaNode: Hashable, Sendable, CustomStringConvertible {
    /// The node's place in source order: 0 for the effect.
    public let index: Int
    /// The scene element's id: `effect` for the effect, `cause:` + `index` for a cause.
    public let elementId: String
    /// The line's text, trimmed, as written (Mermaid's `text` before its sanitizeText).
    public let label: String
    /// 0 for the effect; for a cause, IshikawaDB's level: its indentation less the first cause's, plus 1,
    /// and at least 1.
    public let level: Int
    /// The `index` of the node it hangs from, or nil for the effect.
    public let parent: Int?
    public let range: SourceRange

    package init(_ index: Int, _ elementId: String, _ label: String, _ level: Int, _ parent: Int?, _ range: SourceRange) {
        self.index = index
        self.elementId = elementId
        self.label = label
        self.level = level
        self.parent = parent
        self.range = range
    }

    public var description: String {
        "IshikawaNode(\(elementId), \"\(label)\", level=\(level), parent=\(parent.map { String($0) } ?? "nil"))"
    }
}

/// An Ishikawa diagram (`ishikawa`, `ishikawa-beta`): `nodes` in source order (the effect first, then
/// its causes in preorder), the frontmatter `title`, the source's `themeVariables`, and the
/// `ishikawa:` setting merfolk draws with, `diagramPadding` (the margin round the diagram, Mermaid's
/// `ishikawa.diagramPadding`, 20 by default). Mermaid's grammar has no `accTitle` or `accDescr`; an
/// Ishikawa diagram has no direction.
@_spi(Preview)
public struct IshikawaModel: Hashable, Sendable, CustomStringConvertible {
    public let nodes: [IshikawaNode]
    public let title: String?
    public let themeVariables: [ThemeVariable]
    public let diagramPadding: Double

    static let defaultPadding = 20.0

    package init(_ nodes: [IshikawaNode], title: String? = nil, themeVariables: [ThemeVariable] = [], diagramPadding: Double = 20.0) {
        self.nodes = nodes
        self.title = title
        self.themeVariables = themeVariables
        self.diagramPadding = diagramPadding
    }

    /// An Ishikawa diagram has no direction.
    public var direction: FlowDirection? { nil }

    /// True when there is nothing to draw yet.
    public var isEmpty: Bool { nodes.isEmpty }

    /// The effect: the first node, or nil for a diagram with none yet.
    public var effect: IshikawaNode? { nodes.first }

    public var description: String { "IshikawaModel(nodes=\(nodes))" }
}
