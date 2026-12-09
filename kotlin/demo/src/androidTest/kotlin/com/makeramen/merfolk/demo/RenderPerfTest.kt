@file:OptIn(MerfolkInternal::class)

package com.makeramen.merfolk.demo

import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.makeramen.merfolk.android.MermaidRendering
import com.makeramen.merfolk.android.MermaidStream
import com.makeramen.merfolk.android.SceneRenderer
import com.makeramen.merfolk.android.StaticLayoutTextMeasurer
import com.makeramen.merfolk.core.Merfolk
import com.makeramen.merfolk.core.MerfolkInternal
import com.makeramen.merfolk.core.MerfolkPreview
import com.makeramen.merfolk.core.MermaidState
import com.makeramen.merfolk.core.MermaidStyle
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

// Render time per demo diagram on the device, recorded (logcat tag merfolk-perf), not gated.
@RunWith(AndroidJUnit4::class)
@OptIn(MerfolkInternal::class, MerfolkPreview::class)
class RenderPerfTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun median(values: List<Long>): Double = values.sorted()[values.size / 2] / 1e6

    @Test
    fun recordRenderTimes() {
        val measurer = StaticLayoutTextMeasurer.create(context)
        val merfolk = Merfolk()
        val style = MermaidStyle()
        val runs = 30
        // Every family's samples, as the gallery shows them.
        val samples = Samples.all + Samples.sequence + Samples.states + Samples.wide + Samples.classes + Samples.er + Samples.pie +
            Samples.gantt + Samples.mindmapsAndTimelines + Samples.git + Samples.charts + Samples.sankey + Samples.blocks +
            Samples.boards + Samples.c4 + Samples.info + Samples.ishikawa + Samples.eventModeling + Samples.treemaps
        for (sample in samples) {
            val parse = ArrayList<Long>()
            val scene = ArrayList<Long>()
            val full = ArrayList<Long>()
            val draw = ArrayList<Long>()
            var lastState: MermaidState = MermaidState.Placeholder()
            repeat(runs + 5) { i ->
                val t0 = System.nanoTime()
                val parsed = merfolk.parse(sample.source)
                val t1 = System.nanoTime()
                val result = merfolk.scene(parsed.model!!, measurer)
                val t2 = System.nanoTime()
                assertTrue(result.scene != null)
                // The whole view step, off the main thread; a comment makes each source a cache miss.
                val t3 = System.nanoTime()
                lastState = runBlocking {
                    val request = MermaidStream().update(sample.source + "\n%% run $i", true)!!
                    MermaidRendering.render(request, measurer, style, MermaidState.Placeholder())
                }
                val t4 = System.nanoTime()
                val diagram = (lastState as MermaidState.Ready).diagram
                val bitmap = Bitmap.createBitmap((diagram.width * measurer.density).toInt() + 1, (diagram.height * measurer.density).toInt() + 1, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                canvas.scale(measurer.density, measurer.density)
                val renderer = SceneRenderer(measurer)
                val t5 = System.nanoTime()
                renderer.draw(canvas, diagram, false)
                val t6 = System.nanoTime()
                bitmap.recycle()
                if (i >= 5) {
                    parse.add(t1 - t0)
                    scene.add(t2 - t1)
                    full.add(t4 - t3)
                    draw.add(t6 - t5)
                }
            }
            val d = (lastState as MermaidState.Ready).diagram
            Log.i(
                "merfolk-perf",
                "%s: %d elements, %.0fx%.0f dp | median ms: parse %.3f, measure+layout+scene %.3f, full render %.3f, first software draw %.3f"
                    .format(sample.id, d.elements.size, d.width, d.height, median(parse), median(scene), median(full), median(draw)),
            )
        }
    }
}
