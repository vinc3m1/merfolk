// The render pool (RenderQueue): two lanes fed in order from one waiting list, so a slow render does
// not hold up the others. Each test has a pool of its own (of the views' size), so what it holds and
// counts is its own while the other suites render on the shared one. Nothing here reads a clock: work
// is held and let go by semaphores, and a render is held part way through by SlowMeasurer.
#if canImport(UIKit)
import Foundation
import os
import Testing
import UIKit
@_spi(Preview) import MerfolkCore
@_spi(Preview) @_spi(Internal) @testable import MerfolkUIKit

/// A piece of pool work that says when it starts and runs until it is let go.
final class HeldWork: Sendable {
    private let startedSignal = DispatchSemaphore(value: 0)
    private let gate = DispatchSemaphore(value: 0)
    private let flags = OSAllocatedUnfairLock(initialState: (started: false, done: false))

    var started: Bool { flags.withLock { $0.started } }
    var done: Bool { flags.withLock { $0.done } }

    /// Gives it to `pool`.
    func give(to pool: RenderPool) {
        pool.async {
            self.flags.withLock { $0.started = true }
            self.startedSignal.signal()
            self.gate.wait()
            self.flags.withLock { $0.done = true }
        }
    }

    /// Waits until it runs, up to ``TestSupport/patience``; true when it did.
    func waitUntilStarted() -> Bool { startedSignal.wait(timeout: .now() + TestSupport.patience) == .success }

    func finish() { gate.signal() }
}

struct RenderPoolTests {
    func pool(_ name: String) -> RenderPool { RenderPool(lanes: RenderQueue.laneCount, label: "test.\(name)") }

    @Test func theViewsShareTwoLanes() {
        #expect(RenderQueue.laneCount == 2)
        #expect(RenderQueue.pool.laneCount == 2)
    }

    @Test func atMostTwoPiecesOfWorkRunAtOnce() async {
        let pool = pool("bound")
        let first = HeldWork()
        let second = HeldWork()
        let third = HeldWork()
        first.give(to: pool)
        second.give(to: pool)
        #expect(first.waitUntilStarted() && second.waitUntilStarted())
        third.give(to: pool)
        // Both lanes are busy: the third waits in the list, and no thread runs it.
        #expect(pool.waitingCount == 1)
        #expect(!third.started)
        first.finish()
        #expect(third.waitUntilStarted())
        second.finish()
        third.finish()
        await Headless.drainRenderQueue(pool)
        #expect(pool.mostAtOnce == 2)
        #expect(third.done)
    }

    @Test func aBurstOfWorkNeverRunsMoreThanTwoAtOnce() async {
        let pool = pool("burst")
        let running = OSAllocatedUnfairLock(initialState: (now: 0, most: 0, done: 0))
        for _ in 0..<64 {
            pool.async {
                running.withLock { r in
                    r.now += 1
                    r.most = max(r.most, r.now)
                }
                // A little work, so the lanes overlap.
                var x = 0
                for i in 0..<20_000 { x &+= i }
                _ = x
                running.withLock { r in
                    r.now -= 1
                    r.done += 1
                }
            }
        }
        await Headless.drainRenderQueue(pool)
        let r = running.withLock { $0 }
        #expect(r.done == 64)
        #expect(r.most <= 2)
        #expect(pool.mostAtOnce <= 2)
    }

    @Test func workStartsInTheOrderItWasGiven() async {
        let pool = pool("fifo")
        let holders = [HeldWork(), HeldWork()]
        for h in holders { h.give(to: pool) }
        #expect(holders[0].waitUntilStarted() && holders[1].waitUntilStarted())
        let a = HeldWork()
        let b = HeldWork()
        let c = HeldWork()
        for w in [a, b, c] { w.give(to: pool) }
        #expect(pool.waitingCount == 3)
        // A lane frees: the oldest waiting work takes it, and only that one.
        holders[0].finish()
        #expect(a.waitUntilStarted())
        #expect(!b.started && !c.started)
        #expect(pool.waitingCount == 2)
        holders[1].finish()
        #expect(b.waitUntilStarted())
        #expect(!c.started)
        a.finish()
        #expect(c.waitUntilStarted())
        b.finish()
        c.finish()
        await Headless.drainRenderQueue(pool)
        #expect(a.done && b.done && c.done)
    }

