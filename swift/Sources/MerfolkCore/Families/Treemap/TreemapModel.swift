// The treemap model: preview tier. Port changes line by line to TreemapModel.kt.
//
// The nodes are what Mermaid 12.2.0's TreeMapDB holds after its parser's populate (diagrams/treemap/
// parser.ts and utils.ts' buildHierarchy): every item in source order, each a section (a name, which
// may hold items) or a leaf (a name and a value), placed under the last section before it that is
// indented less; the `classDef`s, the common title and accessibility texts, and the `treemap:`
// settings the renderer reads.

/// One item of a treemap, a section or a leaf: its `name` (the text between the quotes), `isLeaf`,
/// `value` (a leaf's number as Mermaid's value converter reads it, `parseFloat` without the commas:
/// NaN for `.`; nil for a section), `classSelector` (`:::name`, or nil), `styles` (the declarations
/// of that `classDef`, Mermaid's `cssCompiledStyles`; empty for none), its `parent` (an index into
/// `TreemapModel.nodes`, -1 at the top), `children` (indices, in source order; a section with none is
/// drawn as a leaf, as d3 counts it), `depth` (0 at the top), `indent` (the indentation as Mermaid reads
/// it, in characters), `elementId` (`section:` or `leaf:` and its index) and the `range` of its row.
@_spi(Preview)
public struct TreemapNode: Hashable, Sendable, CustomStringConvertible {
    public let name: String
    public let isLeaf: Bool
    public let value: Double?
    public let classSelector: String?
    public let styles: [String]
    public let parent: Int
    public let children: [Int]
    public let depth: Int
    public let indent: Int
    public let elementId: String
    public let range: SourceRange

    package init(
        _ name: String, _ isLeaf: Bool, _ value: Double?, _ classSelector: String?, _ styles: [String], _ parent: Int, _ children: [Int],
        _ depth: Int, _ indent: Int, _ elementId: String, _ range: SourceRange
    ) {
        self.name = name
        self.isLeaf = isLeaf
        self.value = value
        self.classSelector = classSelector
        self.styles = styles
        self.parent = parent
        self.children = children
        self.depth = depth
        self.indent = indent
        self.elementId = elementId
        self.range = range
    }

    public static func == (a: TreemapNode, b: TreemapNode) -> Bool {
        a.name.utf16.elementsEqual(b.name.utf16) && a.isLeaf == b.isLeaf && a.value?.bitPattern == b.value?.bitPattern
            && same(a.classSelector, b.classSelector) && a.styles.count == b.styles.count
            && zip(a.styles, b.styles).allSatisfy { $0.utf16.elementsEqual($1.utf16) } && a.parent == b.parent && a.children == b.children
            && a.depth == b.depth && a.indent == b.indent && a.elementId.utf16.elementsEqual(b.elementId.utf16) && a.range == b.range
    }

    private static func same(_ a: String?, _ b: String?) -> Bool {
        guard let a, let b else { return a == nil && b == nil }
        return a.utf16.elementsEqual(b.utf16)
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(Array(name.utf16))
        hasher.combine(isLeaf)
        hasher.combine(value?.bitPattern)
        hasher.combine(parent)
        hasher.combine(children)
        hasher.combine(range)
    }

    public var description: String { "TreemapNode(\(elementId), \"\(name)\"" + (value.map { ", " + JsNumber.string($0) } ?? "") + ")" }
}

/// A `classDef`: its `id` and its `styles`, the declarations as Mermaid's addClass splits them (at `;` and at `,` not after `\`).
@_spi(Preview)
public struct TreemapClassDef: Hashable, Sendable, CustomStringConvertible {
    public let id: String
    public let styles: [String]

    package init(_ id: String, _ styles: [String]) {
        self.id = id
        self.styles = styles
    }

    public static func == (a: TreemapClassDef, b: TreemapClassDef) -> Bool {
        a.id.utf16.elementsEqual(b.id.utf16) && a.styles.count == b.styles.count
            && zip(a.styles, b.styles).allSatisfy { $0.utf16.elementsEqual($1.utf16) }
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(Array(id.utf16))
        hasher.combine(styles.count)
    }

    public var description: String { "TreemapClassDef(\(id), \(styles))" }
}

