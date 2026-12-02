package com.makeramen.merfolk.android

import com.makeramen.merfolk.core.Control
import com.makeramen.merfolk.core.DiagnosticCode
import com.makeramen.merfolk.core.MermaidAdaptation
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.TestTextMeasurer
import com.makeramen.merfolk.core.TextMeasurement
import com.makeramen.merfolk.core.TextMeasurer
import com.makeramen.merfolk.core.TextRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * `MermaidDiagram.render` and `renderBlocking` below the Android types (`HeadlessRender`), on the
 * JVM with the core's deterministic measurer: cancellation, the caches, identical requests at once,
 * the budget and the backstop. The Context-level API is in MermaidDiagramRenderTest (Robolectric).
 */
class HeadlessRenderTest {
    private val style = MermaidStyle()
    private val target = MermaidLayoutTarget.AS_AUTHORED

    /**
     * A sequence diagram as a transcript measures each message on its own, after a check of the
     * render's control: with [Slow], a render slow by its length that stops at the next message. One
     * measure for each participant (two) and each message.
     */
    private val transcript = MermaidLayoutTarget.of(360.0, MermaidAdaptation.TRANSCRIPT)

    /**
     * Works [millis] at each measure, as a slow font engine would: busy, not asleep, so an interrupt
     * is only seen by the render's own checks. With [holdAt], that measure waits (busy too) for
     * [release]: the render is part way through when the test cancels it, however late a busy
     * machine lets the test see that it started.
     */
    private class Slow(private val millis: Long, private val name: String, private val holdAt: Int = 0) : TextMeasurer {
        val calls = AtomicInteger()
        override val fingerprint: String = "slow:$name"

        @Volatile private var held = false
        @Volatile private var released = false

        /** True once the measure [holdAt] waits for [release]. */
        val isHeld: Boolean get() = held

        /** Lets the measure held go on. */
        fun release() {
            released = true
        }

        /** The least time the measures after [done] of a render of [total] take, in milliseconds: their own work alone, on any machine. */
        fun rest(total: Int, done: Int): Long = (total - done).coerceAtLeast(0) * millis

        override fun measure(batch: List<TextRequest>): List<TextMeasurement> {
            if (calls.incrementAndGet() == holdAt) {
                held = true
                while (!released) Thread.onSpinWait()
            }
            val until = System.nanoTime() + millis * 1_000_000L
            while (System.nanoTime() < until) Thread.onSpinWait()
            return TestTextMeasurer().measure(batch)
        }
    }

    /** The test measurer's fingerprint, failing the test if anything measures: a render that must come from the caches. */
    private class Untouchable : TextMeasurer {
        override val fingerprint: String = TestTextMeasurer().fingerprint

        override fun measure(batch: List<TextRequest>): List<TextMeasurement> = throw AssertionError("measured: not from the cache")
    }

    /** A sequence diagram of [messages] messages, unique to [tag] so no other test's cache holds it. */
    private fun sequence(tag: String, messages: Int = 300): String =
        "sequenceDiagram\n" + (0 until messages).joinToString("") { "A->>B: $tag $it\n" }

    private fun sceneCached(source: String, measurer: TextMeasurer): Boolean {
        val parsed = RenderPipeline.cachedParse(source) ?: return false
        return HeadlessRender.cached(source, measurer, style, target) is RenderResult.Ready && parsed.model != null
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val until = System.nanoTime() + 10_000_000_000L
        while (!condition()) {
            if (System.nanoTime() > until) fail("timed out waiting for $what")
            Thread.sleep(1)
        }
    }

