import MerfolkSwiftUI
import MerfolkUIKit
import SwiftUI
import UIKit
import XCTest

/// The full-screen viewers presented and dismissed for real, inside the demo app (the package's own
/// tests run with no app, where nothing can be presented): `MermaidViewerController` hands its zoom to
/// `onClose` once, whether its close button, VoiceOver's escape or code dismissed it, a tab bar
/// controller it is in was dismissed, it was covered and dismissed from below, or it was popped past
/// while hidden; and, with no word from UIKit, as it is let go, hidden under another screen of a stack
/// that was dismissed, or moved while hidden into a container thrown away; pushed inside a presented
/// navigation stack, its close button and the escape go back and leave the stack presented; SwiftUI's
/// `MermaidViewer` in a full-screen cover hands its zoom back through its `MermaidViewportState` when
/// the cover is dismissed from code. Its close button (the environment's `dismiss`) is the demo's UI
/// test's, MerfolkDemoViewerUITests.
@MainActor
final class ViewerPresentationTests: XCTestCase {
    private let source = "flowchart LR\n  A[Write the code] --> B[Open a pull request] --> C{Review passes?}\n  C -->|yes| D[Merge to main] --> E([Build the release])"

    /// The controller things are presented on: the top of the demo's key window.
    private func top() throws -> UIViewController {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let window = try XCTUnwrap(scenes.flatMap(\.windows).first { $0.isKeyWindow } ?? scenes.first?.windows.first)
        var top = try XCTUnwrap(window.rootViewController)
        while let next = top.presentedViewController { top = next }
        return top
    }

    private func wait(_ what: String, timeout: TimeInterval = 30, _ condition: () -> Bool) async {
        let deadline = Date().addingTimeInterval(timeout)
        while !condition() {
            if Date() > deadline {
                XCTFail("timed out waiting for \(what)")
                return
            }
            try? await Task.sleep(nanoseconds: 20_000_000)
        }
    }

    private func button(_ label: String, in view: UIView) -> UIButton? {
        if let b = view as? UIButton, b.accessibilityLabel == label { return b }
        for sub in view.subviews { if let b = button(label, in: sub) { return b } }
        return nil
    }

    private func mermaidView(in view: UIView) -> MermaidUIView? {
        if let m = view as? MermaidUIView { return m }
        for sub in view.subviews { if let m = mermaidView(in: sub) { return m } }
        return nil
    }

    /// A viewer presented from the top controller, started from a zoom of 2, laid out.
    private func presented() async throws -> MermaidViewerController {
        let diagram = try await MermaidDiagram.render(source, width: 390)
        let viewer = MermaidViewerController(diagram: diagram, source: source)
        viewer.restoreViewport(MermaidViewportSnapshot(scale: 2, center: CGPoint(x: diagram.width / 2, y: diagram.height / 2)))
        try top().present(viewer, animated: false)
        await wait("the viewer laid out") { viewer.mermaidView.viewport != nil && viewer.view.window != nil }
        return viewer
    }

    func testTheControllerHandsItsZoomBackWhenDismissedFromCode() async throws {
        let viewer = try await presented()
        var closed: [MermaidViewportSnapshot?] = []
        viewer.onClose = { closed.append($0) }
        XCTAssertEqual(viewer.mermaidView.scale, 2, accuracy: 0.001, "started from the row's zoom")
        viewer.mermaidView.zoom(to: 3, animated: false)
        // Dismissed by its presenter, from code.
        viewer.presentingViewController?.dismiss(animated: false)
        await wait("onClose") { !closed.isEmpty }
        XCTAssertEqual(closed.count, 1)
        XCTAssertEqual(try XCTUnwrap(closed.first ?? nil).scale, 3, accuracy: 0.001)
    }

    func testTheCloseButtonDismissesAndHandsTheZoomBackOnce() async throws {
        let viewer = try await presented()
        var closed: [MermaidViewportSnapshot?] = []
        viewer.onClose = { closed.append($0) }
        let close = try XCTUnwrap(button("Close", in: viewer.view))
        close.sendActions(for: .touchUpInside)
        await wait("dismissed") { viewer.presentingViewController == nil && !closed.isEmpty }
        try await Task.sleep(nanoseconds: 300_000_000)
        XCTAssertEqual(closed.count, 1, "once")
        XCTAssertEqual(try XCTUnwrap(closed.first ?? nil).scale, 2, accuracy: 0.001)
    }

