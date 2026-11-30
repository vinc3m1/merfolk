package com.makeramen.merfolk.android

import com.makeramen.merfolk.core.MerfolkInternal
import com.makeramen.merfolk.core.MermaidBounds
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidElement
import com.makeramen.merfolk.core.MermaidFit
import com.makeramen.merfolk.core.MermaidZoom
import kotlin.math.ceil

/**
 * How a diagram sits in a view's content box. [of] is the plain fit: scaled down to fit, never up
 * past 1x, and centred. A view's current transform, zoomed and panned, comes from [DiagramViewport].
 * Scaling is a view transform, never a re-layout (native architecture doc, section 8, "Sizing").
 *
 * @property scale pixels per diagram point (density times [zoom]).
 * @property zoom relative to the natural size: at most 1 from [of], up to `MermaidZoom.maxScale` when zoomed.
 * @property offsetX left edge of the diagram in the content box, in pixels (negative when panned).
 * @property offsetY top edge of the diagram in the content box, in pixels.
 *
 * Internal tier (`@MerfolkInternal`): for merfolk's own views and tests; it changes without notice.
 */
@MerfolkInternal
public class DiagramFit(public val scale: Float, public val zoom: Float, public val offsetX: Float, public val offsetY: Float) {
    /** A content-box x in pixels, in diagram points. */
    public fun toDiagramX(x: Float): Double = ((x - offsetX) / scale).toDouble()

    public fun toDiagramY(y: Float): Double = ((y - offsetY) / scale).toDouble()

    /** A diagram x in points, in content-box pixels. */
    public fun toViewX(x: Double): Float = (x * scale).toFloat() + offsetX

    public fun toViewY(y: Double): Float = (y * scale).toFloat() + offsetY

    /**
     * The element under content-box pixel ([x], [y]), or null. [toleranceDp] is slack on screen: it
     * is divided by the zoom, so a tap is as forgiving at 3x as at 0.5x.
     */
    public fun hitTest(diagram: MermaidDiagram, x: Float, y: Float, toleranceDp: Float): MermaidElement? {
        val z = if (zoom > 0f) zoom else 1f
        return diagram.hitTest(toDiagramX(x), toDiagramY(y), (toleranceDp / z).toDouble())
    }

    /**
     * The element under content-box pixel ([x], [y]) as drawn, with a diagram's pinned header and
     * column ([MermaidDiagram.hasStickyHeader], [MermaidDiagram.hasStickyColumn]) where
     * [SceneRenderer.drawStickyHeader] and [SceneRenderer.drawStickyColumn] draw them for the same
     * [visibleLeft] and [visibleTop]: a tap on a pinned label hits that label's element, and what a
     * pinned band covers is never hit through it (the corner where the two meet hits nothing). Use it
     * in a view that draws the pinned bands. [toleranceDp] as for the other [hitTest].
     */
    public fun hitTest(diagram: MermaidDiagram, x: Float, y: Float, toleranceDp: Float, visibleLeft: Float, visibleTop: Float): MermaidElement? =
        StickyPin.hitTest(diagram, this, x, y, toleranceDp, visibleLeft, visibleTop)

    /**
     * [element]'s box in content-box pixels as left, top, right, bottom, grown about its centre to at
     * least [minSizeDp] on screen on each axis (a straight edge has no width or height).
     */
    public fun viewBounds(element: MermaidElement, minSizeDp: Float): FloatArray {
        val z = if (zoom > 0f) zoom else 1f
        val min = (minSizeDp / z).toDouble()
        val bounds = element.bounds
        var left = bounds.left
        var top = bounds.top
        var w = bounds.width
        var h = bounds.height
        if (w < min) {
            left -= (min - w) / 2.0
            w = min
        }
        if (h < min) {
            top -= (min - h) / 2.0
            h = min
        }
        return floatArrayOf(toViewX(left), toViewY(top), toViewX(left + w), toViewY(top + h))
    }

    /**
     * [element]'s box in content-box pixels, moved by ([dx], [dy]) (a view's padding), as a tap event
     * reports it: [viewBounds] with no minimum size.
     */
    public fun tapBounds(element: MermaidElement, dx: Float = 0f, dy: Float = 0f): MermaidBounds {
        val b = viewBounds(element, 0f)
        val left = b[0] + dx
        val top = b[1] + dy
        val right = b[2] + dx
        val bottom = b[3] + dy
        return MermaidBounds(left.toDouble(), top.toDouble(), (right - left).toDouble(), (bottom - top).toDouble())
    }

