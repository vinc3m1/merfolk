package com.makeramen.merfolk.compose

import androidx.annotation.MainThread
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import com.makeramen.merfolk.android.DiagramViewport
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidViewportSnapshot
import com.makeramen.merfolk.core.MermaidZoom
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * A [MermaidViewportState] that survives recomposition and, through `rememberSaveable`, activity
 * recreation (rotation, a theme change, process death): the zoom and the diagram point at the
 * centre of the view are saved, and put back once the diagram is laid out again.
 */
@Composable
public fun rememberMermaidViewportState(): MermaidViewportState =
    rememberSaveable(saver = MermaidViewportState.Saver) { MermaidViewportState() }

/**
 * The pan and zoom of one [Mermaid] composable, for hosts that read or set it. Pass it as
 * `Mermaid(..., viewportState = ...)`; with none, `Mermaid()` keeps its own from
 * [rememberMermaidViewportState], saved across activity recreation.
 *
 * The rules are `MermaidView`'s (`kotlin/merfolk-android/README.md`, "Pan and zoom"): zoom and pan
 * are a view transform, so nothing here re-measures, re-lays out or rebuilds the scene. A new source
 * that does not continue the previous one resets the transform, as does [resetZoom]. New content and
 * each call ([resetZoom], [zoomTo], [animateZoomTo], [restore]) stop a fling where it is.
 *
 * [scale], [offset], [minScale], [maxScale] and [isTransformed] are snapshot state: they change on
 * every frame of a gesture, so reading them in composition recomposes that often; read them in a
 * lambda (`derivedStateOf`, `snapshotFlow`, a draw block) to do less. One state belongs to one
 * `Mermaid()` at a time. Main thread only.
 *
 * To hand the zoom to another `Mermaid()` (a full-screen viewer, a row shown again), read [snapshot]
 * and pass it to the other's state: `MermaidViewportState(restoring = snapshot)` or [restore].
 *
 * @param restoring a [snapshot] to put back once the diagram is laid out, clamped; null (the
 *   default), or one whose scale is not above 0 or whose centre is not finite, starts at the initial fit.
 */
@Stable
@MainThread
public class MermaidViewportState(restoring: MermaidViewportSnapshot? = null) {

    /** Zoom relative to the diagram's natural size: 1 draws one diagram point per dp. 1 until the first layout. */
    public var scale: Double by mutableDoubleStateOf(1.0)
        private set

    /** Where the diagram's top-left corner sits in the composable, in pixels: 0 or less on an axis it overflows, centred on one it does not. */
    public var offset: Offset by mutableStateOf(Offset.Zero)
        private set

    /** The smallest [scale] a pinch or [zoomTo] reaches: the whole diagram (the initial fit unless the gestures zoom). */
    public var minScale: Double by mutableDoubleStateOf(1.0)
        private set

    /** The largest [scale] a pinch or [zoomTo] reaches: `MermaidZoom.maxScale`, never below the initial fit. */
    public var maxScale: Double by mutableDoubleStateOf(1.0)
        private set

    /**
     * True once a gesture or a call moved away from the initial fit; [resetZoom], a new source, a new
     * `MermaidZoom.fit` and narrower `MermaidZoom.gestures` clear it.
     */
    public var isTransformed: Boolean by mutableStateOf(false)
        private set

    /** Back to the initial fit, as before the first gesture: no animation, no re-layout. */
    public fun resetZoom() {
        asked = Deferred.NONE
        reset()
    }

    /**
     * The zoom to keep when the diagram goes away (a viewer closed, a row scrolled off): the scale and
     * the diagram point at the centre of the view. Null at the initial fit and before the diagram is
     * laid out, unless a restore is waiting for it (then that one, at the scale of a [zoomTo] asked
     * after it). Not snapshot state: read it when it is needed, as the viewer closes.
     */
    public val snapshot: MermaidViewportSnapshot?
        get() = when {
            !pending.isEmpty -> pending.snapshot
            laidOut -> current()
            else -> null
        }

    /**
     * Puts a [snapshot] back, clamped to the zoom range and the edges: now if the diagram is laid
     * out, else once it is, replacing a [zoomTo] that waits. New content drops it, unless it was asked
     * while no `Mermaid()` showed this state, or since the composition of the one that shows it, or
     * while that one shows no diagram yet (`source = b` and `restore(saved[b])` in one handler, as
     * `MermaidView.setSource` and then `restoreViewport`): then it is for whatever content comes next. Until
     * the next gesture or call, a new size puts it back again. With pan only (`MermaidGestures.PAN`) the zoom stays at the initial fit
     * and only the centre is put back; with no gestures (`MermaidGestures.NONE`), or for a snapshot
     * whose scale is not above 0 or whose centre is not finite, nothing happens. No re-layout.
     */
    public fun restore(snapshot: MermaidViewportSnapshot) {
        if (!snapshot.isValid) return
        stopMotion()
        pending = pending.restoring(snapshot)
        ask(asked.restoring(snapshot))
        val zoom = lastZoom
        if (!laidOut || zoom == null) return
        if (applyPending(zoom)) refresh()
    }

