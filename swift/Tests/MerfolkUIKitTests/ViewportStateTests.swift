// Zoom from code: MermaidUIView's snapshot and early zoom, and the SwiftUI MermaidViewportState
// (reset, programmatic zoom, restoration, zero re-layouts), handed to a view given the row's diagram.
// Mirrors merfolk-android's ViewportSnapshotTest.kt. Runs on the iOS Simulator. As authored:
// these tests need the wide sample wider than the view, at its readable fit.
#if canImport(UIKit)
import Combine
import Foundation
import SwiftUI
import Testing
import UIKit
@_spi(Preview) import MerfolkCore
@_spi(Preview) @testable import MerfolkUIKit
@testable import MerfolkSwiftUI

@MainActor
struct ViewportStateTests {
    static let wide = ZoomViewTests.wide
    static let floor: CGFloat = 11.0 / 14.0
    let support = ZoomViewTests()

    func close(_ a: CGFloat, _ b: CGFloat, _ eps: CGFloat = 0.001) -> Bool { abs(a - b) < eps }

    /// The diagram point at the centre of the view now.
    func centre(_ view: MermaidUIView) throws -> CGPoint {
        let fit = try #require(view.diagramFit())
        return fit.toDiagram(CGPoint(x: view.bounds.midX, y: view.bounds.midY))
    }

    // MARK: UIKit

    @Test func aZoomBeforeTheDiagramIsAppliedOnceItIsOnScreen() async throws {
        let view = MermaidUIView()
        view.options.adaptation = .asAuthored
        view.zoom(to: 2, animated: false)
        #expect(!view.isTransformed)
        view.setSource(Self.wide)
        let window = support.host(view)
        #expect(await support.waitUntil { view.diagram != nil })
        window.layoutIfNeeded()
        #expect(close(view.scale, 2))
        #expect(view.isTransformed)
        window.isHidden = true
    }

    /// A restore and then a zoom before the diagram: the zoom goes about the restored centre, as the
    /// same two calls on a view with its diagram do (it used to keep only the zoom, at the initial fit).
    @Test func aZoomAfterARestoreBeforeTheDiagramKeepsTheRestoredCentre() async throws {
        let (onScreen, window) = try await support.ready(Self.wide)
        let snapshot = MermaidViewportSnapshot(scale: 1.5, centerX: 400, centerY: 60)
        onScreen.restoreViewport(snapshot)
        onScreen.zoom(to: 2, animated: false)
        let expected = try centre(onScreen)
        #expect(close(onScreen.scale, 2))
        window.isHidden = true

        let early = MermaidUIView()
        early.options.adaptation = .asAuthored
        early.restoreViewport(snapshot)
        early.zoom(to: 2, animated: false)
        #expect(early.viewportSnapshot == MermaidViewportSnapshot(scale: 2, centerX: 400, centerY: 60), "the restore, at the zoom asked after it")
        early.setSource(Self.wide)
        let window2 = support.host(early)
        defer { window2.isHidden = true }
        #expect(await support.waitUntil { early.diagram != nil })
        window2.layoutIfNeeded()
        #expect(close(early.scale, 2))
        let got = try centre(early)
        #expect(close(got.x, expected.x, 0.5) && close(got.y, expected.y, 0.5), "\(got) vs \(expected)")
        // A restore after a zoom replaces it, as it does on screen.
        let later = MermaidUIView()
        later.zoom(to: 3, animated: false)
        later.restoreViewport(snapshot)
        #expect(later.viewportSnapshot == snapshot)
    }

    /// A restore whose centre an edge moves, then a zoom, before the diagram: the zoom goes about the
    /// centre the restore was clamped to, as the same calls on a laid-out view do. The view used to put
    /// the snapshot's own centre back at the zoom's scale, which other edges clamp, so it ended
    /// elsewhere (here near the top left corner instead of the middle of the left edge).
    @Test(arguments: [
        MermaidViewportSnapshot(scale: 1, centerX: 0, centerY: 0),
        MermaidViewportSnapshot(scale: 0.8, centerX: 5000, centerY: 9),
        MermaidViewportSnapshot(scale: 1.2, centerX: 300, centerY: -400),
    ])
    func aZoomAfterARestoreTheEdgesClampEndsAsOnALaidOutView(_ snapshot: MermaidViewportSnapshot) async throws {
        let (onScreen, window) = try await support.ready(Self.wide)
        onScreen.restoreViewport(snapshot)
        onScreen.zoom(to: 3, animated: false)
        let expected = try centre(onScreen)
        let scale = onScreen.scale
        window.isHidden = true

        let early = MermaidUIView()
        early.options.adaptation = .asAuthored
        early.restoreViewport(snapshot)
        early.zoom(to: 3, animated: false)
        early.setSource(Self.wide)
        let window2 = support.host(early)
        defer { window2.isHidden = true }
        #expect(await support.waitUntil { early.diagram != nil })
        window2.layoutIfNeeded()
        #expect(close(early.scale, scale))
        let got = try centre(early)
        #expect(close(got.x, expected.x, 0.5) && close(got.y, expected.y, 0.5), "\(snapshot): \(got) vs \(expected)")
        #expect(early.isTransformed)
    }

    @Test func aNewSourceDropsAWaitingZoom() async throws {
        let view = MermaidUIView()
        view.options.adaptation = .asAuthored
        view.setSource("flowchart LR\n  A --> B")
        view.zoom(to: 2, animated: false)
        view.setSource(Self.wide)
        let window = support.host(view)
        #expect(await support.waitUntil { view.diagram != nil })
        window.layoutIfNeeded()
        #expect(close(view.scale, Self.floor))
        #expect(!view.isTransformed)
        window.isHidden = true
    }

    @Test func aSnapshotRestoresTheScaleAndCentreInAnotherView() async throws {
        let (first, window) = try await support.ready(Self.wide)
        #expect(first.viewportSnapshot == nil, "nothing to keep at the initial fit")
        let renders = first.renderCount
        let size = first.bounds.size
        first.zoom(to: 2.5, animated: false)
        first.scrollView.setContentOffset(CGPoint(x: first.scrollView.contentOffset.x + 300, y: first.scrollView.contentOffset.y + 40), animated: false)
        let snapshot = try #require(first.viewportSnapshot)
        #expect(close(snapshot.scale, 2.5))
        let centre = try self.centre(first)
        #expect(close(snapshot.centerX, centre.x, 0.5) && close(snapshot.centerY, centre.y, 0.5))
        #expect(first.renderCount == renders, "no re-layout")
        #expect(first.bounds.size == size)
        window.isHidden = true

        // Through JSON, as @SceneStorage would keep it.
        let data = try JSONEncoder().encode(snapshot)
        let decoded = try JSONDecoder().decode(MermaidViewportSnapshot.self, from: data)
        #expect(decoded == snapshot)
        let second = MermaidUIView()
        second.options.adaptation = .asAuthored
        second.restoreViewport(decoded)
        #expect(second.viewportSnapshot == decoded, "waiting for a diagram")
        second.setSource(Self.wide)
        let window2 = support.host(second)
        #expect(await support.waitUntil { second.diagram != nil })
        window2.layoutIfNeeded()
        #expect(close(second.scale, 2.5))
        #expect(second.isTransformed)
        let restored = try self.centre(second)
        #expect(close(restored.x, centre.x, 0.5) && close(restored.y, centre.y, 0.5), "\(restored) vs \(centre)")
        window2.isHidden = true
    }