    /**
     * [element]'s accessibility box in a [width] x [height] px content box, in whole pixels as left,
     * top, right, bottom: [viewBounds] clipped to the box, at least 1 px each way. An element panned
     * fully out of the box keeps a 1 px sliver at the nearest edge, so swiping through the elements
     * still reaches it. Clipping also keeps a zoomed-in element's box no bigger than the view, which
     * Compose needs: its constraints cannot hold sizes much past 2^15 px.
     */
    public fun accessibilityBox(element: MermaidElement, minSizeDp: Float, width: Int, height: Int): IntArray {
        if (width <= 0 || height <= 0) return intArrayOf(0, 0, 1, 1)
        val b = viewBounds(element, minSizeDp)
        val left = b[0].coerceIn(0f, (width - 1).toFloat()).toInt()
        val top = b[1].coerceIn(0f, (height - 1).toFloat()).toInt()
        val right = b[2].coerceIn(0f, width.toFloat()).toInt().coerceAtLeast(left + 1)
        val bottom = b[3].coerceIn(0f, height.toFloat()).toInt().coerceAtLeast(top + 1)
        return intArrayOf(left, top, right, bottom)
    }

    public companion object {
        /** The fit of a [width] x [height] dp diagram into a [contentWidth] x [contentHeight] px box. */
        @JvmStatic
        public fun of(width: Double, height: Double, density: Float, contentWidth: Int, contentHeight: Int): DiagramFit {
            val naturalWidth = width * density
            val naturalHeight = height * density
            var zoom = 1.0
            if (naturalWidth > 0.0 && contentWidth < naturalWidth) zoom = contentWidth / naturalWidth
            if (naturalHeight > 0.0 && contentHeight < naturalHeight * zoom) zoom = contentHeight / naturalHeight
            if (zoom < 0.0) zoom = 0.0
            val scale = density * zoom
            val offsetX = (contentWidth - naturalWidth * zoom) / 2.0
            val offsetY = (contentHeight - naturalHeight * zoom) / 2.0
            return DiagramFit(scale.toFloat(), zoom.toFloat(), offsetX.toFloat(), offsetY.toFloat())
        }

        /**
         * The content size (px) a diagram asks for: its natural width capped at [maxWidth] (or
         * unbounded when null), and the height that follows from that width. [minZoom] is the
         * smallest zoom the height may assume (`MermaidZoom.initialFloor`, at most 1): a readable
         * diagram too wide for [maxWidth] makes the view taller rather than its text smaller.
         */
        @JvmStatic
        @JvmOverloads
        public fun desiredSize(width: Double, height: Double, density: Float, maxWidth: Int?, minZoom: Double = 0.0): IntArray {
            val naturalWidth = ceil(width * density).toInt()
            val w = if (maxWidth != null && maxWidth < naturalWidth) maxWidth else naturalWidth
            var zoom = if (naturalWidth > 0 && w < naturalWidth) w.toDouble() / (width * density) else 1.0
            if (zoom < minZoom) zoom = if (minZoom > 1.0) 1.0 else minZoom
            val h = ceil(height * density * zoom).toInt()
            return intArrayOf(if (w < 0) 0 else w, if (h < 0) 0 else h)
        }

        /**
         * The content size (px) a view asks for under [zoom] when offered at most [maxWidth] x
         * [maxHeight] px (null: unbounded). [MermaidFit.WIDTH] and [MermaidFit.READABLE] ignore the
         * height: [desiredSize] with [MermaidZoom.initialFloor] of [fontSize]. [MermaidFit.CONTAIN]
         * takes the width and the height it is offered, and on an unbounded side the diagram's size at
         * [containZoom], rounded up.
         */
        @JvmStatic
        public fun desiredSize(width: Double, height: Double, density: Float, maxWidth: Int?, maxHeight: Int?, zoom: MermaidZoom, fontSize: Double): IntArray {
            if (zoom.fit != MermaidFit.CONTAIN) return desiredSize(width, height, density, maxWidth, zoom.initialFloor(fontSize))
            val naturalWidth = width * density
            val naturalHeight = height * density
            val boxWidth = if (maxWidth != null) maxWidth.toDouble() else Double.POSITIVE_INFINITY
            val boxHeight = if (maxHeight != null) maxHeight.toDouble() else Double.POSITIVE_INFINITY
            val contain = containZoom(naturalWidth, naturalHeight, boxWidth, boxHeight, zoom.maxScale)
            val w = maxWidth ?: ceil(naturalWidth * contain).toInt()
            val h = maxHeight ?: ceil(naturalHeight * contain).toInt()
            return intArrayOf(if (w < 0) 0 else w, if (h < 0) 0 else h)
        }

        /**
         * The zoom [MermaidFit.CONTAIN] rests at: a diagram of [naturalWidth] x [naturalHeight] px at
         * zoom 1 as large as fits a [boxWidth] x [boxHeight] px box, at most
         * [MermaidZoom.CONTAIN_MAX_SCALE] and [maxScale], but never below the plain fit (min(1, box /
         * natural) on each axis). A side of [Double.POSITIVE_INFINITY] is unbounded and does not limit
         * it, nor does a side the diagram has no size on; with neither limiting, 1.
         */
        @JvmStatic
        public fun containZoom(naturalWidth: Double, naturalHeight: Double, boxWidth: Double, boxHeight: Double, maxScale: Double): Double {
            var fit = 1.0
            var most = Double.POSITIVE_INFINITY
            if (naturalWidth > 0.0 && boxWidth < Double.POSITIVE_INFINITY) {
                val z = boxWidth / naturalWidth
                if (z < most) most = z
                if (z < fit) fit = z
            }
            if (naturalHeight > 0.0 && boxHeight < Double.POSITIVE_INFINITY) {
                val z = boxHeight / naturalHeight
                if (z < most) most = z
                if (z < fit) fit = z
            }
            if (most == Double.POSITIVE_INFINITY) return 1.0
            if (most > MermaidZoom.CONTAIN_MAX_SCALE) most = MermaidZoom.CONTAIN_MAX_SCALE
            if (most > maxScale) most = maxScale
            if (fit < 0.0) fit = 0.0
            return if (most < fit) fit else most
        }
    }
}

