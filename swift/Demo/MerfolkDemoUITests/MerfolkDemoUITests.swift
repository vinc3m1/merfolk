import XCTest

/// Drives the demo app on the iOS Simulator: every diagram reaches ready in both variants, a tap
/// reports the element id (a subgraph's too), a dark-mode switch repaints with zero re-layouts, and
/// the Stream button draws a chart as it is typed out.
final class MerfolkDemoUITests: XCTestCase {
    static let sampleIds = ["shapes", "lr", "bt", "rl", "labels", "subgraphs", "sequence", "sequence-types"]

    override func setUp() {
        continueAfterFailure = false
    }

    @MainActor
    private func launch(_ arguments: [String]) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = arguments
        app.launch()
        return app
    }

    @MainActor
    private func waitForLabel(_ element: XCUIElement, prefix: String, timeout: TimeInterval = 10) -> Bool {
        element.waitUntil("label BEGINSWITH %@", [prefix], timeout: timeout)
    }

    @MainActor
    func testEveryDiagramReachesReadyInBothVariants() {
        for variant in ["uikit", "swiftui"] {
            let app = launch(["-variant", variant, "-dark", "NO"])
            let caption = variant == "uikit" ? "MermaidUIView" : "MermaidView"
            for id in Self.sampleIds {
                let status = app.staticTexts["status:\(variant):\(id)"]
                XCTAssertTrue(waitForLabel(status, prefix: "\(caption) · ready"), "\(variant) \(id): \(status.label)")
            }
            let broken = app.staticTexts["status:\(variant):broken"]
            XCTAssertTrue(waitForLabel(broken, prefix: "\(caption) · failed: MF1001"), "\(variant) broken: \(broken.label)")
            let shot = XCTAttachment(screenshot: app.screenshot())
            shot.name = "\(variant)-light"
            shot.lifetime = .keepAlways
            add(shot)
            app.terminate()
        }
    }

    /// The counters in `label` once it has stopped changing: the same twice a second apart (up to 30 s).
    @MainActor
    private func settled(_ label: XCUIElement) throws -> Counters {
        var last = label.label
        for _ in 0..<30 {
            sleep(1)
            let now = label.label
            if now == last { break }
            last = now
        }
        return try Counters(last)
    }

    @MainActor
    func testATapReportsTheElementId() throws {
        for (variant, title) in [("uikit", "UIKit"), ("swiftui", "SwiftUI")] {
            let app = launch(["-variant", variant, "-sample", "shapes", "-dark", "NO", "-watchTaps", "YES"])
            XCTAssertTrue(waitForLabel(app.staticTexts["status:\(variant):shapes"], prefix: variant == "uikit" ? "MermaidUIView · ready" : "MermaidView · ready"))
            // The node's accessibility element covers the node; tapping it taps the drawn node.
            let node = app.descendants(matching: .any)["node:D"]
            XCTAssertTrue(node.waitForExistence(timeout: 5), "\(variant): node:D is exposed to accessibility")
            XCTAssertEqual(node.label, "Diamond")
            try checkTap(app, reports: "\(title): node:D (Diamond)") { node.tap() }
            let edgeLabel = app.descendants(matching: .any)["edge:D->E#0"]
            XCTAssertEqual(edgeLabel.label, "Diamond to Circle: yes")
            app.terminate()
        }
    }

    @MainActor
    func testATapInASubgraphAwayFromItsNodesReportsTheSubgraph() throws {
        for (variant, title) in [("uikit", "UIKit"), ("swiftui", "SwiftUI")] {
            let app = launch(["-variant", variant, "-sample", "subgraphs", "-dark", "NO", "-watchTaps", "YES"])
            XCTAssertTrue(waitForLabel(app.staticTexts["status:\(variant):subgraphs"], prefix: variant == "uikit" ? "MermaidUIView · ready" : "MermaidView · ready"))
            // The subgraph is exposed to accessibility, read before the nodes in it.
            let checkout = app.descendants(matching: .any)["cluster:checkout"]
            XCTAssertTrue(checkout.waitForExistence(timeout: 5), "\(variant): cluster:checkout is exposed to accessibility")
            XCTAssertEqual(checkout.label, "Checkout")
            // Just inside its bottom-left corner: no node or edge there, so the tap is the subgraph's.
            try checkTap(app, reports: "\(title): cluster:checkout (Checkout)") {
                checkout.coordinate(withNormalizedOffset: CGVector(dx: 0, dy: 1)).withOffset(CGVector(dx: 6, dy: -6)).tap()
            }
            // A node inside it still wins.
            try checkTap(app, reports: "\(title): node:pay (Take payment)") {
                app.descendants(matching: .any)["node:pay"].tap()
            }
            let shot = XCTAttachment(screenshot: app.screenshot())
            shot.name = "\(variant)-subgraphs"
            shot.lifetime = .keepAlways
            add(shot)
            app.terminate()
        }
    }

    /// In CI #280 the simulator lost the lift over node:pay and cancelled the touch when the
    /// virtual digitizer detached. Repeat only that case, once. A delivered tap must work first try.
    @MainActor
    private func checkTap(_ app: XCUIApplication, reports expected: String, tap: () -> Void) throws {
        let last = app.staticTexts["last-tap"]
        let before = try last.snapshot()
        tap()
        if waitForLabel(last, prefix: expected) { return }
        let after = try last.snapshot()
        guard cancelledTap(before.value as? String, after.value as? String, before.label, after.label) else {
            return XCTFail("Expected \(expected), got \(after.label) (touch: \(after.value ?? "unknown"))")
        }
        print("The simulator cancelled the touch for \(expected). Repeating the tap once.")
        tap()
        XCTAssertTrue(waitForLabel(last, prefix: expected), "Expected \(expected), got \(last.label)")
    }

    @MainActor
    func testADarkModeSwitchCausesZeroRelayouts() throws {
        for variant in ["uikit", "swiftui"] {
            let app = launch(["-variant", variant, "-dark", "NO"])
            for id in Self.sampleIds {
                XCTAssertTrue(waitForLabel(app.staticTexts["status:\(variant):\(id)"], prefix: variant == "uikit" ? "MermaidUIView · ready" : "MermaidView · ready"))
            }
            let counters = app.staticTexts["debug-counters"]
            // The counters once every render has landed: the label (refreshed four times a second)
            // the same twice a second apart.
            let before = try settled(counters)
            let toggle = app.switches["dark-switch"]
            XCTAssertTrue(toggle.exists)
            // On: a tap on the switch inside the Toggle (its label is beside it), again until the
            // Toggle says it is on. On GitHub's runner (Xcode 26.6) a tap at the switch's trailing
            // edge left it off; the screen did not change at all.
            let on = NSPredicate(format: "value == '1' OR value == 1")
            for attempt in 0..<3 where !on.evaluate(with: toggle) {
                let inner = toggle.switches.firstMatch
                if attempt == 0 && inner.exists {
                    inner.tap()
                } else {
                    // A SwiftUI Toggle's switch sits at the trailing edge of its row.
                    toggle.coordinate(withNormalizedOffset: CGVector(dx: attempt == 1 ? 0.9 : 0.75, dy: 0.5)).tap()
                }
                _ = XCTWaiter().wait(for: [XCTNSPredicateExpectation(predicate: on, object: toggle)], timeout: 5)
            }
            XCTAssertTrue(on.evaluate(with: toggle), "\(variant): the dark switch did not turn on: \(toggle.debugDescription)")
            // The repaint, however long a slow machine takes to show it; then the counters once
            // settled, so a layout the switch started late would count.
            var waited = 0
            while try Counters(counters.label).draws <= before.draws && waited < 30 {
                sleep(1)
                waited += 1
            }
            XCTAssertGreaterThan(try Counters(counters.label).draws, before.draws, "\(variant): a dark switch did not repaint")
            let after = try settled(counters)
            XCTAssertEqual(after.builds, before.builds, "\(variant): a dark switch re-ran layout: \(counters.label)")
            let shot = XCTAttachment(screenshot: app.screenshot())
            shot.name = "\(variant)-dark"
            shot.lifetime = .keepAlways
            add(shot)
            app.terminate()
        }
    }
}

