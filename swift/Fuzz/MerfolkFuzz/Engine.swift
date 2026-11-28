#if canImport(Darwin)
import Darwin
#elseif canImport(Glibc)
import Glibc
#endif
import MerfolkFuzzCoverage

// The fuzz loop of one child process: seeded, so a run is reproducible from its seed when it has no
// coverage feedback. Mutates corpus entries with libFuzzer-style byte mutations and dictionary
// tokens; when the build has edge coverage (MerfolkFuzzCoverage), inputs that reach new edges or new
// hit-count buckets join the corpus. Before each input it writes the input to a file, so the parent
// process can save it if the child traps or hangs.

/// SplitMix64.
struct Rng {
    var state: UInt64

    mutating func next() -> UInt64 {
        state &+= 0x9E37_79B9_7F4A_7C15
        var z = state
        z = (z ^ (z >> 30)) &* 0xBF58_476D_1CE4_E5B9
        z = (z ^ (z >> 27)) &* 0x94D0_49BB_1331_11EB
        return z ^ (z >> 31)
    }

    /// A number in 0..<n; n is at least 1.
    mutating func below(_ n: Int) -> Int { Int(next() % UInt64(max(n, 1))) }

    mutating func chance(_ oneIn: Int) -> Bool { below(oneIn) == 0 }
}

enum Target: String, CaseIterable {
    case raw
    case structured

    /// The byte that marks the target in the current-input file.
    var tag: UInt8 { self == .raw ? 0x72 : 0x73 }

    func source(_ input: [UInt8]) -> String {
        switch self {
        case .raw: String(decoding: input, as: UTF8.self)
        case .structured: FlowchartGenerator.generate(input)
        }
    }
}

func nowNanos() -> UInt64 {
    #if canImport(Darwin)
    clock_gettime_nsec_np(CLOCK_UPTIME_RAW)
    #else
    // Linux, where CI builds every target to run the core's tests (the fuzzer itself is macOS only).
    var ts = timespec()
    clock_gettime(CLOCK_MONOTONIC, &ts)
    return UInt64(ts.tv_sec) * 1_000_000_000 + UInt64(ts.tv_nsec)
    #endif
}

/// FNV-1a, for file names.
func fnv1a(_ bytes: [UInt8]) -> String {
    var h: UInt64 = 0xcbf2_9ce4_8422_2325
    for b in bytes {
        h ^= UInt64(b)
        h = h &* 0x0000_0100_0000_01B3
    }
    let hex = String(h, radix: 16)
    return String(repeating: "0", count: 16 - hex.count) + hex
}

final class Engine {
    let targets: [Target]
    let maxLen: Int
    let dictionary: [[UInt8]]
    let outDir: String
    var corpora: [Target: [[UInt8]]] = [:]
    var rng: Rng
    var execs = 0
    var findings = 0
    var newUnits = 0

    /// Instrumented edges in the whole executable (the core and the fuzzer itself).
    let coverageCount: Int
    private var seen: [UInt8]
    private(set) var edges = 0
    private(set) var features = 0
    private var currentFile: Int32 = -1
    private var saved = Set<String>()

    var coverageEnabled: Bool { coverageCount > 0 }

    init(targets: [Target], seed: UInt64, seeds: [[UInt8]], dictionary: [[UInt8]], maxLen: Int, outDir: String) {
        self.targets = targets
        self.rng = Rng(state: seed)
        self.dictionary = dictionary
        self.maxLen = maxLen
        self.outDir = outDir
        coverageCount = merfolk_cov_count()
        seen = [UInt8](repeating: 0, count: coverageCount)
        for target in targets {
            var corpus = seeds
            corpus.append(contentsOf: Files.readAll(in: "\(outDir)/corpus/\(target.rawValue)"))
            if corpus.isEmpty { corpus.append([]) }
            corpora[target] = corpus
        }
        Files.makeDirectory("\(outDir)/findings")
        for target in targets { Files.makeDirectory("\(outDir)/corpus/\(target.rawValue)") }
        currentFile = open("\(outDir)/current.input", O_WRONLY | O_CREAT, 0o644)
    }

    /// Runs every corpus entry once, so coverage starts from the seeds.
    func runCorpus() {
        for target in targets {
            for input in corpora[target] ?? [] { run(target, input, addToCorpus: false) }
        }
    }

    /// One mutated input for the next target in turn.
    func step() {
        let target = targets[execs % targets.count]
        run(target, mutate(target), addToCorpus: true)
    }

    private func run(_ target: Target, _ input: [UInt8], addToCorpus: Bool) {
        recordCurrent(target, input)
        let source = target.source(input)
        if coverageEnabled { merfolk_cov_reset() }
        let finding = PipelineCheck.check(source)
        execs += 1
        if coverageEnabled && collectCoverage() && addToCorpus {
            corpora[target, default: []].append(input)
            newUnits += 1
            Files.write(input, to: "\(outDir)/corpus/\(target.rawValue)/\(fnv1a(input))")
        }
        if let finding { save(finding, target, input, source) }
    }

    private func recordCurrent(_ target: Target, _ input: [UInt8]) {
        guard currentFile >= 0 else { return }
        var bytes = [target.tag]
        bytes.append(contentsOf: input)
        _ = bytes.withUnsafeBytes { pwrite(currentFile, $0.baseAddress, $0.count, 0) }
        _ = ftruncate(currentFile, off_t(bytes.count))
    }

