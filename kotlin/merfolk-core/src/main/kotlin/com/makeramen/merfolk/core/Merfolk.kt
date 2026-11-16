package com.makeramen.merfolk.core

// The entry point: stable tier. Port changes line by line to Merfolk.swift.

/**
 * The merfolk entry point. Holds the limits (and, later, the scene cache). Safe to share between threads.
 */
public class Merfolk(public val limits: Limits = Limits()) {
    /**
     * Parses [source]. Never throws: every problem, including a bug in merfolk, comes back as a diagnostic.
     */
    public fun parse(source: String, mode: ParseMode = ParseMode.LENIENT): ParseResult {
        try {
            return FlowParser(source, mode, limits).parse()
        } catch (e: Exception) {
            return internalError(e.toString())
        } catch (e: StackOverflowError) {
            return internalError("stack overflow")
        }
    }

    /**
     * Measures, lays out and builds the scene for [model]: one render's stages 3 to 5 (native
     * architecture doc, section 3). Never throws: a failure comes back as an internal-error diagnostic.
     */
    @MerfolkInternal
    public fun scene(model: DiagramModel, measurer: TextMeasurer, theme: Theme = Theme.NEO_LITE): SceneResult {
        try {
            val flowchart = model as FlowchartModel
            val outcome = Planner(theme).run(flowchart, measurer)
            val planned = outcome.planned ?: return SceneResult(null, listOf(internalErrorDiagnostic(outcome.error ?: "layout failed")))
            return SceneResult(SceneBuilder.build(planned, theme), emptyList())
        } catch (e: Exception) {
            return SceneResult(null, listOf(internalErrorDiagnostic(e.toString())))
        } catch (e: StackOverflowError) {
            return SceneResult(null, listOf(internalErrorDiagnostic("stack overflow")))
        }
    }

    private fun internalError(detail: String): ParseResult = ParseResult(null, listOf(internalErrorDiagnostic(detail)), emptyList())

    private fun internalErrorDiagnostic(detail: String): Diagnostic {
        val range = SourceRange(0, 0, 1, 1, 1, 1)
        return Diagnostic(DiagnosticCode.INTERNAL_ERROR, Severity.ERROR, "Internal error in merfolk: $detail", range)
    }
}

/** The result of [Merfolk.scene]: a scene, or the diagnostics that explain why there is none. */
@MerfolkInternal
public class SceneResult(public val scene: Scene?, public val diagnostics: List<Diagnostic>)
