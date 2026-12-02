package com.makeramen.merfolk.android

import android.app.Activity
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.makeramen.merfolk.core.Control
import com.makeramen.merfolk.core.DiagnosticCode
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * The render loop's states on Robolectric: a source whose parse ran out of time is tried again only
 * on a restart or attach, and never once a newer source has come; a layout out of time is marked on
 * its own content only, and a diagram from the caches clears the mark. The same cases run on the iOS
 * Simulator in swift/Tests/MerfolkUIKitTests/RenderLoopTests.swift.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class MermaidRenderLoopTest {
    private lateinit var activity: Activity
    private val looper get() = shadowOf(Looper.getMainLooper())

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    }

    private fun view(): MermaidView {
        val view = MermaidView(activity)
        activity.setContentView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        looper.idle()
        return view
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

    /** Lets any render the view started run to its end. */
    private fun settle() {
        repeat(20) {
            looper.idleFor(Duration.ofMillis(5))
            Thread.sleep(5)
        }
        looper.idle()
    }

    private fun ready(view: MermaidView): MermaidDiagram {
        idleUntil("ready: ${view.state}") { view.state is MermaidState.Ready && view.height > 0 }
        return view.diagram!!
    }

    private fun timedOut(view: MermaidView) {
        idleUntil("out of time: ${view.state}") { view.state is MermaidState.Failed }
        assertEquals(DiagnosticCode.TOOK_TOO_LONG, (view.state as MermaidState.Failed).diagnostics.single().code)
    }

    /** The view out of its window and back, as a list row scrolled away and back. */
    private fun reattach(view: MermaidView) {
        val parent = view.parent as ViewGroup
        parent.removeView(view)
        looper.idle()
        parent.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun ids(d: MermaidDiagram?): List<String> = d?.elements?.map { it.id }.orEmpty()

    private fun unique(source: String): String = source + "\n%% ${UUID.randomUUID()}\n"

    /** Long enough that its parse and its layout each make more checks than the backstop's one in 64. */
    private val goodA = "flowchart TD\n  A[Alpha] --> B[Beta]\n  B --> C[Gamma]\n" + (0 until 40).joinToString("") { "  x$it --> x${it + 1}\n" }

    /** A backstop whose CPU clock is 31 seconds on at every read: the first read at a check stops the render. */
    private val noTime: RenderLimits
        get() {
            val now = AtomicLong(0L)
            return RenderLimits(Control.DEFAULT_WORK_BUDGET, cpuClock = { now.getAndAdd(31_000_000_000L) })
        }

    @Test
    fun aSourceThatRanOutOfTimeNeverComesBackOverANewerOne() {
        for (way in listOf("reattach", "restart")) {
            val view = view()
            // A complete source whose parse runs out of time.
            view.limits = noTime
            val old = unique(goodA)
            view.setSource(old)
            timedOut(view)
            // The same content goes on, with time again: the newer source draws.
            view.limits = RenderLimits.DEFAULT
            val newer = "$old  C --> D[Delta]\n"
            view.setSource(newer)
            val drawn = ready(view)
            assertTrue(way, "node:D" in ids(drawn))
            val renders = view.renderCount
            when (way) {
                "reattach" -> {
                    reattach(view)
                    settle()
                    // Nothing to parse again: the old source is not tried again.
                    assertEquals(way, renders, view.renderCount)
                    assertSame(way, drawn, view.diagram)
                }
                else -> {
                    // A new font size lays out the newer source again, not the old one.
                    view.style = MermaidStyle(fontSize = 15.0)
                    idleUntil("laid out again") { view.state is MermaidState.Ready && view.diagram !== drawn }
                    settle()
                    assertTrue(way, "node:D" in ids(view.diagram))
                }
            }
            // And the newer source again is nothing new.
            val after = view.renderCount
            view.setSource(newer)
            settle()
            assertEquals(way, after, view.renderCount)
            assertTrue(way, "node:D" in ids(view.diagram))
        }
    }

    @Test
    fun theSameSourceAgainAfterItRanOutOfTimeIsNotParsedAgainUntilARestart() {
        val view = view()
        view.limits = noTime
        val source = unique(goodA)
        view.setSource(source)
        timedOut(view)
        val renders = view.renderCount
        // A host that sets the source on every bind: nothing new, so no new parse of up to 30 s.
        view.setSource(source)
        view.setSource(source)
        settle()
        assertEquals(renders, view.renderCount)
        assertTrue(view.state is MermaidState.Failed)
        // Tried again on the next restart, with time again.
        view.limits = RenderLimits.DEFAULT
        view.style = MermaidStyle(fontSize = 15.0)
        ready(view)
    }

    /** A CPU clock that jumps past the backstop at each read once [slow] is set: the layout runs out of time. */
    private fun slowLayout(view: MermaidView, slow: AtomicBoolean) {
        val offset = AtomicLong(0L)
        view.limits = RenderLimits(Control.DEFAULT_WORK_BUDGET, cpuClock = {
            if (slow.get()) offset.addAndGet(31_000_000_000L)
            ThreadCpuTime.now() + offset.get()
        })
    }

    /** [source], rendered once in a view of its own, so its parse and scene are in the caches. */
    private fun seen(source: String): String {
        val other = MermaidView(activity)
        val frame = FrameLayout(activity)
        frame.addView(other, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        activity.setContentView(frame)
        other.setSource(source)
        ready(other)
        return source
    }

    @Test
    fun aLayoutOutOfTimeMarksItsOwnContentNotTheContentItsHostSwitchedTo() {
        val cached = seen(unique("flowchart LR\n  P[Pear] --> Q[Quince]"))
        val view = view()
        val slow = AtomicBoolean(false)
        slowLayout(view, slow)
        var switched = false
        view.onStateChange = {
            when {
                // The placeholder with the parse's estimate shows between the parse and the layout.
                it is MermaidState.Placeholder && !switched -> slow.set(true)
                // The host moves the row to another message as soon as the first fails.
                it is MermaidState.Failed && !switched -> {
                    switched = true
                    slow.set(false)
                    view.setSource(cached)
                }
            }
        }
        view.setSource(unique(goodA))
        idleUntil("switched") { switched && view.state is MermaidState.Ready }
        view.onStateChange = null
        val shown = view.state
        assertTrue("node:P" in ids(view.diagram))
        val renders = view.renderCount
        // Back in a window: the other content's layout ran out of time, not this one's, so nothing is laid out again.
        reattach(view)
        settle()
        assertSame(shown, view.state)
        assertEquals(renders, view.renderCount)
    }

    @Test
    fun aDiagramFromTheCachesClearsALayoutThatRanOutOfTime() {
        val cached = seen(unique("flowchart LR\n  P[Pear] --> Q[Quince]"))
        val view = view()
        val slow = AtomicBoolean(false)
        slowLayout(view, slow)
        view.onStateChange = { if (it is MermaidState.Placeholder) slow.set(true) }
        view.setSource(unique(goodA), contentId = "doc")
        timedOut(view)
        view.onStateChange = null
        slow.set(false)
        // The same document, now a source seen before: drawn from the caches, no render.
        val renders = view.renderCount
        view.setSource(cached, contentId = "doc")
        assertTrue("from the caches: ${view.state}", view.state is MermaidState.Ready)
        assertEquals(renders, view.renderCount)
        val shown = view.state
        // Back in a window: what is on screen is the cached diagram, not a layout out of time.
        reattach(view)
        settle()
        assertSame(shown, view.state)
        assertEquals(renders, view.renderCount)
        assertFalse(view.state is MermaidState.Failed)
    }

    @Test
    fun aRenderOutOfMemoryStaysOnScreenUntilANewerSource() {
        val view = view()
        val first = unique(goodA)
        view.setSource(first)
        ready(view)
        // The newer source runs out of memory between its parse and its layout, outside the render's checks.
        val newer = "$first  C --> D[Delta]\n"
        RenderFaults.inject = { if (it == RenderFaults.LOOP) throw OutOfMemoryError("test") }
        try {
            view.setSource(newer)
            idleUntil("failed") { view.state is MermaidState.Failed }
        } finally {
            RenderFaults.inject = null
        }
        val failed = view.state
        val renders = view.renderCount
        // A new font size lays nothing out over the failure, as after a parse out of memory.
        view.style = MermaidStyle(fontSize = 15.0)
        settle()
        assertSame(failed, view.state)
        assertEquals(renders, view.renderCount)
        // A newer source draws.
        view.setSource("$newer  D --> E[Echo]\n")
        assertTrue("node:E" in ids(ready(view)))
    }

    private fun waiting(p: MermaidRenderLoop.Pending): MermaidRendering.SourceUpdate {
        assertTrue("not waiting: $p", p is MermaidRenderLoop.Pending.Waiting)
        return (p as MermaidRenderLoop.Pending.Waiting).update
    }

    @Test
    fun aDroppedRenderPassesTheEndOfItsStreamToTheSourceThatWaits() {
        // Streaming text, then a complete source the stream never took, then more streaming text: the
        // render in flight takes that, which ends its stream.
        val taken = MermaidRenderLoop.Pending.Empty.given("flowchart LR\n  a", true).given("flowchart LR\n  a --> b", false)
        assertTrue(waiting(taken).afterComplete)
        val parsing = MermaidRenderLoop.Pending.Parsing(waiting(taken), null).given("flowchart LR\n  a --> b --> c", false)
        parsing as MermaidRenderLoop.Pending.Parsing
        assertFalse(parsing.next!!.afterComplete)
        // Dropped before its stream took it (a detach): the source that waits ends the stream instead.
        val back = waiting(parsing.dropped())
        assertEquals("flowchart LR\n  a --> b --> c", back.source)
        assertTrue("the end of the stream was lost", back.afterComplete)
        // A complete source dropped ends it too; a streaming one with nothing before it does not.
        val complete = MermaidRenderLoop.Pending.Parsing(MermaidRendering.SourceUpdate("x", true, false), MermaidRendering.SourceUpdate("xy", false, false))
        assertTrue(waiting(complete.dropped()).afterComplete)
        val streaming = MermaidRenderLoop.Pending.Parsing(MermaidRendering.SourceUpdate("x", false, false), MermaidRendering.SourceUpdate("xy", false, false))
        assertFalse(waiting(streaming.dropped()).afterComplete)
    }

    @Test
    fun aNewerSourceMakesOneThatRanOutOfTimeObsolete() {
        val old = MermaidRendering.SourceUpdate("flowchart LR\n  a --> b\n", true, false)
        val timedOut = MermaidRenderLoop.Pending.Parsing(old, null).parsed(timedOut = true)
        assertTrue(timedOut is MermaidRenderLoop.Pending.TimedOut)
        // Tried again on attach or a restart while it is the newest.
        assertSame(old, waiting(timedOut.retried()))
        assertSame(old, waiting(timedOut.dropped()))
        // A newer source replaces it: it never comes back.
        val newer = timedOut.given("flowchart LR\n  a --> b --> c\n", true)
        assertEquals("flowchart LR\n  a --> b --> c\n", waiting(newer).source)
        assertSame(newer, newer.retried())
        // One that came while it was parsing replaces it the same way.
        val meanwhile = MermaidRenderLoop.Pending.Parsing(old, null).given("flowchart LR\n  a --> b --> d\n", true).parsed(timedOut = true)
        assertEquals("flowchart LR\n  a --> b --> d\n", waiting(meanwhile).source)
    }
}
