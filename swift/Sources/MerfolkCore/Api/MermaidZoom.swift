// How a view fits, pans and zooms a diagram: stable tier. Pure values; the views do the maths. Port
// changes line by line to MermaidZoom.kt.

/// How a diagram is first scaled into its view. Zoom and pan are view transforms on top of this, never
/// a re-layout (native architecture doc, sections 8 and 9).
///
/// An open value, not an enum: a later version adds fits, so a `switch` over it keeps a `default`
/// branch. Hosts use the constants; equal by ``id``.
public struct MermaidFit: Hashable, Sendable, CustomStringConvertible {
    /// The fit's name: `width`, `readable` or `contain`.
    public let id: String

    private init(_ id: String) {
        self.id = id
    }

    public var description: String { id }

    /// Scaled down to fit the view's width (and its height, when the host fixes one), never up past
    /// 1x. The whole diagram is visible; text in a wide diagram can get very small.
    public static let width = MermaidFit("width")

    /// Like `.width`, but never below ``MermaidZoom/minTextSize``: a diagram that would need more
    /// shrinking keeps that scale and pans sideways inside the view, and its height (the view's
    /// intrinsic height) grows to match, so it sits in a scrolling list with no vertical scrolling
    /// of its own. The default.
    public static let readable = MermaidFit("readable")

    /// As large as fits the view on both axes, up to ``MermaidZoom/containMaxScale`` (2x) and
    /// ``MermaidZoom/maxScale``: a small diagram is drawn larger, a large one is scaled down to show
    /// whole. For a view with a screen of its own (a full-screen viewer), not a list row. The view takes
    /// the width and height it is offered (SwiftUI: a finite proposed height, which it fills); on an axis
    /// with no bound, the diagram's size at that scale.
    public static let contain = MermaidFit("contain")
}

/// Which touches move a diagram in its view. Whatever the gestures, taps and VoiceOver activation
/// work, and VoiceOver's scrolling and focus pan a diagram larger than its view, so no part of it is
/// out of a screen reader's reach.
///
/// An open value, not an enum: a `switch` over it keeps a `default` branch. Hosts use the constants;
/// equal by ``id``.
public struct MermaidGestures: Hashable, Sendable, CustomStringConvertible {
    /// The choice's name: `none`, `pan` or `panAndZoom`.
    public let id: String

    private init(_ id: String) {
        self.id = id
    }

    public var description: String { id }

    /// No touch moves the diagram, and every drag goes to the enclosing list: a picture.
    public static let none = MermaidGestures("none")

    /// Drag and deceleration pan a diagram larger than its view, with no pinch, no double-tap zoom and
    /// no zoom actions: the scale stays at the initial fit, and a wide diagram stays reachable.
    public static let pan = MermaidGestures("pan")

    /// Pan, pinch and double-tap zoom, and the zoom actions. The default.
    public static let panAndZoom = MermaidGestures("panAndZoom")
}

/// How many fingers pan a diagram in its view. Taps, long presses and VoiceOver's scrolling are the
/// same with either. Ignored with ``MermaidGestures/none``.
///
/// An open value, not an enum: a `switch` over it keeps a `default` branch. Hosts use the constants;
/// equal by ``id``.
public struct MermaidPan: Hashable, Sendable, CustomStringConvertible {
    /// The choice's name: `oneFinger` or `twoFingers`.
    public let id: String

    private init(_ id: String) {
        self.id = id
    }

    public var description: String { id }

    /// One finger pans: a sideways drag on a diagram wider than the view, and an up or down drag on a
    /// zoomed one until its edge, are the diagram's; other drags go to the enclosing list. The default.
    public static let oneFinger = MermaidPan("oneFinger")

    /// Two fingers pan, and pinch with `.panAndZoom`; every one-finger drag goes to the enclosing list,
    /// whatever its direction, as with a map in a scrolling page. A list may already have taken the
    /// drag when the second finger lands a moment after the first.
    public static let twoFingers = MermaidPan("twoFingers")
}

