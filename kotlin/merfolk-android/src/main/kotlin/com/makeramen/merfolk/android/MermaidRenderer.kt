package com.makeramen.merfolk.android

import com.makeramen.merfolk.core.Control
import com.makeramen.merfolk.core.Diagnostic
import com.makeramen.merfolk.core.EstimatedSize
import com.makeramen.merfolk.core.FlowDirection
import com.makeramen.merfolk.core.FlowchartModel
import com.makeramen.merfolk.core.Merfolk
import com.makeramen.merfolk.core.Scene
import com.makeramen.merfolk.core.Severity
import com.makeramen.merfolk.core.StreamRequest
import com.makeramen.merfolk.core.StreamStep
import com.makeramen.merfolk.core.StreamingSession
import com.makeramen.merfolk.core.TextMeasurer
import com.makeramen.merfolk.core.Theme
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Debug counters for tests and the demo (native architecture doc, section 9: "light to dark switch
 * causes zero re-layouts"). Process-wide; every view and composable counts here.
 */
public object MermaidDebug {
    internal val sceneBuildCounter = AtomicInteger()
    internal val cacheHitCounter = AtomicInteger()
    internal val cancelledCounter = AtomicInteger()
    internal val lastRenderNanosValue = AtomicLong()

    /** Measure + layout + scene runs so far: each one is a re-layout. */
    public val sceneBuilds: Int get() = sceneBuildCounter.get()

    /** Renders answered from the scene cache with no layout. */
    public val cacheHits: Int get() = cacheHitCounter.get()

    /** Renders stopped by cancellation inside the core (never cached). */
    public val cancelledRenders: Int get() = cancelledCounter.get()

    /** Wall time of the most recent measure + layout + scene, in nanoseconds. */
    public val lastRenderNanos: Long get() = lastRenderNanosValue.get()
}

/**
 * What a view asks to draw: one step of its [MermaidStream]. Opaque; hand it to [MermaidRendering].
 *
 * @property source the text that will be drawn: all of it once complete, otherwise the text up to
 *   the last complete statement.
 * @property isComplete false while the source is still streaming in.
 */
public class MermaidRequest internal constructor(internal val core: StreamRequest, internal val sequence: Long) {
    public val source: String get() = core.source
    public val isComplete: Boolean get() = core.isFinal

    override fun toString(): String = "MermaidRequest(#$sequence, ${source.length} chars, isComplete=$isComplete)"
}

/**
 * The streaming rules for one view (native architecture doc, section 7), over the core's
 * `StreamingSession`: redraw only when a statement completes, hold errors and the direction until
 * the source is complete. Not thread-safe; views call it on the main thread.
 */
public class MermaidStream {
    private val session = StreamingSession(RenderPipeline.merfolk)
    private var sequence = 0L

    /** The newest request, or null before the first. */
    public var current: MermaidRequest? = null
        private set

    /** The request for [source], or null when what is on screen is still right (nothing to do). */
    public fun update(source: String, isComplete: Boolean): MermaidRequest? {
        val step = session.update(source, isComplete)
        if (step !is StreamStep.Render) return null
        sequence++
        return MermaidRequest(step.request, sequence).also { current = it }
    }
}

/** One render's layout inputs. Equal keys give the same scene, so this is also the scene cache key. */
internal data class RenderKey(val source: String, val direction: FlowDirection?, val fingerprint: String, val fontSize: Double)

/** The outcome of one render, before a view folds in its last good diagram. */
internal sealed class RenderResult {
    /** Nothing to draw yet. */
    class Empty(val estimate: EstimatedSize) : RenderResult()
    class Ready(val diagram: MermaidDiagram) : RenderResult()
    class Failed(val diagnostics: List<Diagnostic>) : RenderResult()

    /** Stopped by the host; the view keeps what it shows. */
    object Cancelled : RenderResult()
}

/**
 * Measure, layout and scene for one request: stages 3 to 5, on the caller's (background) thread.
 * The parse is already done: the request carries it.
 */
internal object RenderPipeline {
    /** One shared core instance with the default limits. */
    val merfolk: Merfolk = Merfolk()

    /** Process-wide scene cache (section 9), by count. Failed and cancelled renders are never cached. */
    private val cache = SceneCache(64)

    /** The answer when no layout is needed: nothing to draw, an error, or a cached scene. Null otherwise. */
    fun quick(request: StreamRequest, key: RenderKey): RenderResult? {
        val model = request.model
        // No source at all is a placeholder, never an error.
        if (request.source.isBlank()) return RenderResult.Empty(EstimatedSize.ZERO)
        // A final source with an error left over (not a flowchart, a limit) is not drawn: the model
        // is missing or cut short. While streaming, the session has held errors back already.
        if (request.isFinal && request.parse.hasErrors) return RenderResult.Failed(request.diagnostics)
        if (model == null || (model is FlowchartModel && model.nodes.isEmpty())) {
            // A header only: nothing to draw yet. Every statement skipped: say why, once complete.
            return if (request.isFinal && request.diagnostics.isNotEmpty()) {
                RenderResult.Failed(request.diagnostics)
            } else {
                RenderResult.Empty(EstimatedSize.ZERO)
            }
        }
        val hit = cache[key] ?: return null
        MermaidDebug.cacheHitCounter.incrementAndGet()
        return RenderResult.Ready(diagram(hit, request))
    }

    fun render(request: StreamRequest, key: RenderKey, measurer: TextMeasurer, theme: Theme, control: Control): RenderResult {
        quick(request, key)?.let { return it }
        val model = request.model ?: return RenderResult.Empty(EstimatedSize.ZERO)
        val started = System.nanoTime()
        MermaidDebug.sceneBuildCounter.incrementAndGet()
        val result = merfolk.scene(model, measurer, theme, control)
        val scene = result.scene
        if (scene == null) {
            if (control.stopReason != null) {
                MermaidDebug.cancelledCounter.incrementAndGet()
                return RenderResult.Cancelled
            }
            return RenderResult.Failed(request.diagnostics + result.diagnostics)
        }
        MermaidDebug.lastRenderNanosValue.set(System.nanoTime() - started)
        cache[key] = scene
        return RenderResult.Ready(diagram(scene, request))
    }

    private fun diagram(scene: Scene, request: StreamRequest): MermaidDiagram =
        MermaidDiagram(scene, request.diagnostics.filter { it.severity != Severity.ERROR }, !request.isFinal)

    /** Renders a complete [source] now, on this thread. For tests. */
    fun renderComplete(source: String, measurer: TextMeasurer, style: MermaidStyle, control: Control = Control()): RenderResult {
        val step = StreamingSession(merfolk).update(source, true) as StreamStep.Render
        return render(step.request, MermaidRendering.key(step.request, measurer, style), measurer, style.theme(), control)
    }

    fun clearCache() {
        cache.clear()
    }
}

/** A small thread-safe LRU, by count. Plain Kotlin so the pipeline runs in JVM unit tests. */
internal class SceneCache(private val capacity: Int) {
    private val map = object : LinkedHashMap<RenderKey, Scene>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<RenderKey, Scene>?): Boolean = size > capacity
    }

    @Synchronized
    operator fun get(key: RenderKey): Scene? = map[key]

    @Synchronized
    operator fun set(key: RenderKey, value: Scene) {
        map[key] = value
    }

    @Synchronized
    fun clear() {
        map.clear()
    }
}

