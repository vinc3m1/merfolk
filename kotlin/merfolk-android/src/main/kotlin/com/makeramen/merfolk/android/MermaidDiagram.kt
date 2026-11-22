package com.makeramen.merfolk.android

import com.makeramen.merfolk.core.AdaptationDecision
import com.makeramen.merfolk.core.Box
import com.makeramen.merfolk.core.Diagnostic
import com.makeramen.merfolk.core.ElementKind
import com.makeramen.merfolk.core.EstimatedSize
import com.makeramen.merfolk.core.MerfolkInternal
import com.makeramen.merfolk.core.Scene
import com.makeramen.merfolk.core.SourceRange

/** What kind of element was tapped or focused. A [Cluster] is a subgraph's box. */
public enum class MermaidElementKind { Node, Edge, Cluster }

/** A rectangle in diagram points (dp), unscaled; [left], [top] is the top-left corner. */
public class MermaidBounds(public val left: Double, public val top: Double, public val width: Double, public val height: Double) {
    override fun equals(other: Any?): Boolean =
        other is MermaidBounds && left == other.left && top == other.top && width == other.width && height == other.height

    override fun hashCode(): Int {
        var result = left.hashCode()
        result = 31 * result + top.hashCode()
        result = 31 * result + width.hashCode()
        result = 31 * result + height.hashCode()
        return result
    }

    override fun toString(): String = "MermaidBounds($left, $top, $width x $height)"

    internal companion object {
        fun of(box: Box?): MermaidBounds? = if (box == null) null else MermaidBounds(box.x, box.y, box.width, box.height)
    }
}

/**
 * One element of a drawn diagram, in diagram points (dp), unscaled.
 *
 * @property id the stable element id, such as `node:A` or `edge:A->B#0`.
 * @property label what a screen reader says for it.
 * @property left the drawn extent ([left], [top], [width], [height]), label included, shadow not.
 * @property labelBounds an edge's label box (hit before the edge line), or null for nodes and edges
 *   without a label. Hosts can anchor a popup or highlight to it.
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
    public val labelBounds: MermaidBounds?,
    public val order: Int,
    public val sourceRange: SourceRange,
) {
    override fun toString(): String = "MermaidElement($id, $kind, \"$label\")"
}

/**
 * A tap on a diagram element. merfolk never acts on it; the host decides.
 *
 * @property bounds the element's drawn extent in diagram points (dp), unscaled; null when unknown.
 * @property labelBounds an edge's label box in diagram points, or null.
 */
public class MermaidTapEvent(
    public val id: String,
    public val kind: MermaidElementKind,
    public val label: String,
    public val sourceRange: SourceRange,
    public val bounds: MermaidBounds? = null,
    public val labelBounds: MermaidBounds? = null,
) {
    override fun toString(): String = "MermaidTapEvent($id, $kind, \"$label\")"

    internal companion object {
        fun of(element: MermaidElement): MermaidTapEvent = MermaidTapEvent(
            element.id, element.kind, element.label, element.sourceRange,
            MermaidBounds(element.left, element.top, element.width, element.height), element.labelBounds,
        )
    }
}

/**
 * A rendered diagram: the core's scene plus what a view needs to show it. Immutable; one diagram
 * draws in light and in dark without being rebuilt.
 *
 * @property diagnostics warnings from lenient parsing (a ready diagram has no errors). Empty while
 *   streaming: problems are held back until the source is complete.
 * @property isPartial true while the source is still streaming in: this is the diagram up to the
 *   last complete statement.
 */
public class MermaidDiagram internal constructor(
    @property:MerfolkInternal public val scene: Scene,
    public val diagnostics: List<Diagnostic>,
    public val isPartial: Boolean = false,
    /** The stream of the request it answers, for the next render's prior decision. */
    internal val stream: Long = 0L,
) {
    /** The diagram's natural size in dp. Views scale it down to fit, never up. */
    public val width: Double get() = scene.width
    public val height: Double get() = scene.height

    /**
     * What the view's adaptation changed to fit its width, in the order of [MermaidAdaptationKind].
     * Empty when the diagram is as authored. A host can offer "Show as authored" with
     * [MermaidAdaptation.AsAuthored].
     */
    public val adaptations: List<MermaidAdaptationKind> = scene.report.adaptations.mapNotNull { MermaidAdaptationKind.of(it) }

    /** The planner's choice, passed back as the prior decision when the same stream renders again. */
    internal val decision: AdaptationDecision get() = scene.report.decision

    /** Every element in reading order (the core's `Scene.accessibilityOrder()`). */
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
            val edges = elements.count { it.kind == MermaidElementKind.Edge }
            val groups = elements.count { it.kind == MermaidElementKind.Cluster }
            return "Flowchart, $nodes ${if (nodes == 1) "node" else "nodes"}, " +
                "$edges ${if (edges == 1) "connection" else "connections"}" +
                (if (groups == 0) "" else ", $groups ${if (groups == 1) "group" else "groups"}")
        }

    private companion object {
        fun buildElements(scene: Scene): List<MermaidElement> = scene.accessibilityOrder().map {
            MermaidElement(
                it.id,
                when (it.kind) {
                    ElementKind.NODE -> MermaidElementKind.Node
                    ElementKind.EDGE -> MermaidElementKind.Edge
                    ElementKind.CLUSTER -> MermaidElementKind.Cluster
                },
                it.accessibilityLabel,
                it.bounds.x, it.bounds.y, it.bounds.width, it.bounds.height,
                MermaidBounds.of(it.labelBounds),
                it.accessibilityOrder,
                it.sourceRange,
            )
        }
    }
}

/** What a Mermaid view shows (native architecture doc, section 8). */
public sealed class MermaidState {
    /**
     * Nothing to draw yet: no source, a header only, or the first render is still running.
     * [estimate] is the core's `estimatedSize` guess (dp, natural size) so list rows do not jump.
     */
    public class Placeholder(public val estimate: EstimatedSize = EstimatedSize.ZERO) : MermaidState() {
        /** The guessed height (dp) at the natural width. */
        public val estimatedHeight: Double get() = estimate.height

        /** The guessed height (dp) when shown [width] dp wide: scaled down to fit, never up. */
        public fun estimatedHeight(width: Double): Double = estimate.fitted(width).height

        override fun toString(): String = "Placeholder(estimate=$estimate)"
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
