// The render step shared by MermaidUIView and the SwiftUI MermaidView: the streaming session's parse,
// measure, layout and scene on a render queue of their own, with core cancellation, a work budget and
// a backstop; process-wide parse and scene caches; the state rule with content identity. Mirrors
// merfolk-android's MermaidRenderer.kt.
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
        /// Parses run by the views' streams (not answered from the parse cache).
        var parses = 0
        /// Renders stopped over their work budget or by the backstop.
        var stopped = 0
        /// `MermaidDiagram.renderSync` calls made on the main thread.
        var mainThreadBlockingCalls = 0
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

    /// Parses run (not answered from the parse cache), by the views' streams and `MermaidDiagram.render`.
    public static var parses: Int { counters.withLock { $0.parses } }

    /// `MermaidDiagram.renderSync` calls made on the main thread (a debug build warns of each).
    public static var mainThreadBlockingCalls: Int { counters.withLock { $0.mainThreadBlockingCalls } }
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
        // A date that is not a finite time (a NaN interval) is no clock: Android's milliseconds cannot be one.
        let local = date.flatMap { d -> Double? in
            let ms = (d.timeIntervalSince1970 * 1000).rounded(.down)
            guard ms.isFinite else { return nil }
            return ms + Double(timeZone.secondsFromGMT(for: d)) * 1000
        }
        if local == now { return self }
        return MermaidLayoutTarget(widthClass, adaptive, minimumTextSize, transcript, now: local)
    }

    /// This target with the host's clock at `milliseconds` since 1970-01-01 UTC, read in `timeZone`, as
    /// ``withClock(_:timeZone:)`` reads a `Date`, and as Android's `withClock(epochMillis, zone)` reads
    /// its milliseconds: ``MermaidOptions/now`` holds them.
    package func withClock(milliseconds: Int?, timeZone: TimeZone = .current) -> MermaidLayoutTarget {
        let local = milliseconds.map { ms -> Double in
            // Zones change offset on whole seconds, so a date a fraction of a millisecond off has the same one.
            Double(ms) + Double(timeZone.secondsFromGMT(for: Date(timeIntervalSince1970: Double(ms) / 1000))) * 1000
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
        return "MermaidLayoutTarget(\(base), now=\(Self.wholeMilliseconds(now)))"
    }

    /// `ms` as a whole number, as Kotlin's `Double.toLong()` writes it: saturated at the ends, 0 for
    /// NaN, never a trap.
    static func wholeMilliseconds(_ ms: Double) -> Int64 {
        if ms.isNaN { return 0 }
        if ms >= 9_223_372_036_854_775_807.0 { return Int64.max }
        if ms <= -9_223_372_036_854_775_808.0 { return Int64.min }
        return Int64(ms)  // parity: checked above, in range and not NaN, as Kotlin's toLong() saturates
    }

    /// No width to fit: the layout the source asks for.
    package static let asAuthored = MermaidLayoutTarget(.unbounded, false, 0.0)

    /// For a view `width` points wide (infinite when it can grow sideways), laid out per
    /// `adaptation`, readable when body text is at least `minimumTextSize` (``MermaidZoom/minTextSize``).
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
    /// The content its ``MermaidStream`` shows: one per stream object, so another's last good diagram is never kept.
    var lineage: Int = 0

    /// The text that will be drawn: all of it once complete, otherwise the text up to the last
    /// complete statement.
    package var source: String { core.source }

    /// False while the source is still streaming in.
    package var isComplete: Bool { core.isComplete }

    package var description: String { "MermaidRequest(#\(sequence), \(source.utf16.count) chars, isComplete=\(isComplete))" }
}