/**
 * Where a scene's sticky header ([com.makeramen.merfolk.core.Scene.stickyHeader], a sequence diagram's
 * participant row, a Gantt chart's axis on a phone) is drawn once the diagram has scrolled up past it,
 * inside the view (zoomed and panned) or with a scrolling parent: pinned to the top of what shows,
 * until the diagram's bottom comes up to it. The same sum, sideways, pins a sticky column
 * ([com.makeramen.merfolk.core.Scene.stickyColumn], a Gantt chart's task names) to the left of what
 * shows. Shared by MermaidView and the Compose `Mermaid`.
 */
internal object StickyPin {
    /**
     * How far down (or right), in diagram points, to draw the band from [top] to [bottom] (or from
     * left to right) so it shows at [visibleTop] (or the left of what shows), or 0 when its own place
     * is in sight. [originY] is where the diagram's top (or left) is drawn and [visibleTop] the top
     * (or left) of what shows, both in the same pixels, [sceneHeight] the scene's height (or width) and
     * [scale] pixels per diagram point.
     */
    @JvmStatic
    fun shift(top: Double, bottom: Double, sceneHeight: Double, originY: Float, scale: Float, visibleTop: Float): Float {
        if (!(scale > 0f)) return 0f
        val natural = originY + (top * scale).toFloat()
        if (natural >= visibleTop) return 0f
        var dy = (visibleTop - natural) / scale
        val most = (sceneHeight - bottom).toFloat()
        if (dy > most) dy = most
        return if (dy > 0f) dy else 0f
    }

    /** [DiagramFit.hitTest] with the pinned bands. */
    @JvmStatic
    fun hitTest(diagram: MermaidDiagram, fit: DiagramFit, x: Float, y: Float, toleranceDp: Float, visibleLeft: Float, visibleTop: Float): MermaidElement? {
        val scene = diagram.scene
        val header = scene.stickyHeader
        val column = scene.stickyColumn
        val dy = if (header == null) 0f else shift(header.top, header.bottom, scene.height, fit.offsetY, fit.scale, visibleTop)
        val dx = if (column == null) 0f else shift(column.left, column.right, scene.width, fit.offsetX, fit.scale, visibleLeft)
        if (dx <= 0f && dy <= 0f) return fit.hitTest(diagram, x, y, toleranceDp)
        val px = fit.toDiagramX(x)
        val py = fit.toDiagramY(y)
        val z = if (fit.zoom > 0f) fit.zoom else 1f
        val tolerance = (toleranceDp / z).toDouble()
        val inHeader = header != null && dy > 0f && py >= header.top + dy && py <= header.bottom + dy
        val inColumn = column != null && dx > 0f && px >= column.left + dx && px <= column.right + dx
        if (inHeader && inColumn) return null
        if (inHeader) {
            val hit = diagram.hitTest(px, py - dy, tolerance) ?: return null
            return hit.takeIf { it.bounds.top <= header.bottom && it.bounds.top + it.bounds.height >= header.top }
        }
        if (inColumn) {
            val hit = diagram.hitTest(px - dx, py, tolerance) ?: return null
            return hit.takeIf { it.bounds.left <= column.right && it.bounds.left + it.bounds.width >= column.left }
        }
        return diagram.hitTest(px, py, tolerance)
    }
}
