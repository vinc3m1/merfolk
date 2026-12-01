// The core's benchmark (docs/research/2026-11-22-performance.md): the Swift twin of the Kotlin
// Bench.kt. Times parse, the as-authored scene and the adaptive scene at a phone width (390 points)
// for every source.mmd under the Mermaid oracle corpora (conformance/fixtures/mermaid-*), with the
// test measurer, so the numbers are the core's own and the same work in both languages.
//
//   swift run -c release MerfolkBench time <out.tsv or -> [rounds] [warmups]
//   swift run -c release MerfolkBench cold
//   swift run -c release MerfolkBench memory [count] [files...]
//   swift run -c release MerfolkBench gate <baseline dir> [update] [rounds] [warmups]   (Gate.swift)
//   swift run -c release MerfolkBench budget <bundle.tsv> <out.tsv or -> [rounds]          (Budget.swift)
//   swift run -c release MerfolkBench clocks                                               (Budget.swift)
//
// Any other mode is refused with this usage, so a forgotten mode word cannot shift the arguments.
//
// Each round runs every fixture once, in corpus order; the warm-up rounds are not timed. The TSV
// holds each fixture's median per stage, in microseconds. Not a product: never built for apps.
//
// Runs on macOS and Linux (CI runs the gate on Linux); `memory` reads the malloc zone's statistics
// and runs on macOS only.

#if os(macOS) || os(Linux)
import Foundation
@_spi(Preview) import MerfolkCore

struct Case {
    let family: String
    let name: String
    let source: String
}

let merfolk = Merfolk()
let measurer = TestTextMeasurer()
let phone = Viewport(WidthClass.of(390))
nonisolated(unsafe) var sink = 0

func conformanceDir() -> URL {
    if let env = ProcessInfo.processInfo.environment["MERFOLK_CONFORMANCE_DIR"] {
        return URL(fileURLWithPath: env)
    }
    // swift/Bench/main.swift -> repo root
    return URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        .appendingPathComponent("conformance")
}

func cases() -> [Case] {
    let fixtures = conformanceDir().appendingPathComponent("fixtures")
    let fm = FileManager.default
    var result: [Case] = []
    let families = ((try? fm.contentsOfDirectory(atPath: fixtures.path)) ?? []).filter { $0.hasPrefix("mermaid-") }
        .sorted { $0.utf16.lexicographicallyPrecedes($1.utf16) }
    for family in families {
        let dir = fixtures.appendingPathComponent(family)
        let names = ((try? fm.contentsOfDirectory(atPath: dir.path)) ?? []).sorted { $0.utf16.lexicographicallyPrecedes($1.utf16) }
        for name in names {
            let url = dir.appendingPathComponent(name).appendingPathComponent("source.mmd")
            guard let data = fm.contents(atPath: url.path), let source = String(data: data, encoding: .utf8) else { continue }
            result.append(Case(family: String(family.dropFirst("mermaid-".count)), name: name, source: source))
        }
    }
    return result
}

func now() -> UInt64 { DispatchTime.now().uptimeNanoseconds }

func median(_ values: [UInt64]) -> Double {
    let sorted = values.sorted()
    return Double(sorted[sorted.count / 2]) / 1000
}

func quantile(_ values: [Double], _ q: Double) -> Double {
    if values.isEmpty { return 0 }
    let sorted = values.sorted()
    return sorted[min(sorted.count - 1, Int(q * Double(sorted.count)))]
}

func pad(_ s: String, _ n: Int) -> String { s.count >= n ? s : s + String(repeating: " ", count: n - s.count) }

func time(_ args: [String]) {
    let out = args.count > 0 && args[0] != "-" ? args[0] : nil
    let rounds = args.count > 1 ? Int(args[1]) ?? 9 : 9
    let warmups = args.count > 2 ? Int(args[2]) ?? 5 : 5
    let all = cases()
    var times = [[[UInt64]]](repeating: [[UInt64]](repeating: [], count: 3), count: all.count)
    for round in -warmups..<rounds {
        for (i, c) in all.enumerated() {
            let t0 = now()
            let parsed = merfolk.parse(c.source)
            let t1 = now()
            var t2 = t1
            var t3 = t1
            if let model = parsed.model {
                sink &+= merfolk.scene(model, measurer).scene?.ops.count ?? 0
                t2 = now()
                sink &+= merfolk.scene(model, measurer, viewport: phone, policy: .adaptive).scene?.ops.count ?? 0
                t3 = now()
            }
            if round >= 0 {
                times[i][0].append(t1 - t0)
                times[i][1].append(t2 - t1)
                times[i][2].append(t3 - t2)
            }
        }
    }
    let medians = times.map { stages in stages.map { median($0) } }
    print("family        n   parse med/p90/sum us        scene med/p90/sum us        adaptive med/p90/sum us")
    var byFamily: [String: [Int]] = [:]
    for (i, c) in all.enumerated() { byFamily[c.family, default: []].append(i) }
    var rows = byFamily.keys.sorted().map { ($0, byFamily[$0] ?? []) }
    rows.append(("ALL", Array(all.indices)))
    for (family, indices) in rows {
        let cols = (0..<3).map { s -> String in
            let v = indices.map { medians[$0][s] }
            return String(format: "%7.1f %7.1f %9.0f", quantile(v, 0.5), quantile(v, 0.9), v.reduce(0, +))
        }.joined(separator: "   ")
        print(pad(family, 12) + String(format: " %4d   ", indices.count) + cols)
    }
    print("slowest (scene + adaptive):")
    for i in all.indices.sorted(by: { medians[$0][1] + medians[$0][2] > medians[$1][1] + medians[$1][2] }).prefix(8) {
        print("  " + pad("\(all[i].family)/\(all[i].name)", 40)
            + String(format: " parse %8.1f  scene %8.1f  adaptive %8.1f", medians[i][0], medians[i][1], medians[i][2]))
    }
    if let out {
        var text = "fixture\tparse_us\tscene_us\tadaptive_us\n"
        for (i, c) in all.enumerated() {
            text += "\(c.family)/\(c.name)\t" + String(format: "%.2f\t%.2f\t%.2f", medians[i][0], medians[i][1], medians[i][2]) + "\n"
        }
        try? FileManager.default.createDirectory(at: URL(fileURLWithPath: out).deletingLastPathComponent(), withIntermediateDirectories: true)
        try? text.write(toFile: out, atomically: true, encoding: .utf8)
    }
}

