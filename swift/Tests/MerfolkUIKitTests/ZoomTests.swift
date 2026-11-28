// Pan and zoom: the transform maths, and MermaidUIView under zoom and scroll. Runs on the iOS Simulator.
#if canImport(UIKit)
import Foundation
import SwiftUI
import Testing
import UIKit
@_spi(Preview) import MerfolkCore
@_spi(Preview) @_spi(Internal) @testable import MerfolkUIKit
@testable import MerfolkSwiftUI

/// The transform maths: pure functions of sizes.
struct ZoomMathsTests {
    let floor: CGFloat = 11.0 / 14.0

    func close(_ a: CGFloat, _ b: CGFloat, _ eps: CGFloat = 0.0001) -> Bool { abs(a - b) < eps }

    @Test func aWideDiagramRestsAtTheReadableFloor() {
        let lv = MermaidZoomLevels(
            width: 1000, height: 200, in: CGSize(width: 390, height: 2000), fit: .readable, minimumTextSize: 11, fontSize: 14, maximumZoom: 4
        )
        #expect(close(lv.fit, 0.39))
        #expect(close(lv.readable, floor))
        #expect(close(lv.rest, floor))
        #expect(close(lv.zoomed, floor * 2))
        #expect(close(lv.minimum, 0.39))
        #expect(lv.maximum == 4)
        #expect(lv.stops.count == 3)
        // Double-tap: readable, then the close-up, then the whole diagram, then readable again.
        #expect(close(lv.nextStop(after: lv.rest), floor * 2))
        #expect(close(lv.nextStop(after: floor * 2), 0.39))
        #expect(close(lv.nextStop(after: 0.39), floor))
        // From a pinch between stops, the next one up.
        #expect(close(lv.nextStop(after: 0.5), floor))
        #expect(close(lv.nextStop(after: 3.5), 0.39))
        // A step of less than 1.2x is skipped, as on Android: just under readable goes to the close-up.
        #expect(close(lv.nextStop(after: 0.7), floor * 2))
    }

    @Test func theDefaultsMatchAndroid() {
        #expect(MermaidZoomLevels.defaultMaximumZoom == 4)
        #expect(MermaidZoomLevels.doubleTapStep == 1.2)
        #expect(MermaidZoomLevels.accessibilityZoomStep == 1.5)
    }

