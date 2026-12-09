@file:OptIn(MerfolkInternal::class)

package com.makeramen.merfolk.demo

import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ScrollView
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.makeramen.merfolk.android.MermaidView
import com.makeramen.merfolk.compose.Mermaid
import com.makeramen.merfolk.core.MerfolkInternal
import com.makeramen.merfolk.core.MermaidElement
import com.makeramen.merfolk.core.MermaidElementKind
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidTapEvent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

// The views' content identity, pinned taps and very tall diagrams on a device, with real touches
// through the window: a view rebound to an unrelated broken source never shows, reads out or takes a
// tap for the previous diagram; an edit of the same text keeps it. The same cases run on Robolectric
// (MermaidViewContentTest, MermaidContentTest) and on the iOS Simulator (ContentIdentityTests).
@RunWith(AndroidJUnit4::class)
class ContentIdentityTest {
    @get:Rule
    val compose = createComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val touch = Touch(instrumentation)
    private var scenario: ActivityScenario<MainActivity>? = null

    @After
    fun tearDown() {
        scenario?.close()
    }

    private fun <T> onMain(block: () -> T): T {
        var result: T? = null
        instrumentation.runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    private fun waitFor(what: String, timeoutMs: Long = 20_000, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < end) {
            if (onMain(condition)) return
            Thread.sleep(20)
        }
        fail("timed out waiting for $what")
    }

