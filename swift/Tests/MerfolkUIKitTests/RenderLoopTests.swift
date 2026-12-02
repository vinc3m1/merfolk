// The render loop's states on the iOS Simulator: a render the loop dropped while it hopped back to the
// main actor changes nothing (a cell reused then, or given a diagram, after the parse or the layout); a
// source whose parse ran out of time is tried again only on a restart or attach, and never once a newer
// source has come; a layout out of time is marked on its own content only, and a diagram from the caches
// clears the mark.
// Mirrors merfolk-android's MermaidRenderLoopTest.kt.
#if canImport(UIKit)
import Foundation
import os
import Testing
import UIKit
@_spi(Preview) import MerfolkCore
@_spi(Preview) @_spi(Internal) @testable import MerfolkUIKit

@MainActor
struct RenderLoopTests {
    /// What a test's callbacks saw, on the main actor.
    @MainActor
    final class Seen {
        var switched = false
        var states: [MermaidState] = []
    }

    /// A window with `view` pinned to its top, `width` wide, sized by Auto Layout.
    func host(_ view: UIView, width: CGFloat = 390) -> UIWindow {
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: width, height: 844))
        let root = UIViewController()
        window.rootViewController = root
        window.isHidden = false
        pin(view, in: root.view)
        window.layoutIfNeeded()
        return window
    }

    func pin(_ view: UIView, in parent: UIView) {
        view.translatesAutoresizingMaskIntoConstraints = false
        parent.addSubview(view)
        NSLayoutConstraint.activate([
            view.topAnchor.constraint(equalTo: parent.topAnchor),
            view.leadingAnchor.constraint(equalTo: parent.leadingAnchor),
            view.trailingAnchor.constraint(equalTo: parent.trailingAnchor),
        ])
    }

    /// The view out of its window and back, as a cell scrolled away and back, as wide as before.
    func reattach(_ view: UIView) throws {
        let parent = try #require(view.superview)
        view.removeFromSuperview()
        pin(view, in: parent)
        parent.layoutIfNeeded()
    }

    func waitUntil(_ seconds: Double = TestSupport.patience, _ condition: () -> Bool) async -> Bool {
        let deadline = Date().addingTimeInterval(seconds)
        while !condition() {
            if Date() > deadline { return false }
            try? await Task.sleep(nanoseconds: 10_000_000)
        }
        return true
    }

    /// Lets a render the view may have started get somewhere.
    func settle() async {
        try? await Task.sleep(nanoseconds: 300_000_000)
    }

    func isReady(_ view: MermaidUIView) -> Bool {
        if case .ready = view.state { return true }
        return false
    }

    func isFailed(_ state: MermaidState) -> Bool {
        if case .failed = state { return true }
        return false
    }

    func timedOut(_ view: MermaidUIView) async -> Bool {
        guard await waitUntil(TestSupport.patience, { isFailed(view.state) }), case .failed(let diagnostics, _) = view.state else { return false }
        return diagnostics.map(\.code) == [.tookTooLong]
    }

    func ids(_ d: MermaidDiagram?) -> [String] { d?.elements.map(\.id) ?? [] }

    func unique(_ source: String) -> String { source + "\n%% \(UUID().uuidString)\n" }

    /// Long enough that its parse and its layout each make more checks than the backstop's one in 64.
    let goodA = "flowchart TD\n  A[Alpha] --> B[Beta]\n  B --> C[Gamma]\n" + (0..<40).map { "  x\($0) --> x\($0 + 1)\n" }.joined()
    let other = "flowchart LR\n  P[Pear] --> Q[Quince]"

    /// A backstop whose CPU clock is 31 seconds on at every read: the first read at a check stops the render.
    var noTime: RenderLimits {
        let now = OSAllocatedUnfairLock<UInt64>(initialState: 0)
        return RenderLimits(workBudget: Control.defaultWorkBudget) {
            now.withLock { n in
                defer { n += 31_000_000_000 }
                return n
            }
        }
    }

    @Test func aRenderDroppedAsItHopsBackFromItsLayoutChangesNothing() async throws {
        let view = MermaidUIView()
        let window = host(view)
        defer { window.isHidden = true }
        let b = unique(other)
        let seen = Seen()
        // The layout is done and its result on its way to the main actor, which runs other work first:
        // the cell is reused for another message.
        view.renderHeldAtHop = { [weak view] hop in
            guard hop == .layout, !seen.switched, let view else { return }
            seen.switched = true
            view.setSource(b, contentID: "b")
        }
        view.onStateChange = { state in if seen.switched { seen.states.append(state) } }
        view.setSource(unique(goodA), contentID: "a")
        #expect(await waitUntil { seen.switched && isReady(view) })
        view.renderHeldAtHop = nil
        // The new message is laid out and shown; the old diagram never is.
        #expect(ids(view.diagram).contains("node:P"), "\(view.state)")
        #expect(!seen.states.contains { ids($0.diagram).contains("node:A") }, "the previous message's diagram was shown")
    }

    @Test func aParseDroppedAsItHopsBackChangesNothing() async throws {
        let view = MermaidUIView()
        let window = host(view)
        defer { window.isHidden = true }
        let b = unique(other)
        let seen = Seen()
        // The parse ran out of time, and on its way back the cell is reused for another message.
        view.renderLimits = noTime
        view.renderHeldAtHop = { [weak view] hop in
            guard hop == .parse, !seen.switched, let view else { return }
            seen.switched = true
            view.renderLimits = .standard
            view.setSource(b, contentID: "b")
        }
        view.onStateChange = { state in if seen.switched { seen.states.append(state) } }
        view.setSource(unique(goodA), contentID: "a")
        #expect(await waitUntil { seen.switched && isReady(view) })
        view.renderHeldAtHop = nil
        view.onStateChange = nil
        #expect(ids(view.diagram).contains("node:P"), "\(view.state)")
        #expect(!seen.states.contains { isFailed($0) }, "the previous message's failure was shown: \(seen.states)")
        // Back in a window: the previous message's source is not tried again for this one.
        let renders = view.renderCount
        try reattach(view)
        #expect(view.renderCount == renders)
        await settle()
        #expect(ids(view.diagram).contains("node:P"))
    }

    /// A render cancelled by a detach after its stream took the source, before the main actor heard of
    /// the parse (a busy main queue, a row scrolled off at that moment): back in its window, the view
    /// takes the same source from the parse cache, which the stream finds unchanged. The loop had no
    /// request then, started no render and kept the placeholder for good. Mirrors merfolk-android's
    /// `MermaidViewContentTest.aRenderCancelledAfterItsParseIsDrawnWhenTheViewIsBack`.
    @Test func aRenderCancelledAfterItsParseIsDrawnWhenTheViewIsBack() async throws {
        let view = MermaidUIView()
        // Caches of the test's own, which the other suites can neither evict nor clear.
        let caches = TestSupport.ownCaches()
        view.renderCaches = caches
        let window = host(view)
        defer { window.isHidden = true }
        let parent = try #require(view.superview)
        let source = unique("flowchart TD\n  A[Alpha] --> B[Beta] --> C[Gamma]")
        let seen = Seen()
        // The parse is done and on its way back to the main actor, which runs other work first: the row
        // scrolls off.
        view.renderHeldAtHop = { [weak view] hop in
            guard hop == .parse, !seen.switched, let view else { return }
            seen.switched = true
            view.removeFromSuperview()
        }
        view.setSource(source)
        #expect(await waitUntil { seen.switched && !view.isRenderInFlight })
        view.renderHeldAtHop = nil
        #expect(RenderPipeline.cachedParse(source, in: caches.parses) != nil, "the parse is not in the cache")
        guard case .placeholder = view.state else {
            Issue.record("not a placeholder: \(view.state)")
            return
        }
        // Back: drawn.
        pin(view, in: parent)
        parent.layoutIfNeeded()
        #expect(await waitUntil { isReady(view) }, "still \(view.state)")
        #expect(ids(view.diagram).contains("node:C"))
    }

    @Test(arguments: [RenderHop.parse, RenderHop.layout])
    func aRenderInFlightForAnOlderSourceNeverReplacesAGivenDiagram(hop: RenderHop) async throws {
        // The diagram to give: another view's.
        let row = MermaidUIView()
        let rowWindow = host(row)
        row.setSource(unique(goodA))
        #expect(await waitUntil { isReady(row) })
        rowWindow.isHidden = true
        let d = try #require(row.diagram)
        let view = MermaidUIView()
        let window = host(view)
        defer { window.isHidden = true }
        let seen = Seen()
        // The older source's parse, or its layout, is done and on its way back to the main actor, which
        // runs other work first: the host gives the view a diagram.
        view.renderHeldAtHop = { [weak view] at in
            guard at == hop, !seen.switched, let view else { return }
            seen.switched = true
            view.setDiagram(d)
        }
        view.onStateChange = { state in if seen.switched { seen.states.append(state) } }
        view.setSource(unique(other))
        #expect(await waitUntil { seen.switched })
        await settle()
        view.renderHeldAtHop = nil
        // The given diagram stays, and nothing else was shown.
        #expect(view.diagram === d, "\(view.state)")
        #expect(isReady(view))
        #expect(seen.states.count == 1, "\(seen.states)")
        #expect(view.renderCount == 1)
    }

    @Test(arguments: ["reattach", "restart"])
    func aSourceThatRanOutOfTimeNeverComesBackOverANewerOne(way: String) async throws {
        let view = MermaidUIView()
        let window = host(view)
        defer { window.isHidden = true }
        // A complete source whose parse runs out of time.
        view.renderLimits = noTime
        let old = unique(goodA)
        view.setSource(old)
        #expect(await timedOut(view))
        // The same content goes on, with time again: the newer source draws.
        view.renderLimits = .standard
        let newer = old + "  C --> D[Delta]\n"
        view.setSource(newer)
        #expect(await waitUntil { isReady(view) })
        let drawn = try #require(view.diagram)
        #expect(ids(drawn).contains("node:D"))
        let renders = view.renderCount
        if way == "reattach" {
            try reattach(view)
            // Nothing to parse again: the old source is not tried again.
            #expect(view.renderCount == renders)
            await settle()
            #expect(view.diagram === drawn)
        } else {
            // A new text size lays out the newer source again, not the old one.
            view.contentSizeCategoryOverride = .extraLarge
            #expect(await waitUntil { isReady(view) && view.diagram !== drawn })
            await settle()
            #expect(ids(view.diagram).contains("node:D"))
        }
        // And the newer source again is nothing new.
        let after = view.renderCount
        view.setSource(newer)
        #expect(view.renderCount == after)
        #expect(ids(view.diagram).contains("node:D"))
    }

    @Test func theSameSourceAgainAfterItRanOutOfTimeIsNotParsedAgainUntilARestart() async throws {
        let view = MermaidUIView()
        let window = host(view)
        defer { window.isHidden = true }
        view.renderLimits = noTime
        let source = unique(goodA)
        view.setSource(source)
        #expect(await timedOut(view))
        let renders = view.renderCount
        // SwiftUI sets the source on every update: nothing new, so no new parse of up to 2 s.
        view.setSource(source)
        view.setSource(source)
        #expect(view.renderCount == renders)
        #expect(isFailed(view.state))
        // Tried again on the next restart, with time again.
        view.renderLimits = .standard
        view.contentSizeCategoryOverride = .extraLarge
        #expect(await waitUntil { isReady(view) })
    }

    /// A CPU clock that jumps past the backstop at each read once `slow` is set: the layout runs out of time.
    func slowLayout(_ view: MermaidUIView, _ slow: OSAllocatedUnfairLock<Bool>) {
        let offset = OSAllocatedUnfairLock<UInt64>(initialState: 0)
        view.renderLimits = RenderLimits(workBudget: Control.defaultWorkBudget) {
            let extra = offset.withLock { o in
                if slow.withLock({ $0 }) { o += 31_000_000_000 }
                return o
            }
            return ThreadCPUTime.now() + extra
        }
    }

    /// Draws `source` in `view` (in a window as wide as the test's), so its parse and scene are in the
    /// view's caches.
    func draw(_ source: String, in view: MermaidUIView) async {
        view.setSource("")
        view.setSource(source)
        #expect(await waitUntil { isReady(view) })
    }

    @Test func aLayoutOutOfTimeMarksItsOwnContentNotTheContentItsHostSwitchedTo() async throws {
        let cached = unique(other)
        let first = MermaidUIView()
        let firstWindow = host(first)
        defer { firstWindow.isHidden = true }
        await draw(cached, in: first)
        let view = MermaidUIView()
        let window = host(view)
        defer { window.isHidden = true }
        let slow = OSAllocatedUnfairLock(initialState: false)
        slowLayout(view, slow)
        let seen = Seen()
        view.onStateChange = { [weak view] state in
            guard !seen.switched, let view else { return }
            switch state {
            case .placeholder:
                // The placeholder with the parse's estimate shows between the parse and the layout.
                slow.withLock { $0 = true }
            case .failed:
                // The host moves the cell to another message as soon as the first fails.
                seen.switched = true
                slow.withLock { $0 = false }
                view.setSource(cached)
            case .ready:
                break
            }
        }
        view.setSource(unique(goodA))
        #expect(await waitUntil { seen.switched && isReady(view) })
        let shown = try #require(view.diagram)
        #expect(ids(shown).contains("node:P"))
        let renders = view.renderCount
        view.onStateChange = { state in seen.states.append(state) }
        // Back in a window: the other content's layout ran out of time, not this one's, so nothing is laid out again.
        try reattach(view)
        await settle()
        #expect(seen.states.isEmpty, "laid out again: \(seen.states)")
        #expect(view.diagram === shown)
        #expect(view.renderCount == renders)
    }

    @Test func aDiagramFromTheCachesClearsALayoutThatRanOutOfTime() async throws {
        // Both views on caches of the test's own, which the other suites can neither evict nor clear.
        let caches = TestSupport.ownCaches()
        let cached = unique(other)
        let first = MermaidUIView()
        first.renderCaches = caches
        let firstWindow = host(first)
        defer { firstWindow.isHidden = true }
        let view = MermaidUIView()
        view.renderCaches = caches
        let window = host(view)
        defer { window.isHidden = true }
        let slow = OSAllocatedUnfairLock(initialState: false)
        slowLayout(view, slow)
        view.onStateChange = { state in
            if case .placeholder = state { slow.withLock { $0 = true } }
        }
        view.setSource(unique(goodA), contentID: "doc")
        #expect(await timedOut(view))
        view.onStateChange = nil
        slow.withLock { $0 = false }
        // The same document, now a source seen before: drawn from the caches, no render.
        await draw(cached, in: first)
        let renders = view.renderCount
        view.setSource(cached, contentID: "doc")
        #expect(isReady(view), "not from the caches: \(view.state)")
        #expect(view.renderCount == renders)
        let shown = try #require(view.diagram)
        let seen = Seen()
        view.onStateChange = { state in seen.states.append(state) }
        // Back in a window: what is on screen is the cached diagram, not a layout out of time.
        try reattach(view)
        await settle()
        #expect(seen.states.isEmpty, "laid out again: \(seen.states)")
        #expect(view.diagram === shown)
        #expect(view.renderCount == renders)
    }

    typealias Pending = MermaidRenderLoop.Pending
    typealias SourceUpdate = MermaidRendering.SourceUpdate

    func waiting(_ p: Pending) -> SourceUpdate? {
        let u = p.waiting
        #expect(u != nil, "not waiting: \(p)")
        return u
    }

    @Test func aDroppedRenderPassesTheEndOfItsStreamToTheSourceThatWaits() throws {
        // Streaming text, then a complete source the stream never took, then more streaming text: the
        // render in flight takes that, which ends its stream.
        let taken = try #require(waiting(Pending.empty.given("flowchart LR\n  a", isComplete: true).given("flowchart LR\n  a --> b", isComplete: false)))
        #expect(taken.afterComplete)
        let parsing = Pending.parsing(taken, next: nil).given("flowchart LR\n  a --> b --> c", isComplete: false)
        guard case .parsing(_, let next) = parsing else {
            Issue.record("not parsing: \(parsing)")
            return
        }
        #expect(next?.afterComplete == false)
        // Dropped before its stream took it (a detach): the source that waits ends the stream instead.
        let back = try #require(waiting(parsing.dropped()))
        #expect(back.source == "flowchart LR\n  a --> b --> c")
        #expect(back.afterComplete, "the end of the stream was lost")
        // A complete source dropped ends it too; a streaming one with nothing before it does not.
        let complete = Pending.parsing(
            SourceUpdate(source: "x", isComplete: true, afterComplete: false), next: SourceUpdate(source: "xy", isComplete: false, afterComplete: false)
        )
        #expect(waiting(complete.dropped())?.afterComplete == true)
        let streaming = Pending.parsing(
            SourceUpdate(source: "x", isComplete: false, afterComplete: false), next: SourceUpdate(source: "xy", isComplete: false, afterComplete: false)
        )
        #expect(waiting(streaming.dropped())?.afterComplete == false)
    }

    @Test func aNewerSourceMakesOneThatRanOutOfTimeObsolete() {
        let old = SourceUpdate(source: "flowchart LR\n  a --> b\n", isComplete: true, afterComplete: false)
        let timedOut = Pending.parsing(old, next: nil).parsed(timedOut: true)
        guard case .timedOut = timedOut else {
            Issue.record("not out of time: \(timedOut)")
            return
        }
        // Tried again on attach or a restart while it is the newest.
        #expect(waiting(timedOut.retried())?.source == old.source)
        #expect(waiting(timedOut.dropped())?.source == old.source)
        // A newer source replaces it: it never comes back.
        let newer = timedOut.given("flowchart LR\n  a --> b --> c\n", isComplete: true)
        #expect(waiting(newer)?.source == "flowchart LR\n  a --> b --> c\n")
        #expect(waiting(newer.retried())?.source == "flowchart LR\n  a --> b --> c\n")
        // One that came while it was parsing replaces it the same way.
        let meanwhile = Pending.parsing(old, next: nil).given("flowchart LR\n  a --> b --> d\n", isComplete: true).parsed(timedOut: true)
        #expect(waiting(meanwhile)?.source == "flowchart LR\n  a --> b --> d\n")
    }
}
#endif
