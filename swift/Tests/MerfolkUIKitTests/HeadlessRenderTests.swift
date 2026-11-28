// MermaidDiagram.render and renderSync (HeadlessRender below them): cancellation, the caches,
// identical requests at once, the deadline, and renderSync's main-thread warning. Each test has a
// scene cache of its own and counts its own measures, as tests run in parallel; the one that reads
// the shared parse cache runs with ParseCacheTests, which empties it. Mirrors merfolk-android's
// HeadlessRenderTest.kt and MermaidDiagramRenderTest.kt.
#if canImport(UIKit)
import Foundation
import os
import Testing
import UIKit
@_spi(Preview) import MerfolkCore
@_spi(Preview) @_spi(Internal) @testable import MerfolkUIKit

/// Works `milliseconds` at each measure, as a slow font engine would (busy, not asleep), and counts.
/// With `holdAt`, that measure waits for ``release()``: the render is part way through when the test
/// cancels it, however late a busy machine lets the test see that it started.
final class SlowMeasurer: TextMeasurer {
    let fingerprint: String
    private let milliseconds: UInt64
    private let holdAt: Int
    private let released = DispatchSemaphore(value: 0)
    /// The measures so far, when the first one started, and when the one held started.
    private let counter = OSAllocatedUnfairLock(initialState: (calls: 0, first: UInt64(0), held: UInt64(0)))

    init(_ milliseconds: UInt64, _ name: String, holdAt: Int = 0) {
        self.milliseconds = milliseconds
        self.fingerprint = "slow:\(name)"
        self.holdAt = holdAt
    }

    var calls: Int { counter.withLock { $0.calls } }

    /// True once the measure `holdAt` waits for ``release()``.
    var isHeld: Bool { counter.withLock { $0.held != 0 } }

    /// Lets the measure held go on (and any later one at `holdAt`, which there is not).
    func release() { released.signal() }

    /// How long the rest of a render of `total` measures would take uncancelled, in milliseconds: the
    /// measures left at the pace of those before the one held on this machine (each one's work, the
    /// core's between them, and the waits for a busy machine's cores), so a bound made from it holds
    /// on a slow one.
    func rest(of total: Int) -> UInt64 {
        let (calls, first, held) = counter.withLock { ($0.calls, $0.first, $0.held) }
        let done = held != 0 ? calls - 1 : calls
        guard done > 0 else { return UInt64(total) * milliseconds }
        let pace = Double((held != 0 ? held : DispatchTime.now().uptimeNanoseconds) - first) / 1_000_000 / Double(done)
        return UInt64(Double(max(total - done, 0)) * max(pace, Double(milliseconds)))
    }

    func measure(_ batch: [TextRequest]) -> [TextMeasurement] {
        let hold = counter.withLock {
            let now = DispatchTime.now().uptimeNanoseconds
            if $0.calls == 0 { $0.first = now }
            $0.calls += 1
            if $0.calls == holdAt { $0.held = now }
            return $0.calls == holdAt
        }
        if hold { released.wait() }
        let until = DispatchTime.now().uptimeNanoseconds + milliseconds * 1_000_000
        while DispatchTime.now().uptimeNanoseconds < until {}
        return TestTextMeasurer().measure(batch)
    }
}

/// The test measurer's fingerprint, recording any measure: a render that must come from the caches.
final class UntouchableMeasurer: TextMeasurer {
    let fingerprint = TestTextMeasurer().fingerprint
    private let counter = OSAllocatedUnfairLock(initialState: 0)
    var calls: Int { counter.withLock { $0 } }

    func measure(_ batch: [TextRequest]) -> [TextMeasurement] {
        counter.withLock { $0 += 1 }
        return TestTextMeasurer().measure(batch)
    }
}

enum Headless {
    static let style = MermaidStyle()
    static let asAuthored = MermaidLayoutTarget.asAuthored
    /// A sequence diagram as a transcript measures each message on its own after a check of the
    /// render's control: with ``SlowMeasurer``, slow by its length, and stopped at the next message.
    /// One measure for each participant (two) and each message.
    static let transcript = MermaidLayoutTarget.of(width: 360, adaptation: .transcript)
    /// A deadline no slow test reaches: only cancellation stops them.
    static let generous = RenderLimits(deadlineNanos: 60_000_000_000, workBudget: RenderLimits.defaultWorkBudget)

    /// A sequence diagram of `messages` messages that no other test (or run) has rendered.
    static func sequence(_ messages: Int = 300) -> String {
        let tag = UUID().uuidString.prefix(8)
        return "sequenceDiagram\n" + (0..<messages).map { "A->>B: \(tag) \($0)\n" }.joined()
    }

