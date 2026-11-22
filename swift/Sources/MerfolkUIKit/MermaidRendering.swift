// The render step shared by MermaidUIView and the SwiftUI MermaidView: the streaming session, measure,
// layout and scene off the main thread with core cancellation, a process-wide scene cache, and the
// state rule. Mirrors merfolk-android's MermaidRenderer.kt.
#if canImport(UIKit)
import Foundation
import os
@_spi(Preview) import MerfolkCore

/// Debug counters for tests and the demo (native architecture doc, section 9: "light to dark switch
/// causes zero re-layouts"). Process-wide; every view counts here.
public enum MermaidDebug {
    struct Counters {
        var sceneBuilds = 0
        var cacheHits = 0
        var cancelledRenders = 0
        var draws = 0
        var lastRenderNanos: UInt64 = 0
    }

    static let counters = OSAllocatedUnfairLock(initialState: Counters())

    /// Measure + layout + scene runs so far: each one is a re-layout.
    public static var sceneBuilds: Int { counters.withLock { $0.sceneBuilds } }

    /// Renders answered from the scene cache with no layout.
    public static var cacheHits: Int { counters.withLock { $0.cacheHits } }

    /// Renders stopped by cancellation inside the core (never cached).
    public static var cancelledRenders: Int { counters.withLock { $0.cancelledRenders } }

    /// Diagrams drawn by any ``SceneRenderer``: each repaint counts one.
    public static var draws: Int { counters.withLock { $0.draws } }

    /// Wall time of the most recent measure + layout + scene, in nanoseconds.
    public static var lastRenderNanos: UInt64 { counters.withLock { $0.lastRenderNanos } }
}

/// What a view asks to draw: one step of its ``MermaidStream``. Opaque; hand it to ``MermaidRendering``.
public struct MermaidRequest: Sendable, CustomStringConvertible {
    let core: StreamRequest
    let sequence: Int

    /// The text that will be drawn: all of it once complete, otherwise the text up to the last
    /// complete statement.
    public var source: String { core.source }

    /// False while the source is still streaming in.
    public var isComplete: Bool { core.isFinal }

    public var description: String { "MermaidRequest(#\(sequence), \(source.utf16.count) chars, isComplete=\(isComplete))" }
}

/// The streaming rules for one view (native architecture doc, section 7), over the core's
/// `StreamingSession`: redraw only when a statement completes, hold errors and the direction until
/// the source is complete. Not thread-safe; views call it on the main thread.
public final class MermaidStream {
    private let session = StreamingSession(merfolk: RenderPipeline.merfolk)
    private var sequence = 0

    /// The newest request, or nil before the first.
    public private(set) var current: MermaidRequest?

    public init() {}

    /// The request for `source`, or nil when what is on screen is still right (nothing to do).
    public func update(_ source: String, isComplete: Bool) -> MermaidRequest? {
        guard case .render(let request) = session.update(source, isFinal: isComplete) else { return nil }
        sequence += 1
        let next = MermaidRequest(core: request, sequence: sequence)
        current = next
        return next
    }
}

/// One render's layout inputs. Equal keys give the same scene, so this is also the scene cache key.
/// The source compares by UTF-16 code units, as Kotlin compares strings: two canonically equivalent
/// sources can still hold different ids.
struct RenderKey: Hashable, Sendable {
    let source: String
    let direction: FlowDirection?
    let fingerprint: String
    let fontSize: Double

    static func == (lhs: RenderKey, rhs: RenderKey) -> Bool {
        lhs.fontSize == rhs.fontSize && lhs.direction == rhs.direction && lhs.fingerprint.utf16.elementsEqual(rhs.fingerprint.utf16)
            && lhs.source.utf16.elementsEqual(rhs.source.utf16)
    }

    func hash(into hasher: inout Hasher) {
        hasher.combine(fontSize)
        hasher.combine(direction)
        hasher.combine(source.utf16.count)
        for unit in source.utf16 { hasher.combine(unit) }
        for unit in fingerprint.utf16 { hasher.combine(unit) }
    }
}

