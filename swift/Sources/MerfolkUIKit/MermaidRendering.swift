// The render step shared by MermaidUIView and the SwiftUI MermaidView: the streaming session, measure,
// layout and scene off the main thread with core cancellation, a process-wide scene cache, and the
// state rule. Mirrors merfolk-android's MermaidRenderer.kt.
#if canImport(UIKit)
import Foundation
import os
@_spi(Preview) import MerfolkCore

/// Debug counters for tests and the demo (native architecture doc, section 9: "light to dark switch
/// causes zero re-layouts"). Process-wide; every view counts here. Internal tier: the demo reads it
/// through `@_spi(Internal) import MerfolkUIKit`; apps should not.
@_spi(Internal)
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

/// Whether a view lays a diagram out for the width it has (the adaptive planner's first tier: layout
/// strategy doc, section 4.2). Mirrors merfolk-android's `MermaidAdaptation`.
public enum MermaidAdaptation: Hashable, Sendable {
    /// Fits the view's width at readable size, and only as far as needed: Pele's tighter spacing,
    /// long labels wrapped narrower, and a left-to-right (or right-to-left) flowchart drawn top to
    /// bottom (or bottom to top) when that is what makes it fit; a sequence diagram without its
    /// bottom row of participants (the top row stays in sight while it scrolls), wrapped and packed
    /// closer; a Gantt chart on a phone with its task names in a column that stays in sight while the
    /// timeline scrolls sideways. Node and edge sets, labels, shapes, subgraphs and the directions
    /// written inside them never change. The default.
    case adaptive

    /// As the source asks, at any width: a wide diagram pans (``MermaidFit/readable``) or shrinks
    /// (``MermaidFit/width``).
    case asAuthored

    /// A sequence diagram as a transcript: its participants, then one row per message (`Alice → Bob:
    /// Hello`), notes in place and blocks as indented sections, wrapped to the view's width. Other
    /// diagrams are drawn as with ``adaptive``.
    case transcript
}

/// One change the adaptive layout made to fit a view's width, in ``MermaidDiagram/adaptations``: an
/// open value, so a later planner tier adds kinds without breaking hosts (keep a `default` branch).
/// Mirrors merfolk-android's `MermaidAdaptationKind`. The raw value is the core's name for it, as in
/// the conformance fixtures' adaptation reports.
public struct MermaidAdaptationKind: Hashable, Sendable, RawRepresentable, CustomStringConvertible {
    public let rawValue: String

    public init(rawValue: String) {
        self.rawValue = rawValue
    }

    public var description: String { rawValue }

    /// Pele's tighter spacing: nodes and ranks closer together, subgraphs padded less.
    public static let compactSpacing = MermaidAdaptationKind(rawValue: "compactSpacing")
    /// Long node and edge labels wrapped onto more, narrower lines.
    public static let wrapLabels = MermaidAdaptationKind(rawValue: "wrapLabels")
    /// Nodes narrower than Mermaid's 120-point minimum, down to the wrap width.
    public static let narrowNodes = MermaidAdaptationKind(rawValue: "narrowNodes")
    /// A left-to-right flowchart drawn top to bottom, or right-to-left bottom to top.
    public static let flipDirection = MermaidAdaptationKind(rawValue: "flipDirection")
    /// A sequence diagram without its bottom row of participants: the top row stays in sight instead.
    public static let hideFooter = MermaidAdaptationKind(rawValue: "hideFooter")
    /// A pie chart's legend below the pie instead of beside it; a radar chart's legend below the chart.
    public static let legendBelow = MermaidAdaptationKind(rawValue: "legendBelow")
    /// A Gantt chart's task names in a column that stays in sight while its timeline, wider than the
    /// view, scrolls sideways.
    public static let pinnedColumn = MermaidAdaptationKind(rawValue: "pinnedColumn")
    /// A user journey's tasks stacked as cards down the width, each with its face and people.
    public static let stackTasks = MermaidAdaptationKind(rawValue: "stackTasks")
    /// A chart drawn as wide as the view: a quadrant chart with its plot square and its labels wrapped, an
    /// XY chart with crowded x-axis labels turned, a radar chart with its radius fitted to its labels, a
    /// Sankey diagram with its labels wrapped between the columns.
    public static let fitChart = MermaidAdaptationKind(rawValue: "fitChart")
    /// A block diagram's grids laid out fewer columns wide, down to one, so its blocks stack down the view.
    public static let reflowColumns = MermaidAdaptationKind(rawValue: "reflowColumns")
    /// A packet diagram's fields in rows of fewer bits, so the rows fit the view.
    public static let splitRows = MermaidAdaptationKind(rawValue: "splitRows")
    /// An architecture diagram's grid turned across its diagonal, so a row of services runs down.
    public static let turnGrid = MermaidAdaptationKind(rawValue: "turnGrid")
    /// A kanban board's columns folded into rows as wide as the view: on a phone, one column after another.
    public static let stackColumns = MermaidAdaptationKind(rawValue: "stackColumns")
    /// A C4 diagram's elements wrapped into rows as wide as the view, its boundaries one to a row with tighter margins.
    public static let wrapRows = MermaidAdaptationKind(rawValue: "wrapRows")

