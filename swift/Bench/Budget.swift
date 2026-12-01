// The render-limits probe (docs/design/2026-12-01-render-limits.md): the Swift twin of Budget.kt in
// merfolk-core's bench source set. Port changes line by line.
//
// For every input of a bundle (tools/perf/budget/inputs.py) plus the Scale inputs (macOS and Linux),
// it records what the work budget sees and what the clock sees, stage by stage (the lenient parse, the
// as-authored scene, the adaptive scene at 390 points, each with its own Control, as the perf gate
// does):
//
//  - units charged, and the number of checks (calls to the Control's cancellation check, which is
//    where a view's deadline is read);
//  - the text measured: requests and UTF-16 units (the test measurer stands in for the platform's);
//  - wall time and thread CPU time, the fastest of `rounds` timed runs after one untimed run, with a
//    plain Control (the views' budget, no clock), so the timing is not the instrumentation's;
//  - from one instrumented run: the longest time between two checks (or between a stage's start or
//    end and its nearest check), with the units charged at the checks on either side of it. A long
//    gap with few units is work the budget does not see, and a long tail after the last check is work
//    nothing can stop.
//
//   swift run -c release MerfolkBench budget <bundle.tsv> <out.tsv or -> [rounds]
//   swift run -c release MerfolkBench clocks
//
// tools/perf/budget/ios-sim.sh compiles this file with the core for the iOS Simulator, with a main of
// its own (there is no Scale there: Gate.swift is for macOS and Linux).

import Foundation
@_spi(Preview) import MerfolkCore
#if canImport(os)
import os
#endif

enum Budget {
    /// The views' default work budget (RenderLimits.defaultWorkBudget).
    static let viewBudget = 50_000_000

    nonisolated(unsafe) static var sink = 0
    static let merfolk = Merfolk()
    static let phone = Viewport(WidthClass.of(390))

    struct Input {
        let group: String
        let name: String
        let source: String
    }

    /// A measurer that counts what it is asked to measure, and measures as the test measurer does.
    final class Counting: TextMeasurer, @unchecked Sendable {
        // @unchecked: one render's, used on one thread.
        let inner = TestTextMeasurer()
        var requests = 0
        var units = 0
        var fingerprint: String { inner.fingerprint }
        func measure(_ batch: [TextRequest]) -> [TextMeasurement] {
            requests += batch.count
            for r in batch { units += r.text.utf16.count }
            return inner.measure(batch)
        }
    }

    /// One stage's numbers.
    final class Stage {
        var units = 0
        var checks = 0
        var requests = 0
        var measured = 0
        var stopped = ""
        var wall = UInt64.max
        var cpu = UInt64.max
        var gapNs: UInt64 = 0
        var gapUnits = 0
        var tailNs: UInt64 = 0
        var tailUnits = 0
    }

    /// Records each check's time and the units charged by then, for one instrumented stage.
    final class Recorder: @unchecked Sendable {
        // @unchecked: one render's, used on one thread.
        var times: [UInt64] = []
        var used: [Int] = []
        weak var control: Control?

        init() {
            times.reserveCapacity(1024)
            used.reserveCapacity(1024)
        }

        func record() {
            times.append(wallNow())
            used.append(control?.workUsed ?? 0)
        }

        /// The longest gap, and the units charged at the checks on either side of it: Swift's check
        /// runs before the units are added, so check k's charge is `used[k + 1] - used[k]` (the last's
        /// is the stage's total less `used[n - 1]`).
        func gaps(_ start: UInt64, _ end: UInt64, total: Int, _ stage: Stage) {
            let n = times.count
            func charged(_ k: Int) -> Int {
                if k < 0 || k >= n { return 0 }
                return (k + 1 < n ? used[k + 1] : total) - used[k]
            }
            var best: UInt64 = 0
            var bestUnits = 0
            var first = true
            var prev = start
            for k in 0...n {
                let t = k < n ? times[k] : end
                let gap = t >= prev ? t - prev : 0
                if first || gap > best {
                    first = false
                    best = gap
                    bestUnits = charged(k - 1) + charged(k)
                }
                prev = t
            }
            stage.gapNs = best
            stage.gapUnits = bestUnits
            let last = n > 0 ? times[n - 1] : start
            stage.tailNs = end >= last ? end - last : 0
            stage.tailUnits = charged(n - 1)
        }
    }

    static func inputs(_ bundle: URL) -> [Input] {
        var result: [Input] = []
        guard let data = FileManager.default.contents(atPath: bundle.path), let text = String(data: data, encoding: .utf8) else { return result }
        for line in text.split(separator: "\n", omittingEmptySubsequences: true) {
            let cols = line.split(separator: "\t", omittingEmptySubsequences: false)
            if cols.count < 3 { continue }
            result.append(Input(group: String(cols[0]), name: unescape(String(cols[1])), source: unescape(String(cols[2]))))
        }
        #if os(macOS) || os(Linux)
        for (name, source) in Scale.cases() { result.append(Input(group: "scale", name: name, source: source)) }
        #endif
        return result
    }