/// Pan and zoom for a Mermaid view: the one gesture value every view takes (`MermaidUIView.zoom`,
/// SwiftUI's `.mermaidZoom(_:)`). Zoom and pan are a view transform: they never re-measure, re-lay out
/// or rebuild the scene (native architecture doc, section 9).
///
/// The zoom is a scale relative to the diagram's natural size: 1 draws one diagram point per point.
///
/// - `fit`: the initial fit. `.readable` by default, so a wide left-to-right chart keeps legible text
///   and pans; `.width` shows the whole diagram at any size; `.contain` fills a view of its own,
///   enlarging a small diagram up to 2x.
/// - `minTextSize`: the smallest body text `.readable` allows, in points at the default text size
///   (Dynamic Type scales it with the labels). 11 by default.
/// - `gestures`: which touches move the diagram: `.panAndZoom` (the default), `.pan` (no zoom, but a
///   diagram larger than the view still pans) or `.none`.
/// - `pan`: how many fingers pan: `.oneFinger` (the default), or `.twoFingers`, with which a
///   one-finger drag always goes to the enclosing list. Ignored with `.none`.
/// - `doubleTap`: with `.panAndZoom`, whether a double tap zooms: it steps through the zoom stops, and
///   a single tap waits for the double tap to fail. False, or any other `gestures`: no double-tap zoom,
///   and taps fire at once.
/// - `maxScale`: the most a pinch, a double tap or a zoom from code can enlarge the diagram, relative
///   to its natural size. Never below the initial fit. 4 by default.
///
/// Change one field at a time (`view.zoom.maxScale = 3`) or set a whole value (`view.zoom = .fixed`).
public struct MermaidZoom: Hashable, Sendable {
    public var fit: MermaidFit
    public var minTextSize: Double
    public var gestures: MermaidGestures
    public var pan: MermaidPan
    public var doubleTap: Bool
    public var maxScale: Double

    public init(
        fit: MermaidFit = .readable, minTextSize: Double = MermaidZoom.defaultMinTextSize, gestures: MermaidGestures = .panAndZoom,
        pan: MermaidPan = .oneFinger, doubleTap: Bool = true, maxScale: Double = MermaidZoom.defaultMaxScale
    ) {
        self.fit = fit
        self.minTextSize = minTextSize
        self.gestures = gestures
        self.pan = pan
        self.doubleTap = doubleTap
        self.maxScale = maxScale
    }

    /// True unless `gestures` is `.none`: a drag pans a diagram larger than the view. For the views.
    package var pans: Bool { gestures != MermaidGestures.none }

    /// True with `.panAndZoom`: pinch, a zoom from code and the zoom actions zoom. For the views.
    package var zooms: Bool { gestures == .panAndZoom }

    /// True when only two fingers pan (`pans` and `.twoFingers`): every one-finger drag is the
    /// enclosing list's. For the views.
    package var twoFingerPan: Bool { pans && pan == .twoFingers }

    /// True when a double tap zooms (`zooms` and `doubleTap`), so a single tap waits for it to fail. For the views.
    package var doubleTapZooms: Bool { zooms && doubleTap }

    /// True when going from `old` to these options returns a view to its initial fit: a new `fit`, or
    /// narrower `gestures` (from `.panAndZoom` to less, or from `.pan` to `.none`). For the views.
    package func returnsToFit(from old: MermaidZoom) -> Bool { fit != old.fit || Self.reach(gestures) < Self.reach(old.gestures) }

    /// `minTextSize`'s default, in points.
    public static let defaultMinTextSize: Double = 11

    /// `maxScale`'s default.
    public static let defaultMaxScale: Double = 4

    /// The most `.contain` enlarges a diagram at rest: 2x, the double-tap close-up of a diagram at its
    /// natural size. Body text of 14 is then 28, about the size of the largest system title, so a tiny
    /// diagram in a full-screen viewer still reads as a diagram.
    public static let containMaxScale: Double = 2

    /// For a diagram in a list row or a message: the readable fit, pan and zoom with one finger, double
    /// tap on. Equals `MermaidZoom()`, the views' default.
    public static let inline = MermaidZoom()

    /// A picture: the whole diagram scaled down to fit the width, with no gestures, so the list always
    /// scrolls and taps fire at once.
    public static let fixed = MermaidZoom(fit: .width, gestures: .none, doubleTap: false)

    /// For a diagram on a screen of its own (a full-screen viewer): the `.contain` fit, pan and zoom
    /// with one finger, double tap on.
    public static let viewer = MermaidZoom(fit: .contain)

    /// How far `gestures` reach: 0 for none, 1 to pan, 2 to pan and zoom.
    private static func reach(_ gestures: MermaidGestures) -> Int {
        if gestures == .panAndZoom { return 2 }
        if gestures == .pan { return 1 }
        return 0
    }
}
