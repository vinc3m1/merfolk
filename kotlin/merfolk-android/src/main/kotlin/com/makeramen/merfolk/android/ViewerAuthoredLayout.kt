package com.makeramen.merfolk.android

import com.makeramen.merfolk.core.MerfolkInternal
import com.makeramen.merfolk.core.MermaidDiagram

// The full-screen viewers' layout as authored, as one value: shared by MermaidViewerView and
// merfolk-compose's MermaidViewer (view API design, section 3.5). Internal tier. The iOS viewers'
// is ViewerAuthoredLayout.swift.

/**
 * Where a viewer's layout as authored stands, and so what it shows and what share is given.
 * Internal tier: merfolk's viewers keep one.
 */
@MerfolkInternal
public sealed interface AuthoredLayout {
    /** Not asked for (no `asAuthored`, or no source): the given diagram, with the row's zoom in and out. */
    public object Off : AuthoredLayout

    /**
     * A render is wanted or in flight. [previous] is the last layout as authored of the same diagram
     * and source, kept on screen while a new font is laid out; with none, the given diagram shows.
     */
    public class Rendering(public val previous: MermaidDiagram?) : AuthoredLayout

    /** Laid out as authored. */
    public class Ready(public val diagram: MermaidDiagram) : AuthoredLayout

    /** The render failed: the given diagram shows, at the viewer's own fit, as it would while rendering. */
    public object Failed : AuthoredLayout

    /** The diagram on screen, given the one the viewer was given. */
    public fun shown(given: MermaidDiagram): MermaidDiagram = when (this) {
        is Ready -> diagram
        is Rendering -> previous ?: given
        Off, Failed -> given
    }

    /** A new render's state: the layout as authored on screen stays until the new one is ready. */
    public fun rendering(): AuthoredLayout = when (this) {
        is Ready -> Rendering(previous = diagram)
        is Rendering -> this
        Off, Failed -> Rendering(previous = null)
    }

    public companion object {
        /** A new diagram's state: a render wanted with `asAuthored` and a source, else off. */
        public fun start(authored: Boolean): AuthoredLayout = if (authored) Rendering(previous = null) else Off
    }
}
