// How a view fits, pans and zooms a diagram: stable tier. Pure values; the views do the maths. Port
// changes line by line to MermaidZoom.kt. (For now MermaidUIView and the SwiftUI modifiers take the
// fit, the text size and the zoom as properties of their own; they take one MermaidZoom with the
// gesture work.)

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

    /// Like `.width`, but never below the view's `minimumTextSize`: a diagram that would need more
    /// shrinking keeps that scale and pans sideways inside the view, and its height (the view's
    /// intrinsic height) grows to match, so it sits in a scrolling list with no vertical scrolling
    /// of its own. The default.
    public static let readable = MermaidFit("readable")

    /// As large as fits the view on both axes, up to ``MermaidZoom/containMaxScale`` (2x) and the
    /// view's largest zoom: a small diagram is drawn larger, a large one is scaled down to show whole.
    /// For a view with a screen of its own (a full-screen viewer), not a list row. The view takes the
    /// width and height it is offered (SwiftUI: a finite proposed height, which it fills); on an axis
    /// with no bound, the diagram's size at that scale.
    public static let contain = MermaidFit("contain")
}

/// Pan and zoom for a Mermaid view, the value Android's views take. Zoom and pan are a view transform:
/// they never re-measure, re-lay out or rebuild the scene (native architecture doc, section 9).
///
/// The zoom is a scale relative to the diagram's natural size: 1 draws one diagram point per point.
///
/// - `fit`: the initial fit. `.readable` by default, so a wide left-to-right chart keeps legible text
///   and pans; `.width` shows the whole diagram at any size; `.contain` fills a view of its own,
///   enlarging a small diagram up to 2x.
/// - `minTextSize`: the smallest body text `.readable` allows, in points. 11 by default.
/// - `maxScale`: the most a pinch, a double tap or a zoom from code can enlarge the diagram, relative
///   to its natural size. Never below the initial fit. 4 by default.
/// - `isEnabled`: pinch, double tap and the zoom actions. False keeps the initial fit fixed.
///
/// On iOS the views take these as their own properties for now (`MermaidUIView.fit`,
/// `minimumTextSize`, `maximumScale`, `isZoomEnabled`; SwiftUI's `.mermaidFit(_:minimumTextSize:)` and
/// `.mermaidZoom(_:maximumScale:)`); they take one `MermaidZoom` with the gesture work.
public struct MermaidZoom: Hashable, Sendable {
    public var fit: MermaidFit
    public var minTextSize: Double
    public var maxScale: Double
    public var isEnabled: Bool

    public init(
        fit: MermaidFit = .readable, minTextSize: Double = MermaidZoom.defaultMinTextSize, maxScale: Double = MermaidZoom.defaultMaxScale,
        isEnabled: Bool = true
    ) {
        self.fit = fit
        self.minTextSize = minTextSize
        self.maxScale = maxScale
        self.isEnabled = isEnabled
    }

    /// `minTextSize`'s default, in points.
    public static let defaultMinTextSize: Double = 11

    /// `maxScale`'s default.
    public static let defaultMaxScale: Double = 4

    /// The most `.contain` enlarges a diagram at rest: 2x, the double-tap close-up of a diagram at its
    /// natural size. Body text of 14 is then 28, about the size of the largest system title, so a tiny
    /// diagram in a full-screen viewer still reads as a diagram.
    public static let containMaxScale: Double = 2

    /// For a diagram in a list row or a message: the readable fit with every gesture. Equals
    /// `MermaidZoom()`, the views' default.
    public static let inline = MermaidZoom()

    /// The whole diagram, scaled down to fit, with no gestures: a thumbnail.
    public static let fixed = MermaidZoom(fit: .width, isEnabled: false)

    /// For a diagram on a screen of its own (a full-screen viewer): the `.contain` fit, with every
    /// other option at its default. When the views gain their finer gesture settings (which fingers
    /// pan, whether a double tap zooms), this preset takes the viewer's values for them: pan and zoom
    /// with one finger, and double tap on.
    public static let viewer = MermaidZoom(fit: .contain)
}
