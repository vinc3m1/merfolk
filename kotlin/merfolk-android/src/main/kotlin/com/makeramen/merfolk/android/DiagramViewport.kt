package com.makeramen.merfolk.android

import com.makeramen.merfolk.core.MerfolkInternal
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidElementKind
import com.makeramen.merfolk.core.MermaidFit
import com.makeramen.merfolk.core.MermaidZoom
import kotlin.math.abs

/**
 * The pan and zoom of one diagram in one view's content box: plain maths with no Android types,
 * shared by `MermaidView` and the Compose `Mermaid()` so both behave alike. A transform only:
 * nothing here measures, lays out or builds a scene.
 *
 * Zoom 1 is the diagram's natural size (one diagram point per dp). The pan is where the diagram's
 * top-left corner sits in the content box, in pixels: 0 or less on an axis the diagram overflows,
 * centred on an axis it does not. The rules are in `kotlin/merfolk-android/README.md`, "Pan and zoom".
 *
 * Internal tier (`@MerfolkInternal`): for merfolk's own views and tests; it changes without notice.
 */
@MerfolkInternal
public class DiagramViewport {
    private var diagramWidth = 0.0
    private var diagramHeight = 0.0
    private var density = 1.0
    private var viewWidth = 0.0
    private var viewHeight = 0.0
    private var fontSize = 0.0
    private var anchorX = 0.0
    private var anchorY = 0.0
    private var options = MermaidZoom()

    /** The zoom that shows the whole diagram: scaled down to fit the box, never up past 1. */
    public var fitZoom: Double = 1.0
        private set

    /** The smallest zoom with readable body text, but never below [fitZoom] nor above 1. */
    public var readableZoom: Double = 1.0
        private set

    /**
     * As large as the whole diagram fits the box, at most [MermaidZoom.CONTAIN_MAX_SCALE] and
     * [MermaidZoom.maxScale], but never below [fitZoom] ([DiagramFit.containZoom]).
     */
    public var containZoom: Double = 1.0
        private set

    /** The initial fit: [readableZoom] for [MermaidFit.READABLE], [containZoom] for [MermaidFit.CONTAIN], else [fitZoom]. */
    public var baseZoom: Double = 1.0
        private set

    /** The current zoom. */
    public var zoom: Double = 1.0
        private set

    /** The diagram's left edge in the content box, in pixels. */
    public var panX: Double = 0.0
        private set

    /** The diagram's top edge in the content box, in pixels. */
    public var panY: Double = 0.0
        private set

    /** True once a gesture or an action moved away from the initial fit. [reset], a new fit and narrower gestures clear it. */
    public var isUserTransformed: Boolean = false
        private set

    /**
     * Pinch and double tap stop here: the whole diagram ([fitZoom]), or [baseZoom] unless the gestures
     * are [com.makeramen.merfolk.core.MermaidGestures.PAN_AND_ZOOM].
     */
    public val minZoom: Double get() = if (options.zooms && fitZoom < baseZoom) fitZoom else baseZoom

    /** Pinch and double tap stop here: [MermaidZoom.maxScale], but never below [baseZoom]; [baseZoom] without zoom gestures. */
    public val maxZoom: Double get() = if (options.zooms && options.maxScale > baseZoom) options.maxScale else baseZoom

    /** Pixels per diagram point now. */
    public val scale: Double get() = density * zoom

    /** The diagram's drawn size now, in pixels. */
    public val scaledWidth: Double get() = diagramWidth * scale
    public val scaledHeight: Double get() = diagramHeight * scale

    /** True when the diagram is wider (taller) than the content box now, so it pans on that axis. */
    public val overflowsHorizontally: Boolean get() = scaledWidth > viewWidth + EPSILON_PX
    public val overflowsVertically: Boolean get() = scaledHeight > viewHeight + EPSILON_PX

