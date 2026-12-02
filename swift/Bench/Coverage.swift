// The performance gate's budget coverage check (docs/testing.md, "Performance gate";
// docs/design/2026-12-01-render-limits.md, test plan item 1): the Swift twin of Coverage.kt in
// merfolk-core's bench source set. Port changes line by line.
//
// Work units are a bound on time only if every loop charges in proportion to its time and checks
// often. For every input of the gate (the conformance corpus, the hostile set, the render-limits
// audit's inputs, the scale and regression inputs, and the coverage entries of work that is not a
// render), stage by stage (the lenient parse, the as-authored scene, the adaptive scene at 390 points,
// each with its own Control at the views' budget), it measures the thread's CPU time and the longest
// stretch of CPU time between two of the Control's checks (or between a stage's start or end and its
// nearest check). Then:
//
//  - time per unit: a stage of at least minStageMs must spend at most k times the corpus's median
//    time per unit (the median over the stages of the conformance corpus, less its fuzz regressions,
//    that charge at least medianUnits: enough that a stage's fixed cost is not its time, few enough
//    that there are hundreds of them; chosen by their units, so they are the same stages in every run
//    and both languages, not by their time, which noise moves across the line);
//  - stretch: no render stage may go longer than gMs without a check.
//
// How it measures, so that noise does not fail it (CPU time can only be made longer by noise: another
// process, a cold cache, a compilation, a collection; so the least of several runs is the honest
// estimate, and work the budget does not see stays long in every run):
//
//  - a warm-up pass first, one untimed run of every input (the audit's too), so every code path is
//    compiled and its data in the caches before it is timed; instrumented and plain runs alternate, so
//    the JIT has seen both before it compiles (a kind of run it has not seen would throw away compiled
//    code, and the run after it would go on interpreted for a while: a long stretch that is not the
//    core's);
//  - then `pairs` pairs of runs of each input (one for a heavy one), each an instrumented run (a clock
//    read at every check, for the stretches) and a plain run (the same Control and measurer, no clock
//    read): a stage's CPU time is the least of all its runs;
//  - a stage's longest stretch is the least, over its instrumented runs, of each run's longest;
//  - an input with a stage over `confirmShare` of k or gMs is measured again, up to `confirmPairs` more
//    pairs (`confirmPairsHeavy` for a heavy one), until none is, with the calibration workload run
//    beside each pair: it is judged by that calibration (at most `localCap` times the gate's least), so
//    a runner or a JIT that is slower for a while, which slows both, is not taken for uncharged work;
//  - what a stage returns (the model, the scene) is freed after its time is taken: keeping or freeing
//    it is the host's work (a view keeps the scene it draws; on the JVM a collector frees it on its own
//    threads), not the render's;
//  - times are thread CPU time (load moves it little; a busy runner's wall time is several times it),
//    and the absolute ones (minStageMs, gMs) are on the reference machine: divided by the calibration
//    workload's least CPU time here (over runs before, between and after the inputs, and the wall-time
//    check's) and multiplied by its least there (calibrationRefNs), so a machine's speed cancels out.
//    The per-unit check is a ratio of two times made here, so it needs no calibration.
//
// An input whose work is known not to be charged or checked yet (tools/perf/coverage-exceptions.tsv,
// with its numbers and why) is reported, not failed; one listed whose stages are all under two thirds
// of k and gMs is named, so the list can shrink.
//
// K and G come from the data (docs/testing.md, "Performance gate"): over every input, the stages that
// charge their work spend at most 15 to 27 times the corpus's median per unit, and those that do not
// at least 60 (a kanban ticket's parse, near 1 ms) and mostly hundreds to thousands; k = 50 sits in
// that gap, about twice the highest charged stage. gMs = 10 is about 0.25 s on an A53-class phone and
// 40 ms on an iPhone 8; the longest stretch of an input not listed is at most half of it in every run.

