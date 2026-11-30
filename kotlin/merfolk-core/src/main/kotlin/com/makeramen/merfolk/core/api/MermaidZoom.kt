package com.makeramen.merfolk.core

// How a view fits, pans and zooms a diagram: stable tier. Pure values; the views do the maths. Port
// changes line by line to MermaidZoom.swift.

/**
 * How a view first fits a diagram (see `kotlin/merfolk-android/README.md`, "Pan and zoom").
 *
 * An open value, not an enum: a later version adds fits, so a `when` over it keeps an `else`
 * branch. Hosts use the constants; equal by [id].
 *
 * @property id the fit's name: `width`, `readable` or `contain`.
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

        /**
         * As large as fits the view on both axes, up to [MermaidZoom.CONTAIN_MAX_SCALE] (2x) and
         * [MermaidZoom.maxScale]: a small diagram is drawn larger, a large one is scaled down to show
         * whole. For a view with a screen of its own (a full-screen viewer), not a list row. The view
         * takes the width and height it is offered; on an axis with no bound (`wrap_content` in a
         * scrolling parent), the diagram's size at that scale.
         */
        @JvmField
        public val CONTAIN: MermaidFit = MermaidFit("contain")
    }
}

/**
 * Which touches move a diagram in its view (see `kotlin/merfolk-android/README.md`, "Pan and zoom").
 * Whatever the gestures, taps and screen-reader activation work, and screen-reader scrolling and
 * focus pan a diagram larger than its view, so no part of it is out of a screen reader's reach.
 *
 * An open value, not an enum: a `when` over it keeps an `else` branch. Hosts use the constants; equal
 * by [id].
 *
 * @property id the choice's name: `none`, `pan` or `panAndZoom`.
 */
public class MermaidGestures private constructor(public val id: String) {
    override fun equals(other: Any?): Boolean = other is MermaidGestures && id == other.id

    override fun hashCode(): Int = id.hashCode()

    override fun toString(): String = id

    public companion object {
        /** No touch moves the diagram, and every drag goes to the scrolling parent: a picture. */
        @JvmField
        public val NONE: MermaidGestures = MermaidGestures("none")

        /**
         * Drag and fling pan a diagram larger than its view, with no pinch, no double-tap zoom and no
         * zoom actions: the scale stays at the initial fit, and a wide diagram stays reachable.
         */
        @JvmField
        public val PAN: MermaidGestures = MermaidGestures("pan")

        /** Pan, pinch and double-tap zoom, and the zoom actions. The default. */
        @JvmField
        public val PAN_AND_ZOOM: MermaidGestures = MermaidGestures("panAndZoom")
    }
}

/**
 * How many fingers pan a diagram in its view (see `kotlin/merfolk-android/README.md`, "Pan and zoom").
 * Taps, long presses and screen-reader scrolling are the same with either. Ignored with
 * [MermaidGestures.NONE].
 *
 * An open value, not an enum: a `when` over it keeps an `else` branch. Hosts use the constants; equal
 * by [id].
 *
 * @property id the choice's name: `oneFinger` or `twoFingers`.
 */
public class MermaidPan private constructor(public val id: String) {
    override fun equals(other: Any?): Boolean = other is MermaidPan && id == other.id

    override fun hashCode(): Int = id.hashCode()

    override fun toString(): String = id

    public companion object {
        /**
         * One finger pans: a sideways drag on a diagram wider than the view, and an up or down drag on
         * a zoomed one until its edge, are the diagram's; other drags go to the scrolling parent. The
         * default.
         */
        @JvmField
        public val ONE_FINGER: MermaidPan = MermaidPan("oneFinger")

        /**
         * Two fingers pan, and pinch with [MermaidGestures.PAN_AND_ZOOM]; every one-finger drag goes to
         * the scrolling parent, whatever its direction, as with a map in a scrolling page. A list may
         * already have taken the drag when the second finger lands a moment after the first.
         */
        @JvmField
        public val TWO_FINGERS: MermaidPan = MermaidPan("twoFingers")
    }
}

