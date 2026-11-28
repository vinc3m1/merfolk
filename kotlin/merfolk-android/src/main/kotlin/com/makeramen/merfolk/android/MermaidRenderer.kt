package com.makeramen.merfolk.android

import com.makeramen.merfolk.core.AdaptationDecision
import com.makeramen.merfolk.core.Control
import com.makeramen.merfolk.core.Diagnostic
import com.makeramen.merfolk.core.DiagramType
import com.makeramen.merfolk.core.DrawOp
import com.makeramen.merfolk.core.EstimatedSize
import com.makeramen.merfolk.core.FlowDirection
import com.makeramen.merfolk.core.GanttModel
import com.makeramen.merfolk.core.Limits
import com.makeramen.merfolk.core.Merfolk
import com.makeramen.merfolk.core.MerfolkInternal
import com.makeramen.merfolk.core.Scene
import com.makeramen.merfolk.core.Severity
import com.makeramen.merfolk.core.StopReason
import com.makeramen.merfolk.core.StreamRequest
import com.makeramen.merfolk.core.StreamStep
import com.makeramen.merfolk.core.StreamingSession
import com.makeramen.merfolk.core.TextMeasurer
import com.makeramen.merfolk.core.Theme
import com.makeramen.merfolk.core.diagramType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Debug counters for tests and the demo (native architecture doc, section 9: "light to dark switch
 * causes zero re-layouts"). Process-wide; every view and composable counts here.
 *
 * Internal tier (`@MerfolkInternal`): for merfolk's own views and tests; it changes without notice.
 */
@MerfolkInternal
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
 *
 * Internal tier (`@MerfolkInternal`): for merfolk's own views and tests; it changes without notice.
 */
@MerfolkInternal
public class MermaidRequest internal constructor(
    internal val core: StreamRequest,
    internal val sequence: Long,
    /** Which stream of its [MermaidStream] this is part of: a new one starts after each complete source. */
    internal val stream: Long = 0L,
) {
    public val source: String get() = core.source
    public val isComplete: Boolean get() = core.isComplete

    override fun toString(): String = "MermaidRequest(#$sequence, ${source.length} chars, isComplete=$isComplete)"
}

/**
 * The streaming rules for one view (native architecture doc, section 7), over the core's
 * `StreamingSession`: redraw only when a statement completes, hold errors and the direction until
 * the source is complete. Not thread-safe; views call it on the main thread.
 *
 * Internal tier (`@MerfolkInternal`): for merfolk's own views and tests; it changes without notice.
 */
@MerfolkInternal
public class MermaidStream {
    private val session = StreamingSession(RenderPipeline.merfolk)
    private var sequence = 0L
    private var lastComplete = true
    private var stream = 0L

    /** The newest request, or null before the first. */
    public var current: MermaidRequest? = null
        private set

    /** The request for [source], or null when what is on screen is still right (nothing to do). */
    public fun update(source: String, isComplete: Boolean): MermaidRequest? {
        // As the core's session: the update after a complete one starts a new stream. The planner's
        // prior decision is only ever one this stream made.
        if (lastComplete) stream = STREAMS.incrementAndGet()
        lastComplete = isComplete
        val step = session.update(source, isComplete)
        if (step !is StreamStep.Render) return null
        sequence++
        return MermaidRequest(step.request, sequence, stream).also { current = it }
    }

    private companion object {
        /** Stream numbers, process-wide, so no two views share one. */
        val STREAMS = AtomicLong()
    }
}

/**
 * One render's layout inputs. Equal keys give the same scene, so this is also the scene cache key. The
 * planner's inputs are as it reads them: [priorFlipped] only for an LR or RL diagram that adapts,
 * [hold] (a flip held while streaming) only with it, and the [target]'s clock only for a Gantt chart,
 * so renders that cannot differ share a key.
 */
internal data class RenderKey(
    val source: String,
    val direction: FlowDirection?,
    val fingerprint: String,
    val fontSize: Double,
    val target: MermaidLayoutTarget = MermaidLayoutTarget.AS_AUTHORED,
    val priorFlipped: Boolean = false,
    val hold: Boolean = false,
)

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
    /** One shared core instance, with [MermaidConfiguration.limits] (the default limits unless the host set them). */
    @Volatile
    var merfolk: Merfolk = Merfolk()
        private set

    /**
     * Process-wide scene cache (section 9), by count and by weight. Failed and cancelled renders are
     * never cached.
     */
    private val cache = SceneCache(64)

    /** How many scenes [cache] keeps ([MermaidConfiguration.cacheSize]). */
    var cacheCapacity: Int
        get() = cache.capacity
        set(value) {
            cache.capacity = value
        }

    /** New limits for the streams and renders that start from now on; the cache's scenes were made under the old ones. */
    fun configure(limits: Limits) {
        merfolk = Merfolk(limits)
        cache.clear()
    }

    /**
     * The answer when no layout is needed: nothing to draw, an error, or a cached scene. Null otherwise.
     * [stream] is the request's stream, which the diagram keeps for the next render's prior decision.
     */
    fun quick(request: StreamRequest, key: RenderKey, stream: Long = 0L): RenderResult? {
        val model = request.model
        // No source at all is a placeholder, never an error.
        if (request.source.isBlank()) return RenderResult.Empty(EstimatedSize.ZERO)
        // A final source with an error left over (not a flowchart, a limit) is not drawn: the model
        // is missing or cut short. While streaming, the session has held errors back already.
        if (request.isComplete && request.parse.hasErrors) return RenderResult.Failed(request.diagnostics)
        if (model == null || model.isEmpty) {
            // A header only: nothing to draw yet. Every statement skipped: say why, once complete.
            return if (request.isComplete && request.diagnostics.isNotEmpty()) {
                RenderResult.Failed(request.diagnostics)
            } else {
                RenderResult.Empty(EstimatedSize.ZERO)
            }
        }
        val hit = cache[key] ?: return null
        MermaidDebug.cacheHitCounter.incrementAndGet()
        return RenderResult.Ready(diagram(hit, request, stream))
    }

    fun render(request: StreamRequest, key: RenderKey, measurer: TextMeasurer, theme: Theme, control: Control, stream: Long = 0L): RenderResult {
        quick(request, key, stream)?.let { return it }
        val model = request.model ?: return RenderResult.Empty(EstimatedSize.ZERO)
        val started = System.nanoTime()
        MermaidDebug.sceneBuildCounter.incrementAndGet()
        val prior = if (key.priorFlipped) AdaptationDecision.FLIPPED else null
        val result = merfolk.scene(model, measurer, theme, control, key.target.viewport(key.hold), key.target.policy, prior, key.target.now)
        val scene = result.scene
        if (scene == null) {
            // Stopped by the host: the view keeps what it shows. Over the work budget
            // (MermaidConfiguration.workBudget) is a failure, MF3004 among the diagnostics.
            if (control.stopReason == StopReason.CANCELLED) {
                MermaidDebug.cancelledCounter.incrementAndGet()
                return RenderResult.Cancelled
            }
            return RenderResult.Failed(request.diagnostics + result.diagnostics)
        }
        MermaidDebug.lastRenderNanosValue.set(System.nanoTime() - started)
        cache[key] = scene
        return RenderResult.Ready(diagram(scene, request, stream))
    }

    private fun diagram(scene: Scene, request: StreamRequest, stream: Long): MermaidDiagram =
        MermaidDiagram(
            scene, request.diagnostics.filter { it.severity != Severity.ERROR }, !request.isComplete, stream,
            request.model?.diagramType ?: DiagramType("diagram"),
        )

    /** Renders a complete [source] now, on this thread, for [target]: `MermaidDiagram.render`, and tests. */
    fun renderComplete(
        source: String,
        measurer: TextMeasurer,
        style: MermaidStyle,
        control: Control = Control(),
        target: MermaidLayoutTarget = MermaidLayoutTarget.AS_AUTHORED,
    ): RenderResult {
        val step = StreamingSession(merfolk).update(source, true) as? StreamStep.Render ?: return RenderResult.Empty(EstimatedSize.ZERO)
        return render(step.request, MermaidRendering.key(step.request, measurer, style, target), measurer, style.theme(), control)
    }

    fun clearCache() {
        cache.clear()
    }
}

