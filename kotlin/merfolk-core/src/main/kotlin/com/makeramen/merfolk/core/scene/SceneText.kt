package com.makeramen.merfolk.core

// Text ops for every family: measured text placed in a box, aligned, optionally on a background
// patch. Internal tier. Port changes line by line to SceneText.swift. Arithmetic only
// (tools/check-float-ops.sh).

/** Where each line of a text op sits across its box. */
@MerfolkInternal
public enum class TextAlign {
    /** Each line's left edge on the box's left edge (class members, ER attributes). */
    LEFT,

    /** Each line centred in the box (labels; what the flowchart scene does). */
    CENTER,

    /** Each line's right edge on the box's right edge. */
    RIGHT,
}

@MerfolkInternal
public object SceneText {
    /**
     * A text op for [measured] (the measurement of [request]) with its box's top-left corner at
     * ([left], [top]) and [width] wide (at least the measured width: a wider box gives [align] room),
     * each line placed by [align] and at its measured baseline. Spans, weight, size and direction are
     * the request's, so the renderer styles runs as the measurer did.
     */
    public fun placed(
        request: TextRequest,
        measured: TextMeasurement,
        left: Double,
        top: Double,
        width: Double,
        align: TextAlign,
        color: ColorRef,
    ): DrawOp.Text {
        val w = if (width > measured.width) width else measured.width
        val box = Box(left, top, w, measured.height)
        val lines = ArrayList<TextLine>(measured.lines.size)
        for (line in measured.lines) {
            val x = when (align) {
                TextAlign.LEFT -> left
                TextAlign.CENTER -> left + (w - line.width) / 2.0
                TextAlign.RIGHT -> left + w - line.width
            }
            lines.add(TextLine(line.start, line.end, x, top + line.baseline, line.width, line.rtl, line.hyphen))
        }
        return DrawOp.Text(request.text, request.size, request.weight, color, box, lines, request.spans, request.direction)
    }

    /** [placed], centred on ([centerX], [centerY]) and as wide as measured: a label, as the flowchart scene draws one. */
    public fun centered(request: TextRequest, measured: TextMeasurement, centerX: Double, centerY: Double, color: ColorRef): DrawOp.Text =
        placed(request, measured, centerX - measured.width / 2.0, centerY - measured.height / 2.0, measured.width, TextAlign.CENTER, color)

    /**
     * [text] on a patch: a rectangle [paddingX] and [paddingY] larger than its box on each side, filled
     * with [fill] (none when null) and outlined with [stroke], with [cornerRadius] corners; then the
     * text. As Mermaid draws edge labels (`labelBkg`), notes and cardinalities on lines.
     */
    public fun withBackground(
        text: DrawOp.Text,
        fill: ColorRef?,
        paddingX: Double,
        paddingY: Double,
        cornerRadius: Double = 0.0,
        stroke: Stroke? = null,
    ): List<DrawOp> {
        val b = text.box
        if (fill == null && stroke == null) return listOf(text)
        val patch = DrawOp.Rect(b.x - paddingX, b.y - paddingY, b.width + 2.0 * paddingX, b.height + 2.0 * paddingY, cornerRadius, fill, stroke)
        return listOf(patch, text)
    }

    /** The box [withBackground] draws for [text]: its box grown by the paddings. */
    public fun backgroundBox(text: DrawOp.Text, paddingX: Double, paddingY: Double): Box {
        val b = text.box
        return Box(b.x - paddingX, b.y - paddingY, b.width + 2.0 * paddingX, b.height + 2.0 * paddingY)
    }
}
