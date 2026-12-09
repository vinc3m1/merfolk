// What a diagram is and what its elements are, for hosts and screen readers: stable tier. Open
// values, so a new family or a new kind of element is a new constant, never a breaking change. Port
// changes line by line to DiagramType.kt.

/// The type of a diagram, such as ``flowchart`` or ``pie``: the model's `type` in the conformance
/// fixtures' `model.json`. An open value: merfolk adds types as it adds families, so compare with the
/// constants and keep a default branch for names this version does not know. Names compare by UTF-16
/// code units, as Kotlin compares them.
public struct DiagramType: Hashable, Sendable, CustomStringConvertible {
    /// The type's name, as in `model.json`: `flowchart`, `sequence`, `pie`, …
    public let name: String

    public init(_ name: String) {
        self.name = name
    }

    /// What the type is called in English, capitalised (`Pie chart`); `Diagram` for a name merfolk does not know.
    public var displayName: String { Families.of(self)?.displayName ?? "Diagram" }

    public var description: String { name }

    public static func == (lhs: DiagramType, rhs: DiagramType) -> Bool { lhs.name.utf16.elementsEqual(rhs.name.utf16) }

    public func hash(into hasher: inout Hasher) {
        for unit in name.utf16 { hasher.combine(unit) }
    }

    public static let flowchart = DiagramType("flowchart")
    public static let sequence = DiagramType("sequence")
    public static let state = DiagramType("state")
    public static let classDiagram = DiagramType("class")
    public static let er = DiagramType("er")
    public static let pie = DiagramType("pie")
    public static let gantt = DiagramType("gantt")
    public static let mindmap = DiagramType("mindmap")
    public static let timeline = DiagramType("timeline")
    public static let gitGraph = DiagramType("gitGraph")
    public static let journey = DiagramType("journey")
    public static let quadrant = DiagramType("quadrant")
    public static let xyChart = DiagramType("xychart")
    public static let radar = DiagramType("radar")
    public static let sankey = DiagramType("sankey")
    public static let block = DiagramType("block")
    public static let packet = DiagramType("packet")
    public static let architecture = DiagramType("architecture")
    public static let kanban = DiagramType("kanban")
    public static let requirement = DiagramType("requirement")
    public static let c4 = DiagramType("c4")
    public static let info = DiagramType("info")
    public static let ishikawa = DiagramType("ishikawa")
    public static let eventModeling = DiagramType("eventmodeling")
    public static let treemap = DiagramType("treemap")
}

extension DiagramModel {
    /// The type of this diagram.
    public var diagramType: DiagramType {
        // Never the empty name: every model is a family's.
        Families.of(self)?.diagramType ?? DiagramType("")
    }
}

/// What an element is in its diagram, such as ``slice`` in a pie chart or ``message`` in a sequence
/// diagram: mostly the first part of its id (`message:3` is a message), named for the family where the
/// id says only `node`, `edge` or `cluster` (a pie chart's `node:Dogs` is a slice). An open value:
/// merfolk adds roles as it adds families and elements, so keep a default branch. Names compare by
/// UTF-16 code units, as Kotlin compares them.
public struct ElementRole: Hashable, Sendable, CustomStringConvertible {
    /// The role's name: `node`, `slice`, `message`, …
    public let name: String

    public init(_ name: String) {
        self.name = name
    }

    /// What one element of this role is called in English, for a screen reader's role description:
    /// `connection` for an edge, `group` for a subgraph, `composite state`, `relationship` for a C4
    /// `rel`; the `name` itself for a role merfolk does not know.
    public var displayName: String {
        switch Array(name.utf16) {
        case Array("edge".utf16): "connection"
        case Array("subgraph".utf16): "group"
        case Array("compositeState".utf16): "composite state"
        case Array("rel".utf16): "relationship"
        default: name
        }
    }

    public var description: String { name }

    public static func == (lhs: ElementRole, rhs: ElementRole) -> Bool { lhs.name.utf16.elementsEqual(rhs.name.utf16) }

    public func hash(into hasher: inout Hasher) {
        for unit in name.utf16 { hasher.combine(unit) }
    }

    // Flowcharts, and the generic ones.
    public static let node = ElementRole("node")
    public static let edge = ElementRole("edge")
    public static let subgraph = ElementRole("subgraph")

    // Sequence diagrams.
    public static let participant = ElementRole("participant")
    public static let message = ElementRole("message")
    public static let note = ElementRole("note")
    public static let block = ElementRole("block")
    public static let box = ElementRole("box")

    // State diagrams.
    public static let state = ElementRole("state")
    public static let transition = ElementRole("transition")
    public static let compositeState = ElementRole("compositeState")

    // Class diagrams (with `note`).
    public static let `class` = ElementRole("class")
    public static let interface = ElementRole("interface")
    public static let relation = ElementRole("relation")
    public static let namespace = ElementRole("namespace")
    public static let link = ElementRole("link")

    // Entity relationship, requirement and C4 diagrams.
    public static let entity = ElementRole("entity")
    public static let relationship = ElementRole("relationship")
    public static let requirement = ElementRole("requirement")
    public static let element = ElementRole("element")
    public static let boundary = ElementRole("boundary")
    public static let rel = ElementRole("rel")

