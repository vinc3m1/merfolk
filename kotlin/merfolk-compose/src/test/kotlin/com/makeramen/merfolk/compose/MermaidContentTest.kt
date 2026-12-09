package com.makeramen.merfolk.compose

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.onNodeWithContentDescription
import android.os.Looper
import org.junit.Assert.assertSame
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.unit.dp
import com.makeramen.merfolk.android.DiagramFit
import com.makeramen.merfolk.android.MermaidDebug
import com.makeramen.merfolk.android.contentDescription
import com.makeramen.merfolk.android.renderBlocking
import com.makeramen.merfolk.core.DiagnosticCode
import com.makeramen.merfolk.core.MermaidAdaptation
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidOptions
import com.makeramen.merfolk.core.MermaidElementKind
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidTapEvent
import com.makeramen.merfolk.core.MermaidZoom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The Compose `Mermaid()`'s content identity on Robolectric, as merfolk-android's
 * MermaidViewContentTest: a source recomposed to unrelated content never shows, reads out or keeps
 * the previous diagram, even when the new source fails; an edit keeps its last good one, which stays
 * composed behind the error; a content
 * id decides; a diagram taller than Constraints can hold lays out; and a given `MermaidState.Ready`
 * draws on its first frame with no render, a diagram from other content starting at the initial fit.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class MermaidContentTest {
    // The v2 rule (here and in the other Compose tests): effects run on a StandardTestDispatcher, on
    // the main thread, as the composition's dispatcher runs them in an app. The v1 rule's unconfined
    // dispatcher resumed the render loop (main thread only) on the worker thread of its last parse or
    // layout, which Robolectric's thread check caught on a slow machine (CalledFromWrongThreadException).
    @get:Rule
    val compose = createComposeRule()

    private fun unique(source: String): String = source + "\n%% ${UUID.randomUUID()}\n"

    private val goodA = "flowchart TD\n  A[Alpha] --> B[Beta]\n  B --> C[Gamma]"

    private fun diagramOf(state: MermaidState) = when (state) {
        is MermaidState.Ready -> state.diagram
        is MermaidState.Failed -> state.lastGood
        is MermaidState.Placeholder -> null
    }

    @Test
    fun unrelatedContentNeverShowsThePreviousDiagram() {
        var source by mutableStateOf(unique(goodA))
        val states = ArrayList<MermaidState>()
        compose.setContent { Mermaid(source, Modifier.fillMaxWidth(), onStateChange = { states.add(it) }) }
        compose.waitUntil(20_000) { states.lastOrNull() is MermaidState.Ready }
        compose.onAllNodesWithContentDescription("Alpha, node").assertCountEquals(1)
        val a = (states.last() as MermaidState.Ready).diagram
        val before = states.size
        // Recomposed with an unrelated, broken source.
        compose.runOnIdle { source = unique("venn-beta\n") }
        compose.waitForIdle()
        compose.waitUntil(20_000) { states.lastOrNull() is MermaidState.Failed }
        val after = states.subList(before, states.size)
        assertTrue("no state after the switch shows A: $after", after.none { diagramOf(it) === a || diagramOf(it)?.elements?.any { e -> e.id == "node:A" } == true })
        assertNull((states.last() as MermaidState.Failed).lastGood)
        compose.onAllNodesWithContentDescription("Alpha, node").assertCountEquals(0)
    }

    @Test
    fun anEditThatFailsKeepsItsLastGoodDiagram() {
        val good = unique(goodA)
        var source by mutableStateOf(good)
        val states = ArrayList<MermaidState>()
        compose.setContent { Mermaid(source, Modifier.fillMaxWidth(), onStateChange = { states.add(it) }) }
        compose.waitUntil(20_000) { states.lastOrNull() is MermaidState.Ready }
        // The text goes on into an error (past the edge limit): the same content.
        compose.runOnIdle { source = good + (0..500).joinToString("") { "  e$it --> f$it\n" } }
        compose.waitForIdle()
        compose.waitUntil(20_000) { states.lastOrNull() is MermaidState.Failed }
        val failed = states.last() as MermaidState.Failed
        assertNotNull(failed.lastGood)
        compose.onAllNodesWithContentDescription("Alpha, node").assertCountEquals(1)
    }

    @Test
    fun theContentIdDecides() {
        val good = unique(goodA)
        var source by mutableStateOf(good)
        var id by mutableStateOf("doc-1")
        val states = ArrayList<MermaidState>()
        compose.setContent { Mermaid(source, Modifier.fillMaxWidth(), contentId = id, onStateChange = { states.add(it) }) }
        compose.waitUntil(20_000) { states.lastOrNull() is MermaidState.Ready }
        // An edit in the middle that breaks it, the same document: the diagram stays behind the error.
        compose.runOnIdle { source = good.replace("flowchart TD", "flowchar TD") }
        compose.waitForIdle()
        compose.waitUntil(20_000) { states.lastOrNull() is MermaidState.Failed }
        assertNotNull((states.last() as MermaidState.Failed).lastGood)
        compose.onAllNodesWithContentDescription("Alpha, node").assertCountEquals(1)
        // Another document with the same broken text: nothing of the first.
        val before = states.size
        compose.runOnIdle { id = "doc-2" }
        compose.waitForIdle()
        compose.waitUntil(20_000) { states.size > before && states.last() is MermaidState.Failed }
        assertNull((states.last() as MermaidState.Failed).lastGood)
        assertEquals(DiagnosticCode.UNKNOWN_DIAGRAM_TYPE, (states.last() as MermaidState.Failed).diagnostics.first().code)
        compose.onAllNodesWithContentDescription("Alpha, node").assertCountEquals(0)
    }

    @Test
    fun theContainFitFillsABoundedBoxAndScalesWhereTheHeightIsUnbounded() {
        val source = unique("flowchart TD\n  A[Start] --> B[Done]")
        var bounded by mutableStateOf(true)
        var viewport: MermaidViewportState? = null
        val states = ArrayList<MermaidState>()
        compose.setContent {
            val state = rememberMermaidViewportState()
            viewport = state
            val mermaid = @androidx.compose.runtime.Composable {
                Mermaid(source, Modifier.testTag("m").fillMaxWidth(), zoom = MermaidZoom.VIEWER, viewportState = state, onStateChange = { states.add(it) })
            }
            if (bounded) {
                Box(Modifier.size(350.dp, 600.dp)) { mermaid() }
            } else {
                Column(Modifier.verticalScroll(rememberScrollState())) { mermaid() }
            }
        }
        compose.waitUntil(20_000) { states.lastOrNull() is MermaidState.Ready }
        compose.waitForIdle()
        val d = (states.last() as MermaidState.Ready).diagram
        assertTrue("a small diagram: ${d.width} x ${d.height}", d.width * 2 < 350 && d.height * 2 < 600)
        // In a 350 x 600 dp box: the whole box, the diagram at twice its size.
        compose.onNodeWithTag("m").assertWidthIsEqualTo(350.dp).assertHeightIsEqualTo(600.dp)
        assertEquals(2.0, viewport!!.scale, 0.0)
        // With no height bound: the 360 dp width, and the diagram's height at twice its size. A new
        // width class (360 dp, from 320) lays it out again off the main thread, which waitForIdle
        // does not wait for: wait for the new composable's diagram.
        val before = states.size
        compose.runOnIdle { bounded = false }
        compose.waitForIdle()
        compose.waitUntil(20_000) { states.size > before && states.last() is MermaidState.Ready }
        compose.waitForIdle()
        val size = compose.onNodeWithTag("m").fetchSemanticsNode().size
        val expected = DiagramFit.desiredSize(d.width, d.height, 2f, 720, null, MermaidZoom.VIEWER, 14.0)
        assertEquals(720, size.width)
        assertEquals(expected[1], size.height)
        assertEquals(kotlin.math.ceil(d.height * 2 * 2).toInt(), size.height)
    }

    @Test
    fun aGivenReadyStateDrawsOnItsFirstFrameWithNoRender() {
        val context = RuntimeEnvironment.getApplication()
        val d = MermaidDiagram.renderBlocking(context, unique(goodA))
        val builds = MermaidDebug.sceneBuilds
        val hits = MermaidDebug.cacheHits
        compose.setContent { Mermaid(MermaidState.Ready(d), Modifier.fillMaxWidth().testTag("given")) }
        compose.onAllNodesWithContentDescription("Alpha, node").assertCountEquals(1)
        assertEquals(d.contentDescription, compose.onNodeWithTag("given").fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single())
        // Neither a render nor a cache lookup: the diagram is drawn as it is.
        assertEquals(builds, MermaidDebug.sceneBuilds)
        assertEquals(hits, MermaidDebug.cacheHits)
    }

    @Test
    fun aGivenDiagramFromOtherContentStartsAtTheInitialFit() {
        val wide = "flowchart LR\n  A[One] --> B[Two] --> C[Three] --> D[Four] --> E[Five] --> F[Six] --> G[Seven]"
        val context = RuntimeEnvironment.getApplication()
        val asAuthored = MermaidOptions(MermaidAdaptation.AS_AUTHORED)
        val d = MermaidDiagram.renderBlocking(context, unique(wide), options = asAuthored)
        val e = MermaidDiagram.renderBlocking(context, unique(wide), options = asAuthored)
        var state by mutableStateOf<MermaidState>(MermaidState.Ready(d))
        val viewport = MermaidViewportState()
        compose.setContent { Mermaid(state, Modifier.fillMaxWidth(), viewportState = viewport) }
        compose.waitForIdle()
        val base = viewport.scale
        compose.runOnIdle { viewport.zoomTo(2.0) }
        compose.waitForIdle()
        assertTrue(viewport.isTransformed)
        // The same diagram in a new state object: the same content, the zoom stays.
        compose.runOnIdle { state = MermaidState.Ready(d) }
        compose.waitForIdle()
        assertEquals(2.0, viewport.scale, 1e-9)
        // Another render's diagram: other content, back to the initial fit.
        compose.runOnIdle { state = MermaidState.Ready(e) }
        compose.waitForIdle()
        assertFalse(viewport.isTransformed)
        assertEquals(base, viewport.scale, 1e-9)
    }

    /**
     * One rule for new content, the render loop's, for the viewport state as for the view: a state
     * that showed a source and then shows a given diagram (its own, even) starts at the initial fit, as
     * `MermaidView.setDiagram` after `setSource` does. It kept the source's zoom, since the state
     * tracked the sources and the given diagrams it saw apart.
     */
    @Test
    fun aGivenDiagramAfterASourceIsNewContentForTheViewportState() {
        val wide = unique("flowchart LR\n  A[One] --> B[Two] --> C[Three] --> D[Four] --> E[Five] --> F[Six] --> G[Seven]")
        // A cold first render on Robolectric is slow (the JIT, the first fonts): warm up first.
        MermaidDiagram.renderBlocking(RuntimeEnvironment.getApplication(), wide, options = MermaidOptions(MermaidAdaptation.AS_AUTHORED))
        val viewport = MermaidViewportState()
        var given by mutableStateOf<MermaidDiagram?>(null)
        val states = ArrayList<MermaidState>()
        compose.setContent {
            val g = given
            if (g == null) {
                Mermaid(wide, Modifier.fillMaxWidth(), options = MermaidOptions(MermaidAdaptation.AS_AUTHORED), viewportState = viewport, onStateChange = { states.add(it) })
            } else {
                Mermaid(MermaidState.Ready(g), Modifier.fillMaxWidth(), viewportState = viewport)
            }
        }
        compose.waitUntil(20_000) { states.lastOrNull() is MermaidState.Ready }
        val ready = (states.last() as MermaidState.Ready).diagram
        compose.waitForIdle()
        compose.runOnIdle { viewport.zoomTo(2.0) }
        compose.waitForIdle()
        assertTrue(viewport.isTransformed)
        compose.runOnIdle { given = ready }
        compose.waitForIdle()
        assertFalse("other content: the initial fit", viewport.isTransformed)
    }

    /**
     * A zoom or a restore asked while no `Mermaid()` shows the state is for whatever content comes
     * next, as the SwiftUI state hands what it was asked with no view to its next view (and as
     * `Mermaid(state)`'s KDoc says); the zoom kept for the content that left goes with that content.
     * New content dropped both.
     */
    @Test
    fun aZoomOrRestoreAskedWhileNoMermaidShowsTheStateIsForTheNextContent() {
        val wide = "flowchart LR\n  A[One] --> B[Two] --> C[Three] --> D[Four] --> E[Five] --> F[Six] --> G[Seven]"
        val context = RuntimeEnvironment.getApplication()
        val asAuthored = MermaidOptions(MermaidAdaptation.AS_AUTHORED)
        val d = MermaidDiagram.renderBlocking(context, unique(wide), options = asAuthored)
        val e = MermaidDiagram.renderBlocking(context, unique(wide), options = asAuthored)
        var shown by mutableStateOf<MermaidDiagram?>(d)
        val viewport = MermaidViewportState()
        compose.setContent { shown?.let { Mermaid(MermaidState.Ready(it), Modifier.fillMaxWidth(), viewportState = viewport) } }
        compose.waitForIdle()
        compose.runOnIdle { viewport.zoomTo(2.0) }
        compose.runOnIdle { shown = null }
        compose.waitForIdle()
        // Asked with no Mermaid(): for the next content, which is other content.
        compose.runOnIdle { viewport.zoomTo(1.5) }
        compose.runOnIdle { shown = e }
        compose.waitForIdle()
        assertEquals(1.5, viewport.scale, 1e-9)
        assertTrue(viewport.isTransformed)
        // A restore the same way.
        val snapshot = com.makeramen.merfolk.core.MermaidViewportSnapshot(2.5, 200.0, 20.0)
        compose.runOnIdle { shown = null }
        compose.waitForIdle()
        compose.runOnIdle { viewport.restore(snapshot) }
        compose.runOnIdle { shown = d }
        compose.waitForIdle()
        assertEquals(2.5, viewport.scale, 1e-9)
        assertEquals(snapshot.centerX, viewport.snapshot!!.centerX, 0.5)
        // The zoom kept for the content that left goes with it.
        compose.runOnIdle { shown = null }
        compose.waitForIdle()
        compose.runOnIdle { shown = e }
        compose.waitForIdle()
        assertFalse(viewport.isTransformed)
    }

    /**
     * A restore or a zoom asked in the same handler as new content is for that content, as
     * `MermaidView.setSource` and then `restoreViewport` are: the state hears of the content only at
     * the next composition, and applied the call to the last content, then reset it. A call that a
     * layout has had is the last content's, and new content after it starts at the fit.
     */
    @Test
    fun aRestoreOrZoomAskedWithNewContentIsForThatContent() {
        val wide = "flowchart LR\n  A[One] --> B[Two] --> C[Three] --> D[Four] --> E[Five] --> F[Six] --> G[Seven]"
        val context = RuntimeEnvironment.getApplication()
        val asAuthored = MermaidOptions(MermaidAdaptation.AS_AUTHORED)
        val d = MermaidDiagram.renderBlocking(context, unique(wide), options = asAuthored)
        val e = MermaidDiagram.renderBlocking(context, unique(wide), options = asAuthored)
        var state by mutableStateOf<MermaidState>(MermaidState.Ready(d))
        val viewport = MermaidViewportState()
        compose.setContent { Mermaid(state, Modifier.fillMaxWidth(), viewportState = viewport) }
        compose.waitForIdle()
        val snapshot = com.makeramen.merfolk.core.MermaidViewportSnapshot(2.5, 200.0, 20.0)
        compose.runOnIdle {
            state = MermaidState.Ready(e)
            viewport.restore(snapshot)
        }
        compose.waitForIdle()
        assertEquals(2.5, viewport.scale, 1e-9)
        assertEquals(snapshot.centerX, viewport.snapshot!!.centerX, 0.5)
        assertEquals(snapshot.centerY, viewport.snapshot!!.centerY, 0.5)
        compose.runOnIdle {
            state = MermaidState.Ready(d)
            viewport.zoomTo(1.5)
        }
        compose.waitForIdle()
        assertEquals(1.5, viewport.scale, 1e-9)
        assertTrue(viewport.isTransformed)
        // Asked on its own, then laid out: the next content is new and starts at the fit.
        compose.runOnIdle { viewport.zoomTo(2.0) }
        compose.waitForIdle()
        compose.runOnIdle { state = MermaidState.Ready(e) }
        compose.waitForIdle()
        assertFalse(viewport.isTransformed)
        // A zoom that changes nothing is had by a layout all the same.
        compose.runOnIdle { viewport.zoomTo(viewport.scale) }
        compose.waitForIdle()
        compose.runOnIdle { state = MermaidState.Ready(d) }
        compose.waitForIdle()
        assertFalse(viewport.isTransformed)
    }

    /** The same from a source: new content shown from a placeholder, then rendered. */
    @Test
    fun aRestoreAskedWithANewSourceIsForThatSource() {
        val wide = "flowchart LR\n  A[One] --> B[Two] --> C[Three] --> D[Four] --> E[Five] --> F[Six] --> G[Seven]"
        val asAuthored = MermaidOptions(MermaidAdaptation.AS_AUTHORED)
        // A cold first render on Robolectric is slow (the JIT, the first fonts): warm up first.
        MermaidDiagram.renderBlocking(RuntimeEnvironment.getApplication(), unique(wide), options = asAuthored)
        var source by mutableStateOf(unique(wide))
        val states = ArrayList<MermaidState>()
        val viewport = MermaidViewportState()
        compose.setContent { Mermaid(source, Modifier.fillMaxWidth(), options = asAuthored, viewportState = viewport, onStateChange = { states.add(it) }) }
        compose.waitUntil(20_000) { states.lastOrNull() is MermaidState.Ready }
        compose.waitForIdle()
        val shown = (states.last() as MermaidState.Ready).diagram
        val snapshot = com.makeramen.merfolk.core.MermaidViewportSnapshot(2.5, 200.0, 20.0)
        compose.runOnIdle {
            source = unique(wide)
            viewport.restore(snapshot)
        }
        compose.waitForIdle()
        compose.waitUntil(20_000) { (states.last() as? MermaidState.Ready)?.diagram.let { it != null && it !== shown } }
        compose.waitForIdle()
        assertEquals(2.5, viewport.scale, 1e-9)
        assertEquals(snapshot.centerX, viewport.snapshot!!.centerX, 0.5)
    }

    /**
     * A diagram measured to no height for a moment (a list sizing its row to 0): a zoom asked then
     * waits for a size, as on `MermaidView`, and goes about the centre once there is one. It went
     * about the corner of the 0 x 0 view.
     */
    @Test
    fun aZoomAskedWhileMeasuredToNothingWaitsForASize() {
        val tall = "flowchart TD\n" + (0 until 14).joinToString("\n") { "  N$it[Node $it] --> N${it + 1}[Node ${it + 1}]" }
        val d = MermaidDiagram.renderBlocking(RuntimeEnvironment.getApplication(), unique(tall), options = MermaidOptions(MermaidAdaptation.AS_AUTHORED))
        var height by mutableStateOf(300.dp)
        val sized = MermaidViewportState()
        val resized = MermaidViewportState()
        compose.setContent {
            Column {
                Mermaid(MermaidState.Ready(d), Modifier.fillMaxWidth().height(300.dp), viewportState = sized)
                Mermaid(MermaidState.Ready(d), Modifier.fillMaxWidth().height(height), viewportState = resized)
            }
        }
        compose.waitForIdle()
        compose.runOnIdle { height = 0.dp }
        compose.waitForIdle()
        compose.runOnIdle {
            sized.zoomTo(2.0)
            resized.zoomTo(2.0)
        }
        compose.waitForIdle()
        compose.runOnIdle { height = 300.dp }
        compose.waitForIdle()
        assertEquals(2.0, resized.scale, 1e-9)
        assertEquals(sized.offset, resized.offset)
    }

    /**
     * A good diagram that turns into an error, the same diagram kept behind it: the diagram stays
     * composed, so a zoom animation in flight runs to its end (it stopped where it was, with the
     * content disposed and composed again).
     */
    @Test
    fun aDiagramKeptBehindAnErrorStaysComposed() {
        val wide = "flowchart LR\n  A[One] --> B[Two] --> C[Three] --> D[Four] --> E[Five] --> F[Six] --> G[Seven]"
        val d = MermaidDiagram.renderBlocking(RuntimeEnvironment.getApplication(), unique(wide), options = MermaidOptions(MermaidAdaptation.AS_AUTHORED))
        var state by mutableStateOf<MermaidState>(MermaidState.Ready(d))
        val viewport = MermaidViewportState()
        var scope: CoroutineScope? = null
        compose.setContent {
            scope = rememberCoroutineScope()
            Mermaid(state, Modifier.fillMaxWidth(), viewportState = viewport)
        }
        compose.waitForIdle()
        val base = viewport.scale
        compose.mainClock.autoAdvance = false
        scope!!.launch { viewport.animateZoomTo(2.0) }
        compose.mainClock.advanceTimeBy(100)
        assertTrue("under way", viewport.scale > base && viewport.scale < 2.0)
        state = MermaidState.Failed(emptyList(), d)
        Snapshot.sendApplyNotifications()
        compose.mainClock.advanceTimeBy(400)
        assertEquals("the animation ran to its end", 2.0, viewport.scale, 1e-9)
    }

    /**
     * `MermaidViewportState(restoring)` and a zoom before the first layout (a `LaunchedEffect`): the
     * zoom goes about the restored centre, as the same calls do once it is laid out (only the zoom was
     * kept, at the initial fit). A restore replaces a zoom. The views' one rule; the same test runs
     * on iOS (ViewportStateTests) and for the View (ViewportSnapshotTest).
     */
    @Test
    fun aZoomAfterARestoreBeforeTheFirstLayoutKeepsTheRestoredCentre() {
        val wide = "flowchart LR\n  A[One] --> B[Two] --> C[Three] --> D[Four] --> E[Five] --> F[Six] --> G[Seven]"
        val d = MermaidDiagram.renderBlocking(RuntimeEnvironment.getApplication(), unique(wide), options = MermaidOptions(MermaidAdaptation.AS_AUTHORED))
        val snapshot = com.makeramen.merfolk.core.MermaidViewportSnapshot(1.5, 200.0, 20.0)
        val onScreen = MermaidViewportState()
        val early = MermaidViewportState(restoring = snapshot)
        early.zoomTo(2.0)
        assertEquals("the restore, at the zoom asked after it", com.makeramen.merfolk.core.MermaidViewportSnapshot(2.0, 200.0, 20.0), early.snapshot)
        // A restore at a corner, which the edges clamp at its own scale: the zoom goes about the
        // clamped centre, as on screen (it went about the corner clamped at the zoom's scale).
        val corner = com.makeramen.merfolk.core.MermaidViewportSnapshot(1.5, 0.0, 0.0)
        val cornerOnScreen = MermaidViewportState()
        val cornerEarly = MermaidViewportState(restoring = corner)
        cornerEarly.zoomTo(3.0)
        compose.setContent {
            Column {
                Mermaid(MermaidState.Ready(d), Modifier.fillMaxWidth(), viewportState = onScreen)
                Mermaid(MermaidState.Ready(d), Modifier.fillMaxWidth(), viewportState = early)
                Mermaid(MermaidState.Ready(d), Modifier.fillMaxWidth(), viewportState = cornerOnScreen)
                Mermaid(MermaidState.Ready(d), Modifier.fillMaxWidth(), viewportState = cornerEarly)
            }
        }
        compose.waitForIdle()
        compose.runOnIdle {
            onScreen.restore(snapshot)
            onScreen.zoomTo(2.0)
            cornerOnScreen.restore(corner)
            cornerOnScreen.zoomTo(3.0)
        }
        compose.waitForIdle()
        assertEquals(2.0, onScreen.scale, 1e-9)
        assertEquals(2.0, early.scale, 1e-9)
        assertEquals(onScreen.offset, early.offset)
        assertTrue(early.isTransformed)
        assertEquals(3.0, cornerEarly.scale, 1e-9)
        assertEquals(cornerOnScreen.offset, cornerEarly.offset)
        // A restore after a zoom replaces it.
        val later = MermaidViewportState()
        later.zoomTo(3.0)
        later.restore(snapshot)
        assertEquals(snapshot, later.snapshot)
    }

    @Test
    fun aDiagramTallerThanConstraintsCanHoldLaysOut() {
        // A subgraph around a chain of 250 nodes 34 lines tall: the subgraph's box is taller than
        // the 2^18 px a fixed Constraints height can be beside a phone's width.
        val label = (1..34).joinToString("<br>") { "x" }
        val nodes = (0..250).joinToString("\n") { "    t$it[\"$label\"]" }
        val chain = (0 until 250).joinToString("\n") { "    t$it --> t${it + 1}" }
        val source = unique("flowchart TD\n  subgraph tall [Tall]\n$nodes\n$chain\n  end")
        val states = ArrayList<MermaidState>()
        compose.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Mermaid(source, Modifier.fillMaxWidth(), onStateChange = { states.add(it) })
            }
        }
        compose.waitUntil(60_000) { states.lastOrNull() !is MermaidState.Placeholder && states.isNotEmpty() }
        val ready = states.last()
        assertTrue("ready: $ready", ready is MermaidState.Ready)
        val d = (ready as MermaidState.Ready).diagram
        // At 2x, taller than 2^18 px.
        assertTrue("${d.height} dp", d.height * 2 > (1 shl 18))
        compose.waitForIdle()
        compose.onAllNodesWithContentDescription("Tall", substring = true).assertCountEquals(1)
    }

    @Test
    fun aTapOnThePinnedParticipantRowHitsTheParticipant() {
        val messages = (1..40).joinToString("\n") { "  Alice->>Bob: message number $it" }
        val source = unique("sequenceDiagram\n  participant Alice\n  participant Bob\n$messages")
        val states = ArrayList<MermaidState>()
        val taps = ArrayList<MermaidTapEvent>()
        val viewport = MermaidViewportState()
        lateinit var scroll: ScrollState
        compose.setContent {
            scroll = rememberScrollState()
            Column(Modifier.verticalScroll(scroll)) {
                Mermaid(
                    source, Modifier.fillMaxWidth().testTag("diagram"), viewportState = viewport,
                    onTap = { taps.add(it) }, onStateChange = { states.add(it) },
                )
            }
        }
        compose.waitUntil(20_000) { states.lastOrNull() is MermaidState.Ready }
        val d = (states.last() as MermaidState.Ready).diagram
        assertTrue(d.hasStickyHeader)
        val header = d.scene.stickyHeader!!
        val alice = d.elements.first { it.label.contains("Alice") && it.kind == MermaidElementKind.NODE }
        // The column scrolls the participant row's own place out of sight: it is pinned at the top of what shows.
        compose.waitForIdle()
        val fit = viewport.viewport.fit()
        val by = fit.toViewY(header.bottom) + 600f
        compose.runOnIdle { scroll.dispatchRawDelta(by) }
        compose.waitForIdle()
        val visibleTop = scroll.value.toFloat()
        assertTrue("scrolled: $visibleTop", visibleTop > fit.toViewY(header.bottom))
        val x = fit.toViewX(alice.bounds.left + alice.bounds.width / 2)
        val y = visibleTop + (header.bottom - header.top).toFloat() * fit.scale / 2
        // Where the pinned box is drawn, the diagram beneath is not Alice's box.
        assertTrue(fit.hitTest(d, x, y, 0f)?.id != alice.id)
        // The test's touch positions are from the top-left of what shows of the node.
        compose.onNodeWithTag("diagram").performTouchInput { click(Offset(x, y - visibleTop)) }
        compose.waitUntil(5_000) { taps.isNotEmpty() }
        assertEquals(listOf(alice.id), taps.map { it.id })
    }

    /**
     * A render not back a second after it was asked for (the main looper's clock, which the test
     * moves): a custom placeholder is told in its scope, the default one shows the indicator and
     * "Drawing…" as a polite live region, and both go once the diagram lands.
     */
    @Test
    fun aRenderNotBackAfterASecondTellsThePlaceholderItIsDrawing() {
        val faults = Class.forName("com.makeramen.merfolk.android.RenderFaults").getField("inject")
        val held = java.util.concurrent.CountDownLatch(1)
        val hold: (String) -> Unit = { if (it == "layout") held.await(20, java.util.concurrent.TimeUnit.SECONDS) }
        val seen = ArrayList<Boolean>()
        val states = ArrayList<MermaidState>()
        faults.set(null, hold)
        try {
            compose.setContent {
                Column {
                    Mermaid(
                        unique(goodA), Modifier.fillMaxWidth(), onStateChange = { states.add(it) },
                        placeholder = { height ->
                            seen.add(isDrawing)
                            Box(Modifier.fillMaxWidth().height(height))
                        },
                    )
                    Mermaid(unique(goodA), Modifier.fillMaxWidth())
                }
            }
            compose.waitForIdle()
            assertTrue(seen.isNotEmpty())
            assertFalse(seen.last())
            compose.onAllNodesWithContentDescription("Drawing…").assertCountEquals(0)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1_000))
            compose.waitForIdle()
            assertTrue(seen.last())
            assertTrue("${states.last()}", (states.last() as MermaidState.Placeholder).isDrawing)
            compose.onAllNodesWithContentDescription("Drawing…").assertCountEquals(1)
            compose.onNodeWithContentDescription("Drawing…")
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        } finally {
            faults.set(null, null)
            held.countDown()
        }
        compose.waitUntil(20_000) { states.lastOrNull() is MermaidState.Ready }
        compose.waitForIdle()
        compose.onAllNodesWithContentDescription("Drawing…").assertCountEquals(0)
    }

    /** While a stream's next text is slow, its last good diagram stays, with the pill over it and its state description. */
    @Test
    fun aStreamKeepsItsLastGoodDiagramWithThePillWhileTheNextTextIsSlow() {
        val faults = Class.forName("com.makeramen.merfolk.android.RenderFaults").getField("inject")
        val base = unique(goodA)
        var source by mutableStateOf(base)
        val states = ArrayList<MermaidState>()
        compose.setContent { Mermaid(source, Modifier.fillMaxWidth().testTag("diagram"), isComplete = false, onStateChange = { states.add(it) }) }
        compose.waitUntil(20_000) { states.lastOrNull() is MermaidState.Ready }
        val first = (states.last() as MermaidState.Ready).diagram
        val held = java.util.concurrent.CountDownLatch(1)
        val hold: (String) -> Unit = { if (it == "layout") held.await(20, java.util.concurrent.TimeUnit.SECONDS) }
        faults.set(null, hold)
        try {
            compose.runOnIdle { source = base + "  C --> D[Delta]\n" }
            compose.waitForIdle()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1_000))
            compose.waitForIdle()
            assertSame(first, (states.last() as MermaidState.Ready).diagram)
            compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Drawing…")).assertCountEquals(1)
        } finally {
            faults.set(null, null)
            held.countDown()
        }
        compose.waitUntil(20_000) { (states.lastOrNull() as? MermaidState.Ready)?.diagram?.elements?.any { it.id == "node:D" } == true }
        compose.waitForIdle()
        compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Drawing…")).assertCountEquals(0)
    }

    @Test
    fun runningOutOfMemoryOutsideTheRendersOwnGuardFailsItAndTheComposableGoesOn() {
        // The render loop's fault point, outside the parse's and the layout's own guards: what reaches
        // the holder's exception handler. Set by reflection: merfolk-android's internal test hook.
        val faults = Class.forName("com.makeramen.merfolk.android.RenderFaults").getField("inject")
        var source by mutableStateOf(unique(goodA))
        val states = ArrayList<MermaidState>()
        val fail: (String) -> Unit = { if (it == "loop") throw OutOfMemoryError("test") }
        faults.set(null, fail)
        try {
            compose.setContent { Mermaid(source, Modifier.fillMaxWidth(), onStateChange = { states.add(it) }) }
            compose.waitUntil(20_000) { states.lastOrNull() is MermaidState.Failed }
        } finally {
            faults.set(null, null)
        }
        val failed = states.last() as MermaidState.Failed
        assertEquals(DiagnosticCode.INTERNAL_ERROR, failed.diagnostics.single().code)
        // The composition is alive: the next source draws.
        compose.runOnIdle { source = unique(goodA) }
        compose.waitForIdle()
        compose.waitUntil(20_000) { states.lastOrNull() is MermaidState.Ready }
    }
}
