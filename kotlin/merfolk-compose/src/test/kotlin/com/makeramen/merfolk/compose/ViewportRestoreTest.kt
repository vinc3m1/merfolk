package com.makeramen.merfolk.compose

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import com.makeramen.merfolk.android.renderBlocking
import com.makeramen.merfolk.core.MermaidAdaptation
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidOptions
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidViewportSnapshot
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.UUID

/**
 * `MermaidViewportState`'s restore, as `MermaidView` keeps it: one asked for new content that shows a
 * placeholder first is for the diagram that comes, a restore is put back after the composable is
 * measured to nothing and back, and a zoom applied after it ends it.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class ViewportRestoreTest {
    @get:Rule
    val compose = createComposeRule()

    private val asAuthored = MermaidOptions(MermaidAdaptation.AS_AUTHORED)

    private val wide = "flowchart LR\n  A[One] --> B[Two] --> C[Three] --> D[Four] --> E[Five] --> F[Six] --> G[Seven]"

    private fun unique(source: String): String = source + "\n%% ${UUID.randomUUID()}\n"

    private fun render(): MermaidDiagram = MermaidDiagram.renderBlocking(RuntimeEnvironment.getApplication(), unique(wide), options = asAuthored)

    private val saved = MermaidViewportSnapshot(2.5, 200.0, 20.0)

    /**
     * New content shown from a placeholder (`Mermaid(state)` given one, or a hoisted
     * `rememberMermaidState` of a source not in the caches): a restore asked with it, or while the
     * placeholder shows, is for the diagram that comes, as on `MermaidView`. The placeholder's
     * composition took it and kept nothing, so the diagram came at its fit.
     */
    @Test
    fun aRestoreAskedWithContentShownFromAPlaceholderIsForItsDiagram() {
        val d = render()
        val e = render()
        var state by mutableStateOf<MermaidState>(MermaidState.Ready(d))
        val viewport = MermaidViewportState()
        compose.setContent { Mermaid(state, Modifier.fillMaxWidth(), viewportState = viewport) }
        compose.waitForIdle()
        // Asked in the handler that shows the placeholder.
        compose.runOnIdle {
            state = MermaidState.Placeholder()
            viewport.restore(saved)
        }
        compose.waitForIdle()
        compose.runOnIdle { state = MermaidState.Ready(e) }
        compose.waitForIdle()
        assertEquals(2.5, viewport.scale, 1e-9)
        assertEquals(saved.centerX, viewport.snapshot!!.centerX, 0.5)
        assertEquals(saved.centerY, viewport.snapshot!!.centerY, 0.5)
        // Asked while the placeholder shows.
        compose.runOnIdle { state = MermaidState.Placeholder() }
        compose.waitForIdle()
        compose.runOnIdle { viewport.restore(MermaidViewportSnapshot(2.0, 150.0, 20.0)) }
        compose.waitForIdle()
        compose.runOnIdle { state = MermaidState.Ready(d) }
        compose.waitForIdle()
        assertEquals(2.0, viewport.scale, 1e-9)
        assertEquals(150.0, viewport.snapshot!!.centerX, 0.5)
    }

    /** README's `source = b; restore(saved[b])` with a hoisted state, `b` not in the caches. */
    @Test
    fun aRestoreAskedWithANewSourceOfAHoistedStateIsForThatSource() {
        // A cold first render on Robolectric is slow (the JIT, the first fonts): warm up first.
        render()
        var source by mutableStateOf(unique(wide))
        val states = ArrayList<MermaidState>()
        val viewport = MermaidViewportState()
        compose.setContent {
            val state = rememberMermaidState(source)
            states.add(state)
            Mermaid(state, Modifier.fillMaxWidth(), viewportState = viewport)
        }
        compose.waitUntil(20_000) { states.lastOrNull() is MermaidState.Ready }
        compose.waitForIdle()
        val shown = (states.last() as MermaidState.Ready).diagram
        compose.runOnIdle {
            source = unique(wide)
            viewport.restore(saved)
        }
        compose.waitForIdle()
        compose.waitUntil(20_000) { (states.last() as? MermaidState.Ready)?.diagram.let { it != null && it !== shown } }
        compose.waitForIdle()
        assertEquals(2.5, viewport.scale, 1e-9)
        assertEquals(saved.centerX, viewport.snapshot!!.centerX, 0.5)
    }

    /**
     * A restored diagram measured to nothing for a moment (a list sizing its row to 0) and back is
     * restored again, as on `MermaidView`: the restore was centred in the 0 x 0 view and not put back.
     */
    @Test
    fun aRestoreIsPutBackAfterTheDiagramIsMeasuredToNothingAndBack() {
        val d = render()
        var width by mutableStateOf(360.dp)
        val viewport = MermaidViewportState()
        compose.setContent { Mermaid(MermaidState.Ready(d), Modifier.width(width).height(300.dp), viewportState = viewport) }
        compose.waitForIdle()
        compose.runOnIdle { viewport.restore(saved) }
        compose.waitForIdle()
        assertEquals(saved.centerX, viewport.snapshot!!.centerX, 0.5)
        // Clamped: the diagram is shorter than the view at this zoom, so it is centred that way.
        val restored = viewport.snapshot!!
        compose.runOnIdle { width = 0.dp }
        compose.waitForIdle()
        compose.runOnIdle { width = 360.dp }
        compose.waitForIdle()
        assertEquals(restored, viewport.snapshot)
    }

    /**
     * A zoom asked while a restored diagram is measured to nothing is a call like any other: applied
     * when the size comes back, it ends the restore, so the next size keeps the zoom, as on
     * `MermaidView`. The next size put the old restore back.
     */
    @Test
    fun aZoomAppliedOnceTheSizeComesBackEndsTheRestore() {
        val d = render()
        var width by mutableStateOf(360.dp)
        val viewport = MermaidViewportState()
        compose.setContent { Mermaid(MermaidState.Ready(d), Modifier.width(width).height(300.dp), viewportState = viewport) }
        compose.waitForIdle()
        compose.runOnIdle { viewport.restore(saved) }
        compose.waitForIdle()
        compose.runOnIdle { width = 0.dp }
        compose.waitForIdle()
        compose.runOnIdle { viewport.zoomTo(4.0) }
        compose.waitForIdle()
        compose.runOnIdle { width = 360.dp }
        compose.waitForIdle()
        assertEquals(4.0, viewport.scale, 1e-9)
        compose.runOnIdle { width = 340.dp }
        compose.waitForIdle()
        assertEquals(4.0, viewport.scale, 1e-9)
    }
}
