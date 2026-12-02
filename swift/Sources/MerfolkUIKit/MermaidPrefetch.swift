// A diagram laid out ahead of its list row: stable tier. Mirrors merfolk-android's MermaidPrefetch.kt.
#if canImport(UIKit)
import Foundation
import os
import UIKit
@_spi(Preview) import MerfolkCore

/// A diagram laid out ahead of its list row, below the rows on screen (list defaults design, section 3):
/// ``start(_:width:contentSizeCategory:style:zoom:options:)`` puts `source`'s parse and scene in the
/// views' caches under exactly the key a ``MermaidUIView`` or SwiftUI `MermaidView` with the same settings
/// at that width will look for, so the row shows the diagram on its first frame with no render. Call it
/// where a list knows what is coming (`UICollectionViewDataSourcePrefetching`, a SwiftUI row's
/// `onAppear`, a history that has just loaded) with the settings the rows' views are given.
///
/// Prefetches run on the views' render pool, after every view's render waiting there and on at most one
/// of its two lanes at a time, so the other lane is always there for the rows on screen. Each has a
/// view's limits for its own work: ``MermaidConfiguration/workBudget`` and the backstop. A
/// source already cached costs a lookup; a failure, a stopped or a cancelled prefetch caches nothing (but
/// a render over the work budget, which the row would fail the same way) and is not reported (the row
/// renders it as usual). The scene cache holds 64 diagrams, least recently used
/// out first: prefetch what is about to show, not a whole history.
public final class MermaidPrefetch: Sendable {
    private let control: RenderControl
    private let flags = OSAllocatedUnfairLock(initialState: (started: false, finished: false))

    private init() {
        control = RenderControl(.standard)
    }

    /// True once its work started on a lane (it was not cancelled first). For tests.
    var started: Bool { flags.withLock { $0.started } }

    /// True once it finished: done, failed, stopped or skipped. For tests.
    var finished: Bool { flags.withLock { $0.finished } }

    /// Stops it: one that has not started never runs; one running stops at the core's next check.
    /// Nothing of it is cached. Any thread; again, or after it finished, it does nothing.
    public func cancel() {
        control.cancel()
    }

    /// Lays `source` out into the views' caches, below the visible renders, for a view `width` points wide
    /// with `style`, `zoom` and `options`, its text measured at `contentSizeCategory` (the list's
    /// `traitCollection.preferredContentSizeCategory`, or in SwiftUI `UIContentSizeCategory(dynamicTypeSize)`;
    /// `.unspecified` reads as `.large`): pass what the row's view is given, or the default it has. The key
    /// is the one the view computes: the measurer, the font size, and the layout target for `width` and
    /// `zoom.minTextSize`, so any width in the row's width class matches. Returns at once; any thread.
    @discardableResult
    public static func start(
        _ source: String,
        width: Double,
        contentSizeCategory: UIContentSizeCategory,
        style: MermaidStyle = MermaidStyle(),
        zoom: MermaidZoom = .inline,
        options: MermaidOptions = MermaidOptions()
    ) -> MermaidPrefetch {
        start(source, width: width, contentSizeCategory: contentSizeCategory, style: style, zoom: zoom, options: options, caches: .shared, pool: RenderQueue.pool)
    }

    /// ``start(_:width:contentSizeCategory:style:zoom:options:)`` into `caches` on `pool`: the process's own
    /// but in tests.
    static func start(
        _ source: String, width: Double, contentSizeCategory: UIContentSizeCategory, style: MermaidStyle, zoom: MermaidZoom, options: MermaidOptions,
        caches: RenderCaches, pool: RenderPool
    ) -> MermaidPrefetch {
        let category = contentSizeCategory == .unspecified ? UIContentSizeCategory.large : contentSizeCategory
        // Bold Text as a view's trait collection has it (the system setting, read on the main thread,
        // where lists prefetch), so the view finds this layout.
        let bold = Thread.isMainThread && MainActor.assumeIsolated { UIAccessibility.isBoldTextEnabled }
        let measurer = CoreTextMeasurer(font: style.font, contentSizeCategory: category, locale: .current, boldText: bold)
        let target = options.target(width: width, minimumTextSize: zoom.minTextSize)
        let prefetch = MermaidPrefetch()
        pool.async(priority: .prefetch) { prefetch.run(source, measurer, style, target, caches) }
        return prefetch
    }

    private func run(_ source: String, _ measurer: CoreTextMeasurer, _ style: MermaidStyle, _ target: MermaidLayoutTarget, _ caches: RenderCaches) {
        defer { flags.withLock { $0.finished = true } }
        if control.isCancelled { return }
        flags.withLock { $0.started = true }
        HeadlessRender.prefetch(source, measurer, style, target, control, caches: caches)
    }
}
#endif