/// The outcome of one render, before a view folds in its last good diagram.
enum RenderResult: Sendable {
    /// Nothing to draw yet.
    case empty(EstimatedSize)
    case ready(MermaidDiagram)
    case failed([Diagnostic])
    /// Stopped by the host; the view keeps what it shows.
    case cancelled
}

/// Measure, layout and scene for one request: stages 3 to 5, on the caller's (background) thread.
/// The parse is already done: the request carries it.
enum RenderPipeline {
    /// One shared core instance with the default limits.
    static let merfolk = Merfolk()

    /// Process-wide scene cache (section 9), by count. Failed and cancelled renders are never cached.
    static let cache = SceneCache(capacity: 64)

    /// The answer when no layout is needed: nothing to draw, an error, or a cached scene. Nil otherwise.
    /// `cache` is the shared one except in tests, which pass their own so that tests running in
    /// parallel cannot evict or clear what another test checks.
    static func quick(_ request: StreamRequest, _ key: RenderKey, cache: SceneCache = cache) -> RenderResult? {
        // No source at all is a placeholder, never an error.
        if isBlank(request.source) { return .empty(.zero) }
        // A final source with an error left over (not a flowchart, a limit) is not drawn: the model
        // is missing or cut short. While streaming, the session has held errors back already.
        if request.isFinal && request.parse.hasErrors { return .failed(request.diagnostics) }
        if request.model.map(isEmpty) ?? true {
            // A header only: nothing to draw yet. Every statement skipped: say why, once complete.
            return request.isFinal && !request.diagnostics.isEmpty ? .failed(request.diagnostics) : .empty(.zero)
        }
        guard let hit = cache[key] else { return nil }
        MermaidDebug.counters.withLock { $0.cacheHits += 1 }
        return .ready(diagram(hit, request))
    }

    static func render(
        _ request: StreamRequest, _ key: RenderKey, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, cache: SceneCache = cache
    ) -> RenderResult {
        if let known = quick(request, key, cache: cache) { return known }
        guard let model = request.model else { return .empty(.zero) }
        let started = DispatchTime.now().uptimeNanoseconds
        MermaidDebug.counters.withLock { $0.sceneBuilds += 1 }
        let result = merfolk.scene(model, measurer, theme, control: control)
        guard let scene = result.scene else {
            if control.stopReason != nil {
                MermaidDebug.counters.withLock { $0.cancelledRenders += 1 }
                return .cancelled
            }
            return .failed(request.diagnostics + result.diagnostics)
        }
        let elapsed = DispatchTime.now().uptimeNanoseconds - started
        MermaidDebug.counters.withLock { $0.lastRenderNanos = elapsed }
        cache[key] = scene
        return .ready(diagram(scene, request))
    }

    private static func diagram(_ scene: Scene, _ request: StreamRequest) -> MermaidDiagram {
        MermaidDiagram(scene, request.diagnostics.filter { $0.severity != .error }, isPartial: !request.isFinal)
    }

    /// Renders a complete `source` now, on this thread. For tests.
    static func renderComplete(
        _ source: String, _ measurer: any TextMeasurer, _ style: MermaidStyle, _ control: Control = Control(), cache: SceneCache = cache
    ) -> RenderResult {
        guard case .render(let request) = StreamingSession(merfolk: merfolk).update(source, isFinal: true) else { return .empty(.zero) }
        return render(request, MermaidRendering.key(request, measurer, style), measurer, style.theme(), control, cache: cache)
    }

    private static func isEmpty(_ model: DiagramModel) -> Bool {
        if case .flowchart(let flowchart) = model { return flowchart.nodes.isEmpty }
        return false
    }

    static func isBlank(_ source: String) -> Bool {
        source.unicodeScalars.allSatisfy { $0.properties.isWhitespace }
    }
}

/// A small thread-safe LRU, by count.
final class SceneCache: Sendable {
    private struct Storage {
        var map: [RenderKey: Scene] = [:]
        /// Least recently used first.
        var order: [RenderKey] = []
    }

    private let capacity: Int
    private let storage = OSAllocatedUnfairLock(initialState: Storage())

    init(capacity: Int) {
        self.capacity = capacity
    }

