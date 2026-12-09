// MermaidUIView and the SwiftUI MermaidView in a real window on the iOS Simulator.
#if canImport(UIKit)
import Foundation
import SwiftUI
import Testing
import UIKit
@_spi(Preview) import MerfolkCore
@_spi(Preview) @_spi(Internal) @testable import MerfolkUIKit
@testable import MerfolkSwiftUI

@MainActor
struct MermaidUIViewTests {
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

    /// Waits until `condition` holds, up to `seconds`.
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

    @Test func everyDemoDiagramReachesReadyAndSizesToItsWidth() async throws {
        for sample in TestSupport.samples {
            let view = MermaidUIView()
            var states: [MermaidState] = []
            view.onStateChange = { states.append($0) }
            view.setSource(sample.source + "\n%% \(UUID().uuidString)")  // never a cache hit
            let window = host(view)
            #expect(await waitUntil { isReady(view) }, "\(sample.id) ready")
            let d = try #require(view.diagram)
            #expect(view.renderCount == 1)
            if case .placeholder(let estimate, _) = states.first { #expect(estimate.height > 0) } else { Issue.record("\(sample.id): no placeholder first") }
            #expect(d.isPartial == false)
            window.layoutIfNeeded()
            let expected = DiagramFit.desiredSize(width: d.width, height: d.height, maxWidth: 390, minimumScale: 11.0 / 14.0)
            #expect(abs(view.bounds.height - expected.height) < 0.5, "\(sample.id): height \(view.bounds.height) vs \(expected.height)")
            #expect(view.sizeThatFits(CGSize(width: 100, height: CGFloat.infinity)).width <= 100)
            window.isHidden = true
        }
    }

    @Test func aGanttChartPinsItsTaskNamesWhenItPansSideways() async throws {
        let view = MermaidUIView()
        view.options.now = 1_795_003_200_000
        view.setSource(
            "gantt\n  dateFormat YYYY-MM-DD\n  section Build\n  Parser :a1, 2026-11-02, 10d\n  Renderer :after a1, 30d\n"
                + "  section Ship\n  Release :milestone, 2026-12-20, 0d\n%% \(UUID().uuidString)"
        )
        let window = host(view)
        #expect(await waitUntil { isReady(view) })
        let d = try #require(view.diagram)
        #expect(d.adaptations == [.pinnedColumn])
        window.layoutIfNeeded()
        let overlay = try #require(view.subviews.first { $0 is StickyHeaderView })
        let scroll = try #require(view.subviews.compactMap { $0 as? UIScrollView }.first)
        // At rest the task names are in their own place: nothing pinned.
        #expect(scroll.contentOffset.x <= 0.5)
        #expect(overlay.isHidden)
        // Panned sideways: the column is drawn again at the left.
        scroll.contentOffset = CGPoint(x: 200, y: scroll.contentOffset.y)
        #expect(!overlay.isHidden)
        scroll.contentOffset = CGPoint(x: 0, y: scroll.contentOffset.y)
        #expect(overlay.isHidden)
        window.isHidden = true
    }

    @Test func aTapReturnsTheElementId() async throws {
        let view = MermaidUIView()
        var taps: [MermaidTapEvent] = []
        view.onTap = { taps.append($0) }
        view.setSource(TestSupport.samples[0].source)
        let window = host(view)
        #expect(await waitUntil { isReady(view) })
        window.layoutIfNeeded()
        let d = try #require(view.diagram)
        let fit = try #require(view.diagramFit())
        let c = try #require(d.elements.first { $0.id == "node:C" })
        let center = fit.toView(c.frame)
        #expect(view.element(at: CGPoint(x: center.midX, y: center.midY), tolerance: 12)?.id == "node:C")
        // Just outside the node, within the tolerance on screen.
        #expect(view.element(at: CGPoint(x: center.maxX + 6, y: center.midY), tolerance: 12)?.id == "node:C")
        #expect(view.element(at: CGPoint(x: 1, y: 1), tolerance: 0) == nil)
        // VoiceOver activation goes through the same callback.
        let children = try #require(view.accessibilityElements as? [UIAccessibilityElement])
        let child = try #require(children.first { $0.accessibilityIdentifier == "node:C" })
        #expect(child.accessibilityActivate())
        #expect(taps.map(\.id) == ["node:C"])
        #expect(taps.first?.label == "Stadium")
        // The event says where the element is in the view: an activation is at its centre.
        let tap = try #require(taps.first)
        #expect(tap.viewBounds == MermaidBounds(center))
        #expect(tap.x == (tap.viewBounds.left + tap.viewBounds.right) / 2 && tap.y == (tap.viewBounds.top + tap.viewBounds.bottom) / 2)
        #expect(abs(tap.x - Double(center.midX)) < 1e-9 && abs(tap.y - Double(center.midY)) < 1e-9)
        #expect(tap.element.bounds == c.bounds)
        // The CoreGraphics forms, for a popover's source rect.
        #expect(tap.viewFrame == center)
        #expect(tap.location == CGPoint(x: tap.x, y: tap.y))
        window.isHidden = true
    }

    @Test func accessibilityElementsFollowTheReadingOrder() async throws {
        let view = MermaidUIView()
        view.setSource(TestSupport.samples[0].source)
        let window = host(view)
        #expect(await waitUntil { isReady(view) })
        window.layoutIfNeeded()
        let d = try #require(view.diagram)
        let children = try #require(view.accessibilityElements as? [UIAccessibilityElement])
        #expect(children.map(\.accessibilityIdentifier) == d.elements.map(\.id))
        #expect(children.prefix(5).compactMap(\.accessibilityLabel) == ["Rectangle", "Round", "Stadium", "Diamond", "Circle"])
        #expect(children.last?.accessibilityLabel == "Diamond to Rectangle: no")
        #expect(view.accessibilityLabel == "Flowchart, 5 nodes, 5 connections")
        #expect(view.isAccessibilityElement == false)
        for child in children { #expect(child.accessibilityFrameInContainerSpace.width >= 11.9) }
        window.isHidden = true
    }

    @Test func voiceOverKeepsItsElementsAcrossHostUpdates() async throws {
        let view = MermaidUIView()
        view.onTap = { _ in }
        view.setSource("flowchart TD\n  A[One] --> B[Two]\n  click B href \"https://example.com\"\n")
        let window = host(view)
        #expect(await waitUntil { isReady(view) })
        window.layoutIfNeeded()
        let first = try #require(view.accessibilityElements as? [UIAccessibilityElement])
        let a = try #require(first.first { $0.accessibilityIdentifier == "node:A" })
        let b = try #require(first.first { $0.accessibilityIdentifier == "node:B" })
        #expect(a.accessibilityTraits == .button)
        #expect(b.accessibilityTraits == .link)
        // A SwiftUI update sets a new closure every time: the same elements, so the focus stays.
        view.onTap = { _ in }
        let again = try #require(view.accessibilityElements as? [UIAccessibilityElement])
        #expect(again.count == first.count && zip(again, first).allSatisfy { $0 === $1 })
        // More of the same diagram keeps the elements whose ids are still there.
        view.setSource("flowchart TD\n  A[One] --> B[Two]\n  click B href \"https://example.com\"\n  B --> C[Three]\n")
        #expect(await waitUntil { view.diagram?.elements.contains { $0.id == "node:C" } == true })
        let grown = try #require(view.accessibilityElements as? [UIAccessibilityElement])
        #expect(grown.first { $0.accessibilityIdentifier == "node:A" } === a)
        // With no handler there is nothing to activate.
        view.onTap = nil
        #expect(a.accessibilityTraits == .none)
        #expect(b.accessibilityTraits == .none)
        #expect(!a.accessibilityActivate())
        window.isHidden = true
    }

    @Test func aTapInASubgraphAwayFromItsNodesReturnsTheSubgraph() async throws {
        let view = MermaidUIView()
        var taps: [MermaidTapEvent] = []
        view.onTap = { taps.append($0) }
        view.setSource(TestSupport.samples[5].source)
        let window = host(view)
        #expect(await waitUntil { isReady(view) })
        window.layoutIfNeeded()
        let d = try #require(view.diagram)
        let fit = try #require(view.diagramFit())
        let checkout = try #require(d.elements.first { $0.id == "cluster:checkout" })
        #expect(checkout.kind == .cluster)
        #expect(checkout.label == "Checkout")
        // The cluster is read before the nodes in it, and VoiceOver gets it in that order.
        let pay = try #require(d.elements.first { $0.id == "node:pay" })
        #expect(checkout.order < pay.order)
        let children = try #require(view.accessibilityElements as? [UIAccessibilityElement])
        #expect(children.map(\.accessibilityIdentifier) == d.elements.map(\.id))
        #expect(view.accessibilityLabel == "Flowchart, 7 nodes, 7 connections, 2 groups")
        // Just inside the cluster's bottom-left corner: no node or edge there.
        let box = fit.toView(checkout.frame)
        #expect(view.element(at: CGPoint(x: box.minX + 4 * fit.scale, y: box.maxY - 4 * fit.scale), tolerance: 0)?.id == "cluster:checkout")
        // A node inside it still wins.
        let payBox = fit.toView(pay.frame)
        #expect(view.element(at: CGPoint(x: payBox.midX, y: payBox.midY), tolerance: 12)?.id == "node:pay")
        let child = try #require(children.first { $0.accessibilityIdentifier == "cluster:checkout" })
        #expect(child.accessibilityActivate())
        #expect(taps.map(\.id) == ["cluster:checkout"])
        #expect(taps.first?.kind == .cluster)
        window.isHidden = true
    }

    @Test func aDarkModeSwitchIsARepaintWithZeroRelayouts() async throws {
        let view = MermaidUIView()
        view.setSource(TestSupport.samples[1].source + "\n%% dark switch")
        let window = host(view)
        #expect(await waitUntil { isReady(view) })
        window.layoutIfNeeded()
        view.displayNow()
        let laidOut = view.diagram
        let renders = view.renderCount
        let draws = view.drawCount
        #expect(view.isDark == false)
        window.overrideUserInterfaceStyle = .dark
        window.layoutIfNeeded()
        view.displayNow()
        #expect(view.isDark)
        #expect(view.drawCount > draws, "repainted")
        window.overrideUserInterfaceStyle = .light
        window.layoutIfNeeded()
        view.displayNow()
        view.style = .dark
        view.displayNow()
        #expect(view.isDark)
        // The same diagram, not a new layout (the process-wide scene count is not checked: tests
        // running in parallel build scenes meanwhile).
        #expect(view.diagram === laidOut, "no re-layout")
        #expect(view.renderCount == renders, "no new render")
        window.isHidden = true
    }

    @Test func aHostColourChangeIsARepaintWithZeroRelayouts() async throws {
        let view = MermaidUIView()
        view.style = .light
        view.setSource(TestSupport.samples[0].source + "\n%% host colours")
        let window = host(view)
        #expect(await waitUntil { isReady(view) })
        view.displayNow()
        let a = try #require(view.diagram?.elements.first { $0.id == "node:A" })
        // Inside node A, away from its label and outline: the node fill.
        func fillPixel() throws -> (Int, Int, Int) {
            let fit = try #require(view.diagramFit())
            let frame = fit.toView(a.frame)
            let format = UIGraphicsImageRendererFormat()
            format.scale = 1
            let image = UIGraphicsImageRenderer(size: view.bounds.size, format: format).image { ctx in
                view.layer.render(in: ctx.cgContext)
            }
            let pixels = try #require(Pixels(image))
            // 8 in from the left edge, halfway down: clear of the outline, its rounded corners and the
            // centred label.
            return pixels.at(Int(frame.minX + 8 * fit.scale), Int(frame.midY))
        }
        let before = try fillPixel()
        #expect(near((255, 255, 255), before), "default fill: \(before) at scale \(view.diagramFit()?.scale ?? 0), bounds \(view.bounds)")
        let laidOut = view.diagram
        let renders = view.renderCount
        let draws = view.drawCount
        view.style = MermaidStyle(colorScheme: .light, colors: [.mainBkg: MermaidColor(argb: 0xffd0_2020)])
        // The diagram is drawn by the zoom's content view, inside the scroll view.
        view.displayNow()
        #expect(view.drawCount > draws, "repainted")
        let filled = try fillPixel()
        #expect(near((0xd0, 0x20, 0x20), filled), "host colour: \(filled)")
        // The same diagram, not a new layout (the process-wide scene count is not checked: tests
        // running in parallel build scenes meanwhile).
        #expect(view.diagram === laidOut, "no re-layout")
        #expect(view.renderCount == renders, "no new render")
        window.isHidden = true
    }

    @Test func aBiggerTextSizeRendersAgain() async throws {
        let view = MermaidUIView()
        view.setSource(TestSupport.samples[3].source)
        let window = host(view)
        #expect(await waitUntil { isReady(view) })
        let small = try #require(view.diagram)
        view.contentSizeCategoryOverride = .accessibilityLarge
        #expect(await waitUntil { view.diagram != nil && view.diagram !== small })
        let big = try #require(view.diagram)
        #expect(big.width > small.width)
        window.isHidden = true
    }

    @Test func aNewSourceCancelsTheRenderInFlightAndNeverKeepsAnotherDiagram() async throws {
        let view = MermaidUIView()
        let window = host(view)
        view.setSource(TestSupport.samples[2].source)
        #expect(await waitUntil { isReady(view) })
        let good = try #require(view.diagram)
        view.setSource("flowchart TD\n  X1 --> X2\n%% \(UUID().uuidString)")
        view.setSource("venn-beta\n")
        #expect(await waitUntil {
            if case .failed = view.state { return true }
            return false
        })
        // The first new source never showed (its render was cancelled), and the unrelated failure keeps
        // nothing of the diagram before it.
        #expect(view.diagram == nil)
        #expect(view.state.message?.hasPrefix("MF1001") == true)
        // The same content failing keeps its last good diagram.
        view.setSource(TestSupport.samples[2].source)
        #expect(await waitUntil { isReady(view) })
        let again = try #require(view.diagram)
        #expect(again.elements.map(\.id) == good.elements.map(\.id))
        view.setSource(TestSupport.samples[2].source + "\n" + (0...500).map { "  e\($0) --> f\($0)\n" }.joined())
        #expect(await waitUntil {
            if case .failed = view.state { return true }
            return false
        })
        #expect(view.diagram === again)
        window.isHidden = true
    }

    @Test func aCachedDiagramIsReadyAtOnce() async throws {
        // Both views on caches of the test's own: in the shared ones, the other suites' renders (and
        // the parse cache tests' emptying) can drop this source's parse or scene at any moment.
        let caches = TestSupport.ownCaches()
        let source = TestSupport.samples[0].source + "\n%% cached"
        let first = MermaidUIView()
        first.renderCaches = caches
        first.setSource(source)
        let window = host(first)
        #expect(await waitUntil { isReady(first) })
        // Laid out for its width, the second is ready as soon as it knows the width, before it is in a
        // window.
        let second = MermaidUIView()
        second.renderCaches = caches
        second.setSource(source)
        _ = second.sizeThatFits(CGSize(width: first.bounds.width, height: .infinity))
        #expect(isReady(second), "ready before it is in a window")
        #expect(second.renderCount == 0)
        #expect(second.diagram?.scene == first.diagram?.scene)
        window.isHidden = true
    }

    let wide = "flowchart LR\n  A[Write the code] --> B[Open a pull request] --> C{Review passes?}\n"
        + "  C -->|yes| D[Merge to main] --> E([Build the release]) --> F[Ship to the store]\n"
        + "  C -->|no| G(Fix the comments) --> B\n  F --> H((Done))\n"

    @Test func anInfiniteProposedWidthRendersAsAuthored() async throws {
        let view = MermaidUIView()
        #expect(view.options.adaptation == .adaptive)
        view.setSource(wide + "%% \(UUID().uuidString)\n")
        // In a window but sized by nothing: its bounds stay empty.
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        window.addSubview(view)
        window.isHidden = false
        _ = view.sizeThatFits(CGSize(width: CGFloat.infinity, height: .infinity))
        #expect(await waitUntil { isReady(view) })
        let d = try #require(view.diagram)
        #expect(d.adaptations.isEmpty)
        #expect(view.renderCount == 1)
        // Its own width, as authored.
        #expect(view.sizeThatFits(CGSize(width: CGFloat.infinity, height: .infinity)).width == CGFloat(d.width))
        window.isHidden = true
    }

    @Test func aFiniteWidthInTheSameTurnWinsOverInfinity() async throws {
        let view = MermaidUIView()
        view.setSource(wide + "%% \(UUID().uuidString)\n")
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        window.addSubview(view)
        window.isHidden = false
        // SwiftUI sizing a stack: an infinite proposal, then the width it settles on.
        _ = view.sizeThatFits(CGSize(width: CGFloat.infinity, height: .infinity))
        _ = view.sizeThatFits(CGSize(width: 358, height: CGFloat.infinity))
        #expect(await waitUntil { isReady(view) })
        try? await Task.sleep(nanoseconds: 50_000_000)
        #expect(view.diagram?.adaptations == [.compactSpacing, .flipDirection])
        #expect(view.renderCount == 1)
        window.isHidden = true
    }

    @Test func theSwiftUIViewWithFixedSizeReachesReady() async throws {
        var states: [MermaidState] = []
        let root = MermaidView(wide + "%% fixed \(UUID().uuidString)\n")
            .onMermaidStateChange { states.append($0) }
            .fixedSize()
        let controller = UIHostingController(rootView: root)
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        window.rootViewController = controller
        window.isHidden = false
        #expect(await waitUntil { states.contains { if case .ready = $0 { true } else { false } } })
        controller.view.setNeedsLayout()
        controller.view.layoutIfNeeded()
        let view = try #require(findMermaidView(in: controller.view))
        let d = try #require(view.diagram)
        #expect(d.adaptations.isEmpty)
        #expect(abs(view.bounds.width - CGFloat(d.width)) < 1, "fixed size width \(view.bounds.width) vs \(d.width)")
        window.isHidden = true
    }

    /// A window with `view` at its top left, its width from its intrinsic size alone, or at most
    /// `cap` points wide.
    func hostByIntrinsicWidth(_ view: UIView, cap: CGFloat? = nil) -> UIWindow {
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        let root = UIViewController()
        window.rootViewController = root
        view.translatesAutoresizingMaskIntoConstraints = false
        root.view.addSubview(view)
        var constraints = [view.topAnchor.constraint(equalTo: root.view.topAnchor), view.leadingAnchor.constraint(equalTo: root.view.leadingAnchor)]
        if let cap { constraints.append(view.widthAnchor.constraint(lessThanOrEqualToConstant: cap)) }
        NSLayoutConstraint.activate(constraints)
        window.isHidden = false
        window.layoutIfNeeded()
        return window
    }

    @Test func aViewSizedByItsIntrinsicWidthDrawsAsAuthored() async throws {
        let view = MermaidUIView()
        view.setSource(wide + "%% intrinsic \(UUID().uuidString)\n")
        let window = hostByIntrinsicWidth(view)
        #expect(await waitUntil { isReady(view) })
        try? await Task.sleep(nanoseconds: 100_000_000)
        window.layoutIfNeeded()
        let d = try #require(view.diagram)
        #expect(d.adaptations.isEmpty)
        #expect(abs(view.bounds.width - CGFloat(d.width)) < 1, "its own width: \(view.bounds.width) vs \(d.width)")
        #expect(view.renderCount == 1, "its own width plans nothing new")
        window.isHidden = true
    }

    @Test func aViewCappedByItsHostPlansForTheCap() async throws {
        let view = MermaidUIView()
        view.setSource(wide + "%% capped \(UUID().uuidString)\n")
        let window = hostByIntrinsicWidth(view, cap: 358)
        #expect(await waitUntil { view.diagram.map { !$0.adaptations.isEmpty } ?? false })
        try? await Task.sleep(nanoseconds: 100_000_000)
        window.layoutIfNeeded()
        let d = try #require(view.diagram)
        #expect(d.adaptations.contains(.flipDirection))
        #expect(view.bounds.width <= 358)
        // Narrowed to the adapted diagram's own width, the view plans nothing new: each plan does not
        // narrow the next.
        let renders = view.renderCount
        #expect(renders <= 2, "at most as authored, then for the cap: \(renders)")
        try? await Task.sleep(nanoseconds: 200_000_000)
        window.layoutIfNeeded()
        #expect(view.renderCount == renders)
        #expect(view.diagram === d)
        window.isHidden = true
    }

    @Test func leavingTheWindowCancelsAndReturningRestarts() async throws {
        let view = MermaidUIView()
        let window = host(view)
        view.setSource("flowchart TD\n  W1 --> W2\n%% \(UUID().uuidString)")
        view.removeFromSuperview()
        let host2 = UIWindow(frame: window.frame)
        host2.isHidden = false
        host2.addSubview(view)
        #expect(await waitUntil { isReady(view) })
        window.isHidden = true
        host2.isHidden = true
    }

    @Test func streamingDrawsCompleteStatementsAndIdsOnlyGrow() async throws {
        let view = MermaidUIView()
        var states: [MermaidState] = []
        view.onStateChange = { states.append($0) }
        let window = host(view)
        let source = "flowchart TD\n  sA[Start] --> sB{Ok?}\n  sB -->|yes| sC([Done])\n  sB -- no --> sD\n  %% \(UUID().uuidString)\n"
        let units = Array(source.utf16)
        var seen: [String] = []
        for end in 0...units.count {
            view.setSource(String(decoding: units[0..<end], as: UTF16.self), isComplete: false)
            if end % 7 == 0 { try? await Task.sleep(nanoseconds: 2_000_000) }
            if let d = view.diagram {
                let ids = d.elements.map(\.id)
                #expect(seen.allSatisfy(ids.contains), "ids lost: \(seen) -> \(ids)")
                #expect(d.isPartial)
                seen = ids
            }
            if case .failed = view.state { Issue.record("failed while streaming") }
        }
        #expect(view.isComplete == false)
        view.setSource(source, isComplete: true)
        #expect(await waitUntil { view.diagram?.isPartial == false })
        #expect(view.diagram?.elements.count == 7)
        // At most one layout per statement, plus the final one: the five lines, then complete. Counted
        // as the diagrams the view showed, not as `renderCount`: a render parses the newest text, and
        // one starts whenever text waits and none is running, so their number follows the machine's
        // speed. With this test alone each parse is done within a 2 ms sleep, and the stream took 16 or
        // 17 renders (for 4 diagrams); in the full suite the other suites keep the render pool busy, one
        // render spans many batches, and it took 2 (for 1 diagram).
        var diagrams: [MermaidDiagram] = []
        for case .ready(let d) in states where !diagrams.contains(where: { $0 === d }) { diagrams.append(d) }
        #expect(diagrams.count <= 6, "at most one layout per statement, plus the final one: \(diagrams.count)")
        // Renders take the newest text, so there are far fewer than keystrokes (at most two for each
        // batch typed between sleeps: one started then, and one after it for the rest of the batch)...
        let renders = view.renderCount
        #expect(renders <= 2 * (units.count / 7 + 1) + 1, "renders: \(renders) for \(units.count / 7 + 1) batches")
        // ...and none once the stream is done.
        try? await Task.sleep(nanoseconds: 200_000_000)
        #expect(view.renderCount == renders)
        window.isHidden = true
    }

    @Test func theSwiftUIViewReachesReadyAndReportsTaps() async throws {
        var states: [MermaidState] = []
        let root = MermaidView(TestSupport.samples[4].source + "\n%% swiftui")
            .onMermaidStateChange { states.append($0) }
        let controller = UIHostingController(rootView: root)
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        window.rootViewController = controller
        window.isHidden = false
        #expect(await waitUntil { states.contains { if case .ready = $0 { true } else { false } } })
        controller.view.setNeedsLayout()
        controller.view.layoutIfNeeded()
        let view = try #require(findMermaidView(in: controller.view))
        let d = try #require(view.diagram)
        let expected = DiagramFit.desiredSize(width: d.width, height: d.height, maxWidth: 390, minimumScale: 11.0 / 14.0)
        #expect(abs(view.bounds.height - expected.height) < 1, "SwiftUI height \(view.bounds.height) vs \(expected.height)")
        window.isHidden = true
    }

    func findMermaidView(in view: UIView) -> MermaidUIView? {
        if let m = view as? MermaidUIView { return m }
        for sub in view.subviews { if let m = findMermaidView(in: sub) { return m } }
        return nil
    }

    // The gesture value (view API design, section 2.5).

    /// A wide diagram, as authored, in a window, ready, under `zoom`.
    func wideView(_ zoom: MermaidZoom, _ tag: String) async throws -> (MermaidUIView, UIWindow) {
        let view = MermaidUIView()
        view.options.adaptation = .asAuthored
        view.zoom = zoom
        view.setSource(ZoomViewTests.wide + "\n%% gestures \(tag) \(UUID().uuidString)")
        let window = host(view)
        #expect(await waitUntil { isReady(view) })
        window.layoutIfNeeded()
        return (view, window)
    }

    @Test func withNoGesturesTheScrollViewNeitherScrollsNorPinches() async throws {
        // From the start: nothing moves, so every drag goes to the enclosing list.
        let (fixed, w1) = try await wideView(MermaidZoom(gestures: .none), "none")
        defer { w1.isHidden = true }
        #expect(!fixed.scrollView.isScrollEnabled)
        #expect(fixed.scrollView.pinchGestureRecognizer?.isEnabled != true)
        #expect(!fixed.tapRecognizers.doubleTap.isEnabled)
        // From pan and zoom: the pinch recognizer the zoom range made is turned off, not just given
        // equal bounds, so it cannot claim a two-finger touch.
        let (view, w2) = try await wideView(.inline, "inline")
        defer { w2.isHidden = true }
        let pinch = try #require(view.scrollView.pinchGestureRecognizer)
        #expect(pinch.isEnabled && view.scrollView.isScrollEnabled)
        view.zoom.gestures = .none
        #expect(!view.scrollView.isScrollEnabled)
        #expect(view.scrollView.pinchGestureRecognizer.map { !$0.isEnabled } ?? true)
        #expect(!pinch.isEnabled)
        // A new layout keeps them off.
        view.setNeedsLayout()
        w2.layoutIfNeeded()
        #expect(!view.scrollView.isScrollEnabled && !pinch.isEnabled)
        // Pan only: it scrolls, and still does not pinch.
        view.zoom.gestures = .pan
        #expect(view.scrollView.isScrollEnabled && !pinch.isEnabled)
        #expect(view.scrollView.pinchGestureRecognizer.map { !$0.isEnabled } ?? true)
        // Pan and zoom again: the scroll view's pinch recognizer (UIKit may make a new one once the
        // zoom bounds differ again) is on.
        view.zoom = .inline
        #expect(view.scrollView.isScrollEnabled)
        #expect(view.scrollView.pinchGestureRecognizer?.isEnabled == true)
    }

    @Test func withTheTwoFingerPanOnlyTwoTouchesPanAndEveryOneFingerDragIsTheLists() async throws {
        // The recognizer settings, and the rules that decide whether the scroll view's pan and an
        // enclosing list's begin. Real two-finger drags are the demo's MerfolkDemoTwoFingerUITests.
        var zoom = MermaidZoom.inline
        zoom.pan = .twoFingers
        let (view, window) = try await wideView(zoom, "two fingers")
        defer { window.isHidden = true }
        let s = try #require(view.scrollView as? DiagramScrollView)
        #expect(s.panGestureRecognizer.minimumNumberOfTouches == 2)
        #expect(s.isScrollEnabled && s.pinchGestureRecognizer?.isEnabled == true, "two fingers pan and pinch")
        // At rest a vertical drag is the list's either way, and so, with two fingers, is a sideways
        // one-finger drag on a wide diagram; a two-finger drag is the diagram's whichever way it goes.
        let up = CGPoint(x: 0, y: -40)
        let sideways = CGPoint(x: -40, y: 2)
        #expect(s.panBegins(up, touches: 2) && s.panBegins(sideways, touches: 2))
        #expect(!s.panBegins(up, touches: 1))
        // No touches (a trackpad or a mouse wheel on iPad): the one-finger rules.
        #expect(s.panBegins(sideways, touches: 0) && !s.panBegins(up, touches: 0))
        // An enclosing list's pan does not begin with two or more touches all on the diagram: a
        // `UITableView`'s took drags up from the diagram's pan (the demo's two-finger UI tests, which
        // drive real touches). With one touch, or a finger off the diagram, it is the list's.
        #expect(!s.enclosingPanBegins(touches: 2, inside: 2) && !s.enclosingPanBegins(touches: 3, inside: 3))
        #expect(s.enclosingPanBegins(touches: 1, inside: 1) && s.enclosingPanBegins(touches: 2, inside: 1))
        #expect(s.enclosingPanBegins(touches: 0, inside: 0))
        // Taps, the double tap and VoiceOver's scrolling are as with one finger.
        let (tap, doubleTap) = view.tapRecognizers
        #expect(tap.isEnabled && doubleTap.isEnabled)
        #expect(view.accessibilityScroll(.left))
        #expect((view.viewport?.visibleBounds.left ?? 0) > 0)
        // Pan only: two fingers still pan, and nothing pinches.
        view.zoom.gestures = .pan
        #expect(s.panGestureRecognizer.minimumNumberOfTouches == 2 && s.isScrollEnabled)
        #expect(s.pinchGestureRecognizer.map { !$0.isEnabled } ?? true)
        // No gestures ignore it: nothing pans.
        view.zoom.gestures = .none
        #expect(!s.isScrollEnabled && s.panGestureRecognizer.minimumNumberOfTouches == 1)
        // Back to one finger: one touch pans again, and two touches follow the one-finger rules.
        view.zoom = .inline
        #expect(s.panGestureRecognizer.minimumNumberOfTouches == 1 && s.isScrollEnabled)
        #expect(!s.panBegins(up, touches: 2) && s.panBegins(sideways, touches: 1))
        #expect(s.enclosingPanBegins(touches: 2, inside: 2), "one finger: the list's pan is not held back")
        // A new pan is no narrowing: a zoom stays.
        view.zoom(to: 2, animated: false)
        view.zoom.pan = .twoFingers
        #expect(view.isTransformed && abs(view.scale - 2) < 0.001)
        #expect(s.panGestureRecognizer.minimumNumberOfTouches == 2)
    }

    @Test func withDoubleTapOffTheTapDoesNotWaitForTheDoubleTap() async throws {
        let (view, window) = try await wideView(.inline, "double tap")
        defer { window.isHidden = true }
        let (tap, doubleTap) = view.tapRecognizers
        let delegate = try #require(tap.delegate)
        #expect(delegate.gestureRecognizer?(tap, shouldRequireFailureOf: doubleTap) == true, "double tap on: the tap waits")
        #expect(doubleTap.isEnabled)
        view.zoom.doubleTap = false
        #expect(delegate.gestureRecognizer?(tap, shouldRequireFailureOf: doubleTap) == false, "off: the tap fires at once")
        #expect(!doubleTap.isEnabled)
        #expect(delegate.gestureRecognizerShouldBegin?(doubleTap) == false)
        // Pan only has no double tap either, whatever `doubleTap` says.
        view.zoom = MermaidZoom(gestures: .pan)
        #expect(delegate.gestureRecognizer?(tap, shouldRequireFailureOf: doubleTap) == false)
        #expect(!doubleTap.isEnabled)
        // A double tap off is no narrowing: a zoom stays.
        view.zoom = .inline
        view.zoom(to: 2, animated: false)
        view.zoom.doubleTap = false
        #expect(view.isTransformed && abs(view.scale - 2) < 0.001)
    }

    @Test func anInnerMermaidZoomReplacesAnOuterOneWhole() async throws {
        // The outer modifier sets a fit and a largest zoom; the inner one sets only the gestures, so
        // the fit and the largest zoom are the inner value's defaults, not the outer one's.
        var outer = MermaidZoom(fit: .width, maxScale: 2)
        outer.doubleTap = false
        let root = VStack {
            MermaidView(TestSupport.samples[0].source + "\n%% inner zoom")
                .mermaidZoom(MermaidZoom(gestures: .pan))
            MermaidView(TestSupport.samples[0].source + "\n%% outer zoom")
        }
        .mermaidZoom(outer)
        .frame(width: 390)
        let controller = UIHostingController(rootView: root)
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        window.rootViewController = controller
        window.isHidden = false
        defer { window.isHidden = true }
        var views: [MermaidUIView] = []
        #expect(await waitUntil {
            controller.view.layoutIfNeeded()
            views = findMermaidViews(in: controller.view)
            return views.count == 2
        })
        let inner = try #require(views.first { $0.source.hasSuffix("inner zoom") })
        let other = try #require(views.first { $0.source.hasSuffix("outer zoom") })
        #expect(inner.zoom == MermaidZoom(gestures: .pan), "the inner value, whole: \(inner.zoom)")
        #expect(other.zoom == outer)
    }

    // A tap on empty space and a long press (view API design, section 3.1). The touches themselves are
    // the demo's UI tests (MerfolkDemoHostUITests); here, the recognizers and what they call.

    /// A point of `view` on no element, more than `margin` points from every one.
    func emptySpot(_ view: MermaidUIView, margin: CGFloat = 20) -> CGPoint? {
        for y in stride(from: CGFloat(2), to: view.bounds.height, by: 6) {
            for x in stride(from: CGFloat(2), to: view.bounds.width, by: 6) where view.element(at: CGPoint(x: x, y: y), tolerance: margin) == nil {
                return CGPoint(x: x, y: y)
            }
        }
        return nil
    }

    /// The centre of element `id` in view points.
    func centre(_ view: MermaidUIView, _ id: String) throws -> CGPoint {
        let fit = try #require(view.diagramFit())
        let element = try #require(view.diagram?.elements.first { $0.id == id })
        let frame = fit.toView(element.frame)
        return CGPoint(x: frame.midX, y: frame.midY)
    }

    @Test func aTapOnEmptySpaceCallsOnBackgroundTapNotOnTap() async throws {
        let view = MermaidUIView()
        var heard: [String] = []
        var presses: [MermaidPressEvent] = []
        view.onTap = { heard.append("tap \($0.id)") }
        view.onBackgroundTap = {
            presses.append($0)
            heard.append("background")
        }
        // Nothing before a diagram.
        view.handleTap(at: CGPoint(x: 5, y: 5))
        #expect(heard.isEmpty)
        view.setSource(TestSupport.samples[0].source + "\n%% background \(UUID().uuidString)")
        let window = host(view)
        defer { window.isHidden = true }
        #expect(await waitUntil { isReady(view) })
        window.layoutIfNeeded()
        let empty = try #require(emptySpot(view))
        view.handleTap(at: empty)
        #expect(heard == ["background"])
        let event = try #require(presses.first)
        #expect(event.diagram === view.diagram)
        #expect(event.element == nil && event.viewBounds == nil && event.viewFrame == nil)
        #expect(event.location == empty)
        // On an element, onTap; within the tolerance of one too.
        heard.removeAll()
        let c = try centre(view, "node:C")
        view.handleTap(at: c)
        #expect(heard == ["tap node:C"])
        // It waits for the double tap exactly when onTap does: not with the double tap off.
        let (tap, doubleTap) = view.tapRecognizers
        let delegate = try #require(tap.delegate)
        #expect(delegate.gestureRecognizer?(tap, shouldRequireFailureOf: doubleTap) == true)
        view.zoom.doubleTap = false
        #expect(delegate.gestureRecognizer?(tap, shouldRequireFailureOf: doubleTap) == false, "at once")
        // Nothing on an error with no diagram.
        heard.removeAll()
        view.setSource("venn-beta\n%% background error \(UUID().uuidString)")
        #expect(await waitUntil { if case .failed = view.state { true } else { false } })
        view.handleTap(at: empty)
        #expect(heard.isEmpty)
    }

    @Test func theLongPressRecognizerIsThereOnlyWithAnOnLongPress() async throws {
        let (view, window) = try await wideView(.inline, "long press")
        defer { window.isHidden = true }
        let longPress = view.longPressRecognizer
        // With nothing listening, no long press of the view's own: a host's context menu gets the hold.
        #expect(longPress.view == nil)
        var presses: [MermaidPressEvent] = []
        view.onLongPress = { presses.append($0) }
        #expect(longPress.view === view.scrollView)
        let (tap, _) = view.tapRecognizers
        let delegate = try #require(tap.delegate)
        #expect(delegate.gestureRecognizer?(tap, shouldRequireFailureOf: longPress) == true, "a long press is no tap")
        #expect(delegate.gestureRecognizerShouldBegin?(longPress) == true)
        // A new closure, as the SwiftUI view sets on every update, keeps the one recognizer.
        view.onLongPress = { presses.append($0) }
        #expect(view.scrollView.gestureRecognizers?.filter { $0 === longPress }.count == 1)
        // On an element: that element and its frame in the view.
        let b = try centre(view, "node:B")
        view.handleLongPress(at: b)
        let onB = try #require(presses.last)
        #expect(onB.element?.id == "node:B")
        #expect(onB.location == b)
        let fit = try #require(view.diagramFit())
        let element = try #require(view.diagram?.elements.first { $0.id == "node:B" })
        #expect(onB.viewFrame == fit.toView(element.frame))
        #expect(onB.diagram === view.diagram)
        // On empty space: none.
        if let empty = emptySpot(view, margin: 1) {
            view.tapTolerance = 0
            view.handleLongPress(at: empty)
            #expect(presses.last?.element == nil && presses.last?.viewBounds == nil)
        }
        // Not on a placeholder.
        view.clear()
        #expect(delegate.gestureRecognizerShouldBegin?(longPress) == false)
        // Gone with the handler.
        view.onLongPress = nil
        #expect(longPress.view == nil)
    }

    @Test func theVoiceOverActionIsThereOnlyWithAnOnBackgroundTap() async throws {
        let view = MermaidUIView()
        view.setSource(TestSupport.samples[0].source + "\n%% voiceover background \(UUID().uuidString)")
        let window = host(view)
        defer { window.isHidden = true }
        #expect(await waitUntil { isReady(view) })
        window.layoutIfNeeded()
        let children = try #require(view.accessibilityElements as? [UIAccessibilityElement])
        #expect(!children.isEmpty)
        func names(_ child: UIAccessibilityElement) -> [String] { child.accessibilityCustomActions?.map(\.name) ?? [] }
        #expect(children.allSatisfy { names($0) == ["Zoom in", "Zoom out"] })
        var presses: [MermaidPressEvent] = []
        view.onBackgroundTap = { presses.append($0) }
        // Every element carries it, first: there is no empty space for VoiceOver to activate.
        #expect(children.allSatisfy { names($0) == ["Open", "Zoom in", "Zoom out"] })
        let action = try #require(children.first?.accessibilityCustomActions?.first)
        #expect(action.actionHandler?(action) == true)
        let event = try #require(presses.first)
        #expect(event.element == nil && event.viewBounds == nil)
        #expect(event.location == CGPoint(x: view.bounds.midX, y: view.bounds.midY))
        // With no gestures that zoom, it is the only one.
        view.zoom.gestures = .pan
        #expect(children.allSatisfy { names($0) == ["Open"] })
        view.onBackgroundTap = nil
        #expect(children.allSatisfy { names($0).isEmpty })
    }

    @Test func withTheSummaryTheViewIsOneElementWithItsActionsThroughEveryStateChange() async throws {
        let view = MermaidUIView()
        view.accessibility = .summary
        view.setSource(TestSupport.samples[0].source + "\n%% summary \(UUID().uuidString)")
        let window = host(view)
        defer { window.isHidden = true }
        #expect(await waitUntil { isReady(view) })
        let d = try #require(view.diagram)
        #expect(view.isAccessibilityElement)
        #expect(view.accessibilityElements == nil, "no element children")
        #expect(view.accessibilityLabel == d.accessibilityLabel)
        func names() -> [String] { view.accessibilityCustomActions?.map(\.name) ?? [] }
        #expect(names() == ["Zoom in", "Zoom out"])
        #expect(!view.accessibilityTraits.contains(.button))
        #expect(view.accessibilityActivate() == false, "nothing to open")
        // "Open": a custom action, and VoiceOver's double tap.
        var presses: [MermaidPressEvent] = []
        view.onBackgroundTap = { presses.append($0) }
        #expect(names() == ["Open", "Zoom in", "Zoom out"])
        #expect(view.accessibilityTraits.contains(.button))
        #expect(view.accessibilityActivate())
        let open = try #require(view.accessibilityCustomActions?.first)
        #expect(open.actionHandler?(open) == true)
        #expect(presses.count == 2 && presses.allSatisfy { $0.element == nil })
        view.zoom.gestures = .pan
        #expect(names() == ["Open"])
        // The mode holds through every state change: new content (a placeholder, then its diagram), and
        // a reused row. Each state change set the view back to a container before.
        view.setSource(TestSupport.samples[1].source + "\n%% summary again \(UUID().uuidString)")
        #expect(view.isAccessibilityElement == false, "a placeholder is no element")
        #expect(await waitUntil { isReady(view) })
        #expect(view.isAccessibilityElement && view.accessibilityElements == nil)
        view.clear()
        view.setSource(TestSupport.samples[0].source + "\n%% summary reused \(UUID().uuidString)")
        #expect(await waitUntil { isReady(view) })
        #expect(view.isAccessibilityElement && view.accessibilityElements == nil)
        // Back to the elements: a container of one element each.
        view.accessibility = .elements
        #expect(view.isAccessibilityElement == false)
        #expect(!view.accessibilityTraits.contains(.button))
        let children = try #require(view.accessibilityElements as? [UIAccessibilityElement])
        #expect(children.count == view.diagram?.elements.count)
        #expect(view.accessibilityCustomActions == nil)
    }

    @Test func theSwiftUIAccessibilityModifierReachesTheView() async throws {
        let source = TestSupport.samples[0].source + "\n%% swiftui summary \(UUID().uuidString)"
        let root = VStack {
            MermaidView(source + "\n%% summary on").mermaidAccessibility(.summary)
            MermaidView(source + "\n%% summary off")
        }
        .frame(width: 390)
        let controller = UIHostingController(rootView: root)
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        window.rootViewController = controller
        window.isHidden = false
        defer { window.isHidden = true }
        var views: [MermaidUIView] = []
        #expect(await waitUntil {
            controller.view.layoutIfNeeded()
            views = findMermaidViews(in: controller.view)
            return views.count == 2 && views.allSatisfy { isReady($0) }
        })
        let on = try #require(views.first { $0.source.hasSuffix("summary on") })
        let off = try #require(views.first { $0.source.hasSuffix("summary off") })
        #expect(on.accessibility == .summary && on.isAccessibilityElement && on.accessibilityElements == nil)
        #expect(on.accessibilityLabel == on.diagram?.accessibilityLabel)
        #expect(off.accessibility == .elements && !off.isAccessibilityElement)
        #expect(((off.accessibilityElements as? [UIAccessibilityElement])?.count ?? 0) == off.diagram?.elements.count)
    }

    @Test func theSwiftUIModifiersReachTheView() async throws {
        var heard: [String] = []
        let root = VStack {
            MermaidView(TestSupport.samples[0].source + "\n%% presses on")
                .onMermaidBackgroundTap { _ in heard.append("background") }
                .onMermaidLongPress { heard.append("long press \($0.element?.id ?? "empty")") }
            MermaidView(TestSupport.samples[0].source + "\n%% presses off")
        }
        .frame(width: 390)
        let controller = UIHostingController(rootView: root)
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        window.rootViewController = controller
        window.isHidden = false
        defer { window.isHidden = true }
        var views: [MermaidUIView] = []
        #expect(await waitUntil {
            controller.view.layoutIfNeeded()
            views = findMermaidViews(in: controller.view)
            return views.count == 2 && views.allSatisfy { isReady($0) }
        })
        let on = try #require(views.first { $0.source.hasSuffix("presses on") })
        let off = try #require(views.first { $0.source.hasSuffix("presses off") })
        #expect(on.onBackgroundTap != nil && on.onLongPress != nil)
        #expect(on.longPressRecognizer.view === on.scrollView)
        #expect(off.onBackgroundTap == nil && off.onLongPress == nil)
        #expect(off.longPressRecognizer.view == nil, "no long press of the view's own, so a .contextMenu keeps working")
        controller.view.layoutIfNeeded()
        let empty = try #require(emptySpot(on))
        on.handleTap(at: empty)
        on.handleLongPress(at: try centre(on, "node:A"))
        #expect(heard == ["background", "long press node:A"])
    }

    func findMermaidViews(in view: UIView) -> [MermaidUIView] {
        if let m = view as? MermaidUIView { return [m] }
        return view.subviews.flatMap { findMermaidViews(in: $0) }
    }
}
#endif
