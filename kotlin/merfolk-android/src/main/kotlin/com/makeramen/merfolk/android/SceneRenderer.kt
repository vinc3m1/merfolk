package com.makeramen.merfolk.android

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathEffect
import android.graphics.RectF
import android.text.TextPaint
import androidx.core.graphics.withScale
import com.makeramen.merfolk.core.ColorRef
import com.makeramen.merfolk.core.DrawOp
import com.makeramen.merfolk.core.MerfolkInternal
import com.makeramen.merfolk.core.Palette
import com.makeramen.merfolk.core.PathCommand
import com.makeramen.merfolk.core.Rgba
import com.makeramen.merfolk.core.Scene
import com.makeramen.merfolk.core.Stroke
import com.makeramen.merfolk.core.TextLine
import com.makeramen.merfolk.core.Tokens

/**
 * Draws a scene on an [android.graphics.Canvas], for both [MermaidView] and the Compose `Mermaid()`
 * (native architecture doc, section 8, "Drawing").
 *
 * The canvas must be in diagram points: the caller scales it by density times any fit-to-width
 * zoom. Text is drawn at the measurer's pixel size, line by line at the measured baselines, and is
 * never re-wrapped. Colours are looked up in the light or dark palette on every draw, so a scheme
 * switch is a repaint; paths are built once per scene and reused.
 *
 * Main thread only (it reuses its paints). One renderer per view.
 */