    func testVoiceOversEscapeClosesTheViewerAtItsFit() async throws {
        let viewer = try await presented()
        var closed: [MermaidViewportSnapshot?] = []
        viewer.onClose = { closed.append($0) }
        // Zoomed: the diagram view takes the escape and returns to its fit; then the controller closes.
        XCTAssertTrue(viewer.mermaidView.accessibilityPerformEscape())
        XCTAssertNotNil(viewer.presentingViewController)
        XCTAssertFalse(viewer.mermaidView.accessibilityPerformEscape())
        XCTAssertTrue(viewer.accessibilityPerformEscape())
        await wait("dismissed") { viewer.presentingViewController == nil && !closed.isEmpty }
        XCTAssertEqual(closed.count, 1)
        XCTAssertNil(closed.first ?? nil, "at its fit: nothing to hand back")
    }

    /// A viewer started from a zoom of 2, not yet shown.
    private func viewer() async throws -> MermaidViewerController {
        let diagram = try await MermaidDiagram.render(source, width: 390)
        let viewer = MermaidViewerController(diagram: diagram, source: source)
        viewer.restoreViewport(MermaidViewportSnapshot(scale: 2, center: CGPoint(x: diagram.width / 2, y: diagram.height / 2)))
        return viewer
    }

    /// A navigation stack presented full screen from the top controller, its root shown.
    private func presentedStack() throws -> (UINavigationController, UIViewController) {
        let root = UIViewController()
        let nav = UINavigationController(rootViewController: root)
        nav.modalPresentationStyle = .fullScreen
        try top().present(nav, animated: false)
        return (nav, root)
    }

    func testPushedInsideAPresentedStackCloseGoesBackAndTheStackStays() async throws {
        let (nav, root) = try presentedStack()
        await wait("the stack shown") { nav.view.window != nil }
        var closed: [MermaidViewportSnapshot?] = []
        for _ in 0..<2 {
            let viewer = try await viewer()
            viewer.onClose = { closed.append($0) }
            nav.pushViewController(viewer, animated: false)
            await wait("the viewer laid out") { viewer.mermaidView.viewport != nil && viewer.view.window != nil }
            // UIKit gives a controller pushed inside a presented stack a presenting controller too.
            XCTAssertNotNil(viewer.presentingViewController)
            viewer.mermaidView.zoom(to: 3, animated: false)
            let count = closed.count
            try XCTUnwrap(button("Close", in: viewer.view)).sendActions(for: .touchUpInside)
            await wait("popped") { nav.topViewController === root && closed.count > count }
            XCTAssertNotNil(nav.presentingViewController, "the stack is still presented")
            XCTAssertEqual(nav.viewControllers.count, 1)
        }
        // Each time it went, once, with its zoom.
        XCTAssertEqual(closed.count, 2)
        for c in closed { XCTAssertEqual(try XCTUnwrap(c).scale, 3, accuracy: 0.001) }
        // VoiceOver's escape at its fit goes back too.
        let viewer = try await viewer()
        var escaped = 0
        viewer.onClose = { _ in escaped += 1 }
        nav.pushViewController(viewer, animated: false)
        await wait("the viewer laid out") { viewer.mermaidView.viewport != nil && viewer.view.window != nil }
        viewer.mermaidView.resetZoom(animated: false)
        XCTAssertTrue(viewer.accessibilityPerformEscape())
        await wait("popped by the escape") { nav.topViewController === root && escaped == 1 }
        XCTAssertNotNil(nav.presentingViewController, "the stack is still presented")
        nav.dismiss(animated: false)
        await wait("the stack dismissed") { nav.presentingViewController == nil }
        XCTAssertEqual(escaped, 1)
    }

