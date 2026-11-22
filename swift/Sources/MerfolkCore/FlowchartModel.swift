// The semantic model: preview tier. Port changes line by line to FlowchartModel.kt.

/// A parsed diagram of any family. Only flowcharts exist so far.
@_spi(Preview)
public enum DiagramModel: Hashable, Sendable {
    case flowchart(FlowchartModel)
}

/// Layout direction from the header. `TD` is stored as `tb`, as Mermaid does.
@_spi(Preview)
public enum FlowDirection: String, Hashable, Sendable {
    case tb = "TB"
    case bt = "BT"
    case lr = "LR"
    case rl = "RL"
}

@_spi(Preview)
public enum NodeShape: Hashable, Sendable {
    /// `A[text]`, and a node that never got a shape.
    case rectangle

    /// `A(text)`: rounded corners.
    case round

    /// `A([text])`: pill.
    case stadium

    /// `A{text}`.
    case diamond

    /// `A((text))`.
    case circle
}

@_spi(Preview)
public enum EdgeStroke: Hashable, Sendable {
    /// `--`.
    case solid

    /// `-.-`.
    case dotted

    /// `==`.
    case thick
}

@_spi(Preview)
public enum EdgeHead: Hashable, Sendable {
    /// `---`, `-.-`, `===`.
    case none

    /// `-->`, `-.->`, `==>`.
    case arrow
}

/// A `click` on a node: where it links to, or the callback it names. merfolk never follows a link or
/// calls a callback; views hand them to the host with the tap.
@_spi(Preview)
public struct FlowClick: Hashable, Sendable, CustomStringConvertible {
    /// The `href` (or bare string) after Mermaid's URL sanitising (`javascript:` and the like become
    /// `about:blank`); nil for a callback.
    public let link: String?
    /// The link target as written (`_self`, `_blank`, `_parent`, `_top`), or nil.
    public let target: String?
    /// The callback's name (`click A callback` or `click A call callback(…)`), or nil for a link.
    public let callback: String?
    /// The callback's arguments as Mermaid passes them: split at commas outside double quotes, trimmed,
    /// outer quotes removed; the node id when there are none.
    public let callbackArgs: [String]

    public init(link: String?, target: String?, callback: String?, callbackArgs: [String]) {
        self.link = link
        self.target = target
        self.callback = callback
        self.callbackArgs = callbackArgs
    }

    public var description: String {
        if let callback {
            return "FlowClick(callback=\(callback)\(callbackArgs))"
        }
        return "FlowClick(link=\(link ?? "nil"), target=\(target ?? "nil"))"
    }
}

/// A node.
@_spi(Preview)
public struct FlowNode: Hashable, Sendable, CustomStringConvertible {
    /// The id as written in the source, such as `A`.
    public let id: String
    /// The stable element id, `node:` + `id`.
    public let elementId: String
    /// The last label given in the source, trimmed, with `<br>` turned into `\n`; the id if none. A
    /// Markdown label is the text as drawn: its `**` and `_` are gone, and `labelSpans` style it.
    public let label: String
    /// The last shape given; `.rectangle` if none.
    public let shape: NodeShape
    /// The occurrence that last gave the node a label and shape, or its first mention if none did.
    public let range: SourceRange
    /// The id of the innermost cluster the node is in, or nil when it is in none.
    public let parent: String?
    /// The classes given to the node (`class`, `:::`, and `clickable` from `click`), in order, as
    /// Mermaid's `FlowDB` holds them; the `classDef`s they name are in `FlowchartModel.classDefs`.
    public let classes: [String]
    /// The declarations of the `style` statements that name the node, in order, as written (such as
    /// `fill:#f9f` or ` stroke:#333`).
    public let styles: [String]
    /// The label's Markdown source (trimmed) when it is a Markdown string, else nil.
    public let labelMarkdown: String?
    /// Bold and italic runs of a Markdown label, offsets into `label`; empty for plain text.
    public let labelSpans: [TextSpan]
    /// The node's `click` link or callback, or nil.
    public let click: FlowClick?
    /// The tooltip of a `click` statement, or nil.
    public let tooltip: String?

    public init(
        id: String, elementId: String, label: String, shape: NodeShape, range: SourceRange, parent: String? = nil,
        classes: [String] = [], styles: [String] = [], labelMarkdown: String? = nil, labelSpans: [TextSpan] = [],
        click: FlowClick? = nil, tooltip: String? = nil
    ) {
        self.id = id
        self.elementId = elementId
        self.label = label
        self.shape = shape
        self.range = range
        self.parent = parent
        self.classes = classes
        self.styles = styles
        self.labelMarkdown = labelMarkdown
        self.labelSpans = labelSpans
        self.click = click
        self.tooltip = tooltip
    }

