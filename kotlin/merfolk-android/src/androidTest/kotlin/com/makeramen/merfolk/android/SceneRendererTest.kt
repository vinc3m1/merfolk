package com.makeramen.merfolk.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.makeramen.merfolk.core.AdaptationReport
import com.makeramen.merfolk.core.Box
import com.makeramen.merfolk.core.ColorRef
import com.makeramen.merfolk.core.DrawOp
import com.makeramen.merfolk.core.FlowchartModel
import com.makeramen.merfolk.core.FontRole
import com.makeramen.merfolk.core.Merfolk
import com.makeramen.merfolk.core.MermaidColor
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidElementKind
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.MermaidToken
import com.makeramen.merfolk.core.Planner
import com.makeramen.merfolk.core.Scene
import com.makeramen.merfolk.core.SceneBuilder
import com.makeramen.merfolk.core.TextDirection
import com.makeramen.merfolk.core.TextLine
import com.makeramen.merfolk.core.TextRequest
import com.makeramen.merfolk.core.TextSpan
import com.makeramen.merfolk.core.TextStyle
import com.makeramen.merfolk.core.Theme
import com.makeramen.merfolk.core.Tokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

// Draws a real scene into a bitmap and reads pixels back: fills, outline, shadow and palettes.
@RunWith(AndroidJUnit4::class)
class SceneRendererTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val measurer = StaticLayoutTextMeasurer.create(context)
    private val style = MermaidStyle()

    private fun diagram(source: String): MermaidDiagram {
        val result = RenderPipeline.renderComplete(source, measurer, style)
        return (result as RenderResult.Ready).diagram
    }

    /** Draws at [scale] px per point (1 by default, so pixel coordinates are diagram points). */
    private fun draw(d: MermaidDiagram, dark: Boolean, renderer: SceneRenderer = SceneRenderer(measurer), scale: Int = 1): Bitmap {
        val w = d.width.toInt() + 1
        val h = d.height.toInt() + 1
        val bitmap = Bitmap.createBitmap(w * scale, h * scale, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(scale.toFloat(), scale.toFloat())
        renderer.drawBackground(canvas, d, dark, w.toFloat(), h.toFloat())
        renderer.draw(canvas, d, dark)
        return bitmap
    }

    private fun near(expected: Int, actual: Int, tolerance: Int = 6) {
        val ok = Math.abs(Color.red(expected) - Color.red(actual)) <= tolerance &&
            Math.abs(Color.green(expected) - Color.green(actual)) <= tolerance &&
            Math.abs(Color.blue(expected) - Color.blue(actual)) <= tolerance
        assertTrue("expected #%06x, got #%06x".format(expected and 0xffffff, actual and 0xffffff), ok)
    }

    @Test
    fun nodeFillOutlineAndShadowUseThePalette() {
        // A wide label keeps the label text away from the sampled pixels.
        val d = diagram("flowchart TD\n  A[x]\n")
        val a = d.elements.single()
        for (dark in listOf(false, true)) {
            val bitmap = draw(d, dark)
            val palette = if (dark) Theme.NEO_LITE.dark else Theme.NEO_LITE.light
            fun token(name: String) = SceneRenderer.argb(palette.color(name)!!)
            val left = a.bounds.left.toInt()
            val top = a.bounds.top.toInt()
            val right = (a.bounds.left + a.bounds.width).toInt()
            val bottom = (a.bounds.top + a.bounds.height).toInt()
            // Inside, away from the label: the node fill.
            near(token("mainBkg"), bitmap.getPixel(left + 6, top + 6))
            // On the outline (2 pt wide, centred on the edge).
            near(token("nodeBorder"), bitmap.getPixel(left + 10, top))
            // Below the bottom edge, inside the 4,4 shadow: shadow over the background.
            val shadow = palette.color("shadowColor")!!
            val bg = palette.color("background")!!
            val alpha = shadow.alpha / 255.0
            val blended = Color.rgb(
                (shadow.red * alpha + bg.red * (1 - alpha)).toInt(),
                (shadow.green * alpha + bg.green * (1 - alpha)).toInt(),
                (shadow.blue * alpha + bg.blue * (1 - alpha)).toInt(),
            )
            near(blended, bitmap.getPixel(left + 20, bottom + 3), 3)
            // Past the shadow: the background.
            near(token("background"), bitmap.getPixel(right + 6, bottom + 6), 1)
        }
    }

    // The mark tests draw at 4 px per point and sample at diagram points × 4, the same cases and
    // points as SceneRendererTests.swift.

    /** The pixel at diagram point ([x], [y]) of a bitmap drawn at 4 px per point. */
    private fun at4(bitmap: Bitmap, x: Double, y: Double): Int = bitmap.getPixel((x * 4).toInt(), (y * 4).toInt())

    private fun far(expected: Int, actual: Int, distance: Int = 100) {
        val d = maxOf(
            Math.abs(Color.red(expected) - Color.red(actual)),
            Math.abs(Color.green(expected) - Color.green(actual)),
            Math.abs(Color.blue(expected) - Color.blue(actual)),
        )
        assertTrue("expected far from #%06x, got #%06x".format(expected and 0xffffff, actual and 0xffffff), d > distance)
    }

    @Test
    fun circleAndCrossEnds() {
        val d = diagram("flowchart TD\n  A[x] o--o B[y]\n  C[x] x--x D[y]\n")
        val a = d.elements.single { it.id == "node:A" }
        val nodeD = d.elements.single { it.id == "node:D" }
        val bitmap = draw(d, false, scale = 4)
        val line = SceneRenderer.argb(Theme.NEO_LITE.light.color("lineColor")!!)
        // The filled circle at A's end (centre 9.8 out, radius 7) is wider than the line.
        val ax = a.bounds.left + a.bounds.width / 2
        near(line, at4(bitmap, ax + 4, a.bounds.top + a.bounds.height + 9.8), 60)
        // The cross at D's end (centre 8.16 out): its strokes meet at the centre and reach 5.2 to each side.
        val dx = nodeD.bounds.left + nodeD.bounds.width / 2
        val crossY = nodeD.bounds.top - 8.16
        near(line, at4(bitmap, dx, crossY), 60)
        near(line, at4(bitmap, dx + 4, crossY - 4), 80)
    }

    @Test
    fun startAndEndArrowheadsPointIntoTheirNodes() {
        val d = diagram("flowchart TD\n  A[x] <--> B[y]\n")
        val a = d.elements.single { it.id == "node:A" }
        val b = d.elements.single { it.id == "node:B" }
        val bitmap = draw(d, false, scale = 4)
        val line = SceneRenderer.argb(Theme.NEO_LITE.light.color("lineColor")!!)
        // The start arrowhead (11.5 long, 14 wide) has its tip on A and its base 11.5 out: 7.7 out it
        // is 9.4 wide, so 3 to the side of the line is inside it; 2 out it is 2.4 wide, so 3 to the
        // side is outside it (on A's shadow). Pointing the other way, both would be inside.
        val ax = a.bounds.left + a.bounds.width / 2
        val aBottom = a.bounds.top + a.bounds.height
        near(line, at4(bitmap, ax + 3, aBottom + 7.7), 80)
        far(line, at4(bitmap, ax + 3, aBottom + 2))
        // The end arrowhead (10.5 long, 12.8 wide), tip on B: inside 7.7 out, outside 1.5 out.
        val bx = b.bounds.left + b.bounds.width / 2
        near(line, at4(bitmap, bx + 3, b.bounds.top - 7.7), 80)
        far(line, at4(bitmap, bx + 3, b.bounds.top - 1.5))
    }

    @Test
    fun anInvisibleLinkDrawsNothingAlongItsRoute() {
        val model = Merfolk().parse("flowchart TD\n  A[x] ~~~ B[y]\n").model as FlowchartModel
        val planned = Planner(Theme.NEO_LITE).run(model, measurer).planned!!
        val d = MermaidDiagram(SceneBuilder.build(planned, Theme.NEO_LITE), emptyList())
        val bitmap = draw(d, false)
        val background = SceneRenderer.argb(Theme.NEO_LITE.light.color("background")!!)
        // Points along the laid-out route, clear of the nodes' shadows at its ends.
        val route = planned.layout.edges[0].points
        assertTrue(route.size >= 2)
        var length = 0.0
        for (k in 1 until route.size) length += Math.hypot(route[k].x - route[k - 1].x, route[k].y - route[k - 1].y)
        for (f in listOf(0.3, 0.4, 0.5, 0.6, 0.7)) {
            // The point a share f of the way along the route.
            var left = length * f
            var k = 1
            while (k < route.size - 1 && left > Math.hypot(route[k].x - route[k - 1].x, route[k].y - route[k - 1].y)) {
                left -= Math.hypot(route[k].x - route[k - 1].x, route[k].y - route[k - 1].y)
                k++
            }
            val p = route[k - 1]
            val q = route[k]
            val seg = Math.hypot(q.x - p.x, q.y - p.y)
            val t = if (seg > 0.0) minOf(1.0, left / seg) else 0.0
            near(background, bitmap.getPixel((p.x + (q.x - p.x) * t).toInt(), (p.y + (q.y - p.y) * t).toInt()), 1)
        }
    }

    @Test
    fun aSchemeSwitchReusesThePreparedPaths() {
        // The render prepared the paths and text layouts with the scene, off the main thread: the
        // renderer never builds them.
        val d = diagram("flowchart LR\n  A --> B\n  B -.-> C\n")
        assertNotNull(d.prepared)
        val renderer = SceneRenderer(measurer)
        draw(d, false, renderer)
        draw(d, true, renderer)
        draw(d, false, renderer)
        assertEquals(0, renderer.prepareCount)
        assertEquals(3, renderer.drawCount)
        // A diagram that came without them is prepared once, on its first draw.
        val bare = diagram("flowchart LR\n  A --> B\n  B -.-> C\n%% bare\n").also { it.prepared = null }
        draw(bare, false, renderer)
        draw(bare, true, renderer)
        assertEquals(1, renderer.prepareCount)
    }

    @Test
    fun labelTextIsDrawnInsideTheNode() {
        val d = diagram("flowchart TD\n  A[WWWWWWWW]\n")
        val a = d.elements.single()
        val bitmap = draw(d, false)
        val text = SceneRenderer.argb(Theme.NEO_LITE.light.color("nodeTextColor")!!)
        var dark = 0
        val cy = (a.bounds.top + a.bounds.height / 2).toInt()
        for (x in (a.bounds.left + 20).toInt() until (a.bounds.left + a.bounds.width - 20).toInt()) {
            for (y in cy - 6..cy + 6) {
                val p = bitmap.getPixel(x, y)
                if (Color.red(p) < 128 && Color.alpha(p) > 0) dark++
            }
        }
        assertTrue("text pixels near the centre: $dark", dark > 50)
        near(text, text)
    }

    @Test
    fun hostColoursAreDrawnWithoutPreparingTheSceneAgain() {
        val d = diagram("flowchart TD\n  A[x]\n")
        val a = d.elements.single()
        val renderer = SceneRenderer(measurer)
        val red = Color.rgb(0xd0, 0x20, 0x20)
        val blue = Color.rgb(0x20, 0x40, 0xd0)
        val styled = MermaidStyle(colors = mapOf(MermaidToken.MAIN_BKG to MermaidColor(red, blue)))
        for (dark in listOf(false, true, false)) {
            val bitmap = Bitmap.createBitmap(d.width.toInt() + 1, d.height.toInt() + 1, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            renderer.drawBackground(canvas, styled, dark, bitmap.width.toFloat(), bitmap.height.toFloat())
            renderer.draw(canvas, d, styled, dark)
            near(if (dark) blue else red, bitmap.getPixel(a.bounds.left.toInt() + 6, a.bounds.top.toInt() + 6))
            // The outline keeps neo-lite's colour.
            val border = SceneRenderer.argb((if (dark) Theme.NEO_LITE.dark else Theme.NEO_LITE.light).color("nodeBorder")!!)
            near(border, bitmap.getPixel(a.bounds.left.toInt() + 10, a.bounds.top.toInt()))
        }
        // Default colours again: still the same prepared scene, the one the render made.
        draw(d, false, renderer)
        assertEquals(0, renderer.prepareCount)
    }

    /** One text op measured by the platform measurer, its box at (10, 10), in nodeTextColor. */
    private fun textDiagram(request: TextRequest): Pair<MermaidDiagram, Box> {
        val m = measurer.measure(listOf(request))[0]
        val box = Box(10.0, 10.0, m.width, m.height)
        val lines = m.lines.map { TextLine(it.start, it.end, box.x + (box.width - it.width) / 2.0, box.y + it.baseline, it.width, it.rtl) }
        val op = DrawOp.Text(
            request.text, request.size, request.weight, ColorRef.Token(Tokens.NODE_TEXT_COLOR), box, lines, request.spans, request.direction,
        )
        val scene = Scene(
            m.width + 20.0, m.height + 20.0, Theme.NEO_LITE.light, Theme.NEO_LITE.dark,
            listOf(DrawOp.Group("node:A", listOf(op))), emptyList(), AdaptationReport(emptyList(), false),
        )
        return MermaidDiagram(scene, emptyList()) to box
    }

    /** Draws at the measurer's density, so text is drawn at its real pixel size; no background. */
    private fun drawDense(d: MermaidDiagram, dark: Boolean = false): Bitmap {
        val density = measurer.density
        val bitmap = Bitmap.createBitmap((d.width * density).toInt() + 1, (d.height * density).toInt() + 1, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(density, density)
        SceneRenderer(measurer).draw(canvas, d, dark)
        return bitmap
    }

    /** The ink's left and right edge in points, and how many pixels have ink. */
    private class Ink(val left: Double, val right: Double, val count: Int)

    private fun ink(bitmap: Bitmap): Ink {
        var left = Int.MAX_VALUE
        var right = -1
        var count = 0
        for (y in 0 until bitmap.height) {
            for (x in 0 until bitmap.width) {
                if (Color.alpha(bitmap.getPixel(x, y)) > 96) {
                    count++
                    if (x < left) left = x
                    if (x > right) right = x
                }
            }
        }
        val density = measurer.density.toDouble()
        return Ink(left / density, (right + 1) / density, count)
    }

    @Test
    fun styledAndRightToLeftLinesDrawAtTheirMeasuredPositions() {
        val bold = TextStyle(700)
        val code = TextStyle(400, false, FontRole.MONOSPACE)
        val requests = listOf(
            TextRequest("Hello world", 14.0),
            TextRequest("Bold and code", 14.0, spans = listOf(TextSpan(0, 4, bold), TextSpan(9, 13, code))),
            TextRequest("שלום עולם", 14.0),
            TextRequest("שלום abc", 14.0),
            TextRequest("abc def", 14.0, direction = TextDirection.RTL),
            TextRequest("مرحبا بالعالم", 14.0, weight = 700),
        )
        for (request in requests) {
            val (d, box) = textDiagram(request)
            val ink = ink(drawDense(d))
            val where = "${request.text}: ink ${ink.left}..${ink.right}, box ${box.x}..${box.x + box.width}"
            assertTrue(where, ink.count > 30)
            // Glyphs may overhang their advance by a little; a line drawn from the wrong edge would be off by its width.
            assertTrue(where, ink.left >= box.x - 2.0 && ink.right <= box.x + box.width + 2.0)
            assertTrue(where, ink.right - ink.left >= box.width * 0.8)
        }
    }

    /** Ink per pixel column from [from] to [to] points, all rows summed. */
    private fun columns(d: MermaidDiagram, from: Double, to: Double): IntArray {
        val bitmap = drawDense(d)
        val density = measurer.density.toDouble()
        val start = (from * density).toInt()
        val end = (to * density).toInt()
        return IntArray(end - start) { i ->
            val x = start + i
            var n = 0
            if (x < bitmap.width) for (y in 0 until bitmap.height) if (Color.alpha(bitmap.getPixel(x, y)) > 96) n++
            n
        }
    }

    private fun difference(a: IntArray, b: IntArray): Int = a.indices.sumOf { if (it < b.size) Math.abs(a[it] - b[it]) else a[it] }

    @Test
    fun aRightToLeftLineDrawsItsRunsInVisualOrder() {
        // In a right-to-left paragraph "abc" after the Hebrew word is drawn on the left, where "abc"
        // alone would be; forced left to right, the Hebrew is there instead.
        val latin = measurer.measure(listOf(TextRequest("abc", 20.0)))[0].width
        val alone = columns(textDiagram(TextRequest("abc", 20.0)).first, 10.0, 10.0 + latin)
        val rtl = columns(textDiagram(TextRequest("שלום abc", 20.0)).first, 10.0, 10.0 + latin)
        val ltr = columns(textDiagram(TextRequest("שלום abc", 20.0, direction = TextDirection.LTR)).first, 10.0, 10.0 + latin)
        assertTrue(measurer.measure(listOf(TextRequest("שלום abc", 20.0)))[0].lines[0].rtl)
        assertTrue("rtl ${difference(rtl, alone)}, ltr ${difference(ltr, alone)}", difference(rtl, alone) * 4 < difference(ltr, alone))
    }

    @Test
    fun aWrappedLeftToRightLineThatStartsRightToLeftKeepsItsOrder() {
        // The second line, "שלום xyz", is in a left-to-right paragraph: drawn on its own it would be
        // right to left, with its words swapped. It must draw as the forced left-to-right label does.
        val wide = measurer.measure(listOf(TextRequest("abcdefghij", 20.0)))[0].width + 2.0
        val auto = TextRequest("abcdefghij שלום xyz", 20.0, wide)
        val ltr = TextRequest("abcdefghij שלום xyz", 20.0, wide, direction = TextDirection.LTR)
        val lines = measurer.measure(listOf(auto))[0].lines
        assertEquals(2, lines.size)
        assertEquals(11, lines[1].start)
        assertTrue(lines.none { it.rtl })
        assertEquals(lines, measurer.measure(listOf(ltr))[0].lines)
        assertTrue(SceneRenderer.hasBidi(auto.text))
        assertFalse(SceneRenderer.hasBidi("abcdefghij klmn xyz 123 ١٢٣"))
        val autoInk = columns(textDiagram(auto).first, 0.0, wide + 20.0)
        val ltrInk = columns(textDiagram(ltr).first, 0.0, wide + 20.0)
        assertEquals(0, difference(autoInk, ltrInk))
    }

    @Test
    fun outOfRangeWeightsMeasureAndDraw() {
        for (weight in listOf(0, -5, 5000)) {
            val request = TextRequest("Weights", 14.0, weight = weight, spans = listOf(TextSpan(0, 3, TextStyle(weight, true))))
            assertTrue(measurer.measure(listOf(request))[0].width > 0.0)
            assertTrue(ink(drawDense(textDiagram(request).first)).count > 30)
        }
    }

    @Test
    fun boldSpansDrawMoreInk() {
        val plain = ink(drawDense(textDiagram(TextRequest("Bold and more", 14.0)).first)).count
        val bold = ink(drawDense(textDiagram(TextRequest("Bold and more", 14.0, spans = listOf(TextSpan(0, 13, TextStyle(800))))).first)).count
        assertTrue("$bold > $plain", bold > plain * 1.15)
    }

    @Test
    fun styledTextTakesThePaletteColour() {
        val (d, _) = textDiagram(TextRequest("WWW", 20.0, spans = listOf(TextSpan(0, 3, TextStyle(700)))))
        for (dark in listOf(false, true)) {
            val bitmap = drawDense(d, dark)
            val palette = if (dark) Theme.NEO_LITE.dark else Theme.NEO_LITE.light
            val expected = SceneRenderer.argb(palette.color(Tokens.NODE_TEXT_COLOR)!!)
            var found = false
            for (y in 0 until bitmap.height) {
                for (x in 0 until bitmap.width) {
                    val p = bitmap.getPixel(x, y)
                    if (Color.alpha(p) == 255) {
                        near(expected, p, 2)
                        found = true
                    }
                }
            }
            assertTrue("a fully covered pixel", found)
        }
    }

    @Test
    fun aStyledSceneEndToEnd() {
        // A Markdown label's spans and a classDef's literal colours, measured by the platform, built into a
        // scene and drawn.
        val source = "flowchart TD\n  A[\"`**Bold** and _code_`\"] --> B[שלום עולם]\n  C[Hot]\n" +
            "  classDef hot fill:#ff0000,color:#ffffff\n  class C hot"
        val model = Merfolk().parse(source).model as FlowchartModel
        val planned = Planner(Theme.NEO_LITE).run(model, measurer).planned!!
        assertFalse(planned.report.measurerFallback)
        val scene = SceneBuilder.build(planned, Theme.NEO_LITE)
        val d = MermaidDiagram(scene, emptyList())
        for (dark in listOf(false, true)) {
            val bitmap = draw(d, dark)
            val texts = scene.ops.flatMap { (it as DrawOp.Group).ops }.filterIsInstance<DrawOp.Text>().associateBy { it.text }
            assertEquals(2, texts.getValue("Bold and code").spans.size)
            assertTrue(texts.getValue("שלום עולם").lines.all { it.rtl })
            for (element in d.elements) {
                if (element.kind != MermaidElementKind.NODE) continue
                var text = 0
                var red = 0
                for (x in element.bounds.left.toInt() + 4 until (element.bounds.left + element.bounds.width).toInt() - 4) {
                    for (y in element.bounds.top.toInt() + 4 until (element.bounds.top + element.bounds.height).toInt() - 4) {
                        val p = bitmap.getPixel(x, y)
                        if (Color.red(p) > 200 && Color.green(p) < 60 && Color.blue(p) < 60) red++
                        if (element.id == "node:C") {
                            if (Color.green(p) > 128) text++
                        } else if (dark == (Color.red(p) > 128)) {
                            text++
                        }
                    }
                }
                assertTrue("${element.id}: $text text pixels", text > 20)
                // The classDef's fill is the same literal red in both schemes; the other nodes have none.
                if (element.id == "node:C") assertTrue("node:C: $red red pixels", red > 200) else assertEquals(0, red)
            }
        }
    }
}
