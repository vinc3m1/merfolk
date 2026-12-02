package com.makeramen.merfolk.android

import com.makeramen.merfolk.core.EstimatedSize
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.SourceFilter
import com.makeramen.merfolk.core.ParseResult
import com.makeramen.merfolk.core.StopReason
import com.makeramen.merfolk.core.StreamRequest
import com.makeramen.merfolk.core.StreamStep
import com.makeramen.merfolk.core.StreamingSession
import com.makeramen.merfolk.core.TextMeasurer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

/**
 * `MermaidDiagram.render` and `renderBlocking`: one complete source, with no view, on the views'
 * background path. The same caches as the views (a source whose parse and scene are cached, such as
 * one on screen, is answered on the calling thread with no work; so is one over the work budget seen
 * before), the same [MermaidConfiguration.workBudget] and backstop (30 seconds of the render's own CPU
 * time, `MF3014`). Cancelled (the coroutine, or the blocked thread interrupted): the core stops at
 * its next check and nothing is cached. Concurrent identical requests (the same source, measurer,
 * font size and layout target) render once: the others wait for it and are answered from the
 * caches, or render themselves if it was cancelled or failed (only failures over the budget are
 * cached).
 */
internal object HeadlessRender {
    /** What a request is before its parse: two equal keys render the same diagram. */
    private data class Key(val source: String, val fingerprint: String, val fontSize: Double, val target: MermaidLayoutTarget, val sources: SourceFilter)

    /** The renders in progress, each completed (and removed) when it ends, however it ends. */
    private val inFlight = HashMap<Key, CompletableDeferred<Unit>>()

    /** Renders that waited for an identical one in progress. For tests. */
    val joined = AtomicInteger()

    /**
     * [source] for [target] as a coroutine: the work on [Dispatchers.Default], the wait for an
     * identical render suspended. Cancelled: throws `CancellationException`. [limits] is read only
     * when a render starts; the caches are looked up with the views' budget.
     */
    suspend fun render(
        source: String,
        measurer: TextMeasurer,
        style: MermaidStyle,
        target: MermaidLayoutTarget,
        limits: () -> RenderLimits = { RenderLimits.DEFAULT },
    ): RenderResult {
        cached(source, measurer, style, target)?.let { return it }
        val key = Key(source, measurer.fingerprint, style.fontSize, target, SourceFilter.of(style.sourceStyles, style.minFontSize))
        while (true) {
            val running = claim(key) ?: break
            joined.incrementAndGet()
            running.await()
            cached(source, measurer, style, target)?.let { return it }
        }
        try {
            return withContext(Dispatchers.Default) {
                val job = coroutineContext[Job]
                val rc = RenderControl(limits()) { job != null && !job.isActive }
                val result = work(source, measurer, style, target, rc)
                ensureActive()
                result ?: throw IllegalStateException("cancelled render with an active job")
            }
        } finally {
            release(key)
        }
    }

    /**
     * [source] for [target] on this thread. Null when the thread was interrupted (its interrupt
     * status is left set; the caller clears it and throws).
     */
    fun renderBlocking(
        source: String,
        measurer: TextMeasurer,
        style: MermaidStyle,
        target: MermaidLayoutTarget,
        limits: RenderLimits = RenderLimits.DEFAULT,
    ): RenderResult? {
        cached(source, measurer, style, target, limits.workBudget)?.let { return it }
        val key = Key(source, measurer.fingerprint, style.fontSize, target, SourceFilter.of(style.sourceStyles, style.minFontSize))
        while (true) {
            val running = claim(key) ?: break
            joined.incrementAndGet()
            // An interrupt while waiting throws InterruptedException out of runBlocking.
            runBlocking { running.await() }
            cached(source, measurer, style, target, limits.workBudget)?.let { return it }
        }
        try {
            val thread = Thread.currentThread()
            return work(source, measurer, style, target, RenderControl(limits) { thread.isInterrupted })
        } finally {
            release(key)
        }
    }

    /**
     * [source] for [target] laid out into the caches on this thread, as [render] would, charged to and
     * stopped by [rc]; nothing comes back. A source already cached costs a lookup. For [MermaidPrefetch].
     */
    fun prefetch(source: String, measurer: TextMeasurer, style: MermaidStyle, target: MermaidLayoutTarget, rc: RenderControl) {
        if (cached(source, measurer, style, target, rc.control.workBudget) != null) return
        work(source, measurer, style, target, rc)
    }

    /**
     * The answer when [source]'s parse and scene are both cached (or its parse says there is nothing
     * to draw, or it ran out of a work budget of [budget] before): on the calling thread, with no parse
     * and no layout, as a view's first frame. Null when a render is needed.
     */
    fun cached(source: String, measurer: TextMeasurer, style: MermaidStyle, target: MermaidLayoutTarget, budget: Long = RenderLimits.DEFAULT.workBudget): RenderResult? {
        val parsed = RenderPipeline.cachedParse(source, budget) ?: return null
        val request = request(source) { parsed } ?: return RenderResult.Empty(EstimatedSize.ZERO)
        return RenderPipeline.quick(request, MermaidRendering.key(request, measurer, style, target), budget = budget)
    }

    /**
     * The parse, then measure, layout and scene, each charged to [rc] and timed by it. Null when the
     * host cancelled it; stopped by the backstop, a failure with `MF3014`; over the budget, one with `MF3004`.
     */
    private fun work(source: String, measurer: TextMeasurer, style: MermaidStyle, target: MermaidLayoutTarget, rc: RenderControl): RenderResult? {
        val request = try {
            rc.phase { request(source) { s -> RenderPipeline.parse(s, rc.control) } }
        } catch (e: OutOfMemoryError) {
            RenderPipeline.clearCache()
            return RenderResult.Failed(listOf(MermaidRendering.outOfMemory()))
        }
        if (rc.control.stopReason == StopReason.CANCELLED) return stopped(rc, source)
        if (request == null) return RenderResult.Empty(EstimatedSize.ZERO)
        val key = MermaidRendering.key(request, measurer, style, target)
        val theme = style.theme()
        val result = rc.phase { MermaidRendering.guarded { RenderPipeline.render(request, key, measurer, theme, rc.control) } }
        return if (result === RenderResult.Cancelled) stopped(rc, source) else result
    }

    /** A render of [source] that [rc] stopped: a failure when the backstop stopped it, else null (the host cancelled it). */
    private fun stopped(rc: RenderControl, source: String): RenderResult? {
        if (!rc.backstopped) return null
        MermaidDebug.stoppedCounter.incrementAndGet()
        return RenderResult.Failed(listOf(rc.backstopDiagnostic(source)))
    }

    /** The complete [source]'s request, parsed by [parse]; null when there is nothing to draw. */
    private fun request(source: String, parse: (String) -> ParseResult): StreamRequest? =
        (StreamingSession(RenderPipeline.merfolk, parse).update(source, true) as? StreamStep.Render)?.request

    /** Null when this caller renders [key] (it must [release] it); else the render in progress to wait for. */
    private fun claim(key: Key): CompletableDeferred<Unit>? = synchronized(inFlight) {
        inFlight[key]?.let { return it }
        inFlight[key] = CompletableDeferred()
        null
    }

    private fun release(key: Key) {
        synchronized(inFlight) { inFlight.remove(key) }?.complete(Unit)
    }

    /** True when no render is in progress. For tests. */
    fun idle(): Boolean = synchronized(inFlight) { inFlight.isEmpty() }
}
