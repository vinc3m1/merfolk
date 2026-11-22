package com.makeramen.merfolk.compose

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.overscroll
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.horizontalScrollAxisRange
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.semantics.verticalScrollAxisRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.withTranslation
import com.makeramen.merfolk.android.DiagramFit
import com.makeramen.merfolk.android.DiagramViewport
import com.makeramen.merfolk.android.MermaidAdaptation
import com.makeramen.merfolk.android.MermaidBounds
import com.makeramen.merfolk.android.MermaidColor
import com.makeramen.merfolk.android.MermaidColorScheme
import com.makeramen.merfolk.android.MermaidDiagram
import com.makeramen.merfolk.android.MermaidElement
import com.makeramen.merfolk.android.MermaidLayoutTarget
import com.makeramen.merfolk.android.MermaidRendering
import com.makeramen.merfolk.android.MermaidRequest
import com.makeramen.merfolk.android.MermaidState
import com.makeramen.merfolk.android.MermaidStream
import com.makeramen.merfolk.android.MermaidStyle
import com.makeramen.merfolk.android.MermaidTapEvent
import com.makeramen.merfolk.android.MermaidZoom
import com.makeramen.merfolk.android.SceneRenderer
import com.makeramen.merfolk.android.StaticLayoutTextMeasurer
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Draws a Mermaid diagram (native architecture doc, section 8). The same measurer and renderer as
 * `MermaidView`, so both draw identically.
 *
 * Each new [source] goes through the composable's streaming session: the drawing changes only when a
 * statement completes. Rendering runs off the main thread in a [LaunchedEffect], one render at a
 * time, newest request next; it is cancelled (inside the core) when the composable leaves or the
 * font changes. A colour-scheme change only redraws.
 *
 * Pan and zoom follow `MermaidView` ([zoom]; `kotlin/merfolk-android/README.md`, "Pan and zoom"):
 * pinch, double tap, drag and fling move a view transform and never re-render. Horizontal drags pan a
 * wide diagram; vertical drags scroll a parent `LazyColumn` unless the diagram is zoomed in and can
 * move that way, and what it cannot use goes to the parent through nested scrolling.
 *
 * @param isComplete false while the source is still streaming in: only complete statements are
 *   drawn, and errors and direction changes are held back until it is true.
 * @param zoom the initial fit and the gestures. A [source] that does not continue the previous one
 *   resets the zoom and pan.
 * @param adaptation whether the diagram is laid out for the width the composable is given
 *   ([MermaidAdaptation.Adaptive], the default: tighter spacing, narrower labels and a left-to-right
 *   flowchart turned to run down, only as far as needed to be readable at that width) or as the
 *   source asks. The width is read inside [modifier], so padding there is left out of it.
 * @param onTap an element was tapped (or clicked through accessibility).
 * @param tapTolerance how far outside an element a tap still counts, on screen.
 * @param placeholder shown before the first diagram, given an estimated height.
 * @param error shown when the source fails and there is no earlier diagram to keep.
 */
@Composable
public fun Mermaid(
    source: String,
    modifier: Modifier = Modifier,
    isComplete: Boolean = true,
    style: MermaidStyle = MermaidStyle(),
    zoom: MermaidZoom = MermaidZoom(),
    adaptation: MermaidAdaptation = MermaidAdaptation.Adaptive,
    onTap: ((MermaidTapEvent) -> Unit)? = null,
    onStateChange: ((MermaidState) -> Unit)? = null,
    tapTolerance: Dp = 12.dp,
    placeholder: @Composable (estimatedHeight: Dp) -> Unit = { Spacer(Modifier.fillMaxWidth().height(it)) },
    error: @Composable (MermaidState.Failed) -> Unit = { DefaultMermaidError(it, style) },
) {
    val resets = remember { ResetTracker() }
    val resetKey = resets.generation(source)
    // The layout is planned for the width this composable has, known only inside a subcomposition.
    // The box takes the host's modifier (so its padding, size and parent data apply as before) and
    // passes its constraints on unchanged: the diagram inside sizes itself exactly as it would alone.
    BoxWithConstraints(modifier, propagateMinConstraints = true) {
        val width = if (constraints.hasBoundedWidth) maxWidth.value.toDouble() else Double.POSITIVE_INFINITY
        val target = MermaidLayoutTarget.of(width, adaptation, zoom.minTextSize)
        val state = rememberMermaidState(source, isComplete, style, target)
        val currentOnStateChange by rememberUpdatedState(onStateChange)
        LaunchedEffect(state) { currentOnStateChange?.invoke(state) }
        MermaidContent(state, Modifier, style, zoom, onTap, tapTolerance, placeholder, error, resetKey)
    }
}

