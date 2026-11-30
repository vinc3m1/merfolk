// Pan and zoom maths for MermaidUIView: pure functions of sizes, no view state. Mirrors
// merfolk-android's zoom maths.
#if canImport(UIKit)
import CoreGraphics
import UIKit

/// The zoom scales of one diagram in one view, in view points per diagram point.
///
/// - `fit`: the whole diagram in the view's bounds (``DiagramFit/of(width:height:in:)``), at most 1.
/// - `readable`: `fit`, raised to `minimumTextSize / fontSize` when that is bigger, at most 1.
/// - `contain`: as large as the whole diagram fits the bounds, at most ``MermaidZoom/containMaxScale``
///   and the host's limit, never below `fit` (``containScale(width:height:in:maximumZoom:)``).
/// - `rest`: where the view starts and where double-tap and escape return: `fit`, `readable` or
///   `contain`, by the fit.
/// - `zoomed`: twice `readable` (with `.contain`, twice the larger of `readable` and `contain`), the
///   double-tap close-up, at most `maximum`.
/// - `minimum` / `maximum`: the pinch range. `minimum` is `fit`; `maximum` is the host's limit, but
///   never below `rest`.
///
/// Internal tier (`package`): for merfolk's own modules and tests; it changes without notice.
package struct MermaidZoomLevels: Hashable, Sendable {
    package let fit: CGFloat
    package let readable: CGFloat
    package let contain: CGFloat
    package let rest: CGFloat
    package let zoomed: CGFloat
    package let minimum: CGFloat
    package let maximum: CGFloat
    /// With `.contain`, `contain` is a double-tap stop.
    private let containStops: Bool

    /// The levels for a `width` x `height` diagram in `bounds`, with labels of `fontSize` points and
    /// a readable floor of `minimumTextSize` points (both before Dynamic Type, which scales them alike).
    package init(width: Double, height: Double, in bounds: CGSize, fit mode: MermaidFit, minimumTextSize: Double, fontSize: Double, maximumZoom: CGFloat) {
        let f = DiagramFit.of(width: width, height: height, in: bounds).scale
        let floor = Self.readableFloor(minimumTextSize: minimumTextSize, fontSize: fontSize)
        let r = max(f, floor)
        let c = max(f, Self.containScale(width: width, height: height, in: bounds, maximumZoom: maximumZoom))
        fit = f
        readable = r
        contain = c
        containStops = mode == .contain
        rest = mode == .readable ? r : mode == .contain ? c : f
        maximum = max(maximumZoom, rest)
        minimum = f > 0 ? min(f, rest) : rest
        zoomed = min((containStops ? max(r, c) : r) * 2, maximum)
    }

    /// The scale `.contain` rests at: a `width` x `height` diagram as large as fits `bounds`, at most
    /// ``MermaidZoom/containMaxScale`` and `maximumZoom`, but never below the plain fit (min(1, bounds /
    /// size) on each axis). An infinite side is unbounded and does not limit it, nor does a side the
    /// diagram has no size on; with neither limiting, 1. Mirrors merfolk-android's `DiagramFit.containZoom`.
    package static func containScale(width: Double, height: Double, in bounds: CGSize, maximumZoom: CGFloat) -> CGFloat {
        var fit = 1.0
        var most = Double.infinity
        if width > 0, bounds.width.isFinite {
            let z = Double(bounds.width) / width
            if z < most { most = z }
            if z < fit { fit = z }
        }
        if height > 0, bounds.height.isFinite {
            let z = Double(bounds.height) / height
            if z < most { most = z }
            if z < fit { fit = z }
        }
        if most == .infinity { return 1 }
        if most > MermaidZoom.containMaxScale { most = MermaidZoom.containMaxScale }
        if most > Double(maximumZoom) { most = Double(maximumZoom) }
        if fit < 0 { fit = 0 }
        return CGFloat(most < fit ? fit : most)
    }

    /// The levels for a `width` x `height` diagram in `bounds` under `zoom`, with labels of `fontSize`
    /// points.
    package init(width: Double, height: Double, in bounds: CGSize, zoom: MermaidZoom, fontSize: Double) {
        self.init(
            width: width, height: height, in: bounds, fit: zoom.fit, minimumTextSize: zoom.minTextSize, fontSize: fontSize,
            maximumZoom: CGFloat(zoom.maxScale)
        )
    }

    /// The range a pinch, a double tap or a zoom from code stays in under `gestures`: ``minimum`` to
    /// ``maximum`` with `.panAndZoom`; otherwise just ``rest``, so nothing zooms. As on Android
    /// (`DiagramViewport.minZoom` and `maxZoom`).
    package func range(for gestures: MermaidGestures) -> (minimum: CGFloat, maximum: CGFloat) {
        gestures == .panAndZoom ? (minimum, maximum) : (rest, rest)
    }

    /// The smallest scale at which `fontSize` text is still `minimumTextSize`, at most 1.
    package static func readableFloor(minimumTextSize: Double, fontSize: Double) -> CGFloat {
        guard fontSize > 0, minimumTextSize > 0 else { return 0 }
        return CGFloat(min(1.0, minimumTextSize / fontSize))
    }

    /// The double-tap stops, smallest first, with near-equal ones merged: fit, readable, zoomed; with
    /// `.contain`, contain too, so a small diagram's double tap zooms in from where it rests.
    package var stops: [CGFloat] {
        var levels = [fit, readable]
        if containStops {
            levels.append(contain)
            levels.sort()
        }
        levels.append(zoomed)
        var result: [CGFloat] = []
        for s in levels where s > 0 {
            if let last = result.last, s <= last * Self.sameScale { continue }
            result.append(s)
        }
        return result
    }

    /// The stop a double-tap at `current` goes to: the first at least ``doubleTapStep`` times
    /// `current`, or else back to the smallest. So it steps fit, readable, zoomed, and from any
    /// pinched-in zoom returns to the whole diagram.
    package func nextStop(after current: CGFloat) -> CGFloat {
        let all = stops
        for s in all where s >= current * Self.doubleTapStep { return s }
        return all.first ?? rest
    }

    /// Scales within 1% count as the same stop.
    package static let sameScale: CGFloat = 1.01

    /// A double-tap that would zoom in by less than this goes back to the whole diagram instead.
    package static let doubleTapStep: CGFloat = 1.2

    /// The largest pinch zoom by default, relative to the natural size. The same on Android.
    package static let defaultMaximumZoom = CGFloat(MermaidZoom.defaultMaxScale)

    /// The factor of the VoiceOver "Zoom in" and "Zoom out" actions. The same on Android.
    package static let accessibilityZoomStep: CGFloat = 1.5
}

