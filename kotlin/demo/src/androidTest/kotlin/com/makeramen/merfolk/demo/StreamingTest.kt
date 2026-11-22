package com.makeramen.merfolk.demo

import android.content.Intent
import android.os.SystemClock
import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.makeramen.merfolk.android.MermaidState
import com.makeramen.merfolk.android.MermaidView
import com.makeramen.merfolk.core.FlowchartModel
import com.makeramen.merfolk.core.Merfolk
import com.makeramen.merfolk.core.MerfolkPreview
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

// Streaming on a real device: the demo's Stream button types a chart out character by character
// into MermaidView and Mermaid(). Neither crashes, diagrams only grow, ids stay stable, and an error
// shows only once the source is complete.
@RunWith(AndroidJUnit4::class)
class StreamingTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private var scenario: ActivityScenario<MainActivity>? = null

    @After
    fun tearDown() {
        scenario?.close()
    }

    private fun launch(variant: Variant): ActivityScenario<MainActivity> {
        val intent = Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_VARIANT, variant.name)
            .putExtra(MainActivity.EXTRA_DARK, false)
        return ActivityScenario.launch<MainActivity>(intent).also { scenario = it }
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

    private fun activity(s: ActivityScenario<MainActivity>): MainActivity {
        var a: MainActivity? = null
        s.onActivity { a = it }
        return a!!
    }

    /** The ids the complete source should end with: the core's model, nodes then edges. */
    @OptIn(MerfolkPreview::class)
    private fun expectedIds(source: String): Set<String> {
        val model = Merfolk().parse(source).model as FlowchartModel
        return (model.nodes.map { it.elementId } + model.edges.map { it.elementId }).toSet()
    }

    /** No failure before completion, ids never lost, partial until complete, the full chart at the end. */
    private fun checkStream(name: String, states: List<Pair<MermaidState, Boolean>>, expected: Set<String>, minSteps: Int = 4) {
        val ready = ArrayList<Set<String>>()
        var lastPartial = true
        for ((state, complete) in states) {
            if (state is MermaidState.Failed) assertTrue("$name failed while streaming: ${state.message}", complete)
            if (state is MermaidState.Ready) {
                val ids = state.diagram.elements.map { it.id }.toSet()
                val before = ready.lastOrNull()
                if (before != null) assertTrue("$name lost ids: $before -> $ids", ids.containsAll(before))
                ready.add(ids)
                if (!state.diagram.isPartial) assertTrue("$name: a complete diagram before the end", complete)
                lastPartial = state.diagram.isPartial
            }
        }
        assertTrue("$name drew only ${ready.size} steps", ready.size >= minSteps)
        assertFalse("$name ended partial", lastPartial)
        assertEquals(name, expected, ready.last())
        // Progressive: the first drawing is a strict subset of the last.
        assertTrue(name, ready.first().size < ready.last().size)
    }

    @Test
    fun theStreamButtonGrowsBothViewsToTheFullChart() {
        val s = launch(Variant.Both)
        val a = activity(s)
        onMain {
            a.streamDelayMs = 8
            a.startStream()
        }
        var view: MermaidView? = null
        waitFor("stream view") {
            view = a.window.decorView.findViewWithTag(MainActivity.viewTag(Samples.streaming.id))
            view != null
        }
        val v = view!!
        // Generous: the emulator can be slow when the host is busy (it timed out at 20 s under load).
        waitFor("stream complete and drawn", timeoutMs = 60_000) {
            a.streamComplete && v.isComplete && (v.state as? MermaidState.Ready)?.diagram?.isPartial == false &&
                (a.streamComposeStates.lastOrNull()?.first as? MermaidState.Ready)?.diagram?.isPartial == false
        }
        instrumentation.waitForIdleSync()
        val expected = expectedIds(Samples.streaming.source)
        onMain {
            checkStream("MermaidView", a.streamViewStates.toList(), expected)
            checkStream("Mermaid()", a.streamComposeStates.toList(), expected)
            assertEquals(Samples.streaming.source, v.source)
        }
    }

    @Test
    fun theStreamCanBeRestartedMidway() {
        val s = launch(Variant.View)
        val a = activity(s)
        onMain {
            a.streamDelayMs = 5
            a.startStream()
        }
        waitFor("half typed") { a.streamText.length > Samples.streaming.source.length / 2 }
        onMain { a.startStream() }
        waitFor("restarted") { a.streamText.length < Samples.streaming.source.length / 4 }
        var view: MermaidView? = null
        waitFor("stream complete") {
            view = a.window.decorView.findViewWithTag(MainActivity.viewTag(Samples.streaming.id))
            val st = view?.state
            a.streamComplete && st is MermaidState.Ready && !st.diagram.isPartial
        }
        val ids = onMain { (view!!.state as MermaidState.Ready).diagram.elements.map { it.id }.toSet() }
        assertEquals(expectedIds(Samples.streaming.source), ids)
    }

    /** Types [source] into a fresh MermaidView one character at a time, then marks it complete. */
    private fun typeInto(s: ActivityScenario<MainActivity>, source: String): List<Pair<MermaidState, Boolean>> {
        val a = activity(s)
        val states = ArrayList<Pair<MermaidState, Boolean>>()
        val v = onMain {
            MermaidView(a).also { view ->
                view.onStateChange = { states.add(it to view.isComplete) }
                (a.window.decorView as ViewGroup).addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 600))
            }
        }
        for (end in 0..source.length) {
            onMain { v.setSource(source.substring(0, end), false) }
            Thread.sleep(3)
        }
        onMain { v.setSource(source, true) }
        waitFor("final state") { v.state !is MermaidState.Placeholder && (v.state !is MermaidState.Ready || !(v.state as MermaidState.Ready).diagram.isPartial) }
        instrumentation.waitForIdleSync()
        return onMain { states.toList() }
    }

    @Test
    fun anotherDiagramTypeFailsOnlyOnceComplete() {
        val s = launch(Variant.View)
        val states = typeInto(s, "requirementDiagram\n  requirement test_req {\n    id: 1\n    text: the test text.\n    risk: high\n    verifymethod: test\n  }\n")
        for ((state, complete) in states) {
            if (state is MermaidState.Failed) assertTrue("failed while streaming: ${state.message}", complete)
        }
        val last = states.last().first
        assertTrue("$last", last is MermaidState.Failed)
        assertTrue((last as MermaidState.Failed).message.startsWith("MF1001"))
    }

    @Test
    fun anUnfinishedLabelNeverShowsAnError() {
        val s = launch(Variant.View)
        val source = "flowchart LR\n  A[\"a label with\ntwo lines\"] --> B{Open?}\n  B -- yes --> C([Done])\n  B -->|no| A\n"
        val states = typeInto(s, source)
        assertTrue(states.none { it.first is MermaidState.Failed })
        checkStream("typed", states, expectedIds(source), minSteps = 3)
    }
}
