package com.makeramen.merfolk.core

// The scene: an immutable draw list plus the element table. Internal tier (ElementId strings are
// stable). Port changes line by line to Scene.swift.

/**
 * A stroke. An empty [dash] is solid; otherwise dash and gap lengths, repeating from the path start.
 * With a [gradient] the line is painted with it instead of [color], which stays the colour a renderer
 * without gradients draws (a Sankey diagram's links).
 */
@MerfolkInternal
public class Stroke(
    public val color: ColorRef,
    public val width: Double,
    public val dash: List<Double>,
    public val gradient: StrokeGradient? = null,
)

/**
 * A linear gradient across a stroke, in diagram points: [from] at ([x1], [y1]) to [to] at ([x2], [y2]),
 * each held past its end, as SVG's `linearGradient` with `gradientUnits="userSpaceOnUse"` and stops at
 * 0% and 100% paints it.
 */
@MerfolkInternal
public class StrokeGradient(
    public val x1: Double,
    public val y1: Double,
    public val x2: Double,
    public val y2: Double,
    public val from: ColorRef,
    public val to: ColorRef,
)

/** One path command. Coordinates are diagram points. */
@MerfolkInternal
public sealed interface PathCommand {
    public class MoveTo(public val x: Double, public val y: Double) : PathCommand

    public class LineTo(public val x: Double, public val y: Double) : PathCommand

    /** A cubic Bézier curve from the current point to ([x], [y]), with control points 1 and 2. */
    public class CubicTo(
        public val x1: Double,
        public val y1: Double,
        public val x2: Double,
        public val y2: Double,
        public val x: Double,
        public val y: Double,
    ) : PathCommand

    public object Close : PathCommand
}

/** One line of a text run, already wrapped and placed by the core. Renderers never re-wrap. */
@MerfolkInternal
public class TextLine(
    /** UTF-16 range of the line in [DrawOp.Text.text], trailing spaces included, `\n` excluded. */
    public val start: Int,
    public val end: Int,
    /** Left edge of the line (lines are centred in the box). */
    public val x: Double,
    /** Baseline, in diagram points. */
    public val baseline: Double,
    /** Width without trailing spaces, as measured. */
    public val width: Double,
    /** The line's paragraph runs right to left, as measured: draw it in that direction from [x]. */
    public val rtl: Boolean = false,
    /** The line ends inside a word too wide for a line of its own: draw a hyphen after its text ([Line.hyphen]). */
    public val hyphen: Boolean = false,
)

/** A draw operation. Fill before stroke; a null paint is not drawn. */
@MerfolkInternal
public sealed interface DrawOp {
    /** The ops of one element. An element may own more than one group (an edge's line and its label). */
    public class Group(public val elementId: String, public val ops: List<DrawOp>) : DrawOp

    public class Path(public val commands: List<PathCommand>, public val fill: ColorRef?, public val stroke: Stroke?) : DrawOp

    /** A rectangle, rounded when [cornerRadius] is above 0 (circular corners). */
    public class Rect(
        public val x: Double,
        public val y: Double,
        public val width: Double,
        public val height: Double,
        public val cornerRadius: Double,
        public val fill: ColorRef?,
        public val stroke: Stroke?,
    ) : DrawOp

    public class Ellipse(
        public val centerX: Double,
        public val centerY: Double,
        public val radiusX: Double,
        public val radiusY: Double,
        public val fill: ColorRef?,
        public val stroke: Stroke?,
    ) : DrawOp

    /**
     * Measured text. [box] is the measured box; [lines] carry their own positions. [size] is the
     * design size the measurer was given; the measurer applied any font scaling. [weight],
     * [spans] and [direction] are the request's: renderers style runs with [TextSpan.styleRuns].
     * [rotation], when set, turns the text as laid out about a point: a git graph's commit labels, and a
     * quadrant chart's y-axis labels, -90 degrees about the centre of [box]. [box] and [lines] are before
     * the turn.
     */
    public class Text(
        public val text: String,
        public val size: Double,
        public val weight: Int,
        public val color: ColorRef,
        public val box: Box,
        public val lines: List<TextLine>,
        public val spans: List<TextSpan> = emptyList(),
        public val direction: TextDirection = TextDirection.AUTO,
        public val rotation: TextRotation? = null,
    ) : DrawOp
}

/**
 * A turn of a [DrawOp.Text] by [degrees] about ([pivotX], [pivotY]), in diagram points: positive turns
 * clockwise on screen (y grows downwards), as SVG's `rotate()` does. Renderers turn the canvas about
 * the pivot, then draw the text as laid out.
 */
@MerfolkInternal
public class TextRotation(public val degrees: Double, public val pivotX: Double, public val pivotY: Double)

@MerfolkInternal
public enum class ElementKind { NODE, EDGE, CLUSTER }

/** The area that counts as the element for taps. */
@MerfolkInternal
public sealed interface HitShape {
    public class RoundedRect(public val box: Box, public val cornerRadius: Double) : HitShape

    public class Ellipse(public val centerX: Double, public val centerY: Double, public val radiusX: Double, public val radiusY: Double) : HitShape

    /** A closed polygon. */
    public class Polygon(public val points: List<Point>) : HitShape

    /** An open polyline, [halfWidth] either side of the line. */
    public class Polyline(public val points: List<Point>, public val halfWidth: Double) : HitShape
}

