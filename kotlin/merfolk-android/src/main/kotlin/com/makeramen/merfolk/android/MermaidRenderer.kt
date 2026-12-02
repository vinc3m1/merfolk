package com.makeramen.merfolk.android

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import com.makeramen.merfolk.core.AdaptationDecision
import com.makeramen.merfolk.core.Control
import com.makeramen.merfolk.core.Diagnostic
import com.makeramen.merfolk.core.DiagnosticCode
import com.makeramen.merfolk.core.DiagramType
import com.makeramen.merfolk.core.DrawOp
import com.makeramen.merfolk.core.DrawStep
import com.makeramen.merfolk.core.EstimatedSize
import com.makeramen.merfolk.core.FlipPolicy
import com.makeramen.merfolk.core.FlowDirection
import com.makeramen.merfolk.core.GanttModel
import com.makeramen.merfolk.core.Limits
import com.makeramen.merfolk.core.Merfolk
import com.makeramen.merfolk.core.MerfolkInternal
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.SourceFilter
import com.makeramen.merfolk.core.ParseResult
import com.makeramen.merfolk.core.Scene
import com.makeramen.merfolk.core.Severity
import com.makeramen.merfolk.core.SourceRange
import com.makeramen.merfolk.core.StopReason
import com.makeramen.merfolk.core.StreamRequest
import com.makeramen.merfolk.core.StreamStep
import com.makeramen.merfolk.core.StreamingSession
import com.makeramen.merfolk.core.TextMeasurer
import com.makeramen.merfolk.core.Theme
import com.makeramen.merfolk.core.diagramType
import com.makeramen.merfolk.core.drawStep
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock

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

    /** Parses run by the views' streams (not answered from the parse cache). */
    internal val parseCounter = AtomicInteger()

    /** Renders stopped over their work budget or by the backstop. */
    internal val stoppedCounter = AtomicInteger()

    /** `MermaidDiagram.renderBlocking` calls made on the main thread. */
    internal val mainThreadBlockingCounter = AtomicInteger()

    /** Measure + layout + scene runs so far: each one is a re-layout. */
    public val sceneBuilds: Int get() = sceneBuildCounter.get()

    /** Renders answered from the scene cache with no layout. */
    public val cacheHits: Int get() = cacheHitCounter.get()

    /** Renders stopped by cancellation inside the core (never cached). */
    public val cancelledRenders: Int get() = cancelledCounter.get()

    /** Wall time of the most recent measure + layout + scene, in nanoseconds. */
    public val lastRenderNanos: Long get() = lastRenderNanosValue.get()

    /** Parses run (not answered from the parse cache), by the views' streams and `MermaidDiagram.render`. */
    public val parses: Int get() = parseCounter.get()

    /** `MermaidDiagram.renderBlocking` calls made on the main thread, each one warned about. */
    public val mainThreadBlockingCalls: Int get() = mainThreadBlockingCounter.get()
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
    /** The content its [MermaidStream] shows: one per stream object, so another's last good diagram is never kept. */
    internal val lineage: Long = 0L,
) {
    public val source: String get() = core.source
    public val isComplete: Boolean get() = core.isComplete

    override fun toString(): String = "MermaidRequest(#$sequence, ${source.length} chars, isComplete=$isComplete)"
}

/**
 * The streaming rules for one diagram (native architecture doc, section 7), over the core's
 * `StreamingSession`: redraw only when a statement completes, hold errors and the direction until
 * the source is complete. One stream is one piece of content: a view starts a new stream when it is
 * given a new content id, or a source that does not continue the last, so a diagram from one stream
 * is never kept behind another's error ([MermaidRendering.next]).
 *
 * [update] parses, so views call it off the main thread (inside their render), one call at a time.
 * Complete sources' parses are cached by source, process-wide, so a source seen before costs no parse;
 * a streamed prefix's parse is kept by its stream alone (the newest two), so a long streamed reply
 * never pushes the list's rows out of that cache, and its final text is parsed once.
 *
 * Internal tier (`@MerfolkInternal`): for merfolk's own views and tests; it changes without notice.
 */
@MerfolkInternal
public class MermaidStream {
    /** Held by every update; the main thread only ever tries it ([take]). */
    private val lock = ReentrantLock()

    // Read and written under [lock], by the session's parse hook.
    private var control: Control? = null
    private var parsingComplete = false
    private val recent = ArrayDeque<Pair<String, ParseResult>>(RECENT)

    private val session = StreamingSession(RenderPipeline.merfolk) { source -> parse(source) }
    private var sequence = 0L
    private var lastComplete = true
    private var stream = 0L

    /** This stream's content, process-wide, so no two streams share one. */
    internal val lineage: Long = LINEAGES.incrementAndGet()

    /** The newest request, or null before the first. Never waits for an update in progress. */
    @Volatile
    public var current: MermaidRequest? = null
        private set

    /** The request for [source], or null when what is on screen is still right (nothing to do). */
    public fun update(source: String, isComplete: Boolean): MermaidRequest? =
        (update(source, isComplete, null, false) as? Step.Render)?.request

