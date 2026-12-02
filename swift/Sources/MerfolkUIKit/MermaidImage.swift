// Rendering without a view: a source to a MermaidDiagram, an image or a host's CGContext. Stable
// tier. Mirrors merfolk-android's MermaidDiagrams.kt (render, renderBlocking, bitmap and draw).
#if canImport(UIKit)
import UIKit
import os
@_spi(Preview) import MerfolkCore

extension MermaidDiagram {
    /// Renders `source` with no view: a complete source, laid out for content `width` points wide
    /// (infinite, the default, lays it out as authored) with `style` and `options`, measured with the
    /// system's fonts at `contentSizeCategory` (Dynamic Type). Draw the result with
    /// ``draw(in:style:dark:)`` or ``image(style:dark:scale:)``, or read its elements.
    ///
    /// Call it from anywhere, the main actor included: the work runs where the views render, on
    /// their render pool (two lanes of merfolk's own, never a thread of Swift's cooperative pool), with
    /// their parse and scene caches, so a diagram already cached (one a view shows at the same width
    /// class, style and text size) returns at once with no parse or layout. Each render has the views'
    /// limits: ``MermaidConfiguration/workBudget`` (`MF3004`, the same on every device and what
    /// `Merfolk.validate` checks) and the backstop for work the budget did not count, 30 seconds of the
    /// render's own CPU time (`MF3014`, a bug; time waiting for a lane does not count). Concurrent calls
    /// for the same diagram render it once: the later ones wait for the first and find it cached.
    ///
    /// Cancelling the calling task stops the work at the core's next check, or before it starts, and
    /// throws a ``MermaidFailure`` whose ``MermaidFailure/isCancelled`` is true (its diagnostic is
    /// `MF3005`); nothing of a cancelled render is cached.
    ///
    /// Throws a ``MermaidFailure`` when the source cannot be drawn (its diagnostics, such as `MF1001`,
    /// `MF3004` or `MF3014`), has nothing to draw (no diagnostics), or the task was cancelled.
    public static func render(
        _ source: String,
        width: Double = .infinity,
        style: MermaidStyle = MermaidStyle(),
        options: MermaidOptions = MermaidOptions(),
        contentSizeCategory: UIContentSizeCategory = .large
    ) async throws(MermaidFailure) -> MermaidDiagram {
        let measurer = CoreTextMeasurer(font: style.font, contentSizeCategory: contentSizeCategory, locale: .current)
        let target = options.target(width: width, minimumTextSize: Viewport.defaultMinTextSize)
        let result = await HeadlessRender.render(source, measurer, style, target)
        return try HeadlessRender.diagram(result, measurer)
    }

    /// ``render(_:width:style:options:contentSizeCategory:)`` on this thread, blocking it until the
    /// diagram is ready: for a caller already on a thread of its own (an `OperationQueue`, a
    /// `DispatchQueue`), never on the main thread, where a large diagram can block it for seconds on a
    /// slow phone (a debug build logs a warning there). Unavailable from async code: await
    /// ``render(_:width:style:options:contentSizeCategory:)`` instead. The same caches, limits and
    /// failures; called from inside a task, it stops when that task is cancelled. It does not wait
    /// for the render queue, so it is not shared with an identical render in progress.
    @available(*, noasync, message: "renderSync blocks its thread; from async code, await MermaidDiagram.render")
    public static func renderSync(
        _ source: String,
        width: Double = .infinity,
        style: MermaidStyle = MermaidStyle(),
        options: MermaidOptions = MermaidOptions(),
        contentSizeCategory: UIContentSizeCategory = .large
    ) throws(MermaidFailure) -> MermaidDiagram {
        if Thread.isMainThread { HeadlessRender.warnMainThread() }
        let measurer = CoreTextMeasurer(font: style.font, contentSizeCategory: contentSizeCategory, locale: .current)
        let target = options.target(width: width, minimumTextSize: Viewport.defaultMinTextSize)
        let result = HeadlessRender.renderSync(source, measurer, style, target)
        return try HeadlessRender.diagram(result, measurer)
    }

