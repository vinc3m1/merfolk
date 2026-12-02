package com.makeramen.merfolk.compose

import android.view.MotionEvent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.isOutOfBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.makeramen.merfolk.android.UnreadTokens
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.horizontalScrollAxisRange
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.semantics.verticalScrollAxisRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.withTranslation
import androidx.compose.foundation.gestures.stopScroll
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import com.makeramen.merfolk.android.DiagramFit
import com.makeramen.merfolk.android.DiagramViewport
import com.makeramen.merfolk.android.DrawingIndicator
import com.makeramen.merfolk.android.MermaidConfiguration
import com.makeramen.merfolk.android.MermaidLayoutTarget
import com.makeramen.merfolk.android.MermaidRenderLoop
import com.makeramen.merfolk.android.SceneRenderer
import com.makeramen.merfolk.android.StaticLayoutTextMeasurer
import com.makeramen.merfolk.android.contentDescription
import com.makeramen.merfolk.android.target
import com.makeramen.merfolk.core.MerfolkPreview
import com.makeramen.merfolk.core.MermaidAccessibility
import com.makeramen.merfolk.core.MermaidAdaptation
import com.makeramen.merfolk.core.MermaidColor
import com.makeramen.merfolk.core.MermaidColorScheme
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidElement
import com.makeramen.merfolk.core.MermaidFailure
import com.makeramen.merfolk.core.MermaidOptions
import com.makeramen.merfolk.core.MermaidPressEvent
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.MermaidTapEvent
import com.makeramen.merfolk.core.MermaidZoom

/**
 * Draws a Mermaid diagram (native architecture doc, section 8). The same measurer and renderer as
 * `MermaidView`, so both draw identically.
 *
 * Each new [source] goes through the composable's streaming session: the drawing changes only when a
 * statement completes. The parse of what changed and the layout run off the main thread, one render
 * at a time, newest source next (a source drawn before is shown on its first frame from the parse
 * and scene caches); a render is cancelled (inside the core) when the composable leaves or the font
 * changes, and one over its work budget fails (`MF3004`), the same on every device. A render not back
 * after a second shows a small progress indicator and "Drawing…" (the placeholder's
 * [MermaidPlaceholderScope.isDrawing]; over a streamed source's last good diagram, a pill). A
 * colour-scheme change only redraws.
 *
 * Pan and zoom follow `MermaidView` ([zoom]; `kotlin/merfolk-android/README.md`, "Pan and zoom"):
 * pinch, double tap, drag and fling move a view transform and never re-render. Horizontal drags pan a
 * wide diagram; vertical drags scroll a parent `LazyColumn` unless the diagram is zoomed in and can
 * move that way, and what it cannot use goes to the parent through nested scrolling.
 *
 * @param isComplete false while the source is still streaming in: only complete statements are
 *   drawn, and errors and direction changes are held back until it is true.
 * @param contentId which piece of content [source] is (a chat message's id, a document's), as for
 *   `MermaidView.setSource`: the last good diagram is kept behind an error, and the zoom and pan are
 *   kept, only within one content. A new id is new content, shown from a placeholder: nothing of the
 *   previous one stays on screen, in the semantics or under a tap. With none (null), a source that
 *   does not continue the previous one is new content. Pass one where one content's text changes in
 *   the middle (an editor).
 * @param zoom the initial fit and the gestures ([MermaidZoom.INLINE] by default; [MermaidZoom.FIXED]
 *   for a picture). A [source] that does not continue the previous one resets the zoom and pan, as
 *   do a new fit and narrower gestures.
 * @param options whether the diagram is laid out for the width the composable is given
 *   ([MermaidAdaptation.ADAPTIVE], the default: tighter spacing, narrower labels and a left-to-right
 *   flowchart turned to run down, only as far as needed to be readable at that width) or as the
 *   source asks, and the clock a Gantt chart's today line marks ([MermaidOptions.now]; null, the
 *   default, for none: merfolk never reads the clock). The width is read inside [modifier], so
 *   padding there is left out of it.
 * @param accessibility how TalkBack meets the diagram: [MermaidAccessibility.ELEMENTS] (the default)
 *   makes every element a stop of its own; [MermaidAccessibility.SUMMARY] makes the diagram one stop,
 *   read as its summary, with [onBackgroundTap]'s click "Open", [onLongPress]'s long click, the zoom
 *   actions and the scroll actions, and no element nodes: for list rows.
 * @param viewportState reads and sets the zoom and pan from code ([MermaidViewportState.resetZoom],
 *   [MermaidViewportState.zoomTo]). By default `Mermaid()` keeps its own from
 *   [rememberMermaidViewportState], so the zoom and pan survive activity recreation (rotation, a
 *   theme change, process death); pass `remember { MermaidViewportState() }` for one that is not saved.
 * @param onTap an element was tapped (or clicked through accessibility).
 * @param onBackgroundTap a tap hit no element (empty space, or farther than [tapTolerance] from every
 *   element) while a diagram is shown, or a screen reader clicked the diagram itself (at its centre).
 *   It waits for the double-tap timeout exactly when [onTap] does. The event has the diagram and no element.
 * @param onLongPress one finger stayed down for the long-press timeout without passing the touch slop,
 *   on an element (the event's) or on empty space, or a screen reader long-clicked one. The rest of
 *   that touch is neither a tap nor a pan, and the list does not scroll. Long presses are detected
 *   only while this is set; otherwise a long hold is a tap.
 * @param tapTolerance how far outside an element a tap still counts, on screen.
 * @param placeholder shown before the first diagram, given an estimated height, and in its scope
 *   [MermaidPlaceholderScope.isDrawing], true once a render has not come back after a second: the
 *   default shows a progress indicator and `MermaidConfiguration.strings.drawing` ("Drawing…") then,
 *   which TalkBack says once.
 * @param error shown when the source fails and there is no earlier diagram to keep, with why.
 */
