// Parse options and results: stable tier, except members under @_spi(Preview).
// Port changes line by line to ParseResult.kt.

/// How the parser treats problems.
public enum ParseMode: Hashable, Sendable {
    /// Accept or reject as Mermaid 12.2.0 does: the first error stops parsing and the model is nil.
    /// Syntax merfolk does not support yet is an error too.
    case strict

    /// The default in views. A bad or unsupported statement becomes a warning and is skipped; the rest
    /// is still parsed.
    case lenient
}

/// Host-configurable limits. Going over one is an error diagnostic, never a crash. Each family
/// counts its own things against the same limits:
///
/// - `maxNodes`: a flowchart's nodes; a sequence diagram's participants and actors; a state diagram's
///   states (start, end, fork, join, choice and composite states included); a class diagram's classes;
///   an entity relationship diagram's entities; a pie chart's sections.
/// - `maxEdges`: a flowchart's edges (Mermaid's `maxEdges`); a state diagram's transitions; a class
///   diagram's relations; an entity relationship diagram's relationships.
/// - `maxMessages`: a sequence diagram's messages and notes.
/// - `maxMembers`: a class diagram's attributes and methods, an entity relationship diagram's attributes.
/// - `maxSubgraphDepth` and `maxSubgraphs`: a flowchart's subgraphs; a sequence diagram's blocks
///   (`loop`, `alt`, `opt`, `par`, `critical`, `break`, `rect`; a `box` counts towards `maxSubgraphs`
///   only); a state diagram's composite states; a class diagram's namespaces.
///
/// Mermaid has none of these but `maxEdges` (for flowcharts), so a strict-mode error at a limit is
/// one of the documented differences from Mermaid. `ParseContext.overLimit` reports them.
public struct Limits: Hashable, Sendable, CustomStringConvertible {
    /// Longest source, in UTF-16 units. Longer sources are not parsed.
    public let maxSourceLength: Int
    /// Most distinct nodes. The statement that would add one more is not applied and parsing stops.
    public let maxNodes: Int
    /// Most edges, as Mermaid's `maxEdges`. The same rule as `maxNodes`.
    public let maxEdges: Int
    /// Deepest cluster nesting: a top-level cluster is at depth 1. A `subgraph` line that would open a
    /// deeper one, or an `end` that would nest a cluster deeper (a subgraph can list another one by id),
    /// is not applied and parsing stops. The layout takes groups 64 deep, so above 64 a flowchart,
    /// entity relationship or class diagram nested deeper parses but is too large to lay out (`MF3006`).
    public let maxSubgraphDepth: Int
    /// Most distinct clusters. The `end` that would close one more is not applied and parsing stops.
    public let maxSubgraphs: Int
    /// Most messages and notes in a sequence diagram. The same rule as `maxNodes`.
    public let maxMessages: Int
    /// Most attributes and methods, in all, in a class or entity relationship diagram. The same rule as `maxNodes`.
    public let maxMembers: Int

    /// The defaults. Cannot fail.
    public init() {
        maxSourceLength = 50_000
        maxNodes = 2_000
        maxEdges = 500
        maxSubgraphDepth = 64
        maxSubgraphs = 1_000
        maxMessages = 5_000
        maxMembers = 10_000
    }

    /// Throws ``InvalidLimits`` if any limit is negative, as Kotlin's constructor throws
    /// `IllegalArgumentException`. Zero is allowed: nothing fits.
    public init(
        maxSourceLength: Int = 50_000, maxNodes: Int = 2_000, maxEdges: Int = 500, maxSubgraphDepth: Int = 64,
        maxSubgraphs: Int = 1_000, maxMessages: Int = 5_000, maxMembers: Int = 10_000
    ) throws(InvalidLimits) {
        if maxSourceLength < 0 { throw InvalidLimits("maxSourceLength must not be negative, was \(maxSourceLength)") }
        if maxNodes < 0 { throw InvalidLimits("maxNodes must not be negative, was \(maxNodes)") }
        if maxEdges < 0 { throw InvalidLimits("maxEdges must not be negative, was \(maxEdges)") }
        if maxSubgraphDepth < 0 { throw InvalidLimits("maxSubgraphDepth must not be negative, was \(maxSubgraphDepth)") }
        if maxSubgraphs < 0 { throw InvalidLimits("maxSubgraphs must not be negative, was \(maxSubgraphs)") }
        if maxMessages < 0 { throw InvalidLimits("maxMessages must not be negative, was \(maxMessages)") }
        if maxMembers < 0 { throw InvalidLimits("maxMembers must not be negative, was \(maxMembers)") }
        self.maxSourceLength = maxSourceLength
        self.maxNodes = maxNodes
        self.maxEdges = maxEdges
        self.maxSubgraphDepth = maxSubgraphDepth
        self.maxSubgraphs = maxSubgraphs
        self.maxMessages = maxMessages
        self.maxMembers = maxMembers
    }

    public var description: String {
        "Limits(maxSourceLength=\(maxSourceLength), maxNodes=\(maxNodes), maxEdges=\(maxEdges), "
            + "maxSubgraphDepth=\(maxSubgraphDepth), maxSubgraphs=\(maxSubgraphs), maxMessages=\(maxMessages), maxMembers=\(maxMembers))"
    }
}

/// Why ``Limits`` rejected its values. `message` matches the Kotlin exception's message.
public struct InvalidLimits: Error, Hashable, Sendable, CustomStringConvertible {
    public let message: String

