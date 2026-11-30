// SwiftUI's `.mermaidMaxHeight(_:)` (the view API design, section 3.4): a height the host states caps a
// MermaidView, and a taller diagram fits or pans inside, as in a MermaidUIView of that height. Without
// it the view keeps the diagram's height whatever SwiftUI proposes, because a frame's height and a
// stack's or a List row's share come in the same form, and taking a list row's stale share kept rows
// short; RowHeightTests and the demo's list and host UI tests check that default. Runs on the iOS
// Simulator.
#if canImport(UIKit)
import Foundation
import SwiftUI
import Testing
import UIKit
@_spi(Preview) import MerfolkCore
@_spi(Preview) @testable import MerfolkUIKit
@testable import MerfolkSwiftUI

@MainActor
struct MaxHeightTests {
    /// A flowchart of `n + 1` boxes in a column, new to the caches: about 90 points a box.
    func chain(_ n: Int, _ tag: String) -> String {
        "flowchart TD\n" + (0..<n).map { "  r\($0)[Box \($0)] --> r\($0 + 1)[Box \($0 + 1)]" }.joined(separator: "\n") + "\n%% \(tag) \(UUID().uuidString)"
    }

    /// Frames SwiftUI laid views out at, in the window, by name.
    final class Frames {
        var byName: [String: CGRect] = [:]
    }

    /// A band `height` points tall that records where it was laid out.
    func band(_ name: String, _ color: Color, _ frames: Frames, height: CGFloat = 40) -> some View {
        color.frame(height: height).background(
            // Called again whenever the band's frame changes.
            GeometryReader { proxy in
                let _ = frames.byName[name] = proxy.frame(in: .global)
                Color.clear
            }
        )
    }

    /// `root` in a phone-sized window, laid out once its Mermaid view has its diagram.
    func show(_ root: some View) async throws -> (window: UIWindow, controller: UIViewController, view: MermaidUIView) {
        let controller = UIHostingController(rootView: root)
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        window.rootViewController = controller
        window.isHidden = false
        controller.view.layoutIfNeeded()
        let view = try #require(mermaidView(in: controller.view))
        #expect(await waitUntil { view.diagram != nil })
        await settle(controller)
        return (window, controller, view)
    }

    /// The diagram's height reaches SwiftUI on the next turn of the run loop.
    func settle(_ controller: UIViewController) async {
        for _ in 0..<3 {
            try? await Task.sleep(nanoseconds: 50_000_000)
            controller.view.layoutIfNeeded()
        }
    }

    /// The view's height when nothing caps it: its diagram's at its width.
    func desired(_ view: MermaidUIView) -> CGFloat {
        view.sizeThatFits(CGSize(width: view.bounds.width, height: .infinity)).height
    }

    /// The diagram is drawn inside the view's own scroll view, which clips to the view and can pan the
    /// diagram up and down.
    func pansInside(_ view: MermaidUIView, _ label: String) throws {
        #expect(view.scrollView.frame == view.bounds && view.scrollView.clipsToBounds, "\(label): the diagram is not clipped to the view")
        let scroll = try #require(view.scrollView as? DiagramScrollView)
        #expect(scroll.contentSize.height > scroll.bounds.height + 1, "\(label): nothing to pan: \(scroll.contentSize) in \(scroll.bounds.size)")
        #expect(scroll.takesDrag(CGPoint(x: 0, y: -40)), "\(label): a drag up does not pan the diagram")
        #expect(!scroll.takesDrag(CGPoint(x: 0, y: 40)), "\(label): at the top, a drag down is the enclosing view's")
    }

    @Test func theCapIsTheLeastOfTheDiagramsHeightAndTheStatedOne() {
        #expect(MermaidSizing.height(desired: 500, maxHeight: nil) == 500)
        #expect(MermaidSizing.height(desired: 500, maxHeight: 200) == 200)
        #expect(MermaidSizing.height(desired: 500, maxHeight: 500) == 500)
        #expect(MermaidSizing.height(desired: 500, maxHeight: 800) == 500)
        #expect(MermaidSizing.height(desired: 500, maxHeight: .infinity) == 500)
        #expect(MermaidSizing.height(desired: 500, maxHeight: 0) == 0)
        #expect(MermaidSizing.height(desired: 500, maxHeight: -10) == 0)
        #expect(MermaidSizing.height(desired: 500, maxHeight: .nan) == 500)
    }

    /// A diagram about 800 points tall capped at 200, between two 40 point bands, in a `VStack` with a
    /// `Spacer` and in a `ScrollView`: the view is 200 points tall, right below the first band and above
    /// the second, and the diagram pans up and down inside it.
    @Test(arguments: ["stack", "scroll"])
    func aCapOf200Is200TallAndATallDiagramPansInside(_ container: String) async throws {
        let frames = Frames()
        let column = VStack(spacing: 0) {
            band("above", .red, frames)
            MermaidView(chain(8, "capped \(container)")).mermaidMaxHeight(200)
            band("below", .blue, frames)
        }
        let root: AnyView = container == "scroll" ? AnyView(ScrollView { column }) : AnyView(VStack(spacing: 0) { column; Spacer() })
        let (window, _, view) = try await show(root)
        let frame = view.convert(view.bounds, to: nil)
        let above = try #require(frames.byName["above"])
        let below = try #require(frames.byName["below"])
        #expect(desired(view) > 600, "a diagram taller than the cap: \(desired(view))")
        #expect(abs(frame.height - 200) <= 0.5, "\(container): the view is \(frame.height) tall")
        #expect(abs(frame.minY - above.maxY) <= 0.5 && abs(frame.maxY - below.minY) <= 0.5, "\(container): the view \(frame) is not between \(above) and \(below)")
        try pansInside(view, container)
        window.isHidden = true
    }

