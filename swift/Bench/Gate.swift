// The performance gate (docs/testing.md, "Performance, size, coverage and mutation gates"): the Swift
// twin of Gate.kt in merfolk-core's bench source set. Port changes line by line. Runs on macOS and
// Linux (CI runs it on Linux).
//
// Two checks against baselines committed in tools/perf/:
//
//  - work units (work-units.tsv, shared with Kotlin): the units a Control is charged for parse, the
//    as-authored scene and the adaptive scene at 390 points, per input. Deterministic and the same in
//    both languages, so the check is exact and noise-free: any difference fails (like the API dumps),
//    and growth past workFamilyMargin for a family or workCaseMargin for one input is called out as a
//    regression.
//  - wall time (time-swift.tsv): the fastest of a few rounds per input, summed per family, against a
//    fixed calibration workload timed in the same process, so a faster or slower machine moves both.
//    CI machines are noisy, so it only fails on a large regression (timeFamilyMargin).
//
//   swift run -c release MerfolkBench gate tools/perf            check
//   swift run -c release MerfolkBench gate tools/perf update     rewrite work-units.tsv and time-swift.tsv

#if os(macOS) || os(Linux)
import Foundation
@_spi(Preview) import MerfolkCore

enum Gate {
    /// A family's units may grow by this fraction before the gate fails.
    static let workFamilyMargin = 0.10
    /// One input's units may grow by this fraction (and workCaseFloor units) before the gate fails.
    static let workCaseMargin = 0.50
    static let workCaseFloor = 1000
    /// A family's calibrated time may grow by this factor (and timeFloorUs) before the gate fails.
    static let timeFamilyMargin = 3.0
    /// All inputs' calibrated time may grow by this factor before the gate fails.
    static let timeTotalMargin = 2.0
    static let timeFloorUs = 2000.0
    static let language = "swift"

    struct Input {
        let family: String
        let name: String
        let source: String
        var key: String { "\(family)/\(name)" }
    }

    static func run(_ baselineDir: URL, update: Bool, rounds: Int, warmups: Int) -> Int32 {
        let inputs = self.inputs()
        let units = inputs.map(self.units)
        let (times, calibration) = time(inputs, rounds: rounds, warmups: warmups)
        let workFile = baselineDir.appendingPathComponent("work-units.tsv")
        let timeFile = baselineDir.appendingPathComponent("time-\(language).tsv")
        let timeNow = familyTimes(inputs, times)
        if update {
            try? FileManager.default.createDirectory(at: baselineDir, withIntermediateDirectories: true)
            do {
                try workText(inputs, units).write(to: workFile, atomically: true, encoding: .utf8)
                try timeText(timeNow, calibration).write(to: timeFile, atomically: true, encoding: .utf8)
            } catch {
                FileHandle.standardError.write(Data("perf gate (\(language)): \(error)\n".utf8))
                return 1
            }
            print("perf gate (\(language)): wrote \(workFile.path) (\(inputs.count) inputs) and \(timeFile.path)")
            return 0
        }
        // MERFOLK_PERF_OUT=<dir>: also write what this run measured there (CI uploads it), so a
        // baseline can be taken from a CI machine.
        if let out = ProcessInfo.processInfo.environment["MERFOLK_PERF_OUT"] {
            let dir = URL(fileURLWithPath: out)
            try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
            try? workText(inputs, units).write(to: dir.appendingPathComponent("work-units.tsv"), atomically: true, encoding: .utf8)
            try? timeText(timeNow, calibration).write(to: dir.appendingPathComponent("time-\(language).tsv"), atomically: true, encoding: .utf8)
        }
        var failures: [String] = []
        var notes: [String] = []
        checkWork(inputs, units, readWork(workFile), &failures, &notes)
        checkTime(timeNow, calibration, readTime(timeFile), &failures, &notes)
        for n in notes { print(n) }
        if failures.isEmpty {
            print("perf gate (\(language)): passed (\(inputs.count) inputs; calibration \(String(format: "%.0f", calibration)) us)")
            return 0
        }
        var text = "perf gate (\(language)): \(failures.count) failure(s):\n"
        for f in failures { text += "  \(f)\n" }
        text += "If the change is intended, run swift run -c release MerfolkBench gate tools/perf update and commit tools/perf/ (docs/testing.md).\n"
        FileHandle.standardError.write(Data(text.utf8))
        return 1
    }

