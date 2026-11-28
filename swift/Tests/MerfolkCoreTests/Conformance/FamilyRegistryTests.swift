import Foundation
@testable import MerfolkCore
import Testing

// The family registry (Families.all) and every list that must name the same families: the test hooks,
// and the files outside the cores that list them, each failing with what to change. Same cases, in
// the same order, as kotlin/.../conformance/FamilyRegistryTest.kt. conformance/README.md ("Adding a
// diagram family") is the checklist these enforce.
struct FamilyRegistryTests {
    private let registry: [any DiagramFamily.Type] = Families.all
    private var corpusNames: [String] { registry.map { $0.corpusName } }

    /// Names, ids, blocks and config keys are each a family's own, and say what the rules are.
    @Test func registryIsWellFormed() {
        var types = Set<String>()
        var corpora = Set<String>()
        var ids = Set<String>()
        var configKeys = Set<String>()
        for f in registry {
            let name = f.diagramType.name
            #expect(types.insert(name).inserted, "two families have the diagram type '\(name)'")
            #expect(corpora.insert(f.corpusName).inserted, "two families have the corpus name '\(f.corpusName)'")
            #expect(name.lowercased() == f.corpusName, "a family's corpus name is its diagram type in lower case")
            #expect(!f.displayName.isEmpty, "\(name) has no display name")
            #expect(DiagramType(name).displayName == f.displayName, "DiagramType.displayName for \(name)")
            #expect(Families.of(f.diagramType).map { ObjectIdentifier($0) == ObjectIdentifier(f) } == true, "Families.of(DiagramType) for \(name)")
            #expect(!f.mermaidIds.isEmpty, "\(name) has no Mermaid detector id")
            for id in f.mermaidIds {
                #expect(ids.insert(id).inserted, "the Mermaid detector id '\(id)' is in two families")
                #expect(DiagramDetector.mermaidIds.contains(id), "'\(id)' (\(name)) is not one of DiagramDetector's ids")
                #expect(Families.forMermaidId(id).map { ObjectIdentifier($0) == ObjectIdentifier(f) } == true, "Families.forMermaidId('\(id)')")
            }
            #expect(configKeys.insert(f.configSection().key).inserted, "two families read the config key '\(f.configSection().key)'")
            // A local: #expect would take `f.supported` apart as a member of an instance.
            let supported = f.supported
            #expect(supported, "\(name) is not supported yet")
        }
        // The diagnostic code blocks: the flowchart's codes are the shared ones; every other family has
        // a block of its own, after the shared MFx001 to MFx099, overlapping no other.
        var blocks: [(String, DiagnosticCodeBlock)] = []
        for (i, f) in registry.enumerated() {
            if i == 0 {
                #expect(f.codeBlock == nil, "the flowchart's codes are the shared ones: it has no block")
                #expect(f.codes.isEmpty, "the flowchart has no codes of its own")
                continue
            }
            guard let block = f.codeBlock else {
                Issue.record("\(f.corpusName) has no diagnostic code block; take the next free one, \(nextFreeBlock())")
                continue
            }
            #expect(block.first >= 100 && block.size > 0 && block.first + block.size <= 1000, "\(f.corpusName)'s block \(block) is not within MFx100 to MFx999")
            for (other, b) in blocks {
                #expect(!block.overlaps(b), "\(f.corpusName)'s block \(block) overlaps \(other)'s, \(b); take the next free one, \(nextFreeBlock())")
            }
            blocks.append((f.corpusName, block))
            for code in f.codes { #expect(block.contains(code), "\(code.code) is outside \(f.corpusName)'s block, \(block)") }
        }
    }

    /// The conformance runner's hooks, one per family, in registry order.
    @Test func hooksFollowTheRegistry() {
        let hooks = FamilyConformanceHooks.all.map { $0.family.corpusName }
        #expect(hooks == corpusNames, "FamilyConformanceHooks.all must list one family's hooks for each of Families.all, in its order")
        #expect(MermaidOracle.families == corpusNames.map { "mermaid-" + $0 }, "MermaidOracle.families")
    }

    /// The invariant tests' generators, one per family, in registry order.
    @Test func invariantSourcesFollowTheRegistry() {
        let names = InvariantSources.families.map { $0.name }
        #expect(names == registry.map { $0.diagramType.name }, "InvariantSources.families must list one generator for each of Families.all, by diagram type, in its order")
    }

    /// tools/oracle/families.mjs records each family of the registry, with its detector ids.
    @Test func oracleFamiliesMatchTheRegistry() throws {
        let text = try repoFile("tools/oracle/families.mjs")
        guard let start = text.range(of: "export const FAMILIES = {") else {
            Issue.record("tools/oracle/families.mjs has no `export const FAMILIES = {`")
            return
        }
        let rest = text[start.lowerBound...]
        let body = rest.range(of: "\n};").map { rest[..<$0.lowerBound] } ?? rest
        var oracle: [(String, [String])] = []
        var family: String?
        for line in body.split(separator: "\n", omittingEmptySubsequences: false) {
            if line.hasPrefix("  "), !line.hasPrefix("   "), line.hasSuffix(": {") {
                family = String(line.dropFirst(2).dropLast(3))
            }
            if line.hasPrefix("    detectorIds: ["), let family {
                oracle.append((family, line.split(separator: "'", omittingEmptySubsequences: false).enumerated().filter { $0.offset % 2 == 1 }.map { String($0.element) }))
            }
        }
        #expect(
            oracle.map { $0.0 }.sorted() == corpusNames.sorted(),
            "tools/oracle/families.mjs's FAMILIES must have one entry for each family of Families.all, keyed by its corpus name"
        )
        for f in registry {
            let ids = oracle.first { $0.0 == f.corpusName }?.1
            #expect(ids == f.mermaidIds, "tools/oracle/families.mjs: \(f.corpusName)'s detectorIds must be its mermaidIds")
        }
    }