    subscript(key: RenderKey) -> Scene? {
        get {
            storage.withLock { s in
                guard let hit = s.map[key] else { return nil }
                if let i = s.order.firstIndex(of: key) { s.order.remove(at: i) }
                s.order.append(key)
                return hit
            }
        }
        set {
            storage.withLock { s in
                if let i = s.order.firstIndex(of: key) { s.order.remove(at: i) }
                guard let newValue else {
                    s.map[key] = nil
                    return
                }
                s.map[key] = newValue
                s.order.append(key)
                while s.order.count > capacity {
                    let eldest = s.order.removeFirst()
                    s.map[eldest] = nil
                }
            }
        }
    }

    func removeAll() {
        storage.withLock { s in
            s.map.removeAll()
            s.order.removeAll()
        }
    }
}

/// The render step shared by ``MermaidUIView`` and the SwiftUI `MermaidView`: a synchronous answer
/// when no layout is needed, a cancellable background render, and the rule that turns a result into
/// the next ``MermaidState``. Views get requests from a ``MermaidStream`` and keep one render in flight.
public enum MermaidRendering {
    /// The next state if it is known without a layout: a placeholder, an error, or a cached diagram
    /// (so a diagram seen before draws on its first frame). Nil when a render is needed.
    public static func peek(_ request: MermaidRequest, measurer: CoreTextMeasurer, style: MermaidStyle, current: MermaidState) -> MermaidState? {
        guard let result = RenderPipeline.quick(request.core, key(request.core, measurer, style)) else { return nil }
        return next(result, isComplete: request.isComplete, current: current)
    }

    /// The state to show while `request` renders: a placeholder with the size estimate, or what is shown now.
    public static func pending(_ request: MermaidRequest, current: MermaidState) -> MermaidState {
        if case .placeholder = current { return .placeholder(estimate: EstimatedSize.of(request.core.model)) }
        return current
    }

    /// Measures, lays out and builds the scene on a background task, then returns the state that
    /// follows `current`. Cancelling the calling task stops the core's work at its next check (the
    /// core's `Control`, through `Task.isCancelled`), caches nothing, and throws `CancellationError`.
    public static func render(
        _ request: MermaidRequest,
        measurer: CoreTextMeasurer,
        style: MermaidStyle,
        current: MermaidState
    ) async throws(CancellationError) -> MermaidState {
        let result = try await renderResult(request.core, measurer, style)
        return next(result, isComplete: request.isComplete, current: current)
    }

    static func renderResult(_ request: StreamRequest, _ measurer: any TextMeasurer, _ style: MermaidStyle) async throws(CancellationError) -> RenderResult {
        let key = key(request, measurer, style)
        let theme = style.theme()
        let work = Task.detached(priority: .userInitiated) { () -> RenderResult in
            // Runs on the render thread at every check: this detached task's cancellation.
            let control = Control(isCancelled: { Task.isCancelled })
            return RenderPipeline.render(request, key, measurer, theme, control)
        }
        let result = await withTaskCancellationHandler {
            await work.value
        } onCancel: {
            work.cancel()
        }
        if case .cancelled = result { throw CancellationError() }
        if Task.isCancelled { throw CancellationError() }
        return result
    }

    static func key(_ request: StreamRequest, _ measurer: any TextMeasurer, _ style: MermaidStyle) -> RenderKey {
        var direction: FlowDirection?
        if case .flowchart(let flowchart) = request.model { direction = flowchart.direction }
        return RenderKey(source: request.source, direction: direction, fingerprint: measurer.fingerprint, fontSize: style.fontSize)
    }

    /// Folds a result into the state after `current`. Errors are held back while streaming.
    static func next(_ result: RenderResult, isComplete: Bool, current: MermaidState) -> MermaidState {
        let lastGood = current.diagram
        switch result {
        case .empty(let estimate): return .placeholder(estimate: estimate)
        case .ready(let diagram): return .ready(diagram)
        case .failed(let diagnostics): return isComplete ? .failed(diagnostics: diagnostics, lastGood: lastGood) : current
        case .cancelled: return current
        }
    }
}
#endif
