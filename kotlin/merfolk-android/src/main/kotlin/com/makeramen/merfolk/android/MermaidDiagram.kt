package com.makeramen.merfolk.android

import com.makeramen.merfolk.core.Diagnostic
import com.makeramen.merfolk.core.ElementKind
import com.makeramen.merfolk.core.MerfolkInternal
import com.makeramen.merfolk.core.Scene
import com.makeramen.merfolk.core.SceneElement
import com.makeramen.merfolk.core.SourceRange

/** What kind of element was tapped or focused. */
public enum class MermaidElementKind { Node, Edge }

/**
 * One element of a drawn diagram, in diagram points (dp), unscaled.
 *
 * @property id the stable element id, such as `node:A` or `edge:A->B#0`.
 * @property label what a screen reader says for it.
 * @property order reading position, 0 first.
 */
public class MermaidElement internal constructor(
    public val id: String,
    public val kind: MermaidElementKind,
    public val label: String,
    public val left: Double,
    public val top: Double,
    public val width: Double,
    public val height: Double,
    public val order: Int,
    public val sourceRange: SourceRange,
) {
    override fun toString(): String = "MermaidElement($id, $kind, \"$label\")"
}

/** A tap on a diagram element. merfolk never acts on it; the host decides. */
public class MermaidTapEvent(
    public val id: String,
    public val kind: MermaidElementKind,
    public val label: String,
    public val sourceRange: SourceRange,
) {
    override fun toString(): String = "MermaidTapEvent($id, $kind, \"$label\")"
}

/**
 * A rendered diagram: the core's scene plus what a view needs to show it. Immutable; one diagram
 * draws in light and in dark without being rebuilt.
 *
 * @property diagnostics warnings from lenient parsing (a ready diagram has no errors).
 */
public class MermaidDiagram internal constructor(
    @property:MerfolkInternal public val scene: Scene,
    public val diagnostics: List<Diagnostic>,
) {
    /** The diagram's natural size in dp. Views scale it down to fit, never up. */
    public val width: Double get() = scene.width
    public val height: Double get() = scene.height

    /** Every element in reading order. */
    public val elements: List<MermaidElement> = buildElements(scene)

    private val byId: Map<String, MermaidElement> = elements.associateBy { it.id }

    /** The element at ([x], [y]) in dp, within [tolerance] dp, or null (core hit testing). */
    public fun hitTest(x: Double, y: Double, tolerance: Double): MermaidElement? {
        val id = scene.hitTest(x, y, tolerance) ?: return null
        return byId[id]
    }

    /** A short description of the whole diagram for the container's content description. */
    public val summary: String
        get() {
            val nodes = elements.count { it.kind == MermaidElementKind.Node }
            val edges = elements.size - nodes
            return "Flowchart, $nodes ${if (nodes == 1) "node" else "nodes"}, " +
                "$edges ${if (edges == 1) "connection" else "connections"}"
        }

    private companion object {
        fun buildElements(scene: Scene): List<MermaidElement> {
            val sorted = scene.elements.sortedWith(compareBy<SceneElement> { it.accessibilityOrder })
            return sorted.map {
                MermaidElement(
                    it.id,
                    if (it.kind == ElementKind.NODE) MermaidElementKind.Node else MermaidElementKind.Edge,
                    it.accessibilityLabel,
                    it.bounds.x, it.bounds.y, it.bounds.width, it.bounds.height,
                    it.accessibilityOrder,
                    it.sourceRange,
                )
            }
        }
    }
}

/** What a Mermaid view shows (native architecture doc, section 8). */
public sealed class MermaidState {
    /**
     * Nothing to draw yet: no source, a header only, or the first render is still running.
     * [estimatedHeight] (dp) is a guess so list rows do not jump.
     */
    public class Placeholder(public val estimatedHeight: Double) : MermaidState() {
        override fun toString(): String = "Placeholder(estimatedHeight=$estimatedHeight)"
    }

    public class Ready(public val diagram: MermaidDiagram) : MermaidState() {
        override fun toString(): String = "Ready(${diagram.width} x ${diagram.height})"
    }

    /** The source could not be drawn. [lastGood] is the previous diagram, if any, and is still shown. */
    public class Failed(public val diagnostics: List<Diagnostic>, public val lastGood: MermaidDiagram?) : MermaidState() {
        /** The first error, for a one-line message. */
        public val message: String
            get() = diagnostics.firstOrNull()?.let { "${it.code}: ${it.message} (line ${it.range.startLine})" }
                ?: "Could not draw the diagram"

        override fun toString(): String = "Failed($message, lastGood=${lastGood != null})"
    }
}