/// The streaming rules for one diagram (native architecture doc, section 7), over the core's
/// `StreamingSession`: redraw only when a statement completes, hold errors and the direction until
/// the source is complete. One stream is one piece of content: a view starts a new stream when it is
/// given a new content id, or a source that does not continue the last, so a diagram from one stream is
/// never kept behind another's error (`MermaidRendering.next`).
///
/// ``update(_:isComplete:)`` parses, so views call it off the main thread (inside their render), one
/// call at a time. Complete sources' parses are cached by source, process-wide, so a source seen before
/// costs no parse; a streamed prefix's parse is kept by its stream alone (the newest two), so a long
/// streamed reply never pushes the list's rows out of that cache, and its final text is parsed once.
/// Internal tier (`package`): for merfolk's own modules and tests; it changes without notice.
package final class MermaidStream: @unchecked Sendable {
    // @unchecked: every field below is read and written under `lock`, but `newest`, which has a lock
    // of its own so that reading ``current`` never waits for a parse.
    /// Held by every update; the main thread only ever tries it (`take`).
    private let lock = NSLock()
    private let parses: StreamParses
    private let session: StreamingSession
    private var sequence = 0
    private var lastComplete = true
    private var stream = 0
    private let newest = OSAllocatedUnfairLock<MermaidRequest?>(initialState: nil)

    /// Stream numbers and contents, process-wide, so no two views share one.
    private static let streams = OSAllocatedUnfairLock(initialState: 0)
    private static let lineages = OSAllocatedUnfairLock(initialState: 0)

    /// This stream's content, process-wide.
    let lineage: Int

    /// The newest request, or nil before the first. Never waits for an update in progress.
    package var current: MermaidRequest? { newest.withLock { $0 } }

    /// Parses this stream did not have itself (run, or answered by the shared cache), for tests.
    var parsesRun: Int {
        lock.lock()
        defer { lock.unlock() }
        return parses.misses
    }

    package convenience init() {
        self.init(shared: RenderPipeline.parses)
    }

    /// `shared`: the cache complete sources' parses are looked up and kept in, the process's own but in
    /// tests (``RenderCaches``).
    init(shared: ParseCache) {
        let box = StreamParses(shared: shared)
        parses = box
        session = StreamingSession(merfolk: RenderPipeline.merfolk, parse: { source in box.parse(source) })
        lineage = Self.lineages.withLock { n in
            n += 1
            return n
        }
    }

    /// The request for `source`, or nil when what is on screen is still right (nothing to do).
    package func update(_ source: String, isComplete: Bool) -> MermaidRequest? {
        if case .render(let request) = update(source, isComplete: isComplete, control: nil, afterComplete: false) { return request }
        return nil
    }

    /// One step of ``update(_:isComplete:)``, for views.
    enum Step: Sendable {
        case unchanged
        case render(MermaidRequest)
        /// The control stopped the parse: nothing to show from it.
        case stopped
    }

    /// As the public ``update(_:isComplete:)``, charging `control` for the parse. `afterComplete`: an
    /// update the caller skipped (a newer one came first) was complete, so this one starts a new
    /// stream. A parse the control stopped (cancelled, by the backstop, or over the budget while
    /// streaming) leaves the session as new: the next update parses everything again.
    ///
    /// `cancelled`, read once the update holds the stream: true when its render was cancelled before
    /// it got there, and so does nothing (`.stopped`). The render pool runs two renders at once, so a
    /// cancelled render's update can reach the stream after the update of the render that replaced
    /// it: it must not put its older source back in the session, nor its request in ``current``.
    func update(_ source: String, isComplete: Bool, control: Control?, afterComplete: Bool, cancelled: () -> Bool = { false }) -> Step {
        lock.lock()
        defer { lock.unlock() }
        if cancelled() { return .stopped }
        return updateLocked(source, isComplete: isComplete, control: control, afterComplete: afterComplete)
    }

    /// The complete `source` with its `parsed` result, which the caller has (from the parse cache): on
    /// the main thread, with no parse and no wait. Nil, and nothing done, when an update is in progress
    /// (a cancelled render's parse may still hold the stream): the render takes it instead.
    func take(_ source: String, parsed: ParseResult, afterComplete: Bool) -> Step? {
        guard lock.try() else { return nil }
        defer { lock.unlock() }
        parses.remember(source, parsed)
        return updateLocked(source, isComplete: true, control: nil, afterComplete: afterComplete)
    }

    private func updateLocked(_ source: String, isComplete: Bool, control: Control?, afterComplete: Bool) -> Step {
        if afterComplete && !lastComplete {
            session.reset()
            lastComplete = true
        }
        // As the core's session: the update after a complete one starts a new stream. The planner's
        // prior decision is only ever one this stream made.
        if lastComplete {
            stream = Self.streams.withLock { n in
                n += 1
                return n
            }
        }
        lastComplete = isComplete
        parses.control = control
        parses.parsingComplete = isComplete
        let step = session.update(source, isComplete: isComplete)
        parses.control = nil
        if let stopped = control?.stopReason, stopped == .cancelled || !isComplete {
            session.reset()
            lastComplete = true
            return .stopped
        }
        guard case .render(let request) = step else { return .unchanged }
        sequence += 1
        let next = MermaidRequest(core: request, sequence: sequence, stream: stream, lineage: lineage)
        newest.withLock { $0 = next }
        return .render(next)
    }

    /// The session's parses (under the owning stream's lock): the render's control while it parses,
    /// and this stream's newest parses, looked at first. Only complete sources' parses go in the
    /// process-wide cache.
    private final class StreamParses: @unchecked Sendable {
        // @unchecked: only read and written under the owning stream's lock.
        /// Where complete sources' parses are shared.
        let shared: ParseCache
        var control: Control?
        var parsingComplete = false
        private var recent: [(source: SourceKey, result: ParseResult)] = []
        private(set) var misses = 0
        /// Parses a stream keeps: an update's streamed text and its cut.
        static let kept = 2

        init(shared: ParseCache) {
            self.shared = shared
        }

        func parse(_ source: String) -> ParseResult {
            let key = SourceKey(source: source)
            if let mine = recent.first(where: { $0.source == key })?.result {
                if parsingComplete { RenderPipeline.share(source, mine, in: shared) }
                return mine
            }
            misses += 1
            let result = RenderPipeline.parse(source, control, share: parsingComplete, in: shared)
            if control?.stopReason == nil { remember(source, result) }
            return result
        }

        func remember(_ source: String, _ result: ParseResult) {
            let key = SourceKey(source: source)
            recent.removeAll { $0.source == key }
            if recent.count >= Self.kept { recent.removeFirst() }
            recent.append((key, result))
        }
    }
}

/// How much one render of a view may do: the parse of what changed, then measure, layout and scene.
/// The work budget alone decides whether a diagram fails (`MF3004`, as `Merfolk.validate` says, the same
/// on every device): the host's ``MermaidConfiguration/workBudget``, by default
/// ``Control/defaultWorkBudget``. The clock only reports (docs/design/2026-12-01-render-limits.md): a
/// view whose render has not come back after ``drawingAfterMilliseconds`` says it is still drawing
/// (``MermaidRenderLoop/isDrawing``), and after `backstopNanos` of the render thread's CPU time a
/// backstop stops work the budget did not see, a bug, with `MF3014`, whatever the budget, with none too.
/// `cpuClock` is the thread's CPU time (``ThreadCPUTime``) but in tests. Mirrors merfolk-android's
/// `RenderLimits`.
struct RenderLimits: Sendable {
    let workBudget: Int
    let backstopNanos: UInt64
    let cpuClock: @Sendable () -> UInt64

    init(workBudget: Int, backstopNanos: UInt64 = RenderLimits.backstopSeconds * 1_000_000_000, cpuClock: @escaping @Sendable () -> UInt64 = ThreadCPUTime.now) {
        self.workBudget = workBudget
        self.backstopNanos = backstopNanos
        self.cpuClock = cpuClock
    }

    /// A render the view asked for and that has not come back after this long, waits included: the view says it is still drawing.
    static let drawingAfterMilliseconds: UInt64 = 1_000

    /// The backstop: a render stops after this much of its thread's CPU time (`MF3014`).
    static let backstopSeconds: UInt64 = 30

    /// The backstop's clock is read at one check of the render's ``Control`` in this many.
    static let cpuCheckInterval = 64

    /// ``MermaidConfiguration/workBudget`` as it is now (no limit when nil), and the backstop.
    static var standard: RenderLimits {
        RenderLimits(workBudget: MermaidConfiguration.workBudget ?? Control.unlimited)
    }
}

/// The render thread's CPU time, in nanoseconds (`clock_gettime_nsec_np(CLOCK_THREAD_CPUTIME_ID)`), 0
/// where it cannot be read (the backstop then never stops a render). Reading it is a kernel call, so a
/// render reads it at one check in ``RenderLimits/cpuCheckInterval`` (`RenderClockTests` logs what a
/// read costs). Mirrors merfolk-android's `ThreadCpuTime`.
enum ThreadCPUTime {
    @Sendable static func now() -> UInt64 { clock_gettime_nsec_np(CLOCK_THREAD_CPUTIME_ID) }
}

/// Where the views report a render the backstop stopped, as a bug: the unified log (subsystem
/// `com.makeramen.merfolk`, category `render`), but in tests. Mirrors merfolk-android's `RenderLog`.
enum RenderLog {
    private static let log = Logger(subsystem: "com.makeramen.merfolk", category: "render")