    /** A MermaidView alone in the demo's activity, inside [parent] when given. */
    private fun view(parent: ((MainActivity) -> ViewGroup)? = null): MermaidView {
        val intent = Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_VARIANT, Variant.View.name)
            .putExtra(MainActivity.EXTRA_DARK, false)
        val s = ActivityScenario.launch<MainActivity>(intent).also { scenario = it }
        var v: MermaidView? = null
        s.onActivity { a ->
            val view = MermaidView(a)
            val group = parent?.invoke(a) ?: FrameLayout(a)
            // Below the status bar: the app draws edge to edge, and a tap under the bar goes to the bar's window.
            group.fitsSystemWindows = true
            group.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            a.setContentView(group)
            v = view
        }
        return v!!
    }

    private fun unique(source: String) = source + "\n%% ${UUID.randomUUID()}\n"

    private val goodA = "flowchart TD\n  A[Alpha] --> B[Beta]\n  B --> C[Gamma]"

    /** [element]'s centre on screen. */
    private fun screenCentre(view: MermaidView, element: MermaidElement): FloatArray = onMain {
        val fit = view.diagramFit()!!
        val at = IntArray(2)
        view.getLocationOnScreen(at)
        floatArrayOf(
            at[0] + view.paddingLeft + fit.toViewX(element.bounds.left + element.bounds.width / 2),
            at[1] + view.paddingTop + fit.toViewY(element.bounds.top + element.bounds.height / 2),
        )
    }

    /** The taps a real tap at screen point [p] fires (a single tap is confirmed once no second can follow). */
    private fun tap(view: MermaidView, p: FloatArray): List<MermaidTapEvent> {
        val taps = ArrayList<MermaidTapEvent>()
        onMain { view.onTap = { taps.add(it) } }
        touch.tap(p[0], p[1])
        Thread.sleep(500)
        instrumentation.waitForIdleSync()
        return onMain { taps.toList() }
    }

    private fun accessibilityChildren(view: MermaidView): Int = onMain {
        view.accessibilityNodeProvider?.createAccessibilityNodeInfo(View.NO_ID)?.childCount ?: 0
    }

    @Test
    fun aReboundViewNeverShowsReadsOutOrTapsThePreviousDiagram() {
        val v = view()
        onMain { v.setSource(unique(goodA)) }
        waitFor("A ready") { v.state is MermaidState.Ready && v.height > 0 }
        val a = onMain { v.diagram!!.elements.first { it.id == "node:A" } }
        val at = screenCentre(v, a)
        assertEquals(listOf("node:A"), tap(v, at).map { it.id })
        assertTrue(accessibilityChildren(v) > 0)
        // Bound to an unrelated message whose diagram is broken: A is gone on this frame.
        onMain {
            v.setSource(unique("venn-beta\n"))
            assertNull("the previous diagram is gone at once", v.diagram)
            // A placeholder, or already the new source's failure: a parse that finishes before the
            // main thread waits for it goes on on the spot (kotlinx's withContext does not dispatch a
            // result that is already there), as on CI's emulator in run 46480807871.
            val s = v.state
            assertTrue("$s", s is MermaidState.Placeholder || (s is MermaidState.Failed && s.lastGood == null))
            // Nothing of A is read out: no description yet, or the failure's.
            if (s is MermaidState.Placeholder) {
                assertNull(v.contentDescription)
            } else {
                assertFalse("${v.contentDescription}", v.contentDescription?.contains("Alpha") == true)
            }
        }
        assertEquals(0, accessibilityChildren(v))
        waitFor("B failed") { v.state is MermaidState.Failed }
        onMain { assertNull((v.state as MermaidState.Failed).lastGood) }
        assertEquals(0, accessibilityChildren(v))
        assertTrue("no tap reaches the previous diagram", tap(v, at).isEmpty())
    }

    @Test
    fun anEditOfTheSameTextKeepsItsLastGoodDiagram() {
        val v = view()
        val source = unique(goodA)
        onMain { v.setSource(source) }
        waitFor("ready") { v.state is MermaidState.Ready && v.height > 0 }
        val good = onMain { v.diagram!! }
        // The text goes on into an error (past the edge limit): the same content.
        onMain { v.setSource(source + (0..500).joinToString("") { "  e$it --> f$it\n" }) }
        waitFor("failed") { v.state is MermaidState.Failed }
        onMain { assertSame(good, (v.state as MermaidState.Failed).lastGood) }
        val a = good.elements.first { it.id == "node:A" }
        assertEquals(listOf("node:A"), tap(v, screenCentre(v, a)).map { it.id })
        // With a content id, an edit in the middle keeps it too.
        onMain { v.setSource(source, contentId = "doc") }
        waitFor("ready again") { v.state is MermaidState.Ready }
        onMain { v.setSource(source.replace("flowchart TD", "flowchar TD"), contentId = "doc") }
        waitFor("failed again") { v.state is MermaidState.Failed }
        onMain { assertNotNull((v.state as MermaidState.Failed).lastGood) }
    }

    @Test
    fun aTapOnThePinnedParticipantRowHitsTheParticipant() {
        val messages = (1..40).joinToString("\n") { "  Alice->>Bob: message number $it" }
        var scroll: ScrollView? = null
        val v = view { a -> ScrollView(a).also { scroll = it } }
        onMain { v.setSource(unique("sequenceDiagram\n  participant Alice\n  participant Bob\n$messages")) }
        waitFor("ready") { v.state is MermaidState.Ready && v.height > 0 }
        val d = onMain { v.diagram!! }
        assertTrue(d.hasStickyHeader)
        val alice = d.elements.first { it.label.contains("Alice") && it.kind == MermaidElementKind.NODE }
        // The parent scrolls the participant row out of sight: it is pinned at the top of what shows.
        onMain { scroll!!.scrollTo(0, v.height / 2) }
        instrumentation.waitForIdleSync()
        val p = onMain {
            val fit = v.diagramFit()!!
            val at = IntArray(2)
            scroll!!.getLocationOnScreen(at)
            // 20 points into the pinned row, which starts at the top of what shows (below the scroll view's
            // status-bar padding): inside Alice's box.
            floatArrayOf(at[0] + fit.toViewX(alice.bounds.left + alice.bounds.width / 2), at[1] + scroll!!.paddingTop + 20f * fit.scale)
        }
        assertEquals(listOf(alice.id), tap(v, p).map { it.id })
    }

    @Test
    fun aDiagramTallerThanConstraintsCanHoldLaysOutInCompose() {
        val label = (1..34).joinToString("<br>") { "x" }
        val nodes = (0..250).joinToString("\n") { "    t$it[\"$label\"]" }
        val chain = (0 until 250).joinToString("\n") { "    t$it --> t${it + 1}" }
        val source = unique("flowchart TD\n  subgraph tall [Tall]\n$nodes\n$chain\n  end")
        var state: MermaidState? = null
        compose.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Mermaid(source, Modifier.fillMaxWidth(), onStateChange = { state = it })
            }
        }
        compose.waitUntil(30_000) { state is MermaidState.Ready }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Tall", substring = true).assertExists()
    }
}
