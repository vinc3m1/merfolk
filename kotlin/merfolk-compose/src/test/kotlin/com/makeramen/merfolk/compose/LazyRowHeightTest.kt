// PrefetchScheduler is deprecated for apps (LazyLayout picks its own); on Robolectric its own does nothing.
@file:Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")

package com.makeramen.merfolk.compose

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListPrefetchScope
import androidx.compose.foundation.lazy.LazyListPrefetchStrategy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.layout.LazyLayoutPrefetchState
import androidx.compose.foundation.lazy.layout.NestedPrefetchScope
import androidx.compose.foundation.lazy.layout.PrefetchRequestScope
import androidx.compose.foundation.lazy.layout.PrefetchScheduler
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.makeramen.merfolk.android.DiagramFit
import com.makeramen.merfolk.android.MermaidDebug
import com.makeramen.merfolk.android.MermaidPrefetch
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.MermaidZoom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.UUID

/**
 * `Mermaid()` items in a LazyColumn whose diagram arrives while the item is composed and measured
 * but not placed (prefetched, ahead of the scroll or just behind it), or after it scrolled out.
 * Placed again, every item is as tall as its diagram and starts where the one above ends.
 *
 * The iOS list kept such a row's old height (swift/Tests/MerfolkUIKitTests/RowHeightTests.swift).
 * Compose has no such gap: the diagram arrives as a snapshot state read in the item's composition,
 * whose change recomposes it and invalidates its measurement, so the lazy list measures it again
 * before it places it. These tests guard that.
 *
 * Robolectric's default prefetch scheduler does nothing, so the list here prefetches with its own
 * strategy and scheduler: the rows just past each edge of the screen (a row that leaves the screen
 * is composed again from the caches), composed and measured on the main thread after each frame,
 * kept until they are on screen.
 */
