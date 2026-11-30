import Foundation
import Testing
import MerfolkCheck

// Same cases, in the same order, as kotlin/merfolk-cli/src/test/kotlin/com/makeramen/merfolk/cli/CheckTest.kt.
// Runs every case in conformance/cli/ (its README): the arguments in `args`, `stdin.mmd` as standard
// input, the files named relative to conformance/cli/, and compares the output with `stdout.txt`,
// `stderr.txt` and `exit`, which the Kotlin command line wrote, so the two print the same bytes. With
// `MERFOLK_REGEN_CLI=1` it rewrites the expected files instead (which must change nothing).
struct CheckTests {
    private static func cliDir() -> URL {
        URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent() // MerfolkCLITests
            .deletingLastPathComponent() // Tests
            .deletingLastPathComponent() // swift
            .deletingLastPathComponent()
            .appendingPathComponent("conformance")
            .appendingPathComponent("cli")
    }

    private static func bytes(_ url: URL) -> [UInt8]? {
        var isDirectory: ObjCBool = false
        guard FileManager.default.fileExists(atPath: url.path, isDirectory: &isDirectory), !isDirectory.boolValue,
            let data = FileManager.default.contents(atPath: url.path)
        else { return nil }
        return [UInt8](data)
    }

    @Test func cases() throws {
        let dir = Self.cliDir()
        let regen = ProcessInfo.processInfo.environment["MERFOLK_REGEN_CLI"] == "1"
        let casesDir = dir.appendingPathComponent("cases")
        // parity: case names are ASCII folder names, sorted only to report in a fixed order.
        let cases = try FileManager.default.contentsOfDirectory(atPath: casesDir.path)
            .filter { FileManager.default.fileExists(atPath: casesDir.appendingPathComponent($0).appendingPathComponent("args").path) }
            .sorted()
        try #require(!cases.isEmpty, "no cases in \(casesDir.path)")
        var failures: [String] = []
        for name in cases {
            let caseDir = casesDir.appendingPathComponent(name)
            let argsText = String(decoding: Self.bytes(caseDir.appendingPathComponent("args")) ?? [], as: UTF8.self)
            let args = argsText.split(separator: "\n", omittingEmptySubsequences: true).map(String.init)
            let stdin = Self.bytes(caseDir.appendingPathComponent("stdin.mmd")) ?? []
            let input = CheckInput(stdin: { stdin }, file: { path in Self.bytes(dir.appendingPathComponent(path)) })
            let result = Check.run(args, input)
            let actual = [("stdout.txt", result.stdout), ("stderr.txt", result.stderr), ("exit", "\(result.exit)\n")]
            for (file, text) in actual {
                let url = caseDir.appendingPathComponent(file)
                if regen {
                    try text.write(to: url, atomically: true, encoding: .utf8)
                } else if let expected = Self.bytes(url), expected == Array(text.utf8) {
                    continue
                } else {
                    failures.append("\(name)/\(file) differs:\n\(text)")
                }
            }
        }
        print("cli (swift): \(cases.count) cases, \(failures.count) failed" + (regen ? "; regenerated" : ""))
        #expect(failures.isEmpty, "\(failures.joined(separator: "\n"))")
    }

    @Test func usage() {
        let none = CheckInput(stdin: { [] }, file: { _ in nil })
        #expect(Check.run([], none).exit == Check.usageError)
        #expect(Check.run(["--help"], none).exit == 0)
        #expect(Check.run(["lint"], none).exit == Check.usageError)
        // An empty standard input is a source like any other: it fails.
        #expect(Check.run(["check"], none).exit == Check.fails)
    }
}