@Composable
public fun Mermaid(
    source: String,
    modifier: Modifier = Modifier,
    isComplete: Boolean = true,
    contentId: Any? = null,
    style: MermaidStyle = LocalMermaidStyle.current,
    zoom: MermaidZoom = MermaidZoom.INLINE,
    options: MermaidOptions = MermaidOptions(),
    accessibility: MermaidAccessibility = MermaidAccessibility.ELEMENTS,
    viewportState: MermaidViewportState = rememberMermaidViewportState(),
    onTap: ((MermaidTapEvent) -> Unit)? = null,
    onBackgroundTap: ((MermaidPressEvent) -> Unit)? = null,
    onLongPress: ((MermaidPressEvent) -> Unit)? = null,
    onStateChange: ((MermaidState) -> Unit)? = null,
    tapTolerance: Dp = 12.dp,
    placeholder: @Composable MermaidPlaceholderScope.(estimatedHeight: Dp) -> Unit = { DefaultMermaidPlaceholder(it, isDrawing, style) },
    error: @Composable (MermaidFailure) -> Unit = { DefaultMermaidError(it, style) },
) {
    // The layout is planned for the width this composable has, known only inside a subcomposition.
    // The box takes the host's modifier (so its padding, size and parent data apply as before) and
    // passes its constraints on unchanged: the diagram inside sizes itself exactly as it would alone.
    BoxWithConstraints(modifier, propagateMinConstraints = true) {
        val width = if (constraints.hasBoundedWidth) maxWidth.value.toDouble() else Double.POSITIVE_INFINITY
        val target = options.target(width, zoom.minTextSize)
        val holder = rememberMermaidHolder(source, isComplete, style, target, contentId)
        val state = holder.state.value
        val currentOnStateChange by rememberUpdatedState(onStateChange)
        LaunchedEffect(state) { currentOnStateChange?.invoke(state) }
        // New content starts a fresh zoom and pan, as `MermaidView.setSource` does, from what was
        // asked of the state since the last composition.
        ShowContent(viewportState, ContentKey.Source(source, contentId))
        MermaidContent(
            state, Modifier, style, zoom, accessibility, viewportState, onTap, onBackgroundTap, onLongPress, tapTolerance, placeholder, error,
            holder.drawing.value,
        )
    }
}

/**
 * Draws [state] as it is: no parse and no render. To show a diagram the host already has (another
 * view's, a headless `MermaidDiagram.render`'s), pass `MermaidState.Ready(diagram)`: it is drawn on
 * the first frame, as it was laid out. The style's colour scheme, colours and background apply, but
 * its font and font size, the width and the adaptation do not, as they would need a new layout; pass
 * the style the diagram was rendered with, since the readable fit reads its font size. Its text is
 * drawn from the diagram's own text layouts, so this draws exactly what the first view did. A state
 * hoisted from [rememberMermaidState] (preview tier) works too.
 *
 * A diagram from other content (another render, or another source's stream) starts at the initial
 * fit, unless a restore or a zoom was asked while no `Mermaid()` showed [viewportState]
 * ([MermaidViewportState.restore]); the diagrams one streamed source
 * gives as it grows keep the zoom, as `Mermaid(source)` does. [accessibility] as for `Mermaid(source)`.
 */
@Composable
public fun Mermaid(
    state: MermaidState,
    modifier: Modifier = Modifier,
    style: MermaidStyle = LocalMermaidStyle.current,
    zoom: MermaidZoom = MermaidZoom.INLINE,
    accessibility: MermaidAccessibility = MermaidAccessibility.ELEMENTS,
    viewportState: MermaidViewportState = rememberMermaidViewportState(),
    onTap: ((MermaidTapEvent) -> Unit)? = null,
    onBackgroundTap: ((MermaidPressEvent) -> Unit)? = null,
    onLongPress: ((MermaidPressEvent) -> Unit)? = null,
    tapTolerance: Dp = 12.dp,
    placeholder: @Composable MermaidPlaceholderScope.(estimatedHeight: Dp) -> Unit = { DefaultMermaidPlaceholder(it, isDrawing, style) },
    error: @Composable (MermaidFailure) -> Unit = { DefaultMermaidError(it, style) },
) {
    // A diagram from other content starts a fresh zoom and pan, as `MermaidView.setDiagram` does.
    ShowContent(viewportState, state.diagram?.let { ContentKey.Given(it) })
    MermaidContent(
        state, modifier, style, zoom, accessibility, viewportState, onTap, onBackgroundTap, onLongPress, tapTolerance, placeholder, error,
        (state as? MermaidState.Placeholder)?.isDrawing == true,
    )
}

/**
 * Tells [viewportState] which content its `Mermaid()` shows ([MermaidViewportState.onContent]), at
 * every composition and at every call the host makes on the state: [MermaidViewportState.asks] is
 * read here, in a scope of its own, so a call recomposes only this and not the whole `Mermaid()`.
 */
@Composable
private fun ShowContent(viewportState: MermaidViewportState, key: ContentKey?) {
    viewportState.asks
    SideEffect { viewportState.onContent(key) }
}

