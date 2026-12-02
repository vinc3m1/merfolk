// The one configuration point, with the words VoiceOver hears (MerfolkCore's MermaidStrings): stable
// tier. Mirrors merfolk-android's MermaidConfiguration.kt.
#if canImport(UIKit)
import Foundation
import os
@_spi(Preview) import MerfolkCore

/// Settings for every merfolk view in the process, in one place: the core's ``limits``, the shared
/// scene cache (``cacheSize``, ``clearCache()``), the default ``workBudget`` of a render, and the
/// ``strings`` VoiceOver hears. Set them once at app start, before the first view renders; a change
/// applies to the renders that start after it. Thread-safe. Mirrors merfolk-android's
/// `MermaidConfiguration`.
public enum MermaidConfiguration {
    private struct Settings: Sendable {
        var workBudget: Int? = Control.defaultWorkBudget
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
    /// core's work units (`Control.workBudget`), or nil for no limit. By default
    /// `Control.defaultWorkBudget` (1,000,000), the budget `Merfolk.validate` checks against: about 1.5
    /// seconds of work on an iPhone 8, at least twenty times what the largest of the Mermaid corpus's
    /// diagrams uses, and three times merfolk's largest fixture; raise it for larger diagrams on faster
    /// devices. It is the one limit that
    /// fails a diagram, the same on every device: a complete source whose render goes over fails with
    /// `MF3004` (and is not worked on again under the same budget); a streaming one keeps what is on
    /// screen, and stops trying new prefixes until the text is complete or half as long again. A slow
    /// device only shows that it is still drawing (``MermaidState/isDrawing``). A backstop of 30 seconds of the render thread's
    /// CPU time (`MF3014`), whatever the budget, stops only work the budget did not count, a bug. A
    /// negative value is taken as 0.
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