#if os(macOS) || os(Linux)
import Foundation
@_spi(Preview) import MerfolkCore

enum Coverage {
    /// A stage may spend at most this many times the corpus's median time per unit.
    static let k = 50.0
    /// The longest stretch without a check, in milliseconds of CPU time on the reference machine.
    static let gMs = 10.0
    /// Only stages at least this long (reference milliseconds) are held to `k`: below it a stage's fixed cost is its time.
    static let minStageMs = 1.0
    /// The corpus's median time per unit is over its stages that charge at least this many units (721 of them on 2026-12-01).
    static let medianUnits = 256
    /// The calibration workload's (`Gate.calibrationWork`) least CPU time on the reference machine, an M5
    /// Pro (a release build), in nanoseconds: the median of the gate's own measure there in five runs on
    /// 2026-12-01, at a load average of 4 to 10 (1,950 to 2,063 us).
    static let calibrationRefNs = 2_050_000.0
    /// Pairs of runs (one instrumented, one plain) of each input after the warm-up; a heavy input gets one.
    static let pairs = 2
    /// An input whose first measured run took longer than this (CPU nanoseconds here) is heavy.
    static let heavyNs: UInt64 = 100_000_000
    /// A stage over this share of k or gMs after its runs is measured again.
    static let confirmShare = 0.5
    /// At most this many more pairs of runs to confirm a stage over `confirmShare` of k or gMs; of a heavy input, `confirmPairsHeavy`.
    static let confirmPairs = 4
    static let confirmPairsHeavy = 2
    /// An input measured again is judged with the calibration workload's least run beside its runs, at most
    /// this many times the gate's least: a machine or a JIT that is slower for a while slows both.
    static let localCap = 2.0
    /// A calibration run between every this many inputs.
    static let calibrateEvery = 250
    /// A listed input whose stages are all under this share of k and gMs is named as one to take off the list.
    static let listedShare = 2.0 / 3.0
    static let language = "swift"

    static func cpuNow() -> UInt64 { Budget.cpuNow() }

    /// What a gate input is: a render (three stages), or work that is not a render (one stage).
    enum Kind {
        case render, lexer, validate, markdown

        var stages: [String] {
            switch self {
            case .render: return ["parse", "scene", "adaptive"]
            case .lexer: return ["lex"]
            case .validate: return ["validate"]
            case .markdown: return ["split"]
            }
        }
    }

    /// One stage's numbers: work units, checks, measure requests and measured UTF-16 units, CPU time, and the longest stretch without a check.
    final class Stage {
        var units = 0
        var checks = 0
        var requests = 0
        var measured = 0
        var stopped = false
        var cpu = UInt64.max
        var gap = UInt64.max
        var ran = false
    }

    /// Records the CPU time at each check of one stage, keeping only the longest stretch; `recording` false for a plain run.
    final class Stretch: @unchecked Sendable {
        // @unchecked: one render's, used on one thread.
        let recording: Bool
        var checks = 0
        var last: UInt64 = 0
        var longest: UInt64 = 0

        init(_ recording: Bool) { self.recording = recording }

        func start() {
            if !recording { return }
            checks = 0
            last = cpuNow()
            longest = 0
        }

        func check() {
            if !recording { return }
            let t = cpuNow()
            if t &- last > longest { longest = t &- last }
            last = t
            checks += 1
        }

        func end() {
            if !recording { return }
            let t = cpuNow()
            if t &- last > longest { longest = t &- last }
        }
    }

    nonisolated(unsafe) static var sink = 0
    static let merfolk = Merfolk()
    static let phone = Viewport(WidthClass.of(390))