    // Charts.
    public static let slice = ElementRole("slice")
    public static let task = ElementRole("task")
    public static let section = ElementRole("section")
    public static let period = ElementRole("period")
    public static let event = ElementRole("event")
    public static let actor = ElementRole("actor")
    public static let quadrant = ElementRole("quadrant")
    public static let point = ElementRole("point")
    public static let axis = ElementRole("axis")
    public static let value = ElementRole("value")
    public static let line = ElementRole("line")
    public static let curve = ElementRole("curve")
    public static let field = ElementRole("field")

    // Git graphs, architecture diagrams, kanban boards.
    public static let commit = ElementRole("commit")
    public static let branch = ElementRole("branch")
    public static let service = ElementRole("service")
    public static let group = ElementRole("group")
    public static let column = ElementRole("column")
    public static let card = ElementRole("card")

    // Ishikawa diagrams.
    public static let effect = ElementRole("effect")
    public static let cause = ElementRole("cause")

    // Event modeling diagrams.
    public static let frame = ElementRole("frame")
    public static let swimlane = ElementRole("swimlane")

    /// The role of the element `id` of `kind` in a diagram of `type`: the id's first part, or the
    /// family's name for a generic `node`, `edge` or `cluster` id. For the views.
    package static func of(_ type: DiagramType, _ kind: ElementKind, _ id: String) -> ElementRole {
        let units = Array(id.utf16)
        var end = 0
        while end < units.count && units[end] != 0x3A { end += 1 }
        let prefix = Array(units.prefix(end))
        switch prefix {
        case Array("node".utf16): return Families.of(type)?.nodeRole ?? .node
        case Array("edge".utf16): return Families.of(type)?.edgeRole ?? .edge
        case Array("cluster".utf16): return Families.of(type)?.clusterRole ?? .subgraph
        // An XY chart's bars and line points are its values; a line series is drawn as one path.
        case Array("plot".utf16): return kind == .edge ? .line : .value
        default: return ElementRole(String(decoding: prefix, as: UTF16.self))
        }
    }
}

/// What a screen reader says for a whole diagram when its source has no `accTitle` or `title`: its
/// `type` and how many of its main elements it has, such as `Pie chart, 3 slices` or `Sequence
/// diagram, 2 participants, 4 messages`. ``text`` is the English; a host that shows its own words
/// builds them from `type` and `counts`.
public struct DiagramSummary: Hashable, Sendable, CustomStringConvertible {
    public let type: DiagramType
    /// The family's main roles in a fixed order, each with how many there are; none with a count of 0.
    public let counts: [Count]

    public init(type: DiagramType, counts: [Count]) {
        self.type = type
        self.counts = counts
    }

    /// How many elements of `role` the diagram has, never 0, with the English words for it.
    public struct Count: Hashable, Sendable, CustomStringConvertible {
        public let role: ElementRole
        public let count: Int
        public let singular: String
        public let plural: String

        public init(role: ElementRole, count: Int, singular: String, plural: String) {
            self.role = role
            self.count = count
            self.singular = singular
            self.plural = plural
        }

        /// `1 slice`, `3 slices`.
        public var text: String { "\(count) " + (count == 1 ? singular : plural) }

        public var description: String { text }

        public static func == (lhs: Count, rhs: Count) -> Bool { lhs.role == rhs.role && lhs.count == rhs.count }

        public func hash(into hasher: inout Hasher) {
            hasher.combine(role)
            hasher.combine(count)
        }
    }

    /// `Pie chart, 3 slices`: the type's ``DiagramType/displayName``, then each count.
    public var text: String {
        var out = type.displayName
        for c in counts { out += ", " + c.text }
        return out
    }

    public var description: String { text }

    /// The summary of `scene`, a diagram of `type`: the elements of each of the family's main roles
    /// counted. For the views.
    package static func of(_ type: DiagramType, _ scene: Scene) -> DiagramSummary {
        let nouns = nouns(type)
        var tally = Array(repeating: 0, count: nouns.count)
        for e in scene.elements {
            let role = ElementRole.of(type, e.kind, e.id)
            for i in nouns.indices where nouns[i].role == role {
                tally[i] += 1
                break
            }
        }
        var counts: [Count] = []
        for i in nouns.indices where tally[i] > 0 {
            counts.append(Count(role: nouns[i].role, count: tally[i], singular: nouns[i].singular, plural: nouns[i].plural))
        }
        return DiagramSummary(type: type, counts: counts)
    }

    /// The roles a summary counts for `type`, in order, with their English words: a flowchart's for a type merfolk does not know.
    private static func nouns(_ type: DiagramType) -> [SummaryNoun] { Families.of(type)?.summaryNouns ?? FlowchartFamily.summaryNouns }
}

/// One of the roles a `DiagramSummary` counts (`DiagramFamily.summaryNouns`), with its English words.
struct SummaryNoun: Sendable {
    let role: ElementRole
    let singular: String
    let plural: String

    init(_ role: ElementRole, _ singular: String, _ plural: String) {
        self.role = role
        self.singular = singular
        self.plural = plural
    }
}