    /**
     * Zooms to [scale] (clamped to [minScale]..[maxScale]) about the centre of the view, at once.
     * Before the diagram is laid out, it is applied when it is, after a restore asked before it (about
     * the restored centre, as with the diagram laid out); new content drops it, unless it was asked
     * while no `Mermaid()` showed this state or since its composition, as for [restore]. Does nothing
     * unless the gestures are `MermaidGestures.PAN_AND_ZOOM` (the range is then just the initial fit),
     * or for NaN.
     */
    public fun zoomTo(scale: Double) {
        if (scale.isNaN()) return
        stopMotion()
        ask(asked.zooming(scale))
        if (!laidOut) {
            pending = pending.zooming(scale)
            return
        }
        if (viewport.zoomTo(scale, width / 2.0, height / 2.0)) changed()
    }

    /**
     * [zoomTo], animated over 250 ms as a double tap is. Returns when the animation ends, is
     * interrupted by a gesture or another call, or the diagram leaves the screen; cancelling the
     * caller stops it where it is. Before the diagram is laid out, the same as [zoomTo].
     */
    public suspend fun animateZoomTo(scale: Double) {
        if (scale.isNaN()) return
        val scope = animationScope
        if (scope == null || !laidOut) {
            zoomTo(scale)
            return
        }
        val job = launchZoomAnimation(scope, scale, width / 2f, height / 2f) ?: return
        ask(asked.zooming(scale))
        try {
            job.join()
        } finally {
            job.cancel() // the caller was cancelled: stop where it is (nothing if it finished)
        }
    }

    // What Mermaid() uses.

    internal val viewport = DiagramViewport()

    /** Changes on every move; only the draw and the placement of the semantics children read it. */
    internal var version by mutableIntStateOf(0)

    /** Whether each axis pans now; read in composition to enable the scrollables, so kept apart from [version]. */
    internal var pansHorizontally by mutableStateOf(false)
    internal var pansVertically by mutableStateOf(false)

    /** The composable's size in pixels, set by its measure. */
    internal var width = 0
    internal var height = 0

    /** The composable's scope, for zoom animations: it has the frame clock they need. */
    internal var animationScope: CoroutineScope? = null

    private var zoomJob: Job? = null
    private var laidOut = false
    private var pending: Deferred = restoring?.takeIf { it.isValid }?.let { Deferred.NONE.restoring(it) } ?: Deferred.NONE

    /**
     * What the host asked that no composition of a `Mermaid()` showing this state has seen, by
     * [pending]'s rule: asked while none showed it (also [restoring]), or since the last that showed a
     * diagram. It is for the content that composition shows, whatever it is: the SwiftUI state hands
     * what it was asked with no view to its next view, and a call made in the same handler as a new
     * source (which the composable sees only at its next composition, maybe from a placeholder) is
     * for that source, as `MermaidView.setSource` and then `restoreViewport` are. New content drops the rest of [pending] (the transform kept for
     * the content that left, what was asked for it) and starts from this.
     */
    private var asked: Deferred = pending

    /**
     * Read in the composition of the `Mermaid()` that shows this state, so each call ([ask]) brings
     * that composition, which takes what was asked ([onContent]) on the next frame.
     */
    internal var asks by mutableIntStateOf(0)
        private set

    private fun ask(now: Deferred) {
        asked = now
        asks++
    }

    /** The gesture settings of the last [sync], for a [restore] once the diagram is laid out. */
    private var lastZoom: MermaidZoom? = null

    /**
     * The restore last applied (and a zoom asked with it before the layout), until the next move:
     * until then every change of size or diagram puts it back ([place]), as the initial fit is put
     * back before the first gesture.
     */
    private var restoredTo: Deferred? = null

    /** The contents this state has shown, by the one rule for new content ([ContentKey]). */
    private val lineage = ContentLineage()

    /** Counts the contents shown: a new number for each new content, so a touch down on the last can tell. */
    internal val content: Int get() = lineage.generation

