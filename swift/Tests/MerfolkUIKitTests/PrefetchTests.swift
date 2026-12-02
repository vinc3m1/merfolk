// MermaidPrefetch (list defaults design, section 3): a prefetched diagram is ready on its view's first
// frame with no render, only for the key the view uses; a cancelled one caches nothing; and prefetches
// run below the views' renders: a visible render given after 20 of them starts before them, also with
// the other lane busy, and prefetches never take both lanes. The Android tests are PrefetchTest.kt. Each
// test has caches of its own, so the other suites, rendering meanwhile, can neither evict nor clear what
// it reads back, and its prefetches run on a pool of its own: on the views' pool a prefetch waits, by
// design, until no view's render does, and the other suites' views keep renders waiting there for as long
// as they run (with the test process in background policy on a loaded Mac, longer than
// TestSupport.patience, so a prefetch there never ran in the time the test gave it).
#if canImport(UIKit)
import Foundation
import os
import Testing
import UIKit
@_spi(Preview) import MerfolkCore
@_spi(Preview) @_spi(Internal) @testable import MerfolkUIKit

@MainActor
struct PrefetchTests {
    func waitUntil(_ seconds: Double = TestSupport.patience, _ condition: () -> Bool) async -> Bool {
        let deadline = Date().addingTimeInterval(seconds)
        while !condition() {
            if Date() > deadline { return false }
            try? await Task.sleep(nanoseconds: 10_000_000)
        }
        return true
    }

    func unique(_ nodes: Int = 3) -> String {
        "flowchart TD\n" + (0..<(nodes - 1)).map { "  n\($0)[Step \($0)] --> n\($0 + 1)[Step \($0 + 1)]" }.joined(separator: "\n") + "\n%% \(UUID().uuidString)\n"
    }

    /// A window 390 points wide with `view` pinned across its top, laid out.
    func host(_ view: UIView) -> UIWindow {
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        let root = UIViewController()
        window.rootViewController = root
        view.translatesAutoresizingMaskIntoConstraints = false
        root.view.addSubview(view)
        NSLayoutConstraint.activate([
            view.topAnchor.constraint(equalTo: root.view.topAnchor),
            view.leadingAnchor.constraint(equalTo: root.view.leadingAnchor),
            view.trailingAnchor.constraint(equalTo: root.view.trailingAnchor),
        ])
        window.isHidden = false
        window.layoutIfNeeded()
        return window
    }

    /// A view with `caches`, laid out 390 points wide in a window, then given `source`: its first frame.
    func firstFrame(_ source: String, _ caches: RenderCaches) -> (MermaidUIView, UIWindow) {
        let view = MermaidUIView()
        view.renderCaches = caches
        let window = host(view)
        view.setSource(source)
        return (view, window)
    }

    func prefetch(_ source: String, caches: RenderCaches, width: Double = 390, style: MermaidStyle = MermaidStyle(), zoom: MermaidZoom = .inline, pool: RenderPool) -> MermaidPrefetch {
        MermaidPrefetch.start(source, width: width, contentSizeCategory: .large, style: style, zoom: zoom, options: MermaidOptions(), caches: caches, pool: pool)
    }

    func isReady(_ view: MermaidUIView) -> Bool {
        if case .ready = view.state { return true }
        return false
    }

    @Test func aPrefetchedDiagramIsReadyOnItsViewsFirstFrameWithNoRender() async throws {
        let caches = TestSupport.ownCaches()
        let pool = RenderPool(lanes: RenderQueue.laneCount, label: "test.prefetch.ready")
        let source = unique()
        let p = prefetch(source, caches: caches, pool: pool)
        #expect(await waitUntil { p.finished })
        #expect(p.started)
        let (view, window) = firstFrame(source, caches)
        defer { window.isHidden = true }
        #expect(isReady(view), "ready on the first frame: \(view.state)")
        #expect(view.renderCount == 0)
    }

    @Test func aPrefetchWithOtherSettingsThanTheViewsDoesNotWarmIt() async throws {
        let caches = TestSupport.ownCaches()
        let pool = RenderPool(lanes: RenderQueue.laneCount, label: "test.prefetch.keys")
        // The readable floor plans the adaptive layout: another one is another key. So are another font
        // size and another width class.
        var floor = MermaidZoom.inline
        floor.minTextSize = 13
        let sources = [unique(), unique(), unique()]
        let prefetches = [
            prefetch(sources[0], caches: caches, zoom: floor, pool: pool),
            prefetch(sources[1], caches: caches, style: MermaidStyle(fontSize: 16), pool: pool),
            prefetch(sources[2], caches: caches, width: 200, pool: pool),
        ]
        #expect(await waitUntil { prefetches.allSatisfy { $0.finished } })
        for source in sources {
            let (view, window) = firstFrame(source, caches)
            #expect(!isReady(view))
            #expect(await waitUntil { isReady(view) })
            #expect(view.renderCount == 1)
            window.isHidden = true
        }
        // The view's own: the same settings, at any width in its class.
        let same = unique()
        let p = prefetch(same, caches: caches, width: 385, pool: pool)
        #expect(await waitUntil { p.finished })
        let (view, window) = firstFrame(same, caches)
        #expect(isReady(view) && view.renderCount == 0)
        window.isHidden = true
    }