    /// Every kind this version knows, in the order the planner tries them.
    public static let known: [MermaidAdaptationKind] = [
        .compactSpacing,
        .wrapLabels,
        .narrowNodes,
        .flipDirection,
        .hideFooter,
        .legendBelow,
        .pinnedColumn,
        .stackTasks,
        .fitChart,
        .reflowColumns,
        .splitRows,
        .turnGrid,
        .stackColumns,
        .wrapRows,
    ]
}

/// What a view's width asks of the layout: its width class, the adaptation and the readable fit's
/// smallest text size; and the host's clock, for a Gantt chart (``withClock(_:timeZone:)``). Values
/// for widths in one class are equal, so a small resize renders nothing new (native architecture doc,
/// section 9). Views make one per render.
/// Internal tier (`package`): for merfolk's own modules and tests; it changes without notice.
package struct MermaidLayoutTarget: Hashable, Sendable, CustomStringConvertible {
    let widthClass: WidthClass
    let adaptive: Bool
    let minimumTextSize: Double
    let transcript: Bool
    /// The core's clock: local wall-clock milliseconds since 1970-01-01T00:00, or nil for none.
    let now: Double?

    private init(_ widthClass: WidthClass, _ adaptive: Bool, _ minimumTextSize: Double, _ transcript: Bool = false, now: Double? = nil) {
        self.widthClass = widthClass
        self.adaptive = adaptive
        self.minimumTextSize = minimumTextSize
        self.transcript = transcript
        self.now = now
    }

    /// This target with the host's clock, for a Gantt chart: the today line at `date` read in
    /// `timeZone`, and that day for what Mermaid takes from today (a task after an id that does not
    /// exist, date fields the `dateFormat` leaves out). Nil, the default, draws no today line and takes
    /// 1970-01-01. merfolk never reads the clock itself, so a chart draws the same until the host passes
    /// a new time. Other diagrams ignore it. Whole milliseconds, as on Android.
    package func withClock(_ date: Date?, timeZone: TimeZone = .current) -> MermaidLayoutTarget {
        let local = date.map { d -> Double in
            let ms = (d.timeIntervalSince1970 * 1000).rounded(.down)
            return ms + Double(timeZone.secondsFromGMT(for: d)) * 1000
        }
        if local == now { return self }
        return MermaidLayoutTarget(widthClass, adaptive, minimumTextSize, transcript, now: local)
    }

    /// This target without the clock: the key for a diagram that does not read it.
    var withoutClock: MermaidLayoutTarget {
        now == nil ? self : MermaidLayoutTarget(widthClass, adaptive, minimumTextSize, transcript)
    }

    /// The width class planned for, such as `w320`, or `unbounded` (as authored).
    package var widthClassName: String { widthClass.name }

    /// The core's policy.
    var policy: LayoutPolicy { transcript ? .transcript : adaptive ? .adaptive : .asAuthored }

    /// The core's viewport; `streaming` holds a flip until the source is complete.
    func viewport(streaming: Bool) -> Viewport { Viewport(widthClass, minTextSize: minimumTextSize, streaming: streaming) }

    package var description: String {
        let base =
            transcript ? "transcript, \(widthClassName)" : adaptive ? "\(widthClassName), minimumTextSize=\(minimumTextSize)" : "asAuthored"
        guard let now else { return "MermaidLayoutTarget(\(base))" }
        return "MermaidLayoutTarget(\(base), now=\(Int64(now)))"
    }

    /// No width to fit: the layout the source asks for.
    package static let asAuthored = MermaidLayoutTarget(.unbounded, false, 0.0)

    /// For a view `width` points wide (infinite when it can grow sideways), laid out per
    /// `adaptation`, readable when body text is at least `minimumTextSize` (``MermaidUIView/minimumTextSize``).
    /// ``asAuthored`` when nothing could adapt: the adaptation is off, the width unbounded, or any
    /// text size is readable. A transcript is laid out for the width class, or for a phone's width when
    /// the width is unbounded.
    package static func of(width: Double, adaptation: MermaidAdaptation, minimumTextSize: Double = 11.0) -> MermaidLayoutTarget {
        if adaptation == .asAuthored { return asAuthored }
        let widthClass = WidthClass.of(width)
        if adaptation == .transcript {
            let readable = minimumTextSize > 0.0 ? minimumTextSize : 11.0
            return MermaidLayoutTarget(widthClass, widthClass.isBounded, readable, true)
        }
        if !widthClass.isBounded || !(minimumTextSize > 0.0) { return asAuthored }
        return MermaidLayoutTarget(widthClass, true, minimumTextSize)
    }
}