    /// A diagram shorter than the cap keeps its own height.
    @Test(arguments: ["stack", "scroll"])
    func aShorterDiagramKeepsItsOwnHeight(_ container: String) async throws {
        let diagram = MermaidView(chain(1, "short \(container)")).mermaidMaxHeight(400)
        let root: AnyView = container == "scroll" ? AnyView(ScrollView { diagram }) : AnyView(VStack(spacing: 0) { diagram; Spacer() })
        let (window, _, view) = try await show(root)
        let height = desired(view)
        #expect(height > 50 && height < 300, "a diagram shorter than the cap: \(height)")
        #expect(abs(view.bounds.height - height) <= 0.5, "\(container): the view is \(view.bounds.height) tall, its diagram \(height)")
        let scroll = try #require(view.scrollView as? DiagramScrollView)
        #expect(!scroll.canScrollVertically, "\(container): nothing to pan up and down")
        window.isHidden = true
    }

    /// `.mermaidMaxHeight(nil)` removes the cap: on its own, and inside a cap of 200.
    @Test(arguments: [false, true])
    func nilRemovesTheCap(_ insideACap: Bool) async throws {
        let diagram = MermaidView(chain(8, "nil \(insideACap)")).mermaidMaxHeight(nil)
        let root: AnyView = insideACap ? AnyView(VStack(spacing: 0) { diagram; Spacer() }.mermaidMaxHeight(200)) : AnyView(VStack(spacing: 0) { diagram; Spacer() })
        let (window, _, view) = try await show(root)
        let height = desired(view)
        #expect(height > 600)
        #expect(abs(view.bounds.height - height) <= 0.5, "the view is \(view.bounds.height) tall, its diagram \(height)")
        window.isHidden = true
    }

    /// The cap nearest the view wins, larger or smaller than the one around it.
    @Test(arguments: [(inner: 300, outer: 200), (inner: 200, outer: 300)])
    func anInnerCapOverridesAnOuterOne(_ caps: (inner: CGFloat, outer: CGFloat)) async throws {
        let root = VStack(spacing: 0) {
            MermaidView(chain(8, "inner \(caps.inner) outer \(caps.outer)")).mermaidMaxHeight(caps.inner)
            Spacer()
        }
        .mermaidMaxHeight(caps.outer)
        let (window, _, view) = try await show(root)
        #expect(desired(view) > 600)
        #expect(abs(view.bounds.height - caps.inner) <= 0.5, "inner \(caps.inner), outer \(caps.outer): the view is \(view.bounds.height) tall")
        try pansInside(view, "inner \(caps.inner)")
        window.isHidden = true
    }

    /// A cap set, changed and removed after the diagram is on screen resizes the view each time.
    @Test func aCapChangedLaterResizesTheView() async throws {
        final class Cap: ObservableObject { @Published var height: CGFloat? = 200 }
        struct Root: View {
            @ObservedObject var cap: Cap
            let source: String
            var body: some View {
                VStack(spacing: 0) {
                    MermaidView(source).mermaidMaxHeight(cap.height)
                    Spacer()
                }
            }
        }
        let cap = Cap()
        let (window, controller, view) = try await show(Root(cap: cap, source: chain(8, "changed")))
        let height = desired(view)
        #expect(abs(view.bounds.height - 200) <= 0.5, "capped: \(view.bounds.height)")
        cap.height = 300
        await settle(controller)
        #expect(abs(view.bounds.height - 300) <= 0.5, "a new cap: \(view.bounds.height)")
        cap.height = nil
        await settle(controller)
        #expect(abs(view.bounds.height - height) <= 0.5, "no cap: \(view.bounds.height), its diagram \(height)")
        window.isHidden = true
    }