@Composable
private fun MermaidContent(
    state: MermaidState,
    modifier: Modifier,
    style: MermaidStyle,
    zoom: MermaidZoom,
    accessibility: MermaidAccessibility,
    viewportState: MermaidViewportState,
    onTap: ((MermaidTapEvent) -> Unit)?,
    onBackgroundTap: ((MermaidPressEvent) -> Unit)?,
    onLongPress: ((MermaidPressEvent) -> Unit)?,
    tapTolerance: Dp,
    placeholder: @Composable MermaidPlaceholderScope.(estimatedHeight: Dp) -> Unit,
    error: @Composable (MermaidFailure) -> Unit,
    drawing: Boolean,
) {
    // Taps and long presses only on a diagram: never on the placeholder, or an error with none.
    // One call site for the diagram on screen, ready or the last good one behind an error: a good
    // diagram that turns into an error stays composed, so a drag, a zoom animation and TalkBack's
    // focus go on.
    val diagram = state.diagram
    when {
        diagram != null -> MermaidDiagramContent(diagram, modifier, style, zoom, accessibility, viewportState, onTap, onBackgroundTap, onLongPress, tapTolerance, drawing)
        state is MermaidState.Failed -> Box(modifier.drawingPill(drawing, style)) { error(state.failure) }
        state is MermaidState.Placeholder -> BoxWithConstraints(modifier) {
            val width = if (constraints.hasBoundedWidth) maxWidth.value.toDouble() else Double.POSITIVE_INFINITY
            // A very tall guess is cut to what Constraints can hold.
            val most = MAX_CONSTRAINT_PX / LocalDensity.current.density
            PlaceholderScope(state.isDrawing).placeholder(state.estimatedHeight(width).coerceAtMost(most.toDouble()).dp)
        }
    }
}

/** What a `Mermaid()` placeholder is given besides its estimated height. */
@Stable
public interface MermaidPlaceholderScope {
    /**
     * True once a render the composable asked for has not come back after a second (a slow or busy
     * device): show that it is still drawing. The default placeholder shows a small progress
     * indicator and `MermaidConfiguration.strings.drawing` ("Drawing…"), which TalkBack says once. Only
     * the work budget fails a diagram (`MF3004`), never the time it takes.
     */
    public val isDrawing: Boolean
}

private class PlaceholderScope(override val isDrawing: Boolean) : MermaidPlaceholderScope

/**
 * The default placeholder: empty space of the estimated [height], with the progress indicator and
 * "Drawing…" while [isDrawing], said once by TalkBack (a polite live region).
 */
@Composable
private fun DefaultMermaidPlaceholder(height: Dp, isDrawing: Boolean, style: MermaidStyle) {
    if (!isDrawing) {
        Spacer(Modifier.fillMaxWidth().height(height))
        return
    }
    val label = MermaidConfiguration.strings.drawing
    Spacer(
        Modifier.fillMaxWidth().height(height)
            .semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = label
            }
            .drawingIndicator(style, overDiagram = false),
    )
}

/**
 * Draws `MermaidView`'s "still drawing" indicator over this content: in the middle for a placeholder,
 * a pill at the top end corner [overDiagram]. The arc turns while the composable shows it.
 */
@Composable
private fun Modifier.drawingIndicator(style: MermaidStyle, overDiagram: Boolean): Modifier {
    val view = LocalView.current
    val dark = isDark(style)
    val indicator = remember(view) { DrawingIndicator(view) }
    val turn = rememberInfiniteTransition(label = "drawing")
    val angle = turn.animateFloat(0f, 360f, infiniteRepeatable(tween(DrawingIndicator.TURN_MS.toInt(), easing = LinearEasing)), label = "angle")
    val label = MermaidConfiguration.strings.drawing
    return drawWithContent {
        drawContent()
        drawIntoCanvas { canvas ->
            indicator.draw(canvas.nativeCanvas, 0f, 0f, size.width, size.height, dark, overDiagram, label, angle.value)
        }
    }
}

/** The pill over a failure kept on screen while a new render is out ([drawing]), with its live region. */
@Composable
private fun Modifier.drawingPill(drawing: Boolean, style: MermaidStyle): Modifier {
    if (!drawing) return this
    val label = MermaidConfiguration.strings.drawing
    return semantics {
        liveRegion = LiveRegionMode.Polite
        stateDescription = label
    }.drawingIndicator(style, overDiagram = true)
}

/**
 * One composable's content: its render loop (the same as `MermaidView`'s) and what is on screen. The
 * measurer, style and target are the latest composition's.
 */
private class MermaidHolder(
    override var measurer: StaticLayoutTextMeasurer,
    override var style: MermaidStyle,
    var target: MermaidLayoutTarget,
) : MermaidRenderLoop.Host {
    val state = mutableStateOf<MermaidState>(MermaidState.Placeholder())
    val loop = MermaidRenderLoop(this)

    /** The composition's scope; null until the first composition is done, so nothing is launched inside it. */
    var scope: CoroutineScope? = null

    /** The measurer and font size the loop last rendered with, to restart it when they change. */
    var renderedMeasurer: StaticLayoutTextMeasurer = measurer
    var renderedStyle: MermaidStyle = style

    override fun target(): MermaidLayoutTarget = target

    override fun launch(block: suspend () -> Unit): Job? = scope?.launch(renderFailures) { block() }

    /**
     * What escapes a render: running out of memory fails that render, and the composable goes on (the
     * renders catch it themselves; this is for what they cannot), as `MermaidView` does. Anything else
     * is a bug, rethrown.
     */
    private val renderFailures = CoroutineExceptionHandler { _, e ->
        if (e !is OutOfMemoryError) throw e
        loop.renderFailed()
    }

    /** [MermaidRenderLoop.isDrawing], for the pill over a diagram kept while a render is out. */
    val drawing = mutableStateOf(false)

    override fun stateChanged(old: MermaidState) {
        state.value = loop.state
        drawing.value = loop.isDrawing
    }

    override fun drawingChanged() {
        drawing.value = loop.isDrawing
    }

    override fun contentChanged() {}
}

