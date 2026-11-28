#if canImport(Darwin)
import Darwin
#elseif canImport(Glibc)
import Glibc
#endif
@_spi(Preview) @testable import MerfolkCore

// Same as kotlin/merfolk-core/src/test/.../CpuTime.kt.

/// The CPU time the calling thread spends in `block`, in milliseconds; while that is `limitMs` or
/// more, `block` runs again, up to three runs, and the smallest time counts. The worst-case input
/// tests bound this rather than the wall clock, so other tests running at the same time do not make
/// them fail: Swift Testing runs suites in parallel, and on a simulator the first input's run took four
/// times its CPU time alone while the conformance corpus ran beside it. Even CPU time grows under load
/// (a busy machine puts a thread on its slower cores): beside the whole Swift suite on an M5 Pro, a
/// run took two to four times its time alone, hence the retries. Work that grows too fast is over the
/// limit every time.
func cpuMillis(_ limitMs: Int, _ block: () -> Void) -> Int {
    var best = threadCpuMillis(block)
    var runs = 1
    while best >= limitMs && runs < 3 {
        best = min(best, threadCpuMillis(block))
        runs += 1
    }
    return best
}

private func threadCpuMillis(_ block: () -> Void) -> Int {
    let start = threadCpuNanoseconds()
    block()
    return Int((threadCpuNanoseconds() - start) / 1_000_000)
}

private func threadCpuNanoseconds() -> UInt64 {
    var ts = timespec()
    clock_gettime(CLOCK_THREAD_CPUTIME_ID, &ts)
    return UInt64(ts.tv_sec) * 1_000_000_000 + UInt64(ts.tv_nsec)
}

/// `block`'s CPU time as ``cpuMillis(_:_:)`` measures it, and its bound on this machine: `bound`, set
/// on an M5 Pro, times how much slower this machine runs the core (``machineFactor``, and when the
/// block is over that, the calibration again right after it, since a busy machine is slower at some
/// moments than others). GitHub's runners take two to four times as long as an M5 Pro on the
/// worst-case inputs, and the nightly coverage run's instrumentation more again: on the macOS runner
/// with coverage on, a case took 2,028 ms on a 2,000 ms bound, and beside the rest of the suite here
/// the same case takes 900 to 2,300 ms from one run to the next. Work that grows too fast is still
/// over the bound: it is slower than the calibration by far more than a machine is.
func cpuTime(bound: Int, _ block: () -> Void) -> (ms: Int, bound: Int) {
    var scaled = scale(bound, machineFactor)
    let ms = cpuMillis(scaled, block)
    if ms >= scaled { scaled = max(scaled, scale(bound, calibrate(warmUps: 0, runs: 3))) }
    return (ms, scaled)
}

private func scale(_ ms: Int, _ factor: Double) -> Int { Int((Double(ms) * factor).rounded(.up)) }

/// How much slower than an M5 Pro this test process runs the core, measured once: see ``calibrate``.
let machineFactor: Double = calibrate(warmUps: 5, runs: 10)

/// How much slower than an M5 Pro this machine runs the core now: the calibration workload's best
/// CPU time of `runs` over `calibrationM5ProMicroseconds`, never under 1. The workload is the core's
/// own code (an ordinary flowchart parsed in both modes and drawn as authored and fitted to a phone,
/// as the worst-case inputs are), so a slower machine, a busier one and coverage instrumentation all
/// show in it.
private func calibrate(warmUps: Int, runs: Int) -> Double {
    for _ in 0..<warmUps { calibrationWork() }
    var best = UInt64.max
    for _ in 0..<runs {
        let start = threadCpuNanoseconds()
        calibrationWork()
        best = min(best, threadCpuNanoseconds() - start)
    }
    let us = Double(best) / 1_000
    let factor = max(1, us / calibrationM5ProMicroseconds)
    print("cpu time calibration: \(Int(us)) us (an M5 Pro: \(Int(calibrationM5ProMicroseconds)) us); bounds times \(Double(Int(factor * 100)) / 100)")
    return factor
}

/// The calibration workload's best CPU time on an M5 Pro, in a debug `swift test` beside the rest
/// of the suite, as the bounds were set, in microseconds: 47,000 to 103,000 on 2026-11-28 (34,000
/// alone, when the cases are as much faster).
private let calibrationM5ProMicroseconds = 90_000.0

private let calibrationSource: String =
    "graph TD\n" + (0..<120).map { "n\($0)[Step \($0) of the plan] -->|next| n\($0 + 1)(Then **step** \($0 + 1))\n" }.joined()
    + "classDef c fill:#fff,stroke:#000\nclass n1,n2,n3 c\n"

private func calibrationWork() {
    let merfolk = Merfolk()
    var model: DiagramModel?
    for mode in [ParseMode.strict, .lenient] { model = merfolk.parse(calibrationSource, mode: mode).model }
    guard let model else { fatalError("the calibration flowchart has no model") }
    for width in [Double.infinity, 358.0] {
        let result = merfolk.scene(model, TestTextMeasurer(), viewport: Viewport(WidthClass.of(width)), policy: .adaptive)
        precondition(result.scene != nil, "the calibration flowchart has no scene: \(result.diagnostics)")
    }
}
