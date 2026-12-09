package com.makeramen.merfolk.core

// Parse options and results: stable tier, except members marked @MerfolkPreview.
// Port changes line by line to ParseResult.swift.

/** How the parser treats problems. */
public enum class ParseMode {
    /**
     * Accept or reject as Mermaid 12.2.0 does: the first error stops parsing and the model is null.
     * Syntax merfolk does not support yet is an error too.
     */
    STRICT,

    /**
     * The default in views. A bad or unsupported statement becomes a warning and is skipped; the rest
     * is still parsed.
     */
    LENIENT,
}

/**
 * Host-configurable limits. Going over one is an error diagnostic, never an exception. Each family
 * counts its own things against the same limits:
 *
 * - [maxNodes]: a flowchart's nodes; a sequence diagram's participants and actors; a state diagram's
 *   states (start, end, fork, join, choice and composite states included); a class diagram's classes;
 *   an entity relationship diagram's entities; a pie chart's sections.
 * - [maxEdges]: a flowchart's edges (Mermaid's `maxEdges`); a state diagram's transitions; a class
 *   diagram's relations; an entity relationship diagram's relationships.
 * - [maxMessages]: a sequence diagram's messages and notes.
 * - [maxMembers]: a class diagram's attributes and methods, an entity relationship diagram's attributes.
 * - [maxSubgraphDepth] and [maxSubgraphs]: a flowchart's subgraphs; a sequence diagram's blocks
 *   (`loop`, `alt`, `opt`, `par`, `critical`, `break`, `rect`; a `box` counts towards [maxSubgraphs]
 *   only); a state diagram's composite states; a class diagram's namespaces.
 *
 * Mermaid has none of these but `maxEdges` (for flowcharts), so a strict-mode error at a limit is
 * one of the documented differences from Mermaid. [ParseContext.overLimit] reports them.
 *
 * @property maxSourceLength longest source, in UTF-16 units. Longer sources are not parsed.
 * @property maxNodes most distinct nodes. The statement that would add one more is not applied and parsing stops.
 * @property maxEdges most edges, as Mermaid's `maxEdges`. The same rule as [maxNodes].
 * @property maxSubgraphDepth deepest cluster nesting: a top-level cluster is at depth 1. A `subgraph`
 *   line that would open a deeper one, or an `end` that would nest a cluster deeper (a subgraph can
 *   list another one by id), is not applied and parsing stops. The layout takes groups 64 deep, so
 *   above 64 a flowchart, entity relationship or class diagram nested deeper parses but is too large
 *   to lay out (`MF3006`).
 * @property maxSubgraphs most distinct clusters. The `end` that would close one more is not applied and parsing stops.
 * @property maxMessages most messages and notes in a sequence diagram. The same rule as [maxNodes].
 * @property maxMembers most attributes and methods, in all, in a class or entity relationship
 *   diagram. The same rule as [maxNodes].
 * @throws IllegalArgumentException if any limit is negative. Zero is allowed: nothing fits.
 */
public class Limits(
    public val maxSourceLength: Int = 50_000,
    public val maxNodes: Int = 2_000,
    public val maxEdges: Int = 500,
    public val maxSubgraphDepth: Int = 64,
    public val maxSubgraphs: Int = 1_000,
    public val maxMessages: Int = 5_000,
    public val maxMembers: Int = 10_000,
) {
    init {
        require(maxSourceLength >= 0) { "maxSourceLength must not be negative, was $maxSourceLength" }
        require(maxNodes >= 0) { "maxNodes must not be negative, was $maxNodes" }
        require(maxEdges >= 0) { "maxEdges must not be negative, was $maxEdges" }
        require(maxSubgraphDepth >= 0) { "maxSubgraphDepth must not be negative, was $maxSubgraphDepth" }
        require(maxSubgraphs >= 0) { "maxSubgraphs must not be negative, was $maxSubgraphs" }
        require(maxMessages >= 0) { "maxMessages must not be negative, was $maxMessages" }
        require(maxMembers >= 0) { "maxMembers must not be negative, was $maxMembers" }
    }

    override fun equals(other: Any?): Boolean =
        other is Limits && maxSourceLength == other.maxSourceLength && maxNodes == other.maxNodes &&
            maxEdges == other.maxEdges && maxSubgraphDepth == other.maxSubgraphDepth && maxSubgraphs == other.maxSubgraphs &&
            maxMessages == other.maxMessages && maxMembers == other.maxMembers

    override fun hashCode(): Int {
        var result = maxSourceLength
        result = 31 * result + maxNodes
        result = 31 * result + maxEdges
        result = 31 * result + maxSubgraphDepth
        result = 31 * result + maxSubgraphs
        result = 31 * result + maxMessages
        result = 31 * result + maxMembers
        return result
    }

    override fun toString(): String =
        "Limits(maxSourceLength=$maxSourceLength, maxNodes=$maxNodes, maxEdges=$maxEdges, " +
            "maxSubgraphDepth=$maxSubgraphDepth, maxSubgraphs=$maxSubgraphs, maxMessages=$maxMessages, maxMembers=$maxMembers)"
}

/**
 * What a statement turned out to be. The kinds are shared by every family; each says which
 * statements of which family it covers. `model.json` writes them in lower case.
 */
