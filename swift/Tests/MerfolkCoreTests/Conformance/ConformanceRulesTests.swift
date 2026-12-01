import Foundation
@testable import MerfolkCore
import Testing

// The runner's own rules. Same cases, in the same order, as kotlin/.../conformance/ConformanceRulesTest.kt.
struct ConformanceRulesTests {
    @Test func pendingRule() {
        #expect(Fixtures.outcome(passed: true, pending: false) == .passed)
        #expect(Fixtures.outcome(passed: false, pending: false) == .failed)
        #expect(Fixtures.outcome(passed: false, pending: true) == .pending)
        #expect(Fixtures.outcome(passed: true, pending: true) == .pendingButPassed)
    }

    @Test func decimalRounding() throws {
        #expect(try Json.formatDecimal(0.0) == "0.000")
        #expect(try Json.formatDecimal(-0.0) == "0.000")
        #expect(try Json.formatDecimal(-0.0004) == "0.000")
        #expect(try Json.formatDecimal(0.125) == "0.125")
        #expect(try Json.formatDecimal(0.0625) == "0.063")
        #expect(try Json.formatDecimal(-0.0625) == "-0.063")
        #expect(try Json.formatDecimal(0.8 * 14.0) == "11.200")
        #expect(try Json.formatDecimal(17.5) == "17.500")
        #expect(try Json.formatDecimal(-3.0) == "-3.000")
        #expect(try Json.formatDecimal(1234.5) == "1234.500")
        #expect(try Json.formatDecimal(1e6) == "1000000.000")
        #expect(throws: JsonError.self) { try Json.formatDecimal(.infinity) }
        #expect(throws: JsonError.self) { try Json.formatDecimal(.nan) }
        #expect(throws: JsonError.self) { try Json.formatDecimal(1e15) }
    }

    @Test func canonicalWriter() throws {
        let value = JsonValue.object([
            "b": .array([Json.integer(1), try Json.decimal(-2.5), .array([]), .object([:])]),
            "a": .string("q\"\\\n\u{01}é"),
            "B": .null,
            "c": .bool(false),
        ])
        let expected = "{\n  \"B\": null,\n  \"a\": \"q\\\"\\\\\\n\\u0001é\",\n  \"b\": [\n    1,\n    -2.500,\n    [],\n    {}\n  ],\n  \"c\": false\n}\n"
        #expect(Json.write(value) == expected)
        #expect(try Json.parse(expected) == value)
    }

    @Test func parserReadsEscapesAndSurrogatePairs() throws {
        #expect(try Json.parse("\"a\\ud83d\\ude00\\/\\t\"") == .string("a\u{1F600}/\t"))
        #expect(try Json.parse("\"中😀\"") == .string("中😀"))
        #expect(try Json.parse(" -0.5e+3 ") == .number("-0.5e+3"))
        #expect(throws: JsonError.self) { try Json.parse("{\"a\": 1,}") }
        #expect(throws: JsonError.self) { try Json.parse("{\"a\": 1, \"a\": 2}") }
        #expect(throws: JsonError.self) { try Json.parse("[1] x") }
    }

    private func problems(_ expected: String, _ actual: String, tolerance: Int64 = Fixtures.geometryTolerance) throws -> [String] {
        var problems: [String] = []
        var maxDiff: Int64 = 0
        Fixtures.compare(
            try Json.parse(expected), try Json.parse(actual), path: "$", tolerance: tolerance,
            problems: &problems, maxDiff: &maxDiff
        )
        return problems
    }

    @Test func comparisonRules() throws {
        // Geometry is exact: one thousandth off fails.
        #expect(try problems(#"{"w": 1.000}"#, #"{"w": 1.001}"#) == ["$.w: expected 1.000, got 1.001"])
        // A tolerance, in thousandths, lets that many through and no more.
        #expect(try problems(#"{"w": 1.000}"#, #"{"w": 1.002}"#, tolerance: 2) == [])
        #expect(try problems(#"{"w": -1.000}"#, #"{"w": -0.998}"#, tolerance: 2) == [])
        #expect(try problems(#"{"w": 1.000}"#, #"{"w": 1.003}"#, tolerance: 2) == ["$.w: expected 1.000, got 1.003"])
        #expect(try problems(#"{"w": 1.5}"#, #"{"w": 1.500}"#) == [])
        // Integers are exact, and an integer never matches a decimal.
        #expect(try problems(#"{"n": 3}"#, #"{"n": 4}"#) == ["$.n: expected 3, got 4"])
        #expect(try problems(#"{"n": 3}"#, #"{"n": 3.000}"#) == ["$.n: expected 3, got 3.000"])
        // Decimals outside the three-decimal form are rejected.
        #expect(try problems(#"{"w": 1.0004}"#, #"{"w": 1.000}"#).count == 1)
        // Structure is exact.
        #expect(try problems(#"{"a": true}"#, #"{"b": true}"#) == ["$.a: missing", "$.b: unexpected"])
        #expect(try problems(#"{"l": [1]}"#, #"{"l": [1, 2]}"#) == ["$.l: expected 1 items, got 2"])
        #expect(try problems(#"{"s": "x"}"#, #"{"s": "y"}"#) == [#"$.s: expected "x", got "y""#])
        // The largest difference is recorded.
        var ignored: [String] = []
        var maxDiff: Int64 = 0
        Fixtures.compare(
            try Json.parse("[1.000, 2.000]"), try Json.parse("[1.001, 2.002]"), path: "$",
            tolerance: 2, problems: &ignored, maxDiff: &maxDiff
        )
        #expect(maxDiff == 2)
    }