/**
 * One row of the element table.
 *
 * @property bounds the element's drawn extent, without shadow.
 * @property labelBounds an edge's label box, hit before the edge line; null for nodes, clusters and unlabelled edges.
 * @property accessibilityOrder reading position, 0 first.
 * @property parent the id of the cluster a node or cluster is directly in; null at the top level and for edges.
 * @property click a node's `click` link or callback, for the host with the tap (never followed); else null.
 * @property tooltip a node's `click` tooltip, or null.
 */
@MerfolkInternal
public class SceneElement(
    public val id: String,
    public val kind: ElementKind,
    public val bounds: Box,
    public val hitShape: HitShape,
    public val labelBounds: Box?,
    public val accessibilityLabel: String,
    public val accessibilityOrder: Int,
    public val parent: String?,
    public val sourceRange: SourceRange,
    public val click: FlowClick? = null,
    public val tooltip: String? = null,
)

/**
 * The part of a scene a view pins to the top of what it shows once the scene's own copy has scrolled
 * out of sight: the ops between [top] and [bottom] (diagram points), drawn again over a band of the
 * `background` colour that spans the scene's width, moved down by how far the scene has scrolled past
 * [top] (and sideways with it). The ops are the same as those in [Scene.ops], so the band looks like
 * the row it repeats.
 */
@MerfolkInternal
public class StickyHeader(public val top: Double, public val bottom: Double, public val ops: List<DrawOp>)

/**
 * The part of a scene a view pins to the left of what it shows once the scene's own copy has scrolled
 * out of sight sideways: the ops between [left] and [right] (diagram points), drawn again over a band
 * of the `background` colour that spans the scene's height, moved right by how far the scene has
 * scrolled past [left] (and up and down with it), at most until [right] reaches the scene's right
 * edge. The ops are the column's: its labels as in [Scene.ops], over its part of the row bands, so
 * the band looks like the column it repeats. A Gantt chart's task names on a phone (layout strategy
 * doc, section 4.4).
 *
 * [corner] is the column's part of [Scene.stickyHeader] (its background and rules, without the header's
 * text), drawn after the column, moved right as the column is and down as the header is, so the
 * header's text never shows over the column and the column never shows over the header.
 */
@MerfolkInternal
public class StickyColumn(
    public val left: Double,
    public val right: Double,
    public val ops: List<DrawOp>,
    public val corner: List<DrawOp> = emptyList(),
)

/**
 * Everything a renderer and a view need. Colours are tokens looked up in [light] or [dark], so a
 * scheme switch is a repaint; element styles (`classDef`, `style`, `linkStyle`) are literals, the same
 * in both.
 */
@MerfolkInternal
public class Scene(
    public val width: Double,
    public val height: Double,
    /** The theme's palettes with the source's `themeVariables` resolved in ([sourceTheme]). */
    public val light: Palette,
    public val dark: Palette,
    /**
     * Groups in draw order: clusters (outer before inner), then edge lines, then cluster titles that
     * an edge runs through, then edge labels, then nodes. Each group is an element's; a sequence
     * diagram's title is a text op outside any group.
     */
    public val ops: List<DrawOp>,
    /** Nodes in model order, then edges in model order, then clusters in model order. */
    public val elements: List<SceneElement>,
    public val report: AdaptationReport,
    /** The diagram's accessibility label: `accTitle`, else the frontmatter `title`; null for none. */
    public val accessibilityTitle: String? = null,
    /** The diagram's accessibility description: `accDescr`; null for none. */
    public val accessibilityDescription: String? = null,
    /**
     * The source's `themeVariables` (theming doc, precedence level 3), for a view to resolve again above
     * its host colours, or to leave out when the host ignores the source theme.
     */
    public val sourceTheme: List<ThemeOverride> = emptyList(),
    /**
     * A band at the top that a view keeps in sight while the diagram scrolls up (a sequence diagram's
     * participant row, a Gantt chart's time axis on a phone), or null. Layout strategy doc, section 4.4.
     */
    public val stickyHeader: StickyHeader? = null,
    /**
     * A band at the left that a view keeps in sight while the diagram scrolls sideways (a Gantt chart's
     * task names on a phone), or null. Drawn over [stickyHeader] where the two meet.
     */
    public val stickyColumn: StickyColumn? = null,
) {
    /** The element at ([x], [y]), within [tolerance] diagram points; see [HitTest]. */
    public fun hitTest(x: Double, y: Double, tolerance: Double): String? = HitTest.hitTest(elements, x, y, tolerance)

    /**
     * The elements in reading order, for screen readers: by [SceneElement.accessibilityOrder], ties
     * (none in a built scene) kept in table order. Views build their accessibility tree from this.
     */
    public fun accessibilityOrder(): List<SceneElement> {
        val order = ArrayList<Int>(elements.size)
        for (i in elements.indices) order.add(i)
        val sorted = order.sortedWith(
            Comparator { a, b ->
                val oa = elements[a].accessibilityOrder
                val ob = elements[b].accessibilityOrder
                if (oa != ob) oa.compareTo(ob) else a.compareTo(b)
            },
        )
        val result = ArrayList<SceneElement>(sorted.size)
        for (i in sorted) result.add(elements[i])
        return result
    }
}