    /**
     * Brings the transform up to date with [diagram], the size and the options. Called from measure
     * and draw, so it never bumps [version]: they already show the result.
     */
    internal fun sync(diagram: MermaidDiagram, density: Float, fontSize: Double, zoom: MermaidZoom): DiagramViewport {
        lastZoom = zoom
        var moved = viewport.update(diagram, density, width, height, fontSize, zoom)
        // A new fit or narrower gestures went back to the initial fit: the restore is over too.
        if (!viewport.isUserTransformed) restoredTo = null
        val r = restoredTo
        val sized = width > 0 && height > 0 && diagram.width > 0.0 && diagram.height > 0.0
        // Never in a 0 x 0 view, and again on the size back after one (a list sizing a row to 0 for a
        // moment), as on MermaidView: [restoredTo] outlives that frame, and only a move ends it.
        if (moved && r != null && sized && zoom.pans) place(r)
        if (!laidOut && sized) {
            laidOut = true
            if (applyPending(zoom)) moved = true
        } else if (laidOut && !sized) {
            // Measured to nothing (a list sizing a row to 0 for a moment): calls wait for a size again,
            // as on MermaidView, rather than zoom about the corner of a 0 x 0 view.
            laidOut = false
        }
        if (moved) refresh()
        return viewport
    }

    /** A gesture or an action moved the transform. */
    internal fun changed() {
        restoredTo = null
        version++
        refresh()
    }

    /**
     * A `Mermaid()` that shows this state was composed, with [key]'s content (null: no diagram yet).
     * New content ([ContentKey.continues]: for a source a new id, or with none a source that does not
     * continue the last; for a given diagram another one, unless both come from one source's stream)
     * resets the transform and starts from what was asked since the last composition; otherwise what
     * was asked is this content's, applied or waiting in [pending]. With no diagram yet (a placeholder,
     * or an error with none), what was asked waits on for the diagram that comes, as on `MermaidView`:
     * `source = b` and `restore(saved[b])` with `b` not in the caches show a placeholder first.
     */
    internal fun onContent(key: ContentKey?) {
        if (key == null) return
        val waiting = asked
        asked = Deferred.NONE
        if (!lineage.show(key)) return
        reset()
        pending = waiting
        // Calls wait for the new content's layout.
        laidOut = false
    }

    /** Back to the initial fit, with nothing waiting. */
    private fun reset() {
        pending = Deferred.NONE
        stopMotion()
        viewport.reset()
        changed()
    }

    /**
     * The diagram left the screen: calls wait for the next layout. The transform is kept as a
     * restore waiting for that layout, so it is also saved while no `Mermaid()` shows this state
     * (a hoisted state whose row scrolled off, a tab not shown), as SwiftUI's state keeps it.
     */
    internal fun detach() {
        stopZoomAnimation()
        if (laidOut && pending.isEmpty) pending = current()?.let { Deferred.NONE.restoring(it) } ?: Deferred.NONE
        laidOut = false
        restoredTo = null
        animationScope = null
    }

    internal fun stopZoomAnimation() {
        zoomJob?.cancel()
        zoomJob = null
    }

    /**
     * Stops the fling of the `Mermaid()` that shows this state, where it is; set by that composable
     * while it shows it.
     */
    internal var stopFling: (() -> Unit)? = null

    /**
     * Stops a zoom animation and a fling where they are, as `MermaidView`'s calls and new content
     * do: what comes after them starts from rest (new content at its initial fit, a restore where it
     * was put).
     */
    private fun stopMotion() {
        stopZoomAnimation()
        stopFling?.invoke()
    }

    /** Animates the zoom to [target] (clamped) about ([focusX], [focusY]) in [scope]; null when it is there already. */
    internal fun launchZoomAnimation(scope: CoroutineScope, target: Double, focusX: Float, focusY: Float): Job? {
        if (target.isNaN()) return null
        stopMotion()
        val start = viewport.zoom
        val end = target.coerceIn(viewport.minZoom, viewport.maxZoom)
        if (abs(end - start) < 1e-9) return null
        val job = scope.launch {
            animate(0f, 1f, animationSpec = tween(ZOOM_ANIMATION_MS)) { fraction, _ ->
                viewport.zoomTo(start + (end - start) * fraction, focusX.toDouble(), focusY.toDouble())
                changed()
            }
        }
        zoomJob = job
        return job
    }

    /**
     * Applies what waits ([Deferred]) once there is a layout: a restore (and then a zoom asked after
     * it, about the centre of the view, as on screen) where a touch can move the diagram, else an
     * early [zoomTo] where it can zoom. True when it moved.
     */
    private fun applyPending(zoom: MermaidZoom): Boolean {
        val p = pending
        if (p.isEmpty) return false
        pending = Deferred.NONE
        if (!zoom.pans) return false
        if (p.restore != null) {
            val moved = place(p)
            restoredTo = if (viewport.isUserTransformed) p else null
            return moved
        }
        val scale = p.zoom ?: return false
        if (!zoom.zooms || !viewport.zoomTo(scale, width / 2.0, height / 2.0)) return false
        // A move, as a zoom on a laid-out diagram is: a restore put back before it is over.
        restoredTo = null
        return true
    }