    static func inputs() -> [Input] {
        var result = cases().map { Input(family: $0.family, name: $0.name, source: $0.source) }
        for (name, source) in Scale.cases() { result.append(Input(family: "scale", name: name, source: source)) }
        for (name, source) in Regressions.cases() { result.append(Input(family: "regression", name: name, source: source)) }
        return result
    }

    /// Units charged for parse, the as-authored scene and the adaptive scene, each with its own Control.
    static func units(_ c: Input) -> [Int] {
        let parseControl = Control()
        guard let model = merfolk.parse(c.source, control: parseControl).model else { return [parseControl.workUsed, 0, 0] }
        let sceneControl = Control()
        _ = merfolk.scene(model, measurer, control: sceneControl)
        let adaptiveControl = Control()
        _ = merfolk.scene(model, measurer, control: adaptiveControl, viewport: phone, policy: .adaptive)
        return [parseControl.workUsed, sceneControl.workUsed, adaptiveControl.workUsed]
    }

    /// The fastest round per input, in microseconds (parse + scene + adaptive scene), and the fastest
    /// calibration run: three runs before each round, so a machine that slows down part way through
    /// slows both.
    static func time(_ inputs: [Input], rounds: Int, warmups: Int) -> ([Double], Double) {
        var best = [UInt64](repeating: .max, count: inputs.count)
        var bestCalibration = UInt64.max
        for round in -warmups..<rounds {
            for _ in 0..<3 {
                let t0 = now()
                sink &+= calibrationWork()
                let t = now() - t0
                if round >= 0 && t < bestCalibration { bestCalibration = t }
            }
            for (i, c) in inputs.enumerated() {
                let t0 = now()
                if let model = merfolk.parse(c.source).model {
                    sink &+= merfolk.scene(model, measurer).scene?.ops.count ?? 0
                    sink &+= merfolk.scene(model, measurer, viewport: phone, policy: .adaptive).scene?.ops.count ?? 0
                }
                let t = now() - t0
                if round >= 0 && t < best[i] { best[i] = t }
            }
        }
        return (best.map { Double($0) / 1000 }, Double(bestCalibration) / 1000)
    }

    static func familyTimes(_ inputs: [Input], _ times: [Double]) -> [(String, Double)] {
        var result: [String: Double] = [:]
        for (i, c) in inputs.enumerated() { result[c.family, default: 0] += times[i] }
        return result.keys.sorted { $0.utf16.lexicographicallyPrecedes($1.utf16) }.map { ($0, result[$0] ?? 0) }
    }

    /// A fixed workload like the core's: string building, hashing, sorting and double maths.
    static func calibrationWork() -> Int {
        var map: [String: Int] = [:]
        var values = [Double](repeating: 0, count: 20_000)
        var x: Int64 = 12345
        for i in 0..<20_000 {
            x = (x &* 1_103_515_245 &+ 12345) & 0x7fff_ffff
            let key = "node" + String(x % 4096) + "-" + String(i % 7)
            map[key, default: 0] += 1
            values[i] = Double(x % 100_000).squareRoot() * 1.5 + Double(i)
        }
        values.sort()
        var sum = 0.0
        for v in values { sum += v / (1.0 + v) }
        return map.count + Int(sum)
    }

    // MARK: Work units

    static let workHeader = "input\tparse\tscene\tadaptive"

    static func workText(_ inputs: [Input], _ units: [[Int]]) -> String {
        var text = "# Work units per input (tools/perf, docs/testing.md). Shared by Kotlin and Swift; rewritten by the perf gate's update.\n"
        text += workHeader + "\n"
        for (i, c) in inputs.enumerated() {
            text += "\(c.key)\t\(units[i][0])\t\(units[i][1])\t\(units[i][2])\n"
        }
        return text
    }

    static func readWork(_ url: URL) -> [(String, [Int])] {
        guard let text = try? String(contentsOf: url, encoding: .utf8) else { return [] }
        var result: [(String, [Int])] = []
        for line in text.split(separator: "\n", omittingEmptySubsequences: true) {
            if line.hasPrefix("#") || line == workHeader { continue }
            let cols = line.split(separator: "\t", omittingEmptySubsequences: false)
            guard cols.count >= 4 else { continue }
            result.append((String(cols[0]), [Int(cols[1]) ?? 0, Int(cols[2]) ?? 0, Int(cols[3]) ?? 0]))
        }
        return result
    }

