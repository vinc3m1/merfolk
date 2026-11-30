package com.makeramen.merfolk.core

// How a view fits, pans and zooms a diagram: stable tier. Pure values; the views do the maths. Port
// changes line by line to MermaidZoom.swift.

/**
 * How a view first fits a diagram (see `kotlin/merfolk-android/README.md`, "Pan and zoom").
 *
 * An open value, not an enum: a later version adds fits, so a `when` over it keeps an `else`
 * branch. Hosts use the constants; equal by [id].
 *
 * @property id the fit's name: `width` or `readable`.
 */
public class MermaidFit private constructor(public val id: String) {
    override fun equals(other: Any?): Boolean = other is MermaidFit && id == other.id

    override fun hashCode(): Int = id.hashCode()

    override fun toString(): String = id

    public companion object {
        /** Scaled down to fit the view's width (and its height when that is bounded), never up past 1x. */
        @JvmField
        public val WIDTH: MermaidFit = MermaidFit("width")

        /**
         * Like [WIDTH], but never so small that body text drops below [MermaidZoom.minTextSize]. A
         * diagram that is then wider than the view pans sideways inside it; with `wrap_content` the view
         * grows taller instead of shrinking the diagram further. The default.
         */
        @JvmField
        public val READABLE: MermaidFit = MermaidFit("readable")
    }
}

/**
 * Pan and zoom for a Mermaid view. Zoom and pan are a view transform: they never re-measure, re-lay
 * out or rebuild the scene (native architecture doc, section 9).
 *
 * The zoom is a scale relative to the diagram's natural size: 1 draws one diagram point per dp. The
 * same words on every view: `scale` for the number, `zoomTo` and `resetZoom` for the calls.
 *
 * @property fit the initial fit. [MermaidFit.READABLE] by default, so a wide left-to-right chart
 *   keeps legible text and pans; [MermaidFit.WIDTH] shows the whole diagram at any size.
 * @property minTextSize the smallest body text (`MermaidStyle.fontSize`) [MermaidFit.READABLE]
 *   allows, in sp. 11 is Material's smallest type size (`labelSmall`).
 * @property maxScale the most a pinch, a double tap or `zoomTo` can enlarge the diagram, relative to
 *   its natural size. Never below the initial fit. (MerfolkUIKit: `maximumScale`.)
 * @property isEnabled pinch, double tap, drag and fling. False keeps the initial fit fixed; taps and
 *   accessibility clicks still work, and they fire at once rather than after the double-tap timeout.
 *   (MerfolkUIKit: `isZoomEnabled`.)
 *
 * Immutable. A plain class, not a `data class`, so a later version can add options without breaking
 * hosts: change one with the `with…` functions (`zoom.withFit(MermaidFit.WIDTH)`).
 */
public class MermaidZoom @JvmOverloads constructor(
    public val fit: MermaidFit = MermaidFit.READABLE,
    public val minTextSize: Double = 11.0,
    public val maxScale: Double = 4.0,
    public val isEnabled: Boolean = true,
) {
    /** These options with [fit]. */
    public fun withFit(fit: MermaidFit): MermaidZoom = MermaidZoom(fit, minTextSize, maxScale, isEnabled)

    /** These options with [minTextSize]. */
    public fun withMinTextSize(minTextSize: Double): MermaidZoom = MermaidZoom(fit, minTextSize, maxScale, isEnabled)

    /** These options with [maxScale]. */
    public fun withMaxScale(maxScale: Double): MermaidZoom = MermaidZoom(fit, minTextSize, maxScale, isEnabled)

    /** These options with gestures on or off ([isEnabled]). */
    public fun withEnabled(isEnabled: Boolean): MermaidZoom = MermaidZoom(fit, minTextSize, maxScale, isEnabled)

    override fun equals(other: Any?): Boolean =
        other is MermaidZoom && fit == other.fit && minTextSize == other.minTextSize && maxScale == other.maxScale && isEnabled == other.isEnabled

    override fun hashCode(): Int {
        var result = fit.hashCode()
        result = 31 * result + minTextSize.hashCode()
        result = 31 * result + maxScale.hashCode()
        result = 31 * result + isEnabled.hashCode()
        return result
    }

    override fun toString(): String = "MermaidZoom(fit=$fit, minTextSize=$minTextSize, maxScale=$maxScale, isEnabled=$isEnabled)"

    /** The zoom at which body text of [fontSize] is [minTextSize], at most 1 (0 when either is not positive). For the views. */
    @MerfolkInternal
    public fun readableZoom(fontSize: Double): Double {
        if (fontSize <= 0.0 || minTextSize <= 0.0) return 0.0
        val zoom = minTextSize / fontSize
        return if (zoom > 1.0) 1.0 else zoom
    }

    /** The smallest zoom the initial fit may use: [readableZoom] for [MermaidFit.READABLE], else 0. For the views. */
    @MerfolkInternal
    public fun initialFloor(fontSize: Double): Double = if (fit == MermaidFit.READABLE) readableZoom(fontSize) else 0.0

    public companion object {
        /** The whole diagram, scaled down to fit, with no gestures: today's thumbnail behaviour. */
        @JvmField
        public val FIXED: MermaidZoom = MermaidZoom(fit = MermaidFit.WIDTH, isEnabled = false)
    }
}