/**
 * Pan and zoom for a Mermaid view: the one gesture value every view takes. Zoom and pan are a view
 * transform: they never re-measure, re-lay out or rebuild the scene (native architecture doc,
 * section 9).
 *
 * The zoom is a scale relative to the diagram's natural size: 1 draws one diagram point per dp. The
 * same words on every view: `scale` for the number, `zoomTo` and `resetZoom` for the calls.
 *
 * @property fit the initial fit. [MermaidFit.READABLE] by default, so a wide left-to-right chart
 *   keeps legible text and pans; [MermaidFit.WIDTH] shows the whole diagram at any size;
 *   [MermaidFit.CONTAIN] fills a view of its own, enlarging a small diagram up to 2x.
 * @property minTextSize the smallest body text (`MermaidStyle.fontSize`) [MermaidFit.READABLE]
 *   allows, in sp (points on iOS). 11 is Material's smallest type size (`labelSmall`).
 * @property gestures which touches move the diagram: [MermaidGestures.PAN_AND_ZOOM] (the default),
 *   [MermaidGestures.PAN] (no zoom, but a diagram larger than the view still pans) or
 *   [MermaidGestures.NONE].
 * @property pan how many fingers pan: [MermaidPan.ONE_FINGER] (the default), or
 *   [MermaidPan.TWO_FINGERS], with which a one-finger drag always goes to the scrolling parent.
 *   Ignored with [MermaidGestures.NONE].
 * @property doubleTap with [MermaidGestures.PAN_AND_ZOOM], whether a double tap zooms: it steps
 *   through the zoom stops, and a single tap waits for the double-tap timeout. False, or any other
 *   [gestures]: no double-tap zoom (nor the View's double-tap-and-drag zoom), and taps fire at once.
 * @property maxScale the most a pinch, a double tap or `zoomTo` can enlarge the diagram, relative to
 *   its natural size. Never below the initial fit.
 *
 * Immutable. A plain class, not a `data class`, so a later version can add options without breaking
 * hosts: change one with the `with…` functions (`zoom.withGestures(MermaidGestures.PAN)`).
 */
