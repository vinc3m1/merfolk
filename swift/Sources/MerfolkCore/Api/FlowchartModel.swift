// The semantic model: preview tier. Port changes line by line to FlowchartModel.kt.

/// A parsed diagram of any family: flowchart, sequence, state, class, entity relationship, pie, Gantt,
/// mindmap, timeline, git graph, user journey, quadrant chart, XY chart, radar chart, Sankey diagram,
/// block diagram, packet diagram, architecture diagram, kanban board, requirement diagram, C4 diagram, info
/// diagram, Ishikawa diagram, event modeling diagram or treemap.
@_spi(Preview)
public enum DiagramModel: Hashable, Sendable {
    case flowchart(FlowchartModel)
    case sequence(SequenceModel)
    case state(StateModel)
    case classDiagram(ClassModel)
    case er(ErModel)
    case pie(PieModel)
    case gantt(GanttModel)
    case mindmap(MindmapModel)
    case timeline(TimelineModel)
    case gitGraph(GitGraphModel)
    case journey(JourneyModel)
    case quadrant(QuadrantModel)
    case xyChart(XyChartModel)
    case radar(RadarModel)
    case sankey(SankeyModel)
    case block(BlockModel)
    case packet(PacketModel)
    case architecture(ArchitectureModel)
    case kanban(KanbanModel)
    case requirement(RequirementModel)
    case c4(C4Model)
    case info(InfoModel)
    case ishikawa(IshikawaModel)
    case eventModeling(EventModelingModel)
    case treemap(TreemapModel)

    /// The direction the diagram is drawn in (its header's or `direction` statement's), or nil for a
    /// family that has none (sequence diagrams, user journeys, quadrant charts, Sankey, block, packet and
    /// architecture diagrams, kanban boards, C4, info, Ishikawa and event modeling diagrams, and
    /// treemaps). Views key their scene cache on it, and the streaming session holds the first one until
    /// the final update.
    public var direction: FlowDirection? {
        switch self {
        case .flowchart(let m): m.direction
        case .sequence(let m): m.direction
        case .state(let m): m.direction
        case .classDiagram(let m): m.direction
        case .er(let m): m.direction
        case .pie(let m): m.direction
        case .gantt(let m): m.direction
        case .mindmap(let m): m.direction
        case .timeline(let m): m.direction
        case .gitGraph(let m): m.direction
        case .journey(let m): m.direction
        case .quadrant(let m): m.direction
        case .xyChart(let m): m.direction
        case .radar(let m): m.direction
        case .sankey(let m): m.direction
        case .block(let m): m.direction
        case .packet(let m): m.direction
        case .architecture(let m): m.direction
        case .kanban(let m): m.direction
        case .requirement(let m): m.direction
        case .c4(let m): m.direction
        case .info(let m): m.direction
        case .ishikawa(let m): m.direction
        case .eventModeling(let m): m.direction
        case .treemap(let m): m.direction
        }
    }

    /// True when there is nothing to draw yet (a flowchart with no nodes): views show their placeholder.
    public var isEmpty: Bool {
        switch self {
        case .flowchart(let m): m.nodes.isEmpty
        case .sequence(let m): m.isEmpty
        case .state(let m): m.isEmpty
        case .classDiagram(let m): m.isEmpty
        case .er(let m): m.isEmpty
        case .pie(let m): m.isEmpty
        case .gantt(let m): m.isEmpty
        case .mindmap(let m): m.isEmpty
        case .timeline(let m): m.isEmpty
        case .gitGraph(let m): m.isEmpty
        case .journey(let m): m.isEmpty
        case .quadrant(let m): m.isEmpty
        case .xyChart(let m): m.isEmpty
        case .radar(let m): m.isEmpty
        case .sankey(let m): m.isEmpty
        case .block(let m): m.isEmpty
        case .packet(let m): m.isEmpty
        case .architecture(let m): m.isEmpty
        case .kanban(let m): m.isEmpty
        case .requirement(let m): m.isEmpty
        case .c4(let m): m.isEmpty
        case .info(let m): m.isEmpty
        case .ishikawa(let m): m.isEmpty
        case .eventModeling(let m): m.isEmpty
        case .treemap(let m): m.isEmpty
        }
    }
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
    /// The label's Markdown source when Mermaid reads the label as Markdown, else nil: a Markdown string
    /// (trimmed), or a label given in shape data (`A@{ label: "…" }`) without `labelType: text` or
    /// `string` (as written, not trimmed).
    public let labelMarkdown: String?
    /// Bold and italic runs of a Markdown label, offsets into `label`; empty for plain text.
    public let labelSpans: [TextSpan]
    /// The node's `click` link or callback, or nil.
    public let click: FlowClick?
    /// The tooltip of a `click` statement, or nil.
    public let tooltip: String?
    /// The icon or image shape data gives the node, or nil.
    public let asset: NodeAsset?

