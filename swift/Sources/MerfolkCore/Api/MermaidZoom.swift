// How a view fits, pans and zooms a diagram: stable tier. Pure values; the views do the maths. Port
// changes line by line to MermaidZoom.kt. (Kotlin's MermaidZoom, the one gesture value, comes to
// Swift with the gesture work; for now MermaidUIView has its own fit, text size and zoom properties.)

/// How a diagram is first scaled into its view. Zoom and pan are view transforms on top of this, never
/// a re-layout (native architecture doc, sections 8 and 9).
///
/// An open value, not an enum: a later version adds fits, so a `switch` over it keeps a `default`
/// branch. Hosts use the constants; equal by ``id``.
public struct MermaidFit: Hashable, Sendable, CustomStringConvertible {
    /// The fit's name: `width` or `readable`.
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
}
