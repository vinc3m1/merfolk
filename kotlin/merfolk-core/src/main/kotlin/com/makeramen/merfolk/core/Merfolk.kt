package com.makeramen.merfolk.core

// The entry point: stable tier. Port changes line by line to Merfolk.swift.

/**
 * The merfolk entry point. Holds the limits (and, later, the scene cache). Safe to share between threads.
 */
public class Merfolk(public val limits: Limits = Limits()) {
    /**
     * Parses [source]. Never throws: every problem, including a bug in merfolk, comes back as a diagnostic.
     *
     * [control] can stop the parse (cancelled or over its work budget); the result then has no model
     * and one `MF3004` or `MF3005` error.
     */
    public fun parse(source: String, mode: ParseMode = ParseMode.LENIENT, control: Control? = null): ParseResult {
        try {
            return FlowParser(source, mode, limits, control ?: Control()).parse()
        } catch (e: Exception) {
            return internalError(e.toString())
        } catch (e: StackOverflowError) {
            return internalError("stack overflow")
        }
    }

    /**
     * A cheap guess at the drawn size of [source] in points, at most [width] wide, before any text is
     * measured: from the lenient parse only (node and edge counts and the direction). Deterministic.
     * Views use it for placeholders, so list rows do not jump. See [EstimatedSize].
     */
    public fun estimatedSize(source: String, width: Double = Double.POSITIVE_INFINITY): EstimatedSize =
        EstimatedSize.of(parse(source).model).fitted(width)

    /**
     * Measures, lays out and builds the scene for [model]: one render's stages 3 to 5 (native
     * architecture doc, section 3). Never throws: a failure comes back as an internal-error diagnostic.
     * [control] can stop it at any check (an `MF3004` or `MF3005` error, and no scene). A diagram too
     * large to lay out is an `MF3006` error, before anything is measured.
     *
     * Clusters are not drawn yet: a model with clusters is laid out as its nodes and the edges between
     * nodes alone, and the scene comes with one `MF2007` info diagnostic. The milestone 2 layout
     * replaces this.
     */
    @MerfolkInternal
    public fun scene(
        model: DiagramModel,
        measurer: TextMeasurer,
        theme: Theme = Theme.NEO_LITE,
        control: Control? = null,
    ): SceneResult {
        val c = control ?: Control()
        try {
            val full = model as FlowchartModel
            val flowchart = withoutClusters(full)
            val notes = if (flowchart === full) emptyList() else listOf(clustersNotDrawn(full, flowchart))
            val outcome = Planner(theme).run(flowchart, measurer, c)
            if (c.stopReason != null) return SceneResult(null, listOf(stopDiagnostic(c)))
            val planned = outcome.planned
            if (planned == null) {
                val tooLarge = outcome.tooLarge
                if (tooLarge != null) return SceneResult(null, listOf(tooLargeDiagnostic(flowchart, tooLarge)))
                return SceneResult(null, listOf(internalErrorDiagnostic(outcome.error ?: "layout failed")))
            }
            val scene = SceneBuilder.build(planned, theme, c)
            if (c.stopReason != null) return SceneResult(null, listOf(stopDiagnostic(c)))
            return SceneResult(scene, notes)
        } catch (e: Exception) {
            return SceneResult(null, listOf(internalErrorDiagnostic(e.toString())))
        } catch (e: StackOverflowError) {
            return SceneResult(null, listOf(internalErrorDiagnostic("stack overflow")))
        }
    }

    private fun internalError(detail: String): ParseResult = ParseResult(null, listOf(internalErrorDiagnostic(detail)), emptyList())

    internal companion object {
        private val NO_RANGE = SourceRange(0, 0, 1, 1, 1, 1)

        fun internalErrorDiagnostic(detail: String): Diagnostic =
            Diagnostic(DiagnosticCode.INTERNAL_ERROR, Severity.ERROR, "Internal error in merfolk: $detail", NO_RANGE)

        /** `MF3006`: [model] needs more nodes plus bend points than the layout allows. Covers the whole diagram. */
        fun tooLargeDiagnostic(model: FlowchartModel, tooLarge: TooLarge): Diagnostic = Diagnostic(
            DiagnosticCode.TOO_LARGE_TO_LAY_OUT, Severity.ERROR,
            "The diagram needs ${tooLarge.layerNodes} nodes and bend points to lay out; the limit is ${tooLarge.limit}",
            diagramRange(model),
        )

        /**
         * [model] as the milestone 1 layout can draw it: no clusters, and no edges to or from one. The
         * same object when it has no clusters. Nodes keep their `parent`; the layout does not read it.
         */
        fun withoutClusters(model: FlowchartModel): FlowchartModel {
            if (model.clusters.isEmpty()) return model
            val clusterIds = HashSet<String>()
            for (cluster in model.clusters) clusterIds.add(cluster.id)
            val edges = ArrayList<FlowEdge>(model.edges.size)
            for (edge in model.edges) {
                if (edge.from !in clusterIds && edge.to !in clusterIds) edges.add(edge)
            }
            return FlowchartModel(model.direction, model.nodes, edges, emptyList())
        }

        /** `MF2007`: what [withoutClusters] left out of [full] to get [drawn]. At the first cluster. */
        fun clustersNotDrawn(full: FlowchartModel, drawn: FlowchartModel): Diagnostic = Diagnostic(
            DiagnosticCode.SUBGRAPHS_NOT_DRAWN, Severity.INFO,
            "Subgraphs are not drawn yet; left out: ${full.clusters.size} subgraphs, ${full.edges.size - drawn.edges.size} edges to or from them",
            full.clusters[0].range,
        )

        /** From the start of the earliest node or edge range to the end of the latest one. */
        fun diagramRange(model: FlowchartModel): SourceRange {
            var first: SourceRange? = null
            var last: SourceRange? = null
            fun add(r: SourceRange) {
                val f = first
                if (f == null || r.start < f.start) first = r
                val l = last
                if (l == null || r.end > l.end) last = r
            }
            for (node in model.nodes) add(node.range)
            for (edge in model.edges) add(edge.range)
            val f = first ?: return NO_RANGE
            val l = last ?: return NO_RANGE
            return SourceRange(f.start, l.end, f.startLine, f.startColumn, l.endLine, l.endColumn)
        }

        /** The error for a [control] that stopped work. */
        fun stopDiagnostic(control: Control): Diagnostic = when (control.stopReason) {
            StopReason.WORK_BUDGET -> Diagnostic(
                DiagnosticCode.WORK_BUDGET_EXCEEDED, Severity.ERROR,
                "Stopped after using the work budget of ${control.workBudget} units", NO_RANGE,
            )
            else -> Diagnostic(DiagnosticCode.CANCELLED, Severity.ERROR, "Cancelled by the host", NO_RANGE)
        }
    }
}

/** The result of [Merfolk.scene]: a scene, or the diagnostics that explain why there is none. */
@MerfolkInternal
public class SceneResult(public val scene: Scene?, public val diagnostics: List<Diagnostic>)