/** Draws a state from [rememberMermaidState], for hosts that hoist it. Wrap it in `key()` to reset the zoom. */
@Composable
public fun Mermaid(
    state: MermaidState,
    modifier: Modifier = Modifier,
    style: MermaidStyle = MermaidStyle(),
    zoom: MermaidZoom = MermaidZoom(),
    onTap: ((MermaidTapEvent) -> Unit)? = null,
    tapTolerance: Dp = 12.dp,
    placeholder: @Composable (estimatedHeight: Dp) -> Unit = { Spacer(Modifier.fillMaxWidth().height(it)) },
    error: @Composable (MermaidState.Failed) -> Unit = { DefaultMermaidError(it, style) },
) {
    MermaidContent(state, modifier, style, zoom, onTap, tapTolerance, placeholder, error, 0)
}

/** Counts sources that do not continue the one before: each starts a fresh zoom and pan, as `MermaidView.setSource` does. */
private class ResetTracker {
    private var last = ""
    private var count = 0

    fun generation(source: String): Int {
        if (!source.startsWith(last)) count++
        last = source
        return count
    }
}

@Composable
private fun MermaidContent(
    state: MermaidState,
    modifier: Modifier,
    style: MermaidStyle,
    zoom: MermaidZoom,
    onTap: ((MermaidTapEvent) -> Unit)?,
    tapTolerance: Dp,
    placeholder: @Composable (estimatedHeight: Dp) -> Unit,
    error: @Composable (MermaidState.Failed) -> Unit,
    resetKey: Int,
) {
    when (state) {
        is MermaidState.Ready -> MermaidDiagramContent(state.diagram, modifier, style, zoom, onTap, tapTolerance, resetKey)
        is MermaidState.Failed -> {
            val lastGood = state.lastGood
            if (lastGood != null) {
                MermaidDiagramContent(lastGood, modifier, style, zoom, onTap, tapTolerance, resetKey)
            } else {
                Box(modifier) { error(state) }
            }
        }
        is MermaidState.Placeholder -> BoxWithConstraints(modifier) {
            val width = if (constraints.hasBoundedWidth) maxWidth.value.toDouble() else Double.POSITIVE_INFINITY
            placeholder(state.estimatedHeight(width).dp)
        }
    }
}

/** One composable's streaming session, its newest request, and what is on screen. */
private class MermaidHolder(
    val stream: MermaidStream,
    val requests: MutableStateFlow<MermaidRequest?>,
    val state: MutableState<MermaidState>,
) {
    /** The request whose result is on screen, and the measurer, font size and layout target it was rendered with. */
    var applied: MermaidRequest? = null
    var appliedMeasurer: StaticLayoutTextMeasurer? = null
    var appliedFontSize: Double = 0.0
    var appliedTarget: MermaidLayoutTarget? = null
}

/**
 * Renders [source] and holds the result: Placeholder, Ready or Failed (with the last good diagram).
 * A diagram already in the scene cache is ready on the first frame. Pass the whole text so far each
 * time while it streams in, with [isComplete] false. [target] is the width class and adaptation to
 * lay it out for (`MermaidLayoutTarget.of(widthDp, adaptation)`); as authored by default.
 */