    @Test func aCancelledPrefetchNeverRunsAndCachesNothing() async throws {
        let caches = TestSupport.ownCaches()
        let pool = RenderPool(lanes: RenderQueue.laneCount, label: "test.prefetch.cancel")
        // A prefetch holds the prefetches' lane.
        let held = HeldPrefetch()
        held.give(to: pool)
        #expect(held.waitUntilStarted())
        let source = unique()
        let p = prefetch(source, caches: caches, pool: pool)
        p.cancel()
        held.finish()
        #expect(await waitUntil { p.finished })
        #expect(!p.started, "it never ran")
        let (view, window) = firstFrame(source, caches)
        defer { window.isHidden = true }
        #expect(!isReady(view))
        #expect(await waitUntil { isReady(view) })
        #expect(view.renderCount == 1)
    }

    @Test func aVisibleRenderGivenAfterTwentyPrefetchesStartsBeforeThem() async throws {
        let caches = TestSupport.ownCaches()
        let pool = RenderPool(lanes: RenderQueue.laneCount, label: "test.prefetch.order")
        // The first prefetch holds its lane; twenty more wait behind it.
        let held = HeldPrefetch()
        held.give(to: pool)
        #expect(held.waitUntilStarted())
        let prefetches = (0..<20).map { prefetch(unique(2 + $0 % 4), caches: caches, pool: pool) }
        #expect(pool.waitingPrefetches == 20)
        // A view's render, as the views give theirs (RenderQueue.run): on the free lane, at once.
        let rc = RenderControl()
        let ran = await RenderQueue.run(rc, pool: pool) { prefetches.filter { $0.started }.count }
        #expect(ran == 0, "none of the 20 prefetches started before it")
        held.finish()
        #expect(await waitUntil { prefetches.allSatisfy { $0.finished } })
        #expect(prefetches.allSatisfy { $0.started })
        #expect(pool.mostPrefetchesAtOnce == 1, "prefetches never take both lanes")
    }

    @Test func withBothLanesBusyAVisibleRenderStillGoesAheadOfTheWaitingPrefetches() async throws {
        let pool = RenderPool(lanes: RenderQueue.laneCount, label: "test.prefetch.busy")
        let order = OSAllocatedUnfairLock(initialState: [String]())
        // One lane runs a view's render, the other a prefetch; twenty prefetches wait.
        let visible = HeldWork()
        visible.give(to: pool)
        let held = HeldPrefetch()
        held.give(to: pool)
        #expect(visible.waitUntilStarted() && held.waitUntilStarted())
        for i in 0..<20 { pool.async(priority: .prefetch) { order.withLock { $0.append("prefetch \(i)") } } }
        pool.async { order.withLock { $0.append("visible") } }
        #expect(pool.waitingCount == 1 && pool.waitingPrefetches == 20)
        // The prefetch's lane frees first: it takes the visible render, not the next prefetch.
        held.finish()
        #expect(await waitUntil { order.withLock { $0.count } == 21 })
        #expect(order.withLock { $0.first } == "visible")
        #expect(order.withLock { Array($0.dropFirst()) } == (0..<20).map { "prefetch \($0)" }, "the prefetches in their order")
        visible.finish()
        #expect(pool.mostPrefetchesAtOnce == 1)
    }

    @Test func aPrefetchGivenWhileOneRunsWaitsForItsLaneAndLeavesTheOtherFree() async throws {
        let pool = RenderPool(lanes: RenderQueue.laneCount, label: "test.prefetch.one")
        let held = HeldPrefetch()
        held.give(to: pool)
        #expect(held.waitUntilStarted())
        let second = HeldPrefetch()
        second.give(to: pool)
        // A lane is idle, but a prefetch runs: the second waits for that one's lane.
        try? await Task.sleep(nanoseconds: 50_000_000)
        #expect(!second.started && pool.waitingPrefetches == 1)
        held.finish()
        #expect(second.waitUntilStarted())
        second.finish()
        #expect(pool.mostPrefetchesAtOnce == 1)
    }
}

/// A prefetch-priority piece of pool work that says when it starts and runs until it is let go.
final class HeldPrefetch: Sendable {
    private let startedSignal = DispatchSemaphore(value: 0)
    private let gate = DispatchSemaphore(value: 0)
    private let flags = OSAllocatedUnfairLock(initialState: false)

    var started: Bool { flags.withLock { $0 } }

    func give(to pool: RenderPool) {
        pool.async(priority: .prefetch) {
            self.flags.withLock { $0 = true }
            self.startedSignal.signal()
            self.gate.wait()
        }
    }

    func waitUntilStarted() -> Bool { startedSignal.wait(timeout: .now() + TestSupport.patience) == .success }

    func finish() { gate.signal() }
}
#endif
