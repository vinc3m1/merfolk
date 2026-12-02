@file:JvmName("MermaidDiagrams")

package com.makeramen.merfolk.android

import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.StrictMode
import android.util.Log
import androidx.annotation.WorkerThread
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidFailure
import com.makeramen.merfolk.core.MermaidOptions
import com.makeramen.merfolk.core.MermaidRenderException
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.Viewport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.ceil

// The Android parts of merfolk-core's MermaidDiagram: drawing it, rendering one with no view, and
// what TalkBack says for it with MermaidConfiguration.strings. Kotlin reads them as members once they
// are imported (`import com.makeramen.merfolk.android.bitmap`, or `.*`); from Java they are static
// methods of MermaidDiagrams (`MermaidDiagrams.bitmapBlocking(diagram, context)`,
// `MermaidDiagrams.renderBlocking(MermaidDiagram.Companion, context, source)`). Mirrored by
// MerfolkUIKit's MermaidImage.swift (render, draw, image) and MermaidDiagrams.swift (accessibilityLabel).

/**
 * What a screen reader says for the whole diagram: its `accessibilityTitle`, else the summary in
 * [MermaidConfiguration.strings] (its English text by default).
 */
public val MermaidDiagram.accessibilityLabel: String get() = accessibilityLabel(MermaidConfiguration.strings)

/**
 * The view's content description: the [accessibilityLabel], then the `accessibilityDescription` when
 * there is one. Android has no separate description for a view, so the two are read together.
 */
public val MermaidDiagram.contentDescription: String
    get() {
        val description = accessibilityDescription ?: return accessibilityLabel
        return "$accessibilityLabel. $description"
    }

/**
 * Draws the diagram into [canvas] at its origin, in diagram points: scale the canvas first (by the
 * display density, `canvas.scale(density, density)`, for one pixel per dp at 1x), and clip it if it
 * must not draw past `width` x `height`. The background (the theme's `background` colour) is drawn
 * when [MermaidStyle.drawBackground]; [dark] picks the palette, by default the one [style] picks for
 * [context]'s night mode, and [high] draws with increased contrast ([MermaidStyle.contrast]), by
 * default when [style] asks for it or the system does. Text is drawn with [context]'s font scale and
 * density, as the diagram was measured with by [render] or a view on the same display.
 *
 * Any thread, and synchronous: each call draws with a renderer of its own (off the main thread, with
 * paths and text layouts of its own too, so a view drawing the same diagram is never disturbed). It
 * costs about what a view's first frame of the diagram costs: fine on the main thread into a host's
 * canvas; for a large diagram drawn offscreen, prefer [bitmap].
 */
@JvmOverloads
public fun MermaidDiagram.draw(
    canvas: Canvas,
    context: Context,
    style: MermaidStyle = MermaidStyle(),
    dark: Boolean = style.isDark(context.resources.configuration),
    high: Boolean = style.isHighContrast(context),
) {
    val renderer = SceneRenderer(measuredWith ?: StaticLayoutTextMeasurer.create(context, style.font))
    // The preparation a view's diagram came with is drawn on the main thread (its paints' colours
    // are set as it draws): another thread prepares its own.
    renderer.ownPreparation = Looper.myLooper() != Looper.getMainLooper()
    if (style.drawBackground) renderer.drawBackground(canvas, style, this, dark, width.toFloat(), height.toFloat(), high)
    renderer.draw(canvas, this, style, dark, high)
}

/**
 * The diagram as a bitmap, [scale] pixels per diagram point (the display density by default), the
 * whole diagram at its natural size: `width` x `height` dp, drawn by [draw] on [Dispatchers.Default]
 * (where the views render). Mind the memory a tall diagram takes (4 bytes a pixel). Drawing is not
 * interrupted: a coroutine cancelled meanwhile throws `CancellationException` once it is done, and
 * the bitmap is dropped.
 */
public suspend fun MermaidDiagram.bitmap(
    context: Context,
    style: MermaidStyle = MermaidStyle(),
    dark: Boolean = style.isDark(context.resources.configuration),
    scale: Float = context.resources.displayMetrics.density,
    high: Boolean = style.isHighContrast(context),
): Bitmap {
    require(scale > 0f && scale.isFinite()) { "scale must be a positive number, was $scale" }
    return withContext(Dispatchers.Default) { bitmapBlocking(context, style, dark, scale, high) }
}

/**
 * [bitmap] on this thread, blocking it: any thread, but a large diagram takes a while to draw, so
 * call it off the main thread, or use [bitmap] from a coroutine.
 */
@JvmOverloads
@WorkerThread
public fun MermaidDiagram.bitmapBlocking(
    context: Context,
    style: MermaidStyle = MermaidStyle(),
    dark: Boolean = style.isDark(context.resources.configuration),
    scale: Float = context.resources.displayMetrics.density,
    high: Boolean = style.isHighContrast(context),
): Bitmap {
    require(scale > 0f && scale.isFinite()) { "scale must be a positive number, was $scale" }
    val w = ceil(width * scale).toInt().coerceAtLeast(1)
    val h = ceil(height * scale).toInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.scale(scale, scale)
    draw(canvas, context, style, dark, high)
    return bitmap
}

