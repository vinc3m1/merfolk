// The full-screen viewers on the iOS Simulator (view API design, section 3.5): MermaidViewerController
// and the SwiftUI MermaidViewer show the given diagram with no render, start from a row's snapshot and
// hand their zoom back, copy the source, show share only when given, lay the source out as authored
// (keeping the given diagram when that fails, at the fit, handing nothing back; again for a new text
// size or font, keeping the last layout on screen meanwhile; stopping when the viewer goes), and label their
// buttons and take the diagram's colours. These tests run with no app (no UIApplication), so nothing is
// presented here: the viewers are their window's root, and their buttons' actions are called directly.
// Presenting and dismissing (the close button, `dismiss` from code, VoiceOver's escape, a cover's
// environment `dismiss`) run in the demo app's hosted tests, swift/Demo/MerfolkDemoTests. Mirrors
// merfolk-android's MermaidViewerTest.kt and merfolk-compose's MermaidViewerTest.kt.
#if canImport(UIKit)
import Foundation
import SwiftUI
import Testing
import UIKit
@_spi(Preview) import MerfolkCore
@_spi(Preview) @testable import MerfolkUIKit
@testable import MerfolkSwiftUI

@MainActor
struct ViewerTests {
    let support = ZoomViewTests()

    func unique(_ source: String) -> String { source + "\n%% \(UUID().uuidString)\n" }

    func close(_ a: Double, _ b: Double, _ eps: Double = 0.001) -> Bool { abs(a - b) < eps }

    /// A row as a list has it: 390 points wide, adapted to that width, its diagram ready.
    func row(_ source: String) async throws -> (MermaidUIView, UIWindow) {
        let view = MermaidUIView()
        view.setSource(source)
        let window = support.host(view)
        try #require(await support.waitUntil { view.diagram != nil && view.diagramFit() != nil })
        window.layoutIfNeeded()
        return (view, window)
    }

