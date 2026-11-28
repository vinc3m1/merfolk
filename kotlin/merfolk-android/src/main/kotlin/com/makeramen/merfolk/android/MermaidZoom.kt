package com.makeramen.merfolk.android

/** How a view first fits a diagram (see `kotlin/merfolk-android/README.md`, "Pan and zoom"). */
public enum class MermaidFit {
    /** Scaled down to fit the view's width (and its height when that is bounded), never up past 1x. */
    WIDTH,

    /**
     * Like [WIDTH], but never so small that body text drops below [MermaidZoom.minTextSize]. A
     * diagram that is then wider than the view pans sideways inside it; with `wrap_content` the view
     * grows taller instead of shrinking the diagram further.
     */
    READABLE,
}

/**
 * Pan and zoom for a Mermaid view. Zoom and pan are a view transform: they never re-measure, re-lay
 * out or rebuild the scene (native architecture doc, section 9).
 *
 * Zoom is relative to the diagram's natural size: 1 draws one diagram point per dp.
 *
 * @property fit the initial fit. [MermaidFit.READABLE] by default, so a wide left-to-right chart
 *   keeps legible text and pans; [MermaidFit.WIDTH] shows the whole diagram at any size.
 * @property minTextSize the smallest body text (`MermaidStyle.fontSize`) [MermaidFit.READABLE]
 *   allows, in sp. 11 is Material's smallest type size (`labelSmall`).
 * @property maxZoom the most a pinch or a double tap can enlarge the diagram, relative to its
 *   natural size. Never below the initial fit.
 * @property gestures pinch, double tap, drag and fling. False keeps the initial fit fixed; taps and
 *   accessibility clicks still work, and they fire at once rather than after the double-tap timeout.
 *
 * Immutable. A plain class, not a `data class`, so a later version can add options without breaking
 * hosts: change one with the `with…` functions (`zoom.withFit(MermaidFit.WIDTH)`).
 */
public class MermaidZoom @JvmOverloads constructor(
    public val fit: MermaidFit = MermaidFit.READABLE,
    public val minTextSize: Double = 11.0,
    public val maxZoom: Double = 4.0,
    public val gestures: Boolean = true,
) {
    /** These options with [fit]. */
    public fun withFit(fit: MermaidFit): MermaidZoom = MermaidZoom(fit, minTextSize, maxZoom, gestures)

    /** These options with [minTextSize]. */
    public fun withMinTextSize(minTextSize: Double): MermaidZoom = MermaidZoom(fit, minTextSize, maxZoom, gestures)

    /** These options with [maxZoom]. */
    public fun withMaxZoom(maxZoom: Double): MermaidZoom = MermaidZoom(fit, minTextSize, maxZoom, gestures)

    /** These options with [gestures] on or off. */
    public fun withGestures(gestures: Boolean): MermaidZoom = MermaidZoom(fit, minTextSize, maxZoom, gestures)

    override fun equals(other: Any?): Boolean =
        other is MermaidZoom && fit == other.fit && minTextSize == other.minTextSize && maxZoom == other.maxZoom && gestures == other.gestures

    override fun hashCode(): Int {
        var result = fit.hashCode()
        result = 31 * result + minTextSize.hashCode()
        result = 31 * result + maxZoom.hashCode()
        result = 31 * result + gestures.hashCode()
        return result
    }

    override fun toString(): String = "MermaidZoom(fit=$fit, minTextSize=$minTextSize, maxZoom=$maxZoom, gestures=$gestures)"

    /** The zoom at which body text of [fontSize] is [minTextSize], at most 1 (0 when either is not positive). */
    public fun readableZoom(fontSize: Double): Double {
        if (fontSize <= 0.0 || minTextSize <= 0.0) return 0.0
        val zoom = minTextSize / fontSize
        return if (zoom > 1.0) 1.0 else zoom
    }

    /** The smallest zoom the initial fit may use: [readableZoom] for [MermaidFit.READABLE], else 0. */
    public fun initialFloor(fontSize: Double): Double = if (fit == MermaidFit.READABLE) readableZoom(fontSize) else 0.0

    public companion object {
        /** The whole diagram, scaled down to fit, with no gestures: today's thumbnail behaviour. */
        @JvmField
        public val FIXED: MermaidZoom = MermaidZoom(fit = MermaidFit.WIDTH, gestures = false)
    }
}