public class MermaidZoom @JvmOverloads constructor(
    public val fit: MermaidFit = MermaidFit.READABLE,
    public val minTextSize: Double = DEFAULT_MIN_TEXT_SIZE,
    public val gestures: MermaidGestures = MermaidGestures.PAN_AND_ZOOM,
    public val pan: MermaidPan = MermaidPan.ONE_FINGER,
    public val doubleTap: Boolean = true,
    public val maxScale: Double = DEFAULT_MAX_SCALE,
) {
    /** These options with [fit]. */
    public fun withFit(fit: MermaidFit): MermaidZoom = MermaidZoom(fit, minTextSize, gestures, pan, doubleTap, maxScale)

    /** These options with [minTextSize]. */
    public fun withMinTextSize(minTextSize: Double): MermaidZoom = MermaidZoom(fit, minTextSize, gestures, pan, doubleTap, maxScale)

    /** These options with [gestures]. */
    public fun withGestures(gestures: MermaidGestures): MermaidZoom = MermaidZoom(fit, minTextSize, gestures, pan, doubleTap, maxScale)

    /** These options with [pan]. */
    public fun withPan(pan: MermaidPan): MermaidZoom = MermaidZoom(fit, minTextSize, gestures, pan, doubleTap, maxScale)

    /** These options with [doubleTap]. */
    public fun withDoubleTap(doubleTap: Boolean): MermaidZoom = MermaidZoom(fit, minTextSize, gestures, pan, doubleTap, maxScale)

    /** These options with [maxScale]. */
    public fun withMaxScale(maxScale: Double): MermaidZoom = MermaidZoom(fit, minTextSize, gestures, pan, doubleTap, maxScale)

    override fun equals(other: Any?): Boolean =
        other is MermaidZoom && fit == other.fit && minTextSize == other.minTextSize && gestures == other.gestures &&
            pan == other.pan && doubleTap == other.doubleTap && maxScale == other.maxScale

    override fun hashCode(): Int {
        var result = fit.hashCode()
        result = 31 * result + minTextSize.hashCode()
        result = 31 * result + gestures.hashCode()
        result = 31 * result + pan.hashCode()
        result = 31 * result + doubleTap.hashCode()
        result = 31 * result + maxScale.hashCode()
        return result
    }

    override fun toString(): String =
        "MermaidZoom(fit=$fit, minTextSize=$minTextSize, gestures=$gestures, pan=$pan, doubleTap=$doubleTap, maxScale=$maxScale)"

    /** True unless [gestures] is [MermaidGestures.NONE]: a drag pans a diagram larger than the view. For the views. */
    @MerfolkInternal
    public val pans: Boolean get() = gestures != MermaidGestures.NONE

    /** True with [MermaidGestures.PAN_AND_ZOOM]: pinch, `zoomTo` and the zoom actions zoom. For the views. */
    @MerfolkInternal
    public val zooms: Boolean get() = gestures == MermaidGestures.PAN_AND_ZOOM

    /**
     * True when only two fingers pan ([pans] and [MermaidPan.TWO_FINGERS]): every one-finger drag is
     * the scrolling parent's. For the views.
     */
    @MerfolkInternal
    public val twoFingerPan: Boolean get() = pans && pan == MermaidPan.TWO_FINGERS

    /** True when a double tap zooms ([zooms] and [doubleTap]), so a single tap waits for the double-tap timeout. For the views. */
    @MerfolkInternal
    public val doubleTapZooms: Boolean get() = zooms && doubleTap

    /**
     * True when going from [old] to these options returns a view to its initial fit: a new [fit], or
     * narrower [gestures] (from [MermaidGestures.PAN_AND_ZOOM] to less, or from [MermaidGestures.PAN]
     * to [MermaidGestures.NONE]). For the views.
     */
    @MerfolkInternal
    public fun returnsToFitFrom(old: MermaidZoom): Boolean = fit != old.fit || reach(gestures) < reach(old.gestures)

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
        /** [minTextSize]'s default, in sp. */
        public const val DEFAULT_MIN_TEXT_SIZE: Double = 11.0

        /** [maxScale]'s default. */
        public const val DEFAULT_MAX_SCALE: Double = 4.0

        /**
         * The most [MermaidFit.CONTAIN] enlarges a diagram at rest: 2x, the double-tap close-up of a
         * diagram at its natural size. Body text of 14 is then 28, about the size of the largest
         * system title, so a tiny diagram in a full-screen viewer still reads as a diagram.
         */
        public const val CONTAIN_MAX_SCALE: Double = 2.0

        /** For a diagram in a list row or a message: the readable fit, pan and zoom with one finger, double tap on. Equals `MermaidZoom()`, the views' default. */
        @JvmField
        public val INLINE: MermaidZoom = MermaidZoom()

        /** A picture: the whole diagram scaled down to fit the width, with no gestures, so the list always scrolls and taps fire at once. */
        @JvmField
        public val FIXED: MermaidZoom = MermaidZoom(fit = MermaidFit.WIDTH, gestures = MermaidGestures.NONE, doubleTap = false)

        /** For a diagram on a screen of its own (a full-screen viewer): the [MermaidFit.CONTAIN] fit, pan and zoom with one finger, double tap on. */
        @JvmField
        public val VIEWER: MermaidZoom = MermaidZoom(fit = MermaidFit.CONTAIN)

        /** How far [gestures] reach: 0 for none, 1 to pan, 2 to pan and zoom. */
        private fun reach(gestures: MermaidGestures): Int = when (gestures) {
            MermaidGestures.PAN_AND_ZOOM -> 2
            MermaidGestures.PAN -> 1
            else -> 0
        }
    }
}
