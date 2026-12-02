package com.makeramen.merfolk.android

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.Bundle
import android.os.Parcelable
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityEvent
import android.view.animation.DecelerateInterpolator
import android.widget.EdgeEffect
import android.widget.OverScroller
import androidx.annotation.MainThread
import androidx.core.graphics.withClip
import androidx.core.graphics.withRotation
import androidx.core.graphics.withTranslation
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.core.widget.EdgeEffectCompat
import androidx.customview.widget.ExploreByTouchHelper
import com.makeramen.merfolk.core.MerfolkInternal
import com.makeramen.merfolk.core.MermaidAccessibility
import com.makeramen.merfolk.core.MermaidAdaptation
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidElement
import com.makeramen.merfolk.core.MermaidOptions
import com.makeramen.merfolk.core.MermaidPressEvent
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidStrings
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.MermaidTapEvent
import com.makeramen.merfolk.core.MermaidViewport
import com.makeramen.merfolk.core.MermaidViewportSnapshot
import com.makeramen.merfolk.core.MermaidZoom
import com.makeramen.merfolk.core.Tokens
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Draws a Mermaid diagram (native architecture doc, section 8).
 *
 * [setSource] is cheap: the parse of what changed (the view's [MermaidStream] decides whether a
 * statement completed), measuring and layout all run on [Dispatchers.Default]; a source whose
 * diagram was drawn before (a list row scrolled back) is shown on the same frame from the parse and
 * scene caches. One render is in flight at a time; when it finishes, the newest source is rendered
 * and anything in between is skipped. A render is cancelled (inside the core, through its `Control`)
 * when the view leaves the window or its font changes, and restarts on re-attach. One over its work
 * budget fails (`MF3004`), the same on every device; a slow device only shows that it is still
 * drawing ([isDrawing]). States are [MermaidState.Placeholder],
 * [MermaidState.Ready] and [MermaidState.Failed]; a failed render keeps drawing the last good diagram
 * of the same content, never another's (see [setSource]).
 *
 * With `wrap_content` the view takes the diagram's own size, scaled down to fit the width it is
 * offered (never up), but by default never so far that body text drops below 11 sp ([zoom]): a
 * wider diagram pans sideways and the view grows taller. Pinch, double tap, drag and fling zoom and
 * pan as a view transform, never a re-layout ([MermaidZoom.gestures] says which of them do); vertical
 * drags go to a scrolling parent unless the diagram is zoomed in and can move that way. The rules are
 * in `kotlin/merfolk-android/README.md`.
 * A colour-scheme or host-colour change is a repaint only: colours are looked up when drawing.
 *
 * By default ([options]) the diagram is laid out for the view's width: when it would not be
 * readable at that width, the planner tightens its spacing, wraps long labels narrower and turns a
 * left-to-right flowchart to run down, as far as needed (layout strategy doc, section 4.2). It plans
 * per width class, so a small resize only rescales.
 *
 * Main thread only, as every `View`: every property, call and callback.
 */