public class SceneRenderer(private val measurer: StaticLayoutTextMeasurer) {
    private var prepared: PreparedScene? = null
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.MITER
        strokeCap = Paint.Cap.BUTT
        strokeMiter = 4f // SVG's default miter limit
    }
    private val textPaints = HashMap<Long, TextPaint>()

    // Resolved colours for the last two palettes drawn with (light and dark, usually).
    private var paletteA: Palette? = null
    private val colorsA = HashMap<ColorRef, Int>()
    private var paletteB: Palette? = null
    private val colorsB = HashMap<ColorRef, Int>()

    /** Times [draw] ran, for tests. */
    public var drawCount: Int = 0
        private set

    /** Times this renderer built paths for a new scene, for tests. */
    public var prepareCount: Int = 0
        private set

    /** Draws [diagram] with the scene's dark palette when [dark], else its light one. */
    public fun draw(canvas: Canvas, diagram: MermaidDiagram, dark: Boolean) {
        draw(canvas, diagram, if (dark) diagram.scene.dark else diagram.scene.light)
    }

    /**
     * Draws [diagram] with [style]'s colours for the light or [dark] scheme: neo-lite's, with
     * [MermaidStyle.colors] applied. A colour change is a repaint: the scene and its paths are reused.
     */
    public fun draw(canvas: Canvas, diagram: MermaidDiagram, style: MermaidStyle, dark: Boolean) {
        draw(canvas, diagram, style.palette(dark))
    }

    /** Draws [diagram] with [palette]'s colours. */
    @MerfolkInternal
    public fun draw(canvas: Canvas, diagram: MermaidDiagram, palette: Palette) {
        drawCount++
        val scene = diagram.scene
        val p = prepare(scene)
        val colors = colorsFor(palette)
        val density = measurer.density
        for (op in p.ops) {
            when (op) {
                is Prepared.Shape -> {
                    if (op.fill != null) {
                        val c = color(op.fill, palette, colors)
                        if (alpha(c) != 0) {
                            fill.color = c
                            drawShape(canvas, op, fill)
                        }
                    }
                    if (op.stroke != null) {
                        val c = color(op.stroke.color, palette, colors)
                        if (alpha(c) != 0 && op.stroke.width > 0.0) {
                            stroke.color = c
                            stroke.strokeWidth = op.stroke.width.toFloat()
                            stroke.pathEffect = op.dash
                            drawShape(canvas, op, stroke)
                        }
                    }
                }
                is Prepared.Label -> {
                    val c = color(op.text.color, palette, colors)
                    if (alpha(c) == 0) continue
                    val paint = textPaint(op.text.size, op.text.weight)
                    paint.color = c
                    // Draw at the pixel size the measurer used, so advances match the measured widths.
                    canvas.withScale(1f / density, 1f / density) {
                        for (line in op.text.lines) drawLine(this, op.text.text, line, density, paint)
                    }
                }
            }
        }
    }

    /** The colour for the view background: the scene palette's `background` token. */
    public fun backgroundColor(diagram: MermaidDiagram, dark: Boolean): Int =
        backgroundColor(if (dark) diagram.scene.dark else diagram.scene.light)

    /** [style]'s `background` colour for the light or [dark] scheme. */
    public fun backgroundColor(style: MermaidStyle, dark: Boolean): Int = backgroundColor(style.palette(dark))

    /** [palette]'s `background` token. */
    @MerfolkInternal
    public fun backgroundColor(palette: Palette): Int = palette.color(Tokens.BACKGROUND)?.let { argb(it) } ?: 0

    /**
     * Fills a [width] x [height] box at the canvas origin with the background colour. Not
     * `drawColor`: inside Compose the canvas is not clipped to the view, so that would fill the window.
     */
    public fun drawBackground(canvas: Canvas, diagram: MermaidDiagram, dark: Boolean, width: Float, height: Float) {
        drawBackground(canvas, if (dark) diagram.scene.dark else diagram.scene.light, width, height)
    }

    /** As the other [drawBackground], with [style]'s `background` for the light or [dark] scheme. */
    public fun drawBackground(canvas: Canvas, style: MermaidStyle, dark: Boolean, width: Float, height: Float) {
        drawBackground(canvas, style.palette(dark), width, height)
    }

    /** As the other [drawBackground], with [palette]'s `background`. */
    @MerfolkInternal
    public fun drawBackground(canvas: Canvas, palette: Palette, width: Float, height: Float) {
        val c = backgroundColor(palette)
        if (alpha(c) == 0) return
        fill.color = c
        canvas.drawRect(0f, 0f, width, height, fill)
    }

    private fun drawLine(canvas: Canvas, text: String, line: TextLine, density: Float, paint: TextPaint) {
        // Trailing spaces draw nothing and are not in the measured width; draw the same visible run.
        val end = StaticLayoutTextMeasurer.visibleEnd(text, line.start, line.end)
        if (end <= line.start) return
        canvas.drawText(text, line.start, end, (line.x * density).toFloat(), (line.baseline * density).toFloat(), paint)
    }

    private fun drawShape(canvas: Canvas, op: Prepared.Shape, paint: Paint) {
        when (op.kind) {
            Prepared.Shape.PATH -> canvas.drawPath(op.path!!, paint)
            Prepared.Shape.RECT -> if (op.radius > 0f) {
                canvas.drawRoundRect(op.rect, op.radius, op.radius, paint)
            } else {
                canvas.drawRect(op.rect, paint)
            }
            Prepared.Shape.OVAL -> canvas.drawOval(op.rect, paint)
        }
    }

    private fun textPaint(size: Double, weight: Int): TextPaint {
        val key = (size.toBits() * 31) xor weight.toLong()
        return textPaints.getOrPut(key) { measurer.textPaint(size, weight) }
    }

    private fun prepare(scene: Scene): PreparedScene {
        val current = prepared
        if (current != null && current.scene === scene) return current
        prepareCount++
        val ops = ArrayList<Prepared>()
        flatten(scene.ops, ops)
        val p = PreparedScene(scene, ops)
        prepared = p
        return p
    }

    /** The colour cache for [palette], kept for the last two palettes (by identity). */
    private fun colorsFor(palette: Palette): HashMap<ColorRef, Int> {
        if (paletteA === palette) return colorsA
        if (paletteB === palette) return colorsB
        // Replace the older slot: B moves to A, the new palette takes B.
        paletteA = paletteB
        colorsA.clear()
        colorsA.putAll(colorsB)
        paletteB = palette
        colorsB.clear()
        return colorsB
    }

    private fun flatten(ops: List<DrawOp>, out: MutableList<Prepared>) {
        for (op in ops) {
            when (op) {
                is DrawOp.Group -> flatten(op.ops, out)
                is DrawOp.Path -> out.add(Prepared.Shape(Prepared.Shape.PATH, path(op.commands), EMPTY_RECT, 0f, op.fill, op.stroke, dash(op.stroke)))
                is DrawOp.Rect -> {
                    val rect = RectF(op.x.toFloat(), op.y.toFloat(), (op.x + op.width).toFloat(), (op.y + op.height).toFloat())
                    out.add(Prepared.Shape(Prepared.Shape.RECT, null, rect, op.cornerRadius.toFloat(), op.fill, op.stroke, dash(op.stroke)))
                }
                is DrawOp.Ellipse -> {
                    val rect = RectF(
                        (op.centerX - op.radiusX).toFloat(), (op.centerY - op.radiusY).toFloat(),
                        (op.centerX + op.radiusX).toFloat(), (op.centerY + op.radiusY).toFloat(),
                    )
                    out.add(Prepared.Shape(Prepared.Shape.OVAL, null, rect, 0f, op.fill, op.stroke, dash(op.stroke)))
                }
                is DrawOp.Text -> out.add(Prepared.Label(op))
            }
        }
    }

    private sealed class Prepared {
        class Shape(
            val kind: Int,
            val path: Path?,
            val rect: RectF,
            val radius: Float,
            val fill: ColorRef?,
            val stroke: Stroke?,
            val dash: PathEffect?,
        ) : Prepared() {
            companion object {
                const val PATH = 0
                const val RECT = 1
                const val OVAL = 2
            }
        }

        class Label(val text: DrawOp.Text) : Prepared()
    }

    private class PreparedScene(val scene: Scene, val ops: List<Prepared>)

    internal companion object {
        private val EMPTY_RECT = RectF()

        fun path(commands: List<PathCommand>): Path {
            val path = Path()
            for (c in commands) {
                when (c) {
                    is PathCommand.MoveTo -> path.moveTo(c.x.toFloat(), c.y.toFloat())
                    is PathCommand.LineTo -> path.lineTo(c.x.toFloat(), c.y.toFloat())
                    is PathCommand.CubicTo ->
                        path.cubicTo(c.x1.toFloat(), c.y1.toFloat(), c.x2.toFloat(), c.y2.toFloat(), c.x.toFloat(), c.y.toFloat())
                    PathCommand.Close -> path.close()
                }
            }
            return path
        }

        fun dash(stroke: Stroke?): PathEffect? {
            if (stroke == null || stroke.dash.isEmpty()) return null
            // DashPathEffect wants an even count; SVG repeats an odd list twice.
            val list = if (stroke.dash.size % 2 == 0) stroke.dash else stroke.dash + stroke.dash
            return DashPathEffect(FloatArray(list.size) { list[it].toFloat() }, 0f)
        }

        fun color(ref: ColorRef, palette: Palette, cache: HashMap<ColorRef, Int>): Int =
            cache.getOrPut(ref) {
                when (ref) {
                    is ColorRef.Literal -> argb(ref.color)
                    is ColorRef.Token -> palette.color(ref.name)?.let { argb(it) } ?: 0
                }
            }

        /** Packs an sRGB colour as Android's ARGB int. */
        fun argb(c: Rgba): Int = (c.alpha shl 24) or (c.red shl 16) or (c.green shl 8) or c.blue

        fun alpha(color: Int): Int = (color ushr 24) and 0xff
    }
}