    func testDismissedWithAPresentedTabBarControllerItHandsTheZoomBackOnce() async throws {
        let viewer = try await viewer()
        var closed: [MermaidViewportSnapshot?] = []
        viewer.onClose = { closed.append($0) }
        let tabs = UITabBarController()
        tabs.viewControllers = [viewer]
        tabs.modalPresentationStyle = .fullScreen
        let base = try top()
        base.present(tabs, animated: false)
        await wait("the viewer laid out") { viewer.mermaidView.viewport != nil && viewer.view.window != nil }
        viewer.mermaidView.zoom(to: 3, animated: false)
        // Its container is dismissed, not the viewer.
        base.dismiss(animated: true)
        await wait("onClose") { !closed.isEmpty && tabs.presentingViewController == nil }
        try await Task.sleep(nanoseconds: 300_000_000)
        XCTAssertEqual(closed.count, 1, "once")
        XCTAssertEqual(try XCTUnwrap(closed.first ?? nil).scale, 3, accuracy: 0.001)
    }

    func testCoveredThenDismissedFromBelowItHandsTheZoomBackOnce() async throws {
        let viewer = try await presented()
        var closed: [MermaidViewportSnapshot?] = []
        viewer.onClose = { closed.append($0) }
        let base = try XCTUnwrap(viewer.presentingViewController)
        // Covered full screen: it disappears but has not gone.
        let cover = UIViewController()
        cover.modalPresentationStyle = .fullScreen
        viewer.present(cover, animated: false)
        await wait("covered") { cover.view.window != nil && viewer.view.window == nil }
        XCTAssertTrue(closed.isEmpty, "covered is not closed")
        // Both dismissed from below.
        base.dismiss(animated: true)
        await wait("onClose") { !closed.isEmpty && viewer.presentingViewController == nil }
        try await Task.sleep(nanoseconds: 300_000_000)
        XCTAssertEqual(closed.count, 1, "once")
        XCTAssertEqual(try XCTUnwrap(closed.first ?? nil).scale, 2, accuracy: 0.001)
    }

    func testHiddenUnderAPushAndPoppedPastItHandsTheZoomBackOnce() async throws {
        let (nav, root) = try presentedStack()
        let viewer = try await viewer()
        var closed: [MermaidViewportSnapshot?] = []
        viewer.onClose = { closed.append($0) }
        nav.pushViewController(viewer, animated: false)
        await wait("the viewer laid out") { viewer.mermaidView.viewport != nil && viewer.view.window != nil }
        // Another screen pushed over it: hidden, not gone.
        nav.pushViewController(UIViewController(), animated: false)
        await wait("hidden") { viewer.view.window == nil }
        XCTAssertTrue(closed.isEmpty, "hidden is not closed")
        // Popped past it, back to the root: it never shows again.
        nav.popToRootViewController(animated: true)
        await wait("onClose") { !closed.isEmpty && nav.topViewController === root }
        try await Task.sleep(nanoseconds: 300_000_000)
        XCTAssertEqual(closed.count, 1, "once")
        XCTAssertEqual(try XCTUnwrap(closed.first ?? nil).scale, 2, accuracy: 0.001)
        nav.dismiss(animated: false)
        await wait("the stack dismissed") { nav.presentingViewController == nil }
    }

    /// Hidden under another pushed screen when its whole presented stack is dismissed: UIKit tells only
    /// the screen on top, so the viewer heard nothing and `onClose` never ran. It runs as the viewer is
    /// let go with the stack, once.
    func testHiddenUnderAPushWhenItsStackIsDismissedItHandsTheZoomBackOnce() async throws {
        var closed: [MermaidViewportSnapshot?] = []
        weak var gone: MermaidViewerController?
        try await {
            let (nav, _) = try presentedStack()
            let viewer = try await viewer()
            viewer.onClose = { closed.append($0) }
            nav.pushViewController(viewer, animated: false)
            await wait("the viewer laid out") { viewer.mermaidView.viewport != nil && viewer.view.window != nil }
            viewer.mermaidView.zoom(to: 3, animated: false)
            nav.pushViewController(UIViewController(), animated: false)
            await wait("hidden") { viewer.view.window == nil }
            gone = viewer
            nav.dismiss(animated: true)
            await wait("the stack dismissed") { nav.presentingViewController == nil }
            XCTAssertTrue(closed.isEmpty, "UIKit said nothing to the hidden viewer")
        }()
        await wait("onClose") { !closed.isEmpty }
        try await Task.sleep(nanoseconds: 300_000_000)
        XCTAssertNil(gone, "let go with its stack")
        XCTAssertEqual(closed.count, 1, "once")
        XCTAssertEqual(try XCTUnwrap(closed.first ?? nil).scale, 3, accuracy: 0.001)
    }

