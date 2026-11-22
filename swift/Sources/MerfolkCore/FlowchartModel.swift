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

/// A node's shape: one per shape Mermaid 12.2.0 draws (`rendering-elements/shapes.ts`), named after
/// what it looks like. The bracket syntax gives the first fifteen; shape data (`A@{ shape: name }`)
/// gives any of them by one of Mermaid's names (`forName`). The raw value is the name `model.json`
/// uses: lower case, `-` between words.
@_spi(Preview)
public enum NodeShape: String, Hashable, Sendable, CaseIterable {
    /// `A[text]`, `A[|field:value|text]`, `rect`, and a node that never got a shape.
    case rectangle = "rectangle"

    /// `A(text)`, `rounded`: rounded corners.
    case round = "round"

    /// `A([text])`, `stadium`: pill.
    case stadium = "stadium"

    /// `A{text}`, `diam`.
    case diamond = "diamond"

    /// `A((text))`, `circle`.
    case circle = "circle"

    /// `A[[text]]`, `fr-rect`: a rectangle with a frame line down each side.
    case subroutine = "subroutine"

    /// `A[(text)]`, `cyl`: a database.
    case cylinder = "cylinder"

    /// `A(((text)))`, `dbl-circ`.
    case doubleCircle = "double-circle"

    /// `A>text]`, `odd`: a rectangle with a notch on the left.
    case odd = "odd"

    /// `A{{text}}`, `hex`.
    case hexagon = "hexagon"

    /// `A[/text/]`, `lean-r`: a parallelogram leaning right.
    case leanRight = "lean-right"

    /// `A[\text\]`, `lean-l`: a parallelogram leaning left.
    case leanLeft = "lean-left"

    /// `A[/text\]`, `trap-b`: wider at the bottom.
    case trapezoid = "trapezoid"

    /// `A[\text/]`, `trap-t`: wider at the top.
    case invTrapezoid = "inv-trapezoid"

    /// `A(-text-)`: an ellipse. Mermaid 12.2.0 parses it but cannot draw it (its issue 5976).
    case ellipse = "ellipse"

    /// `datastore`: a box open at the sides.
    case datastore = "datastore"

    /// `folder`.
    case folder = "folder"

    /// `bucket`.
    case bucket = "bucket"

    /// `console`: a terminal window.
    case console = "console"

    /// `browser`: a browser window.
    case browser = "browser"

    /// `person`: a head above a rounded body.
    case person = "person"

    /// `bang`: a spiky burst.
    case bang = "bang"

    /// `cloud`.
    case cloud = "cloud"

    /// `text`: a label with no outline.
    case text = "text"

    /// `notch-rect`: a card, a rectangle with its top left corner cut.
    case card = "card"

    /// `lin-rect`: a rectangle with a second line down its left side.
    case linedRectangle = "lined-rectangle"

    /// `sm-circ`: a small filled circle, a start point.
    case smallCircle = "small-circle"

    /// `fr-circ`: a small circle in a ring, a stop point.
    case framedCircle = "framed-circle"

    /// `fork`: a filled bar.
    case fork = "fork"

    /// `hourglass`.
    case hourglass = "hourglass"

    /// `brace`: a comment with a curly brace on its left.
    case braceLeft = "brace-left"

    /// `brace-r`: a curly brace on the right.
    case braceRight = "brace-right"

    /// `braces`: curly braces on both sides.
    case braces = "braces"

    /// `bolt`: a lightning bolt.
    case bolt = "bolt"

    /// `doc`: a document, a rectangle with a wavy bottom.
    case document = "document"

    /// `delay`: a rectangle with a round right end.
    case delay = "delay"

    /// `h-cyl`: a cylinder on its side.
    case horizontalCylinder = "horizontal-cylinder"

    /// `lin-cyl`: a cylinder with a second line under its top.
    case linedCylinder = "lined-cylinder"

    /// `curv-trap`: a display, pointed on the left and round on the right.
    case curvedTrapezoid = "curved-trapezoid"

    /// `div-rect`: a rectangle with a band across its top.
    case dividedRectangle = "divided-rectangle"

    /// `tri`: a triangle pointing up.
    case triangle = "triangle"

    /// `win-pane`: a rectangle with a line across its top and down its left.
    case windowPane = "window-pane"

    /// `f-circ`: a small filled circle, a junction.
    case filledCircle = "filled-circle"

    /// `notch-pent`: a loop limit, a rectangle with its top corners cut.
    case notchedPentagon = "notched-pentagon"

    /// `flip-tri`: a triangle pointing down.
    case flippedTriangle = "flipped-triangle"

    /// `sl-rect`: a rectangle with a sloping top.
    case slopedRectangle = "sloped-rectangle"