    static func unescape(_ s: String) -> String {
        if !s.utf16.contains(0x5C) { return s }
        var out: [UInt16] = []
        out.reserveCapacity(s.utf16.count)
        let u = Array(s.utf16)
        var i = 0
        while i < u.count {
            let c = u[i]
            if c == 0x5C && i + 1 < u.count {
                switch u[i + 1] {
                case 0x6E: out.append(0x0A)
                case 0x72: out.append(0x0D)
                case 0x74: out.append(0x09)
                default: out.append(u[i + 1])
                }
                i += 2
            } else {
                out.append(c)
                i += 1
            }
        }
        return String(decoding: out, as: UTF16.self)
    }

    // --- clocks -----------------------------------------------------------------------------------

    /// The views' clock (RenderLimits: the uptime in nanoseconds).
    static func wallNow() -> UInt64 { DispatchTime.now().uptimeNanoseconds }

    /// This thread's CPU time, in nanoseconds.
    static func cpuNow() -> UInt64 {
        #if canImport(Darwin)
        return clock_gettime_nsec_np(CLOCK_THREAD_CPUTIME_ID)
        #else
        var ts = timespec()
        clock_gettime(CLOCK_THREAD_CPUTIME_ID, &ts)
        return UInt64(ts.tv_sec) &* 1_000_000_000 &+ UInt64(ts.tv_nsec)
        #endif
    }

    // --- the probe --------------------------------------------------------------------------------

    /// Runs `input`'s three stages once; `control` makes each stage's Control, `measurer` each stage's measurer.
    static func stages(_ input: Input, control: (Int) -> Control, measurer: (Int) -> any TextMeasurer, around: (Int, () -> Void) -> Void) {
        // Each stage's Control and measurer are made before its timing starts (closures may not capture
        // the non-escaping parameters); making them is a few allocations.
        var model: DiagramModel?
        let c0 = control(0)
        around(0) { model = merfolk.parse(input.source, control: c0).model }
        guard let m = model else { return }
        let c1 = control(1), m1 = measurer(1)
        around(1) { sink &+= merfolk.scene(m, m1, control: c1).scene?.ops.count ?? 0 }
        let c2 = control(2), m2 = measurer(2)
        around(2) { sink &+= merfolk.scene(m, m2, control: c2, viewport: phone, policy: .adaptive).scene?.ops.count ?? 0 }
    }

    /// One instrumented run of `input`: units, checks, the text measured, the gaps between checks.
    static func instrumented(_ input: Input) -> [Stage] {
        let out = [Stage(), Stage(), Stage()]
        let recorders = [Recorder(), Recorder(), Recorder()]
        let controls = recorders.map { r -> Control in
            let c = Control(workBudget: viewBudget) {
                r.record()
                return false
            }
            r.control = c
            return c
        }
        let measurers = [Counting(), Counting(), Counting()]
        stages(input, control: { controls[$0] }, measurer: { measurers[$0] }) { s, body in
            let t0 = wallNow()
            body()
            let t1 = wallNow()
            recorders[s].gaps(t0, t1, total: controls[s].workUsed, out[s])
        }
        for s in 0..<3 {
            out[s].units = controls[s].workUsed
            out[s].checks = recorders[s].times.count
            out[s].requests = measurers[s].requests
            out[s].measured = measurers[s].units
            out[s].stopped = controls[s].stopReason.map { $0 == .workBudget ? "WORK_BUDGET" : "CANCELLED" } ?? ""
        }
        return out
    }

    static func probe(_ input: Input, rounds: Int, quick: Bool = false) -> [Stage] {
        // Two instrumented runs; each stage keeps the one with the shorter longest gap, so a pause in
        // one run is not taken for work the budget does not see.
        let out = instrumented(input)
        let again = quick ? out : instrumented(input)
        for s in 0..<3 {
            if again[s].gapNs < out[s].gapNs {
                out[s].gapNs = again[s].gapNs
                out[s].gapUnits = again[s].gapUnits
            }
            if again[s].tailNs < out[s].tailNs {
                out[s].tailNs = again[s].tailNs
                out[s].tailUnits = again[s].tailUnits
            }
        }
        // Timed runs, with the views' budget and no clock in the check.
        let plain = TestTextMeasurer()
        for _ in 0..<rounds {
            stages(input, control: { _ in Control(workBudget: viewBudget) }, measurer: { _ in plain }) { s, body in
                let c0 = cpuNow()
                let t0 = wallNow()
                body()
                let t1 = wallNow()
                let c1 = cpuNow()
                if t1 - t0 < out[s].wall { out[s].wall = t1 - t0 }
                if c1 &- c0 < out[s].cpu { out[s].cpu = c1 &- c0 }
            }
        }
        return out
    }

    static let header = "group\tname\tlength\tstage\tunits\tchecks\trequests\tmeasured\tstopped\twall_ns\tcpu_ns\tgap_ns\tgap_units\ttail_ns\ttail_units"