    /// Draws the diagram into `context` at its origin, in diagram points, with UIKit's coordinates
    /// (origin at the top left, y down: a `UIGraphicsImageRenderer` context, or a view's `draw(_:)`).
    /// Scale the context first for more pixels per point, and clip it if it must not draw past
    /// ``size``. The background (the theme's `background` colour) is drawn when
    /// ``MermaidStyle/drawBackground``; `dark` picks the palette, by default the one `style` picks for
    /// the current trait collection (`UITraitCollection.current`: pass `dark` off the main thread), and
    /// `high` draws with increased contrast (``MermaidStyle/contrast``), by default when `style` asks for
    /// it or the trait collection does.
    /// Text is drawn as ``render(_:width:style:options:contentSizeCategory:)`` measured it (a view's
    /// diagram, with the default text size).
    ///
    /// Any thread, and synchronous: each call draws with a renderer of its own. It costs about what a
    /// view's first frame of the diagram costs: fine on the main thread into a host's context; for a
    /// large diagram drawn offscreen, prefer ``image(style:dark:scale:)``.
    public func draw(in context: CGContext, style: MermaidStyle = MermaidStyle(), dark: Bool? = nil, high: Bool? = nil) {
        let isDark = dark ?? style.isDark(UITraitCollection.current)
        let isHigh = high ?? style.isHighContrast(UITraitCollection.current)
        // Off the main thread, CoreText lines of its own: the diagram's may be on screen in a view,
        // drawn on the main thread meanwhile, and CoreText's lines are for one thread at a time.
        let renderer = SceneRenderer(measurer: measuredWith ?? CoreTextMeasurer(font: style.font), usesDiagramPreparation: Thread.isMainThread)
        if style.drawBackground {
            renderer.drawBackground(style, self, in: context, dark: isDark, rect: CGRect(origin: .zero, size: size), high: isHigh)
        }
        renderer.draw(self, in: context, style: style, dark: isDark, high: isHigh)
    }

    /// The whole diagram as an image at its natural size, ``size`` points rounded up, `scale` pixels per
    /// point (the main screen's by default, 0), in 8-bit sRGB with transparency where nothing is drawn,
    /// drawn by ``draw(in:style:dark:)`` off the calling thread, on a queue of merfolk's own (never a
    /// thread of the cooperative pool, nor the render queue). `dark` nil, the default, takes the main
    /// thread's trait collection, read on the main actor. Mind the memory a tall diagram takes (4 bytes
    /// a pixel). Drawing is not interrupted: a task cancelled meanwhile still gets the image.
    public func image(style: MermaidStyle = MermaidStyle(), dark: Bool? = nil, scale: CGFloat = 0, high: Bool? = nil) async -> UIImage {
        let isDark: Bool
        if let dark {
            isDark = dark
        } else {
            isDark = await MainActor.run { style.isDark(UITraitCollection.current) }
        }
        let isHigh: Bool
        if let high {
            isHigh = high
        } else {
            isHigh = await MainActor.run { style.isHighContrast(UITraitCollection.current) }
        }
        let pixels: CGFloat
        if scale > 0 {
            pixels = scale
        } else {
            pixels = await MainActor.run { UIGraphicsImageRendererFormat.preferred().scale }
        }
        return await withCheckedContinuation { (continuation: CheckedContinuation<UIImage, Never>) in
            HeadlessRender.imageQueue.async {
                continuation.resume(returning: self.imageSync(style: style, dark: isDark, scale: pixels, high: isHigh))
            }
        }
    }

    /// ``image(style:dark:scale:)`` on this thread: any thread, blocking it while it draws, so for a
    /// large diagram call it off the main thread, or await ``image(style:dark:scale:)``. `dark` nil
    /// takes `UITraitCollection.current`: pass it off the main thread.
    public func imageSync(style: MermaidStyle = MermaidStyle(), dark: Bool? = nil, scale: CGFloat = 0, high: Bool? = nil) -> UIImage {
        let format = UIGraphicsImageRendererFormat()
        if scale > 0 { format.scale = scale }
        format.opaque = false
        // 8-bit sRGB, as the scene's colours are: the same pixels on every screen.
        format.preferredRange = .standard
        let canvas = CGSize(width: max(1, size.width.rounded(.up)), height: max(1, size.height.rounded(.up)))
        return UIGraphicsImageRenderer(size: canvas, format: format).image { ctx in
            self.draw(in: ctx.cgContext, style: style, dark: dark, high: high)
        }
    }
}