    @Test func theInitialOffsetCentresOnTheAnchorClamped() {
        let bounds = CGSize(width: 390, height: 160)
        let content = CGSize(width: 1000, height: 160)
        let none = UIEdgeInsets.zero
        // Near the left end: clamped to the left edge.
        #expect(DiagramFit.initialOffset(anchor: CGPoint(x: 60, y: 80), scale: 1, content: content, insets: none, in: bounds) == CGPoint(x: 0, y: 0))
        // Near the right end (a right-to-left chart's first node): clamped to the right edge.
        #expect(DiagramFit.initialOffset(anchor: CGPoint(x: 940, y: 80), scale: 1, content: content, insets: none, in: bounds) == CGPoint(x: 610, y: 0))
        // In the middle (a wide tree's root): centred.
        #expect(DiagramFit.initialOffset(anchor: CGPoint(x: 250, y: 40), scale: 2, content: CGSize(width: 2000, height: 320), insets: none, in: bounds)
            == CGPoint(x: 305, y: 0))
        // An axis that fits is centred by the insets, whatever the anchor.
        let small = CGSize(width: 200, height: 100)
        let insets = DiagramFit.centeringInsets(content: small, bounds: bounds)
        #expect(DiagramFit.initialOffset(anchor: CGPoint(x: 190, y: 90), scale: 1, content: small, insets: insets, in: bounds) == CGPoint(x: -95, y: -30))
    }

    @Test func fitWidthRestsAtTheFit() {
        let lv = MermaidZoomLevels(
            width: 1000, height: 200, in: CGSize(width: 390, height: 2000), fit: .width, minimumTextSize: 11, fontSize: 14, maximumZoom: 4
        )
        #expect(close(lv.rest, 0.39))
        #expect(close(lv.readable, floor))
        #expect(close(lv.nextStop(after: lv.rest), floor))
    }

    @Test func aSmallDiagramIsNeverScaledUpAtRest() {
        let lv = MermaidZoomLevels(
            width: 200, height: 100, in: CGSize(width: 390, height: 100), fit: .readable, minimumTextSize: 11, fontSize: 14, maximumZoom: 4
        )
        #expect(lv.fit == 1)
        #expect(lv.readable == 1)
        #expect(lv.rest == 1)
        #expect(lv.zoomed == 2)
        #expect(lv.stops == [1, 2])
        #expect(lv.nextStop(after: 2) == 1)
    }

    @Test func theZoomRangeAlwaysHoldsTheRestScale() {
        let lv = MermaidZoomLevels(
            width: 200, height: 100, in: CGSize(width: 390, height: 100), fit: .readable, minimumTextSize: 11, fontSize: 14, maximumZoom: 0.5
        )
        #expect(lv.maximum == 1)
        #expect(lv.zoomed == 1)
        #expect(lv.stops == [1])
    }

    @Test func theReadableFloorFollowsTheFontSize() {
        #expect(close(MermaidZoomLevels.readableFloor(minimumTextSize: 11, fontSize: 14), floor))
        #expect(MermaidZoomLevels.readableFloor(minimumTextSize: 11, fontSize: 10) == 1)
        #expect(MermaidZoomLevels.readableFloor(minimumTextSize: 11, fontSize: 0) == 0)
        #expect(MermaidZoomLevels.readableFloor(minimumTextSize: 0, fontSize: 14) == 0)
    }

    @Test func theDesiredSizeKeepsTheReadableFloor() {
        // Too wide: the view takes the width it is given, and the height of the readable scale.
        let wide = DiagramFit.desiredSize(width: 1000, height: 200, maxWidth: 390, minimumScale: floor)
        #expect(wide.width == 390)
        #expect(close(wide.height, 200 * floor))
        // Fits at more than the floor: the same as fit-width.
        let fits = DiagramFit.desiredSize(width: 450, height: 200, maxWidth: 390, minimumScale: floor)
        #expect(fits == DiagramFit.desiredSize(width: 450, height: 200, maxWidth: 390))
        // Narrow: its own size, never scaled up.
        #expect(DiagramFit.desiredSize(width: 200, height: 100, maxWidth: 390, minimumScale: floor) == CGSize(width: 200, height: 100))
        // No width given: the natural size.
        #expect(DiagramFit.desiredSize(width: 1000, height: 200, maxWidth: nil, minimumScale: floor) == CGSize(width: 1000, height: 200))
        // No floor: fit-width.
        #expect(close(DiagramFit.desiredSize(width: 1000, height: 200, maxWidth: 390, minimumScale: 0).height, 78))
    }

    @Test func placementMapsBothWays() {
        let insets = DiagramFit.centeringInsets(content: CGSize(width: 100, height: 400), bounds: CGSize(width: 300, height: 200))
        #expect(insets.left == 100 && insets.right == 100)
        #expect(insets.top == 0 && insets.bottom == 0)
        let fit = DiagramFit.placed(scale: 2, content: CGSize(width: 100, height: 400), offset: CGPoint(x: -100, y: 50), in: CGSize(width: 300, height: 200))
        #expect(fit.offsetX == 200)
        #expect(fit.offsetY == -50)
        let p = CGPoint(x: 13, y: 77)
        let back = fit.toDiagram(fit.toView(p))
        #expect(close(back.x, p.x) && close(back.y, p.y))
    }

    @Test func aZoomRectKeepsTheAnchorUnderTheFinger() {
        let anchor = CGPoint(x: 400, y: 60)
        let finger = CGPoint(x: 120, y: 30)
        let rect = DiagramFit.zoomRect(keeping: anchor, at: finger, scale: 2, in: CGSize(width: 390, height: 160))
        #expect(rect.size == CGSize(width: 195, height: 80))
        #expect(close((anchor.x - rect.minX) * 2, finger.x))
        #expect(close((anchor.y - rect.minY) * 2, finger.y))
    }

    @Test func theBackingStoreStaysInItsBudget() {
        // Small enough: exactly the zoom times the screen scale.
        #expect(close(DiagramFit.backingScale(size: CGSize(width: 400, height: 200), scale: 2, screenScale: 3, maxPixels: 2048 * 2048), 6))
        // Too big: capped so pixels stay within the budget.
        let s = DiagramFit.backingScale(size: CGSize(width: 2000, height: 1000), scale: 4, screenScale: 3, maxPixels: 2048 * 2048)
        #expect(s < 12)
        #expect(2000 * s * 1000 * s <= 2048 * 2048 + 1)
    }
}

