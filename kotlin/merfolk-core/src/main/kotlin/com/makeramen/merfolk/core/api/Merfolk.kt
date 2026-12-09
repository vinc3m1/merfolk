package com.makeramen.merfolk.core

import com.makeramen.merfolk.core.layout.pele.PeleLayout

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

    /**
     * What the phone will do with [source], in one call: its [Verdict] (draws, draws with warnings, or
     * fails, as the views decide it), whether the strict parse accepts it (as Mermaid
     * [MERMAID_VERSION] does, on the corpus), Mermaid's diagram type id, and every diagnostic with the
     * phase it came from and a fix hint for the common mistakes. Never throws.
     *
     * It runs the strict parse, the lenient parse the views run, the views' rule, and the layout with
     * the deterministic [TestTextMeasurer] and the views' work budget ([Control.DEFAULT_WORK_BUDGET]),
     * the one limit that fails a diagram in a view too, laid out as a phone view does by default
     * (adaptive, at the 360-point width class); [Validation.workUsed] is the units it used. See
     * docs/design/2026-11-29-validation.md.
     */
    public fun validate(source: String): Validation {
        try {
            return Validator.validate(this, source)
        } catch (e: Exception) {
            return failedValidation(source, e.toString())
        } catch (e: StackOverflowError) {
            return failedValidation(source, "stack overflow")
        }
    }

    private fun failedValidation(source: String, detail: String): Validation {
        val d = internalErrorDiagnostic(detail)
        val v = ValidationDiagnostic(d.code, d.severity, d.message, d.range, DiagnosticPhase.PARSE, null)
        return Validation(source, Verdict.FAILS, false, MermaidCheck.INTERNAL_ERROR, null, listOf(v))
    }

    private fun internalError(detail: String): ParseResult = ParseResult(null, listOf(internalErrorDiagnostic(detail)), emptyList())

    public companion object {
        /**
         * The Mermaid version merfolk follows: what strict mode accepts and rejects as, and what
         * [Validation.mermaidAccepts] was checked against. The pinned version is in
         * tools/oracle/provenance.json; the tests check that this is it.
         */
        public const val MERMAID_VERSION: String = "12.2.0"

        private val NO_RANGE = SourceRange(0, 0, 1, 1, 1, 1)

        internal fun internalErrorDiagnostic(detail: String): Diagnostic =
            Diagnostic(DiagnosticCode.INTERNAL_ERROR, Severity.ERROR, "Internal error in merfolk: $detail", NO_RANGE)

        /** `MF3006`: [model] has more nodes, clusters and edges than the layout takes. Covers the whole diagram. */
        internal fun tooLargeDiagnostic(model: FlowchartModel, tooLarge: TooLarge): Diagnostic = Diagnostic(
            DiagnosticCode.TOO_LARGE_TO_LAY_OUT, Severity.ERROR,
            "The diagram has ${tooLarge.items} nodes, subgraphs and edges to lay out; the limit is ${tooLarge.limit}",
            diagramRange(model),
        )

        /**
         * `MF3006` for a diagram whose text measures, or whose layout would be, larger than the layout
         * takes (a size or a position past [LayoutValidation.MAX_SIZE] points), over [range].
         */
        internal fun tooLargeToLayOutDiagnostic(range: SourceRange = NO_RANGE): Diagnostic = Diagnostic(
            DiagnosticCode.TOO_LARGE_TO_LAY_OUT, Severity.ERROR,
            "The diagram is too large to lay out: a label or a size in it is more than 1,000,000 points", range,
        )

        /**
         * The error for a layout that failed with [error]: `MF3006` over [range] when its input was only
         * too large ([LayoutValidation.isTooLarge]), saying so when its groups were nested too deep
         * ([LayoutValidation.TOO_DEEP]), else an internal error.
         */
        internal fun layoutFailedDiagnostic(error: String?, range: SourceRange = NO_RANGE): Diagnostic = when {
            error == LayoutValidation.TOO_DEEP -> Diagnostic(
                DiagnosticCode.TOO_LARGE_TO_LAY_OUT, Severity.ERROR,
                "The diagram is too large to lay out: its groups are nested more than ${PeleLayout.MAX_NESTING} deep", range,
            )
            LayoutValidation.isTooLarge(error) -> tooLargeToLayOutDiagnostic(range)
            else -> internalErrorDiagnostic(error ?: "layout failed")
        }

        /** From the start of the earliest node, edge or cluster range to the end of the latest one. */
        internal fun diagramRange(model: FlowchartModel): SourceRange {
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
        internal fun stopDiagnostic(control: Control): Diagnostic = when (control.stopReason) {
            StopReason.WORK_BUDGET -> Diagnostic(
                DiagnosticCode.WORK_BUDGET_EXCEEDED, Severity.ERROR,
                "This diagram is too complex to draw: it needs more than the work budget of ${control.workBudget} units", NO_RANGE,
            )
            else -> Diagnostic(DiagnosticCode.CANCELLED, Severity.ERROR, "Cancelled by the host", NO_RANGE)
        }

        /** The note for a scene drawn after [control]'s optional layout work stopped at its share. */
        internal fun cutShortDiagnostic(control: Control): Diagnostic = Diagnostic(
            DiagnosticCode.LAYOUT_CUT_SHORT, Severity.INFO,
            "The layout stopped tidying at its share of the work budget of ${control.workBudget} units; " +
                "the diagram is drawn with the best layout found by then",
            NO_RANGE,
        )
    }
}

/** The result of [Merfolk.scene]: a scene, or the diagnostics that explain why there is none. */
@MerfolkInternal
public class SceneResult(public val scene: Scene?, public val diagnostics: List<Diagnostic>)
