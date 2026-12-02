package com.makeramen.merfolk.demo

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.os.Debug
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import androidx.core.graphics.createBitmap
import com.makeramen.merfolk.android.draw
import com.makeramen.merfolk.android.renderBlocking
import com.makeramen.merfolk.core.MermaidDiagram
import java.util.Locale
import kotlin.concurrent.thread

/**
 * The first render of one diagram in a fresh process, for `tools/baseline-profile/baseline-profile.sh
 * measure` (docs/testing.md, "Baseline Profile"): `MermaidDiagram.renderBlocking` (parse, measure,
 * layout, scene) at a phone's width, then drawing it, then both again warm (a comment makes the second
 * a cache miss). Logged under [TAG] in milliseconds: the render's wall and CPU time, the draw's, then
 * the same four warm. It runs in the app's own process: in an instrumented one the class loader is not
 * the one the app was compiled for, and ART runs none of the code compiled ahead of time.
 */
internal object FirstRender {
    const val TAG: String = "merfolk-first-render"

    /**
     * [encoded] (the source, Base64) measured on a thread of its own, then [activity] finished. It
     * starts a second after the activity, so the app's own start does not share the CPU with it.
     */
    fun start(activity: Activity, encoded: String, widthDp: Double) {
        val context = activity.applicationContext
        val source = String(Base64.decode(encoded, Base64.DEFAULT), Charsets.UTF_8)
        thread(name = "merfolk-first-render") {
            Thread.sleep(1_000)
            val times = timed(context, source, widthDp) + timed(context, "$source\n%% again", widthDp)
            Log.i(TAG, times.joinToString(" ") { "%.2f".format(Locale.ROOT, it / 1e6) })
            activity.runOnUiThread { activity.finish() }
        }
    }

    // The render runs on this thread, so its CPU time is this thread's (the JIT's own thread is not
    // counted). The drawing is a screenful, as a view's first frame: a whole tall diagram's bitmap at
    // the display's density does not fit an API 24 phone's heap.
    private fun timed(context: Context, source: String, widthDp: Double): List<Long> {
        val metrics = context.resources.displayMetrics
        val screen = createBitmap(metrics.widthPixels, metrics.heightPixels)
        val canvas = Canvas(screen).apply { scale(metrics.density, metrics.density) }
        val wall0 = SystemClock.elapsedRealtimeNanos()
        val cpu0 = Debug.threadCpuTimeNanos()
        val diagram = MermaidDiagram.renderBlocking(context, source, widthDp)
        val wall1 = SystemClock.elapsedRealtimeNanos()
        val cpu1 = Debug.threadCpuTimeNanos()
        diagram.draw(canvas, context)
        val wall2 = SystemClock.elapsedRealtimeNanos()
        val cpu2 = Debug.threadCpuTimeNanos()
        screen.recycle()
        return listOf(wall1 - wall0, cpu1 - cpu0, wall2 - wall1, cpu2 - cpu1)
    }
}