/**
 * Renders [source] and holds the result: Placeholder, Ready or Failed (with the last good diagram of
 * the same content). A diagram already in the caches is ready on the first frame. Pass the whole text
 * so far each time while it streams in, with [isComplete] false. [target] is the width class and
 * adaptation to lay it out for (`MermaidLayoutTarget.of(widthDp, adaptation)`, with `withClock` for a
 * Gantt chart's today line); as authored by default. [contentId] as for `Mermaid()`: new content
 * starts from a placeholder on the frame it arrives. Preview tier (`@MerfolkPreview`): the layout
 * target may change in a minor release.
 */
@MerfolkPreview
@Composable
public fun rememberMermaidState(
    source: String,
    isComplete: Boolean = true,
    style: MermaidStyle = LocalMermaidStyle.current,
    target: MermaidLayoutTarget = MermaidLayoutTarget.AS_AUTHORED,
    contentId: Any? = null,
): MermaidState = rememberMermaidHolder(source, isComplete, style, target, contentId).state.value

/** [rememberMermaidState]'s holder: its state, and whether a render has been out over a second. */
@Composable
private fun rememberMermaidHolder(
    source: String,
    isComplete: Boolean,
    style: MermaidStyle,
    target: MermaidLayoutTarget,
    contentId: Any?,
): MermaidHolder {
    val measurer = rememberMeasurer(style)
    val scope = rememberCoroutineScope()
    val lineage = remember { ContentLineage() }
    // New content is a new holder, made on this frame: nothing of the old one is returned.
    lineage.show(ContentKey.Source(source, contentId))
    val generation = lineage.generation
    val holder = remember(generation) {
        MermaidHolder(measurer, style, target).also {
            // On this frame, with nothing launched: a source seen before comes from the caches.
            it.loop.setSource(source, isComplete, contentId)
        }
    }
    holder.measurer = measurer
    holder.style = style
    holder.target = target
    DisposableEffect(holder, scope) {
        // A supervisor of the renders, under the composition's job: a render that fails goes to the
        // holder's handler (out of memory: that render fails), never up to the composition.
        val renders = SupervisorJob(scope.coroutineContext[Job])
        holder.scope = CoroutineScope(scope.coroutineContext + renders)
        onDispose {
            holder.loop.cancel()
            renders.cancel()
            holder.scope = null
        }
    }
    // Cheap: the parse and the layout run in the loop's render, off the main thread.
    LaunchedEffect(holder, source, isComplete) {
        holder.loop.setSource(source, isComplete, contentId)
        holder.loop.submit()
    }
    // A new measurer or font size renders again; a new width class renders what it has not yet.
    LaunchedEffect(holder, measurer, style.fontSize, style.sourceStyles, style.minFontSize, target) {
        if (measurer !== holder.renderedMeasurer || style.changesLayout(holder.renderedStyle)) {
            holder.renderedMeasurer = measurer
            holder.renderedStyle = style
            holder.loop.restart()
        } else {
            holder.loop.submit()
        }
    }
    return holder
}

/** The measurer for the current display, font scale and locale; a new one when they change. */
@Composable
internal fun rememberMeasurer(style: MermaidStyle): StaticLayoutTextMeasurer {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val locales = configuration.locales.toLanguageTags()
    val bold = StaticLayoutTextMeasurer.weightAdjustment(configuration)
    return remember(style.font, configuration.fontScale, configuration.densityDpi, locales, bold) {
        StaticLayoutTextMeasurer.create(context, style.font)
    }
}

/** A host theme colour from Compose colours, one per scheme (see [MermaidStyle.colors]). */
public fun MermaidColor(light: Color, dark: Color = light): MermaidColor = MermaidColor(light.toArgb(), dark.toArgb())

@Composable
internal fun isDark(style: MermaidStyle): Boolean = when (style.colorScheme) {
    MermaidColorScheme.AUTOMATIC -> LocalMermaidDarkTheme.current ?: isSystemInDarkTheme()
    MermaidColorScheme.LIGHT -> false
    MermaidColorScheme.DARK -> true
}

