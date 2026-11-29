// List rows as tall as their diagrams. A diagram that arrives while its row's cell is hidden (a cell a
// list prefetched, or keeps for a row the rows above pushed off screen) sizes the cell again once it
// shows: a SwiftUI List laid such a row's content out at the diagram's size but kept the cell's old
// height, so the diagram was drawn over the next row (CI, 2026-11-28). SwiftUI's own part of that is
// seen only with real touches on a slow machine: the demo's UI test
// `testListRowsAreAsTallAsTheirDiagramsOnASlowMachine` shows it; these tests check the view's part
// with a cell hidden by hand. Runs on the iOS Simulator.
#if canImport(UIKit)
import Foundation
import SwiftUI
import Testing
import UIKit
@_spi(Preview) import MerfolkCore
@_spi(Preview) @testable import MerfolkUIKit
@testable import MerfolkSwiftUI

@MainActor
struct RowHeightTests {
    /// A cell that counts the times it is asked for its size again.
    final class CountingCell: UICollectionViewCell {
        private(set) var invalidations = 0

        override func invalidateIntrinsicContentSize() {
            invalidations += 1
            super.invalidateIntrinsicContentSize()
        }
    }

    func waitUntil(_ seconds: Double = TestSupport.patience, _ condition: () -> Bool) async -> Bool {
        let deadline = Date().addingTimeInterval(seconds)
        while !condition() {
            if Date() > deadline { return false }
            try? await Task.sleep(nanoseconds: 10_000_000)
        }
        return true
    }

    /// A flowchart of `n + 1` boxes in a column: small (the scene cache is shared with the other suites'
    /// tests, which read their own diagrams back from it), and taller the more boxes.
    func chain(_ n: Int) -> String {
        "flowchart TD\n" + (0..<n).map { "  r\($0)[Box \($0)] --> r\($0 + 1)[Box \($0 + 1)]" }.joined(separator: "\n")
    }

    func spin(_ ms: UInt64) async { try? await Task.sleep(nanoseconds: ms * 1_000_000) }

    /// A window holding a scroll view holding a cell holding a Mermaid view.
    func cellInScrollView() -> (window: UIWindow, scroll: UIScrollView, cell: CountingCell, view: MermaidUIView) {
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        let scroll = UIScrollView(frame: window.bounds)
        scroll.contentSize = CGSize(width: 390, height: 3000)
        let cell = CountingCell(frame: CGRect(x: 0, y: 0, width: 390, height: 60))
        let view = MermaidUIView(frame: CGRect(x: 16, y: 0, width: 358, height: 60))
        cell.contentView.addSubview(view)
        scroll.addSubview(cell)
        window.addSubview(scroll)
        window.isHidden = false
        return (window, scroll, cell, view)
    }

    @Test func aDiagramThatArrivesInAHiddenCellSizesTheCellAgainWhenItShows() async throws {
        let (window, _, cell, view) = cellInScrollView()
        // As a list keeps a prefetched row, or one pushed off screen: in the window, hidden.
        cell.isHidden = true
        view.setSource(chain(4) + "\n%% hidden cell \(UUID().uuidString)")
        #expect(await waitUntil { view.diagram != nil })
        await spin(50)
        #expect(cell.invalidations == 0, "nothing to size while it is hidden")
        cell.isHidden = false
        view.setNeedsLayout()
        view.layoutIfNeeded()
        #expect(await waitUntil(5) { cell.invalidations > 0 }, "shown: the cell is sized again")
        #expect(view.cellResizes == 1)
        // Once per change.
        view.setNeedsLayout()
        view.layoutIfNeeded()
        await spin(50)
        #expect(view.cellResizes == 1)
        window.isHidden = true
    }

    @Test func scrollingAHiddenRowIntoViewSizesItsCellAgain() async throws {
        let (window, scroll, cell, view) = cellInScrollView()
        cell.isHidden = true
        view.setSource(chain(3) + "\n%% scrolled cell \(UUID().uuidString)")
        #expect(await waitUntil { view.diagram != nil })
        await spin(50)
        // The list shows the cell and scrolls; nothing lays the view out.
        cell.isHidden = false
        scroll.contentOffset = CGPoint(x: 0, y: 10)
        #expect(await waitUntil(5) { cell.invalidations > 0 })
        #expect(view.cellResizes == 1)
        window.isHidden = true
    }

    @Test func aDiagramThatArrivesOnScreenLeavesTheCellToItsHost() async throws {
        let (window, scroll, cell, view) = cellInScrollView()
        view.setSource(chain(2) + "\n%% shown cell \(UUID().uuidString)")
        #expect(await waitUntil { view.diagram != nil })
        view.setNeedsLayout()
        view.layoutIfNeeded()
        scroll.contentOffset = CGPoint(x: 0, y: 10)
        await spin(100)
        #expect(view.cellResizes == 0)
        #expect(cell.invalidations == 0)
        window.isHidden = true
    }

