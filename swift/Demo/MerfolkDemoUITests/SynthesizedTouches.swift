import XCTest

// PRIVATE XCTEST API, FOR THESE UI TESTS ONLY. Never use it in the library or the demo app.
//
// XCUITest's public gestures have pinch and two-finger tap, but no two-finger drag. This file builds
// one the way XCTest builds its own gestures, and the way Appium's WebDriverAgent sends W3C
// multi-pointer actions: an `XCSynthesizedEventRecord` holding one `XCPointerEventPath` per finger (paths
// that overlap in time are one multi-touch gesture), played on the device by
// `XCUIDevice.shared.eventSynthesizer`. The classes live in XCUIAutomation.framework and are reached at
// run time (`NSClassFromString`, method implementations by selector), so nothing links against them.
//
// Any Xcode update may rename or remove them. When a class or selector is missing,
// `SynthesizedTouches.available()` throws `XCTSkip`, so the tests that need it are skipped, not failed.
// Written against Xcode 27.2 and run by CI with Xcode 26.6 (iOS 26.2 simulators). Selectors used:
//   +[XCPointerEventPath alloc], -initForTouchAtPoint:offset:, -moveToPoint:atOffset:, -liftUpAtOffset:
//   +[XCSynthesizedEventRecord alloc], -initWithName:interfaceOrientation:, -addPointerEventPath:
//   -[XCUIDevice eventSynthesizer], -[<XCUIEventSynthesizing> synthesizeEvent:completion:]

/// One finger of a synthesized touch: where it lands and when (seconds from the start of the gesture),
/// where it is at later times, and when it lifts. Points are the screen's, as `XCUIApplication().frame`'s
/// in portrait.
struct SynthesizedFinger {
    var down: CGPoint
    var downAt: TimeInterval = 0
    /// Later positions with their times, in order, at least a frame apart (`SynthesizedTouches.frame`);
    /// the finger moves in a straight line between them.
    var moves: [(point: CGPoint, at: TimeInterval)] = []
    var upAt: TimeInterval
}

/// Plays multi-finger touches through XCTest's private event synthesizer (see the top of this file).
@MainActor
struct SynthesizedTouches {
    private typealias AllocIMP = @convention(c) (AnyObject, Selector) -> Unmanaged<AnyObject>?
    private typealias InitTouchIMP = @convention(c) (Unmanaged<AnyObject>, Selector, CGPoint, Double) -> Unmanaged<AnyObject>?
    private typealias MoveIMP = @convention(c) (AnyObject, Selector, CGPoint, Double) -> Void
    private typealias LiftIMP = @convention(c) (AnyObject, Selector, Double) -> Void
    private typealias InitRecordIMP = @convention(c) (Unmanaged<AnyObject>, Selector, NSString, Int) -> Unmanaged<AnyObject>?
    private typealias AddPathIMP = @convention(c) (AnyObject, Selector, AnyObject) -> Void
    private typealias GetterIMP = @convention(c) (AnyObject, Selector) -> Unmanaged<AnyObject>?
    private typealias SynthesizeIMP = @convention(c) (AnyObject, Selector, AnyObject, @escaping @convention(block) @Sendable (Bool, NSError?) -> Void) -> Void

    private let pathClass: AnyClass
    private let recordClass: AnyClass
    private let synthesizer: AnyObject

    /// The synthesizer, or `XCTSkip` when this Xcode's XCTest lacks a class or selector it needs.
    static func available() throws -> SynthesizedTouches {
        let skip = "two-finger drags need XCTest's private event synthesis, which this Xcode does not have"
        guard let path = NSClassFromString("XCPointerEventPath"), let record = NSClassFromString("XCSynthesizedEventRecord") else {
            throw XCTSkip("\(skip): no XCPointerEventPath or XCSynthesizedEventRecord")
        }
        for name in ["initForTouchAtPoint:offset:", "moveToPoint:atOffset:", "liftUpAtOffset:"] where class_getInstanceMethod(path, NSSelectorFromString(name)) == nil {
            throw XCTSkip("\(skip): no -[XCPointerEventPath \(name)]")
        }
        for name in ["initWithName:interfaceOrientation:", "addPointerEventPath:"] where class_getInstanceMethod(record, NSSelectorFromString(name)) == nil {
            throw XCTSkip("\(skip): no -[XCSynthesizedEventRecord \(name)]")
        }
        let device = XCUIDevice.shared
        let getter = NSSelectorFromString("eventSynthesizer")
        guard let deviceClass = object_getClass(device), let getterMethod = class_getInstanceMethod(deviceClass, getter) else {
            throw XCTSkip("\(skip): no -[XCUIDevice eventSynthesizer]")
        }
        let get = unsafeBitCast(method_getImplementation(getterMethod), to: GetterIMP.self)
        guard let synthesizer = get(device, getter)?.takeUnretainedValue() else {
            throw XCTSkip("\(skip): XCUIDevice has no event synthesizer")
        }
        guard let synthesizerClass = object_getClass(synthesizer), class_getInstanceMethod(synthesizerClass, NSSelectorFromString("synthesizeEvent:completion:")) != nil else {
            throw XCTSkip("\(skip): the event synthesizer has no synthesizeEvent:completion:")
        }
        return SynthesizedTouches(pathClass: path, recordClass: record, synthesizer: synthesizer)
    }