extension DiagramFit {
    /// The size a diagram asks for at the scale it rests at: its width scaled to fit `maxWidth`
    /// (unbounded when nil), but never below `minimumScale` (then wider than `maxWidth` is cut to
    /// `maxWidth` and the rest pans), never above 1; the height follows that scale.
    package static func desiredSize(width: Double, height: Double, maxWidth: CGFloat?, minimumScale: CGFloat) -> CGSize {
        guard minimumScale > 0 else { return desiredSize(width: width, height: height, maxWidth: maxWidth) }
        var zoom = 1.0
        if let maxWidth, maxWidth.isFinite, width > 0, Double(maxWidth) < width { zoom = Double(maxWidth) / width }
        if zoom < Double(minimumScale) { zoom = min(1.0, Double(minimumScale)) }
        if zoom < 0 { zoom = 0 }
        var w = width * zoom
        if let maxWidth, maxWidth.isFinite, Double(maxWidth) < w { w = Double(maxWidth) }
        let h = height * zoom
        return CGSize(width: w < 0 ? 0 : w, height: h < 0 ? 0 : h)
    }

    /// The size a view asks for with `.contain` when offered at most `maxWidth` x `maxHeight` (nil:
    /// unbounded): the offered width and height, and on an unbounded side the diagram's size at
    /// ``MermaidZoomLevels/containScale(width:height:in:maximumZoom:)``. Mirrors merfolk-android's
    /// `DiagramFit.desiredSize` for the contain fit (which rounds up to whole pixels; points need not).
    package static func containSize(width: Double, height: Double, maxWidth: CGFloat?, maxHeight: CGFloat?, maximumZoom: CGFloat) -> CGSize {
        let bounds = CGSize(width: maxWidth ?? .infinity, height: maxHeight ?? .infinity)
        let scale = MermaidZoomLevels.containScale(width: width, height: height, in: bounds, maximumZoom: maximumZoom)
        let w = maxWidth ?? CGFloat(width) * scale
        let h = maxHeight ?? CGFloat(height) * scale
        return CGSize(width: w < 0 ? 0 : w, height: h < 0 ? 0 : h)
    }

