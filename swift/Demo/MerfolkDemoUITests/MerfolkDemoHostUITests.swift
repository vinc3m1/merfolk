import XCTest

/// merfolk's views in three list hosts apps build besides SwiftUI's `List` and `LazyVStack`, with real
/// touches (the demo's `-screen hosts`, HostLists.swift): SwiftUI `MermaidView` in `UIHostingConfiguration`
/// cells of a collection view list, `MermaidUIView` in docs/ios.md's self-sizing table cell, and SwiftUI
/// `MermaidView` in a `UIHostingController` in a table cell. In each:
///
/// - row 0 grows as a streamed diagram grows;
/// - vertical drags that start on a diagram scroll the list to the wide row 7, a sideways drag pans it and
///   leaves the list where it is, and a pinch zooms it and leaves the list where it is;
/// - zoomed in, a vertical drag pans the diagram, and once it is at its edge the next drag scrolls the list;
/// - flung to the bottom and back to the top, so cells are reused and rows get their diagrams while hidden.
///
/// Every time the list holds still, every row on screen must be as tall as its diagram and inside its
/// cell, and no cell may ever have shown another row's diagram: the app checks its own views five times a
/// second and the test reads what it found (`host-rows`). Frames come from there too, not from a snapshot
/// of the app: a table keeps the cells it is not showing, and snapshots list them at stale frames.
///
/// Before 2026-11-29 the table hosts drew a wide row blank and could not pan or zoom it (a table sizes a
/// cell to zero for a moment), and docs/ios.md's table recipe made UIKit report an inconsistency and the
/// table jump. SwiftUI sizing under a bounded height proposal (the view API design, section 3.4) must keep
/// these rows as tall as their diagrams.
final class MerfolkDemoHostUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    @MainActor
    func testUIHostingConfigurationRowsFitStreamAndPan() throws {
        try checkHost("configuration")
    }

    @MainActor
    func testTableRowsFromTheIOSGuideFitStreamAndPan() throws {
        try checkHost("table")
    }

    @MainActor
    func testUIHostingControllerRowsFitStreamAndPan() throws {
        try checkHost("controller")
    }

    // A tap on empty space and a long press (the view API design, section 3.1).

    /// With no `onLongPress` the diagram has no long press of its own, so the host's context menu opens on
    /// a hold: a `UIContextMenuInteraction` on a table cell (`table`) and SwiftUI's `.contextMenu` on the
    /// diagram (`configuration`).
    @MainActor
    func testTheHostsContextMenuOpensOnADiagramWithNoOnLongPress() throws {
        for host in ["table", "configuration"] {
            let app = XCUIApplication()
            app.launchArguments = ["-dark", "NO", "-screen", "hosts", "-host", host, "-presses", "menu"]
            app.launch()
            let rows = try settled(app, host)
            let row = try XCTUnwrap(rows.frames[1], "\(host): row 1 on screen")
            let origin = app.coordinate(withNormalizedOffset: .zero)
            origin.withOffset(CGVector(dx: row.midX, dy: row.midY)).press(forDuration: 1.5)
            let copy = app.buttons["Copy source"]
            XCTAssertTrue(copy.waitForExistence(timeout: 5), "\(host): the context menu did not open")
            shoot(app, "\(host)-context-menu")
            copy.tap()
            let log = app.staticTexts["press-log"]
            XCTAssertTrue(wait(log, label: "label BEGINSWITH %@", ["1 menu copy \(host):row1 "]), "\(host): \(log.label)")
            app.terminate()
        }
    }

    /// With `onLongPress`, a hold on the wide row 1 is a long press, and a drag after it, sideways or up,
    /// neither pans the diagram nor scrolls the list; the same drags without the hold do.
    @MainActor
    func testALongPressThenADragNeitherPansTheDiagramNorScrollsTheList() throws {
        for host in ["table", "configuration"] {
            let app = XCUIApplication()
            app.launchArguments = ["-dark", "NO", "-screen", "hosts", "-host", host, "-presses", "handlers"]
            app.launch()
            var rows = try settled(app, host)
            let row = try XCTUnwrap(rows.frames[1], "\(host): row 1 on screen")
            let log = app.staticTexts["press-log"]
            // Where row 1 rests, once it has said.
            XCTAssertTrue(wait(log, label: "label CONTAINS 'row 1 scale'", []), "\(host): \(log.label)")
            let rest = try XCTUnwrap(log.label.components(separatedBy: "row 1 ").last)
            let origin = app.coordinate(withNormalizedOffset: .zero)
            let start = CGPoint(x: row.maxX - 40, y: row.midY)
            let sideways = CGPoint(x: row.minX + 40, y: row.midY)
            let up = CGPoint(x: start.x, y: max(row.midY - 250, rows.list.minY + 20))
            for (count, (end, name)) in [(sideways, "sideways"), (up, "up")].enumerated().map({ ($0.offset + 1, $0.element) }) {
                origin.withOffset(CGVector(dx: start.x, dy: start.y)).press(
                    forDuration: 1.5, thenDragTo: origin.withOffset(CGVector(dx: end.x, dy: end.y)), withVelocity: XCUIGestureVelocity(300),
                    thenHoldForDuration: 0
                )
                XCTAssertTrue(wait(log, label: "label BEGINSWITH %@", ["\(count) long \(host):row1: "]), "\(host), \(name): no long press: \(log.label)")
                rows = try settled(app, host, "long press then a drag \(name)")
                let after = try XCTUnwrap(rows.frames[1], "\(host): row 1 left the list")
                XCTAssertEqual(after.minY, row.minY, accuracy: 2, "\(host): the drag \(name) after a long press scrolled the list")
                XCTAssertEqual(log.label.components(separatedBy: "row 1 ").last, rest, "\(host): the drag \(name) after a long press panned the diagram")
            }
            // The same drags without the hold: sideways pans the diagram, up scrolls the list.
            drag(app, from: start, to: sideways)
            XCTAssertTrue(wait(log, label: "NOT (label ENDSWITH %@)", [rest]), "\(host): a drag did not pan row 1: \(log.label)")
            drag(app, from: start, to: up)
            rows = try settled(app, host, "a drag up")
            XCTAssertLessThan(rows.frames[1]?.minY ?? -.infinity, row.minY - 50, "\(host): a drag up did not scroll the list")
            app.terminate()
        }
    }

    /// The row the gesture checks use: wide, so it pans sideways at its readable fit.
    private let wide = 7

    @MainActor
    private func checkHost(_ host: String) throws {
        let app = XCUIApplication()
        app.launchArguments = ["-dark", "NO", "-screen", "hosts", "-host", host, "-watchDrags", "YES"]
        app.launch()
        let label = app.staticTexts["host-rows"]
        XCTAssertTrue(wait(label, label: "label CONTAINS ' 0='", []), "\(host): row 0 shown: \(label.label)")

        // Row 0 streams from one box to five over four partial steps, then completes; the row stays as
        // tall as its diagram at every step (checked as the list settles).
        var rows = try settled(app, host)
        var heights: [Int] = []
        for step in 1...5 {
            app.buttons["stream-row0"].tap()
            let nodes = min(step, 4) + 1
            rows = try settled(app, host, "stream step \(step)") { $0.nodes[0] == nodes }
            heights.append(Int(try XCTUnwrap(rows.frames[0], "\(host): row 0 on screen").height))
        }
        XCTAssertEqual(heights, heights.sorted(), "\(host): the streamed row shrank: \(heights)")
        XCTAssertGreaterThan(heights.last ?? 0, (heights.first ?? 0) + 100, "\(host): the streamed row did not grow: \(heights)")

        // Vertical drags on unzoomed diagrams bring the wide row to the middle of the list.
        rows = try scroll(app, host, toward: wide, from: rows)
        let row = try XCTUnwrap(rows.frames[wide])
        shoot(app, "\(host)-wide-row")

        // A sideways drag pans it, and not the list.
        let viewport = app.staticTexts["wide-viewport"]
        rows = try dragWideRow(
            app, host, "panned", rows, viewport,
            from: CGPoint(x: row.maxX - 40, y: row.midY), to: CGPoint(x: row.minX + 40, y: row.midY)
        )
        XCTAssertTrue(
            wait(viewport, label: "label CONTAINS 'scale' AND NOT (label CONTAINS ' x 0 ')", []), "\(host): a sideways drag did not pan row \(wide): \(viewport.label)"
        )
        let panned = try XCTUnwrap(rows.frames[wide], "\(host): row \(wide) left the list when panned")
        XCTAssertEqual(panned.minY, row.minY, accuracy: 2, "\(host): a sideways drag on row \(wide) scrolled the list")
        let rest = try XCTUnwrap(Viewport(viewport.label), viewport.label)

        // A pinch zooms it, and leaves the list where it is.
        let element = try XCTUnwrap(
            app.descendants(matching: .any).matching(identifier: "diagram:\(host):row\(wide)").allElementsBoundByIndex
                .first { abs($0.frame.minY - panned.minY) < 3 && abs($0.frame.height - panned.height) < 3 },
            "\(host): row \(wide)'s diagram at \(panned)"
        )
        element.pinch(withScale: 3, velocity: 2)
        XCTAssertTrue(
            wait(viewport, label: "label CONTAINS 'rest no' AND NOT (label BEGINSWITH %@)", ["scale " + String(format: "%.2f", rest.scale)]),
            "\(host): a pinch did not zoom row \(wide): \(viewport.label)"
        )
        let zoomed = try XCTUnwrap(Viewport(viewport.label))
        XCTAssertGreaterThan(zoomed.scale, rest.scale * 1.3, "\(host): \(viewport.label)")
        rows = try settled(app, host, "pinched")
        var current = try XCTUnwrap(rows.frames[wide], "\(host): row \(wide) left the list when pinched")
        XCTAssertEqual(current.minY, panned.minY, accuracy: 2, "\(host): a pinch on row \(wide) scrolled the list")
        shoot(app, "\(host)-wide-row-zoomed")

        // Zoomed in, drags up pan the diagram down to its bottom edge; then a drag scrolls the list.
        var ys = [zoomed.y]
        var moves: [Int] = []
        for _ in 0..<8 {
            // Start clear of the horizontal scroll indicator, whose knob can take a touch near the bottom.
            let start = CGPoint(x: current.midX, y: min(current.maxY - 40, rows.reachableMaxY))
            let length = min(120, max(40, start.y - current.minY - 15))
            rows = try dragWideRow(app, host, "zoomed drag", rows, viewport, from: start, to: CGPoint(x: start.x, y: start.y - length))
            let next = try XCTUnwrap(rows.frames[wide], "\(host): row \(wide) left the list")
            let moved = Int((current.minY - next.minY).rounded())
            moves.append(moved)
            ys.append(try XCTUnwrap(Viewport(viewport.label)).y)
            current = next
            if moved > 20 { break }
        }
        XCTAssertGreaterThan(ys[1], ys[0], "\(host): zoomed, a vertical drag did not pan the diagram: y \(ys), list moved \(moves)")
        XCTAssertEqual(moves[0], 0, accuracy: 2, "\(host): zoomed, a vertical drag scrolled the list: y \(ys), list moved \(moves)")
        XCTAssertGreaterThan(moves.last ?? 0, 20, "\(host): at the diagram's edge a vertical drag did not scroll the list: y \(ys), list moved \(moves)")
        XCTAssertEqual(ys[ys.count - 1], ys[ys.count - 2], "\(host): the drag that scrolled the list also panned the diagram: y \(ys), list moved \(moves)")

        // Flung to the bottom and back: rows the list prefetched or reused get their diagrams while
        // hidden, and every stop checks the rows on screen.
        var flings = 0
        while !rows.shows(29) && flings < 12 {
            flings += 1
            fling(app, rows, up: true)
            rows = try settled(app, host, "fling down \(flings)")
        }
        XCTAssertTrue(rows.shows(29), "\(host): \(flings) flings and not at the bottom: rows \(rows.frames.keys.sorted())")
        shoot(app, "\(host)-bottom")
        flings = 0
        while !rows.shows(0) && flings < 12 {
            flings += 1
            fling(app, rows, up: false)
            rows = try settled(app, host, "fling up \(flings)")
        }
        XCTAssertTrue(rows.shows(0), "\(host): \(flings) flings and not back at the top: rows \(rows.frames.keys.sorted())")
        print("\(host): streamed row heights \(heights); zoomed \(rest.scale) -> \(zoomed.scale), drags moved the diagram to y \(ys) and the list \(moves)")
        app.terminate()
    }

    /// In CI #281 SpringBoard processed a drag after lift. A separate pan recognizer on the host
    /// sees a completed drag with no intermediate changes in that case. Repeat once only with that
    /// evidence and no movement. A delivered drag that the diagram ignores still fails the test.
    @MainActor
    private func dragWideRow(
        _ app: XCUIApplication, _ host: String, _ step: String, _ rows: HostRows, _ viewport: XCUIElement,
        from: CGPoint, to: CGPoint
    ) throws -> HostRows {
        let before = viewport.label
        func attempt() throws -> HostRows {
            drag(app, from: from, to: to)
            // The row reports where it settled once it stops. A drag that scrolls the list leaves it unchanged.
            _ = wait(viewport, label: "label != %@", [before], timeout: 2.5)
            return try settled(app, host, step)
        }
        let after = try attempt()
        guard after.missedDrag(since: rows, viewportBefore: before, viewportAfter: viewport.label) else { return after }
        print("\(host), \(step): UIKit delivered no pan changes and nothing moved. Repeating the drag once.")
        let retry = try attempt()
        XCTAssertFalse(
            retry.missedDrag(since: after, viewportBefore: before, viewportAfter: viewport.label),
            "\(host), \(step): two consecutive drags ended without pan changes or movement"
        )
        return retry
    }

    /// The app's check (`host-rows`) once the list holds still and every row on screen has its diagram
    /// or its error, and `until` holds: the same for 0.4 s (two checks), up to 20 s. Then no row on
    /// screen may be shorter or taller than its diagram, and no cell may have shown another row's.
    @MainActor
    private func settled(_ app: XCUIApplication, _ host: String, _ step: String = "launch", until: (HostRows) -> Bool = { _ in true }) throws -> HostRows {
        let label = app.staticTexts["host-rows"]
        var last = try HostRows(label.label)
        var since = Date()
        let deadline = Date().addingTimeInterval(20)
        while Date() < deadline {
            usleep(100_000)
            let now = try HostRows(label.label)
            if now != last {
                last = now
                since = Date()
            } else if Date().timeIntervalSince(since) >= 0.4 && now.pending.isEmpty && until(now) {
                break
            }
        }
        XCTAssertTrue(last.pending.isEmpty && until(last), "\(host), \(step): the list did not settle in 20 s: \(label.label)")
        XCTAssertEqual(last.stale, 0, "\(host), \(step): a cell showed another row's diagram: \(label.label)")
        XCTAssertEqual(last.wrong, "none", "\(host), \(step): a row on screen is not as tall as its diagram: \(label.label)")
        return last
    }

    /// Drags up from unzoomed diagrams until row `target` is all on screen and its middle is above the
    /// list's lower quarter; each drag at most 60% of the list, so no row passes by unseen, and each must
    /// move the list by at least half its length.
    @MainActor
    private func scroll(_ app: XCUIApplication, _ host: String, toward target: Int, from start: HostRows) throws -> HostRows {
        var rows = start
        var drags = 0
        while !(rows.shows(target) && (rows.frames[target]?.midY ?? .infinity) < rows.list.maxY - rows.list.height / 4) && drags < 30 {
            drags += 1
            let begin = try XCTUnwrap(rows.dragStart(), "\(host): no diagram to start a drag on: \(rows)")
            let toGo = rows.frames[target].map { $0.midY - rows.list.midY } ?? .infinity
            let length = max(60, min(rows.list.height * 0.6, toGo, begin.point.y - rows.list.minY - 20))
            drag(app, from: begin.point, to: CGPoint(x: begin.point.x, y: begin.point.y - length))
            let after = try settled(app, host, "drag \(drags)")
            let before = rows.frames[begin.row] ?? .zero
            let moved = before.minY - (after.frames[begin.row]?.minY ?? -.infinity)
            XCTAssertGreaterThanOrEqual(moved, length / 2, "\(host): a vertical drag of \(Int(length)) pt on row \(begin.row)'s diagram moved the list \(moved) pt")
            if after.frames[target] == nil, let first = after.frames.keys.min(), first > target {
                XCTFail("\(host): row \(target) went by between two checks: rows \(after.frames.keys.sorted())")
            }
            rows = after
        }
        XCTAssertTrue(rows.shows(target), "\(host): 30 drags and row \(target) not on screen: \(rows)")
        return rows
    }

    @MainActor
    private func wait(_ element: XCUIElement, label predicate: String, _ args: [Any], timeout: TimeInterval = 10) -> Bool {
        element.waitUntil(predicate, args, timeout: timeout)
    }

    /// A fling of the list, the finger moving `up` (to the rows below) or down, that does not start on the
    /// zoomed wide row: it would pan that instead.
    @MainActor
    private func fling(_ app: XCUIApplication, _ rows: HostRows, up: Bool) {
        let (top, bottom) = (rows.list.minY + 20, rows.reachableMaxY)
        var y = up ? bottom : top
        if let zoomed = rows.frames[wide], zoomed.insetBy(dx: 0, dy: -10).contains(CGPoint(x: zoomed.midX, y: y)) {
            y = zoomed.maxY + 20 <= bottom ? zoomed.maxY + 20 : zoomed.minY - 20
        }
        drag(app, from: CGPoint(x: rows.list.midX, y: y), to: CGPoint(x: rows.list.midX, y: up ? top : bottom), fling: true)
    }

    /// A drag at an even 300 pt/s, so the list stops where the finger lifts (as in the zoom tests'
    /// `drag`); with `fling`, at 10,000 pt/s, so it glides on.
    @MainActor
    private func drag(_ app: XCUIApplication, from: CGPoint, to: CGPoint, fling: Bool = false) {
        let origin = app.coordinate(withNormalizedOffset: .zero)
        let start = origin.withOffset(CGVector(dx: from.x, dy: from.y))
        let end = origin.withOffset(CGVector(dx: to.x, dy: to.y))
        start.press(forDuration: 0.05, thenDragTo: end, withVelocity: XCUIGestureVelocity(fling ? 10000 : 300), thenHoldForDuration: 0)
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
}

