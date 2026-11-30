// Where a diagram is on screen, and what a view's zoom needs to come back: stable tier. Pure values;
// the views do the maths. Port changes line by line to MermaidViewport.kt.

/// Where a diagram is on screen now, reported by a view after it settles (`MermaidUIView.onViewportChange`,
/// SwiftUI's `.onMermaidViewportChange`) and read from `MermaidUIView.viewport`.
public struct MermaidViewport: Hashable, Sendable, CustomStringConvertible {
    /// The zoom: view points per diagram point, 1 at the diagram's natural size.
    public let scale: Double
    /// The part of the diagram inside the view, in diagram points.
    public let visibleBounds: MermaidBounds
    /// The smallest ``scale`` a pinch or `MermaidUIView.zoom(to:animated:)` reaches (the initial fit
    /// unless `MermaidZoom.gestures` is `.panAndZoom`).
    public let minScale: Double
    /// The largest: `MermaidZoom.maxScale`, never below the initial fit (the initial fit unless the
    /// gestures zoom).
    public let maxScale: Double
    /// True once a gesture or a call moved the diagram from its initial fit; a reset and a new source clear it.
    public let isTransformed: Bool
    /// The scale the view rests at (its initial fit).
    let restScale: Double

    package init(scale: Double, visibleBounds: MermaidBounds, minScale: Double, maxScale: Double, restScale: Double, isTransformed: Bool) {
        self.scale = scale
        self.visibleBounds = visibleBounds
        self.minScale = minScale
        self.maxScale = maxScale
        self.restScale = restScale
        self.isTransformed = isTransformed
    }

    /// True at the scale the view rests at (its initial fit), within 1%.
    public var isAtRest: Bool { scale <= restScale * Self.sameScale && scale * Self.sameScale >= restScale }

    public var description: String {
        "MermaidViewport(scale=\(scale), visible=\(visibleBounds), range=\(minScale)..\(maxScale), isTransformed=\(isTransformed))"
    }

    /// Scales within 1% are the same stop, as on Android.
    private static let sameScale = 1.01
}

/// What a view's zoom needs to come back after its view is gone (a scene restored, a screen shown
/// again): the ``scale`` and the diagram point at the centre of the view (``centerX``, ``centerY``, in
/// diagram points). `MermaidUIView.viewportSnapshot` makes one; `restoreViewport(_:)` puts it back,
/// clamped. `Codable` (keys `scale`, `centerX`, `centerY`), so it can go in `@SceneStorage` or user
/// defaults; Android keeps the same three in a `Bundle`.
public struct MermaidViewportSnapshot: Hashable, Sendable, Codable, CustomStringConvertible {
    /// View points per diagram point.
    public var scale: Double
    /// The diagram point at the centre of the view, across.
    public var centerX: Double
    /// The same, down.
    public var centerY: Double

    public init(scale: Double, centerX: Double, centerY: Double) {
        self.scale = scale
        self.centerX = centerX
        self.centerY = centerY
    }

    /// A scale above 0 and a finite centre. A restore drops anything else (a corrupt or hand-built
    /// snapshot): a NaN would reach the scroll view's zoom and offset, which UIKit rejects.
    package var isValid: Bool { scale > 0 && centerX.isFinite && centerY.isFinite }

    public var description: String { "MermaidViewportSnapshot(scale=\(scale), center=(\(centerX), \(centerY)))" }
}
