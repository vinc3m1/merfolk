import XCTest

/// The list screens open a diagram full screen when its empty space is tapped (view API design,
/// section 3.5), as a host writes it: a pinch zooms the viewer, its close button closes it, and the
/// row then has the viewer's zoom. UIKit: a `MermaidViewerController` presented from the collection
/// view's controller; SwiftUI: `MermaidViewer` in a full-screen cover, closed through the
/// environment's `dismiss`.
final class MerfolkDemoViewerUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    @MainActor
    private func wait(_ element: XCUIElement, label predicate: String, _ args: [Any] = [], timeout: TimeInterval = 15) -> Bool {
        let expectation = XCTNSPredicateExpectation(predicate: NSPredicate(format: predicate, argumentArray: args), object: element)
        return XCTWaiter().wait(for: [expectation], timeout: timeout) == .completed
    }

    /// The point of `area` farthest from every frame in `frames`, if it is at least 24 points from them
    /// (past the 12-point tap tolerance with room to spare): empty space.
    private func emptySpace(in area: CGRect, avoiding frames: [CGRect]) -> CGPoint? {
        var best: CGPoint?
        var bestDistance: CGFloat = 0
        var y = area.minY + 8
        while y < area.maxY - 8 {
            var x = area.minX + 8
            while x < area.maxX - 8 {
                let nearest = frames.map { f -> CGFloat in
                    let dx = max(0, max(f.minX - x, x - f.maxX))
                    let dy = max(0, max(f.minY - y, y - f.maxY))
                    return (dx * dx + dy * dy).squareRoot()
                }.min() ?? .greatestFiniteMagnitude
                if nearest > bestDistance {
                    bestDistance = nearest
                    best = CGPoint(x: x, y: y)
                }
                x += 8
            }
            y += 8
        }
        return bestDistance >= 24 ? best : nil
    }

    @MainActor
    func testATapOnEmptySpaceOpensTheViewerAndClosingHandsItsZoomToTheRow() throws {
        for variant in ["uikit", "swiftui"] {
            let app = XCUIApplication()
            app.launchArguments = ["-dark", "NO", "-variant", variant, "-screen", "list"]
            app.launch()
            let key = "\(variant):row0"
            let row = app.descendants(matching: .any)["diagram:\(key)"].firstMatch
            XCTAssertTrue(row.waitForExistence(timeout: 15), "\(variant): the first row")
            // Its elements, once its diagram is ready.
            let elements = row.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'node:'"))
            XCTAssertTrue(elements.firstMatch.waitForExistence(timeout: 15), "\(variant): the row's diagram")
            let frames = row.descendants(matching: .any).allElementsBoundByIndex.map(\.frame).filter { $0 != row.frame }
            // What shows of the row (it may run past the bottom of the list), above the home indicator.
            let screen = CGRect(x: 0, y: 0, width: app.frame.width, height: app.frame.height - 60)
            let shown = row.frame.intersection(app.descendants(matching: .any)["list"].firstMatch.frame).intersection(screen)
            let point = try XCTUnwrap(emptySpace(in: shown, avoiding: frames), "\(variant): empty space in \(shown) away from \(frames)")
            app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: point.x, dy: point.y)).tap()

            let close = app.buttons["Close"]
            XCTAssertTrue(close.waitForExistence(timeout: 10), "\(variant): the viewer opened")
            XCTAssertTrue(app.buttons["Copy source"].exists, "\(variant): copy source")
            sleep(1)
            app.pinch(withScale: 2.5, velocity: 2)
            sleep(1)
            close.tap()

            let lastViewer = app.staticTexts["last-viewer"]
            XCTAssertTrue(wait(lastViewer, label: "label BEGINSWITH 'viewer closed · scale'"), "\(variant): \(lastViewer.label)")
            let scale = try XCTUnwrap(lastViewer.label.split(separator: " ").last.map(String.init))
            XCTAssertGreaterThan(try XCTUnwrap(Double(scale)), 1.2, "\(variant): the pinch zoomed in")
            // The row has the viewer's zoom.
            let lastViewport = app.staticTexts["last-viewport"]
            XCTAssertTrue(
                wait(lastViewport, label: "label BEGINSWITH %@", ["\(key) · scale \(scale)"]),
                "\(variant): the row has the viewer's zoom (\(scale)): \(lastViewport.label)")
            app.terminate()
        }
    }
}
