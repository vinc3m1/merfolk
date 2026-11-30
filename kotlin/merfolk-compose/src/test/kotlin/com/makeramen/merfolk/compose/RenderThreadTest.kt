package com.makeramen.merfolk.compose

import android.os.Looper
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.makeramen.merfolk.core.MermaidState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Collections
import java.util.UUID

/**
 * `Mermaid()`'s render loop (main thread only) comes back to the main thread after each parse and
 * layout, whatever dispatcher the composition runs its effects on. An unconfined one (the v1
 * `createComposeRule`'s, still what many hosts' tests use) went on with a render on the
 * `Dispatchers.Default` worker that finished its parse or layout: the loop's fields and the
 * composable's state were written there, and the test rule then recomposed and asked for a layout off
 * the main thread (CalledFromWrongThreadException, once in the demo's `MermaidComposeZoomTest`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class RenderThreadTest {
    // Effects on an unconfined dispatcher, as the v1 rule runs them.
    @OptIn(ExperimentalCoroutinesApi::class)
    @get:Rule
    val compose = createComposeRule(UnconfinedTestDispatcher())

    @Test
    fun aRenderWritesComposeStateOnTheMainThreadOnly() {
        val offMain = Collections.synchronizedList(ArrayList<String>())
        val observer = Snapshot.registerGlobalWriteObserver {
            if (!Looper.getMainLooper().isCurrentThread) offMain.add(Thread.currentThread().name)
        }
        try {
            // Never in the caches: parsed and laid out by a render, then edited, which renders again.
            val first = "flowchart TD\n  A[Alpha] --> B[Beta]\n%% ${UUID.randomUUID()}\n"
            var source by mutableStateOf(first)
            var state: MermaidState? = null
            compose.setContent { Mermaid(source, Modifier.fillMaxWidth(), onStateChange = { state = it }) }
            idleUntil { state is MermaidState.Ready }
            compose.runOnIdle { source = first + "  B --> C[Gamma]\n" }
            idleUntil { (state as? MermaidState.Ready)?.diagram?.elements?.any { it.id == "node:C" } == true }
        } finally {
            observer.dispose()
        }
        assertEquals("threads that wrote Compose state", emptyList<String>(), offMain.toList())
    }

    /**
     * Idles the composition and the main looper until [condition], up to 20 s: the loop comes back to
     * the main thread through the main looper here, which Robolectric runs only when the test idles it.
     */
    private fun idleUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 20_000_000_000L
        while (!condition()) {
            assertTrue("timed out", System.nanoTime() < deadline)
            compose.waitForIdle()
            Thread.sleep(5)
        }
    }
}
