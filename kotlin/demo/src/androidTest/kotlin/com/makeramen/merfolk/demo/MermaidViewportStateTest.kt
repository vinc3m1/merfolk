@file:OptIn(MerfolkInternal::class)

package com.makeramen.merfolk.demo

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.makeramen.merfolk.android.MermaidAdaptation
import com.makeramen.merfolk.android.MermaidColorScheme
import com.makeramen.merfolk.android.MermaidDebug
import com.makeramen.merfolk.android.MermaidFit
import com.makeramen.merfolk.android.MermaidOptions
import com.makeramen.merfolk.android.MermaidState
import com.makeramen.merfolk.android.MermaidStyle
import com.makeramen.merfolk.android.MermaidZoom
import com.makeramen.merfolk.compose.Mermaid
import com.makeramen.merfolk.compose.MermaidViewportState
import com.makeramen.merfolk.compose.rememberMermaidViewportState
import com.makeramen.merfolk.core.MerfolkInternal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// The Compose viewport state holder: reset, programmatic zoom (at once and animated), observable
// scale and offset, saving across recreation, and zero re-layouts throughout.
@RunWith(AndroidJUnit4::class)
class MermaidViewportStateTest {
    @get:Rule
    val rule = createComposeRule()

    private var state: MermaidState? = null
    private var viewport: MermaidViewportState? = null
    private var scope: CoroutineScope? = null
    private var source by mutableStateOf(Samples.all[1].source) // the wide left-to-right sample
    private var zoom by mutableStateOf(MermaidZoom())
    private var padding by mutableStateOf(16.dp)
    private var shown by mutableStateOf(true)

    private val diagramNode: SemanticsNodeInteraction get() = rule.onNodeWithTag("diagram")

    @Composable
    private fun Content() {
        val v = rememberMermaidViewportState()
        viewport = v
        scope = rememberCoroutineScope()
        Column(Modifier.padding(padding)) {
            // The state is hoisted above the `if`: it outlives the Mermaid() it belongs to.
            if (shown) {
                // As authored: the wide sample then opens at its readable fit, and zooms and pans.
                Mermaid(
                    source = source,
                    style = MermaidStyle(colorScheme = MermaidColorScheme.LIGHT),
                    zoom = zoom,
                    options = MermaidOptions(MermaidAdaptation.AS_AUTHORED),
                    viewportState = v,
                    onStateChange = { state = it },
                    modifier = Modifier.fillMaxWidth().testTag("diagram"),
                )
            }
        }
    }

    private fun awaitReady() {
        rule.waitUntil(30_000) { state is MermaidState.Ready }
        rule.waitForIdle()
    }

    private fun setUp() {
        rule.setContent { Content() }
        awaitReady()
    }

    private fun v(): MermaidViewportState = checkNotNull(viewport)

    private fun widthOf(label: String): Float = rule.onNodeWithContentDescription(node(label)).fetchSemanticsNode().boundsInRoot.width

    /** A node's semantics description: its label, then its role (Compose has no role description). */
    private fun node(label: String): String = "$label, node"

    private fun counters(): List<Int> = listOf(MermaidDebug.sceneBuilds, diagramNode.fetchSemanticsNode().size.height)

    /** The diagram point at the centre of the view now. */
    private fun centre(): Offset {
        val node = diagramNode.fetchSemanticsNode()
        val s = v().scale * rule.density.density
        return Offset((node.size.width / 2f - v().offset.x) / s, (node.size.height / 2f - v().offset.y) / s)
    }

    @Test
    fun theStateFollowsGesturesAndResetZoomReturnsToTheInitialFit() {
        setUp()
        val before = counters()
        val base = v().scale
        val initialOffset = v().offset
        assertEquals(11f / 14f, base, 0.001f)
        assertEquals(0f, initialOffset.x) // a left-to-right chart opens at its left edge
        assertFalse(v().isTransformed)
        val validate = widthOf("Validate")
        // A pinch shows in the state.
        val box = rule.onNodeWithContentDescription(node("Validate")).fetchSemanticsNode().boundsInRoot
        val root = diagramNode.fetchSemanticsNode().boundsInRoot
        val c = Offset(box.center.x - root.left, box.center.y - root.top)
        diagramNode.performTouchInput {
            pinch(c - Offset(100f, 0f), c - Offset(250f, 0f), c + Offset(100f, 0f), c + Offset(250f, 0f))
        }
        rule.waitForIdle()
        assertTrue("pinched: ${v().scale}", v().scale > base * 2f)
        assertTrue(v().isTransformed)
        assertEquals(widthOf("Validate") / validate, v().scale / base, 0.05f)
        // Reset: the scale, the offset and the semantics go back, with no new layout.
        rule.runOnIdle { v().resetZoom() }
        rule.waitForIdle()
        assertEquals(base, v().scale, 0.0001f)
        assertEquals(initialOffset, v().offset)
        assertFalse(v().isTransformed)
        assertEquals(validate, widthOf("Validate"), 0.5f)
        // A pan moves the offset only.
        diagramNode.performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertTrue(v().offset.x < 0f)
        assertEquals(base, v().scale, 0.0001f)
        assertEquals("scene builds, height", before, counters())
    }