    /// Waits for `condition`, up to ``TestSupport/patience``: a render's turn on the queue comes after
    /// the views' renders in the tests beside this one.
    static func waitFor(_ what: String, _ condition: () -> Bool) async throws {
        let until = DispatchTime.now().uptimeNanoseconds + UInt64(TestSupport.patience * 1_000_000_000)
        while !condition() {
            if DispatchTime.now().uptimeNanoseconds > until { throw WaitTimeout(what: what) }
            try await Task.sleep(nanoseconds: 1_000_000)
        }
    }

    struct WaitTimeout: Error { let what: String }

    static func milliseconds(since start: UInt64) -> UInt64 { (DispatchTime.now().uptimeNanoseconds - start) / 1_000_000 }

    /// `work` on a thread that is not the main one, waited for.
    static func offMain<T: Sendable>(_ work: @escaping @Sendable () -> T) -> T {
        let result = OSAllocatedUnfairLock<T?>(initialState: nil)
        let done = DispatchSemaphore(value: 0)
        Thread {
            let value = work()
            result.withLock { $0 = value }
            done.signal()
        }.start()
        done.wait()
        return result.withLock { $0 }!
    }

    static func isCancelled(_ result: RenderResult) -> Bool {
        if case .cancelled = result { return true }
        return false
    }
}

struct HeadlessRenderTests {
    @Test func cancellingTheTaskStopsASlowRenderQuicklyAndCachesNothing() async throws {
        let source = Headless.sequence()
        let slow = SlowMeasurer(4, "cancelled", holdAt: 10)
        defer { slow.release() }
        let cache = SceneCache(capacity: 8)
        let render = Task { await HeadlessRender.render(source, slow, Headless.style, Headless.transcript, limits: Headless.generous, cache: cache) }
        try await Headless.waitFor("the layout to reach its tenth measure") { slow.isHeld }
        // Uncancelled, its 302 measures take more than a second; the rest of them, at this machine's pace.
        let rest = slow.rest(of: 302)
        let start = DispatchTime.now().uptimeNanoseconds
        render.cancel()
        let atCancel = slow.calls
        slow.release()
        let result = await render.value
        let took = Headless.milliseconds(since: start)
        #expect(took < rest / 4, "took \(took) ms to stop; the rest of the render would take \(rest) ms")
        #expect(Headless.isCancelled(result))
        // The core stops at its next check, not when the result is dropped: no more than the measure
        // that passed its check before the cancel.
        try await Task.sleep(nanoseconds: 50_000_000)
        #expect(slow.calls <= atCancel + 1, "measured \(slow.calls) of 302, \(atCancel) when cancelled")
        #expect(HeadlessRender.cached(source, slow, Headless.style, Headless.transcript, cache: cache) == nil)
    }

    @Test func aRenderCancelledWhileQueuedReturnsWithoutWaitingForTheQueue() async throws {
        // A slow render holds the render queue; a second one, queued behind it, is cancelled.
        let slow = SlowMeasurer(4, "holder", holdAt: 5)
        defer { slow.release() }
        let cache = SceneCache(capacity: 8)
        let holder = Task {
            await HeadlessRender.render(Headless.sequence(), slow, Headless.style, Headless.transcript, limits: Headless.generous, cache: cache)
        }
        try await Headless.waitFor("the first render to hold the queue") { slow.isHeld }
        let queued = SlowMeasurer(0, "queued")
        let second = Task {
            await HeadlessRender.render(Headless.sequence(10), queued, Headless.style, Headless.asAuthored, limits: Headless.generous, cache: cache)
        }
        try await Task.sleep(nanoseconds: 20_000_000)
        // The queue is the holder's for the rest of its 302 measures.
        let held = slow.rest(of: 302)
        let start = DispatchTime.now().uptimeNanoseconds
        second.cancel()
        #expect(Headless.isCancelled(await second.value))
        let took = Headless.milliseconds(since: start)
        #expect(took < held / 4, "waited \(took) ms for a queue held \(held) ms more")
        #expect(queued.calls == 0)
        holder.cancel()
        slow.release()
        _ = await holder.value
        // Its turn on the queue comes after the cancellation: skipped, nothing measured.
        #expect(queued.calls == 0)
    }

