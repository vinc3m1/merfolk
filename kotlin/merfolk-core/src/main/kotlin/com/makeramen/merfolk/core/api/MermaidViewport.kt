package com.makeramen.merfolk.core

// Where a diagram is on screen, and what a view's zoom needs to come back: stable tier. Pure values;
// the views do the maths. Port changes line by line to MermaidViewport.swift.

/**
 * Where a diagram is on screen now, reported by a view after it settles (`MermaidView.onViewportChange`,
 * MerfolkUIKit's `MermaidUIView.onViewportChange`) and read from `MermaidView.viewport`.
 *
 * @property scale the zoom: view dp (points on iOS) per diagram point, 1 at the natural size.
 * @property visibleBounds the part of the diagram inside the view, in diagram points.
 * @property minScale the smallest [scale] a pinch or `zoomTo` reaches (the initial fit unless
 *   `MermaidZoom.gestures` is `MermaidGestures.PAN_AND_ZOOM`).
 * @property maxScale the largest: `MermaidZoom.maxScale`, never below the initial fit (the initial fit
 *   unless the gestures zoom).
 * @property isTransformed true once a gesture or a call moved the diagram from its initial fit; a
 *   reset and a new source clear it.
 * @property isAtRest true at the scale the view rests at (its initial fit), within 1%.
 */
public class MermaidViewport @MerfolkInternal public constructor(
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
}

/**
 * What a view's zoom needs to come back after its view is gone (a screen shown again, a message
 * scrolled back into a list): the [scale] and the diagram point at the centre of the view
 * ([centerX], [centerY], in diagram points). On iOS, `MermaidUIView.viewportSnapshot` makes one and
 * `restoreViewport` puts it back, clamped; on Android, `toBundle()` and
 * `MermaidViewportSnapshot.fromBundle(bundle)` (merfolk-android) keep one in saved state.
 *
 * @property scale view dp (points on iOS) per diagram point.
 * @property centerX the diagram point at the centre of the view, across.
 * @property centerY the same, down.
 */
public class MermaidViewportSnapshot(public val scale: Double, public val centerX: Double, public val centerY: Double) {
    /**
     * A scale above 0 and a finite centre. A restore drops anything else (a corrupt or hand-built
     * snapshot): a NaN would reach the view's zoom and pan. For the views.
     */
    @MerfolkInternal
    public val isValid: Boolean get() = scale > 0.0 && centerX.isFinite() && centerY.isFinite()

    override fun equals(other: Any?): Boolean =
        other is MermaidViewportSnapshot && scale == other.scale && centerX == other.centerX && centerY == other.centerY

    override fun hashCode(): Int {
        var result = scale.hashCode()
        result = 31 * result + centerX.hashCode()
        result = 31 * result + centerY.hashCode()
        return result
    }

    override fun toString(): String = "MermaidViewportSnapshot(scale=$scale, center=($centerX, $centerY))"

    /** Where merfolk-android hangs `MermaidViewportSnapshot.fromBundle`. */
    public companion object
}
