package com.makeramen.merfolk.android

import android.app.Activity
import android.graphics.RenderNode
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import com.makeramen.merfolk.core.MermaidAdaptation
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidElement
import com.makeramen.merfolk.core.MermaidOptions
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidViewportSnapshot
import org.junit.Assert.fail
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
import kotlin.math.abs
import kotlin.random.Random

/**
 * MermaidView under seeded random sequences of touches (drags, pinches, taps, double taps, long
 * presses, idle time inside and past the double-tap timeout) interleaved with content changes (a
 * stream that grows, a new content id, a given diagram, a stream's diagrams given one by one as it
 * grows, a failure that keeps the last good diagram, `clear()`, a placeholder) and zoom calls from code asked before, with or after new content. After
 * every step the README's rules hold ("Gestures", above all "New content under a finger", and "Zoom
 * from code"): no tap or long press for a press on content since replaced, the first press on new
 * content is a first press, new content shows at its initial fit (or at the zoom or restore asked
 * with or for it) until the next finger down, a stretched edge springs back, and a stream that grows
 * keeps a tap or a long press, whether the view shows its source or is given its diagrams. Its twin for `Mermaid()` is merfolk-compose's GestureSequenceTest.
 *
 * `MERFOLK_GESTURE_SEQUENCES` runs more (or fewer) sequences, from seed `MERFOLK_GESTURE_SEED`; a
 * failing one prints its seed, its steps and the fewest of them that still fail.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-notnight-xhdpi", shadows = [StretchingEdgeEffect::class])
class GestureSequenceTest {
    private lateinit var activity: Activity
    private val looper get() = shadowOf(Looper.getMainLooper())
    private val asAuthored = MermaidOptions(MermaidAdaptation.AS_AUTHORED)
    private val tag = UUID.randomUUID().toString().take(8)
    private val density get() = activity.resources.displayMetrics.density

    /** Streams of wide left-to-right charts, each as its complete prefixes, line by line, all in the caches. */
    private lateinit var streams: List<List<String>>

    /** Diagrams a host already has (headless renders), for `setDiagram`. */
    private lateinit var given: List<MermaidDiagram>

    /** Each stream's diagrams, one a prefix, as a view showing it made them: one lineage a stream, for `setDiagram` one by one. */
    private lateinit var streamDiagrams: List<List<MermaidDiagram>>

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    }

    @Test
    fun randomTouchesAndContentChangesKeepTheGestureRules() {
        val count = System.getenv("MERFOLK_GESTURE_SEQUENCES")?.toIntOrNull() ?: SEQUENCES
        val first = System.getenv("MERFOLK_GESTURE_SEED")?.toLongOrNull() ?: 0L
        warmUp()
        for (seed in first until first + count) {
            val steps = generate(seed)
            val failure = run(steps) ?: continue
            fail(report(seed, steps, failure, minimise(steps, failure)))
        }
    }

    // The content.

    private fun chart(k: Int, nodes: Int, id: String): String =
        "flowchart LR\n" + (0 until nodes).joinToString("") { "  S${k}N$it[Step $it of $k] --> S${k}N${it + 1}[Step ${it + 1}]\n" } + "%% $id\n"

    /** Every stream's prefixes, shown once in a view laid out as the test's, so each comes from the caches; and the given diagrams. */
    private fun warmUp() {
        streams = (0 until 3).map { k ->
            // Each prefix complete and ending in a newline, so the next continues it.
            val lines = (0 until 9).map { "  S${k}N$it[Step $it of $k $tag] --> S${k}N${it + 1}[Step ${it + 1}]\n" }
            (5..lines.size).map { "flowchart LR\n" + lines.take(it).joinToString("") }
        }
        val view = newView()
        streamDiagrams = streams.mapIndexed { k, prefixes ->
            prefixes.map { p ->
                val before = view.diagram
                // A content id a stream, so each stream's diagrams share a lineage of their own.
                view.setSource(p, true, "warm$k")
                waitFor("warm-up render") { view.state is MermaidState.Ready && view.diagram !== before }
                view.diagram!!
            }
        }
        given = (0 until 2).map { MermaidDiagram.renderBlocking(activity, chart(10 + it, 6, "$tag given"), options = asAuthored) }
    }

    private fun newView(): MermaidView {
        val frame = FrameLayout(activity)
        val view = MermaidView(activity)
        view.options = asAuthored
        frame.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, HEIGHT))
        activity.setContentView(frame)
        looper.idle()
        return view
    }

    /** Runs the main looper's due work, with no time passing, until [condition] or 20 s of real time. */
    private fun waitFor(what: String, seconds: Long = 20, condition: () -> Boolean): Boolean {
        val deadline = System.nanoTime() + seconds * 1_000_000_000L
        while (!condition() && System.nanoTime() < deadline) {
            looper.idle()
            Thread.sleep(1)
        }
        looper.idle()
        if (seconds >= 20 && !condition()) fail("timed out waiting for $what")
        return condition()
    }

    // The steps.

    private sealed interface Step

    // Touches. Down, Move, Up, Cancel, SecondDown and SecondUp are one event each; Tap, DoubleTap and
    // LongPress a whole touch; Idle lets time pass (frames drawn), with a finger down or not.
    private data class Down(val x: Float, val y: Float) : Step
    private data class Move(val dx: Float, val dy: Float) : Step
    private data object Up : Step
    private data object Cancel : Step
    private data class SecondDown(val x: Float, val y: Float) : Step
    private data object SecondUp : Step
    private data class Tap(val x: Float, val y: Float) : Step
    private data class DoubleTap(val x: Float, val y: Float) : Step
    private data class LongPress(val x: Float, val y: Float) : Step
    private data class Idle(val ms: Long) : Step

    // Content. Grow: the stream's next prefix, the same content id (or the same text, now complete).
    // Stream: a new content id, a stream's first prefix, from the caches. Given: setDiagram. Fail: an
    // edit of the same content that fails, keeping the last good diagram. Placeholder: a new content
    // id whose source is in no cache, its render held until Land. GivenStream: setDiagram with a
    // stream's first diagram; GivenGrow: with its next, the same content (README, "Keeping the transform").
    private data class Grow(val complete: Boolean) : Step
    private data class Stream(val k: Int) : Step
    private data class Given(val i: Int) : Step
    private data class GivenStream(val k: Int) : Step
    private data object GivenGrow : Step
    private data object Fail : Step
    private data object Clear : Step
    private data object Placeholder : Step
    private data object Land : Step

    // Zoom from code, alone or in the same handler as new content (With).
    private data class Zoom(val scale: Double) : Step
    private data class Restore(val snapshot: MermaidViewportSnapshot) : Step
    private data object Reset : Step
    private data class With(val content: Step, val call: Step) : Step

    /** What the content is, as far as the generator needs to know. */
    private enum class Kind { NONE, STREAM, GIVEN, GIVEN_STREAM, HELD, LANDED }

    private fun generate(seed: Long): List<Step> {
        val r = Random(seed)
        val steps = ArrayList<Step>()
        var fingers = 0
        var kind = Kind.STREAM
        var prefix = 0
        var complete = true
        var givenStream = 0
        steps += Stream(r.nextInt(streams.size))
        fun x() = 20f + r.nextFloat() * (WIDTH - 40f)
        fun y() = 120f + r.nextFloat() * (HEIGHT - 240f)
        fun content(): Step? {
            val options = ArrayList<Step>()
            if (kind == Kind.STREAM && (prefix < streams[0].size - 1 || !complete)) repeat(4) { options += Grow(r.nextInt(3) != 0) }
            options += Stream(r.nextInt(streams.size))
            options += Given(r.nextInt(given.size))
            options += GivenStream(r.nextInt(streams.size))
            if (kind == Kind.GIVEN_STREAM && prefix < streams[0].size - 1) repeat(3) { options += GivenGrow }
            if (kind == Kind.STREAM) options += Fail
            if (kind != Kind.NONE) options += Clear
            options += Placeholder
            if (kind == Kind.HELD) repeat(3) { options += Land }
            return options[r.nextInt(options.size)]
        }
        fun call(): Step = when (r.nextInt(3)) {
            0 -> Zoom(listOf(1.5, 2.0, 2.5, 3.0)[r.nextInt(4)])
            1 -> Restore(MermaidViewportSnapshot(listOf(1.5, 2.0, 3.0)[r.nextInt(3)], 50.0 + r.nextInt(1500), 10.0 + r.nextInt(80)))
            else -> Reset
        }
        fun track(step: Step) {
            when (step) {
                is Down -> fingers = 1
                is SecondDown -> fingers = 2
                SecondUp -> fingers = 1
                Up, Cancel -> fingers = 0
                is Grow -> if (prefix < streams[0].size - 1) {
                    prefix++
                    complete = step.complete
                } else {
                    complete = true
                }
                is Stream -> {
                    kind = Kind.STREAM
                    prefix = 0
                    complete = true
                }
                is Given -> kind = Kind.GIVEN
                is GivenStream -> if (kind != Kind.GIVEN_STREAM || givenStream != step.k) {
                    kind = Kind.GIVEN_STREAM
                    givenStream = step.k
                    prefix = 0
                }
                GivenGrow -> prefix++
                Clear -> kind = Kind.NONE
                Placeholder -> kind = Kind.HELD
                Land -> kind = Kind.LANDED
                is With -> track(step.content)
                else -> {}
            }
        }
        val length = 20 + r.nextInt(20)
        while (steps.size < length) {
            val roll = r.nextInt(100)
            val step: Step? = if (fingers == 0) {
                when {
                    roll < 14 -> Tap(x(), y())
                    roll < 19 -> DoubleTap(x(), y())
                    roll < 24 -> LongPress(x(), y())
                    roll < 36 -> Down(x(), y())
                    roll < 48 -> Idle(listOf(50L, 150L, 250L, 350L, 600L, 1200L)[r.nextInt(6)])
                    roll < 74 -> content()
                    roll < 88 -> call()
                    else -> content()?.takeIf { it !is Grow && it !is Fail && it !is Land && it !is GivenGrow }?.let { With(it, call()) }
                }
            } else {
                when {
                    roll < 30 -> Move((r.nextFloat() - 0.5f) * 240f, (r.nextFloat() - 0.5f) * 60f)
                    roll < 36 -> if (fingers == 1) SecondDown(x(), y()) else SecondUp
                    roll < 50 -> Up
                    roll < 53 -> Cancel
                    roll < 62 -> Idle(listOf(50L, 150L, 350L, 800L)[r.nextInt(4)])
                    roll < 86 -> content()
                    roll < 94 -> call()
                    else -> content()?.takeIf { it !is Grow && it !is Fail && it !is Land && it !is GivenGrow }?.let { With(it, call()) }
                }
            }
            if (step != null) {
                steps += step
                track(step)
            }
        }
        return steps
    }

    // Running them.

    private class Failure(val step: Int, val message: String)

    private fun run(steps: List<Step>): Failure? {
        val run = Run()
        try {
            for ((i, step) in steps.withIndex()) {
                run.at = i
                run.apply(step)
                run.check()
                run.problem?.let { return Failure(i, it) }
            }
            run.at = steps.size
            run.finish()
            return run.problem?.let { Failure(steps.size, it) }
        } catch (e: AssertionError) {
            return Failure(run.at, e.message ?: e.toString())
        } finally {
            run.close()
        }
    }

    /** The shortest prefix that fails, then each step left out in turn while it still fails. */
    private fun minimise(steps: List<Step>, failure: Failure): List<Step> {
        var shortest = steps.take(failure.step + 1)
        if (run(shortest) == null) return steps
        var i = 1 // the first step sets the content
        var runs = 0
        while (i < shortest.size && runs < 120) {
            val without = shortest.filterIndexed { j, _ -> j != i }
            runs++
            if (run(without) != null) shortest = without else i++
        }
        return shortest
    }

    private fun report(seed: Long, steps: List<Step>, failure: Failure, shortest: List<Step>): String = buildString {
        append("seed ").append(seed).append(", step ").append(failure.step).append(": ").append(failure.message).append('\n')
        append("Rerun with MERFOLK_GESTURE_SEED=").append(seed).append(" MERFOLK_GESTURE_SEQUENCES=1.\nSteps:\n")
        steps.forEachIndexed { i, s -> append("  ").append(i).append(": ").append(s).append('\n') }
        append("Fewest steps that still fail (").append(run(shortest)?.message ?: "passes alone").append("):\n")
        shortest.forEachIndexed { i, s -> append("  ").append(i).append(": ").append(s).append('\n') }
    }

    /** What the view must show once a diagram is on screen, until the next finger down on one. */
    private sealed interface Expect

    /** The initial fit: not transformed. */
    private data object Fit : Expect

    /** A zoom from code: this scale (the centre is not checked). */
    private data class Scaled(val scale: Double) : Expect

    /** A restore: its scale, and its centre clamped to the diagram's edges. */
    private data class Restored(val snapshot: MermaidViewportSnapshot) : Expect

    /**
     * A restore, then a zoom about the centre it put in the middle (README, "Zoom from code": the
     * outcome the same calls give on screen): the zoom's scale, and the restore's centre clamped at
     * the restore's scale, then at the zoom's.
     */
    private data class RestoredZoomed(val snapshot: MermaidViewportSnapshot, val scale: Double) : Expect

    /** One touch, from its first finger down to its last finger up, and what it was heard as. */
    private class Press(val step: Int, val gen: Int, val diagram: MermaidDiagram?, val downAt: Long, val first: Boolean) {
        var upAt = -1L
        var moved = false
        var twoFingers = false
        var cancelled = false

        /** New content (not a stream that grows) came while it could still be heard. */
        var interrupted = false

        /** Another finger down came within its double-tap timeout. */
        var followed = false
        var taps = 0
        var longPresses = 0
        var checked = false

        val still: Boolean get() = !moved && !twoFingers && !cancelled
    }

    private inner class Run {
        var at = 0
        var problem: String? = null
        val view = newView()
        var fingers = 0
        var x0 = 0f
        var y0 = 0f
        var x1 = 0f
        var y1 = 0f
        var downTime = 0L

        /** Which content is on screen: a new number for each new content (a stream that grows keeps it). */
        var gen = 0

        /** No content since the view was made or cleared: what waits for a diagram is kept for the next. */
        var fresh = true
        var kind = Kind.NONE
        var stream = 0
        var prefix = 0
        var complete = true
        var shownGiven: MermaidDiagram? = null
        var expect: Expect? = Fit

        /** A finger is down on a diagram and its gesture has not been ended by new content. */
        var live = false
        val presses = ArrayList<Press>()
        var latch: CountDownLatch? = null

        init {
            view.onTap = { heard("onTap", it.element, null, it.x, it.y) }
            view.onBackgroundTap = { heard("onBackgroundTap", null, it.diagram, it.x, it.y) }
            view.onLongPress = { heard("onLongPress", it.element, it.diagram, it.x, it.y) }
        }

        private fun problem(message: String) {
            if (problem == null) problem = message
        }

        private fun heard(name: String, element: MermaidElement?, diagram: MermaidDiagram?, x: Double, y: Double) {
            val p = presses.lastOrNull() ?: return problem("$name with no touch")
            val what = "$name at (${x.toInt()}, ${y.toInt()}) ${SystemClock.uptimeMillis() - p.downAt} ms after the down"
            val d = view.diagram
            when {
                p.diagram == null -> problem("$what for the touch of step ${p.step}, which began with no diagram")
                p.gen != gen -> problem("$what for the touch of step ${p.step}, on content since replaced")
                d == null -> problem("$what with no diagram on screen")
                diagram != null && diagram !== d -> problem("$what gave another diagram than the one on screen")
                element != null && d.elements.none { it === element } -> problem("$what gave an element not in the diagram on screen")
                p.longPresses > 0 -> problem("$what after a long press, in the touch of step ${p.step}")
                // Once a second finger is down the gesture is a pinch to its end.
                name != "onLongPress" && p.twoFingers -> problem("$what for the touch of step ${p.step}, which had a second finger")
                name != "onLongPress" && p.taps > 0 -> problem("a second tap for the touch of step ${p.step}")
            }
            if (name == "onLongPress") p.longPresses++ else p.taps++
        }

        fun close() {
            release()
        }

        // Touch events.

        private fun send(action: Int, vararg points: Pair<Float, Float>) {
            val properties = Array(points.size) { i -> MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER } }
            val coords = Array(points.size) { i -> MotionEvent.PointerCoords().apply { x = points[i].first; y = points[i].second; pressure = 1f; size = 1f } }
            val now = SystemClock.uptimeMillis()
            if (action == MotionEvent.ACTION_DOWN) downTime = now
            val e = MotionEvent.obtain(downTime, now, action, points.size, properties, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
            // Through the parent, as the window delivers it: a view that does not take a touch's down
            // (no diagram, and not clickable) hears nothing more of that touch.
            (view.parent as ViewGroup).dispatchTouchEvent(e)
            e.recycle()
            advance(16)
        }

        private fun points(): Array<Pair<Float, Float>> = if (fingers == 2) arrayOf(x0 to y0, x1 to y1) else arrayOf(x0 to y0)

        /** Lets [ms] pass, a frame drawn every 48 ms, as a hardware-accelerated window does (a stretched edge animates only there). */
        private fun advance(ms: Long) {
            var left = ms
            var sinceDraw = 0L
            while (left > 0) {
                val step = minOf(16L, left)
                looper.idleFor(Duration.ofMillis(step))
                left -= step
                sinceDraw += step
                if (sinceDraw >= 48 || left == 0L) {
                    draw()
                    sinceDraw = 0
                }
            }
        }

        private fun draw() {
            view.computeScroll()
            val node = RenderNode("frame")
            node.setPosition(0, 0, view.width, view.height)
            val canvas = node.beginRecording()
            view.draw(canvas)
            node.endRecording()
        }

        private fun down(x: Float, y: Float) {
            val now = SystemClock.uptimeMillis()
            val prev = presses.lastOrNull()
            if (prev != null) {
                if (now < prev.downAt + TAP_WINDOW) prev.followed = true
                resolve(prev)
            }
            // A first press: the last touch was on other content, or ended long enough ago (past the
            // double-tap timeout, and past any fling or zoom animation it began).
            val first = prev == null || prev.gen != gen ||
                (prev.upAt >= 0 && now - prev.upAt > DOUBLE_TAP_TIMEOUT + 50 && prev.still) ||
                (prev.upAt >= 0 && now - prev.upAt > 5_000)
            val d = view.diagram
            presses += Press(at, gen, d, now, first)
            x0 = x
            y0 = y
            fingers = 1
            if (d != null) {
                // From here the user moves the diagram: nothing is expected of it until a call or new content.
                expect = null
                live = true
            }
            send(MotionEvent.ACTION_DOWN, x to y)
        }

        private fun up() {
            if (fingers == 2) secondUp()
            send(MotionEvent.ACTION_UP, x0 to y0)
            fingers = 0
            live = false
            presses.last().upAt = SystemClock.uptimeMillis()
        }

        private fun secondUp() {
            send(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), x0 to y0, x1 to y1)
            fingers = 1
        }

        fun apply(step: Step) {
            when (step) {
                is Down -> if (fingers == 0) down(step.x, step.y)
                is Move -> if (fingers > 0) {
                    x0 = (x0 + step.dx).coerceIn(1f, WIDTH - 1f)
                    y0 = (y0 + step.dy).coerceIn(1f, HEIGHT - 1f)
                    if (fingers == 2) {
                        x1 = (x1 - step.dx).coerceIn(1f, WIDTH - 1f)
                        y1 = (y1 - step.dy).coerceIn(1f, HEIGHT - 1f)
                    }
                    presses.last().moved = true
                    send(MotionEvent.ACTION_MOVE, *points())
                }
                Up -> if (fingers > 0) up()
                Cancel -> if (fingers > 0) {
                    send(MotionEvent.ACTION_CANCEL, *points())
                    fingers = 0
                    live = false
                    presses.last().cancelled = true
                    presses.last().upAt = SystemClock.uptimeMillis()
                }
                is SecondDown -> if (fingers == 1) {
                    x1 = step.x
                    y1 = step.y
                    fingers = 2
                    presses.last().twoFingers = true
                    send(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), x0 to y0, x1 to y1)
                }
                SecondUp -> if (fingers == 2) secondUp()
                is Tap -> if (fingers == 0) {
                    down(step.x, step.y)
                    advance(24)
                    up()
                }
                is DoubleTap -> if (fingers == 0) {
                    down(step.x, step.y)
                    up()
                    advance(80)
                    down(step.x + 6f, step.y + 4f)
                    up()
                }
                is LongPress -> if (fingers == 0) {
                    down(step.x, step.y)
                    advance(LONG_PRESS_HOLD)
                    up()
                }
                is Idle -> advance(step.ms)
                is With -> {
                    if (content(step.content)) call(step.call)
                }
                is Zoom, is Restore, Reset -> call(step)
                else -> content(step)
            }
            // What the view posted for this turn of the main loop (a zoom waiting for the diagram), with no time passing.
            looper.idle()
        }

        /** Applies a content step, if it applies to what is shown; true when it did. */
        private fun content(step: Step): Boolean {
            // A held render goes with its content: the next content takes its place.
            if (step != Land && step !is Grow && step != Fail && step != GivenGrow) release()
            when (step) {
                is Grow -> {
                    if (kind != Kind.STREAM) return false
                    val last = streams[stream].size - 1
                    if (prefix == last && complete) return false
                    val before = view.diagram
                    if (prefix < last) {
                        prefix++
                        complete = step.complete
                    } else {
                        complete = true
                    }
                    view.setSource(streams[stream][prefix], complete, "c$gen")
                    // From the caches when complete; else rendered at once, with no time passing.
                    waitFor("the grown diagram", seconds = 5) { view.diagram !== before }
                    // The same content: a touch in progress goes on, and so does a waiting tap.
                }
                is Stream -> {
                    newContent()
                    kind = Kind.STREAM
                    stream = step.k
                    prefix = 0
                    complete = true
                    view.setSource(streams[stream][0], true, "c$gen")
                    if (view.state !is MermaidState.Ready) problem("a stream's first prefix was not ready from the caches: ${view.state}")
                }
                is Given -> {
                    val d = given[step.i]
                    if (kind == Kind.GIVEN && shownGiven === d) return false
                    newContent()
                    kind = Kind.GIVEN
                    shownGiven = d
                    view.setDiagram(d)
                }
                is GivenStream -> {
                    // The stream given already: not new content, and nothing to do.
                    if (kind == Kind.GIVEN_STREAM && stream == step.k) return false
                    newContent()
                    kind = Kind.GIVEN_STREAM
                    stream = step.k
                    prefix = 0
                    view.setDiagram(streamDiagrams[stream][0])
                    if (view.diagram !== streamDiagrams[stream][0]) problem("setDiagram did not show the stream's diagram")
                }
                GivenGrow -> {
                    if (kind != Kind.GIVEN_STREAM || prefix == streams[stream].size - 1) return false
                    prefix++
                    view.setDiagram(streamDiagrams[stream][prefix])
                    // The same stream's next diagram is the same content: a touch in progress goes on,
                    // a waiting tap too, and what a call asked stays.
                }
                Fail -> {
                    if (kind != Kind.STREAM) return false
                    val before = view.diagram
                    view.setSource(streams[stream][prefix].replace("flowchart LR", "flowchar LR"), true, "c$gen")
                    waitFor("the failure", seconds = 5) { view.state is MermaidState.Failed }
                    if ((view.state as? MermaidState.Failed)?.lastGood !== before) problem("the failure did not keep the last good diagram: ${view.state}")
                    // An edit of the same content: the README does not say a touch in progress outlives
                    // it, so none is expected to be heard (nor not heard).
                    interrupt()
                }
                Clear -> {
                    if (kind == Kind.NONE) return false
                    newContent()
                    kind = Kind.NONE
                    fresh = true
                    view.clear()
                }
                Placeholder -> {
                    newContent()
                    kind = Kind.HELD
                    hold()
                    view.setSource(chart(20, 6, UUID.randomUUID().toString()), true, "c$gen")
                    if (view.state !is MermaidState.Placeholder) problem("an uncached source did not show a placeholder: ${view.state}")
                }
                Land -> {
                    if (kind != Kind.HELD) return false
                    release()
                    kind = Kind.LANDED
                    waitFor("the held render") { view.state is MermaidState.Ready }
                }
                else -> return false
            }
            return true
        }

        /** New content (other than a stream that grows): a new number; what a gesture or a call did goes. */
        private fun newContent() {
            interrupt()
            gen++
            live = false
            // New content drops what waits for a diagram and starts at its initial fit, except a fresh
            // view's first content, which keeps what waits.
            if (!fresh) expect = Fit
            fresh = false
        }

        /** A tap still waiting or a long press still held will not be heard, and need not be. */
        private fun interrupt() {
            val p = presses.lastOrNull() ?: return
            val now = SystemClock.uptimeMillis()
            if (p.upAt < 0 || now < p.downAt + TAP_WINDOW) p.interrupted = true
        }

        private fun call(step: Step) {
            val shown = view.diagram != null
            when (step) {
                is Zoom -> view.zoomTo(step.scale)
                is Restore -> view.restoreViewport(step.snapshot)
                Reset -> view.resetZoom()
                else -> return
            }
            if (fingers > 0 && live) {
                // The gesture goes on after the call, and moves the diagram again.
                expect = null
                return
            }
            expect = when (step) {
                Reset -> Fit
                is Restore -> Restored(step.snapshot)
                // On a restore (waiting or on screen, which the view applies again at each new size):
                // about the restore's clamped centre. On a zoom already on a restore, the view applies
                // the restore and the last zoom again at a new size, so only the scale is checked.
                is Zoom -> (expect as? Restored)?.let { RestoredZoomed(it.snapshot, step.scale) } ?: Scaled(step.scale)
                else -> expect
            }
        }

        private fun hold() {
            val l = CountDownLatch(1)
            latch = l
            RenderFaults.inject = { if (it == RenderFaults.PARSE || it == RenderFaults.LAYOUT) l.await(20, TimeUnit.SECONDS) }
        }

        private fun release() {
            RenderFaults.inject = null
            latch?.countDown()
            latch = null
        }

        // Checks.

        fun check() {
            checkExpect()
            presses.lastOrNull()?.let { if (SystemClock.uptimeMillis() >= it.downAt + TAP_WINDOW) resolve(it) }
        }

        private fun checkExpect() {
            val d = view.diagram ?: return
            val e = expect ?: return
            when (e) {
                Fit -> if (view.isTransformed) problem("moved from the initial fit (scale ${view.scale}) with no gesture or call since the content came")
                is Scaled -> if (!view.isTransformed || abs(view.scale - e.scale) > 1e-6) problem("at scale ${view.scale}, not the ${e.scale} asked")
                is Restored -> {
                    val fit = view.diagramFit() ?: return
                    if (!view.isTransformed || abs(view.scale - e.snapshot.scale) > 1e-6) return problem("at scale ${view.scale}, not the restored ${e.snapshot.scale}")
                    val w = view.width.toFloat()
                    val h = view.height.toFloat()
                    val cx = clamp(e.snapshot.centerX, d.width, w, fit.scale)
                    val cy = clamp(e.snapshot.centerY, d.height, h, fit.scale)
                    val atX = fit.toDiagramX(w / 2f)
                    val atY = fit.toDiagramY(h / 2f)
                    if (abs(atX - cx) > 1.0 || abs(atY - cy) > 1.0) problem("centred on ($atX, $atY), not the restored ($cx, $cy)")
                }
                is RestoredZoomed -> {
                    val fit = view.diagramFit() ?: return
                    if (!view.isTransformed || abs(view.scale - e.scale) > 1e-6) return problem("at scale ${view.scale}, not the ${e.scale} asked after the restore")
                    val w = view.width.toFloat()
                    val h = view.height.toFloat()
                    val r = (e.snapshot.scale * density).toFloat()
                    val cx = clamp(clamp(e.snapshot.centerX, d.width, w, r), d.width, w, fit.scale)
                    val cy = clamp(clamp(e.snapshot.centerY, d.height, h, r), d.height, h, fit.scale)
                    val atX = fit.toDiagramX(w / 2f)
                    val atY = fit.toDiagramY(h / 2f)
                    if (abs(atX - cx) > 1.0 || abs(atY - cy) > 1.0) problem("centred on ($atX, $atY), not the restored ($cx, $cy) zoomed about")
                }
            }
        }

        /** A press the README promises is heard: a still tap or long press on a diagram, as a first press, with nothing but a stream that grows coming meanwhile. */
        private fun resolve(p: Press) {
            if (p.checked || p.upAt < 0) return
            p.checked = true
            if (p.diagram == null || !p.still || !p.first || p.interrupted) return
            val held = p.upAt - p.downAt
            when {
                held < TAP_HOLD_MAX && !p.followed -> if (p.taps != 1 || p.longPresses != 0) {
                    problem("the tap of step ${p.step} was heard as ${p.taps} taps and ${p.longPresses} long presses")
                }
                held >= LONG_PRESS_HOLD -> if (p.longPresses != 1 || p.taps != 0) {
                    problem("the long press of step ${p.step} was heard as ${p.taps} taps and ${p.longPresses} long presses")
                }
            }
        }

        /** Every finger up, time for a waiting tap, a fling and a stretched edge to end: each has. */
        fun finish() {
            if (fingers > 0) up()
            advance(4_000)
            presses.lastOrNull()?.let { resolve(it) }
            checkExpect()
            if (!view.edgesAtRest) problem("an edge is still stretched after 4 s")
        }
    }

    /** [c], clamped so the view shows no space past the diagram's edges, or the middle where it fits. */
    private fun clamp(c: Double, size: Double, view: Float, scale: Float): Double {
        val half = view / 2.0 / scale
        return if (size * scale > view) c.coerceIn(half, size - half) else size / 2
    }

    private companion object {
        const val SEQUENCES = 500
        const val WIDTH = 720f
        const val HEIGHT = 600
        const val DOUBLE_TAP_TIMEOUT = 300L

        /** A tap is confirmed by then (the double-tap timeout from its down, and some). */
        const val TAP_WINDOW = DOUBLE_TAP_TIMEOUT + 150L

        /** A press held less than this is a tap; at least [LONG_PRESS_HOLD], a long press. */
        const val TAP_HOLD_MAX = 150L
        const val LONG_PRESS_HOLD = 800L
    }
}
