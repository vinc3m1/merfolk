// Rendering without a view: a source to a MermaidDiagram, an image or a host's CGContext. Stable
// tier. Mirrors merfolk-android's MermaidDiagram.render, toBitmap and draw.
#if canImport(UIKit)
import UIKit
@_spi(Preview) import MerfolkCore

extension MermaidDiagram {
    /// Renders `source` now, on this thread, with no view: a complete source, laid out for content
    /// `width` points wide (infinite, the default, lays it out as authored) with `style` and
    /// `options`, measured with the system's fonts at `contentSizeCategory` (Dynamic Type). Uses the
    /// views' scene cache and ``MermaidConfiguration``'s limits and work budget. Draw the result with
    /// ``draw(in:style:dark:)`` or ``image(style:dark:scale:)``, or read its elements.
    ///
    /// Blocking and synchronous: a large diagram can take a while, so call it off the main thread.
    /// Throws a ``MermaidFailure`` when the source cannot be drawn or has nothing to draw.
    public static func render(
        _ source: String,
        width: Double = .infinity,
        style: MermaidStyle = MermaidStyle(),
        options: MermaidOptions = MermaidOptions(),
        contentSizeCategory: UIContentSizeCategory = .large
    ) throws(MermaidFailure) -> MermaidDiagram {
        let measurer = CoreTextMeasurer(font: style.font, contentSizeCategory: contentSizeCategory, locale: .current)
        let control = Control(workBudget: MermaidConfiguration.workBudget ?? Control.unlimited)
        let target = options.target(width: width, minimumTextSize: Viewport.defaultMinTextSize)
        switch RenderPipeline.renderComplete(source, measurer, style, control, target: target) {
        case .ready(let d):
            return MermaidDiagram(d.scene, d.diagnostics, isPartial: false, stream: 0, prepared: d.prepared, type: d.type, measuredWith: measurer)
        case .failed(let diagnostics): throw MermaidFailure(diagnostics: diagnostics)
        case .empty, .cancelled: throw MermaidFailure(diagnostics: [])
        }
    }

    /// Draws the diagram into `context` at its origin, in diagram points, with UIKit's coordinates
    /// (origin at the top left, y down: a `UIGraphicsImageRenderer` context, or a view's `draw(_:)`).
    /// Scale the context first for more pixels per point, and clip it if it must not draw past
    /// ``size``. The background (the theme's `background` colour) is drawn when
    /// ``MermaidStyle/drawBackground``; `dark` picks the palette, by default the one `style` picks for
    /// the current trait collection. Text is drawn as ``render(_:width:style:options:contentSizeCategory:)``
    /// measured it (a view's diagram, with the default text size). Any thread: each call draws with a
    /// renderer of its own.
    public func draw(in context: CGContext, style: MermaidStyle = MermaidStyle(), dark: Bool? = nil) {
        let isDark = dark ?? style.isDark(UITraitCollection.current)
        let renderer = SceneRenderer(measurer: measuredWith ?? CoreTextMeasurer(font: style.font))
        if style.drawBackground {
            renderer.drawBackground(style, self, in: context, dark: isDark, rect: CGRect(origin: .zero, size: size))
        }
        renderer.draw(self, in: context, style: style, dark: isDark)
    }

    /// The whole diagram as an image at its natural size, ``size`` points rounded up, `scale` pixels per
    /// point (the main screen's by default, 0), in 8-bit sRGB with transparency where nothing is drawn.
    /// As ``draw(in:style:dark:)``; mind the memory a tall diagram takes (4 bytes a pixel). Any thread.
    public func image(style: MermaidStyle = MermaidStyle(), dark: Bool? = nil, scale: CGFloat = 0) -> UIImage {
        let format = UIGraphicsImageRendererFormat()
        if scale > 0 { format.scale = scale }
        format.opaque = false
        // 8-bit sRGB, as the scene's colours are: the same pixels on every screen.
        format.preferredRange = .standard
        let canvas = CGSize(width: max(1, size.width.rounded(.up)), height: max(1, size.height.rounded(.up)))
        return UIGraphicsImageRenderer(size: canvas, format: format).image { ctx in
            self.draw(in: ctx.cgContext, style: style, dark: dark)
        }
    }
}
#endif