    /**
     * Sets what the transform depends on: the diagram's natural size (dp), the display density, the
     * content box (px), the body font size (for [MermaidFit.READABLE]), the options, and the anchor
     * (diagram points) the initial fit centres on when the diagram overflows: views pass the centre of
     * the first element in reading order, so the chart opens where it starts. Before the first
     * gesture, a change re-places the initial fit; after one, the zoom and pan are kept, clamped,
     * except that a new [MermaidZoom.fit] or narrower [MermaidZoom.gestures]
     * ([MermaidZoom.returnsToFitFrom]) returns to the initial fit and clears [isUserTransformed].
     *
     * @return true when anything changed.
     */
    public fun update(
        diagramWidth: Double,
        diagramHeight: Double,
        density: Float,
        contentWidth: Int,
        contentHeight: Int,
        fontSize: Double,
        options: MermaidZoom,
        anchorX: Double,
        anchorY: Double,
    ): Boolean {
        val d = density.toDouble()
        val w = if (contentWidth < 0) 0.0 else contentWidth.toDouble()
        val h = if (contentHeight < 0) 0.0 else contentHeight.toDouble()
        if (diagramWidth == this.diagramWidth && diagramHeight == this.diagramHeight && d == this.density &&
            w == viewWidth && h == viewHeight && fontSize == this.fontSize && options == this.options &&
            anchorX == this.anchorX && anchorY == this.anchorY
        ) {
            return false
        }
        // Narrower gestures or a new fit go back to the initial fit, as on iOS.
        val dropTransform = options.returnsToFitFrom(this.options)
        this.diagramWidth = diagramWidth
        this.diagramHeight = diagramHeight
        this.density = d
        viewWidth = w
        viewHeight = h
        this.fontSize = fontSize
        this.options = options
        this.anchorX = anchorX
        this.anchorY = anchorY
        computeLevels()
        if (dropTransform) isUserTransformed = false
        if (!isUserTransformed) {
            placeInitial()
        } else {
            zoom = clampZoom(zoom)
            panX = clampX(panX)
            panY = clampY(panY)
        }
        return true
    }

    /**
     * [update] for [diagram], anchored where the chart starts: the centre of the first node in reading
     * order (a subgraph can span the whole diagram, so clusters are passed over), else of the first
     * element, else of the diagram. Reading order follows the flow, so after clamping a left-to-right
     * chart opens at its left edge, a right-to-left one at its right edge, a top-down tree at its root.
     * A diagram with a pinned column (a Gantt chart's task names on a phone) opens with the column in
     * its own place, so nothing starts hidden under it.
     */
    public fun update(
        diagram: MermaidDiagram,
        density: Float,
        contentWidth: Int,
        contentHeight: Int,
        fontSize: Double,
        options: MermaidZoom,
    ): Boolean {
        val elements = diagram.elements
        val first = elements.firstOrNull { it.kind == MermaidElementKind.NODE } ?: elements.firstOrNull()
        val column = diagram.scene.stickyColumn
        val anchorX = when {
            column != null -> (column.left + column.right) / 2.0
            first != null -> first.bounds.left + first.bounds.width / 2.0
            else -> diagram.width / 2.0
        }
        val anchorY = if (first != null) first.bounds.top + first.bounds.height / 2.0 else diagram.height / 2.0
        return update(diagram.width, diagram.height, density, contentWidth, contentHeight, fontSize, options, anchorX, anchorY)
    }

    private fun computeLevels() {
        val naturalWidth = diagramWidth * density
        val naturalHeight = diagramHeight * density
        var fit = 1.0
        if (naturalWidth > 0.0 && viewWidth < naturalWidth) fit = viewWidth / naturalWidth
        if (naturalHeight > 0.0 && viewHeight < naturalHeight * fit) fit = viewHeight / naturalHeight
        if (fit < 0.0) fit = 0.0
        fitZoom = fit
        var readable = options.readableZoom(fontSize)
        if (readable < fit) readable = fit
        readableZoom = readable
        var contain = DiagramFit.containZoom(naturalWidth, naturalHeight, viewWidth, viewHeight, options.maxScale)
        if (contain < fit) contain = fit
        containZoom = contain
        baseZoom = when (options.fit) {
            MermaidFit.READABLE -> readable
            MermaidFit.CONTAIN -> contain
            else -> fit
        }
    }

    /** Back to the initial fit, as before the first gesture. */
    public fun reset() {
        isUserTransformed = false
        placeInitial()
    }

    private fun placeInitial() {
        zoom = baseZoom
        val s = scale
        panX = clampX(viewWidth / 2.0 - anchorX * s)
        panY = clampY(viewHeight / 2.0 - anchorY * s)
    }

    private fun clampZoom(z: Double): Double {
        val lo = minZoom
        val hi = maxZoom
        return if (z < lo) lo else if (z > hi) hi else z
    }

