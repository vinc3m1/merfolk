import XCTest

extension XCUIElement {
    /// Whether this element satisfies `format` (an `NSPredicate`, with `args`, on its `label`, `value`,
    /// `identifier`, `enabled` or `selected`) within `timeout` seconds. The answer is what a read of the
    /// element found, never only the clock: a read that finds the element right counts even when it ends
    /// after the deadline, and a read always follows the deadline, so a test runner that stalls can make
    /// the wait late but never wrong.
    ///
    /// Not `XCTNSPredicateExpectation` with `XCTWaiter`: that hands its match to the runner's main thread,
    /// and if the main thread is stuck past the deadline (11 s on a CI runner on 2026-12-03, just after
    /// a check had found the label right), the waiter reports a timeout and the test fails although the
    /// app was right all along. Sleeping 12 s on the main thread from inside such a wait reproduces it.
    ///
    /// The reads keep that expectation's pace, one a second, the first a second in: tests that start a
    /// gesture as soon as a wait returns were written to it. (Read every 0.1 s, the configuration host's
    /// zoomed drags failed 3 runs in 6: a drag that starts half a second after the last gesture ended
    /// does not pan there.)
    @MainActor
    func waitUntil(_ format: String, _ args: [Any] = [], timeout: TimeInterval) -> Bool {
        let predicate = NSPredicate(format: format, argumentArray: args)
        let deadline = Date().addingTimeInterval(timeout)
        while true {
            Thread.sleep(forTimeInterval: 1)
            // A missing element, or one the query matches twice, is a read that found nothing yet.
            if let element = try? snapshot() {
                let attributes: [String: Any] = [
                    "label": element.label,
                    "value": element.value ?? NSNull(),
                    "identifier": element.identifier,
                    "enabled": element.isEnabled,
                    "selected": element.isSelected,
                ]
                if predicate.evaluate(with: attributes) {
                    return true
                }
            }
            if Date() >= deadline {
                return false
            }
        }
    }
}