    @Test
    fun cancellingTheCoroutineStopsASlowRenderQuicklyAndCachesNothing() {
        val source = sequence("cancelled")
        val slow = Slow(4, "cancelled", holdAt = 10)
        val cancelled = MermaidDebug.cancelledRenders
        runBlocking {
            val render = async(Dispatchers.Default) { HeadlessRender.render(source, slow, style, transcript) { RenderLimits.DEFAULT } }
            try {
                waitFor("the layout to reach its tenth measure") { slow.isHeld }
            } finally {
                if (!slow.isHeld) slow.release()
            }
            render.cancel()
            val atCancel = slow.calls.get()
            // Uncancelled, the measures after the one held would take at least this long on any machine.
            val rest = slow.rest(302, atCancel)
            val started = System.nanoTime()
            slow.release()
            try {
                render.await()
                fail("expected cancellation")
            } catch (e: CancellationException) {
                // expected
            }
            val tookMs = (System.nanoTime() - started) / 1_000_000
            assertTrue("took $tookMs ms to stop; the rest of the render takes at least $rest ms", tookMs < rest)
            // The core stops at its next check: once the measure held goes on, no other measure of the 302.
            val measured = slow.calls.get()
            assertEquals("measured $measured of 302, $atCancel when cancelled", atCancel, measured)
        }
        assertEquals(cancelled + 1, MermaidDebug.cancelledRenders)
        assertTrue(HeadlessRender.idle())
        // Nothing of it is cached: the next render lays it out again, in full.
        assertNull(HeadlessRender.cached(source, slow, style, transcript))
        val builds = MermaidDebug.sceneBuilds
        val again = runBlocking { HeadlessRender.render(source, Slow(0, "cancelled"), style, transcript) { RenderLimits.DEFAULT } }
        assertTrue(again is RenderResult.Ready)
        assertEquals(builds + 1, MermaidDebug.sceneBuilds)
    }

    @Test
    fun interruptingABlockingRenderStopsItQuicklyAndCachesNothing() {
        val source = sequence("interrupted")
        val slow = Slow(4, "interrupted", holdAt = 10)
        var result: RenderResult? = RenderResult.Cancelled
        var interruptedAfter = false
        val worker = Thread {
            result = HeadlessRender.renderBlocking(source, slow, style, transcript, RenderLimits.DEFAULT)
            interruptedAfter = Thread.currentThread().isInterrupted
        }
        worker.start()
        try {
            waitFor("the layout to reach its tenth measure") { slow.isHeld }
        } finally {
            if (!slow.isHeld) slow.release()
        }
        worker.interrupt()
        val atInterrupt = slow.calls.get()
        val rest = slow.rest(302, atInterrupt)
        val started = System.nanoTime()
        slow.release()
        worker.join(5_000)
        val tookMs = (System.nanoTime() - started) / 1_000_000
        assertTrue("took $tookMs ms to stop; the rest of the render takes at least $rest ms", tookMs < rest)
        assertNull(result)
        // HeadlessRender leaves the status set; renderBlocking clears it as it throws.
        assertTrue(interruptedAfter)
        assertEquals("measured ${slow.calls.get()} of 302, $atInterrupt when interrupted", atInterrupt, slow.calls.get())
        assertNull(HeadlessRender.cached(source, slow, style, transcript))
        assertTrue(HeadlessRender.idle())
    }

    @Test
    fun aDiagramRenderedBeforeComesFromTheCachesOnTheCallersThreadWithNoWork() {
        val source = "flowchart LR\n  cachedA --> cachedB\n"
        val first = runBlocking { HeadlessRender.render(source, TestTextMeasurer(), style, target) }
        assertTrue(first is RenderResult.Ready)
        val builds = MermaidDebug.sceneBuilds
        val parses = MermaidDebug.parses
        val hits = MermaidDebug.cacheHits
        // A measurer with the same fingerprint that fails if used: no parse, no layout, no measure.
        val measurer = Untouchable()
        val caller = Thread.currentThread()
        var answeredOn: Thread? = null
        val second = runBlocking {
            HeadlessRender.render(source, measurer, style, target) { answeredOn = Thread.currentThread(); RenderLimits.DEFAULT }
        }
        assertTrue(second is RenderResult.Ready)
        assertNull("a render was started", answeredOn)
        assertEquals(builds, MermaidDebug.sceneBuilds)
        assertEquals(parses, MermaidDebug.parses)
        assertEquals(hits + 1, MermaidDebug.cacheHits)
        // The blocking spelling too.
        assertTrue(HeadlessRender.renderBlocking(source, measurer, style, target) is RenderResult.Ready)
        assertEquals(builds, MermaidDebug.sceneBuilds)
        assertEquals(hits + 2, MermaidDebug.cacheHits)
        assertEquals(caller, Thread.currentThread())
    }

