package com.makeramen.merfolk.compose

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.withTranslation
import com.makeramen.merfolk.android.DiagramFit
import com.makeramen.merfolk.android.MermaidColor
import com.makeramen.merfolk.android.MermaidColorScheme
import com.makeramen.merfolk.android.MermaidDiagram
import com.makeramen.merfolk.android.MermaidBounds
import com.makeramen.merfolk.android.MermaidElement
import com.makeramen.merfolk.android.MermaidRendering
import com.makeramen.merfolk.android.MermaidRequest
import com.makeramen.merfolk.android.MermaidState
import com.makeramen.merfolk.android.MermaidStream
import com.makeramen.merfolk.android.MermaidStyle
import com.makeramen.merfolk.android.MermaidTapEvent
import com.makeramen.merfolk.android.SceneRenderer
import com.makeramen.merfolk.android.StaticLayoutTextMeasurer
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Draws a Mermaid diagram (native architecture doc, section 8). The same measurer and renderer as
 * `MermaidView`, so both draw identically.
 *
 * Each new [source] goes through the composable's streaming session: the drawing changes only when a
 * statement completes. Rendering runs off the main thread in a [LaunchedEffect], one render at a
 * time, newest request next; it is cancelled (inside the core) when the composable leaves or the
 * font changes. A colour-scheme change only redraws.
 *
 * @param isComplete false while the source is still streaming in: only complete statements are
 *   drawn, and errors and direction changes are held back until it is true.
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
    onTap: ((MermaidTapEvent) -> Unit)? = null,
    onStateChange: ((MermaidState) -> Unit)? = null,
    tapTolerance: Dp = 12.dp,
    placeholder: @Composable (estimatedHeight: Dp) -> Unit = { Spacer(Modifier.fillMaxWidth().height(it)) },
    error: @Composable (MermaidState.Failed) -> Unit = { DefaultMermaidError(it, style) },
) {
    val state = rememberMermaidState(source, isComplete, style)
    val currentOnStateChange by rememberUpdatedState(onStateChange)
    LaunchedEffect(state) { currentOnStateChange?.invoke(state) }
    Mermaid(state, modifier, style, onTap, tapTolerance, placeholder, error)
}