    /// True when the last run reached a new edge or a new hit-count bucket of an edge.
    private func collectCoverage() -> Bool {
        guard let counters = merfolk_cov_counters() else { return false }
        var new = false
        var i = 0
        while i < coverageCount {
            // Skip eight empty counters at a time.
            if i + 8 <= coverageCount {
                let word = UnsafeRawPointer(counters + i).loadUnaligned(as: UInt64.self)
                if word == 0 {
                    i += 8
                    continue
                }
            }
            let c = counters[i]
            if c != 0 {
                let bit = UInt8(1) << Engine.bucket(c)
                let old = seen[i]
                if old & bit == 0 {
                    if old == 0 { edges += 1 }
                    seen[i] = old | bit
                    features += 1
                    new = true
                }
            }
            i += 1
        }
        return new
    }

    /// libFuzzer's hit-count buckets: 1, 2, 3, 4-7, 8-15, 16-31, 32-127, 128+.
    private static func bucket(_ c: UInt8) -> Int {
        switch c {
        case 1: 0
        case 2: 1
        case 3: 2
        case 4...7: 3
        case 8...15: 4
        case 16...31: 5
        case 32...127: 6
        default: 7
        }
    }

    private func save(_ finding: FuzzFinding, _ target: Target, _ input: [UInt8], _ source: String) {
        // One file per distinct first line of the message without its digits (times, offsets), so a
        // bug found again is not saved again.
        let firstLine = finding.message.split(separator: "\n", maxSplits: 1).first.map(String.init) ?? ""
        let key = fnv1a(Array(firstLine.utf8).filter { $0 < 0x30 || $0 > 0x39 })
        findings += 1
        if !saved.insert(key).inserted { return }
        let base = "\(outDir)/findings/fail-\(key)"
        Files.write(input, to: "\(base).\(target.rawValue)")
        Files.write(Array(source.utf8), to: "\(base).mmd")
        Files.write(Array(finding.message.utf8), to: "\(base).txt")
        print("FINDING (\(target.rawValue)) \(base).mmd\n\(finding.message)\n")
    }

    // MARK: Mutation

    private func mutate(_ target: Target) -> [UInt8] {
        let corpus = corpora[target] ?? [[]]
        var data: [UInt8]
        if target == .structured && rng.chance(8) {
            data = (0..<(1 + rng.below(512))).map { _ in UInt8(truncatingIfNeeded: rng.next()) }
        } else {
            data = corpus[rng.below(corpus.count)]
        }
        let count = 1 << rng.below(4) // 1, 2, 4 or 8 mutations
        for _ in 0..<count { mutateOnce(&data, corpus, useDictionary: target == .raw) }
        // As libFuzzer's -len_control: mutants start short and may grow as the run goes on, so the
        // corpus is not filled with long, slow inputs early. Seeds keep their length.
        let limit = min(maxLen, 1_024 << min(execs / 100_000, 6))
        if data.count > limit { data.removeLast(data.count - limit) }
        return data
    }

    private func mutateOnce(_ data: inout [UInt8], _ corpus: [[UInt8]], useDictionary: Bool) {
        let n = data.count
        switch rng.below(useDictionary ? 12 : 10) {
        case 0 where n > 0: // flip a bit
            data[rng.below(n)] ^= UInt8(1) << UInt8(rng.below(8))
        case 1 where n > 0: // random byte
            data[rng.below(n)] = UInt8(truncatingIfNeeded: rng.next())
        case 2: // insert random bytes
            let k = 1 + rng.below(4)
            data.insert(contentsOf: (0..<k).map { _ in UInt8(truncatingIfNeeded: rng.next()) }, at: rng.below(n + 1))
        case 3 where n > 0: // delete a range
            let start = rng.below(n)
            let length = 1 + rng.below(min(n - start, 64))
            data.removeSubrange(start..<(start + length))
        case 4 where n > 0: // duplicate a range, sometimes many times
            let start = rng.below(n)
            let length = 1 + rng.below(min(n - start, 128))
            let chunk = Array(data[start..<(start + length)])
            let times = rng.chance(8) ? 1 + rng.below(200) : 1
            var block: [UInt8] = []
            for _ in 0..<times { block.append(contentsOf: chunk) }
            data.insert(contentsOf: block, at: rng.below(n + 1))
        case 5 where n > 1: // copy a range over another place
            let from = rng.below(n)
            let to = rng.below(n)
            let length = 1 + rng.below(min(n - max(from, to), 32))
            for k in 0..<length { data[to + k] = data[from + k] }
        case 6: // splice with another corpus entry
            let other = corpus[rng.below(corpus.count)]
            if other.isEmpty { return }
            let cut = rng.below(n + 1)
            let otherCut = rng.below(other.count)
            data = Array(data[0..<cut]) + Array(other[otherCut...])
        case 7 where n > 0: // truncate
            data.removeLast(rng.below(n) + 1)
        case 8 where n > 0: // change an ASCII digit or interesting byte value
            let i = rng.below(n)
            let interesting: [UInt8] = [0, 1, 0x7f, 0x80, 0xff, 0x0a, 0x0d, 0x20, 0x22, 0x3b, 0x5b, 0x5d, 0x7c, 0xc0, 0xe0, 0xf0, 0xf4, 0xed]
            data[i] = interesting[rng.below(interesting.count)]
        case 9 where n > 1: // swap two bytes
            data.swapAt(rng.below(n), rng.below(n))
        case 10, 11: // insert or overwrite with a dictionary token
            if dictionary.isEmpty { return }
            let token = dictionary[rng.below(dictionary.count)]
            let at = rng.below(n + 1)
            if rng.chance(2) || at + token.count > n {
                data.insert(contentsOf: token, at: at)
            } else {
                for k in 0..<token.count { data[at + k] = token[k] }
            }
        default:
            data.append(UInt8(truncatingIfNeeded: rng.next()))
        }
    }
}
