import Foundation
import Testing

@_spi(Preview) @testable import MerfolkCore

/// The scene digests of the harvested Mermaid corpora (conformance/README.md, "Scene digests"): for
/// every fixture of each `mermaid-<family>/`, the SHA-256 (first 16 hex digits) of the canonical
/// `scene.json` of its lenient model at a phone's width class (`w320`, which holds 358 points) and
/// unbounded, adaptive, with the test measurer, checked against `mermaid-<family>/scene-digests.json`.
/// Those fixtures otherwise check only the parse, so this is where their geometry is pinned in both
/// languages. With `MERFOLK_REGEN_FIXTURES=1` (the regenerator: its `--filter ConformanceTests` takes
/// this suite in) it rewrites the files instead. `MERFOLK_FAMILIES=a,b` checks only those families.
/// One test case per corpus, so Swift Testing runs them in parallel.
///
/// Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/CorpusDigestTest.kt.
struct DigestConformanceTests {
    static let file = "scene-digests.json"

    /// The viewports, by the key they have in the file.
    static let viewports: [(String, Viewport)] = [
        ("unbounded", Viewport.unbounded),
        (WidthClass.of(358.0).name, Viewport(WidthClass.of(358.0))),
    ]

    /// The harvested corpora, or those `MERFOLK_FAMILIES` names (`flowchart,pie`; `all` or unset for every
    /// one, `none` for none: Fixtures.selectedFamilies), each `mermaid-<family>`.
    static func selected() -> [String] {
        let value = ProcessInfo.processInfo.environment["MERFOLK_FAMILIES"]
        let wanted: Set<String>?
        do {
            wanted = try Fixtures.selectedFamilies(value)
        } catch {
            // An unknown family is kept, so its test fails and says so.
            return (value ?? "").split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }
                .filter { !$0.isEmpty }.map { "mermaid-" + $0 }
        }
        guard let wanted else { return MermaidOracle.families }
        return MermaidOracle.families.filter { wanted.contains(String($0.dropFirst("mermaid-".count))) }
    }

    @Test(arguments: selected()) func digests(_ family: String) throws {
        try #require(MermaidOracle.families.contains(family), "unknown family in MERFOLK_FAMILIES: \(family.dropFirst(8))")
        let conformanceDir = ConformanceTests.conformanceDir()
        let regen = ProcessInfo.processInfo.environment["MERFOLK_REGEN_FIXTURES"] == "1"
        let names = Fixtures.discover(conformanceDir).filter { $0.hasPrefix(family + "/") }
        var actual: [String: JsonValue] = [:]
        for name in names {
            var digests: [String: JsonValue] = [:]
            for (key, value) in try Self.digests(conformanceDir, name) { digests[key] = value.map { .string($0) } ?? .null }
            actual[String(name.dropFirst(family.count + 1))] = .object(digests)
        }
        let url = conformanceDir.appendingPathComponent("fixtures").appendingPathComponent(family).appendingPathComponent(Self.file)
        let written = Json.write(.object(actual))
        if regen {
            try written.write(to: url, atomically: true, encoding: .utf8)
            print("scene digests (\(Fixtures.language)): \(family), \(names.count) fixtures; rewritten")
            return
        }
        guard let text = try? Fixtures.readText(url) else {
            Issue.record("\(family)/\(Self.file) is missing; run a regenerator")
            return
        }
        guard case .object(let expected) = try Json.parse(text) else {
            Issue.record("\(family)/\(Self.file) is not an object")
            return
        }
        var problems: [String] = []
        for name in Json.sortedKeys(actual) {
            guard let want = expected[name] else {
                problems.append("\(family)/\(name): no digest in \(family)/\(Self.file); run a regenerator")
                continue
            }
            guard case .object(let got) = actual[name]! else { continue }
            var wantMembers: [String: JsonValue] = [:]
            if case .object(let w) = want { wantMembers = w }
            for key in Set(got.keys).union(wantMembers.keys).sorted() where got[key] != wantMembers[key] {
                problems.append("\(family)/\(name): \(key) scene digest \(Self.text(got[key])), expected \(Self.text(wantMembers[key]))")
            }
        }
        for name in Json.sortedKeys(expected) where actual[name] == nil {
            problems.append("\(family)/\(name): in \(family)/\(Self.file) but not a fixture; run a regenerator")
        }
        if problems.isEmpty && written != text { problems.append("\(family)/\(Self.file) is not in canonical form; run a regenerator") }
        print("scene digests (\(Fixtures.language)): \(family), \(names.count) fixtures, \(problems.count) problems")
        if !problems.isEmpty {
            let shown = Array(problems.prefix(40))
            var message = "\(problems.count) scene digest problem(s):\n" + shown.joined(separator: "\n")
            if problems.count > shown.count { message += "\n… and \(problems.count - shown.count) more" }
            message += "\nA scene changed. If it should have, run a regenerator (conformance/README.md) and review; to see both "
            message += "languages' scenes of one fixture: python3 tools/xfuzz/xfuzz.py replay conformance/fixtures/<name>"
            Issue.record(Comment(rawValue: message))
        }
    }

    private static func text(_ v: JsonValue?) -> String {
        guard let v else { return "missing" }
        switch v {
        case .null: return "none"
        case .string(let s): return s
        default: return Json.write(v).trimmingCharacters(in: .whitespacesAndNewlines)
        }
    }

    /// For each viewport, the digest of the fixture's scene there, or nil when there is none.
    static func digests(_ conformanceDir: URL, _ name: String) throws -> [(String, String?)] {
        let fixture = try Fixtures.load(conformanceDir, name)
        let model = try Fixtures.parseSource(fixture).lenient.model
        return viewports.map { key, viewport in
            var scene: Scene?
            switch model {
            case .none: scene = nil
            case .flowchart(let m)?:
                scene = Planner(Theme.neoLite).run(m, TestTextMeasurer(), viewport: viewport, policy: .adaptive).planned
                    .map { SceneBuilder.build($0, Theme.neoLite) }
            case let m?:
                scene = Merfolk(limits: fixture.limits).scene(m, TestTextMeasurer(), viewport: viewport, policy: .adaptive, now: fixture.now).scene
            }
            guard let scene else { return (key, nil) }
            guard let json = try? SceneJson.scene(scene) else { return (key, "unwritable") }
            return (key, DifferentialTests.digest(Json.write(json)))
        }
    }
}