    /// The placeholder is given the height the view reserves: the estimate, capped.
    @Test func thePlaceholderIsGivenTheCappedHeight() async throws {
        final class Seen {
            var given: [Double] = []
            var released = false
        }
        let seen = Seen()
        let root = VStack(spacing: 0) {
            MermaidView(chain(8, "placeholder")) { estimated in
                let _ = seen.given.append(estimated)
                Color.gray
            } error: { _ in
                EmptyView()
            }
            .mermaidMaxHeight(200)
            Spacer()
        }
        let controller = UIHostingController(rootView: root)
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        window.rootViewController = controller
        window.isHidden = false
        controller.view.layoutIfNeeded()
        let view = try #require(mermaidView(in: controller.view))
        // The render held once laid out, before it shows the diagram: the placeholder, with the
        // estimate, shows for as long as the test looks. Set before the render can hop back.
        view.renderHeldAtHop = { hop in
            guard hop == .layout else { return }
            while !seen.released { try? await Task.sleep(nanoseconds: 10_000_000) }
        }
        defer { seen.released = true }
        // The parse's estimate, not the empty one the view starts with (it waits behind the other tests').
        #expect(await waitUntil { (view.state.estimatedHeight() ?? 0) > 0 && seen.given.contains { $0 > 0 } })
        await settle(controller)
        let estimate = try #require(view.state.estimatedHeight(width: Double(view.bounds.width)))
        #expect(estimate > 200, "an estimate taller than the cap: \(estimate)")
        #expect(abs(view.bounds.height - 200) <= 0.5, "the placeholder's view is \(view.bounds.height) tall")
        #expect(seen.given.allSatisfy { $0 <= 200 }, "the placeholder was given \(seen.given)")
        #expect(view.diagram == nil)
        seen.released = true
        #expect(await waitUntil { view.diagram != nil })
        window.isHidden = true
    }

    /// The contain fit fills a finite proposed height, but only up to the cap, and with no proposed
    /// height (a `ScrollView`) it is capped as the other fits are; either way the diagram fits whole.
    @Test(arguments: ["frame", "scroll"])
    func theContainFitFillsOnlyUpToTheCap(_ container: String) async throws {
        let diagram = MermaidView(chain(8, "contain \(container)")).mermaidZoom(.viewer)
        let root: AnyView =
            container == "scroll"
            ? AnyView(ScrollView { diagram.mermaidMaxHeight(200) })
            : AnyView(VStack(spacing: 0) { diagram.frame(height: 600).mermaidMaxHeight(200); Spacer() })
        let (window, _, view) = try await show(root)
        #expect(abs(view.bounds.height - 200) <= 0.5, "\(container): the view is \(view.bounds.height) tall")
        let scroll = try #require(view.scrollView as? DiagramScrollView)
        #expect(!scroll.canScrollVertically && !scroll.canScrollHorizontally, "\(container): not whole: \(scroll.contentSize) in \(scroll.bounds.size)")
        window.isHidden = true
    }

    /// Without the cap, a frame's height does not cap the view (the default, which List rows need): the
    /// view keeps its diagram's height, centred in the frame.
    @Test func aPlainFrameLeavesTheViewAtItsDiagramsHeight() async throws {
        let root = VStack(spacing: 0) {
            MermaidView(chain(8, "frame")).frame(height: 200)
            Spacer()
        }
        let (window, _, view) = try await show(root)
        let height = desired(view)
        #expect(height > 600)
        #expect(abs(view.bounds.height - height) <= 0.5, "the view is \(view.bounds.height) tall, its diagram \(height)")
        window.isHidden = true
    }

    /// `List` rows with a cap: a tall diagram's row is the cap, a short one's its diagram's.
    @Test func listRowsTakeTheCap() async throws {
        let tag = UUID().uuidString.prefix(8)
        let rows = [(0, chain(8, "list tall \(tag)")), (1, chain(1, "list short \(tag)"))]
        let root = List(rows, id: \.0) { MermaidView($0.1) }.listStyle(.plain).mermaidMaxHeight(200)
        let controller = UIHostingController(rootView: root)
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        window.rootViewController = controller
        window.isHidden = false
        controller.view.layoutIfNeeded()
        var views: [MermaidUIView] = []
        #expect(await waitUntil {
            controller.view.layoutIfNeeded()
            views = mermaidViews(in: controller.view)
            return views.count == 2 && views.allSatisfy { $0.diagram != nil }
        })
        await settle(controller)
        let byHeight = mermaidViews(in: controller.view).sorted { desired($0) > desired($1) }
        let tall = try #require(byHeight.first)
        let short = try #require(byHeight.last)
        #expect(desired(tall) > 600 && desired(short) < 200)
        #expect(abs(tall.bounds.height - 200) <= 0.5, "the tall row's view is \(tall.bounds.height) tall")
        #expect(abs(short.bounds.height - desired(short)) <= 0.5, "the short row's view is \(short.bounds.height) tall, its diagram \(desired(short))")
        try pansInside(tall, "list")
        window.isHidden = true
    }

    func waitUntil(_ seconds: Double = TestSupport.patience, _ condition: () -> Bool) async -> Bool {
        let deadline = Date().addingTimeInterval(seconds)
        while !condition() {
            if Date() > deadline { return false }
            try? await Task.sleep(nanoseconds: 10_000_000)
        }
        return true
    }

    func mermaidView(in view: UIView) -> MermaidUIView? {
        mermaidViews(in: view).first
    }

    func mermaidViews(in view: UIView) -> [MermaidUIView] {
        var found: [MermaidUIView] = []
        var stack = [view]
        while let next = stack.popLast() {
            if let view = next as? MermaidUIView { found.append(view) } else { stack.append(contentsOf: next.subviews) }
        }
        return found
    }
}
#endif