/**
 * The render step shared by [MermaidView] and the Compose `Mermaid()`: a synchronous answer when no
 * layout is needed, a cancellable background render, and the rule that turns a result into the next
 * [MermaidState]. Views get requests from a [MermaidStream] and keep one render in flight.
 */
public object MermaidRendering {
    /**
     * The next state if it is known without a layout: a placeholder, an error, or a cached diagram
     * (so a diagram seen before draws on its first frame). Null when a render is needed.
     */
    @JvmStatic
    public fun peek(request: MermaidRequest, measurer: StaticLayoutTextMeasurer, style: MermaidStyle, current: MermaidState): MermaidState? {
        val result = RenderPipeline.quick(request.core, key(request.core, measurer, style)) ?: return null
        return next(result, request.isComplete, current)
    }

    /** The state to show while [request] renders: a placeholder with the size estimate, or what is shown now. */
    @JvmStatic
    public fun pending(request: MermaidRequest, current: MermaidState): MermaidState =
        if (current is MermaidState.Placeholder) MermaidState.Placeholder(EstimatedSize.of(request.core.model)) else current

    /**
     * Measures, lays out and builds the scene on [Dispatchers.Default], then returns the state that
     * follows [current]. Cancelling the caller stops the core's work at its next check (the core's
     * `Control`), and nothing is cached.
     */
    public suspend fun render(
        request: MermaidRequest,
        measurer: StaticLayoutTextMeasurer,
        style: MermaidStyle,
        current: MermaidState,
    ): MermaidState = next(renderResult(request.core, measurer, style), request.isComplete, current)

    internal suspend fun renderResult(request: StreamRequest, measurer: TextMeasurer, style: MermaidStyle): RenderResult {
        val key = key(request, measurer, style)
        val theme = style.theme()
        return withContext(Dispatchers.Default) {
            val job = coroutineContext[Job]
            val control = Control(isCancelled = { job != null && !job.isActive })
            val result = RenderPipeline.render(request, key, measurer, theme, control)
            if (result === RenderResult.Cancelled) ensureActive()
            result
        }
    }

    internal fun key(request: StreamRequest, measurer: TextMeasurer, style: MermaidStyle): RenderKey =
        RenderKey(request.source, (request.model as? FlowchartModel)?.direction, measurer.fingerprint, style.fontSize)

    /** Folds a result into the state after [current]. Errors are held back while streaming. */
    internal fun next(result: RenderResult, isComplete: Boolean, current: MermaidState): MermaidState {
        val lastGood = when (current) {
            is MermaidState.Ready -> current.diagram
            is MermaidState.Failed -> current.lastGood
            is MermaidState.Placeholder -> null
        }
        return when (result) {
            is RenderResult.Empty -> MermaidState.Placeholder(result.estimate)
            is RenderResult.Ready -> MermaidState.Ready(result.diagram)
            is RenderResult.Failed -> if (isComplete) MermaidState.Failed(result.diagnostics, lastGood) else current
            RenderResult.Cancelled -> current
        }
    }
}
