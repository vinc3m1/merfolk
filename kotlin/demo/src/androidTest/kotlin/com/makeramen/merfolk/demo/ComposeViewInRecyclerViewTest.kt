@file:OptIn(MerfolkInternal::class)

package com.makeramen.merfolk.demo

import android.os.SystemClock
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onChild
import androidx.compose.ui.test.onNodeWithTag
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.makeramen.merfolk.android.DiagramFit
import com.makeramen.merfolk.compose.Mermaid
import com.makeramen.merfolk.compose.MermaidViewportState
import com.makeramen.merfolk.compose.rememberMermaidViewportState
import com.makeramen.merfolk.core.MerfolkInternal
import com.makeramen.merfolk.core.MermaidElementKind
import com.makeramen.merfolk.core.MermaidPan
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.MermaidZoom
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * "Old hosts new": Mermaid() in a ComposeView that is a RecyclerView row, as a View chat host writes
 * it (docs: kotlin/merfolk-android/README.md): the ComposeView made in onCreateViewHolder with
 * `ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool` (Compose's default, named
 * here: a row's composition lives while the RecyclerView keeps the holder, pooled ones included),
 * `setContent` in onBindViewHolder with the message's id as the content id, and
 * `notifyItemChanged(position, payload)` for a streamed message (in place, no change animation). The
 * host hoists the viewport state only to read it. Thirty messages ([HostMessages]) and real touches.
 * Each test logs its numbers (logcat tag `HostListTest`) and fails at the end with every check that
 * failed.
 */
@RunWith(AndroidJUnit4::class)
class ComposeViewInRecyclerViewTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val touch = Touch(instrumentation)

    /** What the host saw; written and read on the main thread. */
    private class Seen {
        var created = 0
        var binds = 0
        var listScrolled = 0
        val states = HashMap<String, MermaidState>()
        val viewports = HashMap<String, MermaidViewportState>()
        val arrivedOffScreen = HashMap<String, Boolean>()
        val violations = ArrayList<String>()

        /** Messages each holder (by identity) was bound to. */
        val bindings = HashMap<Int, MutableSet<String>>()
    }

    private val seen = Seen()
    private lateinit var messages: MutableList<HostMessage>
    private var recycler: RecyclerView? = null
    private val list: RecyclerView get() = recycler!!
    private lateinit var rows: Rows

    /** The rows' zoom; a test sets it before [show]. */
    private var zoom = MermaidZoom.INLINE

    /**
     * A band at the bottom of the list (dp, below the system bars' inset) where rows are laid out but
     * not seen, as under an app's translucent input bar; a test sets it before [show].
     */
    private var hiddenBandDp = 0f

    private fun <T> onMain(block: () -> T): T {
        var result: T? = null
        instrumentation.runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    /**
     * Waits for [condition] (read on the main thread). The rule drives every composition's frame
     * clock, the rows' too, and it moves only while the test waits through the rule, so each poll
     * lets Compose catch up first.
     */
    private fun waitFor(timeoutMs: Long = 20_000, condition: () -> Boolean): Boolean {
        val end = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < end) {
            compose.waitForIdle()
            if (onMain(condition)) return true
            Thread.sleep(20)
        }
        return false
    }

    private fun px(view: View, dp: Float): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, view.resources.displayMetrics).roundToInt()

    // The host, as a View app writes it.

    private class Holder(val view: ComposeView) : RecyclerView.ViewHolder(view) {
        var boundId: String? = null
    }

    private inner class Rows : RecyclerView.Adapter<Holder>() {
        override fun getItemCount(): Int = messages.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            seen.created++
            val view = ComposeView(parent.context)
            view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool)
            view.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            view.setPadding(px(view, 16f), px(view, 8f), px(view, 16f), px(view, 8f))
            return Holder(view)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val msg = messages[position]
            seen.binds++
            holder.boundId = msg.id
            seen.bindings.getOrPut(System.identityHashCode(holder)) { LinkedHashSet() }.add(msg.id)
            holder.view.setContent {
                val viewport = rememberMermaidViewportState()
                SideEffect { seen.viewports[msg.id] = viewport }
                Mermaid(
                    source = msg.text,
                    modifier = Modifier.fillMaxWidth().testTag(rowTag(msg.id)),
                    isComplete = msg.done,
                    contentId = msg.id,
                    options = HostMessages.OPTIONS,
                    zoom = zoom,
                    viewportState = viewport,
                    onStateChange = { stateChanged(msg, it) },
                )
            }
        }
    }

    private fun rowTag(id: String) = "row:$id"

    private fun stateChanged(msg: HostMessage, state: MermaidState) {
        val shown = HostMessages.markers(state.diagram)
        if (shown.isNotEmpty() && shown != setOf(msg.number)) seen.violations += "row ${msg.id} reported a diagram of Msg $shown"
        if (state is MermaidState.Failed && state.lastGood == null && msg.kind != HostMessage.Kind.BROKEN) seen.violations += "row ${msg.id} (good) reported an error"
        // A diagram from a render (the state before it a placeholder): where was its row?
        if (state is MermaidState.Ready && seen.states[msg.id] is MermaidState.Placeholder) seen.arrivedOffScreen[msg.id] = !isOnScreen(msg.id)
        seen.states[msg.id] = state
    }

    private fun isOnScreen(id: String): Boolean {
        val rv = recycler ?: return false
        for (i in 0 until rv.childCount) {
            val child = rv.getChildAt(i)
            val holder = rv.getChildViewHolder(child) as Holder
            if (holder.boundId == id) return child.bottom > rv.paddingTop && child.top < rv.height - rv.paddingBottom
        }
        return false
    }

    private fun show() {
        messages = HostMessages.create().toMutableList()
        val a = compose.activity
        onMain {
            val rv = RecyclerView(a)
            rv.layoutManager = LinearLayoutManager(a)
            rows = Rows()
            rv.adapter = rows
            rv.clipToPadding = false
            // The band also where no insets reach the list (API 34, not edge to edge, as on CI's emulator).
            rv.setPadding(0, 0, 0, px(rv, hiddenBandDp))
            ViewCompat.setOnApplyWindowInsetsListener(rv) { v, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom + px(v, hiddenBandDp))
                insets
            }
            rv.addOnScrollListener(
                object : RecyclerView.OnScrollListener() {
                    override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                        seen.listScrolled += dy
                    }
                },
            )
            a.setContentView(rv)
            recycler = rv
        }
        check(settle()) { "the rows never showed their diagrams" }
    }

    /** The rows attached now (top to bottom) and the message each is bound to. On the main thread. */
    private fun shownMain(): List<Pair<View, String>> =
        (0 until list.childCount).map { list.getChildAt(it) }.sortedBy { it.top }
            .map { it to (list.getChildViewHolder(it) as Holder).boundId!! }

    private fun onScreen(): List<Pair<View, String>> = onMain {
        shownMain().filter { (v, _) -> v.bottom > list.paddingTop && v.top < list.height - list.paddingBottom }
    }

    /** Waits until each row on screen has reported its diagram (or error) and is laid out. */
    private fun settle(): Boolean {
        val ok = waitFor {
            val rows = (0 until list.childCount).map { list.getChildAt(it) }
            rows.isNotEmpty() && !list.isLayoutRequested && rows.all { v ->
                val id = (list.getChildViewHolder(v) as Holder).boundId
                val s = seen.states[id]
                s != null && s !is MermaidState.Placeholder && !v.isLayoutRequested
            }
        }
        compose.waitForIdle()
        return ok
    }

    private fun node(id: String): SemanticsNode? =
        compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.TestTag, rowTag(id))).fetchSemanticsNodes(atLeastOneRootRequired = false).singleOrNull()

    /** The height (px) Mermaid() asks for with [state]'s diagram at [width] px. */
    private fun diagramHeight(state: MermaidState?, width: Int): Int? {
        val d = state?.diagram ?: return null
        val density = compose.activity.resources.displayMetrics.density
        return DiagramFit.desiredSize(d.width, d.height, density, width, null, MermaidZoom.INLINE, MermaidStyle().fontSize)[1]
    }

    private class Heights {
        var checked = 0
        val wrong = ArrayList<String>()
        var maxDelta = 0
        val offScreenChecked = LinkedHashSet<String>()
    }

    /** Each row on screen with a diagram: Mermaid() as tall as its diagram, the ComposeView row as tall as it and its padding. */
    private fun checkHeights(at: String, h: Heights) {
        for ((row, id) in onScreen()) {
            val (state, rowHeight, pad) = onMain { Triple(seen.states[id], row.height, row.paddingTop + row.paddingBottom) }
            val n = node(id)
            if (n == null) {
                h.wrong += "$at: $id has no single node"
                continue
            }
            val expected = diagramHeight(state, n.size.width) ?: continue
            h.checked++
            if (onMain { seen.arrivedOffScreen[id] } == true) h.offScreenChecked += id
            val delta = maxOf(abs(n.size.height - expected), abs(rowHeight - expected - pad))
            if (delta > h.maxDelta) h.maxDelta = delta
            if (n.size.height != expected || rowHeight != expected + pad) h.wrong += "$at: $id Mermaid ${n.size.height} row $rowHeight, diagram $expected (+$pad)"
        }
    }

    private fun atTop(): Boolean = onMain { !list.canScrollVertically(-1) }

    private fun atEnd(): Boolean = onMain { !list.canScrollVertically(1) }

    /**
     * Scrolls so that [id]'s row starts [topPx] below the top of the list. The list keeps its first
     * row in place, so rows above whose diagrams arrive meanwhile push this one down: placed again
     * until it stays.
     */
    private fun placeTop(id: String, topPx: Int) {
        val index = messages.indexOfFirst { it.id == id }
        repeat(5) {
            onMain { (list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(index, topPx) }
            settle()
            val top = onMain { shownMain().firstOrNull { it.second == id }?.first?.top?.minus(list.paddingTop) }
            if (top != null && abs(top - topPx) <= 2) return
        }
        error("could not place $id at $topPx px")
    }

    /** [id]'s row view. On the main thread. */
    private fun rowView(id: String): View = shownMain().first { it.second == id }.first

    /** The centre on screen of [id]'s diagram: the row's ComposeView inside its padding. */
    private fun centre(id: String): FloatArray = onMain {
        val v = rowView(id)
        val p = IntArray(2).also { v.getLocationOnScreen(it) }
        floatArrayOf(
            p[0] + (v.paddingLeft + v.width - v.paddingRight) / 2f,
            p[1] + (v.paddingTop + v.height - v.paddingBottom) / 2f,
        )
    }

    /** The centre of the part of [id]'s row on screen, inside the list's padding (the system bars). */
    private fun visibleCentre(id: String): FloatArray = onMain {
        val r = android.graphics.Rect()
        rowView(id).getGlobalVisibleRect(r)
        val p = IntArray(2).also { list.getLocationOnScreen(it) }
        r.top = maxOf(r.top, p[1] + list.paddingTop)
        r.bottom = minOf(r.bottom, p[1] + list.height - list.paddingBottom)
        floatArrayOf(r.exactCenterX(), r.exactCenterY())
    }

    /** The diagram's scroll range (value, max) on one axis, from its semantics. */
    private fun range(id: String, horizontal: Boolean): Pair<Float, Float> {
        // The row's tag is on the box that reads its width; the diagram's semantics are on its child.
        val config = compose.onNodeWithTag(rowTag(id)).onChild().fetchSemanticsNode().config
        val r = config[if (horizontal) SemanticsProperties.HorizontalScrollAxisRange else SemanticsProperties.VerticalScrollAxisRange]
        return r.value() to r.maxValue()
    }

    /** The row tag above [n] in the semantics tree, or null. */
    private fun tagAbove(n: SemanticsNode): String? {
        var p: SemanticsNode? = n
        while (p != null) {
            p.config.getOrNull(SemanticsProperties.TestTag)?.let { return it }
            p = p.parent
        }
        return null
    }

    /** What every attached row shows now, from its semantics: no other message's elements and no stale error. */
    private fun sampleRows(at: String): Int {
        val marked = compose.onAllNodes(
            SemanticsMatcher("an element of a message's diagram") { n ->
                n.config.getOrNull(SemanticsProperties.ContentDescription)?.any { HostMessages.markerOf(it) != null } == true
            },
            useUnmergedTree = true,
        ).fetchSemanticsNodes(atLeastOneRootRequired = false)
        for (n in marked) {
            val number = n.config[SemanticsProperties.ContentDescription].firstNotNullOf { HostMessages.markerOf(it) }
            val tag = tagAbove(n)
            if (tag != rowTag("m$number")) seen.violations += "$at: row $tag shows Msg $number"
        }
        val texts = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
            .fetchSemanticsNodes(atLeastOneRootRequired = false)
        for (n in texts) {
            val tag = tagAbove(n) ?: continue
            val msg = messages.firstOrNull { rowTag(it.id) == tag } ?: continue
            if (msg.kind != HostMessage.Kind.BROKEN) seen.violations += "$at: good row $tag shows text ${n.config[SemanticsProperties.Text]}"
        }
        return marked.size
    }

    /** Runs [gesture], then lets the list and the diagram come to rest. */
    private fun inject(gesture: () -> Unit) {
        gesture()
        Thread.sleep(300)
        compose.waitForIdle()
    }

    // Heights.

    @Test
    fun rowsAreAsTallAsTheirDiagramsIncludingThoseThatArriveOffScreen() {
        val checks = HostChecks("ComposeViewInRecyclerView.heights")
        // Rows get their diagrams while hidden only where they are laid out: a row's Mermaid() is
        // recomposed with its diagram when the row is measured, so one in the view cache, detached,
        // reports it once it is back on screen. Rows under the bottom bar are laid out and not seen,
        // and the fast scroll's renders landed there only by timing and the device's inset: on CI's
        // emulator none did in three runs (46452840427, 46456286789, 46463361057). A band of rows
        // laid out and hidden makes it certain.
        hiddenBandDp = 240f
        show()
        val h = Heights()
        checkHeights("top", h)
        // A fast scroll: rows come in and go before their renders end.
        repeat(10) {
            onMain { list.scrollBy(0, 1200) }
            Thread.sleep(16)
        }
        // Diagrams arrive (taller, new to the caches) for the rows just off screen, below and above.
        val salt = UUID.randomUUID().toString()
        val late = onMain {
            val lm = list.layoutManager as LinearLayoutManager
            val first = lm.findFirstVisibleItemPosition()
            val last = lm.findLastVisibleItemPosition()
            val ids = listOf(first - 2, first - 1, last + 1, last + 2, last + 3).filter { it in messages.indices }
                .filter { messages[it].kind != HostMessage.Kind.BROKEN }
            for (i in ids) {
                messages[i] = messages[i].copy(text = HostMessages.chain("flowchart TD", messages[i].number, 9, "Late step", salt))
                rows.notifyItemChanged(i, "late")
            }
            ids.map { messages[it].id }
        }
        checks.note("late diagrams for $late")
        Thread.sleep(500)
        settle()
        checkHeights("after the fast scroll", h)
        var steps = 0
        while (!atTop() && steps++ < 200) {
            onMain { list.scrollBy(0, -500) }
            settle()
            checkHeights("up $steps", h)
        }
        steps = 0
        while (!atEnd() && steps++ < 200) {
            onMain { list.scrollBy(0, 500) }
            settle()
            checkHeights("down $steps", h)
        }
        val offScreen = onMain { seen.arrivedOffScreen.filterValues { it }.keys.sorted() }
        checks.check(
            "row height = diagram height",
            h.wrong.isEmpty(),
            "${h.checked} row checks, ${h.wrong.size} wrong, max |delta| ${h.maxDelta} px; first wrong: ${h.wrong.take(4)}",
        )
        checks.check(
            "diagrams ready while off screen, checked on screen",
            h.offScreenChecked.isNotEmpty(),
            "${offScreen.size} rows got their diagram from a render while off screen ($offScreen); ${h.offScreenChecked.size} of them checked on screen later",
        )
        checks.assertAll()
    }

    @Test
    fun aStreamedDiagramGrowsItsRow() {
        val checks = HostChecks("ComposeViewInRecyclerView.stream")
        show()
        val id = "m5"
        placeTop(id, 300)
        val index = messages.indexOfFirst { it.id == id }
        val steps = HostMessages.streamSteps(5, UUID.randomUUID().toString())
        val nodes = listOf(2, 3, 5, 7)
        var last = 0
        for ((k, text) in steps.withIndex()) {
            val done = k == steps.lastIndex
            onMain {
                messages[index] = messages[index].copy(text = text, done = done)
                rows.notifyItemChanged(index, "stream")
            }
            val reached = waitFor {
                val d = seen.states[id]?.diagram
                seen.states[id] is MermaidState.Ready && d!!.elements.count { it.kind == MermaidElementKind.NODE } == nodes[k] && !list.isLayoutRequested
            }
            settle()
            val (state, row, pad) = onMain { val v = rowView(id); Triple(seen.states[id], v.height, v.paddingTop + v.paddingBottom) }
            val n = node(id)!!
            val expected = diagramHeight(state, n.size.width)!!
            val count = state!!.diagram!!.elements.count { it.kind == MermaidElementKind.NODE }
            checks.check(
                "streamed step ${k + 1} (isComplete=$done)",
                reached && n.size.height == expected && row == expected + pad && n.size.height > last,
                "nodes $count (want ${nodes[k]}), Mermaid ${n.size.height} px, row $row px, diagram $expected px (+$pad), previous $last px",
            )
            last = n.size.height
        }
        checks.check("streaming never showed another message", seen.violations.isEmpty(), "${seen.violations.take(3)}")
        checks.assertAll()
    }

    // Reuse.

    @Test
    fun reusedRowsNeverShowAnotherMessagesDiagramOrError() {
        val checks = HostChecks("ComposeViewInRecyclerView.reuse")
        show()
        var samples = 0
        var elements = 0
        var steps = 0
        while (!atEnd() && steps++ < 300) {
            onMain { list.scrollBy(0, 300) }
            compose.waitForIdle()
            elements += sampleRows("down $steps")
            samples++
        }
        settle()
        steps = 0
        while (!atTop() && steps++ < 300) {
            onMain { list.scrollBy(0, -900) }
            compose.waitForIdle()
            elements += sampleRows("up $steps")
            samples++
        }
        settle()
        steps = 0
        while (!atEnd() && steps++ < 300) {
            onMain { list.scrollBy(0, 700) }
            settle()
            elements += sampleRows("settled $steps")
            samples++
        }
        val violations = onMain { seen.violations.toList() }
        val reused = onMain { seen.bindings.values.count { it.size > 1 } }
        checks.check("reuse happened", reused > 0, onMain { "holders made ${seen.created}, binds ${seen.binds}, holders bound to more than one message $reused" })
        checks.check(
            "no row shows another message's diagram or a stale error",
            violations.isEmpty(),
            "$samples samples ($elements element nodes read), ${violations.size} violations: ${violations.take(5)}",
        )
        // The hoisted viewport of every row is at its initial fit (nothing was zoomed).
        val zoomedRows = onMain { seen.viewports.filterValues { it.isTransformed }.keys }
        checks.check("no row zoomed", zoomedRows.isEmpty(), "$zoomedRows")
        checks.assertAll()
    }

    // Gestures.

    @Test
    fun aVerticalSwipeOnADiagramScrollsTheList() {
        val checks = HostChecks("ComposeViewInRecyclerView.verticalSwipe")
        show()
        // A small diagram, then the wide one (which pans sideways).
        for (id in listOf("m9", "m10")) {
            placeTop(id, 1000)
            val c = centre(id)
            val before = onMain { seen.listScrolled }
            val pan = range(id, horizontal = true)
            inject { touch.swipe(c[0], c[1], c[0] + 10f, c[1] - 600f, hold = true) }
            val moved = onMain { seen.listScrolled } - before
            val panAfter = range(id, horizontal = true)
            checks.check(
                "vertical swipe on $id scrolls the list",
                moved > 400 && pan.first == panAfter.first,
                "list scrolled $moved px for a 600 px swipe; diagram horizontal scroll ${pan.first} -> ${panAfter.first} of ${pan.second}",
            )
        }
        checks.assertAll()
    }

    @Test
    fun aSidewaysSwipePansAWideDiagramAndNotTheList() {
        val checks = HostChecks("ComposeViewInRecyclerView.sidewaysSwipe")
        show()
        val id = "m10"
        placeTop(id, 1000)
        val c = centre(id)
        val before = onMain { seen.listScrolled }
        val x0 = range(id, horizontal = true).first
        inject { touch.swipe(c[0] + 300f, c[1], c[0] - 300f, c[1] + 40f, hold = true) }
        val x1 = range(id, horizontal = true).first
        val moved = onMain { seen.listScrolled } - before
        checks.check(
            "sideways swipe on the wide diagram pans it, not the list",
            x1 - x0 > 200f && moved == 0,
            "diagram horizontal scroll ${x0.roundToInt()} -> ${x1.roundToInt()} px, list scrolled $moved px",
        )
        checks.assertAll()
    }

    @Test
    fun aPinchZoomsAndZoomedAVerticalSwipePansToTheEdgeThenTheList() {
        val checks = HostChecks("ComposeViewInRecyclerView.pinchAndZoomedSwipe")
        show()
        val id = "m11"
        placeTop(id, 400)
        val c = centre(id)
        val before = onMain { seen.listScrolled }
        val vp = onMain { seen.viewports[id]!! }
        val zoom = onMain { vp.scale }
        inject { touch.pinch(c[0], c[1], 480f, 940f) }
        val moved = onMain { seen.listScrolled } - before
        val (transformed, zoom1) = onMain { vp.isTransformed to vp.scale }
        checks.check(
            "pinch zooms the diagram, not the list",
            transformed && zoom1 > zoom * 1.5 && moved == 0,
            "scale ${"%.2f".format(zoom)} -> ${"%.2f".format(zoom1)}, list scrolled $moved px",
        )
        // Zoomed in, a long drag up pans the diagram to its bottom edge; the list takes the rest, or the next drag.
        val v0 = range(id, horizontal = false)
        val s0 = onMain { seen.listScrolled }
        val c2 = visibleCentre(id)
        inject { touch.swipe(c2[0], c2[1] + 200f, c2[0], c2[1] - 1000f, durationMs = 1200, steps = 60, hold = true) }
        val v1 = range(id, horizontal = false)
        val list1 = onMain { seen.listScrolled } - s0
        val c3 = visibleCentre(id)
        val s1 = onMain { seen.listScrolled }
        inject { touch.swipe(c3[0], c3[1] + 300f, c3[0], c3[1] - 300f, hold = true) }
        val list2 = onMain { seen.listScrolled } - s1
        checks.check(
            "zoomed: a vertical swipe pans the diagram to its edge",
            v0.second > 0f && v1.first - v0.first > 100f && abs(v1.second - v1.first) <= 1f,
            "vertical scroll ${v0.first.roundToInt()} of ${v0.second.roundToInt()} -> ${v1.first.roundToInt()} of ${v1.second.roundToInt()} px",
        )
        checks.check(
            "zoomed: at the edge the list scrolls (the same swipe or the next)",
            list1 > 100 || list2 > 100,
            "list scrolled $list1 px in the same 1200 px swipe, $list2 px in the next 600 px swipe",
        )
        checks.assertAll()
    }

    @Test
    fun withTheTwoFingerPanOneFingerScrollsTheListAndTwoFingersPan() {
        // The View list is never held back for one finger: the drag that pans the wide diagram with
        // one-finger pan (aSidewaysSwipePansAWideDiagramAndNotTheList), a little up, scrolls the list.
        zoom = MermaidZoom.INLINE.withPan(MermaidPan.TWO_FINGERS)
        val checks = HostChecks("ComposeViewInRecyclerView.twoFingerPan")
        show()
        val id = "m10"
        placeTop(id, 1000)
        val c = centre(id)
        val x0 = range(id, horizontal = true).first
        val s0 = onMain { seen.listScrolled }
        inject { touch.swipe(c[0] + 300f, c[1], c[0] - 300f, c[1] - 150f, hold = true) }
        val x1 = range(id, horizontal = true).first
        val moved1 = onMain { seen.listScrolled } - s0
        checks.check(
            "one finger, mostly sideways and a little up: the list scrolls, the diagram stays",
            x1 == x0 && moved1 > 50,
            "diagram horizontal scroll ${x0.roundToInt()} -> ${x1.roundToInt()} px, list scrolled $moved1 px",
        )
        val c2 = centre(id)
        val s1 = onMain { seen.listScrolled }
        inject { touch.twoFingerDrag(c2[0] - 100f, c2[1], -200f, 0f, lagMs = 0) }
        val x2 = range(id, horizontal = true).first
        val moved2 = onMain { seen.listScrolled } - s1
        checks.check(
            "two fingers pan the wide diagram, not the list",
            x2 - x1 > 150f && moved2 == 0,
            "diagram horizontal scroll ${x1.roundToInt()} -> ${x2.roundToInt()} px, list scrolled $moved2 px",
        )
        checks.assertAll()
    }
}