    @Test func aSwiftUIViewWhoseDiagramArrivesWhileItsCellIsHiddenSizesTheCellAgain() async throws {
        let source = chain(5) + "\n%% swiftui hidden \(UUID().uuidString)"
        var states: [MermaidState] = []
        let controller = UIHostingController(rootView: MermaidView(source).onMermaidStateChange { states.append($0) }.frame(width: 358))
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        let scroll = UIScrollView(frame: window.bounds)
        scroll.contentSize = CGSize(width: 390, height: 3000)
        let cell = CountingCell(frame: window.bounds)
        controller.view.frame = cell.contentView.bounds
        cell.contentView.addSubview(controller.view)
        scroll.addSubview(cell)
        window.addSubview(scroll)
        // Every lane of the render pool held until the cell is hidden: the diagram, and SwiftUI's state
        // for it, arrive while it is.
        let gate = DispatchSemaphore(value: 0)
        for _ in 0..<RenderQueue.laneCount { RenderQueue.pool.async { gate.wait() } }
        window.isHidden = false
        controller.view.layoutIfNeeded()
        let view = try #require(findMermaidView(in: controller.view))
        cell.isHidden = true
        for _ in 0..<RenderQueue.laneCount { gate.signal() }
        #expect(await waitUntil { states.contains { $0.diagram != nil } })
        await spin(50)
        #expect(cell.invalidations == 0)
        // The list shows the row as it scrolls it into view.
        cell.isHidden = false
        scroll.contentOffset = CGPoint(x: 0, y: 10)
        #expect(await waitUntil(5) { cell.invalidations > 0 }, "shown: the cell is sized again")
        #expect(view.cellResizes == 1)
        window.isHidden = true
    }

    /// Rows in a `LazyVStack` and in a `List` end at their diagrams' height, scrolled down row by row:
    /// no diagram reaches into the next row.
    @Test(arguments: ["lazy", "list"])
    func swiftUIRowsEndAtTheirDiagramsHeight(_ container: String) async throws {
        let tag = UUID().uuidString.prefix(8)
        let rows = (0..<6).map { i in (i, chain(i + 1) + "\n%% \(container) \(tag) row \(i)") }
        func row(_ item: (Int, String)) -> some View {
            VStack(alignment: .leading, spacing: 4) {
                Text("Row \(item.0)")
                MermaidView(item.1).frame(maxWidth: .infinity)
            }
        }
        let root: AnyView =
            container == "lazy"
            ? AnyView(ScrollView { LazyVStack(alignment: .leading, spacing: 8) { ForEach(rows, id: \.0) { row($0) } }.padding(.horizontal, 16) })
            : AnyView(List(rows, id: \.0) { row($0) }.listStyle(.plain))
        let controller = UIHostingController(rootView: root.mermaidOptions(MermaidOptions(adaptation: .asAuthored)))
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        window.rootViewController = controller
        window.isHidden = false
        controller.view.layoutIfNeeded()
        let scroll = try #require(findScrollView(in: controller.view))
        func shown() -> [MermaidUIView] {
            controller.view.layoutIfNeeded()
            return findMermaidViews(in: scroll).filter { isOnScreen($0, in: window) }
        }
        /// On-screen views not at their rest height, or reaching past the top of the view below them.
        func wrong(_ views: [MermaidUIView]) -> [String] {
            let frames = views.map { ($0, $0.convert($0.bounds, to: scroll)) }.sorted { $0.1.minY < $1.1.minY }
            var out: [String] = []
            for (i, (v, f)) in frames.enumerated() {
                let rest = v.sizeThatFits(CGSize(width: v.bounds.width, height: .infinity)).height
                if v.diagram == nil || abs(v.bounds.height - rest) > 1 { out.append("\(v.source.suffix(6)): \(v.bounds.height) vs \(rest)") }
                if i + 1 < frames.count, f.maxY > frames[i + 1].1.minY + 1 { out.append("\(v.source.suffix(6)) overlaps the next row") }
            }
            return out
        }
        var problems: [String] = []
        for step in 0..<6 {
            let end = max(0, scroll.contentSize.height - scroll.bounds.height)
            scroll.setContentOffset(CGPoint(x: 0, y: min(end, CGFloat(step) * 300)), animated: false)
            // Polled gently: a list's layout is the main thread's, which the other suites' views share.
            var settled = false
            let deadline = Date().addingTimeInterval(TestSupport.patience)
            while !settled && Date() < deadline {
                await spin(50)
                let views = shown()
                settled = !views.isEmpty && wrong(views).isEmpty
            }
            if !settled { problems.append("offset \(step * 300): \(wrong(shown()))") }
        }
        #expect(problems.isEmpty, "\(problems)")
        window.isHidden = true
    }

    func isOnScreen(_ view: UIView, in window: UIWindow) -> Bool {
        var next: UIView? = view
        while let v = next {
            if v.isHidden || v.alpha == 0 { return false }
            next = v.superview
        }
        return view.convert(view.bounds, to: window).intersects(window.bounds)
    }

    func findScrollView(in view: UIView) -> UIScrollView? {
        var queue = [view]
        while !queue.isEmpty {
            let next = queue.removeFirst()
            if let scroll = next as? UIScrollView, !(next is DiagramScrollView) { return scroll }
            queue.append(contentsOf: next.subviews)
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

    func findMermaidView(in view: UIView) -> MermaidUIView? { findMermaidViews(in: view).first }
}
#endif