    /// One run of `c`'s stages. `instrumented`: each stage's Control records its checks and the measurer
    /// counts its text, into `out`; otherwise only CPU time. Both kinds of run use the same Control (with
    /// a check) and the same measurer, so they run the same code; a plain run reads no clock at a check.
    static func run(_ c: Gate.Input, _ out: [Stage], instrumented: Bool) {
        switch c.kind {
        case .render: render(c, out, instrumented: instrumented)
        case .lexer:
            single(out[0], instrumented) {
                let control = Control()
                sink &+= MarkedInline.lexAlone(c.source, control)
                return control.workUsed
            }
        case .validate:
            single(out[0], instrumented) {
                let v = merfolk.validate(c.source)
                sink &+= v.toPromptText().utf16.count &+ v.toJson().utf16.count
                return c.source.utf16.count
            }
        case .markdown:
            single(out[0], instrumented) {
                sink &+= MermaidMarkdown.split(c.source, isComplete: false).count
                return c.source.utf16.count
            }
        }
    }

    static func single(_ stage: Stage, _ instrumented: Bool, _ body: () -> Int) {
        let c0 = cpuNow()
        let units = body()
        let c1 = cpuNow()
        stage.ran = true
        if c1 &- c0 < stage.cpu { stage.cpu = c1 &- c0 }
        if instrumented {
            stage.units = units
            stage.checks = 1
            stage.gap = 0
        }
    }

    static func render(_ c: Gate.Input, _ out: [Stage], instrumented: Bool) {
        let stretch = Stretch(instrumented)
        let counting = Budget.Counting()

        func control() -> Control {
            Control(workBudget: Budget.viewBudget) {
                stretch.check()
                return false
            }
        }

        // Returns what `body` returns, so the caller frees it after the stage's time is taken.
        func around<T>(_ stage: Stage, _ control: Control, _ body: () -> T) -> T {
            counting.requests = 0
            counting.units = 0
            stretch.start()
            let c0 = cpuNow()
            let result = body()
            let c1 = cpuNow()
            stretch.end()
            stage.ran = true
            // Both kinds of run count (reading the clock at each check costs a little), so one slow
            // run is not taken for uncharged work.
            if c1 &- c0 < stage.cpu { stage.cpu = c1 &- c0 }
            if instrumented {
                stage.units = control.workUsed
                stage.checks = stretch.checks
                stage.requests = counting.requests
                stage.measured = counting.units
                stage.stopped = control.stopReason != nil
                if stretch.longest < stage.gap { stage.gap = stretch.longest }
            }
            return result
        }
        let parseControl = control()
        let parsed = around(out[0], parseControl) { merfolk.parse(c.source, control: parseControl) }
        guard let m = parsed.model else { return }
        let sceneControl = control()
        let scene = around(out[1], sceneControl) { merfolk.scene(m, counting, control: sceneControl) }
        sink &+= scene.scene?.ops.count ?? 0
        let adaptiveControl = control()
        let adaptive = around(out[2], adaptiveControl) {
            merfolk.scene(m, counting, control: adaptiveControl, viewport: phone, policy: .adaptive)
        }
        sink &+= adaptive.scene?.ops.count ?? 0
    }

    /// What the last `measure` did, for the report: how long each part took and how many inputs it measured again.
    nonisolated(unsafe) static var phases = ""

    /// Each input's calibration beside the runs that measured it again (its least CPU time), or `UInt64.max`.
    nonisolated(unsafe) static var local: [UInt64] = []