    /**
     * As the public [update], charging [control] for the parse. [afterComplete]: an update the caller
     * skipped (a newer one came first) was complete, so this one starts a new stream. A parse the
     * control stopped (cancelled, by the backstop, or over the budget while streaming) leaves the
     * session as new: the next update parses everything again.
     *
     * [cancelled], read once the update holds the stream: true when its render was cancelled before
     * it got there, and so does nothing ([Step.Stopped]). Views render on [kotlinx.coroutines.Dispatchers.Default],
     * so a cancelled render's update can reach the stream after the update of the render that
     * replaced it: it must not put its older source back in the session, nor its request in [current].
     */
    internal fun update(source: String, isComplete: Boolean, control: Control?, afterComplete: Boolean, cancelled: () -> Boolean = { false }): Step {
        lock.lock()
        try {
            if (cancelled()) return Step.Stopped
            return updateLocked(source, isComplete, control, afterComplete)
        } finally {
            lock.unlock()
        }
    }

    /**
     * The complete [source] with its [parsed] result, which the caller has (from the parse cache): on
     * the main thread, with no parse and no wait. Null, and nothing done, when an update is in
     * progress (a cancelled render's parse may still hold the stream): the render takes it instead.
     */
    internal fun take(source: String, parsed: ParseResult, afterComplete: Boolean): Step? {
        if (!lock.tryLock()) return null
        try {
            remember(source, parsed)
            return updateLocked(source, true, null, afterComplete)
        } finally {
            lock.unlock()
        }
    }

    private fun updateLocked(source: String, isComplete: Boolean, control: Control?, afterComplete: Boolean): Step {
        if (afterComplete && !lastComplete) {
            session.reset()
            lastComplete = true
        }
        // As the core's session: the update after a complete one starts a new stream. The planner's
        // prior decision is only ever one this stream made.
        if (lastComplete) stream = STREAMS.incrementAndGet()
        lastComplete = isComplete
        this.control = control
        parsingComplete = isComplete
        val step = try {
            session.update(source, isComplete)
        } finally {
            this.control = null
        }
        val stopped = control?.stopReason
        if (stopped == StopReason.CANCELLED || (stopped != null && !isComplete)) {
            session.reset()
            lastComplete = true
            return Step.Stopped
        }
        if (step !is StreamStep.Render) return Step.Unchanged
        sequence++
        return Step.Render(MermaidRequest(step.request, sequence, stream, lineage).also { current = it })
    }

    /**
     * The session's parse of [source] (under [lock]): this stream's newest parses first, then the
     * process-wide cache, which keeps only complete sources' parses.
     */
    private fun parse(source: String): ParseResult {
        val mine = recent.firstOrNull { it.first == source }?.second
        if (mine != null) {
            if (parsingComplete) RenderPipeline.share(source, mine)
            return mine
        }
        RenderFaults.at(RenderFaults.PARSE)
        val c = control
        val result = RenderPipeline.parse(source, c, share = parsingComplete)
        if (c?.stopReason == null) remember(source, result)
        return result
    }

    private fun remember(source: String, result: ParseResult) {
        recent.removeAll { it.first == source }
        if (recent.size >= RECENT) recent.removeFirst()
        recent.addLast(source to result)
    }

    internal sealed class Step {
        object Unchanged : Step()

        class Render(val request: MermaidRequest) : Step()

        /** The control stopped the parse: nothing to show from it. */
        object Stopped : Step()

        /** The update could not run (out of memory): [diagnostic] says why. */
        class Failed(val diagnostic: Diagnostic) : Step()
    }

    private companion object {
        /** Stream numbers, process-wide, so no two views share one. */
        val STREAMS = AtomicLong()
        val LINEAGES = AtomicLong()

        /** Parses a stream keeps: an update's streamed text and its cut. */
        const val RECENT = 2
    }
}

/**
 * Faults tests inject at the stages of a render, to check that running out of memory there fails the
 * render instead of crashing the app: [PARSE] (inside the stream's parse), [LAYOUT] (inside measure,
 * layout and scene) and [LOOP] (in the render loop, outside both: the views' exception handlers).
 * Null, and never set, outside tests.
 */
internal object RenderFaults {
    const val PARSE = "parse"
    const val LAYOUT = "layout"
    const val LOOP = "loop"

    @Volatile
    @JvmField
    var inject: ((String) -> Unit)? = null

    fun at(stage: String) {
        inject?.invoke(stage)
    }
}

/**
 * How much one render of a view may do: the parse of what changed, then measure, layout and scene.
 * The work budget alone decides whether a diagram fails (`MF3004`, as `Merfolk.validate` says, the
 * same on every device): the host's [MermaidConfiguration.workBudget], by default
 * [Control.DEFAULT_WORK_BUDGET]. The clock only reports (docs/design/2026-12-01-render-limits.md): a
 * view whose render has not come back after [DRAWING_AFTER_MS] says it is still drawing
 * ([MermaidRenderLoop.isDrawing]), and after [backstopNanos] of the render thread's CPU time a
 * backstop stops work the budget did not see, a bug, with `MF3014`, whatever the budget, with none
 * too. [cpuClock] is the thread's CPU time ([ThreadCpuTime]) but in tests.
 */
