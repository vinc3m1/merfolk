// What a view lays a diagram out for besides its width and style: stable tier. The clock is plain
// values (milliseconds and a zone id), so the value holds no Foundation type; the UI modules read the
// zone. Port changes line by line to MermaidOptions.kt.

/// What a view lays a diagram out for besides its width and ``MermaidStyle``: whether it adapts the
/// layout to the width (``adaptation``), and the host's clock for a Gantt chart's today line
/// (``now``). One value for `MermaidUIView.options`, the SwiftUI `.mermaidOptions(_:)` and
/// `MermaidDiagram.render`. MerfolkUIKit adds `MermaidOptions(adaptation:now:timeZone:)`, which takes
/// a `Date` and a `TimeZone`.
public struct MermaidOptions: Hashable, Sendable {
    /// Laid out for the view's width (``MermaidAdaptation/adaptive``, the default), as the source asks
    /// (``MermaidAdaptation/asAuthored``, for a host's "Show as authored"), or a sequence diagram as a
    /// transcript (``MermaidAdaptation/transcript``).
    public var adaptation: MermaidAdaptation
    /// The time a Gantt chart's today line marks, in milliseconds since 1970-01-01 UTC; nil, the
    /// default, for no today line, with 1970-01-01 for what Mermaid takes from today. merfolk never
    /// reads the clock itself: pass a new time (from a `TimelineView`, say) to move the line. Other
    /// diagrams ignore it.
    public var now: Int?
    /// The IANA zone ``now`` is read in, such as `Europe/Berlin`; nil, the default, for the device's
    /// zone when the view renders. An id the platform does not know reads as UTC.
    public var timeZoneID: String?

    public init(adaptation: MermaidAdaptation = .adaptive, now: Int? = nil, timeZoneID: String? = nil) {
        self.adaptation = adaptation
        self.now = now
        self.timeZoneID = timeZoneID
    }
}
