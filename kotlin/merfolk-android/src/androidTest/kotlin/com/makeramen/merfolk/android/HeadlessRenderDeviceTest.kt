package com.makeramen.merfolk.android

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.makeramen.merfolk.core.MermaidColorScheme
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/**
 * `MermaidDiagram.render` on a device: called from the main thread it returns there without
 * blocking it, a bitmap drawn off the main thread (paths and text layouts of its own) has the pixels
 * `draw` gives on the main thread with the view's preparation, cancellation before dispatch or during
 * layout leaves no scene, and `renderBlocking` on the main thread is counted (and warned of in this debuggable app).
 * The JVM tests are HeadlessRenderTest and MermaidDiagramRenderTest.
 */
@RunWith(AndroidJUnit4::class)
class HeadlessRenderDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val style = MermaidStyle(colorScheme = MermaidColorScheme.LIGHT)

    private fun source(tag: String): String =
        "flowchart LR\n  ${tag}A[Start] --> ${tag}B{Choose}\n  ${tag}B -->|yes| ${tag}C([Done])\n  ${tag}B -->|no| ${tag}A\n%% ${System.nanoTime()}\n"

    @Test
    fun aBitmapDrawnOffTheMainThreadMatchesDrawOnIt() {
        val diagram = runBlocking { MermaidDiagram.render(context, source("pix"), 360.0, style) }
        val bitmap = runBlocking { diagram.bitmap(context, style, dark = false, scale = 2f) }
        var onMain: Bitmap? = null
        instrumentation.runOnMainSync {
            val host = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(host)
            canvas.scale(2f, 2f)
            diagram.draw(canvas, context, style, dark = false)
            onMain = host
        }
        assertTrue("bitmap() and draw() on the main thread differ", onMain!!.sameAs(bitmap))
    }

    @Test
    fun aDiagramRenderedBeforeReturnsOnTheMainThreadWithNoLayout() {
        val source = source("again")
        val first = runBlocking { MermaidDiagram.render(context, source, 360.0, style) }
        val builds = MermaidDebug.sceneBuilds
        val parses = MermaidDebug.parses
        val again = runBlocking { withContext(Dispatchers.Main) { MermaidDiagram.render(context, source, 360.0, style) } }
        assertEquals(builds, MermaidDebug.sceneBuilds)
        assertEquals(parses, MermaidDebug.parses)
        assertEquals(first.width, again.width, 0.0)
        assertEquals(first.height, again.height, 0.0)
    }

    @Test
    fun aRenderCancelledAtOnceThrowsAndCachesNothing() {
        val source = source("cancel")
        val builds = MermaidDebug.sceneBuilds
        // Queue and cancel in the same turn of the main looper. Cancelling from the instrumentation
        // thread can lose the race to the worker, even for the very next statement.
        runBlocking(Dispatchers.Main) {
            val render = async { MermaidDiagram.render(context, source, 360.0, style) }
            render.cancel()
            render.expectCancellation()
        }
        assertEquals(builds, MermaidDebug.sceneBuilds)
        assertFalse(RenderPipeline.hasParse(source))
        assertTrue(HeadlessRender.idle())
    }

    @Test
    fun aRenderCancelledAtLayoutThrowsAndCachesNoScene() {
        val source = source("layout")
        val cancelled = MermaidDebug.cancelledRenders
        runBlocking {
            val render = async(Dispatchers.Main) {
                // Cancel this coroutine from the worker as it enters layout, after the parse.
                RenderFaults.inject = { if (it == RenderFaults.LAYOUT) cancel() }
                try {
                    MermaidDiagram.render(context, source, 360.0, style)
                } finally {
                    RenderFaults.inject = null
                }
            }
            render.expectCancellation()
        }
        assertEquals(cancelled + 1, MermaidDebug.cancelledRenders)
        assertTrue(HeadlessRender.idle())
        // The completed parse can be reused. The same request must still build a fresh scene.
        val builds = MermaidDebug.sceneBuilds
        runBlocking { MermaidDiagram.render(context, source, 360.0, style) }
        assertEquals(builds + 1, MermaidDebug.sceneBuilds)
    }

    private suspend fun Deferred<*>.expectCancellation() {
        try {
            await()
            fail("expected cancellation")
        } catch (e: CancellationException) {
            // expected
        }
    }

    @Test
    fun aBlockingRenderOnTheMainThreadIsCounted() {
        val calls = MermaidDebug.mainThreadBlockingCalls
        instrumentation.runOnMainSync { MermaidDiagram.renderBlocking(context, source("main"), 360.0, style) }
        assertEquals(calls + 1, MermaidDebug.mainThreadBlockingCalls)
        // On the instrumentation thread: not counted.
        MermaidDiagram.renderBlocking(context, source("worker"), 360.0, style)
        assertEquals(calls + 1, MermaidDebug.mainThreadBlockingCalls)
    }
}
