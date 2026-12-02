import MerfolkUIKit
import UIKit
import XCTest

/// A call from code and new content stop the scroll view's motion, as on Android, where a restore, a
/// zoom, a reset and new content stop a fling: the diagram ends where the call put it. In the demo app, since a scroll view animates
/// only with an app's display link (the package's own tests run with none). A test cannot fling, which
/// needs a finger; an animated scroll moves the scroll view the same way, with no finger down.
@MainActor
final class ScrollMotionTests: XCTestCase {
    /// Eight nodes left to right, far wider than a phone (the package tests' wide sample).
    private let wide = """
        flowchart LR
          A[Write the code] --> B[Open a pull request] --> C{Review passes?}
          C -->|yes| D[Merge to main] --> E([Build the release]) --> F[Ship to the store]
          C -->|no| G(Fix the comments) --> B
          F --> H((Done))
        """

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

    /// The diagram point at the centre of `view` now.
    private func centre(_ view: MermaidUIView) throws -> CGPoint {
        let v = try XCTUnwrap(view.viewport)
        let b = v.visibleBounds
        return CGPoint(x: b.left + b.width / 2, y: b.top + b.height / 2)
    }

    /// Each call 50 ms into an animated scroll to the far edge; the view looked at once that scroll
    /// would have ended. Before the view stopped it, the scroll went on over every call, to the edge.
    func testACallFromCodeStopsAScrollUnderWay() async throws {
        let screen = UIViewController()
        screen.view.backgroundColor = .white
        let view = MermaidUIView()
        view.options.adaptation = .asAuthored
        view.translatesAutoresizingMaskIntoConstraints = false
        screen.view.addSubview(view)
        NSLayoutConstraint.activate([
            view.topAnchor.constraint(equalTo: screen.view.safeAreaLayoutGuide.topAnchor),
            view.leadingAnchor.constraint(equalTo: screen.view.leadingAnchor),
            view.trailingAnchor.constraint(equalTo: screen.view.trailingAnchor),
        ])
        view.setSource(wide)
        screen.modalPresentationStyle = .fullScreen
        try top().present(screen, animated: false)
        await wait("the diagram laid out") { view.viewport != nil && view.window != nil }
        let rest = view.scale
        // The view's own scroll view: the one UIKit animates.
        let scroll = try XCTUnwrap(view.subviews.compactMap { $0 as? UIScrollView }.first)
        let calls: [(String, () -> Void)] = [
            ("a restore", { view.restoreViewport(MermaidViewportSnapshot(scale: 2, centerX: 200, centerY: 60)) }),
            ("a zoom", { view.zoom(to: 3, animated: false) }),
            ("an animated zoom", { view.zoom(to: 3, animated: true) }),
            ("a zoom to the scale it is at", { view.zoom(to: 1.5, animated: false) }),
            ("a reset", { view.resetZoom(animated: false) }),
            ("an animated reset", { view.resetZoom(animated: true) }),
            // Last: new content, which starts at its initial fit (here from the caches, on the spot).
            ("new content", { view.setSource(self.wide, contentID: "another message") }),
        ]
        for (name, call) in calls {
            view.restoreViewport(MermaidViewportSnapshot(scale: 1.5, centerX: 300, centerY: 60))
            let start = scroll.contentOffset
            let far = CGPoint(x: scroll.contentSize.width - scroll.bounds.width, y: start.y)
            scroll.setContentOffset(far, animated: true)
            try await Task.sleep(nanoseconds: 50_000_000)
            XCTAssertNotEqual(scroll.contentOffset, start, "\(name): the scroll is under way")
            let before = try centre(view)
            call()
            try await Task.sleep(nanoseconds: 800_000_000)
            let got = try centre(view)
            switch name {
            case "a restore":
                XCTAssertEqual(view.scale, 2, accuracy: 0.001, name)
                XCTAssertEqual(got.x, 200, accuracy: 0.5, name)
                XCTAssertEqual(got.y, 60, accuracy: 0.5, name)
            case "a zoom", "an animated zoom":
                XCTAssertEqual(view.scale, 3, accuracy: 0.001, name)
                XCTAssertEqual(got.x, before.x, accuracy: 0.5, name)
                XCTAssertEqual(got.y, before.y, accuracy: 0.5, name)
            case "a zoom to the scale it is at":
                XCTAssertEqual(view.scale, 1.5, accuracy: 0.001, name)
                XCTAssertEqual(got.x, before.x, accuracy: 0.5, "\(name): the scroll stopped")
            default:
                XCTAssertEqual(view.scale, rest, accuracy: 0.001, name)
                XCTAssertEqual(try XCTUnwrap(view.viewport).visibleBounds.left, 0, accuracy: 0.5, "\(name): back at the leading edge")
                XCTAssertFalse(view.isTransformed, name)
            }
        }
        screen.dismiss(animated: false)
        await wait("dismissed") { screen.presentingViewController == nil }
    }
}
