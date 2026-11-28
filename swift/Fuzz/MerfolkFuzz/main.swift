// The Swift fuzzer for MerfolkCore (tools/fuzz/README.md).
//
// Apple's Swift toolchain has no libFuzzer for macOS (`-sanitize=fuzzer` is unsupported), so this is
// a small fuzzer of its own: seeded mutation of the conformance sources plus a structure-aware
// generator, with edge-coverage feedback when built with SanitizerCoverage (see MerfolkFuzzCoverage).
//
// A Swift trap cannot be caught, so the fuzzer runs as a parent and a child process. The child fuzzes
// and writes each input to <out>/current.input before running it; when the child dies on a signal
// (a trap) or stops making progress (a hang), the parent saves that input under <out>/findings and
// starts a new child with the next seed.
//
//   MerfolkFuzz [--seconds 1800] [--seed 1] [--target both|raw|structured] [--out DIR] [--max-len 65536] [--seeds DIR]...
//               [--stack-kb 512] [--hang-seconds 20]
//   MerfolkFuzz --repro FILE [--target raw|structured]
//   MerfolkFuzz --seconds 30 --self-test crash|hang   (checks that a trap or a hang is caught and saved)

#if os(macOS) || os(Linux)
import Foundation

struct Options {
    var seconds = 1_800.0
    var seed: UInt64 = 1
    var targets: [Target] = Target.allCases
    var outDir = "\(Files.repoRoot)/.build/fuzz"
    var maxLen = 65_536
    var hangSeconds = 20.0
    /// The fuzzing thread's stack: 512 KB, as an iOS secondary thread, so deep recursion on input traps here.
    var stackKB = 512
    var child = false
    var repro: String?
    var explicitTarget: Target?
    /// Checks the harness itself: the first child traps or hangs after 1,000 inputs.
    var selfTest: String?
    /// More seed directories, such as a corpus grown by the Kotlin fuzzer.
    var seedDirs: [String] = []
}

func parseOptions() -> Options {
    var o = Options()
    var args = CommandLine.arguments.dropFirst().makeIterator()
    func value(_ name: String) -> String {
        guard let v = args.next() else {
            FileHandle.standardError.write(Data("missing value for \(name)\n".utf8))
            exit(2)
        }
        return v
    }
    while let arg = args.next() {
        switch arg {
        case "--seconds": o.seconds = Double(value(arg)) ?? o.seconds
        case "--seed": o.seed = UInt64(value(arg)) ?? o.seed
        case "--target":
            let v = value(arg)
            if v == "both" {
                o.targets = Target.allCases
            } else if let t = Target(rawValue: v) {
                o.targets = [t]
                o.explicitTarget = t
            } else {
                FileHandle.standardError.write(Data("unknown target \(v)\n".utf8))
                exit(2)
            }
        case "--out": o.outDir = value(arg)
        case "--max-len": o.maxLen = Int(value(arg)) ?? o.maxLen
        case "--hang-seconds": o.hangSeconds = Double(value(arg)) ?? o.hangSeconds
        case "--stack-kb": o.stackKB = Int(value(arg)) ?? o.stackKB
        case "--child": o.child = true
        case "--seeds": o.seedDirs.append(value(arg))
        case "--repro": o.repro = value(arg)
        case "--self-test":
            let v = value(arg)
            if v != "crash" && v != "hang" {
                FileHandle.standardError.write(Data("--self-test takes crash or hang\n".utf8))
                exit(2)
            }
            o.selfTest = v
        default:
            FileHandle.standardError.write(Data("unknown option \(arg)\n".utf8))
            exit(2)
        }
    }
    return o
}

func seconds(_ nanos: UInt64) -> Double { Double(nanos) / 1e9 }

// MARK: Child

func runChild(_ o: Options) -> Never {
    let start = nowNanos()
    let deadline = start + UInt64(o.seconds * 1e9)
    let engine = Engine(
        targets: o.targets, seed: o.seed, seeds: Files.seeds() + o.seedDirs.flatMap { Files.readAll(in: $0) },
        dictionary: Files.dictionary("\(Files.repoRoot)/tools/fuzz/flowchart.dict"), maxLen: o.maxLen, outDir: o.outDir
    )
    engine.runCorpus()
    var lastReport = nowNanos()
    func report(_ label: String) {
        let elapsed = seconds(nowNanos() - start)
        let corpus = engine.targets.map { "\($0.rawValue) \(engine.corpora[$0]?.count ?? 0)" }.joined(separator: ", ")
        let coverage = engine.coverageEnabled ? "cov: \(engine.edges)/\(engine.coverageCount) ft: \(engine.features)" : "cov: off"
        print("#\(engine.execs) \(label) seed: \(o.seed) \(coverage) corp: \(corpus) exec/s: \(Int(Double(engine.execs) / max(elapsed, 0.001))) findings: \(engine.findings)")
        fflush(nil) // every stream: Glibc's stdout is a global var, which Swift 6 will not touch here
        Files.write(Array("\(engine.execs) \(engine.findings) \(engine.edges) \(engine.features)\n".utf8), to: "\(o.outDir)/child-stats")
    }
    report("INITED")
    while true {
        for _ in 0..<64 { engine.step() }
        if let test = o.selfTest, engine.execs >= 1_000 {
            if test == "hang" { sleep(1_000_000) }
            let empty: [Int] = []
            print("self test: indexing an empty array", empty[engine.execs % 7])
        }
        let now = nowNanos()
        if now >= deadline { break }
        if now - lastReport > 10_000_000_000 {
            report("pulse")
            lastReport = now
        }
    }
    report("DONE")
    exit(0)
}

