// The state diagram model: preview tier. Port changes line by line to StateModel.kt.
//
// The nodes and edges are what Mermaid 12.2.0's StateDB hands its renderer (`getData()`, after
// `dataFetcher` walked the documents), in its order and with its ids, so the model can be compared
// with Mermaid's database field by field (StateConformance). Shared code only uses `DiagramModel`'s
// members.

/// The shape Mermaid gives a state diagram node (`NodeData.shape`).
@_spi(Preview)
public enum StateShape: Hashable, Sendable {
    /// `rect`: a state, drawn as a rounded box with its label.
    case rect
    /// `rectWithTitle`: a state with descriptions, its label above a rule and the descriptions below.
    case rectWithTitle
    /// `stateStart`: a start state, `[*]` on the left of a transition.
    case start
    /// `stateEnd`: an end state, `[*]` on the right of a transition.
    case end
    /// `fork`: `state x <<fork>>`, a bar.
    case fork
    /// `join`: `state x <<join>>`, a bar.
    case join
    /// `choice`: `state x <<choice>>`, a diamond.
    case choice
    /// `divider`: one concurrency region of a composite state (between `--` lines), a group; also, as
    /// Mermaid has it, a `--` that ends a composite's last region, a node of its own that is not drawn.
    case divider
    /// `roundedWithTitle`: a composite state (`state x { … }`), a group with its label as a title.
    case composite
    /// `note`: a note's box.
    case note
    /// `noteGroup`: the group Mermaid puts a note in, named after its state (`x----parent`). Not drawn.
    case noteGroup

    /// Mermaid's name for the shape.
    public var mermaidName: String {
        switch self {
        case .rect: return "rect"
        case .rectWithTitle: return "rectWithTitle"
        case .start: return "stateStart"
        case .end: return "stateEnd"
        case .fork: return "fork"
        case .join: return "join"
        case .choice: return "choice"
        case .divider: return "divider"
        case .composite: return "roundedWithTitle"
        case .note: return "note"
        case .noteGroup: return "noteGroup"
        }
    }
}

/// One node of a state diagram, as Mermaid's `getData()` has it. See `StateModel.kt` for each field.
@_spi(Preview)
public struct StateNode: Hashable, Sendable, CustomStringConvertible {
    /// Mermaid's id: the state's name, `<scope>_start` and `<scope>_end` for `[*]`, `divider-id-<n>` and
    /// `id-region-<n>` for regions, `<state>----note-<n>` and `<state>----parent` for a note and its group.
    public let id: String
    /// The scene element's id: `node:` or `cluster:` and a name a stream never changes.
    public let elementId: String
    /// Mermaid's shape; nil for a state that a note named first.
    public let shape: StateShape?
    /// The label as Mermaid holds it, `<br>` turned into `\n`: the first description, or the id.
    public let label: String
    /// The other descriptions, drawn below the label.
    public let descriptions: [String]
    /// The id of the group the node is in: a composite state, a region, or a note's group.
    public let parent: String?
    /// A composite state, a region or a note's group.
    public let isGroup: Bool
    /// A group's own direction; nil for others.
    public let direction: FlowDirection?
    /// A note's and its group's position as written.
    public let notePosition: String?
    /// The id of the state a note is for.
    public let noteFor: String?
    /// The classes given with `class` and `:::` at the top level, in order.
    public let classes: [String]
    /// The declarations of the last top-level `style` statement naming the state.
    public let styles: [String]
    /// The palette slot of a composite state or region; nil for others and for a styled composite.
    public let colorIndex: Int?
    /// The statement that first named the node.
    public let range: SourceRange
    /// Mermaid's `cssClasses`, its own `statediagram-*` names included.
    let mermaidClasses: [String]