    /// The placement of a `content`-sized diagram (already scaled) scrolled to `offset` in a view
    /// of `bounds`: centred on an axis where it is smaller than the view, else shifted by the offset.
    package static func placed(scale: CGFloat, content: CGSize, offset: CGPoint, in bounds: CGSize) -> DiagramFit {
        let inset = centeringInsets(content: content, bounds: bounds)
        return DiagramFit(scale: scale, offsetX: inset.left - offset.x, offsetY: inset.top - offset.y)
    }

    /// Insets that centre `content` in `bounds` on each axis where it is smaller.
    package static func centeringInsets(content: CGSize, bounds: CGSize) -> UIEdgeInsets {
        let x = content.width < bounds.width ? (bounds.width - content.width) / 2 : 0
        let y = content.height < bounds.height ? (bounds.height - content.height) / 2 : 0
        return UIEdgeInsets(top: y, left: x, bottom: y, right: x)
    }

    /// The scroll offset (a `UIScrollView` content offset) that puts diagram point `anchor` at the
    /// centre of a `bounds`-sized view at `scale`, clamped so no empty space shows past an edge the
    /// diagram overflows. `insets` are the centring insets (``centeringInsets(content:bounds:)``).
    /// The view opens centred on its first node in reading order, so a chart opens where it starts:
    /// a left-to-right chart at its left edge, a right-to-left one at its right edge.
    package static func initialOffset(anchor: CGPoint, scale: CGFloat, content: CGSize, insets: UIEdgeInsets, in bounds: CGSize) -> CGPoint {
        let wanted = CGPoint(x: anchor.x * scale - bounds.width / 2, y: anchor.y * scale - bounds.height / 2)
        return clampedOffset(wanted, content: content, insets: insets, in: bounds)
    }

    /// `offset` clamped to where a scroll view of `bounds` with `content` and `insets` rests.
    package static func clampedOffset(_ offset: CGPoint, content: CGSize, insets: UIEdgeInsets, in bounds: CGSize) -> CGPoint {
        let maxX = max(-insets.left, content.width + insets.right - bounds.width)
        let maxY = max(-insets.top, content.height + insets.bottom - bounds.height)
        return CGPoint(x: min(max(offset.x, -insets.left), maxX), y: min(max(offset.y, -insets.top), maxY))
    }

    /// The diagram rectangle to zoom to so that diagram point `anchor`, now under view point `at`,
    /// stays under it at `scale`, in a view of `bounds`.
    package static func zoomRect(keeping anchor: CGPoint, at viewPoint: CGPoint, scale: CGFloat, in bounds: CGSize) -> CGRect {
        let s = scale > 0 ? scale : 1
        return CGRect(x: anchor.x - viewPoint.x / s, y: anchor.y - viewPoint.y / s, width: bounds.width / s, height: bounds.height / s)
    }

    /// The scale for a backing store of a `size`-point diagram drawn at `scale` points per point on
    /// a `screenScale` screen, capped at `maxPixels` pixels in all.
    package static func backingScale(size: CGSize, scale: CGFloat, screenScale: CGFloat, maxPixels: CGFloat) -> CGFloat {
        let wanted = scale * screenScale
        let area = size.width * size.height
        guard area > 0, wanted > 0 else { return wanted > 0 ? wanted : screenScale }
        let cap = (maxPixels / area).squareRoot()
        return min(wanted, cap)
    }

    /// A diagram point in view points under this placement.
    package func toView(_ point: CGPoint) -> CGPoint {
        CGPoint(x: point.x * scale + offsetX, y: point.y * scale + offsetY)
    }
}
#endif