internal class RenderLimits(
    val workBudget: Long,
    val backstopNanos: Long = BACKSTOP_SECONDS * 1_000_000_000L,
    val cpuClock: () -> Long = ThreadCpuTime::now,
) {
    companion object {
        /** A render the view asked for and that has not come back after this long, waits included: the view says it is still drawing. */
        const val DRAWING_AFTER_MS: Long = 1_000L

        /** The backstop: a render stops after this much of its thread's CPU time (`MF3014`). */
        const val BACKSTOP_SECONDS: Long = 30L

        /** The backstop's clock is read at one check of the render's [Control] in this many. */
        const val CPU_CHECK_INTERVAL: Int = 64

        /** [MermaidConfiguration.workBudget] as it is now (no limit when null), and the backstop. */
        val DEFAULT: RenderLimits
            get() = RenderLimits(MermaidConfiguration.workBudget ?: Control.UNLIMITED)
    }
}

/**
 * The render thread's CPU time, in nanoseconds: `Debug.threadCpuTimeNanos` on Android, the
 * `ThreadMXBean`'s on a JVM (unit tests), 0 where neither can be read (the backstop then never
 * stops a render). Reading it is a system call, so a render reads it at one check in
 * [RenderLimits.CPU_CHECK_INTERVAL] (`RenderClockDeviceTest` logs what a read costs on a device).
 */
internal object ThreadCpuTime {
    private val onAndroid: Boolean = System.getProperty("java.vm.name").orEmpty().startsWith("Dalvik")

    /** A JVM's `ThreadMXBean.getCurrentThreadCpuTime`, through reflection (an Android app has no `java.lang.management`). */
    private val jvm: (() -> Long)? = if (onAndroid) {
        null
    } else {
        try {
            val bean = Class.forName("java.lang.management.ManagementFactory").getMethod("getThreadMXBean").invoke(null)
            val read = Class.forName("java.lang.management.ThreadMXBean").getMethod("getCurrentThreadCpuTime")
            read.invoke(bean)
            ({ read.invoke(bean) as Long })
        } catch (e: Exception) {
            null
        }
    }

    fun now(): Long {
        val t = if (onAndroid) android.os.Debug.threadCpuTimeNanos() else jvm?.invoke() ?: 0L
        return if (t < 0L) 0L else t
    }
}

/** Where the views report a render the backstop stopped, as a bug: logcat, but in tests. */
internal object RenderLog {
    const val TAG: String = "merfolk"

    @Volatile
    @JvmField
    var sink: (String) -> Unit = { android.util.Log.w(TAG, it) }

    /** A render of [source] the backstop stopped after [seconds] of CPU time: work the budget did not see. */
    fun backstop(source: String, seconds: Long) {
        val hash = java.lang.Long.toHexString(SavedZoom.hash(source, source.length))
        sink(
            "MF3014: a render was stopped after $seconds seconds of CPU time, work its budget did not count. This is a bug in " +
                "merfolk: please report it with the diagram's source (${source.length} UTF-16 units, FNV-1a $hash).",
        )
    }
}

/**
 * One render's [Control]: cancelled when [cancelled] says so (the coroutine's job), or by the
 * backstop once its work has taken [RenderLimits.backstopNanos] of CPU time, which sets
 * [backstopped]. Only time inside a [phase] counts (the parse, then the layout, each on one render
 * thread, whose CPU time is read): the hop back to the main thread between them, and any wait for a
 * thread, do not. A check outside any phase starts one that runs to the end. The clock is read at one
 * check in [RenderLimits.CPU_CHECK_INTERVAL].
 */
internal class RenderControl(private val limits: RenderLimits, private val cancelled: () -> Boolean) {
    /** True once the render was cancelled (its coroutine's job, for a view's). */
    val isCancelled: Boolean get() = cancelled()

    /** CPU time spent in the phases that have ended, in nanoseconds. */
    private val spent = AtomicLong(0L)

    /** The phase's thread's CPU time when the phase in progress began; [NOT_STARTED] between phases. */
    private val phaseStart = AtomicLong(NOT_STARTED)
    private val backstopFlag = AtomicBoolean(false)

    /** The checks so far, made on the render thread, one phase at a time. */
    private var checks = 0

    val control = Control(limits.workBudget) {
        when {
            cancelled() -> true
            ++checks % RenderLimits.CPU_CHECK_INTERVAL == 0 && worked() >= limits.backstopNanos -> {
                backstopFlag.set(true)
                true
            }
            else -> false
        }
    }

    /** CPU time worked so far: the ended phases and the one in progress, on this thread. */
    private fun worked(): Long {
        val now = limits.cpuClock()
        phaseStart.compareAndSet(NOT_STARTED, now)
        return spent.get() + (now - phaseStart.get())
    }

    /** Runs [block] (one phase of the render, on the render thread), counting its CPU time toward the backstop. */
    inline fun <T> phase(block: () -> T): T {
        begin()
        try {
            return block()
        } finally {
            end()
        }
    }

    /** A phase begins, on the thread it runs on. */
    fun begin() {
        phaseStart.set(limits.cpuClock())
    }

