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
//    of at least medianStageMs: long enough that a stage's fixed cost is not its time, short enough
//    that there are hundreds of them);
//  - stretch: no render stage may go longer than gMs without a check.
//
// Times are thread CPU time (load moves it little; a busy runner's wall time is several times it),
// and the absolute ones (minStageMs, gMs) are on the reference machine: divided by the calibration
// workload's CPU time here and multiplied by its time there (calibrationRefNs), so a machine's speed
// cancels out. The per-unit check is a ratio of two times made here, so it needs no calibration. An
// input whose work is known not to be charged or checked yet (tools/perf/coverage-exceptions.tsv, with
// its numbers and why) is reported, not failed.
//
// K and G come from the data (docs/testing.md, "Performance gate"): over every input, the stages that
// charge their work spend at most 27 times the corpus's median per unit (15 to 27, both languages,
// every run), and those that do not at least 60 (a kanban ticket's parse, near 1 ms) and mostly
// hundreds to thousands; k = 50 sits in that gap, about twice the highest charged stage. Stretches without a check run on from 2 ms to 20 ms in Swift at the limits
// with no gap between them, so gMs = 10 (about 0.25 s on an A53-class phone, 40 ms on an iPhone 8),
// and every input over two thirds of k or gMs here is listed, so noise alone does not fail the gate.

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
    /// The corpus's median time per unit is over its stages at least this long (reference milliseconds).
    static let medianStageMs = 0.1
    /// The calibration workload's (`Gate.calibrationWork`) CPU time on the reference machine, an M5 Pro
    /// (a release build), in nanoseconds: the gate's own measure there on 2026-12-01, at a load average of 40.
    static let calibrationRefNs = 2_560_000.0
    /// An input whose stages took longer than this (CPU nanoseconds here) in its first run is timed once more, not three times.
    static let heavyNs: UInt64 = 100_000_000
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

    /// Records the CPU time at each check of one stage, keeping only the longest stretch.
    final class Stretch: @unchecked Sendable {
        // @unchecked: one render's, used on one thread.
        var checks = 0
        var last: UInt64 = 0
        var longest: UInt64 = 0

        func start() {
            checks = 0
            last = cpuNow()
            longest = 0
        }

        func check() {
            let t = cpuNow()
            if t &- last > longest { longest = t &- last }
            last = t
            checks += 1
        }

        func end() {
            let t = cpuNow()
            if t &- last > longest { longest = t &- last }
        }
    }

    nonisolated(unsafe) static var sink = 0
    static let merfolk = Merfolk()
    static let phone = Viewport(WidthClass.of(390))

    /// One run of `c`'s stages. `instrumented`: each stage's Control records its checks and the measurer
    /// counts its text, into `out`; otherwise a plain Control and the test measurer, and only CPU time.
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
        let stretch = Stretch()
        let counting = Budget.Counting()
        let plain = TestTextMeasurer()

        func control() -> Control {
            instrumented ? Control(workBudget: Budget.viewBudget) { stretch.check(); return false } : Control(workBudget: Budget.viewBudget)
        }

        func around(_ stage: Stage, _ control: Control, _ body: () -> Void) {
            counting.requests = 0
            counting.units = 0
            if instrumented { stretch.start() }
            let c0 = cpuNow()
            body()
            let c1 = cpuNow()
            stage.ran = true
            // The instrumented runs' time counts too (reading the clock at each check costs a little),
            // so one slow run is not taken for uncharged work.
            if c1 &- c0 < stage.cpu { stage.cpu = c1 &- c0 }
            if instrumented {
                stretch.end()
                stage.units = control.workUsed
                stage.checks = stretch.checks
                stage.requests = counting.requests
                stage.measured = counting.units
                stage.stopped = control.stopReason != nil
                if stretch.longest < stage.gap { stage.gap = stretch.longest }
            }
        }
        let measurer: any TextMeasurer = instrumented ? counting : plain
        let parseControl = control()
        var model: DiagramModel?
        around(out[0], parseControl) { model = merfolk.parse(c.source, control: parseControl).model }
        guard let m = model else { return }
        let sceneControl = control()
        around(out[1], sceneControl) { sink &+= merfolk.scene(m, measurer, control: sceneControl).scene?.ops.count ?? 0 }
        let adaptiveControl = control()
        around(out[2], adaptiveControl) {
            sink &+= merfolk.scene(m, measurer, control: adaptiveControl, viewport: phone, policy: .adaptive).scene?.ops.count ?? 0
        }
    }

    /// Each input's stages: units and checks (one instrumented run), and, with `timed`, CPU time and stretches.
    static func measure(_ inputs: [Gate.Input], timed: Bool, _ calibrations: inout [UInt64]) -> [[Stage]] {
        var result: [[Stage]] = []
        result.reserveCapacity(inputs.count)
        if timed {
            // One untimed pass first, as the Kotlin gate does for its JIT; the audit's inputs, which
            // take up to seconds, warm themselves.
            for c in inputs where c.family != "audit" { run(c, [Stage(), Stage(), Stage()], instrumented: false) }
        }
        for (i, c) in inputs.enumerated() {
            if timed && i % 250 == 0 { calibrations.append(calibration()) }
            let stages = [Stage(), Stage(), Stage()]
            let c0 = cpuNow()
            run(c, stages, instrumented: true)
            let first = cpuNow() &- c0
            if timed {
                // A second instrumented run, warm (the first may be the input's first), for the stretches.
                run(c, stages, instrumented: true)
                for _ in 0..<(first > heavyNs ? 1 : 3) { run(c, stages, instrumented: false) }
            }
            result.append(stages)
            if timed && i % 1000 == 0 { FileHandle.standardError.write(Data("perf gate (swift): coverage \(i + 1) / \(inputs.count)\n".utf8)) }
        }
        if timed { calibrations.append(calibration()) }
        return result
    }

    /// The calibration workload's best CPU time of three runs, in nanoseconds.
    static func calibration() -> UInt64 {
        var best = UInt64.max
        for _ in 0..<3 {
            let c0 = cpuNow()
            sink &+= Gate.calibrationWork()
            let t = cpuNow() &- c0
            if t < best { best = t }
        }
        return best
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
        let calibration = Double(calibrations.sorted()[calibrations.count / 2])
        let toRef = calibrationRefNs / calibration
        let minStage = minStageMs * 1e6 / toRef
        let medianStage = medianStageMs * 1e6 / toRef
        var perUnit: [Double] = []
        for (i, c) in inputs.enumerated() where legitimate(c) {
            for s in stages[i] where s.ran && s.units > 0 && Double(s.cpu) >= medianStage { perUnit.append(Double(s.cpu) / Double(s.units)) }
        }
        perUnit.sort()
        let median = perUnit.isEmpty ? 1.0 : perUnit[perUnit.count / 2]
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
                let ms = Double(s.cpu) * toRef / 1e6
                let ratio = s.units > 0 ? Double(s.cpu) / Double(s.units) / median : Double.infinity
                let gapMs = Double(s.gap) * toRef / 1e6
                let render = c.kind == .render
                rows += "\(c.key)\t\(name)\t\(s.units)\t\(s.checks)\t\(s.cpu)\t\(render ? s.gap : 0)\t" + fmt("%.3f", ms) + "\t"
                    + fmt("%.2f", Double(s.cpu) >= minStage ? ratio : 0) + "\t" + fmt("%.3f", render ? gapMs : 0) + "\n"
                if Double(s.cpu) >= minStage {
                    held += 1
                    ratios.append((ratio, c.key, name))
                    if ratio > k {
                        let message = "\(c.key) \(name): " + fmt("%.1f", ms) + " ms for \(s.units) units, " + fmt("%.0f", Double(s.cpu) / Double(max(1, s.units)))
                            + " ns a unit here, " + fmt("%.0f", ratio) + "x the corpus median of " + fmt("%.0f", median) + " ns (limit " + fmt("%.0f", k) + "x)"
                        report(c.key, "per-unit", message)
                    }
                }
                if render {
                    gaps.append((gapMs, c.key, name))
                    if gapMs > gMs {
                        let message = "\(c.key) \(name): " + fmt("%.1f", gapMs) + " ms without a check (limit " + fmt("%.0f", gMs) + " ms), "
                            + "\(s.checks) checks in " + fmt("%.1f", ms) + " ms for \(s.units) units"
                        report(c.key, "stretch", message)
                    }
                }
            }
        }
        let keys = Set(inputs.map { $0.key })
        for e in exceptions.sorted(by: { $0.utf16.lexicographicallyPrecedes($1.utf16) }) where !keys.contains(e) {
            failures.append("coverage: coverage-exceptions.tsv lists \(e), which is not an input of the gate")
        }
        ratios.sort { $0.0 > $1.0 }
        gaps.sort { $0.0 > $1.0 }
        print("perf gate (\(language)): coverage: calibration " + fmt("%.0f", calibration / 1000) + " us CPU (reference " + fmt("%.0f", calibrationRefNs / 1000) + " us); "
            + "corpus median " + fmt("%.0f", median) + " ns a unit over \(perUnit.count) stages of " + fmt("%.1f", medianStageMs) + " ms or more; \(held) stages of "
            + fmt("%.0f", minStageMs) + " ms or more held to " + fmt("%.0f", k) + "x; \(known) stage checks over k or gMs on the \(exceptions.count) inputs coverage-exceptions.tsv lists")
        print("perf gate (\(language)): coverage: highest time per unit: " + ratios.prefix(8).map { "\($0.1) \($0.2) " + fmt("%.1f", $0.0) + "x" }.joined(separator: "; "))
        print("perf gate (\(language)): coverage: longest stretches without a check (reference ms): " + gaps.prefix(8).map { "\($0.1) \($0.2) " + fmt("%.2f", $0.0) }.joined(separator: "; "))
        if let out {
            try? FileManager.default.createDirectory(at: out, withIntermediateDirectories: true)
            let text = "# budget coverage, \(language): calibration " + fmt("%.0f", calibration) + " ns (reference " + fmt("%.0f", calibrationRefNs) + "), corpus median "
                + fmt("%.1f", median) + " ns a unit\ninput\tstage\tunits\tchecks\tcpu_ns\tgap_ns\tref_ms\tratio\tgap_ref_ms\n" + rows
            try? text.write(to: out.appendingPathComponent("coverage-\(language).tsv"), atomically: true, encoding: .utf8)
        }
    }

    static func fmt(_ format: String, _ value: Double) -> String { String(format: format, value) }
}
#endif