/**
 * A small thread-safe LRU, by count and by weight: at most [capacity] scenes and [maxWeight] units of
 * [weight] in all. A scene heavier than [maxWeight] on its own is not kept. Plain Kotlin so the
 * pipeline runs in JVM unit tests.
 *
 * Why a weight (performance note, docs/research/2026-11-22-performance.md): scenes range from a few
 * kilobytes to about 4 MB on the JVM (a sequence diagram of 3,400 messages at the 50,000-character
 * limit, 40,800 units), so 64 by count alone could hold a quarter of a gigabyte. A unit is 100 to
 * 130 bytes on the JVM and 160 to 250 in Swift; the default cap keeps the cache near 12 MB here.
 */
internal class SceneCache(capacity: Int, private val maxWeight: Long = MAX_WEIGHT) {
    /** At most this many scenes; a smaller value evicts the least recently used at once. */
    @get:Synchronized
    @set:Synchronized
    var capacity: Int = capacity
        set(value) {
            field = value
            trim()
        }

    private val map = LinkedHashMap<RenderKey, Scene>(16, 0.75f, true)
    private val weights = HashMap<RenderKey, Int>()
    private var total = 0L

    @Synchronized
    operator fun get(key: RenderKey): Scene? = map[key]

    @Synchronized
    operator fun set(key: RenderKey, value: Scene) {
        remove(key)
        val w = weight(value)
        if (w > maxWeight) return
        map[key] = value
        weights[key] = w
        total += w
        trim()
    }

