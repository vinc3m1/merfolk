// MermaidUIView's render loop on the iOS Simulator: content identity (a reused cell never shows, reads out
// or taps the previous diagram; an edit keeps its last good one), the parse off the main thread with a
// cached first frame, the work budget and the backstop, taps on pinned labels, culling, the bounded error message, no
// full-size backing stores for a very tall diagram, Dynamic Type through a trait override (and the iOS 16
// trait rule), a layout out of time laid out again, the host's background colour, taps on a Gantt
// chart's pinned column, and a given diagram (setDiagram and the SwiftUI MermaidView(diagram:): ready at
// once with no render and the row's pixels, replaced by a later source). Mirrors
// merfolk-android's MermaidViewContentTest.kt and merfolk-compose's MermaidContentTest.kt.
#if canImport(UIKit)
import Foundation
import os
import SwiftUI
import Testing
import UIKit
@_spi(Preview) import MerfolkCore
@_spi(Preview) @_spi(Internal) @testable import MerfolkUIKit
@testable import MerfolkSwiftUI

@MainActor
struct ContentIdentityTests {
    /// A window with `view` pinned to its top, `width` wide, sized by Auto Layout.
    func host(_ view: UIView, width: CGFloat = 390) -> UIWindow {
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: width, height: 844))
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

    func waitUntil(_ seconds: Double = TestSupport.patience, _ condition: () -> Bool) async -> Bool {
        let deadline = Date().addingTimeInterval(seconds)
        while !condition() {
            if Date() > deadline { return false }
            try? await Task.sleep(nanoseconds: 10_000_000)
        }
        return true
    }

    func isReady(_ view: MermaidUIView) -> Bool {
        if case .ready = view.state { return true }
        return false
    }

    func isFailed(_ view: MermaidUIView) -> Bool {
        if case .failed = view.state { return true }
        return false
    }

    func unique(_ source: String) -> String { source + "\n%% \(UUID().uuidString)\n" }

    let goodA = "flowchart TD\n  A[Alpha] --> B[Beta]\n  B --> C[Gamma]"

    /// The centre of `element` in view points.
    func centre(_ view: MermaidUIView, _ element: MermaidElement) throws -> CGPoint {
        let fit = try #require(view.diagramFit())
        let r = fit.toView(element.frame)
        return CGPoint(x: r.midX, y: r.midY)
    }

    /// Diagram point (`x`, `y`) in view points, as `fit` places the diagram.
    func viewPoint(_ fit: DiagramFit, _ x: Double, _ y: Double) -> CGPoint {
        CGPoint(x: fit.offsetX + CGFloat(x) * fit.scale, y: fit.offsetY + CGFloat(y) * fit.scale)
    }

    func accessibilityChildren(_ view: MermaidUIView) -> Int { (view.accessibilityElements ?? []).count }

    @Test func aReusedCellNeverShowsOrTapsThePreviousDiagram() async throws {
        let view = MermaidUIView()
        var taps: [MermaidTapEvent] = []
        view.onTap = { taps.append($0) }
        let window = host(view)
        defer { window.isHidden = true }
        view.setSource(unique(goodA))
        #expect(await waitUntil { isReady(view) })
        window.layoutIfNeeded()
        let a = try #require(view.diagram?.elements.first { $0.id == "node:A" })
        let point = try centre(view, a)
        #expect(view.element(at: point, tolerance: 12)?.id == "node:A")
        #expect(accessibilityChildren(view) > 0)
        // Bound to an unrelated message whose diagram is broken: A goes on this turn, before any render.
        view.setSource(unique("venn-beta\n"))
        #expect(view.diagram == nil, "the previous diagram is gone at once")
        if case .placeholder = view.state {} else { Issue.record("not a placeholder: \(view.state)") }
        #expect(view.element(at: point, tolerance: 12) == nil, "no tap reaches the previous diagram")
        #expect(accessibilityChildren(view) == 0)
        #expect(view.accessibilityLabel == nil)
        // Once B has failed, still nothing of A: not behind the error, not read out, not tapped.
        #expect(await waitUntil { isFailed(view) })
        guard case .failed(_, let lastGood) = view.state else { return }
        #expect(lastGood == nil)
        #expect(view.element(at: point, tolerance: 12) == nil)
        #expect(accessibilityChildren(view) == 0)
        #expect(view.accessibilityLabel?.hasPrefix("Diagram error. MF1001") == true)
        #expect(taps.isEmpty)
    }

    @Test func anEditToAnIncompleteSourceKeepsItsLastGoodDiagram() async throws {
        let view = MermaidUIView()
        let window = host(view)
        defer { window.isHidden = true }
        let source = unique(goodA)
        view.setSource(source)
        #expect(await waitUntil { isReady(view) })
        let good = try #require(view.diagram)
        // The text goes on with a statement that is not finished yet: what is drawn stays.
        let incomplete = source + "  C --> D[\"op"
        view.setSource(incomplete, isComplete: false)
        #expect(view.diagram === good)
        #expect(await waitUntil { view.diagram?.isPartial == true })
        let shownBefore = try #require(view.diagram)
        #expect(shownBefore.elements.map(\.id) == good.elements.map(\.id))
        // The text goes on into an error (past the edge limit): the same content, so A stays behind the error.
        view.setSource(incomplete + "\"]\n" + (0...500).map { "  e\($0) --> f\($0)\n" }.joined())
        #expect(await waitUntil { isFailed(view) })
        guard case .failed(let diagnostics, let lastGood) = view.state else { return }
        #expect(diagnostics.first { $0.severity == .error }?.code == .tooManyEdges)
        #expect(lastGood === shownBefore)
        window.layoutIfNeeded()
        let a = try #require(lastGood?.elements.first { $0.id == "node:A" })
        #expect(view.element(at: try centre(view, a), tolerance: 12)?.id == "node:A")
        #expect(accessibilityChildren(view) > 0)
    }

    @Test func aContentIDKeepsTheLastGoodDiagramAcrossAnEditInTheMiddle() async throws {
        let view = MermaidUIView()
        let window = host(view)
        defer { window.isHidden = true }
        let source = unique(goodA)
        view.setSource(source, contentID: "doc-1")
        #expect(await waitUntil { isReady(view) })
        let good = try #require(view.diagram)
        // An edit in the middle that breaks it: with the id, still the same document.
        let broken = source.replacingOccurrences(of: "flowchart TD", with: "flowchar TD")
        view.setSource(broken, contentID: "doc-1")
        #expect(view.diagram === good)
        #expect(await waitUntil { isFailed(view) })
        #expect(view.diagram === good)
        // Another id is other content, even with the same text.
        view.setSource(broken, contentID: "doc-2")
        #expect(view.diagram == nil)
        #expect(await waitUntil { isFailed(view) })
        #expect(view.diagram == nil)
        #expect(view.contentID == AnyHashable("doc-2"))
        // Cleared for reuse: nothing at all.
        view.clear()
        if case .placeholder = view.state {} else { Issue.record("not a placeholder") }
        #expect(view.source.isEmpty)
        #expect(view.contentID == nil)
    }

    @Test func theSwiftUIViewNeverShowsThePreviousContent() async throws {
        let model = SourceModel()
        model.source = unique(goodA)
        var states: [MermaidState] = []
        let root = SourceHost(model: model).onMermaidStateChange { states.append($0) }
        let controller = UIHostingController(rootView: root)
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        window.rootViewController = controller
        window.isHidden = false
        defer { window.isHidden = true }
        #expect(await waitUntil { if case .ready = states.last { true } else { false } })
        let a = states.last?.diagram
        let before = states.count
        model.source = unique("venn-beta\n")
        #expect(await waitUntil { if case .failed = states.last { true } else { false } })
        let after = states[before...]
        #expect(after.allSatisfy { $0.diagram == nil || $0.diagram !== a })
        guard case .failed(_, nil) = states.last else {
            Issue.record("the previous diagram is kept: \(String(describing: states.last))")
            return
        }
        // The same text going on into an error: the same content, so its diagram stays.
        let good = unique(goodA)
        model.source = good
        #expect(await waitUntil { if case .ready = states.last { true } else { false } })
        model.source = good + (0...500).map { "  e\($0) --> f\($0)\n" }.joined()
        #expect(await waitUntil { if case .failed = states.last { true } else { false } })
        guard case .failed(_, let kept) = states.last else { return }
        #expect(kept?.elements.contains { $0.id == "node:A" } == true)
    }

    @Test func theParseRunsOffTheMainThreadAndASourceSeenBeforeDrawsOnItsFirstFrame() async throws {
        // Both views on caches of the test's own: in the shared ones, other suites' parses and
        // ParseCacheTests' clears can drop this source's parse at any moment, even between the first
        // view's parse and its diagram on screen.
        let caches = TestSupport.ownCaches()
        let source = unique(goodA)
        let first = MermaidUIView()
        first.renderCaches = caches
        let window = host(first)
        defer { window.isHidden = true }
        first.setSource(source)
        // setSource returned without parsing: the render parses, on the render queue.
        #expect(!caches.parses.contains(SourceKey(source: source)))
        if case .placeholder = first.state {} else { Issue.record("not a placeholder: \(first.state)") }
        #expect(await waitUntil { isReady(first) })
        #expect(first.renderCount == 1)
        #expect(caches.parses.contains(SourceKey(source: source)))
        #expect(!RenderPipeline.hasParse(source), "the shared parse cache is not the view's")
        // A second cell with the same source: from the parse and scene caches, no render at all.
        let second = MermaidUIView()
        second.renderCaches = caches
        second.setSource(source)
        _ = second.sizeThatFits(CGSize(width: 390, height: CGFloat.infinity))
        #expect(isReady(second), "ready when sized: \(second.state)")
        #expect(second.renderCount == 0)
        #expect(second.diagram?.elements.map(\.id) == first.diagram?.elements.map(\.id))
    }

    /// A flowchart of `n` links: its parse and its layout each make more checks than the backstop's one in 64.
    func chain(_ n: Int, _ tag: String) -> String { "flowchart TD\n" + (0..<n).map { "  \(tag)\($0) --> \(tag)\($0 + 1)\n" }.joined() }

    /// A backstop whose CPU clock is 31 seconds on at every read once `slow` holds: the next read at a check stops the render.
    func backstop(_ slow: @escaping @Sendable () -> Bool = { true }) -> RenderLimits {
        let offset = OSAllocatedUnfairLock<UInt64>(initialState: 0)
        return RenderLimits(workBudget: Control.defaultWorkBudget) {
            let extra = offset.withLock { o in
                if slow() { o += 31_000_000_000 }
                return o
            }
            return ThreadCPUTime.now() + extra
        }
    }

    @Test func aRenderTheBackstopStopsFailsWithMF3014AndIsTriedAgainOnARestart() async throws {
        let view = MermaidUIView()
        let window = host(view)
        defer { window.isHidden = true }
        view.renderLimits = backstop()
        let source = unique(chain(80, "bk"))
        view.setSource(source)
        #expect(await waitUntil { isFailed(view) })
        guard case .failed(let diagnostics, _) = view.state else { return }
        #expect(diagnostics.map(\.code) == [.tookTooLong])
        #expect(view.state.message?.hasPrefix("MF3014: This diagram took too long to draw on this device") == true)
        // Never cached: the device's time, not the diagram's.
        #expect(!RenderPipeline.hasParse(source))
        // With time again, a restart (a new text size) draws it.
        view.renderLimits = .standard
        view.contentSizeCategoryOverride = .extraLarge
        #expect(await waitUntil { isReady(view) })
    }

    @Test func aStreamStopsTryingPrefixesOverTheBudgetUntilItHasGrownByHalfOrIsComplete() async throws {
        let view = MermaidUIView()
        let window = host(view)
        defer { window.isHidden = true }
        // Enough for the first lines, not for the rest.
        view.renderLimits = RenderLimits(workBudget: 2_000)
        var text = unique("flowchart TD\n  s0 --> s1\n")
        view.setSource(text, isComplete: false)
        #expect(await waitUntil { view.diagram != nil && !view.isRenderInFlight })
        let first = try #require(view.diagram)
        var i = 1
        // Grow the stream until a prefix runs out of the budget: the last good diagram stays.
        while true {
            let before = view.renderCount
            text += "  s\(i) --> s\(i + 1)\n"
            i += 1
            view.setSource(text, isComplete: false)
            #expect(await waitUntil { view.renderCount > before && !view.isRenderInFlight })
            guard case .ready = view.state else {
                Issue.record("streaming errors wait: \(view.state)")
                return
            }
            if view.diagram?.elements.contains(where: { $0.id == "node:s\(i)" }) != true { break }
            if i >= 400 {
                Issue.record("never over the budget")
                return
            }
        }
        let over = text.utf16.count
        #expect(view.diagram !== first)
        // Longer prefixes, short of half as long again, are not tried.
        let renders = view.renderCount
        while (text.utf16.count + 20) * 2 < over * 3 {
            text += "  s\(i) --> s\(i + 1)\n"
            i += 1
            view.setSource(text, isComplete: false)
        }
        try? await Task.sleep(nanoseconds: 300_000_000)
        #expect(view.renderCount == renders)
        if case .ready = view.state {} else { Issue.record("not the last good diagram: \(view.state)") }
        // Half as long again: tried, and still over, the last good diagram stays.
        while text.utf16.count * 2 < over * 3 {
            text += "  s\(i) --> s\(i + 1)\n"
            i += 1
        }
        view.setSource(text, isComplete: false)
        #expect(await waitUntil { view.renderCount > renders && !view.isRenderInFlight })
        if case .ready = view.state {} else { Issue.record("not the last good diagram: \(view.state)") }
        let tried = view.renderCount
        // Complete: rendered, and over the budget it fails with MF3004.
        view.setSource(text, isComplete: true)
        #expect(await waitUntil { isFailed(view) })
        #expect(view.renderCount > tried)
        guard case .failed(let diagnostics, _) = view.state else { return }
        #expect(diagnostics.last?.code == .workBudgetExceeded)
    }

    @Test func aTapOnThePinnedParticipantRowHitsTheParticipantNotWhatItCovers() async throws {
        let messages = (1...40).map { "  Alice->>Bob: message number \($0)" }.joined(separator: "\n")
        let view = MermaidUIView()
        var taps: [MermaidTapEvent] = []
        view.onTap = { taps.append($0) }
        // In a scrolling parent, as in a list.
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        let root = UIViewController()
        window.rootViewController = root
        let scroll = UIScrollView(frame: window.bounds)
        root.view.addSubview(scroll)
        view.translatesAutoresizingMaskIntoConstraints = false
        scroll.addSubview(view)
        NSLayoutConstraint.activate([
            view.topAnchor.constraint(equalTo: scroll.contentLayoutGuide.topAnchor),
            view.leadingAnchor.constraint(equalTo: scroll.contentLayoutGuide.leadingAnchor),
            view.widthAnchor.constraint(equalTo: scroll.frameLayoutGuide.widthAnchor),
            view.bottomAnchor.constraint(equalTo: scroll.contentLayoutGuide.bottomAnchor),
        ])
        window.isHidden = false
        defer { window.isHidden = true }
        view.setSource(unique("sequenceDiagram\n  participant Alice\n  participant Bob\n\(messages)"))
        #expect(await waitUntil { isReady(view) })
        window.layoutIfNeeded()
        let d = try #require(view.diagram)
        #expect(d.hasStickyHeader)
        let header = try #require(d.scene.stickyHeader)
        let alice = try #require(d.elements.first { $0.label.contains("Alice") && $0.kind == .node })
        let bob = try #require(d.elements.first { $0.label.contains("Bob") && $0.kind == .node })
        // Between the two boxes, further from both than a tap's tolerance.
        let between = (alice.frame.maxX + bob.frame.minX) / 2
        #expect(bob.frame.minX - alice.frame.maxX > 2 * 12 + 2)
        let fit = try #require(view.diagramFit())
        var gap: CGPoint?
        for by in stride(from: 300, to: 2400, by: 37) {
            scroll.contentOffset = CGPoint(x: 0, y: CGFloat(by))
            window.layoutIfNeeded()
            let y = CGFloat(by) + CGFloat((header.top + header.bottom) / 2) * fit.scale
            let p = CGPoint(x: fit.offsetX + between * fit.scale, y: y)
            let under = fit.toDiagram(p)
            if d.hitTest(x: Double(under.x), y: Double(under.y), tolerance: 0)?.kind == .edge {
                gap = p
                break
            }
        }
        let point = try #require(gap, "a message under the pinned row")
        // The pinned row covers that message: a tap there hits nothing.
        #expect(view.element(at: point, tolerance: 12) == nil)
        // A tap on Alice's pinned box hits Alice.
        let aliceX = fit.toView(alice.frame).midX
        #expect(view.element(at: CGPoint(x: aliceX, y: point.y), tolerance: 12)?.id == alice.id)
    }

    @Test func aZoomedInDiagramDrawsOnlyWhatShows() async throws {
        let source = unique("flowchart TD\n" + (0..<40).map { "  n\($0)[Node \($0)] --> n\($0 + 1)[Node \($0 + 1)]" }.joined(separator: "\n"))
        let view = MermaidUIView()
        let window = host(view)
        defer { window.isHidden = true }
        view.setSource(source)
        #expect(await waitUntil { isReady(view) })
        let d = try #require(view.diagram)
        let renderer = SceneRenderer(measurer: TestSupport.measurer)
        // The whole diagram, then a corner of it: far fewer ops drawn.
        let all = UIGraphicsImageRenderer(size: d.size).image { ctx in renderer.draw(d, in: ctx.cgContext, dark: false) }
        #expect(all.size.width > 0)
        let total = renderer.lastDrawnOps
        _ = UIGraphicsImageRenderer(size: CGSize(width: 200, height: 200)).image { ctx in renderer.draw(d, in: ctx.cgContext, dark: false) }
        #expect(renderer.lastDrawnOps < total / 2, "\(renderer.lastDrawnOps) of \(total)")
    }

    @Test func theDefaultErrorStaysAFewLinesHoweverLongTheSourceLine() async throws {
        let view = MermaidUIView()
        let window = host(view)
        defer { window.isHidden = true }
        // One very long broken line: the error quotes it.
        view.setSource(unique("venn-beta " + String(repeating: "x", count: 20_000)))
        #expect(await waitUntil { isFailed(view) })
        window.layoutIfNeeded()
        let frame = try #require(view.errorMessageFrame)
        #expect(frame.height <= ErrorMessageView.maxHeight)
        #expect(view.bounds.height <= 64.5)
    }

    @Test func aVeryTallDiagramHasNoFullSizeBackingStore() async throws {
        // About 5,000 points tall at the readable fit, in a scrolling parent.
        let messages = (1...120).map { "  Alice->>Bob: message number \($0)" }.joined(separator: "\n")
        let view = MermaidUIView()
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        let root = UIViewController()
        window.rootViewController = root
        let scroll = UIScrollView(frame: window.bounds)
        root.view.addSubview(scroll)
        view.translatesAutoresizingMaskIntoConstraints = false
        scroll.addSubview(view)
        NSLayoutConstraint.activate([
            view.topAnchor.constraint(equalTo: scroll.contentLayoutGuide.topAnchor),
            view.leadingAnchor.constraint(equalTo: scroll.contentLayoutGuide.leadingAnchor),
            view.widthAnchor.constraint(equalTo: scroll.frameLayoutGuide.widthAnchor),
            view.bottomAnchor.constraint(equalTo: scroll.contentLayoutGuide.bottomAnchor),
        ])
        window.isHidden = false
        defer { window.isHidden = true }
        view.setSource(unique("sequenceDiagram\n  participant Alice\n  participant Bob\n\(messages)"))
        #expect(await waitUntil { isReady(view) })
        window.layoutIfNeeded()
        #expect(view.bounds.height > 3 * window.bounds.height, "tall: \(view.bounds.height)")
        scroll.contentOffset = CGPoint(x: 0, y: view.bounds.height / 2)
        window.layoutIfNeeded()
        view.displayNow()
        // The view itself draws nothing (its background is a layer colour)...
        #expect(view.layer.contents == nil)
        // ...the pinned overlay is only what shows...
        #expect(view.stickyFrame.height <= window.bounds.height + 1)
        // ...and the zoomed view, rasterised within its budget, has the sharp part only where it shows.
        let d = try #require(view.diagram)
        #expect(view.backingScale * view.backingScale * d.size.width * d.size.height <= DiagramViewport.maxBackingPixels * 1.01)
        if let detail = view.detailFrame {
            #expect(detail.width * detail.height * 9 <= DiagramViewport.maxBackingPixels * 1.01)
        }
    }

    @Test func aTraitOverrideOfTheTextSizeRendersAgain() async throws {
        guard #available(iOS 17.0, *) else { return }
        let view = MermaidUIView()
        let window = host(view)
        defer { window.isHidden = true }
        view.setSource(unique(goodA))
        #expect(await waitUntil { isReady(view) })
        let small = try #require(view.diagram)
        // A parent's trait override, not the app's setting: only this view's traits change.
        view.superview?.traitOverrides.preferredContentSizeCategory = .accessibilityExtraLarge
        window.layoutIfNeeded()
        #expect(await waitUntil { view.diagram != nil && view.diagram !== small })
        let big = try #require(view.diagram)
        // Short labels sit in nodes at their least width: the text is taller.
        #expect(big.height > small.height)
    }

    @Test func theIOS16TraitRuleMeasuresAgainForATextSizeAndRepaintsForAnAppearance() async throws {
        // traitCollectionDidChange runs this rule on iOS 16 only; iOS 17 and later register for the traits.
        let view = MermaidUIView()
        let window = host(view)
        defer { window.isHidden = true }
        view.setSource(unique(goodA))
        #expect(await waitUntil { isReady(view) })
        let current = view.traitCollection
        // Nothing changed: nothing done.
        view.traitsChanged(from: current)
        #expect(view.traitRefreshes == 0 && view.traitRepaints == 0)
        // Another text size before: measured again (the view's own traits, a parent's override included).
        let otherSize: UIContentSizeCategory = current.preferredContentSizeCategory == .extraSmall ? .extraLarge : .extraSmall
        view.traitsChanged(from: UITraitCollection(traitsFrom: [current, UITraitCollection(preferredContentSizeCategory: otherSize)]))
        #expect(view.traitRefreshes == 1 && view.traitRepaints == 0)
        // Another appearance before: a repaint, no new layout.
        let builds = view.renderCount
        let otherStyle: UIUserInterfaceStyle = current.userInterfaceStyle == .dark ? .light : .dark
        view.traitsChanged(from: UITraitCollection(traitsFrom: [current, UITraitCollection(userInterfaceStyle: otherStyle)]))
        #expect(view.traitRefreshes == 1 && view.traitRepaints == 1)
        #expect(view.renderCount == builds)
    }

    @Test func aLayoutThatRanOutOfTimeIsLaidOutAgainWhenTheViewIsBack() async throws {
        let view = MermaidUIView()
        let window = host(view)
        defer { window.isHidden = true }
        // The device is slow once the parse is done: the layout's own CPU time passes the backstop.
        let slow = OSAllocatedUnfairLock(initialState: false)
        view.renderLimits = backstop { slow.withLock { $0 } }
        // The placeholder with the parse's estimate shows between the parse and the layout.
        view.onStateChange = { state in
            if case .placeholder = state { slow.withLock { $0 = true } }
        }
        view.setSource(unique(chain(80, "lo")))
        #expect(await waitUntil { isFailed(view) })
        guard case .failed(let diagnostics, _) = view.state else { return }
        #expect(diagnostics.map(\.code) == [.tookTooLong])
        // Back in a window (a cell scrolled back) with time to spare: laid out again, and drawn.
        slow.withLock { $0 = false }
        view.onStateChange = nil
        let parent = try #require(view.superview)
        view.removeFromSuperview()
        parent.addSubview(view)
        #expect(await waitUntil { isReady(view) })
    }

    @Test func theHostsBackgroundColourIsNeverChanged() async throws {
        for draws in [true, false] {
            let view = MermaidUIView()
            view.style = MermaidStyle(drawBackground: draws)
            view.backgroundColor = .systemTeal
            let window = host(view)
            defer { window.isHidden = true }
            view.setSource(unique(goodA))
            #expect(view.backgroundColor == .systemTeal)
            #expect(await waitUntil { isReady(view) })
            window.layoutIfNeeded()
            #expect(view.backgroundColor == .systemTeal, "drawBackground \(draws)")
            // The palette's background is a layer of its own, over the host's colour, when drawn.
            #expect((view.paletteBackground != nil) == draws)
            view.setSource(unique("venn-beta\n"))
            #expect(await waitUntil { isFailed(view) })
            #expect(view.backgroundColor == .systemTeal)
        }
    }

    /// What `view` draws now, as an image of its size at 2x.
    func image(_ view: UIView) -> UIImage {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 2
        format.opaque = true
        return UIGraphicsImageRenderer(bounds: view.bounds, format: format).image { ctx in
            UIColor.white.setFill()
            ctx.fill(view.bounds)
            view.layer.render(in: ctx.cgContext)
        }
    }

    @Test func aGivenDiagramIsReadyOnTheSameTurnAndALaterSourceReplacesIt() async throws {
        let row = MermaidUIView()
        let window = host(row)
        row.setSource(unique(goodA))
        #expect(await waitUntil { isReady(row) })
        window.layoutIfNeeded()
        row.displayNow()
        let d = try #require(row.diagram)
        let drawn = image(row)
        window.isHidden = true
        // A second view (a viewer) given the row's diagram: ready at once, with no render.
        let viewer = MermaidUIView()
        var states: [MermaidState] = []
        viewer.onStateChange = { states.append($0) }
        viewer.setDiagram(d)
        #expect(isReady(viewer))
        #expect(viewer.diagram === d)
        #expect(viewer.source == "")
        #expect(viewer.isComplete)
        #expect(viewer.renderCount == 0)
        #expect(states.count == 1, "no placeholder first: \(states)")
        let window2 = host(viewer)
        defer { window2.isHidden = true }
        window2.layoutIfNeeded()
        viewer.displayNow()
        #expect(viewer.renderCount == 0)
        #expect(viewer.bounds.size == row.bounds.size)
        #expect(viewer.accessibilityLabel == row.accessibilityLabel)
        // Drawn from the diagram's own CoreText lines: exactly what the row drew.
        #expect(image(viewer).pngData() == drawn.pngData(), "the same pixels as the row")
        // The same diagram again is nothing new; a restart (a new text size) renders nothing.
        viewer.setDiagram(d)
        viewer.contentSizeCategoryOverride = .extraExtraLarge
        try? await Task.sleep(nanoseconds: 200_000_000)
        #expect(states.count == 1)
        #expect(viewer.diagram === d)
        #expect(viewer.renderCount == 0)
        // A later source replaces it: new content, from a placeholder on that turn.
        viewer.contentSizeCategoryOverride = nil
        viewer.setSource(unique("flowchart LR\n  P[Pear] --> Q[Quince]"))
        if case .placeholder = viewer.state {} else { Issue.record("not a placeholder: \(viewer.state)") }
        #expect(await waitUntil { isReady(viewer) })
        #expect(viewer.diagram?.elements.contains { $0.id == "node:P" } == true)
        #expect(viewer.renderCount == 1)
        // clear() replaces one too.
        viewer.setDiagram(d, contentID: "message-1")
        #expect(viewer.diagram === d)
        #expect(viewer.contentID == AnyHashable("message-1"))
        viewer.clear()
        if case .placeholder = viewer.state {} else { Issue.record("not a placeholder: \(viewer.state)") }
        #expect(viewer.contentID == nil)
    }

    @Test func theSwiftUIViewShowsAGivenDiagramOnItsFirstFrame() async throws {
        let row = MermaidUIView()
        let window = host(row)
        row.setSource(unique(goodA))
        #expect(await waitUntil { isReady(row) })
        window.isHidden = true
        let d = try #require(row.diagram)
        let controller = UIHostingController(rootView: VStack(spacing: 0) {
            MermaidView(diagram: d)
            Spacer()
        })
        let window2 = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        window2.rootViewController = controller
        window2.isHidden = false
        defer { window2.isHidden = true }
        // One layout pass, no waiting: the diagram is there and the view is its height.
        controller.view.layoutIfNeeded()
        let view = try #require(ZoomViewTests().findMermaidViews(in: controller.view).first)
        #expect(view.diagram === d)
        #expect(isReady(view))
        #expect(view.renderCount == 0)
        #expect(abs(view.bounds.height - view.sizeThatFits(CGSize(width: 390, height: CGFloat.infinity)).height) < 1, "\(view.bounds)")
        #expect(view.bounds.height > 0)
    }

    @Test func aTapOnTheGanttPinnedColumnHitsTheTaskAndTheCornerHitsNothing() async throws {
        let tasks = (1..<40).map { "  Task number \($0) :t\($0), after t\($0 - 1), 3d" }.joined(separator: "\n")
        let view = MermaidUIView()
        // In a scrolling parent, as in a list.
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        let root = UIViewController()
        window.rootViewController = root
        let scroll = UIScrollView(frame: window.bounds)
        root.view.addSubview(scroll)
        view.translatesAutoresizingMaskIntoConstraints = false
        scroll.addSubview(view)
        NSLayoutConstraint.activate([
            view.topAnchor.constraint(equalTo: scroll.contentLayoutGuide.topAnchor),
            view.leadingAnchor.constraint(equalTo: scroll.contentLayoutGuide.leadingAnchor),
            view.widthAnchor.constraint(equalTo: scroll.frameLayoutGuide.widthAnchor),
            view.bottomAnchor.constraint(equalTo: scroll.contentLayoutGuide.bottomAnchor),
        ])
        window.isHidden = false
        defer { window.isHidden = true }
        view.setSource(unique("gantt\n  dateFormat YYYY-MM-DD\n  section Work\n  Task number 0 :t0, 2024-01-01, 3d\n\(tasks)"))
        #expect(await waitUntil { isReady(view) })
        window.layoutIfNeeded()
        let d = try #require(view.diagram)
        #expect(d.hasStickyColumn && d.hasStickyHeader, "\(d.adaptations)")
        let column = try #require(d.scene.stickyColumn)
        let header = try #require(d.scene.stickyHeader)
        let renderer = SceneRenderer(measurer: TestSupport.measurer)
        // Scrolled sideways, the task names are pinned to the left of what shows, over the timeline.
        let inner = view.scrollView
        inner.contentOffset = CGPoint(x: min(600, inner.contentSize.width - inner.bounds.width), y: inner.contentOffset.y)
        window.layoutIfNeeded()
        let fit = try #require(view.diagramFit())
        let dx = renderer.stickyColumnShift(d, fit: fit, visibleLeft: 0)
        #expect(dx > 0, "the column is pinned")
        // A task's name in the column, below the header.
        let task = try #require(
            d.elements.first { Double($0.frame.minY) > header.bottom && Double($0.frame.minX) <= column.right && $0.label.contains("Task number 7") }
        )
        let cx = (max(Double(task.frame.minX), column.left) + min(Double(task.frame.maxX), column.right)) / 2
        let cy = Double(task.frame.midY)
        let expected = try #require(d.hitTest(x: cx, y: cy, tolerance: 0))
        let point = viewPoint(fit, cx + Double(dx), cy)
        #expect(view.element(at: point, tolerance: 12)?.id == expected.id)
        // The parent scrolls the header out of its place too: it is pinned at the top of what shows.
        scroll.contentOffset = CGPoint(x: 0, y: viewPoint(fit, 0, header.bottom).y + 200)
        window.layoutIfNeeded()
        let visibleTop = scroll.contentOffset.y
        let dy = renderer.stickyShift(d, fit: fit, visibleTop: visibleTop)
        #expect(dy > 0, "the header is pinned")
        let bandY = viewPoint(fit, 0, header.top + Double(dy) + (header.bottom - header.top) / 2).y
        // The pinned header covers task rows: a tap on it, right of the column, never hits the task beneath.
        let bandX = viewPoint(fit, column.right + Double(dx), 0).x + 60
        let beneath = d.hitTest(x: Double(fit.toDiagram(CGPoint(x: bandX, y: bandY)).x), y: Double(fit.toDiagram(CGPoint(x: bandX, y: bandY)).y), tolerance: 0)
        #expect(beneath?.id.hasPrefix("task:") == true, "a task beneath: \(String(describing: beneath))")
        #expect(view.element(at: CGPoint(x: bandX, y: bandY), tolerance: 12)?.id.hasPrefix("task:") != true)
        // The corner where it meets the column hits nothing.
        let cornerX = viewPoint(fit, column.left + Double(dx) + (column.right - column.left) / 2, 0).x
        #expect(view.element(at: CGPoint(x: cornerX, y: bandY), tolerance: 12) == nil)
    }
}

@MainActor
final class SourceModel: ObservableObject {
    @Published var source = ""
}

struct SourceHost: View {
    @ObservedObject var model: SourceModel

    var body: some View { MermaidView(model.source) }
}
#endif
