// The "still drawing" state on the iOS Simulator (docs/design/2026-12-01-render-limits.md): a render not
// back a second after the view asked for it (a clock of the test's own) gives the placeholder
// `isDrawing`, shows the activity indicator and "Drawing…", and announces it to VoiceOver once; while a
// stream's next text is slow, its last good diagram stays with the indicator over it; both go when the
// render is back. Mirrors merfolk-android's MermaidViewContentTest.kt and merfolk-compose's
// MermaidContentTest.kt.
#if canImport(UIKit)
import Foundation
import Testing
import UIKit
@_spi(Preview) import MerfolkCore
@_spi(Preview) @_spi(Internal) @testable import MerfolkUIKit

/// The drawing timer's clock, moved by the test: work scheduled waits until ``fire()``.
@MainActor
final class TestDrawingClock {
    private var pending: [(id: Int, nanoseconds: UInt64, work: @MainActor () -> Void)] = []
    private var next = 0

    /// The delays of the work waiting, in nanoseconds.
    var scheduled: [UInt64] { pending.map(\.nanoseconds) }

    func schedule(_ nanoseconds: UInt64, _ work: @escaping @MainActor () -> Void) -> @MainActor () -> Void {
        next += 1
        let id = next
        pending.append((id, nanoseconds, work))
        return { [weak self] in self?.pending.removeAll { $0.id == id } }
    }

    /// The time passes: the work waiting and not cancelled runs.
    func fire() {
        let due = pending
        pending = []
        for p in due { p.work() }
    }
}

@MainActor
struct DrawingStateTests {
    /// Holds a view's render where it hops back from its layout, until released.
    final class Gate {
        var held = false
        var released = false
    }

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

    func hold(_ view: MermaidUIView) -> Gate {
        let gate = Gate()
        view.renderHeldAtHop = { hop in
            guard hop == .layout, !gate.released else { return }
            gate.held = true
            while !gate.released { try? await Task.sleep(nanoseconds: 1_000_000) }
        }
        return gate
    }

    func unique(_ source: String) -> String { source + "\n%% \(UUID().uuidString)\n" }

    let goodA = "flowchart TD\n  A[Alpha] --> B[Beta]\n  B --> C[Gamma]\n"

    @Test func aRenderNotBackAfterASecondShowsThatItIsDrawing() async throws {
        let view = MermaidUIView()
        let window = host(view)
        defer { window.isHidden = true }
        let clock = TestDrawingClock()
        view.drawingTimer = clock.schedule
        var states: [MermaidState] = []
        view.onStateChange = { states.append($0) }
        let gate = hold(view)
        view.setSource(unique(goodA))
        // A second after the render was asked for: the timer, not fired yet.
        #expect(clock.scheduled == [1_000_000_000])
        #expect(await waitUntil { gate.held })
        #expect(!view.isDrawing)
        #expect(!view.state.isDrawing)
        #expect(view.drawingIndicatorText == nil)
        clock.fire()
        // The placeholder says so, the indicator shows "Drawing…", and VoiceOver hears it once.
        #expect(view.isDrawing)
        #expect(view.state.isDrawing, "\(view.state)")
        #expect(states.last?.isDrawing == true)
        #expect(view.drawingIndicatorText == "Drawing…")
        #expect(view.drawingAnnouncements == 1)
        if let frame = view.drawingIndicatorFrame { #expect(abs(frame.midX - view.bounds.midX) < 1) } else { Issue.record("no indicator") }
        gate.released = true
        #expect(await waitUntil { view.diagram != nil })
        #expect(!view.isDrawing)
        #expect(view.drawingIndicatorText == nil)
        #expect(view.drawingAnnouncements == 1)
        #expect(states.filter(\.isDrawing).count == 1)
    }

    @Test func aStreamKeepsItsLastGoodDiagramWithTheIndicatorWhileTheNextTextIsSlow() async throws {
        let view = MermaidUIView()
        let window = host(view)
        defer { window.isHidden = true }
        let clock = TestDrawingClock()
        view.drawingTimer = clock.schedule
        let base = unique(goodA)
        view.setSource(base, isComplete: false)
        #expect(await waitUntil { view.diagram != nil })
        let first = try #require(view.diagram)
        clock.fire()  // the first render is back: nothing happens
        #expect(!view.isDrawing)
        let gate = hold(view)
        view.setSource(base + "  C --> D[Delta]\n", isComplete: false)
        #expect(await waitUntil { gate.held })
        clock.fire()
        // The last good diagram stays, with the indicator over it as a pill at the top trailing corner.
        #expect(view.isDrawing)
        #expect(view.diagram === first)
        if case .ready = view.state {} else { Issue.record("not the last good diagram: \(view.state)") }
        #expect(view.drawingIndicatorText == "Drawing…")
        if let frame = view.drawingIndicatorFrame { #expect(frame.maxX > view.bounds.midX && frame.minY < 20) } else { Issue.record("no indicator") }
        gate.released = true
        #expect(await waitUntil { view.diagram !== first && !view.isDrawing })
        #expect(view.diagram?.elements.contains { $0.id == "node:D" } == true)
        #expect(view.drawingIndicatorText == nil)
    }

    @Test func aHostsPlaceholderIsToldInsteadOfTheIndicator() async throws {
        let view = MermaidUIView()
        let window = host(view)
        defer { window.isHidden = true }
        // As under a SwiftUI view with a placeholder of its own.
        view.showsDrawingIndicator = false
        let clock = TestDrawingClock()
        view.drawingTimer = clock.schedule
        let gate = hold(view)
        view.setSource(unique(goodA))
        #expect(await waitUntil { gate.held })
        clock.fire()
        #expect(view.state.isDrawing)
        #expect(view.drawingIndicatorText == nil)
        gate.released = true
        #expect(await waitUntil { view.diagram != nil })
        #expect(!view.state.isDrawing)
    }

    @Test func theStateSaysSoInItsDescription() {
        let drawing = MermaidState.placeholder(estimate: .zero, isDrawing: true)
        #expect(drawing.isDrawing)
        #expect(!MermaidState.placeholder(estimate: .zero).isDrawing)
        #expect(drawing != .placeholder(estimate: .zero))
        #expect(drawing.description.hasSuffix("isDrawing=true)"))
        #expect(MermaidConfiguration.strings.drawing == "Drawing…")
    }
}
#endif
