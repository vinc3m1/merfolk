package com.makeramen.merfolk.android

import com.makeramen.merfolk.core.MermaidZoom

/**
 * Where a diagram is on screen now, reported by `MermaidView.onViewportChange` after it settles and
 * read from `MermaidView.viewport`. Mirrored by MerfolkUIKit's `MermaidViewport`.
 *
 * @property scale the zoom: dp per diagram point, 1 at the natural size.
 * @property visibleBounds the part of the diagram inside the view, in diagram points.
 * @property minScale the smallest [scale] a pinch or `zoomTo` reaches (the initial fit when gestures are off).
 * @property maxScale the largest: `MermaidZoom.maxScale`, never below the initial fit.
 * @property isTransformed true once a gesture or a call moved the diagram from its initial fit; a
 *   reset and a new source clear it.
 * @property isAtRest true at the scale the view rests at (its initial fit), within 1%.
 */
public class MermaidViewport internal constructor(
    public val scale: Double,
    public val visibleBounds: MermaidBounds,
    public val minScale: Double,
    public val maxScale: Double,
    public val isTransformed: Boolean,
    public val isAtRest: Boolean,
) {
    override fun equals(other: Any?): Boolean =
        other is MermaidViewport && scale == other.scale && visibleBounds == other.visibleBounds && minScale == other.minScale &&
            maxScale == other.maxScale && isTransformed == other.isTransformed && isAtRest == other.isAtRest

    override fun hashCode(): Int {
        var result = scale.hashCode()
        result = 31 * result + visibleBounds.hashCode()
        result = 31 * result + minScale.hashCode()
        result = 31 * result + maxScale.hashCode()
        result = 31 * result + isTransformed.hashCode()
        result = 31 * result + isAtRest.hashCode()
        return result
    }

    override fun toString(): String =
        "MermaidViewport(scale=$scale, visible=$visibleBounds, range=$minScale..$maxScale, isTransformed=$isTransformed)"

    internal companion object {
        /** Scales within 1% are the same stop, as on iOS. */
        private const val SAME_SCALE = 1.01

        /** Where [v] has [diagram] in a [width] x [height] px content box. */
        fun of(v: DiagramViewport, diagram: MermaidDiagram, width: Int, height: Int): MermaidViewport {
            val fit = v.fit()
            val left = fit.toDiagramX(0f).coerceIn(0.0, diagram.width)
            val top = fit.toDiagramY(0f).coerceIn(0.0, diagram.height)
            val right = fit.toDiagramX(width.toFloat()).coerceIn(0.0, diagram.width)
            val bottom = fit.toDiagramY(height.toFloat()).coerceIn(0.0, diagram.height)
            val rest = v.baseZoom
            return MermaidViewport(
                v.zoom, MermaidBounds(left, top, right - left, bottom - top), v.minZoom, v.maxZoom, v.isUserTransformed,
                v.zoom <= rest * SAME_SCALE && v.zoom * SAME_SCALE >= rest,
            )
        }
    }
}