/// What a view asks to draw: one step of its ``MermaidStream``. Opaque; hand it to ``MermaidRendering``.
/// Internal tier (`package`): for merfolk's own modules and tests; it changes without notice.
package struct MermaidRequest: Sendable, CustomStringConvertible {
    let core: StreamRequest
    let sequence: Int
    /// Which stream of its ``MermaidStream`` this is part of: a new one starts after each complete source.
    var stream: Int = 0

    /// The text that will be drawn: all of it once complete, otherwise the text up to the last
    /// complete statement.
    package var source: String { core.source }

    /// False while the source is still streaming in.
    package var isComplete: Bool { core.isComplete }

    package var description: String { "MermaidRequest(#\(sequence), \(source.utf16.count) chars, isComplete=\(isComplete))" }
}

/// The streaming rules for one view (native architecture doc, section 7), over the core's
/// `StreamingSession`: redraw only when a statement completes, hold errors and the direction until
/// the source is complete. Not thread-safe; views call it on the main thread.
/// Internal tier (`package`): for merfolk's own modules and tests; it changes without notice.
package final class MermaidStream {
    private let session = StreamingSession(merfolk: RenderPipeline.merfolk)
    private var sequence = 0
    private var lastComplete = true
    private var stream = 0

    /// Stream numbers, process-wide, so no two views share one.
    private static let streams = OSAllocatedUnfairLock(initialState: 0)

    /// The newest request, or nil before the first.
    package private(set) var current: MermaidRequest?

    package init() {}

    /// The request for `source`, or nil when what is on screen is still right (nothing to do).
    package func update(_ source: String, isComplete: Bool) -> MermaidRequest? {
        // As the core's session: the update after a complete one starts a new stream. The planner's
        // prior decision is only ever one this stream made.
        if lastComplete {
            stream = Self.streams.withLock { n in
                n += 1
                return n
            }
        }
        lastComplete = isComplete
        guard case .render(let request) = session.update(source, isComplete: isComplete) else { return nil }
        sequence += 1
        let next = MermaidRequest(core: request, sequence: sequence, stream: stream)
        current = next
        return next
    }
}

/// One render's layout inputs. Equal keys give the same scene, so this is also the scene cache key.
/// The source compares by UTF-16 code units, as Kotlin compares strings: two canonically equivalent
/// sources can still hold different ids. The planner's inputs are as it reads them: `priorFlipped`
/// only for an LR or RL diagram that adapts, `hold` (a flip held while streaming) only with it, and
/// the target's clock only for a Gantt chart, so renders that cannot differ share a key.
struct RenderKey: Hashable, Sendable {
    let source: String
    let direction: FlowDirection?
    let fingerprint: String
    let fontSize: Double
    var target: MermaidLayoutTarget = .asAuthored
    var priorFlipped = false
    var hold = false

