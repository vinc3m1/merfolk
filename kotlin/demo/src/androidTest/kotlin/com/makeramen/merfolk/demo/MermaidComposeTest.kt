@file:OptIn(MerfolkInternal::class)

package com.makeramen.merfolk.demo

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.makeramen.merfolk.android.DiagramViewport
import com.makeramen.merfolk.android.MermaidConfiguration
import com.makeramen.merfolk.android.MermaidDebug
import com.makeramen.merfolk.compose.Mermaid
import com.makeramen.merfolk.core.MerfolkInternal
import com.makeramen.merfolk.core.MermaidColorScheme
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.MermaidTapEvent
import com.makeramen.merfolk.core.MermaidZoom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// The Mermaid() composable with every demo sample: ready, taps, semantics, and dark mode.
@RunWith(AndroidJUnit4::class)
class MermaidComposeTest {
    @get:Rule
    val rule = createComposeRule()

    private val density = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density

    private var source by mutableStateOf(Samples.all.first().source)
    private var dark by mutableStateOf(false)
    private var state: MermaidState? = null
    private var tapped: MermaidTapEvent? = null
    private var listens by mutableStateOf(true)

    private fun setUp() {
        rule.setContent {
            Mermaid(
                source = source,
                style = MermaidStyle(colorScheme = if (dark) MermaidColorScheme.DARK else MermaidColorScheme.LIGHT),
                onTap = if (listens) { { tapped = it } } else null,
                onStateChange = { state = it },
                modifier = Modifier.testTag("diagram"),
            )
        }
    }

    private fun waitReady(id: String) {
        rule.waitUntil(10_000) { (state as? MermaidState.Ready)?.diagram?.elements?.any { it.label.isNotEmpty() } == true && rule.onNodeWithTag("diagram").fetchSemanticsNode().size.width > 0 }
        assertTrue(id, state is MermaidState.Ready)
    }

    @Test
    fun everySampleRendersAndATapOnNodeAReturnsItsId() {
        setUp()
        for (sample in Samples.all) {
            // Node A's label tells the samples apart, so a stale state cannot pass the wait.
            rule.runOnIdle { source = sample.source }
            rule.waitUntil(10_000) { (state as? MermaidState.Ready)?.diagram?.elements?.any { it.id == "node:A" && it.label == labelOfA(sample) } == true }
            rule.waitForIdle()
            val diagram = (state as MermaidState.Ready).diagram
            val node = rule.onNodeWithTag("diagram").fetchSemanticsNode()
            // The initial fit, as the composable places it before any gesture.
            val viewport = DiagramViewport()
            val first = diagram.elements.first()
            viewport.update(
                diagram.width, diagram.height, density, node.size.width, node.size.height, 14.0, MermaidZoom(),
                first.bounds.left + first.bounds.width / 2.0, first.bounds.top + first.bounds.height / 2.0,
            )
            val fit = viewport.fit()
            val a = diagram.elements.first { it.id == "node:A" }
            tapped = null
            rule.onNodeWithTag("diagram").performTouchInput {
                click(Offset(fit.toViewX(a.bounds.left + a.bounds.width / 2), fit.toViewY(a.bounds.top + a.bounds.height / 2)))
            }
            // A tap is confirmed once the double-tap timeout has passed.
            rule.mainClock.advanceTimeBy(500)
            rule.waitUntil(5_000) { tapped != null }
            rule.runOnIdle { assertEquals(sample.id, "node:A", tapped?.id) }
        }
    }

    private fun labelOfA(sample: Sample): String = when (sample.id) {
        "shapes" -> "Rectangle"
        "lr" -> "Request"
        "bt" -> "Foundation"
        "rl" -> "Start"
        "styled" -> "Build fast"
        "themed" -> "Warm"
        else -> "A node label that is long enough to wrap onto more lines"
    }

    /** A node's semantics description: its label, then its role (Compose has no role description). */
    private fun node(label: String): String = "$label, node"

    @Test
    fun semanticsListEveryElementInReadingOrderAndClickThrough() {
        setUp()
        waitReady("shapes")
        val diagram = (state as MermaidState.Ready).diagram
        rule.onNodeWithContentDescription("Flowchart, 5 nodes, 5 connections").assertExists()
        for (element in diagram.elements) {
            val node = rule.onNodeWithContentDescription("${element.label}, ${MermaidConfiguration.strings.roleDescription(element)}").fetchSemanticsNode()
            assertEquals(element.label, element.order.toFloat(), node.config[SemanticsProperties.TraversalIndex])
        }
        rule.onNodeWithContentDescription(node("Stadium")).performSemanticsAction(SemanticsActions.OnClick)
        rule.runOnIdle { assertEquals("node:C", tapped?.id) }
        // With no handler there is nothing to click: TalkBack is not offered a dead action.
        rule.runOnIdle { listens = false }
        rule.waitForIdle()
        assertNull(rule.onNodeWithContentDescription(node("Stadium")).fetchSemanticsNode().config.getOrNull(SemanticsActions.OnClick))
    }

    @Test
    fun theDarkToggleRedrawsWithZeroRelayouts() {
        setUp()
        waitReady("shapes")
        rule.waitForIdle()
        val builds = MermaidDebug.sceneBuilds
        val before = state
        rule.runOnIdle { dark = true }
        rule.waitForIdle()
        rule.runOnIdle { dark = false }
        rule.waitForIdle()
        assertEquals("scene builds (re-layouts)", builds, MermaidDebug.sceneBuilds)
        assertTrue(before === state)
    }

    @Test
    fun anUnrelatedBrokenSourceFailsWithNothingOfThePreviousDiagram() {
        setUp()
        waitReady("shapes")
        rule.runOnIdle { source = Samples.broken.source }
        rule.waitUntil(10_000) { state is MermaidState.Failed }
        val failed = state as MermaidState.Failed
        assertNull(failed.lastGood)
        // Another message's diagram: nothing of it on screen, in the semantics or under a tap.
        rule.onNodeWithContentDescription("Rectangle").assertDoesNotExist()
    }

    @Test
    fun anEditThatFailsKeepsTheLastGoodDiagram() {
        setUp()
        waitReady("shapes")
        val good = (state as MermaidState.Ready).diagram
        // The same text going on past the edge limit: the same content, so its diagram stays.
        rule.runOnIdle { source = source + "\n" + (0..500).joinToString("") { "  e$it --> f$it\n" } }
        rule.waitUntil(10_000) { state is MermaidState.Failed }
        val failed = state as MermaidState.Failed
        assertTrue(failed.lastGood === good)
        // The last good diagram is still on screen and tappable.
        rule.onNodeWithContentDescription(node("Rectangle")).assertExists()
    }
}