    /** Drops the least recently used scenes until both bounds hold. */
    private fun trim() {
        val eldest = map.keys.iterator()
        while ((map.size > capacity || total > maxWeight) && eldest.hasNext()) {
            val k = eldest.next()
            total -= weights.remove(k) ?: 0
            eldest.remove()
        }
    }

    /** Units held now, for tests. */
    @Synchronized
    fun weight(): Long = total

    @Synchronized
    fun clear() {
        map.clear()
        weights.clear()
        total = 0L
    }

    private fun remove(key: RenderKey) {
        if (map.remove(key) != null) total -= weights.remove(key) ?: 0
    }

    companion object {
        /** About 12 MB of scenes on the JVM, 20 MB in Swift. */
        const val MAX_WEIGHT: Long = 100_000L

        /** A scene's weight: its draw ops (each group, path command and text line counts) and elements. */
        fun weight(scene: Scene): Int {
            var n = scene.elements.size
            val stack = ArrayList<List<DrawOp>>()
            stack.add(scene.ops)
            scene.stickyHeader?.let { stack.add(it.ops) }
            scene.stickyColumn?.let {
                stack.add(it.ops)
                stack.add(it.corner)
            }
            while (stack.isNotEmpty()) {
                for (op in stack.removeAt(stack.size - 1)) {
                    n++
                    when (op) {
                        is DrawOp.Group -> stack.add(op.ops)
                        is DrawOp.Path -> n += op.commands.size
                        is DrawOp.Text -> n += op.lines.size
                        else -> {}
                    }
                }
            }
            return n
        }
    }
}

/**
 * The render step shared by [MermaidView] and the Compose `Mermaid()`: a synchronous answer when no
 * layout is needed, a cancellable background render, and the rule that turns a result into the next
 * [MermaidState]. Views get requests from a [MermaidStream] and keep one render in flight.
 *
 * Internal tier (`@MerfolkInternal`): for merfolk's own views and tests; it changes without notice.
 */