    /// Tests read the lines here instead.
    static let sink = OSAllocatedUnfairLock<@Sendable (String) -> Void>(initialState: { line in log.warning("\(line, privacy: .public)") })

    /// A render of `source` the backstop stopped after `seconds` of CPU time: work the budget did not see.
    static func backstop(_ source: String, seconds: UInt64) {
        // FNV-1a over the UTF-16 code units, as on Android.
        var hash: UInt64 = 0xcbf2_9ce4_8422_2325
        for unit in source.utf16 { hash = (hash ^ UInt64(unit)) &* 0x100_0000_01b3 }
        let line =
            "MF3014: a render was stopped after \(seconds) seconds of CPU time, work its budget did not count. This is a bug in "
            + "merfolk: please report it with the diagram's source (\(source.utf16.count) UTF-16 units, FNV-1a \(String(hash, radix: 16)))."
        let write = sink.withLock { $0 }
        write(line)
    }
}

/// One render's ``Control``: cancelled by ``cancel()`` (the calling task's cancellation) or by its
/// `isCancelled` check, or by the backstop once its work has taken ``RenderLimits/backstopNanos`` of CPU
/// time, which sets ``backstopped``. Only time inside a phase counts (``begin()`` to ``end()``: the
/// parse, then the layout, each on one lane of the render queue, whose thread's CPU time is read): the
/// hop back to the main thread between them, and the wait behind other views' renders, do not. A check
/// outside any phase starts one that runs to the end. The clock is read at one check in
/// ``RenderLimits/cpuCheckInterval``.
final class RenderControl: Sendable {
    private struct Flags {
        var cancelled = false
        var backstopped = false
        /// The checks so far.
        var checks = 0
        /// CPU time spent in the phases that have ended, in nanoseconds.
        var spent: UInt64 = 0
        /// The phase's thread's CPU time when the phase in progress began; nil between phases.
        var phaseStart: UInt64?
    }

    private let flags = OSAllocatedUnfairLock(initialState: Flags())
    let limits: RenderLimits
    let control: Control

    /// `isCancelled`, when given, is read at each of the core's checks, on the thread doing the work
    /// (`{ Task.isCancelled }` for a render on its caller's thread, inside a task).
    init(_ limits: RenderLimits = .standard, isCancelled: (@Sendable () -> Bool)? = nil) {
        self.limits = limits
        let flags = self.flags
        let backstop = limits.backstopNanos
        let clock = limits.cpuClock
        control = Control(workBudget: limits.workBudget) {
            if isCancelled?() == true { flags.withLock { $0.cancelled = true } }
            let reads = flags.withLock { f -> Bool in
                f.checks += 1
                return f.checks % RenderLimits.cpuCheckInterval == 0
            }
            let now: UInt64? = reads ? clock() : nil
            return flags.withLock { f in
                if f.cancelled { return true }
                guard let now else { return false }
                let start = f.phaseStart ?? now
                if f.phaseStart == nil { f.phaseStart = now }
                let worked = f.spent &+ (now >= start ? now - start : 0)
                if worked >= backstop {
                    f.backstopped = true
                    return true
                }
                return false
            }
        }
    }

    /// A phase begins, on the lane it runs on.
    func begin() {
        let now = limits.cpuClock()
        flags.withLock { $0.phaseStart = now }
    }

    /// The phase ends, on the lane it ran on: its CPU time is added to what the render has spent.
    func end() {
        let now = limits.cpuClock()
        flags.withLock { f in
            guard let start = f.phaseStart else { return }
            f.phaseStart = nil
            f.spent &+= now >= start ? now - start : 0
        }
    }

    /// Stops the render at its next check: the host cancelled it.
    func cancel() {
        flags.withLock { $0.cancelled = true }
    }

    /// True when the backstop, not the host, stopped the render.
    var backstopped: Bool { flags.withLock { $0.backstopped && !$0.cancelled } }

    /// True once the host cancelled the render.
    var isCancelled: Bool { flags.withLock { $0.cancelled } }

    /// `MF3014` for a render of `source` the backstop stopped, never cached and tried again on the next
    /// attach or restart; reported as a bug (``RenderLog``).
    func backstopDiagnostic(_ source: String) -> Diagnostic {
        let seconds = limits.backstopNanos / 1_000_000_000
        RenderLog.backstop(source, seconds: seconds)
        return Diagnostic(
            code: .tookTooLong, severity: .error,
            message: "This diagram took too long to draw on this device: it was stopped after \(seconds) seconds of work",
            range: SourceRange(start: 0, end: 0, startLine: 1, startColumn: 1, endLine: 1, endColumn: 1)
        )
    }
}

/// Where every view and headless render runs: a pool of ``laneCount`` lanes, serial dispatch queues of
/// merfolk's own (so long synchronous work never holds a thread of Swift's shared cooperative pool),
/// fed first come, first served from one waiting list, ahead of ``MermaidPrefetch``'s, which use at most
/// one lane (``RenderPriority``). Two lanes, so that one slow render (a huge or hostile diagram, which
/// may run until its budget or the backstop) never holds up every other diagram in the app; not more, since a render
/// is CPU work on a phone with few fast cores, and the main thread needs one. Android renders on
/// `Dispatchers.Default`, as many at once as it has cores.
enum RenderQueue {
    /// Renders that may run at once.
    static let laneCount = 2

    /// The pool the views and `MermaidDiagram.render` share.
    static let pool = RenderPool(lanes: laneCount, label: "com.makeramen.merfolk.render")

    /// `work` on a lane of `pool`, in its turn. Cancelling the calling task cancels `rc`, so the work
    /// stops at its next check; the result still comes back (callers check for cancellation).
    static func run<T: Sendable>(_ rc: RenderControl, pool: RenderPool = RenderQueue.pool, _ work: @escaping @Sendable () -> T) async -> T {
        await withTaskCancellationHandler {
            await withCheckedContinuation { (continuation: CheckedContinuation<T, Never>) in
                pool.async {
                    // Only the time the work takes counts toward the backstop, not the wait for a lane.
                    rc.begin()
                    let result = work()
                    rc.end()
                    continuation.resume(returning: result)
                }
            }
        } onCancel: {
            rc.cancel()
        }
    }

