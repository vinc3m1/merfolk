package com.makeramen.merfolk.android

import com.makeramen.merfolk.core.Diagnostic
import com.makeramen.merfolk.core.FlowchartModel
import com.makeramen.merfolk.core.Merfolk
import com.makeramen.merfolk.core.Severity
import com.makeramen.merfolk.core.TextMeasurer
import com.makeramen.merfolk.core.Theme
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

/**
 * Debug counters for tests and the demo (native architecture doc, section 9: "light to dark switch
 * causes zero re-layouts"). Process-wide; every view and composable counts here.
 */
public object MermaidDebug {
    internal val sceneBuildCounter = AtomicInteger()
    internal val cacheHitCounter = AtomicInteger()
    internal val lastRenderNanosValue = AtomicLong()

    /** Measure + layout + scene runs so far: each one is a re-layout. */
    public val sceneBuilds: Int get() = sceneBuildCounter.get()

    /** Renders answered from the scene cache with no layout. */
    public val cacheHits: Int get() = cacheHitCounter.get()

    /** Wall time of the most recent parse + measure + layout + scene, in nanoseconds. */
    public val lastRenderNanos: Long get() = lastRenderNanosValue.get()
}

/** One render's inputs. Equal keys give the same diagram, so this is also the scene cache key. */
internal data class RenderKey(val source: String, val fingerprint: String, val fontSize: Double)

/** The outcome of one render, before a view folds in its last good diagram. */
internal sealed class RenderResult {
    object Empty : RenderResult()
    class Ready(val diagram: MermaidDiagram) : RenderResult()
    class Failed(val diagnostics: List<Diagnostic>) : RenderResult()
}

/**
 * Parse, measure, layout and scene for one source: stages 2 to 5, on the caller's (background)
 * thread. [checkCancelled] runs between stages and throws to stop.
 */
internal object RenderPipeline {
    /** One shared core instance with the default limits. */
    val merfolk: Merfolk = Merfolk()

    /** Process-wide scene cache (section 9), by count. Failed renders are never cached. */
    private val cache = SceneCache(64)

    fun peek(key: RenderKey): MermaidDiagram? {
        val hit = cache[key] ?: return null
        MermaidDebug.cacheHitCounter.incrementAndGet()
        return hit
    }

    fun render(key: RenderKey, measurer: TextMeasurer, theme: Theme, checkCancelled: () -> Unit): RenderResult {
        peek(key)?.let { return RenderResult.Ready(it) }
        if (key.source.isBlank()) return RenderResult.Empty
        val started = System.nanoTime()
        val parsed = merfolk.parse(key.source)
        val model = parsed.model
        // Lenient parsing turns bad statements into warnings; an error left over (not a flowchart, a
        // limit) means the model is missing or cut short, so it is not drawn.
        if (model == null || parsed.hasErrors) return RenderResult.Failed(parsed.diagnostics)
        if (model is FlowchartModel && model.nodes.isEmpty()) {
            // A header only: nothing to draw yet. Every statement skipped: say why (held back while
            // streaming, where a broken tail is normal).
            return if (parsed.diagnostics.isEmpty()) RenderResult.Empty else RenderResult.Failed(parsed.diagnostics)
        }
        checkCancelled()
        MermaidDebug.sceneBuildCounter.incrementAndGet()
        val result = merfolk.scene(model, measurer, theme)
        val scene = result.scene ?: return RenderResult.Failed(parsed.diagnostics + result.diagnostics)
        MermaidDebug.lastRenderNanosValue.set(System.nanoTime() - started)
        checkCancelled()
        val warnings = parsed.diagnostics.filter { it.severity != Severity.ERROR } + result.diagnostics
        val diagram = MermaidDiagram(scene, warnings)
        cache[key] = diagram
        return RenderResult.Ready(diagram)
    }

    /**
     * A cheap height guess (dp) before the first render, so list rows do not jump: about one rank
     * per statement line, capped. The core does not offer `estimatedSize` yet.
     */
    fun estimatedHeight(source: String): Double {
        if (source.isBlank()) return 0.0
        var statements = 0
        for (line in source.lineSequence()) {
            val t = line.trim()
            if (t.isNotEmpty() && !t.startsWith("%%")) statements++
        }
        statements -= 1 // the header
        if (statements <= 0) return 0.0
        val guess = 40.0 + 70.0 * statements
        return if (guess > 480.0) 480.0 else guess
    }
}

/** A small thread-safe LRU, by count. Plain Kotlin so the pipeline runs in JVM unit tests. */
internal class SceneCache(private val capacity: Int) {
    private val map = object : LinkedHashMap<RenderKey, MermaidDiagram>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<RenderKey, MermaidDiagram>?): Boolean = size > capacity
    }

    @Synchronized
    operator fun get(key: RenderKey): MermaidDiagram? = map[key]

    @Synchronized
    operator fun set(key: RenderKey, value: MermaidDiagram) {
        map[key] = value
    }

    @Synchronized
    fun clear() {
        map.clear()
    }
}

/**
 * The render step shared by [MermaidView] and the Compose `Mermaid()`: a synchronous cache peek,
 * a cancellable background render, and the rule that turns a result into the next [MermaidState].
 */
public object MermaidRendering {
    /**
     * The next state if it is known without rendering: a placeholder for a blank source, or a
     * cached diagram (so a diagram seen before draws on its first frame). Null when a render is needed.
     */
    @JvmStatic
    public fun peek(source: String, measurer: StaticLayoutTextMeasurer, style: MermaidStyle, current: MermaidState): MermaidState? {
        if (source.isBlank()) return MermaidState.Placeholder(0.0)
        val hit = RenderPipeline.peek(key(source, measurer, style)) ?: return null
        return next(RenderResult.Ready(hit), true, current)
    }

    /** The state to show while the first render of [source] runs. */
    @JvmStatic
    public fun pending(source: String, current: MermaidState): MermaidState =
        if (current is MermaidState.Placeholder) MermaidState.Placeholder(RenderPipeline.estimatedHeight(source)) else current

    /**
     * Parses, measures, lays out and builds the scene on [Dispatchers.Default], then returns the
     * state that follows [current]. Cancelling the caller stops the work between stages.
     */
    public suspend fun render(
        source: String,
        isComplete: Boolean,
        measurer: StaticLayoutTextMeasurer,
        style: MermaidStyle,
        current: MermaidState,
    ): MermaidState {
        val key = key(source, measurer, style)
        val theme = style.theme()
        val result = withContext(Dispatchers.Default) {
            val worker = this
            RenderPipeline.render(key, measurer, theme) { worker.ensureActive() }
        }
        return next(result, isComplete, current)
    }

    internal fun key(source: String, measurer: TextMeasurer, style: MermaidStyle): RenderKey =
        RenderKey(source, measurer.fingerprint, style.fontSize)

    /** Folds a result into the state after [current]. Errors are held back while streaming. */
    internal fun next(result: RenderResult, isComplete: Boolean, current: MermaidState): MermaidState {
        val lastGood = when (current) {
            is MermaidState.Ready -> current.diagram
            is MermaidState.Failed -> current.lastGood
            is MermaidState.Placeholder -> null
        }
        return when (result) {
            RenderResult.Empty -> MermaidState.Placeholder(0.0)
            is RenderResult.Ready -> MermaidState.Ready(result.diagram)
            is RenderResult.Failed -> if (isComplete) MermaidState.Failed(result.diagnostics, lastGood) else current
        }
    }
}