    public var description: String {
        "FlowNode(\(elementId), \"\(label)\", \(shape), \(range)" + (parent.map { ", parent=\($0)" } ?? "")
            + (classes.isEmpty ? "" : ", classes=\(classes)") + (styles.isEmpty ? "" : ", styles=\(styles)")
            + (labelMarkdown == nil ? "" : ", markdown") + (click.map { ", \($0)" } ?? "") + ")"
    }
}

/// An edge.
@_spi(Preview)
public struct FlowEdge: Hashable, Sendable, CustomStringConvertible {
    /// `edge:` + from + `->` + to + `#n`, where n counts earlier edges from the same node to the same
    /// node, in source order. `B --> A` does not count towards `A --> B`.
    public let elementId: String
    /// The id of the node the edge starts at, or of a cluster: an id that names a cluster always means
    /// the cluster (Mermaid draws a cluster in place of a node with the same id).
    public let from: String
    /// The id of the node or cluster the edge ends at, as `from`.
    public let to: String
    public let stroke: EdgeStroke
    public let head: EdgeHead
    /// Mermaid's link length: 1 for `-->`, 2 for `--->` or `-..->`, at most 10.
    public let length: Int
    /// The trimmed label, `<br>` turned into `\n`; nil when there is none or it is empty. A Markdown
    /// label is the text as drawn, styled by `labelSpans`.
    public let label: String?
    /// From the start of the source node to the end of the target node.
    public let range: SourceRange
    /// The classes given to the edge by `class` (by Mermaid's edge id, `L_A_B_0`), in order.
    public let classes: [String]
    /// The declarations of the last `linkStyle` that names the edge's index, as written, with Mermaid's
    /// `fill:none` added when they set no fill; the `linkStyle default` ones are
    /// `FlowchartModel.defaultEdgeStyles`.
    public let styles: [String]
    /// The curve from `linkStyle … interpolate`, or the default one when the edge came after
    /// `linkStyle default interpolate`, as Mermaid holds it; nil for none.
    public let interpolate: String?
    /// The label's Markdown source when it is a Markdown string, else nil.
    public let labelMarkdown: String?
    /// Bold and italic runs of a Markdown label, offsets into `label`.
    public let labelSpans: [TextSpan]

    public init(
        elementId: String, from: String, to: String, stroke: EdgeStroke, head: EdgeHead, length: Int,
        label: String?, range: SourceRange, classes: [String] = [], styles: [String] = [], interpolate: String? = nil,
        labelMarkdown: String? = nil, labelSpans: [TextSpan] = []
    ) {
        self.elementId = elementId
        self.from = from
        self.to = to
        self.stroke = stroke
        self.head = head
        self.length = length
        self.label = label
        self.range = range
        self.classes = classes
        self.styles = styles
        self.interpolate = interpolate
        self.labelMarkdown = labelMarkdown
        self.labelSpans = labelSpans
    }

    public var description: String {
        "FlowEdge(\(elementId), \(stroke), \(head), length=\(length), label=\(label ?? "nil"), \(range)"
            + (styles.isEmpty ? "" : ", styles=\(styles)") + (interpolate.map { ", interpolate=\($0)" } ?? "") + ")"
    }
}

/// A cluster: Mermaid's `subgraph`. A cluster and a node never share an id; when the source has both,
/// the cluster wins and the node is not in the model (Mermaid draws only the cluster).
@_spi(Preview)
public struct FlowCluster: Hashable, Sendable, CustomStringConvertible {
    /// The id as written (`subgraph id`), or `subGraph` + n, Mermaid's id for a subgraph with only a
    /// title: n counts the subgraphs closed before this one, so inner ones count first.
    public let id: String
    /// The stable element id, `cluster:` + `id`.
    public let elementId: String
    /// The title, trimmed, with `<br>` turned into `\n`: the text in brackets, or the id as written. A
    /// Markdown title is the text as drawn, styled by `titleSpans`.
    public let title: String
    /// The id of the cluster this one is in, or nil at the top level.
    public let parent: String?
    /// The last `direction` statement directly inside the subgraph, or nil if none (the layout then
    /// uses the diagram's). `TD` is stored as `.tb`. With `flowchart.inheritDir`, a subgraph without
    /// one has the diagram's, as in Mermaid.
    public let direction: FlowDirection?
    /// The element ids (`node:` or `cluster:`) of the nodes and clusters directly inside, in order of
    /// first mention there; a nested subgraph counts as a mention at its `subgraph` line.
    public let children: [String]
    /// From `subgraph` to the end of `end`, of the first block with this id.
    public let range: SourceRange
    /// The classes Mermaid draws the subgraph with: those given to its id while it was also a node's id
    /// (`style`, an edge or `:::` named it), else those given to the subgraph.
    public let classes: [String]
    /// The declarations of the `style` statements that name the subgraph's id, as written.
    public let styles: [String]
    /// The title's Markdown source when it is a Markdown string, else nil.
    public let titleMarkdown: String?
    /// Bold and italic runs of a Markdown title, offsets into `title`.
    public let titleSpans: [TextSpan]

