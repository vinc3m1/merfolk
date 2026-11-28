@file:OptIn(MerfolkInternal::class)

package com.makeramen.merfolk.demo

import android.os.SystemClock
import android.util.Log
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.makeramen.merfolk.android.MermaidDebug
import com.makeramen.merfolk.core.MerfolkInternal
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

// Flinging through the thirty-diagram list and back, twice, in a RecyclerView and in a LazyColumn,
// with real touch input and real frames (no compose test rule here). The second pass draws every
// row from the scene cache: no layout runs while the list scrolls. Frame stats go to logcat
// (tag merfolk-list); they are recorded, not gated, since an emulator's timing says little.
@RunWith(AndroidJUnit4::class)
class ListFlingTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val touch = Touch(instrumentation)
    private var scenario: ActivityScenario<ListActivity>? = null

    @After
    fun tearDown() {
        scenario?.close()
    }

    private fun launch(kind: ListActivity.Kind): ActivityScenario<ListActivity> =
        ActivityScenario.launch<ListActivity>(ListActivity.intent(ApplicationProvider.getApplicationContext(), kind)).also { scenario = it }

    private fun <T> onMain(block: () -> T): T {
        var result: T? = null
        instrumentation.runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    private fun waitStable() {
        var last = MermaidDebug.sceneBuilds
        var still = 0
        while (still < 10) {
            Thread.sleep(60)
            instrumentation.waitForIdleSync()
            val now = MermaidDebug.sceneBuilds
            if (now == last) still++ else still = 0
            last = now
        }
    }

    private fun screen(): Pair<Float, Float> =
        instrumentation.targetContext.resources.displayMetrics.let { it.widthPixels / 2f to it.heightPixels.toFloat() }

    private fun flingUntil(up: Boolean, done: () -> Boolean) {
        val (x, height) = screen()
        val (from, to) = if (up) height * 0.8f to height * 0.2f else height * 0.2f to height * 0.8f
        val end = SystemClock.uptimeMillis() + 60_000
        while (!onMain(done)) {
            if (SystemClock.uptimeMillis() > end) fail("the list never reached the ${if (up) "end" else "top"}")
            touch.swipe(x, from, x, to, durationMs = 80, steps = 6)
            Thread.sleep(400)
        }
    }

    /** Down to the end and back, twice; the second time with frame stats and no scene builds. */
    private fun twoPasses(kind: ListActivity.Kind, atEnd: () -> Boolean, atTop: () -> Boolean) {
        waitStable()
        flingUntil(up = true, done = atEnd)
        flingUntil(up = false, done = atTop)
        waitStable()
        val builds = MermaidDebug.sceneBuilds
        shell("dumpsys gfxinfo ${instrumentation.targetContext.packageName} reset")
        flingUntil(up = true, done = atEnd)
        flingUntil(up = false, done = atTop)
        val stats = shell("dumpsys gfxinfo ${instrumentation.targetContext.packageName}").lines()
            .filter { it.contains("Total frames rendered") || it.contains("Janky frames") || it.contains("percentile") }
            .take(6)
        Log.i("merfolk-list", "$kind: ${stats.joinToString(" | ") { it.trim() }}")
        assertEquals("scene builds on the second pass", builds, MermaidDebug.sceneBuilds)
    }

    @Test
    fun recyclerViewFlingsThroughThirtyDiagramsAndBackWithNoNewLayouts() {
        val s = launch(ListActivity.Kind.RecyclerView)
        var manager: LinearLayoutManager? = null
        s.onActivity { manager = it.recycler!!.layoutManager as LinearLayoutManager }
        val lm = manager!!
        val last = Samples.list.size - 1
        twoPasses(ListActivity.Kind.RecyclerView, { lm.findLastCompletelyVisibleItemPosition() == last }, { lm.findFirstCompletelyVisibleItemPosition() == 0 })
    }

    @Test
    fun lazyColumnFlingsThroughThirtyDiagramsAndBackWithNoNewLayouts() {
        val s = launch(ListActivity.Kind.LazyColumn)
        val last = Samples.list.size - 1
        var activity: ListActivity? = null
        s.onActivity { activity = it }
        val a = activity!!
        twoPasses(
            ListActivity.Kind.LazyColumn,
            { a.lazyState!!.let { it.layoutInfo.visibleItemsInfo.lastOrNull()?.index == last && !it.canScrollForward } },
            { !a.lazyState!!.canScrollBackward },
        )
    }

    private fun shell(command: String): String =
        instrumentation.uiAutomation.executeShellCommand(command).use { pfd ->
            android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).use { String(it.readBytes()) }
        }
}
