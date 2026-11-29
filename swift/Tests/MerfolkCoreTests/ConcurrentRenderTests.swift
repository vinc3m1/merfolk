import Dispatch
import Foundation
import Testing

@_spi(Preview) @testable import MerfolkCore

/// The core holds no state that renders share: many different diagrams parsed, laid out and drawn into
/// scenes on many threads at once give the scenes they give one at a time. The iOS views render two at
/// once (their render pool), Android as many as it has cores. Run it under Thread Sanitizer as well
/// (`swift test --sanitize=thread --filter ConcurrentRenderTests`; docs/testing.md).
struct ConcurrentRenderTests {
    /// The first few fixtures of every harvested corpus: every family, each in a few shapes.
    static func fixtures() -> [String] {
        let all = Fixtures.discover(ConformanceTests.conformanceDir())
        return MermaidOracle.families.flatMap { family in all.filter { $0.hasPrefix(family + "/") }.prefix(4) }
    }

    @Test func manyDiagramsAtOnceGiveTheScenesTheyGiveOneAtATime() throws {
        let dir = ConformanceTests.conformanceDir()
        let names = Self.fixtures()
        try #require(names.count >= 40, "found \(names.count) fixtures")
        var alone: [String: [(String, String?)]] = [:]
        for name in names { alone[name] = try DigestConformanceTests.digests(dir, name) }
        // Each fixture three times, interleaved, on as many threads as Dispatch gives.
        let jobs = (0..<3).flatMap { _ in names }
        let results = Results(count: jobs.count)
        DispatchQueue.concurrentPerform(iterations: jobs.count) { i in
            results.set(i, (try? DigestConformanceTests.digests(dir, jobs[i])) ?? [])
        }
        var differ: [String] = []
        for (i, name) in jobs.enumerated() {
            let got = results.get(i)
            let want = alone[name] ?? []
            if got.map(\.0) != want.map(\.0) || got.map(\.1) != want.map(\.1) { differ.append(name) }
        }
        #expect(differ.isEmpty, "differ when rendered at once: \(Array(Set(differ)).sorted().prefix(20))")
    }

    /// One slot per job, written by its thread.
    private final class Results: @unchecked Sendable {
        // @unchecked: every slot is read and written under `lock`.
        private let lock = NSLock()
        private var slots: [[(String, String?)]]

        init(count: Int) { slots = Array(repeating: [], count: count) }

        func set(_ i: Int, _ value: [(String, String?)]) {
            lock.lock()
            defer { lock.unlock() }
            slots[i] = value
        }

        func get(_ i: Int) -> [(String, String?)] {
            lock.lock()
            defer { lock.unlock() }
            return slots[i]
        }
    }
}
