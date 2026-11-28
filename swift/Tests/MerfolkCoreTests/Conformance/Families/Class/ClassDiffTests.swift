import Foundation
import Testing

@_spi(Preview) @testable import MerfolkCore

// A differential check of the class parser against Mermaid 12.2.0, run by hand: off unless
// MERFOLK_CLASS_DIFF names a JSON-lines file of {source, verdict, db} records (Mermaid's verdict and
// the class family's compact database projection, as tools/oracle records them). Writes each
// disagreement to MERFOLK_CLASS_DIFF_OUT (or prints the count only).
// Port changes line by line to kotlin/merfolk-core/src/test/.../conformance/families/class/ClassDiffTest.kt.

struct ClassDiffTests {
    @Test func againstMermaid() throws {
        guard let path = ProcessInfo.processInfo.environment["MERFOLK_CLASS_DIFF"] else { return }
        let out = ProcessInfo.processInfo.environment["MERFOLK_CLASS_DIFF_OUT"]
        var report = ""
        var total = 0
        var verdicts = 0
        var models = 0
        var html = 0
        let text = try String(contentsOfFile: path, encoding: .utf8)
        for line in text.split(separator: "\n") where !line.isEmpty {
            // A source with a lone surrogate cannot be a Swift string: skipped.
            guard case .object(let rec)? = try? Json.parse(String(line)), case .string(let source)? = rec["source"],
                case .string(let verdict)? = rec["verdict"]
            else { continue }
            let mermaid = verdict == "accept"
            total += 1
            let strict = Merfolk().parse(source, mode: .strict)
            // Lenient mode must never trap, whatever the source.
            _ = Merfolk().parse(source, mode: .lenient)
            let accepts = !strict.diagnostics.contains { $0.severity == .error }
            if accepts != mermaid {
                verdicts += 1
                let first = strict.diagnostics.first { $0.severity == .error }
                report += "VERDICT mermaid=\(mermaid ? "accept" : "reject") merfolk=\(first?.code.code ?? "accept") \(first?.message ?? "")\n"
                report += Json.write(.string(source)) + "\n"
                continue
            }
            guard let model = strict.model, case .object(let db)? = rec["db"] else { continue }
            var c = MermaidOracle.Comparison()
            try FamilyConformanceHooks.of(model).compareDb(db, model, &c)
            if !c.problems.isEmpty {
                if c.htmlOnly {
                    html += 1
                } else {
                    models += 1
                    report += "MODEL \(c.problems[0])\n" + Json.write(.string(source)) + "\n"
                }
            }
        }
        let summary = "class diff (swift): \(total) sources, \(verdicts) verdicts differ, \(models) models differ, \(html) html-only\n"
        print(summary, terminator: "")
        if let out { try (summary + report).write(toFile: out, atomically: true, encoding: .utf8) }
    }
}