    /// Units are exact, so any difference fails, like the API dumps: a change that is meant is committed
    /// with the rewritten baseline, and the diff shows which inputs moved. Kotlin and Swift share the file,
    /// so a change in one language only fails the other's gate. Growth past the margins is called out as
    /// a regression.
    static func checkWork(_ inputs: [Input], _ units: [[Int]], _ baselineRows: [(String, [Int])], _ failures: inout [String], _ notes: inout [String]) {
        if baselineRows.isEmpty {
            failures.append("work-units.tsv is missing or empty")
            return
        }
        var baseline: [String: [Int]] = [:]
        for (k, v) in baselineRows { baseline[k] = v }
        var familyNow: [String: Int] = [:]
        var familyBase: [String: Int] = [:]
        var changes: [String] = []
        var seen = Set<String>()
        func joined(_ u: [Int]) -> String { u.map(String.init).joined(separator: "/") }
        for (i, c) in inputs.enumerated() {
            let u = units[i]
            seen.insert(c.key)
            familyNow[c.family, default: 0] += u.reduce(0, +)
            guard let b = baseline[c.key] else {
                changes.append("new input \(c.key) (\(joined(u)))")
                continue
            }
            familyBase[c.family, default: 0] += b.reduce(0, +)
            if u != b {
                changes.append("\(c.key) \(joined(b)) -> \(joined(u)) (parse/scene/adaptive)")
                let n = u.reduce(0, +)
                let o = b.reduce(0, +)
                if n - o > workCaseFloor && Double(n) > Double(o) * (1 + workCaseMargin) {
                    failures.append("work: regression: \(c.key) grew from \(o) to \(n) units (more than \(pct(workCaseMargin)))")
                }
            }
        }
        for (k, _) in baselineRows where !seen.contains(k) { changes.append("input \(k) is gone") }
        for family in familyNow.keys.sorted(by: { $0.utf16.lexicographicallyPrecedes($1.utf16) }) {
            guard let b = familyBase[family], let n = familyNow[family] else { continue }
            if b > 0 && Double(n) > Double(b) * (1 + workFamilyMargin) {
                failures.append("work: regression: family \(family) grew from \(b) to \(n) units (more than \(pct(workFamilyMargin)))")
            }
        }
        for c in changes.prefix(20) { notes.append("work: \(c)") }
        if changes.count > 20 { notes.append("work: ... and \(changes.count - 20) more") }
        if !changes.isEmpty { failures.append("work: \(changes.count) input(s) differ from work-units.tsv (listed above)") }
        print("perf gate (\(language)): work units \(familyNow.values.reduce(0, +)) (baseline \(familyBase.values.reduce(0, +))), \(changes.count) difference(s)")
    }

    // MARK: Wall time

    static func timeText(_ families: [(String, Double)], _ calibration: Double) -> String {
        var text = "# Wall time per family (tools/perf, docs/testing.md): the fastest round per input, summed, in microseconds,\n"
        text += "# and the calibration workload's time on the same machine. Recorded by the perf gate's update.\n"
        text += "calibration\t" + String(format: "%.1f", calibration) + "\n"
        for (family, us) in families { text += family + "\t" + String(format: "%.1f", us) + "\n" }
        return text
    }

    static func readTime(_ url: URL) -> [String: Double] {
        guard let text = try? String(contentsOf: url, encoding: .utf8) else { return [:] }
        var result: [String: Double] = [:]
        for line in text.split(separator: "\n", omittingEmptySubsequences: true) where !line.hasPrefix("#") {
            let cols = line.split(separator: "\t", omittingEmptySubsequences: false)
            if cols.count >= 2, let v = Double(cols[1]) { result[String(cols[0])] = v }
        }
        return result
    }

