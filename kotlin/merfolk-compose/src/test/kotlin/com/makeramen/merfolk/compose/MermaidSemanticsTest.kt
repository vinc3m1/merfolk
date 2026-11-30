package com.makeramen.merfolk.compose

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onChild
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import com.makeramen.merfolk.android.MermaidConfiguration
import com.makeramen.merfolk.android.contentDescription
import com.makeramen.merfolk.core.MermaidAccessibility
import com.makeramen.merfolk.core.MermaidAdaptation
import com.makeramen.merfolk.core.MermaidElement
import com.makeramen.merfolk.core.MermaidGestures
import com.makeramen.merfolk.core.MermaidOptions
import com.makeramen.merfolk.core.MermaidPressEvent
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidStrings
import com.makeramen.merfolk.core.MermaidTapEvent
import com.makeramen.merfolk.core.MermaidZoom
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * What TalkBack hears from `Mermaid()`'s per-element semantics children: the label, then the role
 * description MermaidView gives its virtual views (`node`, `slice`, `link` for a `click` link), and a
 * click only while there is an `onTap`. Compose has no role description of its own, so the role
 * follows the label in the content description.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class MermaidSemanticsTest {
    @get:Rule
    val compose = createComposeRule()

    private val defaultStrings = MermaidConfiguration.strings

    @After
    fun restoreStrings() {
        MermaidConfiguration.strings = defaultStrings
    }

    private var onTap: ((MermaidTapEvent) -> Unit)? by mutableStateOf(null)

    private fun show(source: String): List<MermaidElement> {
        var ready: MermaidState.Ready? = null
        compose.setContent {
            Mermaid(source, Modifier.fillMaxWidth(), onTap = onTap, onStateChange = { if (it is MermaidState.Ready) ready = it })
        }
        compose.waitUntil(timeoutMillis = 20_000) { ready != null }
        compose.waitForIdle()
        return assertNotNullAnd(ready).diagram.elements
    }

    @Test
    fun eachElementSaysItsRoleAfterItsLabel() {
        show("flowchart TD\n  A[Build] --> B[Ship]\n  click B href \"https://example.com\"\n")
        compose.onNodeWithContentDescription("Build, node").assertExists()
        // An element with a click link is described as a link, as on MermaidView.
        compose.onNodeWithContentDescription("Ship, link").assertExists()
        compose.onNodeWithContentDescription("Build to Ship, connection").assertExists()
    }

    @Test
    fun aPieChartsElementsAreSlices() {
        val elements = show("pie\n  \"Dogs\" : 3\n  \"Cats\" : 2\n")
        val dogs = elements.first { it.id == "node:Dogs" }
        compose.onNodeWithContentDescription("${dogs.label}, slice").assertExists()
    }

    @Test
    fun aHostsStringsReplaceTheRole() {
        MermaidConfiguration.strings = object : MermaidStrings() {
            override fun roleDescription(element: MermaidElement): String = if (element.id == "node:A") "" else "Knoten"
        }
        show("flowchart TD\n  A[Build] --> B[Ship]\n")
        // An empty role description leaves the label alone.
        compose.onNodeWithContentDescription("Build").assertExists()
        compose.onNodeWithContentDescription("Ship, Knoten").assertExists()
    }

    @Test
    fun elementsAreClickableOnlyWithAnOnTap() {
        show("flowchart TD\n  A[Build] --> B[Ship]\n")
        val noTap = compose.onNodeWithContentDescription("Ship, node").fetchSemanticsNode()
        // With no handler there is nothing to click: TalkBack is not offered a dead action.
        assertNull(noTap.config.getOrNull(SemanticsActions.OnClick))

        var tapped: MermaidTapEvent? = null
        compose.runOnIdle { onTap = { tapped = it } }
        compose.waitForIdle()
        val withTap = compose.onNodeWithContentDescription("Ship, node").fetchSemanticsNode()
        assertNotNull(withTap.config.getOrNull(SemanticsActions.OnClick))
        compose.onNodeWithContentDescription("Ship, node").performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle { assertEquals("node:B", tapped?.id) }
        // The reading order is still the element order.
        assertNotNull(withTap.config.getOrNull(SemanticsProperties.TraversalIndex))
    }

    @Test
    fun theZoomActionsComeWithZoomAndTheScreenReaderPansWhateverTheGestures() {
        var zoom by mutableStateOf(MermaidZoom.INLINE)
        var ready: MermaidState.Ready? = null
        compose.setContent {
            Mermaid(
                "flowchart LR\n  A[One] --> B[Two] --> C[Three] --> D[Four] --> E[Five] --> F[Six] --> G[Seven]\n",
                Modifier.fillMaxWidth().testTag("diagram"),
                zoom = zoom,
                options = MermaidOptions(MermaidAdaptation.AS_AUTHORED),
                onStateChange = { if (it is MermaidState.Ready) ready = it },
            )
        }
        compose.waitUntil(timeoutMillis = 20_000) { ready != null }
        for (gestures in listOf(MermaidGestures.PAN_AND_ZOOM, MermaidGestures.PAN, MermaidGestures.NONE)) {
            compose.runOnIdle { zoom = MermaidZoom.INLINE.withGestures(gestures) }
            compose.waitForIdle()
            val node = compose.onNodeWithTag("diagram").onChild()
            val config = node.fetchSemanticsNode().config
            assertEquals("$gestures", gestures == MermaidGestures.PAN_AND_ZOOM, config.getOrNull(SemanticsActions.CustomActions) != null)
            val range = config[SemanticsProperties.HorizontalScrollAxisRange]
            assertTrue("$gestures overflows", range.maxValue() > 0f)
            val before = range.value()
            compose.runOnIdle { config[SemanticsActions.ScrollBy].action!!.invoke(100f, 0f) }
            compose.waitForIdle()
            assertTrue("$gestures: the screen reader pans", node.fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange].value() > before)
        }
    }

    @Test
    fun theDiagramIsClickableAndLongClickableOnlyWhileSomethingListens() {
        var onBackgroundTap by mutableStateOf<((MermaidPressEvent) -> Unit)?>(null)
        var onLongPress by mutableStateOf<((MermaidPressEvent) -> Unit)?>(null)
        var ready: MermaidState.Ready? = null
        compose.setContent {
            Mermaid(
                "flowchart TD\n  A[Build] --> B[Ship]\n",
                Modifier.fillMaxWidth().testTag("diagram"),
                onBackgroundTap = onBackgroundTap,
                onLongPress = onLongPress,
                onStateChange = { if (it is MermaidState.Ready) ready = it },
            )
        }
        compose.waitUntil(timeoutMillis = 20_000) { ready != null }
        compose.waitForIdle()
        val diagram = compose.onNodeWithTag("diagram").onChild()
        val ship = compose.onNodeWithContentDescription("Ship, node")
        assertNull(diagram.fetchSemanticsNode().config.getOrNull(SemanticsActions.OnClick))
        assertNull(diagram.fetchSemanticsNode().config.getOrNull(SemanticsActions.OnLongClick))
        assertNull(ship.fetchSemanticsNode().config.getOrNull(SemanticsActions.OnLongClick))

        val heard = ArrayList<MermaidPressEvent>()
        compose.runOnIdle {
            onBackgroundTap = { heard.add(it) }
            onLongPress = { heard.add(it) }
        }
        compose.waitForIdle()
        // TalkBack's double tap on the diagram, labelled with the host's word, and its double-tap-and-hold.
        assertEquals("Open", diagram.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
        assertNotNull(diagram.fetchSemanticsNode().config.getOrNull(SemanticsActions.OnLongClick))
        assertNotNull(ship.fetchSemanticsNode().config.getOrNull(SemanticsActions.OnLongClick))
        diagram.performSemanticsAction(SemanticsActions.OnClick)
        diagram.performSemanticsAction(SemanticsActions.OnLongClick)
        ship.performSemanticsAction(SemanticsActions.OnLongClick)
        compose.runOnIdle {
            assertEquals(listOf(null, null, "node:B"), heard.map { it.element?.id })
            // On the diagram itself: at its centre. On an element: at the element's.
            val size = diagram.fetchSemanticsNode().size
            assertEquals(size.width / 2.0, heard[0].x, 0.5)
            assertEquals(size.height / 2.0, heard[1].y, 0.5)
            val b = heard[2].viewBounds!!
            assertEquals((b.left + b.right) / 2.0, heard[2].x, 1e-9)
            assertTrue(heard.all { it.diagram === ready!!.diagram })
        }
        // TalkBack still stops on each element on its own: nothing merges them into the clickable diagram.
        val node = diagram.fetchSemanticsNode()
        assertTrue(!node.config.isMergingSemanticsOfDescendants)
        assertTrue(node.children.size >= 3)
        assertTrue(node.children.none { it.config.isMergingSemanticsOfDescendants })

        compose.runOnIdle {
            onBackgroundTap = null
            onLongPress = null
        }
        compose.waitForIdle()
        assertNull(diagram.fetchSemanticsNode().config.getOrNull(SemanticsActions.OnClick))
        assertNull(diagram.fetchSemanticsNode().config.getOrNull(SemanticsActions.OnLongClick))
        assertNull(ship.fetchSemanticsNode().config.getOrNull(SemanticsActions.OnLongClick))
    }

    @Test
    fun aLongClickOnAnElementCallsOnLongPressWithIt() {
        val heard = ArrayList<String>()
        var ready: MermaidState.Ready? = null
        compose.setContent {
            Mermaid(
                "flowchart TD\n  A[Build] --> B[Ship]\n",
                Modifier.fillMaxWidth().testTag("diagram"),
                onTap = { heard.add("tap ${it.id}") },
                onLongPress = { heard.add("long press ${it.element?.id}") },
                onStateChange = { if (it is MermaidState.Ready) ready = it },
            )
        }
        compose.waitUntil(timeoutMillis = 20_000) { ready != null }
        compose.waitForIdle()
        val diagram = compose.onNodeWithTag("diagram").onChild()
        val origin = diagram.fetchSemanticsNode().boundsInRoot.topLeft
        val ship = compose.onNodeWithContentDescription("Ship, node").fetchSemanticsNode().boundsInRoot.center - origin
        diagram.performTouchInput { longClick(ship) }
        compose.waitForIdle()
        assertEquals(listOf("long press node:B"), heard)
    }

    @Test
    fun withTheSummaryTheDiagramIsOneMergedNodeWithItsActionsAndNoElementNodes() {
        var accessibility by mutableStateOf(MermaidAccessibility.SUMMARY)
        var ready: MermaidState.Ready? = null
        val heard = ArrayList<String>()
        compose.setContent {
            Mermaid(
                "flowchart TD\n  A[Build] --> B[Ship]\n",
                Modifier.fillMaxWidth().testTag("diagram"),
                accessibility = accessibility,
                onTap = { heard.add("tap ${it.id}") },
                onBackgroundTap = { heard.add("open") },
                onLongPress = { heard.add("long press ${it.element?.id}") },
                onStateChange = { if (it is MermaidState.Ready) ready = it },
            )
        }
        compose.waitUntil(timeoutMillis = 20_000) { ready != null }
        compose.waitForIdle()
        val summary = assertNotNullAnd(ready).diagram.contentDescription
        // No element nodes, even unmerged.
        compose.onAllNodesWithContentDescription("Build, node", useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodesWithContentDescription("Build to Ship, connection", useUnmergedTree = true).assertCountEquals(0)
        val diagram = compose.onNodeWithTag("diagram", useUnmergedTree = true).onChild()
        val node = diagram.fetchSemanticsNode()
        assertTrue("one stop: its node merges", node.config.isMergingSemanticsOfDescendants)
        assertTrue(node.children.isEmpty())
        assertEquals(listOf(summary), node.config[SemanticsProperties.ContentDescription])
        assertEquals("Open", node.config[SemanticsActions.OnClick].label)
        assertNotNull(node.config.getOrNull(SemanticsActions.OnLongClick))
        assertEquals(listOf("Zoom in", "Zoom out"), node.config[SemanticsActions.CustomActions].map { it.label })
        diagram.performSemanticsAction(SemanticsActions.OnClick)
        diagram.performSemanticsAction(SemanticsActions.OnLongClick)
        compose.runOnIdle { assertEquals(listOf("open", "long press null"), heard) }
        // Back to the elements: one node each, in a traversal group.
        compose.runOnIdle { accessibility = MermaidAccessibility.ELEMENTS }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Build, node").assertExists()
        val group = compose.onNodeWithTag("diagram", useUnmergedTree = true).onChild().fetchSemanticsNode()
        assertTrue(!group.config.isMergingSemanticsOfDescendants && group.config.getOrNull(SemanticsProperties.IsTraversalGroup) == true)
    }

    @Test
    fun theDescriptionJoinsLabelAndRole() {
        assertEquals("Build, node", elementDescription("Build", "node"))
        assertEquals("Build", elementDescription("Build", ""))
        assertEquals("node", elementDescription("", "node"))
        assertEquals("", elementDescription("", ""))
    }

    private fun <T> assertNotNullAnd(value: T?): T {
        assertNotNull(value)
        return value!!
    }
}
