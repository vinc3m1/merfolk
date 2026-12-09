package com.makeramen.merfolk.android

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.util.SparseArray
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.ScrollView
import com.makeramen.merfolk.core.DiagnosticCode
import com.makeramen.merfolk.core.EstimatedSize
import com.makeramen.merfolk.core.MermaidAccessibility
import com.makeramen.merfolk.core.MermaidAdaptation
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidElement
import com.makeramen.merfolk.core.MermaidElementKind
import com.makeramen.merfolk.core.MermaidFont
import com.makeramen.merfolk.core.MermaidGestures
import com.makeramen.merfolk.core.MermaidOptions
import com.makeramen.merfolk.core.MermaidPan
import com.makeramen.merfolk.core.MermaidPressEvent
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidStrings
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.MermaidTapEvent
import com.makeramen.merfolk.core.MermaidZoom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
 * MermaidView's render loop on Robolectric (the real StaticLayout measurer and canvas): content
 * identity (a rebound row never shows, reads out or taps the previous diagram; an edit keeps its last
 * good one), the parse off the main thread with a cached first frame, the work budget, the backstop
 * and the "still drawing" state (docs/design/2026-12-01-render-limits.md), taps on pinned
 * labels, the saved zoom, culling, the bounded error message, and a given diagram (setDiagram: ready
 * at once, replaced by a later source, never by an older source's render). The same cases run on the iOS
 * Simulator in swift/Tests/MerfolkUIKitTests/ContentIdentityTests.swift.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class MermaidViewContentTest {
    private lateinit var activity: Activity
    private val looper get() = shadowOf(Looper.getMainLooper())

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    }

    /** A view in the activity, as wide as it and as tall as its diagram. */
    private fun view(): MermaidView {
        val view = MermaidView(activity)
        activity.setContentView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        idle()
        return view
    }

    /** Runs the main looper (and lets the background renders run) until [condition], up to 20 s. */
    private fun idleUntil(what: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + 20_000_000_000L
        while (!condition() && System.nanoTime() < deadline) {
            looper.idleFor(Duration.ofMillis(5))
            Thread.sleep(5)
        }
        looper.idle()
        assertTrue("timed out waiting for $what", condition())
    }

    private fun idle() {
        looper.idle()
    }

    /**
     * Runs [block] with every render's parse and layout held on its worker, then lets them go. A parse
     * and layout that finish before the main thread waits for them go on on the spot (kotlinx's
     * withContext does not dispatch a result that is already there), so on a busy machine a new
     * diagram can land inside setSource; a check of what is shown before the render comes back
     * holds it.
     */
    private fun holdingRenders(block: () -> Unit) {
        val held = CountDownLatch(1)
        RenderFaults.inject = { if (it == RenderFaults.PARSE || it == RenderFaults.LAYOUT) held.await(20, TimeUnit.SECONDS) }
        try {
            block()
        } finally {
            RenderFaults.inject = null
            held.countDown()
        }
    }

    private fun ready(view: MermaidView): MermaidDiagram {
        idleUntil("ready: ${view.state}") { view.state is MermaidState.Ready && view.height > 0 }
        return view.diagram!!
    }

    /** A tap at view pixel ([x], [y]), as the finger would make it; the events it fired. */
    private fun tap(view: MermaidView, x: Float, y: Float): List<MermaidTapEvent> {
        val taps = ArrayList<MermaidTapEvent>()
        view.onTap = { taps.add(it) }
        val t = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0)
        val up = MotionEvent.obtain(t, t + 50, MotionEvent.ACTION_UP, x, y, 0)
        view.dispatchTouchEvent(down)
        looper.idleFor(Duration.ofMillis(50))
        view.dispatchTouchEvent(up)
        // A single tap is confirmed once no second one can follow.
        looper.idleFor(Duration.ofMillis(400))
        down.recycle()
        up.recycle()
        return taps
    }

    /** The centre of [element] in view pixels. */
    private fun centre(view: MermaidView, element: MermaidElement): Pair<Float, Float> {
        val fit = view.diagramFit()!!
        return (fit.toViewX(element.bounds.left + element.bounds.width / 2) + view.paddingLeft) to (fit.toViewY(element.bounds.top + element.bounds.height / 2) + view.paddingTop)
    }

    /** The accessibility children (one per element) the view exposes now. */
    private fun accessibilityChildren(view: MermaidView): Int {
        val provider = view.accessibilityNodeProvider ?: return 0
        val host: AccessibilityNodeInfo = provider.createAccessibilityNodeInfo(View.NO_ID) ?: return 0
        return host.childCount
    }

    private fun unique(source: String): String = source + "\n%% ${UUID.randomUUID()}\n"

    private val goodA = "flowchart TD\n  A[Alpha] --> B[Beta]\n  B --> C[Gamma]"

    @Test
    fun aReboundRowNeverShowsOrTapsThePreviousDiagram() {
        val view = view()
        view.setSource(unique(goodA))
        val shown = ready(view)
        assertTrue(shown.elements.isNotEmpty())
        val (ax, ay) = centre(view, shown.elements.first { it.id == "node:A" })
        assertEquals(listOf("node:A"), tap(view, ax, ay).map { it.id })
        assertTrue(accessibilityChildren(view) > 0)
        // Bound to an unrelated message whose diagram is broken: A goes on this frame, before any render.
        view.setSource(unique("venn-beta\n"))
        assertNull("the previous diagram is gone at once", view.diagram)
        // A placeholder, or B's failure already: the render can end inside setSource, on the main
        // thread, when its parse off the main thread is done before setSource asks for it (withContext
        // does not suspend then), as on a slow CI machine. Never anything of A.
        val now = view.state
        assertTrue("$now", now is MermaidState.Placeholder || (now is MermaidState.Failed && now.lastGood == null))
        assertFalse(view.contentDescription?.contains("Alpha") == true)
        assertEquals(0, accessibilityChildren(view))
        assertTrue("no tap reaches the previous diagram", tap(view, ax, ay).isEmpty())
        // Once B has failed, still nothing of A: not behind the error, not read out, not tapped.
        idleUntil("B failed") { view.state is MermaidState.Failed }
        val failed = view.state as MermaidState.Failed
        assertNull(failed.lastGood)
        assertNull(view.diagram)
        assertEquals(0, accessibilityChildren(view))
        assertTrue(tap(view, ax, ay).isEmpty())
        assertTrue(view.contentDescription.toString().startsWith("Diagram error. MF1001"))
    }

    @Test
    fun anEditToAnIncompleteSourceKeepsItsLastGoodDiagram() {
        val view = view()
        val source = unique(goodA)
        view.setSource(source)
        val good = ready(view)
        // The text goes on with a statement that is not finished yet: what is drawn stays.
        val incomplete = "$source  C --> D[\"op"
        holdingRenders {
            view.setSource(incomplete, false)
            assertSame(good, view.diagram)
        }
        idleUntil("the partial diagram") { view.diagram?.isPartial == true }
        assertTrue(view.state is MermaidState.Ready)
        val shownBefore = view.diagram!!
        assertEquals(good.elements.map { it.id }, shownBefore.elements.map { it.id })
        // The text goes on into an error (past the edge limit): the same content, so A stays behind the error.
        val tooMany = (0..500).joinToString("") { "  e$it --> f$it\n" }
        view.setSource("$incomplete\"]\n$tooMany")
        idleUntil("failed") { view.state is MermaidState.Failed }
        val failed = view.state as MermaidState.Failed
        assertEquals(DiagnosticCode.TOO_MANY_EDGES, failed.diagnostics.first { it.severity == com.makeramen.merfolk.core.Severity.ERROR }.code)
        assertSame("what was on screen stays behind the error", shownBefore, failed.lastGood)
        val (ax, ay) = centre(view, good.elements.first { it.id == "node:A" })
        assertEquals(listOf("node:A"), tap(view, ax, ay).map { it.id })
        assertTrue(accessibilityChildren(view) > 0)
    }

    @Test
    fun aContentIdKeepsTheLastGoodDiagramAcrossAnEditInTheMiddle() {
        val view = view()
        val source = unique(goodA)
        view.setSource(source, contentId = "doc-1")
        val good = ready(view)
        // An edit in the middle that breaks it: with the id, still the same document.
        val broken = source.replace("flowchart TD", "flowchar TD")
        view.setSource(broken, contentId = "doc-1")
        assertSame(good, view.diagram)
        idleUntil("failed") { view.state is MermaidState.Failed }
        assertSame(good, (view.state as MermaidState.Failed).lastGood)
        // Another id is other content, even with the same text.
        view.setSource(broken, contentId = "doc-2")
        assertNull(view.diagram)
        idleUntil("failed again") { view.state is MermaidState.Failed }
        assertNull((view.state as MermaidState.Failed).lastGood)
        assertEquals("doc-2", view.contentId)
        // Cleared for reuse: nothing at all.
        view.clear()
        assertTrue(view.state is MermaidState.Placeholder)
        assertEquals("", view.source)
        assertNull(view.contentId)
    }

    @Test
    fun theParseRunsOffTheMainThreadAndASourceSeenBeforeDrawsOnItsFirstFrame() {
        val source = unique(goodA)
        val first = view()
        // Every parse, on whichever thread runs it: none on the main thread, in setSource or after.
        // (Not "no parse yet when setSource returns": the render's parse, off the main thread, may
        // finish before the main thread reads it; nor the process-wide parse counter, which a render
        // an earlier test cancelled may move as it finishes its parse.)
        val main = Looper.getMainLooper().thread
        val parsedOnMain = java.util.concurrent.atomic.AtomicBoolean()
        val parses = java.util.concurrent.atomic.AtomicInteger()
        RenderFaults.inject = {
            if (it == RenderFaults.PARSE) {
                parses.incrementAndGet()
                if (Thread.currentThread() === main) parsedOnMain.set(true)
            }
        }
        val drawn = try {
            first.setSource(source)
            ready(first)
        } finally {
            RenderFaults.inject = null
        }
        assertTrue("no parse seen", parses.get() > 0)
        assertFalse("parsed on the main thread", parsedOnMain.get())
        assertEquals(1, first.renderCount)
        // A second row with the same source: from the parse and scene caches, no render at all.
        val second = MermaidView(activity)
        val frame = FrameLayout(activity)
        frame.addView(second, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        activity.setContentView(frame)
        second.setSource(source)
        second.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        assertTrue("ready in the measure pass: ${second.state}", second.state is MermaidState.Ready)
        assertEquals(0, second.renderCount)
        // The first row's scene itself, from the scene cache: none was built.
        assertSame(drawn.scene, second.diagram!!.scene)
        assertEquals(drawn.elements.map { it.id }, second.diagram!!.elements.map { it.id })
    }

    /** A flowchart of [n] links: its parse and its layout each make more checks than the backstop's one in 64. */
    private fun chain(n: Int, tag: String): String = "flowchart TD\n" + (0 until n).joinToString("") { "  $tag$it --> $tag${it + 1}\n" }

    /** A backstop whose CPU clock is 31 seconds on at every read once [slow] holds: the next read at a check stops the render. */
    private fun backstop(slow: () -> Boolean = { true }): RenderLimits {
        val offset = java.util.concurrent.atomic.AtomicLong(0L)
        return RenderLimits(com.makeramen.merfolk.core.Control.DEFAULT_WORK_BUDGET, cpuClock = {
            if (slow()) offset.addAndGet(31_000_000_000L)
            ThreadCpuTime.now() + offset.get()
        })
    }

    @Test
    fun aRenderTheBackstopStopsFailsWithMF3014AndIsTriedAgainOnARestart() {
        val view = view()
        view.limits = backstop()
        val source = unique(chain(80, "bk"))
        view.setSource(source)
        idleUntil("failed") { view.state is MermaidState.Failed }
        val failed = view.state as MermaidState.Failed
        assertEquals(DiagnosticCode.TOOK_TOO_LONG, failed.diagnostics.single().code)
        assertTrue(failed.message, failed.message.startsWith("MF3014: This diagram took too long to draw on this device"))
        // Never cached: the device's time, not the diagram's.
        assertFalse(RenderPipeline.hasParse(source))
        // With time again, a new font size (a restart) draws it.
        view.limits = RenderLimits.DEFAULT
        view.style = MermaidStyle(fontSize = 15.0)
        ready(view)
    }

    @Test
    fun aRenderNotBackAfterASecondShowsThatItIsDrawing() {
        val view = view()
        val states = ArrayList<MermaidState>()
        view.onStateChange = { states.add(it) }
        val held = CountDownLatch(1)
        val atLayout = CountDownLatch(1)
        // The layout is held on its worker, as a slow device's would be: the test's clock is the main looper's.
        RenderFaults.inject = {
            if (it == RenderFaults.LAYOUT) {
                atLayout.countDown()
                held.await(20, TimeUnit.SECONDS)
            }
        }
        try {
            val source = unique(goodA)
            view.setSource(source)
            // Waited for with the main looper's clock standing still: a slow machine's parse must not
            // move it. The layout starts once the main thread has shown the parse's estimate. On a busy
            // machine the parse can end before the main thread waits for it, and the render goes on
            // inside setSource: the estimate is then the only state, with no guess from the text first.
            val until = System.nanoTime() + 20_000_000_000L
            while (atLayout.count > 0 && System.nanoTime() < until) {
                looper.idle()
                Thread.sleep(5)
            }
            looper.idle()
            assertEquals("the layout started", 0L, atLayout.count)
            val estimate = view.state as MermaidState.Placeholder
            assertTrue("the parse's estimate: $estimate", estimate.estimate.height > 0.0 && estimate.estimate != EstimatedSize.ofText(source))
            assertSame(estimate, states.last())
            looper.idleFor(Duration.ofMillis(RenderLimits.DRAWING_AFTER_MS - 100))
            assertFalse(view.isDrawing)
            assertFalse((view.state as MermaidState.Placeholder).isDrawing)
            assertNull(androidx.core.view.ViewCompat.getStateDescription(view))
            looper.idleFor(Duration.ofMillis(100))
            // A second after the render was asked for: the placeholder says so, and so does TalkBack, once.
            assertTrue(view.isDrawing)
            val drawing = view.state as MermaidState.Placeholder
            assertTrue(drawing.isDrawing)
            assertSame(drawing, states.last())
            assertEquals("Drawing…", androidx.core.view.ViewCompat.getStateDescription(view))
            assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, view.accessibilityLiveRegion)
            // The default placeholder draws its indicator.
            val plain = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(plain))
            assertTrue("nothing drawn", (0 until plain.height step 2).any { y -> (0 until plain.width step 2).any { x -> plain.getPixel(x, y) != 0 } })
        } finally {
            RenderFaults.inject = null
            held.countDown()
        }
        ready(view)
        assertFalse(view.isDrawing)
        assertNull(androidx.core.view.ViewCompat.getStateDescription(view))
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_NONE, view.accessibilityLiveRegion)
        assertEquals(1, states.count { it is MermaidState.Placeholder && it.isDrawing })
    }

    @Test
    fun aStreamKeepsItsLastGoodDiagramWithTheIndicatorWhileTheNextTextIsSlow() {
        val view = view()
        val base = unique(goodA)
        view.setSource(base, isComplete = false)
        val first = ready(view)
        val held = CountDownLatch(1)
        RenderFaults.inject = { if (it == RenderFaults.LAYOUT) held.await(20, TimeUnit.SECONDS) }
        try {
            view.setSource(base + "  C --> D[Delta]\n", isComplete = false)
            looper.idleFor(Duration.ofMillis(RenderLimits.DRAWING_AFTER_MS))
            idleUntil("drawing") { view.isDrawing }
            // The last good diagram stays, with the indicator over it; the state is still it.
            assertSame(first, view.diagram)
            assertTrue(view.state is MermaidState.Ready)
            assertEquals("Drawing…", androidx.core.view.ViewCompat.getStateDescription(view))
        } finally {
            RenderFaults.inject = null
            held.countDown()
        }
        idleUntil("the next diagram") { view.diagram !== first && !view.isDrawing }
        assertTrue("node:D" in view.diagram!!.elements.map { it.id })
        assertNull(androidx.core.view.ViewCompat.getStateDescription(view))
    }

    @Test
    fun aStreamStopsTryingPrefixesOverTheBudgetUntilItHasGrownByHalfOrIsComplete() {
        val view = view()
        // Enough for the first lines, not for the rest.
        view.limits = RenderLimits(2_000L)
        val head = unique("flowchart TD\n  s0 --> s1\n")
        view.setSource(head, isComplete = false)
        val first = ready(view)
        var text = head
        var i = 1
        // Grow the stream until a prefix runs out of the budget: the last good diagram stays.
        while (true) {
            val before = view.renderCount
            text += "  s$i --> s${i + 1}\n"
            i++
            view.setSource(text, isComplete = false)
            idleUntil("rendered") { view.renderCount > before && !isRendering(view) }
            assertTrue("streaming errors wait: ${view.state}", view.state is MermaidState.Ready)
            if (view.diagram!!.elements.none { it.id == "node:s$i" }) break
            assertTrue("never over the budget", i < 400)
        }
        val over = text.length
        assertTrue(view.diagram !== first)
        // Longer prefixes, short of half as long again, are not tried.
        val renders = view.renderCount
        while ((text.length + 20) * 2 < over * 3) {
            text += "  s$i --> s${i + 1}\n"
            i++
            view.setSource(text, isComplete = false)
        }
        settle()
        assertEquals(renders, view.renderCount)
        assertTrue(view.state is MermaidState.Ready)
        // Half as long again: tried, and still over, the last good diagram stays.
        while (text.length * 2 < over * 3) {
            text += "  s$i --> s${i + 1}\n"
            i++
        }
        view.setSource(text, isComplete = false)
        idleUntil("tried again") { view.renderCount > renders && !isRendering(view) }
        assertTrue(view.state is MermaidState.Ready)
        val tried = view.renderCount
        // Complete: rendered, and over the budget it fails with MF3004.
        view.setSource(text, isComplete = true)
        idleUntil("failed") { view.state is MermaidState.Failed }
        assertTrue(tried < view.renderCount)
        assertEquals(DiagnosticCode.WORK_BUDGET_EXCEEDED, (view.state as MermaidState.Failed).diagnostics.last().code)
    }

    /** True while [view] has a render in flight. */
    private fun isRendering(view: MermaidView): Boolean = view.isRenderInFlight

    /** Lets any render the view started run to its end. */
    private fun settle() {
        repeat(20) {
            looper.idleFor(Duration.ofMillis(5))
            Thread.sleep(5)
        }
        looper.idle()
    }

    @Test
    fun aTapOnThePinnedParticipantRowHitsTheParticipantNotWhatItCovers() {
        val messages = (1..40).joinToString("\n") { "  Alice->>Bob: message number $it" }
        val source = unique("sequenceDiagram\n  participant Alice\n  participant Bob\n$messages")
        val view = MermaidView(activity)
        val scroll = ScrollView(activity)
        scroll.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        activity.setContentView(scroll, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        view.setSource(source)
        val d = ready(view)
        assertTrue("a pinned row: ${d.adaptations}", d.hasStickyHeader)
        val header = d.scene.stickyHeader!!
        val alice = d.elements.first { it.label.contains("Alice") && it.kind == MermaidElementKind.NODE }
        val bob = d.elements.first { it.label.contains("Bob") && it.kind == MermaidElementKind.NODE }
        // Between the two participant boxes, further from both than a tap's tolerance.
        val between = (alice.bounds.left + alice.bounds.width + bob.bounds.left) / 2
        assertTrue("a gap between the boxes", bob.bounds.left - (alice.bounds.left + alice.bounds.width) > 2 * 12.0 + 2)
        val fit = view.diagramFit()!!
        // The parent scrolls the view's top out of sight: the participant row is pinned at the top of what shows.
        val bandMiddle = (header.top + header.bottom) / 2
        var scrolled = 0
        var gapX = 0f
        var gapY = 0f
        for (by in 400..2400 step 37) {
            scroll.scrollTo(0, by)
            idle()
            val y = by + (bandMiddle * fit.scale).toFloat()
            // Between the two participant boxes, where a message line runs under the pinned row.
            val behind = d.hitTest(between, fit.toDiagramY(y), 0.0)
            if (behind != null && behind.kind == MermaidElementKind.EDGE) {
                scrolled = by
                gapX = fit.toViewX(between)
                gapY = y
                break
            }
        }
        assertTrue("found a message under the pinned row", scrolled > 0)
        // The pinned row covers that message: a tap there hits nothing.
        val covered = tap(view, gapX, gapY)
        assertTrue("covered: $covered", covered.isEmpty())
        // A tap on Alice's pinned box hits Alice.
        val (aliceX, _) = centre(view, alice)
        assertEquals(listOf(alice.id), tap(view, aliceX, gapY).map { it.id })
    }

    @Test
    fun theZoomAndPanComeBackAfterTheActivityIsRecreated() {
        val source = unique("flowchart LR\n  A[One] --> B[Two] --> C[Three] --> D[Four] --> E[Five] --> F[Six] --> G[Seven]")
        val view = view()
        view.id = 4242
        view.options = MermaidOptions(MermaidAdaptation.AS_AUTHORED)
        view.setSource(source)
        ready(view)
        val zoomIn = view.createAccessibilityNodeInfo().actionList.first { it.label == "Zoom in" }
        assertTrue(view.performAccessibilityAction(zoomIn.id, null))
        looper.idleFor(Duration.ofMillis(400))
        val zoomed = view.scale
        val fit = view.diagramFit()!!
        val saved = SparseArray<android.os.Parcelable>()
        view.saveHierarchyState(saved)
        // A new view for the recreated activity: the same source, then the saved state.
        val again = view()
        again.id = 4242
        again.options = MermaidOptions(MermaidAdaptation.AS_AUTHORED)
        again.setSource(source)
        again.restoreHierarchyState(saved)
        ready(again)
        assertEquals(zoomed, again.scale, 1e-6)
        val back = again.diagramFit()!!
        assertEquals(fit.offsetX, back.offsetX, 1f)
        assertEquals(fit.offsetY, back.offsetY, 1f)
        // Another diagram does not take it.
        val other = view()
        other.id = 4242
        other.setSource(unique(goodA))
        other.restoreHierarchyState(saved)
        ready(other)
        assertFalse(other.scale > 1.0)
    }

    @Test
    fun aZoomedInDiagramDrawsOnlyWhatShows() {
        val source = unique("flowchart TD\n" + (0 until 40).joinToString("\n") { "  n$it[Node $it] --> n${it + 1}[Node ${it + 1}]" })
        val view = view()
        view.setSource(source)
        val d = ready(view)
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val all = view.drawnOps
        assertTrue(all > 0)
        // Zoomed in, a corner of it shows: far fewer ops are drawn.
        val zoomIn = view.createAccessibilityNodeInfo().actionList.first { it.label == "Zoom in" }
        repeat(3) {
            view.performAccessibilityAction(zoomIn.id, null)
            looper.idleFor(Duration.ofMillis(400))
        }
        val small = Bitmap.createBitmap(view.width, minOf(view.height, 600), Bitmap.Config.ARGB_8888)
        view.draw(Canvas(small))
        assertTrue("${view.drawnOps} of $all ops drawn", view.drawnOps < all / 2)
        assertTrue(d.elements.size > 40)
    }

    @Test
    fun aNamedFontsKeyCannotReadAsAnotherFontsOrAsMoreOfTheFingerprint() {
        val plain = MermaidFont.Named("Inter")
        // A name that, spliced in as it was, would have forged the font scale of the fingerprint.
        val forging = MermaidFont.Named("Inter;fontScale=2.0")
        assertEquals("named:5:Inter", plain.key)
        assertEquals("named:19:Inter;fontScale=2.0", forging.key)
        val a = StaticLayoutTextMeasurer.create(activity, plain).fingerprint
        val b = StaticLayoutTextMeasurer.create(activity, forging).fingerprint
        assertTrue(a != b)
        assertTrue(b.contains("font=named:19:Inter;fontScale=2.0;"))
    }

    @Test
    fun theDefaultErrorStaysAFewLinesHoweverLongTheSourceLine() {
        val view = view()
        // One very long broken line: the error quotes it.
        view.setSource(unique("flowchart TD\n  A[\"" + "x".repeat(20_000)))
        idleUntil("failed") { view.state is MermaidState.Failed && view.height > 0 }
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        assertTrue("${view.errorLines} lines", view.errorLines in 1..4)
    }

    // The review of the render loop: the deadline counts work only, the shared parse cache keeps
    // the rows', the saved zoom checks its content when it is put back, out of memory, low memory,
    // and taps on a Gantt chart's pinned column.

    @Test
    fun aStreamedReplyDoesNotPushAListRowsParseOutOfTheCache() {
        val row = unique(goodA)
        val first = view()
        first.setSource(row)
        ready(first)
        // Another view streams a long reply, each update rendered, then its final text.
        val reply = view()
        val sb = StringBuilder("flowchart TD\n")
        for (i in 0 until 55) {
            sb.append("  r$i[\"").append("label number $i for a long streamed reply ".repeat(3)).append("\"] --> r${i + 1}\n")
            reply.setSource(sb.toString(), isComplete = false)
            val next = "node:r${i + 1}"
            idleUntil("$next drawn") { reply.diagram?.elements?.any { it.id == next } == true }
        }
        reply.setSource(sb.toString(), isComplete = true)
        ready(reply)
        // A fresh row with the first source, measured: drawn on its first frame, with no render.
        val again = MermaidView(activity)
        val frame = FrameLayout(activity)
        frame.addView(again, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        activity.setContentView(frame)
        again.setSource(row)
        again.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        assertTrue("ready on the first measure: ${again.state}", again.state is MermaidState.Ready)
        assertEquals(0, again.renderCount)
    }

    @Test
    fun aLayoutThatRanOutOfTimeIsLaidOutAgainWhenTheViewIsBack() {
        val view = view()
        // The device is slow once the parse is done: the layout's own CPU time passes the backstop.
        val slow = java.util.concurrent.atomic.AtomicBoolean(false)
        view.limits = backstop { slow.get() }
        // The placeholder with the parse's estimate shows between the parse and the layout.
        view.onStateChange = { if (it is MermaidState.Placeholder) slow.set(true) }
        view.setSource(unique(chain(80, "lo")))
        idleUntil("failed") { view.state is MermaidState.Failed }
        assertEquals(DiagnosticCode.TOOK_TOO_LONG, (view.state as MermaidState.Failed).diagnostics.single().code)
        // Back in a window (a list row scrolled back) with time to spare: laid out again, and drawn.
        slow.set(false)
        view.onStateChange = null
        val parent = view.parent as ViewGroup
        parent.removeView(view)
        idle()
        parent.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        ready(view)
    }

    @Test
    fun runningOutOfMemoryAnywhereInARenderFailsItAndTheViewGoesOn() {
        for (stage in listOf(RenderFaults.PARSE, RenderFaults.LAYOUT, RenderFaults.LOOP)) {
            val view = view()
            RenderFaults.inject = { if (it == stage) throw OutOfMemoryError("test") }
            try {
                view.setSource(unique(goodA))
                idleUntil("failed at $stage") { view.state is MermaidState.Failed }
            } finally {
                RenderFaults.inject = null
            }
            val failed = view.state as MermaidState.Failed
            assertEquals(stage, DiagnosticCode.INTERNAL_ERROR, failed.diagnostics.single().code)
            assertEquals("Internal error in merfolk: out of memory", failed.diagnostics.single().message)
            // The view goes on: the next source draws.
            view.setSource(unique(goodA))
            ready(view)
        }
    }

    @Test
    fun lowMemoryEmptiesTheCachesButGoingToTheBackgroundDoesNot() {
        val source = unique(goodA)
        val view = view()
        view.setSource(source)
        ready(view)
        assertTrue(RenderPipeline.hasParse(source))
        @Suppress("DEPRECATION")
        run {
            activity.application.onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
            assertTrue("kept when the UI is hidden", RenderPipeline.hasParse(source))
            activity.application.onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
            assertFalse("emptied when memory runs critically low", RenderPipeline.hasParse(source))
        }
        // Back in the cache, then the system's low-memory call empties it too.
        val again = view()
        again.setSource(source)
        ready(again)
        assertTrue(RenderPipeline.hasParse(source))
        @Suppress("DEPRECATION")
        activity.application.onLowMemory()
        assertFalse(RenderPipeline.hasParse(source))
    }

    @Test
    fun aSavedZoomIsPutBackOnlyForItsOwnContentWhenTheSourceComesAfterIt() {
        val source = unique("flowchart LR\n  A[One] --> B[Two] --> C[Three] --> D[Four] --> E[Five] --> F[Six] --> G[Seven]")
        val view = view()
        view.id = 4243
        view.options = MermaidOptions(MermaidAdaptation.AS_AUTHORED)
        view.setSource(source)
        ready(view)
        val zoomIn = view.createAccessibilityNodeInfo().actionList.first { it.label == "Zoom in" }
        assertTrue(view.performAccessibilityAction(zoomIn.id, null))
        looper.idleFor(Duration.ofMillis(400))
        val zoomed = view.scale
        assertTrue(zoomed > 1.0)
        val saved = SparseArray<android.os.Parcelable>()
        view.saveHierarchyState(saved)
        // Only a fingerprint of the content is saved, never its text.
        val bundle = saved[4243] as android.os.Bundle
        assertTrue(bundle.keySet().none { @Suppress("DEPRECATION") (bundle.get(it) as? String)?.contains("Seven") == true })
        // The state comes back first, then the host loads another diagram: it starts at the initial fit.
        val otherSource = unique("flowchart LR\n  P[Uno] --> Q[Dos] --> R[Tres] --> S[Cuatro] --> T[Cinco] --> U[Seis] --> V[Siete]")
        val pristine = view()
        pristine.options = MermaidOptions(MermaidAdaptation.AS_AUTHORED)
        pristine.setSource(otherSource)
        ready(pristine)
        val other = view()
        other.id = 4243
        other.options = MermaidOptions(MermaidAdaptation.AS_AUTHORED)
        other.restoreHierarchyState(saved)
        other.setSource(otherSource)
        ready(other)
        assertEquals(pristine.scale, other.scale, 1e-9)
        // The state first, then the same source: the zoom comes back.
        val same = view()
        same.id = 4243
        same.options = MermaidOptions(MermaidAdaptation.AS_AUTHORED)
        same.restoreHierarchyState(saved)
        same.setSource(source)
        ready(same)
        assertEquals(zoomed, same.scale, 1e-6)
    }

    /** What [view] draws, as a bitmap of its size. */
    private fun pixels(view: MermaidView): Bitmap {
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        return bitmap
    }

    @Test
    fun aGivenDiagramIsReadyOnTheSameFrameAndALaterSourceReplacesIt() {
        val row = view()
        row.setSource(unique(goodA))
        val d = ready(row)
        val drawn = pixels(row)
        // A second view (a viewer) given the row's diagram: ready at once, with no render.
        val viewer = view()
        val states = ArrayList<MermaidState>()
        viewer.onStateChange = { states.add(it) }
        viewer.setDiagram(d)
        assertTrue("${viewer.state}", viewer.state is MermaidState.Ready)
        assertSame(d, viewer.diagram)
        assertEquals("", viewer.source)
        assertTrue(viewer.isComplete)
        assertEquals(0, viewer.renderCount)
        assertEquals("no placeholder first: $states", 1, states.size)
        assertEquals(d.contentDescription, viewer.contentDescription)
        idle()
        assertEquals(0, viewer.renderCount)
        assertEquals(row.height, viewer.height)
        // Drawn from the diagram's own text layouts: exactly what the row drew.
        assertTrue("the same pixels as the row", pixels(viewer).sameAs(drawn))
        // The same diagram again is nothing new; a restart (a new font size) renders nothing.
        viewer.setDiagram(d)
        viewer.style = MermaidStyle(fontSize = 15.0)
        idle()
        assertEquals(1, states.size)
        assertSame(d, viewer.diagram)
        assertEquals(0, viewer.renderCount)
        // A later source replaces it: new content, from a placeholder on that frame.
        viewer.style = MermaidStyle()
        holdingRenders {
            viewer.setSource(unique("flowchart LR\n  P[Pear] --> Q[Quince]"))
            assertTrue("${viewer.state}", viewer.state is MermaidState.Placeholder)
        }
        val pear = ready(viewer)
        assertTrue(pear.elements.any { it.id == "node:P" })
        assertEquals(1, viewer.renderCount)
        // clear() replaces one too.
        viewer.setDiagram(d, "message-1")
        assertSame(d, viewer.diagram)
        assertEquals("message-1", viewer.contentId)
        viewer.clear()
        assertTrue(viewer.state is MermaidState.Placeholder)
        assertNull(viewer.contentId)
    }

    @Test
    fun anotherGivenDiagramOrContentIdIsNewContent() {
        val wide = "flowchart LR\n  A[One] --> B[Two] --> C[Three] --> D[Four] --> E[Five] --> F[Six] --> G[Seven]"
        val row = view()
        row.options = MermaidOptions(MermaidAdaptation.AS_AUTHORED)
        row.setSource(unique(wide))
        val d = ready(row)
        row.setSource(unique(wide))
        val e = ready(row)
        assertTrue(d !== e)
        val viewer = view()
        viewer.setDiagram(d, "m1")
        ready(viewer)
        viewer.zoomTo(2.0)
        assertTrue(viewer.isTransformed)
        // The same diagram and id: the zoom stays.
        viewer.setDiagram(d, "m1")
        assertTrue(viewer.isTransformed)
        // A new id: back to the initial fit.
        viewer.setDiagram(d, "m2")
        assertFalse(viewer.isTransformed)
        viewer.zoomTo(2.0)
        // Another diagram object with the same id: back to the initial fit too.
        viewer.setDiagram(e, "m2")
        assertFalse(viewer.isTransformed)
        assertSame(e, viewer.diagram)
        assertEquals(0, viewer.renderCount)
    }

    /**
     * A render cancelled by a detach after its stream took the source, before the main thread heard
     * of the parse (a busy main thread, a row scrolled off at that moment): back in its window, the
     * view takes the same source from the parse cache, which the stream finds unchanged. The loop
     * had no request then, started no render and kept the placeholder for good (RowHeightTest timed
     * out on such a row under a load average of about 49). The main looper is the test's, so the
     * parse's way back waits until the test lets it run.
     */
    @Test
    fun aRenderCancelledAfterItsParseIsDrawnWhenTheViewIsBack() {
        val view = view()
        val parent = view.parent as ViewGroup
        val source = unique("flowchart TD\n  A[Alpha] --> B[Beta] --> C[Gamma]")
        val parse = CountDownLatch(1)
        // Held at the parse until setSource has returned, so the render waits for it on the main thread.
        RenderFaults.inject = { if (it == RenderFaults.PARSE) parse.await(20, TimeUnit.SECONDS) }
        try {
            view.setSource(source)
            looper.idle()
            assertTrue("${view.state}", view.state is MermaidState.Placeholder)
        } finally {
            RenderFaults.inject = null
            parse.countDown()
        }
        // The parse ends on its worker and posts its way back, which the main looper does not run yet.
        val until = System.nanoTime() + 20_000_000_000L
        while (looper.isIdle && System.nanoTime() < until) Thread.sleep(2)
        assertFalse("the parse came back", looper.isIdle)
        assertTrue(RenderPipeline.hasParse(source))
        // Scrolled off now: the render is cancelled, and its way back ends it.
        parent.removeView(view)
        looper.idle()
        assertTrue("${view.state}", view.state is MermaidState.Placeholder)
        // Back: drawn.
        parent.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val d = ready(view)
        assertTrue(d.elements.any { it.id == "node:C" })
    }

    @Test
    fun aGivenDiagramOfTheSameStreamKeepsTheZoomAndAnotherStreamsIsNewContent() {
        // One source's stream as it grows, shown by a row: its diagrams share the stream's lineage.
        val first = unique("flowchart LR\n  A[One] --> B[Two] --> C[Three] --> D[Four]") + "\n"
        val grown = "$first  D --> E[Five] --> F[Six] --> G[Seven]\n"
        val row = view()
        row.options = MermaidOptions(MermaidAdaptation.AS_AUTHORED)
        row.setSource(first)
        val d = ready(row)
        row.setSource(grown)
        idleUntil("the grown diagram") { row.diagram !== d && row.state is MermaidState.Ready }
        val e = row.diagram!!
        assertEquals(d.lineage, e.lineage)
        val viewer = view()
        val states = ArrayList<MermaidState>()
        viewer.setDiagram(d)
        ready(viewer)
        viewer.zoomTo(2.0)
        idle()
        viewer.onStateChange = { states.add(it) }
        // The same stream's next diagram: the same content, as a source that grows; the zoom stays.
        viewer.setDiagram(e)
        assertSame(e, viewer.diagram)
        assertEquals("ready at once, no placeholder: $states", 1, states.size)
        idle()
        assertTrue(viewer.isTransformed)
        assertEquals(2.0, viewer.scale.toDouble(), 1e-6)
        assertEquals(0, viewer.renderCount)
        // With a new content id it is new content, however it was made.
        viewer.setDiagram(d, "m1")
        assertFalse(viewer.isTransformed)
        idle()
        viewer.zoomTo(2.0)
        idle()
        viewer.setDiagram(e, "m1")
        idle()
        assertTrue("the same stream with the same id keeps the zoom", viewer.isTransformed)
        // Another stream's diagram: back to the initial fit.
        val other = view()
        other.options = MermaidOptions(MermaidAdaptation.AS_AUTHORED)
        other.setSource(unique(grown))
        val f = ready(other)
        assertTrue(f.lineage != e.lineage)
        viewer.setDiagram(f, "m1")
        assertFalse(viewer.isTransformed)
        // Headless renders have no stream: each is its own content, even of the same source.
        val h1 = MermaidDiagram.renderBlocking(activity, grown)
        val h2 = MermaidDiagram.renderBlocking(activity, unique(grown))
        viewer.setDiagram(h1)
        idle()
        viewer.zoomTo(2.0)
        idle()
        assertTrue(viewer.isTransformed)
        viewer.setDiagram(h2)
        assertFalse(viewer.isTransformed)
    }

    @Test
    fun aRenderInFlightForAnOlderSourceNeverReplacesAGivenDiagram() {
        val row = view()
        row.setSource(unique(goodA))
        val d = ready(row)
        val main = Looper.getMainLooper().thread
        for (stage in listOf(RenderFaults.PARSE, RenderFaults.LAYOUT)) {
            val viewer = view()
            val started = CountDownLatch(1)
            val release = CountDownLatch(1)
            // The older source's render is held at its parse, or at its layout.
            RenderFaults.inject = {
                if (it == stage && Thread.currentThread() !== main) {
                    started.countDown()
                    release.await(20, TimeUnit.SECONDS)
                }
            }
            val states = ArrayList<MermaidState>()
            try {
                viewer.setSource(unique("flowchart LR\n  P[Pear] --> Q[Quince]"))
                idleUntil("held at $stage") { started.count == 0L }
                viewer.onStateChange = { states.add(it) }
                viewer.setDiagram(d)
            } finally {
                release.countDown()
                RenderFaults.inject = null
            }
            // The older render goes on to its end; the given diagram stays, and nothing else is shown.
            repeat(40) {
                looper.idleFor(Duration.ofMillis(5))
                Thread.sleep(5)
            }
            idle()
            assertSame(stage, d, viewer.diagram)
            assertTrue(stage, viewer.state is MermaidState.Ready)
            assertEquals("$stage: $states", 1, states.size)
            assertEquals(stage, 1, viewer.renderCount)
        }
    }

    @Test
    fun aTapOnTheGanttPinnedColumnHitsTheTaskAndTheCornerHitsNothing() {
        val tasks = (1 until 40).joinToString("\n") { "  Task number $it :t$it, after t${it - 1}, 3d" }
        val source = unique("gantt\n  dateFormat YYYY-MM-DD\n  section Work\n  Task number 0 :t0, 2024-01-01, 3d\n$tasks")
        val view = MermaidView(activity)
        val scroll = ScrollView(activity)
        scroll.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        activity.setContentView(scroll, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        view.setSource(source)
        val d = ready(view)
        assertTrue("a pinned column: ${d.adaptations}", d.hasStickyColumn && d.hasStickyHeader)
        val column = d.scene.stickyColumn!!
        val header = d.scene.stickyHeader!!
        // Scrolled sideways, the task names are pinned to the left of what shows, over the timeline.
        val right = AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT.id
        repeat(2) { view.performAccessibilityAction(right, null) }
        idle()
        val fit = view.diagramFit()!!
        val dx = StickyPin.shift(column.left, column.right, d.scene.width, fit.offsetX, fit.scale, 0f)
        assertTrue("the column is pinned: $dx", dx > 0f)
        // A task's name in the column, below the header.
        val task = d.elements.first { it.bounds.top > header.bottom && it.bounds.left <= column.right && it.bounds.left + it.bounds.width >= column.left && it.label.contains("Task number 7") }
        val cx = (maxOf(task.bounds.left, column.left) + minOf(task.bounds.left + task.bounds.width, column.right)) / 2
        val cy = task.bounds.top + task.bounds.height / 2
        val expected = d.hitTest(cx, cy, 0.0)
        assertNotNull(expected)
        val x = fit.toViewX(cx + dx) + view.paddingLeft
        val y = fit.toViewY(cy) + view.paddingTop
        assertEquals(listOf(expected!!.id), tap(view, x, y).map { it.id })
        // The parent scrolls the header out of its place too: it is pinned at the top, and the corner
        // where it meets the column hits nothing.
        scroll.scrollTo(0, (fit.toViewY(header.bottom) + 200).toInt())
        idle()
        val visibleTop = scroll.scrollY.toFloat() - view.top
        val dy = StickyPin.shift(header.top, header.bottom, d.scene.height, fit.offsetY, fit.scale, visibleTop)
        assertTrue("the header is pinned: $dy", dy > 0f)
        val bandY = fit.toViewY(header.top + dy + (header.bottom - header.top) / 2) + view.paddingTop
        // The pinned header covers task rows: a tap on it, right of the column, never hits the task beneath.
        val bandX = fit.toViewX(column.right + dx) + 120f
        val beneath = d.hitTest(fit.toDiagramX(bandX - view.paddingLeft), fit.toDiagramY(bandY - view.paddingTop), 0.0)
        assertTrue("a task beneath: $beneath", beneath?.id?.startsWith("task:") == true)
        assertTrue(tap(view, bandX, bandY).none { it.id.startsWith("task:") })
        val cornerY = bandY
        val cornerX = fit.toViewX(column.left + dx + (column.right - column.left) / 2) + view.paddingLeft
        assertTrue("corner: ${tap(view, cornerX, cornerY)}", tap(view, cornerX, cornerY).isEmpty())
    }

    // The gesture value (view API design, section 2.5): double tap off, pan only, and the screen
    // reader whatever the gestures.

    /** One finger down at ([x], [y]) and up 50 ms later, with nothing run after the release. */
    private fun press(view: MermaidView, x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0)
        view.dispatchTouchEvent(down)
        looper.idleFor(Duration.ofMillis(50))
        val up = MotionEvent.obtain(t, t + 50, MotionEvent.ACTION_UP, x, y, 0)
        view.dispatchTouchEvent(up)
        down.recycle()
        up.recycle()
    }

    /** One finger from ([x0], [y0]) to ([x1], [y1]) in ten moves 10 ms apart, then held and lifted. */
    private fun drag(view: MermaidView, x0: Float, y0: Float, x1: Float, y1: Float) {
        val t = SystemClock.uptimeMillis()
        view.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x0, y0, 0))
        for (i in 1..10) {
            looper.idleFor(Duration.ofMillis(10))
            val f = i / 10f
            view.dispatchTouchEvent(MotionEvent.obtain(t, t + 10L * i, MotionEvent.ACTION_MOVE, x0 + (x1 - x0) * f, y0 + (y1 - y0) * f, 0))
        }
        looper.idleFor(Duration.ofMillis(200))
        view.dispatchTouchEvent(MotionEvent.obtain(t, t + 300, MotionEvent.ACTION_MOVE, x1, y1, 0))
        view.dispatchTouchEvent(MotionEvent.obtain(t, t + 310, MotionEvent.ACTION_UP, x1, y1, 0))
        looper.idleFor(Duration.ofMillis(400))
    }

    /** Two fingers either side of ([cx], [cy]), from 200 px apart to 600 px apart, then lifted. */
    private fun pinch(view: MermaidView, cx: Float, cy: Float) {
        val t = SystemClock.uptimeMillis()
        fun event(time: Long, action: Int, span: Float, count: Int): MotionEvent {
            val properties = Array(count) { i -> MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER } }
            val coords = Array(count) { i -> MotionEvent.PointerCoords().apply { x = cx + (if (i == 0) -span else span) / 2; y = cy } }
            return MotionEvent.obtain(t, time, action, count, properties, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
        }
        view.dispatchTouchEvent(event(t, MotionEvent.ACTION_DOWN, 200f, 1))
        view.dispatchTouchEvent(event(t + 10, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 200f, 2))
        for (i in 1..10) {
            looper.idleFor(Duration.ofMillis(10))
            view.dispatchTouchEvent(event(t + 10 + 10L * i, MotionEvent.ACTION_MOVE, 200f + 40f * i, 2))
        }
        view.dispatchTouchEvent(event(t + 130, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 600f, 2))
        view.dispatchTouchEvent(event(t + 140, MotionEvent.ACTION_UP, 600f, 1))
        looper.idleFor(Duration.ofMillis(400))
    }

    private val wideChart = "flowchart LR\n  A[One] --> B[Two] --> C[Three] --> D[Four] --> E[Five] --> F[Six] --> G[Seven]"

    @Test
    fun withDoubleTapOffAnElementTapFiresAtOnceAndQuickScaleIsOff() {
        val view = view()
        assertTrue("quick scale is on by default", view.isQuickScaleEnabled)
        view.setSource(unique(goodA))
        val d = ready(view)
        val (ax, ay) = centre(view, d.elements.first { it.id == "node:A" })
        val taps = ArrayList<MermaidTapEvent>()
        view.onTap = { taps.add(it) }
        // Double tap on: the tap waits for the double-tap timeout.
        press(view, ax, ay)
        assertTrue("waits for a second tap", taps.isEmpty())
        looper.idleFor(Duration.ofMillis(400))
        assertEquals(listOf("node:A"), taps.map { it.id })
        // Off: on the release, and the scale detector's double-tap-and-drag zoom is off with it.
        view.zoom = MermaidZoom.INLINE.withDoubleTap(false)
        assertFalse(view.isQuickScaleEnabled)
        taps.clear()
        press(view, ax, ay)
        assertEquals("at once", listOf("node:A"), taps.map { it.id })
        // A second tap right after is a tap of its own, not a zoom.
        val scale = view.scale
        taps.clear()
        press(view, ax, ay)
        assertEquals(listOf("node:A"), taps.map { it.id })
        looper.idleFor(Duration.ofMillis(400))
        assertEquals(scale, view.scale, 0.0)
        // Pan only and no gestures have no double tap either.
        for (gestures in listOf(MermaidGestures.PAN, MermaidGestures.NONE)) {
            view.zoom = MermaidZoom.INLINE.withGestures(gestures)
            assertFalse("$gestures", view.isQuickScaleEnabled)
            taps.clear()
            press(view, ax, ay)
            assertEquals("$gestures", listOf("node:A"), taps.map { it.id })
        }
        view.zoom = MermaidZoom.INLINE
        assertTrue(view.isQuickScaleEnabled)
    }

    @Test
    fun withPanOnlyADragPansAWideDiagramAndAPinchDoesNotZoom() {
        val view = view()
        view.options = MermaidOptions(MermaidAdaptation.AS_AUTHORED)
        view.zoom = MermaidZoom.INLINE.withGestures(MermaidGestures.PAN)
        view.setSource(unique(wideChart))
        ready(view)
        val rest = view.scale
        val viewport = view.viewport!!
        assertEquals(rest, viewport.minScale, 0.0)
        assertEquals(rest, viewport.maxScale, 0.0)
        assertTrue("wider than the view", view.canScrollHorizontally(1))
        val cy = view.height / 2f
        drag(view, view.width * 0.8f, cy, view.width * 0.2f, cy)
        val panned = view.diagramFit()!!.offsetX
        assertTrue("panned: $panned", panned < -100f)
        assertTrue(view.isTransformed)
        pinch(view, view.width / 2f, cy)
        assertEquals("no zoom", rest, view.scale, 0.0)
        // No zoom from code or the screen reader either.
        view.zoomTo(rest * 2)
        assertEquals(rest, view.scale, 0.0)
        assertTrue(view.createAccessibilityNodeInfo().actionList.none { it.label == "Zoom in" })
        // Nothing: the drag does not move the diagram, and the view does not scroll for its parent.
        view.zoom = MermaidZoom.INLINE.withGestures(MermaidGestures.NONE)
        assertFalse("narrower gestures return to the fit", view.isTransformed)
        val start = view.diagramFit()!!.offsetX
        drag(view, view.width * 0.8f, cy, view.width * 0.2f, cy)
        assertEquals(start, view.diagramFit()!!.offsetX, 0f)
        assertFalse(view.canScrollHorizontally(1))
    }

    /**
     * Two fingers 200 px apart side by side, the first at ([x], [y]) on [target] (in its pixels), the
     * second landing 10 ms later, dragged together by ([dx], [dy]) in ten moves, then lifted.
     */
    private fun twoFingerDrag(target: View, x: Float, y: Float, dx: Float, dy: Float) {
        val t = SystemClock.uptimeMillis()
        fun event(time: Long, action: Int, f: Float, count: Int): MotionEvent {
            val properties = Array(count) { i -> MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER } }
            val coords = Array(count) { i -> MotionEvent.PointerCoords().apply { this.x = x + 200f * i + dx * f; this.y = y + dy * f } }
            return MotionEvent.obtain(t, time, action, count, properties, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
        }
        target.dispatchTouchEvent(event(t, MotionEvent.ACTION_DOWN, 0f, 1))
        target.dispatchTouchEvent(event(t + 10, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 0f, 2))
        for (i in 1..10) {
            looper.idleFor(Duration.ofMillis(10))
            target.dispatchTouchEvent(event(t + 10 + 10L * i, MotionEvent.ACTION_MOVE, i / 10f, 2))
        }
        target.dispatchTouchEvent(event(t + 130, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 1f, 2))
        target.dispatchTouchEvent(event(t + 140, MotionEvent.ACTION_UP, 1f, 1))
        looper.idleFor(Duration.ofMillis(400))
    }

    @Test
    fun withTheTwoFingerPanOneFingerDragsAreTheParentsAndTwoFingersPan() {
        // A wide diagram, as authored, zoomed so it overflows both ways, in a scroll view.
        val view = MermaidView(activity)
        view.options = MermaidOptions(MermaidAdaptation.AS_AUTHORED)
        view.zoom = MermaidZoom.INLINE.withPan(MermaidPan.TWO_FINGERS)
        val column = android.widget.LinearLayout(activity)
        column.orientation = android.widget.LinearLayout.VERTICAL
        column.addView(View(activity), ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 200))
        column.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        column.addView(View(activity), ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 4000))
        val scroll = ScrollView(activity)
        scroll.addView(column, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        activity.setContentView(scroll, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        view.setSource(unique(wideChart))
        ready(view)
        val rest = view.scale
        view.zoomTo(rest * 3)
        idle()
        val v = view.viewport!!
        assertTrue("zoomed: ${view.scale}", view.scale > rest * 2)
        // It overflows every way, but one finger never scrolls it: a parent that asks takes the drag.
        assertTrue(v.visibleBounds.width < view.diagram!!.width && v.visibleBounds.height < view.diagram!!.height)
        for (direction in listOf(-1, 1)) {
            assertFalse(view.canScrollHorizontally(direction))
            assertFalse(view.canScrollVertically(direction))
        }
        val top = view.top.toFloat()
        val cy = top + view.height / 2f
        val fit = view.diagramFit()!!.let { it.offsetX to it.offsetY }
        // One finger, sideways: the diagram stays (with one-finger pan it would pan).
        hold(scroll, view.width * 0.8f, cy, 0L, dx = -view.width * 0.6f)
        assertEquals(fit, view.diagramFit()!!.let { it.offsetX to it.offsetY })
        assertEquals(0, scroll.scrollY)
        // One finger, up: the scroll view scrolls, and the diagram stays (with one-finger pan, zoomed, it would pan).
        hold(scroll, view.width / 2f, cy, 0L, dy = -300f)
        assertTrue("scrolled: ${scroll.scrollY}", scroll.scrollY > 100)
        assertEquals(fit, view.diagramFit()!!.let { it.offsetX to it.offsetY })
        // (Once its fling is over: a scroll view still flinging takes the next touch from the start.)
        looper.idleFor(Duration.ofSeconds(5))
        scroll.scrollTo(0, 0)
        idle()
        // Two fingers pan both ways, and the scroll view stays put.
        twoFingerDrag(scroll, view.width * 0.3f, cy, -150f, -60f)
        val moved = view.diagramFit()!!
        assertEquals(fit.first - 150f, moved.offsetX, 2f)
        assertEquals(fit.second - 60f, moved.offsetY, 2f)
        assertEquals(0, scroll.scrollY)
        // A pinch still zooms...
        val zoomed = view.scale
        pinch(view, view.width / 2f, view.height / 2f)
        assertTrue("pinched: $zoomed -> ${view.scale}", view.scale > zoomed)
        // ...and with pan only two fingers pan but never zoom.
        view.zoom = view.zoom.withGestures(MermaidGestures.PAN)
        assertEquals(rest, view.scale, 0.0)
        val start = view.diagramFit()!!.offsetX
        twoFingerDrag(scroll, view.width * 0.3f, cy, -150f, 0f)
        assertEquals(start - 150f, view.diagramFit()!!.offsetX, 2f)
        pinch(view, view.width / 2f, view.height / 2f)
        assertEquals(rest, view.scale, 0.0)
        assertFalse(view.canScrollHorizontally(1))
        // Back to one finger: the view scrolls for its parent again.
        view.zoom = view.zoom.withPan(MermaidPan.ONE_FINGER)
        assertTrue(view.canScrollHorizontally(1))
    }

    @Test
    fun screenReaderScrollingPansAnOverflowingDiagramWhateverTheGestures() {
        val source = unique(wideChart)
        for (gestures in listOf(MermaidGestures.NONE, MermaidGestures.PAN, MermaidGestures.PAN_AND_ZOOM)) {
            val view = view()
            view.options = MermaidOptions(MermaidAdaptation.AS_AUTHORED)
            view.zoom = MermaidZoom.INLINE.withGestures(gestures)
            view.setSource(source)
            ready(view)
            val node = view.createAccessibilityNodeInfo()
            assertTrue("$gestures", node.isScrollable)
            assertEquals("$gestures", gestures == MermaidGestures.PAN_AND_ZOOM, node.actionList.any { it.label == "Zoom in" })
            val before = view.diagramFit()!!.offsetX
            assertTrue("$gestures", view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
            assertTrue("$gestures", view.diagramFit()!!.offsetX < before)
        }
    }

    // A tap on empty space and a long press (view API design, section 3.1).

    /** A point of [view] on no element, at least [marginDp] from all of them (more than the tap tolerance). */
    private fun emptySpot(view: MermaidView, d: MermaidDiagram, marginDp: Double = 20.0): Pair<Float, Float> {
        val fit = view.diagramFit()!!
        val density = view.resources.displayMetrics.density
        for (y in 4 until view.height - view.paddingBottom step 8) {
            for (x in 4 until view.width - view.paddingRight step 8) {
                val dx = fit.toDiagramX(x - view.paddingLeft.toFloat())
                val dy = fit.toDiagramY(y - view.paddingTop.toFloat())
                if (d.hitTest(dx, dy, marginDp * density / fit.scale) == null) return x.toFloat() to y.toFloat()
            }
        }
        throw AssertionError("no empty space in $d")
    }

    /** What the handlers and listeners of [view] heard, in order. */
    private class Heard(view: MermaidView, clicks: Boolean = true, longClicks: Boolean = true) {
        val all = ArrayList<String>()
        val taps = ArrayList<MermaidTapEvent>()
        val backgroundTaps = ArrayList<MermaidPressEvent>()
        val longPresses = ArrayList<MermaidPressEvent>()

        init {
            view.onTap = { taps.add(it); all.add("tap ${it.id}") }
            view.onBackgroundTap = { backgroundTaps.add(it); all.add("background") }
            view.onLongPress = { longPresses.add(it); all.add("long press ${it.element?.id ?: "empty"}") }
            if (clicks) view.setOnClickListener { all.add("click") }
            if (longClicks) {
                view.setOnLongClickListener {
                    all.add("long click")
                    true
                }
            }
        }
    }

    /**
     * One finger down at ([x], [y]) on [target] (the view, or a parent it is in, in that parent's
     * pixels), held for [holdMs], then moved by ([dx], [dy]) in ten steps and lifted.
     */
    private fun hold(target: View, x: Float, y: Float, holdMs: Long, dx: Float = 0f, dy: Float = 0f) {
        val t = SystemClock.uptimeMillis()
        target.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0))
        looper.idleFor(Duration.ofMillis(holdMs))
        var time = t + holdMs
        if (dx != 0f || dy != 0f) {
            for (i in 1..10) {
                looper.idleFor(Duration.ofMillis(10))
                time += 10
                target.dispatchTouchEvent(MotionEvent.obtain(t, time, MotionEvent.ACTION_MOVE, x + dx * i / 10, y + dy * i / 10, 0))
            }
        }
        target.dispatchTouchEvent(MotionEvent.obtain(t, time + 10, MotionEvent.ACTION_UP, x + dx, y + dy, 0))
        looper.idleFor(Duration.ofMillis(400))
    }

    private val longPressMs get() = ViewConfiguration.getLongPressTimeout() + 100L

    @Test
    fun aTapOnEmptySpaceCallsOnBackgroundTapAndTheClickListenerNotOnTap() {
        val view = view()
        view.setSource(unique(goodA))
        val d = ready(view)
        val heard = Heard(view)
        val (ex, ey) = emptySpot(view, d)
        // It waits for the double-tap timeout, as onTap does.
        press(view, ex, ey)
        assertTrue("waits for a second tap: ${heard.all}", heard.all.isEmpty())
        looper.idleFor(Duration.ofMillis(400))
        assertEquals(listOf("background", "click"), heard.all)
        val event = heard.backgroundTaps.single()
        assertSame(d, event.diagram)
        assertNull(event.element)
        assertNull(event.viewBounds)
        assertEquals(ex.toDouble(), event.x, 0.0)
        assertEquals(ey.toDouble(), event.y, 0.0)
        // A tap on an element: onTap, then the click listener too (it heard only these before).
        heard.all.clear()
        val (ax, ay) = centre(view, d.elements.first { it.id == "node:A" })
        press(view, ax, ay)
        looper.idleFor(Duration.ofMillis(400))
        assertEquals(listOf("tap node:A", "click"), heard.all)
        // Within the tolerance of an element is a tap on it, not on empty space.
        heard.all.clear()
        val a = view.diagramFit()!!.tapBounds(d.elements.first { it.id == "node:A" })
        press(view, a.right.toFloat() + 6f, ay)
        looper.idleFor(Duration.ofMillis(400))
        assertEquals(listOf("tap node:A", "click"), heard.all)
        // With no handler a tap on empty space still clicks.
        heard.all.clear()
        view.onBackgroundTap = null
        press(view, ex, ey)
        looper.idleFor(Duration.ofMillis(400))
        assertEquals(listOf("click"), heard.all)
    }

    @Test
    fun withDoubleTapOffATapOnEmptySpaceFiresAtOnce() {
        val view = view()
        view.zoom = MermaidZoom.INLINE.withDoubleTap(false)
        view.setSource(unique(goodA))
        val d = ready(view)
        val heard = Heard(view)
        val (ex, ey) = emptySpot(view, d)
        press(view, ex, ey)
        assertEquals("at once", listOf("background", "click"), heard.all)
        // And with no gestures, where there is no double tap either.
        heard.all.clear()
        view.zoom = MermaidZoom.FIXED
        press(view, ex, ey)
        assertEquals(listOf("background", "click"), heard.all)
    }

    @Test
    fun aLongPressCallsOnLongPressThenTheLongClickListenerAndTheRestOfTheTouchDoesNothing() {
        // A wide diagram, as authored, so a sideways drag would pan it, in a scroll view that a
        // vertical drag would scroll.
        val view = MermaidView(activity)
        view.options = MermaidOptions(MermaidAdaptation.AS_AUTHORED)
        val column = android.widget.LinearLayout(activity)
        column.orientation = android.widget.LinearLayout.VERTICAL
        column.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        column.addView(View(activity), ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 4000))
        val scroll = ScrollView(activity)
        scroll.addView(column, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        activity.setContentView(scroll, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        view.setSource(unique(wideChart))
        val d = ready(view)
        assertTrue("pans sideways", view.canScrollHorizontally(1))
        val heard = Heard(view)
        val b = d.elements.first { it.id == "node:B" }
        val (bx, by) = centre(view, b)
        val offset = view.diagramFit()!!.offsetX
        // Held, then dragged up and sideways: no tap, no pan, and the scroll view stays put.
        hold(scroll, bx, by, longPressMs, dx = -300f, dy = -300f)
        assertEquals(listOf("long press node:B", "long click"), heard.all)
        val event = heard.longPresses.single()
        assertSame(d, event.diagram)
        assertSame(b, event.element)
        assertEquals(bx.toDouble(), event.x, 0.0)
        assertEquals(by.toDouble(), event.y, 0.0)
        assertEquals(view.diagramFit()!!.tapBounds(b, view.paddingLeft.toFloat(), view.paddingTop.toFloat()), event.viewBounds)
        assertEquals("no pan", offset, view.diagramFit()!!.offsetX, 0f)
        assertFalse(view.isTransformed)
        assertEquals("the scroll view stays put", 0, scroll.scrollY)
        // The same drag with no hold first scrolls the scroll view (at rest a vertical drag is its).
        heard.all.clear()
        hold(scroll, bx, by, 0L, dx = 0f, dy = -300f)
        assertTrue("scrolled: ${scroll.scrollY}", scroll.scrollY > 100)
        assertEquals(emptyList<String>(), heard.all)
        scroll.scrollTo(0, 0)
        idle()
        // On empty space the event has no element; with no long-click listener, onLongPress's own haptic.
        heard.all.clear()
        view.setOnLongClickListener(null)
        // (The wide chart's row of nodes fills the view's height: a tolerance of 0 leaves empty space.)
        view.tapTolerance = 0f
        val (ex, ey) = emptySpot(view, d, marginDp = 2.0)
        hold(view, ex, ey, longPressMs)
        assertEquals(listOf("long press empty"), heard.all)
        assertNull(heard.longPresses.last().element)
        assertNull(heard.longPresses.last().viewBounds)
    }

    @Test
    fun withNothingListeningALongHoldIsATapAndALongClickListenerIsHeard() {
        val view = view()
        view.setSource(unique(goodA))
        val d = ready(view)
        val heard = Heard(view, longClicks = false)
        view.onLongPress = null
        assertFalse(view.isLongClickable)
        val (ax, ay) = centre(view, d.elements.first { it.id == "node:A" })
        hold(view, ax, ay, longPressMs * 2)
        assertEquals(listOf("tap node:A", "click"), heard.all)
        // A long-click listener alone makes it a long press (setOnLongClickListener makes the view long-clickable).
        heard.all.clear()
        view.setOnLongClickListener {
            heard.all.add("long click")
            true
        }
        hold(view, ax, ay, longPressMs)
        assertEquals(listOf("long click"), heard.all)
        // And so does a context menu, registered on the view: the long press opens it.
        heard.all.clear()
        view.setOnLongClickListener(null)
        view.isLongClickable = false
        view.setOnCreateContextMenuListener { menu, _, _ ->
            heard.all.add("context menu")
            menu.add("Copy source")
        }
        assertTrue(view.isLongClickable)
        hold(view, ax, ay, longPressMs)
        assertEquals(listOf("context menu"), heard.all)
        // Long-clickable off again: a long hold is a tap once more.
        heard.all.clear()
        view.isLongClickable = false
        hold(view, ax, ay, longPressMs)
        assertEquals(listOf("tap node:A", "click"), heard.all)
    }

    @Test
    fun nothingFiresOnAPlaceholderOrAnErrorWithNoDiagram() {
        val view = view()
        val heard = Heard(view, clicks = false, longClicks = false)
        view.setSource(unique("venn-beta\n"))
        idleUntil("failed") { view.state is MermaidState.Failed && view.height > 0 }
        press(view, 10f, 10f)
        looper.idleFor(Duration.ofMillis(400))
        hold(view, 10f, 10f, longPressMs)
        assertEquals(emptyList<String>(), heard.all)
        assertTrue(view.createAccessibilityNodeInfo().actionList.none { it.id == AccessibilityNodeInfo.ACTION_LONG_CLICK })
        assertFalse(view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
    }

    /** The view's own node and its element nodes, as TalkBack gets them. */
    private fun hostNode(view: MermaidView): AccessibilityNodeInfo = view.accessibilityNodeProvider!!.createAccessibilityNodeInfo(View.NO_ID)!!

    private fun elementNodes(view: MermaidView): List<AccessibilityNodeInfo> {
        val provider = view.accessibilityNodeProvider!!
        return view.diagram!!.elements.indices.map { provider.createAccessibilityNodeInfo(it)!! }
    }

    private fun AccessibilityNodeInfo.has(action: Int): Boolean = actionList.any { it.id == action }

    @Test
    fun withTheSummaryTheViewIsOneStopWithItsActionsAndNoElementNodes() {
        val view = view()
        view.accessibility = MermaidAccessibility.SUMMARY
        view.setSource(unique(goodA))
        val d = ready(view)
        val heard = Heard(view, clicks = false, longClicks = false)
        val host = hostNode(view)
        assertEquals("no element nodes", 0, host.childCount)
        assertTrue("TalkBack stops on the view itself", host.isScreenReaderFocusable)
        assertEquals(d.contentDescription, host.contentDescription.toString())
        assertEquals("Open", host.actionList.single { it.id == AccessibilityNodeInfo.ACTION_CLICK }.label)
        assertTrue(host.has(AccessibilityNodeInfo.ACTION_LONG_CLICK))
        assertTrue(host.actionList.any { it.label == "Zoom in" } && host.actionList.any { it.label == "Zoom out" })
        // Its actions are the open and the long press.
        assertTrue(view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
        assertTrue(view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
        assertEquals(listOf("background", "long press empty"), heard.all)
        // The mode holds through new content and a reused row.
        view.setSource(unique("sequenceDiagram\n  A->>B: hi\n"))
        ready(view)
        assertEquals(0, hostNode(view).childCount)
        assertTrue(hostNode(view).isScreenReaderFocusable)
        view.clear()
        view.setSource(unique(goodA))
        ready(view)
        assertEquals(0, hostNode(view).childCount)
        // Back to the elements: one node each, and the view no stop of its own.
        view.accessibility = MermaidAccessibility.ELEMENTS
        assertEquals(view.diagram!!.elements.size, accessibilityChildren(view))
        assertFalse(hostNode(view).isScreenReaderFocusable)
    }

    @Test
    fun theViewsOwnNodeOffersAClickAndALongClickOnlyWhileSomethingListens() {
        val view = view()
        view.setSource(unique(goodA))
        val d = ready(view)
        val host = hostNode(view)
        assertFalse(host.has(AccessibilityNodeInfo.ACTION_CLICK))
        assertFalse(host.has(AccessibilityNodeInfo.ACTION_LONG_CLICK))
        assertTrue(elementNodes(view).none { it.has(AccessibilityNodeInfo.ACTION_LONG_CLICK) })
        val heard = Heard(view, clicks = false, longClicks = false)
        // A handler for taps on empty space: TalkBack's double tap on the view, labelled.
        val withHandlers = hostNode(view)
        val click = withHandlers.actionList.single { it.id == AccessibilityNodeInfo.ACTION_CLICK }
        assertEquals("Open", click.label)
        assertTrue(withHandlers.isClickable)
        assertTrue(withHandlers.has(AccessibilityNodeInfo.ACTION_LONG_CLICK))
        assertTrue(withHandlers.isLongClickable)
        assertTrue(view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
        val tap = heard.backgroundTaps.single()
        assertNull(tap.element)
        assertEquals(view.width / 2.0, tap.x, 0.0)
        assertEquals(view.height / 2.0, tap.y, 0.0)
        // TalkBack's double-tap-and-hold, on the view and on an element (at its centre).
        assertTrue(view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
        assertNull(heard.longPresses.last().element)
        val nodes = elementNodes(view)
        assertTrue(nodes.all { it.has(AccessibilityNodeInfo.ACTION_LONG_CLICK) && it.isLongClickable })
        val bIndex = d.elements.indexOfFirst { it.id == "node:B" }
        assertTrue(view.accessibilityNodeProvider!!.performAction(bIndex, AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
        val onB = heard.longPresses.last()
        assertEquals("node:B", onB.element?.id)
        val bounds = onB.viewBounds!!
        assertEquals((bounds.left + bounds.right) / 2.0, onB.x, 1e-9)
        assertEquals(listOf("background", "long press empty", "long press node:B"), heard.all)
        // Gone with the handlers.
        view.onBackgroundTap = null
        view.onLongPress = null
        val none = hostNode(view)
        assertFalse(none.has(AccessibilityNodeInfo.ACTION_CLICK))
        assertFalse(none.has(AccessibilityNodeInfo.ACTION_LONG_CLICK))
        assertTrue(elementNodes(view).none { it.has(AccessibilityNodeInfo.ACTION_LONG_CLICK) })
        assertFalse(view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
        // A click listener and a long-click listener alone: the view's node offers both (the elements no
        // long click), and TalkBack's actions reach the listeners.
        var clicks = 0
        var longClicks = 0
        view.setOnClickListener { clicks++ }
        view.setOnLongClickListener {
            longClicks++
            true
        }
        val listeners = hostNode(view)
        assertEquals("Open", listeners.actionList.single { it.id == AccessibilityNodeInfo.ACTION_CLICK }.label)
        assertTrue(listeners.has(AccessibilityNodeInfo.ACTION_LONG_CLICK))
        assertTrue(elementNodes(view).none { it.has(AccessibilityNodeInfo.ACTION_LONG_CLICK) })
        assertTrue(view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
        assertTrue(view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
        assertEquals(1, clicks)
        assertEquals(1, longClicks)
    }

    @Test
    fun theActionsLabelIsTheHostsString() {
        val strings = MermaidConfiguration.strings
        MermaidConfiguration.strings = object : MermaidStrings() {
            override val backgroundTapAction: String get() = "Show full screen"
        }
        try {
            val view = view()
            view.setSource(unique(goodA))
            ready(view)
            view.onBackgroundTap = {}
            assertEquals("Show full screen", hostNode(view).actionList.single { it.id == AccessibilityNodeInfo.ACTION_CLICK }.label)
        } finally {
            MermaidConfiguration.strings = strings
        }
    }

    /**
     * TalkBack's rule for what it stops on (`AccessibilityNodeInfoUtils.shouldFocusNode`): an
     * actionable node (clickable, long-clickable, focusable or screen-reader-focusable) that has
     * something to say, or one with text and no actionable ancestor. A clickable view could have
     * swallowed its elements into one stop, reading them after the summary.
     */
    @Test
    fun withTheViewClickableTalkBackStillStopsOnEveryElementAndReadsTheSummaryOnce() {
        val view = view()
        view.setSource(unique(goodA))
        val d = ready(view)
        view.onBackgroundTap = {}
        view.onLongPress = {}
        view.setOnClickListener {}
        val host = hostNode(view)
        assertTrue(host.isClickable && host.isLongClickable)
        fun actionable(n: AccessibilityNodeInfo) = n.isClickable || n.isLongClickable || n.isFocusable || n.isScreenReaderFocusable
        // The view stops once, for the summary.
        assertTrue(actionable(host))
        assertEquals(d.contentDescription, host.contentDescription.toString())
        assertEquals(d.elements.size, host.childCount)
        // Every element is a stop of its own, though its parent is clickable, and says only its own words.
        val nodes = elementNodes(view)
        for ((element, node) in d.elements.zip(nodes)) {
            assertTrue("${element.id} is a stop of its own", actionable(node))
            assertEquals(element.label, node.contentDescription.toString())
            assertFalse(node.contentDescription.toString().contains(d.contentDescription))
        }
    }
}
