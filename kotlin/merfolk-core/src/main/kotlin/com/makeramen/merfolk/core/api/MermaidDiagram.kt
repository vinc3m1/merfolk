package com.makeramen.merfolk.core

// The public diagram, element, tap, press and state values: stable tier. Platform-neutral, so every view (and
// a later one on another platform) gives back the same values; drawing and rendering are in the UI
// modules, as extensions. Port changes line by line to MermaidDiagram.swift.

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

/**
 * A rectangle: [left], [top] is the top-left corner, [width] and [height] its size. In diagram points
 * for an element's own box (unscaled), in the view's pixels (Android) or points (iOS) for a box on
 * screen. Android converts with `toRectF()` (merfolk-android) and `toRect()` (merfolk-compose).
 */
public class MermaidBounds(public val left: Double, public val top: Double, public val width: Double, public val height: Double) {
    /** The right edge: [left] + [width]. */
    public val right: Double get() = left + width

    /** The bottom edge: [top] + [height]. */
    public val bottom: Double get() = top + height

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
 * One element of a drawn diagram, in diagram points, unscaled.
 *
 * @property id the stable element id, such as `node:A` or `edge:A->B#0`.
 * @property kind its shape: a node, an edge or a cluster.
 * @property role what it is in its diagram: a pie chart's slice, a sequence diagram's message, a
 *   flowchart's node ([ElementRole]).
 * @property label what a screen reader says for it.
 * @property bounds the drawn extent, label included, shadow not.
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
    public val bounds: MermaidBounds,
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
 * A tap on a diagram element (or a click through a screen reader). merfolk never acts on it; the
 * host decides, and a `click` link or callback in the source is only data here: merfolk never opens
 * the link or runs anything.
 *
 * [x], [y] and [viewBounds] are in the view's own pixels on Android (`MermaidView`: from its top-left
 * corner, padding included; `Mermaid()`: its layout coordinates) and points on iOS, under the zoom
 * and pan at the time of the tap, so a host can anchor a popup or a highlight without knowing the
 * transform. The element's own geometry, in diagram points, is on [element].
 *
 * @property element the element tapped: its id, kind, role, label, bounds and `click` data.
 * @property x where the tap was, in view pixels; for a screen reader's click, the centre of [viewBounds].
 * @property y the same, down.
 * @property viewBounds the element's drawn extent in view pixels (it can reach past the view when zoomed in).
 */
public class MermaidTapEvent internal constructor(
    public val element: MermaidElement,
    public val x: Double,
    public val y: Double,
    public val viewBounds: MermaidBounds,
) {
    /** [element]'s id, such as `node:A`. */
    public val id: String get() = element.id

    public val kind: MermaidElementKind get() = element.kind

    public val role: ElementRole get() = element.role

    public val label: String get() = element.label

    public val sourceRange: SourceRange get() = element.sourceRange

    /** The element's drawn extent in diagram points, unscaled. */
    public val bounds: MermaidBounds get() = element.bounds

    /** An edge's label box in diagram points, or null. */
    public val labelBounds: MermaidBounds? get() = element.labelBounds

    /** The node's `click` link (Mermaid sanitises it: `javascript:` becomes `about:blank`), or null. */
    public val link: String? get() = element.link

    /** The link's target as written (`_blank`, `_self`, `_parent`, `_top`), or null. */
    public val linkTarget: String? get() = element.linkTarget

    /** The node's `click` tooltip, or null. */
    public val tooltip: String? get() = element.tooltip

    /** The callback the node's `click` names, or null. */
    public val callback: String? get() = element.callback

    /** The callback's arguments, as Mermaid would pass them. */
    public val callbackArguments: List<String> get() = element.callbackArguments

    override fun toString(): String =
        "MermaidTapEvent($id, $kind, \"$label\" at ($x, $y)" + (if (link == null) "" else ", link=$link") +
            (if (callback == null) "" else ", callback=$callback") + ")"

    public companion object {
        /** A tap at view pixel ([x], [y]) on [element], whose box under the current transform is [viewBounds]. For the views. */
        @MerfolkInternal
        @JvmStatic
        public fun of(element: MermaidElement, x: Double, y: Double, viewBounds: MermaidBounds): MermaidTapEvent =
            MermaidTapEvent(element, x, y, viewBounds)

        /** A screen reader's click on [element], whose box is [viewBounds]: at its centre. For the views. */
        @MerfolkInternal
        @JvmStatic
        public fun centred(element: MermaidElement, viewBounds: MermaidBounds): MermaidTapEvent =
            of(element, (viewBounds.left + viewBounds.right) / 2.0, (viewBounds.top + viewBounds.bottom) / 2.0, viewBounds)
    }
}

