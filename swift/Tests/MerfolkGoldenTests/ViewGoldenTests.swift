// End to end, source to pixels through the real views (docs/testing.md, "Golden images"): each case in
// conformance/render/views/ is set on a MermaidUIView that many points wide in a window (dark through
// the window's interface style), and what the view draws once its render is ready is compared with its
// golden in swift/Goldens/views/; the subgraph sample is drawn through the SwiftUI MermaidView too. This
// crosses every stage (parser, CoreText measurer, planner, scene, renderer, view fit), so a core change
// can move these too; RendererGoldenTests is the renderer alone. Same cases as
// kotlin/merfolk-android/src/test/.../golden/ViewGoldenTest.kt and merfolk-compose's ComposeGoldenTest.kt.
#if canImport(UIKit)
import Foundation
import MerfolkGoldenSupport
import SwiftUI
import Testing
import UIKit
@_spi(Preview) import MerfolkCore
@_spi(Preview) @testable import MerfolkUIKit
@testable import MerfolkSwiftUI

struct ViewCaseScheme: Sendable, CustomTestStringConvertible {
    let viewCase: ViewCase
    let scheme: String
    var testDescription: String { "\(viewCase.name) \(scheme)" }

    static let all: [ViewCaseScheme] = {
        do {
            return try ViewCases.load().flatMap { c in c.schemes.map { ViewCaseScheme(viewCase: c, scheme: $0) } }
        } catch {
            fatalError("cannot load conformance/render/views/: \(error)")
        }
    }()

    /// The SwiftUI view draws the subgraph sample, in each of its schemes.
    static let swiftUI: [ViewCaseScheme] = all.filter { $0.viewCase.name == "flowchart-subgraphs" }
}