    static func == (lhs: RenderKey, rhs: RenderKey) -> Bool {
        lhs.fontSize == rhs.fontSize && lhs.direction == rhs.direction && lhs.fingerprint.utf16.elementsEqual(rhs.fingerprint.utf16)
            && lhs.target == rhs.target && lhs.priorFlipped == rhs.priorFlipped && lhs.hold == rhs.hold
            && lhs.source.utf16.elementsEqual(rhs.source.utf16)
    }

    func hash(into hasher: inout Hasher) {
        hasher.combine(fontSize)
        hasher.combine(direction)
        hasher.combine(target)
        hasher.combine(priorFlipped)
        hasher.combine(hold)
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
    /// One shared core instance, with ``MermaidConfiguration/limits`` (the default limits unless the host set them).
    static var merfolk: Merfolk { shared.withLock { $0 } }

    private static let shared = OSAllocatedUnfairLock(initialState: Merfolk())

    /// New limits for the streams and renders that start from now on; the cache's scenes were made under the old ones.
    static func configure(_ limits: Limits) {
        shared.withLock { $0 = Merfolk(limits: limits) }
        cache.removeAll()
    }

    /// Process-wide scene cache (section 9), by count and by weight. Failed and cancelled renders are
    /// never cached.
    static let cache = SceneCache(capacity: 64)

    /// The answer when no layout is needed: nothing to draw, an error, or a cached scene. Nil otherwise.
    /// `cache` is the shared one except in tests, which pass their own so that tests running in
    /// parallel cannot evict or clear what another test checks. `stream` is the request's stream,
    /// which the diagram keeps for the next render's prior decision.
    static func quick(_ request: StreamRequest, _ key: RenderKey, cache: SceneCache = cache, stream: Int = 0) -> RenderResult? {
        // No source at all is a placeholder, never an error.
        if isBlank(request.source) { return .empty(.zero) }
        // A final source with an error left over (not a flowchart, a limit) is not drawn: the model
        // is missing or cut short. While streaming, the session has held errors back already.
        if request.isComplete && request.parse.hasErrors { return .failed(request.diagnostics) }
        if request.model.map(isEmpty) ?? true {
            // A header only: nothing to draw yet. Every statement skipped: say why, once complete.
            return request.isComplete && !request.diagnostics.isEmpty ? .failed(request.diagnostics) : .empty(.zero)
        }
        guard let hit = cache[key] else { return nil }
        MermaidDebug.counters.withLock { $0.cacheHits += 1 }
        return .ready(diagram(hit, request, stream))
    }

    static func render(
        _ request: StreamRequest, _ key: RenderKey, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, cache: SceneCache = cache,
        stream: Int = 0
    ) -> RenderResult {
        if let known = quick(request, key, cache: cache, stream: stream) { return known }
        guard let model = request.model else { return .empty(.zero) }
        let started = DispatchTime.now().uptimeNanoseconds
        MermaidDebug.counters.withLock { $0.sceneBuilds += 1 }
        let prior: AdaptationDecision? = key.priorFlipped ? .flippedDecision : nil
        let result = merfolk.scene(
            model, measurer, theme, control: control, viewport: key.target.viewport(streaming: key.hold), policy: key.target.policy, prior: prior,
            now: key.target.now
        )
        guard let scene = result.scene else {
            // Stopped by the host: the view keeps what it shows. Over the work budget
            // (MermaidConfiguration.workBudget) is a failure, MF3004 among the diagnostics.
            if control.stopReason == .cancelled {
                MermaidDebug.counters.withLock { $0.cancelledRenders += 1 }
                return .cancelled
            }
            return .failed(request.diagnostics + result.diagnostics)
        }
        let elapsed = DispatchTime.now().uptimeNanoseconds - started
        MermaidDebug.counters.withLock { $0.lastRenderNanos = elapsed }
        cache[key] = scene
        return .ready(diagram(scene, request, stream))
    }

    private static func diagram(_ scene: Scene, _ request: StreamRequest, _ stream: Int) -> MermaidDiagram {
        MermaidDiagram(
            scene, request.diagnostics.filter { $0.severity != .error }, isPartial: !request.isComplete, stream: stream,
            type: request.model?.diagramType ?? DiagramType("diagram")
        )
    }

    /// Renders a complete `source` now, on this thread, for `target`. For tests.
    static func renderComplete(
        _ source: String, _ measurer: any TextMeasurer, _ style: MermaidStyle, _ control: Control = Control(), cache: SceneCache = cache,
        target: MermaidLayoutTarget = .asAuthored
    ) -> RenderResult {
        guard case .render(let request) = StreamingSession(merfolk: merfolk).update(source, isComplete: true) else { return .empty(.zero) }
        return render(request, MermaidRendering.key(request, measurer, style, target), measurer, style.theme(), control, cache: cache)
    }

    private static func isEmpty(_ model: DiagramModel) -> Bool { model.isEmpty }

    static func isBlank(_ source: String) -> Bool {
        source.unicodeScalars.allSatisfy { $0.properties.isWhitespace }
    }
}

/// A small thread-safe LRU, by count and by weight: at most `capacity` scenes and `maxWeight` units of
/// `weight(_:)` in all. A scene heavier than `maxWeight` on its own is not kept.
///
/// Why a weight (performance note, docs/research/2026-11-22-performance.md): scenes range from a few
/// kilobytes to about 6.7 MB here (a sequence diagram of 3,400 messages at the 50,000-character limit,
/// 40,800 units), so 64 by count alone could hold 400 MB. A unit is 160 to 250 bytes in Swift and 100
/// to 130 on the JVM; the default cap keeps the cache near 20 MB here.
final class SceneCache: Sendable {
    private struct Storage {
        var map: [RenderKey: (scene: Scene, weight: Int)] = [:]
        /// Least recently used first.
        var order: [RenderKey] = []
        var total = 0
        var capacity: Int