    /** The phase ends, on the thread it ran on: its CPU time is added to what the render has spent. */
    fun end() {
        val started = phaseStart.getAndSet(NOT_STARTED)
        if (started != NOT_STARTED) spent.addAndGet(limits.cpuClock() - started)
    }

    private companion object {
        const val NOT_STARTED = Long.MIN_VALUE
    }

    /** True when the backstop, not the host, stopped the render. */
    val backstopped: Boolean get() = backstopFlag.get()

    /**
     * `MF3014` for a render of [source] the backstop stopped, never cached and tried again on the next
     * attach or restart; reported as a bug ([RenderLog]).
     */
    fun backstopDiagnostic(source: String): Diagnostic {
        val seconds = limits.backstopNanos / 1_000_000_000L
        RenderLog.backstop(source, seconds)
        return Diagnostic(
            DiagnosticCode.TOOK_TOO_LONG, Severity.ERROR,
            "This diagram took too long to draw on this device: it was stopped after $seconds seconds of work", SourceRange(0, 0, 1, 1, 1, 1),
        )
    }
}

/**
 * One render's layout inputs. Equal keys give the same scene, so this is also the scene cache key. The
 * planner's inputs are as it reads them: [priorFlipped] only for a diagram that adapts and may turn
 * ([FlipPolicy.canFlip]), [hold] (a flip held while streaming) only with it, and the [target]'s clock
 * only for a Gantt chart, so renders that cannot differ share a key.
 */
