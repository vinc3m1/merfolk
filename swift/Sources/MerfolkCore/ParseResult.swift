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

/// Host-configurable limits. Going over one is an error diagnostic, never a crash.
public struct Limits: Hashable, Sendable, CustomStringConvertible {
    /// Longest source, in UTF-16 units. Longer sources are not parsed.
    public let maxSourceLength: Int
    /// Most distinct nodes. The statement that would add one more is not applied and parsing stops.
    public let maxNodes: Int
    /// Most edges, as Mermaid's `maxEdges`. The same rule as `maxNodes`.
    public let maxEdges: Int
    /// Deepest cluster nesting: a top-level cluster is at depth 1. A `subgraph` line that would open a
    /// deeper one, or an `end` that would nest a cluster deeper (a subgraph can list another one by id),
    /// is not applied and parsing stops.
    public let maxSubgraphDepth: Int
    /// Most distinct clusters. The `end` that would close one more is not applied and parsing stops.
    public let maxSubgraphs: Int

    /// The defaults. Cannot fail.
    public init() {
        maxSourceLength = 50_000
        maxNodes = 2_000
        maxEdges = 500
        maxSubgraphDepth = 64
        maxSubgraphs = 1_000
    }

    /// Throws ``InvalidLimits`` if any limit is negative, as Kotlin's constructor throws
    /// `IllegalArgumentException`. Zero is allowed: nothing fits.
    public init(
        maxSourceLength: Int = 50_000, maxNodes: Int = 2_000, maxEdges: Int = 500, maxSubgraphDepth: Int = 64,
        maxSubgraphs: Int = 1_000
    ) throws(InvalidLimits) {
        if maxSourceLength < 0 { throw InvalidLimits("maxSourceLength must not be negative, was \(maxSourceLength)") }
        if maxNodes < 0 { throw InvalidLimits("maxNodes must not be negative, was \(maxNodes)") }
        if maxEdges < 0 { throw InvalidLimits("maxEdges must not be negative, was \(maxEdges)") }
        if maxSubgraphDepth < 0 { throw InvalidLimits("maxSubgraphDepth must not be negative, was \(maxSubgraphDepth)") }
        if maxSubgraphs < 0 { throw InvalidLimits("maxSubgraphs must not be negative, was \(maxSubgraphs)") }
        self.maxSourceLength = maxSourceLength
        self.maxNodes = maxNodes
        self.maxEdges = maxEdges
        self.maxSubgraphDepth = maxSubgraphDepth
        self.maxSubgraphs = maxSubgraphs
    }

    public var description: String {
        "Limits(maxSourceLength=\(maxSourceLength), maxNodes=\(maxNodes), maxEdges=\(maxEdges), "
            + "maxSubgraphDepth=\(maxSubgraphDepth), maxSubgraphs=\(maxSubgraphs))"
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

/// What a statement turned out to be.
@_spi(Preview)
public enum StatementKind: Hashable, Sendable {
    /// The `flowchart` or `graph` line.
    case header

    /// Nodes and edges that are in the model.
    case graph

    /// A `subgraph` line, which opens a cluster. The cluster is in the model once its `end` is.
    case subgraph

    /// The `end` that closes a `subgraph`.
    case end

    /// A `direction` statement: inside a subgraph it sets the cluster's direction; outside, Mermaid ignores it.
    case direction

    /// A `style`, `classDef`, `class` or `linkStyle` statement.
    case style

    /// A `click` statement: a link or a callback for a node.
    case click

    /// `accTitle` or `accDescr`: the diagram's accessibility label or description.
    case accessibility

    /// Skipped in lenient mode because of a warning.
    case skipped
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

    init(model: DiagramModel?, diagnostics: [Diagnostic], statements: [StatementSpan]) {
        self.model = model
        self.diagnostics = diagnostics
        self.statements = statements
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