    static func checkTime(_ families: [(String, Double)], _ calibration: Double, _ baseline: [String: Double], _ failures: inout [String], _ notes: inout [String]) {
        guard let baseCalibration = baseline["calibration"] else {
            failures.append("time-\(language).tsv is missing or has no calibration line")
            return
        }
        // Baseline times scaled to this machine's speed.
        let scale = calibration / baseCalibration
        print("perf gate (\(language)): family    time us   expected us   ratio")
        var total = 0.0
        var totalExpected = 0.0
        for (family, us) in families {
            guard let b = baseline[family] else { continue }
            let expected = b * scale
            total += us
            totalExpected += expected
            let ratio = us / expected
            print("perf gate (\(language)): " + pad(family, 12) + String(format: " %10.0f %12.0f %7.2f", us, expected, ratio))
            if ratio > timeFamilyMargin && us - expected > timeFloorUs {
                failures.append("time: family \(family) took " + String(format: "%.0f us, %.1fx the baseline's %.0f us on this machine (limit %.1fx)", us, ratio, expected, timeFamilyMargin))
            } else if ratio > 1.5 && us - expected > timeFloorUs {
                notes.append("time: family \(family) is " + String(format: "%.1fx the baseline (fails above %.1fx)", ratio, timeFamilyMargin))
            }
        }
        let ratio = total / totalExpected
        print("perf gate (\(language)): " + pad("ALL", 12) + String(format: " %10.0f %12.0f %7.2f", total, totalExpected, ratio))
        if ratio > timeTotalMargin {
            failures.append(String(format: "time: all inputs took %.0f us, %.1fx the baseline's %.0f us on this machine (limit %.1fx)", total, ratio, totalExpected, timeTotalMargin))
        }
    }

    static func pct(_ f: Double) -> String { "\(Int(f * 100))%" }
}

/// Generated inputs a few times larger than the corpus's, so growth that is fine on small diagrams but
/// faster than linear shows in the work units. The same strings as Scale in Gate.kt.
enum Scale {
    static func cases() -> [(String, String)] {
        var result: [(String, String)] = []
        for n in [40, 160] {
            result.append(("flowchart-\(n)", flowchart(n)))
            result.append(("sequence-\(n)", sequence(n)))
            result.append(("class-\(n)", classDiagram(n)))
            result.append(("state-\(n)", state(n)))
            result.append(("er-\(n)", er(n)))
            result.append(("gantt-\(n)", gantt(n)))
            result.append(("mindmap-\(n)", mindmap(n)))
        }
        return result
    }

    static func flowchart(_ n: Int) -> String {
        var s = "flowchart TD\n"
        for i in 0..<n {
            s += "  n\(i)[Node \(i)] --> n\((i + 1) % n)\n"
            if i % 3 == 0 { s += "  n\(i) --> n\((i * 7 + 3) % n)\n" }
        }
        return s
    }

    static func sequence(_ n: Int) -> String {
        var s = "sequenceDiagram\n"
        for i in 0..<n { s += "  p\(i % 8)->>p\((i * 3 + 1) % 8): message \(i)\n" }
        return s
    }

    static func classDiagram(_ n: Int) -> String {
        var s = "classDiagram\n"
        for i in 0..<n {
            s += "  class C\(i) {\n    +int field\(i)\n    +method\(i)()\n  }\n"
            s += "  C\(i) --> C\((i * 5 + 1) % n)\n"
        }
        return s
    }

    static func state(_ n: Int) -> String {
        var s = "stateDiagram-v2\n"
        for i in 0..<n { s += "  s\(i) --> s\((i * 3 + 1) % n): e\(i)\n" }
        return s
    }

    static func er(_ n: Int) -> String {
        var s = "erDiagram\n"
        for i in 0..<n { s += "  E\(i) ||--o{ E\((i * 7 + 1) % n) : rel\(i)\n" }
        return s
    }

    static func gantt(_ n: Int) -> String {
        var s = "gantt\n  dateFormat YYYY-MM-DD\n  section Work\n"
        for i in 0..<n {
            if i == 0 {
                s += "  Task 0 :t0, 2026-01-05, 3d\n"
            } else {
                s += "  Task \(i) :t\(i), after t\(i - 1), \(1 + i % 4)d\n"
            }
        }
        return s
    }

    static func mindmap(_ n: Int) -> String {
        var s = "mindmap\n  root((Root))\n"
        for i in 0..<n {
            s += "    Topic \(i)\n"
            s += "      Detail \(i)\n"
        }
        return s
    }
}