@MerfolkInternal
public object MermaidRendering {
    /**
     * The next state if it is known without a layout: a placeholder, an error, or a cached diagram
     * (so a diagram seen before draws on its first frame). Null when a render is needed. [target] is
     * the view's width class and adaptation; the diagram in [current], when it is from the same
     * stream, gives the planner its prior decision.
     */
    @JvmStatic
    @JvmOverloads
    public fun peek(
        request: MermaidRequest,
        measurer: StaticLayoutTextMeasurer,
        style: MermaidStyle,
        current: MermaidState,
        target: MermaidLayoutTarget = MermaidLayoutTarget.AS_AUTHORED,
    ): MermaidState? {
        val key = key(request.core, measurer, style, target, prior(request, current))
        val result = RenderPipeline.quick(request.core, key, request.stream) ?: return null
        return next(result, request.isComplete, current)
    }

    /**
     * The state to show while [request] renders: a placeholder with the size estimate for [target]
     * (laid out for its width class as the planner would, from the parse alone), or what is shown now.
     */
    @JvmStatic
    @JvmOverloads
    public fun pending(request: MermaidRequest, current: MermaidState, target: MermaidLayoutTarget = MermaidLayoutTarget.AS_AUTHORED): MermaidState =
        if (current is MermaidState.Placeholder) {
            MermaidState.Placeholder(EstimatedSize.of(request.core.model, target.viewport(streaming = false), target.policy))
        } else {
            current
        }

    /**
     * Measures, lays out and builds the scene on [Dispatchers.Default], then returns the state that
     * follows [current]. Cancelling the caller stops the core's work at its next check (the core's
     * `Control`), and nothing is cached. [target] and [current] as for [peek].
     */
    public suspend fun render(
        request: MermaidRequest,
        measurer: StaticLayoutTextMeasurer,
        style: MermaidStyle,
        current: MermaidState,
        target: MermaidLayoutTarget = MermaidLayoutTarget.AS_AUTHORED,
    ): MermaidState = next(renderResult(request.core, measurer, style, target, prior(request, current), request.stream), request.isComplete, current)

    internal suspend fun renderResult(
        request: StreamRequest,
        measurer: TextMeasurer,
        style: MermaidStyle,
        target: MermaidLayoutTarget = MermaidLayoutTarget.AS_AUTHORED,
        prior: AdaptationDecision? = null,
        stream: Long = 0L,
    ): RenderResult {
        val key = key(request, measurer, style, target, prior)
        val theme = style.theme()
        return withContext(Dispatchers.Default) {
            val job = coroutineContext[Job]
            val control = Control(MermaidConfiguration.workBudget ?: Control.UNLIMITED, isCancelled = { job != null && !job.isActive })
            val result = RenderPipeline.render(request, key, measurer, theme, control, stream)
            if (result === RenderResult.Cancelled) ensureActive()
            result
        }
    }

    internal fun key(
        request: StreamRequest,
        measurer: TextMeasurer,
        style: MermaidStyle,
        target: MermaidLayoutTarget = MermaidLayoutTarget.AS_AUTHORED,
        prior: AdaptationDecision? = null,
    ): RenderKey {
        val direction = request.model?.direction
        val canFlip = direction == FlowDirection.LR || direction == FlowDirection.RL
        val priorFlipped = target.adaptive && canFlip && prior != null && prior.flipped
        val keyTarget = if (request.model is GanttModel) target else target.withoutClock()
        return RenderKey(request.source, direction, measurer.fingerprint, style.fontSize, keyTarget, priorFlipped, priorFlipped && !request.isComplete)
    }

    /**
     * The planner's prior decision for [request]: the one the diagram in [current] was planned with
     * an answer to, when it is from the same stream (a resize, or more of the same streaming text).
     * A new source starts with none, so a recycled list row never inherits another diagram's.
     */
    internal fun prior(request: MermaidRequest, current: MermaidState): AdaptationDecision? {
        val shown = when (current) {
            is MermaidState.Ready -> current.diagram
            is MermaidState.Failed -> current.lastGood
            is MermaidState.Placeholder -> null
        } ?: return null
        return if (shown.stream == request.stream && request.stream != 0L) shown.decision else null
    }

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