    /// `docs`: a stack of documents.
    case documents = "documents"

    /// `st-rect`: a stack of rectangles.
    case stackedRectangle = "stacked-rectangle"

    /// `bow-rect`: stored data, round on the left and hollowed on the right.
    case bowTieRectangle = "bow-tie-rectangle"

    /// `cross-circ`: a circle with an X.
    case crossedCircle = "crossed-circle"

    /// `tag-doc`: a document with a folded corner.
    case taggedDocument = "tagged-document"

    /// `tag-rect`: a rectangle with a folded corner.
    case taggedRectangle = "tagged-rectangle"

    /// `flag`: paper tape, wavy at the top and bottom.
    case flag = "flag"

    /// `lin-doc`: a document with a second line down its left side.
    case linedDocument = "lined-document"

    /// `state`: a state, a rounded rectangle.
    case state = "state"

    /// `choice`: a small diamond with no label.
    case choice = "choice"

    /// `note`: a note, a rectangle in the note colours.
    case note = "note"

    /// `composite`: a composite state, a rounded rectangle.
    case composite = "composite"

    /// `anchor`: a dot with no label.
    case anchor = "anchor"

    /// `icon`: an icon with its label below.
    case icon = "icon"

    /// The name `model.json` uses.
    public var modelName: String { rawValue }

    // Every name Mermaid 12.2.0's shape data accepts (its `shapes` map: the short names, aliases and
    // internal aliases of `shapesDefs`, and the undocumented shapes, less those its check turns away
    // for upper case or `_`), and the shape it draws. Keyed by UTF-16 units; looked up only.
    private static let names: [[UInt16]: NodeShape] = {
        var m: [[UInt16]: NodeShape] = [:]
        func put(_ shape: NodeShape, _ names: String...) {
            for n in names { m[Array(n.utf16)] = shape }
        }
        put(.rectangle, "rect", "proc", "process", "rectangle")
        put(.round, "rounded", "event")
        put(.stadium, "stadium", "terminal", "pill")
        put(.subroutine, "fr-rect", "subprocess", "subproc", "framed-rectangle", "subroutine")
        put(.cylinder, "cyl", "db", "database", "cylinder")
        put(.datastore, "datastore", "data-store")
        put(.folder, "folder", "directory")
        put(.bucket, "bucket")
        put(.console, "console")
        put(.browser, "browser")
        put(.person, "person")
        put(.circle, "circle", "circ")
        put(.bang, "bang")
        put(.cloud, "cloud")
        put(.diamond, "diam", "decision", "diamond", "question")
        put(.hexagon, "hex", "hexagon", "prepare")
        put(.leanRight, "lean-r", "lean-right", "in-out")
        put(.leanLeft, "lean-l", "lean-left", "out-in")
        put(.trapezoid, "trap-b", "priority", "trapezoid-bottom", "trapezoid")
        put(.invTrapezoid, "trap-t", "manual", "trapezoid-top", "inv-trapezoid")
        put(.doubleCircle, "dbl-circ", "double-circle", "doublecircle")
        put(.text, "text")
        put(.card, "notch-rect", "card", "notched-rectangle")
        put(.linedRectangle, "lin-rect", "lined-rectangle", "lined-process", "lin-proc", "shaded-process")
        put(.smallCircle, "sm-circ", "start", "small-circle")
        put(.framedCircle, "fr-circ", "stop", "framed-circle")
        put(.fork, "fork", "join")
        put(.hourglass, "hourglass", "collate")
        put(.braceLeft, "brace", "comment", "brace-l")
        put(.braceRight, "brace-r")
        put(.braces, "braces")
        put(.bolt, "bolt", "com-link", "lightning-bolt")
        put(.document, "doc", "document")
        put(.delay, "delay", "half-rounded-rectangle")
        put(.horizontalCylinder, "h-cyl", "das", "horizontal-cylinder")
        put(.linedCylinder, "lin-cyl", "disk", "lined-cylinder")
        put(.curvedTrapezoid, "curv-trap", "curved-trapezoid", "display")
        put(.dividedRectangle, "div-rect", "div-proc", "divided-rectangle", "divided-process")
        put(.triangle, "tri", "extract", "triangle")
        put(.windowPane, "win-pane", "internal-storage", "window-pane")
        put(.filledCircle, "f-circ", "junction", "filled-circle")
        put(.notchedPentagon, "notch-pent", "loop-limit", "notched-pentagon")
        put(.flippedTriangle, "flip-tri", "manual-file", "flipped-triangle")
        put(.slopedRectangle, "sl-rect", "manual-input", "sloped-rectangle")
        put(.documents, "docs", "documents", "st-doc", "stacked-document")
        put(.stackedRectangle, "st-rect", "procs", "processes", "stacked-rectangle")
        put(.bowTieRectangle, "bow-rect", "stored-data", "bow-tie-rectangle")
        put(.crossedCircle, "cross-circ", "summary", "crossed-circle")
        put(.taggedDocument, "tag-doc", "tagged-document")
        put(.taggedRectangle, "tag-rect", "tagged-rectangle", "tag-proc", "tagged-process")
        put(.flag, "flag", "paper-tape")
        put(.odd, "odd")
        put(.linedDocument, "lin-doc", "lined-document")
        put(.state, "state")
        put(.choice, "choice")
        put(.note, "note")
        put(.composite, "composite")
        put(.anchor, "anchor")
        put(.icon, "icon")
        return m
    }()

