package com.makeramen.merfolk.android

import android.app.Activity
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.prefetchForTest
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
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
 * MermaidView rows in a RecyclerView (wrap_content height) whose diagram, or whose placeholder's
 * estimate, changes while the row's view is not in the list: in the view cache after scrolling
 * off, prefetched (bound, never attached), in the recycled pool, or pushed off screen as the rows
 * above grow. Shown again, every row is as tall as its diagram and no row overlaps the next.
 *
 * The iOS list kept such a row's old height (SwiftUI's List does not measure a row again when its
 * size changed while its cell was hidden; swift/Tests/MerfolkUIKitTests/RowHeightTests.swift).
 * Android has no such gap, twice over: a view's requestLayout while detached keeps its force-layout
 * flag, which the layout manager checks (`shouldMeasureChild`: `isLayoutRequested`); and a view
 * from the view cache or the pool comes back through `ViewGroup.addView`, which sets its layout
 * params and so requests its layout again whatever happened while it was away (with MermaidView's
 * own requestLayout skipped while detached, these tests still pass). A render can only land while
 * the view is attached (its scope is the window's), and its requestLayout reaches the list (with
 * none at all, they fail). These tests guard that.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class RowHeightTest {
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

    /** The gates [holdRenders] made, opened after each test so no render stays held. */
    private val gates = ArrayList<CountDownLatch>()

    @After
    fun tearDown() {
        RenderFaults.inject = null
        gates.forEach { it.countDown() }
    }

    /**
     * Holds every render's parse and layout on its worker until the returned latch is counted down.
     * A parse or layout that finishes before the main thread waits for it goes on on the spot
     * (kotlinx's withContext does not dispatch a result that is already there), so on a busy machine
     * a diagram can land inside setSource or a view's first measure (CI run 46447316768: Ready right
     * after setSource), and a parse done before the view knows its width makes the measure start a
     * second render. The tests that need the diagram not to land yet hold it.
     */
    private fun holdRenders(): CountDownLatch {
        val gate = CountDownLatch(1)
        gates.add(gate)
        RenderFaults.inject = { stage ->
            if (stage == RenderFaults.PARSE || stage == RenderFaults.LAYOUT) gate.await(20, TimeUnit.SECONDS)
        }
        return gate
    }

    /** A flowchart of [nodes] boxes one under the other: taller with more. New to the caches. */
    private fun chain(nodes: Int): String {
        val sb = StringBuilder("flowchart TD\n")
        if (nodes == 1) sb.append("  n0[Step 0]\n")
        for (i in 0 until nodes - 1) sb.append("  n$i[Step $i] --> n${i + 1}[Step ${i + 1}]\n")
        return sb.append("%% ").append(UUID.randomUUID()).append('\n').toString()
    }

    /** The list's rows: a source per position; the view bound to each position, and how often each was bound. */
    private inner class Rows(val sources: MutableList<String>) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        val views = HashMap<Int, MermaidView>()
        val binds = HashMap<Int, Int>()

        override fun getItemCount(): Int = sources.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val view = MermaidView(parent.context)
            view.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            return object : RecyclerView.ViewHolder(view) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val view = holder.itemView as MermaidView
            views.entries.removeAll { it.value === view }
            views[position] = view
            binds[position] = (binds[position] ?: 0) + 1
            view.setSource(sources[position])
        }

        /** A host streaming into the row's view directly (no rebind), wherever the view is. */
        fun update(position: Int, source: String) {
            sources[position] = source
            views[position]!!.setSource(source)
        }
    }

    private fun list(sources: List<String>): Pair<RecyclerView, Rows> {
        val rows = Rows(sources.toMutableList())
        val rv = RecyclerView(activity)
        rv.layoutManager = LinearLayoutManager(activity)
        rv.adapter = rows
        root.addView(rv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        settle(rv)
        return rv to rows
    }

    /**
     * [count] rows of one short diagram laid out before, so each row is drawn when bound and the
     * first layout attaches only the rows on screen, each laid out once at its final height.
     */
    private fun steadyList(count: Int): Pair<RecyclerView, Rows> {
        val row = chain(2)
        warm(row)
        return list(List(count) { row })
    }

    /**
     * Runs the main looper (and lets the background renders run) until [condition], up to 20 s; a
     * timeout says what [state] is then.
     */
    private fun idleUntil(what: String, state: () -> String = { "" }, condition: () -> Boolean) {
        val deadline = System.nanoTime() + 20_000_000_000L
        while (!condition() && System.nanoTime() < deadline) {
            looper.idleFor(Duration.ofMillis(5))
            Thread.sleep(5)
        }
        looper.idle()
        assertTrue("timed out waiting for $what ${state()}", condition())
    }

    private fun shown(rv: RecyclerView): List<MermaidView> = (0 until rv.childCount).map { rv.getChildAt(it) as MermaidView }.sortedBy { it.top }

    /**
     * Every row on screen has its diagram and the list has laid them out. While a row's render is in
     * flight the main looper runs what is due with its clock standing still, so how slow the machine
     * is never moves the test's time (the drawing timer, the list's frames); with none in flight, a
     * frame's time passes for the list's layout. A timeout says what each row's render is doing.
     */
    private fun settle(rv: RecyclerView) {
        val state = {
            "(list layout requested: ${rv.isLayoutRequested}; rows: " + shown(rv).joinToString { row ->
                "${rv.getChildAdapterPosition(row)} ${row.state}, layout requested ${row.isLayoutRequested}, " +
                    "renders ${row.renderCount}, in flight ${row.isRenderInFlight}"
            } + ")"
        }
        val done = {
            val rows = shown(rv)
            rows.isNotEmpty() && rows.all { it.state is MermaidState.Ready } && !rv.isLayoutRequested && rows.none { it.isLayoutRequested }
        }
        val deadline = System.nanoTime() + 20_000_000_000L
        while (!done() && System.nanoTime() < deadline) {
            if (shown(rv).any { it.isRenderInFlight }) {
                looper.idle()
                Thread.sleep(2)
            } else {
                looper.idleFor(Duration.ofMillis(16))
            }
        }
        looper.idle()
        assertTrue("timed out waiting for the rows on screen are drawn and laid out ${state()}", done())
    }

    /** The height (px) [view] asks for with its diagram, at its width: what a fresh measure gives. */
    private fun diagramHeight(view: MermaidView): Int {
        val d = view.diagram ?: error("no diagram: ${view.state}")
        val size = DiagramFit.desiredSize(d.width, d.height, view.resources.displayMetrics.density, view.width - view.paddingLeft - view.paddingRight, view.zoom.initialFloor(view.style.fontSize))
        return size[1] + view.paddingTop + view.paddingBottom
    }

    /** Each row on screen is as tall as its diagram, and each starts where the one above ends. */
    private fun assertRowsFit(rv: RecyclerView, at: String) {
        val rows = shown(rv)
        assertTrue(rows.isNotEmpty())
        for ((i, row) in rows.withIndex()) {
            val position = rv.getChildAdapterPosition(row)
            assertEquals("$at: row $position is as tall as its diagram", diagramHeight(row), row.height)
            assertEquals("$at: row $position is as tall as it measured", row.measuredHeight, row.height)
            if (i > 0) assertEquals("$at: row $position starts where row ${rv.getChildAdapterPosition(rows[i - 1])} ends", rows[i - 1].bottom, row.top)
        }
    }

    /** A finger drag of [dy] px, a step a frame, the list laid out after each. */
    private fun drag(rv: RecyclerView, dy: Int, step: Int = 60) {
        var left = dy
        while (left != 0) {
            val d = if (left > 0) minOf(step, left) else maxOf(-step, left)
            rv.scrollBy(0, d)
            left -= d
            looper.idleFor(Duration.ofMillis(16))
        }
        settle(rv)
    }

    /** Lays [source] out in a view as wide as the list's rows, so the caches hold its diagram for that width. */
    private fun warm(source: String): MermaidDiagram {
        val probe = MermaidView(activity)
        root.addView(probe, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        probe.setSource(source)
        idleUntil("the probe's diagram") { probe.state is MermaidState.Ready && probe.height > 0 }
        root.removeView(probe)
        looper.idle()
        return probe.diagram!!
    }

    @Test
    fun aDiagramThatArrivesWhileItsRowIsInTheViewCacheGetsItsHeightWhenShown() {
        val (rv, rows) = steadyList(12)
        val lm = rv.layoutManager as LinearLayoutManager
        drag(rv, 1400)
        val first = lm.findFirstVisibleItemPosition()
        assertTrue("scrolled past some rows: $first", first >= 3)
        // The row just scrolled off is in the view cache: detached, still bound to its position.
        val cached = first - 1
        val view = rows.views[cached]!!
        assertFalse(view.isAttachedToWindow)
        val oldHeight = view.height
        val binds = rows.binds[cached]
        // Its diagram arrives (a source laid out before: on the spot, while the row is hidden), much taller.
        val tall = chain(6)
        warm(tall)
        rows.update(cached, tall)
        assertTrue("${view.state}", view.state is MermaidState.Ready)
        assertFalse("changed while hidden", view.isAttachedToWindow)
        assertNotEquals("a new height", oldHeight, diagramHeight(view))
        assertTrue("the hidden view asks to be measured again", view.isLayoutRequested)
        // Scrolled back: the same view from the cache, not bound again, as tall as its new diagram.
        drag(rv, -1400)
        assertSame(view, rows.views[cached])
        assertEquals("from the cache, not bound again", binds, rows.binds[cached])
        assertTrue(view.isAttachedToWindow)
        assertRowsFit(rv, "back at the top")
    }

    @Test
    fun aDiagramThatArrivesWhileItsRowIsPrefetchedGetsItsHeightWhenShown() {
        val (rv, rows) = steadyList(24)
        val lm = rv.layoutManager as LinearLayoutManager
        // Past the view cache's two, so the recycled pool holds views laid out before at this width.
        drag(rv, 1400)
        // The row below the screen, prefetched as GapWorker does: a pooled view bound to it, never
        // attached, kept in the view cache.
        val next = lm.findLastVisibleItemPosition() + 1
        assertEquals(null, rows.binds[next])
        assertNotNull(rv.prefetchForTest(next))
        val view = rows.views[next]!!
        assertFalse(view.isAttachedToWindow)
        assertTrue("a pooled view, laid out before", view.width > 0)
        val binds = rows.binds[next]
        assertEquals(1, binds)
        // Its diagram arrives while it waits there; then it scrolls into view.
        val tall = chain(5)
        warm(tall)
        rows.update(next, tall)
        assertTrue("${view.state}", view.state is MermaidState.Ready)
        assertFalse(view.isAttachedToWindow)
        drag(rv, view.resources.displayMetrics.heightPixels / 2)
        assertTrue("scrolled into view", view.isAttachedToWindow)
        assertSame(view, rows.views[next])
        assertEquals("the prefetched view, not bound again", binds, rows.binds[next])
        assertRowsFit(rv, "with the prefetched row on screen")
    }

    @Test
    fun aRowRecycledAndReboundWithADiagramSeenBeforeGetsItsHeight() {
        val (rv, rows) = steadyList(16)
        val lm = rv.layoutManager as LinearLayoutManager
        drag(rv, 2400)
        assertTrue(lm.findFirstVisibleItemPosition() >= 5)
        // Row 0 is in the recycled pool (past the view cache's two): a taller diagram, seen before, is
        // its source now; the list rebinds it on the way back.
        val tall = chain(6)
        warm(tall)
        rows.sources[0] = tall
        drag(rv, -2400)
        assertEquals(0, lm.findFirstVisibleItemPosition())
        assertRowsFit(rv, "back at the top")
    }

    @Test
    fun aRowWhoseSourceChangesWhileHiddenIsDrawnAndMeasuredOnceShown() {
        val (rv, rows) = steadyList(12)
        val lm = rv.layoutManager as LinearLayoutManager
        drag(rv, 1400)
        val cached = lm.findFirstVisibleItemPosition() - 1
        val view = rows.views[cached]!!
        assertFalse(view.isAttachedToWindow)
        // New to the caches: nothing renders while the view is out of its window (a placeholder now);
        // it renders once back, placeholder estimate first, and the list lays it out again each time.
        rows.update(cached, chain(5))
        assertTrue("${view.state}", view.state is MermaidState.Placeholder)
        drag(rv, -1400)
        assertTrue(view.isAttachedToWindow)
        assertRowsFit(rv, "back at the top")
    }

    @Test
    fun rowsPushedOffScreenByTheRowsAboveGrowingFitTheirDiagramsWhenScrolledBack() {
        // Placeholders first, each of a different height; as the diagrams arrive the rows above grow
        // and push the lower ones off screen, some with their render still in flight.
        val (rv, _) = list(List(16) { chain(1 + (it * 3) % 5) })
        assertRowsFit(rv, "first screen")
        val total = 6000
        var moved = 0
        while (moved < total) {
            drag(rv, 400)
            moved += 400
            assertRowsFit(rv, "down $moved")
        }
        while (moved > 0) {
            drag(rv, -400)
            moved -= 400
            assertRowsFit(rv, "up at $moved")
        }
    }

    /**
     * [count] chat messages' diagrams, each new to the caches: flowcharts, sequence diagrams, pie
     * charts, class and state diagrams of a few statements each, in turn.
     */
    private fun history(count: Int): List<String> = List(count) { i ->
        val id = "%% ${UUID.randomUUID()}\n"
        when (i % 5) {
            0 -> chain(2 + i % 4)
            1 -> "sequenceDiagram\n  Alice->>Bob: Hello $i\n  Bob-->>Alice: Hi\n  Alice->>Bob: Bye\n$id"
            2 -> "pie title Pets $i\n  \"Dogs\" : 386\n  \"Cats\" : 85\n  \"Rats\" : 15\n$id"
            3 -> "classDiagram\n  Animal <|-- Duck\n  Animal : +int age\n  Duck : +swim()\n$id"
            else -> "stateDiagram-v2\n  [*] --> Still\n  Still --> Moving\n  Moving --> [*]\n$id"
        }
    }

    @Test
    fun aFreshHistoryBindsOnlyTheRowsThatFitOnItsFirstFrame() {
        // A chat opened on 50 messages with diagrams, none of them seen before: the first frame is
        // laid out before any parse is done, so the rows have only their placeholders' heights. With
        // 0-tall placeholders the list bound all 50 and started 50 renders (the API review by use
        // case, section 1.3); with the height guessed from the text, only the rows that fit. The
        // renders are held until that frame is laid out, so none comes back on the spot (see
        // holdRenders) and makes a row's measure start a second one.
        val held = holdRenders()
        val rows = Rows(history(50).toMutableList())
        val rv = RecyclerView(activity)
        rv.layoutManager = LinearLayoutManager(activity)
        rv.adapter = rows
        root.addView(rv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // The first frame, on this turn of the main thread: no render has come back yet.
        rv.measure(View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY))
        rv.layout(0, 0, root.width, root.height)
        val bound = rows.binds.size
        val started = rows.views.values.sumOf { it.renderCount }
        val heights = shown(rv).map { (it.height / it.resources.displayMetrics.density).toInt() }
        println("RecyclerView, first frame of 50 messages: $bound rows bound, $started renders started, placeholder heights (dp) $heights")
        assertTrue("every row has a height on the first frame: $heights", heights.all { it > 0 })
        assertTrue("only the rows that fit are bound: $bound", bound <= 10)
        assertEquals("a render for each row bound, and only those", bound, started)
        // The diagrams then arrive, and the rows on screen fit them.
        held.countDown()
        settle(rv)
        assertRowsFit(rv, "once drawn")
    }

    /**
     * A parent that never keeps a layout request of its own and measures a child again only when a
     * request reaches it, as Compose's AndroidViewsHandler does for the AndroidViews of a composition.
     */
    private class ComposeLikeContainer(context: android.content.Context) : FrameLayout(context) {
        var requests = 0

        override fun requestLayout() {
            requests++
        }
    }

    @Test
    fun aDiagramThatArrivesWhileItsParentWaitsForALayoutReachesTheFirstParentWithNone() {
        // A LazyColumn item with an AndroidView: the AndroidView (the holder) measured ahead of time
        // and not placed yet (a prefetch), so its layout is pending; the composition's container is not.
        val container = ComposeLikeContainer(activity)
        root.addView(container, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val holder = FrameLayout(activity)
        container.addView(holder, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val view = MermaidView(activity)
        holder.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        looper.idle()
        assertTrue(holder.isLaidOut)
        // Its render held until the holder waits for its layout, so the diagram cannot land first.
        val held = holdRenders()
        view.setSource(chain(5))
        assertTrue("${view.state}", view.state is MermaidState.Placeholder)
        // The item bound (a layout request) and measured, not laid out.
        holder.requestLayout()
        val width = View.MeasureSpec.makeMeasureSpec(container.width, View.MeasureSpec.EXACTLY)
        holder.measure(width, View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        assertTrue("the holder waits for its layout", holder.isLayoutRequested)
        assertFalse(container.isLayoutRequested)
        val before = container.requests
        // The render lands: the view's request stops at the holder, so it must be sent on from there.
        held.countDown()
        idleUntil("the diagram") { view.state is MermaidState.Ready }
        assertTrue("the container heard of the new size (${container.requests - before} requests)", container.requests > before)
    }
}
