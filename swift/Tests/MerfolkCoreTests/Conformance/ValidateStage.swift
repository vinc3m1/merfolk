import Foundation
@_spi(Preview) @testable import MerfolkCore

// The `validate` stage (conformance/README.md): `Merfolk(limits).validate(source.mmd)` as its exact JSON
// form, `validate.json` (`toJson()` and a line break), and its exact text form, `validate.txt`
// (`toPromptText()`), compared unit for unit, so both languages write the same bytes. Port changes line
// by line to kotlin/merfolk-core/src/test/.../conformance/ValidateStage.kt.

enum ValidateStage {
    static let stage = "validate"

    /// Each expected file of the stage, with what `validate` gives for the fixture's source.
    static func outputs(_ fixture: Fixtures.Fixture) throws -> [(String, String)] {
        let source = try Fixtures.readText(fixture.dir.appendingPathComponent("source.mmd"))
        let v = Merfolk(limits: fixture.limits).validate(source)
        return [("validate.json", v.toJson() + "\n"), ("validate.txt", v.toPromptText())]
    }

    /// What differs from the expected files.
    static func check(_ fixture: Fixtures.Fixture) throws -> [String] {
        var problems: [String] = []
        for (name, actual) in try outputs(fixture) {
            let url = fixture.dir.appendingPathComponent(name)
            if !FileManager.default.fileExists(atPath: url.path) {
                problems.append("missing \(name)")
                continue
            }
            let expected = try Fixtures.readText(url)
            if !expected.utf16.elementsEqual(actual.utf16) { problems.append("\(name) differs: \(firstDifference(expected, actual))") }
        }
        return problems
    }

    /// Rewrites the expected files; how many were written.
    static func write(_ fixture: Fixtures.Fixture) throws -> Int {
        var written = 0
        for (name, actual) in try outputs(fixture) {
            try actual.write(to: fixture.dir.appendingPathComponent(name), atomically: true, encoding: .utf8)
            written += 1
        }
        return written
    }

    /// The first line that differs, expected then actual.
    private static func firstDifference(_ expected: String, _ actual: String) -> String {
        let a = expected.utf16Split(0x0A)
        let b = actual.utf16Split(0x0A)
        var i = 0
        while i < a.count && i < b.count && a[i].utf16.elementsEqual(b[i].utf16) { i += 1 }
        return "line \(i + 1): expected \(i < a.count ? a[i] : "(end)"), got \(i < b.count ? b[i] : "(end)")"
    }
}