/// The demo's `host-rows` label: `list x,y,w,h · rows 6=x,y,w,h,nodes … · pending 8,9 · stale 0 · wrong none`
/// and, with `-watchDrags`, `· drag number,changes`.
struct HostRows: Equatable, CustomStringConvertible {
    var list: CGRect = .zero
    /// The rows on screen, by their Mermaid view's frame.
    var frames: [Int: CGRect] = [:]
    /// The nodes of each row's diagram.
    var nodes: [Int: Int] = [:]
    var pending: [Int] = []
    var stale = 0
    var wrong = ""
    private var dragNumber: Int?
    private var dragChanges: Int?

    init(_ label: String) throws {
        func rect(_ text: Substring) -> CGRect? {
            let v = text.split(separator: ",").compactMap { Double($0) }
            return v.count >= 4 ? CGRect(x: v[0], y: v[1], width: v[2], height: v[3]) : nil
        }
        for part in label.components(separatedBy: " · ") {
            let words = part.split(separator: " ", maxSplits: 1)
            guard words.count == 2 else { continue }
            let value = words[1]
            switch words[0] {
            case "list": list = rect(value) ?? .zero
            case "rows":
                for entry in value.split(separator: " ") {
                    let pair = entry.split(separator: "=")
                    guard pair.count == 2, let row = Int(pair[0]), let frame = rect(pair[1]) else { continue }
                    frames[row] = frame
                    nodes[row] = pair[1].split(separator: ",").last.flatMap { Int($0) }
                }
            case "pending": pending = value.split(separator: ",").compactMap { Int($0) }
            case "stale": stale = Int(value) ?? -1
            case "wrong": wrong = String(value)
            case "drag":
                let pair = value.split(separator: ",", omittingEmptySubsequences: false)
                guard pair.count == 2 else { continue }
                dragNumber = Int(pair[0])
                dragChanges = Int(pair[1])
            default: break
            }
        }
        guard list.height > 0 else { throw HostRowsError(label: label) }
    }