    @Test
    fun zoomToIsClampedAndKeepsTheCentre() {
        setUp()
        val before = counters()
        val validate = widthOf("Validate")
        val base = v().scale
        val centre = centre()
        rule.runOnIdle { v().zoomTo(2f) }
        rule.waitForIdle()
        assertEquals(2f, v().scale, 0.0001f)
        // Semantics boxes are clipped to the view, so Validate (near the edge) grows by less than 2 / base.
        assertTrue(widthOf("Validate") > validate * 1.5f)
        assertEquals(centre.x, centre().x, 0.5f)
        assertTrue(v().isTransformed)
        // Clamped to the pinch range: at most maxZoom, at least the whole diagram.
        rule.runOnIdle { v().zoomTo(100f) }
        rule.waitForIdle()
        assertEquals(4f, v().scale, 0.0001f)
        assertEquals(4f, v().maxScale, 0.0001f)
        rule.runOnIdle { v().zoomTo(0f) }
        rule.waitForIdle()
        assertEquals(v().minScale, v().scale, 0.0001f)
        assertTrue(v().minScale < base)
        assertEquals("scene builds, height", before, counters())
    }

    @Test
    fun animateZoomToEndsAtTheTarget() {
        setUp()
        val before = counters()
        rule.mainClock.autoAdvance = false
        rule.runOnIdle { scope!!.launch { v().animateZoomTo(3f) } }
        rule.mainClock.advanceTimeBy(100)
        val mid = v().scale
        assertTrue("part way: $mid", mid > 11f / 14f && mid < 3f)
        rule.mainClock.advanceTimeBy(1_000)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(3f, v().scale, 0.0001f)
        assertEquals("scene builds, height", before, counters())
    }

    @Test
    fun aZoomBeforeTheFirstLayoutIsAppliedOnceThereIsOne() {
        val early = MermaidViewportState()
        early.zoomTo(2f)
        rule.setContent {
            viewport = early
            Mermaid(
                source = source,
                viewportState = early,
                onStateChange = { state = it },
                modifier = Modifier.fillMaxWidth().testTag("diagram"),
            )
        }
        awaitReady()
        assertEquals(2f, early.scale, 0.0001f)
        assertTrue(early.isTransformed)
    }

    @Test
    fun theZoomAndCentreSurviveRecreation() {
        val tester = StateRestorationTester(rule)
        tester.setContent { Content() }
        awaitReady()
        rule.runOnIdle { v().zoomTo(2.5f) }
        diagramNode.performTouchInput { swipeLeft() }
        rule.waitForIdle()
        val centre = centre()
        val offset = v().offset
        val first = v()
        val height = diagramNode.fetchSemanticsNode().size.height
        tester.emulateSavedInstanceStateRestore()
        rule.waitForIdle()
        assertTrue("a new state object", first !== v())
        assertEquals(2.5f, v().scale, 0.0001f)
        assertTrue(v().isTransformed)
        assertEquals(centre.x, centre().x, 0.5f)
        assertEquals(centre.y, centre().y, 0.5f)
        assertEquals(offset.x, v().offset.x, 1f)
        assertEquals(height, diagramNode.fetchSemanticsNode().size.height)
        // Until the next move, a new size keeps the restored centre in the middle (as the initial
        // fit is kept before the first gesture).
        rule.runOnIdle { padding = 48.dp }
        rule.waitForIdle()
        assertEquals(centre.x, centre().x, 0.5f)
        assertEquals(2.5f, v().scale, 0.0001f)
    }

    @Test
    fun theDefaultStateIsSavedAcrossRecreation() {
        // No state passed: Mermaid() keeps its own from rememberMermaidViewportState().
        val tester = StateRestorationTester(rule)
        tester.setContent {
            Mermaid(
                source = source,
                style = MermaidStyle(colorScheme = MermaidColorScheme.LIGHT),
                options = MermaidOptions(MermaidAdaptation.AS_AUTHORED),
                onStateChange = { state = it },
                modifier = Modifier.fillMaxWidth().testTag("diagram"),
            )
        }
        awaitReady()
        val validate = widthOf("Validate")
        val box = rule.onNodeWithContentDescription(node("Validate")).fetchSemanticsNode().boundsInRoot
        val root = diagramNode.fetchSemanticsNode().boundsInRoot
        val c = Offset(box.center.x - root.left, box.center.y - root.top)
        diagramNode.performTouchInput {
            pinch(c - Offset(100f, 0f), c - Offset(250f, 0f), c + Offset(100f, 0f), c + Offset(250f, 0f))
        }
        rule.waitForIdle()
        val zoomed = widthOf("Validate")
        assertTrue("pinched: $validate to $zoomed", zoomed > validate * 2f)
        tester.emulateSavedInstanceStateRestore()
        rule.waitForIdle()
        assertEquals(zoomed, widthOf("Validate"), 1f)
    }

