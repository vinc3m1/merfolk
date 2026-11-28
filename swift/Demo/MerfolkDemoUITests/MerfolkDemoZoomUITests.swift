import XCTest

/// Pan and zoom on the simulator: the wide sample rests readable and pans sideways, pinch and
/// double-tap zoom, taps land on the drawn element under any transform, a list of 30 diagrams scrolls
/// with vertical drags that start on a diagram, and none of it re-runs layout.
///
/// Screenshots go to `$MERFOLK_SHOTS` when set (`TEST_RUNNER_MERFOLK_SHOTS=<dir> xcodebuild test …`),
/// and are attached to the test results either way.
final class MerfolkDemoZoomUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    /// As authored unless `adaptive`: these tests need diagrams wider than the phone, to pan.
    @MainActor
    private func launch(_ arguments: [String], adaptive: Bool = false) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-dark", "NO"] + (adaptive ? [] : ["-adaptation", "asAuthored"]) + arguments
        app.launch()
        return app
    }

    @MainActor
    private func wait(_ element: XCUIElement, label predicate: String, _ args: [Any], timeout: TimeInterval = 10) -> Bool {
        let expectation = XCTNSPredicateExpectation(predicate: NSPredicate(format: predicate, argumentArray: args), object: element)
        return XCTWaiter().wait(for: [expectation], timeout: timeout) == .completed
    }

    @MainActor
    private func shoot(_ app: XCUIApplication, _ name: String) {
        let shot = app.screenshot()
        let attachment = XCTAttachment(screenshot: shot)
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
        if let dir = ProcessInfo.processInfo.environment["MERFOLK_SHOTS"], !dir.isEmpty {
            try? shot.pngRepresentation.write(to: URL(fileURLWithPath: dir).appendingPathComponent("\(name).png"))
        }
    }

    /// "scale 0.79 · x 120 · y 0 · rest no" → (0.79, 120).
    private func viewport(_ label: String) -> (scale: Double, x: Int)? {
        let words = label.split(separator: " ")
        guard let s = words.firstIndex(of: "scale"), s + 1 < words.count, let scale = Double(words[s + 1]),
            let x = words.firstIndex(of: "x"), x + 1 < words.count, let left = Int(words[x + 1])
        else { return nil }
        return (scale, left)
    }

    @MainActor
    private func builds(_ app: XCUIApplication) throws -> Int {
        try Counters(app.staticTexts["debug-counters"].label).builds
    }

    @MainActor
    private func onScreen(_ element: XCUIElement, _ app: XCUIApplication) -> Bool {
        guard element.exists else { return false }
        let f = element.frame
        let screen = app.frame
        return f.midY > screen.height * 0.3 && f.midY < screen.height * 0.85 && f.width > 0
    }

    /// A diagram in the middle of the screen to start a drag on, looking from row `from` down
    /// (each query is a snapshot of the app, so the search starts near the last row found).
    @MainActor
    private func visibleDiagram(_ app: XCUIApplication, _ variant: String, from: Int) -> (row: XCUIElement, index: Int)? {
        for i in max(0, from)..<30 {
            let row = diagram(app, "\(variant):row\(i)")
            if row.exists && dragBand(row, app) != nil { return (row, i) }
        }
        return nil
    }

    /// The part of `element` between 30% and 85% of the screen's height, if at least 60 pt of it is
    /// there: a row taller than that band (the subgraph sample) counts while it covers enough of it.
    @MainActor
    private func dragBand(_ element: XCUIElement, _ app: XCUIApplication) -> (top: CGFloat, bottom: CGFloat)? {
        let f = element.frame
        let h = app.frame.height
        let top = max(f.minY, h * 0.3)
        let bottom = min(f.maxY, h * 0.85)
        return f.width > 0 && bottom - top > 60 ? (top, bottom) : nil
    }

    /// A vertical drag up by most of half the screen, starting at the middle of `element`.
    @MainActor
    private func dragUp(from element: XCUIElement, _ app: XCUIApplication) {
        // From the middle of the element's part in the drag band (its own middle can be off screen).
        let f = element.frame
        let band = dragBand(element, app) ?? (f.minY, f.maxY)
        let origin = app.coordinate(withNormalizedOffset: CGVector(dx: 0, dy: 0))
        let start = origin.withOffset(CGVector(dx: f.midX, dy: (band.top + band.bottom) / 2))
        start.press(forDuration: 0.05, thenDragTo: start.withOffset(CGVector(dx: 0, dy: -app.frame.height * 0.45)), withVelocity: .default, thenHoldForDuration: 0.05)
    }

    /// Waits until `element` stops moving (the same top twice, a quarter of a second apart), up to 5 s.
    @MainActor
    private func settle(_ element: XCUIElement) {
        var last = element.exists ? element.frame.minY : 0
        for _ in 0..<20 {
            usleep(250_000)
            let now = element.exists ? element.frame.minY : 0
            if now == last { return }
            last = now
        }
    }

    @MainActor
    private func diagram(_ app: XCUIApplication, _ key: String) -> XCUIElement {
        app.descendants(matching: .any)["diagram:\(key)"].firstMatch
    }

    /// The SwiftUI sample's buttons zoom and reset through its MermaidViewportState, with no new layout.
    @MainActor
    func testTheSwiftUIViewportStateZoomsAndResetsFromCode() throws {
        let app = launch(["-variant", "swiftui", "-sample", "wide"])
        let zoom = app.staticTexts["zoom:swiftui:wide"]
        XCTAssertTrue(wait(zoom, label: "label CONTAINS 'rest yes'", []), "no viewport: \(zoom.label)")
        let reset = app.buttons["reset:swiftui:wide"]
        XCTAssertFalse(reset.isEnabled, "nothing to reset at the initial fit")
        sleep(1)
        let before = try builds(app)
        app.buttons["zoom-2x:swiftui:wide"].tap()
        XCTAssertTrue(wait(zoom, label: "label BEGINSWITH 'scale 2.00'", []), "did not zoom: \(zoom.label)")
        XCTAssertTrue(wait(reset, label: "enabled == true", []))
        shoot(app, "swiftui-wide-2x")
        reset.tap()
        XCTAssertTrue(wait(zoom, label: "label CONTAINS 'rest yes'", []), "did not reset: \(zoom.label)")
        XCTAssertEqual(try XCTUnwrap(viewport(zoom.label)).x, 0)
        XCTAssertTrue(wait(reset, label: "enabled == false", []))
        XCTAssertEqual(try builds(app), before, "zoom from code re-ran layout")
        app.terminate()
    }

    @MainActor
    func testTheWideSampleAdaptsToReadWithoutPanning() throws {
        for variant in ["uikit", "swiftui"] {
            let app = launch(["-variant", variant, "-sample", "wide"], adaptive: true)
            let status = app.staticTexts["status:\(variant):wide"]
            XCTAssertTrue(wait(status, label: "label CONTAINS 'adapted: tighter spacing, runs down'", []), "\(variant): \(status.label)")
            let zoom = app.staticTexts["zoom:\(variant):wide"]
            XCTAssertTrue(wait(zoom, label: "label BEGINSWITH 'scale'", []), "\(variant): no viewport: \(zoom.label)")
            let rest = try XCTUnwrap(viewport(zoom.label), zoom.label)
            // Readable (at least the 11 pt floor) with nothing to pan: every node is within the width.
            XCTAssertGreaterThanOrEqual(rest.scale, 0.79, "\(variant): rests readable")
            XCTAssertEqual(rest.x, 0)
            for id in ["node:A", "node:H"] {
                let node = app.descendants(matching: .any)[id]
                XCTAssertTrue(node.waitForExistence(timeout: 5))
                XCTAssertLessThanOrEqual(node.frame.maxX, app.frame.maxX + 1, "\(variant): \(id) fits the width: \(node.frame)")
                XCTAssertGreaterThanOrEqual(node.frame.minX, app.frame.minX - 1, "\(variant): \(id) fits the width: \(node.frame)")
            }
            shoot(app, "\(variant)-wide-adapted")
            app.terminate()
        }
    }

    @MainActor
    func testTheWideSampleRestsReadableAndPansSideways() throws {
        for (variant, title) in [("uikit", "UIKit"), ("swiftui", "SwiftUI")] {
            let app = launch(["-variant", variant, "-sample", "wide"])
            let zoom = app.staticTexts["zoom:\(variant):wide"]
            XCTAssertTrue(wait(zoom, label: "label BEGINSWITH 'scale'", []), "\(variant): no viewport: \(zoom.label)")
            let rest = try XCTUnwrap(viewport(zoom.label), zoom.label)
            XCTAssertEqual(rest.scale, 0.79, accuracy: 0.011, "\(variant): rests at the readable floor, 11 pt text")
            XCTAssertEqual(rest.x, 0)
            shoot(app, "\(variant)-wide-rest")
            sleep(1)
            let before = try builds(app)

            // The last node starts off screen; a swipe left pans it in.
            let done = app.descendants(matching: .any)["node:H"]
            XCTAssertTrue(done.waitForExistence(timeout: 5))
            XCTAssertGreaterThan(done.frame.minX, app.frame.maxX, "\(variant): node:H starts off screen")
            let view = diagram(app, "\(variant):wide")
            for _ in 0..<3 { view.swipeLeft() }
            XCTAssertTrue(wait(zoom, label: "NOT (label CONTAINS ' x 0 ')", []), "\(variant): did not pan: \(zoom.label)")
            let panned = try XCTUnwrap(viewport(zoom.label))
            XCTAssertGreaterThan(panned.x, 0)
            XCTAssertEqual(panned.scale, rest.scale, accuracy: 0.001, "a pan is not a zoom")
            XCTAssertLessThan(done.frame.maxX, app.frame.maxX + 1, "\(variant): node:H is on screen after the pan: \(done.frame)")
            shoot(app, "\(variant)-wide-panned")

            // A tap lands on the drawn node under the scroll.
            done.tap()
            XCTAssertTrue(wait(app.staticTexts["last-tap"], label: "label BEGINSWITH %@", ["\(title): node:H"]), app.staticTexts["last-tap"].label)
            sleep(1)
            XCTAssertEqual(try builds(app), before, "\(variant): panning re-ran layout")
            app.terminate()
        }
    }

    @MainActor
    func testPinchAndDoubleTapZoomAndTapsStillLand() throws {
        for (variant, title) in [("uikit", "UIKit"), ("swiftui", "SwiftUI")] {
            let app = launch(["-variant", variant, "-sample", "shapes"])
            let zoom = app.staticTexts["zoom:\(variant):shapes"]
            XCTAssertTrue(wait(zoom, label: "label BEGINSWITH 'scale'", []), "\(variant): \(zoom.label)")
            let rest = try XCTUnwrap(viewport(zoom.label))
            sleep(1)
            let before = try builds(app)
            let view = diagram(app, "\(variant):shapes")

            view.pinch(withScale: 2.5, velocity: 2)
            XCTAssertTrue(wait(zoom, label: "label CONTAINS 'rest no'", []), "\(variant): pinch did not zoom: \(zoom.label)")
            let pinched = try XCTUnwrap(viewport(zoom.label))
            XCTAssertGreaterThan(pinched.scale, rest.scale * 1.3, "\(variant): \(zoom.label)")
            shoot(app, "\(variant)-shapes-pinched")

            // Taps under the zoom: the accessibility frame follows the transform, so tapping it taps the drawn node.
            let visible = ["node:A", "node:B", "node:C", "node:D", "node:E"].map { app.descendants(matching: .any)[$0] }
                .first { $0.exists && view.frame.contains(CGPoint(x: $0.frame.midX, y: $0.frame.midY)) }
            let node = try XCTUnwrap(visible, "\(variant): some node is on screen while zoomed")
            let id = node.identifier
            node.tap()
            XCTAssertTrue(wait(app.staticTexts["last-tap"], label: "label BEGINSWITH %@", ["\(title): \(id)"]), app.staticTexts["last-tap"].label)

            // Double-tap steps to the next stop: from a pinch past the close-up, back to the whole diagram.
            view.doubleTap()
            XCTAssertTrue(wait(zoom, label: "NOT (label BEGINSWITH %@)", ["scale " + String(format: "%.2f", pinched.scale)]), zoom.label)
            let stepped = try XCTUnwrap(viewport(zoom.label))
            XCTAssertNotEqual(stepped.scale, pinched.scale, accuracy: 0.01)
            view.doubleTap()
            XCTAssertTrue(wait(zoom, label: "NOT (label BEGINSWITH %@)", ["scale " + String(format: "%.2f", stepped.scale)]), zoom.label)
            shoot(app, "\(variant)-shapes-double-tapped")
            sleep(1)
            XCTAssertEqual(try builds(app), before, "\(variant): zoom re-ran layout")
            app.terminate()
        }
    }

    @MainActor
    func testAListOfDiagramsScrollsAndRowsPanWithoutFights() throws {
        for variant in ["uikit", "swiftui"] {
            let app = launch(["-variant", variant, "-screen", "list"])
            let first = app.staticTexts["title:\(variant):row0"]
            XCTAssertTrue(first.waitForExistence(timeout: 10), "\(variant): list shown")
            sleep(1)
            shoot(app, "\(variant)-list-top")

            // Row 6 is the wide sample (the list cycles through the 6 samples, then the wide one): a
            // horizontal swipe pans it and leaves the list where it is.
            let wideRow = diagram(app, "\(variant):row6")
            var tries = 0
            var hint = 0
            while !onScreen(wideRow, app) && tries < 8 {
                let found = visibleDiagram(app, variant, from: hint)
                hint = found?.index ?? hint
                dragUp(from: found?.row ?? first, app)
                tries += 1
            }
            XCTAssertTrue(onScreen(wideRow, app), "\(variant): wide row reached")
            let rowTop = wideRow.frame.minY
            let last = app.staticTexts["last-viewport"]
            wideRow.swipeLeft()
            XCTAssertTrue(
                wait(last, label: "label BEGINSWITH %@ AND NOT (label CONTAINS ' x 0 ')", ["\(variant):row6 ·"]), "\(variant): row did not pan: \(last.label)"
            )
            XCTAssertGreaterThan(try XCTUnwrap(viewport(last.label)).x, 0)
            XCTAssertEqual(wideRow.frame.minY, rowTop, accuracy: 2, "\(variant): a horizontal pan scrolled the list")
            shoot(app, "\(variant)-list-row-panned")
            sleep(1)
            let before = try builds(app)

            // Vertical drags that start on a diagram scroll the list, all the way down.
            let end = app.staticTexts["title:\(variant):row29"]
            tries = 0
            while !(end.exists && end.isHittable) && tries < 40 {
                let found = try XCTUnwrap(visibleDiagram(app, variant, from: hint - 1), "\(variant): some diagram is on screen")
                hint = found.index
                let top = found.row.frame.minY
                dragUp(from: found.row, app)
                // Where the list comes to rest: a drag leaves it gliding, and a slow machine's
                // snapshot can come while it does. One that ends at the bottom moves the row less.
                settle(found.row)
                if found.row.exists && !(end.exists && end.isHittable) {
                    XCTAssertLessThan(found.row.frame.minY, top - 50, "\(variant): a vertical drag on \(found.row.identifier) did not scroll the list")
                }
                tries += 1
            }
            XCTAssertTrue(end.exists && end.isHittable, "\(variant): reached the last row")
            XCTAssertFalse(first.isHittable, "\(variant): the first row scrolled away")
            shoot(app, "\(variant)-list-bottom")
            // At most one layout per row on the way down; back up, every row is a cache hit.
            sleep(1)
            let bottom = try builds(app)
            XCTAssertLessThanOrEqual(bottom, before + 30, "\(variant): builds while scrolling down")
            tries = 0
            while !(first.exists && first.isHittable) && tries < 30 {
                app.swipeDown()
                tries += 1
            }
            XCTAssertTrue(first.exists && first.isHittable, "\(variant): back at the top")
            sleep(1)
            XCTAssertEqual(try builds(app), bottom, "\(variant): scrolling back up re-ran layout")
            app.terminate()
        }
    }
}