    public init(
        id: String, elementId: String, title: String, parent: String?, direction: FlowDirection?, children: [String],
        range: SourceRange, classes: [String] = [], styles: [String] = [], titleMarkdown: String? = nil,
        titleSpans: [TextSpan] = []
    ) {
        self.id = id
        self.elementId = elementId
        self.title = title
        self.parent = parent
        self.direction = direction
        self.children = children
        self.range = range
        self.classes = classes
        self.styles = styles
        self.titleMarkdown = titleMarkdown
        self.titleSpans = titleSpans
    }

    public var description: String {
        "FlowCluster(\(elementId), \"\(title)\", parent=\(parent ?? "nil"), direction=\(direction.map { "\($0)" } ?? "nil"), "
            + "children=\(children), \(range)" + (styles.isEmpty ? "" : ", styles=\(styles)") + ")"
    }
}

/// A `classDef`: a class's style declarations, as Mermaid's `FlowDB.addClass` holds them.
@_spi(Preview)
public struct FlowClassDef: Hashable, Sendable, CustomStringConvertible {
    /// The class name; `default` styles every node.
    public let id: String
    /// The declarations as written, split at commas (`\,` keeps a comma).
    public let styles: [String]
    /// The declarations that mention `color`, with `fill` turned into `bgFill`.
    public let textStyles: [String]

    public init(id: String, styles: [String], textStyles: [String]) {
        self.id = id
        self.styles = styles
        self.textStyles = textStyles
    }

    public var description: String { "FlowClassDef(\(id), \(styles))" }
}

/// A flowchart: nodes in order of first mention, edges in source order, clusters in the order their
/// `end` closes them (Mermaid's `getSubGraphs` order: inner before outer).
@_spi(Preview)
public struct FlowchartModel: Hashable, Sendable, CustomStringConvertible {
    public let direction: FlowDirection
    public let nodes: [FlowNode]
    public let edges: [FlowEdge]
    public let clusters: [FlowCluster]
    /// The `classDef`s, in order of first definition (a later one with the same id adds to it).
    public let classDefs: [FlowClassDef]
    /// `linkStyle default`'s declarations, drawn under each edge's own.
    public let defaultEdgeStyles: [String]
    /// `linkStyle default interpolate`'s curve, or nil.
    public let defaultInterpolate: String?
    /// `accTitle:`, trimmed, or nil: the diagram's accessibility label.
    public let accTitle: String?
    /// `accDescr:` or `accDescr { … }` (each line trimmed), or nil: its accessibility description.
    public let accDescr: String?
    /// The frontmatter `title`, or nil.
    public let title: String?
    /// What merfolk reads from the frontmatter `config:` and `%%{init}%%` directives.
    public let config: FlowConfig

    public init(
        direction: FlowDirection, nodes: [FlowNode], edges: [FlowEdge], clusters: [FlowCluster] = [],
        classDefs: [FlowClassDef] = [], defaultEdgeStyles: [String] = [], defaultInterpolate: String? = nil,
        accTitle: String? = nil, accDescr: String? = nil, title: String? = nil, config: FlowConfig = .default
    ) {
        self.direction = direction
        self.nodes = nodes
        self.edges = edges
        self.clusters = clusters
        self.classDefs = classDefs
        self.defaultEdgeStyles = defaultEdgeStyles
        self.defaultInterpolate = defaultInterpolate
        self.accTitle = accTitle
        self.accDescr = accDescr
        self.title = title
        self.config = config
    }

    public var description: String {
        "FlowchartModel(\(direction), nodes=\(nodes), edges=\(edges), clusters=\(clusters)"
            + (classDefs.isEmpty ? "" : ", classDefs=\(classDefs)")
            + (accTitle.map { ", accTitle=\($0)" } ?? "") + (accDescr.map { ", accDescr=\($0)" } ?? "") + ")"
    }
}