private func cancelledTap(_ before: String?, _ after: String?, _ oldLabel: String, _ newLabel: String) -> Bool {
    guard oldLabel == newLabel, let n = before?.split(separator: " ").first.flatMap({ Int($0) }) else { return false }
    return after == "\(n + 1) cancelled"
}

final class TapDeliveryTests: XCTestCase {
    func testOnlyANewCancelledTouchWithNoResponseCanBeRepeated() {
        XCTAssertTrue(cancelledTap("0", "1 cancelled", "none", "none"))
        XCTAssertTrue(cancelledTap("1 ended", "2 cancelled", "Checkout", "Checkout"))
        XCTAssertFalse(cancelledTap("1 ended", "2 ended", "Checkout", "Checkout"), "a delivered tap had no effect")
        XCTAssertFalse(cancelledTap("1 ended", "2 cancelled", "Checkout", "Paid?"), "the tap hit the wrong element")
        XCTAssertFalse(cancelledTap("1 cancelled", "1 cancelled", "Checkout", "Checkout"), "stale report")
        XCTAssertFalse(cancelledTap("1 ended", "3 cancelled", "Checkout", "Checkout"), "multiple touches")
        XCTAssertFalse(cancelledTap(nil, nil, "Checkout", "Checkout"), "missing observer")
    }
}