    @Test func restoringIsClampedAndResetClearsIt() async throws {
        let (view, window) = try await support.ready(Self.wide)
        let renders = view.renderCount
        view.restoreViewport(MermaidViewportSnapshot(scale: 40, centerX: -1000, centerY: -1000))
        #expect(close(view.scale, 4), "clamped to the largest zoom")
        #expect(view.viewport?.visibleBounds.left == 0, "and to the edges")
        #expect(view.isTransformed)
        view.resetZoom(animated: false)
        #expect(close(view.scale, Self.floor))
        #expect(!view.isTransformed)
        #expect(view.viewportSnapshot == nil)
        // No gestures, so no touch moves it: a snapshot does nothing.
        view.zoom.gestures = .none
        view.restoreViewport(MermaidViewportSnapshot(scale: 2, centerX: 0, centerY: 0))
        #expect(close(view.scale, Self.floor))
        #expect(!view.isTransformed)
        // Pan only: the centre comes back, at the rest scale.
        view.zoom.gestures = .pan
        view.restoreViewport(MermaidViewportSnapshot(scale: 2, centerX: 1000, centerY: 0))
        #expect(close(view.scale, Self.floor))
        #expect(view.isTransformed)
        #expect((view.viewport?.visibleBounds.left ?? 0) > 0)
        #expect(view.renderCount == renders, "no re-layout")
        window.isHidden = true
    }

    @Test func aNonFiniteSnapshotOrZoomIsIgnored() async throws {
        let (view, window) = try await support.ready(Self.wide)
        let renders = view.renderCount
        let offset = view.scrollView.contentOffset
        let bad: [MermaidViewportSnapshot] = [
            MermaidViewportSnapshot(scale: .nan, centerX: 10, centerY: 10),
            MermaidViewportSnapshot(scale: 2, centerX: .nan, centerY: 0),
            MermaidViewportSnapshot(scale: 2, centerX: 0, centerY: .infinity),
            MermaidViewportSnapshot(scale: 0, centerX: 0, centerY: 0),
            MermaidViewportSnapshot(scale: -1, centerX: 0, centerY: 0),
        ]
        for snapshot in bad {
            view.restoreViewport(snapshot)
            window.layoutIfNeeded()
            #expect(close(view.scale, Self.floor), "\(snapshot)")
            #expect(view.scrollView.contentOffset == offset)
            #expect(!view.isTransformed)
        }
        view.zoom(to: .nan, animated: false)
        #expect(close(view.scale, Self.floor))
        #expect(!view.isTransformed)
        // An infinite scale is a valid ask: it clamps to the largest zoom.
        view.restoreViewport(MermaidViewportSnapshot(scale: .infinity, centerX: 10, centerY: 10))
        #expect(close(view.scale, 4))
        #expect(view.renderCount == renders, "no re-layout")
        window.isHidden = true

        // Before a diagram: nothing waits, and a NaN zoom does not replace a waiting one.
        let early = MermaidUIView()
        early.options.adaptation = .asAuthored
        early.restoreViewport(MermaidViewportSnapshot(scale: .nan, centerX: 0, centerY: 0))
        #expect(early.viewportSnapshot == nil)
        early.zoom(to: 2, animated: false)
        early.zoom(to: .nan, animated: false)
        early.setSource(Self.wide)
        let window2 = support.host(early)
        #expect(await support.waitUntil { early.diagram != nil })
        window2.layoutIfNeeded()
        #expect(close(early.scale, 2))
        window2.isHidden = true
    }

    /// A zoom or a restore asked while the view is still being sized (a list row shows its diagram at
    /// the placeholder's height, then takes its own) ends where the same calls asked at the final size
    /// end: until the first gesture each new size applies it again, a zoom from the initial fit there.
    /// The view used to keep the zoom and scroll position of the size it was asked at, clamped, so the
    /// zoom was centred on what the first size showed. Here the view starts 390 points wide, where the
    /// readable fit shows the diagram's left part, and ends wide enough to show it whole at rest.
    @Test func aZoomOrRestoreAskedBeforeTheFinalSizeIsAppliedAtIt() async throws {
        // A centre no edge clamps, at either scale and either size, and one the edges clamp at the
        // restore's scale: the zoom after it goes about where the restore put the centre.
        let snapshot = MermaidViewportSnapshot(scale: 1.5, centerX: 600, centerY: 100)
        let corner = MermaidViewportSnapshot(scale: 1, centerX: 0, centerY: 0)
        let cases: [(String, (MermaidUIView) -> Void)] = [
            ("a zoom", { $0.zoom(to: 2, animated: false) }),
            ("a restore", { $0.restoreViewport(snapshot) }),
            ("a restore, then a zoom", {
                $0.restoreViewport(snapshot)
                $0.zoom(to: 2, animated: false)
            }),
            ("a restore the edges clamp, then a zoom", {
                $0.restoreViewport(corner)
                $0.zoom(to: 3, animated: false)
            }),
        ]
        let (probe, probeWindow) = try await support.ready(Self.wide)
        let d = try #require(probe.diagram)
        probeWindow.isHidden = true
        let final = (CGFloat(d.width) + 40).rounded(.up)
        for (name, calls) in cases {
            // The same calls at the final size.
            let (reference, referenceWindow) = try await support.ready(Self.wide)
            referenceWindow.frame.size.width = final
            referenceWindow.layoutIfNeeded()
            calls(reference)
            let expected = try centre(reference)
            let scale = reference.scale
            referenceWindow.isHidden = true

            for early in [false, true] {
                // Asked at 390 points, on the diagram or before it, then the view grows.
                let view = MermaidUIView()
                view.options.adaptation = .asAuthored
                if early { calls(view) }
                view.setSource(Self.wide)
                let window = support.host(view)
                defer { window.isHidden = true }
                #expect(await support.waitUntil { view.diagram != nil })
                window.layoutIfNeeded()
                if !early { calls(view) }
                window.frame.size.width = final
                window.layoutIfNeeded()
                let what = "\(name)\(early ? " before the diagram" : "")"
                #expect(close(view.scale, scale), "\(what): \(view.scale) vs \(scale)")
                let got = try centre(view)
                #expect(close(got.x, expected.x, 0.5) && close(got.y, expected.y, 0.5), "\(what): \(got) vs \(expected)")
                #expect(view.isTransformed)
            }
        }
        // A zoom from the initial fit, where the whole diagram shows at rest, goes about its centre.
        let (view, window) = try await support.ready(Self.wide)
        defer { window.isHidden = true }
        view.zoom(to: 2, animated: false)
        let first = try centre(view)
        #expect(abs(first.x - CGFloat(d.width) / 2) > 100, "at 390 points the zoom goes about the left part: \(first)")
        window.frame.size.width = final
        window.layoutIfNeeded()
        let middle = try centre(view)
        #expect(close(middle.x, CGFloat(d.width) / 2, 0.5) && close(middle.y, CGFloat(d.height) / 2, 0.5), "\(middle) vs \(d.width / 2), \(d.height / 2)")
        // After a gesture the zoom and scroll position are the reader's: a new size keeps them, clamped.
        let scroll = view.scrollView
        scroll.delegate?.scrollViewWillBeginDragging?(scroll)
        scroll.setContentOffset(CGPoint(x: scroll.contentOffset.x + 100, y: scroll.contentOffset.y), animated: false)
        scroll.delegate?.scrollViewDidEndDragging?(scroll, willDecelerate: false)
        let offset = scroll.contentOffset
        window.frame.size.width = final - 100
        window.layoutIfNeeded()
        #expect(close(view.scale, 2))
        #expect(scroll.contentOffset == offset, "\(scroll.contentOffset) vs \(offset)")
    }