    public init(
        id: String, elementId: String, label: String, shape: NodeShape, range: SourceRange, parent: String? = nil,
        classes: [String] = [], styles: [String] = [], labelMarkdown: String? = nil, labelSpans: [TextSpan] = [],
        click: FlowClick? = nil, tooltip: String? = nil, asset: NodeAsset? = nil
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
        self.asset = asset
    }

    public var description: String {
        "FlowNode(\(elementId), \"\(label)\", \(shape), \(range)" + (parent.map { ", parent=\($0)" } ?? "")
            + (classes.isEmpty ? "" : ", classes=\(classes)") + (styles.isEmpty ? "" : ", styles=\(styles)")
            + (labelMarkdown == nil ? "" : ", markdown") + (click.map { ", \($0)" } ?? "") + (asset.map { ", \($0)" } ?? "") + ")"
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
    /// The trimmed label, `<br>` turned into `\n`; nil when there is none or it is empty. A Markdown
    /// label is the text as drawn, styled by `labelSpans`.
    public let label: String?
    /// From the start of the source node to the end of the target node. An edge that a node list made
    /// (`A & B --> C`) runs from its own source node to its own target node.
    public let range: SourceRange
    /// Mermaid's id for the edge, which edge data (`L_A_B_0@{ … }`) and `class` name it by: the source's
    /// (`userId`) when it has one, else `L_` + `from` + `_` + `to` + `_` + a counter, 0 for the first edge
    /// between the two and then 2, 3, … (Mermaid skips 1).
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
    /// The classes given to the edge by `class` (by Mermaid's edge id, `mermaidId`), in order.
    public let classes: [String]
    /// The declarations of the last `linkStyle` that names the edge's index, as written, with Mermaid's
    /// `fill:none` added when they set no fill; the `linkStyle default` ones are
    /// `FlowchartModel.defaultEdgeStyles`.
    public let styles: [String]
    /// The edge's curve as Mermaid's `FlowDB` holds it (its `interpolate`), or nil for none: from
    /// `linkStyle … interpolate`, the default one when the edge came after `linkStyle default
    /// interpolate`, or edge data's `curve` (`e1@{ curve: linear }`, its text when truthy), whichever came
    /// last. The name is passed through as written; the scene draws the names it knows and Pele's curve
    /// for any other.
    public let interpolate: String?
    /// The label's Markdown source when it is a Markdown string, else nil.
    public let labelMarkdown: String?
    /// Bold and italic runs of a Markdown label, offsets into `label`.
    public let labelSpans: [TextSpan]

    public init(
        elementId: String, from: String, to: String, stroke: EdgeStroke, head: EdgeHead, length: Int,
        label: String?, range: SourceRange, mermaidId: String, startHead: EdgeHead = .none, userId: String? = nil, animate: Bool = false,
        animation: String? = nil, classes: [String] = [], styles: [String] = [], interpolate: String? = nil,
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
        self.mermaidId = mermaidId
        self.startHead = startHead
        self.userId = userId
        self.animate = animate
        self.animation = animation
        self.classes = classes
        self.styles = styles
        self.interpolate = interpolate
        self.labelMarkdown = labelMarkdown
        self.labelSpans = labelSpans
    }

    public var description: String {
        var extra = ""
        if startHead != .none { extra += ", startHead=\(startHead)" }
        if let userId { extra += ", userId=\(userId)" }
        if animate { extra += ", animate" }
        if let animation { extra += ", animation=\(animation)" }
        if !styles.isEmpty { extra += ", styles=\(styles)" }
        if let interpolate { extra += ", interpolate=\(interpolate)" }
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