    /// `work` on a lane of `pool`, in its turn, or nil once the calling task is cancelled: at once,
    /// without waiting for a lane (a render queued behind other views' is not waited for), and the
    /// work, if it has started, stops at its next check. Work whose turn comes after the cancellation
    /// is skipped.
    static func runUnlessCancelled<T: Sendable>(_ rc: RenderControl, pool: RenderPool = RenderQueue.pool, _ work: @escaping @Sendable () -> T) async -> T? {
        let pending = OSAllocatedUnfairLock<CheckedContinuation<T?, Never>?>(initialState: nil)
        return await withTaskCancellationHandler {
            await withCheckedContinuation { (continuation: CheckedContinuation<T?, Never>) in
                pending.withLock { $0 = continuation }
                // Cancelled before the continuation was stored: the handler found nothing to resume.
                if rc.isCancelled { claim(pending)?.resume(returning: nil) }
                pool.async {
                    var result: T?
                    if !rc.isCancelled {
                        rc.begin()
                        result = work()
                        rc.end()
                    }
                    claim(pending)?.resume(returning: result)
                }
            }
        } onCancel: {
            rc.cancel()
            claim(pending)?.resume(returning: nil)
        }
    }

    /// The continuation in `pending`, taken so that only one caller resumes it.
    private static func claim<T>(_ pending: OSAllocatedUnfairLock<CheckedContinuation<T?, Never>?>) -> CheckedContinuation<T?, Never>? {
        pending.withLock { slot in
            let continuation = slot
            slot = nil
            return continuation
        }
    }
}

/// Which waiting list of a ``RenderPool`` a piece of work joins (list defaults design, section 3).
enum RenderPriority: Sendable {
    /// The views' renders and `MermaidDiagram.render`: in the order given, on any free lane.
    case visible
    /// ``MermaidPrefetch``: only when no visible work waits, in the order given, on at most one lane
    /// at a time, so the other lane is always there for the rows on screen.
    case prefetch
}

/// A fixed number of lanes, each a serial dispatch queue, fed in order from two waiting lists: visible
/// work starts in the order it was given, as soon as a lane is free; a prefetch starts in its order only
/// when no visible work waits and no other prefetch runs. At most one piece of work runs on each lane.
/// No thread ever waits for a lane: work that has to wait is a closure in a list.
final class RenderPool: Sendable {
    private struct State {
        /// Visible work given and not started yet, oldest first.
        var waiting: [@Sendable () -> Void] = []
        /// Prefetches given and not started yet, oldest first.
        var prefetches: [@Sendable () -> Void] = []
        /// The lanes running nothing.
        var idle: [Int]
        /// Work running now, and the most ever at once (for tests).
        var running = 0
        var mostAtOnce = 0
        /// Prefetches running now (at most one), and the most ever at once (for tests).
        var prefetching = 0
        var mostPrefetchesAtOnce = 0
    }

    let lanes: [DispatchQueue]
    private let state: OSAllocatedUnfairLock<State>

    init(lanes count: Int, label: String) {
        precondition(count > 0, "a pool needs a lane")
        lanes = (0..<count).map { DispatchQueue(label: "\(label).\($0)", qos: .userInitiated) }
        state = OSAllocatedUnfairLock(initialState: State(idle: Array((0..<count).reversed())))
    }

    var laneCount: Int { lanes.count }

    /// Visible work given and not started yet. For tests.
    var waitingCount: Int { state.withLock { $0.waiting.count } }

    /// Prefetches given and not started yet. For tests.
    var waitingPrefetches: Int { state.withLock { $0.prefetches.count } }

    /// The most pieces of work that have run at once. For tests.
    var mostAtOnce: Int { state.withLock { $0.mostAtOnce } }

    /// The most prefetches that have run at once (one). For tests.
    var mostPrefetchesAtOnce: Int { state.withLock { $0.mostPrefetchesAtOnce } }

    /// Runs `work` on a lane: visible work once the visible work given before it has started and a lane
    /// is free; a prefetch once the work given before it has started, no visible work waits and no other
    /// prefetch runs.
    func async(priority: RenderPriority = .visible, _ work: @escaping @Sendable () -> Void) {
        let lane = state.withLock { s -> Int? in
            switch priority {
            case .visible:
                s.waiting.append(work)
            case .prefetch:
                s.prefetches.append(work)
                // The running prefetch's lane takes it when that one ends.
                if s.prefetching > 0 { return nil }
            }
            return s.idle.popLast()
        }
        if let lane { lanes[lane].async { self.drain(lane) } }
    }

    /// Runs the waiting work on `lane`, visible work first, until there is none it may take; then the
    /// lane is idle.
    private func drain(_ lane: Int) {
        while let (work, prefetch) = next(lane) {
            work()
            state.withLock { s in
                s.running -= 1
                if prefetch { s.prefetching -= 1 }
            }
        }
    }

    private func next(_ lane: Int) -> (work: @Sendable () -> Void, prefetch: Bool)? {
        state.withLock { s in
            if !s.waiting.isEmpty {
                s.running += 1
                s.mostAtOnce = max(s.mostAtOnce, s.running)
                return (s.waiting.removeFirst(), false)
            }
            if !s.prefetches.isEmpty && s.prefetching == 0 {
                s.running += 1
                s.prefetching += 1
                s.mostAtOnce = max(s.mostAtOnce, s.running)
                s.mostPrefetchesAtOnce = max(s.mostPrefetchesAtOnce, s.prefetching)
                return (s.prefetches.removeFirst(), true)
            }
            s.idle.append(lane)
            return nil
        }
    }
}

/// One render's layout inputs. Equal keys give the same scene, so this is also the scene cache key.
/// The source compares by UTF-16 code units, as Kotlin compares strings: two canonically equivalent
/// sources can still hold different ids. The planner's inputs are as it reads them: `priorFlipped`
/// only for a diagram that adapts and may turn (`FlipPolicy.canFlip`), `hold` (a flip held while
/// streaming) only with it, and the target's clock only for a Gantt chart, so renders that cannot
/// differ share a key.
struct RenderKey: Hashable, Sendable {
    let source: String
    let direction: FlowDirection?
    let fingerprint: String
    let fontSize: Double
    var target: MermaidLayoutTarget = .asAuthored
    var priorFlipped = false
    var hold = false
    /// What the scene takes from the source's styling (the style's `sourceStyles` and `minFontSize`).
    var sources: SourceFilter = .all

    static func == (lhs: RenderKey, rhs: RenderKey) -> Bool {
        lhs.fontSize == rhs.fontSize && lhs.direction == rhs.direction && lhs.fingerprint.utf16.elementsEqual(rhs.fingerprint.utf16)
            && lhs.target == rhs.target && lhs.priorFlipped == rhs.priorFlipped && lhs.hold == rhs.hold && lhs.sources == rhs.sources
            && lhs.source.utf16.elementsEqual(rhs.source.utf16)
    }