@MainActor
struct ViewGoldenTests {
    @Test(arguments: ViewCaseScheme.all)
    func mermaidUIViewMatchesGolden(_ item: ViewCaseScheme) async throws {
        try GoldenGate.requireMatchingRuntime()
        let view = MermaidUIView()
        view.setSource(item.viewCase.source)
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: item.viewCase.width, height: 844))
        window.overrideUserInterfaceStyle = item.scheme == "dark" ? .dark : .light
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
        defer { window.isHidden = true }
        try #require(await waitUntil { if case .ready = view.state { true } else { false } }, "\(item.viewCase.name) ready")
        window.layoutIfNeeded()
        expectGolden(snapshot(view), "views/\(item.viewCase.name)_\(item.scheme).png")
    }

    @Test(arguments: ViewCaseScheme.swiftUI)
    func swiftUIMermaidViewMatchesGolden(_ item: ViewCaseScheme) async throws {
        try GoldenGate.requireMatchingRuntime()
        var ready = false
        let root = MermaidView(item.viewCase.source).onMermaidStateChange { if case .ready = $0 { ready = true } }
        let controller = UIHostingController(rootView: root)
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: item.viewCase.width, height: 844))
        window.overrideUserInterfaceStyle = item.scheme == "dark" ? .dark : .light
        window.rootViewController = controller
        window.isHidden = false
        defer { window.isHidden = true }
        try #require(await waitUntil { ready }, "\(item.viewCase.name) ready")
        controller.view.setNeedsLayout()
        controller.view.layoutIfNeeded()
        let view = try #require(findMermaidView(in: controller.view))
        expectGolden(snapshot(view), "views/swiftui_\(item.viewCase.name)_\(item.scheme).png")
    }

    /// A small diagram under `MermaidZoom.viewer` in a phone-sized view (390 x 844, light): the contain
    /// fit draws it at twice its natural size, centred. The same source and size as merfolk-android's
    /// ViewerGoldenTest.kt; each platform has its own golden.
    @Test func aSmallDiagramFillsAPhoneScreenAtTwiceItsSize() async throws {
        try GoldenGate.requireMatchingRuntime()
        let view = MermaidUIView()
        view.zoom = .viewer
        view.setSource("flowchart TD\n  A[Start] -->|then| B[Ship it]\n")
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        window.overrideUserInterfaceStyle = .light
        let root = UIViewController()
        window.rootViewController = root
        view.translatesAutoresizingMaskIntoConstraints = false
        root.view.addSubview(view)
        NSLayoutConstraint.activate([
            view.topAnchor.constraint(equalTo: root.view.topAnchor),
            view.bottomAnchor.constraint(equalTo: root.view.bottomAnchor),
            view.leadingAnchor.constraint(equalTo: root.view.leadingAnchor),
            view.trailingAnchor.constraint(equalTo: root.view.trailingAnchor),
        ])
        window.isHidden = false
        defer { window.isHidden = true }
        try #require(await waitUntil { if case .ready = view.state { true } else { false } }, "viewer ready")
        window.layoutIfNeeded()
        let d = try #require(view.diagram)
        #expect(d.width * 2 < 390 && d.height * 2 < 844, "a small diagram: \(d.size)")
        #expect(view.bounds.size == CGSize(width: 390, height: 844))
        #expect(abs(view.scale - 2) < 0.001)
        expectGolden(snapshot(view), "views/viewer-small_light.png")
    }

    /// The full-screen viewer around the same small diagram, on a 390 x 844 screen, light and dark:
    /// `MermaidViewerController` with its three buttons, and the SwiftUI `MermaidViewer` with close, copy
    /// source and a `ShareLink` in its share slot. The simulator's safe area is taken away (it differs
    /// from one iPhone to the next), so the bar is at the top. The same diagram as merfolk-android's ViewerGoldenTest.kt and merfolk-compose's viewer
    /// goldens; each platform has its own.
    @Test(arguments: ["light", "dark"])
    func theViewerControllerMatchesGolden(_ scheme: String) async throws {
        try GoldenGate.requireMatchingRuntime()
        let source = "flowchart TD\n  A[Start] -->|then| B[Ship it]\n"
        let d = try await MermaidDiagram.render(source, width: 390)
        let viewer = MermaidViewerController(diagram: d, source: source)
        viewer.onShare = { _ in }
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        window.overrideUserInterfaceStyle = scheme == "dark" ? .dark : .light
        window.rootViewController = viewer
        window.isHidden = false
        defer { window.isHidden = true }
        noSafeArea(viewer, in: window)
        try #require(await waitUntil { viewer.mermaidView.diagramFit() != nil && viewer.mermaidView.bounds.height > 0 }, "viewer laid out")
        window.layoutIfNeeded()
        #expect(viewer.mermaidView.renderCount == 0)
        expectGolden(snapshot(viewer.view), "views/viewer-bar_\(scheme).png")
    }

    @Test(arguments: ["light", "dark"])
    func theSwiftUIViewerMatchesGolden(_ scheme: String) async throws {
        try GoldenGate.requireMatchingRuntime()
        let source = "flowchart TD\n  A[Start] -->|then| B[Ship it]\n"
        let d = try await MermaidDiagram.render(source, width: 390)
        let controller = UIHostingController(rootView: MermaidViewer(d, source: source, onClose: {}) { _ in ShareLink(item: source) })
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        window.overrideUserInterfaceStyle = scheme == "dark" ? .dark : .light
        window.rootViewController = controller
        window.isHidden = false
        defer { window.isHidden = true }
        noSafeArea(controller, in: window)
        try #require(await waitUntil {
            controller.view.layoutIfNeeded()
            return findMermaidView(in: controller.view).map { $0.diagramFit() != nil && $0.bounds.height > 0 } ?? false
        }, "viewer laid out")
        controller.view.setNeedsLayout()
        controller.view.layoutIfNeeded()
        expectGolden(snapshot(controller.view), "views/swiftui_viewer-bar_\(scheme).png")
    }

    /// Takes the window's safe area away from `controller`, so a golden does not depend on the iPhone.
    func noSafeArea(_ controller: UIViewController, in window: UIWindow) {
        window.layoutIfNeeded()
        let insets = window.safeAreaInsets
        controller.additionalSafeAreaInsets = UIEdgeInsets(top: -insets.top, left: -insets.left, bottom: -insets.bottom, right: -insets.right)
        window.layoutIfNeeded()
    }

    /// What `view` and its subviews draw, at 2x, without scroll indicators (they fade on a timer).
    func snapshot(_ view: UIView) -> UIImage {
        hideScrollIndicators(view)
        view.layoutIfNeeded()
        return UIGraphicsImageRenderer(bounds: view.bounds, format: goldenFormat()).image { ctx in
            view.layer.render(in: ctx.cgContext)
        }
    }

    /// Waits until `condition` holds, up to `seconds`.
    func waitUntil(_ seconds: Double = 60, _ condition: () -> Bool) async -> Bool {
        let deadline = Date().addingTimeInterval(seconds)
        while !condition() {
            if Date() > deadline { return false }
            try? await Task.sleep(nanoseconds: 10_000_000)
        }
        // One more turn of the main queue, for the layout the new state asks for.
        try? await Task.sleep(nanoseconds: 20_000_000)
        return true
    }

    func hideScrollIndicators(_ view: UIView) {
        if let scroll = view as? UIScrollView {
            scroll.showsHorizontalScrollIndicator = false
            scroll.showsVerticalScrollIndicator = false
        }
        for sub in view.subviews { hideScrollIndicators(sub) }
    }

    func findMermaidView(in view: UIView) -> MermaidUIView? {
        if let m = view as? MermaidUIView { return m }
        for sub in view.subviews { if let m = findMermaidView(in: sub) { return m } }
        return nil
    }
}
#endif