@Composable
private fun MermaidDiagramContent(
    diagram: MermaidDiagram,
    modifier: Modifier,
    style: MermaidStyle,
    zoom: MermaidZoom,
    accessibility: MermaidAccessibility,
    holder: MermaidViewportState,
    onTap: ((MermaidTapEvent) -> Unit)?,
    onBackgroundTap: ((MermaidPressEvent) -> Unit)?,
    onLongPress: ((MermaidPressEvent) -> Unit)?,
    tapTolerance: Dp,
    drawing: Boolean,
) {
    val measurer = rememberMeasurer(style)
    val renderer = remember(measurer) { SceneRenderer(measurer) }
    val dark = isDark(style)
    val high = rememberHighContrast(style)
    val context = LocalContext.current
    LaunchedEffect(style.colors) { UnreadTokens.warn(context, style) }
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnBackgroundTap by rememberUpdatedState(onBackgroundTap)
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    val longPresses = onLongPress != null
    // Whether the touch in progress turned into a long press, or new content came under it: the rest
    // of it neither pans nor zooms.
    val press = remember { PressState() }
    // Read through these, the gesture handlers live across diagrams: a streamed diagram of the same
    // content keeps the touch in progress (a tap waiting for the double-tap timeout, a long press).
    val currentDiagram by rememberUpdatedState(diagram)
    val currentZoom by rememberUpdatedState(zoom)
    val fontSize by rememberUpdatedState(style.fontSize)
    val density by rememberUpdatedState(measurer.density)
    val toleranceDp by rememberUpdatedState(tapTolerance.value)
    val scope = rememberCoroutineScope()
    // Zoom animations run in this scope (it has the frame clock); calls wait for a layout once the diagram leaves.
    DisposableEffect(holder, scope) {
        holder.animationScope = scope
        onDispose { holder.detach() }
    }
    val pans = zoom.pans
    val zooms = zoom.zooms
    // With the two-finger pan, one finger never moves the diagram: its drags are the list's.
    val twoFingers = zoom.twoFingerPan
    val view = LocalView.current
    val currentView by rememberUpdatedState(view)
    // The top of what shows of this composable, in its own pixels: above 0 once a scrolling parent
    // has moved part of it out of sight. A sequence diagram pins its participant row there.
    val visibleTop = remember { mutableFloatStateOf(0f) }
    val visibleLeft = remember { mutableFloatStateOf(0f) }
    fun sync(): DiagramViewport = holder.sync(currentDiagram, density, fontSize, currentZoom)
    /** Tells the host of a tap at [at] on [element], in this composable's pixels; null for an accessibility click, at its centre. */
    fun fire(element: MermaidElement, at: Offset?) {
        val handler = currentOnTap ?: return
        val bounds = sync().fit().tapBounds(element)
        handler(if (at == null) MermaidTapEvent.centred(element, bounds) else MermaidTapEvent.of(element, at.x.toDouble(), at.y.toDouble(), bounds))
    }
    /**
     * A press at [at] on [element], or on empty space (null), in this composable's pixels; null for an
     * accessibility action, at the element's centre, or the composable's with none.
     */
    fun pressEvent(element: MermaidElement?, at: Offset?): MermaidPressEvent {
        val d = currentDiagram
        val bounds = element?.let { sync().fit().tapBounds(it) }
        return when {
            at != null -> MermaidPressEvent(d, element, at.x.toDouble(), at.y.toDouble(), bounds)
            bounds != null -> MermaidPressEvent(d, element, (bounds.left + bounds.right) / 2.0, (bounds.top + bounds.bottom) / 2.0, bounds)
            else -> MermaidPressEvent(d, null, holder.width / 2.0, holder.height / 2.0, null)
        }
    }
    fun fireBackgroundTap(at: Offset?) {
        val handler = currentOnBackgroundTap ?: return
        handler(pressEvent(null, at))
    }
    fun fireLongPress(element: MermaidElement?, at: Offset?) {
        val handler = currentOnLongPress ?: return
        handler(pressEvent(element, at))
    }
    /** The element at [offset], in this composable's pixels: a pinned header or column is hit where it is drawn, before what it covers. */
    fun hit(offset: Offset): MermaidElement? =
        sync().fit().hitTest(currentDiagram, offset.x, offset.y, toleranceDp, visibleLeft.floatValue, visibleTop.floatValue)
    fun stopZoomAnimation() = holder.stopZoomAnimation()
    fun animateZoomTo(target: Double, focus: Offset): Boolean {
        sync()
        return holder.launchZoomAnimation(scope, target, focus.x, focus.y) != null
    }
    fun zoomStep(factor: Double): Boolean {
        if (!currentZoom.zooms) return false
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
    // New content and the state's calls stop a fling where it is, as on `MermaidView`: at once, so no
    // frame of it moves what comes next. A drag in progress (a higher priority) goes on.
    DisposableEffect(holder, scope, horizontal, vertical) {
        val stop = {
            scope.launch(start = CoroutineStart.UNDISPATCHED) { horizontal.stopScroll() }
            scope.launch(start = CoroutineStart.UNDISPATCHED) { vertical.stopScroll() }
            Unit
        }
        holder.stopFling = stop
        onDispose { if (holder.stopFling === stop) holder.stopFling = null }
    }

    // One stop: the diagram's own node, merged, with no element children.
    val summary = accessibility == MermaidAccessibility.SUMMARY
    Layout(
        content = {
            // Invisible semantics children, one per element, in reading order.
            val strings = MermaidConfiguration.strings
            if (!summary) for (element in diagram.elements) {
                Box(
                    Modifier.semantics {
                        // Compose has no role description, so the role (or `link`) follows the label:
                        // TalkBack says what it says on MermaidView's virtual views.
                        contentDescription = elementDescription(element.label, strings.roleDescription(element))
                        traversalIndex = element.order.toFloat()
                        // Clickable only when the host listens: TalkBack must not offer a click that does nothing.
                        if (onTap != null) {
                            onClick {
                                fire(element, null)
                                true
                            }
                        }
                        // Long-clickable only with an onLongPress: that element, at its centre.
                        if (onLongPress != null) {
                            onLongClick {
                                fireLongPress(element, null)
                                true
                            }
                        }
                    },
                )
            }
        },
        modifier = modifier
            .semantics(mergeDescendants = summary) {
                if (!summary) isTraversalGroup = true
                contentDescription = diagram.contentDescription
                // A tap on empty space and a long press, only while something listens: TalkBack's
                // double tap and double-tap-and-hold on the diagram itself. With the elements, the
                // element children stay focusable leaves of their own, so TalkBack still reaches each one.
                if (onBackgroundTap != null) {
                    onClick(label = MermaidConfiguration.strings.backgroundTapAction) {
                        fireBackgroundTap(null)
                        true
                    }
                }
                if (onLongPress != null) {
                    onLongClick {
                        fireLongPress(null, null)
                        true
                    }
                }
                if (zooms) {
                    val strings = MermaidConfiguration.strings
                    customActions = listOf(
                        CustomAccessibilityAction(strings.zoomIn) { zoomStep(ZOOM_STEP) },
                        CustomAccessibilityAction(strings.zoomOut) { zoomStep(1.0 / ZOOM_STEP) },
                    )
                }
                // Whatever the gestures: a screen reader reaches all of an overflowing diagram.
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
                // A render of more of the source is out over a second: TalkBack says "Drawing…" once.
                if (drawing) {
                    liveRegion = LiveRegionMode.Polite
                    stateDescription = MermaidConfiguration.strings.drawing
                }
            }
            .clipToBounds()
            .shareDragsWithViewParent(view, holder, pans, oneFinger = !twoFingers, twoFingers = zooms || twoFingers, { press.ended }) { sync() }
            .overscroll(overscroll)
            .scrollable(
                horizontal, Orientation.Horizontal, enabled = pans && !twoFingers && holder.pansHorizontally,
                overscrollEffect = overscroll,
            )
            .scrollable(
                vertical, Orientation.Vertical, enabled = pans && !twoFingers && holder.pansVertically,
                overscrollEffect = overscroll,
            )
            // Keyed on the state too: a host can pass another, and a handler that kept the old one
            // would zoom a transform no longer on screen. And on the whole zoom value, so a new one
            // never leaves a handler that reads the old gestures.
            .pointerInput(holder, zoom) {
                if (!zooms && !twoFingers) return@pointerInput
                // Two fingers: zoom about the point between them (only when the gestures zoom), and
                // pan as they move together. Consumed, so neither the diagram's drags nor the parent
                // list move meanwhile; a list already dragging when the second finger lands stops
                // there, with no fling.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        // After a long press, or new content, the rest of the touch does nothing.
                        if (event.changes.count { it.pressed } >= 2 && !press.ended) {
                            stopZoomAnimation()
                            val change = event.calculateZoom()
                            val pan = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = true)
                            val v = sync()
                            v.panBy(pan.x.toDouble(), pan.y.toDouble())
                            if (zooms) v.zoomBy(change.toDouble(), centroid.x.toDouble(), centroid.y.toDouble())
                            holder.changed()
                            for (c in event.changes) if (c.positionChanged()) c.consume()
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            // Not keyed on the diagram: a streamed diagram of the same content keeps the tap in
            // progress. New content ends it ([loseTouchOnNewContent], and the content checks inside).
            .pointerInput(holder, zoom) {
                // With no double tap to wait for, a tap fires on release.
                detectTaps(
                    press = press,
                    content = { holder.content },
                    onDoubleTap = if (zoom.doubleTapZooms) { offset -> animateZoomTo(sync().doubleTapZoom(), offset) } else null,
                    onTap = { offset ->
                        val element = hit(offset)
                        if (element != null) fire(element, offset) else fireBackgroundTap(offset)
                    },
                )
            }
            // Inside the tap detector, so it sees each event first: once it has fired, it consumes the
            // rest of the touch, which cancels the tap, the drags and the list's scrolling.
            .detectLongPress(longPresses, press, holder) { offset ->
                // A View list around the composition must not take the rest of the touch either.
                currentView.parent?.requestDisallowInterceptTouchEvent(true)
                fireLongPress(hit(offset), offset)
            }
            // Innermost, so it sees each event before the others: once the content changes under a
            // finger, it consumes the rest of the touch.
            .loseTouchOnNewContent(holder, press) { currentZoom }
            .onGloballyPositioned { coordinates ->
                if (!diagram.hasStickyHeader && !diagram.hasStickyColumn) return@onGloballyPositioned
                val bounds = coordinates.boundsInWindow()
                val position = coordinates.positionInWindow()
                val top = bounds.top - position.y
                val clamped = if (top > 0f) top else 0f
                if (clamped != visibleTop.floatValue) visibleTop.floatValue = clamped
                val left = bounds.left - position.x
                val clampedLeft = if (left > 0f) left else 0f
                if (clampedLeft != visibleLeft.floatValue) visibleLeft.floatValue = clampedLeft
            }
            .drawBehind {
                holder.version // redraw on every pan and zoom
                val fit = sync().fit()
                drawIntoCanvas { canvas ->
                    val native = canvas.nativeCanvas
                    if (style.drawBackground) renderer.drawBackground(native, style, diagram, dark, size.width, size.height, high)
                    native.withTranslation(fit.offsetX, fit.offsetY) {
                        scale(fit.scale, fit.scale)
                        renderer.draw(this, diagram, style, dark, high)
                    }
                    // A sequence diagram's participant row, pinned to the top of what shows.
                    if (diagram.hasStickyHeader) renderer.drawStickyHeader(native, diagram, style, dark, fit, visibleTop.floatValue, size.width, high)
                    // A Gantt chart's task names on a phone, pinned to the left of what shows.
                    if (diagram.hasStickyColumn) {
                        renderer.drawStickyColumn(native, diagram, style, dark, fit, visibleLeft.floatValue, visibleTop.floatValue, size.height, high)
                    }
                }
            }
            // A render of more of the source is out over a second: the pill over the diagram kept meanwhile.
            .then(if (drawing) Modifier.drawingIndicator(style, overDiagram = true) else Modifier),
    ) { measurables, constraints ->
        val maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth else null
        // Only the contain fit reads the height: it takes what it is offered.
        val maxHeight = if (constraints.hasBoundedHeight) constraints.maxHeight else null
        val desired = DiagramFit.desiredSize(diagram.width, diagram.height, density, maxWidth, maxHeight, zoom, style.fontSize)
        val width = if (constraints.hasFixedWidth) constraints.maxWidth else desired[0].coerceIn(constraints.minWidth, constraints.maxWidth)
        // A very tall diagram is cut to what a layout can be (2^24 px); it pans inside.
        val height = desired[1].coerceIn(constraints.minHeight, constraints.maxHeight).coerceAtMost(MAX_LAYOUT_PX)
        holder.width = width
        holder.height = height
        holder.version // re-measure the semantics children on every pan and zoom (never the diagram)
        val fit = sync().fit()
        val elements = diagram.elements
        // Clipped to the view, and each side to what Constraints can hold in both (2^15 px), so neither
        // a zoomed-in element nor one of a very tall diagram asks for more.
        val boxes = Array(measurables.size) { fit.accessibilityBox(elements[it], MIN_A11Y_SIZE_DP, width, height) }
        val placeables = measurables.mapIndexed { i, measurable ->
            val b = boxes[i]
            measurable.measure(Constraints.fixed((b[2] - b[0]).coerceAtMost(MAX_SEMANTICS_PX), (b[3] - b[1]).coerceAtMost(MAX_SEMANTICS_PX)))
        }
        layout(width, height) {
            placeables.forEachIndexed { i, placeable -> placeable.place(boxes[i][0], boxes[i][1]) }
        }
    }
}

private const val ZOOM_STEP = 1.5

/** Whether the touch in progress turned into a long press, or lost its diagram: the rest of it neither pans nor zooms. */
private class PressState {
    var longPressed = false

    /** New content, a new fit or other gestures came while the touch was down ([loseTouchOnNewContent]). */
    var lost = false

    /** The rest of the touch does nothing here. */
    val ended: Boolean get() = longPressed || lost

    /**
     * While [detectTaps] waits for the second press of a double tap: the content its tap was on, and
     * the earliest a second press may go down. The long-press detector reads it, so the two agree on
     * which press is a second one: none after a double tap, a cancelled touch or a pinch.
     */
    var secondPress: SecondPress? = null
}

/** A second press [detectTaps] waits for: on content [content], going down at [earliest] or later. */
private class SecondPress(val content: Int, val earliest: Long)

/**
 * New content under a finger, as on `MermaidView`: when [holder] shows other content
 * ([MermaidViewportState.content]: a new content id, a source that does not continue the last, a
 * diagram from other content) while a touch is down, or [zoom] gets a new fit, gestures, pan or double
 * tap, every change of the rest of that touch is consumed and [press] says it is lost. The drags stop
 * where they are (a stretched edge springs back) and the pinch and the taps do nothing, so the new
 * diagram stays at its initial fit until the next finger down. Without it a diagram ready on the same
 * frame (from the caches) took the rest of the drag. A stream of the same content that grows is the
 * same content: the touch goes on.
 *
 * A touch this composable did not see begin is lost from its start: one whose first finger went down
 * before the diagram composable was there (on a given placeholder, a source in no cache, the other
 * `Mermaid()` call site, or no `Mermaid()` at all), or elsewhere in the window. Compose hands such a composable a finger already
 * down as a new one at its next move, and a second finger as a first: without this, that move panned
 * the new diagram and a lift was a tap on it. So, as on `MermaidView` (where that touch stays the
 * platform's), nothing of it acts on the diagram until every finger lifts.
 */
private fun Modifier.loseTouchOnNewContent(holder: MermaidViewportState, press: PressState, zoom: () -> MermaidZoom): Modifier =
    pointerInput(holder) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            press.lost = !beganHere(currentEvent)
            val content = holder.content
            val down = zoom()
            do {
                val event = awaitPointerEvent()
                val now = zoom()
                if (!press.lost && (holder.content != content || now.fit != down.fit || now.gestures != down.gestures || now.pan != down.pan || now.doubleTap != down.doubleTap)) {
                    press.lost = true
                }
                if (press.lost) for (c in event.changes) c.consume()
            } while (event.changes.any { it.pressed })
        }
    }