    @Test func renderSyncStopsWhenItsTaskIsCancelled() async throws {
        let source = Headless.sequence()
        let slow = SlowMeasurer(4, "sync", holdAt: 10)
        defer { slow.release() }
        let cache = SceneCache(capacity: 8)
        let render = Task.detached {
            HeadlessRender.renderSync(source, slow, Headless.style, Headless.transcript, limits: Headless.generous, cache: cache)
        }
        try await Headless.waitFor("the layout to reach its tenth measure") { slow.isHeld }
        let rest = slow.rest(of: 302)
        let start = DispatchTime.now().uptimeNanoseconds
        render.cancel()
        let atCancel = slow.calls
        slow.release()
        let result = await render.value
        let took = Headless.milliseconds(since: start)
        #expect(took < rest / 4, "took \(took) ms to stop; the rest of the render would take \(rest) ms")
        #expect(slow.calls <= atCancel + 1, "measured \(slow.calls) of 302, \(atCancel) when cancelled")
        #expect(Headless.isCancelled(result))
        #expect(HeadlessRender.cached(source, slow, Headless.style, Headless.transcript, cache: cache) == nil)
    }

    @Test func theCancelledFailureIsMF3005() async throws {
        // As a host writes it: the task's closure throws `any Error`.
        let task = Task {
            withUnsafeCurrentTask { $0?.cancel() }
            return try await MermaidDiagram.render("flowchart LR\n  cancelledA --> cancelledB\n%% \(UUID().uuidString)\n")
        }
        do {
            _ = try await task.value
            Issue.record("expected a failure")
        } catch let failure as MermaidFailure {
            #expect(failure.isCancelled)
            #expect(failure.diagnostics.map(\.code) == [.cancelled])
        }
        // Inside the task, the error is typed.
        let typed = Task { () -> Bool in
            withUnsafeCurrentTask { $0?.cancel() }
            do throws(MermaidFailure) {
                _ = try await MermaidDiagram.render("flowchart LR\n  typedA --> typedB\n%% \(UUID().uuidString)\n")
                return false
            } catch {
                return error.isCancelled
            }
        }
        #expect(await typed.value)
    }

    @Test func concurrentIdenticalRequestsRenderOnce() async throws {
        let source = Headless.sequence(60)
        // One render alone, for its count of measures.
        let alone = SlowMeasurer(1, "alone")
        guard case .ready = await HeadlessRender.render(source, alone, Headless.style, Headless.asAuthored, cache: SceneCache(capacity: 8)) else {
            Issue.record("not ready")
            return
        }
        // Four at once, on a cache of their own: the queue runs them in turn, and the later ones find
        // the first one's scene.
        let slow = SlowMeasurer(1, "together")
        let cache = SceneCache(capacity: 8)
        let diagrams = await withTaskGroup(of: MermaidDiagram?.self) { group in
            for _ in 0..<4 {
                group.addTask {
                    if case .ready(let d) = await HeadlessRender.render(source, slow, Headless.style, Headless.asAuthored, cache: cache) { return d }
                    return nil
                }
            }
            var all: [MermaidDiagram] = []
            for await d in group { if let d { all.append(d) } }
            return all
        }
        #expect(diagrams.count == 4)
        #expect(slow.calls == alone.calls)
        #expect(diagrams.allSatisfy { $0.size == diagrams[0].size })
    }

    @Test func aRenderPastItsDeadlineFailsWithMF3012AndCachesNothing() async throws {
        let source = Headless.sequence(50)
        let slow = SlowMeasurer(2, "deadline")
        let cache = SceneCache(capacity: 8)
        let expired = RenderLimits(deadlineNanos: 30_000_000, workBudget: RenderLimits.defaultWorkBudget)
        guard case .failed(let diagnostics) = await HeadlessRender.render(source, slow, Headless.style, Headless.transcript, limits: expired, cache: cache) else {
            Issue.record("expected a failure")
            return
        }
        #expect(diagnostics.map(\.code) == [.deadlineExceeded])
        #expect(HeadlessRender.cached(source, slow, Headless.style, Headless.transcript, cache: cache) == nil)
        guard case .failed(let again) = HeadlessRender.renderSync(source, slow, Headless.style, Headless.transcript, limits: expired, cache: cache) else {
            Issue.record("expected a failure")
            return
        }
        #expect(again.map(\.code) == [.deadlineExceeded])
    }