/// Streaming: the demo's Stream button types `Samples.streaming` out one character every 30 ms into
/// `MermaidUIView` and `MermaidView`. The app checks every state as it arrives (`StreamCheck`: no
/// failure before the source is complete, ids never lost, partial until complete) and shows the
/// result in `stream-check:<variant>`; the tests also sample the element ids through accessibility
/// while the text arrives.
final class MerfolkDemoStreamingUITests: XCTestCase {
    /// The ids added by each statement in `Samples.streaming`.
    static let additions = [
        ["node:Q", "node:R", "edge:Q->R#0"],
        ["node:D", "edge:R->D#0"],
        ["node:M", "edge:D->M#0"],
        ["node:V", "edge:M->V#0"],
        ["node:T", "edge:D->T#0"],
        ["edge:V->T#0"],
    ]

    override func setUp() {
        continueAfterFailure = false
    }

    @MainActor
    private func launch(_ arguments: [String]) -> XCUIApplication {
        let app = XCUIApplication()
        // Only the streaming diagram, so every node and edge id on screen is its own.
        app.launchArguments = ["-sample", "stream", "-dark", "NO"] + arguments
        app.launch()
        return app
    }

    @MainActor
    private func wait(_ element: XCUIElement, labelContains text: String, timeout: TimeInterval = 40) -> Bool {
        element.waitUntil("label CONTAINS %@", [text], timeout: timeout)
    }

    /// The diagram element ids exposed to accessibility now, from one snapshot of the app (a query
    /// bound element by element could shift while elements are added).
    @MainActor
    private func elementIds(_ app: XCUIApplication) throws -> Set<String> {
        var ids: Set<String> = []
        var stack = [try app.snapshot()]
        while let next = stack.popLast() {
            if next.identifier.hasPrefix("node:") || next.identifier.hasPrefix("edge:") { ids.insert(next.identifier) }
            stack.append(contentsOf: next.children)
        }
        return ids
    }

    /// "steps 7 · ids 12 · partial no · failed 0 · violations none" → 7.
    private func steps(_ label: String) -> Int {
        let words = label.split(separator: " ")
        guard let i = words.firstIndex(of: "steps"), i + 1 < words.count else { return 0 }
        return Int(words[i + 1]) ?? 0
    }

    /// At each pause the source has reached the statement, but the view may still be rendering it.
    /// Wait for the partial diagram and check its actual accessible elements before allowing more text.
    @MainActor
    private func checkpoint(_ app: XCUIApplication, _ variant: String, run: Int, step: Int) throws -> XCUIElement {
        let next = app.buttons["stream-next:\(run):\(step)"]
        XCTAssertTrue(next.waitUntil("enabled == true", timeout: 10), "\(variant): stream \(run) did not reach statement \(step)")
        let expected = Set(Self.additions.prefix(step).joined())
        let check = app.staticTexts["stream-check:\(variant)"]
        XCTAssertTrue(wait(check, labelContains: "ids \(expected.count) · partial yes"), "\(variant): \(check.label)")
        XCTAssertEqual(try elementIds(app), expected, "\(variant): stream \(run), statement \(step)")
        return next
    }