    init(_ message: String) {
        self.message = message
    }

    public var description: String { message }
}

/// What a statement turned out to be. The kinds are shared by every family; each says which
/// statements of which family it covers. `model.json` writes them in lower case.
@_spi(Preview)
public enum StatementKind: Hashable, Sendable {
    /// The header line: `flowchart`, `graph`, `sequenceDiagram`, `stateDiagram-v2`, `classDiagram`, `erDiagram`, `pie` (with `showData`), `gantt`, `mindmap`, `timeline`.
    case header

    /// Nodes and edges that are in the model: a flowchart's nodes, links and chains; a state diagram's
    /// transitions; a class diagram's relations; an entity relationship diagram's relationships.
    case graph

    /// A line that opens a block: a flowchart's `subgraph` (the cluster is in the model once its `end`
    /// is); a sequence diagram's `box`, `loop`, `alt`, `opt`, `par`, `critical`, `break` and `rect`; a
    /// state diagram's `state X {`; a class diagram's `namespace X {`; a Gantt chart's `section`, which
    /// the next `section` ends; a timeline's `section`.
    case subgraph

    /// The `end` or `}` that closes a block.
    case end

    /// A `direction` statement: inside a subgraph it sets the cluster's direction; outside, Mermaid ignores it (flowcharts).
    case direction

    /// A `style`, `classDef`, `class`, `cssClass` or `linkStyle` statement; a mindmap's `::icon(…)` and `:::class`.
    case style

    /// A `click` statement: a link or a callback for a node; also a class diagram's `link` and
    /// `callback`, and a sequence diagram's `link` and `links`.
    case click

    /// `accTitle` or `accDescr`: the diagram's accessibility label or description.
    case accessibility

    /// Skipped in lenient mode because of a warning.
    case skipped

    /// One thing declared without an edge: a sequence diagram's `participant`, `actor`, `create` and
    /// `destroy`; a state diagram's `state "…" as id`, `id : description` and a lone state; a class
    /// diagram's `class X`, a member line `X : +field` and a class body `class X { … }` (one statement
    /// from `class` to `}`); an entity relationship diagram's entity and its `{ … }` attributes; a pie
    /// chart's section `"label" : value`; a Gantt chart's task; a mindmap's node; a timeline's time
    /// period and each of its events.
    case declaration

    /// A sequence diagram's message, such as `A->>B: text`.
    case message

    /// A note: `note left of A: text`, its multi-line `note … end note` form, `note for X "text"`.
    case note

    /// A divider inside a block: a sequence diagram's `else`, `and` and `option`; a state diagram's `--` between concurrent regions.
    case divider

    /// A sequence diagram's `activate` or `deactivate`.
    case activation

    /// A `title` statement, drawn with the diagram (not the frontmatter `title`).
    case title

    /// A statement that changes a diagram-wide setting, such as a sequence diagram's `autonumber`, or a
    /// Gantt chart's `dateFormat`, `axisFormat`, `tickInterval`, `excludes`, `includes`, `todayMarker`,
    /// `weekday`, `weekend`, `inclusiveEndDates` and `topAxis`.
    case setting
}

/// Where one statement is in the source, for re-rendering at statement boundaries while text streams in.
///
/// `range` runs from the statement's first token through its separator (one `;` or newline).
/// A statement is `complete` when the source itself holds that separator. It is not complete when it
/// runs to the end of the input, or when lenient mode cut a broken statement at a line end (the newline
/// was inside a label, string or edge label, so Mermaid would not end the statement there).
///
/// While streaming, render the source up to the end of the last statement before the first incomplete one.
@_spi(Preview)
public struct StatementSpan: Hashable, Sendable, CustomStringConvertible {
    public let range: SourceRange
    public let kind: StatementKind
    public let complete: Bool

    public init(range: SourceRange, kind: StatementKind, complete: Bool) {
        self.range = range
        self.kind = kind
        self.complete = complete
    }

    public var description: String { "StatementSpan(\(range), \(kind), complete=\(complete))" }
}

/// The result of ``Merfolk/parse(_:mode:)``.
public struct ParseResult: Sendable, CustomStringConvertible {
    /// The parsed diagram. Nil when there is nothing to draw: strict mode found an error, or the source is not a flowchart.
    @_spi(Preview)
    public let model: DiagramModel?

    /// Every problem found, in source order.
    public let diagnostics: [Diagnostic]

    /// Every statement found, in source order, including skipped ones.
    @_spi(Preview)
    public let statements: [StatementSpan]

    /// True when more text on the source's last line, with no separator (no line break, `;` or `}`),
    /// may complete a statement: a held word, an unclosed block, a statement the next token on its
    /// line completes (block-beta's blocks, a state, a timeline's period), or a source that ends on a
    /// blank line or a `{` (`ParseContext.endsHeld`). The streaming session then parses the next update
    /// (`StreamingSession.isHeld`).
    let held: Bool

    init(model: DiagramModel?, diagnostics: [Diagnostic], statements: [StatementSpan], held: Bool = false) {
        self.model = model
        self.diagnostics = diagnostics
        self.statements = statements
        self.held = held
    }

    /// True when some diagnostic is an error.
    public var hasErrors: Bool {
        for d in diagnostics where d.severity == .error {
            return true
        }
        return false
    }

    public var description: String {
        "ParseResult(model=\(model.map { "\($0)" } ?? "nil"), diagnostics=\(diagnostics), statements=\(statements))"
    }
}