    private func method<T>(_ cls: AnyClass, _ name: String, _ type: T.Type) -> (Selector, T) {
        let selector = NSSelectorFromString(name)
        // Checked in `available()`.
        let implementation = class_getMethodImplementation(cls, selector)
        return (selector, unsafeBitCast(implementation, to: type))
    }

    /// A new object of `cls` from `alloc` and an init that consumes it and returns it retained.
    private func allocated(_ cls: AnyClass) throws -> Unmanaged<AnyObject> {
        let selector = NSSelectorFromString("alloc")
        guard let meta = object_getClass(cls), let alloc = class_getMethodImplementation(meta, selector),
            let object = unsafeBitCast(alloc, to: AllocIMP.self)(cls, selector)
        else { throw XCTSkip("could not allocate \(cls)") }
        return object
    }

    private func path(_ finger: SynthesizedFinger) throws -> AnyObject {
        let (initSelector, initTouch) = method(pathClass, "initForTouchAtPoint:offset:", InitTouchIMP.self)
        guard let path = initTouch(try allocated(pathClass), initSelector, finger.down, finger.downAt)?.takeRetainedValue() else {
            throw XCTSkip("XCPointerEventPath did not initialize")
        }
        let (moveSelector, move) = method(pathClass, "moveToPoint:atOffset:", MoveIMP.self)
        for step in finger.moves { move(path, moveSelector, step.point, step.at) }
        let (liftSelector, lift) = method(pathClass, "liftUpAtOffset:", LiftIMP.self)
        lift(path, liftSelector, finger.upAt)
        return path
    }

    /// Plays `fingers` as one gesture and returns once the device has played it all.
    func perform(_ name: String, _ fingers: [SynthesizedFinger]) throws {
        let (initSelector, initRecord) = method(recordClass, "initWithName:interfaceOrientation:", InitRecordIMP.self)
        guard let record = initRecord(try allocated(recordClass), initSelector, name as NSString, UIInterfaceOrientation.portrait.rawValue)?.takeRetainedValue() else {
            throw XCTSkip("XCSynthesizedEventRecord did not initialize")
        }
        let (addSelector, add) = method(recordClass, "addPointerEventPath:", AddPathIMP.self)
        for finger in fingers { add(record, addSelector, try path(finger)) }
        guard let synthesizerClass = object_getClass(synthesizer) else { throw XCTSkip("no event synthesizer") }
        let (synthesizeSelector, synthesize) = method(synthesizerClass, "synthesizeEvent:completion:", SynthesizeIMP.self)
        let done = XCTestExpectation(description: name)
        let outcome = Outcome()
        synthesize(synthesizer, synthesizeSelector, record) { ok, error in
            outcome.set(ok, error)
            done.fulfill()
        }
        let longest = fingers.map(\.upAt).max() ?? 0
        guard XCTWaiter().wait(for: [done], timeout: longest + 15) == .completed else {
            throw SynthesisError(message: "\(name): the event synthesizer did not finish in \(longest + 15) s")
        }
        if let failure = outcome.failure { throw SynthesisError(message: "\(name): \(failure)") }
    }

