package com.makeramen.merfolk.android

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathEffect
import android.graphics.RectF
import android.graphics.Shader
import android.text.SpannableStringBuilder
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.graphics.withScale
import androidx.core.graphics.withTranslation
import com.makeramen.merfolk.core.ColorRef
import com.makeramen.merfolk.core.DrawOp
import com.makeramen.merfolk.core.MerfolkInternal
import com.makeramen.merfolk.core.Palette
import com.makeramen.merfolk.core.PathCommand
import com.makeramen.merfolk.core.Rgba
import com.makeramen.merfolk.core.Scene
import com.makeramen.merfolk.core.Stroke
import com.makeramen.merfolk.core.TextDirection
import com.makeramen.merfolk.core.TextLine
import com.makeramen.merfolk.core.Tokens

/**
 * Draws a scene on an [android.graphics.Canvas], for both [MermaidView] and the Compose `Mermaid()`
 * (native architecture doc, section 8, "Drawing").
 *
 * The canvas must be in diagram points: the caller scales it by density times any fit-to-width
 * zoom. Text is drawn at the measurer's pixel size, line by line at the measured baselines, and is
 * never re-wrapped. Plain left-to-right labels are drawn with `drawText`. A label with styled spans,
 * a direction, a right-to-left line or any right-to-left or explicit bidi character draws each line
 * as a one-line [StaticLayout] of the measurer's styled text, in the line's measured direction, with
 * its left edge at the line's `x`. (`drawText` would take a direction from the line's own text, so a
 * wrapped left-to-right line that starts with a Hebrew word would come out reordered.) Colours are
 * looked up in the light or dark palette on every draw, so a scheme switch is a repaint; paths are
 * built once per scene and reused.
 *
 * Main thread only (it reuses its paints). One renderer per view. Hosts draw a diagram with
 * [MermaidDiagram.draw] instead.
 *
 * Internal tier (`@MerfolkInternal`): for merfolk's own views and tests; it changes without notice.
 */
