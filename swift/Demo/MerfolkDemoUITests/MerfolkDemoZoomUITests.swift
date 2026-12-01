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
    private func diagram(_ app: XCUIApplication, _ key: String) -> XCUIElement {
        app.descendants(matching: .any)["diagram:\(key)"].firstMatch
    }

    /// New content under a finger, as on Android: the rest of the drag does nothing to the new diagram,
    /// which stays at its initial fit until the next drag. The demo gives the wide sample other content
    /// 0.3 s into the drag (`-swapOnDrag`), which goes on for about 3 s more.
    @MainActor
    func testTheRestOfADragDoesNotPanNewContent() throws {
        let app = launch(["-variant", "uikit", "-sample", "wide", "-swapOnDrag", "YES"])
        let zoom = app.staticTexts["zoom:uikit:wide"]
        XCTAssertTrue(wait(zoom, label: "label BEGINSWITH 'scale'", []), "no viewport: \(zoom.label)")
        let rest = try XCTUnwrap(viewport(zoom.label), zoom.label)
        XCTAssertEqual(rest.x, 0)
        let view = diagram(app, "uikit:wide")
        XCTAssertTrue(view.waitForExistence(timeout: 5))
        let frame = view.frame
        let origin = app.coordinate(withNormalizedOffset: .zero)
        let start = origin.withOffset(CGVector(dx: frame.maxX - 20, dy: frame.midY))
        let end = origin.withOffset(CGVector(dx: frame.minX + 20, dy: frame.midY))
        start.press(forDuration: 0.05, thenDragTo: end, withVelocity: XCUIGestureVelocity(100), thenHoldForDuration: 0.3)
        XCTAssertTrue(app.descendants(matching: .any)["node:W"].waitForExistence(timeout: 10), "no new content")
        sleep(1)
        let after = try XCTUnwrap(viewport(zoom.label), zoom.label)
        shoot(app, "uikit-wide-new-content-after-drag")
        XCTAssertEqual(after.x, 0, "the rest of the drag panned the new diagram: \(zoom.label)")
        XCTAssertEqual(after.scale, rest.scale, accuracy: 0.001, "the new diagram rests at its initial fit")
        // The next drag pans it.
        view.swipeLeft()
        XCTAssertTrue(wait(zoom, label: "NOT (label CONTAINS ' x 0 ')", []), "a new drag did not pan: \(zoom.label)")
        app.terminate()
    }

    /// A tap waits for a possible second one after its finger lifts; new content in that time drops it,
    /// as on Android. The demo gives the UIKit wide sample new content, its own diagram under another
    /// content id, as the first tap on it lifts (`-swapOnTap`): node A is in the same place, and the tap
    /// on the last content is not reported on it. The next tap is.
    @MainActor
    func testATapWaitingForADoubleTapGoesWithItsContent() throws {
        let app = launch(["-variant", "uikit", "-sample", "wide", "-swapOnTap", "YES"])
        let lastTap = app.staticTexts["last-tap"]
        let node = app.descendants(matching: .any)["node:A"]
        XCTAssertTrue(node.waitForExistence(timeout: 10))
        XCTAssertTrue(lastTap.waitForExistence(timeout: 5))
        let before = lastTap.label
        node.tap()
        sleep(2)
        XCTAssertEqual(lastTap.label, before, "the tap on the last content was reported on the new content")
        node.tap()
        XCTAssertTrue(wait(lastTap, label: "label CONTAINS %@", [": node:A"]), "the next tap was not reported: \(lastTap.label)")
        app.terminate()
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

    /// A list of 30 diagrams: vertical drags that start on a diagram scroll the list all the way down,
    /// a horizontal drag on the wide row pans it without scrolling the list, a vertical drag on that
    /// row scrolls the list, and coming back up lays nothing out again.
    ///
    /// Every drag is slow enough that the list stops where the finger lifts, with no fling (see
    /// `drag`), and every check reads the list from one snapshot once it holds still, by frames rather
    /// than hit tests.
    @MainActor
    func testAListOfDiagramsScrollsAndRowsPanWithoutFights() throws {
        for variant in ["uikit", "swiftui"] {
            let app = launch(["-variant", variant, "-screen", "list"])
            XCTAssertTrue(app.staticTexts["title:\(variant):row0"].waitForExistence(timeout: 10), "\(variant): list shown")
            shoot(app, "\(variant)-list-top")

            // Row 6 is the wide sample (the list cycles through the 6 samples, then the wide one),
            // brought to the middle of the list by vertical drags on the diagrams above it.
            var frames = try scrollDown(app, variant, toward: 6) { $0.shows($0.diagrams[6]) }
            let wide = try XCTUnwrap(frames.diagrams[6])

            // A horizontal drag on it pans it and leaves the list where it is.
            drag(app, from: CGPoint(x: wide.maxX - 40, y: wide.midY), to: CGPoint(x: wide.minX + 40, y: wide.midY))
            let last = app.staticTexts["last-viewport"]
            XCTAssertTrue(
                wait(last, label: "label BEGINSWITH %@ AND NOT (label CONTAINS ' x 0 ')", ["\(variant):row6 ·"]), "\(variant): row did not pan: \(last.label)"
            )
            let pannedX = try XCTUnwrap(viewport(last.label)).x
            XCTAssertGreaterThan(pannedX, 0)
            frames = try settledFrames(app, variant)
            let panned = try XCTUnwrap(frames.diagrams[6], "\(variant): the wide row left the list")
            XCTAssertEqual(panned.minY, wide.minY, accuracy: 2, "\(variant): a horizontal pan scrolled the list")
            shoot(app, "\(variant)-list-row-panned")
            let before = try steadyBuilds(app)

            // The reverse: a vertical drag on the row it panned scrolls the list (and, if the row is still
            // the last to report its viewport, leaves it where it was panned to).
            let length = panned.midY - (frames.list.minY + 20)
            drag(app, from: CGPoint(x: panned.midX, y: panned.midY), to: CGPoint(x: panned.midX, y: frames.list.minY + 20))
            let after = try settledFrames(app, variant)
            let moved = panned.minY - (after.diagrams[6]?.minY ?? -.infinity)
            XCTAssertGreaterThanOrEqual(moved, length / 2, "\(variant): a vertical drag of \(Int(length)) pt on the wide row moved the list \(moved) pt")
            let report = last.label
            if report.hasPrefix("\(variant):row6 ·") {
                XCTAssertEqual(try XCTUnwrap(viewport(report)).x, pannedX, "\(variant): a vertical drag panned the wide row: \(report)")
            }

            // Vertical drags that start on a diagram scroll the list, all the way down.
            frames = try scrollDown(app, variant) { $0.shows($0.diagrams[29]) && $0.shows($0.titles[29]) }
            XCTAssertFalse(frames.titles[0].map { $0.maxY > frames.list.minY } ?? false, "\(variant): the first row scrolled away")
            shoot(app, "\(variant)-list-bottom")

            // At most one layout per row on the way down; back up, every row is a cache hit.
            let bottom = try steadyBuilds(app)
            XCTAssertLessThanOrEqual(bottom, before + 30, "\(variant): builds while scrolling down")
            try scrollUp(app, variant)
            XCTAssertEqual(try steadyBuilds(app), bottom, "\(variant): scrolling back up re-ran layout")
            app.terminate()
        }
    }

    /// On a slow machine every row is as tall as its diagram. There, a row the list keeps hidden (one it
    /// prefetched, or one the rows above pushed off screen as their diagrams arrived) gets its diagram
    /// while hidden; a SwiftUI `List` kept such a row at the height it had then, and the diagram was
    /// drawn over the next row's title (CI on GitHub's macOS runners, 2026-11-28). `-slowMainMs` keeps
    /// the demo's main thread busy two thirds of the time, which shows it every run on a fast Mac.
    /// Every snapshot `settledFrames` takes checks the rows' heights. The SwiftUI list only: the UIKit
    /// list's cells passed this before the fix too, and the other list test checks both.
    @MainActor
    func testListRowsAreAsTallAsTheirDiagramsOnASlowMachine() throws {
        for variant in ["swiftui"] {
            let app = launch(["-variant", variant, "-screen", "list", "-slowMainMs", "30"])
            XCTAssertTrue(app.staticTexts["title:\(variant):row0"].waitForExistence(timeout: 20), "\(variant): list shown")
            let frames = try scrollDown(app, variant) { $0.shows($0.diagrams[29]) && $0.shows($0.titles[29]) }
            XCTAssertEqual(frames.overlaps, [], "\(variant): a row is shorter than its diagram")
            shoot(app, "\(variant)-slow-list-bottom")
            app.terminate()
        }
    }

    /// The list screen as one snapshot of the app shows it: the screen, the list, and each row's title
    /// and diagram by row index. One query for all of it: an element lookup per row is one query each.
    private struct ListFrames: Equatable {
        var screen: CGRect
        var list: CGRect
        var titles: [Int: CGRect] = [:]
        var diagrams: [Int: CGRect] = [:]

        /// Whether `frame` is all inside the list.
        func shows(_ frame: CGRect?) -> Bool {
            guard let f = frame, f.height > 0 else { return false }
            return f.minY >= list.minY - 1 && f.maxY <= list.maxY + 1
        }

        /// The part of the list a touch can start in: clear of the home indicator at the bottom.
        var reachableMaxY: CGFloat { min(list.maxY, screen.maxY - 60) - 20 }

        /// Rows whose diagram reaches into the next row's title: a row shorter than its diagram.
        var overlaps: [String] {
            diagrams.keys.sorted().compactMap { row in
                guard let d = diagrams[row], let next = titles[row + 1], d.minY < next.minY, d.maxY > next.minY + 1 else { return nil }
                return "row \(row)'s diagram \(d) reaches row \(row + 1)'s title \(next)"
            }
        }
    }

    @MainActor
    private func listFrames(_ app: XCUIApplication, _ variant: String) throws -> ListFrames {
        let root = try app.snapshot()
        var list: CGRect?
        var titles: [Int: CGRect] = [:]
        var diagrams: [Int: CGRect] = [:]
        let title = "title:\(variant):row"
        let diagram = "diagram:\(variant):row"
        var stack: [any XCUIElementSnapshot] = [root]
        while let element = stack.popLast() {
            let id = element.identifier
            if id.hasPrefix(diagram), let row = Int(id.dropFirst(diagram.count)) {
                diagrams[row] = element.frame  // not its nodes
                continue
            }
            if id.hasPrefix(title), let row = Int(id.dropFirst(title.count)) {
                titles[row] = element.frame
                continue
            }
            if id == "list" && list == nil {
                // The outermost one (an element comes before its descendants).
                list = element.frame
            }
            stack.append(contentsOf: element.children)
        }
        let listFrame = try XCTUnwrap(list, "\(variant): no element \"list\" on screen")
        return ListFrames(screen: root.frame, list: listFrame, titles: titles, diagrams: diagrams)
    }

    /// The list's frames once they hold still: the same in every snapshot for 0.3 s (about 18
    /// frames), up to 10 s. After a slow drag, that is the first snapshots.
    @MainActor
    private func settledFrames(_ app: XCUIApplication, _ variant: String) throws -> ListFrames {
        var last = try listFrames(app, variant)
        var since = Date()
        let deadline = Date().addingTimeInterval(10)
        while Date() < deadline {
            usleep(100_000)
            let now = try listFrames(app, variant)
            if now != last {
                last = now
                since = Date()
            } else if Date().timeIntervalSince(since) >= 0.3 {
                break
            }
        }
        // Every row as tall as its diagram, whichever rows are on screen.
        XCTAssertEqual(last.overlaps, [], "\(variant): a row is shorter than its diagram")
        return last
    }

    /// A drag from `from` to `to` at an even 300 pt/s: what it moves follows the finger and stops
    /// where it lifts. On iOS 26.2 a list flings on from a lift at 500 pt/s or more (a 300 pt drag
    /// moved it 450 to 700 pt) whether or not the finger holds still first, and not at 400 or less
    /// (290 pt: the drag less the touch slop). With `fling`, it moves at 10,000 pt/s and the list
    /// glides on, as far as it will.
    @MainActor
    private func drag(_ app: XCUIApplication, from: CGPoint, to: CGPoint, fling: Bool = false) {
        let origin = app.coordinate(withNormalizedOffset: .zero)
        let start = origin.withOffset(CGVector(dx: from.x, dy: from.y))
        let end = origin.withOffset(CGVector(dx: to.x, dy: to.y))
        start.press(forDuration: 0.05, thenDragTo: end, withVelocity: XCUIGestureVelocity(fling ? 10000 : 300), thenHoldForDuration: 0)
    }

    /// Where to start an upward drag on a diagram so that it can be long: the lowest point 20 pt
    /// inside some diagram, below the top 30% of the list.
    private func dragStart(_ frames: ListFrames) -> (row: Int, point: CGPoint)? {
        let top = frames.list.minY + frames.list.height * 0.3
        var best: (row: Int, point: CGPoint)?
        for (row, f) in frames.diagrams {
            let y = min(f.maxY - 20, frames.reachableMaxY)
            if y >= max(f.minY + 20, top) && y > (best?.point.y ?? 0) {
                best = (row, CGPoint(x: f.midX, y: y))
            }
        }
        return best
    }

    /// Drags the list up from diagrams until `done`, each drag at most the list's height (so no row
    /// passes by between two snapshots) and ending no higher than 100 pt below the top of the
    /// screen. Toward a row, no further than brings the lowest row in the snapshot to the middle of
    /// the list until the row is there, then as far as brings it to the middle. Each drag must move
    /// the list by at least half its length, or half the way to the last row's end if that is less.
    @MainActor
    private func scrollDown(
        _ app: XCUIApplication, _ variant: String, toward target: Int? = nil, until done: (ListFrames) -> Bool
    ) throws -> ListFrames {
        var frames = try settledFrames(app, variant)
        var drags = 0
        while !done(frames) && drags < 40 {
            drags += 1
            let start = try XCTUnwrap(dragStart(frames), "\(variant): no diagram to start a drag on: \(frames)")
            var endY = max(frames.screen.minY + 100, start.point.y - frames.list.height)
            if let target {
                let toGo = frames.diagrams[target].map { $0.midY - frames.list.midY }
                    ?? frames.diagrams.values.map { $0.maxY - frames.list.midY }.max() ?? 0
                endY = max(endY, start.point.y - toGo)
            }
            endY = min(endY, start.point.y - 60)
            drag(app, from: start.point, to: CGPoint(x: start.point.x, y: endY))
            let after = try settledFrames(app, variant)
            let before = frames.diagrams[start.row] ?? .zero
            let moved = before.minY - (after.diagrams[start.row]?.minY ?? -.infinity)
            let length = start.point.y - endY
            let left = frames.diagrams[29].map { $0.maxY - frames.list.maxY } ?? .infinity
            XCTAssertGreaterThanOrEqual(
                moved, min(length, left) / 2,
                "\(variant): a vertical drag of \(Int(length)) pt on row \(start.row)'s diagram moved the list \(moved) pt"
                    + " (diagram \(before) -> \(String(describing: after.diagrams[start.row])),"
                    + " next title \(String(describing: after.titles[start.row + 1])))"
            )
            if let target, after.diagrams[target] == nil, let first = after.diagrams.keys.min(), first > target {
                XCTFail("\(variant): row \(target) went by between two snapshots: rows \(after.diagrams.keys.sorted())")
            }
            frames = after
        }
        XCTAssertTrue(done(frames), "\(variant): 40 drags and not there: \(frames)")
        return frames
    }

    /// Flings the list down until its first row is all in view. How far each fling goes does not
    /// matter: the way back up only has to show every row again.
    @MainActor
    private func scrollUp(_ app: XCUIApplication, _ variant: String) throws {
        var frames = try settledFrames(app, variant)
        var flings = 0
        while !frames.shows(frames.titles[0]) && flings < 40 {
            flings += 1
            let x = frames.list.midX
            drag(app, from: CGPoint(x: x, y: frames.list.minY + 20), to: CGPoint(x: x, y: frames.reachableMaxY), fling: true)
            frames = try settledFrames(app, variant)
        }
        XCTAssertTrue(frames.shows(frames.titles[0]), "\(variant): back at the top: rows \(frames.diagrams.keys.sorted())")
    }

    /// The debug counters' builds once they hold still for 1.5 s, up to 20 s: the label updates every
    /// 0.25 s, and a row's layout runs off the main thread after the row appears.
    @MainActor
    private func steadyBuilds(_ app: XCUIApplication) throws -> Int {
        let counters = app.staticTexts["debug-counters"]
        var last = try Counters(counters.label).builds
        var since = Date()
        let deadline = Date().addingTimeInterval(20)
        while Date() < deadline {
            usleep(250_000)
            let now = try Counters(counters.label).builds
            if now != last {
                last = now
                since = Date()
            } else if Date().timeIntervalSince(since) >= 1.5 {
                break
            }
        }
        return last
    }
}