@Composable
public fun rememberMermaidState(
    source: String,
    isComplete: Boolean = true,
    style: MermaidStyle = MermaidStyle(),
    target: MermaidLayoutTarget = MermaidLayoutTarget.AsAuthored,
): MermaidState {
    val measurer = rememberMeasurer(style)
    val holder = remember {
        val stream = MermaidStream()
        val first = stream.update(source, isComplete)
        val initial: MermaidState = MermaidState.Placeholder()
        val known = first?.let { MermaidRendering.peek(it, measurer, style, initial, target) }
        val h = MermaidHolder(
            stream, MutableStateFlow(first),
            mutableStateOf(known ?: first?.let { MermaidRendering.pending(it, initial) } ?: initial),
        )
        if (known != null) {
            h.applied = first
            h.appliedMeasurer = measurer
            h.appliedFontSize = style.fontSize
            h.appliedTarget = target
        }
        h
    }
    // Cheap: asks the session whether anything visible changed. Never renders, so a new source never
    // cancels the render in flight.
    LaunchedEffect(holder, source, isComplete) {
        holder.stream.update(source, isComplete)?.let { holder.requests.value = it }
    }
    // One render at a time: the flow is conflated, so a slow render is followed by the newest
    // request only. Only inputs that change the layout restart this (a new width class among them);
    // colours never do.
    LaunchedEffect(holder, measurer, style.fontSize, target) {
        holder.requests.collect { request ->
            if (request == null) return@collect
            if (request === holder.applied && holder.appliedMeasurer === measurer && holder.appliedFontSize == style.fontSize &&
                holder.appliedTarget == target
            ) {
                return@collect
            }
            val state = holder.state
            val next = MermaidRendering.peek(request, measurer, style, state.value, target) ?: run {
                state.value = MermaidRendering.pending(request, state.value)
                MermaidRendering.render(request, measurer, style, state.value, target)
            }
            state.value = next
            holder.applied = request
            holder.appliedMeasurer = measurer
            holder.appliedFontSize = style.fontSize
            holder.appliedTarget = target
        }
    }
    return holder.state.value
}

/** The measurer for the current display, font scale and locale; a new one when they change. */
@Composable
private fun rememberMeasurer(style: MermaidStyle): StaticLayoutTextMeasurer {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val locales = configuration.locales.toLanguageTags()
    return remember(style.font, configuration.fontScale, configuration.densityDpi, locales) {
        StaticLayoutTextMeasurer.create(context, style.font)
    }
}

/** A host theme colour from Compose colours, one per scheme (see [MermaidStyle.colors]). */
public fun MermaidColor(light: Color, dark: Color = light): MermaidColor = MermaidColor(light.toArgb(), dark.toArgb())

@Composable
private fun isDark(style: MermaidStyle): Boolean = when (style.colorScheme) {
    MermaidColorScheme.Automatic -> isSystemInDarkTheme()
    MermaidColorScheme.Light -> false
    MermaidColorScheme.Dark -> true
}

/**
 * The pan and zoom of one drawn diagram. [version] changes on every move, and only the draw and the
 * placement of the semantics children read it, so a gesture redraws and re-places, nothing more.
 */
private class ZoomHolder {
    val viewport = DiagramViewport()
    var version by mutableIntStateOf(0)

    /** Whether each axis pans now; read in composition to enable the scrollables, so kept apart from [version]. */
    var pansHorizontally by mutableStateOf(false)
    var pansVertically by mutableStateOf(false)
    var width = 0
    var height = 0
    var zoomJob: Job? = null

    fun sync(diagram: MermaidDiagram, density: Float, fontSize: Double, zoom: MermaidZoom): DiagramViewport {
        // Called from measure and draw too, so it never bumps [version]: they already show the result.
        if (viewport.update(diagram, density, width, height, fontSize, zoom)) updateAxes()
        return viewport
    }

    /** A gesture or an action moved the transform. */
    fun changed() {
        version++
        updateAxes()
    }

    private fun updateAxes() {
        val h = viewport.overflowsHorizontally
        val v = viewport.overflowsVertically
        if (pansHorizontally != h) pansHorizontally = h
        if (pansVertically != v) pansVertically = v
    }
}