internal data class RenderKey(
    val source: String,
    val direction: FlowDirection?,
    val fingerprint: String,
    val fontSize: Double,
    val target: MermaidLayoutTarget = MermaidLayoutTarget.AS_AUTHORED,
    val priorFlipped: Boolean = false,
    val hold: Boolean = false,
    /** What the scene takes from the source's styling (the style's `sourceStyles` and `minFontSize`). */
    val sources: SourceFilter = SourceFilter.ALL,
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
     * Process-wide scene cache (section 9), by count and by weight. Failed, cancelled and stopped
     * renders are never cached.
     */
    private val cache = SceneCache(64)

    /** How many scenes [cache] keeps ([MermaidConfiguration.cacheSize]). */
    var cacheCapacity: Int
        get() = cache.capacity
        set(value) {
            cache.capacity = value
        }

    /**
     * New limits for the streams and renders that start from now on; the caches' parses and scenes
     * were made under the old ones.
     */
    fun configure(limits: Limits) {
        merfolk = Merfolk(limits)
        clearCache()
    }

    /**
     * Process-wide parse cache of complete sources: a list row scrolled back parses once. Streamed
     * prefixes stay with their stream ([MermaidStream]), so one long reply cannot evict every row.
     */
    private val parses = ParseCache(64, ParseCache.MAX_UNITS)

    /**
     * The lenient parse of [source], from the cache or charged to [control]. Kept in the cache when
     * [share] (a complete source) and [control] did not cut it short, or cut it short at its work
     * budget: that failure is the source's, remembered with the budget, so the same source under the
     * same budget is not parsed again (a list row scrolled back).
     */
    fun parse(source: String, control: Control?, share: Boolean = true): ParseResult {
        val budget = control?.workBudget ?: Control.UNLIMITED
        parses.get(source, budget)?.let { return it }
        MermaidDebug.parseCounter.incrementAndGet()
        val result = merfolk.parse(source, control = control)
        if (share) {
            when (control?.stopReason) {
                null -> parses.set(source, result)
                StopReason.WORK_BUDGET -> parses.set(source, result, stoppedAt = budget)
                else -> Unit
            }
        }
        return result
    }

    /** Keeps a complete [source]'s [result], parsed earlier by its stream, in the process-wide cache. */
    fun share(source: String, result: ParseResult) {
        if (!parses.contains(source)) parses.set(source, result)
    }

    /**
     * [source]'s parse when it is cached, complete or stopped at [budget]: a stream can take it on the
     * main thread with no parse ([MermaidStream.take]).
     */
    fun cachedParse(source: String, budget: Long = RenderLimits.DEFAULT.workBudget): ParseResult? = parses.get(source, budget)

    /** True when [source]'s whole parse is cached. */
    fun hasParse(source: String): Boolean = parses.contains(source)

    /**
     * The answer when no layout is needed: nothing to draw, an error, a failure over [budget] seen
     * before, or a cached scene. Null otherwise. [stream] and [lineage] are the request's, which the
     * diagram keeps.
     */
    fun quick(
        request: StreamRequest,
        key: RenderKey,
        stream: Long = 0L,
        lineage: Long = 0L,
        budget: Long = RenderLimits.DEFAULT.workBudget,
    ): RenderResult? {
        // The core's rule, which Merfolk.validate shares, so the two never disagree.
        when (request.drawStep) {
            DrawStep.PLACEHOLDER -> return RenderResult.Empty(EstimatedSize.ZERO)
            DrawStep.FAIL -> return RenderResult.Failed(request.diagnostics)
            DrawStep.LAY_OUT -> Unit
        }
        cache.failure(key, budget)?.let { return RenderResult.Failed(request.diagnostics + it) }
        val hit = cache[key] ?: return null
        MermaidDebug.cacheHitCounter.incrementAndGet()
        return RenderResult.Ready(diagram(hit.scene, request, stream, lineage, hit.prepared))
    }

    fun render(
        request: StreamRequest,
        key: RenderKey,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        stream: Long = 0L,
        lineage: Long = 0L,
    ): RenderResult {
        quick(request, key, stream, lineage, control.workBudget)?.let { return it }
        val model = request.model ?: return RenderResult.Empty(EstimatedSize.ZERO)
        val started = System.nanoTime()
        RenderFaults.at(RenderFaults.LAYOUT)
        MermaidDebug.sceneBuildCounter.incrementAndGet()
        val prior = if (key.priorFlipped) AdaptationDecision.FLIPPED else null
        val result = merfolk.scene(model, measurer, theme, control, key.target.viewport(key.hold), key.target.policy, prior, key.target.now)
        val scene = result.scene
        if (scene == null) {
            // Stopped by the host (or the backstop): the view keeps what it shows. Over the work budget
            // (MermaidConfiguration.workBudget) is a failure, MF3004 among the diagnostics, and the
            // source's: kept with the budget, so the same render is not tried again.
            if (control.stopReason == StopReason.CANCELLED) {
                MermaidDebug.cancelledCounter.incrementAndGet()
                return RenderResult.Cancelled
            }
            if (control.stopReason == StopReason.WORK_BUDGET) {
                MermaidDebug.stoppedCounter.incrementAndGet()
                cache.putFailure(key, result.diagnostics, control.workBudget)
            }
            return RenderResult.Failed(request.diagnostics + result.diagnostics)
        }
        // Paths and text layouts for the renderer, here off the main thread, kept with the scene.
        val prepared = if (measurer is StaticLayoutTextMeasurer) PreparedScene.of(scene, measurer) else null
        MermaidDebug.lastRenderNanosValue.set(System.nanoTime() - started)
        cache.put(key, scene, prepared)
        return RenderResult.Ready(diagram(scene, request, stream, lineage, prepared))
    }

    private fun diagram(scene: Scene, request: StreamRequest, stream: Long, lineage: Long, prepared: PreparedScene?): MermaidDiagram =
        MermaidDiagram(
            scene, request.diagnostics.filter { it.severity != Severity.ERROR }, !request.isComplete, stream, lineage,
            type = request.model?.diagramType ?: DiagramType("diagram"),
        ).also {
            it.prepared = prepared
        }

    /** Renders a complete [source] now, on this thread, for [target], with an uncached parse. For tests (`MermaidDiagram.render` is [HeadlessRender]). */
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
        parses.clear()
    }

    /** The application contexts the trim callbacks are registered with: one in an app (tests make one per test). */
    private val trimRegistered = java.util.WeakHashMap<Context, Boolean>()

    /**
     * True for the trim levels that empty both caches: the system is running critically low on memory
     * while the app runs, or the app is in the background list (where its memory decides how soon it
     * is killed). Not for `TRIM_MEMORY_UI_HIDDEN`: the app going to the background with memory to
     * spare keeps its caches, as iOS keeps them until a memory warning.
     */
    @Suppress("DEPRECATION")
    fun clearsCachesAt(level: Int): Boolean =
        level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL || level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND

    /** Empties both caches when the system runs low on memory ([clearsCachesAt]); registered once per application, by its first view. */
    fun registerTrimCallbacks(context: Context) {
        val app = context.applicationContext ?: context
        synchronized(trimRegistered) {
            if (trimRegistered.put(app, true) != null) return
        }
        app.registerComponentCallbacks(
            object : ComponentCallbacks2 {
                override fun onTrimMemory(level: Int) {
                    if (clearsCachesAt(level)) clearCache()
                }

                override fun onConfigurationChanged(newConfig: Configuration) {}

                @Deprecated("Deprecated in Java")
                override fun onLowMemory() {
                    clearCache()
                }
            },
        )
    }
}

/**
 * A small thread-safe LRU, by count and by weight: at most [capacity] scenes and [maxWeight] units of
 * [weight] in all. A scene heavier than [maxWeight] on its own is not kept. Plain Kotlin so the
 * pipeline runs in JVM unit tests. Each scene keeps the renderer's paths and text layouts for it
 * ([PreparedScene]), made off the main thread with the scene.
 *
 * Why a weight (performance note, docs/research/2026-11-22-performance.md): scenes range from a few
 * kilobytes to about 4 MB on the JVM (a sequence diagram of 3,400 messages at the 50,000-character
 * limit, 40,800 units), so 64 by count alone could hold a quarter of a gigabyte. A unit is 100 to
 * 130 bytes on the JVM and 160 to 250 in Swift; the default cap keeps the cache near 12 MB here.
 */
internal class SceneCache(capacity: Int, private val maxWeight: Long = MAX_WEIGHT) {
    class Entry(val scene: Scene, val prepared: PreparedScene?, val weight: Int)

    /** At most this many scenes; a smaller value evicts the least recently used at once. */
    @get:Synchronized
    @set:Synchronized
    var capacity: Int = capacity
        set(value) {
            field = value
            trim()
        }

