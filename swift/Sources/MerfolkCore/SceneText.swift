// Text ops for every family: measured text placed in a box, aligned, optionally on a background
// patch. Internal tier (`package` access). Port changes line by line to SceneText.kt. Arithmetic only
// (tools/check-float-ops.sh).

/// Where each line of a text op sits across its box.
package enum TextAlign: Sendable {
    /// Each line's left edge on the box's left edge (class members, ER attributes).
    case left
    /// Each line centred in the box (labels; what the flowchart scene does).
    case center
    /// Each line's right edge on the box's right edge.
    case right
}

package enum SceneText {
    /// A text op for `measured` (the measurement of `request`) with its box's top-left corner at
    /// (`left`, `top`) and `width` wide (at least the measured width: a wider box gives `align` room),
    /// each line placed by `align` and at its measured baseline. Spans, weight, size and direction are
    /// the request's, so the renderer styles runs as the measurer did.
    package static func placed(
        _ request: TextRequest, _ measured: TextMeasurement, left: Double, top: Double, width: Double, align: TextAlign, color: ColorRef
    ) -> DrawOp.Text {
        let w = width > measured.width ? width : measured.width
        let box = Box(left, top, w, measured.height)
        var lines: [TextLine] = []
        lines.reserveCapacity(measured.lines.count)
        for line in measured.lines {
            let x: Double
            switch align {
            case .left: x = left
            case .center: x = left + (w - line.width) / 2.0
            case .right: x = left + w - line.width
            }
            lines.append(TextLine(line.start, line.end, x, top + line.baseline, line.width, line.rtl, line.hyphen))
        }
        return DrawOp.Text(request.text, request.size, request.weight, color, box, lines, request.spans, request.direction)
    }

    /// `placed`, centred on (`centerX`, `centerY`) and as wide as measured: a label, as the flowchart scene draws one.
    package static func centered(
        _ request: TextRequest, _ measured: TextMeasurement, centerX: Double, centerY: Double, color: ColorRef
    ) -> DrawOp.Text {
        placed(
            request, measured, left: centerX - measured.width / 2.0, top: centerY - measured.height / 2.0, width: measured.width,
            align: .center, color: color
        )
    }

    /// `text` on a patch: a rectangle `paddingX` and `paddingY` larger than its box on each side, filled
    /// with `fill` (none when nil) and outlined with `stroke`, with `cornerRadius` corners; then the
    /// text. As Mermaid draws edge labels (`labelBkg`), notes and cardinalities on lines.
    package static func withBackground(
        _ text: DrawOp.Text, fill: ColorRef?, paddingX: Double, paddingY: Double, cornerRadius: Double = 0.0, stroke: Stroke? = nil
    ) -> [DrawOp] {
        let b = text.box
        if fill == nil && stroke == nil { return [.text(text)] }
        let patch = DrawOp.Rect(b.x - paddingX, b.y - paddingY, b.width + 2.0 * paddingX, b.height + 2.0 * paddingY, cornerRadius, fill, stroke)
        return [.rect(patch), .text(text)]
    }

    /// The box `withBackground` draws for `text`: its box grown by the paddings.
    package static func backgroundBox(_ text: DrawOp.Text, paddingX: Double, paddingY: Double) -> Box {
        let b = text.box
        return Box(b.x - paddingX, b.y - paddingY, b.width + 2.0 * paddingX, b.height + 2.0 * paddingY)
    }
}