/// Inputs within the limits that did far more work than they charged (the render-limits audit,
/// tools/perf/budget/uncharged/, under the same names), so their units stay the same in both languages.
/// The same strings as Regressions in Gate.kt; most are cases in AdversarialInputTests too (some smaller there).
enum Regressions {
    static func cases() -> [(String, String)] {
        [
            ("architecture-group-slide", architectureGroupSlide()),
            ("config-theme-variable-probes", themeList()),
            (
                "config-yaml-flow-map-keys",
                "---\nconfig:\n  themeVariables:\n    nodeColors: {" + (0..<3_700).map { "v\($0): '!'" }.joined(separator: ", ") + "}\n---\npie\n\"a\" : 1\n"
            ),
            ("gitgraph-lexer-unclosed-string", "gitGraph\n" + rep("\"\\", (50_000 - 20 - 9) / 2)),
            ("journey-legend-charbreak", journeyLegend()),
            ("kanban-ticket-dollar-expand", kanbanTicketPatterns()),
            (
                "kanban-ticket-sanitize-per-card",
                "---\nconfig:\n  kanban:\n    ticketBaseUrl: 'https://e.x/&" + rep("#38;", 40) + rep("a", 20_000) + "'\n---\nkanban\ntodo\n"
                    + rep(" a@{ticket: x}\n", 1_980)
            ),
            ("mindmap-spaceline-hascomment", "mindmap\nroot\n" + rep(":::%\n:::\n \n", (50_000 - 13) / 11)),
            ("packet-resplit-full-oom", packet(4_096 * 2_000, "x")),
            ("packet-resplit-long-label", packet(4_096 * 100, String(repeating: "x", count: 2_000))),
            ("packet-resplit-newline-label-oom", packet(4_096 * 6, String(repeating: "x\n", count: 1_000))),
            ("radar-named-entry-indexof", radarNamedEntries()),
            ("radar-spoken-axis-label", radarLongAxisLabel()),
            ("sankey-prefix-suffix-per-node", sankeyPrefixSuffix()),
            (
                "sequence-activation-settle",
                "sequenceDiagram\nparticipant a\nparticipant b\n" + rep("activate a\n", 1_040) + rep("activate b\n", 2_270) + rep("deactivate a\n", 1_040)
            ),
            ("sequence-participant-lookup", sequenceLookup()),
            (
                "sequence-transcript-block-scan",
                "sequenceDiagram\nA->B:x\nalt\n" + rep("else\n", (50_000 - 27 - 4 - 9 * 999) / 5) + "end\n" + rep("loop\nend\n", 999)
            ),
            ("source-style-colons-no-hash", "flowchart TD\nA\nstyle A classDef" + rep(":", 49_900) + ";\n"),
            ("source-style-colons-pie-title", "pie title style classDef" + rep(":", 49_900) + ";\n\"a\" : 1\n"),
            ("xychart-spoken-category", "xychart-beta\nx-axis [" + rep("a", 33_500) + "]\n" + rep("bar [1]\n", 1_990)),
            // The parsers' statements whose items expand (AdversarialInputTests has the same strings): the
            // audit's where they are the same, else smaller, named with their size, where Mermaid's model is
            // ids × items itself.
            (
                "class-classdef-scan-300",
                "classDiagram\n" + (0..<300).map { "class c\($0)\n" }.joined() + "cssClass \"" + (0..<300).map { "c\($0)" }.joined(separator: ",")
                    + "\" " + String(repeating: "x", count: 4_000) + "\nclassDef " + list("y", 2_000) + " fill:#f00\n"
            ),
            ("class-cssclass-concat-1000", "classDiagram\nclass a\ncssClass \"" + list("a", 1_000) + "\" " + String(repeating: "x", count: 1_000) + "\n"),
            ("er-class-ids-x-names-300", "erDiagram\na\nclass " + list("a", 300) + " " + list("x", 300) + "\n"),
            ("flowchart-classdef-repeated-ids-300", "flowchart TD\nclassDef " + list("a", 300) + " " + list("x:1", 300) + "\nA:::a\n"),
            (
                "flowchart-click-repeated-ids-long-link",
                "flowchart TD\nA\nclick " + list("A", 12_000) + " href \"https://a.example/" + String(repeating: "%2541", count: 5_000) + "\"\n"
            ),
            ("quadrant-classdef-indexof-2000", "quadrantChart\n" + (0..<2_000).map { "classDef c\($0) radius:1\n" }.joined()),
            (
                "requirement-class-scan-400",
                "requirementDiagram\nelement a {\n}\nclass " + list("a", 400) + " " + list("x", 400) + "\nclassDef " + list("y", 200) + " fill:#f00\n"
            ),
            (
                "state-class-join-3000",
                "stateDiagram-v2\nclass " + list("a", 3_000) + " " + String(repeating: "c", count: 500) + "\n" + String(repeating: "a\n", count: 3_000)
            ),
            ("state-descriptions-copy-6000", "stateDiagram-v2\n" + String(repeating: "a:x\n", count: 6_000)),
            ("state-lexer-state-rescan", "stateDiagram-v2\n" + String(repeating: "state a ", count: 6_200) + "\n"),
            (
                "state-style-ids-x-styles",
                "stateDiagram-v2\nstyle a" + String(repeating: ",", count: 24_900) + " x" + String(repeating: ",", count: 24_900) + "x\n"
            ),
            // Gantt charts (AdversarialInputTests has the same strings): the audit's, its two axis inputs
            // smaller (200 ticks, named with their size), and the probe's charts at the limits.
            ("gantt-150-four-year-tasks", "gantt\ndateFormat YYYY-MM-DD\nexcludes weekends\nsection A\n" + (0..<150).map { "t\($0) :t\($0), 2000-01-03, 1460d\n" }.joined()),
            ("gantt-2000-chained-tasks", ganttChained()),
            (
                "gantt-axis-format-expansion-200",
                "gantt\ndateFormat YYYY-MM-DD\naxisFormat " + String(repeating: "%c", count: 2_000) + "\ntickInterval 1day\nsection s\na :2000-01-01, 199d\n"
            ),
            (
                "gantt-axis-long-ticks-200",
                "gantt\ndateFormat YYYY-MM-DD\naxisFormat " + String(repeating: "%c", count: 91) + "\ntickInterval 1000day\nsection s\na :0500-01-01, 0516-09-01\n"
            ),
            (
                "gantt-click-callback-repeated-ids",
                "gantt\ndateFormat YYYY-MM-DD\nsection s\na :a, 2020-01-01, 1d\nclick " + list("a", 12_000) + " call f(" + String(repeating: "x", count: 25_000) + ")\n"
            ),
            ("gantt-dateformat-unclosed-brackets", "gantt\ndateFormat " + String(repeating: "[", count: 48_000) + "\nsection s\na :2020-01-01, 1d\n"),
            (
                "gantt-excludes-walk-bracket-format",
                "gantt\ndateFormat " + String(repeating: "[", count: 2_000) + "\nexcludes weekends\nsection s\na :2020-01-01, 1200d\n"
            ),
            (
                "gantt-includes-walk-bracket-format",
                "gantt\ndateFormat " + String(repeating: "[", count: 3_000) + "\nincludes 2099-01-01\nsection s\na :2020-01-01, 1800d\n"
            ),
            ("gantt-week-tick-interval-walk", "gantt\ndateFormat x\ntickInterval 99999week\nsection s\na :0, 8640000000000000\n"),
            ("gantt-word-token-long-digits", "gantt\ndateFormat MMMM\nsection s\na :" + String(repeating: "1", count: 45_000) + ", 1d\n"),
        ]
    }