    @Test func workCancelledWhileItWaitsReturnsAtOnceAndNeverRuns() async throws {
        let pool = pool("cancelWaiting")
        let release = Headless.holdLanes(pool)
        let ran = OSAllocatedUnfairLock(initialState: false)
        let rc = RenderControl(Headless.generous)
        let waiting = Task { await RenderQueue.runUnlessCancelled(rc, pool: pool) { ran.withLock { $0 = true } } }
        try await Headless.waitFor("the work to wait for a lane") { pool.waitingCount == 1 }
        waiting.cancel()
        // Back while both lanes are still held: it did not wait for one.
        #expect(await waiting.value == nil)
        #expect(pool.waitingCount == 1)
        release()
        await Headless.drainRenderQueue(pool)
        // Its turn came after the cancellation: skipped.
        #expect(!ran.withLock { $0 })
    }

    @Test func aSlowRenderDoesNotHoldUpAFastRenderQueuedAfterIt() async throws {
        let pool = pool("headOfLine")
        // A huge or hostile diagram, held part way through its layout (its fifth measure waits).
        let slow = SlowMeasurer(0, "slow", holdAt: 5)
        let released = OSAllocatedUnfairLock(initialState: false)
        let letGo: @Sendable () -> Void = {
            if released.withLock({ r in
                defer { r = true }
                return !r
            }) {
                slow.release()
            }
        }
        defer { letGo() }
        let cache = SceneCache(capacity: 8)
        let held = Task {
            await HeadlessRender.render(Headless.sequence(), slow, Headless.style, Headless.transcript, limits: Headless.generous, cache: cache, pool: pool)
        }
        try await Headless.waitFor("the slow render to hold a lane") { slow.isHeld }
        // If the fast render waited for the slow one, this would let the slow one go, much later; it is
        // only there so that a broken pool fails the test instead of hanging it.
        let watchdog = Task {
            try await Task.sleep(nanoseconds: UInt64(TestSupport.patience * 1_000_000_000))
            letGo()
        }
        let fast = SlowMeasurer(0, "fast")
        let result = await HeadlessRender.render(
            Headless.sequence(5), fast, Headless.style, Headless.asAuthored, limits: Headless.generous, cache: cache, pool: pool
        )
        guard case .ready = result else {
            Issue.record("the fast render is not ready: \(result)")
            return
        }
        // Done while the slow render still holds its lane, at its fifth measure.
        #expect(!released.withLock { $0 }, "the fast render waited for the slow one")
        #expect(slow.calls == 5)
        watchdog.cancel()
        held.cancel()
        letGo()
        #expect(Headless.isCancelled(await held.value))
    }

    @Test func aCallerWaitingForAnIdenticalRenderReturnsAtOnceWhenCancelled() async throws {
        // Two lanes: an identical request no longer waits behind the first in the queue; it waits for
        // the first itself (and then takes its diagram from the caches), and stops waiting when cancelled.
        let pool = pool("identical")
        let slow = SlowMeasurer(0, "identical", holdAt: 5)
        defer { slow.release() }
        let source = Headless.sequence()
        let cache = SceneCache(capacity: 8)
        let first = Task {
            await HeadlessRender.render(source, slow, Headless.style, Headless.transcript, limits: Headless.generous, cache: cache, pool: pool)
        }
        try await Headless.waitFor("the first render to hold a lane") { slow.isHeld }
        let second = Task {
            await HeadlessRender.render(source, slow, Headless.style, Headless.transcript, limits: Headless.generous, cache: cache, pool: pool)
        }
        try await Task.sleep(nanoseconds: 20_000_000)
        // It waits for the first, not on the free lane: nothing measured but the first's five.
        #expect(slow.calls == 5)
        #expect(pool.waitingCount == 0)
        second.cancel()
        #expect(Headless.isCancelled(await second.value))
        #expect(slow.calls == 5)
        first.cancel()
        slow.release()
        #expect(Headless.isCancelled(await first.value))
    }

