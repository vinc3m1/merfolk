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

    public init(id: String, elementId: String, label: String, shape: NodeShape, range: SourceRange) {
        self.id = id
        self.elementId = elementId
        self.label = label
        self.shape = shape
        self.range = range
    }

    public var description: String { "FlowNode(\(elementId), \"\(label)\", \(shape), \(range))" }
}

/// An edge.
@_spi(Preview)
public struct FlowEdge: Hashable, Sendable, CustomStringConvertible {
    /// `edge:` + from + `->` + to + `#n`, where n counts earlier edges from the same node to the same
    /// node, in source order. `B --> A` does not count towards `A --> B`.
    public let elementId: String
    public let from: String
    public let to: String
    public let stroke: EdgeStroke
    public let head: EdgeHead
    /// Mermaid's link length: 1 for `-->`, 2 for `--->` or `-..->`, at most 10.
    public let length: Int
    /// The trimmed label, `<br>` turned into `\n`; nil when there is none or it is empty.
    public let label: String?
    /// From the start of the source node to the end of the target node.
    public let range: SourceRange

    public init(
        elementId: String, from: String, to: String, stroke: EdgeStroke, head: EdgeHead, length: Int,
        label: String?, range: SourceRange
    ) {
        self.elementId = elementId
        self.from = from
        self.to = to
        self.stroke = stroke
        self.head = head
        self.length = length
        self.label = label
        self.range = range
    }

    public var description: String {
        "FlowEdge(\(elementId), \(stroke), \(head), length=\(length), label=\(label ?? "nil"), \(range))"
    }
}

/// A flowchart: nodes in order of first mention, edges in source order.
@_spi(Preview)
public struct FlowchartModel: Hashable, Sendable, CustomStringConvertible {
    public let direction: FlowDirection
    public let nodes: [FlowNode]
    public let edges: [FlowEdge]

    public init(direction: FlowDirection, nodes: [FlowNode], edges: [FlowEdge]) {
        self.direction = direction
        self.nodes = nodes
        self.edges = edges
    }

    public var description: String { "FlowchartModel(\(direction), nodes=\(nodes), edges=\(edges))" }
}