// MARK: Repro

func runRepro(_ o: Options, _ path: String) -> Never {
    guard let bytes = Files.read(path) else {
        print("cannot read \(path)")
        exit(2)
    }
    let target = o.explicitTarget ?? (path.hasSuffix(".structured") ? .structured : .raw)
    let source = target.source(bytes)
    print("source (\(target.rawValue), \(source.utf16.count) UTF-16 units): \(PipelineCheck.escape(String(source.unicodeScalars.prefix(300))))")
    PipelineCheck.profile(source)
    if let finding = PipelineCheck.check(source) {
        print("FINDING\n\(finding.message)")
        exit(1)
    }
    print("ok")
    exit(0)
}

// MARK: Parent

func runParent(_ o: Options) -> Never {
    Files.makeDirectory("\(o.outDir)/findings")
    let current = "\(o.outDir)/current.input"
    let start = Date()
    var seed = o.seed
    var execs = 0
    var crashes = 0
    var hangs = 0
    var findings = 0
    var children = 0
    guard let executable = Bundle.main.executableURL else {
        print("cannot find my own executable")
        exit(2)
    }
    while true {
        let remaining = o.seconds - Date().timeIntervalSince(start)
        if remaining <= 0.5 { break }
        try? FileManager.default.removeItem(atPath: "\(o.outDir)/child-stats")
        try? FileManager.default.removeItem(atPath: current)
        let process = Process()
        process.executableURL = executable
        var args = ["--child", "--seconds", String(remaining), "--seed", String(seed), "--out", o.outDir, "--max-len", String(o.maxLen)]
        for dir in o.seedDirs { args += ["--seeds", dir] }
        args += ["--stack-kb", String(o.stackKB)]
        if o.targets.count == 1 { args += ["--target", o.targets[0].rawValue] }
        if let test = o.selfTest, children == 0 { args += ["--self-test", test] }
        process.arguments = args
        do {
            try process.run()
        } catch {
            print("cannot start the child: \(error)")
            exit(2)
        }
        children += 1
        var hung = false
        while process.isRunning {
            usleep(250_000)
            let attributes = try? FileManager.default.attributesOfItem(atPath: current)
            if let modified = attributes?[.modificationDate] as? Date, Date().timeIntervalSince(modified) > o.hangSeconds, process.isRunning {
                hung = true
                kill(process.processIdentifier, SIGKILL)
            }
        }
        process.waitUntilExit()
        if let stats = Files.read("\(o.outDir)/child-stats") {
            let fields = String(decoding: stats, as: UTF8.self).split(separator: " ")
            if fields.count >= 2 {
                execs += Int(fields[0]) ?? 0
                findings += Int(fields[1]) ?? 0
            }
        }
        if process.terminationReason == .exit && process.terminationStatus == 0 { break }
        // The child trapped, hung or failed: save the input it was running.
        let kind = hung ? "hang" : "crash"
        if hung { hangs += 1 } else { crashes += 1 }
        if let tagged = Files.read(current), let tag = tagged.first {
            let target: Target = tag == Target.structured.tag ? .structured : .raw
            let input = Array(tagged.dropFirst())
            let base = "\(o.outDir)/findings/\(kind)-\(fnv1a(input))"
            Files.write(input, to: "\(base).\(target.rawValue)")
            Files.write(Array(target.source(input).utf8), to: "\(base).mmd")
            let why = hung ? "no progress for \(o.hangSeconds) s" : "\(process.terminationReason == .uncaughtSignal ? "signal" : "exit") \(process.terminationStatus)"
            Files.write(Array("\(kind): \(why), seed \(seed)\n".utf8), to: "\(base).txt")
            print("\(kind.uppercased()) (\(target.rawValue), \(why)) saved \(base).mmd")
        } else {
            print("\(kind.uppercased()) before the first input (status \(process.terminationStatus)), seed \(seed)")
        }
        seed += 1
    }
    let elapsed = Date().timeIntervalSince(start)
    print("total: \(execs) inputs in \(Int(elapsed)) s (\(Int(Double(execs) / max(elapsed, 0.001)))/s), \(children) child process(es), \(crashes) crash(es), \(hangs) hang(s), \(findings) failed check(s)")
    exit(crashes + hangs + findings == 0 ? 0 : 1)
}

let options = parseOptions()
if let path = options.repro {
    runRepro(options, path)
} else if options.child {
    // Fuzz on a thread with a small stack; the main thread only waits, and the fuzzing thread exits.
    let thread = Thread { runChild(options) }
    thread.stackSize = options.stackKB * 1_024
    thread.start()
    while true { sleep(1_000) }
} else {
    runParent(options)
}
#endif
