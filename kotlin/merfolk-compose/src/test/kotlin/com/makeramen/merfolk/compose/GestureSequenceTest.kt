package com.makeramen.merfolk.compose

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.makeramen.merfolk.android.renderBlocking
import com.makeramen.merfolk.core.MermaidAdaptation
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidElement
import com.makeramen.merfolk.core.MermaidOptions
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidViewportSnapshot
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Collections
import java.util.IdentityHashMap
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.random.Random

/**
 * `Mermaid()` under seeded random sequences of touches (drags, pinches, taps, double taps, long
 * presses, idle time inside and past the double-tap timeout) interleaved with content changes (a
 * stream that grows, a new content id, a given diagram, a failure that keeps the last good diagram, a
 * given placeholder, a source in no cache, no `Mermaid()` at all for a while) and zoom calls on a
 * hoisted `MermaidViewportState` asked before, with or after new content, as merfolk-android's
 * GestureSequenceTest does for `MermaidView`. After every step the README's rules hold ("Gestures",
 * above all "New content under a finger", and "Zoom from code"): no tap or long press for a press on
 * content since replaced, the first press on new content is a first press, new content shows at its
 * initial fit (or at the zoom or restore asked with it, for it, or while no diagram showed) until the
 * next finger down, and a stream that grows keeps a tap or a long press. The View's twin also checks a
 * stretched edge springs back; Compose's overscroll effect is not visible to a test here.
 *
 * `MERFOLK_GESTURE_SEQUENCES` runs more (or fewer) sequences, from seed `MERFOLK_GESTURE_SEED`; a
 * failing one prints its seed, its steps and the fewest of them that still fail.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class GestureSequenceTest {
    @get:Rule
    val compose = createComposeRule()

    private val asAuthored = MermaidOptions(MermaidAdaptation.AS_AUTHORED)
    private val tag = UUID.randomUUID().toString().take(8)
    private val density = RuntimeEnvironment.getApplication().resources.displayMetrics.density

    /** merfolk-android's internal test hook, set by reflection, to hold a render. */
    private val faults = Class.forName("com.makeramen.merfolk.android.RenderFaults").getField("inject")

    /** Streams of wide left-to-right charts, each as its complete prefixes, line by line, all in the caches. */
    private lateinit var streams: List<List<String>>

    /** Diagrams a host already has (headless renders: each its own content), for `Mermaid(MermaidState.Ready(d))`. */
    private lateinit var given: List<MermaidDiagram>

    // What the one composition shows, set by each step: nothing, a source, or a given state.
    private var visible by mutableStateOf(true)
    private var source by mutableStateOf("")
    private var complete by mutableStateOf(true)
    private var contentId by mutableStateOf<Any?>(null)
    private var givenState by mutableStateOf<MermaidState?>(null)
    private var viewport by mutableStateOf(MermaidViewportState())

    /** The run in progress, which hears the handlers. */
    private var run: Run? = null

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

    /**
     * The fewest steps of sequences a nightly run failed on, kept so each runs on every change. Seed
     * 58588 (2026-12-04): a press right after a pinch, down and up within a pixel of where the pinch's
     * first finger lifted, is a tap of its own, which the check took for one of the pinch.
     * The next four caught a tap waiting on a held second press. Its timeout can fire after new
     * content is requested but before the frame that replaces the diagram.
     */
    @Test
    fun sequencesTheNightlyRunFoundKeepTheGestureRules() {
        warmUp()
        val found = mapOf(
            58588L to listOf(
                Stream(1), Down(151.51826f, 194.61462f), Move(8.666139f, 5.635997f), Move(107.73772f, 18.01717f),
                SecondDown(154.08911f, 391.07605f), Up, Down(267.4496f, 218.04651f),
            ),
            69990L to listOf(
                Stream(2), Tap(55.898083f, 283.95917f), Restore(MermaidViewportSnapshot(3.0, 825.0, 69.0)),
                Down(431.06128f, 416.61972f), Idle(50), Move(12.831488f, 27.130705f),
                Restore(MermaidViewportSnapshot(3.0, 1252.0, 34.0)), Idle(350), With(Given(0), Reset),
            ),
            99316L to listOf(
                Stream(2), Given(1), Down(629.6446f, 447.49756f), Up, Fail, Down(364.19446f, 424.79462f),
                Given(1), Idle(350), Move(-1.7311907f, 23.662434f), Idle(50), Given(0),
            ),
            103895L to listOf(
                Stream(2), Tap(680.232f, 295.85327f), Tap(167.39143f, 160.14694f), Down(602.88684f, 210.519f),
                Fail, Restore(MermaidViewportSnapshot(3.0, 1195.0, 67.0)), Idle(350), Idle(50), Placeholder,
            ),
            129366L to listOf(
                Stream(1), Given(1), Tap(446.89978f, 210.49301f), Idle(150), Down(530.7634f, 370.15836f),
                Zoom(1.5), With(Given(1), Zoom(1.5)), Idle(50), Idle(350), Given(0),
            ),
        )
        for ((seed, steps) in found) run(steps)?.let { fail("seed $seed's fewest steps, step ${it.step}: ${it.message}") }
    }

    @Test
    fun tapsAtTheSamePointBelongToTheirOwnPress() {
        warmUp()
        val tap = Tap(300f, 200f)
        run(listOf(Stream(0), tap, Idle(600), tap, Idle(600), Given(0), tap))
            ?.let { fail("step ${it.step}: ${it.message}") }
    }

    // The content.

    private fun chart(k: Int, nodes: Int, id: String): String =
        "flowchart LR\n" + (0 until nodes).joinToString("") { "  S${k}N$it[Step $it of $k] --> S${k}N${it + 1}[Step ${it + 1}]\n" } + "%% $id\n"

    /** One composition for the whole test; every stream's prefixes shown once, so each comes from the caches. */
    private fun warmUp() {
        // A cold first render on Robolectric is slow (the JIT, the first fonts): warm up first.
        given = (0 until 2).map { MermaidDiagram.renderBlocking(RuntimeEnvironment.getApplication(), chart(10 + it, 6, "$tag given"), options = asAuthored) }
        streams = (0 until 3).map { k ->
            // Each prefix complete and ending in a newline, so the next continues it.
            val lines = (0 until 9).map { "  S${k}N$it[Step $it of $k $tag] --> S${k}N${it + 1}[Step ${it + 1}]\n" }
            (5..lines.size).map { "flowchart LR\n" + lines.take(it).joinToString("") }
        }
        var warm: MermaidState? = null
        source = streams[0][0]
        compose.setContent {
            // A timeout can fire between requesting new content and the frame that applies it.
            // Keep a single record of the applied generation across both call sites and Hide.
            val applied by rememberUpdatedState(run?.gen)
            if (visible) {
                val v = viewport
                val modifier = Modifier.fillMaxWidth().height(HEIGHT_DP.dp)
                val g = givenState
                if (g == null) {
                    Mermaid(
                        source, modifier, isComplete = complete, contentId = contentId, options = asAuthored, viewportState = v,
                        onTap = { run?.heard(applied, "onTap", it.element, null, it.x, it.y) },
                        onBackgroundTap = { run?.heard(applied, "onBackgroundTap", null, it.diagram, it.x, it.y) },
                        onLongPress = { run?.heard(applied, "onLongPress", it.element, it.diagram, it.x, it.y) },
                        onStateChange = {
                            warm = it
                            run?.stateChanged(it)
                        },
                    )
                } else {
                    Mermaid(
                        g, modifier, viewportState = v,
                        onTap = { run?.heard(applied, "onTap", it.element, null, it.x, it.y) },
                        onBackgroundTap = { run?.heard(applied, "onBackgroundTap", null, it.diagram, it.x, it.y) },
                        onLongPress = { run?.heard(applied, "onLongPress", it.element, it.diagram, it.x, it.y) },
                    )
                }
            }
        }
        for (prefixes in streams) {
            for (p in prefixes) {
                val before = (warm as? MermaidState.Ready)?.diagram
                compose.runOnIdle {
                    source = p
                    contentId = "warm"
                }
                compose.waitForIdle()
                compose.waitUntil(20_000) { (warm as? MermaidState.Ready)?.diagram.let { it != null && it !== before } }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    // The steps.

    private sealed interface Step

    // Touches. Down, Move, Up, Cancel, SecondDown and SecondUp are one event each; Tap, DoubleTap and
    // LongPress a whole touch; Idle lets time pass, with a finger down or not.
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
    // Stream: a new content id, a stream's first prefix, from the caches. Given: Mermaid(state) with a
    // diagram. Fail: an edit of the same content that fails (a source), or a Failed state with the
    // diagram as its last good one (given), either keeping the last good diagram. Placeholder: a given
    // placeholder. Uncached: a new content id whose source is in no cache, rendered when it is (Land
    // waits for it). Hide: no Mermaid() shows the viewport state.
    private data class Grow(val complete: Boolean) : Step
    private data class Stream(val k: Int) : Step
    private data class Given(val i: Int) : Step
    private data object Fail : Step
    private data object Placeholder : Step
    private data object Uncached : Step
    private data object Land : Step
    private data object Hide : Step

    // Zoom from code, alone or in the same handler as new content (With).
    private data class Zoom(val scale: Double) : Step
    private data class Restore(val snapshot: MermaidViewportSnapshot) : Step
    private data object Reset : Step
    private data class With(val content: Step, val call: Step) : Step

    /** What the content is, as far as the generator needs to know. */
    private enum class Kind { STREAM, GIVEN, NONE, UNCACHED, UNCACHED_LANDED }

    private fun generate(seed: Long): List<Step> {
        val r = Random(seed)
        val steps = ArrayList<Step>()
        var fingers = 0
        var kind = Kind.STREAM
        var prefix = 0
        var complete = true
        steps += Stream(r.nextInt(streams.size))
        fun x() = 20f + r.nextFloat() * (WIDTH - 40f)
        fun y() = 120f + r.nextFloat() * (HEIGHT - 240f)
        fun content(): Step {
            val options = ArrayList<Step>()
            if (kind == Kind.STREAM && (prefix < streams[0].size - 1 || !complete)) repeat(4) { options += Grow(r.nextInt(3) != 0) }
            options += Stream(r.nextInt(streams.size))
            options += Given(r.nextInt(given.size))
            options += Given(r.nextInt(given.size))
            if (kind == Kind.STREAM || kind == Kind.GIVEN) options += Fail
            options += Placeholder
            options += Uncached
            options += Hide
            if (kind == Kind.UNCACHED) repeat(2) { options += Land }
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
                Placeholder, Hide -> kind = Kind.NONE
                Uncached -> kind = Kind.UNCACHED
                Land -> kind = Kind.UNCACHED_LANDED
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
                    else -> content().takeIf { it !is Grow && it !is Fail && it !is Land }?.let { With(it, call()) }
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
                    else -> content().takeIf { it !is Grow && it !is Fail && it !is Land }?.let { With(it, call()) }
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
        val r = Run()
        run = r
        try {
            for ((i, step) in steps.withIndex()) {
                r.at = i
                r.apply(step)
                r.check()
                r.problem?.let { return Failure(i, it) }
            }
            r.at = steps.size
            r.finish()
            return r.problem?.let { Failure(steps.size, it) }
        } catch (e: AssertionError) {
            return Failure(r.at, e.message ?: e.toString())
        } finally {
            // A run that stopped early leaves no finger down for the next.
            r.liftAll()
            run = null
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

    /** What the composable must show once a diagram is laid out, until the next finger down on one. */
    private sealed interface Expect

    /** The initial fit: not transformed. */
    private data object Fit : Expect

    /** A zoom from code: this scale (the centre is not checked). */
    private data class Scaled(val scale: Double) : Expect

    /** A restore: its scale, and its centre clamped to the diagram's edges. */
    private data class Restored(val snapshot: MermaidViewportSnapshot) : Expect

    /**
     * A restore, then a zoom asked before the layout, about the centre the restore put in the middle
     * (README, "Zoom from code": the outcome the same calls give on screen): the zoom's scale, and the
     * restore's centre clamped at the restore's scale, then at the zoom's. Both are put back at each
     * new size until the next move.
     */
    private data class RestoredZoomed(val snapshot: MermaidViewportSnapshot, val scale: Double) : Expect

    /** [e], then [call] asked before the diagram is laid out, by the one rule for what waits. */
    private fun waiting(e: Expect?, call: Step): Expect? = when (call) {
        Reset -> Fit
        is Restore -> Restored(call.snapshot)
        // A waiting restore is placed, then the zoom goes about its clamped centre. A second zoom
        // replaces the first, so only the scale is checked then.
        is Zoom -> (e as? Restored)?.let { RestoredZoomed(it.snapshot, call.scale) } ?: Scaled(call.scale)
        else -> e
    }

    /** Which content the viewport state sees: by the render loop's rule, a source by its content id, a given diagram by itself. */
    private data class Key(val id: Any?, val diagram: MermaidDiagram?)

    /** A stream that grows keeps its generation and all the diagrams its handlers may report. */
    private class Generation(val id: Int) {
        val diagrams: MutableSet<MermaidDiagram> = Collections.newSetFromMap(IdentityHashMap())
    }

    /** One touch, from its first finger down to its last finger up, and what it was heard as. */
    private class Press(val step: Int, val gen: Generation, val diagram: MermaidDiagram?, val downAt: Long, val first: Boolean, val downX: Float, val downY: Float) {
        var upAt = -1L
        var upX = 0f
        var upY = 0f
        var moved = false
        var twoFingers = false

        /** When its second finger went down, if one did. */
        var twoFingersAt = -1L
        var cancelled = false

        /** New content (not a stream that grows) came while it could still be heard. */
        var interrupted = false

        /** Another finger down came within its double-tap timeout. */
        var followed = false
        var taps = 0
        var longPresses = 0
        var checked = false

        val still: Boolean get() = !moved && !twoFingers && !cancelled

        /** The farthest its first finger went from its down. */
        var reach = 0f

        /** It may be a tap: one finger, never past the touch slop (16 dp, 32 px here; 40 px to be safe). */
        val mayTap: Boolean get() = reach <= 40f && !twoFingers && !cancelled
    }

    private inner class Run {
        var at = 0
        var problem: String? = null
        var fingers = 0
        var x0 = 0f
        var y0 = 0f
        var x1 = 0f
        var y1 = 0f

        /** Which content is under a finger: a new number for each new content and each time the diagram goes (a stream that grows keeps it). */
        var gen = Generation(0)
        var kind = Kind.NONE
        var stream = 0
        var prefix = 0
        var complete = true

        /** The diagram on screen, as the composable last reported it (or as given). */
        var shown: MermaidDiagram? = null

        /** The content the viewport state last saw. */
        var key: Key? = null

        /** No diagram composed (a given placeholder, or no Mermaid()): calls wait for whatever content comes next ([hiddenAsked]). */
        var detached = false
        var hiddenAsked: Expect? = null
        var expect: Expect? = Fit

        /** A finger is down on a diagram and its gesture has not been ended by new content. */
        var live = false
        val presses = ArrayList<Press>()

        init {
            // A fresh composition and viewport state for each run.
            visible = false
            advance(32)
            viewport = MermaidViewportState()
            givenState = null
        }

        private fun problem(message: String) {
            if (problem == null) problem = message
        }

        fun stateChanged(state: MermaidState) {
            if (givenState != null) return
            lastState = state
            shown = state.diagram
            state.diagram?.let { gen.diagrams += it }
        }

        fun heard(applied: Generation?, name: String, element: MermaidElement?, diagram: MermaidDiagram?, x: Double, y: Double) {
            // A tap can belong to a previous press while the next is still down. Use the
            // nearest lift (seed 58588), preferring the latest for taps at the same point.
            val lifted = if (name == "onLongPress") null else presses.asReversed().asSequence()
                .filter { q -> q.upAt >= 0 && abs(q.upX - x) < 1 && abs(q.upY - y) < 1 }
                .minByOrNull { q -> abs(q.upX - x) + abs(q.upY - y) }
            val p = lifted ?: presses.lastOrNull() ?: return problem("$name with no touch")
            val what = "$name at (${x.toInt()}, ${y.toInt()}) ${now - p.downAt} ms after the down"
            when {
                p.diagram == null -> problem("$what for the touch of step ${p.step}, which began with no diagram")
                p.gen != applied -> problem("$what for the touch of step ${p.step}, on content since replaced")
                diagram != null && diagram !in p.gen.diagrams -> problem("$what gave a diagram not of the content on screen")
                element != null && p.gen.diagrams.none { d -> d.elements.any { it === element } } -> problem("$what gave an element of no diagram of the content on screen")
                p.longPresses > 0 -> problem("$what after a long press, in the touch of step ${p.step}")
                name != "onLongPress" && p.taps > 0 -> problem("a second tap for the touch of step ${p.step}")
                // A tap reports where its finger lifted: a touch that had a second finger is a pinch to its end.
                lifted != null && lifted.twoFingers -> problem("$what, where a touch that had a second finger lifted")
                // The second press of a double tap that a second finger made a pinch takes the waiting
                // tap with it, as on the View (a press held past the long-press timeout first is not
                // the README's to say).
                lifted != null && presses.zipWithNext().any { (q, r) -> q === lifted && secondPressPinched(q, r, x, y) } ->
                    problem("$what, though the next press, the second of a double tap, had a second finger")
            }
            if (name == "onLongPress") p.longPresses++ else p.taps++
        }

        private val now: Long get() = compose.mainClock.currentTime

        /** [r] went down as the second press of [q]'s double tap, on its content, and had a second finger before its long-press timeout; [q] lifted at ([x], [y]). */
        private fun secondPressPinched(q: Press, r: Press, x: Double, y: Double): Boolean {
            if (q.upAt < 0 || abs(q.upX - x) >= 1 || abs(q.upY - y) >= 1 || r.gen != q.gen || r.twoFingersAt < 0) return false
            val gap = r.downAt - q.upAt
            return gap in DOUBLE_TAP_MIN + 16..DOUBLE_TAP_TIMEOUT - 16 && r.twoFingersAt - r.downAt < LONG_PRESS_TIMEOUT - 16
        }

        fun liftAll() {
            release()
            if (fingers > 0) touch { cancel() }
            fingers = 0
        }

        private var latch: CountDownLatch? = null

        /** Holds every render's parse and layout on its worker until [release]: an uncached source shows its placeholder until Land. */
        private fun hold() {
            val l = CountDownLatch(1)
            latch = l
            val held: (String) -> Unit = { if (it == "parse" || it == "layout") l.await(20, TimeUnit.SECONDS) }
            faults.set(null, held)
        }

        private fun release() {
            faults.set(null, null)
            latch?.countDown()
            latch = null
        }

        private fun advance(ms: Long) {
            Snapshot.sendApplyNotifications()
            compose.mainClock.advanceTimeBy(ms)
        }

        private fun touch(block: TouchInjectionScope.() -> Unit) {
            compose.onRoot().performTouchInput(block)
            advance(16)
        }

        private fun down(x: Float, y: Float) {
            val t = now
            val prev = presses.lastOrNull()
            if (prev != null) {
                if (t < prev.downAt + TAP_WINDOW) prev.followed = true
                resolve(prev)
            }
            // A first press: the last touch was on other content, or ended long enough ago (past the
            // double-tap timeout, and past any fling or zoom animation it began).
            val first = prev == null || prev.gen != gen ||
                (prev.upAt >= 0 && t - prev.upAt > DOUBLE_TAP_TIMEOUT + 50 && prev.still) ||
                (prev.upAt >= 0 && t - prev.upAt > 5_000)
            val d = if (detached) null else shown
            presses += Press(at, gen, d, t, first, x, y)
            x0 = x
            y0 = y
            fingers = 1
            if (d != null) {
                // From here the user moves the diagram: nothing is expected of it until a call or new content.
                expect = null
                live = true
            }
            touch { down(0, Offset(x, y)) }
        }

        private fun up() {
            if (fingers == 2) secondUp()
            touch { up(0) }
            fingers = 0
            live = false
            presses.last().upAt = now
            presses.last().upX = x0
            presses.last().upY = y0
        }

        private fun secondUp() {
            touch { up(1) }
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
                    presses.last().let { p -> p.reach = maxOf(p.reach, Offset(x0 - p.downX, y0 - p.downY).getDistance()) }
                    val two = fingers == 2
                    touch {
                        updatePointerTo(0, Offset(x0, y0))
                        if (two) updatePointerTo(1, Offset(x1, y1))
                        move()
                    }
                }
                Up -> if (fingers > 0) up()
                Cancel -> if (fingers > 0) {
                    touch { cancel() }
                    fingers = 0
                    live = false
                    presses.last().cancelled = true
                    presses.last().upAt = now
                }
                is SecondDown -> if (fingers == 1) {
                    x1 = step.x
                    y1 = step.y
                    fingers = 2
                    presses.last().twoFingers = true
                    if (presses.last().twoFingersAt < 0) presses.last().twoFingersAt = now
                    touch { down(1, Offset(x1, y1)) }
                }
                SecondUp -> if (fingers == 2) secondUp()
                is Tap -> if (fingers == 0) {
                    down(step.x, step.y)
                    advance(16)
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
                    // In one handler: the content and the call, then the frames that show them.
                    if (content(step.content)) call(step.call, withContent = true)
                    settle(step.content)
                }
                is Zoom, is Restore, Reset -> {
                    call(step, withContent = false)
                    advance(32)
                }
                else -> if (content(step)) settle(step)
            }
        }

        /** The frames that show what a content step set; a render off the main thread is waited for. */
        private fun settle(step: Step) {
            val before = shown
            advance(32)
            val waitFor: (() -> Boolean)? = when (step) {
                is Grow -> ({ shown !== before })
                Fail -> if (givenState == null) ({ lastState is MermaidState.Failed }) else null
                Land -> ({ shown != null })
                else -> null
            }
            if (waitFor != null) {
                val deadline = System.nanoTime() + 5_000_000_000L
                while (!waitFor() && System.nanoTime() < deadline) {
                    Thread.sleep(1)
                    advance(16)
                }
            }
        }

        var lastState: MermaidState? = null

        /** Sets a content step's state, if it applies to what is shown; true when it did. */
        private fun content(step: Step): Boolean {
            // A held render goes with its content: the next content takes its place.
            if (step != Land && step !is Grow && step != Fail) release()
            when (step) {
                is Grow -> {
                    if (kind != Kind.STREAM || detached) return false
                    val last = streams[stream].size - 1
                    if (prefix == last && complete) return false
                    if (prefix < last) {
                        prefix++
                        this.complete = step.complete
                    } else {
                        this.complete = true
                    }
                    source = streams[stream][prefix]
                    this@GestureSequenceTest.complete = this.complete
                }
                is Stream -> {
                    show(Key("c${gen.id + 1}", null))
                    kind = Kind.STREAM
                    stream = step.k
                    prefix = 0
                    complete = true
                    givenState = null
                    source = streams[stream][0]
                    this@GestureSequenceTest.complete = true
                    contentId = "c${gen.id}"
                    visible = true
                }
                is Given -> {
                    val d = given[step.i]
                    if (kind == Kind.GIVEN && (givenState as? MermaidState.Ready)?.diagram === d) return false
                    if (kind == Kind.GIVEN && (givenState as? MermaidState.Failed)?.lastGood === d) {
                        // The failure's last good diagram, ready again: the same content, on the same composable.
                        givenState = MermaidState.Ready(d)
                        interrupt()
                        return true
                    }
                    show(Key(null, d))
                    kind = Kind.GIVEN
                    givenState = MermaidState.Ready(d)
                    shown = d
                    gen.diagrams += d
                    visible = true
                }
                Fail -> {
                    if (detached) return false
                    when (kind) {
                        Kind.STREAM -> {
                            source = streams[stream][prefix].replace("flowchart LR", "flowchar LR")
                            this@GestureSequenceTest.complete = true
                        }
                        Kind.GIVEN -> givenState = MermaidState.Failed(emptyList(), shown)
                        else -> return false
                    }
                    // An edit of the same content: the README does not say a touch in progress outlives
                    // it, so none is expected to be heard (nor not heard).
                    interrupt()
                }
                Placeholder -> {
                    if (detached && kind == Kind.NONE && givenState is MermaidState.Placeholder) return false
                    goes()
                    kind = Kind.NONE
                    givenState = MermaidState.Placeholder()
                    shown = null
                    visible = true
                }
                Hide -> {
                    if (!visible) return false
                    goes()
                    kind = Kind.NONE
                    visible = false
                    shown = null
                }
                Uncached -> {
                    hold()
                    show(Key("c${gen.id + 1}", null))
                    kind = Kind.UNCACHED
                    givenState = null
                    source = chart(20, 6, UUID.randomUUID().toString())
                    this@GestureSequenceTest.complete = true
                    contentId = "c${gen.id}"
                    shown = null
                    visible = true
                }
                Land -> {
                    if (kind != Kind.UNCACHED) return false
                    release()
                    kind = Kind.UNCACHED_LANDED
                }
                else -> return false
            }
            return true
        }

        /** The diagram goes (a placeholder, no Mermaid()): a touch on it is over, and calls wait for the next content. */
        private fun goes() {
            newGen()
            if (!detached) {
                detached = true
                hiddenAsked = null
            }
            expect = null
        }

        /** Content with [next]'s key is shown: new content starts at its fit, or at what was asked while none showed. */
        private fun show(next: Key) {
            newGen()
            val continues = key == next
            expect = when {
                // Asked while no diagram was composed: for whatever content comes; with nothing asked, the
                // same content comes back as it was (not checked), new content at its fit.
                detached -> if (continues) hiddenAsked else hiddenAsked ?: Fit
                continues -> expect
                else -> Fit
            }
            detached = false
            hiddenAsked = null
            key = next
        }

        private fun newGen() {
            interrupt()
            gen = Generation(gen.id + 1)
            live = false
        }

        /** A tap still waiting or a long press still held will not be heard, and need not be. */
        private fun interrupt() {
            val p = presses.lastOrNull() ?: return
            if (p.upAt < 0 || now < p.downAt + TAP_WINDOW) p.interrupted = true
        }

        private fun call(step: Step, withContent: Boolean) {
            val v = viewport
            when (step) {
                is Zoom -> v.zoomTo(step.scale)
                is Restore -> v.restore(step.snapshot)
                Reset -> v.resetZoom()
                else -> return
            }
            when {
                detached -> hiddenAsked = waiting(hiddenAsked, step)
                fingers > 0 && live -> expect = null // the gesture goes on after the call, and moves the diagram again
                // With new content, or before its diagram is laid out: waits for it.
                withContent || shown == null -> expect = waiting(expect, step)
                else -> expect = when (step) {
                    Reset -> Fit
                    is Restore -> Restored(step.snapshot)
                    is Zoom -> Scaled(step.scale)
                    else -> expect
                }
            }
        }

        // Checks.

        fun check() {
            checkExpect()
            presses.lastOrNull()?.let { if (now >= it.downAt + TAP_WINDOW) resolve(it) }
        }

        private fun checkExpect() {
            val d = shown ?: return
            if (detached) return
            val e = expect ?: return
            val v = viewport
            when (e) {
                Fit -> if (v.isTransformed) problem("moved from the initial fit (scale ${v.scale}) with no gesture or call since the content came")
                is Scaled -> if (!v.isTransformed || abs(v.scale - e.scale) > 1e-6) problem("at scale ${v.scale}, not the ${e.scale} asked")
                is Restored -> {
                    if (!v.isTransformed || abs(v.scale - e.snapshot.scale) > 1e-6) return problem("at scale ${v.scale}, not the restored ${e.snapshot.scale}")
                    val s = (v.scale * density).toFloat()
                    val cx = clamp(e.snapshot.centerX, d.width, WIDTH, s)
                    val cy = clamp(e.snapshot.centerY, d.height, HEIGHT, s)
                    val at = v.snapshot ?: return problem("no snapshot of a restored diagram")
                    if (abs(at.centerX - cx) > 1.0 || abs(at.centerY - cy) > 1.0) problem("centred on (${at.centerX}, ${at.centerY}), not the restored ($cx, $cy)")
                }
                is RestoredZoomed -> {
                    if (!v.isTransformed || abs(v.scale - e.scale) > 1e-6) return problem("at scale ${v.scale}, not the ${e.scale} asked after the restore")
                    val r = (e.snapshot.scale * density).toFloat()
                    val s = (v.scale * density).toFloat()
                    val cx = clamp(clamp(e.snapshot.centerX, d.width, WIDTH, r), d.width, WIDTH, s)
                    val cy = clamp(clamp(e.snapshot.centerY, d.height, HEIGHT, r), d.height, HEIGHT, s)
                    val at = v.snapshot ?: return problem("no snapshot of a restored diagram")
                    if (abs(at.centerX - cx) > 1.0 || abs(at.centerY - cy) > 1.0) problem("centred on (${at.centerX}, ${at.centerY}), not the restored ($cx, $cy) zoomed about")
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

        /** Every finger up, and time for a waiting tap and a fling to end: each has. */
        fun finish() {
            if (fingers > 0) up()
            advance(4_000)
            presses.lastOrNull()?.let { resolve(it) }
            checkExpect()
        }
    }

    /** [c], clamped so the composable shows no space past the diagram's edges, or the middle where it fits. */
    private fun clamp(c: Double, size: Double, view: Float, scale: Float): Double {
        val half = view / 2.0 / scale
        return if (size * scale > view) c.coerceIn(half, size - half) else size / 2
    }

    private companion object {
        val LONG_PRESS_TIMEOUT = android.view.ViewConfiguration.getLongPressTimeout().toLong()

        const val SEQUENCES = 500
        const val WIDTH = 720f
        const val HEIGHT_DP = 300
        const val HEIGHT = 600f
        const val DOUBLE_TAP_TIMEOUT = 300L

        /** The soonest a second press of a double tap goes down after the first lifts. */
        const val DOUBLE_TAP_MIN = 40L

        /** A tap is confirmed by then (the double-tap timeout from its down, and some). */
        const val TAP_WINDOW = DOUBLE_TAP_TIMEOUT + 150L

        /** A press held less than this is a tap; at least [LONG_PRESS_HOLD], a long press. */
        const val TAP_HOLD_MAX = 150L
        const val LONG_PRESS_HOLD = 800L
    }
}