    // MARK: SwiftUI

    struct Host: View {
        let source: String
        @ObservedObject var viewport: MermaidViewportState

        var body: some View {
            VStack {
                MermaidView(source, viewport: viewport)
                    .mermaidOptions(MermaidOptions(adaptation: .asAuthored))
                Spacer()
            }
        }
    }

    func hosted(_ viewport: MermaidViewportState, _ source: String = Self.wide) async throws -> (MermaidUIView, UIWindow) {
        let controller = UIHostingController(rootView: Host(source: source, viewport: viewport))
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        window.rootViewController = controller
        window.isHidden = false
        var found: MermaidUIView?
        let ok = await support.waitUntil {
            controller.view.layoutIfNeeded()
            found = ZoomViewTests().findMermaidViews(in: controller.view).first
            guard let v = found, v.diagram != nil else { return false }
            return abs(v.bounds.height - v.sizeThatFits(CGSize(width: v.bounds.width, height: .infinity)).height) < 1
        }
        #expect(ok)
        return (try #require(found), window)
    }

    @Test func theSwiftUIStateZoomsResetsAndPublishes() async throws {
        let state = MermaidViewportState()
        let (view, window) = try await hosted(state)
        #expect(await support.waitUntil { state.viewport != nil }, "published once the diagram settles")
        #expect(close(state.scale, Self.floor))
        #expect(!state.isTransformed)
        let renders = view.renderCount
        let height = view.bounds.height
        state.zoom(to: 2)
        #expect(close(view.scale, 2))
        #expect(await support.waitUntil { close(state.scale, 2) })
        #expect(state.isTransformed)
        state.zoom(to: 100)
        #expect(await support.waitUntil { close(state.scale, 4) }, "clamped")
        state.resetZoom()
        #expect(await support.waitUntil { close(state.scale, Self.floor) })
        #expect(!state.isTransformed)
        #expect(state.snapshot == nil)
        // A pan by the user shows too.
        view.scrollView.setContentOffset(CGPoint(x: 200, y: 0), animated: false)
        view.scrollView.delegate?.scrollViewDidEndDecelerating?(view.scrollView)
        #expect(await support.waitUntil { (state.viewport?.visibleBounds.left ?? 0) > 100 })
        #expect(view.renderCount == renders, "no re-layout")
        #expect(view.bounds.height == height)
        window.isHidden = true
    }

    @Test func theSwiftUIStateAppliesAZoomAskedBeforeTheView() async throws {
        let state = MermaidViewportState()
        state.zoom(to: 1.5)
        let (view, window) = try await hosted(state)
        #expect(await support.waitUntil { close(view.scale, 1.5) })
        #expect(await support.waitUntil { state.isTransformed })
        window.isHidden = true
    }

    @Test func theSwiftUIStateRestoresASnapshot() async throws {
        let first = MermaidViewportState()
        let (view, window) = try await hosted(first)
        first.zoom(to: 3)
        view.scrollView.setContentOffset(CGPoint(x: view.scrollView.contentOffset.x + 500, y: view.scrollView.contentOffset.y), animated: false)
        let saved = try #require(first.snapshot)
        let centre = try self.centre(view)
        window.isHidden = true

        let data = try JSONEncoder().encode(saved)
        let second = MermaidViewportState(restoring: try JSONDecoder().decode(MermaidViewportSnapshot.self, from: data))
        #expect(second.snapshot == saved, "kept until there is a view")
        let (view2, window2) = try await hosted(second)
        #expect(await support.waitUntil { close(view2.scale, 3) })
        let restored = try self.centre(view2)
        #expect(close(restored.x, centre.x, 0.5) && close(restored.y, centre.y, 0.5), "\(restored) vs \(centre)")
        #expect(await support.waitUntil { second.isTransformed })
        window2.isHidden = true
    }

    /// The state's zoom asked while SwiftUI is still sizing the view (here the hosting controller
    /// grows after the call, from 390 points, where the readable fit shows the diagram's left part, to
    /// wide enough for the whole diagram at rest): at the final size it goes about the diagram's
    /// centre, as the same zoom asked there from rest does. It used to stay about the centre of what
    /// the first size showed.
    @Test func theSwiftUIStatesZoomAskedBeforeTheFinalSizeIsAppliedAtIt() async throws {
        let state = MermaidViewportState()
        let (view, window) = try await hosted(state)
        defer { window.isHidden = true }
        let d = try #require(view.diagram)
        let final = (CGFloat(d.width) + 40).rounded(.up)
        state.zoom(to: 2)
        window.frame.size.width = final
        #expect(await support.waitUntil {
            window.layoutIfNeeded()
            let fits = view.sizeThatFits(CGSize(width: view.bounds.width, height: .infinity)).height
            return view.bounds.width == final && abs(view.bounds.height - fits) < 1
        }, "\(view.bounds)")
        #expect(close(view.scale, 2))
        let got = try centre(view)
        #expect(close(got.x, CGFloat(d.width) / 2, 0.5) && close(got.y, CGFloat(d.height) / 2, 0.5), "\(got) vs \(d.width / 2), \(d.height / 2)")
        #expect(await support.waitUntil { state.isTransformed && state.viewport.map { close(CGFloat($0.scale), 2) } == true })
    }

    @Test func aSnapshotGivesAViewShowingTheRowsDiagramTheSameScaleAndCentre() async throws {
        let (row, window) = try await support.ready(Self.wide)
        row.zoom(to: 2.5, animated: false)
        row.scrollView.setContentOffset(CGPoint(x: row.scrollView.contentOffset.x + 300, y: row.scrollView.contentOffset.y + 40), animated: false)
        let snapshot = try #require(row.viewportSnapshot)
        let centre = try self.centre(row)
        let d = try #require(row.diagram)
        window.isHidden = true
        // A viewer: a fresh view, the snapshot before the diagram (it waits), then the row's diagram.
        let viewer = MermaidUIView()
        viewer.restoreViewport(snapshot)
        #expect(viewer.viewportSnapshot == snapshot, "waiting for a diagram")
        viewer.setDiagram(d)
        let window2 = support.host(viewer)
        defer { window2.isHidden = true }
        window2.layoutIfNeeded()
        #expect(close(viewer.scale, 2.5))
        #expect(viewer.isTransformed)
        let restored = try self.centre(viewer)
        #expect(close(restored.x, centre.x, 0.5) && close(restored.y, centre.y, 0.5), "\(restored) vs \(centre)")
        #expect(viewer.renderCount == 0)
        // Handed back: the row takes the viewer's zoom, at once.
        let back = try #require(viewer.viewportSnapshot)
        row.resetZoom(animated: false)
        row.restoreViewport(back)
        #expect(close(row.scale, 2.5))
    }

    @Test func anotherGivenDiagramOrContentIDStartsAtTheInitialFit() async throws {
        let (first, window) = try await support.ready(Self.wide)
        let d = try #require(first.diagram)
        first.setSource(Self.wide, contentID: "another render")
        #expect(await support.waitUntil { first.diagram != nil && first.diagram !== d })
        let e = try #require(first.diagram)
        window.isHidden = true
        let viewer = MermaidUIView()
        viewer.setDiagram(d, contentID: "m1")
        let window2 = support.host(viewer)
        defer { window2.isHidden = true }
        window2.layoutIfNeeded()
        viewer.zoom(to: 2, animated: false)
        #expect(viewer.isTransformed)
        // The same diagram and id: the zoom stays.
        viewer.setDiagram(d, contentID: "m1")
        #expect(viewer.isTransformed)
        // A new id: back to the initial fit.
        viewer.setDiagram(d, contentID: "m2")
        #expect(!viewer.isTransformed)
        window2.layoutIfNeeded()
        viewer.zoom(to: 2, animated: false)
        #expect(viewer.isTransformed)
        // Another diagram object with the same id: back to the initial fit too.
        viewer.setDiagram(e, contentID: "m2")
        #expect(!viewer.isTransformed)
        // A restore waiting on a view that shows a source is dropped by a given diagram.
        let other = MermaidUIView()
        other.options.adaptation = .asAuthored
        other.setSource(Self.wide + "\n%% waits")
        other.restoreViewport(MermaidViewportSnapshot(scale: 2, centerX: 100, centerY: 50))
        other.setDiagram(d)
        #expect(other.viewportSnapshot == nil)
        #expect(viewer.renderCount == 0)
    }

    /// Two diagrams of one stream, as a view gives them while its source streams in: the first
    /// statements, then the whole source. Wider than a phone at its readable fit.
    func streamedPair() async throws -> (MermaidDiagram, MermaidDiagram) {
        let lines = Self.wide.split(separator: "\n", omittingEmptySubsequences: false)
        let prefix = lines.prefix(3).joined(separator: "\n") + "\n"
        let view = MermaidUIView()
        view.options.adaptation = .asAuthored
        view.setSource(prefix, isComplete: false)
        let window = support.host(view)
        defer { window.isHidden = true }
        #expect(await support.waitUntil { view.diagram != nil })
        let first = try #require(view.diagram)
        view.setSource(Self.wide, isComplete: true)
        #expect(await support.waitUntil { view.diagram.map { $0 !== first && !$0.isPartial } == true })
        let second = try #require(view.diagram)
        #expect(first.lineage != 0 && first.lineage == second.lineage, "one stream")
        #expect(first.elements.count < second.elements.count)
        return (first, second)
    }

    /// A given diagram of the stream the view shows (decided 2026-12-01): the same content, as the
    /// growing source is, so the zoom stays; a diagram of another stream, or a headless render's, is new
    /// content. Before, any other diagram object reset the zoom.
    @Test func aGivenDiagramOfTheSameStreamKeepsTheZoom() async throws {
        let (partial, whole) = try await streamedPair()
        let viewer = MermaidUIView()
        viewer.setDiagram(partial, contentID: "m1")
        let window = support.host(viewer)
        defer { window.isHidden = true }
        window.layoutIfNeeded()
        viewer.zoom(to: 2, animated: false)
        viewer.scrollView.setContentOffset(CGPoint(x: viewer.scrollView.contentOffset.x + 40, y: viewer.scrollView.contentOffset.y), animated: false)
        viewer.setDiagram(whole, contentID: "m1")
        #expect(viewer.diagram === whole)
        window.layoutIfNeeded()
        #expect(viewer.isTransformed, "the same stream keeps the zoom")
        #expect(close(viewer.scale, 2))
        // A new id is new content, whatever the stream.
        viewer.setDiagram(partial, contentID: "m2")
        #expect(!viewer.isTransformed)
        window.layoutIfNeeded()
        viewer.zoom(to: 2, animated: false)
        // A headless render has no stream: new content, even of the same source.
        let options = MermaidOptions(adaptation: .asAuthored)
        let headless = try await MermaidDiagram.render(Self.wide, width: 390, options: options)
        #expect(headless.lineage == 0)
        viewer.setDiagram(headless, contentID: "m2")
        #expect(!viewer.isTransformed)
        window.layoutIfNeeded()
        viewer.zoom(to: 2, animated: false)
        let again = try await MermaidDiagram.render(Self.wide, width: 390, options: options)
        viewer.setDiagram(again, contentID: "m2")
        #expect(!viewer.isTransformed, "another headless render is other content")
        // A source after the given diagrams is new content.
        window.layoutIfNeeded()
        viewer.setDiagram(whole, contentID: "m2")
        window.layoutIfNeeded()
        viewer.zoom(to: 2, animated: false)
        #expect(viewer.isTransformed)
        viewer.setSource(Self.wide, contentID: "m2")
        #expect(!viewer.isTransformed)
    }

    @Test func theSwiftUIViewKeepsTheZoomForAGivenDiagramOfTheSameStream() async throws {
        let (partial, whole) = try await streamedPair()
        let state = MermaidViewportState()
        let controller = UIHostingController(rootView: DiagramHost(diagram: partial, viewport: state))
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        window.rootViewController = controller
        window.isHidden = false
        defer { window.isHidden = true }
        var found: MermaidUIView?
        #expect(await support.waitUntil {
            controller.view.layoutIfNeeded()
            found = ZoomViewTests().findMermaidViews(in: controller.view).first
            return found?.viewport != nil
        })
        let view = try #require(found)
        state.zoom(to: 2)
        #expect(await support.waitUntil { state.isTransformed })
        controller.rootView = DiagramHost(diagram: whole, viewport: state)
        #expect(await support.waitUntil {
            controller.view.layoutIfNeeded()
            return view.diagram === whole
        })
        #expect(close(view.scale, 2))
        #expect(view.isTransformed)
        #expect(await support.waitUntil { state.viewport.map { $0.isTransformed && close(CGFloat($0.scale), 2) } == true })
        // A diagram of another stream starts at its fit.
        let other = try await MermaidDiagram.render(Self.wide, width: 390, options: MermaidOptions(adaptation: .asAuthored))
        controller.rootView = DiagramHost(diagram: other, viewport: state)
        #expect(await support.waitUntil {
            controller.view.layoutIfNeeded()
            return view.diagram === other && !state.isTransformed
        })
        #expect(!view.isTransformed)
    }

    struct DiagramHost: View {
        let diagram: MermaidDiagram
        @ObservedObject var viewport: MermaidViewportState

        var body: some View {
            VStack {
                MermaidView(diagram: diagram, viewport: viewport)
                Spacer()
            }
        }
    }

    @Test func theSwiftUIViewOfAGivenDiagramStartsFromASnapshot() async throws {
        let first = MermaidViewportState()
        let (view, window) = try await hosted(first)
        first.zoom(to: 3)
        view.scrollView.setContentOffset(CGPoint(x: view.scrollView.contentOffset.x + 500, y: view.scrollView.contentOffset.y), animated: false)
        let saved = try #require(first.snapshot)
        let centre = try self.centre(view)
        let d = try #require(view.diagram)
        window.isHidden = true

        // A viewer of the row's diagram, from the row's snapshot.
        let second = MermaidViewportState(restoring: saved)
        let controller = UIHostingController(rootView: DiagramHost(diagram: d, viewport: second))
        let window2 = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        window2.rootViewController = controller
        window2.isHidden = false
        defer { window2.isHidden = true }
        var found: MermaidUIView?
        #expect(await support.waitUntil {
            controller.view.layoutIfNeeded()
            found = ZoomViewTests().findMermaidViews(in: controller.view).first
            return found.map { close($0.scale, 3) } ?? false
        })
        let view2 = try #require(found)
        #expect(view2.diagram === d)
        #expect(view2.renderCount == 0)
        let restored = try self.centre(view2)
        #expect(close(restored.x, centre.x, 0.5) && close(restored.y, centre.y, 0.5), "\(restored) vs \(centre)")
        #expect(await support.waitUntil { second.isTransformed })
        #expect(second.snapshot.map { close(CGFloat($0.scale), 3) } == true)
    }

    @Test func theSwiftUIStateDropsANonFiniteSnapshot() {
        let state = MermaidViewportState(restoring: MermaidViewportSnapshot(scale: .nan, centerX: 0, centerY: 0))
        #expect(state.snapshot == nil)
        state.restore(MermaidViewportSnapshot(scale: 2, centerX: .infinity, centerY: 0))
        #expect(state.snapshot == nil)
        state.zoom(to: .nan)
        #expect(!state.isTransformed)
    }

    @Test func aNewSourceResetsTheSwiftUIState() async throws {
        let state = MermaidViewportState()
        let controller = UIHostingController(rootView: Host(source: Self.wide, viewport: state))
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        window.rootViewController = controller
        window.isHidden = false
        var found: MermaidUIView?
        #expect(await support.waitUntil {
            controller.view.layoutIfNeeded()
            found = ZoomViewTests().findMermaidViews(in: controller.view).first
            return found?.diagram != nil
        })
        let view = try #require(found)
        state.zoom(to: 2)
        #expect(await support.waitUntil { state.isTransformed })
        // Streamed text that grows keeps the zoom...
        controller.rootView = Host(source: Self.wide + "\n  A --> Z[Zed]", viewport: state)
        #expect(await support.waitUntil {
            controller.view.layoutIfNeeded()
            return view.diagram?.elements.contains { $0.label == "Zed" } == true
        })
        #expect(close(view.scale, 2))
        #expect(state.isTransformed)
        // ...another chart starts again from its fit, and the state says so.
        controller.rootView = Host(source: TestSupport.samples[1].source, viewport: state)
        #expect(await support.waitUntil {
            controller.view.layoutIfNeeded()
            return !state.isTransformed
        })
        #expect(state.snapshot == nil)
        window.isHidden = true
    }

    /// A restore asked in the same action as a new source is for the new content, as `setSource` and
    /// then `restoreViewport` are on the UIKit view: the state reached the view before the update that
    /// sets the source, so the old diagram was restored and the new one reset. One asked on its own,
    /// once SwiftUI has updated the view, stays with its content.
    @Test func aRestoreAskedWithANewSourceIsForThatSource() async throws {
        let other = Self.wide.replacingOccurrences(of: "Write the code", with: "Draft the code")
        let snapshot = MermaidViewportSnapshot(scale: 2, centerX: 400, centerY: 60)
        let (onScreen, window0) = try await support.ready(other)
        onScreen.restoreViewport(snapshot)
        let expected = try centre(onScreen)
        window0.isHidden = true

        let state = MermaidViewportState()
        let (view, window) = try await hosted(state)
        defer { window.isHidden = true }
        let controller = try #require(window.rootViewController as? UIHostingController<Host>)
        // One action: the new source, then the restore.
        controller.rootView = Host(source: other, viewport: state)
        state.restore(snapshot)
        #expect(await support.waitUntil {
            controller.view.layoutIfNeeded()
            return view.diagram?.elements.contains { $0.label == "Draft the code" } == true
        })
        window.layoutIfNeeded()
        #expect(close(view.scale, 2), "scale \(view.scale)")
        let got = try centre(view)
        #expect(close(got.x, expected.x, 0.5) && close(got.y, expected.y, 0.5), "\(got) vs \(expected)")

        // A zoom asked on its own, and the update it brings: the next source is new content, at its fit.
        state.zoom(to: 3)
        controller.view.layoutIfNeeded()
        controller.rootView = Host(source: Self.wide, viewport: state)
        #expect(await support.waitUntil {
            controller.view.layoutIfNeeded()
            return view.diagram?.elements.contains { $0.label == "Write the code" } == true
        })
        window.layoutIfNeeded()
        #expect(!view.isTransformed)
    }

    /// A one-row `List` of a diagram with `viewport`, which the host does not observe.
    struct ListHost: View {
        let source: String
        let viewport: MermaidViewportState

        var body: some View {
            List {
                MermaidView(source, viewport: viewport)
                    .mermaidOptions(MermaidOptions(adaptation: .asAuthored))
            }
            .listStyle(.plain)
        }
    }

    /// The same in a `List` row, whose view the list reuses: the hosting view's layout pass, which
    /// came before the cell's update, ended the restore before that update set the new source, so the
    /// new diagram opened at its fit. What was asked now ends at the representable's update alone.
    @Test func aRestoreAskedWithANewSourceInAListRowIsForThatSource() async throws {
        let other = Self.wide.replacingOccurrences(of: "Write the code", with: "Draft the code")
        let snapshot = MermaidViewportSnapshot(scale: 2, centerX: 400, centerY: 60)
        let state = MermaidViewportState()
        let controller = UIHostingController(rootView: ListHost(source: Self.wide, viewport: state))
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        window.rootViewController = controller
        window.isHidden = false
        defer { window.isHidden = true }
        func shows(_ label: String) -> MermaidUIView? {
            controller.view.layoutIfNeeded()
            guard let v = ZoomViewTests().findMermaidViews(in: controller.view).first, v.diagramFit() != nil,
                v.diagram?.elements.contains(where: { $0.label == label }) == true
            else { return nil }
            return v
        }
        #expect(await support.waitUntil { shows("Write the code") != nil })
        let view = try #require(shows("Write the code"))
        // One action: the new source, then the restore.
        controller.rootView = ListHost(source: other, viewport: state)
        state.restore(snapshot)
        #expect(await support.waitUntil { shows("Draft the code") != nil })
        #expect(try #require(shows("Draft the code")) === view, "the same view, reused")
        window.layoutIfNeeded()
        #expect(close(view.scale, 2), "scale \(view.scale)")
        #expect(view.isTransformed)
    }

    /// A diagram whose view is made again for each source (`.id(source)`).
    struct NewViewHost: View {
        let source: String
        let viewport: MermaidViewportState

        var body: some View {
            VStack {
                MermaidView(source, viewport: viewport)
                    .mermaidOptions(MermaidOptions(adaptation: .asAuthored))
                    .id(source)
                Spacer()
            }
        }
    }

    /// A restore asked with a new source whose view is a new one: SwiftUI makes the new view, which
    /// the state takes, before it dismantles the old, so the restore was dropped and the old view, which
    /// the state no longer let go of, still reported into it. Now the new view gets the restore and the
    /// old one is unhooked.
    @Test func aRestoreAskedWithANewSourceInANewViewIsForThatSource() async throws {
        let other = Self.wide.replacingOccurrences(of: "Write the code", with: "Draft the code")
        let snapshot = MermaidViewportSnapshot(scale: 2, centerX: 400, centerY: 60)
        let state = MermaidViewportState()
        let controller = UIHostingController(rootView: NewViewHost(source: Self.wide, viewport: state))
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        window.rootViewController = controller
        window.isHidden = false
        defer { window.isHidden = true }
        func shows(_ label: String) -> MermaidUIView? {
            controller.view.layoutIfNeeded()
            guard let v = ZoomViewTests().findMermaidViews(in: controller.view).first, v.diagramFit() != nil,
                v.diagram?.elements.contains(where: { $0.label == label }) == true
            else { return nil }
            return v
        }
        #expect(await support.waitUntil { shows("Write the code") != nil && state.viewport != nil })
        let old = try #require(shows("Write the code"))
        controller.rootView = NewViewHost(source: other, viewport: state)
        state.restore(snapshot)
        #expect(await support.waitUntil { shows("Draft the code") != nil })
        let view = try #require(shows("Draft the code"))
        #expect(view !== old, "a new view")
        window.layoutIfNeeded()
        #expect(close(view.scale, 2), "scale \(view.scale)")
        #expect(await support.waitUntil { state.viewport.map { close(CGFloat($0.scale), 2) } ?? false })
        // The old view, out of the window, no longer reports into the state.
        #expect(old.onViewportSettle == nil)
        old.zoom(to: 3, animated: false)
        try await Task.sleep(nanoseconds: 200_000_000)
        #expect(state.viewport.map { close(CGFloat($0.scale), 2) } ?? false, "\(String(describing: state.viewport))")
    }

    /// A zoom asked while the view is out of a window, where SwiftUI does not update it, then other
    /// content when it is back: the zoom was for the diagram it showed, and the new one opens at its
    /// fit. With no layout pass out of a window, the state kept the zoom and gave it to the new source.
    @Test func aZoomAskedOutOfAWindowStaysWithItsContent() async throws {
        let other = Self.wide.replacingOccurrences(of: "Write the code", with: "Draft the code")
        let state = MermaidViewportState()
        let (view, window) = try await hosted(state)
        defer { window.isHidden = true }
        let controller = try #require(window.rootViewController as? UIHostingController<Host>)
        controller.view.removeFromSuperview()
        state.zoom(to: 2)
        #expect(close(view.scale, 2))
        try await Task.sleep(nanoseconds: 200_000_000)
        controller.rootView = Host(source: other, viewport: state)
        window.addSubview(controller.view)
        #expect(await support.waitUntil {
            controller.view.layoutIfNeeded()
            return view.diagram?.elements.contains { $0.label == "Draft the code" } == true
        })
        window.layoutIfNeeded()
        #expect(!view.isTransformed, "scale \(view.scale)")
    }

    /// One row of a list: a message's diagram with the message's own viewport state.
    struct Row: View {
        let source: String
        let id: String
        @ObservedObject var viewport: MermaidViewportState

        var body: some View {
            VStack {
                MermaidView(source, contentID: id, viewport: viewport)
                    .mermaidOptions(MermaidOptions(adaptation: .asAuthored))
                Spacer()
            }
        }
    }

    /// A list reuses one `MermaidView` for another message, each message with a state of its own: the
    /// outgoing message's state keeps its zoom, and gets it back when the view shows that message again.
    @Test func aReusedViewKeepsEachMessagesZoomInItsOwnState() async throws {
        let other = Self.wide.replacingOccurrences(of: "Write the code", with: "Draft the code")
        let first = MermaidViewportState()
        let second = MermaidViewportState()
        let controller = UIHostingController(rootView: Row(source: Self.wide, id: "m1", viewport: first))
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        window.rootViewController = controller
        window.isHidden = false
        func shows(_ id: String, _ label: String) -> MermaidUIView? {
            controller.view.layoutIfNeeded()
            guard let v = ZoomViewTests().findMermaidViews(in: controller.view).first, v.contentID == AnyHashable(id),
                v.diagram?.elements.contains(where: { $0.label == label }) == true
            else { return nil }
            return v
        }
        #expect(await support.waitUntil { shows("m1", "Write the code") != nil })
        let view = try #require(shows("m1", "Write the code"))
        first.zoom(to: 2)
        view.scrollView.setContentOffset(CGPoint(x: view.scrollView.contentOffset.x + 300, y: view.scrollView.contentOffset.y), animated: false)
        let saved = try #require(first.snapshot)

        // The row shows the second message: it starts at its fit, and the first message's state keeps its zoom.
        controller.rootView = Row(source: other, id: "m2", viewport: second)
        #expect(await support.waitUntil { shows("m2", "Draft the code") != nil })
        #expect(try #require(shows("m2", "Draft the code")) === view, "the same view, reused")
        #expect(!view.isTransformed)
        #expect(first.snapshot == saved, "the first message's zoom is kept in its state")
        second.zoom(to: 1.5)
        let savedSecond = try #require(second.snapshot)

        // Back to the first message: its zoom comes back; then the second's.
        controller.rootView = Row(source: Self.wide, id: "m1", viewport: first)
        #expect(await support.waitUntil { shows("m1", "Write the code") != nil && close(view.scale, 2) }, "scale \(view.scale)")
        let centre = try self.centre(view)
        #expect(close(centre.x, saved.centerX, 0.5) && close(centre.y, saved.centerY, 0.5), "\(centre) vs \(saved)")
        #expect(second.snapshot == savedSecond)
        controller.rootView = Row(source: other, id: "m2", viewport: second)
        #expect(await support.waitUntil { shows("m2", "Draft the code") != nil && close(view.scale, 1.5) }, "scale \(view.scale)")
        #expect(view.isTransformed)
        window.isHidden = true
    }

    /// With no view, the state's values say what it holds for the next view: `viewport` nil, and
    /// `isTransformed`, `scale` and `snapshot` from the restore or the zoom it holds, each change
    /// published. A fresh `MermaidViewportState(restoring:)` had a snapshot but was not transformed.
    @Test func aStateWithNoViewSaysWhatItHolds() {
        let state = MermaidViewportState()
        var changes = 0
        let watch = state.objectWillChange.sink { changes += 1 }
        defer { watch.cancel() }
        #expect(state.viewport == nil && !state.isTransformed && state.scale == 1 && state.snapshot == nil)
        let saved = MermaidViewportSnapshot(scale: 2.5, centerX: 300, centerY: 40)
        let restoring = MermaidViewportState(restoring: saved)
        #expect(restoring.snapshot == saved)
        #expect(restoring.isTransformed, "it holds a restore for the diagram to come")
        #expect(restoring.scale == 2.5)
        #expect(restoring.viewport == nil)
        state.zoom(to: 2)
        #expect(state.isTransformed && state.scale == 2 && state.snapshot == nil, "a zoom alone has no centre")
        state.restore(saved)
        #expect(state.isTransformed && state.scale == 2.5 && state.snapshot == saved)
        state.zoom(to: 3)
        #expect(state.scale == 3 && state.snapshot == MermaidViewportSnapshot(scale: 3, centerX: 300, centerY: 40))
        state.resetZoom()
        #expect(!state.isTransformed && state.scale == 1 && state.snapshot == nil)
        #expect(changes == 4, "each call published")
        restoring.resetZoom()
        #expect(!restoring.isTransformed && restoring.snapshot == nil)
    }

    /// The state of a row whose view another message took (a list reusing the view): from the next turn
    /// its viewport is nil, and its values say what it keeps for that message, then follow a reset and a
    /// restore asked with no view. It used to publish the view's last viewport for good, so it stayed
    /// transformed after a reset, and a fresh state's restore was not transformed.
    @Test func aStateWhoseViewGoesSaysWhatItHolds() async throws {
        let other = Self.wide.replacingOccurrences(of: "Write the code", with: "Draft the code")
        let first = MermaidViewportState()
        let second = MermaidViewportState()
        let controller = UIHostingController(rootView: Row(source: Self.wide, id: "m1", viewport: first))
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        window.rootViewController = controller
        window.isHidden = false
        defer { window.isHidden = true }
        func shows(_ id: String) -> Bool {
            controller.view.layoutIfNeeded()
            guard let v = ZoomViewTests().findMermaidViews(in: controller.view).first else { return false }
            return v.contentID == AnyHashable(id) && v.diagram != nil
        }
        #expect(await support.waitUntil { shows("m1") })
        first.zoom(to: 2)
        #expect(await support.waitUntil { first.viewport.map { close(CGFloat($0.scale), 2) } == true })
        let saved = try #require(first.snapshot)
        controller.rootView = Row(source: other, id: "m2", viewport: second)
        #expect(await support.waitUntil { shows("m2") && first.viewport == nil }, "\(String(describing: first.viewport))")
        #expect(first.isTransformed, "it keeps the zoom for its message")
        #expect(close(first.scale, 2))
        #expect(first.snapshot == saved)
        first.resetZoom()
        #expect(!first.isTransformed)
        #expect(first.scale == 1)
        #expect(first.snapshot == nil)
        let restored = MermaidViewportSnapshot(scale: 1.5, centerX: 400, centerY: 60)
        first.restore(restored)
        #expect(first.isTransformed)
        #expect(first.scale == 1.5)
        #expect(first.snapshot == restored)
        #expect(first.viewport == nil)
        // Shown again: it reports its view's viewport, the restore applied.
        controller.rootView = Row(source: Self.wide, id: "m1", viewport: first)
        #expect(await support.waitUntil { shows("m1") && first.viewport.map { close(CGFloat($0.scale), 1.5) && $0.isTransformed } == true })
    }

    @Test func aViewMadeAgainGetsTheZoomBack() async throws {
        let state = MermaidViewportState()
        let (view, window) = try await hosted(state)
        state.zoom(to: 2)
        // A list row made again: the old view goes, a new one comes for the same source.
        state.detach(view)
        let fresh = MermaidUIView()
        fresh.options.adaptation = .asAuthored
        fresh.setSource(Self.wide)
        state.attach(fresh)
        let window2 = support.host(fresh)
        #expect(await support.waitUntil { fresh.diagram != nil })
        window2.layoutIfNeeded()
        #expect(close(fresh.scale, 2))
        // But not for another source.
        state.detach(fresh)
        let other = MermaidUIView()
        other.options.adaptation = .asAuthored
        other.setSource(TestSupport.samples[1].source)
        state.attach(other)
        let window3 = support.host(other)
        #expect(await support.waitUntil { other.diagram != nil })
        window3.layoutIfNeeded()
        #expect(!other.isTransformed)
        window.isHidden = true
        window2.isHidden = true
        window3.isHidden = true
    }

    /// `MermaidViewportState(restoring:)` and a zoom from `.onAppear`, after the state is attached to a
    /// view with no diagram yet: the zoom goes about the restored centre, as with the diagram on screen
    /// and as when the state has no view (the view kept only the zoom, at the initial fit).
    @Test func theSwiftUIStateKeepsARestoredCentreUnderAZoomAskedBeforeTheDiagram() async throws {
        let snapshot = MermaidViewportSnapshot(scale: 1.5, centerX: 400, centerY: 60)
        let (onScreen, window) = try await support.ready(Self.wide)
        onScreen.restoreViewport(snapshot)
        onScreen.zoom(to: 2, animated: false)
        let expected = try centre(onScreen)
        window.isHidden = true

        let state = MermaidViewportState(restoring: snapshot)
        let view = MermaidUIView()
        view.options.adaptation = .asAuthored
        view.setSource(Self.wide)
        state.attach(view)  // the representable's update
        state.zoom(to: 2)  // .onAppear
        #expect(state.snapshot == MermaidViewportSnapshot(scale: 2, centerX: 400, centerY: 60))
        let window2 = support.host(view)
        defer { window2.isHidden = true }
        #expect(await support.waitUntil { view.diagram != nil })
        window2.layoutIfNeeded()
        #expect(close(view.scale, 2))
        let got = try centre(view)
        #expect(close(got.x, expected.x, 0.5) && close(got.y, expected.y, 0.5), "\(got) vs \(expected)")
    }

    /// A zoom asked while the view waits for its diagram, then the view goes (a list row scrolled off,
    /// or reused for another message): the state keeps the zoom for the next view of that content.
    @Test func aZoomWaitingInAViewThatGoesComesBackWithTheNextView() async throws {
        let state = MermaidViewportState()
        let view = MermaidUIView()
        view.options.adaptation = .asAuthored
        view.setSource(Self.wide)
        state.attach(view)
        state.zoom(to: 2)  // no window, so no diagram: it waits in the view
        state.detach(view)
        let fresh = MermaidUIView()
        fresh.options.adaptation = .asAuthored
        fresh.setSource(Self.wide)
        state.attach(fresh)
        let window = support.host(fresh)
        #expect(await support.waitUntil { fresh.diagram != nil })
        window.layoutIfNeeded()
        #expect(close(fresh.scale, 2))
        #expect(fresh.isTransformed)
        window.isHidden = true
        // Not for another content: the zoom belonged to the last one.
        let waiting = MermaidUIView()
        waiting.options.adaptation = .asAuthored
        waiting.setSource(Self.wide)
        state.resetZoom()
        state.detach(fresh)
        state.attach(waiting)
        state.zoom(to: 2)
        state.detach(waiting)
        let other = MermaidUIView()
        other.options.adaptation = .asAuthored
        other.setSource(TestSupport.samples[1].source)
        state.attach(other)
        let window2 = support.host(other)
        #expect(await support.waitUntil { other.diagram != nil })
        window2.layoutIfNeeded()
        #expect(!other.isTransformed)
        window2.isHidden = true
    }

    /// The state is attached while its view has no diagram; the diagram comes, then new content with
    /// none, before the view reports: the state ends at nil, as the view does. The state used to read
    /// the view's viewport itself on a later turn after attaching, behind the view's back: the view,
    /// whose last report was nil, then never reported that the diagram went, and the state kept it
    /// (in the full suite, the test below, when the diagram came between the two).
    @Test func theStateEndsWhereItsViewDoesWhenADiagramComesAndGoesBeforeAReport() async throws {
        // The wide sample's parse and scene in caches of the test's own, so the view shows it on the spot.
        let caches = TestSupport.ownCaches()
        let warm = MermaidUIView()
        warm.renderCaches = caches
        warm.options.adaptation = .asAuthored
        warm.setSource(Self.wide)
        let warmWindow = support.host(warm)
        #expect(await support.waitUntil { warm.diagram != nil })
        warmWindow.isHidden = true

        let view = MermaidUIView()
        view.renderCaches = caches
        view.options.adaptation = .asAuthored
        let window = support.host(view)
        defer { window.isHidden = true }
        let state = MermaidViewportState()
        state.attach(view)
        // Queued behind whatever attaching queued, and ahead of the view's report of the diagram below.
        Task { @MainActor in view.setSource("flowchart LR\n  A -->", contentID: "m3") }
        view.setSource(Self.wide, contentID: "m2")
        #expect(view.diagram != nil, "from the caches, on the spot")
        #expect(await support.waitUntil {
            if case .failed = view.state { return state.viewport == nil }
            return false
        }, "\(String(describing: state.viewport))")
        #expect(view.viewport == nil)
    }

    /// A list reuses the view for another message whose diagram rests where the last one did: that
    /// message's state still learns where it rests. And a source with no diagram to show publishes nil.
    @Test func eachContentPublishesItsViewportAndNoDiagramPublishesNil() async throws {
        let first = MermaidViewportState()
        let second = MermaidViewportState()
        let controller = UIHostingController(rootView: Row(source: Self.wide, id: "m1", viewport: first))
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        window.rootViewController = controller
        window.isHidden = false
        defer { window.isHidden = true }
        // At rest: SwiftUI has laid the row's view out at its diagram's height, and `state` has heard
        // where the diagram rests there. A viewport heard before (while the view still had the
        // placeholder's height, the diagram having come from a render) is not where it rests.
        func rests(_ id: String, _ state: MermaidViewportState) -> Bool {
            controller.view.layoutIfNeeded()
            guard let v = ZoomViewTests().findMermaidViews(in: controller.view).first, v.contentID == AnyHashable(id), v.diagram != nil,
                abs(v.bounds.height - v.sizeThatFits(CGSize(width: v.bounds.width, height: .infinity)).height) < 1
            else { return false }
            return state.viewport != nil && state.viewport == v.viewport
        }
        #expect(await support.waitUntil { rests("m1", first) }, "\(String(describing: first.viewport))")
        let firstRests = try #require(first.viewport)
        // The same text as another message: the same diagram, at the same place.
        controller.rootView = Row(source: Self.wide, id: "m2", viewport: second)
        #expect(await support.waitUntil { rests("m2", second) }, "\(String(describing: second.viewport))")
        #expect(second.viewport == firstRests)
        #expect(first.viewport == nil, "no view shows the first message's state now")
        // A broken source of a new message: no diagram, so nil.
        controller.rootView = Row(source: "flowchart LR\n  A -->", id: "m3", viewport: second)
        #expect(await support.waitUntil {
            controller.view.layoutIfNeeded()
            return second.viewport == nil
        })
    }
}
#endif