    /// conformance/diagnostics.md's table of families reserves exactly the registry's code blocks.
    @Test func diagnosticsTableMatchesTheRegistry() throws {
        let text = try repoFile("conformance/diagnostics.md")
        guard let start = text.range(of: "\n## Diagram families\n") else {
            Issue.record("conformance/diagnostics.md has no '## Diagram families' section")
            return
        }
        let rest = text[start.upperBound...]
        let section = rest.range(of: "\n### ").map { rest[..<$0.lowerBound] } ?? rest
        var table: [String] = []
        for line in section.split(separator: "\n") {
            let cells = line.split(separator: "|", omittingEmptySubsequences: false).map { $0.trimmingCharacters(in: .whitespaces) }
            guard cells.count == 7, let first = range(cells[2], 1) else { continue }
            let label = cells[1]
            for k in 2...4 {
                let r = range(cells[1 + k], k)
                #expect(r?.0 == first.0 && r?.1 == first.1, "conformance/diagnostics.md: the '\(label)' row's four ranges must be the same block")
            }
            if label == "shared (above)" { continue }
            table.append(DiagnosticCodeBlock(first.0, first.1 - first.0 + 1).description)
        }
        for f in registry {
            guard let block = f.codeBlock else { continue }
            #expect(table.contains(block.description), "\(f.corpusName)'s block \(block) (DiagramFamily.codeBlock) has no row in conformance/diagnostics.md's table of families")
        }
        let reserved = registry.compactMap { $0.codeBlock }.sorted { $0.first < $1.first }.map { $0.description }
        #expect(
            table.sorted() == reserved,
            "conformance/diagnostics.md's table of families must have one row for each family's block (DiagramFamily.codeBlock), and no other"
        )
    }

    /// tools/ci/stages.yml's families are the registry's, in its order.
    @Test func stageMapFamiliesMatchTheRegistry() throws {
        let text = try repoFile("tools/ci/stages.yml")
        guard let start = text.range(of: "\nfamilies:\n") else {
            Issue.record("tools/ci/stages.yml has no `families:` map")
            return
        }
        var names: [String] = []
        for line in text[start.upperBound...].split(separator: "\n", omittingEmptySubsequences: false) {
            guard line.hasPrefix("  "), !line.hasPrefix("   "), let colon = line.range(of: ": [") else { break }
            names.append(String(line[line.index(line.startIndex, offsetBy: 2)..<colon.lowerBound]))
        }
        #expect(names == corpusNames, "tools/ci/stages.yml's `families:` must name each family of Families.all by its corpus name, in its order")
    }

    /// The mutation runs' families (pitFamilies) and the coverage table's are the registry's.
    @Test func mutationAndCoverageFamiliesMatchTheRegistry() throws {
        let gradle = try repoFile("kotlin/merfolk-core/build.gradle.kts")
        guard let pitStart = gradle.range(of: "\nval pitFamilies") else {
            Issue.record("kotlin/merfolk-core/build.gradle.kts has no `val pitFamilies`")
            return
        }
        let pitRest = gradle[pitStart.lowerBound...]
        let pitBody = pitRest.range(of: "\n)\n").map { pitRest[..<$0.lowerBound] } ?? pitRest
        let pit = pitBody.split(separator: "\n").compactMap { line -> String? in
            guard line.hasPrefix("    \""), let end = line.range(of: "\" to (") else { return nil }
            return String(line[line.index(line.startIndex, offsetBy: 5)..<end.lowerBound])
        }
        #expect(
            pit.sorted() == corpusNames.sorted(),
            "kotlin/merfolk-core/build.gradle.kts's pitFamilies must have one entry for each family of Families.all, keyed by its corpus name"
        )
        let table = try repoFile("tools/coverage/coverage-table.py")
        guard let start = table.range(of: "\nFAMILIES = [\n") else {
            Issue.record("tools/coverage/coverage-table.py has no `FAMILIES = [`")
            return
        }
        let rest = table[start.upperBound...]
        let body = rest.range(of: "\n]\n").map { rest[..<$0.lowerBound] } ?? rest
        let coverage = body.split(separator: "\n").compactMap { line -> String? in
            guard line.hasPrefix("    (\""), let end = line.range(of: "\", [") else { return nil }
            return String(line[line.index(line.startIndex, offsetBy: 6)..<end.lowerBound])
        }
        #expect(
            coverage.sorted() == corpusNames.sorted(),
            "tools/coverage/coverage-table.py's FAMILIES must have one entry for each family of Families.all, named by its corpus name"
        )
    }

    /// `` `MF<k>500` to `MF<k>519` `` as (500, 519), or nil.
    private func range(_ cell: String, _ k: Int) -> (Int, Int)? {
        let parts = cell.components(separatedBy: " to ")
        guard parts.count == 2 else { return nil }
        func code(_ s: String) -> Int? {
            let prefix = "`MF\(k)"
            guard s.hasPrefix(prefix), s.hasSuffix("`"), s.count == prefix.count + 4 else { return nil }
            return Int(s.dropFirst(prefix.count).dropLast())
        }
        guard let a = code(parts[0]), let b = code(parts[1]) else { return nil }
        return (a, b)
    }

    /// The block after the last one taken, of twenty codes.
    private func nextFreeBlock() -> DiagnosticCodeBlock {
        var end = 100
        for f in registry {
            guard let b = f.codeBlock else { continue }
            if b.first + b.size > end { end = b.first + b.size }
        }
        return DiagnosticCodeBlock(end, 20)
    }

    /// `path` from the repository root.
    private func repoFile(_ path: String) throws -> String {
        let root = ConformanceTests.conformanceDir().deletingLastPathComponent()
        return try String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)
    }
}