/// MermaidUIView under zoom and scroll, in a real window.
@MainActor
struct ZoomViewTests {
    /// Eight nodes left to right: far wider than a phone.
    static let wide = """
        flowchart LR
          A[Write the code] --> B[Open a pull request] --> C{Review passes?}
          C -->|yes| D[Merge to main] --> E([Build the release]) --> F[Ship to the store]
          C -->|no| G(Fix the comments) --> B
          F --> H((Done))
        """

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

    func waitUntil(_ seconds: Double = 5, _ condition: () -> Bool) async -> Bool {
        let deadline = Date().addingTimeInterval(seconds)
        while !condition() {
            if Date() > deadline { return false }
            try? await Task.sleep(nanoseconds: 10_000_000)
        }
        return true
    }

    /// As authored: these tests need diagrams wider than the view, to pan and zoom.
    func ready(_ source: String, fit: MermaidFit = .readable) async throws -> (MermaidUIView, UIWindow) {
        let view = MermaidUIView()
        view.options.adaptation = .asAuthored
        view.fit = fit
        view.setSource(source)
        let window = host(view)
        #expect(await waitUntil {
            if case .ready = view.state { return true }
            return false
        })
        window.layoutIfNeeded()
        view.displayNow()
        return (view, window)
    }

    func scroll(_ view: MermaidUIView) throws -> DiagramScrollView {
        try #require(view.scrollView as? DiagramScrollView)
    }

    @Test func aWideDiagramRestsReadableAndPansSideways() async throws {
        let (view, window) = try await ready(Self.wide)
        let d = try #require(view.diagram)
        let floor = 11.0 / 14.0
        #expect(d.width * floor > 390, "the sample is wider than the view at the readable floor")
        #expect(abs(view.zoomScale - floor) < 0.001)
        #expect(view.bounds.width == 390)
        #expect(abs(view.bounds.height - d.height * floor) < 0.5, "the view is as tall as the readable diagram")
        let s = try scroll(view)
        #expect(s.canScrollHorizontally)
        #expect(!s.canScrollVertically, "a vertical drag goes to an enclosing scroll view")
        // Starts at the leading edge.
        #expect(view.viewport?.visibleRect.minX == 0)
        window.isHidden = true
    }

    @Test func fitWidthShowsTheWholeDiagram() async throws {
        let (view, window) = try await ready(Self.wide, fit: .width)
        let d = try #require(view.diagram)
        #expect(abs(view.zoomScale - 390 / d.width) < 0.001)
        let s = try scroll(view)
        #expect(!s.canScrollHorizontally && !s.canScrollVertically)
        // Switching the fit is a new transform and height, not a re-layout.
        // MermaidDebug counts the whole process and other tests run in parallel: count this view's renders.
        let renders = view.renderCount
        let diagram = view.diagram
        view.fit = .readable
        window.layoutIfNeeded()
        #expect(abs(view.zoomScale - 11.0 / 14.0) < 0.001)
        #expect(abs(view.bounds.height - d.height * 11.0 / 14.0) < 0.5)
        #expect(view.renderCount == renders, "no re-layout")
        #expect(view.diagram === diagram, "the same scene")
        window.isHidden = true
    }

    @Test func tapsFollowTheScroll() async throws {
        let (view, window) = try await ready(Self.wide)
        var taps: [String] = []
        view.onTap = { taps.append($0.id) }
        let d = try #require(view.diagram)
        let h = try #require(d.elements.first { $0.id == "node:H" })
        // The last node starts off screen: not tappable, and its accessibility frame is past the edge.
        let before = try #require(view.diagramFit()).toView(h.frame)
        #expect(before.minX > view.bounds.maxX)
        #expect(view.element(at: CGPoint(x: before.midX, y: before.midY), tolerance: 12) == nil)
        // Scrolled to the end, it is on screen and hit where it is drawn.
        let s = try scroll(view)
        s.setContentOffset(CGPoint(x: s.contentSize.width - s.bounds.width, y: 0), animated: false)
        let after = try #require(view.diagramFit()).toView(h.frame)
        #expect(after.maxX <= view.bounds.maxX + 0.5)
        #expect(abs((before.minX - after.minX) - s.contentOffset.x) < 0.5)
        #expect(view.element(at: CGPoint(x: after.midX, y: after.midY), tolerance: 12)?.id == "node:H")
        let children = try #require(view.accessibilityElements as? [UIAccessibilityElement])
        let child = try #require(children.first { $0.accessibilityIdentifier == "node:H" })
        #expect(abs(child.accessibilityFrameInContainerSpace.minX - after.minX) < 0.5, "accessibility frames follow the scroll")
        #expect(child.accessibilityActivate())
        #expect(taps == ["node:H"])
        window.isHidden = true
    }

    @Test func zoomIsATransformWithZeroRelayouts() async throws {
        let (view, window) = try await ready(TestSupport.samples[0].source + "\n%% zoom")
        var viewports: [MermaidViewport] = []
        view.onViewportChange = { viewports.append($0) }
        // Per view: MermaidDebug counts the whole process and other tests run in parallel.
        let renders = view.renderCount
        let height = view.bounds.height
        let d = try #require(view.diagram)
        let c = try #require(d.elements.first { $0.id == "node:C" })

        view.setZoomScale(2, animated: false)
        window.layoutIfNeeded()
        view.displayNow()
        #expect(abs(view.zoomScale - 2) < 0.001)
        #expect(view.bounds.height == height, "zoom never resizes the view")
        let s = try scroll(view)
        #expect(s.canScrollVertically, "a zoomed diagram taller than the view pans both ways")
        // Hit testing in diagram points under the zoom: the drawn node, and the tolerance shrinks.
        let fit = try #require(view.diagramFit())
        #expect(fit.scale == view.zoomScale)
        let onScreen = fit.toView(c.frame)
        if view.bounds.contains(CGPoint(x: onScreen.midX, y: onScreen.midY)) {
            #expect(view.element(at: CGPoint(x: onScreen.midX, y: onScreen.midY), tolerance: 12)?.id == "node:C")
        }
        let children = try #require(view.accessibilityElements as? [UIAccessibilityElement])
        let child = try #require(children.first { $0.accessibilityIdentifier == "node:C" })
        #expect(abs(child.accessibilityFrameInContainerSpace.width - c.frame.width * 2) < 0.5, "accessibility frames follow the zoom")
        #expect(viewports.isEmpty, "reported on the next turn of the run loop, not inside the zoom")
        #expect(await waitUntil { viewports.last.map { abs($0.scale - 2) < 0.001 } == true })

        view.resetZoom(animated: false)
        window.layoutIfNeeded()
        #expect(view.viewport?.isAtRest == true)
        #expect(view.renderCount == renders, "no re-layout")
        #expect(view.diagram === d, "the same scene")
        window.isHidden = true
    }

    @Test func highZoomDrawsTheVisiblePartSharp() async throws {
        let (view, window) = try await ready(Self.wide)
        let d = try #require(view.diagram)
        view.setZoomScale(10, animated: false)
        view.displayNow()
        let z = view.zoomScale
        #expect(abs(z - 4) < 0.001, "clamped to the default largest zoom")
        let screen = window.screen.scale
        let pixels = d.width * view.backingScale * d.height * view.backingScale
        #expect(pixels <= DiagramViewport.maxBackingPixels + 1, "the zoomed view stays in its pixel budget")
        if d.width * z * screen * d.height * z * screen > DiagramViewport.maxBackingPixels {
            #expect(view.backingScale < z * screen)
            #expect(view.showsDetail, "the detail view draws what is on screen at full resolution")
        }
        view.resetZoom(animated: false)
        view.displayNow()
        #expect(!view.showsDetail)
        window.isHidden = true
    }

    @Test func aStreamKeepsTheZoomAndANewSourceResetsIt() async throws {
        let view = MermaidUIView()
        let window = host(view)
        let tag = UUID().uuidString
        let first = "flowchart TD\n  zA[Start] --> zB{Ok?}\n  %% \(tag)\n"
        view.setSource(first, isComplete: false)
        #expect(await waitUntil { view.diagram != nil })
        window.layoutIfNeeded()
        view.setZoomScale(2, animated: false)
        let grown = first + "  zB -->|yes| zC([Done])\n"
        view.setSource(grown, isComplete: false)
        #expect(await waitUntil { view.diagram?.elements.contains { $0.id == "node:zC" } == true })
        window.layoutIfNeeded()
        #expect(abs(view.zoomScale - 2) < 0.001, "a growing stream keeps the user's zoom")
        view.setSource("flowchart TD\n  zX --> zY\n%% \(tag)")
        #expect(await waitUntil { view.diagram?.elements.contains { $0.id == "node:zX" } == true })
        window.layoutIfNeeded()
        #expect(view.viewport?.isAtRest == true, "a new diagram starts at rest")
        window.isHidden = true
    }

    @Test func aRightToLeftChartOpensAtItsRightEnd() async throws {
        let rl = Self.wide.replacingOccurrences(of: "flowchart LR", with: "flowchart RL")
        let (view, window) = try await ready(rl)
        let d = try #require(view.diagram)
        let v = try #require(view.viewport)
        #expect(abs(v.visibleRect.maxX - d.width) < 0.5, "the first node is at the right end, and so is the view")
        #expect(view.accessibilityPerformEscape() == false, "the initial fit is rest for the escape gesture")
        // Panned to the left end and escaped: back to the right end.
        try scroll(view).setContentOffset(.zero, animated: false)
        #expect(view.accessibilityPerformEscape())
        #expect(abs((view.viewport?.visibleRect.maxX ?? 0) - d.width) < 0.5)
        window.isHidden = true
    }

    @Test func aChartInsideASubgraphOpensAtItsEdgeToo() async throws {
        // The subgraph spans the diagram and is first in reading order: the view opens on the first
        // node instead, so left-to-right opens at the left edge and right-to-left at the right edge.
        let body = Self.wide.replacingOccurrences(of: "flowchart LR\n", with: "").replacingOccurrences(of: "\n", with: "\n  ")
        for direction in ["LR", "RL"] {
            let (view, window) = try await ready("flowchart \(direction)\n  subgraph S[Everything]\n  \(body)\n  end\n")
            let d = try #require(view.diagram)
            #expect(d.elements.first?.kind == .cluster)
            let v = try #require(view.viewport)
            #expect(v.visibleRect.width < d.width - 1, "\(direction): the diagram overflows")
            if direction == "LR" {
                #expect(abs(v.visibleRect.minX) < 0.5, "LR opens at the left edge")
            } else {
                #expect(abs(v.visibleRect.maxX - d.width) < 0.5, "RL opens at the right edge")
            }
            window.isHidden = true
        }
    }

    @Test func verticalDragsGoToTheListAtTheEdges() async throws {
        let (view, window) = try await ready(Self.wide)
        let s = try scroll(view)
        let up = CGPoint(x: 0, y: -20)  // finger moving up: shows what is below
        let down = CGPoint(x: 0, y: 20)
        #expect(s.takesDrag(CGPoint(x: -20, y: 5)), "sideways: the diagram pans")
        #expect(!s.takesDrag(up) && !s.takesDrag(down), "at rest every vertical drag is the list's")
        view.setZoomScale(2, animated: false)
        s.setContentOffset(CGPoint(x: s.contentOffset.x, y: -s.contentInset.top), animated: false)
        #expect(s.takesDrag(up), "zoomed, at the top: up pans the diagram")
        #expect(!s.takesDrag(down), "zoomed, at the top: down goes to the list")
        s.setContentOffset(CGPoint(x: s.contentOffset.x, y: s.contentSize.height + s.contentInset.bottom - s.bounds.height), animated: false)
        #expect(!s.takesDrag(up), "zoomed, at the bottom: up goes to the list")
        #expect(s.takesDrag(down))
        window.isHidden = true
    }

    @Test func voiceOverCanZoomInAndOut() async throws {
        let (view, window) = try await ready(Self.wide)
        let renders = view.renderCount
        let children = try #require(view.accessibilityElements as? [UIAccessibilityElement])
        let child = try #require(children.first)
        let actions = try #require(child.accessibilityCustomActions)
        #expect(actions.map(\.name) == ["Zoom in", "Zoom out"])
        let zoomIn = try #require(actions[0].actionHandler)
        let zoomOut = try #require(actions[1].actionHandler)
        let rest = view.zoomScale
        #expect(zoomIn(actions[0]))
        #expect(abs(view.zoomScale - rest * 1.5) < 0.001)
        #expect(view.bounds.contains(child.accessibilityFrameInContainerSpace), "the focused element stays on screen")
        var steps = 0
        while zoomOut(actions[1]) && steps < 10 { steps += 1 }
        #expect(steps >= 2)
        #expect(abs(view.zoomScale - (view.viewport?.minimumScale ?? 0)) < 0.001, "clamped to the whole diagram")
        #expect(!zoomOut(actions[1]), "at the end of the range: false")
        #expect(view.renderCount == renders, "no re-layout")
        view.isZoomEnabled = false
        #expect(child.accessibilityCustomActions == nil, "no zoom actions with zoom off")
        window.isHidden = true
    }

    @Test func viewportReportsAreDeferredAndCoalesced() async throws {
        let (view, window) = try await ready(Self.wide)
        var viewports: [MermaidViewport] = []
        view.onViewportChange = { viewports.append($0) }
        view.setZoomScale(1.2, animated: false)
        view.setZoomScale(1.6, animated: false)
        view.maximumZoom = 2.5
        view.setZoomScale(2, animated: false)
        #expect(viewports.isEmpty, "never called from inside the change")
        #expect(await waitUntil { !viewports.isEmpty })
        try? await Task.sleep(nanoseconds: 50_000_000)
        #expect(viewports.count == 1, "one report for one turn: \(viewports)")
        #expect(abs((viewports.last?.scale ?? 0) - 2) < 0.001, "the latest viewport")
        window.isHidden = true
    }

    @Test func zoomCanBeTurnedOff() async throws {
        let (view, window) = try await ready(Self.wide)
        #expect(view.maximumZoom == 4, "the default, as on Android")
        view.setZoomScale(2, animated: false)
        view.isZoomEnabled = false
        #expect(abs(view.zoomScale - 11.0 / 14.0) < 0.001, "turning zoom off returns to the initial fit")
        view.setZoomScale(3, animated: false)
        #expect(abs(view.zoomScale - 11.0 / 14.0) < 0.001)
        // Still pans sideways.
        #expect(try scroll(view).canScrollHorizontally)
        window.isHidden = true
    }

    @Test func theEscapeGestureReturnsToRest() async throws {
        let (view, window) = try await ready(Self.wide)
        #expect(view.accessibilityPerformEscape() == false, "at rest the escape is not ours")
        #expect(view.accessibilityScroll(.left), "a three-finger swipe pans")
        #expect((view.viewport?.visibleRect.minX ?? 0) > 0)
        #expect(view.accessibilityScroll(.up) == false, "nothing to scroll vertically: the list scrolls")
        #expect(view.accessibilityPerformEscape())
        #expect(view.viewport?.visibleRect.minX == 0)
        window.isHidden = true
    }

    @Test func swiftUIViewsInAListTakeTheirRestHeight() async throws {
        let sources = (0..<30).map { i in i % 2 == 0 ? Self.wide + "\n%% list \(i)" : TestSupport.samples[i % 5].source + "\n%% list \(i)" }
        let root = List(Array(sources.enumerated()), id: \.offset) { item in
            MermaidView(item.element)
        }
        .mermaidFit(.readable)
        let controller = UIHostingController(rootView: root)
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        window.rootViewController = controller
        window.isHidden = false
        // Only rows on screen: the list keeps prefetched and reusable cells hidden, and SwiftUI does
        // not update a hidden row (its diagram can arrive while its height is the placeholder's) until
        // the row is shown again.
        func rowsOnScreen() -> [MermaidUIView] {
            controller.view.layoutIfNeeded()
            return findMermaidViews(in: controller.view).filter { isOnScreen($0, in: window) }
        }
        func atRest(_ v: MermaidUIView) -> Bool {
            v.diagram != nil && abs(v.bounds.height - v.sizeThatFits(CGSize(width: v.bounds.width, height: .infinity)).height) < 1
        }
        func describe(_ views: [MermaidUIView]) -> String {
            "\(views.map { "\($0.source.suffix(7)): \($0.bounds.size) \($0.diagram.map { "\($0.size)" } ?? "-")" })"
        }
        var views: [MermaidUIView] = []
        // Rows take their real height once SwiftUI hears the diagram is ready, a turn later.
        let settled = await waitUntil(10) {
            views = rowsOnScreen()
            return !views.isEmpty && views.allSatisfy(atRest)
        }
        #expect(settled, "rows: \(describe(views))")
        controller.view.setNeedsLayout()
        controller.view.layoutIfNeeded()
        for view in views {
            let d = try #require(view.diagram)
            let expected = view.sizeThatFits(CGSize(width: view.bounds.width, height: .infinity))
            #expect(abs(view.bounds.height - expected.height) < 1, "row height \(view.bounds.height) vs \(expected.height)")
            #expect(view.fit == .readable)
            if d.width * 11.0 / 14.0 > view.bounds.width {
                #expect(try scroll(view).canScrollHorizontally)
                #expect(try !scroll(view).canScrollVertically)
            }
        }
        // Scrolled down row by row, each row that comes on screen (prefetched while hidden, or new)
        // takes its rest height too.
        let list = try #require(findList(in: controller.view))
        for row in 1..<12 {
            list.scrollToItem(at: IndexPath(item: row, section: 0), at: .top, animated: false)
            let tag = "list \(row)"
            let rested = await waitUntil(10) {
                views = rowsOnScreen()
                return views.contains { $0.source.hasSuffix(tag) } && views.allSatisfy(atRest)
            }
            #expect(rested, "row \(row): \(describe(views))")
        }
        window.isHidden = true
    }

    /// No ancestor is hidden, and some of it is inside the window.
    func isOnScreen(_ view: UIView, in window: UIWindow) -> Bool {
        var next: UIView? = view
        while let v = next {
            if v.isHidden || v.alpha == 0 { return false }
            next = v.superview
        }
        return view.convert(view.bounds, to: window).intersects(window.bounds)
    }

    /// The list's collection view.
    func findList(in view: UIView) -> UICollectionView? {
        var stack = [view]
        while !stack.isEmpty {
            let next = stack.removeFirst()
            if let list = next as? UICollectionView { return list }
            stack.append(contentsOf: next.subviews)
        }
        return nil
    }

    func findMermaidViews(in view: UIView) -> [MermaidUIView] {
        var found: [MermaidUIView] = []
        var stack = [view]
        while let next = stack.popLast() {
            if let m = next as? MermaidUIView { found.append(m) } else { stack.append(contentsOf: next.subviews) }
        }
        return found
    }
}
#endif