    /**
     * [asked]'s restore placed, then its zoom about the centre of the view, as the same calls give on
     * screen: a zoom after a restore whose centre an edge clamped goes about the clamped centre. True
     * when it moved.
     */
    private fun place(asked: Deferred): Boolean {
        val r = asked.restore ?: return false
        val placed = place(r)
        val z = asked.zoom ?: return placed
        val zoomed = viewport.zoomTo(z, width / 2.0, height / 2.0)
        return placed || zoomed
    }

    /** [snapshot]'s zoom, clamped, with its centre point at the centre of the view, clamped. True when it moved. */
    private fun place(snapshot: MermaidViewportSnapshot): Boolean {
        val zoomed = viewport.zoomTo(snapshot.scale, 0.0, 0.0)
        val s = viewport.scale
        val panned = viewport.panTo(width / 2.0 - snapshot.centerX * s, height / 2.0 - snapshot.centerY * s)
        return zoomed || panned
    }

    private fun refresh() {
        val v = viewport
        scale = v.zoom
        offset = Offset(v.panX.toFloat(), v.panY.toFloat())
        minScale = v.minZoom
        maxScale = v.maxZoom
        isTransformed = v.isUserTransformed
        val h = v.overflowsHorizontally
        val vert = v.overflowsVertically
        if (pansHorizontally != h) pansHorizontally = h
        if (pansVertically != vert) pansVertically = vert
    }

    /** The transform on screen as a snapshot, or null at the initial fit (nothing to keep). */
    private fun current(): MermaidViewportSnapshot? {
        val v = viewport
        val s = v.scale
        if (!v.isUserTransformed || width <= 0 || height <= 0 || !(s > 0.0) || !v.zoom.isFinite()) return null
        return MermaidViewportSnapshot(v.zoom, (width / 2.0 - v.panX) / s, (height / 2.0 - v.panY) / s)
    }

    /**
     * What is saved: nothing at the initial fit; else the zoom and the diagram point at the view's
     * centre ([snapshot]). A zoom waiting for the first layout is saved only with a restore waiting
     * before it, as on iOS (alone it has no centre).
     */
    private fun saved(): List<Float> {
        val s = snapshot ?: return emptyList()
        return listOf(s.scale.toFloat(), s.centerX.toFloat(), s.centerY.toFloat())
    }

    /**
     * A restore and a zoom asked before the first layout, and the one rule every view keeps them by
     * (`MermaidView`'s `pendingRestore` and `pendingScale`; iOS's `DeferredViewport`). The outcome is
     * what the same calls give with the diagram laid out, where a zoom goes about the centre of the
     * view: a restore replaces whatever waits (it sets the scale and the centre both); a zoom
     * replaces a waiting zoom, and goes on a waiting restore: the restore is placed (its centre
     * clamped at its own scale), then the zoom goes about the centre of the view. Both are then put
     * back so, again at each new size until the next move.
     */
    private class Deferred(val restore: MermaidViewportSnapshot?, val zoom: Double?) {
        val isEmpty: Boolean get() = restore == null && zoom == null

        fun restoring(snapshot: MermaidViewportSnapshot) = Deferred(snapshot, null)

        fun zooming(scale: Double) = Deferred(restore, scale)

        /**
         * The restore at the scale of the zoom asked after it (finite and above 0, as the view clamps
         * it), or null with none: what is saved while both wait. Placed, the restore's centre is
         * clamped at its own scale first, which only the layout can say.
         */
        val snapshot: MermaidViewportSnapshot?
            get() {
                val r = restore ?: return null
                val z = zoom ?: return r
                return MermaidViewportSnapshot(z.coerceIn(Double.MIN_VALUE, Double.MAX_VALUE), r.centerX, r.centerY)
            }

        companion object {
            val NONE = Deferred(null, null)
        }
    }

    public companion object {
        /** Saves the zoom and the diagram point at the view's centre; [rememberMermaidViewportState] uses it. */
        public val Saver: Saver<MermaidViewportState, *> = listSaver(
            save = { it.saved() },
            restore = {
                // A corrupt Bundle (a scale of 0 or less, a centre that is not finite) is dropped.
                val s = if (it.size == 3) MermaidViewportSnapshot(it[0].toDouble(), it[1].toDouble(), it[2].toDouble()) else null
                MermaidViewportState(restoring = s)
            },
        )

        internal const val ZOOM_ANIMATION_MS = 250
    }
}