/**
 * Whether [first], the first event of a touch on this composable, is that touch's first finger down
 * on the screen (`ACTION_DOWN`), not a finger already down elsewhere or before the composable came.
 * An event with no platform event behind it is taken as one.
 */
private fun beganHere(first: PointerEvent): Boolean {
    val event = first.motionEvent ?: return true
    return event.actionMasked == MotionEvent.ACTION_DOWN
}

/**
 * Taps and, with [onDoubleTap], double taps, as `detectTapGestures` finds them (the same timeouts, the
 * first tap firing when no second follows or the second is no tap), except that a finger that moves
 * past the touch slop is a drag and no tap, whoever takes the drag, as on the View
 * (`GestureDetector`). `detectTapGestures` takes a swipe that nothing consumes and that ends inside the
 * composable for a tap, and two of them for a double tap: a sideways swipe across a vertical list, or
 * any one-finger swipe with the two-finger pan or no gestures. With no [onDoubleTap], a tap fires on
 * release.
 *
 * A tap belongs to the [content] it went down on: once new content comes, a tap still waiting for the
 * double-tap timeout does nothing, and the next press is a first press on the new content (a tap of
 * its own, or a long press), never the second of a double tap, as on the View, whose
 * `GestureDetector` drops the waiting tap. A streamed diagram of the same content keeps it. A second
 * press that is cancelled (the platform took the touch, or the composable went with that press down)
 * or gets a second finger (a pinch) drops it too, as `GestureDetector` does.
 */