    func hash(into hasher: inout Hasher) {
        hasher.combine(fontSize)
        hasher.combine(sources)
        hasher.combine(direction)
        hasher.combine(target)
        hasher.combine(priorFlipped)
        hasher.combine(hold)
        hasher.combine(source.utf16.count)
        for unit in source.utf16 { hasher.combine(unit) }
        for unit in fingerprint.utf16 { hasher.combine(unit) }
    }
}

/// A source as a cache key, compared by UTF-16 code units as Kotlin compares strings.
struct SourceKey: Hashable, Sendable {
    let source: String

    static func == (lhs: SourceKey, rhs: SourceKey) -> Bool { lhs.source.utf16.elementsEqual(rhs.source.utf16) }

    func hash(into hasher: inout Hasher) {
        hasher.combine(source.utf16.count)
        for unit in source.utf16 { hasher.combine(unit) }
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

    /// New limits for the streams and renders that start from now on; the caches' parses and scenes were
    /// made under the old ones.
    static func configure(_ limits: Limits) {
        shared.withLock { $0 = Merfolk(limits: limits) }
        clearCaches()
    }

    /// Process-wide scene cache (section 9), by count and by weight. Failed, cancelled and stopped
    /// renders are never cached.
    static let cache = SceneCache(capacity: 64)

    /// Process-wide parse cache of complete sources: a list row scrolled back parses once. Streamed
    /// prefixes stay with their stream (``MermaidStream``), so one long reply cannot evict every row.
    static let parses = ParseCache(capacity: 64, maxUnits: ParseCache.maxUnits)

    /// The lenient parse of `source`, from the cache or charged to `control`. Kept in the cache when
    /// `share` (a complete source) and `control` did not cut it short, or cut it short at its work
    /// budget: that failure is the source's, remembered with the budget, so the same source under the
    /// same budget is not parsed again (a cell scrolled back).
    static func parse(_ source: String, _ control: Control?, share: Bool = true, in cache: ParseCache = parses) -> ParseResult {
        let key = SourceKey(source: source)
        let budget = control?.workBudget ?? Control.unlimited
        if let hit = cache.get(key, budget: budget) { return hit }
        MermaidDebug.counters.withLock { $0.parses += 1 }
        let result = merfolk.parse(source, control: control)
        if share {
            switch control?.stopReason {
            case nil: cache[key] = result
            case .workBudget: cache.set(key, result, stoppedAt: budget)
            case .cancelled: break
            }
        }
        return result
    }

    /// Keeps a complete `source`'s `result`, parsed earlier by its stream, in the process-wide cache.
    static func share(_ source: String, _ result: ParseResult, in cache: ParseCache = parses) {
        let key = SourceKey(source: source)
        if !cache.contains(key) { cache[key] = result }
    }

    /// `source`'s parse when it is cached, whole or stopped at `budget`: a stream can take it on the
    /// main thread with no parse (`MermaidStream.take`).
    static func cachedParse(_ source: String, budget: Int = RenderLimits.standard.workBudget, in cache: ParseCache = parses) -> ParseResult? {
        cache.get(SourceKey(source: source), budget: budget)
    }

    /// True when `source`'s whole parse is cached.
    static func hasParse(_ source: String) -> Bool { parses.contains(SourceKey(source: source)) }

    /// Empties both caches (a memory warning, ``MermaidConfiguration/clearCache()``, new limits).
    static func clearCaches() {
        cache.removeAll()
        parses.removeAll()
    }

    /// The answer when no layout is needed: nothing to draw, an error, a failure over `budget` seen
    /// before, or a cached scene. Nil otherwise. `cache` is the shared one except in tests, which pass
    /// their own so that tests running in parallel cannot evict or clear what another test checks.
    /// `stream` and `lineage` are the request's, which the diagram keeps.
    static func quick(
        _ request: StreamRequest, _ key: RenderKey, cache: SceneCache = cache, stream: Int = 0, lineage: Int = 0,
        budget: Int = RenderLimits.standard.workBudget
    ) -> RenderResult? {
        // The core's rule, which Merfolk.validate shares, so the two never disagree.
        switch request.drawStep {
        case .placeholder: return .empty(.zero)
        case .fail: return .failed(request.diagnostics)
        case .layOut: break
        }
        if let failed = cache.failure(key, budget: budget) { return .failed(request.diagnostics + failed) }
        guard let hit = cache.entry(key) else { return nil }
        MermaidDebug.counters.withLock { $0.cacheHits += 1 }
        return .ready(diagram(hit.scene, request, stream, lineage, hit.prepared))
    }

    static func render(
        _ request: StreamRequest, _ key: RenderKey, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, cache: SceneCache = cache,
        stream: Int = 0, lineage: Int = 0
    ) -> RenderResult {
        if let known = quick(request, key, cache: cache, stream: stream, lineage: lineage, budget: control.workBudget) { return known }
        guard let model = request.model else { return .empty(.zero) }
        let started = DispatchTime.now().uptimeNanoseconds
        MermaidDebug.counters.withLock { $0.sceneBuilds += 1 }
        let prior: AdaptationDecision? = key.priorFlipped ? .flippedDecision : nil
        let result = merfolk.scene(
            model, measurer, theme, control: control, viewport: key.target.viewport(streaming: key.hold), policy: key.target.policy, prior: prior,
            now: key.target.now
        )
        guard let scene = result.scene else {
            // Stopped by the host (or the backstop): the view keeps what it shows. Over the work budget
            // (MermaidConfiguration.workBudget) is a failure, MF3004 among the diagnostics, and the
            // source's: kept with the budget, so the same render is not tried again.
            if control.stopReason == .cancelled {
                MermaidDebug.counters.withLock { $0.cancelledRenders += 1 }
                return .cancelled
            }
            if control.stopReason == .workBudget {
                MermaidDebug.counters.withLock { $0.stopped += 1 }
                cache.putFailure(key, result.diagnostics, budget: control.workBudget)
            }
            return .failed(request.diagnostics + result.diagnostics)
        }
        // Paths and lines for the renderer, here off the main thread, kept with the scene.
        let prepared = (measurer as? CoreTextMeasurer).map { PreparedScene(scene, measurer: $0) }
        let elapsed = DispatchTime.now().uptimeNanoseconds - started
        MermaidDebug.counters.withLock { $0.lastRenderNanos = elapsed }
        cache.put(key, scene, prepared: prepared)
        return .ready(diagram(scene, request, stream, lineage, prepared))
    }

    private static func diagram(_ scene: Scene, _ request: StreamRequest, _ stream: Int, _ lineage: Int, _ prepared: PreparedScene?) -> MermaidDiagram {
        MermaidDiagram(
            scene, request.diagnostics.filter { $0.severity != .error }, isPartial: !request.isComplete, stream: stream, lineage: lineage,
            drawing: DiagramDrawing(prepared: prepared), type: request.model?.diagramType ?? DiagramType("diagram")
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

}

/// The parse and scene caches a view renders with: the process's own (``shared``), or in a test a pair
/// of its own, which the other suites, rendering meanwhile, can neither evict nor clear.
struct RenderCaches: Sendable {
    let parses: ParseCache
    let scenes: SceneCache

    /// The process-wide caches every view shares.
    static let shared = RenderCaches(parses: RenderPipeline.parses, scenes: RenderPipeline.cache)
}

/// A small thread-safe LRU, by count and by weight: at most `capacity` scenes and `maxWeight` units of
/// `weight(_:)` in all. A scene heavier than `maxWeight` on its own is not kept. Each scene keeps the
/// renderer's paths and lines for it (``PreparedScene``), made off the main thread with the scene.
///
/// Why a weight (performance note, docs/research/2026-11-22-performance.md): scenes range from a few
/// kilobytes to about 6.7 MB here (a sequence diagram of 3,400 messages at the 50,000-character limit,
/// 40,800 units), so 64 by count alone could hold 400 MB. A unit is 160 to 250 bytes in Swift and 100
/// to 130 on the JVM; the default cap keeps the cache near 20 MB here.
final class SceneCache: Sendable {
    struct Entry: Sendable {
        let scene: Scene
        let prepared: PreparedScene?
        let weight: Int
    }

    /// A render over its work budget: its `diagnostics` (with `MF3004`), for that `budget` only.
    private struct Failure {
        let diagnostics: [Diagnostic]
        let budget: Int
    }

    private struct Storage {
        var map: [RenderKey: Entry] = [:]
        /// Least recently used first.
        var order: [RenderKey] = []
        var total = 0
        var capacity: Int
        /// Renders that ran out of their work budget, by key: at most `capacity`, least recently used first.
        var failures: [RenderKey: Failure] = [:]
        var failureOrder: [RenderKey] = []

        /// Drops the least recently used scenes until both bounds hold, and failures past `capacity`.
        mutating func trim(_ maxWeight: Int) {
            while order.count > capacity || total > maxWeight, !order.isEmpty {
                let eldest = order.removeFirst()
                if let old = map.removeValue(forKey: eldest) { total -= old.weight }
            }
            while failureOrder.count > capacity, !failureOrder.isEmpty {
                failures.removeValue(forKey: failureOrder.removeFirst())
            }
        }

        mutating func removeFailure(_ key: RenderKey) {
            if failures.removeValue(forKey: key) != nil, let i = failureOrder.firstIndex(of: key) { failureOrder.remove(at: i) }
        }
    }

    /// About 20 MB of scenes in Swift, 12 MB on the JVM.
    static let maxWeight = 100_000

    /// Text code units per weight unit: the string, its glyphs and its lines.
    static let textUnitsPerWeight = 16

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

    /// A scene's weight: its draw ops (each group, path command and text line counts), its text (one
    /// per ``textUnitsPerWeight`` code units) and elements.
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
                case .text(let t): n += t.lines.count + t.text.utf16.count / textUnitsPerWeight
                default: break
                }
            }
        }
        return n
    }

    /// The entry for `key`, now the most recently used.
    func entry(_ key: RenderKey) -> Entry? {
        storage.withLock { s in
            guard let hit = s.map[key] else { return nil }
            if let i = s.order.firstIndex(of: key) { s.order.remove(at: i) }
            s.order.append(key)
            return hit
        }
    }

    /// Keeps `scene` (and its preparation) for `key`, evicting the least recently used past the caps.
    func put(_ key: RenderKey, _ scene: Scene, prepared: PreparedScene?) {
        let added = SceneCache.weight(scene)
        let maxWeight = self.maxWeight
        storage.withLock { s in
            if let i = s.order.firstIndex(of: key) { s.order.remove(at: i) }
            if let old = s.map.removeValue(forKey: key) { s.total -= old.weight }
            s.removeFailure(key)
            guard added <= maxWeight else { return }
            s.map[key] = Entry(scene: scene, prepared: prepared, weight: added)
            s.total += added
            s.order.append(key)
            s.trim(maxWeight)
        }
    }

    /// The diagnostics of `key`'s render over the work budget `budget`, when one was kept; nil otherwise.
    func failure(_ key: RenderKey, budget: Int) -> [Diagnostic]? {
        storage.withLock { s in
            guard let failure = s.failures[key], failure.budget == budget else { return nil }
            if let i = s.failureOrder.firstIndex(of: key) { s.failureOrder.remove(at: i) }
            s.failureOrder.append(key)
            return failure.diagnostics
        }
    }

    /// Keeps `key`'s render over the work budget `budget`, with its `diagnostics`: the same render stops there again.
    func putFailure(_ key: RenderKey, _ diagnostics: [Diagnostic], budget: Int) {
        let maxWeight = self.maxWeight
        storage.withLock { s in
            s.removeFailure(key)
            s.failures[key] = Failure(diagnostics: diagnostics, budget: budget)
            s.failureOrder.append(key)
            s.trim(maxWeight)
        }
    }

    subscript(key: RenderKey) -> Scene? {
        get { entry(key)?.scene }
        set {
            if let newValue {
                put(key, newValue, prepared: nil)
            } else {
                storage.withLock { s in
                    if let i = s.order.firstIndex(of: key) { s.order.remove(at: i) }
                    if let old = s.map.removeValue(forKey: key) { s.total -= old.weight }
                }
            }
        }
    }

    func removeAll() {
        storage.withLock { s in
            s.map.removeAll()
            s.order.removeAll()
            s.total = 0
            s.failures.removeAll()
            s.failureOrder.removeAll()
        }
    }
}