/** Draws a state from [rememberMermaidState], for hosts that hoist it. */
@Composable
public fun Mermaid(
    state: MermaidState,
    modifier: Modifier = Modifier,
    style: MermaidStyle = MermaidStyle(),
    onTap: ((MermaidTapEvent) -> Unit)? = null,
    tapTolerance: Dp = 12.dp,
    placeholder: @Composable (estimatedHeight: Dp) -> Unit = { Spacer(Modifier.fillMaxWidth().height(it)) },
    error: @Composable (MermaidState.Failed) -> Unit = { DefaultMermaidError(it, style) },
) {
    when (state) {
        is MermaidState.Ready -> MermaidDiagramContent(state.diagram, modifier, style, onTap, tapTolerance)
        is MermaidState.Failed -> {
            val lastGood = state.lastGood
            if (lastGood != null) {
                MermaidDiagramContent(lastGood, modifier, style, onTap, tapTolerance)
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
    /** The request whose result is on screen, and the measurer and font size it was rendered with. */
    var applied: MermaidRequest? = null
    var appliedMeasurer: StaticLayoutTextMeasurer? = null
    var appliedFontSize: Double = 0.0
}

/**
 * Renders [source] and holds the result: Placeholder, Ready or Failed (with the last good diagram).
 * A diagram already in the scene cache is ready on the first frame. Pass the whole text so far each
 * time while it streams in, with [isComplete] false.
 */
@Composable
public fun rememberMermaidState(source: String, isComplete: Boolean = true, style: MermaidStyle = MermaidStyle()): MermaidState {
    val measurer = rememberMeasurer(style)
    val holder = remember {
        val stream = MermaidStream()
        val first = stream.update(source, isComplete)
        val initial: MermaidState = MermaidState.Placeholder()
        val known = first?.let { MermaidRendering.peek(it, measurer, style, initial) }
        val h = MermaidHolder(
            stream, MutableStateFlow(first),
            mutableStateOf(known ?: first?.let { MermaidRendering.pending(it, initial) } ?: initial),
        )
        if (known != null) {
            h.applied = first
            h.appliedMeasurer = measurer
            h.appliedFontSize = style.fontSize
        }
        h
    }
    // Cheap: asks the session whether anything visible changed. Never renders, so a new source never
    // cancels the render in flight.
    LaunchedEffect(holder, source, isComplete) {
        holder.stream.update(source, isComplete)?.let { holder.requests.value = it }
    }
    // One render at a time: the flow is conflated, so a slow render is followed by the newest
    // request only. Only inputs that change the layout restart this; colours never do.
    LaunchedEffect(holder, measurer, style.fontSize) {
        holder.requests.collect { request ->
            if (request == null) return@collect
            if (request === holder.applied && holder.appliedMeasurer === measurer && holder.appliedFontSize == style.fontSize) return@collect
            val state = holder.state
            val next = MermaidRendering.peek(request, measurer, style, state.value) ?: run {
                state.value = MermaidRendering.pending(request, state.value)
                MermaidRendering.render(request, measurer, style, state.value)
            }
            state.value = next
            holder.applied = request
            holder.appliedMeasurer = measurer
            holder.appliedFontSize = style.fontSize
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

@Composable
private fun MermaidDiagramContent(
    diagram: MermaidDiagram,
    modifier: Modifier,
    style: MermaidStyle,
    onTap: ((MermaidTapEvent) -> Unit)?,
    tapTolerance: Dp,
) {
    val measurer = rememberMeasurer(style)
    val renderer = remember(measurer) { SceneRenderer(measurer) }
    val dark = isDark(style)
    val currentOnTap by rememberUpdatedState(onTap)
    val density = measurer.density
    val toleranceDp = tapTolerance.value
    fun fire(element: MermaidElement) {
        currentOnTap?.invoke(
            MermaidTapEvent(
                element.id, element.kind, element.label, element.sourceRange,
                MermaidBounds(element.left, element.top, element.width, element.height), element.labelBounds,
            ),
        )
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
            }
            .drawBehind {
                val fit = DiagramFit.of(diagram.width, diagram.height, density, size.width.toInt(), size.height.toInt())
                drawIntoCanvas { canvas ->
                    val native = canvas.nativeCanvas
                    if (style.drawBackground) renderer.drawBackground(native, style, dark, size.width, size.height)
                    native.withTranslation(fit.offsetX, fit.offsetY) {
                        scale(fit.scale, fit.scale)
                        renderer.draw(this, diagram, style, dark)
                    }
                }
            }
            .pointerInput(diagram) {
                detectTapGestures { offset ->
                    val fit = DiagramFit.of(diagram.width, diagram.height, density, size.width, size.height)
                    val zoom = if (fit.zoom > 0f) fit.zoom else 1f
                    val element = diagram.hitTest(fit.toDiagramX(offset.x), fit.toDiagramY(offset.y), (toleranceDp / zoom).toDouble())
                    if (element != null) fire(element)
                }
            },
    ) { measurables, constraints ->
        val maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth else null
        val desired = DiagramFit.desiredSize(diagram.width, diagram.height, density, maxWidth)
        val width = if (constraints.hasFixedWidth) constraints.maxWidth else desired[0].coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = desired[1].coerceIn(constraints.minHeight, constraints.maxHeight)
        val fit = DiagramFit.of(diagram.width, diagram.height, density, width, height)
        val elements = diagram.elements
        val placeables = measurables.mapIndexed { i, measurable ->
            val e = elements[i]
            val w = (e.width * fit.scale).toInt().coerceAtLeast(1)
            val h = (e.height * fit.scale).toInt().coerceAtLeast(1)
            measurable.measure(Constraints.fixed(w, h))
        }
        layout(width, height) {
            placeables.forEachIndexed { i, placeable ->
                val e = elements[i]
                placeable.place(fit.toViewX(e.left).toInt(), fit.toViewY(e.top).toInt())
            }
        }
    }
}

/** The default error UI: the first error message. */
@Composable
private fun DefaultMermaidError(failed: MermaidState.Failed, style: MermaidStyle) {
    val color = if (isDark(style)) Color(0xFFFFB4AB) else Color(0xFFB3261E)
    BasicText(failed.message, style = TextStyle(color = color, fontSize = 13.sp))
}