    var description: String { "rows \(frames.keys.sorted()), pending \(pending)" }

    func missedDrag(since before: HostRows, viewportBefore: String, viewportAfter: String) -> Bool {
        guard let previous = before.dragNumber, dragNumber == previous + 1, dragChanges == 0 else { return false }
        return viewportAfter == viewportBefore && list == before.list && frames == before.frames
    }

    /// Whether row `row` is all inside the list.
    func shows(_ row: Int) -> Bool {
        guard let f = frames[row], f.height > 0 else { return false }
        return f.minY >= list.minY - 1 && f.maxY <= list.maxY + 1
    }

    /// The part of the list a touch can start in: clear of the home indicator.
    var reachableMaxY: CGFloat { list.maxY - 60 }

    /// Where to start an upward drag on a diagram so that it can be long: the lowest point 20 pt inside
    /// some row's diagram, below the top 30% of the list.
    func dragStart() -> (row: Int, point: CGPoint)? {
        let top = list.minY + list.height * 0.3
        var best: (row: Int, point: CGPoint)?
        for (row, f) in frames {
            let y = min(f.maxY - 20, reachableMaxY)
            if y >= max(f.minY + 20, top) && y > (best?.point.y ?? 0) {
                best = (row, CGPoint(x: f.midX, y: y))
            }
        }
        return best
    }
}

