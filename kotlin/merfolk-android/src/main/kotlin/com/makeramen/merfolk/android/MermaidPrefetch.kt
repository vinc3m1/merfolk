package com.makeramen.merfolk.android

import android.content.Context
import android.os.Process
import com.makeramen.merfolk.core.MerfolkInternal
import com.makeramen.merfolk.core.MermaidOptions
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.MermaidZoom
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * A diagram laid out ahead of its list row, below the rows on screen (list defaults design, section
 * 3): [start] puts [source]'s parse and scene in the views' caches under exactly the key a
 * `MermaidView` or `Mermaid()` with the same settings at that width will look for, so the row shows
 * the diagram on its first frame with no render. Call it where a list knows what is coming (a
 * `RecyclerView` scroll listener, a `LazyColumn`'s state, a history that has just loaded) with the
 * settings the rows' views are given.
 *
 * Prefetches run one at a time, in the order they were started, on a thread of their own at
 * background priority, so they never take a thread a view's render would use (views render on
 * `Dispatchers.Default` as soon as they ask) and the scheduler favours the views' renders. Each has a
 * view's limits for its own work: [MermaidConfiguration.workBudget] and the backstop. A source
 * already cached costs a lookup; a failure, a stopped or a cancelled prefetch caches nothing (but a
 * render over the work budget, which the row would fail the same way) and is not reported (the row
 * renders it as usual). The scene cache holds 64 diagrams, least recently
 * used out first: prefetch what is about to show, not a whole history.
 */
public class MermaidPrefetch private constructor(
    private val source: String,
    private val measurer: StaticLayoutTextMeasurer,
    private val style: MermaidStyle,
    private val target: MermaidLayoutTarget,
) {
    private val cancelled = AtomicBoolean(false)
    private val done = CountDownLatch(1)

    /** True once its work started on the prefetch thread (it was not cancelled first). For tests. */
    @Volatile
    internal var started: Boolean = false
        private set

    /**
     * Stops it: one that has not started never runs; one running stops at the core's next check.
     * Nothing of it is cached. Any thread; again, or after it finished, it does nothing.
     */
    public fun cancel() {
        cancelled.set(true)
    }

    /**
     * Waits up to [millis] for it to finish (done, failed, stopped or skipped): true if it did. For
     * merfolk's own tests (internal tier); never on the main thread.
     */
    @MerfolkInternal
    public fun await(millis: Long): Boolean = done.await(millis, TimeUnit.MILLISECONDS)

    private fun run() {
        try {
            if (cancelled.get()) return
            started = true
            STARTED.incrementAndGet()
            HeadlessRender.prefetch(source, measurer, style, target, RenderControl(RenderLimits.DEFAULT) { cancelled.get() })
        } catch (e: OutOfMemoryError) {
            // As a view's render: the caches go, and the app goes on.
            RenderPipeline.clearCache()
        } finally {
            done.countDown()
        }
    }

    public companion object {
        /**
         * Lays [source] out into the views' caches, below the visible renders, for a view [widthDp] dp
         * wide (its content width: its width less its padding) with [style], [zoom] and [options], in
         * [context]'s density, font scale and locale: pass what the row's view is given, or the default
         * it has. The key is the one the view computes: the measurer, the font size, and the layout
         * target `options.target(widthDp, zoom.minTextSize)`, so any width in the row's width class
         * matches. Returns at once; any thread.
         */
        @JvmStatic
        @JvmOverloads
        public fun start(
            context: Context,
            source: String,
            widthDp: Double,
            style: MermaidStyle = MermaidStyle(),
            zoom: MermaidZoom = MermaidZoom.INLINE,
            options: MermaidOptions = MermaidOptions(),
        ): MermaidPrefetch {
            val measurer = StaticLayoutTextMeasurer.create(context, style.font)
            val prefetch = MermaidPrefetch(source, measurer, style, options.target(widthDp, zoom.minTextSize))
            LANE.execute(prefetch::run)
            return prefetch
        }

        /** Prefetches started so far, process-wide. For tests. */
        internal val STARTED = AtomicInteger()

        /**
         * The prefetch thread: one, at background priority, let go after 10 seconds with nothing to do,
         * taking prefetches in the order they were started.
         */
        private val LANE = ThreadPoolExecutor(1, 1, 10L, TimeUnit.SECONDS, LinkedBlockingQueue()) { work ->
            Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                work.run()
            }, THREAD_NAME).apply { isDaemon = true }
        }.apply { allowCoreThreadTimeOut(true) }

        /** The prefetch thread's name. */
        internal const val THREAD_NAME: String = "merfolk-prefetch"
    }
}