    // The vertex types Mermaid's bracket syntax sets (flow.jison), for reading its database.
    private static let bracketTypes: [[UInt16]: NodeShape] = [
        Array("square".utf16): .rectangle,
        Array("round".utf16): .round,
        Array("ellipse".utf16): .ellipse,
        Array("inv_trapezoid".utf16): .invTrapezoid,
        Array("lean_right".utf16): .leanRight,
        Array("lean_left".utf16): .leanLeft,
    ]

    /// The shape shape data's `shape: [name]` gives, or nil when Mermaid 12.2.0 has no such name.
    public static func forName(_ name: [UInt16]) -> NodeShape? { names[name] }

    /// The shape for a vertex type as Mermaid's database holds it: a bracket type such as `square` or
    /// `lean_right`, a shape data name, or nil for a node with no shape.
    public static func forMermaidType(_ type: String?) -> NodeShape? {
        guard let type else { return .rectangle }
        let key = Array(type.utf16)
        return bracketTypes[key] ?? names[key]
    }
}

/// What shape data (`A@{ … }`) says about a node's icon or image: Mermaid's `icon`, `img`, `form`,
/// `pos`, `constraint`, `w` and `h`, each nil when not given. merfolk does not fetch icons or images;
/// the scene draws a placeholder box where they go (conformance/README.md, layout choice 12).
@_spi(Preview)
public struct NodeAsset: Hashable, Sendable, CustomStringConvertible {
    /// The icon name, such as `fa:bell`.
    public let icon: String?
    /// The image URL.
    public let image: String?
    /// The icon's frame: `square`, `circle`, `rounded`, or anything else for none.
    public let form: String?
    /// Where the label goes: `t` above, anything else below.
    public let pos: String?
    /// `on` to keep the image's aspect ratio.
    public let constraint: String?
    /// The asset width (`w`), when given, finite and not 0, as written; the scene draws it clamped
    /// to 0 through 10,000.
    public let width: Double?
    /// The asset height (`h`), when given, finite and not 0, as written; the scene draws it clamped
    /// to 0 through 10,000.
    public let height: Double?

    public init(
        icon: String? = nil, image: String? = nil, form: String? = nil, pos: String? = nil, constraint: String? = nil,
        width: Double? = nil, height: Double? = nil
    ) {
        self.icon = icon
        self.image = image
        self.form = form
        self.pos = pos
        self.constraint = constraint
        self.width = width
        self.height = height
    }

    public var description: String {
        "NodeAsset(icon=\(icon ?? "nil"), image=\(image ?? "nil"), form=\(form ?? "nil"), pos=\(pos ?? "nil"), "
            + "constraint=\(constraint ?? "nil"), width=\(width.map { "\($0)" } ?? "nil"), "
            + "height=\(height.map { "\($0)" } ?? "nil"))"
    }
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
    /// True when Mermaid reads the label as Markdown: a label given in shape data (`A@{ label: "…" }`)
    /// without `labelType: text` or `string`. The text is kept as written (no trimming), with `<br>`
    /// turned into `\n`; merfolk draws it as plain text for now.
    public let markdown: Bool
    /// The icon or image shape data gives the node, or nil.
    public let asset: NodeAsset?

    public init(
        id: String, elementId: String, label: String, shape: NodeShape, range: SourceRange, parent: String? = nil,
        markdown: Bool = false, asset: NodeAsset? = nil
    ) {
        self.id = id
        self.elementId = elementId
        self.label = label
        self.shape = shape
        self.range = range
        self.parent = parent
        self.markdown = markdown
        self.asset = asset
    }

    public var description: String {
        "FlowNode(\(elementId), \"\(label)\", \(shape), \(range)" + (parent.map { ", parent=\($0)" } ?? "")
            + (markdown ? ", markdown" : "") + (asset.map { ", \($0)" } ?? "") + ")"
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