@Composable
private fun MermaidDiagramContent(
    diagram: MermaidDiagram,
    modifier: Modifier,
    style: MermaidStyle,
    zoom: MermaidZoom,
    onTap: ((MermaidTapEvent) -> Unit)?,
    tapTolerance: Dp,
    resetKey: Int,
) {
    val measurer = rememberMeasurer(style)
    val renderer = remember(measurer) { SceneRenderer(measurer) }
    val dark = isDark(style)
    val currentOnTap by rememberUpdatedState(onTap)
    val currentDiagram by rememberUpdatedState(diagram)
    val currentZoom by rememberUpdatedState(zoom)
    val fontSize by rememberUpdatedState(style.fontSize)
    val density = measurer.density
    val toleranceDp = tapTolerance.value
    val holder = remember(resetKey) { ZoomHolder() }
    val scope = rememberCoroutineScope()
    val gestures = zoom.gestures
    fun sync(): DiagramViewport = holder.sync(currentDiagram, density, fontSize, currentZoom)
    fun fire(element: MermaidElement) {
        currentOnTap?.invoke(
            MermaidTapEvent(
                element.id, element.kind, element.label, element.sourceRange,
                MermaidBounds(element.left, element.top, element.width, element.height), element.labelBounds,
            ),
        )
    }
    fun stopZoomAnimation() {
        holder.zoomJob?.cancel()
        holder.zoomJob = null
    }
    fun animateZoomTo(target: Double, focus: Offset): Boolean {
        val v = sync()
        stopZoomAnimation()
        val start = v.zoom
        val end = target.coerceIn(v.minZoom, v.maxZoom)
        if (kotlin.math.abs(end - start) < 1e-9) return false
        holder.zoomJob = scope.launch {
            animate(0f, 1f, animationSpec = tween(ZOOM_ANIMATION_MS)) { fraction, _ ->
                holder.viewport.zoomTo(start + (end - start) * fraction, focus.x.toDouble(), focus.y.toDouble())
                holder.changed()
            }
        }
        return true
    }
    fun zoomStep(factor: Double): Boolean {
        if (!currentZoom.gestures) return false
        val v = sync()
        return animateZoomTo(v.zoom * factor, Offset(holder.width / 2f, holder.height / 2f))
    }

    val overscroll = rememberOverscrollEffect()
    val horizontal = rememberScrollableState { delta ->
        stopZoomAnimation()
        val used = sync().panBy(delta.toDouble(), 0.0)[0].toFloat()
        if (used != 0f) holder.changed()
        used
    }
    val vertical = rememberScrollableState { delta ->
        stopZoomAnimation()
        val used = sync().panBy(0.0, delta.toDouble())[1].toFloat()
        if (used != 0f) holder.changed()
        used
    }

    Layout(
        content = {
            // Invisible semantics children, one per element, in reading order.
            for (element in diagram.elements) {
                Box(
                    Modifier.semantics {
                        contentDescription = element.label
                        traversalIndex = element.order.toFloat()
                        onClick {
                            fire(element)
                            true
                        }
                    },
                )
            }
        },
        modifier = modifier
            .semantics {
                isTraversalGroup = true
                contentDescription = diagram.summary
                if (gestures) {
                    customActions = listOf(
                        CustomAccessibilityAction(ZOOM_IN_LABEL) { zoomStep(ZOOM_STEP) },
                        CustomAccessibilityAction(ZOOM_OUT_LABEL) { zoomStep(1.0 / ZOOM_STEP) },
                    )
                    horizontalScrollAxisRange = ScrollAxisRange(
                        value = { sync().scrollX.toFloat() },
                        maxValue = { sync().maxScrollX.toFloat() },
                    )
                    verticalScrollAxisRange = ScrollAxisRange(
                        value = { sync().scrollY.toFloat() },
                        maxValue = { sync().maxScrollY.toFloat() },
                    )
                    // Scrolling forward shows more to the right or below: the diagram moves the other way.
                    scrollBy { x, y ->
                        stopZoomAnimation()
                        val used = sync().panBy(-x.toDouble(), -y.toDouble())
                        val moved = used[0] != 0.0 || used[1] != 0.0
                        if (moved) holder.changed()
                        moved
                    }
                }
            }
            .clipToBounds()
            .overscroll(overscroll)
            .scrollable(
                horizontal, Orientation.Horizontal, enabled = gestures && holder.pansHorizontally,
                overscrollEffect = overscroll,
            )
            .scrollable(
                vertical, Orientation.Vertical, enabled = gestures && holder.pansVertically,
                overscrollEffect = overscroll,
            )
            // Keyed on the holder too: a new source makes a new one, and a handler that kept the old
            // one would zoom a transform no longer on screen.
            .pointerInput(holder, gestures) {
                if (!gestures) return@pointerInput
                // Two fingers: zoom about the point between them, and pan as they move together.
                // Consumed, so neither the diagram's drags nor the parent list move meanwhile.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        if (event.changes.count { it.pressed } >= 2) {
                            stopZoomAnimation()
                            val change = event.calculateZoom()
                            val pan = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = true)
                            val v = sync()
                            v.panBy(pan.x.toDouble(), pan.y.toDouble())
                            v.zoomBy(change.toDouble(), centroid.x.toDouble(), centroid.y.toDouble())
                            holder.changed()
                            for (c in event.changes) if (c.positionChanged()) c.consume()
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .pointerInput(holder, diagram, gestures) {
                detectTapGestures(
                    onDoubleTap = if (gestures) { offset -> animateZoomTo(sync().doubleTapZoom(), offset) } else null,
                    onTap = { offset ->
                        val element = sync().fit().hitTest(diagram, offset.x, offset.y, toleranceDp)
                        if (element != null) fire(element)
                    },
                )
            }
            .drawBehind {
                holder.version // redraw on every pan and zoom
                val fit = sync().fit()
                drawIntoCanvas { canvas ->
                    val native = canvas.nativeCanvas
                    if (style.drawBackground) renderer.drawBackground(native, style, dark, size.width, size.height)
                    native.withTranslation(fit.offsetX, fit.offsetY) {
                        scale(fit.scale, fit.scale)
                        renderer.draw(this, diagram, style, dark)
                    }
                }
            },
    ) { measurables, constraints ->
        val maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth else null
        val desired = DiagramFit.desiredSize(diagram.width, diagram.height, density, maxWidth, zoom.initialFloor(style.fontSize))
        val width = if (constraints.hasFixedWidth) constraints.maxWidth else desired[0].coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = desired[1].coerceIn(constraints.minHeight, constraints.maxHeight)
        holder.width = width
        holder.height = height
        holder.version // re-measure the semantics children on every pan and zoom (never the diagram)
        val fit = sync().fit()
        val elements = diagram.elements
        // Clipped to the view, so a zoomed-in element never asks for more than Constraints can hold.
        val boxes = Array(elements.size) { fit.accessibilityBox(elements[it], MIN_A11Y_SIZE_DP, width, height) }
        val placeables = measurables.mapIndexed { i, measurable ->
            val b = boxes[i]
            measurable.measure(Constraints.fixed(b[2] - b[0], b[3] - b[1]))
        }
        layout(width, height) {
            placeables.forEachIndexed { i, placeable -> placeable.place(boxes[i][0], boxes[i][1]) }
        }
    }
}

private const val ZOOM_ANIMATION_MS = 250
private const val ZOOM_STEP = 1.5
private const val MIN_A11Y_SIZE_DP = 12f
private const val ZOOM_IN_LABEL = "Zoom in"
private const val ZOOM_OUT_LABEL = "Zoom out"

/** The default error UI: the first error message. */
@Composable
private fun DefaultMermaidError(failed: MermaidState.Failed, style: MermaidStyle) {
    val color = if (isDark(style)) Color(0xFFFFB4AB) else Color(0xFFB3261E)
    BasicText(failed.message, style = TextStyle(color = color, fontSize = 13.sp))
}