@MainThread
public class MermaidView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    /**
     * The look. Changing [MermaidStyle.font], [MermaidStyle.fontSize], [MermaidStyle.sourceStyles] or
     * [MermaidStyle.minFontSize] re-renders; anything else, [MermaidStyle.colors] and
     * [MermaidStyle.contrast] included, repaints with the diagram already laid out.
     */
    public var style: MermaidStyle = MermaidStyle()
        set(value) {
            val old = field
            if (old == value) return
            field = value
            if (value.colors != old.colors) UnreadTokens.warn(context, value)
            if (value.changesLayout(old)) {
                replaceMeasurer(StaticLayoutTextMeasurer.create(context, value.font))
                restartRender()
            } else {
                invalidate()
            }
        }

    /**
     * The initial fit and the gestures ([MermaidZoom.INLINE] by default; [MermaidZoom.FIXED] for a
     * picture). Changing it re-measures the view (the readable fit is taller) but never re-renders the
     * diagram, except that a new [MermaidZoom.minTextSize] re-plans an adaptive layout. A new
     * [MermaidZoom.fit], or narrower [MermaidZoom.gestures], returns to the initial fit.
     */
    public var zoom: MermaidZoom = MermaidZoom.INLINE
        set(value) {
            if (field == value) return
            val replan = field.minTextSize != value.minTextSize && options.adaptation == MermaidAdaptation.ADAPTIVE
            // Back at the initial fit, or other gestures: a finger down does nothing more.
            val reset = field.fit != value.fit || field.gestures != value.gestures || field.pan != value.pan || field.doubleTap != value.doubleTap
            // A new fit or narrower gestures go back to the initial fit: nothing asked is applied again.
            if (value.returnsToFitFrom(field)) replayed = Deferred.NONE
            field = value
            if (replan) submit()
            stopMotion()
            if (reset) loseGesture()
            updateDetectors()
            updateZoomActions()
            requestLayout()
            invalidate()
            touchHelper.invalidateRoot()
        }

    /**
     * Whether the diagram is laid out for the view's width ([MermaidAdaptation.ADAPTIVE], the default)
     * or exactly as the source asks ([MermaidAdaptation.AS_AUTHORED]), and the clock a Gantt chart's
     * today line marks ([MermaidOptions.now]; merfolk never reads the clock). A new adaptation
     * renders again; a new clock renders a Gantt chart again, and other diagrams ignore it.
     */
    public var options: MermaidOptions = MermaidOptions()
        set(value) {
            if (field == value) return
            val adaptationChanged = field.adaptation != value.adaptation
            field = value
            if (adaptationChanged) restartRender() else submit()
        }

    /**
     * How TalkBack meets the diagram: [MermaidAccessibility.ELEMENTS] (the default) makes every element
     * a stop of its own; [MermaidAccessibility.SUMMARY] makes the view one stop, read as its summary,
     * with the click "Open" while there is an [onBackgroundTap] (or a click listener), the long click
     * while one is listened for, the zoom actions while the gestures zoom and the scroll actions, and no
     * element nodes: for list rows, so a long chat is not a swipe through every node. A change re-reads
     * the node tree; it never renders.
     */
    public var accessibility: MermaidAccessibility = MermaidAccessibility.ELEMENTS
        set(value) {
            if (field == value) return
            field = value
            touchHelper.invalidateRoot()
        }

    /** True while the view is one screen-reader stop with no element nodes. */
    private val isSummary: Boolean get() = accessibility == MermaidAccessibility.SUMMARY

    /** Called on the main thread when an element is tapped (or clicked through accessibility). */
    public var onTap: ((MermaidTapEvent) -> Unit)? = null
        set(value) {
            val clickable = (field != null) != (value != null)
            field = value
            // Elements are clickable through accessibility only while there is a handler.
            if (clickable) touchHelper.invalidateRoot()
        }

    /**
     * Called on the main thread when a tap hits no element (empty space, or farther than [tapTolerance]
     * from every element) while a diagram is shown, or when a screen reader clicks the view itself
     * (at its centre). The event has the diagram and no element. It waits for the double-tap timeout
     * exactly when [onTap] does (with [MermaidZoom.doubleTap] on and the gestures zooming). Every tap
     * on the diagram, on an element or not, then calls [performClick], so a click listener hears it.
     *
     * The view takes the touch from its start to decide whether it pans, as any clickable child does,
     * so a list row's own listeners do not hear taps on the diagram: forward them, with
     * `view.onBackgroundTap = { row.performClick() }` and `view.onLongPress = { row.performLongClick() }`.
     */
    public var onBackgroundTap: ((MermaidPressEvent) -> Unit)? = null
        set(value) {
            val changed = (field != null) != (value != null)
            field = value
            // The view itself is clickable through accessibility only while something listens.
            if (changed) touchHelper.invalidateRoot()
        }

    /**
     * Called on the main thread when one finger stays down for the long-press timeout without passing
     * the touch slop, on an element (the event's element) or on empty space (none), or when a screen
     * reader long-clicks an element or the view. Then [performLongClick] runs: the long-click listener,
     * or else a context menu registered on the view or a parent (`registerForContextMenu`, on this view
     * or on the RecyclerView). The rest of that touch is neither a tap nor a pan, and the list around
     * the view does not scroll.
     *
     * Long presses are detected only while this is set or the view is long-clickable (a long-click
     * listener or a context menu makes it so); otherwise a long hold is a tap, as on any view. Never on
     * a placeholder, or an error with no diagram: the view then handles touches as a plain `View`,
     * to the end of a touch that began there, even when the diagram lands under the finger.
     */
    public var onLongPress: ((MermaidPressEvent) -> Unit)? = null
        set(value) {
            val changed = (field != null) != (value != null)
            field = value
            if (changed) {
                updateLongPress()
                // The view and its elements are long-clickable through accessibility only while something listens.
                touchHelper.invalidateRoot()
            }
        }

    /** Called on the main thread whenever [state] changes. */
    public var onStateChange: ((MermaidState) -> Unit)? = null

    /** How far outside an element a tap still counts, in dp of the screen (not of the diagram). */
    public var tapTolerance: Float = 12f

    /** What the view shows now. */
    public val state: MermaidState get() = loop.state

    /**
     * True while a render this view asked for has not come back after a second (a slow or busy
     * device): the view shows a small progress indicator and "Drawing…" ([MermaidStrings.drawing]),
     * which TalkBack says once, over what it shows. A placeholder's state says so too
     * ([MermaidState.Placeholder.isDrawing]), and [onStateChange] hears of it; over a diagram (a
     * streamed source's last good one, kept while the next text renders) only this does.
     */
    public val isDrawing: Boolean get() = loop.isDrawing

    /** The source passed to [setSource]; "" after [setDiagram]. */
    public val source: String get() = loop.source

    /** False while the source is still streaming in. */
    public val isComplete: Boolean get() = loop.isComplete

    /**
     * The content id passed to [setSource] or [setDiagram], or null when the source's own lineage
     * tells content apart.
     */
    public val contentId: Any? get() = loop.contentId

    private var measurer = StaticLayoutTextMeasurer.create(context, style.font)
    private var renderer = SceneRenderer(measurer)
    private var scope: CoroutineScope? = null

    /** Which source to show, its content, and the one render in flight. */
    private val loop: MermaidRenderLoop = MermaidRenderLoop(
        object : MermaidRenderLoop.Host {
            override val measurer: StaticLayoutTextMeasurer get() = this@MermaidView.measurer
            override val style: MermaidStyle get() = this@MermaidView.style

            override fun target(): MermaidLayoutTarget? = this@MermaidView.target()

            override fun launch(block: suspend () -> Unit): Job? = scope?.launch { block() }

            override fun stateChanged(old: MermaidState) = this@MermaidView.stateChanged(old)

            override fun drawingChanged() = this@MermaidView.drawingChanged()

            override fun contentChanged() {
                // A fresh view's first content is not new content for a zoom restored before it.
                if (loop.source.isEmpty() && loop.contentId == null && loop.givenDiagram == null) return
                // A finger still down was on the last content: the rest of its gesture does nothing.
                loseGesture()
                // Back to the initial fit, dropping what waits for a diagram.
                resetZoom()
                // Its first settle is reported even where it rests as the last content did (a reused row).
                lastReported = null
            }
        },
    )

    /** The render's work budget and backstop; tests lower them and give the backstop a clock. */
    internal var limits: RenderLimits
        get() = loop.limits ?: RenderLimits.DEFAULT
        set(value) {
            loop.limits = value
        }

    /**
     * A restore ([restoreViewport], or saved instance state) and a zoom ([zoomTo]) asked before the
     * diagram is laid out, and the one rule all four views keep them by (Compose's
     * `MermaidViewportState.Deferred`, iOS's `DeferredViewport`). The outcome is what the same calls
     * give with the diagram on screen, where a zoom goes about the centre of the view: a restore
     * replaces whatever waits (it sets the scale and the centre both); a zoom replaces a waiting
     * zoom, and goes on a waiting restore: the restore is placed (its centre clamped at its own
     * scale), then the zoom goes about the centre of the view ([place]). A restore is then put back
     * as any restore is, from saved state only if it is the same content; [resetZoom] and new
     * content drop both. The view then applies what was asked again at each new size until the next
     * gesture, by the same rule ([replayed]): a restore and the zoom after it, a zoom alone from the initial fit.
     */
    private class Deferred(val restore: SavedZoom?, val zoom: Double?) {
        val isEmpty: Boolean get() = restore == null && zoom == null

        fun restoring(saved: SavedZoom) = Deferred(saved, null)

        fun zooming(scale: Double) = Deferred(restore, scale)

        /**
         * [snapshot] at the scale of the zoom asked after it (finite and above 0, as the view clamps
         * it): what is saved while both wait. Placed, the restore's centre is clamped at its own
         * scale first, which only the final size can say.
         */
        fun scaled(snapshot: MermaidViewportSnapshot): MermaidViewportSnapshot {
            val z = zoom ?: return snapshot
            return MermaidViewportSnapshot(z.coerceIn(Double.MIN_VALUE, Double.MAX_VALUE), snapshot.centerX, snapshot.centerY)
        }

        /** The restore at the scale of the zoom asked after it, or null with none (a zoom alone has no centre). */
        val snapshot: MermaidViewportSnapshot? get() = restore?.let { scaled(it.snapshot) }

        companion object {
            val NONE = Deferred(null, null)
        }
    }

    /** What waits for the diagram to be laid out. */
    private var pending: Deferred = Deferred.NONE

    /**
     * What the calls since the initial fit asked (a restore, and a zoom from code after it, by the
     * rule of [Deferred]), until the next gesture: until then every new size or diagram applies it
     * again, as the initial fit is placed again before the first gesture. The view can still change
     * size after a call, as a list row does when its height follows the diagram it showed at the
     * placeholder's height, and the call then ends where it would have, asked at the final size: a
     * restore at its centre, a zoom alone from the initial fit there, about the centre of the view.
     * iOS's `DiagramViewport.replayed`.
     */
    private var replayed: Deferred = Deferred.NONE

    /** The content width in dp from the last measure (infinite when unbounded); NaN before the first. */
    private var availableWidthDp = Double.NaN

    /** True inside [onMeasure], which measures with the new state itself. */
    private var measuring = false

    private val touchHelper = AccessibilityHelper()

    /** The default error message, laid out for the failure on screen; [drawError] checks its colour, size and width. */
    private var errorLayout: StaticLayout? = null

    // Pan and zoom: a view transform over the diagram, never a re-layout.
    private val transform = DiagramViewport()
    private val gestures = Gestures()
    private val tapDetector = GestureDetector(context, gestures).apply { setIsLongpressEnabled(false) }

    /** False while View's constructor runs, before this view's own fields are set (it may call [setLongClickable]). */
    private var constructed = false
    private val scaleDetector = ScaleGestureDetector(context, gestures)
    private val scroller = OverScroller(context)
    private var velocityTracker: VelocityTracker? = null
    private val edgeLeft = EdgeEffect(context)
    private val edgeRight = EdgeEffect(context)
    private val edgeTop = EdgeEffect(context)
    private val edgeBottom = EdgeEffect(context)
    private var zoomAnimator: ValueAnimator? = null
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFlingVelocity = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private val maxFlingVelocity = ViewConfiguration.get(context).scaledMaximumFlingVelocity
    /** The touch gesture in progress: only a finger down starts one and only [endGesture] ends one. */
    private var gesture: Gesture = Gesture.Idle

    /**
     * The last finger down stopped a fling or a zoom animation, so its tap does not count. Kept
     * past the gesture: the tap is confirmed after the finger lifts, once no double tap can follow.
     */
    private var tapSuppressed = false
    private var zoomInActionId = NO_ID
    private var zoomOutActionId = NO_ID

    /** Background renders started by this view (a source shown from the caches starts none). For tests. */
    @MerfolkInternal
    public val renderCount: Int get() = loop.renderCount

    /** True while a render is in flight. For tests. */
    internal val isRenderInFlight: Boolean get() = loop.isRendering

    /** Times this view drew a diagram. For tests. */
    @MerfolkInternal
    public val drawCount: Int get() = renderer.drawCount

    /** Lines of the default error message last drawn, for tests (bounded however long the message). */
    internal val errorLines: Int get() = errorLayout?.lineCount ?: 0

    /** The colour of the default error message last drawn (0 before one), for tests. */
    internal val errorColor: Int get() = errorLayout?.paint?.color ?: 0

    /** The width the default error message last drawn wraps at, in pixels (0 before one), for tests. */
    internal val errorWrapWidth: Int get() = errorLayout?.width ?: 0

    /** Whether the scale detector's double-tap-and-drag zoom (quick scale) is on, for tests. */
    internal val isQuickScaleEnabled: Boolean get() = scaleDetector.isQuickScaleEnabled

    /** True when no edge is stretched (or glowing), for tests. */
    internal val edgesAtRest: Boolean
        get() = edgeLeft.isFinished && edgeRight.isFinished && edgeTop.isFinished && edgeBottom.isFinished

    /** Ops the last draw of the diagram drew (those inside the clip), for tests. */
    internal val drawnOps: Int get() = renderer.lastDrawnOps

    init {
        ViewCompat.setAccessibilityDelegate(this, touchHelper)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        contentDescription = null
        updateDetectors()
        updateZoomActions()
        RenderPipeline.registerTrimCallbacks(context)
        constructed = true
        updateLongPress()
    }

    /**
     * Also keeps the long-press detection in step: a long-click listener or a context menu (which make
     * the view long-clickable) are heard on the diagram too.
     */
    override fun setLongClickable(longClickable: Boolean) {
        super.setLongClickable(longClickable)
        if (!constructed) return
        updateLongPress()
        touchHelper.invalidateRoot()
    }

    /** True while a long press is listened for: [onLongPress], or a long-clickable view. */
    private val listensForLongPress: Boolean get() = onLongPress != null || isLongClickable

    /** The gesture detector reports a long press only while something listens for one. */
    private fun updateLongPress() {
        tapDetector.setIsLongpressEnabled(listensForLongPress)
    }

    /**
     * Shows [source]. While [isComplete] is false (text still streaming in), only the statements that
     * are complete are drawn, the drawing changes only when one completes, and errors are held back
     * with the last good diagram on screen (section 7). Call it with the whole text so far each time.
     *
     * [contentId] says which piece of content this is (a chat message's id, a document's): the last
     * good diagram is kept behind an error, and the zoom and pan are kept, only within one content.
     * A new id is new content: the previous diagram, its accessibility elements and tap targets go at
     * once, the render in flight is dropped, and the zoom and pan go back to the initial fit, so a
     * recycled list row never shows the previous message's diagram, even when the new source fails.
     * With no id (null), a source that does not continue the previous one (does not start with it)
     * is new content; streaming text that grows is the same content. Pass an id where one content's
     * text changes in the middle (an editor), so its last good diagram stays while the text is broken.
     */
    @JvmOverloads
    public fun setSource(source: String, isComplete: Boolean = true, contentId: Any? = null) {
        loop.setSource(source, isComplete, contentId)
    }

    /**
     * Shows [diagram], one the host already has (another view's, a headless [MermaidDiagram.render]'s),
     * as it was laid out: [state] is [MermaidState.Ready] at once, with no parse, no render and no
     * placeholder. Afterwards [source] is "" and [isComplete] true, and a later [setSource] or [clear]
     * replaces it.
     *
     * A diagram of another stream, or a new [contentId], is new content: the render in flight is
     * dropped and the zoom goes back to the initial fit, unless a [restoreViewport] is waiting (a
     * fresh view's first content keeps it; call it after this one otherwise). A diagram of the same
     * stream as the given one shown (a streamed source's diagrams as it grows, from another view's
     * [diagram] or Compose's `rememberMermaidState`), with the same id, is the same content: the zoom
     * and a gesture in progress are kept, as for a source that grows. A headless
     * [MermaidDiagram.render]'s diagrams are each a stream of their own. The same diagram with the
     * same id again changes nothing.
     *
     * Drawn as laid out: the [style]'s colour scheme, colours and background apply, but its font and
     * font size, the view's width and [options]' adaptation do not, as they would need a new layout;
     * pass the style the diagram was rendered with, since the readable fit reads its font size. Its
     * text is drawn from the diagram's own text layouts, so a second view draws exactly what the
     * first one did.
     */
    @JvmOverloads
    public fun setDiagram(diagram: MermaidDiagram, contentId: Any? = null) {
        loop.setDiagram(diagram, contentId)
    }

    /**
     * Shows nothing, as a new view: forgets the source, the content id, the diagram and the render in
     * flight, and returns to the initial fit. For a list row being recycled, before its next
     * [setSource].
     */
    public fun clear() {
        loop.clear()
    }

    /** The diagram on screen: the ready one, or the last good one behind an error. */
    public val diagram: MermaidDiagram?
        get() = when (val s = state) {
            is MermaidState.Ready -> s.diagram
            is MermaidState.Failed -> s.lastGood
            is MermaidState.Placeholder -> null
        }

    /** The diagram's current placement in the content box, zoom and pan included, or null before one is ready. */
    @MerfolkInternal
    public fun diagramFit(): DiagramFit? = syncViewport()?.fit()

    /** The zoom now: dp per diagram point, 1 at the natural size; 1 before a diagram is on screen. */
    public val scale: Double get() = syncViewport()?.zoom ?: 1.0

    /**
     * True once a gesture or a call moved the diagram from its initial fit. [resetZoom], a new source
     * that does not continue the last, a new [MermaidZoom.fit] and narrower gestures clear it.
     */
    public val isTransformed: Boolean get() = syncViewport()?.isUserTransformed ?: false

    /** Where the diagram is now, or null before one is on screen. */
    public val viewport: MermaidViewport?
        get() {
            val v = syncViewport() ?: return null
            val d = diagram ?: return null
            return viewportOf(v, d, contentWidth(), contentHeight())
        }

    /**
     * Called on the main thread when the diagram settles at a new scale or scroll position: after a
     * pinch, double tap, drag, fling, a zoom from code or a new diagram. Posted, never from inside a
     * layout or a measure pass; several settles before it runs report once, with the latest viewport.
     */
    public var onViewportChange: ((MermaidViewport) -> Unit)? = null

    /**
     * Draw the default error message (the first error and its source line) when a render fails with
     * no earlier diagram to keep. False when the host shows its own, from [onStateChange].
     */
    public var showsErrorMessage: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    /**
     * Zooms to [scale] (clamped to the pinch range, [MermaidViewport.minScale] to
     * [MermaidViewport.maxScale]) about the centre of the view, [animated] over 250 ms or at once.
     * Before a diagram is on screen it is applied, without animation, once one is, after a restore
     * asked before it (about the restored centre); a new source that does not continue the last
     * drops it. Until the next gesture, a new size applies it again (from the initial fit there, or
     * on a restore asked before it), so a zoom asked while the view is still being sized (a list row
     * at the placeholder's height, a diagram just given to [setDiagram]) ends where it would asked at
     * the final size. Nothing happens unless the gestures are
     * [com.makeramen.merfolk.core.MermaidGestures.PAN_AND_ZOOM], or for NaN. A view transform: nothing
     * is laid out again.
     */
    @JvmOverloads
    public fun zoomTo(scale: Double, animated: Boolean = false) {
        if (scale.isNaN()) return
        val v = syncViewport()
        if (v == null || contentWidth() <= 0 || contentHeight() <= 0) {
            pending = pending.zooming(scale)
            return
        }
        // Laid out: a waiting restore was put back (or dropped) above, and this zoom goes on it.
        pending = Deferred.NONE
        // A call stops a fling where it is, even one that does not zoom.
        stopMotion()
        if (!zoom.zooms) return
        // From the initial fit, or on what is applied again, it is applied again at each new size too.
        val replay = if (!v.isUserTransformed || !replayed.isEmpty) replayed.zooming(scale) else Deferred.NONE
        if (animated) {
            if (animateZoomTo(scale, contentWidth() / 2.0, contentHeight() / 2.0)) replayed = replay
            return
        }
        stopMotion()
        if (v.zoomTo(scale, contentWidth() / 2.0, contentHeight() / 2.0)) {
            replayed = replay
            invalidate()
            touchHelper.invalidateRoot()
            settle()
        }
    }

    /**
     * Back to the initial fit, as before the first gesture: at once, or [animated] over 250 ms. A
     * zoom or a restore waiting for the diagram goes too.
     */
    @JvmOverloads
    public fun resetZoom(animated: Boolean = false) {
        pending = Deferred.NONE
        replayed = Deferred.NONE
        stopMotion()
        val v = syncViewport()
        if (animated && v != null && v.isUserTransformed && contentWidth() > 0 && contentHeight() > 0) {
            val started = animateZoomTo(v.baseZoom, contentWidth() / 2.0, contentHeight() / 2.0) { finishReset() }
            if (started) return
        }
        finishReset()
    }

    private fun finishReset() {
        replayed = Deferred.NONE
        transform.reset()
        invalidate()
        touchHelper.invalidateRoot()
        settle()
    }

    private var lastReported: MermaidViewport? = null
    private var settleScheduled = false

    /** Tells [onViewportChange] where the diagram rests, if that changed, once this turn of the main loop is over. */
    private fun settle() {
        if (onViewportChange == null || settleScheduled) return
        settleScheduled = true
        post {
            settleScheduled = false
            val now = viewport ?: return@post
            if (now == lastReported) return@post
            lastReported = now
            onViewportChange?.invoke(now)
        }
    }

    /** A diagram or a size arrived: apply a waiting [zoomTo], and report where the diagram rests. */
    private fun diagramPlaced() {
        val waiting = pending.zoom
        if (waiting != null && diagram != null && contentWidth() > 0 && contentHeight() > 0) zoomTo(waiting)
        settle()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (changed) diagramPlaced()
    }

    /** Brings the viewport up to date with the diagram, the content box and the options. */
    private fun syncViewport(): DiagramViewport? {
        val d = diagram ?: return null
        val moved = transform.update(d, measurer.density, contentWidth(), contentHeight(), style.fontSize, zoom)
        val sized = contentWidth() > 0 && contentHeight() > 0
        val p = pending
        val r = p.restore
        if (r != null && sized) {
            // Only for the content it was saved with, however late the host set the source, and
            // only where a touch can move the diagram (the zoom is clamped to what the gestures allow).
            // At the scale of a zoomTo asked after it, which it takes the place of. Another content's
            // saved zoom is dropped, and a zoom asked after it waits on (diagramPlaced applies it).
            if (r.isFor(source, contentId)) {
                pending = Deferred.NONE
                if (zoom.pans) {
                    place(p)
                    // One that lands on the initial fit leaves the view untransformed, with nothing to keep.
                    replayed = if (transform.isUserTransformed) p else Deferred.NONE
                }
            } else {
                pending = Deferred(null, p.zoom)
            }
        } else if (moved && sized && zoom.pans && !replayed.isEmpty) {
            replay()
        }
        return transform
    }

    /**
     * Applies [replayed] again at the current size: a restore and the zoom asked after it, or a zoom
     * alone from the initial fit ([place]). A zoom from code still animating ends there at once.
     */
    private fun replay() {
        stopMotion()
        place(replayed)
    }

    /** A gesture moved the diagram: from now on its zoom and pan are the reader's, kept at a new size, clamped. */
    private fun userMoved() {
        replayed = Deferred.NONE
    }

    /**
     * What [asked] asks, as the same calls give on screen: its restore placed (or the initial fit,
     * with none), then its zoom about the centre of the view. So a zoom after a restore whose centre
     * an edge clamped goes about the clamped centre.
     */
    private fun place(asked: Deferred) {
        val r = asked.restore
        if (r != null) place(r.snapshot) else transform.reset()
        asked.zoom?.let { transform.zoomTo(it, contentWidth() / 2.0, contentHeight() / 2.0) }
    }

    /** [snapshot]'s zoom, clamped, with its diagram point at the centre of the view, clamped. */
    private fun place(snapshot: MermaidViewportSnapshot) {
        transform.zoomTo(snapshot.scale, 0.0, 0.0)
        val s = transform.scale
        transform.panTo(contentWidth() / 2.0 - snapshot.centerX * s, contentHeight() / 2.0 - snapshot.centerY * s)
    }

    /**
     * The zoom to keep when this view goes away (a screen closed, a row scrolled off, a message shown
     * in a viewer): the scale and the diagram point at the centre of the view. Null at the initial fit
     * and before a diagram is on screen, unless a [restoreViewport] is waiting for one (then that, at
     * the scale of a [zoomTo] asked after it).
     * Pass it to [restoreViewport] on this view or another, or keep it in saved state with
     * [MermaidViewportSnapshot.toBundle].
     */
    public val viewportSnapshot: MermaidViewportSnapshot?
        get() {
            pending.snapshot?.let { return it }
            val v = syncViewport() ?: return null
            val s = v.scale
            if (!v.isUserTransformed || contentWidth() <= 0 || contentHeight() <= 0 || !(s > 0.0) || !v.zoom.isFinite()) return null
            return MermaidViewportSnapshot(v.zoom, (contentWidth() / 2.0 - v.panX) / s, (contentHeight() / 2.0 - v.panY) / s)
        }

    /**
     * Puts a [viewportSnapshot] back, clamped to this view's zoom range and edges: now if a diagram is
     * on screen, else once one is (new content drops it, but a fresh view's first content does not).
     * Until the next gesture or reset, a new size puts it back again (at the scale of a [zoomTo] asked
     * after it, about its centre). With pan only
     * ([com.makeramen.merfolk.core.MermaidGestures.PAN]) the zoom stays at the initial fit and only
     * the centre is put back; with no gestures ([com.makeramen.merfolk.core.MermaidGestures.NONE]),
     * or for a snapshot whose scale is not above 0 or whose centre is not finite, nothing happens. A
     * view transform: nothing is laid out again.
     */
    public fun restoreViewport(snapshot: MermaidViewportSnapshot) {
        if (!snapshot.isValid) return
        // It replaces a zoom waiting for a diagram, as it would with the diagram on screen.
        pending = pending.restoring(SavedZoom(snapshot, null))
        stopMotion()
        if (syncViewport() == null) return
        invalidate()
        touchHelper.invalidateRoot()
        settle()
    }

    /** The zoom and the diagram point at the centre of the view, for this content, or null at the initial fit (nothing to keep). */
    private fun savedZoom(): SavedZoom? {
        // One from saved state keeps its own content's fingerprint, until that content comes.
        pending.restore?.let { if (it.fingerprint != null) return SavedZoom(pending.scaled(it.snapshot), it.fingerprint) }
        val snapshot = viewportSnapshot ?: return null
        return SavedZoom.of(snapshot, source, contentId)
    }

    /**
     * Saves the zoom and pan (the zoom and the diagram point at the centre of the view), so they come
     * back after the activity is recreated. As for any view, the view needs an id for the system to
     * save it. The source is the host's to set again, before or after the state comes back; a
     * different one starts at the initial fit. Only a fingerprint of the content is saved (the
     * source's length and hash, the content id's hash), never its text.
     */
    override fun onSaveInstanceState(): Parcelable {
        val bundle = Bundle()
        bundle.putParcelable(STATE_SUPER, super.onSaveInstanceState())
        savedZoom()?.let {
            val s = it.snapshot
            bundle.putDoubleArray(STATE_TRANSFORM, doubleArrayOf(s.scale, s.centerX, s.centerY))
            bundle.putLongArray(STATE_CONTENT, it.fingerprint)
        }
        return bundle
    }

    override fun onRestoreInstanceState(state: Parcelable?) {
        if (state !is Bundle) {
            super.onRestoreInstanceState(state)
            return
        }
        @Suppress("DEPRECATION")
        super.onRestoreInstanceState(state.getParcelable(STATE_SUPER))
        val t = state.getDoubleArray(STATE_TRANSFORM) ?: return
        val content = state.getLongArray(STATE_CONTENT) ?: return
        if (t.size != 3 || content.size != SavedZoom.FINGERPRINT_SIZE) return
        val snapshot = MermaidViewportSnapshot(t[0], t[1], t[2])
        if (!snapshot.isValid) return
        // Checked against the content when it is put back (the host may set the source later). A zoom
        // the host asked before it (in onCreate, before the state comes back) keeps its scale, as in
        // Compose, where the saved state comes back first and a zoom from an effect goes on it.
        pending = Deferred(SavedZoom(snapshot, content), pending.zoom)
        invalidate()
        touchHelper.invalidateRoot()
    }

    /**
     * What the view's width asks of the layout, or null while an adaptive layout waits for the first
     * measure to know the width.
     */
    private fun target(): MermaidLayoutTarget? = when {
        options.adaptation == MermaidAdaptation.AS_AUTHORED -> options.target(Double.POSITIVE_INFINITY, zoom.minTextSize)
        availableWidthDp.isNaN() -> null
        else -> options.target(availableWidthDp, zoom.minTextSize)
    }

    /** Shows the newest source for the current width class: at once when nothing needs a render. */
    private fun submit() {
        loop.submit()
    }

    /** The measurer, font size or adaptation changed: stop the render in flight and render the newest source again. */
    private fun restartRender() {
        loop.restart()
    }

    /** The loop's state changed from [oldState]: lay out, draw and tell the host. */
    private fun stateChanged(oldState: MermaidState) {
        val newState = state
        val oldDiagram = when (oldState) {
            is MermaidState.Ready -> oldState.diagram
            is MermaidState.Failed -> oldState.lastGood
            is MermaidState.Placeholder -> null
        }
        errorLayout = null
        val d = diagram
        val sizeChanged = d == null || oldDiagram == null || d.width != oldDiagram.width || d.height != oldDiagram.height ||
            oldState.javaClass != newState.javaClass ||
            (oldState is MermaidState.Placeholder && newState is MermaidState.Placeholder && oldState.estimate != newState.estimate)
        contentDescription = when (newState) {
            is MermaidState.Ready -> newState.diagram.contentDescription
            is MermaidState.Failed -> MermaidConfiguration.strings.failure(newState.failure)
            is MermaidState.Placeholder -> null
        }
        if (d == null) {
            stopMotion()
            loseGesture()
        }
        if (d != null && d !== oldDiagram) post { diagramPlaced() }
        if (sizeChanged && !measuring) requestRemeasure()
        invalidate()
        touchHelper.invalidateRoot()
        drawingAccessibility()
        if (measuring) {
            // Not from inside a measure pass: the host hears of it once the pass is over, if it is
            // still the state then (a later one reports itself).
            post { if (state === newState) onStateChange?.invoke(newState) }
        } else {
            onStateChange?.invoke(newState)
        }
    }

    /** [isDrawing] changed while a diagram or a failure shows: the indicator comes or goes, and TalkBack hears of it. */
    private fun drawingChanged() {
        invalidate()
        drawingAccessibility()
    }

    /** Whether TalkBack has been told the view is drawing: said once when it starts, as a polite live region. */
    private var saysDrawing = false

    /**
     * While [isDrawing], the view's node says "Drawing…" ([MermaidStrings.drawing], its state
     * description) as a polite live region, so TalkBack says it once; both go when the render is back.
     */
    private fun drawingAccessibility() {
        val drawing = loop.isDrawing
        if (drawing == saysDrawing) return
        saysDrawing = drawing
        if (drawing) {
            // The region first, so the description's change is announced.
            ViewCompat.setAccessibilityLiveRegion(this, ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE)
            ViewCompat.setStateDescription(this, MermaidConfiguration.strings.drawing)
        } else {
            ViewCompat.setAccessibilityLiveRegion(this, ViewCompat.ACCESSIBILITY_LIVE_REGION_NONE)
            ViewCompat.setStateDescription(this, null)
        }
    }

    /**
     * The size the view asks for changed: [requestLayout], and make sure the request reaches a parent
     * that will measure the view again. `requestLayout()` stops at the first ancestor with a layout
     * already pending, trusting that ancestor's own request went on up. Compose's AndroidView breaks
     * that: its container (AndroidViewsHandler) clears its own flag and re-measures an AndroidView
     * only when a request reaches it. A LazyColumn item measured ahead of time and not yet placed (a
     * prefetch) keeps its AndroidView's layout pending, so a diagram arriving then stopped there, and
     * the row was placed at the placeholder's estimate and stayed so. When the pending ancestors end
     * below a view with none pending, the request goes on from the top of them; in a plain view tree
     * they reach the window, and nothing more is sent.
     */
    private fun requestRemeasure() {
        requestLayout()
        var top: View = this
        var above = parent
        while (above is View && above.isLayoutRequested) {
            top = above
            above = above.parent
        }
        if (top !== this && above is View) top.requestLayout()
    }

    private fun replaceMeasurer(m: StaticLayoutTextMeasurer) {
        measurer = m
        renderer = SceneRenderer(m)
    }

    /** The system's increased-contrast setting, kept while attached ([SystemContrast]). */
    private var systemHigh = false
    private var contrastWatch: (() -> Unit)? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        systemHigh = SystemContrast.isHigh(context)
        contrastWatch = SystemContrast.watch(context) {
            val high = SystemContrast.isHigh(context)
            if (high != systemHigh) {
                systemHigh = high
                invalidate()
            }
        }
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + renderFailures)
        viewTreeObserver.addOnScrollChangedListener(scrollListener)
        loop.attach()
    }

    /**
     * What escapes a render: running out of memory fails that render, and the view goes on (the
     * renders catch it themselves; this is for what they cannot). Anything else is a bug, rethrown.
     */
    private val renderFailures = CoroutineExceptionHandler { _, e ->
        if (e !is OutOfMemoryError) throw e
        loop.renderFailed()
    }

    override fun onDetachedFromWindow() {
        contrastWatch?.invoke()
        contrastWatch = null
        viewTreeObserver.removeOnScrollChangedListener(scrollListener)
        // Cancelling stops the core at its next check; the newest source renders on re-attach.
        loop.cancel()
        scope?.cancel()
        scope = null
        stopMotion()
        velocityTracker?.recycle()
        velocityTracker = null
        super.onDetachedFromWindow()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val m = StaticLayoutTextMeasurer.create(context, style.font)
        if (m.fingerprint != measurer.fingerprint) {
            // Font scale, Bold Text, density or locale changed: a new measurement and layout.
            replaceMeasurer(m)
            restartRender()
        } else {
            // Night mode and the rest: the scene already holds both palettes.
            invalidate()
        }
    }

    private fun isDark(): Boolean = style.isDark(resources.configuration)

    /** True when the view draws with increased contrast: the style's [MermaidStyle.contrast], or the system's setting. */
    public val isHighContrast: Boolean get() = style.isHighContrast(systemHigh)

    private fun contentWidth(): Int = width - paddingLeft - paddingRight

    private fun contentHeight(): Int = height - paddingTop - paddingBottom

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val widthMode = MeasureSpec.getMode(widthMeasureSpec)
        val widthSize = MeasureSpec.getSize(widthMeasureSpec)
        val horizontal = paddingLeft + paddingRight
        val vertical = paddingTop + paddingBottom
        val density = measurer.density
        // The width the layout is planned for. A new width class re-plans now, so a cached diagram
        // for it is measured in this pass. No width (a 0dp weight pass) says nothing about it.
        val available = availableWidth(widthMode == MeasureSpec.UNSPECIFIED, widthSize - horizontal, density.toDouble())
        if (available != null && !(available == availableWidthDp)) {
            val before = target()
            availableWidthDp = available
            if (target() != before) {
                measuring = true
                try {
                    submit()
                } finally {
                    measuring = false
                }
            }
        }
        val d = diagram
        val w: Int
        val h: Int
        if (d == null) {
            // Placeholder and error box: as wide as offered, height from the estimate.
            w = if (widthMode == MeasureSpec.UNSPECIFIED) suggestedMinimumWidth + horizontal else widthSize
            val estimate = when (val s = state) {
                is MermaidState.Placeholder ->
                    if (widthMode == MeasureSpec.UNSPECIFIED) s.estimatedHeight else s.estimatedHeight((w - horizontal).coerceAtLeast(0) / density.toDouble())
                is MermaidState.Failed -> ERROR_HEIGHT_DP
                is MermaidState.Ready -> 0.0
            }
            h = resolveSize((estimate * density).toInt() + vertical, heightMeasureSpec)
        } else {
            val maxContentWidth = if (widthMode == MeasureSpec.UNSPECIFIED) null else (widthSize - horizontal).coerceAtLeast(0)
            // Only the contain fit reads the height: it takes what it is offered.
            val heightMode = MeasureSpec.getMode(heightMeasureSpec)
            val maxContentHeight = if (heightMode == MeasureSpec.UNSPECIFIED) null else (MeasureSpec.getSize(heightMeasureSpec) - vertical).coerceAtLeast(0)
            val size = DiagramFit.desiredSize(d.width, d.height, density, maxContentWidth, maxContentHeight, zoom, style.fontSize)
            w = if (widthMode == MeasureSpec.EXACTLY) widthSize else size[0] + horizontal
            h = resolveSize(size[1] + vertical, heightMeasureSpec)
        }
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val d = diagram
        val dark = isDark()
        if (d != null) {
            val high = isHighContrast
            if (style.drawBackground) renderer.drawBackground(canvas, style, d, dark, width.toFloat(), height.toFloat(), high)
            val fit = diagramFit() ?: return
            canvas.withClip(paddingLeft, paddingTop, width - paddingRight, height - paddingBottom) {
                withTranslation(paddingLeft + fit.offsetX, paddingTop + fit.offsetY) {
                    scale(fit.scale, fit.scale)
                    renderer.draw(this, d, style, dark, high)
                }
                drawStickyHeader(this, d, fit, dark, high)
                drawStickyColumn(this, d, fit, dark, high)
            }
        } else {
            val s = state
            if (s is MermaidState.Failed && showsErrorMessage) drawError(canvas, s, dark)
        }
    }

    /**
     * A sequence diagram's participant row, pinned to the top of what shows once the diagram has
     * scrolled up past it: panned inside the view, or with the view scrolled partly out of a
     * scrolling parent. It moves sideways with the diagram.
     */
    private fun drawStickyHeader(canvas: Canvas, d: MermaidDiagram, fit: DiagramFit, dark: Boolean, high: Boolean) {
        if (!d.hasStickyHeader) return
        // The top of what shows, in content-box pixels: past the padding, and past what a scrolling
        // parent has moved out of sight.
        var visibleTop = 0f
        if (getLocalVisibleRect(visibleRect) && visibleRect.top - paddingTop > visibleTop) visibleTop = (visibleRect.top - paddingTop).toFloat()
        canvas.withTranslation(paddingLeft.toFloat(), paddingTop.toFloat()) {
            renderer.drawStickyHeader(this, d, style, dark, fit, visibleTop, contentWidth().toFloat(), high)
        }
    }

    /**
     * A Gantt chart's task names on a phone, pinned to the left of what shows once the chart has
     * scrolled sideways past them: panned inside the view, or with the view scrolled partly out of a
     * scrolling parent. They move up and down with the chart, under the pinned axis's corner.
     */
    private fun drawStickyColumn(canvas: Canvas, d: MermaidDiagram, fit: DiagramFit, dark: Boolean, high: Boolean) {
        if (!d.hasStickyColumn) return
        var visibleLeft = 0f
        var visibleTop = 0f
        if (getLocalVisibleRect(visibleRect)) {
            if (visibleRect.left - paddingLeft > visibleLeft) visibleLeft = (visibleRect.left - paddingLeft).toFloat()
            if (visibleRect.top - paddingTop > visibleTop) visibleTop = (visibleRect.top - paddingTop).toFloat()
        }
        canvas.withTranslation(paddingLeft.toFloat(), paddingTop.toFloat()) {
            renderer.drawStickyColumn(this, d, style, dark, fit, visibleLeft, visibleTop, contentHeight().toFloat(), high)
        }
    }

    private val visibleRect = Rect()

    /** Redraws the pinned header and column when a scrolling parent moves the view. */
    private val scrollListener = ViewTreeObserver.OnScrollChangedListener {
        val d = diagram
        if (d != null && (d.hasStickyHeader || d.hasStickyColumn)) invalidate()
    }

    override fun draw(canvas: Canvas) {
        super.draw(canvas)
        val stretching = drawEdgeEffects(canvas)
        val spinning = loop.isDrawing && drawingIndicator.draw(
            canvas, paddingLeft.toFloat(), paddingTop.toFloat(), (width - paddingRight).toFloat(), (height - paddingBottom).toFloat(),
            isDark(), state !is MermaidState.Placeholder, MermaidConfiguration.strings.drawing,
        )
        if (stretching || spinning) postInvalidateOnAnimation()
    }

    /** The default "still drawing" mark ([isDrawing]). */
    private val drawingIndicator = DrawingIndicator(this)

    /** The overscroll glow (stretch on Android 12 and later) at each edge pulled past. True while one is still moving. */
    private fun drawEdgeEffects(canvas: Canvas): Boolean {
        val w = width
        val h = height
        var more = false
        if (!edgeLeft.isFinished) {
            canvas.withRotation(270f) {
                translate(-h.toFloat(), 0f)
                edgeLeft.setSize(h, w)
                more = edgeLeft.draw(this) or more
            }
        }
        if (!edgeRight.isFinished) {
            canvas.withRotation(90f) {
                translate(0f, -w.toFloat())
                edgeRight.setSize(h, w)
                more = edgeRight.draw(this) or more
            }
        }
        if (!edgeTop.isFinished) {
            edgeTop.setSize(w, h)
            more = edgeTop.draw(canvas) or more
        }
        if (!edgeBottom.isFinished) {
            canvas.withRotation(180f) {
                translate(-w.toFloat(), -h.toFloat())
                edgeBottom.setSize(w, h)
                more = edgeBottom.draw(this) or more
            }
        }
        return more
    }

    /** The default error UI: the first error and the source line it points at. */
    private fun drawError(canvas: Canvas, failed: MermaidState.Failed, dark: Boolean) {
        val palette = style.palette(dark)
        if (style.drawBackground) {
            palette.color(Tokens.BACKGROUND)?.let {
                val paint = Paint()
                paint.color = SceneRenderer.argb(it)
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            }
        }
        val width = contentWidth()
        if (width <= 0) return
        val color = if (dark) Color.rgb(0xff, 0xb4, 0xab) else Color.rgb(0xb3, 0x26, 0x1e)
        val textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13f, resources.displayMetrics)
        // Laid out once per failure, and again when what it was laid out with changes: a new colour
        // scheme, night mode, font scale, width or padding (none of them a new state).
        val cached = errorLayout?.takeIf { it.width == width && it.paint.color == color && it.paint.textSize == textSize }
        val layout = cached ?: run {
            val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG)
            paint.textSize = textSize
            paint.color = color
            val text = StringBuilder(clip(failed.message, ERROR_MESSAGE_CHARS))
            val range = failed.diagnostics.firstOrNull()?.range
            if (range != null) {
                val line = source.lineSequence().drop(range.startLine - 1).firstOrNull()
                if (line != null) text.append("\n› ").append(clip(line.trimEnd(), ERROR_LINE_CHARS))
            }
            // Bounded, however long the message or the line: a few lines, cut with an ellipsis.
            StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setMaxLines(ERROR_MAX_LINES)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()
                .also { errorLayout = it }
        }
        canvas.withTranslation(paddingLeft.toFloat(), paddingTop.toFloat()) { layout.draw(this) }
    }

    // Touch: taps, double tap, pinch, drag and fling. Every one of them only moves the transform.

    /**
     * The touch gesture in progress, from the first finger down to the last finger up, and a tap
     * waiting out the double-tap timeout after it, as one value: a finger down starts one
     * ([Gesture.Pending]) and [endGesture] ends one; the rest move it from one case to the next. Taps
     * and double taps come from the gesture detector beside it, which holds a waiting tap
     * ([Gesture.TapWaiting]) until it is confirmed.
     */
    private sealed class Gesture {
        /** No finger down. */
        data object Idle : Gesture()

        /**
         * A finger went down with no diagram (a placeholder, or an error with none): the view handles
         * that touch as a plain `View` to its end, even when a diagram lands under the finger, so the
         * platform sees the finger lift or the touch cancelled (a press, a long click, a click).
         */
        data object Platform : Gesture()

        /** One finger down, still inside the touch slop: whose drag it is is not decided yet. */
        class Pending(val pointerId: Int, val downX: Float, val downY: Float) : Gesture()

        /** One finger the view pans with, from where it last was. */
        class Pan(var pointerId: Int, var lastX: Float, var lastY: Float, val mode: PanMode) : Gesture()

        /** A one-finger drag the scrolling parent takes; the view only watches for a second finger. */
        class Parent(val pointerId: Int) : Gesture()

        /**
         * Two or more fingers: zoom about the point between them ([focusX], [focusY]) by how their
         * [span] changes, and pan as that point moves. A pinch to the end of the gesture, never the
         * parent's: the finger left after it pans ([PanMode.AFTER_PINCH]), unless the pinch began in
         * a double tap ([inDoubleTap]).
         */
        class Pinch(var pointerId: Int, val inDoubleTap: Boolean) : Gesture() {
            var focusX = 0f
            var focusY = 0f
            var span = 0f
        }

        /**
         * The second finger down of a double tap: a double tap zoom when it lifts or, dragged, a quick
         * scale about ([focusX], [focusY]) through the scale detector. It never pans. [scaled] once it
         * zoomed, or a pinch came in between ([afterPinch]): no double tap zoom then.
         */
        class DoubleTap(val pointerId: Int, val afterPinch: Boolean) : Gesture() {
            var scaled = afterPinch
            var focusX = 0f
            var focusY = 0f
        }

        /**
         * The content changed or went from under the finger, or the finger long-pressed: what is left
         * of the gesture does nothing.
         */
        data object Lost : Gesture()

        /**
         * The finger lifted from a tap, with the double tap on: the gesture detector confirms it once
         * the double-tap timeout passes with no second finger down ([Gestures.onSingleTapConfirmed]).
         * A finger down in that time decides it there (a double tap, or no tap); new content drops it
         * ([loseGesture]), so the next diagram never hears a tap on the last.
         */
        data object TapWaiting : Gesture()

        /** The finger this gesture follows, or none. */
        val pointer: Int
            get() = when (this) {
                is Pending -> pointerId
                is Pan -> pointerId
                is Parent -> pointerId
                is Pinch -> pointerId
                is DoubleTap -> pointerId
                Idle, Platform, Lost, TapWaiting -> MotionEvent.INVALID_POINTER_ID
            }
    }

    /** How a one-finger [Gesture.Pan] moves the diagram. */
    private enum class PanMode {
        /** A mostly sideways drag on a diagram wider than the view: pans both ways, stretches the side edges, flings. */
        SIDEWAYS,

        /** A mostly vertical drag the zoomed diagram can follow: pans until its edge, then hands the rest to the parent; flings. */
        VERTICAL,

        /** The finger left after a pinch: pans both ways, never hands off to the parent, no fling. */
        AFTER_PINCH,
    }

    // Taps come through the gesture detector, whose callback (tapAt) calls performClick.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            // A new gesture: whatever was left of the last one is over (a waiting tap is the gesture
            // detector's to decide, with this finger).
            gesture = Gesture.Idle
        } else if (gesture === Gesture.Lost) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) gesture = Gesture.Idle
            return true
        } else if (gesture === Gesture.Platform) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) gesture = Gesture.Idle
            return super.onTouchEvent(event)
        }
        val v = syncViewport()
        if (v == null) {
            val handled = super.onTouchEvent(event)
            // The platform's to its end, if it takes it.
            if (action == MotionEvent.ACTION_DOWN && handled) gesture = Gesture.Platform
            return handled
        }
        val pans = zoom.pans
        val zooms = zoom.zooms
        val twoFingers = zoom.twoFingerPan
        if (action == MotionEvent.ACTION_DOWN) {
            // A finger that stops a fling or a zoom animation is not a tap, and keeps the gesture.
            tapSuppressed = !scroller.isFinished || zoomAnimator?.isRunning == true
            // A list intercepts as soon as a drag passes its touch slop, which is also ours: while the
            // diagram can pan at all, hold the list back until this view has decided whose drag it is.
            // With the two-finger pan every one-finger drag is the list's: nothing to hold back until
            // a second finger lands.
            if (!twoFingers && (tapSuppressed || (pans && (v.overflowsHorizontally || v.overflowsVertically)))) {
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            stopMotion()
            gesture = Gesture.Pending(event.getPointerId(0), event.x, event.y)
            velocityTracker?.clear()
            // A view made long-clickable without setLongClickable (in XML) is heard too.
            updateLongPress()
        }
        if (pans) {
            val tracker = velocityTracker ?: VelocityTracker.obtain().also { velocityTracker = it }
            tracker.addMovement(event)
        }
        // Pinch and quick scale only with zoom: without it the detector never sees the touch.
        if (zooms) scaleDetector.onTouchEvent(event)
        tapDetector.onTouchEvent(event)
        if (!pans) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) gesture = lifted()
            return true
        }
        when (action) {
            // Without zoom a second finger is no pinch: the first finger goes on with its drag. With
            // the two-finger pan it starts the two-finger move, which pans (and zooms only with zoom).
            MotionEvent.ACTION_POINTER_DOWN -> if (zooms || twoFingers) pinchDown(event)
            MotionEvent.ACTION_MOVE -> when (val g = gesture) {
                is Gesture.Pinch -> if (event.pointerCount >= 2) pinchMove(g, event, v)
                is Gesture.Pending, is Gesture.Pan -> if (!scaleDetector.isInProgress) dragMove(event, v)
                else -> {}
            }
            MotionEvent.ACTION_POINTER_UP -> if (gesture is Gesture.Pinch) pinchUp(event) else dragPointerUp(event)
            MotionEvent.ACTION_UP -> {
                val g = gesture
                val tracker = velocityTracker
                if (g is Gesture.Pan && g.mode != PanMode.AFTER_PINCH && tracker != null) {
                    tracker.computeCurrentVelocity(1000, maxFlingVelocity.toFloat())
                    val vx = tracker.getXVelocity(g.pointerId)
                    val vy = tracker.getYVelocity(g.pointerId)
                    if (abs(vx) > minFlingVelocity || abs(vy) > minFlingVelocity) fling(v, vx, vy)
                }
                endGesture(lifted())
            }
            MotionEvent.ACTION_CANCEL -> endGesture()
        }
        return true
    }

    /**
     * A second (or later) finger down: from here the gesture is a pinch, whatever the fingers do (with
     * the two-finger pan and no zoom, a pinch that only pans). No drag to decide, so the parent never
     * gets it, and the finger left after it keeps panning.
     */
    private fun pinchDown(event: MotionEvent) {
        parent?.requestDisallowInterceptTouchEvent(true)
        val g = gesture
        val pinch = if (g is Gesture.Pinch) {
            g
        } else {
            // A fling or zoom animation stops when the gesture first turns into a pinch, not when a
            // pinch takes a finger back.
            val pinchedBefore = (g is Gesture.Pan && g.mode == PanMode.AFTER_PINCH) || (g is Gesture.DoubleTap && g.afterPinch)
            if (!pinchedBefore) stopMotion()
            userMoved()
            Gesture.Pinch(g.pointer, inDoubleTap = g is Gesture.DoubleTap).also { gesture = it }
        }
        trackPinch(pinch, event, -1)
    }

    /**
     * A finger lifts while another stays down, and the gesture is no pinch (the gestures only pan): if
     * it is the finger the gesture follows, the gesture follows another from where that one is.
     */
    private fun dragPointerUp(event: MotionEvent) {
        val index = event.actionIndex
        val g = gesture
        if (event.getPointerId(index) != g.pointer) return
        val other = if (index == 0) 1 else 0
        if (other >= event.pointerCount) return
        val id = event.getPointerId(other)
        val x = event.getX(other)
        val y = event.getY(other)
        when (g) {
            is Gesture.Pending -> gesture = Gesture.Pending(id, x, y)
            is Gesture.Pan -> {
                g.pointerId = id
                g.lastX = x
                g.lastY = y
            }
            is Gesture.Parent -> gesture = Gesture.Parent(id)
            else -> {}
        }
    }

    /** A finger of a pinch lifts: the pinch goes on with the others, or the one left pans. */
    private fun pinchUp(event: MotionEvent) {
        val g = gesture as? Gesture.Pinch ?: return
        val index = event.actionIndex
        trackPinch(g, event, index)
        val remaining = if (index == 0) 1 else 0
        if (remaining < event.pointerCount && event.getPointerId(index) == g.pointerId) {
            g.pointerId = event.getPointerId(remaining)
        }
        if (event.pointerCount - 1 >= 2) return
        // One finger left: it pans from where it is (after a double tap's pinch it does nothing).
        val active = event.findPointerIndex(g.pointerId).takeIf { it >= 0 && it != index } ?: remaining
        gesture = if (g.inDoubleTap) {
            Gesture.DoubleTap(event.getPointerId(active), afterPinch = true)
        } else {
            Gesture.Pan(event.getPointerId(active), event.getX(active), event.getY(active), PanMode.AFTER_PINCH)
        }
    }

    /**
     * Two or more fingers moved: zoom by how much their span changed, about the point between them
     * (only when the gestures zoom), and pan as that point moves. From the first move, whatever the
     * span (the platform's scale detector waits for about 27 mm, so a pinch from close fingers would
     * do nothing for a while).
     */
    private fun pinchMove(pinch: Gesture.Pinch, event: MotionEvent, v: DiagramViewport) {
        val lastX = pinch.focusX
        val lastY = pinch.focusY
        val lastSpan = pinch.span
        trackPinch(pinch, event, -1)
        v.panBy((pinch.focusX - lastX).toDouble(), (pinch.focusY - lastY).toDouble())
        // Spans under the touch slop are mostly noise: no zoom from them.
        if (zoom.zooms && lastSpan >= touchSlop && pinch.span >= touchSlop) {
            v.zoomBy((pinch.span / lastSpan).toDouble(), (pinch.focusX - paddingLeft).toDouble(), (pinch.focusY - paddingTop).toDouble())
        }
        invalidate()
    }

    /** The point between the fingers and their span, as `ScaleGestureDetector` measures them; [skip] is a lifting finger's index. */
    private fun trackPinch(pinch: Gesture.Pinch, event: MotionEvent, skip: Int) {
        val count = event.pointerCount
        val fingers = if (skip >= 0) count - 1 else count
        if (fingers <= 0) return
        var sumX = 0f
        var sumY = 0f
        for (i in 0 until count) {
            if (i == skip) continue
            sumX += event.getX(i)
            sumY += event.getY(i)
        }
        val fx = sumX / fingers
        val fy = sumY / fingers
        var devX = 0f
        var devY = 0f
        for (i in 0 until count) {
            if (i == skip) continue
            devX += abs(event.getX(i) - fx)
            devY += abs(event.getY(i) - fy)
        }
        val spanX = devX / fingers * 2f
        val spanY = devY / fingers * 2f
        pinch.focusX = fx
        pinch.focusY = fy
        pinch.span = sqrt(spanX * spanX + spanY * spanY)
    }

    /**
     * One finger moved: decides whose drag it is once past the touch slop, then pans if it is the
     * view's. With the two-finger pan every one-finger drag is the parent's (the finger left after a
     * pinch is a pan already, and keeps panning).
     */
    private fun dragMove(event: MotionEvent, v: DiagramViewport) {
        val g = gesture
        val index = event.findPointerIndex(g.pointer)
        if (index < 0) return
        val x = event.getX(index)
        val y = event.getY(index)
        if (g is Gesture.Pending) {
            val owner = v.dragOwner((x - g.downX).toDouble(), (y - g.downY).toDouble(), touchSlop.toDouble())
            when (if (zoom.twoFingerPan && owner != DiagramViewport.Drag.UNDECIDED) DiagramViewport.Drag.PARENT else owner) {
                DiagramViewport.Drag.UNDECIDED -> {}
                DiagramViewport.Drag.HORIZONTAL -> {
                    // Ours from here: the list must not take it.
                    parent?.requestDisallowInterceptTouchEvent(true)
                    userMoved()
                    gesture = Gesture.Pan(g.pointerId, x, y, PanMode.SIDEWAYS)
                }
                DiagramViewport.Drag.VERTICAL -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    userMoved()
                    gesture = Gesture.Pan(g.pointerId, x, y, PanMode.VERTICAL)
                }
                DiagramViewport.Drag.PARENT -> {
                    // Held back on the way down (not with the two-finger pan); the list takes it on the next move.
                    parent?.requestDisallowInterceptTouchEvent(false)
                    gesture = Gesture.Parent(g.pointerId)
                }
            }
            return
        }
        val pan = g as? Gesture.Pan ?: return
        var dx = x - pan.lastX
        var dy = y - pan.lastY
        pan.lastX = x
        pan.lastY = y
        // A stretched edge springs back before the diagram moves the other way.
        dx = unpull(edgeLeft, dx, width, 1f - y / height.coerceAtLeast(1), true)
        dx = unpull(edgeRight, dx, width, y / height.coerceAtLeast(1), false)
        dy = unpull(edgeTop, dy, height, x / width.coerceAtLeast(1), true)
        dy = unpull(edgeBottom, dy, height, 1f - x / width.coerceAtLeast(1), false)
        val used = v.panBy(dx.toDouble(), dy.toDouble())
        val restX = dx - used[0].toFloat()
        val restY = dy - used[1].toFloat()
        if (v.overflowsHorizontally && abs(restX) >= 1f) {
            if (restX > 0f) {
                EdgeEffectCompat.onPullDistance(edgeLeft, restX / width, 1f - y / height.coerceAtLeast(1))
            } else {
                EdgeEffectCompat.onPullDistance(edgeRight, -restX / width, y / height.coerceAtLeast(1))
            }
        }
        if (pan.mode == PanMode.VERTICAL && abs(restY) >= 1f && abs(used[1]) < 0.5) {
            // At the edge: hand the rest of the drag to a scrolling parent, or glow if there is none.
            parent?.requestDisallowInterceptTouchEvent(false)
            if (restY > 0f) {
                EdgeEffectCompat.onPullDistance(edgeTop, restY / height, x / width.coerceAtLeast(1))
            } else {
                EdgeEffectCompat.onPullDistance(edgeBottom, -restY / height, 1f - x / width.coerceAtLeast(1))
            }
        }
        invalidate()
    }

    /**
     * Lets a stretched [edge] spring back by [delta] moving away from it ([leading]: the left or top
     * edge, pulled by positive deltas). Returns the part of [delta] left for the pan.
     */
    private fun unpull(edge: EdgeEffect, delta: Float, size: Int, displacement: Float, leading: Boolean): Float {
        if (size <= 0 || EdgeEffectCompat.getDistance(edge) == 0f) return delta
        val away = if (leading) delta < 0f else delta > 0f
        if (!away) return delta
        val fraction = if (leading) delta / size else -delta / size
        val consumed = EdgeEffectCompat.onPullDistance(edge, fraction, displacement) * size
        if (edge.isFinished || EdgeEffectCompat.getDistance(edge) == 0f) edge.onRelease()
        return if (leading) delta - consumed else delta + consumed
    }

    /**
     * Ends the gesture, the one place it is let go: [next] is [Gesture.Idle] when the last finger
     * lifts (or the parent takes the touch), [Gesture.Lost] when the content changed under it. A
     * stretched edge springs back, and the host hears where the diagram came to rest.
     */
    private fun endGesture(next: Gesture = Gesture.Idle) {
        gesture = next
        var glowing = false
        for (edge in arrayOf(edgeLeft, edgeRight, edgeTop, edgeBottom)) {
            edge.onRelease()
            glowing = glowing || !edge.isFinished
        }
        if (glowing) postInvalidateOnAnimation()
        touchHelper.invalidateRoot()
        settle()
    }

    /** What the gesture is once the last finger lifts: a tap still waiting, or none. */
    private fun lifted(): Gesture = if (gesture === Gesture.TapWaiting) Gesture.TapWaiting else Gesture.Idle

    /**
     * New content, or none, with a finger down or a tap waiting, or a long press: what is left of the
     * gesture does nothing (it was on another diagram, or it was a long press), the detectors forget
     * it so no tap or zoom comes of it, and a stretched edge springs back. The next finger down starts
     * afresh.
     */
    private fun loseGesture() {
        val lifted = when (gesture) {
            // A touch the platform has (it began with no diagram) is left to it.
            Gesture.Idle, Gesture.Platform, Gesture.Lost -> return
            // No finger down: nothing more of this touch to ignore.
            Gesture.TapWaiting -> true
            else -> false
        }
        val now = SystemClock.uptimeMillis()
        val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        scaleDetector.onTouchEvent(cancel)
        tapDetector.onTouchEvent(cancel)
        cancel.recycle()
        if (lifted) {
            gesture = Gesture.Idle
            return
        }
        velocityTracker?.clear()
        endGesture(Gesture.Lost)
    }

    private fun fling(v: DiagramViewport, vx: Float, vy: Float) {
        scroller.fling(
            v.scrollX.roundToInt(), v.scrollY.roundToInt(), -vx.roundToInt(), -vy.roundToInt(),
            0, v.maxScrollX.roundToInt(), 0, v.maxScrollY.roundToInt(),
        )
        postInvalidateOnAnimation()
    }

    override fun computeScroll() {
        if (!scroller.computeScrollOffset()) return
        val v = syncViewport() ?: return
        val oldX = v.scrollX
        val oldY = v.scrollY
        v.panTo(-scroller.currX.toDouble(), -scroller.currY.toDouble())
        // A fling that runs into an edge glows there.
        val velocity = scroller.currVelocity.roundToInt()
        if (v.overflowsHorizontally && oldX != v.scrollX) {
            if (v.scrollX <= 0.0 && oldX > 0.0) edgeLeft.onAbsorb(velocity)
            if (v.scrollX >= v.maxScrollX && oldX < v.maxScrollX) edgeRight.onAbsorb(velocity)
        }
        if (v.overflowsVertically && oldY != v.scrollY) {
            if (v.scrollY <= 0.0 && oldY > 0.0) edgeTop.onAbsorb(velocity)
            if (v.scrollY >= v.maxScrollY && oldY < v.maxScrollY) edgeBottom.onAbsorb(velocity)
        }
        if (scroller.isFinished) {
            touchHelper.invalidateRoot()
            settle()
        }
        postInvalidateOnAnimation()
    }

    /** Stops a fling or a zoom animation where it is. */
    private fun stopMotion() {
        if (!scroller.isFinished) scroller.abortAnimation()
        zoomAnimator?.cancel()
        zoomAnimator = null
    }

    /**
     * Zooms to [target] about content-box pixel ([focusX], [focusY]), animated, then runs [then] unless
     * a gesture or a call interrupts it. False when already there (and [then] does not run).
     */
    private fun animateZoomTo(target: Double, focusX: Double, focusY: Double, then: (() -> Unit)? = null): Boolean {
        val v = syncViewport() ?: return false
        stopMotion()
        val start = v.zoom
        val end = target.coerceIn(v.minZoom, v.maxZoom)
        if (abs(end - start) < 1e-9) return false
        val animator = ValueAnimator.ofFloat(0f, 1f)
        animator.duration = ZOOM_ANIMATION_MS
        animator.interpolator = DecelerateInterpolator()
        animator.addUpdateListener {
            transform.zoomTo(start + (end - start) * it.animatedFraction, focusX, focusY)
            invalidate()
        }
        animator.addListener(object : AnimatorListenerAdapter() {
            private var cancelled = false

            override fun onAnimationCancel(animation: Animator) {
                cancelled = true
            }

            override fun onAnimationEnd(animation: Animator) {
                touchHelper.invalidateRoot()
                if (!cancelled && then != null) then() else settle()
            }
        })
        zoomAnimator = animator
        animator.start()
        return true
    }

    /** One accessibility zoom step about the centre of the view: a gesture, as VoiceOver's zoom is on iOS. */
    private fun zoomStep(factor: Double): Boolean {
        val v = syncViewport() ?: return false
        if (!zoom.zooms) return false
        val zoomed = animateZoomTo(v.zoom * factor, contentWidth() / 2.0, contentHeight() / 2.0)
        if (zoomed) userMoved()
        return zoomed
    }

    /**
     * The detectors for [zoom]: a double tap zooms only with [MermaidZoom.doubleTapZooms]. Without it
     * the gesture detector has no double-tap listener, so a tap fires on release, and the scale
     * detector's own double-tap-and-drag zoom (quick scale) is off too, or its first tap would wait
     * and a double tap and drag would still zoom.
     */
    private fun updateDetectors() {
        val doubleTaps = zoom.doubleTapZooms
        tapDetector.setOnDoubleTapListener(if (doubleTaps) gestures else null)
        scaleDetector.isQuickScaleEnabled = doubleTaps
    }

    private fun updateZoomActions() {
        if (zoomInActionId != NO_ID) ViewCompat.removeAccessibilityAction(this, zoomInActionId)
        if (zoomOutActionId != NO_ID) ViewCompat.removeAccessibilityAction(this, zoomOutActionId)
        zoomInActionId = NO_ID
        zoomOutActionId = NO_ID
        if (!zoom.zooms) return
        val strings = MermaidConfiguration.strings
        zoomInActionId = ViewCompat.addAccessibilityAction(this, strings.zoomIn) { _, _ -> zoomStep(ZOOM_STEP) }
        zoomOutActionId = ViewCompat.addAccessibilityAction(this, strings.zoomOut) { _, _ -> zoomStep(1.0 / ZOOM_STEP) }
    }

    // With the two-finger pan the view never scrolls with one finger, so a parent that asks (a
    // SwipeRefreshLayout, a ViewPager2) takes every one-finger drag.
    override fun canScrollHorizontally(direction: Int): Boolean =
        zoom.pans && !zoom.twoFingerPan && syncViewport()?.canPanHorizontally(direction) == true

    override fun canScrollVertically(direction: Int): Boolean =
        zoom.pans && !zoom.twoFingerPan && syncViewport()?.canPanVertically(direction) == true

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        if (scrollForAccessibility(action)) return true
        if (pressForAccessibility(action)) return true
        return super.performAccessibilityAction(action, arguments)
    }

    /**
     * A screen reader's click or long click on the view itself, while a diagram is shown and something
     * listens: [onBackgroundTap] then [performClick], or [onLongPress] then [performLongClick], each at
     * the view's centre with no element.
     */
    private fun pressForAccessibility(action: Int): Boolean {
        val d = diagram ?: return false
        when (action) {
            AccessibilityNodeInfoCompat.ACTION_CLICK -> {
                if (onBackgroundTap == null && !isClickable) return false
                onBackgroundTap?.let { handler -> pressEvent(d, null)?.let(handler) }
                performClick()
                return true
            }
            AccessibilityNodeInfoCompat.ACTION_LONG_CLICK -> {
                if (!listensForLongPress) return false
                onLongPress?.let { handler -> pressEvent(d, null)?.let(handler) }
                performLongClick()
                return true
            }
        }
        return false
    }

    /** Scroll actions page the diagram by most of the view, whatever the gestures: nothing is out of a screen reader's reach. */
    private fun scrollForAccessibility(action: Int): Boolean {
        val v = syncViewport() ?: return false
        val pageX = contentWidth() * PAGE_FRACTION
        val pageY = contentHeight() * PAGE_FRACTION
        val forward = AccessibilityNodeInfoCompat.ACTION_SCROLL_FORWARD
        val backward = AccessibilityNodeInfoCompat.ACTION_SCROLL_BACKWARD
        val (dx, dy) = when (action) {
            forward -> if (v.canPanHorizontally(1)) -pageX to 0.0 else 0.0 to -pageY
            backward -> if (v.canPanHorizontally(-1)) pageX to 0.0 else 0.0 to pageY
            AccessibilityActionCompat.ACTION_SCROLL_RIGHT.id -> -pageX to 0.0
            AccessibilityActionCompat.ACTION_SCROLL_LEFT.id -> pageX to 0.0
            AccessibilityActionCompat.ACTION_SCROLL_DOWN.id -> 0.0 to -pageY
            AccessibilityActionCompat.ACTION_SCROLL_UP.id -> 0.0 to pageY
            else -> return false
        }
        stopMotion()
        val used = v.panBy(dx, dy)
        if (used[0] == 0.0 && used[1] == 0.0) return false
        userMoved()
        invalidate()
        touchHelper.invalidateRoot()
        sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SCROLLED)
        settle()
        return true
    }

    private inner class Gestures : GestureDetector.SimpleOnGestureListener(), ScaleGestureDetector.OnScaleGestureListener {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            // With no double-tap zoom there is no second tap to wait for; with it, the tap waits (its
            // finger is lifting, inside the touch slop).
            if (!zoom.doubleTapZooms) tapAt(e.x, e.y) else if (gesture is Gesture.Pending) gesture = Gesture.TapWaiting
            return true
        }

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            // Only the tap that waits: new content in the meantime dropped it.
            if (gesture !== Gesture.TapWaiting) return true
            gesture = Gesture.Idle
            if (zoom.doubleTapZooms) tapAt(e.x, e.y)
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            // Where the finger went down; it has not passed the touch slop since.
            longPressAt(e.x, e.y)
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            // The second finger down: a double tap, or a double-tap-and-drag zoom. Keep it from the list.
            gesture = Gesture.DoubleTap(gesture.pointer, afterPinch = false)
            parent?.requestDisallowInterceptTouchEvent(true)
            return true
        }

        override fun onDoubleTapEvent(e: MotionEvent): Boolean {
            val g = gesture
            if (e.actionMasked == MotionEvent.ACTION_UP && g is Gesture.DoubleTap && !g.scaled && zoom.doubleTapZooms) {
                val v = syncViewport() ?: return true
                userMoved()
                animateZoomTo(v.doubleTapZoom(), (e.x - paddingLeft).toDouble(), (e.y - paddingTop).toDouble())
            }
            return true
        }

        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            if (!zoom.zooms || diagram == null) return false
            stopMotion()
            userMoved()
            parent?.requestDisallowInterceptTouchEvent(true)
            // A quick scale; with two fingers the pinch zooms by itself (pinchMove).
            val g = gesture
            if (g is Gesture.DoubleTap) {
                g.scaled = true
                g.focusX = detector.focusX
                g.focusY = detector.focusY
            }
            return true
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            // Only quick scale (double tap and drag) zooms here; pinchMove handles two fingers.
            val g = gesture as? Gesture.DoubleTap ?: return true
            if (g.afterPinch) return true
            val v = syncViewport() ?: return false
            v.panBy((detector.focusX - g.focusX).toDouble(), (detector.focusY - g.focusY).toDouble())
            v.zoomBy(detector.scaleFactor.toDouble(), (detector.focusX - paddingLeft).toDouble(), (detector.focusY - paddingTop).toDouble())
            g.focusX = detector.focusX
            g.focusY = detector.focusY
            invalidate()
            return true
        }

        override fun onScaleEnd(detector: ScaleGestureDetector) {
            touchHelper.invalidateRoot()
            settle()
        }
    }

    /** A single tap at view pixel ([x], [y]): on an element, [onTap]; elsewhere, [onBackgroundTap]; then [performClick]. */
    private fun tapAt(x: Float, y: Float) {
        if (tapSuppressed) return
        val d = diagram ?: return
        val element = elementAt(d, x, y, tapTolerance)
        if (element != null) fireTap(element, x, y) else onBackgroundTap?.let { handler -> pressEvent(d, null, x, y)?.let(handler) }
        performClick()
    }

    /**
     * The finger stayed down at view pixel ([x], [y]) for the long-press timeout: [onLongPress], then
     * [performLongClick] (the long-click listener, or a registered context menu). Only for one finger
     * still inside the touch slop: a drag, a pinch or a double tap is that instead. The rest of the
     * touch does nothing, and the scrolling parent is held back for it.
     */
    private fun longPressAt(x: Float, y: Float) {
        if (gesture !is Gesture.Pending) return
        val d = diagram ?: return
        val handler = onLongPress
        if (handler == null && !isLongClickable) return
        parent?.requestDisallowInterceptTouchEvent(true)
        loseGesture()
        if (handler != null) pressEvent(d, elementAt(d, x, y, tapTolerance), x, y)?.let(handler)
        // The listener's haptic comes with it; with none, onLongPress's own.
        if (!performLongClick(x, y) && handler != null) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    /**
     * A press at view pixel ([x], [y]) on [element], or on empty space (null); NaN for a screen reader's,
     * at the element's centre, or the view's with none.
     */
    private fun pressEvent(d: MermaidDiagram, element: MermaidElement?, x: Float = Float.NaN, y: Float = Float.NaN): MermaidPressEvent? {
        val fit = diagramFit() ?: return null
        val bounds = element?.let { fit.tapBounds(it, paddingLeft.toFloat(), paddingTop.toFloat()) }
        if (!x.isNaN() && !y.isNaN()) return MermaidPressEvent(d, element, x.toDouble(), y.toDouble(), bounds)
        if (bounds == null) return MermaidPressEvent(d, null, width / 2.0, height / 2.0, null)
        return MermaidPressEvent(d, element, (bounds.left + bounds.right) / 2.0, (bounds.top + bounds.bottom) / 2.0, bounds)
    }

    override fun performClick(): Boolean = super.performClick()

    /**
     * The element under view pixel ([x], [y]), with [toleranceDp] of slack on screen; none in the
     * padding. A pinned header or column is hit where it is drawn, before what it covers.
     */
    private fun elementAt(d: MermaidDiagram, x: Float, y: Float, toleranceDp: Float): MermaidElement? {
        if (x < paddingLeft || y < paddingTop || x > width - paddingRight || y > height - paddingBottom) return null
        val fit = diagramFit() ?: return null
        if (!d.hasStickyHeader && !d.hasStickyColumn) return fit.hitTest(d, x - paddingLeft, y - paddingTop, toleranceDp)
        val (visibleLeft, visibleTop) = visibleEdges()
        return fit.hitTest(d, x - paddingLeft, y - paddingTop, toleranceDp, visibleLeft, visibleTop)
    }

    /** The left and top of what shows of the content box, in its pixels: above 0 once a scrolling parent has moved part of it out of sight. */
    private fun visibleEdges(): Pair<Float, Float> {
        var visibleLeft = 0f
        var visibleTop = 0f
        if (getLocalVisibleRect(visibleRect)) {
            if (visibleRect.left - paddingLeft > visibleLeft) visibleLeft = (visibleRect.left - paddingLeft).toFloat()
            if (visibleRect.top - paddingTop > visibleTop) visibleTop = (visibleRect.top - paddingTop).toFloat()
        }
        return visibleLeft to visibleTop
    }

    /** Tells the host of a tap at view pixel ([x], [y]) on [element]; NaN for an accessibility click, at its centre. */
    private fun fireTap(element: MermaidElement, x: Float = Float.NaN, y: Float = Float.NaN) {
        val handler = onTap ?: return
        val fit = diagramFit() ?: return
        val bounds = fit.tapBounds(element, paddingLeft.toFloat(), paddingTop.toFloat())
        handler(
            if (x.isNaN() || y.isNaN()) {
                MermaidTapEvent.centred(element, bounds)
            } else {
                MermaidTapEvent.of(element, x.toDouble(), y.toDouble(), bounds)
            },
        )
    }

    override fun dispatchHoverEvent(event: MotionEvent): Boolean =
        touchHelper.dispatchHoverEvent(event) || super.dispatchHoverEvent(event)

    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        touchHelper.dispatchKeyEvent(event) || super.dispatchKeyEvent(event)

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        touchHelper.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
    }

    /** Pans so element [id] is on screen; for accessibility and keyboard focus, whatever the gestures. */
    private fun reveal(id: Int) {
        val element = diagram?.elements?.getOrNull(id) ?: return
        val v = syncViewport() ?: return
        val b = element.bounds
        if (v.reveal(b.left, b.top, b.width, b.height)) {
            userMoved()
            invalidate()
            touchHelper.invalidateVirtualView(id)
        }
    }

    /**
     * One virtual view per element of the scene's table, in reading order; none with
     * [MermaidAccessibility.SUMMARY], where the view's own node is the one stop.
     */
    private inner class AccessibilityHelper : ExploreByTouchHelper(this@MermaidView) {
        override fun getVirtualViewAt(x: Float, y: Float): Int {
            if (isSummary) return INVALID_ID
            val d = diagram ?: return INVALID_ID
            val element = elementAt(d, x, y, 0f) ?: return INVALID_ID
            return d.elements.indexOf(element)
        }

        override fun getVisibleVirtualViews(virtualViewIds: MutableList<Int>) {
            if (isSummary) return
            val d = diagram ?: return
            for (i in d.elements.indices) virtualViewIds.add(i)
        }

        override fun onPopulateNodeForHost(node: AccessibilityNodeInfoCompat) {
            // One stop: TalkBack stops on the view, read as its summary, even with nothing to click.
            if (isSummary && diagram != null) node.isScreenReaderFocusable = true
            // Scrollable whatever the gestures: a screen reader reaches all of an overflowing diagram.
            val v = syncViewport() ?: return
            node.isScrollable = v.overflowsHorizontally || v.overflowsVertically
            if (v.canPanHorizontally(-1) || v.canPanVertically(-1)) node.addAction(AccessibilityActionCompat.ACTION_SCROLL_BACKWARD)
            if (v.canPanHorizontally(1) || v.canPanVertically(1)) node.addAction(AccessibilityActionCompat.ACTION_SCROLL_FORWARD)
            if (v.canPanHorizontally(-1)) node.addAction(AccessibilityActionCompat.ACTION_SCROLL_LEFT)
            if (v.canPanHorizontally(1)) node.addAction(AccessibilityActionCompat.ACTION_SCROLL_RIGHT)
            if (v.canPanVertically(-1)) node.addAction(AccessibilityActionCompat.ACTION_SCROLL_UP)
            if (v.canPanVertically(1)) node.addAction(AccessibilityActionCompat.ACTION_SCROLL_DOWN)
            // A tap on empty space and a long press, only while something listens: TalkBack's double tap
            // and double-tap-and-hold on the view itself. The element nodes stay focusable on their own
            // (ExploreByTouchHelper makes them so), so TalkBack still reaches each of them, and reads the
            // summary once, here.
            if (onBackgroundTap != null || isClickable) {
                node.addAction(AccessibilityActionCompat(AccessibilityNodeInfoCompat.ACTION_CLICK, MermaidConfiguration.strings.backgroundTapAction))
                node.isClickable = true
            }
            if (listensForLongPress) {
                node.addAction(AccessibilityActionCompat.ACTION_LONG_CLICK)
                node.isLongClickable = true
            }
        }

        override fun onPopulateNodeForVirtualView(virtualViewId: Int, node: AccessibilityNodeInfoCompat) {
            val d = diagram
            val element = d?.elements?.getOrNull(virtualViewId)
            if (element == null) {
                // Stale id after the diagram changed: ExploreByTouchHelper still needs bounds.
                node.contentDescription = ""
                @Suppress("DEPRECATION")
                node.setBoundsInParent(Rect(0, 0, 1, 1))
                return
            }
            node.contentDescription = element.label
            node.className = View::class.java.name
            node.roleDescription = MermaidConfiguration.strings.roleDescription(element)
            // Clickable only when the host listens: TalkBack must not offer a click that does nothing.
            if (onTap != null) {
                node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
                node.isClickable = true
            }
            // Long-clickable only with onLongPress: a long-click listener on the view is offered on the view's own node.
            if (onLongPress != null) {
                node.addAction(AccessibilityNodeInfoCompat.ACTION_LONG_CLICK)
                node.isLongClickable = true
            }
            @Suppress("DEPRECATION")
            node.setBoundsInParent(boundsOf(element))
        }

        override fun onPopulateEventForVirtualView(virtualViewId: Int, event: AccessibilityEvent) {
            // Screen-reader focus on an element panned out of view brings it in.
            if (event.eventType == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED) post { reveal(virtualViewId) }
        }

        override fun onVirtualViewKeyboardFocusChanged(virtualViewId: Int, hasFocus: Boolean) {
            if (hasFocus) reveal(virtualViewId)
        }

        override fun onPerformActionForVirtualView(virtualViewId: Int, action: Int, arguments: Bundle?): Boolean {
            val d = diagram ?: return false
            val element = d.elements.getOrNull(virtualViewId) ?: return false
            when (action) {
                AccessibilityNodeInfoCompat.ACTION_CLICK -> {
                    if (onTap == null) return false
                    fireTap(element)
                    sendEventForVirtualView(virtualViewId, AccessibilityEvent.TYPE_VIEW_CLICKED)
                    // As a tap on the element: the click listener hears it too.
                    performClick()
                    return true
                }
                AccessibilityNodeInfoCompat.ACTION_LONG_CLICK -> {
                    val handler = onLongPress ?: return false
                    // As a long press on the element, at its centre: then the long-click listener or a context menu.
                    val event = pressEvent(d, element) ?: return false
                    handler(event)
                    performLongClick(event.x.toFloat(), event.y.toFloat())
                    return true
                }
            }
            return false
        }

        /**
         * The element's box in the view under the current zoom and pan, clipped to the view. One
         * panned out of the view keeps a sliver at the nearest edge, so swiping through the elements
         * still reaches it (and focusing it pans it in).
         */
        private fun boundsOf(element: MermaidElement): Rect {
            val fit = diagramFit() ?: return Rect(0, 0, 1, 1)
            val b = fit.accessibilityBox(element, MIN_A11Y_SIZE_DP, width - paddingLeft - paddingRight, height - paddingTop - paddingBottom)
            return Rect(b[0] + paddingLeft, b[1] + paddingTop, b[2] + paddingLeft, b[3] + paddingTop)
        }
    }

    private companion object {
        const val ERROR_HEIGHT_DP = 64.0
        const val ERROR_MESSAGE_CHARS = 300
        const val ERROR_LINE_CHARS = 160
        const val ERROR_MAX_LINES = 4
        const val STATE_SUPER = "merfolk:super"
        const val STATE_TRANSFORM = "merfolk:transform"
        const val STATE_CONTENT = "merfolk:content"

        /** [text] cut to [max] characters with an ellipsis, never inside a surrogate pair. */
        fun clip(text: String, max: Int): String {
            if (text.length <= max) return text
            var end = max
            if (Character.isHighSurrogate(text[end - 1])) end--
            return text.substring(0, end) + "…"
        }
        const val MIN_A11Y_SIZE_DP = 12f
        const val ZOOM_ANIMATION_MS = 250L
        const val ZOOM_STEP = 1.5
        const val PAGE_FRACTION = 0.8
    }
}

