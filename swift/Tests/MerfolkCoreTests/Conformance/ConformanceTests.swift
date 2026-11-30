import Foundation
import Testing

/// Runs every fixture in the shared corpus (`conformance/` at the repo root) and honours `pendingIn`.
/// With `MERFOLK_REGEN_FIXTURES=1` in the environment it rewrites the expected files of every fixture
/// not pending in Swift instead of comparing them. `MERFOLK_CONFORMANCE_DIR` overrides the corpus location.
/// `MERFOLK_FAMILIES=pie,gantt` runs only those families' fixtures and the shared ones (Fixtures.select).
/// With `MERFOLK_CONFORMANCE_ONLY=pie-,mermaid-pie/` it runs only the fixtures whose names start with one
/// of the prefixes, separated by commas or semicolons (a quicker loop while working on one family).
/// The two filters combine; the pendingIn rule holds for every fixture that runs.
///
/// Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/ConformanceTest.kt.
struct ConformanceTests {
    /// swift/Tests/MerfolkCoreTests/Conformance/ConformanceTests.swift → <repo>/conformance
    static func conformanceDir() -> URL {
        if let override = ProcessInfo.processInfo.environment["MERFOLK_CONFORMANCE_DIR"] {
            return URL(fileURLWithPath: override)
        }
        return URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent() // Conformance
            .deletingLastPathComponent() // MerfolkCoreTests
            .deletingLastPathComponent() // Tests
            .deletingLastPathComponent() // swift
            .deletingLastPathComponent() // repo root
            .appendingPathComponent("conformance")
    }

    @Test func corpus() throws {
        let conformanceDir = Self.conformanceDir()
        let regen = ProcessInfo.processInfo.environment["MERFOLK_REGEN_FIXTURES"] == "1"
        let families = try Fixtures.selectedFamilies(ProcessInfo.processInfo.environment["MERFOLK_FAMILIES"])
        let only = (ProcessInfo.processInfo.environment["MERFOLK_CONFORMANCE_ONLY"] ?? "").split(whereSeparator: { $0 == "," || $0 == ";" }).map(String.init)
        let names = Fixtures.select(Fixtures.discover(conformanceDir), families).filter { name in only.isEmpty || only.contains { name.hasPrefix($0) } }
        let filtered = only.isEmpty ? "" : " starting with \(only)"
        try #require(!names.isEmpty, "no fixtures found under \(conformanceDir.path)/fixtures\(filtered)")

        var maxDiff: Int64 = 0
        var failures: [String] = []
        var passed = 0
        var pendingCount = 0
        var regenerated = 0
        var oracleCategories: [String: [String]] = [:]
        var oracleReport = ""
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
                if regen && !pending && stage == ValidateStage.stage {
                    regenerated += try ValidateStage.write(fixture)
                    continue
                }
                let result = Fixtures.runStage(fixture, stage, maxDiff: &maxDiff)
                if regen && !pending, let actual = result.actual {
                    try Json.write(actual).write(to: fixture.dir.appendingPathComponent("\(stage).json"), atomically: true, encoding: .utf8)
                    regenerated += 1
                    continue
                }
                for problem in result.problems { problems.append("\(stage): \(problem)") }
            }
            problems.append(contentsOf: Fixtures.oracleProblems(fixture))
            var marked = pending
            var stale: String?
            // The oracle tables and the managed markers are the harvested corpora's (mermaid-<family>/); a
            // mermaidDb fixture elsewhere just has to agree (its stage problems are above).
            if fixture.stages.contains(MermaidOracle.stage), let oracleFamily = MermaidOracle.familyOf(name) {
                let check: MermaidOracle.Check
                do {
                    check = try MermaidOracle.evaluate(fixture)
                } catch {
                    check = MermaidOracle.Check(category: "bug-internal-error", problems: [], detail: "\(error)")
                }
                let category = check.category
                oracleCategories[oracleFamily, default: []].append(category)
                oracleReport += name + "\t" + category + "\t" + check.detail.replacingOccurrences(of: "\n", with: " ") + "\n"
                // Regenerating keeps this family's pendingIn markers in step with what fails.
                if regen {
                    if try MermaidOracle.updateMarkers(fixture, failing: !problems.isEmpty, category: category) { regenerated += 1 }
                    marked = !problems.isEmpty
                } else if !problems.isEmpty {
                    // A pending fixture's recorded reason must still be its category.
                    stale = MermaidOracle.staleReason(fixture, category: category)
                }
            }
            if let stale {
                failures.append("\(name): \(stale)")
                continue
            }
            switch Fixtures.outcome(passed: problems.isEmpty, pending: marked) {
            case .passed: passed += 1
            case .pending: pendingCount += 1
            case .failed: failures.append("\(name):\n    " + problems.joined(separator: "\n    "))
            case .pendingButPassed:
                failures.append("\(name): passes in \(Fixtures.language) but is marked pendingIn \(Fixtures.language); remove the marker")
            }
        }

        print(
            "conformance (\(Fixtures.language)\(Fixtures.scopeLabel(families))): "
                + "\(names.count) fixtures, \(passed) passed, \(pendingCount) pending, "
                + "\(failures.count) failed; largest decimal difference \(try Json.formatDecimal(Double(maxDiff) / 1000.0))"
                + (regen ? "; regenerated \(regenerated) files" : "")
        )
        for family in MermaidOracle.families {
            if let categories = oracleCategories[family], !categories.isEmpty { print(MermaidOracle.summary(categories, family: family)) }
        }
        // MERFOLK_ORACLE_REPORT=<file>: one line per mermaidDb fixture, `name<TAB>category<TAB>detail`.
        if let report = ProcessInfo.processInfo.environment["MERFOLK_ORACLE_REPORT"] {
            try oracleReport.write(to: URL(fileURLWithPath: report), atomically: true, encoding: .utf8)
        }
        if !failures.isEmpty {
            Issue.record("\(failures.count) conformance fixture(s) failed:\n\(failures.joined(separator: "\n"))")
        }
    }
}
