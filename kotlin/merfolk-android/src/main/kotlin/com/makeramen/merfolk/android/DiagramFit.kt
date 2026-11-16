package com.makeramen.merfolk.android

import kotlin.math.ceil

/**
 * How a diagram sits in a view's content box: scaled down to fit, never up past 1x, and centred.
 * Scaling is a view transform, never a re-layout (native architecture doc, section 8, "Sizing").
 *
 * @property scale pixels per diagram point (density times the fit zoom).
 * @property zoom the fit zoom alone, at most 1.
 * @property offsetX left edge of the diagram in the content box, in pixels.
 * @property offsetY top edge of the diagram in the content box, in pixels.
 */
public class DiagramFit(public val scale: Float, public val zoom: Float, public val offsetX: Float, public val offsetY: Float) {
    /** A content-box x in pixels, in diagram points. */
    public fun toDiagramX(x: Float): Double = ((x - offsetX) / scale).toDouble()

    public fun toDiagramY(y: Float): Double = ((y - offsetY) / scale).toDouble()

    /** A diagram x in points, in content-box pixels. */
    public fun toViewX(x: Double): Float = (x * scale).toFloat() + offsetX

    public fun toViewY(y: Double): Float = (y * scale).toFloat() + offsetY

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
         * unbounded when null), and the height that follows from that width.
         */
        @JvmStatic
        public fun desiredSize(width: Double, height: Double, density: Float, maxWidth: Int?): IntArray {
            val naturalWidth = ceil(width * density).toInt()
            val w = if (maxWidth != null && maxWidth < naturalWidth) maxWidth else naturalWidth
            val zoom = if (naturalWidth > 0 && w < naturalWidth) w.toDouble() / (width * density) else 1.0
            val h = ceil(height * density * zoom).toInt()
            return intArrayOf(if (w < 0) 0 else w, if (h < 0) 0 else h)
        }
    }
}
