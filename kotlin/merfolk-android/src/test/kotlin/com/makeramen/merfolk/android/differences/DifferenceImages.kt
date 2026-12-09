package com.makeramen.merfolk.android.differences

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import com.makeramen.merfolk.android.draw
import com.makeramen.merfolk.android.render
import com.makeramen.merfolk.core.MermaidColorScheme
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidStyle
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Properties
import kotlin.math.ceil

/**
 * merfolk's side of docs/differences-from-mermaid.md (tools/differences/README.md): each source in
 * tools/differences/cases/ rendered by `MermaidDiagram.render` (the real core, measured with
 * StaticLayout) and drawn by the real renderer on Robolectric's native canvas, light, at 2 pixels a
 * point (Mermaid's side is drawn at device scale factor 2), on white with a 16-point margin, written
 * to `<case>-merfolk.png`. Laid out as authored, or at the width `cases.properties` gives a case.
 *
 * Not a test: it runs only from `./gradlew :merfolk-android:differenceImages`, which passes the
 * folders, and is skipped anywhere else.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class DifferenceImages {
    @Test
    fun drawEveryCase() {
        val cases = System.getProperty("merfolk.differencesCases")
        val out = System.getProperty("merfolk.differencesOut")
        assumeTrue("run from ./gradlew :merfolk-android:differenceImages", cases != null && out != null)
        val dir = File(cases!!)
        val outDir = File(out!!).apply { mkdirs() }
        val settings = Properties().apply { File(dir.parentFile, "cases.properties").reader().use { load(it) } }
        val only = System.getProperty("merfolk.differencesOnly").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        RuntimeEnvironment.setQualifiers("w1600dp-h1200dp-notnight-xhdpi")
        val context = Robolectric.buildActivity(Activity::class.java).setup().get()
        val style = MermaidStyle(colorScheme = MermaidColorScheme.LIGHT)
        val files = dir.listFiles { f -> f.name.endsWith(".mmd") }!!.sortedBy { it.name }
        for (file in files) {
            val name = file.name.removeSuffix(".mmd")
            if (only.isNotEmpty() && name !in only) continue
            val width = settings.getProperty("$name.width")?.toDouble() ?: Double.POSITIVE_INFINITY
            val diagram = runBlocking { MermaidDiagram.render(context, file.readText(), width, style) }
            val bitmap = Bitmap.createBitmap(
                ceil((diagram.width + 2 * MARGIN) * SCALE).toInt(),
                ceil((diagram.height + 2 * MARGIN) * SCALE).toInt(),
                Bitmap.Config.ARGB_8888,
            )
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            canvas.scale(SCALE, SCALE)
            canvas.translate(MARGIN.toFloat(), MARGIN.toFloat())
            diagram.draw(canvas, context, style, dark = false)
            File(outDir, "$name-merfolk.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val notes = diagram.diagnostics.joinToString("; ") { "${it.code} ${it.message}" }
            println("$name-merfolk.png ${diagram.width} x ${diagram.height}${if (notes.isEmpty()) "" else " ($notes)"}")
        }
    }

    private companion object {
        const val SCALE = 2f
        const val MARGIN = 16.0
    }
}