    @Test func aRenderOverItsWorkBudgetFailsWithMF3004() async throws {
        let source = "flowchart TD\n  budgetA --> budgetB --> budgetC\n%% \(UUID().uuidString)\n"
        let small = RenderLimits(deadlineNanos: RenderLimits.standard.deadlineNanos, workBudget: 20)
        let cache = SceneCache(capacity: 8)
        guard case .failed(let diagnostics) = await HeadlessRender.render(source, TestTextMeasurer(), Headless.style, Headless.asAuthored, limits: small, cache: cache)
        else {
            Issue.record("expected a failure")
            return
        }
        #expect(diagnostics.contains { $0.code == .workBudgetExceeded })
        #expect(HeadlessRender.cached(source, TestTextMeasurer(), Headless.style, Headless.asAuthored, cache: cache) == nil)
    }

    @MainActor @Test func renderSyncOnTheMainThreadWarns() throws {
        let before = MermaidDebug.mainThreadBlockingCalls
        let diagram = try MermaidDiagram.renderSync("pie\n  \"warnA\" : 1\n")
        #expect(diagram.type == .pie)
        #expect(MermaidDebug.mainThreadBlockingCalls == before + 1)
        // Off the main thread: no warning.
        let off = Headless.offMain { (try? MermaidDiagram.renderSync("pie\n  \"warnB\" : 1\n")) != nil }
        #expect(off)
        #expect(MermaidDebug.mainThreadBlockingCalls == before + 1)
    }

    @MainActor @Test func theAsyncRenderAndImageRunFromTheMainActor() async throws {
        // (The main-thread warning is renderSync's alone: the test above counts it, and with this
        // test's awaits in between, a count here would see that one's.)
        let diagram = try await MermaidDiagram.render("flowchart LR\n  asyncA --> asyncB\n", width: 360)
        #expect(diagram.elements.map(\.id) == ["node:asyncA", "node:asyncB", "edge:asyncA->asyncB#0"])
        let image = await diagram.image(dark: true, scale: 1)
        #expect(image.size == CGSize(width: diagram.size.width.rounded(.up), height: diagram.size.height.rounded(.up)))
    }
}

extension ParseCacheTests {
    @Test func aDiagramRenderedBeforeComesFromTheCachesWithNoWork() async throws {
        let source = "flowchart LR\n  cachedA --> cachedB\n%% \(UUID().uuidString)\n"
        let cache = SceneCache(capacity: 8)
        guard case .ready = await HeadlessRender.render(source, TestTextMeasurer(), Headless.style, Headless.asAuthored, cache: cache) else {
            Issue.record("not ready")
            return
        }
        // No parse, no layout, no measure, and no phase timed (the render queue is not used). Both
        // calls parse and lay out only inside a phase, so no phase timed is no parse and no layout:
        // MermaidDebug.parses would say so too, but it counts the whole process's parses, and the
        // suites that run beside this one parse.
        let measurer = UntouchableMeasurer()
        let phases = OSAllocatedUnfairLock(initialState: 0)
        let watched = RenderLimits(deadlineNanos: RenderLimits.standard.deadlineNanos, workBudget: RenderLimits.defaultWorkBudget) {
            phases.withLock { $0 += 1 }
            return DispatchTime.now().uptimeNanoseconds
        }
        guard case .ready = await HeadlessRender.render(source, measurer, Headless.style, Headless.asAuthored, limits: watched, cache: cache) else {
            Issue.record("not ready")
            return
        }
        guard case .ready = HeadlessRender.renderSync(source, measurer, Headless.style, Headless.asAuthored, limits: watched, cache: cache) else {
            Issue.record("not ready")
            return
        }
        #expect(measurer.calls == 0)
        #expect(phases.withLock { $0 } == 0)
    }

    @Test func aDiagramAViewRenderedIsAnsweredFromItsCaches() async throws {
        // A view's render (its stream's parse, then MermaidRendering's layout) leaves the parse and the
        // scene that a headless render of the same source, measurer and target finds.
        let source = "pie\n  \"viewA\" : 1\n  \"viewB\" : 2\n%% \(UUID().uuidString)\n"
        let stream = MermaidStream()
        let rc = RenderControl()
        let step = try await MermaidRendering.updateStream(stream, MermaidRendering.SourceUpdate(source: source, isComplete: true, afterComplete: false), rc)
        guard case .render(let request) = step else {
            Issue.record("no request")
            return
        }
        guard case .ready = try await MermaidRendering.renderResult(request.core, TestTextMeasurer(), Headless.style, rc: rc) else {
            Issue.record("not ready")
            return
        }
        let measurer = UntouchableMeasurer()
        guard case .ready = await HeadlessRender.render(source, measurer, Headless.style, Headless.asAuthored) else {
            Issue.record("not ready")
            return
        }
        #expect(measurer.calls == 0)
    }
}
#endif