/**
 * A tap on the diagram's empty space or a long press (or a screen reader's click or long click on
 * them): what the views give `onBackgroundTap` and `onLongPress`. merfolk never acts on one; the
 * host decides, such as opening [diagram] full screen or offering to copy or share it.
 *
 * [x], [y] and [viewBounds] are in the view's own pixels on Android and points on iOS, under the zoom
 * and pan at the time, as for [MermaidTapEvent].
 *
 * @property diagram the diagram on screen: hand it to a viewer, or share it.
 * @property element the element long-pressed, or null on empty space (always null for a tap on empty space).
 * @property x where the press was, in view pixels; for a screen reader's, the centre of [viewBounds],
 *   or of the view with no element.
 * @property y the same, down.
 * @property viewBounds the element's drawn extent in view pixels, or null with no element.
 */
public class MermaidPressEvent @MerfolkInternal public constructor(
    public val diagram: MermaidDiagram,
    public val element: MermaidElement?,
    public val x: Double,
    public val y: Double,
    public val viewBounds: MermaidBounds?,
) {
    override fun equals(other: Any?): Boolean =
        other is MermaidPressEvent && diagram == other.diagram && element == other.element && x == other.x && y == other.y &&
            viewBounds == other.viewBounds

    override fun hashCode(): Int {
        var result = diagram.hashCode()
        result = 31 * result + (element?.hashCode() ?: 0)
        result = 31 * result + x.hashCode()
        result = 31 * result + y.hashCode()
        result = 31 * result + (viewBounds?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String = "MermaidPressEvent(${element?.id ?: "empty space"} at ($x, $y))"
}

/**
 * A rendered diagram: the core's scene plus what a view needs to show it. Immutable; one diagram
 * draws in light and in dark without being rebuilt. Drawing it and rendering one with no view are in
 * the UI modules (merfolk-android: `draw`, `bitmap`, `bitmapBlocking`, `MermaidDiagram.render`,
 * `renderBlocking`, `accessibilityLabel` and `contentDescription`, as extensions).
 *
 * @property diagnostics warnings from lenient parsing (a ready diagram has no errors). Empty while
 *   streaming: problems are held back until the source is complete.
 * @property isPartial true while the source is still streaming in: this is the diagram up to the
 *   last complete statement.
 * @property type what the diagram is: [DiagramType], such as `pie` or `sequence`.
 */
public class MermaidDiagram @MerfolkInternal public constructor(
    @property:MerfolkInternal public val scene: Scene,
    public val diagnostics: List<Diagnostic>,
    public val isPartial: Boolean = false,
    /** The stream of the request it answers, for the next render's prior decision. */
    @property:MerfolkInternal public val stream: Long = 0L,
    /** The content it shows: a view keeps it behind an error only for the same content. */
    @property:MerfolkInternal public val lineage: Long = 0L,
    public val type: DiagramType = DiagramType("diagram"),
) {
    /**
     * The UI module's drawing of [scene]: its paths, text layouts and the measurer that measured it.
     * Opaque to the core; null for a diagram a renderer prepares itself on first draw.
     */
    @MerfolkInternal
    @Volatile
    public var drawing: Any? = null

    /** The diagram's natural size in diagram points (dp on Android). Views scale it down to fit, never up. */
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
     * participants); a custom Android view draws it with `SceneRenderer.drawStickyHeader`.
     */
    public val hasStickyHeader: Boolean get() = scene.stickyHeader != null

    /**
     * True for a diagram with a column the views keep in sight while it scrolls sideways (a Gantt
     * chart's task names on a phone); a custom Android view draws it with
     * `SceneRenderer.drawStickyColumn`, after `drawStickyHeader`.
     */
    public val hasStickyColumn: Boolean get() = scene.stickyColumn != null

    /** The planner's choice, passed back as the prior decision when the same stream renders again. */
    @MerfolkInternal
    public val decision: AdaptationDecision get() = scene.report.decision

    /** Every element in reading order (the core's `Scene.accessibilityOrder()`). */
    public val elements: List<MermaidElement> = buildElements(scene, type)

    private val byId: Map<String, MermaidElement> = elements.associateBy { it.id }

    /** The element at ([x], [y]) in diagram points, within [tolerance] points, or null (core hit testing). */
    public fun hitTest(x: Double, y: Double, tolerance: Double): MermaidElement? {
        val id = scene.hitTest(x, y, tolerance) ?: return null
        return byId[id]
    }

    /** The source's accessibility title: `accTitle`, else the frontmatter `title`; null when it has none. */
    public val accessibilityTitle: String? get() = scene.accessibilityTitle

    /** The source's accessibility description (`accDescr`), or null. */
    public val accessibilityDescription: String? get() = scene.accessibilityDescription

    /**
     * What a screen reader says for the whole diagram: its [accessibilityTitle], else the [summary] in
     * [strings]' words. The views use their process-wide strings (`MermaidConfiguration.strings`:
     * merfolk-android's `diagram.accessibilityLabel`).
     */
    public fun accessibilityLabel(strings: MermaidStrings): String = scene.accessibilityTitle ?: strings.summary(summary)

    // The palettes for the last style colours and source-theme choice drawn with (theming doc, section 4),
    // with their key in one immutable holder: a draw on any thread reads and writes the pair as one
    // reference, so two threads drawing with different colours never see one's key with the other's palettes.
    @Volatile
    private var paletteCache: CachedPalettes? = null

    private class CachedPalettes(val key: Any, val palettes: Array<Palette>)

    /** The palettes for host [key] colours over this diagram's source `themeVariables`, cached for the last style. Any thread. */
    @MerfolkInternal
    public fun palettes(key: Any, resolve: () -> Array<Palette>): Array<Palette> {
        val cached = paletteCache
        if (cached != null && cached.key == key) return cached.palettes
        val fresh = resolve()
        paletteCache = CachedPalettes(key, fresh)
        return fresh
    }

    /**
     * The diagram's type and how many of its main elements it has (`Pie chart, 3 slices`), from the
     * core, the same on iOS: what a screen reader says when the source has no title.
     */
    public val summary: DiagramSummary by lazy(LazyThreadSafetyMode.PUBLICATION) { DiagramSummary.of(type, scene) }

    /** Where merfolk-android hangs `MermaidDiagram.render` and `renderBlocking`. */
    public companion object
}

private fun buildElements(scene: Scene, type: DiagramType): List<MermaidElement> = scene.accessibilityOrder().map {
    MermaidElement(
        it.id,
        when (it.kind) {
            ElementKind.NODE -> MermaidElementKind.NODE
            ElementKind.EDGE -> MermaidElementKind.EDGE
            ElementKind.CLUSTER -> MermaidElementKind.CLUSTER
        },
        ElementRole.of(type, it.kind, it.id),
        it.accessibilityLabel,
        MermaidBounds(it.bounds.x, it.bounds.y, it.bounds.width, it.bounds.height),
        MermaidBounds.of(it.labelBounds),
        it.accessibilityOrder,
        it.sourceRange,
        it.click?.link, it.click?.target, it.tooltip, it.click?.callback, it.click?.callbackArgs ?: emptyList(),
    )
}

/** What a Mermaid view shows (native architecture doc, section 8). */
public sealed class MermaidState {
    /** The diagram on screen: the [Ready] one, or the last good one behind an error ([Failed.lastGood]); null for a [Placeholder]. */
    public abstract val diagram: MermaidDiagram?

    /**
     * Nothing to draw yet: no source, a header only, or the first render is still running.
     * [estimate] is the core's `estimatedSize` guess (dp, natural size) so list rows do not jump.
     * [isDrawing] is true once a render the view asked for has not come back after a second: the
     * default placeholder then shows a progress indicator and `MermaidStrings.drawing` ("Drawing…"),
     * which TalkBack says once. A slow device only ever shows this: what fails a diagram is its work
     * budget (`MF3004`), the same on every device.
     */
    public class Placeholder(
        public val estimate: EstimatedSize = EstimatedSize.ZERO,
        public val isDrawing: Boolean = false,
    ) : MermaidState() {
        /** This placeholder, with [estimate], before any render was slow. */
        public constructor(estimate: EstimatedSize) : this(estimate, false)

        override val diagram: MermaidDiagram? get() = null

        /** The guessed height (dp) at the natural width. */
        public val estimatedHeight: Double get() = estimate.height

        /** The guessed height (dp) when shown [width] dp wide: scaled down to fit, never up. */
        public fun estimatedHeight(width: Double): Double = estimate.fitted(width).height

        override fun toString(): String = if (isDrawing) "Placeholder(estimate=$estimate, isDrawing=true)" else "Placeholder(estimate=$estimate)"
    }

    public class Ready(override val diagram: MermaidDiagram) : MermaidState() {
        override fun toString(): String = "Ready(${diagram.width} x ${diagram.height})"
    }

    /** The source could not be drawn. [lastGood] is the previous diagram, if any, and is still shown. */
    public class Failed(public val diagnostics: List<Diagnostic>, public val lastGood: MermaidDiagram?) : MermaidState() {
        override val diagram: MermaidDiagram? get() = lastGood

        /** Why: the diagnostics, for an error view (`Mermaid()`'s `error` slot gets it). */
        public val failure: MermaidFailure get() = MermaidFailure(diagnostics)

        /** The first error, for a one-line message ([MermaidFailure.message]). */
        public val message: String get() = failure.message

        override fun toString(): String = "Failed($message, lastGood=${lastGood != null})"
    }
}