        /// Drops the least recently used scenes until both bounds hold.
        mutating func trim(_ maxWeight: Int) {
            while order.count > capacity || total > maxWeight, !order.isEmpty {
                let eldest = order.removeFirst()
                if let old = map.removeValue(forKey: eldest) { total -= old.weight }
            }
        }
    }

    /// About 20 MB of scenes in Swift, 12 MB on the JVM.
    static let maxWeight = 100_000

    private let maxWeight: Int
    private let storage: OSAllocatedUnfairLock<Storage>

    init(capacity: Int, maxWeight: Int = SceneCache.maxWeight) {
        self.maxWeight = maxWeight
        self.storage = OSAllocatedUnfairLock(initialState: Storage(capacity: capacity))
    }

    /// At most this many scenes ([MermaidConfiguration.cacheSize]); a smaller value evicts the least
    /// recently used at once.
    var capacity: Int {
        get { storage.withLock { $0.capacity } }
        set {
            let maxWeight = self.maxWeight
            storage.withLock { s in
                s.capacity = newValue
                s.trim(maxWeight)
            }
        }
    }

    /// Units held now, for tests.
    var weight: Int { storage.withLock { $0.total } }

    /// A scene's weight: its draw ops (each group, path command and text line counts) and elements.
    static func weight(_ scene: Scene) -> Int {
        var n = scene.elements.count
        var stack: [[DrawOp]] = [scene.ops]
        if let h = scene.stickyHeader { stack.append(h.ops) }
        if let c = scene.stickyColumn {
            stack.append(c.ops)
            stack.append(c.corner)
        }
        while let ops = stack.popLast() {
            for op in ops {
                n += 1
                switch op {
                case .group(let g): stack.append(g.ops)
                case .path(let p): n += p.commands.count
                case .text(let t): n += t.lines.count
                default: break
                }
            }
        }
        return n
    }

    subscript(key: RenderKey) -> Scene? {
        get {
            storage.withLock { s in
                guard let hit = s.map[key] else { return nil }
                if let i = s.order.firstIndex(of: key) { s.order.remove(at: i) }
                s.order.append(key)
                return hit.scene
            }
        }
        set {
            let added = newValue.map { SceneCache.weight($0) } ?? 0
            let maxWeight = self.maxWeight
            storage.withLock { s in
                if let i = s.order.firstIndex(of: key) { s.order.remove(at: i) }
                if let old = s.map.removeValue(forKey: key) { s.total -= old.weight }
                guard let newValue, added <= maxWeight else { return }
                s.map[key] = (newValue, added)
                s.total += added
                s.order.append(key)
                s.trim(maxWeight)
            }
        }
    }

