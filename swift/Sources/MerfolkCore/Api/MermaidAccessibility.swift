// How a screen reader meets a diagram in its view: stable tier. A pure value; the views do the work.
// Port changes line by line to MermaidAccessibility.kt.

/// How a screen reader (VoiceOver, TalkBack) meets a diagram in its view (list defaults design,
/// section 2). Either way the diagram is announced by its `accTitle` (or frontmatter title), else its
/// summary (`Pie chart, 3 slices`), with its `accDescr` as the description, and a diagram larger than
/// its view can be moved with the screen reader's scroll gesture.
///
/// An open value, not an enum: a later version may add modes, so a `switch` over it keeps a `default`
/// branch. Hosts use the constants; equal by ``id``.
public struct MermaidAccessibility: Hashable, Sendable, CustomStringConvertible {
    /// The mode's name: `elements` or `summary`.
    public let id: String

    private init(_ id: String) {
        self.id = id
    }

    public var description: String { id }

    /// Every element (node, edge, participant, slice, …) is a screen-reader stop of its own, in reading
    /// order, with its label, activated as a tap on it; focusing one pans it into view. The default, and
    /// what a full-screen viewer uses.
    public static let elements = MermaidAccessibility("elements")

    /// The diagram is one stop: its summary, with the action that opens it (the tap on empty space,
    /// "Open", while there is an `onBackgroundTap`; a double tap does it too) and the zoom actions while
    /// the gestures zoom. Its elements are not stops, so a long chat is not a long swipe through every
    /// node; an element's `onTap` is then out of a screen reader's reach, and "Open" (to a viewer showing
    /// the elements) is the way in. For list rows.
    public static let summary = MermaidAccessibility("summary")
}