    @Test
    fun theInitialFitIsNotSaved() {
        val tester = StateRestorationTester(rule)
        tester.setContent { Content() }
        awaitReady()
        val offset = v().offset
        tester.emulateSavedInstanceStateRestore()
        rule.waitForIdle()
        assertEquals(11f / 14f, v().scale, 0.001f)
        assertEquals(offset, v().offset)
        assertFalse(v().isTransformed)
    }

    @Test
    fun aNewSourceResetsAHoistedState() {
        source = Samples.all[1].source + "\n  A --> Z[Zed]"
        setUp()
        rule.runOnIdle { v().zoomTo(3f) }
        rule.waitForIdle()
        assertTrue(v().isTransformed)
        // Streaming growth keeps the zoom...
        rule.runOnIdle { source += "\n  Z --> Y[Why]" }
        rule.waitUntil(10_000) { runCatching { rule.onNodeWithContentDescription(node("Why")).fetchSemanticsNode() }.isSuccess }
        rule.waitForIdle()
        assertEquals(3f, v().scale, 0.0001f)
        // ...a different chart starts again from its fit.
        rule.runOnIdle { source = Samples.all[1].source }
        rule.waitUntil(10_000) { runCatching { rule.onNodeWithContentDescription(node("Zed")).fetchSemanticsNode() }.isFailure }
        rule.waitForIdle()
        assertFalse(v().isTransformed)
        assertEquals(11f / 14f, v().scale, 0.001f)
    }

    @Test
    fun withGesturesOffZoomToDoesNothing() {
        zoom = MermaidZoom.FIXED
        setUp()
        val scale = v().scale
        rule.runOnIdle { v().zoomTo(2f) }
        rule.waitForIdle()
        assertEquals(scale, v().scale, 0.0001f)
        assertFalse(v().isTransformed)
        assertEquals(v().minScale, v().maxScale, 0.0001f)
    }

    @Test
    fun aNaNZoomIsIgnored() {
        setUp()
        val scale = v().scale
        val offset = v().offset
        rule.runOnIdle {
            v().zoomTo(Float.NaN)
            scope!!.launch { v().animateZoomTo(Float.NaN) }
        }
        rule.waitForIdle()
        assertEquals(scale, v().scale, 0.0f)
        assertEquals(offset, v().offset)
        assertFalse(v().isTransformed)
        // Still zoomable, and an infinite zoom clamps to the largest.
        rule.runOnIdle { v().zoomTo(Float.POSITIVE_INFINITY) }
        rule.waitForIdle()
        assertEquals(4f, v().scale, 0.0001f)
        // Before the first layout too: a NaN does not replace a waiting zoom.
        val early = MermaidViewportState()
        early.zoomTo(2f)
        early.zoomTo(Float.NaN)
        assertFalse(early.isTransformed)
    }

    @Test
    fun aHoistedStateIsSavedWhileItsMermaidIsNotShown() {
        val tester = StateRestorationTester(rule)
        tester.setContent { Content() }
        awaitReady()
        rule.runOnIdle { v().zoomTo(2.5f) }
        diagramNode.performTouchInput { swipeLeft() }
        rule.waitForIdle()
        val centre = centre()
        // The Mermaid() leaves (a tab not shown, a row scrolled off) with the state hoisted above it.
        rule.runOnIdle { shown = false }
        rule.waitForIdle()
        assertTrue(v().isTransformed)
        tester.emulateSavedInstanceStateRestore()
        rule.waitForIdle()
        rule.runOnIdle { shown = true }
        awaitReady()
        assertEquals(2.5f, v().scale, 0.0001f)
        assertTrue(v().isTransformed)
        assertEquals(centre.x, centre().x, 0.5f)
        assertEquals(centre.y, centre().y, 0.5f)
    }

    @Test
    fun comingBackWithoutRecreationKeepsTheZoomAndCentre() {
        setUp()
        val before = MermaidDebug.sceneBuilds
        rule.runOnIdle { v().zoomTo(3f) }
        diagramNode.performTouchInput { swipeLeft() }
        rule.waitForIdle()
        val centre = centre()
        val offset = v().offset
        rule.runOnIdle { shown = false }
        rule.waitForIdle()
        rule.runOnIdle { shown = true }
        rule.waitForIdle()
        assertEquals(3f, v().scale, 0.0001f)
        assertEquals(offset.x, v().offset.x, 0.5f)
        assertEquals(centre.x, centre().x, 0.5f)
        assertEquals("scene builds", before, MermaidDebug.sceneBuilds)
    }