    init(
        id: String, elementId: String, shape: StateShape?, label: String, descriptions: [String], parent: String?, isGroup: Bool,
        direction: FlowDirection?, notePosition: String?, noteFor: String?, classes: [String], styles: [String], colorIndex: Int?,
        range: SourceRange, mermaidClasses: [String] = []
    ) {
        self.id = id
        self.elementId = elementId
        self.shape = shape
        self.label = label
        self.descriptions = descriptions
        self.parent = parent
        self.isGroup = isGroup
        self.direction = direction
        self.notePosition = notePosition
        self.noteFor = noteFor
        self.classes = classes
        self.styles = styles
        self.colorIndex = colorIndex
        self.range = range
        self.mermaidClasses = mermaidClasses
    }

    public var description: String { "StateNode(\(id), \(shape.map { "\($0)" } ?? "nil"), \"\(label)\", parent=\(parent ?? "nil"))" }
}

/// One edge of a state diagram: a transition, or the dashed line from a state to its note.
@_spi(Preview)
public struct StateEdge: Hashable, Sendable, CustomStringConvertible {
    /// The scene element's id: `edge:` + from + `->` + to + `#` + its count between them.
    public let elementId: String
    /// Mermaid's id: `edge<n>` for a transition, `<from>-<to>` for a note's line.
    public let id: String
    public let from: String
    public let to: String
    /// The transition's label (empty for none); nil for a note's line.
    public let label: String?
    /// A note's line: dashed, with no arrowhead.
    public let isNote: Bool
    public let range: SourceRange

    public init(elementId: String, id: String, from: String, to: String, label: String?, isNote: Bool, range: SourceRange) {
        self.elementId = elementId
        self.id = id
        self.from = from
        self.to = to
        self.label = label
        self.isNote = isNote
        self.range = range
    }

    public var description: String { "StateEdge(\(id), \(from) -> \(to), label=\(label ?? "nil"))" }
}

/// A `classDef`, as Mermaid's `getClasses()` holds it.
@_spi(Preview)
public struct StateClassDef: Hashable, Sendable {
    public let id: String
    public let styles: [String]
    public let textStyles: [String]

    public init(id: String, styles: [String], textStyles: [String]) {
        self.id = id
        self.styles = styles
        self.textStyles = textStyles
    }
}

/// A `click` statement: the state's id, and the URL and tooltip as written, quotes included.
@_spi(Preview)
public struct StateLink: Hashable, Sendable {
    public let id: String
    public let url: String
    public let tooltip: String

    public init(id: String, url: String, tooltip: String) {
        self.id = id
        self.url = url
        self.tooltip = tooltip
    }
}

/// A state diagram (`stateDiagram` or `stateDiagram-v2`; Mermaid draws both with the same renderer).
/// See `StateModel.kt`.
@_spi(Preview)
public struct StateModel: Hashable, Sendable {
    /// The direction the diagram is drawn in: the last top-level `direction`, else TB.
    public let drawnDirection: FlowDirection
    public let nodes: [StateNode]
    public let edges: [StateEdge]
    public let classDefs: [StateClassDef]
    public let links: [StateLink]
    public let accTitle: String?
    public let accDescr: String?
    /// The frontmatter `title`.
    public let title: String?
    public let themeVariables: [ThemeVariable]
    public let markdownAutoWrap: Bool
    /// Mermaid's `getDirection()`: the first top-level `direction`, else TB.
    let declaredDirection: FlowDirection

    init(
        direction: FlowDirection, nodes: [StateNode], edges: [StateEdge], classDefs: [StateClassDef] = [], links: [StateLink] = [],
        accTitle: String? = nil, accDescr: String? = nil, title: String? = nil, themeVariables: [ThemeVariable] = [],
        markdownAutoWrap: Bool = true, declaredDirection: FlowDirection? = nil
    ) {
        drawnDirection = direction
        self.nodes = nodes
        self.edges = edges
        self.classDefs = classDefs
        self.links = links
        self.accTitle = accTitle
        self.accDescr = accDescr
        self.title = title
        self.themeVariables = themeVariables
        self.markdownAutoWrap = markdownAutoWrap
        self.declaredDirection = declaredDirection ?? direction
    }

    /// The direction the diagram is drawn in.
    public var direction: FlowDirection? { drawnDirection }

    /// True when there is nothing to draw yet.
    public var isEmpty: Bool { nodes.isEmpty }
}
