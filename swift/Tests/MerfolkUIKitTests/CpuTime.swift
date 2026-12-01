// CPU time and the machine calibration for the view tests' timings, as the core's worst-case input
// tests have them (swift/Tests/MerfolkCoreTests/CpuTime.swift, the same workload; docs/testing.md,
// "Worst-case timing tests"), with the M5 Pro's time of the calibration in this target's build: the
// debug build `xcodebuild test` makes for the iOS Simulator. Runs on the iOS Simulator.
#if canImport(UIKit)
import Darwin
@_spi(Preview) import MerfolkCore

enum CpuTime {
    /// The calling thread's CPU time, in nanoseconds: what other tests running at the same time (Swift
    /// Testing runs suites in parallel) and the simulator's other processes do not add to.
    static func now() -> UInt64 {
        var ts = timespec()
        clock_gettime(CLOCK_THREAD_CPUTIME_ID, &ts)
        return UInt64(ts.tv_sec) * 1_000_000_000 + UInt64(ts.tv_nsec)
    }

    /// The smallest CPU time of `runs` runs of `block` on the calling thread, in microseconds, after
    /// `warmUps` runs outside the timing.
    static func bestMicroseconds(warmUps: Int, runs: Int, _ block: () -> Void) -> Double {
        for _ in 0..<warmUps { block() }
        var best = UInt64.max
        for _ in 0..<runs {
            let start = now()
            block()
            best = min(best, now() - start)
        }
        return Double(best) / 1_000
    }

    /// How much slower than an M5 Pro this machine runs the core now, never under 1: the calibration
    /// workload's best CPU time over ``calibrationM5ProMicroseconds``. The workload is the core's own
    /// code, as the core's worst-case tests calibrate with (an ordinary flowchart parsed in both modes and
    /// drawn as authored and fitted to a phone), so a slower machine, a busier one and coverage
    /// instrumentation all show in it. Measure it on the thread and beside the work it scales, since the
    /// load beside a test comes and goes.
    static func machineFactor() -> Double {
        let us = bestMicroseconds(warmUps: 2, runs: 5, calibrationWork)
        let factor = max(1, us / calibrationM5ProMicroseconds)
        print("cpu time calibration: \(Int(us)) us (an M5 Pro: \(Int(calibrationM5ProMicroseconds)) us); bounds times \(Double(Int(factor * 100)) / 100)")
        return factor
    }

    /// The calibration workload's best CPU time on an M5 Pro in this target's simulator build, in
    /// microseconds: 47,000 to 54,000 with the test alone on 2026-12-01 (the core's `swift test` on macOS
    /// takes 34,000 alone). The low end, so a busier machine shows as a slower one.
    static let calibrationM5ProMicroseconds = 47_000.0

    private static let calibrationSource: String =
        "graph TD\n" + (0..<120).map { "n\($0)[Step \($0) of the plan] -->|next| n\($0 + 1)(Then **step** \($0 + 1))\n" }.joined()
        + "classDef c fill:#fff,stroke:#000\nclass n1,n2,n3 c\n"

    private static func calibrationWork() {
        let merfolk = Merfolk()
        var model: DiagramModel?
        for mode in [ParseMode.strict, .lenient] { model = merfolk.parse(calibrationSource, mode: mode).model }
        guard let model else { fatalError("the calibration flowchart has no model") }
        for width in [Double.infinity, 358.0] {
            let result = merfolk.scene(model, TestTextMeasurer(), viewport: Viewport(WidthClass.of(width)), policy: .adaptive)
            precondition(result.scene != nil, "the calibration flowchart has no scene: \(result.diagnostics)")
        }
    }
}
#endif