    @MainActor
    private func finishStream(_ app: XCUIApplication, _ variant: String, run: Int) throws {
        for step in 1...3 {
            try checkpoint(app, variant, run: run, step: step).tap()
        }
        let check = app.staticTexts["stream-check:\(variant)"]
        XCTAssertTrue(wait(check, labelContains: "partial no"), "\(variant): never complete: \(check.label)")
        let label = check.label
        XCTAssertTrue(label.contains("violations none"), "\(variant): \(label)")
        XCTAssertTrue(label.contains("ids 12 "), "\(variant): \(label)")
        XCTAssertTrue(label.contains("failed 0"), "\(variant): \(label)")
        XCTAssertGreaterThanOrEqual(steps(label), 4, "\(variant): drawn in too few steps: \(label)")
        XCTAssertEqual(try elementIds(app), Set(Self.additions.joined()), variant)
    }

    @MainActor
    func testTheStreamButtonGrowsTheChartInBothVariants() throws {
        for variant in ["uikit", "swiftui"] {
            let app = launch(["-variant", variant, "-streamCheckpoints", "YES"])
            let button = app.buttons["stream-button"]
            XCTAssertTrue(button.waitForExistence(timeout: 10))
            button.tap()
            try finishStream(app, variant, run: 1)
            let caption = variant == "uikit" ? "MermaidUIView" : "MermaidView"
            XCTAssertTrue(app.staticTexts["status:\(variant):stream"].label.hasPrefix("\(caption) · ready"))
            let shot = XCTAttachment(screenshot: app.screenshot())
            shot.name = "\(variant)-streamed"
            shot.lifetime = .keepAlways
            add(shot)
            app.terminate()
        }
    }

    @MainActor
    func testTheStreamCanBeRestartedMidway() throws {
        let app = launch(["-variant", "uikit", "-streamCheckpoints", "YES"])
        let button = app.buttons["stream-button"]
        XCTAssertTrue(button.waitForExistence(timeout: 10))
        button.tap()
        try checkpoint(app, "uikit", run: 1, step: 1).tap()
        _ = try checkpoint(app, "uikit", run: 1, step: 2)
        // Restart while the first stream is held. Run 2 must show the shorter first diagram again.
        button.tap()
        try finishStream(app, "uikit", run: 2)
        app.terminate()
    }

    @MainActor
    func testAnotherDiagramTypeFailsOnlyOnceComplete() {
        for variant in ["uikit", "swiftui"] {
            let app = launch(["-variant", variant, "-streamSample", "broken", "-streamDelayMs", "10"])
            let button = app.buttons["stream-button"]
            XCTAssertTrue(button.waitForExistence(timeout: 10))
            button.tap()
            let check = app.staticTexts["stream-check:\(variant)"]
            XCTAssertTrue(wait(check, labelContains: "failed 1"), "\(variant): \(check.label)")
            XCTAssertTrue(check.label.contains("violations none"), "\(variant): \(check.label)")
            let caption = variant == "uikit" ? "MermaidUIView" : "MermaidView"
            XCTAssertTrue(app.staticTexts["status:\(variant):stream"].label.hasPrefix("\(caption) · failed: MF1001"))
            app.terminate()
        }
    }
}

/// Parses "builds 5 · draws 23 · cache hits 1".
struct Counters {
    let builds: Int
    let draws: Int

    init(_ label: String) throws {
        let words = label.split(separator: " ")
        func value(after name: String) throws -> Int {
            guard let i = words.firstIndex(where: { $0 == name }), i + 1 < words.count, let v = Int(words[i + 1]) else {
                throw CountersError(label: label)
            }
            return v
        }
        builds = try value(after: "builds")
        draws = try value(after: "draws")
    }
}

struct CountersError: Error {
    let label: String
}