struct HostRowsError: Error {
    let label: String
}

final class HostDragTests: XCTestCase {
    func testOnlyANewDragWithoutUpdatesOrMovementCanBeRepeated() throws {
        let row = "list 0,121,402,753 · rows 7=16,419,370,177,8 · pending none · stale 0 · wrong none"
        let before = try HostRows(row + " · drag 4,18")
        func repeatDrag(_ report: String, viewport: String = "y 73") throws -> Bool {
            try HostRows(report).missedDrag(since: before, viewportBefore: "y 73", viewportAfter: viewport)
        }
        let missed = row + " · drag 5,0"
        XCTAssertTrue(try repeatDrag(missed))
        XCTAssertFalse(try repeatDrag(row + " · drag 5,1"), "a delivered drag that moved nothing")
        XCTAssertFalse(try repeatDrag(missed, viewport: "y 122"), "the diagram moved")
        XCTAssertFalse(try repeatDrag(missed.replacingOccurrences(of: "419", with: "309")), "the list scrolled")
        XCTAssertFalse(try repeatDrag(row + " · drag 4,0"), "stale report")
        XCTAssertFalse(try repeatDrag(row + " · drag 6,0"), "unrelated drag")
        XCTAssertFalse(try repeatDrag(row), "missing observer")
    }
}

/// "scale 0.79 · x 120 · y 0 · rest no" → (0.79, 120, 0).
struct Viewport {
    let scale: Double
    let x: Int
    let y: Int

    init?(_ label: String) {
        let words = label.split(separator: " ")
        func value(_ name: String) -> Substring? {
            guard let i = words.firstIndex(of: Substring(name)), i + 1 < words.count else { return nil }
            return words[i + 1]
        }
        guard let s = value("scale").flatMap({ Double($0) }), let x = value("x").flatMap({ Int($0) }), let y = value("y").flatMap({ Int($0) }) else { return nil }
        scale = s
        self.x = x
        self.y = y
    }
}
