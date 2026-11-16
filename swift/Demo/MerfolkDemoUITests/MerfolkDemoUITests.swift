import XCTest

/// Drives the demo app on the iOS Simulator: every diagram reaches ready in both variants, a tap
/// reports the element id, and a dark-mode switch repaints with zero re-layouts.
final class MerfolkDemoUITests: XCTestCase {
    static let sampleIds = ["shapes", "lr", "bt", "rl", "labels"]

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
        let predicate = NSPredicate(format: "label BEGINSWITH %@", prefix)
        let expectation = XCTNSPredicateExpectation(predicate: predicate, object: element)
        return XCTWaiter().wait(for: [expectation], timeout: timeout) == .completed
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

    @MainActor
    func testATapReportsTheElementId() {
        for (variant, title) in [("uikit", "UIKit"), ("swiftui", "SwiftUI")] {
            let app = launch(["-variant", variant, "-sample", "shapes", "-dark", "NO"])
            XCTAssertTrue(waitForLabel(app.staticTexts["status:\(variant):shapes"], prefix: variant == "uikit" ? "MermaidUIView · ready" : "MermaidView · ready"))
            // The node's accessibility element covers the node; tapping it taps the drawn node.
            let node = app.descendants(matching: .any)["node:D"]
            XCTAssertTrue(node.waitForExistence(timeout: 5), "\(variant): node:D is exposed to accessibility")
            XCTAssertEqual(node.label, "Diamond")
            node.tap()
            XCTAssertTrue(waitForLabel(app.staticTexts["last-tap"], prefix: "\(title): node:D (Diamond)"), app.staticTexts["last-tap"].label)
            let edgeLabel = app.descendants(matching: .any)["edge:D->E#0"]
            XCTAssertEqual(edgeLabel.label, "Diamond to Circle: yes")
            app.terminate()
        }
    }

    @MainActor
    func testADarkModeSwitchCausesZeroRelayouts() throws {
        for variant in ["uikit", "swiftui"] {
            let app = launch(["-variant", variant, "-dark", "NO"])
            for id in Self.sampleIds {
                XCTAssertTrue(waitForLabel(app.staticTexts["status:\(variant):\(id)"], prefix: variant == "uikit" ? "MermaidUIView · ready" : "MermaidView · ready"))
            }
            let counters = app.staticTexts["debug-counters"]
            // Let the counters label refresh after the last render.
            sleep(1)
            let before = try Counters(counters.label)
            let toggle = app.switches["dark-switch"]
            XCTAssertTrue(toggle.exists)
            // A SwiftUI Toggle's switch sits at the trailing edge of its row.
            toggle.coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.5)).tap()
            sleep(1)
            let after = try Counters(counters.label)
            XCTAssertEqual(after.builds, before.builds, "\(variant): a dark switch re-ran layout: \(counters.label)")
            XCTAssertGreaterThan(after.draws, before.draws, "\(variant): a dark switch did not repaint")
            let shot = XCTAttachment(screenshot: app.screenshot())
            shot.name = "\(variant)-dark"
            shot.lifetime = .keepAlways
            add(shot)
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