/// A small thread-safe LRU of lenient parses by source, at most `capacity` of them and `maxUnits`
/// source code units in all (a parse's size follows its source's), and beside it an LRU of the same
/// bounds of parses a work budget stopped, each kept with that budget and given only for it. A
/// stopped parse holds no model, only its `MF3004`: a negative entry, which the whole parses of
/// ordinary diagrams never push out (a list row scrolled back after many others fails at once, with
/// no parse) and which never pushes them out.
final class ParseCache: Sendable {
    /// Least recently used first, by count and by source code units.
    private struct LRU<Value: Sendable>: Sendable {
        var map: [SourceKey: (value: Value, units: Int)] = [:]
        var order: [SourceKey] = []
        var total = 0

        /// `key`'s value, now the most recently used.
        mutating func get(_ key: SourceKey) -> Value? {
            guard let hit = map[key] else { return nil }
            if let i = order.firstIndex(of: key) { order.remove(at: i) }
            order.append(key)
            return hit.value
        }

        mutating func remove(_ key: SourceKey) {
            if let i = order.firstIndex(of: key) { order.remove(at: i) }
            if let old = map.removeValue(forKey: key) { total -= old.units }
        }

        /// Keeps `value` for `key`, dropping the least recently used until both bounds hold.
        mutating func put(_ key: SourceKey, _ value: Value, units: Int, capacity: Int, maxUnits: Int) {
            remove(key)
            map[key] = (value, units)
            total += units
            order.append(key)
            while order.count > capacity || total > maxUnits, !order.isEmpty {
                let eldest = order.removeFirst()
                if let old = map.removeValue(forKey: eldest) { total -= old.units }
            }
        }

