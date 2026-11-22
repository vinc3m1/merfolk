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

    /// `~~~`: laid out like any other edge, but neither the line nor its ends are drawn (its label is).
    case invisible
}

/// The mark at one end of an edge.
@_spi(Preview)
public enum EdgeHead: Hashable, Sendable {
    /// `---`, `-.-`, `===`, `~~~`.
    case none

    /// `-->`, `-.->`, `==>`; at the start too in `<-->`.
    case arrow

    /// `--x`; at the start too in `x--x`.
    case cross

    /// `--o`; at the start too in `o--o`.
    case circle
}

/// A node.
@_spi(Preview)
public struct FlowNode: Hashable, Sendable, CustomStringConvertible {
    /// The id as written in the source, such as `A`.
    public let id: String
    /// The stable element id, `node:` + `id`.
    public let elementId: String
    /// The last label given in the source, trimmed, with `<br>` turned into `\n`; the id if none.
    public let label: String
    /// The last shape given; `.rectangle` if none.
    public let shape: NodeShape
    /// The occurrence that last gave the node a label and shape, or its first mention if none did.
    public let range: SourceRange
    /// The id of the innermost cluster the node is in, or nil when it is in none.
    public let parent: String?

    public init(id: String, elementId: String, label: String, shape: NodeShape, range: SourceRange, parent: String? = nil) {
        self.id = id
        self.elementId = elementId
        self.label = label
        self.shape = shape
        self.range = range
        self.parent = parent
    }

    public var description: String {
        "FlowNode(\(elementId), \"\(label)\", \(shape), \(range)" + (parent.map { ", parent=\($0)" } ?? "") + ")"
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
    /// The mark at the `to` end.
    public let head: EdgeHead
    /// Mermaid's link length: 1 for `-->`, 2 for `--->` or `-..->`, at most 10.
    public let length: Int
    /// The trimmed label, `<br>` turned into `\n`; nil when there is none or it is empty.
    public let label: String?
    /// From the start of the source node to the end of the target node. An edge that a node list made
    /// (`A & B --> C`) runs from its own source node to its own target node.
    public let range: SourceRange
    /// Mermaid's id for the edge, which edge data (`L_A_B_0@{ … }`) and Mermaid's other per-edge
    /// statements name it by: the source's (`userId`) when it has one, else `L_` + `from` + `_` + `to` +
    /// `_` + a counter, 0 for the first edge between the two and then 2, 3, … (Mermaid skips 1).
    public let mermaidId: String
    /// The mark at the `from` end: `.none` except for links with a mark at both ends (`<-->`, `x--x`,
    /// `o--o`, and their dotted and thick forms), where it is the same as `head`.
    public let startHead: EdgeHead
    /// The id the source gave the edge (`A e1@--> B`), or nil. As in Mermaid, an edge gets the id only
    /// if no earlier edge has it, and in a node list only the edge from the last source node to the
    /// first target node gets it.
    public let userId: String?
    /// Mermaid's `animate` edge data (`e1@{ animate: true }`) was truthy. Recorded only: merfolk does
    /// not animate edges yet.
    public let animate: Bool
    /// Mermaid's `animation` edge data (`fast`, `slow`), or nil. Recorded only. The name is passed
    /// through as written, not checked against the names Mermaid's styles know.
    public let animation: String?
    /// Mermaid's `curve` edge data (`linear`, `step`, `basis`, …), or nil for the default. The name is
    /// passed through as written; the scene draws the names it knows and Pele's curve for any other.
    public let curve: String?

    public init(
        elementId: String, from: String, to: String, stroke: EdgeStroke, head: EdgeHead, length: Int,
        label: String?, range: SourceRange, mermaidId: String, startHead: EdgeHead = .none, userId: String? = nil, animate: Bool = false,
        animation: String? = nil, curve: String? = nil
    ) {
        self.elementId = elementId
        self.from = from
        self.to = to
        self.stroke = stroke
        self.head = head
        self.length = length
        self.label = label
        self.range = range
        self.mermaidId = mermaidId
        self.startHead = startHead
        self.userId = userId
        self.animate = animate
        self.animation = animation
        self.curve = curve
    }

    public var description: String {
        var extra = ""
        if startHead != .none { extra += ", startHead=\(startHead)" }
        if let userId { extra += ", userId=\(userId)" }
        if animate { extra += ", animate" }
        if let animation { extra += ", animation=\(animation)" }
        if let curve { extra += ", curve=\(curve)" }
        return "FlowEdge(\(elementId), \(mermaidId), \(stroke), \(head), length=\(length), label=\(label ?? "nil"), \(range)\(extra))"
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
    /// The title, trimmed, with `<br>` turned into `\n`: the text in brackets, or the id as written.
    public let title: String
    /// The id of the cluster this one is in, or nil at the top level.
    public let parent: String?
    /// The last `direction` statement directly inside the subgraph, or nil if none (the layout then
    /// uses the diagram's). `TD` is stored as `.tb`.
    public let direction: FlowDirection?
    /// The element ids (`node:` or `cluster:`) of the nodes and clusters directly inside, in order of
    /// first mention there; a nested subgraph counts as a mention at its `subgraph` line.
    public let children: [String]
    /// From `subgraph` to the end of `end`, of the first block with this id.
    public let range: SourceRange

    public init(
        id: String, elementId: String, title: String, parent: String?, direction: FlowDirection?, children: [String],
        range: SourceRange
    ) {
        self.id = id
        self.elementId = elementId
        self.title = title
        self.parent = parent
        self.direction = direction
        self.children = children
        self.range = range
    }

    public var description: String {
        "FlowCluster(\(elementId), \"\(title)\", parent=\(parent ?? "nil"), direction=\(direction.map { "\($0)" } ?? "nil"), "
            + "children=\(children), \(range))"
    }
}

/// A flowchart: nodes in order of first mention, edges in source order, clusters in the order their
/// `end` closes them (Mermaid's `getSubGraphs` order: inner before outer).
@_spi(Preview)
public struct FlowchartModel: Hashable, Sendable, CustomStringConvertible {
    public let direction: FlowDirection
    public let nodes: [FlowNode]
    public let edges: [FlowEdge]
    public let clusters: [FlowCluster]

    public init(direction: FlowDirection, nodes: [FlowNode], edges: [FlowEdge], clusters: [FlowCluster] = []) {
        self.direction = direction
        self.nodes = nodes
        self.edges = edges
        self.clusters = clusters
    }

    public var description: String { "FlowchartModel(\(direction), nodes=\(nodes), edges=\(edges), clusters=\(clusters))" }
}
