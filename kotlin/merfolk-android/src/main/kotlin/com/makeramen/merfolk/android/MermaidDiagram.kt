package com.makeramen.merfolk.android

import com.makeramen.merfolk.core.AdaptationDecision
import com.makeramen.merfolk.core.Box
import com.makeramen.merfolk.core.Diagnostic
import com.makeramen.merfolk.core.DiagramSummary
import com.makeramen.merfolk.core.DiagramType
import com.makeramen.merfolk.core.ElementRole
import com.makeramen.merfolk.core.ElementKind
import com.makeramen.merfolk.core.EstimatedSize
import com.makeramen.merfolk.core.MerfolkInternal
import com.makeramen.merfolk.core.Palette
import com.makeramen.merfolk.core.Scene
import com.makeramen.merfolk.core.SourceRange

/**
 * What shape of element was tapped or focused: a box ([NODE]), a line ([EDGE]) or a box that holds
 * others ([CLUSTER], a subgraph's). An open value, so a later version can add kinds without breaking
 * hosts (keep an `else` branch); what the element is in its diagram is [MermaidElement.role].
 */
public class MermaidElementKind(public val name: String) {
    override fun equals(other: Any?): Boolean = other is MermaidElementKind && name == other.name

    override fun hashCode(): Int = name.hashCode()

    override fun toString(): String = name

    public companion object {
        @JvmField public val NODE: MermaidElementKind = MermaidElementKind("node")

        @JvmField public val EDGE: MermaidElementKind = MermaidElementKind("edge")

        @JvmField public val CLUSTER: MermaidElementKind = MermaidElementKind("cluster")
    }
}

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
 * @property kind its shape: a node, an edge or a cluster.
 * @property role what it is in its diagram: a pie chart's slice, a sequence diagram's message, a
 *   flowchart's node (the core's `ElementRole`).
 * @property label what a screen reader says for it.
 * @property left the drawn extent ([left], [top], [width], [height]), label included, shadow not.
 * @property labelBounds an edge's label box (hit before the edge line), or null for nodes and edges
 *   without a label. Hosts can anchor a popup or highlight to it.
 * @property order reading position, 0 first.
 * @property link a node's `click` link (after Mermaid's URL sanitising), or null. merfolk never opens it.
 * @property linkTarget the link's target as written (`_blank`, `_self`, …), or null.
 * @property tooltip a node's `click` tooltip, or null.
 * @property callback the callback a node's `click` names, or null. merfolk never calls it.
 * @property callbackArguments the callback's arguments as Mermaid passes them (the node id when there are none).
 */
public class MermaidElement internal constructor(
    public val id: String,
    public val kind: MermaidElementKind,
    public val role: ElementRole,
    public val label: String,
    public val left: Double,
    public val top: Double,
    public val width: Double,
    public val height: Double,
    public val labelBounds: MermaidBounds?,
    public val order: Int,
    public val sourceRange: SourceRange,
    public val link: String? = null,
    public val linkTarget: String? = null,
    public val tooltip: String? = null,
    public val callback: String? = null,
    public val callbackArguments: List<String> = emptyList(),
) {
    override fun toString(): String = "MermaidElement($id, $kind, \"$label\")"
}

/**
 * A tap on a diagram element. merfolk never acts on it; the host decides, and a `click` link or
 * callback in the source is only data here: merfolk never opens the link or runs anything.
 *
 * @property bounds the element's drawn extent in diagram points (dp), unscaled; null when unknown.
 * @property labelBounds an edge's label box in diagram points, or null.
 * @property link the node's `click` link (Mermaid sanitises it: `javascript:` becomes `about:blank`), or null.
 * @property linkTarget the link's target as written (`_blank`, `_self`, `_parent`, `_top`), or null.
 * @property tooltip the node's `click` tooltip, or null.
 * @property callback the callback the node's `click` names, or null.
 * @property callbackArguments the callback's arguments, as Mermaid would pass them.
 */
