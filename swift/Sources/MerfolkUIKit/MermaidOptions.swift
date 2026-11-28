// What a view lays a diagram out for besides its width and style: stable tier. Mirrors
// merfolk-android's MermaidOptions.kt.
#if canImport(UIKit)
import Foundation

/// What a view lays a diagram out for besides its width and ``MermaidStyle``: whether it adapts the
/// layout to the width (``adaptation``), and the host's clock for a Gantt chart's today line
/// (``now``). One value for ``MermaidUIView/options``, the SwiftUI `.mermaidOptions(_:)` and
/// ``MermaidDiagram/render(_:width:style:options:contentSizeCategory:)``.
public struct MermaidOptions: Hashable, Sendable {
    /// Laid out for the view's width (``MermaidAdaptation/adaptive``, the default), as the source asks
    /// (``MermaidAdaptation/asAuthored``, for a host's "Show as authored"), or a sequence diagram as a
    /// transcript (``MermaidAdaptation/transcript``).
    public var adaptation: MermaidAdaptation
    /// The time a Gantt chart's today line marks; nil, the default, for no today line, with
    /// 1970-01-01 for what Mermaid takes from today. merfolk never reads the clock itself: pass a new
    /// time (from a `TimelineView`, say) to move the line. Other diagrams ignore it.
    public var now: Date?
    /// The zone ``now`` is read in: the device's by default.
    public var timeZone: TimeZone

    public init(adaptation: MermaidAdaptation = .adaptive, now: Date? = nil, timeZone: TimeZone = .current) {
        self.adaptation = adaptation
        self.now = now
        self.timeZone = timeZone
    }

    /// The layout target for content `width` points wide, readable at `minimumTextSize`: the planner's input.
    func target(width: Double, minimumTextSize: Double) -> MermaidLayoutTarget {
        MermaidLayoutTarget.of(width: width, adaptation: adaptation, minimumTextSize: minimumTextSize).withClock(now, timeZone: timeZone)
    }
}
#endif