    /// Many different diagrams through the views' pool at once, each also asked for twice at the same
    /// time, measured with CoreText, then drawn into images off the main thread: the same diagrams as
    /// one at a time. Run under Thread Sanitizer too (docs/testing.md).
    @Test func manyDiagramsAtOnceThroughThePoolAreTheDiagramsOneAtATime() async throws {
        let tag = UUID().uuidString.prefix(8)
        let sources = Self.stressSources.map { $0 + "\n%% stress \(tag)" }
        let measurer = TestSupport.measurer
        let style = MermaidStyle()
        let target = MermaidLayoutTarget.of(width: 358, adaptation: .adaptive)
        // One at a time, on this thread, each into a cache of its own: the reference sizes.
        var alone: [CGSize] = []
        for source in sources {
            guard case .ready(let d) = HeadlessRender.renderSync(source, measurer, style, target, cache: SceneCache(capacity: 1)) else {
                Issue.record("not ready alone: \(source.prefix(40))")
                return
            }
            alone.append(d.size)
        }
        let cache = SceneCache(capacity: 128)
        let jobs = Array(sources.indices) + Array(sources.indices)
        let results = await withTaskGroup(of: (Int, CGSize?, CGSize?).self) { group in
            for i in jobs {
                group.addTask {
                    guard case .ready(let d) = await HeadlessRender.render(sources[i], measurer, style, target, cache: cache) else { return (i, nil, nil) }
                    let diagram = MermaidDiagram(d.scene, d.diagnostics, drawing: DiagramDrawing(prepared: d.prepared, measuredWith: measurer), type: d.type)
                    let image = await diagram.image(style: style, dark: i % 2 == 0, scale: 1)
                    return (i, d.size, image.size)
                }
            }
            var all: [(Int, CGSize?, CGSize?)] = []
            for await r in group { all.append(r) }
            return all
        }
        #expect(results.count == jobs.count)
        for (i, size, image) in results {
            #expect(size == alone[i], "diagram \(i) differs at once: \(String(describing: size)) against \(alone[i])")
            let canvas = CGSize(width: max(1, alone[i].width.rounded(.up)), height: max(1, alone[i].height.rounded(.up)))
            #expect(image == canvas, "image \(i) is \(String(describing: image)), not \(canvas)")
        }
        #expect(RenderQueue.pool.mostAtOnce <= 2)
    }

    /// Diagrams of many families, each different.
    static let stressSources: [String] =
        TestSupport.samples.map(\.source) + [
            "sequenceDiagram\n  Alice->>Bob: Hello\n  Bob-->>Alice: Hi\n  loop Every minute\n    Alice->>Bob: Ping\n  end",
            "classDiagram\n  Animal <|-- Duck\n  Animal : +int age\n  Duck : +swim()",
            "stateDiagram-v2\n  [*] --> Still\n  Still --> Moving\n  Moving --> Crash\n  Crash --> [*]",
            "erDiagram\n  CUSTOMER ||--o{ ORDER : places\n  ORDER ||--|{ LINE-ITEM : contains",
            "pie title Pets\n  \"Dogs\" : 386\n  \"Cats\" : 85\n  \"Rats\" : 15",
            "gantt\n  title A Gantt Diagram\n  dateFormat YYYY-MM-DD\n  section Section\n  A task :a1, 2014-01-01, 30d\n  Another task :after a1, 20d",
            "journey\n  title My working day\n  section Go to work\n    Make tea: 5: Me\n    Go upstairs: 3: Me, Cat",
            "gitGraph\n  commit\n  branch develop\n  commit\n  checkout main\n  merge develop",
            "mindmap\n  root((mindmap))\n    Origins\n      Long history\n    Research\n      On effectiveness",
            "timeline\n  title History\n  2002 : LinkedIn\n  2004 : Facebook : Google\n  2005 : YouTube",
            "quadrantChart\n  title Reach\n  x-axis Low --> High\n  y-axis Low --> High\n  Campaign A: [0.3, 0.6]\n  Campaign B: [0.45, 0.23]",
            "xychart-beta\n  title Sales\n  x-axis [jan, feb, mar]\n  y-axis \"Revenue\" 0 --> 100\n  bar [50, 60, 70]\n  line [50, 60, 70]",
            "flowchart LR\n" + (0..<40).map { "  n\($0) --> n\($0 + 1)" }.joined(separator: "\n"),
            "sequenceDiagram\n" + (0..<60).map { "  A->>B: message \($0)" }.joined(separator: "\n"),
        ]
}
#endif
