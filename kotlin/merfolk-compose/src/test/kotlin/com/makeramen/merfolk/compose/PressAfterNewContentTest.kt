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
import org.junit.Assert.assertEquals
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
 * The press after new content on `Mermaid()`, as on `MermaidView` (whose `GestureDetector` drops the
 * waiting tap, so the next down is a first one) and on iOS: a tap on one diagram, then new content
 * within the double-tap timeout, then a press on the new diagram is a fresh first press, a tap or a
 * long press, never the second half of a double tap. Compose heard nothing of it.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class PressAfterNewContentTest {
    @get:Rule
    val compose = createComposeRule()

    private val asAuthored = MermaidOptions(MermaidAdaptation.AS_AUTHORED)

    private val heard = ArrayList<String>()

    private fun unique(source: String): String = source + "%% ${UUID.randomUUID()}\n"

    /**
     * Shows [other] and then [first], so both are in the caches: [other] is then ready on the frame
     * it is given. Returns what sets it and checks a new diagram is on screen a few frames later.
     */
    private fun showCached(first: String, other: String): () -> Unit {
        // A cold first render on Robolectric is slow (the JIT, the first fonts): warm up first.
        MermaidDiagram.renderBlocking(RuntimeEnvironment.getApplication(), unique("flowchart LR\n  A --> B\n"), options = asAuthored)
        var source by mutableStateOf(other)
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
        compose.waitUntil(20_000) { states.lastOrNull() is MermaidState.Ready }
        compose.waitForIdle()
        states.clear()
        compose.runOnIdle { source = first }
        compose.waitForIdle()
        compose.waitUntil(20_000) { states.lastOrNull() is MermaidState.Ready }
        compose.waitForIdle()
        return {
            val shown = (states.last() as MermaidState.Ready).diagram
            source = other
            Snapshot.sendApplyNotifications()
            repeat(3) { compose.mainClock.advanceTimeByFrame() }
            assertTrue("a new diagram from the caches", (states.last() as? MermaidState.Ready)?.diagram.let { it != null && it !== shown })
        }
    }

    private fun tapThenNewContent() {
        val newContent = showCached(unique("flowchart TD\n  A[Build] --> B[Ship]\n"), unique("flowchart TD\n  C[Plan] --> D[Test]\n"))
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("m").performTouchInput { click(Offset(8f, 8f)) }
        compose.mainClock.advanceTimeBy(50)
        newContent()
    }

    @Test
    fun aTapAfterNewContentWithinTheDoubleTapTimeoutIsAFirstTap() {
        tapThenNewContent()
        compose.onNodeWithTag("m").performTouchInput { click(Offset(8f, 8f)) }
        compose.mainClock.advanceTimeBy(600)
        assertEquals("the first tap went with its content; the second is the new diagram's", listOf("tap"), heard)
    }

    @Test
    fun aPressHeldAfterNewContentWithinTheDoubleTapTimeoutIsALongPress() {
        tapThenNewContent()
        compose.onNodeWithTag("m").performTouchInput { down(Offset(8f, 8f)) }
        compose.mainClock.advanceTimeBy(700)
        assertEquals(listOf("long press"), heard)
        compose.onNodeWithTag("m").performTouchInput { up() }
        compose.mainClock.advanceTimeBy(600)
        assertEquals(listOf("long press"), heard)
    }
}