    @Test
    fun aDiagramAViewShowsIsAnsweredFromItsCaches() {
        // A view's render (its stream's parse, then MermaidRendering's layout) leaves the parse and
        // the scene that a headless render of the same source, measurer and target finds.
        val source = "pie\n  \"viewA\" : 1\n  \"viewB\" : 2\n"
        val stream = MermaidStream()
        val rc = RenderControl(RenderLimits.DEFAULT) { false }
        val step = runBlocking { MermaidRendering.updateStream(stream, MermaidRendering.SourceUpdate(source, true, false), rc) }
        val request = (step as MermaidStream.Step.Render).request
        assertTrue(runBlocking { MermaidRendering.renderResult(request.core, TestTextMeasurer(), style, rc = rc) } is RenderResult.Ready)
        val builds = MermaidDebug.sceneBuilds
        val parses = MermaidDebug.parses
        assertTrue(runBlocking { HeadlessRender.render(source, Untouchable(), style, target) } is RenderResult.Ready)
        assertEquals(builds, MermaidDebug.sceneBuilds)
        assertEquals(parses, MermaidDebug.parses)
    }

    @Test
    fun concurrentIdenticalRequestsRenderOnce() {
        val source = sequence("concurrent", messages = 60)
        val slow = Slow(2, "concurrent")
        val builds = MermaidDebug.sceneBuilds
        val parses = MermaidDebug.parses
        val joined = HeadlessRender.joined.get()
        val results = runBlocking {
            (0 until 4).map { async(Dispatchers.Default) { HeadlessRender.render(source, slow, style, target) { RenderLimits.DEFAULT } } }.awaitAll()
        }
        val diagrams = results.map { (it as RenderResult.Ready).diagram }
        assertEquals(builds + 1, MermaidDebug.sceneBuilds)
        assertEquals(parses + 1, MermaidDebug.parses)
        // Each caller has a diagram of its own, of the one scene.
        assertTrue(diagrams.all { it.scene === diagrams[0].scene })
        assertTrue(diagrams.toSet().size == 4)
        // The others waited for it (or, arriving after it, found it cached).
        assertTrue(HeadlessRender.joined.get() - joined in 1..3)
        assertTrue(HeadlessRender.idle())
    }

    @Test
    fun aWaiterRendersItselfWhenTheRenderItWaitedForIsCancelled() {
        val source = sequence("orphaned", messages = 100)
        val slow = Slow(3, "orphaned")
        val joined = HeadlessRender.joined.get()
        runBlocking {
            val first = async(Dispatchers.Default) { HeadlessRender.render(source, slow, style, target) { RenderLimits.DEFAULT } }
            waitFor("the first render to start") { slow.calls.get() >= 5 }
            val second = async(Dispatchers.Default) { HeadlessRender.render(source, slow, style, target) { RenderLimits.DEFAULT } }
            waitFor("the second to wait") { HeadlessRender.joined.get() > joined }
            first.cancel()
            assertTrue(second.await() is RenderResult.Ready)
            assertTrue(first.isCancelled)
        }
        assertTrue(sceneCached(source, Slow(0, "orphaned")))
        assertTrue(HeadlessRender.idle())
    }

    @Test
    fun aRenderTheBackstopStopsFailsWithMF3014AndCachesNothing() {
        val source = sequence("backstop", messages = 100)
        // A CPU clock 31 seconds on at every read: the backstop's first read stops the render.
        val now = AtomicLong()
        val stopped = RenderLimits(Control.DEFAULT_WORK_BUDGET, cpuClock = { now.getAndAdd(31_000_000_000L) })
        val log = java.util.Collections.synchronizedList(ArrayList<String>())
        val old = RenderLog.sink
        RenderLog.sink = { log.add(it) }
        try {
            val result = runBlocking { HeadlessRender.render(source, TestTextMeasurer(), style, target) { stopped } }
            result as RenderResult.Failed
            assertEquals(DiagnosticCode.TOOK_TOO_LONG, result.diagnostics.single().code)
            assertNull(HeadlessRender.cached(source, TestTextMeasurer(), style, target))
            val blocking = HeadlessRender.renderBlocking(source, TestTextMeasurer(), style, target, stopped) as RenderResult.Failed
            assertEquals(DiagnosticCode.TOOK_TOO_LONG, blocking.diagnostics.single().code)
            assertEquals(2, log.size)
        } finally {
            RenderLog.sink = old
        }
        // Tried again, it draws: the backstop is the device's time, not the diagram's.
        assertNotNull(runBlocking { HeadlessRender.render(source, TestTextMeasurer(), style, target) } as? RenderResult.Ready)
    }