    private val map = LinkedHashMap<RenderKey, Entry>(16, 0.75f, true)
    private var total = 0L

    /** A render over its work budget: [diagnostics] (with `MF3004`), for that [budget] only. */
    private class Failure(val diagnostics: List<Diagnostic>, val budget: Long)

    /** Renders that ran out of their work budget, by key: at most [capacity], least recently used dropped first. */
    private val failures = LinkedHashMap<RenderKey, Failure>(16, 0.75f, true)

    @Synchronized
    operator fun get(key: RenderKey): Entry? = map[key]

    operator fun set(key: RenderKey, value: Scene) {
        put(key, value, null)
    }

    @Synchronized
    fun put(key: RenderKey, value: Scene, prepared: PreparedScene?) {
        remove(key)
        failures.remove(key)
        val w = weight(value)
        if (w > maxWeight) return
        map[key] = Entry(value, prepared, w)
        total += w
        trim()
    }

    /** The diagnostics of [key]'s render over the work budget [budget], when one was kept; null otherwise. */
    @Synchronized
    fun failure(key: RenderKey, budget: Long): List<Diagnostic>? = failures[key]?.takeIf { it.budget == budget }?.diagnostics

    /** Keeps [key]'s render over the work budget [budget], with its [diagnostics]: the same render stops there again. */
    @Synchronized
    fun putFailure(key: RenderKey, diagnostics: List<Diagnostic>, budget: Long) {
        failures[key] = Failure(diagnostics, budget)
        trim()
    }

    /** Drops the least recently used scenes until both bounds hold, and failures past [capacity]. */
    private fun trim() {
        val eldest = map.entries.iterator()
        while ((map.size > capacity || total > maxWeight) && eldest.hasNext()) {
            total -= eldest.next().value.weight
            eldest.remove()
        }
        val failed = failures.keys.iterator()
        while (failures.size > capacity && failed.hasNext()) {
            failed.next()
            failed.remove()
        }
    }

    /** Units held now, for tests. */
    @Synchronized
    fun weight(): Long = total

    @Synchronized
    fun clear() {
        map.clear()
        failures.clear()
        total = 0L
    }

    private fun remove(key: RenderKey) {
        map.remove(key)?.let { total -= it.weight }
    }

    companion object {
        /** About 12 MB of scenes on the JVM, 20 MB in Swift. */
        const val MAX_WEIGHT: Long = 100_000L

        /** Text code units per weight unit: the string, its glyphs and its line layouts. */
        const val TEXT_UNITS_PER_WEIGHT: Int = 16

        /**
         * A scene's weight: its draw ops (each group, path command and text line counts), its text
         * (one per [TEXT_UNITS_PER_WEIGHT] code units) and elements.
         */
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
                        is DrawOp.Text -> n += op.lines.size + op.text.length / TEXT_UNITS_PER_WEIGHT
                        else -> {}
                    }
                }
            }
            return n
        }
    }
}

/**
 * A small thread-safe LRU of lenient parses by source, at most [capacity] of them and [maxUnits]
 * source code units in all (a parse's size follows its source's), and beside it an LRU of the same
 * bounds of parses a work budget stopped, each kept with that budget and given only for it. A
 * stopped parse holds no model, only its `MF3004`: a negative entry, which the whole parses of
 * ordinary diagrams never push out (a list row scrolled back after many others fails at once, with
 * no parse) and which never pushes them out.
 */
internal class ParseCache(private val capacity: Int, private val maxUnits: Long) {
    /** A parse a work budget of [budget] units stopped. */
    private class Stopped(val result: ParseResult, val budget: Long)

    private val map = LinkedHashMap<String, ParseResult>(16, 0.75f, true)
    private var total = 0L
    private val stopped = LinkedHashMap<String, Stopped>(16, 0.75f, true)
    private var stoppedTotal = 0L

    // A source longer than the cache holds is never looked up: hashing it would read all of it (on
    // the main thread, for a view's cached first frame), where the core rejects it reading no more
    // than its limit.

    /** [source]'s whole parse, or the one a work budget of [budget] stopped; null otherwise. */
    @Synchronized
    fun get(source: String, budget: Long): ParseResult? {
        if (source.length > maxUnits) return null
        map[source]?.let { return it }
        return stopped[source]?.takeIf { it.budget == budget }?.result
    }

    /** [source]'s whole parse, or null. */
    operator fun get(source: String): ParseResult? = get(source, Control.UNLIMITED)

    /** True when [source]'s whole parse is kept. */
    @Synchronized
    fun contains(source: String): Boolean = source.length <= maxUnits && map.containsKey(source)

    operator fun set(source: String, result: ParseResult) {
        set(source, result, null)
    }

    /**
     * Keeps [result], [source]'s whole parse, which serves every budget (a stopped one is dropped),
     * or with [stoppedAt] the parse a work budget of that many units stopped.
     */
    @Synchronized
    fun set(source: String, result: ParseResult, stoppedAt: Long?) {
        if (source.length > maxUnits) return
        stopped.remove(source)?.let { stoppedTotal -= source.length }
        if (stoppedAt != null) {
            stopped[source] = Stopped(result, stoppedAt)
            stoppedTotal += source.length
            stoppedTotal = trim(stopped, stoppedTotal)
            return
        }
        map.remove(source)?.let { total -= source.length }
        map[source] = result
        total += source.length
        total = trim(map, total)
    }

