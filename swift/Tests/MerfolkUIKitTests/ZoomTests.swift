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

    /// A 100 x 50 diagram in `bounds` with the contain fit.
    func contained(_ bounds: CGSize = CGSize(width: 390, height: 844), maximumZoom: CGFloat = 4) -> MermaidZoomLevels {
        MermaidZoomLevels(width: 100, height: 50, in: bounds, fit: .contain, minimumTextSize: 11, fontSize: 14, maximumZoom: maximumZoom)
    }

    @Test func containRestsASmallDiagramAtTwiceItsSizeCappedByTheMaximum() {
        let lv = contained()
        #expect(lv.fit == 1)
        #expect(lv.contain == 2, "390 / 100 and 844 / 50 are past the 2x cap")
        #expect(lv.rest == 2)
        #expect(lv.minimum == 1)
        #expect(lv.maximum == 4)
        // The width limits it below the cap.
        #expect(contained(CGSize(width: 150, height: 844)).rest == 1.5)
        // So does a smaller maximum, which is then also the most a pinch reaches.
        #expect(contained(maximumZoom: 1.5).rest == 1.5)
        #expect(contained(maximumZoom: 1.5).maximum == 1.5)
        // Never below the fit: a maximum under 1 leaves it at its natural size.
        #expect(contained(maximumZoom: 0.5).rest == 1)
        // The other fits leave it at its natural size.
        let readable = MermaidZoomLevels(width: 100, height: 50, in: CGSize(width: 390, height: 844), fit: .readable, minimumTextSize: 11, fontSize: 14, maximumZoom: 4)
        #expect(readable.rest == 1)
    }

    @Test func containRestsALargeDiagramAtTheFit() {
        let lv = MermaidZoomLevels(
            width: 1000, height: 200, in: CGSize(width: 390, height: 844), fit: .contain, minimumTextSize: 11, fontSize: 14, maximumZoom: 4
        )
        #expect(close(lv.fit, 0.39))
        #expect(close(lv.contain, 0.39))
        #expect(close(lv.rest, 0.39), "the whole diagram, not the readable floor")
        // Too tall for the box: the height limits it.
        let tall = MermaidZoomLevels(width: 100, height: 1000, in: CGSize(width: 390, height: 844), fit: .contain, minimumTextSize: 11, fontSize: 14, maximumZoom: 4)
        #expect(close(tall.rest, 0.844))
    }

    @Test func containIsNotLimitedByAnUnboundedAxis() {
        let tall = CGSize(width: 390, height: CGFloat.infinity)
        #expect(MermaidZoomLevels.containScale(width: 100, height: 50, in: tall, maximumZoom: 4) == 2)
        #expect(MermaidZoomLevels.containScale(width: 100, height: 50, in: CGSize(width: CGFloat.infinity, height: 75), maximumZoom: 4) == 1.5)
        #expect(close(MermaidZoomLevels.containScale(width: 1000, height: 200, in: tall, maximumZoom: 4), 0.39))
        #expect(MermaidZoomLevels.containScale(width: 100, height: 50, in: CGSize(width: CGFloat.infinity, height: CGFloat.infinity), maximumZoom: 4) == 1)
        // A diagram with no size limits nothing either.
        #expect(MermaidZoomLevels.containScale(width: 0, height: 0, in: CGSize(width: 390, height: 844), maximumZoom: 4) == 1)
        // The size a view asks for: what it is offered, and on an unbounded side the contained size.
        #expect(DiagramFit.containSize(width: 100, height: 50, maxWidth: 390, maxHeight: 844, maximumZoom: 4) == CGSize(width: 390, height: 844))
        #expect(DiagramFit.containSize(width: 100, height: 50, maxWidth: 390, maxHeight: nil, maximumZoom: 4) == CGSize(width: 390, height: 100))
        #expect(DiagramFit.containSize(width: 100, height: 50, maxWidth: 150, maxHeight: nil, maximumZoom: 4) == CGSize(width: 150, height: 75))
        #expect(DiagramFit.containSize(width: 100, height: 50, maxWidth: 390, maxHeight: nil, maximumZoom: 1.5) == CGSize(width: 390, height: 75))
        #expect(DiagramFit.containSize(width: 100, height: 50, maxWidth: nil, maxHeight: 75, maximumZoom: 4) == CGSize(width: 150, height: 75))
        #expect(DiagramFit.containSize(width: 100, height: 50, maxWidth: nil, maxHeight: nil, maximumZoom: 4) == CGSize(width: 100, height: 50))
        #expect(close(DiagramFit.containSize(width: 1000, height: 200, maxWidth: 390, maxHeight: nil, maximumZoom: 4).height, 78))
        // In the box it asked for with no height bound, the view rests at the width's scale.
        let size = DiagramFit.containSize(width: 100, height: 50, maxWidth: 390, maxHeight: nil, maximumZoom: 4)
        #expect(contained(size).rest == 2)
    }

    @Test func doubleTapStepsThroughTheContainLevel() {
        // A small diagram zooms in from where it rests: natural size, contain (2x), then twice that.
        let lv = contained()
        #expect(lv.zoomed == 4)
        #expect(lv.stops == [1, 2, 4])
        #expect(lv.nextStop(after: lv.rest) == 4)
        #expect(lv.nextStop(after: 4) == 1)
        #expect(lv.nextStop(after: 1) == 2)
        // The close-up is at most the maximum.
        #expect(contained(maximumZoom: 3).stops == [1, 2, 3])
        // A large diagram: contain is the fit, so the stops are the readable fit's.
        let large = MermaidZoomLevels(
            width: 1000, height: 200, in: CGSize(width: 390, height: 844), fit: .contain, minimumTextSize: 11, fontSize: 14, maximumZoom: 4
        )
        #expect(large.stops.count == 3)
        #expect(close(large.stops[0], 0.39) && close(large.stops[1], floor) && close(large.stops[2], floor * 2))
        #expect(close(large.nextStop(after: large.rest), floor))
        // Without the contain fit, contain is no stop: a small diagram steps 1, 2 as before.
        #expect(MermaidZoomLevels(width: 100, height: 50, in: CGSize(width: 390, height: 844), fit: .readable, minimumTextSize: 11, fontSize: 14, maximumZoom: 4).stops == [1, 2])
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

    func waitUntil(_ seconds: Double = TestSupport.patience, _ condition: () -> Bool) async -> Bool {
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
        view.zoom.fit = fit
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
        #expect(abs(view.scale - floor) < 0.001)
        #expect(view.bounds.width == 390)
        #expect(abs(view.bounds.height - d.height * floor) < 0.5, "the view is as tall as the readable diagram")
        let s = try scroll(view)
        #expect(s.canScrollHorizontally)
        #expect(!s.canScrollVertically, "a vertical drag goes to an enclosing scroll view")
        // Starts at the leading edge.
        #expect(view.viewport?.visibleBounds.left == 0)
        window.isHidden = true
    }

    /// Pixels darker than mid grey in what `view` draws now, on white.
    func darkPixels(_ view: UIView) throws -> Int {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        let image = UIGraphicsImageRenderer(bounds: view.bounds, format: format).image { ctx in
            UIColor.white.setFill()
            ctx.fill(view.bounds)
            view.layer.render(in: ctx.cgContext)
        }
        let pixels = try #require(Pixels(image))
        var dark = 0
        for y in 0..<pixels.height {
            for x in 0..<pixels.width {
                let (r, g, b) = pixels.at(x, y)
                if r + g + b < 3 * 110 { dark += 1 }
            }
        }
        return dark
    }

    /// A table sizes a cell to zero width or height for a moment (a row it measures again, a cell it
    /// hides) and then back. The wide diagram must come back as it was: the inner scroll view's content
    /// size (without it the diagram is drawn off to one side, so the row looks blank, and it no longer
    /// pans), and, once zoomed in, the zoom and the scroll position.
    @Test(arguments: [CGSize(width: 390, height: 0), CGSize(width: 0, height: 200)], [false, true])
    func aViewSizedToZeroAndBackKeepsItsDiagram(_ squeezed: CGSize, _ zoomed: Bool) async throws {
        let view = MermaidUIView(frame: CGRect(x: 0, y: 100, width: 390, height: 200))
        view.options.adaptation = .asAuthored
        view.setSource(Self.wide)
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        window.addSubview(view)
        window.isHidden = false
        #expect(await waitUntil { view.diagram != nil })
        // As tall as the diagram, as a self-sizing cell makes it.
        let size = CGSize(width: 390, height: view.sizeThatFits(CGSize(width: 390, height: CGFloat.infinity)).height)
        view.frame.size = size
        view.layoutIfNeeded()
        if zoomed {
            view.zoom(to: 2, animated: false)
            // A drag (until which a new size would apply the zoom again, from the initial fit).
            view.scrollView.delegate?.scrollViewWillBeginDragging?(view.scrollView)
            view.scrollView.setContentOffset(CGPoint(x: view.scrollView.contentOffset.x + 300, y: view.scrollView.contentOffset.y + 40), animated: false)
            // Settled, as after a drag: the sharp detail view covers what shows.
            view.scrollView.delegate?.scrollViewDidEndDecelerating?(view.scrollView)
        }
        view.displayNow()
        let s = try scroll(view)
        let before = (content: s.contentSize, offset: s.contentOffset, scale: view.scale, dark: try darkPixels(view))
        #expect(s.canScrollHorizontally)
        #expect(before.dark > 0)

        view.frame.size = squeezed
        view.layoutIfNeeded()
        view.frame.size = size
        view.layoutIfNeeded()
        view.displayNow()

        #expect(s.contentSize == before.content, "content size \(before.content) -> \(s.contentSize)")
        #expect(abs(view.scale - before.scale) < 0.001, "scale \(before.scale) -> \(view.scale)")
        #expect(view.isTransformed == zoomed)
        #expect(s.contentOffset == before.offset, "offset \(before.offset) -> \(s.contentOffset)")
        let dark = try darkPixels(view)
        #expect(abs(dark - before.dark) <= before.dark / 50, "the diagram is drawn where it was: dark pixels \(before.dark) -> \(dark)")
        // It still pans sideways, and a sideways drag is its own.
        #expect(s.canScrollHorizontally)
        #expect(s.takesDrag(CGPoint(x: -40, y: 2)))
        let x = view.viewport?.visibleBounds.left ?? -1
        s.setContentOffset(CGPoint(x: s.contentOffset.x + 100, y: s.contentOffset.y), animated: false)
        #expect((view.viewport?.visibleBounds.left ?? -1) > x + 10, "panned sideways")
        window.isHidden = true
    }

    /// A self-sizing table cell holding a `MermaidUIView`, pinned to the content view's margins.
    final class TableCell: UITableViewCell {
        let diagram = MermaidUIView()
        /// Asks the table to measure the row again on every state change, which comes from inside
        /// `cellForRowAt`: the table sizes some cells to zero for a moment.
        var measuresAgain = false

        override init(style: UITableViewCell.CellStyle, reuseIdentifier: String?) {
            super.init(style: style, reuseIdentifier: reuseIdentifier)
            diagram.options.adaptation = .asAuthored
            diagram.translatesAutoresizingMaskIntoConstraints = false
            contentView.addSubview(diagram)
            NSLayoutConstraint.activate([
                diagram.leadingAnchor.constraint(equalTo: contentView.layoutMarginsGuide.leadingAnchor),
                diagram.trailingAnchor.constraint(equalTo: contentView.layoutMarginsGuide.trailingAnchor),
                diagram.topAnchor.constraint(equalTo: contentView.layoutMarginsGuide.topAnchor),
                diagram.bottomAnchor.constraint(equalTo: contentView.layoutMarginsGuide.bottomAnchor),
            ])
            diagram.onStateChange = { [weak self] _ in
                guard let self, self.measuresAgain, let table = self.superview as? UITableView else { return }
                table.performBatchUpdates(nil)
            }
        }

        required init?(coder: NSCoder) { nil }
    }

    @MainActor
    final class TableRows: NSObject, UITableViewDataSource {
        let rows: [String]
        let measuresAgain: Bool

        init(_ rows: [String], measuresAgain: Bool) {
            self.rows = rows
            self.measuresAgain = measuresAgain
        }

        func tableView(_ tableView: UITableView, numberOfRowsInSection section: Int) -> Int { rows.count }

        func tableView(_ tableView: UITableView, cellForRowAt indexPath: IndexPath) -> UITableViewCell {
            let cell = tableView.dequeueReusableCell(withIdentifier: "diagram", for: indexPath)
            guard let diagramCell = cell as? TableCell else { return cell }
            diagramCell.measuresAgain = measuresAgain
            diagramCell.diagram.setSource(rows[indexPath.row], contentID: indexPath.row)
            return cell
        }
    }

    /// The host probe that found the zero-size bug (2026-11-29): a table of small, wide and tall
    /// diagrams, scrolled down and back up in steps. Every row on screen keeps a content size that
    /// matches its diagram, so it draws, and every wide row pans: with cells that measure their row
    /// again from `onStateChange`, and with the table's own `selfSizingInvalidation`. A reused cell
    /// often shows a wide diagram the size of its last one: new content of the same size is covered too.
    @Test(arguments: [true, false])
    func wideRowsInATablePan(_ measuresAgain: Bool) async throws {
        let tag = UUID().uuidString.prefix(8)
        let rows = (0..<24).map { i -> String in
            switch i % 3 {
            case 0: return "flowchart LR\n  A[Row \(i)] --> B[small]\n%% \(tag)"
            case 1: return Self.wide.replacingOccurrences(of: "Write the code", with: "Row \(i)") + "\n%% \(tag)"
            default: return "flowchart TD\n  A[Row \(i)] --> n1[Box 1]\n" + (1..<6).map { "  n\($0) --> n\($0 + 1)[Box \($0 + 1)]" }.joined(separator: "\n") + "\n%% \(tag)"
            }
        }
        let source = TableRows(rows, measuresAgain: measuresAgain)
        let table = UITableView(frame: CGRect(x: 0, y: 0, width: 390, height: 844), style: .plain)
        if !measuresAgain { table.selfSizingInvalidation = .enabledIncludingConstraints }
        table.register(TableCell.self, forCellReuseIdentifier: "diagram")
        table.rowHeight = UITableView.automaticDimension
        table.estimatedRowHeight = 200
        table.dataSource = source
        let window = UIWindow(frame: table.frame)
        let root = UIViewController()
        window.rootViewController = root
        root.view.addSubview(table)
        window.isHidden = false
        window.layoutIfNeeded()

        var problems: [String] = []
        var checked = 0
        func check(_ step: String) {
            table.layoutIfNeeded()
            for case let cell as TableCell in table.visibleCells {
                guard let row = table.indexPath(for: cell)?.row, let d = cell.diagram.diagram, cell.diagram.bounds.width > 0, cell.diagram.bounds.height > 0 else { continue }
                let view = cell.diagram
                let s = view.scrollView
                checked += 1
                let expected = CGSize(width: d.width * view.scale, height: d.height * view.scale)
                if abs(s.contentSize.width - expected.width) > 1 || abs(s.contentSize.height - expected.height) > 1 {
                    problems.append("\(step) row \(row): content size \(s.contentSize), diagram at its scale \(expected)")
                }
                if row % 3 == 1, !((s as? DiagramScrollView)?.canScrollHorizontally ?? false) { problems.append("\(step) row \(row) (wide) does not pan") }
            }
        }
        func scroll(to y: CGFloat) async {
            let end = max(0, table.contentSize.height - table.bounds.height)
            table.setContentOffset(CGPoint(x: 0, y: min(y, end)), animated: false)
            // The rows on screen render and the table measures them again.
            _ = await waitUntil(5) {
                table.layoutIfNeeded()
                return table.visibleCells.allSatisfy { ($0 as? TableCell)?.diagram.diagram != nil }
            }
            try? await Task.sleep(nanoseconds: 100_000_000)
            check("y=\(Int(y))")
        }
        var y: CGFloat = 0
        await scroll(to: 0)
        while y < table.contentSize.height - table.bounds.height {
            y += 300
            await scroll(to: y)
        }
        while y > 0 {
            y -= 300
            await scroll(to: max(0, y))
        }
        #expect(checked > 20, "rows checked: \(checked)")
        #expect(problems.isEmpty, "\(problems.count) problems: \(problems.prefix(4))")
        window.isHidden = true
    }

    /// A reused cell clears its view and is given the same diagram again (the row scrolled away and
    /// back): a diagram of the same size as the one before must get its content size back too.
    @Test func aClearedViewGivenTheSameDiagramAgainPansIt() async throws {
        let (view, window) = try await ready(Self.wide)
        let s = try scroll(view)
        let before = s.contentSize
        #expect(s.canScrollHorizontally)
        view.clear()
        view.setSource(Self.wide)
        #expect(await waitUntil { view.diagram != nil })
        window.layoutIfNeeded()
        #expect(s.contentSize == before, "content size \(before) -> \(s.contentSize)")
        #expect(s.canScrollHorizontally)
        #expect(view.viewport?.visibleBounds.left == 0, "at the leading edge, as before")
        window.isHidden = true
    }

    @Test func fitWidthShowsTheWholeDiagram() async throws {
        let (view, window) = try await ready(Self.wide, fit: .width)
        let d = try #require(view.diagram)
        #expect(abs(view.scale - 390 / d.width) < 0.001)
        let s = try scroll(view)
        #expect(!s.canScrollHorizontally && !s.canScrollVertically)
        // Switching the fit is a new transform and height, not a re-layout.
        // MermaidDebug counts the whole process and other tests run in parallel: count this view's renders.
        let renders = view.renderCount
        let diagram = view.diagram
        view.zoom.fit = .readable
        window.layoutIfNeeded()
        #expect(abs(view.scale - 11.0 / 14.0) < 0.001)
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

        view.zoom(to: 2, animated: false)
        window.layoutIfNeeded()
        view.displayNow()
        #expect(abs(view.scale - 2) < 0.001)
        #expect(view.bounds.height == height, "zoom never resizes the view")
        let s = try scroll(view)
        #expect(s.canScrollVertically, "a zoomed diagram taller than the view pans both ways")
        // Hit testing in diagram points under the zoom: the drawn node, and the tolerance shrinks.
        let fit = try #require(view.diagramFit())
        #expect(fit.scale == view.scale)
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
        view.zoom(to: 10, animated: false)
        view.displayNow()
        let z = view.scale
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
        view.zoom(to: 2, animated: false)
        let grown = first + "  zB -->|yes| zC([Done])\n"
        view.setSource(grown, isComplete: false)
        #expect(await waitUntil { view.diagram?.elements.contains { $0.id == "node:zC" } == true })
        window.layoutIfNeeded()
        #expect(abs(view.scale - 2) < 0.001, "a growing stream keeps the user's zoom")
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
        #expect(abs(v.visibleBounds.right - d.width) < 0.5, "the first node is at the right end, and so is the view")
        #expect(view.accessibilityPerformEscape() == false, "the initial fit is rest for the escape gesture")
        // Panned to the left end and escaped: back to the right end.
        try scroll(view).setContentOffset(.zero, animated: false)
        #expect(view.accessibilityPerformEscape())
        #expect(abs((view.viewport?.visibleBounds.right ?? 0) - d.width) < 0.5)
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
            #expect(v.visibleBounds.width < d.width - 1, "\(direction): the diagram overflows")
            if direction == "LR" {
                #expect(abs(v.visibleBounds.left) < 0.5, "LR opens at the left edge")
            } else {
                #expect(abs(v.visibleBounds.right - d.width) < 0.5, "RL opens at the right edge")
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
        view.zoom(to: 2, animated: false)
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
        let rest = view.scale
        #expect(zoomIn(actions[0]))
        #expect(abs(view.scale - rest * 1.5) < 0.001)
        #expect(view.bounds.contains(child.accessibilityFrameInContainerSpace), "the focused element stays on screen")
        var steps = 0
        while zoomOut(actions[1]) && steps < 10 { steps += 1 }
        #expect(steps >= 2)
        #expect(abs(view.scale - (view.viewport?.minScale ?? 0)) < 0.001, "clamped to the whole diagram")
        #expect(!zoomOut(actions[1]), "at the end of the range: false")
        #expect(view.renderCount == renders, "no re-layout")
        view.zoom.gestures = .pan
        #expect(child.accessibilityCustomActions == nil, "no zoom actions without zoom")
        window.isHidden = true
    }

    @Test func viewportReportsAreDeferredAndCoalesced() async throws {
        let (view, window) = try await ready(Self.wide)
        var viewports: [MermaidViewport] = []
        view.onViewportChange = { viewports.append($0) }
        view.zoom(to: 1.2, animated: false)
        view.zoom(to: 1.6, animated: false)
        view.zoom.maxScale = 2.5
        view.zoom(to: 2, animated: false)
        #expect(viewports.isEmpty, "never called from inside the change")
        #expect(await waitUntil { !viewports.isEmpty })
        try? await Task.sleep(nanoseconds: 50_000_000)
        #expect(viewports.count == 1, "one report for one turn: \(viewports)")
        #expect(abs((viewports.last?.scale ?? 0) - 2) < 0.001, "the latest viewport")
        window.isHidden = true
    }

    @Test func zoomCanBeTurnedOff() async throws {
        let (view, window) = try await ready(Self.wide)
        #expect(view.zoom.maxScale == 4, "the default, as on Android")
        #expect(view.zoom == .inline)
        view.zoom(to: 2, animated: false)
        view.zoom.gestures = .pan
        #expect(abs(view.scale - 11.0 / 14.0) < 0.001, "narrowing the gestures returns to the initial fit")
        #expect(!view.isTransformed)
        view.zoom(to: 3, animated: false)
        #expect(abs(view.scale - 11.0 / 14.0) < 0.001)
        // Still pans sideways.
        #expect(try scroll(view).canScrollHorizontally)
        window.isHidden = true
    }

    @Test func theRangeFollowsTheGestures() {
        // Pure levels: with pan and zoom the pinch range, otherwise just the rest scale.
        let lv = MermaidZoomLevels(width: 1000, height: 200, in: CGSize(width: 390, height: 2000), zoom: .inline, fontSize: 14)
        let both = lv.range(for: .panAndZoom)
        #expect(both.minimum == lv.minimum && both.maximum == lv.maximum)
        #expect(lv.minimum < lv.rest && lv.maximum == 4)
        for gestures in [MermaidGestures.pan, .none] {
            let r = lv.range(for: gestures)
            #expect(r.minimum == lv.rest && r.maximum == lv.rest, "\(gestures)")
        }
        let viewer = MermaidZoomLevels(width: 100, height: 50, in: CGSize(width: 390, height: 844), zoom: .viewer, fontSize: 14)
        let pan = viewer.range(for: .pan)
        #expect(viewer.rest == 2 && pan.minimum == 2 && pan.maximum == 2)
    }

    @Test func eachGesturesSetsTheRecognizersAndTheRange() async throws {
        let (view, window) = try await ready(Self.wide)
        let rest = view.scale
        let s = try scroll(view)
        #expect(s.isScrollEnabled)
        #expect(s.pinchGestureRecognizer?.isEnabled == true, "pan and zoom: a pinch")
        // Pan only: the scroll view pans, the pinch is off, the range is the rest scale.
        view.zoom.gestures = .pan
        window.layoutIfNeeded()
        #expect(s.isScrollEnabled)
        #expect(s.pinchGestureRecognizer?.isEnabled != true, "no pinch with pan only")
        #expect(view.viewport?.minScale == Double(rest) && view.viewport?.maxScale == Double(rest))
        // VoiceOver pans, and narrowing to none returns to the initial fit.
        #expect(view.accessibilityScroll(.left))
        #expect(view.isTransformed)
        view.zoom.gestures = .none
        window.layoutIfNeeded()
        #expect(!view.isTransformed, "narrowing the gestures returns to the initial fit")
        #expect(view.viewport?.visibleBounds.left == 0)
        #expect(!s.isScrollEnabled, "no touch moves it: drags go to the list")
        #expect(s.pinchGestureRecognizer?.isEnabled != true)
        // Whatever the gestures, VoiceOver reaches all of it.
        #expect(view.accessibilityScroll(.left))
        #expect((view.viewport?.visibleBounds.left ?? 0) > 0)
        // Widening keeps where it is, and turns the recognizers back on.
        view.zoom.gestures = .panAndZoom
        window.layoutIfNeeded()
        #expect(view.isTransformed && (view.viewport?.visibleBounds.left ?? 0) > 0)
        #expect(s.isScrollEnabled && s.pinchGestureRecognizer?.isEnabled == true)
        view.zoom(to: 2, animated: false)
        #expect(abs(view.scale - 2) < 0.001)
        window.isHidden = true
    }

    @Test func theEscapeGestureReturnsToRest() async throws {
        let (view, window) = try await ready(Self.wide)
        #expect(view.accessibilityPerformEscape() == false, "at rest the escape is not ours")
        #expect(view.accessibilityScroll(.left), "a three-finger swipe pans")
        #expect((view.viewport?.visibleBounds.left ?? 0) > 0)
        #expect(view.accessibilityScroll(.up) == false, "nothing to scroll vertically: the list scrolls")
        #expect(view.accessibilityPerformEscape())
        #expect(view.viewport?.visibleBounds.left == 0)
        window.isHidden = true
    }

    /// A two-node flowchart, far smaller than a phone even at twice its size.
    static let small = "flowchart TD\n  A[Start] -->|then| B[Ship it]\n"

    @Test func containFillsAViewPinnedOnEverySideAtTwiceTheDiagramsSize() async throws {
        let view = MermaidUIView()
        view.zoom.fit = .contain
        view.setSource(Self.small + "%% contain pinned\n")
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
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
        #expect(await waitUntil { if case .ready = view.state { true } else { false } })
        window.layoutIfNeeded()
        let d = try #require(view.diagram)
        #expect(d.width * 2 < 390 && d.height * 2 < 844, "a small diagram: \(d.size)")
        #expect(view.bounds.size == CGSize(width: 390, height: 844))
        #expect(abs(view.scale - 2) < 0.001)
        #expect(view.viewport?.maxScale == 4)
        let s = try scroll(view)
        #expect(!s.canScrollHorizontally && !s.canScrollVertically)
        // Not pinned below: its intrinsic height, the diagram contained in the width.
        let intrinsic = view.intrinsicContentSize
        #expect(intrinsic.width == 390)
        #expect(abs(intrinsic.height - d.height * 2) < 0.001)
        // sizeThatFits takes a given height, and treats none (or 0) as unbounded.
        #expect(view.sizeThatFits(CGSize(width: 390, height: 600)) == CGSize(width: 390, height: 600))
        #expect(abs(view.sizeThatFits(CGSize(width: 390, height: CGFloat.infinity)).height - d.height * 2) < 0.001)
        #expect(abs(view.sizeThatFits(CGSize(width: 390, height: 0)).height - d.height * 2) < 0.001)
        // The other fits are unchanged: the diagram's own size, at most the width.
        view.zoom.fit = .readable
        #expect(abs(view.intrinsicContentSize.height - d.height) < 0.001)
        let readable = view.sizeThatFits(CGSize(width: 390, height: 600))
        #expect(abs(readable.width - d.width) < 0.001 && abs(readable.height - d.height) < 0.001, "\(readable) for \(d.size)")
    }

    @Test func swiftUIContainFillsAFramedBox() async throws {
        // The contain fit fills a finite proposal; a ScrollView, which proposes no height, gets the
        // diagram contained in the width; the readable fit keeps its own height in the same frame.
        for (fit, scrolls) in [(MermaidFit.contain, false), (.contain, true), (.readable, false)] {
            let source = Self.small + "%% swiftui \(fit) \(scrolls)\n"
            let framed = MermaidView(source).mermaidZoom(MermaidZoom(fit: fit)).frame(width: 360, height: 600)
            let root: AnyView = scrolls ? AnyView(ScrollView { MermaidView(source).mermaidZoom(MermaidZoom(fit: fit)) }.frame(width: 360, height: 600)) : AnyView(framed)
            let controller = UIHostingController(rootView: root)
            let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
            window.rootViewController = controller
            window.isHidden = false
            defer { window.isHidden = true }
            var view: MermaidUIView?
            #expect(await waitUntil {
                controller.view.layoutIfNeeded()
                view = findMermaidViews(in: controller.view).first
                return view?.diagram != nil
            })
            // A turn for SwiftUI to hear the diagram is ready and size the view again.
            try? await Task.sleep(nanoseconds: 100_000_000)
            controller.view.setNeedsLayout()
            controller.view.layoutIfNeeded()
            let v = try #require(view)
            let d = try #require(v.diagram)
            #expect(d.width * 2 < 360 && d.height * 2 < 600, "a small diagram: \(d.size)")
            #expect(v.bounds.width == 360, "\(fit) \(scrolls): \(v.bounds.size)")
            if fit == .contain && !scrolls {
                #expect(v.bounds.height == 600, "fills the frame: \(v.bounds.size)")
                #expect(abs(v.scale - 2) < 0.001)
            } else if fit == .contain {
                #expect(abs(v.bounds.height - d.height * 2) < 0.5, "contained in the width: \(v.bounds.size)")
                #expect(abs(v.scale - 2) < 0.001)
            } else {
                #expect(abs(v.bounds.height - d.height) < 0.5, "its own height: \(v.bounds.size)")
                #expect(v.scale == 1)
            }
        }
    }

    @Test func swiftUIViewsInAListTakeTheirRestHeight() async throws {
        let sources = (0..<30).map { i in i % 2 == 0 ? Self.wide + "\n%% list \(i)" : TestSupport.samples[i % 5].source + "\n%% list \(i)" }
        let root = List(Array(sources.enumerated()), id: \.offset) { item in
            MermaidView(item.element)
        }
        .mermaidZoom(.inline)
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
        let settled = await waitUntil {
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
            #expect(view.zoom.fit == .readable)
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
            let rested = await waitUntil {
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
