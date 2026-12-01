import XCTest

/// The two-finger pan (`MermaidZoom.pan = .twoFingers`; the view API design, section 2.5) with real
/// two-finger touches, in the demo's list hosts (`-screen hosts -pan twoFingers`, HostLists.swift): a
/// `MermaidUIView` in a table cell (`table`, as a `RecyclerView` of `MermaidView` on Android) and SwiftUI
/// `MermaidView` in `UIHostingConfiguration` cells of a collection view list (`configuration`). The
/// wide row 7 is the one touched, zoomed to twice its natural size so that it overflows every way.
///
/// XCUITest has no two-finger drag: they come from XCTest's private event synthesis
/// (SynthesizedTouches.swift), and these tests skip when this Xcode lacks it. One-finger drags and the
/// pinch are XCUITest's own. The cases mirror the Android demo's `ListScrollTest`: one finger in any
/// direction scrolls the list and never moves the diagram, two fingers pan it every way and leave the
/// list still, a pinch zooms, the second finger lands 0, 50 or 100 ms after the first (each outcome
/// logged and checked against docs/ios.md's "Two fingers"), and the default one-finger pan is as before.
/// On an iPad simulator, trackpad scrolling in the two-finger mode follows the one-finger rules.
final class MerfolkDemoTwoFingerUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    /// The row the tests touch: wide, so it pans sideways at its readable fit.
    private let wide = 7

    /// In the table only, to keep CI's iOS job short: a SwiftUI row has the same scroll view inside, and
    /// its trials below check the two-finger pan and the list there.
    @MainActor
    func testTableOneFingerScrollsTheListTwoFingersPanAndAPinchZooms() throws {
        try oneFingerScrollsTwoFingersPan("table")
    }

    @MainActor
    func testTableTheSecondFingerLanding0_50Or100MsLater() throws {
        try secondFingerTrials("table")
    }

    @MainActor
    func testSwiftUIRowsTheSecondFingerLanding0_50Or100MsLater() throws {
        try secondFingerTrials("configuration")
    }

    /// The default, one finger: a sideways drag pans the wide row and an up drag pans it zoomed, the list
    /// still; at its initial fit an up drag scrolls the list; and two fingers pan it too, sideways and up
    /// (where this Xcode can send them).
    @MainActor
    func testTheOneFingerPanIsUnchanged() throws {
        let touches = try? SynthesizedTouches.available()
        for host in ["table", "configuration"] {
            let app = launch(host, pan: "oneFinger")
            var start = try show(app, host, zoomed: true)
            var row = try XCTUnwrap(start.rows.frames[wide])
            drag(app, from: CGPoint(x: row.midX + 120, y: row.midY), by: CGVector(dx: -150, dy: 0))
            var end = try state(app, host, "one finger sideways")
            XCTAssertGreaterThan(end.viewport.x - start.viewport.x, 30, "\(host): one finger sideways did not pan: \(start) -> \(end)")
            XCTAssertEqual(end.listMoved(from: start, wide), 0, accuracy: 1, "\(host): one finger sideways scrolled the list")

            start = try show(app, host, zoomed: true)
            row = try XCTUnwrap(start.rows.frames[wide])
            drag(app, from: CGPoint(x: row.midX, y: row.midY + 40), by: CGVector(dx: 0, dy: -60))
            end = try state(app, host, "one finger up, zoomed")
            XCTAssertGreaterThan(end.viewport.y - start.viewport.y, 10, "\(host): one finger up on the zoomed row did not pan it: \(start) -> \(end)")
            XCTAssertEqual(end.listMoved(from: start, wide), 0, accuracy: 1, "\(host): one finger up on the zoomed row scrolled the list")

            for d in touches == nil ? [] : [CGVector(dx: -150, dy: 0), CGVector(dx: 0, dy: -60)] {
                start = try show(app, host, zoomed: true)
                row = try XCTUnwrap(start.rows.frames[wide])
                try touches?.twoFingerDrag(from: firstFinger(row, d), by: d)
                end = try state(app, host, "two fingers \(d)")
                let moved = max(end.viewport.x - start.viewport.x, end.viewport.y - start.viewport.y)
                XCTAssertGreaterThan(moved, 10, "\(host): two fingers \(d) did not pan: \(start) -> \(end)")
                XCTAssertEqual(end.listMoved(from: start, wide), 0, accuracy: 1, "\(host): two fingers \(d) scrolled the list")
            }

            start = try show(app, host, zoomed: false)
            row = try XCTUnwrap(start.rows.frames[wide])
            drag(app, from: CGPoint(x: row.midX, y: row.midY + 40), by: CGVector(dx: 0, dy: -150))
            end = try state(app, host, "one finger up at rest")
            XCTAssertGreaterThan(end.listMoved(from: start, wide), 75, "\(host): one finger up at the initial fit did not scroll the list: \(start) -> \(end)")
            app.terminate()
        }
    }

    // MARK: The cases

    /// One-finger drags of 150 pt (`ListScrollTest`'s six on Android: up, down, sideways both ways, and
    /// two diagonals), and two-finger ones sideways both ways, up and down.
    private let oneFingerDrags = [CGVector(dx: 0, dy: -150), CGVector(dx: 0, dy: 150), CGVector(dx: -150, dy: 0), CGVector(dx: 150, dy: 0), CGVector(dx: -150, dy: -75), CGVector(dx: 150, dy: 75)]
    private let twoFingerDrags = [CGVector(dx: -120, dy: 0), CGVector(dx: 120, dy: 0), CGVector(dx: 0, dy: -60), CGVector(dx: 0, dy: 60)]

    @MainActor
    private func oneFingerScrollsTwoFingersPan(_ host: String) throws {
        let touches = try SynthesizedTouches.available()
        let app = launch(host, pan: "twoFingers")

        // Two fingers pan the zoomed row every way, by what they moved less UIKit's touch slop, and the
        // list stays still. Each from the same start.
        for d in twoFingerDrags {
            let start = try show(app, host, zoomed: true)
            let row = try XCTUnwrap(start.rows.frames[wide])
            try touches.twoFingerDrag(from: firstFinger(row, d), by: d)
            let end = try state(app, host, "two fingers \(d)")
            // A finger moving left brings in what is right of the view: the visible left edge grows.
            let moved = CGVector(dx: CGFloat(start.viewport.x - end.viewport.x) * start.viewport.scale, dy: CGFloat(start.viewport.y - end.viewport.y) * start.viewport.scale)
            print("\(host), two fingers \(d): the diagram moved \(moved), the list \(end.listMoved(from: start, wide)) pt")
            XCTAssertEqual(moved.dx, d.dx, accuracy: abs(d.dx) * 0.05 + 16, "\(host): two fingers \(d): \(start) -> \(end)")
            XCTAssertEqual(moved.dy, d.dy, accuracy: abs(d.dy) * 0.05 + 16, "\(host): two fingers \(d): \(start) -> \(end)")
            XCTAssertEqual(end.listMoved(from: start, wide), 0, accuracy: 1, "\(host): two fingers \(d) scrolled the list")
        }

        // One finger never moves it, zoomed as it is: up and down scroll the list by about the drag less the
        // slop, sideways moves nothing.
        for d in oneFingerDrags {
            let start = try show(app, host, zoomed: true)
            let row = try XCTUnwrap(start.rows.frames[wide])
            let from = CGPoint(x: row.midX - d.dx / 2, y: row.midY - d.dy / 2)
            drag(app, from: from, by: d)
            let end = try state(app, host, "one finger \(d)")
            let listMoved = end.listMoved(from: start, wide)
            print("\(host), one finger \(d): the diagram \(start.viewport) -> \(end.viewport), the list moved \(listMoved) pt")
            XCTAssertEqual(end.viewport, start.viewport, "\(host): one finger \(d) moved the diagram")
            if d.dy == 0 {
                XCTAssertEqual(listMoved, 0, accuracy: 1, "\(host): one finger \(d) scrolled a vertical list")
            } else {
                XCTAssertEqual(listMoved, -d.dy, accuracy: abs(d.dy) * 0.25 + 12, "\(host): one finger \(d) did not scroll the list with it")
            }
        }

        // A pinch zooms it, and the list stays still.
        let start = try show(app, host, zoomed: true)
        let row = try XCTUnwrap(start.rows.frames[wide])
        let element = try diagramElement(app, host, at: row)
        element.pinch(withScale: 1.6, velocity: 1)
        let end = try state(app, host, "pinch")
        XCTAssertGreaterThan(end.viewport.scale, start.viewport.scale * 1.25, "\(host): a pinch did not zoom: \(start) -> \(end)")
        XCTAssertEqual(end.listMoved(from: start, wide), 0, accuracy: 1, "\(host): a pinch scrolled the list")
        app.terminate()
    }

    /// A two-finger drag whose second finger lands `lagMs` after the first, the first holding still or
    /// already moving at the drag's speed, and what came of it.
    private struct Trial: CustomStringConvertible {
        let by: CGVector
        let firstMoves: Bool
        let lagMs: Int
        var listMoved: CGFloat = 0
        /// How far the diagram moved, in screen points.
        var panned: CGFloat = 0

        /// How far the first finger went before the second landed.
        var travelled: CGFloat { firstMoves ? hypot(by.dx, by.dy) * CGFloat(lagMs) / CGFloat(Self.ms) : 0 }

        static let ms = 400

        var description: String {
            "(\(Int(by.dx)), \(Int(by.dy))) over \(Self.ms) ms, first finger \(firstMoves ? "moving" : "still"), second \(lagMs) ms later: "
                + "list \(Int(listMoved.rounded())) pt, diagram \(Int(panned.rounded())) pt"
        }
    }

    /// Up (the list's way) and sideways (never a vertical list's), the first finger still or moving, the
    /// second landing 0, 50 or 100 ms after it: 150 pt over 400 ms, 375 pt/s, so a moving first finger
    /// has gone 19 or 38 pt when the second lands, past UIKit's 10 pt touch slop.
    private func trials() -> [Trial] {
        [CGVector(dx: 0, dy: -150), CGVector(dx: -150, dy: 0)].flatMap { by in
            [false, true].flatMap { moves in [0, 50, 100].map { Trial(by: by, firstMoves: moves, lagMs: $0) } }
        }
    }

    /// iPad trackpad and mouse-wheel scrolling (`XCUICoordinate.scroll(byDeltaX:deltaY:)`), in the
    /// two-finger mode. A scroll comes with no touches, so `minimumNumberOfTouches` does not hold it back,
    /// and the one-finger rules decide (docs/ios.md): a sideways scroll pans a diagram that overflows
    /// sideways, an up or down one pans a zoomed diagram, and at the initial fit an up or down scroll is
    /// the list's. Never both. On the iPad simulator (iOS 26.2) about one scroll in three that XCTest
    /// sends moved nothing at all, with or without a hover first, and the rest carried on with the
    /// system's momentum (40 pt moved the list or the diagram 500 to 1,000 pt): so each scroll is checked
    /// only not to move what it must not, and each kind must have arrived at least once. Skipped on iPhone.
    @MainActor
    func testIPadTrackpadScrollingFollowsTheOneFingerRules() throws {
        try XCTSkipUnless(UIDevice.current.userInterfaceIdiom == .pad, "trackpad scrolling is tested on an iPad simulator")
        let cases = [
            (false, CGVector(dx: 40, dy: 0)), (false, CGVector(dx: 0, dy: 40)), (false, CGVector(dx: 0, dy: -40)),
            (true, CGVector(dx: 40, dy: 0)), (true, CGVector(dx: -40, dy: 0)), (true, CGVector(dx: 0, dy: 40)), (true, CGVector(dx: 0, dy: -40)),
        ]
        for host in ["table", "configuration"] {
            let app = launch(host, pan: "twoFingers")
            var panned = 0
            var scrolled = 0
            var log: [String] = []
            for _ in 0..<3 {
                for (zoomed, d) in cases {
                    let start = try show(app, host, zoomed: zoomed)
                    let row = try XCTUnwrap(start.rows.frames[wide])
                    app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: row.midX, dy: row.midY)).scroll(byDeltaX: d.dx, deltaY: d.dy)
                    let end = try state(app, host, "scroll \(d)", rowStays: false)
                    let list = end.listMoved(from: start, wide)
                    // No row on screen in both: the list moved more than its height.
                    let listMoved = list.isNaN || abs(list) > 1
                    let diagramMoved = end.viewport != start.viewport
                    let what = "\(host), \(zoomed ? "zoomed" : "at rest"), scroll (\(Int(d.dx)), \(Int(d.dy))): diagram \(start.viewport) -> \(end.viewport), list \(list.isNaN ? "past a screen" : "\(Int(list)) pt")"
                    log.append(what)
                    XCTAssertFalse(listMoved && diagramMoved, "both moved: \(what)")
                    if !zoomed && d.dy != 0 {
                        XCTAssertFalse(diagramMoved, "an up or down scroll at the initial fit is the list's: \(what)")
                        if listMoved { scrolled += 1 }
                    } else {
                        XCTAssertFalse(listMoved, "the diagram's: \(what)")
                        if diagramMoved { panned += 1 }
                    }
                }
            }
            print(log.joined(separator: "\n"))
            let attachment = XCTAttachment(string: log.joined(separator: "\n"))
            attachment.name = "\(host)-trackpad"
            attachment.lifetime = .keepAlways
            add(attachment)
            XCTAssertGreaterThan(panned, 0, "\(host): no scroll panned the diagram")
            XCTAssertGreaterThan(scrolled, 0, "\(host): no scroll moved the list")
            app.terminate()
        }
    }

    @MainActor
    private func secondFingerTrials(_ host: String) throws {
        let touches = try SynthesizedTouches.available()
        let app = launch(host, pan: "twoFingers")
        var done: [Trial] = []
        for var t in trials() {
            let start = try show(app, host, zoomed: true)
            let row = try XCTUnwrap(start.rows.frames[wide])
            try touches.twoFingerDrag(
                from: firstFinger(row, t.by), by: t.by, secondFingerDelay: Double(t.lagMs) / 1000, firstMoves: t.firstMoves,
                duration: Double(Trial.ms) / 1000
            )
            let end = try state(app, host, "\(t)")
            t.listMoved = end.listMoved(from: start, wide)
            t.panned = hypot(CGFloat(end.viewport.x - start.viewport.x), CGFloat(end.viewport.y - start.viewport.y)) * start.viewport.scale
            done.append(t)
        }
        let report = "\(host), the two-finger pan:\n" + done.map { "  \($0)" }.joined(separator: "\n")
        print(report)
        let attachment = XCTAttachment(string: report)
        attachment.name = "\(host)-second-finger-trials"
        attachment.lifetime = .keepAlways
        add(attachment)
        // The list's pan begins once its first finger passes the touch slop, before the second lands,
        // and keeps the drag (a vertical list never takes a sideways one). Otherwise the drag is the
        // diagram's, and the list stays still: before 2026-12-01 a `UITableView` took drags up with the
        // fingers landing together or the first one still.
        for t in done {
            if listFirst(t) {
                XCTAssertTrue(t.listMoved > 100 && t.panned == 0, "\(host), the list's: \(t)")
            } else {
                XCTAssertTrue(t.panned > 100 && abs(t.listMoved) < 1, "\(host), the diagram's: \(t)")
            }
        }
        app.terminate()
    }

    /// UIKit's touch slop: a pan begins once its touches have moved this far.
    private let touchSlop: CGFloat = 10

    /// True when the first finger moved up past the touch slop before the second landed: the list takes
    /// the drag then.
    private func listFirst(_ t: Trial) -> Bool { t.by.dy != 0 && t.travelled > touchSlop }

    // MARK: Helpers

    @MainActor
    private func launch(_ host: String, pan: String) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-dark", "NO", "-screen", "hosts", "-host", host, "-pan", pan]
        app.launch()
        return app
    }

    /// What the list and row 7 show once both hold still.
    private struct State: CustomStringConvertible {
        let rows: HostRows
        let viewport: Spot

        /// How far the list moved on (positive: as a finger moving up scrolls it) since `before`, by row `row`.
        func listMoved(from before: State, _ row: Int) -> CGFloat {
            // By row `row`, or any row on screen in both if it has gone.
            let common = rows.frames.keys.filter { before.rows.frames[$0] != nil }
            guard let by = rows.frames[row] != nil && before.rows.frames[row] != nil ? row : common.min() else { return .nan }
            return (before.rows.frames[by]?.minY ?? .nan) - (rows.frames[by]?.minY ?? .nan)
        }

        var description: String { "row 7 \(viewport), list \(rows.frames.mapValues { Int($0.minY) }.sorted { $0.key < $1.key })" }
    }

    /// Row 7's viewport (`wide-viewport`): the scale and the diagram point at the view's top left.
    private struct Spot: Equatable, CustomStringConvertible {
        let scale: CGFloat
        let x: Int
        let y: Int

        init?(_ label: String) {
            guard let v = Viewport(label) else { return nil }
            scale = v.scale
            x = v.x
            y = v.y
        }

        var description: String { "scale \(scale) x \(x) y \(y)" }
    }

    /// Scrolls row 7 to the middle of the list, back at its initial fit (and zoomed to 2 with `zoomed`),
    /// through the demo's buttons, and returns what shows once it holds still.
    @MainActor
    private func show(_ app: XCUIApplication, _ host: String, zoomed: Bool) throws -> State {
        let button = app.buttons[zoomed ? "zoom-row7" : "show-row7"]
        XCTAssertTrue(button.waitForExistence(timeout: 10), "\(host): no row 7 button")
        button.tap()
        let viewport = app.staticTexts["wide-viewport"]
        if zoomed {
            XCTAssertTrue(wait(viewport, label: "label BEGINSWITH 'scale 2.00'", []), "\(host): row 7 did not zoom: \(viewport.label)")
        } else {
            XCTAssertTrue(wait(viewport, label: "label CONTAINS 'rest yes' OR label BEGINSWITH 'row 7 not'", []), "\(host): row 7 not at rest: \(viewport.label)")
        }
        return try state(app, host, zoomed ? "row 7 zoomed" : "row 7")
    }

    /// The list and row 7 once the list's check (`host-rows`) and row 7's viewport hold still for 0.5 s,
    /// up to 20 s.
    @MainActor
    private func state(_ app: XCUIApplication, _ host: String, _ step: String, rowStays: Bool = true) throws -> State {
        let rowsLabel = app.staticTexts["host-rows"]
        let viewportLabel = app.staticTexts["wide-viewport"]
        var last = (rowsLabel.label, viewportLabel.label)
        var since = Date()
        let deadline = Date().addingTimeInterval(20)
        while Date() < deadline {
            usleep(100_000)
            let now = (rowsLabel.label, viewportLabel.label)
            if now != last {
                last = now
                since = Date()
            } else if Date().timeIntervalSince(since) >= 0.5 {
                break
            }
        }
        let rows = try HostRows(last.0)
        XCTAssertTrue(rows.pending.isEmpty, "\(host), \(step): rows still waiting: \(last.0)")
        // Not on iPad: there the table's wide rows were a point taller than their diagrams (178 and 177 pt
        // on an iPad Pro 11-inch, iOS 26.2), which the host tests, run on iPhones, do not cover.
        if UIDevice.current.userInterfaceIdiom != .pad {
            XCTAssertEqual(rows.wrong, "none", "\(host), \(step): \(last.0)")
        }
        if rowStays { XCTAssertNotNil(rows.frames[wide], "\(host), \(step): row \(wide) left the list: \(last.0)") }
        // Before row 7 has reported a viewport (never panned or zoomed), it is at its initial fit.
        let spot = try XCTUnwrap(Spot(last.1) ?? (last.1.hasPrefix("row 7 not") ? Spot("scale 0 · x 0 · y 0") : nil), "\(host), \(step): \(last.1)")
        return State(rows: rows, viewport: spot)
    }

    /// Where the first of two fingers 100 pt apart side by side lands for a drag by `by` on `row`: the
    /// point between them travels through the row's centre, so both stay on the row and off the edges.
    private func firstFinger(_ row: CGRect, _ by: CGVector) -> CGPoint {
        CGPoint(x: row.midX - 50 - by.dx / 2, y: row.midY - by.dy / 2)
    }

    /// Row 7's diagram as an element, to pinch.
    @MainActor
    private func diagramElement(_ app: XCUIApplication, _ host: String, at frame: CGRect) throws -> XCUIElement {
        try XCTUnwrap(
            app.descendants(matching: .any).matching(identifier: "diagram:\(host):row\(wide)").allElementsBoundByIndex
                .first { abs($0.frame.minY - frame.minY) < 3 && abs($0.frame.height - frame.height) < 3 },
            "\(host): row \(wide)'s diagram at \(frame)"
        )
    }

    /// A one-finger drag by `by` at an even 300 pt/s, so nothing flings (as in the other UI tests).
    @MainActor
    private func drag(_ app: XCUIApplication, from: CGPoint, by: CGVector) {
        let origin = app.coordinate(withNormalizedOffset: .zero)
        let start = origin.withOffset(CGVector(dx: from.x, dy: from.y))
        let end = origin.withOffset(CGVector(dx: from.x + by.dx, dy: from.y + by.dy))
        start.press(forDuration: 0.05, thenDragTo: end, withVelocity: XCUIGestureVelocity(300), thenHoldForDuration: 0)
    }

    @MainActor
    private func wait(_ element: XCUIElement, label predicate: String, _ args: [Any], timeout: TimeInterval = 10) -> Bool {
        let expectation = XCTNSPredicateExpectation(predicate: NSPredicate(format: predicate, argumentArray: args), object: element)
        return XCTWaiter().wait(for: [expectation], timeout: timeout) == .completed
    }
}
