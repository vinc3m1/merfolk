package com.makeramen.merfolk.android

import android.app.Activity
import android.content.pm.ApplicationInfo
import android.os.Looper
import android.util.Log
import android.view.ViewGroup
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLog
import java.time.Duration

/**
 * The public headless render on Robolectric (the real measurer): `MermaidDiagram.render` from the
 * main thread, a diagram a view shows answered from its caches, and `renderBlocking` warning on the
 * main thread. Cancellation, the deadline and identical requests are in HeadlessRenderTest.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class MermaidDiagramRenderTest {
    private lateinit var activity: Activity

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        ShadowLog.clear()
    }

    private fun warnings(): List<ShadowLog.LogItem> =
        ShadowLog.getLogsForTag(HeadlessDiagrams.LOG_TAG).filter { it.type == Log.WARN && it.msg == HeadlessDiagrams.MAIN_THREAD_WARNING }

    @Test
    fun theSuspendRenderRunsFromTheMainThreadWithoutAWarning() {
        assertTrue(Looper.myLooper() == Looper.getMainLooper())
        val calls = MermaidDebug.mainThreadBlockingCalls
        val diagram = runBlocking { MermaidDiagram.render(activity, "flowchart LR\n  suspendA --> suspendB\n", 360.0) }
        assertEquals(listOf("node:suspendA", "node:suspendB", "edge:suspendA->suspendB#0"), diagram.elements.map { it.id })
        assertEquals(calls, MermaidDebug.mainThreadBlockingCalls)
        assertTrue(warnings().isEmpty())
    }

    @Test
    fun aDiagramAViewShowsReturnsFromItsCachesWithNoLayout() {
        val source = "flowchart TD\n  shownA --> shownB --> shownC\n"
        val view = MermaidView(activity)
        activity.setContentView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        view.setSource(source)
        val looper = shadowOf(Looper.getMainLooper())
        val until = System.nanoTime() + 20_000_000_000L
        while (view.state !is MermaidState.Ready && System.nanoTime() < until) {
            looper.idleFor(Duration.ofMillis(5))
            Thread.sleep(5)
        }
        val shown = (view.state as MermaidState.Ready).diagram
        val builds = MermaidDebug.sceneBuilds
        val parses = MermaidDebug.parses
        val hits = MermaidDebug.cacheHits
        val width = view.width / activity.resources.displayMetrics.density.toDouble()
        val diagram = runBlocking { MermaidDiagram.render(activity, source, width) }
        assertEquals(builds, MermaidDebug.sceneBuilds)
        assertEquals(parses, MermaidDebug.parses)
        assertEquals(hits + 1, MermaidDebug.cacheHits)
        assertEquals(shown.width, diagram.width, 0.0)
        assertEquals(shown.height, diagram.height, 0.0)
        // A width the view is not laid out for is a layout of its own.
        runBlocking { MermaidDiagram.render(activity, source) }
        assertEquals(builds + 1, MermaidDebug.sceneBuilds)
    }

    @Test
    fun aBlockingRenderOnTheMainThreadWarnsInADebuggableApp() {
        activity.applicationInfo.flags = activity.applicationInfo.flags or ApplicationInfo.FLAG_DEBUGGABLE
        val calls = MermaidDebug.mainThreadBlockingCalls
        MermaidDiagram.renderBlocking(activity, "pie\n  \"warnA\" : 1\n")
        assertEquals(calls + 1, MermaidDebug.mainThreadBlockingCalls)
        assertEquals(1, warnings().size)
        // Off the main thread: no warning.
        val worker = Thread { MermaidDiagram.renderBlocking(activity, "pie\n  \"warnB\" : 1\n") }
        worker.start()
        worker.join()
        assertEquals(calls + 1, MermaidDebug.mainThreadBlockingCalls)
        assertEquals(1, warnings().size)
    }

    @Test
    fun aBlockingRenderOnTheMainThreadOfAReleaseAppIsCountedButNotLogged() {
        activity.applicationInfo.flags = activity.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE.inv()
        val calls = MermaidDebug.mainThreadBlockingCalls
        MermaidDiagram.renderBlocking(activity, "pie\n  \"releaseA\" : 1\n")
        assertEquals(calls + 1, MermaidDebug.mainThreadBlockingCalls)
        assertTrue(warnings().isEmpty())
    }

    @Test
    fun anInterruptedBlockingRenderThrowsAndClearsTheInterrupt() {
        var thrown: Throwable? = null
        var stillInterrupted = true
        val worker = Thread {
            Thread.currentThread().interrupt()
            try {
                MermaidDiagram.renderBlocking(activity, "flowchart LR\n  interruptedA --> interruptedB\n")
                fail("expected an interrupt")
            } catch (e: InterruptedException) {
                thrown = e
            }
            stillInterrupted = Thread.currentThread().isInterrupted
        }
        worker.start()
        worker.join()
        assertTrue("threw $thrown", thrown is InterruptedException)
        assertTrue(!stillInterrupted)
        assertTrue(HeadlessRender.idle())
    }
}