    /// Each input's stages: units and checks (one instrumented run), and, with `timed`, CPU time and
    /// stretches (the warm-up, the pairs of runs and the confirmations above). `calibrations` gets the
    /// calibration workload's CPU time of each of its runs.
    static func measure(_ inputs: [Gate.Input], timed: Bool, _ calibrations: inout [UInt64]) -> [[Stage]] {
        var result: [[Stage]] = []
        result.reserveCapacity(inputs.count)
        var heavy = [Bool](repeating: false, count: inputs.count)
        local = [UInt64](repeating: .max, count: inputs.count)
        let t0 = now()
        if timed {
            for (i, c) in inputs.enumerated() { run(c, [Stage(), Stage(), Stage()], instrumented: i % 2 == 0) }
        }
        let t1 = now()
        for (i, c) in inputs.enumerated() {
            if timed && i % calibrateEvery == 0 { calibrate(&calibrations) }
            let stages = [Stage(), Stage(), Stage()]
            let c0 = cpuNow()
            run(c, stages, instrumented: true)
            heavy[i] = cpuNow() &- c0 > heavyNs
            if timed {
                run(c, stages, instrumented: false)
                if !heavy[i] {
                    for _ in 1..<pairs {
                        run(c, stages, instrumented: true)
                        run(c, stages, instrumented: false)
                    }
                }
            }
            result.append(stages)
            if timed && i % 1000 == 0 { FileHandle.standardError.write(Data("perf gate (\(language)): coverage \(i + 1) / \(inputs.count)\n".utf8)) }
        }
        if !timed { return result }
        calibrate(&calibrations)
        let t2 = now()
        let confirmed = confirm(inputs, result, heavy, calibrations)
        calibrate(&calibrations)
        let t3 = now()
        phases = "warm-up " + fmt("%.1f", Double(t1 - t0) / 1e9) + " s, \(pairs) pairs of runs " + fmt("%.1f", Double(t2 - t1) / 1e9)
            + " s (\(heavy.filter { $0 }.count) heavy inputs: one), \(confirmed) inputs measured again " + fmt("%.1f", Double(t3 - t2) / 1e9) + " s"
            + beside(calibrations)
        return result
    }

    /// Measures again, a pair of runs at a time, each input with a stage over `confirmShare` of k or gMs,
    /// until none is or `confirmPairs` more pairs ran, with three calibration runs before each pair (the
    /// input's `local` calibration). Returns how many inputs it measured again.
    static func confirm(_ inputs: [Gate.Input], _ stages: [[Stage]], _ heavy: [Bool], _ calibrations: [UInt64]) -> Int {
        let b = basis(inputs, stages, calibrations)
        var count = 0
        for (i, c) in inputs.enumerated() {
            if !over(b, c, stages[i], confirmShare, b.toRef) { continue }
            count += 1
            var left = heavy[i] ? confirmPairsHeavy : confirmPairs
            while left > 0 && over(b, c, stages[i], confirmShare, toRef(b, i)) {
                for _ in 0..<3 {
                    let c0 = cpuNow()
                    sink &+= Gate.calibrationWork()
                    local[i] = min(local[i], cpuNow() &- c0)
                }
                run(c, stages[i], instrumented: true)
                run(c, stages[i], instrumented: false)
                left -= 1
            }
        }
        return count
    }

    /// How much slower than the gate's least the calibration beside the inputs measured again ran, at most, for the report.
    static func beside(_ calibrations: [UInt64]) -> String {
        var most: UInt64 = 0
        for l in local where l != .max && l > most { most = l }
        if most == 0 { return "" }
        return " (the calibration beside them at most " + fmt("%.2f", Double(most) / Double(calibrations.min() ?? 1)) + " times the least)"
    }

    /// Three runs of the calibration workload, each one's CPU time into `calibrations`.
    static func calibrate(_ calibrations: inout [UInt64]) {
        for _ in 0..<3 {
            let c0 = cpuNow()
            sink &+= Gate.calibrationWork()
            calibrations.append(cpuNow() &- c0)
        }
    }

    /// What the check compares with: the calibration (its least run), the factor to the reference machine, and the corpus's median time per unit.
    struct Basis {
        let calibration: Double
        let toRef: Double
        let minStage: Double
        let median: Double
        let medianStages: Int
    }