    static func run(_ bundle: URL, out: URL?, rounds: Int, platform: String) {
        let inputs = self.inputs(bundle)
        let started = wallNow()
        // One untimed pass over everything first, as the Kotlin probe does for its JIT.
        let warmMeasurer = TestTextMeasurer()
        // MERFOLK_BUDGET_QUICK=1: no warm-up pass and one instrumented run, for inputs that take
        // seconds each (where noise does not matter, and every run costs).
        let quick = ProcessInfo.processInfo.environment["MERFOLK_BUDGET_QUICK"] == "1"
        if !quick {
            for input in inputs { stages(input, control: { _ in Control(workBudget: viewBudget) }, measurer: { _ in warmMeasurer }) { _, body in body() } }
        }
        let warm = wallNow()
        var text = "# render-limits probe, swift, \(platform), rounds \(rounds), warm-up pass \((warm - started) / 1_000_000) ms\n"
        text += header + "\n"
        let names = ["parse", "scene", "adaptive"]
        for (i, input) in inputs.enumerated() {
            let stages = probe(input, rounds: rounds, quick: quick)
            for s in 0..<3 {
                let st = stages[s]
                if s > 0 && st.wall == UInt64.max { continue }
                let name = input.name.replacingOccurrences(of: "\t", with: " ").replacingOccurrences(of: "\n", with: " ")
                text += "\(input.group)\t\(name)\t\(input.source.utf16.count)\t\(names[s])\t\(st.units)\t\(st.checks)\t\(st.requests)\t\(st.measured)\t\(st.stopped)"
                text += "\t\(st.wall)\t\(st.cpu)\t\(st.gapNs)\t\(st.gapUnits)\t\(st.tailNs)\t\(st.tailUnits)\n"
            }
            if i % 500 == 0 { FileHandle.standardError.write(Data("budget probe: \(i + 1) / \(inputs.count)\n".utf8)) }
        }
        if let out {
            try? FileManager.default.createDirectory(at: out.deletingLastPathComponent(), withIntermediateDirectories: true)
            try? text.write(to: out, atomically: true, encoding: .utf8)
            print("budget probe: wrote \(out.path) (\(inputs.count) inputs, \((wallNow() - started) / 1_000_000) ms)")
        } else {
            print(text, terminator: "")
        }
        if sink == -1 { print(sink) }
    }

    /// What reading each clock costs here, in nanoseconds per read: the views read one at every check.
    static func clocks() {
        let n = 2_000_000
        for pass in 0..<2 {
            var acc: UInt64 = 0
            let t0 = wallNow()
            for _ in 0..<n { acc &+= wallNow() }
            let t1 = wallNow()
            for _ in 0..<n { acc &+= cpuNow() }
            let t2 = wallNow()
            let c = Control(workBudget: viewBudget)
            for _ in 0..<n { _ = c.charge(1) }
            let t3 = wallNow()
            let lock = LockProbe()
            for _ in 0..<n { lock.touch() }
            let t4 = wallNow()
            if pass == 1 {
                print("clock\tns_per_read")
                print("wall (DispatchTime.now)\t" + String(format: "%.1f", Double(t1 - t0) / Double(n)))
                print("thread cpu (CLOCK_THREAD_CPUTIME_ID)\t" + String(format: "%.1f", Double(t2 - t1) / Double(n)))
                print("Control.charge, no check\t" + String(format: "%.1f", Double(t3 - t2) / Double(n)))
                print("a lock taken and released\t" + String(format: "%.1f", Double(t4 - t3) / Double(n)))
            }
            sink &+= Int(truncatingIfNeeded: acc)
        }
    }

    /// The lock RenderControl takes at every check (OSAllocatedUnfairLock; NSLock where there is no `os`).
    final class LockProbe: @unchecked Sendable {
        #if canImport(os)
        private let lock = OSAllocatedUnfairLock(initialState: 0)
        func touch() { lock.withLock { $0 &+= 1 } }
        #else
        private let lock = NSLock()
        private var value = 0
        func touch() {
            lock.lock()
            value &+= 1
            lock.unlock()
        }
        #endif
    }

    /// `budget <bundle> <out or -> [rounds]` or `clocks`; false for anything else.
    static func main(_ args: [String]) -> Bool {
        switch args.first {
        case "budget" where args.count > 1:
            let out = args.count > 2 && args[2] != "-" ? URL(fileURLWithPath: args[2]) : nil
            let rounds = args.count > 3 ? Int(args[3]) ?? 3 : 3
            let platform = ProcessInfo.processInfo.environment["MERFOLK_PLATFORM"] ?? ProcessInfo.processInfo.operatingSystemVersionString
            run(URL(fileURLWithPath: args[1]), out: out, rounds: rounds, platform: platform)
            return true
        case "clocks":
            clocks()
            return true
        default:
            return false
        }
    }
}