    @Test
    fun aNewSourceDropsAWaitingZoomOrRestore() {
        setUp()
        rule.runOnIdle { v().zoomTo(2f) }
        rule.waitForIdle()
        // Off screen, the zoom waits as a restore; a different chart when it comes back drops it.
        rule.runOnIdle { shown = false }
        rule.waitForIdle()
        rule.runOnIdle {
            source = Samples.all[0].source
            shown = true
        }
        rule.waitUntil(10_000) { runCatching { rule.onNodeWithContentDescription(node("Rectangle")).fetchSemanticsNode() }.isSuccess }
        rule.waitForIdle()
        assertFalse(v().isTransformed)
        val base = v().scale
        // A zoom asked while off screen is dropped the same way.
        rule.runOnIdle { shown = false }
        rule.waitForIdle()
        rule.runOnIdle { v().zoomTo(3f) }
        rule.runOnIdle {
            source = Samples.all[1].source
            shown = true
        }
        rule.waitUntil(10_000) { runCatching { rule.onNodeWithContentDescription(node("Validate")).fetchSemanticsNode() }.isSuccess }
        rule.waitForIdle()
        assertFalse(v().isTransformed)
        assertTrue(v().scale < 3f)
        assertTrue(base > 0f)
    }

    @Test
    fun aFailedRenderThatKeepsTheLastGoodDiagramKeepsTheZoom() {
        setUp()
        rule.runOnIdle { v().zoomTo(2f) }
        diagramNode.performTouchInput { swipeLeft() }
        rule.waitForIdle()
        val offset = v().offset
        val before = counters()
        // A source that continues the last (so not a new chart) but fails, here past the source
        // length limit (MF3001): the last good diagram stays.
        rule.runOnIdle { source += "\n  %% " + "x".repeat(50_000) }
        rule.waitUntil(10_000) { state is MermaidState.Failed }
        rule.waitForIdle()
        assertTrue((state as MermaidState.Failed).lastGood != null)
        assertEquals(2f, v().scale, 0.0001f)
        assertEquals(offset.x, v().offset.x, 0.5f)
        assertTrue(v().isTransformed)
        assertEquals("scene builds, height", before, counters())
    }

    @Test
    fun turningGesturesOffReturnsToTheInitialFit() {
        setUp()
        val base = v().scale
        rule.runOnIdle { v().zoomTo(2f) }
        rule.waitForIdle()
        assertTrue(v().isTransformed)
        rule.runOnIdle { zoom = MermaidZoom(isEnabled = false) }
        rule.waitForIdle()
        assertFalse(v().isTransformed)
        assertEquals(base, v().scale, 0.0001f)
        // On again: still at the initial fit, and zoomable.
        rule.runOnIdle { zoom = MermaidZoom() }
        rule.waitForIdle()
        assertFalse(v().isTransformed)
        rule.runOnIdle { v().zoomTo(2f) }
        rule.waitForIdle()
        assertTrue(v().isTransformed)
        // A new fit returns to the initial fit too, as on iOS.
        rule.runOnIdle { zoom = MermaidZoom(fit = MermaidFit.WIDTH) }
        rule.waitForIdle()
        assertFalse(v().isTransformed)
        assertEquals(v().minScale, v().scale, 0.0001f)
    }

    @Test
    fun aCorruptSavedStateIsDropped() {
        @Suppress("UNCHECKED_CAST")
        val saver = MermaidViewportState.Saver as Saver<MermaidViewportState, Any>
        for (corrupt in listOf(listOf(Float.NaN, 10f, 10f), listOf(2f, Float.POSITIVE_INFINITY, 0f), listOf(-1f, 0f, 0f))) {
            val restored = checkNotNull(saver.restore(corrupt))
            val scope = SaverScope { true }
            val saved = with(saver) { scope.save(restored) } as List<*>?
            assertTrue("nothing to save from $corrupt: $saved", saved.isNullOrEmpty())
        }
        val restored = checkNotNull(saver.restore(listOf(Float.NaN, 10f, 10f)))
        rule.setContent {
            viewport = restored
            Mermaid(
                source = source,
                options = MermaidOptions(MermaidAdaptation.AS_AUTHORED),
                viewportState = restored,
                onStateChange = { state = it },
                modifier = Modifier.fillMaxWidth().testTag("diagram"),
            )
        }
        awaitReady()
        assertFalse(restored.isTransformed)
        assertEquals(11f / 14f, restored.scale, 0.001f)
    }
}