private suspend fun PointerInputScope.detectTaps(press: PressState, content: () -> Int, onDoubleTap: ((Offset) -> Unit)?, onTap: (Offset) -> Unit) {
    awaitEachGesture {
        var down = awaitFirstDown()
        while (true) {
            val shown = content()
            down.consume()
            val up = awaitTapUp(down) ?: return@awaitEachGesture
            up.consume()
            if (onDoubleTap == null) {
                if (content() == shown) onTap(up.position)
                return@awaitEachGesture
            }
            // Said while it waits, for the long-press detector, which sees the next down first.
            press.secondPress = SecondPress(shown, up.uptimeMillis + viewConfiguration.doubleTapMinTimeMillis)
            val secondDown = try {
                awaitSecondDown(up)
            } finally {
                press.secondPress = null
            }
            if (content() != shown) {
                // The waiting tap went with its content; a press on the new one starts afresh.
                down = secondDown ?: return@awaitEachGesture
                continue
            }
            if (secondDown == null) {
                onTap(up.position)
                return@awaitEachGesture
            }
            secondDown.consume()
            // Null when the second press outlasts the long-press timeout; empty when it is no tap.
            val second = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { listOfNotNull(awaitTapUp(secondDown)) }
            val secondUp = second?.firstOrNull()
            if (secondUp != null) {
                secondUp.consume()
                onDoubleTap(secondUp.position)
                return@awaitEachGesture
            }
            // The second press was cancelled (the composable went, or the platform took the touch), or
            // a second finger made it a pinch: the first tap goes with it, as `GestureDetector` drops
            // it on the View.
            if (second != null) {
                val pressed = currentEvent.changes.count { it.pressed }
                if (pressed == 0 || pressed > 1) return@awaitEachGesture
            }
            // The first press was a tap; a held or dragged second one does nothing more.
            if (content() == shown) onTap(up.position)
            if (second == null) {
                do {
                    val event = awaitPointerEvent()
                    for (c in event.changes) c.consume()
                } while (event.changes.any { it.pressed })
            }
            return@awaitEachGesture
        }
    }
}