    @Test
    fun aRenderOverItsWorkBudgetFailsWithMF3004AndIsRememberedForThatBudget() {
        val source = "flowchart TD\n  budgetA --> budgetB --> budgetC\n%% ${java.util.UUID.randomUUID()}\n"
        val small = RenderLimits(20L)
        val result = runBlocking { HeadlessRender.render(source, TestTextMeasurer(), style, target) { small } }
        result as RenderResult.Failed
        assertTrue(result.diagnostics.any { it.code == DiagnosticCode.WORK_BUDGET_EXCEEDED })
        // The same budget fails at once, on the calling thread; another budget renders.
        val known = HeadlessRender.cached(source, TestTextMeasurer(), style, target, budget = 20L) as RenderResult.Failed
        assertEquals(result.diagnostics, known.diagnostics)
        assertNull(HeadlessRender.cached(source, TestTextMeasurer(), style, target))
        assertNotNull(runBlocking { HeadlessRender.render(source, TestTextMeasurer(), style, target) } as? RenderResult.Ready)
    }

    @Test
    fun aRowOverTheBudgetScrolledBackAfterManyOrdinaryRowsIsNotWorkedOnAgain() {
        // A chat list: two rows over the budget, then more ordinary rows than the caches hold (64
        // parses, 64 scenes), then the first two scrolled back.
        val tag = java.util.UUID.randomUUID()
        // Over the budget in its parse: the budget stops the parse.
        val overInParse = "flowchart TD\n" + (0 until 30).joinToString("") { "  lp$it --> lp${it + 1}\n" } + "%% $tag\n"
        val small = RenderLimits(20L)
        val failed = runBlocking { HeadlessRender.render(overInParse, TestTextMeasurer(), style, target) { small } } as RenderResult.Failed
        assertEquals(DiagnosticCode.WORK_BUDGET_EXCEEDED, failed.diagnostics.last().code)
        assertNull(RenderPipeline.cachedParse(overInParse, small.workBudget)?.model)
        // Over the budget in its layout: a budget one unit more than its parse.
        val overInLayout = "flowchart TD\n  ll1 --> ll2 --> ll3\n%% $tag\n"
        val justTheParse = RenderLimits(Control().also { RenderPipeline.merfolk.parse(overInLayout, control = it) }.workUsed + 1)
        val failedInLayout = runBlocking { HeadlessRender.render(overInLayout, TestTextMeasurer(), style, target) { justTheParse } } as RenderResult.Failed
        assertEquals(DiagnosticCode.WORK_BUDGET_EXCEEDED, failedInLayout.diagnostics.last().code)
        assertNotNull(RenderPipeline.cachedParse(overInLayout, justTheParse.workBudget)?.model)
        for (i in 0 until 100) {
            val row = "flowchart LR\n  row${i}a --> row${i}b\n%% $tag\n"
            assertTrue(runBlocking { HeadlessRender.render(row, TestTextMeasurer(), style, target) } is RenderResult.Ready)
        }
        // The parse the budget stopped is a negative entry, kept apart from the rows' parses, which
        // do not push it out: the row fails at once, on the calling thread, with no parse and no layout.
        val known = HeadlessRender.cached(overInParse, Untouchable(), style, target, small.workBudget) as? RenderResult.Failed
        assertEquals(failed.diagnostics, known?.diagnostics)
        // The layout's failure is kept in the scene cache, whose scenes do not push it out either.
        // Its parse is an ordinary whole one, parsed again once 64 others came after it (a small
        // share of the budget: the layout is where it ran out), and then no layout.
        val again = HeadlessRender.renderBlocking(overInLayout, Untouchable(), style, target, justTheParse) as RenderResult.Failed
        assertEquals(failedInLayout.diagnostics, again.diagnostics)
    }
}