/// `MermaidDiagram.render` and `renderSync`: one complete source, with no view, on the views' render
/// queue. The same caches as the views (a source whose parse and scene are cached, such as one on
/// screen, is answered on the calling thread with no work; so is one over the work budget seen before),
/// the same ``MermaidConfiguration/workBudget``
/// and backstop (30 seconds of the render's own CPU time, `MF3014`). Cancelled: the core stops at its next
/// check, nothing is cached, and the result is `.cancelled`. Mirrors merfolk-android's `HeadlessRender`.
enum HeadlessRender {
    /// The queue ``MermaidDiagram/image(style:dark:scale:)`` draws on: concurrent, so images do not
    /// wait for each other, and not the render queue, so they never hold up a view's render.
    static let imageQueue = DispatchQueue(label: "com.makeramen.merfolk.image", qos: .userInitiated, attributes: .concurrent)

    private static let log = Logger(subsystem: "com.makeramen.merfolk", category: "render")

    /// The warning a debug build logs for ``MermaidDiagram/renderSync(_:width:style:options:contentSizeCategory:)`` on the main thread.
    static let mainThreadWarning = "MermaidDiagram.renderSync blocks the main thread; await MermaidDiagram.render instead"

    /// A blocking render on the main thread: counted, and in a debug build logged.
    static func warnMainThread() {
        MermaidDebug.counters.withLock { $0.mainThreadBlockingCalls += 1 }
        #if DEBUG
        log.warning("\(mainThreadWarning, privacy: .public)")
        #endif
    }

    /// `source` for `target` from a task: the parse, then measure, layout and scene, each on the
    /// render queue. `.cancelled` when the task was cancelled, at once (it does not wait for the queue,
    /// nor for an identical render in progress). Identical requests at once render once: the others
    /// wait for it and are answered from the caches, or render themselves if it was cancelled or failed.
    /// `cache` and `parses` are the shared caches except in tests, which pass their own so that the
    /// other suites, rendering meanwhile, can neither evict nor clear what a test reads back.
    static func render(
        _ source: String, _ measurer: any TextMeasurer, _ style: MermaidStyle, _ target: MermaidLayoutTarget, limits: RenderLimits = .standard,
        cache: SceneCache = RenderPipeline.cache, parses: ParseCache = RenderPipeline.parses, pool: RenderPool = RenderQueue.pool
    ) async -> RenderResult {
        if let known = cached(source, measurer, style, target, cache: cache, parses: parses, budget: limits.workBudget) { return known }
        // A source longer than the parse cache holds is never shared: it is not hashed (the core rejects it anyway).
        let key = ParseCache.fits(source, ParseCache.maxUnits) ? InFlight.Key(source, measurer, style, target, cache, parses) : nil
        if let key {
            while !(await inFlight.claim(key)) {
                if Task.isCancelled { return .cancelled }
                if let known = cached(source, measurer, style, target, cache: cache, parses: parses, budget: limits.workBudget) { return known }
            }
        }
        defer { if let key { inFlight.release(key) } }
        if Task.isCancelled { return .cancelled }
        let rc = RenderControl(limits)
        guard let step = await RenderQueue.runUnlessCancelled(rc, pool: pool, { parse(source, rc, parses) }) else { return .cancelled }
        guard case .request(let request) = step else { return step.result }
        let theme = style.theme()
        guard let result = await RenderQueue.runUnlessCancelled(rc, pool: pool, { layout(request, measurer, style, theme, target, rc, cache) }) else {
            return .cancelled
        }
        return result
    }

    /// The async renders in progress, by request.
    static let inFlight = InFlight()

