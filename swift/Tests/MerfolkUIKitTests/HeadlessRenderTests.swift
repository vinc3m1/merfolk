// MermaidDiagram.render and renderSync (HeadlessRender below them): cancellation, the caches,
// identical requests at once, the budget and the backstop, and renderSync's main-thread warning. Each test has a
// scene cache of its own and counts its own measures, as tests run in parallel, and one that reads a parse
// back has a parse cache of its own too; the one that reads the shared parse cache runs with
// ParseCacheTests, which empties it. Mirrors merfolk-android's HeadlessRenderTest.kt and MermaidDiagramRenderTest.kt.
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
    /// The measures so far, and whether the one at `holdAt` has started.
    private let counter = OSAllocatedUnfairLock(initialState: (calls: 0, held: false))

    init(_ milliseconds: UInt64, _ name: String, holdAt: Int = 0) {
        self.milliseconds = milliseconds
        self.fingerprint = "slow:\(name)"
        self.holdAt = holdAt
    }

    var calls: Int { counter.withLock { $0.calls } }

    /// True once the measure `holdAt` waits for ``release()``.
    var isHeld: Bool { counter.withLock { $0.held } }

    /// Lets the measure held go on.
    func release() { released.signal() }

    /// The least time the measures after `done` of a render of `total` take, in milliseconds: their
    /// own work alone, on any machine.
    func rest(of total: Int, after done: Int) -> UInt64 { UInt64(max(total - done, 0)) * milliseconds }

    func measure(_ batch: [TextRequest]) -> [TextMeasurement] {
        let hold = counter.withLock {
            $0.calls += 1
            if $0.calls == holdAt { $0.held = true }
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

    /// A task executor with a serial queue of its own, which GCD gives a thread even while every thread
    /// of the cooperative pool is busy: for a task whose synchronous work blocks.
    @available(iOS 18.0, *)
    final class OwnThread: TaskExecutor {
        private let queue = DispatchQueue(label: "test.ownThread")

        func enqueue(_ job: consuming ExecutorJob) {
            let job = UnownedJob(job)
            let executor = asUnownedTaskExecutor()
            queue.async { job.runSynchronously(on: executor) }
        }
    }

    static func milliseconds(since start: UInt64) -> UInt64 { (DispatchTime.now().uptimeNanoseconds - start) / 1_000_000 }

    /// Returns once the work given to `pool` before this call has run: one piece of work for each lane,
    /// each waiting until all of them run, so every lane has finished what it had before.
    static func drainRenderQueue(_ pool: RenderPool = RenderQueue.pool) async {
        let lanes = pool.laneCount
        let arrived = OSAllocatedUnfairLock(initialState: 0)
        let together = DispatchSemaphore(value: 0)
        let left = OSAllocatedUnfairLock(initialState: lanes)
        await withCheckedContinuation { (done: CheckedContinuation<Void, Never>) in
            for _ in 0..<lanes {
                pool.async {
                    let n = arrived.withLock { a in
                        a += 1
                        return a
                    }
                    if n == lanes {
                        for _ in 1..<lanes { together.signal() }
                    } else {
                        together.wait()
                    }
                    if left.withLock({ l in
                        l -= 1
                        return l
                    }) == 0 {
                        done.resume()
                    }
                }
            }
        }
    }

    /// Holds `lanes` lanes of `pool` (all of them by default) until the returned release is called:
    /// returns once they all wait.
    static func holdLanes(_ pool: RenderPool, _ lanes: Int? = nil) -> @Sendable () -> Void {
        let count = lanes ?? pool.laneCount
        let gate = DispatchSemaphore(value: 0)
        let started = DispatchSemaphore(value: 0)
        for _ in 0..<count {
            pool.async {
                started.signal()
                gate.wait()
            }
        }
        for _ in 0..<count { started.wait() }
        return { for _ in 0..<count { gate.signal() } }
    }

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
        let render = Task { await HeadlessRender.render(source, slow, Headless.style, Headless.transcript, cache: cache) }
        try await Headless.waitFor("the layout to reach its tenth measure") { slow.isHeld }
        render.cancel()
        let atCancel = slow.calls
        // The task's result comes back while the render's tenth measure is still held: the task does
        // not wait for the core, however slow the machine.
        let result = await render.value
        #expect(Headless.isCancelled(result))
        #expect(slow.calls == atCancel)
        // The core stops at its next check, not when the result is dropped: once the measure held
        // goes on, no other measure of the 302.
        slow.release()
        await Headless.drainRenderQueue()
        #expect(slow.calls == atCancel, "measured \(slow.calls) of 302, \(atCancel) when cancelled")
        #expect(HeadlessRender.cached(source, slow, Headless.style, Headless.transcript, cache: cache) == nil)
    }

    @Test func aRenderCancelledWhileQueuedReturnsWithoutWaitingForTheQueue() async throws {
        // A slow render holds one lane of a pool of the views' size, other work the others; a second
        // render, queued behind them, is cancelled.
        let pool = RenderPool(lanes: RenderQueue.laneCount, label: "test.cancelledWhileQueued")
        let slow = SlowMeasurer(4, "holder", holdAt: 5)
        defer { slow.release() }
        let cache = SceneCache(capacity: 8)
        let holder = Task {
            await HeadlessRender.render(
                Headless.sequence(), slow, Headless.style, Headless.transcript, cache: cache, pool: pool
            )
        }
        try await Headless.waitFor("the first render to hold a lane") { slow.isHeld }
        let releaseOthers = Headless.holdLanes(pool, pool.laneCount - 1)
        let queued = SlowMeasurer(0, "queued")
        let second = Task {
            await HeadlessRender.render(
                Headless.sequence(10), queued, Headless.style, Headless.asAuthored, cache: cache, pool: pool
            )
        }
        try await Task.sleep(nanoseconds: 20_000_000)
        second.cancel()
        // Back while the holder still holds its lane (its fifth measure waits for the release): it
        // did not wait for one.
        #expect(Headless.isCancelled(await second.value))
        #expect(slow.calls == 5)
        #expect(queued.calls == 0)
        holder.cancel()
        slow.release()
        releaseOthers()
        _ = await holder.value
        await Headless.drainRenderQueue(pool)
        // Its turn on the pool comes after the cancellation: skipped, nothing measured.
        #expect(queued.calls == 0)
    }

    @Test func renderSyncStopsWhenItsTaskIsCancelled() async throws {
        let source = Headless.sequence()
        let slow = SlowMeasurer(4, "sync", holdAt: 10)
        defer { slow.release() }
        let cache = SceneCache(capacity: 8)
        // The render's own thread notes when renderSync returns: the test's task, back on Swift's
        // cooperative pool behind the suite's other tests, may hear of it seconds later (2.5 s on CI's
        // three-CPU runner, run 46788120488), and that is no time of the render's.
        let work: @Sendable () -> (RenderResult, UInt64) = {
            let result = HeadlessRender.renderSync(source, slow, Headless.style, Headless.transcript, cache: cache)
            return (result, DispatchTime.now().uptimeNanoseconds)
        }
        // A task, for renderSync to see its cancellation, on a thread of its own: its tenth measure
        // waits for this test to let it go, and on one of the cooperative pool's threads (three on CI)
        // it held that thread until this test's own turn there came round.
        let render: Task<(RenderResult, UInt64), Never>
        var executor: AnyObject?
        if #available(iOS 18.0, *) {
            let own = Headless.OwnThread()
            executor = own
            render = Task.detached(executorPreference: own) { work() }
        } else {
            render = Task.detached { work() }
        }
        defer { withExtendedLifetime(executor) {} }
        try await Headless.waitFor("the layout to reach its tenth measure") { slow.isHeld }
        render.cancel()
        let atCancel = slow.calls
        // Uncancelled, the measures after the one held would take at least this long on any machine.
        let rest = slow.rest(of: 302, after: atCancel)
        let start = DispatchTime.now().uptimeNanoseconds
        slow.release()
        let (result, returned) = await render.value
        let took = (returned - start) / 1_000_000
        let heard = Headless.milliseconds(since: start)
        #expect(took < rest, "took \(took) ms to stop (the test heard in \(heard) ms); the rest of the render takes at least \(rest) ms")
        // It stopped at its next check: no other measure of the 302.
        #expect(slow.calls == atCancel, "measured \(slow.calls) of 302, \(atCancel) when cancelled")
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
        // Four at once, on caches of their own: the queue runs them in turn, and the later ones find
        // the first one's parse and scene. (In the shared parse cache, the other suites' parses and
        // ParseCacheTests' clears can drop the parse before a later one looks, which then renders.)
        let slow = SlowMeasurer(1, "together")
        let caches = TestSupport.ownCaches()
        let diagrams = await withTaskGroup(of: MermaidDiagram?.self) { group in
            for _ in 0..<4 {
                group.addTask {
                    if case .ready(let d) = await HeadlessRender.render(
                        source, slow, Headless.style, Headless.asAuthored, cache: caches.scenes, parses: caches.parses
                    ) {
                        return d
                    }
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

    @Test func aRenderTheBackstopStopsFailsWithMF3014AndCachesNothing() async throws {
        let source = Headless.sequence(100)
        let cache = SceneCache(capacity: 8)
        // A CPU clock 31 seconds on at every read: the backstop's first read stops the render.
        let now = OSAllocatedUnfairLock<UInt64>(initialState: 0)
        let stopped = RenderLimits(workBudget: Control.defaultWorkBudget) {
            now.withLock { n in
                defer { n += 31_000_000_000 }
                return n
            }
        }
        guard case .failed(let diagnostics) = await HeadlessRender.render(source, TestTextMeasurer(), Headless.style, Headless.asAuthored, limits: stopped, cache: cache)
        else {
            Issue.record("expected a failure")
            return
        }
        #expect(diagnostics.map(\.code) == [.tookTooLong])
        #expect(HeadlessRender.cached(source, TestTextMeasurer(), Headless.style, Headless.asAuthored, cache: cache) == nil)
        guard case .failed(let again) = HeadlessRender.renderSync(source, TestTextMeasurer(), Headless.style, Headless.asAuthored, limits: stopped, cache: cache)
        else {
            Issue.record("expected a failure")
            return
        }
        #expect(again.map(\.code) == [.tookTooLong])
        // Tried again, it draws: the backstop is the device's time, not the diagram's.
        guard case .ready = await HeadlessRender.render(source, TestTextMeasurer(), Headless.style, Headless.asAuthored, cache: cache) else {
            Issue.record("not ready")
            return
        }
    }

    @Test func aRenderOverItsWorkBudgetFailsWithMF3004() async throws {
        let source = "flowchart TD\n  budgetA --> budgetB --> budgetC\n%% \(UUID().uuidString)\n"
        let small = RenderLimits(workBudget: 20)
        // Caches of the test's own: the failure is found through the source's parse, which the other
        // suites' parses push out of the shared parse cache, and ParseCacheTests' clears empty, at any
        // moment (CI's iOS job, run 46822495611; 4 of 10 repetitions of the full suite here, none of 50 alone).
        let caches = TestSupport.ownCaches()
        let (cache, parses) = (caches.scenes, caches.parses)
        guard case .failed(let diagnostics) = await HeadlessRender.render(
            source, TestTextMeasurer(), Headless.style, Headless.asAuthored, limits: small, cache: cache, parses: parses
        )
        else {
            Issue.record("expected a failure")
            return
        }
        #expect(diagnostics.contains { $0.code == .workBudgetExceeded })
        // The same budget fails at once, on the calling thread; another budget renders.
        guard case .failed(let known) = HeadlessRender.cached(
            source, TestTextMeasurer(), Headless.style, Headless.asAuthored, cache: cache, parses: parses, budget: 20
        ) else {
            Issue.record("not remembered")
            return
        }
        #expect(known == diagnostics)
        #expect(HeadlessRender.cached(source, TestTextMeasurer(), Headless.style, Headless.asAuthored, cache: cache, parses: parses) == nil)
        guard case .ready = await HeadlessRender.render(source, TestTextMeasurer(), Headless.style, Headless.asAuthored, cache: cache, parses: parses) else {
            Issue.record("not ready with the views' budget")
            return
        }
    }

    @Test func aRowOverTheBudgetScrolledBackAfterManyOrdinaryRowsIsNotWorkedOnAgain() async throws {
        // A chat list: two rows over the budget, then more ordinary rows than the caches hold (64
        // parses, 64 scenes), then the first two scrolled back. On caches of the test's own, the size
        // of the shared ones.
        let caches = TestSupport.ownCaches()
        let (cache, parses) = (caches.scenes, caches.parses)
        let tag = UUID().uuidString
        // Over the budget in its parse: the budget stops the parse.
        let overInParse = "flowchart TD\n" + (0..<30).map { "  lp\($0) --> lp\($0 + 1)\n" }.joined() + "%% \(tag)\n"
        let small = RenderLimits(workBudget: 20)
        guard case .failed(let failed) = await HeadlessRender.render(
            overInParse, TestTextMeasurer(), Headless.style, Headless.asAuthored, limits: small, cache: cache, parses: parses
        ) else {
            Issue.record("expected a failure")
            return
        }
        #expect(failed.last?.code == .workBudgetExceeded)
        #expect(try #require(RenderPipeline.cachedParse(overInParse, budget: 20, in: parses)).model == nil)
        // Over the budget in its layout: a budget one unit more than its parse.
        let overInLayout = "flowchart TD\n  ll1 --> ll2 --> ll3\n%% \(tag)\n"
        let parse = Control()
        _ = RenderPipeline.merfolk.parse(overInLayout, control: parse)
        let justTheParse = RenderLimits(workBudget: parse.workUsed + 1)
        guard case .failed(let failedInLayout) = await HeadlessRender.render(
            overInLayout, TestTextMeasurer(), Headless.style, Headless.asAuthored, limits: justTheParse, cache: cache, parses: parses
        ) else {
            Issue.record("expected a failure")
            return
        }
        #expect(failedInLayout.last?.code == .workBudgetExceeded)
        #expect(RenderPipeline.cachedParse(overInLayout, budget: justTheParse.workBudget, in: parses)?.model != nil)
        for i in 0..<100 {
            let row = "flowchart LR\n  row\(i)a --> row\(i)b\n%% \(tag)\n"
            guard case .ready = HeadlessRender.renderSync(row, TestTextMeasurer(), Headless.style, Headless.asAuthored, cache: cache, parses: parses) else {
                Issue.record("row \(i) not ready")
                return
            }
        }
        // The parse the budget stopped is a negative entry, kept apart from the rows' parses, which
        // do not push it out: the row fails at once, on the calling thread, with no parse and no layout.
        guard case .failed(let known) = HeadlessRender.cached(
            overInParse, UntouchableMeasurer(), Headless.style, Headless.asAuthored, cache: cache, parses: parses, budget: 20
        ) else {
            Issue.record("not remembered after the rows")
            return
        }
        #expect(known == failed)
        // The layout's failure is kept in the scene cache, whose scenes do not push it out either.
        // Its parse is an ordinary whole one, parsed again once 64 others came after it (a small
        // share of the budget: the layout is where it ran out), and then no layout.
        let untouchable = UntouchableMeasurer()
        guard case .failed(let again) = HeadlessRender.renderSync(
            overInLayout, untouchable, Headless.style, Headless.asAuthored, limits: justTheParse, cache: cache, parses: parses
        ) else {
            Issue.record("expected a failure")
            return
        }
        #expect(again == failedInLayout)
        #expect(untouchable.calls == 0)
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
        // No parse, no layout, no measure, and no phase timed (the render queue is not used). Both
        // calls parse and lay out only inside a phase, so no phase timed is no parse and no layout:
        // MermaidDebug.parses would say so too, but it counts the whole process's parses, and the
        // suites that run beside this one parse. The parse cache is the process's: the other suites'
        // parses can evict this one between the two renders, so the first render runs again and the
        // second is checked again, up to three times.
        var measurer = UntouchableMeasurer()
        var phases = 0
        for _ in 0..<3 {
            guard case .ready = await HeadlessRender.render(source, TestTextMeasurer(), Headless.style, Headless.asAuthored, cache: cache) else {
                Issue.record("not ready")
                return
            }
            measurer = UntouchableMeasurer()
            let timed = OSAllocatedUnfairLock(initialState: 0)
            let watched = RenderLimits(workBudget: Control.defaultWorkBudget) {
                timed.withLock { $0 += 1 }
                return ThreadCPUTime.now()
            }
            guard case .ready = await HeadlessRender.render(source, measurer, Headless.style, Headless.asAuthored, limits: watched, cache: cache) else {
                Issue.record("not ready")
                return
            }
            guard case .ready = HeadlessRender.renderSync(source, measurer, Headless.style, Headless.asAuthored, limits: watched, cache: cache) else {
                Issue.record("not ready")
                return
            }
            phases = timed.withLock { $0 }
            if measurer.calls == 0 && phases == 0 { break }
        }
        #expect(measurer.calls == 0)
        #expect(phases == 0)
    }

    @Test func aDiagramAViewRenderedIsAnsweredFromItsCaches() async throws {
        // A view's render (its stream's parse, then MermaidRendering's layout) leaves the parse and the
        // scene that a headless render of the same source, measurer and target finds.
        // The caches are the process's: the other suites' renders can evict this one's parse or scene
        // before the headless render, so a view renders it again and it is checked again, up to three times.
        let source = "pie\n  \"viewA\" : 1\n  \"viewB\" : 2\n%% \(UUID().uuidString)\n"
        var measurer = UntouchableMeasurer()
        for _ in 0..<3 {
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
            measurer = UntouchableMeasurer()
            guard case .ready = await HeadlessRender.render(source, measurer, Headless.style, Headless.asAuthored) else {
                Issue.record("not ready")
                return
            }
            if measurer.calls == 0 { break }
        }
        #expect(measurer.calls == 0)
    }
}
#endif
