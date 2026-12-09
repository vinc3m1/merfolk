// Whether a view adapts a diagram's layout to its width, and what the adaptive layout changed: stable
// tier. Open values, so a new adaptation or a new kind of change is a new constant, never a breaking
// change. Port changes line by line to MermaidAdaptation.kt.

/// Whether a view lays a diagram out for the width it has (the adaptive planner's first tier: layout
/// strategy doc, section 4.2).
///
/// An open value, not an enum: a later version may add adaptations, so a `switch` over it keeps a
/// `default` branch. Hosts use the constants; equal by ``id``.
public struct MermaidAdaptation: Hashable, Sendable, CustomStringConvertible {
    /// The adaptation's name: `adaptive`, `asAuthored` or `transcript`.
    public let id: String

    private init(_ id: String) {
        self.id = id
    }

    public var description: String { id }

    /// Fits the view's width at readable size, and only as far as needed: Pele's tighter spacing,
    /// long labels wrapped narrower, and a left-to-right (or right-to-left) flowchart drawn top to
    /// bottom (or bottom to top) when that is what makes it fit; a sequence diagram without its
    /// bottom row of participants (the top row stays in sight while it scrolls), wrapped and packed
    /// closer; a Gantt chart on a phone with its task names in a column that stays in sight while the
    /// timeline scrolls sideways. Node and edge sets, labels, shapes, subgraphs and the directions
    /// written inside them never change. The default.
    public static let adaptive = MermaidAdaptation("adaptive")

    /// As the source asks, at any width: a wide diagram pans (``MermaidFit/readable``) or shrinks
    /// (``MermaidFit/width``).
    public static let asAuthored = MermaidAdaptation("asAuthored")

    /// A sequence diagram as a transcript: its participants, then one row per message (`Alice → Bob:
    /// Hello`), notes in place and blocks as indented sections, wrapped to the view's width. Other
    /// diagrams are drawn as with ``adaptive``.
    public static let transcript = MermaidAdaptation("transcript")
}

/// One change the adaptive layout made to fit a view's width, in a diagram's `adaptations`: an open
/// value, so a later planner tier adds kinds without breaking hosts (keep a `default` branch). The raw
/// value is the core's name for it, as in the conformance fixtures' adaptation reports.
public struct MermaidAdaptationKind: Hashable, Sendable, RawRepresentable, CustomStringConvertible {
    public let rawValue: String

    public init(rawValue: String) {
        self.rawValue = rawValue
    }

    public var description: String { rawValue }

    /// Pele's tighter spacing: nodes and ranks closer together, subgraphs padded less.
    public static let compactSpacing = MermaidAdaptationKind(rawValue: "compactSpacing")
    /// Long node and edge labels wrapped onto more, narrower lines.
    public static let wrapLabels = MermaidAdaptationKind(rawValue: "wrapLabels")
    /// Nodes narrower than Mermaid's 120-point minimum, down to the wrap width.
    public static let narrowNodes = MermaidAdaptationKind(rawValue: "narrowNodes")
    /// A left-to-right flowchart drawn top to bottom, or right-to-left bottom to top.
    public static let flipDirection = MermaidAdaptationKind(rawValue: "flipDirection")
    /// A sequence diagram without its bottom row of participants: the top row stays in sight instead.
    public static let hideFooter = MermaidAdaptationKind(rawValue: "hideFooter")
    /// A pie chart's legend below the pie instead of beside it; a radar chart's legend below the chart.
    public static let legendBelow = MermaidAdaptationKind(rawValue: "legendBelow")
    /// A Gantt chart's task names in a column that stays in sight while its timeline, wider than the
    /// view, scrolls sideways.
    public static let pinnedColumn = MermaidAdaptationKind(rawValue: "pinnedColumn")
    /// A user journey's tasks stacked as cards down the width, each with its face and people.
    public static let stackTasks = MermaidAdaptationKind(rawValue: "stackTasks")
    /// A chart drawn as wide as the view: a quadrant chart with its plot square and its labels wrapped, an
    /// XY chart with crowded x-axis labels turned, a radar chart with its radius fitted to its labels, a
    /// Sankey diagram with its labels wrapped between the columns, an info diagram on the half of its canvas
    /// that holds its text, a treemap taller so its tiles keep their size.
    public static let fitChart = MermaidAdaptationKind(rawValue: "fitChart")
    /// A block diagram's grids laid out fewer columns wide, down to one, so its blocks stack down the view.
    public static let reflowColumns = MermaidAdaptationKind(rawValue: "reflowColumns")
    /// A packet diagram's fields in rows of fewer bits, so the rows fit the view.
    public static let splitRows = MermaidAdaptationKind(rawValue: "splitRows")
    /// An architecture diagram's grid turned across its diagonal, so a row of services runs down.
    public static let turnGrid = MermaidAdaptationKind(rawValue: "turnGrid")
    /// A kanban board's columns folded into rows as wide as the view: on a phone, one column after another.
    public static let stackColumns = MermaidAdaptationKind(rawValue: "stackColumns")
    /// A C4 diagram's elements wrapped into rows as wide as the view, its boundaries one to a row with tighter margins.
    public static let wrapRows = MermaidAdaptationKind(rawValue: "wrapRows")

    /// Every kind this version knows, in the order the planner tries them.
    public static let known: [MermaidAdaptationKind] = [
        .compactSpacing,
        .wrapLabels,
        .narrowNodes,
        .flipDirection,
        .hideFooter,
        .legendBelow,
        .pinnedColumn,
        .stackTasks,
        .fitChart,
        .reflowColumns,
        .splitRows,
        .turnGrid,
        .stackColumns,
        .wrapRows,
    ]
}