@MerfolkInternal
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
        draw(canvas, diagram, style.palette(dark, diagram))
    }

    /** Draws [diagram] with [palette]'s colours. */
    @MerfolkInternal
    public fun draw(canvas: Canvas, diagram: MermaidDiagram, palette: Palette) {
        drawCount++
        val scene = diagram.scene
        val p = prepare(scene)
        drawPrepared(canvas, p.ops, palette)
    }

    /**
     * Draws [diagram]'s pinned header (a sequence diagram's participant row) when [fit] has moved it
     * above [visibleTop]: drawn again at [visibleTop] over a band of the background colour as wide as
     * the content box ([width]), moving sideways with the diagram, until the diagram's bottom comes up
     * to it. The canvas is at the content box's top-left corner; [visibleTop] and [width] are
     * content-box pixels ([visibleTop] is 0, or more once a scrolling parent has moved part of the view
     * out of sight). Nothing for a diagram without one ([MermaidDiagram.hasStickyHeader]).
     */
    public fun drawStickyHeader(canvas: Canvas, diagram: MermaidDiagram, style: MermaidStyle, dark: Boolean, fit: DiagramFit, visibleTop: Float, width: Float) {
        val sticky = diagram.scene.stickyHeader ?: return
        val dy = StickyPin.shift(sticky.top, sticky.bottom, diagram.scene.height, fit.offsetY, fit.scale, visibleTop)
        if (dy <= 0f) return
        val left = -fit.offsetX / fit.scale
        val right = (width - fit.offsetX) / fit.scale
        canvas.withTranslation(fit.offsetX, fit.offsetY) {
            scale(fit.scale, fit.scale)
            translate(0f, dy)
            drawStickyHeader(this, diagram, style.palette(dark, diagram), left, right)
        }
    }

    private fun drawStickyHeader(canvas: Canvas, diagram: MermaidDiagram, palette: Palette, left: Float, right: Float) {
        val sticky = diagram.scene.stickyHeader ?: return
        val p = prepare(diagram.scene)
        val ops = p.sticky ?: ArrayList<Prepared>().also {
            flatten(sticky.ops, it)
            p.sticky = it
        }
        val c = backgroundColor(palette)
        if (alpha(c) != 0) {
            fill.color = c
            canvas.drawRect(left, sticky.top.toFloat(), right, sticky.bottom.toFloat(), fill)
        }
        drawPrepared(canvas, ops, palette)
    }

    /**
     * Draws [diagram]'s pinned column (a Gantt chart's task names on a phone) when [fit] has moved it
     * left of [visibleLeft]: drawn again at [visibleLeft] over a band of the background colour as tall
     * as the content box ([height]), moving up and down with the diagram, until the diagram's right
     * edge comes up to it; then the corner where it meets the pinned header, so call it after
     * [drawStickyHeader] with the same [visibleTop]. The canvas is at the content box's top-left
     * corner; [visibleLeft], [visibleTop] and [height] are content-box pixels ([visibleLeft] is 0, or
     * more once a scrolling parent has moved part of the view out of sight). Nothing for a diagram
     * without one ([MermaidDiagram.hasStickyColumn]).
     */
    public fun drawStickyColumn(
        canvas: Canvas,
        diagram: MermaidDiagram,
        style: MermaidStyle,
        dark: Boolean,
        fit: DiagramFit,
        visibleLeft: Float,
        visibleTop: Float,
        height: Float,
    ) {
        val scene = diagram.scene
        val column = scene.stickyColumn ?: return
        val dx = StickyPin.shift(column.left, column.right, scene.width, fit.offsetX, fit.scale, visibleLeft)
        if (dx <= 0f) return
        val header = scene.stickyHeader
        val dy = if (header == null) 0f else StickyPin.shift(header.top, header.bottom, scene.height, fit.offsetY, fit.scale, visibleTop)
        val top = -fit.offsetY / fit.scale
        val bottom = (height - fit.offsetY) / fit.scale
        val palette = style.palette(dark, diagram)
        val p = prepare(scene)
        val ops = p.column ?: ArrayList<Prepared>().also {
            flatten(column.ops, it)
            p.column = it
        }
        val corner = p.corner ?: ArrayList<Prepared>().also {
            flatten(column.corner, it)
            p.corner = it
        }
        canvas.withTranslation(fit.offsetX, fit.offsetY) {
            scale(fit.scale, fit.scale)
            withTranslation(dx, 0f) {
                val c = backgroundColor(palette)
                if (alpha(c) != 0) {
                    fill.color = c
                    drawRect(column.left.toFloat(), top, column.right.toFloat(), bottom, fill)
                }
                drawPrepared(this, ops, palette)
            }
            withTranslation(dx, dy) { drawPrepared(this, corner, palette) }
        }
    }

    private fun drawPrepared(canvas: Canvas, ops: List<Prepared>, palette: Palette) {
        val colors = colorsFor(palette)
        val density = measurer.density
        for (op in ops) {
            when (op) {
                is Prepared.Shape -> {
                    if (op.fill != null) {
                        val c = color(op.fill, palette, colors)
                        if (alpha(c) != 0) {
                            fill.color = c
                            drawShape(canvas, op, fill)
                        }
                    }
                    val gradient = op.stroke?.gradient
                    if (op.stroke != null && gradient != null && op.stroke.width > 0.0) {
                        // A gradient stroke (a Sankey diagram's link): each end colour held past its
                        // end, as SVG's gradient is. The paint's own colour is opaque so it does not
                        // fade the shader.
                        val from = color(gradient.from, palette, colors)
                        val to = color(gradient.to, palette, colors)
                        val shader = op.shader?.takeIf { op.shaderFrom == from && op.shaderTo == to } ?: LinearGradient(
                            gradient.x1.toFloat(), gradient.y1.toFloat(), gradient.x2.toFloat(), gradient.y2.toFloat(), from, to,
                            Shader.TileMode.CLAMP,
                        ).also {
                            op.shader = it
                            op.shaderFrom = from
                            op.shaderTo = to
                        }
                        stroke.color = android.graphics.Color.BLACK
                        stroke.shader = shader
                        stroke.strokeWidth = op.stroke.width.toFloat()
                        stroke.pathEffect = op.dash
                        drawShape(canvas, op, stroke)
                        stroke.shader = null
                    } else if (op.stroke != null) {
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
                    // A turned label (a git graph's commit ids): turn the canvas about its pivot first.
                    val turn = op.text.rotation
                    val saved = if (turn != null) canvas.save() else -1
                    if (turn != null) canvas.rotate(turn.degrees.toFloat(), turn.pivotX.toFloat(), turn.pivotY.toFloat())
                    // Draw at the pixel size the measurer used, so advances match the measured widths.
                    canvas.withScale(1f / density, 1f / density) {
                        if (!op.styled) {
                            for (line in op.text.lines) drawLine(this, op.text.text, line, density, paint)
                        } else {
                            val layouts = op.layouts ?: lineLayouts(op.text, paint).also { op.layouts = it }
                            for (i in op.text.lines.indices) drawLayout(this, layouts[i], op.text.lines[i], density)
                        }
                    }
                    if (saved >= 0) canvas.restoreToCount(saved)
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

    /** As the other [drawBackground], with [style]'s `background` over [diagram]'s source `themeVariables`. */
    public fun drawBackground(canvas: Canvas, style: MermaidStyle, diagram: MermaidDiagram, dark: Boolean, width: Float, height: Float) {
        drawBackground(canvas, style.palette(dark, diagram), width, height)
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
        val x = (line.x * density).toFloat()
        val y = (line.baseline * density).toFloat()
        canvas.drawText(text, line.start, end, x, y, paint)
        // A word broken across lines (TextRequest.breakWords): the hyphen after its piece.
        if (line.hyphen) canvas.drawText("-", x + paint.measureText(text, line.start, end), y, paint)
    }

    /** A label's lines as one-line layouts of its styled text, built on first draw (null for an empty line). */
    private fun lineLayouts(text: DrawOp.Text, paint: TextPaint): List<StaticLayout?> {
        val styled = measurer.styledText(text.text, text.weight, text.spans)
        return text.lines.map { line ->
            val start = line.start.coerceIn(0, styled.length)
            val end = StaticLayoutTextMeasurer.visibleEnd(styled, start, line.end.coerceIn(start, styled.length))
            when {
                end <= start -> null
                // A word broken across lines: its piece with the hyphen after it, in the base style.
                line.hyphen -> measurer.lineLayout(SpannableStringBuilder(styled, start, end).append("-"), 0, end - start + 1, paint, line.rtl)
                else -> measurer.lineLayout(styled, start, end, paint, line.rtl)
            }
        }
    }

    private fun drawLayout(canvas: Canvas, layout: StaticLayout?, line: TextLine, density: Float) {
        if (layout == null) return
        val dx = (line.x * density).toFloat() - layout.getLineLeft(0)
        val dy = (line.baseline * density).toFloat() - layout.getLineBaseline(0).toFloat()
        canvas.withTranslation(dx, dy) { layout.draw(this) }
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
            /** A gradient stroke's shader, made on first draw and again when its colours change. */
            var shader: LinearGradient? = null
            var shaderFrom: Int = 0
            var shaderTo: Int = 0

            companion object {
                const val PATH = 0
                const val RECT = 1
                const val OVAL = 2
            }
        }

        class Label(val text: DrawOp.Text) : Prepared() {
            /** Spans, a direction or bidi text: drawn through [StaticLayout]s, not `drawText`. */
            val styled: Boolean =
                text.spans.isNotEmpty() || text.direction != TextDirection.AUTO || text.lines.any { it.rtl } ||
                    hasBidi(text.text)

            /** Built on first draw, for the paint of that draw (the colour is read at draw time). */
            var layouts: List<StaticLayout?>? = null
        }
    }

    private class PreparedScene(val scene: Scene, val ops: List<Prepared>) {
        /** The sticky header's ops, prepared on first use. */
        var sticky: List<Prepared>? = null

        /** The sticky column's ops and its corner's, prepared on first use. */
        var column: List<Prepared>? = null
        var corner: List<Prepared>? = null
    }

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

        /**
         * Whether [text] has a right-to-left character or a bidi control (embedding, override,
         * isolate), the only text whose lines `drawText` may order differently from the measurer.
         */
        fun hasBidi(text: String): Boolean {
            var i = 0
            while (i < text.length) {
                val c = text.codePointAt(i)
                if (c >= 0x0590) {
                    when (Character.getDirectionality(c)) {
                        Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC,
                        Character.DIRECTIONALITY_RIGHT_TO_LEFT_EMBEDDING, Character.DIRECTIONALITY_RIGHT_TO_LEFT_OVERRIDE,
                        Character.DIRECTIONALITY_LEFT_TO_RIGHT_EMBEDDING, Character.DIRECTIONALITY_LEFT_TO_RIGHT_OVERRIDE,
                        Character.DIRECTIONALITY_POP_DIRECTIONAL_FORMAT,
                        -> return true
                    }
                    // The isolates (LRI, RLI, FSI, PDI), whose classes are newer than API 24's constants.
                    if (c in 0x2066..0x2069) return true
                }
                i += Character.charCount(c)
            }
            return false
        }
    }
}