/**
 * Renders [source] with no view: a complete source, laid out for content [widthDp] dp wide
 * (infinite, the default, lays it out as authored) with [style] and [options], measured with
 * [context]'s fonts, font scale and density. Draw the result with [draw] or [bitmap], or read its
 * elements.
 *
 * Call it from any thread, the main one included: the work runs where the views render, on
 * [Dispatchers.Default], with their parse and scene caches, so a diagram already cached (one a view
 * shows at the same width class, style and density) returns at once, on the caller's thread, with no
 * parse or layout. Each render has the views' limits: [MermaidConfiguration.workBudget] (`MF3004`,
 * the same on every device and what `Merfolk.validate` checks; a failure over it is remembered, so the
 * same diagram fails again at once) and the backstop for work the budget did not count, 30 seconds
 * of the render's own CPU time (`MF3014`, a bug). Concurrent calls for the same diagram render it once.
 *
 * Cancelling the coroutine stops the work at the core's next check and throws
 * `CancellationException`; nothing of a cancelled render is cached.
 *
 * @throws MermaidRenderException when the source cannot be drawn: its [MermaidFailure] has the
 *   diagnostics (`MF1001`, `MF3004`, `MF3014`, …), none when there is nothing to draw.
 */
public suspend fun MermaidDiagram.Companion.render(
    context: Context,
    source: String,
    widthDp: Double = Double.POSITIVE_INFINITY,
    style: MermaidStyle = MermaidStyle(),
    options: MermaidOptions = MermaidOptions(),
): MermaidDiagram {
    val measurer = StaticLayoutTextMeasurer.create(context, style.font)
    val target = options.target(widthDp, Viewport.DEFAULT_MIN_TEXT_SIZE)
    return HeadlessDiagrams.diagram(HeadlessRender.render(source, measurer, style, target), measurer)
}

/**
 * [render] on this thread, blocking it until the diagram is ready: for a caller already on a
 * background thread of its own (a worker, an executor, Java). Never call it on the main thread: a
 * large diagram can take seconds on a slow phone. On the main thread it notes a slow call for
 * `StrictMode` (`detectCustomSlowCalls`) and, in a debuggable app, logs a warning. The same caches,
 * limits and failures as [render]; an identical render in progress elsewhere is waited for.
 *
 * Interrupting the thread stops the work at the core's next check and throws
 * [InterruptedException], its interrupt status cleared as Java's blocking calls do; nothing of an
 * interrupted render is cached.
 *
 * @throws MermaidRenderException when the source cannot be drawn, as for [render].
 * @throws InterruptedException when the thread was interrupted.
 */
@JvmOverloads
@WorkerThread
@Throws(MermaidRenderException::class, InterruptedException::class)
public fun MermaidDiagram.Companion.renderBlocking(
    context: Context,
    source: String,
    widthDp: Double = Double.POSITIVE_INFINITY,
    style: MermaidStyle = MermaidStyle(),
    options: MermaidOptions = MermaidOptions(),
): MermaidDiagram {
    if (Looper.myLooper() == Looper.getMainLooper()) HeadlessDiagrams.warnMainThread(context)
    val measurer = StaticLayoutTextMeasurer.create(context, style.font)
    val target = options.target(widthDp, Viewport.DEFAULT_MIN_TEXT_SIZE)
    val result = HeadlessRender.renderBlocking(source, measurer, style, target)
    if (result == null) {
        Thread.interrupted()
        throw InterruptedException("MermaidDiagram.renderBlocking was interrupted")
    }
    return HeadlessDiagrams.diagram(result, measurer)
}

/** What [render] and [renderBlocking] share. */
internal object HeadlessDiagrams {
    const val LOG_TAG: String = "merfolk"

    const val MAIN_THREAD_WARNING: String =
        "MermaidDiagram.renderBlocking blocks the main thread; call the suspend MermaidDiagram.render instead"

    /** A blocking render on the main thread: a slow call for StrictMode, and a warning in a debuggable app. */
    fun warnMainThread(context: Context) {
        MermaidDebug.mainThreadBlockingCounter.incrementAndGet()
        StrictMode.noteSlowCall("MermaidDiagram.renderBlocking")
        if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            Log.w(LOG_TAG, MAIN_THREAD_WARNING, Throwable("renderBlocking called here"))
        }
    }

    /** [result] as the caller's diagram, its text drawn later as [measurer] measured it; a failure throws. */
    fun diagram(result: RenderResult, measurer: StaticLayoutTextMeasurer): MermaidDiagram = when (result) {
        is RenderResult.Ready -> result.diagram.also { it.measuredWith = measurer }
        is RenderResult.Failed -> throw MermaidRenderException(MermaidFailure(result.diagnostics))
        is RenderResult.Empty -> throw MermaidRenderException(MermaidFailure(emptyList()))
        // HeadlessRender throws for a cancelled render before it gets here.
        RenderResult.Cancelled -> throw MermaidRenderException(MermaidFailure(emptyList()))
    }
}

/**
 * What a diagram's `drawing` slot holds on Android: the renderer's paths and text layouts for its
 * scene ([prepared], made off the main thread with it by the measurer that measured it; null for a
 * diagram a renderer prepares itself on first draw) and the measurer [render] laid it out with
 * ([measuredWith], so [draw] draws its text the same; null from a view).
 */
internal class DiagramDrawing(val prepared: PreparedScene?, val measuredWith: StaticLayoutTextMeasurer?)

/** The renderer's paths and text layouts the diagram came with, or null. */
internal var MermaidDiagram.prepared: PreparedScene?
    get() = (drawing as? DiagramDrawing)?.prepared
    set(value) {
        drawing = DiagramDrawing(value, measuredWith)
    }

/** The measurer [render] laid the diagram out with, so [draw] draws its text the same. Null from a view. */
internal var MermaidDiagram.measuredWith: StaticLayoutTextMeasurer?
    get() = (drawing as? DiagramDrawing)?.measuredWith
    set(value) {
        drawing = DiagramDrawing(prepared, value)
    }
