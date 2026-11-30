// The UIKit parts of MerfolkCore's MermaidDiagram: its size as a CGSize, what VoiceOver says for it
// with MermaidConfiguration.strings, and the drawing slot's contents; and DiagramFit, how a diagram sits
// in a view. Rendering and drawing are in MermaidImage.swift. Mirrors merfolk-android's
// MermaidDiagrams.kt and DiagramFit.kt.
#if canImport(UIKit)
import CoreGraphics
@_spi(Preview) import MerfolkCore

extension MermaidDiagram {
    /// The diagram's natural size in points (``width`` x ``height``). Views scale it down to fit, never up.
    public var size: CGSize { CGSize(width: width, height: height) }

    /// What VoiceOver says for the whole diagram: its ``accessibilityTitle``, else the ``summary`` in
    /// ``MermaidConfiguration/strings`` (its English text by default).
    public var accessibilityLabel: String { accessibilityLabel(strings: MermaidConfiguration.strings) }

    /// The renderer's paths and lines for `scene`, made off the main thread with it by the measurer that
    /// measured it; nil for a diagram a renderer prepares itself on first draw.
    package var prepared: PreparedScene? { (drawing as? DiagramDrawing)?.prepared }

    /// The measurer ``render(_:width:style:options:contentSizeCategory:)`` laid the diagram out with, so
    /// ``draw(in:style:dark:)`` draws its text the same. Nil from a view.
    package var measuredWith: CoreTextMeasurer? { (drawing as? DiagramDrawing)?.measuredWith }
}

/// What a diagram's `drawing` slot holds on iOS: the renderer's preparation of its scene and the
/// measurer a headless render laid it out with (``MermaidDiagram/prepared``,
/// ``MermaidDiagram/measuredWith``). Mirrors merfolk-android's `DiagramDrawing`.
package struct DiagramDrawing: Sendable {
    package let prepared: PreparedScene?
    package let measuredWith: CoreTextMeasurer?

    package init(prepared: PreparedScene?, measuredWith: CoreTextMeasurer? = nil) {
        self.prepared = prepared
        self.measuredWith = measuredWith
    }
}

/// How a diagram sits in a view's bounds: scaled down to fit, never up past 1x, and centred.
/// Scaling is a view transform, never a re-layout (native architecture doc, section 8, "Sizing").
/// Internal tier (`package`): for merfolk's own modules and tests; it changes without notice.
package struct DiagramFit: Hashable, Sendable {
    /// View points per diagram point, at most 1.
    package let scale: CGFloat
    /// Left edge of the diagram in the view, in points.
    package let offsetX: CGFloat
    /// Top edge of the diagram in the view, in points.
    package let offsetY: CGFloat

    /// A view point in diagram points.
    package func toDiagram(_ point: CGPoint) -> CGPoint {
        let s = scale > 0 ? scale : 1
        return CGPoint(x: (point.x - offsetX) / s, y: (point.y - offsetY) / s)
    }

    /// A diagram rectangle in view points.
    package func toView(_ rect: CGRect) -> CGRect {
        CGRect(x: rect.minX * scale + offsetX, y: rect.minY * scale + offsetY, width: rect.width * scale, height: rect.height * scale)
    }

    /// The element under view point `point` as drawn, with a diagram's pinned header and column
    /// (``MermaidDiagram/hasStickyHeader``, ``MermaidDiagram/hasStickyColumn``) where
    /// ``SceneRenderer/drawStickyHeader(_:in:style:dark:fit:shift:width:)`` and
    /// ``SceneRenderer/drawStickyColumn(_:in:style:dark:fit:shift:headerShift:height:)`` draw them for
    /// the same `visibleLeft` and `visibleTop` (view points): a tap on a pinned label hits that label's
    /// element, and what a pinned band covers is never hit through it (the corner where the two meet
    /// hits nothing). `tolerance` is in points on screen. Mirrors merfolk-android's `DiagramFit.hitTest`.
    public func hitTest(_ diagram: MermaidDiagram, at point: CGPoint, tolerance: CGFloat, visibleLeft: CGFloat, visibleTop: CGFloat) -> MermaidElement? {
        let scene = diagram.scene
        var dy: CGFloat = 0
        var dx: CGFloat = 0
        if let h = scene.stickyHeader { dy = SceneRenderer.pin(h.top, h.bottom, scene.height, origin: offsetY, scale: scale, visible: visibleTop) }
        if let c = scene.stickyColumn { dx = SceneRenderer.pin(c.left, c.right, scene.width, origin: offsetX, scale: scale, visible: visibleLeft) }
        let p = toDiagram(point)
        // Screen points to diagram points: divide by the zoom scale.
        let t = Double(scale > 0 ? tolerance / scale : tolerance)
        let px = Double(p.x)
        let py = Double(p.y)
        var inHeader = false
        var inColumn = false
        if let h = scene.stickyHeader, dy > 0 { inHeader = py >= h.top + Double(dy) && py <= h.bottom + Double(dy) }
        if let c = scene.stickyColumn, dx > 0 { inColumn = px >= c.left + Double(dx) && px <= c.right + Double(dx) }
        if inHeader && inColumn { return nil }
        if inHeader, let h = scene.stickyHeader {
            guard let hit = diagram.hitTest(x: px, y: py - Double(dy), tolerance: t) else { return nil }
            return hit.bounds.top <= h.bottom && hit.bounds.bottom >= h.top ? hit : nil
        }
        if inColumn, let c = scene.stickyColumn {
            guard let hit = diagram.hitTest(x: px - Double(dx), y: py, tolerance: t) else { return nil }
            return hit.bounds.left <= c.right && hit.bounds.right >= c.left ? hit : nil
        }
        return diagram.hitTest(x: px, y: py, tolerance: t)
    }

    /// The fit of a `width` x `height` diagram into `bounds`.
    package static func of(width: Double, height: Double, in bounds: CGSize) -> DiagramFit {
        var zoom = 1.0
        if width > 0.0 && Double(bounds.width) < width { zoom = Double(bounds.width) / width }
        if height > 0.0 && Double(bounds.height) < height * zoom { zoom = Double(bounds.height) / height }
        if zoom < 0.0 { zoom = 0.0 }
        let offsetX = (Double(bounds.width) - width * zoom) / 2.0
        let offsetY = (Double(bounds.height) - height * zoom) / 2.0
        return DiagramFit(scale: CGFloat(zoom), offsetX: CGFloat(offsetX), offsetY: CGFloat(offsetY))
    }

    /// The size a diagram asks for: its natural width capped at `maxWidth` (unbounded when nil),
    /// and the height that follows from that width.
    package static func desiredSize(width: Double, height: Double, maxWidth: CGFloat?) -> CGSize {
        var w = width
        if let maxWidth, maxWidth.isFinite, Double(maxWidth) < w { w = Double(maxWidth) }
        if w < 0 { w = 0 }
        let zoom = width > 0.0 && w < width ? w / width : 1.0
        let h = height * zoom
        return CGSize(width: w, height: h < 0 ? 0 : h)
    }
}
#endif
