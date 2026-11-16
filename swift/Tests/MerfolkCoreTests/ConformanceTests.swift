import Foundation
import Testing

/// Runs every fixture in the shared corpus (`conformance/` at the repo root) and honours `pendingIn`.
/// With `MERFOLK_REGEN_FIXTURES=1` in the environment it rewrites the expected files of every fixture
/// not pending in Swift instead of comparing them. `MERFOLK_CONFORMANCE_DIR` overrides the corpus location.
///
/// Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/ConformanceTest.kt.
struct ConformanceTests {
    /// swift/Tests/MerfolkCoreTests/ConformanceTests.swift → <repo>/conformance
    private static func conformanceDir() -> URL {
        if let override = ProcessInfo.processInfo.environment["MERFOLK_CONFORMANCE_DIR"] {
            return URL(fileURLWithPath: override)
        }
        return URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent() // MerfolkCoreTests
            .deletingLastPathComponent() // Tests
            .deletingLastPathComponent() // swift
            .deletingLastPathComponent() // repo root
            .appendingPathComponent("conformance")
    }

    @Test func corpus() throws {
        let conformanceDir = Self.conformanceDir()
        let regen = ProcessInfo.processInfo.environment["MERFOLK_REGEN_FIXTURES"] == "1"
        let names = Fixtures.discover(conformanceDir)
        try #require(!names.isEmpty, "no fixtures found under \(conformanceDir.path)/fixtures")

        var maxDiff: Int64 = 0
        var failures: [String] = []
        var passed = 0
        var pendingCount = 0
        var regenerated = 0
        for name in names {
            let fixture: Fixtures.Fixture
            do {
                fixture = try Fixtures.load(conformanceDir, name)
            } catch {
                failures.append("\(name): fixture.json: \(error)")
                continue
            }
            let pending = fixture.pendingIn.contains(Fixtures.language)
            var problems: [String] = []
            for stage in fixture.stages {
                let result = Fixtures.runStage(fixture, stage, maxDiff: &maxDiff)
                if regen && !pending, let actual = result.actual {
                    try Json.write(actual).write(to: fixture.dir.appendingPathComponent("\(stage).json"), atomically: true, encoding: .utf8)
                    regenerated += 1
                    continue
                }
                for problem in result.problems { problems.append("\(stage): \(problem)") }
            }
            problems.append(contentsOf: Fixtures.oracleProblems(fixture))
            switch Fixtures.outcome(passed: problems.isEmpty, pending: pending) {
            case .passed: passed += 1
            case .pending: pendingCount += 1
            case .failed: failures.append("\(name):\n    " + problems.joined(separator: "\n    "))
            case .pendingButPassed:
                failures.append("\(name): passes in \(Fixtures.language) but is marked pendingIn \(Fixtures.language); remove the marker")
            }
        }

        print(
            "conformance (\(Fixtures.language)): \(names.count) fixtures, \(passed) passed, \(pendingCount) pending, "
                + "\(failures.count) failed; largest decimal difference \(try Json.formatDecimal(Double(maxDiff) / 1000.0))"
                + (regen ? "; regenerated \(regenerated) files" : "")
        )
        if !failures.isEmpty {
            Issue.record("\(failures.count) conformance fixture(s) failed:\n\(failures.joined(separator: "\n"))")
        }
    }
}