    private fun clampX(x: Double): Double = clampAxis(x, scaledWidth, viewWidth)

    private fun clampY(y: Double): Double = clampAxis(y, scaledHeight, viewHeight)

    private fun clampAxis(p: Double, content: Double, box: Double): Double {
        if (content <= box + EPSILON_PX) return (box - content) / 2.0
        val lo = box - content
        return if (p < lo) lo else if (p > 0.0) 0.0 else p
    }

    /**
     * Zooms to [target] (clamped to [minZoom]..[maxZoom]) keeping the diagram point under ([focusX],
     * [focusY]) in the content box where it is, as far as the edges allow. A NaN [target] does
     * nothing (an infinite one clamps).
     *
     * @return true when the zoom or the pan changed.
     */
    public fun zoomTo(target: Double, focusX: Double, focusY: Double): Boolean {
        if (target.isNaN() || focusX.isNaN() || focusY.isNaN()) return false
        val before = scale
        if (before <= 0.0) return false
        val pointX = (focusX - panX) / before
        val pointY = (focusY - panY) / before
        val oldZoom = zoom
        val oldX = panX
        val oldY = panY
        zoom = clampZoom(target)
        val after = scale
        panX = clampX(focusX - pointX * after)
        panY = clampY(focusY - pointY * after)
        return markIfMoved(oldZoom, oldX, oldY)
    }

    /** Zooms by [factor] about ([focusX], [focusY]); see [zoomTo]. */
    public fun zoomBy(factor: Double, focusX: Double, focusY: Double): Boolean = zoomTo(zoom * factor, focusX, focusY)

    /**
     * Moves the diagram by ([dx], [dy]) pixels, as a finger moves it, as far as the edges allow.
     *
     * @return the part of ([dx], [dy]) that was used; the rest is overscroll.
     */
    public fun panBy(dx: Double, dy: Double): DoubleArray {
        val oldZoom = zoom
        val oldX = panX
        val oldY = panY
        panX = clampX(panX + dx)
        panY = clampY(panY + dy)
        markIfMoved(oldZoom, oldX, oldY)
        return doubleArrayOf(panX - oldX, panY - oldY)
    }

    /** Puts the diagram's top-left corner at ([x], [y]) in the content box, clamped. True when it moved; NaN does nothing. */
    public fun panTo(x: Double, y: Double): Boolean {
        if (x.isNaN() || y.isNaN()) return false
        val oldZoom = zoom
        val oldX = panX
        val oldY = panY
        panX = clampX(x)
        panY = clampY(y)
        return markIfMoved(oldZoom, oldX, oldY)
    }

    private fun markIfMoved(oldZoom: Double, oldX: Double, oldY: Double): Boolean {
        val moved = zoom != oldZoom || panX != oldX || panY != oldY
        if (moved) isUserTransformed = true
        return moved
    }

    /**
     * True when the diagram can move to show more on the right ([direction] > 0) or the left
     * ([direction] < 0): `View.canScrollHorizontally` semantics.
     */
    public fun canPanHorizontally(direction: Int): Boolean {
        if (!overflowsHorizontally) return false
        return if (direction > 0) panX > viewWidth - scaledWidth + EPSILON_PX else panX < -EPSILON_PX
    }

    /** True when the diagram can move to show more below ([direction] > 0) or above ([direction] < 0). */
    public fun canPanVertically(direction: Int): Boolean {
        if (!overflowsVertically) return false
        return if (direction > 0) panY > viewHeight - scaledHeight + EPSILON_PX else panY < -EPSILON_PX
    }

    /** Who takes a one-finger drag: decided once it passes the touch slop, then kept to the end. */
    public enum class Drag {
        /** Still inside the touch slop. */
        UNDECIDED,

        /** Mostly sideways, and the diagram is wider than the view: the view pans (edge glow at the ends). */
        HORIZONTAL,

        /** Mostly up or down, and the zoomed diagram can move that way: the view pans until the edge. */
        VERTICAL,

        /** Anything else, such as a vertical drag at the readable fit: the parent list scrolls. */
        PARENT,
    }

