package com.makeramen.merfolk.compose

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import com.makeramen.merfolk.android.renderBlocking
import com.makeramen.merfolk.core.MermaidAdaptation
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidOptions
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidZoom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.UUID

/**
 * `Mermaid()`'s touch when the content changes under a finger, as merfolk-android's
 * GestureContentTest for the View: a diagram from other content that is ready on the same frame (from
 * the caches, or given) takes nothing of the rest of the drag or pinch begun on the last one, and stays
 * at its initial fit; a new double-tap setting mid-drag ends the drag too; a stream of the same content
 * that grows keeps the drag, a tap waiting for the double-tap timeout and a long press held down,
 * which new content ends.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class GestureContentTest {
    @get:Rule
    val compose = createComposeRule()

    private val asAuthored = MermaidOptions(MermaidAdaptation.AS_AUTHORED)

    /** A left-to-right chart much wider than the composable, so it pans sideways at its initial fit. */
    private fun wide(): String =
        "flowchart LR\n" + (0 until 12).joinToString("\n") { "  N$it[Node $it] --> N${it + 1}[Node ${it + 1}]" } + "\n%% ${UUID.randomUUID()}\n"

    private fun touch(block: androidx.compose.ui.test.TouchInjectionScope.() -> Unit) {
        compose.onNodeWithTag("m").performTouchInput(block)
        compose.waitForIdle()
    }

    /** One finger down at [x], halfway down, that drags left past the touch slop and on: the chart pans. */
    private fun startDrag(viewport: MermaidViewportState, x: Float) {
        val rest = viewport.offset.x
        touch { down(Offset(x, centerY)) }
        touch { moveBy(Offset(-50f, 0f)) }
        touch { moveBy(Offset(-100f, 0f)) }
        assertTrue("the drag panned", viewport.isTransformed)
        assertTrue(viewport.offset.x < rest)
    }

    @Test
    fun theRestOfADragDoesNotMoveADiagramFromTheCachesReadyOnTheSameFrame() {
        val first = wide()
        val next = wide()
        var source by mutableStateOf(next)
        val states = ArrayList<MermaidState>()
        val viewport = MermaidViewportState()
        compose.setContent {
            Mermaid(source, Modifier.fillMaxWidth().testTag("m"), options = asAuthored, viewportState = viewport, onStateChange = { states.add(it) })
        }
        // Each source once, so the next one is in the caches.
        compose.waitUntil(20_000) { states.lastOrNull() is MermaidState.Ready }
        val cached = (states.last() as MermaidState.Ready).diagram
        compose.runOnIdle { source = first }
        compose.waitForIdle()
        compose.waitUntil(20_000) { (states.lastOrNull() as? MermaidState.Ready)?.diagram.let { it != null && it !== cached } }
        compose.waitForIdle()
        val rest = viewport.offset
        startDrag(viewport, 600f)
        val shown = states.size
        compose.runOnIdle { source = next }
        compose.waitForIdle()
        // From the caches: ready on the frame it arrived, with no placeholder between.
        assertTrue(states.drop(shown).all { it is MermaidState.Ready })
        assertFalse("the new diagram starts at its initial fit", viewport.isTransformed)
        assertEquals(rest, viewport.offset)
        // The same finger, still down, moves on: the new diagram stays where it opened.
        touch { moveBy(Offset(-100f, 0f)) }
        touch { moveBy(Offset(-100f, 0f)) }
        touch { up() }
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertFalse("no pan on the new diagram", viewport.isTransformed)
        assertEquals(rest, viewport.offset)
        // A new drag moves it.
        startDrag(viewport, 600f)
        touch { up() }
    }

    @Test
    fun theRestOfAPinchDoesNotZoomAGivenDiagramFromOtherContent() {
        val context = RuntimeEnvironment.getApplication()
        val d = MermaidDiagram.renderBlocking(context, wide(), options = asAuthored)
        val e = MermaidDiagram.renderBlocking(context, wide(), options = asAuthored)
        var state by mutableStateOf<MermaidState>(MermaidState.Ready(d))
        val viewport = MermaidViewportState()
        compose.setContent { Mermaid(state, Modifier.fillMaxWidth().testTag("m"), viewportState = viewport) }
        compose.waitForIdle()
        val y = compose.onNodeWithTag("m").fetchSemanticsNode().size.height / 2f
        touch { down(0, Offset(250f, y)) }
        touch { down(1, Offset(450f, y)) }
        touch {
            moveTo(0, Offset(200f, y))
            moveTo(1, Offset(500f, y))
        }
        touch {
            moveTo(0, Offset(150f, y))
            moveTo(1, Offset(550f, y))
        }
        assertTrue("the pinch zoomed", viewport.isTransformed)
        compose.runOnIdle { state = MermaidState.Ready(e) }
        compose.waitForIdle()
        assertFalse(viewport.isTransformed)
        val scale = viewport.scale
        val rest = viewport.offset
        // The same fingers move apart and together, then one lifts and the other drags: nothing happens to the new diagram.
        touch {
            moveTo(0, Offset(100f, y + 10f))
            moveTo(1, Offset(650f, y + 10f))
        }
        touch { up(1) }
        touch { moveTo(0, Offset(20f, y)) }
        touch { up(0) }
        assertFalse("no zoom or pan on the new diagram", viewport.isTransformed)
        assertEquals(scale, viewport.scale, 0.0)
        assertEquals(rest, viewport.offset)
    }

    @Test
    fun aNewDoubleTapSettingEndsTheDrag() {
        var zoom by mutableStateOf(MermaidZoom.INLINE)
        val states = ArrayList<MermaidState>()
        val viewport = MermaidViewportState()
        val source = wide()
        compose.setContent {
            Mermaid(source, Modifier.fillMaxWidth().testTag("m"), zoom = zoom, options = asAuthored, viewportState = viewport, onStateChange = { states.add(it) })
        }
        compose.waitUntil(20_000) { states.lastOrNull() is MermaidState.Ready }
        compose.waitForIdle()
        startDrag(viewport, 600f)
        compose.runOnIdle { zoom = MermaidZoom.INLINE.withDoubleTap(false) }
        compose.waitForIdle()
        val held = viewport.offset
        touch { moveBy(Offset(-100f, 0f)) }
        touch { moveBy(Offset(-100f, 0f)) }
        touch { up() }
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertEquals("the rest of the drag does nothing", held, viewport.offset)
    }

    @Test
    fun aStreamOfTheSameContentThatGrowsKeepsTheDrag() {
        val first = wide()
        var source by mutableStateOf(first)
        val states = ArrayList<MermaidState>()
        val viewport = MermaidViewportState()
        compose.setContent {
            Mermaid(source, Modifier.fillMaxWidth().testTag("m"), isComplete = false, options = asAuthored, viewportState = viewport, onStateChange = { states.add(it) })
        }
        compose.waitUntil(20_000) { states.lastOrNull() is MermaidState.Ready }
        compose.waitForIdle()
        startDrag(viewport, 600f)
        val before = (states.last() as MermaidState.Ready).diagram
        val dragged = viewport.offset.x
        // The same content, one more node: a new diagram, the same drag.
        compose.runOnIdle { source = first + "  N12 --> N13[Node 13]\n" }
        compose.waitForIdle()
        compose.waitUntil(20_000) { (states.lastOrNull() as? MermaidState.Ready)?.diagram.let { it != null && it !== before } }
        compose.waitForIdle()
        assertTrue(viewport.isTransformed)
        touch { moveBy(Offset(-50f, 0f)) }
        touch { up() }
        assertNotEquals(dragged, viewport.offset.x)
        assertEquals(dragged - 50f, viewport.offset.x, 0.5f)
    }

    /** What the tap and press handlers heard. */
    private val heard = ArrayList<String>()

    private val tall = "flowchart TD\n  A[Build] --> B[Ship]\n"

    /**
     * Shows [grown], [other] (new content) and [first], so all three are in the caches: [grown], which
     * continues [first], is then ready on the frame it is given, and so is [other]. Returns what sets
     * the next source and checks a new diagram is on screen a few frames later.
     */
    private fun showCached(first: String, grown: String, other: String): (String) -> Unit {
        // A cold first render on Robolectric can run past the render deadline: warm up first.
        MermaidDiagram.renderBlocking(RuntimeEnvironment.getApplication(), wide(), options = asAuthored)
        var source by mutableStateOf(grown)
        val states = ArrayList<MermaidState>()
        compose.setContent {
            Mermaid(
                source,
                Modifier.fillMaxWidth().testTag("m"),
                options = asAuthored,
                onTap = { heard.add("tap") },
                onBackgroundTap = { heard.add("tap") },
                onLongPress = { heard.add("long press") },
                onStateChange = { states.add(it) },
            )
        }
        for (next in listOf(other, first)) {
            compose.waitUntil(20_000) { states.lastOrNull() is MermaidState.Ready }
            compose.waitForIdle()
            states.clear()
            compose.runOnIdle { source = next }
            compose.waitForIdle()
        }
        compose.waitUntil(20_000) { states.lastOrNull() is MermaidState.Ready }
        compose.waitForIdle()
        return { next ->
            val shown = (states.last() as MermaidState.Ready).diagram
            source = next
            Snapshot.sendApplyNotifications()
            repeat(3) { compose.mainClock.advanceTimeByFrame() }
            assertTrue("a new diagram from the caches", (states.last() as? MermaidState.Ready)?.diagram.let { it != null && it !== shown })
        }
    }

    @Test
    fun aTapWaitingForTheDoubleTapTimeoutFiresAcrossAStreamedDiagramOfTheSameContent() {
        val first = tall + "%% ${UUID.randomUUID()}\n"
        val grown = first + "  B --> C[Test]\n"
        val set = showCached(first, grown, wide())
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("m").performTouchInput { click(Offset(8f, 8f)) }
        compose.mainClock.advanceTimeBy(50)
        assertTrue("waits for a second tap: $heard", heard.isEmpty())
        set(grown)
        compose.mainClock.advanceTimeBy(500)
        assertEquals(listOf("tap"), heard)
    }

    @Test
    fun aTapWaitingForTheDoubleTapTimeoutDoesNothingOnNewContent() {
        val first = tall + "%% ${UUID.randomUUID()}\n"
        val other = wide()
        val set = showCached(first, first + "  B --> C[Test]\n", other)
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("m").performTouchInput { click(Offset(8f, 8f)) }
        compose.mainClock.advanceTimeBy(50)
        set(other)
        compose.mainClock.advanceTimeBy(500)
        assertEquals("the tap was on the last content", emptyList<String>(), heard)
    }

    @Test
    fun aLongPressHeldAcrossAStreamedDiagramOfTheSameContentFiresAndKeepsTheRestOfTheTouch() {
        val first = tall + "%% ${UUID.randomUUID()}\n"
        val grown = first + "  B --> C[Test]\n"
        val set = showCached(first, grown, wide())
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("m").performTouchInput { down(Offset(8f, 8f)) }
        compose.mainClock.advanceTimeBy(100)
        set(grown)
        compose.mainClock.advanceTimeBy(600)
        assertEquals(listOf("long press"), heard)
        // The rest of the touch is the long press's: no tap when it lifts.
        compose.onNodeWithTag("m").performTouchInput { up() }
        compose.mainClock.advanceTimeBy(600)
        assertEquals(listOf("long press"), heard)
    }

    @Test
    fun aPressHeldWhileNewContentComesIsNoLongPress() {
        val first = tall + "%% ${UUID.randomUUID()}\n"
        val other = wide()
        val set = showCached(first, first + "  B --> C[Test]\n", other)
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("m").performTouchInput { down(Offset(8f, 8f)) }
        compose.mainClock.advanceTimeBy(100)
        set(other)
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithTag("m").performTouchInput { up() }
        compose.mainClock.advanceTimeBy(600)
        assertEquals(emptyList<String>(), heard)
    }
}
