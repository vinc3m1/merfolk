// Draws a scene into a CGContext, for MermaidUIView and the SwiftUI MermaidView. Mirrors
// merfolk-android's SceneRenderer.kt.
#if canImport(UIKit)
import CoreGraphics
import CoreText
import UIKit
import os
@_spi(Preview) import MerfolkCore

/// Draws a diagram's scene with CoreGraphics (native architecture doc, section 8, "Drawing").
///
/// The context must be in diagram points with UIKit's orientation (origin top left, y down), as in
/// `UIView.draw(_:)` or `UIGraphicsImageRenderer`; the caller applies any fit-to-width scale.
/// Text is drawn line by line with `CTLine`s at the measured baselines, built from the stored line
/// ranges with the measurer's fonts, and is never re-wrapped. Styled runs and right-to-left
/// paragraphs come from the same attributed string the measurer used, and a `CTLine` is placed by
/// its left edge in either direction. Colours are looked up in the light or dark palette (with the
/// style's host colours) on every draw, so a scheme or colour change is a repaint. Rounded rectangles
/// use iOS's continuous corners (theming doc, section 2).
///
/// Paths and lines are built once per scene: a view's diagrams come with them, built off the main
/// thread with the scene by the measurer that measured it (so a diagram laid out before a text-size
/// change still draws with its own fonts until the new one arrives); any other diagram is prepared on
/// its first draw. Only the ops that reach the context's clip are drawn, so a zoomed-in or very tall
/// diagram costs what shows of it.
///
/// Not thread-safe (it caches resolved colours): use one renderer per view, on one thread.
/// Internal tier (`package`): for merfolk's own modules and tests; it changes without notice.
package final class SceneRenderer {
    package let measurer: CoreTextMeasurer
    /// The last diagram this renderer prepared itself (one that came without its preparation), and that preparation.
    private weak var preparedFor: MermaidDiagram?
    private var prepared: PreparedScene?
    // Resolved colours for the last two palettes drawn with (light and dark, usually).
    private var paletteA: Palette?
    private var colorsA: [ColorRef: CGColor] = [:]
    private var paletteB: Palette?
    private var colorsB: [ColorRef: CGColor] = [:]
    // The last style colours resolved, and their palettes: light, dark, light and dark with high contrast.
    private var resolvedColors: [MermaidToken: MermaidColor] = [:]
    private var resolved: [Palette?] = [Theme.neoLite.light, Theme.neoLite.dark, nil, nil]
    // The same for the last diagram drawn (weak: the renderer outlives diagrams).
    private weak var sourceDiagram: MermaidDiagram?
    private var sourceColors: [MermaidToken: MermaidColor] = [:]
    private var sourcePalettes: [Palette?] = [nil, nil, nil, nil]
    // The contrast floor's colours for the last two diagrams and palettes drawn with high contrast.
    private var floorA: Floor?
    private var floorB: Floor?

    /// Times a `draw` method ran, for tests.
    package private(set) var drawCount = 0

    /// Times this renderer built paths and lines for a new diagram itself (one without its
    /// preparation), for tests.
    package private(set) var prepareCount = 0

    /// Ops drawn by the last `draw` (those inside the clip), for tests.
    package private(set) var lastDrawnOps = 0

    /// Whether a diagram's own preparation is drawn (``PreparedScene``); else this renderer makes its own.
    private let usesDiagramPreparation: Bool

    /// `usesDiagramPreparation` false: draws with lines and paths of its own (made by the measurer that
    /// made the diagram's, when it has them), for a draw off the main thread: a cached diagram's are
    /// the views', drawn on the main thread.
    package init(measurer: CoreTextMeasurer, usesDiagramPreparation: Bool = true) {
        self.measurer = measurer
        self.usesDiagramPreparation = usesDiagramPreparation
    }

    /// Draws `diagram` with the scene's dark palette when `dark`, else its light one.
    package func draw(_ diagram: MermaidDiagram, in context: CGContext, dark: Bool) {
        draw(diagram, in: context, palette: dark ? diagram.scene.dark : diagram.scene.light)
    }

    /// Draws `diagram` with `style`'s colours for the light or `dark` scheme: neo-lite's, with
    /// `MermaidStyle.colors` applied, and with `high` contrast, the high-contrast colours and the
    /// contrast floor (``ContrastFloor``). A colour change is a repaint: the scene and its paths are reused.
    package func draw(_ diagram: MermaidDiagram, in context: CGContext, style: MermaidStyle, dark: Bool, high: Bool = false) {
        let palette = palette(style, dark: dark, diagram: diagram, high: high)
        drawCount += 1
        MermaidDebug.counters.withLock { $0.draws += 1 }
        let p = prepare(diagram)
        lastDrawnOps = drawPrepared(p.ops, in: context, palette: palette, floor: high ? floor(diagram, palette, dark).ops : nil)
    }

    /// `style`'s palette, resolved again only when its colours change.
    package func palette(_ style: MermaidStyle, dark: Bool, high: Bool = false) -> Palette {
        if style.colors != resolvedColors {
            resolvedColors = style.colors
            resolved = [nil, nil, nil, nil]
        }
        let k = (dark ? 1 : 0) + (high ? 2 : 0)
        if let p = resolved[k] { return p }
        let p = style.palette(dark: dark, high: high)
        resolved[k] = p
        return p
    }

    /// `style`'s palette over `diagram`'s own palette (its family's tokens) and source `themeVariables`
    /// (those its `sourceStyles` kept), resolved again only when the colours or the diagram change.
    package func palette(_ style: MermaidStyle, dark: Bool, diagram: MermaidDiagram?, high: Bool = false) -> Palette {
        guard let diagram else { return palette(style, dark: dark, high: high) }
        if sourceDiagram !== diagram || style.colors != sourceColors {
            sourceDiagram = diagram
            sourceColors = style.colors
            sourcePalettes = [nil, nil, nil, nil]
        }
        let k = (dark ? 1 : 0) + (high ? 2 : 0)
        if let p = sourcePalettes[k] { return p }
        let p = style.palette(dark: dark, high: high, scene: diagram.scene)
        sourcePalettes[k] = p
        return p
    }

    /// Draws `diagram` with `palette`'s colours.
    package func draw(_ diagram: MermaidDiagram, in context: CGContext, palette: Palette) {
        drawCount += 1
        MermaidDebug.counters.withLock { $0.draws += 1 }
        let p = prepare(diagram)
        lastDrawnOps = drawPrepared(p.ops, in: context, palette: palette, floor: nil)
    }

    /// The floor's colours for `diagram` in `palette`, from the last two kept, else computed (lazily, per list).
    private func floor(_ diagram: MermaidDiagram, _ palette: Palette, _ dark: Bool) -> Floor {
        if let f = floorB, f.diagram === diagram, f.dark == dark, f.palette == palette { return f }
        if let f = floorA, f.diagram === diagram, f.dark == dark, f.palette == palette { return f }
        let f = Floor(diagram, palette, dark)
        floorA = floorB
        floorB = f
        return f
    }

    /// The contrast floor's colours for one diagram and palette: its main ops', pinned header's, column's and corner's.
    private final class Floor {
        weak var diagram: MermaidDiagram?
        let palette: Palette
        let dark: Bool
        private let scene: Scene
        private(set) lazy var ops: [Rgba?] = ContrastFloor.paint(scene.ops, palette, dark: dark)
        private(set) lazy var header: [Rgba?] = ContrastFloor.paint(scene.stickyHeader?.ops ?? [], palette, dark: dark)
        private(set) lazy var column: [Rgba?] = ContrastFloor.paint(scene.stickyColumn?.ops ?? [], palette, dark: dark)
        private(set) lazy var corner: [Rgba?] = ContrastFloor.paint(scene.stickyColumn?.corner ?? [], palette, dark: dark)

        init(_ diagram: MermaidDiagram, _ palette: Palette, _ dark: Bool) {
            self.diagram = diagram
            self.palette = palette
            self.dark = dark
            self.scene = diagram.scene
        }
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
        headerShift: CGFloat, height: CGFloat, high: Bool = false
    ) {
        guard let column = diagram.scene.stickyColumn, shift > 0, fit.scale > 0 else { return }
        let palette = self.palette(style, dark: dark, diagram: diagram, high: high)
        let floor = high ? floor(diagram, palette, dark) : nil
        let p = prepare(diagram)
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
        drawPrepared(p.column, in: context, palette: palette, floor: floor?.column)
        context.translateBy(x: 0, y: headerShift)
        drawPrepared(p.corner, in: context, palette: palette, floor: floor?.corner)
    }

    /// Draws `diagram`'s pinned header `shift` diagram points below its own place (``stickyShift(_:fit:visibleTop:)``),
    /// over a band of the background colour as wide as the view (`width` points), moving sideways with
    /// the diagram placed by `fit`. `context` is in the view's points.
    package func drawStickyHeader(
        _ diagram: MermaidDiagram, in context: CGContext, style: MermaidStyle, dark: Bool, fit: DiagramFit, shift: CGFloat, width: CGFloat,
        high: Bool = false
    ) {
        guard let sticky = diagram.scene.stickyHeader, shift > 0, fit.scale > 0 else { return }
        let palette = self.palette(style, dark: dark, diagram: diagram, high: high)
        let ops = prepare(diagram).sticky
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
        drawPrepared(ops, in: context, palette: palette, floor: high ? floor(diagram, palette, dark).header : nil)
    }

    /// Draws the ops of `ops` that reach the context's clip; returns how many. `floor` is the contrast
    /// floor's colours for `ops` (two per op: a text's colour, a shape's stroke), or nil for none.
    @discardableResult
    private func drawPrepared(_ ops: [PreparedScene.Op], in context: CGContext, palette: Palette, floor: [Rgba?]?) -> Int {
        let slotB = useSlotB(palette)
        context.saveGState()
        defer { context.restoreGState() }
        context.setLineJoin(.miter)
        context.setLineCap(.butt)
        context.setMiterLimit(4)  // SVG's default
        // The clip in diagram points: an op wholly outside it draws nothing, so it is skipped.
        let clip = context.boundingBoxOfClipPath
        var drawn = 0
        for (i, op) in ops.enumerated() {
            guard op.bounds.intersects(clip) else { continue }
            drawn += 1
            switch op.kind {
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
                } else if let stroke = shape.stroke, stroke.width > 0,
                    let color = floor?[2 * i + 1].map(Self.cgColor) ?? color(stroke.color, palette, slotB), color.alpha > 0
                {
                    context.setStrokeColor(color)
                    context.setLineWidth(CGFloat(stroke.width))
                    context.setLineDash(phase: 0, lengths: shape.dash)
                    context.addPath(shape.path)
                    context.strokePath()
                }
            case .text(let label):
                guard let color = floor?[2 * i].map(Self.cgColor) ?? color(label.color, palette, slotB), color.alpha > 0 else { continue }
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
        return drawn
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

    /// Fills `rect` with `style`'s background colour over `diagram`'s source `themeVariables`, with `high` contrast or not.
    package func drawBackground(_ style: MermaidStyle, _ diagram: MermaidDiagram, in context: CGContext, dark: Bool, rect: CGRect, high: Bool = false) {
        let color = palette(style, dark: dark, diagram: diagram, high: high).color(Tokens.background).map { Self.cgColor($0) }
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

    /// `diagram`'s preparation: the one it came with, else this renderer's own, made on first use.
    private func prepare(_ diagram: MermaidDiagram) -> PreparedScene {
        if usesDiagramPreparation, let p = diagram.prepared {
            p.noteDrawn()
            return p
        }
        if let current = prepared, preparedFor === diagram { return current }
        prepareCount += 1
        // A copy of the diagram's own preparation, when it has one: made by the measurer that made it, or
        // by the one a headless render says measured it.
        let p = PreparedScene(diagram.scene, measurer: diagram.prepared?.measurer ?? diagram.measuredWith ?? measurer)
        prepared = p
        preparedFor = diagram
        return p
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
}

/// A scene's paths and lines, ready to draw, for its main ops and its pinned header, column and
/// corner. Made once per scene by the measurer that measured it (on a lane of the render pool in the
/// views, kept with the scene in the scene cache), then only read, on the main thread: CoreText's
/// layout objects (`CTLine`) are to be used on one thread at a time, so a draw off the main thread
/// (``MermaidDiagram/image(style:dark:scale:)``, `draw(in:)` from another thread) prepares lines of
/// its own. CoreGraphics paths are immutable once made.
package final class PreparedScene: @unchecked Sendable {
    // @unchecked: every field is a let of CoreText and CoreGraphics objects, never changed after init, and
    // drawn on the main thread only (its lines are made on one lane, then handed over); its count of draws,
    // for tests, is behind a lock.
    let ops: [Op]
    let sticky: [Op]
    let column: [Op]
    let corner: [Op]
    /// The measurer that made it (and measured the scene).
    let measurer: CoreTextMeasurer
    /// Times a renderer drew from it.
    private let draws = OSAllocatedUnfairLock(initialState: 0)

    /// Times a renderer drew from it (a draw on the main thread does; one off it never does), for tests.
    package var drawCount: Int { draws.withLock { $0 } }

    /// A renderer draws from it.
    func noteDrawn() { draws.withLock { $0 += 1 } }

    init(_ scene: Scene, measurer: CoreTextMeasurer) {
        self.measurer = measurer
        var fonts: [FontKey: CTFont] = [:]
        ops = Self.flatten(scene.ops, measurer, &fonts)
        sticky = Self.flatten(scene.stickyHeader?.ops ?? [], measurer, &fonts)
        column = Self.flatten(scene.stickyColumn?.ops ?? [], measurer, &fonts)
        corner = Self.flatten(scene.stickyColumn?.corner ?? [], measurer, &fonts)
    }

    /// One draw op ready for the context, with the box (diagram points) it can paint in, for culling.
    struct Op {
        let kind: Kind
        let bounds: CGRect
    }

    enum Kind {
        case shape(Shape)
        case text(Text)
    }

    struct Shape {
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

    struct Line {
        let line: CTLine
        let origin: CGPoint
    }

    struct Text {
        let color: ColorRef
        let lines: [Line]
        /// A turned label (a git graph's commit ids): degrees clockwise on screen about a pivot.
        let rotation: TextRotation?
    }

    private struct FontKey: Hashable {
        let size: Double
        let weight: Int
    }

    private static func flatten(_ ops: [DrawOp], _ measurer: CoreTextMeasurer, _ fonts: inout [FontKey: CTFont]) -> [Op] {
        var out: [Op] = []
        // Groups nest; an explicit stack keeps deep nesting off the call stack.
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
                let cgPath = SceneRenderer.path(path.commands)
                out.append(Op(kind: .shape(Shape(path: cgPath, fill: path.fill, stroke: path.stroke)), bounds: outset(cgPath.boundingBoxOfPath, path.stroke)))
            case .rect(let rect):
                let box = CGRect(x: rect.x, y: rect.y, width: rect.width, height: rect.height)
                let cgPath: CGPath
                if rect.cornerRadius > 0 {
                    // Continuous ("squircle") corners on iOS, at the same radius.
                    cgPath = UIBezierPath(roundedRect: box, cornerRadius: CGFloat(rect.cornerRadius)).cgPath
                } else {
                    cgPath = CGPath(rect: box, transform: nil)
                }
                out.append(Op(kind: .shape(Shape(path: cgPath, fill: rect.fill, stroke: rect.stroke)), bounds: outset(box, rect.stroke)))
            case .ellipse(let e):
                let box = CGRect(x: e.centerX - e.radiusX, y: e.centerY - e.radiusY, width: e.radiusX * 2.0, height: e.radiusY * 2.0)
                out.append(Op(kind: .shape(Shape(path: CGPath(ellipseIn: box, transform: nil), fill: e.fill, stroke: e.stroke)), bounds: outset(box, e.stroke)))
            case .text(let text):
                out.append(Op(kind: .text(prepareText(text, measurer, &fonts)), bounds: textBounds(text)))
            }
        }
        return out
    }

    /// `b` grown by what a stroke can paint outside the outline: half its width, as far as a miter at
    /// SVG's limit of 4 (twice the width), and a point for anti-aliasing.
    private static func outset(_ b: CGRect, _ stroke: Stroke?) -> CGRect {
        let w: CGFloat = if let stroke, stroke.width > 0 { CGFloat(stroke.width * 2.0) } else { 0 }
        return b.insetBy(dx: -(w + 1), dy: -(w + 1))
    }

    /// Where `text` can paint: its box, grown by a font size each way for glyphs that overhang it
    /// (italics, a hyphen); a turned label, the square about its pivot that holds the box turned any way.
    private static func textBounds(_ text: DrawOp.Text) -> CGRect {
        let pad = text.size + 2.0
        let box = text.box
        guard let turn = text.rotation else {
            return CGRect(x: box.x - pad, y: box.y - pad, width: box.width + 2 * pad, height: box.height + 2 * pad)
        }
        var r = 0.0
        for cx in [box.x, box.x + box.width] {
            for cy in [box.y, box.y + box.height] {
                let dx = cx - turn.pivotX
                let dy = cy - turn.pivotY
                let d = (dx * dx + dy * dy).squareRoot()
                if d > r { r = d }
            }
        }
        let reach = r + pad
        return CGRect(x: turn.pivotX - reach, y: turn.pivotY - reach, width: 2 * reach, height: 2 * reach)
    }

    private static func prepareText(_ text: DrawOp.Text, _ measurer: CoreTextMeasurer, _ fonts: inout [FontKey: CTFont]) -> Text {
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
        var lines: [Line] = []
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
            lines.append(Line(line: ctLine, origin: CGPoint(x: line.x, y: line.baseline)))
        }
        return Text(color: text.color, lines: lines, rotation: text.rotation)
    }
}
#endif