    /** The owner of a one-finger drag that has moved ([dx], [dy]) pixels from where it went down. */
    public fun dragOwner(dx: Double, dy: Double, touchSlop: Double): Drag {
        val ax = abs(dx)
        val ay = abs(dy)
        if (ax <= touchSlop && ay <= touchSlop) return Drag.UNDECIDED
        if (ax >= ay) return if (overflowsHorizontally) Drag.HORIZONTAL else Drag.PARENT
        // A finger moving up (dy < 0) brings in what is below.
        return if (canPanVertically(if (dy < 0.0) 1 else -1)) Drag.VERTICAL else Drag.PARENT
    }

    /** How far the content can scroll right (down) from its left (top) edge, in pixels: a fling's range. */
    public val maxScrollX: Double get() = if (overflowsHorizontally) scaledWidth - viewWidth else 0.0
    public val maxScrollY: Double get() = if (overflowsVertically) scaledHeight - viewHeight else 0.0

    /** The scroll position matching the pan: 0 at the left (top) edge, [maxScrollX] at the right. */
    public val scrollX: Double get() = if (overflowsHorizontally) 0.0 - panX else 0.0
    public val scrollY: Double get() = if (overflowsVertically) 0.0 - panY else 0.0

    /**
     * The zoom a double tap goes to: the first of [fitZoom], [readableZoom] and twice [readableZoom]
     * (at most [maxZoom]) at least 1.2 times the current zoom, or else the smallest. So a double tap
     * steps fit, readable, zoomed, and from anywhere zoomed in (a pinch) goes back to the whole diagram.
     * With [MermaidFit.CONTAIN], [containZoom] is a level too, and the zoomed one is twice the larger
     * of it and [readableZoom], so a small diagram's double tap zooms in from where it rests.
     */
    public fun doubleTapZoom(): Double {
        val levels = doubleTapLevels()
        for (level in levels) if (level >= zoom * DOUBLE_TAP_STEP) return level
        return levels[0]
    }

    /** The distinct double-tap levels, smallest first. */
    public fun doubleTapLevels(): DoubleArray {
        val lo = minZoom
        val hi = maxZoom
        val candidates = if (options.fit == MermaidFit.CONTAIN) {
            val top = if (containZoom > readableZoom) containZoom else readableZoom
            doubleArrayOf(fitZoom, readableZoom, containZoom, top * 2.0)
        } else {
            doubleArrayOf(fitZoom, readableZoom, readableZoom * 2.0)
        }
        val out = ArrayList<Double>(candidates.size)
        for (c in candidates) {
            val z = if (c < lo) lo else if (c > hi) hi else c
            if (out.none { abs(it - z) <= it * LEVEL_TOLERANCE }) out.add(z)
        }
        out.sort()
        return out.toDoubleArray()
    }

    /**
     * Pans the least distance that brings the diagram rectangle ([left], [top], [width], [height],
     * in diagram points) into the content box, or its top-left part when it is larger.
     *
     * @return true when the pan changed.
     */
    public fun reveal(left: Double, top: Double, width: Double, height: Double): Boolean {
        val s = scale
        val x0 = panX + left * s
        val x1 = x0 + width * s
        val y0 = panY + top * s
        val y1 = y0 + height * s
        var dx = 0.0
        var dy = 0.0
        if (x1 - x0 > viewWidth || x0 < 0.0) dx = -x0 else if (x1 > viewWidth) dx = viewWidth - x1
        if (y1 - y0 > viewHeight || y0 < 0.0) dy = -y0 else if (y1 > viewHeight) dy = viewHeight - y1
        if (dx == 0.0 && dy == 0.0) return false
        return panTo(panX + dx, panY + dy)
    }

    /** A snapshot of the transform for drawing and hit testing. */
    public fun fit(): DiagramFit = DiagramFit(scale.toFloat(), zoom.toFloat(), panX.toFloat(), panY.toFloat())

    override fun toString(): String = "DiagramViewport(zoom=$zoom, pan=($panX, $panY), fit=$fitZoom, readable=$readableZoom, contain=$containZoom, base=$baseZoom)"

    private companion object {
        /** Half a pixel: below this a diagram is taken to fit, so rounding never makes it pannable. */
        const val EPSILON_PX = 0.5

        /** Double-tap levels closer than 1 % are one level. */
        const val LEVEL_TOLERANCE = 0.01

        /** A double tap that would zoom in by less than this goes back to the whole diagram instead. */
        const val DOUBLE_TAP_STEP = 1.2
    }
}