    static func basis(_ inputs: [Gate.Input], _ stages: [[Stage]], _ calibrations: [UInt64]) -> Basis {
        let calibration = Double(calibrations.min() ?? 1)
        let toRef = calibrationRefNs / calibration
        var perUnit: [Double] = []
        for (i, c) in inputs.enumerated() where legitimate(c) {
            for s in stages[i] where s.ran && s.units >= medianUnits { perUnit.append(Double(s.cpu) / Double(s.units)) }
        }
        perUnit.sort()
        let median = perUnit.isEmpty ? 1.0 : perUnit[perUnit.count / 2]
        return Basis(calibration: calibration, toRef: toRef, minStage: minStageMs * 1e6 / toRef, median: median, medianStages: perUnit.count)
    }

    /// The factor from CPU time here to the reference machine's for input `i`: by its `local` calibration
    /// when it was measured again (never less than the gate's least, nor more than `localCap` times it),
    /// else by the gate's.
    static func toRef(_ b: Basis, _ i: Int) -> Double {
        let l = i < local.count ? local[i] : .max
        if l == .max { return b.toRef }
        return calibrationRefNs / min(max(Double(l), b.calibration), localCap * b.calibration)
    }

    /// `s`'s time per unit as a multiple of the corpus's median (infinity for a stage that charged nothing).
    static func ratio(_ b: Basis, _ s: Stage) -> Double { s.units > 0 ? Double(s.cpu) / Double(s.units) / b.median : Double.infinity }

    /// Whether a stage of `c` is over `share` of k (a stage held to it) or of gMs (a render's stretch, at `toRef`).
    static func over(_ b: Basis, _ c: Gate.Input, _ stages: [Stage], _ share: Double, _ toRef: Double) -> Bool {
        for s in stages where s.ran {
            if Double(s.cpu) >= b.minStage && ratio(b, s) > share * k { return true }
            if c.kind == .render && Double(s.gap) * toRef / 1e6 > share * gMs { return true }
        }
        return false
    }

    /// The inputs tools/perf/coverage-exceptions.tsv lists (its first column).
    static func readExceptions(_ url: URL) -> Set<String> {
        guard let text = try? String(contentsOf: url, encoding: .utf8) else { return [] }
        var result = Set<String>()
        for line in text.split(separator: "\n", omittingEmptySubsequences: true) {
            if line.hasPrefix("#") || line.hasPrefix("input\t") { continue }
            if let key = line.split(separator: "\t", omittingEmptySubsequences: false).first { result.insert(String(key)) }
        }
        return result
    }

    static func legitimate(_ c: Gate.Input) -> Bool { c.corpus && c.family != "fuzz-regressions" && c.kind == .render }