    func removeAll() {
        storage.withLock { s in
            s.map.removeAll()
            s.order.removeAll()
            s.total = 0
        }
    }
}

/// The render step shared by ``MermaidUIView`` and the SwiftUI `MermaidView`: a synchronous answer
/// when no layout is needed, a cancellable background render, and the rule that turns a result into
/// the next ``MermaidState``. Views get requests from a ``MermaidStream`` and keep one render in flight.
/// Internal tier (`package`): for merfolk's own modules and tests; it changes without notice.
package enum MermaidRendering {
    /// The next state if it is known without a layout: a placeholder, an error, or a cached diagram
    /// (so a diagram seen before draws on its first frame). Nil when a render is needed. `target` is
    /// the view's width class and adaptation; the diagram in `current`, when it is from the same
    /// stream, gives the planner its prior decision.
    package static func peek(
        _ request: MermaidRequest, measurer: CoreTextMeasurer, style: MermaidStyle, current: MermaidState, target: MermaidLayoutTarget = .asAuthored
    ) -> MermaidState? {
        let key = key(request.core, measurer, style, target, prior(request, current))
        guard let result = RenderPipeline.quick(request.core, key, stream: request.stream) else { return nil }
        return next(result, isComplete: request.isComplete, current: current)
    }

    /// The state to show while `request` renders: a placeholder with the size estimate for `target`
    /// (laid out for its width class as the planner would, from the parse alone), or what is shown now.
    package static func pending(_ request: MermaidRequest, current: MermaidState, target: MermaidLayoutTarget = .asAuthored) -> MermaidState {
        if case .placeholder = current {
            return .placeholder(estimate: EstimatedSize.of(request.core.model, viewport: target.viewport(streaming: false), policy: target.policy))
        }
        return current
    }

    /// Measures, lays out and builds the scene on a background task, then returns the state that
    /// follows `current`. Cancelling the calling task stops the core's work at its next check (the
    /// core's `Control`, through `Task.isCancelled`), caches nothing, and throws `CancellationError`.
    /// `target` and `current` as for ``peek(_:measurer:style:current:target:)``.
    package static func render(
        _ request: MermaidRequest,
        measurer: CoreTextMeasurer,
        style: MermaidStyle,
        current: MermaidState,
        target: MermaidLayoutTarget = .asAuthored
    ) async throws(CancellationError) -> MermaidState {
        let result = try await renderResult(request.core, measurer, style, target, prior(request, current), stream: request.stream)
        return next(result, isComplete: request.isComplete, current: current)
    }

    static func renderResult(
        _ request: StreamRequest, _ measurer: any TextMeasurer, _ style: MermaidStyle, _ target: MermaidLayoutTarget = .asAuthored,
        _ prior: AdaptationDecision? = nil, stream: Int = 0
    ) async throws(CancellationError) -> RenderResult {
        let key = key(request, measurer, style, target, prior)
        let theme = style.theme()
        let work = Task.detached(priority: .userInitiated) { () -> RenderResult in
            // Runs on the render thread at every check: this detached task's cancellation.
            let control = Control(workBudget: MermaidConfiguration.workBudget ?? Control.unlimited, isCancelled: { Task.isCancelled })
            return RenderPipeline.render(request, key, measurer, theme, control, stream: stream)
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

    static func key(
        _ request: StreamRequest, _ measurer: any TextMeasurer, _ style: MermaidStyle, _ target: MermaidLayoutTarget = .asAuthored,
        _ prior: AdaptationDecision? = nil
    ) -> RenderKey {
        let direction = request.model?.direction
        let canFlip = direction == .lr || direction == .rl
        let priorFlipped = target.adaptive && canFlip && (prior?.flipped ?? false)
        var keyTarget = target.withoutClock
        if case .gantt = request.model { keyTarget = target }
        return RenderKey(
            source: request.source, direction: direction, fingerprint: measurer.fingerprint, fontSize: style.fontSize, target: keyTarget,
            priorFlipped: priorFlipped, hold: priorFlipped && !request.isComplete
        )
    }

    /// The planner's prior decision for `request`: the one the diagram in `current` was planned with
    /// an answer to, when it is from the same stream (a resize, or more of the same streaming text).
    /// A new source starts with none, so a reused cell never inherits another diagram's.
    static func prior(_ request: MermaidRequest, _ current: MermaidState) -> AdaptationDecision? {
        guard let shown = current.diagram, shown.stream == request.stream, request.stream != 0 else { return nil }
        return shown.decision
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
