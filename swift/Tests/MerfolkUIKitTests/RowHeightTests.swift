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

    /// `count` chat messages' diagrams, each new to the caches: flowcharts, sequence diagrams, pie charts,
    /// class and state diagrams of a few statements each, in turn (as Android's `RowHeightTest.history`).
    func history(_ count: Int) -> [String] {
        let tag = UUID().uuidString
        return (0..<count).map { i in
            let id = "%% \(tag) \(i)\n"
            switch i % 5 {
            case 0: return chain(1 + i % 4) + "\n" + id
            case 1: return "sequenceDiagram\n  Alice->>Bob: Hello \(i)\n  Bob-->>Alice: Hi\n  Alice->>Bob: Bye\n" + id
            case 2: return "pie title Pets \(i)\n  \"Dogs\" : 386\n  \"Cats\" : 85\n  \"Rats\" : 15\n" + id
            case 3: return "classDiagram\n  Animal <|-- Duck\n  Animal : +int age\n  Duck : +swim()\n" + id
            default: return "stateDiagram-v2\n  [*] --> Still\n  Still --> Moving\n  Moving --> [*]\n" + id
            }
        }
    }

    /// A self-sizing list cell with a Mermaid view pinned to its content view.
    final class DiagramCell: UICollectionViewCell {
        let diagram = MermaidUIView()

        override init(frame: CGRect) {
            super.init(frame: frame)
            diagram.translatesAutoresizingMaskIntoConstraints = false
            contentView.addSubview(diagram)
            NSLayoutConstraint.activate([
                diagram.leadingAnchor.constraint(equalTo: contentView.leadingAnchor),
                diagram.trailingAnchor.constraint(equalTo: contentView.trailingAnchor),
                diagram.topAnchor.constraint(equalTo: contentView.topAnchor),
                diagram.bottomAnchor.constraint(equalTo: contentView.bottomAnchor),
            ])
        }

        required init?(coder: NSCoder) { nil }
    }

    /// The rows of a collection view list, counting the cells it asks for.
    final class Rows: NSObject, UICollectionViewDataSource {
        let sources: [String]
        private(set) var asked: Set<Int> = []
        private(set) var views: [MermaidUIView] = []

        init(_ sources: [String]) { self.sources = sources }

        func collectionView(_ collectionView: UICollectionView, numberOfItemsInSection section: Int) -> Int { sources.count }

        func collectionView(_ collectionView: UICollectionView, cellForItemAt indexPath: IndexPath) -> UICollectionViewCell {
            let dequeued = collectionView.dequeueReusableCell(withReuseIdentifier: "diagram", for: indexPath)
            guard let cell = dequeued as? DiagramCell else { return dequeued }
            asked.insert(indexPath.item)
            if !views.contains(where: { $0 === cell.diagram }) { views.append(cell.diagram) }
            cell.diagram.setSource(sources[indexPath.item], contentID: indexPath.item)
            return cell
        }
    }

    /// A chat opened on 50 messages with diagrams, none seen before: the first layout is done before any
    /// parse is, so the rows have only their placeholders' heights. With 0-tall placeholders a
    /// self-sizing list asked for every cell (the API review by use case, section 1.3); with the height
    /// guessed from the text, only for the cells that fit.
    @Test func aFreshHistoryAsksACollectionViewForOnlyTheCellsThatFitOnItsFirstFrame() async throws {
        let rows = Rows(history(50))
        let layout = UICollectionViewCompositionalLayout.list(using: UICollectionLayoutListConfiguration(appearance: .plain))
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        let list = UICollectionView(frame: window.bounds, collectionViewLayout: layout)
        list.register(DiagramCell.self, forCellWithReuseIdentifier: "diagram")
        list.dataSource = rows
        window.addSubview(list)
        window.isHidden = false
        // The first frame, on this turn of the main queue: no render has come back.
        list.layoutIfNeeded()
        let asked = rows.asked.count
        let started = rows.views.reduce(0) { $0 + $1.renderCount }
        let heights = list.visibleCells.sorted { $0.frame.minY < $1.frame.minY }.map { Int($0.frame.height) }
        print("UICollectionView, first frame of 50 messages: \(asked) cells asked for, \(started) renders started, heights \(heights)")
        #expect(heights.allSatisfy { $0 > 1 }, "every row has a height on the first frame: \(heights)")
        #expect(asked <= 10, "only the cells that fit: \(asked)")
        window.isHidden = true
    }

    /// The same in a SwiftUI `List` of `MermaidView`s: the rows it makes on its first frame.
    @Test func aFreshHistoryMakesOnlyTheSwiftUIListRowsThatFitOnItsFirstFrame() async throws {
        let sources = history(50)
        let controller = UIHostingController(rootView: List(0..<50, id: \.self) { MermaidView(sources[$0], contentID: $0) }.listStyle(.plain))
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        window.rootViewController = controller
        window.isHidden = false
        controller.view.layoutIfNeeded()
        let views = findMermaidViews(in: controller.view)
        let heights = views.map { Int($0.bounds.height) }.sorted()
        print("SwiftUI List, first frame of 50 messages: \(views.count) rows made, heights \(heights)")
        #expect(views.count <= 10, "only the rows that fit: \(views.count)")
        window.isHidden = true
    }

    /// docs/ios.md's table cell (the demo's `DiagramCell`): a `MermaidUIView` pinned to the content
    /// view's margins, its bottom at most the bottom margin.
    final class RecipeCell: UITableViewCell {
        let diagram = MermaidUIView()

        override init(style: UITableViewCell.CellStyle, reuseIdentifier: String?) {
            super.init(style: style, reuseIdentifier: reuseIdentifier)
            diagram.translatesAutoresizingMaskIntoConstraints = false
            contentView.addSubview(diagram)
            NSLayoutConstraint.activate([
                diagram.leadingAnchor.constraint(equalTo: contentView.layoutMarginsGuide.leadingAnchor),
                diagram.trailingAnchor.constraint(equalTo: contentView.layoutMarginsGuide.trailingAnchor),
                diagram.topAnchor.constraint(equalTo: contentView.layoutMarginsGuide.topAnchor),
                diagram.bottomAnchor.constraint(lessThanOrEqualTo: contentView.layoutMarginsGuide.bottomAnchor),
            ])
        }

        required init?(coder: NSCoder) { nil }
    }

    final class RecipeRows: NSObject, UITableViewDataSource {
        let diagrams: [MermaidDiagram]

        init(_ diagrams: [MermaidDiagram]) { self.diagrams = diagrams }

        func tableView(_ tableView: UITableView, numberOfRowsInSection section: Int) -> Int { diagrams.count }

        func tableView(_ tableView: UITableView, cellForRowAt indexPath: IndexPath) -> UITableViewCell {
            let cell = tableView.dequeueReusableCell(withIdentifier: "diagram", for: indexPath)
            MainActor.assumeIsolated { (cell as? RecipeCell)?.diagram.setDiagram(diagrams[indexPath.row], contentID: indexPath.row) }
            return cell
        }
    }

    /// The table recipe's rows are as tall as their diagrams, to within a pixel, on a 2x screen (an
    /// iPad's) and a 3x one: the window's display scale is overridden, so this runs on any simulator. A
    /// plain table's self-sizing row also holds its separator (1 point on iOS 26.2) below the height the
    /// content asks for, and its content view spans the whole row, so a diagram pinned to the bottom
    /// margin grew by that point: the wide sample's view was 178 points tall around its diagram's
    /// 176.8 at 2x (177.7 at 3x, which the demo's 1-point check let through). Its bottom is now at most
    /// the margin's, and the separator's point stays below it.
    @Test(arguments: [2.0, 3.0])
    func theTableRecipesRowsAreAsTallAsTheirDiagrams(_ displayScale: CGFloat) async throws {
        var diagrams: [MermaidDiagram] = []
        for source in [ZoomViewTests.wide, chain(4)] {
            let (view, window) = try await ZoomViewTests().ready(source)
            diagrams.append(try #require(view.diagram))
            window.isHidden = true
        }
        let rows = RecipeRows(diagrams + diagrams)
        let table = UITableView(frame: CGRect(x: 0, y: 0, width: 390, height: 844), style: .plain)
        table.rowHeight = UITableView.automaticDimension
        table.estimatedRowHeight = 200
        table.selfSizingInvalidation = .enabledIncludingConstraints
        table.register(RecipeCell.self, forCellReuseIdentifier: "diagram")
        table.dataSource = rows
        let window = UIWindow(frame: table.frame)
        defer { window.isHidden = true }
        window.traitOverrides.displayScale = displayScale
        let root = UIViewController()
        window.rootViewController = root
        root.view.addSubview(table)
        window.isHidden = false
        window.layoutIfNeeded()
        table.layoutIfNeeded()
        let pixel = 1 / displayScale
        var checked = 0
        for case let cell as RecipeCell in table.visibleCells {
            let view = cell.diagram
            #expect(cell.traitCollection.displayScale == displayScale)
            let drawn = view.intrinsicContentSize.height
            #expect(abs(view.bounds.height - drawn) <= pixel + 0.001, "\(displayScale)x: the view is \(view.bounds.height) tall, its diagram \(drawn)")
            // Within its cell, below the top margin.
            let frame = view.convert(view.bounds, to: cell.contentView)
            #expect(abs(frame.minY - cell.contentView.layoutMargins.top) <= pixel + 0.001)
            #expect(frame.maxY <= cell.contentView.bounds.height - cell.contentView.layoutMargins.bottom + 0.001)
            checked += 1
        }
        #expect(checked >= 3, "rows checked: \(checked)")
    }

    /// What the first frame of a row costs the main thread for its placeholder's height, as Android's
    /// `TextEstimateDeviceTest`: the best of five runs of 200 calls, after a warm-up, printed. The guess
    /// reads at most 8,192 code units whatever the source. The time is the main thread's CPU time, as the
    /// core's worst-case tests time theirs, so the suites running beside it do not count; the bound, 2 ms
    /// a call on an M5 Pro (where the debug build takes 0.6 to 1.2 ms), is scaled by how much slower the
    /// machine runs the core's calibration workload, timed here beside the guess and again after it if the
    /// guess is over: GitHub's macOS runners took 2.6 ms of wall time a call, and coverage instrumentation
    /// slows both alike. A scan that grew with the source would show on any machine: the longest source is
    /// six times the scan, and must cost under twice what one at the scan's limit does.
    @Test func theGuessFromTheTextIsCheapOnTheMainThread() {
        func lines(_ header: String, _ line: String, _ units: Int) -> String {
            var s = header
            var i = 0
            while s.utf16.count < units {
                s += line.replacingOccurrences(of: "#", with: "\(i)")
                i += 1
            }
            return s
        }
        let cases = [
            ("a chat-sized flowchart (12 statements)", lines("flowchart TD\n", "  n#[Step #] --> n#b[Next #]\n", 360)),
            ("a sequence diagram at the scan's limit (8,192 units)", lines("sequenceDiagram\n", "  Alice->>Bob: message number #\n", 8_192)),
            ("the core's longest source (50,000 units)", lines("sequenceDiagram\n", "  Alice->>Bob: message number #\n", 50_000)),
            ("the same, not ASCII (50,000 units)", lines("sequenceDiagram\n", "  Алиса->>Боб: сообщение номер #\n", 50_000)),
        ]
        let boundM5Pro = 2_000.0
        var bound = boundM5Pro * CpuTime.machineFactor()
        let times = cases.map { name, source in
            let best = CpuTime.bestMicroseconds(warmUps: 1, runs: 5) {
                for _ in 0..<200 { _ = EstimatedSize.ofText(source) }
            } / 200
            print("TextEstimate: \(name): \(String(format: "%.1f", best)) µs a call (\(EstimatedSize.ofText(source)))")
            return best
        }
        let worst = times.max() ?? 0
        if worst >= bound { bound = max(bound, boundM5Pro * CpuTime.machineFactor()) }
        #expect(
            worst < bound,
            "the guess takes at most 2 ms a call on an M5 Pro's main thread, \(Int(bound)) µs on this machine (worst \(Int(worst)) µs)"
        )
        // On any machine: the longest source costs about what one at the scan's limit does, not six times.
        #expect(times[2] < 2 * times[1], "50,000 units cost \(Int(times[2])) µs, 8,192 units \(Int(times[1])) µs")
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