    /** Drops [lru]'s least recently used entries until both bounds hold; the units left. */
    private fun trim(lru: LinkedHashMap<String, *>, units: Long): Long {
        var left = units
        val eldest = lru.keys.iterator()
        while ((lru.size > capacity || left > maxUnits) && eldest.hasNext()) {
            left -= eldest.next().length
            eldest.remove()
        }
        return left
    }

    @Synchronized
    fun clear() {
        map.clear()
        total = 0L
        stopped.clear()
        stoppedTotal = 0L
    }

    companion object {
        /** Twice the core's longest source (50,000 code units). */
        const val MAX_UNITS: Long = 100_000L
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
    ): MermaidState? = peek(request, measurer, style, current, target, RenderLimits.DEFAULT.workBudget)

    /** As the public [peek], with a render's work [budget]: a failure over it seen before is known too. */
    internal fun peek(
        request: MermaidRequest,
        measurer: StaticLayoutTextMeasurer,
        style: MermaidStyle,
        current: MermaidState,
        target: MermaidLayoutTarget,
        budget: Long,
    ): MermaidState? {
        val key = key(request.core, measurer, style, target, prior(request, current))
        val result = RenderPipeline.quick(request.core, key, request.stream, request.lineage, budget) ?: return null
        return next(result, request.isComplete, current, request.lineage)
    }

    /**
     * The state to show while [request] renders: a placeholder with the size estimate for [target]
     * (laid out for its width class as the planner would, from the parse alone), or what is shown now
     * when it is from [request]'s stream. A diagram from another stream is never shown for it.
     */
    @JvmStatic
    @JvmOverloads
    public fun pending(request: MermaidRequest, current: MermaidState, target: MermaidLayoutTarget = MermaidLayoutTarget.AS_AUTHORED): MermaidState =
        if (current is MermaidState.Placeholder || !sameContent(current, request.lineage)) {
            MermaidState.Placeholder(EstimatedSize.of(request.core.model, target.viewport(streaming = false), target.policy))
        } else {
            current
        }

    /**
     * Measures, lays out and builds the scene on [Dispatchers.Default], then returns the state that
     * follows [current]. Cancelling the caller stops the core's work at its next check (the core's
     * `Control`), and nothing is cached. A render over its work budget stops the same way and fails
     * (`MF3004`, kept with the budget so it is not tried again), as does one the backstop stops after
     * 30 seconds of CPU time (`MF3014`, never kept). [target] and [current] as for [peek].
     */
    public suspend fun render(
        request: MermaidRequest,
        measurer: StaticLayoutTextMeasurer,
        style: MermaidStyle,
        current: MermaidState,
        target: MermaidLayoutTarget = MermaidLayoutTarget.AS_AUTHORED,
    ): MermaidState = next(
        renderResult(request.core, measurer, style, target, prior(request, current), request.stream, request.lineage),
        request.isComplete, current, request.lineage,
    )

    /**
     * [request] measured, laid out and drawn into a scene on [Dispatchers.Default]. [rc] is the
     * render's control when the caller made it (a view's, which also covered the parse); else one
     * with [limits], cancelled with the caller. Cancelled by the caller: throws. Stopped by the
     * backstop: a failure with `MF3014`.
     */
    internal suspend fun renderResult(
        request: StreamRequest,
        measurer: TextMeasurer,
        style: MermaidStyle,
        target: MermaidLayoutTarget = MermaidLayoutTarget.AS_AUTHORED,
        prior: AdaptationDecision? = null,
        stream: Long = 0L,
        lineage: Long = 0L,
        limits: RenderLimits = RenderLimits.DEFAULT,
        rc: RenderControl? = null,
    ): RenderResult {
        val key = key(request, measurer, style, target, prior)
        val theme = style.theme()
        return withContext(Dispatchers.Default) {
            val job = coroutineContext[Job]
            val control = rc ?: RenderControl(limits) { job != null && !job.isActive }
            val result = control.phase { guarded { RenderPipeline.render(request, key, measurer, theme, control.control, stream, lineage) } }
            if (result === RenderResult.Cancelled) {
                ensureActive()
                if (control.backstopped) {
                    MermaidDebug.stoppedCounter.incrementAndGet()
                    return@withContext RenderResult.Failed(listOf(control.backstopDiagnostic(request.source)))
                }
            }
            result
        }
    }

    /**
     * A view's stream takes [update] on [Dispatchers.Default]: its parse, charged to [rc]. Cancelled
     * by the caller: throws, and an update whose render was cancelled before it held the stream
     * changes nothing there ([MermaidStream.update]'s `cancelled`).
     */
    internal suspend fun updateStream(stream: MermaidStream, update: SourceUpdate, rc: RenderControl): MermaidStream.Step =
        withContext(Dispatchers.Default) {
            val step = rc.phase {
                try {
                    stream.update(update.source, update.isComplete, rc.control, update.afterComplete) { rc.isCancelled }
                } catch (e: OutOfMemoryError) {
                    RenderPipeline.clearCache()
                    MermaidStream.Step.Failed(outOfMemory())
                }
            }
            if (step === MermaidStream.Step.Stopped) {
                ensureActive()
                MermaidDebug.stoppedCounter.incrementAndGet()
            }
            step
        }