    /// `n` copies of `item` joined with commas.
    private static func list(_ item: String, _ n: Int) -> String { [String](repeating: item, count: n).joined(separator: ",") }

    /// 2,000 Gantt tasks each after the one before, cut to the source limit (all ASCII: a unit a character).
    static func ganttChained() -> String {
        var s = "gantt\ndateFormat YYYY-MM-DD\nsection A\n"
        for i in 0..<2_000 { s += i == 0 ? "t0 :t0, 2020-01-01, 1d\n" : "t\(i) :t\(i), after t\(i - 1), 1d\n" }
        return String(decoding: Array(s.utf16.prefix(50_000)), as: UTF16.self)
    }

    private static func rep(_ s: String, _ n: Int) -> String { String(repeating: s, count: n) }

    /// 48 groups of 17 services, each attached by like sides to a row of 1,150 aligned services.
    static func architectureGroupSlide() -> String {
        func b36(_ n: Int) -> String { String(n, radix: 36) }
        var lines = ["architecture-beta"]
        for i in 0..<1_150 { lines.append("service l" + b36(i)) }
        for g in 0..<48 { lines.append("group g" + b36(g)) }
        for g in 0..<48 {
            for j in 0..<17 { lines.append("service m\(b36(g))_\(b36(j)) in g\(b36(g))") }
        }
        lines.append("align row " + (0..<1_150).map { "l" + b36($0) }.joined(separator: " "))
        for g in 0..<48 {
            lines.append("align row " + (0..<9).map { "m\(b36(g))_\(b36($0))" }.joined(separator: " "))
            lines.append("align column " + (8..<17).map { "m\(b36(g))_\(b36($0))" }.joined(separator: " "))
        }
        for g in 0..<48 { lines.append("l\(b36(g)):T -- T:m\(b36(g))_0") }
        return lines.joined(separator: "\n") + "\n"
    }

