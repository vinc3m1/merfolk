package com.makeramen.merfolk.android

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import com.makeramen.merfolk.core.Control
import com.makeramen.merfolk.core.MermaidColorScheme
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidStrings
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.MermaidViewportSnapshot
import com.makeramen.merfolk.core.MermaidZoom
import com.makeramen.merfolk.core.Tokens
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The full-screen viewer on Robolectric (view API design, section 3.5): [MermaidViewerView] shows the
 * given diagram with no render, starts from a row's snapshot and hands its zoom back however
 * [MermaidViewerDialog] closes (its close button, back); copy puts the source on the clipboard; share
 * shows only with a handler; as authored renders the source again, keeps the given diagram when that
 * fails, and starts at the fit with no snapshot in or out; a new font lays it out again with the last
 * layout on screen and in share meanwhile, and the given diagram in both when that fails; the bar's
 * labels, roles and colours. The
 * same rules run for Compose in merfolk-compose's MermaidViewerTest and on iOS in
 * swift/Tests/MerfolkUIKitTests/ViewerTests.swift.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-notnight-xhdpi")
class MermaidViewerTest {
    private lateinit var activity: Activity
    private val looper get() = shadowOf(Looper.getMainLooper())

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    }

    @After
    fun tearDown() {
        MermaidConfiguration.strings = MermaidStrings()
        MermaidConfiguration.workBudget = Control.DEFAULT_WORK_BUDGET
        RenderFaults.inject = null
    }

    private fun idleUntil(what: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + 20_000_000_000L
        while (!condition() && System.nanoTime() < deadline) {
            looper.idleFor(Duration.ofMillis(5))
            Thread.sleep(5)
        }
        looper.idle()
        assertTrue("timed out waiting for $what", condition())
    }

    private fun unique(source: String): String = source + "\n%% ${UUID.randomUUID()}\n"

    /** Wider than a phone as authored: adapted to the row's width it runs down. */
    private val wide = "flowchart LR\n  A[One] --> B[Two] --> C[Three] --> D[Four] --> E[Five] --> F[Six] --> G[Seven]"

    /** A row as a list has it: as wide as the activity, adapted to its width, its diagram ready. */
    private fun row(source: String): MermaidView {
        val view = MermaidView(activity)
        activity.setContentView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        view.setSource(source)
        idleUntil("the row: ${view.state}") { view.state is MermaidState.Ready && view.height > 0 && view.diagramFit() != null }
        return view
    }

    private fun viewerReady(viewer: MermaidViewerView) {
        idleUntil("the viewer laid out") { viewer.mermaidView.diagramFit() != null && viewer.mermaidView.height > 0 }
    }

    /** The diagram point at the centre of [view] now. */
    private fun centre(view: MermaidView): DoubleArray {
        val fit = view.diagramFit()!!
        val w = view.width - view.paddingLeft - view.paddingRight
        val h = view.height - view.paddingTop - view.paddingBottom
        return doubleArrayOf(fit.toDiagramX(w / 2f), fit.toDiagramY(h / 2f))
    }

    @Test
    fun theViewerShowsTheGivenDiagramWithNoRender() {
        val source = unique(wide)
        val d = row(source).diagram!!
        val viewer = MermaidViewerView(activity)
        activity.setContentView(viewer, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        viewer.setDiagram(d, source)
        // Ready on the frame it is set.
        assertSame(d, (viewer.mermaidView.state as MermaidState.Ready).diagram)
        viewerReady(viewer)
        assertEquals(0, viewer.mermaidView.renderCount)
        assertEquals(MermaidZoom.VIEWER, viewer.zoom)
        assertNull("at the initial fit", viewer.viewportSnapshot)
        // The diagram fills what the bar leaves.
        val density = activity.resources.displayMetrics.density
        val bar = (ViewerChrome.BAR_HEIGHT_DP * density).toInt()
        val v = viewer.mermaidView
        assertEquals(viewer.height - bar, v.height)
        assertEquals(viewer.width, v.width)
        // Inside a 16 dp margin, its padding: the contain fit is computed in the box inside it.
        val inset = (ViewerChrome.DIAGRAM_INSET_DP * density).toInt()
        assertEquals(listOf(inset, inset, inset, inset), listOf(v.paddingLeft, v.paddingTop, v.paddingRight, v.paddingBottom))
        val boxWidth = v.width - 2 * inset
        val boxHeight = v.height - 2 * inset
        val contain = DiagramFit.containZoom(d.width * density, d.height * density, boxWidth.toDouble(), boxHeight.toDouble(), v.zoom.maxScale)
        assertTrue("fitted to the box, not enlarged to the 2x cap: $contain", contain < MermaidZoom.CONTAIN_MAX_SCALE)
        assertEquals(contain, v.scale, 1e-6)
        // Whole inside the box, and against it on one axis.
        val fit = v.diagramFit()!!
        val left = fit.toViewX(0.0)
        val top = fit.toViewY(0.0)
        val right = fit.toViewX(d.width)
        val bottom = fit.toViewY(d.height)
        assertTrue("inside the margin: $left, $top, $right, $bottom in $boxWidth x $boxHeight", left >= -0.5f && top >= -0.5f && right <= boxWidth + 0.5f && bottom <= boxHeight + 0.5f)
        assertTrue("against the margin on one axis", (left < 0.5f && right > boxWidth - 0.5f) || (top < 0.5f && bottom > boxHeight - 0.5f))
    }

    @Test
    fun theSameStreamsNextDiagramKeepsTheViewersZoomAndAnotherStreamsStartsAtTheFit() {
        val first = unique("flowchart LR\n  A[One] --> B[Two] --> C[Three]") + "\n"
        val grown = "$first  C --> D[Four] --> E[Five]\n"
        val row = row(first)
        val d = row.diagram!!
        row.setSource(grown)
        idleUntil("the grown diagram") { row.diagram !== d && row.state is MermaidState.Ready }
        val e = row.diagram!!
        val viewer = MermaidViewerView(activity)
        activity.setContentView(viewer, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        viewer.setDiagram(d, first)
        viewerReady(viewer)
        viewer.mermaidView.zoomTo(3.0)
        looper.idle()
        val zoomed = viewer.mermaidView.scale
        assertTrue(viewer.viewportSnapshot != null)
        // The stream grew: the same content, so the viewer keeps its zoom, as Compose's MermaidViewer does.
        viewer.setDiagram(e, grown)
        looper.idle()
        assertSame(e, viewer.mermaidView.diagram)
        assertEquals(zoomed, viewer.mermaidView.scale, 1e-6)
        assertTrue(viewer.viewportSnapshot != null)
        // Another stream's diagram: new content, at the viewer's fit.
        val other = row(unique(grown)).diagram!!
        activity.setContentView(viewer, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        viewer.setDiagram(other, grown)
        viewerReady(viewer)
        assertNull(viewer.viewportSnapshot)
    }

    /** A row zoomed in and panned along, and its snapshot. */
    private fun zoomedRow(): Pair<MermaidView, MermaidViewportSnapshot> {
        val row = row(unique(wide))
        row.zoomTo(2.0)
        assertTrue(row.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
        looper.idle()
        return row to row.viewportSnapshot!!
    }

    /** A dialog for the row's diagram, started from its snapshot and shown, with its dismissal recorded. */
    private class Shown(val dialog: MermaidViewerDialog) {
        var dismissed: MermaidViewportSnapshot? = null
        var dismissals = 0
        var cancels = 0
    }

    private fun show(row: MermaidView, snapshot: MermaidViewportSnapshot): Shown {
        val dialog = MermaidViewerDialog(activity, row.diagram!!, row.source)
        dialog.viewer.style = row.style
        dialog.restoreViewport(snapshot)
        val shown = Shown(dialog)
        dialog.setOnDismissListener {
            shown.dismissals++
            shown.dismissed = dialog.viewportSnapshot
        }
        dialog.setOnCancelListener { shown.cancels++ }
        dialog.show()
        viewerReady(dialog.viewer)
        return shown
    }

    @Test
    fun theDialogStartsFromTheRowsZoomAndHandsItsOwnBackOnClose() {
        val (row, snapshot) = zoomedRow()
        val rowCentre = centre(row)
        val shown = show(row, snapshot)
        val viewer = shown.dialog.viewer.mermaidView
        assertTrue(shown.dialog.isShowing)
        assertEquals(snapshot.scale, viewer.scale, 1e-9)
        val c = centre(viewer)
        assertEquals(rowCentre[0], c[0], 0.5)
        // The viewer is taller than the row: its centre is the row's, kept off the diagram's edges.
        val shows = (viewer.height - viewer.paddingTop - viewer.paddingBottom) / (snapshot.scale * activity.resources.displayMetrics.density)
        val h = viewer.diagram!!.height
        val y = if (h <= shows) h / 2 else rowCentre[1].coerceIn(shows / 2, h - shows / 2)
        assertEquals(y, c[1], 0.5)
        assertEquals(0, viewer.renderCount)
        // Zoomed further in the viewer, then closed with its button.
        viewer.zoomTo(3.0)
        val moved = viewer.viewportSnapshot!!
        assertEquals(3.0, moved.scale, 1e-9)
        assertTrue(shown.dialog.viewer.buttons[0].performClick())
        looper.idle()
        assertFalse(shown.dialog.isShowing)
        assertEquals(1, shown.dismissals)
        assertEquals("the close button dismisses, it does not cancel", 0, shown.cancels)
        assertEquals(moved, shown.dismissed)
        // The host hands it back: the row has the viewer's zoom.
        row.restoreViewport(shown.dismissed!!)
        assertEquals(3.0, row.scale, 1e-9)
    }

    @Test
    fun backCancelsTheDialogAndItsZoomIsHandedBack() {
        val (row, snapshot) = zoomedRow()
        val shown = show(row, snapshot)
        val viewer = shown.dialog.viewer.mermaidView
        viewer.zoomTo(1.5)
        val moved = viewer.viewportSnapshot!!
        shown.dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        shown.dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
        looper.idle()
        assertFalse(shown.dialog.isShowing)
        assertEquals(1, shown.cancels)
        assertEquals(1, shown.dismissals)
        assertEquals(moved, shown.dismissed)
        // Reset to the fit in the viewer: nothing to hand back, so the host resets the row.
        val again = show(row, snapshot)
        again.dialog.viewer.mermaidView.resetZoom()
        again.dialog.cancel()
        looper.idle()
        assertEquals(1, again.dismissals)
        assertNull(again.dismissed)
    }

    @Test
    fun copyPutsTheSourceOnTheClipboard() {
        val source = unique(wide)
        val d = row(source).diagram!!
        val viewer = MermaidViewerView(activity)
        activity.setContentView(viewer)
        viewer.setDiagram(d, source)
        val copy = viewer.buttons[1]
        assertEquals(View.VISIBLE, copy.visibility)
        assertTrue(copy.performClick())
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        assertEquals(source, clipboard.primaryClip!!.getItemAt(0).text.toString())
        // Hidden with no source, or when the host turns it off.
        viewer.showsCopySource = false
        assertEquals(View.GONE, copy.visibility)
        viewer.showsCopySource = true
        viewer.setDiagram(d)
        assertEquals(View.GONE, copy.visibility)
    }

    @Test
    fun shareShowsOnlyWithAHandler() {
        val d = row(unique(wide)).diagram!!
        val viewer = MermaidViewerView(activity)
        activity.setContentView(viewer)
        viewer.setDiagram(d)
        val share = viewer.buttons[2]
        assertEquals(View.GONE, share.visibility)
        var shared: MermaidDiagram? = null
        viewer.onShare = { shared = it }
        assertEquals(View.VISIBLE, share.visibility)
        assertTrue(share.performClick())
        assertSame(d, shared)
        viewer.onShare = null
        assertEquals(View.GONE, share.visibility)
        // The close button is always there; with no handler it does nothing.
        assertEquals(View.VISIBLE, viewer.buttons[0].visibility)
        var closed = 0
        viewer.onClose = { closed++ }
        viewer.buttons[0].performClick()
        assertEquals(1, closed)
    }

    @Test
    fun asAuthoredRendersAgainAndStartsAtTheFit() {
        val (row, snapshot) = zoomedRow()
        val given = row.diagram!!
        assertTrue("the row's diagram is adapted: ${given.adaptations}", given.adaptations.isNotEmpty())
        val viewer = MermaidViewerView(activity)
        activity.setContentView(viewer, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // The render as authored held on its worker until the given diagram is checked: a layout that
        // finishes before the main thread waits for it goes on on the spot (kotlinx's withContext does
        // not dispatch a result that is already there), and on a busy machine the authored diagram
        // replaced the given one inside setDiagram (CI run 46463361057).
        val layout = CountDownLatch(1)
        RenderFaults.inject = { stage -> if (stage == RenderFaults.LAYOUT) layout.await(20, TimeUnit.SECONDS) }
        try {
            viewer.setDiagram(given, row.source, asAuthored = true)
            viewer.restoreViewport(snapshot)
            // The given diagram first, then the one laid out as authored.
            assertSame(given, viewer.mermaidView.diagram)
        } finally {
            layout.countDown()
        }
        idleUntil("laid out as authored") { viewer.showsAuthored }
        viewerReady(viewer)
        val authored = viewer.mermaidView.diagram!!
        assertNotSame(given, authored)
        assertTrue("as authored: ${authored.adaptations}", authored.adaptations.isEmpty())
        assertTrue("left to right: ${authored.width} x ${authored.height}", authored.width > authored.height)
        assertFalse("at the fit", viewer.mermaidView.isTransformed)
        assertEquals("rendered headless, not by the view", 0, viewer.mermaidView.renderCount)
        // Zoomed, it still hands nothing back: its points mean nothing in the row.
        viewer.mermaidView.zoomTo(3.0)
        assertTrue(viewer.mermaidView.isTransformed)
        assertNull(viewer.viewportSnapshot)
        // Share hands over the diagram on screen.
        var shared: MermaidDiagram? = null
        viewer.onShare = { shared = it }
        viewer.buttons[2].performClick()
        assertSame(authored, shared)
    }

    @Test
    fun asAuthoredKeepsTheGivenDiagramWhenTheRenderFails() {
        val given = row(unique(wide)).diagram!!
        val viewer = MermaidViewerView(activity)
        activity.setContentView(viewer, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        viewer.setDiagram(given, "this is not a diagram ${UUID.randomUUID()}", asAuthored = true)
        val render = viewer.authoredRender
        assertNotNull("rendering as authored", render)
        idleUntil("the render ends") { render!!.isCompleted }
        assertFalse(viewer.showsAuthored)
        assertSame(given, viewer.mermaidView.diagram)
        assertTrue(viewer.mermaidView.state is MermaidState.Ready)
        // Without a source, as authored is ignored: no render, and the zoom is handed in and out.
        val (row, snapshot) = zoomedRow()
        viewer.setDiagram(row.diagram!!, null, asAuthored = true)
        assertNull(viewer.authoredRender)
        viewer.restoreViewport(snapshot)
        viewerReady(viewer)
        assertEquals(snapshot.scale, viewer.mermaidView.scale, 1e-9)
        assertNotNull(viewer.viewportSnapshot)
    }

    /** A viewer laying the source of [row] out as authored, its first layout as authored on screen. */
    private fun authoredViewer(row: MermaidView): Pair<MermaidViewerView, MermaidDiagram> {
        val viewer = MermaidViewerView(activity)
        activity.setContentView(viewer, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        viewer.setDiagram(row.diagram!!, row.source, asAuthored = true)
        idleUntil("laid out as authored") { viewer.showsAuthored }
        viewerReady(viewer)
        val first = viewer.mermaidView.diagram!!
        assertNotSame(row.diagram, first)
        return viewer to first
    }

    @Test
    fun aNewFontKeepsTheLayoutAsAuthoredOnScreenAndInShareUntilTheNewOneIsReady() {
        val row = row(unique(wide))
        val (viewer, first) = authoredViewer(row)
        var shared: MermaidDiagram? = null
        viewer.onShare = { shared = it }
        // The new layout held on its worker, so what shows meanwhile can be read.
        val layout = CountDownLatch(1)
        RenderFaults.inject = { stage -> if (stage == RenderFaults.LAYOUT) layout.await(20, TimeUnit.SECONDS) }
        try {
            val before = viewer.authoredRender
            viewer.style = viewer.style.withFontSize(24.0)
            assertNotSame("laid out again", before, viewer.authoredRender)
            assertSame("the last layout as authored stays on screen", first, viewer.mermaidView.diagram)
            assertTrue(viewer.showsAuthored)
            viewer.buttons[2].performClick()
            assertSame("share hands over the diagram on screen", first, shared)
        } finally {
            layout.countDown()
            RenderFaults.inject = null
        }
        idleUntil("the new layout") { viewer.mermaidView.diagram !== first }
        val second = viewer.mermaidView.diagram!!
        assertNotSame(row.diagram, second)
        assertTrue("larger text, taller boxes: ${second.height} against ${first.height}", second.height > first.height)
        viewer.buttons[2].performClick()
        assertSame(second, shared)
        // Colours alone: the same layout.
        val render = viewer.authoredRender
        viewer.style = viewer.style.withColorScheme(MermaidColorScheme.DARK)
        assertSame("no new render", render, viewer.authoredRender)
        assertSame(second, viewer.mermaidView.diagram)
    }

    @Test
    fun aNewFontScaleLaysTheSourceOutAgainAsAuthored() {
        val row = row(unique(wide))
        val (viewer, first) = authoredViewer(row)
        val resources = activity.resources
        val before = Configuration(resources.configuration)
        try {
            // Night mode alone measures nothing anew: no new render.
            val night = Configuration(before)
            night.uiMode = (night.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
            val render = viewer.authoredRender
            configure(viewer, night)
            assertSame("no new render for night mode", render, viewer.authoredRender)
            assertSame(first, viewer.mermaidView.diagram)
            // The system's text size, as an activity that handles the change itself gets it.
            val larger = Configuration(night)
            larger.fontScale = 1.5f
            val layout = CountDownLatch(1)
            RenderFaults.inject = { stage -> if (stage == RenderFaults.LAYOUT) layout.await(20, TimeUnit.SECONDS) }
            try {
                configure(viewer, larger)
                assertNotSame("laid out again", render, viewer.authoredRender)
                assertSame("the last layout as authored stays on screen meanwhile", first, viewer.mermaidView.diagram)
            } finally {
                layout.countDown()
                RenderFaults.inject = null
            }
            idleUntil("the new layout") { viewer.mermaidView.diagram !== first }
            val second = viewer.mermaidView.diagram!!
            assertTrue(viewer.showsAuthored)
            assertTrue("larger text, taller boxes: ${second.height} against ${first.height}", second.height > first.height)
        } finally {
            configure(viewer, before)
        }
    }

    /** [viewer]'s activity given [configuration], as an activity that handles the change itself is. */
    private fun configure(viewer: MermaidViewerView, configuration: Configuration) {
        @Suppress("DEPRECATION")
        activity.resources.updateConfiguration(configuration, activity.resources.displayMetrics)
        viewer.dispatchConfigurationChanged(configuration)
        looper.idle()
    }

    @Test
    fun aNewFontThatFailsToLayOutShowsTheGivenDiagram() {
        val row = row(unique(wide))
        val given = row.diagram!!
        val (viewer, first) = authoredViewer(row)
        var shared: MermaidDiagram? = null
        viewer.onShare = { shared = it }
        // A budget no layout fits in.
        MermaidConfiguration.workBudget = 1
        viewer.style = viewer.style.withFontSize(24.0)
        val render = viewer.authoredRender!!
        idleUntil("the render ends") { render.isCompleted }
        // Not the old layout as authored on screen with share handing over the row's: the given one in both.
        assertSame(given, viewer.mermaidView.diagram)
        assertFalse(viewer.showsAuthored)
        assertTrue(viewer.authoredFailed)
        viewer.buttons[2].performClick()
        assertSame(given, shared)
        // At the viewer's own fit, and nothing handed back, as on iOS and in Compose.
        viewerReady(viewer)
        assertFalse(viewer.mermaidView.isTransformed)
        viewer.mermaidView.zoomTo(3.0)
        assertNull(viewer.viewportSnapshot)
        // Another font that lays out: from the failure, the given diagram stays until it is ready.
        MermaidConfiguration.workBudget = Control.DEFAULT_WORK_BUDGET
        // The new layout held on its worker until the given diagram is checked: one that finishes
        // before the main thread waits for it goes on inside the style's setter (CI, pull request 5).
        val layout = CountDownLatch(1)
        RenderFaults.inject = { stage -> if (stage == RenderFaults.LAYOUT) layout.await(20, TimeUnit.SECONDS) }
        try {
            viewer.style = viewer.style.withFontSize(20.0)
            assertSame(given, viewer.mermaidView.diagram)
        } finally {
            layout.countDown()
            RenderFaults.inject = null
        }
        idleUntil("laid out again") { viewer.showsAuthored }
        assertNotSame(first, viewer.mermaidView.diagram)
    }

    @Test
    fun theBarsButtonsAreLabelledButtons() {
        val d = row(unique(wide)).diagram!!
        val viewer = MermaidViewerView(activity)
        activity.setContentView(viewer)
        viewer.setDiagram(d, "flowchart TD\n  A --> B")
        viewer.onShare = {}
        looper.idle()
        val labels = viewer.buttons.map { it.contentDescription.toString() }
        assertEquals(listOf("Close", "Copy source", "Share"), labels)
        for (b in viewer.buttons) {
            assertEquals(Button::class.java.name, b.accessibilityClassName)
            assertTrue(b.isClickable && b.isFocusable)
            val px = (48 * activity.resources.displayMetrics.density).toInt()
            assertEquals(px, b.width)
            assertEquals(px, b.height)
        }
        // Close leads: before the diagram in reading order, the others trail.
        assertTrue(viewer.buttons[0].left < viewer.buttons[1].left)
        // The host's words.
        MermaidConfiguration.strings = object : MermaidStrings() {
            override val close: String get() = "Fermer"
            override val copySource: String get() = "Copier la source"
            override val share: String get() = "Partager"
        }
        val french = MermaidViewerView(activity)
        assertEquals(listOf("Fermer", "Copier la source", "Partager"), french.buttons.map { it.contentDescription.toString() })
    }

    @Test
    fun theBarTakesTheDiagramsColours() {
        val d = row(unique(wide)).diagram!!
        val viewer = MermaidViewerView(activity)
        activity.setContentView(viewer)
        viewer.setDiagram(d)
        val light = MermaidStyle(colorScheme = MermaidColorScheme.LIGHT)
        viewer.style = light
        assertEquals(SceneRenderer.argb(light.palette(false, d).color(Tokens.BACKGROUND)!!) or -0x1000000, viewer.barColor)
        assertEquals(SceneRenderer.argb(light.palette(false, d).color(Tokens.LINE_COLOR)!!) or -0x1000000, viewer.iconColor)
        val dark = MermaidStyle(colorScheme = MermaidColorScheme.DARK)
        viewer.style = dark
        assertEquals(SceneRenderer.argb(dark.palette(true, d).color(Tokens.BACKGROUND)!!) or -0x1000000, viewer.barColor)
        assertEquals(SceneRenderer.argb(dark.palette(true, d).color(Tokens.LINE_COLOR)!!) or -0x1000000, viewer.iconColor)
        assertTrue(viewer.barIsDark)
    }
}
