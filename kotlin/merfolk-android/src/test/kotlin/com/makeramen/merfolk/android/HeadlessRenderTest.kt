package com.makeramen.merfolk.android

import com.makeramen.merfolk.core.DiagnosticCode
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

/**
 * `MermaidDiagram.render` and `renderBlocking` below the Android types (`HeadlessRender`), on the
 * JVM with the core's deterministic measurer: cancellation, the caches, identical requests at once,
 * the deadline and the budget. The Context-level API is in MermaidDiagramRenderTest (Robolectric).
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

        /** When the first measure started, and when the one held did. */
        @Volatile private var first = 0L
        @Volatile private var held = 0L
        @Volatile private var released = false

        /** True once the measure [holdAt] waits for [release]. */
        val isHeld: Boolean get() = held != 0L

        /** Lets the measure held go on. */
        fun release() {
            released = true
        }

        /**
         * How long the rest of a render of [total] measures would take uncancelled, in milliseconds:
         * the measures left at the pace of those before the one held on this machine (each one's
         * work, the core's between them, and the waits for a busy machine's cores), so a bound made
         * from it holds on a slow one.
         */
        fun rest(total: Int): Long {
            val heldAt = held
            val done = if (heldAt != 0L) calls.get() - 1 else calls.get()
            if (done <= 0) return total * millis
            val pace = ((if (heldAt != 0L) heldAt else System.nanoTime()) - first) / 1_000_000.0 / done
            return ((total - done).coerceAtLeast(0) * maxOf(pace, millis.toDouble())).toLong()
        }

        override fun measure(batch: List<TextRequest>): List<TextMeasurement> {
            val now = System.nanoTime()
            val call = calls.incrementAndGet()
            if (call == 1) first = now
            if (call == holdAt) {
                held = now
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

    /** A deadline no slow test reaches: only cancellation stops them. */
    private val generous = RenderLimits(60_000_000_000L, RenderLimits.WORK_BUDGET)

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
            val render = async(Dispatchers.Default) { HeadlessRender.render(source, slow, style, transcript) { generous } }
            try {
                waitFor("the layout to reach its tenth measure") { slow.isHeld }
            } finally {
                if (!slow.isHeld) slow.release()
            }
            // Uncancelled, its 302 measures take more than a second; the rest of them, at this machine's pace.
            val rest = slow.rest(302)
            val started = System.nanoTime()
            render.cancel()
            val atCancel = slow.calls.get()
            slow.release()
            try {
                render.await()
                fail("expected cancellation")
            } catch (e: CancellationException) {
                // expected
            }
            val tookMs = (System.nanoTime() - started) / 1_000_000
            assertTrue("took $tookMs ms to stop; the rest of the render would take $rest ms", tookMs < rest / 4)
            // The core stops at its next check: no more than the measure that passed its check before the cancel.
            val measured = slow.calls.get()
            assertTrue("measured $measured of 302, $atCancel when cancelled", measured <= atCancel + 1)
        }
        assertEquals(cancelled + 1, MermaidDebug.cancelledRenders)
        assertTrue(HeadlessRender.idle())
        // Nothing of it is cached: the next render lays it out again, in full.
        assertNull(HeadlessRender.cached(source, slow, style, transcript))
        val builds = MermaidDebug.sceneBuilds
        val again = runBlocking { HeadlessRender.render(source, Slow(0, "cancelled"), style, transcript) { generous } }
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
            result = HeadlessRender.renderBlocking(source, slow, style, transcript, generous)
            interruptedAfter = Thread.currentThread().isInterrupted
        }
        worker.start()
        try {
            waitFor("the layout to reach its tenth measure") { slow.isHeld }
        } finally {
            if (!slow.isHeld) slow.release()
        }
        val rest = slow.rest(302)
        val started = System.nanoTime()
        worker.interrupt()
        val atInterrupt = slow.calls.get()
        slow.release()
        worker.join(5_000)
        val tookMs = (System.nanoTime() - started) / 1_000_000
        assertTrue("took $tookMs ms to stop; the rest of the render would take $rest ms", tookMs < rest / 4)
        assertNull(result)
        // HeadlessRender leaves the status set; renderBlocking clears it as it throws.
        assertTrue(interruptedAfter)
        assertTrue("measured ${slow.calls.get()} of 302, $atInterrupt when interrupted", slow.calls.get() <= atInterrupt + 1)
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
            HeadlessRender.render(source, measurer, style, target) { answeredOn = Thread.currentThread(); generous }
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
            (0 until 4).map { async(Dispatchers.Default) { HeadlessRender.render(source, slow, style, target) { generous } } }.awaitAll()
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
            val first = async(Dispatchers.Default) { HeadlessRender.render(source, slow, style, target) { generous } }
            waitFor("the first render to start") { slow.calls.get() >= 5 }
            val second = async(Dispatchers.Default) { HeadlessRender.render(source, slow, style, target) { generous } }
            waitFor("the second to wait") { HeadlessRender.joined.get() > joined }
            first.cancel()
            assertTrue(second.await() is RenderResult.Ready)
            assertTrue(first.isCancelled)
        }
        assertTrue(sceneCached(source, Slow(0, "orphaned")))
        assertTrue(HeadlessRender.idle())
    }

    @Test
    fun aRenderPastItsDeadlineFailsWithMF3012AndCachesNothing() {
        val source = sequence("deadline", messages = 50)
        val slow = Slow(2, "deadline")
        val expired = RenderLimits(30_000_000L, RenderLimits.WORK_BUDGET)
        val result = runBlocking { HeadlessRender.render(source, slow, style, target) { expired } }
        result as RenderResult.Failed
        assertEquals(DiagnosticCode.DEADLINE_EXCEEDED, result.diagnostics.single().code)
        assertNull(HeadlessRender.cached(source, slow, style, target))
        val blocking = HeadlessRender.renderBlocking(source, slow, style, target, expired) as RenderResult.Failed
        assertEquals(DiagnosticCode.DEADLINE_EXCEEDED, blocking.diagnostics.single().code)
    }

    @Test
    fun aRenderOverItsWorkBudgetFailsWithMF3004AndCachesNothing() {
        val source = "flowchart TD\n  budgetA --> budgetB --> budgetC\n"
        val small = RenderLimits(RenderLimits.DEFAULT.deadlineNanos, 20L)
        val result = runBlocking { HeadlessRender.render(source, TestTextMeasurer(), style, target) { small } }
        result as RenderResult.Failed
        assertTrue(result.diagnostics.any { it.code == DiagnosticCode.WORK_BUDGET_EXCEEDED })
        assertNull(HeadlessRender.cached(source, TestTextMeasurer(), style, target))
        assertNotNull(runBlocking { HeadlessRender.render(source, TestTextMeasurer(), style, target) } as? RenderResult.Ready)
    }
}