        mutating func removeAll() {
            map.removeAll()
            order.removeAll()
            total = 0
        }
    }

    private struct Storage {
        /// Whole parses.
        var whole = LRU<ParseResult>()
        /// Parses a work budget stopped, each with that budget.
        var stopped = LRU<(result: ParseResult, budget: Int)>()
    }

    /// Twice the core's longest source (50,000 code units).
    static let maxUnits = 100_000

    private let capacity: Int
    private let maxUnits: Int
    private let storage = OSAllocatedUnfairLock(initialState: Storage())

    init(capacity: Int, maxUnits: Int) {
        self.capacity = capacity
        self.maxUnits = maxUnits
    }

    // A source longer than the cache holds is never looked up: hashing it would read all of it (on
    // the main thread, for a view's cached first frame), where the core rejects it reading no more
    // than its limit.

    /// True when `key`'s whole parse is kept.
    func contains(_ key: SourceKey) -> Bool {
        guard Self.fits(key.source, maxUnits) else { return false }
        return storage.withLock { $0.whole.map[key] != nil }
    }

    /// `key`'s whole parse, or the one a work budget of `budget` stopped; nil otherwise.
    func get(_ key: SourceKey, budget: Int) -> ParseResult? {
        guard Self.fits(key.source, maxUnits) else { return nil }
        return storage.withLock { s in
            if let whole = s.whole.get(key) { return whole }
            guard let stopped = s.stopped.map[key]?.value, stopped.budget == budget else { return nil }
            return s.stopped.get(key)?.result
        }
    }

    /// Keeps `result`, `key`'s whole parse, which serves every budget (a stopped one is dropped), or
    /// with `stoppedAt` the parse a work budget of that many units stopped; nil forgets both.
    func set(_ key: SourceKey, _ result: ParseResult?, stoppedAt: Int?) {
        guard Self.fits(key.source, maxUnits) else { return }
        let units = key.source.utf16.count
        let capacity = self.capacity
        let maxUnits = self.maxUnits
        storage.withLock { s in
            s.stopped.remove(key)
            guard let result else {
                s.whole.remove(key)
                return
            }
            if let stoppedAt {
                s.stopped.put(key, (result, stoppedAt), units: units, capacity: capacity, maxUnits: maxUnits)
            } else {
                s.whole.put(key, result, units: units, capacity: capacity, maxUnits: maxUnits)
            }
        }
    }

    /// `key`'s whole parse.
    subscript(key: SourceKey) -> ParseResult? {
        get { get(key, budget: Control.unlimited) }
        set { set(key, newValue, stoppedAt: nil) }
    }

    func removeAll() {
        storage.withLock { s in
            s.whole.removeAll()
            s.stopped.removeAll()
        }
    }

    /// Whether `source` has at most `limit` UTF-16 units, reading no more than `limit` + 1 of them (a
    /// UTF-16 unit takes at least one UTF-8 byte, so a short UTF-8 count settles it at once).
    static func fits(_ source: String, _ limit: Int) -> Bool {
        if source.utf8.count <= limit { return true }
        var n = 0
        for _ in source.utf16 {
            n += 1
            if n > limit { return false }
        }
        return true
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
        peek(request, measurer: measurer, style: style, current: current, target: target, cache: RenderPipeline.cache)
    }

    /// As ``peek(_:measurer:style:current:target:)``, from `cache` (a view's ``RenderCaches``), with a
    /// render's work `budget`: a failure over it seen before is known too.
    static func peek(
        _ request: MermaidRequest, measurer: CoreTextMeasurer, style: MermaidStyle, current: MermaidState, target: MermaidLayoutTarget, cache: SceneCache,
        budget: Int = RenderLimits.standard.workBudget
    ) -> MermaidState? {
        let key = key(request.core, measurer, style, target, prior(request, current))
        guard let result = RenderPipeline.quick(request.core, key, cache: cache, stream: request.stream, lineage: request.lineage, budget: budget) else {
            return nil
        }
        return next(result, isComplete: request.isComplete, current: current, lineage: request.lineage)
    }

    /// The state to show while `request` renders: a placeholder with the size estimate for `target`
    /// (laid out for its width class as the planner would, from the parse alone), or what is shown now
    /// when it is from `request`'s stream. A diagram from another stream is never shown for it.
    package static func pending(_ request: MermaidRequest, current: MermaidState, target: MermaidLayoutTarget = .asAuthored) -> MermaidState {
        if case .placeholder = current {
        } else if sameContent(current, request.lineage) {
            return current
        }
        return .placeholder(estimate: EstimatedSize.of(request.core.model, viewport: target.viewport(streaming: false), policy: target.policy))
    }

    /// Measures, lays out and builds the scene on the render queue, then returns the state that
    /// follows `current`. Cancelling the calling task stops the core's work at its next check (the
    /// core's `Control`), caches nothing, and throws `CancellationError`. A render over its work budget
    /// stops the same way and fails (`MF3004`, kept with the budget so it is not tried again), as does
    /// one the backstop stops after 30 seconds of CPU time (`MF3014`, never kept).
    /// `target` and `current` as for ``peek(_:measurer:style:current:target:)``.
    package static func render(
        _ request: MermaidRequest,
        measurer: CoreTextMeasurer,
        style: MermaidStyle,
        current: MermaidState,
        target: MermaidLayoutTarget = .asAuthored
    ) async throws(CancellationError) -> MermaidState {
        let result = try await renderResult(request.core, measurer, style, target, prior(request, current), stream: request.stream, lineage: request.lineage)
        return next(result, isComplete: request.isComplete, current: current, lineage: request.lineage)
    }

