package com.makeramen.merfolk.demo

import com.makeramen.merfolk.android.MermaidAdaptation
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.makeramen.merfolk.android.MermaidFit
import com.makeramen.merfolk.android.MermaidState
import com.makeramen.merfolk.android.MermaidView
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

// Before and after screenshots of pan and zoom, for a person to look at. Skipped unless asked for:
//   ./gradlew :demo:connectedDebugAndroidTest \
//     -Pandroid.testInstrumentationRunnerArguments.class=com.makeramen.merfolk.demo.ZoomScreenshots \
//     -Pandroid.testInstrumentationRunnerArguments.merfolkShots=true
//   adb pull /data/local/tmp/merfolk-shots
@RunWith(AndroidJUnit4::class)
class ZoomScreenshots {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val touch = Touch(instrumentation)
    private val dir = File(instrumentation.targetContext.getExternalFilesDir(null), "shots")

    private fun requested(): Boolean = InstrumentationRegistry.getArguments().getString("merfolkShots") == "true"

    private fun shot(name: String) {
        Thread.sleep(700)
        dir.mkdirs()
        val bitmap = instrumentation.uiAutomation.takeScreenshot() ?: return
        val file = File(dir, "$name.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        // The test run uninstalls the app and its files: keep a copy where adb can pull it.
        shell("mkdir -p $OUT")
        shell("cp ${file.absolutePath} $OUT/")
        Log.i("merfolk-shots", "wrote $OUT/$name.png")
    }

    private fun shell(command: String) {
        instrumentation.uiAutomation.executeShellCommand(command).use { pfd ->
            android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes() }
        }
    }

    private fun waitFor(timeoutMs: Long = 15_000, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < end) {
            var ok = false
            instrumentation.runOnMainSync { ok = condition() }
            if (ok) return
            Thread.sleep(50)
        }
    }

    private fun screenCentre(v: View): FloatArray {
        val r = FloatArray(2)
        instrumentation.runOnMainSync {
            val p = IntArray(2).also { v.getLocationOnScreen(it) }
            r[0] = p[0] + v.width / 2f
            r[1] = p[1] + v.height / 2f
        }
        return r
    }

    private fun mainScreen(variant: Variant, fit: MermaidFit, prefix: String) {
        val intent = Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_VARIANT, variant.name)
            .putExtra(MainActivity.EXTRA_DARK, false)
            .putExtra(MainActivity.EXTRA_FIT, fit.name)
            .putExtra(MainActivity.EXTRA_ONLY, "lr")
            .putExtra(MainActivity.EXTRA_ADAPTATION, MermaidAdaptation.AS_AUTHORED.name)
        ActivityScenario.launch<MainActivity>(intent).use { s ->
            Thread.sleep(2_000)
            shot("$prefix-1-initial")
            if (fit == MermaidFit.WIDTH || variant == Variant.Compose) return
            var view: View? = null
            s.onActivity { a ->
                view = if (variant == Variant.View) a.window.decorView.findViewWithTag(MainActivity.viewTag("lr")) else a.window.decorView
            }
            val c = if (variant == Variant.View) screenCentre(view!!) else floatArrayOf(540f, 1000f)
            if (variant == Variant.View) {
                val v = view as MermaidView
                waitFor { v.state is MermaidState.Ready }
                val h = v.height
                c[1] = screenCentre(v)[1]
                Log.i("merfolk-shots", "lr view height $h")
            }
            touch.swipe(c[0] + 350f, c[1], c[0] - 350f, c[1], hold = true)
            shot("$prefix-2-panned")
            touch.pinch(c[0], c[1], 480f, 940f)
            shot("$prefix-3-pinched")
            touch.doubleTap(c[0], c[1])
            shot("$prefix-4-double-tap-to-whole")
            Thread.sleep(400)
            touch.doubleTap(c[0], c[1])
            shot("$prefix-5-double-tap-to-readable")
        }
    }

    @Test
    fun mainScreenShots() {
        assumeTrue(requested())
        mainScreen(Variant.View, MermaidFit.WIDTH, "view-before-fit-width")
        mainScreen(Variant.View, MermaidFit.READABLE, "view-after-readable")
        mainScreen(Variant.Compose, MermaidFit.WIDTH, "compose-before-fit-width")
        mainScreen(Variant.Compose, MermaidFit.READABLE, "compose-after-readable")
    }

    @Test
    fun listShots() {
        assumeTrue(requested())
        for (kind in ListActivity.Kind.entries) {
            ActivityScenario.launch<ListActivity>(ListActivity.intent(ApplicationProvider.getApplicationContext(), kind, MermaidAdaptation.AS_AUTHORED)).use { s ->
                Thread.sleep(2_500)
                touch.swipe(540f, 1900f, 540f, 1300f, hold = true)
                shot("list-${kind.name}-1-scrolled")
                var row: View? = null
                if (kind == ListActivity.Kind.RecyclerView) {
                    s.onActivity { a -> row = a.recycler?.findViewWithTag<View>(ListActivity.rowTag("row2")) }
                }
                val c = row?.let { screenCentre(it) } ?: floatArrayOf(540f, 1560f) // row 2 after the scroll above
                touch.swipe(c[0] + 300f, c[1], c[0] - 300f, c[1], hold = true)
                touch.pinch(c[0], c[1], 480f, 900f)
                shot("list-${kind.name}-2-row-panned-and-zoomed")
                touch.swipe(540f, 2200f, 540f, 600f, durationMs = 120, steps = 8)
                Thread.sleep(800)
                shot("list-${kind.name}-3-flung")
                s.onActivity { a -> (a.recycler as RecyclerView?)?.scrollToPosition(0) }
            }
        }
    }

    private companion object {
        const val OUT = "/data/local/tmp/merfolk-shots"
    }
}