/// The scene caches' weight (SceneCache.weight in merfolk-android and MerfolkUIKit): draw ops, path commands, text lines and elements.
func opCount(_ scene: Scene) -> Int {
    var n = scene.elements.count
    var stack: [[DrawOp]] = [scene.ops]
    if let h = scene.stickyHeader { stack.append(h.ops) }
    if let c = scene.stickyColumn {
        stack.append(c.ops)
        stack.append(c.corner)
    }
    while let ops = stack.popLast() {
        for op in ops {
            n += 1
            switch op {
            case .group(let g): stack.append(g.ops)
            case .path(let p): n += p.commands.count
            case .text(let t): n += t.lines.count
            default: break
            }
        }
    }
    return n
}

// macOS only: the malloc zone's statistics.
#if os(macOS)
func heapInUse() -> Int {
    var stats = malloc_statistics_t()
    malloc_zone_statistics(nil, &stats)
    return Int(stats.size_in_use)
}

/// Scene size: the `count` largest scenes by op count, with their heap in use per copy.
func memory(_ count: Int, _ files: [String] = []) {
    var sized: [(Case, DiagramModel, Int)] = []
    let extra = files.compactMap { path in (try? String(contentsOfFile: path, encoding: .utf8)).map { Case(family: "file", name: URL(fileURLWithPath: path).lastPathComponent, source: $0) } }
    for c in (files.isEmpty ? cases() : extra) {
        guard let model = merfolk.parse(c.source).model, let scene = merfolk.scene(model, measurer).scene else { continue }
        sized.append((c, model, opCount(scene)))
    }
    sized.sort { $0.2 > $1.2 }
    print("fixture                                   ops   elements  heap bytes per scene (as authored)")
    for (c, model, ops) in sized.prefix(count) {
        let copies = 50
        var held: [Scene] = []
        held.reserveCapacity(copies)
        let before = heapInUse()
        for _ in 0..<copies {
            if let s = merfolk.scene(model, measurer).scene { held.append(s) }
        }
        let after = heapInUse()
        print(pad("\(c.family)/\(c.name)", 40) + String(format: " %6d %8d   %10d", ops, held.first?.elements.count ?? 0, (after - before) / copies))
        held.removeAll()
    }
}

#endif

/// One-time costs: in a fresh process, the first parse and scene of each family's first corpus source
/// that has a model, then the same again. Run it once per process.
func cold() {
    var seen = Set<String>()
    var picks: [Case] = []
    for c in cases() where !seen.contains(c.family) && merfolk.parse(c.source).model != nil {
        seen.insert(c.family)
        picks.append(c)
    }
    // The parses above warmed the parser: time scenes from here, then parse + scene of a fresh family.
    print("family        first scene us   second scene us")
    for c in picks {
        guard let model = merfolk.parse(c.source).model else { continue }
        let t0 = now()
        sink &+= merfolk.scene(model, measurer).scene?.ops.count ?? 0
        let t1 = now()
        sink &+= merfolk.scene(model, measurer).scene?.ops.count ?? 0
        let t2 = now()
        print(pad(c.family, 12) + String(format: " %14.1f %17.1f", Double(t1 - t0) / 1000, Double(t2 - t1) / 1000))
    }
}

let usage = """
    usage: MerfolkBench time <out.tsv or -> [rounds] [warmups]
           MerfolkBench cold
           MerfolkBench memory [count] [files...]
           MerfolkBench gate <baseline dir> [update] [rounds] [warmups]
           MerfolkBench budget <bundle.tsv> <out.tsv or -> [rounds]
           MerfolkBench clocks
    """

let args = Array(CommandLine.arguments.dropFirst())
if Budget.main(args) { exit(0) }
switch args.first ?? "time" {
case "time": time(Array(args.dropFirst()))
case "memory":
    #if os(macOS)
    memory(args.count > 1 ? Int(args[1]) ?? 10 : 10, Array(args.dropFirst(2)))
    #else
    FileHandle.standardError.write(Data("MerfolkBench memory runs on macOS only\n".utf8))
    exit(2)
    #endif
case "cold": cold()
case "gate" where args.count > 1:
    let update = args.count > 2 && args[2] == "update"
    let rest = Array(args.dropFirst(update ? 3 : 2))
    let rounds = rest.count > 0 ? Int(rest[0]) ?? 5 : 5
    let warmups = rest.count > 1 ? Int(rest[1]) ?? 5 : 5
    exit(Gate.run(URL(fileURLWithPath: args[1]), update: update, rounds: rounds, warmups: warmups))
default:
    FileHandle.standardError.write(Data((usage + "\n").utf8))
    exit(2)
}
if sink == -1 { print(sink) }
#else
print("MerfolkBench runs on macOS and Linux only")
#endif