    /// Taken out of its stack while hidden and pushed onto another stack in the same turn, so it moved
    /// and was not closed, and that stack then thrown away without showing it: no UIKit callback. It
    /// hands its zoom back as it is let go with that stack, once.
    func testMovedWhileHiddenIntoAContainerThrownAwayItHandsTheZoomBackOnce() async throws {
        var closed: [MermaidViewportSnapshot?] = []
        weak var gone: MermaidViewerController?
        let (nav, root) = try presentedStack()
        try await {
            let viewer = try await viewer()
            viewer.onClose = { closed.append($0) }
            nav.pushViewController(viewer, animated: false)
            await wait("the viewer laid out") { viewer.mermaidView.viewport != nil && viewer.view.window != nil }
            let cover = UIViewController()
            nav.pushViewController(cover, animated: false)
            await wait("hidden") { viewer.view.window == nil }
            var other: UINavigationController? = UINavigationController(rootViewController: UIViewController())
            // One turn: out of the presented stack, onto the other.
            nav.viewControllers = [root, cover]
            other?.pushViewController(viewer, animated: false)
            gone = viewer
            try await Task.sleep(nanoseconds: 300_000_000)
            XCTAssertTrue(closed.isEmpty, "moved, not gone")
            XCTAssertNotNil(viewer.parent)
            // The other stack is thrown away, never shown.
            other = nil
        }()
        await wait("onClose") { !closed.isEmpty }
        try await Task.sleep(nanoseconds: 300_000_000)
        XCTAssertNil(gone, "let go with the other stack")
        XCTAssertEqual(closed.count, 1, "once")
        XCTAssertEqual(try XCTUnwrap(closed.first ?? nil).scale, 2, accuracy: 0.001)
        nav.dismiss(animated: false)
        await wait("the stack dismissed") { nav.presentingViewController == nil }
    }

    final class Presenter: ObservableObject {
        @Published var shown = false
    }

    struct Covering: View {
        @ObservedObject var presenter: Presenter
        let diagram: MermaidDiagram
        let viewport: MermaidViewportState
        let dismissed: () -> Void

        var body: some View {
            Color.clear.fullScreenCover(isPresented: $presenter.shown, onDismiss: dismissed) {
                MermaidViewer(diagram, viewport: viewport)
            }
        }
    }

    func testTheSwiftUIViewersStateHandsItsZoomBackWhenTheCoverIsDismissedFromCode() async throws {
        let diagram = try await MermaidDiagram.render(source, width: 390)
        let viewport = MermaidViewportState(restoring: MermaidViewportSnapshot(scale: 2, center: CGPoint(x: diagram.width / 2, y: diagram.height / 2)))
        let presenter = Presenter()
        var handedBack: [MermaidViewportSnapshot?] = []
        let host = UIHostingController(rootView: Covering(presenter: presenter, diagram: diagram, viewport: viewport) { handedBack.append(viewport.snapshot) })
        try top().present(host, animated: false)
        await wait("the host shown") { host.view.window != nil }
        presenter.shown = true
        await wait("the cover's viewer laid out") {
            guard let cover = host.presentedViewController, let view = mermaidView(in: cover.view) else { return false }
            return view.viewport != nil
        }
        let view = try XCTUnwrap(host.presentedViewController.flatMap { mermaidView(in: $0.view) })
        XCTAssertEqual(view.scale, 2, accuracy: 0.001, "started from the row's zoom")
        view.zoom(to: 3, animated: false)
        // Dismissed from code: the presenting state goes false.
        presenter.shown = false
        await wait("the cover dismissed") { !handedBack.isEmpty }
        XCTAssertEqual(try XCTUnwrap(handedBack.first ?? nil).scale, 3, accuracy: 0.001)
        host.dismiss(animated: false)
        await wait("the host dismissed") { host.presentingViewController == nil }
    }
}