/**
 * The width in dp a view plans its layout for, from its measure spec: infinite when the parent lets
 * it grow sideways ([unbounded], `MeasureSpec.UNSPECIFIED`: laid out as authored), else its content
 * width; null when that is 0 or less (a `0dp` weight pass, or padding wider than the view), which
 * says nothing about the width it will have. MerfolkUIKit's `planWidth` reads widths the same way.
 */
internal fun availableWidth(unbounded: Boolean, contentPx: Int, density: Double): Double? = when {
    unbounded -> Double.POSITIVE_INFINITY
    contentPx <= 0 -> null
    else -> contentPx / density
}

/**
 * A zoom to put back ([snapshot]: the zoom and the diagram point at the centre of the view) and, from
 * saved state, the content it was saved for, as a [fingerprint]: the source's length and 64-bit hash,
 * and whether there was a content id and its hash. Small in a `Parcel` whatever the source's length.
 * One from [MermaidView.restoreViewport] has none: it is for whatever content is on screen when it
 * is put back.
 */
internal class SavedZoom(val snapshot: MermaidViewportSnapshot, val fingerprint: LongArray?) {
    /**
     * True when [source] with [contentId] is the content this was saved for: the same content id, or
     * with none saved, a source that is the saved one or continues it (more of the same streaming text).
     */
    fun isFor(source: String, contentId: Any?): Boolean {
        val fingerprint = fingerprint ?: return true
        if (fingerprint[2] != 0L) return contentId != null && contentId.hashCode().toLong() == fingerprint[3]
        val length = fingerprint[0]
        return length in 0..source.length.toLong() && hash(source, length.toInt()) == fingerprint[1]
    }

    companion object {
        const val FINGERPRINT_SIZE = 4

        fun of(snapshot: MermaidViewportSnapshot, source: String, contentId: Any?): SavedZoom = SavedZoom(
            snapshot,
            longArrayOf(source.length.toLong(), hash(source, source.length), if (contentId != null) 1L else 0L, contentId?.hashCode()?.toLong() ?: 0L),
        )

        /** FNV-1a over the first [length] UTF-16 code units of [source]. */
        fun hash(source: String, length: Int): Long {
            var h = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
            for (i in 0 until length) {
                h = (h xor source[i].code.toLong()) * 0x100000001b3L
            }
            return h
        }
    }
}