@MerfolkPreview
public enum class StatementKind {
    /** The header line: `flowchart`, `graph`, `sequenceDiagram`, `stateDiagram-v2`, `classDiagram`, `erDiagram`, `pie` (with `showData`), `gantt`, `mindmap`, `timeline`. */
    HEADER,

    /**
     * Nodes and edges that are in the model: a flowchart's nodes, links and chains; a state diagram's
     * transitions; a class diagram's relations; an entity relationship diagram's relationships.
     */
    GRAPH,

    /**
     * A line that opens a block: a flowchart's `subgraph` (the cluster is in the model once its `end`
     * is); a sequence diagram's `box`, `loop`, `alt`, `opt`, `par`, `critical`, `break` and `rect`; a
     * state diagram's `state X {`; a class diagram's `namespace X {`; a Gantt chart's `section`, which
     * the next `section` ends; a timeline's `section`.
     */
    SUBGRAPH,

    /** The `end` or `}` that closes a block. */
    END,

    /** A `direction` statement: inside a subgraph it sets the cluster's direction; outside, Mermaid ignores it (flowcharts). */
    DIRECTION,

    /** A `style`, `classDef`, `class`, `cssClass` or `linkStyle` statement; a mindmap's `::icon(…)` and `:::class`. */
    STYLE,

    /**
     * A `click` statement: a link or a callback for a node; also a class diagram's `link` and
     * `callback`, and a sequence diagram's `link` and `links`.
     */
    CLICK,

    /** `accTitle` or `accDescr`: the diagram's accessibility label or description. */
    ACCESSIBILITY,

    /** Skipped in lenient mode because of a warning. */
    SKIPPED,

    /**
     * One thing declared without an edge: a sequence diagram's `participant`, `actor`, `create` and
     * `destroy`; a state diagram's `state "…" as id`, `id : description` and a lone state; a class
     * diagram's `class X`, a member line `X : +field` and a class body `class X { … }` (one statement
     * from `class` to `}`); an entity relationship diagram's entity and its `{ … }` attributes; a pie
     * chart's section `"label" : value`; a Gantt chart's task; a mindmap's node; a timeline's time
     * period and each of its events.
     */
    DECLARATION,

    /** A sequence diagram's message, such as `A->>B: text`. */
    MESSAGE,

    /** A note: `note left of A: text`, its multi-line `note … end note` form, `note for X "text"`. */
    NOTE,

    /** A divider inside a block: a sequence diagram's `else`, `and` and `option`; a state diagram's `--` between concurrent regions. */
    DIVIDER,

    /** A sequence diagram's `activate` or `deactivate`. */
    ACTIVATION,

    /** A `title` statement, drawn with the diagram (not the frontmatter `title`). */
    TITLE,

    /**
     * A statement that changes a diagram-wide setting, such as a sequence diagram's `autonumber`, or a
     * Gantt chart's `dateFormat`, `axisFormat`, `tickInterval`, `excludes`, `includes`, `todayMarker`,
     * `weekday`, `weekend`, `inclusiveEndDates` and `topAxis`.
     */
    SETTING,
}

/**
 * Where one statement is in the source, for re-rendering at statement boundaries while text streams in.
 *
 * [range] runs from the statement's first token through its separator (one `;` or newline).
 * A statement is [complete] when the source itself holds that separator. It is not complete when it
 * runs to the end of the input, or when lenient mode cut a broken statement at a line end (the newline
 * was inside a label, string or edge label, so Mermaid would not end the statement there).
 *
 * While streaming, render the source up to the end of the last statement before the first incomplete one.
 */
@MerfolkPreview
public class StatementSpan(
    public val range: SourceRange,
    public val kind: StatementKind,
    public val complete: Boolean,
) {
    override fun equals(other: Any?): Boolean =
        other is StatementSpan && range == other.range && kind == other.kind && complete == other.complete

    override fun hashCode(): Int {
        var result = range.hashCode()
        result = 31 * result + kind.hashCode()
        result = 31 * result + complete.hashCode()
        return result
    }

    override fun toString(): String = "StatementSpan($range, $kind, complete=$complete)"
}

/** The result of [Merfolk.parse]. */
public class ParseResult internal constructor(
    model: DiagramModel?,
    /** Every problem found, in source order. */
    public val diagnostics: List<Diagnostic>,
    statements: List<StatementSpan>,
    /**
     * True when more text on the source's last line, with no separator (no line break, `;` or `}`),
     * may complete a statement: a held word, an unclosed block, a statement the next token on its
     * line completes (block-beta's blocks, a state, a timeline's period), or a source that ends on a
     * blank line or a `{` (ParseContext.endsHeld). The streaming session then parses the next update
     * ([StreamingSession.isHeld]).
     */
    internal val held: Boolean = false,
) {
    /** The parsed diagram. Null when there is nothing to draw: strict mode found an error, or the source is not a flowchart. */
    @MerfolkPreview
    public val model: DiagramModel? = model

    /** Every statement found, in source order, including skipped ones. */
    @MerfolkPreview
    public val statements: List<StatementSpan> = statements

    /** True when some diagnostic is an error. */
    public val hasErrors: Boolean
        get() {
            for (d in diagnostics) {
                if (d.severity == Severity.ERROR) return true
            }
            return false
        }

    override fun toString(): String = "ParseResult(model=$model, diagnostics=$diagnostics, statements=$statements)"
}
