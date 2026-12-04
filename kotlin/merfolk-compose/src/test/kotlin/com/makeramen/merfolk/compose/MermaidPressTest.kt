package com.makeramen.merfolk.compose

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onChild
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import com.makeramen.merfolk.core.MermaidAdaptation
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidOptions
import com.makeramen.merfolk.core.MermaidPressEvent
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidZoom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.UUID

/**
 * `Mermaid()`'s taps on empty space and long presses (view API design, section 3.1), with real
 * touches on Robolectric: a tap on empty space calls `onBackgroundTap`, not `onTap`, and fires at
 * once with the double tap off; a long press calls `onLongPress` with the element under the finger,
 * and the rest of that touch neither taps, pans nor scrolls the column around it. A press right after
 * a double tap or a cancelled touch is a first press, which can be a long press. A touch that had a
 * second finger is no tap.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class MermaidPressTest {
    @get:Rule
    val compose = createComposeRule()

    private fun unique(source: String): String = source + "\n%% ${UUID.randomUUID()}\n"

    private val small = "flowchart TD\n  A[Build] --> B[Ship]\n"
    private val wide = "flowchart LR\n  A[One] --> B[Two] --> C[Three] --> D[Four] --> E[Five] --> F[Six] --> G[Seven]\n"

    /** What the handlers heard, in order. */
    private val heard = ArrayList<String>()
    private val presses = ArrayList<MermaidPressEvent>()

    private fun show(source: String, zoom: MermaidZoom = MermaidZoom.INLINE, longPress: Boolean = true): MermaidDiagram {
        var ready: MermaidState.Ready? = null
        compose.setContent {
            Mermaid(
                source,
                Modifier.fillMaxWidth().testTag("diagram"),
                zoom = zoom,
                onTap = { heard.add("tap ${it.id}") },
                onBackgroundTap = {
                    presses.add(it)
                    heard.add("background")
                },
                onLongPress = if (longPress) {
                    {
                        presses.add(it)
                        heard.add("long press ${it.element?.id ?: "empty"}")
                    }
                } else {
                    null
                },
                onStateChange = { if (it is MermaidState.Ready) ready = it },
            )
        }
        compose.waitUntil(timeoutMillis = 20_000) { ready != null }
        compose.waitForIdle()
        return ready!!.diagram
    }

    /** The diagram's own node (the tag is on the box around it). */
    private fun diagram(): SemanticsNodeInteraction = compose.onNodeWithTag("diagram").onChild()

    /** The centre of the element described [description], in the diagram's own pixels. */
    private fun centreOf(description: String): Offset {
        val origin = diagram().fetchSemanticsNode().boundsInRoot.topLeft
        return compose.onNodeWithContentDescription(description).fetchSemanticsNode().boundsInRoot.center - origin
    }

    /** Left of the small diagram's nodes, level with Build: far from every element. */
    private fun emptySpace(): Offset = Offset(4f, centreOf("Build, node").y)

    @Test
    fun aTapOnEmptySpaceCallsOnBackgroundTapNotOnTapAfterTheDoubleTapTimeout() {
        val d = show(unique(small))
        val empty = emptySpace()
        compose.mainClock.autoAdvance = false
        diagram().performTouchInput { click(empty) }
        compose.mainClock.advanceTimeBy(100)
        assertTrue("waits for a second tap: $heard", heard.isEmpty())
        compose.mainClock.advanceTimeBy(400)
        assertEquals(listOf("background"), heard)
        val event = presses.single()
        assertSame(d, event.diagram)
        assertNull(event.element)
        assertNull(event.viewBounds)
        assertEquals(empty.x.toDouble(), event.x, 0.5)
        assertEquals(empty.y.toDouble(), event.y, 0.5)
        // An element: onTap.
        heard.clear()
        diagram().performTouchInput { click(centreOf("Ship, node")) }
        compose.mainClock.advanceTimeBy(500)
        assertEquals(listOf("tap node:B"), heard)
    }

    @Test
    fun withDoubleTapOffATapOnEmptySpaceFiresAtOnce() {
        show(unique(small), zoom = MermaidZoom.INLINE.withDoubleTap(false))
        val empty = emptySpace()
        compose.mainClock.autoAdvance = false
        diagram().performTouchInput { click(empty) }
        compose.mainClock.advanceTimeBy(16)
        assertEquals("at once", listOf("background"), heard)
    }

    @Test
    fun aLongClickOnAnElementIsALongPressAndNotATap() {
        val d = show(unique(small))
        val ship = centreOf("Ship, node")
        diagram().performTouchInput { longClick(ship) }
        compose.mainClock.advanceTimeBy(500) // past the double-tap timeout: no tap comes later either
        assertEquals(listOf("long press node:B"), heard)
        val event = presses.single()
        assertSame(d, event.diagram)
        assertEquals("node:B", event.element?.id)
        val bounds = event.viewBounds!!
        assertTrue("$bounds holds the press", event.x in bounds.left..bounds.right && event.y in bounds.top..bounds.bottom)
        // On empty space: no element.
        heard.clear()
        diagram().performTouchInput { longClick(emptySpace()) }
        compose.mainClock.advanceTimeBy(500) // past the double-tap timeout: no tap comes later either
        assertEquals(listOf("long press empty"), heard)
        assertNull(presses.last().element)
        // A second finger before the timeout is a pinch, not a long press.
        heard.clear()
        diagram().performTouchInput {
            down(0, ship)
            advanceEventTime(100)
            down(1, ship + Offset(200f, 0f))
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 200)
            up(1)
            up(0)
        }
        compose.mainClock.advanceTimeBy(500) // past the double-tap timeout: no tap comes later either
        assertTrue("$heard", heard.none { it.startsWith("long press") })
    }

    @Test
    fun aSwipeIsNoTapAndTwoSwipesAreNoDoubleTap() {
        // Nothing here takes a drag (the small diagram does not pan, and there is no list), so the
        // whole swipe reaches the tap detector, as every one-finger swipe does with the two-finger pan.
        show(unique(small))
        fun zoomed() = diagram().fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].maxValue() > 0f
        val y = centreOf("Build, node").y
        compose.mainClock.autoAdvance = false
        diagram().performTouchInput { swipe(Offset(20f, y), Offset(300f, y), durationMillis = 200) }
        compose.mainClock.advanceTimeBy(500)
        assertEquals("a swipe is no tap", emptyList<String>(), heard)
        // Two quick swipes are no double tap: the diagram keeps its scale.
        diagram().performTouchInput {
            swipe(Offset(20f, y), Offset(300f, y), durationMillis = 100)
            advanceEventTime(50)
            swipe(Offset(300f, y), Offset(20f, y), durationMillis = 100)
        }
        compose.mainClock.advanceTimeBy(500)
        assertEquals(emptyList<String>(), heard)
        assertFalse("no zoom", zoomed())
        // A tap that wobbles inside the touch slop is still a tap, and a double tap still zooms.
        diagram().performTouchInput {
            down(Offset(20f, y))
            moveBy(Offset(4f, 3f))
            up()
        }
        compose.mainClock.advanceTimeBy(500)
        assertEquals(listOf("background"), heard)
        diagram().performTouchInput { doubleClick(Offset(20f, y)) }
        compose.mainClock.advanceTimeBy(1_000)
        assertTrue("a double tap zooms", zoomed())
        assertEquals(listOf("background"), heard)
    }

    @Test
    fun withNoOnLongPressALongHoldIsATap() {
        show(unique(small), longPress = false)
        diagram().performTouchInput { longClick(centreOf("Ship, node")) }
        // Once no second tap can follow.
        compose.mainClock.advanceTimeBy(500)
        assertEquals(listOf("tap node:B"), heard)
    }

    @Test
    fun aLongPressThenADragNeitherPansNorScrollsTheColumn() {
        val scroll = ScrollState(0)
        var ready: MermaidState.Ready? = null
        compose.setContent {
            Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                Mermaid(
                    unique(wide),
                    Modifier.fillMaxWidth().testTag("diagram"),
                    options = MermaidOptions(MermaidAdaptation.AS_AUTHORED),
                    onTap = { heard.add("tap ${it.id}") },
                    onLongPress = { heard.add("long press ${it.element?.id ?: "empty"}") },
                    onStateChange = { if (it is MermaidState.Ready) ready = it },
                )
                Spacer(Modifier.height(3000.dp))
            }
        }
        compose.waitUntil(timeoutMillis = 20_000) { ready != null }
        compose.waitForIdle()
        fun pan() = diagram().fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange].value()
        assertTrue("pans sideways", diagram().fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange].maxValue() > 0f)
        val before = pan()
        // Held, then dragged up and to the left: no pan, no scroll, no tap.
        diagram().performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            repeat(10) {
                moveBy(Offset(-40f, -40f))
                advanceEventTime(16)
            }
            up()
        }
        compose.mainClock.advanceTimeBy(500) // past the double-tap timeout: no tap comes later either
        assertEquals(1, heard.count { it.startsWith("long press") })
        assertTrue("$heard", heard.none { it.startsWith("tap") })
        assertEquals("no pan", before, pan(), 0f)
        assertEquals("no scroll", 0, scroll.value)
        // The same drag with no hold first pans the diagram (its sideways part is the diagram's).
        heard.clear()
        diagram().performTouchInput {
            down(center)
            repeat(10) {
                moveBy(Offset(-40f, -10f))
                advanceEventTime(16)
            }
            up()
        }
        compose.waitForIdle()
        assertTrue("panned", pan() > before)
        assertTrue("$heard", heard.isEmpty())
        // And a vertical one scrolls the column.
        diagram().performTouchInput {
            down(center)
            repeat(10) {
                moveBy(Offset(0f, -40f))
                advanceEventTime(16)
            }
            up()
        }
        compose.waitForIdle()
        assertTrue("scrolled: ${scroll.value}", scroll.value > 100)
    }

    // What a first press is: the long-press detector and the tap detector agree, as `GestureDetector`'s do.

    /** The long press, and nothing else, for a press at [at] held past the long-press timeout and lifted. */
    private fun assertHeldIsALongPress(at: Offset) {
        diagram().performTouchInput { down(at) }
        compose.mainClock.advanceTimeBy(800)
        assertEquals("a long press, at the long-press timeout", listOf("long press"), heard.map { it.substringBeforeLast(' ') })
        diagram().performTouchInput { up() }
        compose.mainClock.advanceTimeBy(600)
        assertEquals("no tap after it", listOf("long press"), heard.map { it.substringBeforeLast(' ') })
    }

    @Test
    fun aPressRightAfterADoubleTapIsAFirstPress() {
        show(unique(small))
        val empty = emptySpace()
        compose.mainClock.autoAdvance = false
        diagram().performTouchInput { doubleClick(empty) }
        compose.mainClock.advanceTimeBy(32)
        assertTrue("$heard", heard.isEmpty())
        assertHeldIsALongPress(empty)
    }

    @Test
    fun aPressRightAfterACancelledTouchIsAFirstPress() {
        show(unique(small))
        val empty = emptySpace()
        compose.mainClock.autoAdvance = false
        diagram().performTouchInput {
            down(empty)
            cancel()
        }
        compose.mainClock.advanceTimeBy(32)
        assertHeldIsALongPress(empty)
    }

    // A touch that had a second finger is a pinch to its end, never a tap.

    @Test
    fun twoFingersDownAndUpAreNoTap() {
        show(unique(small))
        val empty = emptySpace()
        compose.mainClock.autoAdvance = false
        diagram().performTouchInput {
            down(0, empty)
            down(1, empty + Offset(200f, 0f))
        }
        compose.mainClock.advanceTimeBy(50)
        diagram().performTouchInput {
            up(1)
            up(0)
        }
        compose.mainClock.advanceTimeBy(600)
        assertEquals(emptyList<String>(), heard)
    }

    @Test
    fun aTapRightAfterAPinchWhereItsFirstFingerLiftedIsATapOfItsOwn() {
        show(unique(small))
        val empty = emptySpace()
        compose.mainClock.autoAdvance = false
        diagram().performTouchInput {
            down(0, empty)
            down(1, empty + Offset(200f, 0f))
        }
        compose.mainClock.advanceTimeBy(50)
        diagram().performTouchInput {
            up(1)
            up(0)
        }
        compose.mainClock.advanceTimeBy(16)
        // No tap waits after a pinch: the next press is a first press, a tap of its own.
        diagram().performTouchInput { click(empty) }
        compose.mainClock.advanceTimeBy(500)
        assertEquals(listOf("background"), heard)
    }

    @Test
    fun aSecondFingerOnTheSecondPressOfADoubleTapDropsTheFirstTap() {
        show(unique(small))
        val empty = emptySpace()
        compose.mainClock.autoAdvance = false
        diagram().performTouchInput { click(empty) }
        compose.mainClock.advanceTimeBy(100)
        // The second press of a double tap, then a second finger: a pinch, and the tap waiting goes
        // with it, as on MermaidView, whose GestureDetector never confirms it.
        diagram().performTouchInput { down(0, empty) }
        compose.mainClock.advanceTimeBy(50)
        diagram().performTouchInput { down(1, empty + Offset(200f, 0f)) }
        compose.mainClock.advanceTimeBy(50)
        assertEquals(emptyList<String>(), heard)
        diagram().performTouchInput {
            up(1)
            up(0)
        }
        compose.mainClock.advanceTimeBy(600)
        assertEquals(emptyList<String>(), heard)
        // A tap after it is a tap of its own.
        diagram().performTouchInput { click(empty) }
        compose.mainClock.advanceTimeBy(500)
        assertEquals(listOf("background"), heard)
    }

    @Test
    fun aSecondFingerAfterTheFirstMovedInsideTheTouchSlopIsNoTap() {
        show(unique(small))
        val empty = emptySpace()
        compose.mainClock.autoAdvance = false
        diagram().performTouchInput { down(0, empty) }
        compose.mainClock.advanceTimeBy(16)
        // Short of the touch slop (16 dp, 32 px here): a tap on its own.
        diagram().performTouchInput { moveBy(0, Offset(31f, 0f)) }
        compose.mainClock.advanceTimeBy(16)
        diagram().performTouchInput { down(1, empty + Offset(200f, 0f)) }
        compose.mainClock.advanceTimeBy(16)
        diagram().performTouchInput {
            up(1)
            up(0)
        }
        compose.mainClock.advanceTimeBy(600)
        assertEquals(emptyList<String>(), heard)
    }
}
