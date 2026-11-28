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
            return Families.parse(source, mode, limits, control ?: Control())
        } catch (e: Exception) {
            return internalError(e.toString())
        } catch (e: StackOverflowError) {
            return internalError("stack overflow")
        }
    }

    /**
     * A cheap guess at the drawn size of [source] in points, at most [width] wide, before any text is
     * measured: from the lenient parse only (counts and the direction, by family). Deterministic.
     * Views use it for placeholders, so list rows do not jump. A bounded [width] is planned for as the
     * views do by default, for its width class and readable at 11 points: a diagram too wide for it
     * is guessed with tight spacing, and turned to run down when that makes it fit (see
     * [EstimatedSize]). The guess is then scaled down to [width], never up.
     */
    public fun estimatedSize(source: String, width: Double = Double.POSITIVE_INFINITY): EstimatedSize =
        EstimatedSize.of(parse(source).model, Viewport(WidthClass.of(width)), LayoutPolicy.ADAPTIVE).fitted(width)

    /**
     * Measures, lays out and builds the scene for [model]: one render's stages 3 to 5 (native
     * architecture doc, section 3). Never throws: a failure comes back as an internal-error diagnostic.
     * [control] can stop it at any check (an `MF3004` or `MF3005` error, and no scene). A diagram too
     * large to lay out is an `MF3006` error, before anything is measured.
     *
     * [policy] [LayoutPolicy.ADAPTIVE] fits the diagram to [viewport] (tier 1 of the planner); the
     * scene's report says what changed and holds the decision to pass back as [prior] next time.
     *
     * [now] is the host's clock for a Gantt chart: its local wall-clock time, in milliseconds since
     * 1970-01-01T00:00 in the host's time zone (the instant plus the zone's offset). The core never
     * reads a clock: with null, the chart has no today line, and what Mermaid takes from today (a task
     * after an id that does not exist, date fields a `dateFormat` leaves out) is 1970-01-01.
     */
    @MerfolkInternal
    public fun scene(
        model: DiagramModel,
        measurer: TextMeasurer,
        theme: Theme = Theme.NEO_LITE,
        control: Control? = null,
        viewport: Viewport = Viewport.UNBOUNDED,
        policy: LayoutPolicy = LayoutPolicy.AS_AUTHORED,
        prior: AdaptationDecision? = null,
        now: Double? = null,
    ): SceneResult {
        val c = control ?: Control()
        try {
            return Families.scene(model, measurer, theme, c, viewport, policy, prior, now)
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

        /** `MF3006`: [model] has more nodes, clusters and edges than the layout takes. Covers the whole diagram. */
        fun tooLargeDiagnostic(model: FlowchartModel, tooLarge: TooLarge): Diagnostic = Diagnostic(
            DiagnosticCode.TOO_LARGE_TO_LAY_OUT, Severity.ERROR,
            "The diagram has ${tooLarge.items} nodes, subgraphs and edges to lay out; the limit is ${tooLarge.limit}",
            diagramRange(model),
        )

        /**
         * `MF3006` for a diagram whose text measures, or whose layout would be, larger than the layout
         * takes (a size or a position past [LayoutValidation.MAX_SIZE] points), over [range].
         */
        fun tooLargeToLayOutDiagnostic(range: SourceRange = NO_RANGE): Diagnostic = Diagnostic(
            DiagnosticCode.TOO_LARGE_TO_LAY_OUT, Severity.ERROR,
            "The diagram is too large to lay out: a label or a size in it is more than 1,000,000 points", range,
        )

        /**
         * The error for a layout that failed with [error]: `MF3006` over [range] when its input was only
         * too large ([LayoutValidation.isTooLarge]), else an internal error.
         */
        fun layoutFailedDiagnostic(error: String?, range: SourceRange = NO_RANGE): Diagnostic =
            if (LayoutValidation.isTooLarge(error)) tooLargeToLayOutDiagnostic(range) else internalErrorDiagnostic(error ?: "layout failed")

        /** From the start of the earliest node, edge or cluster range to the end of the latest one. */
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
            for (cluster in model.clusters) add(cluster.range)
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