    /**
     * The state after [current] once [request] is laid out for [target] off the main thread, under the
     * view's [rc] (which also timed the parse). Cancelled by the caller: throws.
     */
    internal suspend fun renderState(
        request: MermaidRequest,
        measurer: StaticLayoutTextMeasurer,
        style: MermaidStyle,
        current: MermaidState,
        target: MermaidLayoutTarget,
        rc: RenderControl,
    ): MermaidState? {
        val result = renderResult(request.core, measurer, style, target, prior(request, current), request.stream, request.lineage, rc = rc)
        return next(result, request.isComplete, current, request.lineage)
    }

    /** The failed state for a complete source that could not be parsed (the backstop, out of memory) after [current]. */
    internal fun stopped(diagnostics: List<Diagnostic>, current: MermaidState, lineage: Long): MermaidState =
        MermaidState.Failed(diagnostics, lastGood(current, lineage))

    /** A source a view was given and has not yet passed to its stream. [afterComplete] as for [MermaidStream.update]. */
    internal class SourceUpdate(val source: String, val isComplete: Boolean, val afterComplete: Boolean)

    /**
     * Runs [block], turning running out of memory into a failure (and emptying the caches) instead of
     * a crash: a very large diagram must not take the app down.
     */
    internal inline fun guarded(block: () -> RenderResult): RenderResult = try {
        block()
    } catch (e: OutOfMemoryError) {
        RenderPipeline.clearCache()
        RenderResult.Failed(listOf(outOfMemory()))
    }

    /** `MF9001` for a render that ran out of memory. */
    internal fun outOfMemory(): Diagnostic =
        Diagnostic(DiagnosticCode.INTERNAL_ERROR, Severity.ERROR, "Internal error in merfolk: out of memory", SourceRange(0, 0, 1, 1, 1, 1))

    internal fun key(
        request: StreamRequest,
        measurer: TextMeasurer,
        style: MermaidStyle,
        target: MermaidLayoutTarget = MermaidLayoutTarget.AS_AUTHORED,
        prior: AdaptationDecision? = null,
    ): RenderKey {
        val model = request.model
        val direction = model?.direction
        // The core says which diagrams may turn (FlipPolicy), so the prior reaches exactly those.
        val canFlip = model != null && FlipPolicy.canFlip(model)
        val priorFlipped = target.adaptive && canFlip && prior != null && prior.flipped
        val keyTarget = if (request.model is GanttModel) target else target.withoutClock()
        return RenderKey(
            request.source, direction, measurer.fingerprint, style.fontSize, keyTarget, priorFlipped, priorFlipped && !request.isComplete,
            SourceFilter.of(style.sourceStyles, style.minFontSize),
        )
    }

    /**
     * The planner's prior decision for [request]: the one the diagram in [current] was planned with
     * an answer to, when it is from the same stream (a resize, or more of the same streaming text).
     * A new source starts with none, so a recycled list row never inherits another diagram's.
     */
    internal fun prior(request: MermaidRequest, current: MermaidState): AdaptationDecision? {
        val shown = shownDiagram(current) ?: return null
        return if (shown.stream == request.stream && request.stream != 0L) shown.decision else null
    }

    /** The diagram [state] shows: the ready one, or the last good one behind an error. */
    private fun shownDiagram(state: MermaidState): MermaidDiagram? = when (state) {
        is MermaidState.Ready -> state.diagram
        is MermaidState.Failed -> state.lastGood
        is MermaidState.Placeholder -> null
    }

    /** The diagram [current] shows, when it is [lineage]'s: only that one may stay behind an error. */
    private fun lastGood(current: MermaidState, lineage: Long): MermaidDiagram? =
        shownDiagram(current)?.takeIf { it.lineage == lineage }

    /** True when what [current] shows (if anything) is [lineage]'s. */
    private fun sameContent(current: MermaidState, lineage: Long): Boolean {
        val shown = shownDiagram(current) ?: return true
        return shown.lineage == lineage
    }

    /**
     * Folds a result into the state after [current]. Errors are held back while streaming. The last
     * good diagram is kept behind an error only when it is [lineage]'s: another stream's (a reused
     * list row's previous message) is never shown for this one.
     */
    internal fun next(result: RenderResult, isComplete: Boolean, current: MermaidState, lineage: Long = 0L): MermaidState {
        val lastGood = lastGood(current, lineage)
        return when (result) {
            is RenderResult.Empty -> MermaidState.Placeholder(result.estimate)
            is RenderResult.Ready -> MermaidState.Ready(result.diagram)
            is RenderResult.Failed -> when {
                isComplete -> MermaidState.Failed(result.diagnostics, lastGood)
                sameContent(current, lineage) -> current
                else -> MermaidState.Placeholder()
            }
            RenderResult.Cancelled -> if (sameContent(current, lineage)) current else MermaidState.Placeholder()
        }
    }
}