    /// `request` measured, laid out and drawn into a scene on the render queue. `rc` is the render's
    /// control when the caller made it (a view's, which also covered the parse); else one with
    /// `limits`. Cancelled by the caller: throws. Stopped by the backstop: a failure with `MF3014`.
    static func renderResult(
        _ request: StreamRequest, _ measurer: any TextMeasurer, _ style: MermaidStyle, _ target: MermaidLayoutTarget = .asAuthored,
        _ prior: AdaptationDecision? = nil, stream: Int = 0, lineage: Int = 0, limits: RenderLimits = .standard, rc: RenderControl? = nil,
        cache: SceneCache = RenderPipeline.cache
    ) async throws(CancellationError) -> RenderResult {
        let key = key(request, measurer, style, target, prior)
        let theme = style.theme()
        let control = rc ?? RenderControl(limits)
        let result = await RenderQueue.run(control) { () -> RenderResult in
            RenderPipeline.render(request, key, measurer, theme, control.control, cache: cache, stream: stream, lineage: lineage)
        }
        if Task.isCancelled { throw CancellationError() }
        if case .cancelled = result {
            guard control.backstopped else { throw CancellationError() }
            MermaidDebug.counters.withLock { $0.stopped += 1 }
            return .failed([control.backstopDiagnostic(request.source)])
        }
        return result
    }

    /// A view's stream takes `update` on the render queue: its parse, charged to `rc`. Cancelled by
    /// the caller: throws.
    static func updateStream(_ stream: MermaidStream, _ update: SourceUpdate, _ rc: RenderControl) async throws(CancellationError) -> MermaidStream.Step {
        let step = await RenderQueue.run(rc) { () -> MermaidStream.Step in
            stream.update(
                update.source, isComplete: update.isComplete, control: rc.control, afterComplete: update.afterComplete, cancelled: { rc.isCancelled }
            )
        }
        if Task.isCancelled { throw CancellationError() }
        if case .stopped = step { MermaidDebug.counters.withLock { $0.stopped += 1 } }
        return step
    }

    /// The state after `current` once `request` is laid out for `target` off the main thread, under
    /// the view's `rc` (which also timed the parse). Cancelled by the caller: throws.
    static func renderState(
        _ request: MermaidRequest, _ measurer: CoreTextMeasurer, _ style: MermaidStyle, _ current: MermaidState, _ target: MermaidLayoutTarget,
        _ rc: RenderControl, cache: SceneCache = RenderPipeline.cache
    ) async throws(CancellationError) -> MermaidState {
        let result = try await renderResult(
            request.core, measurer, style, target, prior(request, current), stream: request.stream, lineage: request.lineage, rc: rc, cache: cache
        )
        return next(result, isComplete: request.isComplete, current: current, lineage: request.lineage)
    }

    /// The failed state for a complete source whose parse the backstop stopped, after `current`.
    static func stopped(_ diagnostics: [Diagnostic], current: MermaidState, lineage: Int) -> MermaidState {
        .failed(diagnostics: diagnostics, lastGood: lastGood(current, lineage))
    }

    /// A source a view was given and has not yet passed to its stream. `afterComplete` as for
    /// `MermaidStream.update(_:isComplete:control:afterComplete:)`.
    struct SourceUpdate: Sendable {
        let source: String
        let isComplete: Bool
        let afterComplete: Bool
    }

    static func key(
        _ request: StreamRequest, _ measurer: any TextMeasurer, _ style: MermaidStyle, _ target: MermaidLayoutTarget = .asAuthored,
        _ prior: AdaptationDecision? = nil
    ) -> RenderKey {
        let direction = request.model?.direction
        // The core says which diagrams may turn (FlipPolicy), so the prior reaches exactly those.
        let canFlip = request.model.map(FlipPolicy.canFlip) ?? false
        let priorFlipped = target.adaptive && canFlip && (prior?.flipped ?? false)
        var keyTarget = target.withoutClock
        if case .gantt = request.model { keyTarget = target }
        return RenderKey(
            source: request.source, direction: direction, fingerprint: measurer.fingerprint, fontSize: style.fontSize, target: keyTarget,
            priorFlipped: priorFlipped, hold: priorFlipped && !request.isComplete, sources: SourceFilter.of(style.sourceStyles, style.minFontSize)
        )
    }

    /// The planner's prior decision for `request`: the one the diagram in `current` was planned with
    /// an answer to, when it is from the same stream (a resize, or more of the same streaming text).
    /// A new source starts with none, so a reused cell never inherits another diagram's.
    static func prior(_ request: MermaidRequest, _ current: MermaidState) -> AdaptationDecision? {
        guard let shown = current.diagram, shown.stream == request.stream, request.stream != 0 else { return nil }
        return shown.decision
    }

    /// The diagram `current` shows, when it is `lineage`'s: only that one may stay behind an error.
    private static func lastGood(_ current: MermaidState, _ lineage: Int) -> MermaidDiagram? {
        guard let shown = current.diagram, shown.lineage == lineage else { return nil }
        return shown
    }

    /// True when what `current` shows (if anything) is `lineage`'s.
    private static func sameContent(_ current: MermaidState, _ lineage: Int) -> Bool {
        guard let shown = current.diagram else { return true }
        return shown.lineage == lineage
    }

    /// Folds a result into the state after `current`. Errors are held back while streaming. The last
    /// good diagram is kept behind an error only when it is `lineage`'s: another stream's (a reused
    /// cell's previous message) is never shown for this one.
    static func next(_ result: RenderResult, isComplete: Bool, current: MermaidState, lineage: Int = 0) -> MermaidState {
        switch result {
        case .empty(let estimate): return .placeholder(estimate: estimate)
        case .ready(let diagram): return .ready(diagram)
        case .failed(let diagnostics):
            if isComplete { return .failed(diagnostics: diagnostics, lastGood: lastGood(current, lineage)) }
            return sameContent(current, lineage) ? current : .placeholder(estimate: .zero)
        case .cancelled: return sameContent(current, lineage) ? current : .placeholder(estimate: .zero)
        }
    }
}
#endif
