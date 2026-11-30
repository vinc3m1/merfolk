@file:OptIn(MerfolkInternal::class)

package com.makeramen.merfolk.demo

import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.makeramen.merfolk.android.DiagramFit
import com.makeramen.merfolk.android.MermaidView
import com.makeramen.merfolk.core.MerfolkInternal
import com.makeramen.merfolk.core.MermaidElementKind
import com.makeramen.merfolk.core.MermaidState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * "New hosts old": MermaidView rows in a Compose LazyColumn through AndroidView, as a Compose chat
 * host writes them (docs: kotlin/merfolk-android/README.md): the view made once per reusable slot,
 * `update` binding the message, `onReset` clearing the view for its next message, as
 * [MermaidView.clear] asks of a recycled row. Thirty messages ([HostMessages]) and real touches
 * through the window. Each test logs its numbers (logcat tag `HostListTest`) and fails at the end
 * with every check that failed.
 */
@RunWith(AndroidJUnit4::class)
class AndroidViewInLazyColumnTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val touch = Touch(instrumentation)

    /** What the host saw; written and read on the main thread. */
    private class Seen {
        var created = 0
        var resets = 0

        /** How far the list scrolled under the fingers (forward positive), from its nested-scroll reports. */
        var listScrolled = 0f

        /** For each message whose diagram arrived from a background render: whether its row was on screen then. */
        val arrivedOffScreen = HashMap<String, Boolean>()

        /** For each message, where its row was when its diagram last arrived from a render. */
        val arrival = HashMap<String, String>()
        var inUpdate = false
        var frames = 0
        val violations = ArrayList<String>()

        /** Messages each view (by identity) was bound to. */
        val bindings = HashMap<Int, MutableSet<String>>()

        /** The messages whose rows a test zoomed or panned (the others never are). */
        val zoomed = HashSet<String>()
    }

    private val seen = Seen()
    private lateinit var messages: SnapshotStateList<HostMessage>
    private var listState: LazyListState? = null
    private var root: View? = null
    private val list: LazyListState get() = listState!!

    private fun <T> onMain(block: () -> T): T {
        var result: T? = null
        instrumentation.runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    private fun waitFor(timeoutMs: Long = 20_000, condition: () -> Boolean): Boolean {
        val end = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < end) {
            if (onMain(condition)) return true
            Thread.sleep(20)
        }
        return false
    }

    // The host, as a Compose app writes it.

    @Composable
    private fun Host() {
        val state = rememberLazyListState()
        SideEffect { listState = state }
        val scrolled = remember {
            object : NestedScrollConnection {
                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    seen.listScrolled -= consumed.y
                    return Offset.Zero
                }
            }
        }
        Box(Modifier.fillMaxSize().nestedScroll(scrolled)) {
            LazyColumn(state = state, modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                items(messages, key = { it.id }) { msg ->
                    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        AndroidView(
                            factory = { context ->
                                seen.created++
                                MermaidView(context).apply { options = HostMessages.OPTIONS }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            onReset = { view ->
                                seen.resets++
                                view.clear()
                            },
                            onRelease = { view -> view.clear() },
                            update = { view ->
                                seen.bindings.getOrPut(System.identityHashCode(view)) { LinkedHashSet() }.add(msg.id)
                                view.onStateChange = { stateChanged(view, it) }
                                seen.inUpdate = true
                                view.setSource(msg.text, msg.done, contentId = msg.id)
                                seen.inUpdate = false
                            },
                        )
                    }
                }
            }
        }
    }

    private fun stateChanged(view: MermaidView, state: MermaidState) {
        val id = view.contentId as? String ?: return
        // A diagram from a background render (not the caches, inside update): where was its row?
        if (state is MermaidState.Ready && !seen.inUpdate) {
            seen.arrivedOffScreen[id] = !isOnScreen(id)
            val holder = view.parent as? View
            seen.arrival[id] = "on screen ${isOnScreen(id)}, view ${view.height} px, AndroidView laid out ${holder?.isLaidOut}"
        }
    }

    private fun isOnScreen(id: String): Boolean {
        val info = listState?.layoutInfo ?: return false
        return info.visibleItemsInfo.any { it.key == id && it.offset < info.viewportEndOffset && it.offset + it.size > info.viewportStartOffset }
    }

    private fun show() {
        messages = mutableStateListOf(*HostMessages.create().toTypedArray())
        compose.setContent { Host() }
        compose.waitForIdle()
        val decor = compose.activity.window.decorView
        root = decor
        onMain { decor.viewTreeObserver.addOnPreDrawListener { checkFrame(); true } }
        settle()
    }

    private fun mermaidViews(): List<MermaidView> {
        val out = ArrayList<MermaidView>()
        fun walk(v: View) {
            if (v is MermaidView) out += v
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root!!)
        return out
    }

    private fun viewFor(id: String): MermaidView? = mermaidViews().firstOrNull { it.isAttachedToWindow && it.contentId == id }

    /** Every frame: no row shows another message's diagram or a stale error, and no row but [Seen.zoomed] is zoomed. */
    private fun checkFrame() {
        seen.frames++
        for (v in mermaidViews()) {
            if (!v.isAttachedToWindow) continue
            val id = v.contentId as? String
            val shown = HostMessages.markers(v.diagram)
            if (id == null) {
                if (shown.isNotEmpty()) seen.violations += "frame ${seen.frames}: a cleared view shows Msg $shown"
                continue
            }
            val msg = messages.firstOrNull { it.id == id } ?: continue
            if (shown.isNotEmpty() && shown != setOf(msg.number)) seen.violations += "frame ${seen.frames}: row $id shows Msg $shown"
            val s = v.state
            if (s is MermaidState.Failed && s.lastGood == null && msg.kind != HostMessage.Kind.BROKEN) {
                seen.violations += "frame ${seen.frames}: row $id (good) shows an error"
            }
            if (v.isTransformed && id !in seen.zoomed) seen.violations += "frame ${seen.frames}: row $id is zoomed (${v.scale})"
        }
    }

    /** Waits until each row on screen has its diagram (or its error) and is laid out. */
    private fun settle(): Boolean {
        compose.waitForIdle()
        val ok = waitFor {
            val info = list.layoutInfo
            info.visibleItemsInfo.isNotEmpty() && info.visibleItemsInfo.all { item ->
                val v = viewFor(item.key as String)
                v != null && v.state !is MermaidState.Placeholder && !v.isLayoutRequested
            }
        }
        compose.waitForIdle()
        return ok
    }

    /** The height (px) [view] asks for with its diagram at its width: what a fresh measure gives. */
    private fun diagramHeight(view: MermaidView): Int? {
        val d = view.diagram ?: return null
        val contentWidth = view.width - view.paddingLeft - view.paddingRight
        val size = DiagramFit.desiredSize(d.width, d.height, view.resources.displayMetrics.density, contentWidth, null, view.zoom, view.style.fontSize)
        return size[1] + view.paddingTop + view.paddingBottom
    }

    private fun rowPadding(view: View): Int = 2 * (8f * view.resources.displayMetrics.density).roundToInt()

    private class Heights {
        var checked = 0
        val wrong = ArrayList<String>()
        var maxDelta = 0
        val offScreenChecked = LinkedHashSet<String>()
        val wrongRows = LinkedHashMap<String, String>()
    }

    /** Each row on screen with a diagram: the view as tall as its diagram, the list's item as tall as the view and its padding. */
    private fun checkHeights(at: String, h: Heights) = onMain {
        for (item in list.layoutInfo.visibleItemsInfo) {
            val id = item.key as String
            val v = viewFor(id) ?: run { h.wrong += "$at: $id has no view"; null } ?: continue
            val expected = diagramHeight(v) ?: continue
            h.checked++
            if (seen.arrivedOffScreen[id] == true) h.offScreenChecked += id
            val itemExpected = expected + rowPadding(v)
            val delta = maxOf(abs(v.height - expected), abs(item.size - itemExpected))
            if (delta > h.maxDelta) h.maxDelta = delta
            if (v.height != expected || item.size != itemExpected) {
                h.wrong += "$at: $id view ${v.height} item ${item.size}, diagram $expected (+${rowPadding(v)})"
                h.wrongRows.getOrPut(id) { "$id view ${v.height} px, diagram $expected px; its diagram arrived ${seen.arrival[id] ?: "from the caches"}" }
            }
        }
    }

    private fun atEnd(): Boolean = onMain { !list.canScrollForward }

    private fun atTop(): Boolean = onMain { !list.canScrollBackward }

    /**
     * Scrolls so that [id]'s row starts [topPx] below the top of the list. The list keeps its first
     * row in place, so rows above whose diagrams arrive meanwhile push this one down: placed again
     * until it stays.
     */
    private fun placeTop(id: String, topPx: Int) {
        val index = messages.indexOfFirst { it.id == id }
        repeat(5) {
            onMain { list.requestScrollToItem(index) }
            compose.waitForIdle()
            onMain { list.dispatchRawDelta(-topPx.toFloat()) }
            settle()
            val offset = onMain { list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }?.offset }
            if (offset != null && abs(offset - topPx) <= 2) return
        }
        error("could not place $id at $topPx px")
    }

    private fun centre(v: View): FloatArray = onMain {
        val p = IntArray(2).also { v.getLocationOnScreen(it) }
        floatArrayOf(p[0] + v.width / 2f, p[1] + v.height / 2f)
    }

    /** The centre of the part of [v] on screen. */
    private fun visibleCentre(v: View): FloatArray = onMain {
        val r = android.graphics.Rect()
        v.getGlobalVisibleRect(r)
        floatArrayOf(r.exactCenterX(), r.exactCenterY())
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
        val checks = HostChecks("AndroidViewInLazyColumn.heights")
        show()
        val h = Heights()
        checkHeights("top", h)
        // A fast scroll: rows come in and go before their renders end.
        repeat(10) {
            onMain { list.dispatchRawDelta(1200f) }
            Thread.sleep(16)
        }
        // Diagrams arrive (taller, new to the caches) for the rows just off screen, below and above.
        val salt = UUID.randomUUID().toString()
        val late = onMain {
            val info = list.layoutInfo
            val first = info.visibleItemsInfo.first().index
            val last = info.visibleItemsInfo.last().index
            val ids = listOf(first - 2, first - 1, last + 1, last + 2, last + 3).filter { it in messages.indices }
                .filter { messages[it].kind != HostMessage.Kind.BROKEN }
            for (i in ids) messages[i] = messages[i].copy(text = HostMessages.chain("flowchart TD", messages[i].number, 9, "Late step", salt))
            ids.map { messages[it].id }
        }
        checks.note("late diagrams for $late")
        Thread.sleep(500)
        settle()
        checkHeights("after the fast scroll", h)
        var steps = 0
        while (!atTop() && steps++ < 200) {
            onMain { list.dispatchRawDelta(-500f) }
            settle()
            checkHeights("up $steps", h)
        }
        steps = 0
        while (!atEnd() && steps++ < 200) {
            onMain { list.dispatchRawDelta(500f) }
            settle()
            checkHeights("down $steps", h)
        }
        val offScreen = onMain { seen.arrivedOffScreen.filterValues { it }.keys.sorted() }
        for (w in h.wrongRows.values) checks.note("wrong row: $w")
        checks.check(
            "row height = diagram height",
            h.wrong.isEmpty(),
            "${h.checked} row checks, ${h.wrong.size} wrong (${h.wrongRows.size} rows), max |delta| ${h.maxDelta} px; first wrong: ${h.wrong.take(4)}",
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
        val checks = HostChecks("AndroidViewInLazyColumn.stream")
        show()
        val id = "m5"
        placeTop(id, 300)
        val steps = HostMessages.streamSteps(5, UUID.randomUUID().toString())
        val nodes = listOf(2, 3, 5, 7)
        var last = 0
        for ((k, text) in steps.withIndex()) {
            val done = k == steps.lastIndex
            onMain {
                val i = messages.indexOfFirst { it.id == id }
                messages[i] = messages[i].copy(text = text, done = done)
            }
            val reached = waitFor {
                val v = viewFor(id)
                v != null && v.source == text && v.state is MermaidState.Ready &&
                    v.diagram!!.elements.count { it.kind == MermaidElementKind.NODE } == nodes[k] && !v.isLayoutRequested
            }
            settle()
            val (view, item, expected, count) = onMain {
                val v = viewFor(id)!!
                val item = list.layoutInfo.visibleItemsInfo.first { it.key == id }
                listOf(v.height, item.size, diagramHeight(v) ?: -1, v.diagram?.elements?.count { it.kind == MermaidElementKind.NODE } ?: 0)
            }
            val pad = onMain { rowPadding(viewFor(id)!!) }
            checks.check(
                "streamed step ${k + 1} (isComplete=$done)",
                reached && view == expected && item == expected + pad && view > last,
                "nodes $count (want ${nodes[k]}), view $view px, item $item px, diagram $expected px (+$pad), previous $last px",
            )
            last = view
        }
        checks.assertAll()
    }

    // Reuse.

    @Test
    fun reusedRowsNeverShowAnotherMessagesDiagramOrError() {
        val checks = HostChecks("AndroidViewInLazyColumn.reuse")
        show()
        // Down to the end and back, a step a frame (renders land mid-scroll), then slowly, settled.
        var steps = 0
        while (!atEnd() && steps++ < 300) {
            onMain { list.dispatchRawDelta(300f) }
            Thread.sleep(16)
        }
        settle()
        steps = 0
        while (!atTop() && steps++ < 300) {
            onMain { list.dispatchRawDelta(-900f) }
            Thread.sleep(16)
        }
        settle()
        steps = 0
        while (!atEnd() && steps++ < 300) {
            onMain { list.dispatchRawDelta(700f) }
            settle()
        }
        val (frames, violations) = onMain { seen.frames to seen.violations.toList() }
        val reused = onMain { seen.bindings.values.count { it.size > 1 } }
        checks.check("reuse happened", reused > 0, onMain { "views made ${seen.created}, onReset ${seen.resets}, views bound to more than one message $reused" })
        checks.check(
            "no row shows another message's diagram, a stale error or another's zoom",
            violations.isEmpty(),
            "$frames frames checked, ${violations.size} violations: ${violations.take(5)}",
        )
        // At rest: each row's view holds its own message.
        val wrong = onMain {
            list.layoutInfo.visibleItemsInfo.mapNotNull { item ->
                val id = item.key as String
                val v = viewFor(id) ?: return@mapNotNull "$id: no view"
                val m = messages.first { it.id == id }
                if (v.source != m.text || v.contentId != id) "$id: another message's source or content id" else null
            }
        }
        checks.check("settled rows hold their own message", wrong.isEmpty(), "$wrong")
        checks.assertAll()
    }

    // Gestures.

    @Test
    fun aVerticalSwipeOnADiagramScrollsTheList() {
        val checks = HostChecks("AndroidViewInLazyColumn.verticalSwipe")
        show()
        // A small diagram, then the wide one (which pans sideways).
        for (id in listOf("m9", "m10")) {
            placeTop(id, 1000)
            val v = onMain { viewFor(id)!! }
            val c = centre(v)
            val before = onMain { seen.listScrolled }
            val pan = onMain { v.diagramFit()!!.let { it.offsetX to it.offsetY } }
            inject { touch.swipe(c[0], c[1], c[0] + 10f, c[1] - 600f, hold = true) }
            val moved = onMain { seen.listScrolled } - before
            val panAfter = onMain { v.diagramFit()!!.let { it.offsetX to it.offsetY } }
            checks.check(
                "vertical swipe on $id scrolls the list",
                moved > 400f && pan == panAfter,
                "list scrolled ${moved.roundToInt()} px for a 600 px swipe; diagram offset $pan -> $panAfter",
            )
        }
        checks.assertAll()
    }

    @Test
    fun aSidewaysSwipePansAWideDiagramAndNotTheList() {
        val checks = HostChecks("AndroidViewInLazyColumn.sidewaysSwipe")
        show()
        val id = "m10"
        onMain { seen.zoomed += id }
        placeTop(id, 1000)
        val v = onMain { viewFor(id)!! }
        val c = centre(v)
        val before = onMain { seen.listScrolled }
        val x0 = onMain { v.diagramFit()!!.offsetX }
        inject { touch.swipe(c[0] + 300f, c[1], c[0] - 300f, c[1] + 40f, hold = true) }
        val x1 = onMain { v.diagramFit()!!.offsetX }
        val moved = onMain { seen.listScrolled } - before
        checks.check(
            "sideways swipe on the wide diagram pans it, not the list",
            x0 - x1 > 200f && abs(moved) < 1f,
            "diagram offsetX ${x0.roundToInt()} -> ${x1.roundToInt()} px, list scrolled ${moved.roundToInt()} px",
        )
        checks.assertAll()
    }

    @Test
    fun aPinchZoomsAndZoomedAVerticalSwipePansToTheEdgeThenTheList() {
        val checks = HostChecks("AndroidViewInLazyColumn.pinchAndZoomedSwipe")
        show()
        val id = "m11"
        placeTop(id, 400)
        val v = onMain { viewFor(id)!! }
        onMain { seen.zoomed += id }
        val c = centre(v)
        val before = onMain { seen.listScrolled }
        val zoom = onMain { v.scale }
        inject { touch.pinch(c[0], c[1], 480f, 940f) }
        val moved = onMain { seen.listScrolled } - before
        val (transformed, zoom1) = onMain { v.isTransformed to v.scale }
        checks.check(
            "pinch zooms the diagram, not the list",
            transformed && zoom1 > zoom * 1.5 && abs(moved) < 1f,
            "scale ${"%.2f".format(zoom)} -> ${"%.2f".format(zoom1)}, list scrolled ${moved.roundToInt()} px",
        )
        // Zoomed in, a long drag up pans the diagram to its bottom edge; the list takes the rest, or the next drag.
        val canPan = onMain { v.canScrollVertically(1) }
        val y0 = onMain { v.diagramFit()!!.offsetY }
        val s0 = onMain { seen.listScrolled }
        val c2 = visibleCentre(v)
        inject { touch.swipe(c2[0], c2[1] + 200f, c2[0], c2[1] - 1000f, durationMs = 1200, steps = 60, hold = true) }
        val y1 = onMain { v.diagramFit()!!.offsetY }
        val atEdge = onMain { !v.canScrollVertically(1) }
        val list1 = onMain { seen.listScrolled } - s0
        val c3 = visibleCentre(v)
        val s1 = onMain { seen.listScrolled }
        inject { touch.swipe(c3[0], c3[1] + 300f, c3[0], c3[1] - 300f, hold = true) }
        val list2 = onMain { seen.listScrolled } - s1
        checks.check(
            "zoomed: a vertical swipe pans the diagram to its edge",
            canPan && y0 - y1 > 100f && atEdge,
            "could pan down $canPan; offsetY ${y0.roundToInt()} -> ${y1.roundToInt()} px, at the bottom edge $atEdge",
        )
        checks.check(
            "zoomed: at the edge the list scrolls (the same swipe or the next)",
            list1 > 100f || list2 > 100f,
            "list scrolled ${list1.roundToInt()} px in the same 1200 px swipe, ${list2.roundToInt()} px in the next 600 px swipe",
        )
        checks.assertAll()
    }
}
