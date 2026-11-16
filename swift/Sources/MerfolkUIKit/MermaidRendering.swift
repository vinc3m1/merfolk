// The render step shared by MermaidUIView and the SwiftUI MermaidView: parse, measure, layout and
// scene off the main thread, a process-wide scene cache, and the state rule. Mirrors
// merfolk-android's MermaidRenderer.kt.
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
        var draws = 0
        var lastRenderNanos: UInt64 = 0
    }

    static let counters = OSAllocatedUnfairLock(initialState: Counters())

    /// Measure + layout + scene runs so far: each one is a re-layout.
    public static var sceneBuilds: Int { counters.withLock { $0.sceneBuilds } }

    /// Renders answered from the scene cache with no layout.
    public static var cacheHits: Int { counters.withLock { $0.cacheHits } }

    /// Diagrams drawn by any ``SceneRenderer``: each repaint counts one.
    public static var draws: Int { counters.withLock { $0.draws } }

    /// Wall time of the most recent parse + measure + layout + scene, in nanoseconds.
    public static var lastRenderNanos: UInt64 { counters.withLock { $0.lastRenderNanos } }
}

/// One render's inputs. Equal keys give the same diagram, so this is also the scene cache key.
/// The source compares by UTF-16 code units, as Kotlin compares strings: two canonically equivalent
/// sources can still hold different ids.
struct RenderKey: Hashable, Sendable {
    let source: String
    let fingerprint: String
    let fontSize: Double

    static func == (lhs: RenderKey, rhs: RenderKey) -> Bool {
        lhs.fontSize == rhs.fontSize && lhs.fingerprint.utf16.elementsEqual(rhs.fingerprint.utf16)
            && lhs.source.utf16.elementsEqual(rhs.source.utf16)
    }

    func hash(into hasher: inout Hasher) {
        hasher.combine(fontSize)
        hasher.combine(source.utf16.count)
        for unit in source.utf16 { hasher.combine(unit) }
        for unit in fingerprint.utf16 { hasher.combine(unit) }
    }
}

/// The outcome of one render, before a view folds in its last good diagram.
enum RenderResult: Sendable {
    case empty
    case ready(MermaidDiagram)
    case failed([Diagnostic])
}

/// Parse, measure, layout and scene for one source: stages 2 to 5, on the caller's (background)
/// thread. `isCancelled` runs between stages; nil means the render was cancelled.
enum RenderPipeline {
    /// One shared core instance with the default limits.
    static let merfolk = Merfolk()

    /// Process-wide scene cache (section 9), by count. Failed renders are never cached.
    static let cache = SceneCache(capacity: 64)

    static func peek(_ key: RenderKey) -> MermaidDiagram? {
        guard let hit = cache[key] else { return nil }
        MermaidDebug.counters.withLock { $0.cacheHits += 1 }
        return hit
    }

    static func render(_ key: RenderKey, _ measurer: any TextMeasurer, _ theme: Theme, isCancelled: () -> Bool) -> RenderResult? {
        if let hit = peek(key) { return .ready(hit) }
        if isBlank(key.source) { return .empty }
        let started = DispatchTime.now().uptimeNanoseconds
        let parsed = merfolk.parse(key.source)
        // Lenient parsing turns bad statements into warnings; an error left over (not a flowchart, a
        // limit) means the model is missing or cut short, so it is not drawn.
        guard let model = parsed.model, !parsed.hasErrors else { return .failed(parsed.diagnostics) }
        if case .flowchart(let flowchart) = model, flowchart.nodes.isEmpty {
            // A header only: nothing to draw yet. Every statement skipped: say why (held back while
            // streaming, where a broken tail is normal).
            return parsed.diagnostics.isEmpty ? .empty : .failed(parsed.diagnostics)
        }
        if isCancelled() { return nil }
        MermaidDebug.counters.withLock { $0.sceneBuilds += 1 }
        let result = merfolk.scene(model, measurer, theme)
        guard let scene = result.scene else { return .failed(parsed.diagnostics + result.diagnostics) }
        let elapsed = DispatchTime.now().uptimeNanoseconds - started
        MermaidDebug.counters.withLock { $0.lastRenderNanos = elapsed }
        if isCancelled() { return nil }
        let warnings = parsed.diagnostics.filter { $0.severity != .error } + result.diagnostics
        let diagram = MermaidDiagram(scene, warnings)
        cache[key] = diagram
        return .ready(diagram)
    }

