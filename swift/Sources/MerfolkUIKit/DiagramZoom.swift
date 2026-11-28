// Pan and zoom maths for MermaidUIView: pure functions of sizes, no view state. Mirrors
// merfolk-android's zoom maths.
#if canImport(UIKit)
import CoreGraphics
import UIKit

/// How a diagram is first scaled into its view. Zoom and pan are view transforms on top of this, never
/// a re-layout (native architecture doc, sections 8 and 9).
public enum MermaidFit: Hashable, Sendable {
    /// Scaled down to fit the view's width (and its height, when the host fixes one), never up past
    /// 1x. The whole diagram is visible; text in a wide diagram can get very small.
    case width
    /// Like `.width`, but never below the view's `minimumTextSize`: a diagram that would need more
    /// shrinking keeps that scale and pans sideways inside the view, and its height (the view's
    /// intrinsic height) grows to match, so it sits in a scrolling list with no vertical scrolling
    /// of its own. The default.
    case readable
}

/// The zoom scales of one diagram in one view, in view points per diagram point.
///
/// - `fit`: the whole diagram in the view's bounds (``DiagramFit/of(width:height:in:)``), at most 1.
/// - `readable`: `fit`, raised to `minimumTextSize / fontSize` when that is bigger, at most 1.
/// - `rest`: where the view starts and where double-tap and escape return: `fit` or `readable`.
/// - `zoomed`: twice `readable`, the double-tap close-up, at most `maximum`.
/// - `minimum` / `maximum`: the pinch range. `minimum` is `fit`; `maximum` is the host's limit, but
///   never below `rest`.
///
/// Internal tier (`package`): for merfolk's own modules and tests; it changes without notice.
package struct MermaidZoomLevels: Hashable, Sendable {
    package let fit: CGFloat
    package let readable: CGFloat
    package let rest: CGFloat
    package let zoomed: CGFloat
    package let minimum: CGFloat
    package let maximum: CGFloat

    /// The levels for a `width` x `height` diagram in `bounds`, with labels of `fontSize` points and
    /// a readable floor of `minimumTextSize` points (both before Dynamic Type, which scales them alike).
    package init(width: Double, height: Double, in bounds: CGSize, fit mode: MermaidFit, minimumTextSize: Double, fontSize: Double, maximumZoom: CGFloat) {
        let f = DiagramFit.of(width: width, height: height, in: bounds).scale
        let floor = Self.readableFloor(minimumTextSize: minimumTextSize, fontSize: fontSize)
        let r = max(f, floor)
        fit = f
        readable = r
        rest = mode == .readable ? r : f
        maximum = max(maximumZoom, rest)
        minimum = f > 0 ? min(f, rest) : rest
        zoomed = min(r * 2, maximum)
    }

    /// The smallest scale at which `fontSize` text is still `minimumTextSize`, at most 1.
    package static func readableFloor(minimumTextSize: Double, fontSize: Double) -> CGFloat {
        guard fontSize > 0, minimumTextSize > 0 else { return 0 }
        return CGFloat(min(1.0, minimumTextSize / fontSize))
    }

    /// The double-tap stops, smallest first, with near-equal ones merged: fit, readable, zoomed.
    package var stops: [CGFloat] {
        var result: [CGFloat] = []
        for s in [fit, readable, zoomed] where s > 0 {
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
    package static let defaultMaximumZoom: CGFloat = 4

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
