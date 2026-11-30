package com.makeramen.merfolk.android

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.makeramen.merfolk.core.MermaidColorScheme
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/**
 * `MermaidDiagram.render` on a device: called from the main thread it returns there without
 * blocking it, a bitmap drawn off the main thread (paths and text layouts of its own) has the pixels
 * `draw` gives on the main thread with the view's preparation, a cancelled render throws and caches
 * nothing, and `renderBlocking` on the main thread is counted (and warned of in this debuggable app).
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
        runBlocking {
            val render = async(Dispatchers.Main) { MermaidDiagram.render(context, source, 360.0, style) }
            render.cancel()
            try {
                render.await()
                fail("expected cancellation")
            } catch (e: CancellationException) {
                // expected
            }
        }
        assertEquals(builds, MermaidDebug.sceneBuilds)
        assertTrue(HeadlessRender.idle())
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
