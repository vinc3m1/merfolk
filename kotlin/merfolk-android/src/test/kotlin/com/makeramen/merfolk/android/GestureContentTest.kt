package com.makeramen.merfolk.android

import android.app.Activity
import android.graphics.RenderNode
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.EdgeEffect
import android.widget.FrameLayout
import com.makeramen.merfolk.core.MermaidAdaptation
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidOptions
import com.makeramen.merfolk.core.MermaidGestures
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidViewportSnapshot
import com.makeramen.merfolk.core.MermaidZoom
import java.time.Duration
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/**
 * MermaidView's touch gesture when the content changes under a finger (the implicit state machines
 * inventory, "diagram lost mid-gesture"): the rest of that gesture does nothing, a stretched edge
 * springs back, and the new diagram stays at its initial fit until a new gesture moves it, by just
 * that gesture's distance. A stream of the same content that grows keeps the drag.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-notnight-xhdpi", shadows = [StretchingEdgeEffect::class])
class GestureContentTest {
    private lateinit var activity: Activity
    private val looper get() = shadowOf(Looper.getMainLooper())
    private var downTime = 0L

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    }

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
     * Runs [block] with every render's parse and layout held on its worker, then lets them go. A parse
     * and layout that finish before the main thread waits for them go on on the spot (kotlinx's
     * withContext does not dispatch a result that is already there), so on a busy machine the next
     * diagram can land inside setSource, before the finger it is meant to arrive after.
     */
    private fun holdingRenders(block: () -> Unit) {
        val held = CountDownLatch(1)
        RenderFaults.inject = { if (it == RenderFaults.PARSE || it == RenderFaults.LAYOUT) held.await(20, TimeUnit.SECONDS) }
        try {
            block()
        } finally {
            RenderFaults.inject = null
            held.countDown()
        }
    }

    /** A left-to-right chart much wider than the view, so it pans sideways at its initial fit. */
    private fun wide(): String =
        "flowchart LR\n" + (0 until 12).joinToString("\n") { "  N$it[Node $it] --> N${it + 1}[Node ${it + 1}]" } + "\n%% ${UUID.randomUUID()}\n"

    /** A view as wide as the activity, laid out as authored (so the chart stays wide), showing [source]. */
    private fun view(source: String): MermaidView {
        val frame = FrameLayout(activity)
        val view = MermaidView(activity)
        view.options = MermaidOptions(MermaidAdaptation.AS_AUTHORED)
        frame.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        activity.setContentView(frame)
        view.setSource(source)
        idleUntil("ready") { view.state is MermaidState.Ready && view.height > 0 }
        assertTrue("the chart pans sideways", view.canScrollHorizontally(1))
        return view
    }

    private fun event(action: Int, vararg points: Pair<Float, Float>): MotionEvent {
        val properties = Array(points.size) { i -> MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val coords = Array(points.size) { i -> MotionEvent.PointerCoords().apply { x = points[i].first; y = points[i].second; pressure = 1f; size = 1f } }
        val now = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) downTime = now
        return MotionEvent.obtain(downTime, now, action, points.size, properties, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
    }

    private fun send(view: MermaidView, action: Int, vararg points: Pair<Float, Float>) {
        val e = event(action, *points)
        view.dispatchTouchEvent(e)
        e.recycle()
        looper.idleFor(Duration.ofMillis(16))
    }

    /**
     * Draws a frame into a display list, as a hardware-accelerated window does: a stretched edge
     * animates only there (a software canvas cannot stretch, so drawing into one ends the stretch).
     */
    private fun draw(view: MermaidView) {
        val node = RenderNode("frame")
        node.setPosition(0, 0, view.width, view.height)
        val canvas = node.beginRecording()
        view.draw(canvas)
        node.endRecording()
    }

    /** Draws frames for about two seconds, so a released edge has time to spring back. */
    private fun settleEdges(view: MermaidView) {
        repeat(40) {
            looper.idleFor(Duration.ofMillis(50))
            draw(view)
        }
    }

    /** One finger down at ([x], [y]) that drags right past the touch slop (16 dp) and then 100 px more, at the chart's left edge: the left edge stretches. */
    private fun pullLeftEdge(view: MermaidView, x: Float, y: Float) {
        send(view, MotionEvent.ACTION_DOWN, x to y)
        send(view, MotionEvent.ACTION_MOVE, x + 50f to y)
        send(view, MotionEvent.ACTION_MOVE, x + 150f to y)
        draw(view)
        assertFalse("the left edge is stretched", view.edgesAtRest)
        assertFalse("nothing moved: the chart opens at its left edge", view.isTransformed)
    }

    @Test
    fun aStretchedEdgeSpringsBackWhenTheDiagramGoesMidGesture() {
        val view = view(wide())
        val x = 300f
        val y = view.height / 2f
        pullLeftEdge(view, x, y)
        // New content under the finger: the diagram goes at once, and the finger lifts before the next is ready.
        holdingRenders {
            view.setSource(wide())
            assertNull(view.diagram)
            send(view, MotionEvent.ACTION_MOVE, x + 160f to y)
            send(view, MotionEvent.ACTION_UP, x + 160f to y)
        }
        settleEdges(view)
        assertTrue("no stretch left", view.edgesAtRest)
    }

    @Test
    fun theRestOfADragOnTheLastDiagramDoesNotMoveTheNextOne() {
        val view = view(wide())
        val x = 300f
        val y = view.height / 2f
        pullLeftEdge(view, x, y)
        view.setSource(wide())
        send(view, MotionEvent.ACTION_MOVE, x + 200f to y)
        send(view, MotionEvent.ACTION_MOVE, x + 260f to y)
        idleUntil("the next diagram") { view.state is MermaidState.Ready }
        val rest = view.diagramFit()!!.offsetX
        // The same finger, still down, moves far to the left: the next diagram stays where it opened.
        send(view, MotionEvent.ACTION_MOVE, x - 200f to y)
        send(view, MotionEvent.ACTION_UP, x - 200f to y)
        assertFalse("no jump on the next diagram", view.isTransformed)
        assertEquals(rest, view.diagramFit()!!.offsetX, 0f)
        settleEdges(view)
        assertTrue("no stretch left", view.edgesAtRest)
        // A new drag moves it by just its own distance past the decision.
        send(view, MotionEvent.ACTION_DOWN, x to y)
        send(view, MotionEvent.ACTION_MOVE, x - 50f to y)
        send(view, MotionEvent.ACTION_MOVE, x - 150f to y)
        send(view, MotionEvent.ACTION_CANCEL, x - 150f to y)
        assertEquals(rest - 100f, view.diagramFit()!!.offsetX, 0.5f)
    }

    @Test
    fun aSecondFingerOnTheSecondPressOfADoubleTapDropsTheFirstTap() {
        // Not content: the View's rule that Compose's Mermaid() matches (merfolk-compose's MermaidPressTest).
        val view = view(wide())
        var taps = 0
        view.onTap = { taps++ }
        view.onBackgroundTap = { taps++ }
        val y = view.height / 2f
        send(view, MotionEvent.ACTION_DOWN, 300f to y)
        send(view, MotionEvent.ACTION_UP, 300f to y)
        looper.idleFor(Duration.ofMillis(84))
        send(view, MotionEvent.ACTION_DOWN, 300f to y)
        send(view, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 300f to y, 500f to y)
        send(view, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 300f to y, 500f to y)
        send(view, MotionEvent.ACTION_UP, 300f to y)
        looper.idleFor(Duration.ofMillis(600))
        assertEquals("no tap for a double tap whose second press was a pinch", 0, taps)
        // The next tap is a tap of its own.
        send(view, MotionEvent.ACTION_DOWN, 300f to y)
        send(view, MotionEvent.ACTION_UP, 300f to y)
        looper.idleFor(Duration.ofMillis(600))
        assertEquals(1, taps)
    }

    @Test
    fun theRestOfAPinchOnTheLastDiagramDoesNotZoomTheNextOne() {
        val view = view(wide())
        val y = view.height / 2f
        send(view, MotionEvent.ACTION_DOWN, 250f to y)
        send(view, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 250f to y, 450f to y)
        send(view, MotionEvent.ACTION_MOVE, 200f to y, 500f to y)
        send(view, MotionEvent.ACTION_MOVE, 150f to y, 550f to y)
        assertTrue("the pinch zoomed", view.isTransformed)
        view.setSource(wide())
        idleUntil("the next diagram") { view.state is MermaidState.Ready }
        val scale = view.scale
        val rest = view.diagramFit()!!.offsetX
        // The same fingers move together and apart: nothing happens to the next diagram.
        send(view, MotionEvent.ACTION_MOVE, 100f to y + 40f, 650f to y + 40f)
        send(view, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 100f to y + 40f, 650f to y + 40f)
        send(view, MotionEvent.ACTION_MOVE, 20f to y)
        send(view, MotionEvent.ACTION_UP, 20f to y)
        assertFalse("no zoom or pan on the next diagram", view.isTransformed)
        assertEquals(scale, view.scale, 0.0)
        assertEquals(rest, view.diagramFit()!!.offsetX, 0f)
    }

    private fun tap(view: MermaidView, x: Float, y: Float) {
        send(view, MotionEvent.ACTION_DOWN, x to y)
        send(view, MotionEvent.ACTION_UP, x to y)
    }

    /**
     * A tap waits out the double-tap timeout after its finger lifts, in the gesture detector: new
     * content in that window (another given diagram, or a source ready from the caches on the same
     * frame) drops it, as it does a gesture still down, so the new diagram never hears a tap on the last.
     */
    @Test
    fun aTapWaitingOutTheDoubleTapTimeoutGoesWithItsContent() {
        val view = view(wide())
        val a = view.diagram!!
        val next = wide()
        view.setSource(next)
        idleUntil("the next diagram") { view.state is MermaidState.Ready && view.diagram !== a }
        val b = view.diagram!!
        view.setDiagram(a)
        looper.idle()
        // Every tap on the diagram, on an element or not, clicks the view.
        val heard = ArrayList<MermaidDiagram?>()
        view.setOnClickListener { heard.add(view.diagram) }
        val x = 300f
        val y = view.height / 2f
        tap(view, x, y)
        looper.idleFor(Duration.ofMillis(600))
        assertEquals("a tap is heard once the double-tap timeout passes", listOf<MermaidDiagram?>(a), heard)
        // Another given diagram inside the window.
        tap(view, x, y)
        view.setDiagram(b)
        looper.idleFor(Duration.ofMillis(600))
        assertEquals("the tap on the last diagram went with it", listOf<MermaidDiagram?>(a), heard)
        // A source ready from the caches inside the window.
        tap(view, x, y)
        view.setSource(next)
        assertTrue("from the caches: ${view.state}", view.state is MermaidState.Ready)
        looper.idleFor(Duration.ofMillis(600))
        assertEquals("the tap on the last diagram went with it", listOf<MermaidDiagram?>(a), heard)
        // The next tap is the new diagram's.
        tap(view, x, y)
        looper.idleFor(Duration.ofMillis(600))
        assertEquals(listOf(a, view.diagram), heard)
    }

    /**
     * A finger that goes down on the placeholder is the platform's to the end of its touch, as on any
     * View, even when the diagram lands under it: a long-clickable row's long press does not fire once
     * the list takes the drag, and the view is not left pressed.
     */
    @Test
    fun aTouchThatBeganOnThePlaceholderStaysThePlatforms() {
        val view = view(wide())
        val a = view.diagram!!
        view.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, view.height)
        var longClicks = 0
        view.setOnLongClickListener {
            longClicks++
            true
        }
        view.clear()
        looper.idle()
        assertTrue(view.state is MermaidState.Placeholder)
        val x = 300f
        val y = view.height / 2f
        send(view, MotionEvent.ACTION_DOWN, x to y)
        assertTrue("the platform's press", view.isPressed)
        // The diagram lands under the finger, which moves a little; then the list takes the drag.
        view.setDiagram(a)
        send(view, MotionEvent.ACTION_MOVE, x + 4f to y)
        send(view, MotionEvent.ACTION_CANCEL, x + 4f to y)
        looper.idleFor(Duration.ofMillis(1000))
        assertEquals("no long press after the touch was cancelled", 0, longClicks)
        assertFalse("not left pressed", view.isPressed)
        // The next touch is the diagram's: a long press on it is heard.
        send(view, MotionEvent.ACTION_DOWN, x to y)
        looper.idleFor(Duration.ofMillis(1000))
        send(view, MotionEvent.ACTION_UP, x to y)
        assertEquals(1, longClicks)
    }

    @Test
    fun aStreamOfTheSameContentThatGrowsKeepsTheDrag() {
        val first = wide()
        val view = view(first)
        val x = 300f
        val y = view.height / 2f
        val rest = view.diagramFit()!!.offsetX
        send(view, MotionEvent.ACTION_DOWN, x to y)
        send(view, MotionEvent.ACTION_MOVE, x - 50f to y)
        send(view, MotionEvent.ACTION_MOVE, x - 150f to y)
        assertEquals(rest - 100f, view.diagramFit()!!.offsetX, 0.5f)
        val before = view.diagram
        // The same content, one more node: a new diagram, the same drag.
        view.setSource(first + "  N12 --> N13[Node 13]\n")
        idleUntil("the grown diagram") { view.state is MermaidState.Ready && view.diagram !== before }
        send(view, MotionEvent.ACTION_MOVE, x - 200f to y)
        send(view, MotionEvent.ACTION_UP, x - 200f to y)
        assertTrue(view.isTransformed)
        assertEquals(rest - 150f, view.diagramFit()!!.offsetX, 0.5f)
    }

    // A call from code stops a fling where it is, on every view (Compose: merfolk-compose's GestureContentTest).

    /** Frames for [ms], each drawn, so a fling moves the diagram as on a device. */
    private fun frames(view: MermaidView, ms: Long) {
        var left = ms
        while (left > 0) {
            looper.idleFor(Duration.ofMillis(16))
            view.computeScroll()
            draw(view)
            left -= 16
        }
    }

    /** A quick swipe to the left from the chart's left edge, then a few frames: the fling runs. */
    private fun fling(view: MermaidView) {
        val y = view.height / 2f
        send(view, MotionEvent.ACTION_DOWN, 600f to y)
        send(view, MotionEvent.ACTION_MOVE, 500f to y)
        send(view, MotionEvent.ACTION_MOVE, 350f to y)
        send(view, MotionEvent.ACTION_MOVE, 200f to y)
        send(view, MotionEvent.ACTION_UP, 200f to y)
        frames(view, 32)
        val flung = view.diagramFit()!!.offsetX
        frames(view, 32)
        assertTrue("the fling runs", view.diagramFit()!!.offsetX != flung)
    }

    /** [call] during a fling, then time for it to end: the transform stays as [call] left it. */
    private fun assertStopsTheFling(view: MermaidView, call: () -> Unit) {
        fling(view)
        call()
        looper.idle()
        val scale = view.scale
        val offset = view.diagramFit()!!.offsetX
        frames(view, 3_000)
        assertEquals(scale, view.scale, 0.0)
        assertEquals("the fling stopped", offset, view.diagramFit()!!.offsetX, 0f)
    }

    @Test
    fun restoreZoomToAndResetZoomStopAFling() {
        val view = view(wide())
        val d = view.diagram!!
        assertStopsTheFling(view) { view.restoreViewport(MermaidViewportSnapshot(2.0, d.width / 2, d.height / 2)) }
        assertEquals(2.0, view.scale, 1e-9)
        assertStopsTheFling(view) { view.zoomTo(1.5) }
        assertEquals(1.5, view.scale, 1e-9)
        assertStopsTheFling(view) { view.resetZoom() }
        assertFalse(view.isTransformed)
        // With pan only, a zoom does nothing but still stops the fling, as in Compose.
        view.zoom = MermaidZoom.INLINE.withGestures(MermaidGestures.PAN)
        frames(view, 100)
        assertStopsTheFling(view) { view.zoomTo(2.0) }
    }
}

/**
 * Robolectric turns edge effects off (its shadow says the platform has animations off); this puts
 * back the stretch Android 12 and later draw, so a test can see an edge stretched and released.
 */
@Implements(EdgeEffect::class)
class StretchingEdgeEffect {
    @Implementation
    protected fun getCurrentEdgeEffectBehavior(): Int = 1 // EdgeEffect.TYPE_STRETCH, hidden
}