/**
 * The up that ends a tap begun by [down], or null when the press is no tap: a change was consumed (a
 * drag, the two-finger pan or a long press took it), or a finger left the composable, or [down]'s
 * finger moved past the touch slop, or a second finger went down (however still both are).
 */
private suspend fun AwaitPointerEventScope.awaitTapUp(down: PointerInputChange): PointerInputChange? {
    val slop = viewConfiguration.touchSlop
    while (true) {
        val event = awaitPointerEvent()
        val change = event.changes.firstOrNull { it.id == down.id }
        if (change != null && (change.position - down.position).getDistance() > slop) return null
        // A second finger makes the touch a pinch to its end, as `GestureDetector` cancels its tap.
        if (event.changes.count { it.pressed } > 1) return null
        if (event.changes.all { it.changedToUp() }) return event.changes[0]
        if (event.changes.any { it.isConsumed || it.isOutOfBounds(size, extendedTouchPadding) }) return null
        // A drag consumed further out (a list) shows on the final pass of the same event.
        val check = awaitPointerEvent(PointerEventPass.Final)
        if (check.changes.any { it.isConsumed }) return null
    }
}

/**
 * The next finger down within the double-tap timeout of [firstUp] (and not sooner than its minimum,
 * [SecondPress.earliest]), or null.
 */
private suspend fun AwaitPointerEventScope.awaitSecondDown(firstUp: PointerInputChange): PointerInputChange? =
    withTimeoutOrNull(viewConfiguration.doubleTapTimeoutMillis) {
        val earliest = firstUp.uptimeMillis + viewConfiguration.doubleTapMinTimeMillis
        var change: PointerInputChange
        do {
            change = awaitFirstDown()
        } while (change.uptimeMillis < earliest)
        change
    }

/**
 * A long press, while [enabled]: one finger down for the long-press timeout without passing the touch
 * slop, and no second finger. Not `detectTapGestures`' own, which fires however far the finger has
 * moved inside the composable and with two fingers down. Not on the second press of a double tap,
 * which is the tap detector's: a press is one exactly when that detector waits for it
 * ([PressState.secondPress]), so a press right after a double tap, a cancelled touch or new content
 * is a first press, as in `GestureDetector`. Once it fires ([onLongPress], where the finger went
 * down), every change of the touch is consumed until the last finger lifts, so the tap detector
 * cancels its tap, and the drags and the list never start; [press] says so meanwhile. A press held
 * while new content comes ([MermaidViewportState.content]) is no long press; one held while a
 * streamed diagram of the same content comes is.
 */
private fun Modifier.detectLongPress(enabled: Boolean, press: PressState, holder: MermaidViewportState, onLongPress: (Offset) -> Unit): Modifier =
    pointerInput(enabled, holder) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val shown = holder.content
            // A new touch: whatever the last one was is over.
            press.longPressed = false
            // Not on a touch that began without this composable ([loseTouchOnNewContent], which sees it first).
            if (!enabled || press.lost) return@awaitEachGesture
            // The second press of a double tap is the tap detector's (still waiting for it: it is outside this one).
            val second = press.secondPress
            if (second != null && second.content == shown && down.uptimeMillis >= second.earliest) return@awaitEachGesture
            val slop = viewConfiguration.touchSlop
            val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                var over = false
                while (!over) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null || !change.pressed) {
                        over = true
                    } else if (event.changes.count { it.pressed } > 1 || change.isConsumed || (change.position - down.position).getDistance() > slop) {
                        over = true
                    }
                }
                true
            }
            if (ended != null || holder.content != shown || press.lost) return@awaitEachGesture
            press.longPressed = true
            onLongPress(down.position)
            // The rest of the touch is the long press's.
            do {
                val event = awaitPointerEvent()
                for (c in event.changes) c.consume()
            } while (event.changes.any { it.pressed })
        }
    }

/**
 * An element's content description: its label, then its role description (`Stadium, node`), as
 * TalkBack reads a MermaidView virtual view's label and role description. Either may be empty (a
 * host's [com.makeramen.merfolk.core.MermaidStrings] can return "" to drop the role).
 */
internal fun elementDescription(label: String, role: String): String = when {
    role.isEmpty() -> label
    label.isEmpty() -> role
    else -> "$label, $role"
}
private const val MIN_A11Y_SIZE_DP = 12f

/** The largest side of a layout Compose takes (2^24 - 1 px). */
private const val MAX_LAYOUT_PX = (1 shl 24) - 1

/** The largest side Constraints hold for both sides at once (2^15 - 1 px). */
private const val MAX_SEMANTICS_PX = (1 shl 15) - 1

/** The largest fixed height Constraints hold beside a width under 2^13 px (2^18 - 2 px). */
private const val MAX_CONSTRAINT_PX = (1 shl 18) - 2

/** The default error UI: the first error message. */
@Composable
private fun DefaultMermaidError(failed: MermaidFailure, style: MermaidStyle) {
    val color = if (isDark(style)) Color(0xFFFFB4AB) else Color(0xFFB3261E)
    BasicText(failed.message, style = TextStyle(color = color, fontSize = 13.sp))
}
