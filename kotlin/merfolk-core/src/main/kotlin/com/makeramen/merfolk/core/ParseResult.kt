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
 * Host-configurable limits. Going over one is an error diagnostic, never an exception.
 *
 * @property maxSourceLength longest source, in UTF-16 units. Longer sources are not parsed.
 * @property maxNodes most distinct nodes. The statement that would add one more is not applied and parsing stops.
 * @property maxEdges most edges, as Mermaid's `maxEdges`. The same rule as [maxNodes].
 * @property maxSubgraphDepth deepest cluster nesting: a top-level cluster is at depth 1. A `subgraph`
 *   line that would open a deeper one, or an `end` that would nest a cluster deeper (a subgraph can
 *   list another one by id), is not applied and parsing stops.
 * @property maxSubgraphs most distinct clusters. The `end` that would close one more is not applied and parsing stops.
 * @throws IllegalArgumentException if any limit is negative. Zero is allowed: nothing fits.
 */
public class Limits(
    public val maxSourceLength: Int = 50_000,
    public val maxNodes: Int = 2_000,
    public val maxEdges: Int = 500,
    public val maxSubgraphDepth: Int = 64,
    public val maxSubgraphs: Int = 1_000,
) {
    init {
        require(maxSourceLength >= 0) { "maxSourceLength must not be negative, was $maxSourceLength" }
        require(maxNodes >= 0) { "maxNodes must not be negative, was $maxNodes" }
        require(maxEdges >= 0) { "maxEdges must not be negative, was $maxEdges" }
        require(maxSubgraphDepth >= 0) { "maxSubgraphDepth must not be negative, was $maxSubgraphDepth" }
        require(maxSubgraphs >= 0) { "maxSubgraphs must not be negative, was $maxSubgraphs" }
    }

    override fun equals(other: Any?): Boolean =
        other is Limits && maxSourceLength == other.maxSourceLength && maxNodes == other.maxNodes &&
            maxEdges == other.maxEdges && maxSubgraphDepth == other.maxSubgraphDepth && maxSubgraphs == other.maxSubgraphs

    override fun hashCode(): Int {
        var result = maxSourceLength
        result = 31 * result + maxNodes
        result = 31 * result + maxEdges
        result = 31 * result + maxSubgraphDepth
        result = 31 * result + maxSubgraphs
        return result
    }

    override fun toString(): String =
        "Limits(maxSourceLength=$maxSourceLength, maxNodes=$maxNodes, maxEdges=$maxEdges, " +
            "maxSubgraphDepth=$maxSubgraphDepth, maxSubgraphs=$maxSubgraphs)"
}

/** What a statement turned out to be. */
@MerfolkPreview
public enum class StatementKind {
    /** The `flowchart` or `graph` line. */
    HEADER,

    /** Nodes and edges that are in the model. */
    GRAPH,

    /** A `subgraph` line, which opens a cluster. The cluster is in the model once its `end` is. */
    SUBGRAPH,

    /** The `end` that closes a `subgraph`. */
    END,

    /** A `direction` statement: inside a subgraph it sets the cluster's direction; outside, Mermaid ignores it. */
    DIRECTION,

    /** A `style`, `classDef`, `class` or `linkStyle` statement. */
    STYLE,

    /** A `click` statement: a link or a callback for a node. */
    CLICK,

    /** `accTitle` or `accDescr`: the diagram's accessibility label or description. */
    ACCESSIBILITY,

    /** Skipped in lenient mode because of a warning. */
    SKIPPED,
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
