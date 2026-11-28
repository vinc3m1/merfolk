// Draws a scene into a CGContext, for MermaidUIView and the SwiftUI MermaidView. Mirrors
// merfolk-android's SceneRenderer.kt.
#if canImport(UIKit)
import CoreGraphics
import CoreText
import UIKit
@_spi(Preview) import MerfolkCore

/// Draws a diagram's scene with CoreGraphics (native architecture doc, section 8, "Drawing").
///
/// The context must be in diagram points with UIKit's orientation (origin top left, y down), as in
/// `UIView.draw(_:)` or `UIGraphicsImageRenderer`; the caller applies any fit-to-width scale.
/// Text is drawn line by line with `CTLine`s at the measured baselines, built from the stored line
/// ranges with the measurer's fonts, and is never re-wrapped. Styled runs and right-to-left
/// paragraphs come from the same attributed string the measurer used, and a `CTLine` is placed by
/// its left edge in either direction. Colours are looked up in the light or dark palette (with the
/// style's host colours) on every draw, so a scheme or colour change is a repaint; paths and lines
/// are built once per
/// diagram and reused. Rounded rectangles use iOS's continuous corners (theming doc, section 2).
///
/// Not thread-safe (it caches CoreText layout objects, which stay on the thread that made them):
/// use one renderer per view, on one thread.
/// Internal tier (`package`): for merfolk's own modules and tests; it changes without notice.
package final class SceneRenderer {
    package let measurer: CoreTextMeasurer
    private var prepared: PreparedScene?
    /// A diagram's pinned header, prepared on first use.
    private var preparedSticky: PreparedScene?
    /// A diagram's pinned column and its corner, prepared on first use.
    private var preparedColumn: PreparedScene?
    private var preparedCorner: PreparedScene?
    // Resolved colours for the last two palettes drawn with (light and dark, usually).
    private var paletteA: Palette?
    private var colorsA: [ColorRef: CGColor] = [:]
    private var paletteB: Palette?
    private var colorsB: [ColorRef: CGColor] = [:]
    // The last style colours resolved, and their palettes.
    private var resolvedColors: [MermaidToken: MermaidColor] = [:]
    private var resolvedLight = Theme.neoLite.light
    private var resolvedDark = Theme.neoLite.dark
    // The same for the last diagram drawn (weak: the renderer outlives diagrams).
    private weak var sourceDiagram: MermaidDiagram?
    private var sourceColors: [MermaidToken: MermaidColor] = [:]
    private var sourceChoice: MermaidSourceTheme = .honor
    private var sourceLight = Theme.neoLite.light
    private var sourceDark = Theme.neoLite.dark

    /// Times a `draw` method ran, for tests.
    package private(set) var drawCount = 0

    /// Times this renderer built paths and lines for a new diagram, for tests.
    package private(set) var prepareCount = 0

    package init(measurer: CoreTextMeasurer) {
        self.measurer = measurer
    }

    /// Draws `diagram` with the scene's dark palette when `dark`, else its light one.
    package func draw(_ diagram: MermaidDiagram, in context: CGContext, dark: Bool) {
        draw(diagram, in: context, palette: dark ? diagram.scene.dark : diagram.scene.light)
    }

    /// Draws `diagram` with `style`'s colours for the light or `dark` scheme: neo-lite's, with
    /// `MermaidStyle.colors` applied. A colour change is a repaint: the scene and its paths are reused.
    package func draw(_ diagram: MermaidDiagram, in context: CGContext, style: MermaidStyle, dark: Bool) {
        draw(diagram, in: context, palette: palette(style, dark: dark, diagram: diagram))
    }

    /// `style`'s palette, resolved again only when its colours change.
    package func palette(_ style: MermaidStyle, dark: Bool) -> Palette {
        if style.colors != resolvedColors {
            resolvedColors = style.colors
            resolvedLight = style.palette(dark: false)
            resolvedDark = style.palette(dark: true)
        }
        return dark ? resolvedDark : resolvedLight
    }

    /// `style`'s palette over `diagram`'s own palette (its family's tokens) and source `themeVariables`,
    /// resolved again only when the colours, the source-theme choice or the diagram change.
    package func palette(_ style: MermaidStyle, dark: Bool, diagram: MermaidDiagram?) -> Palette {
        guard let diagram else { return palette(style, dark: dark) }
        if sourceDiagram !== diagram || style.colors != sourceColors || style.sourceTheme != sourceChoice {
            sourceDiagram = diagram
            sourceColors = style.colors
            sourceChoice = style.sourceTheme
            sourceLight = style.palette(dark: false, diagram: diagram)
            sourceDark = style.palette(dark: true, diagram: diagram)
        }
        return dark ? sourceDark : sourceLight
    }

    /// Draws `diagram` with `palette`'s colours.
    package func draw(_ diagram: MermaidDiagram, in context: CGContext, palette: Palette) {
        drawCount += 1
        MermaidDebug.counters.withLock { $0.draws += 1 }
        let p = prepare(diagram)
        drawPrepared(p.ops, in: context, palette: palette)
    }

    /// How far down, in diagram points, `diagram`'s pinned header (a sequence diagram's participant row,
    /// a Gantt chart's axis on a phone) is drawn so it shows at `visibleTop` (view points) with the
    /// diagram placed by `fit`, or 0 when its own row is in sight or it has none. It stops when the
    /// diagram's bottom comes up to it.
    package func stickyShift(_ diagram: MermaidDiagram, fit: DiagramFit, visibleTop: CGFloat) -> CGFloat {
        guard let sticky = diagram.scene.stickyHeader else { return 0 }
        return Self.pin(sticky.top, sticky.bottom, diagram.scene.height, origin: fit.offsetY, scale: fit.scale, visible: visibleTop)
    }

    /// How far right, in diagram points, `diagram`'s pinned column (a Gantt chart's task names on a
    /// phone) is drawn so it shows at `visibleLeft` (view points) with the diagram placed by `fit`, or 0
    /// when its own column is in sight or it has none. It stops when the diagram's right edge comes up
    /// to it.
    package func stickyColumnShift(_ diagram: MermaidDiagram, fit: DiagramFit, visibleLeft: CGFloat) -> CGFloat {
        guard let column = diagram.scene.stickyColumn else { return 0 }
        return Self.pin(column.left, column.right, diagram.scene.width, origin: fit.offsetX, scale: fit.scale, visible: visibleLeft)
    }

    /// The shift that pins the band from `start` to `end` (diagram points, along one axis of a scene
    /// `length` long, drawn from `origin` at `scale` view points per diagram point) to `visible`.
    static func pin(_ start: Double, _ end: Double, _ length: Double, origin: CGFloat, scale: CGFloat, visible: CGFloat) -> CGFloat {
        guard scale > 0 else { return 0 }
        let natural = origin + CGFloat(start) * scale
        if natural >= visible { return 0 }
        var d = (visible - natural) / scale
        let most = CGFloat(length - end)
        if d > most { d = most }
        return d > 0 ? d : 0
    }

    /// Draws `diagram`'s pinned column `shift` diagram points right of its own place
    /// (``stickyColumnShift(_:fit:visibleLeft:)``), over a band of the background colour as tall as the
    /// view (`height` points), moving up and down with the diagram placed by `fit`; then the corner
    /// where it meets the pinned header, `headerShift` points down (``stickyShift(_:fit:visibleTop:)``),
    /// so draw it after ``drawStickyHeader(_:in:style:dark:fit:shift:width:)``. `context` is in the view's points.
    package func drawStickyColumn(
        _ diagram: MermaidDiagram, in context: CGContext, style: MermaidStyle, dark: Bool, fit: DiagramFit, shift: CGFloat,
        headerShift: CGFloat, height: CGFloat
    ) {
        guard let column = diagram.scene.stickyColumn, shift > 0, fit.scale > 0 else { return }
        let palette = self.palette(style, dark: dark, diagram: diagram)
        let ops = prepared(column.ops, for: diagram, cache: &preparedColumn)
        let corner = prepared(column.corner, for: diagram, cache: &preparedCorner)
        context.saveGState()
        defer { context.restoreGState() }
        context.translateBy(x: fit.offsetX, y: fit.offsetY)
        context.scaleBy(x: fit.scale, y: fit.scale)
        context.translateBy(x: shift, y: 0)
        let top = -fit.offsetY / fit.scale
        let bottom = (height - fit.offsetY) / fit.scale
        if let c = palette.color(Tokens.background) {
            context.setFillColor(Self.cgColor(c))
            context.fill(CGRect(x: CGFloat(column.left), y: top, width: CGFloat(column.right - column.left), height: bottom - top))
        }
        drawPrepared(ops, in: context, palette: palette)
        context.translateBy(x: 0, y: headerShift)
        drawPrepared(corner, in: context, palette: palette)
    }

    /// `ops` prepared for `diagram`, from `cache` when it holds them.
    private func prepared(_ ops: [DrawOp], for diagram: MermaidDiagram, cache: inout PreparedScene?) -> [PreparedOp] {
        if let cached = cache, cached.diagram === diagram { return cached.ops }
        var out: [PreparedOp] = []
        var fonts: [FontKey: CTFont] = [:]
        flatten(ops, &out, &fonts)
        cache = PreparedScene(diagram: diagram, ops: out)
        return out
    }

    /// Draws `diagram`'s pinned header `shift` diagram points below its own place (``stickyShift(_:fit:visibleTop:)``),
    /// over a band of the background colour as wide as the view (`width` points), moving sideways with
    /// the diagram placed by `fit`. `context` is in the view's points.
    package func drawStickyHeader(
        _ diagram: MermaidDiagram, in context: CGContext, style: MermaidStyle, dark: Bool, fit: DiagramFit, shift: CGFloat, width: CGFloat
    ) {
        guard let sticky = diagram.scene.stickyHeader, shift > 0, fit.scale > 0 else { return }
        let palette = self.palette(style, dark: dark, diagram: diagram)
        let ops: [PreparedOp]
        if let cached = preparedSticky, cached.diagram === diagram {
            ops = cached.ops
        } else {
            var out: [PreparedOp] = []
            var fonts: [FontKey: CTFont] = [:]
            flatten(sticky.ops, &out, &fonts)
            preparedSticky = PreparedScene(diagram: diagram, ops: out)
            ops = out
        }
        context.saveGState()
        defer { context.restoreGState() }
        context.translateBy(x: fit.offsetX, y: fit.offsetY)
        context.scaleBy(x: fit.scale, y: fit.scale)
        context.translateBy(x: 0, y: shift)
        let left = -fit.offsetX / fit.scale
        let right = (width - fit.offsetX) / fit.scale
        if let c = palette.color(Tokens.background) {
            context.setFillColor(Self.cgColor(c))
            context.fill(CGRect(x: left, y: CGFloat(sticky.top), width: right - left, height: CGFloat(sticky.bottom - sticky.top)))
        }
        drawPrepared(ops, in: context, palette: palette)
    }

    private func drawPrepared(_ ops: [PreparedOp], in context: CGContext, palette: Palette) {
        let slotB = useSlotB(palette)
        context.saveGState()
        defer { context.restoreGState() }
        context.setLineJoin(.miter)
        context.setLineCap(.butt)
        context.setMiterLimit(4)  // SVG's default
        for op in ops {
            switch op {
            case .shape(let shape):
                if let fill = shape.fill, let color = color(fill, palette, slotB), color.alpha > 0 {
                    context.setFillColor(color)
                    context.addPath(shape.path)
                    context.fillPath()
                }
                if let stroke = shape.stroke, stroke.width > 0, let gradient = stroke.gradient,
                    let from = color(gradient.from, palette, slotB), let to = color(gradient.to, palette, slotB),
                    let paint = CGGradient(colorsSpace: CGColorSpace(name: CGColorSpace.sRGB), colors: [from, to] as CFArray, locations: [0, 1])
                {
                    // A gradient stroke (a Sankey diagram's link): the stroked outline as a clip, the
                    // gradient across it, each end colour held past its end as SVG's gradient is.
                    context.saveGState()
                    context.setLineWidth(CGFloat(stroke.width))
                    context.setLineDash(phase: 0, lengths: shape.dash)
                    context.addPath(shape.path)
                    context.replacePathWithStrokedPath()
                    context.clip()
                    context.drawLinearGradient(
                        paint, start: CGPoint(x: gradient.x1, y: gradient.y1), end: CGPoint(x: gradient.x2, y: gradient.y2),
                        options: [.drawsBeforeStartLocation, .drawsAfterEndLocation]
                    )
                    context.restoreGState()
                } else if let stroke = shape.stroke, stroke.width > 0, let color = color(stroke.color, palette, slotB), color.alpha > 0 {
                    context.setStrokeColor(color)
                    context.setLineWidth(CGFloat(stroke.width))
                    context.setLineDash(phase: 0, lengths: shape.dash)
                    context.addPath(shape.path)
                    context.strokePath()
                }
            case .text(let label):
                guard let color = color(label.color, palette, slotB), color.alpha > 0 else { continue }
                context.setFillColor(color)
                if let turn = label.rotation {
                    context.saveGState()
                    context.translateBy(x: CGFloat(turn.pivotX), y: CGFloat(turn.pivotY))
                    context.rotate(by: CGFloat(turn.degrees * Double.pi / 180.0))
                    context.translateBy(x: CGFloat(-turn.pivotX), y: CGFloat(-turn.pivotY))
                }
                // UIKit contexts are flipped; CoreText draws upright with a flipped text matrix.
                context.textMatrix = CGAffineTransform(scaleX: 1, y: -1)
                for line in label.lines {
                    context.textPosition = line.origin
                    CTLineDraw(line.line, context)
                }
                if label.rotation != nil { context.restoreGState() }
            }
        }
    }

    /// The colour for the view background: the palette's `background` token.
    package func backgroundColor(for diagram: MermaidDiagram, dark: Bool) -> CGColor? {
        let palette = dark ? diagram.scene.dark : diagram.scene.light
        return palette.color(Tokens.background).map(Self.cgColor)
    }

    /// `style`'s `background` colour for the light or `dark` scheme.
    package func backgroundColor(_ style: MermaidStyle, dark: Bool) -> CGColor? {
        palette(style, dark: dark).color(Tokens.background).map(Self.cgColor)
    }

    /// Fills `rect` with the background colour.
    package func drawBackground(_ diagram: MermaidDiagram, in context: CGContext, dark: Bool, rect: CGRect) {
        fillBackground(backgroundColor(for: diagram, dark: dark), context, rect)
    }

    /// Fills `rect` with `style`'s background colour for the light or `dark` scheme.
    package func drawBackground(_ style: MermaidStyle, in context: CGContext, dark: Bool, rect: CGRect) {
        fillBackground(backgroundColor(style, dark: dark), context, rect)
    }

    /// Fills `rect` with `style`'s background colour over `diagram`'s source `themeVariables`.
    package func drawBackground(_ style: MermaidStyle, _ diagram: MermaidDiagram, in context: CGContext, dark: Bool, rect: CGRect) {
        let color = palette(style, dark: dark, diagram: diagram).color(Tokens.background).map { Self.cgColor($0) }
        fillBackground(color, context, rect)
    }

    private func fillBackground(_ color: CGColor?, _ context: CGContext, _ rect: CGRect) {
        guard let color, color.alpha > 0 else { return }
        context.saveGState()
        context.setFillColor(color)
        context.fill(rect)
        context.restoreGState()
    }

    /// An sRGB `CGColor` for a core colour.
    package static func cgColor(_ c: Rgba) -> CGColor {
        CGColor(srgbRed: CGFloat(c.red) / 255.0, green: CGFloat(c.green) / 255.0, blue: CGFloat(c.blue) / 255.0, alpha: CGFloat(c.alpha) / 255.0)
    }

    /// Picks the colour cache slot for `palette` (true: slot B), keeping the last two palettes.
    private func useSlotB(_ palette: Palette) -> Bool {
        if paletteA == palette { return false }
        if paletteB == palette { return true }
        // Replace the older slot: B moves to A, the new palette takes B.
        paletteA = paletteB
        colorsA = colorsB
        paletteB = palette
        colorsB.removeAll()
        return true
    }

    private func color(_ ref: ColorRef, _ palette: Palette, _ slotB: Bool) -> CGColor? {
        if let cached = slotB ? colorsB[ref] : colorsA[ref] { return cached }
        let resolved: CGColor?
        switch ref {
        case .literal(let rgba): resolved = Self.cgColor(rgba)
        case .token(let name): resolved = palette.color(name).map(Self.cgColor)
        }
        guard let resolved else { return nil }
        if slotB { colorsB[ref] = resolved } else { colorsA[ref] = resolved }
        return resolved
    }

    private func prepare(_ diagram: MermaidDiagram) -> PreparedScene {
        if let current = prepared, current.diagram === diagram { return current }
        prepareCount += 1
        var ops: [PreparedOp] = []
        var fonts: [FontKey: CTFont] = [:]
        flatten(diagram.scene.ops, &ops, &fonts)
        let p = PreparedScene(diagram: diagram, ops: ops)
        prepared = p
        return p
    }

    private func flatten(_ ops: [DrawOp], _ out: inout [PreparedOp], _ fonts: inout [FontKey: CTFont]) {
        // Groups nest one level in milestone 1; an explicit stack keeps deeper nesting off the call stack.
        var stack: [(ops: [DrawOp], index: Int)] = [(ops, 0)]
        while var top = stack.popLast() {
            guard top.index < top.ops.count else { continue }
            let op = top.ops[top.index]
            top.index += 1
            stack.append(top)
            switch op {
            case .group(let group):
                stack.append((group.ops, 0))
            case .path(let path):
                out.append(.shape(PreparedShape(path: Self.path(path.commands), fill: path.fill, stroke: path.stroke)))
            case .rect(let rect):
                let box = CGRect(x: rect.x, y: rect.y, width: rect.width, height: rect.height)
                let cgPath: CGPath
                if rect.cornerRadius > 0 {
                    // Continuous ("squircle") corners on iOS, at the same radius.
                    cgPath = UIBezierPath(roundedRect: box, cornerRadius: CGFloat(rect.cornerRadius)).cgPath
                } else {
                    cgPath = CGPath(rect: box, transform: nil)
                }
                out.append(.shape(PreparedShape(path: cgPath, fill: rect.fill, stroke: rect.stroke)))
            case .ellipse(let e):
                let box = CGRect(x: e.centerX - e.radiusX, y: e.centerY - e.radiusY, width: e.radiusX * 2.0, height: e.radiusY * 2.0)
                out.append(.shape(PreparedShape(path: CGPath(ellipseIn: box, transform: nil), fill: e.fill, stroke: e.stroke)))
            case .text(let text):
                out.append(.text(prepareText(text, &fonts)))
            }
        }
    }

    private func prepareText(_ text: DrawOp.Text, _ fonts: inout [FontKey: CTFont]) -> PreparedText {
        let fontKey = FontKey(size: text.size, weight: text.weight)
        let font: CTFont
        if let cached = fonts[fontKey] {
            font = cached
        } else {
            font = measurer.ctFont(size: text.size, weight: text.weight)
            fonts[fontKey] = font
        }
        // The same attributed string the measurer typeset: styled runs, and the paragraph direction
        // (natural for `auto`), so each line keeps its paragraph context and draws as measured.
        let string: CFAttributedString
        if text.spans.isEmpty && text.direction == .auto {
            string = measurer.attributedString(text.text, font: font)
        } else {
            string = measurer.attributedString(text.text, size: text.size, weight: text.weight, spans: text.spans, direction: text.direction)
        }
        let typesetter = CTTypesetterCreateWithAttributedString(string)
        let units = Array(text.text.utf16)
        var lines: [PreparedLine] = []
        lines.reserveCapacity(text.lines.count)
        for line in text.lines {
            // Trailing spaces draw nothing and are not in the measured width; draw the same visible run.
            let start = line.start < 0 ? 0 : (line.start > units.count ? units.count : line.start)
            let end = CoreTextMeasurer.visibleEnd(units, start, line.end)
            if end <= start { continue }
            var ctLine = CTTypesetterCreateLine(typesetter, CFRange(location: start, length: end - start))
            if line.hyphen,
                let piece = CFAttributedStringCreateWithSubstring(nil, string, CFRange(location: start, length: end - start)),
                let hyphenated = CFAttributedStringCreateMutableCopy(nil, 0, piece)
            {
                // A word broken across lines (TextRequest.breakWords): its piece and a hyphen, in the base font.
                let at = CFAttributedStringGetLength(hyphenated)
                CFAttributedStringReplaceString(hyphenated, CFRange(location: at, length: 0), "-" as CFString)
                CFAttributedStringSetAttribute(hyphenated, CFRange(location: at, length: 1), kCTFontAttributeName, font)
                ctLine = CTLineCreateWithAttributedString(hyphenated)
            }
            lines.append(PreparedLine(line: ctLine, origin: CGPoint(x: line.x, y: line.baseline)))
        }
        return PreparedText(color: text.color, lines: lines, rotation: text.rotation)
    }

    static func path(_ commands: [PathCommand]) -> CGPath {
        let path = CGMutablePath()
        for command in commands {
            switch command {
            case .moveTo(let x, let y): path.move(to: CGPoint(x: x, y: y))
            case .lineTo(let x, let y): path.addLine(to: CGPoint(x: x, y: y))
            case .cubicTo(let x1, let y1, let x2, let y2, let x, let y):
                path.addCurve(to: CGPoint(x: x, y: y), control1: CGPoint(x: x1, y: y1), control2: CGPoint(x: x2, y: y2))
            case .close: path.closeSubpath()
            }
        }
        return path
    }

    private struct FontKey: Hashable {
        let size: Double
        let weight: Int
    }

    private struct PreparedShape {
        let path: CGPath
        let fill: ColorRef?
        let stroke: Stroke?
        let dash: [CGFloat]

        init(path: CGPath, fill: ColorRef?, stroke: Stroke?) {
            self.path = path
            self.fill = fill
            self.stroke = stroke
            self.dash = stroke.map { $0.dash.map { CGFloat($0) } } ?? []
        }
    }

    private struct PreparedLine {
        let line: CTLine
        let origin: CGPoint
    }

    private struct PreparedText {
        let color: ColorRef
        let lines: [PreparedLine]
        /// A turned label (a git graph's commit ids): degrees clockwise on screen about a pivot.
        let rotation: TextRotation?
    }

    private enum PreparedOp {
        case shape(PreparedShape)
        case text(PreparedText)
    }

    private struct PreparedScene {
        let diagram: MermaidDiagram
        let ops: [PreparedOp]
    }
}
#endif