public class MermaidTapEvent(
    public val id: String,
    public val kind: MermaidElementKind,
    public val label: String,
    public val sourceRange: SourceRange,
    public val bounds: MermaidBounds? = null,
    public val labelBounds: MermaidBounds? = null,
    public val link: String? = null,
    public val linkTarget: String? = null,
    public val tooltip: String? = null,
    public val callback: String? = null,
    public val callbackArguments: List<String> = emptyList(),
) {
    override fun toString(): String =
        "MermaidTapEvent($id, $kind, \"$label\"" + (if (link == null) "" else ", link=$link") +
            (if (callback == null) "" else ", callback=$callback") + ")"

    public companion object {
        /** The tap event for [element], with its bounds and its `click` data. */
        @JvmStatic
        public fun of(element: MermaidElement): MermaidTapEvent = MermaidTapEvent(
            element.id, element.kind, element.label, element.sourceRange,
            MermaidBounds(element.left, element.top, element.width, element.height), element.labelBounds,
            element.link, element.linkTarget, element.tooltip, element.callback, element.callbackArguments,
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
    /** What the diagram is: the core's `DiagramType`, such as `pie` or `sequence`. */
    public val type: DiagramType = DiagramType("diagram"),
) {
    /** The diagram's natural size in dp. Views scale it down to fit, never up. */
    public val width: Double get() = scene.width
    public val height: Double get() = scene.height

    /**
     * What the view's adaptation changed to fit its width, in the order of [MermaidAdaptationKind].
     * Empty when the diagram is as authored. A host can offer "Show as authored" with
     * [MermaidAdaptation.AS_AUTHORED].
     */
    public val adaptations: List<MermaidAdaptationKind> = scene.report.adaptations.map { MermaidAdaptationKind.of(it) }

    /**
     * True for a diagram with a row the views keep in sight while it scrolls up (a sequence diagram's
     * participants); a custom view draws it with [SceneRenderer.drawStickyHeader].
     */
    public val hasStickyHeader: Boolean get() = scene.stickyHeader != null

    /**
     * True for a diagram with a column the views keep in sight while it scrolls sideways (a Gantt
     * chart's task names on a phone); a custom view draws it with [SceneRenderer.drawStickyColumn],
     * after [SceneRenderer.drawStickyHeader].
     */
    public val hasStickyColumn: Boolean get() = scene.stickyColumn != null

    /** The planner's choice, passed back as the prior decision when the same stream renders again. */
    internal val decision: AdaptationDecision get() = scene.report.decision

    /** Every element in reading order (the core's `Scene.accessibilityOrder()`). */
    public val elements: List<MermaidElement> = buildElements(scene, type)

    private val byId: Map<String, MermaidElement> = elements.associateBy { it.id }

    /** The element at ([x], [y]) in dp, within [tolerance] dp, or null (core hit testing). */
    public fun hitTest(x: Double, y: Double, tolerance: Double): MermaidElement? {
        val id = scene.hitTest(x, y, tolerance) ?: return null
        return byId[id]
    }

    /** The source's accessibility title: `accTitle`, else the frontmatter `title`; null when it has none. */
    public val accessibilityTitle: String? get() = scene.accessibilityTitle

    /** The source's accessibility description (`accDescr`), or null. */
    public val accessibilityDescription: String? get() = scene.accessibilityDescription

    /** What a screen reader says for the whole diagram: its [accessibilityTitle], else the [summary]'s text. */
    public val accessibilityLabel: String get() = scene.accessibilityTitle ?: summary.text

    /**
     * The view's content description: the [accessibilityLabel], then the [accessibilityDescription] when
     * there is one. Android has no separate description for a view, so the two are read together.
     */
    public val contentDescription: String
        get() {
            val description = scene.accessibilityDescription ?: return accessibilityLabel
            return "$accessibilityLabel. $description"
        }

    // The palettes for the last style colours and source-theme choice drawn with (theming doc, section 4).
    private var paletteKey: Any? = null
    private var paletteCache: Array<Palette>? = null

    /** The palettes for host [colors] over this diagram's source `themeVariables`, cached for the last style. */
    @MerfolkInternal
    public fun palettes(key: Any, resolve: () -> Array<Palette>): Array<Palette> {
        val cached = paletteCache
        if (cached != null && paletteKey == key) return cached
        val fresh = resolve()
        paletteKey = key
        paletteCache = fresh
        return fresh
    }

    /**
     * The diagram's type and how many of its main elements it has (`Pie chart, 3 slices`), from the
     * core, the same on iOS: what a screen reader says when the source has no title.
     */
    public val summary: DiagramSummary by lazy(LazyThreadSafetyMode.PUBLICATION) { DiagramSummary.of(type, scene) }

    private companion object {
        fun buildElements(scene: Scene, type: DiagramType): List<MermaidElement> = scene.accessibilityOrder().map {
            MermaidElement(
                it.id,
                when (it.kind) {
                    ElementKind.NODE -> MermaidElementKind.NODE
                    ElementKind.EDGE -> MermaidElementKind.EDGE
                    ElementKind.CLUSTER -> MermaidElementKind.CLUSTER
                },
                ElementRole.of(type, it.kind, it.id),
                it.accessibilityLabel,
                it.bounds.x, it.bounds.y, it.bounds.width, it.bounds.height,
                MermaidBounds.of(it.labelBounds),
                it.accessibilityOrder,
                it.sourceRange,
                it.click?.link, it.click?.target, it.tooltip, it.click?.callback, it.click?.callbackArgs ?: emptyList(),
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
