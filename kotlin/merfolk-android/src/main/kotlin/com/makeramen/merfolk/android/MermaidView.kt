package com.makeramen.merfolk.android

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.Bundle
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.AttributeSet
import android.util.TypedValue
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.customview.widget.ExploreByTouchHelper
import com.makeramen.merfolk.core.Theme
import com.makeramen.merfolk.core.Tokens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Draws a Mermaid diagram (native architecture doc, section 8).
 *
 * [setSource] is cheap: parsing, measuring and layout run on [Dispatchers.Default], and a render
 * is cancelled when the source changes or the view leaves the window (it restarts on re-attach).
 * States are [MermaidState.Placeholder], [MermaidState.Ready] and [MermaidState.Failed]; a failed
 * render keeps drawing the last good diagram.
 *
 * With `wrap_content` the view takes the diagram's own size, scaled down to fit the width it is
 * offered (never up). A colour-scheme change is a repaint only: the scene holds both palettes.
 */
public class MermaidView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    /** The look. Changing [MermaidStyle.font] or [MermaidStyle.fontSize] re-renders; anything else repaints. */
    public var style: MermaidStyle = MermaidStyle()
        set(value) {
            val old = field
            if (old == value) return
            field = value
            if (old.font != value.font || old.fontSize != value.fontSize) {
                replaceMeasurer(StaticLayoutTextMeasurer.create(context, value.font))
                startRender()
            } else {
                invalidate()
            }
        }

    /** Called on the main thread when an element is tapped (or clicked through accessibility). */
    public var onTap: ((MermaidTapEvent) -> Unit)? = null

    /** Called on the main thread whenever [state] changes. */
    public var onStateChange: ((MermaidState) -> Unit)? = null

    /** How far outside an element a tap still counts, in dp of the screen (not of the diagram). */
    public var tapToleranceDp: Float = 12f

    /** What the view shows now. */
    public var state: MermaidState = MermaidState.Placeholder(0.0)
        private set

    /** The source passed to [setSource]. */
    public var source: String = ""
        private set

    private var isComplete = true
    private var measurer = StaticLayoutTextMeasurer.create(context, style.font)
    private var renderer = SceneRenderer(measurer)
    private var scope: CoroutineScope? = null
    private var job: Job? = null
    private var renderKey: RenderKey? = null
    private var renderPending = false
    private val accessibility = AccessibilityHelper()
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var tracking = false
    private var errorLayout: StaticLayout? = null

    /** Background renders started by this view (cache hits start none). For tests. */
    public var renderCount: Int = 0
        private set

    /** Times this view drew a diagram. For tests. */
    public val drawCount: Int get() = renderer.drawCount

    init {
        ViewCompat.setAccessibilityDelegate(this, accessibility)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        contentDescription = null
    }

    /**
     * Shows [source]. While [isComplete] is false (text still streaming in), errors are held back and
     * the last good diagram stays (section 7; the statement cut itself comes later).
     */
    @JvmOverloads
    public fun setSource(source: String, isComplete: Boolean = true) {
        if (source == this.source && isComplete == this.isComplete && renderKey != null) return
        this.source = source
        this.isComplete = isComplete
        startRender()
    }

    /** The diagram on screen: the ready one, or the last good one behind an error. */
    public val diagram: MermaidDiagram?
        get() = when (val s = state) {
            is MermaidState.Ready -> s.diagram
            is MermaidState.Failed -> s.lastGood
            is MermaidState.Placeholder -> null
        }

    /** The diagram's placement in the content box, or null before one is ready. */
    public fun diagramFit(): DiagramFit? {
        val d = diagram ?: return null
        return DiagramFit.of(d.width, d.height, measurer.density, contentWidth(), contentHeight())
    }

    private fun startRender() {
        job?.cancel()
        job = null
        val src = source
        val complete = isComplete
        val m = measurer
        val st = style
        val key = MermaidRendering.key(src, m, st)
        renderKey = key
        val known = MermaidRendering.peek(src, m, st, state)
        if (known != null) {
            renderPending = false
            setState(known)
            return
        }
        val pending = MermaidRendering.pending(src, state)
        if (pending !== state) setState(pending)
        val s = scope
        if (s == null) {
            renderPending = true
            return
        }
        renderPending = false
        renderCount++
        job = s.launch {
            val next = MermaidRendering.render(src, complete, m, st, state)
            if (renderKey == key) {
                job = null
                if (next !== state) setState(next)
            }
        }
    }

    private fun setState(newState: MermaidState) {
        val oldDiagram = diagram
        val oldState = state
        state = newState
        errorLayout = null
        val d = diagram
        val sizeChanged = d == null || oldDiagram == null || d.width != oldDiagram.width || d.height != oldDiagram.height ||
            oldState.javaClass != newState.javaClass ||
            (oldState is MermaidState.Placeholder && newState is MermaidState.Placeholder && oldState.estimatedHeight != newState.estimatedHeight)
        contentDescription = when (newState) {
            is MermaidState.Ready -> newState.diagram.summary
            is MermaidState.Failed -> "Diagram error. ${newState.message}"
            is MermaidState.Placeholder -> null
        }
        if (sizeChanged) requestLayout()
        invalidate()
        accessibility.invalidateRoot()
        onStateChange?.invoke(newState)
    }

    private fun replaceMeasurer(m: StaticLayoutTextMeasurer) {
        measurer = m
        renderer = SceneRenderer(m)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        if (renderPending) startRender()
    }

    override fun onDetachedFromWindow() {
        if (job != null) {
            job?.cancel()
            job = null
            renderPending = true
        }
        scope?.cancel()
        scope = null
        super.onDetachedFromWindow()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val m = StaticLayoutTextMeasurer.create(context, style.font)
        if (m.fingerprint != measurer.fingerprint) {
            // Font scale, density or locale changed: a new measurement and layout.
            replaceMeasurer(m)
            startRender()
        } else {
            // Night mode and the rest: the scene already holds both palettes.
            invalidate()
        }
    }

    private fun isDark(): Boolean = style.isDark(resources.configuration)

    private fun contentWidth(): Int = width - paddingLeft - paddingRight

    private fun contentHeight(): Int = height - paddingTop - paddingBottom

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val widthMode = MeasureSpec.getMode(widthMeasureSpec)
        val widthSize = MeasureSpec.getSize(widthMeasureSpec)
        val horizontal = paddingLeft + paddingRight
        val vertical = paddingTop + paddingBottom
        val density = measurer.density
        val d = diagram
        val w: Int
        val h: Int
        if (d == null) {
            // Placeholder and error box: as wide as offered, height from the estimate.
            w = if (widthMode == MeasureSpec.UNSPECIFIED) suggestedMinimumWidth + horizontal else widthSize
            val estimate = when (val s = state) {
                is MermaidState.Placeholder -> s.estimatedHeight
                is MermaidState.Failed -> ERROR_HEIGHT_DP
                is MermaidState.Ready -> 0.0
            }
            h = resolveSize((estimate * density).toInt() + vertical, heightMeasureSpec)
        } else {
            val maxContentWidth = if (widthMode == MeasureSpec.UNSPECIFIED) null else (widthSize - horizontal).coerceAtLeast(0)
            val size = DiagramFit.desiredSize(d.width, d.height, density, maxContentWidth)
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
            if (style.drawBackground) renderer.drawBackground(canvas, d, dark, width.toFloat(), height.toFloat())
            val fit = diagramFit() ?: return
            canvas.save()
            canvas.translate(paddingLeft + fit.offsetX, paddingTop + fit.offsetY)
            canvas.scale(fit.scale, fit.scale)
            renderer.draw(canvas, d, dark)
            canvas.restore()
        } else {
            val s = state
            if (s is MermaidState.Failed) drawError(canvas, s, dark)
        }
    }

    /** The default error UI: the first error and the source line it points at. */
    private fun drawError(canvas: Canvas, failed: MermaidState.Failed, dark: Boolean) {
        val palette = if (dark) Theme.NEO_LITE.dark else Theme.NEO_LITE.light
        if (style.drawBackground) {
            palette.color(Tokens.BACKGROUND)?.let {
                val paint = Paint()
                paint.color = SceneRenderer.argb(it)
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            }
        }
        val width = contentWidth()
        if (width <= 0) return
        val layout = errorLayout ?: run {
            val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG)
            paint.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13f, resources.displayMetrics)
            paint.color = if (dark) Color.rgb(0xff, 0xb4, 0xab) else Color.rgb(0xb3, 0x26, 0x1e)
            val text = StringBuilder(failed.message)
            val range = failed.diagnostics.firstOrNull()?.range
            if (range != null) {
                val line = source.lineSequence().drop(range.startLine - 1).firstOrNull()
                if (line != null) text.append("\n› ").append(line.trimEnd())
            }
            StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .build()
                .also { errorLayout = it }
        }
        canvas.save()
        canvas.translate(paddingLeft.toFloat(), paddingTop.toFloat())
        layout.draw(canvas)
        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val d = diagram ?: return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                tracking = true
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (tracking && (abs(event.x - downX) > touchSlop || abs(event.y - downY) > touchSlop)) tracking = false
                return tracking
            }
            MotionEvent.ACTION_UP -> {
                if (!tracking) return false
                tracking = false
                val element = elementAt(d, event.x, event.y, tapToleranceDp)
                if (element != null) {
                    fireTap(element)
                    performClick()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                tracking = false
                return false
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean = super.performClick()

    /** The element under view pixel ([x], [y]), with [toleranceDp] of slack on screen. */
    private fun elementAt(d: MermaidDiagram, x: Float, y: Float, toleranceDp: Float): MermaidElement? {
        val fit = diagramFit() ?: return null
        val dx = fit.toDiagramX(x - paddingLeft)
        val dy = fit.toDiagramY(y - paddingTop)
        // Screen dp to diagram points: divide by the fit zoom.
        val tolerance = if (fit.zoom > 0f) toleranceDp / fit.zoom else toleranceDp
        return d.hitTest(dx, dy, tolerance.toDouble())
    }

    private fun fireTap(element: MermaidElement) {
        onTap?.invoke(MermaidTapEvent(element.id, element.kind, element.label, element.sourceRange))
    }

    override fun dispatchHoverEvent(event: MotionEvent): Boolean =
        accessibility.dispatchHoverEvent(event) || super.dispatchHoverEvent(event)

    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        accessibility.dispatchKeyEvent(event) || super.dispatchKeyEvent(event)

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        accessibility.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
    }

    /** One virtual view per element of the scene's table, in reading order. */
    private inner class AccessibilityHelper : ExploreByTouchHelper(this@MermaidView) {
        override fun getVirtualViewAt(x: Float, y: Float): Int {
            val d = diagram ?: return INVALID_ID
            val element = elementAt(d, x, y, 0f) ?: return INVALID_ID
            return d.elements.indexOf(element)
        }

        override fun getVisibleVirtualViews(virtualViewIds: MutableList<Int>) {
            val d = diagram ?: return
            for (i in d.elements.indices) virtualViewIds.add(i)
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
            node.roleDescription = if (element.kind == MermaidElementKind.Node) "node" else "connection"
            node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
            node.isClickable = true
            @Suppress("DEPRECATION")
            node.setBoundsInParent(boundsOf(element))
        }

        override fun onPerformActionForVirtualView(virtualViewId: Int, action: Int, arguments: Bundle?): Boolean {
            if (action != AccessibilityNodeInfoCompat.ACTION_CLICK) return false
            val element = diagram?.elements?.getOrNull(virtualViewId) ?: return false
            fireTap(element)
            sendEventForVirtualView(virtualViewId, android.view.accessibility.AccessibilityEvent.TYPE_VIEW_CLICKED)
            return true
        }

        private fun boundsOf(element: MermaidElement): Rect {
            val fit = diagramFit() ?: return Rect(0, 0, 1, 1)
            // Straight edges have no height or width; give every element a findable size.
            val min = MIN_A11Y_SIZE_DP / (if (fit.zoom > 0f) fit.zoom else 1f)
            var left = element.left
            var top = element.top
            var w = element.width
            var h = element.height
            if (w < min) {
                left -= (min - w) / 2.0
                w = min.toDouble()
            }
            if (h < min) {
                top -= (min - h) / 2.0
                h = min.toDouble()
            }
            return Rect(
                (fit.toViewX(left) + paddingLeft).toInt(),
                (fit.toViewY(top) + paddingTop).toInt(),
                (fit.toViewX(left + w) + paddingLeft).toInt(),
                (fit.toViewY(top + h) + paddingTop).toInt(),
            )
        }
    }

    private companion object {
        const val ERROR_HEIGHT_DP = 64.0
        const val MIN_A11Y_SIZE_DP = 12f
    }
}