    /// A cheap height guess (points) before the first render, so list rows do not jump: about one
    /// rank per statement line, capped. The core does not offer `estimatedSize` yet.
    static func estimatedHeight(_ source: String) -> Double {
        if isBlank(source) { return 0.0 }
        var statements = 0
        for line in source.split(omittingEmptySubsequences: false, whereSeparator: { $0 == "\n" || $0 == "\r" || $0 == "\r\n" }) {
            let trimmed = line.trimmingCharacters(in: .whitespaces)
            if !trimmed.isEmpty && !trimmed.hasPrefix("%%") { statements += 1 }
        }
        statements -= 1  // the header
        if statements <= 0 { return 0.0 }
        let guess = 40.0 + 70.0 * Double(statements)
        return guess > 480.0 ? 480.0 : guess
    }

    static func isBlank(_ source: String) -> Bool {
        source.unicodeScalars.allSatisfy { $0.properties.isWhitespace }
    }
}

/// A small thread-safe LRU, by count.
final class SceneCache: Sendable {
    private struct Storage {
        var map: [RenderKey: MermaidDiagram] = [:]
        /// Least recently used first.
        var order: [RenderKey] = []
    }

    private let capacity: Int
    private let storage = OSAllocatedUnfairLock(initialState: Storage())

    init(capacity: Int) {
        self.capacity = capacity
    }

    subscript(key: RenderKey) -> MermaidDiagram? {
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

/// The render step shared by ``MermaidUIView`` and the SwiftUI `MermaidView`: a synchronous cache
/// peek, a cancellable background render, and the rule that turns a result into the next
/// ``MermaidState``.
public enum MermaidRendering {
    /// The next state if it is known without rendering: a placeholder for a blank source, or a
    /// cached diagram (so a diagram seen before draws on its first frame). Nil when a render is needed.
    public static func peek(_ source: String, measurer: CoreTextMeasurer, style: MermaidStyle, current: MermaidState) -> MermaidState? {
        if RenderPipeline.isBlank(source) { return .placeholder(estimatedHeight: 0.0) }
        guard let hit = RenderPipeline.peek(key(source, measurer, style)) else { return nil }
        return next(.ready(hit), isComplete: true, current: current)
    }

    /// The state to show while the first render of `source` runs.
    public static func pending(_ source: String, current: MermaidState) -> MermaidState {
        if case .placeholder = current { return .placeholder(estimatedHeight: RenderPipeline.estimatedHeight(source)) }
        return current
    }

    /// Parses, measures, lays out and builds the scene on a background task, then returns the state
    /// that follows `current`. Cancelling the calling task stops the work between stages and throws
    /// `CancellationError`.
    public static func render(
        _ source: String,
        isComplete: Bool,
        measurer: CoreTextMeasurer,
        style: MermaidStyle,
        current: MermaidState
    ) async throws(CancellationError) -> MermaidState {
        let key = key(source, measurer, style)
        let theme = style.theme()
        let work = Task.detached(priority: .userInitiated) { () -> RenderResult? in
            RenderPipeline.render(key, measurer, theme) { Task.isCancelled }
        }
        let result = await withTaskCancellationHandler {
            await work.value
        } onCancel: {
            work.cancel()
        }
        guard let result, !Task.isCancelled else { throw CancellationError() }
        return next(result, isComplete: isComplete, current: current)
    }

    static func key(_ source: String, _ measurer: any TextMeasurer, _ style: MermaidStyle) -> RenderKey {
        RenderKey(source: source, fingerprint: measurer.fingerprint, fontSize: style.fontSize)
    }

    /// Folds a result into the state after `current`. Errors are held back while streaming.
    static func next(_ result: RenderResult, isComplete: Bool, current: MermaidState) -> MermaidState {
        let lastGood = current.diagram
        switch result {
        case .empty: return .placeholder(estimatedHeight: 0.0)
        case .ready(let diagram): return .ready(diagram)
        case .failed(let diagnostics): return isComplete ? .failed(diagnostics: diagnostics, lastGood: lastGood) : current
        }
    }
}
#endif
