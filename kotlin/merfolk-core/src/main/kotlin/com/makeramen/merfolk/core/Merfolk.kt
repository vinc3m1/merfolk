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

    private fun internalError(detail: String): ParseResult {
        val range = SourceRange(0, 0, 1, 1, 1, 1)
        val diagnostic = Diagnostic(DiagnosticCode.INTERNAL_ERROR, Severity.ERROR, "Internal error in merfolk: $detail", range)
        return ParseResult(null, listOf(diagnostic), emptyList())
    }
}
