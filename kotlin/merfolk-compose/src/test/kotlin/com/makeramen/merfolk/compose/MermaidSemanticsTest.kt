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
import androidx.compose.ui.test.onChild
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import com.makeramen.merfolk.android.MermaidConfiguration
import com.makeramen.merfolk.core.MermaidAdaptation
import com.makeramen.merfolk.core.MermaidElement
import com.makeramen.merfolk.core.MermaidGestures
import com.makeramen.merfolk.core.MermaidOptions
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
