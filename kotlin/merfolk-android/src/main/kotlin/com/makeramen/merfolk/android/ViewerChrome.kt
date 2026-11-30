package com.makeramen.merfolk.android

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.annotation.MainThread
import androidx.core.graphics.withScale
import com.makeramen.merfolk.core.MerfolkInternal
import com.makeramen.merfolk.core.MermaidDiagram
import com.makeramen.merfolk.core.MermaidStyle
import com.makeramen.merfolk.core.Tokens

// The full-screen viewers' chrome, shared by MermaidViewerView and merfolk-compose's MermaidViewer:
// the bar's colours from the diagram's palette and the three glyphs, drawn as paths (no Material, no
// icon font). Internal tier. iOS draws SF Symbols instead (MermaidViewerController.swift).

/** A glyph of the viewer's bar. Internal tier: merfolk's viewers draw them. */
@MerfolkInternal
public enum class ViewerGlyph {
    /** A cross: close the viewer. */
    CLOSE,

    /** Two sheets, one over the other: copy the source. */
    COPY,

    /** Three dots joined by two lines, Android's share sign. */
    SHARE,
}

/** The viewer's bar: sizes, colours and glyphs. Internal tier. */
@MerfolkInternal
public object ViewerChrome {
    /** The bar's height, in dp. */
    public const val BAR_HEIGHT_DP: Float = 56f

    /** A button's touch target, in dp: Android's 48 dp minimum. */
    public const val BUTTON_DP: Float = 48f

    /** A glyph's box, in dp. */
    public const val GLYPH_DP: Float = 24f

    /** The space between the bar's edges and its first and last buttons, in dp. */
    public const val BAR_PADDING_DP: Float = 4f

    /**
     * The margin around the diagram, in dp, on each side: the diagram view's padding, so the contain
     * fit leaves it clear of the screen's edges, the bar and the bottom of the safe area.
     */
    public const val DIAGRAM_INSET_DP: Float = 16f

    /**
     * The bar's colour (and the viewer's, around the diagram): the diagram's `background` under
     * [style] for the light or [dark] scheme, opaque. A style whose background is clear gives white,
     * or black in the dark scheme.
     */
    public fun barColor(style: MermaidStyle, diagram: MermaidDiagram?, dark: Boolean): Int {
        val c = style.palette(dark, diagram).color(Tokens.BACKGROUND)?.let { SceneRenderer.argb(it) } ?: 0
        if (SceneRenderer.alpha(c) == 0) return if (dark) BLACK else WHITE
        return c or OPAQUE
    }

    /** The glyphs' colour: the diagram's `lineColor` under [style] for the light or [dark] scheme, opaque. */
    public fun iconColor(style: MermaidStyle, diagram: MermaidDiagram?, dark: Boolean): Int {
        val c = style.palette(dark, diagram).color(Tokens.LINE_COLOR)?.let { SceneRenderer.argb(it) } ?: 0
        if (SceneRenderer.alpha(c) == 0) return if (dark) WHITE else BLACK
        return c or OPAQUE
    }

    private val paths: Array<Path> = arrayOf(closePath(), copyPath(), sharePath())
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    /** Draws [glyph] in a [size] square at the canvas origin, stroked in [color]. Main thread. */
    @MainThread
    public fun draw(canvas: Canvas, glyph: ViewerGlyph, size: Float, color: Int) {
        val k = size / UNITS
        paint.color = color
        canvas.withScale(k, k) { drawPath(paths[glyph.ordinal], paint) }
    }

    // The glyphs, in a 24-unit box stroked 2 units wide with round ends, as Android's icons are drawn.

    private fun closePath(): Path = Path().apply {
        moveTo(6f, 6f)
        lineTo(18f, 18f)
        moveTo(18f, 6f)
        lineTo(6f, 18f)
    }

    private fun copyPath(): Path = Path().apply {
        // The sheet behind: its left and top edges, around the corner.
        moveTo(5f, 16f)
        lineTo(5f, 6f)
        quadTo(5f, 4f, 7f, 4f)
        lineTo(15f, 4f)
        // The sheet in front.
        addRoundRect(RectF(9f, 8f, 19f, 20f), 2f, 2f, Path.Direction.CW)
    }

    private fun sharePath(): Path = Path().apply {
        addCircle(18f, 5f, 2.5f, Path.Direction.CW)
        addCircle(6f, 12f, 2.5f, Path.Direction.CW)
        addCircle(18f, 19f, 2.5f, Path.Direction.CW)
        // The lines between the dots stop at their rims.
        moveTo(8.2f, 10.7f)
        lineTo(15.8f, 6.3f)
        moveTo(8.2f, 13.3f)
        lineTo(15.8f, 17.7f)
    }

    private const val UNITS = 24f
    private const val STROKE = 2f
    private const val OPAQUE = -0x1000000
    private const val WHITE = -0x1
    private const val BLACK = -0x1000000
}