    /// 38 cards whose ticket is 300 `$`` patterns, each the 24,000-unit base URL's prefix again.
    static func kanbanTicketPatterns() -> String {
        "---\nconfig:\n  kanban:\n    ticketBaseUrl: 'https://e.x/" + rep("a", 24_000) + "#TICKET#'\n---\nkanban\n  todo[Todo]\n"
            + (0..<38).map { "    c\($0)[C]@{ ticket: \"" + rep("$`", 300) + "\" }\n" }.joined()
    }

    /// 2,000 axes all named `a`, and one curve with about 11,500 entries before its `a`.
    static func radarNamedEntries() -> String {
        let head = "radar-beta\nticks 0\naxis " + [String](repeating: "a", count: 2_000).joined(separator: ",") + "\ncurve c{"
        return head + rep("z 1,", (50_000 - 10 - head.utf16.count - 5) / 4) + "a 1}\n"
    }

    /// One axis label of about 38,000 units, named in each of 1,999 curves' spoken text.
    static func radarLongAxisLabel() -> String {
        let curves = "curve " + (0..<1_999).map { "c\($0){1}" }.joined(separator: ",") + "\n"
        return "radar-beta\naxis a[\"" + rep("x", 50_000 - 10 - 11 - curves.utf16.count - 20) + "\"]\n" + curves
    }

    /// 500 links, with a prefix and a suffix of about 22,000 units each on every node's value.
    static func sankeyPrefixSuffix() -> String {
        let body = (0..<500).map { "a\($0),b\($0),1\n" }.joined()
        let half = (50_000 - 10 - body.utf16.count - 120) / 2
        return "---\nconfig:\n  sankey:\n    prefix: '" + rep("p", half) + "'\n    suffix: '" + rep("s", half) + "'\n---\nsankey-beta\n" + body
    }

    /// 12,000 items of one `themeVariables` list, each its own variable (`pie1[0]`, `pie1[1]`, ...).
    static func themeList() -> String {
        "%%{init: {\"themeVariables\": {\"pie1\": [" + [String](repeating: "\"!\"", count: 12_000).joined(separator: ",") + "]}}}%%\npie\n\"a\" : 1\n"
    }

    /// One field of `bits` bits labelled `label`, in rows of 4,096 bits 1,000 points apart: no row fits a phone.
    static func packet(_ bits: Int, _ label: String) -> String {
        "---\nconfig:\n  packet:\n    bitsPerRow: 4096\n    bitWidth: 1000\n---\npacket\n0-\(bits - 1): \"\(label)\"\n"
    }

    /// One actor named 50 letters, wider than the legend, then combining marks, which have no width.
    static func journeyLegend() -> String {
        let head = "journey\n  title T\n  section S\n    Task: 5: "
        return head + String(repeating: "a", count: 50) + String(repeating: "\u{0301}", count: 50_000 - head.utf16.count - 60) + "\n"
    }

    /// 2,000 participants named by 1,000 messages, then messages from the last to itself up to the source limit.
    static func sequenceLookup() -> String {
        let letters = (UInt8(ascii: "a")...UInt8(ascii: "z")).map { String(UnicodeScalar($0)) }
        var ids: [String] = []
        for a in letters { for b in letters { for c in letters where ids.count < 2_000 { ids.append(a + b + c) } } }
        var s = "sequenceDiagram\n"
        for k in stride(from: 0, to: 2_000, by: 2) { s += ids[k] + "->" + ids[k + 1] + ":\n" }
        let line = ids[1_999] + "->" + ids[1_999] + ":\n"
        var length = s.utf16.count
        var lines = 1_001
        while length + line.utf16.count <= 50_000 - 10 && lines < 4_991 {
            s += line
            length += line.utf16.count
            lines += 1
        }
        return s
    }
}
#endif