    /// The coverage check: fails `failures` for each stage over `k` or `gMs` of an input tools/perf/coverage-exceptions.tsv does not list.
    static func check(
        _ inputs: [Gate.Input], _ stages: [[Stage]], _ calibrations: [UInt64], _ exceptions: Set<String>,
        _ failures: inout [String], _ notes: inout [String], out: URL?
    ) {
        let b = basis(inputs, stages, calibrations)
        var known = 0
        var ratios: [(Double, String, String)] = []
        var gaps: [(Double, String, String)] = []
        var rows = ""
        var held = 0
        func report(_ key: String, _ check: String, _ message: String) {
            if exceptions.contains(key) {
                known += 1
                notes.append("coverage: known (\(check)): \(message)")
            } else {
                failures.append("coverage (\(check)): \(message)")
            }
        }
        for (i, c) in inputs.enumerated() {
            for (j, name) in c.kind.stages.enumerated() {
                let s = stages[i][j]
                if !s.ran { continue }
                let ms = Double(s.cpu) * toRef(b, i) / 1e6
                let ratio = ratio(b, s)
                let gapMs = Double(s.gap) * toRef(b, i) / 1e6
                let render = c.kind == .render
                rows += "\(c.key)\t\(name)\t\(s.units)\t\(s.checks)\t\(s.cpu)\t\(render ? s.gap : 0)\t" + fmt("%.3f", ms) + "\t"
                    + fmt("%.2f", Double(s.cpu) >= b.minStage ? ratio : 0) + "\t" + fmt("%.3f", render ? gapMs : 0) + "\n"
                if Double(s.cpu) >= b.minStage {
                    held += 1
                    if !exceptions.contains(c.key) { ratios.append((ratio, c.key, name)) }
                    if ratio > k {
                        let message = "\(c.key) \(name): " + fmt("%.1f", ms) + " ms for \(s.units) units, " + fmt("%.0f", Double(s.cpu) / Double(max(1, s.units)))
                            + " ns a unit here, " + fmt("%.0f", ratio) + "x the corpus median of " + fmt("%.0f", b.median) + " ns (limit " + fmt("%.0f", k) + "x)"
                        report(c.key, "per-unit", message)
                    }
                }
                if render {
                    if !exceptions.contains(c.key) { gaps.append((gapMs, c.key, name)) }
                    if gapMs > gMs {
                        let message = "\(c.key) \(name): " + fmt("%.1f", gapMs) + " ms without a check (limit " + fmt("%.0f", gMs) + " ms), "
                            + "\(s.checks) checks in " + fmt("%.1f", ms) + " ms for \(s.units) units"
                        report(c.key, "stretch", message)
                    }
                }
            }
        }
        var keys: [String: Int] = [:]
        for (i, c) in inputs.enumerated() { keys[c.key] = i }
        for e in exceptions.sorted(by: { $0.utf16.lexicographicallyPrecedes($1.utf16) }) {
            if let i = keys[e] {
                if !over(b, inputs[i], stages[i], listedShare, toRef(b, i)) {
                    notes.append("coverage: listed, but every stage is under two thirds of k and gMs here: \(e) (take it off coverage-exceptions.tsv once both languages agree)")
                }
            } else {
                failures.append("coverage: coverage-exceptions.tsv lists \(e), which is not an input of the gate")
            }
        }
        ratios.sort { $0.0 > $1.0 }
        gaps.sort { $0.0 > $1.0 }
        let spread = calibrations.sorted()
        print("perf gate (\(language)): coverage: calibration " + fmt("%.0f", b.calibration / 1000) + " us CPU, the least of \(spread.count) runs (median "
            + fmt("%.0f", Double(spread[spread.count / 2]) / 1000) + "; reference " + fmt("%.0f", calibrationRefNs / 1000) + " us); "
            + "corpus median " + fmt("%.0f", b.median) + " ns a unit over its \(b.medianStages) stages of \(medianUnits) units or more; \(held) stages of "
            + fmt("%.0f", minStageMs) + " ms or more held to " + fmt("%.0f", k) + "x; \(known) stage checks over k or gMs on the \(exceptions.count) inputs coverage-exceptions.tsv lists")
        if !phases.isEmpty { print("perf gate (\(language)): coverage: \(phases)") }
        print("perf gate (\(language)): coverage: highest time per unit, inputs not listed: " + ratios.prefix(8).map { "\($0.1) \($0.2) " + fmt("%.1f", $0.0) + "x" }.joined(separator: "; "))
        print("perf gate (\(language)): coverage: longest stretches without a check, inputs not listed (reference ms): " + gaps.prefix(8).map { "\($0.1) \($0.2) " + fmt("%.2f", $0.0) }.joined(separator: "; "))
        if let out {
            try? FileManager.default.createDirectory(at: out, withIntermediateDirectories: true)
            let text = "# budget coverage, \(language): calibration " + fmt("%.0f", b.calibration) + " ns (reference " + fmt("%.0f", calibrationRefNs) + "), corpus median "
                + fmt("%.1f", b.median) + " ns a unit\ninput\tstage\tunits\tchecks\tcpu_ns\tgap_ns\tref_ms\tratio\tgap_ref_ms\n" + rows
            try? text.write(to: out.appendingPathComponent("coverage-\(language).tsv"), atomically: true, encoding: .utf8)
        }
    }

    static func fmt(_ format: String, _ value: Double) -> String { String(format: format, value) }
}
#endif