    /// The async renders in progress, each released when it ends, however it ends; a caller with the
    /// same request waits for it (Android's `HeadlessRender.inFlight`).
    final class InFlight: Sendable {
        /// What a request is before its parse: two equal keys render the same diagram into the same cache.
        struct Key: Hashable, Sendable {
            let source: SourceKey
            let fingerprint: String
            let fontSize: Double
            let sources: SourceFilter
            let target: MermaidLayoutTarget
            let cache: ObjectIdentifier
            let parses: ObjectIdentifier

            init(
                _ source: String, _ measurer: any TextMeasurer, _ style: MermaidStyle, _ target: MermaidLayoutTarget, _ cache: SceneCache, _ parses: ParseCache
            ) {
                self.source = SourceKey(source: source)
                self.fingerprint = measurer.fingerprint
                self.fontSize = style.fontSize
                self.sources = SourceFilter.of(style.sourceStyles, style.minFontSize)
                self.target = target
                self.cache = ObjectIdentifier(cache)
                self.parses = ObjectIdentifier(parses)
            }
        }

        private struct State {
            var next = 0
            /// Each render in progress, with the callers waiting for it.
            var renders: [Key: [Int: CheckedContinuation<Bool, Never>]] = [:]
        }

        private let state = OSAllocatedUnfairLock(initialState: State())

        /// True when this caller renders `key` (it must ``release(_:)`` it). False once the render of
        /// `key` in progress has ended, or at once when the calling task is cancelled.
        func claim(_ key: Key) async -> Bool {
            let id = state.withLock { s in
                s.next += 1
                return s.next
            }
            return await withTaskCancellationHandler {
                await withCheckedContinuation { (continuation: CheckedContinuation<Bool, Never>) in
                    let answer: Bool? = state.withLock { s in
                        if s.renders[key] == nil {
                            s.renders[key] = [:]
                            return true
                        }
                        // Cancelled before the continuation was stored: the handler found nothing to resume.
                        if Task.isCancelled { return false }
                        s.renders[key]?[id] = continuation
                        return nil
                    }
                    if let answer { continuation.resume(returning: answer) }
                }
            } onCancel: {
                state.withLock { $0.renders[key]?.removeValue(forKey: id) }?.resume(returning: false)
            }
        }

        /// The render of `key` has ended: the callers waiting for it go on.
        func release(_ key: Key) {
            guard let waiting = state.withLock({ $0.renders.removeValue(forKey: key) }) else { return }
            for continuation in waiting.values { continuation.resume(returning: false) }
        }
    }

    /// `source` for `target` on this thread, each phase timed as on the render queue. Stopped by the
    /// cancellation of the task it is called from, if any. `cache` and `parses` as for ``render(_:_:_:_:limits:cache:parses:pool:)``.
    static func renderSync(
        _ source: String, _ measurer: any TextMeasurer, _ style: MermaidStyle, _ target: MermaidLayoutTarget, limits: RenderLimits = .standard,
        cache: SceneCache = RenderPipeline.cache, parses: ParseCache = RenderPipeline.parses
    ) -> RenderResult {
        if let known = cached(source, measurer, style, target, cache: cache, parses: parses, budget: limits.workBudget) { return known }
        let rc = RenderControl(limits, isCancelled: { Task.isCancelled })
        rc.begin()
        let step = parse(source, rc, parses)
        rc.end()
        guard case .request(let request) = step else { return step.result }
        rc.begin()
        defer { rc.end() }
        return layout(request, measurer, style, style.theme(), target, rc, cache)
    }

    /// The answer when `source`'s parse and scene are both cached (or its parse says there is nothing
    /// to draw, or it ran out of a work budget of `budget` before): on the calling thread, with no parse
    /// and no layout, as a view's first frame. Nil when a render is needed.
    static func cached(
        _ source: String, _ measurer: any TextMeasurer, _ style: MermaidStyle, _ target: MermaidLayoutTarget, cache: SceneCache = RenderPipeline.cache,
        parses: ParseCache = RenderPipeline.parses, budget: Int = RenderLimits.standard.workBudget
    ) -> RenderResult? {
        guard let parsed = RenderPipeline.cachedParse(source, budget: budget, in: parses) else { return nil }
        guard let request = request(source, { _ in parsed }) else { return .empty(.zero) }
        return RenderPipeline.quick(request, MermaidRendering.key(request, measurer, style, target), cache: cache, budget: budget)
    }