    @Test func thousandths() {
        #expect(Fixtures.thousandths("-12.5") == -12500)
        #expect(Fixtures.thousandths("0.007") == 7)
        #expect(Fixtures.thousandths("12") == nil)
        #expect(Fixtures.thousandths("1.2345") == nil)
        #expect(Fixtures.thousandths("1e3") == nil)
        #expect(Fixtures.thousandths(".5") == nil)
        #expect(Fixtures.thousandths("1234567890123456.0") == nil)
    }

    /// Every code is in conformance/diagnostics.md's table, once, and each family's own codes are in its
    /// block (`DiagramFamily.codeBlock`: sequence `MFx1xx`, state `MFx2xx`, class `MFx3xx`, ER `MFx4xx`,
    /// then blocks of 20 from pie's `MFx500` to `MFx519`). FamilyRegistryTests checks the blocks against
    /// the document's table of families.
    @Test func everyCodeIsRegistered() throws {
        let doc = try String(contentsOf: ConformanceTests.conformanceDir().appendingPathComponent("diagnostics.md"), encoding: .utf8)
        var seen = Set<String>()
        for code in DiagnosticCode.all {
            #expect(seen.insert(code.code).inserted, "\(code.code) is in DiagnosticCode.all twice")
            #expect(doc.contains("| `\(code.code)` |"), "\(code.code) is not in conformance/diagnostics.md")
            // The JSON form's codeDescription.href links to the row by this anchor.
            let anchor = "<a id=\"\(code.code.lowercased())\"></a>"
            #expect(doc.contains("| `\(code.code)` | \(anchor)"), "\(code.code)'s row in conformance/diagnostics.md has no \(anchor)")
        }
        for f in Families.all {
            for code in f.codes {
                let block = f.codeBlock
                #expect(block?.contains(code) == true, "\(code.code) is outside the \(f.corpusName) family's block, \(block.map { $0.description } ?? "none")")
            }
        }
    }

    @Test func familyScope() throws {
        #expect(Fixtures.diagramFamilies == Families.all.map { $0.corpusName })
        #expect(Fixtures.familyOf("pie-scene/legend") == "pie")
        #expect(Fixtures.familyOf("mermaid-pie/docs-pie-1") == "pie")
        #expect(Fixtures.familyOf("class-diagram/generics") == "class")
        #expect(Fixtures.familyOf("flowchart-phone-fit/wide") == "flowchart")
        #expect(Fixtures.familyOf("xychart-parse/x") == "xychart")
        #expect(Fixtures.familyOf("fuzz-regressions/radar-one-axis-curve") == nil)
        #expect(Fixtures.familyOf("test-measurer/cjk-wrap") == nil)
        #expect(Fixtures.familyOf("theme/dark") == nil)
        #expect(Fixtures.familyOf("diagram-family/pie-after-frontmatter") == nil)
        #expect(try Fixtures.selectedFamilies(nil) == nil)
        #expect(try Fixtures.selectedFamilies("") == nil)
        #expect(try Fixtures.selectedFamilies("all") == nil)
        #expect(try Fixtures.selectedFamilies("none") == [])
        #expect(try Fixtures.selectedFamilies(" pie,gantt,,") == ["gantt", "pie"])
        #expect(throws: (any Error).self) { try Fixtures.selectedFamilies("pie,pies") }
        let names = ["gantt-scene/a", "mermaid-pie/b", "pie-parse/c", "test-measurer/d", "theme/e"]
        #expect(Fixtures.select(names, ["pie"]) == ["mermaid-pie/b", "pie-parse/c", "test-measurer/d", "theme/e"])
        #expect(Fixtures.select(names, nil) == names)
        // Every corpus folder is a family's or one of the shared six, so a misnamed folder shows here (it would
        // run in every scoped run, which is safe, but tools/ci/affected.rb would not know whose it is).
        let dir = ConformanceTests.conformanceDir().appendingPathComponent("fixtures")
        let shared = try FileManager.default.contentsOfDirectory(atPath: dir.path)
            .filter { name in
                var isDirectory: ObjCBool = false
                return FileManager.default.fileExists(atPath: dir.appendingPathComponent(name).path, isDirectory: &isDirectory)
                    && isDirectory.boolValue
            }
            .filter { Fixtures.familyOf($0 + "/x") == nil }.sorted()
        #expect(shared == ["diagram-family", "fuzz-regressions", "host-style", "markdown", "test-measurer", "theme", "validate"])
    }

    @Test func markdownSourceLineMatchesItsMessageLine() {
        // A diagram's source line is its message line, unit for unit; the one swap the splitter makes is an empty
        // line's `\n` written `\r` after a source line ending with a lone `\r`. Any other swap is a mismatch.
        func same(_ inMessage: String, _ inSource: String, _ afterLoneCarriageReturn: Bool) -> Bool {
            MarkdownStage.sameLine(ArraySlice(inMessage.utf16), ArraySlice(inSource.utf16), afterLoneCarriageReturn)
        }
        #expect(same("A\r\n", "A\r\n", false))
        #expect(same("\n", "\r", true))
        #expect(!same("\n", "\r", false))
        #expect(!same("A\n", "A\r", true))
        #expect(!same("A\r", "A\n", false))
        #expect(!same("\r", "\n", true))
        #expect(!same("\r\n", "\n\r", false))
    }
}
