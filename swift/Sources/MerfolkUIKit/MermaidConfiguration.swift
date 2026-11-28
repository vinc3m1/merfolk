// The one configuration point, the words VoiceOver hears, and why a source failed: stable tier.
// Mirrors merfolk-android's MermaidConfiguration.kt.
#if canImport(UIKit)
import Foundation
import os
@_spi(Preview) import MerfolkCore

/// Why a source could not be drawn: its diagnostics (the first error first). The payload of
/// ``MermaidState/failed(diagnostics:lastGood:)`` (``MermaidState/failure``), of the SwiftUI view's
/// `error` slot, and the error a failed ``MermaidDiagram/render(_:width:style:options:contentSizeCategory:)``
/// throws. Mirrors merfolk-android's `MermaidFailure`.
public struct MermaidFailure: Error, Hashable, Sendable, CustomStringConvertible {
    public let diagnostics: [Diagnostic]

    public init(diagnostics: [Diagnostic]) {
        self.diagnostics = diagnostics
    }

    /// The first error as one line, `MF1001: … (line 1)`, for a developer; hosts that show their own
    /// words key them by code.
    public var message: String {
        guard let first = diagnostics.first else { return "Could not draw the diagram" }
        return "\(first.code): \(first.message) (line \(first.range.startLine))"
    }

    public var description: String { "MermaidFailure(\(message))" }
}

/// The words merfolk's views give VoiceOver, in English by default. Change the ones you translate or
/// reword and set ``MermaidConfiguration/strings``. Mirrors merfolk-android's `MermaidStrings` (iOS
/// has no role descriptions: an element's kind is in its traits).
public struct MermaidStrings: Sendable {
    /// What a diagram is called when its source has no `accTitle` or `title`: by default the core's
    /// English `DiagramSummary.text` (`Pie chart, 3 slices`). Build your own from its `type` and `counts`.
    public var summary: @Sendable (DiagramSummary) -> String
    /// What VoiceOver says for a view whose source failed.
    public var failure: @Sendable (MermaidFailure) -> String
    /// The custom action that zooms in.
    public var zoomIn: String
    /// The custom action that zooms out.
    public var zoomOut: String
    /// Announced after a three-finger swipe pans the diagram, given how far across it now shows, in percent.
    public var scrolledAcross: @Sendable (Int) -> String

    public init() {
        summary = { $0.text }
        failure = { "Diagram error. \($0.message)" }
        zoomIn = "Zoom in"
        zoomOut = "Zoom out"
        scrolledAcross = { "Showing the diagram up to \($0)% across" }
    }
}

/// Settings for every merfolk view in the process, in one place: the core's ``limits``, the shared
/// scene cache (``cacheSize``, ``clearCache()``), the default ``workBudget`` of a render, and the
/// ``strings`` VoiceOver hears. Set them once at app start, before the first view renders; a change
/// applies to the renders that start after it. Thread-safe. Mirrors merfolk-android's
/// `MermaidConfiguration`.
public enum MermaidConfiguration {
    private struct Settings: Sendable {
        var workBudget: Int? = RenderLimits.defaultWorkBudget
        var strings = MermaidStrings()
    }

    private static let settings = OSAllocatedUnfairLock(initialState: Settings())

    /// The core's limits (source length, nodes, edges, …), for the sources views set from now on. A
    /// new value also empties the scene cache, whose scenes were made under the old one.
    public static var limits: Limits {
        get { RenderPipeline.merfolk.limits }
        set {
            guard newValue != RenderPipeline.merfolk.limits else { return }
            RenderPipeline.configure(newValue)
        }
    }

    /// How many scenes the process-wide cache keeps (64 by default; 0 keeps none). The cache is also
    /// bounded by weight, about 20 MB of scenes. A smaller value evicts the least recently used at
    /// once. A negative value is taken as 0.
    public static var cacheSize: Int {
        get { RenderPipeline.cache.capacity }
        set { RenderPipeline.cache.capacity = max(0, newValue) }
    }

    /// Forgets every cached scene and parse; the views on screen keep what they show.
    public static func clearCache() {
        RenderPipeline.clearCaches()
    }

    /// The most work one render of a view may do (its parse, then measure, layout and scene), in the
    /// core's work units (`Control.workBudget`), or nil for no limit. By default 50,000,000, about 90
    /// times what the largest of the Mermaid corpus's diagrams uses. A complete source whose render goes
    /// over fails with `MF3004` and caches nothing; a streaming one keeps what is on screen. Every render
    /// also has a 2-second deadline (`MF3012`), whatever the budget. A negative value is taken as 0.
    public static var workBudget: Int? {
        get { settings.withLock { $0.workBudget } }
        set { settings.withLock { $0.workBudget = newValue.map { max(0, $0) } } }
    }

    /// The words VoiceOver hears; English by default.
    public static var strings: MermaidStrings {
        get { settings.withLock { $0.strings } }
        set { settings.withLock { $0.strings = newValue } }
    }
}
#endif