    /// `source` for `target` laid out into `caches` on this thread (a lane of the render pool), as
    /// ``render(_:_:_:_:limits:cache:parses:pool:)`` would, each phase timed by and stopped by `rc`; nothing
    /// comes back. A source already cached costs a lookup. For ``MermaidPrefetch``.
    static func prefetch(
        _ source: String, _ measurer: any TextMeasurer, _ style: MermaidStyle, _ target: MermaidLayoutTarget, _ rc: RenderControl, caches: RenderCaches
    ) {
        if cached(source, measurer, style, target, cache: caches.scenes, parses: caches.parses, budget: rc.limits.workBudget) != nil { return }
        rc.begin()
        let request = self.request(source) { RenderPipeline.parse($0, rc.control, in: caches.parses) }
        rc.end()
        guard let request, rc.control.stopReason == nil else { return }
        rc.begin()
        defer { rc.end() }
        _ = RenderPipeline.render(request, MermaidRendering.key(request, measurer, style, target), measurer, style.theme(), rc.control, cache: caches.scenes)
    }

    /// The parse's outcome: a request to lay out, or the render's result already.
    enum ParseStep: Sendable {
        case request(StreamRequest)
        case done(RenderResult)

        var result: RenderResult {
            switch self {
            case .request: .cancelled
            case .done(let result): result
            }
        }
    }

    /// The complete `source`'s parse, from `parses` or charged to `rc` (and kept there unless the host
    /// or the backstop cut it short).
    private static func parse(_ source: String, _ rc: RenderControl, _ parses: ParseCache) -> ParseStep {
        let request = self.request(source) { RenderPipeline.parse($0, rc.control, in: parses) }
        if rc.control.stopReason == .cancelled { return .done(stopped(rc, source)) }
        guard let request else { return .done(.empty(.zero)) }
        return .request(request)
    }

    /// Measure, layout and scene of `request`, charged to `rc`.
    private static func layout(
        _ request: StreamRequest, _ measurer: any TextMeasurer, _ style: MermaidStyle, _ theme: Theme, _ target: MermaidLayoutTarget, _ rc: RenderControl,
        _ cache: SceneCache
    ) -> RenderResult {
        let key = MermaidRendering.key(request, measurer, style, target)
        let result = RenderPipeline.render(request, key, measurer, theme, rc.control, cache: cache)
        if case .cancelled = result { return stopped(rc, request.source) }
        return result
    }

    /// A render of `source` that `rc` stopped: a failure when the backstop stopped it, else `.cancelled`
    /// (the host cancelled it).
    private static func stopped(_ rc: RenderControl, _ source: String) -> RenderResult {
        guard rc.backstopped else { return .cancelled }
        MermaidDebug.counters.withLock { $0.stopped += 1 }
        return .failed([rc.backstopDiagnostic(source)])
    }

    /// The complete `source`'s request, parsed by `parse`; nil when there is nothing to draw.
    private static func request(_ source: String, _ parse: @escaping @Sendable (String) -> ParseResult) -> StreamRequest? {
        guard case .render(let request) = StreamingSession(merfolk: RenderPipeline.merfolk, parse: parse).update(source, isComplete: true) else {
            return nil
        }
        return request
    }

    /// `result` as the caller's diagram, its text drawn later as `measurer` measured it; a failure throws.
    static func diagram(_ result: RenderResult, _ measurer: CoreTextMeasurer) throws(MermaidFailure) -> MermaidDiagram {
        switch result {
        case .ready(let d):
            return MermaidDiagram(
                d.scene, d.diagnostics, isPartial: false, stream: 0, drawing: DiagramDrawing(prepared: d.prepared, measuredWith: measurer), type: d.type
            )
        case .failed(let diagnostics): throw MermaidFailure(diagnostics: diagnostics)
        case .empty: throw MermaidFailure(diagnostics: [])
        case .cancelled: throw MermaidFailure.cancelled
        }
    }
}
#endif