    /// A drag of two fingers `gap` points apart side by side, the first at `from`, both moving by `by`
    /// over `duration` seconds once both are down, then slowing to a stop over `hold` seconds before they
    /// lift (``easedStop``), the second a frame before the first. The second finger lands
    /// `secondFingerDelay` seconds after the first; until then the first holds still, or, with
    /// `firstMoves`, already moves at the drag's speed.
    func twoFingerDrag(
        from: CGPoint, by: CGVector, gap: CGFloat = 100, secondFingerDelay: TimeInterval = 0, firstMoves: Bool = false,
        duration: TimeInterval = 0.4, hold: TimeInterval = 0.2
    ) throws {
        let lag = secondFingerDelay
        // Where the first finger is when the second lands.
        let start = firstMoves ? CGPoint(x: from.x + by.dx * lag / duration, y: from.y + by.dy * lag / duration) : from
        let end = CGPoint(x: start.x + by.dx, y: start.y + by.dy)
        let lift = lag + duration + hold
        // The last `easedStop` points of the drag are its slow end, over the hold: three quarters of them
        // in its first half, the rest in its second.
        let length = hypot(by.dx, by.dy)
        let ease = hold > 0 && length > 0 ? min(Self.easedStop, length) / length : 0
        func back(_ part: CGFloat) -> CGPoint { CGPoint(x: end.x - by.dx * ease * part, y: end.y - by.dy * ease * part) }
        var corners = [(back(1), lag + duration)]
        if hold > 0 { corners += [(back(0.25), lag + duration + hold / 2), (end, lift)] }
        // Corners only: XCTest moves each finger between them a display frame at a time.
        var first = SynthesizedFinger(down: from, upAt: lift + 2 * Self.frame)
        var second = SynthesizedFinger(down: CGPoint(x: start.x + gap, y: start.y), downAt: lag, upAt: lift + Self.frame)
        if lag > 0 { first.moves.append((start, lag)) }
        for (point, at) in corners {
            first.moves.append((point, at))
            second.moves.append((CGPoint(x: point.x + gap, y: point.y), at))
        }
        try perform("Two-finger drag", [first, second])
    }

    /// A pinch about `centre`: two fingers side by side, `from` points apart, moving apart (or together)
    /// to `to` points apart over `duration` seconds, then holding for `hold` seconds before they lift.
    /// XCUITest's own `pinch(withScale:velocity:)` puts its fingers about 8 points apart and spreads them
    /// to about 22 in 1.7 s, whatever the element's size: on an iPad simulator (iOS 26.2) UIKit's
    /// scroll view pinch began for that and zoomed nothing, where an iPhone's zoomed by 1.7.
    func pinch(centre: CGPoint, from: CGFloat, to: CGFloat, duration: TimeInterval = 0.5, hold: TimeInterval = 0.2) throws {
        func at(_ half: CGFloat) -> CGPoint { CGPoint(x: centre.x + half, y: centre.y) }
        let end = duration + hold
        let left = SynthesizedFinger(down: at(-from / 2), moves: [(at(-to / 2), duration), (at(-to / 2), end)], upAt: end + Self.frame)
        let right = SynthesizedFinger(down: at(from / 2), moves: [(at(to / 2), duration), (at(to / 2), end)], upAt: end + Self.frame)
        try perform("Pinch", [left, right])
    }

    /// How far a drag's fingers go while they slow to a stop before lifting, over the hold. XCTest sends
    /// no events while a finger holds still, so UIKit lifts it at the speed of its last moves, however
    /// long it held: on iPhone and iPad simulators (iOS 26.2) a one-finger drag of 150 points over 400 ms
    /// that held still for 0.2 or 1 s before lifting carried a zoomed row on to 264 to 282 points, where
    /// a finger that stops on a device lifts with no momentum. Two fingers did the same on an iPad (on
    /// an iPhone the scroll view's pinch also begins for two fingers moving together, and a pinch ends
    /// with no momentum, so there the hold alone was enough). Slowing to a stop instead, the last 4 points
    /// over the 0.2 s hold, two fingers dragged 150 points sideways on an iPad moved the row the drag's
    /// 140 (less the touch slop) and stopped.
    static let easedStop: CGFloat = 4

    /// A display frame. XCTest plays a finger's move from one point to the next as one event per frame
    /// along the straight line between them (measured on an iOS 26.2 simulator with Xcode 27.2). Points
    /// closer together in time than that are not played as given: 10 ms apart, a whole 400 ms drag
    /// arrived at once; 20 ms apart, each step took two frames, so the drag ran at 60% speed. So a
    /// gesture gives only its corners, at least a frame apart.
    static let frame: TimeInterval = 1.0 / 60

    /// The completion's result, written on whichever queue the synthesizer calls back on.
    private final class Outcome: @unchecked Sendable {
        private let lock = NSLock()
        private var error: String?

        func set(_ ok: Bool, _ error: NSError?) {
            lock.lock()
            defer { lock.unlock() }
            if let error { self.error = error.localizedDescription } else if !ok { self.error = "failed with no error" }
        }

        var failure: String? {
            lock.lock()
            defer { lock.unlock() }
            return error
        }
    }
}

struct SynthesisError: Error, CustomStringConvertible {
    let message: String
    var description: String { message }
}