    /// A row zoomed in and scrolled along, and its snapshot.
    func zoomedRow() async throws -> (MermaidUIView, UIWindow, MermaidViewportSnapshot) {
        let (view, window) = try await row(unique(ZoomViewTests.wide))
        view.zoom(to: 2, animated: false)
        view.scrollView.setContentOffset(CGPoint(x: view.scrollView.contentOffset.x + 40, y: view.scrollView.contentOffset.y + 60), animated: false)
        return (view, window, try #require(view.viewportSnapshot))
    }

    /// `controller` as the root of a phone-sized window.
    func host(_ controller: UIViewController) -> UIWindow {
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        window.rootViewController = controller
        window.isHidden = false
        window.layoutIfNeeded()
        return window
    }

    func laidOut(_ view: MermaidUIView) async throws {
        try #require(await support.waitUntil { view.diagramFit() != nil && view.bounds.height > 0 })
        view.window?.layoutIfNeeded()
    }

    // MARK: UIKit

    @Test func theControllerShowsTheGivenDiagramWithNoRender() async throws {
        let (row, rowWindow) = try await row(unique(ZoomViewTests.wide))
        let d = try #require(row.diagram)
        let viewer = MermaidViewerController(diagram: d, source: row.source)
        #expect(viewer.modalPresentationStyle == .fullScreen)
        // Ready at once.
        #expect(viewer.mermaidView.state == .ready(d))
        let window = host(viewer)
        try await laidOut(viewer.mermaidView)
        #expect(viewer.mermaidView.renderCount == 0)
        #expect(viewer.mermaidView.zoom == .viewer)
        #expect(viewer.viewportSnapshot == nil, "at the initial fit")
        // The diagram fills what the bar leaves inside the safe area, inside a 16-point margin.
        let safe = viewer.view.safeAreaLayoutGuide.layoutFrame
        let inset = ViewerChrome.diagramInset
        let frame = viewer.mermaidView.frame
        #expect(abs(frame.minX - (safe.minX + inset)) < 0.5)
        #expect(abs(frame.minY - (safe.minY + ViewerChrome.barHeight + inset)) < 0.5)
        #expect(abs(frame.height - (safe.height - ViewerChrome.barHeight - 2 * inset)) < 0.5)
        #expect(abs(frame.width - (safe.width - 2 * inset)) < 0.5)
        // The contain fit is computed in that box, not enlarged to its 2x cap.
        let rest = MermaidZoomLevels(width: d.width, height: d.height, in: frame.size, zoom: .viewer, fontSize: viewer.mermaidView.style.fontSize).rest
        #expect(Double(rest) < MermaidZoom.containMaxScale, "fitted to the box: \(rest)")
        #expect(close(viewer.mermaidView.scale, rest))
        window.isHidden = true
        rowWindow.isHidden = true
    }

    @Test func theControllerStartsFromTheRowsZoomAndHandsItsOwnBack() async throws {
        let (row, rowWindow, snapshot) = try await zoomedRow()
        let viewer = MermaidViewerController(diagram: try #require(row.diagram), source: row.source, style: row.style)
        viewer.restoreViewport(snapshot)
        #expect(viewer.viewportSnapshot == snapshot, "waiting for the layout")
        let window = host(viewer)
        try await laidOut(viewer.mermaidView)
        #expect(close(viewer.mermaidView.scale, snapshot.scale))
        #expect(viewer.mermaidView.renderCount == 0)
        viewer.mermaidView.zoom(to: 3, animated: false)
        let moved = try #require(viewer.viewportSnapshot)
        #expect(close(moved.scale, 3))
        // The host hands it back: the row has the viewer's zoom.
        row.restoreViewport(moved)
        #expect(close(row.scale, 3))
        // Back at its fit, it hands nothing back (the host resets the row).
        viewer.mermaidView.resetZoom(animated: false)
        #expect(viewer.viewportSnapshot == nil)
        window.isHidden = true
        rowWindow.isHidden = true
    }

    @Test func voiceOversEscapeFirstResetsAZoomedDiagram() async throws {
        let (row, rowWindow) = try await row(unique(ZoomViewTests.wide))
        let viewer = MermaidViewerController(diagram: try #require(row.diagram))
        let window = host(viewer)
        try await laidOut(viewer.mermaidView)
        viewer.mermaidView.zoom(to: 3, animated: false)
        // The escape goes to the focused element's view first: the diagram view resets its zoom.
        #expect(viewer.mermaidView.accessibilityPerformEscape())
        #expect(!viewer.mermaidView.isTransformed)
        // At its fit the diagram view declines, and the escape reaches the controller (which closes it:
        // the demo's hosted tests present it).
        #expect(!viewer.mermaidView.accessibilityPerformEscape())
        #expect(viewer.accessibilityPerformEscape())
        window.isHidden = true
        rowWindow.isHidden = true
    }

    @Test func copyPutsTheSourceOnThePasteboard() async throws {
        let source = unique(ZoomViewTests.wide)
        let (row, rowWindow) = try await row(source)
        let viewer = MermaidViewerController(diagram: try #require(row.diagram), source: source)
        let pasteboard = UIPasteboard.withUniqueName()
        defer { UIPasteboard.remove(withName: pasteboard.name) }
        viewer.pasteboard = pasteboard
        viewer.loadViewIfNeeded()
        #expect(!viewer.copyButton.isHidden)
        #expect(viewer.copyButton.actions(forTarget: viewer, forControlEvent: .touchUpInside) == ["copySource"])
        viewer.copySource()
        #expect(pasteboard.string == source)
        // Hidden when turned off, and with no source.
        viewer.showsCopySource = false
        #expect(viewer.copyButton.isHidden)
        let none = MermaidViewerController(diagram: try #require(row.diagram))
        none.loadViewIfNeeded()
        #expect(none.copyButton.isHidden)
        rowWindow.isHidden = true
    }

    @Test func shareShowsOnlyWithAHandler() async throws {
        let (row, rowWindow) = try await row(unique(ZoomViewTests.wide))
        let d = try #require(row.diagram)
        let viewer = MermaidViewerController(diagram: d)
        viewer.loadViewIfNeeded()
        #expect(viewer.shareButton.isHidden)
        var shared: MermaidDiagram?
        viewer.onShare = { shared = $0 }
        #expect(!viewer.shareButton.isHidden)
        #expect(viewer.shareButton.actions(forTarget: viewer, forControlEvent: .touchUpInside) == ["share"])
        viewer.share()
        #expect(shared === d)
        viewer.onShare = nil
        #expect(viewer.shareButton.isHidden)
        #expect(!viewer.closeButton.isHidden, "close is always there")
        #expect(viewer.closeButton.actions(forTarget: viewer, forControlEvent: .touchUpInside) == ["close"])
        rowWindow.isHidden = true
    }

    @Test func asAuthoredRendersAgainAndStartsAtTheFit() async throws {
        let (row, rowWindow, snapshot) = try await zoomedRow()
        let given = try #require(row.diagram)
        #expect(!given.adaptations.isEmpty, "the row's diagram is adapted: \(given.adaptations)")
        let viewer = MermaidViewerController(diagram: given, source: row.source, asAuthored: true)
        viewer.restoreViewport(snapshot)
        #expect(viewer.mermaidView.diagram === given, "the given diagram first")
        let window = host(viewer)
        await viewer.authoredTask?.value
        let authored = try #require(viewer.mermaidView.diagram)
        #expect(authored !== given)
        #expect(authored.adaptations.isEmpty, "as authored: \(authored.adaptations)")
        #expect(authored.width > authored.height, "left to right: \(authored.size)")
        try await laidOut(viewer.mermaidView)
        #expect(!viewer.mermaidView.isTransformed, "at the fit")
        #expect(viewer.mermaidView.renderCount == 0, "rendered headless, not by the view")
        // Zoomed, it still hands nothing back.
        viewer.mermaidView.zoom(to: 3, animated: false)
        #expect(viewer.mermaidView.isTransformed)
        #expect(viewer.viewportSnapshot == nil)
        var shared: MermaidDiagram?
        viewer.onShare = { shared = $0 }
        viewer.share()
        #expect(shared === authored, "share hands over the diagram on screen")
        window.isHidden = true
        rowWindow.isHidden = true
    }

    @Test func asAuthoredKeepsTheGivenDiagramWhenTheRenderFails() async throws {
        let (row, rowWindow) = try await row(unique(ZoomViewTests.wide))
        let given = try #require(row.diagram)
        let viewer = MermaidViewerController(diagram: given, source: "this is not a diagram \(UUID().uuidString)", asAuthored: true)
        let window = host(viewer)
        let task = try #require(viewer.authoredTask)
        await task.value
        #expect(viewer.mermaidView.diagram === given)
        #expect(viewer.mermaidView.state == .ready(given))
        // Without a source, as authored is ignored: the zoom goes in and out.
        let (zoomed, zoomedWindow, snapshot) = try await zoomedRow()
        let plain = MermaidViewerController(diagram: try #require(zoomed.diagram), asAuthored: true)
        plain.restoreViewport(snapshot)
        let plainWindow = host(plain)
        try await laidOut(plain.mermaidView)
        #expect(plain.authoredTask == nil)
        #expect(close(plain.mermaidView.scale, snapshot.scale))
        #expect(plain.viewportSnapshot != nil)
        window.isHidden = true
        plainWindow.isHidden = true
        zoomedWindow.isHidden = true
        rowWindow.isHidden = true
    }

    /// A viewer laying `row`'s source out as authored, the root of its window, its first layout as
    /// authored on screen.
    func authoredViewer(_ row: MermaidUIView) async throws -> (MermaidViewerController, UIWindow, MermaidDiagram) {
        let viewer = MermaidViewerController(diagram: try #require(row.diagram), source: row.source, asAuthored: true)
        let window = host(viewer)
        await viewer.authoredTask?.value
        let first = try #require(viewer.mermaidView.diagram)
        #expect(first !== row.diagram)
        return (viewer, window, first)
    }

    @Test func asAuthoredLaysOutAgainForANewTextSizeAndKeepsTheLastLayoutMeanwhile() async throws {
        guard #available(iOS 17.0, *) else { return } // trait overrides are iOS 17's; the package supports iOS 16
        let (row, rowWindow) = try await row(unique(ZoomViewTests.wide))
        let given = try #require(row.diagram)
        let (viewer, window, first) = try await authoredViewer(row)
        var shown: [MermaidDiagram?] = []
        viewer.mermaidView.onStateChange = { shown.append($0.diagram) }
        let before = viewer.authoredTask
        viewer.traitOverrides.preferredContentSizeCategory = .accessibilityExtraLarge
        viewer.updateTraitsIfNeeded()
        viewer.view.layoutIfNeeded()
        let task = try #require(viewer.authoredTask, "a new text size lays the source out again")
        #expect(task != before)
        // Meanwhile the last layout as authored stays, never the row's.
        #expect(viewer.mermaidView.diagram === first)
        #expect(viewer.shownDiagram === first)
        await task.value
        let second = try #require(viewer.mermaidView.diagram)
        #expect(second !== first)
        #expect(second.width > first.width, "larger text: \(second.size) against \(first.size)")
        #expect(shown.allSatisfy { $0 !== given }, "the row's diagram never came back")
        #expect(shown.count == 1, "one new diagram, so one new fit: \(shown.count)")
        // The same text size again: nothing to lay out.
        viewer.traitOverrides.preferredContentSizeCategory = .accessibilityExtraLarge
        viewer.updateTraitsIfNeeded()
        #expect(viewer.mermaidView.diagram === second)
        window.isHidden = true
        rowWindow.isHidden = true
    }

    @Test func asAuthoredLaysOutAgainForANewFontButNotForNewColours() async throws {
        let (row, rowWindow) = try await row(unique(ZoomViewTests.wide))
        let (viewer, window, first) = try await authoredViewer(row)
        let before = viewer.authoredTask
        // Colours: a repaint, the same layout.
        var dark = viewer.mermaidView.style
        dark.colorScheme = .dark
        viewer.mermaidView.style = dark
        #expect(viewer.authoredTask == before)
        #expect(viewer.mermaidView.diagram === first)
        // A larger font: laid out again, the last layout on screen and shared meanwhile.
        var larger = dark
        larger.fontSize = 24
        viewer.mermaidView.style = larger
        let task = try #require(viewer.authoredTask)
        #expect(task != before, "a new font lays the source out again")
        #expect(viewer.mermaidView.diagram === first)
        var shared: MermaidDiagram?
        viewer.onShare = { shared = $0 }
        viewer.share()
        #expect(shared === first)
        await task.value
        let second = try #require(viewer.mermaidView.diagram)
        #expect(second !== first)
        #expect(second.width > first.width, "larger text: \(second.size) against \(first.size)")
        viewer.share()
        #expect(shared === second)
        window.isHidden = true
        rowWindow.isHidden = true
    }

    /// A renderer as authored that renders, or fails while `fails` is set.
    @MainActor
    final class Failing {
        var fails = false
        var renderer: AuthoredRenderer {
            { [self] source, style, category in
                if fails { return .failure(MermaidFailure(diagnostics: [])) }
                return await AuthoredRender.standard(source, style, category)
            }
        }
    }

    @Test func aFailedLayoutAsAuthoredShowsTheGivenDiagramAndHandsNothingBack() async throws {
        let (row, rowWindow, snapshot) = try await zoomedRow()
        let given = try #require(row.diagram)
        let failing = Failing()
        let viewer = MermaidViewerController(diagram: given, source: row.source, asAuthored: true)
        viewer.authoredRenderer = failing.renderer
        let window = host(viewer)
        await viewer.authoredTask?.value
        let first = try #require(viewer.mermaidView.diagram)
        #expect(first !== given)
        // A larger font that fails to lay out: not rendering any more, the given diagram at the fit.
        failing.fails = true
        viewer.mermaidView.style.fontSize = 24
        #expect(viewer.authoredLayout.isRendering)
        #expect(viewer.mermaidView.diagram === first, "the last layout while rendering")
        await viewer.authoredTask?.value
        #expect(viewer.authoredLayout.isFailed)
        #expect(viewer.mermaidView.diagram === given)
        try await laidOut(viewer.mermaidView)
        #expect(!viewer.mermaidView.isTransformed, "at the viewer's own fit")
        var shared: MermaidDiagram?
        viewer.onShare = { shared = $0 }
        viewer.share()
        #expect(shared === given, "share hands over the diagram on screen")
        // The row's zoom is not taken and none is handed back, as on Android: the host resets the row.
        viewer.restoreViewport(snapshot)
        #expect(!viewer.mermaidView.isTransformed)
        viewer.mermaidView.zoom(to: 3, animated: false)
        #expect(viewer.viewportSnapshot == nil)
        // Another font that lays out: from the failure, the given diagram stays until it is ready.
        failing.fails = false
        viewer.mermaidView.style.fontSize = 20
        #expect(viewer.authoredLayout.isRendering)
        #expect(viewer.mermaidView.diagram === given)
        await viewer.authoredTask?.value
        let again = try #require(viewer.mermaidView.diagram)
        #expect(again !== given && again !== first)
        window.isHidden = true
        rowWindow.isHidden = true
    }

    @Test func closingStopsTheRenderAsAuthored() async throws {
        let (row, rowWindow) = try await row(unique(ZoomViewTests.wide))
        let given = try #require(row.diagram)
        let root = UIViewController()
        let nav = UINavigationController(rootViewController: root)
        let window = host(nav)
        let viewer = MermaidViewerController(diagram: given, source: unique(ZoomViewTests.wide), asAuthored: true)
        var closed = 0
        viewer.onClose = { _ in closed += 1 }
        nav.pushViewController(viewer, animated: false)
        window.layoutIfNeeded()
        let task = try #require(viewer.authoredTask, "rendering as authored")
        // Popped before the render can land (nothing here waits, so the main actor is never free for it).
        nav.popViewController(animated: false)
        window.layoutIfNeeded()
        #expect(closed == 1)
        await task.value
        #expect(task.isCancelled)
        #expect(viewer.mermaidView.diagram === given, "nothing lands after the viewer went")
        window.isHidden = true
        rowWindow.isHidden = true
    }

    /// The controller renders as authored only while it is open: not when a host loads its view before
    /// showing it, and not for a style set after it went. Those renders would land on a viewer no one
    /// sees; showing it renders for the style and text size it has then.
    @Test func theControllerRendersAsAuthoredOnlyWhileShown() async throws {
        let (row, rowWindow) = try await row(unique(ZoomViewTests.wide))
        defer { rowWindow.isHidden = true }
        let given = try #require(row.diagram)
        let viewer = MermaidViewerController(diagram: given, source: unique(ZoomViewTests.wide), asAuthored: true)
        viewer.loadViewIfNeeded()
        #expect(viewer.authoredTask == nil, "loaded, not shown")
        #expect(!viewer.authoredLayout.isRendering)
        let root = UIViewController()
        let nav = UINavigationController(rootViewController: root)
        let window = host(nav)
        defer { window.isHidden = true }
        nav.pushViewController(viewer, animated: false)
        window.layoutIfNeeded()
        let task = try #require(viewer.authoredTask, "rendering as authored once shown")
        await task.value
        #expect(viewer.mermaidView.diagram !== given)
        nav.popViewController(animated: false)
        window.layoutIfNeeded()
        viewer.mermaidView.style.fontSize = 24
        #expect(viewer.authoredTask == nil, "gone: a new font starts no render")
        #expect(!viewer.authoredLayout.isRendering)
    }

    /// A hidden viewer taken out of its stack and put in another in the same turn was moved, not
    /// closed: `onClose` waits for it to go (it ran at the move). Taken out and left out, it went.
    @Test func aHiddenViewerMovedToAnotherStackIsNotClosed() async throws {
        let (row, rowWindow) = try await row(unique(ZoomViewTests.wide))
        defer { rowWindow.isHidden = true }
        let viewer = MermaidViewerController(diagram: try #require(row.diagram))
        var closed = 0
        viewer.onClose = { _ in closed += 1 }
        let root = UIViewController()
        let cover = UIViewController()
        let nav = UINavigationController(rootViewController: root)
        let window = host(nav)
        defer { window.isHidden = true }
        nav.pushViewController(viewer, animated: false)
        window.layoutIfNeeded()
        #expect(viewer.view.window != nil)
        nav.pushViewController(cover, animated: false)
        window.layoutIfNeeded()
        try #require(viewer.view.window == nil, "hidden under another screen")
        // Out of the first stack and into a second, in one turn.
        nav.setViewControllers([root, cover], animated: false)
        let other = UINavigationController(rootViewController: UIViewController())
        let otherWindow = host(other)
        defer { otherWindow.isHidden = true }
        other.pushViewController(viewer, animated: false)
        try await Task.sleep(nanoseconds: 100_000_000)
        #expect(closed == 0, "moved, not closed")
        // Out of that one too, hidden, and left out: gone.
        other.pushViewController(UIViewController(), animated: false)
        otherWindow.layoutIfNeeded()
        try #require(viewer.view.window == nil)
        other.setViewControllers(Array(other.viewControllers.filter { $0 !== viewer }), animated: false)
        #expect(closed == 0, "not before the turn ends")
        #expect(await support.waitUntil { closed == 1 })
    }

    /// A hidden viewer that goes with no word from UIKit (here its stack thrown away with its window)
    /// hands its zoom back as it is let go, once; one that closed already hands nothing more back then.
    @Test func aViewerLetGoWithNoWordFromUIKitClosesOnce() async throws {
        let (row, rowWindow, snapshot) = try await zoomedRow()
        defer { rowWindow.isHidden = true }
        let diagram = try #require(row.diagram)
        var closed: [MermaidViewportSnapshot?] = []
        weak var gone: MermaidViewerController?
        try await {
            let viewer = MermaidViewerController(diagram: diagram)
            viewer.restoreViewport(snapshot)
            viewer.onClose = { closed.append($0) }
            let nav = UINavigationController(rootViewController: UIViewController())
            let window = host(nav)
            nav.pushViewController(viewer, animated: false)
            window.layoutIfNeeded()
            try await laidOut(viewer.mermaidView)
            nav.pushViewController(UIViewController(), animated: false)
            window.layoutIfNeeded()
            try #require(viewer.view.window == nil, "hidden under another screen")
            gone = viewer
            window.rootViewController = nil
            window.isHidden = true
            #expect(closed.isEmpty, "UIKit said nothing")
        }()
        #expect(await support.waitUntil { gone == nil })
        #expect(closed.count == 1)
        #expect(closed.first??.scale == snapshot.scale)
        // Popped (closed, once), then let go: nothing more.
        var count = 0
        try await {
            let viewer = MermaidViewerController(diagram: diagram)
            viewer.onClose = { _ in count += 1 }
            let nav = UINavigationController(rootViewController: UIViewController())
            let window = host(nav)
            nav.pushViewController(viewer, animated: false)
            window.layoutIfNeeded()
            nav.popViewController(animated: false)
            window.layoutIfNeeded()
            #expect(count == 1)
            gone = viewer
            window.rootViewController = nil
            window.isHidden = true
        }()
        #expect(await support.waitUntil { gone == nil })
        #expect(count == 1, "once")
    }

    @Test func theBarsButtonsAreLabelledButtons() async throws {
        let (row, rowWindow) = try await row(unique(ZoomViewTests.wide))
        let viewer = MermaidViewerController(diagram: try #require(row.diagram), source: "flowchart TD\n  A --> B")
        viewer.onShare = { _ in }
        let window = host(viewer)
        let buttons = [viewer.closeButton, viewer.copyButton, viewer.shareButton]
        #expect(buttons.map(\.accessibilityLabel) == ["Close", "Copy source", "Share"])
        for b in buttons {
            #expect(b.accessibilityTraits.contains(.button))
            #expect(b.bounds.size == CGSize(width: 44, height: 44))
        }
        // Close leads, the others trail.
        #expect(viewer.closeButton.frame.minX < viewer.copyButton.frame.minX)
        #expect(viewer.copyButton.frame.maxX < viewer.shareButton.frame.maxX)
        window.isHidden = true
        // The host's words.
        let saved = MermaidConfiguration.strings
        defer { MermaidConfiguration.strings = saved }
        var french = MermaidStrings()
        french.close = "Fermer"
        french.copySource = "Copier la source"
        french.share = "Partager"
        MermaidConfiguration.strings = french
        let other = MermaidViewerController(diagram: try #require(row.diagram))
        other.loadViewIfNeeded()
        #expect([other.closeButton, other.copyButton, other.shareButton].map(\.accessibilityLabel) == ["Fermer", "Copier la source", "Partager"])
        rowWindow.isHidden = true
    }

    @Test func theBarTakesTheDiagramsColours() async throws {
        let (row, rowWindow) = try await row(unique(ZoomViewTests.wide))
        let d = try #require(row.diagram)
        for (scheme, dark) in [(MermaidColorScheme.light, false), (.dark, true)] {
            let style = MermaidStyle(colorScheme: scheme)
            let viewer = MermaidViewerController(diagram: d, style: style)
            viewer.loadViewIfNeeded()
            let palette = style.palette(dark: dark, diagram: d)
            #expect(components(viewer.colors.bar) == rgb(palette.color(Tokens.background)))
            #expect(components(viewer.colors.icon) == rgb(palette.color(Tokens.lineColor)))
            #expect(viewer.preferredStatusBarStyle == (dark ? .lightContent : .darkContent))
        }
        rowWindow.isHidden = true
    }

    func components(_ color: UIColor) -> (Int, Int, Int) {
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        color.getRed(&r, green: &g, blue: &b, alpha: &a)
        return (Int((r * 255).rounded()), Int((g * 255).rounded()), Int((b * 255).rounded()))
    }

    // MARK: SwiftUI

    /// The SwiftUI viewer's MermaidUIView.
    func mermaidView(in view: UIView) -> MermaidUIView? {
        if let m = view as? MermaidUIView { return m }
        for sub in view.subviews { if let m = mermaidView(in: sub) { return m } }
        return nil
    }

    @Test func theSwiftUIViewerShowsTheGivenDiagramWithNoRenderAndStartsFromTheRowsZoom() async throws {
        let (row, rowWindow, snapshot) = try await zoomedRow()
        let d = try #require(row.diagram)
        let state = MermaidViewportState(restoring: snapshot)
        let hosting = UIHostingController(rootView: MermaidViewer(d, source: row.source, viewport: state, onClose: {}))
        let window = host(hosting)
        let view = try #require(await waitForView(in: hosting))
        try await laidOut(view)
        #expect(view.state == .ready(d))
        #expect(view.renderCount == 0)
        #expect(view.zoom == .viewer)
        #expect(close(view.scale, snapshot.scale))
        // It fills what the bar leaves, inside a 16-point margin.
        let safe = hosting.view.safeAreaLayoutGuide.layoutFrame
        #expect(abs(view.bounds.height - (safe.height - ViewerChrome.barHeight - 2 * ViewerChrome.diagramInset)) < 1)
        #expect(abs(view.bounds.width - (safe.width - 2 * ViewerChrome.diagramInset)) < 1)
        view.zoom(to: 3, animated: false)
        // Its state hands the viewer's zoom back.
        #expect(close(try #require(state.snapshot).scale, 3))
        window.isHidden = true
        rowWindow.isHidden = true
    }

    func waitForView(in host: UIViewController) async -> MermaidUIView? {
        _ = await support.waitUntil {
            host.view.layoutIfNeeded()
            return mermaidView(in: host.view) != nil
        }
        return mermaidView(in: host.view)
    }

    @Test func theSwiftUIViewerAsAuthoredRendersAgainAndKeepsTheGivenOnFailure() async throws {
        let (row, rowWindow, snapshot) = try await zoomedRow()
        let given = try #require(row.diagram)
        let state = MermaidViewportState(restoring: snapshot)
        let renders = ViewerHooks.authoredRenders
        let hosting = UIHostingController(rootView: MermaidViewer(given, source: row.source, asAuthored: true, viewport: state, onClose: {}))
        let window = host(hosting)
        try #require(await support.waitUntil { ViewerHooks.authoredRenders > renders })
        let view = try #require(await waitForView(in: hosting))
        try #require(await support.waitUntil { view.diagram !== given })
        let authored = try #require(view.diagram)
        #expect(authored.adaptations.isEmpty)
        try await laidOut(view)
        #expect(!view.isTransformed, "at the fit")
        #expect(state.snapshot == nil, "the row's zoom is not taken, and none is handed back")
        window.isHidden = true
        // A source that fails: the given diagram stays.
        let failing = ViewerHooks.authoredRenders
        let other = UIHostingController(rootView: MermaidViewer(given, source: "not a diagram \(UUID().uuidString)", asAuthored: true, onClose: {}))
        let w = host(other)
        try #require(await support.waitUntil { ViewerHooks.authoredRenders > failing })
        other.view.layoutIfNeeded()
        #expect(mermaidView(in: other.view)?.diagram === given)
        w.isHidden = true
        rowWindow.isHidden = true
    }

    final class TextSize: ObservableObject {
        @Published var size = DynamicTypeSize.large
    }

    struct Sized: View {
        @ObservedObject var text: TextSize
        let diagram: MermaidDiagram
        let source: String
        var renderer: AuthoredRenderer = AuthoredRender.standard

        var body: some View {
            MermaidViewer(diagram, source: source, asAuthored: true, onClose: {})
                .environment(\.dynamicTypeSize, text.size)
                .environment(\.viewerAuthoredRenderer, renderer)
        }
    }

    @Test func theSwiftUIViewerShowsTheGivenDiagramWhenLayingOutANewTextSizeFails() async throws {
        let (row, rowWindow) = try await row(unique(ZoomViewTests.wide))
        let given = try #require(row.diagram)
        let text = TextSize()
        let failing = Failing()
        let renders = ViewerHooks.authoredRenders
        let hosting = UIHostingController(rootView: Sized(text: text, diagram: given, source: try #require(row.source), renderer: failing.renderer))
        let window = host(hosting)
        try #require(await support.waitUntil { ViewerHooks.authoredRenders > renders })
        let view = try #require(await waitForView(in: hosting))
        try #require(await support.waitUntil {
            hosting.view.layoutIfNeeded()
            return view.diagram !== given
        })
        // A new text size that fails to lay out: the given diagram, as Compose shows it.
        failing.fails = true
        let again = ViewerHooks.authoredRenders
        text.size = .accessibility3
        #expect(await support.waitUntil {
            hosting.view.layoutIfNeeded()
            return ViewerHooks.authoredRenders > again && view.diagram === given
        })
        window.isHidden = true
        rowWindow.isHidden = true
    }

    /// A renderer as authored that holds each render until ``release()``, and only then sees whether
    /// its task was cancelled, as a render cancelled part way through a step ends after its task did.
    @MainActor
    final class Held {
        private var waiting: [CheckedContinuation<Void, Never>] = []
        /// Renders started.
        private(set) var started = 0
        var renderer: AuthoredRenderer {
            { [self] source, style, category in
                started += 1
                await withCheckedContinuation { waiting.append($0) }
                if Task.isCancelled { return .failure(.cancelled) }
                return await AuthoredRender.standard(source, style, category)
            }
        }

        func release() {
            let all = waiting
            waiting = []
            for c in all { c.resume() }
        }
    }

    /// The SwiftUI viewer's render task restarts for a request before the cancelled task for it ends:
    /// a text size and back (the task of the first size ends, cancelled, after the task for it again
    /// began), and the viewer leaving its window and coming back mid-render (the task restarts for the
    /// same request). The late end of the cancelled task took the new render's place, so the viewer
    /// showed the given diagram until the request changed again.
    @Test func theSwiftUIViewerLaysOutWhenACancelledRenderEndsAfterItsTaskStartedAgain() async throws {
        let (row, rowWindow) = try await row(unique(ZoomViewTests.wide))
        let given = try #require(row.diagram)
        let text = TextSize()
        let held = Held()
        let hosting = UIHostingController(rootView: Sized(text: text, diagram: given, source: try #require(row.source), renderer: held.renderer))
        let window = host(hosting)
        defer {
            held.release()
            window.isHidden = true
            rowWindow.isHidden = true
        }
        let view = try #require(await waitForView(in: hosting))
        func started(_ n: Int) async -> Bool {
            await support.waitUntil {
                hosting.view.layoutIfNeeded()
                return held.started == n
            }
        }
        try #require(await started(1))
        text.size = .accessibility3
        try #require(await started(2))
        text.size = .large
        try #require(await started(3))
        held.release()
        #expect(await support.waitUntil {
            hosting.view.layoutIfNeeded()
            return view.diagram !== given
        }, "laid out as authored at the first size")
        let first = try #require(view.diagram)

        // Out of the window while a new text size renders, and back: the task restarts for it.
        text.size = .accessibility3
        try #require(await started(4))
        hosting.view.removeFromSuperview()
        try await Task.sleep(nanoseconds: 100_000_000)
        window.addSubview(hosting.view)
        hosting.view.frame = window.bounds
        try await Task.sleep(nanoseconds: 100_000_000)
        held.release()
        #expect(await support.waitUntil {
            hosting.view.layoutIfNeeded()
            held.release()
            return view.diagram !== first && view.diagram !== given
        }, "laid out as authored at the larger size")
        #expect((view.diagram?.width ?? 0) > first.width)
    }

    @Test func theSwiftUIViewerKeepsItsLayoutAsAuthoredWhileLayingOutANewTextSize() async throws {
        let (row, rowWindow) = try await row(unique(ZoomViewTests.wide))
        let given = try #require(row.diagram)
        let text = TextSize()
        let renders = ViewerHooks.authoredRenders
        let hosting = UIHostingController(rootView: Sized(text: text, diagram: given, source: try #require(row.source)))
        let window = host(hosting)
        try #require(await support.waitUntil { ViewerHooks.authoredRenders > renders })
        let view = try #require(await waitForView(in: hosting))
        try #require(await support.waitUntil {
            hosting.view.layoutIfNeeded()
            return view.diagram !== given
        })
        let first = try #require(view.diagram)
        // A new text size: watched as closely as the main actor allows until it is laid out.
        let again = ViewerHooks.authoredRenders
        text.size = .accessibility3
        var sawGiven = false
        let deadline = Date().addingTimeInterval(TestSupport.patience)
        while (ViewerHooks.authoredRenders == again || view.diagram === first) && Date() < deadline {
            await Task.yield()
            hosting.view.layoutIfNeeded()
            if view.diagram === given { sawGiven = true }
        }
        #expect(!sawGiven, "the row's diagram came back while laying out")
        let second = try #require(view.diagram)
        #expect(second !== first)
        #expect(second.width > first.width, "larger text: \(second.size) against \(first.size)")
        window.isHidden = true
        rowWindow.isHidden = true
    }
}
#endif
