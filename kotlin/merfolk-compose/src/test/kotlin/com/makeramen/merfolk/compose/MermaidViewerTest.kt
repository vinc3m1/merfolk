package com.makeramen.merfolk.compose

import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.makeramen.merfolk.android.DiagramFit
import com.makeramen.merfolk.android.MermaidConfiguration
import com.makeramen.merfolk.android.MermaidDebug
import com.makeramen.merfolk.android.ViewerChrome
import com.makeramen.merfolk.android.renderBlocking
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidStrings
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.MermaidViewportSnapshot
import com.makeramen.merfolk.core.MermaidZoom
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.util.UUID

/**
 * The Compose full-screen viewer on Robolectric (view API design, section 3.5), as merfolk-android's
 * MermaidViewerTest: it shows the given diagram with no render; it starts from a row's snapshot and its
 * state hands the zoom back however it closes (its close button, back through the host's `Dialog`);
 * copy puts the source on the clipboard; the share slot shows only when given; as authored renders
 * the source again, keeps the given diagram when that fails, and starts at the fit with nothing
 * handed back; a new font lays it out again with the last layout in share meanwhile, and the given
 * diagram after a failure; the bar's labels and roles.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-notnight-xhdpi")
class MermaidViewerTest {
    @get:Rule
    val compose = createComposeRule()

    @After
    fun tearDown() {
        MermaidConfiguration.strings = MermaidStrings()
        MermaidConfiguration.workBudget = com.makeramen.merfolk.core.Control.DEFAULT_WORK_BUDGET
    }

    private val context: Context get() = RuntimeEnvironment.getApplication()

    private fun unique(source: String): String = source + "\n%% ${UUID.randomUUID()}\n"

    /** Wider than a phone as authored: adapted to a row's 360 dp it runs down. */
    private val wide = "flowchart LR\n  A[One] --> B[Two] --> C[Three] --> D[Four] --> E[Five] --> F[Six] --> G[Seven]"

    /** A row's diagram: adapted to 360 dp, as `Mermaid()` in a list row lays it out. */
    private fun rowDiagram(source: String): MermaidDiagram = MermaidDiagram.renderBlocking(context, source, widthDp = 360.0)

    /**
     * Waits for a render as authored past [count], idling the composition between looks: the render
     * a recomposition starts goes on only once the rule has run that recomposition.
     */
    private fun awaitRendersPast(count: Int) {
        val deadline = System.nanoTime() + 20_000_000_000L
        while (authoredRenders.get() <= count && System.nanoTime() < deadline) {
            compose.waitForIdle()
            Thread.sleep(10)
        }
        compose.waitForIdle()
        assertTrue("timed out waiting for a render as authored", authoredRenders.get() > count)
    }

    private val hasButtonRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

    @Test
    fun theViewerShowsTheGivenDiagramWithNoRender() {
        val d = rowDiagram(unique(wide))
        val builds = MermaidDebug.sceneBuilds
        val parses = MermaidDebug.parses
        val state = MermaidViewportState()
        compose.setContent { MermaidViewer(d, onClose = {}, viewportState = state) }
        compose.waitForIdle()
        assertEquals("no render", builds, MermaidDebug.sceneBuilds)
        assertEquals("no parse", parses, MermaidDebug.parses)
        compose.onAllNodesWithContentDescription("One, node").assertCountEquals(1)
        // At the viewer's fit, the diagram filling what the bar leaves inside a 16 dp margin, the
        // contain fit computed in that box.
        assertFalse(state.isTransformed)
        assertNull(state.snapshot)
        val inset = ViewerChrome.DIAGRAM_INSET_DP.toInt()
        assertEquals((360 - 2 * inset) * 2, state.width)
        assertEquals((800 - 56 - 2 * inset) * 2, state.height)
        val contain = DiagramFit.containZoom(d.width * 2, d.height * 2, state.width.toDouble(), state.height.toDouble(), MermaidZoom.VIEWER.maxScale)
        assertTrue("fitted to the box, not enlarged to the 2x cap: $contain", contain < MermaidZoom.CONTAIN_MAX_SCALE)
        assertEquals(contain, state.scale, 1e-6)
    }

    @Test
    fun theViewerStartsFromTheRowsZoomAndHandsItsOwnBackOnClose() {
        val d = rowDiagram(unique(wide))
        val snapshot = MermaidViewportSnapshot(2.0, d.width / 2, d.height / 3)
        val viewer = MermaidViewportState(restoring = snapshot)
        var closedWith: MermaidViewportSnapshot? = null
        var closes = 0
        compose.setContent {
            MermaidViewer(d, onClose = { closes++; closedWith = viewer.snapshot }, viewportState = viewer)
        }
        compose.waitForIdle()
        assertEquals(2.0, viewer.scale, 1e-9)
        assertEquals(snapshot.centerX, viewer.snapshot!!.centerX, 0.5)
        compose.runOnIdle { viewer.zoomTo(3.0) }
        compose.onNodeWithContentDescription("Close").performClick()
        compose.waitForIdle()
        assertEquals(1, closes)
        assertEquals(3.0, closedWith!!.scale, 1e-9)
        // The row takes it.
        val row = MermaidViewportState()
        row.restore(closedWith!!)
        assertEquals(closedWith, row.snapshot)
    }

    @Test
    fun backThroughTheHostsDialogHandsTheZoomBack() {
        val d = rowDiagram(unique(wide))
        val viewer = MermaidViewportState(restoring = MermaidViewportSnapshot(2.0, d.width / 2, d.height / 3))
        var open = true
        var handedBack: MermaidViewportSnapshot? = null
        var closes = 0
        compose.setContent {
            if (open) {
                val close = { closes++; handedBack = viewer.snapshot; open = false }
                Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
                    MermaidViewer(d, onClose = close, viewportState = viewer)
                }
            }
        }
        compose.waitForIdle()
        assertEquals(2.0, viewer.scale, 1e-9)
        compose.runOnIdle { viewer.zoomTo(2.5) }
        compose.waitForIdle()
        @Suppress("DEPRECATION")
        compose.runOnIdle { ShadowDialog.getLatestDialog().onBackPressed() }
        compose.waitForIdle()
        assertEquals(1, closes)
        assertEquals(2.5, handedBack!!.scale, 1e-9)
        // After the dialog has gone, the state still holds the viewer's zoom.
        assertEquals(handedBack, viewer.snapshot)
    }

    @Test
    fun copyPutsTheSourceOnTheClipboard() {
        val source = unique(wide)
        val d = rowDiagram(source)
        compose.setContent { MermaidViewer(d, onClose = {}, source = source) }
        compose.onNodeWithContentDescription("Copy source").performClick()
        compose.waitForIdle()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        assertEquals(source, clipboard.primaryClip!!.getItemAt(0).text.toString())
    }

    @Test
    fun copyIsHiddenWithNoSourceOrWhenTurnedOff() {
        val source = unique(wide)
        val d = rowDiagram(source)
        var shows by mutableStateOf(false)
        var src: String? by mutableStateOf(source)
        compose.setContent { MermaidViewer(d, onClose = {}, source = src, showsCopySource = shows) }
        compose.onAllNodesWithContentDescription("Copy source").assertCountEquals(0)
        compose.runOnIdle { shows = true }
        compose.onAllNodesWithContentDescription("Copy source").assertCountEquals(1)
        compose.runOnIdle { src = null }
        compose.onAllNodesWithContentDescription("Copy source").assertCountEquals(0)
    }

    @Test
    fun theShareSlotShowsOnlyWhenGiven() {
        val d = rowDiagram(unique(wide))
        var withShare by mutableStateOf(false)
        var given: MermaidDiagram? = null
        compose.setContent {
            MermaidViewer(
                d, onClose = {},
                share = if (withShare) {
                    { shown -> given = shown; Box(Modifier.size(48.dp).testTag("share")) }
                } else {
                    null
                },
            )
        }
        compose.onAllNodesWithTag("share").assertCountEquals(0)
        compose.runOnIdle { withShare = true }
        compose.onNodeWithTag("share").assertWidthIsEqualTo(48.dp)
        assertSame(d, given)
    }

    @Test
    fun asAuthoredRendersAgainAndStartsAtTheFit() {
        val source = unique(wide)
        val d = rowDiagram(source)
        assertTrue("the row's diagram is adapted: ${d.adaptations}", d.adaptations.isNotEmpty())
        val host = MermaidViewportState(restoring = MermaidViewportSnapshot(2.0, d.width / 2, d.height / 3))
        var shown: MermaidDiagram? = null
        val renders = authoredRenders.get()
        compose.setContent {
            MermaidViewer(d, onClose = {}, source = source, asAuthored = true, viewportState = host, share = { shown = it })
        }
        compose.waitUntil(20_000) { authoredRenders.get() > renders }
        compose.waitForIdle()
        val authored = shown!!
        assertNotSame(d, authored)
        assertTrue("as authored: ${authored.adaptations}", authored.adaptations.isEmpty())
        assertTrue("left to right: ${authored.width} x ${authored.height}", authored.width > authored.height)
        // The row's zoom was not taken, and none is handed back.
        assertFalse(host.isTransformed)
        assertNull(host.snapshot)
        // Drawn: its first node is in the semantics, once.
        compose.onAllNodesWithContentDescription("One, node").assertCountEquals(1)
    }

    @Test
    fun asAuthoredKeepsTheGivenDiagramWhenTheRenderFails() {
        val d = rowDiagram(unique(wide))
        var shown: MermaidDiagram? = null
        val renders = authoredRenders.get()
        compose.setContent {
            MermaidViewer(d, onClose = {}, source = "not a diagram ${UUID.randomUUID()}", asAuthored = true, share = { shown = it })
        }
        compose.waitUntil(20_000) { authoredRenders.get() > renders }
        compose.waitForIdle()
        assertSame(d, shown)
        compose.onAllNodesWithContentDescription("One, node").assertCountEquals(1)
    }

    @Test
    fun aNewFontKeepsTheLayoutAsAuthoredInShareUntilTheNewOneIsReady() {
        val source = unique(wide)
        val d = rowDiagram(source)
        var style by mutableStateOf(MermaidStyle())
        val shown = mutableListOf<MermaidDiagram>()
        val renders = authoredRenders.get()
        compose.setContent {
            MermaidViewer(d, onClose = {}, source = source, asAuthored = true, style = style, share = { shown += it })
        }
        compose.waitUntil(20_000) { authoredRenders.get() > renders }
        compose.waitForIdle()
        val first = shown.last()
        assertNotSame(d, first)
        val again = authoredRenders.get()
        val from = shown.size
        compose.runOnIdle { style = style.withFontSize(24.0) }
        awaitRendersPast(again)
        // Never the row's diagram meanwhile: the last layout as authored, then the new one.
        val since = shown.drop(from)
        assertTrue("the row's diagram came back: $since", since.none { it === d })
        val second = shown.last()
        assertNotSame(first, second)
        assertTrue("larger text, taller boxes: ${second.height} against ${first.height}", second.height > first.height)
    }

    @Test
    fun aNewFontScaleLaysTheSourceOutAgainAsAuthored() {
        val source = unique(wide)
        val d = rowDiagram(source)
        val shown = mutableListOf<MermaidDiagram>()
        var view: android.view.View? = null
        val renders = authoredRenders.get()
        compose.setContent {
            view = LocalView.current
            MermaidViewer(d, onClose = {}, source = source, asAuthored = true, share = { shown += it })
        }
        compose.waitUntil(20_000) { authoredRenders.get() > renders }
        compose.waitForIdle()
        val first = shown.last()
        assertNotSame(d, first)
        val resources = view!!.context.resources
        val before = Configuration(resources.configuration)
        try {
            // The system's text size, as an activity that handles the change itself gets it.
            val again = authoredRenders.get()
            val from = shown.size
            val larger = Configuration(before).apply { fontScale = 1.5f }
            compose.runOnIdle { configure(view!!, larger) }
            awaitRendersPast(again)
            assertTrue("the row's diagram came back", shown.drop(from).none { it === d })
            val second = shown.last()
            assertNotSame(first, second)
            assertTrue("larger text, taller boxes: ${second.height} against ${first.height}", second.height > first.height)
        } finally {
            compose.runOnIdle { configure(view!!, before) }
        }
    }

    /** [view]'s context given [configuration], as an activity that handles the change itself is. */
    private fun configure(view: android.view.View, configuration: Configuration) {
        @Suppress("DEPRECATION")
        view.context.resources.updateConfiguration(configuration, view.context.resources.displayMetrics)
        view.dispatchConfigurationChanged(configuration)
    }

    @Test
    fun aNewFontThatFailsToLayOutShowsTheGivenDiagram() {
        val source = unique(wide)
        val d = rowDiagram(source)
        var style by mutableStateOf(MermaidStyle())
        var shown: MermaidDiagram? = null
        val renders = authoredRenders.get()
        compose.setContent {
            MermaidViewer(d, onClose = {}, source = source, asAuthored = true, style = style, share = { shown = it })
        }
        compose.waitUntil(20_000) { authoredRenders.get() > renders }
        compose.waitForIdle()
        assertNotSame(d, shown)
        // A budget no layout fits in.
        MermaidConfiguration.workBudget = 1
        val again = authoredRenders.get()
        compose.runOnIdle { style = style.withFontSize(24.0) }
        awaitRendersPast(again)
        assertSame(d, shown)
    }

    @Test
    fun theBarsButtonsAreLabelledButtons() {
        val d = rowDiagram(unique(wide))
        compose.setContent { MermaidViewer(d, onClose = {}, source = "flowchart TD\n  A --> B") }
        for (label in listOf("Close", "Copy source")) {
            compose.onNodeWithContentDescription(label)
                .assert(hasButtonRole)
                .assertHasClickAction()
                .assertWidthIsEqualTo(48.dp)
                .assertHeightIsEqualTo(48.dp)
        }
    }

    @Test
    fun theHostsWordsLabelTheButtons() {
        MermaidConfiguration.strings = object : MermaidStrings() {
            override val close: String get() = "Fermer"
            override val copySource: String get() = "Copier la source"
        }
        val d = rowDiagram(unique(wide))
        compose.setContent { MermaidViewer(d, onClose = {}, source = "flowchart TD\n  A --> B") }
        compose.onNodeWithContentDescription("Fermer").assert(hasButtonRole)
        compose.onNodeWithContentDescription("Copier la source").assert(hasButtonRole)
    }
}