/// A treemap (`treemap`, `treemap-beta`): its `nodes` in source order (each section before the items
/// under it), the `roots` (the top-level nodes, Mermaid's outer nodes), the `classDefs` in the order
/// first defined, the `title` of a `title` statement (the last one; nil for none or an empty one),
/// `accTitle`, `accDescr`, the frontmatter title (`frontmatterTitle`, which Mermaid's render draws when no
/// `title` statement gives one), the `treemap:` settings and the source's `themeVariables`.
@_spi(Preview)
public struct TreemapModel: Hashable, Sendable, CustomStringConvertible {
    public let nodes: [TreemapNode]
    public let roots: [Int]
    public let classDefs: [TreemapClassDef]
    public let title: String?
    public let accTitle: String?
    public let accDescr: String?
    public let frontmatterTitle: String?
    public let settings: TreemapSettings
    public let themeVariables: [ThemeVariable]

    package init(
        _ nodes: [TreemapNode], _ roots: [Int], classDefs: [TreemapClassDef] = [], title: String? = nil, accTitle: String? = nil,
        accDescr: String? = nil, frontmatterTitle: String? = nil, settings: TreemapSettings = TreemapSettings.defaults,
        themeVariables: [ThemeVariable] = []
    ) {
        self.nodes = nodes
        self.roots = roots
        self.classDefs = classDefs
        self.title = title
        self.accTitle = accTitle
        self.accDescr = accDescr
        self.frontmatterTitle = frontmatterTitle
        self.settings = settings
        self.themeVariables = themeVariables
    }

    /// Treemaps have no direction.
    public var direction: FlowDirection? { nil }

    /// True with no node and no title: nothing to draw.
    public var isEmpty: Bool { nodes.isEmpty && title == nil && frontmatterTitle == nil }

    /// The title the diagram draws (above the tiles, as Mermaid's renderer puts it): the `title` statement's, else the frontmatter's.
    public var drawnTitle: String? { title ?? frontmatterTitle }

    public static func == (a: TreemapModel, b: TreemapModel) -> Bool {
        a.nodes == b.nodes && a.roots == b.roots && a.classDefs == b.classDefs && same(a.title, b.title) && same(a.accTitle, b.accTitle)
            && same(a.accDescr, b.accDescr) && same(a.frontmatterTitle, b.frontmatterTitle) && a.settings == b.settings
            && a.themeVariables == b.themeVariables
    }

    private static func same(_ a: String?, _ b: String?) -> Bool {
        guard let a, let b else { return a == nil && b == nil }
        return a.utf16.elementsEqual(b.utf16)
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(nodes)
        hasher.combine(roots)
        hasher.combine(title.map { Array($0.utf16) })
        hasher.combine(settings)
    }

    public var description: String { "TreemapModel(nodes=\(nodes)" + (title.map { ", title=\($0)" } ?? "") + ")" }
}

/// The `treemap:` settings Mermaid's renderer reads, as set (Mermaid's defaults otherwise): `padding`
/// between tiles (10), `diagramPadding` around the drawing (8), `showValues` (true), `nodeWidth` and
/// `nodeHeight` (100 and 40; the drawing is ten times each wide and tall, or 960 and 500 for 0) and
/// `valueFormat` (d3-format's specifier for the values, `,`).
@_spi(Preview)
public struct TreemapSettings: Hashable, Sendable {
    public let padding: Double
    public let diagramPadding: Double
    public let showValues: Bool
    public let nodeWidth: Double
    public let nodeHeight: Double
    public let valueFormat: String

    package init(
        padding: Double = 10.0, diagramPadding: Double = 8.0, showValues: Bool = true, nodeWidth: Double = 100.0, nodeHeight: Double = 40.0,
        valueFormat: String = ","
    ) {
        self.padding = padding
        self.diagramPadding = diagramPadding
        self.showValues = showValues
        self.nodeWidth = nodeWidth
        self.nodeHeight = nodeHeight
        self.valueFormat = valueFormat
    }

    /// The drawing's width before Mermaid's view box trims it: `nodeWidth × 10`, or 960 for 0.
    public var width: Double { nodeWidth != 0.0 ? nodeWidth * 10.0 : 960.0 }

    /// The drawing's height below the title: `nodeHeight × 10`, or 500 for 0.
    public var height: Double { nodeHeight != 0.0 ? nodeHeight * 10.0 : 500.0 }

    public static func == (a: TreemapSettings, b: TreemapSettings) -> Bool {
        a.padding.bitPattern == b.padding.bitPattern && a.diagramPadding.bitPattern == b.diagramPadding.bitPattern
            && a.showValues == b.showValues && a.nodeWidth.bitPattern == b.nodeWidth.bitPattern
            && a.nodeHeight.bitPattern == b.nodeHeight.bitPattern && a.valueFormat.utf16.elementsEqual(b.valueFormat.utf16)
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(padding.bitPattern)
        hasher.combine(showValues)
        hasher.combine(Array(valueFormat.utf16))
    }

    package static let defaults = TreemapSettings()
}
