// The words merfolk's views say: stable tier. Built from core values, so a later view on another
// platform says the same; the one instance a process uses is MerfolkUIKit's
// `MermaidConfiguration.strings`. Port changes line by line to MermaidStrings.kt.

/// The words merfolk's views give VoiceOver (and the full-screen viewer's buttons, and the default
/// placeholder's "Drawing…"), in English by
/// default. Change the ones you translate or reword and set `MermaidConfiguration.strings`
/// (MerfolkUIKit). Mirrors merfolk-core's
/// `MermaidStrings` in Kotlin (iOS has no role descriptions: an element's kind is in its traits).
public struct MermaidStrings: Sendable {
    /// What a diagram is called when its source has no `accTitle` or `title`: by default the core's
    /// English `DiagramSummary.text` (`Pie chart, 3 slices`). Build your own from its `type` and `counts`.
    public var summary: @Sendable (DiagramSummary) -> String
    /// What VoiceOver says for a view whose source failed.
    public var failure: @Sendable (MermaidFailure) -> String
    /// What a view shows beside its progress indicator, and VoiceOver announces once, while a render it
    /// asked for has not come back after a second (``MermaidState/isDrawing``).
    public var drawing: String
    /// The custom action that zooms in.
    public var zoomIn: String
    /// The custom action that zooms out.
    public var zoomOut: String
    /// Announced after a three-finger swipe pans the diagram, given how far across it now shows, in percent.
    public var scrolledAcross: @Sendable (Int) -> String
    /// The custom action that taps the diagram's empty space (the views' `onBackgroundTap`), such as
    /// opening it full screen: VoiceOver offers it on every element. Name what your handler does.
    public var backgroundTapAction: String
    /// The full-screen viewer's button that closes it.
    public var close: String
    /// The full-screen viewer's button that copies the diagram's Mermaid source to the pasteboard.
    public var copySource: String
    /// The full-screen viewer's share button (shown when the host gives it a share action).
    public var share: String

    public init() {
        summary = { $0.text }
        failure = { "Diagram error. \($0.message)" }
        drawing = "Drawing…"
        zoomIn = "Zoom in"
        zoomOut = "Zoom out"
        scrolledAcross = { "Showing the diagram up to \($0)% across" }
        backgroundTapAction = "Open"
        close = "Close"
        copySource = "Copy source"
        share = "Share"
    }
}
