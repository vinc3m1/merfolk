package com.makeramen.merfolk.core

// Why a source could not be drawn, for hosts: stable tier. Port changes line by line to
// MermaidFailure.swift.

/**
 * Why a source could not be drawn: its diagnostics (the first error first). The payload of a view's
 * failed state (`MermaidState.Failed`), of `Mermaid()`'s `error` slot and of a failed
 * `MermaidDiagram.render`.
 */
public class MermaidFailure(public val diagnostics: List<Diagnostic>) {
    /** The first error as one line, `MF1001: … (line 1)`, for a developer; hosts that show their own words key them by code. */
    public val message: String
        get() = diagnostics.firstOrNull()?.let { "${it.code}: ${it.message} (line ${it.range.startLine})" }
            ?: "Could not draw the diagram"

    override fun equals(other: Any?): Boolean = other is MermaidFailure && diagnostics == other.diagnostics

    override fun hashCode(): Int = diagnostics.hashCode()

    override fun toString(): String = "MermaidFailure($message)"
}

/** A failed `MermaidDiagram.render`: [failure] says why. */
public class MermaidRenderException(public val failure: MermaidFailure) : Exception(failure.message)
