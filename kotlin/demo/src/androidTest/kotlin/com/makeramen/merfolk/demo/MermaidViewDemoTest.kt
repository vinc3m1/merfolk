@file:OptIn(MerfolkInternal::class)

package com.makeramen.merfolk.demo

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.makeramen.merfolk.android.MermaidDebug
import com.makeramen.merfolk.android.MermaidView
import com.makeramen.merfolk.core.MerfolkInternal
import com.makeramen.merfolk.core.MermaidColor
import com.makeramen.merfolk.core.MermaidElement
import com.makeramen.merfolk.core.MermaidElementKind
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidTapEvent
import com.makeramen.merfolk.core.MermaidToken
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

// The demo's MermaidView variant on a real device: every sample renders, taps hit elements,
// accessibility lists the element table, and a dark-mode switch or a host colour change is a
// repaint with no re-layout.
@RunWith(AndroidJUnit4::class)
class MermaidViewDemoTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private var scenario: ActivityScenario<MainActivity>? = null

    @After
    fun tearDown() {
        scenario?.close()
    }

    private fun launch(variant: Variant, dark: Boolean?): ActivityScenario<MainActivity> {
        val intent = Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_VARIANT, variant.name)
        if (dark != null) intent.putExtra(MainActivity.EXTRA_DARK, dark)
        return ActivityScenario.launch<MainActivity>(intent).also { scenario = it }
    }

    private fun <T> onMain(block: () -> T): T {
        var result: T? = null
        instrumentation.runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    private fun waitFor(what: String, timeoutMs: Long = 10_000, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < end) {
            if (onMain(condition)) return
            Thread.sleep(20)
        }
        fail("timed out waiting for $what")
    }

    private fun view(s: ActivityScenario<MainActivity>, id: String): MermaidView {
        var view: MermaidView? = null
        waitFor("view $id") {
            s.onActivity { view = it.window.decorView.findViewWithTag(MainActivity.viewTag(id)) }
            view != null
        }
        return view!!
    }

    private fun readyViews(s: ActivityScenario<MainActivity>): List<MermaidView> {
        val views = Samples.all.map { view(s, it.id) }
        for ((i, v) in views.withIndex()) waitFor("${Samples.all[i].id} ready") { v.state is MermaidState.Ready }
        return views
    }

    /** The centre of [element] in the view's own pixels. */
    private fun centreOf(view: MermaidView, element: MermaidElement): FloatArray = onMain {
        val fit = view.diagramFit()!!
        floatArrayOf(
            view.paddingLeft + fit.toViewX(element.bounds.left + element.bounds.width / 2),
            view.paddingTop + fit.toViewY(element.bounds.top + element.bounds.height / 2),
        )
    }

    private fun tapDirectly(view: MermaidView, x: Float, y: Float) = onMain {
        val t = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0)
        val up = MotionEvent.obtain(t, t + 50, MotionEvent.ACTION_UP, x, y, 0)
        view.dispatchTouchEvent(down)
        view.dispatchTouchEvent(up)
        down.recycle()
        up.recycle()
    }

    @Test
    fun everySampleRendersAndATapOnNodeAReturnsItsId() {
        val s = launch(Variant.View, dark = false)
        val views = readyViews(s)
        for ((i, v) in views.withIndex()) {
            val sample = Samples.all[i]
            val diagram = onMain { (v.state as MermaidState.Ready).diagram }
            assertTrue(sample.id, diagram.width > 0 && diagram.height > 0)
            assertTrue(sample.id, onMain { v.width > 0 && v.height > 0 })
            val a = diagram.elements.first { it.id == "node:A" }
            var tapped: MermaidTapEvent? = null
            onMain { v.onTap = { tapped = it } }
            val (x, y) = centreOf(v, a).let { it[0] to it[1] }
            // Node A is on screen at the initial fit: the readable fit opens on the first element.
            assertTrue(sample.id, onMain { x >= 0f && x <= v.width && y >= 0f && y <= v.height })
            tapDirectly(v, x, y)
            // A tap fires once the double-tap timeout has passed.
            waitFor("tap on ${sample.id}") { tapped != null }
            assertEquals(sample.id, "node:A", tapped?.id)
            // Far outside every element: no tap.
            tapped = null
            tapDirectly(v, 1f, 1f)
            Thread.sleep(DOUBLE_TAP_WAIT_MS)
            assertNull(sample.id, onMain { tapped })
        }
    }

    @Test
    fun aTapInASubgraphAwayFromItsNodesReturnsTheSubgraph() {
        val s = launch(Variant.View, dark = false)
        val views = readyViews(s)
        val v = views[Samples.all.indexOfFirst { it.id == "subgraphs" }]
        val diagram = onMain { (v.state as MermaidState.Ready).diagram }
        val checkout = diagram.elements.first { it.id == "cluster:checkout" }
        assertEquals(MermaidElementKind.CLUSTER, checkout.kind)
        assertEquals("Checkout", checkout.label)
        // The cluster is read before the nodes in it.
        val pay = diagram.elements.first { it.id == "node:pay" }
        assertTrue(checkout.order < pay.order)
        var tapped: MermaidTapEvent? = null
        onMain { v.onTap = { tapped = it } }
        // Just inside the cluster's bottom-left corner: no node or edge there.
        val (x, y) = onMain {
            val fit = v.diagramFit()!!
            (v.paddingLeft + fit.toViewX(checkout.bounds.left + 4)) to (v.paddingTop + fit.toViewY(checkout.bounds.top + checkout.bounds.height - 4))
        }
        // The corner is on screen at the initial fit.
        assertTrue(onMain { x >= 0f && x <= v.width && y >= 0f && y <= v.height })
        tapDirectly(v, x, y)
        // A tap fires once the double-tap timeout has passed.
        waitFor("tap on the subgraph") { tapped != null }
        assertEquals("cluster:checkout", tapped?.id)
    }

    @Test
    fun aRealTapOnTheScreenReachesTheView() {
        val s = launch(Variant.View, dark = false)
        val v = readyViews(s).first()
        val diagram = onMain { (v.state as MermaidState.Ready).diagram }
        val round = diagram.elements.first { it.id == "node:B" }
        var tapped: MermaidTapEvent? = null
        onMain { v.onTap = { tapped = it } }
        val local = centreOf(v, round)
        val origin = onMain { IntArray(2).also { v.getLocationOnScreen(it) } }
        val x = origin[0] + local[0]
        val y = origin[1] + local[1]
        val t = SystemClock.uptimeMillis()
        instrumentation.sendPointerSync(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0))
        instrumentation.sendPointerSync(MotionEvent.obtain(t, t + 50, MotionEvent.ACTION_UP, x, y, 0))
        waitFor("tap") { tapped != null }
        assertEquals("node:B", tapped?.id)
        assertEquals("Round", tapped?.label)
    }

    @Test
    fun aTapOnAnEdgeLabelReturnsTheEdge() {
        val s = launch(Variant.View, dark = false)
        val v = readyViews(s).first()
        val diagram = onMain { (v.state as MermaidState.Ready).diagram }
        // D -->|yes| E is straight down, so the centre of its bounds is on the label.
        val edge = diagram.elements.first { it.id == "edge:D->E#0" }
        var tapped: MermaidTapEvent? = null
        onMain { v.onTap = { tapped = it } }
        val p = centreOf(v, edge)
        tapDirectly(v, p[0], p[1])
        waitFor("tap") { tapped != null }
        assertEquals("edge:D->E#0", tapped?.id)
        assertEquals("Diamond to Circle: yes", tapped?.label)
    }

    @Test
    fun theBrokenSampleFailsWithAMessage() {
        val s = launch(Variant.View, dark = false)
        val v = view(s, Samples.broken.id)
        waitFor("broken sample failed") { v.state is MermaidState.Failed }
        val failed = onMain { v.state as MermaidState.Failed }
        assertNull(failed.lastGood)
        assertTrue(failed.message, failed.message.startsWith("MF1001"))
        assertTrue(onMain { v.height > 0 })
    }

    @Test
    fun accessibilityListsTheElementTableInReadingOrder() {
        val s = launch(Variant.View, dark = false)
        val v = readyViews(s).first()
        val diagram = onMain { (v.state as MermaidState.Ready).diagram }
        onMain {
            // The framework provider: ViewCompat's compat wrapper answers null.
            val provider = v.accessibilityNodeProvider
            assertNotNull(provider)
            val host = provider.createAccessibilityNodeInfo(View.NO_ID)!!
            assertEquals("Flowchart, 5 nodes, 5 connections", host.contentDescription)
            assertEquals(diagram.elements.size, host.childCount)
            val spoken = diagram.elements.indices.map { provider.createAccessibilityNodeInfo(it)!!.contentDescription.toString() }
            assertEquals(listOf("Rectangle", "Round", "Stadium", "Diamond", "Circle"), spoken.take(5))
            assertEquals("Diamond to Circle: yes", spoken[diagram.elements.indexOfFirst { it.id == "edge:D->E#0" }])
            // Clicking a virtual node is a tap.
            var tapped: MermaidTapEvent? = null
            v.onTap = { tapped = it }
            provider.performAction(2, android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, null)
            assertEquals(diagram.elements[2].id, tapped?.id)
            assertTrue(provider.createAccessibilityNodeInfo(2)!!.isClickable)
            assertEquals("node", provider.createAccessibilityNodeInfo(2)!!.extras.getCharSequence("AccessibilityNodeInfo.roleDescription")?.toString())
            // With no handler there is nothing to click: TalkBack is not offered a dead action.
            v.onTap = null
            assertFalse(provider.createAccessibilityNodeInfo(2)!!.isClickable)
            assertFalse(provider.performAction(2, android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, null))
        }
    }

    @Test
    fun theDarkToggleRepaintsWithZeroRelayouts() {
        val s = launch(Variant.View, dark = false)
        val views = readyViews(s)
        val first = views.first()
        val builds = MermaidDebug.sceneBuilds
        val renders = onMain { views.map { it.renderCount } }
        val draws = onMain { first.drawCount }
        s.onActivity { it.darkOverride = true }
        waitFor("repaint in dark") { first.drawCount > draws }
        s.onActivity { it.darkOverride = false }
        waitFor("repaint in light") { first.drawCount > draws + 1 }
        instrumentation.waitForIdleSync()
        assertEquals("scene builds (re-layouts)", builds, MermaidDebug.sceneBuilds)
        assertEquals(renders, onMain { views.map { it.renderCount } })
        for (v in views) assertTrue(onMain { v.state is MermaidState.Ready })
    }

    @Test
    fun aHostColourChangeRepaintsWithZeroRelayouts() {
        val s = launch(Variant.View, dark = false)
        val views = readyViews(s)
        val first = views.first()
        val a = onMain { first.diagram!!.elements.first { it.id == "node:A" } }
        // Inside node A, away from its label: the node fill.
        fun fillPixel(): Int = onMain {
            val fit = first.diagramFit()!!
            val x = (first.paddingLeft + fit.toViewX(a.bounds.left + 4.0)).toInt()
            val y = (first.paddingTop + fit.toViewY(a.bounds.top + 4.0)).toInt()
            val bitmap = Bitmap.createBitmap(first.width, first.height, Bitmap.Config.ARGB_8888)
            first.draw(Canvas(bitmap))
            bitmap.getPixel(x, y)
        }
        assertNear(Color.WHITE, fillPixel())
        val builds = MermaidDebug.sceneBuilds
        val renders = onMain { views.map { it.renderCount } }
        val draws = onMain { first.drawCount }
        val red = Color.rgb(0xd0, 0x20, 0x20)
        onMain { first.style = first.style.withColors(mapOf(MermaidToken.MAIN_BKG to MermaidColor(red))) }
        waitFor("repaint with the host colour") { first.drawCount > draws }
        assertNear(red, fillPixel())
        instrumentation.waitForIdleSync()
        assertEquals("scene builds (re-layouts)", builds, MermaidDebug.sceneBuilds)
        assertEquals(renders, onMain { views.map { it.renderCount } })
    }

    private fun assertNear(expected: Int, actual: Int, tolerance: Int = 8) {
        val ok = Math.abs(Color.red(expected) - Color.red(actual)) <= tolerance &&
            Math.abs(Color.green(expected) - Color.green(actual)) <= tolerance &&
            Math.abs(Color.blue(expected) - Color.blue(actual)) <= tolerance
        assertTrue("expected #%06x, got #%06x".format(expected and 0xffffff, actual and 0xffffff), ok)
    }

    @Test
    fun aSystemNightModeSwitchRepaintsWithZeroRelayouts() {
        val s = launch(Variant.Both, dark = null)
        val views = readyViews(s)
        val first = views.first()
        val builds = MermaidDebug.sceneBuilds
        val draws = onMain { first.drawCount }
        try {
            shell("cmd uimode night yes")
            waitFor("repaint after night mode", 15_000) { first.drawCount > draws }
            instrumentation.waitForIdleSync()
            Thread.sleep(500)
            assertEquals("scene builds (re-layouts)", builds, MermaidDebug.sceneBuilds)
        } finally {
            shell("cmd uimode night no")
        }
    }

    private companion object {
        /** Longer than the double-tap timeout (300 ms), after which a single tap is confirmed. */
        const val DOUBLE_TAP_WAIT_MS = 600L
    }

    private fun shell(command: String) {
        instrumentation.uiAutomation.executeShellCommand(command).use { pfd ->
            android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes() }
        }
    }
}