@OptIn(ExperimentalFoundationApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class LazyRowHeightTest {
    @get:Rule
    val compose = createComposeRule()

    /** A flowchart of [nodes] boxes one under the other: taller with more. New to the caches. */
    private fun chain(nodes: Int): String {
        val sb = StringBuilder("flowchart TD\n")
        if (nodes == 1) sb.append("  n0[Step 0]\n")
        for (i in 0 until nodes - 1) sb.append("  n$i[Step $i] --> n${i + 1}[Step ${i + 1}]\n")
        return sb.append("%% ").append(UUID.randomUUID()).append('\n').toString()
    }

    /** Runs each prefetch request to the end on the main thread, after what is queued now (a frame's idle time). */
    private class MainThreadScheduler : PrefetchScheduler {
        private val main = Handler(Looper.getMainLooper())
        private val unlimited = object : PrefetchRequestScope {
            override fun availableTimeNanos(): Long = Long.MAX_VALUE
        }

        override fun schedulePrefetch(prefetchRequest: androidx.compose.foundation.lazy.layout.PrefetchRequest) {
            main.post {
                var rounds = 0
                do {
                    val more = with(prefetchRequest) { unlimited.execute() }
                } while (more && ++rounds < 100)
            }
        }
    }

    /**
     * Keeps the [ahead] rows below the screen and the [behind] rows above it composed and measured,
     * never placed, until they come on screen (their handle is used up then, and scheduled again
     * once they leave).
     */
    private class KeepNearRows(private val ahead: Int, private val behind: Int) : LazyListPrefetchStrategy {
        override val prefetchScheduler: PrefetchScheduler = MainThreadScheduler()
        private val handles = HashMap<Int, LazyLayoutPrefetchState.PrefetchHandle>()

        override fun LazyListPrefetchScope.onScroll(delta: Float, layoutInfo: LazyListLayoutInfo) = keep(this, layoutInfo)

        override fun LazyListPrefetchScope.onVisibleItemsUpdated(layoutInfo: LazyListLayoutInfo) = keep(this, layoutInfo)

        override fun NestedPrefetchScope.onNestedPrefetch(firstVisibleItemIndex: Int) = Unit

        private fun keep(scope: LazyListPrefetchScope, info: LazyListLayoutInfo) {
            val visible = info.visibleItemsInfo
            if (visible.isEmpty()) return
            val first = visible.first().index
            val last = visible.last().index
            // On screen: its prefetch is used (or not needed); it is kept again once it leaves.
            handles.keys.removeAll { it in first..last }
            val near = (first - behind until first) + (last + 1..last + ahead)
            for (i in near) if (i in 0 until info.totalItemsCount && i !in handles) handles[i] = scope.schedulePrefetch(i)
            // Far from the screen now: let it go.
            val far = handles.keys.filter { it !in near }
            for (i in far) handles.remove(i)?.cancel()
        }
    }

    /** What each row's Mermaid() reported last, and every height each row was measured at. */
    private val states = HashMap<Int, MermaidState>()
    private val measured = HashMap<Int, MutableList<Int>>()

    /** For each row whose diagram arrived while it was off screen: the height it was last measured at before. */
    private val arrivedOffScreen = HashMap<Int, Int?>()

    /**
     * A LazyColumn of [sources], with the default placeholder: its height is guessed from the text
     * until the parse, so the first frame composes only the rows that fit, not every row at no height.
     */
    private fun show(sources: List<String>, strategy: LazyListPrefetchStrategy?): LazyListState {
        val list = if (strategy != null) LazyListState(0, 0, strategy) else LazyListState()
        compose.setContent {
            LazyColumn(Modifier.fillMaxSize(), state = list) {
                items(sources.size) { i ->
                    Mermaid(
                        sources[i],
                        Modifier
                            .testTag("row$i")
                            .layout { m, c ->
                                val p = m.measure(c)
                                measured.getOrPut(i) { ArrayList() }.add(p.height)
                                layout(p.width, p.height) { p.place(0, 0) }
                            }
                            .fillMaxWidth(),
                        onStateChange = {
                            states[i] = it
                            if (it is MermaidState.Ready && list.layoutInfo.visibleItemsInfo.none { v -> v.index == i }) {
                                arrivedOffScreen[i] = measured[i]?.lastOrNull()
                            }
                        },
                    )
                }
            }
        }
        return list
    }

    /** The height (px) a ready row asks for: its diagram at the list's width, as Mermaid() measures it. */
    private fun diagramHeight(state: MermaidState, width: Int, density: Float): Int {
        val d = (state as MermaidState.Ready).diagram
        return DiagramFit.desiredSize(d.width, d.height, density, width, MermaidZoom().initialFloor(MermaidStyle().fontSize))[1]
    }

    /**
     * Lets renders and prefetches run (the main looper idle, so the prefetches posted to it run)
     * until every row on screen and every row kept near it is ready.
     */
    private fun settle(list: LazyListState, near: (LazyListLayoutInfo) -> List<Int>) {
        val deadline = System.nanoTime() + 20_000_000_000L
        var waiting: List<Int>
        while (true) {
            compose.waitForIdle()
            waiting = compose.runOnIdle {
                val info = list.layoutInfo
                (info.visibleItemsInfo.map { it.index } + near(info)).filter { states[it] !is MermaidState.Ready }
            }
            if (waiting.isEmpty() || System.nanoTime() > deadline) break
            compose.mainClock.advanceTimeByFrame()
            Thread.sleep(5)
        }
        assertTrue("rows still not ready: $waiting", waiting.isEmpty())
    }

    /** Each row on screen is as tall as its diagram (the lazy list's size for it and its node's), and starts where the one above ends. */
    private fun assertRowsFit(list: LazyListState, at: String) {
        compose.waitForIdle()
        val info = compose.runOnIdle { list.layoutInfo }
        val dpr = compose.runOnIdle { compose.density.density }
        val width = info.viewportSize.width
        val rows = info.visibleItemsInfo
        assertTrue(rows.isNotEmpty())
        for ((k, row) in rows.withIndex()) {
            val state = states[row.index]
            assertTrue("$at: row ${row.index} is ready: $state", state is MermaidState.Ready)
            val expected = diagramHeight(state!!, width, dpr)
            assertEquals("$at: row ${row.index} is as tall as its diagram (the list's size)", expected, row.size)
            // The node's own size, not its bounds (cut to the screen for a row partly off it).
            val node = compose.onNodeWithTag("row${row.index}").fetchSemanticsNode()
            assertEquals("$at: row ${row.index} is as tall as its diagram (its node)", expected, node.size.height)
            if (k > 0) assertEquals("$at: row ${row.index} starts where row ${rows[k - 1].index} ends", rows[k - 1].offset + rows[k - 1].size, row.offset)
        }
    }

    private fun scroll(list: LazyListState, px: Float, step: Float = 120f) {
        var left = px
        while (left != 0f) {
            val d = if (left > 0) minOf(step, left) else maxOf(-step, left)
            compose.runOnIdle { list.dispatchRawDelta(d) }
            left -= d
        }
        compose.waitForIdle()
    }

    @Test
    fun aDiagramThatArrivesWhileItsItemIsPrefetchedGetsItsHeightWhenPlaced() {
        val list = show(List(24) { chain(1 + (it * 3) % 5) }, KeepNearRows(ahead = 3, behind = 0))
        val ahead = { info: LazyListLayoutInfo -> info.visibleItemsInfo.lastOrNull()?.let { (it.index + 1..it.index + 3).toList() } ?: emptyList() }
        settle(list, ahead)
        // The rows below the screen: composed and measured with their placeholder, then their diagram
        // came, all before they were ever placed.
        val hidden = compose.runOnIdle { ahead(list.layoutInfo) }
        val placed = compose.runOnIdle { list.layoutInfo.visibleItemsInfo.map { it.index } }
        val width = compose.runOnIdle { list.layoutInfo.viewportSize.width }
        val dpr = compose.density.density
        for (i in hidden) {
            assertTrue("row $i is off screen: $placed", i !in placed)
            assertTrue("row $i's diagram arrived off screen: $arrivedOffScreen", i in arrivedOffScreen)
            assertTrue("row $i was measured before its diagram came", arrivedOffScreen[i] != null)
        }
        // (The placeholder's estimate can be exact; not for all of them.)
        val changed = hidden.filter { arrivedOffScreen[it] != diagramHeight(states[it]!!, width, dpr) }
        assertTrue("some row's diagram changed its height off screen: ${hidden.map { arrivedOffScreen[it] to diagramHeight(states[it]!!, width, dpr) }}", changed.isNotEmpty())
        assertRowsFit(list, "first screen")
        // Scrolled into view: placed at their diagrams' heights.
        while (compose.runOnIdle { list.layoutInfo.visibleItemsInfo.none { it.index == hidden.last() } }) scroll(list, 200f)
        settle(list, ahead)
        assertRowsFit(list, "with the prefetched rows on screen")
    }

    @Test
    fun itemsScrolledJustOutOfViewAndBackFitTheirDiagrams() {
        // Diagrams arrive above and below the screen while those rows are kept composed and
        // measured, the rows above grow and push the ones below out, and back again.
        val list = show(List(24) { chain(1 + (it * 3) % 5) }, KeepNearRows(ahead = 2, behind = 2))
        val near = { info: LazyListLayoutInfo ->
            val v = info.visibleItemsInfo
            if (v.isEmpty()) emptyList() else ((v.first().index - 2 until v.first().index) + (v.last().index + 1..v.last().index + 2)).filter { it in 0 until info.totalItemsCount }
        }
        settle(list, near)
        assertRowsFit(list, "first screen")
        var moved = 0
        while (compose.runOnIdle { list.canScrollForward }) {
            scroll(list, 500f)
            moved += 500
            settle(list, near)
            assertRowsFit(list, "down $moved")
        }
        while (compose.runOnIdle { list.canScrollBackward }) {
            scroll(list, -500f)
            moved -= 500
            settle(list, near)
            assertRowsFit(list, "up at $moved")
        }
        assertTrue("some diagrams arrived off screen", arrivedOffScreen.isNotEmpty())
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
    fun aFreshHistoryComposesOnlyTheItemsThatFitOnItsFirstFrame() {
        // A chat opened on 50 messages with diagrams, none of them seen before, with the default
        // placeholder: the first frame is measured before any parse is done. With 0-tall placeholders
        // the list composed all 50 items and started 50 renders (the API review by use case, section
        // 1.3); with the height guessed from the text, only the items that fit.
        val sources = history(50)
        val composed = HashSet<Int>()
        var firstFrame: Set<Int>? = null
        var heights: List<Int> = emptyList()
        val list = LazyListState()
        compose.setContent {
            LazyColumn(
                Modifier.fillMaxSize().layout { m, c ->
                    // The items are composed and measured inside this measure: what it leaves is the first frame's.
                    val p = m.measure(c)
                    if (firstFrame == null) {
                        firstFrame = composed.toSet()
                        heights = list.layoutInfo.visibleItemsInfo.map { (it.size / density).toInt() }
                    }
                    layout(p.width, p.height) { p.place(0, 0) }
                },
                state = list,
            ) {
                items(sources.size) { i ->
                    composed.add(i)
                    Mermaid(sources[i], Modifier.testTag("row$i").fillMaxWidth(), onStateChange = { states[i] = it })
                }
            }
        }
        compose.waitForIdle()
        val first = firstFrame!!
        println("LazyColumn, first frame of 50 messages: ${first.size} items composed, item heights (dp) $heights")
        assertTrue("only the items that fit are composed: ${first.size}", first.size <= 10)
        settle(list) { emptyList() }
        assertRowsFit(list, "once drawn")
    }

    @Test
    fun prefetchedItemsShowTheirDiagramsOnTheirFirstFrame() {
        // MermaidPrefetch with the items' settings at the list's width (the screen's, 360 dp): each
        // item's first state is its diagram, from the caches, with no render.
        val sources = history(6)
        val context = RuntimeEnvironment.getApplication()
        val prefetches = sources.map { MermaidPrefetch.start(context, it, 360.0) }
        assertTrue("prefetched", prefetches.all { it.await(20_000) })
        val builds = MermaidDebug.sceneBuilds
        val first = HashMap<Int, MermaidState>()
        val list = LazyListState()
        compose.setContent {
            LazyColumn(Modifier.fillMaxSize(), state = list) {
                items(sources.size) { i ->
                    Mermaid(sources[i], Modifier.testTag("row$i").fillMaxWidth(), onStateChange = {
                        states[i] = it
                        first.putIfAbsent(i, it)
                    })
                }
            }
        }
        compose.waitForIdle()
        val shown = compose.runOnIdle { list.layoutInfo.visibleItemsInfo.map { it.index } }
        assertTrue(shown.isNotEmpty())
        for (i in shown) assertTrue("item $i's first state is its diagram: ${first[i]}", first[i] is MermaidState.Ready)
        assertEquals("no layout", builds, MermaidDebug.sceneBuilds)
        assertRowsFit(list, "first frame")
    }

    @Test
    fun withTheDefaultPrefetchItemsScrolledOutAndBackFitTheirDiagrams() {
        val list = show(List(24) { chain(1 + (it * 3) % 5) }, null)
        val none = { _: LazyListLayoutInfo -> emptyList<Int>() }
        settle(list, none)
        assertRowsFit(list, "first screen")
        var moved = 0
        while (compose.runOnIdle { list.canScrollForward }) {
            scroll(list, 500f)
            moved += 500
            settle(list, none)
            assertRowsFit(list, "down $moved")
        }
        while (compose.runOnIdle { list.canScrollBackward }) {
            scroll(list, -500f)
            moved -= 500
            settle(list, none)
            assertRowsFit(list, "up at $moved")
        }
    }
}
