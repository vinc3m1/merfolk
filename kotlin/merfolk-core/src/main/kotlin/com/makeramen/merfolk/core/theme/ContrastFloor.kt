package com.makeramen.merfolk.core

// The contrast floor (docs/design/2026-11-30-host-styling.md, section 3): with high contrast, text
// is painted at least 4.5:1 and strokes at least 3:1 against what is behind them, by moving a colour
// that falls short toward opaque black or white. Applied when painting,
// so it is a repaint. Integers and + - * / only, so both cores paint the same colours. Internal tier.
// Port changes line by line to ContrastFloor.swift.

/** WCAG's contrast ratio, and the colours the floor paints a scene's ops with. */
@MerfolkInternal
public object ContrastFloor {
    /** Text against what is behind it (WCAG 2.2, 1.4.3). */
    public const val TEXT_RATIO: Double = 4.5

    /** Outlines, edges and dividers against what is behind them (WCAG 2.2, 1.4.11). */
    public const val LINE_RATIO: Double = 3.0

    /** A colour that falls short moves toward black or white in this many equal steps (5% each). */
    private const val STEPS = 20

    private val WHITE = Rgba(255, 255, 255, 255)
    private val BLACK = Rgba(0, 0, 0, 255)

    /** Each 8-bit channel value's linear light, khroma's `toLinear` (ThemeColor), built once. */
    private val LINEAR: DoubleArray by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val table = DoubleArray(256)
        for (c in 0 until 256) table[c] = ThemeColor.linear(c)
        table
    }

    /** WCAG's relative luminance of [c]'s channels (its alpha left out), as khroma's `luminance`. */
    public fun luminance(c: Rgba): Double {
        val t = LINEAR
        return 0.2126 * t[c.red] + 0.7152 * t[c.green] + 0.0722 * t[c.blue]
    }

    /** The contrast ratio of two opaque colours: the lighter's luminance plus 0.05 over the darker's. */
    public fun ratio(a: Rgba, b: Rgba): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return if (la >= lb) (la + 0.05) / (lb + 0.05) else (lb + 0.05) / (la + 0.05)
    }

    /** [c] painted over the opaque [under], each channel rounded to the nearest integer. */
    public fun over(c: Rgba, under: Rgba): Rgba {
        val a = c.alpha
        if (a == 255) return c
        return Rgba(blend(c.red, under.red, a), blend(c.green, under.green, a), blend(c.blue, under.blue, a), 255)
    }

    private fun blend(c: Int, under: Int, a: Int): Int = (c * a + under * (255 - a) + 127) / 255

    /**
     * [color] when, painted over the opaque [backdrop], it reaches [ratio] against it; else the first
     * 5% step from it toward opaque black or white that does. Black first when it is darker than the
     * backdrop, white first otherwise, and the other when the first cannot reach [ratio] at all (one
     * of the two always can: the better of them is at least 4.58:1 against any colour).
     */
    public fun raise(color: Rgba, backdrop: Rgba, ratio: Double): Rgba {
        val seen = over(color, backdrop)
        if (ratio(seen, backdrop) >= ratio) return color
        val first = if (luminance(seen) <= luminance(backdrop)) 0 else 255
        val other = 255 - first
        return step(color, backdrop, ratio, first) ?: step(color, backdrop, ratio, other) ?: Rgba(other, other, other, 255)
    }

    /** The first step from [color] toward the opaque grey [end] (0 or 255) that reaches [ratio] against [backdrop], or null. */
    private fun step(color: Rgba, backdrop: Rgba, ratio: Double, end: Int): Rgba? {
        for (k in 1..STEPS) {
            val c = Rgba(toward(color.red, end, k), toward(color.green, end, k), toward(color.blue, end, k), toward(color.alpha, 255, k))
            if (ratio(over(c, backdrop), backdrop) >= ratio) return c
        }
        return null
    }

    /** Channel [c] moved [k] steps of [STEPS] toward [end]; integer division, which truncates toward zero in both cores. */
    private fun toward(c: Int, end: Int, k: Int): Int = c + (end - c) * k / STEPS

    /**
     * The colours to paint [ops] with under the floor, for [palette] in the light or [dark] scheme: two
     * entries per drawn op (a path, rectangle, ellipse or text), in draw order with groups flattened
     * depth first, as the renderers flatten them. The first is the text colour of a text, the second
     * the stroke colour of a shape; each is null where the op keeps its own colour (it reaches the
     * floor, or the floor does not apply). A shape's fill is never changed, so its first entry is null.
     *
     * The diagram's background is [palette]'s `background` over white (light) or black (dark). A text
     * or a stroke is measured against its backdrop: the last fill drawn before it (in its own element's
     * group or another's, such as a sequence `rect` behind a message; for a shape, before its own fill)
     * whose box holds the centre of the op's box; the background when there is none. A translucent fill
     * (a node's shadow, a Gantt chart's section band) counts as painted over its own backdrop. Not
     * floored: a stroke with no paint (alpha 0) or 0 wide, a gradient stroke, and a colour the
     * palette lacks (not drawn).
     */
    public fun paint(ops: List<DrawOp>, palette: Palette, dark: Boolean): List<Rgba?> {
        val page = over(palette.color(Tokens.BACKGROUND) ?: Rgba(0, 0, 0, 0), if (dark) BLACK else WHITE)
        val out = ArrayList<Rgba?>()
        val colors = Colors(palette)
        // The fills drawn so far, in draw order.
        val fills = ArrayList<Backdrop>()
        // Groups nest; an explicit stack keeps deep nesting off the call stack.
        val stack = ArrayList<Iterator<DrawOp>>()
        stack.add(ops.iterator())
        while (stack.isNotEmpty()) {
            val top = stack[stack.size - 1]
            if (!top.hasNext()) {
                stack.removeAt(stack.size - 1)
                continue
            }
            when (val op = top.next()) {
                is DrawOp.Group -> stack.add(op.ops.iterator())
                is DrawOp.Path -> shape(op.fill, op.stroke, pathBox(op.commands), colors, page, fills, out)
                is DrawOp.Rect -> shape(op.fill, op.stroke, Box(op.x, op.y, op.width, op.height), colors, page, fills, out)
                is DrawOp.Ellipse -> shape(
                    op.fill, op.stroke, Box(op.centerX - op.radiusX, op.centerY - op.radiusY, 2.0 * op.radiusX, 2.0 * op.radiusY),
                    colors, page, fills, out,
                )
                is DrawOp.Text -> {
                    val color = colors.of(op.color)
                    if (color == null) {
                        out.add(null)
                    } else {
                        val raised = raise(color, backdrop(op.box, fills, page), TEXT_RATIO)
                        out.add(if (raised == color) null else raised)
                    }
                    out.add(null)
                }
            }
        }
        return out
    }

    /** A filled op's box and its fill painted over what was behind it. */
    private class Backdrop(val box: Box, val color: Rgba)

    private fun shape(fill: ColorRef?, stroke: Stroke?, box: Box, colors: Colors, page: Rgba, fills: ArrayList<Backdrop>, out: ArrayList<Rgba?>) {
        out.add(null)
        var raised: Rgba? = null
        if (stroke != null && stroke.gradient == null && stroke.width > 0.0) {
            val color = colors.of(stroke.color)
            if (color != null && color.alpha > 0) {
                val r = raise(color, backdrop(box, fills, page), LINE_RATIO)
                if (r != color) raised = r
            }
        }
        out.add(raised)
        if (fill != null) {
            val color = colors.of(fill)
            if (color != null && color.alpha > 0) fills.add(Backdrop(box, if (color.alpha == 255) color else over(color, backdrop(box, fills, page))))
        }
    }

    /** The last of [fills] whose box holds the centre of [box], else [page]. */
    private fun backdrop(box: Box, fills: List<Backdrop>, page: Rgba): Rgba {
        val x = box.x + box.width / 2.0
        val y = box.y + box.height / 2.0
        var i = fills.size - 1
        while (i >= 0) {
            val b = fills[i].box
            if (x >= b.x && x <= b.x + b.width && y >= b.y && y <= b.y + b.height) return fills[i].color
            i--
        }
        return page
    }

    /** The box of every point of [commands], control points included. */
    private fun pathBox(commands: List<PathCommand>): Box {
        var minX = Double.POSITIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        for (c in commands) {
            when (c) {
                is PathCommand.MoveTo -> {
                    if (c.x < minX) minX = c.x
                    if (c.x > maxX) maxX = c.x
                    if (c.y < minY) minY = c.y
                    if (c.y > maxY) maxY = c.y
                }
                is PathCommand.LineTo -> {
                    if (c.x < minX) minX = c.x
                    if (c.x > maxX) maxX = c.x
                    if (c.y < minY) minY = c.y
                    if (c.y > maxY) maxY = c.y
                }
                is PathCommand.CubicTo -> {
                    for (p in 0 until 3) {
                        val px = if (p == 0) c.x1 else if (p == 1) c.x2 else c.x
                        val py = if (p == 0) c.y1 else if (p == 1) c.y2 else c.y
                        if (px < minX) minX = px
                        if (px > maxX) maxX = px
                        if (py < minY) minY = py
                        if (py > maxY) maxY = py
                    }
                }
                PathCommand.Close -> {}
            }
        }
        if (minX > maxX) return Box(0.0, 0.0, -1.0, -1.0)
        return Box(minX, minY, maxX - minX, maxY - minY)
    }

    /** [palette]'s colours by token, each looked up once (a palette is a list). */
    private class Colors(val palette: Palette) {
        private val known = HashMap<String, Rgba>() // lookup only, never iterated
        private val missing = HashSet<String>() // lookup only, never iterated

        fun of(ref: ColorRef): Rgba? = when (ref) {
            is ColorRef.Literal -> ref.color
            is ColorRef.Token -> {
                val name = ref.name
                val hit = known[name]
                if (hit != null) {
                    hit
                } else if (name in missing) {
                    null
                } else {
                    val c = palette.color(name)
                    if (c == null) missing.add(name) else known[name] = c
                    c
                }
            }
        }
    }
}
