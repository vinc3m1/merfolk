package com.makeramen.merfolk.android

import android.app.Activity
import android.os.Looper
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.MermaidZoom
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * `MermaidPrefetch` (list defaults design, section 3): a prefetched diagram is ready on its view's
 * first frame with no render, only for the key the view uses; a cancelled one caches nothing; and
 * prefetches run below the views' renders, so a view's render given after 20 of them runs before
 * them. The iOS tests are swift/Tests/MerfolkUIKitTests/PrefetchTests.swift.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class PrefetchTest {
    private lateinit var activity: Activity
    private lateinit var root: FrameLayout
    private val looper get() = shadowOf(Looper.getMainLooper())

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        root = FrameLayout(activity)
        activity.setContentView(root)
        looper.idle()
    }

    @After
    fun tearDown() {
        RenderFaults.inject = null
    }

    /** The content width (dp) a view as wide as the activity plans for. */
    private val widthDp: Double get() = root.width / activity.resources.displayMetrics.density.toDouble()

    private fun unique(nodes: Int = 3): String {
        val sb = StringBuilder("flowchart TD\n")
        for (i in 0 until nodes - 1) sb.append("  n$i[Step $i] --> n${i + 1}[Step ${i + 1}]\n")
        return sb.append("%% ").append(UUID.randomUUID()).append('\n').toString()
    }

    /** Runs the main looper (and lets the background renders run) until [condition], up to 20 s. */
    private fun idleUntil(what: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + 20_000_000_000L
        while (!condition() && System.nanoTime() < deadline) {
            looper.idleFor(Duration.ofMillis(5))
            Thread.sleep(5)
        }
        looper.idle()
        assertTrue("timed out waiting for $what", condition())
    }

    /**
     * A view as wide as the activity, given [source], after its first frame (one measure and layout).
     * Its render is held on its worker until the frame is laid out: a parse or layout that finishes
     * before the main thread waits for it goes on on the spot (kotlinx's withContext does not dispatch
     * a result that is already there), so on a busy machine the diagram landed inside the first frame,
     * and a parse done before the view knew its width made the measure start a second render (CI run
     * 46463361057). Prefetches held by [holdPrefetches] stay held.
     */
    private fun firstFrame(source: String, style: MermaidStyle = MermaidStyle()): MermaidView {
        val gate = CountDownLatch(1)
        val prefetches = RenderFaults.inject
        RenderFaults.inject = { stage ->
            val aView = Thread.currentThread().name != MermaidPrefetch.THREAD_NAME
            if (aView && (stage == RenderFaults.PARSE || stage == RenderFaults.LAYOUT)) gate.await(20, TimeUnit.SECONDS)
            prefetches?.invoke(stage)
        }
        val view = MermaidView(activity)
        try {
            view.style = style
            root.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            view.setSource(source)
            root.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(root.width, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(root.height, android.view.View.MeasureSpec.EXACTLY),
            )
            root.layout(root.left, root.top, root.right, root.bottom)
        } finally {
            RenderFaults.inject = prefetches
            gate.countDown()
        }
        return view
    }

    @Test
    fun aPrefetchedDiagramIsReadyOnItsViewsFirstFrameWithNoRender() {
        val source = unique()
        assertTrue("prefetched", MermaidPrefetch.start(activity, source, widthDp).await(20_000))
        val builds = MermaidDebug.sceneBuilds
        val view = firstFrame(source)
        assertTrue("ready on the first frame: ${view.state}", view.state is MermaidState.Ready)
        assertEquals("no render", 0, view.renderCount)
        assertEquals("no layout", builds, MermaidDebug.sceneBuilds)
        assertTrue(view.height > 0)
    }

    @Test
    fun prefetchedRowsOfARecyclerViewAreReadyOnTheListsFirstFrame() {
        val sources = List(4) { unique(2 + it) }
        val prefetches = sources.map { MermaidPrefetch.start(activity, it, widthDp) }
        assertTrue(prefetches.all { it.await(20_000) })
        val views = ArrayList<MermaidView>()
        val rv = RecyclerView(activity)
        rv.layoutManager = LinearLayoutManager(activity)
        rv.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount(): Int = sources.size

            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                val view = MermaidView(parent.context)
                view.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                views.add(view)
                return object : RecyclerView.ViewHolder(view) {}
            }

            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                (holder.itemView as MermaidView).setSource(sources[position])
            }
        }
        root.addView(rv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        rv.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(root.width, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(root.height, android.view.View.MeasureSpec.EXACTLY),
        )
        rv.layout(0, 0, root.width, root.height)
        assertEquals(sources.size, views.size)
        assertTrue("every row ready on the first frame: ${views.map { it.state }}", views.all { it.state is MermaidState.Ready })
        assertEquals(0, views.sumOf { it.renderCount })
    }

    @Test
    fun aPrefetchWithOtherSettingsThanTheViewsDoesNotWarmIt() {
        // The readable floor plans the adaptive layout: another one is another key.
        val floor = unique()
        assertTrue(MermaidPrefetch.start(activity, floor, widthDp, zoom = MermaidZoom.INLINE.withMinTextSize(13.0)).await(20_000))
        // So are another font size and another width class.
        val size = unique()
        assertTrue(MermaidPrefetch.start(activity, size, widthDp, MermaidStyle(fontSize = 16.0)).await(20_000))
        val narrow = unique()
        assertTrue(MermaidPrefetch.start(activity, narrow, 200.0).await(20_000))
        for (source in listOf(floor, size, narrow)) {
            val view = firstFrame(source)
            assertFalse("${view.state}", view.state is MermaidState.Ready)
            idleUntil("rendered") { view.state is MermaidState.Ready }
            assertEquals(1, view.renderCount)
        }
        // The view's own: the same settings, at any width in its class.
        val same = unique()
        assertTrue(MermaidPrefetch.start(activity, same, widthDp + 4.0, MermaidStyle(), MermaidZoom.INLINE).await(20_000))
        assertEquals(0, firstFrame(same).renderCount)
    }

    /** Holds every prefetch at its layout until [gate] opens; the views' renders go through. */
    private fun holdPrefetches(gate: CountDownLatch) {
        RenderFaults.inject = { stage ->
            if (stage == RenderFaults.LAYOUT && Thread.currentThread().name == MermaidPrefetch.THREAD_NAME) gate.await(30, TimeUnit.SECONDS)
        }
    }

    @Test
    fun aCancelledPrefetchNeverRunsAndCachesNothing() {
        val gate = CountDownLatch(1)
        holdPrefetches(gate)
        val held = MermaidPrefetch.start(activity, unique(), widthDp)
        val source = unique()
        val cancelled = MermaidPrefetch.start(activity, source, widthDp)
        cancelled.cancel()
        gate.countDown()
        assertTrue(held.await(20_000) && cancelled.await(20_000))
        assertFalse("it never started", cancelled.started)
        val view = firstFrame(source)
        assertFalse(view.state is MermaidState.Ready)
        idleUntil("rendered") { view.state is MermaidState.Ready }
        assertEquals(1, view.renderCount)
    }

    @Test
    fun aViewsRenderGivenAfterTwentyPrefetchesRunsBeforeThem() {
        val gate = CountDownLatch(1)
        holdPrefetches(gate)
        try {
            val prefetches = List(20) { MermaidPrefetch.start(activity, unique(2 + it % 4), widthDp) }
            // The first holds the prefetch thread; the others wait behind it.
            idleUntil("the first prefetch running") { prefetches[0].started }
            val view = firstFrame(unique(5))
            idleUntil("the view's diagram") { view.state is MermaidState.Ready }
            assertEquals(1, view.renderCount)
            val startedMeanwhile = prefetches.drop(1).count { it.started }
            assertEquals("prefetches 2 to 20 started before the view's render ended", 0, startedMeanwhile)
            gate.countDown()
            assertTrue(prefetches.all { it.await(20_000) })
            assertTrue(prefetches.all { it.started })
        } finally {
            gate.countDown()
        }
    }
}
